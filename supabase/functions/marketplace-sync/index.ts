// Erpocket v0.10 — sincronização de pedidos ML + Shopee.
// Deploy com verify_jwt DESLIGADO; autenticação manual:
//   - app:  Authorization: Bearer <JWT do usuário>  → sincroniza só ele
//   - cron: header x-cron-secret = MARKETPLACE_CRON_SECRET → todos
//           (agendar a cada 30 min; webhook cobre o tempo real e este
//           polling é a rede de segurança — ver MARKETPLACES.md)
//
// Regras de ouro:
//  - nunca duplica: chave (user_id, origem, codigo) — índice único
//    que já existe em pedidos_market; aqui é select→insert/patch.
//  - nunca regride o trabalho do usuário: pedido 'concluido' no
//    Erpocket não volta atrás; concluir (venda + baixa de estoque +
//    lançamento) continua sendo ação do usuário, igual ao manual.
//  - pedido não pago não entra (evita separar/enviar sem pagamento);
//    cancelado entra/atualiza como 'cancelado' p/ não sumir do radar.
import { erro, igualTempoConstante, json, rest } from "../_shared/comum.ts";
import {
  atualizarIntegracao, buscarIntegracoes, cifrar, decifrar, env, exigirEnv,
  mlGet, mlToken, registrarLog, shopeeChamar, usuarioDoJwt,
  type Canal, type Integracao,
} from "../_shared/marketplaces.ts";

type ItemNorm = { nome: string; sku: string; qtd: number; preco: number };
type PedidoNorm = {
  codigo: string; cliente: string; itens: ItemNorm[]; total: number;
  taxa: number; status: string; statusExterno: string; data: string;
};
type Contagem = { novos: number; atualizados: number; ignorados: number };
const ORDEM = ["novo", "separando", "enviado", "concluido"];
const dinheiro = (n: unknown) => Math.round(Number(n ?? 0) * 100) / 100;

// ---------- gravação idempotente em pedidos_market ----------
async function skuMap(userId: string, canal: Canal): Promise<Map<string, string>> {
  const r = await rest(
    `marketplace_sku_map?user_id=eq.${userId}&canal=eq.${canal}` +
    `&select=sku_externo,produto_id`);
  const linhas = r.ok ? await r.json() : [];
  return new Map(linhas.map((l: any) => [l.sku_externo, l.produto_id]));
}

async function gravarPedido(userId: string, canal: Canal, p: PedidoNorm,
    mapa: Map<string, string>, c: Contagem) {
  const itens = p.itens.map((i) => ({
    nome: i.nome, qtd: i.qtd, preco: i.preco,
    ...(i.sku ? { sku: i.sku } : {}),
    ...(mapa.get(i.sku) ? { produto_id: mapa.get(i.sku) } : {}),
  }));
  const base = {
    cliente_nome: p.cliente,
    item_nome: p.itens[0]?.nome ?? "",
    qtd: p.itens.reduce((s, i) => s + i.qtd, 0) || 1,
    total: p.total, taxa: p.taxa, itens,
    status_externo: p.statusExterno,
    sincronizado_em: new Date().toISOString(),
    updated_at: new Date().toISOString(),
    ultimo_dispositivo: "marketplace-sync",
  };
  const r = await rest(
    `pedidos_market?user_id=eq.${userId}&origem=eq.${canal}` +
    `&codigo=eq.${encodeURIComponent(p.codigo)}&deleted_at=is.null` +
    `&select=id,status`);
  const [existente] = r.ok ? await r.json() : [];
  if (!existente) {
    const ins = await rest("pedidos_market", {
      method: "POST",
      body: JSON.stringify({
        id: crypto.randomUUID(), user_id: userId, origem: canal,
        codigo: p.codigo, status: p.status, data: p.data, ...base,
      }),
    });
    if (ins.ok) c.novos++;
    else c.ignorados++; // corrida c/ índice único: outro sync já inseriu
    return;
  }
  // Atualiza sem regredir: concluído fica; cancelamento sempre entra;
  // nos demais, status só avança na ordem novo→separando→enviado.
  let status = existente.status;
  if (existente.status !== "concluido") {
    if (p.status === "cancelado") status = "cancelado";
    else if (existente.status !== "cancelado" &&
             ORDEM.indexOf(p.status) > ORDEM.indexOf(existente.status)) {
      status = p.status;
    }
  }
  const patch = await rest(`pedidos_market?id=eq.${existente.id}`, {
    method: "PATCH",
    body: JSON.stringify(existente.status === "concluido"
      ? { status_externo: p.statusExterno, sincronizado_em: base.sincronizado_em }
      : { ...base, status }),
  });
  if (patch.ok) c.atualizados++; else c.ignorados++;
}

// ---------- token válido (refresh automático, um por vez) ----------
async function tokenValido(i: Integracao): Promise<string> {
  const expira = i.token_expira_em ? new Date(i.token_expira_em).getTime() : 0;
  if (expira > Date.now() + 5 * 60_000) return await decifrar(i.access_token_cifrado);
  const refresh = await decifrar(i.refresh_token_cifrado);
  if (!refresh) throw new Error("sem refresh_token — reconectar");
  if (i.canal === "mercado_livre") {
    const tok = await mlToken({ grant_type: "refresh_token", refresh_token: refresh });
    // Refresh do ML é de uso único: gravar o par novo imediatamente.
    await atualizarIntegracao(i.id, {
      access_token_cifrado: await cifrar(tok.access_token),
      refresh_token_cifrado: tok.refresh_token
        ? await cifrar(tok.refresh_token) : i.refresh_token_cifrado,
      token_expira_em: new Date(Date.now() + (tok.expires_in ?? 21600) * 1000).toISOString(),
      refresh_expira_em: new Date(Date.now() + 180 * 86400_000).toISOString(),
      status: "conectado",
    });
    return tok.access_token;
  }
  const tok = await shopeeChamar("/api/v2/auth/access_token/get", {
    metodo: "POST",
    corpo: { refresh_token: refresh, shop_id: Number(i.conta_externa_id),
             partner_id: Number(exigirEnv("SHOPEE_PARTNER_ID")) },
  });
  if (!tok.access_token) throw new Error("Shopee refresh sem access_token");
  await atualizarIntegracao(i.id, {
    access_token_cifrado: await cifrar(tok.access_token),
    refresh_token_cifrado: tok.refresh_token
      ? await cifrar(tok.refresh_token) : i.refresh_token_cifrado,
    token_expira_em: new Date(Date.now() + (tok.expire_in ?? 14400) * 1000).toISOString(),
    refresh_expira_em: new Date(Date.now() + 30 * 86400_000).toISOString(),
    status: "conectado",
  });
  return tok.access_token;
}

// ---------- Mercado Livre ----------
function statusMl(orderStatus: string, shipmentStatus: string): string | null {
  if (orderStatus === "cancelled" || orderStatus === "invalid") return "cancelado";
  if (orderStatus !== "paid") return null; // aguardando pagamento: não entra
  if (shipmentStatus === "shipped" || shipmentStatus === "delivered" ||
      shipmentStatus === "not_delivered") return "enviado";
  if (shipmentStatus === "ready_to_ship" || shipmentStatus === "handling") {
    return "separando";
  }
  return "novo";
}
async function sincronizarMl(i: Integracao, dias: number): Promise<Contagem> {
  const c: Contagem = { novos: 0, atualizados: 0, ignorados: 0 };
  const token = await tokenValido(i);
  const mapa = await skuMap(i.user_id, "mercado_livre");
  const desde = new Date(Date.now() - dias * 86400_000).toISOString();
  // /orders/search paginado (limit/offset). TODO confirmar no console
  // o filtro de data exato (order.date_last_updated.from) e o teto de
  // offset; janela curta + webhook tornam isso pouco crítico.
  for (let offset = 0; offset < 500; offset += 50) {
    const busca = await mlGet(
      `/orders/search?seller=${i.conta_externa_id}&sort=date_desc` +
      `&limit=50&offset=${offset}` +
      `&order.date_last_updated.from=${encodeURIComponent(desde)}`, token);
    const resultados: any[] = busca.results ?? [];
    for (const o of resultados) {
      let envio = "";
      if (o.status === "paid" && o.shipping?.id) {
        const s = await mlGet(`/shipments/${o.shipping.id}`, token).catch(() => null);
        envio = String(s?.status ?? "");
      }
      const status = statusMl(String(o.status ?? ""), envio);
      if (!status) { c.ignorados++; continue; }
      const itens: ItemNorm[] = (o.order_items ?? []).map((oi: any) => ({
        nome: String(oi.item?.title ?? "Item"),
        sku: String(oi.item?.seller_sku ?? oi.item?.seller_custom_field ?? ""),
        qtd: Number(oi.quantity ?? 1), preco: dinheiro(oi.unit_price),
      }));
      await gravarPedido(i.user_id, "mercado_livre", {
        codigo: String(o.id),
        cliente: String(o.buyer?.nickname ??
          `${o.buyer?.first_name ?? ""} ${o.buyer?.last_name ?? ""}`.trim()),
        itens, total: dinheiro(o.total_amount),
        // sale_fee por item = comissão do ML. Frete cobrado do vendedor
        // NÃO entra aqui (vem no shipment/pagamento) — TODO somar quando
        // o campo estiver confirmado com pedido real; taxa parcial é
        // melhor que taxa inventada, e a tela mostra "taxa do canal".
        taxa: dinheiro((o.order_items ?? [])
          .reduce((s: number, oi: any) => s + Number(oi.sale_fee ?? 0), 0)),
        status, statusExterno: envio ? `${o.status}/${envio}` : String(o.status),
        data: String(o.date_created ?? new Date().toISOString()).slice(0, 10),
      }, mapa, c);
    }
    if (resultados.length < 50) break;
  }
  return c;
}

// ---------- Shopee ----------
function statusShopee(s: string): string | null {
  switch (s) {
    case "UNPAID": return null;                    // aguardando pagamento
    case "READY_TO_SHIP": case "INVOICE_PENDING": return "novo";
    case "PROCESSED": case "RETRY_SHIP": return "separando";
    case "SHIPPED": case "TO_CONFIRM_RECEIVE": case "COMPLETED":
      return "enviado"; // COMPLETED não conclui sozinho: usuário conclui
    case "CANCELLED": return "cancelado";
    default: return "novo"; // IN_CANCEL/TO_RETURN etc.: mantém no radar
  }
}
async function sincronizarShopee(i: Integracao, dias: number): Promise<Contagem> {
  const c: Contagem = { novos: 0, atualizados: 0, ignorados: 0 };
  const token = await tokenValido(i);
  const shopId = i.conta_externa_id;
  const mapa = await skuMap(i.user_id, "shopee");
  const agora = Math.floor(Date.now() / 1000);
  // get_order_list: janela por update_time (máx. 15 dias por chamada
  // segundo a doc pública — por isso o padrão aqui é 14). Cursor pagina.
  let cursor = "";
  const sns: string[] = [];
  for (let pagina = 0; pagina < 20; pagina++) {
    const lista = await shopeeChamar("/api/v2/order/get_order_list", {
      accessToken: token, shopId,
      params: {
        time_range_field: "update_time",
        time_from: String(agora - Math.min(dias, 14) * 86400),
        time_to: String(agora), page_size: "100",
        ...(cursor ? { cursor } : {}),
      },
    });
    const resp = lista.response ?? {};
    for (const o of resp.order_list ?? []) sns.push(String(o.order_sn));
    if (!resp.more || !resp.next_cursor) break;
    cursor = String(resp.next_cursor);
  }
  // get_order_detail em lotes (order_sn_list separado por vírgula).
  for (let k = 0; k < sns.length; k += 50) {
    const lote = sns.slice(k, k + 50);
    const det = await shopeeChamar("/api/v2/order/get_order_detail", {
      accessToken: token, shopId,
      params: { order_sn_list: lote.join(","),
        response_optional_fields: "buyer_user_id,buyer_username,item_list,total_amount" },
    });
    for (const o of det.response?.order_list ?? []) {
      const status = statusShopee(String(o.order_status ?? ""));
      if (!status) { c.ignorados++; continue; }
      const itens: ItemNorm[] = (o.item_list ?? []).map((it: any) => ({
        nome: String(it.item_name ?? "Item"),
        sku: String(it.model_sku || it.item_sku || ""),
        qtd: Number(it.model_quantity_purchased ?? 1),
        preco: dinheiro(it.model_discounted_price ?? it.model_original_price),
      }));
      // Taxa: escrow (comissão+serviço) é estimativa até o repasse.
      // TODO confirmar endpoint/campos (v2.payment.get_escrow_detail,
      // order_income.commission_fee/service_fee) no console aprovado;
      // se falhar, taxa=0 — nunca inventar percentual.
      let taxa = 0;
      try {
        const esc = await shopeeChamar("/api/v2/payment/get_escrow_detail", {
          accessToken: token, shopId,
          params: { order_sn: String(o.order_sn) },
        });
        const inc = esc.response?.order_income ?? {};
        taxa = dinheiro(Number(inc.commission_fee ?? 0) +
                        Number(inc.service_fee ?? 0));
      } catch { /* taxa fica 0; pedido entra mesmo assim */ }
      await gravarPedido(i.user_id, "shopee", {
        codigo: String(o.order_sn),
        cliente: String(o.buyer_username ?? o.recipient_address?.name ?? ""),
        itens, total: dinheiro(o.total_amount), taxa, status,
        statusExterno: String(o.order_status ?? ""),
        data: new Date(Number(o.create_time ?? agora) * 1000).toISOString().slice(0, 10),
      }, mapa, c);
    }
  }
  return c;
}

// ---------- orquestração ----------
export async function sincronizarUma(i: Integracao, dias = 14) {
  try {
    const c = i.canal === "mercado_livre"
      ? await sincronizarMl(i, dias) : await sincronizarShopee(i, dias);
    await atualizarIntegracao(i.id, {
      ultimo_sync_em: new Date().toISOString(), ultimo_erro: "",
      ultimo_erro_em: null, status: "conectado",
    });
    await registrarLog(i.user_id, i.canal, "sync", "ok", "", c);
    return { canal: i.canal, ok: true, ...c };
  } catch (e) {
    const msg = String((e as Error).message ?? e).slice(0, 300);
    const expirado = /refresh|token|unauthor|401|403/i.test(msg);
    await atualizarIntegracao(i.id, {
      ultimo_erro: expirado
        ? "A autorização venceu. Toque em Reconectar." : msg,
      ultimo_erro_em: new Date().toISOString(),
      status: expirado ? "expirado" : "erro",
    }).catch(() => {});
    await registrarLog(i.user_id, i.canal, "sync", "erro", msg);
    return { canal: i.canal, ok: false, erro: msg };
  }
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return erro(405, "metodo", "Use POST.");
  const corpo = await req.json().catch(() => ({}));
  const dias = Math.min(Math.max(Number(corpo.dias ?? 14), 1), 30);
  const segredoCron = env("MARKETPLACE_CRON_SECRET");
  const viaCron = !!segredoCron &&
    igualTempoConstante(req.headers.get("x-cron-secret") ?? "", segredoCron);
  let filtro: string;
  if (viaCron) {
    filtro = "status=in.(conectado,erro)&order=ultimo_sync_em.asc.nullsfirst&limit=200";
  } else {
    const userId = await usuarioDoJwt(req);
    if (!userId) return erro(401, "sem_sessao", "Entre na sua conta e tente de novo.");
    filtro = `user_id=eq.${userId}&status=in.(conectado,erro,expirado)` +
      (corpo.canal ? `&canal=eq.${corpo.canal}` : "");
  }
  const integracoes = await buscarIntegracoes(filtro).catch(() => []);
  const resultados = [];
  for (const i of integracoes) resultados.push(await sincronizarUma(i, dias));
  await rest("rpc/limpar_oauth_states", { method: "POST", body: "{}" }).catch(() => {});
  return json({ resultados });
});

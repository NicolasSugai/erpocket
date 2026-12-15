// Erpocket v0.10 — webhooks Mercado Livre + Shopee.
// Deploy com verify_jwt DESLIGADO (quem chama é o marketplace).
// Filosofia: webhook é só um "acorda!" — nunca confiar no conteúdo.
// Registra o evento (dedupe), responde 200 rápido e dispara o sync,
// que busca a verdade na API oficial com o token do vendedor.
//
// Rotas (base /functions/v1/marketplace-webhook):
//   POST /ml      notificações do ML (tópico orders_v2 etc.)
//   POST /shopee  Push Mechanism da Shopee
import { SUPABASE_URL, rest } from "../_shared/comum.ts";
import {
  buscarIntegracoes, env, registrarLog, sha256Hex, shopeePushValido,
  type Canal,
} from "../_shared/marketplaces.ts";

declare const EdgeRuntime: { waitUntil(p: Promise<unknown>): void } | undefined;

async function dispararSync() {
  // Reusa o marketplace-sync via cron-secret (sincroniza quem está
  // conectado; o dedupe torna chamadas repetidas inofensivas).
  const segredo = env("MARKETPLACE_CRON_SECRET");
  if (!segredo) return;
  await fetch(`${SUPABASE_URL}/functions/v1/marketplace-sync`, {
    method: "POST",
    headers: { "content-type": "application/json", "x-cron-secret": segredo },
    body: JSON.stringify({ dias: 3 }),
  }).catch(() => {});
}
function depoisDaResposta(p: Promise<unknown>) {
  try { EdgeRuntime?.waitUntil(p); } catch { /* polling cobre */ }
}

async function registrarEvento(canal: Canal, eventoId: string,
    conta: string, recurso: string, topico: string): Promise<boolean> {
  const r = await rest("marketplace_eventos?on_conflict=canal,evento_id", {
    method: "POST",
    headers: { prefer: "resolution=ignore-duplicates,return=representation" },
    body: JSON.stringify({
      canal, evento_id: eventoId, conta_externa_id: conta,
      recurso: recurso.slice(0, 200), topico: topico.slice(0, 80),
    }),
  });
  if (!r.ok) return false;
  const linhas = await r.json().catch(() => []);
  return linhas.length > 0; // false = duplicado, já processado antes
}

async function webhookMl(req: Request): Promise<Response> {
  // O ML não assina as notificações (doc pública não descreve HMAC):
  // a defesa é validar application_id + user_id contra uma integração
  // real e, principalmente, só agir buscando o pedido na API com o
  // token daquele vendedor. Notificação forjada no máximo dispara um
  // sync inofensivo — nenhum dado entra sem vir da API oficial.
  const corpo = await req.json().catch(() => null);
  if (!corpo) return new Response("ok", { status: 200 });
  const appId = String(corpo.application_id ?? "");
  const userIdExterno = String(corpo.user_id ?? "");
  if (env("ML_CLIENT_ID") && appId !== env("ML_CLIENT_ID")) {
    return new Response("ok", { status: 200 }); // ignora sem dar pista
  }
  const integracoes = await buscarIntegracoes(
    `canal=eq.mercado_livre&conta_externa_id=eq.${userIdExterno}` +
    `&status=in.(conectado,erro)`).catch(() => []);
  if (!integracoes.length) return new Response("ok", { status: 200 });
  const novo = await registrarEvento("mercado_livre",
    String(corpo._id ?? await sha256Hex(JSON.stringify(corpo))),
    userIdExterno, String(corpo.resource ?? ""), String(corpo.topic ?? ""));
  if (novo) {
    await registrarLog(integracoes[0].user_id, "mercado_livre",
      "webhook", "ok", String(corpo.topic ?? ""));
    depoisDaResposta(dispararSync());
  }
  // ML exige 200 em até ~500ms, senão retenta por 1h e pode desativar
  // o tópico: por isso nada pesado acontece antes desta resposta.
  return new Response("ok", { status: 200 });
}

async function webhookShopee(req: Request): Promise<Response> {
  const corpoCru = await req.text();
  const urlCallback = env("SHOPEE_WEBHOOK_URL") || req.url;
  const assinatura = req.headers.get("authorization") ?? "";
  let valido = false;
  try {
    valido = await shopeePushValido(urlCallback, corpoCru, assinatura);
  } catch { valido = false; }
  if (!valido) {
    // TODO confirmar fórmula/header na doc Push Mechanism do console.
    // Recusar é seguro: o polling de 30 min importa o pedido igual.
    return new Response("assinatura inválida", { status: 401 });
  }
  const corpo = JSON.parse(corpoCru || "{}");
  const shopId = String(corpo.shop_id ?? "");
  const integracoes = await buscarIntegracoes(
    `canal=eq.shopee&conta_externa_id=eq.${shopId}&status=in.(conectado,erro)`)
    .catch(() => []);
  if (!integracoes.length) return new Response("ok", { status: 200 });
  const novo = await registrarEvento("shopee",
    await sha256Hex(corpoCru), shopId,
    String(corpo.data?.order_sn ?? ""), String(corpo.code ?? ""));
  if (novo) {
    await registrarLog(integracoes[0].user_id, "shopee", "webhook", "ok",
      `code=${corpo.code ?? ""}`);
    depoisDaResposta(dispararSync());
  }
  return new Response("ok", { status: 200 });
}

Deno.serve(async (req) => {
  const url = new URL(req.url);
  if (req.method !== "POST") return new Response("ok", { status: 200 });
  try {
    if (url.pathname.endsWith("/ml")) return await webhookMl(req);
    if (url.pathname.endsWith("/shopee")) return await webhookShopee(req);
  } catch { /* webhook nunca devolve 500 p/ não gerar tempestade de retry */ }
  return new Response("ok", { status: 200 });
});

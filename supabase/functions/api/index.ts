// ============================================================
// Erpocket v0.10 — API pública (Edge Function "api")
// Deploy com verify_jwt DESLIGADO: quem autentica aqui é a chave
// de API (header X-Erpocket-Key), não o JWT do Supabase. As rotas
// de gestão de webhook (POST /webhooks, POST /webhooks/:id/rotacionar)
// validam o JWT do app manualmente contra o Auth.
//
// Rotas (base: /functions/v1/api):
//   GET  /v1/ping                 qualquer chave válida
//   GET  /v1/vendas               escopo vendas:ler
//   GET  /v1/vendas/resumo        escopo vendas:ler
//   GET  /v1/pedidos              escopo pedidos:criar (só os criados via API)
//   POST /v1/pedidos              escopo pedidos:criar
//   POST /v1/lancamentos          escopo lancamentos:criar
//   POST /webhooks                JWT do app (cria + devolve segredo 1 vez)
//   POST /webhooks/:id/rotacionar JWT do app (novo segredo, 1 vez)
//
// Segurança: chave validada por SHA-256 (banco nunca tem a crua),
// revogação checada a cada chamada (sem cache), escopo mínimo por
// rota, escrita exige pode_editar_usuario(), rate limit por chave
// contado em api_logs, log sem payload. service_role só aqui dentro.
// ============================================================
import {
  ANON_KEY, SUPABASE_URL, erro, igualTempoConstante, json, rest, rpc,
  segredoWebhook, sha256Hex, validarUrlWebhook,
} from "../_shared/comum.ts";

// Rate limit por chave: folgado pro uso real (site cria pedido,
// planilha lê 1x/hora) e longe de estourar o free tier
// (500 mil invocações/mês pra TODAS as contas juntas).
const LIMITE_MINUTO = 30;
const LIMITE_DIA = 2000;
const CORPO_MAX_BYTES = 16 * 1024;

type Chave = {
  id: string; user_id: string; nome: string; prefixo: string;
  escopos: string[]; revogada_em: string | null; hash_sha256: string;
  ultimo_uso: string | null;
};

const inicio = () => performance.now();

// ---------- log de uso (inserido no início, status fechado no fim;
// assim o rate limit conta também requisição que caiu no meio) ----------
async function abrirLog(metodo: string, rota: string,
                        chave: Chave | null): Promise<number | null> {
  try {
    const r = await rest("api_logs", {
      method: "POST",
      headers: { prefer: "return=representation" },
      body: JSON.stringify({
        user_id: chave?.user_id ?? null, chave_id: chave?.id ?? null,
        metodo, endpoint: rota, status: 0,
      }),
    });
    if (!r.ok) return null;
    const [linha] = await r.json();
    return linha?.id ?? null;
  } catch { return null; }
}

async function fecharLog(id: number | null, status: number, t0: number) {
  if (id === null) return;
  try {
    await rest(`api_logs?id=eq.${id}`, {
      method: "PATCH",
      body: JSON.stringify({ status, duracao_ms: Math.round(performance.now() - t0) }),
    });
  } catch { /* log nunca derruba a resposta */ }
}

async function contarUso(chaveId: string, desdeIso: string): Promise<number> {
  const r = await rest(
    `api_logs?chave_id=eq.${chaveId}&criado_em=gte.${encodeURIComponent(desdeIso)}&select=id`,
    { headers: { prefer: "count=exact", range: "0-0" } });
  const total = r.headers.get("content-range")?.split("/")[1];
  return total && total !== "*" ? Number(total) : 0;
}

// ---------- autenticação por chave ----------
async function autenticar(req: Request): Promise<Chave | Response> {
  const crua = req.headers.get("x-erpocket-key") ?? "";
  if (!/^erp_live_[A-Za-z0-9_-]{43}$/.test(crua)) {
    return erro(401, "chave_invalida",
      "Chave ausente ou inválida. Envie o header X-Erpocket-Key com a chave gerada no app.");
  }
  const hash = await sha256Hex(crua);
  const r = await rest(
    `api_chaves?hash_sha256=eq.${hash}` +
    `&select=id,user_id,nome,prefixo,escopos,revogada_em,hash_sha256,ultimo_uso`);
  if (!r.ok) return erro(500, "erro_interno", "Erro interno. Tente de novo em instantes.");
  const [chave] = (await r.json()) as Chave[];
  // hash é único e de 256 bits: não achar = chave errada. A comparação
  // em tempo constante é defesa em profundidade, não o mecanismo.
  if (!chave || !igualTempoConstante(chave.hash_sha256, hash)) {
    return erro(401, "chave_invalida", "Chave inválida.");
  }
  if (chave.revogada_em) {
    return erro(401, "chave_revogada",
      "Esta chave foi revogada no app. Gere uma nova em Configurações → API e integrações.");
  }
  return chave;
}

async function rateLimit(chave: Chave): Promise<Response | null> {
  const agora = Date.now();
  const [noMinuto, noDia] = await Promise.all([
    contarUso(chave.id, new Date(agora - 60_000).toISOString()),
    contarUso(chave.id, new Date(agora - 86_400_000).toISOString()),
  ]);
  // o log desta requisição já foi inserido, por isso ">" e não ">="
  if (noMinuto > LIMITE_MINUTO) {
    return erro(429, "limite_excedido",
      `Limite de ${LIMITE_MINUTO} chamadas por minuto por chave. Espere um pouco e tente de novo.`,
      { "retry-after": "60" });
  }
  if (noDia > LIMITE_DIA) {
    return erro(429, "limite_excedido",
      `Limite de ${LIMITE_DIA} chamadas por dia por chave atingido.`,
      { "retry-after": "3600" });
  }
  return null;
}

function exigeEscopo(chave: Chave, escopo: string): Response | null {
  return chave.escopos.includes(escopo) ? null
    : erro(403, "escopo_insuficiente",
        `Esta chave não tem o escopo ${escopo}. Gere uma chave com esse escopo no app.`);
}

async function exigePodeEditar(chave: Chave): Promise<Response | null> {
  const pode = await rpc<boolean>("pode_editar_usuario", { p_user_id: chave.user_id });
  return pode ? null
    : erro(403, "plano_somente_leitura",
        "A conta está em modo somente leitura (plano vencido ou bloqueado). " +
        "Leitura continua liberada; escrita volta quando o plano for renovado.");
}

// ---------- validação de entrada ----------
async function lerCorpo(req: Request): Promise<Record<string, unknown> | Response> {
  const texto = await req.text();
  if (texto.length > CORPO_MAX_BYTES) {
    return erro(413, "corpo_muito_grande", "Corpo da requisição acima de 16 KB.");
  }
  try {
    const v = JSON.parse(texto || "{}");
    if (typeof v !== "object" || v === null || Array.isArray(v)) throw new Error();
    return v as Record<string, unknown>;
  } catch {
    return erro(422, "dados_invalidos", "Corpo precisa ser um JSON válido.");
  }
}

const texto = (v: unknown, max: number) =>
  typeof v === "string" && v.trim().length >= 1 && v.trim().length <= max ? v.trim() : null;
const numero = (v: unknown, min: number, max: number) =>
  typeof v === "number" && Number.isFinite(v) && v >= min && v <= max ? v : null;
const dataISO = (v: unknown) =>
  typeof v === "string" && /^\d{4}-\d{2}-\d{2}$/.test(v) &&
  !Number.isNaN(Date.parse(v)) ? v : null;
const hoje = () => new Date().toISOString().slice(0, 10);
const arredonda = (v: number) => Math.round(v * 100) / 100;

// ---------- rotas de dados ----------
async function getVendas(chave: Chave, url: URL): Promise<Response> {
  const desde = dataISO(url.searchParams.get("desde")) ??
    new Date(Date.now() - 30 * 86_400_000).toISOString().slice(0, 10);
  const ate = dataISO(url.searchParams.get("ate")) ?? hoje();
  const limiteBruto = Number(url.searchParams.get("limite") ?? 50);
  const limite = Number.isInteger(limiteBruto)
    ? Math.min(Math.max(limiteBruto, 1), 100) : 50;
  // Payload mínimo: sem documento/telefone/e-mail do cliente.
  const r = await rest(
    `pedidos?user_id=eq.${chave.user_id}&deleted_at=is.null&exemplo=eq.false` +
    `&data=gte.${desde}&data=lte.${ate}` +
    `&select=id,data,qtd,total,produto_id,cliente_id` +
    `&order=data.desc,created_at.desc&limit=${limite}`);
  if (!r.ok) return erro(500, "erro_interno", "Erro interno ao ler vendas.");
  const linhas = await r.json() as Record<string, any>[];
  // Nomes em consultas separadas (embed do PostgREST com FK composta
  // é frágil; aqui o filtro user_id continua explícito).
  const nomes = async (tabela: string, ids: string[]) => {
    const mapa = new Map<string, string>();
    if (ids.length === 0) return mapa;
    const resp = await rest(
      `${tabela}?user_id=eq.${chave.user_id}&id=in.(${ids.join(",")})&select=id,nome`);
    if (resp.ok) {
      for (const l of await resp.json()) mapa.set(l.id, l.nome);
    }
    return mapa;
  };
  const [produtos, clientes] = await Promise.all([
    nomes("produtos", [...new Set(linhas.map((p) => p.produto_id).filter(Boolean))]),
    nomes("clientes", [...new Set(linhas.map((p) => p.cliente_id).filter(Boolean))]),
  ]);
  return json({
    dados: linhas.map((p) => ({
      id: p.id, data: p.data, quantidade: p.qtd, total: Number(p.total),
      produto: produtos.get(p.produto_id) ?? null,
      cliente: clientes.get(p.cliente_id) ?? null,
    })),
    periodo: { desde, ate }, limite,
  });
}

async function getVendasResumo(chave: Chave, url: URL): Promise<Response> {
  const desde = dataISO(url.searchParams.get("desde")) ??
    new Date(Date.now() - 30 * 86_400_000).toISOString().slice(0, 10);
  const ate = dataISO(url.searchParams.get("ate")) ?? hoje();
  const [resumo] = await rpc<{ quantidade: number; total: string }[]>(
    "vendas_resumo", { p_user_id: chave.user_id, p_desde: desde, p_ate: ate });
  return json({
    periodo: { desde, ate },
    quantidade_vendas: Number(resumo?.quantidade ?? 0),
    total: Number(resumo?.total ?? 0),
  });
}

// Pedido da loja/site NÃO vira venda direto: entra em pedidos_market
// (origem 'api', status 'novo') pra dona conferir no app antes de
// mexer em estoque/financeiro — mesmo fluxo dos pedidos de marketplace.
async function postPedido(chave: Chave, req: Request): Promise<Response> {
  const corpo = await lerCorpo(req);
  if (corpo instanceof Response) return corpo;
  const codigo = texto(corpo.codigo_externo, 80);
  const clienteNome = texto(corpo.cliente_nome, 120);
  const itensBrutos = Array.isArray(corpo.itens) ? corpo.itens : null;
  if (!codigo) return erro(422, "dados_invalidos",
    "codigo_externo é obrigatório (o número do pedido no seu site). É ele que evita duplicar em caso de retry.");
  if (!clienteNome) return erro(422, "dados_invalidos", "cliente_nome é obrigatório.");
  if (!itensBrutos || itensBrutos.length < 1 || itensBrutos.length > 50) {
    return erro(422, "dados_invalidos", "itens: lista de 1 a 50 itens.");
  }
  const itens = [];
  let total = 0, qtdTotal = 0;
  for (const bruto of itensBrutos) {
    const item = bruto as Record<string, unknown>;
    const nome = texto(item?.nome, 120);
    const qtd = numero(item?.quantidade, 1, 9999);
    const preco = numero(item?.preco_unitario, 0, 999_999.99);
    if (!nome || qtd === null || !Number.isInteger(qtd) || preco === null) {
      return erro(422, "dados_invalidos",
        "Cada item precisa de nome, quantidade (inteiro ≥ 1) e preco_unitario (≥ 0).");
    }
    itens.push({ nome, qtd, preco: arredonda(preco) });
    total += qtd * preco; qtdTotal += qtd;
  }
  const data = dataISO(corpo.data) ?? hoje();

  const r = await rest("pedidos_market", {
    method: "POST",
    headers: { prefer: "return=representation" },
    body: JSON.stringify({
      id: crypto.randomUUID(), user_id: chave.user_id, origem: "api",
      codigo, cliente_nome: clienteNome,
      item_nome: itens[0].nome, qtd: qtdTotal, total: arredonda(total),
      taxa: 0, status: "novo", data, itens, ultimo_dispositivo: "api",
    }),
  });
  if (r.status === 409) {
    // unique (user_id, origem, codigo): retry do mesmo pedido.
    const busca = await rest(
      `pedidos_market?user_id=eq.${chave.user_id}&origem=eq.api` +
      `&codigo=eq.${encodeURIComponent(codigo)}&select=id,status,total,data`);
    const [existente] = busca.ok ? await busca.json() : [];
    if (existente) {
      return json({ id: existente.id, codigo_externo: codigo,
                    status: existente.status, total: Number(existente.total),
                    data: existente.data, duplicado: true }, 200);
    }
  }
  if (!r.ok) return erro(500, "erro_interno", "Erro interno ao criar pedido.");
  const [criado] = await r.json();
  return json({ id: criado.id, codigo_externo: codigo, status: criado.status,
                total: Number(criado.total), data: criado.data, duplicado: false }, 201);
}

async function getPedidos(chave: Chave, url: URL): Promise<Response> {
  const codigo = url.searchParams.get("codigo_externo");
  const filtro = codigo ? `&codigo=eq.${encodeURIComponent(codigo.slice(0, 80))}` : "";
  const r = await rest(
    `pedidos_market?user_id=eq.${chave.user_id}&origem=eq.api&deleted_at=is.null${filtro}` +
    `&select=id,codigo,status,total,data,cliente_nome,itens` +
    `&order=created_at.desc&limit=50`);
  if (!r.ok) return erro(500, "erro_interno", "Erro interno ao ler pedidos.");
  const linhas = await r.json();
  return json({ dados: linhas.map((p: Record<string, any>) => ({
    id: p.id, codigo_externo: p.codigo, status: p.status,
    total: Number(p.total), data: p.data, cliente: p.cliente_nome, itens: p.itens,
  })) });
}

async function postLancamento(chave: Chave, req: Request): Promise<Response> {
  const corpo = await lerCorpo(req);
  if (corpo instanceof Response) return corpo;
  const tipo = corpo.tipo === "receita" || corpo.tipo === "despesa" ? corpo.tipo : null;
  const descricao = texto(corpo.descricao, 160);
  const valor = numero(corpo.valor, 0.01, 999_999.99);
  if (!tipo) return erro(422, "dados_invalidos", "tipo precisa ser 'receita' ou 'despesa'.");
  if (!descricao) return erro(422, "dados_invalidos", "descricao é obrigatória (até 160 caracteres).");
  if (valor === null) return erro(422, "dados_invalidos", "valor precisa ser número maior que zero.");
  const categoria = typeof corpo.categoria === "string"
    ? corpo.categoria.trim().slice(0, 60) : "";
  const data = dataISO(corpo.data) ?? hoje();
  const pago = corpo.pago === true;
  const idempotencia = (req.headers.get("idempotency-key") ?? "").trim().slice(0, 80) || null;

  const r = await rest("lancamentos", {
    method: "POST",
    headers: { prefer: "return=representation" },
    body: JSON.stringify({
      id: crypto.randomUUID(), user_id: chave.user_id, tipo, categoria,
      descricao, valor: arredonda(valor), data, pago,
      etapa: pago ? "concluido" : "solicitacao",
      api_codigo: idempotencia, ultimo_dispositivo: "api",
    }),
  });
  if (r.status === 409 && idempotencia) {
    const busca = await rest(
      `lancamentos?user_id=eq.${chave.user_id}` +
      `&api_codigo=eq.${encodeURIComponent(idempotencia)}&select=id,tipo,valor,data,pago`);
    const [existente] = busca.ok ? await busca.json() : [];
    if (existente) {
      return json({ id: existente.id, tipo: existente.tipo,
                    valor: Number(existente.valor), data: existente.data,
                    pago: existente.pago, duplicado: true }, 200);
    }
  }
  if (!r.ok) return erro(500, "erro_interno", "Erro interno ao criar lançamento.");
  const [criado] = await r.json();
  return json({ id: criado.id, tipo: criado.tipo, valor: Number(criado.valor),
                data: criado.data, pago: criado.pago, duplicado: false }, 201);
}

// ---------- gestão de webhook (JWT do app, não chave de API) ----------
async function usuarioDoJwt(req: Request): Promise<string | Response> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) {
    return erro(401, "nao_autenticado", "Faça login no app para gerenciar webhooks.");
  }
  const r = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
    headers: { apikey: ANON_KEY, authorization: auth },
  });
  if (!r.ok) return erro(401, "nao_autenticado", "Sessão inválida ou expirada. Entre de novo no app.");
  const usuario = await r.json();
  return usuario.id as string;
}

const EVENTOS = ["venda.criada", "pagamento.confirmado"];

async function postWebhook(req: Request): Promise<Response> {
  const userId = await usuarioDoJwt(req);
  if (userId instanceof Response) return userId;
  const corpo = await lerCorpo(req);
  if (corpo instanceof Response) return corpo;
  const urlBruta = texto(corpo.url, 500);
  const eventos = Array.isArray(corpo.eventos)
    ? [...new Set(corpo.eventos.filter((e) => EVENTOS.includes(e as string)))] : [];
  if (!urlBruta) return erro(422, "dados_invalidos", "url é obrigatória.");
  const validacao = validarUrlWebhook(urlBruta);
  if (!validacao.ok) return erro(422, "url_invalida", validacao.motivo);
  if (eventos.length < 1) {
    return erro(422, "dados_invalidos", `eventos: escolha entre ${EVENTOS.join(", ")}.`);
  }
  const existentes = await rest(
    `webhooks?user_id=eq.${userId}&select=id`,
    { headers: { prefer: "count=exact", range: "0-0" } });
  const total = Number(existentes.headers.get("content-range")?.split("/")[1] ?? 0);
  if (total >= 3) {
    return erro(422, "limite_webhooks", "Limite de 3 webhooks por conta. Desative/apague um antes.");
  }
  const r = await rest("webhooks", {
    method: "POST",
    headers: { prefer: "return=representation" },
    body: JSON.stringify({ user_id: userId, url: validacao.url.toString(), eventos }),
  });
  if (!r.ok) return erro(500, "erro_interno", "Erro interno ao criar webhook.");
  const [criado] = await r.json();
  // Segredo derivado, mostrado UMA vez. Não fica gravado em lugar nenhum.
  const segredo = await segredoWebhook(criado.id, criado.segredo_versao);
  return json({ id: criado.id, url: criado.url, eventos: criado.eventos, segredo,
                aviso: "Guarde o segredo agora: ele não será mostrado de novo." }, 201);
}

async function rotacionarWebhook(req: Request, id: string): Promise<Response> {
  const userId = await usuarioDoJwt(req);
  if (userId instanceof Response) return userId;
  const busca = await rest(
    `webhooks?id=eq.${id}&user_id=eq.${userId}&select=id,segredo_versao`);
  const [atual] = busca.ok ? await busca.json() : [];
  if (!atual) return erro(404, "nao_encontrado", "Webhook não encontrado.");
  const novaVersao = atual.segredo_versao + 1;
  const r = await rest(`webhooks?id=eq.${id}&user_id=eq.${userId}`, {
    method: "PATCH",
    body: JSON.stringify({ segredo_versao: novaVersao,
                           atualizado_em: new Date().toISOString() }),
  });
  if (!r.ok) return erro(500, "erro_interno", "Erro interno ao rotacionar segredo.");
  const segredo = await segredoWebhook(id, novaVersao);
  return json({ id, segredo,
                aviso: "Segredo novo gerado; o antigo parou de valer agora. " +
                       "Atualize no seu servidor antes da próxima entrega." });
}

// ---------- roteador ----------
Deno.serve(async (req) => {
  const t0 = inicio();
  const url = new URL(req.url);
  // caminho depois de /functions/v1/api
  const caminho = url.pathname.replace(/^.*\/api(?=\/|$)/, "") || "/";
  const rota = `${req.method} ${caminho.replace(
    /\/webhooks\/[0-9a-f-]{36}\/rotacionar/, "/webhooks/:id/rotacionar")}`;

  // Gestão de webhook: JWT do app, fora do rate limit de chave.
  if (req.method === "POST" && caminho === "/webhooks") {
    try { return await postWebhook(req); }
    catch { return erro(500, "erro_interno", "Erro interno. Tente de novo em instantes."); }
  }
  const rotacao = caminho.match(/^\/webhooks\/([0-9a-f-]{36})\/rotacionar$/);
  if (req.method === "POST" && rotacao) {
    try { return await rotacionarWebhook(req, rotacao[1]); }
    catch { return erro(500, "erro_interno", "Erro interno. Tente de novo em instantes."); }
  }

  let logId: number | null = null;
  let resposta: Response;
  try {
    const auth = await autenticar(req);
    if (auth instanceof Response) {
      // Sem log pra chave inválida/revogada: senão qualquer um enche
      // o banco (500 MB no free) chamando a API sem autenticação.
      resposta = auth;
    } else {
      const chave = auth;
      logId = await abrirLog(req.method, rota, chave);
      resposta = await rateLimit(chave) ?? await (async (): Promise<Response> => {
        // ultimo_uso: fire-and-forget e no máximo 1 escrita a cada
        // 5 min por chave (não atrasa a resposta nem martela o banco)
        if (!chave.ultimo_uso ||
            Date.now() - Date.parse(chave.ultimo_uso) > 5 * 60_000) {
          rest(`api_chaves?id=eq.${chave.id}`, {
            method: "PATCH",
            body: JSON.stringify({ ultimo_uso: new Date().toISOString() }),
          }).catch(() => {});
        }

        if (req.method === "GET" && caminho === "/v1/ping") {
          const pode = await rpc<boolean>("pode_editar_usuario",
            { p_user_id: chave.user_id }).catch(() => false);
          return json({ ok: true, chave: chave.prefixo, nome: chave.nome,
                        escopos: chave.escopos, pode_escrever: pode });
        }
        if (req.method === "GET" && caminho === "/v1/vendas") {
          return exigeEscopo(chave, "vendas:ler") ?? await getVendas(chave, url);
        }
        if (req.method === "GET" && caminho === "/v1/vendas/resumo") {
          return exigeEscopo(chave, "vendas:ler") ?? await getVendasResumo(chave, url);
        }
        if (req.method === "GET" && caminho === "/v1/pedidos") {
          return exigeEscopo(chave, "pedidos:criar") ?? await getPedidos(chave, url);
        }
        if (req.method === "POST" && caminho === "/v1/pedidos") {
          return exigeEscopo(chave, "pedidos:criar") ??
            await exigePodeEditar(chave) ?? await postPedido(chave, req);
        }
        if (req.method === "POST" && caminho === "/v1/lancamentos") {
          return exigeEscopo(chave, "lancamentos:criar") ??
            await exigePodeEditar(chave) ?? await postLancamento(chave, req);
        }
        if (["/v1/ping", "/v1/vendas", "/v1/vendas/resumo",
             "/v1/pedidos", "/v1/lancamentos"].includes(caminho)) {
          return erro(405, "metodo_nao_permitido",
            "Método não permitido nesta rota. Veja a documentação da API.");
        }
        return erro(404, "nao_encontrado", "Rota não encontrada. Veja a documentação da API.");
      })();
    }
  } catch {
    resposta = erro(500, "erro_interno", "Erro interno. Tente de novo em instantes.");
  }
  await fecharLog(logId, resposta.status, t0);
  return resposta;
});

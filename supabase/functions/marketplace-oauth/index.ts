// Erpocket v0.10 — OAuth Mercado Livre + Shopee (Edge Function).
// Deploy com verify_jwt DESLIGADO (callbacks vêm do navegador do
// vendedor, sem JWT): quem protege é o state anti-CSRF de uso único
// + a validação manual do JWT nas rotas chamadas pelo app.
//
// Rotas (base /functions/v1/marketplace-oauth):
//   POST /iniciar        JWT do app {canal} → {url} p/ abrir no navegador
//   GET  /ml/callback    ?code&state  (redirect cadastrado no DevCenter ML)
//   GET  /shopee/callback ?code&shop_id&state (redirect da Open Platform)
//   POST /desconectar    JWT do app {canal} → apaga tokens no servidor
//
// O vendedor autoriza NA PÁGINA do marketplace, com a conta dele.
// O Erpocket nunca vê, pede ou guarda senha de marketplace.
import { erro, json, rest } from "../_shared/comum.ts";
import {
  aleatorioUrl, atualizarIntegracao, buscarIntegracoes, cifrar, decifrar,
  enc, env, exigirEnv, ML_AUTH, mlGet, mlToken, registrarLog, salvarIntegracao,
  sha256Hex, shopeeChamar, shopeeUrlAssinada, usuarioDoJwt, type Canal,
} from "../_shared/marketplaces.ts";

function pagina(titulo: string, texto: string, ok: boolean): Response {
  const voltar = env("APP_DEEP_LINK");
  const html = `<!doctype html><html lang="pt-BR"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${titulo} — Erpocket</title>
<body style="font-family:system-ui;margin:2rem auto;max-width:26rem;padding:0 1rem;color:#222">
<h1 style="font-size:1.3rem">${ok ? "✅" : "⚠️"} ${titulo}</h1><p>${texto}</p>
${voltar ? `<p><a href="${voltar}">Voltar ao Erpocket</a></p>` : "<p>Pode fechar esta aba e voltar ao Erpocket.</p>"}
</body></html>`;
  return new Response(html, { status: ok ? 200 : 400,
    headers: { "content-type": "text/html; charset=utf-8" } });
}

// Consome o state: confere hash, canal, validade e uso único.
async function consumirState(state: string, canal: Canal) {
  if (!state) return null;
  const hash = await sha256Hex(state);
  const r = await rest(
    `oauth_states?state_hash=eq.${hash}&canal=eq.${canal}` +
    `&select=user_id,code_verifier_cifrado,expira_em,usado_em`);
  if (!r.ok) return null;
  const [linha] = await r.json();
  if (!linha || linha.usado_em || new Date(linha.expira_em) < new Date()) return null;
  const u = await rest(`oauth_states?state_hash=eq.${hash}&usado_em=is.null`, {
    method: "PATCH", headers: { prefer: "return=representation" },
    body: JSON.stringify({ usado_em: new Date().toISOString() }),
  });
  const marcados = u.ok ? await u.json() : [];
  return marcados.length ? linha : null; // corrida: só um callback vence
}

async function iniciar(req: Request): Promise<Response> {
  const userId = await usuarioDoJwt(req);
  if (!userId) return erro(401, "sem_sessao", "Entre na sua conta e tente de novo.");
  const { canal } = await req.json().catch(() => ({}));
  if (canal !== "mercado_livre" && canal !== "shopee") {
    return erro(400, "canal_invalido", "Canal desconhecido.");
  }
  const state = aleatorioUrl();
  let verifierCifrado: string | null = null;
  let url: string;
  try {
    if (canal === "mercado_livre") {
      // PKCE S256: verifier fica cifrado no servidor; só o challenge viaja.
      const verifier = aleatorioUrl(48);
      verifierCifrado = await cifrar(verifier);
      const digest = await crypto.subtle.digest("SHA-256", enc.encode(verifier));
      const challenge = btoa(String.fromCharCode(...new Uint8Array(digest)))
        .replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
      const q = new URLSearchParams({
        response_type: "code",
        client_id: exigirEnv("ML_CLIENT_ID"),
        redirect_uri: exigirEnv("ML_REDIRECT_URI"),
        state, code_challenge: challenge, code_challenge_method: "S256",
      });
      url = `${ML_AUTH}?${q}`;
    } else {
      // Link de autorização assinado da Shopee; o state vai dentro do
      // redirect p/ amarrar o callback ao usuário do Erpocket.
      // TODO confirmar no sandbox que a Shopee preserva a query do
      // redirect ao devolver code+shop_id; se não preservar, o callback
      // recusa (seguro) e é preciso plano B antes de ligar em produção.
      const redirect = `${exigirEnv("SHOPEE_REDIRECT_URI")}?state=${state}`;
      url = await shopeeUrlAssinada("/api/v2/shop/auth_partner",
        { params: { redirect } });
    }
  } catch (e) {
    return erro(503, "nao_configurado",
      "Esta integração ainda não foi liberada pelo Erpocket.");
  }
  const r = await rest("oauth_states", {
    method: "POST",
    body: JSON.stringify({
      state_hash: await sha256Hex(state), user_id: userId, canal,
      code_verifier_cifrado: verifierCifrado,
      expira_em: new Date(Date.now() + 10 * 60_000).toISOString(),
    }),
  });
  if (!r.ok) return erro(500, "erro_interno", "Não consegui iniciar. Tente de novo.");
  return json({ url });
}

async function callbackMl(url: URL): Promise<Response> {
  const code = url.searchParams.get("code") ?? "";
  const linha = await consumirState(url.searchParams.get("state") ?? "", "mercado_livre");
  if (!code || !linha) {
    return pagina("Conexão não concluída",
      "O link expirou ou já foi usado. Volte ao Erpocket e toque em Conectar de novo.", false);
  }
  try {
    const verifier = await decifrar(linha.code_verifier_cifrado);
    const tok = await mlToken({
      grant_type: "authorization_code", code,
      redirect_uri: exigirEnv("ML_REDIRECT_URI"),
      ...(verifier ? { code_verifier: verifier } : {}),
    });
    const me = await mlGet("/users/me", tok.access_token).catch(() => ({}));
    const contaId = String(tok.user_id ?? me.id ?? "");
    if (!contaId) throw new Error("ML não devolveu o id da conta");
    await salvarIntegracao({
      user_id: linha.user_id, canal: "mercado_livre", conta_externa_id: contaId,
      conta_nome: String(me.nickname ?? ""), status: "conectado",
      access_token_cifrado: await cifrar(tok.access_token),
      refresh_token_cifrado: tok.refresh_token ? await cifrar(tok.refresh_token) : null,
      token_expira_em: new Date(Date.now() + (tok.expires_in ?? 21600) * 1000).toISOString(),
      refresh_expira_em: new Date(Date.now() + 180 * 86400_000).toISOString(),
      escopos: tok.scope ?? "", ultimo_erro: "", ultimo_erro_em: null,
    });
    await registrarLog(linha.user_id, "mercado_livre", "oauth", "ok", "conectado");
    return pagina("Mercado Livre conectado",
      "Pronto! Os pedidos pagos vão aparecer no Erpocket na próxima sincronização.", true);
  } catch (e) {
    await registrarLog(linha.user_id, "mercado_livre", "oauth", "erro",
      String((e as Error).message ?? e).slice(0, 200));
    return pagina("Conexão não concluída",
      "O Mercado Livre não confirmou a autorização. Tente de novo pelo Erpocket; " +
      "se repetir, confira se você entrou com a conta principal da loja.", false);
  }
}

async function callbackShopee(url: URL): Promise<Response> {
  const code = url.searchParams.get("code") ?? "";
  const shopId = url.searchParams.get("shop_id") ?? "";
  const linha = await consumirState(url.searchParams.get("state") ?? "", "shopee");
  if (!code || !shopId || !linha) {
    return pagina("Conexão não concluída",
      "O link expirou ou já foi usado. Volte ao Erpocket e toque em Conectar de novo.", false);
  }
  try {
    // code vale ~10 min e é de uso único; access ~4h, refresh ~30 dias.
    const tok = await shopeeChamar("/api/v2/auth/token/get", {
      metodo: "POST",
      corpo: { code, shop_id: Number(shopId),
               partner_id: Number(exigirEnv("SHOPEE_PARTNER_ID")) },
    });
    if (!tok.access_token) throw new Error("Shopee não devolveu access_token");
    const info = await shopeeChamar("/api/v2/shop/get_shop_info",
      { accessToken: tok.access_token, shopId }).catch(() => ({}));
    const resp = info.response ?? info;
    await salvarIntegracao({
      user_id: linha.user_id, canal: "shopee", conta_externa_id: shopId,
      conta_nome: String(resp.shop_name ?? ""), status: "conectado",
      access_token_cifrado: await cifrar(tok.access_token),
      refresh_token_cifrado: tok.refresh_token ? await cifrar(tok.refresh_token) : null,
      token_expira_em: new Date(Date.now() + (tok.expire_in ?? 14400) * 1000).toISOString(),
      refresh_expira_em: new Date(Date.now() + 30 * 86400_000).toISOString(),
      // autorizado_ate: validade que o vendedor escolheu na Shopee
      // (7–365 dias). TODO preencher de get_shop_info (campo de expiração
      // da autorização) após confirmar o nome do campo no console.
      ultimo_erro: "", ultimo_erro_em: null,
    });
    await registrarLog(linha.user_id, "shopee", "oauth", "ok", "conectado");
    return pagina("Shopee conectada",
      "Pronto! Os pedidos pagos vão aparecer no Erpocket na próxima sincronização.", true);
  } catch (e) {
    await registrarLog(linha.user_id, "shopee", "oauth", "erro",
      String((e as Error).message ?? e).slice(0, 200));
    return pagina("Conexão não concluída",
      "A Shopee não confirmou a autorização. Tente de novo pelo Erpocket.", false);
  }
}

async function desconectar(req: Request): Promise<Response> {
  const userId = await usuarioDoJwt(req);
  if (!userId) return erro(401, "sem_sessao", "Entre na sua conta e tente de novo.");
  const { canal } = await req.json().catch(() => ({}));
  if (canal !== "mercado_livre" && canal !== "shopee") {
    return erro(400, "canal_invalido", "Canal desconhecido.");
  }
  const linhas = await buscarIntegracoes(`user_id=eq.${userId}&canal=eq.${canal}`);
  for (const i of linhas) {
    // Apaga os tokens aqui. TODO: revogar também na plataforma quando
    // o endpoint oficial estiver confirmado no console (ML/Shopee);
    // até lá, orientar o usuário a revogar no painel do marketplace.
    await atualizarIntegracao(i.id, {
      status: "desconectado", access_token_cifrado: null,
      refresh_token_cifrado: null, token_expira_em: null,
    });
  }
  await registrarLog(userId, canal, "desconectar", "ok");
  return json({ ok: true });
}

Deno.serve(async (req) => {
  const url = new URL(req.url);
  try {
    if (req.method === "POST" && url.pathname.endsWith("/iniciar")) return await iniciar(req);
    if (req.method === "POST" && url.pathname.endsWith("/desconectar")) return await desconectar(req);
    if (req.method === "GET" && url.pathname.endsWith("/ml/callback")) return await callbackMl(url);
    if (req.method === "GET" && url.pathname.endsWith("/shopee/callback")) return await callbackShopee(url);
    return erro(404, "rota", "Rota não encontrada.");
  } catch {
    return erro(500, "erro_interno", "Algo falhou. Tente de novo.");
  }
});

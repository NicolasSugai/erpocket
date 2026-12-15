// Erpocket v0.10 — base compartilhada Mercado Livre + Shopee.
// Só roda dentro de Edge Function. Regras que este arquivo garante:
//  - token de marketplace só existe aqui, cifrado AES-256-GCM com
//    chave em secret (MARKETPLACE_TOKEN_KEY, 32 bytes em base64);
//  - service_role só via rest() de comum.ts, sempre filtrando user_id;
//  - log sem token, sem payload, sem dado pessoal (só ids/contagens).
//
// Secrets esperados (Supabase → Edge Functions → Secrets):
//   MARKETPLACE_TOKEN_KEY   base64 de 32 bytes aleatórios (gerar 1x, guardar bem:
//                           perder a chave = todo mundo reconecta)
//   ML_CLIENT_ID / ML_CLIENT_SECRET          app do DevCenter ML
//   ML_REDIRECT_URI         URL pública da função marketplace-oauth + /ml/callback
//   SHOPEE_PARTNER_ID / SHOPEE_PARTNER_KEY   app da Shopee Open Platform (Live)
//   SHOPEE_REDIRECT_URI     idem + /shopee/callback
//   SHOPEE_HOST             opcional; padrão https://openplatform.shopee.com.br
//                           (Brasil). TODO confirmar no console ao aprovar:
//                           parte da doc pública cita partner.shopeemobile.com
//                           como host global e openplatform.shopee.com.br p/ BR.
//   MARKETPLACE_CRON_SECRET segredo do disparo agendado do sync
//   APP_DEEP_LINK           opcional; ex.: erpocket://marketplaces (volta pro app)

import { ANON_KEY, SUPABASE_URL, rest, sha256Hex } from "./comum.ts";

export type Canal = "mercado_livre" | "shopee";
export const enc = new TextEncoder();
export const dec = new TextDecoder();

export function env(nome: string): string {
  return Deno.env.get(nome) ?? "";
}
export function exigirEnv(nome: string): string {
  const v = env(nome);
  if (!v) throw new Error(`secret ${nome} não configurado`);
  return v;
}

// ---------- AES-256-GCM: bytea = IV(12) || ciphertext ----------
// No PostgREST, bytea trafega como string "\x<hex>".
let chaveCache: CryptoKey | null = null;
async function chave(): Promise<CryptoKey> {
  if (chaveCache) return chaveCache;
  const bruta = Uint8Array.from(atob(exigirEnv("MARKETPLACE_TOKEN_KEY")),
    (c) => c.charCodeAt(0));
  if (bruta.length !== 32) throw new Error("MARKETPLACE_TOKEN_KEY deve ter 32 bytes");
  chaveCache = await crypto.subtle.importKey("raw", bruta, "AES-GCM", false,
    ["encrypt", "decrypt"]);
  return chaveCache;
}
const paraHex = (b: Uint8Array) =>
  "\\x" + [...b].map((x) => x.toString(16).padStart(2, "0")).join("");
function deHex(s: string): Uint8Array {
  const hex = s.startsWith("\\x") ? s.slice(2) : s;
  return Uint8Array.from(hex.match(/.{2}/g) ?? [], (h) => parseInt(h, 16));
}
export async function cifrar(texto: string): Promise<string> {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(await crypto.subtle.encrypt(
    { name: "AES-GCM", iv }, await chave(), enc.encode(texto)));
  const junto = new Uint8Array(iv.length + ct.length);
  junto.set(iv); junto.set(ct, iv.length);
  return paraHex(junto);
}
export async function decifrar(bytea: string | null): Promise<string> {
  if (!bytea) return "";
  const junto = deHex(bytea);
  const pt = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv: junto.slice(0, 12) }, await chave(), junto.slice(12));
  return dec.decode(pt);
}

// ---------- quem está chamando (JWT do app) ----------
export async function usuarioDoJwt(req: Request): Promise<string | null> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.toLowerCase().startsWith("bearer ")) return null;
  const r = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
    headers: { apikey: ANON_KEY, authorization: auth },
  });
  if (!r.ok) return null;
  const u = await r.json().catch(() => null);
  return typeof u?.id === "string" ? u.id : null;
}

// ---------- integração (linha da tabela, tokens ainda cifrados) ----------
export type Integracao = {
  id: string; user_id: string; canal: Canal; conta_externa_id: string;
  conta_nome: string; status: string;
  access_token_cifrado: string | null; refresh_token_cifrado: string | null;
  token_expira_em: string | null; autorizado_ate: string | null;
};
const COLS = "id,user_id,canal,conta_externa_id,conta_nome,status," +
  "access_token_cifrado,refresh_token_cifrado,token_expira_em,autorizado_ate";

export async function buscarIntegracoes(filtro: string): Promise<Integracao[]> {
  const r = await rest(`integracoes_marketplace?select=${COLS}&${filtro}`);
  if (!r.ok) throw new Error(`integracoes: HTTP ${r.status}`);
  return await r.json();
}
export async function salvarIntegracao(campos: Record<string, unknown>): Promise<void> {
  const r = await rest("integracoes_marketplace?on_conflict=user_id,canal,conta_externa_id", {
    method: "POST",
    headers: { prefer: "resolution=merge-duplicates" },
    body: JSON.stringify({ ...campos, updated_at: new Date().toISOString() }),
  });
  if (!r.ok) throw new Error(`salvar integração: HTTP ${r.status}`);
}
export async function atualizarIntegracao(id: string,
    campos: Record<string, unknown>): Promise<void> {
  const r = await rest(`integracoes_marketplace?id=eq.${id}`, {
    method: "PATCH",
    body: JSON.stringify({ ...campos, updated_at: new Date().toISOString() }),
  });
  if (!r.ok) throw new Error(`atualizar integração: HTTP ${r.status}`);
}

export async function registrarLog(userId: string | null, canal: Canal,
    tipo: string, status: string, mensagem = "",
    contagens: { novos?: number; atualizados?: number; ignorados?: number } = {}) {
  try {
    await rest("marketplace_sync_logs", {
      method: "POST",
      body: JSON.stringify({
        user_id: userId, canal, tipo, status,
        mensagem: mensagem.slice(0, 300), // nunca token/payload aqui
        novos: contagens.novos ?? 0, atualizados: contagens.atualizados ?? 0,
        ignorados: contagens.ignorados ?? 0,
      }),
    });
  } catch { /* log nunca derruba o fluxo */ }
}

// ---------- Mercado Livre ----------
export const ML_API = "https://api.mercadolibre.com";
export const ML_AUTH = "https://auth.mercadolivre.com.br/authorization";

// Troca code→token e refresh usam o mesmo endpoint oficial.
// access_token ~6h; refresh_token ~6 meses e de USO ÚNICO: cada
// renovação devolve um novo e só o último vale — gravar o par novo
// ANTES de qualquer outra chamada, e nunca renovar em paralelo.
export async function mlToken(corpo: Record<string, string>) {
  const r = await fetch(`${ML_API}/oauth/token`, {
    method: "POST",
    headers: { accept: "application/json",
      "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      client_id: exigirEnv("ML_CLIENT_ID"),
      client_secret: exigirEnv("ML_CLIENT_SECRET"),
      ...corpo,
    }),
  });
  const j = await r.json().catch(() => ({}));
  if (!r.ok || !j.access_token) {
    throw new Error(`ML oauth/token HTTP ${r.status}: ${j.error ?? "sem detalhe"}`);
  }
  return j as { access_token: string; refresh_token?: string;
    expires_in?: number; user_id?: number; scope?: string };
}
export async function mlGet(caminho: string, accessToken: string) {
  const r = await fetch(`${ML_API}${caminho}`, {
    headers: { authorization: `Bearer ${accessToken}`, accept: "application/json" },
  });
  if (r.status === 429) throw new Error("ML rate limit (429) — tentar no próximo ciclo");
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(`ML GET ${caminho.split("?")[0]} HTTP ${r.status}`);
  return j;
}

// ---------- Shopee Open Platform v2 ----------
// Toda chamada é assinada: sign = HMAC-SHA256(partner_key, base) em hex.
//  pública (auth/token/refresh): partner_id + path + timestamp
//  de loja:                       + access_token + shop_id
export const shopeeHost = () => env("SHOPEE_HOST") || "https://openplatform.shopee.com.br";
async function hmacHex(chaveTexto: string, mensagem: string): Promise<string> {
  const k = await crypto.subtle.importKey("raw", enc.encode(chaveTexto),
    { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const mac = await crypto.subtle.sign("HMAC", k, enc.encode(mensagem));
  return [...new Uint8Array(mac)].map((b) => b.toString(16).padStart(2, "0")).join("");
}
export async function shopeeUrlAssinada(path: string,
    opts: { accessToken?: string; shopId?: string;
            params?: Record<string, string> } = {}): Promise<string> {
  const partnerId = exigirEnv("SHOPEE_PARTNER_ID");
  const ts = Math.floor(Date.now() / 1000); // segundos, janela ~5 min
  const base = `${partnerId}${path}${ts}` +
    (opts.accessToken ? `${opts.accessToken}${opts.shopId}` : "");
  const sign = await hmacHex(exigirEnv("SHOPEE_PARTNER_KEY"), base);
  const q = new URLSearchParams({
    partner_id: partnerId, timestamp: String(ts), sign, ...(opts.params ?? {}),
  });
  if (opts.accessToken) {
    q.set("access_token", opts.accessToken);
    q.set("shop_id", opts.shopId ?? "");
  }
  return `${shopeeHost()}${path}?${q}`;
}
export async function shopeeChamar(path: string,
    opts: { accessToken?: string; shopId?: string; metodo?: string;
            params?: Record<string, string>; corpo?: unknown } = {}) {
  const url = await shopeeUrlAssinada(path, opts);
  const r = await fetch(url, {
    method: opts.metodo ?? "GET",
    headers: { "content-type": "application/json" },
    body: opts.corpo === undefined ? undefined : JSON.stringify(opts.corpo),
  });
  const j = await r.json().catch(() => ({}));
  // Shopee devolve HTTP 200 com "error" preenchido em erro de negócio.
  if (!r.ok || j.error) {
    throw new Error(`Shopee ${path} HTTP ${r.status}: ${j.error ?? ""} ${j.message ?? ""}`.trim());
  }
  return j;
}
// Assinatura do Push Mechanism (webhook): header Authorization =
// HMAC-SHA256(partner_key, "<url do callback>|<corpo cru>").
// TODO confirmar a fórmula exata na doc "Push Mechanism" dentro do
// console aprovado antes de ligar — se divergir, o webhook recusa e
// o polling de segurança continua cobrindo (nada se perde).
export async function shopeePushValido(urlCallback: string, corpoCru: string,
    assinatura: string): Promise<boolean> {
  if (!assinatura) return false;
  const esperado = await hmacHex(exigirEnv("SHOPEE_PARTNER_KEY"),
    `${urlCallback}|${corpoCru}`);
  return esperado.toLowerCase() === assinatura.trim().toLowerCase();
}

export { sha256Hex };
export const aleatorioUrl = (bytes = 32) =>
  btoa(String.fromCharCode(...crypto.getRandomValues(new Uint8Array(bytes))))
    .replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");

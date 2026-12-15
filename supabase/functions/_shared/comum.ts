// Erpocket v0.10 — código compartilhado das Edge Functions da API.
// Sem dependência externa: só Web Crypto + fetch (menos superfície,
// cold start menor, nada pra auditar em terceiro).

export const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
// service_role SÓ aqui dentro (variável de ambiente do Supabase,
// injetada pela plataforma). Nunca vai pro app, site ou cliente.
const SERVICE_ROLE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
export const ANON_KEY = Deno.env.get("SUPABASE_ANON_KEY") ?? "";

const enc = new TextEncoder();

export function json(corpo: unknown, status = 200, extra: HeadersInit = {}): Response {
  return new Response(JSON.stringify(corpo), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", ...extra },
  });
}

export function erro(status: number, codigo: string, mensagem: string,
                     extra: HeadersInit = {}): Response {
  return json({ erro: { codigo, mensagem } }, status, extra);
}

// Chamada ao PostgREST/RPC com service_role (ignora RLS de propósito:
// quem autoriza é esta função, depois de validar chave+escopo+plano,
// e toda consulta filtra user_id explicitamente).
export async function rest(caminho: string, init: RequestInit = {}): Promise<Response> {
  return await fetch(`${SUPABASE_URL}/rest/v1/${caminho}`, {
    ...init,
    headers: {
      apikey: SERVICE_ROLE,
      authorization: `Bearer ${SERVICE_ROLE}`,
      "content-type": "application/json",
      ...(init.headers ?? {}),
    },
  });
}

export async function rpc<T>(nome: string, args: Record<string, unknown>): Promise<T> {
  const r = await rest(`rpc/${nome}`, { method: "POST", body: JSON.stringify(args) });
  if (!r.ok) throw new Error(`rpc ${nome}: HTTP ${r.status}`);
  return (await r.json()) as T;
}

export async function sha256Hex(texto: string): Promise<string> {
  const buf = await crypto.subtle.digest("SHA-256", enc.encode(texto));
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function base64url(buf: ArrayBuffer): string {
  let s = "";
  for (const b of new Uint8Array(buf)) s += String.fromCharCode(b);
  return btoa(s).replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
}

async function hmacSha256(chave: string, mensagem: string): Promise<ArrayBuffer> {
  const k = await crypto.subtle.importKey(
    "raw", enc.encode(chave), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return await crypto.subtle.sign("HMAC", k, enc.encode(mensagem));
}

// Comparação em tempo constante (não vaza quantos caracteres acertou).
export function igualTempoConstante(a: string, b: string): boolean {
  const ba = enc.encode(a), bb = enc.encode(b);
  let dif = ba.length ^ bb.length;
  const n = Math.max(ba.length, bb.length);
  for (let i = 0; i < n; i++) dif |= (ba[i % ba.length] ?? 0) ^ (bb[i % bb.length] ?? 0);
  return dif === 0;
}

// ---------- segredo de webhook: derivado, nunca gravado ----------
// segredo = whsec_ + base64url(HMAC-SHA256(master, id+versão)).
// O banco guarda só id+versão; o master só existe no ambiente da
// Edge Function. Vazou o banco? Sem o master, ninguém forja assinatura.
export async function segredoWebhook(webhookId: string, versao: number): Promise<string> {
  const master = Deno.env.get("ERPOCKET_WEBHOOK_MASTER_SECRET") ?? "";
  if (master.length < 32) throw new Error("ERPOCKET_WEBHOOK_MASTER_SECRET não configurado");
  const mac = await hmacSha256(master, `erpocket-webhook-v1:${webhookId}:${versao}`);
  return "whsec_" + base64url(mac);
}

// Assinatura da entrega: HMAC-SHA256(segredo, "<timestamp>.<corpo>") em hex.
// Timestamp dentro da assinatura = receptor pode recusar replay antigo.
export async function assinarWebhook(segredo: string, timestamp: number,
                                     corpo: string): Promise<string> {
  const mac = await hmacSha256(segredo, `${timestamp}.${corpo}`);
  return [...new Uint8Array(mac)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

// ---------- SSRF: URL de webhook ----------
// Regras: https obrigatório, sem credencial embutida, sem localhost,
// sem IP privado/reservado literal, porta só 443 (ou omitida).
// No envio, o dispatcher ainda resolve o DNS e confere os IPs.
// Limite honesto: entre resolver e conectar o DNS pode mudar
// (rebinding/TOCTOU) — risco residual documentado no API.md;
// redirect não é seguido, então 3xx pra rede interna não funciona.
const HOSTS_BLOQUEADOS = new Set(["localhost"]);

function ipPrivado(host: string): boolean {
  // IPv4 literal
  const m = host.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (m) {
    const [a, b] = [Number(m[1]), Number(m[2])];
    return a === 10 || a === 127 || a === 0 ||
      (a === 172 && b >= 16 && b <= 31) ||
      (a === 192 && b === 168) ||
      (a === 169 && b === 254) ||          // link-local / metadata de nuvem
      (a === 100 && b >= 64 && b <= 127) || // CGNAT
      a >= 224;                              // multicast/reservado
  }
  // IPv6 literal (colchetes já removidos por quem chama)
  const h = host.toLowerCase();
  if (h.includes(":")) {
    return h === "::1" || h === "::" || h.startsWith("fe8") || h.startsWith("fe9") ||
      h.startsWith("fea") || h.startsWith("feb") || // fe80::/10 link-local
      h.startsWith("fc") || h.startsWith("fd") ||   // fc00::/7 unique-local
      h.startsWith("::ffff:");                       // v4 mapeado: bloqueia por precaução
  }
  return false;
}

export function validarUrlWebhook(bruta: string): { ok: true; url: URL } | { ok: false; motivo: string } {
  let url: URL;
  try { url = new URL(bruta); } catch { return { ok: false, motivo: "URL inválida" }; }
  if (url.protocol !== "https:") return { ok: false, motivo: "webhook precisa ser https://" };
  if (url.username || url.password) return { ok: false, motivo: "URL não pode ter usuário/senha embutidos" };
  if (url.port && url.port !== "443") return { ok: false, motivo: "só a porta 443 é aceita" };
  const host = url.hostname.toLowerCase().replace(/^\[|\]$/g, ""); // IPv6 vem com colchetes
  if (HOSTS_BLOQUEADOS.has(host) || host.endsWith(".local") || host.endsWith(".internal")) {
    return { ok: false, motivo: "endereço interno não é aceito" };
  }
  if (ipPrivado(host)) return { ok: false, motivo: "IP privado/reservado não é aceito" };
  if (!host.includes(".") && !host.includes(":")) {
    return { ok: false, motivo: "domínio inválido" };
  }
  return { ok: true, url };
}

// Confere o DNS no momento do envio (defesa em profundidade).
export async function dnsPublico(hostBruto: string): Promise<boolean> {
  const host = hostBruto.toLowerCase().replace(/^\[|\]$/g, "");
  if (/^\d+\.\d+\.\d+\.\d+$/.test(host) || host.includes(":")) return !ipPrivado(host);
  try {
    const [a, aaaa] = await Promise.all([
      Deno.resolveDns(host, "A").catch(() => [] as string[]),
      Deno.resolveDns(host, "AAAA").catch(() => [] as string[]),
    ]);
    const ips = [...a, ...aaaa];
    return ips.length > 0 && ips.every((ip) => !ipPrivado(ip));
  } catch {
    return false;
  }
}

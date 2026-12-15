// ============================================================
// Erpocket v0.10 — dispatcher de webhooks (Edge Function)
// Não é pública: só roda com o header X-Erpocket-Dispatch-Secret
// igual à variável ERPOCKET_DISPATCH_SECRET (comparação em tempo
// constante). Quem chama é o pg_cron + pg_net a cada minuto
// (passo a passo no API.md) — ou um curl manual pra testar.
//
// Fluxo: reivindica entregas vencidas (RPC com skip locked, duas
// execuções nunca pegam a mesma), assina com HMAC-SHA256 usando o
// segredo derivado (nunca gravado), POST com timeout de 5s, sem
// seguir redirect, conferindo DNS público antes de conectar.
// Falha -> backoff 1min, 5min, 30min, 2h, 12h; depois 'falhou'.
// ============================================================
import {
  assinarWebhook, dnsPublico, erro, igualTempoConstante, json, rest, rpc,
  segredoWebhook, validarUrlWebhook,
} from "../_shared/comum.ts";

const BACKOFF_MIN = [1, 5, 30, 120, 720]; // após a tentativa 1..5; a 6ª é a última
const TIMEOUT_MS = 5000;

type Entrega = {
  id: string; user_id: string; webhook_id: string; evento: string;
  payload: Record<string, unknown>; tentativas: number; criado_em: string;
};
type Webhook = { id: string; url: string; segredo_versao: number; ativo: boolean };

async function concluir(entrega: Entrega, campos: Record<string, unknown>) {
  await rest(`webhook_entregas?id=eq.${entrega.id}`, {
    method: "PATCH", body: JSON.stringify(campos),
  }).catch(() => {});
}

async function entregar(entrega: Entrega): Promise<"entregue" | "reagendada" | "falhou"> {
  const falha = async (motivo: string, statusHttp: number | null = null) => {
    const ultima = entrega.tentativas > BACKOFF_MIN.length;
    await concluir(entrega, ultima
      ? { status: "falhou", ultimo_status_http: statusHttp,
          ultimo_erro: motivo.slice(0, 200) }
      : { status: "pendente", ultimo_status_http: statusHttp,
          ultimo_erro: motivo.slice(0, 200),
          proxima_tentativa: new Date(
            Date.now() + BACKOFF_MIN[entrega.tentativas - 1] * 60_000).toISOString() });
    return ultima ? "falhou" as const : "reagendada" as const;
  };

  const busca = await rest(
    `webhooks?id=eq.${entrega.webhook_id}&select=id,url,segredo_versao,ativo`);
  const [webhook] = (busca.ok ? await busca.json() : []) as Webhook[];
  if (!webhook) return falha("webhook apagado");
  if (!webhook.ativo) {
    await concluir(entrega, { status: "falhou", ultimo_erro: "webhook desativado" });
    return "falhou";
  }
  // Revalida na hora do envio (a URL pode ter sido editada no banco
  // por fora; e o DNS pode ter mudado desde o cadastro).
  const validacao = validarUrlWebhook(webhook.url);
  if (!validacao.ok) return falha(`url recusada: ${validacao.motivo}`);
  if (!(await dnsPublico(validacao.url.hostname))) {
    return falha("dns resolve para endereço não público");
  }

  const corpo = JSON.stringify({
    id: entrega.id,               // id da entrega: receptor deduplica por ele
    evento: entrega.evento,
    criado_em: entrega.criado_em,
    dados: entrega.payload,
  });
  const timestamp = Math.floor(Date.now() / 1000);
  const segredo = await segredoWebhook(webhook.id, webhook.segredo_versao);
  const assinatura = await assinarWebhook(segredo, timestamp, corpo);

  let resposta: Response;
  try {
    resposta = await fetch(webhook.url, {
      method: "POST",
      redirect: "manual", // 3xx não é seguido (anti-SSRF via redirect)
      signal: AbortSignal.timeout(TIMEOUT_MS),
      headers: {
        "content-type": "application/json",
        "user-agent": "Erpocket-Webhooks/1.0",
        "x-erpocket-event": entrega.evento,
        "x-erpocket-delivery": entrega.id,
        "x-erpocket-timestamp": String(timestamp),
        "x-erpocket-signature": `sha256=${assinatura}`,
      },
      body: corpo,
    });
  } catch (e) {
    return falha(e instanceof Error && e.name === "TimeoutError"
      ? "timeout de 5s" : "falha de conexão");
  }
  // Drena o corpo sem guardar (resposta do receptor não é dado nosso).
  await resposta.body?.cancel().catch(() => {});
  if (resposta.status >= 200 && resposta.status < 300) {
    await concluir(entrega, {
      status: "entregue", ultimo_status_http: resposta.status, ultimo_erro: "",
      entregue_em: new Date().toISOString(),
    });
    return "entregue";
  }
  return falha(`receptor respondeu HTTP ${resposta.status}`, resposta.status);
}

Deno.serve(async (req) => {
  const esperado = Deno.env.get("ERPOCKET_DISPATCH_SECRET") ?? "";
  const recebido = req.headers.get("x-erpocket-dispatch-secret") ?? "";
  if (esperado.length < 32 || !igualTempoConstante(recebido, esperado)) {
    return erro(401, "nao_autenticado", "Segredo de disparo inválido.");
  }
  if (req.method !== "POST") {
    return erro(405, "metodo_nao_permitido", "Use POST.");
  }
  try {
    const entregas = await rpc<Entrega[]>("reivindicar_entregas", { p_limite: 20 });
    const contagem = { entregues: 0, reagendadas: 0, falharam: 0 };
    // Sequencial de propósito: 20 entregas x timeout 5s cabe folgado
    // no limite da função e não martela o servidor de ninguém.
    for (const entrega of entregas) {
      const r = await entregar(entrega);
      if (r === "entregue") contagem.entregues++;
      else if (r === "reagendada") contagem.reagendadas++;
      else contagem.falharam++;
    }
    // Poda oportunista (logs/entregas > 90 dias), no máximo 1x por
    // execução e sem derrubar o disparo se falhar.
    if (new Date().getMinutes() === 0) {
      await rpc("limpar_api_antiga", {}).catch(() => {});
    }
    return json({ ok: true, processadas: entregas.length, ...contagem });
  } catch {
    return erro(500, "erro_interno", "Erro interno no dispatcher.");
  }
});

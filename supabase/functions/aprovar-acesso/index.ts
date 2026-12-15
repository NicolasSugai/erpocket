// Erpocket v0.10 — Edge Function `aprovar-acesso`
//
// O clique "Aprovar" do painel admin vira, num passo só:
//   1) cria o usuário no Supabase Auth (Admin API, senha
//      temporária forte gerada aqui, e-mail já confirmado);
//   2) chama public.admin_aprovar(email, nome) — Acesso
//      Antecipado 3 meses, deve_trocar_senha = true;
//   3) marca a solicitação como aprovada (log via trigger);
//   4) devolve a mensagem pronta padrão Erpocket pra copiar
//      e enviar no WhatsApp/e-mail (não há SMTP ainda).
// "Recusar" só marca e devolve a mensagem gentil.
//
// Segurança:
//  * Exige JWT de usuário logado E e-mail = admin E eh_admin()
//    no banco. Sem isso, 401/403 — a publishable key sozinha
//    não aprova ninguém.
//  * service_role SÓ da variável de ambiente injetada pela
//    plataforma (SUPABASE_SERVICE_ROLE_KEY). Nunca vai pro
//    cliente, nunca é logada, nunca aparece em resposta.
//  * A senha temporária só existe nesta resposta, pro admin.
//    Não é gravada em tabela nem em log.
//  * Idempotente: aprovar de novo não duplica usuário, não
//    troca senha de quem já existe e não rebaixa quem já tem
//    plano ativo (ex.: Pro pagante) pra Antecipado.
//
// Secrets opcionais (Edge Functions → Secrets):
//  * ERPOCKET_APK_URL — link do app na mensagem (padrão abaixo)
//  * ERPOCKET_ADMIN_EMAIL — padrão devsugainicolasd@gmail.com
// SUPABASE_URL / SUPABASE_ANON_KEY / SUPABASE_SERVICE_ROLE_KEY
// são injetados automaticamente pela plataforma.

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const SERVICE_ROLE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const ANON_KEY = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
const ADMIN_EMAIL = (Deno.env.get("ERPOCKET_ADMIN_EMAIL") ??
  "devsugainicolasd@gmail.com").toLowerCase();
const APK_URL = Deno.env.get("ERPOCKET_APK_URL") ??
  "https://github.com/NicolasSugai/erpocket/releases/download/v0.10.1/erpocket-v0.10.1.apk";

// Painel roda no GitHub Pages; localhost liberado pra teste local.
const ORIGENS_OK = [
  "https://nicolassugai.github.io",
  "http://localhost:8000",
  "http://127.0.0.1:8000",
];

function cors(req: Request): Record<string, string> {
  const origem = req.headers.get("origin") ?? "";
  return {
    "access-control-allow-origin": ORIGENS_OK.includes(origem)
      ? origem
      : ORIGENS_OK[0],
    "access-control-allow-methods": "POST, OPTIONS",
    "access-control-allow-headers":
      "authorization, apikey, content-type, x-client-info",
    "vary": "origin",
  };
}

function json(req: Request, corpo: unknown, status = 200): Response {
  return new Response(JSON.stringify(corpo), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      ...cors(req),
    },
  });
}

function erro(req: Request, status: number, codigo: string, mensagem: string) {
  return json(req, { ok: false, erro: { codigo, mensagem } }, status);
}

// Chamada ao PostgREST/RPC como service_role (ignora RLS de
// propósito: quem autoriza é esta função, após validar o admin).
async function rest(caminho: string, init: RequestInit = {}): Promise<Response> {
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

async function rpc<T>(nome: string, args: Record<string, unknown>): Promise<T> {
  const r = await rest(`rpc/${nome}`, {
    method: "POST",
    body: JSON.stringify(args),
  });
  if (!r.ok) throw new Error(`rpc ${nome}: HTTP ${r.status} ${await r.text()}`);
  return (await r.json()) as T;
}

interface Solicitacao {
  id: string;
  nome: string;
  email: string;
  whatsapp: string;
  tipo_negocio: string;
  o_que_vende: string;
  status: "pendente" | "aprovada" | "recusada";
  observacao: string;
}

// Senha temporária forte e legível no WhatsApp: 16 caracteres
// sem ambíguos (0/O, 1/l/I), com maiúscula, minúscula, número
// e símbolo garantidos. Aleatoriedade do Web Crypto.
function gerarSenhaTemporaria(): string {
  const grupos = [
    "ABCDEFGHJKMNPQRSTUVWXYZ",
    "abcdefghjkmnpqrstuvwxyz",
    "23456789",
    "!@#$%&*?",
  ];
  const todos = grupos.join("");
  const sorteio = (n: number) => {
    const buf = new Uint32Array(1);
    const limite = Math.floor(0x100000000 / n) * n;
    do {
      crypto.getRandomValues(buf);
    } while (buf[0] >= limite);
    return buf[0] % n;
  };
  const chars = grupos.map((g) => g[sorteio(g.length)]);
  while (chars.length < 16) chars.push(todos[sorteio(todos.length)]);
  for (let i = chars.length - 1; i > 0; i--) {
    const j = sorteio(i + 1);
    [chars[i], chars[j]] = [chars[j], chars[i]];
  }
  return chars.join("");
}

function primeiroNome(nome: string): string {
  return nome.trim().split(/\s+/)[0] ?? nome;
}

// Mensagem padrão de boas-vindas (OPERACAO.md), com senha.
function mensagemAprovada(s: Solicitacao, senha: string): string {
  return `Olá, ${primeiroNome(s.nome)}! Seu Acesso Antecipado ao Erpocket foi liberado 🎉

Instala o app por este link: ${APK_URL}
É só tocar, baixar e abrir o arquivo pra instalar (se o Android pedir, permite instalar desta fonte).

Entre com seu e-mail ${s.email} e a senha temporária ${senha} — no primeiro acesso você troca pela sua.

São 3 meses grátis. Qualquer dúvida, me chama aqui!
— Erpocket`;
}

// Usuário já existia: a senha dele NÃO é tocada, então a
// mensagem não inventa uma — orienta usar a que ele já tem.
function mensagemJaTinhaConta(s: Solicitacao): string {
  return `Olá, ${primeiroNome(s.nome)}! Seu Acesso Antecipado ao Erpocket foi liberado 🎉

Instala o app por este link: ${APK_URL}
É só tocar, baixar e abrir o arquivo pra instalar (se o Android pedir, permite instalar desta fonte).

Entre com seu e-mail ${s.email} e a senha que você já tem cadastrada. Se não lembrar dela, me chama aqui que eu te ajudo a recuperar.

São 3 meses grátis. Qualquer dúvida, me chama aqui!
— Erpocket`;
}

function mensagemRecusada(s: Solicitacao): string {
  return `Olá, ${primeiroNome(s.nome)}! Obrigado por pedir acesso antecipado ao Erpocket.

Nesta leva as vagas são bem poucas e eu preciso priorizar alguns perfis de negócio pra validar o app, então não consegui liberar o seu agora. Isso não é um não definitivo: guardei seu cadastro e, abrindo nova leva, te chamo por aqui.

Se quiser, me conta um pouco mais do seu negócio — ajuda na próxima seleção.
— Erpocket`;
}

function linkWhatsApp(s: Solicitacao, mensagem: string): string | null {
  let digitos = s.whatsapp.replace(/\D/g, "");
  if (digitos.length === 10 || digitos.length === 11) digitos = "55" + digitos;
  if (digitos.length < 12 || digitos.length > 13) return null;
  return `https://wa.me/${digitos}?text=${encodeURIComponent(mensagem)}`;
}

async function marcarDecisao(
  s: Solicitacao,
  status: "aprovada" | "recusada",
  observacao: string,
): Promise<void> {
  const r = await rest(`solicitacoes_acesso?id=eq.${s.id}`, {
    method: "PATCH",
    headers: { prefer: "return=minimal" },
    body: JSON.stringify({
      status,
      decidida_em: new Date().toISOString(),
      decidida_por: ADMIN_EMAIL,
      observacao: observacao.slice(0, 1000),
    }),
  });
  if (!r.ok) throw new Error(`marcar solicitação: HTTP ${r.status} ${await r.text()}`);
}

// Já tem assinatura valendo? (não rebaixar Pro/cortesia nem
// reiniciar os 3 meses de quem já foi aprovado antes)
async function planoAtivo(uid: string): Promise<boolean> {
  const r = await rest(
    `assinaturas?user_id=eq.${uid}&select=status,periodo_fim`,
  );
  if (!r.ok) return false;
  const linhas = (await r.json()) as
    { status: string; periodo_fim: string | null }[];
  const a = linhas[0];
  if (!a) return false;
  if (!["ativa", "graca", "cortesia"].includes(a.status)) return false;
  return a.periodo_fim === null || new Date(a.periodo_fim) > new Date();
}

async function aprovar(req: Request, s: Solicitacao): Promise<Response> {
  // Idempotência: já aprovada → não cria, não troca senha,
  // não reinicia prazo. Devolve reenvio sem senha (a original
  // só existiu na primeira resposta, de propósito).
  if (s.status === "aprovada") {
    const mensagem = mensagemJaTinhaConta(s);
    return json(req, {
      ok: true,
      ja_aprovada: true,
      usuario_criado: false,
      mensagem,
      whatsapp_url: linkWhatsApp(s, mensagem),
      aviso:
        "Esta solicitação já estava aprovada. Nada foi alterado e nenhuma senha nova foi gerada — se a pessoa perdeu a senha temporária, redefina em Authentication → Users.",
    });
  }

  const uidExistente = await rpc<string | null>("_uid_por_email", {
    p_email: s.email,
  });

  if (uidExistente) {
    // Conta já existe (criada na mão, ou clique anterior que
    // caiu no meio): senha intacta, sempre.
    if (await planoAtivo(uidExistente)) {
      await marcarDecisao(
        s,
        "aprovada",
        "usuário já existia com plano ativo; senha e plano intactos",
      );
      const mensagem = mensagemJaTinhaConta(s);
      return json(req, {
        ok: true,
        ja_tinha_conta: true,
        usuario_criado: false,
        mensagem,
        whatsapp_url: linkWhatsApp(s, mensagem),
        aviso:
          "A conta já existia e já tinha plano ativo. Não mexi na senha nem no plano dela.",
      });
    }
    const resultado = await rpc<string>("admin_aprovar", {
      p_email: s.email,
      p_nome: s.nome,
    });
    if (!resultado.startsWith("OK")) throw new Error(resultado);
    await marcarDecisao(
      s,
      "aprovada",
      "usuário já existia sem plano; Acesso Antecipado liberado, senha intacta",
    );
    const mensagem = mensagemJaTinhaConta(s);
    return json(req, {
      ok: true,
      ja_tinha_conta: true,
      usuario_criado: false,
      mensagem,
      whatsapp_url: linkWhatsApp(s, mensagem),
      aviso:
        "A conta já existia (sem plano). Liberei os 3 meses sem tocar na senha — a mensagem pede pra pessoa usar a senha que ela já tem.",
    });
  }

  // Conta nova: gera senha, cria no Auth já confirmada.
  const senha = gerarSenhaTemporaria();
  const rCriar = await fetch(`${SUPABASE_URL}/auth/v1/admin/users`, {
    method: "POST",
    headers: {
      apikey: SERVICE_ROLE,
      authorization: `Bearer ${SERVICE_ROLE}`,
      "content-type": "application/json",
    },
    body: JSON.stringify({
      email: s.email,
      password: senha,
      email_confirm: true,
      user_metadata: { nome: s.nome, origem: "solicitacao_acesso" },
    }),
  });

  if (!rCriar.ok) {
    const detalhe = await rCriar.text();
    // Corrida (dois cliques / conta criada entre a checagem e
    // agora): trata como "já existe" e completa sem trocar senha.
    if (rCriar.status === 422 || /already|exists|registered/i.test(detalhe)) {
      const uid = await rpc<string | null>("_uid_por_email", { p_email: s.email });
      if (uid && !(await planoAtivo(uid))) {
        const resultado = await rpc<string>("admin_aprovar", {
          p_email: s.email,
          p_nome: s.nome,
        });
        if (!resultado.startsWith("OK")) throw new Error(resultado);
      }
      await marcarDecisao(
        s,
        "aprovada",
        "conta já existia no momento da aprovação; senha intacta",
      );
      const mensagem = mensagemJaTinhaConta(s);
      return json(req, {
        ok: true,
        ja_tinha_conta: true,
        usuario_criado: false,
        mensagem,
        whatsapp_url: linkWhatsApp(s, mensagem),
        aviso:
          "A conta já existia. Não gerei senha nova nem troquei a atual.",
      });
    }
    throw new Error(`criar usuário: HTTP ${rCriar.status} ${detalhe}`);
  }

  // Se admin_aprovar falhar aqui, a solicitação continua
  // pendente e um novo clique cai no caminho "já existe sem
  // plano" acima e completa — sem duplicar e sem trocar a
  // senha. (Nesse caso raro, a senha desta tentativa se perde:
  // redefina em Authentication → Users e reenvie.)
  const resultado = await rpc<string>("admin_aprovar", {
    p_email: s.email,
    p_nome: s.nome,
  });
  if (!resultado.startsWith("OK")) throw new Error(resultado);

  await marcarDecisao(s, "aprovada", "Acesso Antecipado 3 meses liberado");
  const mensagem = mensagemAprovada(s, senha);
  return json(req, {
    ok: true,
    usuario_criado: true,
    mensagem,
    whatsapp_url: linkWhatsApp(s, mensagem),
  });
}

async function recusar(req: Request, s: Solicitacao): Promise<Response> {
  if (s.status === "aprovada") {
    return erro(
      req,
      409,
      "ja_aprovada",
      "Esta solicitação já foi aprovada e a conta existe. Recusar agora não revoga o acesso — pra bloquear, use admin_bloquear no SQL Editor.",
    );
  }
  if (s.status !== "recusada") {
    await marcarDecisao(s, "recusada", "recusada no painel admin");
  }
  const mensagem = mensagemRecusada(s);
  return json(req, {
    ok: true,
    ja_recusada: s.status === "recusada",
    mensagem,
    whatsapp_url: linkWhatsApp(s, mensagem),
  });
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: cors(req) });
  }
  if (req.method !== "POST") {
    return erro(req, 405, "metodo", "Use POST.");
  }
  if (!SUPABASE_URL || !SERVICE_ROLE || !ANON_KEY) {
    return erro(
      req,
      500,
      "config",
      "Função sem as variáveis automáticas do Supabase (SUPABASE_URL / SUPABASE_ANON_KEY / SUPABASE_SERVICE_ROLE_KEY). Confira o deploy em Edge Functions.",
    );
  }

  // 1) JWT válido de usuário logado?
  const auth = req.headers.get("authorization") ?? "";
  const jwt = auth.replace(/^Bearer\s+/i, "").trim();
  if (!jwt || jwt === ANON_KEY) {
    return erro(req, 401, "sem_login", "Faça login no painel admin primeiro.");
  }
  const rUser = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
    headers: { apikey: ANON_KEY, authorization: `Bearer ${jwt}` },
  });
  if (!rUser.ok) {
    return erro(req, 401, "sessao_invalida", "Sessão inválida ou expirada. Faça login de novo.");
  }
  const usuario = (await rUser.json()) as { email?: string };
  const emailLogado = (usuario.email ?? "").toLowerCase();

  // 2) É o admin? E-mail confere E eh_admin() no banco confirma.
  if (emailLogado !== ADMIN_EMAIL) {
    return erro(req, 403, "nao_admin", "Esta conta não é a administradora do Erpocket.");
  }
  const rAdmin = await fetch(`${SUPABASE_URL}/rest/v1/rpc/eh_admin`, {
    method: "POST",
    headers: {
      apikey: ANON_KEY,
      authorization: `Bearer ${jwt}`,
      "content-type": "application/json",
    },
    body: "{}",
  });
  if (!rAdmin.ok || (await rAdmin.json()) !== true) {
    return erro(
      req,
      403,
      "nao_admin",
      "eh_admin() não confirmou esta conta. Confira se supabase-planos.sql rodou e se o e-mail de login é o do admin.",
    );
  }

  // 3) Pedido bem formado?
  let corpo: { acao?: string; solicitacao_id?: string };
  try {
    corpo = await req.json();
  } catch {
    return erro(req, 400, "corpo", "Corpo JSON inválido.");
  }
  const { acao, solicitacao_id } = corpo;
  if (acao !== "aprovar" && acao !== "recusar") {
    return erro(req, 400, "acao", "Ação deve ser 'aprovar' ou 'recusar'.");
  }
  if (!solicitacao_id || !/^[0-9a-f-]{36}$/i.test(solicitacao_id)) {
    return erro(req, 400, "id", "solicitacao_id inválido.");
  }

  try {
    const rSol = await rest(
      `solicitacoes_acesso?id=eq.${solicitacao_id}` +
        `&select=id,nome,email,whatsapp,tipo_negocio,o_que_vende,status,observacao`,
    );
    if (!rSol.ok) {
      const detalhe = await rSol.text();
      if (rSol.status === 404 || /PGRST205|does not exist/i.test(detalhe)) {
        return erro(
          req,
          500,
          "sem_tabela",
          "A tabela solicitacoes_acesso não existe ainda. Rode supabase-aprovacao-v10.sql no SQL Editor.",
        );
      }
      throw new Error(`buscar solicitação: HTTP ${rSol.status} ${detalhe}`);
    }
    const linhas = (await rSol.json()) as Solicitacao[];
    if (linhas.length === 0) {
      return erro(req, 404, "nao_encontrada", "Solicitação não encontrada.");
    }
    const s = linhas[0];
    return acao === "aprovar" ? await aprovar(req, s) : await recusar(req, s);
  } catch (e) {
    // Nunca vaza service_role nem senha: só a mensagem do erro.
    console.error("aprovar-acesso:", e instanceof Error ? e.message : e);
    return erro(
      req,
      500,
      "interno",
      `Não consegui concluir: ${e instanceof Error ? e.message : "erro inesperado"}. A solicitação continua como estava; tente de novo.`,
    );
  }
});

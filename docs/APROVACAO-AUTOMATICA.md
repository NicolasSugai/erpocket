# Erpocket — aprovação automática de acesso (v0.10)

> Antes: cadastro caía por e-mail e você criava o usuário na mão
> (Authentication → Add user + `admin_aprovar`). Agora: o pedido cai
> numa tabela, você clica **Aprovar** no painel e a conta nasce
> pronta — usuário criado, Acesso Antecipado de 3 meses liberado,
> mensagem padrão gerada pra enviar no WhatsApp. Custo: **R$ 0**
> (Supabase Free + GitHub Pages). O que continua manual, de
> propósito: a decisão (quem entra) e o envio da mensagem (sem
> SMTP ainda — §6).

## 1. Fluxo

```
landing (formulário) ──INSERT anon──► solicitacoes_acesso (pendente)
                                            │
você abre docs/admin.html, faz login ───────┤ lista pendentes (RLS: só admin)
                                            │
              ┌── Aprovar ──► Edge Function aprovar-acesso
              │                 1. valida seu JWT + eh_admin()
              │                 2. cria usuário Auth (senha temporária forte)
              │                 3. admin_aprovar(email, nome) → 3 meses
              │                 4. marca aprovada (+ log)
              │                 5. devolve mensagem pronta + link WhatsApp
              └── Recusar ──► marca recusada (+ log), mensagem gentil pronta
```

Peças entregues:

| Peça | Arquivo |
|---|---|
| Tabela + RLS + anti-spam + log | `supabase-aprovacao-v10.sql` |
| Edge Function | `supabase/functions/aprovar-acesso/index.ts` |
| Painel admin | `repo-src/docs/admin.html` (vai ao ar com o próximo push de `docs/`) |

## 2. Deploy — os 3 cliques que faltam (seus, ~5 min)

### 2.1 Rodar o SQL

1. Supabase → projeto `xqvlordqozyhqsvzovcb` → **SQL Editor** → New query.
2. Colar o conteúdo inteiro de `supabase-aprovacao-v10.sql` → **Run**.
3. Conferir o resultado no fim: `anon` só com INSERT nas 5 colunas do
   formulário; `authenticated` com SELECT + UPDATE nas 4 colunas de
   decisão; nenhum DELETE.
4. Idempotente: rodar de novo não duplica nem apaga solicitação.
   Pré-requisito: `supabase-planos.sql` já rodado (é ele que cria
   `admin_aprovar`; sem ele o último `grant` do arquivo acusa erro —
   rode o planos primeiro e repita este).

### 2.2 Deploy da Edge Function (dashboard, sem CLI)

1. Supabase → **Edge Functions** → **Deploy a new function**
   (se pedir o método, escolha o editor no navegador / "Via Editor").
2. Nome da função: exatamente **`aprovar-acesso`** (o painel chama
   `/functions/v1/aprovar-acesso`).
3. Apagar o código de exemplo e colar o conteúdo inteiro de
   `supabase/functions/aprovar-acesso/index.ts` → **Deploy**.
4. **Secrets: nenhum pra criar.** `SUPABASE_URL`, `SUPABASE_ANON_KEY`
   e `SUPABASE_SERVICE_ROLE_KEY` são injetados automaticamente pela
   plataforma em toda Edge Function. Nunca cole a service_role no
   código, no painel ou em qualquer arquivo do repo.
5. Opcional, quando sair release nova do app: Edge Functions →
   **Secrets** → adicionar `ERPOCKET_APK_URL` com o link novo
   (padrão embutido: release `v0.8.1`). Trocar o secret não exige
   redeploy do código, só vale pra próxima aprovação.
6. Deixe o **Verify JWT** ligado (padrão): o painel já manda seu JWT,
   e a função valida admin por cima disso. Não precisa mexer em
   `supabase/config.toml`.

Alternativa com CLI (se um dia instalar): `supabase functions deploy
aprovar-acesso` a partir de `~/workspace/erpocket/`. O arquivo é
autossuficiente (sem imports), então os dois caminhos funcionam.

### 2.3 Publicar o painel

`repo-src/docs/admin.html` já está no lugar; entra no ar no próximo
commit/push de `docs/` (GitHub Pages), em
`https://nicolassugai.github.io/erpocket/admin.html`. Não é linkado
na landing de propósito, mas **a URL não é a proteção** — quem abrir
vê só a tela de login; sem sua conta, RLS não entrega nenhuma
solicitação e a função recusa aprovar.

### 2.4 Teste ponta a ponta (antes de divulgar)

1. Enviar uma solicitação de teste (pela landing já integrada, ou
   direto: SQL Editor → `insert into public.solicitacoes_acesso
   (nome,email,whatsapp,tipo_negocio,o_que_vende) values ('Teste',
   'seu-email-de-teste@exemplo.com','11999999999','MEI','teste');`
   — use um e-mail seu que **não** seja o de admin).
2. Abrir o painel, login com `devsugainicolasd@gmail.com`, conferir
   a pendente, **Aprovar** → mensagem pronta com senha temporária.
3. Instalar/abrir o app, entrar com o e-mail de teste + senha
   temporária → app pede trocar a senha → Configurações mostra
   Acesso Antecipado, ~90 dias.
4. Clicar **Aprovar** de novo na mesma (filtro Aprovadas não tem
   botão; o teste de idempotência é aprovar uma recusada e recusar
   uma aprovada — o segundo deve ser recusado com explicação).
5. Limpar o teste: Authentication → Users → apagar o usuário de
   teste; SQL: `delete from public.solicitacoes_acesso where email =
   'seu-email-de-teste@exemplo.com';` (o log cai junto, cascade).

## 3. Segurança — o que protege o quê

- **Landing/anon**: privilégio de INSERT só nas 5 colunas do
  formulário + policy com validação (formato de e-mail, tamanhos,
  WhatsApp 10–13 dígitos) + trigger que força `status='pendente'`,
  zera campos de decisão e normaliza o e-mail. Anon **não lê nada**
  (sem policy de SELECT): ninguém lista quem pediu acesso.
- **Anti-spam no banco**: no máximo 1 pendente por e-mail (índice
  único parcial), 3 pedidos por e-mail em 7 dias, teto global de
  60 pedidos/hora, e quem já foi aprovado não entra de novo na fila.
  Corrida de cliques simultâneos é serializada por advisory lock.
- **Painel**: só publishable key (pública, a mesma do app), sessão
  em `sessionStorage` (fecha a aba, acabou), campos da solicitação
  escapados antes de ir pra tela (nome malicioso não vira script).
- **Edge Function**: exige JWT válido **e** e-mail do admin **e**
  `eh_admin()` verdadeiro no banco. A publishable key sozinha não
  aprova ninguém. `service_role` só da variável de ambiente; nunca
  logada nem devolvida. CORS restrito ao GitHub Pages (+ localhost
  pra teste).
- **Senha temporária**: 16 caracteres, Web Crypto, sem caracteres
  ambíguos. Existe só na resposta pro seu painel — não é gravada em
  tabela nem log. Perdeu? Authentication → Users → redefinir.
- **Idempotência**: aprovar duas vezes não duplica usuário, **não
  troca a senha de quem já existe** e **não rebaixa** quem já tem
  plano ativo (Pro pagante/cortesia) pra Antecipado — nesses casos a
  mensagem orienta usar a senha que a pessoa já tem. Recusar quem já
  foi aprovado é bloqueado (revogar é `admin_bloquear`, outra coisa).
- **Auditoria**: `solicitacoes_acesso_log` registra criada/aprovada/
  recusada/reaberta com ator e observação; só admin lê, só trigger
  escreve.

Riscos residuais, honestos:

- O formulário público é um INSERT anon: dá pra encher a fila com
  pedidos falsos até o teto de 60/hora. Mitigação atual é o teto +
  você só aprova quem reconhece. Se virar problema: captcha
  (Turnstile/hCaptcha free) na landing ou aprovação só de e-mails
  previamente convidados — nenhum dos dois custa dinheiro, mas é
  trabalho; só com dor real.
- Erro de "já registrado" revela que um e-mail já pediu/foi
  aprovado (enumeração). A landing deve tratar **qualquer** recusa
  com a mesma mensagem genérica (§5), o que reduz isso a quase nada.
- Painel e função dependem da sua senha do Supabase Auth ser forte e
  só sua — ela agora aprova contas. 2FA na conta Supabase, se ainda
  não tiver, vale ligar.

## 4. Limites (o que isto NÃO faz)

- **Não envia e-mail nem WhatsApp sozinho.** E-mail automático
  depende de SMTP próprio (o do Supabase Free é limitado e não é pra
  produção — OPERACAO.md §2.3: Resend/Brevo free antes de ~20
  usuários). Hoje o caminho é a mensagem pronta: copiar ou tocar no
  botão que abre o WhatsApp da pessoa com o texto preenchido. Isso
  também é bom: a senha temporária não viaja por e-mail sem você ver.
- Não cobra nada: Pro continua Pix manual + `admin_liberar_pro`.
  Quem pede acesso aqui entra no **Acesso Antecipado grátis**;
  pagante que já tem conta não deve ser aprovado por aqui (a função
  protege o plano dele, mas o fluxo certo é o do OPERACAO.md §4).
- Teto de contas do Free (150, OPERACAO.md §2.3) continua valendo:
  aprovação automática não cria vaga — perto do teto, recuse/segure
  a fila em vez de aprovar.
- Se o Supabase Free pausar por inatividade, painel e função param
  junto com o resto (uso diário evita a pausa).

## 5. Landing — especificação da troca do formulário (outro passo integra)

Hoje o `#acessoForm` monta um `mailto:` (index.html, fim do arquivo).
Troca: no submit, INSERT direto na tabela via REST com a publishable
key; **fallback** pro mailto atual se a rede falhar. Sem editar
layout nem campos (nome, e-mail, WhatsApp, tipo, o que vende já são
exatamente as 5 colunas).

```js
// no lugar do window.location.href = 'mailto:...' atual
var SUPABASE_URL = 'https://xqvlordqozyhqsvzovcb.supabase.co';
var SUPABASE_KEY = 'sb_publishable_8K_oHbfDS1PnuesJyIssdw_tkmGHTsN';
fetch(SUPABASE_URL + '/rest/v1/solicitacoes_acesso', {
  method: 'POST',
  headers: {
    'apikey': SUPABASE_KEY,
    'authorization': 'Bearer ' + SUPABASE_KEY,
    'content-type': 'application/json',
    'prefer': 'return=minimal'   // anon não pode ler de volta; sem isso dá erro
  },
  body: JSON.stringify({
    nome: nome, email: email, whatsapp: whats,
    tipo_negocio: tipo, o_que_vende: vende
    // SÓ estes 5 campos: status/datas são do servidor; mandar a mais = 403
  })
}).then(function(r){
  if (r.ok || r.status === 409) {
    // 409 = já existe pendente/aprovado deste e-mail.
    // MESMA mensagem nos dois casos (não revelar qual):
    mostrarSucesso('Pedido recebido! Se seu perfil for selecionado, ' +
      'você recebe o acesso no WhatsApp/e-mail informado.');
  } else { fallbackMailto(); }
}).catch(fallbackMailto);
```

Regras da integração:

1. `fallbackMailto()` = comportamento atual, intacto. Se o INSERT
   falhar por rede/servidor, a pessoa não perde o pedido.
2. Atualizar o texto miúdo sob o formulário: sai "seu aplicativo de
   e-mail abre… Nada fica salvo nesta página", entra algo como
   "Seu pedido fica registrado pra análise e usamos esses dados só
   pra falar com você sobre o acesso" + links de privacidade/termos
   que já estão lá. (A política de privacidade precisa cobrir a
   solicitação guardada no Supabase — conferir na integração.)
3. Botão desabilita durante o envio (evita duplo clique; o banco
   também barra duplicata, mas a UX agradece).
4. Opcional barato anti-robô: campo honeypot escondido; se vier
   preenchido, finge sucesso e não envia. O teto de 60/hora no banco
   já segura flood.
5. Só ligar o INSERT depois do §2.1 (SQL rodado) — antes disso todo
   envio cai no fallback mailto, que é o comportamento de hoje:
   integração pode ir ao ar em qualquer ordem sem quebrar o pedido.

## 6. Operação no dia a dia

- **Diário (1 min)**: abrir o painel, pendentes → aprovar/recusar →
  enviar a mensagem (botão WhatsApp já abre a conversa certa).
- **Quem perdeu a senha temporária**: Authentication → Users →
  usuário → redefinir senha → reenviar mensagem com a nova.
- **Reconsiderar uma recusada**: filtro Recusadas → "Aprovar mesmo
  assim" (o log registra a virada).
- **Auditoria**: `select * from public.solicitacoes_acesso_log order
  by criado_em desc limit 50;` no SQL Editor.
- **Release nova do app**: atualizar o secret `ERPOCKET_APK_URL`
  (§2.2.5) pra mensagem apontar pro APK novo.

# API do Erpocket (v0.10) — documentação

> **Status: pronta no papel e no código, ainda NÃO está no ar.**
> Falta o passo de deploy no fim deste documento (SQL + 2 funções).
> Nada aqui deve ser prometido a usuário antes disso ser feito e testado.

## Para quem serve

Para o autônomo/MEI conectar o Erpocket com as ferramentas que ele já usa,
sem digitar tudo duas vezes:

- **Site/loja própria** cria o pedido no Erpocket quando vende online
  (o pedido cai no app como "novo", pra conferir — não mexe em estoque
  nem no financeiro sozinho).
- **Planilha** (Google Sheets, Excel, script) lê as vendas e o resumo do
  período.
- **Automação** (n8n, Make, Zapier, script próprio) lança receita/despesa
  e recebe aviso na hora via webhook quando uma venda acontece ou um
  pagamento é confirmado.

O que a API **não** faz, de propósito: não apaga nada, não edita venda
existente, não expõe CPF/CNPJ, telefone ou e-mail de cliente, não emite
nota, não movimenta dinheiro. Escopo pequeno = estrago pequeno se uma
chave vazar.

## Endereço base

```
https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/api
```

Todas as rotas abaixo são relativas a esse endereço. Respostas em JSON,
erros em português.

## Autenticação

Toda chamada leva a chave de API no header:

```
X-Erpocket-Key: erp_live_xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx
```

A chave é gerada no app em **Configurações → API e integrações** e aparece
**uma única vez**. Depois disso, nem o dono consegue reler — no servidor
fica só o hash (SHA-256) dela. Perdeu? Revoga e gera outra.

Regras de ouro:

- A chave é uma senha. Guarde em variável de ambiente do seu servidor,
  nunca no código, nunca no Git, nunca no navegador do cliente (JavaScript
  de site público expõe a chave pra qualquer visitante — chame a API do
  seu servidor, não do front-end).
- Uma chave por integração ("minha loja", "planilha"), com o mínimo de
  escopos. Vazou uma, revoga só ela.
- Revogar no app corta o acesso **na próxima chamada**, sem espera.

## Escopos

| Escopo | Permite | Por quê separado |
|---|---|---|
| `vendas:ler` | `GET /v1/vendas`, `GET /v1/vendas/resumo` | Planilha/relatório só precisa ler. Chave vazada não cria nada. Leitura nunca é bloqueada por plano vencido (exportar é direito do dono). |
| `pedidos:criar` | `POST /v1/pedidos` e consultar os pedidos criados via API (`GET /v1/pedidos`) | Loja/site só injeta pedido novo. Não lê o histórico de vendas nem o financeiro. |
| `lancamentos:criar` | `POST /v1/lancamentos` | Automação financeira lança receita/despesa sem enxergar vendas nem clientes. |

Não existe escopo de apagar/editar. Máximo de **5 chaves ativas** por conta.

Escrita (`pedidos:criar`, `lancamentos:criar`) exige conta com plano que
pode editar — a mesma trava do app. Conta em somente leitura continua
podendo **ler** vendas, mas recebe `403 plano_somente_leitura` ao tentar
escrever.

## Endpoints

### `GET /v1/ping` — testar a chave

```bash
curl https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/api/v1/ping \
  -H "X-Erpocket-Key: erp_live_SUA_CHAVE"
```

```json
{ "ok": true, "chave": "erp_live_Ab3dEf", "nome": "minha loja",
  "escopos": ["pedidos:criar"], "pode_escrever": true }
```

### `GET /v1/vendas` — listar vendas (`vendas:ler`)

Parâmetros: `desde` e `ate` (AAAA-MM-DD; padrão: últimos 30 dias),
`limite` (1–100; padrão 50). Mais recentes primeiro.

```bash
curl "https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/api/v1/vendas?desde=2026-12-01&ate=2026-12-15&limite=50" \
  -H "X-Erpocket-Key: erp_live_SUA_CHAVE"
```

```json
{
  "dados": [
    { "id": "9b1c…", "data": "2026-12-15", "quantidade": 2, "total": 89.90,
      "produto": "Camiseta preta M", "cliente": "Maria" }
  ],
  "periodo": { "desde": "2026-12-01", "ate": "2026-12-15" },
  "limite": 50
}
```

Só nome do cliente/produto — sem documento, telefone ou e-mail.

### `GET /v1/vendas/resumo` — total do período (`vendas:ler`)

```bash
curl "https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/api/v1/vendas/resumo?desde=2026-12-01&ate=2026-12-31" \
  -H "X-Erpocket-Key: erp_live_SUA_CHAVE"
```

```json
{ "periodo": { "desde": "2026-12-01", "ate": "2026-12-31" },
  "quantidade_vendas": 42, "total": 3810.50 }
```

### `POST /v1/pedidos` — criar pedido da loja/site (`pedidos:criar`)

`codigo_externo` é o número do pedido no seu site e é **obrigatório**:
se a chamada repetir (retry de rede, por exemplo), o Erpocket reconhece
o mesmo código e devolve o pedido existente com `"duplicado": true`,
sem criar outro.

```bash
curl -X POST https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/api/v1/pedidos \
  -H "X-Erpocket-Key: erp_live_SUA_CHAVE" \
  -H "Content-Type: application/json" \
  -d '{
    "codigo_externo": "loja-1042",
    "cliente_nome": "Maria Silva",
    "data": "2026-12-15",
    "itens": [
      { "nome": "Camiseta preta M", "quantidade": 2, "preco_unitario": 44.95 }
    ]
  }'
```

Resposta `201`:

```json
{ "id": "7f2a…", "codigo_externo": "loja-1042", "status": "novo",
  "total": 89.90, "data": "2026-12-15", "duplicado": false }
```

O pedido aparece no app para conferência (mesmo fluxo dos pedidos de
marketplace). Ele **não** baixa estoque nem vira lançamento sozinho —
quem confirma é o dono, no app. `data` é opcional (padrão: hoje);
1 a 50 itens.

### `GET /v1/pedidos` — consultar pedidos criados via API (`pedidos:criar`)

```bash
curl "https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/api/v1/pedidos?codigo_externo=loja-1042" \
  -H "X-Erpocket-Key: erp_live_SUA_CHAVE"
```

Sem `codigo_externo`, lista os 50 mais recentes criados via API.

### `POST /v1/lancamentos` — lançar receita/despesa (`lancamentos:criar`)

Envie o header `Idempotency-Key` com um código único seu (ex.: o id da
transação na origem) para retry não duplicar.

```bash
curl -X POST https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/api/v1/lancamentos \
  -H "X-Erpocket-Key: erp_live_SUA_CHAVE" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: gateway-tx-98765" \
  -d '{
    "tipo": "receita",
    "descricao": "Venda no site",
    "categoria": "Vendas online",
    "valor": 89.90,
    "data": "2026-12-15",
    "pago": true
  }'
```

Resposta `201`:

```json
{ "id": "c41d…", "tipo": "receita", "valor": 89.90,
  "data": "2026-12-15", "pago": true, "duplicado": false }
```

`tipo`: `receita` ou `despesa`. `pago: false` (padrão) entra como conta
a receber/pagar. `categoria` e `data` são opcionais.

## Erros

Formato único:

```json
{ "erro": { "codigo": "escopo_insuficiente",
            "mensagem": "Esta chave não tem o escopo vendas:ler. Gere uma chave com esse escopo no app." } }
```

| HTTP | `codigo` | Significado |
|---|---|---|
| 401 | `chave_invalida` | Header ausente, formato errado ou chave inexistente |
| 401 | `chave_revogada` | Chave foi revogada no app |
| 403 | `escopo_insuficiente` | Chave válida, sem o escopo da rota |
| 403 | `plano_somente_leitura` | Escrita com plano vencido/bloqueado (leitura segue liberada) |
| 404 | `nao_encontrado` | Rota inexistente |
| 405 | `metodo_nao_permitido` | Rota existe, método não |
| 413 | `corpo_muito_grande` | Corpo acima de 16 KB |
| 422 | `dados_invalidos` | Campo faltando/fora do formato (mensagem diz qual) |
| 429 | `limite_excedido` | Rate limit; respeite o header `Retry-After` |
| 500 | `erro_interno` | Erro nosso; tente de novo (com idempotência, retry é seguro) |

## Limite de chamadas (rate limit)

Por chave: **30 chamadas/minuto** e **2.000/dia**. É folga de sobra para
loja (pedido é evento, não polling) e planilha (ler de hora em hora usa
24/dia). Quem precisa de "tempo real" deve usar webhook, não ficar
perguntando. Ao estourar: `429` com `Retry-After` em segundos.

## Webhooks

Em vez de ficar perguntando, seu servidor recebe um POST quando acontece:

| Evento | Quando |
|---|---|
| `venda.criada` | Uma venda é registrada no Erpocket (app sincronizou) |
| `pagamento.confirmado` | Um pagamento (Pix/boleto) muda para confirmado |

Cadastro no app: **Configurações → API e integrações → Webhooks**
(URL + eventos; máximo 3 por conta). Ao cadastrar, o app mostra o
**segredo** (`whsec_…`) uma única vez — guarde no seu servidor.

### O que chega

```http
POST /seu-endpoint
Content-Type: application/json
X-Erpocket-Event: venda.criada
X-Erpocket-Delivery: 3d9e…          (id da entrega — deduplique por ele)
X-Erpocket-Timestamp: 1765800000     (segundos)
X-Erpocket-Signature: sha256=ab12…   (HMAC, ver abaixo)

{
  "id": "3d9e…",
  "evento": "venda.criada",
  "criado_em": "2026-12-15T14:03:22.000Z",
  "dados": { "venda_id": "9b1c…", "data": "2026-12-15",
             "quantidade": 2, "total": 89.90 }
}
```

`pagamento.confirmado` traz `dados: { pagamento_id, tipo, valor,
data_confirmacao }`. Payload mínimo de propósito: sem nome/CPF/telefone
de cliente, sem código Pix. Precisa de detalhe? Busque na API com uma
chave `vendas:ler`.

### Conferir a assinatura (obrigatório)

`X-Erpocket-Signature` = `sha256=` + HMAC-SHA256 em hex, usando o
segredo como chave, sobre o texto `"<timestamp>.<corpo cru>"`.
Confira **antes** de confiar no conteúdo, compare em tempo constante e
recuse timestamp com mais de 5 minutos (anti-replay). Exemplo Node:

```js
import crypto from "node:crypto";

function assinaturaValida(segredo, timestamp, corpoCru, assinaturaRecebida) {
  if (Math.abs(Date.now() / 1000 - Number(timestamp)) > 300) return false;
  const esperada = "sha256=" + crypto
    .createHmac("sha256", segredo)
    .update(`${timestamp}.${corpoCru}`)
    .digest("hex");
  const a = Buffer.from(esperada), b = Buffer.from(assinaturaRecebida ?? "");
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}
// corpoCru = corpo EXATO recebido (string/Buffer), sem re-serializar o JSON.
```

### Entrega e retry

- Responda qualquer `2xx` rápido (timeout de 5s). Processe depois, se
  for demorar.
- Falha (timeout, conexão, não-2xx, redirect — redirect **não** é
  seguido): novas tentativas após **1min, 5min, 30min, 2h e 12h**
  (6 tentativas no total), depois a entrega é marcada como falha.
- A mesma entrega pode chegar mais de uma vez (ex.: seu servidor
  processou mas a resposta se perdeu). Deduplique pelo `id` da entrega.
- A URL precisa ser `https://` pública, porta 443, sem IP privado/
  localhost. Trocar o segredo: botão "rotacionar" no app — o antigo
  para de valer na hora.

## Segurança — como foi desenhada

- **Chave**: 32 bytes aleatórios do gerador criptográfico (256 bits),
  formato `erp_live_…`. No banco, só o SHA-256 dela + prefixo visível
  (`erp_live_Ab3dEf`, pra identificar na lista). Sem salt porque salt
  protege senha fraca; chave aleatória de 256 bits não se adivinha
  nem com hash rápido. Vazamento do banco não revela chave utilizável.
- **Segredo de webhook nunca é gravado**: ele é derivado, dentro da
  Edge Function, de um segredo-mestre que só existe como variável de
  ambiente do servidor. Banco vazado, sozinho, não permite forjar
  assinatura. Rotação muda a versão e invalida o segredo anterior.
- **Escopos mínimos** e sem rota de apagar/editar (ver tabela acima).
- **Revogação imediata**, checada a cada chamada (sem cache).
- **Rate limit** por chave + log de uso das chamadas autenticadas
  (rota, status, horário — sem corpo da requisição, sem chave, sem IP
  cru), retido por 90 dias. Chamada com chave inválida não gera log,
  pra ninguém encher o banco chamando sem autenticação.
- **SSRF**: webhook só https público, porta 443, sem credencial
  embutida, IP privado/reservado/metadata bloqueado no cadastro e
  conferido de novo no envio (DNS), redirect não seguido.
  Limite honesto: entre conferir o DNS e conectar, um DNS malicioso
  poderia trocar a resposta (rebinding) — risco residual aceito nesta
  versão; a URL é cadastrada pelo próprio dono da conta.
- **`service_role` só dentro da Edge Function** (variável de ambiente
  do Supabase). Nunca vai pro app, site ou cliente. O app continua com
  publishable key + JWT e RLS por usuário; o hash da chave nem o dono
  consegue ler pelo app (privilégio por coluna).
- **Sem CORS liberado**: a API é servidor-a-servidor. Chamar do
  navegador expõe a chave — não faça.

## Limites honestos do plano gratuito (custo zero)

A API roda no Supabase Free atual. Sem sair no prejuízo significa
aceitar estes tetos (valores do plano gratuito em dez/2026 — conferir
antes de prometer):

- **500 mil invocações/mês** de Edge Function para o projeto inteiro
  (app + API + webhooks). O rate limit por chave protege isso; com
  dezenas de usuários integrados ainda sobra. Centenas, não.
- **Banco de 500 MB**: logs de API e entregas têm poda de 90 dias
  justamente por isso.
- **Projeto pausa após ~1 semana sem atividade**: se ninguém usar o
  Erpocket por uma semana, a API para de responder até o projeto ser
  restaurado no painel. Com usuários ativos todo dia, não pausa.
- **Sem backup automático e sem SLA** no free. Webhook tem retry de
  ~14h no total; passou disso, a entrega se perde (o dado continua no
  app — webhook é aviso, não é a fonte da verdade).
- Primeira chamada após um tempo pode demorar um pouco mais
  (cold start da função).

Quando houver receita, o primeiro upgrade que a API pede é o Supabase
Pro (sem pausa, mais invocações) — pago com dinheiro já recebido,
pela regra da casa.

---

## Deploy (passo do Nicolas — uma vez só)

Pré-requisitos já rodados no projeto: `supabase-schema.sql`,
`supabase-planos.sql`, `supabase-sync-v09.sql`.

### 1. Banco

Supabase → **SQL Editor** → colar `supabase-api-v10.sql` inteiro → **Run**.
A conferência no fim mostra as 4 tabelas novas com 0 linhas.

### 2. Segredos do servidor

Gerar dois segredos diferentes (nunca reutilizar, nunca commitar):

```bash
openssl rand -hex 32   # ERPOCKET_WEBHOOK_MASTER_SECRET
openssl rand -hex 32   # ERPOCKET_DISPATCH_SECRET
```

Guardar os dois no gerenciador de senhas. ⚠️ Trocar o
`ERPOCKET_WEBHOOK_MASTER_SECRET` depois invalida o segredo de **todos**
os webhooks cadastrados (cada um teria que rotacionar no app).

### 3. Publicar as funções (CLI do Supabase)

Na pasta `~/workspace/erpocket/supabase/` (já tem `config.toml` e
`functions/` prontos):

```bash
npx supabase login
npx supabase link --project-ref xqvlordqozyhqsvzovcb
npx supabase secrets set ERPOCKET_WEBHOOK_MASTER_SECRET=<segredo-1> ERPOCKET_DISPATCH_SECRET=<segredo-2>
npx supabase functions deploy api --no-verify-jwt
npx supabase functions deploy webhook-dispatcher --no-verify-jwt
```

`--no-verify-jwt` é intencional: quem autentica é a chave de API
(rota de webhook valida o JWT do app por dentro) e o segredo de
disparo, respectivamente. `SUPABASE_URL`, `SUPABASE_ANON_KEY` e
`SUPABASE_SERVICE_ROLE_KEY` a plataforma injeta sozinha — não criar.

### 4. Agendar o dispatcher de webhooks (pg_cron + pg_net)

SQL Editor, trocando `<segredo-2>` pelo `ERPOCKET_DISPATCH_SECRET`.
O segredo fica no Vault do Supabase, não em arquivo:

```sql
create extension if not exists pg_cron;
create extension if not exists pg_net;
select vault.create_secret('<segredo-2>', 'erpocket_dispatch_secret');

select cron.schedule('erpocket-webhooks', '* * * * *', $$
  select net.http_post(
    url := 'https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/webhook-dispatcher',
    headers := jsonb_build_object(
      'Content-Type', 'application/json',
      'X-Erpocket-Dispatch-Secret',
      (select decrypted_secret from vault.decrypted_secrets
        where name = 'erpocket_dispatch_secret')),
    body := '{}'::jsonb);
$$);
```

Isso chama o dispatcher a cada minuto (~43 mil invocações/mês, dentro
das 500 mil do free). Sem este passo, a API funciona, mas webhook
nunca sai da fila.

### 5. Testar (antes de anunciar)

Enquanto a tela do app não existe, gerar uma chave de teste pelo SQL
Editor (trocar `<seu-user-id>` pelo id da sua conta em
Authentication → Users):

```sql
select set_config('request.jwt.claims',
  json_build_object('sub', '<seu-user-id>', 'role', 'authenticated')::text, false);
select * from public.gerar_api_chave('teste', array['vendas:ler','pedidos:criar']);
```

Com a chave retornada: `GET /v1/ping`, `GET /v1/vendas`,
`POST /v1/pedidos` duas vezes com o mesmo `codigo_externo`
(segunda tem que vir `"duplicado": true`), revogar a chave no SQL
(`select public.revogar_api_chave('<id>')` com o mesmo `set_config`)
e confirmar que o ping passa a dar `401 chave_revogada`.
Webhook: cadastrar uma URL de teste https (ex.: webhook.site) direto
na tabela pelo SQL Editor, registrar uma venda no app e conferir a
chegada em até 1 minuto + linha `entregue` em `webhook_entregas`.

Só depois disso a API pode ser anunciada como disponível.

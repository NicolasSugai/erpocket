# Erpocket — integração Mercado Livre + Shopee (base v0.10)

> Estado: **base pronta no servidor, desligada** (`config_app.recursos.marketplaces=false`).
> Nada liga sozinho: falta o cadastro de desenvolvedor do Nicolas nas duas
> plataformas + secrets no Supabase + teste com conta real. Enquanto isso, a
> importação manual assistida continua sendo o caminho oficial no app.
>
> Pesquisa feita em 15/12/2026. Os domínios oficiais
> (`developers.mercadolivre.com.br`, `open.shopee.com`) bloquearam leitura
> automatizada nesta sessão; as afirmações abaixo vêm de fontes públicas
> recentes que citam a documentação oficial (URLs no fim) e tudo que não pôde
> ser confirmado está marcado **TODO confirmar no console**. Não prometer ao
> usuário final nada além do que está em "o que já funciona hoje".

## 1. Solução escolhida e por quê

**Um aplicativo de desenvolvedor do Erpocket em cada marketplace; cada
vendedor autoriza a própria loja** (OAuth oficial). Tokens ficam **só no
servidor** (Supabase Edge Functions), cifrados; o app Android nunca vê token,
client_secret nem senha de marketplace.

Por que assim:

- É o modelo oficial das duas plataformas e o único que escala para vários
  usuários do Erpocket sem pedir senha de ninguém (pedir senha = risco,
  quebra de termos e fim da confiança).
- Reaproveita o que já existe: `integracoes_marketplace` (RLS sem policy =
  só servidor), `pedidos_market` com índice único anti-duplicidade
  `(user_id, origem, codigo)` e o fluxo manual completo no app
  (novo → separando → enviado → concluído com venda/baixa/lançamento).
- Custo zero no desenho atual: Edge Functions + polling espaçado cabem no
  free tier (conta na §8). Sem servidor novo, sem custo fixo — regra
  "sem eu sair no prejuízo".
- **Ordem: Mercado Livre primeiro** (cadastro gratuito, sem aprovação de
  parceiro conhecida), **Shopee depois** (aprovação + exigência de empresa
  no Brasil, ver §3.2 — é o gargalo real, pedir cedo).

Peças entregues nesta base:

| Peça | Arquivo |
|---|---|
| SQL idempotente (states OAuth, logs, eventos, mapa SKU, RPC de status) | `supabase-marketplaces-v10.sql` |
| Código compartilhado (AES-GCM, assinatura Shopee, clientes ML/Shopee) | `supabase/functions/_shared/marketplaces.ts` |
| OAuth (iniciar/callback ML/callback Shopee/desconectar) | `supabase/functions/marketplace-oauth/` |
| Sync de pedidos (manual pelo app ou cron) | `supabase/functions/marketplace-sync/` |
| Webhooks (ML orders_v2, Push Shopee) | `supabase/functions/marketplace-webhook/` |

## 2. Como funciona (fluxo completo)

### 2.1 Conectar (OAuth oficial, sem senha)

1. No app, Configurações → Marketplaces → **Conectar**. O app chama
   `POST /functions/v1/marketplace-oauth/iniciar` com o JWT do usuário e
   recebe uma URL.
2. O app abre a URL no **navegador do sistema**. O vendedor entra e autoriza
   **na página do próprio marketplace**, com a conta dele.
3. O marketplace redireciona para o callback da Edge Function com um código
   temporário. A função confere o `state` anti-CSRF (hash no banco, 10 min,
   uso único; ML ainda usa PKCE S256), troca código→tokens **no servidor**,
   cifra e guarda. O celular só vê a página "conectado".

**Mercado Livre:** autorização em `auth.mercadolivre.com.br/authorization`
(`response_type=code`, `client_id`, `redirect_uri` idêntica à cadastrada,
`state`, PKCE); troca e refresh em `POST api.mercadolibre.com/oauth/token`.
Access token ~6 h; refresh token ~6 meses e **de uso único** (cada renovação
devolve um novo — o código grava o par novo antes de qualquer outra chamada
e nunca renova em paralelo). Quem autoriza precisa ser a **conta principal**
da loja; usuário operador/colaborador é recusado.

**Shopee:** link de autorização assinado (`/api/v2/shop/auth_partner` com
`partner_id`, `timestamp`, `sign` HMAC-SHA256 e `redirect`); o vendedor
escolhe a validade da autorização (**7 a 365 dias**); a Shopee devolve
`code` (~10 min, uso único) + `shop_id`; troca em
`POST /api/v2/auth/token/get`; refresh em `/api/v2/auth/access_token/get`.
Access token ~4 h, refresh ~30 dias. Toda chamada de loja é assinada:
`sign = HMAC-SHA256(partner_key, partner_id+path+timestamp+access_token+shop_id)`.

### 2.2 Onde os tokens ficam

- Tabela `public.integracoes_marketplace`, **RLS ligada e nenhuma policy**:
  cliente (app/site) não lê nem escreve — só Edge Function com service_role.
- Tokens cifrados com **AES-256-GCM** (IV aleatório por token), chave de
  32 bytes no secret `MARKETPLACE_TOKEN_KEY` das Edge Functions. Vazou o
  banco sem a chave → tokens ilegíveis. Perdeu a chave → todos reconectam
  (guardar cópia no gerenciador de senhas).
- O app enxerga só a RPC `marketplace_status()`: canal, status, conta,
  último sync, último erro, validade da autorização. **Nenhum token.**
- Client secret / partner key: só em secrets do Supabase. Nunca no app,
  nunca no repo, nunca em chat/print.

### 2.3 Refresh automático

Antes de cada sync, se o access token vence em <5 min, a função renova com
o refresh token e grava o par novo cifrado. Se o refresh falhar (revogação,
troca de senha/secret, autorização vencida), a integração vira `expirado` e
a tela mostra "A autorização venceu. Toque em Reconectar." — sem erro técnico.

### 2.4 Importação de pedidos (sem duplicar)

- **Chave anti-duplicidade:** `(user_id, origem, codigo)` — código do pedido
  no marketplace (`id` do ML, `order_sn` da Shopee). Sync repetido,
  webhook + polling ao mesmo tempo, reimportação: tudo cai no mesmo registro
  (select → insert/patch; o índice único é a última linha de defesa).
- **Não regride o trabalho do usuário:** status só avança
  (novo → separando → enviado); cancelamento sempre entra; pedido já
  **concluído** no Erpocket nunca volta atrás nem tem valores sobrescritos.
- **Pedido não pago não entra** (ML `payment_required`/`payment_in_process`;
  Shopee `UNPAID`): evita separar/enviar sem pagamento. Quando pagar, o
  próximo sync/webhook traz.
- **Itens:** nome, qtd, preço e SKU (`seller_sku` no ML;
  `item_sku`/`model_sku` na Shopee) vão para `pedidos_market.itens`.
  Com mapeamento em `marketplace_sku_map`, o item já entra vinculado ao
  produto do catálogo; sem mapeamento, vincula na conclusão, como no manual.
- **Taxas:** ML = soma do `sale_fee` dos itens (comissão; frete do vendedor
  ainda não somado — TODO com pedido real). Shopee = comissão+serviço do
  escrow quando disponível (estimativa até o repasse; se a chamada falhar,
  taxa = 0 — **nunca percentual inventado**).
- **Cliente:** apelido/nome que a API entrega. Sem coletar endereço/telefone
  nesta fase (LGPD: mínimo necessário). Na Shopee, sem IP na whitelist os
  dados sensíveis do comprador podem vir mascarados — aceitável aqui.

### 2.5 Status mapeados

Erpocket: `novo → separando → enviado → concluido` (+ `cancelado`).
A sincronização **nunca conclui sozinha**: `concluido` é a ação do usuário
que gera venda, baixa de estoque e lançamento — mesmo comportamento da
importação manual, sem risco de baixa dupla.

| Erpocket | Mercado Livre (order/shipment) | Shopee (order_status) |
|---|---|---|
| *(não entra)* | `payment_required`, `payment_in_process`, `confirmed`, `partially_paid` | `UNPAID` |
| `novo` | `paid` sem envio iniciado | `READY_TO_SHIP`, `INVOICE_PENDING` |
| `separando` | `paid` + shipment `ready_to_ship`/`handling` | `PROCESSED`, `RETRY_SHIP` |
| `enviado` | shipment `shipped`/`delivered` | `SHIPPED`, `TO_CONFIRM_RECEIVE`, `COMPLETED` |
| `cancelado` | `cancelled`, `invalid` | `CANCELLED` |

O status original fica em `pedidos_market.status_externo` para suporte.

### 2.6 Webhook + polling de segurança

- **ML:** tópicos de notificação configurados no app do DevCenter
  (`orders_v2` e `shipments` bastam). A notificação é só um aviso
  ("recurso X mudou"); a função valida `application_id` + `user_id` contra
  uma integração real, registra o evento (dedupe por `_id`), responde
  **200 rápido** (a doc pede ~500 ms; demora pode desativar o tópico) e
  dispara o sync, que busca a verdade na API. O ML não assina notificações
  segundo a doc pública — a defesa é nunca confiar no conteúdo.
- **Shopee:** Push Mechanism para a URL cadastrada, com assinatura no header
  `Authorization` (HMAC com a partner key — **TODO confirmar a fórmula exata
  na doc dentro do console**; se divergir, o webhook recusa e o polling cobre).
- **Polling:** `marketplace-sync` com `x-cron-secret` a cada **30 min**
  sincroniza todas as integrações conectadas (janela de 14 dias; Shopee
  limita a janela de `get_order_list`). Webhook perdido, função fora do ar,
  tópico desativado: o polling recupera. Botão "Sincronizar agora" chama o
  mesmo sync só para o usuário.
- Logs em `marketplace_sync_logs` (contagens e códigos, sem payload/PII);
  eventos crus mínimos em `marketplace_eventos` para dedupe/reprocesso.

## 3. Passo-a-passo de cadastro (Nicolas)

Pré-requisitos comuns: rodar `supabase-marketplaces-v10.sql` no SQL Editor;
gerar os secrets abaixo e cadastrar em Supabase → Edge Functions → Secrets
(**nunca** no app/repo/chat):

```
MARKETPLACE_TOKEN_KEY    base64 de 32 bytes aleatórios (gerar 1x; backup no gerenciador de senhas)
MARKETPLACE_CRON_SECRET  texto aleatório longo (disparo do polling)
APP_DEEP_LINK            opcional, ex.: erpocket://marketplaces
```

URLs públicas desta base (projeto `xqvlordqozyhqsvzovcb`):

```
ML redirect:      https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/marketplace-oauth/ml/callback
ML notificações:  https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/marketplace-webhook/ml
Shopee redirect:  https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/marketplace-oauth/shopee/callback
Shopee push:      https://xqvlordqozyhqsvzovcb.supabase.co/functions/v1/marketplace-webhook/shopee
```

Deploy das funções (Supabase CLI, na pasta `erpocket/`):
`supabase functions deploy marketplace-oauth marketplace-sync marketplace-webhook`
(o `config.toml` já marca `verify_jwt=false` nas três; a autenticação é manual).

### 3.1 Mercado Livre (fazer primeiro — gratuito)

1. Entrar em **developers.mercadolivre.com.br** (DevCenter) com a conta
   Mercado Livre **principal** que será dona do aplicativo do Erpocket
   (não conta de operador/colaborador). Se ainda não houver conta de
   desenvolvedor, o próprio portal guia a criação/vínculo.
2. **Minhas aplicações → Criar nova aplicação.** Nome: `Erpocket`;
   descrição curta e honesta: "ERP simples para autônomos: importa pedidos
   da loja para organizar vendas, estoque e financeiro." Site: a landing
   atual do Erpocket.
3. **Redirect URI:** colar exatamente a URL "ML redirect" acima
   (qualquer caractere a mais quebra a autorização).
4. **Escopos mínimos:** `read` + `offline_access` (refresh token).
   **Não** marcar `write` nesta fase — só leitura de pedidos; write entra
   quando houver envio de estoque/preço, com nova autorização dos usuários.
5. **PKCE:** ativar, se o formulário oferecer (o código já envia S256).
6. **Notificações:** callback = URL "ML notificações" acima; tópicos
   `orders_v2` e `shipments` apenas.
7. Criar e copiar **App ID** (= client_id) e **Secret Key** (= client_secret)
   para os secrets do Supabase: `ML_CLIENT_ID`, `ML_CLIENT_SECRET`,
   `ML_REDIRECT_URI` (a mesma URL do passo 3).
8. Testar: conectar uma loja real (a do próprio Nicolas ou de um tester
   Acesso Antecipado), fazer/aguardar um pedido pago e conferir a entrada
   em `pedidos_market` + log em `marketplace_sync_logs`. Só então ligar
   `config_app.recursos.marketplaces=true`.
9. TODO confirmar no console: se há revisão/aprovação para uso por
   terceiros, limites de requisição vigentes e o filtro de data exato de
   `/orders/search`. Nada disso bloqueia o teste com a própria loja.

### 3.2 Shopee Open Platform (pedir cedo — é o gargalo)

**Verdade incômoda primeiro:** no Brasil, segundo as fontes consultadas, a
conta de desenvolvedor **"vendedor individual" (CPF) está fechada**. Restam:

- **Registered Business Seller** (vendedor empresa): exige documentos de
  empresa válidos no Brasil (CNPJ) e ao menos 1 pedido nos últimos 30 dias.
  App do tipo **Seller In-house System** serve **só para a própria loja** —
  ótimo para testar, **não** serve para os usuários do Erpocket.
- **Third-party Partner** (ISV/empresa de software): é o caminho do produto
  (app tipo **ERP System** atende várias lojas; não acessa Chat/Ads).
  Exige empresa e aprovação da Shopee. **Sem CNPJ, a integração Shopee do
  produto fica bloqueada** até haver empresa ou parceria — nesse caso, ML +
  importação manual da Shopee é o que se pode prometer, sem vergonha.

Passo-a-passo (quando houver empresa):

1. Conta em **open.shopee.com** → Get Access; registrar o perfil de
   desenvolvedor como **Third-party Partner** (produto) — categoria errada
   não se corrige depois: permissões são fixadas pelo tipo de app e trocar
   significa criar outro app e nova aprovação. Preencher dados da empresa e
   enviar para aprovação (fontes citam de ~24 h a alguns dias úteis;
   TODO confirmar prazos vigentes).
2. Aprovado o perfil: **Console → App Management → App List → Create App**,
   categoria **ERP System**, nome `Erpocket`, descrição honesta do uso
   (importar pedidos das lojas autorizadas para o ERP do vendedor).
3. Criar gera **Test Partner ID/Key** (sandbox). Testar o fluxo inteiro no
   sandbox antes do Go Live — inclusive se a Shopee preserva o `state` na
   query do redirect (TODO no código) e a fórmula da assinatura do Push.
4. **Go Live:** enviar para revisão com descrição e telas do app; aprovado,
   surgem **Live Partner ID/Key**. Configurar no app:
   **Live Redirect URL Domain** = `xqvlordqozyhqsvzovcb.supabase.co`;
   **Push Mechanism** callback = URL "Shopee push" acima (eventos de pedido);
   **IP Whitelist**: o Supabase não oferece IP de saída fixo no free tier —
   sem whitelist, dados sensíveis do comprador podem vir mascarados
   (aceitável nesta fase; TODO confirmar impacto exato no console).
5. Secrets no Supabase: `SHOPEE_PARTNER_ID`, `SHOPEE_PARTNER_KEY` (Live),
   `SHOPEE_REDIRECT_URI` (URL "Shopee redirect" acima) e, se o console
   indicar host diferente do padrão do código, `SHOPEE_HOST`
   (Brasil: `openplatform.shopee.com.br` segundo fontes; global:
   `partner.shopeemobile.com` — TODO confirmar).
6. **Partner Key vence em ~180 dias** e precisa ser trocada no console +
   secret (sem reautorizar as lojas). Criar lembrete recorrente de 5 meses.
7. Testar com uma loja real autorizada (validade máxima, 365 dias) e só
   então ligar a feature flag.

## 4. O que já funciona hoje × o que liga depois

| Hoje (sem cadastro) | Depois do cadastro + secrets + teste |
|---|---|
| Importação manual assistida (colar JSON/CSV ou formulário) | Botão Conectar ML (e Shopee, se aprovado) |
| Tratamento completo: separando/enviado/concluído, venda, baixa de estoque, lançamento, cliente | Pedidos pagos entram sozinhos (webhook + polling 30 min) |
| Anti-duplicidade por origem+código também no manual | Status acompanha o marketplace sem regredir o trabalho manual |
| Taxa digitada pelo usuário | Taxa do canal preenchida (ML: comissão; Shopee: escrow estimado) |

Nada na landing/app deve anunciar "integração automática com Shopee" antes
da aprovação da Shopee. ML só anunciar depois do teste com loja real.

## 5. Limites e custos honestos

- **Supabase free:** polling de 30 min = ~1.440 invocações/mês (1 por ciclo,
  todas as lojas) + webhooks + syncs manuais — longe do teto de invocações
  do free tier; o risco conhecido continua sendo a **pausa por ociosidade**
  do projeto free (o polling frequente, aliás, ajuda a manter ativo) e a
  falta de backup automático. Cresceu usuário pagante → Pro sai da receita,
  pela regra do Nicolas.
- **ML:** cadastro e API gratuitos no que foi consultado; limites de
  requisição por vendedor existem (429 tratado: espera o próximo ciclo).
  Histórico de pedidos da API é limitado (~12 meses segundo fontes) —
  o Erpocket guarda o que importou.
- **Shopee:** sem custo de API conhecido, mas **aprovação + empresa** são o
  custo real; autorização do vendedor vence (máx. 365 dias) e partner key
  vence em ~180 dias — dois lembretes operacionais permanentes.
- **Escopo desta base:** só **importar pedidos e status**. Não publica
  anúncio, não sincroniza estoque/preço para o marketplace, não responde
  chat/perguntas, não emite etiqueta/NF. Cada um desses é fase própria,
  com escopo/permissão nova e nova autorização do usuário.

## 6. Especificação da tela (app, próxima etapa — não implementada aqui)

**Configurações → Marketplaces** (visível só com
`config_app.recursos.marketplaces=true`; sem flag, manter a importação
manual como está hoje).

Dois cards, Mercado Livre e Shopee, cada um com:

- **Não conectado:** nome do canal + 1 linha honesta ("Importa seus pedidos
  pagos automaticamente. Você autoriza na página do Mercado Livre — o
  Erpocket nunca pede sua senha.") + botão **Conectar**.
- **Conectado:** "Conectado como *{conta_nome ou conta_externa_id}*" ·
  "Última sincronização: hoje às 14:32" (ou "ainda não sincronizou") ·
  botões **Sincronizar agora** e **Desconectar** (com confirmação:
  "Os pedidos já importados ficam. Só para de importar novos.").
- **Expirado/erro:** aviso humano vindo de `ultimo_erro` (ex.: "A
  autorização venceu.") + botão **Reconectar**. Nunca mostrar código
  técnico, token ou stack.
- Shopee com `autorizado_ate` preenchido: "Autorização válida até
  15/12/2027" e aviso 15 dias antes.

Contrato para quem implementar no app:

1. Status: `POST /rest/v1/rpc/marketplace_status` (JWT do usuário) →
   linhas por canal. Sem linha = não conectado.
2. Conectar/Reconectar: `POST /functions/v1/marketplace-oauth/iniciar`
   `{canal}` com JWT → `{url}` → abrir no navegador do sistema
   (`Intent.ACTION_VIEW`); ao voltar ao app (`onResume`), recarregar o
   status. Erro 503 = integração ainda não liberada → mensagem
   "Em breve" sem quebrar a tela.
3. Sincronizar agora: `POST /functions/v1/marketplace-sync` `{canal}` com
   JWT → mostrar "X pedidos novos" a partir de `resultados[].novos` e
   disparar o sync normal da nuvem para baixar os pedidos.
4. Desconectar: `POST /functions/v1/marketplace-oauth/desconectar`
   `{canal}` com JWT, após confirmação.
5. Pedidos importados aparecem na lista atual de pedidos de marketplace,
   sem tela nova — o fluxo de concluir é o mesmo do manual.

## 7. Riscos / TODOs de confirmação (antes de ligar em produção)

1. Shopee: tipo de conta possível para o Nicolas hoje (CNPJ?) — define se
   Shopee é produto, só teste na própria loja, ou espera.
2. Shopee: host de produção BR, preservação do `state` no redirect,
   fórmula da assinatura do Push, campos do escrow, impacto da IP
   whitelist sem IP fixo do Supabase. (TODOs marcados no código.)
3. ML: filtro de data/limites de `/orders/search`, soma do frete do
   vendedor na taxa, necessidade de revisão para terceiros.
4. Revogação na plataforma ao desconectar (hoje apaga os tokens aqui e
   orienta revogar no painel do marketplace).
5. Agendar o polling (Supabase Cron ou agendador externo chamando
   `marketplace-sync` com `x-cron-secret` a cada 30 min) — não agendado
   nesta entrega para não ligar nada sem o cadastro.

## 8. Fontes consultadas (15/12/2026)

Oficiais (bloquearam leitura automatizada; confirmar no console):
developers.mercadolivre.com.br (DevCenter) · open.shopee.com (Open Platform,
Developer Guide — Authorization and Authentication, Order Management,
Push Mechanism).

Secundárias recentes que citam a doc oficial:

- ML OAuth/PKCE, tokens 6 h/6 meses uso único, notificações orders_v2,
  200 em 500 ms, missed_feeds: https://rogertakemiya.com.br/integracao-mercado-livre/
- ML criar app, escopos read/write/offline_access, redirect exata:
  https://docs.nexla.com/user-guides/connectors/mercado_ads_api ·
  https://docs.runalloy.com/connectors/MercadoLibre ·
  https://3dprintpricing.pro/en/help/mercadolibre
- ML status de pedido e campos: https://docs.lodol.com/docs/integrations/mercado-libre ·
  https://docs.nekt.com/sources/mercado-livre
- Shopee auth/assinatura/tokens 4 h/30 dias, code 10 min, autorização
  7–365 dias, partner key 180 dias, categoria fixa do app:
  https://netalith.com/blogs/marketplace-selling/shopee-open-platform-api-integration
- Shopee Brasil: CPF fechado, Registered Business Seller (CNPJ + 1 pedido/
  30 dias), ERP System × Seller In-house, whitelist/máscara:
  https://rogertakemiya.com.br/integracao-shopee/ ·
  https://hunterhub.com.br/blog/conectar-claude-chatgpt-shopee/ ·
  https://3dprintpricing.pro/pt-BR/help/shopee
- Shopee pedidos/status/escrow/host BR:
  https://developer.inlinex.com.sg/blog/shopee-api-integration-guide-sellers ·
  https://pkg.go.dev/github.com/alfarady/letgo/x/api/shopee/order ·
  https://anythingmcp.com/es/marketplace/shopee

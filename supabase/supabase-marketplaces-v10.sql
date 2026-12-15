-- ============================================================
-- Erpocket v0.10 — base segura de integração Mercado Livre + Shopee
-- Colar inteiro no Supabase → SQL Editor → Run. Idempotente.
-- Pré-requisito: supabase-schema.sql (+ planos/sync v09) já rodados.
--
-- Princípio (não negociável): token de marketplace NUNCA chega ao
-- app. public.integracoes_marketplace continua com RLS ligada e
-- NENHUMA policy de cliente (só Edge Function com service_role).
-- O app enxerga apenas a RPC marketplace_status(), que devolve
-- status/conta/último sync — sem nenhum token.
-- ============================================================

-- ---------- 1) integrações: colunas de operação (sem token novo) ----------
alter table public.integracoes_marketplace
  add column if not exists conta_nome        text not null default '',
  add column if not exists escopos           text not null default '',
  add column if not exists autorizado_ate    timestamptz,   -- Shopee: validade escolhida pelo vendedor (máx. 365 dias)
  add column if not exists refresh_expira_em timestamptz,   -- estimativa p/ alertar reconexão
  add column if not exists ultimo_sync_em    timestamptz,
  add column if not exists ultimo_erro       text not null default '',
  add column if not exists ultimo_erro_em    timestamptz;

-- status conhecidos (conectado | desconectado | erro | expirado).
-- Não força check p/ não quebrar linha antiga com outro valor:
-- quem escreve é só a Edge Function, que usa só esses quatro.

-- ---------- 2) pedidos_market: rastro da sincronização ----------
alter table public.pedidos_market
  add column if not exists status_externo  text not null default '',
  add column if not exists sincronizado_em timestamptz;

-- ---------- 3) oauth_states: anti-CSRF do fluxo OAuth ----------
-- O app (autenticado) pede o início à Edge Function; ela grava o
-- HASH do state (nunca o state cru) + code_verifier do PKCE cifrado
-- (AES-GCM, mesma chave dos tokens). Callback confere hash, validade
-- (10 min) e uso único. Tabela só do servidor: RLS sem policy.
create table if not exists public.oauth_states (
  state_hash            text primary key,               -- SHA-256 hex do state
  user_id               uuid not null references auth.users(id) on delete cascade,
  canal                 text not null check (canal in ('mercado_livre','shopee')),
  code_verifier_cifrado bytea,                          -- só ML (PKCE); Shopee não usa
  expira_em             timestamptz not null,
  usado_em              timestamptz,
  created_at            timestamptz not null default now()
);
alter table public.oauth_states enable row level security;
-- nenhuma policy de propósito: cliente não lê nem escreve.

-- ---------- 4) log de sincronização (sem dado pessoal/payload) ----------
create table if not exists public.marketplace_sync_logs (
  id         bigint generated always as identity primary key,
  user_id    uuid references auth.users(id) on delete cascade,
  canal      text not null check (canal in ('mercado_livre','shopee')),
  tipo       text not null default 'sync'
             check (tipo in ('sync','webhook','oauth','refresh','desconectar')),
  status     text not null default 'ok' check (status in ('ok','erro','parcial')),
  novos      integer not null default 0,
  atualizados integer not null default 0,
  ignorados  integer not null default 0,
  mensagem   text not null default '',   -- código/mensagem curta, NUNCA token nem payload
  created_at timestamptz not null default now()
);
create index if not exists marketplace_sync_logs_idx
  on public.marketplace_sync_logs (user_id, created_at desc);
alter table public.marketplace_sync_logs enable row level security;
drop policy if exists marketplace_sync_logs_select on public.marketplace_sync_logs;
create policy marketplace_sync_logs_select on public.marketplace_sync_logs
  for select to authenticated using ((select auth.uid()) = user_id);
-- escrita: só service_role (Edge Function).

-- ---------- 5) caixa de entrada de webhooks (dedupe + reprocesso) ----------
-- Guarda só identificadores do evento (não o pedido inteiro):
-- a verdade é sempre buscada de volta na API do marketplace.
create table if not exists public.marketplace_eventos (
  id            bigint generated always as identity primary key,
  canal         text not null check (canal in ('mercado_livre','shopee')),
  evento_id     text not null,          -- ML: _id da notificação; Shopee: hash do corpo
  conta_externa_id text not null default '',
  recurso       text not null default '', -- ex.: /orders/123 ou order_sn
  topico        text not null default '',
  processado_em timestamptz,
  created_at    timestamptz not null default now(),
  unique (canal, evento_id)
);
alter table public.marketplace_eventos enable row level security;
-- nenhuma policy: só servidor.

-- ---------- 6) mapeamento SKU do anúncio ↔ produto do Erpocket ----------
-- Simples de propósito: quando o pedido chega, item com SKU mapeado
-- já entra vinculado ao produto (baixa de estoque certa ao concluir);
-- sem mapeamento, entra pelo nome e o usuário vincula na conclusão,
-- como já acontece na importação manual.
create table if not exists public.marketplace_sku_map (
  id             uuid primary key default gen_random_uuid(),
  user_id        uuid not null default auth.uid()
                 references auth.users(id) on delete cascade,
  canal          text not null check (canal in ('mercado_livre','shopee')),
  sku_externo    text not null,          -- seller_sku (ML) / item_sku ou model_sku (Shopee)
  produto_id     uuid not null,
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now(),
  unique (user_id, canal, sku_externo),
  foreign key (produto_id, user_id) references public.produtos(id, user_id)
    on delete cascade
);
alter table public.marketplace_sku_map enable row level security;
drop policy if exists marketplace_sku_map_select on public.marketplace_sku_map;
drop policy if exists marketplace_sku_map_insert on public.marketplace_sku_map;
drop policy if exists marketplace_sku_map_update on public.marketplace_sku_map;
drop policy if exists marketplace_sku_map_delete on public.marketplace_sku_map;
create policy marketplace_sku_map_select on public.marketplace_sku_map
  for select to authenticated using ((select auth.uid()) = user_id);
create policy marketplace_sku_map_insert on public.marketplace_sku_map
  for insert to authenticated
  with check ((select auth.uid()) = user_id and public.pro_ativo());
create policy marketplace_sku_map_update on public.marketplace_sku_map
  for update to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id and public.pro_ativo());
create policy marketplace_sku_map_delete on public.marketplace_sku_map
  for delete to authenticated using ((select auth.uid()) = user_id);

-- ---------- 7) o que o app pode ver: RPC de status, sem tokens ----------
create or replace function public.marketplace_status()
returns table (
  canal text, status text, conta_externa_id text, conta_nome text,
  ultimo_sync_em timestamptz, ultimo_erro text, autorizado_ate timestamptz
)
language sql stable security definer set search_path = public
as $$
  select i.canal, i.status, i.conta_externa_id, i.conta_nome,
         i.ultimo_sync_em, i.ultimo_erro, i.autorizado_ate
  from public.integracoes_marketplace i
  where i.user_id = (select auth.uid());
$$;
revoke all on function public.marketplace_status() from public, anon;
grant execute on function public.marketplace_status() to authenticated;

-- ---------- 8) limpeza de states vencidos (chamada pelo sync) ----------
create or replace function public.limpar_oauth_states()
returns void language sql security definer set search_path = public
as $$
  delete from public.oauth_states where expira_em < now() - interval '1 day';
$$;
revoke all on function public.limpar_oauth_states() from public, anon, authenticated;
-- só service_role executa (grant implícito do dono da função/serviço).

-- ---------- 9) feature flag: nasce DESLIGADA ----------
-- Liga só depois do cadastro aprovado + secrets configurados +
-- teste com conta real. Não sobrescreve se já foi ligada à mão.
update public.config_app
   set recursos = recursos || '{"marketplaces": false}'::jsonb
 where id = 1 and not (recursos ? 'marketplaces');

-- ---------- conferência ----------
select 'integracoes_marketplace' as tabela, count(*) as linhas
  from public.integracoes_marketplace
union all select 'oauth_states', count(*) from public.oauth_states
union all select 'marketplace_sync_logs', count(*) from public.marketplace_sync_logs
union all select 'marketplace_eventos', count(*) from public.marketplace_eventos
union all select 'marketplace_sku_map', count(*) from public.marketplace_sku_map;

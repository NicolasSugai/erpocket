-- ============================================================
-- Erpocket v0.9 — sync completo + config remota (migração)
-- Colar inteiro no Supabase → SQL Editor → Run. Idempotente.
--
-- O que entra:
--  1) public.pagamentos (Pix/boleto sincroniza igual ao resto);
--  2) fornecedores.chave_pix (chave do fornecedor na nuvem);
--  3) public.config_app (1 linha, leitura pública): versão
--     atual/mínima, URL do APK, mensagem de manutenção e
--     feature flags — muda comportamento sem nova versão do app.
--     Escrita só pelo SQL Editor/service_role (Nicolas).
--
-- RLS igual às outras tabelas: leitura do próprio usuário sempre
-- (exportar nunca é bloqueado), escrita só com pode_editar().
-- ============================================================

-- ---------- 1) pagamentos ----------
create table if not exists public.pagamentos (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  legacy_id bigint,
  lancamento_id uuid, pedido_market_id uuid, cliente_id uuid,
  tipo text not null default '' check (tipo in
    ('cobranca_pix','pagamento_pix','boleto','')),
  codigo text not null default '', valor numeric(12,2) not null default 0,
  status text not null default 'aguardando'
    check (status in ('aguardando','confirmado','cancelado')),
  data_criacao date, data_confirmacao date,
  comprovante_nome text not null default '', txid text not null default '',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id),
  foreign key (lancamento_id, user_id) references public.lancamentos(id, user_id)
    on delete set null (lancamento_id),
  foreign key (pedido_market_id, user_id) references public.pedidos_market(id, user_id)
    on delete set null (pedido_market_id),
  foreign key (cliente_id, user_id) references public.clientes(id, user_id)
    on delete set null (cliente_id)
);
create index if not exists pagamentos_sync_idx
  on public.pagamentos (user_id, updated_at);
create unique index if not exists pagamentos_legacy_idx
  on public.pagamentos (user_id, legacy_id) where legacy_id is not null;

alter table public.pagamentos enable row level security;
drop policy if exists pagamentos_select on public.pagamentos;
drop policy if exists pagamentos_insert on public.pagamentos;
drop policy if exists pagamentos_update on public.pagamentos;
create policy pagamentos_select on public.pagamentos for select to authenticated
  using ((select auth.uid()) = user_id);
create policy pagamentos_insert on public.pagamentos for insert to authenticated
  with check ((select auth.uid()) = user_id and public.pode_editar());
create policy pagamentos_update on public.pagamentos for update to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id and public.pode_editar());

-- ---------- 2) chave Pix do fornecedor ----------
alter table public.fornecedores
  add column if not exists chave_pix text not null default '';

-- ---------- 3) config remota / feature flags ----------
create table if not exists public.config_app (
  id integer primary key check (id = 1),
  versao_atual text not null default '0.9',
  versao_minima text not null default '',
  url_apk text not null default '',
  mensagem_manutencao text not null default '',
  recursos jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);
insert into public.config_app (id, versao_atual, url_apk)
values (1, '0.9',
  'https://github.com/NicolasSugai/erpocket/releases/download/v0.9/erpocket-v0.9.apk')
on conflict (id) do nothing;

alter table public.config_app enable row level security;
drop policy if exists config_app_select on public.config_app;
-- leitura pública (app consulta antes do login); escrita: ninguém
-- pelo app — só SQL Editor/service_role.
create policy config_app_select on public.config_app
  for select to anon, authenticated using (true);
revoke insert, update, delete on public.config_app from anon, authenticated;

-- ---------- conferência ----------
select 'pagamentos' as tabela, count(*) as linhas from public.pagamentos
union all
select 'config_app', count(*) from public.config_app;

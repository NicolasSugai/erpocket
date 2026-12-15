-- ============================================================
-- Erpocket v0.10 — contratos recorrentes (migração)
-- Colar inteiro no Supabase → SQL Editor → Run. Idempotente:
-- pode rodar de novo sem duplicar nada.
--
-- O que entra:
--  1) public.contratos (contrato recorrente sincroniza igual ao
--     resto: uuid PK, legacy_id, deleted_at, updated_at);
--  2) lancamentos.contrato_id + lancamentos.competencia — vínculo
--     da cobrança gerada pelo contrato. O índice único parcial
--     (user_id, contrato_id, competencia) garante no servidor que
--     a mesma competência nunca entra duas vezes, mesmo se dois
--     aparelhos gerarem ao mesmo tempo.
--
-- RLS igual às outras tabelas: leitura do próprio usuário sempre
-- (exportar nunca é bloqueado), escrita só com pode_editar().
-- Até esta migração rodar, o app pula a tabela contratos no sync
-- e sobe os lançamentos sem o vínculo (reenvia depois).
-- ============================================================

-- ---------- 1) contratos ----------
create table if not exists public.contratos (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  legacy_id bigint,
  cliente_id uuid, produto_id uuid,
  titulo text not null default '',
  tipo text not null default 'servico'
    check (tipo in ('servico','produto','revenda')),
  valor numeric(12,2) not null default 0,
  periodicidade text not null default 'mensal'
    check (periodicidade in ('mensal','semanal')),
  -- mensal: dia do mês (1-31); semanal: dia da semana (1=seg .. 7=dom)
  dia_vencimento integer not null default 10
    check (dia_vencimento between 1 and 31),
  data_inicio date, data_fim date,       -- data_fim null = sem fim
  reajuste_pct numeric(6,2) not null default 0,  -- anual; 0 = sem reajuste
  status text not null default 'ativo'
    check (status in ('ativo','pausado','encerrado')),
  observacoes text not null default '',
  gerar_a_partir_de date,  -- reativação: não gerar antes desta data
  exemplo boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id),
  foreign key (cliente_id, user_id) references public.clientes(id, user_id)
    on delete set null (cliente_id),
  foreign key (produto_id, user_id) references public.produtos(id, user_id)
    on delete set null (produto_id)
);
create index if not exists contratos_sync_idx
  on public.contratos (user_id, updated_at);
create unique index if not exists contratos_legacy_idx
  on public.contratos (user_id, legacy_id) where legacy_id is not null;

alter table public.contratos enable row level security;
drop policy if exists contratos_select on public.contratos;
drop policy if exists contratos_insert on public.contratos;
drop policy if exists contratos_update on public.contratos;
create policy contratos_select on public.contratos for select to authenticated
  using ((select auth.uid()) = user_id);
create policy contratos_insert on public.contratos for insert to authenticated
  with check ((select auth.uid()) = user_id and public.pode_editar());
create policy contratos_update on public.contratos for update to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id and public.pode_editar());

-- ---------- 2) vínculo da cobrança gerada em lancamentos ----------
alter table public.lancamentos
  add column if not exists contrato_id uuid,
  add column if not exists competencia text not null default '';

-- FK composta (contrato do mesmo usuário); adicionada uma vez só
do $$
begin
  if not exists (
    select 1 from pg_constraint
    where conname = 'lancamentos_contrato_fk'
      and conrelid = 'public.lancamentos'::regclass
  ) then
    alter table public.lancamentos
      add constraint lancamentos_contrato_fk
      foreign key (contrato_id, user_id)
      references public.contratos(id, user_id)
      on delete set null (contrato_id);
  end if;
end $$;

-- mesma competência do mesmo contrato nunca entra duas vezes
create unique index if not exists lancamentos_contrato_competencia_unico
  on public.lancamentos (user_id, contrato_id, competencia)
  where contrato_id is not null and competencia <> '' and deleted_at is null;

-- ---------- conferência ----------
select 'contratos' as tabela, count(*) as linhas from public.contratos
union all
select 'lancamentos de contrato', count(*) from public.lancamentos
  where contrato_id is not null;

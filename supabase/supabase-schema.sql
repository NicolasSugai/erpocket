-- ============================================================
-- Erpocket Pro — schema inicial (v1)
-- Colar inteiro no Supabase → SQL Editor → Run. Idempotente:
-- pode rodar de novo sem duplicar nada.
-- ============================================================
create extension if not exists pgcrypto;

-- ---------- perfil (1 por conta) ----------
create table if not exists public.perfis (
  id           uuid primary key references auth.users(id) on delete cascade,
  nome_negocio text not null default '',
  created_at   timestamptz not null default now(),
  updated_at   timestamptz not null default now()
);

-- ---------- assinatura (escrita só pelo servidor) ----------
create table if not exists public.assinaturas (
  id                  uuid primary key default gen_random_uuid(),
  user_id             uuid not null unique references auth.users(id) on delete cascade,
  origem              text not null check (origem in ('play','web','cortesia')),
  produto_id          text,               -- ex.: 'erpocket_pro_mensal'
  status              text not null check (status in
                        ('ativa','graca','pausada','cancelada','expirada','cortesia')),
  periodo_inicio      timestamptz,
  periodo_fim         timestamptz,        -- fim do período pago (null = cortesia sem fim)
  auto_renova         boolean not null default false,
  purchase_token_hash text,               -- SHA-256 do token da Play (token cru não fica aqui)
  created_at          timestamptz not null default now(),
  updated_at          timestamptz not null default now()
);

-- Pro ativo? Usado nas policies de escrita.
create or replace function public.pro_ativo()
returns boolean
language sql stable security definer set search_path = public
as $$
  select exists (
    select 1 from public.assinaturas a
    where a.user_id = (select auth.uid())
      and a.status in ('ativa','graca','cortesia')
      and (a.periodo_fim is null or a.periodo_fim > now())
  );
$$;

-- ---------- tabelas sincronizáveis (espelham o SQLite) ----------
create table if not exists public.produtos (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  legacy_id bigint, nome text not null default '',
  custo numeric(12,2) not null default 0, preco numeric(12,2) not null default 0,
  estoque integer not null default 0,
  tipo text not null default 'produto' check (tipo in ('produto','servico')),
  arquivado boolean not null default false, exemplo boolean not null default false,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id)
);

create table if not exists public.clientes (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  legacy_id bigint, nome text not null default '',
  telefone text not null default '', documento text not null default '',
  email text not null default '', endereco text not null default '',
  observacoes text not null default '', exemplo boolean not null default false,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id)
);

create table if not exists public.fornecedores (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  legacy_id bigint, nome text not null default '',
  contato text not null default '', documento text not null default '',
  exemplo boolean not null default false,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id)
);

create table if not exists public.lancamentos (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  legacy_id bigint,
  tipo text not null check (tipo in ('receita','despesa')),
  categoria text not null default '', descricao text not null default '',
  valor numeric(12,2) not null default 0, data date not null default current_date,
  pago boolean not null default true, exemplo boolean not null default false,
  cliente_id uuid, vencimento date, fornecedor_id uuid,
  etapa text not null default 'solicitacao' check (etapa in
    ('solicitacao','nota','verificacao','liberacao','concluido')),
  forma_pagamento text not null default '', anexo_nome text not null default '',
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id),
  foreign key (cliente_id, user_id) references public.clientes(id, user_id)
    on delete set null (cliente_id),
  foreign key (fornecedor_id, user_id) references public.fornecedores(id, user_id)
    on delete set null (fornecedor_id)
);

create table if not exists public.pedidos (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  legacy_id bigint, produto_id uuid, cliente_id uuid,
  qtd integer not null default 1, total numeric(12,2) not null default 0,
  data date not null default current_date, grupo text not null default '',
  exemplo boolean not null default false,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id),
  foreign key (produto_id, user_id) references public.produtos(id, user_id)
    on delete set null (produto_id),
  foreign key (cliente_id, user_id) references public.clientes(id, user_id)
    on delete set null (cliente_id)
);

create table if not exists public.pedidos_market (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  legacy_id bigint, origem text not null default '', codigo text not null default '',
  cliente_nome text not null default '', cliente_id uuid,
  item_nome text not null default '', qtd integer not null default 1,
  total numeric(12,2) not null default 0, taxa numeric(12,2) not null default 0,
  status text not null default 'novo', data date not null default current_date,
  lancamento_id uuid, itens jsonb not null default '[]'::jsonb,
  exemplo boolean not null default false,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id),
  foreign key (cliente_id, user_id) references public.clientes(id, user_id)
    on delete set null (cliente_id),
  foreign key (lancamento_id, user_id) references public.lancamentos(id, user_id)
    on delete set null (lancamento_id)
);
-- mesmo pedido do marketplace nunca entra duas vezes
create unique index if not exists pedidos_market_codigo_unico
  on public.pedidos_market (user_id, origem, codigo)
  where deleted_at is null and codigo <> '';

create table if not exists public.etapas_historico (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  legacy_id bigint, lancamento_id uuid, etapa text not null default '',
  data date not null default current_date,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id),
  foreign key (lancamento_id, user_id) references public.lancamentos(id, user_id)
    on delete set null (lancamento_id)
);

create table if not exists public.fidelidade_resgates (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  legacy_id bigint, cliente_id uuid, data date not null default current_date,
  descricao text not null default '', valor numeric(12,2) not null default 0,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id),
  foreign key (cliente_id, user_id) references public.clientes(id, user_id)
    on delete set null (cliente_id)
);

-- ---------- configuração + promoção (1 linha por usuário) ----------
create table if not exists public.configuracoes (
  user_id uuid primary key default auth.uid()
    references auth.users(id) on delete cascade,
  nome_negocio text not null default '', meta_mes numeric(12,2) not null default 3000,
  promo_ativa boolean not null default false, promo_n integer not null default 10,
  promo_tipo text not null default 'desconto' check (promo_tipo in ('desconto','brinde')),
  promo_valor numeric(12,2) not null default 10, promo_brinde text not null default '',
  promo_validade date, avisos jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  ultimo_dispositivo text not null default ''
);

-- ---------- anexos: metadados (arquivo no Storage privado) ----------
create table if not exists public.anexos (
  id uuid primary key, user_id uuid not null default auth.uid()
    references auth.users(id) on delete cascade,
  lancamento_id uuid, nome_arquivo text not null default '',
  caminho_storage text not null,          -- '{user_id}/{id}/{nome_arquivo}'
  mime text not null default '', tamanho_bytes bigint not null default 0,
  hash_sha256 text not null default '',
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, ultimo_dispositivo text not null default '',
  unique (id, user_id),
  foreign key (lancamento_id, user_id) references public.lancamentos(id, user_id)
    on delete set null (lancamento_id)
);

-- ---------- integrações: SÓ servidor (tokens cifrados) ----------
create table if not exists public.integracoes_marketplace (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  canal text not null check (canal in ('mercado_livre','shopee')),
  conta_externa_id text not null default '',
  access_token_cifrado bytea, refresh_token_cifrado bytea,  -- AES-GCM, chave só na Edge Function
  token_expira_em timestamptz, status text not null default 'conectado',
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  unique (user_id, canal, conta_externa_id)
);

-- ---------- índices de sync e FK ----------
do $$
declare t text;
begin
  foreach t in array array['produtos','clientes','fornecedores','lancamentos',
      'pedidos','pedidos_market','etapas_historico','fidelidade_resgates','anexos']
  loop
    execute format('create index if not exists %I on public.%I (user_id, updated_at)',
                   t || '_sync_idx', t);
    if t <> 'anexos' then  -- anexos não tem legacy_id
      execute format('create unique index if not exists %I on public.%I (user_id, legacy_id)
                      where legacy_id is not null', t || '_legacy_idx', t);
    end if;
  end loop;
end $$;
create index if not exists lancamentos_cliente_idx  on public.lancamentos (cliente_id);
create index if not exists lancamentos_forn_idx     on public.lancamentos (fornecedor_id);
create index if not exists pedidos_produto_idx      on public.pedidos (produto_id);
create index if not exists pedidos_cliente_idx      on public.pedidos (cliente_id);
create index if not exists etapas_lanc_idx          on public.etapas_historico (lancamento_id);
create index if not exists resgates_cliente_idx     on public.fidelidade_resgates (cliente_id);
create index if not exists anexos_lanc_idx          on public.anexos (lancamento_id);

-- ---------- perfil automático ao criar conta ----------
create or replace function public.criar_perfil()
returns trigger language plpgsql security definer set search_path = public
as $$
begin
  insert into public.perfis (id) values (new.id) on conflict (id) do nothing;
  return new;
end $$;
drop trigger if exists ao_criar_usuario on auth.users;
create trigger ao_criar_usuario after insert on auth.users
  for each row execute function public.criar_perfil();

-- ============================================================
-- RLS: cada usuário só vê os próprios dados.
-- SELECT: sempre (exportar nunca é bloqueado).
-- INSERT/UPDATE: só com Pro ativo. DELETE: ninguém pelo app
-- (soft delete via deleted_at; exclusão real = apagar a conta,
-- que cascateia por user_id).
-- ============================================================
do $$
declare t text;
begin
  foreach t in array array['produtos','clientes','fornecedores','lancamentos',
      'pedidos','pedidos_market','etapas_historico','fidelidade_resgates',
      'configuracoes','anexos']
  loop
    execute format('alter table public.%I enable row level security', t);
    execute format('drop policy if exists %I on public.%I', t || '_select', t);
    execute format('drop policy if exists %I on public.%I', t || '_insert', t);
    execute format('drop policy if exists %I on public.%I', t || '_update', t);
    execute format('create policy %I on public.%I for select to authenticated
                    using ((select auth.uid()) = user_id)', t || '_select', t);
    execute format('create policy %I on public.%I for insert to authenticated
                    with check ((select auth.uid()) = user_id and public.pro_ativo())',
                   t || '_insert', t);
    execute format('create policy %I on public.%I for update to authenticated
                    using ((select auth.uid()) = user_id)
                    with check ((select auth.uid()) = user_id and public.pro_ativo())',
                   t || '_update', t);
  end loop;
end $$;

-- perfis: lê/edita o próprio (criação é pelo trigger)
alter table public.perfis enable row level security;
drop policy if exists perfis_select on public.perfis;
drop policy if exists perfis_update on public.perfis;
create policy perfis_select on public.perfis for select to authenticated
  using ((select auth.uid()) = id);
create policy perfis_update on public.perfis for update to authenticated
  using ((select auth.uid()) = id) with check ((select auth.uid()) = id);

-- assinaturas: usuário só lê a própria; quem escreve é o servidor
-- (Edge Function com service_role, que ignora RLS de propósito).
alter table public.assinaturas enable row level security;
drop policy if exists assinaturas_select on public.assinaturas;
create policy assinaturas_select on public.assinaturas for select to authenticated
  using ((select auth.uid()) = user_id);

-- integrações: RLS ligada e NENHUMA policy = cliente não lê nem escreve.
-- Só Edge Function (service_role) acessa os tokens.
alter table public.integracoes_marketplace enable row level security;

-- ---------- Storage privado: anexos + backup semanal ----------
insert into storage.buckets (id, name, public)
values ('anexos','anexos',false), ('backups','backups',false)
on conflict (id) do nothing;

-- caminho obrigatório: {user_id}/... — cada um só no próprio prefixo
drop policy if exists anexos_storage_select on storage.objects;
drop policy if exists anexos_storage_insert on storage.objects;
drop policy if exists anexos_storage_update on storage.objects;
drop policy if exists backups_storage_select on storage.objects;
drop policy if exists backups_storage_insert on storage.objects;
drop policy if exists backups_storage_update on storage.objects;
create policy anexos_storage_select on storage.objects for select to authenticated
  using (bucket_id = 'anexos' and (storage.foldername(name))[1] = (select auth.uid())::text);
create policy anexos_storage_insert on storage.objects for insert to authenticated
  with check (bucket_id = 'anexos' and (storage.foldername(name))[1] = (select auth.uid())::text
              and public.pro_ativo());
create policy anexos_storage_update on storage.objects for update to authenticated
  using (bucket_id = 'anexos' and (storage.foldername(name))[1] = (select auth.uid())::text)
  with check (bucket_id = 'anexos' and (storage.foldername(name))[1] = (select auth.uid())::text
              and public.pro_ativo());
create policy backups_storage_select on storage.objects for select to authenticated
  using (bucket_id = 'backups' and (storage.foldername(name))[1] = (select auth.uid())::text);
create policy backups_storage_insert on storage.objects for insert to authenticated
  with check (bucket_id = 'backups' and (storage.foldername(name))[1] = (select auth.uid())::text
              and public.pro_ativo());
create policy backups_storage_update on storage.objects for update to authenticated
  using (bucket_id = 'backups' and (storage.foldername(name))[1] = (select auth.uid())::text)
  with check (bucket_id = 'backups' and (storage.foldername(name))[1] = (select auth.uid())::text
              and public.pro_ativo());

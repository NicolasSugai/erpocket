-- ============================================================
-- Erpocket v0.10 — aprovação automática de acesso (solicitações)
-- Colar inteiro no Supabase → SQL Editor → Run.
-- Idempotente: pode rodar de novo sem duplicar nem quebrar nada.
-- Pré-requisito: supabase-planos.sql já rodado (eh_admin,
-- admin_aprovar). Este arquivo redefine eh_admin() idêntica,
-- só por defesa, caso rode fora de ordem.
--
-- Desenho de segurança:
--  * anon (landing, publishable key) SÓ insere, e só nas 5
--    colunas do formulário (privilégio por coluna). Não lê,
--    não atualiza, não apaga, não escolhe status.
--  * Trigger força status='pendente', normaliza e aplica
--    anti-spam (limite por e-mail e teto global por hora).
--  * Admin (eh_admin) lê e decide; a decisão de verdade
--    (criar usuário + plano) é da Edge Function aprovar-acesso
--    com service_role — nunca do navegador.
--  * Toda criação/decisão cai em solicitacoes_acesso_log.
-- ============================================================

-- ---------- quem é admin (SÓ o Nicolas; igual ao planos) ----------
create or replace function public.eh_admin()
returns boolean language sql stable security definer set search_path = public
as $$ select coalesce((select email from auth.users where id = auth.uid()), '')
           in ('devsugainicolasd@gmail.com'); $$;

-- ---------- tabela de solicitações ----------
create table if not exists public.solicitacoes_acesso (
  id            uuid primary key default gen_random_uuid(),
  nome          text not null check (char_length(btrim(nome)) between 2 and 120),
  email         text not null check (
                  char_length(email) <= 254
                  and email = lower(btrim(email))
                  and email ~ '^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}$'),
  whatsapp      text not null check (
                  char_length(whatsapp) <= 20
                  and length(regexp_replace(whatsapp, '\D', '', 'g')) between 10 and 13),
  tipo_negocio  text not null check (char_length(btrim(tipo_negocio)) between 1 and 60),
  o_que_vende   text not null check (char_length(btrim(o_que_vende)) between 1 and 300),
  status        text not null default 'pendente'
                  check (status in ('pendente','aprovada','recusada')),
  criada_em     timestamptz not null default now(),
  decidida_em   timestamptz,
  decidida_por  text,
  observacao    text not null default '' check (char_length(observacao) <= 1000),
  constraint solicitacoes_decisao_coerente check (
    (status = 'pendente' and decidida_em is null)
    or (status in ('aprovada','recusada') and decidida_em is not null))
);

-- anti-spam estrutural: no máximo UMA pendente por e-mail
create unique index if not exists solicitacoes_pendente_unica
  on public.solicitacoes_acesso (lower(email)) where status = 'pendente';
create index if not exists solicitacoes_status_criada_idx
  on public.solicitacoes_acesso (status, criada_em);
create index if not exists solicitacoes_email_idx
  on public.solicitacoes_acesso (lower(email), criada_em desc);

-- ---------- log de decisões (auditoria) ----------
create table if not exists public.solicitacoes_acesso_log (
  id              uuid primary key default gen_random_uuid(),
  solicitacao_id  uuid not null references public.solicitacoes_acesso(id) on delete cascade,
  acao            text not null check (acao in ('criada','aprovada','recusada','reaberta')),
  ator            text not null default '',
  detalhe         text not null default '' check (char_length(detalhe) <= 1000),
  criado_em       timestamptz not null default now()
);
create index if not exists solicitacoes_log_solicitacao_idx
  on public.solicitacoes_acesso_log (solicitacao_id, criado_em);

-- ---------- trigger de entrada: normaliza, força e limita ----------
-- security definer porque anon não tem SELECT: sem isso a
-- contagem anti-spam enxergaria 0 linhas (RLS) e não limitaria.
create or replace function public._solicitacao_antes_insert()
returns trigger language plpgsql security definer set search_path = public
as $$
declare
  v_email text := lower(btrim(new.email));
  v_por_email integer;
  v_na_hora integer;
begin
  -- normalização + campos de decisão fora do alcance de quem pede
  new.nome := btrim(new.nome);
  new.email := v_email;
  new.whatsapp := btrim(new.whatsapp);
  new.tipo_negocio := btrim(new.tipo_negocio);
  new.o_que_vende := btrim(new.o_que_vende);
  new.status := 'pendente';
  new.criada_em := now();
  new.decidida_em := null;
  new.decidida_por := null;
  new.observacao := '';

  -- serializa pedidos simultâneos do mesmo e-mail (corrida no
  -- limite e no índice único vira erro limpo, não duplicata)
  perform pg_advisory_xact_lock(hashtext('solicitacao:' || v_email));

  -- já aprovado não pede de novo (mensagem genérica de propósito:
  -- a landing trata qualquer recusa como "já recebemos seu pedido")
  if exists (select 1 from public.solicitacoes_acesso
              where lower(email) = v_email and status = 'aprovada') then
    raise exception 'solicitacao ja registrada para este email'
      using errcode = '23505';
  end if;

  -- limite por e-mail: 3 pedidos em 7 dias (recusado pode tentar
  -- de novo depois, mas não martelar)
  select count(*) into v_por_email
    from public.solicitacoes_acesso
   where lower(email) = v_email
     and criada_em > now() - interval '7 days';
  if v_por_email >= 3 then
    raise exception 'limite de solicitacoes para este email, tente depois'
      using errcode = 'P0001';
  end if;

  -- teto global: 60 pedidos/hora. Na escala atual (teto de 150
  -- contas) isso só dispara em flood; protege a tabela e o painel.
  select count(*) into v_na_hora
    from public.solicitacoes_acesso
   where criada_em > now() - interval '1 hour';
  if v_na_hora >= 60 then
    raise exception 'muitas solicitacoes agora, tente mais tarde'
      using errcode = 'P0001';
  end if;

  return new;
end $$;
revoke execute on function public._solicitacao_antes_insert() from public, anon, authenticated;

drop trigger if exists solicitacoes_antes_insert on public.solicitacoes_acesso;
create trigger solicitacoes_antes_insert
  before insert on public.solicitacoes_acesso
  for each row execute function public._solicitacao_antes_insert();

-- ---------- trigger de log: criada / decidida / reaberta ----------
create or replace function public._solicitacao_log()
returns trigger language plpgsql security definer set search_path = public
as $$
begin
  if tg_op = 'INSERT' then
    insert into public.solicitacoes_acesso_log(solicitacao_id, acao, ator, detalhe)
    values (new.id, 'criada', new.email, '');
    return new;
  end if;
  if new.status is distinct from old.status then
    insert into public.solicitacoes_acesso_log(solicitacao_id, acao, ator, detalhe)
    values (new.id,
            case new.status when 'pendente' then 'reaberta' else new.status end,
            coalesce(new.decidida_por, ''),
            coalesce(new.observacao, ''));
  end if;
  return new;
end $$;
revoke execute on function public._solicitacao_log() from public, anon, authenticated;

drop trigger if exists solicitacoes_log_insert on public.solicitacoes_acesso;
create trigger solicitacoes_log_insert
  after insert on public.solicitacoes_acesso
  for each row execute function public._solicitacao_log();
drop trigger if exists solicitacoes_log_update on public.solicitacoes_acesso;
create trigger solicitacoes_log_update
  after update of status on public.solicitacoes_acesso
  for each row execute function public._solicitacao_log();

-- ---------- RLS + privilégios ----------
alter table public.solicitacoes_acesso enable row level security;
alter table public.solicitacoes_acesso_log enable row level security;

revoke all on public.solicitacoes_acesso from anon, authenticated;
revoke all on public.solicitacoes_acesso_log from anon, authenticated;
grant all on public.solicitacoes_acesso, public.solicitacoes_acesso_log to service_role;

-- anon: INSERT só nas 5 colunas do formulário (status, datas e
-- observação nem são endereçáveis pelo cliente; quem força
-- status='pendente' é o trigger, por isso a policy abaixo só
-- valida as colunas que o anon pode endereçar)
grant insert (nome, email, whatsapp, tipo_negocio, o_que_vende)
  on public.solicitacoes_acesso to anon;
-- admin logado: lê tudo e atualiza só os campos de decisão
grant select on public.solicitacoes_acesso to authenticated;
grant update (status, decidida_em, decidida_por, observacao)
  on public.solicitacoes_acesso to authenticated;
grant select on public.solicitacoes_acesso_log to authenticated;

drop policy if exists solicitacoes_insert_anon on public.solicitacoes_acesso;
create policy solicitacoes_insert_anon on public.solicitacoes_acesso
  for insert to anon
  with check (
    char_length(btrim(nome)) between 2 and 120
    and char_length(email) <= 254
    and lower(btrim(email)) ~ '^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}$'
    and length(regexp_replace(whatsapp, '\D', '', 'g')) between 10 and 13
    and char_length(btrim(tipo_negocio)) between 1 and 60
    and char_length(btrim(o_que_vende)) between 1 and 300
  );

-- ninguém lê como anon; logado só lê se for admin
drop policy if exists solicitacoes_select_admin on public.solicitacoes_acesso;
create policy solicitacoes_select_admin on public.solicitacoes_acesso
  for select to authenticated using (public.eh_admin());

drop policy if exists solicitacoes_update_admin on public.solicitacoes_acesso;
create policy solicitacoes_update_admin on public.solicitacoes_acesso
  for update to authenticated
  using (public.eh_admin()) with check (public.eh_admin());

drop policy if exists solicitacoes_log_select_admin on public.solicitacoes_acesso_log;
create policy solicitacoes_log_select_admin on public.solicitacoes_acesso_log
  for select to authenticated using (public.eh_admin());
-- sem policy de insert/update/delete no log: só os triggers escrevem

-- Edge Function (service_role) precisa executar as funções admin
grant execute on function public.admin_aprovar(text, text) to service_role;
grant execute on function public._uid_por_email(text) to service_role;

-- ---------- conferência (resultado aparece no SQL Editor) ----------
-- Esperado: anon só com INSERT nas 5 colunas; authenticated com
-- SELECT + UPDATE nas 4 colunas de decisão; nada de DELETE.
select grantee, column_name, privilege_type
from information_schema.column_privileges
where table_schema = 'public' and table_name = 'solicitacoes_acesso'
  and grantee in ('anon', 'authenticated')
order by grantee, privilege_type, column_name;

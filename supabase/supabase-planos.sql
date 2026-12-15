-- ============================================================
-- Erpocket — contas e planos (colar DEPOIS do SQL do
-- PRO-ARQUITETURA.md §3, no Supabase → SQL Editor → Run).
-- Idempotente: pode rodar de novo sem duplicar nada.
-- ============================================================

-- ---------- perfil: campos de conta ----------
alter table public.perfis add column if not exists nome text not null default '';
alter table public.perfis add column if not exists whatsapp text not null default '';
alter table public.perfis add column if not exists tipo_negocio text not null default '';
alter table public.perfis add column if not exists status text not null default 'ativo'
  check (status in ('pendente','ativo','bloqueado'));
alter table public.perfis add column if not exists aprovado_em timestamptz;
alter table public.perfis add column if not exists deve_trocar_senha boolean not null default true;

-- ---------- assinatura: plano é a fonte da verdade ----------
alter table public.assinaturas add column if not exists plano text
  check (plano in ('antecipado','cortesia','gratis','pro'));
alter table public.assinaturas add column if not exists inicio timestamptz;
alter table public.assinaturas add column if not exists cupom text;
alter table public.assinaturas add column if not exists valor_centavos integer;
-- status ganha 'bloqueada' (recria a constraint se existir)
do $$ begin
  alter table public.assinaturas drop constraint if exists assinaturas_status_check;
  alter table public.assinaturas add constraint assinaturas_status_check
    check (status in ('ativa','graca','pausada','cancelada','expirada','cortesia','bloqueada'));
  alter table public.assinaturas drop constraint if exists assinaturas_origem_check;
  alter table public.assinaturas add constraint assinaturas_origem_check
    check (origem in ('play','web','cortesia','manual','pix_manual','asaas'));
exception when others then null; end $$;

-- ---------- histórico de mudanças de plano ----------
create table if not exists public.assinatura_eventos (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  evento text not null,          -- aprovado|liberado_pro|cortesia|estendido|bloqueado|desbloqueado|expirado|cancelado
  detalhe text not null default '',
  criado_em timestamptz not null default now()
);
alter table public.assinatura_eventos enable row level security;
drop policy if exists assinatura_eventos_select on public.assinatura_eventos;
create policy assinatura_eventos_select on public.assinatura_eventos
  for select to authenticated using ((select auth.uid()) = user_id);
-- escrita: só servidor/SQL Editor (sem policy de insert/update/delete)

-- ---------- quem é admin (SÓ o Nicolas) ----------
-- TROQUE pelo seu e-mail de login no app:
create or replace function public.eh_admin()
returns boolean language sql stable security definer set search_path = public
as $$ select coalesce((select email from auth.users where id = auth.uid()), '')
           in ('devsugainicolasd@gmail.com'); $$;

-- ---------- pode editar? (trava somente-leitura) ----------
-- Leitura/exportação NUNCA dependem disto. Só escrita.
create or replace function public.pode_editar()
returns boolean language sql stable security definer set search_path = public
as $$
  select exists (
    select 1 from public.assinaturas a
    join public.perfis p on p.id = a.user_id
    where a.user_id = (select auth.uid())
      and p.status = 'ativo'
      and a.status in ('ativa','graca','cortesia')
      and (a.periodo_fim is null or a.periodo_fim > now())
  );
$$;
-- pro_ativo() antigo passa a ser sinônimo (policies existentes seguem válidas)
create or replace function public.pro_ativo()
returns boolean language sql stable security definer set search_path = public
as $$ select public.pode_editar(); $$;

-- ---------- meu plano (o que o app consulta) ----------
create or replace function public.meu_plano()
returns table (plano text, status text, inicio timestamptz, fim timestamptz,
               dias_restantes integer, pode_editar boolean, deve_trocar_senha boolean)
language sql stable security definer set search_path = public
as $$
  select a.plano, a.status, a.inicio, a.periodo_fim,
         case when a.periodo_fim is null then null
              else greatest(0, ceil(extract(epoch from a.periodo_fim - now())/86400))::int end,
         public.pode_editar(), p.deve_trocar_senha
  from public.assinaturas a join public.perfis p on p.id = a.user_id
  where a.user_id = (select auth.uid());
$$;

-- ---------- ações admin (rodar no SQL Editor ou logado como admin) ----------
create or replace function public._uid_por_email(p_email text)
returns uuid language sql stable security definer set search_path = public
as $$ select id from auth.users where lower(email) = lower(p_email); $$;

create or replace function public._registrar(p_uid uuid, p_evento text, p_detalhe text default '')
returns void language sql security definer set search_path = public
as $$ insert into public.assinatura_eventos(user_id, evento, detalhe)
      values (p_uid, p_evento, p_detalhe); $$;

-- aprovar: Acesso Antecipado, 12 meses, troca de senha no 1º acesso
create or replace function public.admin_aprovar(p_email text, p_nome text default '')
returns text language plpgsql security definer set search_path = public
as $$
declare v_uid uuid := public._uid_por_email(p_email);
begin
  if v_uid is null then return 'ERRO: usuário não existe — crie em Authentication → Add user primeiro'; end if;
  insert into public.perfis(id, nome, status, aprovado_em, deve_trocar_senha)
  values (v_uid, p_nome, 'ativo', now(), true)
  on conflict (id) do update set nome = excluded.nome, status = 'ativo',
    aprovado_em = now(), deve_trocar_senha = true;
  insert into public.assinaturas(user_id, origem, plano, status, inicio, periodo_fim)
  values (v_uid, 'manual', 'antecipado', 'ativa', now(), now() + interval '12 months')
  on conflict (user_id) do update set plano = 'antecipado', status = 'ativa',
    origem = 'manual', inicio = now(), periodo_fim = now() + interval '12 months',
    updated_at = now();
  perform public._registrar(v_uid, 'aprovado', 'Acesso Antecipado 12 meses');
  return 'OK: ' || p_email || ' aprovado até ' || (now() + interval '12 months')::date;
end $$;

-- liberar Pro pago (Pix manual/Asaas/Play): soma ao tempo restante, se houver
create or replace function public.admin_liberar_pro(p_email text, p_meses int default 1,
  p_origem text default 'pix_manual', p_cupom text default null)
returns text language plpgsql security definer set search_path = public
as $$
declare v_uid uuid := public._uid_por_email(p_email); v_fim timestamptz;
begin
  if v_uid is null then return 'ERRO: usuário não existe'; end if;
  select greatest(coalesce(periodo_fim, now()), now()) + (p_meses || ' months')::interval
    into v_fim from public.assinaturas where user_id = v_uid;
  insert into public.assinaturas(user_id, origem, plano, status, inicio, periodo_fim, cupom)
  values (v_uid, p_origem, 'pro', 'ativa', now(), coalesce(v_fim, now() + (p_meses || ' months')::interval), p_cupom)
  on conflict (user_id) do update set plano = 'pro', status = 'ativa', origem = p_origem,
    periodo_fim = excluded.periodo_fim, cupom = coalesce(p_cupom, public.assinaturas.cupom),
    updated_at = now();
  update public.perfis set status = 'ativo' where id = v_uid;
  perform public._registrar(v_uid, 'liberado_pro', p_meses || ' mês(es) via ' || p_origem);
  return 'OK: Pro de ' || p_email || ' até ' || coalesce(v_fim, now())::date;
end $$;

-- cortesia permanente (amigo)
create or replace function public.admin_cortesia(p_email text)
returns text language plpgsql security definer set search_path = public
as $$
declare v_uid uuid := public._uid_por_email(p_email);
begin
  if v_uid is null then return 'ERRO: usuário não existe'; end if;
  insert into public.assinaturas(user_id, origem, plano, status, inicio, periodo_fim)
  values (v_uid, 'cortesia', 'cortesia', 'cortesia', now(), null)
  on conflict (user_id) do update set plano = 'cortesia', status = 'cortesia',
    origem = 'cortesia', periodo_fim = null, updated_at = now();
  update public.perfis set status = 'ativo' where id = v_uid;
  perform public._registrar(v_uid, 'cortesia', 'grátis permanente');
  return 'OK: cortesia para ' || p_email;
end $$;

-- estender vencimento
create or replace function public.admin_estender(p_email text, p_meses int)
returns text language plpgsql security definer set search_path = public
as $$
declare v_uid uuid := public._uid_por_email(p_email);
begin
  if v_uid is null then return 'ERRO: usuário não existe'; end if;
  update public.assinaturas
     set periodo_fim = greatest(coalesce(periodo_fim, now()), now()) + (p_meses || ' months')::interval,
         status = case when status in ('expirada','cancelada') then 'ativa' else status end,
         updated_at = now()
   where user_id = v_uid;
  perform public._registrar(v_uid, 'estendido', '+' || p_meses || ' mês(es)');
  return 'OK: estendido ' || p_email;
end $$;

-- bloquear/desbloquear (abuso): bloqueado = somente leitura + exportar
create or replace function public.admin_bloquear(p_email text, p_bloquear boolean default true)
returns text language plpgsql security definer set search_path = public
as $$
declare v_uid uuid := public._uid_por_email(p_email);
begin
  if v_uid is null then return 'ERRO: usuário não existe'; end if;
  update public.perfis set status = case when p_bloquear then 'bloqueado' else 'ativo' end
   where id = v_uid;
  perform public._registrar(v_uid, case when p_bloquear then 'bloqueado' else 'desbloqueado' end);
  return 'OK: ' || p_email || case when p_bloquear then ' bloqueado' else ' desbloqueado' end;
end $$;

-- ---------- consultas de gestão ----------
create or replace view public.admin_vencendo_30d as
select u.email, p.nome, a.plano, a.periodo_fim,
       ceil(extract(epoch from a.periodo_fim - now())/86400)::int as dias_restantes
from public.assinaturas a
join auth.users u on u.id = a.user_id
left join public.perfis p on p.id = a.user_id
where a.periodo_fim is not null and a.periodo_fim > now()
  and a.periodo_fim <= now() + interval '30 days'
order by a.periodo_fim;

create or replace view public.admin_metricas as
select
  (select count(*) from public.assinaturas where plano='antecipado' and status='ativa' and periodo_fim > now()) as antecipado_ativos,
  (select count(*) from public.assinaturas where plano='cortesia') as cortesias,
  (select count(*) from public.assinaturas where plano='pro' and status in ('ativa','graca') and periodo_fim > now()) as pro_pagantes,
  (select count(*) from public.assinaturas where periodo_fim is not null and periodo_fim <= now()) as expirados,
  (select count(*) from public.perfis where status='bloqueado') as bloqueados,
  (select count(*) from public.assinaturas where plano='pro' and status in ('ativa','graca')
     and periodo_fim > now()) * 14.90 as mrr_equivalente;

-- views admin: ninguém pelo app (só SQL Editor / service_role)
revoke all on public.admin_vencendo_30d, public.admin_metricas from anon, authenticated;
-- funções admin: idem (app nunca chama; só SQL Editor)
revoke execute on function public.admin_aprovar(text,text),
  public.admin_liberar_pro(text,int,text,text), public.admin_cortesia(text),
  public.admin_estender(text,int), public.admin_bloquear(text,boolean),
  public._uid_por_email(text), public._registrar(uuid,text,text)
  from anon, authenticated;

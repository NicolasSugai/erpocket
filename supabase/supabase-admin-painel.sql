-- ============================================================
-- Erpocket — painel admin completo (self-service do dono)
-- Rodar no Supabase → SQL Editor → Run. Idempotente.
-- Pré-requisitos: supabase-planos.sql, supabase-aprovacao-v10.sql,
-- supabase-sync-v09.sql (config_app) já rodados.
--
-- Segurança: toda função painel_* é security definer e começa
-- conferindo eh_admin() — usuário comum logado recebe ERRO.
-- O grant é pra authenticated porque o painel chama com o JWT
-- do Nicolas; quem barra os outros é a checagem interna.
-- service_role nunca vai pro cliente.
-- ============================================================

-- ---------- métricas ----------
create or replace function public.painel_metricas()
returns jsonb language plpgsql stable security definer set search_path = public
as $$
declare r jsonb;
begin
  if not public.eh_admin() then raise exception 'sem permissão'; end if;
  select jsonb_build_object(
    'usuarios_total', (select count(*) from auth.users),
    'antecipado_ativos', (select count(*) from public.assinaturas
      where plano='antecipado' and status='ativa' and periodo_fim > now()),
    'pro_pagantes', (select count(*) from public.assinaturas
      where plano='pro' and status in ('ativa','graca') and periodo_fim > now()),
    'cortesias', (select count(*) from public.assinaturas where plano='cortesia'),
    'expirados', (select count(*) from public.assinaturas
      where periodo_fim is not null and periodo_fim <= now()),
    'bloqueados', (select count(*) from public.perfis where status='bloqueado'),
    'pendentes', (select count(*) from public.solicitacoes_acesso where status='pendente'),
    'vencendo_30d', (select count(*) from public.assinaturas
      where periodo_fim > now() and periodo_fim <= now() + interval '30 days'),
    'mrr_equivalente', (select count(*) from public.assinaturas
      where plano='pro' and status in ('ativa','graca') and periodo_fim > now()) * 14.90
  ) into r;
  return r;
end $$;

-- ---------- lista de usuários ----------
create or replace function public.painel_usuarios(p_busca text default '')
returns table (email text, nome text, whatsapp text, perfil_status text,
               plano text, assinatura_status text, origem text,
               inicio timestamptz, fim timestamptz, dias_restantes integer,
               valor_centavos integer)
language plpgsql stable security definer set search_path = public
as $$
begin
  if not public.eh_admin() then raise exception 'sem permissão'; end if;
  return query
  select u.email::text, coalesce(p.nome,''), coalesce(p.whatsapp,''),
         coalesce(p.status,'ativo'), a.plano, a.status, a.origem,
         a.inicio, a.periodo_fim,
         case when a.periodo_fim is null then null
              else greatest(0, ceil(extract(epoch from a.periodo_fim - now())/86400))::int end,
         a.valor_centavos
  from auth.users u
  left join public.perfis p on p.id = u.id
  left join public.assinaturas a on a.user_id = u.id
  where p_busca = '' or u.email ilike '%' || p_busca || '%'
        or coalesce(p.nome,'') ilike '%' || p_busca || '%'
  order by a.periodo_fim nulls last, u.email;
end $$;

-- ---------- ações por usuário ----------
create or replace function public.painel_liberar_pro(
  p_email text, p_meses int default 1, p_valor_centavos int default null,
  p_origem text default 'pix_manual')
returns text language plpgsql security definer set search_path = public
as $$
declare v text;
begin
  if not public.eh_admin() then raise exception 'sem permissão'; end if;
  if p_meses < 1 or p_meses > 60 then return 'ERRO: meses deve ser 1..60'; end if;
  v := public.admin_liberar_pro(p_email, p_meses, p_origem, null);
  if v like 'OK%' and p_valor_centavos is not null then
    update public.assinaturas set valor_centavos = p_valor_centavos
     where user_id = public._uid_por_email(p_email);
  end if;
  return v;
end $$;

create or replace function public.painel_cortesia(p_email text)
returns text language plpgsql security definer set search_path = public
as $$ begin
  if not public.eh_admin() then raise exception 'sem permissão'; end if;
  return public.admin_cortesia(p_email);
end $$;

create or replace function public.painel_estender(p_email text, p_meses int)
returns text language plpgsql security definer set search_path = public
as $$ begin
  if not public.eh_admin() then raise exception 'sem permissão'; end if;
  if p_meses < 1 or p_meses > 60 then return 'ERRO: meses deve ser 1..60'; end if;
  return public.admin_estender(p_email, p_meses);
end $$;

create or replace function public.painel_bloquear(p_email text, p_bloquear boolean default true)
returns text language plpgsql security definer set search_path = public
as $$ begin
  if not public.eh_admin() then raise exception 'sem permissão'; end if;
  return public.admin_bloquear(p_email, p_bloquear);
end $$;

-- ---------- versão do app (config_app sem SQL) ----------
create or replace function public.painel_atualizar_config(
  p_versao text, p_url_apk text, p_mensagem text default '')
returns text language plpgsql security definer set search_path = public
as $$ begin
  if not public.eh_admin() then raise exception 'sem permissão'; end if;
  update public.config_app
     set versao_atual = p_versao, url_apk = p_url_apk,
         mensagem_manutencao = coalesce(p_mensagem,''), updated_at = now()
   where id = 1;
  return 'OK: versão atual ' || p_versao;
end $$;

revoke execute on function public.painel_metricas(),
  public.painel_usuarios(text),
  public.painel_liberar_pro(text,int,int,text),
  public.painel_cortesia(text), public.painel_estender(text,int),
  public.painel_bloquear(text,boolean),
  public.painel_atualizar_config(text,text,text)
  from public, anon;
grant execute on function public.painel_metricas(),
  public.painel_usuarios(text),
  public.painel_liberar_pro(text,int,int,text),
  public.painel_cortesia(text), public.painel_estender(text,int),
  public.painel_bloquear(text,boolean),
  public.painel_atualizar_config(text,text,text)
  to authenticated;

-- conferência
select proname from pg_proc
where pronamespace = 'public'::regnamespace and proname like 'painel_%'
order by proname;

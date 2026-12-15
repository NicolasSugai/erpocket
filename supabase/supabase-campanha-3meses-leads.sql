-- ============================================================
-- Erpocket — campanha: gratuito de 3 meses + leads p/ estudo
-- Colar inteiro no Supabase → SQL Editor → Run. Idempotente.
-- Pré-requisitos: supabase-planos.sql e supabase-aprovacao-v10.sql
--
-- Decisão 15/12/2026: NOVOS aprovados ganham 3 meses grátis
-- (antes 12). Quem já entrou NÃO é tocado: esta migração só
-- troca a função admin_aprovar; assinaturas existentes ficam
-- como estão (Mari até 15/12/2027, cortesia do Nicolas).
-- Depois: Pro R$ 14,90/mês ou R$ 149/ano; quem veio do
-- gratuito tem 50% no 1º ano anual (R$ 74,50).
-- ============================================================

-- ---------- admin_aprovar: 3 meses para novos ----------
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
  values (v_uid, 'manual', 'antecipado', 'ativa', now(), now() + interval '3 months')
  on conflict (user_id) do update set plano = 'antecipado', status = 'ativa',
    origem = 'manual', inicio = now(), periodo_fim = now() + interval '3 months',
    updated_at = now();
  perform public._registrar(v_uid, 'aprovado', 'Acesso Antecipado 3 meses (campanha)');
  return 'OK: ' || p_email || ' aprovado até ' || (now() + interval '3 months')::date;
end $$;
revoke execute on function public.admin_aprovar(text,text) from anon, authenticated;
grant execute on function public.admin_aprovar(text,text) to service_role;

-- ---------- leads: campos de estudo de marketing ----------
-- Todos opcionais no banco (formulário decide o que pede);
-- consentimento é a exceção: sem ele, o INSERT é recusado.
alter table public.solicitacoes_acesso
  add column if not exists canal_principal text not null default ''
    check (canal_principal in ('','whatsapp','instagram','mercado_livre','shopee','loja_fisica','outro')),
  add column if not exists faturamento_faixa text not null default ''
    check (faturamento_faixa in ('','ate_1k','1k_3k','3k_5k','5k_10k','10k_30k','acima_30k','prefiro_nao_dizer')),
  add column if not exists maior_dor text not null default ''
    check (char_length(maior_dor) <= 60),
  add column if not exists sistema_atual text not null default ''
    check (char_length(sistema_atual) <= 60),
  add column if not exists origem text not null default ''
    check (char_length(origem) <= 80),
  add column if not exists utm_source text not null default '' check (char_length(utm_source) <= 80),
  add column if not exists utm_medium text not null default '' check (char_length(utm_medium) <= 80),
  add column if not exists utm_campaign text not null default '' check (char_length(utm_campaign) <= 80),
  add column if not exists consentimento boolean not null default false,
  add column if not exists consentimento_em timestamptz,
  add column if not exists ativou_em timestamptz,
  add column if not exists pagou_em timestamptz;

-- trigger de entrada: carimba consentimento, limpa campos de
-- funil (ativou/pagou são do admin/servidor, nunca de quem pede)
create or replace function public._solicitacao_leads_antes_insert()
returns trigger language plpgsql security definer set search_path = public
as $$
begin
  if new.consentimento is not true then
    raise exception 'consentimento necessario' using errcode = 'P0001';
  end if;
  new.consentimento_em := now();
  new.ativou_em := null;
  new.pagou_em := null;
  return new;
end $$;
revoke execute on function public._solicitacao_leads_antes_insert() from public, anon, authenticated;
drop trigger if exists solicitacoes_leads_antes_insert on public.solicitacoes_acesso;
create trigger solicitacoes_leads_antes_insert
  before insert on public.solicitacoes_acesso
  for each row execute function public._solicitacao_leads_antes_insert();

-- anon insere também os campos de estudo (nunca ativou/pagou,
-- nunca status/datas de decisão)
grant insert (canal_principal, faturamento_faixa, maior_dor, sistema_atual,
              origem, utm_source, utm_medium, utm_campaign, consentimento)
  on public.solicitacoes_acesso to anon;
-- admin atualiza o funil (ativou/pagou) pelo painel/SQL
grant update (ativou_em, pagou_em) on public.solicitacoes_acesso to authenticated;

-- policy de insert cobre os campos novos com os mesmos limites
drop policy if exists solicitacoes_insert_anon on public.solicitacoes_acesso;
create policy solicitacoes_insert_anon on public.solicitacoes_acesso
  for insert to anon
  with check (
    status = 'pendente'
    and decidida_em is null and decidida_por is null
    and consentimento is true
    and char_length(btrim(nome)) between 2 and 120
    and char_length(email) <= 254
    and lower(btrim(email)) ~ '^[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}$'
    and length(regexp_replace(whatsapp, '\\D', '', 'g')) between 10 and 13
    and char_length(btrim(tipo_negocio)) between 1 and 60
    and char_length(btrim(o_que_vende)) between 1 and 300
    and canal_principal in ('','whatsapp','instagram','mercado_livre','shopee','loja_fisica','outro')
    and faturamento_faixa in ('','ate_1k','1k_3k','3k_5k','5k_10k','10k_30k','acima_30k','prefiro_nao_dizer')
    and char_length(maior_dor) <= 60 and char_length(sistema_atual) <= 60
    and char_length(origem) <= 80 and char_length(utm_source) <= 80
    and char_length(utm_medium) <= 80 and char_length(utm_campaign) <= 80
  );

-- ---------- visão de exportação p/ Google Sheets ----------
-- Só admin/service_role lê. O Apps Script usa a service_role
-- guardada nas propriedades do script DELE (nunca no repo).
create or replace view public.leads_exportacao as
select s.id, s.criada_em as data_pedido, s.nome, s.email, s.whatsapp,
       s.tipo_negocio, s.o_que_vende, s.canal_principal,
       s.faturamento_faixa, s.maior_dor, s.sistema_atual,
       s.origem, s.utm_source, s.utm_medium, s.utm_campaign,
       s.status, s.decidida_em, s.ativou_em, s.pagou_em,
       s.consentimento, s.consentimento_em
from public.solicitacoes_acesso s;
revoke all on public.leads_exportacao from anon, authenticated;
grant select on public.leads_exportacao to service_role;

-- conferência
select 'admin_aprovar 3 meses + leads ok' as resultado;

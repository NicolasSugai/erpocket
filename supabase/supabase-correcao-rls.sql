-- ============================================================
-- Erpocket v0.8.1 — correção RLS de public.perfis (migração)
-- Colar inteiro no Supabase → SQL Editor → Run.
-- Idempotente: pode rodar de novo sem duplicar nem quebrar nada.
--
-- Problema: a policy perfis_update limita a LINHA (cada um só a
-- própria), mas não a COLUNA. Com um PATCH direto na API, qualquer
-- usuário logado podia mudar o próprio status (ex.: 'bloqueado' ->
-- 'ativo') e deve_trocar_senha (-> false, pulando a troca da senha
-- temporária).
--
-- Correção:
--  1) privilégio de UPDATE só nas colunas seguras do perfil;
--  2) RPC marcar_senha_trocada() (security definer) como único
--     caminho do app pra limpar deve_trocar_senha — é ela que o
--     app v0.8.1 chama depois de trocar a senha.
--
-- ORDEM IMPORTANTE: aplicar esta migração ANTES de distribuir o
-- app v0.8.1 / aprovar novos usuários nele. O app antigo (v0.8)
-- limpava a flag com PATCH direto e passa a receber 403 nesse
-- PATCH depois da migração (quem já trocou a senha não é afetado;
-- quem ainda está com senha temporária deve usar o v0.8.1).
-- service_role, SQL Editor e as funções admin_* (security
-- definer) continuam escrevendo normalmente.
-- ============================================================

-- colunas de conta (defensivo: já existem se supabase-planos.sql rodou)
alter table public.perfis add column if not exists nome text not null default '';
alter table public.perfis add column if not exists whatsapp text not null default '';
alter table public.perfis add column if not exists tipo_negocio text not null default '';
alter table public.perfis add column if not exists status text not null default 'ativo'
  check (status in ('pendente','ativo','bloqueado'));
alter table public.perfis add column if not exists aprovado_em timestamptz;
alter table public.perfis add column if not exists deve_trocar_senha boolean not null default true;

-- RLS: cada um só lê/edita a própria linha
alter table public.perfis enable row level security;
drop policy if exists perfis_select on public.perfis;
drop policy if exists perfis_update on public.perfis;
create policy perfis_select on public.perfis for select to authenticated
  using ((select auth.uid()) = id);
create policy perfis_update on public.perfis for update to authenticated
  using ((select auth.uid()) = id) with check ((select auth.uid()) = id);

-- privilégio por coluna: status, deve_trocar_senha, aprovado_em,
-- id e created_at ficam fora do alcance do usuário logado
revoke update on table public.perfis from anon, authenticated;
grant update (nome_negocio, nome, whatsapp, tipo_negocio, updated_at)
  on table public.perfis to authenticated;

-- único caminho do app pra limpar a flag depois de trocar a senha:
-- só mexe na própria linha e só põe false.
-- Retorna true se achou o perfil, false se não há perfil pra conta.
create or replace function public.marcar_senha_trocada()
returns boolean
language plpgsql security definer set search_path = public
as $$
declare v_uid uuid := (select auth.uid()); v_linhas integer;
begin
  if v_uid is null then return false; end if;
  update public.perfis
     set deve_trocar_senha = false, updated_at = now()
   where id = v_uid;
  get diagnostics v_linhas = row_count;
  return v_linhas > 0;
end $$;
revoke execute on function public.marcar_senha_trocada() from public, anon;
grant execute on function public.marcar_senha_trocada() to authenticated;

-- ---------- conferência (resultado aparece no SQL Editor) ----------
-- Esperado: authenticated com UPDATE só nas 5 colunas seguras;
-- nenhuma linha com status/deve_trocar_senha/aprovado_em.
select grantee, column_name, privilege_type
from information_schema.column_privileges
where table_schema = 'public' and table_name = 'perfis'
  and privilege_type = 'UPDATE'
  and grantee in ('anon', 'authenticated')
order by grantee, column_name;

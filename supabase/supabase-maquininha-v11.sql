-- Erpocket v0.11 — maquininha de cartão (colunas no lançamento).
-- Idempotente. Sem isto o app sobe sem as colunas novas (sync degrada
-- sozinho) e o detalhe bruto/taxa/parcela fica só no aparelho.
alter table public.lancamentos
  add column if not exists valor_bruto numeric(12,2) not null default 0,
  add column if not exists taxa_maquininha numeric(12,2) not null default 0,
  add column if not exists parcelas integer not null default 1,
  add column if not exists parcela_numero integer not null default 1,
  add column if not exists maquininha text not null default '',
  add column if not exists origem_externa text not null default '';
create unique index if not exists idx_lanc_origem_externa_user
  on public.lancamentos(user_id, origem_externa)
  where origem_externa <> '';

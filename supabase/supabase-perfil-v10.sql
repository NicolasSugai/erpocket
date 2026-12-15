-- ============================================================
-- Erpocket v0.10 — perfil do negócio + data de baixa + estoque
-- mínimo (migração). Colar inteiro no Supabase → SQL Editor →
-- Run. Idempotente.
--
-- O que entra:
--  1) configuracoes.porte_negocio / atividades_negocio /
--     limite_mei / das_mensal — perfil sincroniza com os ajustes.
--     (perfis.tipo_negocio já existe e o app espelha
--     "porte:atividade1,atividade2" nele; nada a criar aqui.)
--  2) lancamentos.data_baixa — data em que o dinheiro entrou/
--     saiu; o lucro do mês conta por ela.
--  3) produtos.estoque_minimo — aviso de reposição por item.
--
-- Até rodar, o app sobe ajustes/lançamentos/produtos sem essas
-- colunas e reenvia completo depois (nada se perde).
-- ============================================================

alter table public.configuracoes
  add column if not exists porte_negocio text not null default ''
    check (porte_negocio in ('', 'autonomo', 'mei', 'me', 'epp')),
  add column if not exists atividades_negocio text not null default '',
  add column if not exists limite_mei numeric(12,2) not null default 81000,
  add column if not exists das_mensal numeric(12,2) not null default 0;

alter table public.lancamentos
  add column if not exists data_baixa date;

alter table public.produtos
  add column if not exists estoque_minimo integer not null default 5;

-- conferência
select column_name from information_schema.columns
where table_schema = 'public'
  and ((table_name = 'configuracoes' and column_name in
        ('porte_negocio','atividades_negocio','limite_mei','das_mensal'))
    or (table_name = 'lancamentos' and column_name = 'data_baixa')
    or (table_name = 'produtos' and column_name = 'estoque_minimo'))
order by table_name, column_name;

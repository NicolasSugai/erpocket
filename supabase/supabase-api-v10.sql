-- ============================================================
-- Erpocket v0.10 — API pública segura + webhooks (migração)
-- Colar inteiro no Supabase → SQL Editor → Run. Idempotente:
-- pode rodar de novo sem duplicar nada.
--
-- Pré-requisitos: supabase-schema.sql + supabase-planos.sql +
-- supabase-sync-v09.sql já rodados (usa perfis/assinaturas/
-- pode_editar() e as tabelas pedidos/pagamentos/pedidos_market).
--
-- Desenho de segurança (resumo; detalhe em API.md):
--  * Chave de API: 32 bytes aleatórios (256 bits), formato
--    erp_live_<43 chars base64url>. No banco fica SÓ o SHA-256
--    (hex) + prefixo visível. Sem salt: salt protege senha fraca
--    contra rainbow table; chave aleatória de 256 bits não é
--    adivinhável nem com hash rápido — brute force é 2^256.
--  * A chave crua aparece UMA vez, no retorno de gerar_api_chave().
--    Nem o dono consegue reler depois (coluna hash sem grant).
--  * Revogação imediata: revogada_em preenchido = Edge Function
--    recusa na próxima chamada (sem cache de chave na função).
--  * Segredo de webhook NÃO é gravado em lugar nenhum: ele é
--    derivado na Edge Function de um master secret que só existe
--    como variável de ambiente (ERPOCKET_WEBHOOK_MASTER_SECRET):
--      segredo = whsec_ + base64url(HMAC-SHA256(master,
--                  'erpocket-webhook-v1:' || webhook_id || ':' || versao))
--    Vazamento do banco, sozinho, não expõe segredo nenhum nem
--    permite forjar assinatura. Rotação = segredo_versao + 1
--    (Edge Function devolve o novo segredo uma vez).
--    Por isso criar webhook é pela Edge Function (JWT do app),
--    não por RPC: o SQL não conhece o master secret — de propósito.
--  * Escrita via API exige plano que pode editar (mesma trava do
--    app). Leitura (vendas:ler) nunca é bloqueada por plano —
--    exportar é direito do dono, igual ao resto do Erpocket.
-- ============================================================

create extension if not exists pgcrypto;

-- ============================================================
-- 1) Tabelas
-- ============================================================

-- ---------- chaves de API ----------
create table if not exists public.api_chaves (
  id          uuid primary key default gen_random_uuid(),
  user_id     uuid not null references auth.users(id) on delete cascade,
  nome        text not null check (char_length(btrim(nome)) between 1 and 60),
  prefixo     text not null,               -- ex.: 'erp_live_Ab3dEf' (identifica, não autentica)
  hash_sha256 text not null unique,        -- SHA-256 hex da chave crua; chave crua NUNCA gravada
  escopos     text[] not null check (
                cardinality(escopos) >= 1
                and escopos <@ array['vendas:ler','pedidos:criar','lancamentos:criar']::text[]),
  criada_em   timestamptz not null default now(),
  ultimo_uso  timestamptz,
  revogada_em timestamptz                  -- null = ativa; preenchido = revogada (imediato)
);
create index if not exists api_chaves_user_idx on public.api_chaves (user_id, criada_em desc);
-- busca da Edge Function é por hash (unique acima já cria o índice)

-- ---------- log de uso (rate limit + auditoria, sem payload) ----------
create table if not exists public.api_logs (
  id         bigint generated always as identity primary key,
  user_id    uuid references auth.users(id) on delete cascade,   -- null = chave inválida
  chave_id   uuid references public.api_chaves(id) on delete set null,
  metodo     text not null default '',
  endpoint   text not null default '',     -- rota normalizada, SEM query string
  status     integer not null default 0,   -- 0 = em processamento; depois vira o HTTP final
  duracao_ms integer,
  criado_em  timestamptz not null default now()
  -- propositalmente SEM: corpo da requisição, chave, IP cru, dados do cliente
);
create index if not exists api_logs_chave_janela_idx
  on public.api_logs (chave_id, criado_em desc);
create index if not exists api_logs_user_idx
  on public.api_logs (user_id, criado_em desc);
create index if not exists api_logs_criado_idx on public.api_logs (criado_em);

-- ---------- webhooks ----------
create table if not exists public.webhooks (
  id             uuid primary key default gen_random_uuid(),
  user_id        uuid not null references auth.users(id) on delete cascade,
  url            text not null check (url ~ '^https://' and char_length(url) <= 500),
  eventos        text[] not null check (
                   cardinality(eventos) >= 1
                   and eventos <@ array['venda.criada','pagamento.confirmado']::text[]),
  segredo_versao integer not null default 1,  -- rotação incrementa; segredo em si não existe no banco
  ativo          boolean not null default true,
  criado_em      timestamptz not null default now(),
  atualizado_em  timestamptz not null default now()
);
create index if not exists webhooks_user_idx on public.webhooks (user_id, criado_em desc);

-- ---------- entregas de webhook (outbox) ----------
create table if not exists public.webhook_entregas (
  id                uuid primary key default gen_random_uuid(),
  user_id           uuid not null references auth.users(id) on delete cascade,
  webhook_id        uuid not null references public.webhooks(id) on delete cascade,
  evento            text not null check (evento in ('venda.criada','pagamento.confirmado')),
  payload           jsonb not null,          -- mínimo: ids, data, valor. Sem CPF/nome/telefone.
  status            text not null default 'pendente'
                      check (status in ('pendente','enviando','entregue','falhou')),
  tentativas        integer not null default 0,
  proxima_tentativa timestamptz not null default now(),
  ultimo_status_http integer,
  ultimo_erro       text not null default '', -- truncado, sem corpo de resposta
  criado_em         timestamptz not null default now(),
  entregue_em       timestamptz
);
create index if not exists webhook_entregas_fila_idx
  on public.webhook_entregas (status, proxima_tentativa);
create index if not exists webhook_entregas_user_idx
  on public.webhook_entregas (user_id, criado_em desc);

-- ---------- idempotência de lançamento via API ----------
-- POST /v1/lancamentos com header Idempotency-Key grava a chave aqui;
-- repetição do mesmo POST devolve o lançamento existente, sem duplicar.
alter table public.lancamentos add column if not exists api_codigo text;
create unique index if not exists lancamentos_api_codigo_unico
  on public.lancamentos (user_id, api_codigo)
  where api_codigo is not null and api_codigo <> '';

-- ============================================================
-- 2) RLS + privilégios por coluna
-- Dono (JWT do app) lê só o próprio e só colunas seguras.
-- hash_sha256 NUNCA tem grant pra authenticated: nem o dono lê.
-- Escrita nas tabelas da API: ninguém direto — só RPCs abaixo
-- (chaves) e Edge Function com service_role (webhooks/logs).
-- ============================================================
alter table public.api_chaves       enable row level security;
alter table public.api_logs         enable row level security;
alter table public.webhooks         enable row level security;
alter table public.webhook_entregas enable row level security;

drop policy if exists api_chaves_select on public.api_chaves;
create policy api_chaves_select on public.api_chaves
  for select to authenticated using ((select auth.uid()) = user_id);

drop policy if exists api_logs_select on public.api_logs;
create policy api_logs_select on public.api_logs
  for select to authenticated using ((select auth.uid()) = user_id);

drop policy if exists webhooks_select on public.webhooks;
create policy webhooks_select on public.webhooks
  for select to authenticated using ((select auth.uid()) = user_id);

drop policy if exists webhook_entregas_select on public.webhook_entregas;
create policy webhook_entregas_select on public.webhook_entregas
  for select to authenticated using ((select auth.uid()) = user_id);

-- sem policy de insert/update/delete = cliente não escreve direto.
-- E o grant por coluna fecha a leitura do hash mesmo com select *:
revoke all on public.api_chaves, public.api_logs,
              public.webhooks, public.webhook_entregas
  from anon, authenticated;
grant select (id, user_id, nome, prefixo, escopos, criada_em, ultimo_uso, revogada_em)
  on public.api_chaves to authenticated;
grant select (id, user_id, chave_id, metodo, endpoint, status, duracao_ms, criado_em)
  on public.api_logs to authenticated;
grant select (id, user_id, url, eventos, segredo_versao, ativo, criado_em, atualizado_em)
  on public.webhooks to authenticated;
grant select (id, user_id, webhook_id, evento, payload, status, tentativas,
              proxima_tentativa, ultimo_status_http, ultimo_erro, criado_em, entregue_em)
  on public.webhook_entregas to authenticated;

-- Views de conveniência pro app (security_invoker: RLS + grants do
-- próprio usuário valem; a view não amplia acesso nenhum).
create or replace view public.minhas_api_chaves
  with (security_invoker = true) as
  select id, nome, prefixo, escopos, criada_em, ultimo_uso, revogada_em
  from public.api_chaves;
create or replace view public.meus_webhooks
  with (security_invoker = true) as
  select id, url, eventos, ativo, criado_em, atualizado_em
  from public.webhooks;
grant select on public.minhas_api_chaves, public.meus_webhooks to authenticated;
revoke all on public.minhas_api_chaves, public.meus_webhooks from anon;

-- ============================================================
-- 3) RPCs do app (JWT): gerar / revogar chave, ligar/desligar webhook
-- ============================================================

-- Gera a chave NO SERVIDOR e devolve a crua UMA vez.
-- Exige conta ativa; NÃO exige pode_editar() (chave de leitura é
-- exportação; escopo de escrita é barrado no uso se o plano vencer).
create or replace function public.gerar_api_chave(p_nome text, p_escopos text[])
returns table (id uuid, prefixo text, chave text)
language plpgsql security definer set search_path = public
as $$
declare
  v_uid    uuid := (select auth.uid());
  v_chave  text;
  v_id     uuid;
  v_prefixo text;
begin
  if v_uid is null then
    raise exception 'precisa estar logado' using errcode = '28000';
  end if;
  if not exists (select 1 from public.perfis where perfis.id = v_uid and status = 'ativo') then
    raise exception 'conta não está ativa' using errcode = '42501';
  end if;
  if p_nome is null or char_length(btrim(p_nome)) not between 1 and 60 then
    raise exception 'nome da chave: 1 a 60 caracteres' using errcode = '22023';
  end if;
  if p_escopos is null or cardinality(p_escopos) < 1
     or not (p_escopos <@ array['vendas:ler','pedidos:criar','lancamentos:criar']::text[]) then
    raise exception 'escopo inválido' using errcode = '22023';
  end if;
  -- teto simples anti-abuso/anti-bagunça: 5 chaves ativas por conta
  if (select count(*) from public.api_chaves
      where user_id = v_uid and revogada_em is null) >= 5 then
    raise exception 'limite de 5 chaves ativas — revogue uma antes' using errcode = '54000';
  end if;

  -- 32 bytes do gerador criptográfico do Postgres -> base64url (43 chars)
  v_chave := 'erp_live_' || rtrim(translate(encode(gen_random_bytes(32), 'base64'),
                                           '+/', '-_'), '=');
  v_prefixo := left(v_chave, 15);  -- 'erp_live_' + 6 chars: identifica sem autenticar

  insert into public.api_chaves (user_id, nome, prefixo, hash_sha256, escopos)
  values (v_uid, btrim(p_nome), v_prefixo,
          encode(digest(v_chave, 'sha256'), 'hex'),
          -- deduplica mantendo só escopos válidos
          (select array_agg(distinct e) from unnest(p_escopos) as e))
  returning api_chaves.id into v_id;

  return query select v_id, v_prefixo, v_chave;
end $$;
revoke execute on function public.gerar_api_chave(text, text[]) from public, anon;
grant execute on function public.gerar_api_chave(text, text[]) to authenticated;

-- Revogação imediata e definitiva (não existe "desrevogar": gera outra).
create or replace function public.revogar_api_chave(p_id uuid)
returns boolean
language plpgsql security definer set search_path = public
as $$
declare v_linhas integer;
begin
  update public.api_chaves set revogada_em = now()
   where id = p_id and user_id = (select auth.uid()) and revogada_em is null;
  get diagnostics v_linhas = row_count;
  return v_linhas > 0;
end $$;
revoke execute on function public.revogar_api_chave(uuid) from public, anon;
grant execute on function public.revogar_api_chave(uuid) to authenticated;

-- Ligar/desligar webhook pelo app (criar/rotacionar é na Edge Function,
-- porque o segredo nasce do master secret que o SQL não conhece).
create or replace function public.alternar_webhook(p_id uuid, p_ativo boolean)
returns boolean
language plpgsql security definer set search_path = public
as $$
declare v_linhas integer;
begin
  update public.webhooks set ativo = p_ativo, atualizado_em = now()
   where id = p_id and user_id = (select auth.uid());
  get diagnostics v_linhas = row_count;
  return v_linhas > 0;
end $$;
revoke execute on function public.alternar_webhook(uuid, boolean) from public, anon;
grant execute on function public.alternar_webhook(uuid, boolean) to authenticated;

-- ============================================================
-- 4) Funções SÓ da Edge Function (service_role)
-- ============================================================

-- pode_editar() depende de auth.uid(); a Edge Function autentica por
-- chave de API (sem JWT), então precisa da versão por user_id.
create or replace function public.pode_editar_usuario(p_user_id uuid)
returns boolean language sql stable security definer set search_path = public
as $$
  select exists (
    select 1 from public.assinaturas a
    join public.perfis p on p.id = a.user_id
    where a.user_id = p_user_id
      and p.status = 'ativo'
      and a.status in ('ativa','graca','cortesia')
      and (a.periodo_fim is null or a.periodo_fim > now())
  );
$$;
revoke execute on function public.pode_editar_usuario(uuid) from public, anon, authenticated;
grant execute on function public.pode_editar_usuario(uuid) to service_role;

-- Resumo de vendas do período (GET /v1/vendas/resumo).
create or replace function public.vendas_resumo(p_user_id uuid, p_desde date, p_ate date)
returns table (quantidade bigint, total numeric)
language sql stable security definer set search_path = public
as $$
  select count(*), coalesce(sum(total), 0)
  from public.pedidos
  where user_id = p_user_id and deleted_at is null and not exemplo
    and data >= p_desde and data <= p_ate;
$$;
revoke execute on function public.vendas_resumo(uuid, date, date) from public, anon, authenticated;
grant execute on function public.vendas_resumo(uuid, date, date) to service_role;

-- Reivindica entregas vencidas sem duas execuções pegarem a mesma
-- (for update skip locked). Marca 'enviando' e conta a tentativa.
create or replace function public.reivindicar_entregas(p_limite integer default 20)
returns setof public.webhook_entregas
language sql security definer set search_path = public
as $$
  update public.webhook_entregas e
     set status = 'enviando', tentativas = e.tentativas + 1,
         proxima_tentativa = now()  -- marca o início desta tentativa
   where e.id in (
     select id from public.webhook_entregas
      where (status = 'pendente' and proxima_tentativa <= now())
         -- dispatcher morreu no meio: 'enviando' há +15 min volta pra fila
         or (status = 'enviando'
             and proxima_tentativa <= now() - interval '15 minutes')
      order by proxima_tentativa
      limit least(greatest(p_limite, 1), 50)
      for update skip locked)
  returning e.*;
$$;
revoke execute on function public.reivindicar_entregas(integer) from public, anon, authenticated;
grant execute on function public.reivindicar_entregas(integer) to service_role;

-- Retenção: log de API 90 dias, entregas concluídas 90 dias.
-- (Banco free tem 500 MB; log sem poda é o que enche.)
create or replace function public.limpar_api_antiga()
returns void language sql security definer set search_path = public
as $$
  delete from public.api_logs where criado_em < now() - interval '90 days';
  delete from public.webhook_entregas
   where status in ('entregue','falhou') and criado_em < now() - interval '90 days';
$$;
revoke execute on function public.limpar_api_antiga() from public, anon, authenticated;
grant execute on function public.limpar_api_antiga() to service_role;

-- ============================================================
-- 5) Outbox: eventos nascem por trigger, na mesma transação
-- da venda/pagamento. Se o app sincronizou, o evento existe —
-- não depende de o app "lembrar" de avisar.
-- Payload mínimo: sem nome/CPF/telefone do cliente, sem código
-- Pix/txid. Quem recebe busca o detalhe na API se tiver escopo.
-- ============================================================
create or replace function public.enfileirar_webhook(
  p_user_id uuid, p_evento text, p_payload jsonb)
returns void language sql security definer set search_path = public
as $$
  insert into public.webhook_entregas (user_id, webhook_id, evento, payload)
  select p_user_id, w.id, p_evento, p_payload
  from public.webhooks w
  where w.user_id = p_user_id and w.ativo and p_evento = any (w.eventos);
$$;
revoke execute on function public.enfileirar_webhook(uuid, text, jsonb)
  from public, anon, authenticated;

create or replace function public.trg_venda_criada()
returns trigger language plpgsql security definer set search_path = public
as $$
begin
  if new.deleted_at is null and not new.exemplo then
    perform public.enfileirar_webhook(new.user_id, 'venda.criada',
      jsonb_build_object(
        'venda_id', new.id,
        'data', new.data,
        'quantidade', new.qtd,
        'total', new.total));
  end if;
  return new;
end $$;
drop trigger if exists pedidos_webhook_venda on public.pedidos;
create trigger pedidos_webhook_venda
  after insert on public.pedidos
  for each row execute function public.trg_venda_criada();

create or replace function public.trg_pagamento_confirmado()
returns trigger language plpgsql security definer set search_path = public
as $$
begin
  if new.status = 'confirmado' and new.deleted_at is null and not new.exemplo
     and (tg_op = 'INSERT' or old.status is distinct from 'confirmado') then
    perform public.enfileirar_webhook(new.user_id, 'pagamento.confirmado',
      jsonb_build_object(
        'pagamento_id', new.id,
        'tipo', new.tipo,
        'valor', new.valor,
        'data_confirmacao', new.data_confirmacao));
  end if;
  return new;
end $$;
drop trigger if exists pagamentos_webhook_confirmado on public.pagamentos;
create trigger pagamentos_webhook_confirmado
  after insert or update of status on public.pagamentos
  for each row execute function public.trg_pagamento_confirmado();

-- funções de trigger não são API: ninguém chama direto
revoke execute on function public.trg_venda_criada(),
  public.trg_pagamento_confirmado() from public, anon, authenticated;

-- ============================================================
-- 6) Agendamento (OPCIONAL, rodar à parte — ver API.md §Deploy)
-- O dispatcher de webhooks e a poda de logs rodam por pg_cron +
-- pg_net chamando a Edge Function. Fica comentado porque precisa
-- do segredo de disparo, que NÃO pode ficar em arquivo do repo.
-- Passo a passo exato no API.md.
-- ============================================================

-- ---------- conferência ----------
select 'api_chaves' as tabela, count(*) as linhas from public.api_chaves
union all select 'api_logs', count(*) from public.api_logs
union all select 'webhooks', count(*) from public.webhooks
union all select 'webhook_entregas', count(*) from public.webhook_entregas;

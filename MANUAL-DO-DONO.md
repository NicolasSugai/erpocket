# Erpocket — Manual do Dono

> Pra você operar tudo sozinho, sem depender de ninguém e sem SQL no
> dia a dia. Seu painel é:
> **https://nicolassugai.github.io/erpocket/admin.html**
> Entre com `devsugainicolasd@gmail.com` e a senha que você trocou no
> primeiro acesso ao app. Guarde este manual.

## 1. Aprovar quem pediu acesso (1 minuto)

1. Abra o painel → aba **Solicitações** (já abre nela).
2. Confira nome, e-mail, WhatsApp e o que a pessoa vende.
3. **Aprovar e liberar 3 meses** → confirme.
4. O sistema cria a conta, gera a senha temporária e mostra a
   **mensagem pronta**. Toque **Enviar no WhatsApp** (abre a conversa
   da pessoa com o texto) ou **Copiar mensagem** e cole onde quiser.
5. Não quer a pessoa? **Recusar** → mensagem gentil pronta, nenhuma
   conta é criada. Mudou de ideia depois: filtro **Recusadas** →
   **Aprovar mesmo assim**.

A senha temporária só aparece nessa hora. Se fechar sem copiar, veja
"Esqueceu a senha" no capítulo do banco (§8.4).

## 2. Cobrar e liberar o Pro (5 minutos por venda)

1. Cliente chamou no WhatsApp querendo assinar.
2. Painel → aba **Cobrar / Liberar Pro**: preencha e-mail e nome
   dele, escolha o plano (mensal R$ 14,90 · anual R$ 149 · fundador
   R$ 74,50) → **Copiar cobrança Pix** → cole no WhatsApp dele.
   A mensagem já leva sua chave Pix (telefone, Santander).
3. Ele paga e manda o comprovante. **Confira no seu banco** se caiu
   (comprovante sozinho não prova nada).
4. Clique **Comprovante conferido — Liberar Pro** → confirme.
   O sistema soma os meses ao tempo que ele já tinha, registra
   valor e origem, e mostra a **confirmação pronta** pra enviar.
5. Pronto: o plano aparece ativo no app dele. Venceu e não renovou?
   Vira somente leitura sozinho (consulta e exporta, não lança),
   com 7 dias de graça antes de travar. Renovando, volta na hora.

## 3. Usuários: cortesia, estender, bloquear

Painel → aba **Usuários** → busque por e-mail ou nome. Em cada pessoa:

- **Liberar Pro** — leva pra aba de cobrança já preenchida.
- **Cortesia** — grátis permanente (amigo, parceiro). Cuidado: não
  tem vencimento.
- **Estender 1 mês** — soma 1 mês ao vencimento atual (compensação,
  atraso seu, etc.).
- **Bloquear / Desbloquear** — bloqueado vira somente leitura sem
  perder dados. Use pra abuso ou chargeback; desbloquear desfaz.

## 4. Métricas

Painel → aba **Métricas**: usuários, gratuito ativo, pagantes,
cortesias, vencendo em 30 dias, expirados, bloqueados, pendentes e
receita mensal equivalente. Olhe 1x por semana; **vencendo em 30
dias** é sua lista de renovação — chame essas pessoas antes de vencer.

## 5. Publicar versão nova do app

1. GitHub → repositório `erpocket` → **Releases → Draft a new
   release** → tag nova (ex.: `v0.11.0`) → título e notas em
   português simples → arraste o arquivo `.apk` → **Publish**.
2. Copie o link direto do arquivo (botão direito no asset →
   copiar link). Formato:
   `https://github.com/NicolasSugai/erpocket/releases/download/v0.11.0/erpocket-v0.11.apk`
3. Painel → aba **Versão do app** → versão `0.11`, cole o link →
   **Salvar versão**. Quem estiver em versão antiga vê o aviso no
   app e atualiza com 1 toque. Quem já está na atual não vê nada.
4. Mensagem de manutenção (opcional): texto que aparece no app
   durante uma manutenção programada. Apague depois.

## 6. Onde ficam suas contas e chaves

| O quê | Onde | Observação |
|---|---|---|
| Painel admin | nicolassugai.github.io/erpocket/admin.html | login devsugainicolasd@gmail.com |
| Banco/contas | supabase.com → projeto **erpocket** | capítulo 8 |
| Código/site/releases | github.com/NicolasSugai/erpocket | login via Google |
| Landing | nicolassugai.github.io/erpocket | formulário cai no painel |
| Recebimento | Pix telefone, Santander | chave vai na cobrança do painel |
| E-mail profissional | devsugainicolasd@gmail.com | cadastros e contato |

**Nunca compartilhe:** senha do Supabase/GitHub/e-mail, a
`service_role` key do Supabase, a senha do banco de dados. A
"publishable/anon key" é pública por desenho (está no app) — essa
pode aparecer. Quem pedir sua senha ou a service_role está te
golpeando, sem exceção.

## 7. Rotina da semana (15–30 min)

- **Todo dia útil, 1 min:** painel → Solicitações pendentes.
- **Segunda, 10 min:** Métricas + vencendo em 30 dias → chamar quem
  vai vencer.
- **Sexta, 5 min:** conferir se algum comprovante ficou sem liberar.

---

# 8. Banco de dados (Supabase) — operações

Você quase nunca precisa entrar aqui: o painel faz o dia a dia. Este
capítulo é pra quando o painel falhar ou você quiser conferir algo.

## 8.1 Onde entrar e o mapa da casa

1. **supabase.com** → **Sign in** → **Continue with GitHub**
   (sua conta entra pelo Google; não há senha do GitHub pra lembrar).
2. Projeto **erpocket** (região São Paulo). Se aparecer "paused",
   veja §8.9.
3. Menu da esquerda, o que cada área faz:

| Área | Pra que serve | Você usa quando |
|---|---|---|
| **Table Editor** | Ver/editar as tabelas como planilha | Conferir um usuário, uma solicitação |
| **SQL Editor** | Rodar comandos (copy-paste deste manual) | Painel falhou; aplicar atualização |
| **Authentication** | Contas de login (e-mail/senha) | Criar usuário na mão, redefinir senha |
| **Storage** | Arquivos: backups e anexos dos clientes | Conferir se backup subiu |
| **Edge Functions** | Programinhas do servidor (aprovar-acesso, api…) | Deploy/atualizar função (§8.10) |
| **Settings → API** | URL do projeto e chaves | Só olhar; não trocar nada |
| **Settings → General** | Nome, região, pausar projeto | Quase nunca |

## 8.2 Ver usuários e planos

Table Editor → tabela **assinaturas**: uma linha por pessoa com
`plano` (antecipado/pro/cortesia), `status`, `periodo_fim`
(vencimento) e `valor_centavos`. Tabela **perfis**: nome, WhatsApp,
`status` (ativo/bloqueado). Authentication → **Users**: quem tem
login criado. **Não edite na mão** — use o painel ou os comandos
abaixo, que registram histórico.

## 8.3 Comandos prontos (SQL Editor → colar → Run)

Troque só o e-mail entre aspas. Cada comando responde `OK: ...` ou
`ERRO: ...` explicando.

**Aprovar na mão** (se o painel falhar; a conta precisa existir —
crie antes em Authentication → Users → Add user, com senha
temporária e "Auto Confirm User" ligado):

```sql
select public.admin_aprovar('cliente@email.com', 'Nome do Cliente');
```

**Liberar Pro** (12 = meses; troque pra 1 no mensal):

```sql
select public.admin_liberar_pro('cliente@email.com', 12, 'pix_manual', null);
```

**Cortesia permanente / Estender / Bloquear e desbloquear:**

```sql
select public.admin_cortesia('cliente@email.com');
select public.admin_estender('cliente@email.com', 1);
select public.admin_bloquear('cliente@email.com', true);   -- bloquear
select public.admin_bloquear('cliente@email.com', false);  -- desbloquear
```

**Métricas e quem vence em 30 dias:**

```sql
select * from public.admin_metricas;
select * from public.admin_vencendo_30d;
```

**Mudar versão atual do app** (mesmo que a aba Versão do painel):

```sql
update public.config_app
   set versao_atual = '0.11',
       url_apk = 'https://github.com/NicolasSugai/erpocket/releases/download/v0.11.0/erpocket-v0.11.apk',
       updated_at = now()
 where id = 1;
```

**Mensagem de manutenção** (aparece no app; apague com `''` depois):

```sql
update public.config_app
   set mensagem_manutencao = 'Manutenção hoje às 3h, volta em minutos.'
 where id = 1;
```

**Feature flags** (ligar/desligar recurso sem nova versão — só use
se souber qual flag o app lê; hoje: `marketplaces`):

```sql
update public.config_app
   set recursos = recursos || '{"marketplaces": true}'::jsonb
 where id = 1;
```

## 8.4 Esqueceu a senha / senha temporária perdida

Authentication → **Users** → clique no usuário → **Send password
recovery** (e-mail) ou defina uma senha nova você mesmo e mande pra
pessoa pelo WhatsApp, pedindo pra trocar no app. Nunca peça a senha
atual de ninguém.

## 8.5 Backup do banco

- **Do cliente:** o app faz backup diário no aparelho e na nuvem
  (Storage → bucket **backups**, uma pasta por usuário). Se o
  servidor cair, o app continua offline e nada se perde.
- **Seu (contas/planos):** o plano gratuito **não** tem backup
  automático do banco. 1x por mês, no SQL Editor, rode e salve o
  resultado num arquivo seu:

```sql
select u.email, p.nome, a.plano, a.status, a.periodo_fim, a.valor_centavos
from public.assinaturas a
join auth.users u on u.id = a.user_id
left join public.perfis p on p.id = a.user_id
order by u.email;
```

Isso basta pra reconstruir quem pagou o quê. Com receita, o plano
pago do Supabase traz backup diário automático (§8.9).

## 8.6 O que NUNCA mexer

- **RLS / policies** (Table Editor → cadeado, ou comandos com
  `policy`): é a fechadura que impede um cliente de ver dados do
  outro. Não desative, não "abra pra testar".
- **`service_role` key** (Settings → API): é a chave-mestra. Não
  cole em site, app, planilha, chat ou código. Só existe dentro das
  Edge Functions, injetada pela plataforma.
- **Apagar tabelas/colunas** ou rodar comando com `drop`/`delete`
  sem saber exatamente o quê: não tem lixeira.
- **Senha do banco** (Settings → Database): não precisa dela pra
  nada do dia a dia; se um dia resetar, guarde em cofre de senhas.
- **Cadastro público** (Authentication → Providers → "Allow new
  users to sign up"): fica **desligado**. Ligar abre conta pra
  qualquer um sem sua aprovação.

## 8.7 Se algo der errado

| Sintoma | O que fazer |
|---|---|
| Painel diz "falta rodar supabase-admin-painel.sql" | SQL Editor → cole o arquivo `supabase/supabase-admin-painel.sql` do repo → Run (uma vez só) |
| Aprovar falha / função não existe | Edge Functions: confira se `aprovar-acesso` está deployada (§8.10); enquanto isso, aprove na mão (§8.3) |
| Cliente pagou e não liberou | Confira o e-mail exato dele no painel → Usuários → Liberar Pro de novo (soma meses; se duplicar, estenda negativo não existe — compense no próximo vencimento e anote) |
| App de todo mundo sem conectar | supabase.com → projeto pausado? (§8.9) Status em status.supabase.com |
| Apaguei/editei algo errado | Pare. Não rode mais nada. Veja §8.5 (sua cópia mensal) e o histórico em `assinatura_eventos`; reconstruir plano é 1 comando §8.3 |
| Suspeita de invasão | Troque senhas (Supabase, GitHub, e-mail), ligue 2FA, bloqueie o usuário suspeito no painel |

## 8.8 Limites do plano gratuito e quando subir

Hoje: custo R$ 0. Limites que importam: projeto **pausa após ~1
semana sem uso** (uso diário evita), teto prático de **150 contas**
na sua operação, e-mail embutido limitado (por isso a mensagem de
boas-vindas vai pelo seu WhatsApp), sem backup automático do banco.

Suba pro plano pago (~US$ 25/mês) **só com receita já recebida** e
quando um destes bater: ~30 pagantes, pausa virando risco, ou
precisar de backup automático. Pela sua regra: gastar 1 só depois
de receber 3 — o upgrade sai do lucro, nunca do bolso.

## 8.9 Pausar / reativar o projeto

Pausado por inatividade: abra o projeto → **Restore project** →
aguarde alguns minutos. Contas e dados voltam como estavam; o app
dos clientes volta a sincronizar sozinho. Não pause de propósito
com cliente ativo: login, sync e painel param junto.

## 8.10 Edge Functions (deploy, quando precisar)

Só quando uma função nova/atualizada for entregue:

1. Supabase → **Edge Functions** → **Deploy a new function** →
   editor no navegador.
2. Nome exato da função (ex.: `aprovar-acesso`), apague o exemplo,
   cole o conteúdo de `supabase/functions/<nome>/index.ts` do repo
   → **Deploy**.
3. **Secrets:** nenhum pra criar nas funções atuais — URL e chaves
   são injetadas pela plataforma. Nunca cole service_role no código.
4. Deixe **Verify JWT** ligado.
5. Teste aprovando uma solicitação sua de teste antes de divulgar.

## 8.11 Aplicar atualização de banco (SQL novo)

Quando uma versão nova trouxer arquivo `supabase-*.sql`: SQL Editor
→ New query → cole o arquivo inteiro → **Run** → confira a mensagem
de sucesso/conferência no fim. Os arquivos são idempotentes: rodar
de novo não duplica nem apaga. Rode **antes** de divulgar a versão
nova do app que depende dele.

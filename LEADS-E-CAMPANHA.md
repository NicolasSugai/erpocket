# Erpocket — campanha 3 meses, leads e estudo de marketing

> Decisão 15/12/2026: gratuito cai de 12 para **3 meses** para
> novos aprovados. Quem já entrou mantém o prometido (Mari até
> 15/12/2027; cortesia do Nicolas sem fim). Nada é retirado de
> ninguém. Depois: **Pro R$ 14,90/mês ou R$ 149/ano**, com
> **50% no 1º ano do anual (R$ 74,50)** pra quem veio do gratuito.

## Por que 3 meses e por que manter os 50%

- 12 meses grátis adiava a primeira receita pra 2027 e competia
  com o próprio Pro. 3 meses é tempo de sobra pra criar hábito
  (3 fechamentos de mês) e traz a decisão de pagar pra perto.
- Manter 50% no anual: o desconto vira o empurrão pra fechar o
  ano à vista (R$ 74,50 recebidos de uma vez, ~R$ 70 líquidos),
  que é o que paga domínio/Play/infra sem sair do bolso. Cortar
  o desconto junto com o prazo seria apertar duas vezes.
- Conta de bolso: cada aprovado custa ~R$ 0 (free tier); se 1 em
  5 converter no anual com desconto, cada 5 aprovados ≈ R$ 70.

## Fluxo do lead (uma fila só)

```
landing (formulário + consentimento + UTM)
   └─► solicitacoes_acesso (Supabase, status pendente)
          ├─► painel admin.html: aprovar (3 meses) / recusar
          └─► Apps Script (1x/hora) ─► Google Sheets "Leads"
```

A planilha é **espelho de estudo**; a fonte da verdade é o
Supabase. Status na planilha: pendente/aprovada/recusada +
`ativou_em`/`pagou_em` marcados no painel/SQL quando acontecer.

## O que coletamos — e que decisão cada campo compra

| Campo | Obrigatório? | Decisão que ele alimenta |
|---|---|---|
| Nome, e-mail, WhatsApp | Sim | Conta, contato, recuperação |
| Tipo/porte (MEI, autônomo, ME…) | Sim | Linguagem, radar MEI, segmentação |
| O que vende | Sim | Nicho: onde anunciar, exemplos na página |
| Canal principal (WhatsApp/IG/ML/Shopee/loja) | Não | Prioridade de integração e de canal de anúncio |
| Faturamento em faixas | Não | Preço: quem fatura 10k+ paga 14,90 sem piscar; até 1k precisa de outro argumento |
| Maior dor | Não | Manchete da campanha e ordem do roteiro do produto |
| Sistema atual (caderno/planilha/outro/nada) | Não | Objeção principal e comparação honesta |
| Origem + UTM | Automático | Qual post/canal traz lead que ativa e paga (não só clique) |
| Data, status, ativou, pagou | Automático | Funil: pedido → aprovado → ativou → pagou, por canal e por dor |
| Consentimento + data | Sim | Base legal LGPD; sem ele o banco recusa |

**Não coletamos:** CPF/CNPJ, endereço, data de nascimento, dados
bancários, faturamento exato (faixa basta e não espanta), nada de
terceiros. Campo que não muda decisão é atrito e risco LGPD.

## Como usar os dados (estudos prontos na planilha)

1. **Conversão por canal/UTM** — investir tempo (e um dia anúncio)
   só no canal que traz pagante, não curioso.
2. **Dor × ativação** — se "não sei meu lucro" ativa mais, é a
   manchete; se "fiado" paga mais, é o recurso a destacar.
3. **Faixa de faturamento × pagamento** — valida preço e onde o
   desconto de 50% é necessário ou é dinheiro jogado fora.
4. **Sistema atual** — quem vem de planilha precisa de importação;
   quem vem de caderno precisa de onboarding guiado.
5. **Tempo pedido→ativação→pagamento** — onde o funil vaza e
   quanto tempo de gratuito é o ideal (testar 3 meses com dados).

## Planilha Google — seus 5 minutos (uma vez)

1. Google Drive → nova **Planilha** chamada `Erpocket — Leads`
   (conta sua; **não compartilhe** — acesso restrito só a você).
2. **Extensões → Apps Script**, apague o exemplo e cole o conteúdo
   de `leads-planilha-apps-script.gs`.
3. Engrenagem **Configurações do projeto → Propriedades do script**:
   `SUPABASE_URL` = `https://xqvlordqozyhqsvzovcb.supabase.co` e
   `SUPABASE_SERVICE_KEY` = service_role (Supabase → Project
   Settings → API Keys). Ela fica só aí — nunca no repo/landing.
4. Rode `sincronizarLeads` uma vez e autorize. Confira a aba Leads.
5. Relógio **Acionadores → Adicionar**: `sincronizarLeads`, por
   tempo, **a cada 1 hora**. Pronto: lead novo cai sozinho.

Pré-requisito: rodar `supabase-campanha-3meses-leads.sql` no SQL
Editor (cria campos, visão de exportação e troca `admin_aprovar`
pra 3 meses) e redeploy da Edge Function `aprovar-acesso`
(mensagem passa a dizer 3 meses).

## LGPD do lead

- Consentimento explícito no formulário, finalidade declarada na
  Política de Privacidade (análise, contato, estudo agregado).
- Retenção: até 24 meses do pedido; depois apagar/anonimizar.
- Exclusão/revogação a pedido: apagar no Supabase **e** na planilha.
- Planilha restrita, sem compartilhamento; service_role só nas
  propriedades do script. Nunca vender/compartilhar a lista.

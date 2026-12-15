# Maquininhas no Erpocket — hoje e caminho pro automático

Estado em 15/12/2026 (v0.11, código publicado, release após teste do dono).

## O que funciona hoje (real, no app)

1. **Venda no cartão registrada na hora** — no Lançamento Rápido e no
   Vender do catálogo: débito, crédito à vista ou crédito parcelado
   (1–12x). Em **Configurações → Maquininha de cartão** o dono informa
   nome, taxas (%) e prazos (dias) do contrato dele — débito, crédito,
   parcelado (base + extra por parcela), prazo da 1ª parcela e
   intervalo. O app **não inventa taxa**: os padrões são só ponto de
   partida e a tela manda conferir o contrato.
2. **Líquido e recebível** — cada venda vira 1 conta a receber por
   parcela pelo valor líquido (bruto − taxa), com vencimento na data
   prevista de recebimento. Prazo 0 (antecipado) entra já recebido.
   O detalhe da conta mostra bruto, taxa e líquido; Relatórios soma
   "Taxas de maquininha no período".
3. **Baixa automática na data** — ao abrir o app e na manutenção da
   madrugada (~3h), parcela cuja data prevista chegou entra como
   recebida **naquela data** (o lucro conta no mês certo mesmo se o
   app abrir dias depois). Não é confirmação bancária: é a data
   prevista do contrato. Se a maquininha atrasar/estornar, o dono
   corrige editando o lançamento.
4. **Importação de extrato CSV** — Configurações → Maquininha →
   "Importar extrato da maquininha (CSV)". Reconhece separador
   (`;`, `,` ou tab), cabeçalhos por sinônimos (data, valor bruto,
   valor líquido, taxa, forma/modalidade, parcelas `3` ou `2/6`,
   NSU/código, status, data de recebimento, bandeira), valores pt-BR
   (`1.234,56`) ou en, datas `dd/MM/yyyy` ou ISO. Linha
   cancelada/estornada/recusada é ignorada. **Sem duplicar**: cada
   venda/parcela ganha hash estável (origem+data+valores+código+
   parcela) com índice único — importar o mesmo arquivo de novo não
   entra nada. O líquido usado é o **do extrato** (taxa real), não o
   cadastrado. Antes de importar, o app mostra prévia (quantas
   vendas, líquido total, colunas lidas) e pede confirmação.

### Como exportar o extrato (CSV) em cada uma

- **Mercado Pago Point**: conta Mercado Pago → Relatórios e
  Faturamento → relatório de Faturamento (detalha vendas da Point) ou
  Liberações; escolha o período e baixe em CSV. Pelo app: extrato →
  gerar extrato → período → formato CSV.
- **PagBank (Moderninha/Minizinha)**: site do PagBank → Extratos e
  Relatórios → Extrato Financeiro → filtre o período (até 120 dias
  por consulta) → Exportar Extrato → CSV → Exportar Transações.
- **Stone**: Portal Stone → Vendas → Baixar relatório → Lista de
  vendas (CSV/XLS); recebimentos em Recebimentos → Lista → Filtrar →
  Baixar relatório.
- **SumUp**: painel web → Vendas/Transações → baixar lista em CSV.
- **InfinitePay**: app → saldo → Filtros (crédito/débito) → ícone de
  download → período → CSV (chega por e-mail); ou relatório de vendas
  pelo navegador em CSV.

Menus mudam com o tempo; o requisito do Erpocket é só: arquivo CSV
com cabeçalho contendo data e valor (bruto ou líquido).

## Integração automática (desenho — NÃO está no ar)

Nada de scraping nem senha do cliente. Só API oficial com autorização
do dono da conta, tokens **só no servidor** (Edge Function + cofre),
nunca no app. Ordem recomendada pelo custo/benefício:

### 1. Mercado Pago (primeiro)
- API Point + webhooks oficiais: o sistema cria ordem, a Point cobra,
  webhook `orders` avisa o resultado; também dá pra ler pagamentos/
  relatórios de conciliação da conta.
- Precisa: aplicação no Mercado Pago Developers (conta do Erpocket),
  OAuth pra cada vendedor autorizar a própria conta, webhook HTTPS
  (Edge Function) validando assinatura, lojas/caixas configurados.
- Custo: API sem mensalidade; o vendedor paga as taxas normais da
  Point. Nosso custo é só a infra que já existe (Supabase).
- Entrega: venda na Point cai sozinha como recebível líquido, sem
  CSV e sem digitar.

### 2. PagBank
- APIs oficiais (Pedidos, Connect/OAuth, Notificação/webhook) e
  extrato EDI de conciliação (D+1) para vendas da maquininha;
  terminal físico via PlugPag/SmartPOS exige homologação e loja de
  apps deles — caminho mais pesado, por isso depois.
- Precisa: conta de desenvolvedor, Connect pra agir em nome de cada
  vendedor, homologação antes de produção, webhook com verificação
  de autenticidade.
- Custo: sem mensalidade da API; taxas por venda do vendedor.

### 3. Stone / SumUp / InfinitePay
- **Stone**: API de Conciliação (somente leitura) com chave que o
  titular cria no Portal Stone (Chaves de Autenticação) + StoneCode;
  arquivo diário fecha no dia seguinte. Boa pra importar sozinho D+1.
- **SumUp**: Sales/Transactions API oficial (leitura, sem webhook de
  vendas — consulta periódica) com chave secreta/OAuth do lojista.
- **InfinitePay**: API pública focada em cobrança/link; pra vendas da
  maquininha, hoje o caminho confiável é o CSV. Reavaliar quando
  houver API de leitura de vendas documentada.
- Em todas: chave/token do lojista guardado cifrado no servidor,
  revogável, escopo mínimo de leitura; polling/webhook idempotente
  reusando o mesmo hash de dedup da importação CSV.

### Pré-requisitos antes de prometer qualquer uma
1. Deploy das Edge Functions + segredos no servidor (nunca no app).
2. Conta de desenvolvedor aprovada e OAuth testado com conta real.
3. Tela "Conectar maquininha" com estado honesto (conectado/erro) e
   botão de desconectar.
4. Só então landing/manual passam a falar "cai sozinho". Até lá, a
   promessa é: registra na hora + importa extrato sem duplicar.

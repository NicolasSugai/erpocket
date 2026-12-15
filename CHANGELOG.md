# Changelog

## [0.4.0] - 2026-12-15

Clientes de verdade, fidelidade, avisos, contas com etapas e pedidos de
marketplace preparados — sem remover nada das versões anteriores:

- **Botão voltar do celular** navega pela pilha de telas do app (só sai
  na tela inicial); formulário de lançamento preenchido pede confirmação
  antes de descartar
- **Cadastro de cliente visível e completo**: botão "+ Cadastrar
  cliente", cadastro na hora dentro da venda/lançamento, endereço e
  observações, editar/excluir (histórico fica) e ficha do cliente com
  total comprado, em aberto, histórico e progresso da promoção
- **Promoção de fidelidade configurável** (Configurações): a cada N
  compras, desconto % ou brinde na próxima venda, com validade opcional.
  O app conta as compras, mostra "faltam X pro prêmio" e oferece aplicar
  na venda; resgates ficam no histórico
- **Avisos**: sino com contador e central interna (a receber vencendo/
  atrasado, estoque baixo, prêmio disponível, pedido novo, pagamento
  aguardando liberação) + notificação diária local às 9h, sem servidor,
  configurável por tipo; sem permissão, fica só a central
- **Contas a pagar/receber com etapas** (o fluxo profissional, em
  linguagem simples): pedido de compra/venda a prazo → anexar nota
  fiscal (foto/PDF) → conferir → liberar → pago/recebido, com linha do
  tempo e histórico de datas. Conta simples pode pular etapas; o
  lançamento rápido continua rápido. Cadastro de fornecedores incluído
- **Pedidos de marketplace (preparado, não conectado)**: seção em
  Configurações (Mercado Livre/Shopee, autorização OAuth na próxima
  fase — nunca senha no app), tela Pedidos com importação manual
  (formulário ou colar JSON/CSV) e tratativa completa: separar, enviar,
  concluir gerando a venda, baixando estoque e vinculando/criando o
  cliente. Ponto de integração da API isolado em `Marketplace.java`
- **Backup formato 2**: inclui fornecedores, etapas, resgates, pedidos
  de marketplace, promoção/avisos e anexos de nota em base64 (até 2 MB
  por arquivo; acima disso vai só o nome e o resumo avisa). Backups do
  formato 1 continuam importáveis
- Banco v3 com migração segura (só adiciona colunas/tabelas)

## [0.3.0] - 2026-12-15

Backup de verdade, configurações, responsivo e animações leves — sem
remover nada das versões anteriores:

- **Backup exportável/importável** (Configurações): um arquivo só,
  `erpocket-backup-AAAA-MM-DD.json` (formato aberto e versionado, com
  catálogo, clientes, lançamentos, vendas e ajustes). Exportar para a
  pasta que você escolher ou compartilhar direto (WhatsApp, Drive,
  e-mail); importar no aparelho novo com resumo, confirmação explícita
  e opção de exportar o backup atual antes. Importação transacional:
  se falhar, os dados atuais ficam intactos; arquivo inválido gera
  mensagem simples, sem tocar em nada
- **Configurações** numa engrenagem discreta no topo: nome do negócio,
  meta do mês, backup, apagar exemplos e sobre — a tela operacional
  continua limpa, com a navegação de 3 abas do design
- **Responsivo**: métricas lado a lado viram 1 coluna em telas
  estreitas (<360dp), valores com tamanho adaptável, nomes com
  reticências, chips roláveis, alvos de toque de 48dp+ e conteúdo
  centrado (máx. ~560dp) em telas largas
- **Animações leves**: entrada escalonada dos cards, contagem do
  "lucro livre", barra da meta animada e ripple de toque — tudo
  respeitando o "remover animações" do sistema

## [0.2.0] - 2026-12-15

Redesign completo "Warm Clarity" (Google Stitch) — creme quente, verde
profundo, laranja gentil, cards arredondados e navegação em 3 abas:

- **Relatórios** (nova home): card-herói "Seu lucro livre" com variação,
  meta do mês editável e barra de progresso; chips de período funcionais
  (Hoje / 7 dias / Este mês); grid Faturamento, Custos, A receber (abre
  Gestão de clientes) e Margem média; insight "Oportunidade de margem"
  calculado do item de menor margem; ranking "O que mais dá retorno"
- **Lançamento Rápido**: produto/serviço/despesa numa tela só, sugestão de
  preço por margem (35% / Ideal 45% / 60%), stepper de quantidade e
  pagamento Pix/Cartão (taxa 4,5% descontada)/Dinheiro — grava de verdade
- **Gestão de clientes**: resumo a receber/ativos, busca, filtros
  Todos/Em aberto/Em dia, lembrete gentil copiável pro WhatsApp, status de
  vencimento, WhatsApp e "Dar baixa"
- **Catálogo**: produtos e serviços (novo tipo, sem estoque), busca,
  filtros, alerta de estoque baixo (≤5), margem e lucro unitário, vender
  com cliente e opção de fiado (vence em 7 dias)
- Banco v2 com migração segura (colunas tipo/cliente/vencimento, sem
  apagar dados); Radar MEI, "Quanto cobrar?" e lista de lançamentos
  seguem acessíveis a partir de Relatórios

## [0.1.0] - 2026-12-14

Primeira versão do Erpocket (MVP local, offline):

- Tela inicial "Sobrou pra mim este mês" com vendas do dia e a receber/a pagar
- Produtos e estoque com alerta de estoque baixo
- Registro de venda com baixa de estoque e lançamento financeiro automático
- Cadastro de clientes
- Financeiro: entradas/saídas, categorias, pago/pendente
- Calculadora de precificação "Quanto cobrar?"
- Radar do limite MEI (R$ 81.000/ano)
- Dados de exemplo apagáveis

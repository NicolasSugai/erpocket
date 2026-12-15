# Erpocket 🐵

**O ERP de bolso do autônomo.**

Gestão simples para microempreendedores e autônomos brasileiros: vendas,
estoque, clientes, financeiro, precificação e radar do limite MEI — tudo
pelo celular, em linguagem de gente, sem contabilês.

## Por quê?

Os ERPs atuais (Bling, Olist/Tiny, Conta Azul, Omie) nasceram no computador,
falam a língua do contador e cobram cada vez mais conforme você cresce.
O autônomo de verdade mistura o dinheiro de casa com o da empresa, fatura
sem saber se lucra, precifica no chute e tem medo de estourar o limite do
MEI sem perceber. O Erpocket nasceu para responder, na tela inicial, a
única pergunta que importa:

> **"Quanto sobrou pra mim este mês?"**

## Diferencial

- **Linguagem simples:** "sobrou pra mim", "a receber", "a pagar",
  "guardado pro DAS" — zero contabilês.
- **Radar do limite MEI:** faturamento do ano vs. R$ 81.000, com alerta
  antes de estourar.
- **Lucro real por venda:** precificação já descontando taxa de
  cartão/marketplace e margem desejada.
- **Celular primeiro e offline:** funciona na feira, na rua e na entrega;
  sincroniza depois (nuvem nas próximas fases).
- **Preço justo:** essencial gratuito, sem limite de pedidos punindo
  quem cresce.

## Funcionalidades (v0.6)

- **Clientes no Catálogo:** aba Itens/Clientes com busca, cadastro e
  edição sem sair da tela; formulário com **CPF/CNPJ** (máscara e
  validação gentil), **número** (WhatsApp) e **e-mail**, ficha com
  ações rápidas. Só o nome é obrigatório no cadastro rápido
- Auditoria visual e funcional completa antes da entrega (correções de
  validação, avisos, contraste e alvos de toque)

### v0.5

- **Cadastro de cliente que funciona:** rápido (nome + WhatsApp com
  máscara, resto opcional), erro na tela sem perder o digitado e busca
  pelo nome ao vender/lançar/pedir, com cadastro na hora
- **Catálogo editável:** editar, arquivar (histórico preservado) e
  excluir item, com estoque ajustável
- **Pedido com vários itens:** do catálogo ou avulsos, total calculado,
  cliente vinculado, editar/excluir; concluir baixa o estoque de todos
- **Reset de fábrica** em Configurações → Backup, com confirmação forte
  e opção de exportar o backup antes

### v0.4

- **Clientes completos:** cadastro visível (e na hora da venda), ficha com
  histórico, total comprado e em aberto
- **Fidelidade configurável:** a cada N compras, desconto ou brinde na
  próxima venda — o app conta e avisa
- **Avisos:** sino com contador, central interna e notificação diária
  local (contas vencendo, estoque baixo, prêmios, pedidos novos)
- **A pagar / A receber com etapas:** pedido → anexar nota → conferir →
  liberar → pago/recebido, com fornecedores e linha do tempo
- **Pedidos de marketplace:** estrutura pronta e importação manual
  (formulário ou JSON/CSV) com tratativa completa; conexão automática
  com Mercado Livre/Shopee via OAuth na próxima fase (nunca senha no app)
- Botão voltar navega dentro do app; backup com anexos de nota (formato 3 na v0.5)

### v0.3

- **Backup:** exporte um arquivo `erpocket-backup-AAAA-MM-DD.json` para a
  pasta que quiser ou compartilhe (WhatsApp, Drive, e-mail) e importe no
  celular novo — catálogo, clientes, lançamentos, vendas e ajustes vão
  juntos. Fica em Configurações (engrenagem no topo), longe da operação
- **Configurações:** nome do negócio, meta do mês, backup, exemplos, sobre
- Layout responsivo (telas pequenas e grandes) e animações leves que
  respeitam o "remover animações" do sistema

### v0.2 — design "Warm Clarity"

- **Relatórios:** "Seu lucro livre" com meta do mês, períodos Hoje/7 dias/Este mês,
  faturamento, custos, a receber, margem média, insight de margem e ranking de retorno
- **Lançamento Rápido:** produto, serviço ou despesa numa tela só, com sugestão
  de preço por margem (35% / Ideal 45% / 60%) e formas de pagamento
- **Gestão de clientes:** contas em aberto por cliente, dar baixa, lembrete
  gentil pronto pra copiar e colar no WhatsApp
- **Catálogo:** produtos e serviços com margem, lucro unitário, alerta de
  estoque baixo e venda em poucos toques (inclui fiado)
- Dinheiro: entradas e saídas com categoria e status pago/pendente
- Calculadora "Quanto cobrar?" (custo + taxa + lucro → preço sugerido)
- Radar MEI com barra de progresso e alertas
- Dados de exemplo na primeira abertura (apagáveis)

### v0.1

- Tela inicial com "Sobrou pra mim este mês", vendas de hoje,
  a receber/a pagar e atalhos grandes
- Produtos e estoque, com alerta de estoque baixo
- Vender em poucos toques (baixa estoque e lança no financeiro)
- Clientes (nome, WhatsApp, CPF/CNPJ opcional)
- Dinheiro: entradas e saídas com categoria e status pago/pendente
- Calculadora "Quanto cobrar?" (custo + taxa + lucro → preço sugerido)
- Radar MEI com barra de progresso e alertas
- Dados de exemplo na primeira abertura (apagáveis)

## Roadmap

- **Fase 1 (atual):** MVP local — produtos, clientes, pedidos manuais,
  precificação e financeiro, 100% offline no aparelho.
- **Fase 2:** nuvem (Supabase) + marketplaces — Mercado Livre primeiro
  (OAuth, tokens no servidor), Shopee depois — sincronizando pedidos,
  estoque e preços. A v0.4 já preparou o modelo de pedido, a tela de
  tratativa e a importação manual; falta só a sincronização automática.
- **Fase 3:** nota fiscal via provedor, pagamentos Pix/cartão, calendário
  fiscal (DAS/DASN) e reserva automática de imposto.

Detalhes em [docs/PLANO.md](docs/PLANO.md).

## Como compilar

Pré-requisitos: JDK 17 e Android SDK (platform 34, build-tools 34.0.0).
O app não tem dependências externas — compila direto com as ferramentas
do SDK:

```bash
export JAVA_HOME=/caminho/do/jdk17
export ANDROID_HOME=/caminho/do/android-sdk
./build.sh
```

Isso gera `erpocket-v0.3.apk` (assinatura debug) na raiz do projeto.
Para instalar: envie o APK ao celular, abra o arquivo e permita
"instalar apps desconhecidos" quando o Android perguntar.

## Stack

Android nativo (Java, Views, SQLite) — leve, rápido e sem
dependências. Nuvem planejada com Supabase (Postgres + Auth + Edge
Functions) e app multiplataforma nas fases seguintes.

## Contribuindo

Veja [CONTRIBUTING.md](CONTRIBUTING.md). Issues e ideias são bem-vindas —
especialmente de quem vende de verdade.

## Licença

[MIT](LICENSE) © 2026 Nicolas Sugai

# Changelog

## [0.11] - 2026-12-15

No app (código publicado; release/APK sai após teste no aparelho):

- **Maquininha de cartão**: débito, crédito à vista e parcelado com
  taxas/prazos configuráveis pelo dono (Configurações → Maquininha).
  Cada venda vira conta a receber por parcela pelo líquido, com baixa
  automática na data prevista de recebimento
- **Importação de extrato CSV** da maquininha (Mercado Pago, PagBank,
  Stone, SumUp, InfinitePay e genéricos): reconhece colunas, ignora
  canceladas e nunca duplica venda já importada
- **Backup protegido por senha**: exportar/compartilhar pede senha
  (com confirmação) e cifra o arquivo (AES-256-GCM, PBKDF2-HMAC-SHA256
  com 600 mil iterações, sal e IV aleatórios) — se mandar sem querer
  pra alguém, ninguém abre. Importar detecta o arquivo protegido e
  pede a senha (erro claro se errada); backup antigo sem senha ainda
  importa, com aviso. Cópia automática do aparelho cifrada com a
  chave do aparelho (AndroidKeyStore); backup na nuvem cifrado com a
  senha de backup definida uma vez em Configurações (sem senha, não
  sobe aberto). Exportação da versão web também com senha, mesmo
  formato. Esqueceu a senha, o backup não abre — sem recuperação
- Backup formato 7 (maquininha); migração do servidor em
  `supabase/supabase-maquininha-v11.sql`. Desenho da integração
  automática (API/webhook) em `docs/MAQUININHAS.md` — ainda não no ar

## [0.10.1] - 2026-12-15

- **Correção do aviso de atualização persistente**: a versão
  instalada agora vem do pacote (versionName do manifesto), não de
  constante manual — na v0.10 a constante ficou "0.9" e o aviso de
  atualização nunca sumia. A tela "Sobre" e a verificação de
  atualização usam a mesma fonte

## [0.10.0] - 2026-12-15

No app (código publicado; release/APK sai após teste no aparelho):

- **Contratos recorrentes**: mensal ou semanal, com dia de
  vencimento, data de início/fim, pausa sem gerar cobrança do
  período pausado e reajuste anual opcional. Cada vencimento vira
  uma conta a receber ligada ao contrato e à competência, com
  aviso de vencimento/renovação e modelo de contrato simples.
  Sincroniza e entra no backup (formato 6; backup antigo importa
  normal)
- **Tipo de negócio**: porte (autônomo, MEI, ME, EPP) e atividades
  (revendedor, serviços, loja física, online) ajustam só os
  destaques do app — nada fica bloqueado, muda quando quiser
- **Editar lançamento**: corrigir valor, data e **data de baixa**
  sem apagar e refazer; o caixa do mês passa a contar pela data
  em que o dinheiro de fato entrou/saiu

Pronto no servidor, **ainda não no ar** (aguardando deploy/cadastro
— não é recurso disponível hoje):

- **API** (`docs/API.md`, `supabase/supabase-api-v10.sql`,
  `supabase/functions/api` + `webhook-dispatcher`): código e
  documentação prontos, falta rodar o SQL, publicar as funções e
  testar antes de prometer a qualquer usuário
- **Marketplaces** Mercado Livre + Shopee (`docs/MARKETPLACES.md`,
  `supabase/supabase-marketplaces-v10.sql`, funções
  `marketplace-*`): base pronta e desligada; falta cadastro de
  desenvolvedor nas plataformas, secrets e teste com conta real.
  Importação manual continua sendo o caminho oficial
- **Aprovação de acesso** (`docs/APROVACAO-AUTOMATICA.md`,
  `supabase/supabase-aprovacao-v10.sql`, `docs/admin.html`, função
  `aprovar-acesso`): painel e função prontos; a decisão de quem
  entra e o envio da mensagem continuam manuais, de propósito
- Migrações do servidor em `supabase/` (contratos, perfil, API,
  marketplaces, aprovação) — rodar na ordem indicada em cada
  arquivo; até lá o app segue funcionando sem essas partes

## [0.9.0] - 2026-12-15

Nuvem de verdade, sem perder o offline:

- **Sincronização offline-first** (Configurações → Nuvem e backup):
  catálogo, clientes, fornecedores, lançamentos, pedidos, etapas,
  fidelidade e ajustes sobem pra conta do usuário e baixam em outro
  aparelho com o mesmo login. Cada registro tem uuid + relógio de
  edição; exclusão propaga; conflito entre aparelhos resolve pela
  edição mais recente, sem registro sumir. Ligar/desligar, "só no
  Wi-Fi", sincronizar agora e estado visível. Somente-leitura baixa
  e consulta, sem enviar escrita. Servidor fora do ar não trava nada:
  o app segue offline e tenta depois
- **Backup automático sem rotina manual**: cópia diária no aparelho
  (últimas 7) + cópia diária na nuvem, restaurar dos dois lugares
  com confirmação. Janela de manutenção ~3h (alarme do próprio
  aparelho): backup, sync e verificação de atualização fora do
  horário comercial
- **Atualização pelo app**: verifica versão nova (config remota no
  Supabase, com release do GitHub de reserva), avisa na tela inicial
  e baixa/abre o instalador com 1 toque — o Android ainda pede a
  confirmação do usuário fora da loja, sem caçar link. Config
  remota também carrega mensagem de manutenção e feature flags
- Anexos/comprovantes sobem e descem da pasta privada da conta
- Migração local v7 sem perda (uuid nos registros existentes);
  migração do servidor em `supabase/supabase-sync-v09.sql`
  (pagamentos, chave Pix do fornecedor e config_app) — até rodar,
  o app pula essas partes sem quebrar o resto

## [0.8.1] - 2026-12-15

Correções da auditoria de dignidade (textos honestos + código):

- **Pro descrito como ele é hoje**: assinável via Pix, mantém o
  acesso completo ao app atual pelo período contratado; nuvem/sync,
  backup automático, marketplace automático, baixa automática Pix,
  boleto registrado e nota fiscal ainda **não** fazem parte dele —
  roteiro, sem data, só cobrados como recurso quando existirem.
  50% no 1º ano de quem veio do antecipado = **R$ 74,50** no anual
- Precisões: grátis qualificado (12 meses, selecionados), offline
  até 30 dias sem revalidar, sem aviso automático de vencimento
  (contagem nas Configurações), exportar com conta logada / importar
  com plano ativo, backup JSON sem senha (guardar seguro), Android
  7+ com entrega fora da Play Store nesta fase, "sem taxa do
  Erpocket" (o banco pode cobrar) e lucro livre = entrou − saiu pelo
  que você lança
- **Somente-leitura sem furos**: pular etapas, dar baixa no
  histórico, cancelar cobrança, gerar cobrança em PDF, confirmação
  ao voltar do banco e anexo/comprovante agora respeitam a trava
- **Confirmação antes de dar baixa** nos toques principais
- Chave Pix longa demais não crasha mais: validação no cadastro e
  no uso, com mensagem em pt-BR; cobrança guardada só é reusada se
  a chave atual for a mesma, e confirmar cobrança por cliente baixa
  no máximo o valor da cobrança (fiado novo não entra junto)
- Troca de senha só conclui com confirmação do servidor (RPC
  `marcar_senha_trocada`); senha nova igual à temporária é recusada.
  Backend: privilégio por coluna em `perfis` — usuário não muda
  `status`/`deve_trocar_senha` (ver `supabase/`)
- `allowBackup=false`: o Auto Backup do Android não copia dados nem
  a chave Pix pra nuvem do Google; trocar de aparelho é pelo backup
  JSON exportável
- Pendências conhecidas (próxima rodada): editar/excluir
  lançamento, data de baixa dentro do mês e anexos no backup

## [0.8.0] - 2026-12-15

Conta e planos de verdade (Supabase), acesso só para aprovados:

- **Login no app** (e-mail + senha): não há cadastro aberto — quem é
  aprovado no acesso antecipado recebe uma **senha temporária** e
  **troca pela definitiva no primeiro acesso**. Sessão persistente
  com tokens cifrados no aparelho; sair/bloquear nas Configurações
- **Minha conta** em Configurações: plano (Acesso Antecipado de
  **12 meses**, Cortesia ou Pro), **contagem de dias restantes** e
  vencimento, com botão de atualizar e contato para renovar/assinar
- **Venceu, não perde nada**: o app entra em **somente leitura** —
  consulta tudo e exporta o backup; só criar/editar/lançar/vender/
  pagar travam, com mensagem clara e contato para renovar
- Internet **só para conta/plano**: dados do negócio seguem locais
  nesta fase (sync é fase seguinte) e o app trabalha offline entre
  validações (graça de 30 dias, nunca além do vencimento)
- Erros humanos em pt-BR (senha errada, sem internet, sessão
  expirada); esqueci a senha por contato nesta fase — recuperação
  automática por e-mail depende de SMTP e vem depois
- Backend: schema + planos em `supabase/` (SQL idempotente, RLS:
  leitura/exportação sempre, escrita só com plano ativo)

## [0.7.0] - 2026-12-15

Pagamento de verdade, do jeito mais simples que dá controle real —
sem gateway, sem conta, sem custo, offline. O dinheiro anda direto
entre os bancos; o Erpocket gera, direciona e controla:

- **Receber com Pix**: cadastre sua chave Pix em Configurações
  (CPF/CNPJ, e-mail, telefone ou aleatória) e o app gera a cobrança
  **Pix copia e cola (BR Code)** com valor + **QR Code desenhado no
  aparelho**, nas vendas ("Pix — gerar cobrança"), contas a receber,
  pedidos e no card do cliente. Copiar, compartilhar (WhatsApp) ou
  mostrar o QR; quando o dinheiro cair, você confirma (com
  comprovante opcional) e a baixa entra no caixa/lucro sozinha.
  Lembrete gentil já vai com o código Pix na mensagem
- **Pagar direcionado ao banco**: numa conta a pagar já liberada,
  cole o Pix copia e cola do fornecedor, use a **chave Pix salva do
  fornecedor** ou cole a **linha digitável do boleto** — o app confere
  código/dígitos e valor, copia, abre o app do seu banco e, na volta,
  pergunta "Pagou?" para dar baixa com comprovante
- **Recibo/cobrança em PDF** compartilhável, com dados da venda e QR
  Pix. Boleto bancário registrado exige banco/gateway e chega na fase
  Pro — o app não finge gerar boleto
- **Controle**: toda cobrança/pagamento fica registrado e ligado à
  venda/conta (gerado → aguardando → confirmado, com comprovante),
  aparece no detalhe da conta e nos Avisos; só entra nos relatórios
  quando confirmado. Banco v6, backup formato 5 (a chave Pix vai no
  backup — o app avisa); formatos 1–4 continuam importáveis
- Gerador QR e BR Code em Java puro, sem dependências, validados
  localmente (CRC, campos EMV e decodificação do QR nas versões 1–40)

## [0.6.0] - 2026-12-15

Clientes no Catálogo + auditoria completa antes da entrega:

- **Aba Clientes dentro do Catálogo** (segmented Itens/Clientes): lista
  com busca por nome, CPF/CNPJ, número ou e-mail, botão
  "+ Cadastrar cliente" e edição tocando no cliente (mesma ficha e mesmo
  formulário da Gestão de clientes, que continua cuidando das contas)
- **CPF, número e e-mail no cadastro**: campos visíveis no formulário
  principal, máscara de CPF que vira CNPJ, validação de dígitos
  verificadores e de formato de e-mail com aviso gentil (salvar de novo
  confirma, sem travar cadastro rápido — só o nome é obrigatório).
  Ficha mostra CPF/CNPJ, número e e-mail com ações rápidas de WhatsApp
  e e-mail. Banco v5 (coluna `email`), backup formato 4; formatos
  1–3 continuam importáveis
- **Auditoria visual e funcional** de todas as telas/fluxos, com
  correções: formulários de gasto/conta/fornecedor/colar pedidos/meta
  não fecham mais perdendo o digitado em caso de erro; venda acima do
  estoque e quantidade inválida avisam antes; item sem preço não salva;
  avisos de contas a pagar vencendo (antes só a receber); prêmio de
  promoção vencida não gera aviso; valores em formato 1.234,56 lidos
  certo em todos os campos; data inválida (31/02) recusada; desconto de
  fidelidade validado; apagar exemplos não deixa vínculo quebrado;
  importar backup limpa anexos antigos; Meu dinheiro mostra os 50
  lançamentos recentes; contraste de textos pequenos e alvos de toque
  de 48dp em seletores/caixas de seleção

## [0.5.0] - 2026-12-15

Correções do teste no aparelho + cadastros de verdade:

- **Cadastro de cliente corrigido**: só o nome é obrigatório (WhatsApp e
  resto opcionais, com máscara), erro aparece dentro do formulário sem
  fechar e perder o digitado, aviso de nome duplicado, e o cliente novo
  sempre aparece na lista (busca/filtro não escondem mais). Busca de
  cliente pelo nome ao vender, lançar, criar pedido e conta a prazo,
  com cadastro na hora sem perder o que já foi preenchido
- **Editar, arquivar e excluir item** do catálogo (produto e serviço):
  toque no card edita nome, custo, preço, estoque e tipo; com histórico
  de vendas, arquivar é o caminho recomendado (some do catálogo, histórico
  fica, dá pra reativar); excluir mantém os lançamentos de dinheiro
- **Pedido com vários itens**: itens do catálogo ou avulsos, quantidade e
  preço por item, cliente vinculado ou criado na hora, taxa, total
  calculado na hora, situação editável; editar e excluir pedido também.
  Concluir baixa o estoque de todos os itens e gera uma venda só
  (fidelidade conta 1 compra)
- **Reset de fábrica** em Configurações → Backup: "Apagar todos os dados
  e recomeçar", com resumo do que apaga, opção de exportar backup antes,
  confirmação digitando APAGAR e escolha de recomeçar vazio ou com
  dados de exemplo. Apaga banco, anexos e ajustes
- Máscaras de WhatsApp e moeda nos formulários; teclado certo por campo
- Backup formato 3 (item arquivado, itens do pedido, grupo de compra);
  formatos 1 e 2 continuam importáveis. Banco v4, migração segura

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

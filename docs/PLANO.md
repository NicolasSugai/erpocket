# ERP do Autônomo — plano técnico (v0, 14/12/2026)

ERP facilitado para autônomos e microempresas: pedidos, estoque, precificação,
clientes/documentação, financeiro, notas fiscais e integração com marketplaces
(Mercado Livre, Shopee), tudo pelo celular.

## Princípio central

Não tentar nascer completo. Três fases, cada uma utilizável sozinha:

- **Fase 1 — MVP (sem marketplace):** cadastro de produtos/estoque, clientes,
  pedidos manuais, precificação (custo + taxas + margem), financeiro simples
  (contas a pagar/receber, fluxo de caixa). Já resolve a vida de quem vende
  por WhatsApp/Instagram.
- **Fase 2 — Marketplaces:** Mercado Livre primeiro (API pública, OAuth,
  gratuito), Shopee depois (Open Platform exige aprovação da Shopee e
  credenciais de parceiro — processo mais lento). Sincroniza pedidos, estoque
  e preços; o app vira a central, os marketplaces são canais.
- **Fase 3 — Fiscal e pagamentos:** NF-e/NFS-e via provedor (Focus NFe,
  PlugNotas etc. — cobram por nota, ~R$0,10–0,50), Pix/cartão via Mercado
  Pago ou Asaas. Exige certificado digital A1 do usuário (custo dele,
  ~R$150–250/ano) e CNPJ/MEI — não dá para "inventar" nota fiscal própria.

## Stack (custo zero ou quase)

- **App:** React Native + Expo — um código só para Android e iOS.
  APK/AAB gerado pelo EAS Build (plano gratuito tem builds limitados/mês;
  para desenvolver, build local também serve). Android primeiro.
- **Banco + backend:** Supabase (plano gratuito: Postgres, Auth, Storage,
  Edge Functions). Você já conhece do logistica-valecargas. Postgres de
  verdade = dados relacionais do ERP sem gambiarra.
- **Sincronização marketplace:** Edge Functions (Deno) com cron — buscam
  pedidos novos, atualizam estoque/preço, renovam tokens OAuth.
- **Hospedagem:** nada além do Supabase no começo. Custo inicial: R$0.
  Custos reais só aparecem ao publicar: Google Play US$25 (uma vez),
  Apple US$99/ano (adiar iOS na loja; desenvolver já multiplataforma).
  Supabase pago (~US$25/mês) só quando houver usuários de verdade.

## Banco de dados (núcleo)

- `empresas` (multi-tenant: cada autônomo é um tenant), `usuarios`
- `produtos`, `estoque_movimentos` (entrada/saída com histórico, nunca só saldo)
- `clientes`, `documentos` (arquivos no Storage, acesso por tenant)
- `pedidos`, `pedido_itens` (origem: manual / mercado_livre / shopee)
- `canais` (contas conectadas dos marketplaces, tokens cifrados)
- `financeiro_lancamentos` (receber/pagar, categoria, vencimento, status)
- `notas_fiscais` (número, chave, XML/PDF, status no provedor)
- `precificacao` (custo, frete, taxa por canal, margem alvo → preço sugerido)

## Segurança (desde o dia 1)

- **RLS (Row Level Security)** no Postgres: cada tenant só enxerga os
  próprios dados, garantido no banco, não só no app.
- **Tokens de marketplace nunca no celular:** ficam cifrados no servidor
  (Edge Functions); o app só chama funções autenticadas.
- Login com e-mail/senha + opção de login Google; 2FA quando houver
  dados financeiros reais.
- **LGPD:** dados de clientes (CPF, endereço) são dados pessoais — coletar
  o mínimo, permitir exportar/apagar, política de privacidade simples.
- Backup: exportação automática semanal do banco (plano gratuito não tem
  backup automático robusto — a gente agenda o nosso).
- Segredos fora do código; chaves de API só em variáveis de ambiente.

## Riscos honestos

- Shopee: aprovação de parceiro pode demorar/recusar — por isso é fase 2b.
- Nota fiscal: depende de provedor pago por nota + certificado do usuário.
- Marketplaces mudam API e taxas; a precificação precisa de tabela de
  taxas atualizável por canal.
- Concorrência existe (Bling, Tiny, Olist) — o diferencial aqui é
  simplicidade radical para autônomo, preço baixo e celular primeiro.

## Próximo passo sugerido

Protótipo da Fase 1: app Android (APK) com produtos/estoque, clientes,
pedidos manuais e precificação, salvando no Supabase. Sem marketplace,
sem nota — só provar que o fluxo diário funciona na mão de um autônomo.

## Pesquisa de concorrentes (14/12/2026, preços públicos nov/2026)

- **Bling:** R$50–60/mês entrada, mas limita a 200 pedidos/mês de
  marketplace/API; conciliação/DRE só em planos maiores (R$120+).
- **Olist ERP (ex-Tiny):** R$66/mês, usuários ilimitados, forte em
  marketplace; conciliação/DRE a partir de R$177.
- **Conta Azul:** MEI a partir de R$179,90/mês (anual, 1 usuário) — caro
  para autônomo; foco financeiro/contador.
- **Omie:** a partir de ~R$309/mês por faixa de faturamento — PME, não autônomo.
- Todos: nasceram desktop/web, linguagem contábil, preço sobe rápido com uso.

## Dores do MEI/autônomo (Sebrae/FGV e estudos 2024–2026)

- Mistura dinheiro pessoal e da empresa; fatura mas não sabe se lucra.
- Precificação no chute (não cobre imposto, taxa de cartão/marketplace).
- DAS, nota fiscal e sistemas do governo = principais dificuldades
  burocráticas; ~36% nunca emitiram NF; >60% não têm contador.
- Medo de estourar o limite do MEI (R$81 mil/ano em 2026) sem perceber.
- Sobrecarga: ele é vendedor, estoque, financeiro e marketing ao mesmo tempo.

## Diferencial proposto: "ERP que fala a língua do autônomo"

1. **Celular primeiro, linguagem simples:** a tela inicial responde
   "quanto sobrou pra mim este mês?", não um DRE contábil.
2. **Separação PF/PJ guiada:** pró-labore sugerido + reserva automática
   para DAS/imposto a cada venda.
3. **Radar do limite MEI:** quanto já faturou no ano, projeção e alerta
   antes de estourar.
4. **Lucro real por pedido/canal:** preço já descontando taxa do ML/Shopee,
   frete e imposto — precificação que mostra o lucro, não só o preço.
5. **Calendário fiscal amigo:** DAS, DASN e prazos com lembrete e valor.
6. **Entrada sem digitação:** foto de nota/comprovante Pix e comando de
   voz viram lançamento categorizado (IA).
7. **Preço justo:** gratuito no essencial, plano único barato, sem limite
   de pedidos que pune quem cresce.
8. **Funciona offline** (feira, rua, entrega) e sincroniza depois.

## Decisões em aberto

1. Público inicial: vendedor de marketplace, prestador de serviço ou
   loja física? (Recomendação: vendedor de marketplace/WhatsApp.)
2. Modelo de receita: freemium + plano único ~R$19,90/mês?
3. Nome e identidade do produto.
4. Offline desde o MVP ou só depois?
5. Integração WhatsApp (cobrança/recibo) entra em qual fase?
6. Parceria com contadores como canal de distribuição?

## Nome: PocketERP — verificação 14/12/2026

- Já existe "Pocket Erp" na Google Play (desenvolvedor turco, estoque/
  financeiro offline) e "Apex Pocket (PocketERP)" no Peru. Nome genérico
  e descritivo: difícil de registrar como marca forte e de achar no Google.
- Domínios pocketerp.com.br/.com/.app: verificação inconclusiva/provável
  ocupação; usepocketerp.com.br aparenta estar livre (RDAP 404).
- INPI: não verificado ainda — checar antes de investir na marca.
- Alternativas no mesmo espírito: ERP de Bolso, BolsoERP, Pocket Gestão,
  Pocket MEI, Meu Bolso ERP. Decisão do Nicolas pendente.

## User-friendly como regra de produto

- Qualquer tarefa diária em no máximo 3 toques (vender, lançar gasto,
  ver quanto sobrou).
- Zero contabilês: "sobrou pra mim", "a receber", "a pagar", "guardado
  pro DAS" — DRE só escondido em relatórios, traduzido.
- Onboarding guiado de 2 minutos: tipo de negócio → primeiro produto →
  primeira venda. Sem cadastro longo antes de ver valor.
- Botões grandes, fonte legível, funciona em celular simples e offline.
- O app ensina enquanto usa: dica curta contextual (ex.: ao precificar,
  mostra "com essa margem você lucra R$X por venda").

## Nome escolhido: Erpocket (14/12/2026)

- Busca: nenhum ERP brasileiro com esse nome; só um app iOS obscuro
  "ERPocket" (leitura de medidores, Suécia, 2023) — sem conflito relevante.
- erpocket.com.br e erpocket.app.br aparentam livres (RDAP 404 em
  14/12/2026). Registrar cedo (~R$40/ano no Registro.br) antes de divulgar.
- INPI: checar classe 9/42 antes de investir pesado na marca.
- Leitura: "ERP + pocket" (bolso) — curto, pronunciável, combina com o
  diferencial celular-primeiro.

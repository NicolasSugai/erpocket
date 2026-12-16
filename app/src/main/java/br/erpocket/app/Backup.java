package br.erpocket.app;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Backup do Erpocket: um único arquivo JSON versionado. Desde a
 * v0.11, o arquivo que sai do aparelho (exportar/compartilhar e
 * backup na nuvem) vai cifrado com senha (ver CriptoBackup) e a
 * cópia automática local vai cifrada com a chave do aparelho.
 * Backup antigo sem senha continua importável, com aviso.
 *
 * Formato 7 (v0.11): tudo do formato 6 + maquininha (bruto/taxa/
 * parcela/origem nos lançamentos e taxas/prazos nas configurações).
 * Formato 6 (v0.10): tudo do formato 5 + contratos recorrentes e o
 * vínculo contrato/competência nos lançamentos gerados por eles.
 * Formato 5 (v0.7): tudo do formato 4 + pagamentos Pix/boleto, chave Pix
 * do fornecedor e a chave Pix do dono nas configurações (ATENÇÃO: a chave
 * Pix vai dentro do arquivo de backup — guarde o backup com cuidado).
 * Formato 4 (v0.6): tudo do formato 3 + e-mail do cliente.
 * Formato 3 (v0.5): tudo do formato 2 + item arquivado, itens do pedido
 * (vários itens por pedido) e grupo de compra da fidelidade.
 * Formato 2 (v0.4): tudo do formato 1 + fornecedores, etapas do fluxo de
 * pagamento, resgates de fidelidade, pedidos de marketplace, endereço/
 * observações do cliente e anexos de nota fiscal em base64 (até 2 MB
 * por arquivo; acima disso vai só o nome, e o resumo avisa).
 * A leitura aceita os formatos 1 a 7 (backup antigo, sem contratos,
 * importa normal — a lista de contratos vem vazia).
 *
 * Formato 1 (v0.3):
 * {
 *   "app": "erpocket", "formato": 1, "versao_app": "0.3", "schema": 2,
 *   "exportado_em": "2026-12-15T09:30:00",
 *   "config": {"nome_negocio": "...", "meta_mes": 3000, "exemplos_apagados": false},
 *   "produtos": [...], "clientes": [...], "lancamentos": [...], "pedidos": [...]
 * }
 *
 * Quem lê valida tudo antes de importar; arquivo inválido vira mensagem
 * simples em pt-BR, sem tocar nos dados atuais.
 */
public class Backup {

    public static final int FORMATO = 7;
    public static final String VERSAO_APP = "0.11";

    public static class Dados {
        public String exportadoEm = "";
        public String nomeNegocio = "";
        public double metaMes = 0;
        public boolean exemplosApagados = false;
        public final List<Db.Produto> produtos = new ArrayList<>();
        public final List<Db.Cliente> clientes = new ArrayList<>();
        public final List<Db.Lancamento> lancamentos = new ArrayList<>();
        public final List<Db.Pedido> pedidos = new ArrayList<>();
        public final List<Db.Fornecedor> fornecedores = new ArrayList<>();
        public final List<Db.EtapaHistorico> historico = new ArrayList<>();
        public final List<Db.Resgate> resgates = new ArrayList<>();
        public final List<Db.PedidoMarket> pedidosMarket = new ArrayList<>();
        public final List<Db.Pagamento> pagamentos = new ArrayList<>();
        public final List<Db.Contrato> contratos = new ArrayList<>();
        /** nome do arquivo -> conteúdo base64 (anexos de nota fiscal). */
        public final java.util.Map<String, String> anexos = new java.util.HashMap<>();
        public int anexosSemConteudo = 0;
        public final java.util.Map<String, Object> configExtra = new java.util.HashMap<>();

        public String resumo() {
            StringBuilder s = new StringBuilder();
            if (!exportadoEm.isEmpty())
                s.append("Backup de ").append(dataBonita(exportadoEm)).append("\n");
            if (!nomeNegocio.isEmpty() && !"Seu negócio".equals(nomeNegocio))
                s.append("Negócio: ").append(nomeNegocio).append("\n");
            s.append("• ").append(produtos.size()).append(" itens do catálogo\n");
            s.append("• ").append(clientes.size()).append(" clientes\n");
            s.append("• ").append(lancamentos.size()).append(" lançamentos\n");
            s.append("• ").append(pedidos.size()).append(" vendas registradas");
            if (!fornecedores.isEmpty())
                s.append("\n• ").append(fornecedores.size()).append(" fornecedores");
            if (!pedidosMarket.isEmpty())
                s.append("\n• ").append(pedidosMarket.size()).append(" pedidos de marketplace");
            if (!pagamentos.isEmpty())
                s.append("\n• ").append(pagamentos.size()).append(" cobrança(s)/pagamento(s) Pix/boleto");
            if (!contratos.isEmpty())
                s.append("\n• ").append(contratos.size()).append(" contrato(s) recorrente(s)");
            if (!anexos.isEmpty())
                s.append("\n• ").append(anexos.size()).append(" nota(s) fiscal(is) anexada(s)");
            if (anexosSemConteudo > 0)
                s.append("\n• ").append(anexosSemConteudo)
                 .append(" anexo(s) grande(s) demais: só o nome veio no backup");
            return s.toString();
        }
    }

    public static String nomeArquivo() {
        return "erpocket-backup-" + Db.hoje() + ".json";
    }

    /** Backup exportado/compartilhado: sempre protegido por senha. */
    public static String nomeArquivoProtegido() {
        return "erpocket-backup-" + Db.hoje() + "-protegido.json";
    }

    public static String exportar(Db db, SharedPreferences prefs) throws Exception {
        return exportar(db, prefs, null);
    }
    public static String exportar(Db db, SharedPreferences prefs, java.io.File pastaAnexos) throws Exception {
        JSONObject raiz = new JSONObject();
        raiz.put("app", "erpocket");
        raiz.put("formato", FORMATO);
        raiz.put("versao_app", VERSAO_APP);
        raiz.put("schema", 9);
        raiz.put("exportado_em",
                new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(new Date()));

        JSONObject config = new JSONObject();
        config.put("nome_negocio", prefs.getString("nome_negocio", "Seu negócio"));
        config.put("meta_mes", (double) prefs.getFloat("meta_mes", 3000f));
        config.put("exemplos_apagados", prefs.getBoolean("exemplos_apagados", false));
        config.put("promo_ativa", prefs.getBoolean("promo_ativa", false));
        config.put("promo_n", prefs.getInt("promo_n", 10));
        config.put("promo_tipo", prefs.getString("promo_tipo", "desconto"));
        config.put("promo_valor", (double) prefs.getFloat("promo_valor", 10f));
        config.put("promo_brinde", prefs.getString("promo_brinde", ""));
        config.put("promo_validade", prefs.getString("promo_validade", ""));
        config.put("avisos_sistema", prefs.getBoolean("avisos_sistema", true));
        // chave Pix do dono vai no backup (avisado na tela de backup)
        config.put("pix_chave", prefs.getString("pix_chave", ""));
        config.put("pix_nome", prefs.getString("pix_nome", ""));
        config.put("pix_cidade", prefs.getString("pix_cidade", ""));
        for (String k : new String[]{"aviso_vencendo", "aviso_estoque", "aviso_premio",
                "aviso_pedidos", "aviso_liberacao", "aviso_contratos"})
            config.put(k, prefs.getBoolean(k, true));
        // perfil do negócio (v0.10): porte + atividades + MEI
        config.put("porte_negocio", prefs.getString("porte_negocio", ""));
        config.put("atividades_negocio", prefs.getString("atividades_negocio", ""));
        config.put("limite_mei", (double) prefs.getFloat("limite_mei", 81000f));
        config.put("das_mensal", (double) prefs.getFloat("das_mensal", 0f));
        // maquininha (v0.11): taxas/prazos do contrato do dono
        config.put("maq_nome", prefs.getString("maq_nome", ""));
        for (String k : new String[]{"maq_taxa_debito", "maq_taxa_credito",
                "maq_taxa_parcelado", "maq_taxa_por_parcela"})
            config.put(k, (double) prefs.getFloat(k, 0f));
        for (String k : new String[]{"maq_prazo_debito", "maq_prazo_credito",
                "maq_prazo_primeira_parcela", "maq_intervalo_parcelas"})
            config.put(k, prefs.getInt(k, 0));
        raiz.put("config", config);

        JSONArray produtos = new JSONArray();
        for (Db.Produto p : db.produtos()) {
            JSONObject o = new JSONObject();
            o.put("id", p.id); o.put("nome", nulo(p.nome));
            o.put("custo", p.custo); o.put("preco", p.preco);
            o.put("estoque", p.estoque); o.put("tipo", nulo(p.tipo));
            o.put("arquivado", p.arquivado);
            o.put("estoque_minimo", p.estoqueMinimo);
            o.put("exemplo", p.exemplo);
            produtos.put(o);
        }
        raiz.put("produtos", produtos);

        JSONArray clientes = new JSONArray();
        for (Db.Cliente c : db.clientes()) {
            JSONObject o = new JSONObject();
            o.put("id", c.id); o.put("nome", nulo(c.nome));
            o.put("telefone", nulo(c.telefone)); o.put("documento", nulo(c.documento));
            o.put("email", nulo(c.email));
            o.put("endereco", nulo(c.endereco)); o.put("observacoes", nulo(c.observacoes));
            o.put("exemplo", c.exemplo);
            clientes.put(o);
        }
        raiz.put("clientes", clientes);

        JSONArray lancamentos = new JSONArray();
        for (Db.Lancamento l : db.lancamentos()) {
            JSONObject o = new JSONObject();
            o.put("id", l.id); o.put("tipo", nulo(l.tipo));
            o.put("categoria", nulo(l.categoria)); o.put("descricao", nulo(l.descricao));
            o.put("valor", l.valor); o.put("data", nulo(l.data));
            o.put("pago", l.pago); o.put("exemplo", l.exemplo);
            o.put("cliente_id", l.clienteId);
            if (l.vencimento != null) o.put("vencimento", l.vencimento);
            o.put("fornecedor_id", l.fornecedorId);
            o.put("etapa", nulo(l.etapa));
            o.put("forma_pagamento", nulo(l.formaPagamento));
            o.put("anexo_nome", nulo(l.anexoNome));
            o.put("contrato_id", l.contratoId);
            o.put("data_baixa", nulo(l.dataBaixa));
            o.put("competencia", nulo(l.competencia));
            o.put("valor_bruto", l.valorBruto);
            o.put("taxa_maquininha", l.taxaMaquininha);
            o.put("parcelas", Math.max(1, l.parcelas));
            o.put("parcela_numero", Math.max(1, l.parcelaNumero));
            o.put("maquininha", nulo(l.maquininha));
            o.put("origem_externa", nulo(l.origemExterna));
            if (pastaAnexos != null && l.anexoNome != null && !l.anexoNome.isEmpty()) {
                java.io.File arq = new java.io.File(pastaAnexos, l.anexoNome);
                if (arq.exists() && arq.length() <= 2 * 1024 * 1024) {
                    byte[] bytes = java.nio.file.Files.readAllBytes(arq.toPath());
                    o.put("anexo_base64", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP));
                }
            }
            lancamentos.put(o);
        }
        raiz.put("lancamentos", lancamentos);

        JSONArray pedidos = new JSONArray();
        for (Db.Pedido p : db.pedidos()) {
            JSONObject o = new JSONObject();
            o.put("id", p.id); o.put("produto_id", p.produtoId);
            o.put("cliente_id", p.clienteId); o.put("qtd", p.qtd);
            o.put("total", p.total); o.put("data", nulo(p.data));
            o.put("grupo", nulo(p.grupo));
            o.put("exemplo", p.exemplo);
            pedidos.put(o);
        }
        raiz.put("pedidos", pedidos);

        JSONArray fornecedores = new JSONArray();
        for (Db.Fornecedor f : db.fornecedores()) {
            JSONObject o = new JSONObject();
            o.put("id", f.id); o.put("nome", nulo(f.nome));
            o.put("contato", nulo(f.contato)); o.put("documento", nulo(f.documento));
            o.put("chave_pix", nulo(f.chavePix));
            o.put("exemplo", f.exemplo);
            fornecedores.put(o);
        }
        raiz.put("fornecedores", fornecedores);

        JSONArray historico = new JSONArray();
        for (Db.EtapaHistorico h : db.historicoTodo()) {
            JSONObject o = new JSONObject();
            o.put("id", h.id); o.put("lancamento_id", h.lancamentoId);
            o.put("etapa", nulo(h.etapa)); o.put("data", nulo(h.data));
            historico.put(o);
        }
        raiz.put("etapas_historico", historico);

        JSONArray resgates = new JSONArray();
        for (Db.Resgate r : db.resgates()) {
            JSONObject o = new JSONObject();
            o.put("id", r.id); o.put("cliente_id", r.clienteId);
            o.put("data", nulo(r.data)); o.put("descricao", nulo(r.descricao));
            o.put("valor", r.valor);
            resgates.put(o);
        }
        raiz.put("fidelidade_resgates", resgates);

        JSONArray pedidosMarket = new JSONArray();
        for (Db.PedidoMarket pm : db.pedidosMarket()) {
            JSONObject o = new JSONObject();
            o.put("id", pm.id); o.put("origem", nulo(pm.origem));
            o.put("codigo", nulo(pm.codigo)); o.put("cliente_nome", nulo(pm.clienteNome));
            o.put("cliente_id", pm.clienteId); o.put("item_nome", nulo(pm.itemNome));
            o.put("qtd", pm.qtd); o.put("total", pm.total); o.put("taxa", pm.taxa);
            o.put("status", nulo(pm.status)); o.put("data", nulo(pm.data));
            o.put("lancamento_id", pm.lancamentoId); o.put("exemplo", pm.exemplo);
            o.put("itens", nulo(pm.itensJson));
            pedidosMarket.put(o);
        }
        raiz.put("pedidos_market", pedidosMarket);

        JSONArray pagamentos = new JSONArray();
        for (Db.Pagamento pg : db.pagamentos()) {
            JSONObject o = new JSONObject();
            o.put("id", pg.id); o.put("lancamento_id", pg.lancamentoId);
            o.put("pedido_market_id", pg.pedidoMarketId);
            o.put("cliente_id", pg.clienteId);
            o.put("tipo", nulo(pg.tipo)); o.put("codigo", nulo(pg.codigo));
            o.put("valor", pg.valor); o.put("status", nulo(pg.status));
            o.put("data_criacao", nulo(pg.dataCriacao));
            o.put("data_confirmacao", nulo(pg.dataConfirmacao));
            o.put("comprovante_nome", nulo(pg.comprovanteNome));
            o.put("txid", nulo(pg.txid));
            pagamentos.put(o);
        }
        raiz.put("pagamentos", pagamentos);

        JSONArray contratos = new JSONArray();
        for (Db.Contrato ct : db.contratos()) {
            JSONObject o = new JSONObject();
            o.put("id", ct.id); o.put("cliente_id", ct.clienteId);
            o.put("produto_id", ct.produtoId); o.put("titulo", nulo(ct.titulo));
            o.put("tipo", nulo(ct.tipo)); o.put("valor", ct.valor);
            o.put("periodicidade", nulo(ct.periodicidade));
            o.put("dia_vencimento", ct.diaVencimento);
            o.put("data_inicio", nulo(ct.dataInicio));
            o.put("data_fim", nulo(ct.dataFim));
            o.put("reajuste_pct", ct.reajustePct);
            o.put("status", nulo(ct.status));
            o.put("observacoes", nulo(ct.observacoes));
            o.put("gerar_a_partir_de", nulo(ct.gerarAPartirDe));
            o.put("exemplo", ct.exemplo);
            contratos.put(o);
        }
        raiz.put("contratos", contratos);

        return raiz.toString(2);
    }

    /**
     * Lê e valida o arquivo inteiro. Qualquer problema vira
     * IllegalArgumentException com mensagem pronta para mostrar ao usuário.
     */
    public static Dados ler(String texto) {
        JSONObject raiz;
        try {
            raiz = new JSONObject(texto);
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "Este arquivo não parece um backup do Erpocket. "
                    + "Escolha o arquivo erpocket-backup-….json que você exportou.");
        }
        if (!"erpocket".equals(raiz.optString("app", "")))
            throw new IllegalArgumentException(
                    "Este arquivo não é um backup do Erpocket. Nada foi alterado.");
        int formato = raiz.optInt("formato", 0);
        if (formato < 1 || formato > FORMATO)
            throw new IllegalArgumentException(
                    "Este backup foi feito por uma versão mais nova do Erpocket. "
                    + "Atualize o app e tente de novo. Nada foi alterado.");

        Dados d = new Dados();
        d.exportadoEm = raiz.optString("exportado_em", "");
        JSONObject config = raiz.optJSONObject("config");
        if (config != null) {
            d.nomeNegocio = config.optString("nome_negocio", "");
            d.metaMes = config.optDouble("meta_mes", 0);
            d.exemplosApagados = config.optBoolean("exemplos_apagados", false);
            d.configExtra.put("promo_ativa", config.optBoolean("promo_ativa", false));
            d.configExtra.put("promo_n", config.optInt("promo_n", 10));
            d.configExtra.put("promo_tipo", config.optString("promo_tipo", "desconto"));
            d.configExtra.put("promo_valor", config.optDouble("promo_valor", 10));
            d.configExtra.put("promo_brinde", config.optString("promo_brinde", ""));
            d.configExtra.put("promo_validade", config.optString("promo_validade", ""));
            d.configExtra.put("avisos_sistema", config.optBoolean("avisos_sistema", true));
            // backup antigo (sem Pix) não apaga a chave já cadastrada
            if (config.has("pix_chave"))
                d.configExtra.put("pix_chave", config.optString("pix_chave", ""));
            if (config.has("pix_nome"))
                d.configExtra.put("pix_nome", config.optString("pix_nome", ""));
            if (config.has("pix_cidade"))
                d.configExtra.put("pix_cidade", config.optString("pix_cidade", ""));
            for (String k : new String[]{"aviso_vencendo", "aviso_estoque", "aviso_premio",
                    "aviso_pedidos", "aviso_liberacao", "aviso_contratos"})
                d.configExtra.put(k, config.optBoolean(k, true));
            // backup antigo (sem perfil) não apaga o perfil já configurado
            if (config.has("porte_negocio"))
                d.configExtra.put("porte_negocio",
                        config.optString("porte_negocio", ""));
            if (config.has("atividades_negocio"))
                d.configExtra.put("atividades_negocio",
                        config.optString("atividades_negocio", ""));
            if (config.has("limite_mei"))
                d.configExtra.put("limite_mei", config.optDouble("limite_mei", 81000));
            if (config.has("das_mensal"))
                d.configExtra.put("das_mensal", config.optDouble("das_mensal", 0));
            if (config.has("maq_nome"))
                d.configExtra.put("maq_nome", config.optString("maq_nome", ""));
            for (String k : new String[]{"maq_taxa_debito", "maq_taxa_credito",
                    "maq_taxa_parcelado", "maq_taxa_por_parcela"})
                if (config.has(k))
                    d.configExtra.put(k, config.optDouble(k, 0));
            for (String k : new String[]{"maq_prazo_debito", "maq_prazo_credito",
                    "maq_prazo_primeira_parcela", "maq_intervalo_parcelas"})
                if (config.has(k))
                    d.configExtra.put(k, config.optInt(k, 0));
        }
        try {
            JSONArray produtos = raiz.optJSONArray("produtos");
            if (produtos != null) for (int i = 0; i < produtos.length(); i++) {
                JSONObject o = produtos.getJSONObject(i);
                Db.Produto p = new Db.Produto();
                p.id = o.optLong("id", 0);
                p.nome = textoObrigatorio(o, "nome");
                p.custo = numero(o, "custo"); p.preco = numero(o, "preco");
                p.estoque = o.optInt("estoque", 0);
                String tipo = o.optString("tipo", "produto");
                p.tipo = "servico".equals(tipo) ? "servico" : "produto";
                p.arquivado = o.optBoolean("arquivado", false);
                p.estoqueMinimo = Math.max(0, o.optInt("estoque_minimo", 5));
                p.exemplo = o.optBoolean("exemplo", false);
                d.produtos.add(p);
            }
            JSONArray clientes = raiz.optJSONArray("clientes");
            if (clientes != null) for (int i = 0; i < clientes.length(); i++) {
                JSONObject o = clientes.getJSONObject(i);
                Db.Cliente c = new Db.Cliente();
                c.id = o.optLong("id", 0);
                c.nome = textoObrigatorio(o, "nome");
                c.telefone = o.optString("telefone", "");
                c.documento = o.optString("documento", "");
                c.email = o.optString("email", "");
                c.endereco = o.optString("endereco", "");
                c.observacoes = o.optString("observacoes", "");
                c.exemplo = o.optBoolean("exemplo", false);
                d.clientes.add(c);
            }
            JSONArray lancamentos = raiz.optJSONArray("lancamentos");
            if (lancamentos != null) for (int i = 0; i < lancamentos.length(); i++) {
                JSONObject o = lancamentos.getJSONObject(i);
                Db.Lancamento l = new Db.Lancamento();
                l.id = o.optLong("id", 0);
                l.tipo = "despesa".equals(o.optString("tipo")) ? "despesa" : "receita";
                l.categoria = o.optString("categoria", "");
                l.descricao = o.optString("descricao", "");
                l.valor = numero(o, "valor");
                l.data = dataValida(o.optString("data", ""));
                l.pago = o.optBoolean("pago", true);
                l.exemplo = o.optBoolean("exemplo", false);
                l.clienteId = o.optLong("cliente_id", 0);
                String venc = o.optString("vencimento", "");
                l.vencimento = venc.isEmpty() ? null : dataValida(venc);
                l.fornecedorId = o.optLong("fornecedor_id", 0);
                String etapa = o.optString("etapa", "");
                l.etapa = etapa.isEmpty() ? (l.pago ? "concluido" : "solicitacao") : etapa;
                l.formaPagamento = o.optString("forma_pagamento", "");
                l.contratoId = o.optLong("contrato_id", 0);
                String baixa = o.optString("data_baixa", "");
                l.dataBaixa = baixa.isEmpty()
                        ? (l.pago ? l.data : "") : dataValida(baixa);
                l.competencia = o.optString("competencia", "");
                l.valorBruto = o.optDouble("valor_bruto", 0);
                l.taxaMaquininha = o.optDouble("taxa_maquininha", 0);
                l.parcelas = Math.max(1, o.optInt("parcelas", 1));
                l.parcelaNumero = Math.max(1, o.optInt("parcela_numero", 1));
                l.maquininha = o.optString("maquininha", "");
                l.origemExterna = o.optString("origem_externa", "");
                l.anexoNome = o.optString("anexo_nome", "")
                        .replaceAll("[^A-Za-z0-9._-]", "_");
                String b64 = o.optString("anexo_base64", "");
                if (!l.anexoNome.isEmpty() && !b64.isEmpty())
                    d.anexos.put(l.anexoNome, b64);
                else if (!l.anexoNome.isEmpty())
                    d.anexosSemConteudo++;
                d.lancamentos.add(l);
            }
            JSONArray pedidos = raiz.optJSONArray("pedidos");
            if (pedidos != null) for (int i = 0; i < pedidos.length(); i++) {
                JSONObject o = pedidos.getJSONObject(i);
                Db.Pedido p = new Db.Pedido();
                p.id = o.optLong("id", 0);
                p.produtoId = o.optLong("produto_id", 0);
                p.clienteId = o.optLong("cliente_id", 0);
                p.qtd = o.optInt("qtd", 1);
                p.total = numero(o, "total");
                p.data = dataValida(o.optString("data", ""));
                p.grupo = o.optString("grupo", "");
                p.exemplo = o.optBoolean("exemplo", false);
                d.pedidos.add(p);
            }
            JSONArray fornecedores = raiz.optJSONArray("fornecedores");
            if (fornecedores != null) for (int i = 0; i < fornecedores.length(); i++) {
                JSONObject o = fornecedores.getJSONObject(i);
                Db.Fornecedor f = new Db.Fornecedor();
                f.id = o.optLong("id", 0);
                f.nome = textoObrigatorio(o, "nome");
                f.contato = o.optString("contato", "");
                f.documento = o.optString("documento", "");
                f.chavePix = o.optString("chave_pix", "");
                f.exemplo = o.optBoolean("exemplo", false);
                d.fornecedores.add(f);
            }
            JSONArray historico = raiz.optJSONArray("etapas_historico");
            if (historico != null) for (int i = 0; i < historico.length(); i++) {
                JSONObject o = historico.getJSONObject(i);
                Db.EtapaHistorico h = new Db.EtapaHistorico();
                h.id = o.optLong("id", 0);
                h.lancamentoId = o.optLong("lancamento_id", 0);
                h.etapa = o.optString("etapa", "");
                h.data = dataValida(o.optString("data", Db.hoje()));
                d.historico.add(h);
            }
            JSONArray resgates = raiz.optJSONArray("fidelidade_resgates");
            if (resgates != null) for (int i = 0; i < resgates.length(); i++) {
                JSONObject o = resgates.getJSONObject(i);
                Db.Resgate r = new Db.Resgate();
                r.id = o.optLong("id", 0);
                r.clienteId = o.optLong("cliente_id", 0);
                r.data = dataValida(o.optString("data", Db.hoje()));
                r.descricao = o.optString("descricao", "");
                r.valor = o.optDouble("valor", 0);
                d.resgates.add(r);
            }
            JSONArray pedidosMarket = raiz.optJSONArray("pedidos_market");
            if (pedidosMarket != null) for (int i = 0; i < pedidosMarket.length(); i++) {
                JSONObject o = pedidosMarket.getJSONObject(i);
                Db.PedidoMarket pm = new Db.PedidoMarket();
                pm.id = o.optLong("id", 0);
                pm.origem = o.optString("origem", Marketplace.MANUAL);
                pm.codigo = o.optString("codigo", "");
                pm.clienteNome = o.optString("cliente_nome", "");
                pm.clienteId = o.optLong("cliente_id", 0);
                pm.itemNome = o.optString("item_nome", "");
                pm.qtd = Math.max(1, o.optInt("qtd", 1));
                pm.total = numero(o, "total");
                pm.taxa = o.optDouble("taxa", 0);
                pm.status = o.optString("status", "novo");
                pm.data = dataValida(o.optString("data", Db.hoje()));
                pm.lancamentoId = o.optLong("lancamento_id", 0);
                pm.itensJson = o.optString("itens", "");
                pm.exemplo = o.optBoolean("exemplo", false);
                d.pedidosMarket.add(pm);
            }
            JSONArray pagamentos = raiz.optJSONArray("pagamentos");
            if (pagamentos != null) for (int i = 0; i < pagamentos.length(); i++) {
                JSONObject o = pagamentos.getJSONObject(i);
                Db.Pagamento pg = new Db.Pagamento();
                pg.id = o.optLong("id", 0);
                pg.lancamentoId = o.optLong("lancamento_id", 0);
                pg.pedidoMarketId = o.optLong("pedido_market_id", 0);
                pg.clienteId = o.optLong("cliente_id", 0);
                pg.tipo = o.optString("tipo", "");
                pg.codigo = o.optString("codigo", "");
                pg.valor = o.optDouble("valor", 0);
                pg.status = o.optString("status", "aguardando");
                pg.dataCriacao = o.optString("data_criacao", "");
                pg.dataConfirmacao = o.optString("data_confirmacao", "");
                pg.comprovanteNome = o.optString("comprovante_nome", "");
                pg.txid = o.optString("txid", "")
                        .replaceAll("[^A-Za-z0-9._-]", "_");
                pg.comprovanteNome = pg.comprovanteNome
                        .replaceAll("[^A-Za-z0-9._-]", "_");
                d.pagamentos.add(pg);
            }
            JSONArray contratos = raiz.optJSONArray("contratos");
            if (contratos != null) for (int i = 0; i < contratos.length(); i++) {
                JSONObject o = contratos.getJSONObject(i);
                Db.Contrato ct = new Db.Contrato();
                ct.id = o.optLong("id", 0);
                ct.clienteId = o.optLong("cliente_id", 0);
                ct.produtoId = o.optLong("produto_id", 0);
                ct.titulo = textoObrigatorio(o, "titulo");
                String tipo = o.optString("tipo", "servico");
                ct.tipo = "produto".equals(tipo) || "revenda".equals(tipo)
                        ? tipo : "servico";
                ct.valor = numero(o, "valor");
                ct.periodicidade = "semanal".equals(o.optString("periodicidade"))
                        ? "semanal" : "mensal";
                ct.diaVencimento = Math.max(1, Math.min(31,
                        o.optInt("dia_vencimento", 10)));
                ct.dataInicio = dataValida(o.optString("data_inicio", ""));
                String fim = o.optString("data_fim", "");
                ct.dataFim = fim.isEmpty() ? "" : dataValida(fim);
                ct.reajustePct = o.optDouble("reajuste_pct", 0);
                String status = o.optString("status", "ativo");
                ct.status = "pausado".equals(status) || "encerrado".equals(status)
                        ? status : "ativo";
                ct.observacoes = o.optString("observacoes", "");
                String gerar = o.optString("gerar_a_partir_de", "");
                ct.gerarAPartirDe = gerar.isEmpty() ? "" : dataValida(gerar);
                ct.exemplo = o.optBoolean("exemplo", false);
                d.contratos.add(ct);
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "O arquivo de backup está danificado ou incompleto. "
                    + "Nada foi alterado — tente exportar de novo no aparelho antigo.");
        }
        return d;
    }

    private static String nulo(String s) { return s == null ? "" : s; }

    private static String textoObrigatorio(JSONObject o, String campo) {
        String v = o.optString(campo, "").trim();
        if (v.isEmpty())
            throw new IllegalArgumentException(
                    "O arquivo de backup está danificado ou incompleto. Nada foi alterado.");
        return v;
    }
    private static double numero(JSONObject o, String campo) {
        double v = o.optDouble(campo, Double.NaN);
        if (Double.isNaN(v) || Double.isInfinite(v))
            throw new IllegalArgumentException(
                    "O arquivo de backup está danificado ou incompleto. Nada foi alterado.");
        return v;
    }
    private static String dataValida(String s) {
        if (s == null || !s.matches("\\d{4}-\\d{2}-\\d{2}"))
            throw new IllegalArgumentException(
                    "O arquivo de backup está danificado ou incompleto. Nada foi alterado.");
        return s;
    }
    private static String dataBonita(String iso) {
        // 2026-12-15T09:30:00 -> 15/12/2026 às 09:30
        try {
            String data = iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4);
            if (iso.length() >= 16) data += " às " + iso.substring(11, 16);
            return data;
        } catch (Exception e) { return iso; }
    }
}

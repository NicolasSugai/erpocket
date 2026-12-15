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
 * Backup do Erpocket: um único arquivo JSON aberto e versionado.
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

    public static final int FORMATO = 1;
    public static final String VERSAO_APP = "0.3";

    public static class Dados {
        public String exportadoEm = "";
        public String nomeNegocio = "";
        public double metaMes = 0;
        public boolean exemplosApagados = false;
        public final List<Db.Produto> produtos = new ArrayList<>();
        public final List<Db.Cliente> clientes = new ArrayList<>();
        public final List<Db.Lancamento> lancamentos = new ArrayList<>();
        public final List<Db.Pedido> pedidos = new ArrayList<>();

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
            return s.toString();
        }
    }

    public static String nomeArquivo() {
        return "erpocket-backup-" + Db.hoje() + ".json";
    }

    public static String exportar(Db db, SharedPreferences prefs) throws Exception {
        JSONObject raiz = new JSONObject();
        raiz.put("app", "erpocket");
        raiz.put("formato", FORMATO);
        raiz.put("versao_app", VERSAO_APP);
        raiz.put("schema", 2);
        raiz.put("exportado_em",
                new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(new Date()));

        JSONObject config = new JSONObject();
        config.put("nome_negocio", prefs.getString("nome_negocio", "Seu negócio"));
        config.put("meta_mes", (double) prefs.getFloat("meta_mes", 3000f));
        config.put("exemplos_apagados", prefs.getBoolean("exemplos_apagados", false));
        raiz.put("config", config);

        JSONArray produtos = new JSONArray();
        for (Db.Produto p : db.produtos()) {
            JSONObject o = new JSONObject();
            o.put("id", p.id); o.put("nome", nulo(p.nome));
            o.put("custo", p.custo); o.put("preco", p.preco);
            o.put("estoque", p.estoque); o.put("tipo", nulo(p.tipo));
            o.put("exemplo", p.exemplo);
            produtos.put(o);
        }
        raiz.put("produtos", produtos);

        JSONArray clientes = new JSONArray();
        for (Db.Cliente c : db.clientes()) {
            JSONObject o = new JSONObject();
            o.put("id", c.id); o.put("nome", nulo(c.nome));
            o.put("telefone", nulo(c.telefone)); o.put("documento", nulo(c.documento));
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
            lancamentos.put(o);
        }
        raiz.put("lancamentos", lancamentos);

        JSONArray pedidos = new JSONArray();
        for (Db.Pedido p : db.pedidos()) {
            JSONObject o = new JSONObject();
            o.put("id", p.id); o.put("produto_id", p.produtoId);
            o.put("cliente_id", p.clienteId); o.put("qtd", p.qtd);
            o.put("total", p.total); o.put("data", nulo(p.data));
            o.put("exemplo", p.exemplo);
            pedidos.put(o);
        }
        raiz.put("pedidos", pedidos);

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
                p.exemplo = o.optBoolean("exemplo", false);
                d.pedidos.add(p);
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

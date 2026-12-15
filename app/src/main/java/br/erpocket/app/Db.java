package br.erpocket.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class Db extends SQLiteOpenHelper {

    public static class Produto {
        public long id; public String nome; public double custo, preco; public int estoque;
        public boolean exemplo; public String tipo = "produto"; // produto | servico
        public double margem() { return preco > 0 ? (preco - custo) / preco * 100.0 : 0; }
        public boolean servico() { return "servico".equals(tipo); }
    }
    public static class Cliente {
        public long id; public String nome, telefone, documento; public boolean exemplo;
    }
    public static class Lancamento {
        public long id; public String tipo, categoria, descricao, data; public double valor;
        public boolean pago, exemplo; public long clienteId; public String vencimento;
    }
    public static class Pedido {
        public long id, produtoId, clienteId; public int qtd; public double total;
        public String data; public boolean exemplo;
    }

    public Db(Context ctx) { super(ctx, "erpocket.db", null, 2); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE produtos(id INTEGER PRIMARY KEY AUTOINCREMENT, nome TEXT, custo REAL, preco REAL, estoque INTEGER, exemplo INTEGER DEFAULT 0, tipo TEXT DEFAULT 'produto')");
        db.execSQL("CREATE TABLE clientes(id INTEGER PRIMARY KEY AUTOINCREMENT, nome TEXT, telefone TEXT, documento TEXT, exemplo INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE lancamentos(id INTEGER PRIMARY KEY AUTOINCREMENT, tipo TEXT, categoria TEXT, descricao TEXT, valor REAL, data TEXT, pago INTEGER DEFAULT 1, exemplo INTEGER DEFAULT 0, cliente_id INTEGER DEFAULT 0, vencimento TEXT)");
        db.execSQL("CREATE TABLE pedidos(id INTEGER PRIMARY KEY AUTOINCREMENT, produto_id INTEGER, cliente_id INTEGER, qtd INTEGER, total REAL, data TEXT, exemplo INTEGER DEFAULT 0)");
    }

    /** v1 -> v2 (Warm Clarity): só adiciona colunas, nunca apaga dados. */
    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) {
        if (o < 2) {
            addColuna(db, "produtos", "tipo", "TEXT DEFAULT 'produto'");
            addColuna(db, "lancamentos", "cliente_id", "INTEGER DEFAULT 0");
            addColuna(db, "lancamentos", "vencimento", "TEXT");
        }
    }
    private void addColuna(SQLiteDatabase db, String tabela, String coluna, String tipo) {
        Cursor c = db.rawQuery("PRAGMA table_info(" + tabela + ")", null);
        boolean existe = false;
        while (c.moveToNext()) if (coluna.equals(c.getString(1))) existe = true;
        c.close();
        if (!existe) db.execSQL("ALTER TABLE " + tabela + " ADD COLUMN " + coluna + " " + tipo);
    }

    public static String hoje() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }
    public static String mesAtual() { return hoje().substring(0, 7); }
    public static String anoAtual() { return hoje().substring(0, 4); }
    public static String deslocarDias(String iso, int d) {
        try {
            Calendar c = Calendar.getInstance();
            c.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso));
            c.add(Calendar.DAY_OF_MONTH, d);
            return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.getTime());
        } catch (Exception e) { return iso; }
    }
    private static String diasAtras(int d) { return deslocarDias(hoje(), -d); }
    /** Dias entre duas datas ISO (b - a); negativo se b antes de a. */
    public static int diasEntre(String a, String b) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            long ms = f.parse(b).getTime() - f.parse(a).getTime();
            return (int) Math.round(ms / 86400000.0);
        } catch (Exception e) { return 0; }
    }

    public boolean vazio() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM produtos", null);
        c.moveToFirst(); int n = c.getInt(0); c.close(); return n == 0;
    }

    public void semearExemplos() {
        SQLiteDatabase db = getWritableDatabase();
        addProduto(db, "Camiseta básica", 18.0, 39.90, 25, "produto", true);
        addProduto(db, "Caneca personalizada", 9.50, 24.90, 3, "produto", true);
        addProduto(db, "Boné aba reta", 14.0, 34.90, 12, "produto", true);
        addProduto(db, "Estampa sob encomenda", 15.0, 45.0, 0, "servico", true);
        long maria = addCliente(db, "Maria Silva", "(11) 98765-4321", "", true);
        addCliente(db, "João Santos", "(11) 91234-5678", "", true);
        addLanc(db, "receita", "Vendas", "Venda camiseta", 79.80, diasAtras(2), true, 0, null, true);
        addLanc(db, "receita", "Vendas", "Venda caneca", 24.90, hoje(), true, 0, null, true);
        addLanc(db, "despesa", "Fornecedor", "Compra de camisetas", 180.0, diasAtras(5), true, 0, null, true);
        addLanc(db, "despesa", "Transporte", "Entregas da semana", 35.0, hoje(), false, 0, deslocarDias(hoje(), 3), true);
        addLanc(db, "receita", "Vendas", "Encomenda boné (a receber)", 69.80, hoje(), false, maria, hoje(), true);
    }

    public void apagarExemplos() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("produtos", "exemplo=1", null);
        db.delete("clientes", "exemplo=1", null);
        db.delete("lancamentos", "exemplo=1", null);
        db.delete("pedidos", "exemplo=1", null);
    }
    public boolean temExemplos() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM produtos WHERE exemplo=1", null);
        c.moveToFirst(); int n = c.getInt(0); c.close(); return n > 0;
    }

    private long addProduto(SQLiteDatabase db, String nome, double custo, double preco, int estoque, String tipo, boolean ex) {
        ContentValues v = new ContentValues();
        v.put("nome", nome); v.put("custo", custo); v.put("preco", preco); v.put("estoque", estoque);
        v.put("tipo", tipo); v.put("exemplo", ex ? 1 : 0);
        return db.insert("produtos", null, v);
    }
    public long addProduto(String nome, double custo, double preco, int estoque) {
        return addProduto(nome, custo, preco, estoque, "produto");
    }
    public long addProduto(String nome, double custo, double preco, int estoque, String tipo) {
        return addProduto(getWritableDatabase(), nome, custo, preco, estoque, tipo, false);
    }
    public void atualizarProduto(long id, double custo, double preco) {
        ContentValues v = new ContentValues(); v.put("custo", custo); v.put("preco", preco);
        getWritableDatabase().update("produtos", v, "id=?", new String[]{String.valueOf(id)});
    }
    private long addCliente(SQLiteDatabase db, String nome, String tel, String doc, boolean ex) {
        ContentValues v = new ContentValues();
        v.put("nome", nome); v.put("telefone", tel); v.put("documento", doc); v.put("exemplo", ex ? 1 : 0);
        return db.insert("clientes", null, v);
    }
    public long addCliente(String nome, String tel, String doc) {
        return addCliente(getWritableDatabase(), nome, tel, doc, false);
    }
    private long addLanc(SQLiteDatabase db, String tipo, String cat, String desc, double valor, String data,
                         boolean pago, long clienteId, String vencimento, boolean ex) {
        ContentValues v = new ContentValues();
        v.put("tipo", tipo); v.put("categoria", cat); v.put("descricao", desc); v.put("valor", valor);
        v.put("data", data); v.put("pago", pago ? 1 : 0); v.put("exemplo", ex ? 1 : 0);
        v.put("cliente_id", clienteId);
        if (vencimento != null) v.put("vencimento", vencimento);
        return db.insert("lancamentos", null, v);
    }
    public long addLanc(String tipo, String cat, String desc, double valor, boolean pago) {
        return addLanc(getWritableDatabase(), tipo, cat, desc, valor, hoje(), pago, 0, null, false);
    }
    public long addLanc(String tipo, String cat, String desc, double valor, boolean pago, long clienteId, String vencimento) {
        return addLanc(getWritableDatabase(), tipo, cat, desc, valor, hoje(), pago, clienteId, vencimento, false);
    }

    public List<Produto> produtos() {
        List<Produto> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("produtos", null, null, null, null, null, "nome");
        while (c.moveToNext()) {
            Produto p = new Produto();
            p.id = c.getLong(c.getColumnIndexOrThrow("id"));
            p.nome = c.getString(c.getColumnIndexOrThrow("nome"));
            p.custo = c.getDouble(c.getColumnIndexOrThrow("custo"));
            p.preco = c.getDouble(c.getColumnIndexOrThrow("preco"));
            p.estoque = c.getInt(c.getColumnIndexOrThrow("estoque"));
            p.exemplo = c.getInt(c.getColumnIndexOrThrow("exemplo")) == 1;
            int ti = c.getColumnIndex("tipo");
            if (ti >= 0 && !c.isNull(ti)) p.tipo = c.getString(ti);
            out.add(p);
        }
        c.close(); return out;
    }
    public Produto produtoPorNome(String nome) {
        for (Produto p : produtos())
            if (p.nome != null && p.nome.trim().equalsIgnoreCase(nome.trim())) return p;
        return null;
    }
    public List<Cliente> clientes() {
        List<Cliente> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("clientes", null, null, null, null, null, "nome");
        while (c.moveToNext()) {
            Cliente cl = new Cliente();
            cl.id = c.getLong(0); cl.nome = c.getString(1); cl.telefone = c.getString(2);
            cl.documento = c.getString(3); cl.exemplo = c.getInt(4) == 1;
            out.add(cl);
        }
        c.close(); return out;
    }
    public List<Lancamento> lancamentos() {
        List<Lancamento> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("lancamentos", null, null, null, null, null, "data DESC, id DESC");
        while (c.moveToNext()) {
            Lancamento l = new Lancamento();
            l.id = c.getLong(c.getColumnIndexOrThrow("id"));
            l.tipo = c.getString(c.getColumnIndexOrThrow("tipo"));
            l.categoria = c.getString(c.getColumnIndexOrThrow("categoria"));
            l.descricao = c.getString(c.getColumnIndexOrThrow("descricao"));
            l.valor = c.getDouble(c.getColumnIndexOrThrow("valor"));
            l.data = c.getString(c.getColumnIndexOrThrow("data"));
            l.pago = c.getInt(c.getColumnIndexOrThrow("pago")) == 1;
            l.exemplo = c.getInt(c.getColumnIndexOrThrow("exemplo")) == 1;
            int ci = c.getColumnIndex("cliente_id");
            if (ci >= 0 && !c.isNull(ci)) l.clienteId = c.getLong(ci);
            int vi = c.getColumnIndex("vencimento");
            if (vi >= 0 && !c.isNull(vi)) l.vencimento = c.getString(vi);
            out.add(l);
        }
        c.close(); return out;
    }

    public List<Pedido> pedidos() {
        List<Pedido> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("pedidos", null, null, null, null, null, "id");
        while (c.moveToNext()) {
            Pedido p = new Pedido();
            p.id = c.getLong(c.getColumnIndexOrThrow("id"));
            p.produtoId = c.getLong(c.getColumnIndexOrThrow("produto_id"));
            p.clienteId = c.getLong(c.getColumnIndexOrThrow("cliente_id"));
            p.qtd = c.getInt(c.getColumnIndexOrThrow("qtd"));
            p.total = c.getDouble(c.getColumnIndexOrThrow("total"));
            p.data = c.getString(c.getColumnIndexOrThrow("data"));
            p.exemplo = c.getInt(c.getColumnIndexOrThrow("exemplo")) == 1;
            out.add(p);
        }
        c.close(); return out;
    }

    /**
     * Importação de backup: substitui TODOS os dados numa única transação.
     * Se qualquer inserção falhar, a transação é desfeita e nada muda.
     * Os ids originais são preservados (referências cliente/produto intactas).
     */
    public void substituirTudo(List<Produto> produtos, List<Cliente> clientes,
                               List<Lancamento> lancamentos, List<Pedido> pedidos) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("pedidos", null, null);
            db.delete("lancamentos", null, null);
            db.delete("clientes", null, null);
            db.delete("produtos", null, null);
            for (Produto p : produtos) {
                ContentValues v = new ContentValues();
                if (p.id > 0) v.put("id", p.id);
                v.put("nome", p.nome); v.put("custo", p.custo); v.put("preco", p.preco);
                v.put("estoque", p.estoque); v.put("tipo", p.tipo);
                v.put("exemplo", p.exemplo ? 1 : 0);
                if (db.insertOrThrow("produtos", null, v) < 0)
                    throw new IllegalStateException("produto");
            }
            for (Cliente cl : clientes) {
                ContentValues v = new ContentValues();
                if (cl.id > 0) v.put("id", cl.id);
                v.put("nome", cl.nome); v.put("telefone", cl.telefone);
                v.put("documento", cl.documento); v.put("exemplo", cl.exemplo ? 1 : 0);
                db.insertOrThrow("clientes", null, v);
            }
            for (Lancamento l : lancamentos) {
                ContentValues v = new ContentValues();
                if (l.id > 0) v.put("id", l.id);
                v.put("tipo", l.tipo); v.put("categoria", l.categoria);
                v.put("descricao", l.descricao); v.put("valor", l.valor);
                v.put("data", l.data); v.put("pago", l.pago ? 1 : 0);
                v.put("exemplo", l.exemplo ? 1 : 0); v.put("cliente_id", l.clienteId);
                if (l.vencimento != null) v.put("vencimento", l.vencimento);
                db.insertOrThrow("lancamentos", null, v);
            }
            for (Pedido p : pedidos) {
                ContentValues v = new ContentValues();
                if (p.id > 0) v.put("id", p.id);
                v.put("produto_id", p.produtoId); v.put("cliente_id", p.clienteId);
                v.put("qtd", p.qtd); v.put("total", p.total); v.put("data", p.data);
                v.put("exemplo", p.exemplo ? 1 : 0);
                db.insertOrThrow("pedidos", null, v);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void vender(Produto p, int qtd, Cliente cliente) {
        vender(p, qtd, cliente, true, "Pix", 0);
    }

    /**
     * Registra venda de verdade: baixa estoque (só produto), grava pedido e
     * lançamento de receita. taxaPct desconta do valor recebido (cartão).
     * pago=false = fiado, vence em 7 dias e aparece em Gestão de clientes.
     */
    public double vender(Produto p, int qtd, Cliente cliente, boolean pago, String forma, double taxaPct) {
        SQLiteDatabase db = getWritableDatabase();
        double total = p.preco * qtd;
        double liquido = total * (1 - taxaPct / 100.0);
        if (!p.servico()) {
            ContentValues v = new ContentValues();
            v.put("estoque", Math.max(0, p.estoque - qtd));
            db.update("produtos", v, "id=?", new String[]{String.valueOf(p.id)});
        }
        ContentValues ped = new ContentValues();
        ped.put("produto_id", p.id);
        ped.put("cliente_id", cliente == null ? 0 : cliente.id);
        ped.put("qtd", qtd); ped.put("total", total); ped.put("data", hoje()); ped.put("exemplo", 0);
        db.insert("pedidos", null, ped);
        String desc = "Venda: " + qtd + "x " + p.nome
                + (cliente == null ? "" : " (" + cliente.nome + ")")
                + (pago ? " • " + forma : " • fiado");
        addLanc(db, "receita", "Vendas", desc, pago ? liquido : total, hoje(), pago,
                cliente == null ? 0 : cliente.id, pago ? null : deslocarDias(hoje(), 7), false);
        return pago ? liquido : total;
    }

    public void marcarPago(long id) {
        ContentValues v = new ContentValues(); v.put("pago", 1);
        getWritableDatabase().update("lancamentos", v, "id=?", new String[]{String.valueOf(id)});
    }
    /** Dar baixa: marca como recebidos todos os lançamentos em aberto do cliente. */
    public void darBaixaCliente(long clienteId) {
        ContentValues v = new ContentValues(); v.put("pago", 1);
        getWritableDatabase().update("lancamentos", v,
                "cliente_id=? AND tipo='receita' AND pago=0", new String[]{String.valueOf(clienteId)});
    }
    public void darBaixaSemCliente() {
        ContentValues v = new ContentValues(); v.put("pago", 1);
        getWritableDatabase().update("lancamentos", v,
                "(cliente_id IS NULL OR cliente_id=0) AND tipo='receita' AND pago=0", null);
    }

    private double soma(String sql, String... args) {
        Cursor c = getReadableDatabase().rawQuery(sql, args);
        c.moveToFirst(); double v = c.isNull(0) ? 0 : c.getDouble(0); c.close(); return v;
    }
    private int conta(String sql, String... args) {
        Cursor c = getReadableDatabase().rawQuery(sql, args);
        c.moveToFirst(); int v = c.getInt(0); c.close(); return v;
    }
    public double receitasMes() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=1 AND data LIKE ?", mesAtual() + "%"); }
    public double despesasMes() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='despesa' AND pago=1 AND data LIKE ?", mesAtual() + "%"); }
    public double vendasHoje() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=1 AND data=?", hoje()); }
    public double aReceber() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=0"); }
    public double aPagar() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='despesa' AND pago=0"); }
    public double faturamentoAno() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND data LIKE ?", anoAtual() + "%"); }

    // ---- período (Relatórios: Hoje / 7 dias / Este mês) ----
    public double somaPeriodo(String tipo, String inicio, String fim) {
        return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo=? AND pago=1 AND data>=? AND data<=?", tipo, inicio, fim);
    }
    public int vendasPeriodo(String inicio, String fim) {
        return conta("SELECT COUNT(*) FROM lancamentos WHERE tipo='receita' AND pago=1 AND data>=? AND data<=?", inicio, fim);
    }
    public int clientesEmAberto() {
        return conta("SELECT COUNT(DISTINCT cliente_id) FROM lancamentos WHERE tipo='receita' AND pago=0 AND cliente_id>0");
    }
    public double aReceberSemCliente() {
        return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=0 AND (cliente_id IS NULL OR cliente_id=0)");
    }
    /** Quantidade vendida por produto (pedidos), para "O que mais dá retorno". */
    public int qtdVendida(long produtoId) {
        return conta("SELECT COALESCE(SUM(qtd),0) FROM pedidos WHERE produto_id=?", String.valueOf(produtoId));
    }
    public int clientesRecorrentes() {
        return conta("SELECT COUNT(*) FROM (SELECT cliente_id FROM pedidos WHERE cliente_id>0 GROUP BY cliente_id HAVING COUNT(*)>=2)");
    }
}

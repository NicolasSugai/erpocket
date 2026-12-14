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
        public long id; public String nome; public double custo, preco; public int estoque; public boolean exemplo;
    }
    public static class Cliente {
        public long id; public String nome, telefone, documento; public boolean exemplo;
    }
    public static class Lancamento {
        public long id; public String tipo, categoria, descricao, data; public double valor; public boolean pago, exemplo;
    }

    public Db(Context ctx) { super(ctx, "erpocket.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE produtos(id INTEGER PRIMARY KEY AUTOINCREMENT, nome TEXT, custo REAL, preco REAL, estoque INTEGER, exemplo INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE clientes(id INTEGER PRIMARY KEY AUTOINCREMENT, nome TEXT, telefone TEXT, documento TEXT, exemplo INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE lancamentos(id INTEGER PRIMARY KEY AUTOINCREMENT, tipo TEXT, categoria TEXT, descricao TEXT, valor REAL, data TEXT, pago INTEGER DEFAULT 1, exemplo INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE pedidos(id INTEGER PRIMARY KEY AUTOINCREMENT, produto_id INTEGER, cliente_id INTEGER, qtd INTEGER, total REAL, data TEXT, exemplo INTEGER DEFAULT 0)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) { }

    public static String hoje() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }
    public static String mesAtual() { return hoje().substring(0, 7); }
    public static String anoAtual() { return hoje().substring(0, 4); }
    private static String diasAtras(int d) {
        Calendar c = Calendar.getInstance(); c.add(Calendar.DAY_OF_MONTH, -d);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.getTime());
    }

    public boolean vazio() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM produtos", null);
        c.moveToFirst(); int n = c.getInt(0); c.close(); return n == 0;
    }

    public void semearExemplos() {
        SQLiteDatabase db = getWritableDatabase();
        addProduto(db, "Camiseta básica", 18.0, 39.90, 25, true);
        addProduto(db, "Caneca personalizada", 9.50, 24.90, 3, true);
        addProduto(db, "Boné aba reta", 14.0, 34.90, 12, true);
        addCliente(db, "Maria Silva", "(11) 98765-4321", "", true);
        addCliente(db, "João Santos", "(11) 91234-5678", "", true);
        addLanc(db, "receita", "Vendas", "Venda camiseta", 79.80, diasAtras(2), true, true);
        addLanc(db, "receita", "Vendas", "Venda caneca", 24.90, hoje(), true, true);
        addLanc(db, "despesa", "Fornecedor", "Compra de camisetas", 180.0, diasAtras(5), true, true);
        addLanc(db, "despesa", "Transporte", "Entregas da semana", 35.0, hoje(), false, true);
        addLanc(db, "receita", "Vendas", "Encomenda boné (a receber)", 69.80, hoje(), false, true);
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

    private long addProduto(SQLiteDatabase db, String nome, double custo, double preco, int estoque, boolean ex) {
        ContentValues v = new ContentValues();
        v.put("nome", nome); v.put("custo", custo); v.put("preco", preco); v.put("estoque", estoque); v.put("exemplo", ex ? 1 : 0);
        return db.insert("produtos", null, v);
    }
    public long addProduto(String nome, double custo, double preco, int estoque) {
        return addProduto(getWritableDatabase(), nome, custo, preco, estoque, false);
    }
    private long addCliente(SQLiteDatabase db, String nome, String tel, String doc, boolean ex) {
        ContentValues v = new ContentValues();
        v.put("nome", nome); v.put("telefone", tel); v.put("documento", doc); v.put("exemplo", ex ? 1 : 0);
        return db.insert("clientes", null, v);
    }
    public long addCliente(String nome, String tel, String doc) {
        return addCliente(getWritableDatabase(), nome, tel, doc, false);
    }
    private long addLanc(SQLiteDatabase db, String tipo, String cat, String desc, double valor, String data, boolean pago, boolean ex) {
        ContentValues v = new ContentValues();
        v.put("tipo", tipo); v.put("categoria", cat); v.put("descricao", desc); v.put("valor", valor);
        v.put("data", data); v.put("pago", pago ? 1 : 0); v.put("exemplo", ex ? 1 : 0);
        return db.insert("lancamentos", null, v);
    }
    public long addLanc(String tipo, String cat, String desc, double valor, boolean pago) {
        return addLanc(getWritableDatabase(), tipo, cat, desc, valor, hoje(), pago, false);
    }

    public List<Produto> produtos() {
        List<Produto> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("produtos", null, null, null, null, null, "nome");
        while (c.moveToNext()) {
            Produto p = new Produto();
            p.id = c.getLong(0); p.nome = c.getString(1); p.custo = c.getDouble(2);
            p.preco = c.getDouble(3); p.estoque = c.getInt(4); p.exemplo = c.getInt(5) == 1;
            out.add(p);
        }
        c.close(); return out;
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
            l.id = c.getLong(0); l.tipo = c.getString(1); l.categoria = c.getString(2);
            l.descricao = c.getString(3); l.valor = c.getDouble(4); l.data = c.getString(5);
            l.pago = c.getInt(6) == 1; l.exemplo = c.getInt(7) == 1;
            out.add(l);
        }
        c.close(); return out;
    }

    public void vender(Produto p, int qtd, Cliente cliente) {
        SQLiteDatabase db = getWritableDatabase();
        double total = p.preco * qtd;
        ContentValues v = new ContentValues();
        v.put("estoque", Math.max(0, p.estoque - qtd));
        db.update("produtos", v, "id=?", new String[]{String.valueOf(p.id)});
        ContentValues ped = new ContentValues();
        ped.put("produto_id", p.id);
        ped.put("cliente_id", cliente == null ? 0 : cliente.id);
        ped.put("qtd", qtd); ped.put("total", total); ped.put("data", hoje()); ped.put("exemplo", 0);
        db.insert("pedidos", null, ped);
        String desc = "Venda: " + qtd + "x " + p.nome + (cliente == null ? "" : " (" + cliente.nome + ")");
        addLanc(db, "receita", "Vendas", desc, total, hoje(), true, false);
    }

    public void marcarPago(long id) {
        ContentValues v = new ContentValues(); v.put("pago", 1);
        getWritableDatabase().update("lancamentos", v, "id=?", new String[]{String.valueOf(id)});
    }

    private double soma(String sql, String... args) {
        Cursor c = getReadableDatabase().rawQuery(sql, args);
        c.moveToFirst(); double v = c.isNull(0) ? 0 : c.getDouble(0); c.close(); return v;
    }
    public double receitasMes() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=1 AND data LIKE ?", mesAtual() + "%"); }
    public double despesasMes() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='despesa' AND pago=1 AND data LIKE ?", mesAtual() + "%"); }
    public double vendasHoje() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=1 AND data=?", hoje()); }
    public double aReceber() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=0"); }
    public double aPagar() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='despesa' AND pago=0"); }
    public double faturamentoAno() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND data LIKE ?", anoAtual() + "%"); }
}

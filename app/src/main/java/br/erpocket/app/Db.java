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
        public int estoqueMinimo = 5; // avisa quando chega aqui (v0.10)
        public boolean exemplo; public String tipo = "produto"; // produto | servico
        public boolean arquivado; // fora do catálogo, histórico preservado (v0.5)
        public double margem() { return preco > 0 ? (preco - custo) / preco * 100.0 : 0; }
        public boolean servico() { return "servico".equals(tipo); }
    }
    public static class Cliente {
        public long id; public String nome, telefone, documento; public boolean exemplo;
        public String email = "", endereco = "", observacoes = "";
    }
    public static class Fornecedor {
        public long id; public String nome, contato, documento; public boolean exemplo;
        public String chavePix = "";
    }
    /**
     * Cobrança/pagamento gerado ou direcionado pelo app (v0.7): Pix copia e
     * cola gerado aqui, Pix do fornecedor colado, ou linha digitável de
     * boleto. O dinheiro anda entre bancos; o Erpocket gera/direciona e
     * controla (aguardando -> confirmado pelo dono, com comprovante).
     */
    public static class Pagamento {
        public long id, lancamentoId, pedidoMarketId, clienteId;
        public String tipo = "";        // cobranca_pix | pagamento_pix | boleto
        public String codigo = "";      // copia e cola ou linha digitável
        public double valor;
        public String status = "aguardando"; // aguardando | confirmado | cancelado
        public String dataCriacao = "", dataConfirmacao = "";
        public String comprovanteNome = "", txid = "";
    }
    /** Etapa do fluxo de pagamento (v0.4): solicitacao -> nota -> verificacao -> liberacao -> concluido. */
    public static class EtapaHistorico {
        public long id, lancamentoId; public String etapa, data;
    }
    public static class Resgate {
        public long id, clienteId; public String data, descricao; public double valor;
    }
    /** Pedido vindo de marketplace (Mercado Livre/Shopee), importado manual ou, no futuro, via API. */
    public static class PedidoMarket {
        public long id, clienteId, lancamentoId; public String origem, codigo, clienteNome;
        public String itemNome, status, data; public int qtd; public double total, taxa;
        public boolean exemplo;
        /** Itens do pedido em JSON: [{nome,produto_id,qtd,preco}] (v0.5). */
        public String itensJson = "";
    }
    public static class Lancamento {
        public long id; public String tipo, categoria, descricao, data; public double valor;
        public boolean pago, exemplo; public long clienteId; public String vencimento;
        public long fornecedorId; public String etapa = "solicitacao";
        public String formaPagamento = "", anexoNome = "";
        /** Cobrança gerada por contrato recorrente (v0.10): vínculo + competência. */
        public long contratoId; public String competencia = "";
        /** Data em que o dinheiro entrou/saiu (baixa). O lucro do mês
         *  conta por ela: fiado de dezembro recebido em janeiro é de janeiro. */
        public String dataBaixa = "";
        /** Maquininha (v0.11): bruto/taxa da venda, parcela e origem. */
        public double valorBruto, taxaMaquininha;
        public int parcelas = 1, parcelaNumero = 1;
        public String maquininha = "", origemExterna = "";
    }
    /**
     * Contrato recorrente (v0.10): serviço/produto/revenda cobrado todo
     * mês ou toda semana do mesmo cliente. O valor é o preço combinado
     * com ESTE cliente (revendedor tem preço especial aqui, sem tabela
     * de preços); produtoId opcional vincula ao catálogo só para
     * mostrar preço de tabela × preço do contrato.
     */
    public static class Contrato {
        public long id, clienteId, produtoId;
        public String titulo = "", tipo = "servico"; // servico | produto | revenda
        public double valor;
        public String periodicidade = "mensal"; // mensal | semanal
        public int diaVencimento = 10; // mensal: dia do mês; semanal: 1=seg … 7=dom
        public String dataInicio = "", dataFim = ""; // dataFim vazio = sem fim
        public double reajustePct; // anual, 0 = sem reajuste
        public String status = "ativo"; // ativo | pausado | encerrado
        public String observacoes = "";
        /** Reativação após pausa: não gerar vencimentos antes desta data. */
        public String gerarAPartirDe = "";
        public boolean exemplo;
        public boolean ativo() { return "ativo".equals(status); }
    }
    public static class Pedido {
        public long id, produtoId, clienteId; public int qtd; public double total;
        public String data; public boolean exemplo;
        /** Agrupa itens da mesma compra (fidelidade conta 1 compra) (v0.5). */
        public String grupo = "";
    }
    /** Item de um pedido (marketplace/manual) para concluir gerando a venda. */
    public static class ItemPedido {
        public long produtoId; public String nome; public int qtd; public double preco;
    }

    /** Id do lançamento criado na última venda (para vincular pedido de marketplace). */
    public long ultimoLancamentoId = 0;

    public Db(Context ctx) { super(ctx, "erpocket.db", null, 9); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE produtos(id INTEGER PRIMARY KEY AUTOINCREMENT, nome TEXT, custo REAL, preco REAL, estoque INTEGER, exemplo INTEGER DEFAULT 0, tipo TEXT DEFAULT 'produto', arquivado INTEGER DEFAULT 0, estoque_minimo INTEGER DEFAULT 5)");
        db.execSQL("CREATE TABLE clientes(id INTEGER PRIMARY KEY AUTOINCREMENT, nome TEXT, telefone TEXT, documento TEXT, exemplo INTEGER DEFAULT 0, endereco TEXT DEFAULT '', observacoes TEXT DEFAULT '', email TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE lancamentos(id INTEGER PRIMARY KEY AUTOINCREMENT, tipo TEXT, categoria TEXT, descricao TEXT, valor REAL, data TEXT, pago INTEGER DEFAULT 1, exemplo INTEGER DEFAULT 0, cliente_id INTEGER DEFAULT 0, vencimento TEXT, fornecedor_id INTEGER DEFAULT 0, etapa TEXT DEFAULT 'solicitacao', forma_pagamento TEXT DEFAULT '', anexo_nome TEXT DEFAULT '', contrato_id INTEGER DEFAULT 0, competencia TEXT DEFAULT '', data_baixa TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE pedidos(id INTEGER PRIMARY KEY AUTOINCREMENT, produto_id INTEGER, cliente_id INTEGER, qtd INTEGER, total REAL, data TEXT, exemplo INTEGER DEFAULT 0, grupo TEXT DEFAULT '')");
        criarTabelasV3(db);
        criarTabelasV6(db);
        criarTabelasV8(db);
        criarTabelasV9(db);
        criarSync(db);
    }
    /** v0.11: maquininha — bruto/taxa/parcela/origem no lançamento. */
    private void criarTabelasV9(SQLiteDatabase db) {
        addColuna(db, "lancamentos", "valor_bruto", "REAL DEFAULT 0");
        addColuna(db, "lancamentos", "taxa_maquininha", "REAL DEFAULT 0");
        addColuna(db, "lancamentos", "parcelas", "INTEGER DEFAULT 1");
        addColuna(db, "lancamentos", "parcela_numero", "INTEGER DEFAULT 1");
        addColuna(db, "lancamentos", "maquininha", "TEXT DEFAULT ''");
        addColuna(db, "lancamentos", "origem_externa", "TEXT DEFAULT ''");
        // importação de extrato nunca duplica a mesma venda/parcela
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_lanc_origem_externa"
                + " ON lancamentos(origem_externa)"
                + " WHERE origem_externa IS NOT NULL AND origem_externa<>''");
    }
    private void criarTabelasV6(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS pagamentos(id INTEGER PRIMARY KEY AUTOINCREMENT, lancamento_id INTEGER DEFAULT 0, pedido_market_id INTEGER DEFAULT 0, cliente_id INTEGER DEFAULT 0, tipo TEXT DEFAULT '', codigo TEXT DEFAULT '', valor REAL DEFAULT 0, status TEXT DEFAULT 'aguardando', data_criacao TEXT DEFAULT '', data_confirmacao TEXT DEFAULT '', comprovante_nome TEXT DEFAULT '', txid TEXT DEFAULT '')");
    }
    /** v0.10: contratos recorrentes + vínculo contrato/competência no lançamento. */
    private void criarTabelasV8(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS contratos(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + " cliente_id INTEGER DEFAULT 0, produto_id INTEGER DEFAULT 0,"
                + " titulo TEXT DEFAULT '', tipo TEXT DEFAULT 'servico', valor REAL DEFAULT 0,"
                + " periodicidade TEXT DEFAULT 'mensal', dia_vencimento INTEGER DEFAULT 10,"
                + " data_inicio TEXT DEFAULT '', data_fim TEXT DEFAULT '',"
                + " reajuste_pct REAL DEFAULT 0, status TEXT DEFAULT 'ativo',"
                + " observacoes TEXT DEFAULT '', gerar_a_partir_de TEXT DEFAULT '',"
                + " exemplo INTEGER DEFAULT 0)");
        addColuna(db, "lancamentos", "contrato_id", "INTEGER DEFAULT 0");
        addColuna(db, "lancamentos", "competencia", "TEXT DEFAULT ''");
        addColuna(db, "lancamentos", "data_baixa", "TEXT DEFAULT ''");
        addColuna(db, "produtos", "estoque_minimo", "INTEGER DEFAULT 5");
        // histórico preservado: quem já estava pago entra com baixa na
        // data do lançamento (o mês do lucro não muda retroativamente)
        db.execSQL("UPDATE lancamentos SET data_baixa=data"
                + " WHERE pago=1 AND (data_baixa IS NULL OR data_baixa='')");
        // a mesma competência do mesmo contrato nunca entra duas vezes,
        // nem se a geração rodar em dois aparelhos ao mesmo tempo
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_lanc_contrato_competencia"
                + " ON lancamentos(contrato_id, competencia)"
                + " WHERE contrato_id>0 AND competencia<>''");
    }
    private void criarTabelasV3(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS fornecedores(id INTEGER PRIMARY KEY AUTOINCREMENT, nome TEXT, contato TEXT, documento TEXT, exemplo INTEGER DEFAULT 0, chave_pix TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE IF NOT EXISTS etapas_historico(id INTEGER PRIMARY KEY AUTOINCREMENT, lancamento_id INTEGER, etapa TEXT, data TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS fidelidade_resgates(id INTEGER PRIMARY KEY AUTOINCREMENT, cliente_id INTEGER, data TEXT, descricao TEXT, valor REAL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS pedidos_market(id INTEGER PRIMARY KEY AUTOINCREMENT, origem TEXT, codigo TEXT, cliente_nome TEXT, cliente_id INTEGER DEFAULT 0, item_nome TEXT, qtd INTEGER DEFAULT 1, total REAL, taxa REAL DEFAULT 0, status TEXT DEFAULT 'novo', data TEXT, lancamento_id INTEGER DEFAULT 0, exemplo INTEGER DEFAULT 0, itens TEXT DEFAULT '')");
    }

    /** Migrações só adicionam colunas/tabelas, nunca apagam dados. */
    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) {
        if (o < 2) {
            addColuna(db, "produtos", "tipo", "TEXT DEFAULT 'produto'");
            addColuna(db, "lancamentos", "cliente_id", "INTEGER DEFAULT 0");
            addColuna(db, "lancamentos", "vencimento", "TEXT");
        }
        if (o < 3) {
            addColuna(db, "clientes", "endereco", "TEXT DEFAULT ''");
            addColuna(db, "clientes", "observacoes", "TEXT DEFAULT ''");
            addColuna(db, "lancamentos", "fornecedor_id", "INTEGER DEFAULT 0");
            addColuna(db, "lancamentos", "etapa", "TEXT DEFAULT 'solicitacao'");
            addColuna(db, "lancamentos", "forma_pagamento", "TEXT DEFAULT ''");
            addColuna(db, "lancamentos", "anexo_nome", "TEXT DEFAULT ''");
            criarTabelasV3(db);
            // quem já estava pago entra como concluído no fluxo novo
            db.execSQL("UPDATE lancamentos SET etapa='concluido' WHERE pago=1");
        }
        if (o < 4) {
            // v0.5: arquivar item, itens do pedido, grupo de compra
            addColuna(db, "produtos", "arquivado", "INTEGER DEFAULT 0");
            addColuna(db, "pedidos_market", "itens", "TEXT DEFAULT ''");
            addColuna(db, "pedidos", "grupo", "TEXT DEFAULT ''");
        }
        if (o < 5) {
            // v0.6: e-mail do cliente
            addColuna(db, "clientes", "email", "TEXT DEFAULT ''");
        }
        if (o < 6) {
            // v0.7: pagamentos (Pix/boleto) + chave Pix do fornecedor
            addColuna(db, "fornecedores", "chave_pix", "TEXT DEFAULT ''");
            criarTabelasV6(db);
        }
        if (o < 8) {
            // v0.10: contratos recorrentes (só adiciona; sync ganha a
            // tabela nova com o mesmo padrão uuid/triggers)
            criarTabelasV8(db);
            criarSync(db);
        }
        if (o < 9) criarTabelasV9(db); // v0.11 maquininha (só adiciona)
    }

    /** Tabelas que sincronizam com a nuvem (v0.9). */
    public static final String[] TABELAS_SYNC = {"produtos", "clientes",
            "fornecedores", "contratos", "lancamentos", "pedidos", "pedidos_market",
            "etapas_historico", "fidelidade_resgates", "pagamentos"};

    /**
     * v0.9 sync: cada registro ganha uuid estável + sync_updated (epoch ms)
     * + sync_dirty. Triggers cuidam disso sozinhos em qualquer escrita do
     * app (nenhum fluxo antigo muda): insert ganha uuid, update local marca
     * dirty com relógio novo, delete vira tombstone pra propagar a exclusão.
     * A escrita do próprio sync sempre mexe em sync_updated, e é isso que
     * o trigger de update usa pra não se marcar dirty de novo.
     * Migração: registros existentes ganham uuid e dirty=1 (sobem no
     * primeiro sync; legacy_id = id local vai junto).
     */
    /**
     * Idempotente: pode rodar de novo numa migração posterior (v8) —
     * colunas existentes ficam, uuids existentes ficam, triggers são
     * recriados iguais e a tabela nova (contratos) entra no padrão.
     */
    private void criarSync(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_meta(chave TEXT PRIMARY KEY, valor TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_tombstones(tabela TEXT, uuid TEXT,"
                + " deleted_ms INTEGER, PRIMARY KEY(tabela, uuid))");
        String uuidExpr = "lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2)))"
                + " || '-4' || substr(lower(hex(randomblob(2))),2) || '-'"
                + " || substr('89ab', abs(random()) % 4 + 1, 1)"
                + " || substr(lower(hex(randomblob(2))),2) || '-' || lower(hex(randomblob(6)))";
        for (String t : TABELAS_SYNC) {
            addColuna(db, t, "uuid", "TEXT");
            addColuna(db, t, "sync_updated", "INTEGER DEFAULT 0");
            addColuna(db, t, "sync_dirty", "INTEGER DEFAULT 1");
            db.execSQL("UPDATE " + t + " SET uuid=(" + uuidExpr + ") WHERE uuid IS NULL OR uuid=''");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_" + t + "_uuid ON " + t + "(uuid)");
            db.execSQL("DROP TRIGGER IF EXISTS trg_" + t + "_sync_ins");
            db.execSQL("CREATE TRIGGER trg_" + t + "_sync_ins AFTER INSERT ON " + t
                    + " WHEN NEW.uuid IS NULL OR NEW.uuid='' BEGIN"
                    + " UPDATE " + t + " SET uuid=(" + uuidExpr + "),"
                    + " sync_updated=CASE WHEN NEW.sync_updated>0 THEN NEW.sync_updated"
                    + " ELSE CAST(strftime('%s','now') AS INTEGER)*1000 END,"
                    + " sync_dirty=CASE WHEN NEW.sync_updated>0 THEN NEW.sync_dirty ELSE 1 END"
                    + " WHERE id=NEW.id; END");
            db.execSQL("DROP TRIGGER IF EXISTS trg_" + t + "_sync_upd");
            db.execSQL("CREATE TRIGGER trg_" + t + "_sync_upd AFTER UPDATE ON " + t
                    + " WHEN NEW.sync_updated = OLD.sync_updated"
                    + " AND NEW.sync_dirty = OLD.sync_dirty BEGIN"
                    + " UPDATE " + t + " SET"
                    + " sync_updated=CAST(strftime('%s','now') AS INTEGER)*1000,"
                    + " sync_dirty=1 WHERE id=NEW.id; END");
            db.execSQL("DROP TRIGGER IF EXISTS trg_" + t + "_sync_del");
            db.execSQL("CREATE TRIGGER trg_" + t + "_sync_del AFTER DELETE ON " + t
                    + " WHEN OLD.uuid IS NOT NULL AND OLD.uuid<>''"
                    + " AND COALESCE((SELECT valor FROM sync_meta WHERE chave='suprimir'),'')<>'1'"
                    + " BEGIN INSERT OR REPLACE INTO sync_tombstones(tabela, uuid, deleted_ms)"
                    + " VALUES('" + t + "', OLD.uuid,"
                    + " CAST(strftime('%s','now') AS INTEGER)*1000); END");
        }
    }

    public String syncMeta(String chave) {
        try {
            Cursor c = getReadableDatabase().rawQuery(
                    "SELECT valor FROM sync_meta WHERE chave=?", new String[]{chave});
            String v = c.moveToFirst() ? c.getString(0) : "";
            c.close();
            return v == null ? "" : v;
        } catch (Exception e) { return ""; }
    }
    public void syncMeta(String chave, String valor) {
        ContentValues v = new ContentValues();
        v.put("chave", chave); v.put("valor", valor);
        getWritableDatabase().insertWithOnConflict("sync_meta", null, v,
                SQLiteDatabase.CONFLICT_REPLACE);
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
        ContentValues em = new ContentValues();
        em.put("email", "maria@exemplo.com");
        db.update("clientes", em, "id=?", new String[]{String.valueOf(maria)});
        addLanc(db, "receita", "Vendas", "Venda camiseta", 79.80, diasAtras(2), true, 0, null, true);
        addLanc(db, "receita", "Vendas", "Venda caneca", 24.90, hoje(), true, 0, null, true);
        addLanc(db, "despesa", "Fornecedor", "Compra de camisetas", 180.0, diasAtras(5), true, 0, null, true);
        addLanc(db, "despesa", "Transporte", "Entregas da semana", 35.0, hoje(), false, 0, deslocarDias(hoje(), 3), true);
        addLanc(db, "receita", "Vendas", "Encomenda boné (a receber)", 69.80, hoje(), false, maria, hoje(), true);
        // contrato recorrente de exemplo: cobrança nasce sozinha perto do vencimento
        ContentValues ct = new ContentValues();
        ct.put("cliente_id", maria); ct.put("produto_id", 0);
        ct.put("titulo", "Manutenção mensal (exemplo)");
        ct.put("tipo", "servico"); ct.put("valor", 99.90);
        ct.put("periodicidade", "mensal");
        ct.put("dia_vencimento",
                Integer.parseInt(deslocarDias(hoje(), 7).substring(8, 10)));
        ct.put("data_inicio", hoje()); ct.put("data_fim", "");
        ct.put("reajuste_pct", 0); ct.put("status", "ativo");
        ct.put("observacoes", "Exemplo: apague os dados de exemplo quando quiser.");
        ct.put("gerar_a_partir_de", ""); ct.put("exemplo", 1);
        db.insert("contratos", null, ct);
    }

    public void apagarExemplos() {
        SQLiteDatabase db = getWritableDatabase();
        // histórico do usuário vinculado a exemplo fica, só perde o vínculo
        db.execSQL("UPDATE lancamentos SET cliente_id=0 WHERE exemplo=0 AND cliente_id IN"
                + " (SELECT id FROM clientes WHERE exemplo=1)");
        db.execSQL("UPDATE pedidos SET cliente_id=0 WHERE exemplo=0 AND cliente_id IN"
                + " (SELECT id FROM clientes WHERE exemplo=1)");
        db.execSQL("UPDATE pedidos SET produto_id=0 WHERE exemplo=0 AND produto_id IN"
                + " (SELECT id FROM produtos WHERE exemplo=1)");
        db.execSQL("DELETE FROM fidelidade_resgates WHERE cliente_id IN"
                + " (SELECT id FROM clientes WHERE exemplo=1)");
        db.execSQL("DELETE FROM pagamentos WHERE lancamento_id IN"
                + " (SELECT id FROM lancamentos WHERE exemplo=1)");
        db.execSQL("UPDATE lancamentos SET contrato_id=0, competencia=''"
                + " WHERE exemplo=0 AND contrato_id IN"
                + " (SELECT id FROM contratos WHERE exemplo=1)");
        db.execSQL("UPDATE contratos SET cliente_id=0 WHERE exemplo=0 AND cliente_id IN"
                + " (SELECT id FROM clientes WHERE exemplo=1)");
        db.execSQL("UPDATE contratos SET produto_id=0 WHERE exemplo=0 AND produto_id IN"
                + " (SELECT id FROM produtos WHERE exemplo=1)");
        db.delete("contratos", "exemplo=1", null);
        db.delete("produtos", "exemplo=1", null);
        db.delete("clientes", "exemplo=1", null);
        db.delete("lancamentos", "exemplo=1", null);
        db.delete("pedidos", "exemplo=1", null);
        db.delete("fornecedores", "exemplo=1", null);
        db.delete("pedidos_market", "exemplo=1", null);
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
        v.put("etapa", pago ? "concluido" : "solicitacao");
        v.put("data_baixa", pago ? data : "");
        long id = db.insert("lancamentos", null, v);
        registrarEtapa(db, id, pago ? "concluido" : "solicitacao");
        return id;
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
            int ai = c.getColumnIndex("arquivado");
            if (ai >= 0 && !c.isNull(ai)) p.arquivado = c.getInt(ai) == 1;
            int emi = c.getColumnIndex("estoque_minimo");
            if (emi >= 0 && !c.isNull(emi)) p.estoqueMinimo = c.getInt(emi);
            out.add(p);
        }
        c.close(); return out;
    }
    /** Só itens ativos (arquivados ficam fora de catálogo/venda/avisos). */
    public List<Produto> produtosAtivos() {
        List<Produto> out = new ArrayList<>();
        for (Produto p : produtos()) if (!p.arquivado) out.add(p);
        return out;
    }
    public Produto produtoPorNome(String nome) {
        for (Produto p : produtosAtivos())
            if (p.nome != null && p.nome.trim().equalsIgnoreCase(nome.trim())) return p;
        return null;
    }
    /** Inclui arquivados (lançamento com nome de item arquivado reativa em vez de duplicar). */
    public Produto produtoPorNomeQualquer(String nome) {
        for (Produto p : produtos())
            if (p.nome != null && p.nome.trim().equalsIgnoreCase(nome.trim())) return p;
        return null;
    }
    public List<Cliente> clientes() {
        List<Cliente> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("clientes", null, null, null, null, null, "nome");
        while (c.moveToNext()) {
            Cliente cl = new Cliente();
            cl.id = c.getLong(c.getColumnIndexOrThrow("id"));
            cl.nome = c.getString(c.getColumnIndexOrThrow("nome"));
            cl.telefone = c.getString(c.getColumnIndexOrThrow("telefone"));
            cl.documento = c.getString(c.getColumnIndexOrThrow("documento"));
            cl.exemplo = c.getInt(c.getColumnIndexOrThrow("exemplo")) == 1;
            int ei = c.getColumnIndex("endereco");
            if (ei >= 0 && !c.isNull(ei)) cl.endereco = c.getString(ei);
            int oi = c.getColumnIndex("observacoes");
            if (oi >= 0 && !c.isNull(oi)) cl.observacoes = c.getString(oi);
            int emi = c.getColumnIndex("email");
            if (emi >= 0 && !c.isNull(emi)) cl.email = c.getString(emi);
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
            int fi = c.getColumnIndex("fornecedor_id");
            if (fi >= 0 && !c.isNull(fi)) l.fornecedorId = c.getLong(fi);
            int et = c.getColumnIndex("etapa");
            if (et >= 0 && !c.isNull(et) && !c.getString(et).isEmpty()) l.etapa = c.getString(et);
            int fp = c.getColumnIndex("forma_pagamento");
            if (fp >= 0 && !c.isNull(fp)) l.formaPagamento = c.getString(fp);
            int an = c.getColumnIndex("anexo_nome");
            if (an >= 0 && !c.isNull(an)) l.anexoNome = c.getString(an);
            int cti = c.getColumnIndex("contrato_id");
            if (cti >= 0 && !c.isNull(cti)) l.contratoId = c.getLong(cti);
            int cpi = c.getColumnIndex("competencia");
            if (cpi >= 0 && !c.isNull(cpi)) l.competencia = c.getString(cpi);
            int dbi = c.getColumnIndex("data_baixa");
            if (dbi >= 0 && !c.isNull(dbi)) l.dataBaixa = c.getString(dbi);
            int vbi = c.getColumnIndex("valor_bruto");
            if (vbi >= 0 && !c.isNull(vbi)) l.valorBruto = c.getDouble(vbi);
            int tmi = c.getColumnIndex("taxa_maquininha");
            if (tmi >= 0 && !c.isNull(tmi)) l.taxaMaquininha = c.getDouble(tmi);
            int pai = c.getColumnIndex("parcelas");
            if (pai >= 0 && !c.isNull(pai)) l.parcelas = Math.max(1, c.getInt(pai));
            int pni = c.getColumnIndex("parcela_numero");
            if (pni >= 0 && !c.isNull(pni)) l.parcelaNumero = Math.max(1, c.getInt(pni));
            int mqi = c.getColumnIndex("maquininha");
            if (mqi >= 0 && !c.isNull(mqi)) l.maquininha = c.getString(mqi);
            int oei = c.getColumnIndex("origem_externa");
            if (oei >= 0 && !c.isNull(oei)) l.origemExterna = c.getString(oei);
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
            int gi = c.getColumnIndex("grupo");
            if (gi >= 0 && !c.isNull(gi)) p.grupo = c.getString(gi);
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
        substituirTudo(produtos, clientes, lancamentos, pedidos,
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    }
    public void substituirTudo(List<Produto> produtos, List<Cliente> clientes,
                               List<Lancamento> lancamentos, List<Pedido> pedidos,
                               List<Fornecedor> fornecedores, List<EtapaHistorico> historico,
                               List<Resgate> resgates, List<PedidoMarket> pedidosMarket) {
        substituirTudo(produtos, clientes, lancamentos, pedidos, fornecedores,
                historico, resgates, pedidosMarket, new ArrayList<>());
    }
    public void substituirTudo(List<Produto> produtos, List<Cliente> clientes,
                               List<Lancamento> lancamentos, List<Pedido> pedidos,
                               List<Fornecedor> fornecedores, List<EtapaHistorico> historico,
                               List<Resgate> resgates, List<PedidoMarket> pedidosMarket,
                               List<Pagamento> pagamentos) {
        substituirTudo(produtos, clientes, lancamentos, pedidos, fornecedores,
                historico, resgates, pedidosMarket, pagamentos, new ArrayList<>());
    }
    public void substituirTudo(List<Produto> produtos, List<Cliente> clientes,
                               List<Lancamento> lancamentos, List<Pedido> pedidos,
                               List<Fornecedor> fornecedores, List<EtapaHistorico> historico,
                               List<Resgate> resgates, List<PedidoMarket> pedidosMarket,
                               List<Pagamento> pagamentos, List<Contrato> contratos) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            // importação substitui tudo: sem tombstones dos deletes locais;
            // o próximo sync apaga da nuvem o que não veio no backup
            ContentValues sup = new ContentValues();
            sup.put("chave", "suprimir"); sup.put("valor", "1");
            db.insertWithOnConflict("sync_meta", null, sup,
                    SQLiteDatabase.CONFLICT_REPLACE);
            db.delete("pagamentos", null, null);
            db.delete("contratos", null, null);
            db.delete("pedidos_market", null, null);
            db.delete("fidelidade_resgates", null, null);
            db.delete("etapas_historico", null, null);
            db.delete("pedidos", null, null);
            db.delete("lancamentos", null, null);
            db.delete("clientes", null, null);
            db.delete("fornecedores", null, null);
            db.delete("produtos", null, null);
            for (Produto p : produtos) {
                ContentValues v = new ContentValues();
                if (p.id > 0) v.put("id", p.id);
                v.put("nome", p.nome); v.put("custo", p.custo); v.put("preco", p.preco);
                v.put("estoque", p.estoque); v.put("tipo", p.tipo);
                v.put("estoque_minimo", p.estoqueMinimo);
                v.put("arquivado", p.arquivado ? 1 : 0);
                v.put("exemplo", p.exemplo ? 1 : 0);
                if (db.insertOrThrow("produtos", null, v) < 0)
                    throw new IllegalStateException("produto");
            }
            for (Cliente cl : clientes) {
                ContentValues v = new ContentValues();
                if (cl.id > 0) v.put("id", cl.id);
                v.put("nome", cl.nome); v.put("telefone", cl.telefone);
                v.put("documento", cl.documento); v.put("exemplo", cl.exemplo ? 1 : 0);
                v.put("email", cl.email == null ? "" : cl.email);
                v.put("endereco", cl.endereco == null ? "" : cl.endereco);
                v.put("observacoes", cl.observacoes == null ? "" : cl.observacoes);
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
                v.put("fornecedor_id", l.fornecedorId);
                v.put("etapa", l.etapa == null || l.etapa.isEmpty()
                        ? (l.pago ? "concluido" : "solicitacao") : l.etapa);
                v.put("forma_pagamento", l.formaPagamento == null ? "" : l.formaPagamento);
                v.put("anexo_nome", l.anexoNome == null ? "" : l.anexoNome);
                v.put("contrato_id", l.contratoId);
                v.put("competencia", l.competencia == null ? "" : l.competencia);
                v.put("data_baixa", l.dataBaixa == null ? "" : l.dataBaixa);
                v.put("valor_bruto", l.valorBruto);
                v.put("taxa_maquininha", l.taxaMaquininha);
                v.put("parcelas", Math.max(1, l.parcelas));
                v.put("parcela_numero", Math.max(1, l.parcelaNumero));
                v.put("maquininha", l.maquininha == null ? "" : l.maquininha);
                v.put("origem_externa", l.origemExterna == null ? "" : l.origemExterna);
                db.insertOrThrow("lancamentos", null, v);
            }
            for (Pedido p : pedidos) {
                ContentValues v = new ContentValues();
                if (p.id > 0) v.put("id", p.id);
                v.put("produto_id", p.produtoId); v.put("cliente_id", p.clienteId);
                v.put("qtd", p.qtd); v.put("total", p.total); v.put("data", p.data);
                v.put("grupo", p.grupo == null ? "" : p.grupo);
                v.put("exemplo", p.exemplo ? 1 : 0);
                db.insertOrThrow("pedidos", null, v);
            }
            for (Fornecedor f : fornecedores) {
                ContentValues v = new ContentValues();
                if (f.id > 0) v.put("id", f.id);
                v.put("nome", f.nome); v.put("contato", f.contato);
                v.put("documento", f.documento); v.put("exemplo", f.exemplo ? 1 : 0);
                v.put("chave_pix", f.chavePix == null ? "" : f.chavePix);
                db.insertOrThrow("fornecedores", null, v);
            }
            for (EtapaHistorico h : historico) {
                ContentValues v = new ContentValues();
                if (h.id > 0) v.put("id", h.id);
                v.put("lancamento_id", h.lancamentoId);
                v.put("etapa", h.etapa); v.put("data", h.data);
                db.insertOrThrow("etapas_historico", null, v);
            }
            for (Resgate r : resgates) {
                ContentValues v = new ContentValues();
                if (r.id > 0) v.put("id", r.id);
                v.put("cliente_id", r.clienteId); v.put("data", r.data);
                v.put("descricao", r.descricao); v.put("valor", r.valor);
                db.insertOrThrow("fidelidade_resgates", null, v);
            }
            for (PedidoMarket pm : pedidosMarket) {
                ContentValues v = new ContentValues();
                if (pm.id > 0) v.put("id", pm.id);
                v.put("origem", pm.origem); v.put("codigo", pm.codigo);
                v.put("cliente_nome", pm.clienteNome); v.put("cliente_id", pm.clienteId);
                v.put("item_nome", pm.itemNome); v.put("qtd", pm.qtd);
                v.put("total", pm.total); v.put("taxa", pm.taxa);
                v.put("status", pm.status); v.put("data", pm.data);
                v.put("lancamento_id", pm.lancamentoId);
                v.put("itens", pm.itensJson == null ? "" : pm.itensJson);
                v.put("exemplo", pm.exemplo ? 1 : 0);
                db.insertOrThrow("pedidos_market", null, v);
            }
            for (Pagamento pg : pagamentos) {
                ContentValues v = new ContentValues();
                if (pg.id > 0) v.put("id", pg.id);
                v.put("lancamento_id", pg.lancamentoId);
                v.put("pedido_market_id", pg.pedidoMarketId);
                v.put("cliente_id", pg.clienteId);
                v.put("tipo", pg.tipo == null ? "" : pg.tipo);
                v.put("codigo", pg.codigo == null ? "" : pg.codigo);
                v.put("valor", pg.valor);
                v.put("status", pg.status == null ? "aguardando" : pg.status);
                v.put("data_criacao", pg.dataCriacao == null ? "" : pg.dataCriacao);
                v.put("data_confirmacao", pg.dataConfirmacao == null ? "" : pg.dataConfirmacao);
                v.put("comprovante_nome", pg.comprovanteNome == null ? "" : pg.comprovanteNome);
                v.put("txid", pg.txid == null ? "" : pg.txid);
                db.insertOrThrow("pagamentos", null, v);
            }
            for (Contrato ct : contratos) {
                ContentValues v = new ContentValues();
                if (ct.id > 0) v.put("id", ct.id);
                v.put("cliente_id", ct.clienteId); v.put("produto_id", ct.produtoId);
                v.put("titulo", ct.titulo == null ? "" : ct.titulo);
                v.put("tipo", ct.tipo == null ? "servico" : ct.tipo);
                v.put("valor", ct.valor);
                v.put("periodicidade", ct.periodicidade == null ? "mensal" : ct.periodicidade);
                v.put("dia_vencimento", ct.diaVencimento);
                v.put("data_inicio", ct.dataInicio == null ? "" : ct.dataInicio);
                v.put("data_fim", ct.dataFim == null ? "" : ct.dataFim);
                v.put("reajuste_pct", ct.reajustePct);
                v.put("status", ct.status == null ? "ativo" : ct.status);
                v.put("observacoes", ct.observacoes == null ? "" : ct.observacoes);
                v.put("gerar_a_partir_de", ct.gerarAPartirDe == null ? "" : ct.gerarAPartirDe);
                v.put("exemplo", ct.exemplo ? 1 : 0);
                db.insertOrThrow("contratos", null, v);
            }
            ContentValues sup2 = new ContentValues();
            sup2.put("chave", "suprimir"); sup2.put("valor", "");
            db.insertWithOnConflict("sync_meta", null, sup2,
                    SQLiteDatabase.CONFLICT_REPLACE);
            ContentValues sub = new ContentValues();
            sub.put("chave", "substituir_nuvem"); sub.put("valor", "1");
            db.insertWithOnConflict("sync_meta", null, sub,
                    SQLiteDatabase.CONFLICT_REPLACE);
            db.delete("sync_tombstones", null, null);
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
        return vender(p, qtd, cliente, pago, forma, taxaPct, 0, null);
    }
    /** descontoPct = benefício de fidelidade; brinde != null registra o resgate do brinde. */
    public double vender(Produto p, int qtd, Cliente cliente, boolean pago, String forma,
                         double taxaPct, double descontoPct, String brinde) {
        SQLiteDatabase db = getWritableDatabase();
        double totalBruto = p.preco * qtd;
        double total = totalBruto * (1 - descontoPct / 100.0);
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
                + (pago ? " • " + forma : " • fiado")
                + (descontoPct > 0 ? " • fidelidade −" + (int) descontoPct + "%" : "")
                + (brinde != null ? " • brinde: " + brinde : "");
        long lancId = addLanc(db, "receita", "Vendas", desc, pago ? liquido : total, hoje(), pago,
                cliente == null ? 0 : cliente.id, pago ? null : deslocarDias(hoje(), 7), false);
        if (cliente != null && (descontoPct > 0 || brinde != null)) {
            ContentValues r = new ContentValues();
            r.put("cliente_id", cliente.id); r.put("data", hoje());
            r.put("descricao", brinde != null ? "Brinde: " + brinde
                    : "Desconto de fidelidade de " + (int) descontoPct + "%");
            r.put("valor", totalBruto - total);
            db.insert("fidelidade_resgates", null, r);
        }
        ultimoLancamentoId = lancId;
        return pago ? liquido : total;
    }


    // ---------- v0.11: maquininha de cartão ----------
    /**
     * Venda no cartão (débito/crédito/parcelado): baixa estoque, grava o
     * pedido e cria 1 conta a receber por parcela, pelo líquido (bruto
     * menos a taxa configurada), com vencimento na data prevista de
     * recebimento. Prazo 0 (antecipado) entra já recebido. A baixa das
     * parcelas futuras é automática na data (baixarMaquininhaVencidas).
     * Retorna o líquido total.
     */
    public double venderCartao(Produto p, int qtd, Cliente cliente,
                               Maquininha.Config cfg, String modalidade,
                               int parcelas, double descontoPct, String brinde) {
        SQLiteDatabase db = getWritableDatabase();
        double totalBruto = p.preco * qtd;
        double total = totalBruto * (1 - descontoPct / 100.0);
        if (!p.servico()) {
            ContentValues v = new ContentValues();
            v.put("estoque", Math.max(0, p.estoque - qtd));
            db.update("produtos", v, "id=?", new String[]{String.valueOf(p.id)});
        }
        ContentValues ped = new ContentValues();
        ped.put("produto_id", p.id);
        ped.put("cliente_id", cliente == null ? 0 : cliente.id);
        ped.put("qtd", qtd); ped.put("total", total); ped.put("data", hoje());
        ped.put("exemplo", 0);
        db.insert("pedidos", null, ped);
        String forma = Maquininha.rotuloForma(modalidade, parcelas);
        String desc = "Venda: " + qtd + "x " + p.nome
                + (cliente == null ? "" : " (" + cliente.nome + ")")
                + " • " + forma
                + (cfg.nome == null || cfg.nome.isEmpty() ? "" : " (" + cfg.nome + ")")
                + (descontoPct > 0 ? " • fidelidade −" + (int) descontoPct + "%" : "")
                + (brinde != null ? " • brinde: " + brinde : "");
        double liquido = gravarRecebiveisCartao(db, desc, total, cfg, modalidade,
                parcelas, hoje(), cliente == null ? 0 : cliente.id, "");
        if (cliente != null && (descontoPct > 0 || brinde != null)) {
            ContentValues r = new ContentValues();
            r.put("cliente_id", cliente.id); r.put("data", hoje());
            r.put("descricao", brinde != null ? "Brinde: " + brinde
                    : "Desconto de fidelidade de " + (int) descontoPct + "%");
            r.put("valor", totalBruto - total);
            db.insert("fidelidade_resgates", null, r);
        }
        return liquido;
    }

    /**
     * Grava os recebíveis de uma venda no cartão. Cada parcela: valor =
     * líquido da parcela, vencimento = data prevista; já vencida na
     * criação (prazo 0 ou extrato antigo) entra recebida naquela data.
     */
    private double gravarRecebiveisCartao(SQLiteDatabase db, String desc,
                                         double bruto, Maquininha.Config cfg,
                                         String modalidade, int parcelas,
                                         String dataVenda, long clienteId,
                                         String origemExternaBase) {
        java.util.List<Maquininha.Parcela> agenda =
                Maquininha.agenda(bruto, cfg, modalidade, parcelas, dataVenda);
        double taxaPct = cfg.taxaPara(modalidade, agenda.size());
        double liquidoTotal = 0;
        for (Maquininha.Parcela par : agenda) {
            boolean recebido = par.vencimento.compareTo(hoje()) <= 0;
            String d = desc + (par.total > 1
                    ? " • parcela " + par.numero + "/" + par.total : "");
            long id = addLanc(db, "receita", "Vendas", d, par.valor, dataVenda,
                    recebido, clienteId, recebido ? null : par.vencimento, false);
            ContentValues v = new ContentValues();
            v.put("forma_pagamento", Maquininha.rotuloForma(modalidade, par.total));
            v.put("valor_bruto", Maquininha.arredondar(bruto / par.total));
            v.put("taxa_maquininha",
                    Maquininha.arredondar(bruto * taxaPct / 100.0 / par.total));
            v.put("parcelas", par.total);
            v.put("parcela_numero", par.numero);
            v.put("maquininha", cfg.nome == null ? "" : cfg.nome);
            if (origemExternaBase != null && !origemExternaBase.isEmpty())
                v.put("origem_externa", origemExternaBase + ":" + par.numero);
            if (recebido) v.put("data_baixa", par.vencimento);
            else v.put("vencimento", par.vencimento);
            db.update("lancamentos", v, "id=?", new String[]{String.valueOf(id)});
            if (ultimoLancamentoId == 0 || par.numero == 1) ultimoLancamentoId = id;
            liquidoTotal += par.valor;
        }
        return Maquininha.arredondar(liquidoTotal);
    }

    /** Resultado da importação de extrato da maquininha. */
    public static class ImportacaoExtrato {
        public int importadas, duplicadas, ignoradas;
        public double totalLiquido;
    }

    /**
     * Importa linhas do extrato CSV: cada venda vira recebível(is) pelo
     * líquido do próprio extrato (taxa real, não a configurada), com a
     * data de recebimento do arquivo quando ela vem; sem ela, usa o
     * prazo configurado. Dedup por hash (origem_externa único): importar
     * o mesmo arquivo de novo não duplica nada.
     */
    public ImportacaoExtrato importarExtratoMaquininha(
            java.util.List<Maquininha.LinhaExtrato> linhas, String nomeMaquininha,
            Maquininha.Config cfg) {
        ImportacaoExtrato r = new ImportacaoExtrato();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Maquininha.LinhaExtrato le : linhas) {
                // linha de 1 parcela específica ou venda toda parcelada
                int totalParcelas = le.parcelaNumero > 0 ? le.parcelas : le.parcelas;
                String chave = le.hash + ":" + Math.max(1, le.parcelaNumero);
                if (conta("SELECT COUNT(*) FROM lancamentos WHERE origem_externa=?",
                        chave) > 0) {
                    r.duplicadas++;
                    continue;
                }
                Maquininha.Config c = new Maquininha.Config();
                c.nome = nomeMaquininha;
                c.intervaloParcelas = cfg.intervaloParcelas;
                // taxa real do extrato, não a do cadastro
                double taxaPct = le.bruto > 0
                        ? (le.bruto - le.liquido) / le.bruto * 100.0 : 0;
                if (le.parcelaNumero > 0) {
                    // o líquido da linha já é o da parcela
                    c.taxaDebito = c.taxaCredito = c.taxaParcelado = taxaPct;
                    c.taxaPorParcela = 0;
                    String venc = !le.dataRecebimento.isEmpty()
                            ? le.dataRecebimento
                            : Maquininha.deslocarDias(le.data,
                                    cfg.prazoPara(le.modalidade, totalParcelas)
                                    + (le.parcelaNumero - 1) * cfg.intervaloParcelas);
                    boolean recebido = venc.compareTo(hoje()) <= 0;
                    String desc = le.descricao + " • "
                            + Maquininha.rotuloForma(le.modalidade, totalParcelas)
                            + " • parcela " + le.parcelaNumero + "/" + totalParcelas
                            + (nomeMaquininha.isEmpty() ? "" : " (" + nomeMaquininha + ")");
                    long id = addLanc(db, "receita", "Vendas", desc, le.liquido,
                            le.data, recebido, 0, recebido ? null : venc, false);
                    ContentValues v = new ContentValues();
                    v.put("forma_pagamento",
                            Maquininha.rotuloForma(le.modalidade, totalParcelas));
                    v.put("valor_bruto", le.bruto);
                    v.put("taxa_maquininha", le.taxaValor);
                    v.put("parcelas", totalParcelas);
                    v.put("parcela_numero", le.parcelaNumero);
                    v.put("maquininha", nomeMaquininha);
                    v.put("origem_externa", chave);
                    v.put("vencimento", venc);
                    if (recebido) v.put("data_baixa", venc);
                    db.update("lancamentos", v, "id=?",
                            new String[]{String.valueOf(id)});
                    r.totalLiquido += le.liquido;
                } else {
                    // venda toda: agenda pelas parcelas, líquido do extrato
                    double taxaTotalPct = totalParcelas > 1
                            ? taxaPct : taxaPct;
                    c.taxaDebito = c.taxaCredito = c.taxaParcelado = taxaTotalPct;
                    c.taxaPorParcela = 0;
                    c.prazoDebito = cfg.prazoDebito;
                    c.prazoCredito = cfg.prazoCredito;
                    c.prazoPrimeiraParcela = cfg.prazoPrimeiraParcela;
                    if (!le.dataRecebimento.isEmpty()) {
                        int prazo = diasEntre(le.data, le.dataRecebimento);
                        c.prazoDebito = c.prazoCredito = c.prazoPrimeiraParcela =
                                Math.max(0, prazo);
                    }
                    String desc = le.descricao + " • "
                            + Maquininha.rotuloForma(le.modalidade, totalParcelas)
                            + (nomeMaquininha.isEmpty() ? "" : " (" + nomeMaquininha + ")");
                    // gravarRecebiveisCartao usa hash:numero; aqui a chave
                    // de dedup é hash:1..N — mesma convenção
                    r.totalLiquido += gravarRecebiveisCartao(db, desc, le.bruto, c,
                            le.modalidade, totalParcelas, le.data, 0, le.hash);
                }
                r.importadas++;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        r.totalLiquido = Maquininha.arredondar(r.totalLiquido);
        return r;
    }

    /**
     * Baixa automática da maquininha: parcela cuja data prevista chegou
     * entra como recebida NAQUELA data (o lucro conta no mês certo,
     * mesmo se o app só abrir dias depois). Retorna quantas baixou.
     */
    public int baixarMaquininhaVencidas() {
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.rawQuery("SELECT id, vencimento FROM lancamentos"
                + " WHERE tipo='receita' AND pago=0 AND exemplo=0"
                + " AND forma_pagamento LIKE 'Cartão%'"
                + " AND vencimento IS NOT NULL AND vencimento<>''"
                + " AND vencimento<=?", new String[]{hoje()});
        java.util.List<Object[]> vencidas = new ArrayList<>();
        while (c.moveToNext()) vencidas.add(new Object[]{c.getLong(0), c.getString(1)});
        c.close();
        for (Object[] par : vencidas) {
            ContentValues v = new ContentValues();
            v.put("pago", 1); v.put("etapa", "concluido");
            v.put("data_baixa", (String) par[1]);
            db.update("lancamentos", v, "id=?",
                    new String[]{String.valueOf(par[0])});
            registrarEtapa(db, (Long) par[0], "concluido");
        }
        return vencidas.size();
    }

    /** Taxas de maquininha já descontadas das vendas recebidas do período. */
    public double taxasMaquininhaPeriodo(String inicio, String fim) {
        return soma("SELECT SUM(taxa_maquininha) FROM lancamentos"
                + " WHERE tipo='receita' AND pago=1 AND taxa_maquininha>0 AND "
                + DATA_CAIXA + ">=? AND " + DATA_CAIXA + "<=?", inicio, fim);
    }

    public void marcarPago(long id) {
        ContentValues v = new ContentValues(); v.put("pago", 1); v.put("etapa", "concluido");
        v.put("data_baixa", hoje());
        getWritableDatabase().update("lancamentos", v, "id=?", new String[]{String.valueOf(id)});
        registrarEtapa(getWritableDatabase(), id, "concluido");
    }
    /** Dar baixa: marca como recebidos todos os lançamentos em aberto do cliente. */
    public void darBaixaCliente(long clienteId) {
        ContentValues v = new ContentValues(); v.put("pago", 1); v.put("etapa", "concluido");
        v.put("data_baixa", hoje());
        getWritableDatabase().update("lancamentos", v,
                "cliente_id=? AND tipo='receita' AND pago=0", new String[]{String.valueOf(clienteId)});
    }
    /**
     * Baixa do cliente limitada ao valor da cobrança (v0.8.1): baixa os
     * lançamentos em aberto mais antigos, inteiros, até somar no máximo
     * valorMaximo. Fiado criado depois da cobrança não entra se os mais
     * antigos já preenchem o valor; lançamento que estouraria o teto
     * fica em aberto. Retorna quanto foi baixado.
     */
    public double darBaixaClienteAteValor(long clienteId, double valorMaximo) {
        List<Lancamento> abertos = new ArrayList<>();
        for (Lancamento l : lancamentos())
            if (l.clienteId == clienteId && "receita".equals(l.tipo) && !l.pago)
                abertos.add(l);
        abertos.sort((a, b) -> Long.compare(a.id, b.id)); // mais antigos primeiro
        double baixado = 0;
        for (Lancamento l : abertos) {
            if (baixado + l.valor > valorMaximo + 0.005) break;
            avancarEtapa(l.id, "concluido");
            baixado += l.valor;
        }
        return baixado;
    }
    public void darBaixaSemCliente() {
        ContentValues v = new ContentValues(); v.put("pago", 1); v.put("etapa", "concluido");
        v.put("data_baixa", hoje());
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
    /** Data que conta pro caixa: a da baixa (fallback: a do lançamento). */
    private static final String DATA_CAIXA = "COALESCE(NULLIF(data_baixa,''), data)";
    public double receitasMes() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=1 AND " + DATA_CAIXA + " LIKE ?", mesAtual() + "%"); }
    public double despesasMes() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='despesa' AND pago=1 AND " + DATA_CAIXA + " LIKE ?", mesAtual() + "%"); }
    public double vendasHoje() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=1 AND " + DATA_CAIXA + "=?", hoje()); }
    /** DAS já pago neste mês (categoria Impostos/DAS), pra reserva do MEI. */
    public double dasPagoMes() {
        return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='despesa'"
                + " AND pago=1 AND categoria='Impostos/DAS' AND " + DATA_CAIXA
                + " LIKE ?", mesAtual() + "%");
    }
    /** Taxas de marketplace já descontadas das vendas concluídas do período. */
    public double taxasMarketplacePeriodo(String inicio, String fim) {
        return soma("SELECT SUM(pm.taxa) FROM pedidos_market pm"
                + " JOIN lancamentos l ON l.id=pm.lancamento_id"
                + " WHERE pm.status='concluido' AND l.pago=1"
                + " AND COALESCE(NULLIF(l.data_baixa,''), l.data)>=?"
                + " AND COALESCE(NULLIF(l.data_baixa,''), l.data)<=?",
                inicio, fim);
    }
    public double aReceber() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=0"); }
    public double aPagar() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='despesa' AND pago=0"); }
    public double faturamentoAno() { return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND data LIKE ?", anoAtual() + "%"); }

    // ---- período (Relatórios: Hoje / 7 dias / Este mês) ----
    public double somaPeriodo(String tipo, String inicio, String fim) {
        return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo=? AND pago=1 AND "
                + DATA_CAIXA + ">=? AND " + DATA_CAIXA + "<=?", tipo, inicio, fim);
    }
    public int vendasPeriodo(String inicio, String fim) {
        return conta("SELECT COUNT(*) FROM lancamentos WHERE tipo='receita' AND pago=1 AND "
                + DATA_CAIXA + ">=? AND " + DATA_CAIXA + "<=?", inicio, fim);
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

    // ---------- v0.4: clientes completos ----------
    public long addCliente(String nome, String tel, String doc, String endereco, String obs) {
        return addCliente(nome, tel, doc, "", endereco, obs);
    }
    public long addCliente(String nome, String tel, String doc, String email,
                           String endereco, String obs) {
        ContentValues v = new ContentValues();
        v.put("nome", nome); v.put("telefone", tel); v.put("documento", doc);
        v.put("email", email == null ? "" : email);
        v.put("endereco", endereco); v.put("observacoes", obs); v.put("exemplo", 0);
        return getWritableDatabase().insert("clientes", null, v);
    }
    public void atualizarCliente(long id, String nome, String tel, String doc, String endereco, String obs) {
        Cliente atual = clientePorId(id);
        atualizarCliente(id, nome, tel, doc, atual == null ? "" : atual.email, endereco, obs);
    }
    public void atualizarCliente(long id, String nome, String tel, String doc, String email,
                                 String endereco, String obs) {
        ContentValues v = new ContentValues();
        v.put("nome", nome); v.put("telefone", tel); v.put("documento", doc);
        v.put("email", email == null ? "" : email);
        v.put("endereco", endereco); v.put("observacoes", obs);
        getWritableDatabase().update("clientes", v, "id=?", new String[]{String.valueOf(id)});
    }
    /** Exclui o cadastro; lançamentos/pedidos antigos ficam (sem vínculo), nada de histórico some. */
    public void excluirCliente(long id) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues(); v.put("cliente_id", 0);
        db.update("lancamentos", v, "cliente_id=?", new String[]{String.valueOf(id)});
        db.update("pedidos", v, "cliente_id=?", new String[]{String.valueOf(id)});
        db.update("contratos", v, "cliente_id=?", new String[]{String.valueOf(id)});
        db.delete("clientes", "id=?", new String[]{String.valueOf(id)});
    }
    public Cliente clientePorId(long id) {
        for (Cliente c : clientes()) if (c.id == id) return c;
        return null;
    }
    public Cliente clientePorNome(String nome) {
        if (nome == null) return null;
        for (Cliente c : clientes())
            if (c.nome != null && c.nome.trim().equalsIgnoreCase(nome.trim())) return c;
        return null;
    }
    public int comprasCliente(long clienteId) {
        return conta("SELECT COUNT(DISTINCT CASE WHEN grupo IS NOT NULL AND grupo<>''"
                + " THEN grupo ELSE 'id-' || id END) FROM pedidos WHERE cliente_id=?",
                String.valueOf(clienteId));
    }
    public double totalCompradoCliente(long clienteId) {
        return soma("SELECT SUM(total) FROM pedidos WHERE cliente_id=?", String.valueOf(clienteId));
    }
    public double abertoCliente(long clienteId) {
        return soma("SELECT SUM(valor) FROM lancamentos WHERE tipo='receita' AND pago=0 AND cliente_id=?",
                String.valueOf(clienteId));
    }

    // ---------- v0.4: fidelidade ----------
    public int resgatesCliente(long clienteId) {
        return conta("SELECT COUNT(*) FROM fidelidade_resgates WHERE cliente_id=?", String.valueOf(clienteId));
    }
    public List<Resgate> resgates() {
        List<Resgate> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("fidelidade_resgates", null, null, null, null, null, "data DESC, id DESC");
        while (c.moveToNext()) {
            Resgate r = new Resgate();
            r.id = c.getLong(0); r.clienteId = c.getLong(1); r.data = c.getString(2);
            r.descricao = c.getString(3); r.valor = c.getDouble(4);
            out.add(r);
        }
        c.close(); return out;
    }

    // ---------- v0.4: fornecedores ----------
    public long addFornecedor(String nome, String contato, String doc) {
        return addFornecedor(nome, contato, doc, "");
    }
    public long addFornecedor(String nome, String contato, String doc, String chavePix) {
        ContentValues v = new ContentValues();
        v.put("nome", nome); v.put("contato", contato); v.put("documento", doc);
        v.put("chave_pix", chavePix == null ? "" : chavePix); v.put("exemplo", 0);
        return getWritableDatabase().insert("fornecedores", null, v);
    }
    public void atualizarFornecedor(long id, String nome, String contato, String doc) {
        Fornecedor atual = fornecedorPorId(id);
        atualizarFornecedor(id, nome, contato, doc, atual == null ? "" : atual.chavePix);
    }
    public void atualizarFornecedor(long id, String nome, String contato, String doc,
                                    String chavePix) {
        ContentValues v = new ContentValues();
        v.put("nome", nome); v.put("contato", contato); v.put("documento", doc);
        v.put("chave_pix", chavePix == null ? "" : chavePix);
        getWritableDatabase().update("fornecedores", v, "id=?", new String[]{String.valueOf(id)});
    }
    public void excluirFornecedor(long id) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues(); v.put("fornecedor_id", 0);
        db.update("lancamentos", v, "fornecedor_id=?", new String[]{String.valueOf(id)});
        db.delete("fornecedores", "id=?", new String[]{String.valueOf(id)});
    }
    public List<Fornecedor> fornecedores() {
        List<Fornecedor> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("fornecedores", null, null, null, null, null, "nome");
        while (c.moveToNext()) {
            Fornecedor f = new Fornecedor();
            f.id = c.getLong(0); f.nome = c.getString(1); f.contato = c.getString(2);
            f.documento = c.getString(3); f.exemplo = c.getInt(4) == 1;
            int cp = c.getColumnIndex("chave_pix");
            if (cp >= 0 && !c.isNull(cp)) f.chavePix = c.getString(cp);
            out.add(f);
        }
        c.close(); return out;
    }
    public Fornecedor fornecedorPorId(long id) {
        for (Fornecedor f : fornecedores()) if (f.id == id) return f;
        return null;
    }

    // ---------- v0.4: fluxo de pagamento (etapas) ----------
    public void registrarEtapa(SQLiteDatabase db, long lancamentoId, String etapa) {
        if (lancamentoId <= 0) return;
        ContentValues v = new ContentValues();
        v.put("lancamento_id", lancamentoId); v.put("etapa", etapa); v.put("data", hoje());
        db.insert("etapas_historico", null, v);
    }
    /** Avança a etapa registrando no histórico. Concluir marca pago/recebido. */
    public void avancarEtapa(long lancamentoId, String novaEtapa) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("etapa", novaEtapa);
        if ("concluido".equals(novaEtapa)) { v.put("pago", 1); v.put("data_baixa", hoje()); }
        db.update("lancamentos", v, "id=?", new String[]{String.valueOf(lancamentoId)});
        registrarEtapa(db, lancamentoId, novaEtapa);
    }
    public void definirAnexo(long lancamentoId, String nomeArquivo) {
        ContentValues v = new ContentValues(); v.put("anexo_nome", nomeArquivo);
        getWritableDatabase().update("lancamentos", v, "id=?", new String[]{String.valueOf(lancamentoId)});
    }
    public List<EtapaHistorico> historicoEtapas(long lancamentoId) {
        List<EtapaHistorico> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("etapas_historico", null, "lancamento_id=?",
                new String[]{String.valueOf(lancamentoId)}, null, null, "id");
        while (c.moveToNext()) {
            EtapaHistorico h = new EtapaHistorico();
            h.id = c.getLong(0); h.lancamentoId = c.getLong(1);
            h.etapa = c.getString(2); h.data = c.getString(3);
            out.add(h);
        }
        c.close(); return out;
    }
    public List<EtapaHistorico> historicoTodo() {
        List<EtapaHistorico> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("etapas_historico", null, null, null, null, null, "id");
        while (c.moveToNext()) {
            EtapaHistorico h = new EtapaHistorico();
            h.id = c.getLong(0); h.lancamentoId = c.getLong(1);
            h.etapa = c.getString(2); h.data = c.getString(3);
            out.add(h);
        }
        c.close(); return out;
    }
    /** Conta a pagar (compra) ou a receber (venda a prazo) entrando no fluxo completo. */
    public long addConta(String tipo, String categoria, String descricao, double valor,
                         long clienteId, long fornecedorId, String vencimento, String forma) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("tipo", tipo); v.put("categoria", categoria); v.put("descricao", descricao);
        v.put("valor", valor); v.put("data", hoje()); v.put("pago", 0); v.put("exemplo", 0);
        v.put("cliente_id", clienteId); v.put("fornecedor_id", fornecedorId);
        if (vencimento != null) v.put("vencimento", vencimento);
        v.put("etapa", "solicitacao"); v.put("forma_pagamento", forma == null ? "" : forma);
        long id = db.insert("lancamentos", null, v);
        registrarEtapa(db, id, "solicitacao");
        return id;
    }
    public Lancamento lancamentoPorId(long id) {
        for (Lancamento l : lancamentos()) if (l.id == id) return l;
        return null;
    }

    // ---------- v0.4: pedidos de marketplace ----------
    public long addPedidoMarket(PedidoMarket pm) {
        ContentValues v = new ContentValues();
        v.put("origem", pm.origem); v.put("codigo", pm.codigo);
        v.put("cliente_nome", pm.clienteNome); v.put("cliente_id", pm.clienteId);
        v.put("item_nome", pm.itemNome); v.put("qtd", pm.qtd);
        v.put("total", pm.total); v.put("taxa", pm.taxa);
        v.put("status", pm.status == null ? "novo" : pm.status);
        v.put("data", pm.data == null ? hoje() : pm.data);
        v.put("lancamento_id", pm.lancamentoId); v.put("exemplo", pm.exemplo ? 1 : 0);
        v.put("itens", pm.itensJson == null ? "" : pm.itensJson);
        return getWritableDatabase().insert("pedidos_market", null, v);
    }
    public void atualizarPedidoMarket(long id, String status, long clienteId, long lancamentoId) {
        ContentValues v = new ContentValues();
        v.put("status", status); v.put("cliente_id", clienteId); v.put("lancamento_id", lancamentoId);
        getWritableDatabase().update("pedidos_market", v, "id=?", new String[]{String.valueOf(id)});
    }
    public List<PedidoMarket> pedidosMarket() {
        List<PedidoMarket> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("pedidos_market", null, null, null, null, null, "id DESC");
        while (c.moveToNext()) {
            PedidoMarket pm = new PedidoMarket();
            pm.id = c.getLong(0); pm.origem = c.getString(1); pm.codigo = c.getString(2);
            pm.clienteNome = c.getString(3); pm.clienteId = c.getLong(4);
            pm.itemNome = c.getString(5); pm.qtd = c.getInt(6);
            pm.total = c.getDouble(7); pm.taxa = c.getDouble(8);
            pm.status = c.getString(9); pm.data = c.getString(10);
            pm.lancamentoId = c.getLong(11); pm.exemplo = c.getInt(12) == 1;
            int ii = c.getColumnIndex("itens");
            if (ii >= 0 && !c.isNull(ii)) pm.itensJson = c.getString(ii);
            out.add(pm);
        }
        c.close(); return out;
    }
    public PedidoMarket pedidoMarketPorId(long id) {
        for (PedidoMarket pm : pedidosMarket()) if (pm.id == id) return pm;
        return null;
    }
    public boolean pedidoMarketExiste(String origem, String codigo) {
        return conta("SELECT COUNT(*) FROM pedidos_market WHERE origem=? AND codigo=?",
                origem, codigo) > 0;
    }
    /** Mesmo código em outro pedido (edição não pode duplicar). */
    public boolean pedidoMarketExisteOutro(String origem, String codigo, long idExceto) {
        return conta("SELECT COUNT(*) FROM pedidos_market WHERE origem=? AND codigo=? AND id<>?",
                origem, codigo, String.valueOf(idExceto)) > 0;
    }
    /** Edição completa do pedido (cadastro manual/marketplace). */
    public void atualizarPedidoMarketCompleto(PedidoMarket pm) {
        ContentValues v = new ContentValues();
        v.put("origem", pm.origem); v.put("codigo", pm.codigo);
        v.put("cliente_nome", pm.clienteNome); v.put("cliente_id", pm.clienteId);
        v.put("item_nome", pm.itemNome); v.put("qtd", pm.qtd);
        v.put("total", pm.total); v.put("taxa", pm.taxa);
        v.put("status", pm.status);
        v.put("itens", pm.itensJson == null ? "" : pm.itensJson);
        getWritableDatabase().update("pedidos_market", v, "id=?",
                new String[]{String.valueOf(pm.id)});
    }
    public void excluirPedidoMarket(long id) {
        getWritableDatabase().delete("pedidos_market", "id=?",
                new String[]{String.valueOf(id)});
    }

    // ---------- v0.5: editar/arquivar/excluir item ----------
    public void atualizarProdutoCompleto(long id, String nome, double custo, double preco,
                                         int estoque, String tipo) {
        Produto atual = produtoPorId(id);
        atualizarProdutoCompleto(id, nome, custo, preco, estoque, tipo,
                atual == null ? 5 : atual.estoqueMinimo);
    }
    public void atualizarProdutoCompleto(long id, String nome, double custo, double preco,
                                         int estoque, String tipo, int estoqueMinimo) {
        ContentValues v = new ContentValues();
        v.put("nome", nome); v.put("custo", custo); v.put("preco", preco);
        v.put("estoque", estoque); v.put("tipo", tipo);
        v.put("estoque_minimo", Math.max(0, estoqueMinimo));
        getWritableDatabase().update("produtos", v, "id=?", new String[]{String.valueOf(id)});
    }
    public void definirEstoqueMinimo(long id, int minimo) {
        ContentValues v = new ContentValues();
        v.put("estoque_minimo", Math.max(0, minimo));
        getWritableDatabase().update("produtos", v, "id=?",
                new String[]{String.valueOf(id)});
    }

    // ---------- v0.10: editar/excluir lançamento ----------
    /**
     * Edição completa do lançamento (descrição, valor, categoria, datas,
     * pago/aberto). Não mexe em estoque, pedido nem fidelidade — quem
     * corrige venda antiga ajusta o estoque no Catálogo se precisar.
     * Pago sem data de baixa assume hoje; reabrir limpa a baixa e volta
     * a etapa para o início do fluxo.
     */
    public void atualizarLancamento(Lancamento l) {
        ContentValues v = new ContentValues();
        v.put("descricao", l.descricao == null ? "" : l.descricao.trim());
        v.put("categoria", l.categoria == null ? "" : l.categoria.trim());
        v.put("valor", l.valor);
        v.put("data", l.data);
        v.put("pago", l.pago ? 1 : 0);
        if (l.vencimento == null || l.vencimento.isEmpty()) v.putNull("vencimento");
        else v.put("vencimento", l.vencimento);
        v.put("data_baixa", l.pago
                ? (l.dataBaixa == null || l.dataBaixa.isEmpty() ? hoje() : l.dataBaixa)
                : "");
        v.put("etapa", l.pago ? "concluido"
                : ("concluido".equals(l.etapa) ? "solicitacao" : l.etapa));
        getWritableDatabase().update("lancamentos", v, "id=?",
                new String[]{String.valueOf(l.id)});
    }
    /**
     * Exclui o lançamento com seu histórico de etapas e cobranças Pix
     * vinculadas. Pedido de marketplace que apontava pra ele perde o
     * vínculo (o pedido fica). Cobrança de contrato excluída pode ser
     * gerada de novo pela competência (a tela avisa).
     */
    public void excluirLancamento(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("pagamentos", "lancamento_id=?", new String[]{String.valueOf(id)});
        db.delete("etapas_historico", "lancamento_id=?",
                new String[]{String.valueOf(id)});
        ContentValues v = new ContentValues(); v.put("lancamento_id", 0);
        db.update("pedidos_market", v, "lancamento_id=?",
                new String[]{String.valueOf(id)});
        db.delete("lancamentos", "id=?", new String[]{String.valueOf(id)});
    }
    public void arquivarProduto(long id, boolean arquivar) {
        ContentValues v = new ContentValues();
        v.put("arquivado", arquivar ? 1 : 0);
        getWritableDatabase().update("produtos", v, "id=?", new String[]{String.valueOf(id)});
    }
    /** Vendas já registradas desse item (histórico). */
    public int historicoProduto(long id) {
        return conta("SELECT COUNT(*) FROM pedidos WHERE produto_id=?", String.valueOf(id));
    }
    /** Exclui o item; lançamentos ficam e pedidos antigos perdem só o vínculo. */
    public void excluirProduto(long id) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues(); v.put("produto_id", 0);
        db.update("pedidos", v, "produto_id=?", new String[]{String.valueOf(id)});
        db.update("contratos", v, "produto_id=?", new String[]{String.valueOf(id)});
        db.delete("produtos", "id=?", new String[]{String.valueOf(id)});
    }
    public Produto produtoPorId(long id) {
        for (Produto p : produtos()) if (p.id == id) return p;
        return null;
    }

    /**
     * Concluir pedido com vários itens: baixa estoque de cada item do
     * catálogo, grava 1 lançamento (total − taxa) e 1 linha de pedido por
     * item, todas no mesmo grupo (= 1 compra na fidelidade).
     */
    public long registrarVendaPedido(long clienteId, List<ItemPedido> itens, double total,
                                     double taxa, String descricao) {
        SQLiteDatabase db = getWritableDatabase();
        long lancId = addLanc(db, "receita", "Vendas", descricao, total - taxa, hoje(), true,
                clienteId, null, false);
        for (ItemPedido it : itens) {
            Produto p = it.produtoId > 0 ? produtoPorId(it.produtoId) : null;
            if (p != null && !p.servico()) {
                ContentValues v = new ContentValues();
                v.put("estoque", Math.max(0, p.estoque - it.qtd));
                db.update("produtos", v, "id=?", new String[]{String.valueOf(p.id)});
            }
            ContentValues ped = new ContentValues();
            ped.put("produto_id", it.produtoId);
            ped.put("cliente_id", clienteId);
            ped.put("qtd", it.qtd);
            ped.put("total", it.preco * it.qtd);
            ped.put("data", hoje());
            ped.put("grupo", String.valueOf(lancId));
            ped.put("exemplo", 0);
            db.insert("pedidos", null, ped);
        }
        ultimoLancamentoId = lancId;
        return lancId;
    }

    /** Reset de fábrica (ação explícita do usuário): apaga TODOS os dados. */
    public void apagarTudo() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues sup = new ContentValues();
            sup.put("chave", "suprimir"); sup.put("valor", "1");
            db.insertWithOnConflict("sync_meta", null, sup,
                    SQLiteDatabase.CONFLICT_REPLACE);
            for (String t : new String[]{"pagamentos", "pedidos_market", "fidelidade_resgates",
                    "etapas_historico", "pedidos", "lancamentos", "contratos", "clientes",
                    "fornecedores", "produtos"})
                db.delete(t, null, null);
            db.execSQL("DELETE FROM sqlite_sequence");
            db.delete("sync_tombstones", null, null);
            ContentValues sup2 = new ContentValues();
            sup2.put("chave", "suprimir"); sup2.put("valor", "");
            db.insertWithOnConflict("sync_meta", null, sup2,
                    SQLiteDatabase.CONFLICT_REPLACE);
            ContentValues sub = new ContentValues();
            sub.put("chave", "substituir_nuvem"); sub.put("valor", "1");
            db.insertWithOnConflict("sync_meta", null, sub,
                    SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
    // ---------- v0.7: pagamentos (Pix / boleto) ----------
    public long addPagamento(Pagamento pg) {
        ContentValues v = new ContentValues();
        v.put("lancamento_id", pg.lancamentoId);
        v.put("pedido_market_id", pg.pedidoMarketId);
        v.put("cliente_id", pg.clienteId);
        v.put("tipo", pg.tipo == null ? "" : pg.tipo);
        v.put("codigo", pg.codigo == null ? "" : pg.codigo);
        v.put("valor", pg.valor);
        v.put("status", pg.status == null ? "aguardando" : pg.status);
        v.put("data_criacao", pg.dataCriacao == null || pg.dataCriacao.isEmpty()
                ? hoje() : pg.dataCriacao);
        v.put("data_confirmacao", pg.dataConfirmacao == null ? "" : pg.dataConfirmacao);
        v.put("comprovante_nome", pg.comprovanteNome == null ? "" : pg.comprovanteNome);
        v.put("txid", pg.txid == null ? "" : pg.txid);
        return getWritableDatabase().insert("pagamentos", null, v);
    }
    public List<Pagamento> pagamentos() {
        List<Pagamento> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("pagamentos", null, null, null, null, null, "id DESC");
        while (c.moveToNext()) {
            Pagamento pg = new Pagamento();
            pg.id = c.getLong(c.getColumnIndexOrThrow("id"));
            pg.lancamentoId = c.getLong(c.getColumnIndexOrThrow("lancamento_id"));
            pg.pedidoMarketId = c.getLong(c.getColumnIndexOrThrow("pedido_market_id"));
            pg.clienteId = c.getLong(c.getColumnIndexOrThrow("cliente_id"));
            pg.tipo = c.getString(c.getColumnIndexOrThrow("tipo"));
            pg.codigo = c.getString(c.getColumnIndexOrThrow("codigo"));
            pg.valor = c.getDouble(c.getColumnIndexOrThrow("valor"));
            pg.status = c.getString(c.getColumnIndexOrThrow("status"));
            pg.dataCriacao = c.getString(c.getColumnIndexOrThrow("data_criacao"));
            pg.dataConfirmacao = c.getString(c.getColumnIndexOrThrow("data_confirmacao"));
            pg.comprovanteNome = c.getString(c.getColumnIndexOrThrow("comprovante_nome"));
            pg.txid = c.getString(c.getColumnIndexOrThrow("txid"));
            out.add(pg);
        }
        c.close(); return out;
    }
    public Pagamento pagamentoPorId(long id) {
        for (Pagamento pg : pagamentos()) if (pg.id == id) return pg;
        return null;
    }
    /** Cobrança Pix ainda aguardando para este lançamento/pedido/cliente (reusa o mesmo código). */
    public Pagamento cobrancaAguardando(long lancamentoId, long pedidoMarketId, long clienteId) {
        for (Pagamento pg : pagamentos()) {
            if (!"cobranca_pix".equals(pg.tipo) || !"aguardando".equals(pg.status)) continue;
            if (lancamentoId > 0 && pg.lancamentoId == lancamentoId) return pg;
            if (pedidoMarketId > 0 && pg.pedidoMarketId == pedidoMarketId) return pg;
            if (lancamentoId <= 0 && pedidoMarketId <= 0 && clienteId > 0
                    && pg.clienteId == clienteId && pg.lancamentoId <= 0) return pg;
        }
        return null;
    }
    public List<Pagamento> pagamentosDoLancamento(long lancamentoId) {
        List<Pagamento> out = new ArrayList<>();
        for (Pagamento pg : pagamentos()) if (pg.lancamentoId == lancamentoId) out.add(pg);
        return out;
    }
    public void confirmarPagamento(long id, String comprovanteNome) {
        ContentValues v = new ContentValues();
        v.put("status", "confirmado");
        v.put("data_confirmacao", hoje());
        if (comprovanteNome != null && !comprovanteNome.isEmpty())
            v.put("comprovante_nome", comprovanteNome);
        getWritableDatabase().update("pagamentos", v, "id=?",
                new String[]{String.valueOf(id)});
    }
    public void definirVencimento(long lancamentoId, String vencimento) {
        ContentValues v = new ContentValues();
        v.put("vencimento", vencimento);
        getWritableDatabase().update("lancamentos", v, "id=?",
                new String[]{String.valueOf(lancamentoId)});
    }
    public void cancelarPagamento(long id) {
        ContentValues v = new ContentValues();
        v.put("status", "cancelado");
        getWritableDatabase().update("pagamentos", v, "id=?",
                new String[]{String.valueOf(id)});
    }


    // ---------- v0.10: contratos recorrentes ----------
    public List<Contrato> contratos() {
        List<Contrato> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("contratos", null, null, null,
                null, null, "status='encerrado', status='pausado', titulo");
        while (c.moveToNext()) {
            Contrato ct = new Contrato();
            ct.id = c.getLong(c.getColumnIndexOrThrow("id"));
            ct.clienteId = c.getLong(c.getColumnIndexOrThrow("cliente_id"));
            ct.produtoId = c.getLong(c.getColumnIndexOrThrow("produto_id"));
            ct.titulo = textoColuna(c, "titulo");
            ct.tipo = textoColuna(c, "tipo");
            if (ct.tipo.isEmpty()) ct.tipo = "servico";
            ct.valor = c.getDouble(c.getColumnIndexOrThrow("valor"));
            ct.periodicidade = textoColuna(c, "periodicidade");
            if (ct.periodicidade.isEmpty()) ct.periodicidade = "mensal";
            ct.diaVencimento = c.getInt(c.getColumnIndexOrThrow("dia_vencimento"));
            ct.dataInicio = textoColuna(c, "data_inicio");
            ct.dataFim = textoColuna(c, "data_fim");
            ct.reajustePct = c.getDouble(c.getColumnIndexOrThrow("reajuste_pct"));
            ct.status = textoColuna(c, "status");
            if (ct.status.isEmpty()) ct.status = "ativo";
            ct.observacoes = textoColuna(c, "observacoes");
            ct.gerarAPartirDe = textoColuna(c, "gerar_a_partir_de");
            ct.exemplo = c.getInt(c.getColumnIndexOrThrow("exemplo")) == 1;
            out.add(ct);
        }
        c.close(); return out;
    }
    private static String textoColuna(Cursor c, String coluna) {
        int i = c.getColumnIndex(coluna);
        return i < 0 || c.isNull(i) ? "" : c.getString(i);
    }
    public Contrato contratoPorId(long id) {
        for (Contrato ct : contratos()) if (ct.id == id) return ct;
        return null;
    }
    public List<Contrato> contratosDoCliente(long clienteId) {
        List<Contrato> out = new ArrayList<>();
        for (Contrato ct : contratos()) if (ct.clienteId == clienteId) out.add(ct);
        return out;
    }
    private ContentValues valoresContrato(Contrato ct) {
        ContentValues v = new ContentValues();
        v.put("cliente_id", ct.clienteId); v.put("produto_id", ct.produtoId);
        v.put("titulo", ct.titulo == null ? "" : ct.titulo.trim());
        v.put("tipo", ct.tipo == null ? "servico" : ct.tipo);
        v.put("valor", ct.valor);
        v.put("periodicidade", ct.periodicidade == null ? "mensal" : ct.periodicidade);
        v.put("dia_vencimento", ct.diaVencimento);
        v.put("data_inicio", ct.dataInicio == null ? "" : ct.dataInicio);
        v.put("data_fim", ct.dataFim == null ? "" : ct.dataFim);
        v.put("reajuste_pct", ct.reajustePct);
        v.put("status", ct.status == null ? "ativo" : ct.status);
        v.put("observacoes", ct.observacoes == null ? "" : ct.observacoes);
        v.put("gerar_a_partir_de", ct.gerarAPartirDe == null ? "" : ct.gerarAPartirDe);
        v.put("exemplo", ct.exemplo ? 1 : 0);
        return v;
    }
    public long addContrato(Contrato ct) {
        return getWritableDatabase().insert("contratos", null, valoresContrato(ct));
    }
    public void atualizarContrato(Contrato ct) {
        getWritableDatabase().update("contratos", valoresContrato(ct),
                "id=?", new String[]{String.valueOf(ct.id)});
    }
    /**
     * Pausar/encerrar/reativar. Reativar marca gerar_a_partir_de=hoje:
     * o período pausado NÃO vira cobrança retroativa. Cobranças já
     * geradas e em aberto continuam devidas em qualquer status.
     */
    public void definirStatusContrato(long id, String status) {
        ContentValues v = new ContentValues();
        v.put("status", status);
        if ("ativo".equals(status)) v.put("gerar_a_partir_de", hoje());
        getWritableDatabase().update("contratos", v, "id=?",
                new String[]{String.valueOf(id)});
    }
    /** Cobranças já geradas do contrato, da mais antiga pra mais nova. */
    public List<Lancamento> cobrancasDoContrato(long contratoId) {
        List<Lancamento> out = new ArrayList<>();
        for (Lancamento l : lancamentos()) if (l.contratoId == contratoId) out.add(l);
        out.sort((a, b) -> {
            String va = a.vencimento == null ? a.data : a.vencimento;
            String vb = b.vencimento == null ? b.data : b.vencimento;
            int r = va.compareTo(vb);
            return r != 0 ? r : Long.compare(a.id, b.id);
        });
        return out;
    }
    /** Inadimplente = cobrança do contrato vencida e não paga. */
    public double atrasadoContrato(long contratoId) {
        return soma("SELECT SUM(valor) FROM lancamentos WHERE contrato_id=?"
                + " AND tipo='receita' AND pago=0 AND vencimento IS NOT NULL"
                + " AND vencimento<?", String.valueOf(contratoId), hoje());
    }
    public boolean contratoInadimplente(long contratoId) {
        return atrasadoContrato(contratoId) > 0;
    }
    public String proximoVencimentoContrato(Contrato ct) {
        return Contratos.proximoVencimento(ct.periodicidade, ct.diaVencimento,
                ct.dataInicio, ct.dataFim, hoje());
    }
    /** Valor que vale hoje (base + reajustes de aniversário já passados). */
    public double valorAtualContrato(Contrato ct) {
        String prox = proximoVencimentoContrato(ct);
        return Contratos.valorNaData(ct.valor, ct.reajustePct, ct.dataInicio,
                prox == null ? hoje() : prox);
    }

    /**
     * Gera as cobranças devidas de todos os contratos ativos, sem
     * duplicar competência (índice único contrato+competência).
     * Automático (abrir app/madrugada): vencimentos até hoje+7 dias —
     * a próxima cobrança aparece um pouco antes de vencer, sem encher
     * o "a receber" com meses futuros. Botão "gerar cobranças do mês"
     * (incluirMesCorrente): mensal gera também a competência deste mês
     * mesmo se o vencimento ainda está longe; semanal, a da semana.
     * Retorna quantas cobranças novas nasceram.
     */
    public int gerarCobrancasContratos(boolean incluirMesCorrente) {
        String hoje = hoje();
        int geradas = 0;
        for (Contrato ct : contratos()) {
            if (!ct.ativo()) continue;
            String limite = incluirMesCorrente && "mensal".equals(ct.periodicidade)
                    ? Contratos.fimDoMes(hoje) : deslocarDias(hoje, 7);
            geradas += gerarCobrancasContrato(ct, limite);
        }
        return geradas;
    }
    public int gerarCobrancasContrato(Contrato ct, String limiteIso) {
        if (ct == null || !ct.ativo()) return 0;
        SQLiteDatabase db = getWritableDatabase();
        String uuidContrato = null;
        Cursor cu = db.rawQuery("SELECT uuid FROM contratos WHERE id=?",
                new String[]{String.valueOf(ct.id)});
        if (cu.moveToFirst() && !cu.isNull(0)) uuidContrato = cu.getString(0);
        cu.close();
        int geradas = 0;
        for (Contratos.Prevista pr : Contratos.previstas(ct.periodicidade,
                ct.diaVencimento, ct.dataInicio, ct.dataFim, ct.gerarAPartirDe,
                ct.valor, ct.reajustePct, limiteIso)) {
            ContentValues v = new ContentValues();
            v.put("tipo", "receita"); v.put("categoria", "Contratos");
            v.put("descricao", "Contrato: " + ct.titulo + " • "
                    + Contratos.competenciaBonita(pr.competencia));
            v.put("valor", pr.valor); v.put("data", hoje());
            v.put("pago", 0); v.put("exemplo", ct.exemplo ? 1 : 0);
            v.put("cliente_id", ct.clienteId); v.put("vencimento", pr.vencimento);
            v.put("fornecedor_id", 0); v.put("etapa", "solicitacao");
            v.put("forma_pagamento", ""); v.put("anexo_nome", "");
            v.put("contrato_id", ct.id); v.put("competencia", pr.competencia);
            if (uuidContrato != null && !uuidContrato.isEmpty()) {
                // uuid determinístico: se outro aparelho gerar a mesma
                // competência, é o MESMO registro no sync (não duplica)
                String uuid = java.util.UUID.nameUUIDFromBytes(
                        ("erpocket-contrato:" + uuidContrato + ":" + pr.competencia)
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                        .toString();
                v.put("uuid", uuid);
                v.put("sync_updated", System.currentTimeMillis());
                v.put("sync_dirty", 1);
                // cobrança apagada antes e gerada de novo: a exclusão
                // antiga não pode apagar a nova no próximo sync
                db.delete("sync_tombstones", "tabela='lancamentos' AND uuid=?",
                        new String[]{uuid});
            }
            long id = db.insertWithOnConflict("lancamentos", null, v,
                    SQLiteDatabase.CONFLICT_IGNORE);
            if (id > 0) {
                registrarEtapa(db, id, "solicitacao");
                geradas++;
            }
        }
        return geradas;
    }

    /** Contagens para o aviso do reset: [itens, clientes, lançamentos, pedidos]. */
    public int[] contagens() {
        return new int[]{
                conta("SELECT COUNT(*) FROM produtos"),
                conta("SELECT COUNT(*) FROM clientes"),
                conta("SELECT COUNT(*) FROM lancamentos"),
                conta("SELECT COUNT(*) FROM pedidos_market")};
    }
}

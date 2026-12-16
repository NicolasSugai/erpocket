package br.erpocket.app;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Nuvem + sincronização (v0.9) — offline-first, poucos clientes.
 *
 * Como funciona (simples de propósito):
 * - O aparelho é a fonte imediata: tudo funciona offline, sempre.
 *   Se o servidor cair, nada trava e nada se perde; o sync tenta
 *   de novo depois e o estado fica visível em Configurações.
 * - Cada registro tem uuid estável + sync_updated (relógio da última
 *   edição) + sync_dirty (mudou desde o último sync). Triggers no
 *   SQLite cuidam disso; exclusão vira tombstone.
 * - Sync = reconciliar tabela a tabela: baixa o que está na nuvem,
 *   mescla, sobe o que mudou aqui. Conflito (mesmo registro editado
 *   em dois aparelhos): vence o updated_at mais novo (last-write-wins);
 *   o registro nunca some por conflito — no pior caso fica a versão
 *   mais recente de um dos lados. Exclusão também é uma versão:
 *   editar depois de excluir ressuscita, excluir depois de editar apaga.
 * - Somente leitura (plano vencido): baixa e consulta, não sobe escrita
 *   (o RLS do servidor também barra). Backup continua liberado.
 * - Backup sempre, sempre cifrado (v0.11): cópia local automática
 *   rotativa (últimas 7) cifrada com a chave do aparelho
 *   (AndroidKeyStore — restaura aqui sem senha, inútil fora daqui) +
 *   cópia na nuvem (bucket privado) cifrada com a senha de backup
 *   que o dono define uma vez em Configurações (guardada neste
 *   aparelho cifrada pela chave do aparelho; em aparelho novo, ele
 *   digita a senha pra restaurar). Sem senha definida, o backup na
 *   nuvem não sobe e o estado avisa — nunca sobe aberto.
 * - Anexos/comprovantes: o nome sincroniza com o lançamento/pagamento
 *   e o arquivo sobe/desce do bucket privado "anexos".
 * - Pagamentos Pix/boleto e chave Pix do fornecedor dependem de uma
 *   migração SQL no servidor (supabase-sync-v09.sql); até ela rodar,
 *   o sync pula essas partes sem quebrar o resto e avisa no estado.
 * - Contratos recorrentes (v0.10) idem: dependem de
 *   supabase-contratos-v10.sql. Até rodar, a tabela contratos é
 *   pulada e os lançamentos sobem sem o vínculo contrato/competência
 *   (seguem marcados para reenvio completo depois da migração).
 *
 * Segurança: só a chave publishable + JWT do usuário logado; RLS no
 * servidor garante que cada um só vê os próprios dados. Nunca
 * service_role no app.
 */
public class Sync {

    public interface Callback {
        void ok(String resumo);
        void erro(String mensagemPtBr);
    }

    private static final AtomicBoolean RODANDO = new AtomicBoolean(false);
    private static final int LOTE = 200;
    private static final int LIMITE_PULL = 10000;

    /** Colunas de negócio por tabela (local = nuvem, salvo FKs e itens). */
    private static class Spec {
        final String tabela;
        final String[] colunas;
        final Map<String, String> fks = new HashMap<>(); // coluna -> tabela pai
        final Set<String> booleanos = new HashSet<>();
        final boolean opcional; // tabela pode não existir ainda no servidor
        Spec(String tabela, boolean opcional, String... colunas) {
            this.tabela = tabela; this.opcional = opcional; this.colunas = colunas;
        }
        Spec fk(String coluna, String pai) { fks.put(coluna, pai); return this; }
        Spec bool(String... cols) { booleanos.addAll(Arrays.asList(cols)); return this; }
    }

    private static final Spec[] SPECS = {
        new Spec("produtos", false, "nome", "custo", "preco", "estoque", "tipo",
                "arquivado", "exemplo", "estoque_minimo")
                .bool("arquivado", "exemplo"),
        new Spec("clientes", false, "nome", "telefone", "documento", "email",
                "endereco", "observacoes", "exemplo").bool("exemplo"),
        new Spec("fornecedores", false, "nome", "contato", "documento", "exemplo",
                "chave_pix").bool("exemplo"),
        new Spec("contratos", true, "cliente_id", "produto_id", "titulo",
                "tipo", "valor", "periodicidade", "dia_vencimento",
                "data_inicio", "data_fim", "reajuste_pct", "status",
                "observacoes", "gerar_a_partir_de", "exemplo").bool("exemplo")
                .fk("cliente_id", "clientes").fk("produto_id", "produtos"),
        new Spec("lancamentos", false, "tipo", "categoria", "descricao", "valor",
                "data", "pago", "exemplo", "cliente_id", "vencimento",
                "fornecedor_id", "etapa", "forma_pagamento", "anexo_nome",
                "contrato_id", "competencia", "data_baixa", "valor_bruto",
                "taxa_maquininha", "parcelas", "parcela_numero", "maquininha",
                "origem_externa")
                .bool("pago", "exemplo")
                .fk("cliente_id", "clientes").fk("fornecedor_id", "fornecedores")
                .fk("contrato_id", "contratos"),
        new Spec("pedidos", false, "produto_id", "cliente_id", "qtd", "total",
                "data", "grupo", "exemplo").bool("exemplo")
                .fk("produto_id", "produtos").fk("cliente_id", "clientes"),
        new Spec("pedidos_market", false, "origem", "codigo", "cliente_nome",
                "cliente_id", "item_nome", "qtd", "total", "taxa", "status",
                "data", "lancamento_id", "exemplo", "itens").bool("exemplo")
                .fk("cliente_id", "clientes").fk("lancamento_id", "lancamentos"),
        new Spec("etapas_historico", false, "lancamento_id", "etapa", "data")
                .fk("lancamento_id", "lancamentos"),
        new Spec("fidelidade_resgates", false, "cliente_id", "data", "descricao",
                "valor").fk("cliente_id", "clientes"),
        new Spec("pagamentos", true, "lancamento_id", "pedido_market_id",
                "cliente_id", "tipo", "codigo", "valor", "status",
                "data_criacao", "data_confirmacao", "comprovante_nome", "txid")
                .fk("lancamento_id", "lancamentos")
                .fk("pedido_market_id", "pedidos_market")
                .fk("cliente_id", "clientes"),
    };

    private final Context ctx;
    private final Db db;
    private final Conta conta;
    private final SharedPreferences prefs; // "erpocket"
    private final Handler main = new Handler(Looper.getMainLooper());
    private String token = "";
    private String uid = "";

    public Sync(Context ctx, Db db, Conta conta) {
        this.ctx = ctx.getApplicationContext();
        this.db = db;
        this.conta = conta;
        this.prefs = ctx.getSharedPreferences("erpocket", Context.MODE_PRIVATE);
    }

    // ---------- preferências / estado ----------
    public boolean ligado() { return prefs.getBoolean("sync_ligado", true); }
    public void ligar(boolean v) { prefs.edit().putBoolean("sync_ligado", v).apply(); }
    public boolean wifiApenas() { return prefs.getBoolean("sync_wifi", false); }
    public void wifiApenas(boolean v) { prefs.edit().putBoolean("sync_wifi", v).apply(); }
    public long ultimoSync() { return prefs.getLong("sync_ultimo_ms", 0); }
    public String estado() { return prefs.getString("sync_estado", ""); }
    public boolean rodando() { return RODANDO.get(); }

    private void gravarEstado(String estado) {
        prefs.edit().putString("sync_estado", estado).apply();
    }

    public String estadoBonito() {
        if (RODANDO.get()) return "Sincronizando…";
        if (!ligado()) return "Desligado — dados só neste aparelho";
        long u = ultimoSync();
        String base = u == 0 ? "Ainda não sincronizou"
                : "Sincronizado em " + new SimpleDateFormat("dd/MM 'às' HH:mm",
                        new Locale("pt", "BR")).format(new Date(u));
        String e = estado();
        if (e != null && !e.isEmpty() && !"ok".equals(e)) base += "\n" + e;
        int pendentes = pendentes();
        if (pendentes > 0)
            base += "\n" + pendentes + " alteração(ões) aguardando envio";
        return base;
    }

    public int pendentes() {
        int n = 0;
        try {
            SQLiteDatabase s = db.getReadableDatabase();
            for (String t : Db.TABELAS_SYNC) {
                String filtro = "";
                try {
                    Cursor col = s.rawQuery("PRAGMA table_info(" + t + ")", null);
                    while (col.moveToNext())
                        if ("exemplo".equals(col.getString(1))) filtro = " AND exemplo=0";
                    col.close();
                } catch (Exception ignored) { }
                Cursor c = s.rawQuery("SELECT COUNT(*) FROM " + t
                        + " WHERE sync_dirty=1" + filtro, null);
                if (c.moveToFirst()) n += c.getInt(0);
                c.close();
            }
            Cursor c = s.rawQuery("SELECT COUNT(*) FROM sync_tombstones", null);
            if (c.moveToFirst()) n += c.getInt(0);
            c.close();
        } catch (Exception ignored) { }
        return n;
    }

    private boolean emWifi() {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities cap = cm.getNetworkCapabilities(n);
            return cap != null && cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Exception e) { return false; }
    }

    // ---------- entrada ----------
    /**
     * Sincroniza agora (thread de fundo). forcar=true ignora o
     * "Wi-Fi apenas" (botão manual). Callback na thread principal;
     * pode ser null (sync silencioso ao abrir o app).
     */
    public void sincronizar(boolean forcar, Callback cb) {
        if (!conta.logado()) { erro(cb, "Entre na sua conta para sincronizar."); return; }
        if (!ligado() && !forcar) { erro(cb, "A sincronização está desligada."); return; }
        if (wifiApenas() && !forcar && !emWifi()) {
            gravarEstado("Aguardando Wi-Fi para sincronizar");
            erro(cb, "Aguardando Wi-Fi (configuração sua).");
            return;
        }
        if (!RODANDO.compareAndSet(false, true)) {
            erro(cb, "Já estou sincronizando, um instante…");
            return;
        }
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                String resumo = sincronizarInterno();
                prefs.edit().putLong("sync_ultimo_ms", System.currentTimeMillis())
                        .putString("sync_estado", "ok").apply();
                if (cb != null) main.post(() -> cb.ok(resumo));
            } catch (Exception ex) {
                String msg = "Não consegui sincronizar agora ("
                        + (ex.getMessage() == null ? "sem conexão" : ex.getMessage())
                        + "). Seus dados estão seguros neste aparelho e "
                        + "tento de novo depois.";
                gravarEstado(msg);
                if (cb != null) main.post(() -> cb.erro(msg));
            } finally {
                RODANDO.set(false);
            }
        });
    }

    private static String avisoOpcional(Spec spec) {
        return "contratos".equals(spec.tabela)
                ? "contratos recorrentes ainda não sincronizam "
                        + "(migração do servidor pendente: supabase-contratos-v10.sql)"
                : "pagamentos Pix/boleto ainda não sobem "
                        + "(migração do servidor pendente)";
    }

    private String sincronizarInterno() throws Exception {
        token = conta.tokenValido();
        uid = conta.uid();
        if (uid.isEmpty()) throw new Exception("sessão sem usuário");
        boolean podeEscrever = conta.podeEditarAgora();
        boolean substituir = "1".equals(db.syncMeta("substituir_nuvem"));
        int baixados = 0, enviados = 0;
        List<String> avisos = new ArrayList<>();

        for (Spec spec : SPECS) {
            JSONArray remoto;
            try {
                remoto = pull(spec);
            } catch (Exception ex) {
                if (spec.opcional) {
                    avisos.add(avisoOpcional(spec));
                    continue;
                }
                throw ex;
            }
            if (substituir) {
                // backup importado/reset: a nuvem passa a espelhar este
                // aparelho — o que só existe lá vira exclusão.
                if (podeEscrever) enviados += apagarRemotosOrfaos(spec, remoto);
            } else {
                baixados += mesclar(spec, remoto);
            }
            if (podeEscrever) {
                try {
                    enviados += push(spec);
                } catch (Exception ex) {
                    if (spec.opcional) {
                        avisos.add(avisoOpcional(spec));
                    } else throw ex;
                }
            }
        }
        if (podeEscrever) enviados += pushTombstones(avisos);
        if (substituir && podeEscrever) db.syncMeta("substituir_nuvem", "");

        // configurações do negócio (nome, meta, promoção, avisos)
        try {
            sincronizarConfig(podeEscrever);
        } catch (Exception ex) {
            avisos.add("ajustes do negócio não sincronizaram desta vez");
        }

        // anexos/comprovantes (arquivo no bucket privado)
        try {
            sincronizarAnexos(podeEscrever);
        } catch (Exception ex) {
            avisos.add("anexos não sincronizaram desta vez");
        }

        // backup na nuvem (1 por dia, mesmo arquivo do backup manual)
        if (podeEscrever) {
            try {
                backupNuvemSePreciso();
            } catch (IllegalStateException ex) {
                avisos.add(ex.getMessage());
            } catch (Exception ex) {
                avisos.add("backup na nuvem não subiu desta vez");
            }
        }

        StringBuilder r = new StringBuilder("Sincronizado ✓");
        if (baixados > 0) r.append(" ").append(baixados).append(" registro(s) baixado(s).");
        if (enviados > 0) r.append(" ").append(enviados).append(" enviado(s).");
        if (!podeEscrever)
            r.append(" Modo somente leitura: baixei o que havia, sem enviar escrita.");
        for (String a : avisos) r.append("\n• ").append(a);
        if (!avisos.isEmpty()) gravarEstado(String.join("\n• ", avisos));
        return r.toString();
    }

    // ---------- HTTP ----------
    private static class Resp { int codigo; String corpo = ""; byte[] bytes; }

    private Resp http(String metodo, String caminho, String corpoJson,
                      String contentType, Map<String, String> extras) throws Exception {
        HttpURLConnection con = (HttpURLConnection)
                new URL(Conta.SUPABASE_URL + caminho).openConnection();
        con.setRequestMethod(metodo);
        con.setConnectTimeout(15000);
        con.setReadTimeout(30000);
        con.setRequestProperty("apikey", Conta.SUPABASE_KEY);
        con.setRequestProperty("Authorization", "Bearer " + token);
        if (contentType != null) con.setRequestProperty("Content-Type", contentType);
        if (extras != null) for (Map.Entry<String, String> e : extras.entrySet())
            con.setRequestProperty(e.getKey(), e.getValue());
        if (corpoJson != null) {
            con.setDoOutput(true);
            try (OutputStream os = con.getOutputStream()) {
                os.write(corpoJson.getBytes(StandardCharsets.UTF_8));
            }
        }
        return ler(con);
    }

    private Resp httpBytes(String metodo, String caminho, byte[] corpo,
                           String contentType) throws Exception {
        HttpURLConnection con = (HttpURLConnection)
                new URL(Conta.SUPABASE_URL + caminho).openConnection();
        con.setRequestMethod(metodo);
        con.setConnectTimeout(15000);
        con.setReadTimeout(60000);
        con.setRequestProperty("apikey", Conta.SUPABASE_KEY);
        con.setRequestProperty("Authorization", "Bearer " + token);
        con.setRequestProperty("x-upsert", "true");
        if (contentType != null) con.setRequestProperty("Content-Type", contentType);
        if (corpo != null) {
            con.setDoOutput(true);
            try (OutputStream os = con.getOutputStream()) { os.write(corpo); }
        }
        return ler(con);
    }

    private Resp ler(HttpURLConnection con) throws Exception {
        Resp r = new Resp();
        r.codigo = con.getResponseCode();
        InputStream in = r.codigo >= 400 ? con.getErrorStream() : con.getInputStream();
        if (in != null) {
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] pedaco = new byte[8192];
            int n;
            while ((n = in.read(pedaco)) > 0) buf.write(pedaco, 0, n);
            r.bytes = buf.toByteArray();
            r.corpo = new String(r.bytes, StandardCharsets.UTF_8);
        }
        con.disconnect();
        return r;
    }

    private void exigirOk(Resp r, String oQue) throws Exception {
        if (r.codigo == 401 || r.codigo == 403)
            throw new Exception("sessão/plano sem permissão para " + oQue);
        if (r.codigo >= 400)
            throw new Exception(oQue + " falhou (" + r.codigo + ") "
                    + (r.corpo == null ? "" : r.corpo.substring(
                            0, Math.min(200, r.corpo.length()))));
    }

    // ---------- pull / mescla ----------
    private JSONArray pull(Spec spec) throws Exception {
        Resp r = http("GET", "/rest/v1/" + spec.tabela
                + "?select=*&order=updated_at.asc&limit=" + LIMITE_PULL,
                null, null, null);
        exigirOk(r, "baixar " + spec.tabela);
        return new JSONArray(r.corpo.isEmpty() ? "[]" : r.corpo);
    }

    /** Mescla o remoto no local (LWW). Retorna quantos registros mudaram. */
    private int mesclar(Spec spec, JSONArray remoto) throws Exception {
        SQLiteDatabase s = db.getWritableDatabase();
        int mudou = 0;
        // aparelho novo com exemplos + nuvem com dados reais: exemplos saem
        if ("produtos".equals(spec.tabela)) limparExemplosSeNuvemTemDados(remoto);
        s.beginTransaction();
        try {
            for (int i = 0; i < remoto.length(); i++) {
                JSONObject o = remoto.getJSONObject(i);
                String uuid = o.optString("id", "");
                if (uuid.isEmpty()) continue;
                long remotoMs = Conta.parseIso(o.optString("updated_at", ""));
                boolean excluido = !o.isNull("deleted_at")
                        && !o.optString("deleted_at", "").isEmpty();
                Cursor c = s.rawQuery("SELECT id, sync_updated, sync_dirty FROM "
                        + spec.tabela + " WHERE uuid=?", new String[]{uuid});
                boolean existe = c.moveToFirst();
                long localId = existe ? c.getLong(0) : 0;
                long localMs = existe ? c.getLong(1) : 0;
                c.close();
                if (existe && remotoMs <= localMs) continue; // local igual/mais novo
                if (excluido) {
                    if (existe) {
                        suprimirTombstone(s, true);
                        s.delete(spec.tabela, "id=?",
                                new String[]{String.valueOf(localId)});
                        suprimirTombstone(s, false);
                        mudou++;
                    }
                    continue;
                }
                ContentValues v = valoresLocais(spec, o);
                v.put("uuid", uuid);
                v.put("sync_updated", remotoMs);
                v.put("sync_dirty", 0);
                if (existe) {
                    s.update(spec.tabela, v, "id=?",
                            new String[]{String.valueOf(localId)});
                } else {
                    // legacy_id ajuda a reconhecer o mesmo registro de um
                    // backup antigo; o id local novo é gerado aqui.
                    try {
                        s.insertOrThrow(spec.tabela, null, v);
                    } catch (android.database.sqlite.SQLiteConstraintException e) {
                        // ex.: mesma competência de contrato gerada em
                        // outro aparelho — a cópia local fica, sem
                        // derrubar a mescla do resto da tabela
                        continue;
                    }
                }
                mudou++;
            }
            s.setTransactionSuccessful();
        } finally {
            s.endTransaction();
        }
        return mudou;
    }

    private void suprimirTombstone(SQLiteDatabase s, boolean suprimir) {
        ContentValues v = new ContentValues();
        v.put("chave", "suprimir"); v.put("valor", suprimir ? "1" : "");
        s.insertWithOnConflict("sync_meta", null, v,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    private void limparExemplosSeNuvemTemDados(JSONArray remotoProdutos) {
        boolean nuvemTem = false;
        for (int i = 0; i < remotoProdutos.length(); i++) {
            JSONObject o = remotoProdutos.optJSONObject(i);
            if (o != null && !o.optBoolean("exemplo")
                    && o.isNull("deleted_at")) { nuvemTem = true; break; }
        }
        if (!nuvemTem || !db.temExemplos()) return;
        // só apaga exemplos se não houver dado real local ainda
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM produtos WHERE exemplo=0", null);
        boolean temReal = c.moveToFirst() && c.getInt(0) > 0;
        c.close();
        if (!temReal) db.apagarExemplos();
    }

    /** JSONObject remoto -> ContentValues local (FK uuid -> id local). */
    private ContentValues valoresLocais(Spec spec, JSONObject o) {
        ContentValues v = new ContentValues();
        for (String col : spec.colunas) {
            String pai = spec.fks.get(col);
            if (pai != null) {
                String fuuid = o.isNull(col) ? "" : o.optString(col, "");
                v.put(col, fuuid.isEmpty() ? 0 : idLocalPorUuid(pai, fuuid));
            } else if ("itens".equals(col)) {
                Object itens = o.opt("itens");
                v.put(col, itens == null || JSONObject.NULL.equals(itens)
                        ? "" : itens.toString());
            } else if (spec.booleanos.contains(col)) {
                v.put(col, o.optBoolean(col) ? 1 : 0);
            } else if (o.isNull(col)) {
                if ("vencimento".equals(col)) v.putNull(col);
                else v.put(col, "");
            } else {
                Object val = o.opt(col);
                if (val instanceof Number) {
                    double d = ((Number) val).doubleValue();
                    if (d == Math.floor(d) && !col.equals("valor")
                            && !col.equals("custo") && !col.equals("preco")
                            && !col.equals("total") && !col.equals("taxa")
                            && !col.equals("reajuste_pct"))
                        v.put(col, (long) d);
                    else v.put(col, d);
                } else {
                    v.put(col, String.valueOf(val));
                }
            }
        }
        return v;
    }

    private long idLocalPorUuid(String tabela, String uuid) {
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT id FROM " + tabela + " WHERE uuid=?", new String[]{uuid});
        long id = c.moveToFirst() ? c.getLong(0) : 0;
        c.close();
        return id;
    }

    private boolean paiExemplo(String tabela, long id) {
        if (id <= 0) return false;
        try {
            Cursor c = db.getReadableDatabase().rawQuery(
                    "SELECT exemplo FROM " + tabela + " WHERE id=?",
                    new String[]{String.valueOf(id)});
            boolean ex = c.moveToFirst() && c.getInt(0) == 1;
            c.close();
            return ex;
        } catch (Exception e) { return false; }
    }

    private String uuidPorIdLocal(String tabela, long id) {
        if (id <= 0) return null;
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT uuid FROM " + tabela + " WHERE id=?",
                new String[]{String.valueOf(id)});
        String u = c.moveToFirst() ? c.getString(0) : null;
        c.close();
        return u == null || u.isEmpty() ? null : u;
    }

    // ---------- push ----------
    /** Sobe registros dirty (não-exemplo) via upsert. Retorna enviados. */
    private int push(Spec spec) throws Exception {
        SQLiteDatabase s = db.getReadableDatabase();
        String filtroExemplo = temColunaExemplo(spec) ? " AND exemplo=0" : "";
        Cursor c = s.rawQuery("SELECT * FROM " + spec.tabela
                + " WHERE sync_dirty=1" + filtroExemplo, null);
        List<JSONObject> lote = new ArrayList<>();
        List<String> uuids = new ArrayList<>();
        while (c.moveToNext()) {
            JSONObject o = objetoRemoto(spec, c);
            if (o != null) {
                lote.add(o);
                uuids.add(o.optString("id"));
            }
        }
        c.close();
        int enviados = 0;
        java.util.Set<String> colunasRemovidas = new HashSet<>();
        for (int i = 0; i < lote.size(); i += LOTE) {
            JSONArray arr = new JSONArray();
            for (int j = i; j < Math.min(i + LOTE, lote.size()); j++)
                arr.put(lote.get(j));
            Map<String, String> extras = new HashMap<>();
            extras.put("Prefer", "resolution=merge-duplicates,return=minimal");
            Resp r = http("POST", "/rest/v1/" + spec.tabela + "?on_conflict=id",
                    arr.toString(), "application/json", extras);
            // migração do servidor ainda não rodou: sobe sem as colunas
            // novas (chave_pix v0.9; contrato/competência/data_baixa/
            // estoque_minimo v0.10). Quem tinha valor nelas segue dirty
            // e reenvia completo depois da migração — nada se perde.
            for (int tentativa = 0; tentativa < 3
                    && r.codigo >= 400 && r.corpo != null; tentativa++) {
                boolean removeu = false;
                for (String col : new String[]{"chave_pix", "contrato_id",
                        "competencia", "data_baixa", "estoque_minimo"}) {
                    if (!r.corpo.contains(col)) continue;
                    colunasRemovidas.add(col);
                    for (int j = 0; j < arr.length(); j++)
                        arr.getJSONObject(j).remove(col);
                    removeu = true;
                }
                if (!removeu) break;
                r = http("POST", "/rest/v1/" + spec.tabela + "?on_conflict=id",
                        arr.toString(), "application/json", extras);
            }
            exigirOk(r, "enviar " + spec.tabela);
            enviados += arr.length();
        }
        if (!uuids.isEmpty()) {
            SQLiteDatabase w = db.getWritableDatabase();
            w.beginTransaction();
            try {
                ContentValues v = new ContentValues();
                v.put("sync_dirty", 0);
                for (String u : uuids) {
                    if (!colunasRemovidas.isEmpty()
                            && valorNaoSubiu(w, spec, u, colunasRemovidas))
                        continue; // segue pendente pra depois da migração
                    w.update(spec.tabela, v, "uuid=? AND sync_dirty=1",
                            new String[]{u});
                }
                w.setTransactionSuccessful();
            } finally { w.endTransaction(); }
        }
        return enviados;
    }

    /** O registro tinha valor numa coluna que o servidor ainda não tem? */
    private boolean valorNaoSubiu(SQLiteDatabase w, Spec spec, String uuid,
                                  java.util.Set<String> removidas) {
        try {
            Cursor cc = w.rawQuery("SELECT * FROM " + spec.tabela
                    + " WHERE uuid=?", new String[]{uuid});
            boolean pendente = false;
            if (cc.moveToFirst()) {
                for (String col : removidas) {
                    int idx = cc.getColumnIndex(col);
                    if (idx < 0 || cc.isNull(idx)) continue;
                    if ("contrato_id".equals(col) && cc.getLong(idx) > 0)
                        pendente = true;
                    else if ("estoque_minimo".equals(col) && cc.getInt(idx) != 5)
                        pendente = true;
                    else if (("data_baixa".equals(col)
                            || "competencia".equals(col)
                            || "chave_pix".equals(col))
                            && !cc.getString(idx).isEmpty())
                        pendente = true;
                }
            }
            cc.close();
            return pendente;
        } catch (Exception e) { return false; }
    }

    private boolean temColunaExemplo(Spec spec) {
        for (String col : spec.colunas) if ("exemplo".equals(col)) return true;
        return false;
    }

    /** Linha local -> JSONObject remoto (FK id local -> uuid). */
    private JSONObject objetoRemoto(Spec spec, Cursor c) throws Exception {
        String uuid = textoCol(c, "uuid");
        if (uuid == null || uuid.isEmpty()) return null;
        JSONObject o = new JSONObject();
        o.put("id", uuid);
        o.put("user_id", uid);
        o.put("legacy_id", c.getLong(c.getColumnIndexOrThrow("id")));
        long ms = c.getLong(c.getColumnIndexOrThrow("sync_updated"));
        if (ms <= 0) ms = System.currentTimeMillis();
        o.put("updated_at", isoUtc(ms));
        o.put("deleted_at", JSONObject.NULL);
        o.put("ultimo_dispositivo", "android");
        for (String col : spec.colunas) {
            int idx = c.getColumnIndex(col);
            if (idx < 0) continue;
            String pai = spec.fks.get(col);
            if (pai != null) {
                // pai de exemplo nunca sobe: vínculo vira null na nuvem
                // (senão a FK do servidor rejeita o lote inteiro)
                String fuuid = paiExemplo(pai, c.getLong(idx))
                        ? null : uuidPorIdLocal(pai, c.getLong(idx));
                o.put(col, fuuid == null ? JSONObject.NULL : fuuid);
            } else if ("itens".equals(col)) {
                String itens = c.isNull(idx) ? "" : c.getString(idx);
                try {
                    o.put(col, itens == null || itens.isEmpty()
                            ? new JSONArray() : new JSONArray(itens));
                } catch (Exception e) {
                    o.put(col, new JSONArray());
                }
            } else if (spec.booleanos.contains(col)) {
                o.put(col, c.getInt(idx) == 1);
            } else if (c.isNull(idx)) {
                o.put(col, JSONObject.NULL);
            } else {
                int tipo = c.getType(idx);
                if (tipo == Cursor.FIELD_TYPE_INTEGER) o.put(col, c.getLong(idx));
                else if (tipo == Cursor.FIELD_TYPE_FLOAT) o.put(col, c.getDouble(idx));
                else o.put(col, c.getString(idx));
            }
        }
        // datas vazias viram null (colunas date no servidor)
        for (String col : new String[]{"data", "vencimento",
                "data_criacao", "data_confirmacao",
                "data_inicio", "data_fim", "gerar_a_partir_de",
                "data_baixa"}) {
            if (o.has(col) && "".equals(o.optString(col, "x")))
                o.put(col, JSONObject.NULL);
        }
        if (o.has("data") && o.isNull("data")) o.put("data", Db.hoje());
        return o;
    }

    private String textoCol(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        return i < 0 || c.isNull(i) ? null : c.getString(i);
    }

    static String isoUtc(long ms) {
        SimpleDateFormat f = new SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    /** Exclusões locais -> PATCH deleted_at no servidor. */
    private int pushTombstones(List<String> avisos) throws Exception {
        SQLiteDatabase s = db.getWritableDatabase();
        Cursor c = s.rawQuery("SELECT tabela, uuid, deleted_ms"
                + " FROM sync_tombstones", null);
        List<String[]> lista = new ArrayList<>();
        while (c.moveToNext())
            lista.add(new String[]{c.getString(0), c.getString(1),
                    String.valueOf(c.getLong(2))});
        c.close();
        int n = 0;
        for (String[] t : lista) {
            boolean opcional = "pagamentos".equals(t[0]) || "contratos".equals(t[0]);
            try {
                JSONObject corpo = new JSONObject();
                corpo.put("deleted_at", isoUtc(Long.parseLong(t[2])));
                corpo.put("updated_at", isoUtc(Long.parseLong(t[2])));
                Resp r = http("PATCH", "/rest/v1/" + t[0] + "?id=eq." + t[1],
                        corpo.toString(), "application/json", null);
                exigirOk(r, "propagar exclusão");
                s.delete("sync_tombstones", "tabela=? AND uuid=?",
                        new String[]{t[0], t[1]});
                n++;
            } catch (Exception ex) {
                if (!opcional) throw ex;
                // tabela ainda não existe no servidor: mantém pra depois
            }
        }
        return n;
    }

    /** Importação/reset: apaga da nuvem o que não existe mais aqui. */
    private int apagarRemotosOrfaos(Spec spec, JSONArray remoto) throws Exception {
        Set<String> locais = new HashSet<>();
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT uuid FROM " + spec.tabela + " WHERE uuid IS NOT NULL", null);
        while (c.moveToNext()) locais.add(c.getString(0));
        c.close();
        int n = 0;
        for (int i = 0; i < remoto.length(); i++) {
            JSONObject o = remoto.getJSONObject(i);
            String uuid = o.optString("id", "");
            if (uuid.isEmpty() || locais.contains(uuid)) continue;
            if (!o.isNull("deleted_at")) continue;
            JSONObject corpo = new JSONObject();
            String agora = isoUtc(System.currentTimeMillis());
            corpo.put("deleted_at", agora);
            corpo.put("updated_at", agora);
            Resp r = http("PATCH", "/rest/v1/" + spec.tabela + "?id=eq." + uuid,
                    corpo.toString(), "application/json", null);
            exigirOk(r, "limpar nuvem");
            n++;
        }
        // tudo local sobe de novo como versão atual
        db.getWritableDatabase().execSQL(
                "UPDATE " + spec.tabela + " SET sync_dirty=1");
        return n;
    }

    // ---------- configurações do negócio ----------
    private JSONObject configLocalJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("nome_negocio", prefs.getString("nome_negocio", "Seu negócio"));
        o.put("meta_mes", (double) prefs.getFloat("meta_mes", 3000f));
        o.put("promo_ativa", prefs.getBoolean("promo_ativa", false));
        o.put("promo_n", prefs.getInt("promo_n", 10));
        o.put("promo_tipo", prefs.getString("promo_tipo", "desconto"));
        o.put("promo_valor", (double) prefs.getFloat("promo_valor", 10f));
        o.put("promo_brinde", prefs.getString("promo_brinde", ""));
        String validade = prefs.getString("promo_validade", "");
        o.put("promo_validade", validade == null || validade.isEmpty()
                ? JSONObject.NULL : validade);
        JSONObject avisos = new JSONObject();
        for (String k : new String[]{"avisos_sistema", "aviso_vencendo",
                "aviso_estoque", "aviso_premio", "aviso_pedidos",
                "aviso_liberacao", "aviso_contratos"})
            avisos.put(k, prefs.getBoolean(k, true));
        o.put("avisos", avisos);
        // perfil do negócio (v0.10)
        o.put("porte_negocio", prefs.getString("porte_negocio", ""));
        o.put("atividades_negocio", prefs.getString("atividades_negocio", ""));
        o.put("limite_mei", (double) prefs.getFloat("limite_mei", 81000f));
        o.put("das_mensal", (double) prefs.getFloat("das_mensal", 0f));
        return o;
    }

    private void sincronizarConfig(boolean podeEscrever) throws Exception {
        Resp r = http("GET", "/rest/v1/configuracoes?select=*&limit=1",
                null, null, null);
        exigirOk(r, "baixar ajustes");
        JSONArray arr = new JSONArray(r.corpo.isEmpty() ? "[]" : r.corpo);
        JSONObject local = configLocalJson();
        String hashLocal = String.valueOf(local.toString().hashCode());
        String hashSync = prefs.getString("sync_config_hash", "");
        boolean localMudou = !hashLocal.equals(hashSync);
        if (arr.length() > 0) {
            JSONObject remoto = arr.getJSONObject(0);
            long remotoMs = Conta.parseIso(remoto.optString("updated_at", ""));
            long ultimo = ultimoSync();
            if ((hashSync.isEmpty() || !localMudou) && remotoMs > 0
                    && (hashSync.isEmpty() || remotoMs > ultimo)) {
                aplicarConfigRemota(remoto);
                prefs.edit().putString("sync_config_hash",
                        String.valueOf(configLocalJson().toString().hashCode()))
                        .apply();
                return;
            }
        }
        if (!podeEscrever) return;
        JSONObject corpo = configLocalJson();
        corpo.put("user_id", uid);
        corpo.put("updated_at", isoUtc(System.currentTimeMillis()));
        corpo.put("ultimo_dispositivo", "android");
        Map<String, String> extras = new HashMap<>();
        extras.put("Prefer", "resolution=merge-duplicates,return=minimal");
        Resp up = http("POST", "/rest/v1/configuracoes?on_conflict=user_id",
                new JSONArray().put(corpo).toString(), "application/json", extras);
        if (up.codigo >= 400 && up.corpo != null
                && (up.corpo.contains("porte_negocio")
                        || up.corpo.contains("atividades_negocio")
                        || up.corpo.contains("limite_mei")
                        || up.corpo.contains("das_mensal"))) {
            // supabase-perfil-v10.sql ainda não rodou: sobe o resto dos
            // ajustes sem o perfil (ele entra depois da migração)
            for (String col : new String[]{"porte_negocio",
                    "atividades_negocio", "limite_mei", "das_mensal"})
                corpo.remove(col);
            up = http("POST", "/rest/v1/configuracoes?on_conflict=user_id",
                    new JSONArray().put(corpo).toString(), "application/json",
                    extras);
        }
        exigirOk(up, "enviar ajustes");
        // espelho no perfil (perfis.tipo_negocio): "porte:atividade1,atividade2"
        try {
            if (prefs.getString("porte_negocio", "").isEmpty())
                throw new Exception("sem perfil");
            JSONObject perfil = new JSONObject();
            perfil.put("tipo_negocio",
                    prefs.getString("porte_negocio", "") + ":"
                            + prefs.getString("atividades_negocio", ""));
            perfil.put("updated_at", isoUtc(System.currentTimeMillis()));
            http("PATCH", "/rest/v1/perfis?id=eq." + uid, perfil.toString(),
                    "application/json", null);
        } catch (Exception ignored) { }
        prefs.edit().putString("sync_config_hash", hashLocal).apply();
    }

    private void aplicarConfigRemota(JSONObject o) {
        SharedPreferences.Editor e = prefs.edit();
        if (!o.optString("nome_negocio", "").isEmpty())
            e.putString("nome_negocio", o.optString("nome_negocio"));
        if (o.has("meta_mes")) e.putFloat("meta_mes", (float) o.optDouble("meta_mes", 3000));
        e.putBoolean("promo_ativa", o.optBoolean("promo_ativa"));
        e.putInt("promo_n", o.optInt("promo_n", 10));
        e.putString("promo_tipo", o.optString("promo_tipo", "desconto"));
        e.putFloat("promo_valor", (float) o.optDouble("promo_valor", 10));
        e.putString("promo_brinde", o.optString("promo_brinde", ""));
        e.putString("promo_validade",
                o.isNull("promo_validade") ? "" : o.optString("promo_validade", ""));
        if (o.has("porte_negocio"))
            e.putString("porte_negocio", o.optString("porte_negocio", ""));
        if (o.has("atividades_negocio"))
            e.putString("atividades_negocio",
                    o.optString("atividades_negocio", ""));
        if (o.has("limite_mei"))
            e.putFloat("limite_mei", (float) o.optDouble("limite_mei", 81000));
        if (o.has("das_mensal"))
            e.putFloat("das_mensal", (float) o.optDouble("das_mensal", 0));
        JSONObject avisos = o.optJSONObject("avisos");
        if (avisos != null)
            for (String k : new String[]{"avisos_sistema", "aviso_vencendo",
                    "aviso_estoque", "aviso_premio", "aviso_pedidos",
                    "aviso_liberacao", "aviso_contratos"})
                if (avisos.has(k)) e.putBoolean(k, avisos.optBoolean(k, true));
        e.apply();
    }

    // ---------- anexos / comprovantes ----------
    private File pastaAnexos() {
        File p = new File(ctx.getFilesDir(), "anexos");
        if (!p.exists()) p.mkdirs();
        return p;
    }

    private void sincronizarAnexos(boolean podeEscrever) throws Exception {
        Set<String> nomes = new HashSet<>();
        SQLiteDatabase s = db.getReadableDatabase();
        for (String sql : new String[]{
                "SELECT anexo_nome FROM lancamentos WHERE anexo_nome<>''",
                "SELECT comprovante_nome FROM pagamentos WHERE comprovante_nome<>''"}) {
            Cursor c = s.rawQuery(sql, null);
            while (c.moveToNext()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) nomes.add(n);
            }
            c.close();
        }
        for (String nome : nomes) {
            String seguro = nome.replaceAll("[^A-Za-z0-9._-]", "_");
            File arq = new File(pastaAnexos(), seguro);
            String caminho = "/storage/v1/object/anexos/" + uid + "/" + seguro;
            if (arq.exists() && podeEscrever) {
                if (arq.length() > 10 * 1024 * 1024) continue; // grande: fica local
                Resp r = httpBytes("POST", caminho,
                        Files.readAllBytes(arq.toPath()), "application/octet-stream");
                if (r.codigo >= 400 && r.codigo != 409)
                    throw new Exception("enviar anexo (" + r.codigo + ")");
            } else if (!arq.exists()) {
                Resp r = httpBytes("GET", caminho, null, null);
                if (r.codigo == 200 && r.bytes != null) {
                    try (FileOutputStream out = new FileOutputStream(arq)) {
                        out.write(r.bytes);
                    }
                }
            }
        }
    }

    // ---------- backup: local rotativo + nuvem ----------
    public File pastaBackupsLocais() {
        File p = new File(ctx.getFilesDir(), "backups-auto");
        if (!p.exists()) p.mkdirs();
        return p;
    }

    /** Cópia local automática (diária, mantém as últimas 7). */
    public void backupLocalSePreciso() {
        long ultimo = prefs.getLong("backup_local_ms", 0);
        if (System.currentTimeMillis() - ultimo < 24L * 60 * 60 * 1000) return;
        Executors.newSingleThreadExecutor().execute(() -> {
            try { backupLocalAgora(); } catch (Exception ignored) { }
        });
    }

    public File backupLocalAgora() throws Exception {
        String json = Backup.exportar(db, prefs, pastaAnexos());
        // cifrada com a chave do aparelho: fora daqui, o arquivo não abre
        String envelope = CriptoBackup.cifrarComChaveDoAparelho(
                json, Conta.chaveDoAparelho("erpocket_backup_local"));
        String nome = "erpocket-backup-"
                + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date())
                + ".json";
        File arq = new File(pastaBackupsLocais(), nome);
        Files.write(arq.toPath(), envelope.getBytes(StandardCharsets.UTF_8));
        File[] todos = pastaBackupsLocais().listFiles(
                (d, n) -> n.startsWith("erpocket-backup-") && n.endsWith(".json"));
        if (todos != null && todos.length > 7) {
            Arrays.sort(todos, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (int i = 0; i < todos.length - 7; i++) todos[i].delete();
        }
        prefs.edit().putLong("backup_local_ms", System.currentTimeMillis()).apply();
        return arq;
    }

    public List<File> backupsLocais() {
        File[] todos = pastaBackupsLocais().listFiles(
                (d, n) -> n.startsWith("erpocket-backup-") && n.endsWith(".json"));
        List<File> out = new ArrayList<>();
        if (todos != null) {
            Arrays.sort(todos, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            out.addAll(Arrays.asList(todos));
        }
        return out;
    }

    /** Abre uma cópia automática deste aparelho (antiga, sem cifra, também). */
    public String decifrarBackupLocal(String texto) throws Exception {
        if (CriptoBackup.ehDoAparelho(texto))
            return CriptoBackup.decifrarComChaveDoAparelho(
                    texto, Conta.chaveDoAparelho("erpocket_backup_local"));
        return texto; // cópia antiga, anterior à v0.11
    }

    // ---------- senha do backup na nuvem (definida uma vez) ----------

    public boolean temSenhaBackupNuvem() {
        return !prefs.getString("backup_nuvem_senha", "").isEmpty();
    }

    /** Guarda a senha cifrada pela chave do aparelho (nunca em claro). */
    public void definirSenhaBackupNuvem(String senha) throws Exception {
        String envelope = CriptoBackup.cifrarComChaveDoAparelho(
                senha, Conta.chaveDoAparelho("erpocket_backup_nuvem"));
        prefs.edit().putString("backup_nuvem_senha", envelope).apply();
    }

    /** Senha guardada neste aparelho, ou "" se não definida/ilegível. */
    public String senhaBackupNuvem() {
        try {
            String envelope = prefs.getString("backup_nuvem_senha", "");
            if (envelope.isEmpty()) return "";
            return CriptoBackup.decifrarComChaveDoAparelho(
                    envelope, Conta.chaveDoAparelho("erpocket_backup_nuvem"));
        } catch (Exception e) { return ""; }
    }

    private void backupNuvemSePreciso() throws Exception {
        long ultimo = prefs.getLong("backup_nuvem_ms", 0);
        if (System.currentTimeMillis() - ultimo < 24L * 60 * 60 * 1000) return;
        backupNuvemAgora();
    }

    /**
     * Sobe o backup pro bucket privado (1 arquivo por dia), cifrado
     * com a senha de backup. Sem senha definida não sobe nada:
     * backup aberto na nuvem, nunca.
     */
    public void backupNuvemAgora() throws Exception {
        String senha = senhaBackupNuvem();
        if (senha.isEmpty())
            throw new IllegalStateException("backup na nuvem pausado: defina a "
                    + "senha do backup em Configurações → Nuvem e backup");
        if (token.isEmpty()) { token = conta.tokenValido(); uid = conta.uid(); }
        String json = Backup.exportar(db, prefs, pastaAnexos());
        String envelope = CriptoBackup.cifrarComSenha(json, senha);
        String nome = "erpocket-backup-" + Db.hoje() + "-protegido.json";
        Resp r = httpBytes("POST",
                "/storage/v1/object/backups/" + uid + "/" + nome,
                envelope.getBytes(StandardCharsets.UTF_8), "application/json");
        exigirOk(r, "backup na nuvem");
        prefs.edit().putLong("backup_nuvem_ms", System.currentTimeMillis()).apply();
    }

    /** Lista backups na nuvem (mais novo primeiro). Thread de fundo. */
    public List<String> listarBackupsNuvem() throws Exception {
        if (token.isEmpty()) { token = conta.tokenValido(); uid = conta.uid(); }
        JSONObject corpo = new JSONObject();
        corpo.put("prefix", uid);
        corpo.put("limit", 100);
        corpo.put("sortBy", new JSONObject().put("column", "name").put("order", "desc"));
        Resp r = http("POST", "/storage/v1/object/list/backups",
                corpo.toString(), "application/json", null);
        exigirOk(r, "listar backups da nuvem");
        JSONArray arr = new JSONArray(r.corpo.isEmpty() ? "[]" : r.corpo);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            String nome = arr.getJSONObject(i).optString("name", "");
            if (nome.endsWith(".json")) out.add(nome);
        }
        return out;
    }

    /** Baixa um backup da nuvem e devolve o JSON. Thread de fundo. */
    public String baixarBackupNuvem(String nome) throws Exception {
        if (token.isEmpty()) { token = conta.tokenValido(); uid = conta.uid(); }
        String seguro = nome.replaceAll("[^A-Za-z0-9._-]", "_");
        Resp r = httpBytes("GET",
                "/storage/v1/object/backups/" + uid + "/" + seguro, null, null);
        exigirOk(r, "baixar backup da nuvem");
        return r.corpo;
    }

    private void erro(Callback cb, String m) {
        if (cb != null) main.post(() -> cb.erro(m));
    }
}

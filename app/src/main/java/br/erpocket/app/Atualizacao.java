package br.erpocket.app;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

/**
 * Atualização + configuração remota (v0.9).
 *
 * Fora da Play Store, o Android exige que o usuário confirme a
 * instalação de qualquer atualização — não existe update silencioso
 * legítimo. O que dá pra fazer (e está feito): o app verifica sozinho
 * se há versão nova, avisa dentro do app e baixa+abre o instalador
 * com 1 toque, sem o cliente caçar link. O caminho definitivo sem
 * atrito é a Play Store (fase seguinte, paga pela receita).
 *
 * Fontes, nesta ordem:
 * 1. Tabela config_app no Supabase (leitura pública): versao_minima,
 *    versao_atual, url_apk, mensagem_manutencao, recursos (flags).
 *    Permite mudar comportamento/texto e forçar atualização mínima
 *    sem publicar versão nova. Se a tabela ainda não existir no
 *    servidor (migração supabase-sync-v09.sql), cai pra fonte 2.
 * 2. Release mais recente do GitHub (API pública).
 *
 * Feature flags lidas daqui: recurso("sync"), recurso("pix") etc.
 * Padrão sem config remota: tudo ligado como hoje.
 */
public class Atualizacao {

    public static class Info {
        public String versaoAtual = "";     // mais nova disponível
        public String versaoMinima = "";    // abaixo disso, precisa atualizar
        public String urlApk = "";
        public String mensagem = "";        // manutenção/aviso remoto
        public boolean temNova;
        public boolean obrigatoria;
    }

    public interface Callback {
        void ok(Info info);
        void erro(String mensagemPtBr);
    }

    private final Context ctx;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());

    public Atualizacao(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = ctx.getSharedPreferences("erpocket", Context.MODE_PRIVATE);
    }

    public String versaoInstalada() { return versaoInstalada(ctx); }

    /**
     * Versão real do pacote instalado (versionName do manifesto).
     * Nunca usar constante manual aqui: na v0.10 a constante ficou
     * "0.9" e o aviso de atualização nunca sumia (bug 15/12/2026).
     */
    public static String versaoInstalada(Context ctx) {
        try {
            String v = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
            if (v != null && !v.isEmpty()) return v;
        } catch (Exception ignored) { }
        return Backup.VERSAO_APP;
    }

    /** Flag remota com padrão ligado (sem config = comportamento atual). */
    public boolean recurso(String nome) {
        try {
            String json = prefs.getString("config_app_json", "");
            if (json.isEmpty()) return true;
            JSONObject recursos = new JSONObject(json).optJSONObject("recursos");
            if (recursos == null || !recursos.has(nome)) return true;
            return recursos.optBoolean(nome, true);
        } catch (Exception e) { return true; }
    }

    public String mensagemRemota() {
        try {
            String json = prefs.getString("config_app_json", "");
            if (json.isEmpty()) return "";
            return new JSONObject(json).optString("mensagem_manutencao", "");
        } catch (Exception e) { return ""; }
    }

    /** Compara "0.9" < "0.10" < "1.0" numericamente. */
    static int compararVersoes(String a, String b) {
        String[] pa = a.replaceAll("[^0-9.]", "").split("\\.");
        String[] pb = b.replaceAll("[^0-9.]", "").split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length && !pa[i].isEmpty() ? Integer.parseInt(pa[i]) : 0;
            int vb = i < pb.length && !pb[i].isEmpty() ? Integer.parseInt(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    /** Verifica atualização/config (thread de fundo; callback na principal). */
    public void verificar(Callback cb) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                Info info = verificarInterno();
                if (cb != null) main.post(() -> cb.ok(info));
            } catch (Exception ex) {
                if (cb != null) main.post(() -> cb.erro(
                        "Não consegui verificar atualizações agora. "
                        + "Confira a internet e tente de novo."));
            }
        });
    }

    /** Versão síncrona pra janela de manutenção (já em thread de fundo). */
    public Info verificarInterno() throws Exception {
        Info info = null;
        try {
            info = daConfigRemota();
        } catch (Exception ignored) {
            // tabela ainda não criada no servidor: usa o GitHub
        }
        if (info == null || info.versaoAtual.isEmpty()) info = doGitHub();
        String instalada = versaoInstalada();
        info.temNova = !info.versaoAtual.isEmpty()
                && compararVersoes(info.versaoAtual, instalada) > 0;
        info.obrigatoria = !info.versaoMinima.isEmpty()
                && compararVersoes(info.versaoMinima, instalada) > 0;
        prefs.edit()
                .putString("update_versao", info.versaoAtual)
                .putString("update_url", info.urlApk)
                .putBoolean("update_obrigatoria", info.obrigatoria)
                .putLong("update_verificado_ms", System.currentTimeMillis())
                .apply();
        return info;
    }

    private Info daConfigRemota() throws Exception {
        String corpo = get(Conta.SUPABASE_URL
                + "/rest/v1/config_app?select=*&limit=1", true);
        JSONArray arr = new JSONArray(corpo.isEmpty() ? "[]" : corpo);
        if (arr.length() == 0) return null;
        JSONObject o = arr.getJSONObject(0);
        prefs.edit().putString("config_app_json", o.toString()).apply();
        Info info = new Info();
        info.versaoAtual = o.optString("versao_atual", "");
        info.versaoMinima = o.optString("versao_minima", "");
        info.urlApk = o.optString("url_apk", "");
        info.mensagem = o.optString("mensagem_manutencao", "");
        return info;
    }

    private Info doGitHub() throws Exception {
        String corpo = get("https://api.github.com/repos/NicolasSugai/"
                + "erpocket/releases/latest", false);
        JSONObject o = new JSONObject(corpo);
        Info info = new Info();
        info.versaoAtual = o.optString("tag_name", "").replaceFirst("^v", "");
        JSONArray assets = o.optJSONArray("assets");
        if (assets != null)
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String nome = a.optString("name", "");
                if (nome.endsWith(".apk")) {
                    info.urlApk = a.optString("browser_download_url", "");
                    break;
                }
            }
        return info;
    }

    private String get(String url, boolean supabase) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(20000);
        con.setRequestProperty("Accept", "application/json");
        con.setRequestProperty("User-Agent", "Erpocket-Android");
        if (supabase) {
            con.setRequestProperty("apikey", Conta.SUPABASE_KEY);
            con.setRequestProperty("Authorization", "Bearer " + Conta.SUPABASE_KEY);
        }
        int codigo = con.getResponseCode();
        InputStream in = codigo >= 400 ? con.getErrorStream() : con.getInputStream();
        StringBuilder sb = new StringBuilder();
        if (in != null)
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = br.readLine()) != null) sb.append(linha);
            }
        con.disconnect();
        if (codigo >= 400) throw new Exception("http " + codigo);
        return sb.toString();
    }

    /**
     * Baixa o APK e abre o instalador do Android (1 toque do usuário
     * confirma — exigência do sistema fora da loja).
     */
    /** Só instala APK do mesmo pacote e assinado com a mesma chave. */
    private void verificarAssinatura(File apk) throws Exception {
        PackageManager pm = ctx.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo novo = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        PackageInfo atual = pm.getPackageInfo(ctx.getPackageName(), flags);
        if (novo == null || !ctx.getPackageName().equals(novo.packageName))
            throw new Exception("pacote da atualização não confere");
        java.util.Set<String> a = assinaturas(atual), b = assinaturas(novo);
        if (a.isEmpty() || !a.equals(b))
            throw new Exception("assinatura da atualização não confere");
    }
    private java.util.Set<String> assinaturas(PackageInfo info) throws Exception {
        java.util.Set<String> out = new java.util.HashSet<>();
        Signature[] sigs;
        if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null)
            sigs = info.signingInfo.getApkContentsSigners();
        else sigs = info.signatures;
        if (sigs == null) return out;
        for (Signature sig : sigs) {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(sig.toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte x : hash) sb.append(String.format("%02x", x));
            out.add(sb.toString());
        }
        return out;
    }

    public void baixarEInstalar(String urlApk, Callback cb) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                URL destino = new URL(urlApk);
                String host = destino.getHost();
                if (!"https".equalsIgnoreCase(destino.getProtocol())
                        || !("github.com".equals(host)
                        || host.endsWith(".githubusercontent.com")))
                    throw new Exception("url de atualização não confiável");
                File pasta = new File(ctx.getCacheDir(), "backups");
                if (!pasta.exists()) pasta.mkdirs();
                File apk = new File(pasta, "erpocket-atualizacao.apk");
                HttpURLConnection con = (HttpURLConnection)
                        new URL(urlApk).openConnection();
                con.setConnectTimeout(20000);
                con.setReadTimeout(120000);
                con.setRequestProperty("User-Agent", "Erpocket-Android");
                con.setInstanceFollowRedirects(true);
                int codigo = con.getResponseCode();
                if (codigo >= 400) throw new Exception("http " + codigo);
                try (InputStream in = con.getInputStream();
                     FileOutputStream out = new FileOutputStream(apk)) {
                    byte[] pedaco = new byte[16384];
                    int n;
                    while ((n = in.read(pedaco)) > 0) out.write(pedaco, 0, n);
                }
                con.disconnect();
                if (apk.length() < 50000) throw new Exception("apk pequeno demais");
                verificarAssinatura(apk);
                Uri uri = BackupProvider.uriPara(apk);
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(uri, "application/vnd.android.package-archive");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                if (cb != null) main.post(() -> cb.ok(new Info()));
            } catch (Exception ex) {
                if (cb != null) main.post(() -> cb.erro(
                        "Não consegui baixar a atualização agora. "
                        + "Confira a internet e tente de novo."));
            }
        });
    }
}

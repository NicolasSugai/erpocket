package br.erpocket.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Conta e plano (v0.8.1) — Supabase Auth + RPC meu_plano.
 *
 * Acesso só para aprovados: não há cadastro no app (cadastro público
 * desligado no backend). O Nicolas aprova, a pessoa recebe e-mail +
 * senha temporária e troca a senha no primeiro acesso.
 *
 * A internet é usada SÓ para conta/plano. Os dados do negócio seguem
 * locais nesta fase (sync é fase seguinte). A última validação do
 * plano fica em cache: offline, o app continua funcionando e só
 * revalida quando houver rede. Graça offline: até 30 dias desde a
 * última validação — nunca além do vencimento do plano. Vencido ou
 * sem permissão de editar = somente leitura (consulta e backup
 * sempre liberados; nada é apagado).
 *
 * Tokens ficam cifrados com chave do AndroidKeyStore (AES-GCM).
 */
public class Conta {

    static final String SUPABASE_URL = "https://xqvlordqozyhqsvzovcb.supabase.co";
    // Chave pública (publishable): pode ir no app por desenho; quem
    // protege os dados é o RLS + login. Nunca a service_role aqui.
    static final String SUPABASE_KEY = "sb_publishable_8K_oHbfDS1PnuesJyIssdw_tkmGHTsN";

    public static final String WHATSAPP_CONTATO = "5511970435556";
    public static final String EMAIL_CONTATO = "devsugainicolasd@gmail.com";

    /** Dias que o cache do plano vale offline antes de pedir rede. */
    static final long GRACA_OFFLINE_MS = 30L * 24 * 60 * 60 * 1000;

    public static class Plano {
        public String plano = "";       // antecipado|cortesia|gratis|pro
        public String status = "";      // ativa|graca|cortesia|expirada|...
        public String inicio = "";      // ISO
        public String fim = "";         // ISO ou vazio (sem fim)
        public boolean podeEditar;
        public boolean deveTrocarSenha;
        public boolean semPlano;        // logou, mas nenhuma assinatura
        public long validadoEm;         // epoch ms da última validação

        public String nomeBonito() {
            switch (plano) {
                case "antecipado": return "Acesso Antecipado";
                case "cortesia": return "Cortesia";
                case "pro": return "Pro";
                case "gratis": return "Grátis";
                default: return semPlano ? "Sem plano ativo" : plano;
            }
        }
        /** Dias restantes até o fim (null = sem vencimento). */
        public Integer diasRestantes() { return diasAte(fim, System.currentTimeMillis()); }
        public boolean vencido() {
            Integer d = diasRestantes();
            return d != null && d <= 0 && parseIso(fim) <= System.currentTimeMillis();
        }
    }

    public interface Callback {
        void ok(Plano plano);
        void erro(String mensagemPtBr);
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());

    // Só em memória (nunca gravado): senha usada no login atual, pra
    // impedir trocar a temporária por ela mesma; e senha já alterada
    // aguardando a confirmação da flag no servidor (retry sem refazer
    // a troca). Limpos ao sair/bloquear e ao concluir a troca.
    private volatile String senhaDoLoginAtual = "";
    private volatile String senhaAlteradaAguardandoConfirmacao = "";

    public Conta(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    private SharedPreferences prefs() {
        return ctx.getSharedPreferences("conta", Context.MODE_PRIVATE);
    }

    // ---------- estado local ----------
    public boolean logado() { return !refreshToken().isEmpty(); }
    public String email() { return prefs().getString("email", ""); }

    public Plano planoCache() {
        String json = prefs().getString("plano_json", "");
        if (json.isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(json);
            Plano p = new Plano();
            p.plano = o.optString("plano"); p.status = o.optString("status");
            p.inicio = o.optString("inicio"); p.fim = o.optString("fim");
            p.podeEditar = o.optBoolean("pode_editar");
            p.deveTrocarSenha = o.optBoolean("deve_trocar_senha");
            p.semPlano = o.optBoolean("sem_plano");
            p.validadoEm = o.optLong("validado_em");
            return p;
        } catch (Exception e) { return null; }
    }

    private void salvarPlano(Plano p) {
        try {
            JSONObject o = new JSONObject();
            o.put("plano", p.plano); o.put("status", p.status);
            o.put("inicio", p.inicio); o.put("fim", p.fim);
            o.put("pode_editar", p.podeEditar);
            o.put("deve_trocar_senha", p.deveTrocarSenha);
            o.put("sem_plano", p.semPlano);
            o.put("validado_em", p.validadoEm);
            prefs().edit().putString("plano_json", o.toString()).apply();
        } catch (Exception ignored) { }
    }

    /**
     * Pode criar/editar agora? Usa o cache da última validação.
     * Sem cache (nunca validou) ou cache velho demais offline = não.
     * Vencimento sempre respeitado, mesmo dentro da graça.
     */
    public boolean podeEditarAgora() {
        Plano p = planoCache();
        return p != null && podeEditarCache(p, System.currentTimeMillis());
    }

    static boolean podeEditarCache(Plano p, long agoraMs) {
        if (p == null || p.semPlano || !p.podeEditar) return false;
        long fim = parseIso(p.fim);
        if (fim > 0 && fim <= agoraMs) return false;
        return agoraMs - p.validadoEm <= GRACA_OFFLINE_MS;
    }

    public boolean deveTrocarSenha() {
        Plano p = planoCache();
        return p != null && p.deveTrocarSenha;
    }

    // ---------- datas ISO (testável sem Android) ----------
    /** "2027-12-15T14:00:00.123456+00:00" -> epoch ms (0 se vazio/inválido). */
    static long parseIso(String iso) {
        if (iso == null || iso.isEmpty() || "null".equals(iso)) return 0;
        try {
            String s = iso.trim();
            // normaliza fração e fuso para o SimpleDateFormat
            s = s.replaceAll("\\.\\d+", "");
            if (s.endsWith("Z")) s = s.substring(0, s.length() - 1) + "+0000";
            else s = s.replaceAll("([+-]\\d{2}):(\\d{2})$", "$1$2");
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = f.parse(s);
            return d == null ? 0 : d.getTime();
        } catch (Exception e) { return 0; }
    }

    static Integer diasAte(String fimIso, long agoraMs) {
        long fim = parseIso(fimIso);
        if (fim <= 0) return null;
        double dias = (fim - agoraMs) / 86400000.0;
        return (int) Math.max(0, Math.ceil(dias));
    }

    public static String dataBonita(String iso) {
        long ms = parseIso(iso);
        if (ms <= 0) return "";
        return new SimpleDateFormat("dd/MM/yyyy", new Locale("pt", "BR")).format(new Date(ms));
    }

    // ---------- tokens cifrados (AndroidKeyStore) ----------
    private String accessToken() { return decifrar(prefs().getString("access", "")); }
    private String refreshToken() { return decifrar(prefs().getString("refresh", "")); }

    private void salvarSessao(JSONObject sessao, String email) throws Exception {
        SharedPreferences.Editor e = prefs().edit();
        e.putString("access", cifrar(sessao.getString("access_token")));
        e.putString("refresh", cifrar(sessao.getString("refresh_token")));
        long expira = System.currentTimeMillis()
                + sessao.optLong("expires_in", 3600) * 1000L;
        e.putLong("access_expira_em", expira);
        if (email != null && !email.isEmpty()) e.putString("email", email);
        JSONObject user = sessao.optJSONObject("user");
        if (user != null) {
            e.putString("uid", user.optString("id"));
            String em = user.optString("email");
            if (!em.isEmpty()) e.putString("email", em);
        }
        e.apply();
    }

    private SecretKey chaveKeyStore() throws Exception {
        return chaveDoAparelho("erpocket_conta");
    }

    /** Chave AES-GCM do AndroidKeyStore: nasce e morre neste aparelho. */
    static SecretKey chaveDoAparelho(String alias) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(alias)) {
            KeyGenerator kg = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(alias,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            return kg.generateKey();
        }
        return (SecretKey) ks.getKey(alias, null);
    }

    private String cifrar(String texto) {
        if (texto == null || texto.isEmpty()) return "";
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, chaveKeyStore());
            byte[] iv = c.getIV();
            byte[] dados = c.doFinal(texto.getBytes(StandardCharsets.UTF_8));
            return "v1:" + Base64.encodeToString(iv, Base64.NO_WRAP)
                    + ":" + Base64.encodeToString(dados, Base64.NO_WRAP);
        } catch (Exception e) {
            // Aparelho sem KeyStore funcional: guarda em prefs privado
            // (MODE_PRIVATE) para não travar o usuário fora da conta.
            return "v0:" + Base64.encodeToString(
                    texto.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        }
    }

    private String decifrar(String guardado) {
        if (guardado == null || guardado.isEmpty()) return "";
        try {
            if (guardado.startsWith("v0:"))
                return new String(Base64.decode(guardado.substring(3), Base64.NO_WRAP),
                        StandardCharsets.UTF_8);
            String[] partes = guardado.split(":");
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, chaveKeyStore(),
                    new GCMParameterSpec(128, Base64.decode(partes[1], Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(partes[2], Base64.NO_WRAP)),
                    StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }

    // ---------- HTTP ----------
    private static class Resposta { int codigo; String corpo = ""; }

    private Resposta http(String metodo, String caminho, JSONObject corpo,
                          String bearer) throws Exception {
        HttpURLConnection con = (HttpURLConnection)
                new URL(SUPABASE_URL + caminho).openConnection();
        con.setRequestMethod(metodo);
        con.setConnectTimeout(15000);
        con.setReadTimeout(20000);
        con.setRequestProperty("apikey", SUPABASE_KEY);
        con.setRequestProperty("Authorization",
                "Bearer " + (bearer == null || bearer.isEmpty() ? SUPABASE_KEY : bearer));
        con.setRequestProperty("Content-Type", "application/json");
        if (corpo != null) {
            con.setDoOutput(true);
            try (OutputStream os = con.getOutputStream()) {
                os.write(corpo.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        Resposta r = new Resposta();
        r.codigo = con.getResponseCode();
        InputStream in = r.codigo >= 400 ? con.getErrorStream() : con.getInputStream();
        if (in != null) {
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = br.readLine()) != null) sb.append(linha);
            }
            r.corpo = sb.toString();
        }
        con.disconnect();
        return r;
    }

    /** Erro do Supabase -> frase humana em pt-BR. */
    static String mensagemErro(int codigoHttp, String corpo) {
        String erro = "";
        try {
            JSONObject o = new JSONObject(corpo == null ? "{}" : corpo);
            erro = o.optString("error_code", o.optString("code", ""));
            if (erro.isEmpty()) erro = o.optString("msg", o.optString("message", ""));
        } catch (Exception ignored) { }
        String e = erro.toLowerCase(Locale.ROOT);
        if (e.contains("invalid_credentials") || e.contains("invalid login"))
            return "E-mail ou senha não conferem. Confira e tente de novo — "
                    + "a senha temporária é a que você recebeu na aprovação.";
        if (e.contains("email_not_confirmed"))
            return "Seu e-mail ainda não foi confirmado. Fale com a gente pelo "
                    + "WhatsApp que liberamos seu acesso.";
        if (e.contains("user_banned") || e.contains("banned"))
            return "Esta conta está bloqueada. Fale com a gente pelo WhatsApp.";
        if (e.contains("refresh_token") || codigoHttp == 401)
            return "Sua sessão expirou. Entre de novo com e-mail e senha.";
        if (codigoHttp == 429 || e.contains("rate"))
            return "Muitas tentativas seguidas. Espere um minutinho e tente de novo.";
        if (e.contains("same_password") || e.contains("different from the old"))
            return "A nova senha precisa ser diferente da senha atual "
                    + "(inclusive da temporária). Escolha outra.";
        if (e.contains("weak_password") || e.contains("password"))
            return "Essa senha é fraca demais. Use pelo menos 8 caracteres, "
                    + "com letras e números.";
        if (codigoHttp >= 500)
            return "O servidor tropeçou agora. Tente de novo em instantes — "
                    + "seus dados no aparelho estão intactos.";
        return "Não consegui completar agora. Confira sua internet e tente de novo.";
    }

    private String erroRede(Exception ex) {
        return "Sem internet ou servidor inacessível. Confira a conexão e "
                + "tente de novo — seus dados no aparelho estão intactos.";
    }

    // ---------- operações (assíncronas, callback na thread principal) ----------
    private void emBackground(Runnable r) {
        Executors.newSingleThreadExecutor().execute(r);
    }
    private void ok(Callback cb, Plano p) { main.post(() -> cb.ok(p)); }
    private void erro(Callback cb, String m) { main.post(() -> cb.erro(m)); }

    /** Login + consulta do plano. */
    public void entrar(String email, String senha, Callback cb) {
        emBackground(() -> {
            try {
                JSONObject corpo = new JSONObject();
                corpo.put("email", email.trim().toLowerCase(Locale.ROOT));
                corpo.put("password", senha);
                Resposta r = http("POST", "/auth/v1/token?grant_type=password", corpo, null);
                if (r.codigo >= 400) { erro(cb, mensagemErro(r.codigo, r.corpo)); return; }
                salvarSessao(new JSONObject(r.corpo), email);
                senhaDoLoginAtual = senha;
                senhaAlteradaAguardandoConfirmacao = "";
                Plano p = buscarPlano();
                salvarPlano(p);
                ok(cb, p);
            } catch (Exception ex) { erro(cb, erroRede(ex)); }
        });
    }

    /** Revalida sessão (refresh se preciso) + plano. Offline = erro de rede. */
    public void revalidar(Callback cb) {
        emBackground(() -> {
            try {
                garantirAccessToken();
                Plano p = buscarPlano();
                salvarPlano(p);
                ok(cb, p);
            } catch (SessaoExpirada ex) {
                limparSessao(false);
                erro(cb, "Sua sessão expirou. Entre de novo com e-mail e senha.");
            } catch (Exception ex) { erro(cb, erroRede(ex)); }
        });
    }

    private static class SessaoExpirada extends Exception { }

    private void garantirAccessToken() throws Exception {
        long expira = prefs().getLong("access_expira_em", 0);
        if (!accessToken().isEmpty()
                && System.currentTimeMillis() < expira - 60000) return;
        String refresh = refreshToken();
        if (refresh.isEmpty()) throw new SessaoExpirada();
        JSONObject corpo = new JSONObject();
        corpo.put("refresh_token", refresh);
        Resposta r = http("POST", "/auth/v1/token?grant_type=refresh_token", corpo, null);
        if (r.codigo >= 400) {
            if (r.codigo == 400 || r.codigo == 401) throw new SessaoExpirada();
            throw new Exception("refresh " + r.codigo);
        }
        salvarSessao(new JSONObject(r.corpo), null);
    }

    /** RPC meu_plano -> Plano (array vazio = sem assinatura). */
    private Plano buscarPlano() throws Exception {
        Resposta r = http("POST", "/rest/v1/rpc/meu_plano", new JSONObject(), accessToken());
        if (r.codigo == 401) throw new SessaoExpirada();
        if (r.codigo >= 400) throw new Exception("meu_plano " + r.codigo + " " + r.corpo);
        return parsePlano(new JSONArray(r.corpo));
    }

    static Plano parsePlano(JSONArray arr) {
        Plano p = new Plano();
        p.validadoEm = System.currentTimeMillis();
        if (arr == null || arr.length() == 0) {
            p.semPlano = true;
            p.podeEditar = false;
            return p;
        }
        JSONObject o = arr.optJSONObject(0);
        if (o == null) { p.semPlano = true; return p; }
        p.plano = textoOuVazio(o, "plano");
        p.status = textoOuVazio(o, "status");
        p.inicio = textoOuVazio(o, "inicio");
        p.fim = textoOuVazio(o, "fim");
        p.podeEditar = o.optBoolean("pode_editar");
        p.deveTrocarSenha = o.optBoolean("deve_trocar_senha");
        return p;
    }

    private static String textoOuVazio(JSONObject o, String chave) {
        if (o.isNull(chave)) return "";
        String v = o.optString(chave, "");
        return "null".equals(v) ? "" : v;
    }

    /**
     * Troca de senha (obrigatória no 1º acesso) + limpa a flag no
     * perfil pela RPC marcar_senha_trocada (security definer: o
     * usuário não tem UPDATE direto em deve_trocar_senha/status).
     * Só finge sucesso se o servidor confirmar: se a senha mudar mas
     * a confirmação falhar, avisa e o retry (mesma senha) só repete
     * a confirmação, sem trocar a senha de novo.
     */
    public void trocarSenha(String novaSenha, Callback cb) {
        boolean jaAlterada = novaSenha != null
                && novaSenha.equals(senhaAlteradaAguardandoConfirmacao);
        if (!jaAlterada && novaSenha != null
                && !senhaDoLoginAtual.isEmpty()
                && novaSenha.equals(senhaDoLoginAtual)) {
            erro(cb, "A nova senha precisa ser diferente da senha "
                    + "temporária. Escolha outra.");
            return;
        }
        emBackground(() -> {
            try {
                garantirAccessToken();
                if (!jaAlterada) {
                    JSONObject corpo = new JSONObject();
                    corpo.put("password", novaSenha);
                    Resposta r = http("PUT", "/auth/v1/user", corpo, accessToken());
                    if (r.codigo >= 400) { erro(cb, mensagemErro(r.codigo, r.corpo)); return; }
                    senhaAlteradaAguardandoConfirmacao = novaSenha;
                }
                Resposta rpc = http("POST", "/rest/v1/rpc/marcar_senha_trocada",
                        new JSONObject(), accessToken());
                if (rpc.codigo == 401) throw new SessaoExpirada();
                if (rpc.codigo >= 400) {
                    erro(cb, "Sua senha foi alterada, mas não consegui confirmar "
                            + "a troca no servidor. Confira a internet e toque em "
                            + "\"Salvar minha senha\" de novo, com a mesma senha — "
                            + "não precisa inventar outra.");
                    return;
                }
                if (!"true".equals(rpc.corpo.trim())) {
                    erro(cb, "Sua senha foi alterada, mas não achei seu perfil "
                            + "para confirmar a troca. Fale com a gente pelo "
                            + "WhatsApp que resolvemos — sua senha nova já vale.");
                    return;
                }
                Plano p;
                try {
                    p = buscarPlano();
                } catch (SessaoExpirada ex) {
                    throw ex;
                } catch (Exception ex) {
                    erro(cb, "Sua senha foi alterada, mas não consegui confirmar "
                            + "seu plano agora. Confira a internet e toque em "
                            + "\"Salvar minha senha\" de novo, com a mesma senha.");
                    return;
                }
                if (p.deveTrocarSenha) {
                    erro(cb, "Sua senha foi alterada, mas o servidor ainda pede "
                            + "a troca. Toque em \"Salvar minha senha\" de novo, "
                            + "com a mesma senha; se repetir, fale com a gente.");
                    return;
                }
                senhaAlteradaAguardandoConfirmacao = "";
                senhaDoLoginAtual = "";
                salvarPlano(p);
                ok(cb, p);
            } catch (SessaoExpirada ex) {
                limparSessao(false);
                erro(cb, "Sua sessão expirou. Entre de novo com e-mail e senha.");
            } catch (Exception ex) { erro(cb, erroRede(ex)); }
        });
    }

    // ---------- acesso pro sync (v0.9) ----------
    public String uid() { return prefs().getString("uid", ""); }

    /**
     * Access token válido (refresh se preciso), chamando da thread de
     * fundo do sync. Lança exceção se a sessão morreu ou sem rede —
     * quem chama trata como "tenta de novo depois", sem perder nada.
     */
    public String tokenValido() throws Exception {
        garantirAccessToken();
        String t = accessToken();
        if (t.isEmpty()) throw new Exception("sem sessao");
        return t;
    }

    /** Sair: encerra no servidor (best-effort) e limpa tudo local. */
    public void sair() {
        final String token = accessToken();
        emBackground(() -> {
            try { http("POST", "/auth/v1/logout", new JSONObject(), token); }
            catch (Exception ignored) { }
        });
        limparSessao(true);
    }

    /** Bloquear: exige login de novo, mas lembra o e-mail. */
    public void bloquear() { limparSessao(false); }

    private void limparSessao(boolean esquecerEmail) {
        senhaDoLoginAtual = "";
        senhaAlteradaAguardandoConfirmacao = "";
        SharedPreferences.Editor e = prefs().edit();
        e.remove("access").remove("refresh").remove("access_expira_em")
         .remove("uid").remove("plano_json");
        if (esquecerEmail) e.remove("email");
        e.apply();
    }
}

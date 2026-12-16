package br.erpocket.app;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Backup protegido por senha (v0.11) — pedido do dono: se o arquivo
 * for mandado sem querer pra alguém, ninguém abre sem a senha.
 *
 * Desenho:
 * - Exportar/compartilhar e backup na nuvem: envelope JSON com
 *   cabeçalho identificável + AES-256-GCM. A chave nasce da senha
 *   com PBKDF2-HMAC-SHA256 (600 mil iterações, sal aleatório de
 *   16 bytes, IV aleatório de 12 bytes). Sem dependência externa:
 *   PBKDF2 é implementado aqui com Mac (HmacSHA256 existe em todo
 *   Android; PBKDF2WithHmacSHA256 do sistema só do Android 8+ e o
 *   app roda do 7). Mesmo formato na versão web (WebCrypto).
 * - Cópia automática deste aparelho: AES-256-GCM com chave do
 *   AndroidKeyStore (nunca sai do aparelho) — restaura sem senha
 *   neste aparelho e é inútil fora dele.
 * - Senha errada = falha de autenticação do GCM = erro claro.
 *   Esqueceu a senha, o backup exportado não abre. Sem recuperação,
 *   sem porta dos fundos — é esse o ponto.
 *
 * Classe pura (sem Android) para ser testável fora do aparelho.
 */
public class CriptoBackup {

    public static final int ITERACOES = 600000;
    private static final int SAL_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int CHAVE_BITS = 256;
    private static final byte[] AAD_SENHA =
            "erpocket-backup-cifrado-v1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] AAD_APARELHO =
            "erpocket-backup-aparelho-v1".getBytes(StandardCharsets.UTF_8);

    /** Senha errada (ou arquivo adulterado): mensagem pronta pro usuário. */
    public static class SenhaErrada extends Exception {
        public SenhaErrada() {
            super("Senha incorreta. Confira e tente de novo — "
                    + "sem a senha certa, esse backup não abre.");
        }
    }

    // ---------- envelope com senha (exportar / nuvem / web) ----------

    public static String cifrarComSenha(String json, String senha) throws Exception {
        SecureRandom aleatorio = new SecureRandom();
        byte[] sal = new byte[SAL_BYTES];
        byte[] iv = new byte[IV_BYTES];
        aleatorio.nextBytes(sal);
        aleatorio.nextBytes(iv);
        SecretKey chave = derivar(senha, sal, ITERACOES);
        byte[] dados = cifrar(json.getBytes(StandardCharsets.UTF_8), chave, iv, AAD_SENHA);
        return "{\n"
                + "  \"app\": \"erpocket\",\n"
                + "  \"backup_cifrado\": 1,\n"
                + "  \"algoritmo\": \"AES-256-GCM\",\n"
                + "  \"kdf\": \"PBKDF2-HMAC-SHA256\",\n"
                + "  \"iteracoes\": " + ITERACOES + ",\n"
                + "  \"sal\": \"" + base64(sal) + "\",\n"
                + "  \"iv\": \"" + base64(iv) + "\",\n"
                + "  \"dados\": \"" + base64(dados) + "\"\n"
                + "}\n";
    }

    public static boolean ehCifradoComSenha(String texto) {
        return texto != null && texto.contains("\"backup_cifrado\"");
    }

    public static String decifrarComSenha(String envelope, String senha)
            throws SenhaErrada {
        try {
            int iteracoes = inteiro(envelope, "iteracoes");
            // teto de sanidade: arquivo adulterado não trava o aparelho
            if (iteracoes < 10000 || iteracoes > 5000000) throw new SenhaErrada();
            byte[] sal = desbase64(texto(envelope, "sal"));
            byte[] iv = desbase64(texto(envelope, "iv"));
            byte[] dados = desbase64(texto(envelope, "dados"));
            SecretKey chave = derivar(senha, sal, iteracoes);
            byte[] claro = decifrar(dados, chave, iv, AAD_SENHA);
            return new String(claro, StandardCharsets.UTF_8);
        } catch (SenhaErrada e) {
            throw e;
        } catch (Exception e) {
            throw new SenhaErrada();
        }
    }

    // ---------- envelope do aparelho (cópia automática local) ----------

    public static String cifrarComChaveDoAparelho(String json, SecretKey chave)
            throws Exception {
        byte[] iv = new byte[IV_BYTES];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, chave, new GCMParameterSpec(128, iv));
        c.updateAAD(AAD_APARELHO);
        byte[] dados = c.doFinal(json.getBytes(StandardCharsets.UTF_8));
        // AndroidKeyStore pode trocar o IV: usa o que a cifra usou de fato
        byte[] ivReal = c.getIV();
        return "{\n"
                + "  \"app\": \"erpocket\",\n"
                + "  \"backup_aparelho\": 1,\n"
                + "  \"algoritmo\": \"AES-256-GCM\",\n"
                + "  \"iv\": \"" + base64(ivReal) + "\",\n"
                + "  \"dados\": \"" + base64(dados) + "\"\n"
                + "}\n";
    }

    public static boolean ehDoAparelho(String texto) {
        return texto != null && texto.contains("\"backup_aparelho\"");
    }

    public static String decifrarComChaveDoAparelho(String envelope, SecretKey chave)
            throws Exception {
        byte[] iv = desbase64(texto(envelope, "iv"));
        byte[] dados = desbase64(texto(envelope, "dados"));
        return new String(decifrar(dados, chave, iv, AAD_APARELHO),
                StandardCharsets.UTF_8);
    }

    // ---------- primitivas ----------

    private static byte[] cifrar(byte[] claro, SecretKey chave, byte[] iv, byte[] aad)
            throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, chave, new GCMParameterSpec(128, iv));
        c.updateAAD(aad);
        return c.doFinal(claro);
    }

    private static byte[] decifrar(byte[] dados, SecretKey chave, byte[] iv, byte[] aad)
            throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, chave, new GCMParameterSpec(128, iv));
        c.updateAAD(aad);
        return c.doFinal(dados); // AEADBadTagException se senha errada/adulterado
    }

    /** PBKDF2-HMAC-SHA256 (RFC 2898) sem depender da versão do Android. */
    static SecretKey derivar(String senha, byte[] sal, int iteracoes) throws Exception {
        byte[] senhaBytes = senha.getBytes(StandardCharsets.UTF_8);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(senhaBytes, "HmacSHA256"));
        int tamanhoHash = mac.getMacLength(); // 32
        int blocos = (CHAVE_BITS / 8 + tamanhoHash - 1) / tamanhoHash;
        byte[] chave = new byte[blocos * tamanhoHash];
        byte[] blocoSal = Arrays.copyOf(sal, sal.length + 4);
        for (int bloco = 1; bloco <= blocos; bloco++) {
            blocoSal[sal.length]     = (byte) (bloco >>> 24);
            blocoSal[sal.length + 1] = (byte) (bloco >>> 16);
            blocoSal[sal.length + 2] = (byte) (bloco >>> 8);
            blocoSal[sal.length + 3] = (byte) bloco;
            byte[] u = mac.doFinal(blocoSal);
            byte[] t = u.clone();
            for (int i = 1; i < iteracoes; i++) {
                u = mac.doFinal(u);
                for (int j = 0; j < t.length; j++) t[j] ^= u[j];
            }
            System.arraycopy(t, 0, chave, (bloco - 1) * tamanhoHash, tamanhoHash);
        }
        Arrays.fill(senhaBytes, (byte) 0);
        return new SecretKeySpec(
                Arrays.copyOf(chave, CHAVE_BITS / 8), "AES");
    }

    // ---------- envelope: leitura mínima dos campos ----------

    private static String texto(String envelope, String campo) {
        String marca = "\"" + campo + "\"";
        int i = envelope.indexOf(marca);
        if (i < 0) throw new IllegalArgumentException("campo ausente: " + campo);
        int abre = envelope.indexOf('"', envelope.indexOf(':', i) + 1);
        int fecha = envelope.indexOf('"', abre + 1);
        if (abre < 0 || fecha < 0)
            throw new IllegalArgumentException("campo inválido: " + campo);
        return envelope.substring(abre + 1, fecha);
    }

    private static int inteiro(String envelope, String campo) {
        String marca = "\"" + campo + "\"";
        int i = envelope.indexOf(marca);
        if (i < 0) throw new IllegalArgumentException("campo ausente: " + campo);
        int j = envelope.indexOf(':', i) + 1;
        while (j < envelope.length()
                && (envelope.charAt(j) == ' ' || envelope.charAt(j) == '\t')) j++;
        int k = j;
        while (k < envelope.length() && Character.isDigit(envelope.charAt(k))) k++;
        return Integer.parseInt(envelope.substring(j, k));
    }

    // ---------- Base64 próprio (java.util.Base64 só do Android 8+) ----------

    private static final String ALFABETO =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    static String base64(byte[] dados) {
        StringBuilder s = new StringBuilder((dados.length + 2) / 3 * 4);
        for (int i = 0; i < dados.length; i += 3) {
            int b0 = dados[i] & 0xFF;
            int b1 = i + 1 < dados.length ? dados[i + 1] & 0xFF : 0;
            int b2 = i + 2 < dados.length ? dados[i + 2] & 0xFF : 0;
            s.append(ALFABETO.charAt(b0 >>> 2));
            s.append(ALFABETO.charAt(((b0 & 3) << 4) | (b1 >>> 4)));
            s.append(i + 1 < dados.length
                    ? ALFABETO.charAt(((b1 & 0xF) << 2) | (b2 >>> 6)) : '=');
            s.append(i + 2 < dados.length ? ALFABETO.charAt(b2 & 0x3F) : '=');
        }
        return s.toString();
    }

    static byte[] desbase64(String texto) {
        String limpo = texto.replaceAll("[^A-Za-z0-9+/=]", "");
        int pad = limpo.endsWith("==") ? 2 : limpo.endsWith("=") ? 1 : 0;
        byte[] out = new byte[limpo.length() / 4 * 3 - pad];
        int o = 0;
        for (int i = 0; i < limpo.length(); i += 4) {
            int v = 0;
            for (int j = 0; j < 4; j++) {
                char c = limpo.charAt(i + j);
                v = (v << 6) | (c == '=' ? 0 : ALFABETO.indexOf(c));
            }
            if (o < out.length) out[o++] = (byte) (v >>> 16);
            if (o < out.length) out[o++] = (byte) (v >>> 8);
            if (o < out.length) out[o++] = (byte) v;
        }
        return out;
    }
}

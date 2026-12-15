package br.erpocket.app;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Pix (BR Code / EMV estatico) e boleto bancario: logica pura, sem Android.
 *
 * <p>Referencias: Manual de Padroes para Iniciacao do Pix (BCB) - BR Code
 * estatico no padrao EMVCo Merchant Presented Mode; linha digitavel de
 * boleto de cobranca (FEBRABAN), modulos 10 e 11.</p>
 */
public final class Pix {

    /**
     * Maior chave (ja normalizada) que cabe no BR Code: o campo 26 e
     * limitado a 99 caracteres e ja carrega o GUI "br.gov.bcb.pix"
     * (18) + o cabecalho do subcampo da chave (4). 99 - 22 = 77.
     */
    public static final int TAMANHO_MAX_CHAVE = 77;

    private Pix() {}

    // ------------------------------------------------------------------ Pix

    /**
     * Gera o copia-e-cola (BR Code estatico) de um Pix.
     *
     * @param chave  CPF, CNPJ, telefone, e-mail ou chave aleatoria (EVP);
     *               e normalizada por {@link #normalizarChave(String)}
     * @param nome   nome do recebedor (max. 25, maiusculas, sem acentos);
     *               vazio vira "RECEBEDOR"
     * @param cidade cidade do recebedor (max. 15, idem); vazia vira "BRASIL"
     * @param valor  valor em reais; se &lt;= 0 o campo 54 e omitido
     *               (quem paga digita o valor)
     * @param txid   identificador da transacao; sanitizado para
     *               [A-Za-z0-9] com max. 25; vazio vira "***"
     * @return payload EMV completo, ja com CRC16 no campo 63
     * @throws IllegalArgumentException se a chave for vazia/longa demais
     *                                  ou o valor for NaN/infinito
     */
    public static String copiaECola(String chave, String nome, String cidade,
                                    double valor, String txid) {
        String chaveNorm = normalizarChave(chave);
        if (chaveNorm.isEmpty()) {
            throw new IllegalArgumentException("chave Pix vazia");
        }
        if (chaveNorm.length() > TAMANHO_MAX_CHAVE) {
            throw new IllegalArgumentException(
                    "chave Pix longa demais (" + chaveNorm.length()
                            + " > " + TAMANHO_MAX_CHAVE + ")");
        }
        if (Double.isNaN(valor) || Double.isInfinite(valor)) {
            throw new IllegalArgumentException("valor invalido");
        }
        String nomeNorm = normalizarTexto(nome, 25);
        if (nomeNorm.isEmpty()) nomeNorm = "RECEBEDOR";
        String cidadeNorm = normalizarTexto(cidade, 15);
        if (cidadeNorm.isEmpty()) cidadeNorm = "BRASIL";
        String txidNorm = sanitizarTxid(txid);

        String conta = campo("00", "br.gov.bcb.pix") + campo("01", chaveNorm);
        StringBuilder sb = new StringBuilder();
        sb.append(campo("00", "01"));            // payload format indicator
        sb.append(campo("26", conta));           // merchant account (Pix)
        sb.append(campo("52", "0000"));          // MCC nao informado
        sb.append(campo("53", "986"));           // moeda: BRL
        if (valor > 0) {
            sb.append(campo("54", formatarValor(valor)));
        }
        sb.append(campo("58", "BR"));            // pais
        sb.append(campo("59", nomeNorm));        // recebedor
        sb.append(campo("60", cidadeNorm));      // cidade
        sb.append(campo("62", campo("05", txidNorm))); // additional data
        sb.append("6304");
        sb.append(String.format(Locale.US, "%04X", crc16(sb.toString())));
        return sb.toString();
    }

    /**
     * Confere um copia-e-cola Pix: estrutura EMV (TLV) integra, campos
     * obrigatorios presentes, GUI "br.gov.bcb.pix", moeda 986, pais BR e
     * CRC16 correto. Retorna false para null/vazio/adulterado.
     */
    public static boolean validarCopiaECola(String codigo) {
        if (codigo == null) return false;
        String s = codigo.trim();
        if (s.length() < 20) return false;
        java.util.Map<String, String> campos = lerCampos(s);
        if (campos == null) return false;
        if (!"01".equals(campos.get("00"))) return false;
        String conta = campos.get("26");
        if (conta == null) return false;
        java.util.Map<String, String> sub = lerCampos(conta);
        if (sub == null) return false;
        String gui = sub.get("00");
        if (gui == null || !gui.equalsIgnoreCase("br.gov.bcb.pix")) return false;
        String chave = sub.get("01");
        if (chave == null || chave.isEmpty()) return false;
        if (!campos.containsKey("52")) return false;
        if (!"986".equals(campos.get("53"))) return false;
        if (!"BR".equals(campos.get("58"))) return false;
        if (!campos.containsKey("59") || !campos.containsKey("60")) return false;
        String crc = campos.get("63");
        if (crc == null || crc.length() != 4) return false;
        // CRC cobre tudo ate o "6304" inclusive: o payload sem os 4 finais.
        String esperado = String.format(Locale.US, "%04X",
                crc16(s.substring(0, s.length() - 4)));
        return esperado.equalsIgnoreCase(crc);
    }

    /**
     * Chave Pix (subcampo 01 do campo 26) de um copia-e-cola, ou ""
     * se o codigo for invalido. Serve pra conferir se uma cobranca
     * guardada ainda aponta pra chave atual antes de reusar.
     */
    public static String chaveDoCodigo(String codigo) {
        if (codigo == null) return "";
        java.util.Map<String, String> campos = lerCampos(codigo.trim());
        if (campos == null) return "";
        String conta = campos.get("26");
        if (conta == null) return "";
        java.util.Map<String, String> sub = lerCampos(conta);
        if (sub == null) return "";
        String chave = sub.get("01");
        return chave == null ? "" : chave;
    }

    /**
     * Valor (campo 54) de um copia-e-cola, em reais.
     * Retorna 0 se o campo estiver ausente ou o codigo for invalido.
     */
    public static double valorDoCodigo(String codigo) {
        String bruto = extrairValor(codigo);
        if (bruto.isEmpty()) return 0;
        try {
            double v = Double.parseDouble(bruto);
            return (Double.isNaN(v) || Double.isInfinite(v) || v < 0) ? 0 : v;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Campo 54 cru ("123.45") de um copia-e-cola, ou "" se ausente/invalido.
     */
    public static String extrairValor(String codigo) {
        if (codigo == null) return "";
        java.util.Map<String, String> campos = lerCampos(codigo.trim());
        if (campos == null) return "";
        String v = campos.get("54");
        return v == null ? "" : v;
    }

    /**
     * Normaliza a chave Pix:
     * e-mail em minusculas; CPF/CNPJ so digitos; telefone vira +55DDDnumero
     * (10/11 digitos, ou ja com 55 na frente); chave aleatoria como esta.
     *
     * <p>Ambiguidade CPF x celular (ambos 11 digitos): se os digitos
     * fecham os verificadores de CPF, trata como CPF; senao, se o 3o
     * digito e 9 (celular), trata como telefone. Formatacao explicita
     * de CPF (###.###.###-##) ou de telefone (+55, parenteses) decide
     * antes dessa heuristica.</p>
     */
    public static String normalizarChave(String chave) {
        if (chave == null) return "";
        String s = chave.trim();
        if (s.isEmpty()) return "";
        if (s.contains("@")) return s.toLowerCase(Locale.US);
        String digitos = s.replaceAll("\\D", "");
        boolean soDigitosEPontuacao = s.matches("[0-9.+()\\-\\s/]+");
        if (!soDigitosEPontuacao) {
            return s; // chave aleatoria (EVP/UUID) ou outra: como esta
        }
        if (s.startsWith("+")) return "+" + digitos;
        if (s.matches("\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}")) return digitos; // CPF formatado
        if (s.contains("(")) { // telefone formatado (DDD) numero
            return digitos.length() <= 11 ? "+55" + digitos : "+" + digitos;
        }
        switch (digitos.length()) {
            case 10: // telefone fixo com DDD
                return "+55" + digitos;
            case 11: // CPF ou celular com DDD
                if (cpfValido(digitos)) return digitos;
                if (digitos.charAt(2) == '9') return "+55" + digitos;
                return digitos;
            case 12: // telefone com 55 (fixo)
            case 13: // telefone com 55 (celular)
                return digitos.startsWith("55") ? "+" + digitos : digitos;
            default: // 14 = CNPJ; demais tamanhos: so digitos
                return digitos;
        }
    }

    /** Sanitiza o txid: so [A-Za-z0-9], max. 25; vazio vira "***". */
    public static String sanitizarTxid(String txid) {
        if (txid == null) return "***";
        String s = txid.replaceAll("[^A-Za-z0-9]", "");
        if (s.length() > 25) s = s.substring(0, 25);
        return s.isEmpty() ? "***" : s;
    }

    /**
     * Maiusculas, sem acentos, so [A-Z0-9 ] (espacos colapsados),
     * truncado em {@code max} caracteres. Null vira "".
     */
    public static String normalizarTexto(String texto, int max) {
        if (texto == null) return "";
        String semAcento = Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        String s = semAcento.toUpperCase(Locale.US)
                .replaceAll("[^A-Z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (s.length() > max) s = s.substring(0, max).trim();
        return s;
    }

    /** CRC16-CCITT (polinomio 0x1021, init 0xFFFF, sem reflexao/xor final). */
    public static int crc16(String texto) {
        int crc = 0xFFFF;
        for (int i = 0; i < texto.length(); i++) {
            crc ^= (texto.charAt(i) & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
                crc &= 0xFFFF;
            }
        }
        return crc;
    }

    // --------------------------------------------------------------- Boleto

    /**
     * Valida boleto de cobranca: linha digitavel de 47 digitos (digitos
     * verificadores modulo 10 dos 3 campos + DAC modulo 11 do codigo de
     * barras reconstruido) ou codigo de barras de 44 digitos (DAC modulo
     * 11). Tolera espacos, pontos e hifens. Nao cobre arrecadacao
     * (48 digitos, comeca com 8).
     */
    public static boolean validarLinhaDigitavel(String linha) {
        String d = soDigitos(linha);
        if (d.length() == 44) return dacValido(d);
        if (d.length() != 47) return false;
        if (dvModulo10(d.substring(0, 9)) != d.charAt(9) - '0') return false;
        if (dvModulo10(d.substring(10, 20)) != d.charAt(20) - '0') return false;
        if (dvModulo10(d.substring(21, 31)) != d.charAt(31) - '0') return false;
        return dacValido(linhaParaCodigoBarras(d));
    }

    /**
     * Valor do boleto em reais (campo valor de 10 digitos / 100).
     * Retorna 0 se a linha/codigo for invalido. Valor 0 legitimo
     * (boleto sem valor) tambem retorna 0.
     */
    public static double valorDoBoleto(String linha) {
        if (!validarLinhaDigitavel(linha)) return 0;
        String d = soDigitos(linha);
        String campoValor = d.length() == 47
                ? d.substring(37, 47)   // ultimos 10 da linha digitavel
                : d.substring(9, 19);   // posicoes 10-19 do codigo de barras
        return Long.parseLong(campoValor) / 100.0;
    }

    /**
     * Formata a linha digitavel no padrao de exibicao:
     * "XXXXX.XXXXX XXXXX.XXXXXX XXXXX.XXXXXX X XXXXXXXXXXXXXX".
     * Aceita 47 digitos ou o codigo de barras de 44 (convertido antes).
     * Entrada de outro tamanho e devolvida como veio (trim).
     */
    public static String formatarLinhaDigitavel(String digitos) {
        if (digitos == null) return "";
        String d = soDigitos(digitos);
        if (d.length() == 44) d = codigoBarrasParaLinha(d);
        if (d.length() != 47) return digitos.trim();
        return d.substring(0, 5) + "." + d.substring(5, 10) + " "
                + d.substring(10, 15) + "." + d.substring(15, 21) + " "
                + d.substring(21, 26) + "." + d.substring(26, 32) + " "
                + d.charAt(32) + " " + d.substring(33, 47);
    }

    /** Converte codigo de barras (44) em linha digitavel (47, so digitos). */
    public static String codigoBarrasParaLinha(String codigoBarras) {
        String d = soDigitos(codigoBarras);
        if (d.length() != 44) return "";
        String campoLivre = d.substring(19, 44);
        String f1 = d.substring(0, 4) + campoLivre.substring(0, 5);
        String f2 = campoLivre.substring(5, 15);
        String f3 = campoLivre.substring(15, 25);
        return f1 + dvModulo10(f1)
                + f2 + dvModulo10(f2)
                + f3 + dvModulo10(f3)
                + d.charAt(4)              // DAC
                + d.substring(5, 19);      // vencimento + valor
    }

    /** Converte linha digitavel (47) em codigo de barras (44, so digitos). */
    public static String linhaParaCodigoBarras(String linha) {
        String d = soDigitos(linha);
        if (d.length() != 47) return "";
        String campoLivre = d.substring(4, 9)
                + d.substring(10, 20)
                + d.substring(21, 31);
        return d.substring(0, 4) + d.charAt(32) + d.substring(33, 47) + campoLivre;
    }

    // ------------------------------------------------------------- internos

    private static String campo(String id, String valor) {
        if (valor.length() > 99) {
            throw new IllegalArgumentException(
                    "campo " + id + " longo demais (" + valor.length() + " > 99)");
        }
        return id + (valor.length() < 10 ? "0" : "") + valor.length() + valor;
    }

    /** Le campos EMV TLV; null se a estrutura nao fechar exatamente. */
    private static java.util.Map<String, String> lerCampos(String s) {
        java.util.Map<String, String> mapa = new java.util.LinkedHashMap<>();
        int i = 0;
        while (i < s.length()) {
            if (i + 4 > s.length()) return null;
            String id = s.substring(i, i + 2);
            String tam = s.substring(i + 2, i + 4);
            if (!id.matches("\\d{2}") || !tam.matches("\\d{2}")) return null;
            int n = Integer.parseInt(tam);
            if (i + 4 + n > s.length()) return null;
            mapa.put(id, s.substring(i + 4, i + 4 + n));
            i += 4 + n;
        }
        return mapa;
    }

    private static String formatarValor(double valor) {
        long centavos = Math.round(valor * 100.0);
        long reais = centavos / 100;
        long cent = centavos % 100;
        return reais + "." + (cent < 10 ? "0" : "") + cent;
    }

    private static boolean cpfValido(String d) {
        if (d.length() != 11 || d.matches("(\\d)\\1{10}")) return false;
        for (int pos = 9; pos <= 10; pos++) {
            int soma = 0;
            for (int i = 0; i < pos; i++) {
                soma += (d.charAt(i) - '0') * (pos + 1 - i);
            }
            int dv = (soma * 10) % 11;
            if (dv == 10) dv = 0;
            if (dv != d.charAt(pos) - '0') return false;
        }
        return true;
    }

    private static String soDigitos(String s) {
        return s == null ? "" : s.replaceAll("\\D", "");
    }

    /** Digito verificador modulo 10 (pesos 2,1 alternados da direita). */
    private static int dvModulo10(String digitos) {
        int soma = 0;
        boolean peso2 = true;
        for (int i = digitos.length() - 1; i >= 0; i--) {
            int p = (digitos.charAt(i) - '0') * (peso2 ? 2 : 1);
            soma += p / 10 + p % 10;
            peso2 = !peso2;
        }
        return (10 - soma % 10) % 10;
    }

    /** DAC modulo 11 do codigo de barras (posicao 5, indice 4). */
    private static boolean dacValido(String codigoBarras44) {
        int soma = 0;
        int peso = 2;
        for (int i = codigoBarras44.length() - 1; i >= 0; i--) {
            if (i == 4) continue;
            soma += (codigoBarras44.charAt(i) - '0') * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        int dac = 11 - soma % 11;
        if (dac == 0 || dac == 10 || dac == 11) dac = 1;
        return dac == codigoBarras44.charAt(4) - '0';
    }
}

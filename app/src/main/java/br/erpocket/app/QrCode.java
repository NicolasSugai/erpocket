package br.erpocket.app;

import java.nio.charset.StandardCharsets;

/**
 * Gerador de QR Code puro Java (sem Android, sem dependencias), escrito a
 * partir da especificacao ISO/IEC 18004.
 *
 * <p>Modo byte (UTF-8), correcao de erro nivel M (~15%), versao automatica
 * de 1 a 40 conforme o tamanho (payload Pix tipico de 150-250 caracteres
 * cai nas versoes 8-12). Reed-Solomon sobre GF(256) com polinomio
 * primitivo 0x11D, entrelacamento de blocos, as 8 mascaras avaliadas
 * pelas 4 regras de penalidade da especificacao, format/version info
 * com BCH.</p>
 *
 * <p>As tabelas de blocos abaixo sao as constantes da especificacao para
 * o nivel M (codewords de ECC por bloco e numero de blocos, versoes 1-40;
 * indice 0 nao usado).</p>
 */
public final class QrCode {

    private QrCode() {}

    private static final int[] ECC_POR_BLOCO_M = {
        0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28,
        26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28,
        28, 28, 28, 28, 28
    };

    private static final int[] BLOCOS_M = {
        0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16,
        17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45,
        47, 49
    };

    /**
     * Gera a matriz de modulos do QR Code: {@code matriz[y][x]},
     * true = modulo preto. O lado e {@code 17 + 4 * versao}.
     * Nao inclui a quiet zone (margem branca de 4 modulos) - quem desenha
     * deve reserva-la ao redor para leitura confiavel.
     *
     * @throws IllegalArgumentException se texto for null ou passar da
     *                                  capacidade da versao 40-M (2331 bytes)
     */
    public static boolean[][] gerar(String texto) {
        if (texto == null) throw new IllegalArgumentException("texto null");
        byte[] dados = texto.getBytes(StandardCharsets.UTF_8);
        int versao = versaoParaBytes(dados.length);
        int[] codewords = montarCodewords(dados, versao);

        int tamanho = versao * 4 + 17;
        boolean[][] modulos = new boolean[tamanho][tamanho];
        boolean[][] funcao = new boolean[tamanho][tamanho];
        desenharFuncoes(modulos, funcao, versao);
        desenharDados(modulos, funcao, codewords);

        // Testa as 8 mascaras e fica com a de menor penalidade.
        boolean[][] melhor = null;
        int menorPenalidade = Integer.MAX_VALUE;
        for (int mascara = 0; mascara < 8; mascara++) {
            boolean[][] candidato = copiar(modulos);
            aplicarMascara(candidato, funcao, mascara);
            desenharFormatBits(candidato, mascara);
            int penalidade = penalidade(candidato);
            if (penalidade < menorPenalidade) {
                menorPenalidade = penalidade;
                melhor = candidato;
            }
        }
        return melhor;
    }

    /** Versao (1-40) que {@link #gerar(String)} usaria para este texto. */
    public static int versaoPara(String texto) {
        if (texto == null) throw new IllegalArgumentException("texto null");
        return versaoParaBytes(texto.getBytes(StandardCharsets.UTF_8).length);
    }

    // ------------------------------------------------------------ codificacao

    private static int versaoParaBytes(int numBytes) {
        for (int v = 1; v <= 40; v++) {
            int bitsNecessarios = 4 + (v <= 9 ? 8 : 16) + numBytes * 8;
            if (bitsNecessarios <= codewordsDados(v) * 8) return v;
        }
        throw new IllegalArgumentException(
                "texto longo demais para QR versao 40-M: " + numBytes + " bytes");
    }

    /** Total de modulos de dados (bits) da versao, formula da especificacao. */
    private static int modulosDadosBrutos(int versao) {
        int resultado = (16 * versao + 128) * versao + 64;
        if (versao >= 2) {
            int numAlinhamento = versao / 7 + 2;
            resultado -= (25 * numAlinhamento - 10) * numAlinhamento - 55;
            if (versao >= 7) resultado -= 36; // version info
        }
        return resultado;
    }

    private static int codewordsDados(int versao) {
        return modulosDadosBrutos(versao) / 8
                - ECC_POR_BLOCO_M[versao] * BLOCOS_M[versao];
    }

    /** Bits do segmento byte -> codewords de dados -> ECC -> entrelacado. */
    private static int[] montarCodewords(byte[] dados, int versao) {
        int capacidadeBits = codewordsDados(versao) * 8;
        Bits bits = new Bits();
        bits.anexar(0x4, 4);                          // modo byte = 0100
        bits.anexar(dados.length, versao <= 9 ? 8 : 16);
        for (byte b : dados) bits.anexar(b & 0xFF, 8);
        bits.anexar(0, Math.min(4, capacidadeBits - bits.tamanho())); // terminador
        bits.anexar(0, (8 - bits.tamanho() % 8) % 8); // alinha em byte
        for (int pad = 0xEC; bits.tamanho() < capacidadeBits; pad ^= 0xEC ^ 0x11) {
            bits.anexar(pad, 8);
        }
        int[] dadosCw = new int[capacidadeBits / 8];
        for (int i = 0; i < dadosCw.length; i++) {
            int v = 0;
            for (int j = 0; j < 8; j++) v = (v << 1) | bits.get(i * 8 + j);
            dadosCw[i] = v;
        }
        return adicionarEccEEntrelacar(dadosCw, versao);
    }

    private static int[] adicionarEccEEntrelacar(int[] dados, int versao) {
        int numBlocos = BLOCOS_M[versao];
        int eccLen = ECC_POR_BLOCO_M[versao];
        int totalCw = modulosDadosBrutos(versao) / 8;
        int numBlocosCurtos = numBlocos - totalCw % numBlocos;
        int blocoCurtoLen = totalCw / numBlocos;

        int[][] blocos = new int[numBlocos][];
        int[] divisor = divisorReedSolomon(eccLen);
        int k = 0;
        for (int i = 0; i < numBlocos; i++) {
            int dadosLen = blocoCurtoLen - eccLen + (i < numBlocosCurtos ? 0 : 1);
            int[] bloco = new int[blocoCurtoLen + 1]; // +1: blocos longos
            System.arraycopy(dados, k, bloco, 0, dadosLen);
            k += dadosLen;
            int[] ecc = restoReedSolomon(bloco, dadosLen, divisor);
            System.arraycopy(ecc, 0, bloco, dadosLen, eccLen);
            if (i < numBlocosCurtos) {
                // Marca a posicao ausente do bloco curto para o entrelacamento.
                System.arraycopy(bloco, dadosLen, bloco, dadosLen + 1, eccLen);
                bloco[dadosLen] = -1;
            }
            blocos[i] = bloco;
        }

        int[] resultado = new int[totalCw];
        int pos = 0;
        for (int i = 0; i < blocos[0].length; i++) {
            for (int[] bloco : blocos) {
                if (i < bloco.length && bloco[i] != -1) {
                    resultado[pos++] = bloco[i];
                }
            }
        }
        return resultado;
    }

    // ---------------------------------------------------------- Reed-Solomon

    /** Polinomio gerador de grau {@code grau} sobre GF(256)/0x11D. */
    private static int[] divisorReedSolomon(int grau) {
        int[] resultado = new int[grau];
        resultado[grau - 1] = 1;
        int raiz = 1;
        for (int i = 0; i < grau; i++) {
            for (int j = 0; j < resultado.length; j++) {
                resultado[j] = multiplicarGf(resultado[j], raiz);
                if (j + 1 < resultado.length) resultado[j] ^= resultado[j + 1];
            }
            raiz = multiplicarGf(raiz, 0x02);
        }
        return resultado;
    }

    private static int[] restoReedSolomon(int[] dados, int dadosLen, int[] divisor) {
        int[] resto = new int[divisor.length];
        for (int i = 0; i < dadosLen; i++) {
            int fator = dados[i] ^ resto[0];
            System.arraycopy(resto, 1, resto, 0, resto.length - 1);
            resto[resto.length - 1] = 0;
            for (int j = 0; j < resto.length; j++) {
                resto[j] ^= multiplicarGf(divisor[j], fator);
            }
        }
        return resto;
    }

    private static int multiplicarGf(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            if (((y >>> i) & 1) != 0) z ^= x;
        }
        return z & 0xFF;
    }

    // --------------------------------------------------------------- desenho

    private static void desenharFuncoes(boolean[][] m, boolean[][] funcao, int versao) {
        int tamanho = m.length;
        for (int i = 0; i < tamanho; i++) { // timing patterns
            marcar(m, funcao, 6, i, i % 2 == 0);
            marcar(m, funcao, i, 6, i % 2 == 0);
        }
        desenharFinder(m, funcao, 3, 3);
        desenharFinder(m, funcao, tamanho - 4, 3);
        desenharFinder(m, funcao, 3, tamanho - 4);

        int[] alinhamento = posicoesAlinhamento(versao);
        for (int i = 0; i < alinhamento.length; i++) {
            for (int j = 0; j < alinhamento.length; j++) {
                boolean canto = (i == 0 && j == 0)
                        || (i == 0 && j == alinhamento.length - 1)
                        || (i == alinhamento.length - 1 && j == 0);
                if (!canto) {
                    desenharAlinhamento(m, funcao, alinhamento[j], alinhamento[i]);
                }
            }
        }

        desenharFormatBitsEm(m, funcao, 0); // reserva as posicoes
        if (versao >= 7) desenharVersionBits(m, funcao, versao);
    }

    private static void desenharFinder(boolean[][] m, boolean[][] f, int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                int x = cx + dx, y = cy + dy;
                if (0 <= x && x < m.length && 0 <= y && y < m.length) {
                    marcar(m, f, x, y, dist != 2 && dist != 4);
                }
            }
        }
    }

    private static void desenharAlinhamento(boolean[][] m, boolean[][] f, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                marcar(m, f, cx + dx, cy + dy,
                        Math.max(Math.abs(dx), Math.abs(dy)) != 1);
            }
        }
    }

    private static int[] posicoesAlinhamento(int versao) {
        if (versao == 1) return new int[0];
        int num = versao / 7 + 2;
        int passo = versao == 32 ? 26
                : (versao * 4 + num * 2 + 1) / (num * 2 - 2) * 2;
        int[] resultado = new int[num];
        resultado[0] = 6;
        int tamanho = versao * 4 + 17;
        for (int i = num - 1, pos = tamanho - 7; i >= 1; i--, pos -= passo) {
            resultado[i] = pos;
        }
        return resultado;
    }

    private static void desenharFormatBits(boolean[][] m, int mascara) {
        desenharFormatBitsEm(m, null, mascara);
    }

    /** Format info: 2 bits de nivel (M=00) + 3 de mascara, BCH(15,5). */
    private static void desenharFormatBitsEm(boolean[][] m, boolean[][] f, int mascara) {
        int tamanho = m.length;
        int dados = mascara; // nivel M = 00 nos bits altos
        int resto = dados;
        for (int i = 0; i < 10; i++) {
            resto = (resto << 1) ^ ((resto >>> 9) * 0x537);
        }
        int bits = ((dados << 10) | resto) ^ 0x5412;

        for (int i = 0; i <= 5; i++) marcar(m, f, 8, i, bit(bits, i));
        marcar(m, f, 8, 7, bit(bits, 6));
        marcar(m, f, 8, 8, bit(bits, 7));
        marcar(m, f, 7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) marcar(m, f, 14 - i, 8, bit(bits, i));

        for (int i = 0; i < 8; i++) marcar(m, f, tamanho - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) marcar(m, f, 8, tamanho - 15 + i, bit(bits, i));
        marcar(m, f, 8, tamanho - 8, true); // dark module
    }

    /** Version info (versao >= 7): 6 bits de versao, BCH(18,6). */
    private static void desenharVersionBits(boolean[][] m, boolean[][] f, int versao) {
        int tamanho = m.length;
        int resto = versao;
        for (int i = 0; i < 12; i++) {
            resto = (resto << 1) ^ ((resto >>> 11) * 0x1F25);
        }
        int bits = (versao << 12) | resto;
        for (int i = 0; i < 18; i++) {
            boolean preto = bit(bits, i);
            marcar(m, f, tamanho - 11 + i % 3, i / 3, preto);
            marcar(m, f, i / 3, tamanho - 11 + i % 3, preto);
        }
    }

    private static void desenharDados(boolean[][] m, boolean[][] funcao, int[] codewords) {
        int tamanho = m.length;
        int i = 0; // indice do bit
        for (int direita = tamanho - 1; direita >= 1; direita -= 2) {
            if (direita == 6) direita = 5; // pula a coluna de timing
            for (int vertical = 0; vertical < tamanho; vertical++) {
                for (int j = 0; j < 2; j++) {
                    int x = direita - j;
                    boolean paraCima = ((direita + 1) & 2) == 0;
                    int y = paraCima ? tamanho - 1 - vertical : vertical;
                    if (!funcao[y][x]) {
                        boolean preto = i < codewords.length * 8
                                && bit(codewords[i >>> 3], 7 - (i & 7));
                        m[y][x] = preto;
                        i++;
                    }
                }
            }
        }
    }

    private static void aplicarMascara(boolean[][] m, boolean[][] funcao, int mascara) {
        int tamanho = m.length;
        for (int y = 0; y < tamanho; y++) {
            for (int x = 0; x < tamanho; x++) {
                if (!funcao[y][x] && mascaraAplica(mascara, x, y)) {
                    m[y][x] = !m[y][x];
                }
            }
        }
    }

    private static boolean mascaraAplica(int mascara, int x, int y) {
        switch (mascara) {
            case 0: return (x + y) % 2 == 0;
            case 1: return y % 2 == 0;
            case 2: return x % 3 == 0;
            case 3: return (x + y) % 3 == 0;
            case 4: return (y / 2 + x / 3) % 2 == 0;
            case 5: return (x * y) % 2 + (x * y) % 3 == 0;
            case 6: return ((x * y) % 2 + (x * y) % 3) % 2 == 0;
            case 7: return ((x + y) % 2 + (x * y) % 3) % 2 == 0;
            default: throw new IllegalArgumentException("mascara " + mascara);
        }
    }

    // ------------------------------------------------------------- penalidade

    /** As 4 regras de penalidade da especificacao (menor = melhor). */
    private static int penalidade(boolean[][] m) {
        int tamanho = m.length;
        int pontuacao = 0;

        // Regra 1: sequencias de 5+ modulos iguais em linhas/colunas.
        for (int y = 0; y < tamanho; y++) {
            pontuacao += penalidadeSequencias(linha(m, y));
            pontuacao += penalidadeSequencias(coluna(m, y));
        }
        // Regra 2: blocos 2x2 da mesma cor (sobrepostos contam).
        for (int y = 0; y < tamanho - 1; y++) {
            for (int x = 0; x < tamanho - 1; x++) {
                if (m[y][x] == m[y][x + 1] && m[y][x] == m[y + 1][x]
                        && m[y][x] == m[y + 1][x + 1]) {
                    pontuacao += 3;
                }
            }
        }
        // Regra 3: padrao tipo finder (1:1:3:1:1) com 4 brancos ao lado.
        for (int y = 0; y < tamanho; y++) {
            pontuacao += penalidadeFinder(linha(m, y));
            pontuacao += penalidadeFinder(coluna(m, y));
        }
        // Regra 4: desvio da proporcao de modulos pretos em relacao a 50%.
        int pretos = 0;
        for (boolean[] linhaM : m) {
            for (boolean preto : linhaM) if (preto) pretos++;
        }
        int total = tamanho * tamanho;
        int k = (int) ((Math.abs(pretos * 20L - total * 10L) + total - 1) / total) - 1;
        pontuacao += Math.max(k, 0) * 10;
        return pontuacao;
    }

    private static int penalidadeSequencias(boolean[] seq) {
        int pontuacao = 0;
        int corrida = 1;
        for (int i = 1; i <= seq.length; i++) {
            if (i < seq.length && seq[i] == seq[i - 1]) {
                corrida++;
            } else {
                if (corrida >= 5) pontuacao += 3 + (corrida - 5);
                corrida = 1;
            }
        }
        return pontuacao;
    }

    private static int penalidadeFinder(boolean[] seq) {
        // Quiet zone virtual de 4 brancos nas pontas; os dois padroes
        // cobrem os 4 brancos antes ou depois do 1011101.
        StringBuilder sb = new StringBuilder("0000");
        for (boolean preto : seq) sb.append(preto ? '1' : '0');
        sb.append("0000");
        String s = sb.toString();
        int ocorrencias = 0;
        for (int i = 0; i + 11 <= s.length(); i++) {
            String janela = s.substring(i, i + 11);
            if (janela.equals("00001011101") || janela.equals("10111010000")) {
                ocorrencias++;
            }
        }
        return ocorrencias * 40;
    }

    // ----------------------------------------------------------------- utils

    private static void marcar(boolean[][] m, boolean[][] f, int x, int y, boolean preto) {
        m[y][x] = preto;
        if (f != null) f[y][x] = true;
    }

    private static boolean bit(int valor, int i) {
        return ((valor >>> i) & 1) != 0;
    }

    private static boolean[][] copiar(boolean[][] m) {
        boolean[][] copia = new boolean[m.length][];
        for (int i = 0; i < m.length; i++) copia[i] = m[i].clone();
        return copia;
    }

    private static boolean[] linha(boolean[][] m, int y) {
        return m[y];
    }

    private static boolean[] coluna(boolean[][] m, int x) {
        boolean[] col = new boolean[m.length];
        for (int y = 0; y < m.length; y++) col[y] = m[y][x];
        return col;
    }

    /** Buffer de bits simples (cresce conforme a necessidade). */
    private static final class Bits {
        private boolean[] bits = new boolean[256];
        private int tamanho;

        void anexar(int valor, int numBits) {
            if (numBits < 0 || numBits > 31 || (valor >>> numBits) != 0) {
                throw new IllegalArgumentException("valor nao cabe em " + numBits + " bits");
            }
            if (tamanho + numBits > bits.length) {
                boolean[] novo = new boolean[Math.max(bits.length * 2, tamanho + numBits)];
                System.arraycopy(bits, 0, novo, 0, tamanho);
                bits = novo;
            }
            for (int i = numBits - 1; i >= 0; i--) {
                bits[tamanho++] = ((valor >>> i) & 1) != 0;
            }
        }

        int get(int i) {
            return bits[i] ? 1 : 0;
        }

        int tamanho() {
            return tamanho;
        }
    }
}

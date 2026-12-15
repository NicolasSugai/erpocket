package br.erpocket.app;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Maquininha de cartão (v0.11) — lógica pura, sem Android, testável.
 *
 * O que existe de verdade: o dono configura as taxas/prazos do contrato
 * dele (o app não inventa taxa de ninguém), a venda no cartão vira
 * conta(s) a receber pelo valor líquido com data prevista, e o extrato
 * CSV exportado da maquininha importa sem duplicar. Integração
 * automática (API/webhook) é desenho em MAQUININHAS.md — nada aqui
 * finge conexão que não existe.
 */
public class Maquininha {

    /** Taxas/prazos do contrato do dono. Padrões são só ponto de partida. */
    public static class Config {
        public String nome = "";              // ex.: Mercado Pago Point
        public double taxaDebito = 1.99;      // %
        public int prazoDebito = 1;           // dias até cair
        public double taxaCredito = 4.50;     // % crédito à vista
        public int prazoCredito = 30;         // dias (0 = antecipado, cai hoje)
        public double taxaParcelado = 4.50;   // % base do parcelado
        public double taxaPorParcela = 1.00;  // % extra por parcela além da 1ª
        public int prazoPrimeiraParcela = 30; // dias até a 1ª parcela
        public int intervaloParcelas = 30;    // dias entre parcelas

        public double taxaPara(String modalidade, int parcelas) {
            if ("debito".equals(modalidade)) return taxaDebito;
            if (parcelas > 1)
                return taxaParcelado + taxaPorParcela * (parcelas - 1);
            return taxaCredito;
        }
        public int prazoPara(String modalidade, int parcelas) {
            if ("debito".equals(modalidade)) return prazoDebito;
            if (parcelas > 1) return prazoPrimeiraParcela;
            return prazoCredito;
        }
    }

    /** Uma parcela a receber: valor líquido e data prevista (ISO). */
    public static class Parcela {
        public int numero, total;
        public double valor;        // líquido desta parcela
        public String vencimento;   // yyyy-MM-dd
    }

    public static double liquido(double bruto, double taxaPct) {
        return arredondar(bruto * (1 - taxaPct / 100.0));
    }
    public static double arredondar(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /**
     * Agenda de recebimento: líquido dividido em centavos (o resto vai
     * nas primeiras parcelas, soma fecha exata), 1ª no prazo, demais a
     * cada intervalo. Débito/à vista = 1 parcela.
     */
    public static List<Parcela> agenda(double bruto, Config cfg,
                                       String modalidade, int parcelas,
                                       String dataVendaIso) {
        int n = Math.max(1, Math.min(24, parcelas));
        if ("debito".equals(modalidade)) n = 1;
        double liq = liquido(bruto, cfg.taxaPara(modalidade, n));
        long centavos = Math.round(liq * 100.0);
        long base = centavos / n;
        long resto = centavos - base * n;
        int prazo = cfg.prazoPara(modalidade, n);
        List<Parcela> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Parcela p = new Parcela();
            p.numero = i + 1;
            p.total = n;
            p.valor = (base + (i < resto ? 1 : 0)) / 100.0;
            p.vencimento = deslocarDias(dataVendaIso,
                    prazo + (n > 1 ? i * Math.max(1, cfg.intervaloParcelas) : 0));
            out.add(p);
        }
        return out;
    }

    public static String rotuloForma(String modalidade, int parcelas) {
        if ("debito".equals(modalidade)) return "Cartão débito";
        if (parcelas > 1) return "Cartão crédito " + parcelas + "x";
        return "Cartão crédito";
    }

    // ---------- importação de extrato CSV ----------

    /** Linha do extrato já interpretada, pronta pra virar lançamento(s). */
    public static class LinhaExtrato {
        public String data = "";            // yyyy-MM-dd (venda)
        public String descricao = "";
        public String modalidade = "credito"; // debito | credito | pix | outro
        public String bandeira = "";
        public String codigo = "";          // NSU/autorização/id da transação
        public double bruto, liquido, taxaValor;
        public int parcelas = 1, parcelaNumero = 0; // 0 = linha é a venda toda
        public String dataRecebimento = ""; // prevista, se o extrato traz
        public String hash = "";            // dedup estável
    }

    public static class ResultadoCsv {
        public final List<LinhaExtrato> linhas = new ArrayList<>();
        public int ignoradas;               // canceladas/recusadas/sem valor
        public String erro = "";            // preenchido = nada importável
        public String colunasReconhecidas = "";
    }

    /**
     * Lê CSV de extrato de maquininha (Mercado Pago, PagBank, Stone,
     * SumUp, InfinitePay e genéricos): detecta separador (; , ou tab),
     * reconhece colunas por sinônimos no cabeçalho e interpreta valores
     * pt-BR (1.234,56) ou en (1234.56) e datas dd/MM/yyyy ou ISO.
     * Linha cancelada/estornada/recusada é ignorada, nunca importada.
     */
    public static ResultadoCsv lerCsv(String texto, String origem) {
        ResultadoCsv r = new ResultadoCsv();
        if (texto == null || texto.trim().isEmpty()) {
            r.erro = "Arquivo vazio.";
            return r;
        }
        String limpo = texto.replace("\uFEFF", "");
        List<List<String>> tabela = parseCsv(limpo);
        // acha a linha de cabeçalho: primeira com alguma coluna conhecida
        int cab = -1;
        int[] mapa = null;
        for (int i = 0; i < Math.min(tabela.size(), 15); i++) {
            int[] m = mapearColunas(tabela.get(i));
            if (m[COL_DATA] >= 0 && (m[COL_BRUTO] >= 0 || m[COL_LIQUIDO] >= 0)) {
                cab = i; mapa = m; break;
            }
        }
        if (cab < 0) {
            r.erro = "Não reconheci as colunas do arquivo. Ele precisa ter "
                    + "cabeçalho com data e valor (bruto ou líquido). "
                    + "Exporte o extrato de vendas em CSV e tente de novo.";
            return r;
        }
        StringBuilder rec = new StringBuilder();
        String[] nomes = {"data", "descrição", "valor bruto", "valor líquido",
                "taxa", "forma", "parcelas", "código/NSU", "status",
                "data de recebimento", "bandeira"};
        for (int c = 0; c < nomes.length; c++)
            if (mapa[c] >= 0) rec.append(rec.length() > 0 ? ", " : "").append(nomes[c]);
        r.colunasReconhecidas = rec.toString();

        for (int i = cab + 1; i < tabela.size(); i++) {
            List<String> linha = tabela.get(i);
            if (linha.size() <= Math.max(mapa[COL_DATA],
                    Math.max(mapa[COL_BRUTO], mapa[COL_LIQUIDO]))) {
                if (!juntar(linha).trim().isEmpty()) r.ignoradas++;
                continue;
            }
            String status = normalizar(pegar(linha, mapa[COL_STATUS]));
            if (status.contains("cancel") || status.contains("estorn")
                    || status.contains("recus") || status.contains("negad")
                    || status.contains("chargeback") || status.contains("contest")) {
                r.ignoradas++;
                continue;
            }
            LinhaExtrato le = new LinhaExtrato();
            le.data = parseData(pegar(linha, mapa[COL_DATA]));
            le.descricao = pegar(linha, mapa[COL_DESC]).trim();
            le.bandeira = pegar(linha, mapa[COL_BANDEIRA]).trim();
            le.codigo = pegar(linha, mapa[COL_CODIGO]).trim();
            le.bruto = parseValor(pegar(linha, mapa[COL_BRUTO]));
            le.liquido = parseValor(pegar(linha, mapa[COL_LIQUIDO]));
            le.taxaValor = parseValor(pegar(linha, mapa[COL_TAXA]));
            String forma = normalizar(pegar(linha, mapa[COL_FORMA])
                    + " " + le.descricao);
            le.modalidade = forma.contains("debito") ? "debito"
                    : forma.contains("pix") ? "pix"
                    : forma.contains("credito") || forma.contains("cartao")
                            ? "credito" : "credito";
            int[] parc = parseParcelas(pegar(linha, mapa[COL_PARCELAS]));
            le.parcelaNumero = parc[0];
            le.parcelas = Math.max(1, parc[1]);
            le.dataRecebimento = parseData(pegar(linha, mapa[COL_RECEBIMENTO]));

            if (le.data.isEmpty() || (le.bruto <= 0 && le.liquido <= 0)) {
                r.ignoradas++;
                continue;
            }
            if (le.bruto <= 0) le.bruto = le.liquido + Math.max(0, le.taxaValor);
            if (le.liquido <= 0) le.liquido = arredondar(le.bruto - Math.max(0, le.taxaValor));
            if (le.taxaValor <= 0 && le.bruto > le.liquido)
                le.taxaValor = arredondar(le.bruto - le.liquido);
            if (le.descricao.isEmpty())
                le.descricao = "Venda na maquininha"
                        + (le.bandeira.isEmpty() ? "" : " " + le.bandeira);
            le.hash = hash(origem, le);
            r.linhas.add(le);
        }
        if (r.linhas.isEmpty() && r.erro.isEmpty())
            r.erro = "Nenhuma venda válida no arquivo ("
                    + r.ignoradas + " linha(s) ignorada(s)).";
        return r;
    }

    private static final int COL_DATA = 0, COL_DESC = 1, COL_BRUTO = 2,
            COL_LIQUIDO = 3, COL_TAXA = 4, COL_FORMA = 5, COL_PARCELAS = 6,
            COL_CODIGO = 7, COL_STATUS = 8, COL_RECEBIMENTO = 9, COL_BANDEIRA = 10;

    private static int[] mapearColunas(List<String> cabecalho) {
        int[] m = new int[11];
        java.util.Arrays.fill(m, -1);
        for (int i = 0; i < cabecalho.size(); i++) {
            String h = normalizar(cabecalho.get(i));
            if (h.isEmpty()) continue;
            if (m[COL_RECEBIMENTO] < 0 && (h.contains("recebimento")
                    || h.contains("liquidacao") || h.contains("previsao")
                    || h.contains("data prevista") || h.contains("pagamento previsto")
                    || h.contains("payout") || h.contains("settlement")
                    || h.contains("repasse")))
                m[COL_RECEBIMENTO] = i;
            else if (m[COL_DATA] < 0 && (h.equals("data") || h.startsWith("data ")
                    || h.contains("data da venda") || h.contains("data venda")
                    || h.contains("data da transacao") || h.contains("data transacao")
                    || h.contains("date") || h.contains("criado em")
                    || h.contains("data de criacao")))
                m[COL_DATA] = i;
            else if (m[COL_LIQUIDO] < 0 && (h.contains("liquido")
                    || h.contains("valor recebido") || h.contains("recebera")
                    || h.contains("net")))
                m[COL_LIQUIDO] = i;
            else if (m[COL_TAXA] < 0 && (h.contains("taxa") || h.contains("tarifa")
                    || h.contains("desconto") || h.contains("fee")
                    || h.contains("comissao")))
                m[COL_TAXA] = i;
            else if (m[COL_BRUTO] < 0 && (h.contains("bruto")
                    || h.equals("valor") || h.startsWith("valor ")
                    || h.contains("valor da venda") || h.contains("valor venda")
                    || h.contains("total") || h.contains("amount")
                    || h.contains("valor da transacao")))
                m[COL_BRUTO] = i;
            else if (m[COL_PARCELAS] < 0 && (h.contains("parcela")
                    || h.contains("installment")))
                m[COL_PARCELAS] = i;
            else if (m[COL_CODIGO] < 0 && (h.contains("nsu")
                    || h.contains("autorizacao") || h.contains("codigo")
                    || h.equals("id") || h.contains("id da transacao")
                    || h.contains("id transacao") || h.contains("transaction id")
                    || h.contains("referencia")))
                m[COL_CODIGO] = i;
            else if (m[COL_STATUS] < 0 && (h.contains("status")
                    || h.contains("situacao") || h.contains("estado")))
                m[COL_STATUS] = i;
            else if (m[COL_BANDEIRA] < 0 && (h.contains("bandeira")
                    || h.contains("brand")))
                m[COL_BANDEIRA] = i;
            else if (m[COL_FORMA] < 0 && (h.contains("forma")
                    || h.contains("modalidade") || h.contains("meio")
                    || h.contains("tipo de pagamento") || h.contains("pagamento")
                    || h.contains("method")))
                m[COL_FORMA] = i;
            else if (m[COL_DESC] < 0 && (h.contains("descricao")
                    || h.contains("produto") || h.contains("item")
                    || h.contains("detalhe") || h.contains("description")))
                m[COL_DESC] = i;
        }
        return m;
    }

    /** CSV com aspas e separador detectado na 1ª linha não vazia. */
    static List<List<String>> parseCsv(String texto) {
        char sep = ';';
        for (String linha : texto.split("\r?\n")) {
            if (linha.trim().isEmpty()) continue;
            int pv = contarForaAspas(linha, ';');
            int vg = contarForaAspas(linha, ',');
            int tb = contarForaAspas(linha, '\t');
            sep = pv >= vg && pv >= tb ? ';' : vg >= tb ? ',' : '\t';
            break;
        }
        List<List<String>> out = new ArrayList<>();
        List<String> atual = new ArrayList<>();
        StringBuilder campo = new StringBuilder();
        boolean aspas = false;
        for (int i = 0; i < texto.length(); i++) {
            char c = texto.charAt(i);
            if (aspas) {
                if (c == '"') {
                    if (i + 1 < texto.length() && texto.charAt(i + 1) == '"') {
                        campo.append('"'); i++;
                    } else aspas = false;
                } else campo.append(c);
            } else if (c == '"') {
                aspas = true;
            } else if (c == sep) {
                atual.add(campo.toString()); campo.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < texto.length()
                        && texto.charAt(i + 1) == '\n') i++;
                atual.add(campo.toString()); campo.setLength(0);
                out.add(atual); atual = new ArrayList<>();
            } else campo.append(c);
        }
        if (campo.length() > 0 || !atual.isEmpty()) {
            atual.add(campo.toString());
            out.add(atual);
        }
        return out;
    }

    private static int contarForaAspas(String s, char alvo) {
        int n = 0; boolean aspas = false;
        for (char c : s.toCharArray()) {
            if (c == '"') aspas = !aspas;
            else if (c == alvo && !aspas) n++;
        }
        return n;
    }

    /** "1.234,56", "R$ 1.234,56", "1234.56", "4,99%" -> número. */
    public static double parseValor(String s) {
        if (s == null) return 0;
        String t = s.trim().replace("R$", "").replace("%", "")
                .replace("\u00A0", "").replace(" ", "");
        if (t.isEmpty() || t.equals("-")) return 0;
        boolean negativo = t.startsWith("-") || (t.startsWith("(") && t.endsWith(")"));
        t = t.replace("-", "").replace("(", "").replace(")", "");
        try {
            if (t.contains(",") && t.contains("."))
                t = t.replace(".", "").replace(",", ".");
            else if (t.contains(","))
                t = t.replace(",", ".");
            double v = Double.parseDouble(t);
            return negativo ? -v : v;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** dd/MM/yyyy, dd-MM-yyyy, yyyy-MM-dd (com hora opcional) -> ISO. */
    public static String parseData(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.isEmpty()) return "";
        String data = t.split("[ T]")[0];
        try {
            if (data.matches("\\d{4}-\\d{1,2}-\\d{1,2}")) {
                String[] p = data.split("-");
                return iso(Integer.parseInt(p[0]), Integer.parseInt(p[1]),
                        Integer.parseInt(p[2]));
            }
            String[] p = data.split("[/\\-.]");
            if (p.length == 3) {
                int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]),
                        c = Integer.parseInt(p[2]);
                if (c < 100) c += 2000;
                // dd/MM/yyyy (padrão BR); se o 1º > 12 é dia com certeza
                return iso(c, b, a);
            }
        } catch (Exception ignored) { }
        return "";
    }

    private static String iso(int ano, int mes, int dia) {
        if (mes < 1 || mes > 12 || dia < 1 || dia > 31) return "";
        return String.format(Locale.US, "%04d-%02d-%02d", ano, mes, dia);
    }

    /** "3", "3x", "2/6", "parcela 2 de 6" -> {numero(0=sem), total}. */
    public static int[] parseParcelas(String s) {
        if (s == null) return new int[]{0, 1};
        String t = normalizar(s);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+)\\s*(?:/|de)\\s*(\\d+)").matcher(t);
        if (m.find())
            return new int[]{Integer.parseInt(m.group(1)),
                    Math.max(1, Integer.parseInt(m.group(2)))};
        m = java.util.regex.Pattern.compile("(\\d+)").matcher(t);
        if (m.find()) return new int[]{0, Math.max(1, Integer.parseInt(m.group(1)))};
        return new int[]{0, 1};
    }

    /** Dedup: mesma venda importada de novo gera o mesmo hash. */
    public static String hash(String origem, LinhaExtrato le) {
        String base = normalizar(origem == null ? "" : origem) + "|"
                + le.data + "|" + String.format(Locale.US, "%.2f", le.bruto)
                + "|" + String.format(Locale.US, "%.2f", le.liquido)
                + "|" + le.codigo.trim().toLowerCase(Locale.ROOT)
                + "|" + le.parcelaNumero + "/" + le.parcelas
                + (le.codigo.trim().isEmpty()
                        ? "|" + normalizar(le.descricao) + "|" + le.modalidade : "");
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest(base.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("maq:");
            for (int i = 0; i < 16; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return "maq:" + Math.abs(base.hashCode());
        }
    }

    public static String deslocarDias(String iso, int dias) {
        try {
            String[] p = iso.split("-");
            Calendar c = Calendar.getInstance();
            c.set(Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1,
                    Integer.parseInt(p[2]), 12, 0, 0);
            c.add(Calendar.DAY_OF_MONTH, dias);
            return String.format(Locale.US, "%04d-%02d-%02d",
                    c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                    c.get(Calendar.DAY_OF_MONTH));
        } catch (Exception e) {
            return iso;
        }
    }

    public static String normalizar(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).trim();
    }

    private static String pegar(List<String> linha, int idx) {
        return idx >= 0 && idx < linha.size() && linha.get(idx) != null
                ? linha.get(idx) : "";
    }
    private static String juntar(List<String> linha) {
        StringBuilder sb = new StringBuilder();
        for (String c : linha) sb.append(c);
        return sb.toString();
    }
}

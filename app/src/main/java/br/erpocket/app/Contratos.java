package br.erpocket.app;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Lógica pura dos contratos recorrentes (v0.10) — sem Android, para dar
 * para testar fora do aparelho. O Db usa daqui para gerar as cobranças
 * e a tela usa para mostrar próximo vencimento, reajuste e o modelo
 * de contrato simples.
 *
 * Regras:
 * - Mensal: dia_vencimento é o dia do mês (1–31; mês curto cai no
 *   último dia, ex.: dia 31 em fevereiro vence dia 28/29). A
 *   competência é "yyyy-MM" do vencimento.
 * - Semanal: dia_vencimento é o dia da semana (1=segunda … 7=domingo).
 *   A competência é a própria data do vencimento ("yyyy-MM-dd").
 * - A primeira cobrança é o primeiro vencimento em ou depois da data
 *   de início; vencimento depois da data de fim (se houver) não gera.
 * - gerarAPartirDe (reativação após pausa): vencimentos anteriores a
 *   essa data não são gerados — o período pausado não vira cobrança.
 * - Reajuste anual: a partir de cada aniversário do contrato, o valor
 *   sobe reajustePct% (composto ano a ano), arredondado em centavos.
 */
public class Contratos {

    public static class Prevista {
        public String competencia;
        public String vencimento; // ISO yyyy-MM-dd
        public double valor;
    }

    private static Calendar cal(String iso) {
        Calendar c = Calendar.getInstance();
        c.setLenient(false);
        c.set(Integer.parseInt(iso.substring(0, 4)),
                Integer.parseInt(iso.substring(5, 7)) - 1,
                Integer.parseInt(iso.substring(8, 10)), 12, 0, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c;
    }
    private static String iso(Calendar c) {
        return String.format(Locale.US, "%04d-%02d-%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH));
    }
    public static boolean dataIsoValida(String s) {
        if (s == null || !s.matches("\\d{4}-\\d{2}-\\d{2}")) return false;
        try { cal(s).getTime(); return true; } catch (Exception e) { return false; }
    }
    public static String deslocarDias(String iso, int d) {
        Calendar c = cal(iso);
        c.add(Calendar.DAY_OF_MONTH, d);
        return iso(c);
    }
    public static String fimDoMes(String iso) {
        Calendar c = cal(iso);
        c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH));
        return iso(c);
    }
    public static int diasEntre(String a, String b) {
        return (int) Math.round((cal(b).getTimeInMillis()
                - cal(a).getTimeInMillis()) / 86400000.0);
    }

    /** Valor com reajuste anual aplicado na data do vencimento. */
    public static double valorNaData(double valor, double reajustePct,
                                     String dataInicio, String vencimento) {
        if (reajustePct <= 0 || !dataIsoValida(dataInicio)
                || !dataIsoValida(vencimento)) return arredondar(valor);
        int anos = 0;
        Calendar aniversario = cal(dataInicio);
        while (true) {
            aniversario.add(Calendar.YEAR, 1);
            if (iso(aniversario).compareTo(vencimento) <= 0) anos++;
            else break;
            if (anos > 50) break;
        }
        return arredondar(valor * Math.pow(1 + reajustePct / 100.0, anos));
    }
    public static double arredondar(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /**
     * Vencimentos do contrato de dataInicio até limiteIso (inclusive),
     * respeitando dataFim (vazio = sem fim) e gerarAPartirDe.
     * Teto de segurança: no máximo 240 competências por chamada
     * (20 anos mensais), para um cadastro com data errada não inundar
     * o contas a receber.
     */
    public static List<Prevista> previstas(String periodicidade, int diaVencimento,
                                           String dataInicio, String dataFim,
                                           String gerarAPartirDe, double valor,
                                           double reajustePct, String limiteIso) {
        List<Prevista> out = new ArrayList<>();
        if (!dataIsoValida(dataInicio) || !dataIsoValida(limiteIso)) return out;
        String piso = dataInicio;
        if (dataIsoValida(gerarAPartirDe) && gerarAPartirDe.compareTo(piso) > 0)
            piso = gerarAPartirDe;
        String teto = limiteIso;
        if (dataIsoValida(dataFim) && dataFim.compareTo(teto) < 0) teto = dataFim;
        if (piso.compareTo(teto) > 0) return out;

        if ("semanal".equals(periodicidade)) {
            int alvo = diaVencimento < 1 || diaVencimento > 7 ? 1 : diaVencimento;
            Calendar c = cal(piso);
            // Calendar: 1=domingo … 7=sábado. Nosso: 1=segunda … 7=domingo.
            while (diaSemanaNosso(c) != alvo) c.add(Calendar.DAY_OF_MONTH, 1);
            while (iso(c).compareTo(teto) <= 0 && out.size() < 240) {
                out.add(montar(iso(c), iso(c), valor, reajustePct, dataInicio));
                c.add(Calendar.DAY_OF_MONTH, 7);
            }
        } else { // mensal
            int dia = Math.max(1, Math.min(31, diaVencimento));
            Calendar c = cal(piso);
            c.set(Calendar.DAY_OF_MONTH, 1);
            while (out.size() < 240) {
                int ultimoDia = c.getActualMaximum(Calendar.DAY_OF_MONTH);
                Calendar venc = (Calendar) c.clone();
                venc.set(Calendar.DAY_OF_MONTH, Math.min(dia, ultimoDia));
                String v = iso(venc);
                if (v.compareTo(teto) > 0) break;
                if (v.compareTo(piso) >= 0)
                    out.add(montar(v.substring(0, 7), v, valor, reajustePct, dataInicio));
                c.add(Calendar.MONTH, 1);
            }
        }
        return out;
    }
    private static int diaSemanaNosso(Calendar c) {
        int d = c.get(Calendar.DAY_OF_WEEK); // 1 dom … 7 sáb
        return d == Calendar.SUNDAY ? 7 : d - 1;
    }
    private static Prevista montar(String competencia, String vencimento,
                                   double valor, double reajustePct, String dataInicio) {
        Prevista p = new Prevista();
        p.competencia = competencia;
        p.vencimento = vencimento;
        p.valor = valorNaData(valor, reajustePct, dataInicio, vencimento);
        return p;
    }

    /**
     * Próximo vencimento a partir de hoje (inclusive), ou null se o
     * contrato já acabou (data de fim passada / sem vencimento futuro).
     */
    public static String proximoVencimento(String periodicidade, int diaVencimento,
                                           String dataInicio, String dataFim,
                                           String hoje) {
        String limite = deslocarDias(hoje, 400);
        List<Prevista> lista = previstas(periodicidade, diaVencimento, dataInicio,
                dataFim, hoje, 0, 0, limite);
        return lista.isEmpty() ? null : lista.get(0).vencimento;
    }

    /** Equivalente mensal (para o resumo "receita recorrente/mês"). */
    public static double equivalenteMensal(String periodicidade, double valor) {
        return "semanal".equals(periodicidade) ? valor * 52.0 / 12.0 : valor;
    }

    public static String nomeTipo(String tipo) {
        if ("produto".equals(tipo)) return "Produto";
        if ("revenda".equals(tipo)) return "Revenda";
        return "Serviço";
    }
    public static String nomePeriodicidade(String p) {
        return "semanal".equals(p) ? "semanal" : "mensal";
    }
    public static String nomeDiaSemana(int dia) {
        String[] nomes = {"segunda-feira", "terça-feira", "quarta-feira",
                "quinta-feira", "sexta-feira", "sábado", "domingo"};
        return dia >= 1 && dia <= 7 ? nomes[dia - 1] : nomes[0];
    }
    public static String competenciaBonita(String competencia) {
        if (competencia == null) return "";
        if (competencia.length() == 7)
            return competencia.substring(5, 7) + "/" + competencia.substring(0, 4);
        if (competencia.length() == 10) return dataBonita(competencia);
        return competencia;
    }
    public static String dataBonita(String iso) {
        if (!dataIsoValida(iso)) return iso == null ? "" : iso;
        return iso.substring(8, 10) + "/" + iso.substring(5, 7)
                + "/" + iso.substring(0, 4);
    }
    public static String brl(double v) {
        return NumberFormat.getCurrencyInstance(new Locale("pt", "BR")).format(v);
    }

    /**
     * Modelo de contrato simples, em linguagem direta, para compartilhar
     * em texto ou PDF. Campos que o app não conhece ficam como linha
     * para preencher à mão. O aviso de que não substitui advogado vai
     * no topo e no rodapé — nunca escondido.
     */
    public static String modeloTexto(String negocio, String negocioDocumento,
                                     String clienteNome, String clienteDocumento,
                                     String clienteEndereco, String clienteContato,
                                     String titulo, String tipo, double valor,
                                     String periodicidade, int diaVencimento,
                                     String dataInicio, String dataFim,
                                     double reajustePct, String observacoes,
                                     String hojeIso) {
        StringBuilder s = new StringBuilder();
        s.append("CONTRATO SIMPLES — ").append(titulo).append("\n\n");
        s.append("⚠ Modelo simples gerado pelo Erpocket. Ele ajuda a deixar o "
                + "combinado por escrito, mas NÃO substitui um advogado. Para "
                + "valores altos ou situações delicadas, peça uma revisão "
                + "profissional antes de assinar.\n\n");

        s.append("Quem contrata (cliente): ").append(vazio(clienteNome, "________________________")).append("\n");
        s.append("CPF/CNPJ: ").append(vazio(clienteDocumento, "________________________")).append("\n");
        if (!vazio(clienteEndereco, "").isEmpty())
            s.append("Endereço: ").append(clienteEndereco).append("\n");
        if (!vazio(clienteContato, "").isEmpty())
            s.append("Contato: ").append(clienteContato).append("\n");
        s.append("\nQuem presta/fornece: ").append(vazio(negocio, "________________________")).append("\n");
        s.append("CPF/CNPJ: ").append(vazio(negocioDocumento, "________________________")).append("\n\n");

        s.append("1) O que foi combinado\n");
        s.append("   ").append(titulo)
                .append(" (").append(nomeTipo(tipo).toLowerCase(Locale.ROOT)).append(").\n");
        if (!vazio(observacoes, "").isEmpty())
            s.append("   Detalhes: ").append(observacoes.trim()).append("\n");

        s.append("\n2) Valor e pagamento\n");
        s.append("   ").append(brl(valor)).append(" por ")
                .append("semanal".equals(periodicidade) ? "semana" : "mês")
                .append(", com vencimento ");
        if ("semanal".equals(periodicidade))
            s.append("toda ").append(nomeDiaSemana(diaVencimento)).append(".\n");
        else
            s.append("no dia ").append(Math.max(1, Math.min(31, diaVencimento)))
                    .append(" de cada mês (em mês curto, no último dia do mês).\n");
        s.append("   O pagamento é feito por Pix ou outro meio combinado entre "
                + "as partes, com comprovante.\n");

        s.append("\n3) Prazo\n");
        s.append("   Começa em ").append(dataBonita(dataInicio));
        if (dataIsoValida(dataFim))
            s.append(" e termina em ").append(dataBonita(dataFim))
                    .append(", podendo ser renovado se os dois concordarem.\n");
        else
            s.append(" e continua até uma das partes cancelar (item 5).\n");

        s.append("\n4) Reajuste\n");
        if (reajustePct > 0)
            s.append("   A cada 12 meses, o valor é reajustado em ")
                    .append(String.format(new Locale("pt", "BR"), "%.1f%%", reajustePct)
                            .replace(",0%", "%"))
                    .append(" sobre o valor anterior.\n");
        else
            s.append("   Sem reajuste automático. Qualquer mudança de valor "
                    + "precisa ser combinada entre as partes.\n");

        s.append("\n5) Cancelamento\n");
        s.append("   Qualquer parte pode cancelar avisando a outra com pelo "
                + "menos 30 dias de antecedência (vale mensagem escrita, "
                + "ex.: WhatsApp ou e-mail). As cobranças já vencidas até o "
                + "cancelamento continuam devidas.\n");

        s.append("\n6) Atraso\n");
        s.append("   Se atrasar, as partes conversam primeiro para combinar "
                + "uma nova data. Multa ou juros só valem se forem combinados "
                + "por escrito.\n");

        s.append("\nData: ").append(dataBonita(hojeIso)).append("\n\n");
        s.append("Assinatura do cliente: ________________________________\n");
        s.append(vazio(clienteNome, "")).append("\n\n");
        s.append("Assinatura de quem presta/fornece: ________________________________\n");
        s.append(vazio(negocio, "")).append("\n\n");
        s.append("— Modelo simples do Erpocket; não substitui advogado. "
                + "Guarde uma cópia assinada (foto ou papel) dos dois lados.");
        return s.toString();
    }
    private static String vazio(String s, String padrao) {
        return s == null || s.trim().isEmpty() ? padrao : s.trim();
    }
}

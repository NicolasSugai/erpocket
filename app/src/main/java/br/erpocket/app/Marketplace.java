package br.erpocket.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Pedidos de marketplace — ponto de integração isolado (v0.4).
 *
 * Estado hoje: PREPARADO, não conectado. Não há backend nem credenciais,
 * então nenhum pedido é buscado automaticamente e o app nunca pede a
 * senha do marketplace. O que já funciona localmente:
 *   - modelo do pedido importado (origem, código, cliente, item, qtd,
 *     total, taxa, status) na tabela pedidos_market;
 *   - importação manual (colar JSON ou CSV, ou preencher o formulário);
 *   - tratativa completa no app: novo -> separando -> enviado ->
 *     concluído (gera venda, baixa estoque, vincula/cria cliente).
 *
 * Quando a integração real entrar (Fase 2 do PLANO.md):
 *   1. Mercado Livre primeiro: API pública com OAuth 2.0. O usuário
 *      autoriza na página do próprio ML; NUNCA digita a senha no app.
 *   2. Tokens OAuth ficam cifrados no servidor (Supabase Edge Functions),
 *      nunca no aparelho — o app só chama funções autenticadas que
 *      devolvem os pedidos já normalizados neste mesmo formato.
 *   3. Shopee depois: Open Platform exige aprovação de parceiro.
 *   4. A sincronização só precisa preencher Db.PedidoMarket e chamar
 *      Db.addPedidoMarket — o resto do fluxo já está pronto.
 */
public class Marketplace {

    public static final String ML = "mercado_livre";
    public static final String SHOPEE = "shopee";
    public static final String MANUAL = "manual";

    public static String nomeOrigem(String origem) {
        if (ML.equals(origem)) return "Mercado Livre";
        if (SHOPEE.equals(origem)) return "Shopee";
        return "Manual";
    }
    public static String nomeStatus(String status) {
        if ("separando".equals(status)) return "Separando";
        if ("enviado".equals(status)) return "Enviado";
        if ("concluido".equals(status)) return "Concluído";
        if ("cancelado".equals(status)) return "Cancelado";
        return "Novo";
    }

    /**
     * Lê pedidos colados pelo usuário: JSON (objeto ou lista) ou CSV
     * (uma linha por pedido: codigo;cliente;item;qtd;total;taxa).
     * Exemplo JSON:
     * {"origem":"mercado_livre","codigo":"2000012345","cliente":"Maria",
     *  "item":"Camiseta básica","qtd":1,"total":79.90,"taxa":11.19}
     */
    public static List<Db.PedidoMarket> lerColado(String texto, String origemPadrao) {
        List<Db.PedidoMarket> out = new ArrayList<>();
        String t = texto == null ? "" : texto.trim();
        if (t.isEmpty())
            throw new IllegalArgumentException(
                    "Cole o JSON do pedido ou linhas no formato codigo;cliente;item;qtd;total;taxa.");
        if (t.startsWith("{") || t.startsWith("[")) {
            try {
                JSONArray lista = t.startsWith("[") ? new JSONArray(t)
                        : new JSONArray().put(new JSONObject(t));
                for (int i = 0; i < lista.length(); i++) {
                    JSONObject o = lista.getJSONObject(i);
                    Db.PedidoMarket pm = new Db.PedidoMarket();
                    String origem = o.optString("origem", origemPadrao);
                    pm.origem = ML.equals(origem) || SHOPEE.equals(origem) ? origem : origemPadrao;
                    pm.codigo = o.optString("codigo", "").trim();
                    pm.clienteNome = o.optString("cliente", "").trim();
                    pm.itemNome = o.optString("item", "").trim();
                    pm.qtd = Math.max(1, o.optInt("qtd", 1));
                    pm.total = o.optDouble("total", 0);
                    pm.taxa = o.optDouble("taxa", 0);
                    pm.status = "novo";
                    pm.data = Db.hoje();
                    if (!pm.codigo.isEmpty() && pm.total > 0) out.add(pm);
                }
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalArgumentException(
                        "Não entendi esse texto. Cole o JSON do pedido ou linhas "
                        + "no formato codigo;cliente;item;qtd;total;taxa.");
            }
            if (out.isEmpty())
                throw new IllegalArgumentException(
                        "Nenhum pedido válido nesse texto (precisa de código e total "
                        + "maior que zero). Nada foi importado.");
            return out;
        }
        for (String linha : t.split("\n")) {
            String l = linha.trim();
            if (l.isEmpty()) continue;
            String[] partes = l.split(";");
            if (partes.length < 5)
                throw new IllegalArgumentException(
                        "Linha fora do formato codigo;cliente;item;qtd;total;taxa: " + l);
            Db.PedidoMarket pm = new Db.PedidoMarket();
            pm.origem = origemPadrao;
            pm.codigo = partes[0].trim();
            pm.clienteNome = partes[1].trim();
            pm.itemNome = partes[2].trim();
            pm.qtd = Math.max(1, (int) numero(partes[3]));
            pm.total = numero(partes[4]);
            pm.taxa = partes.length > 5 ? numero(partes[5]) : 0;
            pm.status = "novo";
            pm.data = Db.hoje();
            if (!pm.codigo.isEmpty() && pm.total > 0) out.add(pm);
        }
        if (out.isEmpty())
            throw new IllegalArgumentException(
                    "Nenhum pedido válido nesse texto (precisa de código e total "
                    + "maior que zero). Nada foi importado.");
        return out;
    }

    private static double numero(String s) {
        try {
            String t = s.trim().replace("R$", "").replace(" ", "");
            if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
            return Double.parseDouble(t);
        } catch (Exception e) { return 0; }
    }
}

package br.erpocket.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.Calendar;

/**
 * Avisos do Erpocket (v0.4) — 100% locais, sem servidor.
 *
 * A central de avisos dentro do app é calculada na hora (MainActivity).
 * Aqui mora só a notificação do sistema: um alarme diário (~9h) que
 * resume o que precisa de atenção (a receber vencendo/atrasado, estoque
 * baixo, prêmio de fidelidade, pedido novo, pagamento aguardando
 * liberação, contrato vencendo/renovando) respeitando os
 * interruptores de Configurações.
 * Se a permissão de notificações for negada, nada quebra: fica só a
 * central interna.
 */
public class Avisos extends BroadcastReceiver {

    public static final String CANAL = "erpocket_avisos";
    private static final int ID_NOTIFICACAO = 4004;
    private static final int ID_ALARME = 4005;

    @Override public void onReceive(Context ctx, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            agendar(ctx);
            return;
        }
        notificarResumo(ctx);
        agendar(ctx); // próximo dia
    }

    /** Agenda (ou reagenda) o resumo diário das 9h. Alarme inexato: sem permissão especial. */
    public static void agendar(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Calendar quando = Calendar.getInstance();
            quando.set(Calendar.HOUR_OF_DAY, 9);
            quando.set(Calendar.MINUTE, 0);
            quando.set(Calendar.SECOND, 0);
            if (quando.getTimeInMillis() <= System.currentTimeMillis())
                quando.add(Calendar.DAY_OF_MONTH, 1);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, ID_ALARME,
                    new Intent(ctx, Avisos.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.set(AlarmManager.RTC_WAKEUP, quando.getTimeInMillis(), pi);
        } catch (Exception ignored) { }
    }

    private static boolean ligado(SharedPreferences p, String chave) {
        return p.getBoolean(chave, true);
    }

    /** Conta os avisos ativos por tipo, respeitando Configurações. */
    public static int[] contar(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences("erpocket", Context.MODE_PRIVATE);
        Db db = new Db(ctx);
        String hoje = Db.hoje();
        int vencendo = 0, estoque = 0, premio = 0, pedidos = 0, liberacao = 0;
        int contratos = 0, das = 0;
        for (Db.Lancamento l : db.lancamentos()) {
            if (l.pago) continue;
            if (l.vencimento != null && l.vencimento.compareTo(hoje) <= 0) vencendo++;
            if ("verificacao".equals(l.etapa)) liberacao++;
        }
        for (Db.Produto p : db.produtosAtivos())
            if (!p.servico() && p.estoque <= p.estoqueMinimo) estoque++;
        String validadePromo = prefs.getString("promo_validade", "");
        boolean promoValida = prefs.getBoolean("promo_ativa", false)
                && (validadePromo.isEmpty() || validadePromo.compareTo(hoje) >= 0);
        if (promoValida) {
            int n = Math.max(1, prefs.getInt("promo_n", 10));
            for (Db.Cliente c : db.clientes()) {
                int feitas = db.comprasCliente(c.id) - db.resgatesCliente(c.id) * n;
                if (feitas >= n) premio++;
            }
        }
        for (Db.PedidoMarket pm : db.pedidosMarket())
            if ("novo".equals(pm.status)) pedidos++;
        // contratos: vencimento nos próximos 7 dias ou fim/renovação
        // nos próximos 30 (cobrança já vencida entra em "vencendo")
        for (Db.Contrato ct : db.contratos()) {
            if (!ct.ativo()) continue;
            String prox = db.proximoVencimentoContrato(ct);
            boolean vencendoLogo = prox != null
                    && Contratos.diasEntre(hoje, prox) <= 7;
            boolean renovando = Contratos.dataIsoValida(ct.dataFim)
                    && ct.dataFim.compareTo(hoje) >= 0
                    && Contratos.diasEntre(hoje, ct.dataFim) <= 30;
            if (vencendoLogo || renovando) contratos++;
        }
        // DAS do MEI: a partir do dia 15, se ainda não pagou no mês
        if ("mei".equals(prefs.getString("porte_negocio", ""))
                && prefs.getFloat("das_mensal", 0f) > 0
                && Integer.parseInt(hoje.substring(8, 10)) >= 15
                && db.dasPagoMes() <= 0) das = 1;
        return new int[]{
                ligado(prefs, "aviso_vencendo") ? vencendo : 0,
                ligado(prefs, "aviso_estoque") ? estoque : 0,
                ligado(prefs, "aviso_premio") ? premio : 0,
                ligado(prefs, "aviso_pedidos") ? pedidos : 0,
                ligado(prefs, "aviso_liberacao") ? liberacao : 0,
                ligado(prefs, "aviso_contratos") ? contratos : 0,
                ligado(prefs, "aviso_vencendo") ? das : 0};
    }

    public static int total(Context ctx) {
        int t = 0;
        for (int v : contar(ctx)) t += v;
        return t;
    }

    private void notificarResumo(Context ctx) {
        try {
            SharedPreferences prefs = ctx.getSharedPreferences("erpocket", Context.MODE_PRIVATE);
            if (!prefs.getBoolean("avisos_sistema", true)) return;
            int[] c = contar(ctx);
            int total = 0;
            for (int v : c) total += v;
            if (total == 0) return;

            StringBuilder texto = new StringBuilder();
            if (c[0] > 0) texto.append(c[0]).append(" conta(s) vencendo/atrasada(s). ");
            if (c[4] > 0) texto.append(c[4]).append(" aguardando liberação. ");
            if (c[3] > 0) texto.append(c[3]).append(" pedido(s) novo(s). ");
            if (c[2] > 0) texto.append(c[2]).append(" cliente(s) com prêmio. ");
            if (c[5] > 0) texto.append(c[5]).append(" contrato(s) vencendo/renovando. ");
            if (c[6] > 0) texto.append("DAS do MEI deste mês ainda não foi lançado. ");
            if (c[1] > 0) texto.append(c[1]).append(" item(ns) com estoque baixo.");

            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel canal = new NotificationChannel(CANAL,
                        "Avisos do Erpocket", NotificationManager.IMPORTANCE_DEFAULT);
                canal.setDescription("Contas vencendo, estoque baixo, prêmios e pedidos novos");
                nm.createNotificationChannel(canal);
            }
            PendingIntent abrir = PendingIntent.getActivity(ctx, 0,
                    new Intent(ctx, MainActivity.class)
                            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, CANAL)
                    : new Notification.Builder(ctx);
            b.setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle(total == 1 ? "1 aviso no Erpocket"
                            : total + " avisos no Erpocket")
                    .setContentText(texto.toString().trim())
                    .setStyle(new Notification.BigTextStyle().bigText(texto.toString().trim()))
                    .setContentIntent(abrir)
                    .setAutoCancel(true);
            nm.notify(ID_NOTIFICACAO, b.build());
        } catch (Exception ignored) { }
    }
}

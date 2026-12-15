package br.erpocket.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.Calendar;

/**
 * Janela de manutenção da madrugada (v0.9) — automação no próprio
 * aparelho, sem custo e sem rotina manual de ninguém.
 *
 * Todo dia ~3h (alarme inexato, sem permissão especial; o Android pode
 * atrasar pra economizar bateria, e tudo bem):
 * 0. cobranças dos contratos recorrentes (só com plano editável);
 * 1. backup local rotativo (últimas 7 cópias);
 * 2. sincronização com a nuvem (respeita ligado/Wi-Fi apenas);
 * 3. backup na nuvem do dia;
 * 4. verificação de atualização/config remota.
 *
 * Trabalho pesado fica fora do horário comercial: durante o dia o app
 * só sincroniza leve ao abrir e quando o usuário pede. Se o aparelho
 * estiver desligado/sem rede às 3h, a próxima abertura do app faz a
 * cópia local e o sync silencioso — nada depende da madrugada.
 */
public class Manutencao extends BroadcastReceiver {

    private static final int ID_ALARME = 4006;
    public static final int HORA = 3;

    @Override public void onReceive(Context ctx, Intent intent) {
        agendar(ctx); // próximo dia, aconteça o que acontecer
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        final PendingResult resultado = goAsync();
        new Thread(() -> {
            try {
                executar(ctx);
            } catch (Exception ignored) {
                // madrugada silenciosa: estado fica em Configurações
            } finally {
                resultado.finish();
            }
        }).start();
    }

    /** Agenda a próxima janela (~3h). Inexato: sem permissão especial. */
    public static void agendar(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Calendar quando = Calendar.getInstance();
            quando.set(Calendar.HOUR_OF_DAY, HORA);
            quando.set(Calendar.MINUTE, 0);
            quando.set(Calendar.SECOND, 0);
            if (quando.getTimeInMillis() <= System.currentTimeMillis())
                quando.add(Calendar.DAY_OF_MONTH, 1);
            Intent i = new Intent(ctx, Manutencao.class)
                    .setAction("br.erpocket.app.MANUTENCAO");
            PendingIntent pi = PendingIntent.getBroadcast(ctx, ID_ALARME, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            // janela de 1h: o sistema escolhe o melhor momento (bateria)
            am.setWindow(AlarmManager.RTC_WAKEUP, quando.getTimeInMillis(),
                    60L * 60 * 1000, pi);
        } catch (Exception ignored) { }
    }

    /** O trabalho da madrugada (thread de fundo). */
    static void executar(Context ctx) {
        Db db = new Db(ctx);
        Conta conta = new Conta(ctx);
        Sync sync = new Sync(ctx, db, conta);
        SharedPreferences prefs = ctx.getSharedPreferences(
                "erpocket", Context.MODE_PRIVATE);
        // 0a) maquininha: baixa das parcelas cuja data prevista chegou
        try { db.baixarMaquininhaVencidas(); } catch (Exception ignored) { }
        // 0) cobranças de contrato do período (somente leitura não gera)
        try {
            if (conta.podeEditarAgora()) db.gerarCobrancasContratos(false);
        } catch (Exception ignored) { }
        // 1) backup local sempre (mesmo sem conta/sem rede)
        try { sync.backupLocalAgora(); } catch (Exception ignored) { }
        // 2) sync + backup nuvem (só logado e ligado; Wi-Fi se configurado)
        if (conta.logado() && sync.ligado()) {
            final Object trava = new Object();
            final boolean[] fim = {false};
            sync.sincronizar(false, new Sync.Callback() {
                public void ok(String resumo) {
                    synchronized (trava) { fim[0] = true; trava.notifyAll(); }
                }
                public void erro(String m) {
                    synchronized (trava) { fim[0] = true; trava.notifyAll(); }
                }
            });
            synchronized (trava) {
                long limite = System.currentTimeMillis() + 5L * 60 * 1000;
                while (!fim[0] && System.currentTimeMillis() < limite) {
                    try { trava.wait(10000); } catch (InterruptedException e) { break; }
                }
            }
        }
        // 3) atualização/config remota (aviso aparece ao abrir o app)
        try { new Atualizacao(ctx).verificarInterno(); } catch (Exception ignored) { }
        prefs.edit().putLong("manutencao_ultima_ms",
                System.currentTimeMillis()).apply();
    }
}

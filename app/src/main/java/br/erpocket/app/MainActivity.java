package br.erpocket.app;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.app.DatePickerDialog;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.Calendar;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Erpocket — design "Warm Clarity" (Google Stitch).
 * v0.10: contratos recorrentes (aba no Catálogo: Itens/Clientes/
 * Contratos) com geração automática de cobranças, reajuste anual,
 * preço especial de revendedor, inadimplência derivada e modelo de
 * contrato simples em PDF/texto. Cobrança gerada é conta a receber
 * comum: etapas e Pix pelo fluxo existente.
 * v0.8.1: correções da auditoria de dignidade — somente-leitura sem
 * furos, confirmação antes de dar baixa, chave Pix longa sem crash,
 * reuso de cobrança só com a mesma chave, baixa por cliente limitada
 * ao valor da cobrança e troca de senha confirmada no servidor.
 * v0.8: conta e planos (Supabase) — acesso só para aprovados, senha
 * temporária com troca no 1º acesso, Acesso Antecipado de 12 meses
 * com contagem nas Configurações e trava somente-leitura ao vencer
 * (consulta e backup sempre liberados, nada se perde). Internet só
 * para conta/plano; dados do negócio seguem locais nesta fase.
 * v0.7: pagamento de verdade sem gateway — cobrança Pix gerada no app
 * (copia e cola BR Code + QR local), pagamento direcionado pro app do
 * banco (Pix do fornecedor ou linha digitável de boleto conferida),
 * recibo/cobrança em PDF e controle aguardando -> confirmado -> baixa.
 * v0.6: clientes também dentro do Catálogo (aba Itens/Clientes) com
 * CPF/CNPJ, número e e-mail no cadastro; auditoria visual e funcional
 * completa (validações sem perder formulário, avisos de a pagar,
 * contraste de textos pequenos).
 * Relatórios, Lançamento Rápido, Catálogo, Gestão de Clientes (ficha,
 * fidelidade), Avisos, Contas a pagar/receber com etapas (pedido ->
 * nota -> conferir -> liberar -> pago), Pedidos de marketplace
 * (preparado, importação manual) e Configurações (backup, promoção,
 * avisos, marketplace). Botão voltar navega pela pilha interna.
 * Linguagem simples na tela; o conceito profissional fica por trás.
 */
public class MainActivity extends Activity {

    private Db db;
    private Conta conta;
    private Sync sync;
    private ScrollView scrollView;
    private LinearLayout content;
    private LinearLayout navBar;
    private String telaAtual = "relatorios";

    // estado de tela
    private int periodo = 2;               // 0 hoje, 1 7 dias, 2 este mês
    private String filtroRetorno = "todos"; // todos | produto | servico
    private String filtroCatalogo = "todos";
    private String buscaCatalogo = "";
    private String abaCatalogo = "itens"; // itens | clientes | contratos
    private String buscaClientesCatalogo = "";
    private String clienteFichaOrigem = "clientes"; // de onde a ficha foi aberta
    private String filtroClientes = "todos"; // todos | aberto | emdia
    private String buscaClientes = "";
    private String tipoLanc = "produto";    // produto | servico | despesa
    private int margemSel = 45;
    private String pagamentoSel = "Pix";
    private int cartaoParcelas = 1; // crédito parcelado no lançamento rápido
    private int qtdLanc = 1;
    private String lancNome = "", lancCusto = "", lancPreco = "";
    private double precificarCusto = 0;
    private Backup.Dados importacaoPendente; // aguardando confirmação/exportação prévia
    private final java.util.ArrayDeque<String> pilha = new java.util.ArrayDeque<>();
    private boolean voltando = false;
    private long clienteFichaId = 0;
    private long contaDetalheId = 0;
    private long contratoDetalheId = 0;
    private String filtroContratos = "todos"; // todos|ativo|pausado|encerrado|inadimplente
    private long pedidoDetalheId = 0;
    private String abaContas = "pagar"; // pagar | receber
    private long lancClienteSel = 0;    // cliente escolhido no lançamento rápido
    private boolean lancAplicarPremio = false;
    private boolean resetAposExportar = false; // voltou do exportar p/ o reset
    private String exportacaoPendente; // backup já cifrado, aguardando salvar
    private boolean importacaoSemSenha = false; // backup antigo, sem senha

    private static final int REQ_EXPORTAR = 1001;
    private static final int REQ_IMPORTAR = 1002;
    private static final int REQ_ANEXO = 1003;
    private static final int REQ_NOTIFICACOES = 1004;
    private static final int REQ_COMPROVANTE = 1005;
    private static final int REQ_EXTRATO = 1006;

    // ---- tokens Warm Clarity ----
    private static final int PRIMARY = Color.parseColor("#006B5E");
    private static final int PRIMARY_CONTAINER = Color.parseColor("#8AD6C5");
    private static final int ON_PRIMARY_CONTAINER = Color.parseColor("#00201B");
    private static final int MENTA_CLARA = Color.parseColor("#D9F0E7");
    private static final int SECONDARY = Color.parseColor("#9C4A00");
    private static final int SECONDARY_CONTAINER = Color.parseColor("#FFEBDC");
    private static final int ON_SECONDARY_CONTAINER = Color.parseColor("#331200");
    private static final int TERTIARY = Color.parseColor("#FF8A2A");
    private static final int TERTIARY_CONTAINER = Color.parseColor("#FFE9D2");
    private static final int BACKGROUND = Color.parseColor("#F7F3EC");
    private static final int SURFACE = Color.parseColor("#FFFBF4");
    private static final int SURFACE_VARIANT = Color.parseColor("#EDE6DA");
    private static final int ON_SURFACE = Color.parseColor("#1E1B16");
    private static final int ON_SURFACE_VARIANT = Color.parseColor("#4A463F");
    private static final int OUTLINE = Color.parseColor("#7A756B");
    private static final int OUTLINE_VARIANT = Color.parseColor("#D8D0C2");
    private static final int ERROR = Color.parseColor("#BA1A1A");

    private String brl(double v) {
        return NumberFormat.getCurrencyInstance(new Locale("pt", "BR")).format(v);
    }
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
    private void aviso(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private SharedPreferences prefs() { return getSharedPreferences("erpocket", MODE_PRIVATE); }

    // ---------- responsivo + animações leves ----------
    /** Largura útil da tela em dp (320 = celular pequeno, 480+ = grande). */
    private int larguraDp() { return getResources().getConfiguration().screenWidthDp; }
    private boolean telaEstreita() { return larguraDp() < 360; }

    /** Respeita "remover animações" do sistema (escala do animador = 0). */
    private boolean animacoesAtivas() {
        try {
            return Settings.Global.getFloat(getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
        } catch (Exception e) { return true; }
    }
    /** Entrada escalonada discreta dos blocos da tela (~200ms, sem travar). */
    private void animarEntrada() {
        if (!animacoesAtivas()) return;
        int n = Math.min(content.getChildCount(), 10);
        for (int i = 0; i < n; i++) {
            View v = content.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(dp(14));
            v.animate().alpha(1f).translationY(0f)
                    .setDuration(220).setStartDelay(i * 35L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }
    /** Ripple de toque recortado no raio do componente. */
    private Drawable ripple(int raioDp) {
        GradientDrawable mascara = new GradientDrawable();
        mascara.setColor(Color.WHITE);
        mascara.setCornerRadius(dp(raioDp));
        return new RippleDrawable(
                ColorStateList.valueOf(Color.argb(38, 0, 107, 94)), null, mascara);
    }
    /** Nome em uma linha com reticências (nunca estoura o card). */
    private TextView textoUmaLinha(String s, float tamanho, boolean negrito, int cor) {
        TextView t = texto(s, tamanho, negrito, cor);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    /** Linha de chips que rola na horizontal em telas estreitas/fonte grande. */
    private HorizontalScrollView rolavel(LinearLayout linhaChips) {
        HorizontalScrollView h = new HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(linhaChips);
        return h;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        db = new Db(this);
        conta = new Conta(this);
        sync = new Sync(this, db, conta);
        sync.backupLocalSePreciso(); // cópia rotativa no aparelho (v0.9)
        if (db.vazio() && !prefs().getBoolean("exemplos_apagados", false)) db.semearExemplos();
        gerarCobrancasContratosAoAbrir(); // contratos: cobrança do período (v0.10)
        try { db.baixarMaquininhaVencidas(); } catch (Exception ignored) { } // cartão: baixa na data prevista (v0.11)

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BACKGROUND);

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(content);
        root.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1));

        navBar = montarNav();
        root.addView(navBar);
        setContentView(root);
        Avisos.agendar(this);
        Manutencao.agendar(this); // janela ~3h: backup/sync/atualização
        verificarAtualizacaoSilencioso();
        mostrar("relatorios");
        if (conta.logado()) revalidarPlanoSilencioso();
    }

    /**
     * Botão voltar do celular: anda pela pilha interna de telas.
     * Diálogos abertos fecham primeiro (comportamento do sistema).
     * Só sai do app na tela inicial, sem nada pendente.
     */
    @Override public void onBackPressed() {
        if ("acesso".equals(telaAtual) || "trocar_senha".equals(telaAtual)) {
            super.onBackPressed(); // sai do app; não entra sem login
            return;
        }
        if ("lancar".equals(telaAtual) && formularioLancSujo()) {
            new AlertDialog.Builder(this)
                    .setTitle("Descartar lançamento?")
                    .setMessage("Você começou a preencher e ainda não salvou.")
                    .setPositiveButton("Descartar", (d, w) -> {
                        lancNome = ""; lancCusto = ""; lancPreco = ""; qtdLanc = 1;
        cartaoParcelas = 1;
                        voltarTela();
                    })
                    .setNegativeButton("Continuar preenchendo", null)
                    .show();
            return;
        }
        if (!pilha.isEmpty()) { voltarTela(); return; }
        super.onBackPressed();
    }
    private boolean formularioLancSujo() {
        return !lancNome.trim().isEmpty() || !lancCusto.trim().isEmpty()
                || !lancPreco.trim().isEmpty();
    }
    private void voltarTela() {
        String destino = pilha.isEmpty() ? "relatorios" : pilha.pop();
        voltando = true;
        mostrar(destino);
        voltando = false;
    }

    private void mostrar(String tela) {
        // porteiro (v0.8): sem login, só a tela de acesso; senha
        // temporária pendente, só a troca de senha
        if (!conta.logado() && !"acesso".equals(tela)) tela = "acesso";
        else if (conta.logado() && conta.deveTrocarSenha()
                && !"trocar_senha".equals(tela) && !"acesso".equals(tela))
            tela = "trocar_senha";
        if (!voltando && !tela.equals(telaAtual)) {
            if (pilha.contains(tela)) {
                // já estava na pilha (ex.: abas): volta até ela sem empilhar de novo
                while (!pilha.isEmpty() && !pilha.peek().equals(tela)) pilha.pop();
                if (!pilha.isEmpty()) pilha.pop();
            } else {
                pilha.push(telaAtual);
            }
        }
        telaAtual = tela;
        // responsivo: margem lateral cresce em telas largas (conteúdo centrado,
        // no máximo ~560dp), encolhe um pouco nas estreitas
        int lateral = larguraDp() > 600 ? (larguraDp() - 560) / 2
                : telaEstreita() ? 14 : 18;
        content.setPadding(dp(lateral), dp(18), dp(lateral), dp(28));
        content.removeAllViews();
        scrollView.scrollTo(0, 0);
        boolean comNav = tela.equals("relatorios") || tela.equals("catalogo");
        navBar.setVisibility(comNav ? View.VISIBLE : View.GONE);
        atualizarNav();
        switch (tela) {
            case "catalogo": telaCatalogo(); break;
            case "lancar": telaLancar(); break;
            case "clientes": telaClientes(); break;
            case "cliente_ficha": telaClienteFicha(); break;
            case "avisos": telaAvisos(); break;
            case "contas": telaContas(); break;
            case "contratos": telaContratos(); break;
            case "contrato_detalhe": telaContratoDetalhe(); break;
            case "conta_detalhe": telaContaDetalhe(); break;
            case "fornecedores": telaFornecedores(); break;
            case "pedidos": telaPedidos(); break;
            case "pedido_detalhe": telaPedidoDetalhe(); break;
            case "promocoes": telaPromocoes(); break;
            case "dinheiro": telaDinheiro(); break;
            case "precificar": telaPrecificar(); break;
            case "mei": telaMei(); break;
            case "config": telaConfig(); break;
            case "acesso": telaAcesso(); break;
            case "trocar_senha": telaTrocarSenha(); break;
            default: telaRelatorios();
        }
        if (conta.logado() && !conta.podeEditarAgora()
                && !"acesso".equals(tela) && !"trocar_senha".equals(tela))
            content.addView(bannerSomenteLeitura(), 0);
        if ("relatorios".equals(tela)) {
            View bAtual = bannerAtualizacao();
            if (bAtual != null) content.addView(bAtual, 0);
        }
        animarEntrada();
    }

    // ---------- bottom nav (Relatórios / Lançar / Catálogo) ----------
    private TextView navRelIcon, navRelLabel, navCatIcon, navCatLabel;
    private LinearLayout montarNav() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(SURFACE);
        nav.setPadding(dp(12), dp(8), dp(12), dp(10));
        nav.setElevation(dp(6));

        LinearLayout rel = new LinearLayout(this);
        rel.setOrientation(LinearLayout.VERTICAL);
        rel.setGravity(Gravity.CENTER);
        navRelIcon = texto("▤", 20, true, PRIMARY); navRelIcon.setGravity(Gravity.CENTER);
        navRelLabel = texto("Relatórios", 12, true, PRIMARY); navRelLabel.setGravity(Gravity.CENTER);
        rel.addView(navRelIcon); rel.addView(navRelLabel);
        rel.setMinimumHeight(dp(52));
        rel.setForeground(ripple(16));
        rel.setOnClickListener(v -> mostrar("relatorios"));
        nav.addView(rel, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout meio = new LinearLayout(this);
        meio.setOrientation(LinearLayout.VERTICAL);
        meio.setGravity(Gravity.CENTER);
        TextView mais = texto("+", 26, true, Color.WHITE);
        mais.setGravity(Gravity.CENTER);
        mais.setBackground(rounded(PRIMARY, 999, 0, 0));
        LinearLayout.LayoutParams lpMais = new LinearLayout.LayoutParams(dp(52), dp(52));
        mais.setLayoutParams(lpMais);
        TextView labLanc = texto("Lançar", 12, true, ON_SURFACE_VARIANT);
        labLanc.setGravity(Gravity.CENTER);
        meio.addView(mais); meio.addView(labLanc);
        meio.setMinimumHeight(dp(52));
        meio.setForeground(ripple(16));
        meio.setOnClickListener(v -> { tipoLanc = "produto"; mostrar("lancar"); });
        nav.addView(meio, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout cat = new LinearLayout(this);
        cat.setOrientation(LinearLayout.VERTICAL);
        cat.setGravity(Gravity.CENTER);
        navCatIcon = texto("▦", 20, true, OUTLINE); navCatIcon.setGravity(Gravity.CENTER);
        navCatLabel = texto("Catálogo", 12, true, OUTLINE); navCatLabel.setGravity(Gravity.CENTER);
        cat.addView(navCatIcon); cat.addView(navCatLabel);
        cat.setMinimumHeight(dp(52));
        cat.setForeground(ripple(16));
        cat.setOnClickListener(v -> mostrar("catalogo"));
        nav.addView(cat, new LinearLayout.LayoutParams(0, -2, 1));
        return nav;
    }
    private void atualizarNav() {
        boolean rel = telaAtual.equals("relatorios");
        navRelIcon.setTextColor(rel ? PRIMARY : OUTLINE);
        navRelLabel.setTextColor(rel ? PRIMARY : OUTLINE);
        navCatIcon.setTextColor(!rel ? PRIMARY : OUTLINE);
        navCatLabel.setTextColor(!rel ? PRIMARY : OUTLINE);
    }

    // ---------- primitivas Warm Clarity ----------
    private GradientDrawable rounded(int fundo, int raioDp, int bordaCor, int bordaDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fundo);
        g.setCornerRadius(dp(raioDp));
        if (bordaDp > 0) g.setStroke(dp(bordaDp), bordaCor);
        return g;
    }
    private GradientDrawable tracejado(int fundo, int raioDp, int bordaCor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fundo);
        g.setCornerRadius(dp(raioDp));
        g.setStroke(dp(1), bordaCor, dp(6), dp(4));
        return g;
    }
    private TextView texto(String s, float tamanho, boolean negrito, int cor) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(tamanho); t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }
    private LinearLayout card(int fundo, int raio) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(fundo, raio, OUTLINE_VARIANT, fundo == SURFACE ? 1 : 0));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(6));
        c.setLayoutParams(lp);
        return c;
    }
    /** Card "sugestão gentil": pêssego, borda tracejada laranja. */
    private LinearLayout cardGentil() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(tracejado(SECONDARY_CONTAINER, 18, TERTIARY));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(6));
        c.setLayoutParams(lp);
        return c;
    }
    private TextView pill(String s, int fundo, int corTexto, View.OnClickListener acao) {
        TextView t = texto(s, 14, true, corTexto);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(fundo, 999, fundo == SURFACE ? OUTLINE_VARIANT : 0, fundo == SURFACE ? 1 : 0));
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        t.setMinHeight(dp(48));
        if (acao != null) { t.setForeground(ripple(999)); t.setOnClickListener(acao); }
        return t;
    }
    private TextView cta(String s, View.OnClickListener acao) {
        TextView t = texto(s, 16, true, Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(PRIMARY, 999, 0, 0));
        t.setPadding(dp(16), dp(16), dp(16), dp(16));
        t.setMinHeight(dp(52));
        t.setForeground(ripple(999));
        t.setOnClickListener(acao);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(12), 0, dp(6));
        t.setLayoutParams(lp);
        return t;
    }
    private TextView chip(String s, boolean selecionado, View.OnClickListener acao) {
        TextView t = texto(s, 14, selecionado, selecionado ? PRIMARY : ON_SURFACE_VARIANT);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(selecionado ? MENTA_CLARA : SURFACE, 999,
                selecionado ? PRIMARY_CONTAINER : OUTLINE_VARIANT, 1));
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        t.setMinHeight(dp(48));
        if (acao != null) t.setForeground(ripple(999));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, 0, dp(8), 0);
        t.setLayoutParams(lp);
        if (acao != null) t.setOnClickListener(acao);
        return t;
    }
    /** Segmented control: opções em trilho bege, selecionada branca. */
    private LinearLayout segmented(String[] rotulos, int selecionado, java.util.function.IntConsumer aoTocar) {
        LinearLayout trilho = new LinearLayout(this);
        trilho.setOrientation(LinearLayout.HORIZONTAL);
        trilho.setBackground(rounded(SURFACE_VARIANT, 999, 0, 0));
        trilho.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(8), 0, dp(8));
        trilho.setLayoutParams(lp);
        for (int i = 0; i < rotulos.length; i++) {
            final int idx = i;
            TextView t = texto(rotulos[i], 14, i == selecionado, i == selecionado ? PRIMARY : ON_SURFACE_VARIANT);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(8), dp(9), dp(8), dp(9));
            t.setMinHeight(dp(48));
            t.setForeground(ripple(999));
            if (i == selecionado) t.setBackground(rounded(Color.WHITE, 999, 0, 0));
            t.setOnClickListener(v -> aoTocar.accept(idx));
            trilho.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return trilho;
    }
    private LinearLayout linha() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private View espaco(int alturaDp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(alturaDp)));
        return v;
    }
    private EditText campo(String dica, boolean numero) {
        EditText e = new EditText(this);
        e.setHint(dica); e.setTextSize(16); e.setTextColor(ON_SURFACE);
        e.setHintTextColor(OUTLINE);
        e.setBackground(rounded(SURFACE, 12, OUTLINE_VARIANT, 1));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (numero) e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        e.setLayoutParams(lp);
        return e;
    }
    private double lerNumero(EditText e) {
        return parseNum(e.getText().toString());
    }
    private double parseNum(String s) {
        try {
            String t = s.trim().replace("R$", "").replace(" ", "");
            if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
            return Double.parseDouble(t);
        } catch (Exception ex) { return 0; }
    }
    /** Máscara simples de WhatsApp: (11) 98765-4321 enquanto digita. */
    private void mascaraWhatsApp(EditText e) {
        e.addTextChangedListener(new TextWatcher() {
            private boolean formatando;
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                if (formatando) return;
                String d = s.toString().replaceAll("\\D", "");
                if (d.length() > 11) d = d.substring(0, 11);
                StringBuilder f = new StringBuilder();
                if (!d.isEmpty()) f.append("(").append(d.substring(0, Math.min(2, d.length())));
                if (d.length() > 2) f.append(") ").append(d.substring(2, Math.min(7, d.length())));
                if (d.length() > 7) f.append("-").append(d.substring(7));
                formatando = true;
                e.setText(f.toString());
                e.setSelection(f.length());
                formatando = false;
            }
        });
    }
    /** Máscara de CPF (000.000.000-00) que vira CNPJ (00.000.000/0000-00) ao passar de 11 dígitos. */
    private void mascaraDocumento(EditText e) {
        e.addTextChangedListener(new TextWatcher() {
            private boolean formatando;
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                if (formatando) return;
                String f = formatarDocumento(s.toString());
                formatando = true;
                e.setText(f);
                e.setSelection(f.length());
                formatando = false;
            }
        });
    }
    private String formatarDocumento(String texto) {
        String d = texto == null ? "" : texto.replaceAll("\\D", "");
        if (d.length() > 14) d = d.substring(0, 14);
        if (d.length() <= 11) { // CPF
            StringBuilder f = new StringBuilder();
            f.append(d.substring(0, Math.min(3, d.length())));
            if (d.length() > 3) f.append(".").append(d.substring(3, Math.min(6, d.length())));
            if (d.length() > 6) f.append(".").append(d.substring(6, Math.min(9, d.length())));
            if (d.length() > 9) f.append("-").append(d.substring(9));
            return f.toString();
        }
        // CNPJ
        StringBuilder f = new StringBuilder();
        f.append(d.substring(0, 2)).append(".").append(d.substring(2, Math.min(5, d.length())));
        if (d.length() > 5) f.append(".").append(d.substring(5, Math.min(8, d.length())));
        if (d.length() > 8) f.append("/").append(d.substring(8, Math.min(12, d.length())));
        if (d.length() > 12) f.append("-").append(d.substring(12));
        return f.toString();
    }
    /** CPF/CNPJ com dígitos verificadores corretos? (vazio não chama aqui) */
    private boolean documentoValido(String texto) {
        String d = texto == null ? "" : texto.replaceAll("\\D", "");
        if (d.length() == 11) return digitosCpfOk(d);
        if (d.length() == 14) return digitosCnpjOk(d);
        return false;
    }
    private boolean digitosCpfOk(String d) {
        if (d.matches("(\\d)\\1{10}")) return false;
        for (int t = 9; t <= 10; t++) {
            int soma = 0;
            for (int i = 0; i < t; i++) soma += (d.charAt(i) - '0') * (t + 1 - i);
            int resto = (soma * 10) % 11;
            if (resto == 10) resto = 0;
            if (resto != d.charAt(t) - '0') return false;
        }
        return true;
    }
    private boolean digitosCnpjOk(String d) {
        if (d.matches("(\\d)\\1{13}")) return false;
        int[] pesos1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int[] pesos2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        for (int t = 0; t < 2; t++) {
            int[] pesos = t == 0 ? pesos1 : pesos2;
            int soma = 0;
            for (int i = 0; i < pesos.length; i++) soma += (d.charAt(i) - '0') * pesos[i];
            int resto = soma % 11;
            int digito = resto < 2 ? 0 : 11 - resto;
            if (digito != d.charAt(12 + t) - '0') return false;
        }
        return true;
    }
    private boolean emailValido(String email) {
        return email != null && email.matches(
                "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    }
    /** Máscara de moeda: digita só números, vira 1.234,56. */
    private void mascaraMoeda(EditText e) {
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.addTextChangedListener(new TextWatcher() {
            private boolean formatando;
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                if (formatando) return;
                String d = s.toString().replaceAll("\\D", "");
                formatando = true;
                if (d.isEmpty()) {
                    e.setText("");
                } else {
                    double v = Long.parseLong(d) / 100.0;
                    String f = String.format(new Locale("pt", "BR"), "%,.2f", v);
                    e.setText(f);
                    e.setSelection(f.length());
                }
                formatando = false;
            }
        });
    }
    private String moedaCampo(double v) {
        return v <= 0 ? "" : String.format(new Locale("pt", "BR"), "%,.2f", v);
    }
    /** Linha de erro dentro do formulário (nunca falhar em silêncio). */
    private TextView erroForm() {
        TextView t = texto("", 13, true, ERROR);
        t.setVisibility(View.GONE);
        t.setPadding(0, dp(6), 0, dp(2));
        return t;
    }
    private void mostrarErro(TextView erro, String msg) {
        erro.setText("⚠ " + msg);
        erro.setVisibility(View.VISIBLE);
    }
    private String pct(double v) { return String.format(new Locale("pt", "BR"), "%.0f%%", v); }

    /** Topo das telas principais: logo + ERPOCKET + negócio + botão + Lançar. */
    private View topoPrincipal() {
        LinearLayout topo = linha();
        TextView logo = texto("▦", 22, true, Color.WHITE);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(rounded(PRIMARY, 12, 0, 0));
        logo.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        topo.addView(logo);
        LinearLayout nomes = new LinearLayout(this);
        nomes.setOrientation(LinearLayout.VERTICAL);
        nomes.setPadding(dp(12), 0, 0, 0);
        nomes.addView(textoUmaLinha("ERPOCKET", 18, true, ON_SURFACE));
        String negocio = prefs().getString("nome_negocio", "Seu negócio");
        TextView sub = textoUmaLinha(negocio + "  ✎", 13, false, ON_SURFACE_VARIANT);
        sub.setOnClickListener(v -> dialogoNomeNegocio());
        nomes.addView(sub);
        topo.addView(nomes, new LinearLayout.LayoutParams(0, -2, 1));
        // sino discreto com contador: central de avisos
        int nAvisos = Avisos.total(this);
        TextView sino = texto(nAvisos > 0 ? "🔔" + nAvisos : "🔔", nAvisos > 0 ? 14 : 18,
                nAvisos > 0, nAvisos > 0 ? SECONDARY : ON_SURFACE_VARIANT);
        sino.setGravity(Gravity.CENTER);
        sino.setMinWidth(dp(48));
        sino.setMinHeight(dp(48));
        sino.setForeground(ripple(999));
        sino.setContentDescription("Avisos" + (nAvisos > 0 ? ": " + nAvisos : ""));
        sino.setOnClickListener(v -> mostrar("avisos"));
        topo.addView(sino);
        // engrenagem discreta: Configurações (backup etc.) sem poluir a operação
        TextView engrenagem = texto("⚙", 20, false, ON_SURFACE_VARIANT);
        engrenagem.setGravity(Gravity.CENTER);
        engrenagem.setMinWidth(dp(48));
        engrenagem.setMinHeight(dp(48));
        engrenagem.setForeground(ripple(999));
        engrenagem.setContentDescription("Configurações");
        engrenagem.setOnClickListener(v -> mostrar("config"));
        topo.addView(engrenagem);
        topo.addView(pill("+ Lançar", PRIMARY, Color.WHITE, v -> { tipoLanc = "produto"; mostrar("lancar"); }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(10));
        topo.setLayoutParams(lp);
        return topo;
    }
    // ---------- perfil do negócio (v0.10) ----------
    // Porte + atividades ajustam linguagem e destaques, sem travar nada:
    // sem perfil definido, tudo aparece como antes.
    private String porteNegocio() { return prefs().getString("porte_negocio", ""); }
    private boolean ehMei() { return "mei".equals(porteNegocio()); }
    private boolean mostrarRadarMei() {
        return porteNegocio().isEmpty() || ehMei();
    }
    private boolean temAtividade(String atividade) {
        String todas = "," + prefs().getString("atividades_negocio", "") + ",";
        return todas.contains("," + atividade + ",");
    }
    private String nomePorte(String porte) {
        switch (porte) {
            case "autonomo": return "Autônomo (PF, sem MEI)";
            case "mei": return "MEI";
            case "me": return "ME (microempresa)";
            case "epp": return "EPP (pequeno porte)";
            default: return "Não definido";
        }
    }
    private String resumoPerfil() {
        if (porteNegocio().isEmpty()) return "contar pra gente";
        StringBuilder r = new StringBuilder(nomePorte(porteNegocio()));
        String[][] ats = {{"revendedor", "revendedor"}, {"servicos", "serviços"},
                {"loja", "loja física"}, {"online", "vendas online"}};
        for (String[] a : ats)
            if (temAtividade(a[0])) r.append(" • ").append(a[1]);
        return r.toString();
    }
    private double limiteMei() { return prefs().getFloat("limite_mei", 81000f); }
    private double dasMensal() { return prefs().getFloat("das_mensal", 0f); }

    private void dialogoNomeNegocio() {
        EditText nome = campo("Nome do seu negócio", false);
        nome.setText(prefs().getString("nome_negocio", ""));
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        form.addView(nome);
        new AlertDialog.Builder(this)
                .setTitle("Nome do negócio")
                .setView(form)
                .setPositiveButton("Salvar", (d, w) -> {
                    String n = nome.getText().toString().trim();
                    prefs().edit().putString("nome_negocio", n.isEmpty() ? "Seu negócio" : n).apply();
                    mostrar(telaAtual);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }
    /** Cabeçalho de fluxo: ← título / subtítulo (+ ação opcional à direita). */
    private View cabecalhoFluxo(String titulo, String subtitulo, String destinoVoltar, View acaoDireita) {
        LinearLayout cab = linha();
        TextView voltar = texto("←", 24, true, ON_SURFACE);
        voltar.setPadding(0, dp(8), dp(16), dp(8));
        voltar.setMinWidth(dp(48));
        voltar.setMinHeight(dp(48));
        voltar.setForeground(ripple(999));
        voltar.setOnClickListener(v -> { if (!pilha.isEmpty()) voltarTela(); else mostrar(destinoVoltar); });
        cab.addView(voltar);
        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        textos.addView(texto(titulo, 22, true, ON_SURFACE));
        if (subtitulo != null) textos.addView(texto(subtitulo, 13, false, ON_SURFACE_VARIANT));
        cab.addView(textos, new LinearLayout.LayoutParams(0, -2, 1));
        if (acaoDireita != null) cab.addView(acaoDireita);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(8));
        cab.setLayoutParams(lp);
        return cab;
    }

    // ---------- 1. Relatórios ----------
    private String[] intervaloPeriodo() {
        String hoje = Db.hoje();
        if (periodo == 0) return new String[]{hoje, hoje};
        if (periodo == 1) return new String[]{Db.deslocarDias(hoje, -6), hoje};
        return new String[]{Db.mesAtual() + "-01", hoje};
    }
    private void telaRelatorios() {
        content.addView(topoPrincipal());

        LinearLayout chips = linha();
        String[] rotulos = {"Hoje", "7 dias", "Este mês"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            chips.addView(chip(rotulos[i], periodo == i, v -> { periodo = idx; mostrar("relatorios"); }));
        }
        content.addView(rolavel(chips));
        content.addView(espaco(6));

        String[] iv = intervaloPeriodo();
        double faturamento = db.somaPeriodo("receita", iv[0], iv[1]);
        double custos = db.somaPeriodo("despesa", iv[0], iv[1]);
        double lucro = faturamento - custos;
        int nVendas = db.vendasPeriodo(iv[0], iv[1]);

        // variação vs. período anterior de mesma duração
        int duracao = Db.diasEntre(iv[0], iv[1]) + 1;
        String antFim = Db.deslocarDias(iv[0], -1);
        String antInicio = Db.deslocarDias(antFim, -(duracao - 1));
        double lucroAnt = db.somaPeriodo("receita", antInicio, antFim) - db.somaPeriodo("despesa", antInicio, antFim);

        // card-herói
        LinearLayout heroi = card(PRIMARY, 20);
        heroi.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout linhaTopo = linha();
        linhaTopo.addView(texto("Seu lucro livre", 15, true, MENTA_CLARA),
                new LinearLayout.LayoutParams(0, -2, 1));
        String variacao;
        if (lucroAnt == 0) variacao = lucro > 0 ? "▲ novo" : "—";
        else {
            double v = (lucro - lucroAnt) / Math.abs(lucroAnt) * 100;
            variacao = (v >= 0 ? "▲ " : "▼ ") + pct(Math.abs(v)) + " vs. antes";
        }
        TextView chipVar = texto(variacao, 12, true, Color.WHITE);
        chipVar.setBackground(rounded(Color.argb(60, 255, 255, 255), 999, 0, 0));
        chipVar.setPadding(dp(10), dp(5), dp(10), dp(5));
        linhaTopo.addView(chipVar);
        heroi.addView(linhaTopo);
        TextView valorHeroi = texto(brl(lucro), 34, true, Color.WHITE);
        valorHeroi.setSingleLine(true);
        valorHeroi.setAutoSizeTextTypeUniformWithConfiguration(20, 34, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        heroi.addView(valorHeroi);
        if (animacoesAtivas() && lucro != 0) {
            ValueAnimator contagem = ValueAnimator.ofFloat(0f, (float) lucro);
            contagem.setDuration(650);
            contagem.setInterpolator(new DecelerateInterpolator());
            contagem.addUpdateListener(a ->
                    valorHeroi.setText(brl(((Float) a.getAnimatedValue()).doubleValue())));
            contagem.start();
        }
        heroi.addView(texto(periodo == 0 ? "hoje" : periodo == 1 ? "nos últimos 7 dias" : "este mês",
                13, false, MENTA_CLARA));
        heroi.addView(espaco(10));

        double meta = prefs().getFloat("meta_mes", 3000f);
        double lucroMes = db.receitasMes() - db.despesasMes();
        double pctMeta = meta > 0 ? Math.max(0, Math.min(100, lucroMes / meta * 100)) : 0;
        LinearLayout linhaMeta = linha();
        linhaMeta.addView(texto("Meta do mês: " + brl(meta) + "  ✎", 13, true, Color.WHITE),
                new LinearLayout.LayoutParams(0, -2, 1));
        linhaMeta.addView(texto(pct(pctMeta), 13, true, TERTIARY_CONTAINER));
        heroi.addView(linhaMeta);
        ProgressBar barra = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        barra.setMax(100);
        barra.setProgress(animacoesAtivas() ? 0 : (int) pctMeta);
        barra.getProgressDrawable().setColorFilter(TERTIARY, android.graphics.PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams lpBarra = new LinearLayout.LayoutParams(-1, dp(10));
        lpBarra.setMargins(0, dp(6), 0, dp(6));
        barra.setLayoutParams(lpBarra);
        heroi.addView(barra);
        if (animacoesAtivas() && pctMeta > 0) {
            ObjectAnimator animBarra = ObjectAnimator.ofInt(barra, "progress", 0, (int) pctMeta);
            animBarra.setDuration(700);
            animBarra.setInterpolator(new DecelerateInterpolator());
            animBarra.start();
        }
        double falta = meta - lucroMes;
        heroi.addView(texto(falta > 0
                        ? "Faltam " + brl(falta) + " para bater sua meta com folga."
                        : "Meta batida! O que vier agora é folga. 🎉",
                13, false, MENTA_CLARA));
        heroi.setForeground(ripple(20));
        heroi.setOnClickListener(v -> dialogoMeta(meta));
        content.addView(heroi);

        // grid 2×2
        double margemMedia = margemMedia();
        int emAberto = db.clientesEmAberto();
        adicionarParMetricas(content,
                cardMetrica("Faturamento", brl(faturamento),
                        nVendas + (nVendas == 1 ? " venda" : " vendas"), null),
                cardMetrica("Custos", brl(custos), "despesas pagas", null));
        String subReceber = emAberto > 0
                ? emAberto + (emAberto == 1 ? " cliente em aberto" : " clientes em aberto")
                : "nada em aberto";
        adicionarParMetricas(content,
                cardMetrica("A receber ↗", brl(db.aReceber()), subReceber,
                        v -> mostrar("clientes")),
                cardMetrica("Margem média", pct(margemMedia), "do seu catálogo", null));

        // insight de margem (sugestão gentil com dado real)
        Db.Produto menor = null;
        for (Db.Produto p : db.produtosAtivos())
            if (p.preco > 0 && p.custo > 0 && (menor == null || p.margem() < menor.margem())) menor = p;
        if (menor != null && menor.margem() < 45) {
            double sugerido = menor.custo / (1 - 0.45);
            final Db.Produto menorFinal = menor;
            LinearLayout insight = cardGentil();
            insight.addView(texto("✦  Oportunidade de margem", 15, true, ON_SECONDARY_CONTAINER));
            insight.addView(texto("“" + menor.nome + "” está com margem de " + pct(menor.margem())
                    + " (" + brl(menor.preco) + "). A " + brl(sugerido)
                    + " você chega nos 45% ideais sem espantar o cliente.", 14, false, ON_SECONDARY_CONTAINER));
            insight.addView(espaco(8));
            LinearLayout lb = linha();
            lb.addView(pill("Simular novo preço ↗", SECONDARY, Color.WHITE, v -> {
                precificarCusto = menorFinal.custo;
                mostrar("precificar");
            }));
            insight.addView(lb);
            content.addView(insight);
        }

        // o que mais dá retorno
        content.addView(espaco(8));
        content.addView(texto("O que mais dá retorno", 18, true, ON_SURFACE));
        String[] filtros = {"todos", "produto", "servico"};
        int sel = filtroRetorno.equals("produto") ? 1 : filtroRetorno.equals("servico") ? 2 : 0;
        content.addView(segmented(new String[]{"Todos", "Produtos", "Serviços"}, sel,
                i -> { filtroRetorno = filtros[i]; mostrar("relatorios"); }));

        List<Db.Produto> itens = new ArrayList<>();
        for (Db.Produto p : db.produtosAtivos())
            if (filtroRetorno.equals("todos") || filtroRetorno.equals(p.tipo)) itens.add(p);
        Collections.sort(itens, (a, b) -> Double.compare(retorno(b), retorno(a)));
        if (itens.isEmpty())
            content.addView(texto("Nada por aqui ainda. Lance sua primeira venda no botão +.", 14, false, ON_SURFACE_VARIANT));
        int mostrados = 0;
        for (Db.Produto p : itens) {
            if (mostrados++ >= 5) break;
            content.addView(linhaRetorno(p));
        }

        // taxa de marketplace já descontada, mas visível (transparência)
        double taxasMaq = db.taxasMaquininhaPeriodo(iv[0], iv[1]);
        if (taxasMaq > 0) {
            content.addView(texto("Taxas de maquininha no período: "
                    + brl(taxasMaq) + " (já descontadas do que entrou).",
                    12, false, ON_SURFACE_VARIANT));
        }
        double taxasMarket = db.taxasMarketplacePeriodo(iv[0], iv[1]);
        if (taxasMarket > 0) {
            content.addView(espaco(6));
            content.addView(texto("Taxas de marketplace no período: "
                    + brl(taxasMarket) + " (já descontadas do que entrou).",
                    12, false, ON_SURFACE_VARIANT));
        }
        adicionarCardPerfil();

        // acessos discretos; a ordem segue o perfil do negócio
        content.addView(espaco(10));
        LinearLayout atalhos = linha();
        boolean destaqueContratos = temAtividade("servicos");
        boolean destaquePedidos = temAtividade("online") || temAtividade("revendedor");
        if (destaqueContratos)
            atalhos.addView(chip("Contratos 🔁", true, v -> mostrar("contratos")));
        if (destaquePedidos)
            atalhos.addView(chip("Pedidos 📦", true, v -> mostrar("pedidos")));
        if (!destaquePedidos)
            atalhos.addView(chip("Pedidos", false, v -> mostrar("pedidos")));
        if (!destaqueContratos)
            atalhos.addView(chip("Contratos", false, v -> mostrar("contratos")));
        atalhos.addView(chip("A pagar / receber", false, v -> mostrar("contas")));
        atalhos.addView(chip("Clientes", false, v -> mostrar("clientes")));
        atalhos.addView(chip("Meu dinheiro", false, v -> mostrar("dinheiro")));
        if (mostrarRadarMei())
            atalhos.addView(chip("Radar MEI", false, v -> mostrar("mei")));
        atalhos.addView(chip("Quanto cobrar?", false, v -> { precificarCusto = 0; mostrar("precificar"); }));
        content.addView(rolavel(atalhos));

        if (db.temExemplos()) {
            content.addView(espaco(8));
            content.addView(texto("Você está vendo dados de exemplo para conhecer o app.", 13, false, ON_SURFACE_VARIANT));
            LinearLayout lb = linha();
            lb.addView(pill("Apagar dados de exemplo", SURFACE, SECONDARY, v -> confirmarApagarExemplos()));
            content.addView(lb);
        }
    }
    private double retorno(Db.Produto p) {
        int q = db.qtdVendida(p.id);
        return (p.preco - p.custo) * Math.max(1, q);
    }
    private double margemMedia() {
        double soma = 0; int n = 0;
        for (Db.Produto p : db.produtosAtivos()) if (p.preco > 0) { soma += p.margem(); n++; }
        return n == 0 ? 0 : soma / n;
    }
    /**
     * Par de cards de métrica: lado a lado no normal; empilhados (1 coluna)
     * em tela estreita (<360dp), para valores grandes não quebrarem.
     */
    private void adicionarParMetricas(LinearLayout pai, View a, View b) {
        if (telaEstreita()) {
            pai.addView(a);
            pai.addView(b);
            return;
        }
        LinearLayout g = linha();
        g.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
        View esp = espaco(0);
        esp.setLayoutParams(new LinearLayout.LayoutParams(dp(12), 1));
        g.addView(esp);
        g.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        pai.addView(g);
    }
    private LinearLayout cardMetrica(String titulo, String valor, String sub, View.OnClickListener acao) {
        LinearLayout c = card(SURFACE, 18);
        c.addView(textoUmaLinha(titulo, 13, true, ON_SURFACE_VARIANT));
        TextView v = texto(valor, 20, true, ON_SURFACE);
        v.setSingleLine(true);
        v.setAutoSizeTextTypeUniformWithConfiguration(14, 20, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        c.addView(v);
        c.addView(textoUmaLinha(sub, 12, false, ON_SURFACE_VARIANT));
        if (acao != null) { c.setForeground(ripple(18)); c.setOnClickListener(acao); }
        return c;
    }
    private View linhaRetorno(Db.Produto p) {
        LinearLayout c = card(SURFACE, 16);
        LinearLayout l = linha();
        TextView icone = texto(p.servico() ? "✦" : "▦", 18, true, p.servico() ? SECONDARY : PRIMARY);
        icone.setGravity(Gravity.CENTER);
        icone.setBackground(rounded(p.servico() ? TERTIARY_CONTAINER : MENTA_CLARA, 12, 0, 0));
        icone.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        l.addView(icone);
        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        textos.setPadding(dp(12), 0, 0, 0);
        textos.addView(textoUmaLinha(p.nome, 15, true, ON_SURFACE));
        textos.addView(texto((p.servico() ? "Serviço" : "Produto") + " • Margem " + pct(p.margem()),
                12, false, ON_SURFACE_VARIANT));
        l.addView(textos, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout valores = new LinearLayout(this);
        valores.setOrientation(LinearLayout.VERTICAL);
        valores.setGravity(Gravity.END);
        int q = db.qtdVendida(p.id);
        TextView v1 = texto(brl(retorno(p)), 15, true, PRIMARY); v1.setGravity(Gravity.END);
        TextView v2 = texto(q > 0 ? q + " vendidos" : "lucro/venda", 12, false, ON_SURFACE_VARIANT);
        v2.setGravity(Gravity.END);
        valores.addView(v1); valores.addView(v2);
        l.addView(valores);
        c.addView(l);
        return c;
    }
    private void dialogoMeta(double atual) {
        if (barrarSomenteLeitura()) return;
        EditText campoMeta = campo("Ex.: 3000", true);
        campoMeta.setText(String.format(Locale.US, "%.0f", atual));
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        form.addView(texto("Quanto você quer lucrar por mês?", 14, false, ON_SURFACE_VARIANT));
        form.addView(campoMeta);
        TextView erroMeta = erroForm();
        form.addView(erroMeta);
        AlertDialog dlgMeta = new AlertDialog.Builder(this)
                .setTitle("Meta do mês")
                .setView(form)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlgMeta.setOnShowListener(d -> dlgMeta.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    double m = lerNumero(campoMeta);
                    if (m <= 0) {
                        mostrarErro(erroMeta, "Informe um valor maior que zero.");
                        campoMeta.requestFocus();
                        return;
                    }
                    prefs().edit().putFloat("meta_mes", (float) m).apply();
                    dlgMeta.dismiss();
                    mostrar(telaAtual);
                }));
        dlgMeta.show();
    }
    private void confirmarApagarExemplos() {
        if (barrarSomenteLeitura()) return;
        new AlertDialog.Builder(this)
                .setTitle("Apagar exemplos?")
                .setMessage("Produtos, clientes e lançamentos de exemplo serão apagados. O que você cadastrou fica.")
                .setPositiveButton("Apagar", (d, w) -> {
                    db.apagarExemplos();
                    prefs().edit().putBoolean("exemplos_apagados", true).apply();
                    aviso("Exemplos apagados. Bom começo!");
                    mostrar(telaAtual);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------- 2. Lançamento Rápido ----------
    private void telaLancar() {
        content.addView(cabecalhoFluxo("Novo lançamento", "Tudo em uma única tela", "relatorios", null));

        String[] tipos = {"produto", "servico", "despesa"};
        int sel = tipoLanc.equals("servico") ? 1 : tipoLanc.equals("despesa") ? 2 : 0;
        content.addView(segmented(new String[]{"Produto", "Serviço", "Despesa"}, sel, i -> {
            tipoLanc = tipos[i];
            mostrar("lancar");
        }));

        boolean despesa = tipoLanc.equals("despesa");
        content.addView(texto(despesa ? "Com o que você gastou?" : "Nome", 14, true, ON_SURFACE));
        EditText nome = campo(despesa ? "Ex.: embalagens, transporte…" : "Ex.: Camiseta básica", false);
        nome.setText(lancNome);
        nome.addTextChangedListener(simples(s -> lancNome = s));
        content.addView(nome);

        content.addView(texto(despesa ? "Valor da despesa (R$)" : "Custo unitário (R$)", 14, true, ON_SURFACE));
        EditText custo = campo("0,00", true);
        custo.setText(lancCusto);
        content.addView(custo);
        if (!despesa)
            content.addView(texto("Inclua matéria-prima, embalagem ou horas dedicadas",
                    12, false, ON_SURFACE_VARIANT));

        EditText preco = null;
        if (!despesa) {
            // card sugestão de preço (gentil), recalcula com o custo
            LinearLayout sugestao = cardGentil();
            sugestao.addView(texto("✦  Sugestão de preço", 15, true, ON_SECONDARY_CONTAINER));
            TextView lucroUnit = texto("", 13, false, ON_SECONDARY_CONTAINER);
            LinearLayout chipsMargem = linha();
            sugestao.addView(espaco(6));
            sugestao.addView(rolavel(chipsMargem));
            sugestao.addView(lucroUnit);
            LinearLayout lb = linha();
            TextView btnAplicar = pill("Aplicar", SECONDARY, Color.WHITE, null);
            lb.addView(btnAplicar);
            sugestao.addView(lb);
            content.addView(sugestao);

            content.addView(texto("Preço de venda (R$)", 14, true, ON_SURFACE));
            preco = campo("0,00", true);
            preco.setText(lancPreco);
            preco.addTextChangedListener(simples(s -> lancPreco = s));
            content.addView(preco);
            final EditText precoFinal = preco;

            Runnable atualizarSugestao = () -> {
                double c = parseNum(custo.getText().toString());
                chipsMargem.removeAllViews();
                for (int m : new int[]{35, 45, 60}) {
                    double p = c > 0 ? c / (1 - m / 100.0) : 0;
                    String rotulo = (m == 45 ? "Ideal " : "") + m + "% • " + brl(p);
                    chipsMargem.addView(chip(rotulo, margemSel == m, v -> {
                        margemSel = m;
                        mostrar("lancar");
                    }));
                }
                double pSel = c > 0 ? c / (1 - margemSel / 100.0) : 0;
                lucroUnit.setText(c > 0
                        ? "Lucro unitário: " + brl(pSel - c) + " por venda"
                        : "Informe o custo e a gente sugere o preço.");
                btnAplicar.setText("Aplicar " + brl(pSel));
                btnAplicar.setOnClickListener(v -> {
                    if (pSel <= 0) { aviso("Informe o custo primeiro"); return; }
                    precoFinal.setText(String.format(new Locale("pt", "BR"), "%.2f", pSel));
                });
            };
            custo.addTextChangedListener(simples(s -> { lancCusto = s; atualizarSugestao.run(); }));
            atualizarSugestao.run();
        } else {
            custo.addTextChangedListener(simples(s -> lancCusto = s));
        }

        if (!despesa) {
            content.addView(texto("Quantidade", 14, true, ON_SURFACE));
            LinearLayout stepper = linha();
            TextView menos = pill("−", SURFACE, PRIMARY, v -> {
                if (qtdLanc > 1) { qtdLanc--; mostrar("lancar"); }
            });
            TextView qtdTxt = texto(String.valueOf(qtdLanc), 18, true, ON_SURFACE);
            qtdTxt.setGravity(Gravity.CENTER);
            qtdTxt.setPadding(dp(20), 0, dp(20), 0);
            TextView mais = pill("+", SURFACE, PRIMARY, v -> { qtdLanc++; mostrar("lancar"); });
            stepper.addView(menos); stepper.addView(qtdTxt); stepper.addView(mais);
            content.addView(stepper);
        }

        if (!despesa) {
            content.addView(espaco(8));
            content.addView(texto("Cliente (opcional)", 14, true, ON_SURFACE));
            LinearLayout fidContainer = new LinearLayout(this);
            fidContainer.setOrientation(LinearLayout.VERTICAL);
            Runnable atualizarFidLanc = () -> {
                fidContainer.removeAllViews();
                String prog = textoProgressoFidelidade(lancClienteSel);
                if (prog != null) {
                    fidContainer.addView(texto("✦ " + prog, 13, true, SECONDARY));
                    if (premioDisponivel(lancClienteSel)) {
                        CheckBox aplicar = new CheckBox(this);
                        aplicar.setMinimumHeight(dp(48));
                        aplicar.setText("Aplicar prêmio nesta venda: " + promoDescricao());
                        aplicar.setChecked(lancAplicarPremio);
                        aplicar.setOnCheckedChangeListener(
                                (b, marcado) -> lancAplicarPremio = marcado);
                        fidContainer.addView(aplicar);
                    }
                }
            };
            SeletorCliente selLanc = montarSeletorCliente(lancClienteSel, id -> {
                lancClienteSel = id;
                atualizarFidLanc.run();
            });
            content.addView(selLanc.view);
            content.addView(fidContainer);
            atualizarFidLanc.run();
        }

        content.addView(espaco(8));
        content.addView(texto("Forma de pagamento", 14, true, ON_SURFACE));
        LinearLayout pagamentos = linha();
        for (String forma : new String[]{"Pix", "Cartão débito",
                "Cartão crédito", "Dinheiro"}) {
            pagamentos.addView(chip(forma, pagamentoSel.equals(forma), v -> {
                pagamentoSel = forma;
                if (!forma.equals("Cartão crédito")) cartaoParcelas = 1;
                mostrar("lancar");
            }));
        }
        content.addView(rolavel(pagamentos));
        if (pagamentoSel.startsWith("Cartão") && !despesa) {
            Maquininha.Config cfgMaq = configMaquininha();
            boolean debito = pagamentoSel.equals("Cartão débito");
            if (!debito) {
                content.addView(texto("Parcelas", 14, true, ON_SURFACE));
                LinearLayout stepperParc = linha();
                stepperParc.addView(pill("−", SURFACE, PRIMARY, v -> {
                    if (cartaoParcelas > 1) { cartaoParcelas--; mostrar("lancar"); }
                }));
                TextView parcTxt = texto(cartaoParcelas + "x", 18, true, ON_SURFACE);
                parcTxt.setGravity(Gravity.CENTER);
                parcTxt.setPadding(dp(20), 0, dp(20), 0);
                stepperParc.addView(parcTxt);
                stepperParc.addView(pill("+", SURFACE, PRIMARY, v -> {
                    if (cartaoParcelas < 12) { cartaoParcelas++; mostrar("lancar"); }
                }));
                content.addView(stepperParc);
            }
            int parc = debito ? 1 : cartaoParcelas;
            double taxaMaq = cfgMaq.taxaPara(debito ? "debito" : "credito", parc);
            int prazoMaq = cfgMaq.prazoPara(debito ? "debito" : "credito", parc);
            content.addView(texto("Maquininha: taxa de " + pctTxt(taxaMaq)
                    + " sai do valor; o líquido entra em A receber e dá "
                    + "baixa sozinho em " + prazoMaq + " dia(s)"
                    + (parc > 1 ? " (1ª parcela; as outras a cada "
                            + cfgMaq.intervaloParcelas + " dias)" : "")
                    + ". Ajuste em Configurações → Maquininha.",
                    12, false, ON_SURFACE_VARIANT));
        }

        final EditText precoRef = preco;
        content.addView(cta("Salvar lançamento", v -> salvarLancamento(nome, custo, precoRef)));
    }
    private TextWatcher simples(java.util.function.Consumer<String> aoMudar) {
        return new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { aoMudar.accept(s.toString()); }
            public void afterTextChanged(Editable s) { }
        };
    }
    private void salvarLancamento(EditText nome, EditText custo, EditText preco) {
        if (barrarSomenteLeitura()) return;
        String n = nome.getText().toString().trim();
        if (n.isEmpty()) { aviso("Dê um nome ao lançamento"); return; }
        double c = lerNumero(custo);
        if (tipoLanc.equals("despesa")) {
            if (c <= 0) { aviso("Informe o valor da despesa"); return; }
            db.addLanc("despesa", "Despesa", n + " • " + pagamentoSel, c, true);
            aviso("Despesa lançada!");
        } else {
            double p = preco == null ? 0 : lerNumero(preco);
            if (p <= 0) { aviso("Informe o preço de venda (ou aplique a sugestão)"); return; }
            Db.Produto item = db.produtoPorNomeQualquer(n);
            if (item != null && item.arquivado) db.arquivarProduto(item.id, false);
            if (item == null) {
                long id = db.addProduto(n, c, p, 0, tipoLanc);
                item = db.produtoPorNome(n);
                if (item == null) { aviso("Não consegui salvar. Tente de novo."); return; }
                item.id = id;
            } else {
                db.atualizarProduto(item.id, c, p);
                item.custo = c; item.preco = p;
            }
            Db.Cliente cliente = lancClienteSel > 0 ? db.clientePorId(lancClienteSel) : null;
            boolean usaPremio = cliente != null && premioDisponivel(cliente.id) && lancAplicarPremio;
            double desconto = usaPremio && !promoEhBrinde()
                    ? prefs().getFloat("promo_valor", 10f) : 0;
            String brinde = usaPremio && promoEhBrinde()
                    ? prefs().getString("promo_brinde", "brinde") : null;
            if (pagamentoSel.startsWith("Cartão")) {
                boolean debito = pagamentoSel.equals("Cartão débito");
                double liquido = db.venderCartao(item, qtdLanc, cliente,
                        configMaquininha(), debito ? "debito" : "credito",
                        debito ? 1 : cartaoParcelas, desconto, brinde);
                aviso("Venda no cartão: " + brl(liquido)
                        + " líquidos a receber da maquininha. ✓");
            } else {
                double recebido = db.vender(item, qtdLanc, cliente, true,
                        pagamentoSel, 0, desconto, brinde);
                aviso("Venda de " + brl(recebido) + " registrada! 🎉");
            }
        }
        lancNome = ""; lancCusto = ""; lancPreco = ""; qtdLanc = 1;
        lancClienteSel = 0; lancAplicarPremio = false;
        mostrar("relatorios");
    }

    /**
     * Seletor de cliente com busca pelo nome + cadastro na hora.
     * Usado em Vender, Lançamento Rápido, Pedido e Nova conta.
     * (Substitui o Spinner antigo, que resetava a seleção sozinho.)
     */
    private class SeletorCliente {
        LinearLayout view;
        EditText busca;
        LinearLayout sugestoes;
        TextView status;
        long selecionado = 0;
        String nomeSelecionado = "";
        boolean programatico;
        java.util.function.LongConsumer aoMudar;
        void selecionar(long id) {
            Db.Cliente cl = id > 0 ? db.clientePorId(id) : null;
            selecionado = cl == null ? 0 : cl.id;
            nomeSelecionado = cl == null ? "" : cl.nome;
            programatico = true;
            busca.setText(nomeSelecionado);
            busca.setSelection(nomeSelecionado.length());
            programatico = false;
            sugestoes.removeAllViews();
            status.setText(cl == null ? "" : "✓ Cliente: " + cl.nome);
            if (aoMudar != null) aoMudar.accept(selecionado);
        }
    }
    private SeletorCliente montarSeletorCliente(long preSelecionado,
                                                java.util.function.LongConsumer aoMudar) {
        SeletorCliente sel = new SeletorCliente();
        sel.aoMudar = aoMudar;
        sel.view = new LinearLayout(this);
        sel.view.setOrientation(LinearLayout.VERTICAL);
        sel.busca = campo("Buscar cliente: nome, CPF, número ou e-mail…", false);
        sel.busca.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        sel.view.addView(sel.busca);
        sel.sugestoes = new LinearLayout(this);
        sel.sugestoes.setOrientation(LinearLayout.VERTICAL);
        sel.view.addView(sel.sugestoes);
        sel.status = texto("", 13, true, PRIMARY);
        sel.view.addView(sel.status);
        LinearLayout lb = linha();
        lb.addView(pill("+ Cadastrar cliente agora", SURFACE, PRIMARY,
                v -> dialogoCliente(null, id -> sel.selecionar(id))));
        sel.view.addView(lb);
        sel.busca.addTextChangedListener(simples(textoDigitado -> {
            if (sel.programatico) return;
            String termo = textoDigitado.trim().toLowerCase(Locale.ROOT);
            if (!textoDigitado.trim().equals(sel.nomeSelecionado)) {
                sel.selecionado = 0;
                sel.nomeSelecionado = "";
                sel.status.setText("");
                if (sel.aoMudar != null) sel.aoMudar.accept(0L);
            }
            sel.sugestoes.removeAllViews();
            if (termo.isEmpty()) return;
            int mostrados = 0;
            for (Db.Cliente cl : db.clientes()) {
                if (mostrados >= 5) break;
                if (!clienteCombinaBusca(cl, termo)) continue;
                mostrados++;
                TextView opcao = texto("👤 " + cl.nome
                        + (cl.telefone != null && !cl.telefone.isEmpty()
                                ? "  •  " + cl.telefone : ""), 15, false, ON_SURFACE);
                opcao.setBackground(rounded(SURFACE, 12, OUTLINE_VARIANT, 1));
                opcao.setPadding(dp(14), dp(12), dp(14), dp(12));
                opcao.setMinHeight(dp(48));
                opcao.setForeground(ripple(12));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.setMargins(0, dp(3), 0, dp(3));
                opcao.setLayoutParams(lp);
                final long idCl = cl.id;
                opcao.setOnClickListener(v -> sel.selecionar(idCl));
                sel.sugestoes.addView(opcao);
            }
            if (mostrados == 0)
                sel.sugestoes.addView(texto(
                        "Nenhum cliente com esse nome. Cadastre no botão abaixo 👇",
                        13, false, ON_SURFACE_VARIANT));
        }));
        if (preSelecionado > 0) sel.selecionar(preSelecionado);
        return sel;
    }

    // ---------- 3. Gestão de Clientes ----------
    private static class ContaCliente {
        Db.Cliente cliente; double aberto; String vencimento; String item;
    }
    private List<ContaCliente> contasClientes() {
        Map<Long, ContaCliente> mapa = new HashMap<>();
        for (Db.Cliente cl : db.clientes()) {
            ContaCliente cc = new ContaCliente();
            cc.cliente = cl;
            mapa.put(cl.id, cc);
        }
        for (Db.Lancamento l : db.lancamentos()) {
            if (!"receita".equals(l.tipo) || l.pago || l.clienteId <= 0) continue;
            ContaCliente cc = mapa.get(l.clienteId);
            if (cc == null) continue;
            cc.aberto += l.valor;
            if (cc.item == null) cc.item = l.descricao;
            String venc = l.vencimento != null ? l.vencimento : l.data;
            if (cc.vencimento == null || venc.compareTo(cc.vencimento) < 0) cc.vencimento = venc;
        }
        List<ContaCliente> out = new ArrayList<>(mapa.values());
        Collections.sort(out, (a, b) -> Double.compare(b.aberto, a.aberto));
        return out;
    }
    private void telaClientes() {
        content.addView(cabecalhoFluxo("Gestão de clientes", "Contas e valores em um só lugar",
                "relatorios", pill("+ Novo", PRIMARY, Color.WHITE, v -> dialogoCliente(null, null))));

        List<ContaCliente> contas = contasClientes();
        int emAberto = 0;
        for (ContaCliente cc : contas) if (cc.aberto > 0) emAberto++;
        int recorrentes = db.clientesRecorrentes();
        adicionarParMetricas(content,
                cardMetrica("A receber", brl(db.aReceber()),
                        emAberto + (emAberto == 1 ? " em aberto" : " em aberto"), null),
                cardMetrica("Clientes ativos", String.valueOf(contas.size()),
                        recorrentes + (recorrentes == 1 ? " recorrente" : " recorrentes"), null));

        EditText busca = campo("Buscar cliente por nome ou item…", false);
        busca.setText(buscaClientes);
        busca.setSelection(buscaClientes.length());
        content.addView(busca);

        LinearLayout chips = linha();
        chips.addView(chip("Todos", filtroClientes.equals("todos"),
                v -> { filtroClientes = "todos"; mostrar("clientes"); }));
        chips.addView(chip("Em aberto (" + emAberto + ")", filtroClientes.equals("aberto"),
                v -> { filtroClientes = "aberto"; mostrar("clientes"); }));
        chips.addView(chip("Em dia", filtroClientes.equals("emdia"),
                v -> { filtroClientes = "emdia"; mostrar("clientes"); }));
        content.addView(rolavel(chips));
        content.addView(botaoLargo("+ Cadastrar cliente", PRIMARY, Color.WHITE,
                v -> dialogoCliente(null, null)));

        LinearLayout lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        content.addView(lista);
        Runnable preencher = () -> preencherClientes(lista, contas);
        busca.addTextChangedListener(simples(s -> { buscaClientes = s; preencher.run(); }));
        preencher.run();
    }
    private void preencherClientes(LinearLayout lista, List<ContaCliente> contas) {
        lista.removeAllViews();
        String hoje = Db.hoje();

        // lembrete gentil: vencimento hoje ou atrasado
        ContaCliente urgente = null;
        for (ContaCliente cc : contas)
            if (cc.aberto > 0 && cc.vencimento != null && cc.vencimento.compareTo(hoje) <= 0) { urgente = cc; break; }
        if (urgente != null) {
            final ContaCliente u = urgente;
            LinearLayout lembrete = cardGentil();
            lembrete.addView(texto("✦  Lembrete gentil disponível", 15, true, ON_SECONDARY_CONTAINER));
            lembrete.addView(texto(u.cliente.nome + " tem " + brl(u.aberto)
                    + (u.vencimento.equals(hoje) ? " vencendo hoje." : " em aberto há "
                    + Db.diasEntre(u.vencimento, hoje) + " dia(s).")
                    + " Uma mensagem carinhosa resolve na maioria das vezes.", 14, false, ON_SECONDARY_CONTAINER));
            lembrete.addView(espaco(8));
            LinearLayout lb = linha();
            lb.addView(pill("Copiar lembrete", SECONDARY, Color.WHITE, v -> copiarLembrete(u)));
            lembrete.addView(lb);
            lista.addView(lembrete);
        }

        String termo = buscaClientes.trim().toLowerCase(Locale.ROOT);
        int mostrados = 0;
        for (ContaCliente cc : contas) {
            boolean aberto = cc.aberto > 0;
            if (filtroClientes.equals("aberto") && !aberto) continue;
            if (filtroClientes.equals("emdia") && aberto) continue;
            if (!termo.isEmpty() && !clienteCombinaBusca(cc.cliente, termo)
                    && (cc.item == null
                            || !cc.item.toLowerCase(Locale.ROOT).contains(termo))) continue;
            mostrados++;
            lista.addView(cardCliente(cc));
        }

        double semCliente = db.aReceberSemCliente();
        if (semCliente > 0 && !filtroClientes.equals("emdia")) {
            LinearLayout c = card(SURFACE, 18);
            c.addView(texto("Vendas em aberto sem cliente", 15, true, ON_SURFACE));
            c.addView(texto(brl(semCliente) + " aguardando recebimento", 14, false, SECONDARY));
            c.addView(espaco(6));
            LinearLayout lb = linha();
            lb.addView(pill("Dar baixa", SURFACE, PRIMARY, v ->
                    confirmarBaixa("Dar baixa no aberto?",
                            brl(semCliente) + " em vendas sem cliente.\n\n"
                                    + "Confirme só se esse dinheiro já caiu na sua conta.",
                            () -> {
                                db.darBaixaSemCliente();
                                aviso("Recebido! ✓");
                                mostrar("clientes");
                            })));
            c.addView(lb);
            lista.addView(c);
        }
        if (mostrados == 0 && semCliente <= 0)
            lista.addView(texto("Nenhum cliente aqui. Toque em + Novo para cadastrar.",
                    14, false, ON_SURFACE_VARIANT));
    }
    /** Busca de cliente por nome, CPF/CNPJ, número ou e-mail. */
    private boolean clienteCombinaBusca(Db.Cliente cl, String termo) {
        if (termo == null || termo.isEmpty()) return true;
        String t = termo.trim().toLowerCase(Locale.ROOT);
        String alvo = ((cl.nome == null ? "" : cl.nome) + " "
                + (cl.email == null ? "" : cl.email)).toLowerCase(Locale.ROOT);
        if (alvo.contains(t)) return true;
        String digitosTermo = t.replaceAll("\\D", "");
        if (digitosTermo.length() >= 3) {
            String doc = cl.documento == null ? "" : cl.documento.replaceAll("\\D", "");
            String tel = cl.telefone == null ? "" : cl.telefone.replaceAll("\\D", "");
            if (doc.contains(digitosTermo) || tel.contains(digitosTermo)) return true;
        }
        return false;
    }
    private void abrirEmail(String email) {
        try {
            startActivity(new Intent(Intent.ACTION_SENDTO,
                    Uri.parse("mailto:" + email.trim())));
        } catch (Exception e) {
            aviso("Não achei um app de e-mail neste aparelho.");
        }
    }
    private View cardCliente(ContaCliente cc) {
        LinearLayout c = card(SURFACE, 18);
        LinearLayout l = linha();
        TextView avatar = texto(iniciais(cc.cliente.nome), 15, true, PRIMARY);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(rounded(MENTA_CLARA, 999, 0, 0));
        avatar.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        l.addView(avatar);
        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        textos.setPadding(dp(12), 0, 0, 0);
        textos.addView(textoUmaLinha(cc.cliente.nome, 16, true, ON_SURFACE));
        String detalhe;
        if ("catalogo".equals(telaAtual)) {
            StringBuilder contato = new StringBuilder();
            if (cc.cliente.telefone != null && !cc.cliente.telefone.isEmpty())
                contato.append(cc.cliente.telefone);
            if (cc.cliente.email != null && !cc.cliente.email.isEmpty()) {
                if (contato.length() > 0) contato.append(" • ");
                contato.append(cc.cliente.email);
            }
            if (cc.cliente.documento != null && !cc.cliente.documento.isEmpty()) {
                if (contato.length() > 0) contato.append(" • ");
                contato.append(cc.cliente.documento);
            }
            detalhe = contato.length() > 0 ? contato.toString() : "Sem contato ainda — toque em Editar";
        } else {
            detalhe = cc.item != null ? cc.item
                    : (cc.cliente.telefone != null && !cc.cliente.telefone.isEmpty()
                            ? cc.cliente.telefone : "Sem pendências");
        }
        textos.addView(textoUmaLinha(detalhe, 12, false, ON_SURFACE_VARIANT));
        l.addView(textos, new LinearLayout.LayoutParams(0, -2, 1));
        if (cc.aberto > 0) {
            TextView valor = texto(brl(cc.aberto), 16, true, ON_SURFACE);
            valor.setGravity(Gravity.END);
            l.addView(valor);
        }
        c.addView(l);
        c.addView(espaco(8));

        LinearLayout rodape = linha();
        if (cc.aberto > 0) {
            String hoje = Db.hoje();
            String status;
            if (cc.vencimento != null && cc.vencimento.equals(hoje)) status = "Vence hoje";
            else if (cc.vencimento != null && cc.vencimento.compareTo(hoje) < 0)
                status = "Em aberto • " + Db.diasEntre(cc.vencimento, hoje) + "d";
            else status = "Em aberto";
            rodape.addView(texto(status, 13, true, SECONDARY), new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            TextView emDia = texto("Em dia", 12, true, PRIMARY);
            emDia.setBackground(rounded(MENTA_CLARA, 999, 0, 0));
            emDia.setPadding(dp(10), dp(5), dp(10), dp(5));
            LinearLayout wrap = linha();
            wrap.addView(emDia);
            rodape.addView(wrap, new LinearLayout.LayoutParams(0, -2, 1));
        }
        if (cc.cliente.telefone != null && !cc.cliente.telefone.isEmpty()) {
            rodape.addView(pill("WhatsApp", SURFACE, PRIMARY, v -> abrirWhatsApp(cc.cliente.telefone)));
            View esp = espaco(0); esp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
            rodape.addView(esp);
        }
        if (cc.aberto > 0) {
            rodape.addView(pill("Cobrar com Pix", PRIMARY, Color.WHITE,
                    v -> cobrarComPix(0, 0, cc.cliente.id, cc.aberto,
                            "Cobrança Pix — " + cc.cliente.nome,
                            cc.item == null ? "Valor em aberto" : cc.item)));
            View espPix = espaco(0);
            espPix.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
            rodape.addView(espPix);
            rodape.addView(pill("Dar baixa", SURFACE, PRIMARY, v ->
                    confirmarBaixa("Dar baixa de " + cc.cliente.nome + "?",
                            brl(cc.aberto) + " em aberto.\n\n"
                                    + "Confirme só se esse dinheiro já caiu na sua conta.",
                            () -> {
                                db.darBaixaCliente(cc.cliente.id);
                                aviso("Recebido de " + cc.cliente.nome + "! ✓");
                                mostrar(telaAtual);
                            })));
        }
        c.addView(rodape);
        if ("catalogo".equals(telaAtual)) {
            c.addView(espaco(8));
            LinearLayout acoesCatalogo = linha();
            acoesCatalogo.addView(pill("✎ Editar cliente", SURFACE, PRIMARY,
                    v -> dialogoCliente(cc.cliente, null)));
            if (cc.cliente.email != null && !cc.cliente.email.isEmpty()) {
                View espEmail = espaco(0);
                espEmail.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
                acoesCatalogo.addView(espEmail);
                acoesCatalogo.addView(pill("E-mail", SURFACE, PRIMARY,
                        v -> abrirEmail(cc.cliente.email)));
            }
            c.addView(rolavel(acoesCatalogo));
        }
        String prog = textoProgressoFidelidade(cc.cliente.id);
        if (prog != null) {
            c.addView(espaco(6));
            c.addView(texto("✦ " + prog, 13, true, SECONDARY));
        }
        c.setForeground(ripple(18));
        c.setOnClickListener(v -> {
            clienteFichaId = cc.cliente.id;
            clienteFichaOrigem = telaAtual;
            mostrar("cliente_ficha");
        });
        return c;
    }
    private String iniciais(String nome) {
        if (nome == null || nome.trim().isEmpty()) return "?";
        String[] partes = nome.trim().split("\\s+");
        String ini = partes[0].substring(0, 1);
        if (partes.length > 1) ini += partes[partes.length - 1].substring(0, 1);
        return ini.toUpperCase(Locale.ROOT);
    }
    private void copiarLembrete(ContaCliente cc) {
        String primeiro = cc.cliente.nome.split("\\s+")[0];
        String msg = "Oi, " + primeiro + "! Tudo bem? 😊 Passando só pra lembrar do valor de "
                + brl(cc.aberto) + " que ficou em aberto aqui comigo. "
                + "Quando puder acertar, me avisa — aceito Pix. Obrigado(a) pela preferência!";
        if (!chavePix().isEmpty() && conta.podeEditarAgora()) {
            Db.Pagamento pg = gerarCobranca(0, 0, cc.cliente.id, cc.aberto);
            if (pg != null)
                msg += "\n\nPra facilitar, o Pix copia e cola (cole no app do seu "
                        + "banco, em Pix → Copia e Cola):\n\n" + pg.codigo;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("lembrete", msg));
        aviso("Lembrete copiado! É só colar no WhatsApp.");
    }
    private void abrirWhatsApp(String telefone) {
        String digitos = telefone.replaceAll("\\D", "");
        if (!digitos.startsWith("55")) digitos = "55" + digitos;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + digitos)));
        } catch (Exception e) {
            aviso("Não consegui abrir o WhatsApp.");
        }
    }
    /**
     * Cadastro de cliente (mesmo formulário na Gestão, no Catálogo e nos
     * fluxos de venda/pedido): nome, CPF/CNPJ, número (WhatsApp) e e-mail
     * visíveis no formulário principal; endereço/observações em "mais
     * dados". Só o nome é obrigatório — CPF/e-mail inválidos avisam e
     * deixam salvar tocando de novo, pra não travar cadastro rápido.
     * Erro aparece na tela e o formulário NÃO fecha perdendo o digitado.
     */
    private void dialogoCliente(Db.Cliente existente, java.util.function.LongConsumer aoSalvar) {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto("Nome *", 13, true, ON_SURFACE_VARIANT));
        EditText nome = campo("Nome do cliente", false);
        nome.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        form.addView(nome);
        form.addView(texto("CPF ou CNPJ", 13, true, ON_SURFACE_VARIANT));
        EditText doc = campo("000.000.000-00", false);
        doc.setInputType(InputType.TYPE_CLASS_NUMBER);
        mascaraDocumento(doc);
        form.addView(doc);
        form.addView(texto("Número (WhatsApp)", 13, true, ON_SURFACE_VARIANT));
        EditText tel = campo("(11) 98765-4321", false);
        tel.setInputType(InputType.TYPE_CLASS_PHONE);
        mascaraWhatsApp(tel);
        form.addView(tel);
        form.addView(texto("E-mail", 13, true, ON_SURFACE_VARIANT));
        EditText email = campo("cliente@email.com", false);
        email.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        form.addView(email);
        LinearLayout maisDados = new LinearLayout(this);
        maisDados.setOrientation(LinearLayout.VERTICAL);
        maisDados.setVisibility(existente == null ? View.GONE : View.VISIBLE);
        EditText endereco = campo("Endereço (opcional)", false);
        EditText obs = campo("Observações (opcional)", false);
        maisDados.addView(endereco); maisDados.addView(obs);
        TextView alternar = pill(existente == null ? "＋ Mais dados (opcional)" : "－ Menos dados",
                SURFACE, PRIMARY, null);
        alternar.setOnClickListener(v -> {
            boolean mostrarMais = maisDados.getVisibility() != View.VISIBLE;
            maisDados.setVisibility(mostrarMais ? View.VISIBLE : View.GONE);
            alternar.setText(mostrarMais ? "－ Menos dados" : "＋ Mais dados (opcional)");
        });
        if (existente != null) {
            nome.setText(existente.nome);
            doc.setText(formatarDocumento(existente.documento == null ? "" : existente.documento));
            tel.setText(existente.telefone);
            email.setText(existente.email);
            endereco.setText(existente.endereco);
            obs.setText(existente.observacoes);
        }
        TextView erro = erroForm();
        LinearLayout lbAlt = linha();
        lbAlt.addView(alternar);
        form.addView(lbAlt);
        form.addView(maisDados);
        form.addView(erro);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        final boolean[] confirmouDuplicado = {false};
        final boolean[] confirmouAvisos = {false};
        // se corrigir o campo depois do aviso, o aviso vale de novo
        doc.addTextChangedListener(simples(t -> confirmouAvisos[0] = false));
        email.addTextChangedListener(simples(t -> confirmouAvisos[0] = false));
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(existente == null ? "Cadastrar cliente" : "Editar cliente")
                .setView(rolagem)
                .setPositiveButton("Salvar cliente", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String n = nome.getText().toString().trim();
                    if (n.isEmpty()) {
                        mostrarErro(erro, "Falta o nome do cliente. "
                                + "Só ele é obrigatório — CPF, número e e-mail "
                                + "você completa quando tiver.");
                        nome.requestFocus();
                        return;
                    }
                    if (existente == null && !confirmouDuplicado[0]) {
                        Db.Cliente igual = db.clientePorNome(n);
                        if (igual != null) {
                            confirmouDuplicado[0] = true;
                            mostrarErro(erro, "Já existe um cliente chamado \"" + igual.nome
                                    + "\". Se for outra pessoa, toque em Salvar de novo.");
                            return;
                        }
                    }
                    String docTxt = doc.getText().toString().trim();
                    String emailTxt = email.getText().toString().trim();
                    if (!confirmouAvisos[0]) {
                        StringBuilder avisos = new StringBuilder();
                        if (!docTxt.isEmpty() && !documentoValido(docTxt))
                            avisos.append("Esse CPF/CNPJ não parece válido "
                                    + "(confira os números). ");
                        if (!emailTxt.isEmpty() && !emailValido(emailTxt))
                            avisos.append("Esse e-mail não parece válido "
                                    + "(ex.: cliente@email.com). ");
                        if (avisos.length() > 0) {
                            confirmouAvisos[0] = true;
                            mostrarErro(erro, avisos
                                    + "Se estiver certo assim mesmo, toque em Salvar de novo.");
                            return;
                        }
                    }
                    try {
                        long id;
                        if (existente == null) {
                            id = db.addCliente(n, tel.getText().toString().trim(),
                                    docTxt, emailTxt,
                                    endereco.getText().toString().trim(),
                                    obs.getText().toString().trim());
                            if (id <= 0) throw new IllegalStateException("insert");
                            aviso("Cliente " + n + " cadastrado! ✓");
                        } else {
                            id = existente.id;
                            db.atualizarCliente(id, n, tel.getText().toString().trim(),
                                    docTxt, emailTxt,
                                    endereco.getText().toString().trim(),
                                    obs.getText().toString().trim());
                            aviso("Cliente atualizado! ✓");
                        }
                        dlg.dismiss();
                        if (aoSalvar != null) {
                            aoSalvar.accept(id);
                        } else {
                            // cliente novo aparece na lista: limpa busca/filtro
                            // que poderiam escondê-lo (bug relatado na v0.4)
                            buscaClientes = "";
                            filtroClientes = "todos";
                            buscaClientesCatalogo = "";
                            mostrar(telaAtual);
                        }
                    } catch (Exception e) {
                        mostrarErro(erro, "Não consegui salvar agora. "
                                + "Confira o nome e tente de novo — nada foi perdido.");
                    }
                }));
        dlg.show();
        nome.requestFocus();
    }

    // ---------- fidelidade / promoções ----------
    private boolean promoAtiva() {
        if (!prefs().getBoolean("promo_ativa", false)) return false;
        String validade = prefs().getString("promo_validade", "");
        return validade.isEmpty() || validade.compareTo(Db.hoje()) >= 0;
    }
    private int promoN() { return Math.max(1, prefs().getInt("promo_n", 10)); }
    private boolean promoEhBrinde() { return "brinde".equals(prefs().getString("promo_tipo", "desconto")); }
    private String promoDescricao() {
        return promoEhBrinde()
                ? "brinde: " + prefs().getString("promo_brinde", "brinde")
                : pct(prefs().getFloat("promo_valor", 10f)) + " de desconto";
    }
    /** Compras do ciclo atual (desconta os prêmios já resgatados). */
    private int comprasNoCiclo(long clienteId) {
        return db.comprasCliente(clienteId) - db.resgatesCliente(clienteId) * promoN();
    }
    private boolean premioDisponivel(long clienteId) {
        return promoAtiva() && clienteId > 0 && comprasNoCiclo(clienteId) >= promoN();
    }
    private String textoProgressoFidelidade(long clienteId) {
        if (!promoAtiva() || clienteId <= 0) return null;
        int feitas = comprasNoCiclo(clienteId);
        if (feitas >= promoN()) return "Prêmio disponível: " + promoDescricao() + " 🎁";
        int faltam = promoN() - feitas;
        return "Fidelidade: " + feitas + "/" + promoN() + " compras — faltam "
                + faltam + (faltam == 1 ? " compra" : " compras") + " pro prêmio ("
                + promoDescricao() + ")";
    }

    private void telaClienteFicha() {
        Db.Cliente cl = db.clientePorId(clienteFichaId);
        if (cl == null) { mostrar(clienteFichaOrigem); return; }
        content.addView(cabecalhoFluxo(cl.nome, "Ficha do cliente", clienteFichaOrigem,
                pill("Editar", SURFACE, PRIMARY, v -> dialogoCliente(cl, null))));

        LinearLayout dados = card(SURFACE, 18);
        if (cl.documento != null && !cl.documento.isEmpty()) {
            String digitos = cl.documento.replaceAll("\\D", "");
            String rotuloDoc = digitos.length() == 11 ? "CPF"
                    : digitos.length() == 14 ? "CNPJ" : "Documento";
            dados.addView(texto(rotuloDoc + ": " + formatarDocumento(cl.documento),
                    14, false, ON_SURFACE));
        }
        if (cl.telefone != null && !cl.telefone.isEmpty())
            dados.addView(texto("Número (WhatsApp): " + cl.telefone, 14, false, ON_SURFACE));
        if (cl.email != null && !cl.email.isEmpty())
            dados.addView(texto("E-mail: " + cl.email, 14, false, ON_SURFACE));
        if (cl.endereco != null && !cl.endereco.isEmpty())
            dados.addView(texto("Endereço: " + cl.endereco, 14, false, ON_SURFACE));
        if (cl.observacoes != null && !cl.observacoes.isEmpty())
            dados.addView(texto("Obs.: " + cl.observacoes, 14, false, ON_SURFACE_VARIANT));
        if (dados.getChildCount() == 0)
            dados.addView(texto("Sem CPF, número ou e-mail ainda. Toque em Editar para completar.",
                    14, false, ON_SURFACE_VARIANT));
        content.addView(dados);

        adicionarParMetricas(content,
                cardMetrica("Total comprado", brl(db.totalCompradoCliente(cl.id)),
                        db.comprasCliente(cl.id) + " compra(s)", null),
                cardMetrica("Em aberto", brl(db.abertoCliente(cl.id)),
                        db.abertoCliente(cl.id) > 0 ? "aguardando pagamento" : "tudo em dia ✓", null));

        String prog = textoProgressoFidelidade(cl.id);
        if (prog != null) {
            LinearLayout fid = cardGentil();
            fid.addView(texto("✦  Promoção de fidelidade", 15, true, ON_SECONDARY_CONTAINER));
            fid.addView(texto(prog, 14, false, ON_SECONDARY_CONTAINER));
            int feitas = Math.min(comprasNoCiclo(cl.id), promoN());
            ProgressBar barra = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            barra.setMax(promoN());
            barra.setProgress(feitas);
            barra.getProgressDrawable().setColorFilter(TERTIARY, android.graphics.PorterDuff.Mode.SRC_IN);
            LinearLayout.LayoutParams lpBarra = new LinearLayout.LayoutParams(-1, dp(10));
            lpBarra.setMargins(0, dp(8), 0, dp(4));
            barra.setLayoutParams(lpBarra);
            fid.addView(barra);
            content.addView(fid);
        }

        LinearLayout acoes = linha();
        if (cl.telefone != null && !cl.telefone.isEmpty()) {
            acoes.addView(chip("WhatsApp", false, v -> abrirWhatsApp(cl.telefone)));
        }
        if (cl.email != null && !cl.email.isEmpty()) {
            acoes.addView(chip("E-mail", false, v -> abrirEmail(cl.email)));
        }
        if (db.abertoCliente(cl.id) > 0) {
            acoes.addView(chip("Dar baixa no aberto", false, v ->
                    confirmarBaixa("Dar baixa de " + cl.nome + "?",
                            brl(db.abertoCliente(cl.id)) + " em aberto.\n\n"
                                    + "Confirme só se esse dinheiro já caiu na sua conta.",
                            () -> {
                                db.darBaixaCliente(cl.id);
                                aviso("Recebido de " + cl.nome + "! ✓");
                                mostrar("cliente_ficha");
                            })));
        }
        acoes.addView(chip("Excluir cadastro", false, v -> confirmarExcluirCliente(cl)));
        content.addView(rolavel(acoes));

        // contratos recorrentes deste cliente (v0.10)
        content.addView(espaco(8));
        content.addView(texto("Contratos", 17, true, ON_SURFACE));
        List<Db.Contrato> contratosCliente = db.contratosDoCliente(cl.id);
        if (contratosCliente.isEmpty())
            content.addView(texto("Nenhum contrato recorrente com "
                    + cl.nome + " ainda.", 14, false, ON_SURFACE_VARIANT));
        for (Db.Contrato ct : contratosCliente) content.addView(cardContrato(ct));
        LinearLayout lbNovoContrato = linha();
        lbNovoContrato.addView(pill("+ Novo contrato com " + cl.nome, SURFACE, PRIMARY,
                v -> dialogoContrato(null, cl.id)));
        content.addView(lbNovoContrato);

        content.addView(espaco(8));
        content.addView(texto("Histórico", 17, true, ON_SURFACE));
        int mostrados = 0;
        for (Db.Lancamento l : db.lancamentos()) {
            if (l.clienteId != cl.id) continue;
            mostrados++;
            LinearLayout c = card(l.pago ? SURFACE : SECONDARY_CONTAINER, 16);
            LinearLayout lt = linha();
            lt.addView(texto(l.descricao, 14, true, ON_SURFACE),
                    new LinearLayout.LayoutParams(0, -2, 1));
            lt.addView(texto(brl(l.valor), 15, true, PRIMARY));
            c.addView(lt);
            c.addView(texto(formatarData(l.data) + (l.pago ? " • pago" : " • em aberto"),
                    12, false, ON_SURFACE_VARIANT));
            content.addView(c);
        }
        for (Db.Resgate r : db.resgates()) {
            if (r.clienteId != cl.id) continue;
            mostrados++;
            LinearLayout c = cardGentil();
            c.addView(texto("🎁 " + r.descricao, 14, true, ON_SECONDARY_CONTAINER));
            c.addView(texto("Resgatado em " + formatarData(r.data), 12, false, ON_SECONDARY_CONTAINER));
            content.addView(c);
        }
        if (mostrados == 0)
            content.addView(texto("Nenhuma compra registrada ainda para este cliente.",
                    14, false, ON_SURFACE_VARIANT));
    }
    private void confirmarExcluirCliente(Db.Cliente cl) {
        if (barrarSomenteLeitura()) return;
        boolean temHistorico = db.comprasCliente(cl.id) > 0 || db.abertoCliente(cl.id) > 0;
        new AlertDialog.Builder(this)
                .setTitle("Excluir " + cl.nome + "?")
                .setMessage(temHistorico
                        ? "O cadastro sai, mas o histórico de vendas e valores fica guardado "
                          + "(sem o nome do cliente). Isso não tem desfazer."
                        : "O cadastro será apagado. Isso não tem desfazer.")
                .setPositiveButton("Excluir", (d, w) -> {
                    db.excluirCliente(cl.id);
                    aviso("Cadastro excluído.");
                    pilha.remove("cliente_ficha");
                    mostrar(clienteFichaOrigem);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void telaPromocoes() {
        content.addView(cabecalhoFluxo("Promoção de fidelidade",
                "Cliente que volta, ganha prêmio", "config", null));
        content.addView(texto("Exemplo: a cada 10 compras, o cliente ganha 10% de desconto "
                + "na próxima — ou um brinde que você define. O app conta as compras "
                + "sozinho e avisa na hora da venda.", 14, false, ON_SURFACE_VARIANT));
        content.addView(espaco(6));

        LinearLayout form = card(SURFACE, 18);
        CheckBox ativa = new CheckBox(this);
        ativa.setMinimumHeight(dp(48));
        ativa.setText("Promoção ligada");
        ativa.setTextSize(16);
        ativa.setChecked(prefs().getBoolean("promo_ativa", false));
        form.addView(ativa);
        form.addView(texto("A cada quantas compras?", 14, true, ON_SURFACE));
        EditText campoN = campo("Ex.: 10", true);
        campoN.setText(String.valueOf(promoN()));
        form.addView(campoN);
        form.addView(texto("O prêmio é…", 14, true, ON_SURFACE));
        Spinner spTipo = new Spinner(this);
        spTipo.setMinimumHeight(dp(48));
        spTipo.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Desconto na próxima compra", "Brinde"}));
        spTipo.setSelection(promoEhBrinde() ? 1 : 0);
        form.addView(spTipo);
        form.addView(texto("Desconto (%)", 14, true, ON_SURFACE));
        EditText campoValor = campo("Ex.: 10", true);
        campoValor.setText(String.format(Locale.US, "%.0f", prefs().getFloat("promo_valor", 10f)));
        form.addView(campoValor);
        form.addView(texto("Brinde (se for brinde)", 14, true, ON_SURFACE));
        EditText campoBrinde = campo("Ex.: uma caneca, frete grátis…", false);
        campoBrinde.setText(prefs().getString("promo_brinde", ""));
        form.addView(campoBrinde);
        form.addView(texto("Vale até (opcional, dd/mm/aaaa)", 14, true, ON_SURFACE));
        EditText campoValidade = campo("Sem prazo", false);
        String validade = prefs().getString("promo_validade", "");
        if (!validade.isEmpty()) campoValidade.setText(formatarData(validade));
        form.addView(campoValidade);
        content.addView(form);

        content.addView(cta("Salvar promoção", v -> {
            if (barrarSomenteLeitura()) return;
            int n = (int) lerNumero(campoN);
            if (ativa.isChecked() && n < 1) { aviso("Informe a cada quantas compras"); return; }
            boolean brinde = spTipo.getSelectedItemPosition() == 1;
            if (ativa.isChecked() && brinde && campoBrinde.getText().toString().trim().isEmpty()) {
                aviso("Descreva o brinde"); return;
            }
            if (ativa.isChecked() && !brinde) {
                double desconto = lerNumero(campoValor);
                if (desconto <= 0 || desconto > 90) {
                    aviso("Desconto entre 1% e 90%");
                    return;
                }
            }
            String valIso = "";
            String valTxt = campoValidade.getText().toString().trim();
            if (!valTxt.isEmpty()) {
                valIso = parseDataBr(valTxt);
                if (valIso == null) { aviso("Data no formato dd/mm/aaaa"); return; }
            }
            prefs().edit()
                    .putBoolean("promo_ativa", ativa.isChecked())
                    .putInt("promo_n", Math.max(1, n))
                    .putString("promo_tipo", brinde ? "brinde" : "desconto")
                    .putFloat("promo_valor", (float) lerNumero(campoValor))
                    .putString("promo_brinde", campoBrinde.getText().toString().trim())
                    .putString("promo_validade", valIso)
                    .apply();
            aviso(ativa.isChecked() ? "Promoção ligada! 🎁" : "Promoção desligada.");
            mostrar("promocoes");
        }));

        if (promoAtiva()) {
            content.addView(espaco(6));
            LinearLayout resumo = cardGentil();
            resumo.addView(texto("✦  Como está valendo", 15, true, ON_SECONDARY_CONTAINER));
            resumo.addView(texto("A cada " + promoN() + " compras, o cliente ganha "
                    + promoDescricao() + " na próxima venda."
                    + (validade.isEmpty() ? "" : " Vale até " + formatarData(validade) + "."),
                    14, false, ON_SECONDARY_CONTAINER));
            content.addView(resumo);
        }
    }
    private String parseDataBr(String s) {
        try {
            String[] p = s.split("/");
            if (p.length != 3) return null;
            int d = Integer.parseInt(p[0]), m = Integer.parseInt(p[1]), a = Integer.parseInt(p[2]);
            if (d < 1 || d > 31 || m < 1 || m > 12 || a < 2000 || a > 2100) return null;
            Calendar cal = Calendar.getInstance();
            cal.setLenient(false);
            cal.set(a, m - 1, d);
            cal.getTime(); // 31/02 e afins estouram aqui
            return String.format(Locale.US, "%04d-%02d-%02d", a, m, d);
        } catch (Exception e) { return null; }
    }

    // ---------- 4. Catálogo (Itens / Clientes) ----------
    private void telaCatalogo() {
        content.addView(topoPrincipal());
        content.addView(texto("Catálogo", 22, true, ON_SURFACE));
        // abas dentro do Catálogo: Clientes (v0.6) e Contratos (v0.10) —
        // contrato recorrente mora junto do que se vende e de quem compra,
        // sem nova aba na navegação de baixo (operação continua limpa)
        content.addView(segmented(new String[]{"Itens", "Clientes", "Contratos"},
                "clientes".equals(abaCatalogo) ? 1
                        : "contratos".equals(abaCatalogo) ? 2 : 0, i -> {
                    abaCatalogo = i == 1 ? "clientes" : i == 2 ? "contratos" : "itens";
                    mostrar("catalogo");
                }));
        if ("clientes".equals(abaCatalogo)) {
            telaCatalogoClientes();
            return;
        }
        if ("contratos".equals(abaCatalogo)) {
            preencherContratos();
            return;
        }
        List<Db.Produto> todos = db.produtosAtivos();
        content.addView(texto(todos.size() + (todos.size() == 1 ? " item ativo" : " itens ativos")
                + " • Margem média " + pct(margemMedia()), 13, false, ON_SURFACE_VARIANT));

        EditText busca = campo("Buscar no catálogo…", false);
        busca.setText(buscaCatalogo);
        busca.setSelection(buscaCatalogo.length());
        content.addView(busca);

        String[] filtros = {"todos", "produto", "servico"};
        int sel = filtroCatalogo.equals("produto") ? 1 : filtroCatalogo.equals("servico") ? 2 : 0;
        content.addView(segmented(new String[]{"Todos", "Produtos", "Serviços"}, sel,
                i -> { filtroCatalogo = filtros[i]; mostrar("catalogo"); }));

        // alerta gentil de estoque baixo (estoque mínimo de cada item)
        List<Db.Produto> baixos = new ArrayList<>();
        for (Db.Produto p : todos) if (!p.servico() && p.estoque <= p.estoqueMinimo) baixos.add(p);
        if (!baixos.isEmpty()) {
            LinearLayout alerta = cardGentil();
            alerta.addView(texto("✦  Estoque baixo em " + baixos.size()
                    + (baixos.size() == 1 ? " produto" : " produtos"), 15, true, ON_SECONDARY_CONTAINER));
            StringBuilder detalhe = new StringBuilder();
            for (Db.Produto p : baixos) {
                if (detalhe.length() > 0) detalhe.append(" • ");
                detalhe.append(p.nome).append(": ").append(p.estoque).append(" un.");
            }
            alerta.addView(texto(detalhe + ". Vale repor antes de faltar.", 13, false, ON_SECONDARY_CONTAINER));
            content.addView(alerta);
        }

        LinearLayout lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        content.addView(lista);
        Runnable preencher = () -> preencherCatalogo(lista, todos);
        busca.addTextChangedListener(simples(s -> { buscaCatalogo = s; preencher.run(); }));
        preencher.run();

        content.addView(espaco(8));
        content.addView(botaoLargo("+ Novo item", PRIMARY, Color.WHITE,
                v -> dialogoProduto()));

        // arquivados: fora do catálogo, histórico preservado
        List<Db.Produto> arquivados = new ArrayList<>();
        for (Db.Produto prod : db.produtos()) if (prod.arquivado) arquivados.add(prod);
        if (!arquivados.isEmpty()) {
            content.addView(espaco(10));
            content.addView(texto("Arquivados (" + arquivados.size() + ")", 17, true, ON_SURFACE));
            content.addView(texto("Fora do catálogo e das vendas. O histórico continua guardado.",
                    13, false, ON_SURFACE_VARIANT));
            for (Db.Produto prod : arquivados) {
                LinearLayout c = card(SURFACE_VARIANT, 16);
                LinearLayout lt = linha();
                lt.addView(textoUmaLinha(prod.nome, 15, true, ON_SURFACE_VARIANT),
                        new LinearLayout.LayoutParams(0, -2, 1));
                lt.addView(texto(brl(prod.preco), 15, true, ON_SURFACE_VARIANT));
                c.addView(lt);
                c.addView(espaco(6));
                LinearLayout acoes = linha();
                acoes.addView(pill("Reativar", SURFACE, PRIMARY, v -> {
                    if (barrarSomenteLeitura()) return; 
                    db.arquivarProduto(prod.id, false);
                    aviso(prod.nome + " voltou pro catálogo ✓");
                    mostrar("catalogo");
                }));
                View esp = espaco(0);
                esp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
                acoes.addView(esp);
                acoes.addView(pill("Excluir", SURFACE, ERROR,
                        v -> confirmarExcluirProduto(prod)));
                c.addView(acoes);
                content.addView(c);
            }
        }
    }
    /** Aba Clientes do Catálogo: lista com busca, cadastrar e editar. */
    private void telaCatalogoClientes() {
        List<ContaCliente> contas = contasClientes();
        content.addView(texto(contas.size()
                + (contas.size() == 1 ? " cliente cadastrado" : " clientes cadastrados"),
                13, false, ON_SURFACE_VARIANT));
        EditText busca = campo("Buscar por nome, CPF, número ou e-mail…", false);
        busca.setText(buscaClientesCatalogo);
        busca.setSelection(buscaClientesCatalogo.length());
        content.addView(busca);
        content.addView(botaoLargo("+ Cadastrar cliente", PRIMARY, Color.WHITE,
                v -> dialogoCliente(null, null)));
        LinearLayout lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        content.addView(lista);
        Runnable preencher = () -> {
            lista.removeAllViews();
            String termo = buscaClientesCatalogo.trim();
            int mostrados = 0;
            for (ContaCliente cc : contas) {
                if (!clienteCombinaBusca(cc.cliente, termo)) continue;
                mostrados++;
                lista.addView(cardCliente(cc));
            }
            if (mostrados == 0)
                lista.addView(texto(contas.isEmpty()
                        ? "Nenhum cliente ainda. Toque em + Cadastrar cliente "
                                + "e preencha nome, CPF, número e e-mail."
                        : "Nenhum cliente encontrado com essa busca.",
                        14, false, ON_SURFACE_VARIANT));
        };
        busca.addTextChangedListener(simples(t -> {
            buscaClientesCatalogo = t;
            preencher.run();
        }));
        preencher.run();
    }
    private void preencherCatalogo(LinearLayout lista, List<Db.Produto> todos) {
        lista.removeAllViews();
        String termo = buscaCatalogo.trim().toLowerCase(Locale.ROOT);
        int mostrados = 0;
        for (Db.Produto p : todos) {
            if (!filtroCatalogo.equals("todos") && !filtroCatalogo.equals(p.tipo)) continue;
            if (!termo.isEmpty() && !p.nome.toLowerCase(Locale.ROOT).contains(termo)) continue;
            mostrados++;
            lista.addView(cardCatalogo(p));
        }
        if (mostrados == 0)
            lista.addView(texto("Nada encontrado. Cadastre pelo + Novo item ou pelo Lançar.",
                    14, false, ON_SURFACE_VARIANT));
    }
    private View cardCatalogo(Db.Produto p) {
        LinearLayout c = card(SURFACE, 18);
        LinearLayout l = linha();
        TextView icone = texto(p.servico() ? "✦" : "▦", 18, true, p.servico() ? SECONDARY : PRIMARY);
        icone.setGravity(Gravity.CENTER);
        icone.setBackground(rounded(p.servico() ? TERTIARY_CONTAINER : MENTA_CLARA, 12, 0, 0));
        icone.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        l.addView(icone);
        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        textos.setPadding(dp(12), 0, 0, 0);
        textos.addView(textoUmaLinha(p.nome, 16, true, ON_SURFACE));
        textos.addView(texto("Custo " + brl(p.custo) + " • " + (p.servico() ? "Serviço" : "Produto")
                + (p.servico() ? "" : " • Estoque " + p.estoque), 12, false, ON_SURFACE_VARIANT));
        l.addView(textos, new LinearLayout.LayoutParams(0, -2, 1));
        TextView preco = texto(brl(p.preco), 17, true, PRIMARY);
        preco.setGravity(Gravity.END);
        l.addView(preco);
        c.addView(l);
        c.addView(espaco(8));
        LinearLayout rodape = linha();
        TextView margem = texto(pct(p.margem()) + " margem", 12, true, PRIMARY);
        margem.setBackground(rounded(MENTA_CLARA, 999, 0, 0));
        margem.setPadding(dp(10), dp(5), dp(10), dp(5));
        rodape.addView(margem);
        TextView lucro = texto("  Lucro unitário: " + brl(p.preco - p.custo), 13, false, ON_SURFACE_VARIANT);
        rodape.addView(lucro, new LinearLayout.LayoutParams(0, -2, 1));
        rodape.addView(pill("Editar", SURFACE, PRIMARY, v -> dialogoEditarProduto(p)));
        View esp = espaco(0);
        esp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        rodape.addView(esp);
        rodape.addView(pill("Vender", PRIMARY, Color.WHITE, v -> dialogoVender(p)));
        c.addView(rodape);
        c.setForeground(ripple(18));
        c.setOnClickListener(v -> dialogoEditarProduto(p));
        return c;
    }
    private void dialogoVender(Db.Produto p) {
        dialogoVender(p, 0);
    }
    private void dialogoVender(Db.Produto p, long clientePreSel) {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        form.addView(texto(p.nome + " — " + brl(p.preco)
                + (p.servico() ? "" : " (estoque " + p.estoque + ")"), 15, true, ON_SURFACE));
        form.addView(texto("Quantidade", 13, true, ON_SURFACE_VARIANT));
        EditText qtd = campo("1", true);
        qtd.setText("1");
        form.addView(qtd);
        form.addView(texto("Cliente (opcional)", 13, true, ON_SURFACE_VARIANT));
        TextView avisoFid = texto("", 13, true, SECONDARY);
        CheckBox aplicarPremio = new CheckBox(this);
        aplicarPremio.setMinimumHeight(dp(48));
        aplicarPremio.setText("Aplicar prêmio de fidelidade");
        aplicarPremio.setChecked(true);
        aplicarPremio.setVisibility(View.GONE);
        final long[] clienteVenda = {0};
        Runnable atualizarFid = () -> {
            String prog = clienteVenda[0] > 0
                    ? textoProgressoFidelidade(clienteVenda[0]) : null;
            avisoFid.setText(prog == null ? "" : "✦ " + prog);
            boolean premio = clienteVenda[0] > 0 && premioDisponivel(clienteVenda[0]);
            aplicarPremio.setVisibility(premio ? View.VISIBLE : View.GONE);
            if (premio) aplicarPremio.setText("Aplicar prêmio: " + promoDescricao());
        };
        SeletorCliente selVenda = montarSeletorCliente(clientePreSel, id -> {
            clienteVenda[0] = id;
            atualizarFid.run();
        });
        clienteVenda[0] = selVenda.selecionado;
        form.addView(selVenda.view);
        form.addView(avisoFid);
        form.addView(aplicarPremio);
        atualizarFid.run();
        form.addView(texto("Pagamento", 13, true, ON_SURFACE_VARIANT));
        Spinner spForma = new Spinner(this);
        spForma.setMinimumHeight(dp(48));
        String[] formas = {"Pix (já recebi)", "Pix — gerar cobrança",
                "Cartão débito (maquininha)", "Cartão crédito à vista (maquininha)",
                "Cartão crédito parcelado (maquininha)", "Dinheiro",
                "Fiado (receber depois)"};
        spForma.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, formas));
        form.addView(spForma);
        form.addView(texto("Parcelas (só no crédito parcelado)", 13, true,
                ON_SURFACE_VARIANT));
        EditText parcelas = campo("Ex.: 3", true);
        parcelas.setText("3");
        form.addView(parcelas);
        Maquininha.Config cfgVenda = configMaquininha();
        form.addView(texto("Maquininha: débito " + pctTxt(cfgVenda.taxaDebito)
                + " em " + cfgVenda.prazoDebito + "d • crédito "
                + pctTxt(cfgVenda.taxaCredito) + " em " + cfgVenda.prazoCredito
                + "d. O líquido vira conta a receber e dá baixa sozinho "
                + "na data prevista. Taxas em Configurações → Maquininha.",
                12, false, ON_SURFACE_VARIANT));
        TextView erroVenda = erroForm();
        form.addView(erroVenda);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        final boolean[] confirmouEstoque = {false};
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Vender")
                .setView(rolagem)
                .setPositiveButton("Confirmar venda", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    int q = (int) lerNumero(qtd);
                    if (q < 1) {
                        mostrarErro(erroVenda, "Informe a quantidade (pelo menos 1).");
                        qtd.requestFocus();
                        return;
                    }
                    if (!p.servico() && q > p.estoque && !confirmouEstoque[0]) {
                        confirmouEstoque[0] = true;
                        mostrarErro(erroVenda, "Só há " + p.estoque + " em estoque. "
                                + "Se vendeu assim mesmo (encomenda), toque em Confirmar de novo.");
                        return;
                    }
                    Db.Cliente cliente = clienteVenda[0] > 0
                            ? db.clientePorId(clienteVenda[0]) : null;
                    int fi = spForma.getSelectedItemPosition();
                    boolean cobrancaPix = fi == 1;
                    boolean cartao = fi >= 2 && fi <= 4;
                    boolean pago = fi != 6 && !cobrancaPix;
                    String forma = fi == 0 || cobrancaPix ? "Pix" : formas[fi];
                    boolean usaPremio = cliente != null && premioDisponivel(cliente.id)
                            && aplicarPremio.isChecked();
                    double desconto = usaPremio && !promoEhBrinde()
                            ? prefs().getFloat("promo_valor", 10f) : 0;
                    String brinde = usaPremio && promoEhBrinde()
                            ? prefs().getString("promo_brinde", "brinde") : null;
                    int nParcelas = fi == 4
                            ? Math.max(2, Math.min(12, (int) lerNumero(parcelas))) : 1;
                    double valor = cartao
                            ? db.venderCartao(p, q, cliente, configMaquininha(),
                                    fi == 2 ? "debito" : "credito", nParcelas,
                                    desconto, brinde)
                            : db.vender(p, q, cliente, pago, forma, 0, desconto, brinde);
                    long lancVenda = db.ultimoLancamentoId;
                    dlg.dismiss();
                    if (cobrancaPix) {
                        // cobrança imediata: vence hoje, entra no caixa ao confirmar
                        db.definirVencimento(lancVenda, Db.hoje());
                        mostrar(telaAtual);
                        cobrarComPix(lancVenda, 0, cliente == null ? 0 : cliente.id,
                                valor, "Cobrança Pix",
                                q + "x " + p.nome + (cliente == null ? ""
                                        : " (" + cliente.nome + ")"));
                    } else {
                        aviso(cartao ? "Venda no cartão: " + brl(valor)
                                        + " líquidos a receber da maquininha. ✓"
                                : pago ? "Venda de " + brl(valor) + " registrada! 🎉"
                                : "Fiado de " + brl(valor) + " anotado. Vence em 7 dias.");
                        mostrar(telaAtual);
                    }
                }));
        dlg.show();
    }
    private void dialogoProduto() { dialogoItem(null); }
    private void dialogoEditarProduto(Db.Produto existente) { dialogoItem(existente); }

    /** Novo item ou edição: nome, tipo, custo, preço e estoque ajustável. */
    private void dialogoItem(Db.Produto existente) {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto("Tipo", 13, true, ON_SURFACE_VARIANT));
        Spinner spTipo = new Spinner(this);
        spTipo.setMinimumHeight(dp(48));
        spTipo.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Produto", "Serviço"}));
        if (existente != null && existente.servico()) spTipo.setSelection(1);
        form.addView(spTipo);
        EditText nome = campo("Nome do item *", false);
        nome.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText custo = campo("Quanto custou pra você (R$)", true);
        mascaraMoeda(custo);
        EditText preco = campo("Preço de venda (R$)", true);
        mascaraMoeda(preco);
        EditText estoque = campo("Quantidade em estoque", true);
        estoque.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText estoqueMin = campo("Avisar quando chegar em… (estoque mínimo)", true);
        estoqueMin.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (existente != null) {
            nome.setText(existente.nome);
            custo.setText(moedaCampo(existente.custo));
            preco.setText(moedaCampo(existente.preco));
            estoque.setText(String.valueOf(existente.estoque));
            estoqueMin.setText(String.valueOf(existente.estoqueMinimo));
        } else {
            estoqueMin.setText("5");
        }
        form.addView(nome); form.addView(custo); form.addView(preco);
        LinearLayout blocoEstoque = new LinearLayout(this);
        blocoEstoque.setOrientation(LinearLayout.VERTICAL);
        blocoEstoque.addView(texto("Estoque atual (ajuste quando quiser)", 13, true,
                ON_SURFACE_VARIANT));
        blocoEstoque.addView(estoque);
        blocoEstoque.addView(texto("Estoque mínimo (aviso de reposição)",
                13, true, ON_SURFACE_VARIANT));
        blocoEstoque.addView(estoqueMin);
        form.addView(blocoEstoque);
        Runnable ajustarTipo = () -> blocoEstoque.setVisibility(
                spTipo.getSelectedItemPosition() == 1 ? View.GONE : View.VISIBLE);
        spTipo.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> pai, View v, int pos, long id) {
                ajustarTipo.run();
            }
            public void onNothingSelected(android.widget.AdapterView<?> pai) { }
        });
        ajustarTipo.run();
        TextView erro = erroForm();
        form.addView(erro);
        if (existente != null) {
            int historico = db.historicoProduto(existente.id);
            form.addView(texto(historico > 0
                    ? "Este item já tem " + historico + " venda(s) no histórico."
                    : "Este item ainda não foi vendido.", 13, false, ON_SURFACE_VARIANT));
        }
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(existente == null ? "Novo item" : "Editar item")
                .setView(rolagem)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null);
        if (existente != null)
            builder.setNeutralButton(existente.arquivado ? "Reativar" : "Arquivar", null);
        AlertDialog dlg = builder.create();
        dlg.setOnShowListener(d -> {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String n = nome.getText().toString().trim();
                if (n.isEmpty()) {
                    mostrarErro(erro, "Falta o nome do item.");
                    nome.requestFocus();
                    return;
                }
                if (lerNumero(preco) <= 0) {
                    mostrarErro(erro, "Informe o preço de venda do item.");
                    preco.requestFocus();
                    return;
                }
                boolean servico = spTipo.getSelectedItemPosition() == 1;
                int est = servico ? 0 : Math.max(0, (int) lerNumero(estoque));
                int estMin = Math.max(0, (int) lerNumero(estoqueMin));
                try {
                    if (existente == null) {
                        long id = db.addProduto(n, lerNumero(custo), lerNumero(preco), est,
                                servico ? "servico" : "produto");
                        if (id <= 0) throw new IllegalStateException("insert");
                        db.definirEstoqueMinimo(id, estMin);
                        aviso("Item " + n + " salvo! ✓");
                    } else {
                        db.atualizarProdutoCompleto(existente.id, n, lerNumero(custo),
                                lerNumero(preco), est, servico ? "servico" : "produto",
                                estMin);
                        aviso("Item atualizado! ✓");
                    }
                    dlg.dismiss();
                    mostrar("catalogo");
                } catch (Exception e) {
                    mostrarErro(erro, "Não consegui salvar agora. Tente de novo.");
                }
            });
            if (existente != null) {
                dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                    db.arquivarProduto(existente.id, !existente.arquivado);
                    aviso(existente.arquivado
                            ? existente.nome + " voltou pro catálogo ✓"
                            : existente.nome + " arquivado. Histórico guardado.");
                    dlg.dismiss();
                    mostrar("catalogo");
                });
            }
        });
        dlg.show();
        if (existente != null) {
            // excluir fica dentro da edição, em vermelho, sem poluir o card
            LinearLayout lbExcluir = linha();
            lbExcluir.setPadding(0, dp(10), 0, 0);
            lbExcluir.addView(pill("🗑 Excluir item", SURFACE, ERROR, v -> {
                dlg.dismiss();
                confirmarExcluirProduto(existente);
            }));
            form.addView(lbExcluir);
        }
    }

    /** Excluir item: com histórico, arquivar é o caminho recomendado. */
    private void confirmarExcluirProduto(Db.Produto p) {
        if (barrarSomenteLeitura()) return;
        int historico = db.historicoProduto(p.id);
        if (historico > 0 && !p.arquivado) {
            new AlertDialog.Builder(this)
                    .setTitle("Excluir \"" + p.nome + "\"?")
                    .setMessage("Este item já foi vendido " + historico + " vez(es).\n\n"
                            + "• Arquivar (recomendado): some do catálogo e das vendas, "
                            + "e o histórico fica guardado. Dá pra reativar depois.\n"
                            + "• Excluir mesmo assim: o item some de vez; os lançamentos "
                            + "de dinheiro continuam, mas sem o vínculo com o item.")
                    .setPositiveButton("Arquivar", (d, w) -> {
                        db.arquivarProduto(p.id, true);
                        aviso(p.nome + " arquivado. Histórico guardado.");
                        mostrar("catalogo");
                    })
                    .setNeutralButton("Excluir mesmo assim", (d, w) -> excluirProdutoDeVez(p))
                    .setNegativeButton("Cancelar", null)
                    .show();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("Excluir \"" + p.nome + "\"?")
                    .setMessage(historico > 0
                            ? "O item some de vez. Os lançamentos de dinheiro continuam, "
                              + "mas sem o vínculo com o item. Isso não tem desfazer."
                            : "O item será apagado do catálogo. Isso não tem desfazer.")
                    .setPositiveButton("Excluir", (d, w) -> excluirProdutoDeVez(p))
                    .setNegativeButton("Cancelar", null)
                    .show();
        }
    }
    private void excluirProdutoDeVez(Db.Produto p) {
        db.excluirProduto(p.id);
        aviso(p.nome + " excluído.");
        mostrar("catalogo");
    }

    // ---------- Meu dinheiro (lançamentos) ----------
    private void telaDinheiro() {
        content.addView(cabecalhoFluxo("Meu dinheiro", "Entradas, saídas e pendências", "relatorios", null));
        LinearLayout card = card(MENTA_CLARA, 18);
        card.addView(texto("Este mês: entrou " + brl(db.receitasMes()) + ", saiu " + brl(db.despesasMes()),
                15, false, ON_PRIMARY_CONTAINER));
        card.addView(texto("Sobrou pra mim: " + brl(db.receitasMes() - db.despesasMes()),
                22, true, PRIMARY));
        card.addView(texto("A receber " + brl(db.aReceber()) + "  •  A pagar " + brl(db.aPagar()),
                13, false, ON_PRIMARY_CONTAINER));
        content.addView(card);

        LinearLayout atalhos = linha();
        atalhos.addView(chip("A pagar / receber", false, v -> mostrar("contas")));
        atalhos.addView(chip("Lançar gasto", false, v -> dialogoGasto()));
        atalhos.addView(chip("Quanto cobrar?", false, v -> { precificarCusto = 0; mostrar("precificar"); }));
        if (mostrarRadarMei())
            atalhos.addView(chip("Radar MEI", false, v -> mostrar("mei")));
        content.addView(rolavel(atalhos));
        double taxasMes = db.taxasMarketplacePeriodo(
                Db.mesAtual() + "-01", Db.hoje());
        if (taxasMes > 0)
            content.addView(texto("Taxas de marketplace este mês: "
                    + brl(taxasMes) + " (já descontadas das vendas).",
                    12, false, ON_SURFACE_VARIANT));
        content.addView(espaco(8));
        content.addView(texto("Lançamentos recentes (toque para editar)",
                17, true, ON_SURFACE));

        List<Db.Lancamento> lista = db.lancamentos();
        if (lista.isEmpty()) content.addView(texto("Nada lançado ainda.", 15, false, ON_SURFACE_VARIANT));
        int mostradosDinheiro = 0;
        for (Db.Lancamento l : lista) {
            if (mostradosDinheiro++ >= 50) break;
            boolean receita = "receita".equals(l.tipo);
            LinearLayout c = card(l.pago ? SURFACE : SECONDARY_CONTAINER, 16);
            LinearLayout linhaTopo = linha();
            linhaTopo.addView(texto(l.descricao, 15, true, ON_SURFACE),
                    new LinearLayout.LayoutParams(0, -2, 1));
            linhaTopo.addView(texto((receita ? "+ " : "− ") + brl(l.valor), 16, true,
                    receita ? PRIMARY : SECONDARY));
            c.addView(linhaTopo);
            String dataCaixa = l.pago && l.dataBaixa != null
                    && !l.dataBaixa.isEmpty() && !l.dataBaixa.equals(l.data)
                    ? " • " + (receita ? "recebido" : "pago") + " em "
                            + formatarData(l.dataBaixa)
                    : "";
            c.addView(texto(l.categoria + " • " + formatarData(l.data) + dataCaixa
                    + (l.pago ? "" : " • " + nomeEtapa(l.etapa, receita)),
                    12, false, ON_SURFACE_VARIANT));
            c.setForeground(ripple(16));
            c.setOnClickListener(v -> dialogoEditarLancamento(l));
            if (!l.pago) {
                c.addView(espaco(6));
                LinearLayout lb = linha();
                lb.addView(pill(receita ? "Já recebi ✓" : "Já paguei ✓", SURFACE, PRIMARY, v ->
                        confirmarBaixa(receita ? "Marcar como recebido?" : "Marcar como pago?",
                                l.descricao + " • " + brl(l.valor) + "\n\n"
                                        + "Confirme só se o dinheiro já "
                                        + (receita ? "caiu na sua conta." : "saiu da sua conta."),
                                () -> {
                                    db.marcarPago(l.id);
                                    aviso("Marcado!");
                                    mostrar("dinheiro");
                                })));
                c.addView(lb);
            }
            content.addView(c);
        }
        if (lista.size() > 50)
            content.addView(texto("Mostrando os 50 lançamentos mais recentes de "
                    + lista.size() + ". O histórico completo vai no backup.",
                    12, false, ON_SURFACE_VARIANT));
    }
    private String formatarData(String iso) {
        if (iso == null || iso.length() < 10) return "";
        return iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4);
    }
    private void dialogoGasto() {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText desc = campo("Com o que você gastou?", false);
        EditText valor = campo("Valor (R$)", true);
        Spinner spCat = new Spinner(this);
        spCat.setMinimumHeight(dp(48));
        String[] cats = {"Fornecedor", "Transporte", "Aluguel", "Internet/telefone", "Impostos/DAS", "Marketing", "Outro"};
        spCat.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, cats));
        CheckBox pago = new CheckBox(this);
        pago.setMinimumHeight(dp(48));
        pago.setText("Já paguei");
        pago.setChecked(true);
        form.addView(desc); form.addView(valor); form.addView(spCat); form.addView(pago);
        TextView erroGasto = erroForm();
        form.addView(erroGasto);
        AlertDialog dlgGasto = new AlertDialog.Builder(this)
                .setTitle("Lançar gasto")
                .setView(form)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlgGasto.setOnShowListener(d -> dlgGasto.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    double valorGasto = lerNumero(valor);
                    if (valorGasto <= 0) {
                        mostrarErro(erroGasto, "Informe o valor do gasto.");
                        valor.requestFocus();
                        return;
                    }
                    String dsc = desc.getText().toString().trim();
                    db.addLanc("despesa", cats[spCat.getSelectedItemPosition()],
                            dsc.isEmpty() ? "Gasto" : dsc, valorGasto, pago.isChecked());
                    aviso("Gasto lançado!");
                    dlgGasto.dismiss();
                    mostrar("dinheiro");
                }));
        dlgGasto.show();
    }

    // ---------- Quanto cobrar? ----------
    private void telaPrecificar() {
        content.addView(cabecalhoFluxo("Quanto cobrar?", "Preço certo, sem achismo", "relatorios", null));
        content.addView(texto("Informe o custo e quanto você quer lucrar. A gente calcula o preço já descontando a taxa do cartão ou do marketplace.",
                14, false, ON_SURFACE_VARIANT));
        content.addView(espaco(6));
        content.addView(texto("Custo do produto (R$)", 14, true, ON_SURFACE));
        EditText custo = campo("Ex.: 20,00", true);
        if (precificarCusto > 0)
            custo.setText(String.format(new Locale("pt", "BR"), "%.2f", precificarCusto));
        content.addView(custo);
        content.addView(texto("Taxa do cartão/marketplace (%)", 14, true, ON_SURFACE));
        EditText taxa = campo("Ex.: 14 (Mercado Livre) ou 5 (cartão)", true);
        content.addView(taxa);
        content.addView(texto("Lucro que você quer (%)", 14, true, ON_SURFACE));
        EditText margem = campo("Ex.: 45", true);
        if (precificarCusto > 0) margem.setText("45");
        content.addView(margem);

        LinearLayout resultadoCard = cardGentil();
        TextView resultado = texto("Preencha e toque em calcular — a sugestão aparece aqui.",
                15, false, ON_SECONDARY_CONTAINER);
        resultadoCard.addView(texto("✦  Sugestão", 15, true, ON_SECONDARY_CONTAINER));
        resultadoCard.addView(resultado);
        content.addView(cta("Calcular preço", v -> {
            double c = lerNumero(custo), t = lerNumero(taxa) / 100.0, m = lerNumero(margem) / 100.0;
            if (c <= 0) { aviso("Informe o custo"); return; }
            if (t < 0 || m < 0) {
                resultado.setText("Taxa e lucro não podem ser negativos.");
                return;
            }
            if (t + m >= 1) {
                resultado.setText("Taxa + lucro passaram de 100%. Diminua um dos dois.");
                return;
            }
            double preco = c / (1 - t - m);
            resultado.setText("Preço sugerido: " + brl(preco)
                    + "\nVocê lucra " + brl(preco * m) + " em cada venda."
                    + "\n(A taxa fica com " + brl(preco * t) + " e o custo é " + brl(c) + ".)");
        }));
        content.addView(resultadoCard);
    }

    // ---------- Radar MEI ----------
    /** Card contextual gentil em Relatórios, conforme o perfil. Um só. */
    private void adicionarCardPerfil() {
        if (porteNegocio().isEmpty()) {
            LinearLayout c = cardGentil();
            c.addView(texto("✦  Como é o seu negócio?", 15, true,
                    ON_SECONDARY_CONTAINER));
            c.addView(texto("Conte se você é autônomo, MEI, ME… e o que vende. "
                    + "O Erpocket destaca o que importa pra você (contratos, "
                    + "pedidos, limite do MEI) e esconde o resto. Nada trava.",
                    14, false, ON_SECONDARY_CONTAINER));
            c.addView(espaco(8));
            LinearLayout lb = linha();
            lb.addView(pill("Configurar meu perfil", SECONDARY, Color.WHITE,
                    v -> dialogoTipoNegocio()));
            c.addView(lb);
            content.addView(c);
            return;
        }
        if (ehMei() && limiteMei() > 0
                && db.faturamentoAno() / limiteMei() >= 0.7) {
            LinearLayout c = cardGentil();
            c.addView(texto("✦  Radar MEI: "
                    + pct(db.faturamentoAno() / limiteMei() * 100)
                    + " do limite do ano", 15, true, ON_SECONDARY_CONTAINER));
            c.addView(texto("Fique de olho no ritmo até dezembro para não "
                    + "passar do limite sem perceber.", 14, false,
                    ON_SECONDARY_CONTAINER));
            c.addView(espaco(8));
            LinearLayout lb = linha();
            lb.addView(pill("Ver radar MEI", SECONDARY, Color.WHITE,
                    v -> mostrar("mei")));
            c.addView(lb);
            content.addView(c);
            return;
        }
        if (temAtividade("servicos") && db.contratos().isEmpty()) {
            LinearLayout c = cardGentil();
            c.addView(texto("✦  Cobra todo mês dos mesmos clientes?",
                    15, true, ON_SECONDARY_CONTAINER));
            c.addView(texto("Cadastre um contrato recorrente e a cobrança "
                    + "nasce sozinha todo período, com Pix.", 14, false,
                    ON_SECONDARY_CONTAINER));
            c.addView(espaco(8));
            LinearLayout lb = linha();
            lb.addView(pill("Criar contrato", SECONDARY, Color.WHITE,
                    v -> dialogoContrato(null, 0)));
            c.addView(lb);
            content.addView(c);
        }
    }

    /** Porte (um) + atividades (várias), em linguagem simples. */
    private void dialogoTipoNegocio() {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        form.addView(texto("Isso só ajusta os destaques do app — nada fica "
                + "bloqueado e você pode mudar quando quiser.", 13, false,
                ON_SURFACE_VARIANT));
        form.addView(espaco(6));
        form.addView(texto("Qual é o seu porte hoje?", 15, true, ON_SURFACE));
        String[][] portes = {
                {"autonomo", "Autônomo (PF, sem MEI)",
                        "Trabalha por conta própria, sem CNPJ de MEI."},
                {"mei", "MEI",
                        "Microempreendedor individual: paga o DAS todo mês e "
                                + "tem limite de faturamento no ano."},
                {"me", "ME (microempresa)",
                        "Empresa um pouco maior que o MEI, com contador."},
                {"epp", "EPP (empresa de pequeno porte)",
                        "Maior que a ME; o Erpocket continua servindo pro "
                                + "dia a dia simples."}};
        final String[] porteSel = {porteNegocio()};
        List<CheckBox> caixasPorte = new ArrayList<>();
        for (String[] p : portes) {
            CheckBox cb = new CheckBox(this);
            cb.setMinimumHeight(dp(48));
            cb.setText(p[1]);
            cb.setTextSize(15);
            cb.setChecked(p[0].equals(porteSel[0]));
            cb.setOnCheckedChangeListener((b, marcado) -> {
                if (!marcado) return;
                porteSel[0] = p[0];
                for (CheckBox outra : caixasPorte)
                    if (outra != cb) outra.setChecked(false);
            });
            caixasPorte.add(cb);
            form.addView(cb);
            TextView desc = texto(p[2], 12, false, ON_SURFACE_VARIANT);
            desc.setPadding(dp(48), 0, 0, dp(4));
            form.addView(desc);
        }
        form.addView(espaco(6));
        form.addView(texto("E o que você faz? (pode marcar vários)",
                15, true, ON_SURFACE));
        String[][] atividades = {
                {"revendedor", "Revendedor",
                        "Compra pra revender (preço especial pra quem compra "
                                + "de você pra revender também)."},
                {"servicos", "Prestador de serviços",
                        "Vende seu trabalho; contratos recorrentes ganham "
                                + "destaque."},
                {"loja", "Loja física",
                        "Atende clientes num ponto físico."},
                {"online", "Vendedor online / marketplace",
                        "Vende por Mercado Livre, Shopee, Instagram…; pedidos "
                                + "ganham destaque."}};
        List<CheckBox> caixasAtiv = new ArrayList<>();
        List<String> chavesAtiv = new ArrayList<>();
        for (String[] a : atividades) {
            CheckBox cb = new CheckBox(this);
            cb.setMinimumHeight(dp(48));
            cb.setText(a[1]);
            cb.setTextSize(15);
            cb.setChecked(temAtividade(a[0]));
            caixasAtiv.add(cb);
            chavesAtiv.add(a[0]);
            form.addView(cb);
            TextView desc = texto(a[2], 12, false, ON_SURFACE_VARIANT);
            desc.setPadding(dp(48), 0, 0, dp(4));
            form.addView(desc);
        }
        TextView erro = erroForm();
        form.addView(erro);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Tipo de negócio")
                .setView(rolagem)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    if (barrarSomenteLeitura()) return;
                    if (porteSel[0].isEmpty()) {
                        mostrarErro(erro, "Escolha um porte (pode mudar depois).");
                        return;
                    }
                    StringBuilder ats = new StringBuilder();
                    for (int i = 0; i < caixasAtiv.size(); i++)
                        if (caixasAtiv.get(i).isChecked()) {
                            if (ats.length() > 0) ats.append(",");
                            ats.append(chavesAtiv.get(i));
                        }
                    prefs().edit()
                            .putString("porte_negocio", porteSel[0])
                            .putString("atividades_negocio", ats.toString())
                            .apply();
                    aviso("Perfil salvo: " + resumoPerfil() + " ✓");
                    dlg.dismiss();
                    mostrar(telaAtual);
                }));
        dlg.show();
    }

    /** Limite anual + DAS mensal do MEI (valores do próprio boleto/contador). */
    private void dialogoConfigMei() {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        form.addView(texto("Limite de faturamento do ano (R$)", 13, true,
                ON_SURFACE_VARIANT));
        EditText limite = campo("Ex.: 81.000,00", true);
        mascaraMoeda(limite);
        limite.setText(moedaCampo(limiteMei()));
        form.addView(limite);
        form.addView(texto("O limite oficial muda com a lei e é proporcional "
                + "se você abriu o MEI no meio do ano — ajuste aqui com o "
                + "valor que vale pra você.", 12, false, ON_SURFACE_VARIANT));
        form.addView(texto("DAS mensal (R$, do seu boleto)", 13, true,
                ON_SURFACE_VARIANT));
        EditText das = campo("Ex.: 75,90", true);
        mascaraMoeda(das);
        if (dasMensal() > 0) das.setText(moedaCampo(dasMensal()));
        form.addView(das);
        form.addView(texto("Com o DAS informado, o Erpocket lembra de separar "
                + "esse valor todo mês (vence geralmente dia 20).",
                12, false, ON_SURFACE_VARIANT));
        TextView erro = erroForm();
        form.addView(erro);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Ajustes do MEI")
                .setView(form)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    double lim = lerNumero(limite);
                    if (lim <= 0) {
                        mostrarErro(erro, "Informe o limite do ano.");
                        limite.requestFocus();
                        return;
                    }
                    prefs().edit()
                            .putFloat("limite_mei", (float) lim)
                            .putFloat("das_mensal", (float) lerNumero(das))
                            .apply();
                    aviso("Ajustes do MEI salvos ✓");
                    dlg.dismiss();
                    mostrar("mei");
                }));
        dlg.show();
    }

    /** Editar lançamento: corrigir valor/data/baixa sem apagar e refazer. */
    private void dialogoEditarLancamento(Db.Lancamento l) {
        if (barrarSomenteLeitura()) return;
        boolean receita = "receita".equals(l.tipo);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        form.addView(texto("Descrição", 13, true, ON_SURFACE_VARIANT));
        EditText desc = campo("Descrição", false);
        desc.setText(l.descricao);
        form.addView(desc);
        form.addView(texto("Valor (R$)", 13, true, ON_SURFACE_VARIANT));
        EditText valor = campo("Valor", true);
        mascaraMoeda(valor);
        valor.setText(moedaCampo(l.valor));
        form.addView(valor);
        form.addView(texto("Categoria", 13, true, ON_SURFACE_VARIANT));
        EditText categoria = campo("Categoria", false);
        categoria.setText(l.categoria);
        form.addView(categoria);
        form.addView(texto("Data do lançamento (dd/mm/aaaa)", 13, true,
                ON_SURFACE_VARIANT));
        EditText data = campo(formatarData(l.data), false);
        data.setText(formatarData(l.data));
        form.addView(data);
        CheckBox pago = new CheckBox(this);
        pago.setMinimumHeight(dp(48));
        pago.setText(receita ? "Já recebi" : "Já paguei");
        pago.setTextSize(15);
        pago.setChecked(l.pago);
        form.addView(pago);
        form.addView(texto(receita ? "Data em que o dinheiro entrou"
                        : "Data em que o dinheiro saiu",
                13, true, ON_SURFACE_VARIANT));
        EditText baixa = campo(formatarData(Db.hoje()), false);
        baixa.setText(formatarData(l.dataBaixa != null
                && !l.dataBaixa.isEmpty() ? l.dataBaixa : Db.hoje()));
        form.addView(baixa);
        form.addView(texto("É essa data que conta no lucro do mês: fiado de "
                + "dezembro recebido em janeiro entra em janeiro.",
                12, false, ON_SURFACE_VARIANT));
        form.addView(texto("Vencimento (dd/mm/aaaa, vazio = sem vencimento)",
                13, true, ON_SURFACE_VARIANT));
        EditText venc = campo("Sem vencimento", false);
        if (l.vencimento != null) venc.setText(formatarData(l.vencimento));
        form.addView(venc);
        if (l.contratoId > 0)
            form.addView(texto("🔁 Cobrança de contrato: editar aqui não muda "
                    + "o contrato nem as próximas cobranças.", 12, false,
                    ON_SURFACE_VARIANT));
        form.addView(texto("Editar não mexe em estoque nem em pedido — se "
                + "precisar, ajuste o estoque no Catálogo.", 12, false,
                ON_SURFACE_VARIANT));
        TextView erro = erroForm();
        form.addView(erro);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(receita ? "Editar receita" : "Editar despesa")
                .setView(rolagem)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    if (barrarSomenteLeitura()) return;
                    String dsc = desc.getText().toString().trim();
                    if (dsc.isEmpty()) {
                        mostrarErro(erro, "A descrição não pode ficar vazia.");
                        desc.requestFocus();
                        return;
                    }
                    double vLanc = lerNumero(valor);
                    if (vLanc <= 0) {
                        mostrarErro(erro, "Informe um valor maior que zero.");
                        valor.requestFocus();
                        return;
                    }
                    String dataIso = parseDataBr(data.getText().toString().trim());
                    if (dataIso == null) {
                        mostrarErro(erro, "Data no formato dd/mm/aaaa.");
                        data.requestFocus();
                        return;
                    }
                    String baixaIso = "";
                    if (pago.isChecked()) {
                        baixaIso = parseDataBr(baixa.getText().toString().trim());
                        if (baixaIso == null) {
                            mostrarErro(erro, "Data da baixa no formato dd/mm/aaaa.");
                            baixa.requestFocus();
                            return;
                        }
                    }
                    String vencTxt = venc.getText().toString().trim();
                    String vencIso = vencTxt.isEmpty() ? null : parseDataBr(vencTxt);
                    if (!vencTxt.isEmpty() && vencIso == null) {
                        mostrarErro(erro, "Vencimento no formato dd/mm/aaaa.");
                        venc.requestFocus();
                        return;
                    }
                    l.descricao = dsc;
                    l.valor = vLanc;
                    l.categoria = categoria.getText().toString().trim();
                    l.data = dataIso;
                    l.pago = pago.isChecked();
                    l.dataBaixa = baixaIso;
                    l.vencimento = vencIso;
                    db.atualizarLancamento(l);
                    aviso("Lançamento atualizado ✓");
                    dlg.dismiss();
                    mostrar(telaAtual);
                }));
        dlg.show();
        LinearLayout lbExcluir = linha();
        lbExcluir.setPadding(0, dp(10), 0, 0);
        lbExcluir.addView(pill("🗑 Excluir lançamento", SURFACE, ERROR, v -> {
            dlg.dismiss();
            confirmarExcluirLancamento(l);
        }));
        form.addView(lbExcluir);
    }

    private void confirmarExcluirLancamento(Db.Lancamento l) {
        if (barrarSomenteLeitura()) return;
        String extra = l.contratoId > 0
                ? "\n\nÉ cobrança de contrato: ela pode nascer de novo na "
                        + "próxima geração (mesma competência). Para não "
                        + "cobrar, pause ou encerre o contrato."
                : "\n\nEstoque e pedidos não mudam com a exclusão.";
        new AlertDialog.Builder(this)
                .setTitle("Excluir lançamento?")
                .setMessage(l.descricao + " • " + brl(l.valor) + extra
                        + "\n\nIsso não tem desfazer.")
                .setPositiveButton("Excluir", (d, w) -> {
                    if (barrarSomenteLeitura()) return;
                    db.excluirLancamento(l.id);
                    aviso("Lançamento excluído.");
                    mostrar("conta_detalhe".equals(telaAtual)
                            ? "contas" : telaAtual);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void telaMei() {
        double limite = limiteMei();
        double faturou = db.faturamentoAno();
        double pctUsado = Math.min(100, faturou / limite * 100);
        content.addView(cabecalhoFluxo("Radar do limite MEI", "Sem surpresa no fim do ano", "relatorios",
                pill("Ajustes", SURFACE, PRIMARY, v -> dialogoConfigMei())));
        if (!porteNegocio().isEmpty() && !ehMei()) {
            LinearLayout nota = cardGentil();
            nota.addView(texto("✦  Você é " + nomePorte(porteNegocio()),
                    15, true, ON_SECONDARY_CONTAINER));
            nota.addView(texto("O radar de limite e a reserva do DAS são do "
                    + "MEI, então ficam escondidos pra você. Se virar MEI, "
                    + "troque o perfil em Configurações → Tipo de negócio.",
                    14, false, ON_SECONDARY_CONTAINER));
            content.addView(nota);
            return;
        }
        content.addView(texto("O MEI pode faturar até " + brl(limite) + " por ano. "
                + "Aqui você acompanha quanto já faturou neste ano para não ser pego de surpresa.",
                14, false, ON_SURFACE_VARIANT));
        LinearLayout card = card(pctUsado >= 90 ? SECONDARY_CONTAINER : MENTA_CLARA, 18);
        card.addView(texto("Você já faturou em " + Db.anoAtual(), 14, false, ON_SURFACE_VARIANT));
        card.addView(texto(brl(faturou), 30, true, pctUsado >= 90 ? SECONDARY : PRIMARY));
        ProgressBar barra = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        barra.setMax(100);
        barra.setProgress((int) pctUsado);
        barra.getProgressDrawable().setColorFilter(pctUsado >= 90 ? TERTIARY : PRIMARY,
                android.graphics.PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams lpBarra = new LinearLayout.LayoutParams(-1, dp(10));
        lpBarra.setMargins(0, dp(6), 0, dp(6));
        barra.setLayoutParams(lpBarra);
        card.addView(barra);
        card.addView(texto(String.format(new Locale("pt", "BR"), "%.1f%%", pctUsado)
                + " do limite • ainda pode faturar " + brl(Math.max(0, limite - faturou)),
                14, false, ON_SURFACE));
        content.addView(card);
        String alerta;
        if (pctUsado >= 100) alerta = "Você passou do limite do MEI. Procure um contador para regularizar — pode ser hora de virar ME (isso é crescimento, parabéns!).";
        else if (pctUsado >= 90) alerta = "Atenção: você está pertinho do limite. Planeje os próximos meses e considere falar com um contador.";
        else if (pctUsado >= 70) alerta = "Você já usou boa parte do limite. Fique de olho no ritmo das vendas até dezembro.";
        else alerta = "Tranquilo por enquanto. Continue vendendo e acompanhe aqui de vez em quando.";
        LinearLayout gentil = cardGentil();
        gentil.addView(texto("✦  " + alerta, 15, false, ON_SECONDARY_CONTAINER));
        content.addView(gentil);
        content.addView(texto("Faturamento = vendas registradas neste ano "
                + "(inclusive fiado ainda não recebido). Limite errado pra "
                + "você? Toque em Ajustes.", 12, false, ON_SURFACE_VARIANT));

        // reserva do DAS
        content.addView(espaco(8));
        content.addView(texto("Reserva do DAS", 17, true, ON_SURFACE));
        LinearLayout dasCard = card(SURFACE, 18);
        if (dasMensal() <= 0) {
            dasCard.addView(texto("Informe o valor do seu DAS em Ajustes e o "
                    + "Erpocket lembra de separar esse valor todo mês — sem "
                    + "surpresa no dia 20.", 14, false, ON_SURFACE_VARIANT));
            LinearLayout lb = linha();
            lb.addView(pill("Informar meu DAS", PRIMARY, Color.WHITE,
                    v -> dialogoConfigMei()));
            dasCard.addView(espaco(8));
            dasCard.addView(lb);
        } else {
            double pagoMes = db.dasPagoMes();
            dasCard.addView(texto("Separe " + brl(dasMensal())
                    + " este mês pro DAS (vence geralmente dia 20).",
                    15, true, ON_SURFACE));
            dasCard.addView(texto(pagoMes > 0
                    ? "✓ DAS deste mês já lançado como pago: " + brl(pagoMes)
                    : "Ainda não vi o DAS deste mês lançado como pago.",
                    14, false, pagoMes > 0 ? PRIMARY : SECONDARY));
            if (pagoMes <= 0) {
                LinearLayout lb = linha();
                lb.addView(pill("Lançar DAS pago ✓", PRIMARY, Color.WHITE, v -> {
                    if (barrarSomenteLeitura()) return;
                    db.addLanc("despesa", "Impostos/DAS", "DAS MEI",
                            dasMensal(), true);
                    aviso("DAS lançado como pago ✓");
                    mostrar("mei");
                }));
                dasCard.addView(espaco(8));
                dasCard.addView(lb);
            }
        }
        content.addView(dasCard);
    }

    // ---------- Avisos (central interna) ----------
    private void telaAvisos() {
        content.addView(cabecalhoFluxo("Avisos", "O que precisa da sua atenção", "relatorios", null));
        String hoje = Db.hoje();
        int total = 0;

        for (Db.Lancamento l : db.lancamentos()) {
            if (l.pago) continue;
            if (l.vencimento != null && l.vencimento.compareTo(hoje) <= 0
                    && prefs().getBoolean("aviso_vencendo", true)) {
                total++;
                boolean receitaAviso = "receita".equals(l.tipo);
                content.addView(cardAviso((receitaAviso ? "💰 A receber " : "🧾 A pagar ")
                        + (l.vencimento.equals(hoje) ? "vencendo hoje" : "atrasado"),
                        l.descricao + " • " + brl(l.valor), v -> {
                            contaDetalheId = l.id; mostrar("conta_detalhe");
                        }));
            }
            if ("verificacao".equals(l.etapa) && prefs().getBoolean("aviso_liberacao", true)) {
                total++;
                content.addView(cardAviso("✅ Aguardando liberação",
                        l.descricao + " • " + brl(l.valor) + " — conferido, falta liberar",
                        v -> { contaDetalheId = l.id; mostrar("conta_detalhe"); }));
            }
        }
        for (Db.Pagamento pg : db.pagamentos()) {
            if (!"aguardando".equals(pg.status)) continue;
            Db.Lancamento lp = pg.lancamentoId > 0 ? db.lancamentoPorId(pg.lancamentoId) : null;
            if (lp != null && lp.pago) continue;
            total++;
            boolean cobranca = "cobranca_pix".equals(pg.tipo);
            content.addView(cardAviso(cobranca
                            ? "⏳ Cobrança Pix aguardando confirmação"
                            : "⏳ Pagamento aguardando confirmação",
                    (lp == null ? "Pix" : lp.descricao) + " • " + brl(pg.valor)
                            + " • gerado em " + formatarData(pg.dataCriacao),
                    v -> {
                        if (lp != null) { contaDetalheId = lp.id; mostrar("conta_detalhe"); }
                        else if (pg.pedidoMarketId > 0) {
                            pedidoDetalheId = pg.pedidoMarketId;
                            mostrar("pedido_detalhe");
                        } else mostrar("clientes");
                    }));
        }
        if (prefs().getBoolean("aviso_pedidos", true)) {
            for (Db.PedidoMarket pm : db.pedidosMarket()) {
                if (!"novo".equals(pm.status)) continue;
                total++;
                content.addView(cardAviso("📦 Pedido novo — " + Marketplace.nomeOrigem(pm.origem),
                        "#" + pm.codigo + " • " + pm.itemNome + " • " + brl(pm.total),
                        v -> { pedidoDetalheId = pm.id; mostrar("pedido_detalhe"); }));
            }
        }
        if (prefs().getBoolean("aviso_premio", true) && promoAtiva()) {
            for (Db.Cliente cl : db.clientes()) {
                if (!premioDisponivel(cl.id)) continue;
                total++;
                content.addView(cardAviso("🎁 Prêmio de fidelidade",
                        cl.nome + " ganhou " + promoDescricao(),
                        v -> {
                            clienteFichaId = cl.id;
                            clienteFichaOrigem = "avisos";
                            mostrar("cliente_ficha");
                        }));
            }
        }
        if (prefs().getBoolean("aviso_contratos", true)) {
            for (Db.Contrato ct : db.contratos()) {
                if (!ct.ativo()) continue;
                Db.Cliente clCt = ct.clienteId > 0 ? db.clientePorId(ct.clienteId) : null;
                String quem = clCt == null ? "" : " • " + clCt.nome;
                String prox = db.proximoVencimentoContrato(ct);
                if (prox != null && Contratos.diasEntre(hoje, prox) <= 7) {
                    total++;
                    content.addView(cardAviso("🔁 Contrato vencendo "
                                    + (prox.equals(hoje) ? "hoje"
                                            : "em " + formatarData(prox)),
                            ct.titulo + quem + " • " + brl(db.valorAtualContrato(ct)),
                            v -> { contratoDetalheId = ct.id; mostrar("contrato_detalhe"); }));
                }
                if (Contratos.dataIsoValida(ct.dataFim)
                        && ct.dataFim.compareTo(hoje) >= 0
                        && Contratos.diasEntre(hoje, ct.dataFim) <= 30) {
                    total++;
                    content.addView(cardAviso("🔁 Contrato terminando — renovar?",
                            ct.titulo + quem + " • termina em "
                                    + formatarData(ct.dataFim),
                            v -> { contratoDetalheId = ct.id; mostrar("contrato_detalhe"); }));
                }
            }
        }
        if (ehMei() && dasMensal() > 0
                && Integer.parseInt(hoje.substring(8, 10)) >= 15
                && db.dasPagoMes() <= 0
                && prefs().getBoolean("aviso_vencendo", true)) {
            total++;
            content.addView(cardAviso("🧾 DAS do MEI deste mês",
                    "Separe " + brl(dasMensal())
                            + " — vence geralmente dia 20 e ainda não foi "
                            + "lançado como pago.",
                    v -> mostrar("mei")));
        }
        if (prefs().getBoolean("aviso_estoque", true)) {
            for (Db.Produto p : db.produtosAtivos()) {
                if (p.servico() || p.estoque > p.estoqueMinimo) continue;
                total++;
                content.addView(cardAviso("⚠ Estoque baixo",
                        p.nome + ": " + p.estoque + " un. — vale repor",
                        v -> mostrar("catalogo")));
            }
        }
        if (total == 0) {
            LinearLayout ok = card(MENTA_CLARA, 18);
            ok.addView(texto("Tudo em dia por aqui ✓", 16, true, PRIMARY));
            ok.addView(texto("Nenhum aviso no momento. Contas vencendo, contratos, "
                    + "estoque baixo, prêmios e pedidos novos aparecem aqui.", 14, false, ON_PRIMARY_CONTAINER));
            content.addView(ok);
        }
        content.addView(espaco(8));
        content.addView(texto("Quais avisos você quer receber fica em Configurações → Avisos.",
                12, false, ON_SURFACE_VARIANT));
    }
    private View cardAviso(String titulo, String detalhe, View.OnClickListener acao) {
        LinearLayout c = card(SURFACE, 16);
        c.addView(texto(titulo, 15, true, ON_SURFACE));
        c.addView(texto(detalhe, 13, false, ON_SURFACE_VARIANT));
        c.setForeground(ripple(16));
        c.setOnClickListener(acao);
        return c;
    }

    // ---------- Contas a pagar / receber com etapas ----------
    private static final String[] ETAPAS = {"solicitacao", "nota", "verificacao", "liberacao", "concluido"};
    private String nomeEtapa(String etapa, boolean receita) {
        switch (etapa == null ? "" : etapa) {
            case "nota": return "Nota anexada";
            case "verificacao": return "Conferido";
            case "liberacao": return receita ? "Liberado pra receber" : "Liberado pra pagar";
            case "concluido": return receita ? "Recebido" : "Pago";
            default: return receita ? "Venda a prazo registrada" : "Pedido de compra";
        }
    }
    private int indiceEtapa(String etapa) {
        for (int i = 0; i < ETAPAS.length; i++) if (ETAPAS[i].equals(etapa)) return i;
        return 0;
    }

    private void telaContas() {
        content.addView(cabecalhoFluxo("A pagar / A receber",
                "Cada conta anda por etapas, sem se perder", "relatorios", null));
        boolean pagar = abaContas.equals("pagar");
        content.addView(segmented(new String[]{"A pagar", "A receber"}, pagar ? 0 : 1, i -> {
            abaContas = i == 0 ? "pagar" : "receber";
            mostrar("contas");
        }));
        adicionarParMetricas(content,
                cardMetrica("A pagar", brl(db.aPagar()), "compras e gastos em aberto", null),
                cardMetrica("A receber", brl(db.aReceber()), "vendas a prazo em aberto", null));
        LinearLayout acoes = linha();
        acoes.addView(chip("+ Nova compra", false, v -> dialogoNovaConta(true)));
        acoes.addView(chip("+ Nova venda a prazo", false, v -> dialogoNovaConta(false)));
        acoes.addView(chip("Fornecedores", false, v -> mostrar("fornecedores")));
        content.addView(rolavel(acoes));
        content.addView(espaco(6));

        String tipo = pagar ? "despesa" : "receita";
        int mostrados = 0;
        for (Db.Lancamento l : db.lancamentos()) {
            if (!tipo.equals(l.tipo) || l.pago) continue;
            mostrados++;
            content.addView(cardConta(l));
        }
        if (mostrados == 0)
            content.addView(texto(pagar
                    ? "Nada a pagar. Registre uma compra no botão acima e acompanhe as etapas."
                    : "Nada a receber. Vendas no fiado e a prazo aparecem aqui.",
                    14, false, ON_SURFACE_VARIANT));
        content.addView(espaco(8));
        content.addView(texto("Como funciona: pedido → anexar nota → conferir → liberar → "
                + (pagar ? "pagar" : "receber") + ". Conta simples pode pular direto no detalhe.",
                12, false, ON_SURFACE_VARIANT));
    }
    private View cardConta(Db.Lancamento l) {
        boolean receita = "receita".equals(l.tipo);
        LinearLayout c = card(SURFACE, 16);
        LinearLayout lt = linha();
        lt.addView(textoUmaLinha(l.descricao, 15, true, ON_SURFACE),
                new LinearLayout.LayoutParams(0, -2, 1));
        lt.addView(texto(brl(l.valor), 16, true, receita ? PRIMARY : SECONDARY));
        c.addView(lt);
        String quem = "";
        if (l.clienteId > 0) {
            Db.Cliente cl = db.clientePorId(l.clienteId);
            if (cl != null) quem = cl.nome + " • ";
        } else if (l.fornecedorId > 0) {
            Db.Fornecedor f = db.fornecedorPorId(l.fornecedorId);
            if (f != null) quem = f.nome + " • ";
        }
        String venc = l.vencimento == null ? "" : "vence " + formatarData(l.vencimento) + " • ";
        c.addView(texto(quem + venc + nomeEtapa(l.etapa, receita), 12, false, ON_SURFACE_VARIANT));
        c.addView(barraEtapas(l));
        c.setForeground(ripple(16));
        c.setOnClickListener(v -> { contaDetalheId = l.id; mostrar("conta_detalhe"); });
        return c;
    }
    private View barraEtapas(Db.Lancamento l) {
        LinearLayout barra = linha();
        barra.setPadding(0, dp(8), 0, dp(2));
        int atual = indiceEtapa(l.etapa);
        for (int i = 0; i < ETAPAS.length; i++) {
            View seg = new View(this);
            seg.setBackground(rounded(i <= atual ? PRIMARY : SURFACE_VARIANT, 999, 0, 0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(6), 1);
            lp.setMargins(i == 0 ? 0 : dp(4), 0, 0, 0);
            seg.setLayoutParams(lp);
            barra.addView(seg);
        }
        return barra;
    }

    private void telaContaDetalhe() {
        Db.Lancamento l = db.lancamentoPorId(contaDetalheId);
        if (l == null) { mostrar("contas"); return; }
        boolean receita = "receita".equals(l.tipo);
        content.addView(cabecalhoFluxo(receita ? "Conta a receber" : "Conta a pagar",
                nomeEtapa(l.etapa, receita), "contas", null));

        LinearLayout resumo = card(SURFACE, 18);
        resumo.addView(texto(l.descricao, 17, true, ON_SURFACE));
        resumo.addView(texto(brl(l.valor), 26, true, receita ? PRIMARY : SECONDARY));
        if (l.clienteId > 0) {
            Db.Cliente cl = db.clientePorId(l.clienteId);
            if (cl != null) resumo.addView(texto("Cliente: " + cl.nome, 14, false, ON_SURFACE));
        }
        if (l.fornecedorId > 0) {
            Db.Fornecedor f = db.fornecedorPorId(l.fornecedorId);
            if (f != null) resumo.addView(texto("Fornecedor: " + f.nome, 14, false, ON_SURFACE));
        }
        if (l.vencimento != null)
            resumo.addView(texto("Vencimento: " + formatarData(l.vencimento), 14, false, ON_SURFACE));
        if (l.formaPagamento != null && !l.formaPagamento.isEmpty())
            resumo.addView(texto("Forma: " + l.formaPagamento
                    + (l.maquininha != null && !l.maquininha.isEmpty()
                            ? " (" + l.maquininha + ")" : "")
                    + (l.parcelas > 1 ? " • parcela " + l.parcelaNumero
                            + "/" + l.parcelas : ""), 14, false, ON_SURFACE));
        if (l.valorBruto > 0)
            resumo.addView(texto("Bruto " + brl(l.valorBruto)
                    + " − taxa da maquininha " + brl(l.taxaMaquininha)
                    + " = líquido " + brl(l.valor), 13, false, ON_SURFACE_VARIANT));
        if (l.contratoId > 0) {
            Db.Contrato ct = db.contratoPorId(l.contratoId);
            if (ct != null) {
                TextView linkContrato = texto("🔁 Contrato: " + ct.titulo
                        + (l.competencia == null || l.competencia.isEmpty() ? ""
                                : " • competência "
                                        + Contratos.competenciaBonita(l.competencia))
                        + "  ›", 14, true, PRIMARY);
                linkContrato.setMinHeight(dp(48));
                linkContrato.setGravity(Gravity.CENTER_VERTICAL);
                linkContrato.setForeground(ripple(12));
                linkContrato.setOnClickListener(v -> {
                    contratoDetalheId = ct.id;
                    mostrar("contrato_detalhe");
                });
                resumo.addView(linkContrato);
            }
        }
        resumo.addView(texto("Registrado em " + formatarData(l.data)
                + (l.pago && l.dataBaixa != null && !l.dataBaixa.isEmpty()
                        ? " • " + (receita ? "recebido" : "pago") + " em "
                                + formatarData(l.dataBaixa) : ""),
                13, false, ON_SURFACE_VARIANT));
        LinearLayout lbEditarLanc = linha();
        lbEditarLanc.setPadding(0, dp(8), 0, 0);
        lbEditarLanc.addView(pill("✎ Editar lançamento", SURFACE, PRIMARY,
                v -> dialogoEditarLancamento(l)));
        View espEL = espaco(0);
        espEL.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        lbEditarLanc.addView(espEL);
        lbEditarLanc.addView(pill("🗑 Excluir", SURFACE, ERROR,
                v -> confirmarExcluirLancamento(l)));
        resumo.addView(rolavel(lbEditarLanc));
        content.addView(resumo);

        content.addView(texto("Etapas", 17, true, ON_SURFACE));
        Map<String, String> datas = new HashMap<>();
        for (Db.EtapaHistorico h : db.historicoEtapas(l.id)) datas.put(h.etapa, h.data);
        int atual = indiceEtapa(l.etapa);
        LinearLayout linhaTempo = card(SURFACE, 18);
        for (int i = 0; i < ETAPAS.length; i++) {
            boolean feita = i <= atual;
            LinearLayout linhaEtapa = linha();
            linhaEtapa.setPadding(0, dp(6), 0, dp(6));
            TextView marca = texto(feita ? "✓" : "○", 16, true, feita ? PRIMARY : OUTLINE);
            marca.setGravity(Gravity.CENTER);
            marca.setBackground(rounded(feita ? MENTA_CLARA : SURFACE_VARIANT, 999, 0, 0));
            marca.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
            linhaEtapa.addView(marca);
            LinearLayout textos = new LinearLayout(this);
            textos.setOrientation(LinearLayout.VERTICAL);
            textos.setPadding(dp(12), 0, 0, 0);
            textos.addView(texto(nomeEtapa(ETAPAS[i], receita), 15, i == atual,
                    feita ? ON_SURFACE : OUTLINE));
            String data = datas.get(ETAPAS[i]);
            if (data != null)
                textos.addView(texto(formatarData(data), 12, false, ON_SURFACE_VARIANT));
            linhaEtapa.addView(textos, new LinearLayout.LayoutParams(0, -2, 1));
            linhaTempo.addView(linhaEtapa);
        }
        content.addView(linhaTempo);

        if (l.anexoNome != null && !l.anexoNome.isEmpty()) {
            LinearLayout anexo = card(MENTA_CLARA, 16);
            anexo.addView(texto("📎 Nota anexada: " + nomeAnexoBonito(l.anexoNome),
                    14, true, ON_PRIMARY_CONTAINER));
            File arq = new File(pastaAnexos(), l.anexoNome);
            anexo.addView(texto(arq.exists()
                    ? "Guardada no aparelho e incluída no backup (até 2 MB)."
                    : "O arquivo não está neste aparelho (backup antigo ou anexo grande).",
                    12, false, ON_PRIMARY_CONTAINER));
            content.addView(anexo);
        }

        if (!l.pago) {
            // pagamento de verdade, no contexto da conta
            if (receita) {
                content.addView(cta("Cobrar com Pix", v -> cobrarComPix(l.id, 0,
                        l.clienteId, l.valor, "Cobrança Pix", l.descricao)));
                LinearLayout lbRecibo = linha();
                lbRecibo.addView(pill("Gerar cobrança/recibo em PDF", SURFACE, PRIMARY,
                        v -> {
                            if (barrarSomenteLeitura()) return;
                            if (chavePix().isEmpty()) {
                                cobrarComPix(l.id, 0, l.clienteId, l.valor,
                                        "Cobrança Pix", l.descricao);
                                return;
                            }
                            Db.Pagamento pg = gerarCobranca(l.id, 0, l.clienteId, l.valor);
                            if (pg != null)
                                compartilharReciboPdf(pg, "Cobrança Pix", l.descricao);
                        }));
                content.addView(rolavel(lbRecibo));
                content.addView(texto("Boleto bancário de verdade (registrado) precisa "
                        + "de banco/gateway e está no roteiro, sem data. Por aqui, o recibo em "
                        + "PDF vai com QR Pix — o cliente paga na hora, sem taxa do "
                        + "Erpocket (o banco pode cobrar as taxas dele).",
                        12, false, ON_SURFACE_VARIANT));
            } else {
                content.addView(cta("Pagar no app do banco", v -> dialogoPagarConta(l)));
                content.addView(texto("O Erpocket confere o código, copia e abre seu "
                        + "banco. Pagou lá, volta aqui e dá baixa com o comprovante.",
                        12, false, ON_SURFACE_VARIANT));
            }
            int prox = atual + 1;
            if (prox < ETAPAS.length) {
                String rotulo;
                switch (ETAPAS[prox]) {
                    case "nota": rotulo = "Anexar nota fiscal"; break;
                    case "verificacao": rotulo = "Conferir (está tudo certo)"; break;
                    case "liberacao": rotulo = receita ? "Liberar recebimento" : "Liberar pagamento"; break;
                    default: rotulo = receita ? "Marcar como recebido ✓" : "Marcar como pago ✓";
                }
                content.addView(cta(rotulo, v -> avancarConta(l, ETAPAS[prox])));
            }
            if (atual < 1) {
                LinearLayout lb = linha();
                lb.addView(pill("Anexar nota sem avançar", SURFACE, PRIMARY,
                        v -> escolherAnexo(l)));
                content.addView(lb);
            }
            content.addView(espaco(4));
            LinearLayout lb2 = linha();
            lb2.addView(pill(receita ? "Pular etapas: já recebi" : "Pular etapas: já paguei",
                    SURFACE, SECONDARY, v ->
                            confirmarBaixa(receita ? "Marcar como recebido?" : "Marcar como pago?",
                                    l.descricao + " • " + brl(l.valor) + "\n\n"
                                            + "Isso pula as etapas e dá baixa. Confirme só se o "
                                            + "dinheiro já " + (receita ? "caiu na sua conta." : "saiu da sua conta."),
                                    () -> {
                                        db.avancarEtapa(l.id, "concluido");
                                        aviso(receita ? "Recebido! ✓" : "Pago! ✓");
                                        mostrar("contas");
                                    })));
            content.addView(lb2);
            content.addView(texto("Conta simples não precisa do fluxo completo — "
                    + "o lançamento rápido continua rápido.", 12, false, ON_SURFACE_VARIANT));
        }
        adicionarHistoricoPagamentos(l);
    }
    private void avancarConta(Db.Lancamento l, String proxima) {
        if (barrarSomenteLeitura()) return;
        if ("nota".equals(proxima)) { escolherAnexo(l); return; }
        if ("concluido".equals(proxima)) {
            boolean receita = "receita".equals(l.tipo);
            confirmarBaixa(receita ? "Marcar como recebido?" : "Marcar como pago?",
                    l.descricao + " • " + brl(l.valor)
                            + "\n\nConfirme só se o dinheiro já "
                            + (receita ? "caiu na sua conta." : "saiu da sua conta."),
                    () -> avancarContaConfirmado(l, proxima));
            return;
        }
        avancarContaConfirmado(l, proxima);
    }
    private void avancarContaConfirmado(Db.Lancamento l, String proxima) {
        db.avancarEtapa(l.id, proxima);
        if ("concluido".equals(proxima)) {
            aviso("receita".equals(l.tipo) ? "Recebido! ✓" : "Pago! ✓");
            mostrar("contas");
        } else {
            mostrar("conta_detalhe");
        }
    }
    private File pastaAnexos() {
        File pasta = new File(getFilesDir(), "anexos");
        if (!pasta.exists()) pasta.mkdirs();
        return pasta;
    }
    private String nomeAnexoBonito(String nome) {
        int i = nome.indexOf('_');
        return i > 0 ? nome.substring(i + 1) : nome;
    }
    private void escolherAnexo(Db.Lancamento l) {
        if (barrarSomenteLeitura()) return;
        contaDetalheId = l.id;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"image/*", "application/pdf"});
        try {
            startActivityForResult(i, REQ_ANEXO);
        } catch (Exception e) {
            aviso("Não achei um app de arquivos/fotos para anexar.");
        }
    }

    private void dialogoNovaConta(boolean compra) {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText desc = campo(compra ? "O que você comprou?" : "O que você vendeu a prazo?", false);
        form.addView(desc);
        EditText valor = campo("Valor (R$)", true);
        mascaraMoeda(valor);
        form.addView(valor);
        form.addView(texto(compra ? "Fornecedor" : "Cliente", 13, true, ON_SURFACE_VARIANT));
        final long[] quemSel = {0};
        Spinner spQuem = new Spinner(this);
        spQuem.setMinimumHeight(dp(48));
        List<String> nomes = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        Runnable preencherFornecedores = () -> {
            nomes.clear(); ids.clear();
            nomes.add("Sem fornecedor"); ids.add(0L);
            for (Db.Fornecedor f : db.fornecedores()) { nomes.add(f.nome); ids.add(f.id); }
            spQuem.setAdapter(new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_dropdown_item, nomes));
        };
        if (compra) {
            preencherFornecedores.run();
            form.addView(spQuem);
            LinearLayout lbNovo = linha();
            lbNovo.addView(pill("+ Cadastrar fornecedor", SURFACE, PRIMARY, v ->
                    dialogoFornecedor(null, id -> {
                        preencherFornecedores.run();
                        int pos = ids.indexOf(id);
                        if (pos >= 0) spQuem.setSelection(pos);
                    })));
            form.addView(lbNovo);
        } else {
            SeletorCliente selConta = montarSeletorCliente(0, id -> quemSel[0] = id);
            form.addView(selConta.view);
        }
        form.addView(texto("Vencimento (dd/mm/aaaa)", 13, true, ON_SURFACE_VARIANT));
        EditText venc = campo(formatarData(Db.deslocarDias(Db.hoje(), 7)), false);
        venc.setText(formatarData(Db.deslocarDias(Db.hoje(), 7)));
        form.addView(venc);
        form.addView(texto("Forma de pagamento", 13, true, ON_SURFACE_VARIANT));
        Spinner spForma = new Spinner(this);
        spForma.setMinimumHeight(dp(48));
        String[] formas = {"Pix", "Boleto", "Cartão", "Dinheiro", "Transferência"};
        spForma.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, formas));
        form.addView(spForma);
        TextView erroConta = erroForm();
        form.addView(erroConta);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(compra ? "Nova compra (a pagar)" : "Nova venda a prazo (a receber)")
                .setView(rolagem)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    double valorConta = lerNumero(valor);
                    if (valorConta <= 0) {
                        mostrarErro(erroConta, "Informe o valor.");
                        valor.requestFocus();
                        return;
                    }
                    String dsc = desc.getText().toString().trim();
                    if (dsc.isEmpty()) dsc = compra ? "Compra" : "Venda a prazo";
                    String vencIso = parseDataBr(venc.getText().toString().trim());
                    if (vencIso == null) {
                        mostrarErro(erroConta, "Vencimento no formato dd/mm/aaaa.");
                        venc.requestFocus();
                        return;
                    }
                    long quemId = compra ? ids.get(spQuem.getSelectedItemPosition()) : quemSel[0];
                    long id = db.addConta(compra ? "despesa" : "receita",
                            compra ? "Fornecedor" : "Vendas", dsc, valorConta,
                            compra ? 0 : quemId, compra ? quemId : 0,
                            vencIso, formas[spForma.getSelectedItemPosition()]);
                    aviso(compra ? "Compra registrada! Anexe a nota quando chegar."
                            : "Venda a prazo registrada!");
                    contaDetalheId = id;
                    dlg.dismiss();
                    mostrar("conta_detalhe");
                }));
        dlg.show();
    }

    // ---------- Contratos recorrentes (v0.10) ----------
    // Entrada: aba Contratos dentro do Catálogo (junto de Itens e
    // Clientes), chip em Relatórios e seção na ficha do cliente. A
    // navegação de baixo não muda — a operação diária segue limpa.

    /** Ao abrir/logar/revalidar: gera a cobrança do período, sem duplicar. */
    private void gerarCobrancasContratosAoAbrir() {
        try {
            if (!conta.logado() || conta.deveTrocarSenha()
                    || !conta.podeEditarAgora()) return; // somente leitura não gera
            int n = db.gerarCobrancasContratos(false);
            if (n > 0) aviso(n + (n == 1 ? " cobrança de contrato gerada"
                    : " cobranças de contrato geradas") + " 🔁");
        } catch (Exception ignored) { }
    }

    private void telaContratos() {
        content.addView(cabecalhoFluxo("Contratos",
                "Cobrança recorrente sem você precisar lembrar", "relatorios", null));
        preencherContratos();
    }

    private void preencherContratos() {
        List<Db.Contrato> todos = db.contratos();
        int ativos = 0, inadimplentes = 0;
        double recorrenteMes = 0;
        for (Db.Contrato ct : todos) {
            if (ct.ativo()) {
                ativos++;
                recorrenteMes += Contratos.equivalenteMensal(ct.periodicidade,
                        db.valorAtualContrato(ct));
            }
            if (db.contratoInadimplente(ct.id)) inadimplentes++;
        }
        adicionarParMetricas(content,
                cardMetrica("Contratos ativos", String.valueOf(ativos),
                        todos.size() + " no total", null),
                cardMetrica("Recorrente/mês", brl(recorrenteMes),
                        inadimplentes > 0
                                ? inadimplentes + " inadimplente(s) ⚠"
                                : "tudo em dia ✓", null));
        content.addView(botaoLargo("+ Novo contrato", PRIMARY, Color.WHITE,
                v -> dialogoContrato(null, 0)));
        LinearLayout acoes = linha();
        acoes.addView(chip("Gerar cobranças do mês", false, v -> {
            if (barrarSomenteLeitura()) return;
            int n = db.gerarCobrancasContratos(true);
            aviso(n > 0 ? n + (n == 1 ? " cobrança gerada" : " cobranças geradas")
                            + " — veja em A receber 🔁"
                    : "Nada novo pra gerar: as cobranças do mês já existem ✓");
            mostrar(telaAtual);
        }));
        content.addView(rolavel(acoes));
        content.addView(espaco(6));

        String[][] filtros = {{"todos", "Todos"}, {"ativo", "Ativos"},
                {"inadimplente", "Inadimplentes"}, {"pausado", "Pausados"},
                {"encerrado", "Encerrados"}};
        LinearLayout chips = linha();
        for (String[] f : filtros)
            chips.addView(chip(f[1], filtroContratos.equals(f[0]), v -> {
                filtroContratos = f[0];
                mostrar(telaAtual);
            }));
        content.addView(rolavel(chips));
        content.addView(espaco(6));

        int mostrados = 0;
        for (Db.Contrato ct : todos) {
            boolean inad = db.contratoInadimplente(ct.id);
            if ("inadimplente".equals(filtroContratos) && !inad) continue;
            if (!"todos".equals(filtroContratos)
                    && !"inadimplente".equals(filtroContratos)
                    && !filtroContratos.equals(ct.status)) continue;
            mostrados++;
            content.addView(cardContrato(ct));
        }
        if (mostrados == 0) {
            LinearLayout vazio = cardGentil();
            vazio.addView(texto(todos.isEmpty()
                    ? "✦  Cobra todo mês da mesma pessoa?"
                    : "Nada neste filtro", 15, true, ON_SECONDARY_CONTAINER));
            vazio.addView(texto(todos.isEmpty()
                    ? "Cadastre um contrato (manutenção, mensalidade, revenda…) "
                            + "e o Erpocket gera a conta a receber sozinho todo "
                            + "período, com Pix pelo fluxo de sempre."
                    : "Troque o filtro acima para ver os outros contratos.",
                    14, false, ON_SECONDARY_CONTAINER));
            content.addView(vazio);
        }
        content.addView(espaco(4));
        content.addView(texto("A cobrança nasce sozinha ao abrir o app e na "
                + "madrugada, um pouco antes do vencimento. Pausar não apaga "
                + "cobrança já gerada; reativar não cobra o período pausado.",
                12, false, ON_SURFACE_VARIANT));
    }

    private View cardContrato(Db.Contrato ct) {
        double atrasado = db.atrasadoContrato(ct.id);
        boolean inad = atrasado > 0;
        LinearLayout c = card(inad ? SECONDARY_CONTAINER : SURFACE, 16);
        LinearLayout lt = linha();
        lt.addView(textoUmaLinha(ct.titulo, 15, true, ON_SURFACE),
                new LinearLayout.LayoutParams(0, -2, 1));
        lt.addView(texto(brl(db.valorAtualContrato(ct))
                        + ("semanal".equals(ct.periodicidade) ? "/sem" : "/mês"),
                16, true, PRIMARY));
        c.addView(lt);
        Db.Cliente cl = ct.clienteId > 0 ? db.clientePorId(ct.clienteId) : null;
        String prox = ct.ativo() ? db.proximoVencimentoContrato(ct) : null;
        String detalhe = (cl == null ? "Sem cliente" : cl.nome)
                + " • " + Contratos.nomeTipo(ct.tipo)
                + " • " + Contratos.nomePeriodicidade(ct.periodicidade);
        if (inad) detalhe += " • ⚠ inadimplente: " + brl(atrasado) + " atrasado";
        else if (prox != null) detalhe += " • próximo vencimento " + formatarData(prox);
        else if ("pausado".equals(ct.status)) detalhe += " • pausado";
        else if ("encerrado".equals(ct.status)) detalhe += " • encerrado";
        c.addView(texto(detalhe, 12, inad, inad ? SECONDARY : ON_SURFACE_VARIANT));
        String desconto = textoDescontoContrato(ct);
        if (desconto != null)
            c.addView(texto(desconto, 12, false, ON_SURFACE_VARIANT));
        c.setForeground(ripple(16));
        c.setOnClickListener(v -> {
            contratoDetalheId = ct.id;
            mostrar("contrato_detalhe");
        });
        return c;
    }

    /** Preço de tabela × preço do contrato (revendedor), sem tabela complexa. */
    private String textoDescontoContrato(Db.Contrato ct) {
        if (ct.produtoId <= 0) return null;
        Db.Produto p = db.produtoPorId(ct.produtoId);
        if (p == null || p.preco <= 0) return null;
        if (Math.abs(p.preco - ct.valor) < 0.005)
            return "Tabela: " + brl(p.preco) + " (" + p.nome + ") — mesmo preço";
        double pctDesc = (p.preco - ct.valor) / p.preco * 100.0;
        return "Tabela: " + brl(p.preco) + " (" + p.nome + ") • contrato: "
                + brl(ct.valor)
                + (pctDesc > 0 ? " • " + pct(pctDesc) + " abaixo da tabela"
                        : " • " + pct(-pctDesc) + " acima da tabela");
    }

    private void telaContratoDetalhe() {
        Db.Contrato ct = db.contratoPorId(contratoDetalheId);
        if (ct == null) { mostrar("contratos"); return; }
        Db.Cliente cl = ct.clienteId > 0 ? db.clientePorId(ct.clienteId) : null;
        double atrasado = db.atrasadoContrato(ct.id);
        content.addView(cabecalhoFluxo(ct.titulo,
                Contratos.nomeTipo(ct.tipo) + " • "
                        + ("ativo".equals(ct.status) ? "ativo"
                                : "pausado".equals(ct.status) ? "pausado" : "encerrado"),
                "contratos",
                pill("Editar", SURFACE, PRIMARY, v -> dialogoContrato(ct, 0))));

        LinearLayout resumo = card(atrasado > 0 ? SECONDARY_CONTAINER : SURFACE, 18);
        resumo.addView(texto(brl(db.valorAtualContrato(ct))
                        + ("semanal".equals(ct.periodicidade) ? " por semana" : " por mês"),
                26, true, PRIMARY));
        if (Math.abs(db.valorAtualContrato(ct) - ct.valor) > 0.005)
            resumo.addView(texto("Valor original " + brl(ct.valor)
                    + " + reajuste anual de " + pct(ct.reajustePct),
                    13, false, ON_SURFACE_VARIANT));
        if (cl != null) {
            TextView linkCliente = texto("Cliente: " + cl.nome + "  ›",
                    14, true, ON_SURFACE);
            linkCliente.setMinHeight(dp(48));
            linkCliente.setGravity(Gravity.CENTER_VERTICAL);
            linkCliente.setForeground(ripple(12));
            linkCliente.setOnClickListener(v -> {
                clienteFichaId = cl.id;
                clienteFichaOrigem = "contrato_detalhe";
                mostrar("cliente_ficha");
            });
            resumo.addView(linkCliente);
        } else {
            resumo.addView(texto("Sem cliente vinculado (cadastro excluído?)",
                    14, false, SECONDARY));
        }
        resumo.addView(texto("semanal".equals(ct.periodicidade)
                        ? "Vence toda " + Contratos.nomeDiaSemana(ct.diaVencimento)
                        : "Vence dia " + ct.diaVencimento + " de cada mês"
                                + (ct.diaVencimento > 28
                                        ? " (mês curto: último dia)" : ""),
                14, false, ON_SURFACE));
        String prox = ct.ativo() ? db.proximoVencimentoContrato(ct) : null;
        if (prox != null)
            resumo.addView(texto("Próximo vencimento: " + formatarData(prox),
                    14, false, ON_SURFACE));
        resumo.addView(texto("Começou em " + formatarData(ct.dataInicio)
                + (Contratos.dataIsoValida(ct.dataFim)
                        ? " • termina em " + formatarData(ct.dataFim)
                        : " • sem data de fim")
                + (ct.reajustePct > 0
                        ? " • reajuste anual de " + pct(ct.reajustePct)
                        : " • sem reajuste automático"),
                13, false, ON_SURFACE_VARIANT));
        String desconto = textoDescontoContrato(ct);
        if (desconto != null)
            resumo.addView(texto(desconto, 13, false, ON_SURFACE_VARIANT));
        if (ct.observacoes != null && !ct.observacoes.trim().isEmpty())
            resumo.addView(texto("Obs.: " + ct.observacoes, 13, false,
                    ON_SURFACE_VARIANT));
        if (atrasado > 0)
            resumo.addView(texto("⚠ Inadimplente: " + brl(atrasado)
                    + " vencido e não pago.", 14, true, SECONDARY));
        content.addView(resumo);

        // ações
        LinearLayout acoes = linha();
        if (ct.ativo()) {
            acoes.addView(chip("Gerar cobranças do mês", false, v -> {
                if (barrarSomenteLeitura()) return;
                int n = db.gerarCobrancasContratos(true);
                aviso(n > 0 ? n + (n == 1 ? " cobrança gerada" : " cobranças geradas")
                        : "As cobranças do mês já existem ✓");
                mostrar("contrato_detalhe");
            }));
            acoes.addView(chip("Pausar", false, v -> confirmarStatusContrato(ct,
                    "pausado", "Pausar contrato?",
                    "Nenhuma cobrança nova nasce enquanto estiver pausado. "
                            + "As já geradas continuam em aberto até serem pagas.")));
            acoes.addView(chip("Encerrar", false, v -> confirmarStatusContrato(ct,
                    "encerrado", "Encerrar contrato?",
                    "O contrato para de gerar cobranças. O histórico e as "
                            + "cobranças em aberto ficam guardados.")));
        } else {
            acoes.addView(chip("Reativar", false, v -> confirmarStatusContrato(ct,
                    "ativo", "Reativar contrato?",
                    "As cobranças voltam a nascer a partir de hoje — o período "
                            + "pausado/encerrado não é cobrado retroativamente.")));
            if ("pausado".equals(ct.status))
                acoes.addView(chip("Encerrar", false, v -> confirmarStatusContrato(ct,
                        "encerrado", "Encerrar contrato?",
                        "O contrato para de gerar cobranças. O histórico fica.")));
        }
        acoes.addView(chip("Modelo de contrato", false,
                v -> dialogoModeloContrato(ct)));
        content.addView(rolavel(acoes));

        content.addView(espaco(8));
        content.addView(texto("Histórico de cobranças", 17, true, ON_SURFACE));
        List<Db.Lancamento> cobrancas = db.cobrancasDoContrato(ct.id);
        if (cobrancas.isEmpty())
            content.addView(texto("Nenhuma cobrança gerada ainda. Ela nasce "
                    + "sozinha perto do vencimento, ou toque em "
                    + "\"Gerar cobranças do mês\".", 14, false, ON_SURFACE_VARIANT));
        // mais recentes primeiro na tela
        for (int i = cobrancas.size() - 1; i >= 0; i--) {
            Db.Lancamento l = cobrancas.get(i);
            boolean vencida = !l.pago && l.vencimento != null
                    && l.vencimento.compareTo(Db.hoje()) < 0;
            LinearLayout c = card(vencida ? SECONDARY_CONTAINER : SURFACE, 16);
            LinearLayout lt = linha();
            lt.addView(textoUmaLinha("Competência "
                            + Contratos.competenciaBonita(l.competencia),
                    15, true, ON_SURFACE), new LinearLayout.LayoutParams(0, -2, 1));
            lt.addView(texto(brl(l.valor), 16, true, PRIMARY));
            c.addView(lt);
            c.addView(texto((l.vencimento == null ? ""
                            : "vence " + formatarData(l.vencimento) + " • ")
                    + (l.pago ? "pago ✓" : vencida ? "⚠ atrasado"
                            : nomeEtapa(l.etapa, true)),
                    12, vencida, vencida ? SECONDARY : ON_SURFACE_VARIANT));
            if (!l.pago) {
                LinearLayout lb = linha();
                lb.setPadding(0, dp(8), 0, 0);
                lb.addView(pill("Cobrar com Pix", PRIMARY, Color.WHITE,
                        v -> cobrarComPix(l.id, 0, l.clienteId, l.valor,
                                "Cobrança Pix", l.descricao)));
                View esp = espaco(0);
                esp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
                lb.addView(esp);
                lb.addView(pill("Abrir conta", SURFACE, PRIMARY, v -> {
                    contaDetalheId = l.id;
                    mostrar("conta_detalhe");
                }));
                c.addView(rolavel(lb));
            }
            c.setForeground(ripple(16));
            c.setOnClickListener(v -> {
                contaDetalheId = l.id;
                mostrar("conta_detalhe");
            });
            content.addView(c);
        }
    }

    private void confirmarStatusContrato(Db.Contrato ct, String status,
                                         String titulo, String mensagem) {
        if (barrarSomenteLeitura()) return;
        new AlertDialog.Builder(this)
                .setTitle(titulo)
                .setMessage(ct.titulo + "\n\n" + mensagem)
                .setPositiveButton("Sim", (d, w) -> {
                    if (barrarSomenteLeitura()) return;
                    db.definirStatusContrato(ct.id, status);
                    if ("ativo".equals(status)) db.gerarCobrancasContratos(false);
                    aviso("ativo".equals(status) ? "Contrato reativado 🔁"
                            : "pausado".equals(status) ? "Contrato pausado."
                            : "Contrato encerrado.");
                    mostrar("contrato_detalhe");
                })
                .setNegativeButton("Agora não", null)
                .show();
    }

    /** Criar/editar contrato. clientePreSel vem da ficha do cliente. */
    private void dialogoContrato(Db.Contrato existente, long clientePreSel) {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);

        form.addView(texto("Cliente *", 13, true, ON_SURFACE_VARIANT));
        final long[] clienteSel = {existente != null ? existente.clienteId
                : clientePreSel};
        SeletorCliente selCliente = montarSeletorCliente(clienteSel[0],
                id -> clienteSel[0] = id);
        form.addView(selCliente.view);

        form.addView(texto("O que é o contrato? *", 13, true, ON_SURFACE_VARIANT));
        EditText titulo = campo("Ex.: Manutenção mensal, mensalidade, revenda de…", false);
        if (existente != null) titulo.setText(existente.titulo);
        form.addView(titulo);

        form.addView(texto("Tipo", 13, true, ON_SURFACE_VARIANT));
        String[] tiposRotulo = {"Serviço", "Produto", "Revenda (preço especial)"};
        String[] tipos = {"servico", "produto", "revenda"};
        Spinner spTipo = new Spinner(this);
        spTipo.setMinimumHeight(dp(48));
        spTipo.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, tiposRotulo));
        if (existente != null)
            spTipo.setSelection("produto".equals(existente.tipo) ? 1
                    : "revenda".equals(existente.tipo) ? 2 : 0);
        form.addView(spTipo);

        form.addView(texto("Item do catálogo vinculado (opcional)", 13, true,
                ON_SURFACE_VARIANT));
        List<Db.Produto> itens = db.produtosAtivos();
        List<String> nomesItens = new ArrayList<>();
        List<Long> idsItens = new ArrayList<>();
        nomesItens.add("Sem vínculo"); idsItens.add(0L);
        for (Db.Produto p : itens) {
            nomesItens.add(p.nome + " — tabela " + brl(p.preco));
            idsItens.add(p.id);
        }
        Spinner spProduto = new Spinner(this);
        spProduto.setMinimumHeight(dp(48));
        spProduto.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, nomesItens));
        if (existente != null && existente.produtoId > 0) {
            int pos = idsItens.indexOf(existente.produtoId);
            if (pos >= 0) spProduto.setSelection(pos);
        }
        form.addView(spProduto);

        form.addView(texto("Valor combinado com este cliente (R$) *", 13, true,
                ON_SURFACE_VARIANT));
        EditText valor = campo("Ex.: 150,00", true);
        mascaraMoeda(valor);
        if (existente != null) valor.setText(moedaCampo(existente.valor));
        form.addView(valor);
        TextView dicaDesconto = texto("", 12, false, ON_SURFACE_VARIANT);
        form.addView(dicaDesconto);
        Runnable atualizarDica = () -> {
            long pid = idsItens.get(spProduto.getSelectedItemPosition());
            Db.Produto p = pid > 0 ? db.produtoPorId(pid) : null;
            double v = lerNumero(valor);
            if (p == null || p.preco <= 0) { dicaDesconto.setText(""); return; }
            if (v <= 0) {
                dicaDesconto.setText("Preço de tabela: " + brl(p.preco)
                        + ". O valor do contrato pode ser menor (preço de "
                        + "revendedor) — quem manda é o combinado.");
                return;
            }
            double d = (p.preco - v) / p.preco * 100.0;
            dicaDesconto.setText("Tabela " + brl(p.preco) + " × contrato "
                    + brl(v) + (Math.abs(d) < 0.5 ? " — mesmo preço."
                            : d > 0 ? " — " + pct(d) + " abaixo da tabela."
                            : " — " + pct(-d) + " acima da tabela."));
        };
        spProduto.setOnItemSelectedListener(new android.widget.AdapterView
                .OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> pai, View v,
                                       int pos, long id) {
                long pid = idsItens.get(pos);
                Db.Produto p = pid > 0 ? db.produtoPorId(pid) : null;
                if (p != null) {
                    if (titulo.getText().toString().trim().isEmpty())
                        titulo.setText(p.nome);
                    if (lerNumero(valor) <= 0) valor.setText(moedaCampo(p.preco));
                }
                atualizarDica.run();
            }
            public void onNothingSelected(android.widget.AdapterView<?> pai) { }
        });
        valor.addTextChangedListener(simples(t -> atualizarDica.run()));
        atualizarDica.run();

        form.addView(texto("Periodicidade", 13, true, ON_SURFACE_VARIANT));
        final boolean[] semanal = {existente != null
                && "semanal".equals(existente.periodicidade)};
        LinearLayout segPeriodo = segmented(new String[]{"Mensal", "Semanal"},
                semanal[0] ? 1 : 0, i -> { });
        // segmented redesenha a tela ao tocar; aqui só marca a escolha
        for (int i = 0; i < segPeriodo.getChildCount(); i++) {
            final int idx = i;
            segPeriodo.getChildAt(i).setOnClickListener(v -> {
                semanal[0] = idx == 1;
                for (int j = 0; j < segPeriodo.getChildCount(); j++) {
                    TextView t = (TextView) segPeriodo.getChildAt(j);
                    t.setBackground(j == idx ? rounded(Color.WHITE, 999, 0, 0) : null);
                    t.setTextColor(j == idx ? PRIMARY : ON_SURFACE_VARIANT);
                }
            });
        }
        form.addView(segPeriodo);

        form.addView(texto("Vencimento", 13, true, ON_SURFACE_VARIANT));
        LinearLayout linhaVenc = linha();
        EditText diaMes = campo("Dia do mês (1–31)", true);
        diaMes.setInputType(InputType.TYPE_CLASS_NUMBER);
        diaMes.setText(String.valueOf(existente != null
                && !"semanal".equals(existente.periodicidade)
                ? existente.diaVencimento : 10));
        linhaVenc.addView(diaMes, new LinearLayout.LayoutParams(0, -2, 1));
        Spinner spDiaSemana = new Spinner(this);
        spDiaSemana.setMinimumHeight(dp(48));
        String[] diasSemana = {"segunda-feira", "terça-feira", "quarta-feira",
                "quinta-feira", "sexta-feira", "sábado", "domingo"};
        spDiaSemana.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, diasSemana));
        if (existente != null && "semanal".equals(existente.periodicidade))
            spDiaSemana.setSelection(Math.max(0,
                    Math.min(6, existente.diaVencimento - 1)));
        linhaVenc.addView(spDiaSemana, new LinearLayout.LayoutParams(0, -2, 1));
        form.addView(linhaVenc);
        form.addView(texto("Mensal usa o dia do mês; semanal usa o dia da semana.",
                12, false, ON_SURFACE_VARIANT));

        form.addView(texto("Data de início (dd/mm/aaaa) *", 13, true,
                ON_SURFACE_VARIANT));
        EditText inicio = campo(formatarData(Db.hoje()), false);
        inicio.setText(formatarData(existente != null
                ? existente.dataInicio : Db.hoje()));
        form.addView(inicio);
        form.addView(texto("Data de fim (dd/mm/aaaa, vazio = sem fim)", 13, true,
                ON_SURFACE_VARIANT));
        EditText fim = campo("Sem fim", false);
        if (existente != null && Contratos.dataIsoValida(existente.dataFim))
            fim.setText(formatarData(existente.dataFim));
        form.addView(fim);

        form.addView(texto("Reajuste anual % (opcional, ex.: 5)", 13, true,
                ON_SURFACE_VARIANT));
        EditText reajuste = campo("0 = sem reajuste", true);
        if (existente != null && existente.reajustePct > 0)
            reajuste.setText(String.format(Locale.US, "%.1f",
                    existente.reajustePct).replace(".0", ""));
        form.addView(reajuste);

        form.addView(texto("Observações", 13, true, ON_SURFACE_VARIANT));
        EditText obs = campo("Detalhes do combinado…", false);
        if (existente != null) obs.setText(existente.observacoes);
        form.addView(obs);
        if (existente != null)
            form.addView(texto("Editar valor/dia vale para as próximas "
                    + "cobranças; as já geradas não mudam.", 12, false,
                    ON_SURFACE_VARIANT));
        else
            form.addView(texto("Se o início for no passado, as cobranças "
                    + "desde então são geradas (dá pra dar baixa nas já pagas).",
                    12, false, ON_SURFACE_VARIANT));

        TextView erro = erroForm();
        form.addView(erro);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(existente == null ? "Novo contrato" : "Editar contrato")
                .setView(rolagem)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    if (barrarSomenteLeitura()) return;
                    if (clienteSel[0] <= 0) {
                        mostrarErro(erro, "Escolha o cliente do contrato.");
                        selCliente.busca.requestFocus();
                        return;
                    }
                    String tit = titulo.getText().toString().trim();
                    if (tit.isEmpty()) {
                        mostrarErro(erro, "Dê um nome ao contrato "
                                + "(ex.: Manutenção mensal).");
                        titulo.requestFocus();
                        return;
                    }
                    double vContrato = lerNumero(valor);
                    if (vContrato <= 0) {
                        mostrarErro(erro, "Informe o valor combinado.");
                        valor.requestFocus();
                        return;
                    }
                    int dia;
                    if (semanal[0]) {
                        dia = spDiaSemana.getSelectedItemPosition() + 1;
                    } else {
                        try {
                            dia = Integer.parseInt(
                                    diaMes.getText().toString().trim());
                        } catch (Exception e) { dia = 0; }
                        if (dia < 1 || dia > 31) {
                            mostrarErro(erro, "Dia de vencimento entre 1 e 31.");
                            diaMes.requestFocus();
                            return;
                        }
                    }
                    String inicioIso = parseDataBr(inicio.getText().toString().trim());
                    if (inicioIso == null) {
                        mostrarErro(erro, "Data de início no formato dd/mm/aaaa.");
                        inicio.requestFocus();
                        return;
                    }
                    String fimTxt = fim.getText().toString().trim();
                    String fimIso = fimTxt.isEmpty() ? "" : parseDataBr(fimTxt);
                    if (fimIso == null) {
                        mostrarErro(erro, "Data de fim no formato dd/mm/aaaa "
                                + "(ou deixe vazio).");
                        fim.requestFocus();
                        return;
                    }
                    if (!fimIso.isEmpty() && fimIso.compareTo(inicioIso) < 0) {
                        mostrarErro(erro, "A data de fim é antes do início.");
                        fim.requestFocus();
                        return;
                    }
                    double reaj = lerNumero(reajuste);
                    if (reaj < 0 || reaj > 100) {
                        mostrarErro(erro, "Reajuste entre 0% e 100% ao ano.");
                        reajuste.requestFocus();
                        return;
                    }
                    Db.Contrato ct = existente == null
                            ? new Db.Contrato() : existente;
                    ct.clienteId = clienteSel[0];
                    ct.produtoId = idsItens.get(spProduto.getSelectedItemPosition());
                    ct.titulo = tit;
                    ct.tipo = tipos[spTipo.getSelectedItemPosition()];
                    ct.valor = vContrato;
                    ct.periodicidade = semanal[0] ? "semanal" : "mensal";
                    ct.diaVencimento = dia;
                    ct.dataInicio = inicioIso;
                    ct.dataFim = fimIso;
                    ct.reajustePct = reaj;
                    ct.observacoes = obs.getText().toString().trim();
                    if (existente == null) {
                        ct.status = "ativo";
                        ct.id = db.addContrato(ct);
                    } else {
                        db.atualizarContrato(ct);
                    }
                    int n = db.gerarCobrancasContratos(false);
                    aviso("Contrato salvo 🔁"
                            + (n > 0 ? " " + n + (n == 1
                                    ? " cobrança já gerada." : " cobranças já geradas.")
                                    : ""));
                    dlg.dismiss();
                    contratoDetalheId = ct.id;
                    mostrar("contrato_detalhe");
                }));
        dlg.show();
    }

    /** Modelo simples: aviso visível + compartilhar PDF ou texto. */
    private void dialogoModeloContrato(Db.Contrato ct) {
        String textoModelo = textoModeloContrato(ct);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        LinearLayout avisoCard = cardGentil();
        avisoCard.addView(texto("⚠ Modelo simples — não substitui advogado",
                15, true, ON_SECONDARY_CONTAINER));
        avisoCard.addView(texto("Ele deixa o combinado por escrito em linguagem "
                + "simples. Para valores altos ou situação delicada, peça "
                + "revisão de um advogado antes de assinar. Confira os dados "
                + "do cliente na ficha dele antes de enviar.",
                13, false, ON_SECONDARY_CONTAINER));
        form.addView(avisoCard);
        TextView previa = texto(textoModelo, 13, false, ON_SURFACE);
        previa.setTextIsSelectable(true);
        previa.setBackground(rounded(SURFACE, 12, OUTLINE_VARIANT, 1));
        previa.setPadding(dp(12), dp(10), dp(12), dp(10));
        form.addView(previa);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        new AlertDialog.Builder(this)
                .setTitle("Modelo de contrato")
                .setView(rolagem)
                .setPositiveButton("Compartilhar PDF", (d, w) ->
                        compartilharModeloContratoPdf(ct, textoModelo))
                .setNeutralButton("Compartilhar texto", (d, w) ->
                        compartilharTexto(textoModelo, "Modelo de contrato"))
                .setNegativeButton("Fechar", null)
                .show();
    }

    private String textoModeloContrato(Db.Contrato ct) {
        Db.Cliente cl = ct.clienteId > 0 ? db.clientePorId(ct.clienteId) : null;
        String contato = "";
        if (cl != null) {
            if (cl.telefone != null && !cl.telefone.isEmpty()) contato = cl.telefone;
            if (cl.email != null && !cl.email.isEmpty())
                contato = contato.isEmpty() ? cl.email
                        : contato + " • " + cl.email;
        }
        return Contratos.modeloTexto(
                prefs().getString("nome_negocio", "Seu negócio"), "",
                cl == null ? "" : cl.nome,
                cl == null || cl.documento == null ? ""
                        : formatarDocumento(cl.documento),
                cl == null ? "" : cl.endereco, contato,
                ct.titulo, ct.tipo, ct.valor, // valor-base; reajuste é cláusula à parte
                ct.periodicidade, ct.diaVencimento, ct.dataInicio, ct.dataFim,
                ct.reajustePct, ct.observacoes, Db.hoje());
    }

    private void compartilharModeloContratoPdf(Db.Contrato ct, String textoModelo) {
        try {
            File arquivo = gerarModeloContratoPdf(ct, textoModelo);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("application/pdf");
            i.putExtra(Intent.EXTRA_STREAM, BackupProvider.uriPara(arquivo));
            i.putExtra(Intent.EXTRA_SUBJECT, "Contrato simples — " + ct.titulo);
            i.putExtra(Intent.EXTRA_TEXT,
                    "Segue o modelo de contrato simples (não substitui advogado).");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Enviar modelo de contrato"));
        } catch (Exception e) {
            aviso("Não consegui gerar o PDF. Use Compartilhar texto.");
        }
    }

    /** PDF do modelo com PdfDocument nativo, paginando o texto. */
    private File gerarModeloContratoPdf(Db.Contrato ct, String textoModelo)
            throws Exception {
        android.graphics.pdf.PdfDocument doc =
                new android.graphics.pdf.PdfDocument();
        android.graphics.Paint tinta = new android.graphics.Paint();
        tinta.setAntiAlias(true);
        tinta.setColor(ON_SURFACE);
        tinta.setTextSize(13);
        List<String> linhas = new ArrayList<>();
        for (String paragrafo : textoModelo.split("\n")) {
            if (paragrafo.isEmpty()) { linhas.add(""); continue; }
            linhas.addAll(quebrarTexto(paragrafo, 64));
        }
        int porPagina = 42;
        int paginas = Math.max(1, (linhas.size() + porPagina - 1) / porPagina);
        for (int pg = 0; pg < paginas; pg++) {
            android.graphics.pdf.PdfDocument.PageInfo info =
                    new android.graphics.pdf.PdfDocument.PageInfo
                            .Builder(595, 842, pg + 1).create();
            android.graphics.pdf.PdfDocument.Page pagina = doc.startPage(info);
            android.graphics.Canvas c = pagina.getCanvas();
            tinta.setColor(PRIMARY);
            c.drawRect(0, 0, 595, 54, tinta);
            tinta.setColor(Color.WHITE);
            tinta.setTextSize(17);
            tinta.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText("Contrato simples — "
                    + prefs().getString("nome_negocio", "Seu negócio"), 48, 36, tinta);
            tinta.setColor(ON_SURFACE);
            tinta.setTextSize(13);
            tinta.setTypeface(Typeface.DEFAULT);
            float y = 92;
            int ini = pg * porPagina;
            int fimL = Math.min(linhas.size(), ini + porPagina);
            for (int i = ini; i < fimL; i++) {
                String linhaTxt = linhas.get(i);
                boolean tituloLinha = linhaTxt.startsWith("CONTRATO SIMPLES")
                        || linhaTxt.matches("^[1-6]\\) .*");
                tinta.setTypeface(tituloLinha
                        ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                tinta.setColor(linhaTxt.startsWith("⚠")
                        ? SECONDARY : ON_SURFACE);
                if (!linhaTxt.isEmpty()) c.drawText(linhaTxt, 48, y, tinta);
                y += 16;
            }
            tinta.setTypeface(Typeface.DEFAULT);
            tinta.setTextSize(10);
            tinta.setColor(ON_SURFACE_VARIANT);
            c.drawText("Modelo simples do Erpocket — não substitui advogado. "
                    + "Página " + (pg + 1) + "/" + paginas, 48, 812, tinta);
            doc.finishPage(pagina);
        }
        File pasta = new File(getCacheDir(), "backups");
        if (!pasta.exists()) pasta.mkdirs();
        File arquivo = new File(pasta, "contrato-" + ct.id + ".pdf");
        try (FileOutputStream out = new FileOutputStream(arquivo)) {
            doc.writeTo(out);
        }
        doc.close();
        return arquivo;
    }

    // ---------- Fornecedores ----------
    private void telaFornecedores() {
        content.addView(cabecalhoFluxo("Fornecedores", "Quem vende pra você", "contas",
                pill("+ Novo", PRIMARY, Color.WHITE, v -> dialogoFornecedor(null, null))));
        content.addView(botaoLargo("+ Cadastrar fornecedor", PRIMARY, Color.WHITE,
                v -> dialogoFornecedor(null, null)));
        List<Db.Fornecedor> lista = db.fornecedores();
        if (lista.isEmpty())
            content.addView(texto("Nenhum fornecedor ainda. Cadastre para acompanhar suas compras.",
                    14, false, ON_SURFACE_VARIANT));
        for (Db.Fornecedor f : lista) {
            LinearLayout c = card(SURFACE, 16);
            LinearLayout lt = linha();
            lt.addView(textoUmaLinha(f.nome, 16, true, ON_SURFACE),
                    new LinearLayout.LayoutParams(0, -2, 1));
            double aberto = 0;
            for (Db.Lancamento l : db.lancamentos())
                if (!l.pago && l.fornecedorId == f.id) aberto += l.valor;
            if (aberto > 0) lt.addView(texto(brl(aberto) + " a pagar", 13, true, SECONDARY));
            c.addView(lt);
            if (f.contato != null && !f.contato.isEmpty())
                c.addView(texto(f.contato, 13, false, ON_SURFACE_VARIANT));
            if (f.documento != null && !f.documento.isEmpty())
                c.addView(texto("Documento: " + f.documento, 13, false, ON_SURFACE_VARIANT));
            if (f.chavePix != null && !f.chavePix.isEmpty())
                c.addView(texto("Chave Pix: " + f.chavePix, 13, false, PRIMARY));
            c.addView(espaco(6));
            LinearLayout acoes = linha();
            acoes.addView(chip("Editar", false, v -> dialogoFornecedor(f, null)));
            acoes.addView(chip("Excluir", false, v -> { if (barrarSomenteLeitura()) return;
                    new AlertDialog.Builder(this)
                    .setTitle("Excluir " + f.nome + "?")
                    .setMessage("O cadastro sai; compras antigas ficam guardadas sem o nome.")
                    .setPositiveButton("Excluir", (d, w) -> {
                        db.excluirFornecedor(f.id);
                        aviso("Fornecedor excluído.");
                        mostrar("fornecedores");
                    })
                    .setNegativeButton("Cancelar", null)
                    .show(); }));
            c.addView(rolavel(acoes));
            content.addView(c);
        }
    }
    private void dialogoFornecedor(Db.Fornecedor existente, java.util.function.LongConsumer aoSalvar) {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText nome = campo("Nome do fornecedor *", false);
        EditText contato = campo("Contato / WhatsApp (opcional)", false);
        EditText doc = campo("CNPJ ou CPF (opcional)", false);
        doc.setInputType(InputType.TYPE_CLASS_NUMBER);
        mascaraDocumento(doc);
        EditText chavePixForn = campo("Chave Pix do fornecedor (opcional)", false);
        if (existente != null) {
            nome.setText(existente.nome);
            contato.setText(existente.contato);
            doc.setText(formatarDocumento(existente.documento == null ? "" : existente.documento));
            chavePixForn.setText(existente.chavePix);
        }
        form.addView(nome); form.addView(contato); form.addView(doc);
        form.addView(texto("Com a chave salva, pagar vira um toque: o Erpocket "
                + "gera o código com o valor da conta e abre seu banco.",
                12, false, ON_SURFACE_VARIANT));
        form.addView(chavePixForn);
        TextView erroForn = erroForm();
        form.addView(erroForn);
        AlertDialog dlgForn = new AlertDialog.Builder(this)
                .setTitle(existente == null ? "Cadastrar fornecedor" : "Editar fornecedor")
                .setView(form)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlgForn.setOnShowListener(d -> dlgForn.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String n = nome.getText().toString().trim();
                    if (n.isEmpty()) {
                        mostrarErro(erroForn, "Dê um nome ao fornecedor.");
                        nome.requestFocus();
                        return;
                    }
                    String chaveForn = chavePixForn.getText().toString().trim();
                    if (!chaveForn.isEmpty() && erroChavePix(chaveForn) != null) {
                        mostrarErro(erroForn, erroChavePix(chaveForn));
                        chavePixForn.requestFocus();
                        return;
                    }
                    long id;
                    if (existente == null) {
                        id = db.addFornecedor(n, contato.getText().toString().trim(),
                                doc.getText().toString().trim(), chaveForn);
                        aviso("Fornecedor cadastrado! ✓");
                    } else {
                        id = existente.id;
                        db.atualizarFornecedor(id, n, contato.getText().toString().trim(),
                                doc.getText().toString().trim(), chaveForn);
                        aviso("Fornecedor atualizado! ✓");
                    }
                    dlgForn.dismiss();
                    if (aoSalvar != null) aoSalvar.accept(id);
                    else mostrar(telaAtual);
                }));
        dlgForn.show();
    }

    // ---------- Pedidos de marketplace (preparado; importação manual) ----------
    private void telaPedidos() {
        content.addView(cabecalhoFluxo("Pedidos", "Mercado Livre, Shopee e manual",
                "relatorios", null));
        LinearLayout info = cardGentil();
        info.addView(texto("✦  Como está hoje", 15, true, ON_SECONDARY_CONTAINER));
        info.addView(texto("A conexão automática com Mercado Livre e Shopee está preparada "
                + "e chega na próxima fase (você vai autorizar na página do próprio "
                + "marketplace — nunca digite sua senha aqui). Enquanto isso, importe o "
                + "pedido manualmente e faça a tratativa normal por aqui.", 14, false,
                ON_SECONDARY_CONTAINER));
        content.addView(info);
        LinearLayout acoes = linha();
        acoes.addView(chip("+ Novo pedido", false, v -> dialogoPedido(null)));
        acoes.addView(chip("Colar JSON/CSV", false, v -> dialogoColarPedidos()));
        content.addView(rolavel(acoes));
        content.addView(espaco(6));

        List<Db.PedidoMarket> pedidos = db.pedidosMarket();
        if (pedidos.isEmpty())
            content.addView(texto("Nenhum pedido ainda. Cadastre o primeiro no botão acima.",
                    14, false, ON_SURFACE_VARIANT));
        for (Db.PedidoMarket pm : pedidos) {
            LinearLayout c = card(SURFACE, 16);
            LinearLayout lt = linha();
            lt.addView(textoUmaLinha(pm.itemNome, 15, true, ON_SURFACE),
                    new LinearLayout.LayoutParams(0, -2, 1));
            lt.addView(texto(brl(pm.total), 16, true, PRIMARY));
            c.addView(lt);
            c.addView(texto(Marketplace.nomeOrigem(pm.origem) + " • #" + pm.codigo
                    + (pm.clienteNome.isEmpty() ? "" : " • " + pm.clienteNome)
                    + " • " + pm.qtd + " un.", 12, false, ON_SURFACE_VARIANT));
            TextView status = texto(Marketplace.nomeStatus(pm.status), 12, true,
                    "concluido".equals(pm.status) ? PRIMARY
                            : "cancelado".equals(pm.status) ? OUTLINE : SECONDARY);
            status.setBackground(rounded("concluido".equals(pm.status) ? MENTA_CLARA
                    : TERTIARY_CONTAINER, 999, 0, 0));
            status.setPadding(dp(10), dp(5), dp(10), dp(5));
            LinearLayout wrap = linha();
            wrap.setPadding(0, dp(6), 0, 0);
            wrap.addView(status);
            if (pm.taxa > 0)
                wrap.addView(texto("  taxa " + brl(pm.taxa) + " • sobra " + brl(pm.total - pm.taxa),
                        12, false, ON_SURFACE_VARIANT));
            c.addView(wrap);
            c.setForeground(ripple(16));
            c.setOnClickListener(v -> { pedidoDetalheId = pm.id; mostrar("pedido_detalhe"); });
            content.addView(c);
        }
    }

    private void telaPedidoDetalhe() {
        Db.PedidoMarket pm = db.pedidoMarketPorId(pedidoDetalheId);
        if (pm == null) { mostrar("pedidos"); return; }
        content.addView(cabecalhoFluxo("Pedido #" + pm.codigo,
                Marketplace.nomeOrigem(pm.origem) + " • " + Marketplace.nomeStatus(pm.status),
                "pedidos", null));
        LinearLayout resumo = card(SURFACE, 18);
        resumo.addView(texto(pm.itemNome, 17, true, ON_SURFACE));
        for (Db.ItemPedido it : itensDoPedido(pm))
            resumo.addView(texto("• " + it.qtd + "x " + it.nome + " — "
                    + brl(it.preco * it.qtd), 14, false, ON_SURFACE));
        resumo.addView(texto(pm.qtd + " un. • " + brl(pm.total)
                + (pm.taxa > 0 ? " • taxa " + brl(pm.taxa) + " • sobra " + brl(pm.total - pm.taxa) : ""),
                15, false, ON_SURFACE));
        if (!pm.clienteNome.isEmpty())
            resumo.addView(texto("Cliente: " + pm.clienteNome, 14, false, ON_SURFACE));
        resumo.addView(texto("Importado em " + formatarData(pm.data), 13, false, ON_SURFACE_VARIANT));
        int itensVinculados = 0, itensTotal = 0;
        for (Db.ItemPedido it : itensDoPedido(pm)) {
            itensTotal++;
            if (it.produtoId > 0 || db.produtoPorNome(it.nome) != null) itensVinculados++;
        }
        resumo.addView(texto(itensVinculados == itensTotal
                ? "Itens encontrados no catálogo. Ao concluir, o estoque baixa sozinho."
                : itensVinculados > 0
                        ? itensVinculados + " de " + itensTotal + " itens estão no catálogo "
                                + "(só esses baixam estoque ao concluir)."
                        : "Itens fora do catálogo: ao concluir, entra só o dinheiro "
                                + "(sem baixa de estoque). Cadastre com o mesmo nome para baixar.",
                13, false, ON_SURFACE_VARIANT));
        content.addView(resumo);

        String[] fluxo = {"novo", "separando", "enviado", "concluido"};
        int atual = java.util.Arrays.asList(fluxo).indexOf(pm.status);
        if (!"cancelado".equals(pm.status) && atual >= 0 && atual < fluxo.length - 1) {
            String proximo = fluxo[atual + 1];
            String rotulo = "separando".equals(proximo) ? "Começar a separar"
                    : "enviado".equals(proximo) ? "Marcar como enviado"
                    : "Concluir pedido (gera a venda) ✓";
            content.addView(cta(rotulo, v -> {
                if (barrarSomenteLeitura()) return; 
                if ("concluido".equals(proximo)) concluirPedido(pm);
                else {
                    db.atualizarPedidoMarket(pm.id, proximo, pm.clienteId, pm.lancamentoId);
                    mostrar("pedido_detalhe");
                }
            }));
        }
        if (!"concluido".equals(pm.status) && !"cancelado".equals(pm.status)) {
            content.addView(cta("Cobrar com Pix", v -> cobrarComPix(0, pm.id,
                    pm.clienteId, pm.total, "Cobrança Pix — pedido #" + pm.codigo,
                    "Pedido #" + pm.codigo + ": " + pm.itemNome)));
            content.addView(texto("Cliente pagou e você confirmou? O pedido conclui, "
                    + "baixa o estoque e a venda entra no seu dinheiro.",
                    12, false, ON_SURFACE_VARIANT));
        }
        LinearLayout lbEditar = linha();
        lbEditar.addView(pill("✎ Editar pedido", SURFACE, PRIMARY,
                v -> dialogoPedido(pm)));
        View espEd = espaco(0);
        espEd.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        lbEditar.addView(espEd);
        lbEditar.addView(pill("🗑 Excluir", SURFACE, ERROR,
                v -> confirmarExcluirPedido(pm)));
        content.addView(lbEditar);
        if (!"concluido".equals(pm.status) && !"cancelado".equals(pm.status)) {
            LinearLayout lb = linha();
            lb.addView(pill("Cancelar pedido", SURFACE, SECONDARY, v -> {
                if (barrarSomenteLeitura()) return; 
                db.atualizarPedidoMarket(pm.id, "cancelado", pm.clienteId, pm.lancamentoId);
                aviso("Pedido cancelado.");
                mostrar("pedidos");
            }));
            content.addView(lb);
        }
        if ("concluido".equals(pm.status)) {
            LinearLayout ok = card(MENTA_CLARA, 16);
            ok.addView(texto("Pedido concluído ✓ Venda registrada no seu dinheiro.",
                    14, true, ON_PRIMARY_CONTAINER));
            content.addView(ok);
        }
    }

    /** Itens do pedido (JSON v0.5) ou item único dos pedidos antigos. */
    private List<Db.ItemPedido> itensDoPedido(Db.PedidoMarket pm) {
        List<Db.ItemPedido> itens = new ArrayList<>();
        if (pm.itensJson != null && !pm.itensJson.trim().isEmpty()) {
            try {
                JSONArray arr = new JSONArray(pm.itensJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Db.ItemPedido it = new Db.ItemPedido();
                    it.nome = o.optString("nome", "");
                    it.produtoId = o.optLong("produto_id", 0);
                    it.qtd = Math.max(1, o.optInt("qtd", 1));
                    it.preco = o.optDouble("preco", 0);
                    if (!it.nome.isEmpty()) itens.add(it);
                }
            } catch (Exception ignored) { }
        }
        if (itens.isEmpty()) {
            Db.ItemPedido it = new Db.ItemPedido();
            it.nome = pm.itemNome;
            Db.Produto noCatalogo = db.produtoPorNome(pm.itemNome);
            it.produtoId = noCatalogo == null ? 0 : noCatalogo.id;
            it.qtd = Math.max(1, pm.qtd);
            it.preco = pm.qtd > 0 ? pm.total / pm.qtd : pm.total;
            itens.add(it);
        }
        return itens;
    }
    private String itensParaJson(List<Db.ItemPedido> itens) {
        try {
            JSONArray arr = new JSONArray();
            for (Db.ItemPedido it : itens) {
                JSONObject o = new JSONObject();
                o.put("nome", it.nome);
                o.put("produto_id", it.produtoId);
                o.put("qtd", it.qtd);
                o.put("preco", it.preco);
                arr.put(o);
            }
            return arr.toString();
        } catch (Exception e) { return ""; }
    }
    private String resumoItens(List<Db.ItemPedido> itens) {
        StringBuilder sb = new StringBuilder();
        for (Db.ItemPedido it : itens) {
            if (sb.length() > 0) sb.append(" + ");
            sb.append(it.qtd).append("x ").append(it.nome);
        }
        return sb.toString();
    }

    /** Concluir: vincula/cria cliente, gera a venda e baixa o estoque. */
    private void concluirPedido(Db.PedidoMarket pm) {
        if (barrarSomenteLeitura()) return;
        Db.Cliente cliente = pm.clienteId > 0 ? db.clientePorId(pm.clienteId) : null;
        if (cliente == null && pm.clienteNome != null && !pm.clienteNome.trim().isEmpty()) {
            cliente = db.clientePorNome(pm.clienteNome);
            if (cliente == null) {
                long id = db.addCliente(pm.clienteNome.trim(), "", "", "", "");
                cliente = db.clientePorId(id);
            }
        }
        List<Db.ItemPedido> itens = itensDoPedido(pm);
        // item sem vínculo mas com nome igual ao catálogo baixa estoque também
        for (Db.ItemPedido it : itens) {
            if (it.produtoId <= 0) {
                Db.Produto noCatalogo = db.produtoPorNome(it.nome);
                if (noCatalogo != null) it.produtoId = noCatalogo.id;
            }
        }
        String descricao = "Pedido " + Marketplace.nomeOrigem(pm.origem) + " #" + pm.codigo
                + ": " + resumoItens(itens)
                + (cliente == null ? "" : " (" + cliente.nome + ")")
                + (pm.taxa > 0 ? " • taxa marketplace " + brl(pm.taxa)
                        + " já descontada" : "");
        long lancId = db.registrarVendaPedido(cliente == null ? 0 : cliente.id,
                itens, pm.total, pm.taxa, descricao);
        db.atualizarPedidoMarket(pm.id, "concluido",
                cliente == null ? 0 : cliente.id, lancId);
        aviso("Pedido concluído! " + brl(pm.total - pm.taxa) + " no seu dinheiro. 🎉");
        mostrar("pedidos");
    }

    private void confirmarExcluirPedido(Db.PedidoMarket pm) {
        if (barrarSomenteLeitura()) return;
        boolean concluido = "concluido".equals(pm.status);
        new AlertDialog.Builder(this)
                .setTitle("Excluir pedido #" + pm.codigo + "?")
                .setMessage(concluido
                        ? "O pedido some da lista. A venda já registrada no seu "
                          + "dinheiro continua lá. Isso não tem desfazer."
                        : "O pedido será apagado. Isso não tem desfazer.")
                .setPositiveButton("Excluir", (d, w) -> {
                    db.excluirPedidoMarket(pm.id);
                    aviso("Pedido excluído.");
                    mostrar("pedidos");
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /**
     * Cadastro de pedido (novo ou edição): origem, código, cliente com
     * busca/cadastro na hora, vários itens do catálogo ou avulsos,
     * taxa e total calculado na hora. Caminho feliz em poucos toques.
     */
    private void dialogoPedido(Db.PedidoMarket existente) {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto("De onde veio?", 13, true, ON_SURFACE_VARIANT));
        Spinner spOrigem = new Spinner(this);
        spOrigem.setMinimumHeight(dp(48));
        spOrigem.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Manual / WhatsApp", "Mercado Livre", "Shopee"}));
        String[] origens = {Marketplace.MANUAL, Marketplace.ML, Marketplace.SHOPEE};
        if (existente != null) {
            for (int i = 0; i < origens.length; i++)
                if (origens[i].equals(existente.origem)) spOrigem.setSelection(i);
        }
        form.addView(spOrigem);
        EditText codigo = campo("Código do pedido (marketplace) — manual pode deixar vazio", false);
        if (existente != null) codigo.setText(existente.codigo);
        form.addView(codigo);
        form.addView(texto("Cliente", 13, true, ON_SURFACE_VARIANT));
        final long[] clientePedido = {existente == null ? 0 : existente.clienteId};
        final String[] nomeClientePedido = {existente == null ? "" : existente.clienteNome};
        SeletorCliente selPedido = montarSeletorCliente(clientePedido[0], id -> {
            clientePedido[0] = id;
            Db.Cliente cl = id > 0 ? db.clientePorId(id) : null;
            nomeClientePedido[0] = cl == null ? "" : cl.nome;
        });
        if (existente != null && existente.clienteId <= 0
                && existente.clienteNome != null && !existente.clienteNome.isEmpty()) {
            selPedido.programatico = true;
            selPedido.busca.setText(existente.clienteNome);
            selPedido.programatico = false;
        }
        form.addView(selPedido.view);

        form.addView(texto("Itens do pedido", 13, true, ON_SURFACE_VARIANT));
        LinearLayout listaItens = new LinearLayout(this);
        listaItens.setOrientation(LinearLayout.VERTICAL);
        form.addView(listaItens);
        final List<Db.ItemPedido> itens = existente == null
                ? new ArrayList<>() : itensDoPedido(existente);
        TextView totalTxt = texto("", 16, true, PRIMARY);
        EditText taxa = campo("Taxa do marketplace (R$, opcional)", true);
        mascaraMoeda(taxa);
        if (existente != null) taxa.setText(moedaCampo(existente.taxa));
        Runnable[] atualizar = new Runnable[1];
        atualizar[0] = () -> {
            listaItens.removeAllViews();
            double total = 0;
            for (int i = 0; i < itens.size(); i++) {
                final int idx = i;
                Db.ItemPedido it = itens.get(i);
                total += it.preco * it.qtd;
                LinearLayout linhaItem = linha();
                linhaItem.setBackground(rounded(SURFACE, 12, OUTLINE_VARIANT, 1));
                linhaItem.setPadding(dp(12), dp(8), dp(8), dp(8));
                LinearLayout.LayoutParams lpItem = new LinearLayout.LayoutParams(-1, -2);
                lpItem.setMargins(0, dp(3), 0, dp(3));
                linhaItem.setLayoutParams(lpItem);
                linhaItem.addView(textoUmaLinha(it.nome, 14, true, ON_SURFACE),
                        new LinearLayout.LayoutParams(0, -2, 1));
                linhaItem.addView(pill("−", SURFACE, PRIMARY, v -> {
                    if (it.qtd > 1) it.qtd--; else itens.remove(idx);
                    atualizar[0].run();
                }));
                TextView qtdTxt = texto(String.valueOf(it.qtd), 15, true, ON_SURFACE);
                qtdTxt.setGravity(Gravity.CENTER);
                qtdTxt.setPadding(dp(10), 0, dp(10), 0);
                linhaItem.addView(qtdTxt);
                linhaItem.addView(pill("+", SURFACE, PRIMARY, v -> {
                    it.qtd++;
                    atualizar[0].run();
                }));
                EditText precoItem = campo("0,00", true);
                mascaraMoeda(precoItem);
                precoItem.setText(moedaCampo(it.preco));
                precoItem.setLayoutParams(new LinearLayout.LayoutParams(dp(96), -2));
                precoItem.addTextChangedListener(simples(t -> {
                    it.preco = parseNum(t);
                    double tot = 0;
                    for (Db.ItemPedido x : itens) tot += x.preco * x.qtd;
                    totalTxt.setText("Total: " + brl(tot)
                            + (lerNumero(taxa) > 0
                                    ? "  •  sobra " + brl(tot - lerNumero(taxa)) : ""));
                }));
                linhaItem.addView(precoItem);
                linhaItem.addView(pill("✕", SURFACE, ERROR, v -> {
                    itens.remove(idx);
                    atualizar[0].run();
                }));
                listaItens.addView(linhaItem);
            }
            if (itens.isEmpty())
                listaItens.addView(texto("Nenhum item ainda. Adicione do catálogo "
                        + "ou um item avulso 👇", 13, false, ON_SURFACE_VARIANT));
            double tot = 0;
            for (Db.ItemPedido x : itens) tot += x.preco * x.qtd;
            totalTxt.setText("Total: " + brl(tot)
                    + (lerNumero(taxa) > 0 ? "  •  sobra " + brl(tot - lerNumero(taxa)) : ""));
        };
        LinearLayout lbAdd = linha();
        lbAdd.addView(pill("＋ Item do catálogo", SURFACE, PRIMARY, v -> {
            List<Db.Produto> catalogo = db.produtosAtivos();
            if (catalogo.isEmpty()) {
                aviso("Catálogo vazio. Cadastre um item ou use item avulso.");
                return;
            }
            String[] nomes = new String[catalogo.size()];
            for (int i = 0; i < catalogo.size(); i++)
                nomes[i] = catalogo.get(i).nome + " — " + brl(catalogo.get(i).preco);
            new AlertDialog.Builder(this)
                    .setTitle("Adicionar do catálogo")
                    .setItems(nomes, (d, qual) -> {
                        Db.Produto prod = catalogo.get(qual);
                        for (Db.ItemPedido it : itens) {
                            if (it.produtoId == prod.id) {
                                it.qtd++;
                                atualizar[0].run();
                                return;
                            }
                        }
                        Db.ItemPedido it = new Db.ItemPedido();
                        it.produtoId = prod.id;
                        it.nome = prod.nome;
                        it.qtd = 1;
                        it.preco = prod.preco;
                        itens.add(it);
                        atualizar[0].run();
                    })
                    .show();
        }));
        View espAdd = espaco(0);
        espAdd.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        lbAdd.addView(espAdd);
        lbAdd.addView(pill("＋ Item avulso", SURFACE, PRIMARY, v -> {
            LinearLayout formAvulso = new LinearLayout(this);
            formAvulso.setOrientation(LinearLayout.VERTICAL);
            formAvulso.setPadding(dp(20), dp(8), dp(20), 0);
            EditText nomeAvulso = campo("Nome do item *", false);
            EditText precoAvulso = campo("Preço (R$) *", true);
            mascaraMoeda(precoAvulso);
            formAvulso.addView(nomeAvulso);
            formAvulso.addView(precoAvulso);
            TextView erroAvulso = erroForm();
            formAvulso.addView(erroAvulso);
            AlertDialog dlgAvulso = new AlertDialog.Builder(this)
                    .setTitle("Item avulso")
                    .setView(formAvulso)
                    .setPositiveButton("Adicionar", null)
                    .setNegativeButton("Cancelar", null)
                    .create();
            dlgAvulso.setOnShowListener(d -> dlgAvulso
                    .getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(vv -> {
                        String n = nomeAvulso.getText().toString().trim();
                        double pr = lerNumero(precoAvulso);
                        if (n.isEmpty() || pr <= 0) {
                            mostrarErro(erroAvulso, "Informe nome e preço do item.");
                            return;
                        }
                        Db.ItemPedido it = new Db.ItemPedido();
                        it.nome = n;
                        it.qtd = 1;
                        it.preco = pr;
                        Db.Produto noCatalogo = db.produtoPorNome(n);
                        it.produtoId = noCatalogo == null ? 0 : noCatalogo.id;
                        itens.add(it);
                        atualizar[0].run();
                        dlgAvulso.dismiss();
                    }));
            dlgAvulso.show();
        }));
        form.addView(lbAdd);
        form.addView(texto("Taxa (se houver)", 13, true, ON_SURFACE_VARIANT));
        form.addView(taxa);
        taxa.addTextChangedListener(simples(t -> atualizar[0].run()));
        form.addView(totalTxt);
        String[] statusOpcoes = {"novo", "separando", "enviado"};
        Spinner spStatus = null;
        if (existente == null || (!"concluido".equals(existente.status)
                && !"cancelado".equals(existente.status))) {
            form.addView(texto("Situação", 13, true, ON_SURFACE_VARIANT));
            spStatus = new Spinner(this);
            spStatus.setAdapter(new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_dropdown_item,
                    new String[]{"Novo", "Separando", "Enviado"}));
            if (existente != null)
                for (int i = 0; i < statusOpcoes.length; i++)
                    if (statusOpcoes[i].equals(existente.status)) spStatus.setSelection(i);
            form.addView(spStatus);
        } else {
            form.addView(texto("Pedido " + Marketplace.nomeStatus(existente.status)
                    + ": editar aqui não muda a venda já registrada.",
                    13, false, SECONDARY));
        }
        final Spinner spStatusFinal = spStatus;
        TextView erro = erroForm();
        form.addView(erro);
        atualizar[0].run();
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(existente == null ? "Novo pedido" : "Editar pedido")
                .setView(rolagem)
                .setPositiveButton(existente == null ? "Salvar pedido" : "Salvar alterações", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String origem = origens[spOrigem.getSelectedItemPosition()];
                    String cod = codigo.getText().toString().trim();
                    if (itens.isEmpty()) {
                        mostrarErro(erro, "Adicione pelo menos um item ao pedido.");
                        return;
                    }
                    double total = 0;
                    int qtdTotal = 0;
                    for (Db.ItemPedido it : itens) {
                        if (it.preco <= 0) {
                            mostrarErro(erro, "O item \"" + it.nome
                                    + "\" está sem preço. Informe o preço dele.");
                            return;
                        }
                        total += it.preco * it.qtd;
                        qtdTotal += it.qtd;
                    }
                    if (cod.isEmpty()) {
                        if (!Marketplace.MANUAL.equals(origem)) {
                            mostrarErro(erro, "Informe o código do pedido do marketplace.");
                            codigo.requestFocus();
                            return;
                        }
                        cod = "MAN-" + System.currentTimeMillis() % 1000000;
                    }
                    long idExceto = existente == null ? -1 : existente.id;
                    if (db.pedidoMarketExisteOutro(origem, cod, idExceto)) {
                        mostrarErro(erro, "Já existe um pedido com esse código. "
                                + "Confira se não é repetido.");
                        return;
                    }
                    String nomeCliente = clientePedido[0] > 0
                            ? nomeClientePedido[0]
                            : selPedido.busca.getText().toString().trim();
                    try {
                        Db.PedidoMarket pm = existente == null
                                ? new Db.PedidoMarket() : existente;
                        pm.origem = origem;
                        pm.codigo = cod;
                        pm.clienteId = clientePedido[0];
                        pm.clienteNome = nomeCliente;
                        pm.itemNome = resumoItens(itens);
                        pm.itensJson = itensParaJson(itens);
                        pm.qtd = qtdTotal;
                        pm.total = total;
                        pm.taxa = lerNumero(taxa);
                        if (spStatusFinal != null)
                            pm.status = statusOpcoes[spStatusFinal.getSelectedItemPosition()];
                        if (existente == null) {
                            pm.data = Db.hoje();
                            long id = db.addPedidoMarket(pm);
                            if (id <= 0) throw new IllegalStateException("insert");
                            aviso("Pedido salvo! 📦");
                            dlg.dismiss();
                            mostrar("pedidos");
                        } else {
                            db.atualizarPedidoMarketCompleto(pm);
                            aviso("Pedido atualizado! ✓");
                            dlg.dismiss();
                            mostrar("pedido_detalhe");
                        }
                    } catch (Exception e) {
                        mostrarErro(erro, "Não consegui salvar o pedido. Tente de novo.");
                    }
                }));
        dlg.show();
    }

    private void dialogoColarPedidos() {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        form.addView(texto("Cole um JSON ou linhas no formato:\n"
                + "codigo;cliente;item;qtd;total;taxa", 13, false, ON_SURFACE_VARIANT));
        Spinner spOrigem = new Spinner(this);
        spOrigem.setMinimumHeight(dp(48));
        spOrigem.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Mercado Livre", "Shopee", "Manual"}));
        form.addView(spOrigem);
        EditText colado = campo("Cole aqui…", false);
        colado.setMinLines(4);
        colado.setGravity(Gravity.TOP);
        form.addView(colado);
        TextView erroColar = erroForm();
        form.addView(erroColar);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        AlertDialog dlgColar = new AlertDialog.Builder(this)
                .setTitle("Colar pedidos")
                .setView(rolagem)
                .setPositiveButton("Importar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlgColar.setOnShowListener(d -> dlgColar.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String origem = spOrigem.getSelectedItemPosition() == 0 ? Marketplace.ML
                            : spOrigem.getSelectedItemPosition() == 1 ? Marketplace.SHOPEE
                            : Marketplace.MANUAL;
                    try {
                        List<Db.PedidoMarket> lista = Marketplace.lerColado(
                                colado.getText().toString(), origem);
                        int novos = 0, repetidos = 0;
                        for (Db.PedidoMarket pm : lista) {
                            if (db.pedidoMarketExiste(pm.origem, pm.codigo)) repetidos++;
                            else { db.addPedidoMarket(pm); novos++; }
                        }
                        aviso(novos + " pedido(s) importado(s)"
                                + (repetidos > 0 ? ", " + repetidos + " já existia(m)" : "") + ".");
                        dlgColar.dismiss();
                        mostrar("pedidos");
                    } catch (IllegalArgumentException e) {
                        mostrarErro(erroColar, e.getMessage());
                    }
                }));
        dlgColar.show();
    }

    // ---------- Conta e plano (v0.8) ----------
    private boolean barrarSomenteLeitura() {
        if (conta.podeEditarAgora()) return false;
        Conta.Plano p = conta.planoCache();
        String motivo = p == null || p.semPlano
                ? "Sua conta ainda não tem um plano ativo aprovado."
                : p.vencido()
                ? "Seu " + p.nomeBonito() + " venceu em "
                        + Conta.dataBonita(p.fim) + "."
                : "Seu plano está em modo somente leitura no momento.";
        new AlertDialog.Builder(this)
                .setTitle("Somente leitura por enquanto")
                .setMessage(motivo + "\n\nVocê continua vendo tudo e pode "
                        + "exportar seu backup — nada se perde. Para voltar a "
                        + "lançar, vender e editar, renove ou assine falando "
                        + "com a gente.")
                .setPositiveButton("Falar no WhatsApp", (d, w) -> contatoWhatsApp(
                        "Olá! Quero renovar/assinar o Erpocket. Meu e-mail: "
                                + conta.email()))
                .setNegativeButton("Agora não", null)
                .show();
        return true;
    }

    /** Confirmação simples antes de qualquer baixa de 1 toque. */
    private void confirmarBaixa(String titulo, String mensagem, Runnable aoConfirmar) {
        if (barrarSomenteLeitura()) return;
        new AlertDialog.Builder(this)
                .setTitle(titulo)
                .setMessage(mensagem)
                .setPositiveButton("Sim, dar baixa ✓", (d, w) -> {
                    if (barrarSomenteLeitura()) return;
                    aoConfirmar.run();
                })
                .setNegativeButton("Agora não", null)
                .show();
    }

    private View bannerSomenteLeitura() {
        Conta.Plano p = conta.planoCache();
        LinearLayout b = cardGentil();
        String titulo = p != null && p.vencido()
                ? "Seu acesso venceu — modo somente leitura"
                : "Modo somente leitura";
        b.addView(texto("✦  " + titulo, 15, true, ON_SECONDARY_CONTAINER));
        b.addView(texto("Você vê tudo e pode exportar o backup em "
                + "Configurações. Para lançar e editar de novo, renove "
                + "ou assine — seus dados continuam aqui, intactos.",
                13, false, ON_SECONDARY_CONTAINER));
        LinearLayout lb = linha();
        lb.addView(pill("Renovar / assinar", PRIMARY, Color.WHITE,
                v -> contatoWhatsApp("Olá! Quero renovar/assinar o Erpocket. "
                        + "Meu e-mail: " + conta.email())));
        b.addView(espaco(6));
        b.addView(lb);
        return b;
    }

    private void contatoWhatsApp(String mensagem) {
        try {
            String url = "https://wa.me/" + Conta.WHATSAPP_CONTATO + "?text="
                    + Uri.encode(mensagem);
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            aviso("WhatsApp não abriu. Chame no e-mail: " + Conta.EMAIL_CONTATO);
        }
    }

    private void contatoEmail(String assunto) {
        try {
            Intent i = new Intent(Intent.ACTION_SENDTO,
                    Uri.parse("mailto:" + Conta.EMAIL_CONTATO));
            i.putExtra(Intent.EXTRA_SUBJECT, assunto);
            startActivity(i);
        } catch (Exception e) {
            aviso("Escreva para " + Conta.EMAIL_CONTATO);
        }
    }

    /** Revalida plano em segundo plano; offline mantém o cache. */
    private void revalidarPlanoSilencioso() {
        conta.revalidar(new Conta.Callback() {
            public void ok(Conta.Plano p) {
                gerarCobrancasContratosAoAbrir(); // plano renovado: gera o período
                // plano confirmado: sincroniza em silêncio (v0.9)
                if (sync.ligado() && !conta.deveTrocarSenha())
                    sync.sincronizar(false, new Sync.Callback() {
                        public void ok(String resumo) {
                            if ("relatorios".equals(telaAtual)
                                    || "config".equals(telaAtual))
                                mostrar(telaAtual);
                        }
                        public void erro(String m) { /* estado fica em Configurações */ }
                    });
                // só redesenha telas de leitura; nunca no meio de um formulário
                if ("relatorios".equals(telaAtual) || "config".equals(telaAtual))
                    mostrar(telaAtual);
            }
            public void erro(String m) {
                if (m.contains("sessão expirou")) mostrar("acesso");
                // sem internet: segue com o cache, sem punir ninguém
            }
        });
    }

    private EditText campoSenha(String dica) {
        EditText e = campo(dica, false);
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    private void telaAcesso() {
        content.addView(espaco(24));
        TextView logo = texto("▦", 34, true, Color.WHITE);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(rounded(PRIMARY, 20, 0, 0));
        LinearLayout.LayoutParams lpLogo = new LinearLayout.LayoutParams(dp(72), dp(72));
        lpLogo.gravity = Gravity.CENTER_HORIZONTAL;
        logo.setLayoutParams(lpLogo);
        content.addView(logo);
        TextView titulo = texto("ERPOCKET", 26, true, ON_SURFACE);
        titulo.setGravity(Gravity.CENTER);
        content.addView(espaco(10));
        content.addView(titulo);
        TextView sub = texto("Quanto sobrou pra você este mês?", 15, false,
                ON_SURFACE_VARIANT);
        sub.setGravity(Gravity.CENTER);
        content.addView(sub);
        content.addView(espaco(18));

        LinearLayout form = card(SURFACE, 20);
        form.addView(texto("Entrar na sua conta", 18, true, ON_SURFACE));
        form.addView(texto("O acesso é só para aprovados. Use o e-mail e a "
                + "senha que você recebeu na aprovação.", 13, false,
                ON_SURFACE_VARIANT));
        EditText email = campo("Seu e-mail", false);
        email.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setText(conta.email());
        EditText senha = campoSenha("Sua senha");
        TextView erro = erroForm();
        form.addView(espaco(8));
        form.addView(email);
        form.addView(senha);
        form.addView(erro);
        TextView btnEntrar = cta("Entrar", null);
        btnEntrar.setOnClickListener(v -> {
            String em = email.getText().toString().trim();
            String se = senha.getText().toString();
            if (!emailValido(em)) {
                mostrarErro(erro, "Confira o e-mail — parece incompleto.");
                return;
            }
            if (se.isEmpty()) {
                mostrarErro(erro, "Digite sua senha (a temporária, no primeiro acesso).");
                return;
            }
            erro.setVisibility(View.GONE);
            btnEntrar.setText("Entrando…");
            btnEntrar.setEnabled(false);
            conta.entrar(em, se, new Conta.Callback() {
                public void ok(Conta.Plano p) {
                    pilha.clear();
                    if (p.deveTrocarSenha) mostrar("trocar_senha");
                    else {
                        gerarCobrancasContratosAoAbrir();
                        mostrar("relatorios");
                        if (p.semPlano) aviso("Conta sem plano ativo — "
                                + "modo somente leitura.");
                    }
                }
                public void erro(String m) {
                    btnEntrar.setText("Entrar");
                    btnEntrar.setEnabled(true);
                    mostrarErro(erro, m);
                }
            });
        });
        form.addView(btnEntrar);
        TextView esqueci = texto("Esqueci minha senha", 14, true, PRIMARY);
        esqueci.setGravity(Gravity.CENTER);
        esqueci.setMinHeight(dp(48));
        esqueci.setPadding(0, dp(12), 0, dp(4));
        esqueci.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Esqueci minha senha")
                .setMessage("Por enquanto a recuperação é com a gente: "
                        + "chame no WhatsApp ou e-mail que geramos uma nova "
                        + "senha temporária pra você. A recuperação automática "
                        + "por e-mail chega numa próxima fase.")
                .setPositiveButton("WhatsApp", (d, w) -> contatoWhatsApp(
                        "Olá! Esqueci minha senha do Erpocket. Meu e-mail: "
                                + email.getText().toString().trim()))
                .setNeutralButton("E-mail", (d, w) ->
                        contatoEmail("Erpocket — esqueci minha senha"))
                .setNegativeButton("Fechar", null)
                .show());
        form.addView(esqueci);
        content.addView(form);

        LinearLayout pedir = cardGentil();
        pedir.addView(texto("✦  Ainda não tem acesso?", 15, true,
                ON_SECONDARY_CONTAINER));
        pedir.addView(texto("O Erpocket está em acesso antecipado para "
                + "autônomos e MEI selecionados — 12 meses grátis para "
                + "quem for aprovado. Peça o seu:", 13, false,
                ON_SECONDARY_CONTAINER));
        pedir.addView(espaco(8));
        LinearLayout lb = linha();
        lb.addView(pill("Pedir no WhatsApp", PRIMARY, Color.WHITE,
                v -> contatoWhatsApp("Olá! Quero pedir acesso antecipado "
                        + "ao Erpocket.")));
        View esp = espaco(0);
        esp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        lb.addView(esp);
        lb.addView(pill("Pedir por e-mail", SURFACE, PRIMARY,
                v -> contatoEmail("Erpocket — quero testar")));
        pedir.addView(lb);
        content.addView(pedir);

        content.addView(texto("Seus dados do negócio ficam neste aparelho. "
                + "A internet aqui é só para confirmar sua conta e plano.",
                12, false, ON_SURFACE_VARIANT));
    }

    private void telaTrocarSenha() {
        content.addView(espaco(16));
        content.addView(texto("Primeiro acesso 🔐", 24, true, ON_SURFACE));
        content.addView(texto("Você entrou com a senha temporária. Crie "
                + "agora a sua senha definitiva, diferente da temporária — "
                + "é ela que vale daqui pra frente.", 14, false, ON_SURFACE_VARIANT));
        content.addView(espaco(12));
        LinearLayout form = card(SURFACE, 20);
        EditText nova = campoSenha("Nova senha (8+ caracteres, letras e números)");
        EditText confirma = campoSenha("Repita a nova senha");
        TextView erro = erroForm();
        form.addView(nova);
        form.addView(confirma);
        form.addView(erro);
        TextView btn = cta("Salvar minha senha", null);
        btn.setOnClickListener(v -> {
            String n = nova.getText().toString();
            String c = confirma.getText().toString();
            if (n.length() < 8 || !n.matches(".*[A-Za-z].*")
                    || !n.matches(".*[0-9].*")) {
                mostrarErro(erro, "Use pelo menos 8 caracteres, com "
                        + "letras e números.");
                return;
            }
            if (!n.equals(c)) {
                mostrarErro(erro, "As duas senhas não são iguais. Confira.");
                return;
            }
            erro.setVisibility(View.GONE);
            btn.setText("Salvando…");
            btn.setEnabled(false);
            conta.trocarSenha(n, new Conta.Callback() {
                public void ok(Conta.Plano p) {
                    aviso("Senha criada! Bem-vindo(a) ao Erpocket ✓");
                    pilha.clear();
                    gerarCobrancasContratosAoAbrir();
                    mostrar("relatorios");
                }
                public void erro(String m) {
                    btn.setText("Salvar minha senha");
                    btn.setEnabled(true);
                    mostrarErro(erro, m);
                }
            });
        });
        form.addView(btn);
        content.addView(form);
        content.addView(texto("Conta: " + conta.email(), 13, false,
                ON_SURFACE_VARIANT));
    }

    /** Card "Minha conta" nas Configurações: plano + contagem. */
    private void adicionarCardConta() {
        content.addView(texto("Minha conta", 17, true, ON_SURFACE));
        LinearLayout card = card(SURFACE, 18);
        Conta.Plano p = conta.planoCache();
        card.addView(texto(conta.email(), 15, true, ON_SURFACE));
        if (p == null) {
            card.addView(texto("Plano ainda não confirmado neste aparelho. "
                    + "Toque em atualizar com internet.", 14, false,
                    ON_SURFACE_VARIANT));
        } else if (p.semPlano) {
            card.addView(texto("Sem plano ativo — modo somente leitura. "
                    + "Você vê tudo e exporta o backup; para lançar, "
                    + "fale com a gente.", 14, false, SECONDARY));
        } else {
            Integer dias = p.diasRestantes();
            String linha1 = p.nomeBonito()
                    + (p.vencido() ? " — vencido" : "");
            card.addView(texto(linha1, 16, true,
                    p.vencido() ? SECONDARY : PRIMARY));
            if (dias == null) {
                card.addView(texto("Sem vencimento. Obrigado por estar "
                        + "com a gente! 💚", 14, false, ON_SURFACE_VARIANT));
            } else if (p.vencido()) {
                card.addView(texto("Venceu em " + Conta.dataBonita(p.fim)
                        + ". Seus dados seguem aqui: consulte e exporte "
                        + "o backup quando quiser.", 14, false,
                        ON_SURFACE_VARIANT));
            } else {
                card.addView(texto("Faltam " + dias + (dias == 1 ? " dia" : " dias")
                        + " • vence em " + Conta.dataBonita(p.fim)
                        + (dias <= 30 ? "\nRenove com calma pra não travar "
                                + "no meio do mês." : ""),
                        14, false, ON_SURFACE_VARIANT));
            }
            if (!p.inicio.isEmpty())
                card.addView(texto("Desde " + Conta.dataBonita(p.inicio),
                        12, false, ON_SURFACE_VARIANT));
        }
        card.addView(espaco(8));
        LinearLayout lb = linha();
        lb.addView(pill("Atualizar plano", SURFACE, PRIMARY, v -> {
            aviso("Conferindo seu plano…");
            conta.revalidar(new Conta.Callback() {
                public void ok(Conta.Plano novo) {
                    aviso("Plano atualizado ✓");
                    mostrar("config");
                }
                public void erro(String m) { aviso(m); }
            });
        }));
        View esp = espaco(0);
        esp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        lb.addView(esp);
        lb.addView(pill("Renovar / assinar", PRIMARY, Color.WHITE,
                v -> contatoWhatsApp("Olá! Quero renovar/assinar o "
                        + "Erpocket. Meu e-mail: " + conta.email())));
        card.addView(lb);
        card.addView(espaco(4));
        LinearLayout lb2 = linha();
        lb2.addView(pill("Bloquear", SURFACE, ON_SURFACE_VARIANT, v -> {
            conta.bloquear();
            pilha.clear();
            mostrar("acesso");
        }));
        View esp2 = espaco(0);
        esp2.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        lb2.addView(esp2);
        lb2.addView(pill("Sair da conta", SURFACE, ERROR, v ->
                new AlertDialog.Builder(this)
                        .setTitle("Sair da conta?")
                        .setMessage("Você precisará entrar de novo com "
                                + "e-mail e senha. Seus dados neste "
                                + "aparelho continuam aqui.")
                        .setPositiveButton("Sair", (d, w) -> {
                            conta.sair();
                            pilha.clear();
                            mostrar("acesso");
                        })
                        .setNegativeButton("Cancelar", null)
                        .show()));
        card.addView(lb2);
        content.addView(card);
        content.addView(espaco(8));
    }



    // ---------- atualização do app + config remota (v0.9) ----------
    private void verificarAtualizacaoSilencioso() {
        long ultimo = prefs().getLong("update_verificado_ms", 0);
        if (System.currentTimeMillis() - ultimo < 12L * 60 * 60 * 1000) return;
        new Atualizacao(this).verificar(new Atualizacao.Callback() {
            public void ok(Atualizacao.Info info) {
                if ((info.temNova || info.obrigatoria)
                        && "relatorios".equals(telaAtual))
                    mostrar("relatorios");
            }
            public void erro(String m) { /* silencioso */ }
        });
    }

    private View bannerAtualizacao() {
        String versao = prefs().getString("update_versao", "");
        String url = prefs().getString("update_url", "");
        boolean obrigatoria = prefs().getBoolean("update_obrigatoria", false);
        String mensagem = new Atualizacao(this).mensagemRemota();
        boolean temNova = !versao.isEmpty()
                && Atualizacao.compararVersoes(versao, Atualizacao.versaoInstalada(this)) > 0;
        if (!temNova && !obrigatoria && mensagem.isEmpty()) return null;
        LinearLayout card = cardGentil();
        if (temNova || obrigatoria) {
            card.addView(texto("✦  Atualização disponível: v" + versao,
                    15, true, ON_SECONDARY_CONTAINER));
            card.addView(texto(obrigatoria
                    ? "Esta versão ficou antiga e precisa atualizar para "
                            + "continuar sincronizando com segurança. "
                            + "Seus dados ficam no aparelho."
                    : "Novidades e correções, sem perder nada: seus dados "
                            + "continuam aqui. Um toque baixa e o Android "
                            + "pede sua confirmação para instalar.",
                    14, false, ON_SECONDARY_CONTAINER));
            card.addView(espaco(8));
            card.addView(botaoLargo("Baixar e atualizar", PRIMARY, Color.WHITE,
                    v -> baixarAtualizacao(url)));
        }
        if (!mensagem.isEmpty())
            card.addView(texto(mensagem, 14, false, ON_SECONDARY_CONTAINER));
        return card;
    }

    private void baixarAtualizacao(String url) {
        if (url == null || url.isEmpty()) {
            aviso("Link da atualização indisponível agora. Tente em "
                    + "Configurações → Verificar atualização.");
            return;
        }
        aviso("Baixando atualização…");
        new Atualizacao(this).baixarEInstalar(url, new Atualizacao.Callback() {
            public void ok(Atualizacao.Info info) {
                aviso("Confirme a instalação na tela do Android ✓");
            }
            public void erro(String m) { aviso(m); }
        });
    }

    private void verificarAtualizacaoManual() {
        aviso("Verificando atualização…");
        new Atualizacao(this).verificar(new Atualizacao.Callback() {
            public void ok(Atualizacao.Info info) {
                if (info.temNova || info.obrigatoria) {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("Atualização v" + info.versaoAtual + " disponível")
                            .setMessage("Você está na v" + Atualizacao.versaoInstalada(MainActivity.this)
                                    + ". Baixar agora? Seus dados continuam "
                                    + "no aparelho; o Android pede sua "
                                    + "confirmação para instalar.")
                            .setPositiveButton("Baixar e atualizar",
                                    (d, w) -> baixarAtualizacao(info.urlApk))
                            .setNegativeButton("Agora não", null)
                            .show();
                } else {
                    aviso("Você já está na versão mais recente (v"
                            + Atualizacao.versaoInstalada(MainActivity.this) + ") ✓");
                }
                if ("config".equals(telaAtual)) mostrar("config");
            }
            public void erro(String m) { aviso(m); }
        });
    }

    /** Card "Nuvem e backup" (v0.9): sync configurável + backups. */
    private void adicionarCardNuvem() {
        content.addView(texto("Nuvem e backup", 17, true, ON_SURFACE));
        LinearLayout card = card(SURFACE, 18);
        card.addView(texto("Seus dados guardados na sua conta e no aparelho. "
                + "Se trocar de celular, entra com seu e-mail e baixa tudo. "
                + "Se o servidor cair, o app segue funcionando offline e "
                + "sincroniza depois — nada se perde.",
                14, false, ON_SURFACE_VARIANT));
        card.addView(texto(sync.estadoBonito(), 14, true, PRIMARY));
        CheckBox cbSync = new CheckBox(this);
        cbSync.setMinimumHeight(dp(48));
        cbSync.setText("Sincronizar com a nuvem");
        cbSync.setTextSize(15);
        cbSync.setChecked(sync.ligado());
        cbSync.setOnCheckedChangeListener((b, marcado) -> {
            sync.ligar(marcado);
            if (marcado) sincronizarAgora();
            else mostrar("config");
        });
        card.addView(cbSync);
        CheckBox cbWifi = new CheckBox(this);
        cbWifi.setMinimumHeight(dp(48));
        cbWifi.setText("Só no Wi-Fi (economizar dados móveis)");
        cbWifi.setTextSize(15);
        cbWifi.setChecked(sync.wifiApenas());
        cbWifi.setOnCheckedChangeListener((b, marcado) -> sync.wifiApenas(marcado));
        card.addView(cbWifi);
        card.addView(espaco(4));
        LinearLayout lb = linha();
        lb.addView(pill("Sincronizar agora", PRIMARY, Color.WHITE,
                v -> sincronizarAgora()));
        View esp = espaco(0);
        esp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        lb.addView(esp);
        lb.addView(pill("Backup na nuvem", SURFACE, PRIMARY, v -> {
            if (barrarSomenteLeitura()) return;
            aviso("Enviando backup pra nuvem…");
            new Thread(() -> {
                try {
                    sync.backupNuvemAgora();
                    runOnUiThread(() -> aviso("Backup na nuvem guardado ✓"));
                } catch (Exception e) {
                    runOnUiThread(() -> aviso(e instanceof IllegalStateException
                            ? e.getMessage()
                            : "Não consegui enviar o backup "
                            + "agora. Confira a internet e tente de novo."));
                }
            }).start();
        }));
        card.addView(lb);
        card.addView(espaco(4));
        LinearLayout lb2 = linha();
        lb2.addView(pill("Restaurar da nuvem", SURFACE, PRIMARY,
                v -> restaurarDaNuvem()));
        View esp2 = espaco(0);
        esp2.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        lb2.addView(esp2);
        lb2.addView(pill("Backups deste aparelho", SURFACE, PRIMARY,
                v -> restaurarLocal()));
        card.addView(lb2);
        card.addView(linhaAjuste("Senha do backup na nuvem",
                sync.temSenhaBackupNuvem() ? "definida ✓" : "definir",
                v -> dialogoSenhaBackupNuvem()));
        card.addView(texto("Cópia automática neste aparelho: guardamos as "
                + "últimas 7, uma por dia, cifradas com a chave do aparelho "
                + "(fora daqui, o arquivo não abre). O backup na nuvem vai "
                + "cifrado com a sua senha de backup — defina uma vez e a "
                + "rotina segue sozinha. Sem senha definida, o backup na "
                + "nuvem fica pausado (nunca sobe aberto).",
                12, false, ON_SURFACE_VARIANT));
        content.addView(card);
        content.addView(espaco(8));
    }

    private void sincronizarAgora() {
        aviso("Sincronizando…");
        sync.sincronizar(true, new Sync.Callback() {
            public void ok(String resumo) {
                aviso(resumo);
                if ("config".equals(telaAtual) || "relatorios".equals(telaAtual))
                    mostrar(telaAtual);
            }
            public void erro(String m) {
                aviso(m);
                if ("config".equals(telaAtual)) mostrar("config");
            }
        });
    }

    private void restaurarDaNuvem() {
        if (barrarSomenteLeitura()) return;
        aviso("Procurando backups na nuvem…");
        new Thread(() -> {
            try {
                java.util.List<String> nomes = sync.listarBackupsNuvem();
                runOnUiThread(() -> {
                    if (nomes.isEmpty()) {
                        aviso("Ainda não há backup na nuvem. "
                                + "Sincronize uma vez para criar o primeiro.");
                        return;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("Restaurar backup da nuvem")
                            .setItems(nomes.toArray(new String[0]), (d, qual) -> {
                                String nome = nomes.get(qual);
                                aviso("Baixando " + nome + "…");
                                new Thread(() -> {
                                    try {
                                        String texto = sync.baixarBackupNuvem(nome);
                                        runOnUiThread(() ->
                                                processarTextoBackup(texto));
                                    } catch (Exception e) {
                                        runOnUiThread(() -> aviso(
                                                "Não consegui baixar esse backup. "
                                                + "Nada foi alterado."));
                                    }
                                }).start();
                            })
                            .setNegativeButton("Cancelar", null)
                            .show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> aviso("Não consegui falar com a nuvem agora. "
                        + "Confira a internet e tente de novo."));
            }
        }).start();
    }

    private void restaurarLocal() {
        if (barrarSomenteLeitura()) return;
        java.util.List<java.io.File> arquivos = sync.backupsLocais();
        if (arquivos.isEmpty()) {
            aviso("Ainda não há cópia automática neste aparelho.");
            return;
        }
        String[] nomes = new String[arquivos.size()];
        for (int i = 0; i < arquivos.size(); i++) nomes[i] = arquivos.get(i).getName();
        new AlertDialog.Builder(this)
                .setTitle("Restaurar cópia deste aparelho")
                .setItems(nomes, (d, qual) -> {
                    try {
                        String texto = new String(java.nio.file.Files.readAllBytes(
                                arquivos.get(qual).toPath()),
                                java.nio.charset.StandardCharsets.UTF_8);
                        processarTextoBackup(texto);
                    } catch (Exception e) {
                        aviso("Não consegui ler essa cópia. Nada foi alterado.");
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------- Configurações (backup mora aqui, longe da operação) ----------
    private void telaConfig() {
        content.addView(cabecalhoFluxo("Configurações", "Ajustes e backup dos seus dados",
                "relatorios", null));

        adicionarCardConta();
        adicionarCardNuvem();

        content.addView(texto("Seu negócio", 17, true, ON_SURFACE));
        LinearLayout ajustes = card(SURFACE, 18);
        ajustes.addView(linhaAjuste("Nome do negócio",
                prefs().getString("nome_negocio", "Seu negócio"),
                v -> dialogoNomeNegocio()));
        ajustes.addView(linhaAjuste("Tipo de negócio", resumoPerfil(),
                v -> dialogoTipoNegocio()));
        ajustes.addView(linhaAjuste("Meta do mês",
                brl(prefs().getFloat("meta_mes", 3000f)),
                v -> dialogoMeta(prefs().getFloat("meta_mes", 3000f))));
        content.addView(ajustes);

        content.addView(espaco(8));
        content.addView(texto("Receber com Pix", 17, true, ON_SURFACE));
        LinearLayout pixCard = card(SURFACE, 18);
        pixCard.addView(texto(chavePix().isEmpty()
                ? "Cadastre sua chave Pix e o Erpocket gera a cobrança (QR + "
                        + "copia e cola) nas vendas e contas a receber. O dinheiro "
                        + "cai direto na sua conta, sem taxa do Erpocket (seu banco "
                        + "pode cobrar as taxas dele)."
                : "Chave cadastrada. Nas vendas e contas a receber, toque em "
                        + "\"Cobrar com Pix\" para gerar o QR e o copia e cola.",
                14, false, ON_SURFACE_VARIANT));
        pixCard.addView(linhaAjuste("Sua chave Pix",
                chavePix().isEmpty() ? "cadastrar" : chavePix(),
                v -> dialogoConfigPix(null)));
        if (!chavePix().isEmpty())
            pixCard.addView(linhaAjuste("Recebedor / cidade",
                    nomePix() + " • " + cidadePix(), v -> dialogoConfigPix(null)));
        content.addView(pixCard);

        content.addView(espaco(8));
        content.addView(texto("Maquininha de cartão", 17, true, ON_SURFACE));
        LinearLayout maqCard = card(SURFACE, 18);
        maqCard.addView(texto("Venda no débito, crédito ou parcelado entra "
                + "pelo líquido (taxa descontada), vira conta a receber e dá "
                + "baixa sozinha na data prevista. Também dá pra importar o "
                + "extrato CSV da maquininha sem duplicar venda.",
                14, false, ON_SURFACE_VARIANT));
        maqCard.addView(linhaAjuste("Taxas e prazos", resumoMaquininha(),
                v -> dialogoConfigMaquininha()));
        maqCard.addView(botaoLargo("Importar extrato da maquininha (CSV)",
                SURFACE, PRIMARY, v -> importarExtratoMaquininha()));
        maqCard.addView(texto("Exporte o extrato de vendas em CSV no app/site "
                + "da sua maquininha (Mercado Pago, PagBank, Stone, SumUp, "
                + "InfinitePay) e escolha o arquivo aqui.",
                12, false, ON_SURFACE_VARIANT));
        content.addView(maqCard);

        content.addView(espaco(8));
        content.addView(texto("Backup", 17, true, ON_SURFACE));
        LinearLayout backup = cardGentil();
        backup.addView(texto("✦  Trocar de celular sem perder nada", 15, true, ON_SECONDARY_CONTAINER));
        backup.addView(texto("Exporte o backup, guarde onde quiser (Drive, WhatsApp, "
                + "e-mail, pasta do aparelho) e importe no celular novo. "
                + "É um arquivo só, com catálogo, clientes, lançamentos e ajustes "
                + "— protegido por senha: se mandar sem querer pra alguém, "
                + "ninguém abre sem a senha. Guarde a senha com carinho: "
                + "esqueceu, o backup não abre (não tem como recuperar).",
                14, false, ON_SECONDARY_CONTAINER));
        backup.addView(espaco(10));
        backup.addView(botaoLargo("Exportar backup", PRIMARY, Color.WHITE,
                v -> exportarBackup()));
        backup.addView(botaoLargo("Compartilhar backup", SURFACE, PRIMARY,
                v -> compartilharBackup()));
        backup.addView(botaoLargo("Importar backup", SURFACE, PRIMARY,
                v -> importarBackup()));
        backup.addView(texto("Importar substitui os dados atuais pelos do arquivo. "
                + "Antes de confirmar, você vê o resumo e pode exportar o backup atual.",
                12, false, ON_SECONDARY_CONTAINER));
        backup.addView(espaco(12));
        backup.addView(texto("Recomeçar do zero", 15, true, ERROR));
        backup.addView(texto("Apaga tudo deste aparelho: itens, clientes, lançamentos, "
                + "pedidos e ajustes. Só faça se tiver backup guardado ou se quiser "
                + "começar limpo mesmo.", 13, false, ON_SECONDARY_CONTAINER));
        TextView btnReset = botaoLargo("Apagar todos os dados e recomeçar",
                SURFACE, ERROR, v -> dialogoReset1());
        btnReset.setBackground(rounded(SURFACE, 999, ERROR, 1));
        backup.addView(btnReset);
        content.addView(backup);

        content.addView(espaco(8));
        content.addView(texto("Promoção de fidelidade", 17, true, ON_SURFACE));
        LinearLayout promo = card(SURFACE, 18);
        promo.addView(texto(promoAtiva()
                ? "Ligada: a cada " + promoN() + " compras, " + promoDescricao() + "."
                : "Desligada. Ex.: a cada 10 compras, 10% de desconto ou um brinde.",
                14, false, ON_SURFACE_VARIANT));
        promo.addView(espaco(8));
        LinearLayout lbPromo = linha();
        lbPromo.addView(pill("Configurar promoção", SURFACE, PRIMARY,
                v -> mostrar("promocoes")));
        promo.addView(lbPromo);
        content.addView(promo);

        content.addView(espaco(8));
        content.addView(texto("Avisos", 17, true, ON_SURFACE));
        LinearLayout avisosCard = card(SURFACE, 18);
        avisosCard.addView(texto("A central de avisos (sino no topo) sempre funciona. "
                + "A notificação do celular é um resumo diário às 9h, sem servidor.",
                14, false, ON_SURFACE_VARIANT));
        avisosCard.addView(interruptorAviso("Notificação diária no celular", "avisos_sistema"));
        avisosCard.addView(interruptorAviso("Contas vencendo/atrasadas (a receber e a pagar)", "aviso_vencendo"));
        avisosCard.addView(interruptorAviso("Pagamento aguardando liberação", "aviso_liberacao"));
        avisosCard.addView(interruptorAviso("Pedido novo de marketplace", "aviso_pedidos"));
        avisosCard.addView(interruptorAviso("Cliente com prêmio de fidelidade", "aviso_premio"));
        avisosCard.addView(interruptorAviso("Estoque baixo", "aviso_estoque"));
        avisosCard.addView(interruptorAviso("Contrato vencendo / renovando", "aviso_contratos"));
        content.addView(avisosCard);

        content.addView(espaco(8));
        content.addView(texto("Pedidos de marketplace", 17, true, ON_SURFACE));
        LinearLayout market = card(SURFACE, 18);
        market.addView(linhaMarketplace("Mercado Livre"));
        market.addView(linhaMarketplace("Shopee"));
        market.addView(texto("Quando conectar, você autoriza na página do próprio "
                + "marketplace (OAuth) — o Erpocket nunca pede sua senha. Os pedidos "
                + "vão cair direto na tela Pedidos. Por enquanto, importe manualmente.",
                13, false, ON_SURFACE_VARIANT));
        market.addView(espaco(8));
        LinearLayout lbMarket = linha();
        lbMarket.addView(pill("Abrir Pedidos", SURFACE, PRIMARY, v -> mostrar("pedidos")));
        market.addView(lbMarket);
        content.addView(market);

        if (db.temExemplos()) {
            content.addView(espaco(8));
            content.addView(texto("Dados de exemplo", 17, true, ON_SURFACE));
            LinearLayout exemplos = card(SURFACE, 18);
            exemplos.addView(texto("Produtos, clientes e lançamentos de demonstração "
                    + "ainda estão no app.", 14, false, ON_SURFACE_VARIANT));
            exemplos.addView(espaco(8));
            LinearLayout lb = linha();
            lb.addView(pill("Apagar dados de exemplo", SURFACE, SECONDARY,
                    v -> confirmarApagarExemplos()));
            exemplos.addView(lb);
            content.addView(exemplos);
        }

        content.addView(espaco(8));
        content.addView(texto("Sobre", 17, true, ON_SURFACE));
        LinearLayout sobre = card(SURFACE, 18);
        sobre.addView(texto("Erpocket v" + Atualizacao.versaoInstalada(this), 15, true, ON_SURFACE));
        sobre.addView(texto("O ERP de bolso do autônomo. O app trabalha "
                + "offline e seus dados ficam no aparelho; com a sincronização "
                + "ligada, eles também ficam guardados na sua conta na nuvem.",
                14, false, ON_SURFACE_VARIANT));
        long manut = prefs().getLong("manutencao_ultima_ms", 0);
        if (manut > 0)
            sobre.addView(texto("Manutenção automática (backup e sync de "
                    + "madrugada): última em "
                    + new java.text.SimpleDateFormat("dd/MM 'às' HH:mm",
                            new java.util.Locale("pt", "BR"))
                            .format(new java.util.Date(manut)),
                    12, false, ON_SURFACE_VARIANT));
        sobre.addView(espaco(8));
        LinearLayout lbSobre = linha();
        lbSobre.addView(pill("Verificar atualização", SURFACE, PRIMARY,
                v -> verificarAtualizacaoManual()));
        sobre.addView(lbSobre);
        content.addView(sobre);
    }
    private View interruptorAviso(String rotulo, String chave) {
        CheckBox cb = new CheckBox(this);
        cb.setMinimumHeight(dp(48));
        cb.setText(rotulo);
        cb.setTextSize(15);
        cb.setMinHeight(dp(48));
        cb.setChecked(prefs().getBoolean(chave, true));
        cb.setOnCheckedChangeListener((b, marcado) -> {
            prefs().edit().putBoolean(chave, marcado).apply();
            if (marcado && "avisos_sistema".equals(chave)) pedirPermissaoNotificacoes();
        });
        return cb;
    }
    private void pedirPermissaoNotificacoes() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED) return;
        new AlertDialog.Builder(this)
                .setTitle("Avisos no celular")
                .setMessage("Para o resumo diário aparecer como notificação, o Android "
                        + "pede sua permissão. Sem ela, os avisos continuam no sino do app.")
                .setPositiveButton("Permitir", (d, w) -> requestPermissions(
                        new String[]{"android.permission.POST_NOTIFICATIONS"},
                        REQ_NOTIFICACOES))
                .setNegativeButton("Agora não", null)
                .show();
    }
    private View linhaMarketplace(String nome) {
        LinearLayout l = linha();
        l.setPadding(0, dp(8), 0, dp(8));
        l.addView(texto(nome, 15, true, ON_SURFACE),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView estado = texto("Não conectado", 12, true, SECONDARY);
        estado.setBackground(rounded(TERTIARY_CONTAINER, 999, 0, 0));
        estado.setPadding(dp(10), dp(5), dp(10), dp(5));
        l.addView(estado);
        View esp = espaco(0); esp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        l.addView(esp);
        l.addView(pill("Conectar", SURFACE, PRIMARY, v -> new AlertDialog.Builder(this)
                .setTitle("Conectar " + nome)
                .setMessage("A conexão automática está preparada e chega na próxima fase. "
                        + "Você vai precisar de uma conta de vendedor e autorizar o Erpocket "
                        + "na página do próprio " + nome + " — nunca digite sua senha aqui.\n\n"
                        + "Enquanto isso, importe os pedidos manualmente na tela Pedidos.")
                .setPositiveButton("Entendi", null)
                .show()));
        return l;
    }
    private View linhaAjuste(String titulo, String valor, View.OnClickListener acao) {
        LinearLayout l = linha();
        l.setPadding(0, dp(10), 0, dp(10));
        l.setMinimumHeight(dp(48));
        l.setForeground(ripple(12));
        l.addView(texto(titulo, 15, false, ON_SURFACE),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = textoUmaLinha(valor + "  ✎", 14, true, PRIMARY);
        v.setGravity(Gravity.END);
        l.addView(v);
        l.setOnClickListener(acao);
        return l;
    }
    private TextView botaoLargo(String s, int fundo, int corTexto, View.OnClickListener acao) {
        TextView t = texto(s, 15, true, corTexto);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(fundo, 999, fundo == SURFACE ? OUTLINE_VARIANT : 0,
                fundo == SURFACE ? 1 : 0));
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setMinHeight(dp(48));
        t.setForeground(ripple(999));
        t.setOnClickListener(acao);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        t.setLayoutParams(lp);
        return t;
    }

    // ---------- v0.7: pagamento de verdade (Pix / boleto, sem gateway) ----------
    // O dinheiro anda direto entre os bancos. O Erpocket gera a cobrança
    // Pix (copia e cola + QR), direciona o pagamento pro app do banco e
    // controla tudo: aguardando -> confirmado pelo dono -> baixa no caixa.
    // Confirmação automática e boleto registrado são roteiro, sem data (gateway).
    private long pagamentoComprovanteId = 0; // aguardando anexo de comprovante

    private String chavePix() { return prefs().getString("pix_chave", "").trim(); }
    private String nomePix() {
        String n = prefs().getString("pix_nome", "").trim();
        return n.isEmpty() ? prefs().getString("nome_negocio", "Seu negócio") : n;
    }
    private String cidadePix() {
        String c = prefs().getString("pix_cidade", "").trim();
        return c.isEmpty() ? "SAO PAULO" : c;
    }
    /** Erro amigável da chave Pix, ou null se parece boa. */
    private String erroChavePix(String chave) {
        String c = chave.trim();
        if (c.isEmpty()) return "Informe sua chave Pix.";
        if (Pix.normalizarChave(c).length() > Pix.TAMANHO_MAX_CHAVE)
            return "Essa chave é longa demais pro código Pix (máx. "
                    + Pix.TAMANHO_MAX_CHAVE + " caracteres). Confira se colou só "
                    + "a chave — CPF, CNPJ, telefone, e-mail ou a chave aleatória "
                    + "do banco costumam caber.";
        String digitos = c.replaceAll("\\D", "");
        if (c.contains("@")) return emailValido(c) ? null
                : "Esse e-mail não parece válido. Confira a chave.";
        if (digitos.length() == c.replaceAll("[^0-9+().\\- ]", "").length()
                || c.matches("[0-9+().\\- ]+")) {
            if (digitos.length() == 11 && documentoValido(digitos)) return null; // CPF
            if (digitos.length() == 14 && documentoValido(digitos)) return null; // CNPJ
            if (digitos.length() == 10 || digitos.length() == 11
                    || digitos.length() == 12 || digitos.length() == 13) return null; // telefone
            return "Chave só com números precisa ser CPF, CNPJ ou telefone com DDD.";
        }
        if (c.length() >= 32) return null; // chave aleatória (UUID)
        return "Não reconheci essa chave. Use CPF, CNPJ, e-mail, telefone com DDD "
                + "ou a chave aleatória do seu banco.";
    }
    private void dialogoConfigPix(Runnable aoSalvar) {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto("Com sua chave cadastrada, o Erpocket gera a cobrança Pix "
                + "(QR + copia e cola) e o dinheiro cai direto na sua conta. "
                + "Sem taxa do Erpocket e sem intermediário (seu banco pode cobrar "
                + "as taxas dele).", 13, false, ON_SURFACE_VARIANT));
        form.addView(espaco(6));
        form.addView(texto("Sua chave Pix *", 13, true, ON_SURFACE_VARIANT));
        EditText chave = campo("CPF, CNPJ, e-mail, telefone ou aleatória", false);
        chave.setText(chavePix());
        form.addView(chave);
        form.addView(texto("Nome de quem recebe", 13, true, ON_SURFACE_VARIANT));
        EditText nome = campo("Como aparece no banco", false);
        nome.setText(prefs().getString("pix_nome", ""));
        if (nome.getText().toString().isEmpty())
            nome.setText(prefs().getString("nome_negocio", ""));
        form.addView(nome);
        form.addView(texto("Cidade", 13, true, ON_SURFACE_VARIANT));
        EditText cidade = campo("Ex.: São Paulo", false);
        cidade.setText(prefs().getString("pix_cidade", ""));
        form.addView(cidade);
        form.addView(texto("A chave Pix vai dentro do backup, pra você não "
                + "perder ao trocar de celular — e o backup sai protegido "
                + "por senha.", 12, false, SECONDARY));
        TextView erro = erroForm();
        form.addView(erro);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Receber com Pix")
                .setView(rolagem)
                .setPositiveButton("Salvar chave", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String c = chave.getText().toString().trim();
                    String e = erroChavePix(c);
                    if (e != null) { mostrarErro(erro, e); chave.requestFocus(); return; }
                    if (nome.getText().toString().trim().isEmpty()) {
                        mostrarErro(erro, "Informe o nome de quem recebe "
                                + "(como está na conta do banco).");
                        nome.requestFocus();
                        return;
                    }
                    if (cidade.getText().toString().trim().isEmpty()) {
                        mostrarErro(erro, "Informe sua cidade.");
                        cidade.requestFocus();
                        return;
                    }
                    prefs().edit()
                            .putString("pix_chave", c)
                            .putString("pix_nome", nome.getText().toString().trim())
                            .putString("pix_cidade", cidade.getText().toString().trim())
                            .apply();
                    aviso("Chave Pix salva! Já dá pra cobrar. ✓");
                    dlg.dismiss();
                    if (aoSalvar != null) aoSalvar.run();
                    else mostrar(telaAtual);
                }));
        dlg.show();
    }


    // ---------- v0.11: maquininha de cartão ----------
    /** Taxas/prazos configurados pelo dono (padrão é só ponto de partida). */
    private Maquininha.Config configMaquininha() {
        Maquininha.Config c = new Maquininha.Config();
        SharedPreferences pr = prefs();
        c.nome = pr.getString("maq_nome", "");
        if (pr.contains("maq_taxa_debito")) c.taxaDebito = pr.getFloat("maq_taxa_debito", 0f);
        if (pr.contains("maq_prazo_debito")) c.prazoDebito = pr.getInt("maq_prazo_debito", 1);
        if (pr.contains("maq_taxa_credito")) c.taxaCredito = pr.getFloat("maq_taxa_credito", 0f);
        if (pr.contains("maq_prazo_credito")) c.prazoCredito = pr.getInt("maq_prazo_credito", 30);
        if (pr.contains("maq_taxa_parcelado")) c.taxaParcelado = pr.getFloat("maq_taxa_parcelado", 0f);
        if (pr.contains("maq_taxa_por_parcela")) c.taxaPorParcela = pr.getFloat("maq_taxa_por_parcela", 0f);
        if (pr.contains("maq_prazo_primeira_parcela"))
            c.prazoPrimeiraParcela = pr.getInt("maq_prazo_primeira_parcela", 30);
        if (pr.contains("maq_intervalo_parcelas"))
            c.intervaloParcelas = Math.max(1, pr.getInt("maq_intervalo_parcelas", 30));
        return c;
    }
    private String pctTxt(double v) {
        return String.format(new Locale("pt", "BR"), "%.2f%%", v).replace(",00%", "%");
    }
    private String resumoMaquininha() {
        Maquininha.Config c = configMaquininha();
        return (c.nome.isEmpty() ? "configurar" : c.nome + " • ")
                + "débito " + pctTxt(c.taxaDebito) + " em " + c.prazoDebito + "d • "
                + "crédito " + pctTxt(c.taxaCredito) + " em " + c.prazoCredito + "d";
    }
    private void dialogoConfigMaquininha() {
        if (barrarSomenteLeitura()) return;
        Maquininha.Config c = configMaquininha();
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto("Informe as taxas e prazos do SEU contrato com a "
                + "maquininha (estão no app dela ou no contrato). O Erpocket "
                + "desconta a taxa, mostra o líquido e dá baixa sozinho na "
                + "data prevista de recebimento.", 13, false, ON_SURFACE_VARIANT));
        form.addView(espaco(6));
        EditText nome = campoMaquininha(form, "Sua maquininha",
                "Ex.: Mercado Pago Point, PagBank, Stone…", c.nome, false);
        EditText taxaDeb = campoMaquininha(form, "Taxa do débito (%)", "Ex.: 1,99",
                numTxt(c.taxaDebito), true);
        EditText prazoDeb = campoMaquininha(form, "Débito cai em quantos dias?",
                "Ex.: 1", String.valueOf(c.prazoDebito), true);
        EditText taxaCred = campoMaquininha(form, "Taxa do crédito à vista (%)",
                "Ex.: 4,50", numTxt(c.taxaCredito), true);
        EditText prazoCred = campoMaquininha(form,
                "Crédito à vista cai em quantos dias? (0 = antecipado, hoje)",
                "Ex.: 30", String.valueOf(c.prazoCredito), true);
        EditText taxaParc = campoMaquininha(form, "Taxa base do parcelado (%)",
                "Ex.: 4,50", numTxt(c.taxaParcelado), true);
        EditText taxaPorParc = campoMaquininha(form,
                "Taxa extra por parcela além da 1ª (%)", "Ex.: 1,00",
                numTxt(c.taxaPorParcela), true);
        EditText prazoPrim = campoMaquininha(form,
                "1ª parcela cai em quantos dias?", "Ex.: 30",
                String.valueOf(c.prazoPrimeiraParcela), true);
        EditText intervalo = campoMaquininha(form,
                "Dias entre uma parcela e outra", "Ex.: 30",
                String.valueOf(c.intervaloParcelas), true);
        TextView erro = erroForm();
        form.addView(erro);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Maquininha de cartão")
                .setView(rolagem)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    double td = lerNumero(taxaDeb), tc = lerNumero(taxaCred);
                    double tp = lerNumero(taxaParc), tpp = lerNumero(taxaPorParc);
                    if (td < 0 || td >= 100 || tc < 0 || tc >= 100
                            || tp < 0 || tp >= 100 || tpp < 0 || tpp >= 100) {
                        mostrarErro(erro, "Taxa precisa ficar entre 0% e 100%.");
                        return;
                    }
                    prefs().edit()
                            .putString("maq_nome", nome.getText().toString().trim())
                            .putFloat("maq_taxa_debito", (float) td)
                            .putInt("maq_prazo_debito", Math.max(0, (int) lerNumero(prazoDeb)))
                            .putFloat("maq_taxa_credito", (float) tc)
                            .putInt("maq_prazo_credito", Math.max(0, (int) lerNumero(prazoCred)))
                            .putFloat("maq_taxa_parcelado", (float) tp)
                            .putFloat("maq_taxa_por_parcela", (float) tpp)
                            .putInt("maq_prazo_primeira_parcela",
                                    Math.max(0, (int) lerNumero(prazoPrim)))
                            .putInt("maq_intervalo_parcelas",
                                    Math.max(1, (int) lerNumero(intervalo)))
                            .apply();
                    aviso("Maquininha salva! Venda no cartão já entra com taxa e prazo. ✓");
                    dlg.dismiss();
                    mostrar(telaAtual);
                }));
        dlg.show();
    }
    private EditText campoMaquininha(LinearLayout form, String rotulo, String dica,
                                     String valor, boolean numero) {
        form.addView(texto(rotulo, 13, true, ON_SURFACE_VARIANT));
        EditText e = campo(dica, numero);
        e.setText(valor);
        form.addView(e);
        return e;
    }
    private String numTxt(double v) {
        return String.format(new Locale("pt", "BR"), "%.2f", v);
    }
    /** Importar extrato CSV exportado da maquininha (sem duplicar). */
    private void importarExtratoMaquininha() {
        if (barrarSomenteLeitura()) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "text/csv", "text/comma-separated-values", "text/plain",
                "application/vnd.ms-excel"});
        try {
            startActivityForResult(i, REQ_EXTRATO);
        } catch (Exception e) {
            aviso("Não achei um seletor de arquivos neste aparelho.");
        }
    }
    private void confirmarImportacaoExtrato(String textoCsv) {
        Maquininha.Config cfg = configMaquininha();
        String origem = cfg.nome.isEmpty() ? "maquininha" : cfg.nome;
        Maquininha.ResultadoCsv res = Maquininha.lerCsv(textoCsv, origem);
        if (!res.erro.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Não deu para ler o extrato")
                    .setMessage(res.erro)
                    .setPositiveButton("Entendi", null)
                    .show();
            return;
        }
        double total = 0;
        for (Maquininha.LinhaExtrato le : res.linhas) total += le.liquido;
        new AlertDialog.Builder(this)
                .setTitle("Importar extrato da maquininha?")
                .setMessage(res.linhas.size() + " venda(s) reconhecida(s), "
                        + "líquido total de " + brl(total) + "."
                        + (res.ignoradas > 0 ? "\n" + res.ignoradas
                                + " linha(s) ignorada(s) (cancelada/sem valor)." : "")
                        + "\nColunas lidas: " + res.colunasReconhecidas + "."
                        + "\n\nVenda que já estiver no app não entra de novo. "
                        + "Cada uma vira conta a receber pelo líquido, com "
                        + "baixa automática na data prevista.")
                .setPositiveButton("Importar", (d, w) -> {
                    Db.ImportacaoExtrato r = db.importarExtratoMaquininha(
                            res.linhas, cfg.nome, cfg);
                    try { db.baixarMaquininhaVencidas(); } catch (Exception ignored) { }
                    new AlertDialog.Builder(this)
                            .setTitle("Extrato importado ✓")
                            .setMessage(r.importadas + " venda(s) nova(s) ("
                                    + brl(r.totalLiquido) + " líquidos), "
                                    + r.duplicadas + " já estavam no app"
                                    + (res.ignoradas > 0 ? ", " + res.ignoradas
                                            + " ignorada(s)" : "") + "."
                                    + "\nConfira em A pagar / A receber → A receber.")
                            .setPositiveButton("Beleza", null)
                            .show();
                    mostrar(telaAtual);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void copiarTexto(String rotulo, String texto, String mensagem) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText(rotulo, texto));
        if (mensagem != null) aviso(mensagem);
    }
    private void compartilharTexto(String texto, String titulo) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, texto);
        try {
            startActivity(Intent.createChooser(i, titulo));
        } catch (Exception e) {
            copiarTexto("cobranca", texto, "Copiado! É só colar onde quiser.");
        }
    }

    /**
     * Gera (ou reusa) a cobrança Pix aguardando deste lançamento/pedido/
     * cliente. Só reusa se valor E chave Pix atual forem os mesmos da
     * cobrança guardada; senão cancela a antiga e gera outra. Retorna
     * null (com aviso em pt-BR) se a chave não servir — nunca crash.
     */
    private Db.Pagamento gerarCobranca(long lancamentoId, long pedidoMarketId,
                                       long clienteId, double valor) {
        String erroChave = erroChavePix(chavePix());
        if (erroChave != null) {
            aviso("Confira sua chave Pix em Configurações: " + erroChave);
            return null;
        }
        Db.Pagamento existente = db.cobrancaAguardando(lancamentoId, pedidoMarketId, clienteId);
        if (existente != null) {
            boolean mesmoValor = Math.abs(existente.valor - valor) < 0.005;
            boolean mesmaChave = Pix.normalizarChave(chavePix())
                    .equals(Pix.chaveDoCodigo(existente.codigo));
            if (mesmoValor && mesmaChave) return existente;
            db.cancelarPagamento(existente.id);
        }
        String txid = "ERP" + System.currentTimeMillis();
        String codigo;
        try {
            codigo = Pix.copiaECola(chavePix(), nomePix(), cidadePix(), valor, txid);
        } catch (RuntimeException e) {
            aviso("Não consegui gerar a cobrança Pix com essa chave. Confira a "
                    + "chave em Configurações e tente de novo.");
            return null;
        }
        Db.Pagamento pg = new Db.Pagamento();
        pg.lancamentoId = lancamentoId;
        pg.pedidoMarketId = pedidoMarketId;
        pg.clienteId = clienteId;
        pg.tipo = "cobranca_pix";
        pg.codigo = codigo;
        pg.valor = valor;
        pg.txid = txid;
        pg.id = db.addPagamento(pg);
        return pg;
    }

    /** Pede a chave Pix se faltar; depois gera e mostra a cobrança. */
    private void cobrarComPix(long lancamentoId, long pedidoMarketId, long clienteId,
                              double valor, String titulo, String descricao) {
        if (barrarSomenteLeitura()) return;
        if (valor <= 0) { aviso("Valor da cobrança precisa ser maior que zero."); return; }
        if (chavePix().isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Falta sua chave Pix")
                    .setMessage("Cadastre sua chave Pix uma vez e o Erpocket gera "
                            + "a cobrança (QR + copia e cola) na hora. O dinheiro "
                            + "cai direto na sua conta, sem taxa do Erpocket (seu "
                            + "banco pode cobrar as taxas dele).")
                    .setPositiveButton("Cadastrar chave", (d, w) -> dialogoConfigPix(
                            () -> cobrarComPix(lancamentoId, pedidoMarketId, clienteId,
                                    valor, titulo, descricao)))
                    .setNegativeButton("Agora não", null)
                    .show();
            return;
        }
        Db.Pagamento pg = gerarCobranca(lancamentoId, pedidoMarketId, clienteId, valor);
        if (pg != null) dialogoCobranca(pg, titulo, descricao);
    }

    private String mensagemCobranca(Db.Pagamento pg, String descricao) {
        String negocio = prefs().getString("nome_negocio", "Seu negócio");
        return "Oi! Aqui é " + negocio + " 😊\n"
                + (descricao == null || descricao.isEmpty() ? "" : descricao + "\n")
                + "Valor: " + brl(pg.valor) + "\n"
                + "Pague com Pix copia e cola (copie o código abaixo e cole "
                + "no app do seu banco, em Pix → Copia e Cola):\n\n"
                + pg.codigo + "\n\n"
                + "Quando pagar, me manda o comprovante por aqui. Obrigado(a)!";
    }

    /** QR Code desenhado na hora, a partir do código (sem internet). */
    private View qrView(String codigo, int tamanhoDp) {
        final boolean[][] matriz;
        try {
            matriz = QrCode.gerar(codigo);
        } catch (Exception e) {
            return texto("Não consegui desenhar o QR — use o copia e cola abaixo.",
                    13, false, SECONDARY);
        }
        View v = new View(this) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                int n = matriz.length;
                int margem = 4; // quiet zone (4 módulos, padrão QR)
                float celula = (float) getWidth() / (n + margem * 2);
                android.graphics.Paint tinta = new android.graphics.Paint();
                tinta.setColor(Color.WHITE);
                canvas.drawRect(0, 0, getWidth(), getHeight(), tinta);
                tinta.setColor(ON_SURFACE);
                for (int y = 0; y < n; y++)
                    for (int x = 0; x < n; x++)
                        if (matriz[y][x])
                            canvas.drawRect((x + margem) * celula, (y + margem) * celula,
                                    (x + margem + 1) * celula + 0.5f,
                                    (y + margem + 1) * celula + 0.5f, tinta);
            }
        };
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(tamanhoDp), dp(tamanhoDp));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, dp(6), 0, dp(6));
        v.setLayoutParams(lp);
        v.setBackground(rounded(Color.WHITE, 12, OUTLINE_VARIANT, 1));
        return v;
    }

    private void dialogoCobranca(Db.Pagamento pg, String titulo, String descricao) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto(brl(pg.valor), 28, true, PRIMARY));
        if (descricao != null && !descricao.isEmpty())
            form.addView(texto(descricao, 14, false, ON_SURFACE_VARIANT));
        form.addView(qrView(pg.codigo, 220));
        form.addView(texto("Mostre o QR pra pessoa escanear, ou envie o código:",
                13, false, ON_SURFACE_VARIANT));
        TextView codigo = texto(pg.codigo, 11, false, ON_SURFACE_VARIANT);
        codigo.setTextIsSelectable(true);
        codigo.setBackground(rounded(SURFACE_VARIANT, 12, 0, 0));
        codigo.setPadding(dp(12), dp(10), dp(12), dp(10));
        form.addView(codigo);
        LinearLayout acoes = linha();
        acoes.setPadding(0, dp(8), 0, 0);
        acoes.addView(pill("Copiar código", SURFACE, PRIMARY,
                v -> copiarTexto("pix", pg.codigo, "Código Pix copiado! ✓")));
        View esp1 = espaco(0); esp1.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        acoes.addView(esp1);
        acoes.addView(pill("Compartilhar", SURFACE, PRIMARY,
                v -> compartilharTexto(mensagemCobranca(pg, descricao), "Enviar cobrança Pix")));
        form.addView(rolavel(acoes));
        LinearLayout acoes2 = linha();
        acoes2.addView(pill("Recibo em PDF", SURFACE, PRIMARY,
                v -> compartilharReciboPdf(pg, titulo, descricao)));
        form.addView(rolavel(acoes2));
        form.addView(espaco(6));
        form.addView(texto("O dinheiro cai direto na sua conta. Quando a pessoa "
                + "pagar, confira no seu banco e toque em \"Confirmar recebimento\" "
                + "— aí o Erpocket dá baixa e o valor entra no seu lucro. "
                + "(Confirmação automática é roteiro, sem data.)",
                12, false, ON_SURFACE_VARIANT));
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(titulo)
                .setView(rolagem)
                .setPositiveButton("Confirmar recebimento ✓", null)
                .setNeutralButton("Cancelar cobrança", null)
                .setNegativeButton("Fechar", null)
                .create();
        dlg.setOnShowListener(d -> {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                dlg.dismiss();
                confirmarRecebimento(pg);
            });
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                if (barrarSomenteLeitura()) return;
                db.cancelarPagamento(pg.id);
                aviso("Cobrança cancelada.");
                dlg.dismiss();
                mostrar(telaAtual);
            });
        });
        dlg.show();
    }

    /** Dono confirma que o dinheiro caiu; baixa automática no caixa. */
    private void confirmarRecebimento(Db.Pagamento pg) {
        if (barrarSomenteLeitura()) return;
        new AlertDialog.Builder(this)
                .setTitle("O dinheiro já caiu na sua conta?")
                .setMessage(brl(pg.valor) + " — confira no app do seu banco antes "
                        + "de confirmar. Confirmando, o Erpocket dá baixa e o valor "
                        + "entra no seu lucro.")
                .setPositiveButton("Sim, recebi ✓", (d, w) -> {
                    if (barrarSomenteLeitura()) return;
                    db.confirmarPagamento(pg.id, null);
                    darBaixaDaCobranca(pg);
                })
                .setNeutralButton("Anexar comprovante e confirmar", (d, w) -> {
                    if (barrarSomenteLeitura()) return;
                    pagamentoComprovanteId = pg.id;
                    escolherComprovante();
                })
                .setNegativeButton("Ainda não", null)
                .show();
    }
    private void darBaixaDaCobranca(Db.Pagamento pg) {
        if (pg.lancamentoId > 0) {
            db.avancarEtapa(pg.lancamentoId, "concluido");
            aviso("Recebido! " + brl(pg.valor) + " no seu caixa. 🎉");
        } else if (pg.pedidoMarketId > 0) {
            Db.PedidoMarket pm = db.pedidoMarketPorId(pg.pedidoMarketId);
            if (pm != null && !"concluido".equals(pm.status)) {
                concluirPedido(pm);
                return;
            }
            aviso("Recebido! ✓");
        } else if (pg.clienteId > 0) {
            double baixado = db.darBaixaClienteAteValor(pg.clienteId, pg.valor);
            if (baixado < pg.valor - 0.005)
                aviso("Recebido! Baixei " + brl(baixado) + " de " + brl(pg.valor)
                        + " — o restante ficou em aberto pra você conferir.");
            else
                aviso("Recebido! Contas do cliente baixadas. 🎉");
        } else {
            aviso("Recebido! ✓");
        }
        mostrar(telaAtual);
    }
    private void escolherComprovante() {
        if (barrarSomenteLeitura()) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "application/pdf"});
        try {
            startActivityForResult(i, REQ_COMPROVANTE);
        } catch (Exception e) {
            aviso("Não achei um app de arquivos/fotos para anexar.");
        }
    }

    /** Recibo/cobrança em PDF honesto (não é boleto): dados + QR Pix. */
    private void compartilharReciboPdf(Db.Pagamento pg, String titulo, String descricao) {
        try {
            File arquivo = gerarReciboPdf(pg, descricao);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("application/pdf");
            i.putExtra(Intent.EXTRA_STREAM, BackupProvider.uriPara(arquivo));
            i.putExtra(Intent.EXTRA_SUBJECT, "Cobrança " + brl(pg.valor)
                    + " — " + prefs().getString("nome_negocio", "Seu negócio"));
            i.putExtra(Intent.EXTRA_TEXT, mensagemCobranca(pg, descricao));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Enviar cobrança/recibo"));
        } catch (Exception e) {
            aviso("Não consegui gerar o PDF. Use Compartilhar (texto com o código).");
        }
    }
    private File gerarReciboPdf(Db.Pagamento pg, String descricao) throws Exception {
        android.graphics.pdf.PdfDocument doc = new android.graphics.pdf.PdfDocument();
        android.graphics.pdf.PdfDocument.PageInfo info =
                new android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create();
        android.graphics.pdf.PdfDocument.Page pagina = doc.startPage(info);
        android.graphics.Canvas c = pagina.getCanvas();
        android.graphics.Paint tinta = new android.graphics.Paint();
        tinta.setAntiAlias(true);
        // faixa verde Warm Clarity
        tinta.setColor(PRIMARY);
        c.drawRect(0, 0, 595, 110, tinta);
        tinta.setColor(Color.WHITE);
        tinta.setTextSize(26);
        tinta.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText("Cobrança / recibo", 48, 58, tinta);
        tinta.setTextSize(15);
        tinta.setTypeface(Typeface.DEFAULT);
        c.drawText(prefs().getString("nome_negocio", "Seu negócio"), 48, 86, tinta);
        tinta.setColor(ON_SURFACE);
        tinta.setTextSize(16);
        float y = 160;
        if (descricao != null && !descricao.isEmpty()) {
            for (String linhaTxt : quebrarTexto(descricao, 52)) {
                c.drawText(linhaTxt, 48, y, tinta); y += 24;
            }
            y += 8;
        }
        Db.Lancamento l = pg.lancamentoId > 0 ? db.lancamentoPorId(pg.lancamentoId) : null;
        if (l != null && l.clienteId > 0) {
            Db.Cliente cl = db.clientePorId(l.clienteId);
            if (cl != null) { c.drawText("Cliente: " + cl.nome, 48, y, tinta); y += 24; }
        } else if (pg.clienteId > 0) {
            Db.Cliente cl = db.clientePorId(pg.clienteId);
            if (cl != null) { c.drawText("Cliente: " + cl.nome, 48, y, tinta); y += 24; }
        }
        if (l != null && l.vencimento != null) {
            c.drawText("Vencimento: " + formatarData(l.vencimento), 48, y, tinta); y += 24;
        }
        c.drawText("Emitido em " + formatarData(Db.hoje()), 48, y, tinta); y += 40;
        tinta.setColor(PRIMARY);
        tinta.setTextSize(36);
        tinta.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText(brl(pg.valor), 48, y, tinta);
        y += 30;
        tinta.setColor(ON_SURFACE);
        tinta.setTextSize(15);
        tinta.setTypeface(Typeface.DEFAULT);
        c.drawText("Pague com Pix: escaneie o QR ou copie o código abaixo", 48, y, tinta);
        y += 16;
        // QR
        boolean[][] matriz = QrCode.gerar(pg.codigo);
        int n = matriz.length, margem = 4;
        float lado = 240f, celula = lado / (n + margem * 2);
        float qx = 48, qy = y;
        tinta.setColor(Color.WHITE);
        c.drawRect(qx, qy, qx + lado, qy + lado, tinta);
        tinta.setColor(ON_SURFACE);
        for (int yy = 0; yy < n; yy++)
            for (int xx = 0; xx < n; xx++)
                if (matriz[yy][xx])
                    c.drawRect(qx + (xx + margem) * celula, qy + (yy + margem) * celula,
                            qx + (xx + margem + 1) * celula + 0.5f,
                            qy + (yy + margem + 1) * celula + 0.5f, tinta);
        y += lado + 30;
        tinta.setTextSize(10);
        tinta.setColor(ON_SURFACE_VARIANT);
        for (String linhaTxt : quebrarTexto(pg.codigo, 88)) {
            c.drawText(linhaTxt, 48, y, tinta); y += 14;
        }
        y += 14;
        tinta.setTextSize(12);
        c.drawText("Recebedor: " + nomePix() + " • Chave Pix: " + chavePix(), 48, y, tinta);
        y += 20;
        c.drawText("Documento gerado pelo Erpocket. Não é boleto bancário — "
                + "o pagamento é via Pix, direto pra conta do recebedor.", 48, y, tinta);
        doc.finishPage(pagina);
        File pasta = new File(getCacheDir(), "backups");
        if (!pasta.exists()) pasta.mkdirs();
        File arquivo = new File(pasta, "cobranca-" + pg.id + ".pdf");
        try (FileOutputStream out = new FileOutputStream(arquivo)) {
            doc.writeTo(out);
        }
        doc.close();
        return arquivo;
    }
    private List<String> quebrarTexto(String texto, int maxChars) {
        List<String> linhas = new ArrayList<>();
        String t = texto == null ? "" : texto;
        while (t.length() > maxChars) {
            int corte = t.lastIndexOf(' ', maxChars);
            if (corte < maxChars / 2) corte = maxChars;
            linhas.add(t.substring(0, corte).trim());
            t = t.substring(corte).trim();
        }
        if (!t.isEmpty()) linhas.add(t);
        return linhas;
    }

    // ----- pagar: direcionar pro app do banco, com controle -----
    private void dialogoPagarConta(Db.Lancamento l) {
        if (barrarSomenteLeitura()) return;
        if (indiceEtapa(l.etapa) < indiceEtapa("liberacao")) {
            new AlertDialog.Builder(this)
                    .setTitle("Libere antes de pagar")
                    .setMessage("Esta conta ainda está na etapa \""
                            + nomeEtapa(l.etapa, false) + "\". Confira a nota e libere "
                            + "o pagamento nas etapas — aí o Erpocket direciona você "
                            + "pro app do banco com o código copiado.")
                    .setPositiveButton("Entendi", null)
                    .show();
            return;
        }
        Db.Fornecedor f = l.fornecedorId > 0 ? db.fornecedorPorId(l.fornecedorId) : null;
        String[] opcoes = f != null && f.chavePix != null && !f.chavePix.trim().isEmpty()
                ? new String[]{"Pix para a chave de " + f.nome,
                        "Colar Pix copia e cola do fornecedor",
                        "Colar linha digitável do boleto"}
                : new String[]{"Colar Pix copia e cola do fornecedor",
                        "Colar linha digitável do boleto"};
        new AlertDialog.Builder(this)
                .setTitle("Pagar " + brl(l.valor))
                .setItems(opcoes, (d, qual) -> {
                    String escolha = opcoes[qual];
                    if (escolha.startsWith("Pix para a chave")) {
                        if (barrarSomenteLeitura()) return;
                        String erroChave = erroChavePix(f.chavePix);
                        if (erroChave != null) {
                            aviso("Confira a chave Pix de " + f.nome + ": " + erroChave);
                            return;
                        }
                        String txid = "ERP" + System.currentTimeMillis();
                        String codigo;
                        try {
                            codigo = Pix.copiaECola(f.chavePix.trim(), f.nome,
                                    cidadePix(), l.valor, txid);
                        } catch (RuntimeException e) {
                            aviso("Não consegui gerar o Pix com a chave de " + f.nome
                                    + ". Confira a chave no cadastro do fornecedor "
                                    + "e tente de novo.");
                            return;
                        }
                        registrarEDirecionarPagamento(l, "pagamento_pix", codigo, txid);
                    } else if (escolha.startsWith("Colar Pix")) {
                        dialogoColarCodigo(l, true);
                    } else {
                        dialogoColarCodigo(l, false);
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }
    private void dialogoColarCodigo(Db.Lancamento l, boolean ehPix) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto(ehPix
                ? "Cole o Pix copia e cola que o fornecedor te mandou. "
                        + "O Erpocket confere o código e o valor antes de direcionar."
                : "Cole a linha digitável do boleto (os números em cima do "
                        + "código de barras). O Erpocket confere os dígitos e o valor.",
                13, false, ON_SURFACE_VARIANT));
        EditText campoCodigo = campo(ehPix ? "00020126..." : "00000.00000 00000.000000 ...", false);
        campoCodigo.setMinLines(2);
        // se já houver algo copiado, oferece colar com um toque
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence copiado = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (copiado != null && copiado.length() > 20) {
                LinearLayout lbColar = linha();
                lbColar.addView(pill("Colar o que está copiado", SURFACE, PRIMARY,
                        v -> campoCodigo.setText(copiado.toString().trim())));
                form.addView(lbColar);
            }
        }
        form.addView(campoCodigo);
        TextView erro = erroForm();
        form.addView(erro);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(form);
        final boolean[] confirmouValor = {false};
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(ehPix ? "Pagar com Pix" : "Pagar boleto")
                .setView(rolagem)
                .setPositiveButton("Copiar e abrir o banco", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String codigo = campoCodigo.getText().toString().trim()
                            .replaceAll("\\s+", ehPix ? "" : " ");
                    if (ehPix) {
                        if (!Pix.validarCopiaECola(codigo)) {
                            mostrarErro(erro, "Esse código Pix não parece válido "
                                    + "(confira se copiou inteiro). Nada foi registrado.");
                            return;
                        }
                        double valorCodigo = Pix.valorDoCodigo(codigo);
                        if (valorCodigo > 0 && Math.abs(valorCodigo - l.valor) > 0.005
                                && !confirmouValor[0]) {
                            confirmouValor[0] = true;
                            mostrarErro(erro, "Atenção: o código é de " + brl(valorCodigo)
                                    + ", mas a conta é de " + brl(l.valor)
                                    + ". Se estiver certo assim, toque de novo.");
                            return;
                        }
                        dlg.dismiss();
                        registrarEDirecionarPagamento(l, "pagamento_pix", codigo, "");
                    } else {
                        String digitos = codigo.replaceAll("\\D", "");
                        if (!Pix.validarLinhaDigitavel(digitos)) {
                            mostrarErro(erro, "Essa linha digitável não confere "
                                    + "(dígitos verificadores). Confira os números "
                                    + "do boleto. Nada foi registrado.");
                            return;
                        }
                        double valorBoleto = Pix.valorDoBoleto(digitos);
                        if (valorBoleto > 0 && Math.abs(valorBoleto - l.valor) > 0.005
                                && !confirmouValor[0]) {
                            confirmouValor[0] = true;
                            mostrarErro(erro, "Atenção: o boleto é de " + brl(valorBoleto)
                                    + ", mas a conta é de " + brl(l.valor)
                                    + ". Se estiver certo assim, toque de novo.");
                            return;
                        }
                        dlg.dismiss();
                        registrarEDirecionarPagamento(l, "boleto",
                                Pix.formatarLinhaDigitavel(digitos), "");
                    }
                }));
        dlg.show();
    }
    private void registrarEDirecionarPagamento(Db.Lancamento l, String tipo,
                                               String codigo, String txid) {
        if (barrarSomenteLeitura()) return;
        Db.Pagamento pg = new Db.Pagamento();
        pg.lancamentoId = l.id;
        pg.tipo = tipo;
        pg.codigo = codigo;
        pg.valor = l.valor;
        pg.txid = txid == null ? "" : txid;
        pg.id = db.addPagamento(pg);
        copiarTexto("pagamento", codigo, null);
        prefs().edit().putLong("pagamento_aguardando_confirmacao", pg.id)
                .putLong("pagamento_aguardando_desde", System.currentTimeMillis())
                .apply();
        abrirAppBanco(codigo, "boleto".equals(tipo));
    }
    /** Apps de banco conhecidos: [pacote, nome bonito]. */
    private static final String[][] BANCOS = {
            {"com.nu.production", "Nubank"},
            {"br.com.itau", "Itaú"},
            {"com.itau", "Itaú"},
            {"br.com.bradesco", "Bradesco"},
            {"br.com.bb.android", "Banco do Brasil"},
            {"br.gov.caixa.tem", "Caixa Tem"},
            {"br.com.gabba.Caixa", "Caixa"},
            {"com.santander.app", "Santander"},
            {"br.com.intermedium", "Inter"},
            {"com.c6bank.app", "C6 Bank"},
            {"com.picpay", "PicPay"},
            {"com.mercadolibre", "Mercado Pago"},
            {"br.com.neon", "Neon"},
            {"br.com.original.bank", "Original"},
            {"br.com.sicoobnet", "Sicoob"},
            {"br.com.sicredi.app", "Sicredi"},
            {"br.com.banrisul", "Banrisul"},
            {"br.com.next", "next"},
            {"br.com.uol.ps.myaccount", "PagBank"},
            {"com.btgpactual.banking", "BTG"},
            {"br.com.agi", "Agibank"},
    };
    private void abrirAppBanco(String codigo, boolean boleto) {
        List<String[]> instalados = new ArrayList<>();
        java.util.Set<String> nomesVistos = new java.util.HashSet<>();
        for (String[] banco : BANCOS) {
            Intent launch = getPackageManager().getLaunchIntentForPackage(banco[0]);
            if (launch != null && nomesVistos.add(banco[1]))
                instalados.add(new String[]{banco[0], banco[1]});
        }
        String instrucao = boleto
                ? "Linha digitável copiada! No app do banco: Pagamentos → Boleto → "
                        + "colar a linha digitável."
                : "Código Pix copiado! No app do banco: Pix → Copia e Cola → colar.";
        if (instalados.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Código copiado ✓")
                    .setMessage(instrucao + "\n\nAbra o app do seu banco, pague e "
                            + "volte aqui — o Erpocket pergunta se pagou e dá baixa.")
                    .setPositiveButton("Entendi", (d, w) -> prefs().edit()
                            .remove("pagamento_aguardando_confirmacao")
                            .remove("pagamento_aguardando_desde").apply())
                    .show();
            return;
        }
        String[] nomes = new String[instalados.size()];
        for (int i = 0; i < instalados.size(); i++) nomes[i] = instalados.get(i)[1];
        new AlertDialog.Builder(this)
                .setTitle("Abrir qual banco?")
                .setMessage(instrucao)
                .setItems(nomes, (d, qual) -> {
                    Intent launch = getPackageManager()
                            .getLaunchIntentForPackage(instalados.get(qual)[0]);
                    try {
                        startActivity(launch);
                        aviso("Código copiado — cole no " + nomes[qual] + " e pague. "
                                + "Depois volte aqui. ✓");
                    } catch (Exception e) {
                        aviso("Não consegui abrir o " + nomes[qual]
                                + ". Abra manualmente — o código já está copiado.");
                    }
                })
                .setNegativeButton("Agora não", (d, w) -> prefs().edit()
                        .remove("pagamento_aguardando_confirmacao")
                        .remove("pagamento_aguardando_desde").apply())
                .show();
    }
    /** Ao voltar do banco, pergunta se pagou e dá baixa com comprovante. */
    @Override protected void onResume() {
        super.onResume();
        long id = prefs().getLong("pagamento_aguardando_confirmacao", 0);
        long desde = prefs().getLong("pagamento_aguardando_desde", 0);
        if (id <= 0 || System.currentTimeMillis() - desde < 3000) return;
        prefs().edit().remove("pagamento_aguardando_confirmacao")
                .remove("pagamento_aguardando_desde").apply();
        Db.Pagamento pg = db.pagamentoPorId(id);
        if (pg == null || !"aguardando".equals(pg.status)) return;
        Db.Lancamento l = pg.lancamentoId > 0 ? db.lancamentoPorId(pg.lancamentoId) : null;
        new AlertDialog.Builder(this)
                .setTitle("Pagou?")
                .setMessage((l == null ? "Pagamento" : l.descricao) + " • " + brl(pg.valor)
                        + "\n\nSe o pagamento foi feito no banco, confirmo aqui e "
                        + "dou baixa na conta.")
                .setPositiveButton("Sim, dar baixa ✓", (d, w) -> {
                    if (barrarSomenteLeitura()) return;
                    db.confirmarPagamento(pg.id, null);
                    if (l != null) db.avancarEtapa(l.id, "concluido");
                    aviso("Pago e baixado! ✓");
                    mostrar(telaAtual);
                })
                .setNeutralButton("Anexar comprovante e dar baixa", (d, w) -> {
                    if (barrarSomenteLeitura()) return;
                    pagamentoComprovanteId = pg.id;
                    escolherComprovante();
                })
                .setNegativeButton("Ainda não", null)
                .show();
    }
    /** Histórico de cobranças/pagamentos de uma conta, no detalhe. */
    private void adicionarHistoricoPagamentos(Db.Lancamento l) {
        List<Db.Pagamento> lista = db.pagamentosDoLancamento(l.id);
        if (lista.isEmpty()) return;
        content.addView(texto("Cobranças e pagamentos", 17, true, ON_SURFACE));
        for (Db.Pagamento pg : lista) {
            LinearLayout c = card(SURFACE, 16);
            String tipoNome = "cobranca_pix".equals(pg.tipo) ? "Cobrança Pix gerada"
                    : "boleto".equals(pg.tipo) ? "Boleto direcionado ao banco"
                    : "Pagamento Pix direcionado ao banco";
            String statusNome = "confirmado".equals(pg.status) ? "confirmado ✓"
                    : "cancelado".equals(pg.status) ? "cancelado" : "aguardando";
            c.addView(texto(tipoNome + " • " + brl(pg.valor), 14, true, ON_SURFACE));
            c.addView(texto("Gerado em " + formatarData(pg.dataCriacao) + " • " + statusNome
                    + ("confirmado".equals(pg.status) && pg.dataConfirmacao != null
                            && !pg.dataConfirmacao.isEmpty()
                            ? " em " + formatarData(pg.dataConfirmacao) : "")
                    + (pg.comprovanteNome != null && !pg.comprovanteNome.isEmpty()
                            ? " • comprovante: " + nomeAnexoBonito(pg.comprovanteNome) : ""),
                    12, false, ON_SURFACE_VARIANT));
            if ("aguardando".equals(pg.status) && !l.pago) {
                c.addView(espaco(6));
                LinearLayout lb = linha();
                if ("cobranca_pix".equals(pg.tipo)) {
                    lb.addView(pill("Ver QR / código", SURFACE, PRIMARY,
                            v -> dialogoCobranca(pg, "Cobrança Pix", l.descricao)));
                    View esp = espaco(0);
                    esp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
                    lb.addView(esp);
                    lb.addView(pill("Confirmar recebimento", SURFACE, PRIMARY,
                            v -> confirmarRecebimento(pg)));
                } else {
                    lb.addView(pill("Copiar código", SURFACE, PRIMARY,
                            v -> copiarTexto("pagamento", pg.codigo, "Código copiado! ✓")));
                    View esp = espaco(0);
                    esp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
                    lb.addView(esp);
                    lb.addView(pill("Já paguei, dar baixa", SURFACE, PRIMARY, v ->
                                confirmarBaixa("Dar baixa nesta conta?",
                                        l.descricao + " • " + brl(pg.valor) + "\n\n"
                                                + "Confirme só se o pagamento já saiu da sua conta.",
                                        () -> {
                                            db.confirmarPagamento(pg.id, null);
                                            db.avancarEtapa(l.id, "concluido");
                                            aviso("Pago e baixado! ✓");
                                            mostrar("contas");
                                        })));
                }
                c.addView(rolavel(lb));
            }
            content.addView(c);
        }
    }

    // ---------- backup: exportar / compartilhar / importar ----------
    private String gerarBackupJson() {
        try {
            return Backup.exportar(db, prefs(), pastaAnexos());
        } catch (Exception e) {
            aviso("Não consegui gerar o backup. Tente de novo.");
            return null;
        }
    }
    /** Exportar: pede a senha, cifra e o usuário escolhe a pasta. */
    private void exportarBackup() {
        dialogoSenhaExportar(false);
    }
    /** Compartilhar: pede a senha, cifra e compartilha o arquivo protegido. */
    private void compartilharBackup() {
        dialogoSenhaExportar(true);
    }

    private EditText campoSenhaBackup(String dica) {
        EditText e = campo(dica, false);
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    /**
     * Senha do backup exportado/compartilhado (com confirmação).
     * Sem senha não sai arquivo: é a proteção contra mandar sem querer.
     */
    private void dialogoSenhaExportar(boolean compartilhar) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto("O backup vai protegido por senha. Se o arquivo "
                + "for parar na mão de outra pessoa, ela não consegue abrir. "
                + "Guarde a senha: esqueceu, o backup não abre — não tem "
                + "como recuperar.", 14, false, ON_SURFACE_VARIANT));
        EditText senha = campoSenhaBackup("Senha do backup (mínimo 6 caracteres)");
        EditText confirma = campoSenhaBackup("Repita a senha");
        form.addView(senha);
        form.addView(confirma);
        TextView erro = erroForm();
        form.addView(erro);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Proteger backup com senha")
                .setView(form)
                .setPositiveButton(compartilhar ? "Proteger e compartilhar"
                        : "Proteger e salvar", null)
                .setNegativeButton("Cancelar", (d, w) -> cancelarExportacao())
                .setOnCancelListener(d -> cancelarExportacao())
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String s1 = senha.getText().toString();
                    String s2 = confirma.getText().toString();
                    if (s1.length() < 6) {
                        mostrarErro(erro, "Senha muito curta: use pelo menos "
                                + "6 caracteres (uma frase que só você sabe "
                                + "é ainda melhor).");
                        return;
                    }
                    if (!s1.equals(s2)) {
                        mostrarErro(erro, "As senhas não são iguais. Confira "
                                + "e tente de novo.");
                        return;
                    }
                    String json = gerarBackupJson();
                    if (json == null) return;
                    dlg.dismiss();
                    aviso("Protegendo o backup…");
                    new Thread(() -> {
                        try {
                            exportacaoPendente =
                                    CriptoBackup.cifrarComSenha(json, s1);
                            runOnUiThread(() -> {
                                if (compartilhar) compartilharProtegido();
                                else salvarProtegido();
                            });
                        } catch (Exception e) {
                            runOnUiThread(() -> aviso(
                                    "Não consegui proteger o backup. Tente de novo."));
                        }
                    }).start();
                }));
        dlg.show();
    }

    private void cancelarExportacao() {
        exportacaoPendente = null;
        if (importacaoPendente != null) confirmarImportacao();
        if (resetAposExportar) {
            resetAposExportar = false;
            dialogoReset2();
        }
    }

    private void salvarProtegido() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, Backup.nomeArquivoProtegido());
        try {
            startActivityForResult(i, REQ_EXPORTAR);
        } catch (Exception e) {
            exportacaoPendente = null;
            aviso("Não achei um app de arquivos para salvar. Use Compartilhar backup.");
        }
    }

    private void compartilharProtegido() {
        if (exportacaoPendente == null) return;
        try {
            File pasta = new File(getCacheDir(), "backups");
            if (!pasta.exists()) pasta.mkdirs();
            File arquivo = new File(pasta, Backup.nomeArquivoProtegido());
            try (FileOutputStream out = new FileOutputStream(arquivo)) {
                out.write(exportacaoPendente.getBytes(StandardCharsets.UTF_8));
            }
            exportacaoPendente = null;
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_STREAM, BackupProvider.uriPara(arquivo));
            i.putExtra(Intent.EXTRA_SUBJECT, "Backup do Erpocket (protegido por senha)");
            i.putExtra(Intent.EXTRA_TEXT,
                    "Backup do Erpocket, protegido por senha — guarde este arquivo. "
                    + "Para restaurar: Erpocket → Configurações → Importar backup "
                    + "e digite a senha do backup.");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Compartilhar backup"));
        } catch (Exception e) {
            exportacaoPendente = null;
            aviso("Não consegui compartilhar. Use Exportar backup.");
        }
    }

    /** Senha do backup na nuvem: definida uma vez, rotina segue sozinha. */
    private void dialogoSenhaBackupNuvem() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto("O backup que sobe pra nuvem vai cifrado com esta "
                + "senha. Ela fica guardada só neste aparelho (cifrada) pra "
                + "rotina diária não te travar. Num aparelho novo, você digita "
                + "a senha pra restaurar. Esqueceu, o backup da nuvem não "
                + "abre — anote em lugar seguro.", 14, false, ON_SURFACE_VARIANT));
        EditText senha = campoSenhaBackup("Senha do backup (mínimo 6 caracteres)");
        EditText confirma = campoSenhaBackup("Repita a senha");
        form.addView(senha);
        form.addView(confirma);
        TextView erro = erroForm();
        form.addView(erro);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(sync.temSenhaBackupNuvem()
                        ? "Trocar a senha do backup" : "Senha do backup na nuvem")
                .setView(form)
                .setPositiveButton("Salvar senha", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String s1 = senha.getText().toString();
                    if (s1.length() < 6) {
                        mostrarErro(erro, "Senha muito curta: use pelo menos "
                                + "6 caracteres.");
                        return;
                    }
                    if (!s1.equals(confirma.getText().toString())) {
                        mostrarErro(erro, "As senhas não são iguais. Confira "
                                + "e tente de novo.");
                        return;
                    }
                    try {
                        sync.definirSenhaBackupNuvem(s1);
                        dlg.dismiss();
                        aviso("Senha do backup salva ✓ O backup na nuvem já "
                                + "sobe protegido.");
                        mostrar("config");
                    } catch (Exception e) {
                        mostrarErro(erro, "Não consegui guardar a senha "
                                + "neste aparelho. Tente de novo.");
                    }
                }));
        dlg.show();
    }

    /**
     * Ponto único de entrada de qualquer backup (arquivo, nuvem ou
     * cópia do aparelho): cifrado pede senha, antigo sem senha avisa.
     */
    private void processarTextoBackup(String texto) {
        if (CriptoBackup.ehDoAparelho(texto)) {
            try {
                importacaoSemSenha = false;
                importacaoPendente = Backup.ler(sync.decifrarBackupLocal(texto));
                confirmarImportacao();
            } catch (Exception e) {
                aviso("Essa cópia é de outro aparelho e não abre aqui. "
                        + "Nada foi alterado.");
            }
            return;
        }
        if (CriptoBackup.ehCifradoComSenha(texto)) {
            String guardada = sync.senhaBackupNuvem();
            if (!guardada.isEmpty()) {
                new Thread(() -> {
                    try {
                        String json = CriptoBackup.decifrarComSenha(texto, guardada);
                        Backup.Dados dados = Backup.ler(json);
                        runOnUiThread(() -> {
                            importacaoSemSenha = false;
                            importacaoPendente = dados;
                            confirmarImportacao();
                        });
                    } catch (Exception e) {
                        runOnUiThread(() -> dialogoSenhaImportar(texto, null));
                    }
                }).start();
            } else {
                dialogoSenhaImportar(texto, null);
            }
            return;
        }
        // backup antigo, sem senha: importa, mas avisando
        try {
            importacaoSemSenha = true;
            importacaoPendente = Backup.ler(texto);
            confirmarImportacao();
        } catch (IllegalArgumentException e) {
            importacaoPendente = null;
            new AlertDialog.Builder(this)
                    .setTitle("Não deu para importar")
                    .setMessage(e.getMessage())
                    .setPositiveButton("Entendi", null)
                    .show();
        }
    }

    private void dialogoSenhaImportar(String envelope, String erroAnterior) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto("Este backup está protegido por senha. Digite a "
                + "senha que você criou ao exportar.", 14, false, ON_SURFACE_VARIANT));
        EditText senha = campoSenhaBackup("Senha do backup");
        form.addView(senha);
        TextView erro = erroForm();
        form.addView(erro);
        if (erroAnterior != null) mostrarErro(erro, erroAnterior);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Backup protegido")
                .setView(form)
                .setPositiveButton("Abrir backup", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String s = senha.getText().toString();
                    if (s.isEmpty()) {
                        mostrarErro(erro, "Digite a senha do backup.");
                        return;
                    }
                    dlg.dismiss();
                    aviso("Abrindo o backup…");
                    new Thread(() -> {
                        try {
                            String json = CriptoBackup.decifrarComSenha(envelope, s);
                            Backup.Dados dados = Backup.ler(json);
                            runOnUiThread(() -> {
                                importacaoSemSenha = false;
                                importacaoPendente = dados;
                                confirmarImportacao();
                            });
                        } catch (CriptoBackup.SenhaErrada e) {
                            runOnUiThread(() ->
                                    dialogoSenhaImportar(envelope, e.getMessage()));
                        } catch (IllegalArgumentException e) {
                            runOnUiThread(() -> new AlertDialog.Builder(this)
                                    .setTitle("Não deu para importar")
                                    .setMessage(e.getMessage())
                                    .setPositiveButton("Entendi", null)
                                    .show());
                        }
                    }).start();
                }));
        dlg.show();
    }
    /** Importar: usuário escolhe o arquivo; validação e confirmação depois. */
    private void importarBackup() {
        if (barrarSomenteLeitura()) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain", "application/octet-stream"});
        try {
            startActivityForResult(i, REQ_IMPORTAR);
        } catch (Exception e) {
            aviso("Não achei um app de arquivos para abrir o backup.");
        }
    }

    @Override protected void onActivityResult(int req, int resultado, Intent dados) {
        super.onActivityResult(req, resultado, dados);
        if (resultado != RESULT_OK || dados == null || dados.getData() == null) {
            if (req == REQ_EXPORTAR) exportacaoPendente = null;
            if (req == REQ_EXPORTAR && importacaoPendente != null)
                confirmarImportacao(); // desistiu de exportar; volta à confirmação
            if (req == REQ_EXPORTAR && resetAposExportar) {
                resetAposExportar = false;
                dialogoReset2(); // desistiu de exportar; volta ao reset
            }
            return;
        }
        Uri uri = dados.getData();
        if (req == REQ_COMPROVANTE) {
            if (barrarSomenteLeitura()) { pagamentoComprovanteId = 0; return; }
            Db.Pagamento pg = db.pagamentoPorId(pagamentoComprovanteId);
            pagamentoComprovanteId = 0;
            if (pg == null) return;
            try {
                String nomeOriginal = nomeDoArquivo(uri);
                String seguro = nomeOriginal.replaceAll("[^A-Za-z0-9._-]", "_");
                String nomeFinal = "comp" + pg.id + "_" + seguro;
                File destino = new File(pastaAnexos(), nomeFinal);
                try (InputStream in = getContentResolver().openInputStream(uri);
                     FileOutputStream out = new FileOutputStream(destino)) {
                    byte[] pedaco = new byte[8192];
                    int n;
                    while ((n = in.read(pedaco)) > 0) out.write(pedaco, 0, n);
                }
                db.confirmarPagamento(pg.id, nomeFinal);
                if ("cobranca_pix".equals(pg.tipo)) {
                    darBaixaDaCobranca(pg);
                } else {
                    if (pg.lancamentoId > 0) db.avancarEtapa(pg.lancamentoId, "concluido");
                    aviso("Pago, com comprovante guardado! ✓");
                    mostrar(telaAtual);
                }
            } catch (Exception e) {
                aviso("Não consegui anexar o comprovante. Tente outro arquivo.");
            }
        } else if (req == REQ_ANEXO) {
            if (barrarSomenteLeitura()) return;
            Db.Lancamento l = db.lancamentoPorId(contaDetalheId);
            if (l == null) return;
            try {
                String nomeOriginal = nomeDoArquivo(uri);
                String seguro = nomeOriginal.replaceAll("[^A-Za-z0-9._-]", "_");
                String nomeFinal = l.id + "_" + seguro;
                File destino = new File(pastaAnexos(), nomeFinal);
                try (InputStream in = getContentResolver().openInputStream(uri);
                     FileOutputStream out = new FileOutputStream(destino)) {
                    byte[] pedaco = new byte[8192];
                    int n;
                    while ((n = in.read(pedaco)) > 0) out.write(pedaco, 0, n);
                }
                db.definirAnexo(l.id, nomeFinal);
                if (indiceEtapa(l.etapa) < 1) db.avancarEtapa(l.id, "nota");
                aviso("Nota anexada! 📎");
                mostrar("conta_detalhe");
            } catch (Exception e) {
                aviso("Não consegui anexar esse arquivo. Tente outro.");
            }
        } else if (req == REQ_EXPORTAR) {
            if (exportacaoPendente == null) return;
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                out.write(exportacaoPendente.getBytes(StandardCharsets.UTF_8));
                aviso("Backup protegido salvo! Guarde o arquivo e a senha. ✓");
            } catch (Exception e) {
                aviso("Não consegui salvar nessa pasta. Tente outra ou use Compartilhar.");
            }
            exportacaoPendente = null;
            if (importacaoPendente != null) confirmarImportacao();
            if (resetAposExportar) {
                resetAposExportar = false;
                dialogoReset2(); // backup guardado; segue o reset
            }
        } else if (req == REQ_EXTRATO) {
            if (barrarSomenteLeitura()) return;
            try {
                confirmarImportacaoExtrato(lerTexto(uri));
            } catch (Exception e) {
                aviso("Não consegui ler esse arquivo. Exporte o extrato em CSV e tente de novo.");
            }
        } else if (req == REQ_IMPORTAR) {
            if (barrarSomenteLeitura()) return;
            try {
                processarTextoBackup(lerTexto(uri)); // valida tudo antes
            } catch (Exception e) {
                importacaoPendente = null;
                aviso("Não consegui ler esse arquivo. Tente de novo.");
            }
        }
    }
    private String nomeDoArquivo(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (i >= 0 && c.getString(i) != null) return c.getString(i);
            }
        } catch (Exception ignored) { }
        String seg = uri.getLastPathSegment();
        return seg == null ? "nota-fiscal" : seg;
    }
    private String lerTexto(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] pedaco = new byte[8192];
            int n;
            while ((n = in.read(pedaco)) > 0) {
                buffer.write(pedaco, 0, n);
                if (buffer.size() > 20 * 1024 * 1024)
                    throw new IllegalArgumentException(
                            "Esse arquivo é grande demais para ser um backup do Erpocket.");
            }
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    // ---------- reset de fábrica (Configurações → Backup) ----------
    private void dialogoReset1() {
        if (barrarSomenteLeitura()) return;
        int[] n = db.contagens();
        new AlertDialog.Builder(this)
                .setTitle("⚠ Apagar todos os dados?")
                .setMessage("Isso apaga deste aparelho, sem desfazer:\n\n"
                        + "• " + n[0] + " itens do catálogo\n"
                        + "• " + n[1] + " clientes\n"
                        + "• " + n[2] + " lançamentos (dinheiro, contas, histórico)\n"
                        + "• " + n[3] + " pedidos\n"
                        + "• notas fiscais anexadas e ajustes (meta, promoção, avisos)\n\n"
                        + "Se quiser guardar, exporte o backup antes — você volta "
                        + "pra esta confirmação depois de salvar.")
                .setPositiveButton("Continuar", (d, w) -> dialogoReset2())
                .setNeutralButton("Exportar backup antes", (d, w) -> {
                    resetAposExportar = true;
                    exportarBackup();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }
    private void dialogoReset2() {
        if (barrarSomenteLeitura()) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.addView(texto("Como você quer recomeçar?", 14, true, ON_SURFACE));
        final boolean[] comExemplos = {false};
        LinearLayout opcoes = linha();
        TextView opVazio = chip("Começar vazio", true, null);
        TextView opExemplos = chip("Com dados de exemplo", false, null);
        Runnable pintarOpcoes = () -> {
            opVazio.setBackground(rounded(comExemplos[0] ? SURFACE : MENTA_CLARA, 999,
                    comExemplos[0] ? OUTLINE_VARIANT : PRIMARY_CONTAINER, 1));
            opVazio.setTextColor(comExemplos[0] ? ON_SURFACE_VARIANT : PRIMARY);
            opExemplos.setBackground(rounded(comExemplos[0] ? MENTA_CLARA : SURFACE, 999,
                    comExemplos[0] ? PRIMARY_CONTAINER : OUTLINE_VARIANT, 1));
            opExemplos.setTextColor(comExemplos[0] ? PRIMARY : ON_SURFACE_VARIANT);
        };
        opVazio.setOnClickListener(v -> { comExemplos[0] = false; pintarOpcoes.run(); });
        opExemplos.setOnClickListener(v -> { comExemplos[0] = true; pintarOpcoes.run(); });
        opcoes.addView(opVazio);
        opcoes.addView(opExemplos);
        form.addView(rolavel(opcoes));
        form.addView(espaco(8));
        form.addView(texto("Para confirmar, digite APAGAR:", 14, true, ERROR));
        EditText confirmacao = campo("APAGAR", false);
        confirmacao.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        form.addView(confirmacao);
        TextView erro = erroForm();
        form.addView(erro);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("⚠ Última confirmação")
                .setView(form)
                .setPositiveButton("Apagar tudo", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dlg.setOnShowListener(d -> {
            android.widget.Button btn = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            btn.setTextColor(ERROR);
            btn.setEnabled(false);
            confirmacao.addTextChangedListener(simples(t ->
                    btn.setEnabled("APAGAR".equals(t.trim()))));
            btn.setOnClickListener(v -> {
                if (!"APAGAR".equals(confirmacao.getText().toString().trim())) {
                    mostrarErro(erro, "Digite APAGAR para confirmar.");
                    return;
                }
                try {
                    executarReset(comExemplos[0]);
                    dlg.dismiss();
                } catch (Exception e) {
                    mostrarErro(erro, "Não consegui apagar agora. Tente de novo.");
                }
            });
        });
        dlg.show();
    }
    private void executarReset(boolean comExemplos) {
        if (barrarSomenteLeitura()) return;
        db.apagarTudo();
        // anexos internos e backups temporários fora também
        apagarPasta(pastaAnexos());
        apagarPasta(new File(getCacheDir(), "backups"));
        prefs().edit().clear()
                .putBoolean("exemplos_apagados", !comExemplos)
                .apply();
        if (comExemplos) db.semearExemplos();
        // estado de tela limpo, como recém-instalado
        pilha.clear();
        periodo = 2;
        filtroRetorno = "todos";
        filtroCatalogo = "todos";
        buscaCatalogo = "";
        abaCatalogo = "itens";
        buscaClientesCatalogo = "";
        clienteFichaOrigem = "clientes";
        filtroClientes = "todos";
        buscaClientes = "";
        tipoLanc = "produto";
        lancNome = ""; lancCusto = ""; lancPreco = "";
        qtdLanc = 1;
        lancClienteSel = 0;
        lancAplicarPremio = false;
        clienteFichaId = 0;
        contaDetalheId = 0;
        pedidoDetalheId = 0;
        importacaoPendente = null;
        resetAposExportar = false;
        pagamentoComprovanteId = 0;
        aviso(comExemplos
                ? "Tudo apagado. Recomeçando com dados de exemplo. 🌱"
                : "Tudo apagado. Recomeçando do zero. 🌱");
        mostrar("relatorios");
    }
    private void apagarPasta(File pasta) {
        try {
            File[] arquivos = pasta.listFiles();
            if (arquivos != null)
                for (File f : arquivos) {
                    if (f.isDirectory()) apagarPasta(f);
                    f.delete();
                }
        } catch (Exception ignored) { }
    }

    private void confirmarImportacao() {
        if (importacaoPendente == null) return;
        Backup.Dados d = importacaoPendente;
        new AlertDialog.Builder(this)
                .setTitle("Importar este backup?")
                .setMessage(d.resumo()
                        + (importacaoSemSenha
                            ? "\n\n⚠ Este é um backup antigo, sem senha: "
                            + "qualquer pessoa com o arquivo consegue ler os "
                            + "dados. Depois de importar, exporte um novo "
                            + "backup protegido e apague o antigo."
                            : "")
                        + "\n\nAtenção: os dados atuais deste aparelho serão "
                        + "substituídos pelos do backup. Isso não tem desfazer.")
                .setPositiveButton("Substituir e importar", (dlg, w) -> aplicarImportacao())
                .setNeutralButton("Exportar atual antes", (dlg, w) -> exportarBackup())
                .setNegativeButton("Cancelar", (dlg, w) -> importacaoPendente = null)
                .show();
    }
    private void aplicarImportacao() {
        if (barrarSomenteLeitura()) return;
        Backup.Dados d = importacaoPendente;
        importacaoPendente = null;
        if (d == null) return;
        try {
            db.substituirTudo(d.produtos, d.clientes, d.lancamentos, d.pedidos,
                    d.fornecedores, d.historico, d.resgates, d.pedidosMarket,
                    d.pagamentos, d.contratos);
            // anexos antigos saem; entram só os que vieram no backup
            apagarPasta(pastaAnexos());
            // restaura anexos de nota fiscal que vieram no backup
            for (Map.Entry<String, String> e : d.anexos.entrySet()) {
                try {
                    String seguro = e.getKey().replaceAll("[^A-Za-z0-9._-]", "_");
                    byte[] bytes = android.util.Base64.decode(e.getValue(),
                            android.util.Base64.DEFAULT);
                    try (FileOutputStream out = new FileOutputStream(
                            new File(pastaAnexos(), seguro))) {
                        out.write(bytes);
                    }
                } catch (Exception ignored) { }
            }
            SharedPreferences.Editor ed = prefs().edit();
            if (!d.nomeNegocio.isEmpty()) ed.putString("nome_negocio", d.nomeNegocio);
            if (d.metaMes > 0) ed.putFloat("meta_mes", (float) d.metaMes);
            ed.putBoolean("exemplos_apagados", d.exemplosApagados);
            for (Map.Entry<String, Object> e : d.configExtra.entrySet()) {
                Object v = e.getValue();
                if (v instanceof Boolean) ed.putBoolean(e.getKey(), (Boolean) v);
                else if (v instanceof Integer) ed.putInt(e.getKey(), (Integer) v);
                else if (v instanceof Double) ed.putFloat(e.getKey(), ((Double) v).floatValue());
                else if (v instanceof String) ed.putString(e.getKey(), (String) v);
            }
            ed.apply();
            aviso("Backup importado! Tudo de volta. 🎉");
            mostrar("relatorios");
        } catch (Exception e) {
            new AlertDialog.Builder(this)
                    .setTitle("Não deu para importar")
                    .setMessage("Algo falhou no meio do caminho, mas fique tranquilo: "
                            + "seus dados atuais não foram alterados.")
                    .setPositiveButton("Entendi", null)
                    .show();
        }
    }
}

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

/**
 * Erpocket v0.3 — design "Warm Clarity" (Google Stitch).
 * Telas: Relatórios, Lançamento Rápido, Gestão de Clientes, Catálogo e
 * Configurações (backup exportável/importável). Layout responsivo e
 * animações leves; Radar MEI, calculadora e lançamentos seguem acessíveis.
 */
public class MainActivity extends Activity {

    private Db db;
    private ScrollView scrollView;
    private LinearLayout content;
    private LinearLayout navBar;
    private String telaAtual = "relatorios";

    // estado de tela
    private int periodo = 2;               // 0 hoje, 1 7 dias, 2 este mês
    private String filtroRetorno = "todos"; // todos | produto | servico
    private String filtroCatalogo = "todos";
    private String buscaCatalogo = "";
    private String filtroClientes = "todos"; // todos | aberto | emdia
    private String buscaClientes = "";
    private String tipoLanc = "produto";    // produto | servico | despesa
    private int margemSel = 45;
    private String pagamentoSel = "Pix";
    private int qtdLanc = 1;
    private String lancNome = "", lancCusto = "", lancPreco = "";
    private double precificarCusto = 0;
    private Backup.Dados importacaoPendente; // aguardando confirmação/exportação prévia

    private static final int REQ_EXPORTAR = 1001;
    private static final int REQ_IMPORTAR = 1002;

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
        if (db.vazio() && !prefs().getBoolean("exemplos_apagados", false)) db.semearExemplos();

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
        mostrar("relatorios");
    }

    private void mostrar(String tela) {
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
            case "dinheiro": telaDinheiro(); break;
            case "precificar": telaPrecificar(); break;
            case "mei": telaMei(); break;
            case "config": telaConfig(); break;
            default: telaRelatorios();
        }
        animarEntrada();
    }

    // ---------- bottom nav (Relatórios / Lançar / Catálogo) ----------
    private TextView navRelIcon, navRelLabel, navCatIcon, navCatLabel;
    private LinearLayout montarNav() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Color.WHITE);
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
        try { return Double.parseDouble(e.getText().toString().trim().replace(",", ".")); }
        catch (Exception ex) { return 0; }
    }
    private double parseNum(String s) {
        try { return Double.parseDouble(s.trim().replace(",", ".")); }
        catch (Exception ex) { return 0; }
    }
    private String pct(double v) { return String.format(new Locale("pt", "BR"), "%.0f%%", v); }

    /** Topo das telas principais: logo + ERPOCKET + negócio + botão + Lançar. */
    private View topoPrincipal() {
        LinearLayout topo = linha();
        TextView logo = texto("▦", 22, true, Color.WHITE);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(rounded(ON_PRIMARY_CONTAINER, 12, 0, 0));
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
        voltar.setOnClickListener(v -> mostrar(destinoVoltar));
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
        linhaTopo.addView(texto("Seu lucro livre", 15, true, PRIMARY_CONTAINER),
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
                13, false, PRIMARY_CONTAINER));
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
                13, false, PRIMARY_CONTAINER));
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
        for (Db.Produto p : db.produtos())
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
        for (Db.Produto p : db.produtos())
            if (filtroRetorno.equals("todos") || filtroRetorno.equals(p.tipo)) itens.add(p);
        Collections.sort(itens, (a, b) -> Double.compare(retorno(b), retorno(a)));
        if (itens.isEmpty())
            content.addView(texto("Nada por aqui ainda. Lance sua primeira venda no botão +.", 14, false, ON_SURFACE_VARIANT));
        int mostrados = 0;
        for (Db.Produto p : itens) {
            if (mostrados++ >= 5) break;
            content.addView(linhaRetorno(p));
        }

        // acessos discretos (funções da v0.1 que não têm aba)
        content.addView(espaco(10));
        LinearLayout atalhos = linha();
        atalhos.addView(chip("Meu dinheiro", false, v -> mostrar("dinheiro")));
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
        for (Db.Produto p : db.produtos()) if (p.preco > 0) { soma += p.margem(); n++; }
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
        c.addView(textoUmaLinha(sub, 12, false, OUTLINE));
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
        TextView v2 = texto(q > 0 ? q + " vendidos" : "lucro/venda", 12, false, OUTLINE);
        v2.setGravity(Gravity.END);
        valores.addView(v1); valores.addView(v2);
        l.addView(valores);
        c.addView(l);
        return c;
    }
    private void dialogoMeta(double atual) {
        EditText campoMeta = campo("Ex.: 3000", true);
        campoMeta.setText(String.format(Locale.US, "%.0f", atual));
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        form.addView(texto("Quanto você quer lucrar por mês?", 14, false, ON_SURFACE_VARIANT));
        form.addView(campoMeta);
        new AlertDialog.Builder(this)
                .setTitle("Meta do mês")
                .setView(form)
                .setPositiveButton("Salvar", (d, w) -> {
                    double m = lerNumero(campoMeta);
                    if (m > 0) prefs().edit().putFloat("meta_mes", (float) m).apply();
                    mostrar(telaAtual);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }
    private void confirmarApagarExemplos() {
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

        content.addView(espaco(8));
        content.addView(texto("Forma de pagamento", 14, true, ON_SURFACE));
        LinearLayout pagamentos = linha();
        for (String forma : new String[]{"Pix", "Cartão (4,5%)", "Dinheiro"}) {
            String chave = forma.startsWith("Cartão") ? "Cartão" : forma;
            pagamentos.addView(chip(forma, pagamentoSel.equals(chave), v -> {
                pagamentoSel = chave;
                mostrar("lancar");
            }));
        }
        content.addView(rolavel(pagamentos));
        if (pagamentoSel.equals("Cartão") && !despesa)
            content.addView(texto("A taxa de 4,5% já sai do valor que entra no seu lucro.",
                    12, false, ON_SURFACE_VARIANT));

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
            Db.Produto item = db.produtoPorNome(n);
            if (item == null) {
                long id = db.addProduto(n, c, p, 0, tipoLanc);
                item = db.produtoPorNome(n);
                if (item == null) { aviso("Não consegui salvar. Tente de novo."); return; }
                item.id = id;
            } else {
                db.atualizarProduto(item.id, c, p);
                item.custo = c; item.preco = p;
            }
            double taxa = pagamentoSel.equals("Cartão") ? 4.5 : 0;
            double recebido = db.vender(item, qtdLanc, null, true, pagamentoSel, taxa);
            aviso("Venda de " + brl(recebido) + " registrada! 🎉");
        }
        lancNome = ""; lancCusto = ""; lancPreco = ""; qtdLanc = 1;
        mostrar("relatorios");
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
                "relatorios", pill("+ Novo", PRIMARY, Color.WHITE, v -> dialogoCliente())));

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
            if (!termo.isEmpty()) {
                String alvo = (cc.cliente.nome + " " + (cc.item == null ? "" : cc.item)).toLowerCase(Locale.ROOT);
                if (!alvo.contains(termo)) continue;
            }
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
            lb.addView(pill("Dar baixa", SURFACE, PRIMARY, v -> {
                db.darBaixaSemCliente();
                aviso("Recebido! ✓");
                mostrar("clientes");
            }));
            c.addView(lb);
            lista.addView(c);
        }
        if (mostrados == 0 && semCliente <= 0)
            lista.addView(texto("Nenhum cliente aqui. Toque em + Novo para cadastrar.",
                    14, false, ON_SURFACE_VARIANT));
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
        String detalhe = cc.item != null ? cc.item
                : (cc.cliente.telefone != null && !cc.cliente.telefone.isEmpty() ? cc.cliente.telefone : "Sem pendências");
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
            rodape.addView(pill("Dar baixa", SURFACE, PRIMARY, v -> {
                db.darBaixaCliente(cc.cliente.id);
                aviso("Recebido de " + cc.cliente.nome + "! ✓");
                mostrar("clientes");
            }));
        }
        c.addView(rodape);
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
    private void dialogoCliente() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText nome = campo("Nome do cliente", false);
        EditText tel = campo("Telefone / WhatsApp", false);
        tel.setInputType(InputType.TYPE_CLASS_PHONE);
        EditText doc = campo("CPF ou CNPJ (opcional)", false);
        form.addView(nome); form.addView(tel); form.addView(doc);
        new AlertDialog.Builder(this)
                .setTitle("Novo cliente")
                .setView(form)
                .setPositiveButton("Salvar", (d, w) -> {
                    if (nome.getText().toString().trim().isEmpty()) { aviso("Dê um nome ao cliente"); return; }
                    db.addCliente(nome.getText().toString().trim(),
                            tel.getText().toString().trim(), doc.getText().toString().trim());
                    aviso("Cliente salvo!");
                    mostrar("clientes");
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------- 4. Catálogo ----------
    private void telaCatalogo() {
        content.addView(topoPrincipal());
        List<Db.Produto> todos = db.produtos();
        content.addView(texto("Catálogo", 22, true, ON_SURFACE));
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

        // alerta gentil de estoque baixo (≤5)
        List<Db.Produto> baixos = new ArrayList<>();
        for (Db.Produto p : todos) if (!p.servico() && p.estoque <= 5) baixos.add(p);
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
        LinearLayout lb = linha();
        lb.addView(pill("+ Novo item", SURFACE, PRIMARY, v -> dialogoProduto()));
        content.addView(lb);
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
        rodape.addView(pill("Vender", SURFACE, PRIMARY, v -> dialogoVender(p)));
        c.addView(rodape);
        return c;
    }
    private void dialogoVender(Db.Produto p) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        form.addView(texto(p.nome + " — " + brl(p.preco)
                + (p.servico() ? "" : " (estoque " + p.estoque + ")"), 15, true, ON_SURFACE));
        form.addView(texto("Quantidade", 13, true, ON_SURFACE_VARIANT));
        EditText qtd = campo("1", true);
        qtd.setText("1");
        form.addView(qtd);
        List<Db.Cliente> clientes = db.clientes();
        form.addView(texto("Cliente (opcional)", 13, true, ON_SURFACE_VARIANT));
        Spinner spCliente = new Spinner(this);
        String[] nomesCli = new String[clientes.size() + 1];
        nomesCli[0] = "Sem cliente / venda avulsa";
        for (int i = 0; i < clientes.size(); i++) nomesCli[i + 1] = clientes.get(i).nome;
        spCliente.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, nomesCli));
        form.addView(spCliente);
        form.addView(texto("Pagamento", 13, true, ON_SURFACE_VARIANT));
        Spinner spForma = new Spinner(this);
        String[] formas = {"Pix", "Cartão (taxa 4,5%)", "Dinheiro", "Fiado (receber depois)"};
        spForma.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, formas));
        form.addView(spForma);
        new AlertDialog.Builder(this)
                .setTitle("Vender")
                .setView(form)
                .setPositiveButton("Confirmar venda", (d, w) -> {
                    int q = Math.max(1, (int) lerNumero(qtd));
                    int ci = spCliente.getSelectedItemPosition();
                    Db.Cliente cliente = ci == 0 ? null : clientes.get(ci - 1);
                    int fi = spForma.getSelectedItemPosition();
                    boolean pago = fi != 3;
                    String forma = fi == 1 ? "Cartão" : formas[fi];
                    double taxa = fi == 1 ? 4.5 : 0;
                    double valor = db.vender(p, q, cliente, pago, forma, taxa);
                    aviso(pago ? "Venda de " + brl(valor) + " registrada! 🎉"
                            : "Fiado de " + brl(valor) + " anotado. Vence em 7 dias.");
                    mostrar("catalogo");
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }
    private void dialogoProduto() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        Spinner spTipo = new Spinner(this);
        spTipo.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Produto", "Serviço"}));
        EditText nome = campo("Nome do item", false);
        EditText custo = campo("Quanto custou pra você (R$)", true);
        EditText preco = campo("Preço de venda (R$)", true);
        EditText estoque = campo("Quantidade em estoque (produto)", true);
        form.addView(spTipo); form.addView(nome); form.addView(custo);
        form.addView(preco); form.addView(estoque);
        new AlertDialog.Builder(this)
                .setTitle("Novo item")
                .setView(form)
                .setPositiveButton("Salvar", (d, w) -> {
                    if (nome.getText().toString().trim().isEmpty()) { aviso("Dê um nome ao item"); return; }
                    boolean servico = spTipo.getSelectedItemPosition() == 1;
                    db.addProduto(nome.getText().toString().trim(), lerNumero(custo), lerNumero(preco),
                            servico ? 0 : (int) lerNumero(estoque), servico ? "servico" : "produto");
                    aviso("Item salvo!");
                    mostrar("catalogo");
                })
                .setNegativeButton("Cancelar", null)
                .show();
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
        atalhos.addView(chip("Lançar gasto", false, v -> dialogoGasto()));
        atalhos.addView(chip("Quanto cobrar?", false, v -> { precificarCusto = 0; mostrar("precificar"); }));
        atalhos.addView(chip("Radar MEI", false, v -> mostrar("mei")));
        content.addView(rolavel(atalhos));
        content.addView(espaco(8));
        content.addView(texto("Lançamentos recentes", 17, true, ON_SURFACE));

        List<Db.Lancamento> lista = db.lancamentos();
        if (lista.isEmpty()) content.addView(texto("Nada lançado ainda.", 15, false, ON_SURFACE_VARIANT));
        for (Db.Lancamento l : lista) {
            boolean receita = "receita".equals(l.tipo);
            LinearLayout c = card(l.pago ? SURFACE : SECONDARY_CONTAINER, 16);
            LinearLayout linhaTopo = linha();
            linhaTopo.addView(texto(l.descricao, 15, true, ON_SURFACE),
                    new LinearLayout.LayoutParams(0, -2, 1));
            linhaTopo.addView(texto((receita ? "+ " : "− ") + brl(l.valor), 16, true,
                    receita ? PRIMARY : SECONDARY));
            c.addView(linhaTopo);
            c.addView(texto(l.categoria + " • " + formatarData(l.data)
                    + (l.pago ? "" : receita ? " • a receber" : " • a pagar"), 12, false, ON_SURFACE_VARIANT));
            if (!l.pago) {
                c.addView(espaco(6));
                LinearLayout lb = linha();
                lb.addView(pill(receita ? "Já recebi ✓" : "Já paguei ✓", SURFACE, PRIMARY, v -> {
                    db.marcarPago(l.id);
                    aviso("Marcado!");
                    mostrar("dinheiro");
                }));
                c.addView(lb);
            }
            content.addView(c);
        }
    }
    private String formatarData(String iso) {
        if (iso == null || iso.length() < 10) return "";
        return iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4);
    }
    private void dialogoGasto() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText desc = campo("Com o que você gastou?", false);
        EditText valor = campo("Valor (R$)", true);
        Spinner spCat = new Spinner(this);
        String[] cats = {"Fornecedor", "Transporte", "Aluguel", "Internet/telefone", "Impostos/DAS", "Marketing", "Outro"};
        spCat.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, cats));
        CheckBox pago = new CheckBox(this);
        pago.setText("Já paguei");
        pago.setChecked(true);
        form.addView(desc); form.addView(valor); form.addView(spCat); form.addView(pago);
        new AlertDialog.Builder(this)
                .setTitle("Lançar gasto")
                .setView(form)
                .setPositiveButton("Salvar", (d, w) -> {
                    double v = lerNumero(valor);
                    if (v <= 0) { aviso("Informe o valor do gasto"); return; }
                    String dsc = desc.getText().toString().trim();
                    db.addLanc("despesa", cats[spCat.getSelectedItemPosition()],
                            dsc.isEmpty() ? "Gasto" : dsc, v, pago.isChecked());
                    aviso("Gasto lançado!");
                    mostrar("dinheiro");
                })
                .setNegativeButton("Cancelar", null)
                .show();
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
    private void telaMei() {
        double limite = 81000.0;
        double faturou = db.faturamentoAno();
        double pctUsado = Math.min(100, faturou / limite * 100);
        content.addView(cabecalhoFluxo("Radar do limite MEI", "Sem surpresa no fim do ano", "relatorios", null));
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
    }

    // ---------- Configurações (backup mora aqui, longe da operação) ----------
    private void telaConfig() {
        content.addView(cabecalhoFluxo("Configurações", "Ajustes e backup dos seus dados",
                "relatorios", null));

        content.addView(texto("Seu negócio", 17, true, ON_SURFACE));
        LinearLayout ajustes = card(SURFACE, 18);
        ajustes.addView(linhaAjuste("Nome do negócio",
                prefs().getString("nome_negocio", "Seu negócio"),
                v -> dialogoNomeNegocio()));
        ajustes.addView(linhaAjuste("Meta do mês",
                brl(prefs().getFloat("meta_mes", 3000f)),
                v -> dialogoMeta(prefs().getFloat("meta_mes", 3000f))));
        content.addView(ajustes);

        content.addView(espaco(8));
        content.addView(texto("Backup", 17, true, ON_SURFACE));
        LinearLayout backup = cardGentil();
        backup.addView(texto("✦  Trocar de celular sem perder nada", 15, true, ON_SECONDARY_CONTAINER));
        backup.addView(texto("Exporte o backup, guarde onde quiser (Drive, WhatsApp, "
                + "e-mail, pasta do aparelho) e importe no celular novo. "
                + "É um arquivo só, com catálogo, clientes, lançamentos e ajustes.",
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
        content.addView(backup);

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
        sobre.addView(texto("Erpocket v" + Backup.VERSAO_APP, 15, true, ON_SURFACE));
        sobre.addView(texto("O ERP de bolso do autônomo. Funciona offline e os dados "
                + "ficam no seu aparelho — o backup é seu, do seu jeito.",
                14, false, ON_SURFACE_VARIANT));
        content.addView(sobre);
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

    // ---------- backup: exportar / compartilhar / importar ----------
    private String gerarBackupJson() {
        try {
            return Backup.exportar(db, prefs());
        } catch (Exception e) {
            aviso("Não consegui gerar o backup. Tente de novo.");
            return null;
        }
    }
    /** Exportar: usuário escolhe a pasta (Storage Access Framework). */
    private void exportarBackup() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, Backup.nomeArquivo());
        try {
            startActivityForResult(i, REQ_EXPORTAR);
        } catch (Exception e) {
            aviso("Não achei um app de arquivos para salvar. Use Compartilhar backup.");
        }
    }
    /** Compartilhar: arquivo temporário via provedor próprio, leitura temporária. */
    private void compartilharBackup() {
        String json = gerarBackupJson();
        if (json == null) return;
        try {
            File pasta = new File(getCacheDir(), "backups");
            if (!pasta.exists()) pasta.mkdirs();
            File arquivo = new File(pasta, Backup.nomeArquivo());
            try (FileOutputStream out = new FileOutputStream(arquivo)) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
            }
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_STREAM, BackupProvider.uriPara(arquivo));
            i.putExtra(Intent.EXTRA_SUBJECT, "Backup do Erpocket");
            i.putExtra(Intent.EXTRA_TEXT,
                    "Backup do Erpocket — guarde este arquivo. "
                    + "Para restaurar: Erpocket → Configurações → Importar backup.");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Compartilhar backup"));
        } catch (Exception e) {
            aviso("Não consegui compartilhar. Use Exportar backup.");
        }
    }
    /** Importar: usuário escolhe o arquivo; validação e confirmação depois. */
    private void importarBackup() {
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
            if (req == REQ_EXPORTAR && importacaoPendente != null)
                confirmarImportacao(); // desistiu de exportar; volta à confirmação
            return;
        }
        Uri uri = dados.getData();
        if (req == REQ_EXPORTAR) {
            String json = gerarBackupJson();
            if (json == null) return;
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
                aviso("Backup salvo! Guarde esse arquivo com carinho. ✓");
            } catch (Exception e) {
                aviso("Não consegui salvar nessa pasta. Tente outra ou use Compartilhar.");
            }
            if (importacaoPendente != null) confirmarImportacao();
        } else if (req == REQ_IMPORTAR) {
            try {
                String texto = lerTexto(uri);
                importacaoPendente = Backup.ler(texto); // valida tudo antes
                confirmarImportacao();
            } catch (IllegalArgumentException e) {
                importacaoPendente = null;
                new AlertDialog.Builder(this)
                        .setTitle("Não deu para importar")
                        .setMessage(e.getMessage())
                        .setPositiveButton("Entendi", null)
                        .show();
            } catch (Exception e) {
                importacaoPendente = null;
                aviso("Não consegui ler esse arquivo. Tente de novo.");
            }
        }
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
    private void confirmarImportacao() {
        if (importacaoPendente == null) return;
        Backup.Dados d = importacaoPendente;
        new AlertDialog.Builder(this)
                .setTitle("Importar este backup?")
                .setMessage(d.resumo()
                        + "\n\nAtenção: os dados atuais deste aparelho serão "
                        + "substituídos pelos do backup. Isso não tem desfazer.")
                .setPositiveButton("Substituir e importar", (dlg, w) -> aplicarImportacao())
                .setNeutralButton("Exportar atual antes", (dlg, w) -> exportarBackup())
                .setNegativeButton("Cancelar", (dlg, w) -> importacaoPendente = null)
                .show();
    }
    private void aplicarImportacao() {
        Backup.Dados d = importacaoPendente;
        importacaoPendente = null;
        if (d == null) return;
        try {
            db.substituirTudo(d.produtos, d.clientes, d.lancamentos, d.pedidos);
            SharedPreferences.Editor ed = prefs().edit();
            if (!d.nomeNegocio.isEmpty()) ed.putString("nome_negocio", d.nomeNegocio);
            if (d.metaMes > 0) ed.putFloat("meta_mes", (float) d.metaMes);
            ed.putBoolean("exemplos_apagados", d.exemplosApagados);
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

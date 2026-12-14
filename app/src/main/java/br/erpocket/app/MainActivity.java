package br.erpocket.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private Db db;
    private LinearLayout content;
    private LinearLayout tabBar;
    private String telaAtual = "inicio";

    private static final int VERDE = Color.rgb(27, 122, 62);
    private static final int VERDE_CLARO = Color.rgb(232, 245, 233);
    private static final int CINZA = Color.rgb(90, 90, 90);
    private static final int VERMELHO = Color.rgb(183, 28, 28);
    private static final int AMARELO_BG = Color.rgb(255, 248, 225);

    private String brl(double v) {
        return NumberFormat.getCurrencyInstance(new Locale("pt", "BR")).format(v);
    }
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        db = new Db(this);
        SharedPreferences prefs = getSharedPreferences("erpocket", MODE_PRIVATE);
        if (db.vazio() && !prefs.getBoolean("exemplos_apagados", false)) {
            db.semearExemplos();
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        TextView titulo = new TextView(this);
        titulo.setText("Erpocket");
        titulo.setTextSize(24);
        titulo.setTypeface(null, Typeface.BOLD);
        titulo.setTextColor(Color.WHITE);
        titulo.setBackgroundColor(VERDE);
        titulo.setPadding(dp(16), dp(14), dp(16), dp(14));
        root.addView(titulo);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16), dp(24));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setBackgroundColor(VERDE_CLARO);
        String[][] abas = {{"inicio", "Início"}, {"produtos", "Produtos"}, {"vender", "Vender"},
                {"clientes", "Clientes"}, {"dinheiro", "Dinheiro"}};
        for (String[] aba : abas) {
            Button btn = new Button(this);
            btn.setText(aba[1]);
            btn.setTextSize(13);
            final String destino = aba[0];
            btn.setOnClickListener(v -> mostrar(destino));
            tabBar.addView(btn, new LinearLayout.LayoutParams(0, dp(56), 1));
        }
        root.addView(tabBar);
        setContentView(root);
        mostrar("inicio");
    }

    private void mostrar(String tela) {
        telaAtual = tela;
        content.removeAllViews();
        switch (tela) {
            case "produtos": telaProdutos(); break;
            case "vender": telaVender(); break;
            case "clientes": telaClientes(); break;
            case "dinheiro": telaDinheiro(); break;
            case "precificar": telaPrecificar(); break;
            case "mei": telaMei(); break;
            default: telaInicio();
        }
    }

    // ---------- componentes ----------
    private TextView texto(String s, float tamanho, boolean negrito, int cor) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(tamanho); t.setTextColor(cor);
        if (negrito) t.setTypeface(null, Typeface.BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }
    private Button botaoGrande(String s, View.OnClickListener acao) {
        Button btn = new Button(this);
        btn.setText(s); btn.setTextSize(17);
        btn.setMinHeight(dp(56));
        btn.setOnClickListener(acao);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(6));
        btn.setLayoutParams(lp);
        return btn;
    }
    private LinearLayout cartao(int fundo) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundColor(fundo);
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(6));
        c.setLayoutParams(lp);
        return c;
    }
    private EditText campo(String dica, boolean numero) {
        EditText e = new EditText(this);
        e.setHint(dica); e.setTextSize(17);
        if (numero) e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        return e;
    }
    private double lerNumero(EditText e) {
        try { return Double.parseDouble(e.getText().toString().trim().replace(",", ".")); }
        catch (Exception ex) { return 0; }
    }
    private void aviso(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ---------- Início ----------
    private void telaInicio() {
        double sobrou = db.receitasMes() - db.despesasMes();
        LinearLayout card = cartao(VERDE_CLARO);
        card.addView(texto("Sobrou pra mim este mês", 16, false, CINZA));
        TextView valor = texto(brl(sobrou), 34, true, sobrou >= 0 ? VERDE : VERMELHO);
        card.addView(valor);
        card.addView(texto("Entrou " + brl(db.receitasMes()) + "  •  Saiu " + brl(db.despesasMes()), 15, false, CINZA));
        content.addView(card);

        LinearLayout linha = new LinearLayout(this);
        linha.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout c1 = cartao(Color.rgb(245, 245, 245));
        c1.addView(texto("Vendas de hoje", 14, false, CINZA));
        c1.addView(texto(brl(db.vendasHoje()), 20, true, Color.BLACK));
        LinearLayout c2 = cartao(AMARELO_BG);
        c2.addView(texto("A receber / a pagar", 14, false, CINZA));
        c2.addView(texto(brl(db.aReceber()) + " / " + brl(db.aPagar()), 18, true, Color.BLACK));
        linha.addView(c1, new LinearLayout.LayoutParams(0, -2, 1));
        linha.addView(c2, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(linha);

        content.addView(botaoGrande("🛒  Vender", v -> mostrar("vender")));
        content.addView(botaoGrande("💸  Lançar gasto", v -> dialogoGasto()));
        content.addView(botaoGrande("📦  Produtos e estoque", v -> mostrar("produtos")));
        content.addView(botaoGrande("👥  Clientes", v -> mostrar("clientes")));
        content.addView(botaoGrande("🏷️  Quanto cobrar? (precificação)", v -> mostrar("precificar")));
        content.addView(botaoGrande("🎯  Radar do limite MEI", v -> mostrar("mei")));

        if (db.temExemplos()) {
            content.addView(texto("Você está vendo dados de exemplo para conhecer o app.", 14, false, CINZA));
            content.addView(botaoGrande("Apagar dados de exemplo", v -> {
                new AlertDialog.Builder(this)
                        .setTitle("Apagar exemplos?")
                        .setMessage("Produtos, clientes e lançamentos de exemplo serão apagados. O que você cadastrou fica.")
                        .setPositiveButton("Apagar", (d, w) -> {
                            db.apagarExemplos();
                            getSharedPreferences("erpocket", MODE_PRIVATE).edit()
                                    .putBoolean("exemplos_apagados", true).apply();
                            aviso("Exemplos apagados. Bom começo!");
                            mostrar("inicio");
                        })
                        .setNegativeButton("Cancelar", null)
                        .show();
            }));
        }
    }

    // ---------- Produtos ----------
    private void telaProdutos() {
        content.addView(texto("Produtos e estoque", 22, true, Color.BLACK));
        content.addView(botaoGrande("+  Novo produto", v -> dialogoProduto()));
        List<Db.Produto> lista = db.produtos();
        if (lista.isEmpty()) content.addView(texto("Nenhum produto ainda. Toque em \"Novo produto\" para começar.", 16, false, CINZA));
        for (Db.Produto p : lista) {
            boolean baixo = p.estoque <= 3;
            LinearLayout card = cartao(baixo ? Color.rgb(255, 235, 238) : Color.rgb(245, 245, 245));
            card.addView(texto(p.nome, 18, true, Color.BLACK));
            card.addView(texto("Preço " + brl(p.preco) + "  •  Custo " + brl(p.custo)
                    + "  •  Lucro " + brl(p.preco - p.custo) + " por venda", 15, false, CINZA));
            card.addView(texto(baixo ? "⚠️ Estoque baixo: só " + p.estoque + " no estoque"
                    : "Estoque: " + p.estoque + " unidades", 15, baixo, baixo ? VERMELHO : CINZA));
            content.addView(card);
        }
    }

    private void dialogoProduto() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText nome = campo("Nome do produto", false);
        EditText custo = campo("Quanto custou pra você (R$)", true);
        EditText preco = campo("Preço de venda (R$)", true);
        EditText estoque = campo("Quantidade em estoque", true);
        form.addView(nome); form.addView(custo); form.addView(preco); form.addView(estoque);
        new AlertDialog.Builder(this)
                .setTitle("Novo produto")
                .setView(form)
                .setPositiveButton("Salvar", (d, w) -> {
                    if (nome.getText().toString().trim().isEmpty()) { aviso("Dê um nome ao produto"); return; }
                    db.addProduto(nome.getText().toString().trim(), lerNumero(custo), lerNumero(preco),
                            (int) lerNumero(estoque));
                    aviso("Produto salvo!");
                    mostrar(telaAtual);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------- Vender ----------
    private void telaVender() {
        content.addView(texto("Vender", 22, true, Color.BLACK));
        List<Db.Produto> produtos = db.produtos();
        if (produtos.isEmpty()) {
            content.addView(texto("Cadastre um produto primeiro para poder vender.", 16, false, CINZA));
            content.addView(botaoGrande("Cadastrar produto", v -> dialogoProduto()));
            return;
        }
        content.addView(texto("O que você vendeu?", 16, false, CINZA));
        Spinner spProduto = new Spinner(this);
        String[] nomes = new String[produtos.size()];
        for (int i = 0; i < produtos.size(); i++) {
            Db.Produto p = produtos.get(i);
            nomes[i] = p.nome + " — " + brl(p.preco) + " (estoque " + p.estoque + ")";
        }
        spProduto.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, nomes));
        content.addView(spProduto);

        content.addView(texto("Quantidade", 16, false, CINZA));
        EditText qtd = campo("1", true);
        qtd.setText("1");
        content.addView(qtd);

        List<Db.Cliente> clientes = db.clientes();
        content.addView(texto("Cliente (opcional)", 16, false, CINZA));
        Spinner spCliente = new Spinner(this);
        String[] nomesCli = new String[clientes.size() + 1];
        nomesCli[0] = "Sem cliente / venda avulsa";
        for (int i = 0; i < clientes.size(); i++) nomesCli[i + 1] = clientes.get(i).nome;
        spCliente.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, nomesCli));
        content.addView(spCliente);

        content.addView(botaoGrande("✅  Confirmar venda", v -> {
            Db.Produto p = produtos.get(spProduto.getSelectedItemPosition());
            int q = Math.max(1, (int) lerNumero(qtd));
            int ci = spCliente.getSelectedItemPosition();
            Db.Cliente cliente = ci == 0 ? null : clientes.get(ci - 1);
            db.vender(p, q, cliente);
            aviso("Venda de " + brl(p.preco * q) + " registrada! 🎉");
            mostrar("inicio");
        }));
        content.addView(texto("Ao confirmar, o estoque baixa sozinho e o valor entra no seu dinheiro do mês.", 14, false, CINZA));
    }

    // ---------- Clientes ----------
    private void telaClientes() {
        content.addView(texto("Clientes", 22, true, Color.BLACK));
        content.addView(botaoGrande("+  Novo cliente", v -> dialogoCliente()));
        List<Db.Cliente> lista = db.clientes();
        if (lista.isEmpty()) content.addView(texto("Nenhum cliente ainda.", 16, false, CINZA));
        for (Db.Cliente c : lista) {
            LinearLayout card = cartao(Color.rgb(245, 245, 245));
            card.addView(texto(c.nome, 18, true, Color.BLACK));
            if (c.telefone != null && !c.telefone.isEmpty())
                card.addView(texto("📱 " + c.telefone, 15, false, CINZA));
            if (c.documento != null && !c.documento.isEmpty())
                card.addView(texto("Documento: " + c.documento, 15, false, CINZA));
            content.addView(card);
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
                    mostrar(telaAtual);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------- Dinheiro / Financeiro ----------
    private void telaDinheiro() {
        content.addView(texto("Meu dinheiro", 22, true, Color.BLACK));
        LinearLayout card = cartao(VERDE_CLARO);
        card.addView(texto("Este mês: entrou " + brl(db.receitasMes()) + ", saiu " + brl(db.despesasMes()), 16, false, Color.BLACK));
        card.addView(texto("Sobrou pra mim: " + brl(db.receitasMes() - db.despesasMes()), 20, true, VERDE));
        content.addView(card);
        content.addView(botaoGrande("💸  Lançar gasto", v -> dialogoGasto()));
        content.addView(botaoGrande("🏷️  Quanto cobrar? (precificação)", v -> mostrar("precificar")));
        content.addView(botaoGrande("🎯  Radar do limite MEI", v -> mostrar("mei")));
        content.addView(texto("Lançamentos recentes", 18, true, Color.BLACK));
        List<Db.Lancamento> lista = db.lancamentos();
        if (lista.isEmpty()) content.addView(texto("Nada lançado ainda.", 16, false, CINZA));
        for (Db.Lancamento l : lista) {
            boolean receita = "receita".equals(l.tipo);
            LinearLayout c = cartao(l.pago ? Color.rgb(245, 245, 245) : AMARELO_BG);
            c.addView(texto((receita ? "⬆️ " : "⬇️ ") + l.descricao, 16, true, Color.BLACK));
            c.addView(texto(l.categoria + " • " + formatarData(l.data)
                    + (l.pago ? "" : receita ? " • ⏳ a receber" : " • ⏳ a pagar"), 14, false, CINZA));
            c.addView(texto((receita ? "+ " : "− ") + brl(l.valor), 18, true, receita ? VERDE : VERMELHO));
            if (!l.pago) {
                Button btn = new Button(this);
                btn.setText(receita ? "Já recebi ✓" : "Já paguei ✓");
                btn.setOnClickListener(v -> { db.marcarPago(l.id); aviso("Marcado!"); mostrar("dinheiro"); });
                c.addView(btn);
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
                    mostrar(telaAtual.equals("inicio") ? "inicio" : "dinheiro");
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------- Precificação ----------
    private void telaPrecificar() {
        content.addView(texto("Quanto cobrar?", 22, true, Color.BLACK));
        content.addView(texto("Informe o custo e quanto você quer lucrar. A gente calcula o preço já descontando a taxa do cartão ou do marketplace.", 15, false, CINZA));
        content.addView(texto("Custo do produto (R$)", 16, false, CINZA));
        EditText custo = campo("Ex.: 20,00", true);
        content.addView(custo);
        content.addView(texto("Taxa do cartão/marketplace (%)", 16, false, CINZA));
        EditText taxa = campo("Ex.: 14 (Mercado Livre) ou 5 (cartão)", true);
        content.addView(taxa);
        content.addView(texto("Lucro que você quer (%)", 16, false, CINZA));
        EditText margem = campo("Ex.: 30", true);
        content.addView(margem);
        TextView resultado = texto("", 18, true, VERDE);
        content.addView(botaoGrande("Calcular preço", v -> {
            double c = lerNumero(custo), t = lerNumero(taxa) / 100.0, m = lerNumero(margem) / 100.0;
            if (c <= 0) { aviso("Informe o custo"); return; }
            if (t + m >= 1) { resultado.setText("Taxa + lucro passaram de 100%. Diminua um dos dois."); return; }
            double preco = c / (1 - t - m);
            double lucro = preco * m;
            resultado.setText("Preço sugerido: " + brl(preco)
                    + "\nVocê lucra " + brl(lucro) + " em cada venda."
                    + "\n(A taxa fica com " + brl(preco * t) + " e o custo é " + brl(c) + ".)");
        }));
        content.addView(resultado);
        content.addView(botaoGrande("← Voltar", v -> mostrar("dinheiro")));
    }

    // ---------- Radar MEI ----------
    private void telaMei() {
        double limite = 81000.0;
        double faturou = db.faturamentoAno();
        double pct = Math.min(100, faturou / limite * 100);
        content.addView(texto("Radar do limite MEI", 22, true, Color.BLACK));
        content.addView(texto("O MEI pode faturar até " + brl(limite) + " por ano. "
                + "Aqui você acompanha quanto já faturou neste ano para não ser pego de surpresa.", 15, false, CINZA));
        LinearLayout card = cartao(pct >= 90 ? Color.rgb(255, 235, 238) : VERDE_CLARO);
        card.addView(texto("Você já faturou em " + Db.anoAtual(), 15, false, CINZA));
        card.addView(texto(brl(faturou), 30, true, pct >= 90 ? VERMELHO : VERDE));
        ProgressBar barra = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        barra.setMax(100);
        barra.setProgress((int) pct);
        card.addView(barra);
        card.addView(texto(String.format(Locale.US, "%.1f%%", pct) + " do limite • ainda pode faturar "
                + brl(Math.max(0, limite - faturou)), 15, false, Color.BLACK));
        content.addView(card);
        String alerta;
        if (pct >= 100) alerta = "🚨 Você passou do limite do MEI. Procure um contador para regularizar — pode ser hora de virar ME (isso é crescimento, parabéns!).";
        else if (pct >= 90) alerta = "⚠️ Atenção: você está pertinho do limite. Planeje os próximos meses e considere falar com um contador.";
        else if (pct >= 70) alerta = "👀 Você já usou boa parte do limite. Fique de olho no ritmo das vendas até dezembro.";
        else alerta = "✅ Tranquilo por enquanto. Continue vendendo e acompanhe aqui de vez em quando.";
        content.addView(texto(alerta, 16, false, Color.BLACK));
        content.addView(botaoGrande("← Voltar", v -> mostrar("dinheiro")));
    }
}

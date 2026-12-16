"use strict";
/* Erpocket web — mesma conta e mesmos dados sincronizados do Android.
   Sem segredo: publishable key é pública por desenho; quem protege
   é login + RLS no servidor. Escrita travada pelo servidor quando
   o plano vence (somente leitura). */
var SUPABASE_URL = "https://xqvlordqozyhqsvzovcb.supabase.co";
var SUPABASE_KEY = "sb_publishable_8K_oHbfDS1PnuesJyIssdw_tkmGHTsN";

/* ---------- lógica pura (testável) ---------- */
function brl(v){ return (Number(v)||0).toLocaleString("pt-BR",{style:"currency",currency:"BRL"}); }
function parseValor(s){
  if(typeof s==="number") return s;
  s=String(s||"").trim().replace(/[R$\s]/g,"");
  if(!s) return 0;
  if(s.indexOf(",")>=0) s=s.replace(/\./g,"").replace(",",".");
  var n=parseFloat(s); return isNaN(n)?0:n;
}
function hojeISO(d){ d=d||new Date(); return d.getFullYear()+"-"+String(d.getMonth()+1).padStart(2,"0")+"-"+String(d.getDate()).padStart(2,"0"); }
function dataCaixa(l){ return l.data_baixa || l.data || ""; }
function mesDe(iso){ return String(iso||"").slice(0,7); }
function vivos(lista){ return (lista||[]).filter(function(x){ return !x.deleted_at && !x.exemplo; }); }
function relatorioMes(lancamentos, mes){
  var fat=0, custos=0, vendas=0;
  vivos(lancamentos).forEach(function(l){
    if(!l.pago || mesDe(dataCaixa(l))!==mes) return;
    if(l.tipo==="receita"){ fat+=Number(l.valor)||0; vendas++; }
    else if(l.tipo==="despesa"){ custos+=Number(l.valor)||0; }
  });
  var aReceber=0, aPagar=0;
  vivos(lancamentos).forEach(function(l){
    if(l.pago) return;
    if(l.tipo==="receita") aReceber+=Number(l.valor)||0;
    else if(l.tipo==="despesa") aPagar+=Number(l.valor)||0;
  });
  return {faturamento:fat, custos:custos, lucro:fat-custos, vendas:vendas,
          aReceber:aReceber, aPagar:aPagar,
          margem: fat>0 ? (fat-custos)/fat*100 : 0};
}
function margemItem(p){ return p && p.preco>0 ? (p.preco-p.custo)/p.preco*100 : 0; }
function vencido(l, hoje){ return !l.pago && l.vencimento && l.vencimento < (hoje||hojeISO()); }
function competenciaContrato(c, ref){
  ref=ref||new Date();
  var ano=ref.getFullYear(), mes=ref.getMonth();
  var ultimo=new Date(ano, mes+1, 0).getDate();
  var dia=Math.min(Math.max(1,c.dia_vencimento||10), ultimo);
  var venc=ano+"-"+String(mes+1).padStart(2,"0")+"-"+String(dia).padStart(2,"0");
  return {competencia: ano+"-"+String(mes+1).padStart(2,"0"), vencimento:venc};
}
/* Pix BR Code (EMV estático), mesmo algoritmo do app Android */
function crc16(s){ var crc=0xFFFF; for(var i=0;i<s.length;i++){ crc^=(s.charCodeAt(i)<<8);
  for(var j=0;j<8;j++) crc = (crc&0x8000) ? ((crc<<1)^0x1021) : (crc<<1), crc&=0xFFFF; }
  return crc.toString(16).toUpperCase().padStart(4,"0"); }
function campoPix(id,v){ return id+String(v.length).padStart(2,"0")+v; }
function normTexto(s,max){ return String(s||"").normalize("NFD").replace(/[\u0300-\u036f]/g,"")
  .toUpperCase().replace(/[^A-Z0-9 ]/g,"").trim().slice(0,max); }
function normalizarChavePix(chave){
  chave=String(chave||"").trim();
  if(chave.indexOf("@")>0) return chave.toLowerCase();
  var dig=chave.replace(/\D/g,"");
  if(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(chave)) return chave.toLowerCase();
  if(dig.length===11 && /^[0-9.\- ]+$/.test(chave)) return dig; /* CPF ou celular sem +55: mantém dígitos */
  if(dig.length===14) return dig;
  if(dig.length===13 && dig.indexOf("55")===0) return "+"+dig;
  if(dig.length===12 && dig.indexOf("55")===0) return "+"+dig;
  return chave;
}
function pixCopiaECola(chave,nome,cidade,valor,txid){
  var k=normalizarChavePix(chave);
  if(!k) throw new Error("chave Pix vazia");
  if(k.length>77) throw new Error("chave Pix longa demais");
  var n=normTexto(nome,25)||"RECEBEDOR", c=normTexto(cidade,15)||"BRASIL";
  var t=String(txid||"").replace(/[^A-Za-z0-9]/g,"").slice(0,25)||"***";
  var conta=campoPix("00","br.gov.bcb.pix")+campoPix("01",k);
  var s=campoPix("00","01")+campoPix("26",conta)+campoPix("52","0000")+campoPix("53","986");
  if(valor>0) s+=campoPix("54",Number(valor).toFixed(2));
  s+=campoPix("58","BR")+campoPix("59",n)+campoPix("60",c)+campoPix("62",campoPix("05",t))+"6304";
  return s+crc16(s);
}
if(typeof module!=="undefined" && module.exports){
  module.exports={brl:brl,parseValor:parseValor,relatorioMes:relatorioMes,margemItem:margemItem,
    vencido:vencido,competenciaContrato:competenciaContrato,pixCopiaECola:pixCopiaECola,
    normalizarChavePix:normalizarChavePix,crc16:crc16,dataCaixa:dataCaixa};
}

/* ---------- navegador ---------- */
if(typeof document!=="undefined"){
var $=function(id){return document.getElementById(id);};
var esc=function(s){return String(s==null?"":s).replace(/[&<>"']/g,function(c){
  return {"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c];});};
var sessao=null, dados=null, aba="relatorios", catAba="itens", filtroLanc="todos", offline=false;
try{ sessao=JSON.parse(localStorage.getItem("erpocket_sessao")||"null"); }catch(e){}
function salvarSessao(){ if(sessao) localStorage.setItem("erpocket_sessao",JSON.stringify(sessao));
  else localStorage.removeItem("erpocket_sessao"); }
function aviso(el,msg,tipo){ var a=$(el); a.textContent=msg||""; a.className="aviso "+(tipo||"info")+(msg?"":" oculto"); }

function api(caminho,opcoes){
  opcoes=opcoes||{};
  var headers={"apikey":SUPABASE_KEY,"content-type":"application/json",
    "authorization":"Bearer "+(sessao?sessao.access_token:SUPABASE_KEY)};
  if(opcoes.prefer) headers["prefer"]=opcoes.prefer;
  return fetch(SUPABASE_URL+caminho,{method:opcoes.method||"GET",headers:headers,
    body:opcoes.body?JSON.stringify(opcoes.body):undefined}).then(function(r){
    if(r.status===401 && sessao && sessao.refresh_token && !opcoes.semRetry){
      return renovarSessao().then(function(ok){
        if(ok) return api(caminho,Object.assign({},opcoes,{semRetry:true}));
        sair(); throw new Error("Sua sessão expirou. Entre de novo.");
      });
    }
    return r.text().then(function(t){
      var j=null; try{ j=t?JSON.parse(t):null; }catch(e){}
      if(!r.ok){
        var m=(j&&(j.message||j.msg||j.error_description||j.hint))||("Erro "+r.status);
        if(r.status===403||/row-level security/i.test(m))
          m="Seu plano está vencido: você pode consultar e exportar, mas não alterar. Renove para voltar a lançar.";
        var err=new Error(m); err.status=r.status; err.corpo=j; throw err;
      }
      return j;
    });
  });
}
function renovarSessao(){
  return fetch(SUPABASE_URL+"/auth/v1/token?grant_type=refresh_token",{method:"POST",
    headers:{"apikey":SUPABASE_KEY,"content-type":"application/json"},
    body:JSON.stringify({refresh_token:sessao.refresh_token})}).then(function(r){
    if(!r.ok) return false;
    return r.json().then(function(j){ sessao=j; salvarSessao(); return true; });
  }).catch(function(){ return false; });
}
function sair(){ sessao=null; dados=null; salvarSessao();
  $("tela-app").classList.remove("ativo"); $("tela-login").style.display="grid"; }

function carregar(){
  var tabelas=["lancamentos","produtos","clientes","contratos"];
  var pedidos=tabelas.map(function(t){
    return api("/rest/v1/"+t+"?select=*&deleted_at=is.null&order=updated_at.desc&limit=2000")
      .catch(function(){ return []; });
  });
  pedidos.push(api("/rest/v1/rpc/meu_plano",{method:"POST",body:{}}).catch(function(){return[];}));
  pedidos.push(api("/rest/v1/perfis?select=*&limit=1").catch(function(){return[];}));
  pedidos.push(api("/rest/v1/configuracoes?select=*&limit=1").catch(function(){return[];}));
  return Promise.all(pedidos).then(function(r){
    dados={lancamentos:r[0],produtos:r[1],clientes:r[2],contratos:r[3],
           plano:(r[4]&&r[4][0])||{}, perfil:(r[5]&&r[5][0])||{}, config:(r[6]&&r[6][0])||{}};
    offline=false;
    try{ localStorage.setItem("erpocket_cache",JSON.stringify(dados)); }catch(e){}
    return dados;
  }).catch(function(e){
    var cache=null; try{ cache=JSON.parse(localStorage.getItem("erpocket_cache")||"null"); }catch(x){}
    if(cache){ dados=cache; offline=true; return dados; }
    throw e;
  });
}
function podeEditar(){ return !offline && dados && dados.plano && dados.plano.pode_editar; }

/* ---------- telas ---------- */
var ABAS=[["relatorios","Relatórios"],["lancamentos","Lançar"],["contas","Contas"],
          ["catalogo","Catálogo"],["contratos","Contratos"],["config","Configurações"]];
var ICONES={relatorios:"M4 20V10M10 20V4M16 20v-7M22 20H2",lancamentos:"M12 5v14M5 12h14",
  contas:"M4 7h16M4 12h16M4 17h10",catalogo:"M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z",
  contratos:"M7 3h7l4 4v14H7zM14 3v4h4",config:"M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8M12 2v3M12 19v3M2 12h3M19 12h3"};
function montarNav(){
  $("abas").innerHTML=ABAS.map(function(a){
    return '<button data-aba="'+a[0]+'" class="'+(aba===a[0]?"on":"")+'">'+a[1]+"</button>";}).join("");
  $("rodape-nav").innerHTML=ABAS.map(function(a){
    return '<button data-aba="'+a[0]+'" class="'+(aba===a[0]?"on":"")+'">'+
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="'+ICONES[a[0]]+'"/></svg>'+a[1]+"</button>";}).join("");
  document.querySelectorAll("[data-aba]").forEach(function(b){
    b.onclick=function(){ aba=b.dataset.aba; render(); };});
}
function nomeCliente(id){ var c=vivos(dados.clientes).filter(function(x){return x.id===id;})[0];
  return c?c.nome:""; }
function fmtData(iso){ if(!iso) return ""; var p=String(iso).slice(0,10).split("-");
  return p.length===3?p[2]+"/"+p[1]+"/"+p[0]:iso; }

function render(){
  montarNav();
  var nome=(dados.config&&dados.config.nome_negocio)||(dados.perfil&&dados.perfil.nome_negocio)||"";
  $("topo-negocio").textContent=nome;
  var p=dados.plano||{};
  $("topo-plano").textContent = p.plano ? (p.plano+(p.dias_restantes!=null?" · "+p.dias_restantes+" dias":"")) : "";
  var msgs=[];
  if(offline) msgs.push("Sem internet: mostrando a última cópia salva neste aparelho (somente leitura).");
  else if(!podeEditar()) msgs.push("Plano vencido: somente leitura. Seus dados continuam seus — consulte e exporte quando quiser.");
  aviso("app-aviso",msgs.join(" "),"info");
  var fn={relatorios:telaRelatorios,lancamentos:telaLancamentos,contas:telaContas,
          catalogo:telaCatalogo,contratos:telaContratos,config:telaConfig}[aba];
  $("conteudo").innerHTML=fn();
  ligarAcoes();
}
function telaRelatorios(){
  var mes=hojeISO().slice(0,7), r=relatorioMes(dados.lancamentos,mes);
  var meta=Number(dados.config&&dados.config.meta_mes)||0;
  var pctMeta=meta>0?Math.min(100,Math.max(0,r.lucro/meta*100)):0;
  var recentes=vivos(dados.lancamentos).slice().sort(function(a,b){
    return String(dataCaixa(b)).localeCompare(String(dataCaixa(a)));}).slice(0,6);
  return '<div class="hero"><small>Seu lucro livre — este mês</small>'+
    '<div class="valor">'+brl(r.lucro)+'</div>'+
    '<small>'+r.vendas+' venda(s) recebida(s)'+(meta>0?' · meta '+brl(meta)+' ('+pctMeta.toFixed(0)+'%)':'')+'</small></div>'+
    '<div class="grid">'+
    metrica("Faturamento",brl(r.faturamento))+metrica("Custos e despesas",brl(r.custos))+
    metrica("A receber",brl(r.aReceber))+metrica("A pagar",brl(r.aPagar))+
    metrica("Margem do mês",r.margem.toFixed(0)+"%")+'</div>'+
    '<div class="cabecalho"><h2>Últimos lançamentos</h2></div>'+
    (recentes.length?'<div class="lista">'+recentes.map(itemLancamento).join("")+"</div>"
      :'<div class="card vazio">Nenhum lançamento ainda. Toque em Lançar e registre a primeira venda.</div>');
}
function metrica(t,v){ return '<div class="metrica"><small>'+t+'</small><div class="v">'+v+"</div></div>"; }
function itemLancamento(l){
  var rec=l.tipo==="receita";
  var tags="";
  if(!l.pago) tags+=' <span class="tag'+(vencido(l)?" atraso":" peach")+'">'+
    (vencido(l)?"atrasado":"em aberto")+(l.vencimento?" · vence "+fmtData(l.vencimento):"")+"</span>";
  var cli=l.cliente_id?nomeCliente(l.cliente_id):"";
  return '<div class="item"><div class="info"><h3>'+esc(l.descricao||l.categoria||(rec?"Receita":"Despesa"))+tags+"</h3>"+
    "<p>"+fmtData(dataCaixa(l))+(cli?" · "+esc(cli):"")+(l.forma_pagamento?" · "+esc(l.forma_pagamento):"")+"</p></div>"+
    '<span class="'+(rec?"valor-pos":"valor-neg")+'">'+(rec?"+":"−")+" "+brl(l.valor)+"</span>"+
    '<div class="acoes">'+
    (!l.pago&&podeEditar()?'<button class="btn-soft btn-sm" data-baixa="'+l.id+'">Dar baixa</button>':"")+
    (!l.pago&&rec?'<button class="btn-ghost btn-sm" data-pix="'+l.id+'">Cobrar Pix</button>':"")+
    (podeEditar()?'<button class="btn-ghost btn-sm" data-editar-lanc="'+l.id+'">Editar</button>'+
      '<button class="btn-danger btn-sm" data-excluir-lanc="'+l.id+'">Excluir</button>':"")+
    "</div></div>";
}
function telaLancamentos(){
  var lista=vivos(dados.lancamentos).filter(function(l){
    return filtroLanc==="todos"||l.tipo===filtroLanc;})
    .sort(function(a,b){return String(dataCaixa(b)).localeCompare(String(dataCaixa(a)));});
  return '<div class="cabecalho"><h2>Lançamentos</h2>'+
    (podeEditar()?'<button data-novo-lanc="receita">+ Venda / serviço</button>'+
      '<button class="btn-ghost" data-novo-lanc="despesa">+ Despesa</button>':"")+"</div>"+
    '<div class="chips">'+[["todos","Todos"],["receita","Receitas"],["despesa","Despesas"]].map(function(f){
      return '<button data-filtro="'+f[0]+'" class="'+(filtroLanc===f[0]?"on":"")+'">'+f[1]+"</button>";}).join("")+"</div>"+
    (lista.length?'<div class="lista">'+lista.map(itemLancamento).join("")+"</div>"
      :'<div class="card vazio">Nada por aqui ainda.</div>');
}
function telaContas(){
  var abertos=vivos(dados.lancamentos).filter(function(l){return !l.pago;})
    .sort(function(a,b){return String(a.vencimento||"9999").localeCompare(String(b.vencimento||"9999"));});
  var rec=abertos.filter(function(l){return l.tipo==="receita";});
  var pag=abertos.filter(function(l){return l.tipo==="despesa";});
  function bloco(t,lista){ return '<div class="cabecalho"><h2>'+t+"</h2></div>"+
    (lista.length?'<div class="lista">'+lista.map(itemLancamento).join("")+"</div>"
      :'<div class="card vazio">Nada em aberto. 🎉</div>'); }
  return bloco("A receber",rec)+'<div style="height:18px"></div>'+bloco("A pagar",pag);
}
function telaCatalogo(){
  var cab='<div class="cabecalho"><h2>Catálogo</h2></div><div class="chips">'+
    [["itens","Itens"],["clientes","Clientes"]].map(function(t){
      return '<button data-cat="'+t[0]+'" class="'+(catAba===t[0]?"on":"")+'">'+t[1]+"</button>";}).join("")+"</div>";
  if(catAba==="itens"){
    var itens=vivos(dados.produtos).filter(function(p){return !p.arquivado;});
    return cab+(podeEditar()?'<p><button data-novo-produto="1">+ Novo item</button></p>':"")+
      (itens.length?'<div class="lista">'+itens.map(function(p){
        return '<div class="item"><div class="info"><h3>'+esc(p.nome)+
          ' <span class="tag">'+(p.tipo==="servico"?"serviço":"produto")+"</span></h3>"+
          "<p>Preço "+brl(p.preco)+" · custo "+brl(p.custo)+" · margem "+margemItem(p).toFixed(0)+"%"+
          (p.tipo!=="servico"?" · estoque "+(p.estoque||0):"")+"</p></div>"+
          (podeEditar()?'<div class="acoes"><button class="btn-ghost btn-sm" data-editar-produto="'+p.id+'">Editar</button>'+
            '<button class="btn-danger btn-sm" data-excluir-produto="'+p.id+'">Excluir</button></div>':"")+"</div>";
      }).join("")+"</div>":'<div class="card vazio">Nenhum item cadastrado.</div>');
  }
  var clientes=vivos(dados.clientes);
  return cab+(podeEditar()?'<p><button data-novo-cliente="1">+ Novo cliente</button></p>':"")+
    (clientes.length?'<div class="lista">'+clientes.map(function(c){
      var aberto=vivos(dados.lancamentos).filter(function(l){
        return l.tipo==="receita"&&!l.pago&&l.cliente_id===c.id;})
        .reduce(function(s,l){return s+(Number(l.valor)||0);},0);
      return '<div class="item"><div class="info"><h3>'+esc(c.nome)+"</h3>"+
        "<p>"+esc(c.telefone||c.email||"")+(aberto>0?' · <span class="valor-neg">deve '+brl(aberto)+"</span>":"")+"</p></div>"+
        (podeEditar()?'<div class="acoes"><button class="btn-ghost btn-sm" data-editar-cliente="'+c.id+'">Editar</button>'+
          '<button class="btn-danger btn-sm" data-excluir-cliente="'+c.id+'">Excluir</button></div>':"")+"</div>";
    }).join("")+"</div>":'<div class="card vazio">Nenhum cliente cadastrado.</div>');
}
function telaContratos(){
  var lista=vivos(dados.contratos);
  var mensal=lista.filter(function(c){return c.status==="ativo"&&c.periodicidade==="mensal";})
    .reduce(function(s,c){return s+(Number(c.valor)||0);},0);
  return '<div class="cabecalho"><h2>Contratos</h2></div>'+
    '<div class="grid">'+metrica("Recorrente / mês",brl(mensal))+
    metrica("Ativos",String(lista.filter(function(c){return c.status==="ativo";}).length))+"</div>"+
    (lista.length?'<div class="lista">'+lista.map(function(c){
      return '<div class="item"><div class="info"><h3>'+esc(c.titulo||"Contrato")+
        ' <span class="tag'+(c.status!=="ativo"?" peach":"")+'">'+esc(c.status)+"</span></h3>"+
        "<p>"+esc(nomeCliente(c.cliente_id))+" · "+brl(c.valor)+"/"+(c.periodicidade==="semanal"?"semana":"mês")+
        " · vence dia "+c.dia_vencimento+"</p></div>"+
        (podeEditar()&&c.status==="ativo"?'<div class="acoes"><button class="btn-soft btn-sm" data-gerar-contrato="'+c.id+'">Gerar cobrança do mês</button></div>':"")+"</div>";
    }).join("")+"</div>":'<div class="card vazio">Nenhum contrato. Crie pelo app Android; aqui você acompanha e gera a cobrança do mês.</div>');
}
function telaConfig(){
  var p=dados.plano||{}, pix={};
  try{ pix=JSON.parse(localStorage.getItem("erpocket_pix")||"{}"); }catch(e){}
  return '<div class="cabecalho"><h2>Configurações</h2></div>'+
  '<div class="card"><h3 style="margin-top:0">Minha conta</h3>'+
    "<p>Plano: <strong>"+esc(p.plano||"—")+"</strong> · status "+esc(p.status||"—")+
    (p.dias_restantes!=null?" · "+p.dias_restantes+" dia(s) restantes":"")+
    (p.fim?" · vence em "+fmtData(p.fim):"")+"</p>"+
    '<p class="tiny">Mesma conta do app Android. Os dados que você lança aqui sincronizam com o celular.</p>'+
    '<label>Tipo de negócio</label><select id="cfg-tipo" '+(podeEditar()?"":"disabled")+">"+
    [["","Não informado"],["autonomo","Autônomo(a) sem MEI"],["mei","MEI"],["me","ME"],["epp","EPP"],
     ["revendedor","Revendedor(a)"],["servicos","Prestador(a) de serviços"],["loja","Loja física"],
     ["online","Vendedor(a) online / marketplace"]].map(function(o){
       return '<option value="'+o[0]+'"'+(((dados.perfil||{}).tipo_negocio===o[0])?" selected":"")+">"+o[1]+"</option>";}).join("")+
    "</select>"+
    (podeEditar()?'<p><button id="cfg-salvar-tipo" class="btn-soft">Salvar tipo de negócio</button></p>':"")+
  "</div>"+
  '<div class="card" style="margin-top:14px"><h3 style="margin-top:0">Pix para cobrança</h3>'+
    '<p class="tiny">Fica salvo só neste aparelho/navegador. A cobrança cai direto na sua conta.</p>'+
    '<label>Chave Pix</label><input id="pix-chave" value="'+esc(pix.chave||"")+'" placeholder="CPF, telefone, e-mail ou chave aleatória">'+
    '<div class="linha2"><div><label>Nome do recebedor</label><input id="pix-nome" value="'+esc(pix.nome||"")+'"></div>'+
    '<div><label>Cidade</label><input id="pix-cidade" value="'+esc(pix.cidade||"")+'"></div></div>'+
    '<p><button id="pix-salvar" class="btn-soft">Salvar Pix neste aparelho</button></p></div>'+
  '<div class="card" style="margin-top:14px"><h3 style="margin-top:0">Usar como aplicativo</h3>'+
    '<p class="tiny">iPhone: <strong>Compartilhar → Adicionar à Tela de Início</strong>. '+
    'Android/PC: menu do navegador → <strong>Instalar app</strong>. Funciona em tela cheia, com ícone próprio.</p>'+
    '<p><button id="btn-exportar" class="btn-ghost">Exportar meus dados (protegido por senha)</button></p>'+
    '<p class="tiny">O arquivo sai cifrado com a senha que você criar: se for parar na mão de outra pessoa, ela não abre. Guarde a senha — esqueceu, não tem como recuperar.</p></div>';
}

/* ---------- ações / formulários ---------- */
function abrirDialogo(html){ $("dialogo-conteudo").innerHTML=html; $("dialogo").showModal(); }
function fecharDialogo(){ $("dialogo").close(); }
function erro(e){ aviso("app-aviso",e.message||String(e),"erro"); window.scrollTo({top:0,behavior:"smooth"}); }
function recarregar(){ return carregar().then(render).catch(erro); }
function uuid(){ return crypto.randomUUID ? crypto.randomUUID() :
  "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g,function(c){
    var r=Math.random()*16|0; return (c==="x"?r:(r&0x3|0x8)).toString(16);}); }
function gravar(tabela,obj,id){
  obj.updated_at=new Date().toISOString(); obj.ultimo_dispositivo="web";
  if(id) return api("/rest/v1/"+tabela+"?id=eq."+id,{method:"PATCH",body:obj,prefer:"return=representation"});
  obj.id=uuid();
  return api("/rest/v1/"+tabela,{method:"POST",body:obj,prefer:"return=representation"});
}
function opcoesClientes(sel){
  return '<option value="">Sem cliente</option>'+vivos(dados.clientes).map(function(c){
    return '<option value="'+c.id+'"'+(sel===c.id?" selected":"")+">"+esc(c.nome)+"</option>";}).join("");
}
function formLancamento(l,tipoNovo){
  l=l||{tipo:tipoNovo||"receita",data:hojeISO(),pago:true,valor:"",descricao:"",categoria:"",forma_pagamento:""};
  abrirDialogo("<h2>"+(l.id?"Editar lançamento":(l.tipo==="receita"?"Nova venda / serviço":"Nova despesa"))+"</h2>"+
  '<form id="f-lanc"><label>Descrição</label><input name="descricao" required value="'+esc(l.descricao||"")+'">'+
  '<div class="linha2"><div><label>Valor (R$)</label><input name="valor" inputmode="decimal" required value="'+
    esc(l.valor!==undefined&&l.valor!==""?String(l.valor).replace(".",","):"")+'"></div>'+
  '<div><label>Data</label><input name="data" type="date" required value="'+esc(l.data||hojeISO())+'"></div></div>'+
  '<div class="linha2"><div><label>Situação</label><select name="pago">'+
    '<option value="1"'+(l.pago?" selected":"")+'>'+(l.tipo==="receita"?"Já recebi":"Já paguei")+"</option>"+
    '<option value="0"'+(!l.pago?" selected":"")+'>'+(l.tipo==="receita"?"A receber (fiado)":"A pagar")+"</option></select></div>"+
  '<div><label>Vencimento (se em aberto)</label><input name="vencimento" type="date" value="'+esc(l.vencimento||"")+'"></div></div>'+
  '<label>Cliente</label><select name="cliente_id">'+opcoesClientes(l.cliente_id)+"</select>"+
  '<label>Forma de pagamento</label><select name="forma_pagamento">'+
    ["","Pix","Dinheiro","Cartão","Boleto","Transferência"].map(function(f){
      return '<option'+(l.forma_pagamento===f?" selected":"")+">"+f+"</option>";}).join("")+"</select>"+
  '<p class="acoes" style="margin-top:16px"><button type="submit">Salvar</button>'+
  '<button type="button" class="btn-ghost" id="f-cancelar">Cancelar</button></p></form>');
  $("f-cancelar").onclick=fecharDialogo;
  $("f-lanc").onsubmit=function(ev){ ev.preventDefault();
    var f=new FormData(ev.target);
    var obj={tipo:l.tipo,descricao:f.get("descricao"),valor:parseValor(f.get("valor")),
      data:f.get("data"),pago:f.get("pago")==="1",
      vencimento:f.get("vencimento")||null,cliente_id:f.get("cliente_id")||null,
      forma_pagamento:f.get("forma_pagamento")||"",categoria:l.categoria||""};
    if(obj.pago && !l.pago) obj.data_baixa=hojeISO();
    if(!obj.pago) obj.data_baixa=null;
    gravar("lancamentos",obj,l.id).then(function(){ fecharDialogo(); recarregar(); }).catch(erro);
  };
}
function formProduto(p){
  p=p||{nome:"",tipo:"produto",preco:"",custo:"",estoque:0};
  abrirDialogo("<h2>"+(p.id?"Editar item":"Novo item")+'</h2><form id="f-prod">'+
  '<label>Nome</label><input name="nome" required value="'+esc(p.nome)+'">'+
  '<div class="linha2"><div><label>Tipo</label><select name="tipo">'+
    '<option value="produto"'+(p.tipo==="produto"?" selected":"")+">Produto</option>"+
    '<option value="servico"'+(p.tipo==="servico"?" selected":"")+">Serviço</option></select></div>"+
  '<div><label>Estoque</label><input name="estoque" type="number" min="0" value="'+(p.estoque||0)+'"></div></div>'+
  '<div class="linha2"><div><label>Preço (R$)</label><input name="preco" inputmode="decimal" value="'+
    esc(p.preco!==undefined&&p.preco!==""?String(p.preco).replace(".",","):"")+'"></div>'+
  '<div><label>Custo (R$)</label><input name="custo" inputmode="decimal" value="'+
    esc(p.custo!==undefined&&p.custo!==""?String(p.custo).replace(".",","):"")+'"></div></div>'+
  '<p class="acoes" style="margin-top:16px"><button type="submit">Salvar</button>'+
  '<button type="button" class="btn-ghost" id="f-cancelar">Cancelar</button></p></form>');
  $("f-cancelar").onclick=fecharDialogo;
  $("f-prod").onsubmit=function(ev){ ev.preventDefault(); var f=new FormData(ev.target);
    gravar("produtos",{nome:f.get("nome"),tipo:f.get("tipo"),
      preco:parseValor(f.get("preco")),custo:parseValor(f.get("custo")),
      estoque:parseInt(f.get("estoque"),10)||0,arquivado:false},p.id)
      .then(function(){ fecharDialogo(); recarregar(); }).catch(erro); };
}
function formCliente(c){
  c=c||{nome:"",telefone:"",email:"",documento:"",endereco:"",observacoes:""};
  abrirDialogo("<h2>"+(c.id?"Editar cliente":"Novo cliente")+'</h2><form id="f-cli">'+
  '<label>Nome</label><input name="nome" required value="'+esc(c.nome)+'">'+
  '<div class="linha2"><div><label>WhatsApp / telefone</label><input name="telefone" value="'+esc(c.telefone||"")+'"></div>'+
  '<div><label>E-mail</label><input name="email" type="email" value="'+esc(c.email||"")+'"></div></div>'+
  '<label>CPF/CNPJ (opcional)</label><input name="documento" value="'+esc(c.documento||"")+'">'+
  '<p class="acoes" style="margin-top:16px"><button type="submit">Salvar</button>'+
  '<button type="button" class="btn-ghost" id="f-cancelar">Cancelar</button></p></form>');
  $("f-cancelar").onclick=fecharDialogo;
  $("f-cli").onsubmit=function(ev){ ev.preventDefault(); var f=new FormData(ev.target);
    gravar("clientes",{nome:f.get("nome"),telefone:f.get("telefone"),email:f.get("email"),
      documento:f.get("documento"),endereco:c.endereco||"",observacoes:c.observacoes||""},c.id)
      .then(function(){ fecharDialogo(); recarregar(); }).catch(erro); };
}
function confirmar(msg){ return Promise.resolve(window.confirm(msg)); }
function excluir(tabela,id){
  confirmar("Excluir este registro? Ele sai das listas aqui e no app.").then(function(ok){
    if(!ok) return;
    gravar(tabela,{deleted_at:new Date().toISOString()},id).then(recarregar).catch(erro);
  });
}
function cobrarPix(l){
  var pix={}; try{ pix=JSON.parse(localStorage.getItem("erpocket_pix")||"{}"); }catch(e){}
  if(!pix.chave){ aba="config"; render();
    aviso("app-aviso","Cadastre sua chave Pix aqui embaixo para gerar a cobrança.","info"); return; }
  var codigo;
  try{ codigo=pixCopiaECola(pix.chave,pix.nome,pix.cidade,Number(l.valor)||0,
    "ERP"+String(l.id).replace(/-/g,"").slice(0,12)); }
  catch(e){ erro(e); return; }
  var cli=vivos(dados.clientes).filter(function(c){return c.id===l.cliente_id;})[0];
  var tel=cli?String(cli.telefone||"").replace(/\D/g,""):"";
  if(tel && tel.length<=11) tel="55"+tel;
  abrirDialogo("<h2>Cobrança Pix — "+brl(l.valor)+"</h2>"+
    '<p class="tiny">O dinheiro cai direto na sua conta. Depois de receber, toque em “Dar baixa”.</p>'+
    '<label>Pix copia e cola</label><textarea class="pix" id="pix-codigo" readonly rows="4">'+esc(codigo)+"</textarea>"+
    '<p class="acoes" style="margin-top:14px"><button id="pix-copiar">Copiar código</button>'+
    (tel?'<a href="https://wa.me/'+tel+"?text="+encodeURIComponent(
      "Oi! Segue o Pix de "+brl(l.valor)+" referente a "+(l.descricao||"sua compra")+
      ". É só colar no seu banco:\n\n"+codigo)+'" target="_blank" rel="noopener"><button class="btn-soft" type="button">Enviar no WhatsApp</button></a>':"")+
    '<button class="btn-ghost" id="f-cancelar">Fechar</button></p>');
  $("f-cancelar").onclick=fecharDialogo;
  $("pix-copiar").onclick=function(){
    var ta=$("pix-codigo"); ta.select();
    if(navigator.clipboard) navigator.clipboard.writeText(codigo);
    else document.execCommand("copy");
    $("pix-copiar").textContent="Copiado ✓";
  };
}
function ligarAcoes(){
  document.querySelectorAll("[data-filtro]").forEach(function(b){
    b.onclick=function(){ filtroLanc=b.dataset.filtro; render(); };});
  document.querySelectorAll("[data-cat]").forEach(function(b){
    b.onclick=function(){ catAba=b.dataset.cat; render(); };});
  document.querySelectorAll("[data-novo-lanc]").forEach(function(b){
    b.onclick=function(){ formLancamento(null,b.dataset.novoLanc); };});
  document.querySelectorAll("[data-editar-lanc]").forEach(function(b){
    b.onclick=function(){ formLancamento(dados.lancamentos.filter(function(l){
      return l.id===b.dataset.editarLanc;})[0]); };});
  document.querySelectorAll("[data-excluir-lanc]").forEach(function(b){
    b.onclick=function(){ excluir("lancamentos",b.dataset.excluirLanc); };});
  document.querySelectorAll("[data-baixa]").forEach(function(b){
    b.onclick=function(){ gravar("lancamentos",{pago:true,data_baixa:hojeISO()},b.dataset.baixa)
      .then(recarregar).catch(erro); };});
  document.querySelectorAll("[data-pix]").forEach(function(b){
    b.onclick=function(){ cobrarPix(dados.lancamentos.filter(function(l){
      return l.id===b.dataset.pix;})[0]); };});
  document.querySelectorAll("[data-novo-produto]").forEach(function(b){
    b.onclick=function(){ formProduto(null); };});
  document.querySelectorAll("[data-editar-produto]").forEach(function(b){
    b.onclick=function(){ formProduto(dados.produtos.filter(function(p){
      return p.id===b.dataset.editarProduto;})[0]); };});
  document.querySelectorAll("[data-excluir-produto]").forEach(function(b){
    b.onclick=function(){ excluir("produtos",b.dataset.excluirProduto); };});
  document.querySelectorAll("[data-novo-cliente]").forEach(function(b){
    b.onclick=function(){ formCliente(null); };});
  document.querySelectorAll("[data-editar-cliente]").forEach(function(b){
    b.onclick=function(){ formCliente(dados.clientes.filter(function(c){
      return c.id===b.dataset.editarCliente;})[0]); };});
  document.querySelectorAll("[data-excluir-cliente]").forEach(function(b){
    b.onclick=function(){ excluir("clientes",b.dataset.excluirCliente); };});
  document.querySelectorAll("[data-gerar-contrato]").forEach(function(b){
    b.onclick=function(){
      var c=dados.contratos.filter(function(x){return x.id===b.dataset.gerarContrato;})[0];
      var comp=competenciaContrato(c);
      var ja=vivos(dados.lancamentos).some(function(l){
        return l.contrato_id===c.id && l.competencia===comp.competencia;});
      if(ja){ aviso("app-aviso","A cobrança de "+comp.competencia+" deste contrato já foi gerada.","info"); return; }
      gravar("lancamentos",{tipo:"receita",descricao:c.titulo||"Contrato",valor:c.valor,
        data:hojeISO(),pago:false,vencimento:comp.vencimento,cliente_id:c.cliente_id||null,
        contrato_id:c.id,competencia:comp.competencia,categoria:"contrato",forma_pagamento:""})
        .then(function(){ aviso("app-aviso","Cobrança de "+comp.competencia+" gerada em Contas → A receber.","ok"); recarregar(); })
        .catch(function(e){ if(e.status===409) aviso("app-aviso","Essa cobrança já existe.","info"); else erro(e); });
    };});
  var salvarTipo=$("cfg-salvar-tipo");
  if(salvarTipo) salvarTipo.onclick=function(){
    api("/rest/v1/perfis?id=eq."+dados.perfil.id,{method:"PATCH",
      body:{tipo_negocio:$("cfg-tipo").value,updated_at:new Date().toISOString()}})
      .then(function(){ aviso("app-aviso","Tipo de negócio salvo.","ok"); recarregar(); }).catch(erro); };
  var pixSalvar=$("pix-salvar");
  if(pixSalvar) pixSalvar.onclick=function(){
    localStorage.setItem("erpocket_pix",JSON.stringify({chave:$("pix-chave").value.trim(),
      nome:$("pix-nome").value.trim(),cidade:$("pix-cidade").value.trim()}));
    aviso("app-aviso","Pix salvo neste aparelho.","ok"); };
  var exp=$("btn-exportar");
  if(exp) exp.onclick=function(){ dialogoExportarProtegido(); };
}

/* ---------- exportar protegido por senha (mesmo formato do Android) ---------- */
function b64(bytes){ var s=""; bytes.forEach(function(b){ s+=String.fromCharCode(b); }); return btoa(s); }
function dialogoExportarProtegido(){
  if(!window.crypto || !crypto.subtle){
    aviso("app-aviso","Este navegador não suporta a proteção por senha aqui. Exporte pelo app Android.","erro");
    return;
  }
  abrirDialogo("<h2>Proteger exportação com senha</h2>"+
  '<form id="f-exportar"><p class="tiny">Se o arquivo for parar na mão de outra pessoa, ela não consegue abrir. Guarde a senha: esqueceu, o arquivo não abre — não tem como recuperar.</p>'+
  '<label>Senha (mínimo 6 caracteres)</label><input name="senha" type="password" required autocomplete="new-password">'+
  '<label>Repita a senha</label><input name="confirma" type="password" required autocomplete="new-password">'+
  '<p class="tiny" id="exp-erro" style="color:#b3261e"></p>'+
  '<div class="acoes-form"><button type="button" class="btn-ghost" onclick="fecharDialogo()">Cancelar</button>'+
  '<button class="btn-primary" type="submit">Proteger e baixar</button></div></form>');
  $("f-exportar").onsubmit=function(ev){
    ev.preventDefault();
    var f=ev.target, senha=f.senha.value;
    if(senha.length<6){ $("exp-erro").textContent="Senha muito curta: use pelo menos 6 caracteres."; return; }
    if(senha!==f.confirma.value){ $("exp-erro").textContent="As senhas não são iguais. Confira e tente de novo."; return; }
    var btn=f.querySelector('[type="submit"]'); btn.disabled=true; btn.textContent="Protegendo…";
    cifrarComSenha(JSON.stringify(dados,null,2),senha).then(function(envelope){
      var blob=new Blob([envelope],{type:"application/json"});
      var a=document.createElement("a"); a.href=URL.createObjectURL(blob);
      a.download="erpocket-dados-protegido.json"; a.click(); URL.revokeObjectURL(a.href);
      fecharDialogo();
      aviso("app-aviso","Dados exportados e protegidos por senha. Guarde o arquivo e a senha.","ok");
    }).catch(function(e){ $("exp-erro").textContent="Não consegui proteger agora. Tente de novo.";
      btn.disabled=false; btn.textContent="Proteger e baixar"; });
  };
}
function cifrarComSenha(texto,senha){
  var enc=new TextEncoder(), sal=crypto.getRandomValues(new Uint8Array(16)),
      iv=crypto.getRandomValues(new Uint8Array(12)), iteracoes=600000;
  return crypto.subtle.importKey("raw",enc.encode(senha),"PBKDF2",false,["deriveKey"])
  .then(function(material){
    return crypto.subtle.deriveKey(
      {name:"PBKDF2",hash:"SHA-256",salt:sal,iterations:iteracoes},
      material,{name:"AES-GCM",length:256},false,["encrypt"]);
  }).then(function(chave){
    return crypto.subtle.encrypt(
      {name:"AES-GCM",iv:iv,additionalData:enc.encode("erpocket-backup-cifrado-v1")},
      chave,enc.encode(texto));
  }).then(function(cifrado){
    return JSON.stringify({app:"erpocket",backup_cifrado:1,algoritmo:"AES-256-GCM",
      kdf:"PBKDF2-HMAC-SHA256",iteracoes:iteracoes,sal:b64(sal),iv:b64(iv),
      dados:b64(new Uint8Array(cifrado))},null,2)+"\n";
  });
}

/* ---------- entrada ---------- */
function entrarNoApp(){
  return carregar().then(function(){
    if(dados.plano && dados.plano.deve_trocar_senha){
      $("form-login").classList.add("oculto");
      $("form-trocar-senha").classList.remove("oculto");
      return;
    }
    $("tela-login").style.display="none";
    $("tela-app").classList.add("ativo");
    render();
  });
}
$("form-login").onsubmit=function(ev){
  ev.preventDefault();
  var btn=$("btn-entrar"); btn.disabled=true; btn.textContent="Entrando…";
  fetch(SUPABASE_URL+"/auth/v1/token?grant_type=password",{method:"POST",
    headers:{"apikey":SUPABASE_KEY,"content-type":"application/json"},
    body:JSON.stringify({email:$("login-email").value.trim(),password:$("login-senha").value})})
  .then(function(r){ return r.json().then(function(j){
    if(!r.ok) throw new Error(j.error_description||j.msg||"E-mail ou senha incorretos.");
    sessao=j; salvarSessao(); return entrarNoApp();
  });})
  .catch(function(e){ aviso("login-aviso",e.message,"erro"); })
  .finally(function(){ btn.disabled=false; btn.textContent="Entrar"; });
};
$("form-trocar-senha").onsubmit=function(ev){
  ev.preventDefault();
  api("/auth/v1/user",{method:"PUT",body:{password:$("nova-senha").value}})
    .then(function(){ return api("/rest/v1/rpc/marcar_senha_trocada",{method:"POST",body:{}}); })
    .then(function(){ return entrarNoApp(); })
    .catch(function(e){ aviso("login-aviso",e.message,"erro"); });
};
$("btn-sair").onclick=function(){
  if(sessao) fetch(SUPABASE_URL+"/auth/v1/logout",{method:"POST",
    headers:{"apikey":SUPABASE_KEY,"authorization":"Bearer "+sessao.access_token}}).catch(function(){});
  sair();
};
if("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(function(){});
if(sessao && sessao.access_token) entrarNoApp().catch(function(){ sair(); });
}

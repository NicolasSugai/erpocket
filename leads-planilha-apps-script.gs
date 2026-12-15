/**
 * Erpocket — sincroniza leads do Supabase para esta planilha.
 * Cole em Extensões → Apps Script da SUA planilha (acesso restrito,
 * só você). Depois: Configurações do projeto → Propriedades do
 * script → adicione:
 *   SUPABASE_URL        = https://xqvlordqozyhqsvzovcb.supabase.co
 *   SUPABASE_SERVICE_KEY = service_role do projeto (Project Settings
 *                          → API Keys). NUNCA compartilhe nem cole
 *                          em outro lugar: ela lê todos os leads.
 * Rode sincronizarLeads() uma vez (autoriza) e crie um acionador
 * de tempo (relógio → a cada 1 hora). Custo: R$ 0.
 * A planilha é espelho de estudo: a fonte da verdade é o Supabase.
 * Não edite linhas aqui esperando voltar pro banco.
 */
var ABA = 'Leads';
var COLUNAS = ['id','data_pedido','nome','email','whatsapp','tipo_negocio',
  'o_que_vende','canal_principal','faturamento_faixa','maior_dor',
  'sistema_atual','origem','utm_source','utm_medium','utm_campaign',
  'status','decidida_em','ativou_em','pagou_em','consentimento',
  'consentimento_em'];

function sincronizarLeads() {
  var props = PropertiesService.getScriptProperties();
  var url = props.getProperty('SUPABASE_URL');
  var key = props.getProperty('SUPABASE_SERVICE_KEY');
  if (!url || !key) throw new Error('Faltam SUPABASE_URL / SUPABASE_SERVICE_KEY nas propriedades do script.');

  var resp = UrlFetchApp.fetch(
    url + '/rest/v1/leads_exportacao?select=*&order=data_pedido.asc&limit=5000',
    { headers: { apikey: key, Authorization: 'Bearer ' + key },
      muteHttpExceptions: true });
  if (resp.getResponseCode() !== 200)
    throw new Error('Supabase respondeu ' + resp.getResponseCode() + ': ' + resp.getContentText().slice(0, 300));
  var leads = JSON.parse(resp.getContentText());

  var ss = SpreadsheetApp.getActiveSpreadsheet();
  var aba = ss.getSheetByName(ABA) || ss.insertSheet(ABA);
  aba.clearContents();
  var linhas = [COLUNAS];
  leads.forEach(function (l) {
    linhas.push(COLUNAS.map(function (c) {
      var v = l[c];
      return v === null || v === undefined ? '' : v;
    }));
  });
  aba.getRange(1, 1, linhas.length, COLUNAS.length).setValues(linhas);
  aba.setFrozenRows(1);
  aba.autoResizeColumns(1, COLUNAS.length);
  Logger.log(leads.length + ' leads sincronizados em ' + new Date());
}

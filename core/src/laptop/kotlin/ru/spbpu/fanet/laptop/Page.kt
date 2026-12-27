package ru.spbpu.fanet.laptop

/** Страница окна программы ноутбука. Без знака доллара: строка Kotlin. */
object Page {
    const val HTML = """<!DOCTYPE html>
<html lang="ru"><head><meta charset="utf-8"><title>FANET KE</title>
<style>
:root{--bg:#f7f7f5;--card:#fff;--line:#e6e5e0;--line2:#d4d3cc;--tx:#1f1f1d;--tx2:#6b6a64;--tx3:#9a998f;
--ok:#2f7a3c;--okb:#e5f2e3;--bad:#b3362e;--badb:#f8e3e1;--run:#2a5db0;--runb:#e4ecf9;--warn:#8a5a00;--warnb:#fbf0d9}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--tx);font:14px/1.45 "Segoe UI",system-ui,-apple-system,sans-serif}
header{display:flex;align-items:center;gap:20px;padding:18px 28px 0}
.brand{font-size:17px;font-weight:600;letter-spacing:.2px}
.ver{color:var(--tx3);font-size:12px;margin-left:6px;font-weight:400}
.ip{margin-left:auto;color:var(--tx2)}
.ip b{font:600 18px/1 Consolas,"Cascadia Mono",monospace;color:var(--tx);margin-left:8px;letter-spacing:.5px}
button{font:inherit;border:1px solid var(--line2);background:var(--card);color:var(--tx);border-radius:8px;padding:6px 14px;cursor:pointer}
button:hover{border-color:var(--tx3)}
button.primary{background:var(--tx);color:#fff;border-color:var(--tx)}
button.primary:disabled{background:var(--line2);border-color:var(--line2);cursor:default}
nav{display:flex;gap:4px;padding:14px 28px 0;border-bottom:1px solid var(--line)}
nav a{padding:8px 14px;color:var(--tx2);cursor:pointer;border-bottom:2px solid transparent;margin-bottom:-1px;user-select:none}
nav a.on{color:var(--tx);border-color:var(--tx)}
main{padding:18px 28px 0}
.page{display:none}.page.on{display:block}
table{width:100%;border-collapse:collapse;background:var(--card);border:1px solid var(--line);border-radius:10px;overflow:hidden}
th{font-weight:400;color:var(--tx3);font-size:12px;text-align:left;padding:10px 14px;border-bottom:1px solid var(--line)}
td{padding:11px 14px;border-bottom:1px solid var(--line);vertical-align:middle}
tr:last-child td{border-bottom:none}
tbody tr{cursor:pointer}tbody tr:hover{background:#fbfbfa}tbody tr.sel{background:#f3f3f0}
.num{color:var(--tx3);width:56px}
.id{display:inline-flex;align-items:center;justify-content:center;min-width:26px;height:26px;padding:0 6px;border-radius:13px;background:var(--tx);color:#fff;font-weight:600;font-size:13px}
.id.sm{min-width:22px;height:22px;font-size:12px;margin-right:8px}
.nm{font-weight:500}.sub{color:var(--tx3);font-size:12px;margin-top:2px}table.calt{table-layout:fixed}table.calt td{overflow:hidden}table.calt .sub,table.calt .nm{white-space:nowrap;overflow:hidden;text-overflow:ellipsis}table.calt .pill{max-width:200px;overflow:hidden;text-overflow:ellipsis}
.dot{display:inline-block;width:7px;height:7px;border-radius:50%;margin-left:8px;vertical-align:1px;background:var(--line2)}
.dot.on{background:var(--ok)}
.pill{display:inline-flex;align-items:center;gap:6px;padding:3px 10px;border-radius:999px;font-size:13px;white-space:nowrap}
.p-ok{background:var(--okb);color:var(--ok)}.p-bad{background:var(--badb);color:var(--bad)}
.p-run{background:var(--runb);color:var(--run)}.p-no{background:#f1f0ec;color:var(--tx3)}
.p-wait{background:#f1f0ec;color:var(--tx2)}.p-warn{background:var(--warnb);color:var(--warn)}
.when{color:var(--tx3);font-size:12px;margin-left:8px}
.spin{width:11px;height:11px;border:2px solid currentColor;border-right-color:transparent;border-radius:50%;animation:sp 1s linear infinite}
@keyframes sp{to{transform:rotate(360deg)}}
.empty{padding:28px;text-align:center;color:var(--tx3);background:var(--card);border:1px dashed var(--line2);border-radius:10px}
.cols{display:grid;grid-template-columns:1fr 1fr 1fr;gap:16px}
.zone{background:var(--card);border:1px solid var(--line);border-radius:10px;padding:12px;min-height:180px}
.zone.drag{border-color:var(--run);background:#f8fbff}
.zt{font-size:12px;color:var(--tx3);margin-bottom:10px;display:flex;justify-content:space-between}
.card{border:1px solid var(--line);border-radius:8px;padding:9px 12px;margin-bottom:8px;background:var(--card);cursor:grab;display:flex;justify-content:space-between;align-items:center;gap:8px}
.card:hover{border-color:var(--line2)}
.card.off{cursor:default;color:var(--tx3);background:#fafaf8}
.card .r{font-size:12px;color:var(--tx3)}
.tag{font-size:11px;padding:1px 7px;border-radius:999px}
.bar{display:flex;align-items:center;gap:14px;margin-top:16px}
.hint{color:var(--tx3);font-size:12px}
.err{color:var(--bad)}
.res{margin-top:16px;background:var(--card);border:1px solid var(--line);border-radius:10px;padding:12px 14px;font:12px/1.5 Consolas,"Cascadia Mono",monospace;white-space:pre;overflow:auto;max-height:360px}
.logw{margin:22px 28px 24px}
.chips{display:flex;gap:6px;flex-wrap:wrap;margin-bottom:8px}
.chip{padding:3px 11px;border-radius:999px;border:1px solid var(--line);color:var(--tx2);cursor:pointer;font-size:13px;background:var(--card)}
.chip.on{border-color:var(--tx);color:var(--tx)}
.cnt{display:inline-flex;align-items:center;gap:6px}.cnt button{padding:0 9px;height:26px;line-height:24px}
.cnt input{width:44px;text-align:center;font:inherit;border:1px solid var(--line2);border-radius:6px;height:26px}
.params{display:flex;gap:18px;align-items:center;margin-top:14px;color:var(--tx2)}
.params input[type=text]{width:56px;font:inherit;border:1px solid var(--line2);border-radius:6px;padding:3px 6px}
table.mt td,table.mt th{padding:9px 12px}table.mt td.r{text-align:right;font-variant-numeric:tabular-nums}
.link{color:var(--run);cursor:pointer;font-size:12px;margin-left:10px}
.qt{font-size:12px;color:var(--tx2);margin-left:8px;cursor:pointer;white-space:nowrap;user-select:none}
.qt input{margin:0 3px 0 0;vertical-align:-2px;cursor:pointer}
#log{height:420px;overflow:auto;background:var(--card);border:1px solid var(--line);border-radius:10px;padding:10px 14px;font:12px/1.55 Consolas,"Cascadia Mono",monospace;white-space:pre-wrap;color:#3a3a36}
</style></head><body>
<header><span class="brand">FANET KE<span class="ver" id="ver"></span></span>
<span class="ip">IP ноутбука для телефонов<b id="ip">…</b></span>
<button onclick="fetch('/api/open')">Папка отчётов</button><button onclick="quit()">Выход</button></header>
<nav><a id="tab-cal" class="on" onclick="tab('cal')">Калибровки</a><a id="tab-st" onclick="tab('st')">Стенд</a><a id="tab-md" onclick="tab('md')">Модель</a></nav>
<main>
<section class="page on" id="page-cal">
<table class="calt"><colgroup><col style="width:110px"><col><col style="width:290px"><col style="width:290px"></colgroup><thead><tr><th>№ на связи</th><th>Телефон</th><th>Процессор</th><th>Радиомодуль</th></tr></thead><tbody id="cal"></tbody></table>
<div class="empty" id="cal-empty" style="display:none">Телефонов пока нет. На телефоне впишите IP ноутбука и запустите калибровку.</div>
</section>
<section class="page" id="page-st">
<div class="cols">
<div class="zone" data-z="pool"><div class="zt"><span>Готовы к стенду</span></div><div id="z-pool"></div><div id="z-off"></div></div>
<div class="zone" data-z="y"><div class="zt"><span>Группа — ключи распределены (Y)</span><span id="ny"></span></div><div id="z-y"></div></div>
<div class="zone" data-z="z"><div class="zt"><span>Вступает в группу (Z)</span></div><div id="z-z"></div></div>
</div>
<div class="bar"><button class="primary" id="go" onclick="go()">Начать стенд</button><button id="stop" style="display:none" onclick="stopSt()">Остановить стенд</button><span id="sum" class="hint"></span><span id="msg" class="err"></span></div>
<div class="hint" style="margin-top:8px">Перетащите телефоны в зоны или щёлкайте: готов → группа → вступает → готов. На телефоне — «Стенд». После стенда (и после «Остановить стенд») телефоны подключаются снова сами и остаются в своих зонах; серый — ещё не на связи (щелчок — убрать из зоны).</div>
<div class="res" id="res" style="display:none"></div>
</section>
<section class="page" id="page-md">
<div class="cols">
<div class="zone" data-m="pool"><div class="zt"><span>Откалиброванные модели телефонов</span></div><div id="m-pool"></div></div>
<div class="zone" data-m="y"><div class="zt"><span>Группа — ключи распределены (Y)</span><span id="mny"></span></div><div id="m-y"></div></div>
<div class="zone" data-m="z"><div class="zt"><span>Вступает в группу (Z)</span></div><div id="m-z"></div></div>
</div>
<div class="params"><label><input type="radio" name="mmode" id="mone" checked onchange="mclear();drawMd()"> конкретная сеть (Z и группа)</label>
<label><input type="radio" name="mmode" id="mser" onchange="mclear();drawMd()"> одно устройство — масштабирование: устройство — вступающий (Z), группа из таких же, n от <input type="text" id="nfrom" value="1"> до <input type="text" id="nto" value="30"></label>
<label><input type="checkbox" id="mch" checked> общий канал точки доступа</label></div>
<div class="bar"><button class="primary" id="mgo" onclick="mrun()">Рассчитать</button><button id="mstop" style="display:none" onclick="fetch('/api/model/stop')">Остановить</button><span id="msum" class="hint"></span><span id="mmsg" class="err"></span></div>
<div id="mres"></div>
</section>
</main>
<div class="logw"><div class="chips" id="chips"></div><div id="log"></div></div>
<script>
var S=null,sel='_',logN=0,logKey=null,assign={},dragging=false,quiet=null;
function el(t,c,x){var e=document.createElement(t);if(c)e.className=c;if(x!=null)e.textContent=x;return e}
function tab(t){['cal','st','md'].forEach(function(k){document.getElementById('tab-'+k).className=k==t?'on':'';document.getElementById('page-'+k).className='page'+(k==t?' on':'')})}
function mmss(s){var m=Math.floor(s/60),x=s%60;return m+':'+(x<10?'0':'')+x}
function cell(d,k){var r=d[k],c=el('td');
 if(d.busy==k){var p=el('span','pill p-run');p.appendChild(el('span','spin'));p.appendChild(el('span',null,d.eta!=null?mmss(d.eta):mmss(d.sec)));if(d.eta!=null)p.title='примерно осталось до конца';c.appendChild(p)}
 else if(r){var p=el('span','pill '+(r.ok?'p-ok':'p-bad'),r.ok?(r.t.indexOf('шумн')>0?'годная, шумная':'годная'):r.t.replace(' — повторите','').replace(' — повторить',''));p.title=r.t;c.appendChild(p);c.appendChild(el('span','when',r.time))}
 else c.appendChild(el('span','pill p-no','?'));
 return c}
function drawCal(){var tb=document.getElementById('cal');tb.innerHTML='';
 document.getElementById('cal-empty').style.display=S.devices.length?'none':'block';
 S.devices.forEach(function(d,i){var tr=el('tr',d.key==sel?'sel':null);tr.onclick=function(){pick(d.key)};
  var nt=el('td','num');if(d.id!=null)nt.appendChild(el('span','id',d.id));else nt.textContent='—';tr.appendChild(nt);var t=el('td');var n=el('div','nm',d.name);var dot=el('span','dot'+(d.ready||d.busy?' on':''));dot.title=d.ready?'готов к стенду':(d.busy?'на связи':'не на связи');n.appendChild(dot);t.appendChild(n);
  var sub=[];if(d.bat!=null)sub.push('заряд '+d.bat+' %');if(d.calBat!=null)sub.push('на калибровке '+d.calBat+' %');if(d.busy&&d.stage)sub.push(d.stage);if(d.ready)sub.push('готов к стенду');if(d.busy=='stand')sub.push('стенд, узел '+d.role);
  t.appendChild(el('div','sub',sub.join(' · ')));tr.appendChild(t);tr.appendChild(cell(d,'cpu'));tr.appendChild(cell(d,'radio'));tb.appendChild(tr)})}
function calOk(d){return d.cpu&&d.cpu.ok&&d.radio&&d.radio.ok}
function card(d,where){var c=el('div','card'+(d.ready?'':' off'));c.draggable=!!d.ready;var a=el('span');if(d.id!=null)a.appendChild(el('span','id sm',d.id));a.appendChild(document.createTextNode(d.name));c.appendChild(a);
 var r=el('span','r');if(!calOk(d)){r.appendChild(el('span','tag p-bad','нет годной калибровки'))}else if(d.bat!=null&&d.calBat!=null&&Math.abs(d.bat-d.calBat)>15){var w=el('span','tag p-warn',d.bat+' %, на калибровке '+d.calBat+' %');w.title='Показания тока зависят от заряда';r.appendChild(w)}else if(d.bat!=null)r.textContent=d.bat+' %';
 if(d.busy=='stand'){r.textContent='';r.appendChild(el('span','tag p-run',d.role))}else if(!d.ready&&where=='off'){r.textContent=d.busy?'калибровка':'не на связи'}
 // «тихий» — телефон, по которому сравнивается модель (один на стенд; выбор второго снимает первый)
 if((where=='z'||where=='y')&&d.busy!='stand'){var ql=el('label','qt');var qb=document.createElement('input');qb.type='checkbox';qb.checked=quiet==d.key;
  ql.title='Сравнивать модель по этому телефону (иначе программа выберет телефон с наименьшей ошибкой замера)';
  ql.onclick=function(e){e.stopPropagation()};qb.onchange=function(){quiet=qb.checked?d.key:null;drawSt()};ql.appendChild(qb);ql.appendChild(document.createTextNode('тихий'));r.appendChild(ql)}
 c.appendChild(r);
 if(!d.ready&&assign[d.key]&&d.busy!='stand'){c.onclick=function(){put(d.key,'pool')}}
 if(d.ready){c.ondragstart=function(e){dragging=true;e.dataTransfer.setData('text/plain',d.key)};c.ondragend=function(){dragging=false;drawSt()};c.onclick=function(){var s=assign[d.key]||'pool';var nx=s=='pool'?'y':(s=='y'?'z':'pool');put(d.key,nx)}}
 return c}
function put(k,z){if(z=='z'){for(var x in assign)if(assign[x]=='z')assign[x]='y'}if(z=='pool'){delete assign[k];if(quiet==k)quiet=null}else assign[k]=z;drawSt()}
function drawSt(){['pool','off','y','z'].forEach(function(z){document.getElementById('z-'+z).innerHTML=''});
 if(quiet&&!assign[quiet])quiet=null;
 var ny=0,nz=0;var notReady=0;S.devices.forEach(function(d){
  // Телефон остаётся в своей зоне, пока он на стенде или переподключается после него (серый — не на связи)
  var z=d.busy=='stand'?(d.role=='Z'?'z':'y'):(assign[d.key]||(d.ready?'pool':'off'));if((z=='y'||z=='z')&&d.busy!='stand'&&!d.ready)notReady++;if(z=='y')ny++;if(z=='z')nz++;document.getElementById('z-'+z).appendChild(card(d,z))});
 document.getElementById('ny').textContent=ny?'n = '+ny:'';
 var g=document.getElementById('go');g.disabled=S.stand||!ny||!nz||notReady>0;document.getElementById('stop').style.display=S.stand?'':'none';g.style.display=S.stand?'none':'';
 var sm=document.getElementById('sum');sm.innerHTML='';if(S.stand){var sp=el('span','pill p-run');sp.appendChild(el('span','spin'));if(S.standEta!=null){sp.appendChild(el('span',null,mmss(S.standEta)));sp.title='примерно осталось до конца стенда'}sm.appendChild(sp)}else sm.textContent=notReady?'Ждём подключения телефонов: '+notReady:(ny&&nz?'Стенд из '+(ny+1)+' телефонов, n = '+ny:'Нужны вступающий телефон (Z) и хотя бы один телефон группы (Y)');
 var rs=document.getElementById('res');rs.style.display=S.compare?'block':'none';rs.textContent=S.compare}
function stopSt(){if(!confirm('Остановить стенд? Замер этого стенда не сохранится; телефоны подключатся снова сами.'))return;
 fetch('/api/stand/stop').then(function(r){return r.json()}).then(function(j){document.getElementById('msg').textContent=j.error||'';poll()})}
function go(){var z=null,y=[];for(var k in assign){if(assign[k]=='z')z=k;else y.push(k)}
 document.getElementById('msg').textContent='';
 fetch('/api/stand?z='+encodeURIComponent(z)+'&y='+encodeURIComponent(y.join(','))+'&quiet='+encodeURIComponent(quiet||'')).then(function(r){return r.json()}).then(function(j){if(j.error)document.getElementById('msg').textContent=j.error;else poll()})}
document.querySelectorAll('.zone').forEach(function(z){z.ondragover=function(e){e.preventDefault();z.classList.add('drag')};z.ondragleave=function(){z.classList.remove('drag')};
 z.ondrop=function(e){e.preventDefault();dragging=false;z.classList.remove('drag');var k=e.dataTransfer.getData('text/plain');if(k)put(k,z.getAttribute('data-z'))}});
function pick(k){sel=k;drawChips();drawCal()}
function drawChips(){var c=document.getElementById('chips');c.innerHTML='';var a=[{key:'_',name:'Общее'}].concat(S.devices);
 a.forEach(function(d){var x=el('span','chip'+(d.key==sel?' on':''),(d.id!=null?'№'+d.id+'  ':'')+d.name);x.onclick=function(){pick(d.key)};c.appendChild(x)})}
function pollLog(){if(logKey!=sel){logKey=sel;logN=0;document.getElementById('log').textContent=''}
 var k=sel;fetch('/api/log?d='+encodeURIComponent(k)+'&from='+logN).then(function(r){return r.json()}).then(function(j){if(k!=logKey)return;
  var L=document.getElementById('log');var bottom=L.scrollHeight-L.scrollTop-L.clientHeight<30;
  if(j.n<logN){L.textContent='';logN=0;return}
  if(j.lines.length){L.appendChild(document.createTextNode(j.lines.join('\n')+'\n'));logN=j.n;if(bottom)L.scrollTop=L.scrollHeight}})}
var inflight=false,fails=0;
function poll(){if(inflight)return;inflight=true;var ac=new AbortController();setTimeout(function(){ac.abort()},5000);
 fetch('/api/state',{signal:ac.signal}).then(function(r){if(!r.ok)throw new Error('http '+r.status);return r.json()}).then(function(j){inflight=false;fails=0;S=j;
  document.getElementById('ver').textContent=j.ver;document.getElementById('ip').textContent=j.ips.length?j.ips.join('  или  '):'не определён';
  try{drawCal();if(!dragging)drawSt();var ae=document.activeElement;if(!mdrag&&!(ae&&ae.tagName=='INPUT'&&ae.closest&&ae.closest('#page-md')))drawMd();drawChips();pollLog()}catch(e){console.error(e)}
 }).catch(function(){inflight=false;fails++;if(fails>=5)document.getElementById('ip').textContent='нет связи с программой'})}
function busy(){return S&&(S.stand||S.devices.some(function(d){return d.busy}))}
function quit(){if(busy()&&!confirm('Идёт калибровка или стенд — они прервутся. Закрыть программу?'))return;fetch('/api/quit').then(function(){document.body.innerHTML='<p style="padding:40px;color:#6b6a64">Программа закрыта. Окно можно закрыть.</p>';window.close()})}
window.addEventListener('beforeunload',function(e){if(busy()){e.preventDefault();e.returnValue=''}});
window.addEventListener('pagehide',function(e){if(!e.persisted)navigator.sendBeacon('/api/bye')});
document.addEventListener('visibilitychange',function(){if(!document.hidden)poll()});
var my={},mz=null,mdrag=false,mbusy=false,mdl={};
// Задержка доставки у каждой модели — замеренная (из калибровки радиомодуля), можно изменить
function mdelayOf(k){var d=mdl[k];if(!d){mdl[k]={v:null,src:'',ed:false};fetch('/api/model/delay?k='+encodeURIComponent(k)).then(function(r){return r.json()}).then(function(j){
  var x=mdl[k];if(j.ms!=null&&!x.ed){x.v=Math.round(j.ms*10)/10;x.src=j.src;x.meas=x.v}else if(j.ms==null){x.src='замера нет — общее значение'}drawMd()}).catch(function(){});return null}return d.v}
function delayBox(k){var w=el('span','cnt');w.appendChild(el('span','hint','доставка, мс '));var inp=document.createElement('input');var d=mdl[k];
 inp.value=d&&d.v!=null?String(d.v).replace('.',','):'';inp.placeholder=document.getElementById('mdelay').value;inp.style.width='4em';
 inp.title=d?(d.ed?'изменено вручную'+(d.meas!=null?'; замер '+String(d.meas).replace('.',','):''):d.src):'';
 inp.onchange=function(){var v=parseFloat(inp.value.replace(',','.'));var x=mdl[k];if(isNaN(v)){x.v=x.meas!=null?x.meas:null;x.ed=false}else{x.v=v;x.ed=x.meas==null||Math.abs(v-x.meas)>1e-9}drawMd()};
 w.appendChild(inp);if(d&&d.ed){var r=el('span','link','замер');r.title='вернуть замеренное значение';r.onclick=function(){d.v=d.meas!=null?d.meas:null;d.ed=false;drawMd()};w.appendChild(r)}
 else if(d&&d.src)w.appendChild(el('span','hint',d.meas!=null?' (замер)':' (общее)'));return w}
function models(){return S?S.devices.filter(function(d){return d.cpu&&d.cpu.ok&&d.radio&&d.radio.ok}):[]}
function mname(k){var d=S.devices.filter(function(x){return x.key==k})[0];return d?d.name:k}
function mset(k,c){if(c<=0)delete my[k];else my[k]=Math.min(c,1000);drawMd()}
function drawMd(){if(!S)return;var pool=document.getElementById('m-pool');pool.innerHTML='';
 var ms=models();if(!ms.length)pool.appendChild(el('div','hint','Нет телефонов с годными калибровками процессора и радиомодуля.'));
 ms.forEach(function(d){var c=el('div','card');c.draggable=true;var a=el('span',null,d.name);c.appendChild(a);var z=el('span','link','в Z');
  z.onclick=function(e){e.stopPropagation();mz=d.key;drawMd()};c.appendChild(z);
  c.onclick=function(){mset(d.key,(my[d.key]||0)+1)};c.ondragstart=function(e){mdrag=true;e.dataTransfer.setData('text/plain','m:'+d.key)};c.ondragend=function(){mdrag=false};pool.appendChild(c)});
 var y=document.getElementById('m-y');y.innerHTML='';var n=0;
 Object.keys(my).forEach(function(k){n+=my[k];var c=el('div','card');c.style.cursor='default';c.appendChild(el('span',null,mname(k)));
  var w=el('span','cnt');var mi=el('button',null,'−');mi.onclick=function(){mset(k,my[k]-1)};var inp=document.createElement('input');inp.value=my[k];
  inp.onchange=function(){mset(k,parseInt(inp.value)||0)};var pl=el('button',null,'+');pl.onclick=function(){mset(k,my[k]+1)};
  var x=el('span','link','убрать');x.onclick=function(){mset(k,0)};w.appendChild(mi);w.appendChild(inp);w.appendChild(pl);w.appendChild(x);c.appendChild(w);y.appendChild(c)});
 document.getElementById('mny').textContent=n?'n = '+n:'';
 var z=document.getElementById('m-z');z.innerHTML='';if(mz){var c=el('div','card');c.style.cursor='default';c.appendChild(el('span',null,mname(mz)));var x=el('span','link','убрать');x.onclick=function(){mz=null;drawMd()};c.appendChild(x);z.appendChild(c)}
 var ser=document.getElementById('mser').checked;document.getElementById('mgo').disabled=mbusy||!(mz&&(ser||(n>0&&n<=1000)));document.getElementById('mstop').style.display=mbusy?'':'none';
 if(!mbusy)document.getElementById('msum').textContent=''}
document.querySelectorAll('[data-m]').forEach(function(z){z.ondragover=function(e){e.preventDefault();z.classList.add('drag')};z.ondragleave=function(){z.classList.remove('drag')};
 z.ondrop=function(e){e.preventDefault();z.classList.remove('drag');mdrag=false;var k=e.dataTransfer.getData('text/plain');if(k.indexOf('m:')!=0)return;k=k.substring(2);var w=z.getAttribute('data-m');
  if(w=='y')mset(k,(my[k]||0)+1);else if(w=='z'){mz=k;drawMd()}}});
function fmt(x,d){return x.toLocaleString('ru-RU',{minimumFractionDigits:d,maximumFractionDigits:d})}
function mdv(k){var d=mdl[k];return d&&d.v!=null?String(d.v):''}
function mrun(){var y=Object.keys(my).map(function(k){return k+':'+my[k]}).join(',');var msg=document.getElementById('mmsg');msg.textContent='';
 mbusy=true;drawMd();document.getElementById('msum').textContent='Считаю…';var ser=document.getElementById('mser').checked;
 fetch('/api/fmodel?mode='+(ser?'ser':'cfg')+'&z='+encodeURIComponent(mz)+'&y='+encodeURIComponent(y)+'&channel='+(document.getElementById('mch').checked?1:0)+(ser?'&ns='+nlist().join(','):''))
 .then(function(r){return r.json()}).then(function(j){if(j.error){mbusy=false;drawMd();msg.textContent=j.error;return}setTimeout(mpoll,500)}).catch(function(e){mbusy=false;drawMd();msg.textContent='Ошибка: '+e})}
function mpoll(){fetch('/api/model/status').then(function(r){return r.json()}).then(function(j){
 if(j.running){document.getElementById('msum').textContent='Считаю: '+j.progress+' · '+mmss(j.sec);setTimeout(mpoll,700);return}
 mbusy=false;drawMd();if(j.error){document.getElementById('mmsg').textContent=j.error;return}if(j.result)showRes(j.result)})}
function nlist(){var a=parseInt(document.getElementById('nfrom').value)||1,b=parseInt(document.getElementById('nto').value)||30;a=Math.max(1,Math.min(a,1000));b=Math.max(a,Math.min(b,1000));
 var X=[25,30,40,50,60,70,100,150,200,300,500,700,1000];var P=[];for(var i=a;i<=Math.min(b,20);i++)P.push(i);X.forEach(function(x){if(x>=a&&x<=b&&P.indexOf(x)<0)P.push(x)});if(P.indexOf(b)<0)P.push(b);return P}
function showRes(j){if(j.final){showFinal(j);return}if(j.series){showSeries(j);return}var box=document.getElementById('mres');box.innerHTML='';var t=el('table','mt');t.style.marginTop='16px';
 var ys=j.rows[0].nodes.filter(function(x){return x.role=='Y'});
 var h=el('tr');['Протокол','Всего, мДж','к парному','Длительность, мс','Z: '+j.rows[0].nodes[0].name+', мДж'].concat(ys.map(function(x){return 'Y ×'+x.count+': '+x.name+', мДж на узел'})).forEach(function(s){h.appendChild(el('th',null,s))});
 var th=el('thead');th.appendChild(h);t.appendChild(th);var tb=el('tbody');var base=j.rows[0].total;
 j.rows.forEach(function(r){var tr=el('tr');tr.style.cursor='default';tr.appendChild(el('td',null,r.kind+(r.extra?' *':'')));tr.appendChild(el('td','r',fmt(r.total/1000,1)));tr.appendChild(el('td','r',fmt(r.total/base,2)));
  tr.appendChild(el('td','r',fmt(r.t,1)));r.nodes.forEach(function(nd){tr.appendChild(el('td','r',fmt(nd.e/1000,2)))});tb.appendChild(tr)});
 t.appendChild(tb);box.appendChild(t);box.appendChild(el('div','hint','Энергия одного выполнения протокола: всего — вступающий узел и все узлы группы; n = '+j.n+'. Расчёт — модель (13) с радиомодулем по калибровкам телефонов.'+(j.rows.some(function(r){return r.extra})?' Групповой при n > 60: операции и сообщения — по формулам точно, время выполнения и бодрствование — кубическая экстраполяция по расчётам n = 24–60 (отмечено *).':'')))}
var SER=null,sper=false;
var COL={'парный':'#2a5db0','парный с обращением':'#7aa6e8','групповой':'#b3362e','DH (Curve25519)':'#2f7a3c','DH (P-256)':'#c78a10'};
function sval(r,n){return sper?r.total/(n+1):r.total}
function showSeries(j){SER=j;var box=document.getElementById('mres');box.innerHTML='';
 var bar=el('div','bar');var b1=el('button',null,sper?'Показать: всего по сети':'Показать: на один телефон');b1.onclick=function(){sper=!sper;showSeries(SER)};bar.appendChild(b1);
 var b2=el('button',null,'Скачать таблицу (CSV)');b2.onclick=csv;bar.appendChild(b2);box.appendChild(bar);
 var W=1100,H=380,L=96,R=180,T=16,B=44,ns=j.series.map(function(s){return s.n});var vals=[];j.series.forEach(function(s){s.rows.forEach(function(r){vals.push(sval(r,s.n))})});
 var x0=Math.log10(ns[0]),x1=Math.log10(Math.max(ns[ns.length-1],ns[0]+1)),y0=Math.floor(Math.log10(Math.min.apply(null,vals)/1000)),y1=Math.ceil(Math.log10(Math.max.apply(null,vals)/1000));if(y1==y0)y1++;
 function X(n){return L+(Math.log10(n)-x0)/(x1-x0||1)*(W-L-R)}function Y(v){return H-B-(Math.log10(v/1000)-y0)/(y1-y0)*(H-T-B)}
 var sv='<svg xmlns="http://www.w3.org/2000/svg" width="100%" viewBox="0 0 '+W+' '+H+'" style="background:#fff;border:1px solid var(--line);border-radius:10px;margin-top:12px">';
 for(var e=y0;e<=y1;e++){var yy=Y(Math.pow(10,e)*1000);sv+='<line x1="'+L+'" x2="'+(W-R)+'" y1="'+yy+'" y2="'+yy+'" stroke="#eee"/><text x="'+(L-8)+'" y="'+(yy+4)+'" text-anchor="end" font-size="12" fill="#9a998f">'+fmtE(Math.pow(10,e))+'</text>'}
 ns.forEach(function(n){var xx=X(n);sv+='<line x1="'+xx+'" x2="'+xx+'" y1="'+T+'" y2="'+(H-B)+'" stroke="#f3f3f0"/><text x="'+xx+'" y="'+(H-B+18)+'" text-anchor="middle" font-size="12" fill="#9a998f">'+n+'</text>'});
 sv+='<text x="'+((L+W-R)/2)+'" y="'+(H-6)+'" text-anchor="middle" font-size="12" fill="#6b6a64">n — телефонов в группе</text><text x="16" y="'+(H/2)+'" font-size="12" fill="#6b6a64" transform="rotate(-90 16 '+(H/2)+')" text-anchor="middle">'+(sper?'мДж на телефон':'мДж, вся сеть')+' (выполнение)</text>';
 var kinds=j.series[0].rows.map(function(r){return r.kind});
 kinds.forEach(function(k,ki){var c=COL[k]||'#555',pts=j.series.map(function(s){var r=s.rows.filter(function(q){return q.kind==k})[0];return [X(s.n),Y(sval(r,s.n)),r.extra]});
  sv+='<polyline fill="none" stroke="'+c+'" stroke-width="2" points="'+pts.map(function(p){return p[0]+','+p[1]}).join(' ')+'"/>';
  pts.forEach(function(p){sv+='<circle cx="'+p[0]+'" cy="'+p[1]+'" r="3.5" fill="'+(p[2]?'#fff':c)+'" stroke="'+c+'" stroke-width="1.5"/>'});
  sv+='<line x1="'+(W-R+16)+'" x2="'+(W-R+40)+'" y1="'+(T+12+ki*22)+'" y2="'+(T+12+ki*22)+'" stroke="'+c+'" stroke-width="2"/><text x="'+(W-R+46)+'" y="'+(T+16+ki*22)+'" font-size="12" fill="#3a3a36">'+k+'</text>'});
 sv+='</svg>';var d=document.createElement('div');d.innerHTML=sv;box.appendChild(d);
 var t=el('table','mt');t.style.marginTop='12px';var h=el('tr');h.appendChild(el('th',null,'n'));kinds.forEach(function(k){h.appendChild(el('th',null,k+(sper?', мДж/тел.':', мДж')))});var th=el('thead');th.appendChild(h);t.appendChild(th);var tb=el('tbody');
 j.series.forEach(function(s){var tr=el('tr');tr.style.cursor='default';tr.appendChild(el('td',null,s.n));s.rows.forEach(function(r){tr.appendChild(el('td','r',fmtE(sval(r,s.n)/1000)+(r.extra?' *':'')))});tb.appendChild(tr)});
 t.appendChild(tb);box.appendChild(t);box.appendChild(el('div','hint','Энергия одного выполнения протокола'+(sper?' на один телефон (вся сеть / (n + 1))':' всей сетью')+'. Пустые кружки и * — групповой при n > 60: время выполнения по кривой через расчёты n = 24–60. Состав группы при каждом n — в тех же долях, что задан.'))}

var FM=null,fc=1.16,fdi=0,fview='net',fonly=false,FY=null;
function fnodes(ni,ki){var D=FM.dl.length,i=Math.max(0,Math.min(Math.floor(fdi),D-2)),t=D>1?Math.min(1,Math.max(0,fdi-i)):0;var A=FM.pts[ni][i][ki],B=D>1?FM.pts[ni][i+1][ki]:A;
 return A.map(function(a,j){var b=B[j];return {role:a[0],name:a[1],count:a[2],comp:a[3]+(b[3]-a[3])*t,wait:a[4]+(b[4]-a[4])*t,radio:a[5]+(b[5]-a[5])*t}})}
function fE(nd){return nd.comp+(fonly?0:nd.wait+fc*nd.radio)}
function fval(ni,ki,view){var ns=fnodes(ni,ki);if(view=='Z')return fE(ns[0]);if(view=='Y'){var y=ns.filter(function(r){return r.role=='Y'})[0];return y?fE(y):NaN}var s=0;ns.forEach(function(nd){s+=nd.count*fE(nd)});return s}
function fms(){var D=FM.dl,i=Math.max(0,Math.min(Math.floor(fdi),D.length-2)),t=D.length>1?fdi-i:0;return D.length>1?Math.exp(Math.log(D[i])+(Math.log(D[i+1])-Math.log(D[i]))*t):D[0]}
function fyr(){var lo=1e9,hi=-1e9,c0=fc,d0=fdi,o0=fonly;[0,0.5,1,1.5,2,3,5].forEach(function(c){fc=c;[false,true].forEach(function(o){fonly=o;for(var d=0;d<FM.dl.length;d++){fdi=d;
 for(var ni=0;ni<FM.ns.length;ni++){var p=fval(ni,0,fview);for(var ki=1;ki<FM.kinds.length;ki++){var r=fval(ni,ki,fview)/p;if(r>0&&isFinite(r)){lo=Math.min(lo,r);hi=Math.max(hi,r)}}}}})});fc=c0;fdi=d0;fonly=o0;
 FY=[Math.floor(Math.log10(Math.min(lo,1))*2)/2,Math.ceil(Math.log10(Math.max(hi,1))*2)/2]}
function mclear(){FM=null;document.getElementById('mres').innerHTML='';document.getElementById('mmsg').textContent=''}
function fdef(){var D=FM.dl,d0=Math.min(D[D.length-1],Math.max(D[0],FM.dz||12)),x=0;for(var i=0;i<D.length-1;i++)if(D[i]<=d0&&D[i+1]>=d0)x=i+(Math.log(d0)-Math.log(D[i]))/(Math.log(D[i+1])-Math.log(D[i]));return x}
function freset(){fc=1.16;fdi=fdef();fonly=false;fview='net';var e=document.getElementById('fc');if(e)e.value=fc;e=document.getElementById('fd');if(e)e.value=fdi;e=document.getElementById('fo');if(e)e.checked=false;
 e=document.getElementById('fv');if(e)e.value='net';if(FM.mode=='ser')fyr();frender()}
function showFinal(j){FM=j;var D=j.dl;fdi=fdef();
 var box=document.getElementById('mres');box.innerHTML='';var ctl=el('div','params');ctl.style.marginTop='14px';
 ctl.style.alignItems='center';var NW=' style="white-space:nowrap"';
 ctl.innerHTML='<label'+NW+'>множитель связи γ<sub>с</sub> <input type="range" id="fc" min="0" max="5" step="0.01" style="width:240px;vertical-align:middle"> <b id="fcv" style="display:inline-block;width:3em"></b></label>'+
  '<label'+NW+'>доставка <input type="range" id="fd" min="0" max="'+(D.length-1)+'" step="0.01" style="width:180px;vertical-align:middle"> <b id="fdv" style="display:inline-block;width:4.5em"></b></label>'+
  '<label'+NW+'><input type="checkbox" id="fo"> только вычисления</label>'+(j.mode=='ser'?'<label'+NW+'>вид <select id="fv"><option value="net">вся сеть</option><option value="Z">ведущий (Z)</option><option value="Y">узел группы (Y)</option></select></label>':'')+
  '<button id="frs">Исходные значения</button>';
 box.appendChild(ctl);var out=el('div');out.id='fout';box.appendChild(out);
 document.getElementById('fc').value=fc;document.getElementById('fd').value=fdi;document.getElementById('fo').checked=fonly;
 document.getElementById('fc').oninput=function(){fc=parseFloat(this.value);frender()};document.getElementById('fd').oninput=function(){fdi=parseFloat(this.value);frender()};
 document.getElementById('fo').onchange=function(){fonly=this.checked;frender()};document.getElementById('frs').onclick=freset;
 if(j.mode=='ser'){var fv=document.getElementById('fv');fv.value=fview;fv.onchange=function(){fview=fv.value;fyr();frender()};fyr()}
 frender()}
function frender(){try{frender0()}catch(e){document.getElementById('mmsg').textContent='Ошибка графика: '+e}}
function frender0(){if(!FM||!document.getElementById('fout'))return;document.getElementById('fcv').textContent=fmt(fc,2);document.getElementById('fdv').textContent=fmt(fms(),fms()<10?1:0)+' мс';var out=document.getElementById('fout');if(FM.mode=='cfg'){out.innerHTML='';out.appendChild(ftable());return}out.innerHTML=fchart()}
function ftable(){var t=el('table','mt');t.style.marginTop='12px';var nd0=fnodes(0,0);var ys=nd0.filter(function(x){return x.role=='Y'});
 var hs=['Протокол','Вся сеть, мДж','к парному','Z: '+nd0[0].name+', мДж','к парному'];ys.forEach(function(x){hs.push('Y ×'+x.count+': '+x.name+', мДж на узел');hs.push('к парному')});
 var h=el('tr');hs.forEach(function(s){h.appendChild(el('th',null,s))});var th=el('thead');th.appendChild(h);t.appendChild(th);var tb=el('tbody');var pn=fval(0,0,'net'),pz=fE(nd0[0]),py=ys.map(function(y){return fE(y)});
 FM.kinds.forEach(function(k,ki){var nds=fnodes(0,ki),yy=nds.filter(function(x){return x.role=='Y'});var tr=el('tr');tr.style.cursor='default';var v=fval(0,ki,'net');
  tr.appendChild(el('td',null,k));tr.appendChild(el('td','r',fmt(v/1000,2)));tr.appendChild(el('td','r',fmt(v/pn,2)));tr.appendChild(el('td','r',fmt(fE(nds[0])/1000,2)));tr.appendChild(el('td','r',fmt(fE(nds[0])/pz,2)));
  yy.forEach(function(y,i){tr.appendChild(el('td','r',fmt(fE(y)/1000,2)));tr.appendChild(el('td','r',fmt(fE(y)/py[i],2)))});tb.appendChild(tr)});
 t.appendChild(tb);var d=el('div');d.appendChild(t);return d}
function fchart(){var W=1100,H=420,L=96,R=200,T=24,B=44,ns=FM.ns,x0=Math.log10(ns[0]),x1=Math.log10(Math.max(ns[ns.length-1],ns[0]+1)),y0=FY[0],y1=FY[1];
 function X(n){return L+(Math.log10(n)-x0)/(x1-x0||1)*(W-L-R)}function Y(r){return H-B-(Math.log10(r)-y0)/(y1-y0)*(H-T-B)}
 var sv='<svg xmlns="http://www.w3.org/2000/svg" width="100%" viewBox="0 0 '+W+' '+H+'" style="background:#fff;border:1px solid var(--line);border-radius:10px;margin-top:12px">';
 var ys=(y1-y0)>3?1:0.5;for(var e=Math.ceil(y0/ys)*ys;e<=y1+1e-9;e+=ys){var yy=Y(Math.pow(10,e));var lab=Math.pow(10,e);sv+='<line x1="'+L+'" x2="'+(W-R)+'" y1="'+yy+'" y2="'+yy+'" stroke="#eee"/><text x="'+(L-8)+'" y="'+(yy+4)+'" text-anchor="end" font-size="12" fill="#9a998f">'+(lab>=10?fmt(lab,0):fmt(lab,lab>=1?1:2))+'</text>'}
 [1,2,3,5,7,10,15,20,30,50,100,200,500,1000].filter(function(n){return n>=ns[0]&&n<=ns[ns.length-1]}).forEach(function(n){var xx=X(n);sv+='<line x1="'+xx+'" x2="'+xx+'" y1="'+T+'" y2="'+(H-B)+'" stroke="#f3f3f0"/><text x="'+xx+'" y="'+(H-B+18)+'" text-anchor="middle" font-size="12" fill="#9a998f">'+n+'</text>'});
 sv+='<text x="'+((L+W-R)/2)+'" y="'+(H-6)+'" text-anchor="middle" font-size="12" fill="#6b6a64">n — узлов в группе</text><text x="16" y="'+(H/2)+'" font-size="12" fill="#6b6a64" transform="rotate(-90 16 '+(H/2)+')" text-anchor="middle">отношение к парному протоколу ('+({net:'вся сеть',Z:'ведущий',Y:'узел группы'})[fview]+')</text>';
 var pr=ns.map(function(_,ni){return fval(ni,0,fview)});var leg=0;
 FM.kinds.forEach(function(k,ki){var c=COL[k]||'#555';var pts=ns.map(function(n,ni){var r=ki==0?1:fval(ni,ki,fview)/pr[ni];return [X(n),Y(r)]});
  var gx=FM.gx||60,ex=k=='групповой';var p1=pts.filter(function(p,i){return !ex||ns[i]<=gx}),p2=ex?pts.filter(function(p,i){return ns[i]>=gx||(i+1<ns.length&&ns[i+1]>gx)}):[];
  function pl(a,dash){return a.length>1?'<polyline fill="none" stroke="'+c+'" stroke-width="'+(ki==0?1.5:2.2)+'"'+(dash?' stroke-dasharray="'+dash+'"':'')+' points="'+a.map(function(p){return p[0].toFixed(1)+','+p[1].toFixed(1)}).join(' ')+'"/>':''}
  sv+=pl(p1,ki==0?'5 4':null)+pl(p2,'2 4');
  sv+='<line x1="'+(W-R+16)+'" x2="'+(W-R+40)+'" y1="'+(T+12+leg*22)+'" y2="'+(T+12+leg*22)+'" stroke="'+c+'" stroke-width="2"/><text x="'+(W-R+46)+'" y="'+(T+16+leg*22)+'" font-size="12" fill="#3a3a36">'+k+'</text>';leg++});
 var gi=FM.kinds.indexOf('групповой');[3,4].forEach(function(di,m){var c=COL[FM.kinds[di]]||'#555',prev=null,res=null;
  for(var ni=0;ni<ns.length;ni++){var r=fval(ni,gi,fview)/fval(ni,di,fview);if(r>=1){res=prev?prev[0]+(1-prev[1])/(r-prev[1])*(ns[ni]-prev[0]):-ns[ni];break}prev=[ns[ni],r]}
  var txt='n пор. ('+FM.kinds[di]+'): '+(res==null?'> '+ns[ns.length-1]:res<0?'≤ '+(-res):Math.ceil(res));
  if(res!=null&&res>0){var xx=X(res);sv+='<line x1="'+xx+'" x2="'+xx+'" y1="'+T+'" y2="'+(H-B)+'" stroke="'+c+'" stroke-dasharray="3 3"/><text x="'+(xx+4)+'" y="'+(T+12+m*14)+'" font-size="11" fill="'+c+'">n пор. = '+Math.ceil(res)+'</text>'}
  sv+='<text x="'+(W-R+16)+'" y="'+(T+150+m*20)+'" font-size="12" fill="'+c+'">'+txt+'</text>'});
 sv+='<text x="'+(W-R+16)+'" y="'+(T+196)+'" font-size="11" fill="#9a998f">n пор.: порог по энергии сети</text>'+(ns[ns.length-1]>(FM.gx||60)?'<text x="'+(W-R+16)+'" y="'+(T+214)+'" font-size="11" fill="#9a998f">пунктир (n > '+(FM.gx||60)+') —</text><text x="'+(W-R+16)+'" y="'+(T+228)+'" font-size="11" fill="#9a998f">экстраполяция</text>':'')+'</svg>';return sv}
function fmtE(v){return v>=100?fmt(v,0):v>=1?fmt(v,2):fmt(v,3)}
function csv(){var L=['n;протокол;всего, мкДж;на телефон, мкДж;Z, мкДж;длительность, мс;экстраполяция'];SER.series.forEach(function(s){s.rows.forEach(function(r){L.push([s.n,r.kind,r.total.toFixed(1),(r.total/(s.n+1)).toFixed(1),r.nodes[0].e.toFixed(1),r.t.toFixed(1),r.extra?'да':'нет'].join(';').replace(/\./g,','))})});
 var b=new Blob(['\ufeff'+L.join('\r\n')],{type:'text/csv'});var a=document.createElement('a');a.href=URL.createObjectURL(b);a.download='fanet-model.csv';document.body.appendChild(a);a.click();a.remove()}
poll();setInterval(poll,1000);
</script></body></html>"""
}

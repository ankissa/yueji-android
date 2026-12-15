'use strict';
const $=id=>document.getElementById(id);
const icons={
  mail:'M3 5h18v14H3z M3 6l9 7 9-7',
  settings:'M3 6h4m4 0h10M3 12h11m4 0h3M3 18h4m4 0h10M11 6a2 2 0 1 1-4 0 2 2 0 1 1 4 0M18 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0M11 18a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
  system:'M12 3a9 9 0 1 1 0 18 9 9 0 1 1 0-18zM12 3v18M15 7v10M18 10v4',
  light:'M12 7a5 5 0 1 1 0 10 5 5 0 1 1 0-10zM12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5',
  dark:'M21 14A9 9 0 0 1 10 3a9 9 0 1 0 11 11Z',
  backspace:'M3 12l6-8h12v16H9z M12 9l6 6m0-6-6 6',
  work:'M3 7h18v13H3zM8 7V4h8v3M3 12q9 4 18 0M12 13v3',
  gift:'M3 8h18v4H3zM5 12v9h14v-9M12 8v13M12 8C1 9 6-3 12 8c11 1 6-11 0 0',
  refund:'M9 4L4 9l5 5M4 9h11a5 5 0 0 1 0 10h-4',
  list:'M5 3h14v18l-3-2-4 2-4-2-3 2z M9 8h6m-6 5h4',
  chart:'M3 20V11h4v9z M10 20V4h4v16z M17 20V8h4v12z',
  wallet:'M20 8H5a2 2 0 0 1 0-4h13v4 M3 6v12q0 2 2 2h15V8m0 4h-5v4h5',
  me:'M4 21a8 7 0 0 1 16 0 M12 3a4 4 0 1 0 0 8a4 4 0 1 0 0-8',
  plus:'M12 5v14M5 12h14',next:'M9 6l6 6-6 6',prev:'M15 6l-6 6 6 6',
  close:'M6 6l12 12M6 18L18 6',search:'M18 11a7 7 0 1 1-14 0a7 7 0 1 1 14 0m-2 5 5 5',
  cal:'M4 6h16v15H4zM4 10h16M8 3v5m8-5v5',down:'M6 9l6 6 6-6',
  logo:'M3 11q4 0 9 3q5-3 9-3v8q-4 0-9 3q-5-3-9-3z M6 8a6 6 0 0 1 12 0M12 14v7',
  send:'M4 15v5h16v-5M12 16V3m-5 5 5-5 5 5',get:'M4 15v5h16v-5M12 3v13m-5-5 5 5 5-5',
  edit:'M4 16l12-12 4 4L8 20H4z M13 7l4 4',cup:'M4 6h13v8q0 5-5 5H9q-5 0-5-5z M17 8h2a3 3 0 0 1 0 6h-2M3 22h16',
  bag:'M5 8h14l2 13H3zM9 10V6a3 3 0 0 1 6 0v4',
  car:'M4 18v2m16-2v2M3 11h18v6H3zM4 11l3-6h10l3 6M6 14h2m8 0h2',
  home:'M3 11l9-8 9 8m-16-2v12h14V9m-9 12v-7h4v7',
  tag:'M3 3h9l10 10-9 9L3 12z M8 8h.1',heart:'M12 21L4 13C-3 4 8 1 12 7C16 1 27 4 20 13Z',
  play:'M21 12a9 9 0 1 1-18 0a9 9 0 1 1 18 0M10 8l6 4-6 4z'
};
const icon=k=>`<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${icons[k]||icons.tag}"/></svg>`;
const cats={out:['餐饮','交通','购物','住房','学习','娱乐','医疗','其他'],in:['生活费','工资','兼职','奖金','退款','其他']};
const catIcons={out:['cup','car','bag','home','logo','play','heart','tag'],in:['wallet','work','edit','gift','refund','tag']};
const tones=['var(--tone)','#E8A354','#6C86B7','#D47866','#89A35B','#A382B4','#4896A9','#AD9263'];
const esc=s=>String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');
const money=c=>(c/100).toLocaleString('en-US',{minimumFractionDigits:2,maximumFractionDigits:2});
const monthName=m=>`${m.slice(0,4)} 年 ${Number(m.slice(5))} 月`;
const btn=(act,label,cls='',aria='')=>`<button type="button" data-act="${act}" class="${cls}" ${aria?'aria-label="'+aria+'"':''}>${label}</button>`;
const pair=(k,v)=>`<div class="pair"><span>${k}</span><b>${v}</b></div>`;
const field=(id,label,value,attrs='')=>`<label>${label}<input id="${id}" value="${esc(value)}" ${attrs}></label>`;
let day=Book.today(), month=day.slice(0,7), page=0, data, st, query='', searching=false, price=0;
let editing=-1,kind='out',timer,restoreData=null, shown=80,calculator;
const native=window.Ledger;
const automation=native && native.change && window.Automation;
const bills=automation && native.bills && window.Bills;
const themes={system:'跟随系统',light:'浅色',dark:'深色'};
const darkMedia=matchMedia('(prefers-color-scheme: dark)');
let theme='system';
try {
  const saved=native.theme();
  if(Object.keys(themes).includes(saved)) theme=saved;
} catch(e) { /* Use the system default if preferences are unavailable. */ }
function applyTheme(){
  // Android WebView's media query can reflect the Activity theme instead of the device.
  const dark=theme==='system' ? (native && native.isSystemDark ? native.isSystemDark() : darkMedia.matches) : theme==='dark';
  document.documentElement.dataset.theme=dark?'dark':'light';
  const meta=document.querySelector('meta[name="theme-color"]');
  if(meta) meta.content=dark?'#101917':'#f5f6f2';
}
applyTheme();
if(!native || !native.isSystemDark) darkMedia.addListener(applyTheme);
let hapticsEnabled=false;
const hasHaptics=native && typeof native.haptic==='function';
if(hasHaptics){
  try { hapticsEnabled=native.hapticsEnabled(); } catch(e) { /* Keep the ledger usable. */ }
}
function haptic(type){
  if(!hapticsEnabled) return;
  try { native.haptic(type); } catch(e) { /* Feedback is optional. */ }
}
const currentVersion=native && native.version ? native.version() : '';
let checking=false,latest='',dismissed=false,releaseNotes='',apkSize=0;
let updateSource='',checkFailed=false;
function releaseLinks(cls){
  return (native.openGitee?btn('gitee','Gitee 发布页',cls):'')+btn('releases','GitHub 发布页',cls);
}
function isNewer(version,current){
  const valid=/^\d{1,6}\.\d{1,6}\.\d{1,6}$/;
  if(!valid.test(version)||!valid.test(current))return false;
  const next=version.split('.').map(Number),now=current.split('.').map(Number);
  for(let i=0;i<3;i++) if(next[i]!==now[i]) return next[i]>now[i];
  return false;
}
function updateControls(){
  const newer=isNewer(latest,currentVersion);
  const notice=$('updateNotice');
  if(notice){
    notice.hidden=!newer||dismissed||checking;
    notice.innerHTML=notice.hidden?'':`<b>发现月记 v${latest}</b>${btn('viewUpdate','查看更新','pill')}${btn('later',icon('close'),'square','稍后再说')}`;
  }
  if(!$('updates'))return;
  const status=checking?'正在检查更新…':checkFailed&&newer?'上次发现 v'+latest:checkFailed||!latest||!currentVersion?'暂时无法检查更新':
    newer?'发现新版本 v'+latest:'已是最新版本';
  const extra=newer?btn('viewUpdate','查看更新','pill'):!latest||checkFailed?releaseLinks('pill'):'';
  const hint=checkFailed?'本次检查失败，可稍后重试或打开发布页。':
    (updateSource?'版本来源 · '+updateSource+'。':'')+'每天首次启动检查，优先 Gitee，失败时切换线路。';
  $('updates').innerHTML=`<div class="row"><span>${status}</span>${checking?'':btn('checkUpdate','检查更新','link')}</div>
    ${checking?'':extra}<small>${esc(hint)}</small>`;
}
function checkUpdate(manual){
  if(checking||!native.checkUpdate)return;
  checking=true;
  updateControls();
  try { native.checkUpdate(manual); } catch(e) { updateChecked(''); }
}
function updateChecked(version,notes='',size=0,announce=false,source='',failed=false){
  checking=false;
  updateSource=source;checkFailed=failed||!version;
  if(version!==latest) dismissed=false;
  latest=version;
  releaseNotes=notes;
  apkSize=size;
  updateControls();
  if(announce && !document.hidden && (page===3 || (page===0 && !searching))) viewUpdate();
}
function viewUpdate(){
  if(checking || !isNewer(latest,currentVersion) || !$('overlay').hidden) return;
  const size=apkSize<1048576?Math.ceil(apkSize/1024)+' KB':(apkSize/1048576).toFixed(1)+' MB';
  openSheet('发现新版本',`<div class="row releaseVersion"><b>月记 v${latest}</b><small>${size}</small></div>
    <p class="releaseNotes">${esc(releaseNotes.trim() || '本次更新暂无说明。')}</p>
    <div id="updateAction" aria-live="polite"></div>`);
  updateStatus('new');
}
function startDownload(){
  if(!$('updateAction') || $('downloadBar')) return;
  $('updateAction').innerHTML=`<div class="row">正在下载<span id="downloadPercent">0%</span></div>
    <progress id="downloadBar" max="100" value="0" aria-label="下载进度"></progress>${btn('close','取消下载','link')}`;
  try { native.downloadUpdate(latest); } catch(e) { updateStatus('failed'); }
}
function updateProgress(percent){
  if(!$('downloadBar')) return;
  $('downloadBar').value=percent;
  $('downloadPercent').textContent=percent+'%';
}
function updateStatus(state){
  const box=$('updateAction');
  if(!box) return;
  if(state==='authorized') return startDownload();
  const states={
    new:['下载失败时自动换线。校验安装包后，由你确认安装。','立即更新'],
    verifying:['正在校验安装包…'],
    permission:['请在系统设置中允许月记安装应用。授权后返回月记，继续安装。','去授权','authorize'],
    ready:['安装包已校验。请在系统安装窗口确认，取消后可再次安装。','继续安装'],
    blocked:['无法打开安装窗口，请检查系统安装权限，或从发布页下载安装。','重试'],
    failed:['下载未完成，请检查网络和剩余空间后重试。','重新下载'],
    invalid:['安装包校验失败，已停止安装。请重新检查更新。','重新检查','recheck']
  };
  const [message,label,action='download']=states[state];
  const fallback=['failed','invalid','blocked'].includes(state);
  box.innerHTML=`<div class="hint ${fallback?'red':''}">${message}</div>`+
    (label?btn(action,label,'primary'):'')+(fallback?releaseLinks('link'):btn('close','稍后再说','link'));
}
function notify(text) {
  $('toast').textContent=text;
  $('toast').hidden=false;
  clearTimeout(timer);
  timer=setTimeout(()=>$('toast').hidden=true,2300);
}
function openSheet(title,html) {
  $('sheet').innerHTML=`<div class="row"><h2>${title}</h2>${btn('close',icon('close'),'square','关闭')}</div>`+html;
  $('overlay').hidden=false;
  document.body.classList.add('lock');
  $('sheet').scrollTop=0;
}
function closeSheet(){
  if(bills&&!bills.close())return;
  if($('updateAction')) native.cancelUpdate();
  $('overlay').hidden=true;
  $('sheet').innerHTML='';
  document.body.classList.remove('lock');
  restoreData=null;
  if(automation) automation.afterClose();
}
function save(next,msg,target=month,cmd=null) {
  try {
    const raw=JSON.stringify(next);
    Book.parse(raw);
    if(automation){
      if(!automation.commit(cmd)) return false;
      next=data;
    } else if (!native.write(raw)) throw Error();
  } catch(e) {notify('未保存，请检查剩余空间和账本大小');return false;}
  data=next;
  if(month!==target) price=0;
  month=target;
  closeSheet();
  query=''; searching=false;
  render();
  notify(msg);
  return true;
}
function changeMonth(m) {
  if(!Book.monthOK(m)) return notify('请选择 1900 至 2199 年的月份');
  month=m; query=''; searching=false; price=0; shown=80;
  closeSheet(); render(); window.scrollTo(0,0);
}
function refreshDay(){
  const now=Book.today();
  if (now===day || !$('overlay').hidden || !data) return;
  const follow=month===day.slice(0,7);
  day=now;
  if(follow) changeMonth(day.slice(0,7)); else render();
}
function header() {
  return `<header class="row"><strong>${icon('logo')} 月记</strong>
  ${page===3?'<small>本地账本</small>':`<div class="switch">${btn('prev',icon('prev'),'square','上个月')}${btn('month',monthName(month)+icon('down'))}${btn('next',icon('next'),'square','下个月')}</div>`}
  ${page===3?'':btn('today','本月','pill')}</header>`;
}
const art=`<svg class="art" viewBox="0 0 200 112" fill="none">
<circle cx="146" cy="42" r="23" fill="#FFDA90"/>
<path fill="#33927E" d="M0 100Q55 97 94 63T200 42V112H0Z"/>
<path fill="#258570" d="M0 109Q54 61 111 78T200 56V112H0Z"/>
<path fill="#136C60" d="M0 112Q63 109 112 91T200 82V112Z"/>
<path d="M92 26l2 5 5 2-5 2-2 5-2-5-5-2 5-2zM182 17l1 3 3 1-3 1-1 3-1-3-3-1 3-1z" fill="#FFE7AE"/>
</svg>`;
function home() {
  const budget=data.budgets[month];
  const total=st.income-st.cost;
  return `<section class="hero">${art}<div class="front"><div class="fine">月支出 · 元</div><div class="big">${money(st.cost)}</div>
  <div class="numbers"><span>收入 <b>${money(st.income)}</b></span><span>结余 <b>${money(total)}</b></span></div>
  ${btn('limit',budget?`<span>预算${st.cost>budget?'超出':'剩余'} ¥${money(Math.abs(budget-st.cost))}</span><i><em style="width:${Math.min(100,100*st.cost/budget)}%"></em></i>${icon('next')}`:`<span>为这个月设置预算</span>${icon('next')}`,'budgetline')}</div></section>
  ${automation?automation.notice():''}
  <div class="row heading"><h2>收支明细 <small>${st.rows.length} 笔</small></h2><div class="row billActions">${bills?btn('bill:open','检测漏账','pill'):''}${btn('search',icon(searching?'close':'search'),'square',searching?'关闭搜索':'搜索')}</div></div>
  ${searching?`<input type="search" id="query" placeholder="搜索本月类别、备注或金额" value="${esc(query)}">`:''}
  <div id="rows">${transactions()}</div>`;
}
function transactions(){
  // Include the whole day, even when search or pagination hides some entries.
  const totals=new Map();
  for(const r of st.rows){
    if(!totals.has(r.date))totals.set(r.date,{in:0,out:0});
    totals.get(r.date)[r.kind]+=r.amount;
  }
  const rows=st.rows.filter(r=>[r.cat,r.note,(r.amount/100).toFixed(2)].some(x=>x.toLowerCase().includes(query.toLowerCase())));
  if(!rows.length) return query?'<div class="blank">没有符合条件的记录</div>':`<div class="blank"><div class="stamp">${icon('logo')}</div><h3>这个月还没有记录</h3><p>从一笔收入或支出开始</p>${btn('add','记一笔','primary compact')}</div>`;
  let html='',last='';
  rows.slice(0,shown).forEach(r=>{
    if(r.date!==last){
      if(last) html+='</section>';
      last=r.date;
      const sum=totals.get(last);
      html+=`<div class="day"><span>${r.date===day?'今天 · ':''}${+last.slice(5,7)}月${+last.slice(8)}日 星期${'日一二三四五六'[new Date(last+'T12:00:00').getDay()]}</span>
        <span class="daySum" aria-label="全天收支"><span class="green">收 ${money(sum.in)}</span><span>支 ${money(sum.out)}</span></span></div><section class="card group">`;
    }
    const income=r.kind==='in', idx=cats.out.indexOf(r.cat);
    const type=income?'wallet':(catIcons.out[idx]||'tag');
    html+=btn('edit'+r.id,`<i class="badge" style="color:${income?tones[0]:tones[idx]||tones[7]}">${icon(type)}</i>
    <span>${esc(r.cat)}${r.auto?'<small class="autoMark">自动</small>':''}${r.note?`<small>${esc(r.note)}</small>`:''}</span><b class="${income?'green':''}">${income?'+':'−'}${money(r.amount)}</b>`,'entry');
  });
  return html+'</section>'+(shown<rows.length?btn('more','加载更多','link'):'');
}
function stats(){
  const high=Math.max(1,...st.daily);
  let cumulative=0;
  const lines=st.groups.map(([name,v],i)=>{
    const percent=v/st.cost*100, color=tones[i%tones.length];
    const dash=`<circle cx="56" cy="56" r="46" stroke="${color}" stroke-width="12" fill="none" stroke-dasharray="${percent*2.890265} 290" stroke-dashoffset="${-cumulative*2.890265}"/>`;
    cumulative+=percent;
    return [dash,pair(`<i class="dot" style="background:${color}"></i>${esc(name)} <small>${percent.toFixed(1)}%</small>`,money(v))];
  });
  return `<section class="card"><h2>支出构成</h2>${lines.length?`<div class="ring"><svg viewBox="0 0 112 112">${lines.map(l=>l[0]).join('')}</svg><div><small>月支出</small><b>${money(st.cost)}</b></div></div>${lines.map(l=>l[1]).join('')}`:'<p>本月还没有支出</p>'}</section>
  <section class="card"><h2>每日支出</h2><div class="bars">${st.daily.map((v,i)=>btn('bar'+i,`<i style="height:${v?Math.max(3,v/high*100):1}%"></i>`,'bar',`${i+1} 日 ${money(v)} 元`)).join('')}</div>
  <div class="row"><small>1 日</small><small>点击查看金额</small><small>${st.daily.length} 日</small></div>
  ${pair('单日最高支出','¥'+money(Math.max(...st.daily)))}${pair('月结余','¥'+money(st.income-st.cost))}</section>
  <section class="card"><h2>近六个月支出</h2>${Array.from({length:6},(_,i)=>Book.shift(month,-i)).filter(Book.monthOK).map(m=>pair(monthName(m),money(Book.stats(data,m).cost))).join('')}</section>`;
}
function plan(){
  const budget=data.budgets[month]||0, current=day.slice(0,7);
  const t=month===current?Number(day.slice(8)):month<current?st.daily.length:0;
  const f=Book.forecast(st.daily,t,budget,price);
  return `<section class="card"><div class="row"><h2>月度预算</h2>${btn('limit',icon('edit')+(budget?'修改':'设置'),'pill')}</div>
  ${budget?`<div class="big green">${money(budget)}</div>`:'<p>设置本月可支配的消费额度，按月独立保存。</p>'+btn('limit','设置预算','primary')}
  ${pair('本月已记支出',money(st.cost))}${budget?pair('整月预算余额',money(budget-st.cost)):''}</section>
  ${t?`<section class="card"><h2>月底支出预测</h2>${price?'<div class="hint">含模拟购买 ¥'+money(price)+'，未写入账本</div>':' '}<p>截至 ${t} 日 · 剩余 ${st.daily.length-t} 天</p>
  ${pair('累计支出',money(f.spent))}${pair('日均法',money(f.avg))}${pair('线性拟合',money(f.fit))}
  ${budget?pair('剩余每天可用',money(f.per))+`<div class="hint ${f.avg>budget?'red':''}">${f.avg>budget?(f.remain<0?'预算已超出':'预计超出预算')+' ¥'+money(f.avg-budget):'按当前日均支出，预计在预算内'}</div>`:''}
  <p>预测只计入截止日及之前的支出。首日采用日均法，月末显示实际支出。${price?'结果包含下方试算。':''}</p></section>
  <section class="card"><h2>模拟购买</h2><p>临时试算一笔支出，不会写进账本。</p>
  ${field('price','商品价格（元）',price?(price/100).toFixed(2):'','inputmode="decimal" placeholder="0.00"')}
  ${price?pair('试算后预算余额',budget?money(f.remain):'未设预算')+btn('cancelPrice','清除试算','link'):''}
  ${btn('calc','试算并更新预测','primary')}</section>`:'<section class="card"><h2>月底支出预测</h2><p>进入这个月后就可以查看预测和模拟购买。</p></section>'}`;
}
const feedbackAddress='leaf5565854@gmail.com';
function profile(){
  return `<section class="card"><div class="stamp">${icon('logo')}</div><h2 class="center">月记${currentVersion?' · '+esc(currentVersion):''}</h2><p class="center">离线个人账本 · 共 ${data.rows.length} 笔</p>
  <div id="updates" aria-live="polite"></div></section>
  <section class="card preferences">${btn('settings',icon('settings')+'<span>设置</span><small>'+themes[theme]+'</small>'+icon('next'),'entry')}
    ${btn('feedback',icon('mail')+'<span>意见反馈</span>'+icon('next'),'entry')}</section>
  <section class="card"><h2>数据管理</h2>${[['backup','send','备份全部账目和预算 · JSON'],['restore','get','从 JSON 备份恢复'],['csv','list','导出全部明细 · CSV']].map(([a,i,l])=>btn(a,icon(i)+`<span>${l}</span>`+icon('next'),'entry')).join('')}
  <p>数据仅保存在本机。卸载或清除应用数据前，请备份到应用外。导出的文件为明文，请妥善保管。</p></section>
  <section class="card"><h2>记账小提示</h2><p>点顶部月份选年月，左右箭头逐月切换。每个月的预算单独设置，结余不自动结转。点一笔明细就能编辑或删除。</p></section>`;
}
function settings(){
  return `<header class="row settingsTitle">${btn('back',icon('prev'),'square','返回我的')}<h2>设置</h2></header>
  ${automation?automation.entry():''}
  <section class="card" role="radiogroup" aria-labelledby="appearance"><h2 id="appearance">外观</h2>
    ${Object.entries(themes).map(([mode,label])=>`<label class="entry themeOption">
      ${icon(mode)}<span>${label}</span><input type="radio" name="theme" value="${mode}" ${mode===theme?'checked':''}>
    </label>`).join('')}
  </section>
  ${hasHaptics?`<section class="card"><h2>使用偏好</h2>
    <button type="button" class="entry" data-act="haptics" role="switch" aria-label="按键震动" aria-checked="${hapticsEnabled}">
      <span>按键震动<small>切换栏目和记账时轻微震动</small></span>
    </button></section>`:''}`;
}
function render(){
  $('nav').hidden=page>=4;
  if(page===5 && automation){ $('app').innerHTML=automation.settings(); return; }
  if(page===4){
    $('app').innerHTML=settings();
    return;
  }
  st=Book.stats(data,month);
  $('app').innerHTML=header()+(page===0?'<div id="updateNotice" role="status" hidden></div>':'')+[home,stats,plan,profile][page]();
  updateControls();
  $('nav').innerHTML=[['list','明细'],['chart','统计'],['plus','记一笔'],['wallet','预算'],['me','我的']].map(([i,l],j)=>{
    const n=j>2?j-1:j;
    return j===2?btn('add',icon('plus'),'fab',l):btn('nav'+n,icon(i)+l,page===n?'active':'');
  }).join('');
}
function categoryButtons(){
  $('categories').innerHTML=cats[kind].map((s,i)=>btn('cat'+i,icon(catIcons[kind][i])+s,$('cat').value===s?'active':'')).join('');
  $('kinds').innerHTML=btn('out','支出',kind==='out'?'active':'')+btn('in','收入',kind==='in'?'active':'');
}
function showAmount(){
  const {text,total}=calculator.read();
  const formula=$('formula');
  const sum=/[+-]/.test(text);
  formula.textContent=sum ? text.replace(/\+/g,' + ').replace(/-/g,' − ') : '';
  formula.scrollLeft=formula.scrollWidth;
  $('amount').textContent=sum ? money(total) : text||'0.00';
  $('amount').classList.toggle('empty',!text);
  return text;
}
function showDate(){
  const date=$('date').value;
  $('dateText').textContent=!date?'日期':date===day?'今天':date.slice(0,4)===day.slice(0,4)?date.slice(5).replace('-','/'):date.replace(/-/g,'/');
}
function keypad(date){
  const digit=k=>btn('key'+k,k);
  return `<div class="keypad" role="group" aria-label="金额键盘">
    ${[7,8,9].map(digit).join('')}
    <label class="dateKey">${icon('cal')}<span id="dateText"></span>
      <input id="date" aria-label="记账日期" type="date" value="${date}" min="1900-01-01" max="2199-12-31">
    </label>
    ${[4,5,6].map(digit).join('')}${btn('key+','+','operator','加')}
    ${[1,2,3].map(digit).join('')}${btn('key-','−','operator','减')}
    ${digit('.')}${digit(0)}${btn('keyback',icon('backspace'),'','退格')}${btn('save','完成','done')}
  </div>`;
}
let reviewing=null;
function editor(id,draft=null){
  reviewing=draft;
  editing=id;
  const r=draft||data.rows[id]||{date:day.startsWith(month)?day:month+'-01',cat:'餐饮',note:'',kind:'out',amount:0};
  kind=r.kind;
  calculator=Book.calculator(r.amount);
  openSheet(draft?'确认记账':id<0?'记一笔':'编辑记录',`${automation && (r.auto||draft)?automation.info(r.auto||draft):''}<div id="kinds"></div>
  <div id="categories"></div>
  <div class="details">
    <label>${icon('edit')}<input id="cat" aria-label="自定义类别" maxlength="12" placeholder="类别" value="${esc(r.cat)}"></label>
    <label>备注<input id="note" aria-label="备注" maxlength="100" placeholder="选填" value="${esc(r.note)}"></label>
  </div>
  <div class="display">
    ${btn('keyclear','清空','resetKey','清空金额')}
    <div><div id="formula"></div><span class="currency">¥</span><output id="amount" aria-label="金额（元）"></output></div>
  </div>
  ${keypad(r.date)}`);
  if(id>=0) $('sheet').querySelector('h2').insertAdjacentHTML('afterend',btn('delete','删除','red'));
  categoryButtons();
  showDate();
  showAmount();
}
function restoreBook(raw){
  try {
    restoreData=Book.parse(raw);
    openSheet('恢复账本',`<p>用备份中的 ${restoreData.rows.length} 笔记录、${Object.keys(restoreData.budgets).length} 个月预算替换本机全部 ${data.rows.length} 笔记录和预算。建议先备份现有账本。</p>${btn('confirmRestore','确认替换全部数据','primary danger')}${btn('close','取消','link')}`);
    if(automation) $('sheet').querySelector('p').append(' 本机待确认提醒将清空，商户分类记忆保留。');
  } catch(e) { notify('无法识别备份，原账本未改动'); }
}
function back(){
  if(!$('overlay').hidden) closeSheet();
  else if(searching){query='';searching=false;render();}
  else if(page){page=page>=4?page-1:0;render();window.scrollTo(0,0);}
  else native.closeApp();
}
function action(a,b){
  if(bills&&a.startsWith('bill:'))return bills.action(a.slice(5));
  if(automation && a.startsWith('auto:')) return automation.action(a.slice(5));
  if(a==='settings'){page=4;render();window.scrollTo(0,0);return;}
  if(a==='back') return back();
  if(a==='haptics'){
    try {
      native.setHapticsEnabled(!hapticsEnabled);
      hapticsEnabled=!hapticsEnabled;
      b.setAttribute('aria-checked',String(hapticsEnabled));
    } catch(e) { notify('未能保存按键震动设置'); }
    return;
  }
  if(a==='feedback')return openSheet('意见反馈',`<label>反馈内容<textarea id="feedbackText" maxlength="1000" rows="5" placeholder="遇到了什么问题？也欢迎写下你的建议。"></textarea></label>
    <p>将在邮箱中打开草稿，由你确认发送。不会附带账本或截图，请勿填写卡号、密码等敏感信息。</p>
    ${btn('compose','打开邮箱','primary')}
    <p>若未打开邮箱，可手动发送至</p><strong class="mailAddress">${feedbackAddress}</strong>
    ${btn('copyAddress','复制邮箱地址','link')}`);
  if(a==='copyAddress'){
    if(native.copyFeedbackAddress)return native.copyFeedbackAddress();
    return Promise.resolve().then(()=>navigator.clipboard.writeText(feedbackAddress))
      .then(()=>notify('邮箱地址已复制'),()=>notify('请长按邮箱地址复制'));
  }
  if(a==='compose'){
    const body=$('feedbackText').value.trim();
    if(!body)return notify('请先填写反馈内容');
    if(native.feedback)return native.feedback(body);
    location.href='mailto:'+feedbackAddress+'?subject='+encodeURIComponent('月记意见反馈 '+currentVersion)+'&body='+encodeURIComponent(body);
    return;
  }
  if(a==='checkUpdate') return checkUpdate(true);
  if(a==='later'){dismissed=true;return updateControls();}
  if(a==='viewUpdate') return viewUpdate();
  if(a==='download') return startDownload();
  if(a==='authorize') return native.authorizeUpdate();
  if(a==='recheck'){closeSheet();return checkUpdate(true);}
  if(a==='releases') return native.openRelease();
  if(a==='gitee'&&native.openGitee) return native.openGitee();
  if(a==='close') return closeSheet();
  if(a==='today') return changeMonth(day.slice(0,7));
  if(a==='prev'||a==='next') return changeMonth(Book.shift(month,a==='prev'?-1:1));
  if(a==='month') return openSheet('选择月份',field('pick','年月',month,'type="month" min="1900-01" max="2199-12"')+btn('go','查看','primary'));
  if(a==='go') return changeMonth($('pick').value);
  if(a.startsWith('nav')){
    const next=Number(a.slice(3));
    if(page!==next) haptic('select');
    page=next; searching=false;query='';price=0;shown=80;
    render();window.scrollTo(0,0);
    if(page===0&&automation)automation.promptDuplicate();
    return;
  }
  if(a==='add'){
    if(b.classList.contains('fab')) haptic('select');
    return editor(-1);
  }
  if(a.startsWith('edit')) return editor(+a.slice(4));
  if(a.startsWith('bar')){
    const i=Number(a.slice(3));return notify(`${i+1} 日支出 ¥${money(st.daily[i])}`);
  }
  if(a==='in'||a==='out'){
    if(kind!==a){kind=a;$('cat').value=cats[a][0];categoryButtons();haptic('select');}return;
  }
  if(a.startsWith('cat')){
    const category=cats[kind][+a.slice(3)];
    if($('cat').value!==category){$('cat').value=category;categoryButtons();haptic('select');}
    return;
  }
  if(a.startsWith('key')){
    const before=calculator.read().text;
    const warning=calculator.press(a.slice(3));
    if(warning) notify(warning);
    else $('toast').hidden=true;
    const after=showAmount();
    if(!warning && before!==after) haptic(a==='keyclear'?'select':'key');
    return;
  }
  if(a==='save'){
    const {total:amount,error}=calculator.read(), date=$('date').value;
    const cat=$('cat').value.trim(),note=$('note').value.trim();
    if(error) return notify(error);
    if(!cat||!Book.validDate(date)) return notify('请检查类别和日期');
    const rows=data.rows.slice();
    const old=data.rows[editing],row={date,kind,cat,note,amount};
    rows[editing<0?rows.length:editing]={...old,...row};
    const oldPage=page;page=0;
    const saved=save({...data,rows},editing<0?'已记一笔':'已保存修改',date.slice(0,7),
      {op:'save',row,id:reviewing?reviewing.uid:old?old.uid:'',pending:!!reviewing});
    if(!saved) page=oldPage;
    else {haptic('confirm');window.scrollTo(0,0);}
    return;
  }
  if(a==='delete'){openSheet('确认删除这笔记录？',btn('confirmDelete','删除记录','primary danger')+btn('close','取消','link'));return;}
  if(a==='confirmDelete') return save({...data,rows:data.rows.filter((r,id)=>id!==editing)},'记录已删除',month,{op:'delete',id:data.rows[editing].uid});
  if(a==='search'){searching=!searching;query='';render();if(searching)$('query').focus();return;}
  if(a==='more'){shown+=80;$('rows').innerHTML=transactions();return;}
  if(a==='limit'){
    const amount=data.budgets[month];
    return openSheet(monthName(month)+'预算',field('budget','预算金额（元）',amount?(amount/100).toFixed(2):'','inputmode="decimal" placeholder="0.00"')+btn('budgetSave','保存预算','primary')+(amount?btn('unset','取消本月预算','link'):''));
  }
  if(a==='budgetSave'||a==='unset'){
    const budgets={...data.budgets},v=Book.cents($('budget').value.trim());
    if(a==='unset') delete budgets[month];
    else if(!v) return notify('请填写有效的正金额');
    else budgets[month]=v;
    return save({...data,budgets},'预算已更新',month,{op:'budget',budgets});
  }
  if(a==='calc'||a==='cancelPrice'){
    const value=Book.cents($('price').value.trim());
    if(!value && a==='calc')return notify('请填写有效的商品价格');
    price=a==='calc'?value:0;render();window.scrollTo(0,0);return;
  }
  if(a==='backup') return native.backup(JSON.stringify(data),false);
  if(a==='csv') return native.backup(Book.csv(data),true);
  if(a==='restore') return native.restore();
  if(a==='confirmRestore'&&restoreData) return save(restoreData,'已恢复备份',month,{op:'restore',data:restoreData});
}
document.addEventListener('click',e=>{
  if(e.target===$('overlay'))return closeSheet();
  const b=e.target.closest('button[data-act]');
  if(b)action(b.dataset.act,b);
});
document.addEventListener('change',e=>{
  if(e.target.name!=='theme') return;
  try {
    native.setTheme(e.target.value);
    theme=e.target.value;
    applyTheme();
  } catch(e) {
    document.querySelector('input[name="theme"][value="'+theme+'"]').checked=true;
    notify('未能保存外观设置');
  }
});
document.addEventListener('input',e=>{
  if(e.target.id==='query'){query=e.target.value.trim();shown=80;$('rows').innerHTML=transactions();}
  if(e.target.id==='cat')categoryButtons();
  if(e.target.id==='date')showDate();
});
try {
  const raw=native.read();
  data=raw?Book.parse(raw):Book.empty();
  if(automation) automation.load(raw);
  render();
  setInterval(refreshDay,60000);
} catch(e) {
  $('app').innerHTML='<section class="card"><h2>账本加载失败</h2><p>请重新启动应用并检查设备存储。请勿卸载或清除数据。</p></section>';
  $('nav').hidden=true;
}
if(data)checkUpdate(false);

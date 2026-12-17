'use strict';
// Loaded only in the APK. The portable book deliberately excludes the private inbox and matching history.
window.Automation=(()=>{
  const labels={wx:'微信支付',ali:'支付宝',boc:'中国银行',cmb:'招商银行',
    wxPage:'微信成功页',aliPage:'支付宝成功页',bocWx:'中行公众号',cmbWx:'招行公众号'};
  let revision='',pending=[],memory={},dirty=false;
  const time=t=>new Date(t).toLocaleString('zh-CN',{hour12:false});
  const sources=r=>r.sources.map(k=>labels[k]).join('、');
  const when=r=>r.dayOnly?Book.today(new Date(r.time)):time(r.time);
  const info=r=>r?`<div class="hint receipt">${esc([r.channel,r.bank,r.funding,r.merchant].filter(Boolean).join(' · '))}
      <small>${esc(when(r))} · ${esc(sources(r))}</small></div>`:'';
  function load(raw){
    const s=JSON.parse(raw);
    revision=s.revision;
    pending=s.pending;
    memory=s.memory;
    dirty=false;
  }
  function reload(){
    const raw=native.read();
    data=Book.parse(raw);
    load(raw);
  }
  const links=[];
  const shownDuplicates=new Set();
  const duplicate=r=>r.candidates&&r.candidates.length;
  function promptDuplicate(){
    if(links.length||page!==0||!$('overlay').hidden||searching||document.activeElement&&document.activeElement.matches('input,textarea'))return false;
    const i=pending.findIndex(r=>duplicate(r)&&!shownDuplicates.has(r.uid));
    if(i<0)return false;
    check(i);return true;
  }
  function route(){
    while(links.length){
      const uid=links.shift();
      if(uid==='health'){page=5;render();window.scrollTo(0,0);continue;}
      const i=pending.findIndex(r=>r.uid===uid),j=data.rows.findIndex(r=>r.uid===uid);
      page=0;query='';searching=false;price=0;shown=80;
      if(i>=0 || j>=0) month=(i>=0?Book.today(new Date(pending[i].time)):data.rows[j].date).slice(0,7);
      render();window.scrollTo(0,0);
      if(i>=0) return check(i);
      if(j>=0) return editor(j);
      notify('这笔账单已处理或已不存在');
    }
  }
  function receiveLinks(){
    if(!native.nextReceipt) return;
    let uid;
    while((uid=native.nextReceipt())) links.push(uid);
  }
  function refresh(){
    if(!data) return;
    if(bills)bills.refreshAccess();
    const before=links.length;
    receiveLinks();
    if(!$('overlay').hidden || document.activeElement && document.activeElement.matches('input')){
      dirty=true;
      if(links.length>before) notify('已保留当前内容，关闭后查看通知账单');
      return;
    }
    try { reload(); if(links.length) route(); else {render();promptDuplicate();} } catch(e){notify('刷新失败，请检查本机存储');}
  }
  document.addEventListener('DOMContentLoaded',()=>{
    if(!window.Ledger || !data) return;
    receiveLinks();
    if(links.length) refresh();else promptDuplicate();
  });
  function commit(cmd){
    const result=native.change(JSON.stringify(cmd),revision);
    if(result==='stale'){
      reload();
      // Keep an edited draft for a retry only while its target is still pending.
      if(cmd.op==='restore'||(cmd.pending&&!pending.some(r=>r.uid===cmd.id))||cmd.op==='merge'||cmd.op==='ignore') closeSheet();
      render();
      notify('后台账单有更新，请核对后再确认');
      return false;
    }
    if(result!=='ok') throw Error('storage');
    reload();
    return true;
  }
  const toggle=(key,title,on,sub='')=>`<button class="entry" role="switch" aria-checked="${!!on}" data-act="auto:toggle:${key}"><span>${title}${sub?'<small>'+sub+'</small>':''}</span></button>`;
  const link=(key,title,detail='')=>btn('auto:'+key,`<span>${title}</span><small>${esc(detail)}</small>${icon('next')}`,'entry');
  const status=()=>JSON.parse(native.autoStatus());
  const pageHelp=s=>s.pageGrant==='enabled'?'已授权，正在等待系统连接。若长时间未连接，请允许月记自启动和后台运行，检查省电限制。':
    s.pageGrant==='disabled'?'系统无障碍开关已关闭，需要你在系统设置中重新开启。':'暂未连接，请在系统设置中检查月记的无障碍开关。';
  const notice=()=>pending.length?btn('auto:pending',`<span>${pending.length} 笔待确认 · 未计入收支</span>${icon('next')}`,'autoNotice'):'';
  const entry=()=>`<section class="card preferences">${link('settings','自动记账',status().enabled?'已开启':'未开启')}</section>`;
  function settings(){
    const s=status();
    return `<header class="row settingsTitle">${btn('back',icon('prev'),'square','返回设置')}<h2>自动记账</h2></header>
      <section class="card autoCard">
        ${toggle('enabled','自动记账',s.enabled,'明确的消费自动入账，存疑的等你确认')}
        ${toggle('transfers','转账自动入账',s.transfers,'仅限方向明确的微信、支付宝转账')}
        ${link('notifications','通知使用权',s.access?s.listening?'已连接':'等待连接':'去授权')}
        ${link('background','开机恢复与后台运行',!s.enabled?'已暂停':!s.access?'未授权':s.listening?'监听中':'等待连接')}
        ${toggle('pages','补读付款成功页',s.pages,'可选 · 仅微信支付和支付宝')}
        ${link('accessibility','系统无障碍服务',s.pageService?'已连接':s.pageGrant==='enabled'?'已授权 · 等待连接':s.pageGrant==='disabled'?'未开启':'检查状态')}
        ${!s.pageService&&(s.pages||s.pageGrant==='enabled')?'<p>'+pageHelp(s)+'</p>':''}
        <div class="hint">${!s.enabled?'已暂停采集，已记账目保留。':!['wx','ali','boc','cmb'].some(k=>s[k])?'请在下方选择支付渠道。':!s.listening||!s.access?'通知监听未连接，请检查系统授权。':'正在监听所选支付通知。'}${s.pages&&s.enabled&&!s.pageService?' 页面辅助未连接。':''}</div>
      </section>
      <section class="card autoCard">
        ${toggle('alerts','记账结果通知',s.alerts,'自动识别的交易每笔提醒一次')}
        ${s.alerts?toggle('alertRecorded','已记录',s.alertRecorded,'静音通知，点开可修改明细')+
          toggle('alertReview','待确认',s.alertReview,'系统默认提示，点开可核对账单')+
          link('alertAccess','系统通知设置',!s.canPost?'去允许':s.alertRecorded&&!s.recordedChannel||s.alertReview&&!s.reviewChannel?'部分已关闭':'已允许')+
          '<div class="hint">'+(!s.canPost?'未允许月记发送通知，自动记账仍可使用。':'')+'通知含金额和商户。锁屏时提供仅显示状态的版本，请在系统设置中隐藏敏感内容。</div>':''}
      </section>
      <section class="card autoCard"><h2>支付渠道</h2>
        ${['wx','ali','boc','cmb'].map(k=>toggle(k,labels[k],s[k],k==='boc'||k==='cmb'?'银行 App 扣款通知':'')+
          (s[k]&&(k==='boc'||k==='cmb')?toggle(k+'Wx',labels[k+'Wx'],s[k+'Wx'],'通过微信接收，单独提醒先待确认'):'')).join('')}
      </section>
      <section class="card autoCard"><h2>账单管理</h2>
        ${link('pending','待确认账单',pending.length+' 笔')}
        ${link('history','自动记账记录') }${link('memory','商户分类记忆',Object.keys(memory).length+' 条')}
      </section>
      <section class="card autoCard"><h2>帮助与诊断</h2>
        ${link('log','识别记录',(s.log||[]).length+' 条')}
        ${toggle('health','权限失效提醒',s.health,'通知使用权或已选的付款页权限关闭时提醒')}
        ${s.health?link('alertAccess','提醒通知权限',!s.canPost||s.healthChannel===false?'去允许':'已允许'):''}
        <p>${!s.enabled?'自动记账已暂停':!['wx','ali','boc','cmb'].some(k=>s[k])?'选择支付渠道后开始自检':(s.scheduled?'约每 6 小时自检':'定期自检尚未启动')+(s.checked?' · 最近检查 '+esc(time(s.checked)):'')}${s.enabled&&s.issue?'<br>'+esc(s.issue):''}</p>
        ${link('guide','权限设置教程') }${link('demo','模拟识别测试')}
        <p>最近处理 · ${s.at?esc(time(s.at)+' '+s.last):'暂无记录'}</p>
      </section>`;
  }
  const preview=(r)=>`<b>${r.amount?(r.kind==='in'?'+¥':'¥')+money(r.amount):'金额待填'}</b> · ${esc(r.note||r.merchant||r.channel||r.bank||'商户未知')}<small>${esc(when(r))} · ${esc(sources(r))}${r.funding?' · '+esc(r.funding):''}</small>`;
  function check(i){
    const r=pending[i];
    const matches=(r.candidates||[]).map(uid=>data.rows.findIndex(row=>row.uid===uid)).filter(j=>j>=0);
    if(duplicate(r)){
      shownDuplicates.add(r.uid);
      const others=pending.filter(x=>r.candidates.includes(x.uid));
      const remaining=pending.filter(x=>duplicate(x)&&!shownDuplicates.has(x.uid)).length;
      return openSheet('疑似重复，是否同一笔？',`
        <p>新识别 · 尚未计入收支</p><div class="compare">${preview(r)}</div>
        ${matches.map(j=>{
          const d=data.rows[j];
          return `<p>已有记录</p><div class="compare"><b>¥${money(d.amount)}</b> · ${esc(d.note||d.cat)}
            <small>${esc(d.date)} · ${esc(d.cat)}</small>
            ${d.auto?`<small>${esc(when(d.auto))} · ${esc(sources(d.auto))}</small>`:''}
            ${btn('auto:merge:'+i+':'+j,'同一笔，合并到此记录','link')}</div>`;
        }).join('')}
        ${others.map(d=>`<p>另一笔待确认 · 可先核对这笔再合并</p><div class="compare">${preview(d)}
          ${btn('auto:check:'+pending.indexOf(d),'核对这笔待确认记录','link')}</div>`).join('')}
        ${!matches.length&&!others.length?'<p>原候选记录已处理或删除，请核对后再决定。</p>':''}
        ${btn('auto:review:'+i,'不同交易，单独编辑入账','primary')}
        ${btn('close','暂时跳过，保留在待确认','link')}
        ${remaining?btn('auto:defer','其余 '+remaining+' 笔稍后一起核对','link'):''}
        ${btn('auto:ignore:'+i,'忽略这条提醒','link red')}`);
    }
    openSheet('核对提醒',`<p>${esc(r.reason)} · ${r.amount?'¥'+money(r.amount):'金额待填'}</p>${info(r)}
      ${matches.map(j=>{
        const d=data.rows[j];
        return `<p>已有记录 · ${esc(d.date)} · ${esc(d.note||d.cat)} · ¥${money(d.amount)}</p>${info(d.auto)}
          ${btn('auto:merge:'+i+':'+j,'合并到这笔记录','link')}`;
      }).join('')}
      ${btn('auto:review:'+i,matches.length?'作为独立消费编辑':'编辑并确认','primary')}
      ${btn('auto:ignore:'+i,'忽略这条提醒','link')}`);
  }
  function action(key){
    const [a,b,c]=key.split(':');
    const s=status(),r=pending[+b];
    const keys=Object.keys(memory);
    function set(k,value){
      if(!native.autoOption(k,value)) return notify('设置未保存');
      closeSheet();render();
    }
    if(a==='settings'){page=5;render();window.scrollTo(0,0);return;}
    if(a==='log')return openSheet('识别记录',
      '<p>最近 20 条处理结果，仅存本机。未收到的通知不会显示。请在明细中核对或检测漏账。</p>'+
      ((s.log||[]).slice().reverse().map(x=>`<div class="hint receipt">${esc(labels[x.source]||'支付提醒')} · ${esc(x.status)}<small>${esc(time(x.time))}</small></div>`).join('')||'<p>暂无识别记录</p>')+
      (s.log&&s.log.length?btn('auto:clearLog','清空识别记录','link red'):''));
    if(a==='clearLog')return set('clearLog',true);
    if(a==='background') return openSheet('开机恢复与后台运行',
      '<p>开启自动记账并授权通知使用权后，重启并首次解锁时，月记会尝试恢复监听。无需打开界面，也不会显示常驻通知。</p>'+
      '<p>若重启后漏记，请在系统设置中搜索「自启动」并允许月记启动，检查电池设置是否限制后台运行。强行停止后请重新打开月记。</p>'+
      '<p>从最近任务划掉应用后若服务经常中断，可在最近任务中锁定月记，允许自启动和后台运行。无障碍开关归系统管理，月记无法自行开启。错过的交易可用账单截图核对。</p>'+btn('auto:appInfo','打开应用信息','primary'));
    if(a==='appInfo'){closeSheet();return native.backgroundSettings();}
    if(a==='alertAccess') return native.alertAccess(!s.canPost);
    if(a==='guide') return openSheet('开启自动记账',`<p>1. 开启自动记账，选择要识别的渠道。银行公众号需要单独打开。</p>
      <p>2. 点「通知使用权」，在系统设置中允许月记读取通知。请确保支付应用已允许发送通知，且提醒中有金额。</p>
      <p>3. 如需补充识别，可开启「补读付款成功页」并在无障碍设置里启用月记。系统或支付应用可能限制读取。</p>
      <p>4. 返回本页检查连接。模拟测试仅检查解析和合并逻辑。未收到的信息无法补录，请定期对账。</p>
      <p>可随时暂停采集。要撤销系统权限，请分别进入通知使用权、无障碍设置关闭月记。</p>`);
    if(a==='toggle'){
      if(b==='health'&&!s.health)return openSheet('开启权限失效提醒',
        '<p>开启自动记账并选择渠道后，约每 6 小时检查一次权限。系统可能推迟检查。仅在所需授权关闭时提醒，不显示账单信息。</p>'+
        btn('auto:enable:health','开启并允许通知','primary')+btn('close','取消','link'));
      if(b==='transfers'&&!s.transfers)return openSheet('开启转账自动入账',
        '<p>方向明确的到账通知记为收入，已转账给他人的通知记为支出。个人往来可能影响预算，请留意自己的账户互转。</p><p>退款、待收款和方向不明确的交易不会自动入账。修改转账分类后，按对象名称和收支方向分别记忆。</p>'+
        btn('auto:enable:transfers','同意并开启','primary')+btn('close','取消','link'));
      if(b==='alerts'&&!s.alerts){
        return openSheet('开启记账结果通知','<p>仅在本机显示交易金额、商户和记账状态。锁屏显示受系统隐私设置影响。</p>'+
          '<p>发送通知和读取支付通知是两项独立权限。拒绝发送通知不影响记账。</p>'+
          btn('auto:enable:alerts','开启并允许通知','primary')+btn('close','取消','link'));
      }
      if(!s[b]&&(b==='enabled'||b==='pages')){
        const pages=b==='pages';
        return openSheet(pages?'补读付款成功页':'开启自动记账',`<p>${pages?
          '无障碍服务能读取屏幕内容。月记仅在已选微信、支付宝的特定支付窗口内短时检查付款结果，最多 30 秒。跳过输入框和密码，不截图、不操作屏幕。':
          '系统通知使用权可接触其他通知。月记只解析选定渠道的支付提醒，提取金额、商户、时间和支付方式。明确消费会自动写入账本。识别记录仅保留最近 20 条来源、时间和处理结果。'}</p>
          <p>仅在本机处理，不保存原始通知或页面。随时可以关闭本功能并在系统中撤销授权。</p>
          ${btn('auto:enable:'+b,'同意并开启','primary')}${btn('close','取消','link')}`);
      }
      return set(b,!s[b]);
    }
    if(a==='enable'){
      set(b,true);
      if((b==='alerts'||b==='health') && status()[b]) native.alertAccess(true);
      return;
    }
    if(a==='notifications'||a==='accessibility'){
      const pages=a==='accessibility';
      if(pages&&!s.pages&&!s.pageService)return openSheet('系统无障碍服务','<p>'+pageHelp(s)+'</p><p>仅在你启动扫描时读取所选账单页面。补读付款成功页需单独开启。也可不授权，直接导入账单截图。</p>'+btn('auto:openAccess','查看无障碍设置','primary')+btn('auto:appInfo','检查后台运行限制','link'));
      if(!pages&&!s.enabled&&!s.access)return notify('请先开启对应功能并阅读授权说明');
      return native.autoSettings(pages);
    }
    if(a==='openAccess'){closeSheet();return native.autoSettings(true);}
    if(a==='demo') return openSheet('模拟识别测试','<p>'+esc(native.autoDemo())+'</p><p>使用模拟数据，不会写入账本。此测试无法验证手机是否收到真实通知。</p>');
    if(a==='pending') return openSheet('待确认账单',pending.map((x,i)=>btn('auto:check:'+i,`<span>${preview(x)}<small>${esc(x.reason)}</small></span>${icon('next')}`,'entry')).join('')||'<p>暂无待确认账单</p>');
    if(a==='defer'){
      pending.filter(duplicate).forEach(x=>shownDuplicates.add(x.uid));
      return closeSheet();
    }
    if(a==='check') return check(+b);
    if(a==='review') return editor(-1,{...r,note:r.note||r.merchant,date:Book.today(new Date(r.time))});
    if(a==='history'){
      const list=data.rows.map((row,i)=>({row,i})).filter(x=>x.row.auto).sort((x,y)=>y.row.auto.time-x.row.auto.time);
      const n=+b||0;
      return openSheet('自动记账记录',list.slice(n,n+50).map(({row,i})=>btn('edit'+i,`<span>${preview({...row.auto,amount:row.amount,kind:row.kind})}</span>${icon('next')}`,'entry')).join('')+
        (n+50<list.length?btn('auto:history:'+(n+50),'下一页','link'):'')||'<p>暂无记录</p>');
    }
    if(a==='memory') return openSheet('商户分类记忆',keys.length?
      keys.map((k,i)=>btn('auto:forget:'+i,`<span>${esc(k)} · ${esc(memory[k])}</span><small>移除</small>`,'entry')).join('')+btn('auto:askClear','清除全部分类记忆','link red'):
      '<p>修改自动账单的支出分类后，下次将为同一商户使用你选的分类。</p>');
    if(a==='askClear') return openSheet('清除分类记忆？','<p>已记账单不受影响。</p>'+btn('auto:clear','确认清除','primary danger'));
    const cmd={op:a,id:a==='forget'?keys[+b]:r?r.uid:''};
    if(a==='merge') cmd.target=data.rows[+c].uid;
    try {
      if(commit(cmd)){closeSheet();render();notify(a==='merge'?'已合并，未增加支出':'已处理');}
    } catch(e){notify('未保存，请检查存储空间');}
  }
  const afterClose=()=>{Promise.resolve().then(()=>{if(dirty||links.length)refresh();else promptDuplicate();});};
  document.addEventListener('focusout',afterClose);
  return {load,commit,entry,settings,action,info,notice,refresh,afterClose,reload,promptDuplicate,pageHelp};
})();
function refreshAuto(){ if(automation) automation.refresh(); }

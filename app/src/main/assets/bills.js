'use strict';
window.Bills=(()=>{
  const names={wx:'微信支付',ali:'支付宝',cmb:'招商银行',boc:'中国银行'};
  const paths={wx:'我 → 服务 → 钱包 → 账单',ali:'我的 → 账单',cmb:'首页 → 账户总览 → 选择银行卡 → 交易明细',boc:'首页 → 账户管理 → 选择银行卡 → 交易明细'};
  const states={new:'可新增支出',duplicate:'已有或重复',maybe:'疑似重复',review:'特殊交易',off:'已取消勾选'};
  const b=(key,label,cls='link')=>btn('bill:'+key,label,cls);
  const choice=(key,label,on)=>`<button data-act="bill:${key}" aria-pressed="${on}">${on?'✓ ':''}${label}</button>`;
  let active=false,session=false,waiting='',sources,from,until,range,mode,scanSource,stats,changes,rows,ticket,filter,offset;
  let poll;
  function close(){
    if(!active)return true;
    if(waiting==='confirm'){notify('正在保存');return false;}
    if(session)native.bills(JSON.stringify({op:'cancel'}));
    active=session=false;waiting='';rows=changes=stats=ticket=null;clearTimeout(poll);
    return true;
  }
  function send(op,args={}){
    clearTimeout(poll);
    waiting=op;
    native.bills(JSON.stringify({op,...args}));
  }
  function selectRange(k){
    range=k;
    const now=new Date(),today=Book.today(now),thisMonth=today.slice(0,7);
    if(k==='今天'||k==='近7天'){
      until=today;now.setDate(now.getDate()-(k==='今天'?0:6));from=Book.today(now);
    }else if(k!=='自定义'){
      const m=k==='本月'?thisMonth:k==='上月'?Book.shift(thisMonth,-1):month;
      from=m+'-01';until=m+'-'+Book.days(m);
    }
  }
  function setup(){
    const times=['今天','近7天','本月','上月','自定义'];
    openSheet('检测漏账',`<p>选择账单来源 · 可多选</p>
      <div class="billChoices">${Object.keys(names).map(k=>choice('source:'+k,names[k],sources.includes(k))).join('')}</div>
      <p>检测时间</p><div class="billChoices billRanges">${times.map(k=>choice('range:'+k,k,range===k)).join('')}</div>
      <div class="billDates">${field('billFrom','开始日期',from,'type="date"')}${field('billUntil','结束日期',until,'type="date"')}</div>
      <div class="hint">自动检测漏账功能尚不完善，可能漏识别或误判。请对照原账单核对，也可以选择截图或导入文件。确认前不会修改账本。</div>
      ${b('start:scan','自动扫描账单','primary')}${b('start:images','识别账单截图','billSecondary')}${b('start:files','导入账单文件','billSecondary')}${b('guide','如何导出账单？')}`);
    for(const id of ['billFrom','billUntil'])$(id).onchange=()=>{
      from=$('billFrom').value;until=$('billUntil').value;range='自定义';
      document.querySelectorAll('.billRanges button').forEach(el=>{
        el.setAttribute('aria-pressed',String(el.dataset.act==='bill:range:自定义'));
        el.textContent=el.dataset.act.split(':')[2];
      });
    };
  }
  function guide(){
    openSheet('导出账单',`<p>请先解压收到的压缩包，保留原表头。文件只在本机解析。不同版本菜单可能略有变化。</p>
      <b>微信支付</b><p>${paths.wx} → 常见问题 → 下载账单 → 用于个人对账。</p>
      <b>支付宝</b><p>${paths.ali} → 右上角菜单 → 开具交易流水证明 → 用于个人对账，保留对方和商品信息。</p>
      <b>招商银行</b><p>首页搜索「流水打印」→ 选择银行卡和日期 → 申请电子流水。</p>
      <b>中国银行</b><p>首页搜索「交易流水打印」或「收支记录」→ 选择账户和日期 → 申请或导出。</p>
      <div class="hint">支持 CSV、XLSX 第一张工作表，以及两家银行带文字的人民币流水 PDF。加密、扫描件或列格式不符时请换用表格。每次最多 12 个文件，每个 8 MiB。缺少来源标识时请单选对应应用。</div>
      ${b('return','返回检测','primary')}`);
  }
  const count=()=>Object.values(stats.counts).reduce((n,x)=>n+x,0);
  function dashboard(){
    const running=stats.scanning;
    openSheet('检测漏账',`<p>${from} 至 ${until} · 已识别 ${count()} 笔</p>
      <div class="hint billStatus">${esc(stats.status)}${stats.skipped?'\n有 '+stats.skipped+' 行未识别，请对照原账单':''}</div>
      ${sources.map(k=>`<div class="pair"><span>${names[k]} · ${stats.counts[k]||0} 笔</span>${running?(k===scanSource?'检测中':''):b('prepare:'+k,k===scanSource?'下一步 · 扫描':'扫描','pill')}</div>`).join('')}
      ${running?b('stop','停止扫描','primary'):`
        ${count()?b('preview','预览并核对 · '+count()+' 笔','primary'):''}
        ${b('images','继续识别账单截图','billSecondary')}${b('files','继续导入账单文件','billSecondary')}${b('guide','如何导出账单？')}`}
      <p>扫描、截图、文件可一起核对。关闭后清除本次未确认的检测结果。</p>${b('restart','取消并重新选择')}`);
    if(running)poll=setTimeout(()=>{if(active&&!waiting)send('status');},1400);
  }
  function prepare(k){
    scanSource=k;
    const status=JSON.parse(native.autoStatus()),ready=status.pageService;
    openSheet('扫描'+names[k],`<p>第 ${sources.indexOf(k)+1} / ${sources.length} 个来源 · ${from} 至 ${until}</p>
      <div class="hint">${paths[k]}</div>
      <p>开始后，请自行切换到${names[k]}并打开账单列表，从较新的交易开始。月记通过无障碍服务读取可见账单并尝试向下翻页，不会点击或支付。</p>
      <p>浮条可暂停或停止，单次最多 3 分钟。月记会检查列表是否滚动。翻页无响应时可以手动滑动。</p>
      ${k==='wx'&&ready?'<label class="entry themeOption"><span>允许本次微信扫描自动上滑<small>只在已读到多行账单、系统翻页无响应时尝试。扫描时请勿操作屏幕。</small></span><input type="checkbox" id="billSwipe"></label>':''}
      <p>全程不截图。若浮条提示未读到明细，请停止扫描，返回月记点「如何导出账单？」并导入文件。</p>
      ${ready?b('scan','同意并开始检测','primary'):`<div class="hint">${automation.pageHelp(status)}</div>`+b('permission',status.pageGrant==='enabled'?'查看无障碍设置':'前往开启无障碍服务','primary')+b('prepare:'+k,'重新检查连接')}
      ${b('images','改用截图识别','billSecondary')}
      ${b('return','返回检测')}`);
  }
  function recalc(){
    openSheet('核对账单','<p>正在比对历史明细和待确认记录…</p>');
    send('preview',{changes});
  }
  function preview(){
    const totals={new:0,duplicate:0,maybe:0,review:0,off:0};
    let sum=0;
    for(const r of rows){totals[r.state]++;if(r.state==='new')sum+=r.amount;}
    const list=rows.filter(r=>!filter||r.state===filter);
    if(offset>=list.length)offset=0;
    openSheet('核对补录',`<p>共识别 ${rows.length} 笔 · 已选 ${rows.length-totals.off} 笔</p>
      <small>预计新增支出</small><div class="billTotal">¥${money(sum)}</div>
      <div class="billGrid">${['new','duplicate','maybe','review'].map(k=>`<button data-act="bill:filter:${k}" aria-pressed="${filter===k}"><small>${states[k]}</small><b>${totals[k]} 笔</b></button>`).join('')}</div>
      <p>明确重复项只补来源。补录后将单独核对疑似重复，未确认前不计入支出。点记录可修改后重新核对。</p>
      ${rows.some(r=>r.screenshot)?'<div class="hint">请核对标有「截图」的记录，尤其是金额和日期。点记录可修改，点左侧可排除。</div>':''}
      <div class="row">${b('filter:',filter?'查看全部':'全部记录','pill')}${b('filter:off','已取消勾选 '+totals.off,'pill')}${b('return','继续检测','pill')}</div>
      ${list.slice(offset,offset+30).map(r=>`<div class="billItem"><button data-act="bill:toggle:${r.i}" role="checkbox" aria-label="选中第${r.i+1}笔" aria-checked="${r.state!=='off'}">${r.state==='off'?'○':'☑'}</button>
        ${b('edit:'+r.i,`<span>${esc(r.note||r.merchant||r.cat)}<small>${r.date} ${r.clock} · ${names[r.source]} · ${esc(r.cat)}</small><small>${r.screenshot?'截图 · ':''}${esc(r.reason||states[r.state])}</small></span><b>¥${money(r.amount)}</b>`,'entry')}</div>`).join('')||'<p>没有此类记录</p>'}
      <div class="row">${offset?b('page:'+(offset-30),'上一页'):''}${offset+30<list.length?b('page:'+(offset+30),'下一页'):''}</div>
      ${rows.length>totals.off?'<div class="billFooter">'+b('confirm','一键确认补录','primary')+'</div>':''}`);
  }
  function edit(r){
    openSheet('核对这笔交易',`<p>${names[r.source]} · ${esc([r.clock,r.channel,r.bank,r.merchant].filter(Boolean).join(' · '))}</p>
      <div class="hint">${esc(r.reason||states[r.state])}</div>
      ${field('billDate','交易日期',r.date,'type="date"')}${field('billMoney','金额（元）',(r.amount/100).toFixed(2),'inputmode="decimal"')}
      ${field('billCat','用途分类',r.cat,'maxlength="12"')}${field('billNote','备注',r.note,'maxlength="100"')}
      ${b('save:'+r.i,'应用修改并重新核对','primary')}${b('back','返回预览')}`);
  }
  function action(key){
    const [op,k]=key.split(':');
    if(waiting)return;
    if(op==='open'){
      active=true;sources=native.billSources().split(',').filter(k=>names[k]);
      mode='';changes={};rows=[];filter='';offset=0;stats={counts:{},status:''};
      selectRange(month===day.slice(0,7)?'本月':'当前');return setup();
    }
    if(op==='restart'){close();return action('open');}
    if(op==='source'){sources=sources.includes(k)?sources.filter(x=>x!==k):sources.concat(k);return setup();}
    if(op==='range'){selectRange(k);return setup();}
    if(op==='guide')return guide();
    if(op==='return')return session?dashboard():setup();
    if(op==='start'){
      if(!sources.length)return notify('请至少选择一个来源');
      if(!Book.validDate(from)||!Book.validDate(until)||from>until)return notify('请检查起止日期');
      mode=k;session=true;scanSource=sources[0];return send('begin',{sources,from,until});
    }
    if(op==='prepare')return prepare(k);
    if(op==='permission')return native.autoSettings(true);
    if(op==='scan')return send('scan',{source:scanSource,swipe:scanSource==='wx'&&!!$('billSwipe')&&$('billSwipe').checked});
    if(op==='stop')return send('stop');
    if(op==='images')return openSheet('识别账单截图',`<p>选择同一来源的账单列表截图，每次最多 12 张，每张不超过 16 MB。请保留商户、日期、带正负号和两位小数的金额。长图建议分段。</p>
      <div class="hint">仅在本机识别你选的图片，不上传，不需要无障碍权限。请避开验证码和卡号。普通收入不补录。</div>
      <p>选择截图来源</p>${sources.map(src=>b('pick:'+src,names[src],'billSecondary')).join('')}${b('return','返回检测')}`);
    if(op==='pick'){
      openSheet('识别账单截图','<p>请选择'+names[k]+'账单截图。正在等待选择或在本机识别，多张图片需要一些时间。关闭将取消本次检测。</p>');
      return send('images',{source:k});
    }
    if(op==='files'){
      openSheet('导入账单文件','<p>请选择解压后的账单。正在等待文件或在本机解析…</p>');
      return send('files');
    }
    if(op==='preview'){filter='';offset=0;return recalc();}
    if(op==='filter'){filter=filter===k?'':k;offset=0;return preview();}
    if(op==='page'){offset=+k;return preview();}
    if(op==='back')return preview();
    const r=rows.find(x=>x.i===+k);
    if(op==='edit')return edit(r);
    if(op==='toggle'){
      changes[k]={...changes[k],off:r.state!=='off'};
      return recalc();
    }
    if(op==='save'){
      const date=$('billDate').value,amount=Book.cents($('billMoney').value.trim()),cat=$('billCat').value.trim(),note=$('billNote').value.trim();
      if(!Book.validDate(date)||!Book.amountOK(amount)||!cat||cat.length>12||note.length>100)return notify('请检查日期、金额、用途和备注');
      changes[k]={date,amount,cat,note,off:false};
      return recalc();
    }
    if(op==='confirm'&&rows.some(r=>r.screenshot&&r.state!=='off')){
      return openSheet('确认截图识别结果',`<p>已选 ${rows.filter(r=>r.screenshot&&r.state!=='off').length} 笔截图记录。请先核对日期、金额和商户，确认后将同时处理其他已选来源。</p>
        ${b('back','返回核对','billSecondary')}${b('verified','已核对，确认补录','primary')}`);
    }
    if(op==='confirm'||op==='verified')send('confirm',{ticket});
  }
  window.billResult=raw=>{
    if(!active)return;
    const result=JSON.parse(raw),op=waiting;waiting='';
    if(result.error){
      if(op==='begin'){session=false;setup();}
      else if(op==='confirm')preview();
      else dashboard();
      return notify(result.error);
    }
    if(result.stale){notify('后台账单已更新，请重新核对');return recalc();}
    if(result.saved){
      session=false;closeSheet();automation.reload();query='';searching=false;render();haptic('confirm');
      if(!automation.promptDuplicate())notify('已补录，请核对待确认账单');
      return;
    }
    if(result.rows){rows=result.rows;ticket=result.ticket;return preview();}
    stats=result;
    if(op==='begin')return mode==='scan'?prepare(scanSource):action(mode);
    if((op==='stop'||op==='status')&&!stats.scanning)scanSource=sources[sources.indexOf(scanSource)+1];
    dashboard();
  };
  function refreshAccess(){
    if(!active||waiting)return;
    const ready=JSON.parse(native.autoStatus()).pageService;
    if(document.querySelector('[data-act="bill:permission"]')||
       (!ready&&document.querySelector('[data-act="bill:scan"]')))prepare(scanSource);
  }
  return {action,close,refreshAccess};
})();

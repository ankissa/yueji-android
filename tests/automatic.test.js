'use strict';
const assert=require('node:assert/strict');
const {pathToFileURL}=require('node:url');
const {resolve}=require('node:path');
const {chromium}=require('playwright-core');
const Book=require('../app/src/main/assets/model');
(async()=>{
  const browser=await chromium.launch({channel:'chrome'});
  try {
    const p=await browser.newPage({viewport:{width:360,height:780},isMobile:true,hasTouch:true});
    const errors=[];
    p.on('pageerror',e=>errors.push(e.message));
    p.setDefaultTimeout(4000);
    await p.addInitScript(()=>{
      const meta={merchant:'校园超市',time:Date.now(),channel:'微信支付',bank:'招商银行',sources:['wx','cmb']};
      const t=new Date();
      const date=new Date(+t-t.getTimezoneOffset()*60000).toISOString().slice(0,10);
      window.state={version:1,budgets:{},revision:'1',memory:{超市:'购物'},
        rows:[{date,kind:'out',cat:'购物',amount:2800,note:'校园超市',uid:'a',auto:meta}],
        pending:[{...meta,uid:'p',kind:'out',cat:'购物',amount:2800,reason:'疑似重复，请核对',candidates:['a']},
          {...meta,uid:'q',kind:'out',cat:'购物',amount:500,reason:'公众号提醒'}]};
      window.options={alertRecorded:true,alertReview:true,recordedChannel:true,reviewChannel:true};
      window.links=location.hash==='#receipt'?['p']:[];
      window.actions=[];
      window.Ledger={
        read:()=>JSON.stringify(state),autoStatus:()=>JSON.stringify(options),
        nextReceipt:()=>links.shift()||null,alertAccess:v=>actions.push('alert:'+v),
        backgroundSettings:()=>actions.push('appInfo'),
        autoOption:(k,v)=>{if(k==='clearLog')options.log=[];else options[k]=v;return true;},autoSettings:x=>actions.push(x),
        autoDemo:()=>'4 条提醒合并为 1 笔',change:(raw,rev)=>{
          if(state.revision!==rev)return 'stale';
          const c=JSON.parse(raw);actions.push(c);
          if(c.op==='merge'||c.pending)state.pending=state.pending.filter(x=>x.uid!==c.id);
          if(c.op==='save' && c.pending) state.rows.push({...c.row,uid:c.id});
          if(c.op==='save' && !c.pending)Object.assign(state.rows.find(x=>x.uid===c.id),c.row);
          if(c.op==='clear')state.memory={};
          state.revision=String(+rev+1);return 'ok';
        },backup:raw=>window.exported=raw
      };
    });
    await p.goto(pathToFileURL(resolve(__dirname,'../app/src/main/assets/index.html')).href);
    const tap=a=>p.locator('[data-act="'+a+'"]').first().tap();
    const text=()=>p.textContent('main');
    const shot=n=>p.screenshot({path:resolve(__dirname,'../out/auto-'+n+'.png'),fullPage:true});
    assert.match(await text(),/2 笔待确认/);
    assert.match(await p.textContent('#sheet'),/疑似重复，是否同一笔/);
    await tap('close');
    await p.evaluate(()=>refreshAuto());
    assert.equal(await p.isVisible('#overlay'),false);
    await tap('auto:pending');await tap('auto:check:0');
    assert.match(await p.textContent('#sheet'),/已有记录/);
    await shot('review');
    await tap('auto:merge:0:0');
    assert.match(await text(),/1 笔待确认/);
    await tap('auto:pending');await tap('auto:check:0');await tap('auto:review:0');
    await p.fill('#note','独立消费');await tap('save');
    assert.doesNotMatch(await text(),/笔待确认/);
    assert.match(await text(),/33\.00/);
    await tap('edit0');await p.fill('#note','手动');
    await p.evaluate(()=>{state.revision='9';state.rows.push({...state.rows[1],uid:'new',note:'后台新增'});refreshAuto();});
    await tap('save');assert.equal(await p.inputValue('#note'),'手动');await tap('save');
    assert.match(await text(),/后台新增/);assert.match(await text(),/手动/);
    await tap('nav3');await tap('backup');
    const raw=await p.evaluate(()=>exported);
    assert(!raw.includes('pending')&&!raw.includes('memory'));
    assert.equal(Book.parse(raw).rows[0].auto.bank,'招商银行');
    await tap('settings');await tap('auto:settings');
    await tap('auto:toggle:enabled');await tap('auto:enable:enabled');
    await tap('auto:notifications');await tap('auto:toggle:pages');await tap('auto:enable:pages');
    await tap('auto:accessibility');
    await p.evaluate(()=>{options.pageGrant='enabled';refreshAuto();});
    assert.match(await text(),/已授权 · 等待连接/);
    await p.evaluate(()=>{options.pageGrant='disabled';refreshAuto();});
    assert.match(await text(),/开关已关闭/);
    for(const k of ['wx','ali','boc','bocWx','cmb','cmbWx']) await tap('auto:toggle:'+k);
    assert.deepEqual(await p.evaluate(()=>actions.slice(-2)),[false,true]);
    await p.evaluate(()=>{options.access=options.listening=options.pageService=true;refreshAuto();window.scrollTo(0,0);});
    assert.match(await text(),/正在监听/);
    await shot('settings');
    await tap('auto:toggle:transfers');await tap('close');
    assert.equal(await p.evaluate(()=>!!options.transfers),false);
    await tap('auto:toggle:transfers');await tap('auto:enable:transfers');
    assert.equal(await p.evaluate(()=>options.transfers),true);
    await tap('auto:toggle:health');await tap('auto:enable:health');
    assert.equal(await p.evaluate(()=>actions.at(-1)),'alert:true');
    await p.evaluate(()=>{
      options.log=[{source:'ali',time:Date.now(),status:'已跳过收支汇总'}];
      options.scheduled=true;options.checked=Date.now();options.issue='通知使用权已关闭';
      links.push('health');refreshAuto();
    });
    assert.match(await text(),/通知使用权已关闭/);
    assert.match(await text(),/6 小时/);
    await tap('auto:log');assert.match(await p.textContent('#sheet'),/支付宝 · 已跳过收支汇总/);
    await tap('auto:clearLog');await tap('auto:log');assert.match(await p.textContent('#sheet'),/暂无识别记录/);
    await tap('close');await tap('auto:toggle:health');
    await p.evaluate(()=>{state.rows[0].auto.funding='花呗';refreshAuto();});
    await tap('auto:history');assert.match(await p.textContent('#sheet'),/花呗/);await tap('close');
    assert.equal(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
    await tap('auto:background');assert.match(await p.textContent('#sheet'),/首次解锁/);
    await tap('auto:appInfo');assert.equal(await p.evaluate(()=>actions.at(-1)),'appInfo');
    await tap('auto:toggle:alerts');await tap('auto:enable:alerts');
    assert.equal(await p.evaluate(()=>actions.at(-1)),'alert:true');
    assert.match(await text(),/未允许月记发送通知/);
    assert.equal(await p.evaluate(()=>options.enabled),true);
    await p.evaluate(()=>{options.canPost=true;options.reviewChannel=false;refreshAuto();});
    assert.match(await text(),/部分已关闭/);
    await tap('auto:alertAccess');assert.equal(await p.evaluate(()=>actions.at(-1)),'alert:false');
    await tap('auto:toggle:alertReview');assert.equal(await p.evaluate(()=>options.alertReview),false);
    assert.equal(await p.evaluate(()=>options.alertRecorded),true);
    await tap('auto:toggle:alertRecorded');await tap('auto:toggle:alerts');
    assert.equal(await p.locator('[data-act="auto:alertAccess"]').count(),0);
    await tap('auto:demo');assert.match(await p.textContent('#sheet'),/4 条/);await tap('close');
    await tap('auto:memory');await tap('auto:askClear');await tap('auto:clear');
    assert.deepEqual(await p.evaluate(()=>state.memory),{});
    await tap('auto:history');await tap('edit0');await tap('close');
    await tap('back');assert.match(await text(),/外观/);
    await p.goto('about:blank');
    await p.goto(pathToFileURL(resolve(__dirname,'../app/src/main/assets/index.html')).href+'#receipt');
    assert.match(await p.textContent('#sheet'),/已有记录/);
    await tap('close');await tap('nav3');
    await p.evaluate(()=>{state.rows[0].date='2024-10-09';links.push('a');refreshAuto();});
    assert.equal(await p.inputValue('#date'),'2024-10-09');
    assert.equal(await p.evaluate(()=>page===0 && month==='2024-10'),true);
    await p.fill('#note','保留编辑内容');
    await p.evaluate(()=>{links.push('q');refreshAuto();});
    assert.equal(await p.inputValue('#note'),'保留编辑内容');
    await tap('save');assert.match(await p.textContent('#sheet'),/公众号提醒/);
    await tap('close');
    await p.evaluate(()=>{
      const pending=state.pending.pop();
      state.rows.push({uid:pending.uid,date:'2024-11-01',amount:500,cat:'餐饮',note:'后续入账',kind:'out'});
      links.push('q');refreshAuto();
    });
    assert.equal(await p.inputValue('#note'),'后续入账');
    await tap('close');
    await p.evaluate(()=>{links.push('gone');refreshAuto();});
    assert.equal(await p.isVisible('#overlay'),false);
    assert.match(await p.textContent('#toast'),/已处理或已不存在/);
    await p.evaluate(()=>{links.push('p','a');refreshAuto();});
    assert.match(await p.textContent('#sheet'),/已有记录/);
    await tap('close');assert.equal(await p.inputValue('#note'),'保留编辑内容');
    await tap('close');
    await p.evaluate(()=>{links.push('p');refreshAuto();});
    await tap('auto:review:0');await p.fill('#note','核对中的内容');
    await p.evaluate(()=>{state.revision='99';links.push('a');refreshAuto();});
    await tap('save');assert.equal(await p.inputValue('#note'),'核对中的内容');
    await tap('save');assert.equal(await p.inputValue('#note'),'保留编辑内容');
    assert.equal(await p.evaluate(()=>state.rows.find(r=>r.uid==='p').note),'核对中的内容');
    await tap('close');
    assert.deepEqual(errors,[]);
    console.log('PASS alert preferences, permission denial, cold/warm receipt links, draft protection, promotion, stale and queued links');
    console.log('PASS consent, four sources, settings, pending merge and separate save, stale editor retry, backup, memory, history');
  } finally {await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});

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
      window.options={};
      window.actions=[];
      window.Ledger={
        read:()=>JSON.stringify(state),autoStatus:()=>JSON.stringify(options),
        autoOption:(k,v)=>{options[k]=v;return true;},autoSettings:x=>actions.push(x),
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
    for(const k of ['wx','ali','boc','bocWx','cmb','cmbWx']) await tap('auto:toggle:'+k);
    assert.deepEqual(await p.evaluate(()=>actions.slice(-2)),[false,true]);
    await p.evaluate(()=>{options.access=options.listening=options.pageService=true;refreshAuto();window.scrollTo(0,0);});
    assert.match(await text(),/正在监听/);
    await shot('settings');
    await tap('auto:demo');assert.match(await p.textContent('#sheet'),/4 条/);await tap('close');
    await tap('auto:memory');await tap('auto:askClear');await tap('auto:clear');
    assert.deepEqual(await p.evaluate(()=>state.memory),{});
    await tap('auto:history');await tap('edit0');await tap('close');
    await tap('back');assert.match(await text(),/外观/);
    assert.deepEqual(errors,[]);
    console.log('PASS consent, four sources, settings, pending merge and separate save, stale editor retry, backup, memory, history');
  } finally {await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});

'use strict';
const assert=require('node:assert/strict');
const {pathToFileURL}=require('node:url');
const {resolve}=require('node:path');
const {chromium}=require('playwright-core');
(async()=>{
  const browser=await chromium.launch({channel:'chrome'});
  try{
    for(const width of [320,390]){
      const p=await browser.newPage({viewport:{width,height:760},isMobile:true,hasTouch:true});
      p.setDefaultTimeout(4000);
      const errors=[];p.on('pageerror',e=>{console.error(e);errors.push(e.message);});
      await p.addInitScript(()=>{
        window.commands=[];window.access=false;window.rev=1;window.rows=[];
        const state={status:'已完成',scanning:false,counts:{},skipped:0};
        window.Ledger={
          theme:()=>innerWidth===320?'dark':'light',read:()=>JSON.stringify({version:1,budgets:{},rows,revision:String(rev),pending:[],memory:{}}),
          change:()=>{throw Error('unexpected change');},autoStatus:()=>JSON.stringify({pageService:access}),
          autoSettings:()=>{window.access=true;},billSources:()=>'wx,cmb',
          bills:raw=>{
            const cmd=JSON.parse(raw);commands.push(cmd);
            if(cmd.op==='cancel')return;
            let result=state;
            if(cmd.op==='scan')Object.assign(state,{status:'正在自动翻页',scanning:true});
            if(cmd.op==='stop')Object.assign(state,{status:'已停止',scanning:false,counts:{wx:2}});
            if(cmd.op==='files')Object.assign(state,{counts:{wx:2,cmb:2},status:'文件 1 · 2 笔'});
            if(cmd.op==='images')Object.assign(state,{counts:{wx:1},status:'截图 1 · 1 笔'});
            if(cmd.op==='preview')result={ticket:String(rev),rows:['new','maybe','duplicate','review'].map((s,i)=>{
              const override=cmd.changes[i]||{};
              return {i,screenshot:i===0&&state.status.includes('截图'),source:i>1?'cmb':'wx',cat:'餐饮',date:'2026-12-13',clock:'12:30',note:'食堂 <测试>',amount:1500,...override,state:override.off?'off':s};
            })};
            if(cmd.op==='confirm'){
              if(cmd.ticket==='1'){rev++;result={stale:true};}
              else result={saved:true};
            }
            setTimeout(()=>window.billResult(JSON.stringify(result)),10);
          }
        };
      });
      await p.goto(pathToFileURL(resolve(__dirname,'../app/src/main/assets/index.html')).href);
      const tap=k=>p.locator('[data-act="bill:'+k+'"]').first().tap();
      const sheet=()=>p.textContent('#sheet');
      const fits=async()=>assert(await p.evaluate(()=>['app','sheet'].every(k=>document.getElementById(k).scrollWidth<=innerWidth+1)));
      const shot=k=>p.screenshot({path:resolve(__dirname,'../out/bill-'+width+'-'+k+'.png')});
      await fits();await tap('open');await fits();await shot('start');
      await tap('source:ali');await tap('source:boc');await tap('range:上月');
      await tap('guide');assert.match(await sheet(),/XLSX/);await tap('return');
      await tap('start:scan');await tap('permission');await tap('prepare:wx');
      const swipe=p.locator('#billSwipe');
      await swipe.waitFor();assert.equal(await swipe.isChecked(),false);await fits();
      await swipe.check();await tap('scan');await tap('stop');
      assert.equal(await p.evaluate(()=>commands.find(c=>c.op==='scan').swipe),true);
      await tap('prepare:ali');assert.equal(await swipe.count(),0);await tap('scan');await tap('stop');
      assert.equal(await p.evaluate(()=>commands.filter(c=>c.op==='scan').at(-1).swipe),false);
      await tap('prepare:wx');assert.equal(await swipe.isChecked(),false);await tap('return');
      await tap('files');await p.waitForFunction(()=>document.querySelector('#sheet').textContent.includes('文件 1'));
      await tap('preview');await p.waitForSelector('[data-act="bill:confirm"]');
      await fits();await shot('preview');
      assert.equal(await p.evaluate(()=>commands[0].sources.length),4);
      assert.match(await sheet(),/15\.00/);
      await tap('toggle:0');await p.waitForSelector('[data-act="bill:toggle:0"][aria-checked=false]');
      assert.match(await p.textContent('.billTotal'),/0\.00/);
      await tap('edit:0');await p.fill('#billMoney','22.50');await p.fill('#billCat','学习');await tap('save:0');
      await p.waitForSelector('.billTotal').catch(async e=>{console.log(await sheet(),await p.textContent('#toast'),await p.evaluate(()=>commands.at(-1)));throw e;});assert.match(await sheet(),/22\.50/);
      await tap('confirm');await p.waitForFunction(()=>commands.filter(c=>c.op==='preview').length===4);
      await tap('confirm');await p.waitForSelector('#overlay',{state:'hidden'});
      assert.equal(await p.evaluate(()=>commands.filter(c=>c.op==='confirm').length),2);
      await tap('open');await tap('start:files');await p.waitForSelector('[data-act="bill:preview"]');
      await p.locator('[data-act=close]').tap();assert.equal(await p.evaluate(()=>commands.at(-1).op),'cancel');
      await tap('open');assert.match(await sheet(),/尚不完善/);
      await tap('start:images');await tap('pick:wx');await tap('preview');
      await tap('confirm');assert.match(await sheet(),/已选 1 笔截图/);
      assert.equal(await p.evaluate(()=>commands.at(-1).op),'preview');
      await tap('back');await tap('confirm');await tap('verified');
      await p.waitForSelector('#overlay',{state:'hidden'});
      assert.equal(await p.evaluate(()=>commands.find(c=>c.op==='images').source),'wx');
      assert.deepEqual(errors,[]);
      console.log('PASS',width,'sources, range, consent, scan, mixed import, edit, exclusion, stale retry, confirmation and cancel');
      await p.close();
    }
  }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});

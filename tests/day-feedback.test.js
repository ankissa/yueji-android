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
      const errors=[];
      p.on('pageerror',e=>errors.push(e.message));
      await p.addInitScript(()=>{
        const t=new Date(),date=new Date(+t-t.getTimezoneOffset()*60000).toISOString().slice(0,10);
        const rows=Array.from({length:81},(_,i)=>({date,kind:'out',cat:'餐饮',note:'食堂',amount:100}));
        rows.push({date,kind:'in',cat:'工资',note:'工资',amount:202015});
        window.Ledger={read:()=>JSON.stringify({version:1,budgets:{},rows}),theme:()=>innerWidth===320?'dark':'light',
          feedback:text=>window.messageDraft=text,copyFeedbackAddress:()=>window.copied=true};
      });
      await p.goto(pathToFileURL(resolve(__dirname,'../app/src/main/assets/index.html')).href);
      const tap=a=>p.locator('[data-act="'+a+'"]').first().tap();
      const check=async()=>{
        assert.deepEqual(await p.locator('.daySum span').allTextContents(),['收 2,020.15','支 81.00']);
        assert(await p.evaluate(()=>document.body.scrollWidth<=innerWidth));
      };
      await check();
      assert.equal(await p.locator('.group .entry').count(),80);
      await p.screenshot({path:resolve(__dirname,'../out/day-'+width+'.png')});
      await tap('more');await check();
      await tap('search');await p.fill('#query','工资');await check();
      assert.equal(await p.locator('.group .entry').count(),1);
      await tap('nav3');await tap('feedback');await tap('compose');
      assert.equal(await p.evaluate(()=>window.messageDraft),undefined);
      await p.fill('#feedbackText',' 测试 &?#\n第二行 ');
      await tap('compose');
      assert.equal(await p.evaluate(()=>messageDraft),'测试 &?#\n第二行');
      await tap('copyAddress');assert(await p.evaluate(()=>copied));
      await p.evaluate(()=>document.getElementById('toast').hidden=true);
      await p.screenshot({path:resolve(__dirname,'../out/feedback-'+width+'.png')});
      assert.deepEqual(errors,[]);
      await p.close();
      console.log('PASS',width,'daily totals with search and pagination, feedback draft, copy and empty input');
    }
  }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});

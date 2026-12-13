'use strict';
const assert = require('node:assert/strict');
const {pathToFileURL} = require('node:url');
const {resolve} = require('node:path');
const {chromium} = require('playwright-core');

async function test() {
  const browser = await chromium.launch({channel:'chrome',headless:true});
  try {
    const p = await browser.newPage({viewport:{width:360,height:740},isMobile:true,hasTouch:true,colorScheme:'light'});
    const errors = [];
    p.on('pageerror',e=>errors.push(e.message));
    p.setDefaultTimeout(4000);
    await p.addInitScript(()=>{
      window.night = true;
      window.Ledger = {
        read:()=>sessionStorage.book||'',
        write:raw=>{sessionStorage.book=raw;return true;},
        haptic:()=>{}, hapticsEnabled:()=>true,
        theme:()=>sessionStorage.theme||'system',
        setTheme:value=>{sessionStorage.theme=value;},
        isSystemDark:()=>window.night
      };
    });
    const tap = act=>p.locator('[data-act="'+act+'"]').first().tap();
    const choose = name=>p.getByRole('radio',{name}).check();
    const check = async mode=>{
      assert.equal(await p.evaluate(()=>document.documentElement.dataset.theme),mode);
      assert.equal(await p.evaluate(()=>getComputedStyle(document.body).backgroundColor),
        mode==='dark'?'rgb(16, 25, 23)':'rgb(245, 246, 242)');
      assert(await p.evaluate(()=>document.body.scrollWidth<=innerWidth));
    };
    const system = dark=>p.evaluate(dark=>{window.night=dark;applyTheme();},dark);
    const point = name=>p.screenshot({path:resolve(__dirname,'../out/theme-'+name+'.png')});
    await p.goto(pathToFileURL(resolve(__dirname,'../app/src/main/assets/index.html')).href);
    await check('dark');
    await tap('add'); await tap('key8'); await p.fill('#note','午餐');
    await system(false); await check('light');
    await system(true); await check('dark');
    assert.equal(await p.inputValue('#note'),'午餐');
    assert.equal(await p.textContent('#amount'),'8');
    await point('editor'); await tap('save');
    await p.locator('#toast').waitFor({state:'hidden'});
    const book = await p.evaluate(()=>sessionStorage.book);
    for(const tab of ['nav0','nav1','nav2','nav3']){
      await tap(tab); await check('dark'); await point(tab);
    }
    await tap('settings'); await point('settings');
    assert(await p.isHidden('#nav'));
    assert(await p.getByRole('radio',{name:'跟随系统'}).isChecked());
    await choose('浅色'); await check('light');
    await p.reload(); await check('light');
    await tap('nav3'); await tap('settings');
    await choose('深色'); await system(false); await check('dark');
    await p.evaluate(()=>back());
    assert(await p.isVisible('[data-act="settings"]'));
    assert.match(await p.textContent('[data-act="settings"]'),/深色/);
    await tap('settings'); await choose('跟随系统'); await check('light');
    await system(true); await check('dark');
    await p.evaluate(()=>{Ledger.setTheme=()=>{throw Error('unavailable');};});
    await p.getByRole('radio',{name:'浅色'}).tap();
    assert(await p.getByRole('radio',{name:'跟随系统'}).isChecked());
    await check('dark');
    assert.equal(await p.evaluate(()=>sessionStorage.book),book);
    assert.deepEqual(errors,[]);
    console.log('PASS system and fixed themes, editing during changes, back, persistence and failed preference writes');
  } finally { await browser.close(); }
}
test().catch(e=>{console.error(e);process.exitCode=1;});

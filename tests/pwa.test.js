'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const http = require('node:http');
const {once} = require('node:events');
const {chromium, webkit} = require('playwright-core');
const Book = require('../app/src/main/assets/model');
const root = path.resolve(__dirname, '../out/pages');
const types = {'.js':'application/javascript','.css':'text/css','.png':'image/png',
  '.webmanifest':'application/manifest+json','.html':'text/html'};
const server = http.createServer((req,res) => {
  const name = req.url.split('?')[0].replace(/^\/yueji-android\//, '') || 'index.html';
  if (!/^[\w.-]+$/.test(name) || !types[path.extname(name)] || !fs.existsSync(path.join(root,name))) {
    res.writeHead(404).end(); return;
  }
  res.setHeader('Content-Type',types[path.extname(name)]);
  res.end(fs.readFileSync(path.join(root,name)));
});

async function test(engine, url) {
  const browser = await engine.launch(engine === chromium ? {channel:'chrome'} : {});
  try {
    const ctx = await browser.newContext({viewport:{width:390,height:844},isMobile:true,hasTouch:true,
      userAgent:'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Version/18.0 Mobile/15E148 Safari/604.1'});
    ctx.setDefaultTimeout(15000);
    ctx.setDefaultNavigationTimeout(60000);
    const errors = [];
    // Keep tests out of the system share sheet. Verify the file handoff separately.
    await ctx.addInitScript(() => {
      if (!/^https?:$/.test(location.protocol)) return;
      const RealDate = Date;
      window.Date = class extends RealDate {
        constructor(...args) {
          super(...(args.length ? args : [2026,11,10 + (window.testDay || 0),12,30,15]));
        }
      };
      window.pulses = [];
      Object.defineProperty(navigator,'vibrate',{value:sessionStorage.getItem('mockVibration')
        ? ms=>{window.pulses.push(ms);return true;} : undefined, configurable:true});
      Object.defineProperty(navigator,'canShare',{value:({files})=>window.testShare === 'txt'
        ? files[0].type === 'text/plain' : !!window.testShare});
      Object.defineProperty(navigator,'share',{value:async ({files})=>{
        if(window.testShare === 'abort') throw new DOMException('Cancel','AbortError');
        window.sharedName = files[0].name;
        window.shared = await files[0].text();
      }});
    });
    ctx.on('page', p => p.on('pageerror',e => errors.push(e.message)));
    const p = await ctx.newPage();
    const tap = a => p.locator('[data-act="'+a+'"]').first().click();
    const web = a => p.locator('[data-web="'+a+'"]').click();
    const saved = () => p.locator('#overlay').waitFor({state:'hidden'});
    const point = name => p.screenshot({path:path.join(root,'..',engine.name()+'-'+name+'.png')});
    await p.goto(url);
    await p.locator('.blank').waitFor();
    await point('start');
    await p.locator('#dismiss').tap();
    await tap('nav3');
    await p.waitForFunction(()=>document.querySelector('#updates')?.textContent.includes('可离线使用'));
    assert.match(await p.textContent('main'),/1\.7\.1/);
    await tap('feedback');
    assert.match(await p.textContent('#sheet'),/leaf5565854@gmail\.com/);
    await tap('close');
    assert.doesNotMatch(await p.textContent('main'),/下载更新|APK/);
    await point('profile');
    await tap('settings');
    assert.doesNotMatch(await p.textContent('main'),/自动记账/);
    assert.equal(await p.getByRole('switch',{name:'按键震动'}).count(),0);
    assert(await p.getByRole('radio',{name:'跟随系统'}).isChecked());
    const themed = mode => p.waitForFunction(m=>document.documentElement.dataset.theme===m,mode);
    await p.emulateMedia({colorScheme:'dark'}); await themed('dark');
    await p.getByRole('radio',{name:'浅色'}).check(); await themed('light');
    await p.emulateMedia({colorScheme:'light'});
    await p.getByRole('radio',{name:'深色'}).check(); await themed('dark');
    await point('settings');
    await p.reload(); await tap('nav3'); await tap('settings');
    assert(await p.getByRole('radio',{name:'深色'}).isChecked()); await themed('dark');
    await p.getByRole('radio',{name:'跟随系统'}).check(); await themed('light');
    await tap('back');
    await web('guide');
    assert.match(await p.textContent('#sheet'),/快捷指令输入/);
    await point('guide');
    await tap('close');
    await tap('add');
    await p.fill('#note','模拟餐费');
    for(const key of '12.5+3') await tap('key'+key);
    await point('editor');
    await tap('save'); await saved();
    await tap('limit'); await p.fill('#budget','500'); await tap('budgetSave'); await saved();
    await tap('nav1');
    assert.match(await p.textContent('main'),/15\.50/);
    await tap('nav2');
    assert.match(await p.textContent('main'),/484\.50/);
    await tap('nav3');
    async function download(a) {
      const [d] = await Promise.all([p.waitForEvent('download'),tap(a)]);
      if(a==='backup') await tap('close');
      return fs.readFileSync(await d.path(),'utf8');
    }
    const json = await download('backup');
    await p.evaluate(()=>window.testShare=true);
    await tap('backup');
    await p.waitForFunction(()=>window.shared);
    assert.equal(await p.evaluate(()=>window.shared),json);
    assert.match(await p.evaluate(()=>window.sharedName),/^月记_\d{4}-\d\d-\d\d_\d{6}\.json$/);
    await tap('close');
    await p.evaluate(()=>window.testShare=false);
    const book = Book.parse(json);
    assert.equal(book.rows[0].amount,1550);
    assert.equal(Object.values(book.budgets)[0],50000);
    assert.match(await download('csv'),/15\.50.*模拟餐费/);
    await ctx.setOffline(true);
    await p.reload();
    await p.locator('.entry').waitFor();
    assert.match(await p.textContent('main'),/模拟餐费/);
    await tap('edit0'); await tap('key7'); await tap('save'); await saved();
    assert.match(await p.textContent('main'),/7\.00/);
    await tap('nav3');
    async function importFile(raw) {
      const [chooser] = await Promise.all([p.waitForEvent('filechooser'),tap('restore')]);
      await chooser.setFiles({name:'android.json',mimeType:'application/json',buffer:Buffer.from(raw)});
    }
    await importFile('{"invalid":true}');
    await p.waitForFunction(()=>document.querySelector('#toast').textContent.includes('无法识别'));
    assert.equal(Book.parse(await download('backup')).rows[0].amount,700);
    await importFile(json); await tap('confirmRestore'); await saved();
    assert.deepEqual(Book.parse(await download('backup')),book);
    const other = await ctx.newPage();
    await other.goto(url+'index.html');
    await other.locator('.entry').waitFor();
    await tap('add'); await tap('key2'); await tap('save'); await saved();
    assert.equal(await other.evaluate(async () => {
      try { await Ledger.write(JSON.stringify(Book.empty())); return false; }
      catch { return Ledger.writeError.includes('其他窗口'); }
    }),true);
    await other.close();
    await p.reload();
    await p.locator('.entry').first().waitFor();
    assert.equal(await p.locator('.entry').count(),2);
    await tap('nav3');
    await web('history');
    await web('previous');
    await p.locator('[data-act="confirmRestore"]').waitFor();
    assert.match(await p.textContent('#sheet'),/1 笔记录/);
    await tap('close');
    assert.equal(Book.parse(await download('backup')).rows.length,2);
    await web('history'); await web('previous'); await tap('confirmRestore'); await saved();
    assert.deepEqual(Book.parse(await download('backup')),book);

    // Cross the reminder boundary and trim old snapshots without waiting seven days.
    for (let i=1;i<=8;i++) {
      await p.evaluate(i=>window.testDay=i,i);
      await tap('add'); await tap('key3'); await tap('save'); await saved();
      assert.equal(await p.isVisible('#updateNotice'),i>=7);
    }
    await tap('nav3'); await web('history');
    assert.equal(await p.locator('[data-web^="day:"]').count(),7);
    assert.equal(await p.locator('[data-web="day:2026-12-10"]').count(),0);
    await point('snapshots');
    await web('day:2026-12-12');
    await p.locator('[data-act="confirmRestore"]').waitFor();
    assert.match(await p.textContent('#sheet'),/2 笔记录/);
    await tap('close');
    await p.evaluate(()=>window.testShare='abort');
    await tap('backup');
    await saved();
    assert.match(await p.textContent('#backupInfo'),/尚未确认/);
    await p.evaluate(()=>window.testShare='txt');
    await tap('backup');
    await p.locator('.backupName').waitFor();
    assert.equal(await p.evaluate(()=>window.sharedName),'月记_2026-12-18_123015.txt');
    const textBackup = await p.evaluate(()=>window.shared);
    assert.equal(Book.parse(textBackup).rows.length,9);
    await web('confirmFile'); await saved();
    assert.match(await p.textContent('#backupInfo'),/2026-12-18/);
    await importFile(textBackup);
    await p.locator('[data-act="confirmRestore"]').waitFor();
    assert.match(await p.locator('#sheet p').innerText(),/9 笔记录/);
    await tap('close');
    await tap('nav0');
    assert(!await p.isVisible('#updateNotice'));
    await p.evaluate(()=>window.testDay=15);
    await tap('nav0');
    assert(await p.isVisible('#updateNotice'));
    await p.setViewportSize({width:320,height:568});
    for (const a of ['nav0','nav1','nav2','nav3','add']) {
      await tap(a);
      assert(await p.evaluate(()=>document.body.scrollWidth<=innerWidth),a);
    }
    // Test a standard vibration-capable browser separately from the iPhone fallback.
    await p.evaluate(()=>sessionStorage.setItem('mockVibration','1'));
    await p.reload();
    await tap('nav3'); await tap('nav3'); await tap('settings');
    const toggle = p.getByRole('switch',{name:'按键震动'});
    assert.equal(await toggle.getAttribute('aria-checked'),'true');
    await toggle.evaluate(el=>el.scrollIntoView({block:'center'}));
    await point('haptics');
    await tap('back');
    assert.deepEqual(await p.evaluate(()=>pulses.splice(0)),[12]);
    await tap('add'); await tap('key1'); await tap('save'); await saved();
    assert.deepEqual(await p.evaluate(()=>pulses),[12,8,20]);
    await p.evaluate(()=>{Ledger.write=async()=>false;});
    await tap('add'); await tap('key2'); await tap('save');
    await p.waitForFunction(()=>document.querySelector('#toast').textContent.includes('未保存'));
    assert.deepEqual(await p.evaluate(()=>pulses),[12,8,20,12,8]);
    await tap('close');
    await tap('nav3'); await tap('settings'); await toggle.click(); await p.reload();
    await tap('nav3'); await tap('settings');
    assert.equal(await toggle.getAttribute('aria-checked'),'false');
    await tap('back');
    await tap('add'); await tap('key1'); await tap('save'); await saved();
    assert.deepEqual(await p.evaluate(()=>pulses),[]);
    assert.deepEqual(errors,[]);
    console.log('PASS',engine.name(),url,'offline reload, edit, budget, stats, JSON, CSV, stale writes, mobile layout, share/cancel, TXT, reminder, snapshots and recovery');
  } finally { await browser.close(); }
}
(async () => {
  let url = process.argv[2];
  if (!url) {
    server.listen(0,'127.0.0.1');
    await once(server,'listening');
    url = 'http://127.0.0.1:'+server.address().port+'/yueji-android/';
  }
  try { for(const engine of [chromium,webkit]) await test(engine,url); }
  finally { if(server.listening) server.close(); }
})().catch(e=>{console.error(e);process.exitCode=1;});

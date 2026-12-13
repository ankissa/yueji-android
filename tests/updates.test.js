const assert=require('node:assert/strict');
const {pathToFileURL}=require('node:url');
const {resolve}=require('node:path');
const {chromium}=require('playwright-core');

async function test(){
  const browser=await chromium.launch({channel:'chrome',headless:true});
  try {
    const p=await browser.newPage({viewport:{width:320,height:568},isMobile:true,hasTouch:true});
    const errors=[];
    p.on('pageerror',e=>errors.push(e.message));
    p.setDefaultTimeout(3000);
    await p.addInitScript(()=>{
      window.calls=[];
      window.Ledger={
        read:()=>'',version:()=>'1.2.3',
        checkUpdate:manual=>calls.push(['check',manual]),
        openRelease:download=>calls.push(['open',download])
      };
    });
    await p.goto(pathToFileURL(resolve(__dirname,'../app/src/main/assets/index.html')).href);
    const tap=act=>p.locator('[data-act="'+act+'"]').first().tap();
    const reply=v=>p.evaluate(v=>updateChecked(v),v);
    const status=()=>p.textContent('#updates');
    assert.deepEqual(await p.evaluate(()=>calls),[['check',false]]);
    await tap('add');
    await tap('key8');
    await reply('1.10.0');
    assert.equal(await p.textContent('#amount'),'8');
    await tap('close');
    assert.match(await p.textContent('#updateNotice'),/1\.10\.0/);
    await tap('later');
    assert(!await p.isVisible('#updateNotice'));
    await tap('nav3');
    assert.match(await status(),/下载更新/);
    assert(await p.evaluate(()=>document.body.scrollWidth<=innerWidth));
    await tap('download');
    await tap('checkUpdate');
    assert.match(await status(),/正在检查/);
    await reply('');
    assert.match(await status(),/无法检查/);
    await tap('releases');
    assert.deepEqual(await p.evaluate(()=>calls),[
      ['check',false],['open',true],['check',true],['open',false]
    ]);
    for(const v of ['1.2.3','1.2.2','1.2.1','1.2.0','1.1.9','0.99.99']){
      await tap('checkUpdate');
      await reply(v);
      assert.match(await status(),/已是最新版本/);
    }
    for(const v of ['1.2.4','2.0.0']){
      await tap('checkUpdate');
      await reply(v);
      assert.match(await status(),/下载更新/);
    }
    assert.deepEqual(errors,[]);
    console.log('PASS startup, background notice, comparison, manual retry and browser handoff');
  } finally { await browser.close(); }
}
test().catch(e=>{console.error(e);process.exitCode=1;});

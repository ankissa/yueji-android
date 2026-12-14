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
        read:()=>'',version:()=>'1.3.0',
        checkUpdate:manual=>calls.push(['check',manual]),
        openRelease:()=>calls.push(['open']),openGitee:()=>calls.push(['gitee']),
        downloadUpdate:v=>calls.push(['download',v]),
        cancelUpdate:()=>calls.push(['cancel']),
        authorizeUpdate:()=>calls.push(['authorize'])
      };
    });
    await p.goto(pathToFileURL(resolve(__dirname,'../app/src/main/assets/index.html')).href);
    const tap=act=>p.locator('[data-act="'+act+'"]').first().tap();
    const reply=(v,announce=true)=>p.evaluate(([v,a])=>updateChecked(v,'支持应用内更新。\n<测试说明> 保留本地账本。',40960,a),[v,announce]);
    const state=s=>p.evaluate(s=>updateStatus(s),s);
    const calls=()=>p.evaluate(()=>calls.splice(0));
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
    assert.match(await status(),/查看更新/);
    assert(await p.evaluate(()=>document.body.scrollWidth<=innerWidth));
    await tap('viewUpdate');
    assert.match(await p.textContent('#sheet'),/<测试说明>/);
    assert.match(await p.textContent('#sheet'),/40 KB/);
    assert.deepEqual(await calls(),[['check',false]]);
    await p.screenshot({path:'out/update-notes.png'});
    await tap('download');
    await p.evaluate(()=>updateProgress(47));
    assert.equal(await p.textContent('#downloadPercent'),'47%');
    await p.screenshot({path:'out/update-progress.png'});
    await p.evaluate(()=>back());
    await state('ready');
    assert(!await p.isVisible('#overlay'));
    assert.deepEqual(await calls(),[['download','1.10.0'],['cancel']]);
    await tap('viewUpdate'); await tap('download');
    await state('failed'); await tap('download');
    await state('verifying'); await state('permission');
    await tap('authorize'); await state('permission');
    assert.match(await p.textContent('#sheet'),/允许月记/);
    await tap('authorize'); await state('authorized');
    await state('verifying'); await state('ready');
    assert.match(await p.textContent('#sheet'),/继续安装/);
    assert.deepEqual(await calls(),[
      ['download','1.10.0'],['download','1.10.0'],['authorize'],['authorize'],['download','1.10.0']
    ]);
    await tap('download'); await state('invalid');
    assert.equal(await p.locator('[data-act="download"]').count(),0);
    await tap('recheck');
    assert.match(await status(),/正在检查/);
    await reply('');
    assert.match(await status(),/无法检查/);
    await tap('gitee');
    await tap('releases');
    assert.deepEqual(await p.evaluate(()=>calls),[
      ['download','1.10.0'],['cancel'],['check',true],['gitee'],['open']
    ]);
    await p.evaluate(()=>updateChecked('1.4.2','cached',128,false,'Gitee',true));
    assert.match(await status(),/上次发现/);
    await p.evaluate(()=>updateChecked('1.3.0','',128,false,'Gitee',true));
    assert.doesNotMatch(await status(),/已是最新版本/);
    await p.evaluate(()=>updateChecked('1.3.0','',128,false,'Gitee'));
    assert.match(await status(),/版本来源 · Gitee/);
    for(const v of ['1.3.0','1.2.3','1.2.2','1.2.1','1.2.0','1.1.9','0.99.99']){
      await tap('checkUpdate');
      await reply(v);
      assert.match(await status(),/已是最新版本/);
    }
    for(const v of ['1.3.1','2.0.0']){
      await tap('checkUpdate');
      await reply(v);
      assert.match(await status(),/查看更新/);
      assert(await p.isVisible('#updateAction'));
      assert(await p.evaluate(()=>document.body.scrollWidth<=innerWidth));
      await tap('close');
    }
    await tap('nav0');
    await reply('2.0.0',false);
    assert(!await p.isVisible('#overlay'));
    await tap('viewUpdate'); await tap('download'); await state('blocked');
    assert.match(await p.textContent('#sheet'),/安装权限/);
    await tap('close');
    assert.deepEqual(errors,[]);
    console.log('PASS startup, background notice, comparison, release notes, cancellation, progress, permission and retry');
  } finally { await browser.close(); }
}
test().catch(e=>{console.error(e);process.exitCode=1;});

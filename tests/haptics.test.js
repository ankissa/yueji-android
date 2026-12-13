'use strict';
const assert = require('node:assert/strict');
const {pathToFileURL} = require('node:url');
const {resolve} = require('node:path');
const {chromium} = require('playwright-core');

async function test() {
  const browser = await chromium.launch({channel:'chrome',headless:true});
  try {
    const p = await browser.newPage({viewport:{width:320,height:568},isMobile:true,hasTouch:true});
    const errors = [];
    p.on('pageerror',e=>errors.push(e.message));
    p.setDefaultTimeout(4000);
    await p.addInitScript(()=>{
      window.events = [];
      window.Ledger = {
        read:()=>'',
        write:raw=>{
          events.push('write');
          window.raw=raw;
          return !window.fail;
        },
        haptic:type=>events.push(type),
        hapticsEnabled:()=>sessionStorage.getItem('enabled')!=='false',
        setHapticsEnabled:enabled=>sessionStorage.setItem('enabled',enabled)
      };
    });
    await p.goto(pathToFileURL(resolve('app/src/main/assets/index.html')).href);
    const tap = act=>p.locator('[data-act="'+act+'"]').first().tap();
    const check = async (...expected)=>assert.deepEqual(await p.evaluate(()=>events.splice(0)),expected);
    const keys = async text=>{for(const k of text) await tap('key'+k);};
    await tap('add'); await tap('close');
    await tap('nav0'); await check();
    for(const tab of ['nav1','nav2','nav0','nav3']){
      await tap(tab); await tap(tab); await check('select');
    }
    const toggle = p.getByRole('switch',{name:'按键震动'});
    assert.equal(await toggle.count(),0);
    await tap('settings');
    assert.equal(await toggle.getAttribute('aria-checked'),'true');
    assert(await p.evaluate(()=>document.body.scrollWidth<=innerWidth));
    await tap('back'); await check();
    await tap('add'); await tap('out'); await tap('cat0'); await tap('in'); await tap('in');
    await tap('cat1'); await tap('cat1'); await tap('out');
    await check('select','select','select','select');
    await tap('keyclear'); await tap('keyback'); await tap('key+'); await tap('save');
    await check();
    await keys('12..50'); await tap('key7'); await keys('++-3'); await tap('keyback');
    await check(...Array(9).fill('key'));
    await tap('save'); await tap('keyclear'); await tap('keyclear');
    await check('select');
    await keys('123456789');
    await check(...Array(8).fill('key'));
    await tap('keyclear'); await keys('12.5+3');
    await check('select',...Array(6).fill('key'));
    await p.evaluate(()=>window.fail=true);
    await tap('save'); await check('write');
    assert(await p.isVisible('#sheet'));
    await p.evaluate(()=>window.fail=false);
    await tap('save'); await check('write','confirm');
    const book = JSON.parse(await p.evaluate(()=>raw));
    assert.equal(book.rows[0].amount,1550);
    assert.deepEqual(Object.keys(book).sort(),['budgets','rows','version']);
    await tap('edit0'); await tap('key7'); await tap('save');
    await check('key','write','confirm');
    await tap('edit0'); await tap('delete'); await tap('confirmDelete');
    await tap('prev'); await tap('next'); await tap('nav3'); await tap('settings'); await toggle.tap();
    await check('write','select');
    await p.reload(); await tap('nav3'); await tap('settings');
    assert.equal(await toggle.getAttribute('aria-checked'),'false');
    await tap('back'); await tap('nav2');
    await tap('add'); await tap('in'); await tap('key3'); await tap('save');
    await check('write');
    await p.evaluate(data=>restoreBook(JSON.stringify(data)),book);
    await tap('confirmRestore'); await check('write');
    await tap('nav3'); await tap('settings');
    assert.equal(await toggle.getAttribute('aria-checked'),'false');
    await toggle.tap(); await tap('back');
    await tap('add');
    await p.evaluate(()=>{
      for(const digit of '12345678') document.querySelector('[data-act="key'+digit+'"]').click();
    });
    await check('select',...Array(8).fill('key'));
    await tap('close');
    await p.evaluate(()=>{Ledger.haptic=()=>{throw Error('Unavailable');};});
    await tap('add'); await tap('key5'); await tap('save'); await check('write');
    assert.deepEqual(errors,[]);
    console.log('PASS haptic triggers, invalid input, save failures, edit, preference and bridge fallback');
  } finally { await browser.close(); }
}
test().catch(e=>{console.error(e);process.exitCode=1;});

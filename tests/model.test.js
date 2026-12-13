const assert=require('node:assert/strict');
const B=require('../app/src/main/assets/model');
const b=B.empty();
assert.equal(B.shift('2026-12',1),'2027-01');
assert.equal(B.shift('2027-01',-1),'2026-12');
assert.equal(B.days('2024-02'),29);
assert.equal(B.days('2026-02'),28);
assert(B.validDate('2024-02-29'));
assert(!B.validDate('2026-02-29'));
for (const bad of ['0','-2','3.234','1e5','123456789','']) assert.equal(B.cents(bad),0);
assert.equal(B.cents('3.1'),310);
b.rows.push({date:'2026-12-01',cat:'餐饮',amount:1010,kind:'out',note:'=test'},
  {date:'2026-12-01',cat:'工资',amount:50000,kind:'in',note:''},
  {date:'2026-12-31',cat:'餐饮',amount:2510,kind:'out',note:''},
  {date:'2027-01-01',cat:'餐饮',amount:1200,kind:'out',note:''});
b.budgets['2026-12']=10000;
assert.deepEqual(B.parse(JSON.stringify(b)),b);
assert.throws(()=>B.parse(JSON.stringify({...b,rows:[{...b.rows[0],amount:-10}]})));
assert.throws(()=>B.parse(JSON.stringify({...b,budgets:{'2027-13':15}})));
assert(B.csv(b).includes(`"'=test"`));
const s=B.stats(b,'2026-12');
assert.equal(s.income,50000);
assert.equal(s.cost,3520);
assert.deepEqual(s.groups,[['餐饮',3520]]);
assert.equal(B.stats(b,'2027-01').cost,1200);
assert.equal(B.stats(b,'2027-01').income,0);
assert.equal(B.stats(b,'2026-11').cost,0);
assert.equal(B.forecast(s.daily,1,10000).spent,1010);
assert.equal(B.forecast(s.daily,1,10000).fit,31310);
assert.deepEqual(B.forecast(s.daily,31,10000),{avg:3520,fit:3520,per:0,remain:6480,spent:3520});
const before=JSON.stringify(b);
assert.equal(B.forecast(s.daily,15,10000,9900).per,0);
assert.equal(JSON.stringify(b),before);
assert.equal(B.forecast(Array(30).fill(200),15,10000).fit,6000);
assert.equal(B.forecast([100,200,200,0,0],3,1000).fit,900);
console.log('PASS model, validation, CSV, rollover, leap year, prediction, simulation and backup');

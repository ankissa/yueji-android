'use strict';
const Book = (() => {
  const pad = x => String(x).padStart(2,'0');
  const today = (d = new Date()) => d.getFullYear()+'-'+pad(d.getMonth()+1)+'-'+pad(d.getDate());
  const days = m => new Date(+m.slice(0,4),+m.slice(5),0).getDate();
  const monthOK = m => typeof m==='string' && /^(19|20|21)\d\d-(0[1-9]|1[0-2])$/.test(m);
  const validDate = d => typeof d==='string' && d.length===10 && monthOK(d.slice(0,7))
    && /^-\d\d$/.test(d.slice(7)) && +d.slice(8)>0 && +d.slice(8)<=days(d.slice(0,7));
  const shift = (m,n) => today(new Date(+m.slice(0,4),+m.slice(5)-1+n,1)).slice(0,7);
  const amountOK = v => Number.isSafeInteger(v) && v>=1 && v<=9999999999;
  function cents(s) {
    if (!/^\d{1,8}(\.\d{1,2})?$/.test(s)) return 0;
    const parts=s.split('.');
    return +parts[0]*100 + Number(((parts[1]||'')+'00').slice(0,2));
  }
  // The expression is built only from keypad presses. Keep arithmetic in cents.
  function calculator(initial=0) {
    let text=initial ? (initial/100).toFixed(2) : '';
    let replace=!!initial;
    function press(key) {
      const op=/^[+-]$/.test(key);
      if (key==='clear') text='';
      else if (key==='back') text=text.slice(0,-1);
      else if (op) {
        if (!text) return;
        text=text.replace(/[+.-]$/, '')+key;
      } else if (/^[0-9.]$/.test(key)) {
        if (replace) text='';
        const start=Math.max(text.lastIndexOf('+'),text.lastIndexOf('-'))+1;
        const term=text.slice(start);
        if (key==='.' && term.includes('.')) return;
        const next=key==='.' ? (term||'0')+'.' : (term==='0'?'':term)+key;
        if (!/^\d{1,8}(\.\d{0,2})?$/.test(next)) return '每项最多 8 位整数、2 位小数';
        text=text.slice(0,start)+next;
      }
      replace=false;
    }
    function read() {
      const parts=text.split(/([+-])/);
      let total=0;
      for (let i=0;i<parts.length;i+=2) {
        total+=(parts[i-1]==='-'?-1:1)*cents(parts[i].replace(/\.$/,''));
      }
      const error=/[+-]$/.test(text) ? '请补全算式或退格' :
        total<=0 ? '记账金额须大于 0 元' : !amountOK(total) ? '金额不能超过 99,999,999.99 元' : '';
      return {text,total,error};
    }
    return {press,read};
  }
  const empty = () => ({version:1,rows:[],budgets:{}});
  function parse(raw) {
    const b=JSON.parse(raw);
    if (!b || b.version!==1 || !Array.isArray(b.rows) || !b.budgets ||
        Array.isArray(b.budgets) || typeof b.budgets!=='object') throw Error('format');
    const out=empty();
    for (const m of Object.keys(b.budgets)) {
      if (!monthOK(m) || !amountOK(b.budgets[m])) throw Error('budget');
      out.budgets[m]=b.budgets[m];
    }
    const ids=new Set();
    for (const {date,kind,cat,amount,note,uid,auto} of b.rows) {
      if (!validDate(date) || !['in','out'].includes(kind) || !amountOK(amount)
        || typeof note!=='string' || note.length>100 || typeof cat!=='string'
        || !cat.trim() || cat.length>12) throw Error('row');
      const row={date,kind,cat,amount,note};
      if(uid!==undefined){
        if(typeof uid!=='string' || !/^[\w-]{1,64}$/.test(uid) || ids.has(uid)) throw Error('uid');
        row.uid=uid;
        ids.add(uid);
      }
      if(auto!==undefined){
        const {time,merchant,channel,bank,sources}=auto;
        if(!Number.isSafeInteger(time) || time<0 || time>7258118400000 ||
           ![merchant,channel,bank].every(s=>typeof s==='string' && s.length<=100) ||
           !Array.isArray(sources) || sources.length>8 ||
           !sources.every(s=>['wx','ali','boc','cmb','wxPage','aliPage','bocWx','cmbWx'].includes(s))) throw Error('source');
        row.auto={time,merchant,channel,bank,sources};
        if(auto.transfer===true)row.auto.transfer=true;
        if(['零钱通','零钱','余额宝','余额','花呗','信用卡','储蓄卡','借记卡','银行卡'].includes(auto.funding))row.auto.funding=auto.funding;
        if(auto.dayOnly===true)row.auto.dayOnly=true;
      }
      out.rows.push(row);
    }
    return out;
  }
  function stats(book,m) {
    let income=0, cost=0;
    const daily=Array(days(m)).fill(0), groups=new Map(), rows=[];
    book.rows.forEach((r,id)=>{
      if (!r.date.startsWith(m+'-')) return;
      rows.push({...r,id});
      if (r.kind==='in') income+=r.amount;
      else {
        cost+=r.amount;
        daily[Number(r.date.slice(8))-1]+=r.amount;
        groups.set(r.cat,(groups.get(r.cat)||0)+r.amount);
      }
    });
    rows.sort((a,b)=>b.date.localeCompare(a.date)||b.id-a.id);
    return {income,cost,rows,daily,groups:Array.from(groups).sort((a,b)=>b[1]-a[1])};
  }
  // Least-squares line on cumulative expenses for days 1..t, in cents.
  function forecast(daily,t,budget,price=0) {
    const n=daily.length, mid=(t+1)/2;
    let spent=0,sum=0,xy=0,xx=0;
    for (let x=1;x<=t;x++) {
      spent+=daily[x-1];
      sum+=spent;
      xy+=(x-mid)*spent;
      xx+=(x-mid)*(x-mid);
    }
    const avg=t ? Math.round(spent*n/t) : 0;
    const fit=t===n ? spent : t<=1 ? avg : Math.max(spent,Math.round(sum/t+xy/xx*(n-mid)));
    const remain=budget-spent-price;
    return {spent,avg:avg+price,fit:fit+price,remain,per:n===t?0:Math.max(0,Math.round(remain/(n-t)))};
  }
  function csv(b) {
    const cell=s=>'"'+(/^[\s]*[=+\-@]/.test(s)?"'":"")+s.replace(/"/g,'""')+'"';
    return '\ufeff日期,类型,类别,金额,备注\r\n'+b.rows.map(r=>
      [r.date,r.kind==='in'?'收入':'支出',cell(r.cat),(r.amount/100).toFixed(2),cell(r.note)].join(',')
    ).join('\r\n');
  }
  return {today,days,monthOK,validDate,shift,cents,amountOK,calculator,empty,parse,stats,forecast,csv};
})();
if (typeof module!=='undefined') module.exports=Book;

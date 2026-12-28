(() => {
  'use strict';
  const {S,t,esc,icon,act,go,back,render,toast,page,btn,row,card,section,chip,field,sheet,close,ask,art}=T;
  const tripName=()=>T.tripName();
  const sum=(xs,f=x=>x)=>xs.reduce((n,x,i)=>n+f(x,i),0);
  const yen=n=>n==null?t('待确认','未確定'):n<0?'−'+T.yen(-n):T.yen(n);
  const val=k=>document.getElementById('mn-'+k).value.trim();
  const num=k=>Number(val(k));
  function invalid(key,message){
    const el=document.getElementById('mn-'+key);
    if(!el.hasAttribute('aria-invalid')){
      const hint=document.createElement('small');
      hint.id=el.id+'-error';hint.className='mn-error';hint.role='alert';hint.textContent=message;
      el.after(hint);el.setAttribute('aria-invalid','true');el.setAttribute('aria-describedby',hint.id);
      el.addEventListener('input',()=>{hint.remove();el.removeAttribute('aria-invalid');el.removeAttribute('aria-describedby')},{once:true});
    }
    el.focus({preventScroll:true});el.scrollIntoView({block:'center'});
  }
  const input=(label,k,v='',type='number',hint='')=>field(label,'mn-'+k,v,type,hint);
  const select=(label,k,v,opts)=>`<label class="field mn-select"><span>${esc(label)}</span><select id="mn-${k}">${opts.map(([key,name])=>`<option value="${esc(key)}" ${String(key)===String(v)?'selected':''}>${esc(name)}</option>`).join('')}</select></label>`;
  const pair=(a,b)=>`<div class="mn-pair">${a}${b}</div>`;
  const tabs=parts=>`<div class="mn-tabs">${parts.join('')}</div>`;
  const group=parts=>`<div class="mn-group">${parts.join('')}</div>`;
  const action=(label,fn,i='')=>btn(label,fn,'btn primary',i);
  const link=(label,fn,i='')=>btn(label,fn,'link',i);
  const apply=(fn,label=t('保存','保存'))=>action(label,fn,'check');
  const note=s=>`<div class="mn-note">${esc(s)}</div>`;
  const warn=s=>`<div class="mn-warn">${icon('alert',17)}<span>${esc(s)}</span></div>`;
  const line=(l,v,strong=false)=>`<div class="mn-line ${strong?'mn-strong':''}"><span>${esc(l)}</span><b>${esc(v)}</b></div>`;
  const big=(l,v,detail='')=>`<div class="mn-big"><span>${esc(l)}</span><strong>${esc(v)}</strong>${detail?note(detail):''}</div>`;
  const empty=(label,actions='')=>`<div class="mn-empty"><div>${art('empty')}</div>${esc(label)}${actions}</div>`;
  const modes=['mine','paid','group'];
  const basis=(key,short=false)=>({
    mine:short?t('我承担','私の負担'):t('本人最终承担','自分の負担額'),
    paid:short?t('我实付','私の支払'):t('本人实际支付','自分の支払額'),
    group:short?t('全团','全員'):t('全团总额','全員の合計')
  })[key];
  const cats=()=>[t('住宿','宿泊'),t('餐饮','食事'),t('交通','交通'),t('购物','買い物'),t('门票','入場料'),t('其他','その他'),t('未分类','未分類')];
  const symbols=['hotel','food','train','shop','ticket','wallet','list'];
  const currencies={JPY:1,CNY:20.83,USD:150,THB:4.3,SGD:110,VND:null,IDR:0.0094,MYR:34,PHP:2.6};
  const unit=cc=>['JPY','VND'].includes(cc)?1:100;
  const minor=(n,cc)=>Math.round(n*unit(cc));
  const money=(n,cc)=>cc==='JPY'?yen(n):cc+' '+(n/unit(cc)).toLocaleString('en-US',{minimumFractionDigits:2*(unit(cc)>1)});
  const ccList=Object.keys(currencies).map(c=>[c,c]);
  const accounts=()=>[t('信用卡','クレジット'),t('现金','現金'),t('银行卡','銀行口座'),t('电子钱包','電子マネー')];
  const opts=xs=>xs.map((x,i)=>[i,x]);
  const shift=(date,n)=>new Date(Date.parse(date)+n*86400000).toISOString().slice(0,10);
  const when=d=>T.dateOf(d);
  const days=()=>Math.max(1,1+(Date.parse(S.trip.end)-Date.parse(S.trip.start))/86400000);
  const dayOptions=()=>Array.from({length:days()},(_,i)=>[i+1,'D'+(i+1)+' · '+when(i+1).slice(5)]);
  const today=()=>S.phase==='before'?when(-6):when(S.phase==='after'?days():Math.min(days(),3));
  const dayOf=date=>Math.round((Date.parse(date)-Date.parse(S.trip.start))/86400000)+1;
  const validDate=date=>date && ((!S.trip.ended&&S.phase!=='after')||(date>=S.trip.start&&date<=S.trip.end));
  const personal=i=>Array.from({length:Math.max(4,i+1)},(_,j)=>+(j===i));
  // Largest remainder in frozen participant order. All stored amounts are minor units.
  function divide(total,weights) {
    const all=sum(weights);
    if(!all)return weights.map(()=>0);
    const sign=Math.sign(total), exact=weights.map(w=>Math.abs(total)*w/all);
    const out=exact.map(Math.floor);
    exact.map((v,i)=>[i,v-out[i]]).sort((a,b)=>b[1]-a[1]).slice(0,Math.abs(total)-sum(out)).forEach(([i])=>out[i]++);
    return out.map(v=>sign*v);
  }
  const label=x=>Array.isArray(x.name)?t(...x.name):x.name;
  const alloc=(id,amount,final=false)=>({id,amount,final});
  function payment(id,name,base,cat,date,payer,weights,links=[],place='',day=0){
    return {id,name,base,cat,date,payer,links,place,day,cc:'JPY',raw:base,account:0,ac:'JPY',debit:base,rate:1,refunds:[],shares:divide(base,weights)};
  }
  function sample(kind='main'){
    const me=personal(0),both=[1,1,0,0];
    const hotel=payment('shared',['双人温泉旅馆','温泉旅館・2人'],40000,0,when(1),0,both,[],'hotel',1);
    hotel.fixed=true;
    const dinner=payment('dinner',['海鲜晚餐','海鮮ディナー'],10000,1,when(2),1,both,[],'sushi',2);
    const gift=payment('gift',['玻璃手工艺','ガラス工芸'],8000,3,when(3),0,me,[],'glass',3);
    gift.receipt=true;
    const history=payment('legacy',['春季合宿','春の合宿'],40000,0,'2026-04-03',0,both);
    history.refunds=[{raw:10000,base:10000,date:'2026-05-01',mode:'legacy',state:'done',ac:'JPY',debit:10000,account:0}];
    // The rail allowance excludes JR, the sample pass and its ¥400 supplement.
    const costs=[
      ['rail',['其他交通','その他の交通'],7800,2,4,''],
      ['food',['其他餐饮','その他の食事'],17000,1,6,''],
      ['shopping',['购物','買い物'],20000,3,3,'glass']
    ].map(([id,name,base,cat,day,place])=>({id,name,base,cat,day,fixed:false,place,cc:'JPY',raw:base,rate:1,payer:0,weights:me,claim:0}));
    const entries=[
      payment('plane',['往返机票','往復航空券'],30000,2,'2026-12-18',0,me,[alloc('flight',30000)]),
      payment('deposit',['札幌酒店 · 订金','札幌ホテル・内金'],10000,0,'2027-01-15',0,me,[alloc('hotel',10000)]),
      payment('pass',['运河游船 · 预付','運河クルーズ・前払い'],3000,4,'2027-01-22',0,me,[alloc('ticket',3000)])
    ];
    entries[1].receipt=true;
    const outside=[
      payment('together',['酒店与门票合付','宿泊・入場料の一括払い'],40000,0,when(1),0,me),
      payment('tail',['札幌酒店 · 尾款','札幌ホテル・残金'],35000,0,when(1),0,me),
      payment('cheese',['LeTAO 芝士蛋糕','ルタオ・チーズケーキ'],2380,1,when(3),0,me,[],'cake',3),
      payment('train',['JR 北海道','JR 北海道'],800,2,when(3),0,me,[],'otaru',3)
    ];
    outside[2].receipt=true;
    return {kind,entries:kind==='pair'?[hotel,dinner,gift]:kind==='empty'?[]:entries,
      costs:kind==='main'?costs:[],outside,history,hotel,
      limits:[50000,30000,55000,25000,10000,10000,0],names:[],memberIds:[],inactive:[],
      reserves:kind==='main'?[{title:['住宿尾款','宿泊の残金'],id:'hotel',date:when(1),amount:35000,used:0,account:0,fixed:true}]:[],
      next:1,focus:'',monthly:false};
  }
  function data(){
    if(S.moneyData)return S.moneyData;
    const separate=S.trip.sample===false;
    const m=sample(separate?'empty':'main');
    if(separate){
      m.kind='main';m.limits.fill(0);
      m.outside=[];
      // Other bundled scenes have explicit example receipts. Never infer a split from a total.
      const fixture={snow:[8200,[1,1]],past:[5600,[1]],bin:[12800,[1]]}[S.trip.id];
      if(fixture)m.entries.push(payment('existing',[S.trip.name,S.trip.localName],fixture[0],5,S.trip.start,0,fixture[1]));
      if(S.trip.reserve)m.reserves.push({title:[S.trip.name,S.trip.localName||S.trip.name],date:S.trip.start,account:0,amount:S.trip.reserve,used:0,id:'',fixed:false});
    }
    m.monthly=!(S.trip.excludeMonthly??S.trip.exclude??false);
    Object.assign(m.limits,S.trip.categories);
    return S.moneyData=m;
  }
  // Array positions are immutable on historical payments, even after removing or reordering members.
  function syncMembers(m){
    const list=m.kind==='pair'?(m.pairMembers??=[{id:'me',name:t('我','自分')},{id:'pair',name:'小林'}]):T.members();
    for(const {id,name} of list){
      let i=m.memberIds.indexOf(id);
      if(i<0)i=m.memberIds.push(id)-1;
      m.names[i]=name;
    }
    m.inactive=m.memberIds.flatMap((id,i)=>list.some(x=>x.id===id)?[]:[i]);
  }
  const person=i=>i===0?t('我','自分'):data().names[i]||t('同行人','同行者');
  const members=()=>data().names.map((_,i)=>[i,person(i)]).filter(([i])=>!data().inactive.includes(i));
  function setParty(change){
    const m=data(),list=members().map(([i,name])=>({id:m.memberIds[i],name}));
    const next=change(list);
    if(m.kind==='pair')m.pairMembers=next;
    else T.setMembers(next);
    done();
  }
  function addPerson(){
    sheet(t('添加同行人','同行者を追加'),input(t('称呼','名前'),'nick','','text'),apply(()=>{
      const name=val('nick');
      if(!name)return invalid('nick',t('请填写称呼','名前を入力してください'));
      setParty(list=>[...list,{id:'money-'+data().next++,name}]);
    }));
  }
  const find=id=>data().costs.find(c=>c.id===id);
  const entries=()=>data().entries.filter(p=>!p.deleted&&(!ordinary()||!p.payer||p.shares[0]));
  const get=id=>data().entries.find(p=>p.id===id);
  const ordinary=()=>!S.trip.enabled;
  const mode=()=>ordinary()?'paid':data().focus||S.budgetMode;
  const switcher=()=>ordinary()?'':tabs(modes.map(k=>chip(basis(k,true),mode()===k,()=>{data().focus=k===S.budgetMode?'':k;render()})))+
    (data().focus?link(t('恢复默认 · ','既定に戻す・')+basis(S.budgetMode),()=>{data().focus='';render()},'refresh'):'');
  const projection=(key,payer,total,mine)=>key==='paid'?(payer?0:total):key==='group'?total:mine;
  const project=(p,key=mode())=>{const a=replay(p);return projection(key,p.payer,a.net,a.base[0])};
  const balance=(p,i)=>p.payer===0?(replay(p).base[i]||0):p.payer===i?-replay(p).base[0]:0;
  const linked=id=>entries().flatMap(p=>p.links.filter(a=>a.id===id).map(a=>({p,a})));
  function remaining(c){
    if(c.archived)return 0;
    const ls=linked(c.id);
    return !c.cancelled&&ls.some(({a})=>a.final)?0:Math.max(c.claim||0,c.base-sum(ls,({a})=>a.amount));
  }
  const amountFor=(c,v,k)=>projection(k,c.payer,v,divide(v,c.weights)[0]);
  function stats(key=mode(),cat=null){
    const inside=x=>cat==null||cat===x.cat, actual=entries().filter(inside);
    const x=sum(actual,p=>project(p,key));
    let u=0,d=0,e=0,missing=[];
    for(const c of data().costs.filter(inside)){
      if(c.archived||ordinary())continue;
      const rem=remaining(c);
      if(c.review||c.base===null || (rem&&((key==='paid'&&c.payer===-1)||(key==='mine'&&!sum(c.weights))))){missing.push(c);continue}
      const claim=Math.min(c.claim,rem),left=amountFor(c,rem-claim,key);
      u+=amountFor(c,claim,key);
      if(c.fixed)d+=left;else e+=left;
    }
    const b=cat==null?S.trip.budget:data().limits[cat],total=x+u+d+e;
    return {b,x,d,e,u,total,missing,left:b?b-x:null,free:b&&!missing.length?b-x-d-u:null,extra:b&&!missing.length?b-total:null};
  }
  function sync(){
    const v=stats(ordinary()?'paid':S.budgetMode);
    S.spent=v.x; S.due=v.d; S.estimate=v.e;
    S.moneyUnbooked=v.u; S.trip.reserve=funds();
  }
  function done(message,leave=false){
    sync();close();if(leave)back();else render();
    if(message)toast(message);
  }
  function chooseSample(){
    const m=data();
    sheet(t('对照账单','明細の切り替え'),card(['main','pair'].map(k=>row(k==='main'?tripName():t('两人同行 · 互请与退款','2人旅・立て替えと返金'),k===(m.kind==='pair'?'pair':'main')?t('当前','表示中'):'',()=>{
      if((m.kind==='pair')===(k==='pair'))return close();
      m.savedBudget=S.trip.budget;m.savedMode=S.budgetMode;
      const other=m.other||sample(k);
      other.other=m; m.other=null; S.moneyData=other;
      S.trip.budget='savedBudget' in other?other.savedBudget:150000;S.budgetMode=other.savedMode||'mine';
      S.scenario='normal';done();
    },k==='pair'?'people':'hotel')).join('')));
  }
  // Automatic refunds are replayed in confirmation order. Pending rows reserve only the cap.
  function replay(p,refunds=p.refunds){
    const raw=[...p.shares],base=divide(p.base,raw),parts=[];
    let net=p.base,cap=p.raw,legacy=0,confirmed=0;
    for(const [idx,r] of refunds.entries()){
      if(r.state==='void')continue;
      if(r.state!=='expected')cap-=r.raw;
      if(r.state!=='done')continue;
      net-=r.base;confirmed+=r.raw;
      if(r.mode==='legacy'){legacy+=r.base;continue}
      const cuts=r.mode==='assign'?r.cuts:divide(r.raw,raw);
      if(sum(cuts)!==r.raw||cuts.some((v,i)=>v<0||v>raw[i]))return {error:idx};
      const yenCuts=divide(r.base,cuts);
      cuts.forEach((n,i)=>{raw[i]-=n;base[i]-=yenCuts[i]});
      parts.push({idx,cuts,yenCuts,r});
    }
    if(confirmed===p.raw){raw.fill(0);base.fill(0);base[p.payer]=net;legacy=0}
    return {net,cap,raw,base,legacy,parts,confirmed};
  }
  function breakdown(v){
    return line(t('已花','支出済み'),yen(v.x))+line(t('已付未入账','支払済み・未記帳'),yen(v.u))+
      line(t('确定待付','支払予定'),yen(v.d))+line(t('其他预计','その他の見積もり'),yen(v.e))+
      line(v.missing.length?t('已知合计','判明分の合計'):t('预计总额','総額の見込み'),yen(v.total),true)+
      v.missing.map(c=>row(label(c),money(c.raw,c.cc),()=>showCost(c),'alert',c.review?t('已解除，待核对','紐付け解除・要確認'):c.base==null?t('缺汇率','レート未設定'):t('付款或分摊待定','支払者または分担が未定'))).join('');
  }
  const formatted=(v,b)=>!b?t('未设预算','予算なし'):yen(v);
  function meter(v){
    const max=Math.max(v.b,v.total,1);
    return `<div aria-hidden="true" class="mn-meter">${[v.x,v.u,v.d,v.e].map(n=>`<i style="width:${100*Math.max(0,n)/max}%"></i>`).join('')}</div>`;
  }
  function showTotals(){
    const v=stats();
    sheet(basis(mode()),card(breakdown(v))+card(line(t('预算','予算'),formatted(v.b,v.b))+line(t('扣除已花后','支出後の残り'),formatted(v.left,v.b))+line(t('可自由支配','自由に使える額'),formatted(v.free,v.b))+line(t('按计划还能安排','計画後の余裕'),formatted(v.extra,v.b),true)),action(t('设置预算','予算を設定'),()=>go('budget'),'edit'));
  }
  function daily(v){
    const day=Math.min(3,days()),n=days()-day+1;
    const variable=entries().filter(p=>!p.fixed&&!p.links.some(a=>find(a.id)?.fixed));
    const spend=d=>sum(variable.filter(p=>p.date===when(d)),p=>project(p));
    const old=sum(Array.from({length:day-1},(_,i)=>spend(i+1)));
    const avg=day===1?0:old/(day-1);
    const extra=sum(data().costs.filter(c=>c.fixed),c=>{
      const dayPayments=linked(c.id).filter(x=>x.p.date===when(day));
      const already=sum(linked(c.id).filter(x=>x.p.date!==when(day)),x=>x.a.amount);
      const covered=c.createdToday?0:Math.max(0,c.base-already);
      const paid=sum(dayPayments,({p,a})=>Math.round(project(p)*a.amount/p.base));
      return Math.max(0,paid+amountFor(c,remaining(c),mode())-amountFor(c,covered,mode()));
    });
    const current=spend(day)+extra;
    const busy=sum(entries().filter(p=>p.date===when(day)),p=>project(p));
    const free=v.free==null?null:v.free+current;
    const quota=free==null?null:Math.ceil(free/n);
    const trend=day===1||!old?v.total:Math.round(v.x+v.d+v.u-spend(day)+Math.max(spend(day),avg)+(n-1)*avg);
    return {current,busy,n,quota,day,avg,trend,now:quota==null?null:quota-current};
  }
  function trendPanel(v){
    const a=daily(v);
    sheet(t('今日额度与趋势','今日の予算と見通し'),card(big(t('今日还可花','今日使える額'),formatted(a.now,v.b),'D'+a.day+' · '+basis(mode()))+
      line(t('剩余天数（含今天）','今日を含む残り日数'),String(a.n))+line(t('日初自由额度','朝の自由枠'),formatted(a.quota,v.b))+
      line(t('今日自由消费','今日の自由支出'),yen(a.current))+line(t('今日全部支出','今日の総支出'),yen(a.busy)))+
      section(t('全程预测','旅行全体の見込み'),card(line(t('完整日均值','昨日までの平均'),a.avg?yen(Math.round(a.avg)):'—')+
      line(t('按当前计划','現在の計画'),yen(v.total))+line(a.avg?t('按当前速度','現在のペース'):t('日常消费不足，沿用计划','支出データ不足・計画を使用'),yen(a.trend),true)+meter({...v,x:a.trend,d:0,e:0,u:0,total:a.trend}))));
  }

  function headline(v){
    const main=S.phase==='after'?v.left:v.free;
    const top=big(!v.b?t('已花','支出済み'):S.phase==='after'?t('旅行结余','旅の残額'):t('旅行还能花','自由に使える額'),v.b?yen(main):yen(v.x));
    const details=[[t('已花','支出済み'),v.x],[t('确定待付','支払予定'),v.d],[t('其他预计','見積もり'),v.e]];
    const nums=`<span class="mn-figures">${details.map(([k,n])=>`<span>${k}<b>${esc(yen(n))}</b></span>`).join('')}</span>`;
    const limit=`<span class="mn-limit">${esc(v.b?t('总预算 ','予算 ')+yen(v.b):t('未设预算','予算なし'))}</span>`;
    const ring=`<svg class="mn-ring" viewBox="0 0 100 100" aria-hidden="true"><circle cx="50" cy="50" r="42"/><circle cx="50" cy="50" r="42" pathLength="100" stroke-dasharray="${Math.min(100,100*v.x/(v.b||v.total||1))} 100"/><path d="M43 9h14M50 2v14"/></svg>`;
    const motif=S.theme==='objects'?`<span class="mn-pocket">${art('bag')}</span>`:S.theme==='journal'?`<span class="mn-stamp">${art('stamp')}</span>`:`<span class="mn-chart">${ring}<b>${Math.round(100*v.x/(v.b||v.total||1))}%</b></span>`;
    const lead=`<span class="mn-lead"><span>${top}${limit}</span>${motif}</span>`;
    return `<button class="mn-hero" ${act(showTotals)}>${lead}${S.theme==='journal'?nums+meter(v):meter(v)+nums}
      ${v.u?line(t('已付未入账','支払済み・未記帳'),yen(v.u)):''}
      ${line(v.b?t('按计划还能安排','計画後の余裕'):t('预计总额','総額の見込み'),v.b?yen(v.extra):yen(v.total),true)}</button>`;
  }
  const addButtons=()=>pair(action(S.phase==='after'?t('补记一笔','追加記録'):t('记入本活动','旅に記録'),()=>go('entry'),'add'),
    btn(t('朋友付的','友人が支払った'),()=>go('friendPay'),'btn','people'));
  function itemRow(p,value=project(p),extra=''){
    return row(label(p),yen(value),()=>go('mnBill',{bill:p.id}),p.id==='plane'?'plane':symbols[p.cat],extra||[person(p.payer)+t('付','が支払い'),cats()[p.cat],p.cc!=='JPY'?money(p.raw,p.cc):'',p.refunds.some(r=>r.state!=='void')?t('含退款','返金あり'):''].filter(Boolean).join(' · '));
  }
  function byDate(items){
    const groups={};
    items.forEach(item=>(groups[item.date]??=[]).push(item));
    return Object.keys(groups).sort().reverse().map(d=>`<div class="mn-day">${esc(d)}<b>${esc(yen(sum(groups[d],x=>x.value)))}</b></div>`+card(groups[d].map(x=>itemRow(x.p,x.value,x.note)).join(''))).join('')||empty(t('暂无流水','明細はまだありません'));
  }
  function previewRows(){
    return byDate(entries().sort((a,b)=>b.date.localeCompare(a.date)).slice(0,4).map(p=>({date:p.date,p,value:project(p)})));
  }
  function problem(){
    if(!['loading','error'].includes(S.scenario))return '';
    return card(empty(S.scenario==='error'?t('无法读取本地明细','端末の明細を読み込めません'):t('正在汇总费用…','集計中…'),action(t('重新读取','再読み込み'),()=>{S.scenario='normal';render()} ,'refresh')));
  }
  page('money',()=>{
    const m=data(),v=stats(),a=daily(v);
    const needsRelease=m.reserves.filter(f=>!f.closed&&f.amount>f.used&&find(f.id)?.cancelled);
    const todayBlock=S.phase==='during'?card(row(t('今日还可花','今日使える額'),formatted(a.now,v.b),()=>trendPanel(v),'sun',t('已花 ','支出 ')+yen(a.busy)+' · '+t('预测总额 ','総額見込み ')+yen(a.trend))):'';
    const fields=[
      ['mnPlan',t('费用计划','費用計画'),yen(v.total),'calendar'],
      ['budget',t('分类预算','予算と内訳'),basis(S.budgetMode,true),'chart'],
      ['split',t('朋友往来','立て替え'),yen(sum(entries(),p=>p.payer?-replay(p).base[0]:sum(replay(p).base.slice(1)))),'people'],
      ['reserve',t('资金预留','取り置き'),yen(funds()),'wallet'],
      ['costMap',t('消费地图','支出マップ'),'','map'],
      ['link',t('关联已有消费','明細を紐付け'),'','swap']
    ];
    const shortcuts=`<div class="mn-tools">${fields.map(([id,text,v,i],j)=>`<button ${act(()=>go(id))}><span>${icon(i,21)}</span><b>${esc(text)}</b>${v?`<small>${esc(v)}</small>`:icon('right',16)}</button>`).join('')}</div>`;
    const vacant=S.scenario==='empty';
    const restore=()=>{S.scenario='normal';render()};
    return {title:t('费用','費用'),tab:'money',body:problem()||(vacant?empty(t('还没有旅行费用','旅費の記録はありません'),action(t('记一笔','支出を記録'),()=>{S.scenario='normal';go('entry')},'add')+btn(t('显示示例账单','サンプルを表示'),restore,'link demo-only')):
      switcher()+headline(v)+(v.missing.length?warn(t('有未定项目，点开核对','未確定の項目があります')):'')+todayBlock+
      needsRelease.map(f=>row(t('订单已取消 · 核对预留','予約取消済み・取り置きを確認'),yen(f.amount-f.used),()=>go('reserve',{cost:f.id}),'alert')).join('')+
      addButtons()+section(t('费用管理','費用の管理'),shortcuts,btn(t('对照示例','サンプル'),chooseSample,'link demo-only','swap'))+
      section(t('最近流水','最近の明細'),previewRows(),link(t('查看全部','すべて見る'),()=>go('ledger'),'list')))};
  });
  function compare(){
    sheet(t('三种预算口径','集計方法の比較'),modes.map(k=>{
      const v=stats(k);return card(line(basis(k),yen(v.x),true)+meter(v)+line(t('已花后余额','支出後の残り'),formatted(v.left,v.b))+line(t('按计划剩余','計画後の余裕'),formatted(v.extra,v.b)));
    }).join(''),btn(t('切换示例账单','サンプルを切り替え'),chooseSample,'link demo-only','swap'));
  }
  function budgetEdit(){
    const m=data(),old=stats(S.budgetMode);
    sheet(t('设置预算','予算設定'),input(t('活动上限 · JPY','予算上限・JPY'),'limit',S.trip.budget||'','number',t('不设上限','上限なし'))+
      select(t('默认口径','集計方法'),'basis',S.budgetMode,modes.map(k=>[k,basis(k)]))+
      select(t('月预算','月間予算'),'monthly',+m.monthly,opts([t('不计入月预算','月間予算に含めない'),t('计入月预算','月間予算に含める')])),
      action(t('对照变更','変更を確認'),()=>{
        const b=num('limit')||null,k=val('basis'),monthly=!!num('monthly'),next=stats(k);
        if(b<0)return invalid('limit',t('上限不能为负','上限は負にできません'));
        sheet(t('确认预算','予算を確認'),card(line(basis(S.budgetMode),yen(old.x))+line(basis(k),yen(next.x),true)+
          line(t('预算','予算'),formatted(old.b,old.b)+' → '+formatted(b,b))+
          line(t('已花后余额','支出後の残り'),formatted(old.left,old.b)+' → '+formatted(b-next.x,b))+
          line(t('月预算计入支出','月間予算の対象額'),yen(monthly?stats('paid').x:0))),
          apply(()=>{S.trip.budget=b;S.budgetMode=k;m.focus='';m.monthly=monthly;if(m.kind!=='pair')S.trip.excludeMonthly=!monthly;done(t('预算已更新','予算を変更しました'))}));
      }));
  }
  function category(i){
    const v=stats(mode(),i);
    sheet(cats()[i],card(breakdown(v))+input(t('分类上限 · JPY','カテゴリ予算・JPY'),'cat',v.b||'')+
      entries().filter(p=>p.cat===i).map(p=>itemRow(p)).join('')+data().costs.filter(c=>c.cat===i&&remaining(c)).map(c=>costRow(c)).join(''),
      apply(()=>{if(num('cat')<0)return invalid('cat',t('请输入正数','正の数を入力してください'));data().limits[i]=num('cat');if(data().kind!=='pair')(S.trip.categories??={})[i]=num('cat');done()}));
  }
  page('budget',()=>{
    const v=stats();
    return {title:t('预算与分析','予算と分析'),actions:link(t('设置','設定'),budgetEdit,'edit'),
      body:switcher()+card(big(t('扣除已花后','支出後の残り'),formatted(v.left,v.b),basis(mode())+' · '+formatted(v.b,v.b))+meter(v)+
      row(t('三种口径对照','集計方法の比較'),'',compare,'swap'))+
      section(t('分类预算','カテゴリ予算'),card(cats().map((name,i)=>{
        const c=stats(mode(),i);
        return `<div class="mn-cat">${row(name,yen(c.x),()=>category(i),symbols[i],t('上限 ','上限 ')+formatted(c.b,c.b)+' · '+t('预计 ','見込み ')+yen(c.total))}${meter(c)}</div>`;
      }).join('')))+section(t('本人付款账户','自分の支払元'),card(accounts().map((a,i)=>line(a,yen(sum(entries().filter(p=>p.account===i),p=>project(p,'paid'))))).join(''))),
      foot:action(t('调整预算与口径','予算と集計方法を変更'),budgetEdit)};
  });
  const orderId=id=>id==='ticket'?'gate':id;
  const costId=id=>id==='gate'?'ticket':id;
  const nodeCost=id=>id==='n-cake'?'cake':'node:'+id;
  const orderFor=id=>data().kind==='pair'?null:id==='pass'?S.bookingData?.pass:S.bookingData?.orders.find(o=>o.id===orderId(id));
  const costOf=id=>find(({gate:'ticket',stay:'hotel',air:'flight',plane:'flight',train:'jr'})[id]||id);
  const bookingCost=q=>costOf(q.cost||q.booking)||(q.node&&find(nodeCost(q.node)));
  const nightsFor=c=>Array.from({length:c.nightCount},(_,i)=>shift(c.date,i));
  // Sources own the current quote. Payment allocations, review flags and manual slices
  // stay on their stable cost key. Re-rendering never creates a payment or releases funds.
  function projectJourney(m,db){
    const prior=new Map(m.costs.map(c=>[c.id,c])),live=new Map();
    function put(id,fields){
      const c=prior.get(id)||{id,claim:0,cc:'JPY',rate:1,payer:0,weights:personal(0)};
      if(c.date!==fields.date||c.nightCount!==fields.nightCount||c.base!==fields.base)delete c.nights;
      Object.assign(c,{derived:true,archived:false},fields);
      live.set(id,c);
    }
    const orders=[...db.orders,...(db.pass?[db.pass]:[])];
    for(const o of orders){
      const id=costId(o.id),cancelled=o.status==='cancel'||!!o.void;
      const cc=o.currency||'JPY',rate=currencies[cc],amount=+o.total*(o.unit==='each'?o.size:1);
      const linkedBase=sum(linked(id),x=>x.a.amount);
      const paid=Math.max(linkedBase,Math.round((+o.paid||0)*rate));
      if(o.status==='intent'&&!paid)continue;
      if(o.status==='pending'&&!amount&&!paid)continue;
      const raw=minor(cancelled?+o.charged||0:amount,cc);
      const base=rate==null||(!cancelled&&o.total==='')?null:Math.round(raw*rate/unit(cc));
      const claim=Math.max(0,paid-linkedBase),day=dayOf(o.date);
      const name=T.bookTitle(o),nightCount=o.type==='stay'?dayOf(o.end)-day:0;
      const sample=S.trip.sample!==false;
      const payer=o.payer==='unknown'?-1:m.memberIds.indexOf(o.payer||'me');
      const weights=o.split==='unknown'?m.names.map(()=>0):o.split==='even'&&o.memberIds?.length?
        m.memberIds.map(key=>+o.memberIds.includes(key)):personal(0);
      // In the reference itinerary JR, the meal and pass are part of the variable allowance.
      const flexible=sample&&['jr','sushi','pass'].includes(id);
      put(id,{booking:o.id,name:nightCount?name+' · '+nightCount+t(' 晚','泊'):name,
        raw,base,cc,rate,day,date:o.date,nightCount,place:id==='flight'?'':o.place||'',
        cat:({stay:0,transport:2,pass:2,meal:1,gate:4})[o.type]??5,
        icon:o.legs?.[0]?.mode==='plane'?'plane':'',payer,weights,claim,cancelled,
        fixed:cancelled||(!flexible&&o.status!=='pending')});
      if(o.type==='pass'&&!cancelled){
        const extra=sum(o.uses||[],u=>+u.extra||0);
        if(extra)put('extra:'+id,{name:name+t(' · 补差','・追加料金'),cat:2,day,place:'',fixed:false,raw:extra,base:extra});
      }
    }
    for(const day of T.dayList()){
      let prev;
      for(const n of S.days[day]||[]){
        if(n.status==='skipped')continue;
        const name=n.title||T.name(n.placeId)||t('自由安排','自由時間');
        const covered=n.booking||n.stayId||n.anchor||(!n.released&&S.trip.sample!==false&&['n-sapporo','n-sushi','n-otaru','n-checkin','n-hotel'].includes(n.id));
        if(!covered&&+n.cost>0){
          const cat=({food:1,shop:3,train:2,hotel:0})[S.places[n.placeId]?.icon]??4;
          put(nodeCost(n.id),{name,cat,day,node:n.id,place:n.placeId||'',raw:+n.cost,base:+n.cost,fixed:false});
        }
        const route=n.manual;
        if(prev&&route?.from===prev.id&&!route.bookingId&&+route.fare>0){
          put('leg:'+prev.id+':'+n.id,{name:route.summary||T.name(prev.placeId)+' → '+name,cat:2,day,
            leg:n.id,place:n.placeId||'',raw:+route.fare,base:+route.fare,fixed:false});
        }
        if(n.placeId)prev=n;
      }
    }
    const keep=new Set(m.entries.flatMap(p=>p.links.map(a=>a.id)));
    for(const c of prior.values()){
      if(!c.derived)live.set(c.id,c);
      else if(!live.has(c.id)&&(keep.has(c.id)||c.review)){
        c.archived=true;c.claim=0;
        live.set(c.id,c);
      }
    }
    m.costs=[...live.values()];
  }
  T.syncJourney=()=>{
    const m=data();
    syncMembers(m);
    if(!ordinary()&&m.kind!=='pair')projectJourney(m,T.bookDB());
    sync();
  };
  T.moneySummary=(key=S.budgetMode)=>stats(key);
  T.clearTripCosts=()=>{
    let m=data();
    if(m.kind==='pair'){S.moneyData=m=m.other;S.trip.budget=m.savedBudget}
    delete m.other;
    m.entries=m.entries.filter(p=>!p.payer||p.shares[0]);
    for(const p of [...m.entries,...m.outside]){
      p.links=[];delete p.visit;p.day=0;
      for(const r of p.refunds)delete r.target;
    }
    for(const f of m.reserves)f.id='';
    m.costs=[];m.kind='main';m.focus='';
    S.spent=stats('paid').x;S.moneyUnbooked=S.due=S.estimate=0;
  };
  const reserveFor=c=>data().reserves.find(f=>f.id===c?.id&&!f.closed);
  const titleFor=f=>Array.isArray(f.title)?t(...f.title):f.title;
  const funds=()=>S.phase==='after'?0:sum(data().reserves,f=>f.closed?0:f.amount-f.used);
  function costRow(c){
    const paid=sum(linked(c.id),x=>x.a.amount),rest=remaining(c);
    const status=c.archived?t('原安排已移出','元の予定は削除済み'):c.awaiting?t('待关联','紐付け待ち'):c.cancelled?t('已取消','キャンセル済み'):c.review?t('待核对','要確認'):c.base==null?t('缺汇率','レート未設定'):!rest?t('已结清','精算済み'):c.claim?t('已付未入账','未記帳'):c.fixed?t('确定待付','支払予定'):t('预计','見積もり');
    return row(label(c)+(c.each?' · '+person(c.payer):''),c.base==null?money(c.raw,c.cc):yen(c.base),()=>showCost(c),c.icon||symbols[c.cat],
      [status,paid?t('已付 ','支払済み ')+yen(paid):'',paid&&rest?t('余 ','残り ')+yen(rest):''].filter(Boolean).join(' · '));
  }
  page('mnPlan',()=>{
    const v=stats(),m=data();
    return {title:t('费用计划','費用計画'),actions:link(t('预订','予約'),()=>go('bookings'),'ticket'),
      body:switcher()+card(breakdown(v))+
      [true,false].map(f=>section(f?t('订单与待付','予約と支払予定'):t('可调估算','見積もり'),card(m.costs.filter(c=>c.fixed===f).map(costRow).join('')||note(t('暂无项目','項目なし'))))).join('')+
      section(t('未分配流水','未配分の明細'),card(entries().filter(p=>freePart(p)>0).map(p=>itemRow(p,freePart(p))).join('')||note(t('已全部分配','配分済み')))),
      foot:action(t('新增费用','費用を追加'),()=>quote(),'add')};
  });
  function showCost(c){
    const ls=linked(c.id),rest=remaining(c),fund=reserveFor(c),book=orderFor(c.id);
    const order=!!book;
    const settle=()=>go(c.payer>0?'friendPay':'entry',{cost:c.id,booking:order?orderId(c.id):'',id:c.place});
    const markPaid=amount=>{
      c.claim=amount;
      if(book&&c.rate)book.paid=minor((sum(ls,x=>x.a.amount)+amount)/c.rate,c.cc)/unit(c.cc);
      done();showCost(c);
    };
    const claim=()=>ask(t('标记已付未入账','支払済みとして記録'),t('从待付转为已付未入账，仍需核对原流水。','支払予定から未記帳に移します。明細との照合が必要です。')+yen(rest),t('确认已付','支払済み'),()=>markPaid(rest));
    const amount=money(c.raw,c.cc);
    const netPaid=sum(ls,({p})=>sum(slices(p,'group').filter(s=>s.c===c),x=>x.value));
    const pending=c.cancelled?Math.max(0,netPaid+c.claim-c.base):0;
    sheet(label(c),big(c.cancelled?t('取消费','キャンセル料'):c.fixed?t('订单总额','予約総額'):t('原估算','当初の見積もり'),amount,
      [cats()[c.cat],c.payer===-1?t('付款人待定','支払者未定'):person(c.payer)+t('付','が支払い'),c.each?t('各付各的','個別会計'):''].filter(Boolean).join(' · '))+
      (c.cc!=='JPY'?line(t('参考汇率','参考レート')+' · '+(c.rateDate||today()),c.rate?'1 '+c.cc+' = '+c.rate+' JPY':t('待补','未設定')):'')+
      card(line(t('已付原款','支払済み'),yen(sum(ls,x=>x.a.amount)))+line(t('已付未入账','未記帳'),yen(c.claim))+
        line(c.fixed?t('确定待付','支払予定'):t('剩余估算','見積もり残額'),c.base==null?'—':yen(rest-c.claim),true))+
      (pending?row(t('待核退款','返金要確認'),yen(pending),()=>go('refund',{booking:c.id}),'history'):'')+
      (c.cancelled&&fund&&fund.amount>fund.used?row(t('核对并释放预留','取り置きを確認・解除'),yen(fund.amount-fund.used),()=>go('reserve',{cost:c.id}),'alert'):'')+
      ls.map(({p,a})=>row(label(p),yen(a.amount),()=>go('mnBill',{bill:p.id}), 'wallet',p.date+' · '+person(p.payer)+(a.reason?' · '+a.reason:''))).join('')+
      (c.awaiting?warn(t('原流水已移出，请重新关联。','元の明細が移動しました。再度紐付けてください。')):'')+
      (c.review?warn(t('已解除原款关联，重新确认后再计入预测。','紐付けを解除しました。再確認後に見込みに反映します。'))+
        row(t('重新分配原款','元の明細を再配分'),yen(freePart(get(c.review))),()=>distribute(get(c.review),c),'swap')+
        link(t('作为独立待付','別の支払予定として扱う'),()=>{delete c.review;markPaid(0)}):'')+
      (c.claim?warn(t('已付款，请勿重复支付','支払済みです。二重払いにご注意ください'))+link(t('撤销已付标记','支払済みを取り消す'),()=>markPaid(0)):'')+
      (rest?row(t('关联已有消费','既存の明細と紐付け'),'',()=>go('link',{cost:c.id}),'swap'):'')+
      (rest&&c.fixed&&!c.claim?row(t('已付，尚未记账','支払済み・未記帳'),'',claim,'check'):'')+
      (rest&&c.fixed&&!c.cancelled?row(t('资金预留','取り置き'),fund?yen(fund.amount-fund.used):'',()=>go('reserve',{cost:c.id}),'wallet'):'')+
      (c.nightCount&&c.base&&!c.cancelled?row(t('按晚分配','宿泊日別に配分'),c.nightCount+t(' 晚','泊'),()=>nightEdit(c),'calendar'):'')+
      (order?row(t('打开预订','予約を開く'),'',()=>go(book.type==='pass'?'pass':'booking',{id:orderId(c.id)}),'ticket'):'')+
      (c.place?row(T.name(c.place),'',()=>go('place',{id:c.place}),'pin'):'')+
      (!c.derived&&!ls.length&&!c.claim?row(t('编辑估算与分摊','見積もりと分担を編集'),'',()=>quote(c),'edit'):'')+
      (c.fixed&&!c.cancelled&&!c.archived?row(t('现场加收','現地での追加料金'),'',()=>quote(null,c),'add'):''),
      rest?action(c.claim?t('补记付款','支払いを追記'):t('记录付款','支払いを記録'),settle,'wallet'):btn(t('返回','戻る'),close));
  }
  function nightEdit(c){
    const dates=nightsFor(c),weights=c.nights||divide(c.base,dates.map(()=>1));
    sheet(t('按晚分配','宿泊日別に配分'),line(t('总额','合計'),yen(c.base))+weights.map((n,i)=>input(dates[i],'night'+i,n)).join(''),
      apply(()=>{const ns=weights.map((_,i)=>num('night'+i));if(sum(ns)!==c.base||ns.some(x=>x<0))return invalid('night'+Math.max(0,ns.findIndex(x=>x<0)),t('请核对各晚合计','宿泊費の合計をご確認ください'));c.nights=ns;done()}));
  }
  function quote(c=null,parent=null){
    const m=data();
    const participants=members();
    sheet(c?t('编辑费用','費用を編集'):t('新增费用','費用を追加'),input(t('项目','項目'),'name',c?label(c):parent?label(parent)+t(' · 加收','・追加料金'):'','text')+
      pair(input(t('金额','金額'),'amount',c?c.raw/unit(c.cc):8000),select(t('币种','通貨'),'currency',c?.cc||'JPY',ccList))+
      input(t('手动汇率 · JPY / 1','手動レート・JPY / 1'),'rate',c?.cc&&c.cc!=='JPY'?c.rate||'':'','number',t('默认使用参考汇率','参考レートを使用'))+
      pair(select(t('类型','種類'),'kind',+(c?.fixed??!!parent),opts([t('估算','見積もり'),t('确定待付','支払予定')])),select(t('分类','カテゴリ'),'category',c?.cat??parent?.cat??4,opts(cats())))+
      select(t('使用日','利用日'),'day',c?.day||parent?.day||S.day,dayOptions())+
      select(t('参与人','参加者'),'people',c?.weights.filter(Boolean).length>1?'both':'0',[...participants,...(participants.length>1?[['both',participants.map(x=>x[1]).join(' + ')]]:[]),['unknown',t('待定','未定')]])+
      pair(select(t('计价','料金'),'per',0,opts([t('总价','総額'),t('人均','1人分')])),select(t('付款人','支払者'),'payer',c?.payer??0,[...participants,[-2,t('各付各的','個別会計')],[-1,t('待定','未定')]])),
      apply(()=>{
        const name=val('name'),cc=val('currency'),who=val('people'),payer=num('payer');
        const weights=who==='both'?m.names.map((_,i)=>+!m.inactive.includes(i)):who==='unknown'?[0,0,0,0]:personal(+who);
        const rate=cc==='JPY'?1:num('rate')||currencies[cc];
        const raw=minor(num('amount'),cc)*(num('per')?sum(weights):1);
        if(!name)return invalid('name',t('请填写项目名','項目名を入力してください'));
        if(num('amount')<=0)return invalid('amount',t('请输入大于零的金额','0より大きい金額を入力してください'));
        if(rate<0)return invalid('rate',t('请核对汇率','レートを確認してください'));
        if(!sum(weights)&&(payer===-2||num('per')))return invalid('people',t('请选择参与人','参加者を選択してください'));
        const amounts=payer===-2?divide(raw,weights):[raw];
        const costs=amounts.map((n,i)=>({id:'c'+m.next++,name,cat:num('category'),fixed:!!num('kind'),day:num('day'),
          createdToday:c?.createdToday??(S.phase==='during'),cc,raw:n,base:rate?Math.round(n/unit(cc)*rate):null,rate,rateDate:today(),claim:0,payer:payer===-2?i:payer,
          weights:payer===-2?personal(i):weights,each:payer===-2,place:c?.place||parent?.place||''})).filter(x=>x.raw);
        if(c){costs[0].id=c.id;m.costs.splice(m.costs.indexOf(c),1,...costs)}else m.costs.push(...costs);
        done(t('费用计划已更新','費用計画を更新しました'));
      }));
  }

  function manageFund(f,c){
    const m=data(),def=f?.id||c?.id||'';
    const eligible=m.costs.filter(x=>x.fixed&&remaining(x)>0&&x.payer===0&&(!reserveFor(x)||x.id===def));
    sheet(f?t('调整预留','取り置きを変更'):t('新增预留','取り置きを追加'),
      input(t('用途','用途'),'title',f?titleFor(f):c?label(c):'','text')+
      input(t('预留总额 · JPY','取り置き総額・JPY'),'amount',f?.amount??(c?remaining(c):''))+
      input(t('使用日期','利用日'),'date',f?.date||when(c?.day||1),'date')+
      select(t('账户','口座'),'account',f?.account??0,opts(accounts()))+
      select(t('关联待付','支払予定'),'cost',def,[['',t('不关联','なし')],...eligible.map(x=>[x.id,label(x)])])+
      select(t('已有固定支出','登録済みの固定費'),'fixed',+(f?.fixed||false),opts([t('不关联','なし'),t('住宿尾款 · ¥35,000','宿泊の残金・¥35,000')])),
      action(t('预览','確認'),()=>{
        const amount=num('amount'),title=val('title'),date=val('date'),id=val('cost'),account=num('account'),fixed=!!num('fixed');
        if(!date||!title||amount<=0||amount<(f?.used||0))return invalid(!title?'title':!date?'date':'amount',t('请核对用途、日期和已用金额','用途・日付・使用済み金額を確認してください'));
        if((id&&date.slice(0,7)!==when(find(id).day).slice(0,7))||(fixed&&id!=='hotel'&&!(f?.fixed&&!id)))return invalid(fixed&&id!=='hotel'?'fixed':'date',t('请核对待付项目和月份','支払予定と対象月を確認してください'));
        const next={title,date,id,account,fixed,amount,used:f?.used||0};
        sheet(title,card(line(t('剩余预留','取り置き残高'),yen(next.amount-next.used))+line(t('固定待付','固定費'),yen(fixed?35000:0))+
          line(t('合并占用','重複を除いた額'),yen(Math.max(amount,fixed?35000:0)-next.used),true)),apply(()=>{
          if(f)Object.assign(f,next);else m.reserves.push(next);done(t('已保存预留','保存しました'));
        }));
      }));
  }
  page('reserve',()=>{
    const m=data(),c=bookingCost(S.params),ended=S.phase==='after'||S.trip.ended;
    return {title:t('资金预留','取り置き'),body:card(big(t('尚可使用','利用できる額'),yen(funds()),tripName()))+
      [...m.reserves].sort((a,b)=>+(b.id===c?.id)-+(a.id===c?.id)).map(f=>section(titleFor(f),card(line(f.date,accounts()[f.account])+line(t('已用 / 预留','使用済み / 取り置き'),yen(f.used)+' / '+yen(f.amount))+
      meter({x:f.used,b:f.amount,total:f.amount,u:0,d:0,e:0})+
      (find(f.id)?row(label(find(f.id)),yen(remaining(find(f.id))),()=>showCost(find(f.id)),'calendar'):'')+
      (find(f.id)?.cancelled&&!f.closed?warn(t('订单已取消，请核对并释放未用预留。','予約取消済みです。未使用の取り置きを確認し、解除してください。')):'')+
      (f.fixed?line(t('固定支出已合并','固定費と合算済み'),yen(Math.max(35000,f.amount)-f.used)):'')+
      (f.closed||ended?note(t('已释放','解除済み')):pair(btn(t('调整','変更'),()=>manageFund(f),'btn','edit'),btn(t('释放','解除'),()=>ask(t('释放预留','取り置きを解除'),yen(f.amount-f.used)+t(' 将释放，订单和固定支出仍保留。',' を解除します。予約・固定費は残ります。'),t('确认释放','解除する'),()=>{f.closed=true;done()},true),'btn','minus')))))).join('')+
      (!ended?section(t('可关联的待付','取り置きできる支払い'),card(m.costs.filter(x=>x.fixed&&remaining(x)&&!reserveFor(x)&&x.payer===0).map(x=>row(label(x),yen(remaining(x)),()=>manageFund(null,x),'add')).join('')||note(t('暂无待付','支払予定なし')))):''),
      foot:ended?'':action(t('新增预留','取り置きを追加'),()=>manageFund(null,c),'add')};
  });
  function goBill(p){go('mnBill',{bill:p.id})}
  function receipt(p,editable=false){
    const cake=p.place==='cake'||p.id==='cheese',first=Math.round(p.raw*.8);
    const items=cake?[[t('双层芝士蛋糕','ドゥーブルフロマージュ'),first],[t('红茶','紅茶'),p.raw-first]]:p.cat===3?[[t('玻璃杯','グラス'),first],[t('礼盒','ギフト包装'),p.raw-first]]:[[cats()[p.cat],p.raw]];
    sheet(t('小票原件','レシート'),`<div class="mn-receipt">${icon('file',27)}<h3>${esc(label(p))}</h3>${esc(p.date)}<hr>${items.map(([l,n])=>line(l,money(n,p.cc))).join('')}<hr>${line(t('合计','合計'),money(p.raw,p.cc),true)}<div></div></div>`+
      (p.received?card(items.map(([l,n])=>line(l,money(n,p.cc))).join('')):''),
      editable||!p.received?action(t('领取商品明细','商品明細を受け取る'),()=>{p.received=true;p.receipt=true;close();render();toast(t('已带入商品明细','商品明細を取り込みました'))},'download'):btn(t('关闭','閉じる'),close));
  }
  function bindDraft(root,d,rerender=[]){
    root.querySelectorAll('[id^="mn-"]').forEach(el=>{
      const key=el.id.slice(3);
      el.oninput=()=>{
          d[key]=el.value;
          if(key!=='amount'&&key!=='rate')return;
          const base=Math.round(+d.amount*(d.cc==='JPY'?1:+d.rate));
          const estimate=root.querySelector('.mn-entry .mn-line b');
          if(estimate)estimate.textContent=d.rate?yen(base):t('请补汇率','レートを入力');
          const reason=root.querySelector('.mn-reason');
          if(reason)reason.hidden=base===remaining(find(d.cost));
          root.querySelectorAll('[data-mn-share]').forEach(node=>{
            node.querySelector('b').textContent=money(perHead(d,+node.dataset.mnShare),d.cc);
          });
        };
      el.onchange=()=>{
        d[key]=el.value;
        if(key==='cc'){d.rate=currencies[d.cc]??'';d.debit=''}
        if(key==='ac')d.debit='';
        if(key==='cost'&&find(d.cost)){
          const c=find(d.cost);d.name=label(c);d.cat=c.cat;d.amount=originalLeft(c);d.cc=c.cc;d.rate=c.rate||'';d.place=c.place;d.day=c.day;d.fund=1;
        }
        if(rerender.includes(key))render();
      };
    });
  }
  const originalLeft=c=>c.base?minor(remaining(c)/c.rate,c.cc)/unit(c.cc):c.raw/unit(c.cc);
  function placeField(key,selected){
    const ids=new Set(T.tripPlaceIds());
    // A historical payment or an explicit search result need not be a current stop.
    if(selected)ids.add(selected);
    return select(t('地点','スポット'),key,selected,[['',t('无具体地点','場所なし')],...[...ids].map(id=>[id,T.name(id)])]);
  }
  function findPlace(d){
    sheet(t('搜索地点','スポット検索'),input(t('地点名称','スポット名'),'query','','search')+
      '<div id="mn-results" aria-live="polite"></div>');
    const query=document.getElementById('mn-query'),results=document.getElementById('mn-results');
    query.oninput=()=>{
      const text=query.value.trim().toLowerCase();
      if(!text){results.replaceChildren();return}
      const matches=Object.values(S.places).filter(p=>[p.zh,p.ja].some(name=>name?.toLowerCase().includes(text)));
      results.innerHTML=matches.length?card(matches.map(p=>row(T.name(p.id),'',()=>{
        d.place=p.id;delete d.ignored;close();render();
      },p.icon,S.placesData?.details[p.id]?.address)).join('')):note(t('未找到地点','該当するスポットはありません'));
    };
    query.focus();
  }
  function formSeed(friend){
    const q=S.params,order=orderFor(q.booking),node=Object.values(S.days).flat().find(n=>n.id===q.node);
    const id=q.id||node?.placeId||order?.place||'';
    const c=bookingCost(q)||(!q.node&&!ordinary()&&data().costs.find(x=>id&&x.place===id&&remaining(x)&&!x.cancelled));
    const day=c?.day??q.day??S.day;
    const cc=c?.cc||q.currency||order?.currency||'JPY';
    const payer=friend?(members().find(([i])=>i&&i===c?.payer)||members().find(([i])=>i))[0]:0;
    const d={name:q.title||(c?label(c):order?.title||T.name(id)||''),amount:c?originalLeft(c):q.amount||order?.total||node?.cost||(friend?10000:''),
      cc,ac:'JPY',rate:c?.rate??currencies[cc]??'',debit:'',cat:c?.cat??(['cake','sushi'].includes(id)||friend?1:id==='hotel'?0:3),
      day,date:q.booking||c?.fixed?c?.date||when(day):q.id||q.node?when(day):S.trip.ended?S.trip.end:today(),account:0,method:0,payer,
      cost:c?.id||'',place:id||c?.place||'',split:0,receipt:false,settle:1,reason:'',note:'',fund:1,
      target:q.global&&(!S.activityData?.defaultId||S.activityData.defaultId!==S.trip.id)?'daily':'here'};
    d.people=data().names.map((_,i)=>!data().inactive.includes(i)&&(c&&sum(c.weights)?!!c.weights[i]:i===0||friend&&i===payer));
    return d;
  }
  const perHead=(d,i)=>d.people[i]&&minor(+d.amount,d.cc)?divide(minor(+d.amount,d.cc),d.people.map(Number))[i]:0;
  function splitBox(d){
    const custom=+d.split;
    return group(members().map(([i,n])=>chip(n,d.people[i],()=>{d.people[i]=!d.people[i];render()})))+
      select(t('分摊方式','分担方法'),'split',d.split,opts([t('均分','均等'),t('指定金额','金額指定'),t('按比例','比率指定')]))+
      members().filter(([i])=>d.people[i]).map(([i,n])=>custom?input(n+' · '+(custom===2?'%':d.cc),'share'+i,d['share'+i]??(custom===2?100/d.people.filter(Boolean).length:perHead(d,i)/unit(d.cc))):`<div data-mn-share="${i}">${line(n,money(perHead(d,i),d.cc))}</div>`).join('');
  }
  function entryView(friend){
    if(friend&&members().length<2)return {title:t('朋友付的','友人の支払い'),body:empty(t('还没有同行人','同行者がいません')),foot:action(t('添加同行人','同行者を追加'),addPerson,'add')};
    const q=S.params,m=data(),d=q.mnDraft??=formSeed(friend),c=find(d.cost),fund=reserveFor(c),base=Math.round(+d.amount*(d.cc==='JPY'?1:+d.rate));
    const foreign=d.cc!=='JPY',remove=d.target==='daily',active=d.people.filter(Boolean).length;
    const amountBox=`<div class="mn-entry">${pair(input(t('付款金额','支払額'),'amount',d.amount,'number','0'),select(t('币种','通貨'),'cc',d.cc,ccList))}${foreign?input('1 '+d.cc+' → JPY','rate',d.rate)+line(t('参考折算','参考額')+' · '+d.date,d.rate?yen(base):t('请补汇率','レートを入力')):''}</div>`;
    const searchPlace=link(t('搜索地点','スポット検索'),()=>findPlace(d),'search');
    const costOpts=[['',t('不关联项目','紐付けなし')],...m.costs.filter(x=>remaining(x)>0||x.id===d.cost).map(x=>[x.id,label(x)+(x.each?' · '+person(x.payer):'')])];
    const matches=Object.entries(S.days).flatMap(([day,nodes])=>nodes.filter(n=>n.placeId&&n.placeId===d.place&&when(+day)===d.date).map(n=>({...n,day:+day})));
    const suggestion=q.global&&!d.ignored&&matches.length?card(matches.map(n=>row(t('关联今日行程','今日の予定に紐付け'),n.time,()=>{
      const visit=m.costs.find(x=>x.place===n.placeId&&x.day===n.day&&remaining(x));
      Object.assign(d,{target:'here',cost:visit?.id||'',day:n.day,ignored:true,visit:n.id});
      render();
    },'pin',T.name(n.placeId))).join('')+link(t('忽略','スキップ'),()=>{d.ignored=true;render()},'close')):'';
    const details=input(t('商户或用途','店名・用途'),'name',d.name,'text')+pair(select(t('分类','カテゴリ'),'cat',d.cat,opts(cats())),input(t('付款日','支払日'),'date',d.date,'date'));
    const mine=pair(select(t('付款账户','支払元'),'account',d.account,opts(accounts())),select(t('方式','支払方法'),'method',d.method,opts([t('一次付清','一括'),t('分期','分割'),t('扫码','コード決済')])))+
      select(t('账户币种','口座通貨'),'ac',d.ac,ccList)+
      (d.ac!=='JPY'||foreign?input(t('实际扣款','引落額')+' · '+d.ac,'debit',d.debit,'number',t('按汇率折算','レート換算')):'');
    const related=select(t('关联项目','費用項目'),'cost',d.cost,costOpts)+
      pair(q.global?'':placeField('place',d.place),select(t('使用日','利用日'),'day',d.day,[[0,t('未分配','未配分')],...(c?.date&&(c.day<1||c.day>days())?[[c.day,c.date]]:[]),...dayOptions()]))+
      (c?line(t('剩余金额','残額'),yen(remaining(c)))+select(t('付款进度','支払い状況'),'settle',d.settle,opts([t('部分付款','一部支払い'),t('本次结清','今回で完了')]))+
        `<div class="mn-reason" ${base===remaining(c)?'hidden':''}>${input(t('差额原因','差額の理由'),'reason',d.reason,'text',t('如现场变价','例・現地で価格変更'))}</div>`:'')+
      (fund&&!friend&&S.phase!=='after'?select(t('使用预留','取り置きの使用'),'fund',d.fund,opts([t('不使用','使わない'),titleFor(fund)+' · '+yen(fund.amount-fund.used)])):'');
    const receiptBtn=()=>sheet(t('添加小票','レシートを追加'),card([['camera',t('拍照','撮影')],['image',t('从相册选择','写真から選択')],['cloud',t('领取小票明细','商品明細を取得')]].map(([ic,l])=>row(l,'',()=>{
      if(ic==='camera'&&S.scenario==='denied'||ic==='cloud'&&['offline','quota','error'].includes(S.scenario))return sheet(l,warn(t('暂时不可用，可改选本机图片。','現在は利用できません。端末の写真を選べます。')),btn(t('返回','戻る'),receiptBtn));
      d.receipt=true;close();render();
      if(ic==='cloud')receiptDraft();
    },ic)).join('')));
    const receiptDraft=()=>{const sampleBill={...d,raw:minor(+d.amount,d.cc),get received(){return d.received},set received(v){d.received=v}};receipt(sampleBill,true)};
    return {title:friend?t('朋友付的','友人の支払い'):t('记一笔','支出を記録'),
      body:(friend?select(t('付款人','支払者'),'payer',d.payer,members().filter(([i])=>i)):'')+amountBox+
      section(t('付款信息','支払い情報'),details+(friend?'':mine))+
      (q.global?select(t('归属','記録先'),'target',d.target,[['daily',t('日常','日常')],['here',tripName()]])+placeField('place',d.place)+searchPlace+suggestion:'')+
      (remove?'':(ordinary()?'':section(tripName(),related,q.global?'':searchPlace))+section(t('参与分摊','負担する人'),splitBox(d),friend?link(t('仅付款人自费','本人のみ'),()=>{d.people=m.names.map((_,i)=>i===+d.payer);d.split=0;render()}):''))+
      section(t('凭证与备注','レシート・メモ'),card(row(d.receipt?t('查看小票','レシートを表示'):t('添加小票','レシートを追加'),d.received?t('明细已带入','明細取得済み'):'',d.receipt?receiptDraft:receiptBtn,'camera'))+
      input(t('备注','メモ'),'note',d.note,'text')),
      mount:root=>bindDraft(root,d,['cc','ac','cost','split','target','payer',...(q.global?['place','date']:[])]),
      foot:action(t('核对付款','支払いを確認'),()=>{
        const raw=minor(num('amount'),d.cc),rate=foreign?num('rate'):1;
        if(raw<=0)return invalid('amount',t('请输入大于零的金额','0より大きい金額を入力してください'));
        if(rate<=0)return invalid('rate',t('请填写有效汇率','有効なレートを入力してください'));
        if(!val('name'))return invalid('name',t('请填写商户或用途','店名か用途を入力してください'));
        if(!validDate(val('date')))return invalid('date',t('请核对付款日','支払日を確認してください'));
        let weights=remove?personal(0):d.people.map((on,i)=>on?(+d.split?num('share'+i):1):0);
        if(!remove&&(!active||weights.some(v=>v<0)||(+d.split===2&&Math.abs(sum(weights)-100)>.0001)||(+d.split===1&&minor(sum(weights),d.cc)!==raw)))return invalid('split',t('请核对参与人和分摊合计','参加者と分担の合計を確認してください'));
        const jpy=!friend&&d.ac==='JPY'&&+d.debit?Math.round(+d.debit):Math.round(raw/unit(d.cc)*rate),payer=+d.payer;
        const debit=friend?raw:minor(+d.debit||(d.ac===d.cc?num('amount'):jpy/currencies[d.ac]),d.ac);
        if(!(debit>0&&Number.isFinite(debit)))return invalid('debit',t('请填写实际扣款','引落額を入力してください'));
        const p=payment('p'+m.next,val('name'),jpy,+d.cat,d.date,payer,weights,[],d.place,+d.day);
        Object.assign(p,{cc:d.cc,rate,raw,shares:divide(raw,weights),account:+d.account,method:+d.method,ac:friend?d.cc:d.ac,debit,receipt:d.receipt,received:d.received,note:d.note,visit:d.visit||q.node});
        if(c&&!remove)p.links.push({...alloc(c.id,jpy,!!+d.settle),reason:d.reason});
        const use=fund&&!friend&&!remove&&+d.fund&&S.phase!=='after'?Math.min(fund.amount-fund.used,jpy):0;
        sheet(t('确认记录','記録を確認'),card(big(label(p),money(raw,d.cc),p.date+' · '+(remove?t('日常','日常'):tripName()))+
          (p.place?line(t('地点','スポット'),T.name(p.place)):'')+
          line(t('付款人','支払者'),person(payer))+(friend?note(t('不动用本人账户','自分の口座には反映されません')):line(accounts()[p.account],money(debit,p.ac)))+
          line(t('账本折算','円換算'),yen(jpy),true)+p.shares.map((n,i)=>n?line(person(i),money(n,d.cc)):'').join('')+
          (c&&!remove?line(label(c),+d.settle?t('结清','精算済み'):t('部分付款','一部支払い')):'')+(use?line(t('核销预留','取り置きを使用'),yen(use)):'')+
          (c&&c.claim?warn(t('正在补记已付款项，请核对是否重复。','支払済みの記録です。重複がないかご確認ください。')):'')),
          apply(()=>{m.next++;if(remove)m.outside.unshift(p);else{m.entries.push(p);if(use)fund.used+=use;reconcile(p)}done(t('记录已保存','記録を保存しました'),true)},t('确认记账','記録する')));
      },'check')};
  }
  page('entry',()=>entryView(false));
  page('friendPay',()=>entryView(true));
  function reconcile(p){
    for(const a of p.links){
      const c=find(a.id);delete c.review;delete c.awaiting;c.claim=Math.max(0,c.claim-a.amount);
      const o=orderFor(c.id);
      if(o&&c.rate){
        o.linked=minor(sum(linked(a.id),x=>x.a.amount)/c.rate,c.cc)/unit(c.cc);o.paid=o.linked+c.claim/c.rate;
      }
    }
  }

  const freePart=p=>p.base-sum(p.links,a=>a.amount);
  function clearReview(p){
    for(const c of data().costs)if(c.review===p.id){
      delete c.review;c.awaiting=true;
    }
  }
  function unbind(p,a){
    const c=find(a.id);
    ask(t('解除关联','紐付けを解除'),label(c)+' · '+yen(a.amount)+t(' 将转为未分配。保留原流水与退款，不自动恢复预留。',' を未配分に戻します。明細と返金は残り、取り置きは復元されません。'),t('解除','解除'),()=>{
      p.links.splice(p.links.indexOf(a),1);c.review=p.id;
      const o=orderFor(c.id);if(o&&c.rate)o.linked=minor(sum(linked(c.id),x=>x.a.amount)/c.rate,c.cc)/unit(c.cc);
      done(t('已解除，请核对付款','解除しました。支払いを確認してください'));
    },true);
  }
  function distribute(p,c){
    const m=data(),outside=m.outside.includes(p),amount=freePart(p);
    const candidates=m.costs.filter(x=>(remaining(x)||x===c)&&!p.links.some(a=>a.id===x.id)).sort((a,b)=>Number(b===c)-Number(a===c));
    let left=amount;
    const preset=candidates.map(x=>{
      const n=x===c||p.id==='together'&&['ticket','hotel'].includes(x.id)?Math.min(left,remaining(x)):0;
      left-=n;return n;
    });
    if(!candidates.length||amount<=0)return sheet(label(p),card(line(t('可分配','配分可能'),yen(amount))+p.links.map(a=>row(label(find(a.id)),yen(a.amount),()=>unbind(p,a),'minus',t('解除关联','紐付けを解除'))).join('')));
    sheet(t('分配到项目','項目に配分'),card(line(label(p),yen(p.base))+line(t('可分配','配分可能'),yen(amount),true))+
      candidates.map((x,i)=>input(label(x)+' · '+yen(remaining(x)),'allocation'+i,preset[i]||'','number','0')).join('')+
      select(t('差额处理','差額の扱い'),'finish',0,opts([t('保留未付部分','残額を残す'),t('本次结清','今回で完了')])),
      action(t('预览分配','配分を確認'),()=>{
        const ls=candidates.map((x,i)=>alloc(x.id,num('allocation'+i),!!num('finish'))).filter(a=>a.amount);
        const total=sum(ls,a=>a.amount);
        if(!total||total>amount||ls.some(a=>a.amount<0))return invalid('allocation0',t('分配合计需在可用原款内','配分可能額の範囲で入力してください'));
        if(outside&&!validDate(p.date))return toast(t('已结束活动仅可转入期间内支出','終了後は期間内の支出のみ追加できます'));
        const f=ls.map(a=>reserveFor(find(a.id))).find(f=>f&&f.amount>f.used);
        const use=f&&S.phase!=='after'&&!p.payer?Math.min(ls.find(a=>a.id===f.id).amount,f.amount-f.used):0;
        sheet(t('确认关联','紐付けを確認'),(outside?warn(t('整笔从日常转入本活动，保留原分类和付款日。','日常から明細全体を移します。カテゴリと支払日は変わりません。')):'')+
          card(line(label(p),yen(p.base))+line(t('分类','カテゴリ'),cats()[p.cat])+line(t('月预算支出变化','月間予算の変化'),yen(outside&&!m.monthly?-p.base:0))+
          ls.map(a=>line(label(find(a.id)),yen(a.amount))).join('')+line(t('未分配','未配分'),yen(amount-total),true))+
          (use?select(t('使用资金预留','取り置きを使用'),'use',1,opts([t('不使用','使用しない'),titleFor(f)+' · '+yen(use)])):''),
          apply(()=>{
            if(outside){m.outside.splice(m.outside.indexOf(p),1);m.entries.push(p)}
            if(use&&num('use'))f.used+=use;
            p.links.push(...ls);reconcile(p);done(t('关联已保存','紐付けました'),true);
          },t('确认关联','紐付ける')));
      }));
  }
  page('link',()=>{
    const m=data(),q=S.params,c=bookingCost(q)||costOf(q.id)||m.costs.find(x=>q.id&&x.place===q.id)||find('hotel')||m.costs[0];
    const pick=p=>row(label(p),yen(freePart(p)),()=>distribute(p,c),p.id==='plane'?'plane':symbols[p.cat],p.date+' · '+cats()[p.cat]);
    return {title:t('关联已有消费','既存の明細と紐付け'),body:(c?card(row(label(c),yen(remaining(c)),()=>sheet(t('选择项目','項目を選択'),card(m.costs.map(x=>row(label(x),yen(remaining(x)),()=>{q.cost=x.id;close();render()},symbols[x.cat])).join(''))),'swap',t('分配目标','配分先'))):empty(t('请先添加费用项目','費用項目を追加してください')))+
      (c?section(t('本活动','このシーン'),card(entries().filter(p=>freePart(p)>0).map(pick).join('')||note(t('没有未分配的流水','未配分の明細はありません'))))+
      section(t('日常账本','日常の家計簿'),card(m.outside.map(pick).join('')||note(t('没有其他流水','他の明細はありません'))))+
      section(t('已关联','紐付け済み'),card(linked(c.id).map(({p,a})=>row(label(p),yen(a.amount),()=>goBill(p),'wallet',p.date)).join('')||note(t('暂无','なし')))):''),
      foot:c?action(t('找不到，补记付款','支払いを追加'),()=>go('entry',{cost:c.id}),'add'):action(t('添加项目','項目を追加'),()=>quote(),'add')};
  });
  // Allocate each payment once. A targeted refund stays with its original project.
  function slices(p,k=mode()){
    const cells=p.links.map(a=>({...a,c:find(a.id)}));
    if(freePart(p)||!cells.length)cells.push({id:'',amount:freePart(p)});
    const original=projection(k,p.payer,p.base,divide(p.base,p.shares)[0]);
    const values=divide(original,cells.map(a=>a.amount));
    for(const {r,yenCuts} of replay(p).parts){
      const amount=projection(k,p.payer,r.base,yenCuts[0]),idx=cells.findIndex(a=>a.id===r.target);
      if(idx>=0)values[idx]-=amount;
      else divide(amount,values.map(v=>Math.max(0,v))).forEach((n,i)=>values[i]-=n);
    }
    values[0]+=project(p,k)-sum(values);
    return cells.map((a,i)=>({p,value:values[i],day:a.c?.day??p.day,place:a.c?.place||p.place,c:a.c}));
  }
  function serviceDays(){
    const totals=new Map();
    return entries().flatMap(p=>slices(p).flatMap(s=>{
      let split=[s.value];
      if(s.c?.nightCount&&!s.c.cancelled){
        const weights=s.c.nights||nightsFor(s.c).map(()=>1),previous=totals.get(s.c.id)||0;
        const prior=divide(previous,weights);
        totals.set(s.c.id,previous+s.value);
        split=divide(previous+s.value,weights).map((n,i)=>n-prior[i]);
      }
      return split.map((value,i)=>({...s,value,day:s.c?.date?dayOf(s.c.date)+i:s.day?s.day+i:0,
        date:s.c?.date?shift(s.c.date,i):s.day?when(s.day+i):t('未分配日','日付未設定')}));
    }));
  }
  function ledgerBody(){
    const q=S.params,m=data(),kind=q.mnLedger||'paid';
    let items=kind==='use'?serviceDays():entries().flatMap(p=>{
      const rs=p.refunds.filter(r=>r.state==='done');
      if(kind==='net')return [{p,date:p.date,value:project(p)}];
      const original=projection(mode(),p.payer,p.base,divide(p.base,p.shares)[0]);
      let delta=original-project(p);
      return [{p,date:p.date,value:original},...rs.map((r,i)=>{
        const part=replay(p).parts.find(a=>a.r===r),n=i===rs.length-1?delta:projection(mode(),p.payer,r.base,part?.yenCuts[0]||0);delta-=n;
        return {p,date:r.date,value:-n,note:t('退款到账','返金受領')+' · '+money(r.raw,p.cc)};
      })];
    });
    if(q.id&&S.places[q.id])items=items.filter(x=>slices(x.p).some(s=>s.place===q.id));
    const trash=m.entries.filter(p=>p.deleted);
    return switcher()+tabs(['paid','use','net'].map((x,i)=>chip([t('付款日','支払日'),t('使用日','利用日'),t('净支出','純支出')][i],kind===x,()=>{q.mnLedger=x;render()})))+
      (S.places[q.id]?link(T.name(q.id),()=>{delete q.id;render()},'close'):'')+
      card(line(basis(mode()),yen(sum(items,x=>x.value))))+byDate(items)+
      section(t('退款与核对','返金と確認'),card(row(t('历史退款复核','過去の返金を確認'),label(m.history),()=>go('refund',{history:true}),'history')+
      '<div class="demo-only">'+row(t('两人分摊示例','2人で分担した例'),yen(m.hotel.base),()=>go('refund',{example:true}),'people')+'</div>'))+
      (trash.length?section(t('已删除','削除済み'),card(trash.map(p=>row(label(p),t('恢复','復元'),()=>ask(t('恢复原流水','明細を復元'),t('恢复分摊、退款及原项目分配。','分担・返金と項目への配分を復元します。'),t('恢复','復元'),()=>{p.deleted=false;reconcile(p);done()}),'history')).join(''))):'');
  }
  page('ledger',()=>{
    const p=get(S.params.entry||S.params.id);
    if(p)return billView(p);
    return {title:t('活动流水','シーンの明細'),actions:link(t('关联','紐付け'),()=>go('link'),'swap'),body:ledgerBody(),foot:addButtons()};
  });
  function editBill(p){
    const old=project(p),locked=p.refunds.length>0||p.links.length>1;
    sheet(t('编辑流水','明細を編集'),input(t('商户或用途','店名・用途'),'billName',label(p),'text')+
      (locked?note(t('已分配多项或有退款记录，保留原金额。','複数項目への配分または返金があるため、元の金額を維持します。')):input(t('金额','金額')+' · '+p.cc,'billAmount',p.raw/unit(p.cc)))+
      select(t('分类','カテゴリ'),'billCat',p.cat,opts(cats()))+input(t('付款日期','支払日'),'billDate',p.date,'date')+
      placeField('billPlace',p.place)+
      input(t('备注','メモ'),'billNote',p.note||'','text'),
      action(t('核对变更','変更を確認'),()=>{
        const name=val('billName'),cat=num('billCat'),date=val('billDate'),note=val('billNote');
        const raw=locked?p.raw:minor(num('billAmount'),p.cc);
        if(!name||raw<=0||(date!==p.date&&!validDate(date)))return invalid(!name?'billName':raw<=0?'billAmount':'billDate',t('请核对名称、金额和日期','名前・金額・日付を確認してください'));
        const next={...p,name,cat,date,note,place:val('billPlace'),raw,base:Math.round(p.base*raw/p.raw),debit:Math.round(p.debit*raw/p.raw),shares:divide(raw,p.shares)};
        if(p.links.length===1&&raw!==p.raw)next.links=[{...p.links[0],amount:Math.min(next.base,p.links[0].amount===p.base?next.base:p.links[0].amount)}];
        sheet(t('确认变更','変更の確認'),card(line(name,cats()[cat])+line(p.date,date)+line(basis(mode()),yen(old)+' → '+yen(project(next)),true)+
          (p.place!==next.place?line(t('地点','スポット'),T.name(next.place)||t('无具体地点','場所なし')):'')+
          next.links.map(a=>line(label(find(a.id)),yen(a.amount))).join('')),apply(()=>{Object.assign(p,next);reconcile(p);done()}));
      }));
  }
  function moveBill(p){
    const m=data(),a=replay(p);
    if(p.shares.slice(1).some(Boolean))return sheet(t('需先核对分摊','分担を確認してください'),warn(t('此款含同行人份额。转出前需先处理往来。','同行者の負担があります。移動前に立て替えの確認が必要です。')),btn(t('查看往来','立て替えを見る'),()=>go('split')));
    sheet(t('移回日常','日常に移す'),warn(t('将原款和退款一同移出本活动，可从日常账本重新关联。','明細と返金を日常に移します。日常の明細から再度紐付けられます。'))+
      card(line(t('活动净支出变化','シーンの支出変化'),yen(-a.net))+line(t('月预算支出变化','月間予算の変化'),yen(m.monthly?0:a.net))),
      btn(t('确认转出','移動する'),()=>{clearReview(p);m.entries.splice(m.entries.indexOf(p),1);m.outside.push(p);done(t('已移回日常','日常に移動しました'),true)},'btn danger'));
  }
  function billView(p){
    const a=replay(p);
    return {title:t('原流水','明細の詳細'),actions:btn(t('删除','削除'),()=>ask(t('删除这笔流水','明細を削除'),t('将同时移除相关退款、分摊和项目分配。可在已删除中恢复。','関連する返金・分担・配分も削除されます。削除済みから復元できます。'),t('删除','削除'),()=>{clearReview(p);p.deleted=true;done(t('已移至回收站','削除しました'),true)},true),'link danger','trash'),
      body:card(big(label(p),money(p.raw,p.cc),p.date+' · '+cats()[p.cat])+
        line(t('付款人','支払者'),person(p.payer))+(p.payer?'':line(accounts()[p.account],money(p.debit,p.ac)))+
        (p.cc!=='JPY'?line('1 '+p.cc,p.rate+' JPY'):'')+line(t('原款折算','円換算'),yen(p.base))+line(t('净支出','純支出'),yen(a.net),true)+
        (p.note?note(p.note):'')+row(t('编辑流水','明細を編集'),'',()=>editBill(p),'edit')+
        (!p.payer&&!p.links.length?row(t('移回日常','日常に移す'),'',()=>moveBill(p),'swap'):'')+(p.receipt?row(t('小票与商品','レシート・商品'),p.received?t('明细已领取','明細取得済み'):'',()=>receipt(p),'file'):'')+
        (p.place?row(T.name(p.place),'',()=>go('place',{id:p.place}),'map'):''))+
      section(t('最终承担','最終負担'),card(a.base.map((v,i)=>p.shares[i]?line(person(i),yen(v)):'').join('')+
        (a.legacy?warn(t('历史待核 ','未確認の返金 ')+yen(-a.legacy)):'')+
        row(t('退款记录','返金履歴'),yen(p.base-a.net),()=>go('refund',{bill:p.id}),'history')))+
      section(t('费用分配','項目への配分'),card(p.links.map(l=>row(label(find(l.id)),yen(l.amount),()=>showCost(find(l.id)),'calendar')+link(t('解除关联','紐付けを解除'),()=>unbind(p,l),'minus')).join('')+
        line(t('未分配原款','未配分の原額'),yen(freePart(p)))),freePart(p)?link(t('分配','配分'),()=>distribute(p),'add'):''),
      foot:action(t('办理退款','返金を記録'),()=>go('refund',{bill:p.id}),'swap')};
  }
  page('mnBill',()=>billView(get(S.params.bill)||entries()[0]||data().hotel));
  function personView(i){
    const m=data(),list=entries().filter(p=>p.payer===i||p.shares[i]);
    const paid=sum(list,p=>p.payer===i?replay(p).net:0),share=sum(list,p=>replay(p).base[i]||0);
    sheet(person(i),card(line(t('实际支付','支払額'),yen(paid))+line(t('最终承担','負担額'),yen(share))+
      (i?line(t('与我的互请差额','私との立替差額'),yen(sum(list,p=>balance(p,i))),true):''))+
      list.map(p=>itemRow(p,replay(p).base[i],person(p.payer)+t('付 ','が支払い ')+yen(replay(p).net))).join(''),
      !i?'':m.inactive.includes(i)?btn(t('重新加入','再参加'),()=>{setParty(list=>[...list,{id:m.memberIds[i],name:person(i)}])}):
      btn(t('移出同行人','同行者から外す'),()=>ask(t('移出同行人','同行者から外す'),t('保留历史消费、互请和退款。','過去の支出・立て替え・返金は残ります。'),t('移出','外す'),()=>{setParty(list=>list.filter(x=>x.id!==m.memberIds[i]))},true),'btn danger'));
  }
  page('split',()=>{
    const m=data(),list=entries(),groupTotal=stats('group').x;
    const ids=m.names.map((_,i)=>i).filter(i=>!m.inactive.includes(i)||list.some(p=>p.payer===i||p.shares[i]));
    const groupCount=ids.length;
    const info=i=>row(person(i),yen(sum(list,p=>replay(p).base[i]||0)),()=>personView(i),'user',t('实付 ','支払額 ')+yen(sum(list,p=>p.payer===i?replay(p).net:0)));
    return {title:t('分摊与往来','分担と立て替え'),actions:link(t('添加','追加'),addPerson,'add'),
      body:card(big(t('全团已记录','記録済みの総額'),yen(groupTotal),t('人均 ','1人あたり ')+yen(Math.round(groupTotal/groupCount)))+
      (list.every(p=>!p.payer&&!p.shares.slice(1).some(Boolean))?note(t('仅有本人记录','自分の記録のみ')):'')+
      line(t('我替朋友付','私が立て替えた額'),yen(sum(list,p=>p.payer?0:sum(replay(p).base.slice(1)))))+
      line(t('朋友替我付','立て替えてもらった額'),yen(sum(list,p=>p.payer?replay(p).base[0]:0)))+
      line(t('互请差额','立替差額'),yen(sum(list,p=>sum(ids,i=>i?balance(p,i):0))),true))+
      section(t('每人承担','各自の負担額'),card(ids.filter(i=>!m.inactive.includes(i)).map(info).join('')))+
      section(t('已移出同行人','過去の同行者'),card(m.inactive.map(info).join('')||note(t('暂无','なし'))))+
      section(t('互请明细','立て替え明細'),card(list.filter(p=>p.payer||p.shares.slice(1).some(Boolean)).map(p=>itemRow(p,replay(p).base[0])).join('')||note(t('暂无往来','立て替えなし')))),
      foot:addButtons()};
  });

  const refundLabel=r=>r.state==='void'?t('已撤回','取消済み'):r.state==='pending'?t('待到账','入金待ち'):r.state==='expected'?t('预计退款','返金予定'):r.mode==='legacy'?t('历史待核','過去・未確認'):r.mode==='assign'?t('指定受益人','金額指定'):t('按剩余承担','残額で按分');
  const portions=(p,amounts)=>amounts.map((n,i)=>p.shares[i]?line(person(i),money(n,p.cc)):'').join('');
  function previewRefund(p,next,index,onSave){
    const prior=replay(p),a=replay(p,next),r=next[index];
    if(a.error!=null)return sheet(t('分配冲突','配分の競合'),warn(t('以下指定金额超过可退份额，请先调整该笔。','指定額が残りの負担額を超えます。先に該当の配分を変更してください。'))+line(next[a.error].date,money(next[a.error].raw,p.cc)),btn(t('返回','戻る'),close));
    if(a.cap<0)return toast(t('累计退款超过原款（含待到账）','入金待ちを含めると元の金額を超えます'));
    const draft=r.state!=='done'&&r.state!=='void',change=r.state==='void',legacy=p.refunds[index]?.mode==='legacy';
    const forecast=draft?replay(p,[...next.filter((_,i)=>i!==index),{...r,state:'done'}]):a;
    if(forecast.error!=null)return toast(t('分配超过个人剩余承担','残りの負担額を超えています'));
    const part=draft?forecast.parts.at(-1):a.parts.find(x=>x.idx===index);
    const affected=a.parts.filter(part=>part.idx>index&&part.cuts.some((n,i)=>n!==prior.parts.find(b=>b.idx===part.idx)?.cuts[i]));
    const oldNet=prior.net;
    const impact=prior.base.map((n,i)=>p.shares[i]?line(person(i),yen(n)+' → '+yen(forecast.base[i])):'').join('');
    sheet(change?t('撤回并重算','取消と再計算'):t('退款预览','返金の確認'),
      (draft?note(t('到账前不改变净支出与往来。下方为到账后预估。','入金までは支出や立て替えに反映しません。以下は入金後の見込みです。')):'')+
      (legacy?warn(t('仅调整历史分配，不重复记收款。','過去の配分だけを変更します。入金の追加はありません。')):'')+
      (change?warn(t('撤回这笔退款后将恢复对应支出，后续自动分配会重算。','この返金を取り消すと支出が戻り、以降の自動配分も再計算されます。')):'')+
      card(line(t('原币退款','元通貨の返金'),money(r.raw,p.cc),true)+
        (!change?line(p.payer?person(p.payer)+t('收款','が受領'):accounts()[r.account],money(r.debit,r.ac)):'')+
        (part?portions(p,part.cuts):'')+
        (r.base!==Math.round(r.raw*p.base/p.raw)?line(t('汇兑差','為替差額'),yen(r.base-Math.round(r.raw*p.base/p.raw))):''))+
      (affected.length?section(t('后续自动重算','後続の再計算'),affected.map(x=>card(line(x.r.date,money(x.r.raw,p.cc),true)+portions(p,x.cuts))).join('')):'')+
      section(t('净承担变化','負担額の変化'),card(impact+line(t('净支出','純支出'),yen(oldNet)+' → '+yen(forecast.net),true)+
        line(p.payer?t('朋友替我付','立て替えてもらった額'):t('我替朋友付','私が立て替えた額'),yen(p.payer?forecast.base[0]:sum(forecast.base.slice(1)))))),
      btn(change?t('确认撤回','取り消す'):draft?t('保存待办','予定を保存'):legacy?t('确认历史分配','過去の配分を確定'):t('确认退款','返金を確定'),()=>{
        p.refunds=next;onSave?.();done(t('退款记录已更新','返金履歴を更新しました'));
      },change?'btn danger':'btn primary'));
  }
  function refundForm(p,index=-1,initial={}){
    const old=p.refunds[index],legacy=old?.mode==='legacy',editing=old?.state==='done';
    const cap=replay(p).cap+(old&&['done','pending'].includes(old.state)?old.raw:0);
    const before=replay(p,editing?p.refunds.slice(0,index):p.refunds);
    const d={raw:(old?.raw??Math.min(cap,minor(p.cc==='JPY'?10000:20,p.cc)))/unit(p.cc),
      state:'done',mode:old?.mode==='assign'?'assign':'auto',date:old?.date||'2027-03-02',
      ac:old?.ac||'JPY',account:old?.account??p.account,debit:old?old.debit/unit(old.ac):'',target:old?.target||'*',...initial};
    const raw=minor(+d.raw,p.cc),cut=divide(raw,before.raw);
    const keys=p.shares.map((_,i)=>i).filter(i=>p.shares[i]);
    function refresh(change){
      const current={...d};
      document.querySelectorAll('#veil [id^="mn-"]').forEach(el=>current[el.id.slice(3)]=el.value);
      if(change==='ac')current.debit='';
      refundForm(p,index,current);
    }
    const rec=editing&&legacy?note(t('旧退款未分配，确认前沿用原往来。','未配分の返金です。確認までは従来の立て替え額を維持します。')):'';
    sheet(legacy?t('复核历史退款','過去の返金を確認'):t('部分退款','一部返金'),
      rec+line(t('本次最多可退','返金可能額'),money(cap,p.cc))+
      (legacy?line(t('原退款','元の返金'),money(raw,p.cc)):input(t('退款金额','返金額')+' · '+p.cc,'raw',d.raw))+
      (editing?'':select(t('进度','状況'),'state',d.state,[['done',t('已到账','入金済み')],['pending',t('待到账','入金待ち')],['expected',t('预计退款','返金予定')]]))+
      select(t('受益分配','返金の配分'),'mode',d.mode,[['auto',t('按剩余承担比例','残りの負担額で按分')],['assign',t('指定受益人','受取人と金額を指定')]])+
      (d.mode==='assign'?keys.map(i=>input(person(i)+' · '+money(before.raw[i],p.cc),'cut'+i,d['cut'+i]??(old?.cuts?.[i]??cut[i])/unit(p.cc))).join(''):'<div class="mn-cut-preview">'+card(portions(p,cut))+'</div>')+
      (p.links.length>1?select(t('冲减项目','返金の対象'),'target',d.target,[['*',t('按项目分配','項目別に按分')],...p.links.map(a=>[a.id,label(find(a.id))])]):'')+
      (legacy?'':input(t('到账日','入金日'),'date',d.date,'date')+
      (p.payer?note(t('收款人 ','受取人 ')+person(p.payer)):select(t('收款账户','入金先'),'account',d.account,opts(accounts())))+
      pair(select(t('到账币种','入金通貨'),'ac',d.ac,ccList),input(t('实收','入金額'),'debit',d.debit,'number',t('按原款折算','元のレート')))+
      (d.ac!=='JPY'?input(t('确认折算 · JPY','確定額・JPY'),'converted',d.converted||''):'') ),
      action(t('预览分配与重算','配分と再計算を確認'),()=>{
        const n=legacy?old.raw:minor(num('raw'),p.cc),ac=legacy?old.ac:val('ac');
        const debit=legacy?old.debit:minor(num('debit')||n*p.base/p.raw/currencies[ac],ac);
        const base=legacy?old.base:ac==='JPY'?debit:num('converted')||Math.round(debit/unit(ac)*currencies[ac]);
        const cuts=d.mode==='assign'?p.shares.map((v,i)=>v?minor(num('cut'+i),p.cc):0):null;
        if(!(n>0&&n<=cap&&base>0&&Number.isFinite(base)&&Number.isFinite(debit))||(!legacy&&!val('date')))return invalid(legacy?'mode':n<=0||n>cap?'raw':!val('date')?'date':'debit',t('请核对退款、到账金额和日期','返金額・入金額・日付を確認してください'));
        if(cuts&&(sum(cuts)!==n||cuts.some((x,i)=>x<0||x>before.raw[i])))return invalid('cut'+(keys.find(i=>cuts[i]>before.raw[i]||cuts[i]<0)??keys[0]),t('指定合计须等于退款且不超过个人余额','合計と各自の残額を確認してください'));
        const target=p.links.length>1?val('target'):'*';
        if(target!=='*'&&base+sum(p.refunds.filter((r,i)=>i!==index&&r.state==='done'&&r.target===target),r=>r.base)>p.links.find(a=>a.id===target).amount)return invalid('target',t('该项目可退余额不足','この項目の返金可能額を超えます'));
        const r={mode:d.mode,cuts,raw:n,base,date:legacy?old.date:val('date'),ac,debit,target,account:legacy||p.payer?d.account:num('account'),state:editing?'done':val('state')};
        const next=[...p.refunds];
        if(editing)next[index]=r;
        else{if(index>=0)next.splice(index,1);next.push(r)}
        previewRefund(p,next,editing?index:next.length-1);
      }));
    const rawInput=document.querySelector('#veil #mn-raw');
    if(rawInput)rawInput.oninput=()=>{
      const output=document.querySelector('#veil .mn-cut-preview');
      if(output)output.innerHTML=card(portions(p,divide(minor(num('raw'),p.cc),before.raw)));
    };
    ['mode','ac'].forEach(key=>{const el=document.querySelector('#veil #mn-'+key);if(el)el.onchange=()=>refresh(key)});
  }
  function refundDetail(p,r,i){
    const a=replay(p).parts.find(x=>x.idx===i);
    const voided=r.state==='void',old=r.mode==='legacy';
    sheet(refundLabel(r),card(line(r.date,money(r.raw,p.cc),true)+line(t('到账金额','入金額'),money(r.debit,r.ac))+(a?portions(p,a.cuts):''))+
      (old?warn(t('历史退款尚未归人。由本人核实后才会调整后续分摊。','未配分の過去の返金です。確認後にのみ以降の配分を調整します。')):''),
      old?apply(()=>refundForm(p,i),t('核对分配','配分を確認')):pair(
        btn(voided?t('恢复','復元'):t('撤回','取り消す'),()=>{const next=[...p.refunds];next[i]={...r,state:voided?r.was:'void',was:r.state};previewRefund(p,next,i)},voided?'btn':'btn danger'),
        voided?btn(t('关闭','閉じる'),close):action(r.state==='done'?t('调整分配','配分変更'):t('确认到账','入金を確認'),()=>refundForm(p,i))));
  }
  page('refund',()=>{
    const q=S.params,m=data();
    const order=costOf(q.booking);
    const p=q.history?m.history:q.example?m.hotel:get(q.bill||q.id)||(order&&linked(order.id)[0]?.p)||m.hotel;
    if(q.booking&&!get(q.bill||q.id)&&(!order||!linked(order.id).length))return {
      title:t('退款','返金'),body:empty(t('请先关联原付款','元の支払いを紐付けてください')),
      foot:action(t('关联已有消费','明細を紐付ける'),()=>go('link',{booking:q.booking}),'swap')
    };
    const a=replay(p);
    return {title:q.history?t('历史退款复核','過去の返金を確認'):t('退款','返金'),actions:link(t('换一笔','明細を選択'),()=>sheet(t('选择原款','元の支払いを選択'),card([...new Set([m.hotel,m.history,...entries()])].map(x=>row(label(x),money(x.raw,x.cc),()=>go('refund',{history:x===m.history,example:x===m.hotel,bill:x.id}),symbols[x.cat])).join(''))),'swap'),
      body:card(big(label(p),money(a.cap,p.cc),t('可退原币 · ','返金可能額・')+person(p.payer)+t('付款','が支払い'))+
        line(t('原款','支払額'),money(p.raw,p.cc))+line(t('确认后净额','純支出'),yen(a.net),true))+
      section(t('剩余承担','残りの負担額'),card(portions(p,a.raw)+(a.legacy?warn(t('待归人调整 ','未配分の調整 ')+yen(-a.legacy)):'')+
        line(t('往来差额','立替差額'),yen(p.payer?-a.base[0]:sum(a.base.slice(1))),true)))+
      section(t('退款历史','返金履歴'),card(p.refunds.map((r,i)=>row(refundLabel(r),money(r.raw,p.cc),()=>refundDetail(p,r,i),'history',r.date)).join('')||note(t('暂无退款','返金はありません'))))+
      (!m.entries.includes(p)?note(q.history?t('普通活动 · 历史账单','通常シーン・過去の明細'):t('双人分摊示例 · 独立账单','2人の分担例・別の明細')):''),
      foot:a.cap>0?action(t('新增退款','返金を追加'),()=>refundForm(p),'add'):btn(t('返回','戻る'),back)};
  });

  function region(id){
    if(!id)return t('无地点','場所なし');
    const detail=S.placesData?.details[id];
    if(detail?.edited&&detail.city)return detail.city;
    if(['hotel','sapporo','park','tower','airport','ramen'].includes(id))return '札幌';
    if(['valley','onsen','inn'].includes(id))return t('登别','登別');
    if(['market','bay','mountain','bayHotel'].includes(id))return t('函馆','函館');
    if(['canal','cake','sushi','otaru','lawson','glass','music'].includes(id))return '小樽';
    const day=T.dayList().find(d=>S.days[d].some(n=>n.placeId===id||n.arrivalPlaceId===id));
    return detail?.city||T.city(day||1);
  }
  page('costMap',()=>{
    const q=S.params,f=q.filters??={day:0,cat:-1,area:'',kind:'actual'};
    const mapped=(f.day?serviceDays():entries().flatMap(p=>slices(p))).map(x=>({...x,cat:x.p.cat}));
    const planned=data().costs.filter(c=>remaining(c)).map(c=>({place:c.place,cat:c.cat,day:c.day,c,value:amountFor(c,remaining(c),mode())}));
    const visits=Object.entries(S.days).flatMap(([day,ns])=>ns.filter(n=>['visited','arrived'].includes(n.status)&&n.placeId&&!mapped.some(x=>x.day===+day&&x.place===n.placeId)).map(n=>({day:+day,place:n.placeId,value:0})));
    const rows=(f.kind==='actual'?mapped:f.kind==='planned'?planned:visits).filter(x=>(!f.day||f.day===x.day)&&(f.cat===-1||f.cat===x.cat)&&(!f.area||region(x.place)===f.area));
    const groups={};
    rows.forEach(x=>(groups[x.place||'']??=[]).push(x));
    const ids=Object.keys(groups).filter(id=>S.places[id]?.x!=null&&S.places[id]?.y!=null);
    const areas=new Set([...T.tripPlaceIds(),...mapped.map(x=>x.place),...planned.map(x=>x.place)].filter(Boolean).map(region));
    const v=x=>x.value;
    const filter=()=>sheet(t('筛选','絞り込み'),select(t('使用日','利用日'),'day',f.day,[[0,t('全程','全日程')],...dayOptions()])+
      select(t('区域','エリア'),'area',f.area,[['',t('全部','すべて')],...[...areas].map(x=>[x,x])])+
      select(t('分类','カテゴリ'),'cat',f.cat,[[-1,t('全部','すべて')],...opts(cats())]),
      apply(()=>{Object.assign(f,{day:num('day'),area:val('area'),cat:num('cat')});close();render()},t('应用筛选','適用')));
    const detail=id=>sheet(T.name(id)||region(''),card(groups[id].map(x=>x.p?itemRow(x.p,x.value):x.c?costRow(x.c):row(T.name(id),'D'+x.day,()=>go('place',{id}),'check')).join('')),
      id?pair(btn(t('地点详情','スポット'),()=>go('place',{id}),'btn','pin'),action(t('记一笔','記録'),()=>go('entry',{id}),'add')):'');
    const active=f.day||f.area||f.cat!==-1;
    const markers=ids.map(id=>{
      const p=S.places[id],amt=sum(groups[id],v);
      return `<button class="mn-pin" style="left:${Math.max(21,Math.min(79,p.x))}%;top:${Math.max(16,Math.min(88,p.y))}%" aria-label="${esc(T.name(id)+' '+yen(amt))}" ${act(()=>detail(id))}>${icon(p.icon,15)}${esc(f.kind==='visited'?t('到访','訪問'):yen(amt))}</button>`;
    }).join('');
    const graph=()=>sheet(t('支出比较','支出を比較'),[t('按区域','エリア別'),t('按使用日','利用日別')].map((text,i)=>{
      const totals={};for(const x of rows){const k=i?(x.day?'D'+x.day:t('未分配','未配分')):region(x.place);totals[k]=(totals[k]||0)+x.value}
      const b=Math.max(...Object.values(totals),1);
      return section(text,card(Object.entries(totals).sort((a,b)=>b[1]-a[1]).map(([k,n])=>line(k,yen(n))+meter({b,total:n,x:n,u:0,d:0,e:0})).join('')||note('—')));
    }).join(''));
    const offline=['offline','quota','error'].includes(S.scenario);
    return {title:t('消费地图','支出マップ'),actions:link(t('筛选','絞り込み'),filter,'filter'),
      body:switcher()+tabs(['actual','planned','visited'].map((key,i)=>chip([t('已花','支出済み'),t('预计','見積もり'),t('到访未消费','訪問のみ')][i],key===f.kind,()=>{f.kind=key;f.cat=-1;render()})))+
      (active?link([f.day?'D'+f.day:'',f.area,cats()[f.cat]].filter(Boolean).join(' · '),()=>{Object.assign(f,{day:0,cat:-1,area:''});render()},'close'):'')+
      (offline?warn(t('仅显示本地示意图','端末の概略図のみ表示'))+link(t('重试','再試行'),()=>{S.scenario='normal';render()},'refresh'):'')+
      `<div class="mn-map">${T.routeMap?T.routeMap({day:f.day||S.day,only:true,model:ids.length?{picking:true}:undefined}):art('city')}${markers}</div>`+
      card(row(basis(mode()),yen(sum(rows,v)),graph,'chart',t('按日期和区域比较','日付・エリア別に比較')))+
      section(t('地点明细','スポット別'),card(Object.entries(groups).map(([id,xs])=>row(id?T.name(id):region(''),yen(sum(xs,v)),()=>detail(id),S.places[id]?.icon||'file',id?region(id):'')).join('')||empty(t('没有符合的记录','該当する記録はありません'))))};
  });
})();

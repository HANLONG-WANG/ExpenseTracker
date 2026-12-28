(() => {
  'use strict';
  const { S, t, esc, icon, act, go, render, toast, page, btn, row, card, section, chip,
    field, sheet, close, ask, art, yen } = T;
  const text = v => Array.isArray(v) ? t(...v) : v;
  const join = items => items.join('');
  const read = id => document.getElementById('pr-' + id).value.trim();
  const input = (label, id, value, type) => field(label, 'pr-' + id, value, type);
  const select = (label, id, options, value) => `<label class="pr-select">${esc(label)}
    <select id="pr-${esc(id)}">${join(options.map(([key, name]) =>
      `<option value="${esc(key)}" ${String(key) === String(value) ? 'selected' : ''}>${esc(name)}</option>`))}</select></label>`;
  const tick = (id, name, checked) => `<label class="pr-tick"><input type="checkbox" id="pr-${id}" ${checked ? 'checked' : ''}>${esc(name)}</label>`;
  const checked = id => document.getElementById('pr-' + id).checked;
  const main = (label, fn, symbol) => btn(label, fn, 'btn primary', symbol);
  const more = (label, fn, symbol) => btn(label, fn, 'link', symbol);
  const save = fn => main(t('保存','保存'), fn, 'check');
  const done = (msg = t('已保存','保存しました')) => { close(); render(); toast(msg); };
  const note = html => `<div class="pr-note">${html}</div>`;
  const pair = (a, b) => `<div class="pr-pair">${a}${b}</div>`;
  const wrap = html => `<div class="pr-wrap">${html}</div>`;
  const danger = html => '<div class="is-danger">'+html+'</div>';
  const warn = msg => `<div class="pr-warn">${icon('alert',18)}<span>${esc(msg)}</span></div>`;
  const short = date => date.slice(5).replace('-', '/');
  const shift = (date, n) => new Date(Date.parse(date) + n * 86400000).toISOString().slice(0, 10);
  const dateOf = day => T.dateOf(day);
  const days = () => T.dayList();
  const pad = n => String(n).padStart(2, '0');
  const clock = n => pad(Math.floor(n / 60)) + ':' + pad(n % 60);
  const minute = v => +v.slice(0, 2) * 60 + +v.slice(-2);
  const title = () => T.tripName();
  const knownCities = () => ['札幌','小樽',t('登别','登別'),t('函馆','函館'),t('巴黎','パリ'),t('纽约','ニューヨーク'),t('曼谷','バンコク')];
  const names = () => [...new Set([...knownCities(),...days().map(d=>T.city(d))])];
  const cities = ['SAPPORO', 'OTARU', 'NOBORIBETSU', 'HAKODATE', 'PARIS', 'NEW YORK', 'BANGKOK'];
  const groups = [['交通与住宿','交通・宿泊'],['出发手续','出発の準備'],['证件与电子设备','貴重品・機器'],['衣物与日用','衣類・日用品']];
  const orders = () => [['', t('不关联','なし')],...T.bookDB().orders.map(o=>[o.id,T.bookTitle(o)])];
  function newList() {
    return [
      ['确认 JR 指定席','JR指定席の確認',0,0,2,'jr'],['预订住宿','宿泊予約',0,1,21,'hotel'],
      ['订往返机票','往復航空券の予約',0,1,30],['预约午餐','ランチの予約',0,1,10,'sushi'],
      ['办理线上值机','オンラインチェックイン',1,0,1],['开通 eSIM','eSIMの開通',1,0,3],
      ['购买旅行保险','旅行保険の加入',1,1,7],['兑换日元','日本円への両替',1,1,5],
      ['护照','パスポート',2,1],['相机','カメラ',2,1],['充电器','充電器',2,2,0,'',2],
      ['充电宝','モバイルバッテリー',2,0],['保暖内衣','防寒インナー',3,2,0,'',3],
      ['羊毛袜','ウールの靴下',3,4,0,'',4],['围巾','マフラー',3,1],['雪地靴','スノーブーツ',3,1],
      ['常用药','常備薬',3,1],['洗漱包','洗面用具',3,0]
    ].map(([zh,ja,g,packed,offset,order='',qty=1], i) => ({
      id:i+1, kind:+(g>1), group:groups[g], name:[zh,ja], packed, qty, order, offset,
      time: i === 4 ? '09:00' : '18:00', anchor:g>1?'none':'start'
    }));
  }
  function state() {
    if (!S.prepareData) {
      const list = newList(), seed=S.trip.prepareSeed, sample=S.trip.sample!==false;
      S.prepareData = {
        items:seed?.tasks || (sample ? list : []), next:Math.max(18,...(seed?.tasks||[]).map(i=>i.id))+1, kind:0, pending:false,
        templates:S.prepareTemplates??=[{name:['冬日行李','冬の荷物'],kind:1,items:list.slice(8).map(asTemplate)},
          {name:['国内短途','国内の小旅行'],kind:0,items:list.slice(0,4).map(asTemplate)}],
        reminders:sample, rules:seed?.rules || [1440, 0, 30, 60, 30, 10, 720, 60, 30].map(lead => ({on:true, lead})), overrides:{},
        calendar:0, calendars:[{scope:[true,true,true,true], bindings:sample ? {jr:{base:'2027-02-10 08:45 UTC+9 → 2027-02-10 09:25 UTC+9',external:'2027-02-10 09:12 UTC+9 → 2027-02-10 09:45 UTC+9'},hotel:{base:'2027-02-08 15:00 UTC+9 → 2027-02-11 11:00 UTC+9',external:'2027-02-08 15:00 UTC+9 → 2027-02-11 11:00 UTC+9'}} : {}},
          {scope:[true,true,false,true],bindings:{}}], drafts:{}, weatherSites:{}, updates:{},
        photos:!sample ? [] : [
          {art:'canal',day:3,place:'canal'}, {art:'cake',day:3,place:'cake'}, {art:'city',day:1},
          {art:'train',day:3,place:'otaru'}, {art:'cover',day:5}, {art:'hotel',day:6}],
        copies:[], region:'world', cover:0
      };
    }
    const p=S.prepareData;
    if (S.scenario==='empty' && !p.nonempty) {
      p.nonempty={items:p.items,photos:p.photos,cover:p.cover};p.items=[];p.photos=[];p.cover=0;
    } else if(S.scenario!=='empty' && p.nonempty) {
      Object.assign(p,p.nonempty);delete p.nonempty;
    }
    return p;
  }
  const due = (item, start = S.trip.start) => item.anchor === 'start' ? shift(start, -item.offset) : item.anchor === 'date' ? item.date : '';
  function leaveEmpty() {
    if(S.scenario!=='empty')return;
    const p=S.prepareData;
    if(p.nonempty){
      if(!p.items.length)p.items=p.nonempty.items;
      if(!p.photos.length){p.photos=p.nonempty.photos;p.cover=p.nonempty.cover;}
      delete p.nonempty;
    }
    S.scenario='normal';
  }
  const complete = item => item.packed === item.qty;
  const progress = list => list.filter(complete).length + ' / ' + list.length;
  const asTemplate = ({kind, group, name, qty, offset, time, anchor}) =>
    ({kind, group, name, qty, offset, time, anchor:anchor === 'date' ? 'none' : anchor, packed:0, order:''});
  const labels = () => [t('行前待办','出発前'), t('行李','荷物')];
  function editTask(item) {
    const p = state(), k = item ? item.kind : p.kind;
    const i = item || {name:'', group:groups[k*2], qty:1, offset:1, anchor:k?'none':'start', time:'18:00'};
    const deadline = () => {
      const a = read('anchor');
      document.getElementById('pr-deadline').innerHTML = a === 'none' ? '' :
        pair(a === 'start' ? input(t('出发前天数','出発の何日前'), 'offset', i.offset ?? 1, 'number')
          : input(t('截止日期','期限日'),'date',due(i) || S.trip.start,'date'),
        input(t('当地时间','現地時間'),'time',i.time || '18:00','time'));
    };
    const order = orders().find(o => o[0] === i.order);
    sheet((item?t('编辑','編集 · '):t('添加','追加 · ')) + labels()[k],
      input(t('名称','名前'),'name',text(i.name)) + input(t('分组','グループ'),'group',text(i.group))
      + (k ? pair(input(t('数量','数量'),'qty',i.qty,'number'), input(t('已打包','梱包済み'),'packed',i.packed || 0,'number')) : '')
      + select(t('截止方式','期限の設定'),'anchor',[['none',t('无期限','なし')],['start',t('跟随出发日','出発日を基準にする')],['date',t('固定日期','日付を指定')]],i.anchor)
      + '<div id="pr-deadline"></div>' + select(t('关联预订','予約と関連付ける'),'order',orders(),i.order)
      + (i.order && order ? row(order[1],t('查看','詳細'),()=>go('booking',{id:i.order}),'ticket') : '')
      + (item ? danger(row(t('删除此项','項目を削除'),'',()=>ask(t('删除此项？','この項目を削除しますか？'),t('同时移除这项提醒，关联订单不变。','この項目の通知も削除します。予約は残ります。'),t('删除','削除'),()=>{
        p.items = p.items.filter(x=>x!==item); done(t('已删除','削除しました'));
      },true),'trash')) : ''), save(()=>{
        const name=read('name'), group=read('group'), anchor=read('anchor'), qty=k?+read('qty'):1, packed=k?+read('packed'):i.packed||0;
        const offset=anchor==='start'?+read('offset'):0, date=anchor==='date'?read('date'):'', time=anchor==='none'?'':read('time');
        if (!name || !group || (anchor==='date' && !date) || (anchor!=='none' && !time) ||
            (anchor==='start' && !read('offset')) || ![qty,packed,offset].every(Number.isInteger) || qty<1 || packed<0 || packed>qty || offset<0 || offset>3650)
          return toast(t('请检查名称、分组、数量与期限','名前・グループ・数量・期限をご確認ください'));
        const value={name:name===text(i.name)?i.name:name, group:group===text(i.group)?i.group:group,
          anchor,qty,packed,offset,date,time,kind:k,order:read('order')};
        if (item) Object.assign(item,value);
        else {p.items.push({...value,id:p.next++}); p.pending=false;leaveEmpty();}
        done();
      }));
    document.getElementById('pr-anchor').onchange=deadline;
    deadline();
  }
  function templateSheet() {
    const p=state(), list=p.items.filter(i=>i.kind===p.kind);
    sheet(t('清单模板','テンプレート'), card(join(p.templates.map(m=>row(text(m.name),labels()[m.kind]+' · '+m.items.length,()=>{
      const selected = m.items.map(i=>row(text(i.name),i.kind?'× '+i.qty:due(i)?short(due(i))+' '+i.time:'',null,'add',text(i.group)));
      sheet(text(m.name),note(t('追加到本次清单，完成状态重置。','未完了の項目として今回のリストに追加します。')+' · '+S.trip.start)+card(join(selected)),
        main(t('添加到清单','リストに追加'),()=>{
          p.kind=m.kind; p.pending=false; p.items.push(...m.items.map(x=>({...x,id:p.next++}))); leaveEmpty();done(t('已套用模板','テンプレートを適用しました'));
        },'add'));
    },m.kind?'bag':'list')))) + (list.length? section(t('将当前分栏存为模板','表示中のリストを保存'),
      input(t('模板名称','テンプレート名'),'tpl',labels()[p.kind]+' · '+title())+note(t('保留相对期限，不含原订单和固定日期。','相対期限を保存します。予約と固定日は除きます。'))):''),
    list.length?save(()=>{const name=read('tpl'); if(!name)return toast(t('请输入名称','名前を入力してください'));
      p.templates.unshift({name,kind:p.kind,items:list.map(asTemplate)}); templateSheet(); toast(t('模板已保存','保存しました'));}):'');
  }
  function checklistItem(i) {
    const checked=complete(i), date=due(i), name=text(i.name);
    const meta=[date && short(date)+' '+i.time, i.order && orders().find(o=>o[0]===i.order)?.[1]].filter(Boolean).join(' · ');
    const adjust = n => {i.packed=n; render();};
    const step = (n, symbol) => `<button aria-label="${esc(name + (n>0?t('增加','増やす'):t('减少','減らす')))}"
      ${i.packed+n<0 || i.packed+n>i.qty?'disabled':''} ${act(()=>adjust(i.packed+n))}>${icon(symbol,16)}</button>`;
    return `<div class="pr-task ${checked?'pr-done':''}"><button role="checkbox" aria-checked="${checked}" aria-label="${esc(name)}"
      ${act(()=>adjust(checked?0:i.qty))}><span>${checked?icon('check',16):''}</span></button>
      <button ${act(()=>editTask(i))}><strong>${esc(name)}</strong>${meta?'<small>'+esc(meta)+'</small>':''}</button>
      ${i.kind?`<div class="pr-step">${step(-1,'minus')}<b>${i.packed}/${i.qty}</b>${step(1,'plus')}</div>`:icon('right',16)}</div>`;
  }
  function listHero(list) {
    const pc = Math.round(list.filter(complete).length / Math.max(1,list.length)*100);
    const progressText = `<div><small>${t('准备进度','準備状況')} · ${short(S.trip.start)}</small><strong>${progress(list)}</strong>
      <div class="pr-meter"><i style="width:${pc}%"></i></div></div>`;
    const bag = '<div class="pr-bag">'+art('bag')+'</div>';
    if(S.theme==='objects') return `<div class="pr-trunk">${bag}${progressText}<b>${pc}%</b></div>`;
    if(S.theme==='journal') return `<div class="pr-slip">${progressText}${bag}</div>`;
    return `<div class="pr-print">${progressText}${bag}</div>`;
  }
  page('checklist',()=>{
    const p=state(), list=p.items.filter(i=>i.kind===p.kind && (!p.pending || !complete(i)));
    const groups=[...new Set(list.map(i=>text(i.group)))];
    const templates=t('模板','テンプレート');
    return { title:t('旅行清单','旅のリスト'),
      actions:`<button class="link pr-templates" aria-label="${templates}" ${act(templateSheet)}>${icon('copy',18)}<span>${templates}</span></button>`,
      body:listHero(p.items)+wrap(join(labels().map((l,k)=>chip(l+' '+progress(p.items.filter(i=>i.kind===k)),p.kind===k,()=>{p.kind=k; render();})))+
        chip(t('未完成','未完了'),p.pending,()=>{p.pending=!p.pending;render();}))
        + (groups.length?join(groups.map(g=>{
          const items=list.filter(i=>text(i.group)===g);
          return section(g,card(join(items.map(checklistItem)),'pr-tasks'),`<span class="pr-count">${progress(items)}</span>`);
        })):card(row(p.pending?t('全部完成','すべて完了'):t('还没有项目','項目はありません'),t('选模板','テンプレート'),templateSheet,'list')))
        + section(t('日程','スケジュール'),card(row(t('旅行提醒','旅の通知'),paused()?t('已暂停','停止中'):p.reminders?t('已开启','オン'):t('已关闭','オフ'),()=>go('reminders'),'bell')
          +row(t('系统日历','端末のカレンダー'),'',()=>go('calendar'),'calendar'))),
      foot:main(p.kind?t('添加行李','荷物を追加'):t('添加待办','タスクを追加'),()=>editTask(),'add')};
  });

  // Each order segment has one key shared by calendar reconciliation and alerts.
  const booking = key => T.bookDB().orders.find(o=>o.id===key);
  const paused = () => S.trip.ended || !S.trip.enabled || S.trip.end<today();
  const today = () => ({before:'2027-02-02',during:'2027-02-10',after:'2027-02-16'})[S.phase];
  const permit = kind => S.scenario!=='denied' && state()[kind+'Permission']!==false;
  function permissions(kind) {
    const enabled=permit(kind), calendar=kind==='calendar';
    const label=calendar?t('日历访问','カレンダーへのアクセス'):t('通知权限','通知の許可');
    return row(label,enabled?t('已允许','許可済み'):t('未允许','未許可'),()=>{
      sheet(label, note(calendar?t('只核对选中日历的关联事件。拒绝后仍可查看本机日程。','選んだカレンダーの関連予定を照合します。許可しなくても端末内の予定は確認できます。'):
        t('通知隐藏票码和订单号。拒绝后仍可查看应用内提醒。','チケットや予約番号は表示しません。許可しなくてもアプリ内で確認できます。')),
      pair(btn(t('不允许','許可しない'),()=>grant(false)),main(t('允许','許可'),()=>grant(true))));
      function grant(value) {
        if(S.scenario==='denied') {
          S.scenario='normal'; state().calendarPermission=false; state().noticePermission=false;
        }
        state()[kind+'Permission']=value; done();
      }
    },enabled?'check':'lock');
  }
  const categories = () => [t('航班','フライト'),t('交通','交通'),t('住宿','宿泊'),t('预约','予約')];
  // Store overrides on the booking itself. A zero lead means “at the event”.
  const orderLead = o => o.remind==null || o.remind==='' ? null : Number(o.remind);
  T.setOrderReminder=(orderId,minutes)=>{
    const o=booking(orderId);
    if(!o)return null;
    const old=orderLead(o);
    o.remind=minutes==null?'':Number(minutes);
    return old;
  };
  function zoneLabel(zone,date) {
    const n=T.offset(zone,date);
    return 'UTC'+(n<0?'−':'+')+Math.floor(Math.abs(n)/60)+(n%60?':'+pad(Math.abs(n)%60):'');
  }
  function events() {
    return T.bookDB().orders.flatMap(o=>{
      const ride=o.type==='transport', stay=o.type==='stay';
      return (ride?o.legs:[null]).map((leg,index)=>{
        const date=leg?.date||o.date, end=leg?.end||o.end||date;
        const zone=leg?.tz||o.zone||S.trip.zone, zoneEnd=leg?.tz2||zone;
        return {id:index?o.id+'-'+index:o.id,order:o.id,leg,index,cat:ride?(leg.mode==='plane'?0:1):stay?2:3,
          name:leg?leg.from+' → '+leg.to:T.bookTitle(o),date,end,time:leg?.time||o.time,until:leg?.arrive||o.until,
          zone,zoneEnd,cancel:o.status==='cancel'||leg?.state==='void',candidate:['intent','pending'].includes(o.status)};
      });
    }).sort((a,b)=>(a.date+a.time).localeCompare(b.date+b.time));
  }
  const eventTime = e => [e.date,e.time||'—',zoneLabel(e.zone,e.date),'→',e.end,e.until||'—',zoneLabel(e.zoneEnd,e.end)].join(' ');
  function compactPeriod(period) {
    if(!period)return t('已删除','削除済み');
    const [date,time,zone,,end,until,zoneEnd]=period.split(' ');
    return [short(date),time,zone!==zoneEnd?zone:'','→',date!==end?short(end):'',until,zoneEnd].filter(Boolean).join(' ');
  }
  const focusOrder = () => S.params.booking && booking(S.params.booking);
  function calendarEvents() {
    const list=events().filter(e=>!e.candidate);
    // Removing an imported booking does not implicitly delete its external event.
    for(const [id,b] of Object.entries(calendarDB().bindings)) {
      if(b.event && !list.some(e=>e.id===id))list.push({...b.event,cancel:true});
    }
    return list.filter(e=>!S.params.booking||e.order===S.params.booking);
  }
  function linkedEvent(e,source) {
    const {id,order,cat,name,date,time,zone,end,until,zoneEnd}=e;
    return {base:eventTime(e),external:eventTime(e),source,event:{id,order,cat,name,date,time,zone,end,until,zoneEnd}};
  }
  function clearFocus(){
    delete S.params.booking;
    render(0);
  }
  const calendarDB = () => state().calendars[state().calendar];
  const sources = () => [t('余量提醒','余量で通知'),t('日历提醒','カレンダーで通知')];
  const alertTypes = () => [t('免费取消截止','無料キャンセル期限'),t('值机开放','チェックイン開始'),t('集合与发车','集合・出発'),
    t('餐厅预约','レストラン予約'),t('退房','チェックアウト'),t('门票开售','チケット発売'),t('次日首项','翌日の最初の予定'),t('自定义待办','タスク'),t('入住与其他预约','チェックイン・その他の予約')];
  const leadText = n => !n?t('准时','開始時'):n%1440===0?n/1440+t(' 天前','日前'):n%60===0?n/60+t(' 小时前','時間前'):n+t(' 分钟前','分前');
  function reminders() {
    const p=state(), list=[];
    for(const e of events()) {
      const o=booking(e.order);
      if(e.cancel || o.status==='used' || o.status==='intent')continue;
      function add(cat,date,time,primary=false,zone=e.zone) {
        if(!date||!time)return;
        list.push({...e,key:e.id+'-'+cat,cat,date,time,primary,zone,
          open:()=>go('booking',{id:e.order,legNo:e.index})});
      }
      if(!e.index && o.deadline)add(0,...o.deadline.split('T'));
      if(!e.index && o.sale)add(5,...o.sale.split('T'));
      if(e.leg?.checkin)add(1,...e.leg.checkin.split('T'));
      if(e.cat<=1)add(2,e.date,e.time,true);
      else if(e.cat===2) {
        add(8,e.date,e.time,true);
        add(4,e.end,e.until,false,e.zoneEnd);
      } else add(o.type==='meal'?3:8,e.date,e.time,true);
    }
    const day=S.day+1;
    const first=day<=days().length && S.days[day]?.find(n=>n.time && n.status==='planned');
    if(first)list.push({cat:6,key:'first-'+first.id,date:dateOf(day),time:first.time,name:first.title||T.name(first.placeId),
      open:()=>{S.day=day;go('node',{node:first.id});}});
    for(const i of p.items.filter(i=>!complete(i)&&due(i))) {
      list.push({cat:7,key:'task-'+i.id,date:due(i),time:i.time,name:text(i.name),open:()=>editTask(i)});
    }
    return list.map(e=>{
      const base=p.rules[e.cat], override=p.overrides[e.key], minutes=e.primary?orderLead(booking(e.order)):null;
      const rule={on:override?.on??base.on,lead:minutes??override?.lead??base.lead};
      const zone=e.zone||S.trip.zone;
      const instant=Date.parse(e.date+'T'+e.time+'Z')-(T.offset(zone,e.date)+rule.lead)*60000;
      const utc=new Date(instant).toISOString();
      const at=new Date(instant+T.offset(zone,utc.slice(0,10))*60000).toISOString().slice(0,16).replace('T',' ');
      const external=e.primary && p.calendars.some(c=>c.bindings[e.id]?.source===1);
      const past=paused() || instant<Date.parse(today()+'T09:41Z')-T.offset(S.trip.zone,today())*60000;
      const lead=minutes==null||minutes===0?leadText(rule.lead):minutes+t(' 分钟前','分前');
      const status=past?t('已停用','停止中'):external?sources()[1]:!p.reminders||!rule.on?t('关闭','オフ'):
        !permit('notice')?t('仅应用内','アプリ内のみ'):lead;
      return {...e,at,instant,rule,status,lead,zone,custom:!!override||minutes!=null,
        active:!past && !external && p.reminders && rule.on};
    }).sort((a,b)=>a.instant-b.instant);
  }
  function editRule(cat,e) {
    const p=state(), r=e?e.rule:p.rules[cat], label=alertTypes()[cat];
    sheet(e?e.name:label, (e?note(esc(label+' · '+e.date+' '+e.time+' '+zoneLabel(e.zone,e.date))):'')
      +tick('on',t('启用提醒','通知を有効にする'),r.on)
      +input(t('提前分钟数','何分前に通知するか'),'lead',r.lead,'number')
      +(e?card(row(t('查看对应项目','対象を開く'),'',e.open,'arrow')):'')
      +(e?.custom?more(t('恢复类别设置','種類の設定に戻す'),()=>{
        if(e.primary)T.setOrderReminder(e.order,null);
        delete p.overrides[e.key];done();
      },'refresh'):''),
      save(()=>{
        const lead=+read('lead');
        if(!read('lead') || !Number.isInteger(lead) || lead<0 || lead>43200) return toast(t('提前量为 0–43200 分钟','0〜43200 分で指定してください'));
        const value={lead,on:checked('on')};
        if(e?.primary) {
          T.setOrderReminder(e.order,lead);
          p.overrides[e.key]={on:value.on};
        } else if(e)p.overrides[e.key]=value;
        else p.rules[cat]=value;
        done();
      }));
  }
  page('reminders',()=>{
    const p=state(), focus=focusOrder(), all=reminders();
    const list=focus?all.filter(e=>e.order===focus.id):all;
    const single=section(focus?T.bookTitle(focus):t('单项提醒','個別の通知'),card(join(list.map(e=>
      row(e.name,e.status,()=>editRule(e.cat,e),'clock',[alertTypes()[e.cat],short(e.at.slice(0,10))+e.at.slice(10),zoneLabel(e.zone,e.at.slice(0,10)),e.status!==e.lead?e.lead:''].filter(Boolean).join(' · '))))
      ||note(t('暂无有效提醒','有効な通知はありません'))),
      focus?more(t('全部','すべて'),clearFocus):more(t('通知预览','プレビュー'),()=>{
        const items=all.filter(e=>e.active);
        sheet(t('仅预览','プレビューのみ'),card(join(items.map(e=>row(alertTypes()[e.cat],e.at.slice(11),e.open,'bell',e.at.slice(0,10))))||note(t('没有已启用的提醒','有効な通知はありません'))));
      }));
    return {title:t('旅行提醒','旅の通知'), actions:more(t('日历','カレンダー'),()=>go('calendar',focus?{booking:focus.id}:{}),'calendar'),
      body:card(row(t('本次旅行','この旅行'),p.reminders?t('已开启','オン'):t('已关闭','オフ'),()=>{p.reminders=!p.reminders;render();},'bell')+permissions('notice'))+
        (!permit('notice')?warn(t('系统通知已关闭，可在此查看安排。','端末の通知はオフです。予定はここで確認できます。')):'')+
        (paused()?warn(t('旅行已结束或关闭，提醒已暂停。','終了または無効な旅行の通知は停止中です。')):'')+
        (focus?single:'')+section(t('提醒类别','通知の種類'),card(join(alertTypes().map((name,i)=>row(name,p.rules[i].on?leadText(p.rules[i].lead):t('关闭','オフ'),()=>editRule(i))))))+
        (focus?'':single)};
  });

  function difference(e, binding) {
    if(e.cancel) return binding?'remove':'ignore';
    if(!binding)return 'add';
    if(binding.external!==binding.base)return 'conflict';
    return eventTime(e)===binding.base?'same':'update';
  }
  const changes = () => ({add:t('新增','追加'),remove:t('待移除','削除候補'),conflict:t('冲突','競合'),update:t('更新','更新'),same:t('已同步','同期済み')});
  const calendarNames = () => [t('个人日历','個人用'),t('旅行专用','旅行用')];
  function resolve(e,b) {
    const db=calendarDB(), p=state();
    const local=eventTime(e);
    function keep() {
      ask(t('写回本机时间？','アプリの時刻で更新しますか？'),t('日历中对此事件的编辑将被替换。','カレンダー側での編集が上書きされます。'),t('更新','更新'),()=>{
        db.bindings[e.id]=linkedEvent(e,b.source||0);delete p.drafts[e.id];done();
      });
    }
    sheet(e.name,card(row(t('上次同步','前回の同期'),'',null,'history',compactPeriod(b.base))+row(t('本机','アプリ'),'',null,'clock',compactPeriod(local))+
      row(t('系统日历','端末'),'',null,'calendar',compactPeriod(b.external)))+
      (e.cancel?warn(t('原订单已取消，仅移除这条关联事件。','予約はキャンセル済みです。連携した予定だけを削除します。')):'')+
      (permit('calendar')?card((e.cancel?danger(row(t('从日历移除','予定を削除'),'',()=>ask(t('移除事件？','予定を削除しますか？'),t('只移除已关联的系统事件，无法撤销。','連携した端末の予定のみ削除します。元に戻せません。'),t('移除','削除'),()=>{delete db.bindings[e.id];delete p.drafts[e.id];done();},true),'trash')):
        row(t('采用本机时间','アプリの時刻を採用'),'',keep,'upload')+
        (b.external?row(t('带回为待核草案','確認用の下書きに取り込む'),'',()=>{
          p.drafts[e.id]={...e,suggestion:b.external}; b.base=b.external; b.pending=true;done(t('已保留原订单','元の予約は変更していません'));
        },'download',t('不改原票或预订','チケット・予約は変更しません')):''))+
        row(t('解除关联','連携を解除'),'',()=>{delete db.bindings[e.id];delete p.drafts[e.id];db.scope[e.cat]=false;done(t('已断开并保留日历事件','予定を残して解除しました'));},'close',t('保留两边，暂停此类同步','双方を残してこの種類の同期を停止'))):''));
  }
  function syncPreview() {
    const db=calendarDB(), list=calendarEvents().filter(e=>db.scope[e.cat] && !e.cancel && !db.bindings[e.id]?.pending);
    const pending=list.filter(e=>['add','update'].includes(difference(e,db.bindings[e.id])));
    if(!permit('calendar'))return toast(t('请先允许访问日历','先にカレンダーへのアクセスを許可してください'));
    if(!pending.length)return toast(t('没有可直接写入的变更','書き込める変更はありません'));
    sheet(t('写入预览','書き込みの確認'),note(calendarNames()[state().calendar])+
      join(pending.map(e=>card(row(e.name,changes()[difference(e,db.bindings[e.id])],null,'calendar',compactPeriod(eventTime(e)))+
        select(t('提醒来源','通知元'),'source-'+e.id,sources().map((v,i)=>[i,v]),db.bindings[e.id]?.source||0))))+
      warn(t('日历可能同步至其他设备并触发默认提醒。排除票码、订单号、费用、私密备注和附件。冲突项另行核对。','ほかの端末への同期や既定の通知が発生する場合があります。券面・予約番号・費用・非公開メモ・添付・競合項目は除外します。')),
      main(t('确认写入','書き込む')+' · '+pending.length,()=>{
        for(const e of pending)db.bindings[e.id]=linkedEvent(e,+read('source-'+e.id));
        done(t('已更新关联事件','連携予定を更新しました'));
      },'calendar'));
  }
  page('calendar',()=>{
    const p=state(),db=calendarDB(), focus=focusOrder(), list=calendarEvents();
    const bound=Object.keys(db.bindings);
    const drafts=Object.values(p.drafts).filter(e=>list.some(x=>x.id===e.id&&!x.cancel)&&db.bindings[e.id]?.pending);
    const conflicts=list.filter(e=>['conflict','remove'].includes(difference(e,db.bindings[e.id])) && (e.cancel||!db.bindings[e.id]?.pending));
    const scope=categories().map((v,i)=>chip(v,db.scope[i],()=>{db.scope[i]=!db.scope[i];render();}));
    const unlink=()=>sheet(t('停止同步','同期を停止'),card(join(list.filter(e=>bound.includes(e.id)).map(e=>row(e.name,'',null,'calendar',compactPeriod(db.bindings[e.id].external)))))+
      row(t('保留日历事件','予定を残す'),'',()=>stop(false),'check')+danger(row(t('移除关联事件','連携した予定を削除'),'',()=>ask(t('移除日历事件？','予定を削除しますか？'),t('将永久移除以上关联事件。原订单保留。','上記の連携予定を削除します。元に戻せません。予約は残ります。'),t('移除','削除'),()=>stop(true),true),'trash')));
    function stop(remove) {
      db.scope.fill(false);
      if(!remove){db.kept=db.bindings;for(const b of Object.values(db.kept))delete b.pending;}
      for(const id of bound)delete p.drafts[id];
      db.bindings={};done(t('已停止同步','同期を停止しました'));
    }
    return {title:t('系统日历','端末のカレンダー'),
      body:card(permissions('calendar'))+(!permit('calendar')?warn(t('未授权，仍可查看本机事件。','アクセス未許可。アプリの予定は確認できます。')):'')+
        (focus?section(T.bookTitle(focus),focus.status==='cancel'?note(t('已取消','キャンセル済み')):list.length?'':note(t('候选订单暂不同步','候補は同期対象外です')),more(t('全部','すべて'),clearFocus)):'')+
        section(t('写入日历','書き込み先'),wrap(join(calendarNames().map((v,i)=>chip(v,p.calendar===i,()=>{p.calendar=i;render();}))))+wrap(join(scope)))+
        (db.kept?card(row(t('核对原有事件','既存の予定を照合'),String(Object.keys(db.kept).length),()=>{db.bindings=db.kept;delete db.kept;db.scope.fill(true);render();},'history')):'')+
        (conflicts.length?section(t('需要核对','確認が必要'),card(join(conflicts.map(e=>row(e.name,e.cancel?changes().remove:changes().conflict,()=>resolve(e,db.bindings[e.id]),'alert',e.cancel?compactPeriod(db.bindings[e.id].external):e.time+' ↔ '+(db.bindings[e.id].external?.split(' ')[1]||'—')))))):'')+
        (drafts.length?section(t('待核草案','取り込んだ下書き'),card(join(drafts.map(e=>row(e.name,'',()=>go('booking',{id:e.order}),'edit',compactPeriod(e.suggestion)))))):'')+
        section(t('本机日程','アプリの予定'),card(join(list.filter(e=>db.scope[e.cat]&&!e.cancel).map(e=>{
          const b=db.bindings[e.id];
          return row(e.name,b?.pending?t('待核','要確認'):changes()[difference(e,b)],()=>b?resolve(e,b):go('booking',{id:e.order}),'calendar',compactPeriod(eventTime(e)));
        })) || note(db.scope.some(Boolean)?t('没有可同步的日程','同期できる予定はありません'):t('请选择同步范围','同期の種類を選択してください'))))+
        (!focus && bound.length && permit('calendar')?more(t('停止同步','同期を停止'),unlink,'close'):''),
      foot:main(t('预览写入','書き込みを確認'),db.kept?()=>toast(t('请先核对原有事件','先に既存の予定を照合してください')):syncPreview,'calendar')};
  });

  // Separate weather samples and local daylight estimates. No place coordinates leave the prototype.
  const sites = () => S.trip.sample!==false && !S.trip.editedCities ?
    [...names().slice(0,4),T.name('canal'),T.name('mountain'),T.name('cake')]:[...new Set(days().map(d=>T.city(d)))];
  function forecast(index, day) {
    const [base,rain,rise,set]=[[-4,45,401,1020],[-3,65,403,1022],[-1,25,401,1025],
      [1,20,400,1027],[-4,75,403,1021],[-5,40,400,1028]][index];
    const delta=Math.min(day,8)-3, high=base+[0,2,1,3,-1,2,0,-2][Math.min(day,8)-1], chance=Math.min(95,rain+(delta%3)*10);
    return {high,low:high-6, chance, rise:rise-delta, set:set+delta, symbol:chance>40?'snow':chance>25?'cloud':'sun',
      values:[-6,-4,-1,0,-2,-5].map(n=>n+high), rain:[-15,-5,0,-20,-25,-15].map(n=>Math.max(0,n+chance))};
  }
  function graph(f) {
    const points=f.values.map((v,i)=>[25+50*i,19+(f.high-v)*5]);
    return `<div class="pr-plot"><svg viewBox="0 0 300 116" aria-hidden="true">
      <path d="M0 20H300M0 48H300M0 76H300M0 114H300" fill="none" stroke="currentColor" stroke-opacity=".16" stroke-dasharray="2 4"/>
      ${join(points.map(([x,y],i)=>`<rect x="${x-10}" y="${114-f.rain[i]*.47}" width="20" height="${f.rain[i]*.47}" rx="${S.theme==='objects'?8:2}" fill="var(--accent)" opacity=".35"/>
        <text x="${x}" y="${y-9}" text-anchor="middle" fill="currentColor" font-size="12">${f.values[i]}°</text>`))}
      <polyline points="${points.join(' ')}" fill="none" stroke="var(--accent)" stroke-width="2.25" stroke-linejoin="round" ${S.theme==='journal'?'stroke-dasharray="6 2"':''}/>
      ${join(points.map(([x,y])=>`<circle cx="${x}" cy="${y}" r="3.5" fill="var(--paper)" stroke="var(--accent)" stroke-width="2"/>`))}
    </svg><div>${join(f.rain.map((v,i)=>`<span><b>${v}%</b>${pad(6+i*3)}:00</span>`))}</div></div>`;
  }
  function daylight(f) {
    const rays=Array.from({length:9},(_,i)=>`<path transform="rotate(${i*40} 150 24)" d="M150 9v-4"/>`).join('');
    return `<div class="pr-sun"><svg viewBox="0 0 300 80" aria-hidden="true"><path d="M12 68 Q150 -35 288 68" stroke="currentColor" stroke-width="1.5" stroke-dasharray="3 4" fill="none"/>
      <path d="M0 70l35-20 14 6 35-16 51 21 46-16 41 14 27-12 51 23v5H0" fill="currentColor" opacity=".12"/>
      <path d="M0 70H300" stroke="currentColor"/><circle cx="12" cy="68" r="4" fill="currentColor"/><circle cx="288" cy="68" r="4" fill="currentColor"/>
      <g stroke="#ce7823" stroke-width="2" stroke-linecap="round">${rays}<circle cx="150" cy="24" r="10" fill="#f6b743"/></g></svg>
      <div><span>${t('日出','日の出')} <b>${clock(f.rise)}</b></span><span>${t('日落','日没')} <b>${clock(f.set)}</b></span></div></div>`;
  }
  function shooting(site,day,f) {
    const key='shoot-'+day, list=S.days[day], prev=list.find(n=>n.id===key);
    const target=site===5?'mountain':site===4?'canal':null;
    const show=()=>{
      const field=document.getElementById('pr-arrival'), result=document.getElementById('pr-gap');
      if(!field.value)return result.textContent='—';
      const gap=f.set-minute(field.value);
      result.textContent=gap>=0?t('日落前还有 '+gap+' 分钟','日没まであと '+gap+' 分'):t('比日落晚 '+(-gap)+' 分钟','日没の '+(-gap)+' 分後');
    };
    sheet(t('日落拍摄','夕日の撮影'),note(esc(sites()[site])+' · '+dateOf(day)+' · '+clock(f.set)+' JST')+
      input(t('预计到达','到着予定'),'arrival',prev?.time||clock(f.set-25),'time')+'<div class="pr-gap" id="pr-gap" role="status"></div>',
      main(prev?t('更新拍摄安排','撮影予定を更新'):t('加入当天行程','旅程に追加'),()=>{
        const time=read('arrival');
        if(!time)return toast(t('请输入时间','時刻を入力してください'));
        const item={id:key, title:t('日落拍摄','夕日の撮影')+' · '+sites()[site],placeId:target,kind:target?undefined:'free',time,
          minutes:30,travel:null,mode:'walk',locked:true,status:'planned',cost:0,timing:'fixed'};
        if(prev)list.splice(list.indexOf(prev),1);
        const next=list.findIndex(n=>n.time>time);
        list.splice(next<0?list.length:next,0,item);
        done(t('已更新行程，接驳待查','旅程を更新しました。移動時間は要確認です'));
      },'camera'));
    document.getElementById('pr-arrival').oninput=show;show();
  }
  function outlook(d) {
    const date=dateOf(d), locations=sites(), city=T.city(d);
    const site=state().weatherSites[d]??locations.indexOf(city), place=locations[site]||city;
    const local=S.trip.sample!==false && !S.trip.editedCities && S.trip.zone==='Asia/Tokyo';
    const sampleDay=(Date.parse(date)-Date.parse('2027-02-08'))/86400000+1;
    const missing=!local || site<0 || site>=6 || sampleDay<1 || sampleDay>8;
    const f=missing?null:forecast(site,sampleDay);
    const stale=['offline','error','quota'].includes(S.scenario), loading=S.scenario==='loading';
    const far=sampleDay>6 || S.scenario==='empty';
    const label=f?{snow:t('雪','雪'),cloud:t('阴','曇り'),sun:t('晴','晴れ')}[f.symbol]:'';
    const stamp=stale?'05:20':state().updates[site+'-'+d]||'07:00';
    return {site,place,local,missing,f,stale,far,loading,label,stamp};
  }
  T.prepSummary=(day=S.day)=>{
    const {place,f,stale,far,loading,label,stamp}=outlook(day);
    const weather=!f||far||loading?'':(stale?t('缓存 ','前回 '):'')+label+' '+f.values[2]+'° · '+t('日落 ','日没 ')+clock(f.set);
    const weatherDetail=weather && [place,label,f.values[2]+'°C',t('降水','降水')+' '+f.chance+'%',
      t('日出','日の出')+' '+clock(f.rise),t('日落','日没')+' '+clock(f.set),
      (stale?t('缓存','前回'):t('更新','更新'))+' 02/08 '+stamp+' JST'].join(' · ');
    return {weather,weatherDetail,items:state().items.map(i=>({name:text(i.name),kind:i.kind,done:complete(i),due:due(i),time:i.time}))};
  };
  page('weather',()=>{
    const p=state(), d=days().includes(S.day)?S.day:1;
    const {site,place,local,missing,f,stale,far,loading,label,stamp}=outlook(d);
    const status={offline:t('离线 · 上次预报','オフライン · 前回の予報'),error:t('更新失败 · 上次预报','更新失敗 · 前回の予報'),
      quota:t('天气额度已用完 · 暂停更新','利用枠を使い切ったため更新を停止中'),loading:t('正在查询预报…','予報を取得中…')};
    const update=()=>{S.scenario='normal';p.updates[site+'-'+d]='09:41';render(); toast(t('预报已更新','予報を更新しました'));};
    const choose=()=>sheet(t('预报位置','予報地点'),card(join(sites().map((v,i)=>row(v,i===site?'✓':'',()=>{p.weatherSites[d]=i;close();render();},
      !local||i<4?'globe':'pin',!local?'':i<4?t('市中心估算','市中心部の推定'):i===6?t('缺少独立坐标','独自の座標なし'):t('自选地点','指定地点'))))));
    const controls=`<div class="pr-days">${join(days().map(n=>`<button aria-pressed="${d===n}" ${act(()=>{S.day=n;render();})}>D${n}<small>${short(dateOf(n))}</small></button>`))}</div>`;
    const badge=missing||far||loading?'':`<div class="pr-forecast"><strong>${f.values[2]}°</strong><div>${icon(f.symbol,30)}
      <b>${label} · ${f.low}° / ${f.high}°</b>
      <span>${t('降水概率','降水確率')} ${f.chance}%</span></div></div>`;
    const artBox='<div class="pr-weather-art">'+art(missing?'empty':site===4||site===1?'canal':'cover')+'</div>';
    const info=`<div class="pr-sky-info"><small>${dateOf(d)} · ${esc(S.trip.zone)}</small><b>${esc(place)}</b>${badge}</div>`;
    const hero=`<div class="pr-sky">${S.theme==='journal'?info+artBox:artBox+info}</div>`;
    const weather=missing?card(row(local && site===6?t('缺少独立坐标','独自の座標なし'):t('暂无天气与日照资料','天気・日照データなし'),'',null,'cloud')):
      (!far && status[S.scenario]?(loading?'<div class="pr-loading-status" role="status">'+icon('cloud')+status.loading+'</div>':warn(status[S.scenario]))+(S.scenario==='quota'?more(t('服务用量','利用状況'),()=>go('usage'),'chart'):loading?btn(t('显示结果','結果を表示'),update,'link demo-only','refresh'):more(t('重试','再試行'),update,'refresh')):'')+
      (far?note(t('超出预报范围 · 临近出发再查','予報期間外 · 出発前に再確認')):loading?'<div class="pr-loading"></div>':
        card(graph(f)+note((site<4?t('市中心估算','市中心部の推定'):t('指定地点','指定地点'))+' · 02/08 '+stamp+' JST '+t('更新','更新'))))+
      section(t('当地日照 · 估算','現地の日照 · 推定'),card(daylight(f)+row(t('日落拍摄','夕日の撮影'),S.days[d].find(n=>n.id==='shoot-'+d)?.time||t('检查时间','時刻を確認'),()=>shooting(site,d,f),'camera')));
    return {title:t('天气与日照','天気と日照'),actions:sites().length>1?more(t('换地点','地点変更'),choose,'pin'):'',
      body:controls+hero+weather+card(row(t('对比晴雨方案','晴天・雨天プランを比較'),'D'+d,()=>go('alternatives',{day:d}),'layers')+
        row(t('查看当日行程','この日の旅程'),T.city(d),()=>go('plan',{day:d}),'route'))+
        (!missing&&!far&&!loading&&!stale?more(t('刷新预报','予報を更新'),update,'refresh'):''),
      mount(root){root.querySelector('.pr-days button[aria-pressed=true]')?.scrollIntoView({inline:'center',block:'nearest'});}};
  });

  // Illustrations are drawn in stamp coordinates, separately from any map position.
  const marks = [
    'M20 64H80M32 64Q48 48 49 25H51Q52 48 68 64M43 64L50 46L57 64M39 39H61V33H39ZM50 25V18M40 55H60M30 61H24V47H35V52M65 54V45H74V61M26 51H31M68 50H72M40 58L57 42M60 58L43 42',
    'M18 56L35 52H65L82 56M20 53V42L29 37L40 42V52M40 44L51 38L62 44V52M62 46L72 40L81 45V53M25 50V45H33V50M47 50V45H55V50M68 50V46H74V50M42 53L26 66M58 53L74 66M39 63H54M48 58H60M33 59H25M71 60H78M34 51V27M31 30H37L36 36H32ZM30 29L34 24L38 29',
    'M18 48L31 35L37 40L46 29L60 44L67 36L82 48M28 52C30 68 70 68 72 52M28 52C32 47 68 47 72 52Q50 61 28 52M39 47C45 40 32 38 40 30M50 46C58 36 42 35 50 24M61 47C69 40 55 37 63 30M32 66H68',
    'M20 55L28 42L35 44L48 29L53 34L65 30L81 55M21 61H46M50 61H78M31 65H61M25 56H76M32 54V46L40 40L48 46V54M48 54V46L56 40L64 46V54M36 53V48H43V53M52 53V48H59V53M64 35V23M59 28H69M69 53V43H73V53',
    'M27 65H73M30 65Q46 49 49 24H51Q54 49 70 65M40 65Q50 47 60 65M33 56H67M41 42H59M50 24V18M43 45L55 54M57 45L45 54M20 63V52H30V58M67 57V48H77V64',
    'M18 64H82M23 62V44H32V57H37V36H43V62M46 62V31H49V26H51V19M51 26H54V31H56V62M60 62V45H65V41H70V62M71 55H78V62M50 37V56M27 49V54M63 49V56',
    'M20 64H80M26 60L35 51L40 60M60 60L65 51L74 60M35 53Q45 48 50 25Q55 48 65 53ZM39 46Q47 40 50 24Q53 40 61 46M50 24V17M30 62V55M70 62V55M46 62V55H54V62M21 49L28 38L34 49M66 49L72 38L79 49'
  ];
  function stamp(i, date) {
    const objects=S.theme==='objects', ink=S.theme==='journal';
    const ticks=Array.from({length:40},(_,n)=>`<path transform="rotate(${n*9} 50 50)" d="M50 4v${n%5===0?5:2}"/>`).join('');
    const name=cities[i]||names()[i].slice(0,8), palette=['#236b74','#b44835','#51548a','#34714b','#9d5546','#446185','#92713b'];
    return `<svg viewBox="-2 -2 104 104" class="pr-stamp" aria-hidden="true" style="color:${ink||objects?palette[i%palette.length]:'var(--ink)'}">
      <g stroke="currentColor" fill="none" stroke-linecap="round" stroke-linejoin="round">
      ${objects?'<circle cx="50" cy="52" r="47" fill="#ad763c"/><circle cx="50" cy="49" r="47" fill="#f8d596" stroke="#b58042" stroke-width="2"/><circle cx="50" cy="49" r="41" fill="#fff8df" stroke="#fcf7de" stroke-width="3"/>':
        '<circle cx="50" cy="50" r="47" stroke-width="2.4"/><circle cx="50" cy="50" r="40.5" stroke-width=".8"/>'}
      <g stroke-width="1.35">${ticks}</g>
      <path d="${marks[i]||'M25 62H75M30 62V39L50 28L70 39V62M38 44H45V50H38ZM55 44H62V50H55ZM47 62V54H53V62'}" stroke-width="${objects?2.4:1.7}"/>
      <path d="M23 31v5m-2.5-2.5h5M75 29v6m-3-3h6M30 71H70"/>
      ${ink?'<circle cx="50" cy="50" r="44" stroke-width="3" stroke-dasharray=".4 4 1 7 .7 3" opacity=".4"/>':''}</g>
      <g text-anchor="middle" fill="currentColor" font-family="Georgia,serif" font-weight="700">
      <text x="50" y="20" font-size="7" letter-spacing=".55">${esc(name)}</text><text x="50" y="80" font-size="8" letter-spacing=".4">${esc(date)}</text></g></svg>`;
  }
  // Read-only historical fixtures stay outside the editable trip and its attachments.
  const previous = [
    {date:'2025-05-18',name:['法国春游','春のフランス'],zone:'Europe/Paris',days:[
      ['Tour Eiffel','Musée d’Orsay'],['Jardin du Luxembourg','Île de la Cité'],['Montmartre','Opéra Garnier']],spent:86300},
    {date:'2025-11-09',name:['纽约周末','週末のニューヨーク'],zone:'America/New_York',days:[
      ['Central Park','The Met'],['Brooklyn Bridge','DUMBO']],spent:72700},
    {date:'2026-08-22',name:['泰国夏日','夏のタイ'],zone:'Asia/Bangkok',days:[
      ['Wat Pho','Wat Arun'],['Lumphini Park','Yaowarat'],['Chatuchak','Ari']],spent:36800}
  ];
  const archive = i => previous[i-4];
  const cityFor = (id,d) => {
    const city=T.city(d);
    if(S.trip.sample===false || S.trip.editedCities) {
      const match=[['巴黎','パリ','Paris'],['纽约','ニューヨーク','New York'],['曼谷','バンコク','Bangkok']].findIndex(a=>a.includes(city));
      return match>=0?match+4:names().indexOf(city);
    }
    return ['park','tower','sapporo','hotel','airport'].includes(id)?0:
      ['bay','market','mountain'].includes(id)?3:['valley','onsen'].includes(id)?2:
      ['otaru','canal','cake','sushi','music','glass','lawson'].includes(id)?1:names().indexOf(city);
  };
  const counted = n => n.placeId && (['visited','arrived'].includes(n.status) || n.actualIn || (n.status==='done' && n.placeId));
  const knownDistance = {'airport/hotel':46.6,'park/tower':0.7,'hotel/sapporo':.56,'sapporo/otaru':33.8,'otaru/canal':.84,
    'canal/cake':.42,'cake/sushi':.35,'onsen/valley':1.1,'bay/mountain':4.5,'sapporo/airport':46.6};
  function reviewData() {
    const p=state(), plan=S.planData, version=plan?.versions.find(v=>v.id===plan.baseline)?.snap;
    const sample=S.trip.sample!==false && (S.phase==='after'||S.trip.ended) && S.scenario!=='empty';
    if(sample&&!p.departure){
      // Fixed departure edition, independent of later editing of the shared schedule.
      const plan=[['arrive airport 13:00','checkin hotel 14:30'],['park park 09:00','tower tower 10:10'],
        ['hotel hotel 08:30','sapporo sapporo 08:52','otaru otaru 09:25','canal canal 09:37','cake cake 10:43','sushi sushi 12:00'],
        [],['onsen onsen 09:00','valley valley 09:45'],['bay bay 14:00','mountain mountain 16:00'],['market market 08:00'],
        ['return sapporo 12:00','airport airport 13:00']];
      p.departure=Object.fromEntries(plan.map((rows,i)=>[i+1,rows.map(row=>{
        const [id,placeId,time]=row.split(' ');
        return {id:'n-'+id,placeId,time};
      })]));
    }
    const baseline=version?.days||(sample?p.departure:null);
    const visits=[], skipped=[], changes=[];
    let distance=0,unknown=0;
    for(const day of days()) {
      const list=(S.days[day]||[]).filter(n=>!n.anchor), draft=(baseline?.[day]||[]).filter(n=>n.placeId&&!n.anchor);
      // Explicit mock confirmations belong only to the completed Hokkaido sample.
      const records=list.filter(n=>n.placeId).map(n=>({...n,day}));
      if(sample)for(const original of p.departure[day]||[]){
        const n=records.find(o=>o.id===original.id);
        if(n && n.status==='planned' && !n.actualIn) {
          if(original.id==='n-tower')n.status='skipped';
          else Object.assign(n,{status:'visited',actualIn:({'n-canal':'09:41','n-cake':'10:49','n-sushi':'11:54'})[n.id]||original.time});
        }
      }
      if(sample && day===3 && !records.some(n=>n.placeId==='lawson'))records.splice(4,0,{id:'pr-stop',placeId:'lawson',day,time:'10:32',actualIn:'10:32',status:'visited'});
      const actual=records.filter(n=>n.status!=='skipped' && counted(n));
      const skip=records.filter(n=>n.status==='skipped');
      visits.push(...actual);skipped.push(...skip);
      changes.push({day,draft,actual,skip});
      for(let i=1;i<list.length;i++) {
        const km=knownDistance[list[i-1].placeId+'/'+list[i].placeId];
        if(km)distance+=km;else unknown++;
      }
    }
    const unique=[...new Set(visits.map(n=>n.placeId))];
    const cities=[...new Set(visits.map(n=>cityFor(n.placeId,n.day)))].filter(i=>i>=0);
    return {visits,skipped,changes,unique,cities,baseline,distance,unknown,baseDate:version?.start||S.trip.start};
  }
  const cityDate = (i,r) => {
    const visit=r.visits.find(n=>cityFor(n.placeId,n.day)===i);
    return visit?dateOf(visit.day):archive(i).date;
  };
  function stamps(indices,r) {
    return `<div class="pr-stamps">${join(indices.map(i=>{
      const date=cityDate(i,r);
      return `<button ${act(()=>citySheet(i,r))}>${stamp(i,date.slice(2).replaceAll('-','.'))}<b>${esc(names()[i])}</b></button>`;
    }))}</div>`;
  }
  function citySheet(i,r) {
    const date=cityDate(i,r), old=archive(i), current=r.cities.includes(i);
    const list=r.visits.filter(n=>cityFor(n.placeId,n.day)===i);
    const photos=state().photos.filter(o=>o.place && !o.day
      ? list.some(n=>n.placeId===o.place)
      : o.day && cityFor(o.place,o.day)===i);
    const openArchive=()=>go('prepareArchive',{city:i});
    sheet(names()[i],`<div class="pr-souvenir">${stamp(i,date.slice(2).replaceAll('-','.'))}<div><b>${esc(names()[i])}</b><small>${date}</small></div></div>`+
      (current?card(row(title(),date,()=>go('review'),'book'))+
        (photos.length?tiles(photos):note(t('还没有关联照片','写真はまだありません')))+
        card(join(list.map(n=>row(T.name(n.placeId),'D'+n.day,()=>go('place',{id:n.placeId}),'pin',n.actualIn||n.time)))):'')+
      (old?card(row(text(old.name),old.date,openArchive,'history'))+tiles([{archive:i}],true):''),
      main(t('查看旅行','旅行を見る'),current?()=>go('review'):openArchive,'book'));
  }
  function archiveArt(i) {
    const colors=[['#dfb599','#f9d788','#80413b'],['#9bb9cd','#ffdfb1','#294665'],['#acd8c9','#fcd681','#345f52']][i-4];
    const [sky,sun,ink]=colors;
    const blocks=Array.from({length:18},(_,k)=>`<rect x="${k*18}" y="${94-(k%4)*7}" width="16" height="50"/>`).join('');
    return `<svg aria-hidden="true" viewBox="0 0 320 156" preserveAspectRatio="xMidYMid slice">
      <rect width="320" height="156" fill="${sky}"/><circle cx="225" cy="54" r="36" fill="${sun}"/>
      <g fill="${ink}" opacity=".32">${blocks}</g>
      <path transform="translate(52 -27) scale(2.2)" stroke="${ink}" stroke-width="2" fill="${sky}" stroke-linejoin="round" d="${marks[i]}"/>
      <path d="M0 116H320V156H0Z" fill="${ink}"/><path d="M155 122h112m-76 6h99m-85 9h31m-85 9h79M20 124h72m-32 14h39M32 150h48" stroke="${sun}" stroke-width="2" stroke-linecap="round"/>
    </svg>`;
  }
  page('prepareArchive',()=>{
    const i=archive(S.params.city)?S.params.city:4, old=archive(i), end=shift(old.date,old.days.length-1);
    return {title:text(old.name),body:
      '<div class="pr-archive">'+tiles([{archive:i}],true)+'</div>'+
      '<div class="pr-souvenir">'+stamp(i,old.date.slice(2).replaceAll('-','.'))+
        '<div><b>'+names()[i]+'</b><small>'+old.date+' – '+short(end)+'</small><small>'+old.zone+'</small></div></div>'+
      section(t('已到访','訪問済み'),card(join(old.days.map((places,index)=>row('D'+(index+1)+' · '+short(shift(old.date,index)), '',null,'pin',places.join(' → '))))))+
      card(row(t('本人承担','自分の負担'),yen(old.spent),null,'wallet'))};
  });

  const world='M12 37L28 22 50 19 63 25 80 16 104 22 94 32 113 37 95 47 87 44 78 54 70 61 77 66 75 74 63 68 48 60 42 47 33 39 19 43ZM79 74L92 70 106 78 122 86 115 99 105 102 98 118 90 132 85 122 87 104 78 95 74 83ZM102 14L125 9 142 14 134 24 117 32 109 24ZM141 60L155 53 178 59 187 75 199 78 187 91 184 106 169 117 163 107 157 85 143 83 136 73ZM146 51L150 40 159 37 164 25 171 20 173 34 187 30 200 21 223 22 231 17 252 23 261 19 286 28 304 27 298 38 286 36 278 48 265 49 254 61 245 62 240 72 245 81 236 78 229 67 221 70 213 82 208 68 194 60 198 71 190 70 179 55 168 50 159 48ZM250 97L266 92 279 87 289 103 285 113 276 117 264 110 249 114 244 107ZM238 82L254 87 260 91 247 90ZM267 57L275 49 274 56 268 61ZM294 118L304 111 300 120 293 124ZM138 41L142 36 144 45 137 47Z';
  const island='M108 18L130 32 141 50 173 67 201 74 223 66 247 48 239 75 251 89 272 84 244 101 217 105 203 116 190 112 159 143 136 127 113 119 101 127 87 119 65 121 56 134 70 146 91 146 100 162 82 154 67 162 55 157 44 177 35 163 45 141 39 120 59 104 51 88 75 92 91 78 90 58 99 56 94 37Z';
  function mapArt(r,regional) {
    const japan=regional, pts=japan?[[105,91],[75,81],[104,120],[64,151]]:[[270,53],[270,53],[270,53],[270,53],[153,41],[91,48],[236,75]];
    const northern=r.cities.filter(i=>i<4);
    const ids=japan?northern:[...northern.slice(0,1),...(S.page==='footprints'?[4,5,6]:r.cities.filter(i=>archive(i)))],height=japan?186:144;
    const pattern=Array.from({length:8},(_,i)=>`M${i*45} 0q-20 ${height/2} 0 ${height} M0 ${i*24}h320`).join(' ');
    return `<div class="pr-map"><svg viewBox="0 0 320 ${height}" aria-hidden="true"><path d="${pattern}" fill="none" stroke="currentColor" opacity=".1" stroke-width=".7"/>
      <path d="${japan?island:world}" fill="currentColor" opacity=".24" stroke="currentColor" stroke-width="1.4" ${S.theme==='journal'?'stroke-dasharray="3 2"':''}/>
      ${japan?'<path d="M112 45l18 18 9-6 24 24 12-11 24 21m-57 15 8-14 9 11 6-5 8 6" fill="none" stroke="currentColor" opacity=".28"/><text x="180" y="152" letter-spacing="2" font-size="11" fill="currentColor">HOKKAIDO</text>':''}
      <path d="M28 23l-6 16 6-4 6 4Z" fill="currentColor"/><text x="28" y="19" font-size="9" text-anchor="middle" fill="currentColor">N</text></svg>
      ${join(ids.map(i=>{
        const [x,y]=pts[i],cluster=!japan&&i<4;
        return `<button class="pr-pin" aria-label="${esc(cluster?t('北海道','北海道'):names()[i])}" style="left:${x/3.2}%;top:${100*y/height}%"
          ${act(()=>{if(cluster){state().region='north';if(S.page==='footprints')render();else go('footprints');}else citySheet(i,r);})}>
          <b>${cluster?northern.length:S.theme==='objects'?icon('star',13):i+1}</b></button>`;
      }))}</div>`;
  }
  page('footprints',()=>{
    const p=state(), r=reviewData(), northern=r.cities.filter(i=>i<4), north=northern.length>0 && p.region==='north';
    const ids=north?northern:[...new Set([...r.cities,4,5,6])];
    return {title:t('世界足迹','世界の足あと'),
      body:wrap(chip(t('世界','世界'),!north,()=>{p.region='world';render();})+(northern.length?chip('北海道',north,()=>{p.region='north';render();}):''))+
        mapArt(r,north)+note(t('手动确认的城市 · 示意图','訪問を確認した都市 · 概略図'))+
        section(t('城市印章','都市のスタンプ')+' · '+ids.length,stamps(ids,r))+
        section(t('到访记录','訪問履歴'),card(join(ids.map(i=>row(names()[i],cityDate(i,r),()=>citySheet(i,r),'pin',r.cities.includes(i)?title():text(archive(i).name))))))};
  });

  function picture(o) {
    if(o.archive)return archiveArt(o.archive);
    return o.src?`<img src="${esc(o.src)}" alt="">`:art(o.art);
  }
  function photoLabel(o) {
    return [o.day?'D'+o.day:title(),o.place?T.name(o.place):o.day?T.city(o.day):''].filter(Boolean).join(' · ');
  }
  function tiles(list,old=false) {
    return `<div class="pr-tiles">${join(list.map((o,i)=>`<button aria-label="${esc(old?t('旅行照片','旅の写真'):photoLabel(o))}" ${act(()=>old?sheet(t('旅行照片','旅の写真'),'<div class="pr-large">'+picture(o)+'</div>'):photoSheet(o))}>
      ${picture(o)}${old?'':'<span>'+esc(photoLabel(o))+'</span>'}</button>`))}</div>`;
  }
  function photoSheet(o,add=false) {
    const p=state(), options=days().map(d=>[d,'D'+d+' · '+short(dateOf(d))+' '+T.city(d)]);
    sheet(add?t('添加照片','写真を追加'):t('整理照片','写真の整理'),
      '<div class="pr-large">'+picture(o)+'</div>'+
      select(t('关联日期','関連する日付'),'day',[['',t('整趟旅行','旅行全体')],...options],o.day||'')+
      select(t('关联地点','関連する場所'),'place',[['',t('无','なし')],...Object.keys(S.places).map(id=>[id,T.name(id)])],o.place||'')+
      tick('cover',t('用作回顾封面','表紙に使用'),p.photos[p.cover]===o || !p.photos.length)+
      (!add?wrap(more(t('导出','書き出す'),()=>share(o),'share')+danger(row(t('移出相册','アルバムから外す'),'',()=>ask(t('移出相册？','写真を外しますか？'),t('取消本次旅行中的照片关联，保留设备原图。','今回の旅行との関連を解除します。端末の原本は残ります。'),t('移出','外す'),()=>{
        const cover=p.photos[p.cover];p.photos.splice(p.photos.indexOf(o),1);p.cover=Math.max(0,p.photos.indexOf(cover));done();
      },true),'trash'))):''),
      save(()=>{
        o.day=+read('day');o.place=read('place');
        if(add){p.photos.push(o);leaveEmpty();}
        if(checked('cover'))p.cover=p.photos.indexOf(o);
        else if(p.photos[p.cover]===o && p.photos.length>1)p.cover=p.cover===0?1:0;
        done();
      }));
  }
  function newPhoto() {
    sheet(t('选择照片','写真を選択'),`<label class="btn pr-file">${icon('image')}${t('选择本机照片','端末から写真を選択')}<input id="pr-photo" type="file" accept="image/png,image/jpeg,image/webp"></label>`+
      section(t('示例相册','サンプル写真'),`<div class="pr-tiles">${join(['plane','hotel','canal','cover'].map((v,i)=>
        `<button class="demo-only" aria-label="${t('示例照片','サンプル写真')} ${i+1}" ${act(()=>photoSheet({art:v,day:S.day},true))}>${art(v)}</button>`))}</div>`));
    document.getElementById('pr-photo').onchange=e=>{
      const file=e.target.files[0];
      if(file)photoSheet({src:URL.createObjectURL(file),day:S.day},true);
    };
  }
  const share = o => go('share',{scope:'review',preset:'review',format:'pdf',...(o?{day:o.day,photo:state().photos.indexOf(o)}:{})});
  page('preparePhotos',()=>{
    const p=state();
    return {title:t('旅行照片','旅の写真')+' · '+p.photos.length, actions:more(t('添加','追加'),newPhoto,'add'),
      body:p.photos.length?tiles([p.photos[p.cover],...p.photos.filter((_,i)=>i!==p.cover)]):card(row(t('添加第一张照片','最初の写真を追加'),'',newPhoto,'image')),
      foot:p.photos.length?main(t('选择照片并导出','写真を選んで書き出す'),()=>share(),'share'):''};
  });

  function cover(r) {
    const p=state(), photos=[p.photos[p.cover],...p.photos.filter((_,i)=>i!==p.cover)].filter(Boolean);
    const album=`<button class="pr-album" aria-label="${t('旅行照片','旅の写真')}" ${act(()=>go('preparePhotos'))}>
      ${photos.length?join(photos.slice(0,3).map(o=>'<span>'+picture(o)+'</span>')):'<span>'+art('empty')+'</span>'}</button>`;
    const dates=`<div class="pr-title"><small>${S.trip.start.replaceAll('-','.')} — ${short(S.trip.end)}</small><b>${esc(title())}</b></div>`;
    const stats=`<div class="pr-stats">${join([[days().length,t('天','日')],[r.cities.length,t('城市','都市')],[r.unique.length,t('到访地点','スポット')],[r.visits.length,t('到访次数','訪問回数')]]
      .map(([v,label])=>`<div><strong>${v}</strong>${label}</div>`))}</div>`;
    return `<div class="pr-cover">${S.theme==='magazine'?album+dates+stats:S.theme==='journal'?dates+album+stats:album+stats+dates}</div>`;
  }
  function comparison(day) {
    const {draft,actual,skip}=day;
    const open=n=>()=>go('place',{id:n.placeId});
    const lines=draft.map(n=>{
      const visit=actual.find(a=>a.id===n.id);
      const result=visit?t('已到访','訪問済み'):skip.some(a=>a.id===n.id)?t('跳过','スキップ'):t('未确认','未確認');
      return row(n.frozen?.[S.lang]||T.name(n.placeId),result,open(n),visit?'check':'clock',
        (n.time||'—')+' → '+(visit?.actualIn||'—'));
    });
    const extra=actual.filter(n=>!draft.some(o=>o.id===n.id));
    sheet('D'+day.day+' · '+T.city(day.day),note(t('原计划 → 确认到达时刻','出発時の予定 → 到着記録'))+
      card(join(lines)||note(t('没有原计划项目','当初の予定なし')))+
      (extra.length?section(draft.length?t('临时加入','当日追加'):t('已到访','訪問済み'),card(join(extra.map(n=>row(T.name(n.placeId),n.actualIn||'—',open(n),'plus'))))):''),
      main(t('打开这一天','この日の旅程'),()=>{S.day=day.day;go('plan',{day:day.day});},'calendar'));
  }
  page('prepareCompare',()=>{
    const r=reviewData();
    return {title:t('计划与到访','旅程と訪問記録'),actions:more(t('版本','履歴'),()=>go('versions'),'history'),
      body:(r.baseline?note(t('出发时原计划','出発時の旅程')+' · '+r.baseDate):warn(t('尚无出发版本，只显示确认到访。','出発時の版がないため、確認済みの訪問のみ表示します。')))+
        card(join(r.changes.map(day=>{
          const extras=day.actual.filter(a=>!day.draft.some(n=>n.id===a.id)).length;
          return row('D'+day.day+' · '+T.city(day.day),(r.baseline?day.draft.length:'—')+' → '+day.actual.length,()=>comparison(day),'calendar',
            [day.skip.length?t('跳过 ','スキップ ')+day.skip.length:'',r.baseline&&extras?t('临时加入 ','追加 ')+extras:''].filter(Boolean).join(' · ')||short(dateOf(day.day)));
        })))+section(t('移动距离','移動距離'),card(row(t('计划区间估算','計画区間の推定'),r.distance?r.distance.toFixed(1)+' km':'—',()=>go('map'),'route',r.unknown?t(r.unknown+' 段缺数据',r.unknown+' 区間は不明'):'')))};
  });
  const basis = () => ({mine:t('本人承担','自分の負担'),paid:t('本人实付','自分の支払'),group:t('全团','全員')})[S.budgetMode];
  const original = () => S.trip.sample!==false && S.moneyData?.kind!=='pair' && S.phase!=='before'?143000:null;
  function expenses() {
    const orig=original(), max=Math.max(orig||0,S.spent,S.trip.budget||0,1);
    const line=(v,label)=>`<div class="pr-cost"><div>${label}<strong>${v==null?'—':yen(v)}</strong></div>
      <div class="pr-meter"><i style="width:${Math.max(0,v/max*100)}%"></i></div></div>`;
    return card(note(basis())+line(S.spent,t('实际净支出','実際の支出'))+line(orig,t('出发时估算','出発時の見積り'))+
      row(t('预算剩余','予算残高'),S.trip.budget?yen(S.trip.budget-S.spent):'—',()=>go('budget'),'wallet')+
      (orig?row(t('比原计划','当初との差額'),(S.spent>orig?'+':'')+yen(S.spent-orig)):''));
  }
  page('prepareReport',()=>{
    const pass=S.bookingData?.pass,used=pass?.uses.filter(u=>u.used), extra=used?used.reduce((sum,u)=>sum+(+u.fare)-(+u.extra),0)-pass.total:-1200;
    return {title:t('费用回顾','旅費の振り返り'),body:expenses()+
      section(t('费用明细','内訳'),card(row(t('分类与预算','カテゴリ別予算'),basis(),()=>go('budget'),'chart')+
        row(t('按日查看','日別明細'),'',()=>go('ledger'),'calendar')+row(t('区域与地点','エリア・スポット'),'',()=>go('costMap'),'map')+
        row(t('同行人均与个人承担','一人あたり・個人負担'),S.budgetMode==='group'?yen(Math.round(S.spent/(S.trip.people||2))):'',()=>go('split'),'people')+
        (pass||S.trip.sample!==false?row(t('周游券节省额','パスの節約額'),used?.some(u=>u.fare==='')?t('缺票价','運賃不明'):yen(extra),()=>go('pass'),'ticket'):'')+
        row(t('退款记录','返金履歴'),'',()=>go('refund'),'history')))};
  });
  const favorites = () => Object.values(S.places).filter(o=>o.liked);
  function placesSheet(missed,r) {
    const list=missed?favorites().filter(o=>!r.unique.includes(o.id)):
      Object.values(S.places).filter(o=>r.unique.includes(o.id) && (S.placesData?.details[o.id]?.loved ?? o.id==='cake'));
    sheet(missed?t('没去成的收藏','行けなかった場所'):t('喜欢的店与景点','お気に入りの店・スポット'),
      card(join(list.map(o=>row(T.name(o.id),names()[cityFor(o.id,r.visits.find(n=>n.placeId===o.id)?.day||1)],()=>go('place',{id:o.id}),o.icon)))||note(t('暂无地点','該当する場所はありません'))),
      main(t('打开收藏','保存リストを見る'),()=>go('favorites'),'heart'));
  }
  T.reviewBody=()=>{
    const r=reviewData();
    return cover(r)+
      section(t('城市印章','都市のスタンプ'),r.cities.length?stamps(r.cities,r):note(t('尚无确认到访的城市','訪問を確認した都市はありません')),
        more(t('世界足迹','世界地図'),()=>go('footprints'),'globe'))+
      (r.cities.some(i=>i<7)?mapArt(r,r.cities.every(i=>i<4)):'')+
      (r.cities.some(i=>i>=7)?note(t('未定位的城市仅展示印章','位置情報のない都市はスタンプのみ表示')):'')+
      card(row(t('原计划与到访','当初の予定と訪問'),r.distance?t('约 ','約 ')+r.distance.toFixed(1)+' km':'',()=>go('prepareCompare'),'route',
        t('计划距离 · 跳过 ','計画距離 · スキップ ')+r.skipped.length))+
      section(t('费用回顾','旅費の振り返り'),expenses(),more(t('明细','内訳'),()=>go('prepareReport'),'chart'))+
      section(t('留在旅途','旅の記録'),card(row(t('喜欢的店与景点','お気に入りの店・スポット'),'',()=>placesSheet(false,r),'heart')+
        row(t('没去成的收藏','行けなかった場所'),'',()=>placesSheet(true,r),'pin')+
        row(t('旅行照片','旅の写真'),String(state().photos.length),()=>go('preparePhotos'),'camera')+
        row(t('生成回顾 PDF','振り返り PDF を作成'),'',()=>share(),'file')+row(t('复制旅行','旅を複製'),'',()=>go('copy'),'copy')));
  };
  page('review',()=>({title:t('旅行回顾','旅の振り返り'),body:T.reviewBody(),actions:more(t('分享','共有'),()=>share(),'share')}));

  const options = () => [t('每日行程','日ごとの旅程'),t('收藏地点','保存した場所'),t('交通安排','交通手段'),t('住宿候选','宿泊候補'),
    t('待办与行李','タスクと荷物'),t('预算与口径','予算と集計方法'),t('提醒设置','通知設定')];
  function copyCandidates(start,end,scope) {
    if(!scope[2] && !scope[3])return [];
    const me=T.members()[0];
    const delta=(Date.parse(start)-Date.parse(S.trip.start))/86400000;
    const move=d=>shift(d,delta);
    const candidates=[];
    for(const o of T.bookDB().orders) {
      const ride=o.type==='transport';
      if(o.status==='cancel'||!(ride?scope[2]:o.type==='stay'&&scope[3]))continue;
      const candidate={id:'candidate-'+o.id,type:o.type,title:T.bookTitle(o),place:o.place,status:'intent',
        zone:o.zone||S.trip.zone,memberIds:[me.id],memberNames:{[me.id]:me.name},party:me.name,size:1,
        paid:0,linked:0,total:'',currency:o.currency,unit:'total',payer:'me',split:'even',remind:scope[6]?o.remind:'',history:[]};
      if(ride) {
        const legs=o.legs.filter(l=>move(l.date)>=start && move(l.end)<=end).map(l=>({
          mode:l.mode,date:move(l.date),end:move(l.end),time:l.time,arrive:l.arrive,from:l.from,to:l.to,
          fromId:l.fromId,toId:l.toId,tz:l.tz,tz2:l.tz2,state:'check'
        }));
        if(!legs.length)continue;
        Object.assign(candidate,{legs,date:legs[0].date,time:legs[0].time,end:legs.at(-1).end});
      } else {
        if(move(o.date)<start || move(o.end)>end)continue;
        Object.assign(candidate,{date:move(o.date),end:move(o.end),time:o.time,until:o.until,
          address:o.address,overrides:{},autoStart:false,autoEnd:false});
      }
      candidates.push(candidate);
    }
    return candidates;
  }
  function previewCopy() {
    const p=state(), start=read('start'),end=read('end'),name=read('title'),scope=options().map((_,i)=>checked('opt'+i));
    if(!start||!end||start>end||!name)return toast(t('请核对名称和起止日期','名前と開始日・終了日をご確認ください'));
    const count=1+(Date.parse(end)-Date.parse(start))/86400000;
    const schedule={},dayCities={},lines=[],held=[];
    const id='pr-copy-'+(p.copies.length+1)+'-'+(S.trip.id||'north');
    for(const day of days()) {
      const source=S.days[day].filter(n=>{
        if(n.anchor)return false;
        const type=n.booking && booking(n.booking)?.type;
        if(type==='stay'||['hotel','onsen'].includes(n.placeId))return scope[3];
        if(type==='transport'||['airport','sapporo','otaru'].includes(n.placeId))return scope[2];
        return scope[0];
      });
      const nodes=source.map((n,i)=>{
        const node={id:id+'-'+day+'-'+i,placeId:n.placeId,title:n.title,kind:n.kind,minutes:n.minutes,time:n.time,
          mode:scope[2]?n.mode:'walk',travel:scope[2]?n.travel:null,locked:false,status:'planned',cost:n.cost};
        if(scope[2] && i && n.manual?.from===source[i-1].id){
          const {mode,travel,fare,summary,distance,depart,arrive}=n.manual;
          node.manual={from:id+'-'+day+'-'+(i-1),mode,travel,fare,summary,distance,depart,arrive};
        }
        return node;
      });
      if(day>count)held.push(...nodes);
      else {
        schedule[day]=nodes;dayCities[day]=T.city(day);
        lines.push(row('D'+day+' · '+T.city(day),short(shift(start,day-1)),null,'calendar',nodes.map(n=>n.title||T.name(n.placeId)).join(' · ')||'—'));
      }
    }
    const tasks=scope[4]?p.items.map(i=>({...asTemplate(i),id:i.id})):[];
    const candidates=copyCandidates(start,end,scope);
    const relative=tasks.filter(i=>due(i,start));
    const saved=scope[1]?favorites().map(o=>o.id):[];
    const seed={name,start,end,dayCities,cities:S.trip.cities,zone:S.trip.zone,people:1,schedule,held,
      budget:scope[5]?S.trip.budget:null,basis:scope[5]?S.budgetMode:'mine',categories:scope[5]?{...S.trip.categories}:{},
      bookingData:{orders:candidates,files:[],seq:10,ic:'',loose:[]},
      prepareSeed:{tasks,saved,rules:scope[6]?structuredClone(p.rules):null}};
    sheet(t('核对新旅行','新しい旅行を確認'),note(esc(name)+' · '+start+' → '+end)+
      card(join(lines)+ (count>days().length?row(t('新增空白日','空き日を追加'),String(count-days().length)):'')+
        (held.length?row(t('超出日期，保留待安排','期間外・未配置に移動'),String(held.length)):'')+
        join(candidates.map(o=>row(o.title,t('候选','候補'),null,o.type==='stay'?'hotel':'ticket',o.date+' → '+o.end)))+
        row(t('收藏','保存済み'),String(saved.length))+row(t('未完成清单','未完了の項目'),String(tasks.length),null,'list',relative.slice(0,2).map(i=>text(i.name)+' '+short(due(i,start))).join(' · '))+
        row(t('预算','予算'),seed.budget==null?t('未设置','未設定'):yen(seed.budget))+row(t('时区','タイムゾーン'),seed.zone))+
      warn(t('请复核营业日、班次和空房。提醒暂停，交通与住宿仅作候选。不带付款、预留、原票、预约号、已订或到访状态。','営業日・時刻表・空室を再確認してください。通知は停止し、交通と宿泊は候補に戻します。支払・取り置き・チケット・予約番号・予約と訪問の実績は引き継ぎません。')),
      main(t('创建新旅行','新しい旅行を作成'),()=>{
        leaveEmpty();
        const created=T.addTrip(seed);
        p.copies.unshift(created.id);
        done(t('已创建新旅行','旅行を作成しました'));
        sheet(created.name,note(created.start+' → '+created.end)+card(
          row(t('未完成清单','未完了の項目'),String(tasks.length))+
          row(t('交通与住宿候选','交通・宿泊の候補'),String(candidates.length))+
          row(t('已付','支払済み'),yen(0))+row(t('有效票','有効なチケット'),'0')+
          (held.length?row(t('待安排','未配置'),'',null,'list',held.map(n=>n.title||T.name(n.placeId)).join(' · ')):'')),
          main(t('打开新旅行','新しい旅行を開く'),()=>T.openTrip(created.id),'book'));
      },'copy'));
  }
  page('copy',()=>{
    const start=shift(S.trip.start,365);
    const copies=state().copies.map(id=>T.activityInit().records.find(r=>r.id===id && !r.deleted && r.enabled)).filter(Boolean);
    return {title:t('复制旅行','旅を複製'),
      body:card(row(title(),short(S.trip.start)+' – '+short(S.trip.end),null,'copy')+
        input(t('新旅行名称','新しい旅行名'),'title',title()+t(' · 再访','・再訪'))+
        pair(input(t('开始日期','開始日'),'start',start,'date'),input(t('结束日期','終了日'),'end',shift(S.trip.end,365),'date')))+
        section(t('复制内容','複製する内容'),card(join(options().map((v,i)=>tick('opt'+i,v,i!==6)))))+
        (copies.length?section(t('已创建','作成済み'),card(join(copies.map(r=>row(T.tripName(r),r.start,()=>T.openTrip(r.id),'copy'))))):''),
      foot:main(t('预览新旅行','新しい旅行を確認'),previewCopy,'copy')};
  });
})();

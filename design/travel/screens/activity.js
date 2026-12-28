(() => {
  const { S, t, esc, icon, act, go, back, render, toast, page, btn, row, card,
    section, chip, field, sheet, close, ask, art, yen } = T;
  const $ = name => document.getElementById('ac-' + name);
  const value = name => $(name).value.trim();
  const dayMs = 86400000;
  const diff = (a,b) => (Date.parse(a) - Date.parse(b)) / dayMs;
  const days = r => diff(r.end,r.start)+1;
  const dateAt = (r,d) => T.dateOf(d,r);
  const date = iso => iso.slice(5).replace('-','.');
  const period = r => r.start.replaceAll('-','.') + (r.end===r.start ? '' : ' – '+(r.end.slice(0,4)===r.start.slice(0,4) ? date(r.end) : r.end.replaceAll('-','.')));
  const length = r => days(r)===1 ? t('当天往返','日帰り') : t(days(r)+' 天 '+(days(r)-1)+' 夜',(days(r)-1)+' 泊 '+days(r)+' 日');
  const now = () => ({before:'2027-02-02',during:'2027-02-10',after:'2027-02-16'})[S.phase];
  const phase = r => r.ended || now()>r.end ? 'after' : now()<r.start ? 'before' : 'during';
  const today = r => Math.min(days(r),Math.max(1,diff(now(),r.start)+1));
  const onTrip = r => r.enabled && !r.deleted && phase(r)==='during';
  const dest = r => (r.cities||'').split(/[、,，/\n]+/).map(x=>x.trim()).filter(Boolean);
  const title = r => T.tripName(r);
  const city = (r,d) => T.city(d,r)||title(r);
  const basis = () => ({ mine:t('本人最终承担','自分の負担額'),paid:t('本人实际支付','自分の支払額'),group:t('全团总额','全員の合計') });
  const mode = r => r===S.trip && r.enabled ? S.budgetMode : r.basis;
  const money = (r,key='spent') => r===S.trip ? S[key] : r[key]||0;
  const schedule = r => r===S.trip ? S.days : r.schedule;
  const stops = (r,d) => schedule(r)?.[d] || [];
  const isItem = n => !n.anchor && n.status!=='skipped';
  const located = id => S.places[id]?.x!=null && S.places[id]?.y!=null;
  const mapped = n => isItem(n) && located(n.placeId);
  const items = r => Object.values(schedule(r)).flat().filter(isItem);
  function itemName(r,n) {
    if(n.booking && !n.released) {
      const db=r===S.trip?T.bookDB():data().sessions[r.id]?.bookingData;
      const order=db?.orders.find(o=>o.id===n.booking);
      if(order?.type==='stay') {
        const prefix=n.kind==='checkin'?t('入住','チェックイン'):n.kind==='checkout'?t('退房','チェックアウト'):
          n.id.endsWith('pickup')?t('取行李','荷物受取'):t('寄存','預け入れ');
        return prefix+' · '+T.bookTitle(order);
      }
      if(order?.localTitle) return T.bookTitle(order);
    }
    return n.title||T.name(n.placeId)||t('自由安排','自由時間');
  }
  const itemCount = list => {
    const k=list.filter(mapped).length;
    return k===list.length?t(k+' 个地点',k+' スポット'):t(list.length+' 项安排','予定 '+list.length+' 件');
  };
  const names = () => [t('小葵','葵'),t('小林','小林'),t('美咲','美咲')];
  const defaults = () => ({ sample:false, cities:'', dayCities:{}, people:1, friends:[], companions:[], memberSeq:0, budget:null, zone:'Asia/Tokyo', cover:'plane',
    transport:'train', departure:'08:30', stay:60, walk:20, basis:'mine', categories:{}, schedule:{},
    spent:0,due:0,estimate:0, day:1 });
  // The active roster is independent of the historical slots in the ledger.
  const friendId = i => 'friend-'+i;
  const labelMember = m => m.guest ? t('同行人 ','同行者 ')+m.guest : m.name;
  function members(r) {
    return [{id:'me',name:t('我','自分')},
      ...r.friends.map(i=>({id:friendId(i),name:names()[i]})),
      ...r.companions.map(m=>({id:m.id,name:labelMember(m)}))];
  }
  function resizeRoster(r) {
    const seats=Math.max(0,r.people-1-r.friends.length);
    let open=seats-r.companions.filter(m=>!m.guest).length;
    r.companions=r.companions.filter(m=>!m.guest || open-- > 0);
    while(r.companions.length<seats) {
      const guest=++r.memberSeq;
      r.companions.push({id:'guest-'+guest,guest});
    }
    r.people=1+r.friends.length+r.companions.length;
  }
  function setMembers(list) {
    const r=S.trip, friends=[], companions=[];
    for(const {id,name} of list) {
      if(id==='me') continue;
      const i=names().findIndex((_,i)=>friendId(i)===id);
      if(i!==-1) friends.push(i);
      else if(id.startsWith('guest-')) companions.push({id,guest:Number(id.slice(6))});
      else companions.push({id,name});
    }
    Object.assign(r,{friends,companions,people:list.length});
  }
  function data() {
    if (!S.activityData) {
      const first = S.trip;
      Object.assign(first, { ...defaults(), id:'north', sample:true, localName:'北海道 冬の旅', cover:'cover', schedule:S.days, day:S.day, spent:S.spent, due:S.due, estimate:S.estimate, cities:'札幌、小樽、登別、函館',
        people:2, friends:[1], hasTrip:true, reserve:35000, basis:S.budgetMode, ...first });
      S.activityData = { records:[first,
        {...defaults(), id:'snow',name:'札幌滑雪周末',localName:'札幌スキー週末',start:'2027-02-10',end:'2027-02-11',
          budget:30000,spent:8200,reserve:5000,people:2,friends:[1],cities:'札幌',basis:'paid'},
        {...defaults(),id:'past',name:'秋日野餐',localName:'秋のピクニック',start:'2026-10-10',end:'2026-10-10',spent:5600,ended:true},
        {...defaults(),id:'bin',name:'新年聚餐',localName:'新年会',start:'2027-01-06',end:'2027-01-06',spent:12800,deleted:true}],
        home:'north', enhanced:false, defaultId:null, seq:0, sessions:{},
        get deleted(){ return !!S.trip.deleted; } };
    }
    return S.activityData;
  }
  const records = () => data().records;
  const byId = id => records().find(r=>r.id===id);
  const localKeys=['planData','bookingData','prepareData','moneyData','moneyUnbooked'];
  function addTrip(seed) {
    const a=data();
    if(!seed.name?.trim() || !seed.start || !seed.end || seed.start>seed.end) throw new Error(t('请核对旅行名称和起止日期','旅行名と日付を確認してください'));
    const r={...defaults(), ...seed, id:'ac'+(++a.seq), enabled:seed.enabled!==false, sample:false, created:true};
    r.hasTrip=r.enabled;
    r.schedule=Object.fromEntries(T.dayList(r).map(d=>[d,r.schedule?.[d]||[]]));
    resizeRoster(r);
    a.records.unshift(r);
    if(r.bookingData) {
      a.sessions[r.id]={bookingData:r.bookingData};
      delete r.bookingData;
    }
    return r;
  }
  function select(r) {
    if(S.trip===r) return r;
    const sessions=data().sessions, old=sessions[S.trip.id]={}, incoming=sessions[r.id]||{};
    Object.assign(S.trip,{schedule:S.days,day:S.day,spent:S.spent,due:S.due,estimate:S.estimate,basis:mode(S.trip)});
    for (const key of localKeys) old[key]=S[key];
    const places=S.placesData;
    old.saved=Object.values(S.places).filter(p=>p.liked).map(p=>p.id);
    const saved=incoming.saved||r.prepareSeed?.saved||[];
    for (const p of Object.values(S.places)) p.liked=saved.includes(p.id);
    if(places) {
      places.favorites=[...saved];
      old.filter=places.filters.trip;places.filters.trip=incoming.filter||{};
      old.groups=places.groups.trip;places.groups.trip=incoming.groups||[];
      old.map=places.map;
      places.map=incoming.map||{layers:{...old.map.layers},panel:'plan',height:36,days:[r.day],day:r.day,zoom:1,x:192,y:170,selected:'',scroll:0};
    }
    S.trip=r;S.days=r.schedule;
    for(const d of T.dayList(r)) S.days[d] ||= [];
    Object.assign(S,{day:r.day,spent:r.spent,due:r.due,estimate:r.estimate,budgetMode:r.enabled?r.basis:'paid'});
    for(const key of localKeys) S[key]=incoming[key];
    return r;
  }
  T.activityInit=data;
  T.members=()=>{data();return members(S.trip);};
  T.setMembers=list=>{data();setMembers(list);};
  T.addTrip=addTrip;
  T.selectTrip=id=>select(byId(id));
  T.openTrip=id=>showTrip(byId(id));
  T.removeCreatedTrip=id=>{
    const a=data(), r=byId(id);
    if(!r?.created) return false;
    if(S.trip===r) select(a.records.find(x=>x!==r&&!x.deleted)||byId('north'));
    if(a.defaultId===id) a.defaultId=null;
    clearHome(r);delete a.sessions[id];
    a.records.splice(a.records.indexOf(r),1);
    return true;
  };
  const showTrip = r => { select(r); go(r.enabled?'overview':'acOrdinary',{id:r.id}); };
  const nav = (id,params={}) => () => go(id,params);
  const openDay = (d,id='plan',params={}) => { S.day=d; go(id,{day:d,...params}); };
  const save = fn => btn(t('保存','保存する'),fn,'btn primary','check');
  const jump = (label,id,ico,params={},val='') => row(label,val,nav(id,params),ico);
  const action = (cl,fn,html,label='') => '<button type="button" class="ac-tap ac-'+cl+'" '+act(fn)+(label?' aria-label="'+esc(label)+'"':'')+'>'+html+'</button>';
  const pair = (a,b) => '<div class="ac-pair">'+a+b+'</div>';
  const line = (a,b) => '<div class="ac-line"><span>'+esc(a)+'</span><b>'+esc(b)+'</b></div>';
  const consequence = msg => '<p class="core-consequence">'+esc(msg)+'</p>';
  const dangerRow = (label,fn,ico) => row(label,'',fn,ico).replace('class="row','class="row is-danger');
  const note = msg => '<div class="ac-note">'+esc(msg)+'</div>';
  const more = () => btn(t('更多','その他'),nav('menu'),'link','more');
  const status = (label,ico,fn) => action('status',fn,icon(ico,17)+ '<span>'+esc(label)+'</span>'+icon('right',16));
  const retry = () => { S.scenario='normal'; render(); };
  function notice() {
    switch(S.scenario) {
      case 'loading': return action('loading',retry,'<i></i><i></i><i></i><span>'+esc(t('正在载入 · 查看本机记录','読み込み中 · 端末の記録を見る'))+'</span>');
      case 'offline': return status(t('离线 · 已保存的资料可用，重新连接','オフライン · 保存済みの資料を表示中。再接続'), 'cloud',retry);
      case 'error': return status(t('更新失败 · 保留上次记录，重试','更新失敗 · 前回の記録を表示中。再試行'),'refresh',retry);
      case 'quota': return status(t('附近搜索额度已用完 · 查看用量','周辺検索の上限に到達 · 使用量を見る'),'alert',nav('usage'));
      case 'denied': return status(t('通知权限未开启 · 管理提醒','通知が許可されていません · 通知設定'),'bell',nav('reminders'));
      default: return '';
    }
  }
  function empty(msg,trigger) {
    return '<div class="ac-blank"><div>'+art('empty')+'</div><strong>'+esc(msg)+'</strong>'+trigger+'</div>';
  }
  const picture = r => '<div class="ac-art">'+(r.cover==='photo' && r.photo ? '<img alt="" src="'+esc(r.photo)+'">' : art(r.cover||'cover'))+'</div>';
  function counts(r) {
    if(S.scenario==='empty') return [0,0,'0/0',0];
    const current=r===S.trip, context=current?S:data().sessions[r.id];
    const db=current?T.bookDB():context?.bookingData;
    const items=current?T.prepSummary(S.day).items:null;
    const saved=current ? Object.values(S.places).filter(p=>p.liked).length : (context?.saved||r.prepareSeed?.saved||[]).length;
    return [db?.orders.length??(r.sample?6:0),saved,
      items?items.filter(i=>i.done).length+'/'+items.length:'0/0',
      db?.files.filter(f=>f.visible).length??0];
  }
  const planSummary = r => itemCount(items(r))+' · '+t(counts(r)[0]+' 笔预订','予約 '+counts(r)[0]+' 件');
  const remaining = r => r.budget==null ? t('未设上限','上限なし') : yen(r.budget-money(r));
  const progress = (r,total) => r.budget>0 ? '<span class="ac-progress"><i style="width:'+Math.max(0,Math.min(100,total*100/r.budget))+'%"></i></span>' : '';
  const summary = r => r.ended ? t('已结束','終了') : phase(r)==='after' ? t('待核账','精算待ち') :
    phase(r)==='before' ? t('距出发 '+diff(r.start,now())+' 天','出発まで '+diff(r.start,now())+' 日') : 'Day '+today(r)+' / '+days(r);
  function cover(r, compact=false) {
    const p=phase(r), d=today(r);
    const headline = r.sample && !r.editedCities ? 'Hokkaido' : dest(r)[0]||title(r);
    const facts = [length(r),r.people+t(' 人',' 人'),...(dest(r).length ? [dest(r).length+t(' 座城市',' 都市')] : [])];
    const stamp = p==='after' && r.sample ? '<div class="ac-seal">'+art('stamp')+'</div>' : '';
    const meta = compact ? title(r) : facts.join('　');
    const sub = compact ? (p==='during' ? city(r,d) : length(r)) : (p==='during'?city(r,d):summary(r));
    const label = compact && p==='during' ? summary(r)+' · '+sub : compact ? summary(r) : sub;
    const figure = picture(r)+stamp;
    const dateLine = '<time>'+esc(period(r))+'</time>';
    const h = '<strong>'+esc(compact?meta:headline)+'</strong>';
    const details = '<div class="ac-facts">'+(compact ? dateLine : esc(meta))+'</div>';
    const badge = '<span class="ac-count">'+esc(label)+'</span>';
    let layout;
    if(S.theme==='magazine') {
      layout='<div class="ac-plate">'+figure+'<div class="ac-imprint">'+(!compact?dateLine:'')+h+'</div></div><div class="ac-strip">'+details+badge+'</div>';
    } else if(S.theme==='journal') {
      layout='<div class="ac-print">'+figure+'<i class="ac-tape"></i></div><div class="ac-paper">'+(!compact?dateLine:'')+h+details+'</div><div class="ac-sticker">'+badge+'</div>';
    } else {
      layout='<i class="ac-handle"></i><div class="ac-case">'+figure+'<div class="ac-luggage">'+badge+'</div><div class="ac-pocket">'+h+(!compact?dateLine:'')+details+'</div></div>';
    }
    return action('cover'+(compact?' ac-compact':''),compact?()=>showTrip(r):()=>editCover(r),layout,compact?title(r)+' · '+period(r)+' · '+label:t('更换封面','カバーを変更')+' · '+headline+' · '+period(r)+' · '+label+' · '+meta);
  }
  function editCover(r, done=render) {
    const choices=[['plane',t('飞行','空の旅')],['cover',t('雪景','雪景色')],['city',t('街景','街並み')],['canal',t('运河','運河')]];
    const apply = (key,src) => {r.cover=key; if(src) r.photo=src; close(); done();};
    sheet(t('旅行封面','旅のカバー'),'<div class="ac-options">'+choices.map(([key,name])=>
      action('choice'+(key===r.cover?' ac-picked':''),()=>apply(key),'<div>'+art(key)+'</div>'+esc(name))).join('')+'</div>'+
      '<input hidden id="ac-photo" type="file" accept="image/*">'+row(t('选择本机照片','端末の写真を選ぶ'),'',()=>$('photo').click(),'camera'));
    $('photo').onchange=e=>{ const file=e.target.files[0]; if(file) apply('photo',URL.createObjectURL(file)); };
  }
  function smallRow(r) {
    const info=r.enabled?summary(r):yen(money(r));
    return row(title(r),info,r.deleted?()=>restore(r):()=>showTrip(r),r.deleted?'trash':r.enabled?'plane':'life',period(r));
  }
  function tripCard(r) {
    const p=phase(r), d=today(r), n=next(r,d);
    let info;
    if(p==='before') info=line(planSummary(r),r.budget!=null ? yen(money(r))+' / '+yen(r.budget) : yen(money(r)))+progress(r,money(r));
    else if(p==='after') info=line(dest(r).join(' · ')||length(r),yen(money(r)));
    else info=(n?line(itemName(r,n),itemMeta(n)):'')+line(t('今日消费','今日の支出')+' '+yen(daySpend(r)),t('剩余','残り')+' '+remaining(r))+
      pair(located(n?.placeId)?btn(t('导航','ナビ'),()=>{select(r);S.day=d;navigate(n);},'btn','locate'):
        btn(t('今日安排','今日の予定'),()=>{select(r);openDay(d);},'btn','calendar'),btn(t('记一笔','記録'),()=>{select(r);openDay(d,'entry');},'btn primary','wallet'));
    return '<div class="ac-lifeCard">'+cover(r,true)+'<div class="ac-info">'+info+'</div></div>';
  }
  function life() {
    const a=data(), all=S.scenario==='empty'?[]:a.records;
    const group = (label,list) => list.length?section(label,card(list.map(smallRow).join(''))):'';
    const live=all.filter(r=>!r.deleted&&!r.ended), ended=all.filter(r=>!r.deleted&&r.ended);
    const primary=live.find(onTrip)||live.find(r=>r.enabled)||live[0];
    const history=ended.filter(r=>r.enabled);
    return {title:t('生活','暮らし'),tab:'life',actions:btn(t('创建活动','新規作成'),nav('create'),'link','add'),
      body:(S.scenario==='denied'?'':notice())+
        (primary ? primary.enabled ? tripCard(primary) : card(smallRow(primary)+line(t('预算剩余','予算の残り'),remaining(primary))) :
          empty(t('还没有进行中的活动','進行中のシーンはありません'),btn(t('创建活动','シーンを作成'),nav('create'),'btn primary','add')))+
        group(t('其他活动','その他のシーン'),live.filter(r=>r!==primary))+
        section(t('我的收藏与朋友','マイライブラリ'),card(jump(t('个人地点库','マイスポット'),'library','pin')+
          row(t('朋友','友だち'),String(names().length),()=>sheet(t('朋友','友だち'),names().map((n,i)=>row(n,'',()=>sheet(n,records().filter(r=>!r.deleted&&r.friends.includes(i)).map(smallRow).join('')||note(t('还没有共同活动','共通のシーンはありません'))),'user')).join('')),'people')+
          jump(t('旅行足迹','旅の足あと'),'footprints','globe')))+
        (history.length?section(t('已结束','終了済み'),history.map(tripCard).join('')+card(ended.filter(r=>!r.enabled).map(smallRow).join(''))):group(t('已结束','終了済み'),ended))+
        group(t('已删除','削除済み'),all.filter(r=>r.deleted))};
  }
  page('life',life);

  // Keep home selection, the global default and the trip's own entry action independent.
  function defaultPicker() {
    const a=data();
    function pick(r) { a.defaultId=r?.id||null;close();render(); }
    sheet(t('新支出默认记入','新しい支出の記録先'), row(t('日常账本','日常の家計簿'),a.defaultId?'':'✓',()=>pick(),'wallet')+
      records().filter(r=>!r.ended&&!r.deleted).map(r=>row(title(r),a.defaultId===r.id?'✓':'',()=>pick(r),'life',period(r))).join(''));
  }
  function pickHome(list) {
    sheet(t('首页显示的旅行','ホームに表示する旅行'),list.map(r=>row(title(r),data().home===r.id?'✓':'',()=>{
      data().home=r.id;close();render();
    },'plane',period(r))).join(''));
  }
  function home() {
    const a=data(), list=records().filter(r=>onTrip(r)&&S.scenario!=='empty');
    const r=list.find(x=>x.id===a.home)||list[0];
    if(!r || a.home!==r.id) a.enhanced=false;
    a.home=r?.id;
    const daily = section(t('2 月 · 日常预算','2 月 · 家計簿'),card('<div class="ac-balance"><span>'+t('本月还能花','今月使える金額')+'</span><strong>'+yen(86200)+'</strong></div>'+
      row(t('新支出默认记入','新しい支出の記録先'),a.defaultId?title(byId(a.defaultId)):t('日常账本','日常の家計簿'),defaultPicker,'wallet')));
    const accounts =
      section(t('账户','口座'),card(row(t('现金','現金'),yen(28400),null,'wallet')+row(t('普通存款','普通預金'),yen(319200),null,'chart')));
    const d=r&&today(r), n=r&&next(r,d);
    const open = (id,args={}) => ()=>{select(r);openDay(d,id,args);};
    const travelCard=r ? section(summary(r)+' · '+city(r,d),
      card(action('homecard',open('overview'),picture(r)+'<span><small>'+esc(title(r))+'</small><b>'+esc(n?itemName(r,n):t('查看今日行程','今日の予定'))+'</b><small>'+esc(n?itemMeta(n):date(now()))+'</small></span>'+icon('right'))+
        (a.enhanced?line(t('今日旅行可花 · 估算','今日の旅費の目安'),available(r))+line(t('旅行预算剩余','旅の予算残高'),remaining(r)):'')+
        '<div class="ac-tools">'+[btn(t('行程','旅程'),open('plan'),'link','route'),located(n?.placeId)?btn(t('导航','ナビ'),open('external',{id:n.placeId,mode:'now'}),'link','locate'):'',btn(t('票据','チケット'),open('tickets'),'link','ticket')].join('')+'</div>'+
        (a.enhanced?btn(t('记入本活动','この旅に記録'),open('entry'),'btn primary','add'):'')+
        row(a.enhanced?t('退出旅行模式','旅行モードを終了'):t('开启旅行模式','旅行モードを開始'),'',()=>{a.enhanced=!a.enhanced;render();},'bag')),
      list.length>1?btn(t('切换旅行','旅を切り替え'),()=>pickHome(list),'link','swap'):'') : '';
    return {title:t('今天','今日'),tab:'home',actions:btn(t('生活','暮らし'),nav('life'),'link','life'),
      body:(a.enhanced?travelCard+daily:daily+travelCard)+accounts+
      (!r?card(jump(t('查看活动','シーンを見る'),'life','life')):'')};
  }
  page('home',home);

  function shortcuts(r) {
    const values = counts(r);
    const items = [['bookings','book',t('预订','予約')],['favorites','heart',t('收藏','保存')],['checklist','list',t('清单','リスト')],['tickets','ticket',t('票券','チケット')]];
    return '<div class="ac-quick">'+items.map(([id,ico,label],i)=>action('key',nav(id),'<span>'+icon(ico,20)+'</span><b>'+values[i]+'</b><small>'+label+'</small>')).join('')+'</div>';
  }
  function mapPreview(r,d,n) {
    if(!(d?stops(r,d):items(r)).some(mapped)) {
      return action('mapEmpty',()=>openDay(d||S.day,'map',{all:!d}),icon('map',26)+
        '<span>'+esc(t('打开地图添加地点','地図でスポットを追加'))+'</span>'+icon('right',16));
    }
    const focus=located(n?.placeId)?n.placeId:undefined;
    return action('map',()=>openDay(d||S.day,'map',d?{focus}:{all:true}),
      (T.routeMap?T.routeMap({day:d||'all',all:!d,focus,compact:true}):art('city'))+
      '<span>'+icon('map',15)+t(d?'当天地图':'全程地图',d?'今日の地図':'全体地図')+'</span>',t('打开路线地图','ルート地図を見る'));
  }
  function expenses(r) {
    const total=S.spent+S.due+S.estimate+(S.moneyUnbooked||0);
    return section(t('旅行预算','旅の予算'),card(
      row(t('预计总额','見込み額'),yen(total),nav('money'),'wallet',basis()[mode(r)])+
      progress(r,total)+(S.moneyUnbooked?line(t('已付未入账','支払済み・未記帳'),yen(S.moneyUnbooked)):'')+line(t('预算上限','予算上限'),r.budget==null?'—':yen(r.budget))+
      '<div class="ac-sums">'+[t('已花','支出済み'),t('确定待付','支払予定'),t('其他预计','その他見込')].map((l,i)=>'<span>'+l+'<b>'+yen([S.spent,S.due,S.estimate][i])+'</b></span>').join('')+'</div>'));
  }
  // Only time-sensitive notices can be acknowledged. Missing accommodation,
  // unmatched payments and route conflicts disappear when the user resolves them.
  function outstanding(r) {
    const tasks=[], orders=T.bookDB().orders.filter(o=>!['cancel','used'].includes(o.status));
    const add=(when,label,ico,fn,key='')=>{
      if(!key || !r.checkedAlerts?.includes(key)) tasks.push({when,label,ico,fn,key});
    };
    for(const o of orders) {
      const name=T.bookTitle(o), open=nav('booking',{id:o.id});
      if(o.deadline && o.deadline>=now()) add(o.deadline,name+t(' · 免费取消截止',' · 無料取消期限'),'clock',open,'deadline:'+o.id+o.deadline);
      for(const leg of o.legs||[]) if(leg.checkin && leg.checkin>=now())
        add(leg.checkin,(leg.code||name)+t(' · 值机开放',' · チェックイン開始'),'plane',open,'flight:'+o.id+leg.checkin);
      if(o.status==='pending') add(o.date,name+t(' · 待确认',' · 確認待ち'),o.type==='stay'?'hotel':'book',open);
    }
    const prep=T.prepSummary(S.day);
    prep.items.forEach(item=>{
      if(item.kind!==0 || item.done) return;
      add(item.due?item.due+'T'+(item.time||'18:00'):r.start,item.name,'list',()=>{
        S.prepareData.kind=0;S.prepareData.pending=true;go('checklist');
      });
    });
    for(const d of T.dayList(r)) {
      const day=dateAt(r,d);
      const covered=orders.some(o=>o.status!=='intent' && (o.type==='stay' && o.date<=day && day<o.end ||
        o.legs?.some(l=>l.mode==='bus'&&l.date<=day&&day<l.end)));
      if(d<days(r) && !covered) add(day,'D'+d+' · '+city(r,d)+t(' · 未安排住宿',' · 宿泊先未定'),'hotel',()=>openDay(d,'stay',{create:true}));
      for(const {n,msg} of T.planSummary(d).errors) {
        add(day,'D'+d+' · '+(n?.title||T.name(n?.placeId)||city(r,d))+' · '+msg,'alert',
          ()=>n?openDay(d,'node',{node:n.id}):openDay(d));
      }
    }
    for(const cost of S.moneyData?.costs||[]) {
      if(cost.archived || !(cost.claim || cost.review || cost.awaiting)) continue;
      const label=Array.isArray(cost.name)?t(...cost.name):cost.name;
      add(cost.date||dateAt(r,cost.day||1),label+t(' · 关联流水',' · 明細を紐付け'),'wallet',nav('link',{cost:cost.id}));
    }
    tasks.sort((a,b)=>a.when.localeCompare(b.when));
    if(!tasks.length) return '';
    const task=({when,label,ico,fn,key})=>{
      const [day,tm]=when.split('T');
      const mark=key?action('ack',()=>{(r.checkedAlerts||=[]).push(key);render();},icon('check',18),t('已核对 ','確認済みにする ')+label):'';
      return '<div class="ac-taskLine">'+action('task',fn,'<time>'+esc(date(day))+'<small>'+esc(tm?.slice(0,5))+'</small></time><span>'+icon(ico,17)+esc(label)+'</span>'+icon('right',16))+mark+'</div>';
    };
    return section(t('需要处理','要確認'),card((r.tasksOpen?tasks:tasks.slice(0,2)).map(task).join(''),'ac-tasks'),
      tasks.length<=2?'':btn(r.tasksOpen?t('收起','閉じる'):t('全部 '+tasks.length+' 项','全 '+tasks.length+' 件'),()=>{r.tasksOpen=!r.tasksOpen;render();},'link',r.tasksOpen?'minus':'down'));
  }
  function before(r) {
    const taskBlock=outstanding(r);
    const dayRow = d => {
      const list=stops(r,d).filter(isItem), text=list.find(n=>!mapped(n));
      const detail=date(dateAt(r,d))+(text?' · '+itemName(r,text):'');
      return row('D'+d+'　'+city(r,d),list.length?itemCount(list):t('添加安排','予定を追加'),
        ()=>openDay(d,list.length?'plan':'add'),text?'calendar':list.length?'pin':'add',detail);
    };
    const limit=r.showAll?days(r):Math.min(4,days(r));
    return cover(r)+shortcuts(r)+taskBlock+section(t('旅行路线','旅のルート'),mapPreview(r)+card(
      Array.from({length:limit},(_,i)=>dayRow(i+1)).join('')+
      (days(r)>4?row(r.showAll?t('收起','閉じる'):t('查看全部 '+days(r)+' 天','全 '+days(r)+' 日を見る'),'',()=>{r.showAll=!r.showAll;render();},'down'):'')),
      btn(t('天气','天気'),nav('weather'),'link','sun'))+expenses(r);
  }
  const visited = n => ['visited','done','skipped','completed'].includes(n.status);
  const ahead = (r,d) => stops(r,d).filter(n=>isItem(n)&&!visited(n)&&!(r.sample&&d===3&&['n-hotel','n-sapporo','n-otaru'].includes(n.id)));
  const next = (r,d) => ahead(r,d)[0];
  const paidAmount = p => p.base-p.refunds.filter(f=>f.state==='done').reduce((sum,f)=>sum+f.base,0);
  const paid = r => {
    const m=r===S.trip?S.moneyData:data().sessions[r.id]?.moneyData;
    return m?m.entries.filter(p=>!p.deleted&&!p.payer).reduce((sum,p)=>sum+paidAmount(p),0):money(r);
  };
  const daySpend = r => {
    const m=r===S.trip?S.moneyData:data().sessions[r.id]?.moneyData;
    if(!m) return r.sample?0:money(r);
    return m.entries.filter(p=>!p.deleted&&p.date===now()).reduce((sum,p)=>sum+
      (mode(r)==='group'?paidAmount(p):mode(r)==='mine'?Math.round(paidAmount(p)*(p.shares[0]||0)/p.raw):p.payer?0:paidAmount(p)),0);
  };
  const available = r => r.budget==null?t('未设预算','予算未設定'):yen(Math.ceil((r.budget-money(r)-money(r,'due')+daySpend(r))/(days(r)-today(r)+1))-daySpend(r));
  const travel = n => ({walk:t('步行','徒歩'),train:t('电车','電車'),bus:t('巴士','バス'),car:t('驾车','車'),bike:t('骑行','自転車')}[n.mode]||t('移动','移動'))+' '+(n.travel==null?t('时长待查','時間未確認'):n.travel+t(' 分钟',' 分'));
  const itemMeta = n => mapped(n)?travel(n):n.time||t('时间待定','時刻未定');
  const navigate = n => go('external',{id:n.placeId,mode:'now'});
  const minutes = tm => { const [h,m]=tm.split(':').map(Number); return h*60+m; };
  const hhmm = tm => [Math.floor(tm/60)%24,tm%60].map(v=>String(v).padStart(2,'0')).join(':');
  const eta = row => row?.start==null?'':hhmm(row.start);
  function arrive(n,d) {
    const rows=T.planSummary(d).rows;
    const current=rows.find(row=>row.n.id===n.id);
    const planned=eta(current);
    sheet(t('确认到达时间','到着時刻を確認'),row(itemName(S.trip,n),planned,null,'pin')+
      field(t('当地时间','現地時刻'),'ac-arrived',n.actualIn||planned||S.trip.departure,'time'),btn(t('已到达','到着した'),()=>{
      const time=value('arrived');
      if(!time) return $('arrived').reportValidity();
      const rest=ahead(S.trip,d).slice(1), fixed=rest.find(x=>x.locked&&x.time);
      const between=fixed?rest.slice(0,rest.indexOf(fixed)):[];
      const appointment=rows.find(row=>row.n===fixed);
      const late=current?.start!=null && appointment?.gap!=null ? minutes(time)-current.start-appointment.gap : 0;
      const commit = choice => {
        n.actualIn=time;n.status='arrived';
        if(choice==='cut') n.minutes=Math.max(0,n.minutes-late);
        if(choice==='skip') between[0].status='skipped';
        close();render();
        if(choice==='sort') openDay(d,'optimize',{remaining:true});
      };
      if(late<=0) return commit();
      sheet(t('预计晚到 '+late+' 分钟',late+' 分遅れる見込み'),row(itemName(S.trip,fixed),fixed.time,null,'clock')+
        row(t('保持原安排','予定を維持'),'',()=>commit(),'check')+
        (n.minutes>=late?row(t('缩短停留','滞在を短縮'),(n.minutes-late)+t(' 分钟',' 分'),()=>commit('cut'),'clock'):'')+
        (between.length?row(t('跳过','スキップ'),itemName(S.trip,between[0]),()=>commit('skip'),'right'):'')+
        row(t('重排剩余行程','残りの予定を調整'),'',()=>commit('sort'),'route'));
    },'btn primary','check'));
    $('arrived').required=true;
  }
  function todayPanel(r) {
    const d=r.viewDay||today(r), n=next(r,d), rest=ahead(r,d).slice(1);
    const rows=T.planSummary(d).rows, projection=x=>rows.find(row=>row.n.id===x.id);
    const projected=n&&projection(n), leg=projected?.leg||n;
    const forecast=T.prepSummary(d).weather;
    const [temperature,sunset]=forecast.split(' · ');
    const weatherLabel=temperature?esc(temperature)+(sunset?'<small>'+esc(sunset)+'</small>':''):esc(t('查看天气','天気を見る'));
    const db=T.bookDB(), localDate=dateAt(r,d);
    const hotels=db.orders.filter(o=>o.type==='stay'&&['booked','changed'].includes(o.status)&&o.date<=localDate&&o.end>=localDate);
    const returnToHotel=()=>{
      const choose=o=>located(o.place)?openDay(d,'external',{id:o.place,mode:'now'}):go('booking',{id:o.id});
      if(hotels.length===1) return choose(hotels[0]);
      sheet(t('回酒店','ホテルに戻る'),hotels.map(o=>row(T.bookTitle(o),o.end===localDate?t('取行李','荷物受取'):t('入住','チェックイン'),()=>choose(o),'hotel',o.address)).join(''));
    };
    const ticket=db.files.find(f=>f.visible&&db.orders.some(o=>o.id===f.order&&o.status!=='cancel'&&o.date===dateAt(r,d)));
    const nodeLink = x=>()=>openDay(d,'node',{node:x.id});
    const active=n?.status==='arrived';
    const choose = () => sheet(t('切换日期','日付を選択'),Array.from({length:days(r)},(_,i)=>
      row('D'+(i+1)+' · '+city(r,i+1),date(dateAt(r,i+1)),()=>{r.viewDay=i+1;S.day=i+1;close();render();},i+1===d?'check':'calendar')).join(''));
    const dayHeader = '<div class="ac-dayhead">'+action('when',choose,'<small>DAY '+d+' / '+days(r)+'　'+date(dateAt(r,d))+'</small><strong>'+esc(city(r,d))+icon('down',18)+'</strong>')+
      action('weather',()=>openDay(d,'weather'),icon(!forecast||/阴|曇/.test(forecast)?'cloud':/雪/.test(forecast)?'snow':/雨/.test(forecast)?'rain':'sun',21)+'<span>'+weatherLabel+'</span>',forecast)+'</div>';
    const hotelPin=hotels.find(o=>located(o.place))?.place;
    const center=located(n?.placeId)?n.placeId:hotelPin;
    function nextItem() {
      if(!n) return card(row(t('查看今日安排','今日の予定を見る'),'',()=>openDay(d),'calendar')+
        row(t('临时加点','立ち寄り先を追加'),'',()=>openDay(d,'add'),'add'));
      const pin=mapped(n);
      const heading=pin?(active?t('游览中 · 已确认','滞在中 · 確認済み'):t('下一站 · 预计到达','次の目的地 · 到着予定')):t('下一项安排','次の予定');
      const title=action('place',nodeLink(n),'<span><small>'+heading+'</small><b>'+esc(itemName(r,n))+'</b></span><time>'+esc(active?n.actualIn:eta(projected)||'—')+'</time>');
      const entry=btn(t('记一笔','記録'),()=>openDay(d,'entry',{node:n.id,id:n.placeId,booking:n.booking}),'link','wallet');
      const skip=btn(t('跳过','スキップ'),()=>{n.status='skipped';render();},'link','right');
      if(!pin) {
        const details=n.booking?btn(t('查看预订','予約を確認'),nav('booking',{id:n.booking}),'btn','book'):
          btn(t('查看行程','旅程を見る'),()=>openDay(d),'btn','list');
        const done=btn(t('已完成','完了にする'),()=>{n.status='done';render();},'btn primary','check');
        return '<div class="ac-stop">'+title+pair(details,done)+'<div class="ac-tools">'+skip+entry+'</div></div>';
      }
      return '<div class="ac-stop">'+title+
        '<div class="ac-transit">'+icon(leg.mode||'walk',17)+esc(travel(leg)+(leg.distance!=null?' · '+(leg.distance>=1000?(leg.distance/1000).toFixed(1)+' km':leg.distance+' m'):'')+(n.minutes?'　'+t('停留 ','滞在 ')+n.minutes+t(' 分钟',' 分'):''))+'</div>'+
        pair(btn(t('导航','ナビ'),()=>navigate(n),'btn','locate'),btn(active?t('已去过','訪問済みにする'):t('已到达','到着した'),()=>{
          if(!active) return arrive(n,d);
          n.status='visited';render();
        },'btn primary','check'))+'<div class="ac-tools">'+btn(active?t('修正时间','時刻を修正'):t('标为去过','訪問済み'),()=>{if(active)arrive(n,d);else {n.status='visited';render();}},'link','clock')+
        skip+entry+'</div></div>';
    }
    const upcoming = rest.slice(0,3), fixed=rest.find(x=>x.locked);
    if(fixed&&!upcoming.includes(fixed)) upcoming.push(fixed);
    return dayHeader+(d!==today(r)?btn(t('回到今天','今日に戻る'),()=>{r.viewDay=today(r);S.day=r.viewDay;render();},'link','calendar'):'')+
      '<div class="ac-today">'+mapPreview(r,d,n)+nextItem()+'</div>'+
      (upcoming.length?section(t('接下来','このあと'),card(upcoming.map(x=>row(itemName(r,x),eta(projection(x))||'—',nodeLink(x),x.locked?'lock':mapped(x)?'pin':'clock',x.locked?t('已预约','予約済み'):mapped(x)?travel(projection(x)?.leg||x):'')).join('')),
        ticket?btn(t('出示票','チケット表示'),()=>openDay(d,'ticket',{id:ticket.order,file:ticket.id}),'link','ticket'):''):'')+
      shortcuts(r)+section(t('旅途助手','旅のサポート'),card(
        (center?row(t('搜附近','周辺を探す'),'',()=>openDay(d,'nearby',{id:center}),'search'):'')+
        (hotels.length?row(hotelPin?t('回酒店','ホテルに戻る'):t('住宿预订','宿泊予約'),'',returnToHotel,'hotel'):'')+
        row(t('临时加点','立ち寄り先を追加'),'',()=>openDay(d,'add'),'add')+
        row(t('切换雨天方案','雨の日プランに切り替え'),'',()=>openDay(d,'alternatives'),'rain')+
        row(t('从现在重新安排','今からの予定を調整'),'',()=>openDay(d,'optimize',{remaining:true}),'route')))+
      section(t('今日费用','今日の旅費'),card(row(t('今日已花','今日の支出'),yen(daySpend(r)),nav('money'),'wallet',basis()[mode(r)])+
        line(t('今天还能花 · 估算','今日使える目安'),available(r))+pair(btn(t('记入本活动','この旅に記録'),()=>openDay(d,'entry'),'btn primary'),btn(t('朋友付的','友だちの支払'),()=>openDay(d,'friendPay')))));
  }
  function after(r) {
    const settle = r.ended?'':status(t('返程核账 · 查看待付、退款与关联','帰宅後の精算 · 未払・返金・明細を確認'),'wallet',()=>sheet(t('返程核账','帰宅後の精算'),card(
      jump(t('确定待付','支払予定'),'bookings','wallet',{},yen(S.due))+jump(t('核对退款','返金を確認'),'refund','history')+
      jump(t('未关联流水','未連携の明細'),'link','file')+row(t('结束活动','シーンを終了'),'',()=>finish(r),'check'))));
    return settle+(T.reviewBody ? T.reviewBody() : cover(r))+card(jump(t('完整回顾','旅の振り返り'),'review','book')+
      jump(t('旅行足迹','旅の足あと'),'footprints','globe')+jump(t('分享回顾','振り返りを共有'),'share','share',{scope:'review'}))+shortcuts(r);
  }
  page('overview',()=>{
    data();
    const r=S.trip;
    if(r.deleted) return life();
    if(!r.enabled) return ordinary(r);
    const p=phase(r);
    const body=S.scenario==='empty' ? empty(t('还没有安排','予定はまだありません'),pair(btn(t('添加地点','スポット追加'),nav('add'),'btn primary','add'),btn(t('导入资料','取り込む'),nav('import'),'btn','file')))+shortcuts({...r,sample:false}) :
      p==='before'?before(r):p==='during'?todayPanel(r):after(r);
    const held=r.held?.length?status(t('改期移出的项目','期間外になった予定')+' · '+r.held.length,'calendar',()=>heldItems(r)):'';
    return { title:title(r),tab:'overview',actions:S.page==='acOrdinary'?more():'',body:notice()+held+body };
  });

  const input = (label,key,v='',type='text',hint='') => field(label,'ac-'+key,v??'',type,hint);
  const options = (label,key,v,items) => '<label class="ac-select"><span>'+esc(label)+'</span><select id="ac-'+key+'">'+Object.entries(items).map(([k,l])=>'<option value="'+esc(k)+'" '+(k===v?'selected':'')+'>'+esc(l)+'</option>').join('')+'</select></label>';
  const check = (label,key,checked) => '<label class="ac-check"><input type="checkbox" id="ac-'+key+'" '+(checked?'checked':'')+'>'+esc(label)+'</label>';
  const zones = () => Object.fromEntries(T.zones.map(s=>[s,s]));
  const areas = r => input(t('目的地','目的地'),'cities',r.cities,'text','札幌、小樽、登別')+options(t('当地时区','現地の時間帯'),'zone',r.zone,zones());
  const cats = () => [t('住宿','宿泊'),t('餐饮','食事'),t('交通','交通'),t('购物','買い物'),t('门票','入場料'),t('其他','その他')];
  function editor() {
    const a=data(), p=S.params, r=byId(p.edit);
    const f=p.draft ||= {...defaults(),start:'',end:'',enabled:p.type==='travel',...r,name:r?title(r):'', basis:r?mode(r):'mine',exclude:r?.excludeMonthly??r?.exclude, categories:{...r?.categories}};
    const sync = () => {
      Object.assign(f,{name:value('name'),start:value('start'),end:value('end'),budget:value('budget')===''?null:Number(value('budget')),
        people:Number(value('people')),exclude:$('exclude').checked});
      if(f.enabled) Object.assign(f,{cities:value('cities'),zone:value('zone'),basis:value('basis')});
      for(const k of Object.keys(f.categories)) f.categories[k]=value('cat'+k);
    };
    const update = fn => {sync();fn();render();};
    const addCat = () => sheet(t('添加分类预算','カテゴリ予算を追加'),cats().map((c,i)=>i in f.categories?'':row(c,'',()=>{close();update(()=>{f.categories[i]='';});$('cat'+i).focus();},'add')).join(''));
    const saveLabel = r?t('保存修改','変更を保存'):f.enabled?t('创建旅行','旅を作成'):t('创建活动','シーンを作成');
    function submit() {
      sync();
      if(!$('form').reportValidity()) return;
      function invalid(k,msg) { $(k).focus();$(k).setCustomValidity(msg);$(k).reportValidity(); }
      if(!f.name) return invalid('name',t('请填写名称','名前を入力してください'));
      if(f.end<f.start) return invalid('end',t('结束日期不能早于开始日期','終了日は開始日以降にしてください'));
      if(f.people<f.friends.length+1+f.companions.filter(m=>!m.guest).length) return invalid('people',t('人数应包含自己和同行朋友','自分と同行者を含めてください'));
      function commit() {
        const changes={};
        for(const k of ['name','start','end','budget','people','friends','companions','memberSeq','exclude','cities','zone','basis','categories','cover','photo','enabled']) changes[k]=f[k];
        if(r && f.name===title(r)) changes.name=r.name;
        else changes.localName=null;
        if(r && f.cities!==r.cities) Object.assign(changes,{editedCities:true,dayCities:{}});
        const target=r?Object.assign(r,changes):addTrip(changes);
        target.excludeMonthly=changes.exclude;
        if(r) resizeRoster(target);
        if(target===S.trip&&S.moneyData) {
          S.moneyData.monthly=!target.exclude;
          for(const [k,v] of Object.entries(target.categories)) S.moneyData.limits[k]=+v;
        }
        if(target===S.trip) S.budgetMode=target.enabled?target.basis:'paid';
        if(!onTrip(target)&&a.home===target.id) a.enhanced=false;
        if(S.scenario==='empty') S.scenario='normal';
        close();back();
        if(!r) showTrip(target);
        toast(t('已保存','保存しました'));
      }
      const changed=r&&(f.start!==r.start||f.end!==r.end);
      if(changed&&r.enabled) return reschedule(r,f,commit);
      if(changed&&r.hasTrip) return ask(t('修改活动日期','期間を変更'),t('已关闭的计划保留原日期，再次开启时核对行程和提醒。','停止中の旅程は元の日付のまま残し、再開時に確認します。'),saveLabel,commit);
      const over=f.budget!=null&&Object.values(f.categories).reduce((n,x)=>n+Number(x),0)>f.budget;
      if(over) return ask(t('分类预算超过总预算','カテゴリ予算が総額を超えています'),t('分类上限将分别保留。','各カテゴリの上限を個別に保存します。'),saveLabel,commit);
      commit();
    }
    const typeSwitch = r?'':'<div class="ac-tabs">'+[t('普通活动','通常のシーン'),t('旅行','旅行')].map((l,i)=>chip(l,!!f.enabled===!!i,()=>update(()=>{f.enabled=!!i;}))).join('')+'</div>';
    const pickFriend = i => update(()=>{
      const remove=f.friends.includes(i);
      f.friends=remove?f.friends.filter(x=>x!==i):[...f.friends,i];
      const min=1+f.friends.length+f.companions.filter(m=>!m.guest).length;
      f.people=Math.max(min,f.people-(remove?1:0));
    });
    const extra=f.companions.filter(m=>!m.guest).map(m=>chip(m.name,true,()=>update(()=>{
      f.companions=f.companions.filter(x=>x.id!==m.id);f.people--;
    }))).join('');
    return {title:r?t('编辑活动','シーンを編集'):t('创建活动','シーンを作成'),
      body:'<form id="ac-form" class="ac-form">'+typeSwitch+
        (!r&&f.enabled?card(row(t('从以前的旅行复制','過去の旅行を複製'),'',()=>{sync();sheet(t('选择旅行','旅行を選択'),records().filter(x=>!x.deleted&&x.enabled).map(x=>row(title(x),'',()=>{select(x);go('copy');},'copy',period(x))).join('')||note(t('暂无可复制的旅行','複製できる旅行がありません')));},'copy')+
          row(t('从文件导入','ファイルから取り込む'),'',()=>{sync();go('import',{create:true,scope:'trip'});},'file')):'')+
        card(input(t('名称 *','名前 *'),'name',f.name,'text',f.enabled?t('北海道冬季旅行','北海道 冬の旅'):t('活动名称','シーン名'))+
          pair(input(t('开始日期 *','開始日 *'),'start',f.start,'date'),input(t('结束日期 *','終了日 *'),'end',f.end,'date'))+
          (f.enabled?areas(f)+action('photo',()=>{sync();editCover(f);},picture(f)+'<span>'+t('旅行封面','カバー')+'</span>'+icon('camera')):''))+
        section(t('同行人','同行者'),card(input(t('人数（含自己）','人数（自分を含む）'),'people',f.people,'number')+
          '<div class="ac-tools">'+names().map((n,i)=>chip(n,f.friends.includes(i),()=>pickFriend(i))).join('')+extra+'</div>'))+
        section(t('活动预算','シーン予算'),card(input(t('总预算（¥）','総予算（円）'),'budget',f.budget,'number',t('不设上限','上限なし'))+
          (f.enabled?options(t('预算口径','予算の基準'),'basis',f.basis,basis()):'')+
          Object.entries(f.categories).map(([k,v])=>'<div class="ac-cat">'+input(cats()[k]+' (¥)', 'cat'+k,v,'number')+btn(t('移除','削除'),()=>update(()=>delete f.categories[k]),'link','minus')+'</div>').join('')+
          (Object.keys(f.categories).length<cats().length?row(t('添加分类预算','カテゴリ予算を追加'),'',addCat,'add'):'')+
          check(t('不计入月预算','月の予算から除外'),'exclude',f.exclude)))+'</form>',
      foot:btn(saveLabel,submit,'btn primary','check'),
      mount(root) {
        for(const k of ['name','start','end','people',...Object.keys(f.categories).map(k=>'cat'+k)]) $(k).required=true;
        root.querySelectorAll('input[type=number]').forEach(el=>el.min=el.id==='ac-people'?1:0);
        $('form').oninput=e=>{e.target.setCustomValidity('');sync();};
      }};
  }
  page('create',editor);
  function reschedule(r,f,commit,shift=true) {
    const original=r.reviewed||r, offset=diff(original.start,f.start);
    const mapped={},held=[],fixed=[],free=[];
    for(const i of T.dayList(f)) mapped[i]=[];
    for(const [k,nodes] of Object.entries(schedule(r))) for(const node of nodes) {
      const pinned=node.locked||node.anchor||node.placeId==='hotel'||visited(node)||node.status==='arrived';
      const d=+k+(!shift||pinned?offset:0);
      (pinned?fixed:free).push(node);
      if(d<1||d>days(f)) held.push({node,date:dateAt(original,+k),pinned});
      else mapped[d].push(node);
    }
    const previewDays=Object.entries(schedule(r)).filter(([,nodes])=>nodes.length).map(([k,nodes])=>{
      const move=nodes.filter(n=>free.includes(n)).length;
      if(!move) return '';
      const day=+k+(shift?0:offset);
      const target=day<1||day>days(f)?t('待安排','未配置'):date(dateAt(f,day));
      return line('D'+k+' · '+date(dateAt(original,+k))+' → '+target,move+t(' 项',' 件'));
    }).join('');
    const choices=[t('按天平移','日数をずらす'),t('保留原日期','元の日付を維持')];
    sheet(t('核对改期','日程変更を確認'),line(t('原日期','変更前'),period(original))+line(t('新日期','変更後'),period(f))+
      '<div class="ac-tools">'+choices.map((l,i)=>chip(l,shift===!i,()=>reschedule(r,f,commit,!i))).join('')+'</div>'+
      line(t('自由安排','自由な予定'),free.length+' · '+choices[shift?0:1])+line(t('固定安排与到访','固定の予定・訪問'),fixed.length+t(' 项保留原日',' 件は移動しません'))+
      (previewDays?'<details class="ac-fold"><summary>'+t('逐日对照','日ごとの比較')+'</summary>'+previewDays+'</details>':'')+
      held.map(x=>line(date(x.date)+' · '+(x.node.title||T.name(x.node.placeId)),x.pinned?t('期间外','期間外'):t('待安排','未定'))).join('')+
      note(t('机酒、预约、取消期限、订金和退款日期不动。请复查营业日、接驳、天气、提醒与日历。','航空券・宿泊・予約・取消期限・前金・返金は元の日付を維持します。営業日、乗り継ぎ、天気、通知とカレンダーを確認してください。'))+
      line(t('出发对照','出発時の比較基準'),phase(original)==='before'?t('等待新出发日','新しい出発日を待つ'):t('保留原版','元の版を保持')),btn(t('确认调整','変更を確定'),()=>{
        T.planSave?.('改期前','日程変更前');
        if(r.dayCities) r.dayCities=Object.fromEntries(Object.entries(r.dayCities)
          .map(([k,c])=>[+k+(shift?0:offset),c]).filter(([d])=>d>=1&&d<=days(f)));
        r.schedule=S.days=mapped;r.held=[...(r.held||[]),...held];S.day=Math.min(S.day,days(f));delete r.viewDay;delete r.reviewed;commit();
      },'btn primary','check'));
  }
  function heldItems(r) {
    sheet(t('改期移出的项目','期間外になった予定'),r.held.map((item,i)=>{
      const n=item.node||item;
      return row(n.title||T.name(n.placeId),item.date?date(item.date):'',()=>{
        if(item.pinned) return go('bookings');
        sheet(t('安排到','日付を選択'),Array.from({length:days(r)},(_,j)=>row('D'+(j+1),date(dateAt(r,j+1)),()=>{
          S.days[j+1].push(n);r.held.splice(i,1);openDay(j+1);
        },'calendar')).join(''));
      },item.pinned?'lock':'calendar',item.pinned?t('保留原日 · 查看预订','元の日付を維持 · 予約を確認'):t('重新安排','予定に戻す'));
    }).join(''));
  }
  function ordinary(r) {
    const spent=paid(r);
    return {title:title(r),actions:more(),body:card(line(t('活动日期','期間'),period(r))+
      '<div class="ac-balance"><span>'+t('实际支出','支払額')+'</span><strong>'+yen(spent)+'</strong></div>'+progress(r,spent)+
      line(t('预算剩余','残りの予算'),r.budget==null?'—':yen(r.budget-spent))+line(t('资金预留','取り置き'),yen(r.reserve||0))+
      row(t('同行人','同行者'),members(r).slice(1).map(m=>m.name).join('、')||'—',nav('create',{edit:r.id}),'people'))+
      section(t('活动流水','シーンの明細'),card(jump(t('查看流水','明細を見る'),'ledger','list')+jump(t('资金预留','取り置き'),'reserve','wallet'))),
      foot:btn(r.ended?t('补记支出','支出を追記'):t('记入本活动','このシーンに記録'),nav('entry'),'btn primary','add')};
  }
  page('acOrdinary',()=>{ data(); return S.trip.deleted?life():S.trip.enabled?T.pages.overview():ordinary(S.trip); });
  const clearHome = r => {const a=data();if(a.home===r.id) {a.home=null;a.enhanced=false;} r.widget=false;};
  const stop = r => {
    clearHome(r);r.reserve=0;
    for(const f of S.moneyData?.reserves||[]) f.closed=true;
    if(data().defaultId===r.id) data().defaultId=null;
  };
  function finish(r) {
    ask(t('结束活动？','シーンを終了しますか？'),t('结束后无法重开。释放预留 ','再開できません。取り置き ')+yen(r.reserve||0)+
      t('，撤下期间外待付，停止默认记账、固定规则和旅行提醒。期内待付 ',' を解除し、期間外の支払予定、既定の記録先、定期ルール、通知を停止します。期間内の支払予定 ')+yen(money(r,'due'))+
      t(' 仍需核对。不会取消订单。可补记期内支出，退款沿原流水办理。',' は要確認です。予約は取り消されません。期間内の支出は追記、返金は元の明細から処理できます。'),
      t('确认结束','終了する'),()=>{r.ended=true;stop(r);if(S.page==='menu')back();else render();},true);
  }
  function trash(r) {
    ask(t('移至已删除？','削除済みに移動しますか？'),title(r)+' · '+period(r)+'\n'+
      t('保留流水和历史。停止规则与提醒，取消待付，清除模板、草稿及默认归属，释放预留 ','履歴と明細は保持します。ルール・通知・支払予定を停止し、テンプレート、下書き、既定の記録先から外し、取り置き ')+yen(r.reserve||0)+
      t('。月及分类预算将重新统计。活动可恢复，已发出的副本和外部订单不变。',' を解除します。月・カテゴリ予算を再集計します。復元できますが、配布した資料や実際の予約は変わりません。'),
      t('删除活动','削除する'),()=>{r.deleted=true;stop(r);back();if(!['life','home'].includes(S.page))back();},true);
  }
  function restore(r) {
    ask(t('恢复活动？','シーンを復元しますか？'),title(r)+' · '+period(r)+'\n'+
      t('恢复显示和统计，保留原结束状态。请核对预订与提醒，已停规则、待付、默认记账及预留不会自动恢复。','表示と集計を復元し、終了状態は維持します。予約と通知を確認してください。ルール、支払予定、既定の記録先、取り置きは再開しません。'),
      t('恢复','復元する'),()=>{r.deleted=false;render();});
  }
  function compare(r) {
    const spent=T.moneySummary(mode(r)).x, x=r.budget==null?spent:r.budget-spent;
    return line(basis()[mode(r)]+(r.budget==null?t('支出',' · 支出'):t('余额',' · 残額')),yen(x))+
      line(t('普通活动 · 实付口径','通常のシーン · 支払基準'),yen(r.budget==null?paid(r):r.budget-paid(r)));
  }
  function toggle(r) {
    if(r.enabled) return sheet(t('关闭旅行计划','旅行プランを停止'),compare(r)+
      consequence(t('保留行程、版本、票据、同行人自费、原预算口径和全部账务。恢复普通活动，暂停发车及预约提醒，撤下首页卡和组件。已有日历事件保留，实际订单不会取消。','旅程、履歴、チケット、同行者の支出、予算基準と明細を保持します。通常のシーンに戻り、通知・ホームカード・ウィジェットを停止します。カレンダーの予定と実際の予約は残ります。')),
      btn(t('确认关闭','停止する'),()=>{r.reviewed={start:r.start,end:r.end};r.basis=S.budgetMode;r.enabled=false;S.budgetMode='paid';clearHome(r);back();if(['plan','map','money'].includes(S.page))go('acOrdinary');},'btn danger'));
    const changed=r.reviewed&&(r.reviewed.start!==r.start||r.reviewed.end!==r.end);
    sheet(t('开启旅行计划','旅行プランを開始'),line(title(r),period(r))+
      options(t('预算口径','予算の基準'),'basis',r.hasTrip?mode(r):'paid',basis())+
      note(r.ended?t('仅用于整理回顾，不重新开启活动。','振り返り専用です。シーンは再開しません。'):r.hasTrip?
        t('恢复原行程、版本、票据和费用。核对未过期的发车与预约提醒，日历不重复写入。','旅程・履歴・チケット・費用を復元します。有効な出発・予約の通知を確認し、カレンダーへの重複登録を防ぎます。'):
        t('沿用活动日期、预算、预留、同行人和原流水。','期間、予算、取り置き、同行者、明細を引き継ぎます。')),
      btn(changed?t('核对日期变化','日付変更を確認'):t('开启旅行计划','旅行プランを開始'),()=>{
        const selected=value('basis');
        function commit(){r.basis=S.budgetMode=selected;r.enabled=r.hasTrip=true;delete r.reviewed;go('overview',{id:r.id});}
        if(changed) reschedule(r,r,commit); else commit();
      },'btn primary','plane'));
  }
  function purge(r) {
    const desc=t('永久删除旅行计划资料','旅行データを完全に削除');
    sheet(desc,compare(r)+line(t('行程节点','旅程の項目'),items(r).length)+line(t('版本','履歴'),S.planData?.versions?.length||0)+
      line(t('专属附件','専用の添付資料'),T.bookDB().files.filter(f=>!f.missing).length)+
      consequence(t('清除行程、收藏关系、订单与票据、独立消费、预算口径、草稿及办理记录。撤下组件和提醒。保留原活动、账本流水和退款、预算、预留、朋友往来、个人地点库及共用文件。','旅程、保存先、予約・チケット、同行者の支出、予算基準、下書きと処理履歴を削除し、ウィジェットと通知を停止します。元のシーン、明細・返金、予算、取り置き、友だちとの精算、マイスポットと共用ファイルは残ります。'))+
      (r.sample?line(t('共用文件 · 保留','共用資料 · 保持'),t('运河照片 · 个人地点库','運河の写真 · マイスポット')):'')+
      check(t('移除已写入的日历事件','登録したカレンダーの予定を削除'),'calendar',false)+check(t('停用已分享的只读链接','共有リンクを無効にする'),'revoke',false),
      btn(t('继续清理','削除内容を確認'),()=>{
        const revoke=$('revoke').checked;
        const choices=[$('calendar').checked?t('移除日历事件','予定を削除'):t('保留日历事件','予定を保持'),revoke?t('停用链接','リンクを無効化'):t('保留链接','リンクを保持')];
        ask(desc+'？',title(r)+' · '+choices.join(' · ')+'\n'+t('此操作不可撤销。现实订单仍需本人处理，已发出副本无法收回。','元に戻せません。実際の予約は別途対応が必要です。配布した資料は回収できません。'),t('永久删除','完全に削除'),()=>{
          T.purgeExchange(r.id,revoke);
          T.clearTripCosts();
          clearHome(r);
          const keep={};
          for(const key of ['id','created','name','localName','start','end','budget','categories','exclude','excludeMonthly',
            'friends','companions','memberSeq','people','reserve','ended']) keep[key]=r[key];
          const clean={...defaults(),...keep,basis:'paid',spent:S.spent,enabled:false};
          records()[records().indexOf(r)]=clean;
          S.trip=clean;S.days=clean.schedule;S.day=1;S.budgetMode='paid';
          for(const d of T.dayList(clean)) S.days[d]=[];
          for(const k of ['planData','bookingData','prepareData']) delete S[k];
          delete data().sessions[r.id];
          if(S.placesData) {
            S.placesData.favorites=[];S.placesData.groups.trip=[];S.placesData.filters.trip={};
            Object.assign(S.placesData.map,{selected:'',node:'',days:[1],day:1,panel:'plan',zoom:1,x:192,y:170});
          }
          for(const p of Object.values(S.places)) p.liked=false;
          go('acOrdinary',{id:clean.id});
        },true);
      },'btn danger'));
  }
  page('menu',()=>{
    const a=data(),r=S.trip, def=a.defaultId===r.id;
    if(r.deleted) return life();
    return {title:title(r),body:card(jump(t('编辑活动','シーンを編集'),'create','edit',{edit:r.id})+
      (!r.ended?row(def?t('不再默认记入这里','既定の記録先から外す'):t('新支出默认记入这里','新しい支出の記録先にする'),'',()=>{a.defaultId=def?null:r.id;render();},'wallet'):'')+
      (!r.enabled?row(t('开启旅行计划','旅行プランを開始'),'',()=>toggle(r),'plane'):''))+
      (r.enabled?section(t('旅行计划','旅行プラン'),card(jump(t('旅行设置','旅行設定'),'settings','gear')+jump(t('行程版本','旅程の履歴'),'versions','history')+
        jump(t('导入资料','資料を取り込む'),'import','download')+jump(t('分享与导出','共有・書き出し'),'share','share')+
        jump(t('云端办理','クラウド処理'),'cloud','cloud')+jump(t('复制旅行','旅を複製'),'copy','copy')+jump(t('服务用量','サービス利用量'),'usage','chart'))):'')+
      section(t('管理活动','シーン管理'),card((r.enabled?row(t('关闭旅行计划','旅行プランを停止'),'',()=>toggle(r),'minus'):'')+
        (!r.ended?row(t('结束活动','シーンを終了'),'',()=>finish(r),'check'):'')+
        dangerRow(t('删除活动','シーンを削除'),()=>trash(r),'trash')+
        (r.hasTrip?dangerRow(t('永久删除旅行计划资料','旅行データを完全に削除'),()=>purge(r),'alert'):''),'ac-risk'))};
  });

  const transports = () => ({train:t('公共交通','公共交通機関'),walk:t('步行','徒歩'),car:t('驾车','車'),bike:t('骑行','自転車'),taxi:t('出租车','タクシー')});
  function settingsEditor(r,route) {
    const modes=transports();
    sheet(route?t('每日安排','一日の設定'):t('目的地与时区','目的地と時間帯'),route?
      options(t('默认交通方式','移動手段'),'transport',r.transport,modes)+input(t('每日出发时间','出発時刻'),'departure',r.departure,'time')+
      input(t('默认停留（分钟）','滞在時間（分）'),'stay',r.stay,'number')+
      input(t('单次步行上限（分钟）','一度に歩く上限（分）'),'walk',r.walk,'number'):areas(r),save(()=>{
        if(route) {
          for(const k of ['departure','stay','walk']) if(!$(k).reportValidity()) return;
          Object.assign(r,{transport:value('transport'),departure:value('departure'),stay:+value('stay'),walk:+value('walk')});
        } else {
          if(value('cities')!==r.cities) {r.editedCities=true;r.dayCities={};}
          r.cities=value('cities');r.zone=value('zone');
        }
        close();render();
      }));
    if(route) for(const k of ['departure','stay','walk']) { $(k).required=true; if(k!=='departure') $(k).min=1; }
  }
  const widgetIcon='<svg aria-hidden="true" width="20" height="20" viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.6">'+
    [2,12].flatMap(x=>[2,12].map(y=>'<rect x="'+x+'" y="'+y+'" width="6" height="6" rx="1.5"/>')).join('')+'</svg>';
  page('settings',()=>{
    data(); const r=S.trip;
    const modes=transports();
    return {title:t('旅行设置','旅行設定'),body:
      card(action('photo',()=>editCover(r),picture(r)+'<span>'+t('旅行封面','カバー')+'</span>'+icon('camera'))+
        row(t('目的地与时区','目的地と時間帯'),r.zone,()=>settingsEditor(r,false),'globe',r.cities)+
        jump(t('同行人和预算','同行者と予算'),'create','people',{edit:r.id},r.people+t(' 人',' 人')))+
      section(t('每日安排','一日の設定'),card([
        [t('默认交通','移動手段'),modes[r.transport],r.transport==='taxi'?'car':r.transport],
        [t('每日出发','出発時刻'),r.departure,'clock'],[t('默认停留','滞在時間'),r.stay+t(' 分钟',' 分'),'pin'],
        [t('单次步行上限','歩く時間の上限'),r.walk+t(' 分钟',' 分'),'walk']
      ].map(([l,v,i])=>row(l,v,()=>settingsEditor(r,true),i)).join('')))+
      section(t('提醒与桌面','通知とホーム画面'),card(jump(t('旅行提醒','リマインダー'),'reminders','bell')+
        jump(t('系统日历','カレンダー連携'),'calendar','calendar')+jump(t('桌面小组件','ウィジェット'),'widget','layers').replace(/<svg\b.*?<\/svg>/,widgetIcon)))+
      section(t('全局设置','アプリ全体'),card(jump(t('服务用量','サービス利用量'),'usage','chart')+jump(t('完整备份与恢复','バックアップと復元'),'backup','download')))};
  });
  page('widget',()=>{
    data(); const r=S.trip, d=today(r), n=next(r,d), expired=phase(r)==='after'||!r.enabled;
    const small=!!r.small;
    const projected=n&&T.planSummary(d).rows.find(row=>row.n.id===n.id);
    const tm=projected?.start==null?null:Math.max(0,projected.start-(projected.leg?.travel||0));
    const hint=n&&!mapped(n)?eta(projected)||t('时间待定','時刻未定'):(tm===null?r.departure:hhmm(tm))+' '+t('出发','出発');
    return {title:t('桌面小组件','ウィジェット'),body:
      '<div class="ac-tools">'+[t('标准 · 4 × 2','標準 · 4 × 2'),t('紧凑 · 2 × 2','小 · 2 × 2')].map((l,i)=>chip(l,small===!!i,()=>{r.small=!!i;render();})).join('')+'</div>'+
      '<div class="ac-desktop"><div class="ac-widget '+(small?'ac-mini':'')+'">'+
      action('widgetHead',nav('overview'),icon('bag',18)+esc(title(r)))+
      (expired?row(t('已停止提醒','通知を停止しました'),'',nav('review'),'book'):
        action('widgetStop',()=>openDay(d),'<b>'+esc(n?itemName(r,n):summary(r))+'</b><small>'+date(dateAt(r,d))+'　'+esc(hint)+'</small>')+
        '<div class="ac-tools">'+btn(t('票据','チケット'),()=>openDay(d,'tickets'),'link','ticket')+btn(t('记账','記録'),()=>openDay(d,'entry'),'link','wallet')+'</div>')+
      '</div></div>'+card(line(t('桌面状态','ホーム画面'),r.widget?t('已添加','追加済み'):t('未添加','未追加'))+
      (!expired?line(t('行程提醒','旅程の通知'),date(r.end)+t(' 后停止',' で停止')):'')),
      foot:!expired||r.widget?btn(r.widget?t('移除组件','取り外す'):t('添加到桌面','ホーム画面に追加'),()=>{
        if(r.widget) {r.widget=false;render();return;}
        ask(t('添加到桌面？','ホーム画面に追加しますか？'),t('显示旅行名称、地点和出发时间，隐藏票码与预约号。','旅の名前・場所・出発時刻を表示します。チケットのコードと予約番号は表示しません。'),t('添加','追加'),()=>{r.widget=true;render();});
      },'btn primary',r.widget?'minus':'add'):''};
  });

  function metrics() {
    const quota=S.scenario==='quota';
    return [
      [t('附近搜索','周辺検索'),'Nearby Search · Pro',quota?5000:246,quota?5000:310,5000],
      [t('文字搜索','テキスト検索'),'Text Search · Pro',56,86,5000],
      [t('地点详情','スポット詳細'),'Place Details · Pro',107,203,5000],
      [t('评分与营业时间','評価と営業時間'),'Details · Enterprise',47,224,1000],
      [t('含评价的详情','口コミ付き詳細'),'Details · Enterprise + Atmosphere',31,43,1000],
      [t('照片','写真'),'Place Photos',120,120,1000,'estimate'],
      [t('路线','ルート'),'Compute Routes',74,81,10000],
      [t('路线矩阵','ルート行列'),'Route Matrix',8,392,10000,'matrix'],
      [t('日本交通','日本の交通'),t('区域时刻表','地域の時刻表'),0,null,null,'unknown'],
      [t('天气','天気'),t('每日预报','日別予報'),12,15,500,'daily'],
      [t('基础地图','基本地図'),'Maps SDK',83,null,null,'unlimited']
    ];
  }
  function usage() {
    const a=data();
    const item = ([l,sku,requests,used,limit,kind]) => {
      const unknown=kind==='unknown', unlimited=kind==='unlimited', estimate=kind==='estimate', daily=kind==='daily';
      const unit=kind==='matrix'?t(' 个元素',' 要素'):t(' 次',' 回');
      const blocked=unknown||estimate||(limit&&used>=limit);
      const available=unknown?t('未知','不明'):unlimited?t('无限额','上限なし'):(estimate?t('预计剩余 ','推定残り '):t('剩余 ','残り '))+(limit-used).toLocaleString('en-US')+' / '+limit.toLocaleString('en-US');
      const reset=daily?'02.11 · 00:00 JST':'03.01 · 00:00 PT';
      const reason=unknown?t('无法核实共享额度，暂停查询','共有枠を確認できないため停止中'):estimate?t('仅有本机估算，暂停在线取图','端末の推定値のみ。画像取得を停止中'):t('额度耗尽，重置前暂停','上限に到達。リセットまで停止中');
      function detail() {
        sheet(l, line(t('计费项目','課金項目'),sku)+line(t('本机请求','端末のリクエスト'),requests+t(' 次',' 回'))+
          (!unlimited&&!unknown?line(t('免费总额','無料枠'),limit+unit)+line(estimate?t('本机已用','端末の使用量'):t('已用额度','使用済み'),used+unit):'')+
          line(t('额度','利用枠'),available)+
          (!unlimited&&!unknown?line(t('下次重置','次回リセット'),reset):'')+line(t('最近核对','最終確認'),unknown?'—':a.checked||date(now())+' · 09:20 JST')+
          (blocked?note(reason):'')+(kind==='matrix'?note(t('8 次请求 × 7 × 7，共 392 个元素。','8 回 × 7 × 7 で 392 要素です。')):'')+
          (blocked?row(t('从文件导入','ファイルから取り込む'),'',nav('import'),'file')+row(t('手动安排','手入力'),'',nav('add'),'edit'):''));
      }
      return action('metric',detail,'<span><b>'+l+'</b><small>'+esc(sku)+'</small></span><span>'+esc(available)+'<small>'+esc(blocked?t('已暂停','停止中'):t('本机 ','端末 ')+requests+t(' 次',' 回'))+'</small></span>'+icon('right',16)+
        (limit?progress({budget:limit},used):''));
    };
    const verify=()=>{
      if(['offline','error'].includes(S.scenario)) return ask(t('无法核对','確認できません'),t('继续显示上次记录，恢复连接后重试。','前回の記録を表示します。再接続して再試行してください。'),t('重新连接','再接続'),retry);
      a.checked=date(now())+' · 09:37 JST';render();toast(t('已核对可用项目','利用状況を確認しました'));
    };
    const m=metrics();
    return {title:t('服务用量','サービス利用量'),actions:btn(t('核对','確認'),verify,'link','refresh'),body:
      card(line(t('所有账本与旅行共用','全家計簿・旅行で共有'),t('仅免费额度','無料枠のみ'))+
      line(t('最近核对','最終確認'),a.checked||date(now())+' · 09:20 JST'))+
      (['error','offline','loading'].includes(S.scenario)?notice():'')+
      section('Google Maps · '+t('每月 1 日 00:00 PT','毎月 1 日 00:00 PT'),card(m.slice(0,8).map(item).join('')))+
      section(t('其他计量项目','その他の利用枠'),card(m.slice(8).map(item).join('')))};
  }
  page('usage',usage);
})();

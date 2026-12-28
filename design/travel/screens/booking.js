(() => {
  'use strict';
  const {S,t,esc,icon,act,go,back,render,toast,page,btn,row,card,section,chip,sheet,close,ask,art}=T;
  const entries=Object.entries, clone=x=>JSON.parse(JSON.stringify(x)), get=id=>document.getElementById('bk-'+id);
  const tr=(s='')=>{ const [zh,ja=zh]=s.split('|'); return t(zh,ja); };
  const labels={
    transport:'交通',stay:'住宿|宿泊',gate:'门票|入場券',meal:'餐厅|レストラン',insurance:'保险|保険',other:'其他预约|その他の予約',pass:'周游券|周遊パス',
    plane:'飞机|飛行機',express:'新干线|新幹線',limited:'特急',train:'普通列车|普通列車',coach:'高速大巴|高速バス',night:'夜行巴士|夜行バス',
    metro:'地铁|地下鉄',tram:'电车|電車',bus:'市内公交|路線バス',rental:'租车|レンタカー',drive:'自驾|自家用車',boat:'轮船|フェリー',taxi:'出租车|タクシー',
    intent:'意向|候補',pending:'待确认|確認待ち',booked:'已订|予約済み',changed:'已变更|変更済み',cancel:'已取消|キャンセル済み',used:'已使用|使用済み',
    unpaid:'未付|未払い',part:'部分已付|一部支払い済み',paid:'已付|支払済み',unknown:'金额未定|金額未定',free:'免费|無料',none:'无待付|請求なし',
    qr:'二维码|QRコード',boarding:'登机牌|搭乗券',pdf:'PDF',photo:'照片|写真',shot:'订单截图|予約画面',mail:'确认邮件|確認メール',file:'文件|ファイル',web:'网址|ウェブサイト',dynamic:'动态码|動的コード',
    valid:'有效|有効',expired:'已过期|期限切れ',void:'已作废|無効',check:'待核实|要確認',all:'全部|すべて'
  };
  const L=k=>tr(labels[k]||k), options=keys=>Object.fromEntries(keys.split(' ').map(k=>[k,L(k)]));
  const pic=k=>({stay:'hotel',meal:'food',insurance:'lock',gate:'ticket',other:'book',night:'bus',coach:'bus',rental:'car',drive:'car',taxi:'car',tram:'train',metro:'train',limited:'train',express:'train',pass:'wallet',web:'globe',dynamic:'globe',photo:'image',shot:'image',pdf:'file',mail:'file'}[k]||k);
  const action=(label,fn,i='')=>btn(tr(label),fn,'link',i);
  const demo=(label,fn,i='')=>btn(tr(label),fn,'link demo-only',i);
  const primary=(label,fn,i='')=>btn(tr(label),fn,'btn primary',i);
  const press=(content,fn,cls='',name='')=>`<button type="button" class="bk-press ${cls}" ${name?'aria-label="'+esc(name)+'"':''} ${act(fn)}>${content}</button>`;
  const ib=(i,label,fn)=>press(icon(i),fn,'bk-ib',tr(label));
  const bar=(...items)=>`<div class="bk-bar">${items.join('')}</div>`;
  const pair=(...items)=>`<div class="bk-pair">${items.join('')}</div>`;
  const stack=(...items)=>`<div class="bk-stack">${items.join('')}</div>`;
  const hint=(s,i='alert')=>`<div class="bk-hint">${icon(i,17)}<span>${esc(s)}</span></div>`;
  const meta=s=>`<small class="bk-meta">${esc(s)}</small>`;
  const pill=(s,warn=false)=>`<span class="bk-pill${warn?' bk-attn':''}">${esc(s)}</span>`;
  const facts=items=>`<dl class="bk-facts">${items.filter(([,v])=>v!==''&&v!=null).map(([k,v])=>`<div><dt>${esc(tr(k))}</dt><dd>${esc(v)}</dd></div>`).join('')}</dl>`;
  const strip=items=>`<div class="bk-strip">${items.join('')}</div>`;
  const figure=name=>name==='food'?'<span class="bk-art bk-food" aria-hidden="true">'+icon('food',32)+'</span>':`<span class="bk-art" aria-hidden="true">${art(name)}</span>`;
  const addDate=(d,n=1)=>new Date(Date.parse(d)+86400000*n).toISOString().slice(0,10);
  const days=(a,b)=>Math.round((Date.parse(b)-Date.parse(a))/86400000);
  const tripDay=d=>days(S.trip.start,d)+1;
  const date=d=>d?d.slice(5).replace('-','/'):t('日期未定','日付未定');
  const long=d=>d?date(d.slice(0,10))+' '+d.slice(11):'';
  const atDay=()=>T.dateOf(S.params.day||S.day);
  const money=(n,c='JPY')=>n===''||n==null?L('unknown'):(c==='JPY'?T.yen(+n):c+' '+Number(n).toLocaleString('en-US'));
  function placeChoices(selected){
    const ids=new Set(T.tripPlaceIds());
    if(selected&&!['auto','none'].includes(selected))ids.add(selected);
    return Object.fromEntries([...ids].map(id=>[id,T.name(id)]));
  }
  function searchPlace(pick,backToDay){
    sheet(t('搜索地点','スポット検索'),input('地点名称|スポット名','query','','search')+
      '<div id="bk-results" aria-live="polite"></div>',backToDay?action('返回|戻る',backToDay,'back'):'');
    const q=get('query'),results=get('results');
    q.oninput=()=>{
      const text=q.value.trim().toLowerCase();
      if(!text){results.replaceChildren();return;}
      const matches=Object.values(S.places).filter(p=>[p.zh,p.ja].some(name=>name?.toLowerCase().includes(text)));
      results.innerHTML=matches.length?card(matches.map(p=>row(T.name(p.id),'',()=>{
        close();pick(p.id);
      },p.icon,S.placesData?.details[p.id]?.address)).join('')):meta(t('未找到地点','該当するスポットはありません'));
    };
    q.focus();
  }
  function placeField(key,label,current,options,openSearch){
    const choices=options||{'':t('暂不关联','未設定'),...placeChoices(current)};
    const open=openSearch||(()=>searchPlace(id=>{
      // Keep the open segment and the rest of its unsaved form intact.
      const select=get(key);
      if(!Array.from(select.options).some(option=>option.value===id))select.add(new Option(T.name(id),id));
      select.value=id;
      select.dispatchEvent(new Event('change'));
    }));
    const name=t('搜索地点','スポット検索')+' · '+tr(label);
    return '<div class="bk-place">'+input(label,key,current,choices)+ib('search',name,open)+'</div>';
  }
  const participants=()=>T.members();
  const memberName=(id,o)=>participants().find(m=>m.id===id)?.name||o?.memberNames?.[id]||id;
  const participantOptions=list=>Object.fromEntries(list.map(m=>[m.id,m.name]));
  const people=o=>o.memberIds?.map(id=>memberName(id,o))||o.party?.split(/[,、，]/).filter(Boolean)||[];
  const partyText=o=>people(o).join('、');
  function participantFields(d){
    const chosen=d.memberIds;
    const members=participants();
    const list=[...members,...chosen.filter(id=>!members.some(m=>m.id===id)).map(id=>({id,name:memberName(id,d)}))];
    return stack(meta(t('同行人','同行者')),strip(list.map(({id,name})=>chip(name,chosen.includes(id),()=>{
      d.memberIds=chosen.includes(id)?chosen.filter(key=>key!==id):[...chosen,id];
      d.size=Math.max(1,d.memberIds.length);
      d.memberNames={...d.memberNames,...participantOptions(members)};
      render();
    }))));
  }
  const nights=o=>days(o.date,o.end);
  const count=o=>o.size+t(' 人','名');
  const nightCount=o=>nights(o)+t(' 晚','泊');
  const ride=o=>o.type==='transport';
  const stay=o=>o.type==='stay';
  const fixed=o=>['booked','changed'].includes(o.status);
  const active=o=>!['cancel','used'].includes(o.status);
  const mode=o=>ride(o)?o.legs[0].mode:o.type;
  const formatTitle=o=>o.localTitle?T.name(o.place):o.title||[o.legs?.[0]?.from,o.legs?.at(-1)?.to].join(' → ');
  const amount=o=>o.total===''?'':+o.total*(o.unit==='each'?o.size:1);
  const due=o=>o.status==='cancel'?Math.max(0,+o.charged-o.paid):amount(o)===''?'':Math.max(0,amount(o)-o.paid);
  const payment=o=>o.status==='cancel'?!due(o)?'none':'unpaid':amount(o)===''?'unknown':!amount(o)?'free':+o.paid<=0?'unpaid':due(o)>0?'part':'paid';
  const localZone=()=>S.trip.zone||'Asia/Tokyo';
  const offset=(id,d)=>{
    const n=T.offset(id,d||S.trip.start);
    return 'UTC'+(n>=0?'+':'−')+Math.floor(Math.abs(n)/60)+(n%60?':'+String(Math.abs(n)%60).padStart(2,'0'):'');
  };
  const zone=(id,d)=>id+' · '+offset(id,d);
  const zones=d=>Object.fromEntries(T.zones.map(id=>[id,zone(id,d)]));
  const utc=(d,h,z)=>d&&h?Date.parse(d+'T'+h+'Z')/60000-T.offset(z,d):NaN;
  const minutes=l=>utc(l.end,l.arrive,l.tz2)-utc(l.date,l.time,l.tz);
  const duration=m=>m>0?[(m>=60?Math.floor(m/60)+t(' 小时','時間'):''),(m%60?m%60+t(' 分','分'):'')].join(' ').trim():'—';
  const leg=(mode,date,from,to,time,arrive,extra={})=>({mode,date,end:date,from,to,time,arrive,tz:localZone(),tz2:localZone(),state:'valid',...extra});
  function base(id,type,title,date,extra={}){
    const members=participants(),memberNames=participantOptions(members);
    return {id,type,title,date,end:date,status:'booked',zone:localZone(),memberNames,memberIds:members.map(m=>m.id),party:members.map(m=>m.name).join('、'),
      size:members.length,paid:0,linked:0,total:'',currency:'JPY',unit:'total',payer:'me',split:'me',remind:30,history:[],...extra};
  }
  const hotelDefaults={time:'15:00',until:'11:00',autoStart:true,autoEnd:true};
  function initial(){
    if(S.trip.sample===false)return {orders:[],files:[],seq:10,ic:'',loose:[]};
    const orders=[
      base('flight','transport','Tokyo → Sapporo','2027-02-08',{total:30000,paid:30000,linked:30000,ref:'6YH8K2',place:'airport',time:'07:40',end:'2027-02-15',provider:'Sora Air',url:'https://air.example/check-in',legs:[
        leg('plane','2027-02-08','東京・羽田','新千歳','07:40','09:15',{company:'Sora Air',code:'SR 051',terminal:'T2',terminal2:'D',gate:'56',seat:'18A',seat2:'18B',bags:'20 kg',checkin:'2027-02-07T07:40',meet:'2027-02-08T07:00',toId:'airport'}),
        leg('plane','2027-02-15','新千歳','東京・羽田','16:35','18:15',{company:'Sora Air',code:'SR 062',terminal:'D',terminal2:'T2',gate:'12',seat:'22C',seat2:'22D',bags:'20 kg',fromId:'airport'})
      ]}),
      base('hotel','stay','札幌グランドホテル','2027-02-08',{...hotelDefaults,breakfast:true,room:'ツイン',overrides:{},end:'2027-02-11',place:'hotel',address:'北海道札幌市中央区北1条西4丁目',phone:'011-000-0820',provider:'Yohaku Travel',ref:'SGH-208051',url:'https://stay.example/reservations',total:45000,paid:10000,linked:10000,deadline:'2027-02-06T18:00',fee:9000,bagPolicy:'07:00–21:00',drop:'2027-02-08T10:30',pickup:'2027-02-11T11:30',leave:'10:00',latest:'23:00'}),
      base('jr','transport','快速エアポート 81','2027-02-10',{place:'otaru',time:'08:52',provider:'JR 北海道',ref:'HK-209 814',total:800,url:'https://rail.example/ticket',legs:[
        leg('train','2027-02-10','札幌','小樽','08:52','09:25',{fromId:'sapporo',toId:'otaru',company:'JR 北海道',code:'快速エアポート 81',platform:'3',coach:'4',seat:'12A',seat2:'12B',class:'指定席',meet:'2027-02-10T08:42'})
      ]}),
      base('sushi','meal',T.name('sushi'),'2027-02-10',{localTitle:true,place:'sushi',time:'12:00',until:'13:00',ref:'OT-311',address:'小樽市花園1丁目',phone:'0134-00-0120',course:'おまかせ',table:'カウンター',deadline:'2027-02-09T12:00',total:6000}),
      base('gate','gate','小樽運河クルーズ','2027-02-10',{time:'16:00',until:'16:40',place:'canal',ref:'OTR-8816',last:'15:45',total:8000,paid:3000,linked:3000,url:'https://canal.example/qr',entrance:'中央橋',tier:'Day cruise'}),
      base('onsen','stay','登別温泉 森の宿','2027-02-11',{...hotelDefaults,overrides:{},place:'onsen',end:'2027-02-13',room:'和室',address:'北海道登別市登別温泉町 18',ref:'NB-27-02',status:'pending',deadline:'2027-02-10T18:00',bagPolicy:'10:00–18:00'})
    ];
    const files=[
      {id:'rail',order:'jr',name:'JR · 北海道',kind:'pdf',segments:[0],pages:2,loc:1,visible:true},
      {id:'air',order:'flight',name:'Sora Air',kind:'boarding',segments:[0,1],pages:4,loc:1,visible:true},
      {id:'room',order:'hotel',name:'SGH-208051.pdf',kind:'pdf',pages:3,visible:true,loc:1},
      {id:'boat',order:'gate',name:'Canal Cruise',kind:'dynamic',url:'https://canal.example/qr',visible:true},
      {id:'pass',order:'pass',name:'JR Hokkaido Mini',kind:'qr',visible:true},
      {id:'mail',order:'hotel',name:'Reservation.eml',kind:'mail',visible:false},
      {id:'confirm',order:'onsen',name:'Noboribetsu.pdf',kind:'pdf',missing:true,pages:2,visible:false}
    ];
    return {orders,files,seq:10,pass:base('pass','pass','JR Hokkaido Mini','2027-02-08',{holder:'me',memberIds:['me'],party:memberName('me'),size:1,region:'JR 北海道 · 道央',rule:'5 days',end:'2027-02-12',total:6000,enabled:true,uses:[
      {route:'新千歳 → 札幌',date:'2027-02-08',fare:2200,extra:0,used:true},
      {route:'札幌 → 旭川',date:'2027-02-09',fare:3000,extra:400,used:true},
      {route:'札幌 → 登別',date:'2027-02-11',fare:2000,extra:0,used:false}
    ]}),ic:'Suica',loose:[]};
  }
  const db=()=>S.bookingData??=initial();
  const uid=()=>'bk'+(++db().seq);
  const find=id=>id==='pass'?db().pass:db().orders.find(o=>o.id===({stay:'hotel',air:'flight',restaurant:'sushi',meal:'sushi',entry:'gate',plane:'flight',train:'jr',ticket:'gate',rail:'jr',transport:'jr'}[id]||id));
  const attachments=o=>db().files.filter(f=>f.order===o.id);
  const online=f=>['web','dynamic'].includes(f.kind);
  const passState=o=>o.void?'void':!o.enabled?'pending':o.end<(S.phase==='after'?addDate(S.trip.end):S.phase==='during'?atDay():'')?'expired':'valid';
  const ticketState=(f,o=find(f.order))=>o?.status==='cancel'?'void':o?.status==='used'?'used':o?.type==='pass'&&passState(o)!=='valid'?passState(o):f.state||'valid';
  const goOrder=o=>go(o.type==='pass'?'pass':'booking',{id:o.id});
  const openTicket=(f,segment)=>go('ticket',{id:f.order,file:f.id,segment});
  const openPlan=(d,o)=>{S.day=tripDay(d);go('plan',{day:S.day,booking:o.id});};
  const importFiles=(o,extra={})=>go('import',{source:'booking',scope:'booking',kind:'booking',booking:o?.id,day:S.day,...extra});
  const cloud=(o,f)=>go('cloud',{source:'booking',scope:'booking',booking:o?.id,day:S.day,file:f?.name});
  const goEdit=(o)=>go(o?.type==='stay'?'stay':o?.type==='transport'?'transport':'bkEdit',{id:o?.id,edit:true});
  const showPlace=id=>go('place',{id});

  // The day view reads the same per-night override as the hotel editor.
  const sideKey=side=>side==='start'?'am':'pm';
  function nightFor(day,side){
    const d=T.dateOf(day);
    const night=side==='start'?addDate(d,-1):d;
    return db().orders.find(o=>stay(o)&&fixed(o)&&o.date<=night&&night<o.end);
  }
  function bookAnchors(day){
    const date=T.dateOf(day);
    function side(which){
      const o=nightFor(day,which);
      if(!o)return null;
      const choice=o.overrides?.[date]?.[sideKey(which)]||'auto';
      const auto=choice==='auto';
      if(choice==='none'||auto&&!(which==='start'?o.autoStart:o.autoEnd))return null;
      const placeId=auto?o.place:choice;
      return {placeId:placeId||null,title:auto?o.title:T.name(placeId),stayId:o.id};
    }
    return {start:side('start'),end:side('end')};
  }
  function setBookAnchor(day,side,placeId){
    const o=nightFor(day,side);
    if(!o)return false;
    const map=o.overrides??={};
    const v=map[T.dateOf(day)]??={};
    v[sideKey(side)]=placeId||'none';
    return true;
  }

  const demoOrders={'n-sapporo':'jr','n-otaru':'jr','n-sushi':'sushi','n-checkin':'hotel','n-hotel':'hotel'};
  const nodeOrder=n=>n.booking||(S.trip.sample!==false&&demoOrders[n.id]);
  const historical=n=>n.actualIn||n.actual||['done','visited','completed','arrived'].includes(n.status);
  const schedule=()=>Object.values(S.days).flat();
  function unlock(o){
    for(const n of schedule()){
      if(nodeOrder(n)!==o.id||historical(n))continue;
      n.locked=false;
      n.cost=0;
      n.timing='flex';
      if(n.arrivalTime){
        delete n.arrivalPlaceId;
        delete n.arrivalTime;
        n.minutes=0;
      }
      if(n.anchor)delete n.anchor;
    }
  }

  // A fixed connection replaces only the chosen edge. Preserve its previous
  // inputs so cancelling the reservation restores the exact prior movement.
  const edgeKeys=['manual','travel','mode','distance','fare','legFrom','legOrigin','scheduled'];
  function applyEdge(o,enabled){
    const {from,to,original}=o.edge;
    const n=schedule().find(n=>n.id===to);
    if(!n||historical(n))return;
    const l=o.legs[0];
    if(!enabled||l.state==='void'){
      if(n.manual?.bookingId===o.id){
        for(const k of edgeKeys)delete n[k];
        Object.assign(n,clone(original));
      }
      return;
    }
    const mode=({tram:'train',express:'train',limited:'train',metro:'train',coach:'bus',night:'bus',drive:'car',rental:'car'})[l.mode]||l.mode;
    n.manual={from,mode,travel:minutes(l),fare:o.currency==='JPY'&&amount(o)!==''?amount(o):null,
      summary:l.code||l.line||formatTitle(o),distance:null,depart:l.time,arrive:l.arrive,bookingId:o.id};
  }
  function checkoutTime(o){
    if(o.leave)return o.leave;
    const day=tripDay(o.end);
    const start=S.planData?.meta[day]?.start||S.days[day]?.[0]?.time||S.trip.departure||'08:30';
    return o.until&&o.until<start?o.until:start;
  }

  // Only the first projection carries the price. Completed visits stay on
  // their original day and system anchors are maintained by planAnchors.
  function projections(o){
    const nodes=[];
    function add(suffix,date,time,placeId,title,minutes=0,extra={}){
      const day=tripDay(date);
      if(!S.days[day]||date>S.trip.end||!time)return;
      const id=o.id+'-'+suffix;
      nodes.push({day,node:{id,booking:o.id,placeId,title,time,minutes,locked:true,status:'planned',travel:null,mode:'walk',
        cost:nodes.length||o.edge||o.currency!=='JPY'?0:amount(o),...extra}});
    }
    if(ride(o))o.legs.forEach((l,i)=>{
      if(l.state==='void'||o.edge&&i===0)return;
      const extra={kind:'transport',segment:i,mode:l.mode};
      const sameDay=l.end===l.date;
      add('out'+i,l.date,l.time,l.fromId,l.from+' → '+l.to,sameDay?minutes(l):0,{
        ...extra,arrivalPlaceId:sameDay?l.toId:null,arrivalTime:sameDay?l.arrive:null
      });
      if(!sameDay)add('in'+i,l.end,l.arrive,l.toId,t('抵达 ','到着 ')+l.to,0,extra);
    });
    else if(stay(o)){
      const [date,time]=o.arrival?o.arrival.split('T'):[o.date,o.time];
      add('in',date,time,o.place,t('入住 ','チェックイン ')+o.title,0,{kind:'checkin'});
      add('out',o.end,checkoutTime(o),o.place,t('退房 ','チェックアウト ')+o.title,0,{kind:'checkout'});
      for(const [key,label] of [['drop','寄存|預け入れ'],['pickup','取行李|荷物受取']]){
        if(o[key])add(key,o[key].slice(0,10),o[key].slice(11),o.place,tr(label)+' · '+o.title,0,{kind:'bag'});
      }
    }else if(o.type!=='insurance'&&o.type!=='pass')add('visit',o.date,o.time,o.place,formatTitle(o),o.until&&o.end===o.date?utc(o.end,o.until,o.zone)-utc(o.date,o.time,o.zone):0);
    return nodes;
  }
  function insertNode(day,node){
    const list=S.days[day];
    // Checkout belongs to the departure from this hotel, even when the
    // reservation allows staying until well after the first train.
    const idx=list.findIndex(n=>{
      if(n.anchor==='start')return false;
      if(n.anchor==='end')return true;
      if(node.kind==='checkout')return !(n.kind==='checkin'&&n.booking===node.booking);
      return n.time>node.time;
    });
    list.splice(idx<0?list.length:idx,0,node);
  }
  function applyPlan(o,enabled){
    o.projected=enabled;
    if(o.edge)applyEdge(o,enabled);
    const generated=new Map();
    for(const list of Object.values(S.days)){
      for(let i=list.length-1;i>=0;i--){
        const n=list[i];
        const sampleIn=o.id==='hotel'&&n.id==='n-checkin';
        if((sampleIn||n.booking===o.id&&n.id.startsWith(o.id+'-'))&&!historical(n)){
          generated.set(n.id,n);
          list.splice(i,1);
        }
      }
    }
    if(!enabled)return;
    const prior=schedule();
    for(const {day,node} of projections(o)){
      if(prior.some(n=>n.id===node.id))continue;
      if(o.id==='hotel'&&node.kind==='checkin'){
        if(prior.some(n=>n.id==='n-checkin'))continue;
        if(generated.has('n-checkin')){
          node.id='n-checkin';
          node.minutes=generated.get(node.id).minutes;
        }
      }
      insertNode(day,Object.assign(generated.get(node.id)||{},node));
    }
  }
  function updateDemo(o){
    if(S.trip.sample===false||stay(o))return;
    for(const n of schedule()){
      if(demoOrders[n.id]!==o.id||n.id==='n-hotel'||historical(n))continue;
      const destination=n.id==='n-otaru';
      const source=o.legs?.[0]||o;
      const day=tripDay(destination?source.end:source.date);
      const list=Object.values(S.days).find(list=>list.includes(n));
      n.time=destination?source.arrive:source.time;
      n.locked=!!n.time;
      if(!destination)n.cost=o.currency==='JPY'?amount(o):0;
      if(S.days[day]&&S.days[day]!==list){
        list.splice(list.indexOf(n),1);
        insertNode(day,n);
      }
    }
  }
  function saveOrder(next){
    const old=find(next.id);
    const changed=old&&['date','end','time','until','arrival','leave','latest','total','legs','place'].some(k=>JSON.stringify(old[k])!==JSON.stringify(next[k]));
    const o=old?Object.assign(old,next):next;
    if(!old)db().orders.push(o);
    if(o.status==='cancel'){
      if(o.edge)applyEdge(o,false);
      unlock(o);
    }else if(o.type!=='pass'){
      if(changed)updateDemo(o);
      const project=o.projected??fixed(o);
      if(!old||o.edge||o.projected!==undefined||changed&&o.id==='hotel')applyPlan(o,project);
      if(stay(o)&&fixed(o)){
        const previous=db().orders.find(a=>a.id==='hotel'&&a!==o&&fixed(a)&&a.end===o.date&&!a.projected);
        if(previous)applyPlan(previous,true);
      }
    }
    T.planAnchors?.();
    T.syncJourney?.();
    return o.id;
  }
  function bookImport(item){
    if(item.id&&find(item.id))return null;
    const date=T.dateOf(item.day),hotel=item.type==='stay';
    const time=item.time||(hotel?'15:00':'');
    const order=base(item.id||uid(),hotel?'stay':'gate',item.title||T.name(item.placeId),date,{
      batchId:item.batchId,place:item.placeId,time,total:item.cost??'',projected:!['pending','intent'].includes(item.status),
      status:item.status||'booked',deadline:item.deadline,ref:item.ref,address:item.address
    });
    if(hotel)Object.assign(order,hotelDefaults,{overrides:{},time,end:T.dateOf(item.endDay||(+item.day+(item.nights||3))),until:item.until||'11:00',arrival:item.arrival,leave:item.leave,latest:item.latest});
    else if(item.until)order.until=item.until;
    else if(item.minutes&&time){
      const until=new Date(Date.parse(date+'T'+time+'Z')+item.minutes*60000).toISOString();
      order.end=until.slice(0,10);order.until=until.slice(11,16);
    }
    return saveOrder(order);
  }
  function bookRemove(id){
    const o=find(id);
    if(!o)return;
    applyPlan(o,false);
    db().orders=db().orders.filter(a=>a!==o);
    db().files=db().files.filter(f=>f.order!==id);
    T.planAnchors?.();
    T.syncJourney?.();
  }
  function bookAttach(orderId,file){
    if(!find(orderId))return null;
    const id=uid(),pages=Array.isArray(file.pages)?file.pages.length:file.pages;
    const kind=file.kind||'file';
    db().files.push({id,order:orderId,kind,name:file.name,pages:pages||1,loc:file.loc||1,
      url:file.url||(kind==='web'?file.src:''),image:typeof file.src==='string'&&/^(blob:|data:image\/)/.test(file.src)?file.src:'',
      visible:file.visible??true,state:file.state||'check'});
    return id;
  }
  function bookDetach(fileId){
    db().files=db().files.filter(f=>f.id!==fileId);
  }
  Object.assign(T,{bookDB:db,bookTitle:formatTitle,saveOrder,bookImport,bookRemove,bookAttach,bookDetach,bookAnchors,setBookAnchor});

  function linkPlan(o){
    const rows=projections(o);
    if(!rows.length)return warn('请先核对旅行日期和使用时刻|旅行期間と利用時刻を確認してください');
    sheet(t('加入行程','旅程に追加'),card(rows.map(({day,node:n})=>row('D'+day+' · '+n.title,n.time,null,'calendar')).join('')),
      primary('确认加入|追加を確定',()=>{applyPlan(o,true);T.planAnchors?.();close();render();}));
  }

  // Form controls keep one draft per navigation entry.
  function input(label,key,value='',type='text',placeholder=''){
    const id='bk-'+key, val=value??'';
    const attrs=`id="${id}" data-bk="${key}"`;
    if(type==='check')return `<label class="bk-check"><input ${attrs} type="checkbox" ${val?'checked':''}><span>${esc(tr(label))}</span></label>`;
    const field=typeof type==='object'?`<select ${attrs}>${entries(type).map(([v,l])=>`<option value="${esc(v)}" ${String(val)===v?'selected':''}>${esc(l)}</option>`).join('')}</select>`:
      `<input ${attrs} type="${type}" value="${esc(val)}" placeholder="${esc(tr(placeholder))}" ${type==='number'?'min="0" step="any" inputmode="decimal"':''}>`;
    return `<label class="field bk-field"><span>${esc(tr(label))}</span>${field}</label>`;
  }
  const value=k=>get(k).type==='checkbox'?get(k).checked:get(k).value.trim();
  const form=(d,prefix='')=>(key,label,type='text',placeholder='')=>input(label,prefix+key,d[key],type,placeholder);
  function mountDraft(d,change){
    return root=>{
      root.querySelectorAll('[data-bk]').forEach(el=>{
        const [k,idx]=el.dataset.bk.split(':');
        const target=idx==null?d:d.legs[idx];
        const update=()=>target[k]=el.type==='checkbox'?el.checked:el.value;
        el.oninput=update;
        el.onchange=()=>{update();change?.(k,target,idx);};
      });
    };
  }
  const warn=s=>toast(tr(s));
  const recover=()=>{S.scenario='normal';close();render();};
  function firstUse(label,add){
    return '<div class="bk-empty">'+figure('empty')+'<strong>'+esc(label)+'</strong>'+primary('新增|追加',add,'add')+action('从文件导入|ファイルから読み込む',()=>importFiles(),'file')+'</div>';
  }
  function scenario(empty,add){
    const k=S.scenario;
    if(!['loading','empty','error'].includes(k))return '';
    const error=k==='error',loading=k==='loading';
    return `<div class="bk-empty">${figure(loading?'train':'empty')}<strong>${loading?t('正在整理本机资料','端末のデータを整理中'):error?t('原件索引读取失败','原本の一覧を読み込めません'):empty}</strong>${loading?'<progress></progress>':''}${k==='empty'?primary('新增|追加',add,'add')+action('从文件导入|ファイルから読み込む',()=>importFiles(),'file'):''}${error?action('重试|再試行',recover,'refresh'):demo(loading?'完成加载|読み込みを完了':'查看示例|サンプルを見る',recover,'refresh')}</div>`;
  }
  const offline=()=>S.scenario==='offline'?bar(meta(t('离线 · 本机资料','オフライン・端末のデータ')),action('重连|再接続',recover,'refresh')):'';

  function addOrder(){
    const create=(pageId,type)=>()=>{if(S.scenario==='empty')S.scenario='normal';go(pageId,{create:true,type});};
    sheet(t('新增预订','予約を追加'),card(['transport','stay','meal','gate','insurance','other','pass'].map(k=>row(L(k),'',create(({transport:'transport',stay:'stay',pass:'pass'})[k]||'booking',k),k==='transport'?'train':pic(k))).join('')),action('从文件导入|ファイルから読み込む',()=>importFiles(),'file'));
  }
  const orderTypes='all transport stay gate meal insurance other pass';
  function filterSheet(p){
    const opts=[['status','预订状态|予約状況',options('all intent pending booked changed cancel used')],['pay','付款进度|支払い状況',options('all unpaid part paid unknown free none')]];
    sheet(t('筛选预订','予約を絞り込む'),stack(input('使用日期|利用日','filterDay',p.dayFilter,'date'),...opts.map(([k,l,v])=>input(l,k,p[k]||'all',v)),input('48 小时内到期|48時間以内に期限を迎える','soon',p.soon,'check')),
      pair(btn(t('重置','リセット'),()=>{Object.assign(p,{type:'all',status:'all',pay:'all',dayFilter:'',soon:false});close();render();}),primary('应用|適用',()=>{Object.assign(p,{status:value('status'),pay:value('pay'),dayFilter:value('filterDay'),soon:value('soon')});close();render();})));
  }
  function soon(o){
    const now=S.phase==='before'?addDate(S.trip.start,-3)+'T10:00':S.phase==='during'?atDay()+'T08:00':addDate(S.trip.end)+'T09:00';
    return active(o)&&[o.deadline,o.payDate,o.legs?.[0].checkin,o.type==='pass'&&o.end+'T23:59'].some(d=>d&&d>=now&&Date.parse(d)-Date.parse(now)<=172800000);
  }
  function summary(o){
    const l=o.legs?.[0],d=stay(o)?date(o.date)+' – '+date(o.end)+' · '+nightCount(o):[o.time||date(o.date),l?.arrive?'→ '+l.arrive:'',l&&l.date!==l.end?date(l.end):'',o.legs?.length>1?o.legs.length+t(' 段','区間'):''].filter(Boolean).join(' ');
    const title=l?l.from+' → '+l.to:formatTitle(o);
    const img=figure(stay(o)?'hotel':ride(o)?l.mode==='plane'?'plane':'train':o.type==='meal'?'food':o.type==='pass'?'stamp':'canal');
    const detail=`<span class="bk-ordertext">${meta([L(mode(o)),d,count(o)].join(' · '))}<strong>${esc(title)}</strong><span class="bk-flags">${pill(L(o.status))}${pill(L(payment(o)))}${soon(o)?pill(t('临期','期限間近'),true):''}</span></span>`;
    return press(S.theme==='journal'?detail+img:S.theme==='objects'?`<span class="bk-buckle">${icon(pic(mode(o)),24)}</span>`+detail+icon('right',15):img+detail+icon('right',15),()=>goOrder(o),'bk-order');
  }
  page('bookings',()=>{
    const p=S.params,activeFilter=p.status&&p.status!=='all'||p.pay&&p.pay!=='all'||p.dayFilter||p.soon;
    const list=allOrders().filter(o=>(!p.type||p.type==='all'||p.type===o.type)&&(!p.status||p.status==='all'||p.status===o.status)&&(!p.pay||p.pay==='all'||p.pay===payment(o))&&(!p.dayFilter||(ride(o)?o.legs.some(l=>l.date<=p.dayFilter&&l.end>=p.dayFilter):o.date<=p.dayFilter&&o.end>=p.dayFilter))&&(!p.soon||soon(o))).sort((a,b)=>(a.date+a.time).localeCompare(b.date+b.time));
    const filters=strip(entries(options(orderTypes)).map(([k,l])=>chip(l,k===(p.type||'all'),()=>{p.type=k;render();})));
    const countLine=bar(action('票券夹|チケット',()=>go('tickets'),'ticket'),action('离线检查|オフライン確認',()=>go('bkOffline'),'download'),action(activeFilter?'已筛选|絞込中':'筛选|絞り込み',()=>filterSheet(p),'filter'));
    const rows=list.map((o,i)=>`${list[i-1]?.date===o.date?'':`<div class="bk-date"><b>${date(o.date)}</b> ${new Date(o.date).toLocaleDateString(S.lang==='ja'?'ja-JP':'zh-CN',{weekday:'short',timeZone:'UTC'})}<i></i></div>`}${summary(o)}`).join('');
    return {title:t('预订','予約一覧'),actions:bar(ib('file','从文件导入|ファイルから読み込む',()=>importFiles()),ib('add','新增预订|予約を追加',addOrder)),
      body:scenario(t('还没有预订','予約はまだありません'),addOrder)||(!allOrders().length&&firstUse(t('还没有预订','予約はまだありません'),addOrder))||offline()+filters+countLine+(rows||stack(hint(t('没有匹配的预订','該当する予約がありません'),'search'),action('清除筛选|絞り込みを解除',()=>{S.params={};render();})))+
      card(row(t('云端办理','クラウドに依頼'),'',()=>cloud(),'cloud')+row(t('从文件导入','ファイルから読み込む'),'',()=>importFiles(),'file'))};
  });

  // Ticket artwork uses the same data as the reservation and the offline wallet.
  function routeArt(o,l,index=0,holder=0){
    const number=l.code||l.company||L(l.mode),cross=l.date!==l.end,seat=holder?l['seat'+(holder+1)]:l.seat;
    const point=(name,time,d,z)=>`<span class="bk-end"><small>${date(d)}${l.tz!==l.tz2?' · '+offset(z,d):''}</small><b>${esc(time||'—')}</b><strong>${esc(name)}</strong></span>`;
    const times=`<div class="bk-times">${point(l.from,l.time,l.date,l.tz)}<span class="bk-line">${icon(pic(l.mode),20)}<i></i><small>${esc(duration(minutes(l)))}</small>${cross?pill(days(l.date,l.end)===1?t('次日','翌日'):date(l.end)):''}</span>${point(l.to,l.arrive,l.end,l.tz2)}</div>`;
    const parts=[['站台|番線',l.platform],['航站楼|ターミナル',l.terminal],['登机口|搭乗口',l.gate],['车厢|号車',l.coach],['座位|座席',seat],['席别|座席種別',l.class],['集合|集合',l.meet?.slice(11)],['登船|乗船',l.board?.slice(11)]].filter(a=>a[1]).slice(0,4);
    const stub=parts.length?`<div class="bk-cells">${parts.map(([k,v])=>`<span>${meta(tr(k))}<b>${esc(v)}</b></span>`).join('')}</div>`:'';
    const head=`<div class="bk-band">${icon(pic(l.mode),18)}<strong>${esc(number)}</strong>${o.legs.length>1?`<span>0${index+1} / 0${o.legs.length}</span>`:''}</div>`;
    const scene=figure(l.mode==='plane'?'plane':/train|express|limited|metro|tram/.test(l.mode)?'train':'city');
    const magazine=`${head}${times}${stub}<div class="bk-code"><span></span>${esc(o.ref||l.company||'')}</div>`;
    const journal=`<div class="bk-paperhead">${scene}${head}<i>${date(l.date)}</i></div>${times}${stub}`;
    const objects=`<div class="bk-shell">${scene}${head}</div><div class="bk-insert">${times}${stub}</div>`;
    return `<article class="bk-fare">${({magazine,journal,objects})[S.theme]}</article>`;
  }
  function stayArt(o){
    const scene=figure('hotel'),name=`<div class="bk-hotelname">${meta(o.provider||L('stay'))}<strong>${esc(o.title)}</strong></div>`;
    const dates=`<div class="bk-times"><span class="bk-end">${meta(t('入住','チェックイン'))}<b>${date(o.date)}</b><strong>${esc(o.time)}</strong></span><span class="bk-line">${icon('hotel')}${esc(nightCount(o))}</span><span class="bk-end">${meta(t('退房','チェックアウト'))}<b>${date(o.end)}</b><strong>${esc(o.until)}</strong></span></div>`;
    const room=`<div class="bk-room">${icon('people',16)}${esc([count(o),o.room,o.breakfast?t('含早餐','朝食付き'):t('不含早餐','朝食なし')].filter(Boolean).join(' · '))}</div>`;
    const journal=`<div class="bk-paperhead">${scene}${name}</div>${dates}${room}`;
    const objects=`<div class="bk-shell">${scene}${name}</div><div class="bk-insert">${room}${dates}</div>`;
    const magazine=`${scene}${name}${dates}${room}`;
    return `<article class="bk-fare bk-hotel">${({magazine,journal,objects})[S.theme]}</article>`;
  }
  function reservationArt(o){
    return `<article class="bk-fare bk-other">${figure(o.type==='meal'?'food':o.type==='pass'?'stamp':'canal')}<div>${meta(L(o.type))}<strong>${esc(formatTitle(o))}</strong>${esc([date(o.date),o.time,count(o)].filter(Boolean).join(' · '))}</div></article>`;
  }
  const artwork=(o,i=0,h=0)=>ride(o)?routeArt(o,o.legs[i],i,h):stay(o)?stayArt(o):reservationArt(o);
  const nextFile=(o,i)=>attachments(o).find(f=>f.visible&&(!f.segments||f.segments.includes(i))&&ticketState(f)==='valid');
  function seatFields(m){
    const rail=['code','platform','coach','class','seat','seat2'],local=['line','direction','transfer','exit'],bus=['code','meetPoint','seat','seat2'],drive=['model','insurance','reservation'];
    return ({plane:['code','terminal','terminal2','gate','seat','seat2','bags','checkin'],train:rail,limited:rail,express:rail,coach:bus,night:bus,bus:local,metro:local,tram:local,rental:drive,drive,boat:['line','cabin','board'],taxi:['reservation','estimate','actual']})[m];
  }
  const spec={code:'班次|便名・列車名',platform:'站台|番線',coach:'车厢|号車',class:'指定席 / 自由席|指定席・自由席',seat:'座位 1|座席 1',seat2:'座位 2|座席 2',terminal:'出发航站楼|出発ターミナル',terminal2:'到达航站楼|到着ターミナル',gate:'登机口|搭乗口',bags:'行李额度|手荷物許容量',checkin:'值机开放|チェックイン開始',meetPoint:'集合位置|集合場所',line:'线路 / 航线|路線・航路',direction:'方向|方面',transfer:'换乘|乗り換え',exit:'出口',model:'车型|車種',insurance:'保险|保険',reservation:'预约编号|予約番号',cabin:'舱位|船室',board:'登船时间|乗船時刻',estimate:'预计车费|予想運賃',actual:'实际车费|実際の運賃',
    table:'座位偏好|席の希望',course:'套餐|コース',allergy:'忌口 / 过敏|苦手な食材・アレルギー',last:'最晚入场|最終入場',tier:'票种|券種',entrance:'入口',sale:'开售时间|発売時刻',policy:'保障范围|補償範囲',line24:'紧急联络|緊急連絡先',service:'项目|内容',person:'联系人|担当者'};
  const extraKeys=o=>({meal:['table','course','allergy'],gate:['entrance','tier','last','sale'],insurance:['policy','line24'],other:['service','person']})[o.type]||[];
  const keyType=k=>['board','checkin','sale'].includes(k)?'datetime-local':k==='last'?'time':['actual','estimate'].includes(k)?'number':'text';
  const keyInfo=(d,keys)=>keys.map(k=>[spec[k],keyType(k)==='datetime-local'?long(d[k]):d[k]]);

  const detailLeg=(o,l,i)=>card(facts([['运营方|運行会社',l.company],['出发时区|出発地の時間帯',zone(l.tz,l.date)],['到达时区|到着地の時間帯',l.tz!==l.tz2?zone(l.tz2,l.end):''],['集合时间|集合日時',long(l.meet)],...keyInfo(l,seatFields(l.mode))])+
    (l.fromId?row(l.from,'',()=>showPlace(l.fromId),'pin'):'')+(l.toId?row(l.to,'',()=>showPlace(l.toId),'pin'):'')+
    row(t('查看区间','区間を見る'),date(l.date),()=>go('external',{id:l.toId,from:l.fromId,to:l.toId,origin:l.from,destination:l.to,mode:'route',travel:['rental','drive','taxi'].includes(l.mode)?'car':'train',order:true}),'route')+
    (fixed(o)&&l.state==='valid'?row(t('本段状态','区間の状態'),L(l.state),()=>legStatus(o,i),'check'):''));
  function legStatus(o,i){
    const l=o.legs[i];
    sheet(l.from+' → '+l.to,card(['used','void'].map(state=>row(L(state),'',()=>ask(L(state),state==='used'?t('仅在已乘坐后确认。其他区间保持原状。','乗車後に確定してください。他の区間は変更しません。'):t('仅在运营方已确认取消后记录。此段不可再出示，保留原件，不自动退款。','運行会社の取消確認後に記録します。この区間は提示できなくなります。原本を残し、自動返金はしません。'),t('确认记录','記録を確定'),()=>{l.state=state;if(state==='void'){if(o.id==='jr')unlock(o);saveOrder(o);}render();},state==='void'),'ticket')).join('')));
  }


  function stayTimes(o){
    return facts([['最晚入住|最終チェックイン',o.latest],['计划到店|到着予定',long(o.arrival)],['实际到店|実際の到着',long(o.real)],['寄存|預け入れ',long(o.drop)],['计划离店|出発予定',o.leave],['取行李|荷物受取',long(o.pickup)]]);
  }
  function planStay(o){
    if(!active(o))return '';
    const other=db().orders.filter(a=>stay(a)&&a!==o&&active(a));
    const change=other.find(a=>a.date===o.end);
    const overlap=other.find(a=>a.date<o.end&&a.end>o.date);
    const daysRows=Array.from({length:nights(o)+1},(_,i)=>{
      const d=addDate(o.date,i),sides=staySides(o,d);
      return row(date(d),[i===0?t('入住','チェックイン'):sides.am,i===nights(o)?t('退房','チェックアウト'):sides.pm].join(' · '),()=>editDay(o,d),'calendar');
    }).join('');
    return section(t('每天的起终点','各日の出発地と帰着地'),card(daysRows,'bk-stay-days')+
      (overlap?hint(t('住宿重叠 · ','宿泊の重複・')+overlap.title):'')+
      (change?card(row(t('换酒店','宿の移動'),date(o.end),()=>switchHotel(o,change),'swap',o.title+' → '+change.title)):''),
      action('到店与寄存|到着・荷物',()=>arrival(o),'bag'));
  }
  const staySides=(o,d)=>{
    const v=o.overrides[d]||{};
    const options=(am)=>({auto:(am?o.autoStart:o.autoEnd)?am?t('酒店出发','ホテル発'):t('回酒店','ホテル着'):t('未设','未設定'),none:t('取消一次','この日はなし'),...placeChoices(v[am?'am':'pm'])});
    return {am:options(true)[v.am||'auto'],pm:options(false)[v.pm||'auto'],options};
  };
  function editDay(o,d,v=o.overrides[d]||{}){
    const side=staySides(o,d),inDay=d===o.date,outDay=d===o.end;
    const read=()=>({am:inDay?'auto':value('am'),pm:outDay?'auto':value('pm')});
    const field=(key,label)=>{
      const opts=side.options(key==='am');
      opts.auto=t('默认 · ','既定・')+opts.auto;
      if(v[key]&&!Object.hasOwn(opts,v[key]))opts[v[key]]=T.name(v[key]);
      return placeField(key,label,v[key]||'auto',opts,()=>{
        const draft=read();
        searchPlace(id=>editDay(o,d,{...draft,[key]:id}),()=>editDay(o,d,draft));
      });
    };
    sheet(date(d)+' · '+o.title,stack(!inDay?field('am','出发地|出発地'):'',!outDay?field('pm','返回地|帰着地'):''),
      pair(tripDay(d)>0&&S.days[tripDay(d)]?btn(t('查看当天','旅程へ'),()=>openPlan(d,o)):'',primary('保存|保存',()=>{o.overrides[d]=read();T.planAnchors?.();close();render();})));
  }
  function arrival(o){
    sheet(t('到店与寄存','到着と手荷物'),stack(facts([['入住|チェックイン',date(o.date)+' '+o.time],['退房截止|チェックアウト期限',date(o.end)+' '+o.until],['寄存规则|手荷物預かり',o.bagPolicy]]),
      input('入住前寄存|到着前の荷物預け','drop',o.drop,'datetime-local'),input('计划到店（可跨午夜）|到着予定（日付変更可）','arrival',o.arrival,'datetime-local'),input('实际到店|実際の到着','real',o.real,'datetime-local'),input('计划离店|出発予定','leave',o.leave,'time'),input('退房后取行李|出発後の荷物受取','pickup',o.pickup,'datetime-local')),
      primary('保存到店计划|到着予定を保存',()=>{for(const k of ['drop','arrival','real','leave','pickup'])o[k]=value(k);if(fixed(o)){o.projected=true;saveOrder(o);}close();render();}));
  }
  function switchHotel(o,b){
    const show=(a,time)=>card(row(a.title,time,()=>goOrder(a),'hotel',a.address||t('地址待填','住所未入力')));
    sheet(t('换酒店','宿の移動')+' · '+date(o.end),stack(show(o,long(o.pickup)||o.until),bar(icon('route'),meta(t('取行李 → 接驳 → 入住','荷物受取 → 移動 → チェックイン'))),show(b,long(b.arrival)||b.time),!fixed(b)?hint(L(b.status)):''),
      pair(btn(t('改取件时间','受取時刻'),()=>arrival(o)),primary('安排接驳|移動を追加',()=>go('transport',{create:true,day:tripDay(o.end),fromLabel:o.title,toLabel:b.title}))));
  }
  const ledgerId=o=>({flight:'plane',hotel:'deposit',gate:'pass'})[o.id];
  const orderId=o=>o.id==='gate'?'ticket':o.id;
  const payArgs=o=>({booking:orderId(o),id:o.place,amount:due(o),currency:o.currency,title:formatTitle(o),day:tripDay(o.date)});
  const entryRows=o=>{
    const m=S.moneyData;
    if(m?.kind!=='main')return ledgerId(o)?[{id:ledgerId(o),date:({flight:'2026-12-18',hotel:'2027-01-15',gate:'2027-01-22'})[o.id],amount:o.linked}]:[];
    return m.entries.filter(p=>!p.deleted).flatMap(p=>p.links.filter(a=>a.id===orderId(o)).map(a=>({id:p.id,date:p.date,amount:a.amount})));
  };
  function paymentBox(o){
    const records=entryRows(o),unlinked=+o.paid-records.reduce((n,a)=>n+a.amount,0),cancel=o.status==='cancel';
    const amountLine=`<div class="bk-pay ${o.currency==='JPY'&&Math.max(+o.paid,amount(o),due(o))<100000?'':'bk-pay-list'}">${[['总价|合計',amount(o)],['已付|支払済み',o.paid],[cancel?'取消费待付|未払取消料':stay(o)?'到店应付|現地払い':'待付|残額',due(o)]].map(([k,v])=>`<span>${meta(tr(k))}<b>${esc(money(v,o.currency))}</b></span>`).join('')}</div>`;
    return section(t('付款记录','支払い'),card(amountLine+
      (cancel?facts([['取消费|取消料',money(o.charged,o.currency)],['待核退款|返金要確認',money(Math.max(0,o.paid-o.charged),o.currency)]]):'')+
      (cancel&&S.moneyData?.reserves.some(r=>r.id===orderId(o)&&!r.closed&&r.amount>r.used)?row(t('核对预留释放','取り置きの解除を確認'),'',()=>go('reserve',{booking:orderId(o)}),'wallet'):'')+
      (unlinked>0?hint(t('已付未关联 · ','支払済み・未連携 ')+money(unlinked,o.currency)):'')+
      records.map(a=>row(a.date,money(a.amount),()=>go('ledger',{id:a.id,entry:a.id,booking:orderId(o)}),'wallet')).join('')+
      row(t('关联已有消费','既存の支出に紐づける'),'',()=>go('link',payArgs(o)),'swap')+
      row(t('朋友付款','友人の支払い'),'',()=>go('friendPay',payArgs(o)),'people')+
      (o.paid>0?row(t('核对退款','返金の確認'),'',()=>go('refund',{id:records[0]?.id,booking:orderId(o)}),'history'):'')+
      (['drive','rental'].includes(mode(o))?row(t('停车、油费与过路费','駐車・給油・通行料'),'',()=>sheet(t('分记费用','費用を分けて記録'),card(['停车|駐車','油费|給油','过路费|通行料'].map(k=>row(tr(k),'',()=>go('entry',{...payArgs(o),title:tr(k),amount:''}),'car')).join(''))),'car'):'')
    ),action('记录付款|支払いを記録',()=>go('entry',payArgs(o)),'add'));
  }
  function service(o,phone=false){
    const link=phone?o.phone:o.url;
    const offline=!phone&&S.scenario==='offline';
    sheet(phone?t('电话','電話'):t('原服务','提供元サービス'),stack(facts([['联系对象|連絡先',o.provider||o.title||o.name],[phone?'号码|電話番号':'URL',link]]),
      offline?hint(t('此服务需联网','接続が必要です')):hint(t('演示预览，不会拨号或打开外部网站。','プレビューのため、発信や外部サイトへの移動は行いません。'),'info')),
      offline?primary('重连|再接続',recover):primary('返回|戻る',close));
  }
  function detail(o){
    if(!o)return editor('meal');
    if(o.type==='pass')return passView(o);
    const p=S.params,i=Math.min(p.legNo??0,(o.legs?.length||1)-1),l=o.legs?.[i],f=nextFile(o,i);
    const tabs=ride(o)&&o.legs.length>1?strip(o.legs.map((a,j)=>chip((j+1)+' · '+a.from+' → '+a.to,j===i,()=>{p.legNo=j;render(0);} ))):'';
    const flag=bar(pill(L(o.status)),l&&l.state!=='valid'?pill(L(l.state),true):meta(o.ref||o.provider||L(o.type)),pill(L(payment(o))));
    const area=stay(o)?(o.status==='cancel'?'':stayTimes(o)):facts([['结束|終了',o.until?date(o.end)+' '+o.until:''],...keyInfo(o,extraKeys(o))]);
    const factsCard=card(facts([['订单号|予約番号',o.ref],['平台|予約先',o.provider],['同行人|同行者',partyText(o)],['时区|時間帯',!ride(o)?zone(o.zone,o.date):''],['地址|住所',o.address],['免费取消截止|無料取消期限',long(o.deadline)],['逾期费用|期限後の取消料',o.fee!==undefined&&o.fee!==''?money(o.fee,o.currency):''],['付款期限|支払期限',long(o.payDate)],['备注|メモ',o.note]])+area+
      (o.place?row(T.name(o.place),'',()=>showPlace(o.place),'pin'):'')+(o.phone?row(t('电话','電話'),o.phone,()=>service(o,true),'phone'):'')+(o.url?row(t('办理网站','予約サイト'),'',()=>service(o),'globe'):''));
    const related=card((fixed(o)&&!o.projected&&!['hotel','jr','sushi'].includes(o.id)&&o.type!=='insurance'?row(t('加入行程','旅程に追加'),'',()=>linkPlan(o),'calendar'):'')+
      row(t('提醒','リマインダー'),o.remind==null||o.remind===''?'':+o.remind===0?t('准时','開始時'):o.remind+t(' 分钟前','分前'),()=>go('reminders',{booking:o.id}),'bell')+row(t('系统日历','カレンダー'),'',()=>go('calendar',{booking:o.id}),'calendar')+
      row(t('从文件导入','ファイルから読み込む'),'',()=>importFiles(o),'file')+row(t('云端办理','クラウドに依頼'),'',()=>cloud(o),'cloud'));
    const info=section(t('预订信息','予約情報'),factsCard);
    const when=l?[l.date,...(l.end!==l.date?[l.end]:[])]:[o.date];
    const timeline=stay(o)?planStay(o):card(when.filter(d=>S.days[tripDay(d)]).map((d,j)=>row(t('当天行程','旅程を見る'),date(d)+(l?' · '+(j?l.arrive:l.time):''),()=>openPlan(d,o),'route')).join(''));
    const log=o.history.length?section(t('变更记录','変更履歴'),card(o.history.map(a=>row(L(a.status)+' → '+L(a.next),date(a.date),()=>sheet(t('原预订','変更前の予約'),artwork(a)+facts([['合计|合計',money(amount(a),a.currency)],['订单号|予約番号',a.ref]])+(stay(a)?stayTimes(a):'')),'history')).join(''))):'';
    return {title:L(o.type),actions:active(o)?action('编辑|編集',()=>goEdit(o),'edit'):'',
      body:offline()+tabs+flag+artwork(o,i)+(l?detailLeg(o,l,i):'')+(stay(o)?paymentBox(o)+info:info+paymentBox(o))+timeline+fileSection(o)+related+log+
        (active(o)?bar(fixed(o)?action('标记已使用|使用済みにする',()=>ask(t('已使用？','使用済みですか？'),t('将移到历史票券，付款记录保持不变。','履歴に移動します。支払いは変更しません。'),t('确认','確定'),()=>{o.status='used';saveOrder(o);render();}),'check'):'',btn(fixed(o)?t('记录取消','取消を記録'):t('放弃意向','候補を取り下げる'),()=>cancelOrder(o),'link bk-negative','close')):''),
      foot:f&&(!l||l.state==='valid')?pair(btn(t('付款','支払い'),()=>go('entry',payArgs(o)),'btn','wallet'),primary(online(f)?'在线票|オンライン券':'出示凭证|チケット表示',()=>openTicket(f,i),'ticket')):active(o)?primary('添加凭证|証明書を追加',()=>newFile(o),'add'):''};
  }
  function cancelOrder(o){
    const checked=fixed(o);
    const reserve=S.moneyData?.reserves.find(r=>r.id===orderId(o)&&!r.closed&&r.amount>r.used);
    const refresh=()=>{
      const fee=+value('charge');
      get('effect').innerHTML=facts([['取消后应付|取消後の残額',money(Math.max(0,fee-o.paid),o.currency)],['待核退款|返金要確認',money(Math.max(0,o.paid-fee),o.currency)]]);
    };
    sheet(t('取消预览','取消内容の確認'),stack(hint(t('只更新本机记录。原件和已付流水保留，不会自动退款。','端末の記録のみを更新します。原本と支出は残り、返金は別途手続きが必要です。')),
      facts([['行程与接驳|旅程・接続',date(o.date)+' – '+date(o.end)+' · '+t('解除锁定','固定解除')],['原待付|元の残額',money(due(o),o.currency)],['失效票券|無効になる券',attachments(o).filter(f=>f.visible).length],['提醒|通知',t('停止','停止')],['需另行释放预留|取り置きは別途解除',reserve?money(reserve.amount-reserve.used):'']]),
      input('实际取消费|確定した取消料','charge',o.fee||0,'number'),'<div id="bk-effect"></div>',input('标记移除关联日历事件|連携予定を削除対象にする','calendar',true,'check'),checked?input('已在原平台确认取消|予約先で取消済み','confirmed',false,'check'):''),
      btn(t('记录取消','取消を記録'),()=>{
        if(checked&&!value('confirmed'))return warn('请先在原平台确认取消|先に予約先で取消を確認してください');
        if(value('charge')===''||+value('charge')<0)return warn('请核对取消费|取消料を確認してください');
        o.history.unshift({...clone(o),history:[],next:'cancel'});o.charged=+value('charge');o.status='cancel';o.remind='';o.removeCalendar=value('calendar');
        saveOrder(o);
        close();render(0);
      },'btn danger'));
    get('charge').oninput=refresh;refresh();
  }


  const modes='plane express limited train coach night metro tram bus rental drive boat taxi';
  function startDraft(type,p){
    const place=p.placeId||(p.id&&S.places[p.id]?p.id:'');
    const d=base(uid(),type,place&&type!=='transport'?T.name(place):'',atDay(),{status:'intent',place});
    if(stay(d))Object.assign(d,hotelDefaults,{end:addDate(d.date),overrides:{}});
    else if(ride(d)){
      const nodes=S.days[p.day||S.day]||[];
      const endpoint=(key,id)=>nodes.find(n=>n.id===key)||(id&&(nodes.find(n=>n.id===id)||nodes.find(n=>n.placeId===id)));
      const start=endpoint(p.after,p.from||p.fromId),end=endpoint(p.before||p.node,p.to||p.toId||place);
      const from=start?.arrivalTime?start.arrivalPlaceId:start?.placeId||p.fromId||S.places[p.from]?.id;
      const to=end?.placeId||p.toId||S.places[p.to]?.id||place;
      if((p.kind==='leg'||p.type==='leg'||p.leg)&&start&&end&&start!==end){
        const original={};
        for(const k of edgeKeys)if(end[k]!=null)original[k]=clone(end[k]);
        d.edge={from:start.id,to:end.id,original,day:p.day||S.day};
        d.status='pending';
        d.total=end.manual?.fare??end.fare??'';
      }
      d.legs=[leg(modes.split(' ').includes(p.mode)?p.mode:'train',d.date,p.fromLabel||(S.places[from]?T.name(from):''),p.toLabel||(S.places[to]?T.name(to):''),'','',{fromId:from,toId:to})];
    }
    return d;
  }
  function segmentForm(d,l,i){
    const field=(k,label,type='text')=>input(label,k+':'+i,l[k],type);
    const rental=['drive','rental'].includes(l.mode),airport=l.mode==='plane',boat=l.mode==='boat';
    const kind=airport?['出发机场|出発空港','到达机场|到着空港']:rental?['取车地点|貸出場所','还车地点|返却場所']:boat?['出发码头|出発港','到达码头|到着港']:['上车站 / 地点|乗車駅・場所','下车站 / 地点|降車駅・場所'];
    const when=(k,h,z,label)=>stack(pair(field(k,label,'date'),field(h,'当地时间|現地時刻','time')),field(z,'时区|時間帯',zones(l[k])));
    const details=seatFields(l.mode).map(k=>field(k,k==='code'&&airport?'航班号|便名':spec[k],keyType(k)));
    return section(t('第 '+(i+1)+' 段','区間 '+(i+1)),card(stack(
      pair(field('mode','交通方式|移動手段',options(modes)),field('company',airport?'航空公司|航空会社':'运营方|運行会社')),
      pair(field('from',kind[0]),field('to',kind[1])),
      when('date','time','tz',rental?'取车日期|貸出日':'出发日期|出発日'),when('end','arrive','tz2',rental?'还车日期|返却日':'到达日期|到着日'),
      bar('<span id="bk-elapsed'+i+'" aria-live="polite" class="bk-meta">'+esc(duration(minutes(l)))+'</span>',action('次日抵达|翌日着',()=>{if(l.date){l.end=addDate(l.date);render();}},'calendar')),
      field('meet','集合时间|集合日時','datetime-local'),pair(...details),
      `<details class="bk-details"><summary>${t('关联地图地点','地図上の場所と紐づける')}</summary>${stack(placeField('fromId:'+i,kind[0],l.fromId),placeField('toId:'+i,kind[1],l.toId))}</details>`
    )),d.legs.length>1?action('移除此段|区間を削除',()=>ask(t('移除此段？','この区間を削除しますか？'),t('删除草稿中的区间，原票需重新核实。','下書きから区間を削除します。元のチケットは再確認が必要です。'),t('移除','削除'),()=>{d.legs.splice(i,1);render();},true),'trash'):'');
  }
  function transportForm(d){
    const next=reverse=>{
      const l=d.legs.at(-1),first=d.legs[0],day=l.end||l.date||atDay();
      d.legs.push(leg(l.mode,day,l.to,reverse?first.from:'','','',{fromId:l.toId,toId:reverse?first.fromId:'',tz:l.tz2,tz2:reverse?first.tz:l.tz2}));
      render();get('mode:'+(d.legs.length-1)).scrollIntoView({block:'center'});
    };
    const example=flight=>{
      const date=d.legs[0].date||atDay();
      d.legs=[flight?leg('plane',date,'東京','Bangkok','23:30','04:00',{end:addDate(date),tz:'Asia/Tokyo',tz2:'Asia/Bangkok',company:'Sora Air',code:'SR 328',terminal:'T3',gate:'21',seat:'12B'}):
        leg('night',date,'札幌','函館','23:30','06:00',{end:addDate(date),meetPoint:'札幌駅北口',meet:date+'T23:10',seat:'3A',code:'北斗 7'})];
      render();
    };
    return (!S.params.edit&&!d.edge?bar(demo('夜巴示例|夜行バスの例',()=>example(false),'bus'),demo('跨时区示例|時差の例',()=>example(true),'plane')):'')+
      d.legs.map((l,i)=>segmentForm(d,l,i)).join('')+pair(btn(t('添加联程','乗継を追加'),()=>next(false),'btn','add'),btn(t('添加返程','復路を追加'),()=>next(true),'btn','swap'));
  }
  function datesForm(d,F){
    return card(stack(pair(F('date',stay(d)?'入住日期|チェックイン日':'开始日期|開始日','date'),F('time',stay(d)?'入住时间|受付開始':'开始时间|開始時刻','time')),
      pair(F('end',stay(d)?'退房日期|チェックアウト日':'结束日期|終了日','date'),F('until',stay(d)?'退房截止|退室期限':'结束时间|終了時刻','time')),F('zone','当地时区|現地の時間帯',zones(d.date))));
  }
  function editor(type){
    const p=S.params;
    if(p.saved)return detail(find(p.saved));
    const old=p.edit&&find(p.id);
    if(old&&!active(old))return detail(old);
    const d=p.draft??=old?clone(old):startDraft(type,p),F=form(d);
    const hotel=stay(d),transport=ride(d);
    d.memberIds??=participants().map(m=>m.id);
    if(d.localTitle)d.title=T.name(d.place);
    const header=transport?transportForm(d):stack(!hotel?strip(entries(options('meal gate insurance other')).map(([k,v])=>chip(v,k===d.type,()=>{d.type=k;render();}))):'',
      card(stack(F('title',hotel?'酒店名|宿泊施設名':'预约名称|予約名'),placeField('place','关联地点|場所',d.place),F('address','当地地址|現地住所'))),datesForm(d,F),
      hotel?card(stack(pair(F('room','房型|客室タイプ'),F('latest','最晚入住|最終受付','time')),F('breakfast','含早餐|朝食付き','check'),F('bagPolicy','行李寄存|手荷物預かり'),F('autoStart','作为住宿期间默认出发地|宿泊中の出発地にする','check'),F('autoEnd','作为住宿期间默认返回地|宿泊中の帰着地にする','check'))):
        card(stack(...extraKeys(d).map(k=>F(k,spec[k],keyType(k))))));
    const facts=section(t('订单','予約情報'),card(stack(transport?F('title','订单名称|予約名','text',t('默认使用起终点','省略時は出発地と到着地')):'',
      pair(F('provider','预订平台|予約先'),F('ref','订单号|予約番号')),F('size','人数','number'),participantFields(d),
      fixed(old||{})?pill(L(old.status)):F('status','预订状态|予約状況',options('intent pending booked')),F('phone','电话|電話','tel'),F('url','办理网址|予約サイト','url'),F('note','备注|メモ'))));
    const price=section(t('价格与付款','料金・支払い'),card(stack(pair(F('currency','币种|通貨',options('JPY CNY USD THB SGD VND IDR MYR PHP')),F('unit','计价|料金単位',{total:t('订单总价','総額'),each:t('人均','1人分')})),
      pair(F('total','价格|料金','number','未定'),F('paid','已付（合计）|支払済み総額','number')),pair(F('payer','预计付款人|支払予定者',{...participantOptions(participants()),unknown:t('待定','未定')}),F('split','分摊|負担',{even:t('均分','均等'),me:t('本人承担','自己負担'),unknown:t('待定','未定')})),
      F('payDate','付款期限|支払期限','datetime-local'),F('deadline','免费取消截止|無料取消期限','datetime-local'),pair(F('fee','取消费|取消料','number'),F('remind','提前提醒（分）|通知（分前）','number')))));
    return {title:(old?t('编辑','編集・'):t('添加','追加・'))+L(d.type),actions:ib('file','从文件导入|ファイルから読み込む',()=>importFiles(old||null,transport?{kind:'transport',from:d.legs[0].fromId,to:d.legs[0].toId}:{})),
      body:header+facts+price,foot:primary('预览并保存|確認へ',()=>previewOrder(old,d),'right'),
      mount:mountDraft(d,(key,target,i)=>{
        if(i!=null)get('elapsed'+i).textContent=duration(minutes(target));
        if((key==='date'||key==='end')&&target[key]){
          const input=i==null?get('zone'):get((key==='date'?'tz:':'tz2:')+i);
          if(input&&!(i==null&&key==='end'))for(const opt of input.options)opt.textContent=zone(opt.value,target[key]);
        }
        if(key==='title')delete target.localTitle;
        if(key==='mode'){
          const keep=seatFields(target.mode);
          for(const k in spec)if(!keep.includes(k))delete target[k];
          render();
        }
        if(key==='place'&&target.place&&!target.title){target.title=T.name(target.place);get('title').value=target.title;}
      })};
  }
  function previewOrder(old,d){
    const o=clone(d),confirmed=fixed(old||{})||fixed(d);
    if(ride(o)){
      for(const [i,l] of o.legs.entries()){
        if(confirmed&&l.state==='check')l.state='valid';
        if(!l.from.trim()||!l.to.trim()||!l.date||!l.end)return warn('请填写区间与日期|区間・日付を入力してください');
        if((confirmed||l.time||l.arrive)&&!(minutes(l)>0))return warn('请核对两端日期、时间和时区|出発・到着の日時と時間帯を確認してください');
        const last=o.legs[i-1];
        if(last&&utc(last.end,last.arrive,last.tz2)>utc(l.date,l.time,l.tz))return warn('联程时间重叠|乗継時間が重複しています');
      }
      o.title=o.title.trim()||formatTitle(o);o.date=o.legs[0].date;o.end=o.legs.at(-1).end;o.time=o.legs[0].time;
    }else if(!o.title.trim()||!o.date||!o.end||nights(o)<(stay(o)?1:0)||(!nights(o)&&o.until&&o.time>o.until))return warn('请核对名称和起止日期|名称と利用期間を確認してください');
    if(!(o.size>0)||!Number.isInteger(+o.size)||+o.total<0||+o.paid<+o.linked||+o.fee<0)return warn('请核对人数和金额，已关联付款需在原流水修改|人数・金額をご確認ください。支払済みの明細は元の記録で変更します');
    o.paid=+o.paid;o.size=+o.size;
    o.party=partyText(o);
    if(o.remind!==''&&o.remind!=null){
      if(+o.remind<0||!Number.isInteger(+o.remind))return warn('请填写非负整数分钟|通知の分数は0以上の整数にしてください');
      o.remind=+o.remind;
    }
    const affectsTicket=old&&['date','end','time','until','legs','ref','place','room','title','memberIds','size'].some(k=>JSON.stringify(old[k])!==JSON.stringify(o[k]));
    if(fixed(old||{})&&affectsTicket)o.status='changed';
    // A planned departure belongs to its original checkout day. When the
    // booking changes days, preview the new departure before replacing it.
    const newCheckout=old&&stay(o)&&old.end!==o.end;
    if(newCheckout)o.leave='';
    const changes=old?facts([['原日期|変更前',date(old.date)+' – '+date(old.end)],['新离店计划|変更後の出発',newCheckout?date(o.end)+' '+checkoutTime(o):''],['原待付|変更前の残額',money(due(old),old.currency)],['关联凭证|チケット',attachments(old).length+' · '+t('保留原件并复核','原本を残して再確認')],['提醒与日历|通知と予定',t('按新时间复核','変更後の日時を確認')]]):'';
    const outside=o.date<S.trip.start||o.end>S.trip.end;
    const edge=o.edge;
    if(edge){
      const l=o.legs[0];
      if(!(minutes(l)>0)||l.date!==T.dateOf(edge.day)||l.end!==l.date)return warn('请选择当前路段的同日班次，跨日请单独添加交通|同日便を選んでください。日をまたぐ便は移動を新規追加してください');
    }
    const demo=Object.values(demoOrders).includes(o.id);
    const project=!outside&&(edge||confirmed&&!demo&&projections(o).length);
    const verify=confirmed&&(!old||!fixed(old)||affectsTicket||['total','currency','deadline','fee'].some(k=>String(o[k])!==String(old[k])));
    sheet(t('确认预订信息','予約内容の確認'),stack(...(ride(o)?o.legs.map((l,i)=>artwork(o,i)):[artwork(o)]),
      outside?hint(t('日期超出旅行范围','旅行期間外です')):'',changes,facts([['总价|合計',money(amount(o),o.currency)],['新待付|変更後の残額',money(due(o),o.currency)],['行程与接驳|旅程・移動',date(o.date)+' – '+date(o.end)+' · '+(stay(o)?nightCount(o)+' · '+t('保留手动起终点','手動設定を保持'):L(o.status))]]),
      o.paid>o.linked?hint(t('已付声明不会生成流水，请另行关联。','支払済みの申告のみです。明細は別途紐づけてください。'),'wallet'):'',
      project?input(edge?'替换原移动，保留前后两站|元の移動を置換し、両端の予定を保持':'同步到行程|旅程に反映','project',old&&!fixed(old)?true:o.projected??true,'check'):'',
      verify?input('已在原平台确认预订或变更|予約先で予約・変更済み','confirmed',false,'check'):''),
      primary('确认保存|保存',()=>{
        if(verify&&!value('confirmed'))return warn('请先确认真实预订|予約先で確認してください');
        if(project)o.projected=value('project');else if(outside&&o.projected)o.projected=false;
        if(old){
          if(verify||old.status!==o.status)o.history.unshift({...clone(old),history:[],next:o.status});
          if(confirmed&&affectsTicket)attachments(old).filter(f=>f.visible).forEach(f=>f.state='check');
          saveOrder(o);close();back();
        }else{saveOrder(o);S.scenario=S.scenario==='empty'?'normal':S.scenario;close();S.params={saved:o.id,id:o.id};render(0);}
        warn('预订已保存|予約を保存しました');
      },'check'));
  }
  page('booking',()=>{
    const p=S.params;
    return p.create||p.new||p.id===''||(!p.id&&!p.booking&&p.day)?editor(['meal','gate','other','insurance'].includes(p.type)?p.type:'meal'):detail(find(p.id||p.booking)||find('jr'));
  });
  page('bkEdit',()=>editor(find(S.params.id)?.type||'meal'));
  page('transport',()=>editor('transport'));
  page('stay',()=>S.params.edit||S.params.create||S.params.day||S.params.saved||!find('hotel')?editor('stay'):detail(find(S.params.id)||find('hotel')));


  function fileSection(o){
    const a=attachments(o);
    return section(t('票券与原件','チケットと原本'),card(a.map(f=>row(f.name,online(f)?t('需联网','要接続'):f.missing?t('缺原件','原本なし'):f.visible?L(ticketState(f)):L(f.kind),()=>manage(f),online(f)?'globe':'file')).join('')+
      row(t('只存本机','端末にのみ保存'),'',()=>newFile(o),'download')),action('添加|追加',()=>newFile(o),'add'));
  }
  const allOrders=()=>[...db().orders,db().pass].filter(Boolean);
  function newFile(o,f){
    if(S.scenario==='empty')S.scenario='normal';
    go('bkFile',{order:o?.id,file:f?.id});
  }
  page('bkFile',()=>{
    const p=S.params,old=db().files.find(f=>f.id===p.file),d=p.draft??=(old?clone(old):{order:p.order||'',name:'',kind:'qr',pages:1,loc:1,visible:true,state:'check',segments:[],holder:''});
    const o=find(d.order),F=form(d),image=['shot','photo','qr','boarding'].includes(d.kind);
    const orders=Object.fromEntries([['',t('独立票券','予約なし')],...allOrders().map(o=>[o.id,formatTitle(o)])]);
    const segments=o?.legs?.map((l,i)=>input((i+1)+' · '+l.from+' → '+l.to,'segment'+i,d.segments?.includes(i),'check')).join('')||'';
    const original=image?`<label class="field bk-field"><span>${t('本机图片','端末の画像')}</span><input id="bk-image" type="file" accept="image/png,image/jpeg,image/webp"></label>${d.image?`<img class="bk-thumb" alt="${esc(d.name)}" src="${esc(d.image)}">`:''}`:'';
    return {title:t('保存凭证','証明書を保存'),body:stack(card(stack(F('order','关联预订|予約',orders),F('kind','凭证类型|種類',options('qr boarding pdf shot photo mail file web dynamic')),
      F('name','文件名 / 标题|ファイル名・タイトル'),online(d)?F('url','原服务网址|提供元のURL','url','https://…'):stack(original,!d.image?btn(t('选择示例原件','サンプル原本を選ぶ'),()=>{d.name=(o?.ref||'YH-2710')+({pdf:'.pdf',mail:'.eml',file:'.txt'}[d.kind]||'.png');d.missing=false;d.loc||=1;d.pages=d.kind==='pdf'?3:1;render();},'btn demo-only','file'):''),
      d.kind==='pdf'&&!d.missing?pair(F('pages','总页数|全ページ数','number'),F('loc','出示页|提示ページ','number')):'',
      F('visible','放入票券夹|チケット一覧に追加','check'),F('state','凭证状态|状態',options('check valid used expired void')))),
      card(stack(F('holder','持票人|利用者',{'':t('所有同行人','同行者全員'),...participantOptions(participants()),...(d.holder?{[d.holder]:memberName(d.holder,o)}:{})}),!o?F('date','使用日期|利用日','date'):'',segments?stack(meta(t('适用区间 · 不选则全程','対象区間・未選択で全区間')),segments):'')),
      action('从文件导入|ファイルから読み込む',()=>importFiles(o),'file')),
      foot:primary('保存到本机|端末に保存',()=>{
        if(d.missing)return warn('请补充本机原件|端末に原本を追加してください');
        if(!d.name.trim()||online(d)&&!/^https?:\/\//i.test(d.url||''))return warn('请填写名称并核对网址|名称とURLをご確認ください');
        if(d.kind==='pdf'&&!(Number.isInteger(+d.loc)&&+d.loc>=1&&+d.loc<=+d.pages&&Number.isInteger(+d.pages)))return warn('请核对 PDF 页码|PDFのページ番号を確認してください');
        d.segments=o?.legs?.map((_,i)=>i).filter(i=>value('segment'+i));
        if(!d.segments?.length)delete d.segments;
        if(d.kind!=='pdf'&&d.kind!=='boarding'){d.loc=1;d.pages=1;}
        if(old)Object.assign(old,d,{segments:d.segments});else db().files.push({...d,id:uid()});back();warn('已保存到本机|端末に保存しました');
      },'download'),
      mount(root){
        mountDraft(d,(k,target)=>{if(k==='order'||k==='kind'){if(k==='order'){d.holder='';d.segments=[];}else{d.image='';d.name='';d.missing=false;}render();}else if(k.startsWith('segment'))d.segments=o.legs.map((_,i)=>i).filter(i=>value('segment'+i));})(root);
        if(get('image'))get('image').onchange=e=>{const file=e.target.files[0];if(!file)return;if(!['image/png','image/jpeg','image/webp'].includes(file.type))return warn('请使用 JPG、PNG 或 WebP|JPG・PNG・WebPを選んでください');d.image=URL.createObjectURL(file);d.name=file.name;d.missing=false;render();};
      }};
  });
  function manage(f){
    const o=find(f.order);
    sheet(f.name,stack(facts([['类型|種類',L(f.kind)],['订单|予約',o&&formatTitle(o)],['持票人|利用者',f.holder?memberName(f.holder,o):o&&partyText(o)],['出示页|提示ページ',f.kind==='pdf'&&!f.missing?(f.loc||1)+' / '+f.pages:''],['状态|状態',L(ticketState(f))]]),
      card(row(t('编辑关联与状态','紐づけ・状態を編集'),'',()=>newFile(o,f),'edit')+
        (o?row(t('查看预订','予約を確認'),'',()=>goOrder(o),'book'):'')+
        row(t('用原件发起云端办理','原本からクラウドに依頼'),'',()=>cloud(o,f),'cloud')+
        '<div class="is-danger">'+row(t('移除原件','原本を削除'),'',()=>ask(t('移除此原件？','原本を削除しますか？'),t('将从票夹和关联订单移除本机副本，无法撤销。保留订单和流水。','チケット一覧と予約から端末のコピーを削除します。元に戻せません。予約と明細は残ります。')+(o?' '+formatTitle(o):''),t('移除','削除'),()=>{bookDetach(f.id);if(S.page==='ticket')back();else render();},true),'trash')+'</div>')),
      primary(f.missing?'补原件|原本を追加':'查看原件|原本を表示',()=>f.missing?newFile(o,f):S.page==='ticket'?close():openTicket(f),'eye'));
  }
  const usable=(f,i)=>ticketState(f)==='valid'&&(!find(f.order)?.legs||find(f.order).legs[i]?.state==='valid');
  function wallet(){
    const now=S.phase==='before'?addDate(S.trip.start,-1)+'T00:00':S.phase==='during'?atDay()+'T08:00':addDate(S.trip.end)+'T00:00';
    const rank=f=>{
      const o=find(f.order);
      const uses=o?.legs?.map((l,i)=>({i,date:l.date+'T'+l.time})).filter(a=>(!f.segments||f.segments.includes(a.i))&&usable(f,a.i))||[];
      const current=uses.find(u=>u.date>=now)||uses.at(-1)||{date:(o?.date||f.date||'')+'T'+(o?.time||'00:00'),i:0};
      return {o,f,...current,rank:(usable(f,current.i)?current.date>=now?0:1:2)+current.date};
    };
    return db().files.filter(f=>f.visible).map(rank).sort((a,b)=>a.rank.localeCompare(b.rank));
  }
  function miniTicket({f,o,i,date:d}){
    return press(`<span class="bk-buckle">${icon(o?pic(mode(o)):'ticket',22)}</span><span class="bk-ordertext">${meta([date(d.slice(0,10)),d.slice(11),L(f.kind)].join(' · '))}<strong>${esc(o?formatTitle(o):f.name)}</strong>${meta(online(f)?t('需联网','要接続'):f.missing?t('原件缺失','原本なし'):L(ticketState(f)))}</span>${icon('right',16)}`,()=>openTicket(f,i),'bk-order bk-mini');
  }
  page('tickets',()=>{
    const list=wallet(),first=list.shift(),add=()=>newFile();
    const hero=first&&first.o&&usable(first.f,first.i)&&S.phase!=='after';
    if(first&&!hero)list.unshift(first);
    return {title:t('票券夹','チケット'),actions:bar(ib('file','从文件导入|ファイルから読み込む',()=>importFiles(null,{kind:'ticket'})),ib('add','添加凭证|チケットを追加',add)),
      body:scenario(t('还没有票券','チケットはまだありません'),add)||offline()+
      bar(action('离线检查|オフライン確認',()=>go('bkOffline'),'download'),action('Pass · IC',()=>go('pass'),'wallet'))+
      (hero?section(t('下一张票','次のチケット'),stack(artwork(first.o,first.i),primary(online(first.f)?'打开在线票|オンライン券を開く':'出示票券|チケットを表示',()=>openTicket(first.f,first.i),'ticket')),action('预订|予約',()=>goOrder(first.o),'book')):'')+
      section(t('所有凭证','証明書一覧'),list.map(miniTicket).join('')||meta(t('暂无其他票券','他のチケットはありません')))+
      card(row(t('保存独立票券','予約なしで追加'),'',add,'add')+row(t('从文件导入','ファイルから読み込む'),'',()=>importFiles(null,{kind:'ticket'}),'file')+row(t('云端办理','クラウドに依頼'),'',()=>cloud(),'cloud'))};
  });
  page('bkOffline',()=>{
    const list=wallet(),files=db().files,addresses=allOrders().filter(o=>active(o)&&(stay(o)||['meal','gate'].includes(o.type))),missing=files.filter(f=>f.missing||online(f)),next=list.find(({f,i})=>usable(f,i));
    return {title:t('离线检查','オフライン確認'),body:offline()+(next?section(t('下一张票','次のチケット'),miniTicket(next)):'')+
      section(t('原件','原本')+' · '+(files.length-missing.length)+' / '+files.length,card([...missing,...files.filter(f=>!missing.includes(f))].map(f=>row(f.name,
        f.missing?t('缺原件','原本なし'):online(f)?t('需联网','要接続'):t('本机可读','端末で表示可'),()=>manage(f),online(f)?'globe':f.missing?'alert':'check',f.kind==='pdf'&&!f.missing?(f.loc||1)+' / '+f.pages:L(f.kind))).join('')))+
      (addresses.length?section(t('当地地址','現地住所'),card(addresses.map(o=>row(formatTitle(o),o.address?'':t('待补充','未入力'),()=>o.address?goOrder(o):goEdit(o),o.address?'check':'alert',o.address)).join(''))):''),
      foot:primary('补充本机资料|端末に追加',()=>newFile(),'file')};
  });


  // Decorative sample only. No payload is encoded and online codes are never drawn.
  function mockCode(seed){
    let path='';
    for(let y=0;y<29;y++)for(let x=0;x<29;x++){
      if((x<8&&y<8)||(x>20&&y<8)||(x<8&&y>20))continue;
      if(Math.sin((x+1)*413+(y+3)*317+seed)>0)path+='M'+x+' '+y+'h1v1h-1z';
    }
    return `<svg class="bk-qr" role="img" aria-label="${t('示例二维码','QRコード見本')}" viewBox="-4 -4 37 37" shape-rendering="crispEdges"><rect x="-4" y="-4" width="37" height="37" fill="white"/><g fill="#182221"><path d="${path}"/>${[[0,0],[22,0],[0,22]].map(([x,y])=>`<path fill-rule="evenodd" transform="translate(${x} ${y})" d="M0 0h7v7H0z M1 1h5v5H1z M2 2h3v3H2z"/>`).join('')}</g></svg>`;
  }
  function displayPage(o,f,p,holder){
    const l=o?.legs?.[p.segment],number=p.pageNo,body=f.image?`<img alt="${esc(f.name)}" src="${esc(f.image)}">`:
      (['mail','file'].includes(f.kind)||stay(o||{})&&number>1)?`<div class="bk-doc">${figure(stay(o||{})?'hotel':'stamp')}${facts([['订单号|予約番号',o?.ref],['地址|住所',o?.address],['日期|日付',o&&date(o.date)],['同行人|同行者',o&&partyText(o)],['页码|ページ',number]])}</div>`:mockCode((p.holder+1)*31+number+p.segment);
    const header=`<div class="bk-viewtop">${icon(o?pic(mode(o)):'ticket',23)}<div>${meta(l?.code||f.name)}<strong>${esc(l?l.from+' → '+l.to:o?formatTitle(o):f.name)}</strong></div><b>${esc(l?.time||date(o?.date||f.date))}</b></div>`;
    const seatIndex=f.holder?Math.max(0,o?.memberIds?.indexOf(f.holder)??0):p.holder;
    const bottom=`<div class="bk-cells"><span>${meta(t('持票人','利用者'))}<b>${esc(holder||'—')}</b></span>${l?`<span>${meta(t('座位','座席'))}<b>${esc(l[seatIndex?'seat'+(seatIndex+1):'seat']||'—')}</b></span>`:''}<span>${meta(date(l?.date||o?.date||f.date))}<b>${esc(o?.ref||L(f.kind))}</b></span></div>`;
    const media=`<div class="bk-stage ${p.zoom===1?'bk-fit':''}" id="bk-stage"><div class="bk-content" style="width:${p.zoom*100}%"><div style="transform:rotate(${p.rotation}deg)">${body}</div></div></div>`;
    const tag=!f.image?`<div class="bk-sample">${t('演示凭证 · 无效','見本・利用不可')} · ${String(number).padStart(2,'0')}</div>`:'';
    return `<div class="bk-credential">${S.theme==='journal'?header+bottom+media+tag:S.theme==='objects'?header+media+tag+bottom:header+media+bottom+tag}</div>`;
  }
  page('ticket',()=>{
    const p=S.params,o0=find(p.id||p.booking||'jr'),f=db().files.find(a=>a.id===p.file)||(o0&&attachments(o0).find(a=>a.visible))||db().files.find(a=>a.id===p.id);
    const o=f?find(f.order):o0;
    const head=bar(ib('close','退出出示|閉じる',back),meta(f?f.name:t('票券','チケット')),f?ib('more','管理凭证|チケット管理',()=>manage(f)):'');
    const view=(html,mount)=>({title:t('出示票券','チケット表示'),body:`<div class="bk-view ${p.bright?'bk-bright':''}">${head}${html}</div>`,mount});
    if(!f||f.missing||S.scenario==='error')return view(`<div class="bk-empty">${figure('empty')}${hint(!f?t('还没有凭证','チケットなし'):t('无法打开本机原件','原本を開けません'))}${S.scenario==='error'?primary('重试|再試行',recover,'refresh'):primary('补原件|原本を追加',()=>newFile(o,f),'add')}</div>`);
    if(online(f))return view(stack(o?artwork(o):'',ticketState(f)!=='valid'?hint(L(ticketState(f))):'',hint(t('此凭证需联网，在原服务出示。','オンライン専用です。提供元で提示してください。'),'globe'),meta(f.url),S.scenario==='offline'?primary('重连|再接続',recover,'refresh'):primary('打开原服务|提供元を開く',()=>service(f),'globe'),action('另存离线附件|オフライン用に追加',()=>newFile(o),'file')));
    const segments=o?.legs?.map((_,i)=>i).filter(i=>!f.segments||f.segments.includes(i))||[];
    if(!segments.includes(p.segment))p.segment=segments[0]||0;
    const holders=f.holder?[memberName(f.holder,o)]:o?people(o):[''];
    p.holder??=0;p.pageNo??=Math.min(+f.pages||1,(+f.loc||1)+Math.max(0,segments.indexOf(p.segment))*holders.length);p.zoom??=1;p.rotation??=0;
    const update=values=>{Object.assign(p,values);render();};
    const jump=(h,i)=>update({holder:h,segment:i,pageNo:Math.min(+f.pages||1,(+f.loc||1)+Math.max(0,segments.indexOf(i))*holders.length+h),zoom:1,rotation:0});
    const flip=n=>{
      const no=Math.min(+f.pages||1,Math.max(1,n)),index=no-(+f.loc||1);
      const sync=segments.length&&holders.length&&index>=0&&index<segments.length*holders.length;
      update({pageNo:no,zoom:1,rotation:0,...(sync?{holder:index%holders.length,segment:segments[Math.floor(index/holders.length)]}:{})});
    };
    const tools=bar(ib('minus','缩小|縮小',()=>update({zoom:Math.max(1,p.zoom-.5)})),action(Math.round(p.zoom*100)+'%',()=>update({zoom:1,rotation:0})),ib('plus','放大|拡大',()=>update({zoom:Math.min(3,p.zoom+.5)})),ib('refresh','旋转|回転',()=>update({rotation:p.rotation+90})),ib('file','跳到指定页|ページを指定',()=>sheet(t('选择页码','ページ選択'),input('页码|ページ','target',p.pageNo,'number'),primary('跳转|移動',()=>{const n=+value('target');if(!Number.isInteger(n)||n<1||n>(f.pages||1))return warn('请检查页码|ページ番号を確認してください');close();flip(n);}))));
    const controls=bar(chip(t('高亮','明るく'),!!p.bright,()=>update({bright:!p.bright})),chip(t('保持常亮','画面を維持'),!!p.awake,()=>update({awake:!p.awake})),action('退出|閉じる',back));
    const state=ticketState(f),invalid=state!=='valid'?state:o?.legs?.[p.segment]?.state;
    const segmentTabs=segments.length>1?strip(segments.map(i=>chip(o.legs[i].from+' → '+o.legs[i].to,p.segment===i,()=>jump(p.holder,i)))):'';
    const holderTabs=holders.length>1?strip(holders.map((h,i)=>chip(h,i===p.holder,()=>jump(i,p.segment)))):'';
    const pager=f.pages>1?bar(ib('back','上一页|前のページ',()=>flip(p.pageNo-1)),meta(L(f.kind)+' · '+p.pageNo+' / '+f.pages),ib('right','下一页|次のページ',()=>flip(p.pageNo+1))):'';
    const access=invalid&&invalid!=='valid'?hint(L(invalid)+t(' · 原件仅供查阅','・原本の閲覧のみ')):'';
    return view(stack(segmentTabs,holderTabs,access,displayPage(o,f,p,holders[p.holder]),pager,tools,controls),root=>{
      const area=get('stage');
      let x,y;
      area.ontouchstart=e=>{x=e.touches[0].clientX;y=e.touches[0].clientY;};
      area.ontouchend=e=>{
        const dx=e.changedTouches[0].clientX-x;
        if(holders.length>1&&p.zoom===1&&Math.abs(dx)>48&&Math.abs(e.changedTouches[0].clientY-y)<36)jump((p.holder+(dx>0?-1:1)+holders.length)%holders.length,p.segment);
      };
      if(p.zoom>1){area.scrollLeft=(area.scrollWidth-area.clientWidth)/2;area.scrollTop=(area.scrollHeight-area.clientHeight)/2;}
    });
  });


  function passEditor(o,create){
    const f=form(create?{date:atDay(),end:atDay(),holder:'me',total:'',region:'',rule:''}:o);
    sheet(t('周游券','周遊パス'),stack(f('title','名称'),f('holder','持有人|利用者',{...participantOptions(participants()),...(o?.holder?{[o.holder]:memberName(o.holder,o)}:{})}),pair(f('date','有效期自|利用開始','date'),f('end','有效期至|利用終了','date')),f('region','覆盖范围|対象区間'),f('rule','启用条件|利用条件'),f('total','价格（JPY）|価格（JPY）','number')),
      primary('保存|保存',()=>{
        if(!value('title')||!value('holder')||!value('date')||value('end')<value('date')||value('total')===''||+value('total')<0)return warn('请核对名称、持有人、有效期与价格|名称・利用者・期間・価格を確認してください');
        const d=create?base(uid(),'pass','',value('date'),{uses:[],size:1,enabled:false}):o;
        for(const k of ['title','holder','date','end','region','rule','total'])d[k]=value(k);
        d.memberIds=[d.holder];d.party=memberName(d.holder,d);
        if(create)S.params.id=d.id;saveOrder(d);
        close();render(0);
      }));
  }
  function passUse(o,u){
    const F=form(u||{date:o.date,extra:0});
    sheet(t('乘车区间','乗車区間'),stack(F('route','区间|区間','text',S.trip.sample===false?'':'札幌 → 登別'),F('date','乘车日|乗車日','date'),pair(F('fare','普通票价|通常運賃','number','未定'),F('extra','另付补差|追加料金','number')),F('used','确认已乘坐|乗車済み','check')),
      bar(u?btn(t('移除','削除'),()=>ask(t('移除此区间？','この区間を削除しますか？'),t('将重算节省金额，已记补差不受影响。','節約額を再計算します。追加料金の明細は残ります。'),t('移除','削除'),()=>{o.uses.splice(o.uses.indexOf(u),1);render();},true),'link bk-negative'):'',
        u?.extra>0?action('记录补差|追加料金',()=>go('entry',{amount:+u.extra,day:tripDay(u.date)}),'wallet'):'',
        primary('保存|保存',()=>{
          const r={route:value('route'),date:value('date'),fare:value('fare'),extra:+value('extra'),used:value('used')};
          if(r.used&&(!o.enabled||o.void))return warn('请先确认启用|先に利用開始を確認してください');
          if(!r.route||r.date<o.date||r.date>o.end||+r.fare<0||r.extra<0)return warn('请核对有效期、金额与区间|期間・金額・区間を確認してください');
          if(u)Object.assign(u,r);else o.uses.push(r);close();render();
        })));
  }
  function passView(chosen){
    const p=S.params,o=chosen||find(p.id)||db().pass||db().orders.find(x=>x.type==='pass');

    const ic=()=>sheet(t('关联交通 IC 账户','交通系IC口座と連携'),card(['Suica','PASMO',''].map(k=>row(k||t('解除关联','連携解除'),'',()=>{db().ic=k;close();render();},db().ic===k?'check':'wallet')).join('')));
    const icRows=db().ic?row(t('充值 · 账户间转账','チャージ・口座振替'),'',()=>topup(),'swap')+
      row(t('乘车扣款','乗車運賃'),'',()=>go('entry',{booking:find('jr')?'jr':undefined,title:db().ic+' · '+t('乘车扣款','乗車運賃'),account:db().ic}),'train')+
      db().loose.map(x=>row(x.from+' → '+x.to,money(x.amount),null,'wallet',t('转账','振替'))).join(''):'';
    const icPanel=section(t('交通 IC','交通系 IC'),card(row(t('关联账户','連携口座'),db().ic||t('未关联','未連携'),ic,'wallet')+icRows));
    if(!o)return {title:t('周游券与 IC','パスと IC'),body:stack(primary('添加周游券|パスを追加',()=>passEditor(null,true),'add'),icPanel)};
    const actual=o.uses.filter(r=>r.used),sum=(rs,key)=>rs.reduce((a,r)=>a+ +r[key],0);
    const savings=rs=>rs.some(r=>r.fare==='')?t('缺票价','運賃不明'):money(sum(rs,'fare')-o.total-sum(rs,'extra'));
    const panel=`<div class="bk-pass">${figure('stamp')}${meta(memberName(o.holder,o)+' · '+(passState(o)==='valid'?t('已启用','利用中'):o.enabled?L(passState(o)):t('未启用','利用開始前')))}<strong>${esc(o.title)}</strong>${esc(o.region)}<b>${date(o.date)} — ${date(o.end)}</b>${meta(o.rule)}</div>`;
    const totals=`<div class="bk-total">${[['实际节省|実際の節約額',actual],['全期预计节省|全期間の見込み',o.uses]].map(([k,rows])=>`<span>${meta(tr(k))}<b>${esc(savings(rows))}</b></span>`).join('')}</div>`;
    const useRows=o.uses.map(a=>row(a.route,money(a.fare),()=>passUse(o,a),a.used?'check':'clock',date(a.date)+' · '+(a.used?L('used'):t('计划','予定'))+(+a.extra?' + '+money(a.extra):''))).join('');
    const tabs=allOrders().filter(x=>x.type==='pass');
    return {title:t('周游券与 IC','パスと IC'),actions:bar(ib('edit','编辑|編集',()=>passEditor(o,false)),ib('add','添加周游券|パスを追加',()=>passEditor(o,true))),
      body:(tabs.length>1?strip(tabs.map(d=>chip(d.title,d.id===o.id,()=>{S.params.id=d.id;render();}))):'')+panel+
        (!o.enabled&&!o.void?primary('确认已启用|利用開始を記録',()=>ask(t('确认启用？','利用開始を記録しますか？'),t('仅记录已在运营方启用的 Pass。','提供元で利用開始済みのパスのみ記録します。'),t('确认','確定'),()=>{o.enabled=true;render();})):'')+
        card(totals+facts([['已用区间普通票价|乗車済み通常運賃',actual.some(a=>a.fare==='')?L('unknown'):money(sum(actual,'fare'))],['Pass 成本|パス代',money(o.total)],['另付补差|追加料金',money(sum(actual,'extra'))],['实际花费|実際の費用',money(+o.total+sum(actual,'extra'))]]))+
        section(t('覆盖区间','利用区間'),card(useRows||meta(t('未添加区间','利用区間なし'))),action('添加|追加',()=>passUse(o),'add'))+
        icPanel+fileSection(o)+
        card(row(t('记录购券付款','パス購入を記録'),money(o.total),()=>go('entry',payArgs(o)),'wallet')+row(t('关联已有消费','既存の明細に紐づける'),'',()=>go('link',payArgs(o)),'swap'))+
        (!o.void?btn(t('记录作废','無効化を記録'),()=>ask(t('确认已作废？','無効化済みですか？'),t('仅在发行方确认后记录。停止出示，保留乘车与付款记录。','発行元の確認後に記録します。提示を停止し、利用履歴と支払いは残します。'),t('记录作废','記録する'),()=>{o.void=true;render();},true),'link bk-negative'):''),

      foot:nextFile(o,0)?primary('出示票券|チケットを表示',()=>openTicket(nextFile(o,0)),'ticket'):attachments(o).length?'':primary('添加凭证|追加',()=>newFile(o),'ticket'),
      mount(){if(p.create){p.create=false;passEditor(o,true);}}};
  }
  function topup(){
    sheet(t('IC 充值','IC チャージ'),stack(input('转出账户|振替元','from',0,{0:t('现金','現金'),1:t('银行账户','銀行口座')}),input('转入 '+db().ic+' · JPY|振替先 '+db().ic+' · JPY','amt','2000','number'),meta(t('账户间转账不计乘车消费','振替は乗車費用に含めません'))),
      primary('预览转账|振替を確認',()=>{const amount=+value('amt'),from=get('from').selectedOptions[0].textContent,to=db().ic;if(amount<=0)return warn('请输入金额|金額を入力してください');
        ask(t('记录转账','振替を記録'),from+' → '+to+' · '+money(amount),t('确认','確定'),()=>{db().loose.push({from,to,amount});render();});}));
  }
  page('pass',()=>passView());
})();

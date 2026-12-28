(() => {
  'use strict';
  const {S,t,esc,icon,act,go,back,render,toast,page,btn,row,card,section,chip,field,sheet,close,ask,art,name,city,yen}=T;
  const tripDays=()=>T.dayList();
  const sample=()=>S.trip.sample!==false&&!S.trip.editedCities;
  const tripTitle=()=>T.tripName();
  const colors=['#a04a53','#866334','#006e79','#b4492e','#644bad','#247049','#9c407a','#315899'];
  const kinds={
    convenience:['便利店','コンビニ','shop'],market:['超市','スーパー','shop'],food:['餐厅','レストラン','food'],
    cafe:['咖啡','カフェ','food'],drug:['药妆','ドラッグストア','shop'],shop:['购物','買い物','shop'],
    sight:['景点','観光','camera'],station:['车站','駅','train'],parking:['停车场','駐車場','car'],
    wc:['厕所','トイレ','pin'],hotel:['住宿','宿泊','hotel'],airport:['机场','空港','plane'],pin:['图钉','ピン','pin']
  };
  const defaults={
    canal:['sight','小樽市港町 5','00:00–24:00',4.6,18420,60,0,'0134-00-1001'],
    cake:['cafe','小樽市堺町 7-16','09:00–18:00',4.7,3876,40,2000,'0134-00-1002'],
    sushi:['food','小樽市花園 1-1','11:00–21:00',4.5,933,60,3800],
    lawson:['convenience','小樽市色内 1-2','00:00–24:00',4.2,216,10,580],
    glass:['shop','小樽市堺町 7-26','09:00–18:00',4.4,1830,35,800],
    music:['sight','小樽市住吉町 4-1','09:00–18:00',4.6,5630,45,0],
    otaru:['station','小樽市稲穂 2-22','05:00–24:00',4.3,2138,0,0],
    hotel:['hotel','札幌市北区北 8 条西 4','00:00–24:00',4.5,2498,0,0],
    sapporo:['station','札幌市北区北 6 条西 4','05:00–24:00',4.3,6741,0,0],
    airport:['airport','千歳市美々','05:00–23:00',4.5,18731,90,0]
  };
  const extras=[
    ['mart','北海超市','北海スーパー','market',-73,48,'色内 1-6','08:00–22:00'],
    ['drug','运河药妆','運河ドラッグ','drug',42,70,'港町 4-2','10:00–20:00'],
    ['parking','港口停车场','港町駐車場','parking',48,-37,'港町 5-7','00:00–24:00'],
    ['wc','浅草桥公厕','浅草橋公衆トイレ','wc',-34,-25,'港町 4',''],
    ['coffee','旧仓库咖啡','倉庫珈琲','cafe',-55,87,'色内 2-5','10:00–17:00'],
    ['seven','便利店 · 色内店','コンビニ 色内店','convenience',-114,10,'色内 2-3','07:00–23:00'],
    ['bowl','海鲜食堂','海鮮食堂','food',-82,-39,'色内 2-8','07:00–14:00'],
    ['ramen','札幌味噌拉面','札幌みそラーメン','food',0,0,'札幌市中央区南 3 条','11:00–22:00'],
    ['annex','LeTAO 运河店','ルタオ 運河店','cafe',88,102,'堺町 5-22','10:00–18:00'],
    ['inn','登别温泉旅馆','登別温泉旅館','hotel',0,0,'登別市登別温泉町 12','00:00–24:00'],
    ['bayHotel','函馆港酒店','函館ベイホテル','hotel',0,0,'函館市豊川町 5','00:00–24:00']
  ];
  const groups={must:['必去','必見'],rain:['雨天备选','雨の日'],photo:['拍照','撮影'],gift:['伴手礼','お土産']};
  const lbl=key=>groups[key]?t(...groups[key]):key;
  const typ=k=>t(...(kinds[k]||kinds.pin));
  const mapOrigin=()=>{
    if(sample())return [43.2007,141.001];
    const label=city();
    if(/曼谷|バンコク|Bangkok/i.test(label))return [13.7563,100.5018];
    if(/巴黎|パリ|Paris/i.test(label))return [48.8566,2.3522];
    if(/東京|东京|Tokyo/i.test(label))return [35.6812,139.7671];
    return tripState().origin;
  };
  function pinLL(x,y,origin=mapOrigin()){
    if(!origin)return '';
    return [origin[0]+(82-y)*.000036,origin[1]+(x-150)*.000049].map(n=>n.toFixed(5)).join(', ');
  }
  const pinLabel=(x,y)=>pinLL(x,y)||t('地图落针','地図上のピン');

  const at=id=>S.places[id], list=()=>Object.keys(S.places), days=d=>S.days[d]||[];
  const refs=id=>tripDays().flatMap(day=>days(day).filter(n=>n.placeId===id).map(n=>({n,day})));
  const visited=n=>['arrived','visited','completed'].includes(n.status)||!!n.actualIn;
  const orders=()=>T.bookDB().orders;
  const placeOrders=id=>orders().filter(o=>o.place===id||o.legs?.some(l=>l.fromId===id||l.toId===id));
  const hasArrival=n=>!!(n?.arrivalPlaceId||n?.arrivalTime);
  const onwardId=n=>hasArrival(n)?n.arrivalPlaceId:n?.placeId;
  const endpointIds=n=>[n.placeId,n.arrivalPlaceId].filter(Boolean);
  // Activity selection restores liked for this trip. The personal library is a separate picker.
  T.tripPlaceIds=()=>{
    const ids=new Set(list().filter(id=>at(id).liked));
    for(const day of tripDays())for(const n of days(day)){
      if(n.status==='skipped')continue;
      endpointIds(n).forEach(id=>ids.add(id));
    }
    for(const order of orders()){
      if(order.status==='cancel')continue;
      ids.add(order.place);
      for(const leg of order.legs||[]){
        if(leg.state==='void')continue;
        ids.add(leg.fromId);
        ids.add(leg.toId);
      }
    }
    return [...ids].filter(id=>id&&Object.hasOwn(S.places,id));
  };
  const fixed=n=>visited(n)||!!n.anchor||!!n.locked||!n.released&&orders().some(o=>o.id===n.booking&&o.status!=='cancel');
  const dayDate=d=>T.dateOf(d);
  const minutes=n=>n==null?t('待查','未確認'):n+t(' 分钟',' 分');
  const clock=m=>[Math.floor(m/60)%24,m%60].map(v=>String(v).padStart(2,'0')).join(':');
  const min=s=>s?Number(s.slice(0,2))*60+Number(s.slice(3,5)):null;
  const val=k=>document.getElementById('geo-'+k).value.trim();
  const toggle=(a,v)=>a.includes(v)?a.filter(x=>x!==v):[...a,v];
  const change=(obj,attrs)=>{Object.assign(obj,attrs);render()};
  const link=(label,fn,ic)=>btn(label,fn,'link',ic);
  const primary=(label,fn,ic)=>btn(label,fn,'btn primary',ic);
  const wrap=html=>'<div class="geo-wrap">'+html+'</div>';
  const strip=html=>'<div class="geo-strip">'+html+'</div>';
  const mini=(ic,title,fn,sel=false)=>`<button type="button" class="geo-mini ${sel?'geo-on':''}" aria-label="${esc(title)}" title="${esc(title)}" ${act(fn)}>${icon(ic,20)}</button>`;
  const ticket=(str,warning=false)=>str?`<span class="geo-tag ${warning?'geo-warn':''}">${esc(str)}</span>`:'';
  const options=(obj,sel)=>Object.entries(obj).map(([id,v])=>`<option value="${esc(id)}" ${String(sel)===id?'selected':''}>${esc(v)}</option>`).join('');
  const select=(label,key,obj,sel)=>`<label class="field geo-select"><span>${esc(label)}</span><select id="geo-${key}">${options(obj,sel)}</select></label>`;
  const check=(label,key,on)=>`<label class="geo-checkbox"><input type="checkbox" id="geo-${key}" ${on?'checked':''}>${esc(label)}</label>`;
  const checked=k=>document.getElementById('geo-'+k).checked;
  const picture=(artId,cls='')=>`<span aria-hidden="true" class="geo-photo ${cls}">${art(artId||'city')}</span>`;
  const photoKey=id=>({canal:'canal',cake:'cake',hotel:'hotel',sapporo:'train',otaru:'train',airport:'plane',annex:'cake'})[id];
  const placePicture=(id,cls='')=>{
    if(photoKey(id))return picture(photoKey(id),cls);
    const k=info(id).k;
    const symbols={
      wc:'M5 9v7m3-7v12m-3-7v7m-2-7V9h7v5M6.5 3a1.5 1.5 0 1 0 .01 3A1.5 1.5 0 0 0 6.5 3ZM17.5 3a1.5 1.5 0 1 0 .01 3A1.5 1.5 0 0 0 17.5 3ZM16 9h3l3 8h-9zM16 17v4m3-4v4',
      drug:'M9 3h6v6h6v6h-6v6H9v-6H3V9h6Z',
      parking:'M4 3h16v18H4zM10 17V7h3a3 3 0 0 1 0 6h-3',
      cafe:'M3 9h14v4a6 6 0 0 1-6 6H9a6 6 0 0 1-6-6ZM17 10h2a3 3 0 0 1 0 6h-3M6 4l1 2m4-3 1 2M3 21h16',
      market:'M2 4h3l3 12h11l3-9H6M11 19a1 1 0 1 1-2 0 1 1 0 0 1 2 0Zm8 0a1 1 0 1 1-2 0 1 1 0 0 1 2 0Z'
    };
    const glyph=symbols[k]?`<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-linejoin="round" stroke-linecap="round" stroke-width="1.65"><path d="${symbols[k]}"/></svg>`:icon(kinds[k][2],30);
    return `<span aria-hidden="true" class="geo-photo geo-symbol ${cls}" data-kind="${k}"><span>${glyph}</span></span>`;
  };
  T.placePicture=placePicture;
  const thumb=id=>placePicture(id,'geo-thumb');
  const empty=(title,actions='')=>`<div class="geo-empty">${picture('empty')}<strong>${esc(title)}</strong>${actions}</div>`;
  const goPlace=(id,lib=false)=>go('place',{id,lib,after:S.params.after,before:S.params.before,day:S.params.state?.day||S.params.day,center:S.params.state?.center});
  const openNear=(id,lib=false)=>go('nearby',{id,lib});
  const openMap=(id,others={})=>go('map',{id,focus:id,...others});
  const addId=()=> 'geo-'+(++data().serial);
  function data(){
    if(!S.placesData){
      S.placesData={serial:100,details:{},byTrip:new WeakMap(),library:['canal','cake','music','glass','sushi','hotel','ramen','annex'],
        favorites:list().filter(id=>at(id).liked),filters:{lib:{},trip:{}},groups:{lib:[],trip:[]},providers:{view:'google',route:'google'},requests:0,
        map:{layers:{nodes:true,route:true,hotel:true,transit:true,unplanned:false,skipped:false,visited:false,cost:false},panel:'plan',height:36,
          days:[S.day],day:S.day,zoom:1,x:192,y:170,selected:'',scroll:0},links:[]};
      extras.forEach(([id,zh,ja,k,dx,dy,addr,hours],i)=>{
        const [x,y]=({ramen:[268,238],inn:[85,252],bayHotel:[155,270]})[id]||[150+dx,82+dy];
        S.places[id]={id,zh,ja,icon:kinds[k][2],art:photoKey(id)||'city',x:x/3.84,y:y/3.4,liked:false};
        defaults[id]=[k,(addr.includes('市')?'':'小樽市')+addr,hours,4+(i%8)/10,84+i*43,20,k==='food'?1200:0];
      });
    }
    return S.placesData;
  }
  function tripState(){
    const {byTrip}=data();
    if(!byTrip.has(S.trip))byTrip.set(S.trip,{prefs:{},links:[]});
    return byTrip.get(S.trip);
  }
  function info(id){
    const z=data(),p=at(id);
    if(!z.details[id]){
      const [k,address,hours,rating,count,stay,cost,tel]=defaults[id]||[id==='market'?'market':({hotel:'hotel',shop:'shop',food:'food',train:'station',plane:'airport'})[p.icon]||'sight','','',null,0,30,0];
      const g=({cake:['gift','rain'],canal:['must','photo'],music:['rain','gift'],glass:['rain'],sushi:['must']})[id]||[];
      z.details[id]={k,address,hours,rating,count,stay,cost,phone:tel||(rating?'0134-00-1010':''),site:rating?'https://'+id+'.example.jp':'',
        google:!!rating,updated:'2026.11.15',status:'',groups:g.slice(),libGroups:g.slice(),priority:g.includes('must')?3:2,
        loved:id==='cake',past:['canal','cake','hotel'].includes(id)?'visited':['sushi','music'].includes(id)?'missed':'',
        city:address.split('市')[0]||({1:'札幌',3:'小樽',5:'登別',6:'函館'})[cityKey(id)],merchant:id==='cake'?'cake':'',reserve:id==='sushi',note:'',personal:'',people:1,currency:'JPY',
        link:rating?'https://maps.example/'+id:'',origin:['hotel','sapporo','otaru','sushi','airport'].includes(id)?'order':id==='cake'?'merchant':rating?'google':'manual'};
    }
    return z.details[id];
  }
  const statusText=k=>({delisted:t('已下架','掲載終了'),temp:t('暂停营业','臨時休業'),closed:t('永久停业','閉業'),future:t('预计 3 月 1 日开业','3月1日開業予定'),move:t('迁址待核','移転を確認'),unknown:t('经营状态未知','営業状況不明')})[k]||'';
  T.placeStatus=id=>{const d=S.placesData?.details[id];return d?.status?statusText(d.status)+' · '+d.verified:''};
  const badge=id=>ticket(T.placeStatus(id),true);
  const rating=id=>{const d=info(id);return d.rating?`<span class="geo-rating">${icon('star',14)} ${d.rating.toFixed(1)} · ${d.count.toLocaleString()} ${t('条评价','件')}</span>`:''};
  const located=p=>p&&p.x!=null&&p.y!=null;
  const point=p=>[p.x*3.84,p.y*3.4];
  const pos=id=>point(at(id));
  const ll=id=>info(id).ll??(located(at(id))?pinLL(...pos(id),[43.2007,141.001]):'');
  const libraryIds=()=>data().library;
  const isSaved=(id,lib)=>lib?libraryIds().includes(id):!!at(id)?.liked;
  const dayLabel=day=>'D'+day+' · '+city(day);
  const dateOptions=()=>Object.fromEntries(tripDays().map(d=>[d,dayLabel(d)+' · '+dayDate(d).slice(5)]));
  const unique=a=>[...new Set(a)];
  // Only explicit saves change membership. An import history entry isn't a second source of truth.
  T.savePlace=(id,scope,on)=>{
    const z=data(),lib=scope==='library',was=isSaved(id,lib);
    if(!at(id)||!['library','trip'].includes(scope))throw new Error('Invalid place or collection');
    if(was===on)return was;
    if(lib)z.library=on?[...z.library,id]:z.library.filter(k=>k!==id);
    else{
      at(id).liked=on;
      z.favorites=list().filter(k=>at(k).liked);
    }
    return was;
  };
  const saved=(id,lib,on)=>T.savePlace(id,lib?'library':'trip',on);
  function favorite(id,lib=false){
    if(isSaved(id,lib))ask(lib?t('移出个人收藏？','個人の保存リストから外す？'):t('移出本次收藏？','この旅行の保存リストから外す？'),t('仅移出当前列表，行程、消费和其他收藏保留。','このリストからのみ外します。予定、支出、他のリストには残ります。'),t('移出','外す'),()=>{saved(id,lib,false);render()},true);
    else{saved(id,lib,true);render();toast(lib?t('已存入个人地点库','マイスポットに保存しました'):t('已加入旅行收藏','旅行に保存しました'))}
  }
  const heart=(id,lib)=>mini(isSaved(id,lib)?'check':'heart',isSaved(id,lib)?t('移出收藏','保存を解除'):t('收藏','保存'),()=>favorite(id,lib),isSaved(id,lib));
  const offline=()=>['offline','error','quota','loading'].includes(S.scenario);
  function notice(){
    const msg=({offline:t('离线 · 仅显示本机资料','オフライン · 保存済みの情報のみ'),error:t('在线查询失败','検索に失敗しました'),denied:t('未授权定位 · 可选其他中心','位置情報はオフ · 地点を選べます'),quota:t('免费额度用尽 · 3/1 恢复','無料枠を消化 · 3/1 に再開'),loading:t('正在查询地点…','スポットを検索中…')})[S.scenario];
    return msg?`<div class="geo-notice" role="status">${icon(S.scenario==='loading'?'refresh':'info',16)}<span>${msg}</span>${S.scenario==='quota'?link(t('用量','使用量'),()=>go('usage')):''}${link(S.scenario==='denied'?t('授权','許可'):t('重试','再試行'),()=>change(S,{scenario:'normal'}))}</div>`:'';
  }
  // Original port diagram, in a 384 × 340 design space. No tile or routing service.
  const palettes={
    magazine:['#eeeae2','#dfdad1','#fffef9','#b8dce1','#c6d8b9','#789598','#475d60','#dc6742','#fffef9'],
    journal:['#faf2d8','#edddb9','#fffbee','#b6d7da','#cbd6aa','#8b8471','#645342','#b74e3e','#fff9e6'],
    objects:['#e4eddb','#f4efe2','#fffef5','#90d4dd','#99c7a0','#75a4a7','#406865','#d56843','#fffdf1']
  };
  let drawings=0;
  // Only the coordinates of the compact atlas are condensed. Symbols and labels use screen proportions.
  const compactY=.56;
  const symbolY=compact=>compact?' scale(1 '+(1/compactY)+')':'';
  function town(key,day,muted,compact){
    const [land,block,road,sea,green,outline,ink,roof]=palettes[S.theme],obj=S.theme==='objects',book=S.theme==='journal';
    const port=sample()&&(day===3||day===6||day===7);
    const bridge=(x,y)=>`<g transform="translate(${x} ${y}) rotate(-30)"><path d="M-16 -3H16M-16 3H16" stroke="${ink}" stroke-width="2"/><path d="M-17 0H17" stroke="${road}" stroke-width="5"/></g>`;
    const label=(x,y,text,size=10,rot=0)=>`<text transform="translate(${x} ${y})${symbolY(compact)} rotate(${rot})" fill="${ink}" font-size="${size}" stroke="${land}" stroke-width="3" paint-order="stroke" text-anchor="middle">${esc(text)}</text>`;
    const wharfs='M63 -100L175 81L228 49L214 25L290 -18L302 0L249 32L268 64L316 36L329 58L278 87L292 110L365 68L382 96L315 134L382 247L650 475V-320H-70Z';
    const canal='M60 -77L147 73Q151 82 157 87L183 105Q190 110 195 118L301 298Q309 312 333 313L480 316';
    const hill='M-180 185Q-26 144 23 248T175 355Q201 362 213 420L-400 668Z';
    const major='M-160 283L54 162L154 104L301 21M-95 -50L119 231L289 511M109 -50L159 40L296 267L433 378M-27 260L123 174L264 91M68 420L76 317L157 270L297 190L390 150M18 38L140 113L211 232L349 316';
    const railway='M-120 89Q-3 69 40 137L58 167Q79 200 90 231T154 277L293 224Q323 214 344 257L427 406';
    const tree=(x,y)=>`<g transform="translate(${x} ${y})${symbolY(compact)}"><ellipse cy="3" rx="5" ry="2.3" fill="${outline}" opacity=".25"/><path d="M0 -8L-4 0H-2L-5 4H5L2 0H4Z" fill="${obj?'#498874':'#82a98a'}" stroke="${book?ink:green}" stroke-width=".6"/><path d="M0 -6V5" stroke="${road}" opacity=".7"/></g>`;
    const house=(x,y,c=roof,s=1)=>`<g transform="translate(${x} ${y})${symbolY(compact)} scale(${s})"><path fill="${outline}" opacity=".3" d="M-12 3L0 11L20 1L9 -5Z"/><path fill="${road}" stroke="${outline}" stroke-width=".7" d="M-12 2V-7L-6 -13L0 -7V8Z"/><path fill="${obj?'#cfad87':block}" d="M0 8V-7L13 -14V1Z"/><path d="M-13 -7L-6 -15L7 -22L14 -14L0 -6L-6 -13Z" fill="${c}"/><path d="M-7 4V-3H-4V6M3 -4V0M7 -6V-2M11 -8V-4" fill="${ink}" stroke="${ink}" stroke-width="1.6"/></g>`;
    return `<defs>
      <pattern id="${key}b" width="100" height="76" patternTransform="rotate(-30)" patternUnits="userSpaceOnUse">
        <rect width="100" height="76" fill="${road}"/><path fill="${land}" stroke="${book?'#d7c6a5':land}" stroke-width=".8" d="M2 2H40V38H2ZM44 2H98V38H44ZM2 42H67V74H2ZM71 42H98V74H71Z"/>
        <path fill="${block}" d="M6 6H26V15H18V22H6ZM29 6H37V32H29ZM6 25H25V34H6ZM50 6H63V33H50ZM65 6H93V15H65ZM75 18H94V30H75ZM7 47H34V65H26V56H7ZM37 46H64V70H54V54H37ZM75 49H93V62H85V69H75Z"/>
      </pattern>
      <pattern id="${key}w" width="43" height="25" patternUnits="userSpaceOnUse"><path d="M1 2q4 2 9 0m12 13q5 2 11 0" stroke="${road}" fill="none" stroke-width="1.2"/></pattern>
      <pattern id="${key}g" width="13" height="13" patternUnits="userSpaceOnUse"><path d="M0 0H13V13" stroke="${outline}" fill="none" stroke-width=".7"/></pattern>
      </defs>
      <rect x="-900" y="-900" width="2200" height="2100" fill="${land}"/>
      <g opacity="${muted ? .38 : 1}"><rect x="-900" y="-900" width="2200" height="2100" fill="url(#${key}b)"/>
      <path d="${hill}M-65 13Q7 12 29 35L21 71L-12 87ZM197 301L254 270L278 312L211 348Z" fill="${green}"/>
      <path d="${major}" stroke="${block}" fill="none" stroke-width="10"/><path d="${major}" stroke="${road}" fill="none" stroke-width="8"/>
      ${port?`<path d="${wharfs}" stroke="${outline}" stroke-width="2" fill="${sea}"/><path d="${wharfs}" fill="url(#${key}w)" opacity=".65"/>
      <path d="${canal}" stroke="${outline}" stroke-width="13" fill="none"/><path d="${canal}" stroke="${sea}" stroke-width="10" fill="none"/>
      ${bridge(128,41)+bridge(173,98)+bridge(232,181)+bridge(278,259)}
      <g transform="translate(347 27)${symbolY(compact)} rotate(18)"><path d="M-8 -3H9L4 3H-4Z" fill="${road}"/><path d="M0 -5V-20L8 -5Z" fill="${roof}"/><path d="M-2 -5V-16L-8 -5Z" fill="${road}"/></g>
      <text opacity="${compact?0:1}" transform="translate(245 14)${symbolY(compact)}" font-size="9" fill="${ink}" letter-spacing="2">${day===3?'OTARU':'HAKODATE'}</text>`:`
      <path d="M268 -108Q210 -9 292 120T362 319L294 527" stroke="${sea}" stroke-width="22" fill="none"/>
      <path d="M46 120L246 104L249 129L50 145Z" fill="${green}"/>`}
      <path d="${railway}" stroke="${outline}" fill="none" stroke-width="3.8"/><path d="${railway}" stroke="${road}" fill="none" stroke-width="2.1" stroke-dasharray="4 3"/>
      ${[[9,194],[21,204],[14,221],[34,240],[19,254],[47,271],[60,279],[40,293],[68,308],[91,307],[222,310],[239,303],[230,316],[19,42],[10,50]].map(p=>tree(...p)).join('')}
      ${house(87,74,roof,.77)+house(277,161,'#5a8e90',.82)+house(166,260,'#8a8ea3',.65)}
      ${obj?house(15,128)+house(202,80,'#da9555')+house(255,270,'#7392ae')+house(46,310)+house(85,262)+house(285,180,roof,.9):''}
      ${book?`<rect x="-350" y="-350" width="1100" height="1100" fill="url(#${key}g)" opacity=".4"/><path d="M98 -50L290 375M-45 42L414 308" stroke="${outline}" opacity=".22" stroke-dasharray="3 4"/>`:''}
      <g opacity=".85">${compact?'':!sample()?label(190,88,city(day||S.day),14):day===3?label(54,106,'稲 穂',11)+label(142,162,'色 内',11)+label(244,218,'堺 町',10,57)+label(54,265,'花 園',10)+label(171,292,'寿司屋通り',9,-29)+label(316,105,'小 樽 港',10,-29):day?label(172,126,city(day),15)+label(96,242,'JR',10,-29):label(207,86,'北海道',14)}</g></g>`;
  }
  function pinShape(no,ic,color,active,scale,cluster){
    const obj=S.theme==='objects',book=S.theme==='journal',paper=palettes[S.theme][8];
    const numeral=(x,y,size,fill)=>`<text x="${x}" y="${y}" font-size="${size}" text-anchor="middle" font-family="var(--num)" fill="${fill}" font-weight="800">${esc(no)}</text>`;
    const glyph=(x,y,size,c)=>`<g transform="translate(${x},${y})" color="${c}">${icon(ic,size)}</g>`;
    return `<g transform="scale(${scale})">
      <ellipse rx="11" ry="3.8" fill="#163732" opacity=".21"/>
      ${active?`<circle r="15" fill="${color}" fill-opacity=".18" stroke="${color}" stroke-width="1.2"/>`:''}
      <rect class="geo-hit" x="-24" y="-42" width="48" height="48" fill="transparent"/>
      ${cluster?`<circle cy="-15" r="21" fill="${paper}" stroke="${color}" stroke-width="2" stroke-dasharray="2 2"/><circle cy="-15" r="17" fill="${color}"/>${numeral(0,-10,14,paper)}`:
      obj?`<path d="M-8 -11L0 0L9 -12" fill="${color}"/><rect x="-16" y="-34" width="32" height="29" rx="11" fill="${color}"/><rect x="-16" y="-37" width="32" height="28" rx="11" fill="${paper}" stroke="${color}" stroke-width="1.6"/>${glyph(-10,-33,20,color)}${no?`<circle cx="14" cy="-9" r="9" fill="${color}" stroke="${paper}" stroke-width="1.4"/>${numeral(14,-5,11,paper)}`:''}`:
      book?`<g transform="rotate(-9)"><path d="M0 0V-18" stroke="#514739" stroke-width="2"/><path d="M-13 -26Q-9 -40 6 -34T13 -16Q5 -4 -8 -11T-13 -26Z" fill="${color}" stroke="${paper}" stroke-width="2.7"/><path d="M-9 -27Q-8 -30 -4 -31" fill="none" stroke="${paper}" stroke-linecap="round" stroke-width="2"/>${no?numeral(0,-17,14,paper):glyph(-8,-30,16,paper)}</g>`:
      `<path d="M0 0C-4 -6 -15 -12 -15 -21A15 15 0 1 1 15 -21C15 -12 4 -6 0 0Z" fill="${color}" stroke="${paper}" stroke-width="2.3"/>${no?numeral(0,-16,15,paper):glyph(-9,-30,18,paper)}`}
      </g>`;
  }
  const walkPaths={
    'hotel-sapporo':'L326 254L319 242L307 236','sapporo-hotel':'L307 236L319 242L326 254',
    'otaru-canal':'L84 152L70 129L121 100L132 108',
    'canal-cake':'L159 102L177 113L196 145L200 151L194 155',
    'cake-sushi':'L204 190L196 176L151 202L158 212',
    'canal-lawson':'L135 107L108 122','lawson-cake':'L131 162L161 145L168 158L190 145',
    'park-tower':'L150 187L209 151','onsen-valley':'L151 196L135 158L168 138'
  };
  function journey(a,b,n,color,scale,live,day,compact,ride=false){
    const [x,y]=point(a),[u,v]=point(b),plane=n.mode==='plane',mode=n.mode||'walk';
    const road=mode==='walk'&&!a.plMoved&&!b.plMoved&&walkPaths[a.id+'-'+b.id];
    // Offset the ticket diagram from a return trip along the same pair of stations.
    const bend=plane?Math.min(y,v)-90:ride?(y+v)/2+58:null;
    const path=`M${x} ${y}${road?road+'L':bend!=null?`Q${(x+u)/2} ${bend} `:'L'}${u} ${v}`;
    // The midpoint of the long station connector falls under the LeTAO caption.
    const ratio=mode==='train'&&bend==null&&Math.abs(x-u)>180 ? .62 : .5;
    const badgeX=x+(u-x)*ratio,badgeY=bend==null?y+(v-y)*ratio:(y+v+2*bend)/4;
    const title=[name(a.id),name(b.id),minutes(n.travel),road?t('路径','経路'):t('示意','概略')].join(' · ');
    const open=()=>{
      S.day=day;
      if(ride&&n.booking)go('booking',{id:n.booking,legNo:n.segment});
      else go(ride?'node':'leg',{node:n.id,day});
    };
    return `<g ${live?`role="button" tabindex="0" aria-label="${esc(title)}" ${act(open)}`:''}>
      <path d="${path}" stroke="transparent" stroke-width="${20*scale}" fill="none"/>
      <path d="${path}" stroke="#fff" stroke-opacity=".94" stroke-width="${6*scale}" fill="none" stroke-linejoin="round"/>
      <path d="${path}" stroke="${color}" stroke-width="${(S.theme==='journal'?3.7:3)*scale}" stroke-dasharray="${road?'none':6*scale+' '+5*scale}" fill="none" stroke-linejoin="round" stroke-linecap="round"/>
      ${S.theme==='journal'&&road?`<path d="${path}" transform="translate(1.8 1.5)" stroke="${color}" fill="none" opacity=".65"/>`:''}
      ${!compact&&!road&&Math.hypot(x-u,y-v)>65*scale?`<g transform="translate(${badgeX} ${badgeY}) scale(${scale})" color="${color}"><circle r="11" fill="white" stroke="${color}"/><g transform="translate(-7 -7)">${icon(({mixed:'route',taxi:'car',metro:'train',tram:'train',limited:'train',express:'train',drive:'car',rental:'car',coach:'bus',night:'bus'})[mode]||mode,14)}</g></g>`:''}</g>`;
  }
  const markerText=id=>S.placesData?.details[id]?.edited?name(id):({cake:'LeTAO',hotel:t('札幌酒店','札幌ホテル'),sushi:t('政寿司','政寿司'),lawson:t('罗森','ローソン')})[id]||name(id);
  const modeName=mode=>({walk:t('步行','徒歩'),train:t('铁路','鉄道'),bus:t('巴士','バス'),bike:t('骑行','自転車'),mixed:t('换乘','乗換'),taxi:t('出租车','タクシー'),car:t('驾车','車'),plane:t('飞机','飛行機'),boat:t('轮船','船')})[mode]||t('移动','移動');
  const publicDay=d=>Number(d)||S.day;
  const canShow=(p,n,L)=>p&&(!L||(
    (L.nodes||L.visited&&visited(n))&&(L.hotel||p.icon!=='hotel')&&(L.transit||!['train','plane'].includes(p.icon))&&(L.skipped||n.status!=='skipped')&&(!L.onlyVisited||visited(n))));
  const expenses=id=>S.moneyData?.entries.filter(p=>!p.deleted&&(p.place===id||id==='hotel'&&p.id==='deposit'));
  const expenseId=id=>expenses(id)?.[0]?.id||(id==='hotel'?'deposit':id);
  const moneyAt=id=>expenses(id)?.reduce((sum,p)=>sum+p.base-p.refunds.filter(r=>r.state==='done').reduce((n,r)=>n+r.base,0),0);
  const cityKey=id=>({hotel:1,sapporo:1,airport:1,park:1,tower:1,ramen:1,valley:5,onsen:5,inn:5,bay:6,bayHotel:6,mountain:6,market:6})[id]||3;
  const centerCity={1:[292,202],3:[105,92],5:[126,217],6:[60,293]};
  function emptyMap(key,compact,title){
    const [land,block,road,sea,,,,,paper]=palettes[S.theme];
    const note=t('没有已定位的地点','位置が設定された地点はありません');
    return `<defs><pattern id="${key}grid" patternUnits="userSpaceOnUse" width="28" height="28"><path d="M0 0 H28 V28" stroke="${block}" fill="none"/></pattern></defs>
      <rect x="-1000" y="-1000" width="2400" height="2400" fill="${land}"/>
      <rect x="-1000" y="-1000" width="2400" height="2400" fill="url(#${key}grid)"/>
      <g transform="translate(192 162)${symbolY(compact)}" color="var(--accent)" text-anchor="middle">
        <path d="M-40 -41L-12 -48L13 -41L40 -49V-3L12 4L-12 -3L-40 4Z" fill="${paper}" stroke="currentColor"/>
        <path d="M-12 -47L13 -40V4L-12 -3Z" fill="${sea}"/><path d="M-39 -8L-18 -24L13 -14L38 -35" stroke="${road}" fill="none" stroke-width="5"/>
        <g transform="translate(-13 -38)">${icon('pin',26)}</g>
        <text y="29" font-size="16" fill="var(--ink)">${esc(title)}</text>
        <text y="50" font-size="14" fill="var(--muted)">${note}</text></g>`;
  }
  function routeMap({day=S.day,focus='',compact=false,model,near,all=false,extra=[],only=false,custom=[],onPick,position,compare}={}){
    const key='geo-map-'+(++drawings),m=model||{},ds=m.days||(all||day==='all'||day===0?tripDays():[publicDay(day)]),d=ds[0]||S.day;
    const L=m.layers,zoom=m.zoom||1,wide=sample()&&ds.length>1&&zoom<1.5,scale=(compact ? .86 : 1)/zoom;
    const targets=[],labels=[],captions=[],routes=[],plotted=new Set(),live=!!model&&!m.picking&&(!near||!!L);
    const add=(p,no,color,n,day,kind='stop')=>{
      if(!located(p))return;
      const [x,y]=wide?centerCity[cityKey(p.id)]:point(p);
      targets.push({p,no,color,n,day,kind,x,y});plotted.add(p.id);
    };
    if(!only&&S.scenario!=='empty')ds.forEach(day=>{
      const color=colors[(day-1)%colors.length];
      const connect=(a,b,n,ride=false)=>{
        if(located(a)&&located(b)&&a.id!==b.id&&L?.route!==false&&!wide)
          routes.push(journey(a,b,n,color,scale,live,day,compact,ride));
      };
      let prev;
      days(day).forEach((n,i)=>{
        const p=n.plPosition||at(n.placeId);
        const start=canShow(p,n,L)?p:null;
        connect(prev,start,n);
        add(start,i+1,color,n,day);
        prev=start;
        if(!hasArrival(n))return;
        // One ticket occupies one schedule row. Both pins share its node and ordinal.
        const end=at(n.arrivalPlaceId);
        prev=canShow(end,n,L)?end:null;
        if(!prev||start===prev)return;
        const leg=orders().find(o=>o.id===n.booking)?.legs?.[n.segment??0];
        connect(start,prev,{...n,mode:leg?.mode||'train',travel:n.minutes},true);
        add(prev,i+1,color,n,day,'arrival');
      });
    });
    if(wide){
      let previous;
      for(const {p,x,y,day} of targets){
        if(previous&&(previous.x!==x||previous.y!==y)&&L?.route!==false)routes.push(journey(previous,{...p,x:x/3.84,y:y/3.4},{id:'',mode:'train'},colors[(day-1)%colors.length],scale,false,day,compact));
        previous={...p,x:x/3.84,y:y/3.4};
      }
    }
    if(compare)compare.forEach((id,i)=>{
      if(id&&compare[i-1]&&located(at(id))&&located(at(compare[i-1])))routes.push(journey(at(compare[i-1]),at(id),{mode:'walk'},colors[(d-1)%colors.length],scale,false,d,compact));
    });
    unique([...extra,...(focus?[focus]:[])]).forEach(id=>{if(!plotted.has(id))add(at(id),'',id===focus?colors[(d-1)%colors.length]:'#af4a33',null,d,'extra')});
    custom.forEach(p=>add(p,'','#ad4e35',null,d,'custom'));
    if(near){
      const {x,y,r,q}=near;
      const range=q?`<rect x="${x-r/4}" y="${y-r/4}" width="${r/2}" height="${r/2}"`:`<circle cx="${x}" cy="${y}" r="${r/4}"`;
      routes.push(range+` fill="#0c8388" fill-opacity=".12" stroke="#087377" stroke-width="${1.6*scale}" stroke-dasharray="5 3"/><circle cx="${x}" cy="${y}" r="${5*scale}" fill="#005865" stroke="white" stroke-width="${2*scale}"/>`);
    }
    if(position)routes.push(`<circle cx="${position[0]}" cy="${position[1]}" r="20" fill="#1972ba33"/><circle cx="${position[0]}" cy="${position[1]}" r="6" fill="#1972ba" stroke="white" stroke-width="2"/>`);
    const clusters=[];
    for(const c of targets.sort((a,b)=>Number(b.p.id===focus)-Number(a.p.id===focus))){
      const group=clusters.find(([f])=>Math.hypot(f.x-c.x,f.y-c.y)<(wide?32:28)*scale);
      if(group)group.push(c);else clusters.push([c]);
    }
    const renderMark=g=>{
      const {p,n,no,x,y,color,day}=g[0],active=focus===p.id,many=g.length>1;
      const title=many?(wide?city(cityKey(p.id))+' · ':'')+g.map(v=>name(v.p.id)).join('、'):(no?'D'+day+' · '+no+' ':'')+name(p.id);
      const choose=()=>{
        const chooseOne=c=>{close();if(onPick)onPick(c.n?.placeId||c.p.id);else focusPlace(m,c.p.id,c.n,c.day)};
        if(!many)return chooseOne(g[0]);
        sheet(wide?city(cityKey(p.id)):t('选择站点','地点を選択'),card(g.map(c=>{
          const when=c.kind==='arrival'?t('抵达','到着')+' '+c.n.arrivalTime:hasArrival(c.n)?t('出发','出発')+' '+c.n.time:c.n?.time;
          return row(name(c.p.id),c.no?'D'+c.day+' · '+c.no:'',()=>chooseOne(c),c.p.icon,when);
        }).join('')));
      };
      const text=wide?city(cityKey(p.id)):!active&&(many||compact)?null:markerText(p.id);
      const label=text&&text.length<=12?text:'';
      const width=label.length*13+17;
      const offset=(x<width*scale/2)?(width/2-x/scale+7):x>384-width*scale/2?(384-x)/scale-width/2-6:0;
      if(label&&(!near||active||extra.length<6)&&!m.picking){
        const dy=compact&&!wide&&y*compactY+7+29*scale>190?-52:18;
        const box=[x+offset*scale,y+dy*scale,width*scale];
        if(active||!labels.some(([a,b,w])=>Math.abs(a-box[0])<(w+box[2])/2&&Math.abs(b-box[1])<18*scale)){
          labels.push(box);
          captions.push(`<g data-geo-caption transform="translate(${x},${y})${symbolY(compact)} scale(${scale})" pointer-events="none"><g transform="translate(${offset},${dy})"><rect x="${-width/2}" y="-9.4" width="${width}" height="19" rx="${S.theme==='magazine'?3:8}" fill="${active?color:palettes[S.theme][8]}"/><text fill="${active?'white':palettes[S.theme][6]}" font-size="${compact?14:12}" font-weight="700" text-anchor="middle" y="4">${esc(label)}</text></g></g>`);
        }
      }
      const mark=many?g.length:no;
      const paid=L?.cost&&moneyAt(p.id);
      return `<g transform="translate(${x} ${y})${symbolY(compact)}" data-place="${esc(p.id)}" ${(live||onPick)?`tabindex="0" role="button" aria-label="${esc(title)}" ${act(choose)}`:''}>
        ${pinShape(mark,p.icon,color,active,scale,many)}
        ${!compact&&!many&&no&&S.theme!=='objects'?`<g transform="scale(${scale}) translate(14 -32)" color="${color}"><circle r="9" fill="#fffcf6" stroke="${color}"/><g transform="translate(-6 -6)">${icon(visited(n)?'check':p.icon,12)}</g></g>`:''}</g>
        ${paid?`<g transform="translate(${x} ${y}) scale(${scale}) translate(0 -49)" role="button" tabindex="0" aria-label="${esc(name(p.id)+' '+yen(paid))}" ${act(()=>go('ledger',{id:expenseId(p.id)}))}><rect x="-31" y="-11" width="62" height="22" rx="9" fill="#683911"/><text text-anchor="middle" y="4" fill="white" font-size="12">${yen(paid)}</text></g>`:''}`;
    };
    const pins=clusters.map(renderMark);
    const view=compact?'0 0 384 190':viewBox(m);
    const blank=!targets.length&&!position&&!near&&!m.picking;
    const bg=blank?emptyMap(key,compact,ds.length===1?city(d):tripTitle()):town(key,wide?0:d,S.scenario==='offline',compact);
    const projection=compact?`transform="translate(0 ${wide?-6:7}) scale(1 ${compactY})"`:'';
    return `<svg xmlns="http://www.w3.org/2000/svg" width="100%" height="100%" class="geo-map" role="${live||onPick?'group':'img'}" aria-label="${esc(t('旅行路线示意图','旅程の概略図'))}" viewBox="${view}" preserveAspectRatio="xMidYMid meet"><g ${projection}>${bg}${routes.join('')}${pins.reverse().join('')}${captions.reverse().join('')}</g></svg>`;
  }
  T.routeMap=routeMap;
  const viewBox=m=>{const z=m.zoom||1;return [(m.x??192)-192/z,(m.y??170)-170/z,384/z,340/z].join(' ')};
  const legend=()=>`<div class="geo-legend"><i></i>${t('路径','経路')}<i></i>${t('示意','概略')}</div>`;
  const clamp=(v,min,max)=>Math.min(max,Math.max(min,v));
  function moveMap(m,x,y,z){
    m.zoom=clamp(z,.52,4);m.x=clamp(x,-60,450);m.y=clamp(y,-60,400);
  }
  function gesture(root,m,{pin,area,panel}={}){
    const svg=root.querySelector('.geo-map');
    if(!svg)return;
    // SVG meet changes the scale when the panel opens. Keep each touch box at least 44 CSS px.
    if(panel&&svg.clientHeight){
      const boost=Math.min(1.43,1/Math.min(1,svg.clientHeight/340,svg.clientWidth/384));
      for(const el of svg.querySelectorAll('[data-place],[data-geo-caption]')){
        el.setAttribute('transform',el.getAttribute('transform')+' scale('+boost+')');
      }
    }
    if(svg.clientHeight)for(const hit of svg.querySelectorAll('.geo-hit')){
      const size=Math.max(48,44/hit.getScreenCTM().a);
      hit.setAttribute('width',size);hit.setAttribute('height',size);
      hit.setAttribute('x',-size/2);hit.setAttribute('y',-18-size/2);
    }
    const local=e=>new DOMPoint(e.clientX,e.clientY).matrixTransform(svg.getScreenCTM().inverse());
    let drag,timer;
    svg.onpointerdown=e=>{
      if(e.button!==0)return;
      const a=local(e);
      drag={u:e.clientX,v:e.clientY,x:m.x,y:m.y,scale:svg.getScreenCTM().a};
      if(pin&&!e.target.closest('[data-act]'))timer=setTimeout(()=>{drag=null;pin(a.x,a.y)},550);
    };
    svg.onpointermove=e=>{
      if(!drag||!e.buttons)return;
      const dx=e.clientX-drag.u,dy=e.clientY-drag.v;
      if(Math.hypot(dx,dy)<5&&!drag.moved)return;
      clearTimeout(timer);
      drag.moved=true;svg.setPointerCapture(e.pointerId);
      moveMap(m,drag.x-dx/drag.scale,drag.y-dy/drag.scale,m.zoom);
      svg.setAttribute('viewBox',viewBox(m));
    };
    svg.onpointercancel=svg.onpointerup=e=>{
      clearTimeout(timer);
      if(drag?.moved){m.shifted=true;render()}
      else if(drag&&m.picking){const p=local(e);moveMap(m,p.x,p.y,m.zoom);render()}
      drag=null;
    };
    svg.onpointerleave=()=>{if(!drag?.moved){clearTimeout(timer);drag=null}};
    svg.onkeydown=e=>{
      if(['Enter',' '].includes(e.key)){e.preventDefault();e.target.closest('[data-act]')?.dispatchEvent(new MouseEvent('click',{bubbles:true}))}
    };
    if(!panel)return;
    const grip=root.querySelector('.geo-grip'),drawer=root.querySelector('.geo-drawer'),scroll=root.querySelector('.geo-scroll');
    scroll.scrollTop=m.scroll||0;
    if(m.follow){
      const item=Array.from(scroll.querySelectorAll('[data-geo-row]')).find(r=>r.dataset.geoRow===m.follow);
      if(item)scroll.scrollTop+=item.getBoundingClientRect().top-scroll.getBoundingClientRect().top;
      m.scroll=scroll.scrollTop;m.follow=null;
    }
    scroll.onscroll=()=>{m.scroll=scroll.scrollTop};
    const height=drawer.parentElement.clientHeight;
    let start;
    grip.onpointerdown=e=>{start=e.clientY;grip.setPointerCapture(e.pointerId)};
    grip.onpointermove=e=>{
      if(start==null)return;
      drawer.style.height=clamp(m.height+(start-e.clientY)*100/height,12,100)+'%';
    };
    grip.onpointerup=e=>{
      const diff=start-e.clientY;start=null;
      if(Math.abs(diff)<5){drawer.style.height=m.height+'%';return}
      const h=m.height+diff*100/height;
      if(m.selected&&h>63){goPlace(m.selected);return}
      change(m,{height:h<24?13:h>62?100:40});
    };
  }
  const controls=(m,extra='')=>`<div class="geo-tools">${extra}${mini('plus',t('放大','拡大'),()=>change(m,{zoom:Math.min(4,m.zoom*1.35)}))}${mini('minus',t('缩小','縮小'),()=>change(m,{zoom:Math.max(.52,m.zoom/1.35)}))}</div>`;
  function locate(fn){
    if(S.scenario==='denied')return sheet(t('定位未授权','位置情報がオフです'),card(row(t('选择其他地点','他の地点を選択'),'',()=>centerPicker(fn),'pin')+row(t('允许本次使用','今回のみ許可'),'',()=>{S.scenario='normal';close();fn(123,108,'me')},'locate')));
    close();fn(123,108,'me');
  }
  function centerMarker(m,place,zoom){
    const [x,y]=point(place);
    moveMap(m,x,y+27/zoom,zoom);
  }
  function focusPlace(m,id,n,day){
    if(day&&n)S.day=m.day=day;
    S.params.focus=id;S.params.node=n?.id;S.params.day=S.day;
    if(located(at(id)))centerMarker(m,n?.placeId===id&&n.plPosition||at(id),Math.max(1.45,m.zoom));
    if(m.days.length>1&&m.zoom<1.5)m.zoom=1.6;
    change(m,{selected:id,follow:n?.id||id,node:n?.id,height:52,shifted:false});
  }
  function chooseDay(m,d){
    const ds=Array.isArray(d)?d:[d];
    if(ds.length===1)S.day=ds[0];else if(!ds.includes(S.day))S.day=ds[0];
    S.params.focus='';S.params.node='';S.params.day=S.day;m.near=null;
    change(m,{days:ds,day:S.day,height:36,x:192,y:170,zoom:1,panel:'plan',selected:'',node:'',scroll:0,shifted:false});
  }
  const dayBar=m=>strip(chip(t('全程','全日程'),m.days.length===tripDays().length,()=>chooseDay(m,tripDays()))+
    tripDays().map(d=>`<span data-geo-day="${d}" style="--geo-day:${colors[(d-1)%colors.length]}">${chip('D'+d+(m.days.length===1&&d===S.day?' '+city(d):''),m.days.includes(d),()=>chooseDay(m,d))}</span>`).join(''));
  function layers(m){
    const names={nodes:t('行程地点','予定の地点'),route:t('路线','経路'),hotel:t('住宿','宿泊'),transit:t('机场与车站','空港・駅'),unplanned:t('未安排收藏','未定の保存先'),skipped:t('已跳过','スキップ済み'),visited:t('到访标记','訪問マーク'),onlyVisited:t('仅已到访','訪問済みのみ'),cost:t('消费金额','支出額')};
    const l=m.layers;
    sheet(t('地图图层','レイヤー'),wrap(chip(t('全部日期','全日程'),m.days.length===tripDays().length,()=>{close();chooseDay(m,tripDays())})+tripDays().map(d=>check('D'+d,'day'+d,m.days.includes(d))).join(''))+
      card('<div class="geo-checkgrid">'+Object.entries(names).map(([k,v])=>check(v,k,l[k])).join('')+'</div>')+
      select(t('收藏分组','保存グループ'),'layerGroup',groupOptions(false),filterFor(false).group)+legend()+
      row(t('消费地图','支出マップ'),'',()=>go('costMap'),'wallet'),primary(t('应用','適用'),()=>{
        const next=tripDays().filter(d=>checked('day'+d));
        if(!next.length)return toast(t('请至少选择一天','日付を選んでください'));
        Object.keys(names).forEach(k=>l[k]=checked(k));
        filterFor(false).group=val('layerGroup');
        close();if(next.join()!==m.days.join())chooseDay(m,next);else render();
      }));
  }
  const heading=(s,a='')=>`<div class="geo-between"><strong>${esc(s)}</strong>${a}</div>`;
  const shortcut=(ic,title,fn)=>`<button class="geo-shortcut" ${act(fn)}>${icon(ic,19)}<span>${esc(title)}</span></button>`;
  function preview(id,m){
    const n=days(S.day).find(n=>n.id===m.node),lib=m.lib;
    const stay=placeOrders(id).find(o=>o.type==='stay'&&o.status!=='cancel');
    return `<div class="geo-preview">
      <div class="geo-between"><button class="geo-target" ${act(()=>goPlace(id,lib))}>${thumb(id)}
        <span><strong>${esc(name(id))}</strong>${rating(id)}${badge(id)}${!located(at(id))?ticket(t('未定位','位置未設定')):''}</span>${icon('right',16)}</button>${heart(id,lib)}</div>
      <div class="geo-toolsrow">${shortcut('locate',t('导航','ナビ'),()=>go('external',{id,mode:'now',googleOnly:true}))}
      ${shortcut('search',t('搜附近','周辺検索'),()=>openNear(id,lib))}
      ${shortcut('plus',t('加入行程','予定に追加'),()=>insert(id))}
      ${n?shortcut('clock',t('改安排','予定編集'),()=>go('node',{node:n.id})):shortcut('eye',t('详情','詳細'),()=>goPlace(id,lib))}</div>
      ${stay?row(t('住宿详情','宿泊詳細'),'',()=>go('booking',{id:stay.id}),'hotel'):''}
      ${!located(at(id))?link(t('补充位置','位置を設定'),()=>picker({id}),'pin'):''}</div>`;
  }
  const legTimes={'hotel/sapporo':8,'canal/cake':6,'cake/sushi':5,'otaru/canal':12,'canal/lawson':4,'lawson/cake':5,'otaru/cake':19,'canal/sushi':10,'canal/glass':7,'glass/cake':4,'otaru/glass':13,'glass/music':6,'music/cake':2,'music/sushi':6,'otaru/music':17,'glass/sushi':9,'otaru/sushi':11,'lawson/sushi':8,'canal/music':8,'lawson/otaru':10,'canal/seven':9,'canal/coffee':7,'canal/mart':6,'canal/drug':6,'canal/bowl':7,'canal/parking':4,'canal/wc':3};
  const walk=(a,b)=>!a||!b?null:a===b?0:legTimes[a+'/'+b]??legTimes[b+'/'+a]??null;
  // The plan module owns schedule projection, including reservation times, buffers and stay endpoints.
  const refreshSchedule=()=>T.planAnchors();
  function moveNode(d,i,j,m){
    const a=days(d),n=a[i];
    if(fixed(n)||j<0||j>=a.length||j===i)return;
    if(a[j].anchor)return toast(t('住宿起终点不可移动','宿泊の発着地点は移動できません'));
    a.forEach((v,k)=>v.legFrom=a[k-1]?.id||null);
    a.splice(i,1);a.splice(j,0,n);refreshSchedule();m.follow=n.id;render();
  }
  function rideRow(m,n,day,no){
    const leg=orders().find(o=>o.id===n.booking)?.legs?.[n.segment??0];
    const endpoint=(id,label,time,action)=>{
      const open=()=>at(id)?focusPlace(m,id,n,day):go('node',{node:n.id});
      return `<button ${act(open)}><strong>${esc(name(id)||label||'—')}</strong><small>${esc(time)} · ${action}</small>${badge(id)}</button>`;
    };
    return `<div class="geo-ride"><b class="geo-no">${no}</b>
      ${endpoint(n.placeId,leg?.from,n.time,t('出发','出発'))}${icon('arrow',16)}
      ${endpoint(n.arrivalPlaceId,leg?.to,n.arrivalTime,t('抵达','到着'))}</div>`;
  }
  function timeline(m){
    return m.days.map(d=>heading(dayLabel(d)+' · '+dayDate(d).slice(5),link(t('行程','旅程'),()=>{S.day=d;go('plan',{day:d})},'list'))+
      (S.scenario==='empty'||!days(d).length?empty(t('尚未安排','予定はまだありません'),btn(t('添加地点','地点を追加'),()=>{S.day=d;S.scenario='normal';go('search')},'btn','plus')):
      days(d).map((n,i)=>{
        const p=n.plPosition||at(n.placeId);
        const move=()=>sheet(t('调整顺序','並べ替え'),card(days(d).map((other,j)=>row((j+1)+' · '+(name(other.placeId)||other.title),i===j?t('当前位置','現在の順序'):'',()=>{close();moveNode(d,i,j,m)},i===j?'check':'swap')).join('')));
        const origin=onwardId(days(d)[i-1]);
        return `${i&&p&&origin!==n.placeId?`<button class="geo-leg" ${act(()=>{S.day=d;go('leg',{node:n.id})})}>${icon(({mixed:'route',taxi:'car'})[n.mode]||n.mode||'walk',15)} ${modeName(n.mode)} · ${minutes(n.travel)} ${icon('right',13)}</button>`:''}
          <div class="geo-stop ${m.node===n.id?'geo-active':''}" style="--geo-day:${colors[(d-1)%colors.length]}" data-geo-row="${esc(n.id)}" data-geo-idx="${i}" data-geo-date="${d}">
          ${hasArrival(n)?rideRow(m,n,d,i+1):`<button class="geo-target" ${act(()=>p?focusPlace(m,n.placeId,n,d):go('node',{node:n.id}))}>
            <b class="geo-no">${i+1}</b><span><strong>${esc(p?.[S.lang]||n.title||t('自由安排','自由時間'))}</strong>
            <small>${esc(n.time||'—')} · ${minutes(n.minutes)} ${n.locked?icon('lock',13):''}${n.status==='skipped'?t('跳过','スキップ'):visited(n)?t('已到访','訪問済み'):''}</small>${badge(n.placeId)}${p&&!located(p)?ticket(t('未定位','位置未設定')):''}</span></button>`}
            ${mini('edit',t('改当天安排','予定を編集'),()=>{S.day=d;go('node',{node:n.id})})}
            ${!fixed(n)?`<button class="geo-mini geo-reorder" aria-label="${t('调整顺序','並べ替え')}" ${act(move)}>${icon('drag',19)}</button>`:''}</div>`;
      }).join(''))).join('');
  }
  function dragRows(root,m){
    root.querySelectorAll('.geo-reorder').forEach(el=>{
      const item=el.closest('.geo-stop');
      let y,over;
      el.onpointerdown=e=>{el.setPointerCapture(e.pointerId);y=e.clientY};
      el.onpointermove=e=>{
        if(y==null||Math.abs(y-e.clientY)<6)return;
        over?.classList.remove('geo-over');
        over=document.elementFromPoint(e.clientX,e.clientY)?.closest('.geo-stop');
        if(over?.dataset.geoDate===item.dataset.geoDate)over.classList.add('geo-over');else over=null;
      };
      el.onpointerup=el.onpointercancel=()=>{y=null;if(over){over.classList.remove('geo-over');moveNode(+item.dataset.geoDate,+item.dataset.geoIdx,+over.dataset.geoIdx,m);over=null}};
    });
  }
  function hotel(){
    const date=dayDate(S.day);
    const stays=orders().filter(o=>o.type==='stay'&&o.status!=='cancel'&&o.date<=date&&o.end>=date);
    const items=stays.map(o=>{
      const action=o.end===date?t('取行李','荷物を受取'):o.date===date?t('入住','チェックイン'):t('返回','戻る');
      return row(T.bookTitle(o),action,()=>o.place&&at(o.place)?go('external',{id:o.place,mode:'now',order:true}):go('booking',{id:o.id}),'hotel',o.address);
    }).join('');
    sheet(t('回酒店','宿泊先へ'),card((items||row(t('当天没有住宿预订','この日の宿泊予約はありません'),'',null,'hotel'))+
      row(t('查看住宿预订','宿泊予約を見る'),'',()=>go('bookings'),'ticket')));
  }
  function mapPage(){
    const z=data(),m=z.map,p=S.params;
    T.planSummary(S.day);
    if(m.trip!==S.trip||m.days.some(d=>!tripDays().includes(d))){
      Object.assign(m,{trip:S.trip,days:[S.day],day:S.day,x:192,y:170,zoom:1,height:36,scroll:0,panel:'plan',selected:'',node:'',near:null,position:null,shifted:false});
    }
    if(!p.plOpened){
      p.plOpened=true;
      if(tripDays().includes(+p.day))S.day=+p.day;
      if(p.all||p.day==='all')Object.assign(m,{days:tripDays(),day:S.day,x:192,y:170,zoom:1,selected:'',node:'',height:36,panel:'plan'});
      else if(p.day)Object.assign(m,{days:[S.day],day:S.day,x:192,y:170,zoom:1,selected:'',node:'',height:36,panel:'plan'});
      if(p.panel)Object.assign(m,{panel:p.panel,selected:'',height:42,scroll:0});
      const id=p.focus||p.id;
      if(id&&at(id)){
        if(located(at(id)))centerMarker(m,at(id),1.45);
        Object.assign(m,{selected:id,node:p.node||days(S.day).find(n=>n.placeId===id)?.id,height:52});
      }
    }
    if(m.day!==S.day)Object.assign(m,{days:[S.day],day:S.day,scroll:0,selected:p.focus||'',node:p.node||''});
    const favorites=filtered(false);
    const nearby=m.panel==='near',saving=m.panel==='favorites';
    const near=m.near??=nearState(defaultCenter());
    const results=nearby?nearResults(near):[];
    const extras=nearby?results:saving?favorites:m.layers.unplanned?favorites.filter(id=>!refs(id).length):[];
    const switchPanel=key=>{
      if(key==='near'){const id=located(at(m.selected))?m.selected:defaultCenter();m.near=nearState(id);moveMap(m,m.near.x,m.near.y,1.3)}
      change(m,{panel:key,selected:'',node:'',height:42,scroll:0,shifted:false});
    };
    const adjust=()=>{if(m.height>80)change(m,{height:36});else if(m.selected&&m.height>=45)goPlace(m.selected);else change(m,{height:m.height<22?36:100})};
    const tabs={plan:t('行程','旅程'),favorites:t('收藏','保存'),near:t('附近','周辺')};
    const drawer=`<div class="geo-drawer" style="height:${m.height}%">
      <button class="geo-grip" aria-label="${t('展开或收起面板','パネルの開閉')}" ${act(adjust)}><i></i></button>
      <div class="geo-tabs">${Object.entries(tabs).map(([key,v])=>`<button aria-pressed="${key===m.panel}" ${act(()=>switchPanel(key))}>${v}</button>`).join('')}
      ${m.selected?mini('close',t('取消选择','選択を解除'),()=>{p.focus='';p.node='';change(m,{selected:'',node:'',height:36})}):mini('list',t('展开列表','一覧を開く'),adjust)}</div>
      ${m.selected&&m.height>20?preview(m.selected,m):''}
      <div class="geo-scroll">${saving?heading(t('旅行收藏','保存した地点'),wrap(mini('filter',t('筛选','絞り込み'),()=>filters(false))+link(t('全部','一覧'),()=>go('favorites'))))+favorites.map(id=>resultRow(id,()=>focusPlace(m,id),false)).join(''):
        nearby?heading(centerName(near),link(t('范围与筛选','範囲・絞り込み'),()=>go('nearby',{state:near}),'filter'))+resultList(near,results,id=>focusPlace(m,id)):
        timeline(m)}</div></div>`;
    return {title:tripTitle(),tab:'map',body:`<div class="geo-shell">
      <div class="geo-bar"><button class="geo-query" ${act(()=>go('search'))}>${icon('search',19)}${t('搜索地点、地址或链接','スポット・住所・リンク')}</button>
        ${mini('pin',t('落针','ピンを置く'),()=>picker({x:m.x,y:m.y}))}${mini('hotel',t('回酒店','宿泊先へ'),hotel)}</div>
      ${dayBar(m)}${notice()}
      <div class="geo-stage ${m.height===100?'geo-expanded':''}"><div class="geo-canvas" style="--geo-land:${palettes[S.theme][0]}">
        ${routeMap({model:m,focus:m.selected,near:nearby?near:null,position:m.position,extra:extras})}
        ${controls(m,mini('layers',t('图层','レイヤー'),()=>layers(m))+mini('locate',t('我的位置','現在地'),()=>locate((x,y)=>{moveMap(m,x,y,2);change(m,{position:[x,y]})})))}
        ${m.shifted?`<div class="geo-area">${btn(t('搜索此区域','このエリアを検索'),()=>go('nearby',{x:m.x,y:m.y}),'btn','search')}</div>`:''}
        ${m.zoom!==1||m.shifted?`<div class="geo-recenter">${mini('compass',m.selected?t('返回选中地点','選択地点へ'):t('显示全图','全体表示'),()=>{
          if(located(at(m.selected)))centerMarker(m,at(m.selected),1.45);else moveMap(m,192,170,1);change(m,{shifted:false})})}</div>`:''}
        <span class="geo-credit">${t('余量 · 示意图','余量 · 概略図')}</span>
      </div>${drawer}</div></div>`,mount(root){
        const current=root.querySelector('[data-geo-day="'+S.day+'"]');
        if(current)current.parentElement.scrollLeft=Math.max(0,current.offsetLeft-current.parentElement.offsetLeft-186);
        gesture(root,m,{panel:true,pin:(x,y)=>pinActions(x,y)});dragRows(root,m);
      }};
  }
  page('map',mapPage);

  function pinActions(x,y,lib=false){
    sheet(t('地图落针','地図にピンを置く'),card(row(pinLabel(x,y),'',null,'pin')+
      row(t('保存这个位置','この場所を保存'),'',()=>editPlace(null,{x,y,lib}),'plus')+
      row(t('搜索此区域','このエリアを検索'),'',()=>go('nearby',{x,y,lib}),'search')+
      row(t('微调位置','位置を調整'),'',()=>picker({x,y,lib}),'map')));
  }
  function picker(params={}){go('placesPin',params)}
  page('placesPin',()=>{
    const p=S.params,id=p.id;
    const [x,y]=located(at(id))?pos(id):[p.x??150,p.y??82];
    const m=p.camera??={x,y,zoom:1.8,picking:true};
    const pinned=p.ll&&coords(p.ll);
    const coordinate=pinned?[+pinned[1]+(y-m.y)*.000036,+pinned[2]+(m.x-x)*.000049].map(n=>n.toFixed(5)).join(', '):pinLL(m.x,m.y);
    return {title:t('地图选点','位置を指定'),body:`<div class="geo-pinmap">${routeMap({model:m,only:true})}${controls(m,mini('locate',t('我的位置','現在地'),()=>locate((x,y)=>change(m,{x,y}))))}<span class="geo-cross">${icon('pin',36)}</span></div>`+
      heading(coordinate||t('地图落针','地図上のピン'),link(t('搜附近','周辺検索'),()=>go('nearby',{x:m.x,y:m.y,lib:p.lib}),'search')),
      foot:primary(id?t('设为地点位置','位置を更新'):t('使用这个位置','この位置を使う'),()=>{
        if(!id)return editPlace(null,{x:m.x,y:m.y,lib:p.lib,ll:coordinate});
        ask(t('更新位置？','位置を変更？'),t('将更新地点和未来接驳，保留历史记录和订单地址。','地点と今後の移動を更新します。履歴と予約の住所は保持します。'),t('更新','変更'),()=>{relocate(id,m.x,m.y,info(id).address);back()});
      },'pin'),mount:root=>gesture(root,m)};
  });
  function centerPicker(fn){
    const m=data().map;
    sheet(t('搜索中心','検索の中心'),card(
      row(t('我的位置','現在地'),'',()=>locate(fn),'locate')+
      row(t('当前地图区域','地図の中心'),pinLabel(m.x,m.y),()=>{close();fn(m.x,m.y,'area')},'map')+
      row(t('在地图落针','地図にピンを置く'),'',()=>picker({x:m.x,y:m.y}),'pin'))+
      [ [t('当天行程','当日の予定'),unique(days(S.day).flatMap(endpointIds))], [t('住宿与车站','宿泊先・駅'),localIds().filter(id=>['hotel','station','airport'].includes(info(id).k))], [t('收藏','保存済み'),unique([...data().favorites,...libraryIds()])],[t('其他地点','その他の地点'),localIds().filter(id=>!refs(id).length&&!isSaved(id,false)&&!isSaved(id,true))] ].map(([label,ids])=>section(label,card(ids.filter(id=>located(at(id))).map(id=>row(name(id),'',()=>{close();fn(...pos(id),id)},at(id).icon)).join('')))).join(''));
  }
  const defaultCenter=()=>sample()&&S.day===3?'canal':days(S.day).find(n=>located(at(n.placeId)))?.placeId;
  const localIds=()=>list().filter(id=>sample()||info(id).city===city()||isSaved(id,false)||refs(id).length);
  const nearState=(id,x,y)=>{const a=located(at(id))?pos(id):[x??150,y??82];return {center:at(id)?id:'area',x:a[0],y:a[1],r:500,q:'',k:'',sort:'dist',filter:'all',time:'10:30',day:S.day,map:{zoom:1.13,x:a[0],y:a[1]}}};
  const centerName=n=>n.center==='me'?t('我的位置','現在地'):n.center==='area'?t('地图区域','地図の中心'):name(n.center);
  const distance=(n,id)=>Math.round(Math.hypot(n.x-pos(id)[0],n.y-pos(id)[1])*4);
  const savedIds=()=>unique([...libraryIds(),...T.tripPlaceIds()]);
  const matches=(id,q,lib=false)=>{
    const d=info(id),p=at(id);
    const txt=[p.zh,p.ja,d.address,d.city,prefFor(id,lib).tags,...(kinds[d.k]||[]),...getGroups(id,lib).flatMap(g=>groups[g]||[g]),id].join(' ').toLowerCase();
    return q.toLowerCase().replace(/雨天景点/g,'雨天 景点').split(/\s+/).every(w=>txt.includes(w));
  };
  const restDay=(rest,weekday)=>!!rest&&['日一二三四五六'[weekday],'日月火水木金土'[weekday]].some(s=>rest.replace(/曜日/g,'').replace(/星期天|周天/g,'日').includes(s));
  const openAt=(d,time,day)=>{
    if(['unknown','delisted','move'].includes(d.status))return null;
    if(['temp','closed'].includes(d.status))return false;
    const date=day?dayDate(day):'2027-02-10';
    if(d.status==='future')return date<'2027-03-01'?false:null;
    if(restDay(d.rest,new Date(date+'T00:00:00Z').getUTCDay()))return false;
    const match=d.hours?.match(/(\d{1,2}:\d\d).+?(\d{1,2}:\d\d)/);
    if(!match||time==null||time==='')return null;
    const start=min(match[1].padStart(5,'0')),end=min(match[2].padStart(5,'0'));
    const now=typeof time==='number'?time:min(time.padStart(5,'0'));
    return end<start?now>=start||now<end:now>=start&&now<end;
  };
  T.placeHours=(id,day,hhmm)=>{
    if(!at(id))return null;
    const d=S.placesData?.details[id]||{hours:defaults[id]?.[2]};
    return openAt(d,hhmm,day);
  };
  const opening=(id,time='09:41')=>{
    const d=info(id),v=openAt(d,time);
    return offline()||v==null?t('营业未知','営業不明'):v?t('营业中','営業中'):t('未营业','営業時間外');
  };
  function nearResults(n){
    if(S.scenario==='empty')return [];
    return (at(n.center)?list():localIds()).filter(id=>{
      const p=at(id),d=info(id);
      if(!located(p)||id===n.center||offline()&&!savedIds().includes(id))return false;
      if(at(n.center)&&info(n.center).city!==d.city)return false;
      if(n.q?Math.max(Math.abs(n.x-pos(id)[0]),Math.abs(n.y-pos(id)[1]))*4>n.r:distance(n,id)>n.r)return false;
      if(n.k&&n.k!==d.k||n.q&&!matches(id,n.q,n.lib)||n.open&&(offline()||!openAt(d,'09:41')))return false;
      return n.filter==='all'||(isSaved(id,n.lib)&&(n.filter==='saved'||n.filter==='free'&&!refs(id).length||getGroups(id,n.lib).includes(n.filter)));
    }).sort((a,b)=>n.sort==='dist'?distance(n,a)-distance(n,b):info(b).count-info(a).count);
  }
  function resultRow(id,choose,lib=false,n=null){
    const d=info(id),walkM=n&&walk(n.center,id);
    const time=n&&openAt(d,n.time,n.day);
    return `<div class="geo-result" data-geo-row="${esc(id)}"><div class="geo-between"><button class="geo-target" ${act(choose)}>
      ${thumb(id)}<span><strong>${esc(name(id))}</strong>${rating(id)}${badge(id)}
      <small>${esc(typ(d.k))} · ${opening(id)} ${esc(d.hours)}</small></span></button>${heart(id,lib)}</div>
      ${n?`<div class="geo-metrics">${t('直线','直線')} ${distance(n,id)} m · ${t('步行','徒歩')} ${minutes(walkM)}<br>D${n.day} ${esc(n.time)} · ${time==null?t('未知','不明'):time?t('预计营业','営業予定'):t('预计休息','休業予定')} ${t('（周表参考）','（通常の曜日）')}</div>
      ${wrap(link(t('路线','経路'),()=>go('external',{id,from:at(n.center)?n.center:null,mode:'route',googleOnly:true}),'route')+
        link(t('地图','地図'),()=>{n.selected=id;moveMap(n.map,...pos(id),1.8);render(0)},'pin')+
        link(t('加入行程','予定に追加'),()=>insert(id,{day:n.day,center:n.center}),'plus'))}`:''}</div>`;
  }
  const resultList=(n,ids,choose)=>ids.length?ids.map(id=>resultRow(id,()=>choose(id),n.lib,n)).join(''):empty(t('范围内暂无匹配地点','条件に合う地点がありません'),btn(t('扩大范围','範囲を広げる'),()=>{S.scenario='normal';Object.assign(n,{q:'',k:'',open:false,filter:'all',r:1000});moveMap(n.map,n.x,n.y,.62);render()}));
  function nearFilters(n){
    sheet(t('范围与筛选','範囲と条件'),field(t('自定范围（米）','範囲（m）'),'geo-range',n.r,'number')+
      select(t('来源','対象'),'scope',{all:t('全部地点','すべて'),saved:t('已收藏','保存済み'),free:t('尚未安排','未定'),...groupOptions(n.lib,false)},n.filter)+
      select(t('排序','並べ替え'),'sort',{dist:t('距离','距離'),popular:t('热度','人気')},n.sort)+
      select(t('目标日期','予定日'),'day',dateOptions(),n.day)+field(t('预计到访时间','訪問予定時刻'),'geo-time',n.time,'time')+
      check(t('仅显示当前营业中','現在営業中のみ'),'open',n.open),primary(t('查看结果','結果を見る'),()=>{
        const r=Number(val('range'));
        if(r<1||r>50000||!val('time'))return toast(t('请填写 1–50,000 米和时刻','1〜50,000 m と時刻を入力してください'));
        Object.assign(n,{r,filter:val('scope'),day:+val('day'),sort:val('sort'),time:val('time'),open:checked('open')});
        moveMap(n.map,n.x,n.y,580/r);close();render();
      }));
  }
  function query(label,v,fn,id='q'){
    return `<div class="geo-input"><input type="search" aria-label="${esc(label)}" id="geo-${id}" placeholder="${esc(label)}" value="${esc(v)}">${mini('search',t('搜索','検索'),()=>fn(val(id)))}</div>`;
  }
  function bindQuery(root,fn){
    const input=root.querySelector('#geo-q');
    input.onkeydown=e=>{if(e.key==='Enter'&&!e.isComposing)fn(input.value.trim())};
  }
  page('nearby',()=>{
    data();
    const p=S.params,n=p.state??=nearState(p.x!=null?null:p.id||defaultCenter(),p.x,p.y),m=n.map;
    n.lib=p.lib||false;
    const recenter=(x,y,id)=>{moveMap(m,x,y,580/n.r);m.shifted=false;change(n,{center:id,x,y,selected:''})};
    const search=q=>change(n,{q,k:'',selected:''});
    const results=nearResults(n);
    return {title:t('搜附近','周辺検索'),actions:mini('filter',t('筛选','絞り込み'),()=>nearFilters(n)),
      body:notice()+heading(centerName(n)+' · '+n.r+' m',link(t('更换中心','中心を変更'),()=>centerPicker(recenter),'swap'))+
      `<div class="geo-nearmap">${routeMap({model:m,near:n,only:true,extra:[n.center,...results],focus:n.selected||n.center,onPick:id=>goPlace(id,n.lib)})}
      ${controls(m)}${m.shifted?`<div class="geo-area">${primary(t('搜索此区域','このエリアを検索'),()=>recenter(m.x,m.y,'area'))}</div>`:''}</div>`+
      strip([300,500,1000].map(r=>chip(r===1000?'1 km':r+' m',n.r===r,()=>{n.r=r;recenter(n.x,n.y,n.center)})).join('')+chip(t('自定','指定'),![300,500,1000].includes(n.r),()=>nearFilters(n)))+
      query(t('在附近搜索','周辺のキーワード'),n.q,search)+
      strip(Object.keys(kinds).slice(0,10).map(k=>chip(typ(k),k===n.k,()=>change(n,{k:n.k===k?'':k,q:'',selected:''}))).join(''))+
      wrap(chip(t('营业中','営業中'),n.open,()=>change(n,{open:!n.open}))+chip(n.sort==='dist'?t('距离优先','距離順'):t('热度优先','人気順'),true,()=>change(n,{sort:n.sort==='dist'?'popular':'dist'}))+link(t('筛选','絞り込み')+' · '+results.length,()=>nearFilters(n),'filter'))+
      (n.q?ticket(t('关键词 · 矩形范围','キーワード · 矩形範囲')):'')+resultList(n,results,id=>go('place',{id,lib:n.lib,center:n.center,day:n.day})),
      mount:root=>{gesture(root,m,{pin:(x,y)=>recenter(x,y,'area')});bindQuery(root,search)}};
  });
  function insert(id,params={}){
    const p=S.params,day=+(params.day||(tripDays().includes(+p.day)?p.day:S.day));
    T.planSummary(day);
    const arr=days(day);
    const center=params.center||p.center||(sample()&&day===3?'canal':'');
    const after=p.after?arr.findIndex(n=>n.id===p.after):arr.findIndex(n=>onwardId(n)===center);
    const before=arr.findIndex(n=>n.id===p.before);
    const requested=before>=0?before:after>=0?after+1:insertionEnd(arr);
    go('placesInsert',{id,day,index:clamp(requested,insertionStart(arr),insertionEnd(arr))});
  }
  const insertionStart=arr=>arr[0]?.anchor==='start'?1:0;
  const insertionEnd=arr=>arr.length-(arr.at(-1)?.anchor==='end'?1:0);
  function addStop(id,day,i,replace,stay){
    const arr=S.days[day],a=arr[i-1],b=arr[i+(replace?1:0)],d=prefFor(id),amount=d.cost*d.people;
    const n={id:addId(),placeId:id,time:'',minutes:stay??d.stay,cost:d.currency==='JPY'?amount:0,
      locked:false,status:'planned',mode:'walk',travel:a?walk(onwardId(a),id):0,legFrom:a?.id||null,legOrigin:onwardId(a),
      note:d.note,estimateCurrency:d.currency,estimateOriginal:amount};
    arr.splice(i,replace?1:0,n);
    if(b){b.mode='walk';b.travel=walk(id,b.placeId);b.legFrom=n.id;b.legOrigin=id;b.distance=null}
    return n;
  }
  function finishAdding(day,n){
    S.day=day;
    refreshSchedule();
    Object.assign(data().map,{trip:S.trip,day,days:[day],selected:n.placeId,node:n.id,follow:n.id,height:52,panel:'plan'});
    if(S.scenario==='empty')S.scenario='normal';
    T.replace('plan',{day,node:n.id,focus:n.placeId});
    toast(t('已更新当天路线','ルートを更新しました'));
  }
  const price=d=>d.currency==='JPY'?yen(d.cost*d.people):d.currency+' '+(d.cost*d.people).toLocaleString();
  function insertion(p){
    const d={...prefFor(p.id),...(p.stay!=null?{stay:p.stay}:{})},arr=days(p.day),i=p.index??insertionEnd(arr),a=arr[i-1],b=arr[i+(p.replace?1:0)];
    const from=onwardId(a),first=a?walk(from,p.id):0,last=b?walk(p.id,b.placeId):0;
    const old=a&&b?b.travel==null||p.replace&&arr[i].travel==null?null:b.travel+(p.replace?arr[i].travel:0):0;
    const delta=first!=null&&last!=null&&old!=null?first+last-old:null;
    const added=delta!=null?delta+d.stay-(p.replace?arr[i].minutes:0):null;
    const leave=a?.arrivalTime?min(a.arrivalTime):a?.time?min(a.time)+a.minutes:null;
    const time=leave!=null&&first!=null?leave+first:null;
    let eta=time==null?null:time+d.stay,impact='';
    for(let j=i+(p.replace?1:0);j<arr.length&&eta!=null;j++){
      const node=arr[j],travel=node===b?last:node.travel;
      if(travel==null)break;
      eta+=travel;
      if(node.locked&&node.time){
        const gap=min(node.time)-eta;
        impact=heading(name(node.placeId)+' · '+node.time,ticket(clock(eta)+' · '+(gap<0?t('晚 ','遅れ '):t('余 ','余裕 '))+minutes(Math.abs(gap)),gap<0));
        break;
      }
      eta+=node.minutes;
    }
    const text=id=>id?name(id):'—';
    const pick=()=>sheet(t('插入位置','挿入位置'),card([...arr,null].map((n,j)=>j<insertionStart(arr)||j>insertionEnd(arr)?'':row(text(onwardId(arr[j-1]))+' → '+text(n?.placeId),i===j?t('已选','選択中'):'',()=>{close();change(p,{index:j,replace:false})},i===j?'check':'plus')).join('')));
    const apply=()=>{
      if(p.replace)T.planSave?.('替换地点前','地点の置換前');
      finishAdding(p.day,addStop(p.id,p.day,i,p.replace,d.stay));
    };
    const canReplace=arr[i]&&!fixed(arr[i]);
    const note=!a&&!b?t('当天第一站','この日の最初の予定'):delta==null?t('路段待查','移動時間は未確認'):(delta>=0?t('额外步行 ','追加の徒歩 '):t('少走 ','徒歩を短縮 '))+minutes(Math.abs(delta));
    return {title:t('加入行程','予定に追加'),body:strip(tripDays().map(day=>chip(dayLabel(day),day===p.day,()=>change(p,{day,index:insertionEnd(days(day)),replace:false}))).join(''))+
      `<div class="geo-smallmap">${routeMap({day:p.day,compact:true,only:true,extra:[from,b?.placeId],focus:p.id,compare:[from,p.id,b?.placeId]})}</div>`+
      heading(name(p.id),badge(p.id))+card(row(t('插入位置','挿入位置'),text(from)+' → '+text(b?.placeId),pick,'route')+
      (canReplace?row(t('替换','置換')+' '+name(arr[i].placeId),p.replace?t('是','する'):t('否','しない'),()=>change(p,{replace:!p.replace}),'swap'):'')+
      row(t('原路段','変更前'),a&&b?minutes(old):'—',null,'walk')+
      row(t('经此处','変更後'),[a?minutes(first):'',b?minutes(last):''].filter(Boolean).join(' + ')||'—',null,'pin')+
      row(t('停留','滞在'),minutes(d.stay),()=>sheet(t('本次停留','今回の滞在'),field(t('分钟','分'),'geo-stop',d.stay,'number'),primary(t('应用','適用'),()=>{p.stay=Math.max(0,+val('stop'));close();render()})),'clock')+
      row(t('本站预计','この地点の予算'),price(d),null,'wallet'))+
      section(note,heading(t('总时间变化','所要時間の変化'),ticket(added==null?'—':(added>0?'+':'')+minutes(added)))+impact+
      (b?.id==='n-otaru'?ticket(t('原车票无法衔接','予約済みの列車に接続不可'),true):'')+
      (d.currency!=='JPY'?ticket(t('汇率待补，未计入日元合计','為替未設定・円の合計外')):'')),
      foot:primary(p.replace?t('确认替换','置き換える'):t('加入第 '+p.day+' 天',p.day+'日目に追加'),()=>p.replace?ask(t('替换此站？','この予定を置き換える？'),t('原安排将移出当天，收藏和账单保留。','元の予定をこの日から外します。保存先と明細は残ります。'),t('替换','置換'),apply):apply(),'plus')};
  }
  page('placesInsert',()=>{const p=S.params;p.id??='lawson';p.day??=S.day;T.planSummary(p.day);return insertion(p)});
  const groupKeys=lib=>data().groups[lib?'lib':'trip'];
  const groupsFor=lib=>[...Object.keys(groups),...groupKeys(lib)];
  const groupOptions=(lib,all=true)=>Object.fromEntries([...(all?[['',t('全部分组','すべてのグループ')]]:[]),...groupsFor(lib).map(k=>[k,lbl(k)])]);
  const prefFor=(id,lib=false)=>lib?info(id):{...info(id),...tripState().prefs[id]};
  const getGroups=(id,lib)=>lib?info(id).libGroups:prefFor(id).groups;
  const savePref=(id,values)=>{Object.assign(tripState().prefs[id]??={},values)};
  const filterFor=lib=>data().filters[lib?'lib':'trip'];
  const arranged=id=>refs(id).some(({n})=>!n.anchor&&n.status!=='skipped');
  const wasThere=id=>!!info(id).visits?.length||info(id).past==='visited'||refs(id).some(({n})=>visited(n));
  function filtered(lib){
    const f=filterFor(lib);
    const z=data();
    z.favorites=list().filter(id=>at(id).liked);
    const ids=lib?(f.source==='history'?savedIds():libraryIds()):z.favorites;
    return S.scenario==='empty'?[]:ids.filter(id=>{
      const d=prefFor(id,lib);
      return (!f.q||matches(id,f.q,lib))&&(!f.city||f.city===d.city)&&(!f.group||getGroups(id,lib).includes(f.group))&&(!f.k||f.k===d.k)&&(!f.priority||+f.priority===d.priority)&&
        (!f.status||({free:!arranged(id),placed:arranged(id),been:wasThere(id),missed:d.past==='missed'||refs(id).some(({n})=>n.status==='skipped'),love:d.loved})[f.status]);
    });
  }
  const priorities=()=>({1:t('有空再去','時間があれば'),2:t('想去','行きたい'),3:t('必去','必ず行く')});
  const typeOptions=()=>Object.fromEntries(Object.keys(kinds).map(k=>[k,typ(k)]));
  function filters(lib){
    const f=filterFor(lib),any=t('不限','指定なし'),cities=unique(savedIds().map(id=>info(id).city));
    sheet(t('筛选地点','絞り込み'),select(t('城市','都市'),'city',{'':any,...Object.fromEntries(cities.map(c=>[c,c]))},f.city)+
      select(t('类别','種類'),'k',{'':any,...typeOptions()},f.k)+select(t('分组','グループ'),'group',groupOptions(lib),f.group)+
      select(t('优先级','優先度'),'priority',{'':any,...priorities()},f.priority)+
      select(t('状态','状態'),'status',{'':any,free:t('待安排','未定'),placed:t('已安排','予定あり'),been:t('去过','訪問済み'),missed:t('没去成','行けなかった'),love:t('最喜欢','お気に入り')},f.status)+
      (lib?select(t('资料范围','対象'),'source',{saved:t('个人收藏','保存済み'),history:t('含历次旅行','過去の旅行を含む')},f.source):''),
      wrap(link(t('重置','リセット'),()=>{Object.keys(f).forEach(k=>delete f[k]);close();render()})+primary(t('应用','適用'),()=>{
        for(const k of ['city','k','group','priority','status',...(lib?['source']:[])])f[k]=val(k);
        close();render();
      })));
  }
  function assign(ids,lib){
    const keys=groupsFor(lib);
    sheet(t('编辑分组','グループ編集'),wrap(keys.map((k,i)=>check(lbl(k),'group'+i,ids.every(id=>getGroups(id,lib).includes(k)))).join(''))+
      field(t('新分组','新規グループ'),'geo-newGroup'),primary(t('保存','保存'),()=>{
        const add=val('newGroup'),items=keys.filter((_,i)=>checked('group'+i));
        if(add){if(!keys.includes(add))groupKeys(lib).push(add);items.push(add)}
        ids.forEach(id=>{saved(id,lib,true);if(lib)info(id).libGroups=unique(items);else savePref(id,{groups:unique(items)})});
        close();render();
      }));
  }
  function addBatch(ids){
    sheet(t('安排日期','日付を選ぶ'),ids.map((id,i)=>select(name(id),'date'+i,dateOptions(),S.day)).join(''),
      primary(t('加入行程','予定に追加'),()=>{
        const dates=ids.map((_,i)=>+val('date'+i));T.planSave?.('批量安排前','一括追加前');
        const nodes=ids.map((id,i)=>addStop(id,dates[i],insertionEnd(days(dates[i])),false));
        finishAdding(dates[0],nodes[0]);
      }));
  }
  function batchActions(ids,lib,p){
    if(!ids.length)return toast(t('请先选择地点','地点を選択してください'));
    sheet(t('已选 ','選択中 ')+ids.length,card(
      row(t('编辑分组','グループ編集'),'',()=>assign(ids,lib),'layers')+
      row(lib?t('带入旅行收藏','旅行に保存'):t('存入个人地点库','マイスポットに保存'),lib?tripTitle():'',()=>{ids.forEach(id=>saved(id,!lib,true));p.selected=null;close();if(lib)go('favorites');else render()},'heart')+
      row(t('分日安排','日別に追加'),'',()=>addBatch(ids),'calendar')+
      row(t('云端办理','クラウドに依頼'),'',()=>go('cloud',{kind:lib?'library':'favorites',ids:[...ids],text:ids.map(name).join('、')}),'cloud')+
      '<div class="is-danger">'+row(t('移出此列表','リストから外す'),'',()=>ask(t('移出所选地点？','選択した地点を外す？'),t('保留行程、其他收藏和消费。','予定、他の保存先と支出は保持します。'),t('移出','外す'),()=>{ids.forEach(id=>saved(id,lib,false));p.selected=null;render()},true),'trash')+'</div>'));
  }
  function collections(lib){
    const p=S.params,f=filterFor(lib);
    if(!p.init){p.init=true;if(p.filter)f.status=({liked:'love',missed:'missed',unplanned:'free'})[p.filter]||p.filter}
    const ids=filtered(lib),search=q=>change(f,{q});
    const tile=(id,i)=>{
      const d=prefFor(id,lib),selected=p.selected?.includes(id),idx=unique(refs(id).map(r=>'D'+r.day)).join(' · ');
      const tap=()=>p.selected?change(p,{selected:toggle(p.selected,id)}):goPlace(id,lib);
      const art=placePicture(id,'geo-tilepic'),copy=`<span class="geo-caption"><strong>${esc(name(id))}</strong>
        <small>${esc(d.city)} · ${esc(typ(d.k))} ${d.loved?icon('star',14):''}</small>${badge(id)}
        ${wrap([idx||t('待安排','未定'),...getGroups(id,lib).slice(0,2).map(lbl)].map(s=>ticket(s)).join(''))}</span>`;
      return `<div class="geo-tile ${selected?'geo-selected':''}"><button ${act(tap)} ${p.selected?`aria-pressed="${selected}"`:''}>${S.theme==='journal'?`<span class="geo-tape"></span>${art}${copy}`:S.theme==='objects'?`<span class="geo-traypic">${art}</span>${copy}`:`<span class="geo-index">${String(i+1).padStart(2,'0')}</span>${art}${copy}`}</button>
        ${p.selected?(selected?icon('check',24):''):mini('plus',t('加入行程','予定に追加')+' '+name(id),()=>insert(id))}</div>`;
    };
    return {title:lib?t('个人地点库','マイスポット'):t('旅行收藏','保存した地点'),actions:link(p.selected?t('取消','取消'):t('多选','選択'),()=>change(p,{selected:p.selected?null:[]})),
      body:notice()+query(t('搜城市、地点、标签','都市・地点・タグを検索'),f.q||'',search)+
        strip(chip(t('全部','すべて'),!f.group,()=>change(f,{group:''}))+groupsFor(lib).map(k=>chip(lbl(k),k===f.group,()=>change(f,{group:k===f.group?'':k}))).join(''))+
        heading(ids.length+t(' 个地点',' 件'),wrap(mini('filter',t('筛选','絞り込み'),()=>filters(lib),Object.values(f).some(Boolean))+
        (lib?'':mini('map',t('地图查看','地図で見る'),()=>openMap('',{panel:'favorites'})))+mini('add',t('添加地点','追加'),()=>sources(lib))))+
        (ids.length?`<div class="geo-tiles">${ids.map(tile).join('')}</div>`:empty(t('暂无地点','地点はありません'),btn(t('添加地点','追加'),()=>{S.scenario='normal';sources(lib)},'btn','plus')))+
        section(t('收集地点','地点を集める'),card((lib?'':row(t('个人地点库','マイスポット'),'',()=>go('library'),'book'))+
        row(t('从文件导入','ファイルから取込'),'',()=>go('import',{kind:lib?'library':'favorites'}),'file')+
        row(t('云端办理','クラウドに依頼'),'',()=>go('cloud',{kind:lib?'library':'favorites'}),'cloud')+savedLinks(lib))),
      foot:p.selected?primary(t('处理所选地点','選択した地点を編集')+' · '+p.selected.length,()=>batchActions(p.selected,lib,p),'check'):'',
      mount:root=>bindQuery(root,search)};
  }
  page('favorites',()=>collections(false));page('library',()=>collections(true));
  const merchants=['cake','annex','lawson','seven'];
  function importLocal(lib,merchant=false,target=null){
    const places=merchant?merchants:['canal','cake','music','sushi','glass','ramen','bay'];
    const choose=id=>{
      if(target){
        const other=list().find(k=>info(k).merchant===id&&k!==target);
        if(other)return sheet(t('分店已关联','店舗は連携済み'),card(row(name(other),info(other).address,()=>goPlace(other),'pin')));
        return ask(t('关联这家分店？','この店舗に連携？'),name(target)+' → '+name(id)+' · '+info(id).address,t('关联','連携'),()=>{info(target).merchant=id;render()});
      }
      ask(name(id),info(id).address+' · '+(isSaved(id,lib)?t('已收藏，将复用原地点。','保存済みの地点を使用します。'):t('只保存地点，不带入订单和消费。','地点のみを保存します。予約と支出は含まれません。')),t('确认','確認'),()=>{
        saved(id,lib,true);if(merchant)info(id).merchant=id;goPlace(id,lib);
      });
    };
    sheet(merchant?t('选择商户分店','店舗を選択'):t('2025 小樽之旅','2025 小樽旅行'),card(places.map(id=>row(name(id),isSaved(id,lib)?t('已收藏','保存済み'):'',()=>choose(id),at(id).icon,info(id).address)).join('')));
  }
  const cloudLink=(url,lib)=>go('import',{kind:lib?'library':'favorites',link:url,text:url});
  function saveLink(lib,url=''){
    sheet(t('地图分享链接','地図の共有リンク'),field('Google Maps / Yahoo!マップ','geo-url',url,'url','https://…')+
      '<div class="demo-only">'+row(t('系统分享示例','共有の例'),'Google Maps',()=>saveLink(lib,'https://maps.app.goo.gl/example-Otaru'),'share')+
      row(t('系统分享示例','共有の例'),'Yahoo!マップ',()=>saveLink(lib,'https://map.yahoo.co.jp/v3/place/example'),'share')+'</div>',
      wrap(btn(t('仅保存链接','リンクだけ保存'),()=>{const v=val('url');if(!v)return;(lib?data():tripState()).links.push({url:v});go(lib?'library':'favorites')})+
        primary(t('云端提取地点','クラウドで抽出'),()=>{if(val('url'))cloudLink(val('url'),lib)},'cloud')));
  }
  function savedLinks(lib){
    return (lib?data():tripState()).links.map(item=>row(item.url,t('原链接','元リンク'),()=>sheet(t('已存链接','保存済みリンク'),card(
      row(t('云端提取','クラウドで抽出'),'',()=>cloudLink(item.url,lib),'cloud')+
      row(t('按名称查找分店','名前で店舗を検索'),'',()=>go('search',{lib}),'search'))),'globe')).join('');
  }
  function sources(lib){
    sheet(t('添加地点','地点を追加'),card(row(t('搜索地点','地点検索'),'',()=>go('search',{lib}),'search')+
      row(t('手动填写','手入力'),'',()=>editPlace(null,{lib}),'edit')+row(t('地图落针','ピンを置く'),'',()=>picker({lib}),'pin')+
      row(t('以前的旅行','過去の旅行'),'',()=>importLocal(lib),'history')+
      (lib?'':row(t('个人地点库','マイスポット'),'',()=>go('library'),'book'))+
      row(t('账本商户与分店','家計簿の店舗'),'',()=>importLocal(lib,true),'shop')+
      row(t('粘贴地图链接','地図リンクの貼付'),'',()=>saveLink(lib),'copy')+
      row(t('从文件导入','ファイルから取込'),'',()=>go('import',{kind:lib?'library':'favorites'}),'file')));
  }
  const coords=q=>q?.match(/^(-?\d+(?:\.\d+)?)\s*[,， ]\s*(-?\d+(?:\.\d+)?)$/);
  function parseXY(c){
    const origin=mapOrigin()||(tripState().origin=[+c[1],+c[2]]);
    const x=150+(+c[2]-origin[1])/.000049,y=82+(origin[0]- +c[1])/.000036;
    return x>=0&&x<=384&&y>=0&&y<=340?[x,y]:[192,170];
  }
  page('search',()=>{
    data();
    const p=S.params,lib=!!p.lib,q=p.q||'',coordinate=coords(q);
    const lookup=str=>{if(/^https?:/i.test(str))return saveLink(lib,str);change(p,{q:str})};
    const available=offline()?savedIds():list();
    const results=S.scenario==='empty'?[]:q?available.filter(id=>matches(id,q,lib)):(sample()?['canal','cake','lawson','music','sushi']:localIds()).filter(id=>available.includes(id));
    return {title:t('寻找地点','地点を探す'),actions:mini('plus',t('添加来源','追加方法'),()=>sources(lib)),body:notice()+
      query(t('名称、地址、坐标或链接','名前、住所、座標、リンク'),q,lookup)+
      '<div class="geo-suggest">'+available.map(id=>`<div data-geo-suggest="${esc(id)}" hidden>${row(name(id),info(id).city,()=>goPlace(id,lib),'pin')}</div>`).join('')+'</div>'+
      strip((sample()?['札幌 '+t('拉面','ラーメン'),'小樽 '+t('雨天景点','雨の日'),'43.2007, 141.001']:unique(tripDays().map(d=>city(d)))).map(s=>chip(s,q===s,()=>lookup(s))).join(''))+
      wrap(link(t('地图落针','ピンを置く'),()=>picker({lib}),'pin')+link(t('手动创建','手入力'),()=>editPlace(null,{lib,title:q}),'edit')+link(t('粘贴链接','リンク'),()=>saveLink(lib),'copy'))+
      (coordinate?card(row(q,t('落针','ピンを置く'),()=>{const [x,y]=parseXY(coordinate);picker({x,y,lib,ll:q})},'pin')):section(q?t('搜索结果','検索結果'):sample()?t('小樽推荐','小樽のおすすめ'):city(),
        results.map(id=>resultRow(id,()=>goPlace(id,lib),lib)).join('')||empty(t('未找到匹配地点','該当する地点はありません'),btn(q?t('只保存名称','名前だけ保存'):t('添加地点','地点を追加'),()=>editPlace(null,{lib,title:q})))))+
        card(row(t('从以前的旅行、商户或文件添加','過去の旅行・店舗・ファイルから追加'),'',()=>sources(lib),'plus')),
      mount(root){bindQuery(root,lookup);root.querySelector('#geo-q').oninput=e=>{
        let i=0;const str=e.target.value.trim();
        root.querySelectorAll('[data-geo-suggest]').forEach(el=>{el.hidden=!(str&&matches(el.dataset.geoSuggest,str,lib)&&i++<4)});
      }}};
  });
  function editPlace(id,p={}){
    const a=at(id),d=id?info(id):{k:'pin',city:city(S.day)},coord=id?ll(id):p.ll||(p.x!=null?pinLL(p.x,p.y):'');
    const fields=[['title',t('名称','名前'),a?.zh||p.title||''],['local',t('当地名称','現地名'),a?.ja],['city',t('城市','都市'),d.city],['address',t('地址','住所'),d.address],['coord',t('纬度、经度','緯度・経度'),coord],['hours',t('营业时间','営業時間'),d.hours],['rest',t('休息日','定休日'),d.rest],['phone',t('电话','電話'),d.phone],['site',t('官网','公式サイト'),d.site],['link','Google Maps',d.link]];
    sheet(id?t('编辑地点','地点を編集'):t('手动创建','手入力'),select(t('类别','種類'),'type',typeOptions(),d.k)+fields.map(([k,l,v])=>field(l,'geo-'+k,v||'')).join(''),primary(t('保存地点','保存'),()=>{
      const values=Object.fromEntries(fields.map(([k])=>[k,val(k)])),k=val('type'),c=coords(values.coord);
      if(!values.title||values.coord&&!c||coord&&!values.coord)return toast(t('请核对名称和坐标','名前と座標を確認してください'));
      const uid=id||addId(),x=p.x,y=p.y;
      const save=()=>{
        const place=S.places[uid]??={id:uid,art:'city',liked:false};
        const {title,local,coord:newLL,...rest}=values;
        if(id&&newLL!==coord&&c)relocate(id,...parseXY(c),rest.address);
        Object.assign(place,{zh:title,ja:local||title,icon:kinds[k][2]});
        if(!id&&(c||x!=null)){const pt=c?parseXY(c):[x,y];place.x=(coord===newLL&&x!=null?x:pt[0])/3.84;place.y=(coord===newLL&&y!=null?y:pt[1])/3.4}
        Object.assign(info(uid),rest,{k,ll:newLL||coord,edited:true});
        if(!id){saved(uid,p.lib,true);if(S.scenario==='empty')S.scenario='normal';goPlace(uid,p.lib)}
        else{close();render()}
      };
      if(id&&coord!==values.coord)ask(t('更改位置？','位置を変更？'),t('未来接驳需复查，历史与订单地址保留。','今後の移動を再確認してください。履歴と予約の住所は変わりません。'),t('确认','確認'),save);
      else save();
    }));
  }
  function preferences(id,lib){
    const d=prefFor(id,lib);
    sheet(lib?t('个人偏好','個人設定'):t('本次旅行偏好','今回の旅行の設定'),
      select(t('想去程度','優先度'),'priority',priorities(),d.priority)+
      field(t('标签','タグ'),'geo-tags',d.tags||'','text',t('咖啡、购物','カフェ、買い物'))+
      field(t('预计停留（分）','滞在（分）'),'geo-stay',d.stay,'number')+
      '<div class="grid2">'+field(t('预计单价','単価'),'geo-cost',d.cost,'number')+field(t('人数','人数'),'geo-people',d.people,'number')+'</div>'+
      select(t('币种','通貨'),'currency',{JPY:'JPY',CNY:'CNY',USD:'USD',THB:'THB'},d.currency)+
      check(t('最喜欢','お気に入り'),'loved',d.loved)+check(t('需要预约','要予約'),'reserve',d.reserve)+
      field(t('个人长期备注','個人メモ'),'geo-personal',d.personal)+(!lib?field(t('本次旅行备注','今回の旅行のメモ'),'geo-note',d.note):'')+
      field(t('攻略链接','ガイドのリンク'),'geo-guide',d.guide||''),
      primary(t('保存','保存'),()=>{
        const values={cost:+val('cost'),people:+val('people'),currency:val('currency'),stay:+val('stay')};
        if(values.cost<0||values.people<1||values.stay<0)return toast(t('请核对数值','数値を確認してください'));
        Object.assign(info(id),{personal:val('personal'),guide:val('guide')});
        Object.assign(values,{priority:+val('priority'),tags:val('tags'),loved:checked('loved'),reserve:checked('reserve')});
        if(lib)Object.assign(info(id),values);
        else savePref(id,{...values,note:val('note')});
        close();render();
      }));
  }
  const requestTitle=()=>t('更新地点信息','地点情報を更新');
  const detailOptions=()=>({success:t('更新营业时间与评分','営業時間・評価を更新'),partial:t('部分返回 · 仅评分','評価のみ更新'),delisted:t('已核实下架','掲載終了を確認'),temp:t('暂停营业','臨時休業'),closed:t('永久停业','閉業'),future:t('即将开业','開業予定'),move:t('发现新址','移転先あり'),branch:t('疑似另一分店','別店舗の可能性'),unknown:t('经营状态未知','営業状況不明'),error:t('请求超时','タイムアウト'),quota:t('免费额度不足','無料枠なし'),offline:t('离线','オフライン')});
  function refreshPlace(id){
    const d=info(id);
    if(d.busy)return;
    sheet(requestTitle(),heading(name(id),ticket('Google Maps'))+'<div class="demo-only">'+select(t('返回结果','取得結果'),'response',detailOptions(),offline()&&S.scenario!=='loading'?S.scenario:'success')+'</div>'+
      row(t('地点详情请求','地点情報のリクエスト'),data().requests+t(' 次',' 回'),()=>go('usage'),'chart')+
      (d.status==='delisted'?row(t('重新查找并关联','再検索して連携'),'',()=>relink(id),'search'):''),
      primary(requestTitle(),()=>{
        const type=val('response');close();
        d.busy=true;
        if(!['offline','quota'].includes(type))data().requests++;
        render();
        const z=data();
        setTimeout(()=>{
          if(S.placesData!==z)return;
          d.busy=false;d.error='';
          if(['error','offline','quota'].includes(type))d.error=type;
          else if(['branch','move'].includes(type)){d.candidate=type;if(!d.status){d.status='move';d.verified='2027.02.10'}}
          else{
            const date='2027.02.10';
            d.verified=date;d.status=['success','partial'].includes(type)?'':type;
            at(id).delisted=type==='delisted';at(id).checkedAt=date;
            if(type!=='delisted'){
              if(type==='partial')d.oldTime=d.oldTime||d.updated;
              else d.oldTime='';
              d.updated=date;
              if(type==='success'||type==='partial'){
                d.rating=d.rating>=4.9?4.8:+(d.rating+.1).toFixed(1);d.count++;
                if(type==='success'){
                  d.oldHours=d.hours;d.hours=d.hours==='09:00–19:30'?'09:00–20:00':'09:00–19:30';
                }
              }
            }
            d.changed=type;d.candidate='';
          }
          render();
          if(!d.error&&d.candidate&&S.page==='place'&&(S.params.id||'canal')===id)relocation(id);
        },680);
      },'refresh'));
  }
  function relocate(id,x,y,address,targets=refs(id).filter(({n})=>!n.locked&&!visited(n)).map(r=>r.n.id),newId=id){
    const a=at(id),d=info(id);
    d.history??=[];d.history.push({...a,address:d.address,ll:ll(id)});
    const next=at(newId);
    for(const {n,day} of refs(id)){
      if(targets.includes(n.id)&&!visited(n)){
        n.placeId=newId;delete n.plPosition;
        const arr=days(day),i=arr.indexOf(n);
        for(const j of [i,i+1])if(arr[j]&&arr[j-1]){arr[j].travel=null;arr[j].distance=null;arr[j].legFrom=arr[j-1].id}
      }else if(id===newId)n.plPosition??={...a};
    }
    Object.assign(next,{x:x/3.84,y:y/3.4,plMoved:true,delisted:false});
    Object.assign(info(newId),{address,ll:pinLL(x,y),status:'',candidate:'',updated:'2027.02.10',changed:'relocated'});
    refreshSchedule();
  }
  function relink(id){
    sheet(t('核对新条目','新しい掲載情報を確認'),card(row(name(id),t('新条目','新規掲載'),()=>{info(id).candidate='move';relocation(id)},'pin',info(id).address)+
      row(t('查看其他分店','他の店舗を確認'),'',()=>{info(id).candidate='branch';relocation(id)},'shop')+
      row(t('按名称搜索','名前で検索'),'',()=>go('search',{q:name(id)}),'search')));
  }
  function relocation(id){
    const d=info(id),branch=d.candidate==='branch',a=at(id),[x,y]=pos(id),newAddress=(d.city||'小樽')+'市 '+(branch?'中央 2-6':'港町 8-2');
    const future=refs(id).filter(({n})=>!visited(n)&&S.phase!=='after');
    const apply=split=>{
      const selected=future.filter((_,i)=>checked('future'+i)).map(({n})=>n.id);
      const newId=split?addId():id;
      if(split){
        S.places[newId]={...a,id:newId,zh:a.zh+' · '+d.city+'分店',ja:a.ja+' '+d.city+'店',liked:false};
        Object.assign(info(newId),{k:d.k,google:true,origin:'google'});saved(newId,false,true);
      }
      relocate(id,x+65,y+14,newAddress,selected,newId);
      d.candidate='';if(d.status==='move')d.status='';
      close();if(split)goPlace(newId);else render();
    };
    sheet(branch?t('核对分店','店舗を確認'):t('核对迁址','移転を確認'),
      '<div class="geo-smallmap">'+routeMap({compact:true,only:true,focus:id,custom:[{id:'new',x:(x+65)/3.84,y:(y+14)/3.4,icon:'pin'}]})+'</div>'+
      card(row(t('原址','旧住所'),d.address,null,'pin',ll(id))+row(t('新址','新住所'),newAddress,null,'pin',pinLL(x+65,y+14)))+
      section(t('更新未来安排与接驳','今後の予定と移動を更新'),future.map(({n,day},i)=>check(dayDate(day)+' · '+n.time+(n.locked?t(' · 已锁定',' · 固定'):''),'future'+i,!n.locked)).join('')||ticket(t('无未来安排','今後の予定なし')))+
      ticket(t('历史与预订地址保留，所选路段需复查。','履歴と予約の住所は保持。選択した区間は再確認が必要です。'),true),
      wrap(btn(t('另建地点','別の地点として保存'),()=>apply(true))+primary(t('同一地点，确认替换','同じ地点として更新'),()=>apply(false))));
  }
  function refreshBlock(id){
    const d=info(id);
    if(!d.google)return '';
    const detail=d.changed==='partial'?t('评分已更新 · 营业时间和电话沿用 ','評価を更新 · 営業時間と電話は ')+d.oldTime:d.changed==='success'?t('营业时间已调整','営業時間変更')+' · '+d.oldHours+' → '+d.hours:d.changed==='relocated'?t('已更新位置 · 复查接驳','位置を更新 · 移動を再確認'):'';
    return section('Google Maps',card(row(t('上次更新','最終更新'),d.updated,null,'clock',T.placeStatus(id))+
      (d.busy?'<progress class="geo-progress"></progress>':row(requestTitle(),'',()=>refreshPlace(id),'refresh'))+
      (d.error?row(detailOptions()[d.error],t('重试','再試行'),()=>refreshPlace(id),'alert',t('上次资料已保留','保存済み情報を保持')):'')+
      (d.candidate?row(t('核对新位置','新しい位置を確認'),'',()=>relocation(id),'map'):'')+
      (d.status==='delisted'?row(t('重新查找并关联','再検索して連携'),'',()=>relink(id),'search',t('地图条目失效，实体营业情况待核。','掲載終了。店舗の営業状況は要確認。')):'')+
      (detail?row(detail,'',null,'check'):'')+
      (d.history?.length?row(t('历史位置','以前の位置'),d.history.length,()=>sheet(t('历史位置','以前の位置'),card(d.history.map(v=>row(v[S.lang],v.address,null,'history',v.ll)).join(''))),'history'):'')));
  }
  function simulate(label,value,ic='globe'){
    sheet(label,card(row(value,t('模拟预览','プレビュー'),null,ic)),primary(t('完成','完了'),close));
  }
  function attach(id){
    const d=info(id);
    sheet(t('添加资料','資料を追加'),card(row(t('我的照片','自分の写真'),'IMG_0210.jpg',()=>{d.photo=true;close();render()},'image')+
      row(t('攻略附件','ガイド資料'),'Otaru.pdf',()=>{d.file=true;close();render()},'file')+
      row(t('从文件导入','ファイルから取込'),'',()=>go('import',{kind:'places'}),'upload')));
  }
  function gallery(id){
    const d=info(id);
    const pictures=[...(d.photo?['cover']:[]),photoKey(id)].filter(Boolean);
    // A contextual view is labelled separately from the venue's own image.
    if(['canal','cake','annex','otaru'].includes(id))pictures.push(id==='canal'?'city':'canal');
    if(!pictures.length)return placePicture(id,'geo-missingphoto');
    const credit=i=>pictures[i]!==photoKey(id)&&pictures[i]!=='cover'?t('小樽周边 · 示意','小樽周辺・イメージ'):d.photo&&i===0?t('我的照片','自分の写真'):d.google?'Google Maps · '+['Aoi','K. Mori','Nana'][i]:t('地域插画','エリアのイラスト');
    return `<div class="geo-gallery ${pictures.length===1?'geo-single':''}">${pictures.map((key,i)=>`<button ${act(()=>sheet(credit(i),picture(key,'geo-enlarged')+ticket((i+1)+' / '+pictures.length)))}>
      ${picture(key)}<small>${credit(i)}</small></button>`).join('')}</div>`;
  }
  function receipt(){
    sheet(t('原流水','明細'),`<div class="geo-paper"><b>LeTAO 小樽本店</b><p>2025.02.14 · 15:23</p>
      ${heading(t('双层芝士蛋糕','ドゥーブルフロマージュ'),'¥2,480')}${heading(t('红茶','紅茶'),'¥800')}
      <hr>${heading(t('合计','合計'),'¥3,280')}<small>VISA ···· 2841</small></div>`,primary(t('查看原始小票','レシート原本'),()=>sheet('20250214.jpg','<div class="geo-scan">'+document.querySelector('.geo-paper').outerHTML+'</div>'),'file'));
  }
  function tripInfo(id,lib){
    const d=prefFor(id,lib);
    const visits=refs(id).filter(({n})=>!n.anchor);
    return section(lib?t('我的收藏','マイスポット'):t('我的旅行','わたしの旅'),card(
      visits.map(({n,day})=>row(dayDate(day)+' · D'+day,n.time?n.time+'–'+clock(min(n.time)+(n.minutes||0)):t('仅顺序','順序のみ'),()=>{S.day=day;go('node',{node:n.id})},'calendar',[minutes(n.minutes),t('预计 ','予算 ')+yen(n.cost),n.note].filter(Boolean).join(' · '))).join('')+
      row(priorities()[d.priority],minutes(d.stay)+' · '+price(d),()=>preferences(id,lib),'star',[d.loved?t('最喜欢','お気に入り'):'',d.reserve?t('需预约','要予約'):'',d.tags,lib?d.personal:d.note].filter(Boolean).join(' · '))+
      row(t('收藏分组','グループ'),getGroups(id,lib).map(lbl).join(' · '),()=>assign([id],lib),'layers')+
      (!lib&&d.personal?row(t('个人备注','個人メモ'),d.personal):'')+
      placeOrders(id).map(o=>row(t('关联预订','予約情報'),T.bookTitle(o),()=>go('booking',{id:o.id}),'ticket')).join('')+
      row(t('商户分店','家計簿の店舗'),d.merchant?name(d.merchant):t('关联','連携'),()=>importLocal(lib,true,id),'shop')+
      (d.guide?row(t('攻略','ガイド'),d.guide,()=>simulate(t('攻略','ガイド'),d.guide),'globe'):'')+
      (d.file?row('Otaru.pdf','',()=>sheet('Otaru.pdf',picture('city','geo-enlarged')),'file'):'')+
      row(t('照片与附件','写真・添付資料'),'',()=>attach(id),'plus')),link(t('偏好','設定'),()=>preferences(id,lib),'edit'))+
      section(t('到访记录','訪問履歴'),card(visits.filter(r=>visited(r.n)).map(({n,day})=>row(dayDate(day),n.actualIn||n.time,()=>go('node',{node:n.id}),'check')).join('')+
      (d.past?row(t('2025 冬季旅行','2025 冬の旅'),id==='cake'?'¥3,280':d.past==='missed'?t('没去成','未訪問'):t('已到访','訪問済み'),id==='cake'?receipt:()=>simulate(t('当时位置','当時の位置'),d.history?.[0]?.address||d.address,'pin'),'history',id==='cake'?t('芝士蛋糕 · 原始小票','チーズケーキ・レシート'):''):'')+
      (d.visits||[]).map(v=>row(v.date,v.time,null,'check',v.address)).join('')+
      row(t('记录到访','訪問を記録'),'',()=>sheet(t('记录到访','訪問を記録'),field(t('日期','日付'),'geo-date',dayDate(S.day),'date')+field(t('到达','到着'),'geo-at','09:41','time'),primary(t('确认已到访','訪問済みにする'),()=>{
        (d.visits??=[]).push({date:val('date'),time:val('at'),address:d.address});close();render();
      })),'check')+
      row(t('关联消费','関連支出'),'',()=>go('ledger',{id:expenseId(id)}),'wallet')));
  }
  function reviews(id){
    const d=info(id);
    if(!d.google)return '';
    return section(t('精选评价','ピックアップレビュー'),card(
      (d.reviewed?['M. Ono','Saki'].map((author,i)=>row(author,i?'4 / 5':'5 / 5',null,'user',(i?t('从车站步行可达，冬天注意脚下。','駅から歩けます。冬は足元に注意。'):t('推荐早上来，光线很柔和。','朝のやわらかな光がおすすめです。'))+' · Google Maps')).join(''):
      row(t('展开评价','クチコミを読む'),d.count,()=>{if(offline())return simulate(t('尚未保存评价','クチコミは未保存'),t('联网且有可用额度时再试','接続と無料枠を確認してください'));change(d,{reviewed:true})},'star'))+
      row(t('更多评价','さらに表示'),'Google Maps',()=>go('external',{id,mode:'view',googleOnly:true}),'globe')));
  }
  page('place',()=>{
    data();const p=S.params,id=at(p.id)?p.id:'canal',a=at(id),d=info(id),lib=!!p.lib;
    const title=`<div class="geo-placehead"><span>${esc(typ(d.k))} · ${esc(d.city)}</span><h2>${esc(name(id))}</h2>${a.ja!==name(id)?'<small>'+esc(a.ja)+'</small>':''}
      ${wrap(rating(id)+badge(id))}</div>`;
    const actions=`<div class="geo-toolsrow">${shortcut('locate',t('导航','ナビ'),()=>go('external',{id,mode:'now'}))}${shortcut('search',t('搜附近','周辺検索'),()=>located(a)?openNear(id,lib):picker({id,lib}))}
      ${d.site?shortcut('globe',t('官网','サイト'),()=>simulate(t('官网','公式サイト'),d.site)):''}
      ${d.phone?shortcut('phone',t('电话','電話'),()=>simulate(t('拨号','発信'),d.phone,'phone')):''}</div>`;
    const photos=gallery(id);
    const hero=S.theme==='magazine'?photos+title+actions:S.theme==='journal'?'<div class="geo-notebook">'+title+photos+'</div>'+actions:'<div class="geo-showcase">'+photos+title+'</div>'+actions;
    const hours=`<details class="geo-hours"><summary>${icon('clock',18)} ${opening(id)} · ${esc(d.hours||t('暂无时段','時間不明'))}</summary>${[...t('一二三四五六日','月火水木金土日')].map((day,i)=>heading(day,restDay(d.rest,(i+1)%7)?t('休息','休み'):d.hours||'—')).join('')}${ticket(t('参考周表','通常の営業時間')+' · '+(d.oldTime||d.updated))}</details>`;
    return {title:t('地点详情','スポット詳細'),actions:wrap(mini('share',t('分享地点','地点を共有'),()=>go('share',{kind:'places',id}))+mini('edit',t('编辑地点','地点を編集'),()=>editPlace(id))),
      body:notice()+hero+hours+card(row(d.address||t('补充地址','住所を追加'),d.address?t('复制','コピー'):'',()=>d.address?simulate(t('复制地址预览','住所コピーの確認'),d.address,'copy'):editPlace(id),'pin',ll(id))+
      (located(a)?`<button class="geo-smallmap" aria-label="${t('查看地图','地図を表示')}" ${act(()=>openMap(id))}>${routeMap({compact:true,only:true,focus:id})}</button>`:'')+
      row(t('地图选点','位置を指定'),'',()=>picker({id}),'map')+
      row(t('外部地图','外部地図'),d.yahoo?'Yahoo!マップ':d.link?'Google Maps':'',()=>go('external',{id,mode:'view'}),'compass'))+
      refreshBlock(id)+tripInfo(id,lib)+reviews(id)+wrap(btn(t('记一笔','支出を記録'),()=>go('entry',{id}),'btn','wallet')+
        btn(lib?t('加入旅行收藏','旅行に保存'):t('个人地点库','マイスポット'),()=>{saved(id,!lib,true);go(lib?'favorites':'library')},'btn','book')),
      foot:'<div class="actions">'+btn(isSaved(id,lib)?t('已收藏','保存済み'):t('收藏','保存'),()=>favorite(id,lib),'btn',isSaved(id,lib)?'check':'heart')+primary(t('加入行程','予定に追加'),()=>insert(id),'plus')+'</div>'};
  });
  function yahooLink(id){
    const d=info(id);
    sheet(t('关联雅虎地图链接','Yahoo!マップを連携'),field(t('设施分享链接','施設の共有リンク'),'geo-yahoo',d.yahoo||'https://map.yahoo.co.jp/v3/place/example-'+id,'url')+
      card(row(name(id),d.address,null,'shop')),primary(t('核对分店','店舗を確認'),()=>{
        const url=val('yahoo');
        if(!url.startsWith('https://map.yahoo.co.jp/'))return toast(t('请填写设施分享链接','施設の共有リンクを入力してください'));
        ask(t('确认是同一分店？','同じ店舗ですか？'),name(id)+' · '+url,t('确认关联','連携する'),()=>{d.yahoo=url;S.params.provider='yahoo';render()});
      }));
  }
  const externalName=k=>k==='yahoo'?'Yahoo!マップ':'Google Maps';
  const permitted=id=>!at(id)||info(id).origin!=='google'||!!info(id).yahoo;
  function endpoint(id,provider,label){
    if(!at(id))return label||t('我的位置','現在地');
    const d=info(id);
    if(provider==='yahoo'&&d.origin==='google')return d.yahoo||'—';
    return [label||at(id).ja,ll(id)].filter(Boolean).join(' · ');
  }
  page('external',()=>{
    const z=data(),p=S.params;
    const id=at(p.to)?p.to:at(p.id)?p.id:!p.destination&&sample()?'canal':null;
    if(!id&&!p.destination)return {title:t('外部地图','外部地図'),body:empty(t('请选择目的地','目的地を選択してください'),btn(t('寻找地点','地点を探す'),()=>go('search'),'btn','search'))};
    const d=id?info(id):{address:p.destination};
    p.action??=p.mode==='view'?'view':p.mode==='now'?'now':p.route||p.from||p.mode?'route':'view';
    const action=p.action,kind=action==='view'?'view':'route',route=kind==='route';
    const dest=id;
    p.start??=at(p.from)?p.from:p.origin?'origin':days(S.day).find(n=>n.placeId&&n.placeId!==dest)?.placeId||(sample()?'otaru':null);
    const from=action==='route'?p.start:null,allow=!p.googleOnly&&permitted(dest)&&permitted(from);
    const provider=allow?p.provider||z.providers[kind]:'google',y=provider==='yahoo';
    const labels={view:t('查看地点','地点を表示'),route:t('查这段','区間検索'),now:t('现在出发','今すぐ出発')};
    const transit={train:t('公共交通','公共交通'),walk:t('步行','徒歩'),car:t('驾车','車')};
    const mode=p.travel||(['train','car','walk'].includes(p.mode)?p.mode:'walk');
    const target=y?d.yahoo&&!route?t('设施详情','施設詳細'):route?'/route/'+mode:d.k==='pin'?t('坐标落针','座標にピン'):t('分店搜索','店舗を検索'):route?'Directions':d.google?t('地点详情','地点詳細'):t('位置搜索','場所を検索');
    const display=()=>{
      const start=route&&from?endpoint(from,provider,from===p.from||from==='origin'?p.origin:''):t('由目标应用获取当前位置','外部アプリで現在地を取得');
      const end=y&&!route&&d.yahoo?d.yahoo:y&&!route&&d.k==='pin'?ll(dest):endpoint(dest,provider,p.destination);
      if(checked('default'))z.providers[kind]=provider;
      p.browser=checked('browser');
      sheet(externalName(provider)+' · '+t('模拟预览','プレビュー'),
        heading(target,ticket(p.browser?t('浏览器','ブラウザ'):t('地图应用','地図アプリ')))+
        card((route?row(t('起点','出発地'),start,null,'locate')+row(t('方式','移動手段'),transit[mode],null,mode):'')+
        row(route?t('终点','目的地'):t('地点','地点'),end,null,'pin'))+
        (route?row(t('分享路线截图回来','経路の画像を取り込む'),'',()=>go('import',{kind:'route',from,to:dest,day:p.day||S.day}),'upload'):''),
        primary(t('完成','完了'),()=>{close();render()}));
    };
    return {title:t('外部地图','外部地図'),body:notice()+
      strip(Object.entries(labels).map(([k,v])=>chip(v,k===action,()=>change(p,{action:k,provider:null}))).join(''))+
      (dest?'<div class="geo-smallmap">'+routeMap({compact:true,only:true,focus:dest,extra:[from],compare:[from,dest]})+'</div>':'')+
      section(name(dest)||p.destination,card((from?row(t('起点','出発地'),p.origin&&(from===p.from||from==='origin')?p.origin:name(from),()=>sheet(t('选择起点','出発地を選択'),card(list().filter(i=>i!==dest).map(i=>row(name(i),'',()=>{close();change(p,{start:i})},at(i).icon)).join(''))),'pin'):action==='now'?row(t('我的位置','現在地'),t('由外部应用获取','外部アプリで取得'),null,'locate'):'')+
        row(p.destination||name(dest),d.address,null,'pin'))+
        (route?wrap(Object.entries(transit).map(([k,v])=>chip(v,k===mode,()=>change(p,{travel:k}))).join('')):''))+
      section(t('打开方式','開くアプリ'),card((allow?['google','yahoo']:['google']).map(k=>row(externalName(k),z.providers[kind]===k?t('默认','既定'):'',()=>change(p,{provider:k}),k===provider?'check':'map')).join('')+
        (dest&&!p.googleOnly?row(t('关联雅虎地图链接','Yahoo!マップを連携'),d.yahoo?t('已关联','連携済み'):'',()=>yahooLink(dest),'globe')+
        (from&&!permitted(from)?row(t('关联起点链接','出発地を連携'),name(from),()=>yahooLink(from),'pin'):''):''))+
        (!allow&&!p.googleOnly?ticket(t('仅有 Google 资料，请先关联设施链接。','Google 情報のみ。施設リンクを連携してください。')):'')+
        check(t('记住此选择','既定にする')+' · '+labels[kind],'default',false)+check(t('未安装应用，使用网页','アプリ未導入・ウェブ版を使用'),'browser',p.browser)),
      foot:primary(t('预览打开','開く前に確認')+' · '+externalName(provider),display,'compass')};
  });
})();

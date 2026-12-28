(() => {
  'use strict';
  const {S,t,esc,icon,act,go,back,render,toast,page,btn,row,card,section,chip,field,sheet,close,ask,art,name,city,yen} = T;
  const store = () => S.exchangeData ||= {seq:0,trips:{},archives:[],retained:[]};
  const db = (id=S.trip.id) => store().trips[id] ||= {files:[],batches:[],books:[],output:[]};
  T.purgeExchange=(id,revokeLinks)=>{
    const local=store().trips[id];
    if(!local)return;
    if(!revokeLinks)store().retained.push(...local.output.filter(p=>p.format==='link'&&!p.revoked));
    delete store().trips[id];
  };
  const uid = () => ++store().seq;
  const copy = x => structuredClone(x);
  const days = () => T.dayList();
  const tripTitle = () => T.tripName();
  const isSample = () => S.trip.sample!==false;
  const active = o=>o.status!=='cancel';
  const orderById = id=>T.bookDB().orders.find(o=>o.id===id);
  const orderNames = () => Object.fromEntries(T.bookDB().orders.filter(active).map(o=>[o.id,T.bookTitle(o)]));
  const bookingLabel = id => orderNames()[id]||t('新增','新規');
  const $ = id => document.getElementById('ex-'+id);
  const val = id => $(id).value.trim();
  const input = (label,key,v,type) => field(label,'ex-'+key,v,type);
  const memo = (label,key,v) => `<label class="field ex-memo"><span>${esc(label)}</span><textarea id="ex-${key}" rows="4">${esc(v)}</textarea></label>`;
  const save = () => t('保存','保存');
  const demo = () => t('本机演示','端末内デモ');
  const demoControl = html=>html.replace('class="','class="demo-only ');
  const demoRow = (...args)=>demoControl(row(...args));
  const all = () => t('全程','全日程');
  const history = () => btn(t('历史','履歴'),()=>go('exHistory'),'link','history');
  const primary = (label,fn,i='') => btn(label,fn,'btn primary',i);
  const wrap = html => '<div class="ex-wrap">'+html+'</div>';
  const list = (array,fn) => array.map(fn).join('');
  const note = (str,bad=false) => `<div class="ex-note${bad?' ex-alert':''}">${icon(bad?'alert':'info',17)}<span>${esc(str)}</span></div>`;
  const badge = str => '<span class="ex-badge">'+esc(str)+'</span>';
  const tool = (i,label,fn) => `<button class="ex-tool${i==='back'?' ex-up':''}" aria-label="${esc(label)}" ${act(fn)}>${icon(i,19)}</button>`;
  const toggle = (label,on,fn,sub='') => `<button class="ex-tick" role="checkbox" aria-checked="${!!on}" ${act(fn)}><span>${on?icon('check',16):''}</span><b>${esc(label)}${sub?'<small>'+esc(sub)+'</small>':''}</b></button>`;
  function flip(a,x) { a.includes(x) ? a.splice(a.indexOf(x),1) : a.push(x); }
  function move(a,i,k) { a.splice(k,0,...a.splice(i,1)); render(); }
  function pick(obj,key,opts,after=render) {
    return wrap(list(Object.entries(opts),([k,label])=>chip(label,String(obj[key])===k,()=>{obj[key]=k;after(k);})));
  }
  function choose(title,options,fn,current) {
    sheet(title,card(list(Object.entries(options),([k,v])=>row(v,'',()=>{close();fn(k);render();},k===String(current)?'check':''))));
  }
  function edit(title,html,fn) {
    sheet(title,html,primary(save(),()=>{if(fn()!==false){close();render();}}));
  }
  function date(d,start=S.trip.start) {
    if(!start) return '—';
    const dt=new Date(start+'T00:00:00Z');
    dt.setUTCDate(dt.getUTCDate()+d-1);
    return dt.toISOString().slice(0,10);
  }
  const stamp = () => new Date().toLocaleString('sv-SE').slice(0,16);
  const dayLabel = d => 'D'+d+' · '+T.dateOf(d).slice(5).replace('-','/')+' '+city(d);
  const dayOpts = () => Object.fromEntries(days().map(d=>[d,dayLabel(d)]));
  function dayRange(o,fn=render) {
    const days=o.items?[...new Set(o.items.map(a=>a.origin))].sort((a,b)=>a-b):T.dayList();
    return wrap(chip(all(),o.days.length===days.length,()=>{o.days=o.days.length===days.length?[]:[...days];fn();})+
      list(days,d=>chip('D'+d,o.days.includes(d),()=>{flip(o.days,d);o.days.sort((a,b)=>a-b);fn();})));
  }
  const localBook = () => t('日常账本','日常の家計簿');
  const books = () => ({home:localBook(),away:t('家庭账本','家族の家計簿')});
  const modes = () => ({merge:tripTitle(),new:t('新建旅行','新しい旅行'),alt:t('另存方案','別プラン'),library:t('个人地点库','マイスポット')});
  const jobs = () => ({route:t('一段交通','乗換ルート'),trip:t('整份行程','旅程全体'),order:t('订单与票据','予約・チケット'),spots:t('地点收藏','スポット収集'),
    plan:t('AI 规划','AI で旅を計画'),change:t('调整行程','旅程を調整'),check:t('只读检查','チェックのみ'),binary:t('修改旅行包','旅行ファイルを編集'),native:t('本机导入','端末に取り込む')});
  const extract = () => Object.fromEntries(Object.entries(jobs()).slice(0,4));
  const steps = () => ({local:t('草稿','下書き'),sent:t('传输中','転送中'),work:t('办理中','処理中'),need:t('待补件','追加資料待ち'),ready:t('可领取','受取可能'),review:t('核对中','確認中'),done:t('已应用','反映済み'),undo:t('已撤销','取消済み'),reject:t('已拒绝','却下済み'),read:t('已查阅','閲覧済み')});
  const isNetBlocked = () => ['offline','quota','error','denied','loading'].includes(S.scenario);
  function network() {
    if (!isNetBlocked()) return '';
    const msg = {offline:t('离线 · 可存原件、手填或暂存草稿','オフライン · 原本の保存・手入力・下書きは利用可能'),
      error:t('连接失败，保留当前进度','接続失敗。進捗は保存されています'),quota:t('无法确认免费额度，已暂停传输','無料枠を確認できないため転送を停止中'),
      denied:t('尚未授权工作台访问','ワークスペースへのアクセス未許可'),loading:t('正在核对服务能力…','対応機能を確認中…')};
    return card(demoRow(msg[S.scenario],t('模拟恢复','復帰デモ'),()=>{S.scenario='normal';render();},'refresh'),'ex-network');
  }
  function online(fn) {
    return ()=>{if(isNetBlocked()) return sheet(t('暂时无法连接','接続できません'),network(),btn(t('保留进度','進捗を保存'),close));fn();};
  }
  function hero(kicker,title,sub,pic,fn) {
    const tag=fn?'button':'div';
    return `<${tag} class="ex-hero" ${fn?act(fn):''}><span class="ex-scene">${art(pic)}</span><span class="ex-caption"><small>${esc(kicker)}</small><strong>${esc(title)}</strong><span>${esc(sub)}</span></span>${fn?icon('right'):''}</${tag}>`;
  }
  function ctx(p=S.params) {
    const requested=+p.day||p.days?.[0]||S.day,d=days().includes(requested)?requested:1, ns=S.days[d]||[], dest=p.before||p.node||p.to||p.toId;
    const match=v=>ns.find(n=>n.id===v||n.placeId===v);
    const to=match(dest)||ns.find(n=>n.placeId==='canal')||ns[1], from=match(p.after||p.from||p.fromId)||ns[ns.indexOf(to)-1];
    const booking=p.booking||p.order||'';
    const type=p.intent||p.kind||p.type||p.source||'';
    const kind=p.link||p.url||/^https?:/.test(p.text)||/place|favorite|spot|library/.test(type)?'spots':p.leg||p.fromId||dest||/leg|route|transport/.test(type)?'route':booking||/book|ticket|order|stay/.test(type)?'order':'trip';
    return {day:d,from:from?.id,to:to?.id,booking,kind,mode:p.create||p.newTrip||type==='create'?'new':type==='library'?'library':'merge',
      text:p.text||p.link||p.url||'',ids:p.ids||[],book:'home'};
  }
  const ends = c => [c.from,c.to].map(id=>S.days[c.day]?.find(n=>n.id===id));
  const routeLabel = c => ends(c).map(n=>n?name(n.placeId):'—').join(' → ');
  const focus = c => c.kind==='route'?routeLabel(c):c.booking?bookingLabel(c.booking):c.ids?.length?c.ids.map(name).join(' · '):modes()[c.mode];
  function selectLeg(c) {
    const ns=S.days[c.day]||[];
    sheet(dayLabel(c.day),ns.length<2?note(t('当天不足两站，请换日','別の日を選んでください')):card(list(ns.slice(1),(n,i)=>
      row(name(ns[i].placeId)+' → '+name(n.placeId),n.time,()=>{c.from=ns[i].id;c.to=n.id;close();render();},c.to===n.id?'check':'route'))));
  }
  function target(c) {
    const day=t('行程日','日程'), dest=t('导入到','取り込み先');
    return card(row(dest,modes()[c.mode],()=>choose(dest,modes(),k=>{c.mode=k;if(k==='library')c.kind='spots';},c.mode),'bag',books()[c.book])+
      row(day,dayLabel(c.day),()=>choose(day,dayOpts(),k=>{c.day=+k;c.from=S.days[k][0]?.id;c.to=S.days[k][1]?.id;},c.day),'calendar')+
      (c.kind==='route'?row(t('目标区间','対象区間'),routeLabel(c),()=>selectLeg(c),'route'):'')+
      (c.kind==='order'?row(t('关联订单','紐づける予約'),bookingLabel(c.booking),()=>choose(jobs().order,{'':t('新建候选','新規候補'),...orderNames()},k=>c.booking=k,c.booking),'ticket'):''));
  }

  // Each source keeps the untouched original and an independent page/crop selection.
  const samples = () => ({
    route:['Sapporo–Otaru.pdf',3,2.6,'train'],trip:['Hokkaido_D1-8.pdf',8,6.4,'cover'],
    order:['Sapporo_Grand.pdf',2,1.8,'hotel'],ticket:['Canal_Cruise.pdf',1,0.3,'canal'],spots:['Otaru.png',1,0.6,'canal'],
    map:['Line_map.png',1,0.4,'train'],sheet:['Day_2-3.xlsx',1,0.2,'city'],shot:['Yahoo!_01.jpg',1,0.9,'train']
  });
  function sample(k,origin='sample') {
    const [title,n,size,pic]=samples()[k];
    return {id:uid(),k,title,n,size,pic,origin,pages:Array.from({length:n},(_,i)=>i+1),crop:{},roles:k==='route'?{3:'order'}:{}};
  }
  function sourceText(txt) {
    return {...sample('spots','paste'),k:'text',title:/^https?:/.test(txt)?t('分享链接','共有リンク'):t('粘贴文字','貼り付けたテキスト'),txt,size:0};
  }
  const origins = () => ({paste:t('剪贴板','クリップボード'),sample:t('示例','サンプル'),share:t('系统分享示例','共有デモ'),album:t('相册','写真'),file:t('本机文件','端末ファイル'),pack:t('旅行包','旅行ファイル')});
  const sourceInfo = f => origins()[f.origin]+' · '+(f.txt?f.txt.slice(0,90):f.size+' MB · '+(f.pages.length?'P'+f.pages.join(', '):t('未选页','未選択')))+(Object.keys(f.crop).some(i=>f.pages.includes(+i))?' · '+t('已裁剪','切取済み'):'');
  const fileRow = (f,fn,sub) => row(f.title,'',fn,f.txt?'copy':'file',sub||sourceInfo(f));
  function filesPicker(accept,done) {
    const el=document.createElement('input');
    el.type='file';el.multiple=true;el.accept=accept;
    el.onchange=()=>{
      const files=Array.from(el.files);
      if(!files.length)return;
      const native=files.find(f=>/\.yohaku(-trip)?$/i.test(f.name));
      if(native) {
        const route=/\.yohaku$/i.test(native.name)?'backup':'package';
        sheet(native.name,note(t('原型无法验证真实原生文件。未读取或应用。可改用演示包。','実ファイルはこのデモで検証できません。読み込み・変更は行っていません。サンプルで試せます。'),true),
          primary(t('查看示例包','サンプルを開く'),()=>go(route,{open:true})));
      }
      const sources=files.filter(f=>! /\.yohaku(-trip)?$/i.test(f.name)).map(f=>{
        const image=/^image\/(jpeg|png|webp|gif)$/.test(f.type);
        return {...sample('spots',accept?'album':'file'),k:'real',title:f.name,size:+(f.size/1e6).toFixed(2),bytes:f.size,
          pdf:/\.pdf$/i.test(f.name),url:image?URL.createObjectURL(f):''};
      });
      if(sources.length){done(sources);if(native)toast(t('原生文件另行处理，未加入批次','ネイティブファイルは対象外です'));}
    };
    el.click();
  }
  function doc(f,p,masked=false) {
    const crop=masked?f.crop[p]:null;
    const pageTitle=f.k==='route'?[t('去程 · 平日','往路 · 平日'),t('返程 · 周末','復路 · 土日'),t('预约单','予約票')][p-1]:f.k==='trip'?dayLabel(p):f.k==='order'?name('hotel'):f.title;
    const content=f.url?`<img src="${esc(f.url)}" alt="${esc(f.title)}">`:f.txt?`<p>${esc(f.txt)}</p>`:
      f.k==='real'?note(t('仅显示文件信息。实际内容不解析。','ファイル情報のみ。内容は解析しません。')):`
      <div class="ex-docpic">${art(f.pic)}</div><strong>${esc(pageTitle)}</strong>
      ${f.k==='route'&&p<3||f.k==='shot'?'<b>'+ (p===2?'小樽 → 札幌':'札幌 → 小樽')+'</b><hr>01　'+(p===2?'17:14　→　17:59':'08:52　→　09:25')+'　¥800<hr>02　'+(p===2?'18:10　→　19:18':'09:05　→　10:13')+'　¥730':
      f.k==='order'||p===3&&f.k==='route'?'02/08 — 02/11　× 3<hr>2 ADULTS　　¥45,000<hr>SP-2048':
      f.k==='ticket'?'小樽運河クルーズ · 16:00 · ¥8,000':f.k==='map'?'札幌 ┄ 手稲 ┄ 小樽':list((S.days[p]||[]).slice(0,4),n=>'<hr>'+esc(n.time+'　'+name(n.placeId)))}`;
    return `<div class="ex-doc"><div class="ex-leaf" ${crop?'style="clip-path:inset('+crop.map(n=>n+'%').join(' ')+')"':''}><small>${esc(f.title)}　${p} / ${f.n}</small>${content}</div></div>`;
  }
  function original(f,index=0,only=false) {
    const sequence=only?f.pages:Array.from({length:f.n},(_,i)=>i+1);
    if(!sequence.length)return sheet(f.title,note(t('未选页，请先选择要提交的页面。','ページ未選択です。送信するページを選んでください。')));
    const p=sequence[index];
    sheet(f.title,doc(f,p,only)+wrap(list(sequence,(n,i)=>chip('P'+n,p===n,()=>original(f,i,only))))+
      (f.txt&&/^https?:/.test(f.txt)?note(t('链接需要联网，演示不外跳','リンクはオンライン専用。デモでは外部に移動しません')):''));
  }
  function cropPage(f,p) {
    const crop=f.crop[p]||[8,5,16,5];
    const labels=[t('上','上'),t('右','右'),t('下','下'),t('左','左')];
    sheet(t('裁剪副本','コピーを切り取る')+' · P'+p,doc(f,p)+
      `<div class="ex-sliders">${list(labels,(l,i)=>`<label>${l}<input id="ex-cut${i}" type="range" min="0" max="45" value="${crop[i]}"></label>`)}</div>`,
      btn(t('还原','元に戻す'),()=>{delete f.crop[p];close();render();})+primary(save(),()=>{f.crop[p]=read();close();render();}));
    const read=()=>labels.map((_,i)=>+val('cut'+i));
    const paint=()=>document.querySelector('#veil .ex-leaf').style.clipPath='inset('+read().map(n=>n+'%').join(' ')+')';
    labels.forEach((_,i)=>$('cut'+i).oninput=paint);paint();
  }
  function batch(id) {return db().batches.find(b=>b.id===id);}
  function make(c,files=[],state='local') {
    const b={...c,id:uid(),tripId:S.trip.id,tripName:tripTitle(),files,state,days:[c.day],scope:[],recordSource:recordLabels(),records:[],fields:['title'],rev:1,when:stamp(),request:'',keep:false};
    db().batches.unshift(b);return b;
  }
  function get(fallback) {
    if(!batch(S.params.x)) S.params.x=fallback().id;
    return batch(S.params.x);
  }
  function start(c,files) { go('exSources',{x:make(c,files).id}); }
  function paste(c,done) {
    sheet(t('文字或链接','テキスト・リンク'),memo(t('粘贴内容','貼り付ける内容'),'paste',c.text||''),
      btn(t('填入示例','入力例'),()=>{$('paste').value='小樽運河 → 北一硝子三号館\nhttps://example.invalid/otaru';},'btn demo-only')+
      primary(t('添加','追加'),()=>{if(!val('paste'))return toast(t('请输入内容','内容を入力してください'));const f=sourceText(val('paste'));close();done([f]);}));
  }
  function samplePicker(c,done,share=false) {
    const opts={route:jobs().route,trip:jobs().trip,order:jobs().order,spots:jobs().spots,ticket:t('游船票','運河クルーズ券'),map:t('只有线路图','路線図のみ'),sheet:t('行程表格','旅程表'),shot:t('换乘截图','乗換スクリーンショット')};
    sheet(share?t('分享至余量 · 演示','余量に共有・デモ'):t('示例资料','サンプル資料'),
      card(list(Object.entries(opts),([k,label])=>row(label,samples()[k][1]+' P',()=>{
        close();done([sample(k,share?'share':'sample')],k in extract()?k:k==='sheet'?'trip':k==='ticket'?'order':'route');
      },k==='shot'?'image':'file',samples()[k][0])))+
      card(demoRow(tripTitle()+'.yohaku-trip',t('离线','オフライン'),()=>go('package',{open:true}),'download')));
  }
  function addSource(c,done) {
    sheet(t('追加资料','資料を追加'),card(row(t('从文件导入','ファイルを選択'),'',()=>{close();filesPicker('',done);},'file')+
      row(t('相册','写真'),'',()=>{close();filesPicker('image/*',done);},'image')+
      row(t('粘贴文字或链接','テキスト・リンク'),'',()=>paste(c,done),'copy')+
      demoRow(t('示例资料','サンプル資料'),'',()=>samplePicker(c,done),'book')+
      list(db().files,f=>fileRow(f,()=>{close();done([copy(f)]);}))));
  }
  function manual(c) {
    go(({route:'leg',trip:'add',order:'booking',spots:'search'})[c.kind]||'add',{day:c.day,from:c.from,to:c.to,node:c.to,id:c.booking});
  }
  page('import',()=>{
    const c=S.params.exCtx ||= ctx(), done=(fs,k)=>start({...c,kind:k||c.kind},fs);
    return {title:t('导入资料','資料を取り込む'),actions:history(),body:
      hero('01   /   FILES',t('从文件导入','ファイルを選択'),t('PDF、图片、表格等 · 可多选','PDF・画像・表など複数選択可'),'bag',()=>filesPicker('',done))+
      wrap(btn(t('相册','写真'),()=>filesPicker('image/*',done),'btn','image')+btn(t('粘贴','貼り付け'),()=>paste(c,done),'btn','copy')+
        btn(t('系统分享','共有デモ'),()=>samplePicker(c,done,true),'btn','share'))+
      (c.text?card(row(c.text.slice(0,72),t('添加','追加'),()=>done([sourceText(c.text)]),'copy')):'')+
      section(t('导入用途','取り込み方法'),pick(c,'kind',extract())+target(c),btn(t('手填','手入力'),()=>manual(c),'link','edit'))+
      card(demoRow(t('试用示例资料','サンプルで試す'),t('选页与裁剪','ページ選択・切取'),()=>samplePicker(c,done),'file')+
        row(t('仅存附件','添付のみ保存'),t('本机','端末内'),()=>filesPicker('',fs=>saveFiles({...c,files:fs})),'download')+
        row(t('旅行计划文件','旅行ファイル'),'.yohaku-trip',()=>go('package',{open:true}),'bag')+
        row(t('云端办理','クラウド処理'),demo(),()=>go('cloud',c),'cloud'))+
      network()+note(t('外部资料由云端提取。选文件不会上传。','外部資料の読み取りはクラウドで行います。選択だけでは送信されません。'))+
      (db().files.length?section(t('本机原件','端末内の原本'),card(list(db().files,f=>fileRow(f,()=>original(f),f.owner)))):'')};
  });
  function attach(orderId,f,batchId) {
    const owner=bookingLabel(orderId);
    if(db().files.some(x=>x.id===f.id&&x.orderId===orderId))return;
    const kind=f.txt?/^https?:/.test(f.txt)?'web':'file':f.url||/\.(png|jpe?g|webp)$/i.test(f.title)?'photo':/\.pdf$/i.test(f.title)?'pdf':'file';
    const fileId=T.bookAttach(orderId,{name:f.title,kind,pages:f.n,src:f.url||f.txt});
    db().files.push({...copy(f),owner,orderId,fileId,batch:batchId});
    return fileId;
  }
  function saveFiles(b) {
    if(!b.files.length)return toast(t('请先选文件','資料を選んでください'));
    const owners={trip:tripTitle(),day:dayLabel(b.day),draft:t('仅暂存','一時保存')};
    if(ends(b).every(Boolean))owners.route=routeLabel(b);
    const orderChoices=Object.fromEntries(Object.entries(orderNames()).sort(([a],[z])=>Number(z===b.booking)-Number(a===b.booking))
      .map(([id,label])=>['order/'+id,label]));
    choose(t('原件关联到','原本の保存先'),{...orderChoices,...owners},k=>{
      const orderId=k.startsWith('order/')?k.slice(6):null;
      for(const f of b.files){
        if(orderId)attach(orderId,f);
        else if(!db().files.some(s=>s.id===f.id&&s.owner===owners[k]))db().files.push({...copy(f),owner:owners[k]});
      }
      b.local=orderId?bookingLabel(orderId):owners[k];b.keep=true;
      toast(orderId?t('已关联至 ','紐づけました・')+b.local:t('已暂存原件 · 无云端任务','原本を一時保存・クラウド処理なし'));
    });
  }
  page('exSources',()=>{
    const b=get(()=>make(ctx(),[sample('route')]));
    if(b.state!=='local'&&!b.extra)return taskView(b);
    const files=b.extra||b.files,done=fs=>{files.push(...fs);render();};
    return {title:b.extra?t('补交资料','追加資料'):t('整理资料','資料を整理'),actions:btn(t('追加','追加'),()=>addSource(b,done),'link','add'),
      body:(b.extra?note(t('仅追加新资料，旧结果将失效。','資料を追加すると前の結果は無効になります。')):(b.kind in extract()?pick(b,'kind',extract()):badge(jobs()[b.kind]))+target(b))+
        list(files,(f,i)=>section('0'+(i+1)+'  /  '+origins()[f.origin],card(fileRow(f,()=>original(f))+
          (f.pdf?note(t('实际 PDF 只展示文件信息。选页请用示例 PDF。','実際の PDF は情報のみ。ページ選択にはサンプルを利用できます。')):'')+
          (f.n>1||f.url||f.k!=='real'&&!f.txt?'<div class="ex-pages">'+list(Array.from({length:f.n},(_,j)=>j+1),p=>
            `<div class="ex-mini"><button aria-label="P${p}" ${act(()=>original(f,p-1))}>${doc(f,p,true)}</button>`+
              toggle('P'+p,f.pages.includes(p),()=>{flip(f.pages,p);f.pages.sort((a,b)=>a-b);render();})+
              btn(f.crop[p]?t('改裁剪','再編集'):t('裁剪','切取'),()=>cropPage(f,p),'link','edit')+
              btn(jobs()[f.roles[p]||b.kind],()=>choose('P'+p,extract(),v=>f.roles[p]=v,f.roles[p]||b.kind),'link')+'</div>')+'</div>':'')+
            (f.n>1?btn(f.pages.length===f.n?t('全不选','全解除'):t('全选','すべて選択'),()=>{f.pages=f.pages.length===f.n?[]:Array.from({length:f.n},(_,j)=>j+1);render();},'link'):'')
          ),wrap((i?tool('back',t('上移','上へ'),()=>move(files,i,i-1)):'')+(i<files.length-1?tool('down',t('下移','下へ'),()=>move(files,i,i+1)):'')+tool('trash',t('移出批次','一覧から外す'),()=>{files.splice(i,1);render();})) ))+
        btn(t('追加文件或文字','ファイル・テキストを追加'),()=>addSource(b,done),'btn','add')+
        (b.local?note(t('原件保存在 ','原本の保存先 ')+b.local):'')+network()+btn(t('手动填写','手入力'),()=>manual(b),'link','edit'),
      foot:(!b.extra?btn(t('只存原件','原本のみ保存'),()=>saveFiles(b)):'')+primary(t('核对提交','送信内容へ'),()=>{
        if(!files.length||files.some(f=>!f.pages.length))return toast(t('每份文件至少选一页','各ファイルでページを選択してください'));
        go('exSend',{x:b.id});
      },'cloud')};
  });
  const googleFields = () => ({title:t('地点名称','施設名'),address:t('地址','住所'),coord:t('坐标','位置'),hours:t('类别与营业时间','種類・営業時間'),
    rating:t('评分与评价','評価・クチコミ'),photo:t('地点照片','スポット写真'),map:t('地图链接','地図リンク')});
  const googleRisk = () => t('Google Maps · 存储与分发可能违反服务条款，未获额外授权。','Google Maps・保存や配布は利用規約と抵触する可能性があります。追加の許諾はありません。');
  const dataFor = id => ({
    canal:['小樽市港町 5','43.199, 141.001',t('运河 · 全天','運河・終日')],
    cake:['小樽市堺町 7-16','43.191, 141.007',t('甜品 · 09–18','洋菓子・09–18')],
    hotel:['札幌市中央区北1条西4','43.063, 141.351',t('酒店 · 全天','ホテル・終日')],
    otaru:['小樽市稲穂 2','43.198, 140.994',t('车站','駅')],
    sapporo:['札幌市北区北6条西4','43.068, 141.351',t('车站','駅')]
  }[id]||[]);
  function fieldPanel(o,places) {
    if(!places.length)return '';
    const labels=googleFields(),selected=o.fields.map(k=>labels[k]);
    function show(){
      sheet(t('选取地点资料','スポット情報の選択'),list(Object.entries(labels),([k,l])=>toggle(l,o.fields.includes(k),()=>{
        flip(o.fields,k);render();show();
      },k==='photo'||k==='rating'?'© M. Ito · Google Maps':''))+note(googleRisk()),primary(t('完成','完了'),close));
    }
    return card(row(t('已保存地点','保存済みスポット'),places.length+' · Google Maps',show,'pin',selected.join(' · ')||t('不包含','含めない')),'ex-place-mask')+
      (selected.length?note(googleRisk()):'');
  }
  const recordLabels = () => (S.moneyData?.entries||[]).filter(p=>!p.deleted).map(p=>(Array.isArray(p.name)?t(...p.name):p.name)+' · '+yen(p.base));
  const taskLink = b => go(b.state==='local'?(b.files.length&&!['binary','native'].includes(b.kind)?'exSources':'exSend'):b.state==='review'?'claim':'exTask',{x:b.id});
  function taskList(items) {
    if(!items.length)return '<div class="ex-empty"><span>'+art('empty')+'</span>'+t('暂无任务','タスクはありません')+'</div>';
    return card(list(items,b=>{
      const local=b.tripId===S.trip.id;
      return row(jobs()[b.kind],steps()[b.state],()=>local?taskLink(b):sheet(b.tripName,
        card(row(jobs()[b.kind],steps()[b.state],null,'history',b.when)),primary(t('打开所属旅行','この旅行を開く'),()=>T.openTrip(b.tripId))),
        b.kind==='native'?'file':'cloud',b.when+' · '+(local?focus(b):b.tripName));
    }));
  }
  function launch(kind,c) {
    const b=make({...c,kind});
    b.request={plan:!isSample()?tripTitle()+' · '+S.trip.start+' — '+S.trip.end:t('东京出发，北海道 8 日，美食和摄影，节奏宽松。','東京発、北海道8日間。食事と写真をゆっくり楽しむ。'),
      change:t('下雨时改去室内，保留预约。','雨の日は屋内へ。予約は維持。'),check:t('检查时间冲突和绕路。','時間の重なりや遠回りを確認。'),
      binary:t('调整最后两天，保留固定预约。','最後の2日間を調整し、固定の予約は維持。')}[kind]||'';
    if(kind==='plan'){b.mode='new';b.people=T.members().length;b.budget=S.trip.budget||150000;b.unit='head';}
    if(kind==='binary'){b.days=days().slice(-2);b.pack=copy(c.pack||examplePack());}
    if(['check','change'].includes(kind)) b.scope=S.days[c.day].map(n=>n.id);
    if(c.file)b.files.push({...sample('order'),title:c.file});
    if(c.text&&kind==='spots')b.files.push(sourceText(c.text));
    go('exSend',{x:b.id});
  }
  page('cloud',()=>{
    const c={...ctx(),file:S.params.file};
    const jobsNow=db().batches.filter(b=>!(b.state==='local'&&b.local)&&!['done','undo','reject','read'].includes(b.state));
    if(isSample()&&!db().seed&&S.scenario!=='empty'&&!db().batches.length){
      db().seed=true;make({...c,kind:'route'},[sample('shot','share')],'ready');
    }
    return {title:t('云端办理','クラウド処理'),actions:history(),body:
      hero('TRAVEL   /   AI',jobs().plan,t('目的地、预算与偏好','目的地・予算・好み'),'city',()=>launch('plan',c))+
      network()+section(dayLabel(c.day),card(row(jobs().change,t('保留预约','予約を維持'),()=>launch('change',c),'swap')+
        row(jobs().check,t('时间与绕路','時間と経路'),()=>launch('check',c),'search')+
        row(t('从资料提取','資料から読み取る'),focus(c),()=>go('import',S.params),'file')+
        (c.ids.length?row(t('整理选中地点','選択スポットを整理'),c.ids.length,()=>launch('spots',c),'pin',focus(c)):'')+
        (c.booking?row(t('核对订单','予約を確認'),c.file||bookingLabel(c.booking),()=>launch('order',c),'ticket'):'')+
        row(jobs().binary,'.yohaku-trip',()=>launch('binary',c),'bag')))+
        section(t('进行中','進行中'),taskList(jobsNow.length?jobsNow:db().batches.filter(b=>b.state==='ready')),badge(demo()))+
        note(t('仅演示办理流程，不上传文件或访问服务。','デモ専用です。送信や外部接続は行いません。'))};
  });
  function nodeRange(o) {
    const nodes=o.days.flatMap(d=>S.days[d]);
    return list(nodes,n=>toggle((n.time||'—')+' '+name(n.placeId),o.scope.includes(n.id),()=>{flip(o.scope,n.id);render();}));
  }
  function scopePlaces(b) {return [...new Set([...(b.ids||[]),...b.days.flatMap(d=>S.days[d]).filter(n=>b.scope.includes(n.id)).map(n=>n.placeId)].filter(Boolean))];}
  function pricePlan(b) {
    return card(row(t('预算与人数','予算と人数'),b.people+' × '+yen(b.unit==='head'?b.budget:Math.round(b.budget/b.people)),()=>
      edit(t('预算与人数','予算と人数'),input(t('人数','人数'),'people',b.people,'number')+input(t('预算（日元）','予算（円）'),'budget',b.budget,'number'),()=>{
        if(+val('people')<1||+val('budget')<=0)return false;b.people=+val('people');b.budget=+val('budget');
      }),'people')+pick(b,'unit',{head:t('每人预算','1人あたり'),group:t('全团预算','全員分')})+
      row(t('全团合计','合計'),yen(b.budget*(b.unit==='head'?b.people:1))));
  }
  function submissionSummary(b,fs) {
    return card(row(jobs()[b.kind],books()[b.book],null,'bag',focus(b)+' · '+b.days.map(d=>'D'+d).join(' / '))+
      (b.request?row(b.request,'',null,'edit'):'')+
      (b.pack?row(b.pack.title+'.yohaku-trip',b.pack.size+' MB',null,'file',b.pack.assets.join(' · ')):'')+
      list(fs,f=>fileRow(f,()=>original(f,0,true),sourceInfo(f)+' '+f.pages.map(p=>f.roles[p]?'P'+p+' '+jobs()[f.roles[p]]:'').join(' ')))+
      (scopePlaces(b).length?row(t('选择的地点','選択したスポット'),scopePlaces(b).length,null,'pin',scopePlaces(b).map(name).join(' / ')+' · '+b.fields.map(k=>googleFields()[k]).join(' · ')):'')+
      list(b.records,i=>row(b.recordSource[i],'',null,'wallet')));
  }
  page('exSend',()=>{
    const b=get(()=>make({...ctx(),kind:'change'}));
    if(b.state!=='local'&&!b.extra)return taskView(b);
    const fs=b.extra||b.files,oversize=fs.some(f=>f.bytes>=100000000||f.bytes===0)||fs.length>195;
    function confirm() {
      if(oversize)return toast(t('请缩小范围','範囲を縮小してください'));
      if(b.kind in extract()&&!fs.length&&!b.request)return toast(t('请添加资料','資料を追加してください'));
      if(fs.some(f=>!f.pages.length))return toast(t('请选页','ページを選択してください'));
      sheet(t('提交预览','送信プレビュー'),submissionSummary(b,fs)+
        note(t('原件可能含个人资料。选页和裁剪只提交重制副本，会失去文字层。','原本に個人情報が含まれる場合があります。切取・選択ページは画像化され文字層が失われます。'),true)+
        note(t('演示不会传输任何内容。','デモでは一切送信されません。')),
        primary(t('模拟提交','送信を試す'),online(()=>{
          if(b.extra){b.files.push(...b.extra);delete b.extra;b.rev++;delete b.review;b.part=0;}
          else b.base=copy(S.days);
          b.state='sent';go('exTask',{x:b.id});
        }),'upload'));
    }
    return {title:t('核对提交内容','送信内容の確認'),body:network()+
      (b.extra?note(t('补件沿用原有范围和版本。','追加資料は元の対象とバージョンに紐づきます。')):target(b)+
        card(row(t('补充要求','要望'),'',()=>edit(jobs()[b.kind],memo(t('要求','要望'),'request',b.request),()=>{b.request=val('request');}),'edit',b.request||'—'))+
        (b.kind==='plan'?pricePlan(b):'')+
        (b.pack?section(t('整包修改','ファイル全体を編集'),packInfo(b.pack)+note(t('回件含原附件及变更说明，下载后再决定是否合并。','添付原本と変更点を含むファイルを受け取った後で統合を選べます。'))):
          section(t('附带的行程','添付する旅程'),dayRange(b,()=>{b.scope=b.days.flatMap(d=>S.days[d].map(n=>n.id));render();})+
            (b.days.some(d=>S.days[d].length)?'<details class="ex-fold"><summary>'+t('逐站选择','スポットを選択')+' · '+b.scope.length+'</summary>'+nodeRange(b)+'</details>':'')+
            fieldPanel(b,scopePlaces(b)))+
          '<details class="ex-fold"><summary>'+t('附带流水','取引を添付')+' · '+b.records.length+'</summary>'+list(b.recordSource,(l,i)=>toggle(l,b.records.includes(i),()=>{flip(b.records,i);render();}))+'</details>'))+
      section(t('源文件','資料'),(fs.length?card(list(fs,f=>fileRow(f,()=>original(f,0,true)))):'')+
        btn(t('选文件、粘贴或使用示例','ファイル・貼り付け・サンプル'),()=>addSource(b,items=>{fs.push(...items);go('exSources',{x:b.id});}),'btn','add'),
        fs.length?btn(t('整理','整理'),()=>go('exSources',{x:b.id}),'link'):'')+
      (oversize?note(t('单件须大于 0 且小于 100 MB，最多 195 件。','1件は0より大きく100 MB未満、195件まで。'),true):'')+
      note(t('只在当前页面模拟，刷新后清空。','画面内でのデモです。再読み込みで消去されます。')),
      foot:btn(t('暂存','下書き'),()=>go('cloud'))+primary(b.extra?t('确认补件','追加を確認'):t('交给云端办理','クラウド処理へ'),online(confirm),'cloud')};
  });
  function setStep(b,s) {b.state=s;render(0);}
  function more(b) {
    b.extra ||= [];b.state='need';go('exSources',{x:b.id});
  }
  function taskView(b) {
    if(['done','undo','read','reject'].includes(b.state))return receipt(b);
    const stage=['sent','work','need','ready','review'].indexOf(b.state);
    const ready=b.state==='ready',binary=b.kind==='binary';
    const advance=()=>{
      if(b.state==='sent')setStep(b,'work');
      else if(b.state==='work')setStep(b,'ready');
      else if(b.state==='need')more(b);
      else if(binary&&ready&&!(b.part>=3)){b.part=(b.part||0)+1;render();}
      else {b.state='review';go('claim',{x:b.id});}
    };
    return {title:jobs()[b.kind],actions:history(),body:
      hero(demo()+'   /   #'+b.id,steps()[b.state],b.when,binary?'bag':'train')+
      `<div class="ex-progress"><progress max="4" value="${Math.max(1,stage+1)}"></progress>${list([t('发送','送信'),t('办理','処理'),t('核对资料','資料確認'),t('领取','受取')],(s,i)=>'<small class="'+(i===stage?'ex-live':'')+'">'+s+'</small>')}</div>`+
      network()+(b.state==='need'?note(t('请补充清晰的原页或文字，现有草稿暂停应用。','鮮明な原本かテキストを追加してください。前の下書きの反映は停止中です。'),true):'')+
      (binary&&ready?card(row(b.pack.title+'_R8.yohaku-trip',(b.part||0)+' / 3',null,'download',t('二进制分片 · 另附变更说明','分割データ・変更点付き'))+
        row(t('文件校验','ファイル検証'),b.part===3?t('演示通过','検証デモ完了'):t('等待完整文件','全データ待ち'))):'')+
      section(t('提交版本','送信バージョン')+' '+b.rev,submissionSummary(b,b.files))+
      (b.state==='work'?btn(t('模拟需要补件','資料不足を再現'),()=>setStep(b,'need'),'btn demo-only','add'):'')+
      (b.state==='sent'||ready&&binary?btn(t('模拟传输中断','転送中断を再現'),()=>{S.scenario='offline';render();},'link demo-only'):'')+
      (b.state==='review'?note(t('已领取，尚未应用。','受取済み・未反映')):''),
      foot:primary(b.state==='need'?t('补充资料','資料を追加'):b.state==='review'?t('继续核对','確認に戻る'):ready?(binary&&!(b.part>=3)?t('接收下一片','次の分割を受信'):t('领取结果','結果を受け取る')):t('模拟下一步','次へ進む（デモ）'),
        ['need','review'].includes(b.state)?advance:online(advance),'arrow')};
  }
  page('exTask',()=>taskView(get(()=>make({...ctx(),kind:'trip'},[sample('trip')],'ready'))));
  page('exHistory',()=>{
    S.params.filter??='current';
    return {title:t('导入与办理历史','取込・処理履歴'),body:pick(S.params,'filter',{current:tripTitle(),all:t('全部旅行','すべての旅行')})+taskList(S.params.filter==='all'?Object.values(store().trips).flatMap(o=>o.batches).sort((a,z)=>z.id-a.id):db().batches)+
    (db().files.length?section(t('仅存本机','端末のみ'),card(list(db().files,f=>fileRow(f,()=>original(f),f.owner)))):''),
    foot:btn(t('导入资料','資料を取り込む'),()=>go('import'),'btn','add')+primary(t('云端办理','クラウド処理'),()=>go('cloud'),'cloud')};
  });
  const scopeLabels = () => ({stop:t('每日安排','日程'),route:t('交通','交通'),stay:t('住宿','宿泊'),ticket:t('票据与预约','チケット・予約'),spot:t('收藏','お気に入り'),reminder:t('提醒','通知'),note:t('备注与链接','メモ・リンク')});
  const routeOptions = b => {
    const f=b.files.find(f=>f.k==='route'),reverse=f?.pages.includes(2)&&!f.pages.includes(1);
    if(b.files[0]?.k==='map')return [{line:'札幌 ┄ 手稲 ┄ 小樽',start:'',end:'',fare:null,duration:null,mode:'train',via:t('只有站序','停車順のみ')}];
    return [
      {line:'JR · 快速 81',start:reverse?'17:14':'08:52',end:reverse?'17:59':'09:25',duration:reverse?45:33,fare:800,mode:'train',via:t('直达 · 3 号站台 · IC','直通・3番線・IC')},
      {line:'JR · 普通 + BUS 11',start:reverse?'18:10':'09:05',end:reverse?'19:18':'10:13',duration:68,fare:730,mode:'mixed',via:t('手稻换乘 1 次 · 等候 8 分 · 现金','手稲で乗換1回・待ち8分・現金')}
    ];
  };
  const dayOf=(iso,start=S.trip.start)=>1+(Date.parse(iso)-Date.parse(start))/86400000;
  const duration=o=>dayOf(o.end,o.date)-1;
  const isOrder=a=>a.type==='stay'||a.type==='ticket';
  // An order projection, a station visit and a second visit to the same place are distinct.
  const sourceKey=(item,tripId)=>item.exchangeSource||tripId+'/'+item.id;
  const requestedTime=n=>n.preferredTime||n.time;
  function targetNode(nodes,b,a){
    if(a.leg||a.change)return nodes?.find(n=>n.id===(a.leg?b.to:a.change));
    if(a.source)return nodes?.find(n=>sourceKey(n,b.tripId)===a.source);
  }
  function matchedOrder(r,a){
    if(!isOrder(a)||r.mode!=='merge')return;
    return T.bookDB().orders.find(o=>{
      if(!active(o))return false;
      if(a.linked)return o.id===a.linked;
      if(a.orderSource)return sourceKey(o,S.trip.id)===a.orderSource;
      return (a.type==='stay')===(o.type==='stay')&&o.date===date(a.day,r.start)&&
        o.time===a.time&&(T.bookTitle(o)===itemName(a)||isSample()&&o.id==='hotel'&&a.place==='hotel');
    });
  }
  function draft(b) {
    const o=b.pack, mode=b.kind==='native'?'new':b.mode;
    const r={zone:o?.zone||S.trip.zone,title:o?.title||tripTitle(),start:o?.start||S.trip.start,end:o?.end||S.trip.end,mode,book:b.book,items:[],choice:0,
      lines:routeOptions(b),policy:'replace',version:0,scope:[],mapping:{},deps:true,fields:o?.fields||['title']};
    const add=(d,id,type,extras={})=>{
      const source=b.files.find(f=>f.k==='trip')?'sample:trip/'+d+'/'+type:'batch:'+b.id+'/'+r.items.length;
      r.items.push({day:d,origin:d,place:id,type,time:'',on:true,cost:0,source,...extras});
    };
    const routePDF=b.files.find(f=>f.k==='route');
    const hasRoute=!routePDF||routePDF.pages.some(p=>(routePDF.roles[p]||b.kind)==='route');
    if(b.kind==='route'&&hasRoute) {
      add(b.day,'otaru','route',{leg:true});
      if(b.files.some(f=>f.k==='route'&&f.pages.includes(1)&&f.pages.includes(2)))
        add(b.day,'sapporo','route',{time:'17:14',cost:800,return:true,on:false});
    }
    if(['trip','plan','binary','native'].includes(b.kind)) {
      const pdf=b.files.find(f=>f.k==='trip');
      const places=['airport','tower','glass','onsen','valley','bay','market','sapporo'];
      const local=!pdf&&!isSample()&&b.kind!=='native';
      if(pdf&&mode==='new'){
        r.title=t('北海道冬季旅行','北海道 冬の旅');
        r.zone='Asia/Tokyo';r.end=date(pdf.n,r.start);
        r.dayCities=Object.fromEntries(T.dayList(r).map(d=>[d,T.city(d,{sample:true})]));
      }
      (pdf?Array.from({length:pdf.n},(_,i)=>i+1):T.dayList(r)).forEach((d,i)=>{
        if(pdf&&(!pdf.pages.includes(d)||pdf.roles[d]&&pdf.roles[d]!=='trip'))return;
        if(b.kind==='binary'&&!b.days.includes(d))return;
        const nodes=o?.nodes?.[d];
        if(nodes&&b.kind==='native'){
          for(const n of nodes){
            if(n.booking||n.anchor&&n.id!=='n-hotel')continue;
            // The original sample predates explicit booking references. Only the
            // departure and the meal are generated again by the reservation importer.
            const projection=o.sample&&!n.released&&({'n-sapporo':'jr','n-sushi':'sushi'})[n.id];
            if(projection&&o.orders.some(x=>x.originalId===projection))continue;
            add(d,n.placeId,n.kind==='note'?'note':'stop',{time:requestedTime(n),cost:n.cost||0,title:n.title,mins:n.minutes,
              source:sourceKey(n,o.tripId),sourceNode:n});
          }
        }
        else if(b.kind==='binary'){
          const n=nodes?.find(x=>!x.locked&&!x.anchor&&!x.booking&&x.placeId);
          if(!n)return;
          const time=({'n-market':'08:40','n-return':'11:30'})[n.id]||'09:30';
          add(d,n.placeId,'stop',{source:sourceKey(n,o.tripId),time,title:n.title,mins:n.minutes,cost:n.cost||0});
        }
        else if(local||!places[i]){
          const first=S.days[d]?.find(n=>!n.locked&&!n.anchor&&n.placeId);
          add(d,first?.placeId,'stop',{time:'09:30',title:first?name(first.placeId):city(d)+' · '+t('自由时间','自由時間')});
        }
        else add(d,places[i],'stop',{time:['13:00','10:20','14:10','15:00','09:45','14:00','08:40','11:30'][i],cost:d===3?1200:0});
      });
      if(!local&&!['binary','native'].includes(b.kind)&&(!pdf||pdf.pages.includes(3))&&T.dayList(r).includes(3)){
        add(3,'otaru','route',{time:'09:25',cost:800,on:false});
        add(3,'music','spot');add(3,'glass','note',{title:t('北门集合','北口集合')});
      }
    }
    if(b.kind==='change'){
      const n=(b.base||S.days)[b.day].find(n=>!n.locked&&!n.anchor&&!n.booking&&b.scope.includes(n.id)&&!['hotel','sapporo','airport'].includes(n.placeId));
      if(n)add(b.day,n.placeId,'stop',{time:requestedTime(n),mins:30,change:n.id});
      if(isSample())add(b.day,'music','stop',{time:'14:00'});
      else if(!n)add(b.day,null,'stop',{time:'14:00',title:t('室内备选','屋内の候補')});
    }
    if(b.kind==='spots'&&!b.files.every(f=>/^https?:/.test(f.txt))){
      if(b.ids?.length)b.ids.forEach(id=>add(b.day,id,'spot'));
      else {add(b.day,'glass','spot');add(b.day,'cake','spot',{on:false});add(b.day,'music','spot');}
    }
    if(b.kind!=='spots'&&b.files.some(f=>f.pages.some(p=>f.roles[p]==='spots')))add(b.day,'glass','spot');
    if(b.kind!=='route'&&b.files.some(f=>f.pages.some(p=>f.roles[p]==='route')))add(b.day,'otaru','route',{time:'09:25',cost:800});
    const addOrder=(d,id,type,props)=>{
      const key='order-'+r.items.length;
      add(d,id,type,{key,...props});
      const a=r.items.at(-1),existing=matchedOrder(r,a);
      if(!b.booking&&b.kind!=='order'&&existing)a.on=false;
      if(type==='stay')add(d,id,'reminder',{parent:key,lead:existing&&existing.remind!==''?Number(existing.remind):30,title:t('入住提醒','チェックイン通知')});
    };
    if(b.kind==='native'){
      for(const order of o.orders||[])addOrder(order.day,order.place,order.type,order);
      for(const id of o.saved||[])add(1,id,'spot');
    }else if(['order','trip','plan'].includes(b.kind)||b.files.some(f=>f.k==='order'||f.pages.some(p=>f.roles[p]==='order'))){
      const given=orderById(b.booking),pdf=b.files.find(f=>f.k==='trip');
      if(given&&active(given)){
        const d=Math.max(1,dayOf(given.date));
        addOrder(d,given.place,given.type==='stay'?'stay':'ticket',{linked:given.id,title:T.bookTitle(given),time:given.time,cost:+given.total||0,nights:duration(given)});
      }else if(b.files.some(f=>f.k==='ticket')){
        addOrder(b.day,'canal','ticket',{time:'16:00',cost:8000,title:'小樽運河クルーズ'});
      }else if(!pdf||pdf.pages.some(p=>p<=4)||b.files.some(f=>f.k==='order')){
        const hokkaido=!!pdf||isSample()||b.files.some(f=>f.k==='order'||f.k==='route');
        addOrder(1,hokkaido?'hotel':null,'stay',{title:hokkaido?name('hotel'):city(1)+' · '+t('住宿','宿泊'),time:'15:00',cost:45000,nights:3});
      }
    }
    if(b.kind==='native'||b.kind==='plan'||b.kind==='trip'){
      r.tasks=o?.tasks||[{name:t('核对出发时间','出発時刻を確認'),kind:0},{name:t('充电器','充電器'),kind:1}];
      r.takeTasks=true;
    }
    r.days=[...new Set(r.items.map(a=>a.origin))].sort((a,b)=>a-b);
    return r;
  }
  const included = (r,a) => a.on&&r.days.includes(a.origin)&&(!a.parent||r.items.some(x=>x.key===a.parent&&x.on&&r.days.includes(x.origin)))&&
    (r.mode!=='library'||a.place&&['spot','stop','stay'].includes(a.type))&&(r.mode!=='alt'||['stop','route','note'].includes(a.type));
  const selected = r=>r.items.filter(a=>included(r,a));
  const outOfRange = (r,a)=>!r.start||!r.end||date(a.day,r.start)>r.end;
  const itemName = a=>a.title||name(a.place)||'—';
  function dateEditor(r,copyFrom=null){
    const copying=!!copyFrom;
    const fresh=copying&&r.mode!=='copy';
    edit(copying?t('选择新的旅行日期','新しい期間を選択'):t('名称与日期','名前と日付'),
      (copying?note(t('原旅行 ','元の旅行 ')+copyFrom.start+' — '+copyFrom.end):'')+
      input(t('旅行名','旅行名'),'name',r.title)+
      input(t('开始日期','開始日'),'start',fresh?'':r.start,'date')+
      input(t('结束日期','終了日'),'end',fresh?'':r.end,'date')+
      '<p id="ex-date-error" role="alert" class="ex-alert"></p>',()=>{
        const title=val('name'),start=val('start'),end=val('end');
        const unchanged=copying&&start===copyFrom.start&&end===copyFrom.end;
        if(!title||!start||!end||start>end||unchanged){
          $('date-error').textContent=unchanged?t('请选择与原旅行不同的日期','元の旅行とは別の期間を選択してください'):t('请补齐名称和有效的起止日期','名前と正しい期間を指定してください');
          $(!title?'name':!start||unchanged?'start':'end').focus();
          return false;
        }
        Object.assign(r,{title,start,end});
        if(copying)r.mode='copy';
      });
    if(copying){
      $('start').onchange=()=>{
        if(val('start'))$('end').value=date(T.dayList(copyFrom).length,val('start'));
      };
      $('start').focus();
    }
  }
  function dates(b,r) {
    const len=1+(Date.parse(r.end)-Date.parse(r.start))/86400000;
    return card(row(r.title,len>0?len+t(' 天','日'):t('日期待补','日付未設定'),()=>dateEditor(r,r.mode==='copy'?b.pack:null),
      'calendar',r.start+' — '+r.end+' · '+(r.zone||S.trip.zone)));
  }
  function evidence(b,a) {
    const source=['stay','reminder','ticket'].includes(a.type)?'order':a.type==='route'?'route':'trip';
    const f=b.files.find(f=>f.k===source)||b.files.find(f=>f.pages.some(p=>f.roles[p]===source))||b.files[0];
    if(!f)return sheet(t('提出依据','根拠'),note(b.request||t('所选版本的项目','選択した版の項目')));
    const page=f.pages.find(p=>f.roles[p]===source)||(a.return?2:f.k==='trip'?a.origin:1);
    const i=Math.max(0,f.pages.indexOf(page));
    sheet(t('来源定位','出典'),doc(f,f.pages[i],true)+
      note(f.k==='sheet'?t('表 1 · 第 4 行','シート1・4行目'):f.k==='text'?t('原文片段','入力した原文'):f.title+' · P'+f.pages[i]),btn(t('查看选页','ページを見る'),()=>original(f,i,true)));
  }
  function editItem(b,a) {
    const r=b.review;
    if(a.parent)return edit(itemName(a),input(t('提前分钟','通知する分数'),'lead',a.lead,'number'),()=>{
      if(!val('lead')||+val('lead')<0)return false;a.lead=+val('lead');
    });
    sheet(itemName(a),input(t('标题','タイトル'),'title',itemName(a))+input(t('第几天','日目'),'day',a.day,'number')+
      input(t('当地时间','現地時刻'),'time',a.time,'time')+
      input(t('预计日元','見積額（円）'),'price',a.cost,'number')+
      (a.type==='stop'?input(t('停留分钟','滞在時間（分）'),'mins',a.mins??40,'number'):'')+
      (a.type==='stay'?input(t('住宿晚数','泊数'),'nights',a.nights||3,'number')+input(t('取消截止','キャンセル期限'),'deadline',a.deadline||'','datetime-local'):'')+
      row(t('原件与字段依据','原本と出典'),'',()=>evidence(b,a),'eye'),
      primary(save(),()=>{
        const day=+val('day');
        if(!T.dayList(r).includes(day)||!val('title')||+val('price')<0)return toast(t('核对天序、标题和金额','日程・名前・金額を確認してください'));
        Object.assign(a,{title:val('title'),day,time:val('time'),cost:+val('price'),edited:true});
        if(a.type==='stop')a.mins=+val('mins');
        if(a.type==='stay'){a.nights=+val('nights');a.deadline=val('deadline');const reminder=r.items.find(x=>x.parent===a.key);if(reminder)reminder.day=day;}
        close();render();
      }));
  }
  const routeData=(b,line)=>({mode:line.mode,travel:line.duration,fare:line.fare,summary:line.line+' · '+line.via,from:b.from,distance:null,depart:line.start,arrive:line.end});
  function missed(b,line){
    if(!line.start||!b.from||!S.days[b.day])return '';
    const ready=T.planSummary(b.day).rows.find(x=>x.n.id===b.from)?.end;
    const m=+line.start.slice(0,2)*60 + +line.start.slice(3);
    if(ready==null||ready<=m)return '';
    const time=String(Math.floor(ready/60)).padStart(2,'0')+':'+String(ready%60).padStart(2,'0');
    return note(time+t(' 才能出发，已错过 ',' に出発可能。乗車できない便 ')+line.start+t(' 班次。请改选更晚的班次或保留为备选。','。後の便に変更するか候補に保存してください。'),true);
  }
  function routes(b,r) {
    const route=b.files.find(f=>f.k==='route'),reverse=route?.pages.includes(2)&&!route.pages.includes(1);
    const l=r.lines[r.choice];
    return section(reverse?t('返程 · 周末','復路・土日'):t('去程 · 平日','往路・平日'),list(r.lines,(line,i)=>
      `<button class="ex-line" aria-pressed="${r.choice===i}" ${act(()=>{r.choice=i;render();})}><span>${icon(r.choice===i?'check':'train')} ${esc(line.line)}</span>
       <b>${esc(line.start||'—')} → ${esc(line.end||'—')}</b><strong>${line.fare==null?'—':yen(line.fare)}</strong>
       <small>${line.duration==null?t('班次、票价待填','時刻・運賃未定'):line.duration+t(' 分','分')} · ${esc(line.via)}</small></button>`)+
      missed(b,l)+card(row(t('换乘明细','乗換詳細'),l.line,()=>edit(t('编辑班次','便を編集'),input(t('线路','路線'),'line',l.line)+
        input(t('出发','出発'),'start',l.start,'time')+input(t('到达','到着'),'end',l.end,'time')+
        input(t('换乘、方向与出口','乗換・方向・出口'),'via',l.via)+input(t('预计票价 · JPY','運賃見積・JPY'),'fare',l.fare,'number'),()=>{
          const start=val('start'),end=val('end'),m=s=>+s.slice(0,2)*60 + +s.slice(3);
          Object.assign(l,{line:val('line'),start,end,via:val('via'),fare:val('fare')===''?null:+val('fare'),duration:start&&end?(m(end)-m(start)+1440)%1440:null});
        }),'edit',l.end&&l.end<l.start?t('次日抵达','翌日着'):l.via)+
        row(dayLabel(b.day),routeLabel(b),()=>selectLeg(b),'route')+
        row(t('更换日期','日付を変更'),'',()=>choose(t('行程日','日程'),dayOpts(),k=>{b.day=+k;b.to=S.days[k][1]?.id;b.from=S.days[k][0]?.id;r.items.filter(a=>a.leg).forEach(a=>a.day=b.day);},b.day),'calendar'))+
      pick(r,'policy',{replace:t('替换移动','区間を置換'),insert:t('插入固定车次','固定便を挿入'),alt:t('留作备选','候補に保存')},k=>{r.mode=k==='alt'?'alt':'merge';render();})+
      note(t('仅作计划，原票与付款保留。','予定のみ。既存の券・支払いは維持されます。'))+
      (r.lines.length>1?toggle(t('其余班次留作备选','他の便を候補に残す'),r.saveOther,()=>{r.saveOther=!r.saveOther;render();}):''),
      btn(t('原页','原本'),()=>evidence(b,r.items[0]),'link','file'));
  }
  function itemRows(b,r) {
    const types=[...new Set(r.items.map(a=>a.type))];
    const ai=['plan','change','binary'].includes(b.kind);
    return (b.kind==='route'?'':section(t('选择内容','内容を選択'),dayRange(r)+wrap(list(types,k=>{
      const items=r.items.filter(a=>a.type===k),on=items.some(a=>a.on);
      return chip(scopeLabels()[k]+' '+items.filter(a=>included(r,a)).length,on,()=>{items.forEach(a=>a.on=!on);render();});
    }))))+
    list([...new Set(r.items.map(a=>a.origin))].sort((a,b)=>a-b),d=>{
      const items=r.items.filter(a=>a.origin===d&&!a.leg);
      if(!items.length||!r.days.includes(d))return '';
      return section('D'+d+'  →  '+date(d,r.start),card(list(items,a=>{
        const dep=a.parent&&!r.items.some(x=>x.key===a.parent&&x.on);
        const detail=a.type==='stay'?(a.nights||3)+t(' 晚 · 1 份订单','泊・予約1件')+(a.deadline?' · '+a.deadline:''):
          dep?t('已随住宿排除','宿泊と一緒に除外'):a.return?t('返程 · 周末','復路・土日'):a.change&&b.kind==='change'?t('停留缩短至 30 分钟','滞在を30分に短縮'):
          a.type==='reminder'?a.lead+t(' 分钟前','分前'):a.edited?t('本人修订','手動修正'):ai?t('AI 建议','AI 提案'):t('原件示例','原本の例');
        return '<div class="ex-editline">'+toggle(itemName(a),included(r,a),()=>{if(dep)return toast(t('请先选住宿','先に宿泊を選択してください'));a.on=!a.on;render();},
          ['D'+a.day,a.time,detail,a.cost?yen(a.cost):''].filter(Boolean).join(' · '))+tool('eye',t('查看来源','出典を見る'),()=>evidence(b,a))+tool('edit',t('修改','編集'),()=>editItem(b,a))+'</div>'+
          (included(r,a)&&outOfRange(r,a)?note(t('超出旅行日期，请换日或排除。','期間外です。日付変更または除外してください。'),true):'');
      })),btn(t('对应日期','日付の対応'),()=>choose('D'+d,Object.fromEntries(T.dayList(r).map(x=>[x,'D'+x+' · '+date(x,r.start)])),k=>{items.forEach(a=>a.day=+k);}), 'link'));
    });
  }
  function issues(b,r) {
    let html='';
    if(b.files.some(f=>/^https?:/.test(f.txt)))html+=note(t('私有链接无法读取，未提取该链接。可补交文件。','非公開リンクは未読のため対象外です。資料を追加できます。'),true);
    if(b.files.length>1)html+=note(t('重叠截图按同一来源段合并。扫描页底部未读清。','重なる画像は同一区間として統合。スキャン下部は判読不可。'));
    for(const a of r.items.filter(isOrder)){
      const existing=matchedOrder(r,a);
      if(existing)html+=card(row(t('已有订单 · 复用','既存予約を使用'),T.bookTitle(existing),()=>go('booking',{id:existing.id}),
        a.type==='stay'?'hotel':'ticket',existing.date+' · '+t('订单和付款不变','予約・支払いは維持')));
      if(a.linked&&!existing&&r.mode==='merge')html+=note(t('关联订单已取消或移除，不会重新启用。请排除或另存。','対象の予約が取り消されたか削除されました。除外するか別に保存してください。'),true);
    }
    if(b.kind==='spots'&&!b.ids?.length&&r.items[1])html+=card(row(t('同名分店','同名の店舗'),name(r.items[1].place),()=>choose(t('分店','店舗'),{cake:name('cake'),glass:name('glass')},k=>{const a=r.items[1];a.place=k;a.on=true;}),'pin',t('待核实 · 复用已保存地点','要確認・既存の場所を使用')));
    return html?section(t('需要确认','要確認'),html):'';
  }
  const modeOptions = () => ({...modes(),copy:t('按新日期复制','日付を変えて複製')});
  function destination(b,r) {
    const m=modeOptions();
    if(!r.items.some(a=>['stop','route','note'].includes(a.type)))delete m.alt;
    if(b.kind!=='native')delete m.copy;
    if(r.book==='away'){delete m.merge;delete m.alt;}
    if(['route','binary','native'].includes(b.kind))delete m.library;
    return section(t('导入方式','取り込み方法'),pick({mode:r.mode},'mode',m,k=>{
      if(k==='copy')return dateEditor(r,b.pack);
      if(k==='merge'||k==='alt'){r.start=S.trip.start;r.end=S.trip.end;r.title=tripTitle();r.zone=S.trip.zone;}
      else if(b.pack&&k==='new')Object.assign(r,{title:b.pack.title,start:b.pack.start,end:b.pack.end,zone:b.pack.zone});
      r.mode=k;
      render();
    })+pick(r,'book',books(),k=>{if(k==='away'&&['merge','alt'].includes(r.mode))r.mode='new';render();})+
    (r.book==='away'?mapping(r):'')+
    (r.mode==='copy'?note(t('不复制旧票、预约号、实际付款和到访。','旧チケット・予約番号・実際の支払い・訪問履歴はコピーしません。')):''));
  }
  function readonly(b) {
    return {title:jobs().check,actions:history(),body:
      hero('ANSWER  /  '+demo(),dayLabel(b.day),t('只读结果 · 不修改行程','閲覧のみ・変更なし'),'city')+
      card(list(b.days,d=>row(dayLabel(d),t('查看当天','日程を見る'),()=>{S.day=d;go('plan',{day:d});},'calendar',
        isSample()&&d===3?t('运河停留超过 92 分钟，可能赶不上 12:00 预约。','運河に92分以上滞在すると12時の予約に遅れる可能性。'):t('缺少实时班次，需核对接驳。','運行時刻が不明です。接続を確認してください。'))))+
      note(t('以上为模拟推算，未核实时刻表。','デモの推定です。時刻表は未確認です。')),
      foot:btn(t('归档','保存'),()=>setStep(b,'read'))+primary(t('生成调整建议','調整案を作る'),()=>launch('change',{...ctx(),day:b.day}))};
  }
  page('claim',()=>{
    const b=get(()=>make({...ctx(),kind:'trip'},[sample('trip'),sample('order')],'review'));
    if(b.state!=='review')return taskView(b);
    if(b.kind==='check')return readonly(b);
    const r=b.review ||= draft(b),native=b.kind==='native',binary=b.kind==='binary';
    return {title:native?t('核对旅行包','ファイルの確認'):t('领取与核对','受取・確認'),actions:history(),body:
      (native?'':network())+badge(demo()+' · '+jobs()[b.kind]+' · R'+b.rev)+
      (r.items.some(a=>a.leg)?routes(b,r):dates(b,r))+
      (b.files.some(f=>f.k==='real')?note(t('以下为示例结果，未读取实际文件内容。','以下はサンプル結果です。実際のファイル内容は読み取っていません。')):'')+
      (binary?section(t('回件与变更说明','受取ファイルと変更点'),packInfo(returnedPack(b))+note(b.pack.version+' → R8 · '+r.items.map(a=>'D'+a.day+' '+itemName(a)+' '+a.time).join(' / '))+
        btn(b.saved?t('打开已保存的修改包','保存した変更版を見る'):t('单独保存修改包','変更版だけを保存'),()=>{if(b.saved)return go('package');db().books.unshift(returnedPack(b));b.saved=true;render();},'btn','download')):'')+
      (native?packInfo(b.pack)+versionChoice(b,r):'')+destination(b,r)+
      (b.kind==='plan'?pricePlan(b):'')+issues(b,r)+itemRows(b,r)+
      (r.tasks?.length&&['new','copy'].includes(r.mode)?card(toggle(t('导入清单','リストを取り込む'),r.takeTasks,()=>{r.takeTasks=!r.takeTasks;render();},r.tasks.map(i=>i.name).join(' · '))):'')+
      (b.files.length?section(t('原始资料','資料の原本'),card(list(b.files,f=>fileRow(f,()=>original(f,0,true))))+
        toggle(t('保留原件供离线查看','原本をオフライン用に保存'),b.keep,()=>{b.keep=!b.keep;render();},t('不选则应用后只留来源摘要','外すと反映後は出典の概要のみ保持'))):'')+
      wrap((!native?btn(t('补件','資料を追加'),()=>more(b),'btn','add'):'')+btn(t('暂存','下書き'),()=>go('exHistory'),'btn','clock')+
        btn(t('拒绝','却下'),()=>ask(t('拒绝这份草稿？','下書きを却下しますか？'),t('保留历史，草稿不能再应用。','履歴は残り、この下書きは反映できなくなります。'),t('拒绝','却下'),()=>setStep(b,'reject'),true),'link')),
      foot:primary(t('预览变更','変更を確認')+' · '+selected(r).length,()=>preview(b),'eye')};
  });
  // Trial changes use the same node fields as the timetable. An undo only touches this batch.
  function conflict(b,a) {
    const base=targetNode(b.base?.[a.day],b,a);
    const live=targetNode(S.days[a.day],b,a);
    const changed=base&&(!live||requestedTime(base)!==requestedTime(live)||base.minutes!==live.minutes||JSON.stringify(base.manual)!==JSON.stringify(live.manual));
    return {live,base,changed};
  }
  function preview(b) {
    const r=b.review,items=selected(r),merge=r.mode==='merge';
    if(r.mode==='alt'&&(!S.trip.enabled||S.trip.deleted||r.start!==S.trip.start||r.end!==S.trip.end))
      return sheet(t('无法另存方案','プランを保存できません'),note(t('请先启用旅行并核对日期，或另存新旅行。','旅行を有効にして日付を確認するか、新しい旅行を作成してください。'),true));
    if(!items.length)return toast(t('请至少选择一项','項目を選択してください'));
    if(items.some(a=>a.linked&&!matchedOrder(r,a)&&merge))return toast(t('请先核对已取消的订单','取消済みの予約を確認してください'));
    if(b.kind==='native'){
      if(b.lifecycle!=='open'&&['merge','alt'].includes(r.mode))return toast(t('请先恢复活动或另存新旅行','先に復元するか、新しい旅行に保存してください'));
      const prior=db().batches.find(x=>x!==b&&x.state==='done'&&x.pack?.id===b.pack.id&&x.review.book===r.book&&String(x.review.version)===String(r.version));
      if(prior&&r.mode!=='copy')return sheet(t('已处理此版本','この版は取込済みです'),note(t('不会再次写入同一版本。','同じ版を重複して取り込みません。')),primary(t('查看原批次','元の履歴を見る'),()=>taskLink(prior)));
    }
    if(r.mode!=='library'&&items.some(a=>outOfRange(r,a)))return toast(t('请核对起止日期与超期项目','期間と日程を確認してください'));
    if(merge&&(r.start!==S.trip.start||r.end!==S.trip.end||!S.trip.enabled||S.trip.deleted)){
      return sheet(t('当前活动有变化','現在の旅行に変更があります'),note(t('请先恢复或启用旅行并核对日期，也可另存为新旅行。','復元・有効化後に日付を確認するか、新しい旅行として保存してください。'),true),
        primary(t('改为新旅行','新しい旅行に変更'),()=>{r.mode='new';close();render();}));
    }
    if(items.some(a=>a.leg)&&merge){
      const [a,z]=ends(b);
      if(!a||!z||S.days[b.day].indexOf(z)!==S.days[b.day].indexOf(a)+1||z.manual?.bookingId||z.id==='n-otaru'&&a.id==='n-sapporo'&&orderById('jr')?.status==='booked')
        return sheet(t('无法替换此区间','この区間は置換できません'),note(t('原车次已订或两站不再相邻，请重新选段或留作备选。','予約済みまたは隣接しない区間です。選び直すか候補に保存してください。'),true),
          primary(t('留作备选','候補に保存'),()=>{r.mode='alt';r.policy='alt';close();render();}));
    }
    const l=r.lines[r.choice];
    const cost=items.reduce((sum,a)=>{
      if(a.leg)return sum+(l.fare||0)-(merge&&r.policy==='replace'?(ends(b)[1]?.manual?.fare||0):0);
      if(isOrder(a))return sum+(matchedOrder(r,a)?0:a.cost);
      if(merge&&conflict(b,a).live)return sum;
      return sum+a.cost;
    },0);
    const changed=merge?items.filter(a=>['stop','route'].includes(a.type)&&conflict(b,a).changed):[];
    const basis={mine:t('本人承担','自分の負担'),paid:t('本人实付','自分の支払'),group:t('全团','全員')};
    const text=list(items,a=>{
      const {base,live}=merge?conflict(b,a):{};
      if(isOrder(a))return row(itemName(a),matchedOrder(r,a)?t('复用订单','既存の予約'):b.kind==='order'?t('记录已订','予約済みで記録'):t('新候选','新規候補'),null,'ticket',date(a.day,r.start)+' · '+a.time+' · '+yen(a.cost));
      const times=[changed.includes(a)&&base?.time,live?.time,a.time].filter(Boolean);
      const length=live&&a.mins!=null&&live.minutes!==a.mins?live.minutes+' → '+a.mins+t(' 分','分'):'';
      const detail=a.leg?routeLabel(b)+' · '+l.start+' → '+l.end+(l.duration?(' · '+l.duration+t(' 分','分')):''):
        [times.filter((x,i)=>x!==times[i-1]).join(' → '),length].filter(Boolean).join(' · ');
      const update=a.leg||a.change||b.kind==='binary'||a.edited||a.resolution==='incoming';
      return row('D'+a.day+' · '+(a.leg?l.line:itemName(a)),merge&&live?(update&&a.resolution!=='local'?t('调整','変更'):t('复用','再利用')):scopeLabels()[a.type],null,a.leg?'route':'pin',a.parent?a.lead+t(' 分钟前','分前'):detail);
    });
    const blocked=changed.filter(a=>!a.resolution);
    let checked=false;
    const ack=t('我已核对日期、订单与冲突','日付・予約・競合を確認しました');
    const show=()=>sheet(t('变更预览','変更プレビュー'),badge(demo()+' · '+modeOptions()[r.mode])+card(text)+
      (changed.length?section(t('本机也改过 · 基准 → 本机 → 来件','端末の変更あり・元 → 現在 → 受取'),list(changed,a=>card(row(itemName(a),a.time)+pick(a,'resolution',{local:t('保留本机','端末を維持'),incoming:t('采用来件','受取版を使用')},()=>preview(b))))):'')+
      (b.kind==='route'?missed(b,l):'')+
      (['new','copy'].includes(r.mode)?note(t('新建旅行','新しい旅行')+' · '+r.title+' · '+r.start+' — '+r.end):'')+
      card(row(basis[S.budgetMode],(cost>0?'+':'')+yen(cost),null,'wallet',t('预计差额 · 分摊与预留不变','見積差額・分担と取り置きは維持'))+
      row(t('新增流水','取引の追加'),'0',null,'lock',t('不代下单、不付款、不写日历','外部予約・支払・カレンダー登録なし')))+
      (merge?note(t('先保留当前版本。已订、已到访和未选内容保留。','現行版を保存します。予約済み・訪問済み・未選択の情報は維持します。')):'')+
      (b.kind==='order'&&items.some(a=>isOrder(a)&&!matchedOrder(r,a))?note(t('确认后按已订记录，费用计入待付。请核实订单已成立。','確認後は予約済み・支払予定として記録します。予約の成立をご確認ください。'),true):'')+
      '<div class="ex-confirm">'+toggle(ack,checked,()=>{checked=!checked;show();focusAck();})+
        '<p role="alert" hidden>'+t('请先勾选确认','確認欄にチェックを入れてください')+'</p></div>',
      primary(t('确认应用','反映する'),()=>{
        if(blocked.length)return toast(t('请逐项解决冲突','競合を解決してください'));
        if(!checked)return focusAck(true);
        if(b.kind!=='native'&&isNetBlocked()){close();render(0);return toast(t('离线无法复核结果','オフラインでは再確認できません'));}
        close();applyBatch(b);
      },'check'));
    function focusAck(error=false){
      const el=document.querySelector('#veil .ex-confirm');
      el.querySelector('p').hidden=!error;
      el.querySelector('button').focus({preventScroll:true});
      el.scrollIntoView({block:'nearest'});
    }
    show();
  }
  function applyBatch(b) {
    if(b.state!=='review')return;
    const r=b.review,merge=r.mode==='merge',alternative=r.mode==='alt';
    b.changes=[];b.applied=copy(selected(r));b.when=stamp();
    if(merge)b.versionId=T.planSave('导入前','取り込み前');
    const creating=['new','copy'].includes(r.mode);
    if(creating){
      const dayCities=Object.fromEntries(T.dayList(r).map(d=>[d,r.dayCities?.[d]||b.pack?.dayCities?.[d]||city(d)]));
      const tasks=(r.takeTasks?r.tasks:[]).map((item,i)=>({id:i+1,name:item.name,kind:item.kind,packed:0,qty:1,
        group:item.kind?['行李','持ち物']:['行前准备','出発準備'],anchor:'none',order:'',time:'09:00'}));
      const created=T.addTrip({name:r.title,start:r.start,end:r.end,dayCities,cities:[...new Set(Object.values(dayCities))].join('、'),
        zone:r.zone,budget:b.budget||b.pack?.budget||null,basis:b.unit==='group'?'group':b.pack?.basis||'mine',
        people:b.people||b.pack?.people||1,schedule:{},prepareSeed:{tasks,saved:[]}});
      b.created=created.id;
      T.selectTrip(created.id);
      T.bookDB();
    }
    try {
      writeBatch(b,merge||creating,alternative);
      if(merge||creating){
        T.refreshPlan();
        for(const a of b.applied){
          if(a.nodeId)a.resultTime=S.days[a.day].find(n=>n.id===a.nodeId)?.time;
        }
      }
      for(const x of b.changes.filter(x=>x.order))x.value=orderState(x.order);
      if(creating){
        T.syncJourney();
        b.createdHash=tripState();
      }
      b.state='done';
    } finally {
      if(creating)T.selectTrip(b.tripId);
    }
    render(0);
  }
  function restoreReservation(b,a){
    const people=T.members(),date=T.dateOf(a.day),delta=a.day-a.origin;
    const legs=a.legs?.map(l=>({...l,date:T.dateOf(l.day+delta),end:T.dateOf(l.endDay+delta),state:'check'}));
    if(legs?.length)legs[0].time=a.time;
    return T.saveOrder({id:'import-'+b.id+'-'+a.key,batchId:b.id,type:a.orderType,title:itemName(a),date,end:legs?.at(-1)?.end||date,
      place:a.place,time:a.time,until:a.until,zone:a.zone||S.trip.zone,legs,status:'pending',projected:true,history:[],
      memberIds:people.map(m=>m.id),memberNames:Object.fromEntries(people.map(m=>[m.id,m.name])),party:people.map(m=>m.name).join('、'),
      size:people.length,paid:0,linked:0,total:a.cost??'',currency:a.currency||'JPY',unit:a.unit||'total',payer:'me',split:'me',
      ref:b.review.mode==='copy'?'':a.ref,remind:''});
  }
  function writeBatch(b,write,alternative) {
    const r=b.review;
    const ids=new Map();
    for(const a of b.applied.filter(isOrder)){
      const reused=matchedOrder(r,a);
      const id=reused?.id||(a.orderType&&a.type==='ticket'?restoreReservation(b,a):T.bookImport({type:a.type,title:itemName(a),placeId:a.place,day:a.day,time:a.time,cost:a.cost,
        status:b.kind==='order'?'booked':'pending',ref:r.mode!=='copy'?a.ref:undefined,until:a.until,
        minutes:a.mins,endDay:a.type==='stay'?a.day+(a.nights||3):a.day,batchId:b.id,deadline:a.deadline}));
      a.orderId=id;ids.set(a.key,id);
      if(!reused){
        if(a.orderSource)orderById(id).exchangeSource=a.orderSource;
        T.setOrderReminder(id,null);
        b.changes.push({order:id});
      }
      if(b.keep&&r.mode!=='copy'){
        for(const f of b.files.filter(f=>f.k==='order'||f.k==='ticket'||b.kind==='order'||f.pages.some(p=>f.roles[p]==='order'))){
          const fileId=attach(id,f,b.id);
          if(fileId)b.changes.push({fileId});
        }
      }
      if(a.sourceFiles&&r.mode!=='copy'&&!reused){
        for(const f of a.sourceFiles){
          const fileId=T.bookAttach(id,f);
          b.changes.push({fileId});
        }
      }
    }
    for(const a of b.applied.filter(x=>x.parent)){
      const id=ids.get(a.parent),prev=T.setOrderReminder(id,a.lead);
      b.changes.push({reminder:id,prev,value:a.lead});
    }
    const working=alternative?copy(S.days):S.days;
    const storeBranch=(title,ds,plan)=>{
      const alt=T.planAlternative?.(title,ds,plan);
      if(alt)(b.alts||=[]).push(alt.id);
    };
    if(r.saveOther&&b.kind==='route'&&b.to){
      r.lines.forEach((line,i)=>{
        if(i===r.choice)return;
        const ns=copy(S.days[b.day]),end=ns.find(n=>n.id===b.to);
        if(!end)return;
        end.manual=routeData(b,line);
        storeBranch(line.line,[b.day],{[b.day]:ns});
      });
    }
    for(const [i,a] of b.applied.entries()){
      if(a.resolution==='local'){
        a.nodeId=targetNode(working[a.day],b,a)?.id;
        continue;
      }
      const place=S.places[a.place];
      if((r.mode==='library'||write&&a.type==='spot')&&place){
        const scope=r.mode==='library'?'library':'trip';
        if(!T.savePlace(a.place,scope,true))b.changes.push({place:a.place,scope});
        continue;
      }
      if(!['stop','route','note'].includes(a.type)||!write&&!alternative)continue;
      const ns=working[a.day],l=r.lines[r.choice];
      const live=targetNode(ns,b,a);
      if(a.leg&&live){
        const manual=routeData(b,l);
        b.changes.push({id:live.id,day:a.day,key:'manual',prev:copy(live.manual),value:manual});
        live.manual=copy(manual);
      }else if(live&&!a.leg){
        a.nodeId=live.id;
        if(live.locked||live.status!=='planned'||live.anchor||live.booking)continue;
        if(a.change||a.resolution==='incoming'||b.kind==='binary'||a.edited||alternative){
          const patch={preferredTime:a.time||undefined};
          if(a.mins!=null&&(a.edited||b.kind==='change'))patch.minutes=a.mins;
          if(a.edited)Object.assign(patch,{title:a.title,cost:a.cost});
          for(const [key,value] of Object.entries(patch)){
            if(value===live[key])continue;
            b.changes.push({id:live.id,day:a.day,key,prev:live[key],value});
            live[key]=value;
          }
        }
      }else{
        const src=a.sourceNode;
        const n={id:'exchange-'+b.id+'-'+i,placeId:a.type==='note'?null:a.place,title:a.leg?l.line:a.title,kind:a.type==='note'?'note':src?.kind,
          time:a.leg?l.start:a.time,minutes:a.leg?l.duration:a.type==='note'?0:a.mins??40,cost:a.leg?l.fare:a.cost,
          mode:a.leg?l.mode:src?.mode||'walk',travel:src?.travel??null,status:'planned',locked:!!a.leg||!!src?.locked,
          timing:src?.timing,note:src?.note,exchangeSource:a.source};
        if(!n.locked&&a.time){n.preferredTime=a.time;n.timing='flex';}
        a.nodeId=n.id;
        const ix=ns.findIndex(x=>x.anchor==='end'||x.time&&n.time&&x.time>n.time);
        const previous=ix<0?ns.at(-1):ns[ix-1];
        if(src?.manual&&previous)n.manual={...src.manual,from:previous.id};
        ns.splice(ix<0?ns.length:ix,0,n);b.changes.push({id:n.id,day:a.day,value:copy(n)});
      }
    }
    if(alternative){
      const ds=[...new Set(b.applied.map(a=>a.day))];
      storeBranch(b.kind==='route'?r.lines[r.choice].line:jobs()[b.kind]+' #'+b.id,ds,working);
      b.changes=[];
    }
    if(b.keep)b.files.forEach(f=>{if(!db().files.some(x=>x.id===f.id))db().files.push({...copy(f),owner:r.title,batch:b.id});});
  }
  const orderState=id=>JSON.stringify([orderById(id),T.bookDB().files.filter(f=>f.order===id).map(f=>f.id),
    S.moneyData?.entries.filter(p=>!p.deleted&&p.links.some(a=>a.id===id)).map(p=>p.id)]);
  function tripState(){
    const {name,start,end,zone,budget,people,deleted,enabled}=S.trip;
    const nodes=days().map(d=>S.days[d].filter(n=>!n.anchor).map(n=>[n.id,n.title,n.placeId,n.minutes,n.locked&&n.time,n.preferredTime,n.timing,n.status,n.manual,n.cost,n.note]));
    return JSON.stringify([name,start,end,zone,budget,people,deleted,enabled,nodes,T.bookDB().orders.map(o=>orderState(o.id)),
      S.prepareData?.items||S.trip.prepareSeed?.tasks,S.prepareData?.photos||[],S.moneyData?.entries||[],Object.values(S.places).filter(p=>p.liked).map(p=>p.id)]);
  }
  function undo(b) {
    if(b.created){
      const trip=T.activityInit().records.find(o=>o.id===b.created);
      if(!trip||trip.deleted||!trip.enabled)return sheet(t('无法撤销','取り消せません'),note(t('请先恢复该旅行','旅行を先に復元してください'),true));
      T.selectTrip(b.created);
      T.refreshPlan();
      const changed=b.createdHash!==tripState()||db().batches.length||db().output.length||db().files.some(f=>f.batch!==b.id);
      T.selectTrip(b.tripId);
      if(changed||b.later)return sheet(t('无法撤销','取り消せません'),note(t('新旅行已有后续修改或付款，保留整批。','作成後に変更や支払いがあります。全件を維持します。'),true));
      return ask(t('撤销新建旅行？','作成した旅行を取り消しますか？'),trip.name+t(' 及本批创建的行程、订单和附件将移除。',' と今回作成した日程・予約・添付を削除します。'),t('撤销','取り消す'),()=>{
        T.purgeExchange(b.created,true);T.removeCreatedTrip(b.created);setStep(b,'undo');
      },true);
    }
    const bad=b.changes.filter(x=>{
      if(x.order)return x.value!==orderState(x.order);
      if(x.fileId)return !T.bookDB().files.some(f=>f.id===x.fileId);
      if(x.reminder)return String(orderById(x.reminder)?.remind)!==String(x.value);
      if(x.place)return x.scope==='library'?!S.placesData.library.includes(x.place):!S.places[x.place]?.liked;
      const n=S.days[x.day]?.find(n=>n.id===x.id);
      if(!n||n.status!=='planned')return true;
      if(x.key)return JSON.stringify(n[x.key])!==JSON.stringify(x.value);
      return ['placeId','title','cost','minutes','locked','preferredTime','timing','manual','note','booking','actualIn'].some(k=>JSON.stringify(n[k])!==JSON.stringify(x.value[k]))||n.locked&&n.time!==x.value.time;
    });
    const active=b.alts?.some(id=>S.planData.alts.find(x=>x.id===id)?.active);
    if(bad.length||b.later||b.edited||active)return sheet(t('本批次无法撤销','この操作は取り消せません'),
      note(b.later?t('导入后已关联付款，需先解除关联。','取り込み後に支払いが紐づいています。先に解除してください。'):
        active?t('导入方案已被采用，请先切换方案。','取り込んだ案は使用中です。先に別の案に切り替えてください。'):
        bad.map(x=>x.id||x.place||x.reminder||x.order||x.fileId).join(' · ')+t(' 后续已修改，整批保留。',' は変更済みのため全件を維持します。'),true));
    ask(t('撤销本批次？','この一括操作を取り消しますか？'),
      t('仅回退本批变更和附件关联。保留历史、既有订单、付款和其他编辑。','今回の変更と添付の紐づけのみ戻します。履歴・既存予約・支払・他の編集は残ります。'),t('撤销','取り消す'),()=>{
        for(const x of [...b.changes].reverse()){
          if(x.reminder){T.setOrderReminder(x.reminder,x.prev);continue;}
          if(x.fileId){T.bookDetach(x.fileId);continue;}
          if(x.order){T.bookRemove(x.order);continue;}
          if(x.place){T.savePlace(x.place,x.scope,false);continue;}
          const ns=S.days[x.day],i=ns.findIndex(n=>n.id===x.id);
          if(!x.key)ns.splice(i,1);else if(x.prev===undefined)delete ns[i][x.key];else ns[i][x.key]=x.prev;
        }
        if(b.alts)S.planData.alts=S.planData.alts.filter(x=>!b.alts.includes(x.id));
        T.refreshPlan();
        db().files=db().files.filter(f=>f.batch!==b.id);setStep(b,'undo');
      },true);
  }
  function receipt(b) {
    const r=b.review,done=b.state==='done';
    return {title:t('办理记录','処理履歴'),actions:history(),body:
      hero(demo()+'   /   #'+b.id,steps()[b.state],b.when,'stamp')+
      (r?card(row(r.title,books()[r.book],null,'bag',modeOptions()[r.mode])+
        row(t('新增流水','追加取引'),'0',null,'wallet')+
        (b.versionId?row(t('导入前版本','取り込み前の版'),b.versionId,()=>go('versions'),'history'):'')+
        list(b.applied||[],a=>row('D'+a.day+' · '+(a.leg?r.lines[r.choice].line:itemName(a)),a.resultTime??a.time,
          done&&!b.created&&a.orderId&&orderById(a.orderId)?()=>go('booking',{id:a.orderId}):null,'pin',scopeLabels()[a.type]))):'')+
      (done&&b.alts?.length?card(list(b.alts,id=>row(t('查看备选方案','候補を見る'),id,()=>go('alternatives',{alt:id}),'layers'))):'')+
      (b.files.length?section(t('来源','出典'),card(list(b.files,f=>fileRow(f,b.keep?()=>original(f):null,sourceInfo(f)+(b.keep?'':t(' · 仅摘要','・概要のみ')))))):'')+
      (b.pack&&r?.mode!=='copy'?packInfo(b.pack):'')+
      (done?demoControl(toggle(t('模拟后续关联付款','後日の支払紐づけを再現'),b.later,()=>{b.later=!b.later;render();}))+
        note(t('演示数据仅在当前页面会话中保留。','デモの変更はこのセッション内にのみ残ります。')):''),
      foot:done?btn(t('撤销本批','一括取消'),()=>undo(b),'btn','history')+
        (b.created?primary(t('打开新旅行','新しい旅行を開く'),()=>{
          if(T.activityInit().records.some(o=>o.id===b.created&&!o.deleted))T.openTrip(b.created);
          else sheet(t('旅行已删除','削除済み'),note(t('请先在生活中恢复','暮らしで復元してください')));
        }):primary(r.mode==='merge'?t('查看行程','旅程へ'):r.mode==='library'?t('查看地点库','スポット一覧'):t('查看历史','履歴へ'),()=>{
          if(r.mode==='merge')S.day=b.applied[0]?.day||S.day;go(r.mode==='merge'?'plan':r.mode==='library'?'library':'exHistory');
        })):btn(t('返回历史','履歴へ'),()=>go('exHistory'))};
  }

  // Editable files and whole-ledger backups have separate destinations and consequences.
  const assetOptions = () => ({cover:t('封面','表紙'),photo:t('个人照片','個人写真'),memo:t('私人备注','個人メモ'),ref:t('预约号','予約番号'),
    ...Object.fromEntries(T.bookDB().files.filter(f=>!f.missing&&orderNames()[f.order]).map(f=>['file-'+f.id,f.name]))});
  function packContext(assets){
    const dayCities=Object.fromEntries(days().map(d=>[d,city(d)]));
    return {tripId:S.trip.id,sample:isSample(),zone:S.trip.zone,dayCities,saved:Object.keys(S.places).filter(id=>S.places[id].liked),budget:S.trip.budget,basis:S.budgetMode,people:T.members().length,
      tasks:T.prepSummary(S.day).items.map(({name,kind})=>({name,kind})),
      orders:orders().filter(o=>days().includes(dayOf(o.date))).map(o=>({
        originalId:o.id,orderSource:sourceKey(o,S.trip.id),day:dayOf(o.date),title:T.bookTitle(o),time:o.time||o.legs?.[0]?.time||'',
        orderType:o.type,zone:o.zone,currency:o.currency,unit:o.unit,
        legs:o.legs?.filter(l=>l.state!=='void').map(l=>({mode:l.mode,day:dayOf(l.date),endDay:dayOf(l.end),time:l.time,
          arrive:l.arrive,from:l.from,to:l.to,fromId:l.fromId,toId:l.toId,tz:l.tz,tz2:l.tz2,code:l.code})),
        type:o.type==='stay'?'stay':'ticket',place:o.place,cost:o.total===''?null:+o.total,
        nights:o.type==='stay'?duration(o):0,until:o.until,ref:assets.includes('ref')?o.ref:undefined,
        sourceFiles:T.bookDB().files.filter(f=>f.order===o.id&&assets.includes('file-'+f.id))
          .map(f=>({name:f.name,pages:f.pages,kind:f.kind,src:f.image,visible:f.visible}))
      }))};
  }
  function examplePack(){
    const nodes=copy(S.days),rain=copy(nodes);
    if(rain[3])rain[3]=rain[3].filter(n=>n.placeId!=='canal');
    return db().example ||= {id:'sample',...packContext(isSample()?['file-rail']:[]),title:tripTitle(),start:S.trip.start,end:S.trip.end,size:8.4,version:'R7',when:'2026-12-20 09:30',
      versions:['R7 · Winter','R5 · Rain'],fields:['title','address','coord'],assets:isSample()?['JR_ticket.pdf']:[],nodes,snapshots:[nodes,rain]};
  }
  function returnedPack(b){
    if(b.result)return b.result;
    const p=copy(b.pack),nodes=copy(p.nodes);
    for(const a of b.review.items){
      const n=nodes[a.day]?.find(x=>sourceKey(x,p.tripId)===a.source);
      if(n&&!n.locked)n.preferredTime=n.time=a.time;
      else if(!n&&nodes[a.day])nodes[a.day].push({id:'extra-'+a.day,placeId:a.place,title:a.title,time:a.time,minutes:a.mins??40,mode:'walk',travel:null,cost:a.cost});
    }
    b.result={...p,id:uid(),version:'R8',title:p.title+' R8',when:stamp(),nodes,
      versions:['R8',...p.versions],snapshots:[nodes,...(p.snapshots||[p.nodes])]};
    return b.result;
  }
  function packInfo(p) {
    return card(row(p.title+'.yohaku-trip',p.size+' MB',null,'file',p.when+' · ZIP v1 / '+p.version)+
      row(p.start+' — '+p.end,p.versions.length+t(' 版',' 版'),null,'calendar',p.versions.join(' / '))+
      row(t('地点字段','場所の情報'),p.fields.length,null,'pin',p.fields.map(k=>googleFields()[k]).join(' · '))+
      row(t('原件与可选资料','原本・任意の資料'),p.assets.length,null,'lock',p.assets.join(' · ')||'—')+
      list(p.assets.filter(a=>a.endsWith('.pdf')),a=>row(a,'',()=>original(sample(a==='JR_ticket.pdf'?'route':'order')),'eye')))+
      (p.fields.length?note(googleRisk()):'');
  }
  function mapping(r){
    const defs=[['cat',t('分类','カテゴリ'),t('交通费','交通費')],['person',t('同行人 A','同行者 A'),T.members()[1]?.name||t('匿名','匿名')],['shop',t('商户','店舗'),'LeTAO']];
    const blank=t('不关联','未設定');
    return card(list(defs,([k,l,match])=>row(l,r.mapping[k]||blank,()=>choose(l,{none:blank,match},v=>r.mapping[k]=v==='match'?match:''),'swap'))+
      row(t('汇率示例','換算例'),'JPY 100 → CNY 4.8',null,'wallet',t('不绑定账户或实际流水','口座・実取引の紐づけなし')));
  }
  function versionChoice(b,r) {
    const prior=db().batches.find(x=>x!==b&&x.state==='done'&&x.pack?.id===b.pack.id&&x.review.book===r.book);
    return section(t('恢复版本','復元バージョン'),pick(r,'version',b.pack.versions,k=>{
      const nodes=b.pack.snapshots?.[k];
      if(nodes){b.pack.nodes=copy(nodes);const updated=draft(b);r.items=updated.items;r.days=updated.days;}
      render();
    })+(prior?card(row(t('此账本已导入','この家計簿には取込済み'),'#'+prior.id,()=>taskLink(prior),'history',t('同版不重复写入，可另行复制。','重複取込は行いません。複製は可能です。'))):'')+
      demoControl(pick(b,'lifecycle',{open:t('在用','利用中'),closed:t('模拟关闭','無効化デモ'),trash:t('模拟回收','ごみ箱デモ')}))+
      (b.lifecycle!=='open'?note(t('已关闭或回收，恢复前只允许另存新旅行。','無効またはごみ箱にあるため、新しい旅行のみ作成可能です。'),true):'')+
      note(t('未导出的附件不会删除。原票状态、提醒和日历待核实。','未出力の添付は残します。券の状態・通知・カレンダーは要確認です。')));
  }
  function openPack(pack){
    const b=make({...ctx(),kind:'native',pack:copy(pack),lifecycle:'open'},[],'review');
    b.base=copy(pack.nodes);go('claim',{x:b.id});
  }
  function buildPack(o) {
    if(!o.versions.length)return toast(t('请选择版本','版を選択してください'));
    const versions=o.versions.map(i=>o.options[i].label),snapshots=o.versions.map(i=>
      Object.fromEntries(days().map(d=>[d,(o.options[i].days[d]||[]).map(n=>({
        id:n.id,exchangeSource:n.exchangeSource,placeId:n.placeId,anchor:n.anchor,booking:n.booking,released:n.released,
        title:n.title,kind:n.kind,time:n.time,preferredTime:n.preferredTime,timing:n.timing,minutes:n.minutes,cost:n.cost,travel:n.travel,
        mode:n.mode,locked:n.locked,manual:copy(n.manual),note:o.assets.includes('memo')?n.note:undefined
      }))])));
    const p={...packContext(o.assets),title:tripTitle(),start:S.trip.start,end:S.trip.end,when:stamp(),version:'R'+uid(),id:uid(),versions,snapshots,nodes:snapshots[0],
      assets:o.assets.map(k=>assetOptions()[k]),fields:[...o.fields],size:+(.4+o.assets.length*1.25).toFixed(2)};
    sheet(t('导出预览','書き出しの確認'),packInfo(p)+
      note(t('原件可能含姓名和票码。文件不可远程收回。不含账本流水、账户或实际份额。','原本に氏名・券コードが含まれる場合があります。配布後は回収不可。取引・口座・実際の負担額は対象外です。'),true),
      primary(t('保存到演示文件夹','デモ内に保存'),()=>{db().books.unshift(p);close();render(0);},'download'));
  }
  page('package',()=>{
    const o=S.params.state ||= {assets:[],fields:['title','coord'],versions:[0],
      options:[{label:t('当前行程','現在の旅程'),days:S.days},...(S.planData?.versions||[]).map(v=>({label:t(...v.title),days:v.snap.days})),
        ...(isSample()&&S.days[3]?[{label:t('雨天方案','雨の日'),days:{...S.days,3:S.days[3].filter(n=>n.placeId!=='canal')}}]:[])]};
    const p=examplePack();
    return {title:t('旅行计划文件','旅行ファイル'),actions:history(),body:
      hero('OFFLINE   /   ZIP v1','.yohaku-trip',t('一趟旅行 · 可继续编辑','旅行1件・再編集可能'),'bag')+
      section(t('本机打开','端末で開く'),card(row(t('从文件导入','ファイルを選択'),'',()=>filesPicker('.yohaku-trip',()=>toast(t('请选择旅行包','旅行ファイルを選択してください'))),'file')+
        list([...db().books,p],x=>(x===p?demoRow:row)(x.title,x.version,()=>openPack(x),'download',x.size+' MB · '+(x===p?t('示例包','サンプル'):demo())))+
        demoRow(t('损坏或新版文件示例','破損・未対応版の例'),'',()=>sheet('ZIP v2',note(t('不支持该格式或附件校验失败。未写入，不转交云端。','未対応形式または添付の検証失敗。取込・クラウド転送なし。'),true)),'alert')))+
      section(t('导出版本','書き出す版'),card(list(o.options,(v,i)=>toggle(v.label,o.versions.includes(i),()=>{flip(o.versions,i);render();})))+
        fieldPanel(o,Object.values(S.days).flat()))+
      section(t('附带资料','添付資料'),card(list(Object.entries(assetOptions()),([k,v])=>toggle(v,o.assets.includes(k),()=>{flip(o.assets,k);render();}))))+
      card(row(t('交给云端修改','クラウドで編集'),db().books[0]?.version||p.version,()=>launch('binary',{...ctx(),pack:db().books[0]||p}),'cloud')+
        row(t('完整备份','完全バックアップ'),'.yohaku',()=>go('backup'),'lock')),
      foot:primary(t('预览导出','書き出しを確認'),()=>buildPack(o),'eye')};
  });
  page('backup',()=>{
    const restore=x=>sheet(t('恢复前检查','復元前の確認'),card(row(x.title,'ZIP v1',null,'file',x.when)+
      row(t('替换全部账本','全家計簿を置換'),'2',null,'lock',Object.values(books()).join(' · '))+
      row(t('偏好、附件、订单、版本','設定・添付・予約・版'),'128 MB')+
      row(t('地点历史与署名','スポット履歴・帰属表示'),'Google Maps'))+
      note(t('当前数据会被整套替换，不可撤销。旧版普通活动仍为普通活动，服务额度不恢复。','全データを置換し、元に戻せません。旧版の通常シーンはそのままです。利用枠は復元されません。'),true),
      primary(t('模拟整体恢复','全体復元デモ'),()=>ask(t('替换所有账本和附件？','全家計簿と添付を置換しますか？'),t('演示不写入真实数据。实际恢复会丢失备份后的编辑。','実際の復元では保存後の変更を失います。デモでは実データを書き換えません。'),t('确认替换演示','置換デモを確認'),()=>{db().restored=x;render(0);},true)));
    return {title:t('完整备份','完全バックアップ'),body:
      hero('ALL BOOKS   /   .yohaku',t('全部账本与文件','全家計簿とファイル'),'2 '+t('个账本','冊')+' · 128 MB','bag')+
      (db().restored?section(t('恢复演示 · 待核对','復元デモ・要確認'),card(row(db().restored.title,db().restored.when)+row(t('日历匹配','カレンダー照合'),'',()=>go('calendar'),'calendar')+row(t('未过期提醒','今後の通知'),'',()=>go('reminders'),'bell')+row(t('核对任务回执','処理履歴を確認'),'',()=>go('exHistory'),'history'))):'')+
      section(t('恢复来源','復元元'),card(row(t('选择完整备份','バックアップを選択'),'.yohaku',()=>filesPicker('.yohaku',()=>toast(t('格式不匹配','形式が違います'))),'file')+
        list([...store().archives,{title:'All_20261201.yohaku',when:'2026-12-01'}],x=>row(x.title,'',()=>restore(x),'download',x.when))+
        demoRow(t('模拟附件缺失','添付の欠落を再現'),'',()=>sheet(t('校验失败','検証失敗'),note(t('JR_ticket.pdf 缺失，未替换现有数据。','JR_ticket.pdf が見つかりません。データは変更されません。'),true)),'alert')))+
      note(t('包括真实流水、旅行、地点、照片与票据。备份未加密，请妥善保管。','取引・旅程・場所・写真・券を含みます。暗号化されていないため厳重に保管してください。'),true)+note(googleRisk()),
      foot:primary(t('模拟保存完整备份','バックアップ保存デモ'),()=>ask(t('保存全部账本？','すべて保存しますか？'),t('仅放入本次演示列表，不含密钥、设备授权和服务余额。','デモ一覧にのみ保存します。鍵・端末の許可・利用枠は含みません。'),save(),()=>{store().archives.unshift({title:'All_'+uid()+'.yohaku',when:stamp()});render();}),'download')};
  });
  const formats=()=>({pdf:'PDF',image:t('分页图片','ページ画像'),link:t('只读链接','閲覧リンク')});
  const presets=()=>({friends:t('同行人行程单','同行者用しおり'),guide:t('个人旅行手册','旅のガイド'),review:t('旅行回顾','旅の振り返り')});
  const layouts=()=>({magazine:t('杂志','雑誌'),journal:t('手账','手帳'),objects:t('小物','小物')});
  const chapters=()=>({timeline:t('每日时间线','日程表'),map:t('路线示意图','経路略図'),photos:t('个人照片','旅の写真'),stay:t('住宿与预约','宿泊・予約'),transport:t('交通时刻','交通時刻'),weather:t('天气与日照','天気・日照'),list:t('行李清单','持ち物'),stamp:t('城市印章','街のスタンプ'),visits:t('到访对比','訪問比較')});
  const privateItems=()=>({cost:t('费用图表','費用グラフ'),fare:t('交通费用','交通費'),price:t('房价','宿泊料金'),memo:t('私人备注','個人メモ'),home:t('住宅地址','自宅住所'),people:t('同行人姓名','同行者の氏名'),ref:t('预约号','予約番号'),code:t('票码','チケット番号'),file:t('私密附件','非公開の添付')});
  const photos=()=>{T.prepSummary(S.day);return S.prepareData?.photos||[];};
  const presetFields={friends:['timeline','map','transport','stay'],guide:['timeline','map','photos','transport','stay','list','weather'],review:['photos','stamp','visits','map','timeline']};
  const orders=()=>T.bookDB().orders.filter(active);
  const chapterOf=o=>o.type==='transport'?'transport':'stay';
  const intersects=(o,d)=>o.date<=T.dateOf(d)&&(o.end||o.date)>=T.dateOf(d);
  function orderDays(order,ds){
    if(order.type==='transport')return ds.filter(d=>order.legs.some(l=>l.state!=='void'&&intersects(l,d)));
    return ds.filter(d=>intersects(order,d));
  }
  const formatAmount=(o)=>o.total===''||o.total==null?'—':o.currency&&o.currency!=='JPY'?o.currency+' '+o.total:yen(o.total*(o.unit==='each'?o.size:1));
  const photoDay=p=>p.day?'D'+p.day:t('整趟旅行','旅行全体');
  const inRange=(o,p)=>!p.day||o.days.includes(p.day);
  function photoMarkup(o,p){
    return p.src?.startsWith('blob:')?'<img class="ex-local-photo" src="'+esc(p.src)+'" alt="'+esc(photoDay(p))+'">':layoutArt(o,p.art||'cover');
  }
  function coverMarkup(o){
    const photo=o.album[o.coverPhoto];
    if(photo&&o.photos.includes(o.coverPhoto)&&inRange(o,photo)&&o.enabled.includes('photos'))return photoMarkup(o,photo);
    return layoutArt(o,o.coverArt);
  }
  function publication(p) {
    // Initialise hotel endpoints before capturing the selection, even when the plan has never been opened.
    T.planSummary(S.day);
    const preset=p.preset||((p.scope==='review'||p.review)?'review':'friends');
    const spot=p.kind==='places'&&p.id,ds=p.days||(p.day?[+p.day]:spot?[days().find(d=>S.days[d].some(n=>n.placeId===spot))||S.day]:days());
    // Freeze the album order for this draft so later removals cannot shift a selection.
    const album=copy(photos()),single=!!album[p.photo];
    return {format:p.format||'pdf',preset,days:ds,ids:spot?[spot]:[],scope:single?[]:ds.flatMap(d=>S.days[d].filter(n=>!spot||n.placeId===spot).map(n=>n.id)),fields:preset==='guide'?['title','address','map']:['title'],
      enabled:single?['photos']:spot?['timeline']:[...presetFields[preset]],order:Object.keys(chapters()),orders:spot||single?[]:orders().map(o=>o.id),sensitive:[],cover:!spot&&!single,city:true,
      album,photos:single?[p.photo]:album.flatMap((a,i)=>a.src?[]:[i]),coverPhoto:single?p.photo:null,coverArt:'cover',layout:S.theme,basis:S.budgetMode,detail:'total'};
  }
  function selectCover(o) {
    sheet(t('封面图片','表紙画像'),'<div class="ex-covers">'+list(['cover','canal','cake','city','train','hotel'],k=>
      `<button aria-label="${esc(k)}" aria-pressed="${o.coverPhoto==null&&o.coverArt===k}" ${act(()=>{o.cover=true;o.coverPhoto=null;o.coverArt=k;close();render();})}>${layoutArt(o,k)}</button>`)+'</div>'+
      (o.album.length?section(chapters().photos,'<div class="ex-covers">'+list(o.album,(p,i)=>!inRange(o,p)?'':
        `<button aria-label="${photoDay(p)} · ${i+1}" aria-pressed="${o.coverPhoto===i}" ${act(()=>{
          o.cover=true;o.coverPhoto=i;
          if(!o.photos.includes(i))o.photos.push(i);
          if(!o.enabled.includes('photos'))o.enabled.push('photos');
          close();render();
        })}>${photoMarkup(o,p)}<b>${photoDay(p)}</b></button>`)+'</div>'):''));
  }
  function thumb(o) {
    return `<button class="ex-coverthumb ex-${o.layout}" ${act(()=>selectCover(o))}><span>${coverMarkup(o)}</span>
      <strong>${esc(tripTitle())}</strong><small>${esc(t('更换封面','表紙を変更'))} ${icon('image',16)}</small></button>`;
  }
  function outputList(){
    const output=db().output;
    return output.length?section(t('演示文件夹','デモの保存先'),card(list(output,p=>row(formats()[p.format]+' · '+p.when,p.revoked?t('已撤下','削除済み'):'V'+p.id,
      ()=>go('exProof',{saved:p.id}),p.format==='link'?'globe':'file',p.scope)))):'';
  }
  page('share',()=>{
    const o=S.params.exOutput ||= publication(S.params);
    return {title:t('分享与导出','共有・書き出し'),body:
      thumb(o)+section(t('用途','用途'),pick(o,'preset',presets(),k=>{o.enabled=[...presetFields[k]];o.sensitive=[];o.fields=k==='guide'?['title','address','map']:['title'];render();}))+
      section(t('格式','形式'),pick(o,'format',formats()))+
      card(row(t('旅行计划文件','旅行ファイル'),'.yohaku-trip',()=>go('package'),'bag',t('离线编辑与跨账本导入','オフライン編集・別の家計簿へ'))+
        row(t('完整备份','完全バックアップ'),'.yohaku',()=>go('backup'),'lock'))+outputList()+
      (store().retained.some(p=>!p.revoked)?card(row(t('清理旅行时保留的链接','旅行の削除時に残したリンク'),'',()=>sheet(formats().link,card(list(store().retained.filter(p=>!p.revoked),p=>row('V'+p.id,p.when,()=>go('exProof',{saved:p.id}),'globe')))),'globe')):''),
      foot:primary(t('选择分享内容','共有内容を選択'),()=>go('export',{o}),'arrow')};
  });
  const activeOrders=o=>orders().filter(order=>o.orders.includes(order.id)&&orderDays(order,o.days).length&&o.enabled.includes(chapterOf(order)));
  const openFold = (o,key,title,html) => `<details class="ex-fold" data-ex-fold="${key}" ${o.open?.[key]?'open':''}><summary>${esc(title)}</summary>${html}</details>`;
  function exportContent(o) {
    const chapter=chapters(),active=activeOrders(o);
    function settings(k) {
      if(!o.enabled.includes(k))return '';
      if(k==='photos')return '<div class="ex-covers">'+list(o.album,(p,i)=>inRange(o,p)?
        `<button aria-pressed="${o.photos.includes(i)}" aria-label="${photoDay(p)} · ${i+1}" ${act(()=>{flip(o.photos,i);if(o.coverPhoto===i&&!o.photos.includes(i))o.coverPhoto=null;render();})}>${photoMarkup(o,p)}<b>${photoDay(p)}</b></button>`:'')+'</div>';
      if(k==='stay'||k==='transport'){
        const options=orders().filter(x=>chapterOf(x)===k&&orderDays(x,o.days).length);
        return options.length?wrap(list(options,x=>chip(T.bookTitle(x),active.includes(x),()=>{flip(o.orders,x.id);render();}))):note(t('所选日期暂无订单','選択日に予約はありません'));
      }
      return '';
    }
    return card(toggle(t('封面与标题','表紙とタイトル'),o.cover,()=>{o.cover=!o.cover;render();})+
      toggle(t('日期与城市','日付・都市'),o.city,()=>{o.city=!o.city;render();})+
      list(o.order,(k,i)=>'<div class="ex-editline">'+toggle(chapter[k],o.enabled.includes(k),()=>{flip(o.enabled,k);render();})+
        (i?tool('back',chapter[k]+t(' 上移','を上へ'),()=>move(o.order,i,i-1)):'')+
        (i<o.order.length-1?tool('down',chapter[k]+t(' 下移','を下へ'),()=>move(o.order,i,i+1)):'')+'</div>'+settings(k)));
  }
  page('export',()=>{
    const o=S.params.o ||= publication(S.params);
    return {title:t('选择内容','内容を選択'),actions:btn(formats()[o.format],()=>choose(t('格式','形式'),formats(),k=>o.format=k,o.format),'link','swap'),
      body:section(t('日期与项目','日付と項目'),dayRange(o,()=>{o.scope=o.days.flatMap(d=>S.days[d].map(n=>n.id));render();})+
        openFold(o,'scope',t('逐站选择','項目を選択')+' · '+o.scope.length,nodeRange(o))+fieldPanel(o,scopePlaces(o)))+
      section(t('版式','レイアウト'),pick(o,'layout',layouts())+(o.cover?thumb(o):''))+
      section(t('章节与顺序','章と順序'),exportContent(o))+
      section(t('敏感信息','個人情報'),card(list(Object.entries(privateItems()),([k,l])=>toggle(l,o.sensitive.includes(k),()=>{flip(o.sensitive,k);render();})))+
        (o.sensitive.includes('cost')?pick(o,'basis',{mine:t('本人承担','自分の負担'),paid:t('本人实付','自分の支払'),group:t('全团','全員')})+pick(o,'detail',{total:t('总额','合計'),daily:t('逐日','日別')}):'')),
      foot:primary(t('预览','プレビュー')+' · '+formats()[o.format],()=>{
        if(!o.days.length)return toast(t('请先选日期','日付を選択してください'));
        const proof=compose(o);
        if(!proof.pages.length)return toast(t('请选取有内容的章节','内容のある章を選択してください'));
        go('exProof',{proof});
      },'eye'),
      mount(root){root.querySelectorAll('[data-ex-fold]').forEach(el=>el.ontoggle=()=>{(o.open||={})[el.dataset.exFold]=el.open;});}};
  });
  const layoutArt=(o,k)=>(T.themes[o.layout]?.art||art)(k);
  const pic=(o,k)=>'<span class="ex-photo">'+layoutArt(o,k)+'</span>';
  const folio=n=>String(n).padStart(2,'0');
  const printTicket=(a,b,c)=>'<div class="ex-ticket"><span>'+esc(a)+'</span><b>'+esc(b)+'</b><small>'+esc(c)+'</small></div>';
  function printStop(o,n,i) {
    const f=k=>o.fields.includes(k),[address,coord,hours]=dataFor(n.placeId);
    const label=f('title')?name(n.placeId)||n.title:'#'+folio(i+1);
    const info=[f('address')&&address,f('coord')&&coord,f('hours')&&hours,f('rating')&&n.placeId==='canal'&&'4.6 · M. Ito “雪景色”'].filter(Boolean);
    return '<div class="ex-stop"><time>'+esc(n.time||'—')+'</time><div><b>'+esc(label)+'</b>'+
      (info.length?'<small>'+esc(info.join(' · '))+'</small>':'')+
      (f('photo')?pic(o,S.places[n.placeId]?.art||'city')+'<small>© M. Ito · Google Maps</small>':'')+
      (f('map')?'<button class="ex-maplink" data-ex-map="'+esc(label)+'">'+icon('pin',13)+' Google Maps</button>':'')+'</div></div>';
  }
  function diagram(o,ns){
    return '<div class="ex-diagram">'+list(ns,(n,i)=>'<span><b>'+folio(i+1)+'</b>'+esc(o.fields.includes('title')?name(n.placeId)||n.title:'')+'</span>')+'</div>';
  }
  // Materialise the filtered pages once. Previous editions never read the current itinerary.
  function selectedEstimate(o,d,active){
    const selected=S.days[d].filter(n=>o.scope.includes(n.id)&&n.status!=='skipped');
    let amount=0;
    for(const n of selected){
      if(!n.booking&&!n.stayId&&!n.anchor&&!(isSample()&&['n-sapporo','n-otaru','n-sushi'].includes(n.id)))amount+=+n.cost||0;
      if(!n.manual?.bookingId&&o.scope.includes(n.manual?.from))amount+=+n.manual.fare||0;
    }
    for(const order of active.filter(x=>orderDays(x,o.days)[0]===d)){
      const c=S.moneyData?.costs.find(c=>c.booking===order.id);
      if(!c)continue;
      const weight=c.weights.reduce((s,w)=>s+w,0);
      amount+=o.basis==='group'?c.base:o.basis==='paid'?(c.payer===0?c.base:0):weight?Math.round(c.base*c.weights[0]/weight):0;
    }
    return amount;
  }
  function compose(o) {
    const pages=[],risk=[],enabled=k=>o.enabled.includes(k),active=activeOrders(o),s=k=>o.sensitive.includes(k);
    const flag=k=>{if(!risk.includes(k))risk.push(k);};
    const when=stamp(),scope=o.days.map(d=>'D'+d).join(' · ');
    const coverText=o.city?[...new Set(o.days.map(d=>city(d)))].join(' / '):'';
    if(o.cover)pages.push('<div class="ex-front"><small>Y O H A K U　 /　'+esc(presets()[o.preset])+'</small><span class="ex-photo">'+coverMarkup(o)+'</span>'+
      '<h2>'+esc(tripTitle())+'</h2><b>'+esc(coverText)+'</b><span>'+esc(scope)+'</span></div>');
    function pageBlocks(title,blocks){
      let body='',h=0;
      function flush(){if(body)pages.push('<div class="ex-page-title">'+esc(title)+'</div>'+body);body='';h=0;}
      for(const [size,html] of blocks){if(h+size>10)flush();body+=html;h+=size;}
      flush();
    }
    function photoBlocks(day){
      const ps=o.album.filter((p,i)=>o.photos.includes(i)&&(p.day||0)===day);
      const chunks=[];
      for(let i=0;i<ps.length;i+=3)chunks.push([4,'<div class="ex-album">'+list(ps.slice(i,i+3),p=>'<span class="ex-photo">'+photoMarkup(o,p)+'</span>')+'</div>']);
      return chunks;
    }
    if(enabled('photos'))pageBlocks(chapters().photos,photoBlocks(0));
    for(const d of o.days){
      const blocks=[],prep=T.prepSummary(d);
      const ns=T.planSummary(d).rows.filter(({n})=>o.scope.includes(n.id)&&n.kind!=='note').map(({n,start})=>({
        ...n,time:start==null?n.time:String(Math.floor(start/60)%24).padStart(2,'0')+':'+String(start%60).padStart(2,'0')
      }));
      if(d===o.days[0]&&o.ids.length&&!ns.length)ns.push({placeId:o.ids[0]});
      for(const key of o.order.filter(enabled)){
        let html='',size=2;
        if(key==='timeline'){
          ns.forEach((n,i)=>blocks.push([1+(o.fields.includes('photo')?3:0)+(o.fields.some(f=>['map','coord','address','hours','rating'].includes(f))?1:0),printStop(o,n,i)]));
          if(ns.length&&o.fields.length)blocks.push([.5,'<small class="ex-credit">Google Maps · 2026.12</small>']);
        }
        if(key==='map'&&ns.length>1){html='<h4>'+chapters().map+'</h4>'+diagram(o,ns);size=2.5;}
        if(key==='photos')blocks.push(...photoBlocks(d));
        if(key==='stay'||key==='transport'){
          for(const order of active.filter(x=>chapterOf(x)===key)){
            const first=orderDays(order,o.days)[0];
            const type=order.type==='stay'?'price':key==='transport'?'fare':'';
            const charge=type&&s(type)&&first===d&&order.total!==''?formatAmount(order):'';
            const status=['intent','pending'].includes(order.status)?t('候选','候補'):'';
            if(charge)flag(type);
            const period=(date,time)=>[date?.slice(5).replace('-','/'),time].filter(Boolean).join(' ');
            if(key==='transport'){
              for(const leg of order.legs.filter(l=>l.state!=='void'&&o.days.find(day=>intersects(l,day))===d)){
                blocks.push([3,printTicket([leg.code||T.bookTitle(order),leg.from+' → '+leg.to].join(' · '),
                  period(leg.date,leg.time)+' → '+period(leg.end||leg.date,leg.arrive),
                  [status,leg.platform,leg.coach,charge].filter(Boolean).join(' · '))]);
              }
            }else if(d===first){
              const end=order.until||order.end!==order.date?period(order.end,order.until):'';
              const nights=order.type==='stay'?duration(order)+t(' 晚','泊'):'';
              blocks.push([3,printTicket(T.bookTitle(order),[period(order.date,order.time),end].filter(Boolean).join(' → '),
                [status,order.room,nights,charge].filter(Boolean).join(' · '))]);
            }
          }
        }
        if(key==='weather'&&prep.weather)html='<div class="ex-weather">'+icon('sun')+esc(prep.weatherDetail||prep.weather)+'</div>';
        if(key==='list'&&d===o.days[0]){
          prep.items.filter(item=>item.kind===1).forEach((item,i)=>blocks.push([1,(i?'':'<h4>'+chapters().list+'</h4>')+
            '<div>'+(item.done?'☑ ':'□ ')+esc(item.name)+'</div>']));
        }
        if(key==='stamp'&&o.city)html='<div class="ex-stamp">'+esc(city(d))+'<br>'+date(d).slice(5).replace('-','.')+'</div>';
        if(key==='visits'&&ns.length)html='<h4>'+chapters().visits+'</h4>'+t('已到访','訪問済み')+' '+ns.filter(n=>['done','visited','completed'].includes(n.status)).length+' / '+ns.length;
        if(html)blocks.push([size,html]);
      }
      pageBlocks(o.city?dayLabel(d):'D'+d,blocks);
    }
    const extra=[];
    if(s('cost')){
      const totals=T.moneySummary(o.basis);
      const labels={mine:t('本人承担','自分の負担'),paid:t('本人实付','自分の支払'),group:t('全团','全員')};
      const complete=o.days.length===days().length&&orders().every(x=>!orderDays(x,o.days).length||active.includes(x))&&
        o.days.every(d=>S.days[d].every(n=>o.scope.includes(n.id)));
      const costs=o.days.map(d=>selectedEstimate(o,d,active));
      const total=complete?totals.total:costs.reduce((sum,n)=>sum+n,0);
      extra.push([2,printTicket(labels[o.basis],yen(total),complete?t('全程预计','旅行全体の見込み'):t('所选安排估算','選択した予定の見積'))+
        '<div class="ex-costbar"><i style="width:'+(totals.b?Math.min(100,total/totals.b*100):100)+'%"></i></div>']);
      if(complete)extra.push([2,printTicket(t('已花 · 确定待付 · 其他预计','支払済み・支払予定・見積'),[totals.x,totals.d,totals.e].map(yen).join(' / '),totals.u?t('已付未关联 ','未連携 ')+yen(totals.u):'')]);
      if(o.detail==='daily')extra.push([1,'<h4>'+t('按日安排估算','日別の予定見積')+'</h4>']);
      if(o.detail==='daily')costs.forEach((v,i)=>extra.push([1,'<div class="ex-stop">D'+o.days[i]+' <b>'+yen(v)+'</b></div>']));
      flag('cost');
    }
    const files=T.bookDB().files.filter(f=>active.some(x=>x.id===f.order)&&!f.missing);
    const sensitiveValues={
      memo:o.days.flatMap(d=>S.days[d].filter(n=>o.scope.includes(n.id)).map(n=>n.kind==='note'?n.title:n.note)).concat(active.map(x=>x.note)),
      people:T.members().map(m=>m.name),home:[S.trip.homeAddress],
      ref:active.map(x=>x.ref),code:files.filter(f=>f.visible&&!['web','dynamic'].includes(f.kind)).map(f=>f.code||t('示例票码 ','券コード例 ')+f.id),
      file:files.map(f=>f.name)
    };
    for(const [k,values] of Object.entries(sensitiveValues)){
      const value=[...new Set(values.filter(Boolean))].join(' · ');
      if(!s(k)||!value)continue;
      extra.push([2,printTicket(privateItems()[k],value,'')]);flag(k);
    }
    pageBlocks(t('随行资料','旅の資料'),extra);
    return {pages,risk,format:o.format,scope,when,layout:o.layout,google:o.fields.length&&scopePlaces(o).length};
  }
  function proofPage(p,i) {
    return `<article class="ex-proof ex-${p.layout} ex-output-${p.format}"><div class="ex-mast"><b>YOHĀKU</b><span>${esc(p.when)}</span></div><div class="ex-paper">${p.pages[i]}</div>
      <footer><span>TRAVEL　/　${esc(p.scope)}</span><b>${folio(i+1)}　/　${folio(p.pages.length)}</b></footer></article>`;
  }
  function release(p) {
    const link=p.format==='link';
    const confirm=()=>{if(p.id)return;p.id=uid();p.tripId=S.trip.id;db().output.unshift(p);S.params.saved=p.id;close();render(0);};
    sheet(link?t('发布只读版本','閲覧版の公開'):t('发送前核对','共有前の確認'),card(row(formats()[p.format],p.pages.length+' P',null,'file',p.scope)+
      row(t('敏感信息','個人情報'),p.risk.length,null,'lock',p.risk.map(k=>privateItems()[k]).join(' · ')))+
      (p.google?note(googleRisk()):'')+note(link?t('持链接者均可看这版。后续编辑不同步。撤下链接无法收回副本。','リンクを知る人はこの版を閲覧できます。後日の編集は同期されず、コピーは回収できません。'):t('已发送的文件无法远程收回。','渡したファイルは回収できません。'),true)+
      note(t('仅演示，不会生成文件、发送或发布到网络。','デモのみ。ファイルの作成、送信、公開は行いません。')),
      primary(link?t('模拟发布','公開デモ'):t('存入演示文件夹','デモ内に保存'),link?online(confirm):confirm,'check'));
  }
  page('exProof',()=>{
    const p=[...db().output,...store().retained].find(x=>x.id===S.params.saved)||S.params.proof||compose(publication({day:S.day}));
    const link=p.format==='link',i=S.params.index||0;
    const turn=n=>{S.params.index=n;render(0);};
    const showAll=link||S.params.all;
    const modeLabel=showAll?t('单页','単頁'):t('连续','連続');
    if(p.revoked)return {title:formats().link,body:note(t('此演示链接已撤下。','このデモリンクは削除されました。'))};
    return {title:(p.id?demo():t('预览','プレビュー'))+' · '+formats()[p.format],
      actions:link?'':`<button class="link ex-proof-mode" aria-label="${esc(modeLabel)}" ${act(()=>{S.params.all=!showAll;render(0);})}>
        ${icon(showAll?'file':'layers',19)}<span>${esc(modeLabel)}</span></button>`,
      body:(link&&!p.id?network():'')+
        (p.id?card(row(link?'example.invalid/trip/v'+p.id:'Travel_v'+p.id+(p.format==='pdf'?'.pdf':'.png'),demo(),null,link?'globe':'file',t('仅当前会话 · 未发布或发送','このセッションのみ・未公開、未送信'))):'')+
        (showAll?list(p.pages,(_,j)=>proofPage(p,j)):proofPage(p,i))+
        (showAll?'':wrap(list(p.pages,(_,j)=>chip(folio(j+1),j===i,()=>turn(j)))))+
        (p.risk.length?note(p.risk.map(k=>privateItems()[k]).join(' · '),true):''),
      foot:p.id?(link?btn(t('撤下演示链接','リンクを削除'),()=>ask(t('撤下此版本？','この版を削除しますか？'),t('持有的副本无法收回。','保存済みのコピーは回収できません。'),t('撤下','削除'),()=>{p.revoked=true;render();},true),'btn danger'):
        btn(t('模拟系统分享','共有デモ'),()=>sheet(t('分享副本','コピーを共有'),note(t('系统分享演示，没有发送文件。','共有画面のデモです。ファイルは送信されません。'))+card(row('Travel_v'+p.id,formats()[p.format],null,'file',p.scope)),btn(t('完成','完了'),close)),'btn','share')):
        btn(t('返回修改','編集へ'),back)+primary(link?t('核对发布','公開を確認'):t('保存与分享','保存・共有'),()=>release(p),'share'),
      mount(root){root.querySelectorAll('[data-ex-map]').forEach(el=>el.onclick=()=>sheet(el.dataset.exMap,note(t('地图链接演示 · 不外跳','地図リンクのデモ・外部接続なし'))));}};
  });
})();

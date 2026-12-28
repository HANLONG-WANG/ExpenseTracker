(() => {
  'use strict';
  const {S,t,esc:E,icon,act,go,back,render,toast,page,btn,row,card,section,chip,field,sheet,close,ask,art,yen}=T;
  const clone=o=>JSON.parse(JSON.stringify(o)), days=()=>T.dayList(), city=d=>T.city(d);
  const by=id=>document.getElementById('pn-'+id), val=id=>by(id).value.trim();
  const pad=n=>String(n).padStart(2,'0'), mins=s=>s?+s.slice(0,2)*60 + +s.slice(3,5):null;
  const time=m=>m==null?'—':pad(Math.floor(m/60)%24)+':'+pad(m%60)+(m>=1440?' +'+Math.floor(m/1440):'');
  const duration=m=>m==null?t('待查','未確認'):m+t(' 分','分');
  function date(d,start=S.trip.start){
    const dt=new Date(T.dateOf(d,{start})+'T00:00:00Z');
    return [dt.getUTCMonth()+1,dt.getUTCDate(),t('日一二三四五六','日月火水木金土')[dt.getUTCDay()]];
  }
  const dayLabel=d=>{let [m,n,w]=date(d);return 'D'+d+' · '+m+'/'+n+' '+t('周','')+w+' '+city(d)};
  const toggle=(a,v)=>a.includes(v)?a.filter(x=>x!==v):[...a,v];
  const group=html=>'<div class="pn-group">'+html+'</div>';
  const press=(label,fn,html,cls='',attr='')=>`<button type="button" class="pn-btn ${cls}" aria-label="${E(label)}" ${act(fn)} ${attr}>${html}</button>`;
  const ib=(label,fn,ic,cls='')=>press(label,fn,icon(ic,19),'pn-icon '+cls);
  const danger=html=>'<div class="is-danger">'+html+'</div>';
  const action=(label,fn,ic)=>btn(label,fn,'btn primary',ic);
  const input=(label,id,value='',type='text',ph='')=>field(label,'pn-'+id,value,type,ph);
  const select=(label,id,values,selected)=>`<label class="field pn-select"><span>${E(label)}</span><select id="pn-${id}">${values.map(([v,l])=>`<option value="${E(v)}" ${v==selected?'selected':''}>${E(l)}</option>`).join('')}</select></label>`;
  const dateSelect=(id,d,label=t('日期','日付'))=>select(label,id,days().map(i=>[i,dayLabel(i)]),d);
  const pair=(a,b)=>'<div class="pn-pair">'+a+b+'</div>';
  const note=s=>'<p class="pn-note">'+E(s)+'</p>';
  const primary=(text,fn,ic)=>'<div class="pn-foot">'+action(text,fn,ic)+'</div>';
  const modes=()=>({walk:t('步行','徒歩'),train:t('电车','電車'),bus:t('巴士','バス'),bike:t('骑行','自転車'),car:t('自驾','車'),taxi:t('出租车','タクシー'),plane:t('飞机','飛行機'),boat:t('轮船','船'),mixed:t('换乘','乗り換え')});
  const kinds=()=>({free:t('自由时间','自由時間'),note:t('备注','メモ'),rest:t('休息','休憩'),bag:t('寄存行李','荷物預け'),buffer:t('交通缓冲','移動の余裕')});
  function label(n){
    if(n.booking&&!n.released&&!n.frozen){
      const o=orderInfo(n);
      if(o?.type==='stay'){
        const prefix=n.kind==='checkin'?t('入住','チェックイン'):n.kind==='checkout'?t('退房','チェックアウト'):
          n.id.endsWith('pickup')?t('取行李','荷物受取'):t('寄存','預け入れ');
        return prefix+' · '+T.bookTitle(o);
      }
      if(o?.localTitle)return T.bookTitle(o);
    }
    return n.title||n.frozen?.[S.lang]||(n.placeId?T.name(n.placeId):kinds()[n.kind]||t('安排','予定'));
  }
  const done=n=>['done','visited','completed'].includes(n.status), skip=n=>n.status==='skipped';
  const actual=n=>done(n)||n.status==='arrived'||!!n.actualIn;
  const sampleOrders={'n-checkin':'hotel','n-hotel':'hotel','n-sapporo':'jr','n-otaru':'jr','n-sushi':'sushi'};
  const reference=n=>n.released?null:n.booking||n.stayId||(S.trip.sample!==false?sampleOrders[n.id]:null);
  const orderById=id=>id&&S.bookingData?.orders.find(o=>o.id===id);
  const orderInfo=n=>orderById(reference(n));
  const cancelled=n=>orderInfo(n)?.status==='cancel';
  const booking=n=>!cancelled(n)&&reference(n);
  const orderStatus=o=>({
    intent:t('意向','候補'),pending:t('待确认','確認待ち'),booked:t('已预订','予約済み'),
    changed:t('已变更','変更済み'),cancel:t('已取消','キャンセル済み'),used:t('已使用','使用済み')
  })[o?.status]||'';
  const exitPlace=n=>n?.arrivalTime&&!cancelled(n)?n.arrivalPlaceId:n?.placeId;
  const railStop=n=>booking(n)==='jr'&&n.id==='n-otaru';
  const fixed=n=>actual(n)||!cancelled(n)&&(!!n.locked||!!booking(n)||!!n.anchor);
  const picture=(id,cls='')=>S.places[id]?T.placePicture(id,'pn-art '+cls):
    `<span aria-hidden="true" class="pn-art ${cls}">${art(id)}</span>`;
  const modeIcon=m=>icon(({taxi:'car',mixed:'route',night:'bus',coach:'bus',drive:'car',rental:'car',express:'train',limited:'train',metro:'train',tram:'train'})[m]||m,16);
  const order=n=>n.timing==='order', nr=(v)=>v===''?null:Number(v);
  const dayMeta=list=>({start:list[0]?.time||S.trip.departure||'08:30',startId:list[0]?.id,walk:45});
  const P=()=>{
    if(!days().includes(S.day))S.day=days()[0];
    if(!S.planData){
      S.planData={maps:{},meta:{},versions:[],alts:[],seq:0,fold:{},view:'day',focus:'n-canal'};
      for(const d of days()){
        const list=S.days[d];
        S.planData.meta[d]=dayMeta(list);
      }
      syncAnchors();
      for(const d of days())project(d,S.days[d],S.planData.meta[d],true);
      const initial=snapshot();
      const first=initial.days[3];
      if(S.trip.sample!==false&&first) initial.days[3]=first.filter(n=>n.id!=='n-cake');
      record(['初稿','初稿'],initial);
    }
    const p=S.planData;
    for(const d of days())p.meta[d]??=dayMeta(S.days[d]);
    if(p.startDate!==S.trip.start||p.endDate!==S.trip.end)syncAnchors();
    if(S.phase!=='before'&&!p.baseline){
      p.baseline=record(['出发时原计划','出発時の旅程'],snapshot()).id;
    }
    return p;
  };
  // One endpoint per side. A boundary already in the plan retains its own duration and visit.
  function endpoint(list,side,source,d){
    const isStart=side==='start';
    let prior=list.find(n=>n.anchor===side);
    if(prior)list.splice(list.indexOf(prior),1);
    for(const n of list)if(n.endpoint===side)delete n.endpoint;
    if(!source)return;
    const {placeId,stayId,title}=source;
    const edge=isStart?list[0]:list.at(-1);
    if(edge&&!edge.anchor&&!skip(edge)&&(placeId?edge.placeId===placeId:stayId&&reference(edge)===stayId)){
      edge.endpoint=side;
      return;
    }
    if(!prior||prior.placeId!==placeId||prior.stayId!==stayId){
      prior={id:'pn-'+d+'-'+side+'-'+(placeId||stayId),placeId,stayId,anchor:side,locked:false,
        minutes:0,time:'',cost:0,status:'planned',travel:null,mode:'walk'};
    }
    if(!placeId)prior.title=title;
    list[isStart?'unshift':'push'](prior);
  }
  function anchorChoice(d,side){
    const date=T.dateOf(d);
    const stay=orderById(T.bookAnchors(d)[side]?.stayId)||T.bookDB().orders.find(o=>o.type==='stay'&&o.status!=='cancel'&&
      (side==='start'?o.date<date&&o.end>=date:o.date<=date&&o.end>date));
    const key=side==='start'?'am':'pm';
    const value=stay?.overrides?.[date]?.[key]??S.planData.meta[d].ends?.[side]??'auto';
    return value==='none'?'':value;
  }
  function setChoice(d,side,choice,m=S.planData.meta[d]){
    m.ends??={};
    if(T.setBookAnchor(d,side,choice||null))delete m.ends[side];
    else m.ends[side]=choice;
  }
  function syncAnchors(scope=days()){
    const p=S.planData;
    p.startDate=S.trip.start;p.endDate=S.trip.end;
    for(const d of scope){
      const list=S.days[d],m=p.meta[d],book=T.bookAnchors(d);
      for(const n of list){
        if(cancelled(n)&&!actual(n)){
          n.locked=false;
          if(n.id==='n-hotel')delete n.anchor;
          if(n.timing==='fixed')n.timing='flex';
        }else if(n.id==='n-hotel'&&booking(n)&&!n.anchor){
          n.anchor='start';n.stayId='hotel';
        }
      }
      for(const side of ['start','end']){
        const manual=m.ends?.[side];
        const source=book[side]||(manual&&manual!=='auto'?{placeId:manual}:null);
        const old=list.find(n=>n.anchor===side||n.endpoint===side);
        if(!source&&!old)continue;
        const adjacent=side==='start'?list[1]:list.at(-2);
        const reuse=old?.anchor&&adjacent&&!adjacent.anchor&&!skip(adjacent)&&
          (source?.placeId?adjacent.placeId===source.placeId:source?.stayId&&reference(adjacent)===source.stayId);
        if(!reuse&&source&&old&&old===(side==='start'?list[0]:list.at(-1))&&old.placeId===source.placeId&&
           (old.endpoint||old.stayId===source.stayId)&&(!old.title||source.placeId||old.title===source.title))continue;
        endpoint(list,side,source,d);
      }
    }
  }
  T.refreshPlan=T.planAnchors=()=>{
    P();syncAnchors();refresh();
  };
  T.planSummary=d=>{P();syncAnchors([d]);return project(d)};
  function snapshot(){
    const snap=clone({days:S.days,meta:S.planData.meta,start:S.trip.start});
    for(const d of days())snap.meta[d].choices={start:anchorChoice(d,'start'),end:anchorChoice(d,'end')};
    for(const n of Object.values(snap.days).flat()){
      const p=S.places[n.placeId],window=stayWindow(n);
      if(window)n.frozenStay=window;
      if(p) n.frozen={zh:p.zh,ja:p.ja};
    }
    return snap;
  }
  function record(title,snap){
    const p=S.planData;
    const v={title:Array.isArray(title)?title:[title,title],snap,id:'v'+(++p.seq),at:new Date().toLocaleTimeString('en-GB',{hour:'2-digit',minute:'2-digit'})};
    p.versions.unshift(v);
    return v;
  }
  T.planSave=(zh,ja)=>{P();return record([zh,ja],snapshot()).id};
  const uid=()=> 'plan-'+(++P().seq);
  const fresh=(id,kind)=>({id:uid(),placeId:id,kind,minutes:kind==='note'?0:kind?15:30,time:'',mode:'walk',travel:null,cost:0,status:'planned',locked:false});
  const duplicate=n=>({...fresh(n.placeId,n.kind),preferredTime:n.preferredTime,title:n.title,note:n.note,minutes:n.minutes,cost:n.cost,timing:order(n)?'order':'flex',buffer:n.buffer});
  const find=(id,ds=S.days)=>Object.values(ds).flat().find(n=>n.id===id);
  const locate=id=>days().find(d=>S.days[d].some(n=>n.id===id));
  const current=()=>find(S.params.node)||find('n-canal')||S.days[S.day][0];
  const jump=(d,id)=>{S.day=d;P().focus=id;go('node',{node:id})};
  const unplaced=()=>Object.values(S.places).filter(p=>p.liked&&!Object.values(S.days).flat().some(n=>n.placeId===p.id&&!skip(n)));
  // Local sample legs are independent of schematic map coordinates.
  const paths={
    'hotel/park':[9,630],'park/tower':[10,700],'tower/hotel':[12,840],'hotel/sapporo':[8,560],'sapporo/otaru':[33,33800,'train'],'otaru/canal':[12,840],
    'canal/cake':[6,420],'cake/sushi':[5,350],'canal/lawson':[4,280],'lawson/cake':[5,350],
    'otaru/cake':[19,1330],'canal/sushi':[10,700],'canal/glass':[7,490],'glass/cake':[4,280],
    'otaru/glass':[13,910],'glass/music':[6,420],'music/cake':[2,140],'music/sushi':[6,420],
    'otaru/music':[17,1190],'glass/sushi':[9,630],'otaru/sushi':[11,770],'lawson/sushi':[8,560],
    'canal/music':[8,560],'lawson/otaru':[10,700],'sushi/hotel':[61,36500,'mixed']
  };
  function route(a,n){
    const from=exitPlace(a);
    if(!a||!n.placeId)return null;
    if(!from)return {travel:null,mode:'walk'};
    const data=paths[from+'/'+n.placeId]||paths[n.placeId+'/'+from];
    if(n.manual&&n.manual.from===a.id&&orderById(n.manual.bookingId)?.status!=='cancel') return n.manual;
    if(from===n.placeId)return null;
    if(n.legFrom===a.id&&n.legOrigin===from&&!n.manual&&!n.scheduled) return {travel:n.travel,mode:n.mode,distance:n.distance,fare:n.fare};
    if(data) return {travel:data[0],distance:data[1],mode:data[2]||'walk'};
    if((n.legFrom===undefined||n.legFrom===a.id&&!n.legOrigin)&&n.travel!=null&&!n.manual&&!a.arrivalTime) return {travel:n.travel,mode:n.mode||'walk',distance:n.distance,fare:n.fare};
    return {travel:null,mode:'walk'};
  }
  function business(id){
    const data=S.placesData?.details[id];
    if(data?.hours&&/^\d\d:\d\d–\d\d:\d\d$/.test(data.hours))return [...data.hours.split('–'),data.rating];
    return ({cake:['09:00','18:00','4.7'],music:['09:00','18:00','4.6'],glass:['09:00','18:00','4.4'],sushi:['11:00','21:00','4.5'],canal:['00:00','24:00','4.6'],lawson:['00:00','24:00','4.2']})[id];
  }
  function checkHours(d,r){
    const {n,start,end}=r,id=n.placeId;
    if(!id||n.anchor||actual(n)||r.windowLabel||orderInfo(n)?.type==='transport')return;
    const status=T.placeStatus(id);
    const checkAt=m=>T.placeHours(id,d+(m==null?0:Math.floor(m/1440)),m==null?null:time(m%1440));
    const open=checkAt(start),until=checkAt(end>start?end-1:end);
    if(open===false||until===false){
      const closed=checkAt(null)===false;
      const hours=business(id);
      r.alerts.push(status||(closed?t('当天休息','この日は定休日'):t('超出营业时间','営業時間外')+(hours?' '+hours.slice(0,2).join('–'):'')));
    }else if(status)r.missing.push(status);
    else if(open==null&&!booking(n))r.missing.push(t('营业日待查','営業日未確認'));
  }
  // A stay has an opening time and a deadline. Freeze them with the version, independently of its calculated arrival.
  function stayWindow(n){
    if(n.frozenStay)return n.frozenStay;
    const o=orderInfo(n);
    if(!o||o.type!=='stay'||o.status==='cancel')return null;
    const kind=n.id==='n-checkin'?'checkin':n.kind;
    if(kind!=='checkin'&&kind!=='checkout')return null;
    const {time,latest,until,arrival,leave,date}=o;
    return {kind,time,latest,until,arrival,leave,date};
  }
  function projectStay(r,window,meta,first){
    const {n,eta}=r;
    const input=n.actualIn||n.actual;
    if(window.kind==='checkout'){
      const deadline=mins(window.until);
      const planned=mins(window.leave)??Math.min(mins(meta.start),deadline??1440);
      r.start=mins(input)??(first||eta==null?planned:Math.max(planned,eta));
      if(deadline!=null){
        r.windowLabel=t('退房截止 ','チェックアウト期限 ')+window.until;
        if(r.start>deadline)r.alerts.push(t('超过退房截止 ','チェックアウト期限超過 ')+duration(r.start-deadline));
      }
    }else{
      // A post-midnight arrival is on the next local date, but still uses the original night's window.
      const offset=window.arrival?(Date.parse(window.date)-Date.parse(window.arrival.slice(0,10)))/60000:0;
      const earliest=mins(window.time)+offset;
      const planned=window.arrival?mins(window.arrival.slice(11,16)):earliest;
      const available=mins(input)??(first?null:eta);
      r.start=Math.max(earliest,input?available:planned,available??0);
      r.windowLabel=window.latest?t('入住 ','チェックイン ')+window.time+'–'+window.latest:t(window.time+' 起可入住',window.time+' からチェックイン');
      if(window.latest){
        const latest=mins(window.latest)+offset+(window.latest<window.time?1440:0);
        if(r.start>latest)r.alerts.push(t('超过最晚入住 ','最終チェックイン超過 ')+duration(r.start-latest));
      }
    }
    if(first)r.eta=r.start;
    if(r.eta!=null&&r.start>r.eta)r.gap=r.start-r.eta;
  }
  function project(d,list=S.days[d],meta=S.planData.meta[d],write=false){
    let cursor=mins(meta?.start),last=null,assumed=false;
    const first=list.find(n=>!skip(n));
    let afterCheckout=false;
    const charged=new Set(list.filter(n=>booking(n)&&n.cost).map(booking));
    const out={departure:meta?.start,rows:[],walk:0,distance:0,travel:0,cost:0,wait:0,errors:[],missing:[],partial:false};
    for(const n of list){
      const r={n,prev:last,alerts:[],missing:[]};
      out.rows.push(r);
      if(skip(n)){if(booking(n))out.cost+=+n.cost||0; continue}
      const leg=r.leg=route(last,n);
      if(n.manual&&n.manual.from!==last?.id) (n.manual.bookingId?r.alerts:r.missing).push(t('原路段已脱离，需重接','元の区間と接続しません'));
      if(railStop(n)&&last?.id!=='n-sapporo')r.alerts.push(t('原车票无法衔接','予約列車に接続できません'));
      if(meta?.resume===n.id) cursor=mins(meta.now);
      if(leg){
        if(leg.depart&&leg.arrive){
          const depart=mins(leg.depart),arrive=mins(leg.arrive);
          r.wait=cursor==null?null:depart-cursor;
          if(r.wait<0){
            r.missed=true;
            r.alerts.push(t('错过 ','乗り遅れ ')+leg.depart+' · '+time(cursor)+t(' 才能出发',' に出発可能'));
            cursor=null;
          }else{
            if(r.wait==null)r.missing.push(t('发车前接驳待查','出発前の乗り継ぎ未確認'));
            else out.wait+=r.wait;
            cursor=arrive+(arrive<depart?1440:0);
          }
        }else if(leg.travel==null){
          cursor=null;r.missing.push(t('移动时间待查','移動時間が未確認'));
        }else if(cursor!=null)cursor+=leg.travel;
        if(leg.travel!=null){
          out.travel+=leg.travel;
          if(leg.mode==='walk')out.walk+=leg.travel;
        }
        if(leg.distance==null)out.partial=true;else out.distance+=leg.distance;
        if(leg.fare!=null){
          if(!charged.has(leg.bookingId))out.cost+=+leg.fare;
          if(leg.bookingId)charged.add(leg.bookingId);
        }
        else if(!['walk','bike'].includes(leg.mode)&&!booking(n))r.missing.push(t('票价待查','運賃未確認'));
      }
      if(cursor!=null)cursor+=+n.buffer||0;
      if(n.actualIn||n.actual)cursor=mins(n.actualIn||n.actual);
      const window=stayWindow(n);
      const initial=n===first&&meta?.resume!==n.id&&!n.actualIn&&!n.actual;
      // An early checkout added before a previously planned first stop must not bring that stop forward.
      const preferred=actual(n)?null:n.preferredTime||(afterCheckout&&meta.startId===n.id?meta.start:null);
      const target=n.locked?mins(n.time):order(n)?null:mins(preferred);
      if(initial&&target!=null)cursor=target;
      r.eta=cursor;
      r.assumed=assumed;
      if(window){
        projectStay(r,window,meta,initial);
        afterCheckout=window.kind==='checkout';
      }else{
        r.start=order(n)?null:target??cursor;
        if(target!=null&&cursor!=null){
          r.gap=target-cursor;
          if(r.gap<0){
            const planned=n.locked?'':t('计划 ','予定 ')+time(target)+' · ';
            r.alerts.push(planned+t('晚 '+(-r.gap)+' 分钟','遅れ '+(-r.gap)+'分')+' · '+t('预计','到着見込')+' '+time(cursor));
            if(!n.locked)r.start=cursor;
            if(booking(n)==='jr'||n.kind==='transport')assumed=true;
          }
        }
        if(!n.anchor)afterCheckout=false;
      }
      if(initial&&r.start!=null)out.departure=time(r.start);
      if(r.gap>0)out.wait+=r.gap;
      r.end=r.start==null?null:r.start+(+n.minutes||0);
      if(n.arrivalTime&&!cancelled(n)){
        r.end=mins(n.arrivalTime);
        out.travel+=+n.minutes||0;
      }
      cursor=n.actualOut?mins(n.actualOut):r.end;
      const o=orderInfo(n);
      if(o?.status==='cancel')r.alerts.push(t('订单已取消，请重新安排','予約はキャンセル済みです'));
      if(o?.status==='changed'&&o.type!=='stay'&&n.time!==(o.type==='transport'?(railStop(n)||n.id.endsWith('in'+n.segment)?o.legs[n.segment||0]?.arrive:o.legs[n.segment||0]?.time):o.time))r.alerts.push(t('订单已改期，核对时刻','予約変更後の時刻を確認'));
      const meet=o?.legs?.[0].meet?.slice(11,16);
      if(booking(n)==='jr'&&!railStop(n)&&meet&&r.eta>mins(meet)&&r.eta<=r.start)r.alerts.push(t('赶不上 ','間に合わない集合時刻 ')+meet+t(' 集合',''));
      checkHours(d,r);
      if(n.placeId&&S.places[n.placeId]?.x==null)r.missing.push(t('尚未定位','位置未設定'));
      out.cost+=+n.cost||0;
      if(write){
        if(!n.locked||window)n.time=r.start==null?'':time(r.start);
        if(n.placeId){n.travel=leg?leg.travel:0;n.mode=leg?.mode||'walk';n.legFrom=last?.id||null;n.legOrigin=exitPlace(last);n.distance=leg?.distance;n.fare=leg?.bookingId?null:leg?.fare;n.scheduled=!!leg?.depart}
      }
      if(n.placeId||n.arrivalTime)last=n;
      for(const k of ['alerts','missing'])for(const msg of r[k])out[k==='alerts'?'errors':'missing'].push({n,msg});
    }
    if(out.walk>(meta?.walk||45))out.errors.push({n:last,msg:t('步行超出偏好','徒歩の目安を超過')+' '+duration(out.walk-meta.walk)});
    const stops=out.rows.filter(r=>exitPlace(r.n)&&!skip(r.n));
    for(let i=2;i<stops.length;i++){
      const r=stops[i];
      if(!r.n.anchor&&r.n.placeId===exitPlace(stops[i-2].n)&&r.n.placeId!==exitPlace(stops[i-1].n)){
        const msg=t('路线折返','経路が重複');
        r.alerts.push(msg);out.errors.push({n:r.n,msg});
      }
    }
    out.finish=cursor;
    return out;
  }
  function refresh(ds=days()){
    ds.forEach(d=>project(d,S.days[d],P().meta[d],true));
  }
  const fingerprint=()=>JSON.stringify([S.days,P().meta,S.trip.start]);
  function change(fn,reason){
    const p=P(),before=snapshot();
    if(reason)record(reason,before);
    fn();
    syncAnchors();refresh();
    p.undo={before,after:fingerprint()};
    p.selection=null;
  }
  function restoreRaw(snap,ds){
    for(const d of ds){
      S.days[d]=clone(snap.days[d]);
      for(const n of S.days[d]){delete n.frozen;delete n.frozenStay}
      const m=clone(snap.meta[d]);
      for(const side of ['start','end']){
        if(m.choices&&m.choices[side]!==anchorChoice(d,side))setChoice(d,side,m.choices[side],m);
      }
      delete m.choices;
      P().meta[d]=m;
    }
  }
  function undo(){
    const p=P();
    if(!p.undo||p.undo.after!==fingerprint())return toast(t('行程已变化，请比较版本','予定が変更されました。版を比較してください'));
    if(p.undo.alts){
      p.undo.alts.selected.active=false;
      p.undo.alts.active.forEach(x=>x.active=true);
    }
    restoreRaw(p.undo.before,days());p.undo=null;syncAnchors();refresh();close();render();toast(t('已撤销','元に戻しました'));
  }
  const undoButton=()=>P().undo?.after===fingerprint()?btn(t('撤销','元に戻す'),undo,'link','history'):'';
  const openAt=(d,id,all=false)=>{
    const p=P();S.day=d;p.focus=id;p.view=all?'all':'day';p.scrollTo=id||('day-'+d);close();
    if(S.page==='plan')render();else go('plan');
  };
  const travelParams=(d,n,prev)=>({day:d,node:n?.id,from:exitPlace(prev),to:n?.placeId,after:prev?.id,before:n?.id});
  const moveText=l=>(l.depart&&l.arrive?l.depart+' → '+l.arrive+' · ':'')+(modes()[l.mode]||t('换乘','乗り換え'))+' '+duration(l.travel)+(l.distance!=null&&l.mode==='walk'?' · '+l.distance+' m':l.fare!=null?' · '+yen(l.fare):'');
  const distance=q=>(q.partial?t('已知 ','確認済み '):'')+(q.distance/1000).toFixed(1)+' km';
  const summary=q=>[duration(q.travel),distance(q),t('步行 ','徒歩 ')+duration(q.walk),yen(q.cost)].join(' · ');

  function dateBar(){
    const p=P();
    const all=t('全程','全日程'),map=t('地图联动','地図連動');
    return '<div class="pn-bar">'+press(all,()=>openAt(S.day,null,p.view!=='all'),icon('list',17)+all,'pn-all','aria-pressed="'+(p.view==='all')+'"')+
      '<div class="pn-days">'+days().map(d=>{
        const [m,day,w]=date(d);
        return press(dayLabel(d),()=>{p.view=p.view==='map'?'map':'day';S.day=d;p.scrollTo='day-'+d;render()},
          '<small>'+t('周','')+w+'</small><b>'+day+'</b>','pn-date','data-pn-date="'+d+'" aria-pressed="'+(d===S.day&&p.view!=='all')+'"');
      }).join('')+'</div>'+press(map,()=>{p.view=p.view==='map'?'day':'map';p.scrollTo=locate(p.focus)===S.day?p.focus:'day-'+S.day;render()},icon('map',20),'pn-map-toggle','aria-pressed="'+(p.view==='map')+'"')+'</div>';
  }
  function miniMap(d,linked){
    const p=P(),n=S.days[d].find(x=>x.id===p.focus)||S.days[d].find(x=>x.placeId);
    const onPick=id=>{
      const matches=S.days[d].filter(n=>n.placeId===id);
      const focus=n=>{close();S.day=d;p.focus=n.id;p.view='map';p.scrollTo=n.id;render()};
      if(matches.length===1)focus(matches[0]);
      else if(matches.length)sheet(T.name(id),card(matches.map(x=>row(label(x),x.time||'—',()=>focus(x),'pin')).join('')));
    };
    return `<div class="pn-map ${linked?'pn-stuck':''}" data-pn-map="${d}">
      ${T.routeMap?T.routeMap({day:d,focus:n?.placeId,compact:true,onPick}):art('city')}
      ${ib(t('打开地图','地図を開く'),()=>{S.day=d;go('map',{day:d,id:n?.placeId,focus:n?.placeId,node:n?.id})},'layers','pn-expand')}
      ${linked&&n?btn(label(n),()=>jump(d,n.id),'pn-map-name','pin'):''}</div>`;
  }
  function dayHead(d,q){
    const p=P(),meta=p.meta[d],linked=p.view==='map',all=p.view==='all';
    const title=meta.title||city(d);
    const count=q.rows.filter(r=>r.n.placeId&&!r.n.anchor&&!skip(r.n)).length;
    const menu=ib(t('当日菜单','この日のメニュー'),()=>dayMenu(d),'more');
    const dateText=all?dayLabel(d).split(' · ')[1]:'';
    const dayNum='<b class="pn-daynum">'+(S.theme==='objects'?'D':'DAY ')+pad(d)+'</b>';
    const head=press(title,()=>{S.day=d;go('day',{day:d})},dayNum+'<strong>'+E(title)+'</strong>'+(all?'<small>'+E(dateText)+'</small>':''),'pn-title');
    const fold=ib(t('折叠或展开路线','ルートの表示切替'),()=>{if(linked)p.view='day';else p.maps[d]=!p.maps[d];render()},'route',p.maps[d]||linked?'pn-on':'');
    const stats=press(summary(q),()=>{S.day=d;go('day',{day:d})},icon('pin',15)+count+icon('clock',15)+duration(q.travel)+(q.missing.length?'*':'')+'<b>'+yen(q.cost)+'</b>','pn-stats');
    const forecast=T.prepSummary(d).weather;
    const weather=press(t('天气与日落','天気と日没'),()=>{S.day=d;go('weather',{day:d})},icon(/雪/.test(forecast)?'snow':'cloud',17)+E(forecast||t('预报待查','予報未確認')),'pn-weather');
    const line='<div class="pn-caption">'+head+fold+menu+'</div><div class="pn-summary">'+weather+stats+'</div>';
    return '<div class="pn-head">'+line+(meta.note?note(meta.note):'')+'</div>'+
      (p.maps[d]&&!linked?miniMap(d,false):'')+
      (q.errors.length||q.missing.length?btn(q.errors.length?t(q.errors.length+' 处冲突',q.errors.length+' 件の競合')+' · '+q.errors[0].msg:t('待核实','要確認')+' · '+q.missing.length,()=>check(d),'pn-alert'+(!q.errors.length?' pn-info':''),q.errors.length?'alert':'info'):'');
  }
  function stop(d,r,i){
    const {n,prev,leg}=r,p=P(),selected=p.selection?.includes(n.id),place=S.places[n.placeId],orderData=orderInfo(n);
    const rail=n.id==='n-sapporo'&&booking(n)==='jr',isTicket=rail||!cancelled(n)&&(n.kind==='transport'||orderData?.type==='transport'&&!railStop(n)),isHotel=place?.icon==='hotel'||orderData?.type==='stay';
    const canShow=booking(n)&&!railStop(n)&&!n.anchor&&(rail||S.bookingData?.files.some(f=>f.order===booking(n)&&f.visible));
    const doneFold=done(n)&&!p.fold[d];
    const open=()=>{
      S.day=d;
      if(p.selection){p.selection=toggle(p.selection,n.id);render()}
      else if(p.view==='map'&&p.focus!==n.id&&n.placeId){p.focus=n.id;render()}
      else jump(d,n.id);
    };
    const insert=()=>addPanel(d,i);
    const link=leg&&(!railStop(n)||prev?.id!=='n-sapporo')?press(moveText(leg),()=>{S.day=d;go('leg',travelParams(d,n,prev))},modeIcon(leg.mode)+E(moveText(leg))+icon('right',14),leg.depart?'pn-leg pn-timed':'pn-leg'):'';
    const add=ib(t('在此插入','ここに追加'),insert,'add','pn-plus');
    const wait=r.wait>0?'<span class="pn-gap">'+t('等候 ','待ち ')+duration(r.wait)+'</span>':'';
    const gap=r.gap>0&&n.id!=='n-sapporo'?'<span class="pn-gap">'+t('余 ','余裕 ')+duration(r.gap)+'</span>':'';
    const between=railStop(n)&&prev?.id==='n-sapporo'?press(t('查看列车区间','列車区間を確認'),()=>go('leg',{node:n.id,day:d}),icon('train',15)+E(prev.time+' → '+n.time+' · '+duration(leg?.travel)),'pn-rail-link'):i?'<div class="pn-between">'+add+link+wait+gap+'</div>':'';
    const clock=press(t('安排时间','時刻設定')+' '+label(n)+' '+time(r.start),p.selection?open:()=>timeForm(d,n),
      '<b>'+E(skip(n)||order(n)?'—':time(r.start))+'</b>'+(n.locked?icon('lock',13):n.minutes?'<small>'+duration(n.minutes)+'</small>':''),'pn-clock');
    const marker=p.selection?(selected?icon('check',16):''):done(n)?icon('check',15):n.anchor?icon('hotel',15):i+1;
    const numbers=p.selection?press(label(n),open,'<span class="pn-marker">'+marker+'</span>','pn-tick','aria-pressed="'+!!selected+'"'):'<span class="pn-marker">'+marker+'</span>';
    const endpointTag=(n.anchor||n.endpoint)==='start'?t('出发','出発'):t('返回','戻り');
    const tag=skip(n)?t('已跳过','スキップ'):done(n)?t('已完成','完了'):n.status==='arrived'?t('已到达','到着済み'):
      n.anchor||n.endpoint&&!booking(n)?endpointTag:railStop(n)?t('到站','到着'):
      orderStatus(orderData)||(order(n)?t('仅顺序','順序のみ'):'');
    const local=place?.ja!==label(n)&&!isHotel&&!isTicket&&!railStop(n)?place?.ja:'';
    const cat=!isTicket&&({food:t('餐饮','グルメ'),pin:t('景点','観光'),shop:t('购物','買い物'),hotel:t('住宿','宿泊')})[place?.icon];
    const rating=!isTicket&&business(n.placeId)?.[2];
    const service=orderData?.legs?.[n.segment||0];
    const rideTitle=rail?'JR · '+(service?.code||'快速 81'):service?.code||service?.company||(orderData&&T.bookTitle(orderData));
    const detail=isTicket?'<span class="pn-ride">'+modeIcon(service?.mode||n.mode)+E(rideTitle&&rideTitle!==label(n)?rideTitle:t('固定班次','指定便'))+'</span>':'';
    const subtitle=[tag,r.windowLabel,n.arrivalTime&&!cancelled(n)?t('到达 ','到着 ')+n.arrivalTime:'',cat,rating?'★ '+rating:'',n.cost?yen(n.cost):''].filter(Boolean).join(' · ');
    const words='<span class="pn-words">'+detail+'<strong>'+E(label(n))+'</strong>'+
      (!doneFold&&!skip(n)?(local?'<small>'+E(local)+'</small>':'')+(n.note?'<small>'+E(n.note)+'</small>':''):'')+
      (subtitle?'<span class="pn-detail">'+E(subtitle)+'</span>':'')+'</span>';
    const photo=!isTicket&&!railStop(n)&&place&&!skip(n)&&!doneFold?picture(n.placeId):'';
    const body=press(label(n)+' '+subtitle,open,S.theme==='magazine'?words+photo:photo+words,'pn-main','data-pn-hold="'+E(n.id)+'"'+(p.selection?' aria-pressed="'+!!selected+'"':''));
    const handle=p.selection?'':canShow?ib(t('出示票券','チケットを表示'),()=>go('ticket',{id:booking(n)}),'ticket','pn-ticket-btn'):
      (!fixed(n)?press(t('拖动或换日','ドラッグ・日付変更')+' '+label(n),()=>movePanel([n]),icon('drag',17),'pn-handle','data-pn-drag="'+E(n.id)+'"'):ib(label(n),open,'right','pn-edge'));
    return `<div class="pn-stop ${isTicket?'pn-ticket':isHotel?'pn-hotel':!n.placeId?'pn-block':''} ${skip(n)?'pn-skipped':''} ${selected?'pn-selected':''} ${p.view==='map'&&p.focus===n.id?'pn-active':''} ${railStop(n)?'pn-arrival':''}" data-pn-id="${E(n.id)}" data-pn-index="${i}">${between}
      <div class="pn-line">${clock}${numbers}<div class="pn-card">${body}${handle}</div></div>
      ${r.alerts.length||r.assumed||T.placeStatus?.(n.placeId)?btn(r.alerts[0]||r.missing[0]||t('按原班次假设','元の便を想定'),()=>check(d),'pn-alert pn-inline','alert'):''}</div>`;
  }
  function timeline(d){
    const q=T.planSummary(d),p=P(),empty=!q.rows.some(r=>!r.n.anchor);
    return `<section class="pn-day" data-pn-day="${d}">${dayHead(d,q)}
      ${q.rows.some(r=>done(r.n))?btn(p.fold[d]?t('折叠已完成','完了分を折りたたむ'):t('展开已完成','完了分を開く'),()=>{p.fold[d]=!p.fold[d];render()},'link','down'):''}
      <div class="pn-track">${q.rows.map((r,i)=>stop(d,r,i)).join('')}</div>
      ${empty?'<div class="pn-empty">'+picture(S.trip.sample===false?'bag':'empty')+t('尚未安排','まだ予定がありません')+action(t('添加行程','予定を追加'),()=>addPanel(d,q.rows.length),'add')+'</div>':
        '<div class="pn-end">'+btn(t('添加行程','予定を追加'),()=>addPanel(d,q.rows.length),'btn','add')+btn(t('优化顺序','順序を最適化'),()=>{S.day=d;go('optimize')},'link','route')+'</div>'}</section>`;
  }
  function drawer(){
    const p=P();
    if(p.selection){
      const ids=S.days[S.day].map(n=>n.id),all=ids.every(id=>p.selection.includes(id));
      const run=action(t('操作','操作')+' · '+p.selection.length,batch,'more');
      return '<div class="pn-group pn-multi">'+btn(t('取消','キャンセル'),()=>{p.selection=null;render()},'link')+
        btn(all?t('清除选择','選択解除'):t('全选当天','この日を全選択'),()=>{p.selection=all?[]:ids;render()},'link')+
        (p.selection.length?run:run.replace('<button ','<button disabled '))+'</div>';
    }
    const list=unplaced();
    return `<div class="pn-tray">${p.drawer?'<div class="pn-shelf">'+list.map(x=>press(T.name(x.id),()=>choosePosition(S.day,fresh(x.id)),picture(x.id)+'<span>'+E(T.name(x.id))+'</span>'+icon('drag',16),'pn-saved','data-pn-save="'+E(x.id)+'"')).join('')+btn(t('全部收藏','お気に入り一覧'),()=>go('favorites'),'link','heart')+'</div>':''}
      ${group(btn(t('待安排','未配置')+' '+list.length,()=>{p.drawer=!p.drawer;render()},'link',p.drawer?'down':'heart')+btn(t('备选方案','別プラン'),()=>go('alternatives'),'link','layers')+(undoButton()||btn(t('多选','複数選択'),()=>{p.selection=[];render()},'link','check')))}</div>`;
  }
  function scenario(){
    const msg={offline:t('离线 · 使用本机路线','オフライン · 保存済み経路'),quota:t('路线额度用尽 · 手动编辑可用','経路の上限到達 · 手入力可'),error:t('更新失败 · 重试','更新失敗 · 再試行'),denied:t('未开启定位 · 选站查看','位置情報なし · 地点から選択'),loading:t('正在加载 · 查看本机计划','読み込み中 · 保存分を表示')};
    return msg[S.scenario]?group(btn(msg[S.scenario],()=>{S.scenario='normal';render()},'link','refresh')+(S.scenario==='quota'?btn(t('用量','利用状況'),()=>go('usage'),'link'):' ')):'';
  }
  page('plan',()=>{
    const p=P();
    if(S.params.day&&!S.params.pnOpened&&days().includes(+S.params.day)){
      S.params.pnOpened=true;S.day=+S.params.day;p.view='day';
      p.focus=S.params.node||S.days[S.day].find(n=>booking(n)===S.params.booking&&S.params.booking)?.id;
      p.scrollTo=p.focus||'day-'+S.day;
    }
    const d=S.day;
    const active=S.days[d].find(n=>n.id===p.focus);
    S.params.node=active?.id;S.params.focus=active?.placeId;
    if(S.scenario==='empty')return {title:T.tripName(),tab:'plan',body:'<div class="pn-empty">'+picture(S.trip.sample===false?'bag':'empty')+t('尚未安排行程','まだ予定がありません')+action(t('添加行程','予定を追加'),()=>{S.scenario='normal';const day=days().find(k=>S.days[k].every(n=>n.anchor))||d;S.day=day;render();addPanel(day,S.days[day].length)},'add')+btn(t('查看示例','サンプルを見る'),()=>{S.scenario='normal';render()},'link demo-only')+'</div>'};
    return {title:T.tripName(),tab:'plan',
      body:'<div class="pn-board">'+dateBar()+scenario()+(p.view==='map'?miniMap(d,true):'')+'<div id="pn-lines">'+(p.view==='all'?days():[d]).map(timeline).join('')+'</div></div>',foot:drawer(),mount};
  });
  function mount(root){
    const p=P(),bar=root.querySelector('.pn-days'),focus=bar.querySelector('[data-pn-date="'+S.day+'"]');
    if(focus) bar.scrollLeft=focus.offsetLeft-(bar.clientWidth-focus.clientWidth)/2;
    const target=p.scrollTo;
    if(target){
      const hit=Array.from(root.querySelectorAll('[data-pn-id]')).find(el=>el.dataset.pnId===target)||root.querySelector('[data-pn-day="'+S.day+'"]');
      if(hit)root.scrollTop+=(hit.getBoundingClientRect().top-root.getBoundingClientRect().top)*root.offsetWidth/root.getBoundingClientRect().width-root.querySelector('.pn-bar').offsetHeight-(root.querySelector('.pn-stuck')?.offsetHeight||0)-6;
      delete p.scrollTo;
    }
    root.querySelectorAll('[data-pn-map] [data-place]').forEach(mark=>{
      mark.onkeydown=e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();mark.dispatchEvent(new MouseEvent('click',{bubbles:true}))}};
    });
    document.querySelectorAll('[data-pn-drag],[data-pn-hold],[data-pn-save]').forEach(el=>el.onpointerdown=e=>drag(root,e,el));
  }
  function drag(root,e,el){
    const p=P(),saved=el.dataset.pnSave,n=saved?fresh(saved):find(el.dataset.pnDrag||el.dataset.pnHold);
    if(fixed(n)||p.selection||e.button!==0)return;
    let live=false,over=null,day=S.day,timer,hover,preview,ghost,source,scroll;
    const start=()=>{
      clearTimeout(timer);live=true;
      el.setPointerCapture(e.pointerId);
      ghost=document.createElement('div');ghost.className='pn-ghost';ghost.textContent=label(n);
      root.append(ghost);source=el.closest('.pn-stop');source?.classList.add('pn-source');track(e);
    };
    function track(ev){
      if(!live){
        if(Math.hypot(ev.clientX-e.clientX,ev.clientY-e.clientY)>7){
          if(el.dataset.pnHold)return finish();
          start();
        }else return;
      }
      const x=ev.clientX,y=ev.clientY,box=root.getBoundingClientRect();
      const scale=root.offsetWidth/box.width;
      ghost.style.left=((x-box.left)*scale)+'px';ghost.style.top=((y-box.top)*scale+root.scrollTop)+'px';
      root.querySelectorAll('.pn-drop').forEach(a=>a.classList.remove('pn-drop'));
      over=null;
      const hit=document.elementFromPoint(x,y),dt=hit?.closest('[data-pn-date]');
      clearInterval(scroll);
      if(dt){
        const target=+dt.dataset.pnDate;
        dt.classList.add('pn-drop');over=[target,S.days[target].length];
        if(day!==target){
          clearTimeout(hover);
          hover=setTimeout(()=>{
            day=target;dt.scrollIntoView({block:'nearest',inline:'center'});
            if(p.view==='all')root.querySelector('[data-pn-day="'+day+'"]').scrollIntoView({block:'center'});
            else{
              by('lines').hidden=true;
              preview?.remove();preview=document.createElement('div');preview.innerHTML=timeline(day);root.querySelector('.pn-board').append(preview);root.scrollTop=0;
            }
          },300);
        }
        return;
      }
      clearTimeout(hover);
      const zone=hit?.closest('[data-pn-day]');
      if(!zone)return;
      if(y>box.bottom-42||y<box.top+86)scroll=setInterval(()=>root.scrollTop+=y>box.bottom-42?8:-8,24);
      const d=+zone.dataset.pnDay;
      const next=[...zone.querySelectorAll('.pn-stop')].find(s=>{const r=s.getBoundingClientRect();return y<r.top+r.height*.62});
      (next||zone.querySelector('.pn-end')).classList.add('pn-drop');
      over=[d,next?+next.dataset.pnIndex:S.days[d].length];
    }
    function finish(ev){
      clearTimeout(timer);clearTimeout(hover);clearInterval(scroll);
      window.removeEventListener('pointermove',track);window.removeEventListener('pointerup',finish);window.removeEventListener('pointercancel',finish);
      if(!live)return;
      window.addEventListener('click',x=>{x.preventDefault();x.stopImmediatePropagation()},{capture:true,once:true,signal:AbortSignal.timeout(260)});
      ghost.remove();source?.classList.remove('pn-source');preview?.remove();by('lines').hidden=false;
      root.querySelectorAll('.pn-drop').forEach(a=>a.classList.remove('pn-drop'));
      if(over&&ev?.type==='pointerup')relocate([n],over[0],over[1],false);
    }
    timer=setTimeout(start,el.dataset.pnHold?460:220);
    window.addEventListener('pointermove',track);
    window.addEventListener('pointerup',finish);window.addEventListener('pointercancel',finish);
  }

  function relocate(nodes,d,index,copy=false){
    const list=copy?nodes.map(duplicate):nodes;
    const ids=new Set(list.map(n=>n.id));
    if(!copy&&nodes.some(fixed))return toast(t('请只选择可移动的安排','移動可能な予定を選んでください'));
    if(S.days[d][index]&&railStop(S.days[d][index])&&S.days[d][index-1]?.id==='n-sapporo')index++;
    if(index===0&&S.days[d][0]?.anchor==='start')index++;
    if(index===S.days[d].length&&S.days[d].at(-1)?.anchor==='end')index--;
    const at=S.days[d].slice(0,index).filter(n=>!ids.has(n.id)).length;
    change(()=>{
      for(const day of days())S.days[day]=S.days[day].filter(n=>!ids.has(n.id));
      S.days[d].splice(at,0,...list);
    });
    P().drawer=false;
    openAt(d,list[0].id,P().view==='all');
  }
  function positionOptions(d,omit=[]){
    return S.days[d].flatMap((n,i)=>omit.includes(n.id)||n.anchor==='start'||railStop(n)?[]:[[i,t('放在「','「')+label(n)+t('」前','」の前')]]).concat([[S.days[d].length,t('当天末尾','最後に追加')]]);
  }
  function choosePosition(d,n){movePanel([n],false,d)}
  function movePanel(list,copy=false,d=S.day){
    const omit=copy?[]:list.map(n=>n.id);
    const title=copy?t('复制到','コピー先'):t('安排位置','配置先');
    sheet(title,note(list.map(label).join(' · '))+dateSelect('dest',d)+select(t('插入位置','挿入位置'),'slot',positionOptions(d,omit),S.days[d].length)+
      (copy?note(t('仅复制安排，不带预订、付款或到访。','予約・支払い・訪問記録を除いてコピーします。')):''),
      primary(title+' · D'+d,()=>relocate(list,d,+val('slot'),copy),'check'));
    by('dest').onchange=()=>movePanel(list,copy,+val('dest'));
  }
  function remove(list,like){
    const title=like?t('移回收藏','お気に入りに戻す'):t('移出行程','予定から外す');
    const ids=new Set(list.map(n=>n.id));
    ask(title+' · '+list.length,list.map(label).join('、')+'。'+t('移除这些安排和提醒，保留地点、到访、订单、车票和原消费。','予定と通知を外します。スポット、訪問記録、予約、チケット、支払いは残ります。'),title,()=>{
      change(()=>{
        for(const d of days())S.days[d]=S.days[d].filter(n=>!ids.has(n.id));
        if(like)for(const n of list)if(n.placeId)T.savePlace(n.placeId,'trip',true);
      });
      if(S.page==='node')back();else render();
    },true);
  }
  function batch(){
    const p=P(),list=Object.values(S.days).flat().filter(n=>p.selection.includes(n.id));
    if(!list.length)return toast(t('请先选择安排','予定を選んでください'));
    const free=list.filter(n=>!fixed(n)),places=free.filter(n=>n.placeId);
    sheet(t('已选 ','選択中 ')+list.length,
      card(row(t('复制','コピー'),list.length,()=>movePanel(list,true),'copy')+
      (free.length?row(t('移动','移動'),free.length,()=>movePanel(free),'swap')+row(t('加入备选','別プランへ'),free.length,()=>saveSelection(free),'layers'):'')+
      (places.length?row(t('移回收藏','お気に入りに戻す'),places.length,()=>remove(places,true),'heart'):'')+
      (free.length?danger(row(t('移出行程','予定から外す'),free.length,()=>remove(free,false),'trash')):''))+
      (free.length<list.length?note(t('固定和已到访项目仅可复制。','固定・訪問済みの予定はコピーのみ可能です。')):''));
  }
  function addBody(d,i){
    const prev=S.days[d][i-1],n=S.days[d][i],params=travelParams(d,n,prev);
    const options=[
      ['search',t('搜索地点','スポット検索'),'search'],['favorites',t('收藏','お気に入り'),'heart'],['map',t('地图选点','地図で選ぶ'),'map'],
      ['transport',t('交通','交通'),'train'],['stay',t('住宿','宿泊'),'hotel'],['booking',t('预约','予約'),'calendar'],
      ['bookings',t('已有预订','予約一覧'),'ticket'],['import',t('导入资料','資料を取込'),'file']
    ];
    return (prev||n?note((prev?label(prev):t('出发','出発'))+' → '+(n?label(n):t('当日末尾','最後'))):'')+
      '<div class="pn-search">'+input(t('地点、地址或地图链接','スポット・住所・地図リンク'),'query')+
      ib(t('搜索','検索'),()=>{const q=val('query');go(/^https?:/i.test(q)?'import':'search',{...params,q,text:q})},'search')+'</div>'+
      '<div class="pn-addgrid">'+options.map(([id,l,ic])=>press(l,()=>go(id,{...params,create:['booking','stay','transport'].includes(id)}),icon(ic)+E(l))).join('')+'</div>'+
      group(Object.entries(kinds()).map(([id,l])=>btn(l,()=>editForm(d,fresh(null,id),i),'link',id==='bag'?'bag':'clock')).join(''))+
      section(t('直接加入','すぐ追加'),card(unplaced().map(x=>row(T.name(x.id),'＋',()=>relocate([fresh(x.id)],d,i),x.icon)).join('')+
        row(t('手填地点','手入力'),'',()=>editForm(d,fresh(null,'custom'),i),'edit')));
  }
  function addPanel(d,i){S.day=d;sheet(t('添加行程','予定を追加'),addBody(d,i))}
  page('add',()=>{
    P();
    const d=S.params.day||S.day,at=S.days[d].findIndex(n=>n.id===S.params.node);
    return {title:t('添加行程','予定を追加'),body:addBody(d,at<0?S.days[d].length:at+1)};
  });
  function editForm(d,n,index){
    const adding=index!=null,free=!n.placeId;
    sheet(adding?t('添加行程','予定を追加'):t('编辑安排','予定を編集'),
      (free?input(t('名称','名称'),'title',n.title||kinds()[n.kind]):note(label(n)))+
      (!order(n)&&!n.locked&&!n.anchor?input(t('停留（分钟）','滞在（分）'),'duration',n.minutes,'number'):'')+
      (!booking(n)?input(t('预计花费（¥）','予算（¥）'),'cost',n.cost,'number'):'')+
      input(t('备注','メモ'),'note',n.note),primary(t('保存','保存'),()=>{
        const title=free?val('title'):'',amount=by('cost')?+val('cost'):n.cost,m=by('duration')?+val('duration'):n.minutes;
        if(free&&!title||amount<0||m<0)return toast(t('请核对名称和数值','名称と数値を確認してください'));
        const data={note:val('note'),minutes:m,cost:amount};
        if(adding&&n.kind==='custom'){
          const id=uid();
          S.places[id]={id,zh:title,ja:title,icon:'pin',art:'city',x:null,y:null,liked:false};
          data.placeId=id;
        }else if(free)data.title=title;
        if(adding){Object.assign(n,data);relocate([n],d,index)}
        else{change(()=>Object.assign(n,data));close();render()}
      },'check'));
  }
  function timeForm(d,n,mode=n.locked?'fixed':n.timing||'flex'){
    if(booking(n)&&!n.anchor)return sheet(label(n),card(row(orderStatus(orderInfo(n)),n.time,()=>go('booking',{id:booking(n)}),'lock')+row(t('到达与离开','到着・出発'),'',()=>actualForm(d,n),'clock')));
    if(n.anchor)return dayEdit(d);
    const start=n.preferredTime||n.time||P().meta[d].start;
    sheet(label(n),group([['order',t('暂不安排时间','時刻なし')],['flex',t('灵活安排','滞在時間')],['fixed',t('固定时间','時刻固定')]].map(([key,str])=>chip(str,mode===key,()=>timeForm(d,n,key))).join(''))+
      (mode==='order'?'':mode==='fixed'?pair(input(t('开始','開始'),'start',start,'time'),input(t('结束','終了'),'end',time(mins(start)+(n.minutes||30)),'time')):input(t('停留（分钟）','滞在（分）'),'duration',n.minutes??30,'number'))+
      (mode==='flex'&&n.preferredTime?input(t('计划到达（留空自动推算）','到着予定（空欄で自動計算）'),'target',n.preferredTime,'time'):'')+
      (mode==='order'?'':input(t('提前缓冲（分钟）','事前の余裕（分）'),'buffer',n.buffer||0,'number')),
      primary(t('保存时间','時刻を保存'),()=>{
        const locked=mode==='fixed',start=locked?val('start'):'',m=locked?mins(val('end'))-mins(start):mode==='flex'?nr(val('duration')):null;
        const buffer=mode==='order'?0:+val('buffer');
        if(locked&&(!start||!val('end'))||mode!=='order'&&(m==null||m<0||buffer<0))return toast(t('请核对同日时段和分钟数','同日の時間帯と分数を確認してください'));
        const preferred=mode==='flex'&&by('target')?val('target'):'';
        change(()=>{
          Object.assign(n,{locked,time:start,timing:mode,minutes:m,buffer});
          if(preferred)n.preferredTime=preferred;
          else delete n.preferredTime;
        });
        close();render();
        if(project(d).errors.length)check(d);
      },'check'));
  }
  function actualForm(d,n){
    sheet(label(n),pair(input(t('实际到达','実際の到着'),'in',n.actualIn||n.actual||'09:41','time'),input(t('实际离开','実際の出発'),'out',n.actualOut,'time')),
      primary(t('确认到访','訪問を記録'),()=>{
        const a=val('in'),b=val('out');
        if(!a||b&&b<a)return toast(t('请核对到离时间','到着・出発時刻を確認してください'));
        P().undo=null;Object.assign(n,{actual:a,actualIn:a,actualOut:b,status:b?'visited':'arrived'});
        refresh([d]);close();render();if(project(d).errors.length)check(d);
      },'check'));
  }
  function cancellation(n){
    if(!cancelled(n)||actual(n))return '';
    return card(row(t('订单已取消','キャンセル済み'),label(n),()=>go('booking',{id:reference(n)}),'history')+
      row(t('改为自由安排','自由な予定に変更'),'',()=>{
        change(()=>{
          n.released=true;n.locked=false;n.timing='flex';
          delete n.booking;delete n.stayId;delete n.anchor;
          if(n.kind==='transport'){delete n.arrivalTime;delete n.arrivalPlaceId;delete n.kind}
        });
        close();render();
      },'clock')+danger(row(t('移出行程','旅程から外す'),'',()=>remove([n],false),'trash')));
  }
  function missingView(){return {title:t('行程','旅程'),body:note(t('此安排已移出','予定から外れています'))+btn(t('返回行程','旅程に戻る'),()=>go('plan'),'btn','list')}}
  page('node',()=>{
    P();
    const n=S.params.node?find(S.params.node):current();
    if(!n)return missingView();
    const d=locate(n.id),id=n.placeId,r=project(d).rows.find(r=>r.n.id===n.id),params={id,day:d,node:n.id},b=booking(n);
    S.day=d;
    const hours=business(id);
    return {title:label(n),actions:btn(t('编辑','編集'),()=>editForm(d,n),'link','edit'),
      body:(id?'<div class="pn-hero">'+picture(id)+btn(t('地点详情','スポット詳細'),()=>go('place',params),'pn-map-name','pin')+'</div>':'')+
      cancellation(n)+(!cancelled(n)&&r.alerts.length?btn(r.alerts.join(' · '),()=>r.missed?go('leg',{node:n.id,day:d}):check(d),'pn-alert','alert'):'')+
      section(dayLabel(d),card(
        row(r.windowLabel|| (n.locked?t('固定时间','固定時刻'):order(n)?t('仅顺序','順序のみ'):t('灵活安排','滞在時間')),time(r.start)+(n.minutes||n.arrivalTime?' – '+time(r.end):''),()=>timeForm(d,n),n.locked?'lock':'clock',n.minutes?duration(n.minutes):'')+
        (r.gap?row(t('预计抵达','到着見込み'),time(r.eta),()=>check(d),'route',r.gap>0?t('空档 ','空き ')+duration(r.gap):t('晚到 ','遅れ ')+duration(-r.gap)):'')+
        (id?row(t('营业时间','営業時間'),hours?hours.slice(0,2).join('–'):t('未知','未確認'),()=>go('place',params),'info'):'')+
        (n.note?row(t('备注','メモ'),n.note,()=>editForm(d,n),'book'):'')+
        (b?row(t('查看预订','予約を確認'),b==='jr'?['JR',orderInfo(n).legs[0].coach,orderInfo(n).legs[0].seat].filter(Boolean).join(' · '):T.bookTitle(orderInfo(n)),()=>go('booking',{id:b}),'ticket',orderStatus(orderInfo(n)))+
        (b==='jr'?row(t('出示车票','乗車券を表示'),orderInfo(n).legs[0].time+'–'+orderInfo(n).legs[0].arrive,()=>go('ticket',{id:b}),'eye'):''):'')+
        row(t('预计费用','予算'),yen(n.cost||0),()=>go('entry',b?{...params,booking:b}:params),'wallet')+
        row(t('关联消费','支出を関連付け'),'',()=>go('link',{...params,booking:b}),'file')))+
      (id?group(btn(t('导航','ナビ'),()=>go('external',{...params,mode:'now'}),'btn','locate')+btn(t('搜附近','周辺検索'),()=>go('nearby',params),'btn','search')+btn(t('地图','地図'),()=>go('map',params),'btn','map')):'')+
      card((!n.anchor?row(t('实际到达与离开','実際の到着・出発'),[n.actualIn,n.actualOut].filter(Boolean).join(' – '),()=>actualForm(d,n),'clock'):'')+
        (!fixed(n)?row(t('移动或调序','移動・並べ替え'),'',()=>movePanel([n]),'swap'):'')+
        row(t('复制到其他日期','別の日にコピー'),'',()=>movePanel([n],true),'copy')+
        (!fixed(n)||skip(n)?row(skip(n)?t('恢复安排','予定を戻す'):t('暂时跳过','スキップ'),'',()=>{change(()=>n.status=skip(n)?'planned':'skipped');render()},'refresh'):'')+
        (!fixed(n)&&!cancelled(n)?danger(row(t('移出行程','旅程から外す'),'',()=>remove([n],false),'trash')):''))+
      undoButton(),foot:primary(t('记一笔','支出を記録'),()=>go('entry',b?{...params,booking:b}:params),'wallet')};
  });
  page('leg',()=>{
    P();
    const n=S.params.node?find(S.params.node):current();
    if(!n)return missingView();
    const d=locate(n.id),r=project(d).rows.find(r=>r.n.id===n.id),a=r.prev,l=r.leg;
    if(!a||!l)return missingView();
    const params={...travelParams(d,n,a),kind:'leg',type:'leg',id:n.placeId};
    const booked=railStop(n)&&a.id==='n-sapporo'?'jr':l.bookingId;
    const linked=orderById(booked),scheduled=l.depart&&l.arrive;
    const times=scheduled?l.depart+' → '+l.arrive:a.time+' → '+n.time;
    const status=r.missed?r.alerts[0]:r.wait>0?t('等候 ','待ち ')+duration(r.wait):'';
    const ride=scheduled?card(row(l.summary||modes()[l.mode],times,null,'clock',status)):'';
    const lock=()=>go('transport',{...params,from:a.id,to:n.id,fromId:exitPlace(a),toId:n.placeId,fromLabel:a.arrivalPlaceId?T.name(a.arrivalPlaceId):label(a),toLabel:label(n)});

    return {title:t('两站之间','移動区間'),body:scenario()+section(dayLabel(d),card(row(a.arrivalPlaceId?T.name(a.arrivalPlaceId):label(a),'',()=>jump(d,a.id),'pin')+row(label(n),'',()=>jump(d,n.id),'pin')))+
      ride+(booked?card(row(T.bookTitle(linked),times,()=>go('booking',{id:booked}),'train',orderStatus(linked))+
      (S.bookingData.files.some(f=>f.order===booked&&f.visible)?row(t('出示车票','乗車券を表示'),yen(l.fare??a.cost),()=>go('ticket',{id:booked}),'ticket'):'')):
      section(t('手填路段','区間を入力'),select(t('交通方式','移動手段'),'mode',Object.entries(modes()),l.mode)+
        (scheduled?pair(input(t('发车','出発'),'depart',l.depart,'time'),input(t('到达','到着'),'arrive',l.arrive,'time')):input(t('耗时（分）','所要（分）'),'travel',l.travel??'','number'))+
        input(t('票价（¥）','運賃（¥）'),'fare',l.fare??'','number')+input(t('线路、换乘与出口','路線・乗換・出口'),'summary',n.manual?.summary||'')))+
      card(row(t('查这段','経路を検索'),'Google Maps / Yahoo!マップ',()=>go('external',{...params,mode:'route',route:true}),'route')+
        row(t('从文件导入','ファイルから取込'),'PDF',()=>go('import',{...params,source:'file'}),'file')+
        row(t('从剪贴板导入','貼り付けて取込'),'',()=>go('import',{...params,source:'paste'}),'copy')+
        (booked?'':row(t('锁定班次','便を指定'),'',lock,'train'))+
        row(t('云端办理','クラウドに依頼'),'',()=>go('cloud',params),'cloud')),
      foot:!booked?primary(t('保存路段','区間を保存'),()=>{
        const depart=scheduled?val('depart'):'',arrive=scheduled?val('arrive'):'';
        if(scheduled&&(!depart||!arrive||arrive<=depart))return toast(t('请核对当天出发与到达时刻','同日の発着時刻を確認してください'));
        const travel=scheduled?mins(arrive)-mins(depart):nr(val('travel')),fare=nr(val('fare')),mode=val('mode');
        if(travel<0||fare<0)return toast(t('耗时与票价不能为负','所要時間・運賃を確認してください'));
        const data={from:a.id,travel,fare,mode,summary:val('summary'),distance:mode===l.mode?l.distance:null};
        if(scheduled)Object.assign(data,{depart,arrive});
        change(()=>n.manual=data);back();if(project(d).errors.length)check(d);
      },'check'):''};
  });

  function dayActions(d){
    const link=(l,id,ic,params={})=>row(l,'',()=>go(id,{day:d,...params}),ic);
    const q=project(d),list=S.days[d].filter(n=>!n.anchor);
    return card(row(t('标题、起终点与出发时间','タイトル・発着地と出発時刻'),q.departure,()=>dayEdit(d),'edit')+
      row(t('检查冲突','競合を確認'),q.errors.length,()=>check(d),'alert')+
      link(t('优化顺序','順序を最適化'),'optimize','route')+link(t('从现在重排','今から組み直す'),'optimize','clock',{remaining:true})+
      link(t('制作备选方案','別プランを作る'),'alternatives','rain'))+
      card((list.length?row(t('批量选择','複数選択'),'',()=>{P().selection=[];openAt(d)},'check')+
      row(t('复制整天','この日をコピー'),'',()=>movePanel(list,true,days().find(x=>x>d)||1),'copy'):'')+
      (days().length>1?row(t('交换两天','日程を入れ替え'),'',()=>swap(d),'swap'):'')+
      link(t('行程版本','旅程の履歴'),'versions','history'))+
      card(link(t('分享当天','この日を共有'),'share','share',{days:[d],scope:'day'})+
      link(t('请 AI 检查或调整','AI に確認・調整を依頼'),'cloud','cloud',{days:[d],kind:'trip'})+
      link(t('导入资料','資料を取込'),'import','file'));
  }
  function dayMenu(d){S.day=d;sheet(dayLabel(d),dayActions(d))}
  page('day',()=>{
    const p=P(),d=S.day,q=project(d);
    return {title:dayLabel(d),body:section(p.meta[d].title||city(d),card(
      row(t('移动时间','移動時間'),duration(q.travel)+' · '+distance(q),()=>go('map',{day:d}),'route')+
      row(t('步行 / 空档','徒歩 / 空き'),duration(q.walk)+' / '+duration(q.wait),()=>check(d),'walk')+
      row(t('预计','予算'),yen(q.cost),()=>go('money'),'wallet')+
      row(t('天气与日落','天気と日没'),'',()=>go('weather',{day:d}),'sun')))+dayActions(d),foot:primary(t('查看时间线','予定を見る'),()=>openAt(d),'list')};
  });
  function dayEdit(d,opt){
    const list=opt?clone(opt.endpoints?.list||S.days[d]):S.days[d],m=opt?clone(opt.endpoints?.meta||P().meta[d]):P().meta[d];
    const initialStart=project(d,list,m).departure;
    const choices=m.choices||{start:anchorChoice(d,'start'),end:anchorChoice(d,'end')};
    const tripPlaces=new Set(Object.values(S.days).flat().map(n=>n.placeId));
    const places=Object.values(S.places).filter(x=>S.trip.sample!==false||x.liked||tripPlaces.has(x.id));
    const options=[['auto',t('跟随住宿','宿泊設定に従う')],['',t('不指定','指定なし')],...places.map(x=>[x.id,T.name(x.id)])];
    sheet(dayLabel(d),input(t('当天标题','タイトル'),'title',m.title||city(d))+
      pair(input(t('出发时间','出発時刻'),'start',initialStart,'time'),input(t('步行上限（分）','徒歩上限（分）'),'walk',m.walk,'number'))+
      ['start','end'].map((k,i)=>select(i?t('终点','到着地'):t('起点','出発地'),k+'Id',options,choices[k])).join('')+
      input(t('当天备注','メモ'),'note',m.note),primary(opt?t('预览建议','提案を確認'):t('保存当天设置','設定を保存'),()=>{
        const start=val('start'),walk=+val('walk');
        if(!start||walk<=0)return toast(t('请核对出发时间与步行上限','出発時刻と徒歩上限を確認してください'));
        const update=()=>{
          if(start!==initialStart){
            const first=list.find(n=>!skip(n));
            if(first?.preferredTime)delete first.preferredTime;
            m.start=start;
          }
          Object.assign(m,{title:val('title'),walk,note:val('note'),resume:null});
          for(const k of ['start','end']){
            const id=val(k+'Id');
            if(choices[k]===id)continue;
            if(!opt){setChoice(d,k,id);continue}
            const current=T.bookAnchors(d)[k],stay=orderById(current?.stayId);
            const source=id==='auto'?(stay?{placeId:stay.place,title:stay.title,stayId:stay.id}:null):
              id?{placeId:id,stayId:current?.stayId}:null;
            endpoint(list,k,source,d);
            m.choices??={...choices};m.choices[k]=id;
          }
        };
        if(opt){update();opt.endpoints={list,meta:m}}
        else change(update);
        close();render();
      },'check'));
  }
  function check(d){
    const q=project(d),issues=list=>card(list.map(({n,msg})=>row(label(n),msg,()=>jump(d,n.id),'alert')).join(''));
    const actions=q.rows.map(r=>r.missed?card(row(t('改选后续班次','後続便に変更'),r.leg.depart,()=>go('leg',{node:r.n.id,day:d}),'train')):cancellation(r.n)).join('');
    const late=q.rows.find(r=>r.gap<0);
    const previous=late&&q.rows.slice(0,q.rows.indexOf(late)).reverse().find(r=>!skip(r.n))?.n;
    const prev=previous&&!fixed(previous)&&!late.leg?.depart?previous:null;
    const adjust=late?.n.preferredTime?card(row(t('改为预计到达时间','到着見込みに合わせる'),time(late.eta),()=>{
      change(()=>late.n.preferredTime=time(late.eta));close();render();check(d);
    },'clock',label(late.n))):'';
    const fix=patch=>{change(()=>Object.assign(prev,patch));close();render();check(d)};
    sheet(t('检查冲突','競合の確認')+' · D'+d,(q.errors.length?issues(q.errors):card(row(t('未发现已知冲突','既知の競合なし'),'',null,'check')))+
      actions+adjust+(prev?card((prev.minutes+late.gap>=0?row(t('缩短停留','滞在を短縮'),duration(prev.minutes+late.gap),()=>fix({minutes:prev.minutes+late.gap}),'clock',label(prev)):'')+
        row(t('跳过','スキップ'),label(prev),()=>fix({status:'skipped'}),'right')):'')+
      (late?.leg?card(row(t('换交通','移動手段を変更'),label(late.n),()=>go('leg',{node:late.n.id}),'bus')):'')+
      (q.missing.length?section(t('信息待核实','要確認'),issues(q.missing)):'')+
      section(t('可用空档','空き時間'),card(q.rows.filter(r=>r.gap>0).map(r=>row(label(r.n),duration(r.gap),()=>addPanel(d,S.days[d].indexOf(r.n)),'add',time(r.eta)+' – '+time(r.start))).join('')||note('—'))),
      primary(t('优化顺序','順序を最適化'),()=>{S.day=d;go('optimize')},'route'));
  }
  // Keep commitments in place and fill the open intervals in original order.
  function replaceFree(list,incoming,can=n=>!fixed(n)){
    const out=[],left=[...incoming];let last=-1;
    for(const n of list){
      if(!can(n))out.push(n);
      else{if(left.length)out.push(left.shift());last=out.length}
    }
    if(last<0)last=out.at(-1)?.anchor==='end'?out.length-1:out.length;
    out.splice(last,0,...left);
    return out;
  }
  // A saved branch knows which side of each reservation a stop belongs to.
  // Only substitute within those intervals. Live commitments retain their order
  // and newly locked stops still divide the available positions inside each interval.
  function restoreIntervals(live,candidate,free,include){
    const boundaries=new Set(live.filter(n=>!free(n)).map(n=>n.id));
    const groups=new Map([[null,[]]]);
    let incoming=groups.get(null);
    for(const n of candidate){
      if(boundaries.has(n.id)){
        incoming=[];
        groups.set(n.id,incoming);
      }else if(include(n))incoming.push(n);
    }
    const result=[];
    let previous=null,start=0;
    live.forEach((n,i)=>{
      if(!groups.has(n.id))return;
      result.push(...replaceFree(live.slice(start,i),groups.get(previous),free),n);
      previous=n.id;start=i+1;
    });
    return result.concat(replaceFree(live.slice(start),groups.get(previous),free));
  }
  const versionName=v=>Array.isArray(v.title)?t(...v.title):v.title;
  const same=(a,b)=>JSON.stringify(a)===JSON.stringify(b);
  function compare(d,before,after,left=t('原计划','変更前'),right=t('建议','変更後')){
    const projection=s=>project(d,s.days[d]||[],s.meta[d]);
    const a=projection(before),b=projection(after);
    const lines=(q,other)=>q.rows.map(({n,start,leg,windowLabel},i)=>{
      const otherRow=other.rows[i],changed=otherRow?.n.id!==n.id||otherRow?.start!==start||otherRow?.n.minutes!==n.minutes||otherRow?.n.preferredTime!==n.preferredTime||otherRow?.n.arrivalTime!==n.arrivalTime||n.cost!==otherRow?.n.cost||!same(leg,otherRow?.leg);
      return '<div class="pn-diff-stop '+(changed?'pn-changed':'')+'">'+
        (leg?'<small>'+modeIcon(leg.mode)+E(moveText(leg))+'</small>':'')+
        '<span>'+time(start)+(fixed(n)?icon('lock',12):'')+' '+E(label(n))+'</span><small>'+E([windowLabel,n.arrivalTime?'→ '+n.arrivalTime:'',n.preferredTime&&n.preferredTime!==time(start)?t('计划 ','予定 ')+n.preferredTime:'',n.minutes?duration(n.minutes):'',n.cost?yen(n.cost):'',skip(n)?t('跳过','スキップ'):''].filter(Boolean).join(' · '))+'</small></div>';
    }).join('')||note('—');
    const half=(s,q,other,name)=>'<div class="pn-diff-col"><strong>'+E(name)+'</strong>'+note([s.meta[d]?.title,q.departure].filter(Boolean).join(' · '))+lines(q,other)+'</div>';
    const metric=(name,x,y)=>'<div class="pn-metric"><span>'+E(name)+'</span><b>'+E(x)+'</b><b>'+E(y)+'</b></div>';
    const unknown=[a,b].some(q=>q.rows.some(r=>r.leg&&r.leg.travel==null));
    return section(dayLabel(d),'<div class="pn-compare">'+pair(half(before,a,b,left),half(after,b,a,right))+
      metric(t('移动','移動'),duration(a.travel),duration(b.travel))+
      metric(t('步行','徒歩'),duration(a.walk),duration(b.walk))+
      metric(t('空档','空き'),duration(a.wait),duration(b.wait))+
      metric(t('预计','予算'),yen(a.cost),yen(b.cost))+
      metric(t('冲突 / 待查','競合 / 未確認'),a.errors.length+' / '+a.missing.length,b.errors.length+' / '+b.missing.length)+
      note((unknown?t('仅合计已知区间','確認済み区間のみ'):(a.travel>=b.travel?t('节省 ','短縮 '):t('增加 ','増加 '))+duration(Math.abs(a.travel-b.travel)))+' · '+t('费用差 ','差額 ')+yen(b.cost-a.cost))+
      [...b.errors,...b.missing].map(x=>note(label(x.n)+' · '+x.msg)).join('')+'</div>');
  }
  const impact=()=>note(t('保留真实订单、已付费用、到访和票据。取消费 ¥0。确认后更新接驳和提醒，日历需复核。','実際の予約・支払い・訪問・チケットは維持。取消料 ¥0。接続と通知を更新し、カレンダーは再確認します。'));
  function applyDraft(next,ds,reason){
    change(()=>restoreRaw(next,ds),reason);
    openAt(ds[0]);toast(t('已应用，可撤销','適用しました。元に戻せます'));
  }
  function swap(d,other=days().find(x=>x!==d&&S.days[x].some(n=>!fixed(n)))||days().find(x=>x!==d)){
    const old=snapshot(),next=clone(old);
    for(const [a,b] of [[d,other],[other,d]])next.days[a]=replaceFree(old.days[a],old.days[b].filter(n=>!fixed(n)));
    const title=t('交换两天','日程を入れ替え');
    sheet(title,select(t('与哪天交换','入れ替える日'),'swap',days().filter(x=>x!==d).map(x=>[x,dayLabel(x)]),other)+
      note(t('仅交换自由安排。请核实天气和营业日。','自由な予定のみ移動します。天気と営業日をご確認ください。'))+
      compare(d,old,next)+compare(other,old,next)+impact(),
      primary(t('确认交换','入れ替えを確定'),()=>applyDraft(next,[d,other],['交换前','入れ替え前']),'swap'));
    by('swap').onchange=()=>swap(d,+val('swap'));
  }
  function optimise(d,opt){
    const old=snapshot(),next=clone(old);
    if(opt.endpoints){
      next.days[d]=clone(opt.endpoints.list);
      next.meta[d]={...next.meta[d],...clone(opt.endpoints.meta)};
    }
    const meta=next.meta[d],list=next.days[d],remaining=opt.scope==='now';
    const first=list.findIndex(n=>n.id===old.days[d][opt.index]?.id);
    const startIndex=Math.max(0,first);
    const can=n=>!fixed(n)&&!skip(n)&&!opt.locks.includes(n.id)&&inWindow(n,opt.scope)&&(!remaining||list.indexOf(n)>=startIndex);
    if(remaining){
      meta.resume=list[startIndex]?.id;meta.now=opt.now;
      if(opt.tomorrow.length&&next.days[d+1]){
        const target=next.days[d+1];
        target.splice(target.length-(target.at(-1)?.anchor==='end'?1:0),0,...list.filter(n=>opt.tomorrow.includes(n.id)&&can(n)));
        next.days[d]=list.filter(n=>!next.days[d+1].includes(n));
        meta.resume=next.days[d].find(n=>list.indexOf(n)>=startIndex)?.id;
      }
    }
    let best=next.days[d];
    const candidates=best.filter(n=>can(n)&&n.placeId);
    const rank=xs=>{
      const q=project(d,xs,remaining?{...meta,resume:xs[startIndex]?.id}:meta);
      return q.missing.length*10000+q.errors.length*1000+q.travel+q.walk*(opt.walk?3:1)+q.cost/200;
    };
    let score=rank(best);
    for(let i=0;i<candidates.length;i++)for(let j=i+1;j<candidates.length;j++){
      const trial=best.slice(),a=trial.indexOf(candidates[i]),b=trial.indexOf(candidates[j]);
      if(trial.slice(Math.min(a,b),Math.max(a,b)+1).some(n=>!can(n)||!n.placeId))continue;
      [trial[a],trial[b]]=[trial[b],trial[a]];
      const s=rank(trial);
      if(s<score){score=s;best=trial}
    }
    next.days[d]=best;
    if(remaining)meta.resume=best[startIndex]?.id;
    // In the Otaru fixture, an independent taxi option is available from the station.
    const c=best.find(n=>n.placeId==='canal'&&can(n));
    const a=best[best.indexOf(c)-1];
    if(opt.walk&&exitPlace(a)==='otaru'&&!c.manual&&!['offline','quota','error','loading'].includes(S.scenario))c.manual={from:a.id,travel:5,mode:'taxi',distance:1100,fare:850};
    if(opt.shorten){
      const q=project(d,best,meta);
      for(const r of q.rows.filter(r=>r.gap<0)){
        const before=q.rows.slice(0,q.rows.indexOf(r)).reverse().find(x=>!skip(x.n));
        if(before&&can(before.n)&&before.n.minutes>10&&!r.leg?.depart)before.n.minutes=Math.max(10,before.n.minutes+r.gap);
      }
    }
    return {old,next,ds:remaining&&opt.tomorrow.length?[d,d+1]:[d]};
  }
  page('optimize',()=>{
    P();
    const d=S.day,list=S.days[d],o=S.params.pnOpt||={scope:S.params.remaining?'now':'day',now:'10:30',index:Math.max(0,list.findIndex(n=>!fixed(n)&&!skip(n))),locks:[],walk:true,shorten:false,tomorrow:[]};
    const title=t('优化顺序','順序を最適化');
    const edit=patch=>{Object.assign(o,patch);render()};
    if(!list.length)return {title,body:btn(t('先添加安排','予定を追加'),()=>addPanel(d,0),'btn','add')};
    const remaining=o.scope==='now';
    const {old,next,ds}=optimise(d,o);
    const q=project(d,next.days[d],next.meta[d]);
    const changed=ds.some(k=>!same(old.days[k],next.days[k])||!same(old.meta[k],next.meta[k]));
    const config=group([['day',t('整天','終日')],['am',t('上午','午前')],['pm',t('下午','午後')],['now',t('从现在','今から')]].map(([k,l])=>chip(l,o.scope===k,()=>edit({scope:k,tomorrow:[]}))).join(''))+
      (remaining?pair(input(t('当地时间','現地時刻'),'now',o.now,'time'),select(t('下一站','次の予定'),'next',list.flatMap((n,i)=>actual(n)||skip(n)?[]:[[i,label(n)]]),o.index)):'')+
      group(chip(t('少走路','徒歩を減らす'),o.walk,()=>edit({walk:!o.walk}))+chip(t('允许缩短停留','滞在短縮可'),o.shorten,()=>edit({shorten:!o.shorten})))+
      section(t('锁定项目','固定する予定'),group(list.map(n=>fixed(n)?'<span class="pn-lock">'+icon('lock',14)+E(label(n))+'</span>':chip(label(n),o.locks.includes(n.id),()=>edit({locks:toggle(o.locks,n.id)}))).join('')),btn(t('起终点','発着地'),()=>dayEdit(d,o),'link','pin'));
    const tomorrow=remaining&&days().includes(d+1)?section(t('可挪到明天','翌日に移せる予定'),group(list.filter((n,i)=>!fixed(n)&&i>=o.index&&!o.locks.includes(n.id)).map(n=>chip(label(n),o.tomorrow.includes(n.id),()=>edit({tomorrow:toggle(o.tomorrow,n.id)}))).join(''))):'';
    const last=next.days[d].filter(n=>!skip(n)&&n.placeId).at(-1),ret=last?.placeId==='hotel'?0:paths[last?.placeId+'/hotel']?.[0];
    const now=remaining?card(row(t('能按时抵达','間に合う予定'),q.rows.filter(r=>r.eta!=null&&!(r.gap<0)&&list.indexOf(find(r.n.id))>=o.index).map(r=>label(r.n)).join('、')||'—',null,'check')+
      row(t('赶不上','間に合わない予定'),q.rows.filter(r=>r.gap<0).map(r=>label(r.n)).join('、')||'—',null,'alert')+
      row(t('预计回酒店','ホテル到着見込み'),ret!=null&&q.finish!=null?time(q.finish+ret):t('待查','未確認'),null,'hotel')):'';
    return {title,body:scenario()+config+tomorrow+now+ds.map(k=>compare(k,old,next)).join('')+impact()+
      (!changed?note(t('当前条件下保留原方案。','現在の条件では元の案を維持します。')):''),
      foot:changed?primary(t('应用建议','提案を適用'),()=>applyDraft(next,ds,['优化前','最適化前']),'check'):primary(t('返回行程','旅程に戻る'),()=>openAt(d),'list'),
      mount(){if(remaining){by('now').onchange=()=>edit({now:val('now')||o.now});by('next').onchange=()=>edit({index:+val('next'),tomorrow:[]})}}};
  });

  function branch(title,snap,ds,scope='full'){
    const alt={id:uid(),title,snap:clone(snap),ds:[...ds],scope};
    P().alts.unshift(alt);return alt;
  }
  T.planAlternative=(title,ds,plan)=>{P();const snap=snapshot();Object.assign(snap.days,clone(plan));return branch(title,snap,ds)};
  function saveSelection(list){
    const ds=[...new Set(list.map(n=>locate(n.id)))],snap=snapshot();
    for(const d of ds)snap.days[d]=snap.days[d].filter(n=>fixed(n)||list.some(x=>x.id===n.id));
    nameBranch(snap,ds);
  }
  function nameBranch(snap,ds,scope='full'){
    sheet(t('保存备选','別プランの保存'),input(t('方案名称','プラン名'),'alt',t('我的方案 ','マイプラン ')+(P().alts.length+1))+note(ds.map(d=>'D'+d).join(' · ')),primary(t('保存备选','保存'),()=>{
      const name=val('alt');if(!name)return by('alt').focus();
      const a=branch(name,snap,ds,scope);P().selection=null;go('alternatives',{alt:a.id});
    },'check'));
  }
  function inWindow(n,scope){
    return scope==='am'?n.time&&n.time<'12:00':scope==='pm'?n.time&&n.time>='12:00':true;
  }
  function weatherDraft(old,ds,scope,kind){
    const draft=clone(old);
    for(const d of ds){
      const list=draft.days[d],can=n=>!fixed(n)&&inWindow(n,scope);
      const free=list.filter(can);
      const indoors={canal:'glass',valley:'onsen',park:'tower',mountain:'bay'};
      const n=S.trip.sample!==false&&free.find(n=>Object.hasOwn(indoors,n.placeId));
      if(kind==='rain'&&n){
        const id=indoors[n.placeId];
        list[list.indexOf(n)]={id:'rain-'+n.id,placeId:id,travel:null,mode:'walk',minutes:45,cost:1200,status:'planned',time:n.time,locked:false};
      }
      if(kind==='slow'&&free.length){
        free[0].minutes=(free[0].minutes||0)+30;
        if(free.length>1)list.splice(list.indexOf(free.at(-1)),1);
      }
    }
    return draft;
  }
  function applyAlt(a,current,next){
    const p=P();
    const active=p.alts.filter(x=>x.active&&x.ds.some(d=>a.ds.includes(d)));
    const commit=()=>{
      for(const x of active)x.active=false;
      const scope=a.ds.map(x=>'D'+x).join('/');
      branch(a.id==='rain'?['晴天 · '+scope,'晴れの日 · '+scope]:['切换前 · '+scope,'切り替え前 · '+scope],current,a.ds);
      const selected=p.alts.find(x=>x.id===a.id)||branch(a.title,next,a.ds,a.scope);
      selected.active=true;
      applyDraft(next,a.ds,['切换方案前','プラン切り替え前']);
      p.undo.alts={selected,active};
    };
    ask(t('切换方案','プラン切り替え'),(active.length?t('将停用并保留 ','解除して保存 ')+active.map(versionName).join('、')+'。':'')+
      t('替换所选时段的自由安排，原方案将存为备选。订单和实际消费不变。','選択範囲の自由な予定を入れ替え、元の案を保存します。予約と支払いは変わりません。'),t('确认切换','切り替える'),commit);
  }
  page('alternatives',()=>{
    const p=P(),ui=S.params;
    if(ui.day&&days().includes(+ui.day))S.day=+ui.day;
    const d=S.day,old=snapshot();
    const ds=ui.pnDays||[d],scope=ui.pnScope||'full',kind=ui.alt||'rain';
    const options=[{id:'rain',title:['雨天 · 室内','雨の日・屋内']},{id:'slow',title:['悠闲半日','のんびり半日']},...p.alts];
    const a=options.find(x=>x.id===kind)||options[0],saved=!!a.snap;
    const dates=saved?a.ds:ds,window=saved?a.scope:scope;
    const next=clone(old),source=saved?a.snap:weatherDraft(old,dates,window,a.id);
    const fixedIds=new Set(Object.values(old.days).flat().filter(n=>fixed(n)||!inWindow(n,window)).map(n=>n.id));
    const outside=new Set(days().filter(k=>!dates.includes(k)).flatMap(k=>old.days[k].map(n=>n.id)));
    for(const k of dates){
      const free=n=>!fixed(n)&&inWindow(n,window);
      const candidate=source.days[k]||[];
      const include=n=>(free(n)||n.locked&&!booking(n)&&!actual(n)&&!find(n.id)&&inWindow(n,window))&&!fixedIds.has(n.id)&&!outside.has(n.id);
      next.days[k]=restoreIntervals(old.days[k]||[],candidate,free,include).map(n=>{
        // A transport alternative may end at a locked appointment. Only its approach changes.
        const incoming=candidate.find(x=>x.id===n.id);
        if(fixed(n)&&!actual(n)&&!n.manual?.bookingId&&inWindow(n,window)&&incoming?.manual&&!railStop(n))return {...n,manual:incoming.manual};
        return n;
      });
    }
    const edit=patch=>{Object.assign(ui,patch);render()};
    const tabs=group(options.map(x=>chip((x.active?'✓ ':'')+versionName(x),x===a,()=>edit({alt:x.id}))).join(''));
    const range=saved?note(dates.map(x=>'D'+x).join(' · ')):group(chip(t('全程','全日程'),ds.length===days().length,()=>edit({pnDays:days()}))+days().map(k=>chip('D'+k,ds.includes(k),()=>{const v=toggle(ds,k).sort((a,b)=>a-b);edit({pnDays:v.length?v:[k]})})).join(''))+
      group([['full',t('整天','終日')],['am',t('上午','午前')],['pm',t('下午','午後')]].map(([v,l])=>chip(l,scope===v,()=>edit({pnScope:v}))).join(''));
    const changed=dates.some(k=>!same(old.days[k],next.days[k]));
    const stale=source.start!==old.start||dates.some(k=>!days().includes(k));
    return {title:t('备选方案','別プラン'),actions:btn(t('存当前','現状を保存'),()=>nameBranch(old,dates,window),'link','add'),
      body:'<div class="pn-alt">'+picture(S.trip.sample===false?'bag':a.id==='rain'?'city':'canal')+'<b>'+E(versionName(a))+'</b></div>'+tabs+range+
      (stale?note(t('活动已改期，需核对日期。','旅行日程が変わりました。日付を確認してください。')):'')+
      dates.map(k=>compare(k,old,next,t('当前','現在'),versionName(a))).join('')+impact()+
      (!changed?note(t('这段时间没有可替换的安排。','この範囲では変更がありません。')):'')+
      card((S.trip.sample===false?'':row(t('比较酒店','宿を比較'),'',()=>compareProducts('stay'),'hotel')+row(t('比较航班','航空便を比較'),'',()=>compareProducts('flight'),'plane'))+row(t('比较路线','経路を比較'),'',()=>go('optimize'),'route')),
      foot:group(btn(t('另存备选','別名で保存'),()=>nameBranch(next,dates,window),'btn','copy')+(changed&&!stale?action(t('切换方案','切り替え'),()=>applyAlt({...a,ds:dates,scope:window},old,next),'check'):''))};
  });
  function compareProducts(kind){
    const hotel=kind==='stay';
    const cols=hotel?[[T.name('hotel'),'¥45,000','15:00 – 11:00',t('步行 8 分','徒歩 8 分'),t('可寄存','荷物預かり可'),'¥9,000'],[t('札幌站前旅馆','札幌駅前ホテル'),'¥48,000','14:00 – 10:00',t('步行 3 分','徒歩 3 分'),t('不可寄存','預かり不可'),'¥0']]:
      [['SR 051','¥30,000','07:40 – 09:15','JR · 60 min','20 kg','¥8,000'],['SK 103','¥28,000','10:00 – 11:40','Bus · 75 min','15 kg',t('不可退','返金不可')]];
    sheet(hotel?t('比较酒店','宿を比較'):t('比较航班','航空便を比較'),
      [t('方案','候補'),t('总价','合計'),t('时段','時間帯'),t('接驳','接続'),t('行李','荷物'),t('取消费','取消料')].map((s,i)=>'<div class="pn-metric"><span>'+s+'</span><b>'+E(cols[0][i])+'</b><b>'+E(cols[1][i])+'</b></div>').join('')+
      note(t('右侧为候选报价，现有订单不变。','右側は候補の見積もりです。現在の予約は維持します。')),
      primary(t('查看现有订单','現在の予約を確認'),()=>go('booking',{id:hotel?'hotel':'flight'}),'ticket'));
  }
  function restorePreview(v,ds,pull=false){
    const old=snapshot(),next=clone(old),refs=[],affected=new Set(ds);
    const keep=new Set(Object.values(old.days).flat().filter(n=>fixed(n)&&(!n.locked||actual(n)||booking(n)||n.anchor)).map(n=>n.id));
    for(const d of ds){
      const incoming=[];
      for(const n of v.snap.days[d]||[]){
        if(keep.has(n.id)||n.anchor)continue;
        const other=locate(n.id);
        if(other&&!ds.includes(other)){
          refs.push('D'+other+' → D'+d+' · '+label(n));
          if(!pull)continue;
          next.days[other]=next.days[other].filter(x=>x.id!==n.id);affected.add(other);
        }
        const x=clone(n);
        if(reference(x)||actual(x)){delete x.frozenStay;delete x.booking;delete x.stayId;delete x.actualIn;delete x.actualOut;delete x.actual;x.status='planned';x.id='candidate-'+x.id;x.locked=false}
        const active=find(n.id)?.manual;
        if(active?.bookingId)x.manual=clone(active);
        else if(x.manual?.bookingId)delete x.manual;
        incoming.push(x);
      }
      const pins=old.days[d].filter(n=>keep.has(n.id));
      for(const pin of pins){
        const i=(v.snap.days[d]||[]).findIndex(n=>n.id===pin.id);
        const target=i<0?old.days[d].indexOf(pin):i;
        incoming.splice(Math.min(target,incoming.length),0,pin);
      }
      next.days[d]=incoming;
      next.meta[d]=v.snap.meta[d]||old.meta[d];
    }
    const dates=[...affected];
    const title=t('恢复前核对','復元内容を確認');
    sheet(title,note(versionName(v))+(old.start!==v.snap.start?note(v.snap.start+' → '+old.start+' · '+t('按 Day 序号映射','日数で対応付け')):'')+
      (refs.length?section(t('跨日影响','他の日への影響'),refs.map(note).join('')+group(chip(t('保留在原处','現在のまま'),!pull,()=>restorePreview(v,ds,false))+chip(t('移回','元の日へ戻す'),pull,()=>restorePreview(v,ds,true)))):'')+
      dates.map(d=>compare(d,old,next,t('当前','現在'),t('恢复后','復元後'))).join('')+impact()+
      note(t('仅替换计划，先自动保存当前版本。退款、分摊、预留与有效票据均不变。','旅程のみを入れ替え、現状を自動保存します。返金・精算・取り置き・有効なチケットは変わりません。')),
      primary(t('确认恢复','復元を確定'),()=>applyDraft(next,dates,['恢复前','復元前']),'history'));
  }
  page('versions',()=>{
    const p=P(),ui=S.params,all=[{id:'current',title:['当前行程','現在の旅程'],snap:snapshot()},...p.versions];
    const v=all.find(x=>x.id===ui.pnVersion)||all[1],other=all.find(x=>x.id===ui.pnAgainst&&x!==v)||all.find(x=>x!==v);
    const edit=patch=>{Object.assign(ui,patch);render()};
    const save=()=>sheet(t('命名版本','名前を付けて保存'),input(t('版本名称','版の名前'),'name',''),primary(t('保存版本','保存'),()=>{
      const str=val('name');if(!str)return by('name').focus();
      const f=record(str,snapshot());close();edit({pnVersion:f.id,pnAgainst:'current'});
    },'check'));
    const rows=all.map(x=>row(versionName(x),x.at||'',()=>edit({pnVersion:x.id}),x===v?'check':'history',x.snap.start+(x.id===p.baseline?' · '+t('出发对照','出発時の基準'):''))).join('');
    const ds=ui.pnAll?days():[ui.pnDay||S.day];
    const target=v.id==='current'?other:v;
    return {title:t('行程版本','旅程の履歴'),actions:btn(t('保存版本','版を保存'),save,'link','add'),
      body:card(rows)+section(t('版本对照','履歴を比較'),select(t('对照版本','比較対象'),'against',all.filter(x=>x!==v).map(x=>[x.id,versionName(x)]),other.id)+
        group(chip(t('全程','全日程'),ui.pnAll,()=>edit({pnAll:true}))+days().map(k=>chip('D'+k,!ui.pnAll&&ds[0]===k,()=>edit({pnDay:k,pnAll:false}))).join('')))+
        ds.map(k=>compare(k,other.snap,v.snap,versionName(other),versionName(v))).join('')+
        card(row(t('另存为备选','別プランとして保存'),versionName(target),()=>nameBranch(target.snap,ds),'layers')+
        row(t('导出版本','この版を書き出す'),'.yohaku-trip',()=>go('package',{version:target.id,days:ds,state:{assets:[],fields:['title','coord'],versions:[all.indexOf(target)],options:all.map(x=>({label:versionName(x),days:x.snap.days}))}}),'download')),
      foot:primary(t('恢复','復元')+' · '+versionName(target)+' / '+(ui.pnAll?t('全程','全日程'):'D'+ds[0]),()=>restorePreview(target,ds),'history'),
      mount(){by('against').onchange=()=>edit({pnAgainst:val('against')})}};
  });
})();

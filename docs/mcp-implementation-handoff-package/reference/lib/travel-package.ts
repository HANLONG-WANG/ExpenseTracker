// The MCP editor and direct binary submissions share this identity-based comparison.
type Row=Record<string,any>;
function ensure(ok:unknown,why:string):asserts ok{if(!ok)throw new Error(why);}
const map=(rows:Row[])=>{
 const values=new Map(rows.map(row=>[row.id,row]));
 ensure(values.size===rows.length&&rows.every(row=>typeof row.id==='string'&&/^[^/\u0000-\u001f]{1,240}$/.test(row.id)),'重复或无效身份');
 return values;
};
const pair=(a:string,b:string)=>a+'/'+b;
function adjacent(plan:Row){
 const pairs=new Map<string,[Row,Row]>();
 for(const day of plan.days){
  const list=plan.nodes.filter((n:Row)=>n.date===day.date&&!n.skipped&&(n.place!==null||!['FREE','NOTE','BUFFER','BAG'].includes(n.kind)));
  for(let i=1;i<list.length;i++)pairs.set(pair(list[i-1].id,list[i].id),[list[i-1],list[i]]);
 }
 return pairs;
}
function live(m:Row,pairs:ReturnType<typeof adjacent>){
 const stops=pairs.get(pair(m.from,m.to));
 return stops&&m.origin===(stops[0].exitPlace??stops[0].place)&&m.destination===stops[1].place&&(!m.date||m.date===stops[0].date);
}
function node(id:string){
 return {id,area:'',beforeMove:true,buffer:0,business:null,closed:'',closes:'',date:'',deadline:null,earliest:null,end:null,exitPlace:null,
  kind:'STOP',lastEntry:'',locked:false,minutes:null,mode:'ORDER',note:'',opens:'',order:null,photos:[],place:null,revision:null,segment:null,
  side:null,skipped:false,start:null,time:null,title:'',zone:null};
}
const modes=['WALK','TRANSIT','BICYCLE','BIKE','CAR','FLIGHT','SHINKANSEN','EXPRESS','TRAIN','BUS','NIGHT','METRO','TRAM','LOCAL','RENTAL','DRIVE','SHIP','TAXI'];
const publicKeys=['time','title','date','minutes','place','revision'];
const clocks=/^([01]\d|2[0-3]):[0-5]\d$/;
function estimate(id:string,target:string,title:string,unit:Row,people:string[]){
 ensure(Number.isSafeInteger(unit.minor)&&unit.minor>=0&&['JPY','CNY','USD','THB','SGD','IDR','MYR','PHP','VND'].includes(unit.currency),'请核对金额和币种');
 const shares=Object.fromEntries(people.map((uid,i)=>[uid,Math.floor(unit.minor/people.length)+(i<unit.minor%people.length?1:0)]));
 return {id,target,title,quote:{unit,count:1,perPerson:false,rate:null,mode:'UNKNOWN',id:id+':quote',createdAt:0,
  portions:[{kind:'ESTIMATE',minor:unit.minor,payer:people[0],shares,due:null,declared:0,paidDate:null,id:id+':portion'}]},
  category:null,categoryName:'',committed:false,related:[],dates:[],cancelled:false};
}
export function patchTrip(plan:Row,header:Row,changes:Row[]){
 ensure(changes.length>0&&changes.length<=500,'变更数必须在 1 到 500 之间');
 for(const entry of changes){
  const {uid,op='edit',before,...patch}=entry;
  ensure(typeof uid==='string'&&/^[\w:-]{1,180}$/.test(uid),'无效的项目编号');
  if(op==='route'||op==='estimate')continue;
  const old=plan.nodes.find((n:Row)=>n.id===uid);
  ensure(op==='add'?!old:old,'找不到站点或新增编号重复');
  ensure(['edit','add','remove'].includes(op)&&Object.keys(patch).every(k=>publicKeys.includes(k)),'不支持的站点修改');
  const n={...(old??node(uid)),...patch};
  if(op==='remove'){
   plan.nodes=plan.nodes.filter((v:Row)=>v.id!==uid);
   plan.costs=plan.costs.filter((c:Row)=>c.target!==uid);
   continue;
  }
  if(old&&before===undefined&&old.time===n.time&&old.date===n.date){Object.assign(old,n);continue;}
  plan.nodes=plan.nodes.filter((v:Row)=>v.id!==uid);
  let index=before?plan.nodes.findIndex((v:Row)=>v.id===before&&v.date===n.date):
   plan.nodes.findIndex((v:Row)=>v.date>n.date||v.date===n.date&&(v.side==='END'||before===undefined&&n.time&&v.time&&v.time>n.time&&v.side!=='START'));
  ensure(!before||index>=0,'目标站点不存在或日期不一致');
  plan.nodes.splice(index<0?plan.nodes.length:index,0,n);
 }
 const pairs=adjacent(plan);
 for(const m of plan.moves)if(m.active&&!live(m,pairs))m.active=false;
 for(const v of changes){
  if(v.op!=='route'&&v.op!=='estimate')continue;
  const {uid,from,to,mode,minutes,price,title}=v;
  if(v.op==='route'){
   const endpoints=pairs.get(pair(from,to));ensure(endpoints,'请先核对相邻站点');
   const [a,b]=endpoints;
   plan.moves=plan.moves.filter((m:Row)=>m.id!==uid);
   plan.moves.push({id:uid,from,to,mode,minutes,meters:null,walk:null,wait:0,buffer:0,summary:title??'',departure:null,arrival:null,
    order:null,origin:a.exitPlace??a.place,destination:b.place,date:a.date,active:true,fares:price?{CASH:price}:{},selected:price?'CASH':null,transit:[]});
  }
  const old=plan.costs.find((c:Row)=>c.target===uid);
  plan.costs=plan.costs.filter((c:Row)=>c.target!==uid);
  if(price)plan.costs.push(estimate(old?.id??uid+':estimate',uid,title||'交通',price,header.members));
 }
}

export function comparePlan(p:Row,q:Row,header:Row,target:Row,same:(a:any,b:any)=>boolean){
 const old=map(p.nodes),now=map(q.nodes),routes=map(q.moves),prior=map(p.moves),prices=map(q.costs),previous=map(p.costs);
 const allowed=new Set<string>(target.nodes.filter((n:Row)=>!n.locked).map((n:Row)=>n.uid));
 const changed=new Set<string>(),removed=new Set<string>();
 ensure(same({...p,nodes:q.nodes,moves:q.moves,costs:q.costs},q),'超出授权范围');
 for(const [id,n] of old)if(!now.has(id)){
  ensure(allowed.has(id)&&!n.order&&!n.locked&&!n.photos.length&&target.days.includes(n.date),'禁止删除未授权、锁定或关联附件的站点');
  removed.add(id);
 }
 for(const [id,n] of now){
  const v=old.get(id);
  if(v&&same(v,n))continue;
  if(!v)allowed.add(id);
  ensure(allowed.has(id)&&target.days.includes(n.date)&&(!v||target.days.includes(v.date)&&!v.order&&!v.locked&&v.mode!=='FIXED')&&!n.start,'站点或日期越权');
  ensure(typeof n.title==='string'&&n.title.trim()&&(n.time===null||clocks.test(n.time))&&(n.minutes===null||Number.isInteger(n.minutes)&&n.minutes>=0),'站点字段无效');
  ensure(same({...v??node(id),...Object.fromEntries(publicKeys.map(k=>[k,n[k]]))},n),'私人字段被修改');
  ensure((v?.revision===n.revision||!v?.photos.length)&&((n.place===null&&n.revision===null)||header.places.some((r:Row)=>r.uid===n.place&&r.version===n.revision&&(r.version===v?.revision||r.fields.some((f:Row)=>f.path==='name')))),'地点或版本未授权');
  changed.add(id);
 }
 const fixed=(plan:Row)=>plan.nodes.filter((n:Row)=>!allowed.has(n.id)).map((n:Row)=>n.id);
 ensure(same(fixed(p),fixed(q)),'未授权站点次序不可变');
 for(const date of target.days){
  const shared=p.nodes.filter((n:Row)=>n.date===date&&now.get(n.id)?.date===date).map((n:Row)=>n.id);
  const next=q.nodes.filter((n:Row)=>n.date===date&&shared.includes(n.id));
  shared.forEach((id:string,i:number)=>{if(id!==next[i].id&&allowed.has(id))changed.add(id);});
 }
 const pairs=adjacent(q),seen=new Set(),priced=new Set(allowed),updated=new Set<string>();
 for(const id of prior.keys())ensure(routes.has(id),'旧路段需保留为待补');
 for(const [id,m] of routes){
  const before=prior.get(id),match=live(m,pairs),key=pair(m.from,m.to);
  if(m.active){ensure(match&&!seen.has(key),'路段不相邻或重复');seen.add(key);}
  if(m.active&&!m.order&&allowed.has(m.from)&&allowed.has(m.to))priced.add(id);
  if(before&&same(m,before))continue;
  const detached=before&&!match&&before.active&&same({...before,active:false},m)&&(allowed.has(m.from)||allowed.has(m.to));
  ensure(!m.order&&(detached||match&&m.active&&target.days.includes(m.date)&&allowed.has(m.from)&&allowed.has(m.to)&&
    (!before||before.from===m.from&&before.to===m.to)&&!m.transit.length&&!m.departure&&!m.arrival&&Number.isInteger(m.minutes)&&m.minutes>=0&&modes.includes(m.mode)&&
    m.meters===null&&m.walk===null&&m.wait===0&&m.buffer===0&&(m.selected===null&&same(m.fares,{})||m.selected==='CASH'&&same(Object.keys(m.fares),['CASH']))),'路段越权');
  if(!detached)updated.add(id);
  changed.add(id);
 }
 for(const [id,c] of previous)if(!prices.has(id)){
  ensure(!c.committed&&priced.has(c.target),'费用不可移除');
  removed.add(id);
 }
 for(const [id,c] of prices){
  const before=previous.get(id);
  if(before&&same(c,before))continue;
  ensure(priced.has(c.target)&&(!before||!before.committed&&before.target===c.target)&&
   same(c,estimate(id,c.target,c.title,c.quote.unit,header.members)),'估价超出范围或含实际付款');
  changed.add(id);
 }
 for(const id of updated){
  const m=routes.get(id)!;
  ensure(same(q.costs.find((c:Row)=>c.target===id)?.quote.unit??null,m.fares[m.selected]??null),'新路段与估价不一致');
 }
 ensure(changed.size+removed.size,'没有可交付的变更');
 return {changed:[...changed].sort(),removed:[...removed].sort()};
}

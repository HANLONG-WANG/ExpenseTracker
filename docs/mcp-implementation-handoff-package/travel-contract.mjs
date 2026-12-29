import assert from 'node:assert/strict';
import {readFileSync,writeFileSync,readdirSync} from 'node:fs';

export async function travelContract({test,svc,protocol,sha,objects,tool,value,api,zip}){
 const profile=protocol.travelProfile;
 assert.equal(profile.noCharge,false);
 const base='../fixtures/travel/';
 const get=(folder,name)=>readFileSync(name.endsWith('.md')?'lib/formats/'+name:base+folder+'/'+name);
 async function setup(folder,root=null){
  const load=name=>root?readFileSync(root+'/'+folder+'/'+name):get(folder,name);
  const request=JSON.parse(load('request.json'));
  const ctx=JSON.parse(load('yohaku-travel-context-v1.json'));
  const owner='fixture-travel';
  const call=async(path,body,headers={})=>{
   const res=await api[body?"POST":"GET"](new Request('https://desk.example/api/v1/'+path,{method:body?'POST':'GET',
    headers:{'oai-authenticated-user-id':owner,...headers},body:body instanceof Uint8Array?body:body?JSON.stringify(body):undefined,duplex:'half'}));
   const data=await res.json();assert.equal(res.status,200,JSON.stringify(data));return data;
  };
  const t=await call('tasks',request,{'Idempotency-Key':root?'scope-'+folder:folder});
  const url='tasks/'+t.id;
  const upload=async(name,bytes,mime)=>{
   const headers={'content-length':String(bytes.length),'content-type':mime,'x-content-sha256':await sha(bytes)};
   return call(url+'/files?name='+encodeURIComponent(name),bytes,headers);
  };
  const files=root?readdirSync(root+'/'+folder).filter(f=>f!=='request.json'):readdirSync(base+folder).filter(f=>f!=='request.json').concat('yohaku-command-protocol-v1.md');
  for(const name of files){
   const mime=ctx.sources.find(s=>s.name===name)?.mime??(name.endsWith('.md')?'text/markdown':'application/json');
   const bytes=load(name);
   await upload(name,bytes,mime);
   if(name==='yohaku-command-protocol-v1.md')assert((await upload(name,bytes,mime)).duplicate);
  }
  const manifest=async (submissionId,previousSubmissionId=null)=>{
   const task=await call(url);
   return {submissionId,previousSubmissionId,expectedInputRevision:task.inputRevision,expectedFiles:task.files.filter(f=>f.role==='input').map(f=>({fileId:f.id,name:f.name,bytes:f.size,sha256:f.sha256,role:'input'})).sort((a,b)=>a.fileId.localeCompare(b.fileId))};
  };
  const body=await manifest(ctx.submissionId);
  assert.equal(body.expectedInputRevision,files.length);
  await assert.rejects(svc.sealTravel(owner,await svc.task(owner,t.id),{...body,expectedFiles:body.expectedFiles.slice(1)}));
  const submitted=await call(url+'/submit',body);
  const seal=submitted.travelSeal;
  assert.deepEqual((await call(url+'/submit',body)).travelSeal,seal);
  const {inputSetHash,...rest}=seal;
  assert.equal(inputSetHash,await sha(Buffer.from(protocol.travelCanonical(rest))));
  await call(url+'/status',{status:'analyzing'});
  const answer={format:'yohaku.travel-result',version:1,mode:ctx.mode,submissionId:seal.submissionId,taskId:t.id,inputRevision:seal.inputRevision,inputSetHash,book_id:ctx.book_id,tripUuid:ctx.trip?.tripUuid??null,baseRootHash:ctx.baseRootHash,catalog_digest:ctx.catalogDigest,context_digest:ctx.contextDigest,plan_id:crypto.randomUUID(),summary:'運河',questions:[],issues:[],evidence:[],objects:[],artifacts:[],plan:null};
  return {owner,ctx,answer,call,url,upload,manifest,seal,task:()=>svc.task(owner,t.id)};
 }
 try{
  profile.noCharge=true;
  await test('Selected Android inputs sealed without additional writable nodes or orders',async()=>{
   const scopes=process.env.TRAVEL_SCOPE_INPUT?['day','pair','order','saved','answer','library','google','package','historical']:['library'];
   for(const folder of scopes){
    const {ctx,seal,answer,call,url}=await setup(folder,process.env.TRAVEL_SCOPE_INPUT);
    assert.equal(seal.submissionId,ctx.submissionId);
    if(folder==='library'){
     assert.equal(ctx.trip,null);
     assert.equal(ctx.sources[0].purpose,'PLACE_SELECTION');
     assert.deepEqual(ctx.allowedActions,['place.save']);
     const source=ctx.sources[0],file=seal.files.find(f=>f.name===source.name);
     const evidence=[{evidenceId:'a',sourceUid:source.sourceUid,fileId:file.fileId,sha256:file.sha256,locator:'line 1',origin:'SOURCE'}];
     const plan={format:'yohaku.command-plan',version:1,plan_id:answer.plan_id,book_id:answer.book_id,catalog_digest:ctx.catalogDigest,
      context_digest:ctx.contextDigest,message:'確認',questions:[],steps:[{id:'p',command:'place.save',command_version:1,input:{name:'店'},depends_on:[]}]};
     const result=await call(url+'/results',{content:JSON.stringify({...answer,plan,evidence}),summary:'確認',inputRevision:seal.inputRevision});
     assert(result.results[0].validation.errors.includes('证据不在本次授权的输入内'));
     continue;
    }
    assert.equal(ctx.trip.nodes.length,({day:3,pair:2,package:2})[folder]??0);
    assert.equal(ctx.trip.orders.length,folder==='order'?1:0);
    if(folder==='saved')assert.deepEqual(ctx.allowedActions,['place.save']);
    if(folder==='answer'||folder==='historical'){assert.deepEqual(ctx.allowedActions,[]);assert.equal(ctx.trip.fields[0].value,'雪灯工房');}
    if(folder==='google')assert(ctx.trip.fields[0].attribution.includes('Fixture'));
   }
  });
  await test('Schedule two disclosed versions and reserve one without granting other places or existing stops',async()=>{
   const {ctx,seal,answer,owner,call,url}=await setup('reference');
   assert.deepEqual(ctx.trip.nodes,[]);
   assert.deepEqual(ctx.trip.days,['2030-02-10']);
   const names=ctx.trip.fields.filter(field=>field.path==='name');
   assert.equal(names.length,2);
   const [cafe,shop]=names;
   const date=ctx.trip.days[0];
   const save=(id,command,input)=>({id,command,command_version:1,input,depends_on:[]});
   const steps=[save('snow','node.save',{title:shop.value,place:shop.version,date,time:'10:00',minutes:40}),
    save('coffee','node.save',{title:cafe.value,place:cafe.version,date,time:'11:00',minutes:40}),
    save('meal','booking.save',{title:'昼食',type:'MEAL',place:cafe.version,start:{date,time:'12:00',zone:ctx.trip.zone}})];
   const plan={format:'yohaku.command-plan',version:1,plan_id:answer.plan_id,book_id:answer.book_id,catalog_digest:ctx.catalogDigest,
    context_digest:ctx.contextDigest,message:'小樽',questions:[],steps};
   const send=rows=>call(url+'/results',{content:JSON.stringify({...answer,summary:'小樽',plan:{...plan,steps:rows}}),summary:'小樽',inputRevision:seal.inputRevision});
   for(const s of [steps[0],steps[2]]){
    const denied=await send([{...s,input:{...s.input,place:crypto.randomUUID()}}]);
    assert(denied.results[0].validation.errors.includes('地点版本未获本次授权'));
   }
   const fresh=await send([save('new','place.save',{name:'新店'}),{...steps[0],depends_on:['new'],input:{...steps[0].input,place:{ref:'new',output:'place'}}}]);
   assert.deepEqual(fresh.results[0].validation.errors,[]);
   const row=(await send(steps)).results[0];
   assert.deepEqual(row.validation.errors,[]);
   await call(url+'/results/'+row.id+'/publish',{});
   const bytes=new Uint8Array(await (await svc.download(owner,row.fileId)).arrayBuffer());
   assert.deepEqual(JSON.parse(new TextDecoder().decode(bytes)).plan.steps,steps);
   if(process.env.TRAVEL_TEST_OUTPUT){
    writeFileSync(process.env.TRAVEL_TEST_OUTPUT+'/reference-answer.json',bytes);
    writeFileSync(process.env.TRAVEL_TEST_OUTPUT+'/reference-seal.json',JSON.stringify(seal));
   }
  });
  await test('Android travel-v1 PLAN, exact seal, supplements retire old inputs, isolated HTTP and MCP',async()=>{
   const {owner,ctx,answer,call,url,upload,manifest,task}=await setup('plan');
   assert.equal(ctx.trip.nodes.length,1);assert(!JSON.stringify(ctx).includes('函館山'));assert(!JSON.stringify(ctx).includes('PRIVATE'));
   const input=ctx.sources.find(s=>s.page===1);assert.deepEqual(input.crop,[0,0,500,1000]);assert(!ctx.sources.some(s=>s.mime==='application/pdf'));
   const plan={format:'yohaku.command-plan',version:1,plan_id:answer.plan_id,book_id:answer.book_id,catalog_digest:ctx.catalogDigest,context_digest:ctx.contextDigest,message:'訂正',questions:[],steps:[{id:'n1',command:'node.save',command_version:1,input:{uid:ctx.trip.nodes[0].uid,title:ctx.trip.nodes[0].title,time:'11:30',date:ctx.trip.days[0],minutes:60},depends_on:[]}]};
   const send=body=>call(url+'/results',{content:JSON.stringify(body),summary:'試験',inputRevision:answer.inputRevision});
   assert((await send({...answer,plan,inputSetHash:'bad'})).results[0].validation.errors.length);
   const other={...plan.steps[0],input:{...plan.steps[0].input,uid:'not-in-selection'}};
   assert((await send({...answer,plan:{...plan,steps:[other]}})).results[0].validation.errors.includes('未授权修改该站点'));
   const draft=await send({...answer,plan}),r=draft.results[0];assert.deepEqual(r.validation.errors,[]);
   await call(url+'/results/'+r.id+'/publish',{});
   await call(url+'/ack',{resultId:r.id,status:'imported'});await call(url+'/ack',{resultId:r.id,status:'imported'});
   await call(url+'/status',{status:'needs_info',note:'追記'});
   const id=crypto.randomUUID(),note=new TextEncoder().encode('追加');
   const next={...ctx.sources[0],sourceUid:id,name:'more.txt',mime:'text/plain',bytes:note.length,sha256:await sha(note)};
   await upload(next.name,note,next.mime);
   const body=new TextEncoder().encode('六花亭本店 — Google Maps · Fixture');
   const credit={...next,sourceUid:crypto.randomUUID(),name:'credits-'+id+'.txt',purpose:'PLACE_ATTRIBUTION',
    page:null,crop:[],containerUid:null,bytes:body.length,sha256:await sha(body)};
   await upload(credit.name,body,credit.mime);
   await upload('supplement-'+id+'.json',new TextEncoder().encode(JSON.stringify([next,credit])),'application/json');
   const revised=await call(url+'/submit',await manifest(id,ctx.submissionId));
   assert.equal(revised.travelSeal.submissionId,id);assert(revised.results[0].stale);
   const sealed=revised.travelSeal;
   const file=sealed.files.find(f=>f.name===credit.name&&f.sha256===credit.sha256);
   assert(file);
   await call(url+'/status',{status:'analyzing'});
   const response={...answer,plan,submissionId:id,inputRevision:sealed.inputRevision,inputSetHash:sealed.inputSetHash};
   const attempt=async data=>(await call(url+'/results',{content:JSON.stringify(data),summary:'試験',inputRevision:sealed.inputRevision})).results[0].validation.errors;
   const evidence=[{evidenceId:'a',sourceUid:credit.sourceUid,fileId:file.fileId,sha256:file.sha256,locator:'line 1',origin:'SOURCE'}];
   assert((await attempt({...response,evidence})).includes('证据不在本次授权的输入内'));
   const steps=[{...plan.steps[0],command:'booking.attach',input:{sourceUid:credit.sourceUid}}];
   const errors=await attempt({...response,plan:{...plan,steps}});
   assert(errors.includes('地点署名不能用作凭证'));
   assert(errors.includes('未授权使用该订单'));
   await assert.rejects(svc.publishResult(owner,await task(),r.id));
  });
  await test('Android ZIP → MCP patch → immutable attachments, retry, integrity and independent ZIP',async()=>{
   const {ctx,owner,answer,call,url,task}=await setup('package');
   profile.maxPartBytes=900;
   const args={taskId:answer.taskId,answer,changes:[{uid:ctx.trip.nodes[0].uid,time:'11:30'}]};
   const draft=value(await tool('revise_travel_package',args,{owner}));
   assert.equal(draft.results.length,1);const r=draft.results[0];
   assert.equal(value(await tool('revise_travel_package',args,{owner})).results[0].id,r.id);
   const bytes=async id=>new Uint8Array(await (await svc.download(owner,id)).arrayBuffer());
   const result=JSON.parse(new TextDecoder().decode(await bytes(r.fileId)));
   const artifact=result.artifacts.find(a=>a.role==='TRIP');
   assert(artifact.parts.length>=3);
   const whole=Buffer.concat(await Promise.all(artifact.parts.map(p=>bytes(p.fileId))));
   assert.equal(await sha(whole),artifact.sha256);
   const files=zip.tripEntries(whole);
   const decode=name=>JSON.parse(new TextDecoder().decode(files.get(name)));
   const active=decode('manifest.json').activeVersionUid;
   const echo=decode('parts/'+decode('versions/'+active+'.json').part+'.json');
   assert.equal(echo.nodes[0].title,ctx.trip.nodes[0].title);
   assert.equal(echo.nodes[0].time,'11:30');
   assert(!JSON.stringify(echo).includes('函館山'));
   const first=artifact.parts[0];
   await assert.rejects(svc.download('other',first.fileId));
   const entry=[...objects.entries()].find(([key])=>key.startsWith(owner+'/')&&Buffer.from(objects.get(key)).equals(whole.subarray(0,first.bytes)));
   objects.delete(entry[0]);await assert.rejects(svc.publishResult(owner,await task(),r.id));objects.set(...entry);
   assert.equal((await call(url+'/results/'+r.id+'/publish',{})).status,'ready');
   const input=get('package','journey.yohaku-trip');
   const location=JSON.parse(new TextDecoder().decode(zip.tripEntries(input).get('trip.json'))).places.find(p=>p.fields.some(f=>f.value==='海辺公園'));
   const [start,cafe,remove,locked,last]=ctx.trip.nodes;
   const edits=[
    {uid:start.uid,time:'11:30',place:location.uid,revision:location.version,title:'海辺公園'},
    {op:'remove',uid:remove.uid},
    {op:'edit',uid:cafe.uid,date:last.date,time:'13:00',before:last.uid},
    {op:'add',uid:'new-pier',date:start.date,time:'08:40',title:'桟橋',minutes:20},
    {op:'route',uid:'new-bus',from:'new-pier',to:start.uid,mode:'BUS',minutes:18,price:{currency:'JPY',minor:410}}
   ];
   const revised={...answer,plan_id:crypto.randomUUID()};
   await assert.rejects(svc.reviseTravelPackage(owner,await task(),{answer:revised,changes:[{uid:locked.uid,time:'10:00'}]}));
   await assert.rejects(svc.reviseTravelPackage(owner,await task(),{answer:revised,changes:[{uid:start.uid,date:'2035-01-01'}]}));
   const modification=value(await tool('revise_travel_package',{taskId:answer.taskId,answer:revised,changes:edits},{owner}));
   const actual=JSON.parse(await new Response(await bytes(modification.results[0].fileId)).text());
   const collect=async role=>Buffer.concat(await Promise.all(actual.artifacts.find(a=>a.role===role).parts.map(p=>bytes(p.fileId))));
   const updated=await collect('TRIP'),report=JSON.parse(await collect('CHANGES'));
   assert(report.changed.includes('new-pier')&&report.changed.includes('new-bus')&&report.removed.includes(remove.uid));
   const entries=zip.tripEntries(updated);
   const read=name=>JSON.parse(new TextDecoder().decode(entries.get(name)));
   const canonical=v=>Buffer.from(protocol.travelCanonical(v));
   const {rootHash,...manifest}=read('manifest.json');
   const metaName='versions/'+manifest.activeVersionUid+'.json',meta=read(metaName),part='parts/'+meta.part+'.json';
   const plan=read(part);
   assert.deepEqual(plan.nodes.map(n=>n.id),['new-pier',start.uid,locked.uid,cafe.uid,last.uid]);
   assert(!plan.moves[0].active&&plan.moves[1].active);
   assert.equal(plan.costs.find(c=>c.target==='new-bus').quote.unit.minor,410);
   const tampered=structuredClone(plan);
   tampered.nodes.find(n=>n.id===locked.uid).time='10:00';
   const hacked=canonical(tampered),newSha=await sha(hacked);
   entries.delete('manifest.json');entries.delete(part);
   entries.set('parts/'+newSha+'.json',hacked);entries.set(metaName,canonical({...meta,part:newSha}));
   manifest.entries=await Promise.all([...entries].map(async([path,raw])=>({path,bytes:raw.length,sha256:await sha(raw)})));
   const root=await sha(canonical(manifest));
   entries.set('manifest.json',canonical({...manifest,rootHash:root}));
   const invalid=new Uint8Array(await new Response(zip.zipStream([...entries].map(([name,v])=>({name,body:async()=>new Response(v).body})))).arrayBuffer());
   const badReport={...report,rootHash:root,changed:[...report.changed,locked.uid]};
   await assert.rejects(svc.compareTrips(input,invalid,badReport,ctx,actual),/越权/);
   if(process.env.TRAVEL_TEST_OUTPUT){
    for(const [file,data] of Object.entries({'returned.yohaku-trip':updated,'changes.json':canonical(report),'invalid.yohaku-trip':invalid,
       'invalid-changes.json':canonical(badReport),'patch.json':canonical(edits)}))writeFileSync(process.env.TRAVEL_TEST_OUTPUT+'/'+file,data);
   }
  });
 }finally{profile.noCharge=false;profile.maxPartBytes=1000000;}
}

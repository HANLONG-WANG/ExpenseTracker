process.on('uncaughtException',e=>{console.error((e.stack||String(e)).replace(/data:text\/javascript;base64,[A-Za-z0-9+/=]+/g,'<module>'));process.exit(1);});
import {readFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
process.chdir(fileURLToPath(new URL('./reference/', import.meta.url)));
import {stripTypeScriptTypes} from 'node:module';
import {DatabaseSync} from 'node:sqlite';
import assert from 'node:assert/strict';
const database=new DatabaseSync(':memory:');
database.exec(`
CREATE TABLE tasks(id TEXT PRIMARY KEY,owner TEXT,type TEXT,title TEXT,instructions TEXT,status TEXT,context TEXT,inputRevision INTEGER,idempotency TEXT,requestHash TEXT,createdAt TEXT,updatedAt TEXT,UNIQUE(owner,idempotency));
CREATE TABLE files(id TEXT PRIMARY KEY,taskId TEXT,owner TEXT,role TEXT,name TEXT,mime TEXT,size INTEGER,sha256 TEXT,objectKey TEXT,createdAt TEXT,UNIQUE(taskId,role,name,sha256));
CREATE TABLE results(id TEXT PRIMARY KEY,taskId TEXT,owner TEXT,version INTEGER,inputRevision INTEGER,fileId TEXT,summary TEXT,validation TEXT,state TEXT,createdAt TEXT,UNIQUE(taskId,version));
CREATE TABLE events(id TEXT PRIMARY KEY,taskId TEXT,owner TEXT,message TEXT,createdAt TEXT);
CREATE TABLE mcp_subscriptions(id TEXT PRIMARY KEY,owner TEXT,url TEXT,taskType TEXT,secret TEXT,previousSecret TEXT,previousUntil INTEGER,expiresAt INTEGER,verifiedAt INTEGER,active INTEGER);
CREATE TABLE mcp_deliveries(id TEXT PRIMARY KEY,subscriptionId TEXT,taskId TEXT,owner TEXT,inputRevision INTEGER,eventId TEXT,payload TEXT,state TEXT,attempts INTEGER,nextAttempt INTEGER,lastError TEXT);
CREATE TABLE devices(id TEXT PRIMARY KEY,owner TEXT,name TEXT,tokenHash TEXT,active INTEGER,createdAt TEXT,lastUsed TEXT);
`);
database.exec(readFileSync('drizzle/0002_travel.sql','utf8'));
let failReads=false;
function statement(query,args=[]){return {bind(...args){return statement(query,args);},async all(){return {results:database.prepare(query).all(...args)};},async first(){if(failReads)throw Error('injected post-commit read failure');return database.prepare(query).get(...args)||null;},async run(){const r=database.prepare(query).run(...args);return {meta:{changes:Number(r.changes)}};}};}
const objects=new Map();
const sha=async bytes=>Buffer.from(await crypto.subtle.digest('SHA-256',bytes)).toString('hex');
const BUCKET={async put(key,body,options={}){const bytes=new Uint8Array(await new Response(body).arrayBuffer());if(options.sha256&&await sha(bytes)!==options.sha256)throw Error('checksum mismatch');objects.set(key,bytes);},async delete(key){objects.delete(key);},async get(key,opts={}){const bytes=objects.get(key);if(!bytes)return null;const part=opts.range?bytes.slice(opts.range.offset,opts.range.offset+opts.range.length):bytes;return {arrayBuffer:async()=>part.slice().buffer,text:async()=>new TextDecoder().decode(part),body:new Response(part).body};}};
globalThis.__env={DB:{prepare:statement,async batch(ops){database.exec('BEGIN');try{const out=[];for(const op of ops)out.push(await op.run());database.exec('COMMIT');return out;}catch(e){database.exec('ROLLBACK');throw e;}}},BUCKET,SITES_SERVICE_ACCESS_TOKEN:'test-platform-only'};
globalThis.FixedLengthStream=class extends TransformStream{constructor(length){super();}};
const moduleURL=text=>'data:text/javascript;base64,'+Buffer.from(stripTypeScriptTypes(text,{mode:'transform'})).toString('base64');
const money=moduleURL(readFileSync('lib/currencies.ts','utf8'));
const protocol=moduleURL(readFileSync('lib/protocol.ts','utf8').replace("'./currencies'",JSON.stringify(money)).replace(/import (\w+) from '([^']+)';/g,(_,name,path)=>`const ${name}=${readFileSync('lib/'+path,'utf8')};`));
const zip=moduleURL(readFileSync('lib/zip.ts','utf8'));
let source=readFileSync('lib/service.ts','utf8').replace("'./travel-package'",JSON.stringify(moduleURL(readFileSync('lib/travel-package.ts','utf8')))).replace("'./currencies'",JSON.stringify(money)).replace("import {env} from 'cloudflare:workers';",'const env=globalThis.__env;').replace("'./protocol'",JSON.stringify(protocol)).replace("'./zip'",JSON.stringify(zip)).replace(/import (\w+) from '(\.\/formats\/[^']+)';/g,(_,name,path)=>`const ${name}=${readFileSync('lib/'+path,'utf8')};`);
const eventModule=moduleURL(readFileSync('lib/mcp-events.ts','utf8').replace("import {env} from 'cloudflare:workers';",'const env=globalThis.__env;'));
source=source.replace("'./mcp-events'",JSON.stringify(eventModule));
const eventService=await import(eventModule);
const service=moduleURL(source);
const route=await import(moduleURL(readFileSync('app/mcp/route.ts','utf8').replace("'@/lib/currencies'",JSON.stringify(money)).replace("import {env} from 'cloudflare:workers';",'const env=globalThis.__env;').replaceAll("'@/lib/mcp-events'",JSON.stringify(eventModule)).replaceAll("'@/lib/service'",JSON.stringify(service)).replaceAll("'@/lib/protocol'",JSON.stringify(protocol))));

const svc=await import(service);
const routeSource=readFileSync('app/mcp/route.ts','utf8');
const {writeFileSync}=await import('node:fs');
const {runInNewContext}=await import('node:vm');
const defs=runInNewContext(routeSource.match(/const defs=([\s\S]*?);\nexport async/)[1]);
writeFileSync('../tools.json',JSON.stringify({tools:defs},null,2)+'\n');
let count=0;
async function test(name,fn){await fn();count++;console.log('PASS '+name);}
async function rpc(method,params={},opts={}) {
 const headers={'content-type':'application/json',...(opts.owner===null?{}:{'oai-authenticated-user-id':opts.owner||'alice'}),...opts.headers};
 const request=new Request('https://desk.example/mcp',{method:'POST',headers,body:opts.raw??JSON.stringify({jsonrpc:'2.0',id:7,method,params})});
 const response=await route.POST(request);
 return {status:response.status,body:response.status===202?null:await response.json()};
}
async function tool(name,args={},opts={}){return rpc('tools/call',{name,arguments:args},opts);}
function value(r){assert.equal(r.status,200);assert(!r.body.result.isError,JSON.stringify(r.body));return JSON.parse(r.body.result.content[0].text);}
const mobile=await import(moduleURL(readFileSync('app/api/v1/[...path]/route.ts','utf8').replace("'@/lib/service'",JSON.stringify(service))));
await (await import('./travel-contract.mjs')).travelContract({test,svc,protocol:await import(protocol),sha,objects,tool,value,api:mobile,zip:await import(zip)});
let t=await svc.createTask('alice',{type:'general',title:'Synthetic MCP contract test'},'mcp-test');
const bytes=new TextEncoder().encode('人工资料 ☕ 合成测试文件');
const checksum=await sha(bytes);
const f=await svc.upload('alice',t,new Request('https://desk.example/files?name=source.txt',{method:'POST',body:bytes,headers:{'content-length':String(bytes.length),'x-content-sha256':checksum,'content-type':'text/plain'}}));
await svc.changeStatus('alice',await svc.task('alice',t.id),'queued','');
await test('discover and initialize expose current Sites contract',async()=>{
 let r=await rpc('server/discover');assert.deepEqual(r.body.result.supportedVersions,['2026-07-28']);
 r=await rpc('initialize',{protocolVersion:'unsupported'});assert.equal(r.body.result.protocolVersion,'2026-07-28');
});
await test('tools/list exact seven definitions and initialized notification',async()=>{
 const r=await rpc('tools/list');assert.equal(r.body.result.tools.length,7);assert.equal((await rpc('notifications/initialized')).status,202);
});
await test('authentication and cross-origin failure remain transport errors',async()=>{
 assert.equal((await rpc('tools/list',{}, {owner:null})).status,401);
 assert.equal((await rpc('tools/list',{}, {headers:{Authorization:'Bearer synthetic'}})).status,403);
 assert.equal((await rpc('tools/list',{}, {headers:{Origin:'https://other.example'}})).status,403);
});
await test('unknown method differs from unknown tool',async()=>{
 let r=await rpc('unknown');assert.equal(r.status,400);assert.equal(r.body.error.code,-32601);
 r=await tool('unknown');assert.equal(r.status,200);assert.equal(r.body.result.isError,true);
});
await test('task list and detail use JSON text with parsed detail context',async()=>{
 const list=value(await tool('list_analysis_tasks',{status:'queued'}));assert.equal(list.tasks[0].id,t.id);
 const d=value(await tool('get_analysis_task',{taskId:t.id}));assert.equal(d.inputRevision,1);assert.equal(d.files.length,1);assert.equal(typeof d.context,'object');
});
await test('cross-owner task and file access rejected',async()=>{
 await assert.rejects(svc.detail('bob',t.id),e=>e.status===404&&e.code==='TASK_NOT_FOUND'&&e.message==='任务不存在');
 for(const [name,args] of [['get_analysis_task',{taskId:t.id}],['read_analysis_file',{fileId:f.fileId}]]){const r=await tool(name,args,{owner:'bob'});assert.equal(r.body.result.isError,true);}
});
await test('byte chunks reassemble UTF8 and whole-file SHA256',async()=>{
 const parts=[];let offset=0;
 for(;;){const c=value(await tool('read_analysis_file',{fileId:f.fileId,offset,length:5}));assert.equal(c.offset,offset);const b=Buffer.from(c.base64,'base64');assert.equal(c.nextOffset,offset+b.length);parts.push(b);offset=c.nextOffset;if(c.eof)break;}
 const merged=Buffer.concat(parts);assert.deepEqual(new Uint8Array(merged),bytes);assert.equal(await sha(merged),checksum);
});
await test('range boundaries and length limits reject invalid values',async()=>{
 for(const args of [{offset:-1},{offset:bytes.length},{length:0},{length:1000001},{offset:0.5}]){const r=await tool('read_analysis_file',{fileId:f.fileId,...args});assert.equal(r.body.result.isError,true);}
});
await test('claim state requires valid transition and needs_info note',async()=>{
 let r=await tool('set_analysis_status',{taskId:t.id,status:'needs_info'});assert.equal(r.body.result.isError,true);
 const d=value(await tool('set_analysis_status',{taskId:t.id,status:'analyzing'}));assert.equal(d.status,'analyzing');
 r=await tool('set_analysis_status',{taskId:t.id,status:'analyzing'});assert.equal(r.body.result.isError,true);
});
await test('stale input cannot submit and general result reaches ready',async()=>{
 let r=await tool('submit_analysis_result',{taskId:t.id,inputRevision:0,content:'done',summary:'test'});assert.equal(r.body.result.isError,true);
 let d=value(await tool('submit_analysis_result',{taskId:t.id,inputRevision:1,content:'synthetic result',summary:'Synthetic only'}));assert.equal(d.status,'review');assert.equal(d.results[0].state,'draft');assert(d.results[0].validation.warnings.length);
 d=value(await tool('publish_analysis_result',{taskId:t.id,resultId:d.results[0].id}));assert.equal(d.status,'ready');assert.equal(d.results[0].state,'ready');
});
await test('invalid receipt saved as review but cannot publish',async()=>{
 const rtask=await svc.createTask('alice',{type:'receipt',title:'Synthetic receipt'},'receipt-test');
 database.prepare("UPDATE tasks SET status='analyzing' WHERE id=?").run(rtask.id);
 const d=value(await tool('submit_analysis_result',{taskId:rtask.id,inputRevision:0,content:'{}',summary:'synthetic malformed receipt'}));assert(d.results[0].validation.errors.length);assert.equal(d.status,'review');
 const r=await tool('publish_analysis_result',{taskId:rtask.id,resultId:d.results[0].id});assert.equal(r.body.result.isError,true);
});
const fixture=name=>JSON.parse(readFileSync('../fixtures/'+name+'.json','utf8'));
const identifiers=fixture('import-identifiers.valid');
const statementFixture=fixture('statement.period');
const fixtureSources=['00000000-0000-4000-8000-000000000081','00000000-0000-4000-8000-000000000082'];
const {validateResult,STATEMENT_EVIDENCE_PROFILE}=await import(protocol);
await test('authenticated types and per-task receipt currencies, including old task restrictions',async()=>{
 const typesRoute=await import(moduleURL(readFileSync('app/api/v1/types/route.ts','utf8')
   .replace("'@/lib/service'",JSON.stringify(service)).replace("'@/lib/protocol'",JSON.stringify(protocol))));
 const url='https://desk.example/api/v1/types';
 assert.equal((await typesRoute.GET(new Request(url))).status,401);
 const types=await (await typesRoute.GET(new Request(url,{headers:{'oai-authenticated-user-id':'alice'}}))).json();
 const {displayMinor}=await import(money);
 const {schemaErrors,receiptOutputSchema}=await import(protocol);
 const codes=['JPY','CNY','USD','THB','SGD','IDR','MYR','PHP','VND'];
 assert.equal(types.profiles['travel-v1'].noCharge,true); // Compatibility with older Android clients
 for(const type of ['statement','receipt','general'])assert.deepEqual(types[type].currencies,codes);
 const source=fixture('receipt-bundle.valid'),receipt=fixture('receipt-items.valid');
 const legacy={manifest:source},current={manifest:source,currencies:codes};
 assert.deepEqual(validateResult('receipt',receipt,legacy).errors,[]);
 source.records[0].settlement={currency:'THB',amount:'32.55'};
 assert(validateResult('receipt',receipt,legacy).errors.some(e=>e.includes('settlement')));
 assert.deepEqual(legacy.manifest.records[0].original.currency,'JPY');
 const bundleSchema=JSON.parse(readFileSync('lib/formats/receipt-bundle.v1.schema.json','utf8'));
 for(const code of codes){
  const amount=['JPY','VND'].includes(code)?'1200':'12.00';
  assert.equal(displayMinor(code,1200),code+' '+amount);
  source.records[0].original={currency:code,amount};
  const record=receipt.records[0];
  record.currency=code;record.receipt_total=amount;record.items[0].line_amount=amount;
  assert.deepEqual(schemaErrors(bundleSchema,source),[]);
  assert.deepEqual(validateResult('receipt',receipt,current).errors,[]);
  record.items[0].line_amount=amount==='1200'?'1200.00':'12';
  assert(schemaErrors(receiptOutputSchema(current),receipt).length);
 }
 const task=await svc.createTask('alice',{type:'receipt',title:'THB',context:{currencies:['JPY','THB']}},'currency-receipt');
 const detail=value(await tool('get_analysis_task',{taskId:task.id}));
 assert.deepEqual(detail.outputSchema.properties.records.items.properties.currency.enum,['JPY','THB']);
 assert.deepEqual(receiptOutputSchema({}).properties.records.items.properties.currency.enum,codes.slice(0,3));
});
await test('statement evidence retains VND whole units and checks original currency on JPY rows',async()=>{
 const {statementOutputSchema,schemaErrors}=await import(protocol);
 const legacy={identifiers,statement_output:STATEMENT_EVIDENCE_PROFILE,source_file_ids:fixtureSources};
 const current={...legacy,currencies:['JPY','VND','THB']};
 const doc=fixture('statement.valid');
 doc.rows[0].original={currency:'THB',amount:'38.55'};
 assert.deepEqual(validateResult('statement',doc,current).errors,[]);
 assert(validateResult('statement',doc,legacy).errors.some(e=>e.includes('original.currency')));
 assert(schemaErrors(statementOutputSchema(legacy),doc).length);
 const vnd=JSON.parse(JSON.stringify(statementFixture).replaceAll('"JPY"','"VND"'));
 const account={account_id:vnd.account_id,currency:'VND'};
 const ctx={...current,identifiers:{...identifiers,accounts:[account]}};
 assert.deepEqual(validateResult('statement',vnd,ctx).errors,[]);
 vnd.opening_balance.balance.amount='-1500.00';
 assert(validateResult('statement',vnd,ctx).errors.length);
});
await test('monthly review checks nested currencies and command inputs against the original task',async()=>{
 const {commandResultReview}=await import(protocol);
 const catalog=JSON.parse(readFileSync('../../formats/examples/capabilities.valid.json','utf8'));
 const context={book_id:'book',context_digest:'a'.repeat(64),purpose:'monthly-review',yohaku_protocol:'yohaku.command-task'};
 const t=await svc.createTask('alice',{type:'general',title:'Monthly currencies',context},'currency-monthly');
 const source=Buffer.from(JSON.stringify({currency:'JPY',accounts:[{name:'THB',currency:'JPY'},{currency:'VND'}]}));
 await svc.upload('alice',t,new Request('https://desk.example/files?name=yohaku-monthly-review-v1.json',
  {method:'POST',body:source,headers:{'content-length':String(source.length),'x-content-sha256':await sha(source)}}));
 await assert.rejects(svc.changeStatus('alice',await svc.task('alice',t.id),'queued',''),e=>e.status===422&&e.message.includes('accounts[1].currency'));
 const step={id:'cash',command:'account.save',command_version:1,input:{name:'VND',type:'CASH',currency:'JPY',openingDate:'2026-11-01',openingMinor:0}};
 const plan={format:'yohaku.command-plan',version:1,book_id:'book',plan_id:crypto.randomUUID(),message:'Monthly',context_digest:context.context_digest,catalog_digest:catalog.catalogDigest,steps:[step]};
 assert.deepEqual(commandResultReview(plan,context,catalog,null).errors,[]);
 step.input.currency='THB';
 assert(commandResultReview(plan,context,catalog,null).errors.some(e=>e.includes('THB')));
});
await test('statement fixtures keep transaction dates, source links, independent coverage and signed minor units',async()=>{
 const context={identifiers,statement_output:STATEMENT_EVIDENCE_PROFILE,source_file_ids:fixtureSources};
 const errors=data=>validateResult('statement',data,context).errors;
 for(const name of ['statement.valid','statement.period','statement.partial','statement.zero'])assert.deepEqual(errors(fixture(name)),[]);
 const after=BigInt(statementFixture.opening_balance.balance.amount)+BigInt(statementFixture.rows[0].settlement.amount);
 assert.equal(statementFixture.rows[0].balance_after.amount,String(after));
 assert.equal(statementFixture.closing_balance.balance.amount,String(after));
 const sample=()=>structuredClone(statementFixture);
 let s=sample();s.statement_info.components_complete=false;assert.deepEqual(errors(s),[]);
 s=sample();s.statement_info.amount_basis='remaining';s.statement_info.amount_as_of='2026-10-20T12:00:00+09:00';
 assert(errors(s).some(e=>e.includes('口径')));
 assert.deepEqual(validateResult('statement',s,{...context,request_amount_basis:true}).errors,[]);
 s.statement_info.amount_as_of='2026-10-20';assert(validateResult('statement',s,{...context,request_amount_basis:true}).errors.length);
 for(const [value,valid] of [['-9223372036854775808',true],['-9223372036854775809',false],['-0',false],['1.00',false]]){
  s=sample();s.rows[0].balance_after.amount=value;assert.equal(errors(s).length===0,valid,value);
 }
 const usd={...fixture('statement.valid'),account_currency:'USD',rows:[],opening_balance:{date:'2026-10-01',balance:{currency:'USD',amount:'-0.01'}}};
 const usdCheck=()=>validateResult('statement',usd,{...context,identifiers:{...identifiers,accounts:[{...identifiers.accounts[0],currency:'USD'}]}}).errors;
 assert.deepEqual(usdCheck(),[]);usd.opening_balance.balance.amount='-0.00';assert(usdCheck().length);
 s=sample();s.rows[0].settlement.amount='-1200';assert(errors(s).length);
 s=sample();s.statement_info.components[0].row_id=s.file_id;assert(errors(s).some(e=>e.includes('row_id')));
 s=sample();s.rows[0].locations[0].file_id=s.account_id;assert(errors(s).some(e=>e.includes('file_id')));
});
await test('new and legacy statement tasks separate draft, authorized publication and download',async()=>{
 for(const extended of [false,true]){
  const task=fixture('statement-tasks')[extended?'current':'legacy'];
  const created=await svc.createTask('alice',task,'statement-capability-'+extended);
  async function upload(name,content){
   const bytes=Buffer.from(content);
   return svc.upload('alice',await svc.task('alice',created.id),new Request('https://desk.example/files?name='+name,
    {method:'POST',body:bytes,headers:{'content-length':String(bytes.length),'x-content-sha256':await sha(bytes)}}));
  }
  const idFile=await upload('identifiers.json',JSON.stringify(identifiers));
  let content=JSON.stringify(statementFixture);
  for(const [i,id] of fixtureSources.entries()){
   const file=await upload('page'+i+'.txt','page '+i);
   content=content.replaceAll(id,file.fileId);
  }
  await svc.changeStatus('alice',await svc.task('alice',created.id),'queued','');
  await svc.changeStatus('alice',await svc.task('alice',created.id),'analyzing','');
  const detail=value(await tool('get_analysis_task',{taskId:created.id}));
  assert(detail.outputRules.includes(extended?'components':'重建'));
  for(const rule of ['明示零笔','rows=[]','needs_info','不借用目标日期','complete=false','范围有限本身不写 issues'])
   assert(detail.outputRules.includes(rule),rule);
  assert.deepEqual(detail.context.source_file_ids.sort(),detail.files.filter(f=>f.id!==idFile.fileId).map(f=>f.id).sort());
  const submit=async content=>value(await tool('submit_analysis_result',{taskId:created.id,inputRevision:detail.inputRevision,content,summary:'Synthetic scan'}));
  let d=await submit(content);assert.equal(d.results[0].state,'draft');
  if(!extended){
   assert(d.results[0].validation.errors.some(s=>s.includes('重建')));
   await assert.rejects(svc.publishResult('alice',await svc.task('alice',d.id),d.results[0].id),e=>e.status===422);
   // A pre-upgrade draft may have stored a clean validation under the old schema.
   database.prepare("UPDATE results SET validation=? WHERE id=?").run(JSON.stringify({errors:[],warnings:[]}),d.results[0].id);
   await assert.rejects(svc.publishResult('alice',await svc.task('alice',d.id),d.results[0].id),e=>e.status===422);
   d=await submit(JSON.stringify({...fixture('statement.valid'),statement_info:{total:{currency:'JPY',amount:'1520'}}}));
   assert(d.results[0].validation.errors.length);
   content=JSON.stringify(fixture('statement.valid'));d=await submit(content);
  }
  assert.deepEqual(d.results[0].validation.errors,[]);
  let invalid=await submit('{}');assert.equal(invalid.results[0].state,'draft');assert(invalid.results[0].validation.errors.length);
  await assert.rejects(svc.publishResult('alice',await svc.task('alice',d.id),invalid.results[0].id),e=>e.status===422);
  const ready=value(await tool('publish_analysis_result',{taskId:d.id,resultId:d.results[0].id}));
  assert.equal(ready.status,'ready');
  const result=ready.results.find(r=>r.state==='ready');assert.equal(await (await svc.download('alice',result.fileId)).text(),content);
  if(extended){
   const batch=JSON.parse(content);
   const previousResult={taskId:d.id,resultId:result.id,version:result.version};
   const followup=await svc.createTask('alice',{...task,context:{...task.context,
    statement_target:{...task.context.statement_target,batchId:batch.file_id,previousResult}}},'statement-supplement');
   const inherited=await svc.sourceContext('alice',await svc.task('alice',followup.id));
   assert.deepEqual(inherited.source_file_ids.sort(),detail.context.source_file_ids);
  }
 }
});
await test('command batch proposals bind scoped originals and earlier dependencies before authorized publication',async()=>{
 const context={book_id:'book',context_digest:'a'.repeat(64),yohaku_protocol:'yohaku.command-task'};
 const catalog=JSON.parse(readFileSync('../../formats/examples/capabilities.valid.json','utf8'));
 // Exercise both sides of a mixed-version rollout, independent of when samples are regenerated.
 const modern={...catalog,statementFactReview:'batch-selection-v1'};
 const batch='batch-1',version='b'.repeat(64);
 const records={book_id:'book',workflows:[
  {id:batch,kind:'statement_batch',name:'通帳',values:{accountId:'bank',sourceVersion:version}},
  ...['A','B'].map(id=>({id,kind:'statement_row',name:id,values:{batchId:batch,date:'2026-11-01',settlement:{amount:'300',currency:'JPY'}}}))]};
 const task=await svc.createTask('alice',{type:'general',title:'Batch selection',context},'command-batch');
 for(const [name,doc] of [['yohaku-capabilities-v1.json',modern],['yohaku-records-v1.json',records]]){
  const bytes=Buffer.from(JSON.stringify(doc));
  await svc.upload('alice',task,new Request('https://desk.example/files?name='+name,{method:'POST',body:bytes,
    headers:{'content-length':String(bytes.length),'x-content-sha256':await sha(bytes)}}));
 }
 await svc.changeStatus('alice',await svc.task('alice',task.id),'queued','');
 await svc.changeStatus('alice',await svc.task('alice',task.id),'analyzing','');
 const steps=['A','B'].map(row=>({id:row,command:'statement.supplement',command_version:1,input:{row,batch,occurredDate:'2026-11-01',postedDate:'2026-11-01'}}));
 const patch={id:'patch',command:'entry.update',command_version:1,input:{targets:{ids:[{ref:'A',output:'entry'}]},set:{note:'source checked'}},evidence:{batch,row:'A',sourceVersion:version},depends_on:['A']};
 const plan={format:'yohaku.command-plan',version:1,book_id:'book',plan_id:crypto.randomUUID(),context_digest:context.context_digest,catalog_digest:catalog.catalogDigest,steps:[...steps,patch]};
 async function submit(plan){return value(await tool('submit_analysis_result',{taskId:task.id,inputRevision:2,content:JSON.stringify(plan),summary:'Scoped facts',name:'plan.json'})).results[0];}
 const bad=await submit({...plan,steps:[steps[0],{...patch,depends_on:['later'],evidence:{...patch.evidence,sourceVersion:'bad'}}]});
 assert.ok(bad.validation.errors.length);assert.equal((await tool('publish_analysis_result',{taskId:task.id,resultId:bad.id})).body.result.isError,true);
 const ok=await submit(plan);assert.deepEqual(ok.validation.errors,[]);assert.equal(ok.validation.batches.length,1);assert.equal(ok.validation.batches[0].facts.length,3);
 assert.equal(ok.state,'draft');value(await tool('publish_analysis_result',{taskId:task.id,resultId:ok.id}));
 const {commandResultReview}=await import(protocol);const legacy={...catalog};delete legacy.statementFactReview;
 assert.ok(commandResultReview(plan,context,legacy,records).errors.length);
 assert.ok(commandResultReview({...plan,steps:[{...steps[0],input:{...steps[0].input,row:'out-of-scope'}}]},context,modern,records).errors.length);
 assert.ok(commandResultReview({...plan,steps:[{...steps[0],checked:true}]},context,modern,records).errors.length);
 const opening={...plan,steps:[{id:'opening',command:'statement.openingDebt',command_version:1,input:{batch,row:'A',included:true}}]};
 assert.ok(commandResultReview(opening,context,modern,records).errors.length);
 const eligible={...records,workflows:records.workflows.map(w=>w.id==='A'?{...w,values:{...w.values,openingEligible:true}}:w)};
 assert.deepEqual(commandResultReview(opening,context,modern,eligible).errors,[]);
 const typed=catalog.commands.find(c=>c.name==='financialRequest.confirm')??{name:'financialRequest.confirm',version:1,inputSchema:{type:'object'},outputs:{request:'financialRequest'}};
 const current={...modern,commands:[...modern.commands.filter(c=>c.name!==typed.name),typed]};
 const period={...plan,steps:[{id:'period',command:typed.name,command_version:1,input:{requestId:'period-1',accountId:'bank',originalPeriod:'2026-11',currency:'JPY',
  expectedVersion:0,paymentDate:'2026-12-05',paymentAccountId:'payer',dateSource:'platform',amountMinor:7000,status:'confirmed',basis:'remaining',asOf:'2026-11-20T10:00:00+09:00',
  coverage:'period',billIds:[],reflected:[],reflectedKnown:true,sourceBatchId:batch}}]};
 const scoped={...records,workflows:[{...records.workflows[0],values:{accountId:'bank',scope:'whole_period',wholeHeader:true,requestId:'period-1',originalPeriod:'2026-11',status:'confirmed'}}]};
 assert.deepEqual(commandResultReview(period,context,current,scoped).errors,[]);
 assert(commandResultReview(period,context,current,records).errors.length);
 assert(commandResultReview(period,context,{...current,commands:current.commands.filter(c=>c!==typed)},scoped).errors.length);
 const wrongType={...patch,input:{...patch.input,set:{category:{ref:'A',output:'entry'}}}};
 assert.ok(commandResultReview({...plan,steps:[steps[0],wrongType]},context,modern,records).errors.length);
});
await test('zero-activity proposals require scoped uploaded records, eligible account dates and no local evidence',async()=>{
 const {commandResultReview}=await import(protocol);
 const catalog=JSON.parse(readFileSync('../../formats/examples/capabilities.valid.json','utf8'));
 const name='statement.confirmNoActivity';
 const capability=catalog.commands.find(c=>c.name===name)??{name,version:1,inputSchema:{type:'object',properties:{account:{type:'string'},from:{type:'string',format:'date'},to:{type:'string',format:'date'}},required:['account','from','to'],additionalProperties:false}};
 const current={...catalog,commands:[...catalog.commands.filter(c=>c.name!==name),capability]};
 const context={book_id:'book',context_digest:'a'.repeat(64),purpose:'command',yohaku_protocol:'yohaku.command-task'};
 const ledger={book_id:'book',contextDigest:context.context_digest,asOfDate:'2026-11-20',items:[
  {kind:'account',id:'bank',name:'青空銀行',values:{type:'BANK',openingDate:'2026-11-01'}}]};
 const records={format:'yohaku.records',version:1,book_id:'book',scope:{mode:'account',account:'bank',from:'2026-11-05',through:'2026-11-15'},
  records:[],workflows:[{kind:'statement_no_activity',values:{accountId:'bank',from:'2026-11-05',to:'2026-11-12',valid:true}}]};
 const step={id:'zero',command:name,command_version:1,input:{account:'bank',from:'2026-11-05',to:'2026-11-10'}};
 const plan={format:'yohaku.command-plan',version:1,book_id:'book',plan_id:crypto.randomUUID(),context_digest:context.context_digest,catalog_digest:catalog.catalogDigest,steps:[step]};
 const review=(input=step.input,source=records,cap=current,structure=ledger)=>commandResultReview({...plan,steps:[{...step,input}]},context,cap,source,structure);
 assert.deepEqual(review().errors,[]);
 assert.deepEqual(review().declarations,[{stepId:'zero',accountName:'青空銀行',previousTo:'2026-11-12'}]);
 assert(review(step.input,null).errors.length);
 assert(review(step.input,records,{...catalog,commands:catalog.commands.filter(c=>c.name!==name)}).errors.length);
 for(const input of [{...step.input,account:'other'},{...step.input,to:'2026-11-16'},{...step.input,to:'2026-11-04'}])assert(review(input).errors.length);
 assert(review(step.input,{...records,records:[{date:'2026-11-01',postings:[{account:'bank',date:'2026-11-05'}]}]}).errors.length);
 assert(review(step.input,{...records,workflows:[{kind:'statement_row',values:{accountId:'bank',date:'2026-11-10'}}]}).errors.length);
 assert(review(step.input,records,current,{...ledger,asOfDate:'2026-11-09'}).errors.length);
 const task=await svc.createTask('alice',{type:'general',title:'Zero transactions',context},'command-zero');
 for(const [name,doc] of [['yohaku-capabilities-v1.json',current],['yohaku-records-v1.json',records],['yohaku-ledger-context-v1.json',ledger]]){
  const bytes=Buffer.from(JSON.stringify(doc));
  await svc.upload('alice',task,new Request('https://desk.example/files?name='+name,{method:'POST',body:bytes,headers:{'content-length':String(bytes.length),'x-content-sha256':await sha(bytes)}}));
 }
 await svc.changeStatus('alice',await svc.task('alice',task.id),'queued','');
 await svc.changeStatus('alice',await svc.task('alice',task.id),'analyzing','');
 const draft=value(await tool('submit_analysis_result',{taskId:task.id,inputRevision:3,content:JSON.stringify(plan),summary:'確認期間',name:'plan.json'})).results[0];
 assert.deepEqual(draft.validation.errors,[]);assert.equal(draft.validation.batches.length,0);
 value(await tool('publish_analysis_result',{taskId:task.id,resultId:draft.id}));
});
await test('invalid JSON and total request size fail outside tool envelope',async()=>{
 let r=await rpc('tools/list',{}, {raw:'{'});assert.equal(r.status,400);assert.equal(r.body.error.code,-32000);
 r=await rpc('tools/list',{}, {raw:' '.repeat(2500001)});assert.equal(r.status,413);
});
await test('MCP event subscription verifies signed callback, refreshes, and isolates owners',async()=>{
 const {createHmac}=await import('node:crypto');
 const secret='whsec_'+Buffer.alloc(32,7).toString('base64');
 const sent=[];globalThis.fetch=async(url,init)=>{
   const body=JSON.parse(init.body);sent.push(body);
   const h=init.headers;const expected='v1,'+createHmac('sha256',Buffer.alloc(32,7)).update(`${h['webhook-id']}.${h['webhook-timestamp']}.${init.body}`).digest('base64');
   assert.equal(h['webhook-signature'],expected);assert.equal(init.redirect,'manual');
   return Response.json(body.type==='verification'?{challenge:body.challenge}:{});
 };
 const params={name:'analysis_task.submitted',arguments:{type:'general'},delivery:{mode:'webhook',url:'https://connectors.api.openai.com/mcp-events/synthetic',secret}};
 assert.equal((await rpc('events/list')).body.result.events[0].name,params.name);
 assert.deepEqual((await rpc('server/discover')).body.result.capabilities.events,{});
 const subscription=(await rpc('events/subscribe',params)).body.result;assert(subscription.id);assert.equal(sent.length,1);
 assert.equal((await rpc('events/subscribe',params)).body.result.id,subscription.id);assert.equal(sent.length,1);
 await rpc('events/unsubscribe',params,{owner:'bob'});assert.equal(database.prepare('SELECT COUNT(*) n FROM mcp_subscriptions').get().n,1);
 const bad=await rpc('events/subscribe',{...params,delivery:{...params.delivery,url:'https://127.0.0.1/secret'}});assert.equal(bad.body.error.code,-32015);
 const pending=await svc.createTask('alice',{type:'general',title:'Event synthetic task'},'event-test');
 const uploadBytes=new TextEncoder().encode('source');await svc.upload('alice',pending,new Request('https://desk.example/files?name=test.txt',{method:'POST',body:uploadBytes,headers:{'content-length':String(uploadBytes.length),'x-content-sha256':await sha(uploadBytes)}}));
 assert.equal(database.prepare('SELECT COUNT(*) n FROM mcp_deliveries').get().n,0);
 await svc.changeStatus('alice',await svc.task('alice',pending.id),'queued','');
 assert.equal(database.prepare('SELECT COUNT(*) n FROM mcp_deliveries').get().n,1);
 await eventService.deliverPending();assert.equal(sent[1].data.taskId,pending.id);assert.equal(sent[1].data.inputRevision,1);
 assert.equal(database.prepare('SELECT state FROM mcp_deliveries').get().state,'delivered');
 await eventService.deliverPending();assert.equal(sent.length,2);
 await svc.changeStatus('alice',await svc.task('alice',pending.id),'analyzing','');
 await svc.changeStatus('alice',await svc.task('alice',pending.id),'queued','');
 assert.equal(database.prepare('SELECT COUNT(*) n FROM mcp_deliveries').get().n,1);
 await rpc('events/unsubscribe',params);await rpc('events/unsubscribe',params);
 assert.equal(database.prepare('SELECT COUNT(*) n FROM mcp_subscriptions').get().n,0);
 let redirectCalls=0;
 globalThis.fetch=async(url,init)=>{redirectCalls++;assert.equal(init.redirect,'manual');return new Response(null,{status:302,headers:{Location:'https://example.com/redirected'}});};
 const redirected=await rpc('events/subscribe',params);
 assert.equal(redirected.body.error.code,-32015);assert.equal(redirectCalls,1);
 assert.equal(database.prepare('SELECT COUNT(*) n FROM mcp_subscriptions').get().n,0);
});
await test('webhook retries preserve event ID; permanent failure is recorded',async()=>{
 const id='sub_retry',secret='whsec_'+Buffer.alloc(32,3).toString('base64');
 database.prepare('INSERT INTO mcp_subscriptions VALUES(?,?,?,?,?,?,?,?,?,?)').run(id,'alice','https://api.chatgpt.com/mcp-events/synthetic','general',secret,null,0,Date.now()+60000,Date.now(),1);
 const pending=await svc.createTask('alice',{type:'general',title:'Retry synthetic'},'retry-test');
 database.prepare("UPDATE tasks SET status='queued',inputRevision=1 WHERE id=?").run(pending.id);
 const payload={eventId:'evt_test',name:'analysis_task.submitted',timestamp:new Date().toISOString(),data:{taskId:pending.id,inputRevision:1,type:'general'},cursor:null};
 database.prepare('INSERT INTO mcp_deliveries VALUES(?,?,?,?,?,?,?,?,?,?,?)').run('delivery_retry',id,pending.id,'alice',1,'evt_test',JSON.stringify(payload),'pending',0,0,null);
 const calls=[];globalThis.fetch=async(url,init)=>{calls.push(JSON.parse(init.body).eventId);return new Response('',{status:calls.length===1?503:200});};
 await eventService.deliverPending();assert.deepEqual(calls,['evt_test','evt_test']);
 database.prepare("UPDATE mcp_deliveries SET state='pending',attempts=0,nextAttempt=0 WHERE id='delivery_retry'").run();
 let redirectCalls=0;
 globalThis.fetch=async(url,init)=>{redirectCalls++;assert.equal(init.redirect,'manual');return new Response(null,{status:307,headers:{Location:'https://example.com/redirected'}});};
 await eventService.deliverPending();assert.equal(redirectCalls,1);
 const redirected=database.prepare("SELECT state,lastError FROM mcp_deliveries WHERE id='delivery_retry'").get();
 assert.equal(redirected.state,'failed');assert.equal(redirected.lastError,'webhook 307');
 database.prepare("UPDATE mcp_deliveries SET state='pending',attempts=0,nextAttempt=0 WHERE id='delivery_retry'").run();
 globalThis.fetch=async()=>new Response('',{status:410});await eventService.deliverPending();
 assert.equal(database.prepare("SELECT state FROM mcp_deliveries WHERE id='delivery_retry'").get().state,'failed');
 assert.equal(database.prepare('SELECT active FROM mcp_subscriptions WHERE id=?').get(id).active,0);
 assert(database.prepare("SELECT message FROM events WHERE taskId=? AND message LIKE '自动通知%' ").get(pending.id));
});
const uploadRequest=()=>new Request('https://desk.example/files?name=source.txt',{method:'POST',body:bytes,headers:{'content-length':String(bytes.length),'x-content-sha256':checksum,'content-type':'text/plain'}});
const uploadFiles=id=>database.prepare("SELECT * FROM files WHERE taskId=? AND role='input'").all(id);
const uploadEvents=id=>database.prepare("SELECT * FROM events WHERE taskId=? AND message LIKE '已上传原始资料：%'").all(id);
await test('upload log failure rolls back metadata and revision; retry saves readable bytes once',async()=>{
 const pending=await svc.createTask('upload-tests',{type:'general',title:'Upload log failure'},'upload-log-failure');
 const before=new Set(objects.keys());
 database.exec("CREATE TEMP TRIGGER fail_upload_log BEFORE INSERT ON events WHEN NEW.message LIKE '已上传原始资料：%' BEGIN SELECT RAISE(ABORT, 'injected upload log failure'); END;");
 try{await assert.rejects(svc.upload('upload-tests',pending,uploadRequest()),/injected upload log failure/);}
 finally{database.exec('DROP TRIGGER fail_upload_log');}
 assert.equal(uploadFiles(pending.id).length,0);assert.equal(uploadEvents(pending.id).length,0);
 assert.equal((await svc.task('upload-tests',pending.id)).inputRevision,0);assert.deepEqual(new Set(objects.keys()),before);
 const saved=await svc.upload('upload-tests',pending,uploadRequest());
 const retry=await svc.upload('upload-tests',await svc.task('upload-tests',pending.id),uploadRequest());
 assert.deepEqual(retry,{fileId:saved.fileId,duplicate:true});
 assert.equal(uploadFiles(pending.id).length,1);assert.equal(uploadEvents(pending.id).length,1);
 assert.equal((await svc.task('upload-tests',pending.id)).inputRevision,1);assert.equal(objects.size,before.size+1);
 assert.deepEqual(new Uint8Array(await (await svc.download('upload-tests',saved.fileId)).arrayBuffer()),bytes);
});
await test('committed upload needs no follow-up read and duplicate retains readable bytes',async()=>{
 const pending=await svc.createTask('upload-tests',{type:'general',title:'Upload commit boundary'},'upload-commit-boundary');
 const db=globalThis.__env.DB,originalBatch=db.batch;
 db.batch=async ops=>{const result=await originalBatch(ops);failReads=true;return result;};
 let saved;
 try{saved=await svc.upload('upload-tests',pending,uploadRequest());}
 finally{failReads=false;db.batch=originalBatch;}
 assert.equal(saved.size,bytes.length);assert.equal(saved.sha256,checksum);
 assert.equal(uploadFiles(pending.id).length,1);assert.equal(uploadEvents(pending.id).length,1);
 assert.equal((await svc.task('upload-tests',pending.id)).inputRevision,1);
 assert.deepEqual(await svc.upload('upload-tests',pending,uploadRequest()),{fileId:saved.fileId,duplicate:true});
 assert.deepEqual(new Uint8Array(await (await svc.download('upload-tests',saved.fileId)).arrayBuffer()),bytes);
 assert.equal(uploadEvents(pending.id).length,1);assert.equal((await svc.task('upload-tests',pending.id)).inputRevision,1);
});
await test('task status conflict removes unregistered object without revision or upload history',async()=>{
 const pending=await svc.createTask('upload-tests',{type:'general',title:'Upload status conflict'},'upload-status-conflict');
 database.prepare("UPDATE tasks SET status='archived' WHERE id=?").run(pending.id);
 const before=new Set(objects.keys());
 await assert.rejects(svc.upload('upload-tests',pending,uploadRequest()),e=>e instanceof svc.HttpError&&e.status===409);
 assert.equal(uploadFiles(pending.id).length,0);assert.equal(uploadEvents(pending.id).length,0);
 assert.equal((await svc.task('upload-tests',pending.id)).inputRevision,0);assert.deepEqual(new Set(objects.keys()),before);
});
console.log(`${count} contract checks passed; isolated SQLite/R2 only. Hosted gateway/OAuth not simulated.`);

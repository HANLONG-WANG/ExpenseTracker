import * as service from '@/lib/service';
export const dynamic='force-dynamic';

// The reference handoff originally omitted the deployment's mobile routes.
async function handle(request:Request){
 try{
  const path=new URL(request.url).pathname.split('/').slice(3).map(decodeURIComponent);
  const [root,id,action,uploadId,artifactId,index]=path;
  const post=request.method==='POST';
  const {owner,device}=await service.auth(request);
  const json=(data:unknown)=>Response.json(data,{headers:{'Cache-Control':'private, no-store'}});
  if(root==='files'&&id&&!action&&!post)return service.download(owner,id,new URL(request.url).searchParams.has('preview'));
  if(root!=='tasks')throw new service.HttpError(404,'未知接口');
  if(!id)return json(post?await service.createTask(owner,await service.jsonBody(request),request.headers.get('idempotency-key')||''):{tasks:await service.listTasks(owner)});
  const t=await service.task(owner,id);
  if(!action&&!post)return json(await service.detail(owner,id));
  if(action==='files'&&post)return json(await service.upload(owner,t,request));
  if(action==='submit'&&post)return json(service.isTravel(t)?await service.sealTravel(owner,t,await service.jsonBody(request)):await service.changeStatus(owner,t,'queued',''));
  if(action==='ack'&&post&&service.isTravel(t)){
   const a=await service.jsonBody(request);
   service.assert(['imported','failed'].includes(a.status)&&await service.sql("SELECT id FROM results WHERE owner=? AND taskId=? AND id=? AND state='ready'",owner,id,a.resultId).first(),'结果身份不符');
   const saved=await service.sql("INSERT OR IGNORE INTO travel_ack VALUES(?,?,?,?,?)",owner,id,a.resultId,a.status,service.now()).run();
   if(saved.meta.changes)await service.log(owner,id,a.status==='imported'?'手机已导入旅行结果':'手机导入失败');
   return json({ok:true});
  }
  if(device)throw new service.HttpError(403,'该操作需要工作台授权');
  if(action==='travel-results'&&service.isTravel(t)){
   if(!uploadId&&post)return json(await service.beginTravelResult(owner,t,await service.jsonBody(request)));
   if(uploadId&&!post)return json(await service.getTravelUpload(owner,t,uploadId));
   if(uploadId&&artifactId==='complete'&&post)return json(await service.completeTravelResult(owner,t,uploadId));
   if(uploadId&&artifactId&&index&&post){
    const n=Number(request.headers.get('content-length'));
    service.assert(n>0&&n<=1000000,'分片大小超限',413);
    const bytes=new Uint8Array(await request.arrayBuffer());
    service.assert(bytes.length===n,'分片长度不符');
    return json(await service.putTravelResultPart(owner,t,uploadId,artifactId,Number(index),Number(request.headers.get('x-part-offset')),bytes,request.headers.get('x-content-sha256')||''));
   }
  }
  if(action==='status'&&post){const b=await service.jsonBody(request);return json(await service.changeStatus(owner,t,b.status,b.note||''));}
  if(action==='results'&&post&&!uploadId)return json(await service.submitResult(owner,t,await service.jsonBody(request)));
  if(action==='results'&&post&&artifactId==='publish')return json(await service.publishResult(owner,t,uploadId));
  throw new service.HttpError(404,'未包含在本交接工程的接口');
 }catch(e){
  if(e instanceof service.HttpError)return Response.json({error:e.message,code:e.code},{status:e.status});
  return Response.json({error:'请求无法完成，请核对资料与修订'}, {status:422});
 }
}
export const GET=handle;
export const POST=handle;

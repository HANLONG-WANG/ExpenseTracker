package com.yohaku.expensetracker

import android.content.ContextWrapper
import android.graphics.*
import android.graphics.pdf.PdfDocument
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.backup.openYohakuDatabase
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.domain.model.Currency
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import java.io.*
import java.net.*

class TripCloudTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val out get()=File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?:context.cacheDir.path,"travel-f-wire").apply{mkdirs()}
    class Desk(val remoteId:String="synthetic",val fixture:TravelSeal?=null):CloudCredentials{
        private val config=CloudConnectionConfig("test","https://travel.invalid","fixture","fixture","OAI-Sites-Authorization",1)
        override val connection=MutableStateFlow<CloudConnectionInfo?>(CloudConnectionInfo(config.baseUrl,config.id,1,true,false))
        override suspend fun credentials()=config
        override suspend fun save(config:CloudConnectionConfig){check(config==this.config)}
        override suspend fun clear()=error("isolated")
        override suspend fun markBound(){connection.value=CloudConnectionInfo(config.baseUrl,config.id,1,true,false)}
        override suspend fun markNeedsReconnect()=error("isolated")
        var remote=CloudTask(remoteId,"general","uploading",0,emptyList(),emptyList(),emptyList())
        val calls=mutableListOf<String>()
        val files=mutableMapOf<String,ByteArray>()
        var stop=true
        var loseSubmitResponse=false
        var supported=false
        var acks=0
        val profile=TravelProfile(1,listOf(1),listOf(1),listOf(1),listOf("ANSWER","PLAN","PACKAGE"),listOf("SOURCE","TRIP","GENERATED"),
            200,100000000,24000000,96,1000000,"24h incomplete uploads",true)
        fun api(config:CloudConnectionConfig)=CloudApi(config.baseUrl,config){url->object:HttpURLConnection(url){
            init{calls+=url.path.substringAfterLast('/')}
            private val body=ByteArrayOutputStream()
            private val binary=url.path.startsWith("/api/v1/files/")
            private val response by lazy{
                if(binary)files.getValue(url.path.substringAfterLast('/')) else {
                    val json=when(url.path.substringAfterLast('/')){
                        "types"->if(supported)buildJsonObject{put("profiles",buildJsonObject{put(TRAVEL_PROFILE,encoded(profile))})}else buildJsonObject{}
                        "tasks"->{remote=remote.copy(context=commandJson.parseToJsonElement(body.toString("UTF-8")).jsonObject["context"]!!.jsonObject);encoded(remote)}
                        "files"->{
                            if(stop&&remote.files.size==3)throw IOException("interrupted")
                            val name=URLDecoder.decode(url.query.substringAfter('='),"UTF-8")
                            val key=fixture?.files?.single{it.name==name}?.fileId?:"input"+remote.files.size
                            check(remote.files.none{it.name==name})
                            files[key]=body.toByteArray()
                            val f=CloudFile(key,"input",name,body.size().toLong(),getRequestProperty("X-Content-SHA256")!!,getRequestProperty("Content-Type"))
                            remote=remote.copy(files=remote.files+f,inputRevision=remote.inputRevision+1)
                            buildJsonObject{put("fileId",key)}
                        }
                        "submit"->{
                            if(body.size()==0)remote=remote.copy(status="queued")
                            else {
                                val r=commandJson.decodeFromString<SealRequest>(body.toString("UTF-8"))
                                val raw=TravelSeal(remote.id,r.submissionId,r.expectedInputRevision,r.expectedFiles,"")
                                val seal=raw.copy(inputSetHash=digest(JsonObject(encoded(raw).jsonObject-"inputSetHash")))
                                remote=remote.copy(status="queued",travelSeal=seal)
                                if(loseSubmitResponse)throw IOException("submit response lost")
                            }
                            encoded(remote)
                        }
                        "ack"->{acks++;buildJsonObject{}}
                        remoteId->encoded(remote)
                        else->error(url.path)
                    }
                    json.toString().toByteArray()
                }
            }
            override fun connect(){}
            override fun disconnect(){}
            override fun usingProxy()=false
            override fun getResponseCode()=200
            override fun getContentType()=if(binary)"application/octet-stream" else "application/json"
            override fun getHeaderField(name:String)=when(name){
                "X-Content-SHA256"->remote.files.single{it.id==url.path.substringAfterLast('/')}.sha256
                "Content-Length"->response.size.toString()
                else->null
            }
            override fun getOutputStream()=body
            override fun getInputStream()=response.inputStream()
        }}
        fun ready(answer:TravelAnswer)=ready(wire(answer))
        fun ready(bytes:ByteArray){
            val file=CloudFile("json","result","travel-result.json",bytes.size.toLong(),com.yohaku.expensetracker.data.command.sha256(bytes.decodeToString()))
            files[file.id]=bytes
            remote=remote.copy(status="ready",files=remote.files+file,results=listOf(CloudResult("r1",1,remote.inputRevision,file.id,"ready",false,CloudValidation(emptyList(),emptyList()))))
        }
    }

    @Test fun createStayAndSelectRoute()=runBlocking<Unit>{
        val dir=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(dir,"test.db").path)
        val ledger=LedgerRepository(db,mediaRoot=File(dir,"attachments"))
        val repo=TravelRepository(ledger)
        try{
            val b=ledger.createBook("旅",Currency.JPY)
            ledger.setActivityMode(b,true)
            val d="2030-02-10"
            val end="2030-02-13"
            val zone="Asia/Tokyo"
            fun step(id:String,name:String,input:JsonElement)=CommandStep(id,name,1,input.jsonObject)
            suspend fun propose(req:TravelRequest,steps:List<CommandStep>,edit:TravelEdits=TravelEdits()):ImportReview{
                val inputs=if(req.orders.isEmpty())emptyList()else listOf(source(File(dir,"order.txt").apply{writeText("予約")}, "order.txt","text/plain").let{it.copy(meta=it.meta.copy(sourceUid="order-proof"))})
                val upload=repo.outbound(context,req,inputs,dir)
                val c=upload.context
                val plan=CommandPlan("yohaku.command-plan",1,newKey(),b,c.catalogDigest,c.contextDigest,steps=steps)
                val answer=TravelAnswer("yohaku.travel-result",1,"PLAN",c.submissionId,"task",4,"hash",b,req.target?.tripUuid,null,
                    c.catalogDigest,c.contextDigest,plan.plan_id,"冬の旅",emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),plan)
                val opt=ImportOptions(b,if(req.target==null)ImportMode.RESTORE else ImportMode.MERGE,req.target)
                val files=inputs.map{CloudTransferEntity("local",0,it.meta.name,it.file.path,it.meta.bytes,it.meta.sha256,it.meta.mime)}
                return repo.trialImport(repo.planProposal(TravelAuthorization(c,upload.baseline,c.sources),answer,edit,files,opt))
            }
            val req=TravelRequest(b,null,"冬の旅","予定","PLAN","PLAN","ja")
            val booking=encoded(CommandRef("inn","booking"))
            val steps=listOf(
                step("start","trip.create",encoded(CreateJourney("冬の旅",null,null,zone))),
                step("a","node.save",encoded(SuggestStop("小樽",d,"09:37",60))),
                step("b","node.save",encoded(SuggestStop("札幌",d,"12:00",60))),
                step("inn","booking.save",encoded(SuggestOrder("宿","STAY",Stamp(d,"15:00",zone),Stamp(end,"10:00",zone)))),
                step("check","checkItem.save",encoded(SuggestCheck("部屋を確認",order=booking))),
                step("alert","reminder.save",encoded(SuggestAlert(booking,15,"stay"))))
            assertTrue(runCatching{propose(req,steps)}.isFailure)
            val dates=TravelEdits(inputs=mapOf("start" to encoded(CreateJourney("冬の旅",d,end,zone)).jsonObject))
            val guide=propose(req,listOf(steps[0],
                step("first","node.save",encoded(SuggestStop("第一天","2030-01-01"))),
                step("second","node.save",encoded(SuggestStop("次日","2030-01-02",dayNumber=2))),
                step("more","node.save",encoded(SuggestStop("旅期外","",dayNumber=9))),
                step("later","node.save",encoded(SuggestStop("未定","")))),dates)
            assertEquals(d,guide.after.plan.nodes.single{it.title=="第一天"}.date)
            assertEquals("2030-02-11",guide.after.plan.nodes.single{it.title=="次日"}.date)
            assertEquals(2,guide.after.plan.nodes.count{it.date.isBlank()})
            val short=propose(req,steps,dates.copy(excluded=setOf("inn")))
            assertTrue(short.after.prep.items.isEmpty()&&short.after.prep.rules.isEmpty())
            val reduced=repo.applyImport(short)
            val keptOnly=repo.state(b,reduced.activity)
            assertTrue(keptOnly.plan.orders.isEmpty()&&keptOnly.prep.items.isEmpty()&&keptOnly.prep.rules.isEmpty())
            repo.undoExchange(reduced)
            assertNull(repo.details(b,reduced.activity))
            val restored=repo.applyImport(propose(req,steps,dates))
            val state=repo.state(b,restored.activity)
            assertEquals(3,state.plan.orders.single().stay!!.nights.size)
            assertFalse(state.prep.enabled)
            val (a,z)=state.plan.stops(d).take(2)
            val route=req.copy(target=state.trip,goal="ROUTE",from=a.id,to=z.id,dates=setOf(d),stops=setOf(a.id,z.id))
            val choice=listOf(step("r","route.save",encoded(SuggestRoute(JsonPrimitive(a.id),JsonPrimitive(z.id),"TRAIN","快速",
                minutes=33,fare=TravelPrice(980,"JPY")))),step("choose","route.select",encoded(SelectRoute(CommandRef("r","route")))))
            val review=propose(route,choice)
            val applied=repo.applyImport(review)
            val changed=repo.state(b,restored.activity)
            assertEquals(980L,changed.plan.total().total)
            assertEquals(state.plan.orders,changed.plan.orders)
            assertEquals(33,changed.plan.moves.single{it.active}.ride)
            val unpriced=listOf(step("r","route.save",encoded(SuggestRoute(JsonPrimitive(a.id),JsonPrimitive(z.id),"WALK","徒歩",minutes=38))),choice.last())
            val route2=propose(route.copy(target=changed.trip),unpriced)
            val item=route2.differences.single{it.key.startsWith("route/")}
            val decline=propose(route.copy(target=changed.trip),unpriced,TravelEdits(choices=mapOf(item.key to false)))
            assertTrue(decline.nothingSelected)
            assertEquals(980L,decline.after.plan.total().total)
            assertEquals(33,decline.after.plan.moves.single{it.active}.ride)
            val replaced=repo.applyImport(route2)
            assertEquals(0L,repo.state(b,restored.activity).plan.total().total)
            repo.undoExchange(replaced)
            assertEquals(980L,repo.state(b,restored.activity).plan.total().total)
            repo.undoExchange(applied)
            assertTrue(repo.state(b,restored.activity).plan.moves.none{it.active})
            val before=repo.state(b,restored.activity)
            val inn=before.plan.orders.single()
            val supplement=req.copy(target=before.trip,goal="ORDER",orders=setOf(inn.id))
            val proofSteps=listOf(step("proof","booking.attach",encoded(AttachOrder(inn.id,"order-proof"))))
            val keep=TravelEdits(keep=setOf("order-proof"))
            val skipped=propose(supplement,proofSteps,keep.copy(choices=mapOf("asset/order-proof" to false)))
            assertTrue(skipped.differences.toString(),skipped.nothingSelected)
            val attached=repo.applyImport(propose(supplement,proofSteps,keep))
            val kept=repo.state(b,restored.activity).plan.orders.single()
            assertEquals(inn,kept.copy(assets=emptyList()))
            assertEquals(1,kept.assets.size)
            repo.undoExchange(attached)
            db.verifyTravel()
        }finally{db.close();dir.deleteRecursively()}
    }

    @Test fun scopedOperationsPreviewAndUndo()=runBlocking<Unit>{
        val dir=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(dir,"test.db").path)
        val ledger=LedgerRepository(db,mediaRoot=File(dir,"attachments"))
        val repo=TravelRepository(ledger)
        try{
            val b=ledger.createBook("旅",Currency.JPY)
            ledger.setActivityMode(b,true)
            val d="2030-02-10"
            val a=ledger.saveActivity(b,"北海道",d,"2030-02-12",null)
            require(repo.commit(repo.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",guests=1))))
            val item=CheckItem("靴")
            repo.savePrep(repo.state(b,a).trip,Preparation(listOf(item)))
            suspend fun run(action:String,input:JsonElement,ids:Set<String> = emptySet()):ExchangeRow{
                val t=repo.dao.trip(b,a)!!
                val auth=repo.outbound(context,TravelRequest(b,t,"確認","確認",action,"PLAN","ja",setOf(d),authorized=ids),emptyList(),dir)
                val c=auth.context
                val plan=CommandPlan("yohaku.command-plan",1,newKey(),b,c.catalogDigest,c.contextDigest,steps=listOf(CommandStep("s",action,1,input.jsonObject)))
                val answer=TravelAnswer("yohaku.travel-result",1,"PLAN",c.submissionId,"task",4,"hash",b,t.tripUuid,null,
                    c.catalogDigest,c.contextDigest,plan.plan_id,"変更",emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),plan)
                val opt=ImportOptions(b,ImportMode.MERGE,t)
                val r=repo.actionReview(TravelAuthorization(c,auth.baseline,emptyList()),answer,TravelEdits(),opt)
                assertEquals(t,repo.dao.trip(b,a))
                return repo.applyImport(r)
            }
            val check=run("checkItem.complete",encoded(CompleteItem(item.id,1)),setOf(item.id))
            assertTrue(repo.state(b,a).prep.items.single().done)
            repo.undoExchange(check)
            assertFalse(repo.state(b,a).prep.items.single().done)
            val close=run("trip.setEnabled",encoded(EnableJourney(false)))
            assertFalse(repo.dao.trip(b,a)!!.enabled)
            repo.undoExchange(close)
            val dates=run("trip.reschedule",encoded(AdjustDates("2031-01-01","2031-01-03")))
            assertEquals("2031-01-01",repo.state(b,a).plan.days.first().date)
            repo.undoExchange(dates)
            assertEquals(d,repo.state(b,a).plan.days.first().date)
            val guest=repo.dao.members(b,a).last()
            val cost=run("companion.save",encoded(IndependentCost(guest.uid,"昼食",d,TravelPrice(900,"JPY"),900)))
            assertEquals(900L,ledger.snapshot(ledger.dao.book(b)!!).first().sharedPayments.single().amountMinor)
            repo.undoExchange(cost)
            assertTrue(ledger.snapshot(ledger.dao.book(b)!!).first().sharedPayments.isEmpty())
            db.verifyTravel()
        }finally{db.close();dir.deleteRecursively()}
    }

    private suspend fun resumeInterruptedUpload(cloud:CloudRepository,desk:Desk,local:String){
        desk.stop=false
        desk.loseSubmitResponse=true
        assertTrue(runCatching{cloud.transferPending(local)}.exceptionOrNull() is IOException)
        val sealed=desk.remote
        assertEquals(6,sealed.files.size)
        assertNotNull(sealed.travelSeal)
        desk.loseSubmitResponse=false
        cloud.transferPending(local)
        assertEquals(sealed,desk.remote)
        assertEquals(1,desk.calls.count{it=="submit"})
    }

    private suspend fun undoKeepingLocalChanges(repo:TravelRepository,b:String,a:String,other:Stop){
        val active=repo.state(b,a)
        repo.savePrep(active.trip,Preparation(listOf(CheckItem("傘",packed=1))))
        val edited=repo.state(b,a)
        val later=other.copy(time="13:15")
        assertTrue(repo.applyPlan(repo.previewPlan(edited,edited.plan.insert(later))))
        val beforeUndo=repo.state(b,a).trip.revision
        repo.undoExchange(repo.exchanges(b).first().first())
        val undone=repo.state(b,a)
        assertTrue(undone.trip.revision>beforeUndo)
        assertEquals("13:15",undone.plan.nodes.single{it.id==other.id}.time)
        assertEquals("09:37",undone.plan.nodes.first().time)
        assertTrue(undone.prep.items.single().done)
    }

    @Test fun selectedPageSealResumeClaimApplyUndo()=runBlocking<Unit>{
        val dir=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(dir,"test.db").path)
        val ledger=LedgerRepository(db,mediaRoot=File(dir,"attachments"))
        val repo=TravelRepository(ledger)
        val desk=Desk()
        val cloud=CloudRepository(object:ContextWrapper(context){override fun getFilesDir()=dir},ledger,desk,desk::api,{},{})
        try{
            val b=ledger.createBook("合成",Currency.JPY)
            ledger.setActivityMode(b,true)
            val date="2030-02-10"
            val a=ledger.saveActivity(b,"小樽",date,"2030-02-11",null)
            require(repo.commit(repo.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            val hidden=repo.saveFound(b,FoundPlace("synthetic",PlaceFields("函館山"),PlaceExtra(credits=listOf("Fixture"))),repo.state(b,a).trip)
            val state=repo.state(b,a)
            val n=Stop(date=date,title="函館山",place=hidden.id,revision=hidden.currentRevisionId,time="09:37",minutes=60,mode="FLEX",note="PRIVATE")
            val other=Stop(date="2030-02-11",title="PRIVATE",time="12:00")
            require(repo.applyPlan(repo.previewPlan(state,state.plan.insert(n).insert(other))))
            val t=repo.state(b,a).trip
            val doc=PdfDocument()
            repeat(2){i->
                val page=doc.startPage(PdfDocument.PageInfo.Builder(100,100,i+1).create())
                page.canvas.drawColor(if(i==0)Color.GREEN else Color.RED)
                page.canvas.drawRect(50f,0f,100f,100f,Paint().apply{color=Color.BLUE})
                doc.finishPage(page)
            }
            val pdf=File(dir,"private.pdf");pdf.outputStream().use{doc.writeTo(it)};doc.close()
            val original=IncomingFile("private.pdf","application/pdf",pdf,pdf.length(),com.yohaku.expensetracker.data.cloud.sha256(pdf))
            val go=original.pages().first().copy(crop=listOf(0,0,500,1000))
            val note=File(dir,"note.txt").apply{writeText("本人选择的文字")}
            val sources=preparePages(listOf(go),dir)+source(note,"request.txt","text/plain")
            val req=TravelRequest(b,t,"小樽","修改运河时间","PLAN","PLAN","ja",setOf(date),setOf(n.id))
            val upload=repo.outbound(context,req,sources,dir)
            assertFalse(commandJson.encodeToString(upload.context).contains("PRIVATE"))
            assertTrue(runCatching{cloud.prepareTravel(upload)}.isFailure)
            assertTrue(db.cloudDao().tasks(b).first().isEmpty())
            desk.supported=true
            val local=cloud.prepareTravel(upload)
            assertTrue(runCatching{cloud.advance(local)}.isFailure)
            assertEquals(3,desk.remote.files.size)
            resumeInterruptedUpload(cloud,desk,local)
            val image=desk.files.getValue(desk.remote.files.single{it.mime=="image/png"}.id)
            val raster=BitmapFactory.decodeByteArray(image,0,image.size)
            assertEquals(2*raster.width,raster.height)
            assertEquals(Color.GREEN,raster.getPixel(100,100));raster.recycle()
            desk.remote=desk.remote.copy(status="needs_info")
            cloud.supplementTravel(repo.outbound(context,req.copy(supplement=local),listOf(source(note,"more.txt","text/plain")),dir))
            cloud.advance(local)
            val sub=db.exchangeDao().latest(local)!!
            assertEquals(upload.context.submissionId,sub.previous)
            assertEquals(8,sub.revision)
            val c=upload.context
            val alias=c.trip!!.nodes.single().title
            assertNotEquals(n.title,alias)
            val step=CommandStep("s1","node.save",1,encoded(SuggestStop(alias,date,"11:30",60,n.id)).jsonObject)
            val plan=CommandPlan("yohaku.command-plan",1,newKey(),b,c.catalogDigest,c.contextDigest,steps=listOf(step))
            val result=TravelAnswer("yohaku.travel-result",1,"PLAN",sub.submissionId,desk.remote.id,sub.revision!!,sub.inputHash!!,b,
                t.tripUuid,null,c.catalogDigest,c.contextDigest,plan.plan_id,"运河",emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),plan)
            assertTrue(runCatching{result.copy(inputRevision=6).validate(sub,desk.remote)}.isFailure)
            File(out,"echo-plan.json").writeBytes(wire(result))
            desk.ready(result)
            val received=cloud.receiveTravel(cloud.claim(local))
            assertEquals(received,cloud.receiveTravel(cloud.claim(local)))
            val review=cloud.travelReview(received)
            assertEquals("09:37",repo.state(b,a).plan.nodes.first().time)
            cloud.confirmTravel(received,review)
            val appliedPlan=repo.state(b,a).plan.nodes.first()
            assertEquals("11:30",appliedPlan.time)
            assertEquals(n.title,appliedPlan.title)
            val echo=File(out,"echo.txt")
            echo.writeText("PLAN  ${n.title} ${n.time} → $alias → ${appliedPlan.title} ${appliedPlan.time}\n")
            assertTrue(runCatching{cloud.confirmTravel(received,review)}.isFailure)
            cloud.sendPendingAcks();cloud.sendPendingAcks()
            assertEquals(1,desk.acks)
            undoKeepingLocalChanges(repo,b,a,other)
            assertEquals("UNDONE",cloud.receiveTravel(cloud.claim(local)).state)
            val selected=stageIncoming(dir,newKey(),listOf(MediaSource("go.png","image/png"){image.inputStream()}))
            val proof=repo.adopt(selected,FileTarget(b,a,tripUuid=t.tripUuid,kind="TICKET")).single()
            val station=repo.savePlace(b,null,PlaceFields("海辺公園"),Preference(),Tags(),addTo=a)
            val beforeEdit=repo.state(b,a)
            val cafe=Stop(date=date,title="珈琲",time="15:00")
            val remove=Stop(date=date,title="旧展示",time="17:00")
            val locked=Stop(date=other.date,title="固定",time="09:00",locked=true)
            val oldRoute=Move(n.id,cafe.id,mode="BUS",minutes=10)
            val cost=Cost(oldRoute.id,"バス",Quote(TravelPrice(1200,"JPY")).allocate(listOf(repo.dao.members(b,a).first().id),repo.dao.members(b,a).first().id))
            check(repo.applyPlan(repo.previewPlan(beforeEdit,beforeEdit.plan.insert(cafe).insert(remove).insert(locked).withMove(oldRoute).price(cost,oldRoute.id))))
            val packet=repo.outbound(context,req.copy(target=repo.state(b,a).trip,mode="PACKAGE",placeVersions=setOf(station.currentRevisionId),
                dates=setOf(date,other.date),stops=setOf(n.id,cafe.id,remove.id,locked.id,other.id),
                scope=TripScope(assets=setOf(proof.id),originalsConfirmed=true)),emptyList(),File(dir,"package").apply{mkdirs()})
            for((key,u) in listOf("package" to packet,"plan" to upload)){
                val target=File(out,key).apply{mkdirs()}
                File(target,"request.json").writeBytes(wire(buildJsonObject{put("title",u.title);put("instructions",u.request);put("type","general")
                    put("context",buildJsonObject{
                        put("yohaku_protocol","yohaku.command-task");put("protocol_version",1);put("purpose","travel");put("profile",TRAVEL_PROFILE)
                        put("book_id",b);put("submission_id",u.context.submissionId);put("context_digest",u.context.contextDigest)
                        put("catalog_digest",u.context.catalogDigest);put("result_mode",u.context.mode);put("source_files",encoded(u.context.sources.map{it.name}))
                    })}))
                for(f in u.files)f.file.copyTo(File(target,f.meta.name),true)
            }
            val desk2=Desk("edit").apply{supported=true;stop=false}
            val edits=CloudRepository(object:ContextWrapper(context){override fun getFilesDir()=dir},ledger,desk2,desk2::api,{},{})
            val local2=edits.prepareTravel(packet)
            edits.advance(local2)
            val pc=packet.context
            val base=TripArchive.read(packet.files.single{it.meta.role=="TRIP"}.file,dir)
            run {
                val sent=base.work.nodes.single{it.id==n.id}.title
                assertNotEquals(n.title,sent)
                assertEquals(sent,pc.trip!!.nodes.single{it.uid==n.id}.title)
            }
            val revised=base.copy(manifest=base.manifest.copy(exportId=newKey(),baseRootHash=pc.baseRootHash),
                versions=base.versions.mapValues{(_,v)->v.copy(nodes=v.nodes.map{if(it.id==n.id)it.copy(time="14:30")else it})})
            val zip=File(dir,"change.yohaku-trip")
            val manifest=TripArchive.write(revised,zip)
            val changes=File(dir,"changes.json").apply{writeBytes(wire(TravelChanges(baseRootHash=base.manifest.rootHash,
                rootHash=manifest.rootHash,changed=listOf(n.id),summary=result.summary)))}
            fun artifact(role:String,file:File):ResultArtifact{
                val bytes=file.readBytes()
                val parts=bytes.indices.step(if(role=="TRIP")bytes.size/3 else bytes.size).mapIndexed{i,start->
                    val id=role+i
                    val part=bytes.copyOfRange(start,minOf(bytes.size,start+if(role=="TRIP")bytes.size/3 else bytes.size))
                    desk2.files[id]=part
                    val sha=com.yohaku.expensetracker.data.cloud.sha256(File(dir,id).apply{writeBytes(part)})
                    desk2.remote=desk2.remote.copy(files=desk2.remote.files+CloudFile(id,"travel_part",id,part.size.toLong(),sha))
                    ResultPart(i,id,start.toLong(),part.size.toLong(),sha)
                }
                return ResultArtifact(newKey(),role,file.name,file.length(),com.yohaku.expensetracker.data.cloud.sha256(file),parts)
            }
            val seal=desk2.remote.travelSeal!!
            desk2.ready(result.copy(taskId=desk2.remote.id,mode="PACKAGE",submissionId=pc.submissionId,inputRevision=seal.inputRevision,
                inputSetHash=seal.inputSetHash,catalog_digest=pc.catalogDigest,context_digest=pc.contextDigest,baseRootHash=pc.baseRootHash,
                plan_id=newKey(),plan=null,artifacts=listOf(artifact("TRIP",zip),artifact("CHANGES",changes))))
            val missing=desk2.files.remove("TRIP1")!!
            assertTrue(runCatching{edits.receiveTravel(edits.claim(local2))}.isFailure)
            assertTrue(db.exchangeDao().results(local2).first().isEmpty())
            desk2.files["TRIP1"]=missing
            desk2.files.remove("TRIP0") // already checked and cached
            val received2=edits.receiveTravel(edits.claim(local2))
            val proposed=edits.travelReview(received2)
            assertEquals("09:37",repo.state(b,a).plan.nodes.first().time)
            edits.confirmTravel(received2,proposed)
            val after=repo.state(b,a)
            assertEquals("14:30",after.plan.nodes.first().time)
            assertEquals(n.title,after.plan.nodes.first().title)
            zip.copyTo(File(out,"echo-package.yohaku-trip"),true)
            changes.copyTo(File(out,"echo-changes.json"),true)
            echo.appendText("PACKAGE  ${n.title} ${n.time} → ${base.work.nodes.first().title} → ${after.plan.nodes.first().title} ${after.plan.nodes.first().time}\n")
            assertEquals("PRIVATE",after.plan.nodes.first().note)
            repo.undoExchange(repo.exchanges(b).first().first())
            assertEquals("09:37",repo.state(b,a).plan.nodes.first().time)
            db.verifyTravel()
            val reader=Desk("read").apply{supported=true;stop=false}
            val check=CloudRepository(object:ContextWrapper(context){override fun getFilesDir()=dir},ledger,reader,reader::api,{},{})
            val readonly=repo.outbound(context,req.copy(target=repo.state(b,a).trip,mode="ANSWER"),emptyList(),File(dir,"query").apply{mkdirs()})
            val query=check.prepareTravel(readonly)
            check.transferPending(query)
            val q=readonly.context
            val signed=reader.remote.travelSeal!!
            val empty=CommandPlan("yohaku.command-plan",1,newKey(),b,q.catalogDigest,q.contextDigest,steps=emptyList())
            reader.ready(result.copy(mode="ANSWER",taskId=reader.remoteId,submissionId=q.submissionId,inputRevision=signed.inputRevision,
                inputSetHash=signed.inputSetHash,catalog_digest=q.catalogDigest,context_digest=q.contextDigest,plan_id=empty.plan_id,plan=empty))
            val read=check.receiveTravel(check.claim(query))
            assertEquals("ANSWER",read.state)
            assertTrue(runCatching{check.travelReview(read)}.isFailure)
            assertEquals(read,check.receiveTravel(check.claim(query)))
            val drafts=TravelDrafts(object:ContextWrapper(context){override fun getFilesDir()=dir},b)
            drafts.save(packet)
            assertEquals(1,drafts.load().size)
            assertTrue(repo.commit(repo.preview(b,a,TripAction.PURGE)))
            assertTrue(drafts.load().isEmpty())
            assertTrue(db.cloudDao().pendingAcks().isEmpty())
            assertFalse(File(dir,"cloud/$local2").exists())
            db.verifyTravel()
        }finally{db.close();dir.deleteRecursively()}
    }
}

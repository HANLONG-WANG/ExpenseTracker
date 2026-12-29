package com.yohaku.expensetracker

import android.graphics.*
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.backup.openYohakuDatabase
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.travel.share.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.travel.*
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class TravelRepairTest{
    val app=InstrumentationRegistry.getInstrumentation().targetContext
    val out=File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?:app.cacheDir.path,"repair").apply{mkdirs()}
    private val zone="Asia/Tokyo"
    private val day="2030-02-10"
    private fun runTest(body:suspend TravelRepository.(String,String,File)->Unit)=runBlocking<Unit>{
        val root=File(app.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(app,File(root,"travel.db").path)
        val ledger=LedgerRepository(db,mediaRoot=File(root,"attachments"),travelCopies=TravelCopies(root))
        try{
            val b=ledger.createBook("冬",Currency.JPY)
            ledger.setActivityMode(b,true)
            val a=ledger.saveActivity(b,"北海道冬季旅行","2030-02-08","2030-02-15",null)
            val repo=TravelRepository(ledger)
            check(repo.commit(repo.preview(b,a,TripAction.SAVE,TripSettings(zone))))
            repo.body(b,a,root)
            db.verifyTravel()
        }finally{db.close();root.deleteRecursively()}
    }
    @Test fun ownedPreviewsFollowPermanentDeletion()=runTest{b,a,dir->
        val copies=ledger.travelCopies!!
        val log=File(out,"lifecycle.txt")
        log.writeText("Synthetic originals and previews in isolated storage\n")
        val second=ledger.saveActivity(b,"第二趟","2030-02-08","2030-02-15",null)
        check(commit(preview(b,second,TripAction.SAVE,TripSettings(zone))))
        val otherBook=ledger.createBook("春",Currency.JPY)
        val unrelated=File(copies.preview(otherBook,null),"keep").apply{writeText("other")}
        val bookOnly=File(copies.preview(b,null),"places").apply{writeText("pending")}
        suspend fun render(id:String,label:String):List<File>{
            val uuid=state(b,id).trip.tripUuid
            suspend fun attach(kind:String,source:MediaSource):Asset{
                val input=stageIncoming(dir,newKey(),listOf(source))
                return adopt(input,FileTarget(b,id,date=day,tripUuid=uuid,kind=kind)).single()
            }
            val ticket=attach("TICKET",MediaSource("ticket.txt","text/plain"){"Train $label".byteInputStream()})
            val photo=attach("PHOTO",MediaSource("canal.webp","image/webp"){app.resources.openRawResource(R.drawable.travel_magazine_canal)})
            val t=state(b,id).trip
            val scope=TripScope(assets=setOf(ticket.id,photo.id),originalsConfirmed=true)
            val file=File(copies.preview(t),"journey.yohaku-trip")
            writeTrip(t,scope,file,rememberExport=false)
            val product=publishLocal(app,t,PublicationChoice("magazine",true,setOf(day),emptySet(),emptySet(),
                listOf(Chapter.COVER,Chapter.PHOTO),scope.copy(assets=setOf(photo.id)),title="運河 $label"),copies.preview(t))
            val upload=outbound(app,TravelRequest(b,t,"冬","確認","PLAN","PACKAGE","ja",setOf(day),emptySet(),scope=scope),
                emptyList(),copies.preview(t))
            val packet=TripArchive.read(upload.files.single{it.meta.role=="TRIP"}.file,copies.preview(t))
            assertTrue(packet.blobs.values.any{it.length()<64&&it.readText()=="Train $label"})
            val original=ledger.mediaFile(ledger.dao.file(b,ticket.fileId!!)!!)
            val files=listOf(file,product.pdf,product.frozen.zip,original)+product.images+upload.files.map{it.file}+packet.blobs.values
            assertTrue(files.all{it.length()>0})
            log.appendText("$label · package ${file.length()} B, PDF ${product.pdf.length()} B, ${product.images.size} pages, original ${original.readText()}, shared photo ${photo.fileId}, ${files.size} paths\n")
            return files
        }
        val first=render(a,"A")
        val keep=render(second,"B")
        val sharedBlob=ledger.mediaFile(ledger.dao.allFiles().single{it.mime=="image/webp"})
        val shared=copies.handoff(listOf(first[1])).single()
        val external=first[0].copyTo(File(dir,"saved.yohaku-trip"))
        val incoming=TripArchive.read(external,copies.incoming()).blobs.values
        val unowned=listOf(shared,external,unrelated)+incoming
        val hashes=(keep+unowned+bookOnly+sharedBlob).associateWith{sha256(it)}
        fun unchanged(files:List<File>){files.forEach{assertEquals(it.name,hashes[it],sha256(it))}}
        val stale=preview(b,a,TripAction.PURGE)
        assertTrue(commit(preview(b,a,TripAction.CLOSE)))
        assertFalse(commit(stale))
        ledger.collectUnusedMedia()
        assertTrue(first.all{it.isFile})
        assertTrue(commit(preview(b,a,TripAction.PURGE)))
        assertTrue(first.none{it.exists()})
        unchanged(keep+unowned+bookOnly+sharedBlob)
        log.appendText("close and stale review kept A. Purge removed all A paths. B, shared original, unassigned extraction, share and saved package unchanged by SHA-256.\n")
        assertTrue(ledger.commitBookOperation(ledger.previewBookOperation(b,BookOperation.TRASH)))
        ledger.collectUnusedMedia()
        unchanged(keep+unowned+bookOnly+sharedBlob)
        // A non-directory in place of the owned root simulates a listing failure without changing permissions.
        val held=File(dir,"held")
        check(copies.owned.renameTo(held))
        copies.owned.writeText("blocked")
        val failure=runCatching{ledger.commitBookOperation(ledger.previewBookOperation(b,BookOperation.PURGE))}.exceptionOrNull()
        assertTrue(failure?.message?.contains("清理未完成")==true)
        assertNull(ledger.dao.storedBook(b))
        assertTrue(copies.owned.delete()&&held.renameTo(copies.owned))
        ledger.purgeExpired()
        assertTrue((keep+bookOnly+sharedBlob).none{it.exists()})
        unchanged(unowned)
        log.appendText("book trash kept B. Purge committed with visible cleanup failure: ${failure?.message}. Retry reclaimed B and book-only files. Unrelated book, pending extraction, share and external copy retain their hashes.\n")
        check(shared.parentFile!!.setLastModified(1L))
        check(copies.owned.setLastModified(1L))
        copies.expire(1000L)
        assertFalse(shared.exists())
        unchanged(unowned-shared)
    }

    @Test fun referenceScheduling()=runTest{other,activity,dir->
        // Recreate only the synthetic identities in the Android request archived by the
        // reference service. The server-issued seal and downloaded result stay byte-exact.
        val assets=InstrumentationRegistry.getInstrumentation().context.assets
        fun fixture(label:String)=assets.open("travel/reference-$label.json").use{it.readBytes()}
        val archived=commandJson.decodeFromString<TravelContext>(fixture("context").decodeToString())
        val signed=commandJson.decodeFromString<TravelSeal>(fixture("seal").decodeToString())
        val response=fixture("answer")
        val answer=commandJson.decodeFromString<TravelAnswer>(response.decodeToString())
        val trip=archived.trip!!
        val b=archived.book_id
        val a=trip.activityId
        ledger.dao.putBook(ledger.dao.book(other)!!.copy(id=b))
        ledger.setActivityMode(b,true)
        ledger.dao.putActivity(ledger.dao.activity(other,activity)!!.copy(bookId=b,id=a))
        check(commit(preview(b,a,TripAction.SAVE,TripSettings(zone))))
        dao.save(state(b,a).trip.copy(tripUuid=trip.tripUuid))
        suspend fun saved(version:String,fields:PlaceFields):Place{
            val place=savePlace(b,null,fields,Preference(note="窓側"),Tags(),addTo=a)
            val rev=places.pinned(b,listOf(place.currentRevisionId)).single()
            places.insert(rev.copy(id=version,seq=2))
            places.insert(places.sources(b,rev.id).map{it.copy(revisionId=version)})
            return place.copy(currentRevisionId=version).also{places.save(it)}
        }
        val shop=saved("a951e29f-4c7b-4b9b-b3ec-8baa45bc7f1b",PlaceFields("雪灯工房",address="小樽市色内 1",latE7=431980000,lngE7=1410020000))
        val cafe=saved("8ccff176-6195-40a8-90a7-042bed065240",PlaceFields("運河珈琲",address="小樽市港町 2",latE7=431990000,lngE7=1410010000))
        val refs=setOf(shop.currentRevisionId,cafe.currentRevisionId)
        val prior=state(b,a)
        val kept=Stop(title="KEEP",date=day,time="17:00")
        check(applyPlan(previewPlan(prior,prior.plan.insert(kept))))
        val t=state(b,a).trip
        val request=TravelRequest(b,t,"安排","把这两家排进第三天","PLAN","PLAN","zh",setOf(day),
            scope=TripScope(fields=refs.associateWith{setOf("name","address","coordinates")}),placeVersions=refs)
        val draft=outbound(app,request,emptyList(),dir)
        val body=draft.context.copy(submissionId=archived.submissionId,asOfDate=archived.asOfDate)
        val c=body.copy(contextDigest=body.digestValue())
        assertArrayEquals(fixture("context"),wire(c))
        val u=draft.copy(context=c,files=draft.files.map{f->
            if(f.meta.name!="yohaku-travel-context-v1.json")f else{
                f.file.writeBytes(wire(c))
                source(f.file,f.meta.name,f.meta.mime,"GENERATED")
            }
        })
        val local=object:android.content.ContextWrapper(app){override fun getFilesDir()=dir}
        val desk=TripCloudTest.Desk(signed.taskId,signed).apply{supported=true;stop=false}
        val cloud=CloudRepository(local,ledger,desk,desk::api,{},{})
        val job=cloud.prepareTravel(u)
        cloud.transferPending(job)
        val seal=desk.remote.travelSeal!!
        val target=File(out,"reference").apply{mkdirs()}
        File(target,"request.json").writeText(db.cloudDao().task(job)!!.requestJson)
        for(f in desk.remote.files)File(target,f.name).writeBytes(desk.files.getValue(f.id))
        assertTrue(c.trip!!.nodes.isEmpty()&&c.trip.fields.size==6)
        val text=wire(c).decodeToString()
        for(s in listOf(shop.id,cafe.id,"窓側","KEEP"))assertFalse(s in text)
        assertEquals(signed,seal)
        val record=File(out,"r1.txt")
        val foreign=savePlace(other,null,PlaceFields("別帳簿"),Preference(),Tags())
        val original=answer.plan!!.steps
        val submission=db.exchangeDao().latest(job)!!
        // Previously sealed v1 tasks support a preceding place.save only, even when
        // their context carried fields. Do not reinterpret their original authority.
        val legacy=TravelRegistry.forSubmission(c.copy(catalogDigest="39b9e863fca049cb7733f5204a48cb40f5bdc294770c97e18095d21029b0e8eb"))
        val create=CommandStep("p","place.save",1,encoded(SuggestLocation("別店")).jsonObject)
        val add=CommandStep("n","node.save",1,encoded(SuggestStop("別店",day,place=encoded(CommandRef("p","place")))).jsonObject,
            depends_on=listOf("p"))
        legacy.validate(listOf(create,add))
        assertTrue(legacy.placeVersions(listOf(create,add),c).isEmpty())
        assertTrue(runCatching{legacy.placeVersions(answer.plan!!.steps,c)}.isFailure)
        val excluded=places.revisions(b,shop.id).first().single{it.id!=shop.currentRevisionId}.id
        for(bad in listOf(shop.id,foreign.currentRevisionId,excluded)){
            for(index in listOf(0,2)){
                val revised=original.toMutableList()
                val step=original[index]
                revised[index]=step.copy(input=JsonObject(step.input+("place" to JsonPrimitive(bad))))
                val failure=runCatching{answer.copy(plan=answer.plan.copy(steps=revised)).validate(submission,desk.remote)}.exceptionOrNull()
                assertTrue(failure.toString(),failure?.message?.contains("地点版本未获")==true)
            }
        }
        desk.ready(response)
        val row=cloud.receiveTravel(cloud.claim(job))
        assertEquals(sha256(response.decodeToString()),row.sha)
        val injected=TravelEdits(inputs=mapOf("snow" to JsonObject(original.first().input+("place" to JsonPrimitive(excluded)))))
        val denied=runCatching{planProposal(submission.auth(),answer,injected,emptyList(),ImportOptions(b,ImportMode.MERGE,t))}.exceptionOrNull()
        assertTrue(denied?.message?.contains("地点版本未获")==true)
        val review=cloud.travelReview(row)
        assertTrue(review.source.header.places.isEmpty())
        assertEquals(2,places.currentLibrary(b).first().size)
        cloud.confirmTravel(row,review)
        val plan=state(b,a).plan
        val scheduled=plan.stops(day).filter{it.title in setOf("雪灯工房","運河珈琲")}
        assertEquals(listOf(shop.id,cafe.id),scheduled.map{it.place})
        assertEquals(refs,scheduled.map{it.revision}.toSet())
        val booked=plan.orders.single()
        assertEquals(cafe.id,booked.place)
        assertEquals(cafe.currentRevisionId,booked.revision)
        assertEquals("PENDING",booked.state)
        assertEquals(kept,plan.nodes.single{it.id==kept.id})
        val selected=places.pinned(b,scheduled.map{it.revision!!})
        assertEquals(setOf(431980000,431990000),selected.map{it.fields.latE7}.toSet())
        assertEquals(2,places.currentLibrary(b).first().size)
        val pending=places.favorites(b,a).first().filter{f->scheduled.none{it.place==f.placeId}}
        assertTrue(pending.isEmpty())
        record.writeText("D3 ${scheduled.map{Triple(it.title,it.place,it.revision)}} · library 2 · pending 0 · ${selected.map{it.fields.values()}} · order ${booked.revision}\n")
        val receipt=exchanges(b).first().single{it.state=="APPLIED"}
        undoExchange(receipt)
        assertEquals(listOf(kept),state(b,a).plan.nodes)
        assertTrue(state(b,a).plan.orders.isEmpty())
        assertEquals(2,places.favorites(b,a).first().size)
        record.appendText("undo retained KEEP, 2 originals and 2 favourites\n")
        val second=outbound(app,request.copy(target=state(b,a).trip),emptyList(),File(dir,"next").apply{mkdirs()})
        val again=TripCloudTest.Desk(newKey()).apply{supported=true;stop=false}
        val service=CloudRepository(local,ledger,again,again::api,{},{})
        val nextJob=service.prepareTravel(second)
        service.transferPending(nextJob)
        val root=saveFound(b,FoundPlace("replacement",PlaceFields("新地址",address="PRIVATE",latE7=437770000,lngE7=1411000000),
            PlaceExtra(credits=listOf("Fixture"))),state(b,a).trip)
        val live=places.currentLibrary(b).first().single{it.place.id==root.id}
        commitMatch(previewMatch(live,localOther=cafe.id),MatchDecision(root.id,cafe.id))
        val nextSeal=again.remote.travelSeal!!
        val nextPlan=answer.plan.copy(plan_id=newKey(),context_digest=second.context.contextDigest)
        again.ready(answer.copy(taskId=again.remote.id,submissionId=nextSeal.submissionId,inputRevision=nextSeal.inputRevision,
            inputSetHash=nextSeal.inputSetHash,context_digest=nextPlan.context_digest,plan=nextPlan,plan_id=nextPlan.plan_id))
        val linked=service.receiveTravel(service.claim(nextJob))
        service.confirmTravel(linked,service.travelReview(linked))
        val batch=exchanges(b).first().single{it.state=="APPLIED"}
        val merged=state(b,a).plan
        assertTrue(merged.nodes.any{it.place==cafe.id&&it.revision==cafe.currentRevisionId})
        assertEquals(cafe.id,merged.orders.single().place)
        assertEquals(cafe.currentRevisionId,merged.orders.single().revision)
        assertEquals(root.id,places.canonical(b,cafe.id))
        assertEquals(setOf(root.id,shop.id),places.favorites(b,a).first().map{it.placeId}.toSet())
        assertEquals(2,places.currentLibrary(b).first().size)
        assertFalse("PRIVATE" in text)
        record.appendText("merged order and stop retained old place/revision, favourites refer to root\n")
        undoExchange(batch)
    }

    @Test fun selectedTravelContext()=runTest{b,a,dir->
        val r=this
        val cafe=savePlace(b,null,PlaceFields("運河珈琲",address="NOT_SELECTED"),Preference(),Tags(),addTo=a)
        val shop=savePlace(b,null,PlaceFields("雪灯工房"),Preference(),Tags(),addTo=a)
        val hidden=savePlace(b,null,PlaceFields("HIDDEN_PLACE"),Preference(),Tags(),addTo=a)
        val google=saveFound(b,FoundPlace("g",PlaceFields("函館山",phone="0138-111-222"),
            PlaceExtra(credits=listOf("Fixture"))),state(b,a).trip)
        val before=state(b,a)
        val x=Stop(date=day,title="午前",time="09:00",minutes=30)
        val y=Stop(date=day,title="午後",time="13:00",minutes=30)
        val z=Stop(date=day,title="夕景",time="17:00",minutes=30)
        val other=Stop(date="2030-02-09",title="HIDDEN_STOP",time="14:00",minutes=20)
        val order=Order(title="予約A",type="MEAL",start=Stamp("2030-02-12","18:00",zone),reference="HIDDEN_BOOKING")
        val built=before.plan.insert(x).insert(y).insert(z).insert(other).reserve(order,0)
        check(applyPlan(previewPlan(before,built,"ORDER",external=true)))
        val t=state(b,a).trip
        val origin=TravelRequest(b,t,"範囲","確認","PLAN","PLAN","ja")
        val refs=setOf(cafe.currentRevisionId,shop.currentRevisionId)
        val local=object:android.content.ContextWrapper(app){override fun getFilesDir()=dir}
        val evidence=File(out,"scope").apply{mkdirs()}
        suspend fun build(req:TravelRequest)=r.outbound(app,req,emptyList(),File(dir,newKey()).apply{mkdirs()})
        suspend fun send(label:String,upload:TravelUpload):TravelContext{
            val drafts=TravelDrafts(local,b)
            drafts.save(upload)
            val saved=drafts.load().single()
            val desk=TripCloudTest.Desk(newKey()).apply{supported=true;stop=false}
            val cloud=CloudRepository(local,ledger,desk,desk::api,{},{})
            val job=cloud.prepareTravel(saved)
            cloud.transferPending(job)
            val target=File(evidence,label).apply{mkdirs()}
            File(target,"request.json").writeText(db.cloudDao().task(job)!!.requestJson)
            for(file in desk.remote.files){
                val bytes=desk.files.getValue(file.id)
                File(target,file.name).writeBytes(bytes)
                if(upload.context.mode!="PACKAGE"){
                    val body=bytes.decodeToString()
                    for(secret in listOf("HIDDEN_PLACE","HIDDEN_STOP","HIDDEN_BOOKING","NOT_SELECTED",hidden.currentRevisionId,"0138-111-222"))
                        assertFalse("$label · $secret",secret in body)
                }
            }
            val body=File(target,"yohaku-travel-context-v1.json").readBytes()
            assertArrayEquals(wire(upload.context),body)
            if(label=="pair"){
                val c=upload.context
                val seal=desk.remote.travelSeal!!
                val step=CommandStep("n","node.save",1,encoded(SuggestStop(y.title,day,"14:00",uid=y.id)).jsonObject)
                val proposal=CommandPlan("yohaku.command-plan",1,newKey(),b,c.catalogDigest,c.contextDigest,steps=listOf(step))
                desk.ready(TravelAnswer("yohaku.travel-result",1,"PLAN",c.submissionId,desk.remote.id,seal.inputRevision,seal.inputSetHash,b,
                    t.tripUuid,null,c.catalogDigest,c.contextDigest,proposal.plan_id,"候補",emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),proposal))
                val refusal=runCatching{cloud.receiveTravel(cloud.claim(job))}.exceptionOrNull()
                assertTrue(refusal.toString(),refusal?.message?.contains("未授权修改该站点")==true)
                assertEquals(y.time,state(b,a).plan.nodes.single{it.id==y.id}.time)
                File(out,"unauthorized.txt").writeText(refusal!!.message!!)
            }
            drafts.remove(saved)
            return commandJson.decodeFromString<TravelContext>(body.decodeToString())
        }
        val all=origin.copy(dates=setOf(day),stops=setOf(x.id,y.id,z.id))
        val daily=send("day",build(all)).trip!!
        assertEquals(listOf(day),daily.days)
        assertEquals(all.stops,daily.nodes.map{it.uid}.toSet())
        assertTrue(daily.fields.isEmpty()&&daily.orders.isEmpty())
        val pair=all.copy(stops=setOf(x.id,z.id))
        assertEquals(pair.stops,send("pair",build(pair)).trip!!.nodes.map{it.uid}.toSet())
        val booking=send("order",build(origin.copy(goal="ORDER",orders=setOf(order.id)))).trip!!
        assertEquals(order.id,booking.orders.single().uid)
        assertTrue(booking.nodes.isEmpty()&&booking.days.isEmpty())
        val chosen=origin.copy(placeVersions=refs)
        val read=send("saved",build(chosen))
        assertEquals(listOf("place.save"),read.allowedActions)
        assertEquals(refs,read.trip!!.fields.map{it.version}.toSet())
        assertTrue(read.trip.nodes.isEmpty()&&read.trip.days.isEmpty())
        val narrow=chosen.copy(mode="ANSWER",placeVersions=setOf(shop.currentRevisionId),
            scope=TripScope(fields=mapOf(cafe.currentRevisionId to setOf("name","address"))))
        val answer=send("answer",build(narrow))
        assertTrue(answer.allowedActions.isEmpty())
        assertEquals("雪灯工房",answer.trip!!.fields.single().value)
        val personal=build(chosen.copy(target=null,goal="LIBRARY"))
        val library=send("library",personal)
        assertNull(library.trip)
        assertEquals(refs,personal.libraryFields().map{it.version}.toSet())
        assertEquals(PLACE_SELECTION,library.sources.single().purpose)
        val selectedGoogle=origin.copy(placeVersions=setOf(google.currentRevisionId))
        assertTrue(runCatching{build(selectedGoogle)}.isFailure)
        val mask=TripScope(risk=true,fields=mapOf(google.currentRevisionId to setOf("name")))
        val projected=send("google",build(selectedGoogle.copy(scope=mask))).trip!!.fields.single()
        assertTrue(projected.value=="函館山"&&"Fixture" in projected.attribution)
        val pack=build(pair.copy(mode="PACKAGE",placeVersions=refs))
        val returned=send("package",pack)
        assertEquals(pair.stops,returned.trip!!.nodes.map{it.uid}.toSet())
        val zip=TripArchive.read(File(evidence,"package/journey.yohaku-trip"),dir)
        assertFalse(zip.header.places.any{it.version==hidden.currentRevisionId})
        assertTrue(zip.header.places.map{it.version}.containsAll(refs))
        assertTrue(runCatching{build(origin.copy(placeVersions=setOf(newKey())))}.isFailure)
        // Merge the old identity away. An explicitly opened historical detail must still
        // disclose only that revision, including when it is no longer on the itinerary.
        val keep=places.currentLibrary(b).first().single{it.place.id==google.id}
        commitMatch(previewMatch(keep,localOther=shop.id),MatchDecision(google.id,shop.id))
        assertEquals(google.id,places.canonical(b,shop.id))
        assertFalse(libraryVersions(b).any{it.id==shop.currentRevisionId})
        val historical=narrow.copy(target=state(b,a).trip)
        val old=send("historical",build(historical))
        assertEquals(shop.currentRevisionId,old.trip!!.fields.single().version)
        assertEquals("雪灯工房",old.trip.fields.single().value)
        assertTrue(old.trip.nodes.isEmpty()&&old.allowedActions.isEmpty())
        val libraryOld=build(historical.copy(target=null,goal="LIBRARY"))
        assertEquals("雪灯工房",libraryOld.libraryFields().single().value)
        val historyPack=build(historical.copy(mode="PACKAGE",dates=setOf(day),stops=setOf(x.id)))
        val contents=TripArchive.read(historyPack.files.single{it.meta.role=="TRIP"}.file,dir)
        assertEquals("雪灯工房",contents.header.places.single{it.version==shop.currentRevisionId}.values().name)
    }

    @Test fun eightDays()=runTest{b,a,dir->
        val own=listOf("雪灯珈琲店","札幌市時計台","赤れんが庁舎","北一硝子三号館","札幌市資料館と雪景色を眺めながら冬の北海道の歴史をたどる特別展示とガイド付き見学")
            .mapIndexed{i,name->savePlace(b,null,PlaceFields(name,latE7=431123456+i,lngE7=1411123456+i),Preference(),Tags(),addTo=a)}
        val found=listOf("小樽運河","函館朝市").mapIndexed{i,name->
            saveFound(b,FoundPlace("test-$i",PlaceFields(name,address="PRIVATE",latE7=432006000+i,lngE7=1410010000+i),
                PlaceExtra(credits=listOf("Fixture $i"))),state(b,a).trip)}
        val locations=own+found
        val s=state(b,a)
        var p=s.plan
        for((i,d) in p.days.withIndex()){
            val list=listOf("09:00","11:15","14:30","17:30").mapIndexed{j,time->
                val place=locations[(i+j)%locations.size]
                Stop(date=d.date,time=time,minutes=60,title=places.revisions(b,place.id).first().single().fields.name,place=place.id,revision=place.currentRevisionId)
            }
            for(n in list)p=p.insert(n)
            for((index,pair) in list.zipWithNext().withIndex()){
                p=p.withMove(Move(pair.first.id,pair.second.id,mode=if(index==0)"WALK" else "TRANSIT",minutes=12,
                    summary=if(index==2)"小樽運河から雪灯珈琲店へ 43.2006,141.001" else ""))
            }
        }
        val train=Order(title="快速エアポート",type="TRANSPORT",reference="PRIVATE",segments=listOf(Segment(mode=Vehicle.TRAIN,
            from="新千歳空港",to="札幌駅",depart=Stamp(day,"13:51",zone),arrive=Stamp(day,"14:28",zone)),
            Segment(mode=Vehicle.NIGHT,from="夜行出発",to="翌朝到着",depart=Stamp(day,"23:40",zone),arrive=Stamp("2030-02-11","06:30",zone))))
        p=p.reserve(train,0)
        check(applyPlan(previewPlan(s,p,"ORDER",external=true)))
        for(i in 0..1){
            val file=MediaSource("合成$i.webp","image/webp"){app.resources.openRawResource(R.drawable.travel_magazine_canal)}
            adopt(stageIncoming(dir,newKey(),listOf(file)),FileTarget(b,a,date=p.days[i].date,tripUuid=s.trip.tripUuid,kind="PHOTO"))
        }
        val state=state(b,a)
        val t=state.trip
        val photos=places.assets(b,a).first().map{it.id}.toSet()
        val choice=PublicationChoice("magazine",false,p.days.map{it.date}.toSet(),p.nodes.map{it.id}.toSet(),setOf(train.id),
            listOf(Chapter.COVER,Chapter.CITY,Chapter.TIMES,Chapter.ROUTE,Chapter.RIDE,Chapter.STAY),title="北海道冬季旅行")
        val restricted=publication(app,t,choice.copy(days=setOf(day)))
        assertTrue(restricted.blocks.none{it.detail=="410 min"})
        File(out,"one-day.txt").writeText(restricted.blocks.joinToString("\n"){it.title+" · "+it.key+" · "+it.detail})
        val oneDay=restricted.blocks.toString()
        assertTrue("夜行出発" in oneDay&&"翌朝到着" !in oneDay&&"06:30" !in oneDay&&"2030-02-11" !in oneDay)
        val excluded=TripScope(fields=locations.associate{it.currentRevisionId to emptySet<String>()})
        val selected=TripScope(risk=true,fields=locations.associate{it.currentRevisionId to setOf("name","coordinates")})
        for((key,mask) in listOf("default" to TripScope(),"selected" to selected,"excluded" to excluded)){
            val file=File(out,"$key.yohaku-trip")
            writeTrip(t,mask,file)
            val data=TripArchive.read(file,dir)
            val text=data.work.toString()+data.header
            val blocks=publication(app,t,choice.copy(scope=mask)).blocks
            val request=TravelRequest(b,t,"冬","確認","PLAN","PLAN","ja",choice.days,choice.items,scope=mask)
            val cloud=outbound(app,request,emptyList(),dir)
            val explicit=outbound(app,request.copy(request="確認 · 小樽運河"),emptyList(),dir)
            assertEquals("確認 · 小樽運河",explicit.request)
            if(key=="selected")assertTrue(explicit.mentions.isEmpty())
            else assertTrue(runCatching{explicit.requireConsent(explicit.mentions.toSet())}.isFailure)
            for(v in listOf(text,blocks.toString(),cloud.context.toString())){
                assertEquals(key,key!="excluded","雪灯珈琲店" in v)
                assertEquals(key,key=="selected","小樽運河" in v)
                assertFalse(v.contains("PRIVATE"))
            }
            assertEquals(key!="excluded",data.header.places.any{it.values().latE7==431123456})
            if(key!="selected")assertFalse("43.2006" in blocks.toString())
            if(key=="default")publishLocal(app,t,choice,File(out,"default"))
        }
        for(template in listOf("magazine","journal","objects")){
            val config=choice.copy(template=template,ja=template!="objects",steps=choice.steps+listOf(Chapter.PHOTO,Chapter.MAP),
                scope=selected.copy(assets=photos,originalsConfirmed=true))
            val blocks=publication(app,t,config).blocks
            assertTrue(blocks.none{it.title in listOf("TRANSIT","WALK")||it.detail.endsWith("·")||it.detail.contains("https://")})
            val traffic=blocks.dropWhile{it.type!="ticket"&&it.detail!="徒歩 · 12 min"&&it.detail!="步行 · 12 min"}
            assertTrue(traffic.any{it.detail.contains("2030-02-11 06:30")})
            assertTrue(blocks.filter{it.type=="sub"}.groupingBy{it.title}.eachCount().values.all{it>=3})
            val product=publishLocal(app,t,config,File(out,template))
            assertTrue(product.images.size>4)
        }
        val text=adopt(stageIncoming(dir,newKey(),listOf(MediaSource("memo.txt","text/plain"){
            "小樽運河".byteInputStream()})),FileTarget(b,a,tripUuid=t.tripUuid)).single()
        val denied=excluded.copy(assets=setOf(text.id),originalsConfirmed=true)
        val failure=runCatching{writeTrip(state(b,a).trip,denied,File(dir,"hidden"))}.exceptionOrNull()
        assertTrue(failure?.message?.contains("未选地点")==true)
    }
    @Test fun partialUndoAndAlternative()=runTest{b,a,dir->
        val record=File(out,"merge.txt")
        val stop=Stop(date=day,time="09:00",title="甲")
        val next=Stop(date="2030-02-11",time="10:00",title="乙")
        val order=Order(title="快速",type="OTHER",start=Stamp(day,"15:00",zone))
        val ticket=Ticket(name="旧票",type="FILE",order=order.id)
        suspend fun edit(f:(Itinerary)->Itinerary){
            val state=state(b,a)
            check(applyPlan(previewPlan(state,f(state.plan),"ORDER",external=true)))
        }
        edit{it.insert(stop).insert(next).reserve(order,0).copy(tickets=listOf(ticket))}
        suspend fun send(scope:TripScope=TripScope()):TripPackage{
            val path=File(dir,newKey())
            writeTrip(state(b,a).trip,scope,path)
            return TripArchive.read(path,dir)
        }
        val packet=send()
        val dest=ledger.createBook("第二本",Currency.JPY)
        ledger.setActivityMode(dest,true)
        val x=applyImport(reviewImport(packet,ImportOptions(dest,ImportMode.RESTORE))).activity
        suspend fun live()=state(dest,x)
        suspend fun receive(packet:TripPackage,selection:Map<String,Boolean> = emptyMap())=reviewImport(packet,
            ImportOptions(dest,ImportMode.MERGE,live().trip,choices=selection))
        edit{it.copy(nodes=it.nodes.map{n->if(n.order==null)n.copy(time="12:00")else n})}
        val second=send()
        val differences=receive(second).differences
        val row=applyImport(receive(second,differences.filter{it.key.contains(next.id)}.associate{it.key to false}))
        val pending=receive(second)
        record.appendText("partial "+live().plan.nodes.map{it.time}+" remaining "+pending.differences.map{it.label}+"\n")
        assertEquals(1,pending.differences.size)
        undoExchange(row)
        val again=receive(second)
        assertEquals(2,again.differences.size)
        applyImport(again)
        assertTrue(runCatching{receive(second)}.isFailure)
        val t=state(b,a).trip
        val alt=reviewImport(packet,ImportOptions(b,ImportMode.ALTERNATIVE,t))
        applyImport(alt)
        val current=state(b,a)
        val incoming=version(current.trip,current.versions.single{it.reason=="ALT"}.id)
        assertEquals("09:00",incoming.nodes.single{it.id==stop.id}.time)
        assertEquals("12:00",current.plan.nodes.single{it.id==stop.id}.time)
        record.appendText("undo + reimport "+live().plan.nodes.map{it.time}+" local 12:00 alternative 09:00\n")
        val place=savePlace(b,null,PlaceFields("新店"),Preference(),Tags(),addTo=a)
        val file=adopt(stageIncoming(dir,newKey(),listOf(MediaSource("ticket.txt","text/plain"){"x".byteInputStream()})),
            FileTarget(b,a,tripUuid=t.tripUuid)).single()
        edit{it.insert(Stop(date=day,title="新店",place=place.id,revision=place.currentRevisionId)).copy(tickets=listOf(ticket.copy(name="改签票")))}
        val rain=saveVersion(state(b,a),"雨天",listOf(day),activate=false)
        val third=send(TripScope(assets=setOf(file.id),originalsConfirmed=true,versions=setOf(rain.id)))
        val review=receive(third)
        val before=exchanges(dest).first()
        val reject=receive(third,review.differences.associate{it.key to false})
        applyImport(trialImport(reject))
        assertEquals(before,exchanges(dest).first())
        assertTrue(places.assets(dest,x).first().isEmpty()&&places.library(dest).first().isEmpty())
        record.appendText("declined "+review.differences.map{it.label}+" -> 0 new receipts, places or files\n")
        applyImport(review)
        assertEquals("改签票",live().plan.tickets.single().name)
        assertTrue(live().versions.any{it.name=="雨天"})
        record.appendText("accepted "+live().plan.tickets.single().name+" + 雨天\n")
    }
    @Test fun projectionAndCrossBookReturn()=runTest{b,a,dir->
        val place=savePlace(b,null,PlaceFields("出発",latE7=431123456,lngE7=1411123456),Preference(),Tags(),addTo=a)
        val s=state(b,a)
        val n=Stop(date=day,time="09:00",title="出発",note="本機のみ",place=place.id,revision=place.currentRevisionId)
        check(applyPlan(previewPlan(s,s.plan.insert(n))))
        val original=writeTrip(state(b,a).trip,TripScope(),File(dir,"origin"))
        val other=ledger.createBook("読込先",Currency.JPY)
        ledger.setActivityMode(other,true)
        val receipt=applyImport(reviewImport(TripArchive.read(File(dir,"origin"),dir),ImportOptions(other,ImportMode.RESTORE)))
        val loaded=state(other,receipt.activity)
        check(applyPlan(previewPlan(loaded,loaded.plan.insert(loaded.plan.nodes.single().copy(time="08:40")))))
        val back=writeTrip(state(other,receipt.activity).trip,TripScope(),File(dir,"back"))
        assertEquals(original.manifest.rootHash,back.manifest.baseRootHash)
        val t=state(b,a).trip
        val review=reviewImport(TripArchive.read(File(dir,"back"),dir),ImportOptions(b,ImportMode.MERGE,t))
        val diff=review.differences.single{it.key.startsWith("node/")}
        assertFalse(diff.conflict)
        assertTrue(diff.take)
        val record=applyImport(review)
        assertEquals(place.currentRevisionId,state(b,a).plan.nodes.single().revision)
        assertEquals(place.id,places.favorites(b,a).first().single().placeId)
        assertEquals("本機のみ",state(b,a).plan.nodes.single().note)
        assertEquals("08:40",state(b,a).plan.nodes.single().time)
        undoExchange(record)
        val otherTrip=ledger.saveActivity(b,"比較","2030-02-08","2030-02-09",null)
        check(commit(preview(b,otherTrip,TripAction.SAVE,TripSettings(zone))))
        val current=state(b,otherTrip)
        check(applyPlan(previewPlan(current,current.plan.insert(Stop(date="2030-02-08",title="別旅")))))
        val foreign=reviewImport(original,ImportOptions(b,ImportMode.ALTERNATIVE,state(b,otherTrip).trip))
        val saved=applyImport(foreign)
        val here=state(b,otherTrip)
        val separate=version(here.trip,here.versions.single{it.reason=="ALT"}.id)
        assertEquals("出発",separate.nodes.single().title)
        assertEquals("",separate.nodes.single().date)
        assertEquals("別旅",here.plan.nodes.single().title)
        undoExchange(saved)
    }
    @Test fun exactWorkbenchFiles()=runTest{b,_,dir->
        fun read(name:String)=File(dir,name).apply{
            InstrumentationRegistry.getInstrumentation().context.assets.open("travel/"+name).use{input->outputStream().use{input.copyTo(it)}}
        }
        val original=TripArchive.read(read("journey.yohaku-trip"),dir)
        val target=commandJson.decodeFromString<TravelContext>(read("yohaku-travel-context-v1.json").readText()).trip!!
        fun checked(file:String,change:String):TripPackage{
            val result=TripArchive.read(read(file),dir)
            val report=commandJson.decodeFromString<TravelChanges>(read(change).readText())
            require(original.manifest.rootHash==report.baseRootHash&&result.manifest.rootHash==report.rootHash)
            validatePackageChanges(original,result,report,target)
            return result.copy(edits=report.changed.toSet())
        }
        assertTrue(runCatching{checked("invalid.yohaku-trip","invalid-changes.json")}.exceptionOrNull()?.message?.contains("固定")==true)
        val good=checked("returned.yohaku-trip","changes.json")
        val activity=applyImport(reviewImport(original,ImportOptions(b,ImportMode.RESTORE))).activity
        val local=state(b,activity)
        val submitted=TravelWork(local.plan,local.prep)
        val draft=trialImport(reviewImport(good,ImportOptions(b,ImportMode.MERGE,local.trip),submitted))
        assertTrue(draft.differences.single{it.key=="route/new-bus"}.remote.contains("410"))
        val applied=applyImport(draft)
        val next=state(b,activity).plan
        assertEquals(listOf("桟橋","海辺公園","固定","珈琲","PRIVATE"),next.nodes.map{it.title})
        assertEquals(410L,next.total().total)
        assertEquals("new-bus",next.moves.single{it.active}.id)
        assertEquals("2030-02-11",next.nodes.single{it.title=="珈琲"}.date)
        undoExchange(applied)
        assertEquals(1200L,state(b,activity).plan.total().total)
    }
    @Test fun ownershipAndPrivacy()=runTest{b,a,dir->
        suspend fun pin(name:String,address:String="",local:String="")=
            savePlace(b,null,PlaceFields(name,localName=local,address=address),Preference(),Tags(),addTo=a)
        val home=savePlace(b,null,PlaceFields("家",latE7=356800000,lngE7=1397600000),Preference(),Tags(),addTo=a)
        val cafe=pin("自家咖啡","北海道")
        val chain=pin("ローソン","小樽")
        val branch=pin("ローソン","札幌")
        val city=pin("小樽")
        val canal=pin("小樽運河",local="小樽運河")
        val merchant=ledger.dao.merchant(b,ledger.saveMerchant(b,"北菓楼"))!!
        val sweet=savePlace(b,null,PlaceFields("北菓楼"),Preference(),Tags(),merchant=merchant,addTo=a)
        val s=state(b,a)
        var p=s.plan.copy(days=s.plan.days.mapIndexed{i,d->if(i==0)d.copy(origin=home.id)else d})
        for((i,place) in listOf(cafe,chain,city,canal,sweet).withIndex()){
            p=p.insert(Stop(date=day,title=places.revisions(b,place.id).first().single().fields.name,place=place.id,
                revision=place.currentRevisionId,time="${10+i}:00"))
        }
        p=p.insert(Stop(date=day,title="小樽站寄存行李",time="09:00"))
        p=p.reserve(Order(title="家庭旅館 雪",type="STAY",stay=Stay(Stamp("2030-02-08","15:00",zone),Stamp(day,"08:00",zone))),0)
        check(applyPlan(previewPlan(s,p,"ORDER",external=true)))
        val gift=CheckItem("给家人买礼物")
        savePrep(state(b,a).trip,Preparation(items=listOf(gift)))
        val t=state(b,a).trip
        val masks=TripScope(fields=mapOf(city.currentRevisionId to emptySet(),branch.currentRevisionId to emptySet(),
            canal.currentRevisionId to setOf("name")))
        val choice=PublicationChoice("journal",false,p.days.map{it.date}.toSet(),p.nodes.map{it.id}.toSet(),p.orders.map{it.id}.toSet(),
            listOf(Chapter.COVER,Chapter.TIMES,Chapter.CHECK,Chapter.MAP),title="北海道冬季旅行",checks=setOf(gift.id))
        val log=File(out,"ownership.txt")
        for((name,scope) in listOf("default" to TripScope(),"limited" to masks)){
            val file=File(out,"owner-$name.yohaku-trip")
            writeTrip(t,scope,file)
            val packet=TripArchive.read(file,dir)
            val config=choice.copy(scope=scope)
            val panels=publication(app,t,config).blocks
            assertEquals(listOf("D1","D3"),panels.filter{it.type=="sub"}.map{it.title})
            val actual=panels.joinToString(" | "){it.title}
            val text=packet.work.toString()+packet.header
            for(v in listOf(actual,text)){
                for(key in listOf("家庭旅館 雪","给家人买礼物","自家咖啡","北海道冬季旅行","小樽站寄存行李","ローソン","小樽運河","北菓楼"))assertTrue("$key: $v",key in v)
                assertFalse("356800000" in v)
            }
            if(name=="limited"){
                assertTrue(packet.header.places.none{it.fields.any{f->f.value=="小樽"||f.path=="localName"}})
                assertTrue(panels.none{it.title=="小樽"})
            }
            publishLocal(app,t,config,File(out,"owner-$name"))
            log.appendText("$name  $actual\n")
        }
        val request=TravelRequest(b,t,"大家的旅行","安排给家人买礼物的时间","PLAN","PLAN","zh",setOf(day),choice.items,scope=masks)
        val u=outbound(app,request,emptyList(),dir)
        assertEquals(request.request,u.request)
        assertEquals(request.title,u.title)
        log.appendText(u.title+" · "+u.request+"\n")
        val url="https://example.invalid/?q="+java.net.URLEncoder.encode("北菓楼","UTF-8")
        val link=outbound(app,request.copy(request=url,stops=emptySet()),emptyList(),dir)
        assertEquals("北菓楼",link.mentions.single().name)
        assertTrue(runCatching{link.requireConsent(emptySet())}.isFailure)
        log.appendText("URL needs consent: "+link.mentions.single().name+"\n")
    }

    @Test fun declinedWithoutBaselineAndLocalDeletion()=runTest{b,a,dir->
        val log=File(out,"partial.txt")
        suspend fun edit(book:String,activity:String,transform:(Itinerary)->Itinerary){
            val s=state(book,activity)
            check(applyPlan(previewPlan(s,transform(s.plan))))
        }
        val x=Stop(date=day,title="甲",time="09:00")
        val y=Stop(date="2030-02-11",title="乙",time="09:00")
        val shared=Stop(date=y.date,title="丁",time="13:00")
        edit(b,a){it.insert(x).insert(y).insert(shared)}
        val absent=writeTrip(state(b,a).trip,TripScope(),File(dir,"old"),rememberExport=false)
        edit(b,a){it.copy(nodes=it.nodes.map{n->if(n==shared)n else n.copy(time="12:00")})}
        suspend fun merge(book:String,activity:String,pkg:TripPackage,choices:Map<String,Boolean> = emptyMap())=
            trialImport(reviewImport(pkg,ImportOptions(book,ImportMode.MERGE,state(book,activity).trip,choices=choices)))
        val first=merge(b,a,absent)
        val take=first.differences.single{it.label.contains("甲")}
        applyImport(merge(b,a,absent,mapOf(take.key to true)))
        val again=merge(b,a,absent)
        assertTrue(again.differences.single().label.contains("乙"))
        log.appendText("No baseline · ${state(b,a).plan.nodes.map{it.time}} · reopened ${again.differences.single().label}\n")
        applyImport(merge(b,a,absent,mapOf(again.differences.single().key to true)))
        assertTrue(state(b,a).plan.nodes.filter{it.id!=shared.id}.all{it.time=="09:00"})
        val newer=writeTrip(state(b,a).trip,TripScope(),File(dir,"next"),rememberExport=false)
        val changed=newer.copy(versions=newer.versions.mapValues{it.value.insert(shared.copy(time="15:00"))})
        val accepted=merge(b,a,changed).differences.single{it.label.contains("丁")}
        assertTrue(accepted.take&&!accepted.conflict)
        log.appendText("Shared row · 丁 13:00 → 15:00, conflict=${accepted.conflict}, selected=${accepted.take}\n")
        val third=Stop(date=day,title="丙",time="10:00")
        edit(b,a){it.insert(third)}
        val original=writeTrip(state(b,a).trip,TripScope(),File(dir,"start"))
        val other=ledger.createBook("比較",Currency.JPY)
        ledger.setActivityMode(other,true)
        val id=applyImport(reviewImport(original,ImportOptions(other,ImportMode.RESTORE))).activity
        edit(other,id){it.copy(nodes=it.nodes.filterNot{n->n.id==third.id})}
        edit(b,a){it.copy(nodes=it.nodes.map{n->n.copy(time="16:00")})}
        val packet=writeTrip(state(b,a).trip,TripScope(),File(dir,"updated"))
        applyImport(merge(other,id,packet))
        val pending=merge(other,id,packet).differences.single()
        assertTrue(pending.label.contains("丙")&&pending.conflict&&!pending.take)
        log.appendText("Local deletion · ${state(other,id).plan.nodes.map{it.title}} · reopened ${pending.label}\n")
        applyImport(merge(other,id,packet,mapOf(pending.key to true)))
        assertEquals("16:00",state(other,id).plan.nodes.single{it.id==third.id}.time)
    }

    @Test fun selectiveRemoval()=runTest{b,a,dir->
        val s=state(b,a)
        val note=Stop(date=day,title="甲",note="私人",time="09:00")
        val move=Stop(date=day,title="乙",time="11:00")
        check(applyPlan(previewPlan(s,s.plan.insert(note).insert(move))))
        val start=state(b,a)
        val original=writeTrip(start.trip,TripScope(),File(dir,"before"),Use.CLOUD)
        val path=File(out,"removal.yohaku-trip")
        TripArchive.write(original.copy(manifest=original.manifest.copy(exportId=newKey(),baseRootHash=original.manifest.rootHash),
            versions=original.versions.mapValues{(_,v)->v.copy(nodes=listOf(move.copy(time="14:00",title="#新标题")))}),path)
        val packet=TripArchive.read(path,dir).copy(edits=setOf(move.id),sentTitles=original.work.nodes.associate{it.id to it.title})
        suspend fun review()=trialImport(reviewImport(packet,ImportOptions(b,ImportMode.MERGE,state(b,a).trip),TravelWork(start.plan,start.prep)))
        val review=review()
        val deletion=review.differences.single{it.deletion}
        assertTrue(deletion.conflict&&!deletion.take)
        val row=applyImport(review)
        val nodes=state(b,a).plan.nodes
        assertTrue(note in nodes&&nodes.any{it.time=="14:00"&&it.title=="#新标题"})
        val log=File(out,"deletion.txt")
        log.writeText("Retain private stop · ${nodes.map{it.title+it.time}} · note unchanged\n")
        undoExchange(row)
        val live=state(b,a)
        check(applyPlan(previewPlan(live,live.plan.copy(nodes=listOf(move)))))
        val reopened=review()
        assertTrue(reopened.after.plan.nodes.single().time=="14:00")
        log.appendText("After local deletion · ${reopened.after.plan.nodes.single().title} 14:00\n")
    }

    @Test fun textDisclosureScope()=runTest{b,a,dir->
        val log=File(out,"mentions.txt")
        val next="2030-02-11"
        val building="札幌市中央区北5条西2丁目5"
        val address="$building JRタワー6F 函館山"
        suspend fun save(name:String,street:String="")=savePlace(b,null,PlaceFields(name,address=street),Preference(),Tags(),addTo=a)
        val food=save("食堂",address)
        val spa=save("登別温泉")
        val station=save("札幌駅")
        val hill=save("函館山",building)
        val cafe=save("六花亭本店")
        savePlace(b,null,PlaceFields("家",latE7=356800000,lngE7=1397600000,phone="0134-555-1234"),Preference(),Tags(),addTo=a)
        val s=state(b,a)
        fun stop(p:Place,name:String,time:String,date:String=next)=Stop(date=date,title=name,
            time=time,place=p.id,revision=p.currentRevisionId)
        val first=stop(food,"食堂","09:30",day)
        val second=stop(station,"札幌駅","10:00")
        check(applyPlan(previewPlan(s,s.plan.insert(first).insert(second).insert(stop(spa,"登別温泉","15:00")).insert(stop(hill,"函館山","18:00")))))
        suspend fun title(value:String)=ledger.dao.putActivity(ledger.dao.activity(b,a)!!.copy(name=value))
        title("登別温泉旅行")
        val t=state(b,a).trip
        val base=TravelRequest(b,t,"調整","改到下午","PLAN","PLAN","zh",setOf(day),setOf(first.id))
        fun inputs(value:String)=listOf(source(File(dir,newKey()+".txt").apply{writeText(value)},newKey()+".txt","text/plain"))
        suspend fun build(req:TravelRequest,text:String?=null)=outbound(app,req,text?.let(::inputs).orEmpty(),File(dir,newKey()).apply{mkdirs()})
        fun checkNames(label:String,u:TravelUpload,expected:String?){
            assertEquals(listOfNotNull(expected),u.mentions.map{it.name})
            if(expected!=null)assertTrue(runCatching{u.requireConsent(emptySet())}.isFailure)
            u.requireConsent(u.mentions.toSet())
            log.appendText("$label · ${u.mentions} · ${u.files.size} files · grants ${u.context.trip?.nodes?.map{it.title}}\n")
        }
        val firstDay=build(base)
        checkNames("1 partial day",firstDay,"登別温泉")
        assertEquals("登別温泉旅行",firstDay.context.trip!!.name)
        title("冬の旅")
        val named=base.copy(request="请把六花亭本店安排进这天")
        val mention=build(named)
        checkNames("2 favourite",mention,"六花亭本店")
        assertEquals(named.request,mention.request)
        assertEquals(listOf("食堂"),mention.context.trip!!.fields.map{it.value})
        val full=build(named.copy(mode="PACKAGE",placeVersions=setOf(cafe.currentRevisionId)))
        checkNames("3 package",full,null)
        assertTrue(full.context.trip!!.nodes.single().uid==first.id)
        assertTrue(TripArchive.read(full.files.single{it.meta.role=="TRIP"}.file,dir).header.places.any{it.values().name=="六花亭本店"})
        val desk=TripCloudTest.Desk("scope").apply{supported=true;stop=false}
        val cloud=CloudRepository(object:android.content.ContextWrapper(app){override fun getFilesDir()=dir},ledger,desk,desk::api,{},{})
        val original=build(named.copy(dates=setOf(next),stops=setOf(second.id)))
        val drafts=TravelDrafts(object:android.content.ContextWrapper(app){override fun getFilesDir()=dir},b)
        drafts.save(original)
        val staged=drafts.load().single()
        assertTrue(runCatching{cloud.prepareTravel(staged)}.exceptionOrNull()?.message?.contains("逐项确认")==true)
        val job=cloud.prepareTravel(staged,staged.mentions.toSet())
        cloud.transferPending(job)
        desk.remote=desk.remote.copy(status="needs_info")
        val sup=base.copy(supplement=job,dates=emptySet(),stops=emptySet())
        val extra=build(sup,"特急すずらん 札幌駅 13:51 発")
        checkNames("4 supplement original grant",extra,null)
        assertEquals(1,extra.files.size)
        checkNames("5 new booking",build(base.copy(goal="ORDER"),"乗車 札幌駅 13:51 → 登別 15:02"),"札幌駅")
        title("登別温泉旅行")
        checkNames("6 supplement without names",build(sup,"特急 13:51 発"),null)
        cloud.supplementTravel(extra)
        cloud.advance(job)
        assertTrue(desk.files.values.any{it.decodeToString()=="特急すずらん 札幌駅 13:51 発"})
        title("冬の旅")
        for(value in listOf("35.68,139.76","家","0134-555-1234")){
            val error=runCatching{build(sup,value)}.exceptionOrNull()
            assertTrue(error?.message?.contains("未选地点")==true)
            log.appendText("blocked · ${error!!.message}\n")
        }
        val scope=TripScope(fields=mapOf(food.currentRevisionId to setOf("name","address"),hill.currentRevisionId to emptySet()))
        val choice=PublicationChoice("magazine",false,setOf(day),setOf(first.id),emptySet(),listOf(Chapter.PLACE),scope=scope)
        val published=publication(app,t,choice).blocks
        val exported=writeTrip(t,scope,File(out,"address.yohaku-trip")).header.places.single{it.uid==food.id}.values().address
        val uploaded=build(base.copy(scope=scope)).context.trip!!.fields.single{it.path=="address"}.value
        assertTrue(published.any{address in it.detail})
        assertEquals(address,exported)
        assertEquals(address,uploaded)
        publishLocal(app,t,choice,File(out,"address"))
        val oneDay=choice.copy(title="登別温泉旅行",steps=listOf(Chapter.COVER,Chapter.TIMES))
        val proof=publication(app,t,oneDay)
        assertEquals("登別温泉旅行",proof.title)
        assertTrue(runCatching{publishLocal(app,t,oneDay,File(out,"unconfirmed"))}.exceptionOrNull() is CoverReview)
        publishLocal(app,t,oneDay,File(out,"one-day"),proof.coverNames)
        log.appendText("One-day cover after confirmation: ${proof.title}\n")
        log.appendText("Selected address · publication ${published.map{it.detail}} · package $exported · context $uploaded\n")
    }

    @Test fun googleNameDisclosure()=runTest{b,a,dir->
        val log=File(out,"google.txt")
        val food=savePlace(b,null,PlaceFields("食堂"),Preference(),Tags(),addTo=a)
        suspend fun google(key:String,name:String)=saveFound(b,FoundPlace(key,PlaceFields(name,address="PRIVATE",
            phone="011-209-5500",latE7=432006000,lngE7=1410010000),PlaceExtra(credits=listOf("Fixture $key"))),state(b,a).trip)
        val cafe=google("cafe","六花亭本店")
        val spa=google("spa","登別温泉")
        val s=state(b,a)
        val x=Stop(date=day,title="食堂",place=food.id,revision=food.currentRevisionId,time="09:30")
        val y=Stop(date="2030-02-11",title="登別温泉",place=spa.id,revision=spa.currentRevisionId,time="15:00")
        check(applyPlan(previewPlan(s,s.plan.insert(x).insert(y))))
        val t=state(b,a).trip
        val req=TravelRequest(b,t,"调整","请把六花亭本店安排进这天","PLAN","PLAN","zh",setOf(day),setOf(x.id))
        val desk=TripCloudTest.Desk("google").apply{supported=true;stop=false}
        val local=object:android.content.ContextWrapper(app){override fun getFilesDir()=dir}
        val cloud=CloudRepository(local,ledger,desk,desk::api,{},{})
        suspend fun prepare(request:TravelRequest,sources:List<TravelSource> = emptyList())=
            outbound(app,request,sources,File(dir,newKey()).apply{mkdirs()})
        suspend fun checkRequest(label:String,request:TravelRequest,name:String):TravelUpload{
            val u=prepare(request)
            val target=u.context.trip!!
            assertEquals(listOf(x.id),target.nodes.map{it.uid})
            assertEquals(listOf("食堂"),target.fields.map{it.value})
            val m=u.mentions.single()
            assertEquals(name,m.name)
            assertTrue(m.credits.single().contains("Google Maps")&&m.credits.single().contains("Fixture"))
            assertTrue(runCatching{u.requireConsent(emptySet(),true)}.isFailure)
            assertTrue(runCatching{u.requireConsent(setOf(m))}.isFailure)
            u.requireConsent(setOf(m),true)
            val credit=u.files.single{it.meta.purpose==PLACE_CREDITS}.file.readText()
            assertEquals("$name — "+m.credits.single(),credit)
            log.appendText("$label · $credit · editable ${target.nodes.map{it.title}} · fields ${target.fields.map{it.path}}\n")
            return u
        }
        val first=checkRequest("PLAN",req,"六花亭本店")
        checkRequest("PLAN risk only",req.copy(scope=TripScope(risk=true)),"六花亭本店")
        checkRequest("other day",req.copy(request="登別温泉怎么去"),"登別温泉")
        checkRequest("PACKAGE risk only",req.copy(mode="PACKAGE",scope=TripScope(risk=true)),"六花亭本店")
        val pack=checkRequest("PACKAGE",req.copy(mode="PACKAGE"),"六花亭本店")
        val archive=TripArchive.read(pack.files.single{it.meta.role=="TRIP"}.file,dir)
        assertFalse(archive.header.places.any{it.fields.any{f->f.origin=="GOOGLE_PLACES"}})
        val selected=prepare(req.copy(mode="PACKAGE",placeVersions=setOf(cafe.currentRevisionId),scope=TripScope(risk=true,fields=mapOf(cafe.currentRevisionId to setOf("name"),
            spa.currentRevisionId to emptySet()))))
        assertTrue(selected.mentions.isEmpty())
        val chosen=TripArchive.read(selected.files.single{it.meta.role=="TRIP"}.file,dir)
        val field=chosen.header.places.flatMap{it.fields}.single{it.origin=="GOOGLE_PLACES"}
        assertEquals("六花亭本店",field.value)
        assertTrue("Fixture cafe" in field.attribution)
        log.appendText("PACKAGE selected · ${field.value} — ${field.attribution}\n")
        val cover=PublicationChoice("magazine",false,setOf(day),setOf(x.id),emptySet(),listOf(Chapter.COVER,Chapter.TIMES),title="登別温泉旅行")
        val confirm=publication(app,t,cover).coverNames!!
        assertTrue(runCatching{publishLocal(app,t,cover,File(out,"google-cover"),confirm)}.exceptionOrNull() is CoverReview)
        publishLocal(app,t,cover,File(out,"google-cover"),confirm,true)
        val drafts=TravelDrafts(local,b)
        drafts.save(first)
        val saved=drafts.load().single()
        val approved=saved.mentions.toSet()
        assertTrue(runCatching{cloud.prepareTravel(saved,approved)}.isFailure)
        assertTrue(runCatching{cloud.prepareTravel(saved,emptySet(),true)}.isFailure)
        assertTrue(desk.files.isEmpty())
        val job=cloud.prepareTravel(saved,approved,true)
        cloud.transferPending(job)
        File(out,"reviewed-context.json").writeBytes(wire(first.context))
        File(out,"reviewed-credit.txt").writeBytes(desk.files.getValue(desk.remote.files.single{it.name.startsWith("credits-")}.id))
        val content=desk.files.values.joinToString("\n"){it.decodeToString()}
        assertTrue("六花亭本店 — Google Maps · Fixture cafe" in content)
        for(v in listOf("PRIVATE","011-209-5500","432006000","登別温泉",cafe.id,cafe.currentRevisionId))assertFalse(v in content)
        log.appendText("draft: no consent → no files, confirmed → credited name without address, phone, coordinates, id or other day\n")
        desk.remote=desk.remote.copy(status="needs_info")
        fun text(v:String)=listOf(source(File(dir,"more.txt").apply{writeText(v)},"more.txt","text/plain"))
        val supplement=req.copy(supplement=job)
        assertTrue(runCatching{prepare(supplement,text("予約 TEL 011-209-5500"))}.exceptionOrNull()?.message?.contains("粘贴")==true)
        val extra=prepare(supplement,text("登別温泉 15:00"))
        val old=desk.files.size
        assertTrue(runCatching{cloud.supplementTravel(extra,extra.mentions.toSet())}.isFailure)
        assertEquals(old,desk.files.size)
        cloud.supplementTravel(extra,extra.mentions.toSet(),true)
        cloud.advance(job)
        assertTrue(desk.files.values.any{"登別温泉 — Google Maps · Fixture spa" in it.decodeToString()})
        log.appendText("supplement: telephone blocked, no risk consent → unchanged, confirmed → credited name\n")
        savePlace(b,null,PlaceFields("六花亭本店"),Preference(),Tags(),addTo=a)
        checkRequest("manual duplicate",req.copy(target=state(b,a).trip),"六花亭本店")
    }

    @Test fun returnedHours()=runTest{b,a,dir->
        val city=City(b,name="小樽",country="JP",region="北海道",zoneId=zone)
        val fields=PlaceFields("雪灯工房",address="色内 1",hours="10:00-18:00",closed="周日")
        val shop=savePlace(b,null,fields,Preference(),Tags(),city=city,addTo=a)
        val old=savePlace(b,null,PlaceFields("旧店",hours="08:00-09:00"),Preference(),Tags(),
            city=city.copy(id=newKey(),uid=newKey(),name="札幌"),addTo=a)
        val stop=Stop(date=day,title="旧店",time="08:10",minutes=20,mode="FLEX",place=old.id,revision=old.currentRevisionId,
            opens="08:00-09:00",lastEntry="08:55",note="PRIVATE")
        val s=state(b,a)
        check(applyPlan(previewPlan(s,s.plan.insert(stop))))
        val before=state(b,a)
        val t=before.trip
        assertTrue(before.plan.times(day).rows.single().issues.isEmpty())
        val scope=TripScope(fields=mapOf(shop.currentRevisionId to setOf("name"),old.currentRevisionId to emptySet()))
        val u=outbound(app,TravelRequest(b,t,"安排","排进第三天","PLAN","PLAN","zh",setOf(day),setOf(stop.id),
            scope=scope,placeVersions=setOf(shop.currentRevisionId)),emptyList(),dir)
        val c=u.context
        val sent=c.trip!!.nodes.single().title
        assertNotEquals(stop.title,sent)
        assertEquals("name",c.trip.fields.single().path)
        val context=wire(c)
        File(out,"hours-context.json").writeBytes(context)
        for(value in listOf(fields.hours,fields.closed,stop.opens,stop.note))assertFalse(value in context.decodeToString())
        // The shop is edited after submission. Only the original revision was disclosed.
        savePlace(b,shop,fields.copy(hours="11:00-19:00",closed=""),Preference(),Tags(),city=city)
        val ref=JsonPrimitive(shop.currentRevisionId)
        fun save(id:String,n:SuggestStop)=CommandStep(id,"node.save",1,encoded(n).jsonObject)
        val steps=listOf(save("swap",SuggestStop(fields.name,day,"08:10",20,uid=stop.id,place=ref)),
            save("add",SuggestStop(fields.name,day,"10:30",40,place=ref)))
        val plan=CommandPlan("yohaku.command-plan",1,newKey(),b,c.catalogDigest,c.contextDigest,steps=steps)
        val answer=TravelAnswer("yohaku.travel-result",1,"PLAN",c.submissionId,"task",1,"hash",b,t.tripUuid,null,
            c.catalogDigest,c.contextDigest,plan.plan_id,"冬",emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),plan)
        suspend fun review(edits:TravelEdits)=trialImport(planProposal(TravelAuthorization(c,u.baseline,c.sources),
            answer,edits,emptyList(),ImportOptions(b,ImportMode.MERGE,state(b,a).trip)))
        val partial=review(TravelEdits(excluded=setOf("swap")))
        assertTrue(before.plan.nodes.single() in partial.after.plan.nodes)
        val echo=review(TravelEdits(excluded=setOf("add"),inputs=mapOf("swap" to
            encoded(SuggestStop(sent,day,"08:20",20,uid=stop.id)).jsonObject)))
        assertEquals(before.plan.nodes.single().copy(time="08:20"),echo.after.plan.nodes.single())
        val all=review(TravelEdits())
        val record=applyImport(all)
        val rows=state(b,a).plan.times(day).rows
        undoExchange(record)
        assertEquals(before.plan.nodes,state(b,a).plan.nodes)
        File(out,"hours.txt").writeText(rows.joinToString("\n",postfix="\n"){row->
            val n=row.stop
            "${n.time} ${n.title} hours=${n.opens} closed=${n.closed} closes=${n.closes} last=${n.lastEntry} city=${n.area==city.id} "+
                row.issues.map{it.code}
        })
        assertEquals(2,rows.size)
        for(row in rows){
            val n=row.stop
            assertEquals(shop.currentRevisionId,n.revision)
            assertEquals(fields.hours,n.opens)
            assertEquals(fields.closed,n.closed)
            assertTrue(n.closes.isEmpty()&&n.lastEntry.isEmpty())
            assertEquals(city.id,n.area)
            assertTrue(row.issues.any{it.code==Problem.CLOSED})
            if(n.id==stop.id)assertEquals(stop.note,n.note)
        }
        assertTrue(all.after.plan.nodes.all{it.opens==fields.hours&&it.closed==fields.closed})
    }

    @Test fun photoPlaceConflict()=runTest{b,a,dir->
        val log=File(out,"photo.txt")
        val first=savePlace(b,null,PlaceFields("甲店"),Preference(),Tags(),addTo=a)
        val other=savePlace(b,null,PlaceFields("丙店",hours="10:00-18:00",closed="周日"),Preference(),Tags(),addTo=a)
        val pic=adopt(stageIncoming(dir,newKey(),listOf(MediaSource("private.webp","image/webp"){app.resources.openRawResource(R.drawable.travel_magazine_canal)})),
            FileTarget(b,a,date=day,tripUuid=state(b,a).trip.tripUuid,kind="PHOTO")).single()
        val x=Stop(date=day,title="甲店",time="09:00",place=first.id,revision=first.currentRevisionId,photos=listOf(pic.id),
            opens="08:00",closes="09:00",lastEntry="08:55",closed="周一")
        val y=Stop(date=day,title="乙",time="11:00")
        val s=state(b,a)
        check(applyPlan(previewPlan(s,s.plan.insert(x).insert(y))))
        val t=state(b,a).trip
        // The proposed replacement must be explicitly included as a read-only reference.
        val req=TravelRequest(b,t,"冬","改","PLAN","PACKAGE","zh",setOf(day),setOf(x.id,y.id),
            placeVersions=setOf(other.currentRevisionId),scope=TripScope(fields=mapOf(other.currentRevisionId to setOf("name"))))
        val u=outbound(app,req,emptyList(),dir)
        val original=TripArchive.read(u.files.single{it.meta.role=="TRIP"}.file,dir)
        assertTrue(original.work.nodes.all{it.photos.isEmpty()})
        assertEquals("name",original.header.places.single{it.version==other.currentRevisionId}.fields.single().path)
        val path=File(out,"photo-change.yohaku-trip")
        val fresh=original.work.nodes.map{if(it.id==x.id)it.copy(title="丙店",time="10:00",place=other.id,revision=other.currentRevisionId)else it.copy(time="14:00")}
        TripArchive.write(original.copy(manifest=original.manifest.copy(exportId=newKey(),baseRootHash=original.manifest.rootHash),
            versions=original.versions.mapValues{(_,v)->v.copy(nodes=fresh)}),path)
        val ids=setOf(x.id,y.id)
        val pkg=TripArchive.read(path,dir).copy(edits=ids,sentTitles=original.work.nodes.associate{it.id to it.title})
        validatePackageChanges(original,pkg,TravelChanges(baseRootHash=original.manifest.rootHash,rootHash=pkg.manifest.rootHash,
            changed=ids.toList(),summary="冬"),u.context.trip!!)
        val planInput=outbound(app,req.copy(mode="PLAN"),emptyList(),dir)
        val c=planInput.context
        val steps=listOf(CommandStep("site","place.save",1,encoded(SuggestLocation("丙店")).jsonObject),
            CommandStep("x","node.save",1,encoded(SuggestStop("丙店",day,"10:00",uid=x.id,place=encoded(CommandRef("site","place")))).jsonObject,depends_on=listOf("site")),
            CommandStep("y","node.save",1,encoded(SuggestStop("乙",day,"14:00",uid=y.id)).jsonObject),
            CommandStep("bus","route.save",1,encoded(SuggestRoute(JsonPrimitive(x.id),JsonPrimitive(y.id),"BUS","快速",
                minutes=24,fare=TravelPrice(310,"JPY"))).jsonObject),
            CommandStep("select","route.select",1,encoded(SelectRoute(CommandRef("bus","route"))).jsonObject,depends_on=listOf("bus")))
        val plan=CommandPlan("yohaku.command-plan",1,newKey(),b,c.catalogDigest,c.contextDigest,steps=steps)
        val answer=TravelAnswer("yohaku.travel-result",1,"PLAN",c.submissionId,"task",1,"hash",b,t.tripUuid,null,
            c.catalogDigest,c.contextDigest,plan.plan_id,"冬",emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),plan)
        suspend fun review(mode:String):ImportReview{
            val opt=ImportOptions(b,ImportMode.MERGE,state(b,a).trip)
            return trialImport(if(mode=="PACKAGE")reviewImport(pkg,opt,u.baseline)else
                planProposal(TravelAuthorization(c,planInput.baseline,c.sources),answer,TravelEdits(),emptyList(),opt))
        }
        for(mode in listOf("PLAN","PACKAGE")){
            val r=review(mode)
            assertTrue(r.differences.any{it.protected&&!it.take&&it.conflict})
            val effects=r.differences.single{it.protected}.photoEffects
            assertTrue(effects.any{it.kind=="time"&&"10:00" in it.text})
            if(mode=="PLAN")assertTrue(effects.any{it.kind=="leg"&&"丙店 → 乙" in it.text}&&effects.any{it.kind=="cost"&&"310" in it.text})
            log.appendText("$mode · skipped $effects\n")
            assertTrue(r.differences.single{it.take}.label.contains("乙"))
            val record=applyImport(r)
            val after=state(b,a).plan.nodes
            assertTrue(x in after&&after.single{it.id==y.id}.time=="14:00")
            log.appendText("$mode · protected ${r.differences.first{it.protected}.label} · ${after.map{it.title+it.time}} · photos ${after.first().photos.size}\n")
            undoExchange(record)
            assertEquals("11:00",state(b,a).plan.nodes.single{it.id==y.id}.time)
        }
        val here=state(b,a)
        check(applyPlan(previewPlan(here,here.plan.copy(nodes=here.plan.nodes.map{it.copy(photos=emptyList())}))))
        for(mode in listOf("PLAN","PACKAGE")){
            val r=review(mode)
            val record=applyImport(r)
            val after=state(b,a).plan.nodes
            assertTrue(after.first().photos.isEmpty()&&after.first().place!=first.id&&after.first().title=="丙店")
            val moved=after.first()
            assertTrue(moved.closes.isEmpty()&&moved.lastEntry.isEmpty())
            assertEquals(if(mode=="PACKAGE")"10:00-18:00" else "",moved.opens)
            assertEquals(if(mode=="PACKAGE")"周日" else "",moved.closed)
            log.appendText("$mode · reopened after unlink · ${after.map{it.title+it.time}} · photos ${moved.photos.size} · ${moved.opens} ${moved.closed}\n")
            undoExchange(record)
        }
    }

    @Test fun longImage()=runTest{_,_,dir->
        val bitmap=Bitmap.createBitmap(1080,12000,Bitmap.Config.RGB_565)
        val canvas=Canvas(bitmap);canvas.drawColor(Color.WHITE)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{textSize=38f}
        repeat(197){canvas.drawText("13:51 小樽 → 15:06 岩内高校 ￥1,200  /  $it",40f,60f*it+46,paint)}
        val f=File(dir,"long.png")
        f.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        val page=SourcePage(IncomingFile("長図.png","image/png",f,f.length(),com.yohaku.expensetracker.data.cloud.sha256(f)),1)
        val slices=preparePages(listOf(page,page.copy(crop=listOf(0,0,1000,100))),dir)
        assertTrue(slices.size>=5)
        for((i,part) in slices.withIndex()){
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(part.file.path,bounds)
            assertEquals(1080,bounds.outWidth)
            if(i==slices.lastIndex)assertEquals(1200,bounds.outHeight)
            File(out,"slices.txt").appendText("$i ${part.meta.crop} ${bounds.outWidth} × ${bounds.outHeight}\n")
            part.file.copyTo(File(out,"slice-$i.png"),true)
        }
    }
}

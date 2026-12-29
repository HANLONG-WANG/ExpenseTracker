package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.backup.*
import com.yohaku.expensetracker.ui.features.travel.Endpoint
import com.yohaku.expensetracker.ui.features.travel.endpoint
import com.yohaku.expensetracker.ui.features.travel.mapUri
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.*
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import java.time.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TravelPlanStorageTest {
    private class Time:Clock(){
        var value=Instant.parse("2026-12-28T00:00:00Z")
        override fun instant()=value
        override fun getZone()=ZoneId.of("Asia/Tokyo")
        override fun withZone(zone:ZoneId)=fixed(value,zone)
    }
    @Test fun departureGenerationsClosedMergeAndHistory()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val folder=File(context.cacheDir,"plan-"+newKey()).apply{mkdirs()}
        val clock=Time()
        val db=openYohakuDatabase(context,File(folder,"test.db").path)
        val repo=LedgerRepository(db,clock,folder)
        val r=TravelRepository(repo)
        try{
            val b=repo.createBook("旅",Currency.JPY)
            repo.setActivityMode(b,true)
            val food=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
            val meal=repo.saveCategory(b,"食費",EntryKind.EXPENSE,null)
            val a=repo.saveActivity(b,"冬","2027-01-01","2027-01-03",null)
            val config=TripSettings("Asia/Tokyo")
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,config)))
            val first=r.state(b,a)
            val insurance=Order(title="保险",type="INSURANCE",state="USED")
            assertTrue(r.applyPlan(r.previewPlan(first,first.plan.reserve(insurance,clock.millis()),"ORDER",external=true)))
            val state=r.state(b,a)
            assertFalse(state.trip.departed)
            val n=Stop(date="2027-01-02",title="寿司",time="12:00",minutes=60)
            val me=r.details(b,a)!!.members.single().id
            val cost=Cost(n.id,n.title,Quote(TravelPrice(2500,"JPY")).allocate(listOf(me),me),food,"食事")
            val edit=r.previewPlan(state,state.plan.insert(n).price(cost,n.id))
            assertTrue(r.applyPlan(edit))
            assertFalse(r.applyPlan(edit))
            val original=r.state(b,a)
            val preview=r.previewPlan(original,original.plan.copy(nodes=listOf(n.copy(minutes=110))))
            clock.value=Instant.parse("2027-01-01T03:00:00Z")
            assertFalse(r.applyPlan(preview))
            val jan=r.state(b,a)
            assertEquals("CANDIDATE",jan.trip.baseline)
            assertEquals(60,r.version(jan.trip,jan.trip.baselineId!!).nodes.single().minutes)
            assertTrue(r.commit(r.preview(b,a,TripAction.CLOSE)))
            repo.saveActivity(b,"冬","2027-03-01","2027-03-03",null,id=a)
            assertEquals(2L,r.details(b,a)!!.trip.generation)
            assertTrue(repo.commitActivityDeletion(repo.previewActivityDeletion(b,a)))
            val migration=repo.previewCategoryOperation(b,food,CategoryOperation.MERGE_DELETE,meal)
            assertEquals(1,migration.planRefs.size)
            assertTrue(repo.commitCategoryOperation(migration))
            repo.restoreActivity(b,a)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,config.copy(shift=true))))
            val march=r.state(b,a)
            assertEquals("2027-03-02",march.plan.nodes.single().date)
            assertEquals(meal,march.plan.costs.single().category)
            assertEquals("食事",r.version(march.trip,jan.trip.baselineId!!).costs.single().categoryName)
            clock.value=Instant.parse("2027-03-01T03:00:00Z")
            val sealed=r.state(b,a)
            assertEquals(2,sealed.versions.count{it.reason=="DEPARTURE"})
            assertEquals(2500L,sealed.plan.total().total)
            r.chooseBaseline(sealed,null)
            repo.saveActivity(b,"冬","2027-04-01","2027-04-03",null,id=a)
            assertEquals(sealed.trip.baselineId,r.state(b,a).trip.baselineId)
            db.verifyTravel()
            assertTrue(r.commit(r.preview(b,a,TripAction.PURGE)))
            assertTrue(db.planDao().editions(b,a).isEmpty())
        }finally{db.close();folder.deleteRecursively()}
    }
    @Test fun optimizationAndUndoSurviveReopening()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,newKey()).apply{mkdirs()}
        val path=File(root,"trip.db").path
        val media=File(root,"media").apply{mkdirs()}
        var db=openYohakuDatabase(context,path)
        try{
            val repo=LedgerRepository(db,Time(),media)
            var r=TravelRepository(repo)
            val b=repo.createBook("旅",Currency.JPY)
            repo.setActivityMode(b,true)
            val day="2027-02-10"
            val zone="Asia/Tokyo"
            val a=repo.saveActivity(b,"北海道",day,day,null)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings(zone))))
            val me=r.details(b,a)!!.members.single().id
            suspend fun state()=r.state(b,a)
            val first=Stop(date=day,title="甲",time="09:00",mode="FLEX",minutes=20)
            val last=Stop(date=day,title="乙",mode="FLEX",minutes=20)
            val bus=Move(first.id,last.id,mode="LOCAL",departure=Stamp(day,"09:30",zone),arrival=Stamp(day,"09:36",zone),
                transit=listOf(TransitPart("甲","乙",day,"A",emptyList(),false,"1","fixture")))
            val manual=Move(first.id,last.id,mode="LOCAL",minutes=10)
            fun price(m:Move,v:Long)=Cost(m.id,"甲 → 乙",Quote(TravelPrice(v,"JPY")).allocate(listOf(me),me))
            val base=state().plan.replace(day,listOf(first,last)).withMove(bus).withMove(manual)
                .price(price(bus,180),bus.id).price(price(manual,300),manual.id)
            assertTrue(r.applyPlan(r.previewPlan(state(),base)))
            val before=state()
            val suggestion=before.plan.optimize(day,"ALL",0L,preferCost=true)
            val review=r.previewPlan(before,suggestion.result)
            assertEquals(before.plan,state().plan)
            assertTrue(r.applyPlan(review))
            db.close()
            db=openYohakuDatabase(context,path)
            r=TravelRepository(LedgerRepository(db,Time(),media))
            val stored=state()
            assertEquals(16,stored.plan.times(day).routeMinutes)
            assertEquals(180L,stored.plan.total().total)
            assertEquals(bus.transit,stored.plan.moves.single{it.active}.transit)
            val undo=r.previewUndo(stored)
            assertTrue(r.applyPlan(undo))
            assertEquals(before.plan,state().plan)
            assertFalse(r.applyPlan(review))
            assertFalse(r.applyPlan(undo))
        }finally{db.close();root.deleteRecursively()}
    }

    @Test fun selectedOrderAndUndoSurviveBackup()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,newKey()).apply{mkdirs()}
        var db=openYohakuDatabase(context,File(root,"trip.db").path)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        try{
            val repo=LedgerRepository(db,Time(),File(root,"attachments").apply{mkdirs()})
            var r=TravelRepository(repo)
            val b=repo.createBook("旅",Currency.JPY)
            repo.setActivityMode(b,true)
            val day="2027-02-10"
            val a=repo.saveActivity(b,"北海道",day,day,null)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            suspend fun state()=r.state(b,a)
            suspend fun edit(stops:List<Stop>){
                val now=state()
                assertTrue(r.applyPlan(r.previewPlan(now,now.plan.replace(day,stops))))
            }
            suspend fun switch(v:Edition,expected:List<Stop>){
                val now=state()
                val current=now.versions.single{it.id==v.id}
                val preview=r.previewRestore(now,current,setOf(day),false,false,true)
                assertEquals(expected,preview.after.stops(day))
                assertTrue(r.applyPlan(preview))
                assertEquals(expected,state().plan.stops(day))
                assertEquals(listOf(v.id),state().plan.selected.values.toList())
            }
            val start=Stop(date=day,title="運河",time="09:00",minutes=30)
            val park=Stop(date=day,title="公園",minutes=30)
            val meal=Stop(date=day,title="寿司",mode="FIXED",time="12:00",minutes=45)
            val coffee=Stop(date=day,title="珈琲",time="15:00",minutes=30)
            val before=listOf(start,park,meal)
            val after=listOf(start,meal,park)
            edit(before)
            val variants=mutableListOf<Pair<Edition,Edition>>()
            for(kind in listOf("selection","AM","day")){
                suspend fun save(name:String):Edition{
                    val x=state()
                    val plan=if(kind=="selection")x.plan.copy(window=listOf(park.id)) else x.plan
                    return r.saveVersion(x,name,listOf(day),plan,period=if(kind=="AM")kind else "")
                }
                val early=save("前")
                val late=save("後")
                edit(after) // reorder after activation
                switch(early,before)
                switch(late,after)
                if(kind=="day"){
                    edit(after+coffee)
                    switch(early,before)
                    assertTrue(r.applyPlan(r.previewUndo(state())))
                    assertEquals(after+coffee,state().plan.stops(day))
                    edit(after)
                }
                repeat(2){switch(early,before);switch(late,after)}
                assertEquals(after,r.version(state().trip,late.id).stops(day))
                variants+=early to late
                switch(early,before)
            }
            val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope){File(root,"test.preferences_pb")})
            val bank=repo.saveAccount(b,"THB",AccountType.BANK,Currency.THB,Money(Currency.THB,90000),day)
            val category=repo.saveCategory(b,"船票",EntryKind.EXPENSE,null)
            val payment=repo.saveEntry(b,EntryDraft(activityId=a,accountId=bank,categoryId=category,date=day,amount="120.75",baseAmount="550"))
            val refund=repo.saveRefund(b,RefundInput(payment,Money(Currency.THB,2075),bank,Money(Currency.THB,2075),Money(Currency.JPY,100),day,true))
            val prep=Preparation(listOf(CheckItem("eSIM",daysBefore=2)),enabled=true,rules=mapOf("TASK" to AlertRule(true,0)))
            r.savePrep(state().trip,prep)
            r.template(state().trip,"海外",prep.items)
            val archive=File(root,"order.yohaku")
            archive.outputStream().use{BackupService(context,repo,prefs).export(it)}
            db.close()
            val stage=File(root,"restore")
            val manifest=archive.inputStream().use{BackupArchive.extract(it,stage,DATABASE_VERSION)}
            prepareRestore(context,stage,manifest,File(root,"no-prefs"))
            db=openYohakuDatabase(context,File(stage,"ready/yohaku.db").path)
            r=TravelRepository(LedgerRepository(db,Time()))
            val restored=r.ledger.snapshot(r.ledger.dao.book(b)!!).first()
            assertEquals("THB",restored.eventById.getValue(payment).currency)
            assertEquals(prep,state().prep)
            assertEquals("海外",r.dao.templates(b).first().single().name)
            assertEquals(450L,restored.activitySpent(a))
            assertEquals(2075L,restored.benefits(refund).single().minor)
            for((early,late) in variants){switch(late,after);switch(early,before)}
            db.verifyTravel()
        }finally{scope.cancel();db.close();root.deleteRecursively()}
    }

    @Test fun overlappingPlansHotelCancellationAndRestoredTicket()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,"versions-"+newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(root,"test.db").path)
        val repo=LedgerRepository(db,Time(),File(root,"attachments"))
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        try{
            val r=TravelRepository(repo)
            val b=repo.createBook("旅",Currency.JPY)
            repo.setActivityMode(b,true)
            val a=repo.saveActivity(b,"北海道","2027-02-08","2027-02-15",null)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            val place=r.savePlace(b,null,PlaceFields("東京駅"),Preference(),Tags(),Cities.catalog(b)[1],addTo=a)
            val link=FacilityLink(b,place.id,place.currentRevisionId,"yahoo","https://map.yahoo.co.jp/v3/place/teaBfYi3M_o",repo.clock.millis())
            db.placeDao().save(link)
            val revised=r.savePlace(b,place,PlaceFields("東京駅",hours="09:00-18:00",phone="0000000000"),Preference(),Tags(),Cities.catalog(b)[1])
            val moved=r.savePlace(b,revised,PlaceFields("東京駅",address="別館"),Preference(),Tags(),Cities.catalog(b)[1])
            assertNull(db.placeDao().link(b,moved.id,moved.currentRevisionId,"yahoo"))
            val s=r.state(b,a)
            val me=r.details(b,a)!!.members.single().id
            val d3=s.plan.days[2].date
            val dates=s.plan.days.map{it.date}
            val noon=Stop(date=d3,title="寿司",time="12:00",mode="FIXED",minutes=45)
            val stop=Stop(date=d3,title="運河",time="09:37",minutes=60)
            val afternoon=Stop(date=d3,title="八音盒堂",time="14:00",minutes=40)
            val base=s.plan.copy(nodes=listOf(stop,noon))
            assertTrue(r.applyPlan(r.previewPlan(s,base)))
            val whole=r.saveVersion(r.state(b,a),"冬",dates)
            val rain=r.saveVersion(r.state(b,a),"雨",listOf(d3),base.copy(nodes=listOf(noon,afternoon)))
            assertTrue(r.applyPlan(r.previewRestore(r.state(b,a),whole,dates.toSet(),true,false)))
            val current=r.state(b,a)
            assertTrue(runCatching{r.previewRestore(current,rain,setOf(d3),true,false)}.isFailure)
            assertEquals(current,r.state(b,a))
            assertTrue(r.applyPlan(r.previewRestore(current,rain,setOf(d3),true,false,true)))
            val changed=r.state(b,a)
            assertEquals(listOf("寿司","八音盒堂"),changed.plan.stops(d3).map{it.title})
            assertTrue(r.applyPlan(r.previewUndo(changed)))
            assertEquals(base.nodes,r.state(b,a).plan.nodes)
            val pdf=java.io.ByteArrayOutputStream()
            val doc=android.graphics.pdf.PdfDocument()
            val page=doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(200,200,1).create())
            doc.finishPage(page);doc.writeTo(pdf);doc.close()
            val input=stageIncoming(root,newKey(),listOf(MediaSource("T.pdf","application/pdf"){pdf.toByteArray().inputStream()}))
            val asset=r.adopt(input,FileTarget(b,a,kind="TICKET",tripUuid=s.trip.tripUuid)).single()
            val stay=Stay(Stamp(dates[0],"15:00","Asia/Tokyo"),Stamp(dates[3],"11:00","Asia/Tokyo"))
            val hotel=Order(title="札幌",type="STAY",state="BOOKED",stay=stay,people=listOf(me),assets=listOf(asset.id))
            val ticket=Ticket(name="原票",type="PDF",order=hotel.id,people=listOf(me),proofs=listOf(Proof(asset.id,me)))
            val q=Quote(TravelPrice(45000,"JPY")).allocate(listOf(me),me,10000,10000)
            val cost=Cost(hotel.id,hotel.title,q,committed=true,dates=stay.nights)
            val saved=r.state(b,a)
            val booked=saved.plan.reserve(hotel,repo.clock.millis()).price(cost,hotel.id).copy(tickets=listOf(ticket))
            assertTrue(r.applyPlan(r.previewPlan(saved,booked,"ORDER",external=true)))
            val v=r.saveVersion(r.state(b,a),"原稿")
            val active=r.state(b,a)
            assertEquals(3,db.planRows().readNight(b,a).size)
            assertEquals(35000L,active.plan.total().due)
            assertTrue(repo.snapshot(repo.dao.book(b)!!).first().events.isEmpty())
            assertTrue(runCatching{r.detach(asset)}.isFailure)
            val cancel=active.plan.reserve(hotel.copy(state="CANCELLED",cancelFee=TravelPrice(9000,"JPY")),repo.clock.millis())
            assertTrue(r.applyPlan(r.previewPlan(active,cancel,"ORDER",external=true)))
            val undo=r.previewRestore(r.state(b,a),v,dates.toSet(),true,false)
            assertTrue(r.applyPlan(undo))
            val final=r.state(b,a)
            assertEquals("CANCELLED",final.plan.orders.single().state)
            assertEquals("VOID",final.plan.tickets.single().state)
            assertEquals(0L,final.plan.total().due)
            assertEquals(10000L,final.plan.total().declared)
            val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope){File(root,"b.preferences_pb")})
            val archive=File(root,"b.yohaku")
            archive.outputStream().use{BackupService(context,repo,prefs).export(it)}
            val stage=File(root,"restore")
            val manifest=archive.inputStream().use{BackupArchive.extract(it,stage,DATABASE_VERSION)}
            prepareRestore(context,stage,manifest,File(root,"no-prefs"))
            val restored=openYohakuDatabase(context,File(stage,"ready/yohaku.db").path)
            try{
                assertEquals(final.plan,TravelRepository(LedgerRepository(restored,Time())).state(b,a).plan)
                val saved=restored.placeDao().link(b,place.id,revised.currentRevisionId,"yahoo")
                assertEquals(link.copy(revisionId=revised.currentRevisionId),saved)
                val endpoint=Endpoint("東京駅",place.id,revised.currentRevisionId)
                val restoredRepo=TravelRepository(LedgerRepository(restored,Time()))
                assertEquals(link.url,mapUri(true,restoredRepo.endpoint(b,endpoint,false,"yahoo"),link=true).toString())
                assertNull(restoredRepo.endpoint(b,endpoint,false,"google").link)
                val file=restored.dao().file(b,asset.fileId!!)!!
                assertArrayEquals(pdf.toByteArray(),File(stage,"attachments/"+file.path).readBytes())
            }finally{restored.close()}
        }finally{scope.cancel();db.close();root.deleteRecursively()}
    }
}

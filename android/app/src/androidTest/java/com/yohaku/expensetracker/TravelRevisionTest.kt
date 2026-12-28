package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.backup.openYohakuDatabase
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class TravelRevisionTest {
    @Test fun adjacentSelectionsKeepUnassignedStops()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(root,"test.db").path)
        val repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"),ZoneOffset.UTC),root)
        try{
            val r=TravelRepository(repo)
            val b=repo.createBook("旅",Currency.JPY)
            repo.setActivityMode(b,true)
            val day="2027-02-10";val next="2027-02-11"
            val a=repo.saveActivity(b,"冬",day,next,null)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            suspend fun state()=r.state(b,a)
            suspend fun edit(p:Itinerary)=assertTrue(r.applyPlan(r.previewPlan(state(),p)))
            val park=Stop(date=day,title="公园",time="10:00",minutes=60)
            val lunch=Stop(date=day,title="午餐",time="12:00",minutes=40)
            val museum=park.copy(id=newKey(),title="美术馆")
            val ramen=lunch.copy(id=newKey(),title="拉面")
            val coffee=Stop(date=day,title="咖啡",time="11:15",minutes=20)
            val night=Stop(date=day,title="夜景",minutes=30)
            suspend fun pick(n:Stop)=r.saveVersion(state(),n.title,listOf(day),state().plan.copy(window=listOf(n.id)))
            edit(state().plan.copy(nodes=listOf(park,lunch)))
            val outdoors=pick(park)
            val meal=pick(lunch)
            edit(state().plan.replace(day,listOf(museum,lunch)))
            val indoors=pick(museum)
            edit(state().plan.replace(day,listOf(museum,ramen,night)))
            val noodles=pick(ramen)
            edit(state().plan.insert(coffee,ramen.id))
            suspend fun swap(target:Edition,first:Stop,last:Stop){
                val x=state()
                val preview=r.previewRestore(x,target,setOf(day),false,false)
                assertEquals(listOf(first,coffee,last,night),preview.after.stops(day))
                assertTrue(r.applyPlan(preview))
                assertEquals(preview.after,state().plan)
                assertEquals(2,state().plan.selected.size)
            }
            swap(outdoors,park,ramen)
            swap(meal,park,lunch)
            swap(indoors,museum,lunch)
            swap(noodles,museum,ramen)
            assertTrue(r.applyPlan(r.previewUndo(state())))
            assertEquals(listOf(museum,coffee,lunch,night),state().plan.stops(day))

            // Saving a wider edition must not turn a retained neighbour into
            // a member of the selection on the next switch.
            val zoo=park.copy(id=newKey(),date=next,title="動物園")
            val gallery=museum.copy(id=newKey(),date=next)
            val dining=lunch.copy(id=newKey(),date=next)
            val cafe=coffee.copy(id=newKey(),date=next)
            edit(state().plan.replace(next,listOf(zoo,dining)))
            val full=r.saveVersion(state(),"一日",listOf(next))
            edit(state().plan.replace(next,listOf(gallery,dining)))
            val single=r.saveVersion(state(),"一駅",listOf(next),state().plan.copy(window=listOf(gallery.id)))
            suspend fun apply(v:Edition)=assertTrue(r.applyPlan(r.previewRestore(state(),v,setOf(next),false,false,true)))
            apply(full)
            edit(state().plan.insert(cafe,dining.id))
            val second=r.saveVersion(state(),"もう一日",listOf(next))
            apply(single)
            assertEquals(listOf(gallery,cafe,dining),state().plan.stops(next))
            val changed=dining.copy(minutes=90,note="窓側")
            val view=night.copy(id=newKey(),date=next)
            val walk=Move(cafe.id,dining.id,minutes=14)
            val me=r.details(b,a)!!.members.single().id
            val fare=Cost(walk.id,"バス",Quote(TravelPrice(350,"JPY")).allocate(listOf(me),me))
            edit(state().plan.replace(next,listOf(gallery,cafe,changed,view)).withMove(walk).price(fare,walk.id))
            suspend fun choose(incoming:Boolean){
                val x=state()
                val choices=mapOf("scope" to incoming)
                val preview=r.mergePreview(x,second,setOf(next),false,false,choices)
                assertEquals(listOf("scope"),preview.conflicts.map{it.id})
                val review=r.previewRestore(x,second,setOf(next),false,false,true,choices)
                assertEquals(preview.plan,review.after)
                assertTrue(r.applyPlan(review))
                assertEquals(review.after,state().plan)
            }
            repeat(2){
                choose(false)
                assertEquals(listOf(zoo,cafe,changed,view),state().plan.stops(next))
                apply(single)
                assertEquals(listOf(gallery,cafe,changed,view),state().plan.stops(next))
                assertEquals(14,state().plan.moves.single{it.active}.minutes)
                assertEquals(fare,state().plan.costs.single())
                assertEquals(listOf(zoo,cafe,dining),r.version(state().trip,second.id).stops(next))
            }
            val draft=r.saveVersion(state(),"下書き")
            choose(true)
            assertEquals(listOf(zoo,cafe,dining),state().plan.stops(next))
            assertTrue(state().plan.costs.isEmpty())
            assertTrue(r.applyPlan(r.previewUndo(state())))
            choose(false)
            assertEquals(fare,state().plan.costs.single())
            assertTrue(r.applyPlan(r.previewRestore(state(),full,setOf(next),false,false,choices=mapOf("scope" to false))))
            assertEquals(listOf(zoo,changed,view),state().plan.stops(next))
            apply(draft)
            choose(false)
            apply(single)
            choose(false)
            assertEquals(listOf(zoo,cafe,changed,view),state().plan.stops(next))
            assertEquals(fare,state().plan.costs.single())
            assertEquals(14,state().plan.moves.single{it.active}.minutes)
        }finally{db.close();root.deleteRecursively()}
    }

    @Test fun restoredDayAndCrossDayOwnership()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(root,"test.db").path)
        val repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"),ZoneOffset.UTC),root)
        try{
            val r=TravelRepository(repo)
            val b=repo.createBook("旅",Currency.JPY)
            repo.setActivityMode(b,true)
            val day="2027-02-10";val next="2027-02-11"
            val a=repo.saveActivity(b,"冬",day,next,null)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            suspend fun state()=r.state(b,a)
            suspend fun edit(p:Itinerary)=assertTrue(r.applyPlan(r.previewPlan(state(),p)))
            val park=Stop(date=day,title="公园",time="10:00",minutes=60)
            val lunch=Stop(date=day,title="午餐",time="12:00",minutes=40)
            edit(state().plan.copy(nodes=listOf(park,lunch)))
            val sun=r.saveVersion(state(),"晴",listOf(day))
            edit(state().plan.copy(nodes=listOf(park.copy(title="美术馆"),lunch)))
            val rain=r.saveVersion(state(),"雨",listOf(day))
            val named=r.saveVersion(state(),"旧版")
            suspend fun switch(v:Edition,bring:Boolean=false,choices:Map<String,Boolean> = emptyMap()){
                assertTrue(r.applyPlan(r.previewRestore(state(),v,setOf(day),bring,false,choices=choices)))
            }
            edit(state().plan.copy(nodes=listOf(lunch)))
            switch(named)
            assertTrue(state().plan.selected.isEmpty())
            assertEquals(listOf(lunch),r.version(state().trip,rain.id).stops(day))
            // The restored museum belonged to the saved itinerary. The note
            // added after restoration is the only local change.
            assertTrue(r.mergePreview(state(),sun,setOf(day),false,false).conflicts.isEmpty())
            switch(sun)
            assertEquals(listOf(park,lunch),state().plan.stops(day))
            assertTrue(r.applyPlan(r.previewUndo(state())))
            val localLunch=lunch.copy(note="窓側")
            edit(state().plan.replace(day,listOf(state().plan.stops(day).first(),localLunch)))
            assertEquals("scope",r.mergePreview(state(),sun,setOf(day),false,false).conflicts.single().field)
            assertTrue(runCatching{switch(sun)}.isFailure)
            switch(sun,choices=mapOf("scope" to false))
            assertEquals(listOf(park,localLunch),state().plan.stops(day))
            switch(rain,choices=mapOf("scope" to true))
            assertEquals(park,r.version(state().trip,sun.id).stops(day).first())
            switch(sun)
            assertEquals(park,state().plan.stops(day).first())
            switch(rain)
            assertEquals(listOf(lunch),state().plan.stops(day))
            edit(state().plan.insert(park.copy(title="美术馆"),before=lunch.id))
            switch(sun);switch(rain)
            assertEquals("美术馆",state().plan.stops(day).first().title)
            edit(state().plan.transfer(setOf(park.id),next))
            val before=state().plan
            switch(sun,true)
            assertEquals(park,state().plan.stops(day).first())
            assertEquals(park.id,r.version(state().trip,rain.id).stops(next).single().id)
            assertTrue(r.applyPlan(r.previewUndo(state())))
            assertEquals(before,state().plan)
            switch(sun)
            assertEquals(park.id,state().plan.stops(next).single().id)
            switch(rain,true)
            assertEquals(park.id,state().plan.stops(next).single().id)
            assertEquals(park,r.version(state().trip,sun.id).stops(day).first())
            switch(sun,true);switch(rain,true)
            assertEquals(before,state().plan)
            // A shared-field conflict and an unrelated local edit need distinct choices.
            val local=before.copy(nodes=before.nodes.map{if(it.id==lunch.id)it.copy(note="本机") else it},
                days=before.days.map{if(it.date==day)it.copy(note="外出") else it})
            edit(local)
            val draft=r.saveVersion(state(),"待核")
            switch(draft)
            val remote=r.saveVersion(state(),"比较",listOf(next),state().plan.copy(
                nodes=state().plan.nodes.map{if(it.id==park.id)it.copy(title="水族馆") else it}))
            edit(state().plan.copy(nodes=state().plan.nodes.map{if(it.id==park.id)it.copy(title="动物园",minutes=45) else it}))
            val changes=r.mergePreview(state(),remote,setOf(next),false,false).conflicts
            val title=changes.single{it.field=="title"}
            assertTrue(changes.any{it.field=="scope"})
            val mixed=r.previewRestore(state(),remote,setOf(next),false,false,
                choices=mapOf(title.id to false,"scope" to true)).after
            assertEquals("动物园",mixed.stops(next).single().title)
            assertEquals(60,mixed.stops(next).single().minutes)
            assertEquals("本机",mixed.stops(day).single().note)

            // Stable membership across a partial replacement and a change of date.
            val cake=Stop(date=day,title="LeTAO",minutes=30)
            val aquarium=cake.copy(id=newKey(),title="水族馆")
            suspend fun pick(date:String,vararg stops:Stop):Edition{
                val x=state()
                return r.saveVersion(x,"选区",listOf(date),x.plan.copy(window=stops.map{it.id}))
            }
            edit(state().plan.replace(day,listOf(cake,lunch)))
            val first=pick(day,cake,lunch)
            edit(state().plan.replace(day,listOf(aquarium,lunch)))
            val second=pick(day,aquarium,lunch)
            assertEquals(first.groupId,second.groupId)
            switch(first)
            assertEquals(listOf(cake,lunch),state().plan.stops(day))
            switch(second)
            assertEquals(listOf(aquarium,lunch),state().plan.stops(day))
            edit(state().plan.transfer(setOf(aquarium.id),next))
            val tomorrow=pick(next,aquarium)
            assertEquals(listOf(tomorrow.id),state().plan.selected.values.toList())
            switch(second)
            assertEquals(listOf(aquarium,lunch),state().plan.stops(day))
            assertEquals(listOf(second.id),state().plan.selected.values.toList())
            db.verifyTravel()
        }finally{db.close();root.deleteRecursively()}
    }
    @Test fun shiftedBranchEditsUseOriginalDates()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(root,"test.db").path)
        val repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"),ZoneOffset.UTC),root)
        try{
            val r=TravelRepository(repo)
            val b=repo.createBook("旅",Currency.JPY)
            repo.setActivityMode(b,true)
            val old="2027-02-10";val next="2027-02-11"
            val a=repo.saveActivity(b,"冬",old,"2027-02-12",null)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            suspend fun state()=r.state(b,a)
            val start=Stop(date=old,title="駅")
            val park=Stop(date=old,title="公園")
            val museum=park.copy(id=newKey(),title="美術館")
            suspend fun save(n:Stop):Edition{
                val p=state().plan.copy(nodes=listOf(start,n),moves=emptyList()).withMove(Move(start.id,n.id,minutes=15))
                assertTrue(r.applyPlan(r.previewPlan(state(),p)))
                return r.saveVersion(state(),n.title,listOf(old))
            }
            val sun=save(park);val rain=save(museum)
            assertTrue(repo.commitActivity(repo.previewActivity(b,ActivityInput("冬",next,"2027-02-13",null,id=a,shift=true))))
            val moved=state().plan
            val saved=r.version(state().trip,sun.id)
            assertTrue(moved.shiftedFrom(saved))
            val dates=moved.days.map{it.date}
            assertFalse(saved.reschedule(dates,"Asia/Tokyo",false).shiftedFrom(saved))
            assertFalse(saved.reschedule(listOf(old)+dates,"Asia/Tokyo",false).shiftedFrom(saved))
            val edit=moved.withMove(moved.moves.single().copy(minutes=25))
            assertTrue(r.applyPlan(r.previewPlan(state(),edit)))
            suspend fun apply(v:Edition)=assertTrue(r.applyPlan(r.previewRestore(state(),v,v.scope(),false,true)))
            apply(sun)
            assertEquals(listOf("駅","公園"),state().plan.stops(next).map{it.title})
            val stored=r.version(state().trip,rain.id)
            assertEquals(listOf(start,museum),stored.stops(old))
            assertEquals(old,stored.moves.single().date)
            assertEquals(25,stored.moves.single().minutes)
            assertTrue(r.applyPlan(r.previewUndo(state())))
            assertEquals(edit,state().plan)
            apply(sun);apply(rain)
            assertEquals(edit,state().plan)
            db.verifyTravel()
        }finally{db.close();root.deleteRecursively()}
    }

    @Test fun branches()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(root,"test.db").path)
        val repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"),ZoneOffset.UTC),root)
        try{
            val r=TravelRepository(repo)
            val b=repo.createBook("旅",Currency.JPY)
            repo.setActivityMode(b,true)
            val day="2027-02-10"
            val a=repo.saveActivity(b,"冬",day,day,null)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            suspend fun state()=r.state(b,a)
            val am=Stop(date=day,title="A",time="09:00",minutes=30)
            val pm=Stop(date=day,title="B",time="14:00",minutes=40)
            val base=state().plan.copy(nodes=listOf(am,pm)).withMove(Move(am.id,pm.id,minutes=10))
            assertTrue(r.applyPlan(r.previewPlan(state(),base)))
            suspend fun save(name:String,id:String)=r.saveVersion(state(),name,listOf(day),
                base.copy(window=listOf(id)),period=if(id==am.id)"AM" else "PM")
            val rain=save("午前",am.id)
            val indoor=save("午後",pm.id)
            for(v in listOf(rain,indoor))assertTrue(r.applyPlan(r.previewRestore(state(),v,setOf(day),false,false)))
            assertEquals(setOf(rain.id,indoor.id),state().plan.selected.values.toSet())
            val branch=base.copy(nodes=listOf(am,pm.copy(title="C")))
            val alt=r.saveVersion(state(),"雪",listOf(day),branch)
            val here=state().plan.copy(days=base.days.map{it.copy(note="new")},moves=base.moves.map{it.copy(minutes=30)})
            assertTrue(r.applyPlan(r.previewPlan(state(),here)))
            val review=r.previewRestore(state(),alt,setOf(day),false,false,true)
            assertTrue(r.applyPlan(review))
            val after=TravelRepository(repo).state(b,a)
            assertEquals("new",after.plan.day(day).note)
            assertEquals(30,after.plan.moves.single().minutes)
            assertEquals("C",after.plan.nodes.last().title)
            assertTrue(r.applyPlan(r.previewUndo(after)))
            assertEquals(here,state().plan)
            val local=here.copy(nodes=listOf(am,pm.copy(title="D")))
            assertTrue(r.applyPlan(r.previewPlan(state(),local)))
            val conflicts=r.mergePreview(state(),alt,setOf(day),false,false).conflicts
            val conflict=conflicts.single{it.field=="title"}
            assertTrue(conflicts.any{it.field=="scope"})
            assertTrue(runCatching{r.previewRestore(state(),alt,setOf(day),false,false,true)}.isFailure)
            assertEquals("D",r.previewRestore(state(),alt,setOf(day),false,false,true,mapOf(conflict.id to false,"scope" to false)).after.nodes.last().title)
            assertEquals("C",r.previewRestore(state(),alt,setOf(day),false,false,true,mapOf(conflict.id to true,"scope" to false)).after.nodes.last().title)
            val food=repo.saveCategory(b,"食事",com.yohaku.expensetracker.domain.model.EntryKind.EXPENSE,null)
            val meal=repo.saveCategory(b,"食費",com.yohaku.expensetracker.domain.model.EntryKind.EXPENSE,null)
            val me=r.details(b,a)!!.members.single().id
            val cost=Cost(am.id,"A",Quote(TravelPrice(2500,"JPY")).allocate(listOf(me),me),food,"食事")
            assertTrue(r.applyPlan(r.previewPlan(state(),local.price(cost,am.id))))
            assertTrue(r.applyPlan(r.previewPlan(state(),local.copy(nodes=listOf(pm),moves=emptyList()))))
            assertTrue(repo.commitCategoryOperation(repo.previewCategoryOperation(b,food,CategoryOperation.MERGE_DELETE,meal)))
            assertTrue(r.applyPlan(r.previewUndo(state())))
            assertEquals(meal,state().plan.costs.single().category)
            assertEquals(2500L,state().plan.total().total)
            val leg=Segment(mode=Vehicle.TRAIN,from="A",to="B",depart=Stamp(day,"12:00","Asia/Tokyo"),arrive=Stamp(day,"12:30","Asia/Tokyo"))
            val train=Order(title="JR",type="TRANSPORT",people=listOf(me),segments=listOf(leg))
            assertTrue(r.applyPlan(r.previewPlan(state(),state().plan.reserve(train,0),"ORDER")))
            val use=UsePass(leg.id,me,TravelPrice(1000,"JPY"),TravelPrice(100,"JPY"))
            val pass=Ticket(name="一日乗車券",type="PASS",people=listOf(me),segments=listOf(leg.id),uses=listOf(use))
            val candidate=pass.copy(id=newKey(),state="CANDIDATE")
            val now=state()
            assertTrue(r.applyPlan(r.previewPlan(now,now.plan.copy(tickets=listOf(pass,candidate)),"TICKET")))
            assertEquals(1,db.planRows().readPassUse(b,a).size)
            assertEquals(2600L,state().plan.total().total)
            val end=pass.copy(end=Stamp(day,"11:59","Asia/Tokyo"))
            val expired=state().plan.copy(tickets=listOf(end,candidate.copy(state="VALID")))
            assertTrue(r.applyPlan(r.previewPlan(state(),expired,"TICKET")))
            assertEquals(candidate.id,db.planRows().readPassUse(b,a).single().ticketId)
            db.verifyTravel()
        } finally {db.close();root.deleteRecursively()}
    }
}

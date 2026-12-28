package com.yohaku.expensetracker

import android.graphics.Bitmap
import com.yohaku.expensetracker.data.backup.openYohakuDatabase
import androidx.compose.runtime.mutableStateOf
import com.yohaku.expensetracker.domain.travel.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.components.NoticeTone
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class TravelRecheckFlowTest {
    @get:Rule val ui=createComposeRule()
    private fun tap(tag:String) {
        ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
        if(ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().size<=1)ui.press(tag)
        else {
            val node=ui.onNodeWithTag(tag)
            if(ui.onAllNodes(hasTestTag(tag) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty())node.performScrollTo()
            node.performClick()
            ui.waitForIdle()
        }
    }
    private fun shot(name:String,pageOnly:Boolean=false) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.waitForIdle(350,5000)
        val context=instrumentation.targetContext
        val output=InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let{File(it)}?:context.getExternalFilesDir(null)
        val file=File(output,"travel-b/$name.png");file.parentFile!!.mkdirs();
        // Capture the library itself while Android's clipboard preview floats over later pages.
        val image=if(pageOnly)ui.onRoot().captureToImage().asAndroidBitmap() else instrumentation.uiAutomation.takeScreenshot()
        file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }
    private val d="2027-02-10"
    private val zone="Asia/Tokyo"
    private val clock=java.time.Clock.fixed(java.time.Instant.parse("2026-12-28T00:00:00Z"),java.time.ZoneId.of(zone))
    private fun shown(tag:String)=ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun enter(key:String,value:String){
        ui.onNodeWithTag("plan-field-"+key).performScrollTo().performTextReplacement(value)
        ui.waitForIdle()
    }
    private fun select(label:String,value:String){
        tap("select-trigger-"+label)
        ui.onAllNodesWithText(value).onLast().performScrollTo().performClick()
        ui.waitForIdle()
    }
    private fun closeSheet(){
        ui.onAllNodesWithTag("sheet-close").onLast().performClick()
        ui.waitForIdle()
    }

    @Test fun savedAlternativesRoundTrip()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,newKey()).apply{mkdirs()}
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope){File(root,"trip.preferences_pb")})
        var db=openYohakuDatabase(context,File(root,"trip.db").path).also{it.openHelper.writableDatabase}
        var repo=LedgerRepository(db,clock,File(root,"attachments").apply{mkdirs()})
        var vm=AppViewModel(repo,prefs,testReferenceRates(prefs,clock))
        val active=mutableStateOf<AppViewModel?>(vm)
        try{
            ui.setContent{active.value?.let{NativeApp(it,haptics=RecordingHapticOutput())}}
            val b=repo.createBook("冬",Currency.JPY,"magazine","zh")
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val a=repo.saveActivity(b,"北海道","2027-02-08","2027-02-15",null)
            suspend fun state()=vm.travel.state(b,a)
            assertTrue(vm.travel.commit(vm.travel.preview(b,a,TripAction.SAVE,TripSettings(zone))))
            val me=vm.travel.details(b,a)!!.members.single().id
            val canal=Stop(date=d,title="小樽运河",mode="FLEX",time="09:37",minutes=60)
            val cake=Stop(date=d,title="LeTAO",mode="FLEX",minutes=40)
            val music=Stop(date=d,title="八音盒堂",mode="FLEX",time="14:00",minutes=45)
            val p=state().plan.copy(nodes=listOf(canal,cake,music)).withMove(Move(canal.id,cake.id,minutes=6))
                .withMove(Move(cake.id,music.id,minutes=5))
                .price(Cost(cake.id,"LeTAO",Quote(TravelPrice(2000,"JPY")).allocate(listOf(me),me)),cake.id)
            assertTrue(vm.travel.applyPlan(vm.travel.previewPlan(state(),p)))
            val train=Order(title="JR",type="TRANSPORT",state="BOOKED",people=listOf(me),segments=listOf(
                Segment(mode=Vehicle.TRAIN,from="札幌",to="小樽",depart=Stamp(d,"08:52",zone),arrive=Stamp(d,"09:25",zone))))
            val jr=p.reserve(train,0).price(Cost(train.id,train.title,Quote(TravelPrice(800,"JPY")).allocate(listOf(me),me),committed=true,dates=listOf(d)),train.id)
            assertTrue(vm.travel.applyPlan(vm.travel.previewPlan(state(),jr,"ORDER",external=true)))
            fun Itinerary.names():List<String>{
                assertEquals(train.id,stops(d).first().order)
                assertEquals(800L,total().due)
                return stops(d).filter{it.order==null}.map{it.title}
            }
            prefs.select(b)
            fun open(){
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                ui.runOnIdle{vm.navigate("life")}
                tap("activity-open-"+a);tap("nav-plan");tap("day-3")
                ui.waitUntil(10000){shown("plan-node-"+jr.stops(d).first().id)}
            }
            fun apply(){
                tap("plan-apply")
                ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};!vm.busy.value && !shown("plan-apply")}
            }
            suspend fun save(name:String,period:String="当天",pickedId:String=canal.id):Edition{
                if(period=="选中"){
                    tap("plan-node-"+pickedId);tap("transfer-node")
                    ui.onNodeWithText("另存备选方案").performScrollTo().performClick()
                }else tap("plan-alternatives")
                enter("name",name)
                if(period !in listOf("当天","选中"))select("范围",period)
                if(period=="多日")select("结束日","D4 · 02-11")
                tap("version-save")
                ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};!vm.busy.value && ui.onAllNodesWithText(name,substring=true).fetchSemanticsNodes().isNotEmpty()}
                val state=state()
                val v=state.versions.single{it.name==name && it.reason=="ALT"}
                assertTrue(v.id in state.plan.selected.values)
                // The three dialogs have different heights. A coordinate click on
                // a background close icon can land in the foreground dialog.
                for(count in (if(period=="选中")3 else 1) downTo 1){
                    val close=ui.onAllNodesWithTag("sheet-close")
                    close.assertCountEquals(count)
                    close.onLast().flip()
                    ui.waitUntil(10000){close.fetchSemanticsNodes().size==count-1}
                }
                return v
            }
            suspend fun switch(to:Edition,expected:List<String>,evidence:String?=null){
                val overlap=state().overlaps(to)
                tap("plan-alternatives");tap("version-"+to.id)
                if(overlap.isNotEmpty()){
                    ui.waitUntil(10000){shown("replace-overlap")}
                    ui.onNodeWithTag("replace-overlap").performScrollTo().flip()
                }
                ui.waitUntil(10000){shown("version-preview") && ui.onNode(hasTestTag("version-preview") and isEnabled()).isDisplayed()}
                if(evidence!=null)shot(evidence+"-compare")
                tap("version-preview")
                ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};shown("plan-apply")}
                if(evidence!=null)shot(evidence+"-confirm")
                apply()
                val plan=state().plan
                assertEquals(expected,plan.names())
                assertEquals(to.id,plan.selected[to.groupId])
                assertFalse(overlap.any{it.id in plan.selected.values})
                assertEquals(if(cake.title in expected)2800L else 800L,plan.total().total)
                if(evidence!=null)shot(evidence+"-result")
            }
            fun rename(to:String){
                tap("plan-node-"+canal.id);tap("node-edit");enter("title",to);tap("stop-preview");apply()
            }
            suspend fun reopen(){
                ui.runOnIdle{active.value=null};ui.waitForIdle()
                vm.viewModelScope.cancel();db.close()
                db=openYohakuDatabase(context,File(root,"trip.db").path).also{it.openHelper.writableDatabase}
                repo=LedgerRepository(db,clock,File(root,"attachments").apply{mkdirs()})
                vm=AppViewModel(repo,prefs,testReferenceRates(prefs,clock))
                ui.runOnIdle{active.value=vm};open()
            }
            suspend fun roundTrip(first:Edition,one:List<String>,second:Edition,two:List<String>,key:String){
                suspend fun checkStored(){
                    for((v,names) in listOf(first to one,second to two)){
                        val saved=vm.travel.version(state().trip,v.id)
                        assertEquals(names,saved.names())
                        assertEquals(if(cake.title in names)2800L else 800L,saved.total().total)
                    }
                }
                repeat(2){i->
                    switch(first,one,if(i==0)key else null)
                    switch(second,two)
                    checkStored()
                }
                reopen()
                switch(first,one,key+"-reopen")
                checkStored()
                tap("plan-undo");apply()
                assertEquals(two,state().plan.names())
                assertEquals(second.id,state().plan.selected[second.groupId])
                checkStored()
            }
            open()
            tap("plan-day")
            enter("start","8:30")
            tap("day-preview")
            ui.onNodeWithText("请输入 24 小时",substring=true).assertIsDisplayed()
            shot("day-error");closeSheet();tap("activity-discard")
            tap("nav-add");tap("trip-add-TRANSPORT")
            enter("title","JR");enter("from0","札幌");enter("to0","小樽");enter("depart0","08:52");enter("arrive0","09:25")
            for((section,field) in listOf("segment-extra-0" to "meet0","booking-terms" to "cancelBy","quote-details" to "due")){
                tap(section);enter(field,"28:30");tap(section)
                ui.onNodeWithTag("plan-field-"+field).assertDoesNotExist()
                tap("booking-preview")
                ui.waitUntil(10000){shown("plan-field-"+field)}
                shot("error-"+field)
                if(field=="meet0"){
                    tap(section);tap("booking-preview")
                    ui.waitUntil(10000){shown("plan-field-"+field)}
                }
                ui.onNodeWithText("请输入 24 小时",substring=true).assertIsDisplayed()
                enter(field,"10:00")
            }
            closeSheet();tap("activity-discard")
            for((field,label) in listOf("buffer" to "缓冲（分）","last" to "停止入场","lock" to "锁定")){
                tap("plan-node-"+canal.id);tap("node-edit")
                if(field=="lock")ui.onNodeWithText("锁定顺序和日期").performScrollTo().performClick()
                else enter(field,if(field=="buffer")"5" else "16:00")
                tap("stop-preview")
                ui.waitUntil(10000){shown("plan-apply")}
                ui.onNodeWithText("小樽运河 · "+label).performScrollTo().assertExists()
                shot("preview-"+field)
                closeSheet();closeSheet();tap("activity-discard");closeSheet()
            }
            val sun=save("晴天")
            tap("plan-node-"+cake.id);tap("transfer-node");tap("remove-plan-node");apply()
            val rain=save("雨天")
            val sunny=listOf(canal.title,cake.title,music.title)
            val rainy=listOf(canal.title,music.title)
            repeat(2){i->
                switch(sun,sunny,if(i==0)"sun" else null)
                assertEquals(2800L,state().plan.total().total)
                switch(rain,rainy)
                assertEquals(800L,state().plan.total().total)
            }
            reopen()
            switch(sun,sunny)
            tap("plan-undo");apply()
            assertEquals(rain.id,state().plan.selected[rain.groupId])
            assertEquals(rainy,state().plan.names())
            val whole=save("慢游","整趟")
            roundTrip(sun,sunny,whole,rainy,"a-trip")
            switch(rain,rainy)
            rename("公园")
            val garden=save("公园")
            val outdoor=listOf("公园",music.title)
            val indoor=save("室内")
            tap("plan-node-"+canal.id);tap("transfer-node");tap("remove-plan-node");apply()
            tap("plan-add-"+d);tap("add-STOP");enter("title","美术馆")
            select("时间","灵活安排");enter("time","10:00");enter("minutes","60")
            tap("stop-preview");apply()
            val museum=listOf("美术馆",music.title)
            repeat(2){i->switch(garden,outdoor,if(i==0)"park" else null);switch(indoor,museum)}
            reopen();switch(garden,outdoor);switch(indoor,museum)
            for((v,names) in listOf(garden to outdoor,indoor to museum,sun to sunny,rain to rainy)){
                assertEquals(names,vm.travel.version(state().trip,v.id).names())
            }
            val morning=save("半日","上午")
            roundTrip(garden,outdoor,morning,museum,"b-am")
            switch(garden,outdoor)
            for(period in listOf("选中","上午","多日","整趟")){
                val first=save(period+"甲",period)
                rename(period+"新站")
                val second=save(period+"乙",period)
                val original=vm.travel.version(state().trip,first.id).names()
                switch(first,original)
                switch(second,listOf(period+"新站",music.title))
                assertEquals(when(period){"整趟"->8;"多日"->2;else->1},second.scope().size)
            }
            switch(rain,rainy)
            val outside=save("室外选区","选中")
            tap("plan-node-"+canal.id);tap("transfer-node");tap("remove-plan-node");apply()
            val inside=save("室内选区","选中",music.id)
            assertEquals(outside.groupId,inside.groupId)
            assertEquals(listOf(inside.id),state().plan.selected.values.toList())
            roundTrip(outside,rainy,inside,listOf(music.title),"e-selected")
            db.verifyTravel()
        }finally{vm.viewModelScope.cancel();db.close();scope.cancel();root.deleteRecursively()}
    }
    @Test fun vouchersAndConflicts()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val root=File(context.cacheDir,newKey()).apply{mkdirs()}
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope){File(root,"trip.preferences_pb")})
        val repo=LedgerRepository(db,clock,File(root,"attachments").apply{mkdirs()})
        val vm=AppViewModel(repo,prefs,testReferenceRates(prefs,clock))
        val r=vm.travel
        fun waitFor(tag:String)=ui.waitUntil(12000){check(vm.error.value==null){vm.error.value.toString()};shown(tag)&&!vm.busy.value}
        try{
            ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
            for((theme,language) in testLooks(this@TravelRecheckFlowTest)){
                val prefix="$theme-$language"
                val ja=language=="ja"
                val b=repo.createBook("旅",Currency.JPY,theme,language)
                repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
                repo.setActivityMode(b,true)
                val a=repo.saveActivity(b,"北海道","2027-02-08","2027-02-15",null)
                assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings(zone,guests=1))))
                suspend fun state()=r.state(b,a)
                val people=r.details(b,a)!!.members.map{it.id}
                fun at(time:String,date:String=d)=Stamp(date,time,zone).confirmed()
                val hotel=Order(title="札幌グランドホテル",type="STAY",state="BOOKED",people=people,count=2,provider="Yohaku Travel",reference="SGH-208051",
                    stay=Stay(at("15:00","2027-02-08"),at("11:00","2027-02-11"),room="ツイン",breakfast=if(ja)"朝食付き" else "含早餐"))
                val meal=Order(title="小樽政寿司 本店",type="MEAL",state="BOOKED",people=people,count=2,
                    start=at("12:00"),end=at("13:00"),reference="OT-311",address="小樽市花園1丁目",fields=mapOf("course" to "おまかせ","table" to "カウンター"))
                val gate=Order(title="小樽運河クルーズ",type="ENTRY",state="BOOKED",people=people,count=2,
                    start=at("16:00"),end=at("16:40"),reference="OTR-8816",deadline=at("15:45"),fields=mapOf("entrance" to "中央橋","tier" to "Day cruise"))
                val other=Order(title="小樽ガラス工房",type="OTHER",state="PENDING",people=people,count=2,start=at("17:00"),end=at("17:30"))
                val orders=listOf(hotel,meal,gate,other)
                val initial=state()
                var plan=initial.plan
                val files=orders.map{Ticket(name=it.title,type="LINK",order=it.id,people=people,url="https://example.com")}
                for((i,o) in orders.withIndex()){
                    val paid=listOf(10000L,0L,3000L,0L)[i]
                    val price=Quote(TravelPrice(listOf(45000L,6000L,8000L,2000L)[i],"JPY")).allocate(people,people.first(),paid,paid)
                    plan=plan.reserve(o,clock.millis()).price(Cost(o.id,o.title,price,committed=o.confirmed,dates=o.stay?.nights?:listOf(d)),o.id)
                }
                assertTrue(r.applyPlan(r.previewPlan(initial,plan.copy(tickets=files),"ORDER",external=true)))
                val date="2027-02-12"
                suspend fun place(name:String,address:String)=r.savePlace(b,null,PlaceFields(name,address=address),Preference(),Tags(),null,addTo=a)
                val station=place("小樽駅","稲穂2丁目");val aquarium=place("小樽水族館","祝津3丁目")
                val n=Stop(date=date,title="運河",time="09:00",minutes=30,mode="FLEX")
                val x=Stop(date=date,title="八音館",minutes=40,mode="FLEX")
                val y=Stop(date=date,title="公園",minutes=40,mode="FLEX")
                val z=Stop(date=date,title="LeTAO",minutes=30,mode="FLEX")
                val w=Stop(date=date,title="美術館",minutes=40,mode="FLEX")
                val first=state()
                val base=first.plan.copy(nodes=first.plan.nodes+listOf(n,x,y,z,w)).withMove(Move(n.id,x.id,minutes=5))
                assertTrue(r.applyPlan(r.previewPlan(first,base)))
                fun variant(local:Boolean):Itinerary{
                    val place=if(local)station else aquarium
                    val target=x.copy(place=place.id,revision=place.currentRevisionId)
                    val stop=n.copy(time=if(local)"09:10" else "10:30",minutes=if(local)45 else 70)
                    val cost=Cost(x.id,x.title,Quote(TravelPrice(if(local)500 else 800,"JPY")).allocate(people,null))
                    return base.replace(date,if(local)listOf(stop,target,w,z,y.copy(note="花"))else listOf(z,stop,target,w))
                        .withMove(base.moves.first().copy(mode=if(local)"BIKE" else "TRAIN"))
                        .price(cost,x.id)
                }
                val alt=r.saveVersion(state(),if(ja)"雨の日" else "雨天",listOf(date),variant(false))
                assertTrue(r.applyPlan(r.previewPlan(state(),variant(true))))
                prefs.select(b)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                ui.runOnIdle{vm.navigate("life")}
                tap("activity-open-"+a)
                tap("trip-orders")
                for((i,o) in orders.withIndex()){
                    tap("order-"+o.id);waitFor("edit-order")
                    shot(prefix+"-"+listOf("hotel","sushi","gate","other")[i])
                    closeSheet()
                }
                closeSheet()
                for((i,ticket) in files.take(3).withIndex()){
                    tap("trip-tickets");waitFor("wallet-"+ticket.id)
                    ui.onNodeWithTag("wallet-"+ticket.id).assertIsDisplayed()
                    shot(prefix+"-wallet-"+listOf("hotel","sushi","gate")[i])
                    closeSheet()
                    val old=state()
                    assertTrue(r.applyPlan(r.previewPlan(old,old.plan.copy(tickets=old.plan.tickets.map{if(it.id==ticket.id)it.copy(state="USED") else it}),"TICKET")))
                    ui.waitForIdle()
                }
                tap("nav-plan")
                tap("plan-alternatives");tap("version-"+alt.id)
                for(field in listOf("time","minutes","place","stop","sequence","move","price")){
                    waitFor("incoming-"+field)
                    ui.onNodeWithTag("incoming-"+field).performScrollTo()
                    if(field in listOf("minutes","stop","sequence","price"))shot(prefix+"-choice-"+field)
                    ui.onNodeWithTag("incoming-"+field).flip()
                    ui.waitForIdle()
                }
                tap("version-preview");waitFor("plan-apply")
                shot(prefix+"-chosen")
                tap("plan-apply")
                ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};!shown("plan-apply")&&!vm.busy.value}
                val saved=state().plan
                assertEquals(aquarium.id,saved.nodes.first{it.id==x.id}.place)
                assertEquals("TRAIN",saved.moves.single{it.active}.mode)
                assertEquals(800L,saved.total(date).total)
                val extra="2027-02-13"
                val garden=Stop(date=extra,title=if(ja)"公園" else "公园",time="10:00",minutes=60)
                assertTrue(r.applyPlan(r.previewPlan(state(),saved.copy(nodes=saved.nodes+garden))))
                val sun=r.saveVersion(state(),if(ja)"晴れ" else "晴天",listOf(extra))
                val indoor=r.saveVersion(state(),if(ja)"屋内" else "室内",listOf(extra))
                val updated=state().plan
                val museum=garden.copy(title=if(ja)"美術館" else "美术馆")
                assertTrue(r.applyPlan(r.previewPlan(state(),updated.replace(extra,listOf(museum)))))
                val draft=r.saveVersion(state(),"原稿")
                assertTrue(r.applyPlan(r.previewRestore(state(),draft,setOf(extra),false,false)))
                assertEquals(museum,r.version(state().trip,indoor.id).stops(extra).single())
                ui.waitForIdle()
                tap("plan-alternatives");tap("version-"+sun.id)
                waitFor("incoming-scope")
                ui.onNodeWithTag("version-preview").assertIsNotEnabled()
                ui.onNodeWithTag("incoming-scope").performScrollTo()
                shot(prefix+"-scope")
                ui.onNodeWithTag("incoming-scope").flip()
                tap("version-preview");waitFor("plan-apply");tap("plan-apply")
                ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};!shown("plan-apply")&&!vm.busy.value}
                assertEquals(garden,state().plan.stops(extra).single())
                val morning=r.saveVersion(state(),if(ja)"午前" else "上午",listOf(extra),period="AM")
                ui.waitForIdle()
                tap("plan-alternatives");tap("version-"+sun.id)
                waitFor("replace-overlap")
                ui.onNodeWithTag("replace-overlap").performScrollTo().flip()
                shot(prefix+"-overlap")
                assertTrue(morning.id in state().plan.selected.values)
                closeSheet();closeSheet()
                ui.runOnIdle{vm.back()};waitFor("activity-open-"+a)
            }
        }finally{vm.viewModelScope.cancel();db.close();root.deleteRecursively();scope.cancel()}
    }
}

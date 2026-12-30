package com.yohaku.expensetracker

import android.graphics.Bitmap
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
class TravelPlanFlowTest {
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
    @Test fun planBookingAndTicket()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(context.cacheDir,"travel-ui-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val media=File(context.cacheDir,"tb-media-"+UUID.randomUUID()).apply{mkdirs()}
        val repo=LedgerRepository(db,java.time.Clock.fixed(java.time.Instant.parse("2026-12-28T00:00:00Z"),java.time.ZoneId.of("Asia/Tokyo")),media)
        val vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock))
        fun shown(tag:String)=ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        fun waitFor(tag:String)=ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};shown(tag)&&!vm.busy.value}
        try {
            ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
            for((theme,language) in testLooks(this@TravelPlanFlowTest)) {
                val b=repo.createBook("旅",Currency.JPY,theme,language)
                repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
                repo.setActivityMode(b,true)
                val a=repo.saveActivity(b,if(language=="ja")"冬の北海道" else "北海道冬季旅行","2027-02-08","2027-02-15",Money(Currency.JPY,180000),true)
                repo.setActivityMode(b,true,a)
                val r=vm.travel
                val city=Cities.catalog(b)[1]
                assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=listOf(city),guests=1))))
                val date="2027-02-08"
                val ja=language=="ja"
                fun stamp(time:String,d:String=date)=Stamp(d,time,"Asia/Tokyo").confirmed()
                suspend fun node(name:String,category:String,time:String?,minutes:Int):Stop{
                    val place=r.savePlace(b,null,PlaceFields(name,category=category,hours="09:00–19:00"),Preference(),Tags(),city,addTo=a)
                    return Stop(date=date,title=name,time=time,minutes=minutes,mode="FLEX",place=place.id,revision=place.currentRevisionId,opens="09:00–19:00")
                }
                val canal=node(if(ja)"小樽運河" else "小樽运河","景点","09:37",110)
                val cake=node(if(ja)"洋菓子店" else "甜品店","甜品",null,40)
                val lunch=node(if(ja)"寿司店" else "寿司店","寿司","12:00",45).copy(mode="FIXED")
                val t=r.state(b,a)
                val plan=t.plan.copy(nodes=listOf(canal,cake,lunch)).withMove(Move(canal.id,cake.id,minutes=6))
                    .withMove(Move(cake.id,lunch.id,minutes=5))
                assertTrue(r.applyPlan(r.previewPlan(t,plan)))
                val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
                val h=Order(title=if(ja)"札幌ホテル" else "札幌酒店",type="STAY",state="BOOKED",people=listOf(me),address="札幌駅",
                    stay=Stay(stamp("15:00"),stamp("11:00","2027-02-11"),arrive=stamp("15:30"),room="Twin"))
                val q=Quote(TravelPrice(45000,"JPY")).allocate(listOf(me),me,10000,10000)
                val withHotel=plan.reserve(h,repo.clock.millis()).price(Cost(h.id,h.title,q,committed=true,dates=h.stay!!.nights),h.id)
                assertTrue(r.applyPlan(r.previewPlan(r.state(b,a),withHotel,"ORDER",external=true)))
                val pdf=java.io.ByteArrayOutputStream()
                android.graphics.pdf.PdfDocument().let{doc->
                    for(i in 1..2){
                        val page=doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(320,420,i).create())
                        val ink=android.graphics.Paint().apply{textSize=20f}
                        page.canvas.drawText("TEST   ·   SAPPORO   /   0$i",25f,80f,ink)
                        page.canvas.drawText("2027.02.08 — 02.11",25f,150f,ink)
                        page.canvas.drawLine(25f,170f,290f,170f,ink)
                        doc.finishPage(page)
                    }
                    doc.writeTo(pdf);doc.close()
                }
                val input=stageIncoming(media,newKey(),listOf(MediaSource("TB.pdf","application/pdf"){pdf.toByteArray().inputStream()}))
                val asset=r.adopt(input,FileTarget(b,a,kind="TICKET",tripUuid=t.trip.tripUuid)).single()
                val ticket=Ticket(name=if(ja)"宿泊確認書" else "住宿确认单",type="PDF",order=h.id,people=listOf(me),proofs=listOf(Proof(asset.id,me,page=2)))
                assertTrue(r.applyPlan(r.previewPlan(r.state(b,a),withHotel.copy(tickets=listOf(ticket)),"TICKET")))
                val members=r.details(b,a)!!.members.map{it.id}
                val d3="2027-02-10"
                val train=Segment(mode=Vehicle.TRAIN,from="札幌",to="小樽",depart=stamp("08:52",d3),arrive=stamp("09:25",d3),
                    meet=stamp("08:42",d3),operator="JR 北海道",details=mapOf("train" to "快速エアポート 81","platform" to "3","coach" to "4","class" to "指定席"),
                    seats=members.zip(listOf("12A","12B")).toMap(),destination=canal.place,destinationRev=canal.revision)
                val jr=Order(title="札幌 → 小樽",type="TRANSPORT",state="BOOKED",people=members,count=2,segments=listOf(train),reference="HK-209 814")
                val initial=r.state(b,a)
                val d3Canal=canal.copy(id=newKey(),date=d3,minutes=60)
                val d3Cake=cake.copy(id=newKey(),date=d3,title="LeTAO 小樽本店")
                val trainPlan=initial.plan.reserve(jr,0).insert(d3Canal).insert(d3Cake)
                val ride=trainPlan.nodes.first{it.segment==train.id}
                val price=Cost(jr.id,jr.title,Quote(TravelPrice(800,"JPY"),2,true).allocate(members,null),committed=true,
                    dates=listOf(d3),related=listOf(train.id))
                val withRail=trainPlan.withMove(Move(ride.id,d3Canal.id,minutes=12,meters=840)).withMove(Move(d3Canal.id,d3Cake.id,minutes=6))
                    .price(price,jr.id).anchors().reconcile()
                assertTrue(r.applyPlan(r.previewPlan(initial,withRail,"ORDER",external=true)))
                val railTicket=Ticket(name="JR 指定席",type="PDF",order=jr.id,segments=listOf(train.id),people=members,
                    start=stamp("08:52",d3),proofs=members.mapIndexed{i,id->Proof(asset.id,id,train.id,i+1)})
                val rail=r.state(b,a)
                assertTrue(r.applyPlan(r.previewPlan(rail,rail.plan.copy(tickets=listOf(ticket.copy(start=stamp("15:00","2027-02-11")),railTicket)),"TICKET")))
                val ic=repo.saveAccount(b,"Suica",AccountType.IC,Currency.JPY,Money(Currency.JPY,0),date)
                assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,r.details(b,a)!!.settings().copy(guests=0))))
                assertFalse(r.details(b,a)!!.members.single{it.id!=me}.active)
                if(theme=="magazine" && !ja){
                    val second=train.copy(id=newKey(),from="小樽",to="余市",depart=stamp("17:10",d3),arrive=stamp("17:40",d3),
                        meet=null,destination=null,destinationRev=null)
                    val returnTrip=jr.copy(id=newKey(),title="札幌 → 小樽 → 余市",segments=listOf(
                        train.copy(id=newKey(),depart=stamp("16:00",d3),arrive=stamp("16:40",d3),meet=null),second))
                    val multi=r.state(b,a)
                    assertTrue(r.applyPlan(r.previewPlan(multi,multi.plan.reserve(returnTrip,0),"ORDER",external=true)))
                    val multiTicket=railTicket.copy(id=newKey(),order=returnTrip.id,name="JR 連絡券",start=stamp("16:00",d3),
                        segments=returnTrip.segments.map{it.id},proofs=returnTrip.segments.flatMap{leg->
                            members.mapIndexed{i,id->Proof(asset.id,id,leg.id,i+1)}})
                    val set=r.state(b,a)
                    assertTrue(r.applyPlan(r.previewPlan(set,set.plan.copy(tickets=set.plan.tickets+multiTicket),"TICKET")))
                }
                val named=r.saveVersion(r.state(b,a),if(ja)"予約後" else "预订后")
                prefs.select(b)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                ui.runOnIdle{vm.navigate("life")}
                tap("activity-open-$a")
                waitFor("trip-orders")
                shot("$theme-$language-overview")
                tap("nav-plan")
                waitFor("plan-node-"+canal.id)
                shot("$theme-$language-plan")
                tap("plan-day");waitFor("day-preview")
                shot("$theme-$language-day");tap("sheet-close")
                tap("leg-"+cake.id);waitFor("move-preview")
                ui.onNodeWithTag("move-preview").assertIsNotEnabled()
                shot("$theme-$language-leg")
                if(theme=="magazine"){
                    tap(if(ja)"select-trigger-採用する運賃" else "select-trigger-采用票价")
                    ui.onNodeWithText("IC").performScrollTo().performClick()
                    tap("move-preview")
                    ui.onNodeWithText(if(ja)"入力してください · IC 運賃" else "请填写 · IC 票价").assertIsDisplayed()
                    shot("$theme-$language-fare-missing")
                    tap("sheet-close")
                    tap("activity-discard")
                }else tap("sheet-close")
                tap("plan-alternatives");waitFor("version-save")
                shot("$theme-$language-alt");tap("sheet-close")
                tap("nav-add");tap("trip-add-TRANSPORT");waitFor("booking-preview")
                shot("$theme-$language-transport")
                if(theme=="magazine" && !ja){
                    fun type(key:String,value:String){
                        ui.onNodeWithTag("plan-field-"+key).performScrollTo().performTextReplacement(value)
                    }
                    type("title","JR")
                    type("from0","小樽");type("depart0","14:00")
                    type("to0","札幌");type("arrive0","14:33")
                    type("amount","980")
                    ui.waitForIdle()
                    ui.onNodeWithTag("booking-preview").assertIsEnabled().flip()
                    waitFor("plan-apply")
                    shot("$theme-$language-transport-verify")
                    tap("plan-apply")
                    ui.waitUntil(10000){!vm.busy.value && !shown("plan-apply")}
                    val added=r.state(b,a).plan
                    assertEquals(980L,added.total().estimate)
                    assertEquals("PENDING",added.orders.first{it.title=="JR"}.state)
                }else tap("sheet-close")
                tap("plan-node-"+canal.id);tap("node-edit")
                waitFor("stop-preview")
                if(theme=="magazine"){
                    tap(if(ja)"select-trigger-時間" else "select-trigger-时间")
                    ui.onNodeWithText(if(ja)"固定" else "固定安排").performScrollTo().performClick()
                    tap("stop-preview")
                    ui.onNodeWithText(if(ja)"入力してください · 終了時刻" else "请填写 · 结束时间").assertIsDisplayed()
                    shot("$theme-$language-end-missing")
                    ui.onNodeWithTag("plan-field-end").performTextReplacement("28:00")
                    tap("stop-preview")
                    shot("$theme-$language-end-invalid")
                    ui.onNodeWithText(if(ja)"24時間表記" else "请输入 24 小时",substring=true).assertIsDisplayed()
                    tap(if(ja)"select-trigger-時間" else "select-trigger-时间")
                    ui.onNodeWithText(if(ja)"自由" else "灵活安排").performScrollTo().performClick()
                }
                ui.onNodeWithTag("plan-field-minutes").performScrollTo().performTextReplacement("60")
                ui.waitForIdle();ui.onNodeWithTag("stop-preview").assertIsEnabled().flip();waitFor("plan-apply")
                shot("$theme-$language-review")
                tap("plan-apply")
                ui.waitUntil(10000){!vm.busy.value && !shown("plan-apply")}
                assertEquals(32,r.state(b,a).plan.times(date).issues.single{it.code==Problem.GAP}.minutes)
                tap("plan-undo");tap("plan-apply")
                ui.waitUntil(10000){!vm.busy.value && !shown("plan-apply")}
                assertEquals(18,r.state(b,a).plan.times(date).issues.single{it.code==Problem.LATE}.minutes)
                if(theme=="magazine" && !ja){
                    val source=ui.onNodeWithTag("plan-node-"+canal.id)
                    val start=source.fetchSemanticsNode().boundsInRoot.center
                    val end=ui.onNodeWithTag("day-2").fetchSemanticsNode().boundsInRoot.center
                    source.performTouchInput{down(center)}
                    ui.mainClock.advanceTimeBy(800)
                    source.performTouchInput{
                        moveBy((end-start)*0.5f,50L)
                        moveBy((end-start)*0.5f,50L)
                        up()
                    }
                    waitFor("plan-apply")
                    shot("$theme-$language-drag")
                    tap("plan-apply")
                    ui.waitUntil(10000){!vm.busy.value && !shown("plan-apply")}
                    assertEquals("2027-02-09",r.state(b,a).plan.nodes.first{it.id==canal.id}.date)
                    tap("day-1")
                    tap("plan-undo");tap("plan-apply")
                    ui.waitUntil(10000){!vm.busy.value && !shown("plan-apply")}
                }
                tap("day-3")
                waitFor("plan-node-"+ride.id)
                shot("$theme-$language-rail-plan")
                ui.onNodeWithTag("plan-dates").performScrollToIndex(0)
                tap("day-1")
                waitFor("plan-node-"+cake.id)
                tap("plan-node-"+cake.id)
                tap("book-node")
                waitFor("booking-preview")
                shot("$theme-$language-meal")
                if(theme=="magazine" && !ja){
                    tap("link-ENTRY")
                    ui.onNodeWithTag("plan-field-start").performScrollTo().performTextReplacement("11:00")
                    ui.onNodeWithTag("booking-preview").flip()
                    waitFor("plan-apply")
                    shot("$theme-$language-linked")
                    tap("plan-apply")
                    ui.waitUntil(10000){!vm.busy.value && !shown("plan-apply")}
                    val linked=r.state(b,a).plan
                    assertEquals("ENTRY",linked.orders.single{it.linkedNode==cake.id}.type)
                    assertEquals(40,linked.nodes.single{it.id==cake.id}.minutes)
                    assertEquals(2,linked.moves.count{it.active && (it.from==cake.id || it.to==cake.id)})
                }else{
                    ui.onAllNodesWithTag("sheet-close").onLast().performClick()
                    ui.waitUntil(10000){!shown("booking-preview")}
                    tap("sheet-close")
                }
                tap("plan-multi");tap("plan-node-"+cake.id)
                shot("$theme-$language-multi")
                tap("nav-overview");tap("plan-versions")
                waitFor("version-"+named.id)
                shot("$theme-$language-versions")
                tap("version-"+named.id)
                waitFor("version-preview");shot("$theme-$language-restore")
                ui.onAllNodesWithTag("sheet-close").onLast().performClick()
                ui.waitUntil(10000){ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().size==1}
                tap("sheet-close");tap("trip-orders")
                waitFor("new-order")
                shot("$theme-$language-orders")
                tap("order-"+jr.id)
                waitFor("order-show")
                shot("$theme-$language-rail")
                tap("edit-order")
                waitFor("booking-preview")
                shot("$theme-$language-rail-form")
                ui.onAllNodesWithText(if(ja)"離脱済み" else "已退出",substring=true).onLast().assertExists()
                ui.onNodeWithTag("plan-field-arrive0").performScrollTo()
                shot("$theme-$language-rail-time")
                ui.onNodeWithTag("plan-field-note").performScrollTo()
                shot("$theme-$language-rail-terms")
                if(theme=="magazine" && !ja){
                    ui.onNodeWithTag("plan-field-note").performTextReplacement("靠窗")
                    ui.onNodeWithTag("booking-preview").flip()
                    waitFor("plan-apply")
                    shot("$theme-$language-note-only")
                    ui.onNodeWithText("— → 靠窗").assertExists()
                    tap("plan-apply")
                    ui.waitUntil(10000){!vm.busy.value && !shown("plan-apply")}
                    val saved=r.state(b,a).plan
                    assertEquals("VALID",saved.tickets.single{it.id==railTicket.id}.state)
                    assertEquals(jr.copy(note="靠窗"),saved.orders.single{it.id==jr.id})
                    tap("trip-orders")
                }else{
                    ui.onAllNodesWithTag("sheet-close").onLast().performClick()
                    ui.waitUntil(10000){!shown("booking-preview")}
                    ui.onAllNodesWithTag("sheet-close").onLast().performClick()
                    ui.waitUntil(10000){!shown("order-show")}
                }
                tap("order-"+h.id)
                shot("$theme-$language-hotel")
                ui.onAllNodesWithTag("sheet-close").onLast().performClick()
                ui.waitUntil(10000){!shown("order-"+h.id)||ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().size==1}
                tap("sheet-close");tap("trip-tickets")
                waitFor("wallet-"+ticket.id)
                shot("$theme-$language-wallet")
                tap("wallet-show")
                waitFor("ticket-display")
                ui.waitUntil(10000){ui.onAllNodesWithText("1 / 2").fetchSemanticsNodes().isNotEmpty()}
                shot("$theme-$language-rail-proof")
                ui.onAllNodesWithTag("page-back").onLast().performClick()
                ui.waitUntil(10000){!shown("ticket-display")}
                tap("wallet-"+ticket.id);tap("ticket-bright");tap("ticket-awake")
                ui.waitUntil(10000){ui.onAllNodesWithText("2 / 2").fetchSemanticsNodes().isNotEmpty()}
                shot("$theme-$language-ticket")
                fun highBrightnessWindow()=android.view.inspector.WindowInspector.getGlobalWindowViews().any{view->
                    val params=view.layoutParams as? android.view.WindowManager.LayoutParams
                    params?.screenBrightness==1f && params.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON!=0
                }
                assertTrue(ui.runOnIdle{highBrightnessWindow()})
                ui.onAllNodesWithTag("page-back").onLast().performClick()
                ui.waitUntil(10000){!shown("ticket-display")}
                assertFalse(ui.runOnIdle{highBrightnessWindow()})
                if(theme=="magazine" && !ja){
                    suspend fun ticketForm(name:String,kind:String){
                        tap("new-ticket");waitFor("ticket-preview")
                        ui.onNodeWithTag("plan-field-name").performTextReplacement(name)
                        tap("select-trigger-类型")
                        ui.onAllNodesWithText(kind).onLast().performScrollTo().performClick()
                        ui.waitForIdle()
                    }
                    suspend fun saveTicket(checkPage:Boolean=false){
                        ui.onNodeWithTag("ticket-preview").assertIsEnabled().flip()
                        waitFor("plan-apply")
                        if(checkPage){
                            ui.onNodeWithText("2 → 1").assertExists()
                            shot("$theme-$language-page-diff")
                        }
                        tap("plan-apply")
                        ui.waitUntil(10000){!vm.busy.value && !shown("plan-apply")}
                    }
                    val multi=r.state(b,a).plan.tickets.single{it.name=="JR 連絡券"}
                    tap("wallet-edit-"+multi.id)
                    waitFor("ticket-preview")
                    ui.onNodeWithTag("plan-field-page"+asset.id+"/3").performScrollTo().performTextReplacement("1")
                    shot("$theme-$language-multi-ticket")
                    saveTicket(checkPage=true)
                    val checked=r.state(b,a).plan.tickets.single{it.id==multi.id}
                    assertEquals(multi.proofs.dropLast(1)+multi.proofs.last().copy(page=1),checked.proofs)
                    assertEquals(members,checked.people)
                    tap("trip-tickets")
                    ticketForm("Suica","交通 IC 卡")
                    tap("select-trigger-交通 IC 账户")
                    ui.onAllNodesWithText("Suica").onLast().performScrollTo().performClick()
                    shot("$theme-$language-ic")
                    saveTicket()
                    assertEquals(ic,r.state(b,a).plan.tickets.single{it.type=="IC"}.account)
                    tap("trip-tickets")
                    ticketForm("一日乗車券","周游券")
                    ui.onNodeWithTag("plan-field-amount").performScrollTo().performTextReplacement("600")
                    tap("pass-leg-"+train.id)
                    tap("pass-rider-"+train.id+me)
                    ui.onNodeWithTag("plan-field-fare"+train.id+me).performScrollTo().performTextReplacement("800")
                    shot("$theme-$language-pass")
                    saveTicket()
                    val saved=r.state(b,a).plan
                    val pass=saved.tickets.single{it.type=="PASS"}
                    assertEquals(200L,saved.saving(pass,true)!!.minor)
                    assertEquals(1,db.planRows().readPassUse(b,a).size)
                    tap("trip-tickets")
                }
                tap("sheet-close")
                tap("nav-fees");tap("plan-costs")
                shot("$theme-$language-costs")
                tap("sheet-close")
                ui.pressMenu("activity-more","activity-edit")
                tap("date-field-0")
                ui.onNodeWithContentDescription("2027-02-09").performScrollTo().performClick()
                tap("activity-save")
                waitFor("activity-confirm-withdraw")
                ui.onNodeWithText(if(ja)"旅程への影響" else "行程影响").performScrollTo().performClick()
                shot("$theme-$language-dates")
                tap("activity-confirm-withdraw")
                ui.waitUntil(10000){!vm.busy.value && !shown("activity-confirm-withdraw")}
                assertEquals("2027-02-09",r.state(b,a).plan.days.first().date)
                ui.runOnIdle{vm.back()}
                waitFor("activity-open-$a")
            }
        } finally {vm.viewModelScope.cancel();scope.cancel();db.close();path.delete();media.deleteRecursively()}
    }
}

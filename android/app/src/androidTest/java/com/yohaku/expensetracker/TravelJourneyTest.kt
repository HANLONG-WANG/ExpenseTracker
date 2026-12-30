package com.yohaku.expensetracker

import android.graphics.Bitmap
import android.content.ContentUris
import android.content.ContentValues
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.platform.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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
class TravelJourneyTest {
    private val width=if(testOption("narrow"))320 else 384
    @get:Rule(order=0) val metrics=object:org.junit.rules.ExternalResource(){
        override fun before(){TravelTestActivity.width=width}
        override fun after(){TravelTestActivity.width=null}
    }
    @get:Rule(order=1) val ui=createAndroidComposeRule<TravelTestActivity>()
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
        val file=File(output,"travel-e/$name.png");file.parentFile!!.mkdirs();
        if(android.os.Build.VERSION.SDK_INT>=29)ui.runOnIdle{
            val windows=android.view.inspector.WindowInspector.getGlobalWindowViews().filter{it.isShown&&it.width>0}
            val facts=windows.map{view->
                val config=view.resources.configuration
                val dp=view.width/view.resources.displayMetrics.density
                "${config.screenWidthDp}dp @${config.densityDpi} sp×${config.fontScale} content=$dp"
            }
            File(file.parentFile,"windows.txt").appendText("$name $facts\n")
            check(windows.isNotEmpty()&&windows.all{v->
                val config=v.resources.configuration
                config.screenWidthDp==width&&config.fontScale==(if(width==320)1.3f else 1f)
            }){"Window metrics $name $facts"}
        }
        val image=if(pageOnly)ui.onRoot().captureToImage().asAndroidBitmap() else instrumentation.uiAutomation.takeScreenshot()
        file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val clock=object:java.time.Clock(){
        var now=java.time.Instant.parse("2026-12-28T00:00:00Z")
        override fun instant()=now
        override fun getZone()=java.time.ZoneId.of("Asia/Tokyo")
        override fun withZone(zone:java.time.ZoneId)=fixed(now,zone)
    }
    private fun withLedger(block:suspend (LedgerRepository,AppViewModel,AppPreferences,File)->Unit)=runBlocking<Unit> {
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(context.cacheDir,"travel-ui-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val media=File(context.cacheDir,"tb-media-"+UUID.randomUUID()).apply{mkdirs()}
        val repo=LedgerRepository(db,clock,media)
        val vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock))
        try {block(repo,vm,prefs,media)}
        finally {vm.viewModelScope.cancel();scope.cancel();db.close();path.delete();media.deleteRecursively()}
    }

    @Test fun selectedDaySurvivesTabChangeAndEntry()=withLedger{repo,vm,prefs,_->
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        for((theme,language) in testLooks(this@TravelJourneyTest)){
            val b=repo.createBook("旅",Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val a=repo.saveActivity(b,"冬の北海道","2027-02-08","2027-02-10",Money(Currency.JPY,58000),true)
            val r=vm.travel
            val city=Cities.catalog(b)[1]
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=listOf(city),guests=1))))
            prefs.select(b)
            ui.waitUntil(12000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            val look="$theme-$language"
            ui.waitUntil(10000){ui.onAllNodesWithTag("activity-open-$a").fetchSemanticsNodes().isNotEmpty()}
            shot("$look-life")
            tap("activity-open-$a")
            ui.waitUntil(10000){ui.onAllNodesWithTag("trip-checklist").fetchSemanticsNodes().isNotEmpty()}
            shot("$look-overview")
            tap("nav-plan");tap("day-2");tap("nav-fees")
            shot("$look-fees")
            tap("nav-overview");tap("nav-add")
            shot("$look-add")
            tap("trip-entry")
            ui.waitUntil(10000){vm.entry.value?.activityId==a}
            assertEquals("2027-02-09",vm.entry.value!!.date)
            ui.runOnIdle{vm.leaveEntry(b,false,"life")}
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
        }
    }

    @Test fun journey()=withLedger{repo,vm,prefs,media->
        fun waitFor(tag:String)=ui.waitUntil(12000){
            check(vm.error.value==null){vm.error.value.toString()}
            ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value
        }
        fun back(){
            ui.onAllNodesWithTag("sheet-close").onLast().performClick()
            ui.waitForIdle()
        }
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        for((theme,language) in testLooks(this@TravelJourneyTest)){
            val look="$theme-$language"
            val b=repo.createBook("旅",Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val d="2027-02-08"
            clock.now=java.time.Instant.parse("2027-02-01T00:00:00Z")
            val a=repo.saveActivity(b,if(language=="ja")"冬の北海道" else "北海道冬季旅行",d,"2027-02-09",Money(Currency.JPY,180000),true)
            val r=vm.travel
            val city=Cities.catalog(b)[1]
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=listOf(city)))))
            val site=r.savePlace(b,null,PlaceFields("小樽運河",latE7=432006000,lngE7=1410010000),Preference(liked=true),Tags(),city,addTo=a)
            val n=Stop(date=d,title="小樽運河",place=site.id,revision=site.currentRevisionId,time="10:00",minutes=50,mode="FLEX")
            val order=Order(title="寿司",type="MEAL",state="BOOKED",start=Stamp(d,"12:00",city.zoneId),
                cancelBy=Stamp("2027-02-07","12:00",city.zoneId),reference="PRIVATE",lead=120)
            val before=r.state(b,a)
            val p=before.plan.insert(n).reserve(order,clock.millis())
            assertTrue(r.applyPlan(r.previewPlan(before,p,"ORDER",external=true)))
            val check=CheckItem("eSIM",daysBefore=2)
            val prep=Preparation(listOf(check,CheckItem("USB",packing=true,quantity=3,packed=1)))
            r.savePrep(r.state(b,a).trip,prep)
            val input=stageIncoming(media,newKey(),listOf(MediaSource("canal.webp","image/webp"){context.resources.openRawResource(R.drawable.travel_magazine_canal)}))
            val photo=r.adopt(input,FileTarget(b,a,kind="PHOTO",tripUuid=before.trip.tripUuid)).single()
            r.photo(r.state(b,a).trip,photo,d,site.id,false)
            assertEquals(site.id,r.places.assets(b,a).first().single().placeId)
            val saved=r.state(b,a)
            val event=saved.plan.events(saved.prep,city.zoneId).single{it.kind==AlertKind.MEAL}
            r.changeAlert(saved,event,prep,0)
            assertEquals(0,r.state(b,a).plan.orders.single().lead)
            r.template(r.state(b,a).trip,"A",prep.items.take(1))
            assertEquals(2,r.dao.templates(b).first().single().items().single().daysBefore)
            prefs.select(b)
            ui.waitUntil(12000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            tap("activity-open-$a")
            waitFor("trip-checklist")
            shot("$look-before")
            tap("trip-checklist");waitFor("check-add");shot("$look-list")
            tap("check-templates");shot("$look-template");back()
            tap("check-pack");tap("check-done")
            ui.waitUntil(10000){runBlocking{r.dao.preparation(b,a)!!.read().items.last().done}}
            tap("trip-alerts");shot("$look-alerts");back()
            tap("trip-calendar");shot("$look-calendar");back();back()
            clock.now=java.time.Instant.parse("2027-02-08T00:30:00Z")
            val current=r.state(b,a)
            assertNotNull(current.trip.baselineId)
            val book=repo.dao.book(b)!!
            if(visualEnabled())widgetShot("$look-widget",book,current.trip,current.plan)
            r.selectHome(b,a,true)
            ui.runOnIdle{vm.returnToRoute("home")}
            waitFor("trip-home");shot("$look-home")
            tap("trip-home");waitFor("today-arrive-"+n.id);shot("$look-today")
            tap("today-arrive-"+n.id)
            ui.waitUntil(10000){runBlocking{r.dao.history(b).first().isNotEmpty()}}
            val state=r.state(b,a)
            assertEquals("EFFECTIVE",state.trip.baseline)
            assertEquals(site.currentRevisionId,r.dao.history(b).first().single().revisionId)
            assertNull(repo.dao.features(b)!!.activeActivityId)
            val copy=r.copyPreview(state.trip,"二月","2028-02-14","2028-02-15",CopyOptions(alerts=true))
            val copied=r.state(b,r.copyTrip(copy))
            assertEquals("INTENT",copied.plan.orders.single().state)
            assertTrue(copied.plan.orders.single().reference.isEmpty()&&copied.plan.tickets.isEmpty()&&copied.plan.facts.isEmpty())
            assertTrue(r.places.assets(b,copied.trip.activityId).first().isEmpty())
            assertTrue(!copied.prep.enabled&&copied.prep.items.all{it.packed==0})
            assertEquals("2028-02-12",copied.prep.items.first().deadline(copied.trip.reviewedStart,city.zoneId)!!.date)
            val end=repo.previewActivity(b,ActivityInput("北海道",d,"2027-02-09",Money(Currency.JPY,180000),ended=true,id=a))
            assertTrue(repo.commitActivity(end));assertNull(r.dao.home(b).first())
            waitFor("trip-review");tap("trip-review");waitFor("review-report");shot("$look-review")
            tap("review-compare");shot("$look-compare");back()
            tap("review-report");shot("$look-report");back()
            tap("review-photos");shot("$look-album");back()
            tap("review-copy");shot("$look-copy");back();back()
            ui.runOnIdle{vm.returnToRoute("life")}
            tap("life-world");waitFor("stamp-"+city.id);shot("$look-world")
            tap("stamp-"+city.id);waitFor("archive-"+a);shot("$look-city");tap("archive-"+a);shot("$look-archive")
            back();back();back()
            ui.runOnIdle{vm.returnToRoute("home")}
            if(look=="magazine-zh"||!visualEnabled()){
                checkCalendar(state.trip)
                r.db.verifyTravel()
            }
        }
    }

    private fun widgetShot(name:String,book:BookEntity,trip:Trip,plan:Itinerary)=ui.runOnIdle{
        val target=InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")!!
        val today=plan.today(clock.instant(),trip.defaultZone)
        val rv=journeyView(context,book,trip to today,"北海道")
        val view=rv.apply(ui.activity,android.widget.FrameLayout(ui.activity))
        val density=ui.activity.resources.displayMetrics.density
        fun dp(n:Int)=(n*density).toInt()
        fun measure(n:Int)=android.view.View.MeasureSpec.makeMeasureSpec(dp(n),android.view.View.MeasureSpec.EXACTLY)
        view.measure(measure(width-40),measure(180));view.layout(0,0,view.measuredWidth,view.measuredHeight)
        val image=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(image))
        File(target,"travel-e/$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }

    private fun checkCalendar(t:Trip){
        val shared=context.getSharedPreferences("test-cal-"+newKey(),0)
        val rows=mutableMapOf<Long,CalendarValue>()
        var serial=0L
        val provider=object:CalendarBackend{
            override fun calendars()=listOf(3L to "TEST")
            override fun read(calendar:Long,id:Long)=rows[id]
            override fun matches(calendar:Long,value:CalendarValue,token:String)=rows.filterValues{it==value}.keys.toList()
            override fun write(link:CalendarLink,local:CalendarValue?,expected:CalendarValue?):Long? {
                if(local==null){rows.remove(link.event);return null}
                val id=link.event?:++serial
                rows[id]=local
                return id
            }
        }
        val cal=TripCalendar(context,provider,shared)
        val v=CalendarValue("Transit",0,100,"Asia/Tokyo","Asia/Bangkok",0)
        fun preview(value:CalendarValue?)=cal.preview(t,3,"x",value)
        cal.apply(t,3,"x",preview(v))
        assertEquals("SAME",preview(v).action)
        val update=v.copy(end=300)
        cal.apply(t,3,"x",preview(update))
        assertEquals(1L,serial)
        rows[1]=update.copy(end=500)
        val conflict=preview(v)
        assertEquals("CONFLICT",conflict.action)
        cal.apply(t,3,"x",conflict,"DRAFT")
        assertEquals(500L,cal.bound(t).single().draft!!.end)
        shared.edit().clear().commit()
        assertEquals("MATCH",preview(rows[1]).action)
        cal.apply(t,3,"x",preview(rows[1]),"MATCH",1)
        cal.apply(t,3,"x",preview(null))
        assertTrue(rows.isEmpty()&&cal.bound(t).isEmpty())
        cal.apply(t,3,"x",preview(v))
        assertTrue(cal.retired(t.bookId,setOf(t.tripUuid)).isEmpty())
        val retired=cal.retired(t.bookId,emptySet()).entries.single()
        rows[serial]=update
        fun finish(remove:Boolean)=cal.finishRetired(t.bookId,emptySet(),retired.key,retired.value,remove)
        assertThrows(IllegalArgumentException::class.java){finish(true)}
        assertTrue(cal.bound(t).isNotEmpty())
        finish(false)
        assertEquals(update,rows[serial])
        assertTrue(cal.bound(t).isEmpty())
    }

    @Test fun reviewFixes()=withLedger{repo,vm,prefs,_->
        fun waitFor(tag:String)=ui.waitUntil(10000){
            check(vm.error.value==null){vm.error.value.toString()}
            ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value
        }
        fun click(label:String){
            val match=hasText(label,substring=true) and hasClickAction()
            ui.waitUntil(8000){ui.onAllNodes(match).fetchSemanticsNodes().isNotEmpty()}
            val n=ui.onAllNodes(match).onLast()
            if(ui.onAllNodes(match and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty())n.performScrollTo()
            n.performClick();ui.waitForIdle()
        }
        fun back(){ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()}
        val sandbox=testOption("isolatedJourney")&&context.packageName.substringAfterLast(".").startsWith("tripe")
        val denied=object:androidx.activity.result.ActivityResultRegistryOwner{
            override val activityResultRegistry=object:androidx.activity.result.ActivityResultRegistry(){
                override fun <I,O> onLaunch(requestCode:Int,contract:androidx.activity.result.contract.ActivityResultContract<I,O>,input:I,options:androidx.core.app.ActivityOptionsCompat?){
                    check(contract is androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions)
                    dispatchResult(requestCode,mapOf(android.Manifest.permission.POST_NOTIFICATIONS to false))
                }
            }
        }
        ui.setContent{
            androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides denied){
                NativeApp(vm,haptics=RecordingHapticOutput())
            }
        }
        for((theme,language) in testLooks(this@TravelJourneyTest)){
            val ja=language=="ja"
            fun w(zh:String,jp:String)=if(ja)jp else zh
            val look="$theme-$language"
            val d="2027-02-08"
            clock.now=java.time.Instant.parse("2027-02-01T00:00:00Z")
            val b=repo.createBook("旅",Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val title=w("北海道冬季旅行","冬の北海道")
            val a=repo.saveActivity(b,title,d,"2027-02-09",Money(Currency.JPY,180000),true)
            val r=vm.travel
            val city=Cities.catalog(b)[1]
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings(city.zoneId,cities=listOf(city)))))
            val site=r.savePlace(b,null,PlaceFields("小樽運河"),Preference(),Tags(),city,addTo=a)
            val canal=Stop(date=d,title="小樽運河",place=site.id,revision=site.currentRevisionId,time="10:00",minutes=50,mode="FLEX")
            val sushi=Order(title="寿司",type="MEAL",state="BOOKED",start=Stamp(d,"12:00",city.zoneId),cancelBy=Stamp("2027-02-07","12:00",city.zoneId))
            val wish=Order(title="展望台",type="ENTRY",state="INTENT",start=Stamp(d,"15:00",city.zoneId),sale=Stamp("2027-02-02","09:00",city.zoneId))
            val state=r.state(b,a)
            val p=state.plan.insert(canal).reserve(sushi,clock.millis()).reserve(wish,clock.millis())
            val lunch=p.nodes.single{it.order==sushi.id}
            val plan=p.withMove(Move(canal.id,lunch.id,minutes=15,meters=1250))
            check(r.applyPlan(r.previewPlan(state,plan,"ORDER",external=true)))
            val usb=CheckItem("USB",packing=true,quantity=5,packed=1)
            val list=listOf(usb,CheckItem("eSIM",daysBefore=8),CheckItem("Wi-Fi"),CheckItem("JR"),CheckItem("IC"))
            r.savePrep(r.state(b,a).trip,Preparation(list))
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life/"+a)}
            waitFor("prep-all")
            ui.onNodeWithTag("prep-all").performScrollTo();shot("$look-urgent")
            tap("prep-all")
            ui.onNodeWithTag("prep-all").performScrollTo();shot("$look-all")
            val label=w("已核对","確認済み")
            val actions=listOf("展望台","寿司").map{
                ui.onNodeWithTag("toggle-$label · $it").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            }
            ui.runOnUiThread{actions.forEach{it()}}
            ui.waitUntil(8000){runBlocking{r.dao.preparation(b,a)!!.read().reviewed.size==2}}
            assertNull(vm.error.value)
            shot("$look-checked")
            tap("trip-checklist");tap("check-pack")
            val plus=ui.onNodeWithTag("pack-add-"+usb.id)
            plus.performScrollTo()
            plus.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick){action->repeat(3){action()}}
            ui.waitUntil(8000){runBlocking{r.dao.preparation(b,a)!!.read().items.first().packed==4}}
            assertNull(vm.error.value);shot("$look-pack")
            tap("trip-alerts")
            if(sandbox){
                tap("journey-permission");waitFor("journey-settings")
                shot("$look-permission");tap("journey-later")
            }
            click("寿司");shot("$look-alert");back();back();back()
            clock.now=java.time.Instant.parse("2027-02-08T02:30:00Z")
            ui.runOnIdle{vm.returnToRoute("home")}
            waitFor("trip-home");shot("$look-pending-home")
            if(visualEnabled())widgetShot("$look-widget-pending",repo.dao.book(b)!!,state.trip,plan)
            tap("trip-home");waitFor("today-arrive-"+canal.id)
            ui.onNodeWithTag("today-arrive-"+canal.id).performScrollTo();shot("$look-pending")
            tap("today-arrive-"+canal.id)
            ui.waitUntil(8000){ui.onAllNodesWithTag("sheet-close").fetchSemanticsNodes().isNotEmpty()}
            shot("$look-late");back()
            if(visualEnabled()){
                tap("nav-fees");tap("money-limits");waitFor("plan-field-budget")
                ui.onNodeWithTag("plan-field-budget").performScrollTo().performTextReplacement("160000")
                ui.runOnIdle{vm.journeyTarget.value=JourneyTarget(b,a,state.trip.tripUuid,"overview",d,"")}
                waitFor("journey-stay");shot("$look-unsaved")
                tap("journey-discard");waitFor("today-arrive-"+canal.id)
            }else{
                tap("visit-skip-"+canal.id);tap("plan-apply")
                ui.waitUntil(8000){runBlocking{r.state(b,a).plan.nodes.single{it.id==canal.id}.skipped}}
                val remaining=r.state(b,a).plan
                assertTrue(remaining.facts.isEmpty())
                assertTrue(remaining.orders.single{it.id==sushi.id}.confirmed)
                assertEquals(lunch.id,remaining.today(clock.instant(),city.zoneId).upcoming.first().stop.id)
            }
            clock.now=java.time.Instant.parse("2027-02-11T00:00:00Z")
            ui.runOnIdle{vm.returnToRoute("home")}
            ui.runOnIdle{vm.navigate("life/"+a)}
            waitFor("trip-review");shot("$look-returned")
            if(look=="magazine-zh"||!visualEnabled()){
                ui.runOnIdle{vm.returnToRoute("life")}
                tap("activity-create");tap("activity-kind-travel")
                click(w("从以前的旅行复制","以前の旅をコピー"));click(title)
                click(w("选择日期","日付を選択"));click(w("7 天后","7日後"))
                click(w("预览","プレビュー"));click(w("创建新旅行","新しい旅を作成"));tap("copy-open")
                waitFor("trip-checklist")
                ui.runOnIdle{vm.back()}
                waitFor("activity-create")
                ui.onNodeWithTag("activity-kind-travel").assertDoesNotExist()
                assertEquals(2,r.dao.observeTrips(b).first().size)
                shot("$look-back")
            }
            ui.runOnIdle{vm.returnToRoute("home")}
        }
    }

    @Test fun paidPlaceRemovedFromPlan()=withLedger{repo,vm,prefs,_->
        val r=vm.travel
        val day="2027-02-08"
        val b=repo.createBook("旅",Currency.JPY,"magazine","zh")
        repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true));repo.setActivityMode(b,true)
        val a=repo.saveActivity(b,"北海道",day,"2027-02-09",null)
        val city=Cities.catalog(b)[1]
        check(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings(city.zoneId,cities=listOf(city)))))
        val site=r.savePlace(b,null,PlaceFields("運河店",latE7=432006000,lngE7=1410010000),Preference(),Tags(),city,addTo=a)
        val canal=Stop(date=day,title="運河店",place=site.id,revision=site.currentRevisionId,time="10:00",minutes=50,mode="FLEX")
        val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
        val st=r.state(b,a)
        val c=Cost(canal.id,canal.title,Quote(TravelPrice(200,"JPY")).allocate(listOf(me),me))
        check(r.applyPlan(r.previewPlan(st,st.plan.insert(canal).copy(costs=listOf(c)))))
        val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-12-01")
        val cat=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
        val trip=r.state(b,a).trip
        val req=PaymentRequest(trip.tripUuid,a,trip.revision,listOf(MatchLine(c.quote.portions.single().id,200,200)))
        checkNotNull(repo.commitEntryReview(b,repo.previewEntry(b,EntryDraft(accountId=bank,categoryId=cat,date="2027-02-01",activityId=a,amount="200",merchant="店",travelPayment=req))))
        val x=r.state(b,a)
        check(r.applyPlan(r.previewPlan(x,x.plan.copy(nodes=emptyList()))))
        clock.now=java.time.Instant.parse("2027-02-11T00:00:00Z")
        prefs.select(b)
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
        ui.runOnIdle{vm.navigate("life/"+a)}
        tap("trip-review");tap("review-report")
        val inSheet=hasText("小樽") and hasAnyAncestor(hasTestTag("sheet-scroll"))
        ui.waitUntil(8000){ui.onAllNodes(inSheet).fetchSemanticsNodes().isNotEmpty()}
        ui.onAllNodes(inSheet).onLast().performScrollTo()
        shot("historical-area")
        ui.onAllNodesWithTag("sheet-close").onLast().performClick()
        ui.onAllNodesWithTag("sheet-close").onLast().performClick()
        tap("nav-fees");tap("money-map-cost");tap("cost-filter")
        ui.onNode(hasText("地点") and hasClickAction() and hasAnyAncestor(hasTestTag("sheet-scroll"))).performClick()
        ui.onAllNodes(hasText("区域") and hasClickAction()).onLast().performClick()
        tap("cost-filter-apply")
        val area=hasText("小樽") and hasAnyAncestor(hasScrollAction())
        ui.waitUntil(8000){ui.onAllNodes(area).fetchSemanticsNodes().isNotEmpty()}
        ui.onAllNodes(area).onLast().performScrollTo()
        shot("map-area")
    }

    @Test fun passRefundInWalletAndReport()=withLedger{repo,vm,prefs,_->
        val r=vm.travel
        val day="2027-02-08"
        val zone="Asia/Tokyo"
        fun at(time:String)=Stamp(day,time,zone)
        fun yen(n:Long)=Money(Currency.JPY,n)
        clock.now=java.time.Instant.parse("2027-02-11T00:00:00Z")
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        for((theme,language) in testLooks(this@TravelJourneyTest)){
            val look="$theme-$language"
            val b=repo.createBook("旅",Currency.JPY,theme,language,startDate="2027-02-01")
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,yen(20000),"2027-02-01")
            val cat=repo.saveCategory(b,"JR",EntryKind.EXPENSE,null)
            val a=repo.saveActivity(b,"北海道",day,"2027-02-09",null)
            check(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings(zone))))
            val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
            val train=Segment(mode=Vehicle.TRAIN,from="札幌",to="小樽",depart=at("09:00"),arrive=at("10:00"))
            val late=Segment(mode=Vehicle.TRAIN,from="小樽",to="札幌",depart=at("17:30"),arrive=at("18:30"))
            val order=Order(title="JR",type="TRANSPORT",segments=listOf(train,late),people=listOf(me))
            val pass=Ticket(name="雪国 Pass",type="PASS",start=at("08:00"),end=at("16:00"),people=listOf(me),
                segments=listOf(train.id,late.id),uses=listOf(
                    UsePass(train.id,me,TravelPrice(4800,"JPY"),null,train.depart.instant.toEpochMilli()),
                    UsePass(late.id,me,TravelPrice(3000,"JPY"),null)))
            val price=Cost(pass.id,pass.name,Quote(TravelPrice(6000,"JPY")).allocate(listOf(me),me),cat,committed=true,dates=listOf(day))
            val initial=r.state(b,a)
            val plan=initial.plan.reserve(order,clock.millis()).copy(tickets=listOf(pass),costs=listOf(price))
            check(r.applyPlan(r.previewPlan(initial,plan,"ORDER",external=true)))
            val t=r.state(b,a).trip
            val req=PaymentRequest(t.tripUuid,a,t.revision,listOf(MatchLine(price.quote.portions.single().id,6000,6000)))
            val payment=checkNotNull(repo.commitEntryReview(b,repo.previewEntry(b,EntryDraft(accountId=bank,
                categoryId=cat,date=day,activityId=a,amount="6000",merchant="JR",travelPayment=req))))
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            fun back(){ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()}
            fun verify(stage:String,expected:String){
                ui.runOnIdle{vm.navigate("life/$a")}
                fun read(matcher:SemanticsMatcher,page:String):List<String>{
                    ui.waitUntil(8000){ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()}
                    val node=ui.onAllNodes(matcher).onLast()
                    node.performScrollTo()
                    if(stage!="paid")shot("$look-$stage-$page")
                    return node.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].map{it.text}
                }
                tap("trip-tickets")
                val prefix=if(language=="ja")"実際の節約 " else "实际节省 "
                val wallet=read(hasText(prefix,substring=true),"wallet")
                back();tap("trip-review");tap("review-report")
                val report=read(hasText(pass.name) and hasClickAction(),"report")
                back();back();ui.runOnIdle{vm.returnToRoute("home")}
                assertTrue("$stage wallet=$wallet report=$report",prefix+expected in wallet && expected in report)
            }
            verify("paid","−JPY 1,200")
            fun refund(confirmed:Boolean)=RefundInput(payment,yen(1000),bank,yen(1000),yen(1000),"2027-02-10",confirmed)
            repo.saveRefund(b,refund(true))
            verify("refund","−JPY 200")
            val st=r.state(b,a)
            val snapshot=repo.snapshot(repo.dao.book(b)!!).first()
            assertEquals(-200L,snapshot.passSaving(st.plan,pass,st.accounts,true)!!.minor)
            val invalid=pass.copy(end=at("08:30"))
            assertNull(snapshot.passSaving(st.plan,invalid,st.accounts,false))
            val legacy=snapshot.copy(refundRules=snapshot.refundRules.map{it.copy(method="LEGACY")})
            assertNull(legacy.passSaving(st.plan,pass,st.accounts,false))
            val pending=repo.saveRefund(b,refund(false))
            verify("pending",if(language=="ja")"要確認" else "待核")
            if(!visualEnabled()){
                val event=repo.snapshot(repo.dao.book(b)!!).first().eventById.getValue(pending)
                repo.confirmSettlement(b,SettlementConfirmation(pending,event.revision,yen(1000),yen(1000),"2027-02-11"))
                verify("settled","JPY 800")
            }
        }
    }

    // Opt-in only, with calendar access already granted to a disposable test package.
    @Test fun localCalendarFromSettings()=withLedger{repo,vm,prefs,_->
        Assume.assumeTrue(testOption("isolatedLocalCalendar"))
        check(context.packageName.substringAfterLast('.').startsWith("tripeglobal"))
        ui.waitUntil(60000){
            context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR)==0 &&
                context.checkSelfPermission(android.Manifest.permission.WRITE_CALENDAR)==0
        }
        val resolver=context.contentResolver
        val calendar=(context.applicationContext as YohakuApplication).journey.calendar
        val owner="yohaku-"+UUID.randomUUID()
        val local=CalendarContract.ACCOUNT_TYPE_LOCAL
        val writeUri=Calendars.CONTENT_URI.buildUpon().appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER,"true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME,owner).appendQueryParameter(Calendars.ACCOUNT_TYPE,local).build()
        val ids=mutableListOf<Long>()
        fun countCalendars()=resolver.query(Calendars.CONTENT_URI,arrayOf(Calendars._ID),null,null,null)!!.use{it.count}
        check(countCalendars()==0){"Use a clean emulator with no calendars"}
        fun create(name:String,access:Int=Calendars.CAL_ACCESS_OWNER,visible:Int=1,deleted:Int=0){
            val uri=resolver.insert(writeUri,ContentValues().apply{
                put(Calendars.ACCOUNT_TYPE,local);put(Calendars.ACCOUNT_NAME,owner);put(Calendars.OWNER_ACCOUNT,owner)
                put(Calendars.NAME,name);put(Calendars.CALENDAR_DISPLAY_NAME,name);put(Calendars.CALENDAR_COLOR,0xff295a44.toInt())
                put(Calendars.CALENDAR_ACCESS_LEVEL,access);put(Calendars.CALENDAR_TIME_ZONE,"Asia/Tokyo")
                put(Calendars.SYNC_EVENTS,0);put(Calendars.VISIBLE,visible);put(Calendars.DELETED,deleted)
            })!!
            ids+=ContentUris.parseId(uri)
        }
        val out=File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")!!,"travel-e").apply{mkdirs()}
        fun log(line:String)=File(out,"provider.txt").appendText(line+"\n")
        try{
            create("Local A");create("Local B")
            create("Read only",Calendars.CAL_ACCESS_READ);create("Hidden",visible=0);create("Deleted",deleted=1)
            val choices=calendar.backend.calendars()
            log("created=$ids choices=$choices")
            assertEquals(ids.take(2).toSet(),choices.map{it.first}.toSet())
            val (cal,name)=choices.last()
            fun events()=resolver.query(Events.CONTENT_URI,arrayOf(Events._ID),"calendar_id=? AND deleted=0",arrayOf("$cal"),null)!!
                .use{cursor->buildList{while(cursor.moveToNext())add(cursor.getLong(0))}}
            clock.now=java.time.Instant.parse("2027-02-01T00:00:00Z")
            ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
            for((theme,language) in testLooks(this@TravelJourneyTest)){
                val look="$theme-$language"
                fun w(zh:String,ja:String)=if(language=="ja")ja else zh
                val b=repo.createBook("旅",Currency.JPY,theme,language)
                repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true));repo.setActivityMode(b,true)
                val day="2027-02-08"
                val a=repo.saveActivity(b,"北海道",day,"2027-02-09",null)
                val r=vm.travel
                check(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
                val start=Stamp(day,"12:00","Asia/Tokyo")
                val order=Order(title="寿司",type="MEAL",state="BOOKED",start=start,reference="PRIVATE")
                val initial=r.state(b,a)
                check(r.applyPlan(r.previewPlan(initial,initial.plan.reserve(order,clock.millis()),"ORDER",external=true)))
                val trip=r.state(b,a).trip
                prefs.select(b)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                ui.runOnIdle{vm.navigate("life/$a")}
                tap("activity-more");tap("trip-settings");tap("trip-calendar")
                fun find(label:String,click:Boolean=false):SemanticsNodeInteraction{
                    val match=if(click)hasText(label) and hasClickAction() else hasText(label,substring=true)
                    ui.waitUntil(8000){check(vm.error.value==null){vm.error.value.toString()}
                        ui.onAllNodes(match).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
                    return ui.onAllNodes(match).onLast().performScrollTo()
                }
                fun click(label:String){find(label,true).performClick();ui.waitForIdle()}
                fun preview(action:String){
                    click(w("预览变更","変更を確認"))
                    find("$action · 寿司")
                }
                tap("select-trigger-"+w("日历","カレンダー"))
                shot("$look-calendars")
                click(name)
                preview(w("新增","追加"))
                val add=find(w("新增","追加"),true)
                shot("$look-preview")
                assertTrue(events().isEmpty())
                add.performClick()
                ui.waitUntil(8000){calendar.bound(trip).singleOrNull()?.event!=null}
                val link=calendar.bound(trip).single()
                val id=requireNotNull(link.event)
                val value=calendar.backend.read(cal,id)!!
                assertEquals(cal,link.calendar)
                assertEquals(w("预约","予約"),value.title)
                assertEquals(start.instant.toEpochMilli(),value.start)
                assertEquals(start.instant.plusSeconds(1800).toEpochMilli(),value.end)
                assertNull(value.lead)
                val same=w("已同步","同期済み")
                preview(same)
                assertEquals(listOf(id),events())
                log("$look calendar=$cal event=$id value=$value SAME=${events()}")
                if(look=="magazine-zh"){
                    fun rename(title:String){
                        assertEquals(listOf(id),events())
                        assertEquals(1,resolver.update(ContentUris.withAppendedId(Events.CONTENT_URI,id),
                            ContentValues().apply{put(Events.TITLE,title)},null,null))
                    }
                    rename("外部")
                    preview("外部有修改")
                    find("按本机覆盖",true);shot("$look-conflict")
                    assertEquals("外部",calendar.backend.read(cal,id)!!.title)
                    click("保留外部并解绑")
                    ui.waitUntil(8000){calendar.bound(trip).isEmpty()}
                    rename(value.title)
                    preview("核对已有事件")
                    click("关联已有记录 #$id")
                    ui.waitUntil(8000){calendar.bound(trip).singleOrNull()?.event==id}
                    preview(same)
                    assertEquals(listOf(id),events())
                    log("CONFLICT preserved; MATCH -> SAME=${events()}")
                }
                click(w("保留外部并解绑","端末に残して連携解除"))
                ui.waitUntil(8000){calendar.bound(trip).isEmpty()}
                ui.runOnIdle{vm.returnToRoute("home")}
                assertEquals(listOf(id),events())
                assertEquals(1,resolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI,id),null,null))
                assertTrue(events().isEmpty())
            }
        }finally{
            for(id in ids){
                val own="_id=? AND account_name=? AND account_type=? AND sync_events=0"
                val args=arrayOf("$id",owner,local)
                check(resolver.query(writeUri,arrayOf(Calendars._ID),own,args,null)!!.use{it.count==1})
                assertEquals(1,resolver.delete(writeUri,own,args))
                log("LOCAL id=$id sync_events=0 removed")
            }
            assertEquals(0,countCalendars())
        }
    }
}

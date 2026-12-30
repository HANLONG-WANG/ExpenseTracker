package com.yohaku.expensetracker

import android.graphics.Bitmap
import com.yohaku.expensetracker.data.travel.usage.TravelMeter
import com.yohaku.expensetracker.data.travel.share.*
import com.yohaku.expensetracker.data.travel.transit.TransitStore
import com.yohaku.expensetracker.domain.travel.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.runtime.CompositionLocalProvider
import com.yohaku.expensetracker.ui.features.travel.LocalUsageMeter
import com.yohaku.expensetracker.ui.features.travel.LocalRouteService
import com.yohaku.expensetracker.ui.features.travel.LocalPlaceSearch
import com.yohaku.expensetracker.ui.features.travel.SearchPage
import com.yohaku.expensetracker.ui.theme.YohakuTheme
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
import kotlinx.coroutines.flow.filterIsInstance
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class TravelMapFlowTest {
    private val width=if(testOption("narrow"))320 else 384
    private val walkAction=if(BuildConfig.TRAVEL_ROUTES.isEmpty())"walk-disabled" else "walk-find"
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
        val file=File(output,"travel-d/$name.png");file.parentFile!!.mkdirs();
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

    private suspend fun receiptImage(repo:LedgerRepository,b:String,draft:EntryDraft):String {
        repo.saveDraft(b,draft)
        val image=Bitmap.createBitmap(380,540,Bitmap.Config.ARGB_8888)
        image.eraseColor(android.graphics.Color.WHITE)
        android.graphics.Canvas(image).drawText("TEST   JPY 580",42f,120f,android.graphics.Paint().apply{textSize=36f})
        val png=java.io.ByteArrayOutputStream().apply{image.compress(Bitmap.CompressFormat.PNG,100,this)}.toByteArray()
        val receipt=repo.importMedia(b,draft.mediaSession,"sample.png","image/png",receipt=true){png.inputStream()}
        return receipt.id
    }

    @Test fun favoritesAcrossMapDays()=withLedger{repo,vm,prefs,_->
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        fun waitFor(tag:String)=ui.waitUntil(10000){
            check(vm.error.value==null){vm.error.value.toString()}
            ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() && !vm.busy.value
        }
        fun openFavorite(place:Place){
            val tag="map-favorite-"+place.id
            ui.onNodeWithTag("map-list").performScrollToNode(hasTestTag(tag))
            tap(tag)
            waitFor("place-version-"+place.currentRevisionId)
            tap("sheet-close")
        }
        fun centered(tag:String){
            val map=ui.onNodeWithTag("travel-map").getUnclippedBoundsInRoot()
            val pin=ui.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            // The map reserves a 50dp strip on the right for controls.
            assertEquals((map.left.value+map.right.value-50)/2,(pin.left.value+pin.right.value)/2,2f)
        }
        for((theme,lang) in testLooks(this@TravelMapFlowTest)){
            val key="$theme-$lang"
            val b=repo.createBook("旅",Currency.JPY,theme,lang)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val d3="2030-02-10"
            val a=repo.saveActivity(b,if(lang=="ja")"冬の北海道" else "北海道冬季旅行","2030-02-08",d3,null,true)
            val r=vm.travel
            check(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            suspend fun saved(fields:PlaceFields)=r.savePlace(b,null,fields,Preference(),Tags(),addTo=a)
            val missing=saved(PlaceFields("駅前広場"))
            val shop=saved(PlaceFields("雪灯工房",address="小樽市色内 1",latE7=432070000,lngE7=1410020000))
            val cafeFields=PlaceFields("運河珈琲",address="小樽市港町 2",latE7=431990000,lngE7=1410120000)
            val cafe=saved(cafeFields)
            val stop=Stop(date=d3,title="雪灯工房",time="10:00",minutes=40,place=shop.id)
            val coffee=Stop(date=d3,title="運河珈琲",time="11:00",minutes=40,place=cafe.id)
            val state=r.state(b,a)
            check(r.applyPlan(r.previewPlan(state,state.plan.insert(stop).insert(coffee))))
            suspend fun merge(old:Place,fields:PlaceFields):Place{
                val root=r.savePlace(b,null,fields,Preference(),Tags())
                val item=r.places.currentLibrary(b).first().single{it.place.id==root.id}
                return r.commitMatch(r.previewMatch(item,localOther=old.id),MatchDecision(root.id,old.id))
            }
            val moved=merge(shop,PlaceFields("雪灯工房 本店",address="新住所 9",latE7=431925000,lngE7=1409960000))
            val same=merge(cafe,cafeFields)
            val shopStar="map-pin-fav:"+moved.id
            val cafeStar="map-pin-fav:"+same.id
            prefs.select(b)
            ui.waitUntil(12000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            tap("activity-open-$a");tap("nav-map");tap("map-day-1")
            ui.onNodeWithTag(shopStar).assertDoesNotExist()
            ui.onNodeWithTag(cafeStar).assertDoesNotExist()
            tap("geo-tab-fav")
            shot("$key-d1")
            ui.onNodeWithTag(shopStar).assertExists()
            ui.onNodeWithTag(cafeStar).assertExists()
            ui.onNodeWithTag("map-pin-fav:"+missing.id).assertDoesNotExist()
            openFavorite(moved)
            centered(shopStar)
            tap("map-day-3")
            waitFor("map-pin-"+stop.id)
            ui.onNodeWithTag("map-pin-"+coffee.id).assertExists()
            ui.onNodeWithTag(cafeStar).assertDoesNotExist()
            ui.onNodeWithTag(shopStar).assertExists()
            shot("$key-d3")
            openFavorite(same)
            centered("map-pin-"+coffee.id)
            openFavorite(missing)
            centered("map-pin-"+coffee.id)
            if(theme=="magazine"){
                tap("map-layers");tap(if(lang=="ja")"toggle-予定" else "toggle-行程地点");tap("sheet-close")
                ui.onNodeWithTag("map-pin-"+coffee.id).assertDoesNotExist()
                ui.onNodeWithTag(cafeStar).assertExists()
            }
            tap("geo-tab-plan")
            ui.onNodeWithTag(shopStar).assertDoesNotExist()
            ui.runOnIdle{vm.navigate("home")}
        }
    }

    @Test fun retainedStopAndCorrectedListing()=withLedger{repo,vm,prefs,_->
        val b=repo.createBook("复审",Currency.JPY,"objects","zh")
        repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
        repo.setActivityMode(b,true)
        val a=repo.saveActivity(b,"北海道冬季旅行","2030-02-08","2030-02-10",null,true)
        val r=vm.travel
        check(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
        val typed=r.savePlace(b,null,PlaceFields("小樽運河",address="手填",latE7=431990000,lngE7=1410010000),Preference(note="夕方"),Tags(),addTo=a)
        val state=r.state(b,a)
        val stop=Stop(date="2030-02-10",title="小樽運河",time="09:37",minutes=60,mode="FLEX",place=typed.id,revision=typed.currentRevisionId,note="石橋")
        check(r.applyPlan(r.previewPlan(state,state.plan.insert(stop))))
        val api=TravelServices(Transport{req,_->
            val id=req.url.pathSegments.last()
            val name=when(id){"wrong"->"支店";"right"->"本店";else->"小樽運河"}
            """{"id":"$id","displayName":{"text":"$name"},"formattedAddress":"$name 1","location":{"latitude":43.199,"longitude":141.001}}""".toByteArray()
        },"ja")
        suspend fun item(p:Place)=r.places.currentLibrary(b).first().single{it.place.id==p.id}
        val online=r.saveFound(b,api.details("g1"),r.state(b,a).trip)
        r.commitMatch(r.previewMatch(item(typed),localOther=online.id),MatchDecision(online.id,typed.id))
        assertEquals(typed.id,r.state(b,a).plan.nodes.single().place)
        assertEquals(online.id,r.places.favorites(b,a).first().single().placeId)
        val current=r.state(b,a)
        val scope=TripScope(fields=mapOf(typed.currentRevisionId to setOf("address"),online.currentRevisionId to setOf("address")),risk=true)
        val share=PublicationChoice("objects",false,setOf(stop.date),setOf(stop.id),emptySet(),listOf(Chapter.PLACE),scope)
        val publication=r.publication(context,current.trip,share)
        assertTrue(publication.blocks.any{it.title=="手填"})
        assertFalse(publication.blocks.any{"小樽運河 1" in it.title+it.detail})
        val main=r.savePlace(b,null,PlaceFields("本店"),Preference(),Tags())
        for(id in listOf("wrong","right"))r.commitMatch(r.previewMatch(item(main),api.details(id)),MatchDecision(id))
        val former=runCatching{r.saveFound(b,api.details("wrong"))}.exceptionOrNull()
        assertTrue(former?.message.orEmpty().contains("此编号曾关联"))
        val wrong=api.details("wrong")
        val review=requireNotNull(r.reviewFormer(b,wrong))
        assertTrue(review.canSeparate)
        assertFalse(review.copy(records=review.records.map{it.copy(delisted=1L)}).canSeparate)
        assertFalse(review.copy(result=wrong.copy(moved="moved")).canSeparate)
        assertEquals(main.id,review.originals.single().place.id)
        val saved=r.saveSearch(b,wrong,null,review,emptyList())
        assertNotEquals(saved.id,main.id)
        assertEquals(main.id,r.places.byGoogle(b,"right")!!.placeId)
        assertEquals(saved.id,r.places.byGoogle(b,"wrong")!!.placeId)
        assertTrue(runCatching{r.saveSearch(b,wrong,null,review,emptyList())}.isFailure)
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        prefs.select(b)
        ui.waitUntil(12000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
        ui.runOnIdle{vm.navigate("life")}
        tap("activity-open-$a");tap("nav-plan");tap("day-3");tap("plan-shelf")
        shot("retained-stop")
        assertEquals(1,ui.onAllNodesWithText("小樽運河",useUnmergedTree=true).fetchSemanticsNodes().size)
    }
    @Test fun matchAndReview()=withLedger{repo,vm,prefs,_->
        val response="""{"id":"fixture","displayName":{"text":"小樽運河"},"formattedAddress":"港町 1",
            "location":{"latitude":43.201,"longitude":141.0},"businessStatus":"OPERATIONAL"}"""
        val api=TravelServices(Transport{request,charge->
            if(request.url.pathSegments.last()=="fixture"){
                assertEquals(Sku.DETAILS_ENTERPRISE,charge.sku)
                response.toByteArray()
            }else{
                assertEquals(Sku.TEXT_PRO,charge.sku)
                """{"places":[$response]}""".toByteArray()
            }
        },"ja")
        ui.setContent{androidx.compose.runtime.CompositionLocalProvider(
            com.yohaku.expensetracker.ui.features.travel.LocalPlaceSearch provides api){
            NativeApp(vm,haptics=RecordingHapticOutput())
        }}
        fun ready(tag:String){
            ui.waitUntil(15000){
                check(vm.error.value==null){vm.error.value.toString()}
                ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() && !vm.busy.value
            }
        }
        fun query(){
            ready("place-remote-search")
            ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("place-query"))).performTextReplacement("小樽")
            ui.onNodeWithTag("place-remote-search").assertIsEnabled().performScrollTo()
            InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(350,5000)
            tap("place-remote-search")
            try{ready("online-fixture")}catch(e:ComposeTimeoutException){shot("query-error");throw e}
        }
        for((theme,language) in testLooks(this@TravelMapFlowTest)){
            val prefix="$theme-$language"
            val b=repo.createBook("合成",Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            val r=vm.travel
            val start=r.savePlace(b,null,PlaceFields("運河",address="手入力",latE7=432000000,lngE7=1410000000),
                Preference(note="夕方",priority=2),Tags())
            val other=r.savePlace(b,null,PlaceFields("小樽運河",address="港町 1"),Preference(note="朝",priority=3),Tags())
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("places/"+b)}
            tap("place-"+start.id)
            tap("place-match-search")
            query()
            tap("online-fixture")
            tap("place-remote-confirm")
            ready("place-match-confirm")
            assertNull(r.places.listing(b,start.id))
            shot("$prefix-link")
            tap("place-match-confirm")
            ui.waitUntil(10000){!vm.busy.value && ui.onAllNodesWithTag("place-match-confirm").fetchSemanticsNodes().isEmpty()}
            assertEquals(start.id,r.places.byGoogle(b,"fixture")!!.placeId)
            tap("place-match-local")
            tap("match-pick-"+other.id)
            ready("place-match-confirm")
            ui.onNodeWithTag("place-match-confirm").assertIsNotEnabled()
            ui.onNodeWithTag("match-personal-PRIORITY-false").assertTextContains(if(language=="ja")"優先" else "优先")
                .performScrollTo().performClick()
            ui.onNodeWithTag("match-personal-PRIORITY-true").assertTextContains(if(language=="ja")"必ず行く" else "必去")
            ui.onNodeWithTag("match-personal-NOTE-false").performScrollTo().performClick()
            ui.onNodeWithTag("place-match-confirm").performScrollTo().assertIsEnabled()
            shot("$prefix-merge")
            tap("place-match-confirm")
            ui.waitUntil(10000){!vm.busy.value && ui.onAllNodesWithTag("place-match-confirm").fetchSemanticsNodes().isEmpty()}
            assertEquals(start.id,r.places.canonical(b,other.id))
            val corrected=api.details("fixture").copy(id="right",fields=PlaceFields("運河",address="手入力"))
            val local=r.places.currentLibrary(b).first().single()
            r.commitMatch(r.previewMatch(local,corrected),MatchDecision("right"))
            ready("place-version-"+r.places.get(b,start.id)!!.currentRevisionId)
            tap("place-nearby")
            query()
            ui.onNodeWithTag("online-fixture").performScrollTo()
            ui.onNodeWithText("111 m",substring=true).assertExists()
            shot("$prefix-distance")
            tap("online-fixture")
            tap("save-online-place")
            ready("former-confirm")
            shot("$prefix-former")
            val original=r.places.get(b,start.id)!!
            tap("former-view-"+start.id)
            ready("place-version-"+original.currentRevisionId)
            ui.onAllNodesWithTag("sheet-close").onLast().performClick()
            ui.waitForIdle()
            assertNull(r.places.byGoogle(b,"fixture"))
            tap("former-confirm")
            ui.waitUntil(10000){!vm.busy.value && ui.onAllNodesWithTag("former-confirm").fetchSemanticsNodes().isEmpty()}
            assertEquals(original,r.places.get(b,start.id))
            assertEquals(start.id,r.places.byGoogle(b,"right")!!.placeId)
            assertNotEquals(start.id,r.places.byGoogle(b,"fixture")!!.placeId)
            assertEquals(2,r.places.currentLibrary(b).first().size)
            ui.runOnIdle{vm.navigate("life")}
        }
    }

    @Test fun samePlaceFromLibraryMapTimelineAndReview()=withLedger{repo,vm,prefs,media->
        fun waitFor(tag:String)=ui.waitUntil(10000){
            check(vm.error.value==null){vm.error.value.toString()}
            !vm.busy.value && ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        fun close(){ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()}
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        for((theme,lang) in testLooks(this@TravelMapFlowTest)){
            val look="m4-$width-$theme-$lang"
            val b=repo.createBook("旅",Currency.JPY,theme,lang)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val d1="2026-12-26"
            val d3="2026-12-28"
            val a=repo.saveActivity(b,"小樽",d1,d3,Money(Currency.JPY,50000),true)
            repo.setActivityMode(b,true,a)
            val r=vm.travel
            val city=Cities.catalog(b)[1]
            val zone="Asia/Tokyo"
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings(zone,cities=listOf(city)))))
            val old=PlaceFields("小樽運河 · 旧","旧運河",address="旧倉庫",latE7=431990000,lngE7=1410000000)
            val saved=r.savePlace(b,null,old,Preference(note="北運河"),Tags(),city,addTo=a)
            val original=r.places.revisions(b,saved.id).first().single()
            r.visit(saved,a,original,d1,"雪",city)
            val visit=r.places.visits(b,saved.id).first().single()
            val fields=old.copy(name="小樽運河",address="浅草橋",localName="")
            suspend fun photo(id:String,art:Int):Asset{
                val source=MediaSource("canal.webp","image/webp"){context.resources.openRawResource(art)}
                return r.adopt(stageIncoming(media,newKey(),listOf(source)),FileTarget(b,placeId=id,kind="PHOTO")).single()
            }
            val earlier=if(theme=="objects"){
                clock.now=clock.now.plusSeconds(1)
                photo(saved.id,R.drawable.travel_objects_canal).also{clock.now=clock.now.plusSeconds(1)}
            }else null
            val site=r.savePlace(b,saved,fields,saved.preference,Tags(),city)
            val favorite=r.places.favorites(b,a).first().single()
            r.editFavorite(favorite,Preference(liked=true,note="夕景"),Tags(listOf("写真")))
            val first=Stop(date=d1,title=old.name,mode="FLEX",place=site.id,revision=original.id,time="14:20",minutes=20)
            val canal=first.copy(id=newKey(),date=d3,title=fields.name,revision=site.currentRevisionId,time="09:37",minutes=60,note="石橋")
            val meal=Order(title="運河ランチ",type="MEAL",state="BOOKED",place=site.id,revision=site.currentRevisionId,
                start=Stamp(d3,"12:00",zone).confirmed(),end=Stamp(d3,"13:00",zone).confirmed())
            val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
            val cost=Cost(first.id,"茶",Quote(TravelPrice(580,"JPY")).allocate(listOf(me),me))
            val quote=Cost(canal.id,"運河",Quote(TravelPrice(2000,"JPY")).allocate(listOf(me),me))
            val state=r.state(b,a)
            val plan=state.plan.copy(nodes=listOf(first,canal),costs=listOf(cost,quote)).reserve(meal,clock.millis())
            assertTrue(r.applyPlan(r.previewPlan(state,plan,"ORDER",external=true)))
            val account=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-12-01")
            val category=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
            val draft=EntryDraft(accountId=account,categoryId=category,date=d1,activityId=a,amount="580",merchant="茶")
            val receipt=receiptImage(repo,b,draft)
            val cash=repo.saveEntry(b,draft.copy(mediaInitialized=true,receiptFileIds=listOf(receipt)))
            val t=r.state(b,a).trip
            r.commitPayment(r.previewPayment(b,"E:"+cash,PaymentRequest(t.tripUuid,a,t.revision,
                listOf(MatchLine(cost.quote.portions.single().id,580,580)))))
            // The original stop, payment and visit stay on their retired identity.
            val later=if(earlier!=null)photo(site.id,R.drawable.travel_magazine_canal)else null
            val root=if(theme=="objects"){
                val kept=r.savePlace(b,null,fields.copy(name="小樽運河 · 本町"),Preference(),Tags(),city)
                val current=r.places.currentLibrary(b).first().single{it.place.id==kept.id}
                r.commitMatch(r.previewMatch(current,localOther=site.id),MatchDecision(kept.id,site.id))
            }else site
            assertEquals(root.id,r.places.currentLibrary(b).first().single().place.id)
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            tap("activity-open-$a")
            tap("trip-favorites")
            tap("place-"+root.id)
            waitFor("place-files")
            shot("$look-library-top")
            ui.onNodeWithTag("place-files").performScrollTo();shot("$look-library-body")
            val row="place-stop-"+canal.id
            fun checkPage(source:String,historical:Boolean=false){
                waitFor(row)
                val region=hasAnyAncestor(hasTestTag(row))
                for(text in listOf("D3","09:37","10:37","石橋","2,000")){
                    ui.onNode(region and hasText(text,substring=true),useUnmergedTree=true).assertExists()
                }
                waitFor("place-order-"+meal.id)
                waitFor("place-visit-"+visit.id)
                waitFor("place-spend-E:"+cash)
                ui.onAllNodesWithTag("place-spend-E:"+cash).assertCountEquals(1)
                for(label in listOf("夕景","写真","北運河"))check(ui.onAllNodesWithText(label,useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty())
                val version=when{
                    historical->original.id
                    source=="timeline" || source=="map"->site.currentRevisionId
                    else->root.currentRevisionId
                }
                ui.onNodeWithTag("place-version-"+version).assertExists()
                if(source=="visit"){
                    if(earlier!=null){
                        waitFor("place-photo-"+earlier.id)
                        ui.onNodeWithTag("place-photo-"+later!!.id).assertDoesNotExist()
                    }
                    shot("$look-old")
                }
                ui.onNodeWithTag("place-order-"+meal.id).performScrollTo()
                shot("$look-$source")
            }
            checkPage("favorite")
            tap("place-order-"+meal.id);waitFor("edit-order");close()
            ui.onNodeWithTag("place-order-"+meal.id).assertIsDisplayed()
            tap("place-visit-"+visit.id)
            checkPage("visit",true)
            ui.onNodeWithText("旧倉庫",useUnmergedTree=true).assertExists()

            tap("place-current");waitFor("place-version-"+root.currentRevisionId)
            tap("page-back");tap("page-back")
            tap("nav-plan");tap("day-3")
            tap("plan-node-"+canal.id);tap("node-place-"+canal.id)
            checkPage("timeline")
            close();close()
            tap("nav-map");tap("map-day-3")
            tap("map-row-"+canal.id);tap("map-place-"+canal.id)
            checkPage("map")
            close()
            tap("map-search");tap("near-"+root.id)
            checkPage("search")
            close();close();tap("nav-overview")
            tap("trip-review");tap("review-place-"+root.id)
            checkPage("review",true)
            close();close()
            tap("trip-favorites");tap("place-"+root.id);tap(row)
            ui.onNodeWithTag("plan-field-note").performScrollTo().performTextReplacement("石橋・撮影")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            ui.waitForIdle()
            tap("stop-preview");tap("plan-apply")
            ui.waitUntil(10000){!vm.busy.value && ui.onAllNodesWithTag("plan-apply").fetchSemanticsNodes().isEmpty()}
            val updated=r.state(b,a).plan
            assertEquals("石橋・撮影",updated.stops(d3).single{it.id==canal.id}.note)
            assertEquals("",updated.stops(d1).single{it.id==first.id}.note)
            waitFor("place-spend-E:"+cash)
            ui.onNodeWithTag("place-spend-E:"+cash).performScrollTo()
            shot("$look-spend")
            ui.onNode(hasAnyAncestor(hasTestTag("place-spend-E:"+cash)) and hasText("580",substring=true),useUnmergedTree=true).assertExists()
            tap("place-spend-E:"+cash);waitFor("media-receipt-strip")
            // Scroll the outer sheet before activating the tilted thumbnail in its horizontal row.
            val image=ui.onNodeWithTag("media-receipt-"+receipt)
            ui.onNodeWithTag("media-receipt-strip").performScrollTo()
            image.assertIsDisplayed()
            shot("$look-record")
            image.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            waitFor("media-image-zoom");shot("$look-receipt")
            close();close();tap("page-back");tap("page-back")
        }
    }

    private fun withMeter(block:(TravelMeter)->Unit){
        val file=File(context.cacheDir,"meter-"+UUID.randomUUID())
        try{TravelMeter(file,placesEnabled=true,routesEnabled=true).use(block)}finally{file.delete()}
    }

    @Test fun onlineRoutesAndInsertion()=withLedger{repo,vm,prefs,_->
        val file=File(context.cacheDir,"meter-"+UUID.randomUUID())
        val meter=TravelMeter(file,routesEnabled=true)
        val releaseWalk=java.util.concurrent.CountDownLatch(1)
        val offline=java.util.concurrent.atomic.AtomicBoolean(true)
        val service=TravelServices(Transport{request,cost->meter.call(cost){
            val body=org.json.JSONObject(okio.Buffer().also{request.body!!.writeTo(it)}.readUtf8())
            val mode=body.getString("travelMode")
            if(mode=="WALK" && !cost.sku.matrix)check(releaseWalk.await(10,java.util.concurrent.TimeUnit.SECONDS))
            if(mode=="BICYCLE" && offline.getAndSet(false))throw java.io.IOException()
            val path=""""polyline":{"geoJsonLinestring":{"coordinates":[[-122.42,37.77],[-122.413,37.771],[-122.41,37.775]]}}"""
            val step="""{"travelMode":"$mode","staticDuration":"61s",$path}"""
            when{
                cost.sku.matrix && cost.units==9->{
                    fun longitudes(side:String)=body.getJSONArray(side).let{all->List(all.length()){i->
                        all.getJSONObject(i).getJSONObject("waypoint").getJSONObject("location")
                            .getJSONObject("latLng").getDouble("longitude")
                    }}
                    check(longitudes("origins")==listOf(-122.42,-122.41,-122.415))
                    check(longitudes("destinations")==listOf(-122.41,-122.415,-122.40))
                    """[{"originIndex":2,"destinationIndex":2,"condition":"ROUTE_EXISTS","duration":"720s"},
                        {"destinationIndex":2,"condition":"ROUTE_EXISTS","duration":"600s"},
                        {"originIndex":1,"destinationIndex":2,"condition":"ROUTE_EXISTS","duration":"900s"},
                        {"destinationIndex":1,"condition":"ROUTE_EXISTS","duration":"480s"},
                        {"condition":"ROUTE_EXISTS","duration":"900s"}]"""
                }
                cost.sku.matrix->{
                    check(cost.units==4 && body.getJSONArray("origins").length()==2 && body.getJSONArray("destinations").length()==2)
                    """[{"originIndex":1,"destinationIndex":1,"condition":"ROUTE_EXISTS","duration":"121s"},
                        {"destinationIndex":1,"condition":"ROUTE_EXISTS","duration":"180s"},
                        {"condition":"ROUTE_EXISTS","duration":"61s"}]"""
                }
                mode=="TRANSIT"->"""{"routes":[{"duration":"720s","distanceMeters":2700,
                    "travelAdvisory":{"transitFare":{"currencyCode":"USD","units":"2","nanos":500000000}},
                    "legs":[{"steps":[{"travelMode":"WALK","staticDuration":"90s"},{"travelMode":"WALK","staticDuration":"30s"},
                    {"travelMode":"TRANSIT","staticDuration":"600s",$path,"transitDetails":{
                    "transitLine":{"nameShort":"N","agencies":[{"name":"City Bus","uri":"https://example.org"}]},
                    "stopDetails":{"departureTime":"2027-02-09T07:58:00Z","arrivalTime":"2027-02-09T08:08:00Z",
                    "departureStop":{"name":"Park"},"arrivalStop":{"name":"Market"}}}}]}]},
                    {"duration":"900s","legs":[{"steps":[]}]}]}"""
                else->"""{"routes":[{"duration":"121s","distanceMeters":230,"legs":[{"steps":[$step,$step]}]}]}"""
            }.toByteArray()
        }},"ja")
        fun waitFor(tag:String)=ui.waitUntil(10000){
            check(vm.error.value==null){vm.error.value.toString()}
            !vm.busy.value && ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        fun close(){ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()}
        try{
            meter.confirm(Sku.ROUTE_BASE,9999,1)
            meter.confirm(Sku.MATRIX_BASE,9990,2)
            ui.setContent{CompositionLocalProvider(LocalRouteService provides service,LocalUsageMeter provides meter){
                NativeApp(vm,haptics=RecordingHapticOutput())
            }}
            val r=vm.travel
            val date="2027-02-08"
            for((theme,language) in testLooks(this@TravelMapFlowTest)){
                val label="$theme-$language"
                val b=repo.createBook("合成",Currency.JPY,theme,language)
                repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
                repo.setActivityMode(b,true)
                val a=repo.saveActivity(b,"湾岸",date,"2027-02-10",Money(Currency.JPY,180000),true)
                repo.setActivityMode(b,true,a)
                val city=City(b,name="San Francisco",country="US",zoneId="America/Los_Angeles")
                check(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings(city.zoneId,cities=listOf(city)))))
                suspend fun place(name:String,lon:Int)=r.savePlace(b,null,PlaceFields(name,latE7=377700000,lngE7=lon),
                    Preference(),Tags(),city,addTo=a)
                val start=place("公園",-1224200000)
                val end=place("市場",-1224100000)
                val middle=place("書店",-1224150000)
                val port=place("港",-1224000000)
                val stops=listOf(Stop(date=date,title="公園",place=start.id,revision=start.currentRevisionId,minutes=30,mode="FLEX",time="09:00"),
                    Stop(date=date,title="市場",place=end.id,revision=end.currentRevisionId,minutes=10,mode="FLEX"),
                    Stop(date=date,title="港",place=port.id,revision=port.currentRevisionId,minutes=10,mode="FLEX"))
                val initial=r.state(b,a)
                check(r.applyPlan(r.previewPlan(initial,initial.plan.copy(nodes=stops).withMove(Move(stops[0].id,stops[1].id,minutes=8)))))
                val saved=r.state(b,a).plan
                prefs.select(b)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                ui.runOnIdle{vm.navigate("life")}
                tap("activity-open-$a");tap("nav-plan");tap("leg-"+stops[1].id);tap("leg-routes")
                tap("route-find")
                if(releaseWalk.count>0){
                    tap("route-mode-DRIVE");ui.onNodeWithTag("route-find").assertIsEnabled()
                    tap("route-mode-WALK");ui.onNodeWithTag("route-find").assertIsNotEnabled()
                    releaseWalk.countDown()
                }
                waitFor("route-result")
                ui.onNodeWithText("3 min · 230\u00a0m").performScrollTo()
                ui.onNodeWithText("WALK",substring=true).assertDoesNotExist()
                ui.onNodeWithTag("route-result").performScrollTo();shot("$label-walk")
                tap("route-mode-DRIVE")
                ui.onNodeWithTag("plan-field-at").assertDoesNotExist()
                tap("route-find");waitFor("route-result")
                tap("route-mode-BICYCLE")
                if(offline.get()){
                    tap("route-find")
                    ui.waitUntil(10000){ui.onAllNodesWithText(if(language=="ja")"通信できません" else "网络不可用").fetchSemanticsNodes().isNotEmpty()}
                }
                tap("route-find");waitFor("route-result")
                tap("route-mode-TRANSIT");tap("route-find");waitFor("route-result")
                ui.onNodeWithText("USD 2.5").assertExists()
                ui.onNodeWithText("2027-02-09",substring=true).assertExists()
                ui.onNodeWithText("City Bus",substring=true).performScrollTo();shot("$label-transit")
                tap("route-option-1")
                ui.onNodeWithText("USD 2.5").assertDoesNotExist()
                tap("route-usage");waitFor("usage-MATRIX_BASE");shot("$label-overview")
                ui.onNodeWithTag("usage-MATRIX_BASE").performScrollTo();shot("$label-routes")
                tap("usage-MATRIX_BASE")
                ui.onNodeWithTag("plan-field-cap").assertDoesNotExist()
                shot("$label-elements")
                repeat(4){close()}
                tap("nav-map");tap("map-search");tap("near-"+middle.id);tap("place-to-plan")
                tap("select-trigger-"+if(language=="ja")"この予定の前に挿入" else "插入到此站前")
                ui.onAllNodes(hasText("市場") and hasClickAction()).onLast().performScrollTo().performClick()
                waitFor("walk-find")
                ui.onNodeWithTag("walk-find").performScrollTo()
                shot("$label-preview")
                tap("walk-find");waitFor("walk-result")
                ui.onNodeWithText("2+3 = 5\u00a0min").assertExists()
                ui.onNodeWithTag("walk-result").performScrollTo();shot("$label-matrix")
                val replace=if(language=="ja")"toggle-この自由予定を置き換える" else "toggle-替换此自由站"
                tap(replace);waitFor("walk-find")
                ui.onNodeWithTag("walk-find").performScrollTo().assertTextContains("9",substring=true)
                shot("$label-replace-request")
                tap("walk-find");waitFor("walk-result")
                ui.onNodeWithText("15+15 = 30\u00a0min").assertExists()
                ui.onNodeWithText("8+12 = 20\u00a0min").assertExists()
                ui.onNodeWithText("-10 min").assertExists()
                ui.onNodeWithTag("walk-result").performScrollTo();shot("$label-replaced")
                tap(replace);waitFor("walk-result")
                ui.onNodeWithText("2+3 = 5\u00a0min").assertExists()
                tap("walk-usage");waitFor("usage-MATRIX_BASE");shot("$label-totals")
                assertEquals(saved,r.state(b,a).plan)
                ui.runOnIdle{vm.selectBook(b)}
                ui.waitUntil(10000){!vm.busy.value}
            }
            val count=testLooks(this@TravelMapFlowTest).size
            val totals=meter.views().associateBy{it.sku}
            assertEquals(4*count+1,totals.getValue(Sku.ROUTE_BASE).month.requests)
            assertEquals(2*count,totals.getValue(Sku.MATRIX_BASE).month.requests)
            assertEquals(9990+13*count,totals.getValue(Sku.MATRIX_BASE).month.used)
        }finally{meter.close();file.delete()}
    }

    @Test fun placesUsage()=withMeter{meter->
        meter.confirm(Sku.TEXT_PRO,4750,33)
        meter.confirm(Sku.TEXT_ENTERPRISE,1000,60)
        meter.confirm(Sku.TEXT_REVIEWS,1012,42)
        val looks=testLooks(this)
        val selected=androidx.compose.runtime.mutableStateOf(looks.first())
        ui.setContent{
            val (theme,language)=selected.value
            androidx.compose.runtime.key(theme,language){
                YohakuTheme(theme,language){
                    CompositionLocalProvider(LocalUsageMeter provides meter){
                        com.yohaku.expensetracker.ui.features.travel.UsagePage{}
                    }
                }
            }
        }
        for(look in looks){
            ui.runOnIdle{selected.value=look}
            ui.waitUntil(10000){ui.onAllNodesWithTag("usage-TEXT_REVIEWS").fetchSemanticsNodes().isNotEmpty()}
            val prefix="${look.first}-${look.second}"
            shot("$prefix-usage")
            val row=ui.onNodeWithTag("usage-TEXT_REVIEWS").performScrollTo()
            ui.onNodeWithText("1012",substring=true,useUnmergedTree=true).assertExists()
            shot("$prefix-rows")
            row.performClick()
            ui.onNodeWithTag("theme-sheet").assertExists()
            ui.onNodeWithTag("plan-field-cap").assertDoesNotExist()
            ui.onNode(isToggleable()).performClick()
            ui.onNodeWithText("保存").performScrollTo()
            shot("$prefix-correction")
            ui.onAllNodesWithTag("sheet-close").onLast().performClick()
            ui.onNodeWithTag("usage-DETAILS_REVIEWS").performScrollTo().performClick()
            ui.onNodeWithText(if(look.second=="ja")"入力候補" else "补全候选",substring=true).assertExists()
            shot("$prefix-session")
        }
    }

    @Test fun placesWarningsAndHours()=withLedger{repo,vm,prefs,_->
        clock.now=java.time.Instant.parse("2026-12-29T01:00:00Z")
        val b=repo.createBook("合成",Currency.JPY)
        repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
        prefs.select(b)
        val snapshot=vm.state.filterIsInstance<AppState.Ready>().first{it.snapshot?.book?.id==b}.snapshot!!
        val looks=testLooks(this@TravelMapFlowTest)
        val selected=androidx.compose.runtime.mutableStateOf(looks.first())
        val week=(0..6).joinToString(","){"""{"open":{"day":$it,"hour":9},"close":{"day":$it,"hour":18}}"""}
        fun period(day:Int,from:Int,to:Int):String{
            val date=if(day>10)"""{"year":2026,"month":12,"day":$day}""" else """{"year":2027,"month":1,"day":$day}"""
            return """{"open":{"date":$date,"hour":$from},"close":{"date":$date,"hour":$to}}"""
        }
        val dates=listOf(3,4,29,30,31).map{period(it,9,18)}+listOf(period(2,14,18),period(2,9,12))
        val place="""{"id":"fixture","displayName":{"text":"小樽雑貨店"},"primaryType":"store","businessStatus":"OPERATIONAL",
            "timeZone":{"id":"Asia/Tokyo"},"regularOpeningHours":{"periods":[$week]},
            "currentOpeningHours":{"periods":[${dates.joinToString(",")}]}}"""
        withMeter{meter->
            meter.confirm(Sku.NEARBY_PRO,4750,33)
            meter.confirm(Sku.DETAILS_REVIEWS,1012,42)
            val api=TravelServices(Transport{_,cost->meter.call(cost){
                when(cost.sku){
                    Sku.NEARBY_PRO->"""{"places":[$place]}"""
                    Sku.DETAILS_ENTERPRISE->place
                    Sku.DETAILS_REVIEWS->place.dropLast(1)+""","reviews":[{"authorAttribution":{"displayName":"合成作者"},"text":{"text":"合成评价"}}]}"""
                    else->error(cost.sku)
                }.toByteArray()
            }},"ja")
            ui.setContent{
                val (theme,language)=selected.value
                androidx.compose.runtime.key(theme,language){
                    YohakuTheme(theme,language){
                        CompositionLocalProvider(LocalUsageMeter provides meter,LocalPlaceSearch provides api){
                            SearchPage(vm,snapshot,null,GeoPoint(43.0,141.0),{})
                        }
                    }
                }
            }
            fun waitText(text:String)=ui.waitUntil(10000){ui.onAllNodesWithText(text,substring=true).fetchSemanticsNodes().isNotEmpty()}
            for(look in looks){
                ui.runOnIdle{selected.value=look}
                val ja=look.second=="ja"
                val prefix="${look.first}-${look.second}"
                waitText(if(ja)"推定残り" else "预计剩余")
                val search=ui.onNodeWithTag("place-remote-search").performScrollTo().assertIsEnabled()
                shot("$prefix-near")
                search.performClick()
                tap("online-fixture")
                waitText(if(ja)"回超過" else "预计超出")
                ui.onNodeWithText(if(ja)"店舗" else "商店").assertExists()
                ui.onNodeWithText("12/29–12/31").assertExists()
                ui.onNodeWithText(if(ja)"休業" else "休息").assertExists()
                ui.onNodeWithText("09:00–12:00\n14:00–18:00").assertExists()
                ui.onNodeWithText(if(ja)"毎日" else "每天").performScrollTo()
                if(width==320)shot("$prefix-hours")
                val reviews=ui.onNodeWithText(if(ja)"クチコミを見る" else "查看评价").performScrollTo().assertIsEnabled()
                shot("$prefix-over")
                reviews.performClick()
                waitText("合成评价")
            }
            assertEquals(1012+looks.size,meter.views(listOf(Sku.DETAILS_REVIEWS)).single().month.used)
        }
    }

    @Test fun itineraryAndMap()=withLedger{repo,vm,prefs,media->
        fun shown(tag:String)=ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        fun waitFor(tag:String){
            try {
                ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};shown(tag)&&!vm.busy.value}
            }catch(e:ComposeTimeoutException){
                shot("failed-$tag")
                error("$tag missing, busy="+vm.busy.value+" roots="+ui.onAllNodes(isRoot()).fetchSemanticsNodes().size+" shown="+shown(tag))
            }
        }
        val restore=androidx.compose.ui.test.junit4.StateRestorationTester(ui)
        restore.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        for((theme,language) in testLooks(this@TravelMapFlowTest)) {
            val b=repo.createBook("旅",Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val a=repo.saveActivity(b,if(language=="ja")"冬の北海道" else "北海道冬季旅行","2027-02-08","2027-02-15",Money(Currency.JPY,180000),true)
            repo.setActivityMode(b,true,a)
            val r=vm.travel
            val city=Cities.catalog(b)[1]
            val checkPin=theme=="magazine" && language=="zh" || theme=="objects" && width==320
            val routeCities=if(checkPin)listOf(city,Cities.catalog(b)[0])else listOf(city)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=routeCities,guests=1))))
            val d="2027-02-08"
            val point=GeoPoint(city.latE7!!/1e7,city.lngE7!!/1e7)
            val key=listOf(b,d,city.id,city.coordVersion,city.rev,null,city.zoneId).joinToString("/")
            val weather=ForecastCache(context,key+"/"+city.coordUses.split(',')+"/"+point)
            val then=repo.clock.instant()
            weather.write(Forecast(71,-2.0,-9.0,65,(0..23).map{
                "%02d:00".format(java.util.Locale.ROOT,it) to (-2.0-kotlin.math.abs(it-14)*.5)
            },then,then.plusSeconds(10800),(0..23).map{20+it*7%46}))
            val points=listOf(PlaceFields("小樽駅",category="train_station",latE7=431974000,lngE7=1409943000),
                PlaceFields("小樽運河",category="観光",website="https://example.org",phone="0000000000",latE7=432006000,lngE7=1410010000),
                PlaceFields("堺町通り",latE7=431909000,lngE7=1410069000))
            val nodes=points.mapIndexed{i,f->
                val place=if(i==1)r.saveFound(b,FoundPlace("sample",f,PlaceExtra(4.3,23,country="JP"),status="OPERATIONAL"),r.state(b,a).trip)
                    else if(i==2)r.saveFound(b,FoundPlace("shop",f,PlaceExtra(country="JP"),status="OPERATIONAL"),r.state(b,a).trip)
                    else r.savePlace(b,null,f,Preference(),Tags(),city,addTo=a)
                if(i==2){
                    val item=PlaceItem(place,f)
                    val check=r.beginCheck(item,r.places.listing(b,place.id)!!)
                    if(language=="zh")r.markMoved(item,check,"other")
                    else r.failCheck(item,check,TravelHttpError(404,"NOT_FOUND"))
                }
                Stop(date=d,title=f.name,place=place.id,revision=place.currentRevisionId,minutes=30,mode="FLEX",time=if(i==0)"09:00" else null)
            }
            val art=when(theme){"objects"->R.drawable.travel_objects_canal;"journal"->R.drawable.travel_journal_canal;else->R.drawable.travel_magazine_canal}
            val incoming=stageIncoming(media,newKey(),listOf(MediaSource("demo.webp","image/webp"){context.resources.openRawResource(art)}))
            r.adopt(incoming,FileTarget(b,placeId=nodes[1].place,kind="PHOTO"))
            val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
            val snack=Cost(nodes.first().id,"茶",Quote(TravelPrice(580,"JPY")).allocate(listOf(me),me))
            val busDate="2027-02-10"
            val bus=listOf(Stop(date=busDate,title="川白",time="13:45",mode="FLEX",minutes=0),
                Stop(date=busDate,title="岩内高校",mode="FLEX",minutes=30))
            val pinDay="2027-02-09"
            val oldPin=if(checkPin)r.savePlace(b,null,PlaceFields("合成終点",latE7=432000000,lngE7=1410110000),
                Preference(),Tags(),addTo=a)else null
            val extra=if(oldPin==null)emptyList()else listOf(nodes.first().copy(id=newKey(),date=pinDay),
                Stop(date=pinDay,title="合成終点",place=oldPin.id,revision=oldPin.currentRevisionId,minutes=10))
            val before=r.state(b,a)
            val plan=before.plan.copy(days=before.plan.days.map{if(checkPin && it.date in listOf(d,pinDay))it.copy(city=city.id)else it},
                nodes=nodes+bus+extra,costs=listOf(snack)).withMove(Move(nodes[0].id,nodes[1].id,minutes=12))
            assertTrue(r.applyPlan(r.previewPlan(before,plan)))
            val account=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-12-01")
            val category=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
            val draft=EntryDraft(accountId=account,categoryId=category,date="2026-12-28",activityId=a,amount="580",merchant="茶")
            val receipt=receiptImage(repo,b,draft)
            val cash=repo.saveEntry(b,draft.copy(mediaInitialized=true,receiptFileIds=listOf(receipt)))
            val trip=r.state(b,a).trip
            r.commitPayment(r.previewPayment(b,"E:"+cash,PaymentRequest(trip.tripUuid,a,trip.revision,
                listOf(MatchLine(snack.quote.portions.single().id,580,580)))))
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            tap("activity-open-$a")
            val look="$theme-$language"
            waitFor("trip-weather");tap("trip-weather");waitFor("weather-chart");shot("$look-weather")
            ui.onNodeWithTag("sun-arc").performScrollTo();shot("$look-sun");tap("sheet-close")
            tap("trip-usage");waitFor("usage-MAP");shot("$look-usage")
            ui.onNodeWithTag("usage-NEARBY_ENTERPRISE").performScrollTo();shot("$look-meter");tap("sheet-close")
            tap("trip-transit");waitFor("transit-version")
            if(testOption("publicGtfs") && theme=="magazine" && language=="zh"){
                fun calls()=TravelMeter.get(context).views().single{it.sku==Sku.GTFS}.month.requests
                val initial=calls()
                tap("transit-update");waitFor("transit-updated")
                assertEquals(3,calls()-initial)
                assertEquals(com.yohaku.expensetracker.data.travel.transit.Shiokaze.initialHash,TransitStore(context).current().hash)
                shot("$look-updated")
            }
            fun fill(key:String,value:String){
                val node=ui.onNodeWithTag("plan-field-$key")
                node.performScrollTo().performTextReplacement(value)
                if(!key.startsWith("q")){
                    androidx.test.espresso.Espresso.closeSoftKeyboard()
                    ui.waitForIdle()
                }
            }
            fun station(key:String,id:String){
                waitFor("stop-$key-$id")
                androidx.test.espresso.Espresso.closeSoftKeyboard()
                ui.waitForIdle()
                tap("stop-$key-$id")
                waitFor("selected-$key-$id")
            }
            fill("qfrom","55_02");station("from","55_02")
            fill("qto","1_01");station("to","1_01")
            fill("time","13:45")
            tap("transit-find");waitFor("transit-result")
            ui.onNodeWithTag("transit-result").performScrollTo()
            shot("$look-transit");tap("sheet-close")
            tap("nav-map");waitFor("map-row-"+nodes.first().id)
            tap("map-row-"+nodes.first().id);shot("$look-map")
            tap("map-layers");waitFor("sheet-close");shot("$look-layers");tap("sheet-close")
            if(theme=="magazine" && language=="zh"){
                tap("map-layers");tap("toggle-机场与车站");tap("sheet-close")
                restore.emulateSavedInstanceStateRestore()
                waitFor("map-layers");tap("map-layers")
                ui.onNodeWithTag("toggle-机场与车站").assertIsOff()
                tap("toggle-机场与车站");tap("sheet-close")
            }
            if(oldPin!=null){
                tap("map-day-2");waitFor("map-row-"+extra.first().id)
                tap("map-search");tap("search-pin")
                fill("name","合成落针");fill("lat","43.195");fill("lon","141.005")
                waitFor("pin-city");shot("$look-pin");tap("save-pin")
                ui.waitUntil(10000){!vm.busy.value && !shown("save-pin")}
                val pin=r.places.library(b).first().first{it.fields.name=="合成落针"}
                assertEquals(city.id,pin.place.cityId)
                assertEquals("JP",r.routeSite(pin,null).endpoint!!.country)
                tap("near-"+pin.place.id);tap("place-to-plan")
                tap("select-trigger-"+if(language=="ja")"この予定の前に挿入" else "插入到此站前")
                ui.onAllNodes(hasText("合成終点") and hasClickAction()).onLast().performScrollTo().performClick()
                waitFor("route-problem-COUNTRY")
                ui.onNodeWithTag("route-city-"+oldPin.id).performScrollTo()
                shot("$look-city");tap("route-city-"+oldPin.id);tap("city-"+city.id)
                waitFor(walkAction)
                ui.onNodeWithTag(walkAction).performScrollTo();shot("$look-walk")
                tap("insert-apply");waitFor("plan-apply");tap("plan-apply");waitFor("nav-plan")
                val added=r.state(b,a).plan.stops(pinDay).single{it.place==pin.place.id}
                tap("nav-plan");tap("leg-"+added.id);tap("leg-routes");waitFor(if(BuildConfig.TRAVEL_ROUTES.isEmpty())"route-disabled" else "route-find")
                ui.onNodeWithTag("route-mode-TRANSIT").assertDoesNotExist()
                ui.onNodeWithTag("route-mode-BICYCLE").assertDoesNotExist()
                ui.onNodeWithTag("route-timetable").assertExists()
                shot("$look-route")
                repeat(2){ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()}
                tap("nav-map");tap("map-day-1");waitFor("map-row-"+nodes.first().id)
            }
            tap("map-search");waitFor("sheet-close");shot("$look-search")
            if(theme=="magazine" && language=="zh"){
                ui.onNodeWithTag("near-"+nodes[1].place).performScrollTo()
                shot("$look-results")
            }
            val badge=if(language=="zh")"迁址待核对" else "掲載終了"
            ui.waitUntil(10000){ui.onAllNodesWithText(badge,substring=true).fetchSemanticsNodes().isNotEmpty()}
            tap("near-"+nodes[1].place);waitFor("place-to-plan");shot("$look-details")
            tap("place-nearby")
            ui.waitUntil(10000){ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().size>=3}
            shot("$look-nearby")
            ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()
            tap("place-to-plan");waitFor("insert-apply");shot("$look-insert")
            ui.onNodeWithTag("insert-comparison").performScrollTo();shot("$look-before-after")
            tap("insert-apply");waitFor("plan-apply");tap("plan-apply")
            waitFor("nav-plan")
            assertEquals(4,r.state(b,a).plan.stops(d).size)
            tap("nav-plan");waitFor("plan-map");tap("plan-map");shot("$look-plan")
            if(theme=="magazine" && language=="zh"){
                tap("day-3")
                tap("leg-"+bus.last().id);tap("leg-transit");waitFor("transit-version")
                station("from","55_02")
                ui.waitUntil(10000){ui.onAllNodes(hasTestTag("transit-find") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
                tap("transit-find");waitFor("transit-preview");tap("transit-preview");waitFor("plan-apply")
                tap("plan-apply");waitFor("nav-map")
                val planned=r.state(b,a).plan
                val m=planned.moves.single{it.to==bus.last().id && it.active}
                assertEquals(75,m.ride)
                assertEquals(2400L,planned.effective(busDate).single{it.target==m.id}.amount!!.minor)
                tap("plan-undo");waitFor("plan-apply");tap("plan-apply");waitFor("nav-map")
                val unplanned=r.state(b,a)
                assertTrue(unplanned.plan.moves.none{it.to==bus.last().id && it.active})
                assertTrue(r.applyPlan(r.previewPlan(unplanned,planned,"BEFORE_REPLACE")))
                ui.waitUntil(10000){shown("plan-undo")}
                tap("leg-"+bus.last().id);fill("buffer","5");tap("move-preview");waitFor("plan-apply")
                shot("$look-buffer");tap("plan-apply");waitFor("nav-map")
                val edited=r.state(b,a).plan
                val changed=edited.moves.single{it.id==m.id}
                assertEquals(5,changed.buffer);assertTrue(changed.transit.single().real)
                assertEquals(m.transit,changed.transit)
                assertEquals(2400L,edited.effective(busDate).single{it.target==m.id}.amount!!.minor)
                tap("plan-undo");waitFor("plan-apply");tap("plan-apply");waitFor("nav-map")
                assertEquals(m,r.state(b,a).plan.moves.single{it.id==m.id})
                tap("nav-map");waitFor("travel-map");shot("$look-bus")
                tap("nav-plan")
            }
            tap("nav-fees");waitFor("money-map-cost");tap("money-map-cost")
            waitFor("travel-map");ui.onNodeWithTag("travel-map").performScrollTo()
            shot("$look-cost")
            tap("cost-filter");waitFor("cost-filter-apply");shot("$look-filter");tap("cost-filter-apply")
            tap("cost-kind-visits");tap("cost-kind-planned");tap("cost-kind-actual")
            ui.waitUntil(10000){ui.onAllNodesWithTag("map-pin-cost:0").fetchSemanticsNodes().isNotEmpty()}
            ui.onAllNodesWithTag("map-pin-cost:0").onLast().performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().size==2}
            if(theme=="magazine" && language=="zh"){
                tap("travel-receipt");waitFor("media-receipt-strip")
                ui.onNodeWithTag("media-receipt-strip").performScrollTo()
                tap("media-receipt-"+receipt);waitFor("media-image-zoom");shot("$look-receipt")
                repeat(4){ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()}
                tap("nav-overview")
            }else{
                ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()
                tap("sheet-close");tap("nav-overview")
            }
            ui.runOnIdle{vm.selectBook(b)}
            ui.waitUntil(10000){!vm.busy.value}
        }
    }

    private fun choose(label:String,value:String){
        tap("select-trigger-"+label)
        if(value=="小樽")ui.onAllNodes(hasText("札幌") and isSelectable()).assertCountEquals(0)
        ui.onNode(hasText(value) and isSelectable()).performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithTag("select-trigger-"+label).assertTextContains(value)
    }

    private suspend fun prepay(repo:LedgerRepository,r:TravelRepository,b:String,a:String,costs:List<Cost>,paid:String){
        val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-12-01")
        val category=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
        for(c in costs){
            val n=c.amount!!.minor
            val trip=r.state(b,a).trip
            val request=PaymentRequest(trip.tripUuid,a,trip.revision,listOf(MatchLine(c.quote.portions.single().id,n,n)))
            val draft=EntryDraft(accountId=bank,categoryId=category,date=paid,activityId=a,amount=n.toString(),merchant=c.title,travelPayment=request)
            assertNotNull(repo.commitEntryReview(b,repo.previewEntry(b,draft)))
        }
    }

    @Test fun matchOnlyChangesChosenUnpaidStop()=withLedger{repo,vm,_,_->
        val b=repo.createBook("合成",Currency.JPY)
        repo.setActivityMode(b,true)
        val a=repo.saveActivity(b,"北海道","2027-02-08","2027-02-15",null)
        val r=vm.travel
        check(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
        val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
        val p=r.savePlace(b,null,PlaceFields("運河"),Preference(),Tags(),addTo=a)
        val nodes=(9..12).map{day->Stop(date="2027-02-"+day.toString().padStart(2,'0'),title="運河",place=p.id,
            mode="FLEX",minutes=30,locked=day==10)}
        val cost=Cost(nodes.first().id,"食事",Quote(TravelPrice(1200,"JPY")).allocate(listOf(me),me))
        val order=Order(title="宿",type="STAY",state="BOOKED",people=listOf(me),place=p.id,revision=p.currentRevisionId,
            stay=Stay(Stamp("2027-02-13","15:00","Asia/Tokyo"),Stamp("2027-02-14","10:00","Asia/Tokyo")))
        val state=r.state(b,a)
        val next=state.plan.copy(nodes=nodes).reserve(order,clock.millis()).copy(costs=listOf(cost))
        check(r.applyPlan(r.previewPlan(state,next,"ORDER",external=true)))
        val item=r.places.currentLibrary(b).first().single()
        val details=TravelServices(Transport{_,_->"""{"id":"paid","displayName":{"text":"小樽運河"}}""".toByteArray()},"ja").details("paid")
        val stale=r.previewMatch(item,details)
        prepay(repo,r,b,a,listOf(cost),"2026-12-28")
        val before=r.state(b,a)
        val move=MatchDecision("paid",replace=setOf("name"),move=stale.future.filter{it.stop.id==nodes.first().id})
        assertTrue(runCatching{r.commitMatch(stale,move)}.isFailure)
        val review=r.previewMatch(item,details)
        assertEquals(nodes.drop(2).map{it.id}.toSet(),review.future.filterNot{it.protected}.map{it.stop.id}.toSet())
        val updated=r.commitMatch(review,move.copy(move=review.future.filter{it.stop.id==nodes.last().id}))
        val after=r.state(b,a)
        assertEquals(before.accounts.links,after.accounts.links)
        assertEquals(before.plan.orders,after.plan.orders)
        for(n in before.plan.nodes){
            val result=after.plan.nodes.single{it.id==n.id}
            if(n.id==nodes.last().id)assertEquals(updated.currentRevisionId,result.revision)else assertEquals(n,result)
        }
    }

    @Test fun prepaidStayKeepsAreaThroughOrderEdit()=withLedger{repo,vm,prefs,_->
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        val r=vm.travel
        val nights=listOf("2027-02-08","2027-02-09")
        val checkout="2027-02-10"
        val paid="2026-12-28"
        val sheet=hasAnyAncestor(hasTestTag("sheet-scroll"))
        for((theme,language) in testLooks(this@TravelMapFlowTest)){
            val ja=language=="ja"
            val look="$theme-$language"
            val b=repo.createBook("旅",Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val a=repo.saveActivity(b,"北海道",nights.first(),checkout,Money(Currency.JPY,180000),true)
            repo.setActivityMode(b,true,a)
            val (sapporo,otaru)=Cities.catalog(b)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=listOf(otaru,sapporo)))))
            val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
            val info=PlaceFields("宿",latE7=431950000,lngE7=1409943000,hours="09:00-17:00")
            val later=theme=="journal"
            val hotel=r.savePlace(b,null,info,Preference(),Tags(),otaru.takeUnless{later},addTo=a)
            val shop=r.savePlace(b,null,PlaceFields("店",latE7=431950000,lngE7=1410110000),Preference(),Tags(),otaru,addTo=a)
            val stop=Stop(date=nights.first(),title="店",place=shop.id,minutes=30,mode="FLEX")
            val order=Order(title="宿",type="STAY",state="BOOKED",people=listOf(me),place=hotel.id,
                stay=Stay(Stamp(nights.first(),"15:00","Asia/Tokyo"),Stamp(checkout,"10:00","Asia/Tokyo")))
            val stay=Cost(order.id,"宿",Quote(TravelPrice(7000,"JPY")).allocate(listOf(me),me),committed=true)
            val costs=listOf(stay,Cost(stop.id,"店",Quote(TravelPrice(200,"JPY")).allocate(listOf(me),me)))
            val before=r.state(b,a)
            val plan=before.plan.copy(nodes=listOf(stop)).reserve(order,clock.millis()).copy(costs=costs)
            assertTrue(r.applyPlan(r.previewPlan(before,plan,"ORDER",external=true)))
            if(later){
                val blank=r.state(b,a)
                assertTrue(blank.plan.nodes.filter{it.order==order.id}.all{it.area.isEmpty()})
                r.savePlace(b,r.places.get(b,hotel.id)!!,info,Preference(),Tags(),otaru)
                assertTrue(r.applyPlan(r.previewPlan(blank,blank.plan.copy(defaultStart="08:00"))))
            }
            prepay(repo,r,b,a,costs,paid)
            val links=r.state(b,a).accounts.links.toSet()
            assertEquals(nights,links.single{it.costId==stay.id}.days())
            suspend fun verify(bags:Int=0):PlanState{
                val state=r.state(b,a)
                val nodes=state.plan.nodes.filter{it.order==order.id}
                assertTrue(nodes.any{it.system})
                assertEquals(bags,nodes.count{it.kind=="BAG"})
                assertEquals(setOf("STAY_IN","STAY_OUT"),nodes.filterNot{it.system || it.kind=="BAG"}.map{it.kind}.toSet())
                assertTrue(nodes.filterNot{it.system}.all{it.area==otaru.id && it.revision==hotel.currentRevisionId})
                assertEquals(links,state.accounts.links.toSet())
                val item=r.places.library(b).first().single{it.place.id==hotel.id}
                val revision=state.accounts.places.getValue(hotel.currentRevisionId)
                assertEquals(otaru.id,revision.historicalArea(item,nodes,state.accounts.places,stay))
                return state
            }
            verify()
            val changed=r.savePlace(b,r.places.get(b,hotel.id)!!,info,Preference(),Tags(),sapporo)
            assertEquals(hotel.currentRevisionId,changed.currentRevisionId)
            val city=verify()
            val longer=city.plan.copy(nodes=city.plan.nodes.map{if(it.id==stop.id)it.copy(minutes=45) else it})
            assertTrue(r.applyPlan(r.previewPlan(city,longer)))
            verify()
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            tap("activity-open-$a")
            val area=if(ja)"エリア" else "区域"
            val group=if(ja)"集計" else "分组"
            fun grouped(stage:String){
                tap("nav-fees");tap("money-map-cost");tap("cost-filter");choose(group,area);tap("cost-filter-apply")
                ui.onAllNodes(sheet and hasText("7,200",substring=true)).assertCountEquals(2)
                ui.onNode(sheet and hasText("小樽")).assertExists()
                ui.onNode(sheet and hasText("札幌")).assertDoesNotExist()
                ui.onNode(sheet and hasText(if(ja)"場所なし" else "无地点")).assertDoesNotExist()
                ui.onAllNodes(sheet and hasClickAction()).onLast().performScrollTo()
                shot("$look-$stage")
            }
            grouped("minutes")
            tap("sheet-close");tap("nav-overview")
            val refreshed=r.savePlace(b,changed,info.copy(hours="10:00-18:00"),Preference(),Tags(),sapporo)
            assertNotEquals(hotel.currentRevisionId,refreshed.currentRevisionId)
            val hours=verify()
            val noted=hours.plan.orders.single().copy(note="朝食")
            assertTrue(r.applyPlan(r.previewPlan(hours,hours.plan.reserve(noted,clock.millis()),"ORDER",external=true)))
            val saved=verify()
            assertEquals(noted,saved.plan.orders.single())
            val luggage=noted.copy(stay=noted.stay!!.copy(drop=Stamp(nights.first(),"11:00","Asia/Tokyo"),
                pickup=Stamp(checkout,"14:00","Asia/Tokyo")))
            assertTrue(r.applyPlan(r.previewPlan(saved,saved.plan.reserve(luggage,clock.millis()),"ORDER",external=true)))
            assertEquals(luggage,verify(bags=2).plan.orders.single())
            grouped("bags")
            val use=if(ja)"利用日" else "使用日"
            val pay=if(ja)"支払日" else "付款日"
            tap("cost-filter");choose(group,use);choose(area,"小樽");tap("cost-filter-apply")
            ui.onNode(sheet and hasText("7,200",substring=true)).assertExists()
            for(day in nights)ui.onNode(sheet and hasText("宿") and hasText(day) and hasText("3,500",substring=true)).assertExists()
            ui.onAllNodes(sheet and hasText("宿") and hasClickAction()).onLast().performScrollTo()
            shot("$look-use")
            tap("cost-filter");choose(group,pay)
            ui.onNodeWithTag("select-trigger-"+area).assertTextContains("小樽")
            choose(pay,paid);tap("cost-filter-apply")
            ui.onAllNodes(sheet and hasText("7,200",substring=true)).assertCountEquals(2)
            ui.onNode(sheet and hasText("宿") and hasText("7,000",substring=true)).performScrollTo()
            shot("$look-paid")
            tap("sheet-close");tap("nav-overview")
            ui.runOnIdle{vm.selectBook(b)}
            ui.waitUntil(10000){!vm.busy.value}
        }
    }

    @Test fun prepaidStopsAndIndependentVisit()=withLedger{repo,vm,prefs,_->
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        val r=vm.travel
        val day="2027-02-08"
        val checkout="2027-02-09"
        val revisit="2027-02-10"
        val paid="2026-12-28"
        val sheet=hasAnyAncestor(hasTestTag("sheet-scroll"))
        for((theme,language) in testLooks(this@TravelMapFlowTest)){
            val ja=language=="ja"
            val look="$theme-$language"
            clock.now=java.time.Instant.parse("2026-12-28T00:00:00Z")
            val b=repo.createBook("旅",Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val a=repo.saveActivity(b,"北海道",day,revisit,Money(Currency.JPY,180000),true)
            repo.setActivityMode(b,true,a)
            val (sapporo,otaru)=Cities.catalog(b)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=listOf(otaru,sapporo)))))
            val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
            suspend fun save(fields:PlaceFields)=r.savePlace(b,null,fields,Preference(),Tags(),otaru,addTo=a)
            val hotel=save(PlaceFields("宿",latE7=431950000,lngE7=1409943000))
            val shop=save(PlaceFields("移動店",latE7=431950000,lngE7=1410110000))
            val info=PlaceFields("名前だけ",hours="09:00-17:00")
            val other=save(info)
            val moved=Stop(date=day,title="移動店",place=shop.id,minutes=30,mode="FLEX")
            val control=Stop(date=day,title=info.name,place=other.id,minutes=20,mode="FLEX")
            val free=Stop(date=revisit,title="再訪",place=hotel.id,minutes=10,mode="FLEX")
            val order=Order(title="宿",type="STAY",state="BOOKED",people=listOf(me),place=hotel.id,revision=hotel.currentRevisionId,
                stay=Stay(Stamp(day,"15:00","Asia/Tokyo"),Stamp(checkout,"10:00","Asia/Tokyo")))
            fun cost(target:String,name:String,n:Long)=Cost(target,name,Quote(TravelPrice(n,"JPY")).allocate(listOf(me),me))
            val costs=listOf(cost(order.id,order.title,7000).copy(committed=true),cost(moved.id,moved.title,1000),cost(control.id,info.name,200))
            val before=r.state(b,a)
            val plan=before.plan.copy(nodes=listOf(control,moved,free)).reserve(order,clock.millis()).copy(costs=costs)
            assertTrue(r.applyPlan(r.previewPlan(before,plan,"ORDER",external=true)))
            prepay(repo,r,b,a,costs,paid)
            val prepaid=r.state(b,a)
            assertEquals(3,prepaid.accounts.links.size)
            assertTrue(prepaid.accounts.links.all{it.days()==listOf(day)})
            val stop=prepaid.plan.nodes.single{it.id==moved.id}
            assertTrue(r.applyPlan(r.previewPlan(prepaid,prepaid.plan.insert(stop.copy(date=checkout)))))
            val cityOnly=r.savePlace(b,r.places.get(b,other.id)!!,info,Preference(),Tags(),sapporo)
            assertEquals(other.currentRevisionId,cityOnly.currentRevisionId)
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            tap("activity-open-$a")
            val group=if(ja)"集計" else "分组"
            val area=if(ja)"エリア" else "区域"
            fun grouped(){
                tap("nav-fees");tap("money-map-cost");tap("cost-filter");choose(group,area);tap("cost-filter-apply")
                ui.onAllNodes(sheet and hasText("8,200",substring=true)).assertCountEquals(2)
                ui.onNode(sheet and hasText("小樽")).assertExists()
                ui.onNode(sheet and hasText("札幌")).assertDoesNotExist()
            }
            grouped()
            ui.onNode(sheet and hasText(info.name) and hasClickAction()).performScrollTo()
            shot("$look-city")
            tap("sheet-close");tap("nav-overview")
            val updated=r.savePlace(b,cityOnly,info.copy(hours="10:00-18:00"),Preference(),Tags(),sapporo)
            clock.now=java.time.Instant.parse("2027-02-10T08:00:00Z")
            val ready=r.state(b,a)
            assertEquals(updated.currentRevisionId,ready.plan.nodes.single{it.id==control.id}.revision)
            val stops=ready.plan.nodes.filter{!it.system && it.place!=null}
            assertEquals(5,stops.size)
            assertEquals(2,stops.count{it.date==checkout})
            val facts=stops.map{Actual(it.id,Stamp(it.date,it.time?:"12:00","Asia/Tokyo").instant.toEpochMilli(),null,newKey())}
            assertTrue(r.applyPlan(r.previewPlan(ready,ready.plan.copy(facts=facts),"FACT")))
            assertEquals(prepaid.accounts.links.toSet(),r.state(b,a).accounts.links.toSet())
            grouped()
            val noSpend=hasText(if(ja)"訪問済み・支出記録なし" else "已到访，无消费记录")
            ui.onAllNodes(sheet and noSpend).assertCountEquals(1)
            ui.onNode(sheet and noSpend and hasText(free.title)).performScrollTo()
            shot("$look-actual")
            ui.onNode(sheet and hasTestTag("report-PAID")).performScrollTo()
            tap("cost-kind-visits")
            ui.onNodeWithTag("cost-kind-visits").assertIsSelected()
            tap("cost-filter");choose(area,"小樽")
            val place=if(ja)"場所" else "地点"
            tap("select-trigger-"+place)
            ui.onNode(hasText("移動店") and isSelectable()).assertDoesNotExist()
            ui.onNode(hasText(info.name) and isSelectable()).assertDoesNotExist()
            ui.onNode(hasText("宿") and isSelectable()).performScrollTo().performClick()
            tap("cost-filter-apply")
            ui.onNodeWithTag("map-pin-"+free.id).assertExists()
            ui.onNode(sheet and hasText(free.title) and hasText(revisit)).assertExists()
            ui.onNode(sheet and hasText(checkout)).assertDoesNotExist()
            ui.onNode(sheet and hasText(day)).assertDoesNotExist()
            shot("$look-visits")
            tap("sheet-close");tap("nav-overview")
            ui.runOnIdle{vm.selectBook(b)}
            ui.waitUntil(10000){!vm.busy.value}
        }
    }

    @Test fun refreshedUnlocatedPaymentsAndVisits()=withLedger{repo,vm,prefs,_->
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        val r=vm.travel
        val day="2027-02-08"
        val paid="2026-12-28"
        val sheet=hasAnyAncestor(hasTestTag("sheet-scroll"))
        val pins=SemanticsMatcher("map pins"){
            it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.TestTag){""}.startsWith("map-pin-")
        }
        for((theme,language) in testLooks(this@TravelMapFlowTest)){
            val ja=language=="ja"
            val look="$theme-$language"
            clock.now=java.time.Instant.parse("2026-12-28T00:00:00Z")
            val b=repo.createBook("旅",Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val a=repo.saveActivity(b,"北海道",day,"2027-02-10",Money(Currency.JPY,180000),true)
            repo.setActivityMode(b,true,a)
            val (sapporo,otaru)=Cities.catalog(b)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=listOf(otaru,sapporo)))))
            val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
            val fields=listOf(PlaceFields("名前だけ"),PlaceFields("住所だけ",address="小樽市1-1"),
                PlaceFields("食堂",latE7=431950000,lngE7=1409943000),PlaceFields("無料館",latE7=431950000,lngE7=1410050000),
                PlaceFields("未訪問")).map{it.copy(hours="09:00-17:00")}
            val stops=fields.mapIndexed{i,info->
                val place=r.savePlace(b,null,info,Preference(),Tags(),if(i==4)sapporo else otaru,addTo=a)
                Stop(date=day,title=info.name,place=place.id,revision=place.currentRevisionId,minutes=30,mode="FLEX")
            }
            val costs=listOf(1000L,200L,30L).mapIndexed{i,n->
                Cost(stops[i].id,stops[i].title,Quote(TravelPrice(n,"JPY")).allocate(listOf(me),me))
            }
            val before=r.state(b,a)
            assertTrue(r.applyPlan(r.previewPlan(before,before.plan.copy(nodes=stops,costs=costs))))
            prepay(repo,r,b,a,costs,paid)
            val links=r.state(b,a).accounts.links
            for(i in costs.indices)r.savePlace(b,r.places.get(b,stops[i].place!!)!!,
                fields[i].copy(hours="10:00-18:00",phone="0000"),Preference(),Tags(),otaru)
            clock.now=java.time.Instant.parse("2027-02-08T06:00:00Z")
            val refreshed=r.state(b,a)
            for(i in costs.indices)assertNotEquals(stops[i].revision,refreshed.plan.nodes.single{it.id==stops[i].id}.revision)
            val visits=stops.take(4).map{Actual(it.id,clock.millis(),null,newKey())}
            assertTrue(r.applyPlan(r.previewPlan(refreshed,refreshed.plan.copy(facts=visits),"FACT")))
            val free=stops[3]
            r.savePlace(b,r.places.get(b,free.place!!)!!,fields[3].copy(latE7=430600000,lngE7=1413500000),Preference(),Tags(),sapporo)
            val after=r.state(b,a)
            assertEquals(links.toSet(),after.accounts.links.toSet())
            assertEquals(otaru.id,after.plan.nodes.single{it.id==free.id}.area)
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            tap("activity-open-$a");tap("nav-fees");tap("money-map-cost")
            val group=if(ja)"集計" else "分组"
            val area=if(ja)"エリア" else "区域"
            val use=if(ja)"利用日" else "使用日"
            val pay=if(ja)"支払日" else "付款日"
            for(axis in listOf(use,pay)){
                tap("cost-filter");choose(group,axis);choose(area,"小樽");tap("cost-filter-apply")
                ui.onAllNodes(sheet and hasText("1,230",substring=true)).assertCountEquals(2)
                ui.onAllNodes(pins).assertCountEquals(1)
                ui.onNodeWithContentDescription("食堂").assertExists()
                if(axis==use)ui.onAllNodesWithText(if(ja)"訪問済み・支出記録なし" else "已到访，无消费记录").assertCountEquals(1)
                else ui.onAllNodesWithText(if(ja)"位置なし" else "未定位",substring=true).assertCountEquals(2)
                shot(look+if(axis==use)"-use" else "-paid")
                ui.onNodeWithText("小樽 ×").performScrollTo().performClick()
            }
            tap("cost-filter");choose(group,area);tap("cost-filter-apply")
            ui.onNodeWithText(if(ja)"場所なし" else "无地点").assertDoesNotExist()
            ui.onAllNodes(sheet and hasText("1,230",substring=true)).assertCountEquals(2)
            ui.onNode(sheet and hasText("小樽")).performScrollTo()
            ui.onNodeWithText(if(ja)"訪問済み・支出記録なし" else "已到访，无消费记录").performScrollTo()
            shot("$look-area")
            ui.onNode(sheet and hasTestTag("report-PAID")).performScrollTo()
            tap("cost-kind-visits")
            ui.onNodeWithTag("cost-kind-visits").assertIsSelected()
            tap("cost-filter");choose(area,"小樽");tap("cost-filter-apply")
            ui.onAllNodes(pins).assertCountEquals(1)
            ui.onNodeWithTag("map-pin-"+free.id).assertExists()
            ui.onNode(sheet and hasText("食堂")).assertDoesNotExist()
            ui.onNodeWithText("未訪問").assertDoesNotExist()
            ui.onNodeWithTag("travel-map").performScrollTo()
            shot("$look-visits")
            tap("sheet-close");tap("nav-overview")
            ui.runOnIdle{vm.selectBook(b)}
            ui.waitUntil(10000){!vm.busy.value}
        }
    }

    @Test fun paidAreaAfterPlaceRefresh()=withLedger{repo,vm,prefs,_->
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        fun close(){ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()}
        fun yen(n:Long)=Money(Currency.JPY,n)
        val day="2027-02-08"
        val paid="2026-12-28"
        val refunded="2027-03-05"
        val r=vm.travel
        for((theme,language) in testLooks(this@TravelMapFlowTest)){
            val ja=language=="ja"
            val look="$theme-$language"
            val b=repo.createBook("旅",Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val a=repo.saveActivity(b,"北海道",day,"2027-02-10",yen(180000),true)
            repo.setActivityMode(b,true,a)
            val (sapporo,otaru)=Cities.catalog(b)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=listOf(otaru,sapporo)))))
            val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
            val locations=listOf("食堂","宿","移転店").mapIndexed{i,name->
                val fields=PlaceFields(name,latE7=431950000,lngE7=1409943000+i*80000,hours="09:00-17:00")
                r.savePlace(b,null,fields,Preference(),Tags(),otaru,addTo=a) to fields
            }
            val nodes=locations.filterIndexed{i,_->i!=1}.map{(place,fields)->
                Stop(date=day,title=fields.name,place=place.id,revision=place.currentRevisionId,minutes=30,mode="FLEX")
            }
            val hotel=locations[1].first
            val order=Order(title="宿",type="STAY",state="BOOKED",people=listOf(me),place=hotel.id,revision=hotel.currentRevisionId,
                stay=Stay(Stamp(day,"15:00","Asia/Tokyo"),Stamp("2027-02-09","10:00","Asia/Tokyo")))
            fun cost(id:String,name:String,n:Long)=Cost(id,name,Quote(TravelPrice(n,"JPY")).allocate(listOf(me),me),dates=listOf(day))
            val costs=listOf(cost(nodes[0].id,"食堂",1000),cost(order.id,"宿",7000).copy(committed=true),cost(nodes[1].id,"移転店",300))
            val before=r.state(b,a)
            val plan=before.plan.copy(nodes=nodes).reserve(order,repo.clock.millis()).copy(costs=costs+cost("manual:tea","茶",500))
            assertTrue(r.applyPlan(r.previewPlan(before,plan,"ORDER",external=true)))
            val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,yen(20000),"2026-12-01")
            val category=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
            for(c in costs){
                val amount=c.amount!!.minor
                val event=repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=category,date=paid,activityId=a,amount=amount.toString(),merchant=c.title))
                val trip=r.state(b,a).trip
                val part=c.quote.portions.single().id
                r.commitPayment(r.previewPayment(b,"E:"+event,PaymentRequest(trip.tripUuid,a,trip.revision,listOf(MatchLine(part,amount,amount)))))
                if(c==costs.first())repo.saveRefund(b,RefundInput(event,yen(100),bank,yen(100),yen(100),refunded,true))
            }
            val links=r.state(b,a).accounts.links
            for((place,fields) in locations){
                val moved=place.id==nodes.last().place
                val updated=if(moved)fields.copy(latE7=430600000,lngE7=1413500000) else fields.copy(hours="10:00-18:00",phone="0000")
                r.savePlace(b,r.places.get(b,place.id)!!,updated,Preference(),Tags(),if(moved)sapporo else otaru)
            }
            val after=r.state(b,a)
            assertEquals(links.toSet(),after.accounts.links.toSet())
            assertNotEquals(nodes.first().revision,after.plan.nodes.single{it.id==nodes.first().id}.revision)
            assertEquals(nodes.last().revision,after.plan.nodes.single{it.id==nodes.last().id}.revision)
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            tap("activity-open-$a");tap("nav-fees");tap("money-map-cost")
            val use=if(ja)"利用日" else "使用日"
            val pay=if(ja)"支払日" else "付款日"
            val group=if(ja)"集計" else "分组"
            val area=if(ja)"エリア" else "区域"
            val entire=if(ja)"全日程" else "全程"
            tap("cost-filter");choose(group,use);choose(area,"小樽");tap("cost-filter-apply")
            ui.onNode(hasTestTag("panel-status") and hasText("8,200",substring=true)).assertExists()
            shot("$look-use")
            tap("cost-filter");choose(group,pay);choose(pay,paid);choose(area,"小樽");tap("cost-filter-apply")
            ui.onNode(hasTestTag("panel-status") and hasText("8,300",substring=true)).assertExists()
            repeat(3){ui.onNodeWithTag("map-pin-cost:"+it).assertExists()}
            shot("$look-paid")
            tap("cost-filter");choose(pay,refunded);choose(if(ja)"場所" else "地点","食堂");tap("cost-filter-apply")
            ui.onNodeWithTag("map-pin-cost:0").assertExists()
            ui.onNodeWithText(if(ja)"返金" else "退款",substring=true).assertExists()
            shot("$look-refund")
            tap("cost-filter");choose(pay,entire);tap("cost-filter-apply")
            ui.onAllNodesWithText("900",substring=true).onFirst().assertExists()
            tap("map-pin-cost:0")
            ui.onNodeWithText(if(ja)"明細を選択" else "选择账单").assertExists()
            shot("$look-bills")
            close();close()
            tap("money-cash");tap("cost-filter");choose(group,pay);choose(pay,refunded)
            val toggle=if(ja)"toggle-予定を見る" else "toggle-查看预计"
            tap(toggle)
            ui.onNodeWithTag("select-trigger-"+group).assertTextContains(use)
            ui.onNodeWithTag("select-trigger-"+use).assertTextContains(entire)
            ui.onAllNodesWithTag("sheet-header").assertCountEquals(1)
            ui.onAllNodesWithText("500",substring=true).onFirst().performScrollTo().assertIsDisplayed()
            shot("$look-estimate")
            choose(use,day);tap(toggle)
            ui.onNodeWithTag("select-trigger-"+group).assertTextContains(pay)
            ui.onNodeWithTag("select-trigger-"+pay).assertTextContains(entire)
            close();tap("nav-overview")
            ui.runOnIdle{vm.selectBook(b)}
            ui.waitUntil(10000){!vm.busy.value}
        }
    }

    @Test fun insertionCityAndPaymentFilter()=withLedger{repo,vm,prefs,_->
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        fun waitFor(tag:String)=ui.waitUntil(10000){
            check(vm.error.value==null){vm.error.value.toString()}
            !vm.busy.value && ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        fun choose(label:String,value:String){
            tap("select-trigger-"+label)
            ui.onAllNodes(hasText(value) and hasClickAction()).onLast().performScrollTo().performClick()
            ui.waitForIdle()
        }
        val day="2027-02-08"
        val paid="2026-12-28"
        val r=vm.travel
        for((theme,language) in testLooks(this@TravelMapFlowTest)){
            val ja=language=="ja"
            val look="$theme-$language"
            val b=repo.createBook("旅",Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val a=repo.saveActivity(b,"北海道",day,"2027-02-10",Money(Currency.JPY,180000),true)
            repo.setActivityMode(b,true,a)
            val city=Cities.catalog(b)[1]
            val cities=if(theme=="magazine")listOf(city,Cities.catalog(b)[0])else listOf(city)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=cities))))
            suspend fun place(name:String,lon:Int,region:City?)=r.savePlace(b,null,
                PlaceFields(name,latE7=431950000,lngE7=lon),Preference(),Tags(),region,addTo=a)
            val start=place("駅",1409943000,city)
            val end=place("終点",1410110000,city)
            val old=place("旧地点",1410050000,null)
            val nodes=listOf(
                Stop(date=day,title="駅",place=start.id,revision=start.currentRevisionId,minutes=30,mode="FLEX",time="09:00"),
                Stop(date=day,title="終点",place=end.id,revision=end.currentRevisionId,minutes=10,mode="FLEX"))
            val before=r.state(b,a)
            assertTrue(r.applyPlan(r.previewPlan(before,before.plan.copy(nodes=nodes))))
            val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-12-01")
            val food=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
            val draft=EntryDraft(accountId=bank,categoryId=food,date=paid,activityId=a,amount="580",merchant="茶")
            val receipt=receiptImage(repo,b,draft)
            val event=repo.saveEntry(b,draft.copy(mediaInitialized=true,receiptFileIds=listOf(receipt)))
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            tap("activity-open-$a")
            tap("nav-map");tap("map-search");tap("near-"+old.id);tap("place-to-plan")
            val position=if(ja)"この予定の前に挿入" else "插入到此站前"
            choose(position,"終点")
            val inputs=mapOf("stay" to "45","estimate" to "1500","first" to "12","last" to "8")
            for((key,value) in inputs){
                ui.onNodeWithTag("plan-field-$key").performScrollTo().performTextReplacement(value)
                androidx.test.espresso.Espresso.closeSoftKeyboard();ui.waitForIdle()
            }
            tap("route-city-"+old.id);tap("city-"+city.id);waitFor(walkAction)
            ui.onNodeWithTag("select-trigger-"+position).assertTextContains("終点")
            for((key,value) in inputs)ui.onNodeWithTag("plan-field-$key").assertTextContains(value)
            ui.onNodeWithTag(walkAction).performScrollTo();shot("$look-retained")
            tap("insert-apply");waitFor("plan-apply")
            ui.onNodeWithText("09:00 駅 → 09:42 旧地点 → 10:35 終点",substring=true).assertExists()
            ui.onAllNodesWithText("1,500",substring=true).onLast().assertExists()
            shot("$look-confirm")
            tap("plan-apply");waitFor("nav-fees")
            val plan=r.state(b,a).plan
            val stops=plan.stops(day)
            assertEquals(listOf(start.id,old.id,end.id),stops.map{it.place})
            assertEquals(45,stops[1].minutes);assertEquals(city.zoneId,stops[1].zone)
            assertEquals(city.id,r.places.get(b,old.id)!!.cityId)
            assertEquals(1500L,plan.total(day).total)
            assertEquals(listOf(12,8),stops.zipWithNext().map{(x,y)->plan.moves.single{it.active && it.pair==(x.id to y.id)}.minutes})
            val trip=r.state(b,a).trip
            val part=plan.costs.single{it.target==stops[1].id}.quote.portions.single().id
            r.commitPayment(r.previewPayment(b,"E:"+event,PaymentRequest(trip.tripUuid,a,trip.revision,
                listOf(MatchLine(part,480,480)))))
            val refundDay="2027-03-03"
            val refund=Money(Currency.JPY,80)
            repo.saveRefund(b,RefundInput(event,refund,bank,refund,refund,refundDay,true,choice=RefundChoice("AUTO",target=part)))
            tap("nav-fees");tap("money-map-cost");tap("cost-filter")
            val useDay=if(ja)"利用日" else "使用日"
            val payDay=if(ja)"支払日" else "付款日"
            val group=if(ja)"集計" else "分组"
            choose(useDay,day);tap("cost-filter-apply")
            tap("cost-filter");choose(group,payDay)
            ui.onNodeWithTag("select-trigger-"+payDay).assertTextContains(if(ja)"全日程" else "全程")
            shot("$look-paid-draft")
            ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()
            ui.onNodeWithText("$day ×").assertExists()
            tap("cost-filter");ui.onNodeWithTag("select-trigger-"+useDay).assertTextContains(day)
            choose(group,payDay);choose(payDay,paid);tap("cost-filter-apply")
            ui.onNodeWithText("$paid ×").assertExists()
            waitFor("map-pin-cost:0")
            ui.onNodeWithText(if(ja)"場所なし" else "无地点",substring=true).assertExists()
            shot("$look-cash-map")
            tap("cost-filter")
            choose(if(ja)"エリア" else "区域","小樽")
            choose(if(ja)"場所" else "地点","旧地点")
            tap("cost-filter-apply");waitFor("map-pin-cost:0")
            ui.onNodeWithText(if(ja)"場所なし" else "无地点",substring=true).assertDoesNotExist()
            ui.onAllNodesWithText("480",substring=true).onLast().assertExists()
            shot("$look-cash-filter")
            tap("cost-filter");choose(payDay,refundDay);tap("cost-filter-apply");waitFor("map-pin-cost:0")
            ui.onNodeWithText(if(ja)"返金" else "退款",substring=true).assertExists()
            shot("$look-cash-refund")
            tap("map-pin-cost:0");waitFor("travel-receipt")
            if(theme=="magazine" && language=="zh"){
                tap("travel-receipt");waitFor("media-receipt-strip")
                ui.onNodeWithTag("media-receipt-strip").performScrollTo()
                tap("media-receipt-"+receipt);waitFor("media-image-zoom");shot("$look-cash-receipt")
                repeat(2){ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()}
            }
            repeat(2){ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()}
            tap("nav-overview")
            ui.runOnIdle{vm.selectBook(b)}
            ui.waitUntil(10000){!vm.busy.value}
        }
    }
    @Test fun dayToolsAndOptimization()=withLedger{repo,vm,prefs,_->
        fun shown(tag:String)=ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        fun waitFor(tag:String)=ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};shown(tag)&&!vm.busy.value}
        fun applyReview(){
            tap("plan-apply")
            ui.waitUntil(10000){!vm.busy.value && !shown("plan-apply")}
        }
        ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
        for((theme,lang) in testLooks(this@TravelMapFlowTest)){
            val ja=lang=="ja"
            val look="$theme-$lang"
            val b=repo.createBook("旅",Currency.JPY,theme,lang)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val date="2027-01-02"
            val second="2027-01-03"
            val zone="Asia/Tokyo"
            val a=repo.saveActivity(b,"北海道",date,second,null,true)
            repo.setActivityMode(b,true,a)
            val r=vm.travel
            val city=Cities.catalog(b)[1]
            val other=Cities.catalog(b).first()
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings(zone,cities=listOf(city,other)))))
            val point=GeoPoint(city.latE7!!/1e7,city.lngE7!!/1e7)
            val key=listOf(b,date,city.id,city.coordVersion,city.rev,null,city.zoneId).joinToString("/")
            val now=clock.instant()
            ForecastCache(context,key+"/"+city.coordUses.split(',')+"/"+point).write(
                Forecast(71,-2.0,-9.0,65,emptyList(),now,now.plusSeconds(3600)))
            val stops=listOf("甲","乙","丙","丁").mapIndexed{i,title->
                val site=r.savePlace(b,null,PlaceFields(title),Preference(),Tags(),if(i%2==0)city else other)
                Stop(date=date,title=title,mode="FLEX",minutes=20,place=site.id,revision=site.currentRevisionId)
            }
            r.places.save(OnlineDetail(b,stops.first().revision!!,"""{"rating":4.6,"count":23}"""))
            for(title in listOf("北一","南二","西三","东四"))
                r.savePlace(b,null,PlaceFields(title),Preference(),Tags(),city,addTo=a)
            val initial=r.state(b,a)
            val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
            val lunch=Order(title=if(ja)"昼食" else "午餐",type="MEAL",state="BOOKED",people=listOf(me),
                start=Stamp(date,"12:00",zone),end=Stamp(date,"13:00",zone))
            var plan=initial.plan.copy(days=initial.plan.days.map{it.copy(start="09:00",city=city.id)})
                .replace(date,stops).reserve(lunch,clock.millis())
            for((x,y) in plan.stops(date).pairs())plan=plan.withMove(Move(x.id,y.id,minutes=10))
            val (x,y)=listOf(stops[0],stops[2]).map{it.copied(second)}
            val bus=Move(x.id,y.id,mode="LOCAL",walk=0,departure=Stamp(second,"09:30",zone),arrival=Stamp(second,"09:36",zone),
                transit=listOf(TransitPart("甲","丙",second,"A",emptyList(),false,"1","fixture")))
            val manual=Move(x.id,y.id,mode="LOCAL",walk=0,minutes=10)
            fun price(m:Move,v:Long)=Cost(m.id,"甲 → 丙",Quote(TravelPrice(v,"JPY")).allocate(listOf(me),me))
            plan=plan.replace(second,listOf(x,y)).withMove(bus).withMove(manual)
                .price(price(bus,180),bus.id).price(price(manual,300),manual.id)
            assertTrue(r.applyPlan(r.previewPlan(initial,plan,"ORDER",external=true)))
            prefs.select(b)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("life")}
            fun enter(){tap("activity-open-$a");waitFor("trip-orders");tap("nav-plan")}
            enter()
            waitFor("plan-weather-"+date)
            ui.waitUntil(10000){ui.onAllNodesWithText("★ 4.6",substring=true).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("plan-weather-"+date).assertTextContains(if(ja)"日没約" else "日落约",substring=true)
                .assertTextContains("Open-Meteo",substring=true)
            shot("$look-day-summary")
            tap("plan-view-1")
            ui.onNodeWithTag("plan-view-1").assertIsSelected()
            shot("$look-day-illustrated")
            tap("plan-view-0")
            tap("plan-check-"+date)
            waitFor("issues-HOURS")
            shot("$look-day-check")
            tap("sheet-close")
            tap("plan-weather-"+date);waitFor("sun-arc");tap("sheet-close")
            tap("plan-shelf")
            ui.onNodeWithTag("plan-pending").performScrollToKey("favorites")
            ui.onNodeWithTag("plan-favorites").assertIsDisplayed().assertHasClickAction()
            shot("$look-shelf")
            tap("plan-favorites");waitFor("place-pick")
            ui.runOnIdle{vm.back()};waitFor("plan-shelf")
            if(shown("plan-pending"))tap("plan-shelf")
            tap("plan-day");waitFor("day-multi");shot("$look-day-tools")
            tap("day-multi");waitFor("plan-multi-cancel")
            tap("plan-node-"+stops.first().id)
            ui.onNodeWithTag("plan-node-"+stops.first().id).assertIsOn()
            val timeline=ui.onNodeWithTag("plan-timeline")
            timeline.performScrollToKey(stops[1].id)
            tap("plan-node-"+stops[1].id)
            ui.onNodeWithTag("plan-node-"+stops[1].id).assertIsOn()
            val centers=listOf("plan-multi-cancel","plan-batch","cloud-selected").map{
                ui.onNodeWithTag(it).assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot.center.y
            }
            assertTrue("Selection toolbar wraps: $centers",centers.max()-centers.min()<2f)
            shot("$look-picked")
            tap("plan-batch")
            ui.onNodeWithText("甲 · 乙").assertExists()
            tap("sheet-close");tap("plan-multi-cancel")
            timeline.performScrollToIndex(0)
            val before=r.state(b,a).plan
            assertFalse(before.times(date).unknown)
            tap("plan-day");tap("day-optimize");tap("optimize-compare")
            waitFor("optimize-grouped")
            val missing="missing-leg-"+stops[0].id+"-"+stops[2].id
            ui.onNodeWithTag("optimize-adopt").performScrollTo()
            ui.onNodeWithTag(missing).assertExists()
            ui.onAllNodesWithText(" min (",substring=true).assertCountEquals(0)
            shot("$look-grouped")
            tap("optimize-adopt");waitFor("plan-apply")
            ui.onAllNodesWithTag(missing).onLast().performScrollTo()
            shot("$look-confirm")
            assertEquals(before,r.state(b,a).plan)
            applyReview()
            ui.runOnIdle{vm.back()};waitFor("activity-open-$a");enter()
            val after=r.state(b,a).plan
            assertEquals(listOf("甲","丙","乙","丁",lunch.title),after.stops(date).map{it.title})
            assertEquals(before.stops(date).last(),after.stops(date).last())
            assertEquals(before.orders,after.orders)
            tap("plan-undo");applyReview()
            assertEquals(before,r.state(b,a).plan)
            tap("day-2");waitFor("plan-weather-"+second)
            tap("plan-day");tap("day-optimize")
            tap("optimize-compare")
            waitFor("optimize-missing-legs")
            ui.onNodeWithTag("optimize-missing-legs").performScrollTo()
            ui.onNodeWithTag("optimize-adopt").assertDoesNotExist()
            shot("$look-no-data")
            ui.onNodeWithText(if(ja)"費用を優先" else "优先降低费用").performScrollTo().performClick()
            tap("optimize-compare");waitFor("optimize-adopt")
            ui.onNodeWithTag("optimize-missing-legs").assertDoesNotExist()
            ui.onNodeWithText("10 → 16 min (+6)",substring=true).performScrollTo()
            ui.onNodeWithText("−JPY 120",substring=true).assertExists()
            ui.onNodeWithTag("optimize-adopt").performScrollTo()
            ui.onNodeWithText("09:30 → 09:36").assertExists()
            shot("$look-tradeoff")
            ui.runOnIdle{vm.back()}
            waitFor("activity-open-$a")
        }
    }
}

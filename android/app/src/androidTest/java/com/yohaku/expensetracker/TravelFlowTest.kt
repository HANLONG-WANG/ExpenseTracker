package com.yohaku.expensetracker

import android.graphics.Bitmap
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
class TravelFlowTest {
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
        val file=File(output,"travel-a/$name.png");file.parentFile!!.mkdirs();
        // Capture the library itself while Android's clipboard preview floats over later pages.
        val image=if(pageOnly)ui.onRoot().captureToImage().asAndroidBitmap() else instrumentation.uiAutomation.takeScreenshot()
        file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }
    @Test fun existingActivityRoundTrip()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(context.cacheDir,"travel-ui-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val repo=LedgerRepository(db,java.time.Clock.fixed(java.time.Instant.parse("2026-12-28T00:00:00Z"),java.time.ZoneId.of("Asia/Tokyo")))
        val vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock))
        fun shown(tag:String)=ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        fun waitFor(tag:String)=ui.waitUntil(10000){shown(tag)&&!vm.busy.value}
        try {
            ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
            for((theme,language) in testLooks(this@TravelFlowTest)) {
                val b=repo.createBook("旅",Currency.JPY,theme,language)
                repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
                repo.setActivityMode(b,true)
                val a=repo.saveActivity(b,if(language=="ja")"冬の北海道" else "北海道冬季旅行","2027-02-08","2027-02-15",Money(Currency.JPY,180000),true)
                repo.setActivityMode(b,true,a)
                prefs.select(b)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                ui.runOnIdle{vm.navigate("life")}
                tap("activity-open-$a")
                waitFor("activity-more")
                ui.pressMenu("activity-more","trip-settings")
                waitFor("trip-preview")
                shot("$theme-$language-enable")
                tap("trip-city")
                shot("$theme-$language-cities")
                tap("city-wikidata-Q242108")
                tap("trip-preview")
                tap("trip-confirm")
                waitFor("trip-overview")
                shot("$theme-$language-overview")
                tap("trip-favorites")
                tap("place-create")
                ui.onNodeWithTag("place-name").performTextInput("北の喫茶店")
                shot("$theme-$language-place-form")
                ui.onNodeWithTag("place-tags").performScrollTo().performTextInput(if(language=="ja")"写真,冬" else "拍照,冬")
                tap("place-save")
                waitFor("place-files")
                assertEquals(2,vm.travel.places.tags(b,a).first().size)
                shot("$theme-$language-place")
                tap("visit-add")
                ui.onNodeWithTag("visit-confirm").assertIsNotEnabled()
                shot("$theme-$language-future")
                tap("sheet-close")
                tap("place-files")
                tap("travel-paste")
                ui.onNodeWithTag("travel-text").performTextReplacement("https://example.test/place")
                tap("travel-text-preview")
                waitFor("travel-accept")
                shot("$theme-$language-import")
                tap("travel-accept")
                waitFor("travel-asset")
                tap("sheet-close")
                tap("page-back")
                tap("filter-TAG:冬")
                shot("$theme-$language-favorites")
                tap("page-back")
                tap("nav-fees")
                waitFor("trip-paid")
                ui.onNodeWithTag("activity-record").assertExists()
                ui.pressMenu("activity-more","trip-close")
                waitFor("trip-confirm")
                shot("$theme-$language-close")
                tap("trip-confirm")
                ui.waitUntil(10000){!shown("trip-nav")&&!vm.busy.value}
                assertEquals(a,repo.dao.features(b)!!.activeActivityId)
                ui.pressMenu("activity-more","trip-settings")
                tap("trip-preview")
                tap("trip-confirm")
                waitFor("trip-overview")
                ui.runOnIdle{vm.back()}
                waitFor("activity-open-$a")
                assertEquals("life",vm.route.value)
                if(theme=="magazine"&&language=="zh"){
                    tap("activity-create")
                    tap("activity-kind-travel")
                    ui.onNodeWithTag("field-活动名称").performTextInput("曼谷")
                    tap("trip-city")
                    ui.onNodeWithTag("city-name").performTextInput("Bangkok")
                    tap("city-wikidata-Q1861")
                    tap("activity-save")
                    waitFor("trip-overview")
                    shot("magazine-zh-bangkok")
                    assertEquals(2,vm.travel.dao.observeTrips(b).first().size)
                }
            }
        } finally { vm.viewModelScope.cancel();scope.cancel();db.close();path.delete() }
    }
    @Test fun libraryBrowseAndBatchSelection()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val root=File(context.cacheDir,"library-${UUID.randomUUID()}").apply{mkdirs()}
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope){File(root,"test.preferences_pb")})
        val repo=LedgerRepository(db,mediaRoot=File(root,"attachments"))
        val vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock))
        val r=vm.travel
        try {
            ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
            for((theme,language) in testLooks(this@TravelFlowTest)){
                val b=repo.createBook("旅",Currency.JPY,theme,language)
                repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
                repo.setActivityMode(b,true)
                val a=repo.saveActivity(b,"冬の旅","2027-02-08","2027-02-15",null)
                r.commit(r.preview(b,a,TripAction.SAVE,TripSettings()))
                prefs.select(b)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                ui.runOnIdle{vm.navigate("life")}
                tap("life-library")
                ui.waitUntil(10000){ui.onAllNodesWithTag("place-create").fetchSemanticsNodes().isNotEmpty()}
                shot("$theme-$language-empty",pageOnly=true)
                val city=Cities.catalog(b)[1]
                val ja=language=="ja"
                suspend fun add(name:String,category:String)=r.savePlace(b,null,PlaceFields(name,category=category,
                    address="北海道小樽市",website="https://example.test",phone="0000000000",hours="09:00 – 18:00"),
                    Preference(),Tags(listOf(if(ja)"雨の日"else"雨天",if(ja)"写真"else"拍照"),listOf("冬")),city)
                repeat(if(theme=="magazine"&&!ja)32 else 2){add("小樽 ${it+1}",if(ja)"食事"else"餐饮")}
                val cafe=add(if(ja)"海辺の自家焙煎コーヒーと焼き菓子の専門店"else"海边手冲咖啡与烘焙点心专门店",if(ja)"喫茶店"else"咖啡")
                val place=add(if(ja)"小樽の街並み"else"小樽街景",if(ja)"写真"else"摄影")
                val source=MediaSource("sample.webp","image/webp"){context.resources.openRawResource(R.drawable.travel_magazine_city)}
                r.adopt(stageIncoming(root,repo.id(),listOf(source)),FileTarget(b,placeId=place.id))
                ui.waitUntil(10000){ui.onAllNodesWithTag("place-"+place.id).fetchSemanticsNodes().isNotEmpty()}
                shot("$theme-$language-library",pageOnly=true)
                tap("place-"+place.id)
                shot("$theme-$language-photo",pageOnly=true)
                tap("place-action-address")
                ui.waitUntil(5000){vm.notice.value?.bookId==b}
                assertEquals(NoticeTone.SUCCESS,vm.notice.value?.tone)
                shot("$theme-$language-copied")
                ui.runOnIdle{vm.notice.value?.let{vm.dismissNotice(it.id)}}
                tap("page-back")
                tap("place-"+cafe.id)
                shot("$theme-$language-icon",pageOnly=true)
                tap("page-back")
                if(theme=="magazine"&&!ja) {
                    ui.onNodeWithTag("place-grid").performScrollToIndex(30)
                    val late="place-"+r.places.library(b).first()[30].place.id
                    ui.onNodeWithTag(late).performClick()
                    tap("page-back")
                    ui.onNodeWithTag(late).assertIsDisplayed()
                    ui.onNodeWithTag("place-grid").performScrollToIndex(0)
                    tap("filter-GROUP:冬")
                }
                tap("places-multi")
                tap("place-select-"+place.id)
                tap("place-select-"+cafe.id)
                shot("$theme-$language-multi",pageOnly=true)
                if(theme=="magazine"&&!ja) {
                    tap("place-group")
                    ui.onNodeWithTag("batch-group").performTextInput("春")
                    tap("batch-confirm")
                    ui.waitUntil(10000){!vm.busy.value && ui.onAllNodesWithTag("places-multi").fetchSemanticsNodes().isNotEmpty()}
                    assertEquals(2,r.places.tags(b,"").first().count{it.label=="春"})
                    tap("places-multi")
                    tap("place-select-"+place.id)
                    tap("place-include")
                    ui.onNodeWithText("冬の旅").performClick()
                    ui.waitUntil(10000){!vm.busy.value}
                    assertEquals(place.id,r.places.favorites(b,a).first().single().placeId)
                }else tap("page-back")
                tap("page-back")
            }
        }finally{vm.viewModelScope.cancel();scope.cancel();db.close();root.deleteRecursively()}
    }
}

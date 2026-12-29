package com.yohaku.expensetracker

import android.graphics.Bitmap
import android.content.ContextWrapper
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.command.*
import kotlinx.serialization.json.*
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.*
import org.junit.*
import java.io.File

class TravelExchangeFlowTest{
    val width=if(testOption("narrow"))320 else 384
    @get:Rule(order=0) val metrics=object:org.junit.rules.ExternalResource(){
        override fun before(){TravelTestActivity.width=width}
        override fun after(){TravelTestActivity.width=null}
    }
    @get:Rule(order=1) val ui=createAndroidComposeRule<TravelTestActivity>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val context=inst.targetContext
    private fun shot(name:String){
        if(!visualEnabled())return
        ui.waitForIdle()
        inst.uiAutomation.waitForIdle(350,5000)
        val output=File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")!!,"travel-f").apply{mkdirs()}
        ui.runOnIdle{
            val windows=android.view.inspector.WindowInspector.getGlobalWindowViews().filter{it.isShown&&it.width>0}
            val configs=windows.map{it.resources.configuration}
            check(configs.isNotEmpty()&&configs.all{it.screenWidthDp==width&&it.fontScale==if(width==320)1.3f else 1f})
            File(output,"windows.txt").appendText(name+" "+configs.map{it.screenWidthDp to it.fontScale}+"\n")
        }
        val image=inst.uiAutomation.takeScreenshot()
        File(output,"$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }
    @Test fun exchange()=runBlocking<Unit>{
        val root=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope,produceFile={File(root,"test.preferences_pb")}))
        val ledger=LedgerRepository(db,mediaRoot=File(root,"attachments"))
        val desk=TripCloudTest.Desk().apply{supported=true;stop=false}
        val service=CloudRepository(object:ContextWrapper(context){override fun getFilesDir()=root},ledger,desk,desk::api,{},{},commandPreferences=prefs)
        val vm=AppViewModel(ledger,prefs,testReferenceRates(prefs,ledger.clock),cloud=service)
        fun wait(tag:String)=ui.waitUntil(15000){
            check(vm.error.value==null){vm.error.value.toString()}
            ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value
        }
        fun tap(tag:String){
            wait(tag)
            val node=ui.onNodeWithTag(tag)
            if(ui.onAllNodes(hasTestTag(tag) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty())node.performScrollTo()
            node.performClick();ui.waitForIdle()
        }
        // The action moves between the keyboard and the bottom dock. Use its enabled
        // accessibility action after the new text and day selection have both propagated.
        fun inspect(){
            val target=hasTestTag("travel-inspect") and isEnabled()
            ui.waitUntil(10000){ui.onAllNodes(target).fetchSemanticsNodes().size==1}
            ui.onNode(target).performSemanticsAction(SemanticsActions.OnClick)
            wait("travel-stage")
        }
        fun back(){ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()}
        try{
            ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
            for((theme,language) in testLooks(this@TravelExchangeFlowTest)){
                val b=ledger.createBook("旅",Currency.JPY,theme,language)
                ledger.dao.putBook(ledger.dao.book(b)!!.copy(initialized=true))
                ledger.setActivityMode(b,true)
                val a=ledger.saveActivity(b,if(language=="ja")"冬の北海道" else "北海道冬季旅行","2030-02-08","2030-02-10",null,true)
                val r=vm.travel
                require(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
                val site=r.savePlace(b,null,PlaceFields("小樽運河",latE7=431123456,lngE7=1411123456),Preference(),Tags(),addTo=a)
                val found=r.saveFound(b,FoundPlace("fixture",PlaceFields("北の市場",address="PRIVATE"),
                    PlaceExtra(credits=listOf("Fixture"))),r.state(b,a).trip)
                r.savePlace(b,null,PlaceFields("六花亭本店"),Preference(),Tags(),addTo=a)
                r.savePlace(b,null,PlaceFields("札幌駅"),Preference(),Tags(),addTo=a)
                val state=r.state(b,a)
                val node=Stop(date="2030-02-10",title="小樽運河",time="09:37",minutes=60,mode="FLEX",note="PRIVATE",place=site.id,revision=site.currentRevisionId)
                require(r.applyPlan(r.previewPlan(state,state.plan.insert(node).insert(Stop(date=node.date,title="北の市場",place=found.id,revision=found.currentRevisionId,time="16:00")))))
                val t=r.state(b,a).trip
                val req=TravelRequest(b,t,"小樽","運河","PLAN","PLAN",language,setOf(node.date),setOf(node.id))
                val upload=r.outbound(context,req,emptyList(),File(root,b).apply{mkdirs()})
                desk.remote=CloudTask(desk.remoteId,"general","uploading",0,emptyList(),emptyList(),emptyList())
                val id=service.prepareTravel(upload)
                service.transferPending(id)
                val seal=desk.remote.travelSeal!!
                val c=upload.context
                val step=CommandStep("s1","node.save",1,encoded(SuggestStop(node.title,node.date,"11:30",60,node.id)).jsonObject)
                val plan=CommandPlan("yohaku.command-plan",1,newKey(),b,c.catalogDigest,c.contextDigest,steps=listOf(step))
                desk.ready(TravelAnswer("yohaku.travel-result",1,"PLAN",c.submissionId,desk.remote.id,seal.inputRevision,seal.inputSetHash,b,
                    t.tripUuid,null,c.catalogDigest,c.contextDigest,plan.plan_id,if(language=="ja")"運河の時刻変更" else "调整运河时间",
                    emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),plan))
                service.receiveTravel(service.claim(id))
                prefs.select(b)
                ui.waitUntil(12000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                ui.runOnIdle{vm.navigate("life")}
                ui.press("activity-open-$a")
                wait("trip-checklist")
                val k="$theme-$language"
                ui.pressMenu("activity-more","trip-exchange");wait("trip-package");shot("$k-1-menu")
                tap("trip-package");wait("package-preview");wait("place-summary");shot("$k-2-package")
                tap("package-preview");wait("trip-coordinates");shot("$k-3-inspect")
                tap("trip-coordinates");wait("export-save")
                ui.onNodeWithTag("export-save").performScrollTo()
                shot("$k-i-scope")
                tap("places-fold");tap("places-risk")
                ui.onNodeWithTag("places-risk").performScrollTo()
                shot("$k-j-google")
                tap("bulk-name")
                tap("package-preview");wait("trip-coordinates")
                shot("$k-k-exclude")
                back();tap("product-group");wait("product-preview");shot("$k-4-select")
                tap("product-preview");wait("product-release");shot("$k-5-proof")
                tap("product-next");shot("$k-h-default")
                tap("product-release");wait("export-save");shot("$k-6-save")
                ui.onAllNodesWithTag("sheet-close").onLast().performClick();ui.waitForIdle()
                back()
                ui.onNodeWithText("PDF").performScrollTo().performClick()
                ui.onNodeWithText(if(language=="ja")"閲覧用ページ" else "只读网页").performScrollTo().performClick()
                tap("product-preview");wait("product-release");shot("$k-d-html")
                back();back();tap("activity-discard")
                tap("exchange-cloud");wait("travel-new-task");shot("$k-7-cloud")
                tap("travel-new-task");wait("travel-inspect");shot("$k-8-request")
                tap("travel-day-2030-02-10")
                val requestText=if(language=="ja")"札幌駅から六花亭本店へ" else "从札幌駅到六花亭本店"
                ui.onNodeWithTag("travel-request").performScrollTo().performTextReplacement(requestText)
                inspect()
                tap("mentions-back")
                wait("travel-request")
                ui.onNodeWithTag("travel-request").assertTextContains(requestText)
                inspect()
                tap("travel-send-confirm")
                ui.onNodeWithTag("travel-send").assertIsNotEnabled()
                tap("mention-0")
                ui.onNodeWithTag("travel-send").assertIsNotEnabled()
                shot("$k-l-mention")
                tap("mention-1")
                ui.onNodeWithTag("travel-send").assertIsEnabled()
                shot("$k-9-send")
                tap("travel-stage");wait("travel-result-r1")
                tap("travel-result-r1");wait("travel-review");shot("$k-a-claim")
                tap("travel-edit-s1");shot("$k-b-edit");back()
                tap("travel-review");wait("trip-import-apply");shot("$k-c-apply")
                back();back();back();back()
                val packageFile=File(root,"$k.yohaku-trip")
                r.writeTrip(t,TripScope(),packageFile)
                val picture=File(root,"$k.png")
                val tile=Bitmap.createBitmap(170,86,Bitmap.Config.ARGB_8888)
                tile.eraseColor(android.graphics.Color.rgb(96,168,126))
                android.graphics.Canvas(tile).drawRect(80f,0f,170f,86f,android.graphics.Paint().apply{color=android.graphics.Color.DKGRAY})
                picture.outputStream().use{tile.compress(Bitmap.CompressFormat.PNG,100,it)}
                tile.recycle()
                vm.inbox.stage(context,null,FileTarget(b,a,tripUuid=t.tripUuid)){
                    listOf(MediaSource("旅.yohaku-trip",TripArchive.MIME){packageFile.inputStream()},MediaSource("バス.png","image/png"){picture.inputStream()})
                }
                wait("trip-import-review");shot("$k-e-inbox")
                tap("trip-import-review");wait("trip-import-accept");shot("$k-f-restore")
                tap("trip-import-accept");tap("trip-import-apply");tap("trip-import-done")
                wait("travel-extract")
                tap("travel-extract");tap("travel-crop-0");wait("crop-preview");shot("$k-g-crop")
                tap("crop-done")
                tap("travel-day-2030-02-10")
                ui.onNodeWithTag("travel-request").performScrollTo().performTextReplacement("バス")
                inspect()
                tap("travel-stage")
                ui.waitUntil(10000){vm.inbox.pending.value.isEmpty()}

            }
        }finally{vm.viewModelScope.cancel();scope.cancel();db.close();root.deleteRecursively()}
    }
}

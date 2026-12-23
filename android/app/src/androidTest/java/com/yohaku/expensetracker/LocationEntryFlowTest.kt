package com.yohaku.expensetracker

import com.yohaku.expensetracker.ui.haptics.Haptic
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.merchant.MerchantOperationType
import com.yohaku.expensetracker.platform.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LocationEntryFlowTest {
    @get:Rule val ui=createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private class ControlledLocation:CurrentLocationSource {
        val requests=Channel<CompletableDeferred<LocationFix>>(Channel.UNLIMITED)
        override suspend fun currentFix():LocationFix {
            val fix=CompletableDeferred<LocationFix>();requests.send(fix)
            try{return fix.await()}finally{if(!fix.isCompleted)fix.cancel()}
        }
    }
    private fun nextRequest(source:ControlledLocation):CompletableDeferred<LocationFix> {
        var pending:CompletableDeferred<LocationFix>?=null
        ui.waitUntil(10000){pending=source.requests.tryReceive().getOrNull();pending!=null}
        return pending!!
    }
    /** Working and failed positions are read from the mark beside the merchant field. */
    private fun waitLocate(label:String)=ui.waitUntil(10000){ui.onAllNodes(hasTestTag("entry-locate") and hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty()}
    private fun waitWithoutCandidates(vm:AppViewModel) {
        ui.waitUntil(10000){vm.entry.value?.capturedPlace?.latitude==0.0}
        ui.onAllNodes(SemanticsMatcher("located merchant"){it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag){null}?.startsWith("located-merchant-")==true}).assertCountEquals(0)
    }
    private fun visible(tag:String):SemanticsNodeInteraction {
        val node=ui.onNodeWithTag(tag).performScrollTo();ui.waitForIdle()
        val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        val top=node.getUnclippedBoundsInRoot().top.value
        val header=ui.onNodeWithTag("sheet-header").getUnclippedBoundsInRoot().bottom.value
        if(top<header+8)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-(header+8-top)*density)}
        ui.waitForIdle();return node
    }
    private fun shot(name:String) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.waitForIdle(350,5000)
        val dir=File(instrumentation.targetContext.getExternalFilesDir(null),"phase-e-location-entry").apply{mkdirs()}
        val image=instrumentation.uiAutomation.takeScreenshot()
        File(dir,"$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    @Test fun uniqueLocationFillsAllAppearancesButManualChangesAndOldEntriesWin()=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as YohakuApplication
        // The merchant page checks the real runtime permission before asking the injected source; do not rely on earlier tests granting it.
        listOf(android.Manifest.permission.ACCESS_FINE_LOCATION,android.Manifest.permission.ACCESS_COARSE_LOCATION).forEach{InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName,it)}
        val db=Room.inMemoryDatabaseBuilder(app,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(app.cacheDir,"location-ui-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(app,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val recorder=RecordingHapticOutput()
        val repo=LedgerRepository(db);val source=ControlledLocation();val vm=AppViewModel(repo,prefs, testReferenceRates(prefs,repo.clock),locationSource=source)
        try {
            val b=repo.createBook("位置 / 場所",Currency.JPY)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            val a=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val c=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
            val merchant=repo.saveMerchant(b,"喫茶 原名")
            repo.saveMerchantLocation(b,merchant,"店頭",35.0,139.0)
            prefs.select(b);prefs.setForegroundLocation(b,true)
            ui.setContent{NativeApp(vm,haptics=recorder)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            fun draft()=EntryDraft(categoryId=c,accountId=a,amount="500",merchant="")
            for((theme,language) in testLooks(this@LocationEntryFlowTest)) {
                repo.updateAppearance(b,theme,language)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.let{it.theme==theme&&it.language==language}==true}
                ui.runOnIdle{vm.changeEntry(b,draft());vm.navigate("entry")}
                val request=nextRequest(source)
                waitLocate(if(language=="ja")"現在地を取得中"else"正在定位")
                visible("entry-locate");shot("$theme-$language-locating")
                request.complete(LocationFix(35.0,139.0,10.0))
                ui.waitUntil(10000){vm.entry.value?.merchantId==merchant}
                assertEquals("喫茶 原名",vm.entry.value!!.merchant)
                assertFalse(vm.entry.value!!.merchantManuallyEdited)
                visible("entry-locate")
                shot("$theme-$language")
                val today=java.time.LocalDate.now(repo.clock).toString();val yesterday=java.time.LocalDate.now(repo.clock).minusDays(1).toString()
                ui.runOnIdle{vm.changeEntry(b,vm.entry.value!!.copy(date=yesterday))}
                ui.onNodeWithTag("entry-location").assertDoesNotExist()
                assertNull(vm.entry.value!!.merchantId);assertEquals("",vm.entry.value!!.merchant);assertTrue(source.requests.tryReceive().isFailure)
                val candidates=(vm.state.value as AppState.Ready).snapshot!!.merchantCandidates(35.0,139.0,10.0)
                ui.runOnIdle{vm.offerLocatedMerchant(b,vm.entry.value!!.mediaSession,candidates)};assertNull(vm.entry.value!!.merchantId)
                shot("$theme-$language-historical")
                ui.runOnIdle{vm.changeEntry(b,vm.entry.value!!.copy(date=today))}
                nextRequest(source).complete(LocationFix(35.0,139.0,10.0));ui.waitUntil(10000){vm.entry.value?.merchantId==merchant}
                ui.runOnIdle{vm.changeEntry(b,vm.entry.value!!.copy(merchantManuallyEdited=true,date=yesterday))};assertEquals(merchant,vm.entry.value!!.merchantId)
                recorder.clear()
                ui.runOnIdle{vm.changeEntry(b,draft())}
                nextRequest(source).completeExceptionally(LocationException(LocationFailure.PERMISSION))
                waitLocate(if(language=="ja")"位置を取得できません。理由を見る"else"定位失败，查看原因")
                ui.waitForIdle();assertTrue(recorder.calls.isEmpty())
                visible("entry-locate").performClick()
                visible("foreground-location-status").assertTextContains(if(language=="ja")"許可されていません"else"未授权",substring=true);shot("$theme-$language-denied")
                visible("location-retry").performClick();recorder.clear()
                nextRequest(source).completeExceptionally(LocationException(LocationFailure.TIMEOUT))
                ui.waitUntil(10000){recorder.calls.isNotEmpty()}
                assertEquals(listOf(Triple(theme,Haptic.Error,1f)),recorder.calls.toList())
                ui.runOnIdle{vm.changeEntry(b,draft())}
                nextRequest(source).complete(LocationFix(0.0,0.0,10.0))
                waitWithoutCandidates(vm)
                visible("entry-locate");shot("$theme-$language-none")
                ui.runOnIdle{vm.navigate("merchants")}
                ui.onNodeWithTag("merchant-locate").performScrollTo().performClick()
                nextRequest(source).complete(LocationFix(35.0,139.0,10.0))
                ui.waitUntil(10000){ui.onAllNodesWithTag("nearby-merchant-$merchant").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("merchant-location-panel").performScrollTo();shot("$theme-$language-merchant")
            }
            ui.runOnIdle{vm.changeEntry(b,draft());vm.navigate("entry")}
            val pending=nextRequest(source)
            val field="field-お店"
            visible(field).performTextReplacement("手入力の原名")
            pending.complete(LocationFix(35.0,139.0,10.0))
            ui.waitUntil(10000){ui.onAllNodesWithTag("located-merchant-$merchant").fetchSemanticsNodes().isNotEmpty()}
            assertEquals("手入力の原名",vm.entry.value!!.merchant)
            assertTrue(vm.entry.value!!.merchantManuallyEdited)
            visible(field).performTextClearance()
            val snapshot=repo.snapshot(repo.dao.book(b)!!).first()
            ui.runOnIdle{vm.offerLocatedMerchant(b,vm.entry.value!!.mediaSession,snapshot.merchantCandidates(35.0,139.0,10.0))}
            assertEquals("",vm.entry.value!!.merchant)
            val neighbor=repo.saveMerchant(b,"隣のお店")
            repo.saveMerchantLocation(b,neighbor,"隣",35.0003,139.0)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.merchants?.size==2}
            ui.runOnIdle{vm.changeEntry(b,draft())}
            nextRequest(source).complete(LocationFix(35.0,139.0,10.0))
            ui.waitUntil(10000){ui.onAllNodesWithTag("located-merchant-$neighbor").fetchSemanticsNodes().isNotEmpty()}
            assertEquals("",vm.entry.value!!.merchant)
            visible("located-merchant-$neighbor").performClick()
            assertEquals(neighbor,vm.entry.value!!.merchantId)
            assertTrue(vm.entry.value!!.merchantManuallyEdited)
            ui.runOnIdle{vm.changeEntry(b,draft())}
            nextRequest(source).complete(LocationFix(35.0,139.0,200.0))
            ui.waitUntil(10000){ui.onAllNodesWithTag("located-merchant-$neighbor").fetchSemanticsNodes().isNotEmpty()}
            assertEquals("",vm.entry.value!!.merchant)
            ui.runOnIdle{vm.changeEntry(b,draft())}
            nextRequest(source).complete(LocationFix(0.0,0.0,10.0))
            waitWithoutCandidates(vm)
            assertEquals("",vm.entry.value!!.merchant)
            ui.runOnIdle{vm.changeEntry(b,draft())}
            nextRequest(source).completeExceptionally(LocationException(LocationFailure.TIMEOUT))
            waitLocate("位置を取得できません。理由を見る");visible("entry-locate").performClick()
            visible("foreground-location-status").assertTextContains("タイムアウト",substring=true)
            assertEquals("",vm.entry.value!!.merchant)
            ui.runOnIdle{vm.changeEntry(b,draft())}
            val background=nextRequest(source)
            ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            ui.waitUntil(10000){background.isCancelled}
            ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            nextRequest(source).complete(LocationFix(0.0,0.0,10.0))
            waitWithoutCandidates(vm)
            ui.runOnIdle{vm.changeEntry(b,draft())}
            val abandoned=nextRequest(source)
            ui.runOnIdle{vm.navigate("home")}
            ui.waitUntil(10000){abandoned.isCancelled}
            val existing=repo.saveEntry(b,draft().copy(merchant="過去の原名"))
            // Use the actual persisted snapshot for editing rather than synthetic UI facts.
            val saved=repo.snapshot(repo.dao.book(b)!!).first()
            ui.runOnIdle{vm.editEntry(saved,saved.events.first{it.id==existing})}
            ui.runOnIdle{vm.offerLocatedMerchant(b,vm.entry.value!!.mediaSession,saved.merchantCandidates(35.0,139.0,10.0))}
            assertEquals(existing,vm.entry.value!!.id)
            assertEquals("過去の原名",vm.entry.value!!.merchant)
            assertEquals("過去の原名",repo.dao.event(b,existing)!!.merchant)
        }finally {vm.viewModelScope.cancel();scope.cancel();db.close();path.delete()}
    }
    @Test fun unmatchedLocationCanBeNamedAndSavedToAnExistingMerchant()=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as YohakuApplication
        val db=Room.inMemoryDatabaseBuilder(app,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(app.cacheDir,"entry-place-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(app,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val repo=LedgerRepository(db);val source=ControlledLocation()
        val vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock),locationSource=source)
        try {
            val book=repo.createBook("位置",Currency.JPY)
            repo.dao.putBook(repo.dao.book(book)!!.copy(initialized=true))
            val account=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val category=repo.saveCategory(book,"食事",EntryKind.EXPENSE,null)
            val merchant=repo.saveMerchant(book,"喫茶")
            prefs.select(book);prefs.setForegroundLocation(book,true)
            ui.setContent{NativeApp(vm)}
            for((i,look) in testLooks(this@LocationEntryFlowTest).withIndex()) {
                val (theme,language)=look
                repo.updateAppearance(book,theme,language)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.let{it.id==book&&it.theme==theme&&it.language==language}==true}
                ui.runOnIdle {
                    vm.changeEntry(book,EntryDraft(categoryId=category,accountId=account,amount="500"))
                    vm.navigate("entry")
                }
                val latitude=35.0+i*0.01
                nextRequest(source).complete(LocationFix(latitude,139.0,8.0))
                ui.waitUntil(10000){vm.entry.value?.capturedPlace!=null}
                ui.onNodeWithTag("entry-save-place").assertDoesNotExist()
                visible("entry-merchant-list").performClick()
                ui.onNodeWithTag("merchant-choice-$merchant").performScrollTo().performClick()
                visible("entry-save-place").assertIsOff().performClick()
                visible("entry-place-name").performTextInput("駅前店")
                if(visualEnabled()) {
                    androidx.test.espresso.Espresso.closeSoftKeyboard()
                    ui.settleKeyboard()
                    visible("entry-location")
                    shot("$theme-$language-entry-save-place")
                }
                ui.entryAction("entry-save-button").performClick()
                ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
                val saved=repo.snapshot(repo.dao.book(book)!!).first()
                val place=saved.merchantLocations.single{it.latitude==latitude}
                assertEquals(MerchantLocationEntity(book,place.id,merchant,"駅前店",latitude,139.0,100),place)
                assertEquals(i+1,saved.eventMerchants.count{it.merchantId==merchant})
                assertTrue(saved.eventPlaces.isEmpty())
            }
        }finally{vm.viewModelScope.cancel();scope.cancel();db.close();path.delete()}
    }
    @Test fun newMerchantKeepsCapturedLocationUntilSavedFromOriginalName()=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as YohakuApplication
        val db=Room.inMemoryDatabaseBuilder(app,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(app.cacheDir,"recorded-place-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(app,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val repo=LedgerRepository(db);val source=ControlledLocation()
        val vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock),locationSource=source)
        try {
            val b=repo.createBook("位置",Currency.JPY,language="zh")
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            val a=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val c=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
            prefs.select(b);prefs.setForegroundLocation(b,true)
            ui.setContent{NativeApp(vm)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle {
                vm.startEntry((vm.state.value as AppState.Ready).snapshot!!)
                vm.changeEntry(b,vm.entry.value!!.copy(categoryId=c));vm.navigate("entry")
            }
            nextRequest(source).complete(LocationFix(35.0,139.0,8.0))
            ui.waitUntil(10000){vm.entry.value?.capturedPlace!=null}
            assertFalse(vm.entryHasManualInput())
            ui.runOnIdle {
                vm.changeEntry(b,vm.entry.value!!.copy(accountId=a,amount="500",merchant="新店",merchantManuallyEdited=true))
                vm.saveEntry(b)
            }
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val saved=repo.snapshot(repo.dao.book(b)!!).first()
            assertTrue(saved.merchants.isEmpty());assertEquals(35.0,saved.eventPlaces.single().latitude,0.0)
            ui.runOnIdle{vm.navigate("merchants")}
            ui.onNode(hasText("新店") and hasClickAction()).performScrollTo().performClick()
            ui.onNodeWithTag("merchant-original-group").assertTextContains("新店",substring=true)
            visible("merchant-save").performClick()
            ui.onNodeWithTag("recorded-place-0").assertExists()
            ui.onNodeWithText("记了 1 次；关闭保留即放弃这些临时位置。").assertExists()
            ui.onNodeWithTag("recorded-place-0").performScrollTo();shot("recorded-place")
            visible("merchant-adoption-confirm").performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.merchants?.size==1&&!vm.busy.value}
            val result=repo.snapshot(repo.dao.book(b)!!).first()
            assertTrue(result.eventPlaces.isEmpty())
            assertEquals(35.0,result.merchantLocations.single().latitude!!,0.0)
            assertEquals(139.0,result.merchantLocations.single().longitude!!,0.0)
            assertEquals(100,result.merchantLocations.single().radiusMeters)
            // Invalid location input must leave both merchant data and pending captures untouched.
            val second=repo.saveEntry(b,EntryDraft(accountId=a,categoryId=c,amount="100",merchant="別店",capturedPlace=CapturedPlace(36.0,140.0,5.0)))
            try {
                repo.commitMerchantOperation(repo.previewMerchantOperation(b,MerchantOperationInput(MerchantOperationType.CREATE,name="別店",places=listOf(MerchantPlaceDecision(setOf(second),MerchantPlaceInput("",36.0,140.0))))))
                fail("Expected invalid place name")
            }catch(expected:IllegalArgumentException) { }
            val rolledBack=repo.snapshot(repo.dao.book(b)!!).first()
            assertFalse(rolledBack.merchants.any{it.name=="別店"})
            assertEquals(second,rolledBack.eventPlaces.single().eventId)
            repo.saveMerchant(b,"別店")
            // No explicit keep/discard decision was supplied, so the linked capture stays visible.
            val pending=repo.snapshot(repo.dao.book(b)!!).first()
            assertEquals(second,pending.eventPlaces.single().eventId)
            assertEquals(1,pending.recordedPlaces("別店").size)
        }finally{vm.viewModelScope.cancel();scope.cancel();db.close();path.delete()}
    }

    @Test fun userEnablesPermissionAndAndroidGpsFillsThenSavesTheOriginalName()=runBlocking {
        org.junit.Assume.assumeTrue("Requires system=true", testOption("system"))
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val app=instrumentation.targetContext.applicationContext as YohakuApplication
        val db=Room.inMemoryDatabaseBuilder(app,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(app.cacheDir,"location-real-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(app,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val repo=LedgerRepository(db)
        val vm=AppViewModel(repo,prefs, testReferenceRates(prefs,repo.clock),locationSource=ForegroundLocation(app))
        val automation=instrumentation.uiAutomation
        val info=automation.serviceInfo;val originalFlags=info.flags
        try {
            assertEquals(android.content.pm.PackageManager.PERMISSION_DENIED,app.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION))
            val book=repo.createBook("位置の確認",Currency.JPY,theme="objects",language="ja")
            repo.dao.putBook(repo.dao.book(book)!!.copy(initialized=true))
            val account=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val category=repo.saveCategory(book,"食事",EntryKind.EXPENSE,null)
            val merchant=repo.saveMerchant(book,"喫茶 原名")
            repo.saveMerchantLocation(book,merchant,"店頭",35.0,139.0)
            prefs.select(book)
            ui.setContent{NativeApp(vm)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.changeEntry(book,EntryDraft(accountId=account,categoryId=category,amount="500"));vm.navigate("entry")}
            visible("entry-enable-location").performClick()
            info.flags=originalFlags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            automation.serviceInfo=info
            withTimeout(10000) {
                while(true) {
                    val allow=automation.rootInActiveWindow?.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/permission_allow_foreground_only_button")?.firstOrNull()
                    if(allow!=null){assertTrue(allow.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));break}
                    delay(100)
                }
            }
            ui.waitUntil(25000){vm.entry.value?.merchantId==merchant}
            assertEquals("喫茶 原名",vm.entry.value!!.merchant)
            assertTrue(book in prefs.foregroundLocationBooks.first())
            assertTrue(repo.snapshot(repo.dao.book(book)!!).first().events.isEmpty())
            ui.runOnIdle{vm.saveEntry(book)}
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val saved=repo.snapshot(repo.dao.book(book)!!).first()
            assertEquals("喫茶 原名",saved.events.single().merchant)
            assertEquals(merchant,saved.eventMerchants.single().merchantId)
            assertEquals(9500L,saved.balance(saved.accounts.single()))
            ui.runOnIdle{vm.navigate("merchants")}
            ui.onNodeWithTag("merchant-card-$merchant").performScrollTo().performClick()
            ui.onNodeWithTag("merchant-open-$merchant").performScrollTo().performClick()
            ui.onNode(hasText("＋ 場所を追加") and hasClickAction()).performScrollTo().performClick()
            visible("field-場所の名前").performTextReplacement("GPS保存場所")
            visible("place-picker-locate").performClick()
            ui.waitUntil(25000){
                ui.onAllNodesWithTag("place-picker-center").fetchSemanticsNodes().firstOrNull()
                    ?.config?.getOrElse(PlacePickerCoordinates){0.0 to 0.0}?.let{kotlin.math.abs(it.first-35.0)<0.001}==true
            }
            ui.onNodeWithTag("field-選択範囲・メートル").assertTextEquals("100")
            visible("merchant-location-save").performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.merchantLocations?.size==2&&!vm.busy.value}
            val place=repo.snapshot(repo.dao.book(book)!!).first().merchantLocations.first{it.name=="GPS保存場所"}
            assertEquals(35.0,place.latitude!!,0.001);assertEquals(139.0,place.longitude!!,0.001)
            assertEquals(100,place.radiusMeters)
        }finally {
            info.flags=originalFlags;automation.serviceInfo=info
            vm.viewModelScope.cancel();scope.cancel();db.close();path.delete()
        }
    }


    @Test fun disabledUniqueMerchantResolvesBeforeSavingTemporaryLocation()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,YohakuDatabase::class.java).build()
        try {
            val repo=LedgerRepository(db)
            val book=repo.createBook("Location resolution",Currency.JPY)
            val account=repo.saveAccount(book,"Cash",AccountType.CASH,Currency.JPY,Money(Currency.JPY,1000),"2026-01-01")
            val category=repo.saveCategory(book,"Food",EntryKind.EXPENSE,null)
            val shop=repo.saveMerchant(book,"Ｃａｆｅ",active=false)
            repo.saveMerchantLocation(book,shop,"Entrance",35.0,139.0)
            val draft=EntryDraft(accountId=account,categoryId=category,amount="100",date=java.time.LocalDate.now(repo.clock).toString(),merchant=" cafe ",capturedPlace=CapturedPlace(35.0,139.0,5.0))
            val review=repo.previewEntry(book,draft)
            assertEquals(shop,review.change.merchantId);assertNull(review.change.eventPlace)
            val event=repo.commitEntryReview(book,review)!!
            val unknown=repo.saveEntry(book,draft.copy(merchant="New place"))
            val s=repo.snapshot(repo.dao.book(book)!!).first()
            assertEquals("Ｃａｆｅ",s.events.single{it.id==event}.merchant)
            assertEquals(shop,s.eventMerchants.single{it.eventId==event}.merchantId)
            assertEquals(listOf(unknown),s.eventPlaces.map{it.eventId})
            assertTrue(s.merchantCandidates(35.0,139.0).isEmpty())
        }finally{db.close()}
    }
}

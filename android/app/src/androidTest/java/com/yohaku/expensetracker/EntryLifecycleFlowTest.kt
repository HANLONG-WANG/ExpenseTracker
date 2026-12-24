package com.yohaku.expensetracker

import com.yohaku.expensetracker.ui.haptics.*
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class EntryLifecycleFlowTest {
    @get:Rule val ui=createComposeRule()
    private fun tap(tag:String) {
        ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
        val node=ui.onNodeWithTag(tag).performScrollTo();ui.waitForIdle()
        if(ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().isNotEmpty()) {
            val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            val top=node.getUnclippedBoundsInRoot().top.value
            val header=ui.onNodeWithTag("sheet-header").getUnclippedBoundsInRoot().bottom.value
            if(top<header+8)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-(header+8-top)*density)}
        }
        ui.waitForIdle();node.performClick();ui.waitForIdle()
    }
    private fun shot(name:String) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.waitForIdle(350,5000)
        val context=instrumentation.targetContext
        val file=File(context.getExternalFilesDir(null),"phase-e-entry-lifecycle/$name.png");file.parentFile!!.mkdirs();writeManagementVisualBounds(ui,file)
        val image=instrumentation.uiAutomation.takeScreenshot()
        file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }
    @Test fun groupedTrashRestorePermanentPurgeAndEmptyAcrossAppearances()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(context.cacheDir,"entry-ui-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val repo=LedgerRepository(db,java.time.Clock.fixed(java.time.Instant.parse("2026-10-16T00:00:00Z"),java.time.ZoneOffset.UTC));val vm=AppViewModel(repo,prefs, testReferenceRates(prefs,repo.clock))
        fun current()=(vm.state.value as? AppState.Ready)?.snapshot
        val haptics=RecordingHapticOutput()
        try {
            ui.setContent{NativeApp(vm,haptics=haptics)}
            for((theme,language) in testLooks(this@EntryLifecycleFlowTest)) {
                val b=repo.createBook("生活 / 暮らし",Currency.JPY,theme,language,budgetMinor=10000)
                repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val cash=repo.saveAccount(b,"現金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                val c=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
                val event=repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=c,amount="1000",date="2026-10-14",merchant="喫茶 原名"))
                repo.saveRefund(b,RefundInput(event,Money(Currency.JPY,200),bank,Money(Currency.JPY,200),Money(Currency.JPY,200),"2026-10-15",true))
                val transfer=repo.saveMovement(b,EntryKind.TRANSFER,bank,cash,Money(Currency.JPY,500),Money(Currency.JPY,500),"2026-10-16")
                prefs.select(b);ui.waitUntil(10000){current()?.book?.id==b}
                ui.runOnIdle{vm.navigate("home")}
                ui.revealOnPage("event-$event");tap("event-$event")
                ui.onNodeWithTag("record-cover").assertIsDisplayed()
                assertEquals("detail",vm.route.value)
                ui.onNodeWithText("×").performClick()
                ui.waitUntil(10000){vm.route.value=="home"}
                ui.onAllNodesWithTag("record-cover").assertCountEquals(0)
                assertEquals(8700L,current()!!.balance(current()!!.accounts.first{it.id==bank}))
                ui.runOnIdle{vm.navigate("home")}
                ui.runOnIdle{haptics.clear()}
                ui.revealOnPage("event-$event");tap("event-$event");tap("record-trash-preview")
                ui.waitUntil(10000){ui.onAllNodesWithTag("confirm-entry-lifecycle").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("impact-budget").performScrollTo().onChildren().onLast().assertTextEquals("¥9,200 → ¥10,000")
                ui.runOnIdle{assertTrue(haptics.calls.isEmpty())}
                shot("$theme-$language-trash");tap("confirm-entry-lifecycle")
                ui.waitUntil(10000){current()?.visibleEvents?.size==1&&!vm.busy.value}
                ui.runOnIdle{assertEquals(listOf(Haptic.Removed),haptics.calls.map{it.second});haptics.clear()}
                assertEquals(9500L,current()!!.balance(current()!!.accounts.first{it.id==bank}))
                assertEquals("ledger",vm.route.value);ui.runOnIdle{vm.back()};assertEquals("home",vm.route.value);ui.onNodeWithTag("record-cover").assertDoesNotExist()
                ui.runOnIdle{vm.navigate("trash")}
                tap("trash-$event");tap("restore-$event")
                ui.onNodeWithTag("impact-balance-$bank").performScrollTo().onChildren().onLast().assertTextEquals("¥9,500 → ¥8,700")
                ui.onNodeWithTag("impact-budget").performScrollTo().onChildren().onLast().assertTextEquals("¥10,000 → ¥9,200")
                shot("$theme-$language-restore");tap("confirm-entry-lifecycle")
                ui.waitUntil(10000){current()?.visibleEvents?.size==3&&!vm.busy.value}
                ui.runOnIdle{assertEquals(listOf(Haptic.Restored),haptics.calls.map{it.second})}
                val restored=current()!!
                assertEquals(1,restored.visibleEvents.first{it.id==event}.revision)
                assertEquals(8700L,restored.balance(restored.accounts.first{it.id==bank}))
                assertNull(restored.removalImpact(event).remainingBudget(java.time.YearMonth.now(repo.clock).minusMonths(1).toString(),10000))
                assertNull(restored.removalImpact(event).remainingBudget(java.time.YearMonth.now(repo.clock).toString(),null))
                ui.runOnIdle{vm.navigate("ledger")}
                ui.revealOnPage("event-$transfer");tap("event-$transfer");tap("record-trash-preview");tap("confirm-entry-lifecycle")
                ui.waitUntil(10000){current()?.visibleEvents?.size==2&&!vm.busy.value}
                ui.revealOnPage("event-$event");tap("event-$event");tap("record-trash-preview");tap("confirm-entry-lifecycle")
                ui.waitUntil(10000){current()?.visibleEvents?.isEmpty()==true&&!vm.busy.value}
                ui.runOnIdle{vm.navigate("trash")}
                tap("trash-$event");tap("purge-$event");shot("$theme-$language-purge");tap("confirm-entry-lifecycle")
                ui.waitUntil(10000){current()?.events?.size==1&&!vm.busy.value}
                tap("empty-entry-trash");tap("confirm-entry-lifecycle")
                ui.waitUntil(10000){current()?.events?.isEmpty()==true&&!vm.busy.value}
                // Unrelated records undone together, as with an import: the row names them all and says how many.
                val batch=listOf("Sakura" to "500","Coffee" to "320").map{(name,amount)->repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=c,amount=amount,date="2026-10-15",merchant=name))}
                db.withTransaction{repo.trashEntrySet(b,batch.map{repo.dao.event(b,it)!!})}
                ui.waitUntil(10000){current()?.events?.size==2&&ui.onAllNodesWithText("Sakura",substring=true).fetchSemanticsNodes().isNotEmpty()}
                val lead=current()!!.trashGroups().single().lead.id
                ui.onNodeWithTag("trash-$lead").assert(hasText("Sakura",substring=true) and hasText("Coffee",substring=true))
                    .assert(hasText(if(language=="ja")"全 2 件" else "共 2 条",substring=true)).assert(hasText("¥820"))
                shot("$theme-$language-batch-row");tap("trash-$lead")
                ui.onNodeWithTag("lifecycle-events").assertExists();shot("$theme-$language-batch-detail")
                tap("restore-$lead");tap("confirm-entry-lifecycle")
                ui.waitUntil(10000){current()?.visibleEvents?.map{it.id}?.toSet()==batch.toSet()&&!vm.busy.value}
                db.withTransaction{repo.trashEntrySet(b,batch.map{repo.dao.event(b,it)!!})}
                ui.waitUntil(10000){current()?.visibleEvents?.isEmpty()==true}
                tap("empty-entry-trash");tap("confirm-entry-lifecycle")
                ui.waitUntil(10000){current()?.events?.isEmpty()==true&&!vm.busy.value}
                assertEquals(10000L,current()!!.balance(current()!!.accounts.first{it.id==bank}));assertTrue(current()!!.storedPostings.isEmpty());assertNull(vm.error.value)
            }
        }finally{vm.viewModelScope.cancel();scope.cancel();db.close();path.delete()}
    }
}

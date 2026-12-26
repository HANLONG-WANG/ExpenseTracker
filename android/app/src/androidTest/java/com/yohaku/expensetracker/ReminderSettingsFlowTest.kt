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
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.platform.ReminderCoordinator
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReminderSettingsFlowTest {
    @get:Rule val ui=createComposeRule()
    private val haptics=RecordingHapticOutput()
    @Test fun sixAppearancesStoreEveryChangeAtOnce()=runBlocking {
        val args=InstrumentationRegistry.getArguments()
        Assume.assumeFalse("The permission was revoked for another test",args.getString("notificationPermission")=="true"||args.getString("reminderStates")=="denied")
        val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as YohakuApplication
        // Switching a reminder on asks for the permission; the system dialog has its own test below.
        if(android.os.Build.VERSION.SDK_INT>=33)InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName,android.Manifest.permission.POST_NOTIFICATIONS)
        val db=Room.inMemoryDatabaseBuilder(app,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(app.cacheDir,"reminder-ui-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(app,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val repo=LedgerRepository(db)
        val vm=AppViewModel(repo,prefs, testReferenceRates(prefs,repo.clock),reminders=ReminderCoordinator(app,repo,prefs))
        try {
            val book=repo.createBook("通知 / お知らせ",Currency.JPY)
            repo.dao.putBook(repo.dao.book(book)!!.copy(initialized=true))
            prefs.select(book)
            ui.setContent{NativeApp(vm,haptics=haptics)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("settings")}
            ui.waitUntil(10000){ui.onAllNodes(hasTestTag("settings-reminders") and hasText("仅月度评语",substring=true)).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("settings-reminders").performScrollTo().performClick()
            fun saved()=runBlocking{prefs.reminderSettings.first()[book]}
            fun shot(name:String) {
                if(!visualEnabled())return
                ui.waitForIdle();InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(350,5000)
                val dir=File(app.getExternalFilesDir(null),"phase-e-notification-settings").apply{mkdirs()}
                File(dir,"$name.png").outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
            }
            // Every change is stored at once; days stay disabled until the main switch is on.
            var review=true
            for((index,look) in testLooks(this@ReminderSettingsFlowTest).withIndex()) {
                val (theme,language)=look
                repo.updateAppearance(book,theme,language)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.let{it.theme==theme&&it.language==language}==true}
                ui.onNodeWithTag("reminder-monthly-review").performScrollTo().performClick();review=!review
                ui.waitUntil(10000){!vm.busy.value&&saved()?.monthlyReview==review}
                ui.onNodeWithTag("select-trigger-分").performScrollTo().performClick()
                ui.onNodeWithTag("select-option-分-1").performScrollTo();shot("$theme-$language-minutes")
                ui.onNodeWithTag("select-option-分-${index+1}").performScrollTo().performClick()
                ui.waitUntil(10000){!vm.busy.value&&saved()?.time?.endsWith(":"+(index+1).toString().padStart(2,'0'))==true}
                assertFalse(saved()!!.enabled)
                ui.onNodeWithTag("page-title").performScrollTo();shot("$theme-$language")
                ui.onNodeWithTag("reminder-time").performScrollTo();shot("$theme-$language-form")
            }
            prefs.saveReminderSettings(book,saved()!!.copy(enabled=true,recurringDays=listOf(1)))
            ui.waitUntil(10000){ui.onAllNodesWithTag("reminder-day-recurring-3").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("reminder-day-recurring-3").performScrollTo().performClick()
            ui.waitUntil(10000){!vm.busy.value&&saved()!!.recurringDays==listOf(3,1)}
            ui.onNodeWithTag("reminder-day-recurring-1").performScrollTo().performClick()
            ui.waitUntil(10000){!vm.busy.value&&saved()!!.recurringDays==listOf(3)}
            // The last day cannot be taken away; switching the reminder off does that.
            ui.onNodeWithTag("reminder-day-recurring-3").performScrollTo().assertIsNotEnabled()
            // Keep both picks in each group on the same visible snapshot, even on fast devices.
            val release=CompletableDeferred<Unit>()
            ui.runOnIdle{vm.execute{release.await()}}
            val hour=if(repo.dao.book(book)!!.language=="ja")"時"else"时"
            for(tag in listOf("reminder-day-repayment-0","reminder-day-repayment-3","select-trigger-$hour","select-option-$hour-2","select-trigger-分","select-option-分-3"))
                ui.onNodeWithTag(tag).performScrollTo().performClick()
            release.complete(Unit)
            ui.waitUntil(10000){!vm.busy.value&&saved()?.time=="02:03"}
            assertEquals(listOf(7,3,1,0),saved()!!.repaymentDays)
            val other=repo.createBook("跳转目标",Currency.JPY)
            repo.dao.putBook(repo.dao.book(other)!!.copy(initialized=true))
            val target=com.yohaku.expensetracker.domain.reminders.ReminderItem(other,"occurrence:test","RECURRING","2026-10-17","JPY",1200,"Rent")
            vm.openReminderBook(other,repo.json.encodeToString(com.yohaku.expensetracker.domain.reminders.ReminderItem.serializer(),target))
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==other&&vm.route.value=="recurring"}
            ui.runOnIdle{vm.back()}
            assertEquals("reminders",vm.route.value)
            ui.runOnIdle{vm.back()}
            assertEquals("home",vm.route.value)
        }finally {
            vm.viewModelScope.cancel();scope.cancel();db.close();path.delete();app.reminders.rebuildSafely(false)
        }
    }
    @Test fun permissionIsRequestedWhenRemindersAreSwitchedOnAndDenialStillAllowsRealEntry()=runBlocking {
        Assume.assumeTrue("Run after externally revoking notification permission",InstrumentationRegistry.getArguments().getString("notificationPermission")=="true")
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val app=instrumentation.targetContext.applicationContext as YohakuApplication
        val db=Room.inMemoryDatabaseBuilder(app,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(app.cacheDir,"permission-ui-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(app,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val repo=LedgerRepository(db);val coordinator=ReminderCoordinator(app,repo,prefs);val vm=AppViewModel(repo,prefs, testReferenceRates(prefs,repo.clock),reminders=coordinator)
        val automation=instrumentation.uiAutomation
        val info=automation.serviceInfo;val flags=info.flags
        suspend fun permissionChoice(id:String) {
            withTimeout(10000){while(true) {
                val node=automation.rootInActiveWindow?.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/"+id)?.firstOrNull()
                if(node!=null){
                    if (visualEnabled()) automation.waitForIdle(350,5000)
                    if (visualEnabled()) {val image=automation.takeScreenshot();File(app.getExternalFilesDir(null),"phase-e-notification-$id.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()}
                    assertTrue(node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));break
                }
                delay(100)
            }}
        }
        fun tap(tag:String){ui.onNodeWithTag(tag).performScrollTo().performClick();ui.waitForIdle()}
        try {
            assertFalse("Start with POST_NOTIFICATIONS revoked",coordinator.allowed())
            val b=repo.createBook("通知权限",Currency.JPY,"magazine","zh");repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true));prefs.select(b)
            val a=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val c=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
            val date=java.time.LocalDate.now(repo.clock)
            repo.saveRecurrence(b,RecurrenceInput("未完成安排",a,c,Money(Currency.JPY,1200),null,false,RecurrenceFrequency.MONTHLY,date.plusDays(1).toString()))
            ui.setContent{NativeApp(vm)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("notification-settings")}
            info.flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;automation.serviceInfo=info
            tap("reminder-enabled")
            permissionChoice("permission_deny_button")
            ui.waitUntil(10000){!vm.busy.value}
            assertTrue(prefs.reminderSettings.first()[b]!!.enabled);assertFalse(coordinator.allowed())
            assertTrue(repo.reminderItems(prefs).any{it.bookId==b&&it.kind=="RECURRING"})
            ui.runOnIdle{vm.changeEntry(b,EntryDraft(accountId=a,categoryId=c,amount="500",date=date.toString()));vm.navigate("entry")}
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.visibleEvents?.size==1&&!vm.busy.value}
            assertEquals(9500L,repo.snapshot(repo.dao.book(b)!!).first().balance(repo.dao.account(b,a)!!))
            ui.runOnIdle{vm.navigate("notification-settings")}
            tap("reminder-enabled");ui.waitUntil(10000){!vm.busy.value&&runBlocking{prefs.reminderSettings.first()[b]?.enabled==false}}
            tap("reminder-enabled")
            permissionChoice("permission_allow_button")
            ui.waitUntil(10000){coordinator.allowed()&&!vm.busy.value}
            assertTrue(prefs.reminderSettings.first()[b]!!.enabled);assertEquals(1,repo.snapshot(repo.dao.book(b)!!).first().events.size)
            assertNull(vm.error.value)
        }finally {
            info.flags=flags;automation.serviceInfo=info
            vm.viewModelScope.cancel();scope.cancel();db.close();path.delete();app.reminders.rebuildSafely(false)
        }
    }

    @Test fun sixAppearancesShowActualPermissionStateAndAPersistedFutureSchedule()=runBlocking {
        val mode=InstrumentationRegistry.getArguments().getString("reminderStates")
        Assume.assumeTrue("Run with external POST_NOTIFICATIONS granted or revoked",mode in listOf("granted","denied"))
        val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as YohakuApplication
        val db=Room.inMemoryDatabaseBuilder(app,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(app.cacheDir,"reminder-states-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(app,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val repo=LedgerRepository(db);val coordinator=ReminderCoordinator(app,repo,prefs);val vm=AppViewModel(repo,prefs, testReferenceRates(prefs,repo.clock),reminders=coordinator)
        try {
            assertEquals(mode=="granted",coordinator.allowed())
            val b=repo.createBook("通知 / お知らせ",Currency.JPY)
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true));prefs.select(b)
            val a=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val c=repo.saveCategory(b,"生活",EntryKind.EXPENSE,null)
            val date=java.time.LocalDate.now(repo.clock).plusDays(2).toString()
            repo.saveRecurrence(b,RecurrenceInput("家賃・翌月の住まいを整える予定",a,c,Money(Currency.JPY,1200),null,false,RecurrenceFrequency.MONTHLY,date,endDate=date))
            prefs.saveReminderSettings(b,com.yohaku.expensetracker.domain.reminders.ReminderPreferences(enabled=true,repayment=false,deadline=false,budget=false,funds=false,recurringDays=listOf(1),time="23:59"))
            coordinator.rebuild(false)
            assertEquals(1,coordinator.plan.value.count{it.item.bookId==b})
            assertTrue(prefs.savedReminderPlan().any{it.item.bookId==b})
            ui.setContent{NativeApp(vm)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.navigate("notification-settings")}
            for((theme,language) in testLooks(this@ReminderSettingsFlowTest)) {
                repo.updateAppearance(b,theme,language)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.let{it.theme==theme&&it.language==language}==true}
                val dir=File(app.getExternalFilesDir(null),"phase-e-notification-states").apply{mkdirs()}
                fun shot(suffix:String) {
                    if (!visualEnabled()) return
                    ui.waitForIdle();val automation=InstrumentationRegistry.getInstrumentation().uiAutomation;automation.waitForIdle(350,5000)
                    val image=automation.takeScreenshot();File(dir,"$theme-$language-$mode-$suffix.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()
                }
                if(mode=="denied") {ui.onNodeWithTag("reminder-permission-status").performScrollTo();shot("permission")}
                else ui.onAllNodesWithTag("reminder-permission-status").assertCountEquals(0)
                if(ui.onAllNodesWithTag("reminder-plan-row").fetchSemanticsNodes().isEmpty())ui.onNodeWithTag("reminder-plan-toggle").performScrollTo().performClick()
                ui.onNodeWithTag("reminder-plan-row").performScrollTo().assertTextContains("家賃",substring=true).assertTextContains("1,200",substring=true)
                shot("plan")
                assertTrue(repo.snapshot(repo.dao.book(b)!!).first().events.isEmpty())
                assertNull(vm.error.value)
            }
        }finally{vm.viewModelScope.cancel();scope.cancel();db.close();path.delete();app.reminders.rebuildSafely(false)}
    }

}

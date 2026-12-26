package com.yohaku.expensetracker

import com.yohaku.expensetracker.ui.haptics.*
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*

@RunWith(AndroidJUnit4::class)
class BudgetRecurrenceFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule(order=0) val ui=createComposeRule()
    @get:Rule(order=1) val failureArtifacts=RegressionFailureArtifacts(ui)
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    private lateinit var restoration:StateRestorationTester
    private val haptics=RecordingHapticOutput()
    @Before fun open() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-14T00:00:00Z"),ZoneOffset.UTC))
        vm=AppViewModel(repo,testPreferences.preferences, testReferenceRates(testPreferences.preferences,repo.clock));restoration=StateRestorationTester(ui);runBlocking{vm.preferences.setHapticsEnabled(true)};restoration.setContent{NativeApp(vm,haptics=haptics)}
    }
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    private fun tap(text:String) {
        ui.waitUntil(10000){ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
        ui.onNodeWithText(text).performScrollTo().performClick()
    }
    /** The review opens while the keyboard is still leaving; the sheet drops with it, so tap only once both have settled. */
    private fun confirmEntry() {
        ui.waitUntil(10000){vm.entryReview.value!=null&&!vm.busy.value}
        ui.settleKeyboard();ui.press("entry-review-confirm")
    }
    private fun shot(name:String,sheet:Boolean,reset:Boolean=true) {
        if (!visualEnabled()) return
        if(reset)ui.onNodeWithTag(if(sheet)"sheet-scroll"else"page-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
        if(name.endsWith("-budget")||name.endsWith("-category-limits"))if (visualEnabled()) ui.waitUntil(10000){vm.notice.value==null}
        ui.waitForIdle()
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File(context.getExternalFilesDir(null),"phase-b-p10/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
        if(name.endsWith("-budget")||name.endsWith("-category-limits")||name.contains("recurring")||name.contains("rule-editor")||name.endsWith("budget-review")||name.contains("budget-category-layout")||name.contains("planning-overview")) {
            val automation=InstrumentationRegistry.getInstrumentation().uiAutomation
            automation.waitForIdle(100,5000)
            val screen=automation.takeScreenshot()
            File(file.parentFile,"$name-screen.png").outputStream().use{screen.compress(Bitmap.CompressFormat.PNG,100,it)};screen.recycle()
        }
    }
    @Test fun oneTapConfirmationPreservesDraftAndTemplatesOpenAtAmount() {
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,occurrence,template)=runBlocking {
                val book=repo.createBook("Presets $theme $language",Currency.JPY,theme,language,startDate="2026-10-01",budgetMinor=100000)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01")
                val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
                val merchant=repo.saveMerchant(book,"お店")
                repo.saveRecurrence(book,RecurrenceInput("月額",account,category,Money(Currency.JPY,2000),null,false,RecurrenceFrequency.MONTHLY,"2026-10-01",merchant="お店",merchantId=merchant,note="定期"))
                val template=repo.saveTemplate(book,TemplateInput("水",EntryKind.EXPENSE,category,account,Currency.JPY,merchant="お店",merchantId=merchant,note="いつもの"))
                repo.saveTemplate(book,TemplateInput("バス",EntryKind.EXPENSE,category,account,Currency.JPY,amountMinor=220))
                repo.saveDraft(book,EntryDraft(accountId=account,categoryId=category,amount="777",merchant="未保存"))
                vm.preferences.select(book)
                Triple(book,repo.snapshot(repo.dao.book(book)!!).first().pendingOccurrences().single(),template)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("recurring")}
            ui.confirmOccurrence(occurrence.id)
            ui.waitUntil(10000){vm.occurrenceConfirmation.value?.review!=null}
            assertNull(vm.entry.value)
            assertEquals("2026-10-01",vm.occurrenceConfirmation.value!!.draft.date)
            ui.onNodeWithTag("occurrence-confirmation").assert(hasAnyDescendant(hasText(if(theme=="objects")"10/01" else "2026-10-01",substring=true)))
            shot("$theme-$language-recurring-one-tap",true)
            // A changed source must refresh the preview before the user can commit it.
            runBlocking{repo.dao.putAccount(repo.dao.account(book,occurrence.accountId)!!.copy(name="銀行 更新"))}
            ui.runOnIdle{haptics.clear()}
            ui.press("occurrence-confirm-save")
            ui.waitUntil(10000){vm.occurrenceConfirmation.value?.let{it.refreshed&&it.review!=null}==true&&!vm.busy.value}
            assertEquals(0,runBlocking{repo.snapshot(repo.dao.book(book)!!).first().events.size})
            ui.runOnIdle{assertEquals(listOf(Haptic.Warning),haptics.calls.map{it.second});haptics.clear()}
            ui.press("occurrence-confirm-save")
            ui.waitUntil(10000){vm.occurrenceConfirmation.value==null&&!vm.busy.value}
            ui.runOnIdle{assertEquals(listOf(Haptic.Saved),haptics.calls.map{it.second})}
            assertEquals("recurring",vm.route.value)
            val paid=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals("2026-10-01",paid.events.single().date);assertEquals("お店",paid.events.single().merchant);assertEquals("定期",paid.events.single().note)
            assertEquals("COMPLETED",paid.occurrences.single().status);assertEquals(0L,paid.budgetProjection("2026-10").reserveMinor)
            assertEquals("777",paid.draft!!.amount)
            runBlocking{repo.clearDraft(book)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.draft==null}
            ui.runOnIdle{vm.navigate("home")}
            // 模板区在最近记录之上：滚到记录，模板完整露出且不被底栏遮住。
            ui.onNodeWithTag("transaction-list").performScrollTo()
            shot("$theme-$language-home-templates",false,false)
            ui.onNodeWithTag("transaction-list").performScrollTo()
            ui.onNodeWithTag("use-template-$template").performClick()
            ui.waitUntil(10000){vm.entry.value?.merchant=="お店"&&!vm.busy.value}
            ui.onNodeWithTag("field-"+text("金额","金額")+" · JPY").assertIsFocused()
            assertFalse(vm.entryHasManualInput())
            ui.onNodeWithTag("sheet-close").performClick()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value&&(vm.state.value as? AppState.Ready)?.snapshot?.draft==null}
            assertEquals("home",vm.route.value)
            ui.onNodeWithTag("transaction-list").performScrollTo()
            ui.onNodeWithTag("use-template-$template").performClick()
            ui.waitUntil(10000){vm.entry.value!=null&&!vm.busy.value}
            sheetTarget(ui.onNodeWithTag("field-"+text("金额","金額")+" · JPY")).performTextReplacement("150")
            shot("$theme-$language-template-entry",true)
            ui.onNodeWithTag("entry-save-template").performScrollTo()
            shot("$theme-$language-template-entry-footer",true,false)
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val after=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            val entry=after.events.single{it.id!=paid.events.single().id}
            assertEquals(150L,entry.amountMinor);assertEquals("2026-10-14",entry.date);assertEquals("いつもの",entry.note)
            assertEquals(occurrence.accountId,entry.accountId);assertEquals(occurrence.categoryId,entry.categoryId)
            assertEquals(after.templates.single{it.id==template}.merchantId,after.eventMerchants.single{it.eventId==entry.id}.merchantId)
            ui.runOnIdle{vm.navigate("templates")}
            ui.onNodeWithTag("template-$template").assertExists()
            shot("$theme-$language-template-management",false)
            ui.press("template-$template")
            val noteField=ui.onNodeWithTag("field-"+text("备注","メモ"))
            noteField.performScrollTo().performTextReplacement("改訂")
            restoration.emulateSavedInstanceStateRestore()
            noteField.performScrollTo().assertTextEquals("改訂")
            ui.settleKeyboard();ui.onNodeWithTag("template-save").performScrollTo().performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.templates?.any{it.id==template&&it.note=="改訂"}==true}
        }
    }
    /** The list refreshes from the ledger after each drop; the next drop must save the order it shows, not the first one again. */
    @Test fun templatesKeepEveryReorderInTheSameVisit() {
        val (book,ids)=runBlocking {
            val book=repo.createBook("Order",Currency.JPY,startDate="2026-10-01")
            repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
            val account=repo.saveAccount(book,"银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01")
            val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
            val ids=listOf("水","巴士","咖啡").map{repo.saveTemplate(book,TemplateInput(it,EntryKind.EXPENSE,category,account,Currency.JPY))}
            vm.preferences.select(book);book to ids
        }
        fun saved()=(vm.state.value as? AppState.Ready)?.snapshot?.takeIf{it.book.id==book}?.templates?.map{it.id}
        ui.waitUntil(10000){saved()==ids&&!vm.busy.value}
        ui.runOnIdle{vm.navigate("templates")}
        val (water,bus,coffee)=ids
        val handle=ui.onNodeWithTag("reorder-$coffee")
        val up=handle.fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
        ui.runOnIdle{assertTrue(up.action())}
        ui.waitUntil(10000){saved()==listOf(water,coffee,bus)&&!vm.busy.value}
        handle.performSemanticsAction(SemanticsActions.RequestFocus)
        val gate=CompletableDeferred<Unit>()
        ui.runOnIdle{vm.execute{gate.await()}}
        try {
            ui.waitUntil(10000){vm.busy.value}
            handle.assertIsNotEnabled().performKeyInput{pressKey(Key.DirectionUp)}
            handle.assertIsFocused()
        } finally {gate.complete(Unit)}
        ui.waitUntil(10000){!vm.busy.value}
        handle.assertIsFocused().performKeyInput{pressKey(Key.DirectionUp)}
        ui.waitUntil(10000){saved()==listOf(coffee,water,bus)&&!vm.busy.value}
    }
    @Test fun homeAndRecurringOverviewUseTheSameBudgetAndFutureTasks() {
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val book=runBlocking {
                val book=repo.createBook("日常 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01",budgetMinor=100000)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"支払銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,200000),"2026-10-01")
                val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
                repo.setActivityMode(book,true)
                val activity=repo.saveActivity(book,"独立小旅行","2026-10-01","2026-10-31",Money(Currency.JPY,20000),true)
                repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="30000",date="2026-10-02"))
                repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="20000",date="2026-10-03",activityId=activity))
                repo.saveRecurrence(book,RecurrenceInput("毎月の支払",account,category,Money(Currency.JPY,20000),null,false,RecurrenceFrequency.MONTHLY,"2026-10-14"))
                vm.preferences.select(book);book
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("home")}
            ui.onNodeWithTag("cover-left").assertTextContains("50,000",substring=true)
            ui.onNodeWithTag("home-spend-context").assertTextContains("¥20,000",substring=true)
            shot("$theme-$language-planning-overview-home",false)
            ui.onNodeWithTag("cover-pending").performScrollTo().performClick()
            ui.onNodeWithTag("home-reserve").assert(hasAnyDescendant(hasText("¥20,000",substring=true)))
            shot("$theme-$language-planning-overview-home-reserve",false,false)
            ui.onNodeWithTag("cover-daily",useUnmergedTree=true).performScrollTo().assertTextContains("¥2,777",substring=true).assertTextContains("18",substring=true)
            ui.onNodeWithTag("cover-today",useUnmergedTree=true).assertTextContains("¥0",substring=true)
            shot("$theme-$language-planning-overview-home-daily",false,false)
            ui.onNodeWithTag("home-open-recurring").performScrollTo().performClick()
            ui.onNodeWithTag("recurring-reserve-summary").assert(hasAnyDescendant(hasText("¥20,000")))
            ui.onNodeWithTag("recurring-reserve-summary").performScrollTo()
            shot("$theme-$language-planning-overview-recurring",false,false)
            ui.onNodeWithTag("month-next").performScrollTo().performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.occurrences?.any{it.scheduledDate=="2026-11-14"}==true&&!vm.busy.value}
            ui.onNodeWithTag("recurring-month").assert(hasAnyDescendant(hasText("2026年11月")))
            ui.onNodeWithTag("recurring-reserve-summary").assert(hasAnyDescendant(hasText("¥20,000")))
            ui.onNodeWithTag("recurring-reserve-summary").performScrollTo()
            shot("$theme-$language-planning-overview-recurring-future",false,false)
            val after=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(2,after.events.size);assertEquals(150000L,after.balance(after.accounts.single()))
            assertEquals(70000L,after.budgetProjection("2026-10").remainingMinor);assertEquals(50000L,after.budgetProjection("2026-10").availableMinor)
            assertEquals(80000L,after.budgetProjection("2026-11").availableMinor);assertEquals(2,after.occurrences.size)
        }
    }
    @Test fun budgetCategoryLayoutsKeepParentChildFactsAndEditing() {
        val estimated=InstrumentationRegistry.getArguments().getString("estimatedLayout")=="true"
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("分类预算 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01",budgetMinor=200000)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"支払銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,300000),"2026-10-01")
                val parent=repo.saveCategory(book,"日常生活",EntryKind.EXPENSE,null)
                val child=repo.saveCategory(book,"食事と買い物",EntryKind.EXPENSE,parent)
                val other=repo.saveCategory(book,"交通",EntryKind.EXPENSE,null)
                val last=repo.saveCategory(book,"休日",EntryKind.EXPENSE,null)
                for((category,amount)in listOf(parent to 120000L,child to 60000L,other to 20000L))assertTrue(repo.commitBudget(repo.previewBudget(book,"2026-10",category,Money(Currency.JPY,amount))))
                repo.saveEntry(book,EntryDraft(accountId=account,categoryId=child,amount=if(estimated)"20"else"3000",originalCurrency=if(estimated)Currency.USD else null,accountAmount=if(estimated)"3000"else"",settlementConfirmed=!estimated,date="2026-10-02"))
                vm.preferences.select(book);listOf(book,parent,child,last)
            }
            val book=ids[0];val parent=ids[1];val child=ids[2]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("budget")}
            if(estimated)ui.onNodeWithTag("budget-estimate-note").assertExists()
            shot("$theme-$language-budget-category-layout-top",false)
            ui.onNodeWithTag("budget-hero").performScrollTo()
            shot("$theme-$language-budget-category-layout-equation",false,false)
            val parentNode=ui.onNodeWithTag("budget-category-$parent")
            parentNode.performScrollTo().assertTextContains("¥117,000",substring=true)
            ui.onNodeWithTag("budget-category-$child").assertTextContains("¥57,000",substring=true)
            if(theme=="objects"&&InstrumentationRegistry.getArguments().getString("largeLayout")!="true") {
                val a=parentNode.getUnclippedBoundsInRoot();val b=ui.onNodeWithTag("budget-category-$child").getUnclippedBoundsInRoot()
                assertTrue(b.top>=a.bottom);ui.onNodeWithTag("budget-category-$child").assert(hasAnyAncestor(hasTestTag("budget-group-$parent")))
            }
            shot("$theme-$language-budget-category-layout",false,false)
            tap(text("管理分类","カテゴリ管理"))
            ui.waitUntil(10000){vm.route.value=="categories"}
            ui.runOnIdle{vm.navigate("budget")}
            ui.onNodeWithTag("budget-category-${ids[3]}").performScrollTo().assertTextContains(text("已花","支出"),substring=true)
            shot("$theme-$language-budget-category-layout-tail",false,false)
            ui.onNodeWithTag("budget-category-$child").performScrollTo().performClick()
            ui.onNodeWithTag("budget-amount").assertTextEquals("60000").performTextReplacement("70000")
            ui.onNode(hasText("¥57,000 → ¥67,000") and hasAnyAncestor(hasTestTag("sheet-scroll"))).assertExists()
            ui.onNodeWithTag("sheet-close").performClick()
            val after=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(3000L,after.budgetProjection("2026-10",parent).spentMinor)
            assertEquals(3000L,after.budgetProjection("2026-10",child).spentMinor)
            assertEquals(3000L,after.budgetProjection("2026-10").spentMinor);assertEquals(1,after.events.size)
            ui.runOnIdle{vm.navigate("analysis")}
            ui.onNodeWithTag("analysis-tab-budget").performScrollTo().performClick()
            ui.onNodeWithTag("budget-category-$parent").performScrollTo().assertTextContains("¥117,000",substring=true)
            shot("$theme-$language-budget-category-layout-analysis",false,false)
            ui.onNodeWithTag("budget-category-${ids[3]}").performScrollTo()
            shot("$theme-$language-budget-category-layout-analysis-tail",false,false)
            ui.onNodeWithTag("budget-category-$child").performScrollTo().performClick()
            ui.onNodeWithTag("budget-amount").assertTextEquals("60000")
            ui.runOnIdle{vm.navigate("home")}
        }
    }
    @Test fun estimatedSettlementReleasesOnlyTheOriginalOccurrenceReserve() {
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,occurrence)=runBlocking {
                val book=repo.createBook("预计入账 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01",budgetMinor=100000)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"支払銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01")
                val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
                repo.saveRecurrence(book,RecurrenceInput("外币账单",account,category,Money(Currency.JPY,2000),null,true,RecurrenceFrequency.MONTHLY,"2026-10-01"))
                vm.preferences.select(book);book to repo.snapshot(repo.dao.book(book)!!).first().pendingOccurrences().single()
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("recurring")}
            ui.confirmOccurrence(occurrence.id)
            sheetTarget(ui.onNodeWithTag("occurrence-confirm-edit")).performClick()
            sheetTarget(ui.onNodeWithTag("entry-currency-USD")).performClick()
            sheetTarget(ui.onNodeWithTag("field-"+text("金额","金額")+" · USD")).performClick().performTextReplacement("20")
            sheetTarget(ui.onNodeWithTag("field-"+text("入账金额","計上額")+" · JPY")).performClick().performTextReplacement("2300")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
            // 新记录的外币入账默认待确认。
            assertFalse(vm.entry.value!!.settlementConfirmed)
            ui.entryAction("entry-save-button").assert(hasText(text("记录消费","支出を記録"),substring=true))
            ui.onNodeWithTag("entry-save-effect").assertTextContains("2,000",substring=true)
            shot("$theme-$language-recurring-estimated-payment-footer",true,false)
            ui.entryAction("entry-save-button").performClick()
            confirmEntry()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val pending=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,pending.events.size);assertEquals(50000L,pending.balance(pending.accounts.single()))
            assertEquals(2300L,pending.monthExpense("2026-10"));assertEquals(0L,pending.budgetProjection("2026-10").reserveMinor)
            assertEquals(97700L,pending.budgetProjection("2026-10").availableMinor);assertTrue(pending.pendingOccurrences().isEmpty())
            assertFalse(pending.settlements.single().confirmed);assertEquals(occurrence.id,pending.occurrences.single().id)
            ui.runOnIdle{vm.navigate("recurring")}
            ui.occurrenceDetails(occurrence.id)
            ui.onNodeWithTag("occurrence-settlement-pending-${occurrence.id}").performScrollTo().assertExists()
            shot("$theme-$language-recurring-estimated-recorded",false,false)
            ui.onNodeWithTag("confirm-occurrence-${occurrence.id}").assertDoesNotExist()
            ui.press("occurrence-record-${occurrence.id}")
            ui.entryAction("record-confirm-button").performClick()
            ui.waitUntil(10000){vm.entry.value?.id==pending.events.single().id}
            sheetTarget(ui.onNodeWithTag("field-"+text("入账金额","計上額")+" · JPY")).performClick().performTextReplacement("2400")
            ui.entryAction("entry-save-button").performClick()
            confirmEntry()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val actual=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(pending.events.single().id,actual.events.single().id);assertEquals(1,actual.events.size)
            assertEquals(47600L,actual.balance(actual.accounts.single()));assertEquals(2400L,actual.monthExpense("2026-10"))
            assertEquals(0L,actual.budgetProjection("2026-10").reserveMinor);assertEquals(97600L,actual.budgetProjection("2026-10").availableMinor)
            // The first reference estimate (rate 1) stays as the original expectation.
            assertTrue(actual.settlements.single().confirmed);assertEquals(20L,actual.settlements.single().expectedAccountMinor)
            assertEquals(occurrence.id,actual.occurrences.single().id);assertEquals(2000L,actual.occurrences.single().amountMinor)
        }
    }
    @Test fun paymentFormDirectExistingLinkKeepsDraftOnCancelAndClearsOnConfirm() {
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,occurrence,event)=runBlocking {
                val book=repo.createBook("关联 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01",budgetMinor=100000)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"支払銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01")
                val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
                val event=repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="3000",date="2026-10-02",merchant="已存付款"))
                repo.saveRecurrence(book,RecurrenceInput("月初账单",account,category,Money(Currency.JPY,2000),null,true,RecurrenceFrequency.MONTHLY,"2026-10-01"))
                val occurrence=repo.snapshot(repo.dao.book(book)!!).first().pendingOccurrences().single()
                vm.preferences.select(book);Triple(book,occurrence,event)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("recurring")}
            ui.confirmOccurrence(occurrence.id)
            sheetTarget(ui.onNodeWithTag("occurrence-confirm-edit")).performClick()
            ui.waitUntil(10000){vm.entry.value?.occurrenceId==occurrence.id}
            val amount=ui.onNodeWithTag("field-"+text("金额","金額")+" · JPY")
            amount.performScrollTo().performClick().performTextReplacement("2300")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
            sheetTarget(ui.onNodeWithTag("analysis-tab-occurrence-existing")).performClick()
            sheetTarget(ui.onNodeWithTag("occurrence-link-$event")).assertIsNotSelected().performClick().assertIsSelected()
            ui.waitUntil(10000){vm.entry.value?.occurrenceLinkEventId==event&&!vm.busy.value}
            ui.entryAction("entry-save-button")
            shot("$theme-$language-recurring-payment-direct-link",true,false)
            ui.onNodeWithTag("entry-save-button").performClick()
            ui.waitUntil(10000){vm.occurrenceLinkReview.value!=null&&!vm.busy.value}
            ui.onNode(hasText("2026-10-02",substring=true) and hasAnyAncestor(hasTestTag("sheet-scroll"))).assertExists()
            tap(text("返回付款表单","支払フォームに戻る"))
            assertEquals(event,vm.entry.value!!.occurrenceLinkEventId);assertEquals("2300",vm.entry.value!!.amount)
            assertEquals(2000L,runBlocking{repo.snapshot(repo.dao.book(book)!!).first().budgetProjection("2026-10").reserveMinor})
            restoration.emulateSavedInstanceStateRestore()
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.occurrenceLinkReview.value!=null&&!vm.busy.value}
            ui.press("occurrence-link-confirm")
            ui.waitUntil(10000){vm.entry.value==null&&vm.occurrenceLinkReview.value==null&&!vm.busy.value}
            val after=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,after.events.size);assertEquals(event,after.events.single().id);assertEquals(1,after.postings.size)
            assertEquals(47000L,after.balance(after.accounts.single()));assertEquals(0L,after.budgetProjection("2026-10").reserveMinor)
            assertEquals(event,after.occurrences.single().eventId);assertEquals(occurrence.id,after.occurrences.single().id)
            assertNull(after.draft)
        }
    }
    @Test fun scheduledAndActualPaymentContextAndFooterInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,occurrence)=runBlocking {
                val book=repo.createBook("付款 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01",budgetMinor=100000)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"支払銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01")
                val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
                repo.saveRecurrence(book,RecurrenceInput("月初账单",account,category,Money(Currency.JPY,2000),null,true,RecurrenceFrequency.MONTHLY,"2026-10-01"))
                val occurrence=repo.snapshot(repo.dao.book(book)!!).first().pendingOccurrences().single()
                vm.preferences.select(book)
                book to occurrence
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("recurring")}
            ui.confirmOccurrence(occurrence.id)
            sheetTarget(ui.onNodeWithTag("occurrence-confirm-edit")).performClick()
            ui.waitUntil(10000){vm.entry.value?.occurrenceId==occurrence.id}
            ui.onNodeWithTag("occurrence-payment-context").assert(hasAnyDescendant(hasText("2026-10-01")))
            ui.onNodeWithTag("occurrence-payment-context").assert(hasAnyDescendant(hasText("¥2,000")))
            shot("$theme-$language-recurring-payment-context",true)
            val amount=ui.onNodeWithTag("field-"+text("金额","金額")+" · JPY")
            amount.performScrollTo().performClick().performTextReplacement("2300")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
            ui.onNodeWithText(text("实际付款日期","実際の支払日")).performScrollTo().assertExists()
            assertEquals("2026-10-01",vm.entry.value!!.date)
            ui.entryAction("entry-save-button")
            shot("$theme-$language-recurring-payment-footer",true,false)
            ui.onNodeWithTag("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entryReview.value!=null&&!vm.busy.value}
            assertEquals(0,runBlocking{repo.snapshot(repo.dao.book(book)!!).first().events.size})
            // Like the confirmation: the review sheet still moves while the keyboard leaves.
            ui.settleKeyboard();ui.press("entry-review-back")
            ui.waitUntil(10000){vm.entryReview.value==null&&ui.onAllNodesWithTag("field-"+text("金额","金額")+" · JPY").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("field-"+text("金额","金額")+" · JPY").assertTextEquals("2300")
            ui.entryAction("entry-save-button").performClick()
            confirmEntry()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val after=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,after.events.size);assertEquals("2026-10-01",after.events.single().date)
            assertEquals(47700L,after.balance(after.accounts.single()));assertEquals(0L,after.budgetProjection("2026-10").reserveMinor)
            assertEquals(occurrence.id,after.occurrences.single().id);assertEquals(2000L,after.occurrences.single().amountMinor)
            assertEquals("COMPLETED",after.occurrences.single().status)
        }
    }
    @Test fun budgetRuleConfirmationAndExistingRecordLinkInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val values=runBlocking {
                val book=repo.createBook("日常 $theme $language",Currency.JPY,startDate="2026-10-01",budgetMinor=100000,theme=theme,language=language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,200000),"2026-10-01")
                val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
                val event=repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="30000",date="2026-10-02",merchant="已存支出"))
                vm.preferences.select(book)
                Triple(book,account,event)
            }
            val (book,account,existing)=values
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("home")}
            ui.onNodeWithTag("cover-left").performScrollTo().performClick()
            ui.press("budget-edit-total")
            sheetTarget(ui.onNodeWithTag("budget-amount")).performClick().performTextReplacement("120000")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
            ui.onNode(hasText("¥70,000 → ¥90,000") and hasAnyAncestor(hasTestTag("sheet-scroll"))).assertExists()
            shot("$theme-$language-budget-editor",true)
            restoration.emulateSavedInstanceStateRestore()
            ui.onNodeWithTag("budget-amount").assertTextEquals("120000")
            assertEquals(100000L,runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}.budgetLimit("2026-10"))
            ui.press("budget-save")
            ui.waitUntil(10000){ui.onAllNodesWithTag("budget-amount").fetchSemanticsNodes().isEmpty()&&!vm.busy.value}
            assertEquals(120000L,runBlocking{repo.dao.bookOverviews("2026-10").first()}.last().monthlyBudgetMinor)
            ui.runOnIdle{vm.navigate("books")}
            ui.onNodeWithTag("book-edit-$book").performScrollTo().performClick()
            ui.onNodeWithTag("field-"+text("月预算（可选）","月予算（任意）")).performScrollTo().assertTextEquals("120000").performTextReplacement("110000")
            val renamed="改名 $theme $language"
            ui.onNodeWithTag("field-"+text("账本名称","帳簿名")).performScrollTo().performTextReplacement(renamed)
            ui.settleKeyboard();tap(text("保存","保存"))
            // As in confirmEntry: the confirmation drops into place while the keyboard leaves.
            val confirm=text("确认保存账本与预算","帳簿と予算を保存")
            ui.waitUntil(10000){ui.onAllNodesWithText(confirm).fetchSemanticsNodes().isNotEmpty()}
            ui.settleKeyboard();tap(confirm)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.name==renamed&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("budget")}
            ui.press("budget-recurring")
            ui.press("recurrence-add")
            ui.onNodeWithTag("field-"+text("名称","名称")).performScrollTo().performTextReplacement("房租")
            ui.onNodeWithTag("recurrence-amount").performScrollTo().performTextReplacement("20000");ui.settleKeyboard()
            ui.press("recurrence-save")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.recurrences?.size==1&&!vm.busy.value}
            val planned=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertFalse(planned.recurrences.single().estimated)
            assertEquals(1,planned.visibleEvents.size)
            assertEquals(60000L,planned.budgetProjection("2026-10").availableMinor)
            val occurrence=planned.pendingOccurrences().single()
            shot("$theme-$language-recurring",false)
            ui.onNodeWithTag("occurrence-${occurrence.id}").performScrollTo()
            shot("$theme-$language-recurring-card",false,false)
            ui.confirmOccurrence(occurrence.id)
            sheetTarget(ui.onNodeWithTag("occurrence-confirm-edit")).performClick()
            ui.waitUntil(10000){vm.entry.value?.occurrenceId==occurrence.id}
            ui.onNodeWithTag("field-"+text("金额","金額")+" · JPY").performScrollTo().performTextReplacement("21000")
            ui.entryAction("entry-save-button").assert(hasText(text("确认付款","支払いを確認"),substring=true)).performClick()
            ui.waitUntil(10000){vm.entryReview.value!=null&&!vm.busy.value}
            ui.onNodeWithTag("impact-reserve").assertExists()
            ui.onNodeWithText(text("原固定支出预计","元の固定費の見込み")).assertExists()
            shot("$theme-$language-payment-review",true)
            confirmEntry()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val paid=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(2,paid.visibleEvents.size);assertEquals(0L,paid.budgetProjection("2026-10").reserveMinor)
            assertEquals(59000L,paid.budgetProjection("2026-10").availableMinor)
            assertEquals(149000L,paid.balance(paid.accounts.first{it.id==account}))
            ui.runOnIdle{vm.navigate("recurring")}
            ui.onNodeWithTag("month-next").performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.occurrences?.any{it.scheduledDate.startsWith("2026-11")}==true&&!vm.busy.value}
            val nextOccurrence=(vm.state.value as AppState.Ready).snapshot!!.occurrences.single{it.scheduledDate=="2026-11-14"}
            ui.occurrenceMenu(nextOccurrence.id)
            shot("$theme-$language-recurring-more",false,false)
            ui.press("link-occurrence-${nextOccurrence.id}")
            ui.onNodeWithTag("occurrence-link-context").assertExists()
            ui.onNodeWithTag("occurrence-link-context").assertTextContains("2026-11-14",substring=true)
            restoration.emulateSavedInstanceStateRestore()
            ui.onNodeWithTag("occurrence-link-context").assertExists();ui.onNodeWithTag("occurrence-link-context").assertTextContains("2026-11-14",substring=true)
            ui.onNodeWithTag("event-$existing").performScrollTo().assert(hasText("银行")).assert(hasText("−¥30,000"))
            shot("$theme-$language-recurring-link-selection",true)
            sheetTarget(ui.onNodeWithTag("event-$existing"))
            shot("$theme-$language-recurring-link-selection-row",true,false)
            ui.onNodeWithTag("event-$existing").performClick()
            ui.waitUntil(10000){vm.occurrenceLinkReview.value!=null&&!vm.busy.value}
            ui.onNodeWithTag("occurrence-link-confirm").assertExists()
            shot("$theme-$language-recurring-link-review",true)
            sheetTarget(ui.onNode(hasText(text("返回选择","選択に戻る")) and hasClickAction())).performClick()
            ui.waitUntil(10000){vm.occurrenceLinkReview.value==null&&!vm.busy.value}
            val cancelledLink=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(2,cancelledLink.events.size);assertEquals(149000L,cancelledLink.balance(cancelledLink.accounts.first{it.id==account}));assertEquals(20000L,cancelledLink.budgetProjection("2026-11").reserveMinor)
            ui.onNodeWithTag("event-$existing").performScrollTo().performClick()
            ui.press("occurrence-link-confirm")
            ui.waitUntil(10000){vm.occurrenceLinkReview.value==null&&!vm.busy.value}
            val linked=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(2,linked.visibleEvents.size);assertEquals(149000L,linked.balance(linked.accounts.first{it.id==account}))
            assertEquals(110000L,linked.budgetProjection("2026-11").availableMinor)
            val parent=linked.categories.single().id
            val child=runBlocking {
                val id=repo.saveCategory(book,"专项",EntryKind.EXPENSE,parent)
                assertTrue(repo.commitBudget(repo.previewBudget(book,"2026-10",parent,Money(Currency.JPY,50000))))
                id
            }
            ui.runOnIdle{vm.navigate("budget")}
            ui.waitUntil(10000){ui.onAllNodesWithTag("budget-category-$child").fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            ui.onNodeWithTag("budget-category-$child").assertTextContains(text("已花","支出"),substring=true)
            ui.onNodeWithTag("budget-category-$child").performScrollTo().performClick()
            sheetTarget(ui.onNodeWithTag("budget-amount")).performClick().performTextReplacement("60000")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
            ui.onNodeWithTag("budget-editor-over").performScrollTo().assertTextContains("¥10,000",substring=true)
            shot("$theme-$language-category-budget-over",true)
            ui.press("budget-save")
            ui.waitUntil(10000){ui.onAllNodesWithTag("budget-amount").fetchSemanticsNodes().isEmpty()&&!vm.busy.value}
            val limited=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(50000L,limited.budgetLimit("2026-10",parent));assertEquals(60000L,limited.budgetLimit("2026-10",child))
            assertEquals(51000L,limited.budgetProjection("2026-10",parent).spentMinor)
            assertEquals(2,limited.events.size);assertEquals(149000L,limited.balance(limited.accounts.first{it.id==account}))
            ui.onNodeWithTag("budget-children-over-$parent",useUnmergedTree=true).assertExists()
            shot("$theme-$language-budget",false)
            ui.onNodeWithTag("budget-category-$parent").performScrollTo()
            shot("$theme-$language-category-limits",false,false)

        }
    }
    private fun sheetTarget(node:SemanticsNodeInteraction):SemanticsNodeInteraction {
        ui.waitUntil(10000){!vm.busy.value};node.performScrollTo();ui.waitForIdle()
        val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        val header=ui.onNodeWithTag("sheet-header").getUnclippedBoundsInRoot().bottom.value
        val top=node.getUnclippedBoundsInRoot().top.value
        if(top<header+8)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-(header+8-top)*density)}
        ui.waitForIdle();val bottom=node.getUnclippedBoundsInRoot().bottom.value
        val viewport=ui.onNodeWithTag("sheet-scroll").getUnclippedBoundsInRoot().bottom.value
        if(bottom>viewport)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,(bottom-viewport+8)*density)}
        ui.waitForIdle();return node
    }
    @Test fun recurringKnownUnknownPaidAndCancelledCardsKeepPaymentFactsWhenEditingAnInactiveRule(){
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("周期 $theme $language",Currency.JPY,startDate="2026-09-01",budgetMinor=100000,theme=theme,language=language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-09-01")
                val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
                repo.setActivityMode(book,true)
                val trip=repo.saveActivity(book,"旅行","2026-09-01","2026-10-31",null,excludeMonthly=true)
                repo.saveRecurrence(book,RecurrenceInput("旅費",account,category,Money(Currency.JPY,500),null,false,RecurrenceFrequency.MONTHLY,"2026-09-12",endDate="2026-10-12",activityId=trip))
                repo.ensureOccurrences(book,"2026-09")
                val known=repo.saveRecurrence(book,RecurrenceInput("已知费用",account,category,Money(Currency.JPY,2000),null,false,RecurrenceFrequency.MONTHLY,"2026-10-14"))
                val unknown=repo.saveRecurrence(book,RecurrenceInput("金额未定",account,category,null,null,true,RecurrenceFrequency.MONTHLY,"2026-10-14"))
                val paid=repo.saveRecurrence(book,RecurrenceInput("已付账单",account,category,Money(Currency.JPY,3000),null,true,RecurrenceFrequency.MONTHLY,"2026-10-14"))
                val before=repo.snapshot(repo.dao.book(book)!!).first()
                val paidOccurrence=before.occurrences.single{it.recurrenceId==paid}
                repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="3000",date="2026-10-14",occurrenceId=paidOccurrence.id))
                vm.preferences.select(book)
                listOf(book,before.occurrences.single{it.recurrenceId==known}.id,before.occurrences.single{it.recurrenceId==unknown}.id,paidOccurrence.id,paid)
            }
            val book=ids[0];val known=ids[1];val unknown=ids[2];val paid=ids[3];val rule=ids[4]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("recurring")}
            ui.onNodeWithTag("recurring-reserve-summary").assert(hasAnyDescendant(hasText(text("¥3,000 起","¥3,000〜"))))
                .assert(hasAnyDescendant(hasText(text("其中逾期 2 笔","うち期限超過 2 件")+" · ¥1,000")))
            shot("$theme-$language-recurring-overdue",false)
            ui.onNodeWithTag("occurrence-status-$known",useUnmergedTree=true).assertDoesNotExist()
            ui.showProcessedOccurrence("$unknown")
            ui.onNodeWithTag("occurrence-$unknown").assert(hasAnyDescendant(hasText(text("金额未定","金額未定"),substring=true)))
            ui.showProcessedOccurrence("$paid")
            ui.onNodeWithTag("occurrence-status-$paid",useUnmergedTree=true).assertTextContains(text("已记账","記録済み"),substring=true)
            ui.onNodeWithTag("confirm-occurrence-$paid").assertDoesNotExist()
            ui.occurrenceMenu("$unknown")
            ui.press("cancel-occurrence-$unknown")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.occurrences?.single{it.id==unknown}?.status=="CANCELLED"&&!vm.busy.value}
            ui.showProcessedOccurrence("$unknown")
            ui.onNodeWithTag("occurrence-status-$unknown",useUnmergedTree=true).assertTextContains(text("本期不付","今回は払わない"),substring=true)
            ui.onNodeWithTag("confirm-occurrence-$unknown").assertDoesNotExist()
            ui.occurrenceMenu("$paid")
            ui.press("edit-occurrence-$paid")
            val amount=sheetTarget(ui.onNodeWithTag("recurrence-amount"))
            amount.performClick();amount.performTextReplacement("4000")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
            sheetTarget(ui.onNodeWithTag("recurrence-paused")).performClick()
            shot("$theme-$language-rule-editor",true,false)
            sheetTarget(ui.onNodeWithTag("recurrence-save")).performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.recurrences?.single{it.id==rule}?.active==false&&!vm.busy.value}
            val after=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,after.events.size);assertEquals(47000L,after.balance(after.accounts.single()))
            assertEquals(3000L,after.occurrences.single{it.id==paid}.amountMinor)
            assertEquals("COMPLETED",after.occurrences.single{it.id==paid}.status)
            assertEquals(4000L,after.recurrences.single{it.id==rule}.amountMinor)
            assertEquals(2000L,after.budgetProjection("2026-10").reserveMinor)
            assertEquals(95000L,after.budgetProjection("2026-10").availableMinor)
            ui.runOnIdle{vm.navigate("home");vm.navigate("recurring")}
            ui.showProcessedOccurrence("$paid")
            ui.onNodeWithTag("occurrence-status-$paid",useUnmergedTree=true).assertTextContains(text("已记账","記録済み"),substring=true)
            if (visualEnabled()) ui.waitUntil(10000){vm.notice.value==null}
            ui.onNodeWithTag("occurrence-$paid").performScrollTo();shot("$theme-$language-recurring-paid",false,false)
        }
    }

    @Test fun unknownRuleBecomesConfirmedWithoutAutomaticPaymentAndKeepsItsEndDate(){
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val book=runBlocking {
                val id=repo.createBook("未定规则 $theme $language",Currency.JPY,startDate="2026-10-01",budgetMinor=50000,theme=theme,language=language)
                repo.updateBook(repo.dao.book(id)!!.copy(initialized=true))
                repo.saveAccount(id,"支払銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                repo.saveCategory(id,"生活",EntryKind.EXPENSE,null);vm.preferences.select(id);id
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("recurring")}
            ui.press("recurrence-add")
            ui.onNodeWithTag("recurrence-save").assertIsNotEnabled()
            ui.onNodeWithTag("form-gaps").assertTextContains(text("名称、金额，或选“不固定”","名称、金額（または「毎回違う」）"),substring=true)
            sheetTarget(ui.onNodeWithTag("form-gaps"));shot("$theme-$language-rule-editor-gaps",true,false)
            val name=sheetTarget(ui.onNodeWithTag("field-名称"));name.performClick();name.performTextReplacement("未定の支払")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
            // Leaving the amount open is a choice, not an empty field.
            ui.onNodeWithTag("recurrence-unknown-amount").assertDoesNotExist()
            ui.press("recurrence-amount-kind-2")
            ui.onNodeWithTag("recurrence-unknown-amount").assertExists()
            ui.press("recurrence-frequency-1")
            shot("$theme-$language-rule-editor-unknown",true)
            sheetTarget(ui.onNodeWithTag("recurrence-save")).performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.recurrences?.size==1&&!vm.busy.value}
            val before=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            val rule=before.recurrences.single();assertEquals("WEEKLY",rule.frequency);assertNull(rule.amountMinor);assertTrue(rule.estimated)
            assertEquals(3,before.pendingOccurrences().size);assertNull(before.budgetProjection("2026-10").reserveMinor);assertTrue(before.events.isEmpty())
            ui.onNodeWithTag("recurring-reserve-summary").assert(hasAnyDescendant(hasText("未定")))
            val occurrence=before.occurrences.first()
            ui.occurrenceMenu("${occurrence.id}")
            ui.press("edit-occurrence-${occurrence.id}")
            val amount=sheetTarget(ui.onNodeWithTag("recurrence-amount"));amount.performClick();amount.performTextReplacement("2000")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
            ui.onNodeWithTag("recurrence-unknown-amount").assertDoesNotExist()
            ui.press("recurrence-amount-kind-0")
            ui.press("recurrence-more")
            ui.press("toggle-"+text("有结束日期","終了日あり"))
            sheetTarget(ui.onNode(hasTestTag("date-field-0") and hasText(text("结束日期","終了日"),substring=true))).performClick();ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
            sheetTarget(ui.onNode(hasContentDescription("2026-10-28") and hasClickAction())).performClick()
            shot("$theme-$language-rule-editor-confirmed",true)
            sheetTarget(ui.onNodeWithTag("recurrence-save"))
            shot("$theme-$language-rule-editor-footer",true,false)
            sheetTarget(ui.onNodeWithTag("recurrence-save")).performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.recurrences?.singleOrNull()?.amountMinor==2000L&&!vm.busy.value}
            runBlocking{repo.ensureOccurrences(book,"2026-11")}
            val after=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(rule.id,after.recurrences.single().id);assertEquals("2026-10-28",after.recurrences.single().endDate);assertFalse(after.recurrences.single().estimated)
            assertEquals(before.occurrences.map{it.id}.toSet(),after.occurrences.map{it.id}.toSet());assertEquals(3,after.pendingOccurrences().size)
            assertEquals(6000L,after.budgetProjection("2026-10").reserveMinor);assertEquals(44000L,after.budgetProjection("2026-10").availableMinor)
            assertTrue(after.events.isEmpty());assertEquals(10000L,after.balance(after.accounts.single()))
        }
    }

    @Test fun stoppedRuleReactivatesPendingTasksButKeepsPaidAndUserCancelledStates(){
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("再启用 $theme $language",Currency.JPY,startDate="2026-10-01",budgetMinor=100000,theme=theme,language=language);repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"支払銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01")
                val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
                val rule=repo.saveRecurrence(book,RecurrenceInput("毎週の支払",account,category,Money(Currency.JPY,2000),null,false,RecurrenceFrequency.WEEKLY,"2026-10-14"));repo.ensureOccurrences(book,"2026-11")
                val snapshot=repo.snapshot(repo.dao.book(book)!!).first()
                val paid=snapshot.occurrences.single{it.scheduledDate=="2026-10-14"}.id
                val cancelled=snapshot.occurrences.single{it.scheduledDate=="2026-10-21"}.id
                val future=snapshot.occurrences.single{it.scheduledDate=="2026-10-28"}.id
                repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="3000",date="2026-10-14",occurrenceId=paid))
                vm.preferences.select(book);listOf(book,account,rule,paid,cancelled,future)
            }
            val book=ids[0];val account=ids[1];val rule=ids[2];val paid=ids[3];val cancelled=ids[4];val future=ids[5]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("recurring")}
            ui.onNodeWithTag("recurring-group-due").assertDoesNotExist()
            ui.onNodeWithTag("recurring-reserve-summary").assert(hasAnyDescendant(hasText("¥4,000")))
            shot("$theme-$language-recurring-main",false)
            ui.occurrenceMenu("$cancelled")
            ui.press("cancel-occurrence-$cancelled")
            ui.waitUntil(10000){!vm.busy.value&&(vm.state.value as? AppState.Ready)?.snapshot?.occurrences?.single{it.id==cancelled}?.status=="CANCELLED"}
            ui.occurrenceMenu("$future")
            ui.press("edit-occurrence-$future")
            val amount=sheetTarget(ui.onNodeWithTag("recurrence-amount"));amount.performClick();amount.performTextReplacement("4000")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
            sheetTarget(ui.onNodeWithTag("recurrence-paused")).performClick()
            sheetTarget(ui.onNodeWithTag("recurrence-save")).performClick()
            ui.waitUntil(10000){!vm.busy.value&&(vm.state.value as? AppState.Ready)?.snapshot?.recurrences?.single{it.id==rule}?.active==false}
            ui.showProcessedOccurrence("$future")
            ui.onNodeWithTag("occurrence-status-$future",useUnmergedTree=true).assertTextContains(text("已不在安排内","予定の対象外"),substring=true);ui.onNodeWithTag("confirm-occurrence-$future").assertDoesNotExist()
            ui.occurrenceDetails(cancelled)
            ui.onNodeWithTag("restore-occurrence-$cancelled").assertDoesNotExist()
            ui.onNodeWithText(text("规则已停用或改了日期，先改回来才能恢复。","停止中か日付が変わっています。元に戻すと復元できます。")).assertExists()
            ui.onNodeWithTag("occurrence-details-$cancelled").performClick()
            ui.onNodeWithTag("occurrence-$future").performScrollTo();shot("$theme-$language-recurring-reactivation-stopped",false,false)
            ui.occurrenceMenu("$future")
            ui.press("edit-occurrence-$future")
            sheetTarget(ui.onNodeWithTag("recurrence-paused")).performClick()
            sheetTarget(ui.onNodeWithTag("recurrence-save")).performClick()
            ui.waitUntil(10000){!vm.busy.value&&(vm.state.value as? AppState.Ready)?.snapshot?.occurrences?.single{it.id==future}?.status=="PENDING"}
            val resumed=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(4000L,resumed.budgetProjection("2026-10").reserveMinor);assertEquals(16000L,resumed.budgetProjection("2026-11").reserveMinor)
            assertEquals("CANCELLED",resumed.occurrences.single{it.id==cancelled}.status);assertEquals("COMPLETED",resumed.occurrences.single{it.id==paid}.status);assertEquals(2000L,resumed.occurrences.single{it.id==paid}.amountMinor)
            assertEquals(47000L,resumed.balance(resumed.accounts.single{it.id==account}));assertEquals(1,resumed.events.size)
            ui.showProcessedOccurrence("$future")
            ui.onNodeWithTag("occurrence-status-$future",useUnmergedTree=true).assertDoesNotExist()
            ui.occurrenceDetails(cancelled)
            ui.onNodeWithTag("restore-occurrence-$cancelled").performScrollTo();shot("$theme-$language-recurring-reactivation-manual",false,false)
            ui.onNodeWithTag("restore-occurrence-$cancelled").performClick()
            ui.waitUntil(10000){!vm.busy.value&&(vm.state.value as? AppState.Ready)?.snapshot?.occurrences?.single{it.id==cancelled}?.status=="PENDING"}
            val restored=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(8000L,restored.budgetProjection("2026-10").reserveMinor);assertEquals(89000L,restored.budgetProjection("2026-10").availableMinor)
            assertEquals(47000L,restored.balance(restored.accounts.single{it.id==account}));assertEquals(1,restored.events.size)
            ui.onNodeWithTag("recurrence-rule-$rule").performScrollTo();shot("$theme-$language-recurring-rule-list",false,false)
        }
    }

    @Test fun ruleEditorPicksGroupedCategoryAndMostUsedMerchantFromTheList(){
        for((theme,language) in testLooks(this@BudgetRecurrenceFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            lateinit var child:String;lateinit var frequent:String
            val book=runBlocking {
                val id=repo.createBook("规则选择 $theme $language",Currency.JPY,startDate="2026-10-01",budgetMinor=50000,theme=theme,language=language)
                repo.updateBook(repo.dao.book(id)!!.copy(initialized=true))
                val account=repo.saveAccount(id,"支払銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-10-01")
                val home=repo.saveCategory(id,text("居住","住まい"),EntryKind.EXPENSE,null)
                repo.saveCategory(id,text("房租","家賃"),EntryKind.EXPENSE,home);child=repo.saveCategory(id,text("水电燃气","水道光熱"),EntryKind.EXPENSE,home)
                val food=repo.saveCategory(id,text("餐饮","食事"),EntryKind.EXPENSE,null)
                listOf(text("咖啡","カフェ"),text("外食","外食"),text("便利店","コンビニ")).forEach{repo.saveCategory(id,it,EntryKind.EXPENSE,food)}
                repo.saveCategory(id,text("订阅","サブスク"),EntryKind.EXPENSE,null)
                listOf("セブン-イレブン 渋谷道玄坂上店","Suica","無印良品","スターバックス","ドトール","Amazon","ヨドバシカメラ","松屋","ユニクロ").forEach{repo.saveMerchant(id,it)};frequent=repo.saveMerchant(id,"東京ガス")
                repo.saveMerchantLocation(id,repo.saveMerchant(id,"Blue Bottle"),text("清澄白河","清澄白河"),null,null)
                repeat(2){repo.saveEntry(id,EntryDraft(accountId=account,categoryId=child,amount="4000",date="2026-10-0${it+2}",merchant="東京ガス",merchantId=frequent))}
                vm.preferences.select(id);id
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("recurring")}
            ui.press("recurrence-add")
            sheetTarget(ui.onNodeWithTag("field-名称")).performTextReplacement("ガス代")
            val category=text("分类","カテゴリ")
            sheetTarget(ui.onNodeWithTag("select-trigger-$category")).performClick()
            sheetTarget(ui.onNodeWithTag("category-select-picker"));shot("$theme-$language-rule-editor-category-picker",true,false)
            sheetTarget(ui.onNodeWithTag("category-select-option-$child")).performClick()
            ui.onNodeWithTag("category-select-picker").assertDoesNotExist()
            sheetTarget(ui.onNodeWithTag("select-trigger-$category")).assertTextContains(text("水电燃气","水道光熱"),substring=true)
            shot("$theme-$language-rule-editor-category-chosen",true,false)
            ui.press("recurrence-more")
            sheetTarget(ui.onNodeWithTag("entry-merchant-list")).performClick()
            // Two records put the gas company ahead of the merchants saved before it.
            ui.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("merchant-choices"))).assertCountEquals(11)
            val first=ui.onNodeWithTag("merchant-choice-$frequent").getUnclippedBoundsInRoot();val later=ui.onNodeWithText("Blue Bottle").getUnclippedBoundsInRoot()
            assertTrue(first.top<later.top||first.top==later.top&&first.left<later.left)
            shot("$theme-$language-rule-editor-merchant-list",true,false)
            ui.onNodeWithTag("merchant-choice-$frequent").performClick()
            sheetTarget(ui.onNodeWithTag("recurrence-amount")).performTextReplacement("4000");ui.settleKeyboard()
            sheetTarget(ui.onNodeWithTag("recurrence-save")).performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.recurrences?.size==1&&!vm.busy.value}
            val rule=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}.recurrences.single()
            assertEquals(child,rule.categoryId);assertEquals(frequent,rule.merchantId)
        }
    }

}

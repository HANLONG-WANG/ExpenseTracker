package com.yohaku.expensetracker
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import android.graphics.Bitmap
import java.io.File
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yohaku.expensetracker.data.db.YohakuDatabase
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.haptics.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CompletableDeferred

@RunWith(AndroidJUnit4::class)
class EntryFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    @get:Rule(order=1) val failureArtifacts=RegressionFailureArtifacts(ui)
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    private val haptics=RecordingHapticOutput()
    @Before fun setup(){val context=InstrumentationRegistry.getInstrumentation().targetContext;db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build();repo=LedgerRepository(db);vm=AppViewModel(repo,testPreferences.preferences, testReferenceRates(testPreferences.preferences,repo.clock));runBlocking{vm.preferences.setHapticsEnabled(true)};ui.setContent{NativeApp(vm,haptics=haptics)}}
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    private fun waitFor(text:String){ui.waitUntil(10000){ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()}}
    private fun waitTag(tag:String){ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}}
    private fun tap(text:String){waitFor(text);ui.onNodeWithText(text).performScrollTo().performClick()}
    /** The keyboard rises after the text is in and can push the button out of view between scrolling to it and the click. */
    private fun setupNextAfterTyping(){ui.settleKeyboard();ui.onNodeWithTag("setup-next-button").performScrollTo().performClick()}
    @Test fun firstSetupRepeatedNextCreatesOneBookWithSubmittedValues(){
        waitTag("setup-start-button");ui.onNodeWithTag("setup-start-button").performScrollTo().performClick()
        ui.onNodeWithTag("field-账本名称").performTextReplacement("唯一账本")
        ui.onNodeWithTag("field-月预算（可选）").performScrollTo().performTextReplacement("68000")
        val gate=CompletableDeferred<Unit>();val settled=CompletableDeferred<Unit>()
        ui.runOnIdle{vm.execute{gate.await()}}
        ui.waitUntil(10000){vm.busy.value}
        ui.onNodeWithTag("setup-next-button").performScrollTo()
        val click=ui.onNodeWithTag("setup-next-button").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
        ui.runOnIdle{click();click()}
        ui.onNodeWithTag("field-账本名称").performScrollTo().performTextReplacement("提交之后改名")
        ui.runOnIdle{vm.execute(onComplete={settled.complete(Unit)}){}}
        gate.complete(Unit)
        ui.waitUntil(10000){settled.isCompleted}
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.setupStep==2}
        runBlocking{
            val saved=repo.books.first().single()
            assertEquals("唯一账本",saved.name);assertEquals(68000L,saved.budgetMinor)
            assertFalse(saved.initialized)
            assertEquals(0,vm.preferences.setupDraft.first().step)
            val snapshot=repo.snapshot(saved).first()
            assertTrue(snapshot.accounts.isEmpty());assertTrue(snapshot.categories.isEmpty());assertTrue(snapshot.events.isEmpty())
        }
    }
    @Test fun firstSetupInvalidBudgetCanBeCorrectedWithoutCreatingBook(){
        waitTag("setup-start-button");ui.onNodeWithTag("setup-start-button").performScrollTo().performClick()
        ui.onNodeWithTag("field-账本名称").performTextReplacement("补正账本")
        ui.onNodeWithTag("field-月预算（可选）").performScrollTo().performTextReplacement("invalid")
        setupNextAfterTyping()
        ui.waitUntil(10000){vm.error.value!=null&&!vm.busy.value}
        assertTrue(runBlocking{repo.books.first()}.isEmpty())
        tap("知道了")
        ui.onNodeWithTag("field-账本名称").performScrollTo().assertTextEquals("补正账本")
        ui.onNodeWithTag("field-月预算（可选）").performScrollTo().performTextReplacement("50000")
        setupNextAfterTyping()
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.setupStep==2}
        assertEquals(50000L,runBlocking{repo.books.first()}.single().budgetMinor)
    }
    @Test fun firstSetupAppearanceAndLanguageKeepUnsavedBookInputs(){
        waitTag("setup-start-button");ui.onNodeWithTag("setup-start-button").performScrollTo().performClick()
        ui.onNodeWithTag("field-账本名称").performTextReplacement("我的外币日常")
        ui.onNodeWithTag("field-月预算（可选）").performScrollTo().performTextReplacement("68000")
        ui.onNodeWithTag("header-settings").performScrollTo().performClick()
        ui.runOnIdle{haptics.clear()}
        ui.onNodeWithTag("theme-choice-journal").performClick()
        ui.waitUntil(10000){vm.setupDraft.value?.theme=="journal"}
        ui.runOnIdle{assertEquals(listOf(Triple("journal",Haptic.Select,1f)),haptics.calls.toList())}
        ui.onNodeWithTag("sheet-close").performClick()
        ui.onNodeWithTag("field-账本名称").performScrollTo().assertTextEquals("我的外币日常")
        ui.onNodeWithTag("field-月预算（可选）").performScrollTo().assertTextEquals("68000")
        ui.onNodeWithTag("header-settings").performScrollTo().performClick()
        ui.onNodeWithTag("language-1").performScrollTo().performClick()
        ui.onNodeWithText("×").performClick()
        waitFor("帳簿名")
        ui.onNodeWithTag("field-帳簿名").performScrollTo().assertTextEquals("我的外币日常")
        ui.onNodeWithTag("field-月予算（任意）").performScrollTo().assertTextEquals("68000")
        ui.onNodeWithTag("header-settings").performScrollTo().performClick()
        ui.runOnIdle{haptics.clear()}
        ui.onNodeWithTag("theme-choice-objects").performClick()
        ui.waitUntil(10000){vm.setupDraft.value?.theme=="objects"}
        ui.runOnIdle{assertEquals(listOf(Triple("objects",Haptic.Select,1f)),haptics.calls.toList())}
        ui.onNodeWithTag("sheet-close").performClick()
        ui.onNodeWithTag("field-帳簿名").performScrollTo().assertTextEquals("我的外币日常")
        ui.onNodeWithTag("field-月予算（任意）").performScrollTo().assertTextEquals("68000")
        ui.onNodeWithTag("header-book").assertDoesNotExist()
        ui.onNodeWithTag("setup-back-link").performScrollTo().performClick()
        ui.onNodeWithTag("setup-start-button").performScrollTo().performClick()
        ui.onNodeWithTag("field-帳簿名").performScrollTo().assertTextEquals("我的外币日常")
        ui.onNodeWithTag("field-月予算（任意）").performScrollTo().assertTextEquals("68000")
        runBlocking{assertTrue(repo.books.first().isEmpty())}
        ui.onNodeWithTag("setup-next-button").performScrollTo().performClick()
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.setupStep==2&&!vm.busy.value};ui.onNodeWithTag("setup-next-button").performScrollTo().performClick()
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.setupStep==3&&!vm.busy.value};ui.onNodeWithTag("setup-next-button").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("setup-finish-button").fetchSemanticsNodes().isNotEmpty()};ui.onNodeWithTag("setup-finish-button").performScrollTo().performClick()
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.initialized==true}
        runBlocking{
            val b=repo.books.first().single();val saved=repo.snapshot(b).first()
            assertEquals("我的外币日常",b.name);assertEquals(68000L,b.budgetMinor)
            assertEquals("objects",b.theme);assertEquals("ja",b.language)
            assertTrue(saved.accounts.isEmpty());assertTrue(saved.categories.isEmpty());assertTrue(saved.events.isEmpty())
        }
    }
    @Test fun emptyBookCategoryFirstAndCreateAccountWithoutLosingEntry() {
        waitTag("setup-start-button");ui.onNodeWithTag("setup-start-button").performScrollTo().performClick()
        ui.onNodeWithTag("field-账本名称").performTextReplacement("我的日常")
        setupNextAfterTyping()
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.setupStep==2&&!vm.busy.value};ui.onNodeWithTag("setup-next-button").performScrollTo().performClick()
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.setupStep==3&&!vm.busy.value};ui.onNodeWithTag("setup-next-button").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("setup-finish-button").fetchSemanticsNodes().isNotEmpty()};ui.onNodeWithTag("setup-finish-button").performScrollTo().performClick()
        ui.onAllNodesWithText("记一笔").onLast().performClick()
        tap("创建第一个分类")
        ui.onNodeWithTag("field-分类名称").performTextInput("餐饮")
        tap("创建并使用")
        ui.waitUntil(10000){ui.onAllNodesWithTag("field-金额 · JPY").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("field-金额 · JPY").performTextInput("680")
        ui.onNodeWithTag("field-商户").performTextInput("喫茶と余白")
        tap("添加第一个账户")
        ui.onNodeWithTag("field-账户名称").performTextInput("随身现金")
        ui.onNodeWithTag("field-期初余额").performTextReplacement("10000")
        tap("保存账户")
        ui.entryAction("entry-save-button")
        ui.waitUntil(10000){!vm.busy.value && vm.entry.value?.accountId!=null}
        ui.entryAction("entry-save-button").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("ledger-search").fetchSemanticsNodes().isNotEmpty()}
        runBlocking {
            val b=repo.books.first().single();val s=repo.snapshot(b).first()
            assertTrue(b.initialized);assertEquals(1,s.categories.size)
            assertEquals("喫茶と余白",s.visibleEvents.single().merchant)
            assertEquals(680L,s.visibleEvents.single().amountMinor)
            assertEquals(9320L,s.balance(s.accounts.single()))
            assertNull(s.draft)
        }
    }
    @Test fun foreignEntryEditsKeepOriginalAndAccountAmountsAcrossThemesAndLanguages() {
        for((theme,language) in testLooks(this@EntryFlowTest)) {
            val pair=runBlocking {
                val book=repo.createBook("外币 $theme $language",Currency.JPY,theme,language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"信用卡",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-09-01")
                val category=repo.saveCategory(book,"购物",EntryKind.EXPENSE,null)
                val event=repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,originalCurrency=Currency.USD,amount="100",accountAmount="15000",date="2026-09-10"))
                vm.preferences.select(book)
                repo.snapshot(repo.dao.book(book)!!).first() to event
            }
            val snapshot=pair.first
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==snapshot.book.id}
            ui.runOnIdle{vm.editEntry(snapshot,snapshot.events.first{it.id==pair.second})}
            val amountTag=if(language=="ja")"field-計上額 · JPY" else "field-入账金额 · JPY"
            val originalTag=if(language=="ja")"field-金額 · USD" else "field-金额 · USD"
            ui.waitUntil(10000){ui.onAllNodesWithTag(originalTag).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag(originalTag).performScrollTo().assertTextEquals("100.00")
            ui.onNodeWithTag(amountTag).performScrollTo().assertTextEquals("15000")
            refundTarget(ui.onNode(hasTestTag("currency-entry-note") and hasAnyDescendant(hasTestTag("entry-account-amount"))))
            refundShot("$theme-$language-currency-entry-note",false)
            manualRate()
            val rateLabel=if(language=="ja")"レート" else "汇率"
            ui.onNodeWithTag("field-$rateLabel").performScrollTo().performTextReplacement("152")
            ui.press("manual-rate-save")
            ui.waitUntil(10000){ui.onAllNodesWithTag(amountTag).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag(amountTag).performScrollTo().assertTextEquals("15000")
            manualRate()
            ui.onNodeWithTag("field-$rateLabel").performScrollTo().performTextReplacement("150")
            ui.press("manual-rate-estimate")
            ui.press("manual-rate-save")
            ui.waitUntil(10000){ui.onAllNodesWithTag(amountTag).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag(amountTag).performScrollTo().assertTextEquals("15000").performTextReplacement("15100")
            refundTarget(ui.onNodeWithTag("entry-settlement-confirmed")).assertIsOff().performClick().assertIsOn()
            ui.entryAction("entry-save-button")
            refundShot("$theme-$language-foreign-entry-footer",false)
            ui.entryAction("entry-save-button").performClick()
            val confirmLabel=if(language=="ja")"確認して保存" else "确认并保存"
            waitFor(confirmLabel)
            refundTarget(ui.onNode(hasText(confirmLabel) and hasClickAction()))
            refundShot("$theme-$language-foreign-review-footer",false)
            refundTap(if(language=="ja")"戻って修正"else"返回修改")
            assertEquals("15100",vm.entry.value!!.accountAmount)
            assertEquals("100.00",vm.entry.value!!.amount)
            assertEquals(15000L,runBlocking{repo.snapshot(repo.dao.book(snapshot.book.id)!!).first()}.balance(snapshot.accounts.single()))
            ui.entryAction("entry-save-button").performClick()
            tap(confirmLabel)
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val result=runBlocking{repo.snapshot(repo.dao.book(snapshot.book.id)!!).first()}
            assertEquals(pair.second,result.events.single().id)
            assertEquals(10000L,result.events.single().amountMinor)
            assertEquals("USD",result.events.single().currency)
            assertEquals(15100L,result.balance(result.accounts.single()))
            assertEquals("150",result.settlements.single().manualRate)
        }
    }

    /** The rate row folds its actions while an estimate is possible; a confirmed amount shows the manual entry directly. */
    private fun manualRate() {
        if(ui.onAllNodesWithTag("entry-manual-rate").fetchSemanticsNodes().isEmpty())refundTarget(ui.onNodeWithTag("rate-row-toggle")).performClick()
        refundTarget(ui.onNodeWithTag("entry-manual-rate")).performClick()
    }
    private fun refundTarget(node:SemanticsNodeInteraction):SemanticsNodeInteraction {
        ui.waitUntil(10000){!vm.busy.value};node.performScrollTo();ui.waitForIdle()
        if(ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().size==1) {
            val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            val header=ui.onNodeWithTag("sheet-header").getUnclippedBoundsInRoot().bottom.value
            val top=node.getUnclippedBoundsInRoot().top.value
            if(top<header+8)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-(header+8-top)*density)}
            ui.waitForIdle();val bottom=node.getUnclippedBoundsInRoot().bottom.value
            val viewport=ui.onNodeWithTag("sheet-scroll").getUnclippedBoundsInRoot().bottom.value
            if(bottom>viewport)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,(bottom-viewport+8)*density)}
        }
        ui.waitForIdle();return node
    }
    private fun refundTap(text:String){ui.waitUntil(10000){ui.onAllNodes(hasText(text) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value};refundTarget(ui.onNode(hasText(text) and hasClickAction())).performClick()}
    private fun refundField(label:String,value:String) {
        val node=refundTarget(ui.onNodeWithTag("field-$label"));node.performClick();node.performTextReplacement(value)
        if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
    }
    private fun refundShot(name:String,reset:Boolean=true) {
        if (!visualEnabled()) return
        if(reset)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
        ui.waitForIdle()
        val root=InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)!!
        val file=File(root,"phase-b-p08/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
        val automation=InstrumentationRegistry.getInstrumentation().uiAutomation;automation.waitForIdle(300,5000)
        val screen=automation.takeScreenshot();File(file.parentFile,"$name-screen.png").outputStream().use{screen.compress(Bitmap.CompressFormat.PNG,100,it)};screen.recycle()
    }
    @Test fun cardRefundKeepsItsPlusSignInLedgerAndAccountHistory() {
        for((theme,language) in testLooks(this)) {
            val (book,card,purchase,refund)=runBlocking {
                val b=repo.createBook("返金",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val account=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                val category=repo.saveCategory(b,"交通",EntryKind.EXPENSE,null)
                val original=repo.saveEntry(b,EntryDraft(accountId=account,categoryId=category,amount="8000",date="2026-10-12",merchant="旅行社"))
                val amount=Money(Currency.JPY,5640)
                val returned=repo.saveRefund(b,RefundInput(original,amount,account,amount,amount,"2026-10-15",true))
                vm.preferences.select(b)
                listOf(b,account,original,returned)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            fun checkRows() {
                ui.onNodeWithTag("event-$refund").assertTextContains("+¥5,640")
                ui.onNodeWithTag("event-$purchase").assertTextContains("−¥8,000")
            }
            ui.runOnIdle{vm.navigate("ledger")}
            ui.revealOnPage("event-$purchase")
            checkRows()
            refundShot("$theme-$language-refund-ledger",false)
            ui.runOnIdle{vm.openAccountPage(card,"rules")}
            waitTag("account-all-records")
            ui.onNodeWithTag("event-$purchase").performScrollTo()
            checkRows()
            refundShot("$theme-$language-refund-recent",false)
            ui.onNodeWithTag("account-all-records").performScrollTo().performClick()
            ui.revealOnPage("event-$purchase")
            checkRows()
        }
    }

    @Test fun pendingRefundActualConfirmationAndRemainingRefundAcrossThemesAndLanguages() {
        for((theme,language) in testLooks(this@EntryFlowTest)) {
            val ja=language=="ja"
            fun text(zh:String,jp:String)=if(ja)jp else zh
            val initial=runBlocking {
                val book=repo.createBook("返金 $theme $language",Currency.JPY,theme,language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"信用卡",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-09-01")
                val category=repo.saveCategory(book,"购物",EntryKind.EXPENSE,null)
                repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,originalCurrency=Currency.USD,amount="100",accountAmount="15000",date="2026-09-10",merchant="Refund shop"))
                vm.preferences.select(book)
                repo.snapshot(repo.dao.book(book)!!).first()
            }
            val book=initial.book.id
            val original=initial.events.single()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("ledger")}
            ui.revealOnPage("event-${original.id}").performClick()
            ui.entryAction("record-refund-button").performClick()
            refundField(text("退款金额","返金額")+" · USD","40.00")
            refundField(text("实际到账","実際の入金額")+" · JPY","5920")
            ui.onNode(hasText("¥5,920") and hasAnyAncestor(hasTestTag("refund-base-fact"))).assertExists()
            ui.onNodeWithTag("refund-base-amount").assertDoesNotExist()
            refundTarget(ui.onNodeWithTag("refund-confirmed")).assertIsOn().performClick().assertIsOff()
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")refundField(text("预计到账","入金見込額")+" · JPY","5920")
            ui.onNodeWithTag("refund-source").performScrollTo()
            if(InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration.fontScale==1f) {
                val box=ui.onNodeWithTag("refund-source").getUnclippedBoundsInRoot()
                val expected=when(theme){"magazine"->126.2f;"journal"->134.2f;else->130.2f}
                assertEquals(expected,(box.bottom-box.top).value,1f)
            }
            refundShot("$theme-$language-refund-form")
            ui.entryAction("entry-save-button")
            refundShot("$theme-$language-refund-form-footer",false)
            ui.entryAction("entry-save-button").performClick()
            waitFor(text("确认并保存","確認して保存"))
            refundShot("$theme-$language-refund-preview")
            refundTarget(ui.onNode(hasText(text("确认并保存","確認して保存")) and hasClickAction()))
            refundShot("$theme-$language-refund-review-footer",false)
            refundTap(text("返回修改","戻って修正"))
            assertEquals("40.00",vm.entry.value!!.amount);assertEquals("5920",vm.entry.value!!.accountAmount)
            assertEquals(1,runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}.events.size)
            ui.entryAction("entry-save-button").performClick()
            refundTap(text("确认并保存","確認して保存"))
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val pending=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(15000L,pending.monthExpense("2026-09"))
            assertEquals(15000L,pending.balance(pending.accounts.single()))
            val refund=pending.visibleEvents.first{it.kind==EntryKind.REFUND.name}
            ui.revealOnPage("event-${original.id}").performClick()
            val historyRow=ui.onNode(hasTestTag("event-${refund.id}") and hasAnyAncestor(hasTestTag("refund-history")))
            refundTarget(historyRow).assertTextContains("+¥5,920",substring=true).assertTextContains("US$40.00",substring=true).assertTextContains(text("待到账","未入金"),substring=true).assertTextContains("信用卡",substring=true)
            refundShot("$theme-$language-refund-history-pending",false)
            historyRow.performClick()
            ui.entryAction("record-confirm-button").performClick()
            ui.entryAction("entry-save-button").performClick()
            refundTap(text("确认并保存","確認して保存"))
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val actual=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(9080L,actual.monthExpense("2026-09"))
            assertEquals(2,actual.visibleEvents.size)
            assertEquals(refund.id,actual.visibleEvents.first{it.kind==EntryKind.REFUND.name}.id)
            ui.revealOnPage("event-${original.id}").performClick()
            val actualHistory=ui.onNode(hasTestTag("event-${refund.id}") and hasAnyAncestor(hasTestTag("refund-history")))
            refundTarget(actualHistory).assertTextContains(text("已到账","入金済"),substring=true).assertTextContains("+¥5,920",substring=true)
            refundShot("$theme-$language-refund-history-actual",false)
            ui.entryAction("record-edit-button");refundShot("$theme-$language-detail-actions",false)
            ui.entryAction("record-refund-button").performClick()
            refundField(text("实际到账","実際の入金額")+" · JPY","8880")
            ui.entryAction("entry-save-button").performClick()
            refundTap(text("确认并保存","確認して保存"))
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val complete=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(200L,complete.monthExpense("2026-09"))
            assertEquals(0L,complete.monthExpense("2026-10"))
            assertEquals(200L,complete.balance(complete.accounts.single()))
            ui.revealOnPage("event-${original.id}").performClick()
            val rows=ui.onAllNodes(hasTestTag("event-${refund.id}") and hasAnyAncestor(hasTestTag("refund-history")))
            rows.assertCountEquals(1)
            refundTarget(rows[0])
            refundShot("$theme-$language-refund-history-complete",false)
        }
    }

    @Test fun refundToAnotherCurrencyKeepsOriginalAccountAndStatisticalAmountsSeparate(){
        for((theme,language) in testLooks(this@EntryFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("三通貨 $theme $language",Currency.JPY,theme,language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val card=repo.saveAccount(book,"カードJPY",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-09-01")
                val bank=repo.saveAccount(book,"返金銀行CNY",AccountType.BANK,Currency.CNY,Money(Currency.CNY,0),"2026-09-01")
                val category=repo.saveCategory(book,"買い物",EntryKind.EXPENSE,null)
                val event=repo.saveEntry(book,EntryDraft(accountId=card,categoryId=category,originalCurrency=Currency.USD,amount="100",accountAmount="15000",date="2026-09-10",merchant="Refund shop"))
                vm.preferences.select(book);listOf(book,event,bank,card)
            }
            val book=ids[0];val original=ids[1];val bank=ids[2];val card=ids[3]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("ledger")}
            ui.revealOnPage("event-$original").performClick()
            ui.entryAction("record-refund-button").performClick()
            refundTarget(ui.onNodeWithTag("select-trigger-"+text("到账账户","入金口座"))).performClick()
            refundTap("返金銀行CNY")
            refundField(text("退款金额","返金額")+" · USD","10.00")
            refundField(text("实际到账","実際の入金額")+" · CNY","71.50")
            val base=text("冲减 2026-09 支出","2026-09 の支出から控除")+" · JPY"
            ui.onNodeWithTag("field-$base").assert(hasSetTextAction())
            refundField(base,"1420")
            assertEquals("71.50",vm.entry.value!!.accountAmount)
            refundShot("$theme-$language-three-currency-form")
            ui.entryAction("entry-save-button").performClick()
            refundTap(text("确认并保存","確認して保存"))
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val saved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            val refund=saved.events.single{it.kind==EntryKind.REFUND.name}
            assertEquals("USD",refund.currency);assertEquals(1000L,refund.amountMinor);assertEquals(1420L,refund.baseMinor)
            assertEquals(7150L,saved.balance(saved.accounts.single{it.id==bank}))
            assertEquals(15000L,saved.balance(saved.accounts.single{it.id==card}))
            assertEquals(13580L,saved.monthExpense("2026-09"));assertEquals(0L,saved.monthExpense("2026-10"));assertEquals(2,saved.events.size)
        }
    }

    @Test fun refundEditAndOriginalRemovalPreviewRestoreTheirSameGroup(){
        for((theme,language) in testLooks(this@EntryFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("退款关联 $theme $language",Currency.JPY,theme,language);repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val card=repo.saveAccount(book,"返金カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-09-01")
                val category=repo.saveCategory(book,"购物",EntryKind.EXPENSE,null)
                val original=repo.saveEntry(book,EntryDraft(accountId=card,categoryId=category,originalCurrency=Currency.USD,amount="100",accountAmount="15000",date="2026-09-10",merchant="Refund lifecycle"))
                val arrived=repo.saveRefund(book,RefundInput(original,Money(Currency.USD,4000),card,Money(Currency.JPY,5920),Money(Currency.JPY,5920),"2026-10-01",true))
                val pending=repo.saveRefund(book,RefundInput(original,Money(Currency.USD,2000),card,Money(Currency.JPY,3000),Money(Currency.JPY,3000),"2026-10-03",false))
                vm.preferences.select(book);listOf(book,card,original,arrived,pending)
            }
            val book=ids[0];val card=ids[1];val original=ids[2];val arrived=ids[3];val pending=ids[4]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("ledger")}
            ui.revealOnPage("event-$arrived").performClick()
            ui.entryAction("record-edit-button").performClick()
            refundField(text("退款金额","返金額")+" · USD","35.00")
            refundField(text("实际到账","実際の入金額")+" · JPY","5180")
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entryReview.value!=null&&!vm.busy.value}
            assertEquals(9080L,vm.entryReview.value!!.originalNetBefore);assertEquals(9820L,vm.entryReview.value!!.originalNetAfter)
            ui.onAllNodesWithText("¥9,080 → ¥9,820")[0].assertExists()
            refundShot("$theme-$language-lifecycle-edit-review")
            refundTap(text("确认并保存","確認して保存"))
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            fun snapshot()=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            val edited=snapshot()
            assertEquals(3500L,edited.events.single{it.id==arrived}.amountMinor);assertEquals(3,edited.events.size)
            assertEquals(9820L,edited.monthExpense("2026-09"));assertEquals(9820L,edited.balance(edited.accounts.single{it.id==card}));assertEquals(0L,edited.monthExpense("2026-10"))
            ui.revealOnPage("event-$original").performClick()
            refundTap(text("移至回收站","ごみ箱に移動"))
            ui.onNodeWithTag("refund-lifecycle").assertExists()
            ui.onNodeWithText("2026-10-01 · US$35.00").assertExists();ui.onNodeWithText("2026-10-03 · US$20.00").assertExists()
            refundShot("$theme-$language-lifecycle-delete-review")
            ui.onNodeWithTag("sheet-close").performClick()
            assertEquals(3,snapshot().visibleEvents.size)
            refundTap(text("移至回收站","ごみ箱に移動"));refundTarget(ui.onNodeWithTag("confirm-entry-lifecycle")).performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.visibleEvents?.isEmpty()==true&&!vm.busy.value}
            val removed=snapshot();assertEquals(0L,removed.balance(removed.accounts.single{it.id==card}));assertEquals(0L,removed.monthExpense("2026-09"))
            ui.runOnIdle{vm.navigate("trash")};ui.waitForIdle()
            ui.onNodeWithTag("trash-$original").assertExists();ui.onNodeWithTag("trash-$arrived").assertDoesNotExist();ui.onNodeWithTag("trash-$pending").assertDoesNotExist()
            ui.onNodeWithTag("trash-$original").performScrollTo().performClick()
            ui.onNodeWithText(text("同时恢复关联退款","関連する返金も復元")).assertExists()
            ui.onNodeWithTag("restore-$original").performScrollTo()
            if (visualEnabled()) {
            val context=InstrumentationRegistry.getInstrumentation().targetContext
            val file=File(context.getExternalFilesDir(null),"phase-b-p08/$theme-$language-lifecycle-trash-screen.png")
            val auto=InstrumentationRegistry.getInstrumentation().uiAutomation;auto.waitForIdle(300,5000);val image=auto.takeScreenshot();file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()
            }
            ui.onNodeWithTag("restore-$original").performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("confirm-entry-lifecycle").fetchSemanticsNodes().isNotEmpty()}
            refundTarget(ui.onNodeWithTag("confirm-entry-lifecycle")).performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.visibleEvents?.size==3&&!vm.busy.value}
            val restored=snapshot()
            assertEquals(setOf(original,arrived,pending),restored.visibleEvents.map{it.id}.toSet());assertEquals(2,restored.postings.size);assertEquals(3,restored.storedPostings.size)
            assertEquals(9820L,restored.monthExpense("2026-09"));assertEquals(0L,restored.monthExpense("2026-10"));assertEquals(9820L,restored.balance(restored.accounts.single{it.id==card}))
            assertFalse(restored.settlements.single{it.eventId==pending}.confirmed)
            ui.runOnIdle{vm.navigate("ledger")}
            ui.revealOnPage("event-$arrived").performClick()
            refundTap(text("移至回收站","ごみ箱に移動"))
            ui.onNodeWithTag("refund-lifecycle").assertDoesNotExist()
            refundTarget(ui.onNodeWithTag("confirm-entry-lifecycle")).performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.visibleEvents?.size==2&&!vm.busy.value}
            assertEquals(setOf(original,pending),snapshot().visibleEvents.map{it.id}.toSet())
            assertEquals(15000L,snapshot().monthExpense("2026-09"))
            ui.runOnIdle{vm.navigate("trash")};ui.waitForIdle()
            ui.onNodeWithTag("trash-$arrived").performScrollTo().performClick()
            ui.onNodeWithTag("restore-$arrived").performScrollTo().assertIsEnabled().performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("confirm-entry-lifecycle").fetchSemanticsNodes().isNotEmpty()}
            refundTarget(ui.onNodeWithTag("confirm-entry-lifecycle")).performClick()
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.visibleEvents?.size==3&&!vm.busy.value}
            val individuallyRestored=snapshot()
            assertEquals(9820L,individuallyRestored.monthExpense("2026-09"));assertEquals(9820L,individuallyRestored.balance(individuallyRestored.accounts.single{it.id==card}));assertEquals(3,individuallyRestored.events.size)
        }
    }

}

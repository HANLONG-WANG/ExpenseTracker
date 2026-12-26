package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import kotlinx.serialization.encodeToString
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*

@RunWith(AndroidJUnit4::class)
class TransferFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    @Before fun open() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        runBlocking{testPreferences.preferences.setAutomaticReferenceRates(false)}
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-14T00:00:00Z"),ZoneOffset.UTC));vm=AppViewModel(repo,testPreferences.preferences,testReferenceRates(testPreferences.preferences,repo.clock))
        ui.setContent{NativeApp(vm)}
    }
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    private fun target(node:SemanticsNodeInteraction):SemanticsNodeInteraction {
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
    private fun tap(text:String) {
        ui.waitUntil(10000){ui.onAllNodes(hasText(text) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
        target(ui.onNode(hasText(text) and hasClickAction())).performClick()
    }
    private fun field(label:String,value:String) {
        val node=target(ui.onNodeWithTag("field-$label"));node.performClick();node.performTextReplacement(value)
        if(InstrumentationRegistry.getArguments().getString("realIme")=="true")ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
    }
    private fun choose(label:String,index:Int){target(ui.onNodeWithTag("select-trigger-$label")).performClick();target(ui.onNodeWithTag("select-option-$label-$index")).performClick()}
    private fun dateField(label:String)=ui.onNode(hasClickAction() and hasAnyDescendant(hasTestTag("date-icon-$label")),useUnmergedTree=true)
    private fun toggle(side:String)=target(ui.onNodeWithTag("transfer-$side-confirmed")).performClick()
    private fun openFee()=target(ui.onNodeWithTag("transfer-fee-toggle")).performClick()
    private fun openManualRate(){target(ui.onNodeWithTag("rate-row-toggle")).performClick();target(ui.onNodeWithTag("entry-manual-rate")).performClick()}
    private fun preview(language:String){ui.entryAction("entry-save-button").assert(hasText(if(language=="ja")"確認して保存" else "预览并保存",substring=true)).performClick();ui.waitUntil(10000){vm.entryReview.value!=null&&!vm.busy.value}}
    private fun confirm(){target(ui.onNodeWithTag("entry-review-confirm")).performClick();ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}}
    private fun date(label:String,date:String,previous:Boolean=false,language:String) {
        target(dateField(label)).performClick();ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
        if(previous)target(ui.onNodeWithContentDescription(if(language=="ja")"前の月"else"上一月")).performClick()
        target(ui.onNodeWithContentDescription(date)).performClick()
    }
    private fun shot(name:String,reset:Boolean=true) {
        if (!visualEnabled()) return
        if(reset)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)};ui.waitForIdle()
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File(context.getExternalFilesDir(null),"phase-b-p09/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
        val auto=InstrumentationRegistry.getInstrumentation().uiAutomation;auto.waitForIdle(300,5000);val screen=auto.takeScreenshot()
        File(file.parentFile,"$name-screen.png").outputStream().use{screen.compress(Bitmap.CompressFormat.PNG,100,it)};screen.recycle()
    }
    @Test fun accountShortcutTransitConfirmationAndOriginalIdEditInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@TransferFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val setup=runBlocking {
                val book=repo.createBook("换汇 $theme $language",Currency.JPY,theme,language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val from=repo.saveAccount(book,"银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-09-01")
                val to=repo.saveAccount(book,"人民币",AccountType.BANK,Currency.CNY,Money(Currency.CNY,0),"2026-09-01")
                vm.preferences.select(book)
                Triple(book,from,to)
            }
            val (book,source,target)=setup
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("accounts")}
            ui.onNodeWithTag("account-$source").performScrollTo().performClick()
            ui.onNodeWithTag("account-detail-transfer").performScrollTo().performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("transfer-form").fetchSemanticsNodes().isNotEmpty()}
            assertEquals(source,vm.entry.value!!.accountId)
            assertTrue(vm.entry.value!!.fromConfirmed);assertFalse(vm.entry.value!!.toConfirmed)
            val outAmount=text("转出金额","出金額")+" · JPY";val inAmount=text("到账金额","入金額")+" · CNY";val rate=text("手填汇率","手入力レート")+" · 1 JPY = CNY"
            openManualRate();field(rate,"0.05")
            field(outAmount,"30000")
            ui.onNodeWithTag("field-$inAmount").performScrollTo().assertTextEquals("1500.00")
            field(rate,"0.06")
            ui.onNodeWithTag("field-$inAmount").performScrollTo().assertTextEquals("1800.00")
            field(rate,"0.05")
            shot("$theme-$language-transfer-estimate",false)
            openFee();field(text("手续费金额","手数料の金額")+" · JPY","750")
            ui.waitUntil(10000){vm.entry.value?.toAmount=="1462.50"&&!vm.busy.value}
            target(ui.onNodeWithTag("select-trigger-"+text("费用币种","手数料通貨")))
            shot("$theme-$language-fee-grid",false)
            target(dateField(text("转出日","出金日"))).performClick()
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
            target(dateField(text("预计到账日","入金予定日"))).performClick()
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
            target(dateField(text("预计到账日","入金予定日"))).performClick()
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(0)
            shot("$theme-$language-transfer-form")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")field(text("名称","名称"),"FX footer")
            preview(language)
            ui.onNodeWithText(text("确认变化","変更内容を確認")).assertExists()
            ui.onNodeWithText("银行 · ¥30,000").assertExists();ui.onNodeWithText("人民币 · CN¥1,462.50").assertExists()
            ui.onNodeWithText(text("原币金额","原通貨額")).assertDoesNotExist()
            ui.onNodeWithText(text("入账日期","計上日")).assertDoesNotExist()
            ui.onNodeWithText(text("原预计到账","元の入金見込み")).assertDoesNotExist()
            shot("$theme-$language-transfer-review")
            target(ui.onNodeWithTag("entry-review-confirm"))
            shot("$theme-$language-transfer-review-footer",false)
            tap(text("返回修改","戻って修正"))
            assertEquals("30000",vm.entry.value!!.amount);assertEquals("1462.50",vm.entry.value!!.toAmount)
            val before=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertTrue(before.events.isEmpty());assertEquals(100000L,before.balance(before.accounts.first{it.id==source}))
            preview(language);confirm()
            val transit=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(70000L,transit.balance(transit.accounts.first{it.id==source}))
            assertEquals(0L,transit.balance(transit.accounts.first{it.id==target}))
            assertEquals(1,transit.inTransitTransfers().size)
            val event=transit.visibleEvents.single()
            ui.revealOnPage("event-${event.id}").performClick()
            ui.entryAction("record-edit-button").performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("transfer-form").fetchSemanticsNodes().isNotEmpty()}
            toggle("to")
            field(inAmount,"1440.00")
            ui.onNodeWithTag("field-$outAmount").performScrollTo().assertTextEquals("30000")
            preview(language)
            ui.onNodeWithText("人民币 · CN¥1,440.00").assertExists()
            ui.onNodeWithText(text("原预计到账","元の入金見込み")).assertExists()
            ui.onNodeWithText("CN¥1,462.50").assertExists()
            ui.onNodeWithText("银行 · ¥30,000").assertExists()
            shot("$theme-$language-transfer-actual-review")
            confirm()
            val actual=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(event.id,actual.visibleEvents.single().id)
            assertEquals(70000L,actual.balance(actual.accounts.first{it.id==source}))
            assertEquals(144000L,actual.balance(actual.accounts.first{it.id==target}))
            assertEquals(146250L,actual.transfers.single().expectedToMinor)
            assertTrue(actual.inTransitTransfers().isEmpty());assertEquals(2,actual.postings.size)
            assertEquals(750L,actual.monthExpense(actual.expenseComponents.single().date.take(7)))
            ui.runOnIdle{vm.navigate("accounts")}
            ui.onNodeWithTag("account-$target").performScrollTo().performClick()
            ui.revealOnPage("event-${event.id}").assertExists()
            ui.onNodeWithText("+CN¥1,440.00").assertExists()
        }
    }
    @Test fun missingRecipientDoesNotInferCurrencyOrAmountBeforeThePairIsKnown(){
        for((theme,language) in testLooks(this@TransferFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val book=runBlocking {
                val id=repo.createBook("未選択 $theme $language",Currency.JPY,theme,language);repo.updateBook(repo.dao.book(id)!!.copy(initialized=true))
                repo.saveAccount(id,"出金JPY",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-09-01");vm.preferences.select(id);id
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.startTransfer((vm.state.value as AppState.Ready).snapshot!!)}
            field(text("转出金额","出金額")+" · JPY","10000")
            assertEquals("",vm.entry.value!!.toAmount)
            ui.onNodeWithTag("field-"+text("到账金额","入金額")+" · —").assertExists()
            val incoming=runBlocking{repo.saveAccount(book,"入金CNY",AccountType.BANK,Currency.CNY,Money(Currency.CNY,0),"2026-09-01")}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.accounts?.size==2&&!vm.busy.value}
            choose(text("转入账户","入金口座"),0)
            assertEquals(incoming,vm.entry.value!!.toAccountId);assertEquals("10000",vm.entry.value!!.amount)
            openManualRate();field(text("手填汇率","手入力レート")+" · 1 JPY = CNY","0.05")
            ui.waitUntil(10000){vm.entry.value?.toAmount=="500.00"&&!vm.busy.value}
            ui.runOnIdle{vm.leaveEntry(book,false,"ledger")}
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            assertTrue(runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}.events.isEmpty())
        }
    }
    @Test fun sameCurrencyTransfersKeepSeparateDatesAndCountIncludedOrSeparateFeesOnce(){
        for((theme,language) in testLooks(this@TransferFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("振替 $theme $language",Currency.JPY,theme,language);repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val from=repo.saveAccount(book,"出金JPY",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-09-01")
                val to=repo.saveAccount(book,"入金JPY",AccountType.CASH,Currency.JPY,Money(Currency.JPY,0),"2026-09-01")
                val fee=repo.saveAccount(book,"費用JPY",AccountType.BANK,Currency.JPY,Money(Currency.JPY,2500),"2026-09-01")
                vm.preferences.select(book);listOf(book,from,to,fee)
            }
            val book=ids[0];val from=ids[1];val to=ids[2];val fee=ids[3]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            fun start(){ui.runOnIdle{val s=(vm.state.value as AppState.Ready).snapshot!!;vm.startTransfer(s,from)};val s=(vm.state.value as AppState.Ready).snapshot!!;choose(text("转入账户","入金口座"),s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt&&it.id!=from}.indexOfFirst{it.id==to})}
            start()
            field(text("转出金额","出金額")+" · JPY","10000")
            ui.onNodeWithTag("transfer-arrival").assertExists();ui.onNodeWithTag("rate-row-toggle").assertDoesNotExist()
            openFee();field(text("手续费金额","手数料の金額")+" · JPY","600")
            ui.waitUntil(10000){vm.entry.value?.toAmount=="9400"&&!vm.busy.value}
            assertTrue(vm.entry.value!!.fromConfirmed);assertTrue(vm.entry.value!!.toConfirmed)
            date(text("到账日","入金日"),"2026-10-02",false,language);date(text("转出日","出金日"),"2026-09-30",true,language)
            shot("$theme-$language-same-currency")
            preview(language);confirm()
            val first=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(90000L,first.balance(first.accounts.single{it.id==from}));assertEquals(9400L,first.balance(first.accounts.single{it.id==to}))
            assertEquals(600L,first.monthExpense("2026-09"));assertEquals(0L,first.monthExpense("2026-10"))
            assertEquals("2026-09-30",first.transfers.single().fromDate);assertEquals("2026-10-02",first.transfers.single().toDate)
            start();field(text("转出金额","出金額")+" · JPY","2000")
            openFee();field(text("手续费金额","手数料の金額")+" · JPY","300")
            choose(text("手续费如何扣收","手数料の扱い"),2)
            choose(text("另扣手续费的账户","別途手数料の口座"),first.accounts.filter{it.active}.indexOfFirst{it.id==fee})
            date(text("到账日","入金日"),"2026-10-02",false,language);date(text("手续费预计扣收日","手数料の引落予定日"),"2026-10-02",false,language)
            date(text("转出日","出金日"),"2026-09-30",true,language)
            shot("$theme-$language-three-dates",false)
            target(ui.onNodeWithTag("toggle-"+text("手续费已扣收","手数料は引落済み"))).performClick()
            preview(language);confirm()
            val second=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(88000L,second.balance(second.accounts.single{it.id==from}));assertEquals(11400L,second.balance(second.accounts.single{it.id==to}));assertEquals(2200L,second.balance(second.accounts.single{it.id==fee}))
            assertEquals(600L,second.monthExpense("2026-09"));assertEquals(300L,second.monthExpense("2026-10"));assertEquals(2,second.events.size);assertEquals(5,second.postings.size)
            // One amount between two accounts of the same currency needs no preview.
            start();field(text("转出金额","出金額")+" · JPY","1000")
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val direct=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(87000L,direct.balance(direct.accounts.single{it.id==from}));assertEquals(12400L,direct.balance(direct.accounts.single{it.id==to}));assertEquals(3,direct.events.size)
        }
    }

    @Test fun plannedArrivalFirstAndRepeatedConfirmationKeepOneEventAndArrivalFee(){
        for((theme,language) in testLooks(this@TransferFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("先到账 $theme $language",Currency.JPY,theme,language);repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val from=repo.saveAccount(book,"出金JPY",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-09-01")
                val to=repo.saveAccount(book,"入金JPY",AccountType.CASH,Currency.JPY,Money(Currency.JPY,0),"2026-09-01")
                vm.preferences.select(book);listOf(book,from,to)
            }
            val book=ids[0];val from=ids[1];val to=ids[2]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.startTransfer((vm.state.value as AppState.Ready).snapshot!!,from)}
            field(text("转出金额","出金額")+" · JPY","10000")
            openFee();field(text("手续费金额","手数料の金額")+" · JPY","600")
            choose(text("手续费如何扣收","手数料の扱い"),1)
            ui.waitUntil(10000){vm.entry.value?.toAmount=="9400"&&!vm.busy.value}
            toggle("from");toggle("to")
            date(text("预计到账日","入金予定日"),"2026-10-02",false,language);date(text("预计转出日","出金予定日"),"2026-09-30",true,language)
            ui.entryAction("entry-save-button").assert(hasText(text("预览并保存为计划","予定を確認して保存"),substring=true))
            shot("$theme-$language-planned-state")
            preview(language)
            ui.onNodeWithTag("entry-review-confirm").assert(hasText(text("保存为计划","予定として保存")))
            confirm()
            fun snapshot()=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            val planned=snapshot();val eventId=planned.events.single().id
            assertEquals(100000L,planned.balance(planned.accounts.single{it.id==from}));assertEquals(0L,planned.balance(planned.accounts.single{it.id==to}))
            assertEquals(0L,planned.monthExpense("2026-10"));assertFalse(planned.transfers.single().fromConfirmed);assertFalse(planned.transfers.single().toConfirmed);assertTrue(planned.postings.isEmpty());assertEquals(2,planned.storedPostings.size)
            fun edit(){ui.revealOnPage("event-$eventId").performClick();ui.entryAction("record-edit-button").performClick();ui.waitUntil(10000){ui.onAllNodesWithTag("transfer-form").fetchSemanticsNodes().isNotEmpty()}}
            edit();toggle("to")
            target(ui.onNodeWithTag("transfer-arrival")).performClick();field(text("到账金额","入金額")+" · JPY","9300")
            shot("$theme-$language-arrival-first-state",false)
            preview(language);confirm()
            val received=snapshot()
            assertEquals(eventId,received.events.single().id);assertEquals(100000L,received.balance(received.accounts.single{it.id==from}));assertEquals(9300L,received.balance(received.accounts.single{it.id==to}))
            assertEquals(600L,received.monthExpense("2026-10"));assertEquals(0L,received.monthExpense("2026-09"));assertEquals(9400L,received.transfers.single().expectedToMinor)
            assertFalse(received.transfers.single().fromConfirmed);assertTrue(received.transfers.single().toConfirmed);assertEquals(1,received.postings.size);assertEquals(2,received.storedPostings.size)
            edit();toggle("from");field(text("转出金额","出金額")+" · JPY","10000")
            shot("$theme-$language-both-confirmed",false)
            preview(language);confirm()
            edit();preview(language);confirm()
            val confirmed=snapshot()
            assertEquals(eventId,confirmed.events.single().id);assertEquals(90000L,confirmed.balance(confirmed.accounts.single{it.id==from}));assertEquals(9300L,confirmed.balance(confirmed.accounts.single{it.id==to}))
            assertEquals(600L,confirmed.monthExpense("2026-10"));assertEquals(0L,confirmed.monthExpense("2026-09"));assertEquals(9400L,confirmed.transfers.single().expectedToMinor)
            assertTrue(confirmed.transfers.single().fromConfirmed);assertTrue(confirmed.transfers.single().toConfirmed);assertEquals(2,confirmed.postings.size);assertEquals(1,confirmed.events.size)
        }
    }

    @Test fun incomingStatementKeepsArrivalAndRequiresPreview() {
        for((theme,language) in testLooks(this@TransferFlowTest)) {
            val seed=runBlocking {
                val book=repo.createBook("转入 $theme $language",Currency.JPY,theme,language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                repo.saveAccount(book,"出金JPY",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-09-01")
                val to=repo.saveAccount(book,"入金JPY",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-09-01")
                val day="2026-10-12"
                val row=StatementRow(repo.id(),day,"in",FileMoney("JPY","1500"),"入金")
                val file=StatementFile("yohaku.statement",1,repo.id(),book,to,"JPY",day,day,"posted_date",true,"銀行",emptyList(),listOf(row))
                val batch=repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(file)))
                vm.preferences.select(book)
                StatementSupplementSeed(book,to,row,EntryKind.TRANSFER,day,day,batchId=batch)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==seed.bookId}
            ui.runOnIdle{vm.startStatementSupplement((vm.state.value as AppState.Ready).snapshot!!,seed)}
            ui.waitUntil(10000){ui.onAllNodesWithTag("transfer-form").fetchSemanticsNodes().isNotEmpty()}
            choose(if(language=="ja")"出金口座" else "转出账户",0)
            ui.onNodeWithTag("transfer-to-confirmed").assertDoesNotExist()
            val draft=vm.entry.value!!
            assertEquals("1500",draft.amount);assertTrue(draft.fromConfirmed&&draft.toConfirmed)
            shot("$theme-$language-incoming-statement")
            preview(language)
            ui.onNodeWithTag("sheet-close").performClick()
            target(ui.onNodeWithTag("unsaved-preview-continue")).performClick()
            confirm()
            val saved=runBlocking{repo.snapshot(repo.dao.book(seed.bookId)!!).first()}
            assertEquals(seed.accountId,saved.transfers.single().toAccountId)
            assertEquals(2,saved.postings.size)
        }
    }

    @Test fun aRecordTurnedIntoATransferOpensAtItsTwoAccounts() {
        for((theme,language) in testLooks(this@TransferFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,eventId)=runBlocking {
                val book=repo.createBook("改为转账 $theme $language",Currency.JPY,theme,language);repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val from=repo.saveAccount(book,"出金JPY",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-09-01")
                repo.saveAccount(book,"入金JPY",AccountType.CASH,Currency.JPY,Money(Currency.JPY,0),"2026-09-01")
                val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
                vm.preferences.select(book);book to repo.saveEntry(book,EntryDraft(accountId=from,categoryId=category,amount="1500",date="2026-10-12",merchant="充值"))
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("ledger")}
            ui.revealOnPage("event-$eventId").performClick();ui.entryAction("record-edit-button").performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("entry-convert-transfer").fetchSemanticsNodes().isNotEmpty()}
            target(ui.onNodeWithTag("entry-convert-transfer")).performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("transfer-form").fetchSemanticsNodes().isNotEmpty()}
            val header=ui.onNodeWithTag("sheet-header").getUnclippedBoundsInRoot().bottom
            for(label in listOf(text("转出账户","出金口座"),text("转入账户","入金口座"))) {
                val account=ui.onNodeWithTag("select-trigger-$label").assertIsDisplayed()
                assertTrue(label,account.getUnclippedBoundsInRoot().top>=header)
            }
            shot("$theme-$language-converted",false)
            ui.runOnIdle{vm.leaveEntry(book,false)};ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
        }
    }

    @Test fun accountHistoryShowsCounterpartyWithLocalAmountsDatesAndArrivalOrder(){
        for((theme,language) in testLooks(this@TransferFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            lateinit var firstDraft:EntryDraft
            val ids=runBlocking {
                val book=repo.createBook("账户流水 $theme $language",Currency.JPY,theme,language);repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val from=repo.saveAccount(book,"来源银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-09-01")
                val to=repo.saveAccount(book,"目标人民币",AccountType.BANK,Currency.CNY,Money(Currency.CNY,0),"2026-09-01")
                firstDraft=EntryDraft(kind=EntryKind.TRANSFER,accountId=from,toAccountId=to,amount="10000",toAmount="500.00",date="2026-09-30",toDate="2026-10-10",fromConfirmed=true,merchant="九月转出")
                val first=repo.commitEntryReview(book,repo.previewEntry(book,firstDraft))!!
                val second=repo.commitEntryReview(book,repo.previewEntry(book,firstDraft.copy(amount="2000",toAmount="100.00",date="2026-10-05",toDate="2026-10-06",toConfirmed=true,merchant="十月转出")))!!
                vm.preferences.select(book);listOf(book,from,to,first,second)
            }
            val book=ids[0];val from=ids[1];val to=ids[2];val first=ids[3];val second=ids[4]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            fun account(id:String){ui.runOnIdle{vm.navigate("accounts")};ui.onNodeWithTag("account-$id").performScrollTo().performClick();ui.waitForIdle()}
            fun pageShot(name:String,top:Boolean=false){
                if (!visualEnabled()) return
                if(top)ui.onNodeWithTag("page-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
                ui.waitForIdle();val context=InstrumentationRegistry.getInstrumentation().targetContext
                val file=File(context.getExternalFilesDir(null),"phase-b-p09/$theme-$language-account-history-$name.png");file.parentFile!!.mkdirs()
                val auto=InstrumentationRegistry.getInstrumentation().uiAutomation;auto.waitForIdle(300,5000);val screen=auto.takeScreenshot()
                file.outputStream().use{screen.compress(Bitmap.CompressFormat.PNG,100,it)};screen.recycle()
            }
            account(from)
            ui.onNodeWithText(text("在途资金 · 尚未计入收款余额","送金中・入金残高に未反映")).assertExists()
            ui.revealOnPage("event-$first");ui.revealOnPage("event-$second")
            ui.onNodeWithTag("event-$second").assert(hasText("目标人民币")).assert(hasText("−¥2,000")).assert(hasText("10.05 · "+text("转账","振替")))
            assertTrue(ui.onNodeWithTag("event-$second").getUnclippedBoundsInRoot().top<ui.onNodeWithTag("event-$first").getUnclippedBoundsInRoot().top)
            pageShot("source-transit",true)
            account(to)
            ui.revealOnPage("event-$second");ui.revealOnPage("event-$first")
            ui.onNodeWithTag("event-$first").assert(hasText("来源银行")).assert(hasText("+CN¥500.00")).assert(hasText("10.10 · "+text("转账","振替"))).assert(hasText(text("在途","送金中")))
            ui.onNodeWithTag("event-$second").assert(hasText("来源银行")).assert(hasText("+CN¥100.00")).assert(hasText("10.06 · "+text("转账","振替")))
            assertTrue(ui.onNodeWithTag("event-$first").getUnclippedBoundsInRoot().top<ui.onNodeWithTag("event-$second").getUnclippedBoundsInRoot().top)
            ui.onNodeWithTag("event-$second").performScrollTo();pageShot("recipient-order")
            runBlocking{repo.commitEntryReview(book,repo.previewEntry(book,firstDraft.copy(id=first,toConfirmed=true)))}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.transfers?.all{it.toConfirmed}==true}
            ui.onNodeWithText(text("在途资金 · 尚未计入收款余额","送金中・入金残高に未反映")).assertDoesNotExist()
            ui.onNodeWithTag("event-$first").assert(hasText(text("两端已确认","両側確認済")))
            account(to);pageShot("recipient-arrived",true)
            val final=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(88000L,final.balance(final.accounts.single{it.id==from}));assertEquals(60000L,final.balance(final.accounts.single{it.id==to}));assertEquals(2,final.events.size);assertEquals(4,final.postings.size)
            assertEquals(0L,final.monthExpense("2026-09"));assertEquals(0L,final.monthExpense("2026-10"))
        }
    }

}

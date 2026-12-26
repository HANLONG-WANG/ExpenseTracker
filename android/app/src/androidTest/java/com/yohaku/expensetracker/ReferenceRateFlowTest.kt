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
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.currency.ReferenceRateCache
import com.yohaku.expensetracker.domain.finance.*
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
class ReferenceRateFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    private var quoted="0.04"
    private var offline=false
    private lateinit var rates:ReferenceRates
    private val requests=java.util.concurrent.CopyOnWriteArrayList<Triple<Currency,Currency,String>>()
    @Before fun open() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-15T00:00:00Z"),ZoneId.of("Asia/Tokyo")))
        rates=ReferenceRates(testPreferences.preferences,ReferenceRateTransport{base,quote,date->requests+=Triple(base,quote,date);if(offline)throw java.io.IOException("offline");val value=if(base==Currency.JPY&&quote==Currency.CNY||base==Currency.USD&&quote==Currency.JPY)quoted else "25";val observed=if(date<="2026-10-11")"2026-10-09"else"2026-10-14";"""{"base":"${base.name}","quote":"${quote.name}","date":"$observed","rate":$value}"""},repo.clock)
        vm=AppViewModel(repo,testPreferences.preferences,rates)
        ui.setContent{NativeApp(vm)}
    }
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    private fun tapTag(tag:String,ancestor:String?=null) {
        val matcher=if(ancestor==null)hasTestTag(tag)else hasTestTag(tag) and hasAnyAncestor(hasTestTag(ancestor))
        ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()}
        val node=ui.onNode(matcher)
        node.performScrollTo();ui.waitForIdle()
        if(ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().isNotEmpty()) {
            val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            val header=ui.onNodeWithTag("sheet-header").getUnclippedBoundsInRoot().bottom.value
            val top=node.getUnclippedBoundsInRoot().top.value
            if(top<header+8)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-(header+8-top)*density)}
        }
        ui.waitForIdle()
        if(ui.onAllNodesWithTag("sheet-scroll").fetchSemanticsNodes().isNotEmpty()) {
            val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            val bottom=node.getUnclippedBoundsInRoot().bottom.value
            val viewport=ui.onNodeWithTag("sheet-scroll").getUnclippedBoundsInRoot().bottom.value
            if(bottom>viewport)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,(bottom-viewport+8)*density)}
        }
        ui.waitForIdle();node.performClick();ui.waitForIdle()
    }
    private fun textField(label:String,ancestor:String?=null):SemanticsNodeInteraction {
        val matcher=hasTestTag("field-$label")
        return ui.onNode(if(ancestor==null)matcher else matcher and hasAnyAncestor(hasTestTag(ancestor)))
    }
    private fun shot(name:String) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(350,5000)
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File(context.getExternalFilesDir(null),"phase-c-rates/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
        if(name.endsWith("-ime")||name.endsWith("-history")) {
            val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(file.parentFile,"$name-screen.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
    @Test fun referenceRefreshNeverOverwritesActualAmountsAndStoredEvidenceInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@ReferenceRateFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            quoted="0.04";offline=false
            runBlocking{rates.store.saveReferenceRateCache(com.yohaku.expensetracker.domain.currency.ReferenceRateCache())}
            val ids=runBlocking {
                val b=repo.createBook("レート $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"JPY銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-10-01")
                val cny=repo.saveAccount(b,"CNY銀行",AccountType.BANK,Currency.CNY,Money(Currency.CNY,0),"2026-10-01")
                vm.preferences.select(b);listOf(b,bank,cny)
            }
            val (book,bank,cny)=ids
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            val snapshot=(vm.state.value as AppState.Ready).snapshot!!
            ui.runOnIdle{vm.navigate("accounts");vm.startTransfer(snapshot,bank)}
            val amountLabel=text("转出金额","出金額")+" · JPY"
            val field=textField(amountLabel);field.performScrollTo()
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")tapTag("field-$amountLabel")
            field.performTextReplacement("10000")
            ui.waitUntil(10000){vm.entry.value?.toAmount=="400.00"}
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true") {
                ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
                shot("$theme-$language-rate-ime")
            }
            tapTag("transfer-to-confirmed")
            textField(text("到账金额","入金額")+" · CNY").performScrollTo().performTextReplacement("395")
            // Both sides are the user's own figures now: the row shows the combined rate and offers no estimate.
            ui.onNodeWithTag("rate-row-toggle").assert(hasText(text("综合","総合")+" 1 JPY = 0.0395 CNY"))
            val asked=requests.size;quoted="0.05";tapTag("rate-refresh-JPY-CNY")
            ui.waitUntil(10000){requests.size>asked};ui.waitForIdle()
            assertEquals("10000",vm.entry.value!!.amount);assertEquals("395",vm.entry.value!!.toAmount)
            assertEquals("0.04",vm.entry.value!!.referenceRates.single().rate)
            tapTag("rate-row-toggle");ui.onNodeWithTag("rate-use-JPY-CNY").assertDoesNotExist()
            shot("$theme-$language-rate-confirmed")
            offline=true;tapTag("rate-refresh-JPY-CNY")
            ui.waitUntil(10000){ui.onAllNodesWithText(text("更新失败","更新できません"),substring=true).fetchSemanticsNodes().isNotEmpty()}
            assertEquals("395",vm.entry.value!!.toAmount);shot("$theme-$language-rate-offline")
            fun tapText(label:String){ui.onNode(hasText(label) and hasClickAction()).performScrollTo().performClick();ui.waitForIdle()}
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entryReview.value!=null&&!vm.busy.value}
            tapText(text("确认并保存","確認して保存"))
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val saved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(90000L,saved.balance(saved.accounts.first{it.id==bank}));assertEquals(39500L,saved.balance(saved.accounts.first{it.id==cny}));assertEquals(1,saved.events.size)
            assertEquals(40000L,saved.transfers.single().expectedToMinor)
            assertEquals("0.04",repo.json.decodeFromString<List<com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot>>(saved.settlements.single().referenceRatesJson!!).single().rate)
            offline=false;ui.runOnIdle{vm.navigate("accounts")}
            ui.waitUntil(10000){ui.onAllNodesWithText("≈ ¥99,875").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithText("≈ ¥99,875").performScrollTo()
            ui.onNodeWithTag("page-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,900f)}
            if (visualEnabled()) ui.waitUntil(5000){vm.notice.value==null};ui.waitForIdle()
            shot("$theme-$language-rate-assets")
            assertNull(vm.error.value)
        }
    }
    @Test fun foreignExpenseKeepsManualAmountAndHistoricalRateWhenReferenceRefreshes() {
        for((theme,language) in testLooks(this@ReferenceRateFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            quoted="25";offline=false
            runBlocking{rates.store.saveReferenceRateCache(com.yohaku.expensetracker.domain.currency.ReferenceRateCache())}
            val ids=runBlocking {
                val b=repo.createBook("外貨 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"JPY銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val category=repo.saveCategory(b,"買物",EntryKind.EXPENSE,null)
                vm.preferences.select(b);listOf(b,bank,category)
            }
            val (book,bank,category)=ids
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            val snapshot=(vm.state.value as AppState.Ready).snapshot!!
            ui.runOnIdle{vm.startEntry(snapshot);vm.changeEntry(book,vm.entry.value!!.copy(categoryId=category));vm.navigate("entry")}
            tapTag("entry-currency-USD")
            assertFalse(vm.entry.value!!.settlementConfirmed)
            val originalLabel=text("金额","金額")+" · USD"
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")tapTag("field-$originalLabel")
            textField(originalLabel).performScrollTo().performTextReplacement("100")
            ui.waitUntil(10000){vm.entry.value?.accountAmount=="2500"}
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true") {
                ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
                shot("$theme-$language-rate-entry-ime")
            }
            textField(text("入账金额","計上額")+" · JPY").performScrollTo().performTextReplacement("2400")
            val asked=requests.size;quoted="30";tapTag("rate-refresh-USD-JPY")
            ui.waitUntil(10000){requests.size>asked};ui.waitForIdle()
            // The row shows the typed amount's own rate; the reference that could replace it, and its day, come with the button.
            ui.onNodeWithTag("rate-nearest-day").assertDoesNotExist()
            tapTag("rate-row-toggle")
            ui.onNodeWithTag("rate-offered").assertTextEquals("参考 1 USD = 30 JPY")
            ui.onNodeWithTag("rate-nearest-day").assertTextEquals(text("最近可用 10/14","直近の公表日 10/14"))
            ui.onNodeWithTag("rate-use-USD-JPY").performScrollTo();shot("$theme-$language-rate-offered")
            tapTag("rate-row-toggle")
            textField(originalLabel).performScrollTo().performTextReplacement("120")
            assertEquals("2400",vm.entry.value!!.accountAmount)
            tapTag("entry-settlement-confirmed")
            ui.onNodeWithTag("rate-use-USD-JPY").assertDoesNotExist()
            val confirmedDraft=vm.entry.value!!
            tapTag("entry-currency-USD")
            assertEquals(confirmedDraft,vm.entry.value)
            shot("$theme-$language-rate-entry-confirmed")
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val saved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(7600L,saved.balance(saved.accounts.first{it.id==bank}));assertEquals(2400L,saved.monthExpense("2026-10"));assertEquals(1,saved.events.size)
            assertEquals(2500L,saved.settlements.single().expectedAccountMinor)
            assertEquals("25",repo.json.decodeFromString<List<com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot>>(saved.settlements.single().referenceRatesJson!!).single().rate)
            ui.runOnIdle{vm.editEntry(saved,saved.events.single())}
            tapTag("entry-settlement-confirmed")
            tapTag("date-field-1")
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
            tapTag("entry-currency-JPY")
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(0)
            assertFalse(vm.entry.value!!.settlementConfirmed)
            shot("$theme-$language-same-currency-pending")
            tapTag("entry-settlement-confirmed");assertTrue(vm.entry.value!!.settlementConfirmed)
            assertNull(vm.error.value)
        }
    }

    @Test fun categoryAndAccountSwitchesKeepOnePriceWithoutNeedlessConversion() {
        for((theme,language) in testLooks(this@ReferenceRateFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            quoted="0.04";offline=false
            val ids=runBlocking {
                rates.store.saveReferenceRateCache(ReferenceRateCache())
                val b=repo.createBook("账户切换 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val card=repo.saveAccount(b,text("日元卡","円カード"),AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                val cny=repo.saveAccount(b,text("交通银行","交通銀行"),AccountType.BANK,Currency.CNY,Money(Currency.CNY,100000),"2026-10-01")
                val home=repo.saveCategory(b,text("日用居家","生活用品"),EntryKind.EXPENSE,null)
                val daily=repo.saveCategory(b,text("日用消耗","消耗品"),EntryKind.EXPENSE,home)
                val food=repo.saveCategory(b,text("餐饮","食事"),EntryKind.EXPENSE,null)
                repo.saveEntry(b,EntryDraft(accountId=cny,categoryId=daily,originalCurrency=Currency.JPY,amount="500",accountAmount="20",date="2026-10-10"))
                repo.saveEntry(b,EntryDraft(accountId=card,categoryId=food,amount="800",date="2026-10-11"))
                vm.preferences.select(b);listOf(b,card,cny,daily)
            }
            val (book,card,cny,daily)=ids
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.let{it.book.id==book&&it.events.size==2}==true&&!vm.busy.value}
            val snapshot=(vm.state.value as AppState.Ready).snapshot!!
            ui.runOnIdle{
                vm.startEntry(snapshot);vm.markEntryBaseline();assertEquals(card,vm.entry.value!!.accountId)
                vm.changeEntry(book,vm.entry.value!!.copy(categoryId=daily))
                assertEquals(cny,vm.entry.value!!.accountId);assertEquals(Currency.JPY,vm.entry.value!!.originalCurrency)
                assertFalse(vm.entryHasManualInput());vm.navigate("entry")
            }
            val priceField=text("金额","金額")+" · JPY";val account=text("付款账户","支払口座")
            fun choose(id:String){tapTag("select-trigger-$account");tapTag("select-option-$account-${snapshot.accounts.indexOfFirst{it.id==id}}")}
            textField(priceField).performScrollTo().performTextReplacement("1000")
            ui.waitUntil(10000){vm.entry.value?.accountAmount=="40.00"}
            ui.onNodeWithTag("rate-refresh-CNY-JPY").assertDoesNotExist()
            ui.onNodeWithTag("field-"+text("本位币统计金额","基準通貨の集計額")+" · JPY").assertDoesNotExist()
            ui.onNodeWithTag("entry-amount").performScrollTo();shot("$theme-$language-entry-yen-from-yuan")
            ui.onNodeWithTag("rate-row-toggle").performScrollTo();shot("$theme-$language-entry-yen-from-yuan-lower")
            choose(card)
            assertEquals("1000",vm.entry.value!!.amount);assertTrue(vm.entry.value!!.settlementConfirmed)
            ui.onNodeWithTag("currency-entry-note").assertDoesNotExist()
            ui.onNodeWithTag("entry-amount").performScrollTo();shot("$theme-$language-entry-yen-card")
            choose(cny);tapTag("entry-currency-CNY")
            assertEquals("1000",vm.entry.value!!.amount);assertTrue(vm.entry.value!!.settlementConfirmed)
            ui.waitUntil(10000){vm.entry.value?.baseAmount=="25000"}
            ui.onNodeWithTag("entry-amount").performScrollTo();shot("$theme-$language-entry-yuan-from-yuan")
            tapTag("entry-currency-JPY");ui.waitUntil(10000){vm.entry.value?.accountAmount=="40.00"}
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val saved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}.let{s->s to s.events.single{it.amountMinor==1000L}}
            assertEquals(1000L,saved.second.baseMinor);assertEquals(4000L,saved.first.settlementByEvent.getValue(saved.second.id).accountMinor)
            assertNull(vm.error.value)
        }
    }

    @Test fun unfinishedTransferFeesPauseEstimationAndCurrencyChangeClosesRateCalendar() {
        for((theme,language) in testLooks(this@ReferenceRateFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                rates.store.setAutomaticReferenceRates(true)
                rates.store.saveReferenceRateCache(ReferenceRateCache());quoted="0.04";offline=false
                val b=repo.createBook("转账输入 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"JPY source",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-10-01")
                val cny=repo.saveAccount(b,"CNY target",AccountType.BANK,Currency.CNY,Money(Currency.CNY,0),"2026-10-01")
                val jpy=repo.saveAccount(b,"JPY target",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                vm.preferences.select(b);listOf(b,bank,cny,jpy)
            }
            val book=ids[0]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            val snapshot=(vm.state.value as AppState.Ready).snapshot!!
            ui.runOnIdle{
                vm.startTransfer(snapshot,ids[1],ids[2])
                vm.changeEntry(book,vm.entry.value!!.copy(feeAmount="100",feeCurrency=Currency.JPY))
            }
            val amount=textField(text("转出金额","出金額")+" · JPY")
            amount.performScrollTo().performTextReplacement("1")
            ui.waitForIdle()
            assertEquals("1",vm.entry.value!!.amount);assertEquals("",vm.entry.value!!.toAmount)
            assertEquals("",vm.entry.value!!.manualRate);assertTrue(vm.entry.value!!.referenceRates.isEmpty())
            ui.waitUntil(10000){ui.onAllNodesWithText("1 JPY = 0.04 CNY",substring=true).fetchSemanticsNodes().isNotEmpty()}
            tapTag("rate-row-toggle");tapTag("rate-use-JPY-CNY")
            val failure=text("费用后预计到账须大于零","手数料控除後の入金見込みは0より大きくしてください")
            ui.onNodeWithText(failure).performScrollTo();shot("$theme-$language-transfer-incomplete-fee")
            assertEquals("",vm.entry.value!!.toAmount)
            // Changing only the fee conversion must also retry automatic estimation.
            ui.runOnIdle{vm.changeEntry(book,vm.entry.value!!.copy(amount="10000",feeCurrency=Currency.USD,feeAmount="1",feeAccountAmount=""))}
            ui.waitForIdle();assertEquals("",vm.entry.value!!.toAmount)
            textField(text("费用在账户中的金额","口座通貨での手数料額")+" · JPY").performScrollTo().performTextReplacement("100")
            ui.waitUntil(10000){vm.entry.value?.toAmount=="396.00"}
            tapTag("entry-manual-rate")
            val rateDate=hasClickAction() and hasAnyDescendant(hasTestTag("date-icon-"+text("汇率日期","レートの日付")))
            ui.onNode(rateDate,useUnmergedTree=true).performScrollTo().performClick()
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
            tapTag("select-trigger-"+text("转入账户","入金口座"))
            ui.onNode(hasText("JPY target") and hasAnyAncestor(hasTestTag("select-menu-frame"))).performScrollTo().performClick()
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(0)
            ui.onNode(rateDate,useUnmergedTree=true).assertDoesNotExist()
            assertEquals(ids[3],vm.entry.value!!.toAccountId);assertNull(vm.error.value)
        }
    }

    @Test fun settingsQueryUsesSelectedCurrenciesAndDateWhileAutomaticOffStillAllowsRefresh() {
        val args=InstrumentationRegistry.getArguments()
        for((theme,language) in testLooks(this@ReferenceRateFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            ui.runOnIdle{vm.navigate("home")};ui.waitForIdle()
            val book=runBlocking {
                rates.store.saveReferenceRateCache(ReferenceRateCache());rates.store.setAutomaticReferenceRates(true)
                requests.clear();offline=false;quoted="0.04"
                val b=repo.createBook("汇率设置",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),"2026-10-01")
                vm.preferences.select(b);b
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("settings")};tapTag("settings-reference-rates")
            ui.waitUntil(10000){requests.size==1&&ui.onAllNodesWithContentDescription("1 JPY = 0.04 CNY").fetchSemanticsNodes().isNotEmpty()}
            assertEquals(Triple(Currency.JPY,Currency.CNY,"2026-10-15"),requests.single())
            ui.onNodeWithTag("rates-automatic").assertIsOn().performScrollTo().flip()
            ui.waitUntil(10000){!runBlocking{rates.store.automaticReferenceRatesEnabled()}}
            tapTag("select-trigger-"+text("从币种","元の通貨"));ui.onNode(hasText("USD") and hasAnyAncestor(hasTestTag("select-menu-frame"))).performScrollTo().performClick()
            tapTag("select-trigger-"+text("到币种","換算先の通貨"));ui.onNode(hasText("JPY") and hasAnyAncestor(hasTestTag("select-menu-frame"))).performScrollTo().performClick()
            tapTag("date-field-0");ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
            ui.onNodeWithTag("shared-calendar").performScrollTo();shot("$theme-$language-settings-calendar")
            ui.onNodeWithContentDescription("2026-10-11").performScrollTo().performClick()
            ui.onNodeWithTag("date-field-0").assert(hasText("2026-10-11",substring=true))
            ui.waitForIdle();assertEquals(1,requests.size)
            quoted="150";tapTag("rate-refresh-USD-JPY")
            ui.waitUntil(10000){requests.size==2&&ui.onAllNodesWithContentDescription("1 USD = 150 JPY").fetchSemanticsNodes().isNotEmpty()}
            assertEquals(Triple(Currency.USD,Currency.JPY,"2026-10-11"),requests.last())
            ui.onNodeWithTag("rate-nearest-day").assertTextEquals(text("最近可用 10/09","直近の公表日 10/09"))
            ui.onNodeWithContentDescription("1 USD = 150 JPY").performScrollTo();shot("$theme-$language-settings-query")
            offline=true;tapTag("rate-refresh-USD-JPY")
            ui.waitUntil(10000){requests.size==3&&ui.onAllNodesWithText(text("更新失败，网络不可用","更新できません。ネットワークに接続できません")).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("rate-nearest-day").assertTextEquals(text("最近可用 10/09","直近の公表日 10/09"))
            ui.onNodeWithContentDescription("1 USD = 150 JPY").assertExists();shot("$theme-$language-settings-offline")
            ui.onNodeWithTag("rates-automatic").performScrollTo().flip();ui.waitUntil(10000){runBlocking{rates.store.automaticReferenceRatesEnabled()}}
            ui.runOnIdle{vm.back()};tapTag("settings-reference-rates")
            ui.onNodeWithTag("rates-automatic").assertIsOn()
            val snapshot=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertTrue(snapshot.events.isEmpty());assertTrue(snapshot.postings.isEmpty());assertEquals(1000L,snapshot.balance(snapshot.accounts.single()))
            assertNull(vm.error.value)
        }
    }

}

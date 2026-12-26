package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.files.*
import kotlinx.serialization.encodeToString
import android.graphics.Bitmap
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
class FinancialRepaymentFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    @get:Rule val method=org.junit.rules.TestName()
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    @Before fun open() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse(if(method.methodName.startsWith("saison"))"2026-12-04T00:00:00Z" else "2026-10-15T00:00:00Z"),ZoneId.of("Asia/Tokyo")))
        vm=AppViewModel(repo,testPreferences.preferences, testReferenceRates(testPreferences.preferences,repo.clock))
        ui.setContent{NativeApp(vm)}
    }
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    private fun tapTag(tag:String,ancestor:String?=null) {
        finishFinancialInputBeforeTap(ui,tag)
        val matcher=if(ancestor==null)hasTestTag(tag)else hasTestTag(tag) and hasAnyAncestor(hasTestTag(ancestor))
        ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()}
        val node=ui.onNode(matcher)
        if(tag!="finance-back" && !(tag in listOf("header-book","header-settings") && ui.onAllNodesWithTag("finance-navigation").fetchSemanticsNodes().isNotEmpty()))node.scrollIfScrollable();ui.waitForIdle()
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
        val file=File(context.getExternalFilesDir(null),"phase-c-repayment/$name.png");file.parentFile!!.mkdirs()
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    private fun showSection(tag:String) {
        hideFinancialKeyboard(ui)
        alignFinancialFlowSection(ui,tag)
        ui.waitForIdle()
    }
    private fun top() {ui.onNodeWithTag("finance-flow-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)};ui.waitForIdle()}
    @Test fun statementSingleTargetPendingAndConfirmedPaymentsKeepTheirReturnAndKnownAmounts() {
        for((theme,language) in testLooks(this)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val b=repo.createBook("就地还款 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"支払銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01")
                val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,12000),"2026-10-01")
                val plan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"本期账单・当期請求",FinanceMode.INSTALLMENT,listOf(
                    KnownBillInput("2026-10-14",10000,10000,0,bank),KnownBillInput("2026-10-15",2100,2000,100,bank)),principalMinor=12000,opening=true)))!!
                val bills=db.financialDao().bills(b,plan).sortedBy{it.number}
                vm.preferences.select(b);listOf(b,bank,card,bills[0].id,bills[1].id)
            }
            val(book,bank,card,first,second)=ids
            fun snapshot()=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")};tapTag("account-$card");tapTag("finance-tab-statement");tapTag("statement-bill-$first")
            ui.onNodeWithTag("period-amount-status-$first").assertTextEquals(text("平台已确认","返済先が確定"))
            ui.onNodeWithTag("period-payment-status-$first").assertTextEquals(text("未付","未払い"))
            ui.onNodeWithTag("finance-pay-bill-$first").assertIsDisplayed();shot("$theme-$language-statement-repayment-actions")
            tapTag("finance-pay-bill-$first")
            ui.waitUntil(10000){ui.onAllNodesWithTag("finance-debit-check").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("finance-debit-check").assert(hasAnyAncestor(hasTestTag("theme-sheet")))
            shot("$theme-$language-overdue-first-step");tapTag("finance-debit-as-shown")
            val paid=textField(text("实际扣款总额","実出金総額")+" · JPY")
            paid.assertTextEquals("10000");ui.onNodeWithTag("repay-basis-1").assertDoesNotExist()
            textField(text("平台实际收到","返済先の実受取額")+" · JPY").assertDoesNotExist()
            ui.onNodeWithTag("finance-repay-allocation-0").assertDoesNotExist()
            paid.performTextReplacement("10000.0")
            textField(text("平台实际收到","返済先の実受取額")+" · JPY").assertDoesNotExist()
            paid.performTextReplacement("5000")
            textField(text("已还本金","返済元金")+" · JPY").assertTextEquals("10000")
            if(visualEnabled())showSection("finance-repay-details");shot("$theme-$language-repayment-partial-expanded")
            paid.performScrollTo().performTextReplacement("10000")
            textField(text("已还本金","返済元金")+" · JPY").assertTextEquals("10000")
            textField(text("实付利息","実支払利息")+" · JPY").assertTextEquals("0")
            textField(text("平台费用","返済先手数料")+" · JPY").assertTextEquals("0")
            tapTag("finance-repay-details")
            ui.onNodeWithTag("finance-repay-allocation-summary").assert(hasAnyDescendant(hasText(text("本金 ¥10,000 · 利息 ¥0 · 费用 ¥0","元金 ¥10,000 · 利息 ¥0 · 手数料 ¥0"))))
            top();shot("$theme-$language-repayment-basic")
            if(visualEnabled())showSection("finance-repay-allocation-summary");shot("$theme-$language-repayment-allocation-summary")
            if(visualEnabled()) {
                paid.performScrollTo().performClick()
                ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
                shot("$theme-$language-repayment-ime")
                InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                ui.waitForIdle()
            }
            tapTag("finance-repay-preview")
            ui.waitUntil(10000){vm.financialLedgerReview.value!=null&&!vm.busy.value}
            val reviewed=vm.financialLedgerReview.value!!
            assertEquals(ClearingSource.DERIVED,reviewed.change!!.repayment!!.clearingSource)
            assertEquals(RepaymentAllocationInput(first,null,10000,0,0),reviewed.repaymentInput!!.allocations.single())
            top();shot("$theme-$language-repayment-derived-review")
            tapTag("finance-flow-back")
            tapTag("finance-repay-preview");tapTag("finance-ledger-confirm")
            ui.waitUntil(10000){vm.financialLedgerReview.value==null&&!vm.busy.value&&snapshot().repayments.size==1}
            val payment=snapshot().repayments.single().eventId
            assertEquals(40000L,snapshot().balance(snapshot().accounts.first{it.id==bank}));assertEquals(2000L,snapshot().balance(snapshot().accounts.first{it.id==card}))
            ui.onNodeWithTag("finance-tab-statement").assertIsSelected()
            ui.onNodeWithTag("period-payment-status-$first").assertTextEquals(text("已结清","精算済み"))
            ui.onNodeWithTag("finance-pay-bill-$first").assertDoesNotExist()
            ui.onNodeWithTag("period-payment-$first-$payment").performScrollTo();shot("$theme-$language-statement-pending-payment")
            tapTag("period-payment-$first-$payment");tapTag("finance-repay-details");tapTag("repay-edit-parts")
            // The zero stored for an empty payer fee keeps the extra details folded.
            ui.onNodeWithTag("field-"+text("总扣款内含付款端费用","実出金総額に含む出金側手数料")+" · JPY").assertDoesNotExist()
            textField(text("已还本金","返済元金")+" · JPY").assertTextEquals("10000")
            ui.onNodeWithTag("finance-repay-allocation-0").assertDoesNotExist()
            ui.onNodeWithTag("finance-repay-allocation-summary").assert(hasAnyDescendant(hasText(text("本金 ¥10,000 · 利息 ¥0 · 费用 ¥0","元金 ¥10,000 · 利息 ¥0 · 手数料 ¥0"))))
            tapTag("repay-basis-1")
            textField(text("平台实际收到","返済先の実受取額")+" · JPY").performScrollTo().performTextReplacement("10000")
            tapTag("repay-more-parts")
            textField(text("总扣款内含付款端费用","実出金総額に含む出金側手数料")+" · JPY").performScrollTo().performTextReplacement("0")
            if(visualEnabled())showSection("finance-repay-details");shot("$theme-$language-repayment-details")
            tapTag("finance-repay-preview");ui.waitUntil(10000){vm.financialLedgerReview.value!=null&&!vm.busy.value}
            assertTrue(vm.financialLedgerReview.value!!.balances.none{it.account.id==bank})
            top();shot("$theme-$language-repayment-confirmed-review")
            if(visualEnabled())showSection("finance-repay-review-targets");shot("$theme-$language-repayment-target-review")
            tapTag("finance-ledger-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.financialLedgerReview.value==null&&snapshot().repayments.single().platformConfirmed}
            ui.onNodeWithTag("period-payment-status-$first").assertTextEquals(text("已结清","精算済み"))
            assertEquals(1,snapshot().events.size);assertEquals(2000L,snapshot().balance(snapshot().accounts.first{it.id==card}))
            // The paid amount changes, while the evidenced installments keep their original composition.
            tapTag("finance-back");tapTag("statement-bill-$second");tapTag("finance-pay-bill-$second");paid.assertTextEquals("2100")
            paid.performScrollTo().performTextReplacement("1100")
            textField(text("已还本金","返済元金")+" · JPY").assertTextEquals("2000")
            textField(text("实付利息","実支払利息")+" · JPY").assertTextEquals("100")
            textField(text("已还本金","返済元金")+" · JPY").performScrollTo().performTextReplacement("1000")
            tapTag("repay-more-parts")
            textField(text("总扣款内含付款端费用","実出金総額に含む出金側手数料")+" · JPY").performScrollTo().performTextReplacement("0")
            tapTag("finance-repay-preview");tapTag("finance-ledger-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.financialLedgerReview.value==null&&snapshot().repayments.size==2}
            tapTag("finance-pay-bill-$second");paid.assertTextEquals("1000")
            ui.onNodeWithTag("repay-basis-1").assertDoesNotExist()
            discardFinancialDraft(ui)
            ui.onNodeWithTag("finance-tab-statement").assertIsSelected();assertNull(vm.error.value)
            tapTag("finance-tab-overview");tapTag("finance-overview-repay")
            paid.assertTextEquals("1000")
            ui.onNodeWithTag("repay-basis-1").assertDoesNotExist()
            if(visualEnabled())showSection("finance-repay-allocation-summary");shot("$theme-$language-repayment-single-remaining")
            discardFinancialDraft(ui)
        }
    }

    @Test fun settlementPreservesInstallmentUntilPoolIsChosen() {
        for((theme,language) in testLooks(this)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,card)=runBlocking {
                val b=repo.createBook("完済",Currency.JPY,theme,language,startDate="2026-10-01")
                val bank=repo.saveAccount(b,"ゆうちょ",AccountType.BANK,Currency.JPY,Money(Currency.JPY,60000),"2026-10-01")
                val c=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,40000),"2026-10-01")
                repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(c,"家電",FinanceMode.INSTALLMENT,
                    listOf("2026-10-25","2026-11-25").map{KnownBillInput(it,10400,10000,400,bank)},20000,true)))
                val rule=FinancialRuleVersion("",b,c,FinanceMode.REVOLVING,"2026-10-01","Asia/Tokyo",BillingRule(31,true,1,5,bank),
                    revolving=RevolvingRule(InterestRule("0.18",ChargeFrequency.DAILY,BalanceBasis.EVENT_BALANCE,true,true,365,ChargeRounding.PERIOD_TOTAL,"HALF_UP",FirstCharge.NORMAL),
                        PaymentMethod.FIXED_PRINCIPAL,10000,allocation=AllocationOrder.FEES_FIRST,automatic=true))
                repo.commitFinancialRule(repo.previewFinancialRule(b,c,rule))
                val terms=FinancialScheduleTerms("2026-10-01",listOf("2026-11-05","2026-12-05"),
                    listOf(AccrualWindow("2026-10-01","2026-10-31"),AccrualWindow("2026-11-01","2026-11-30")))
                repo.commitFinancialPrediction(repo.previewFinancialPool(b,FinancialPredictionInput(c,"リボ",FinanceMode.REVOLVING,terms,
                    paymentAccountId=bank,currentArrangementConfirmed=true,pool=FinancialPoolInput(20000,PoolSourceDate.TRANSACTION))))
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true));vm.preferences.select(b)
                b to c
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("account-$card");tapTag("finance-overview-repay");tapTag("repay-type-3")
            textField(text("实际扣款总额","実出金総額")+" · JPY").assertTextEquals("10400")
            ui.onNodeWithTag("repay-waive").assertExists()
            shot("$theme-$language-settle-installment")
            tapTag("repay-settle-pool")
            textField(text("已还本金","返済元金")+" · JPY").assertTextEquals("20000")
            if(visualEnabled())showSection("field-group-"+text("已还本金","返済元金")+" · JPY")
            shot("$theme-$language-settle-pool")
            discardFinancialDraft(ui)
        }
    }

    @Test fun earlyPaymentCombinesNextDebitAndWaivedInstallmentsAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,card,plan)=runBlocking {
                val b=repo.createBook("繰上返済",Currency.JPY,theme,language,startDate="2026-10-01")
                val bank=repo.saveAccount(b,"ゆうちょ",AccountType.BANK,Currency.JPY,Money(Currency.JPY,60000),"2026-10-01")
                val c=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,30000),"2026-10-01")
                repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(c,"書籍",FinanceMode.SINGLE,
                    listOf(KnownBillInput("2026-10-25",10000,10000,0,bank)),10000,true)))
                val p=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(c,"家電",FinanceMode.INSTALLMENT,
                    listOf("2026-11-25","2026-12-25").map{KnownBillInput(it,10400,10000,400,bank)},20000,true)))!!
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true));vm.preferences.select(b)
                Triple(b,c,p)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("account-$card")
            tapTag("finance-overview-repay")
            tapTag("repay-type-2")
            tapTag("repay-pick-bills")
            tapTag("repay-picker-by-1")
            tapTag("repay-picker-all-$plan")
            shot("$theme-$language-early-picker")
            tapTag("repay-picker-apply")
            val paid=textField(text("实际扣款总额","実出金総額")+" · JPY")
            paid.assertTextEquals("30800")
            tapTag("finance-repay-details");tapTag("repay-edit-parts")
            val received=textField(text("平台实际收到","返済先の実受取額")+" · JPY")
            received.assertTextEquals("30800")
            textField(text("已还本金","返済元金")+" · JPY").assertTextEquals("30000")
            textField(text("实付利息","実支払利息")+" · JPY").assertTextEquals("800")
            if(visualEnabled()){
                showSection("field-group-"+text("平台实际收到","返済先の実受取額")+" · JPY")
                shot("$theme-$language-early-amounts")
            }
            paid.performScrollTo().performTextReplacement("30000")
            received.performScrollTo().performTextReplacement("30700")
            ui.onNodeWithTag("repay-gap-paid").assertDoesNotExist()
            tapTag("repay-differences")
            ui.onNodeWithTag("repay-gap-paid").assert(hasText("¥700",substring=true))
            ui.onNodeWithTag("repay-gap-received").assert(hasText("¥100",substring=true))
            if(visualEnabled())showSection("finance-repay-allocation-summary")
            shot("$theme-$language-early-difference")
            tapTag("repay-reset-totals");tapTag("repay-follow-parts")
            paid.assertTextEquals("30800")
            tapTag("finance-repay-row-1")
            textField(text("分配利息","充当利息"),"finance-repay-allocation-1").performScrollTo().performTextReplacement("250")
            received.assertTextEquals("30650");paid.assertTextEquals("30650")
            tapTag("repay-waive");tapTag("repay-picker-by-1");tapTag("repay-picker-all-$plan")
            tapTag("repay-picker-apply")
            received.assertTextEquals("30000");paid.assertTextEquals("30000")
            tapTag("repay-basis-1")
            if(visualEnabled())showSection("finance-repay-allocation-summary")
            shot("$theme-$language-early-summary")
            tapTag("finance-repay-preview")
            ui.waitUntil(10000){vm.financialLedgerReview.value!=null||vm.error.value!=null}
            assertNull(vm.error.value)
            val review=vm.financialLedgerReview.value!!
            assertEquals("2026-10-15",review.repaymentInput!!.date)
            assertEquals(2,review.repaymentInput!!.allocations.count{it.finalBillFeeMinor==0L})
            assertTrue(review.before.finance.bills.all{review.after.billOutstanding(it).settled})
            if(visualEnabled())showSection("finance-repay-review-targets")
            shot("$theme-$language-early-review")
            tapTag("finance-ledger-confirm")
            ui.waitUntil(15000){!vm.busy.value && vm.financialLedgerReview.value==null}
            runBlocking {
                val saved=repo.financialReviewState(book)
                val id=saved.ledger.repayments.single().eventId
                assertEquals(0L,saved.ledger.monthExpense("2026-10"))
                assertTrue(saved.ledger.financialAccountSummary(saved.finance,card,"2026-10-15").debits.none{it.needsFunding})
                assertTrue(repo.commitEntryLifecycle(repo.previewEntryLifecycle(book,id,EntryLifecycleOperation.TRASH)))
                val deleted=repo.financialReviewState(book)
                assertEquals(30800L,deleted.finance.bills.sumOf{deleted.ledger.billOutstanding(it).totalMinor})
            }
        }
    }

    @Test fun overdueGroupAndPaymentHistoryAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val due="2026-10-14"
            val ids=runBlocking{
                val book=repo.createBook("返済",Currency.JPY,theme,language,startDate="2026-09-01")
                fun yen(n:Long)=Money(Currency.JPY,n)
                val bank=repo.saveAccount(book,"ゆうちょ",AccountType.BANK,Currency.JPY,yen(2000),"2026-09-01")
                val other=repo.saveAccount(book,"MUFG",AccountType.BANK,Currency.JPY,yen(100),"2026-09-01")
                val card=repo.saveAccount(book,"Saison",AccountType.CREDIT,Currency.JPY,yen(15000),"2026-09-01")
                suspend fun bill(name:String,amount:Long,date:String,payer:String):String{
                    val plan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(book,ManualFinancialPlanInput(card,name,FinanceMode.SINGLE,
                        listOf(KnownBillInput(date,amount,amount,0,payer)),principalMinor=amount,opening=true)))!!
                    return db.financialDao().bills(book,plan).single().id
                }
                val a=bill("書籍",1900,due,bank)
                bill("交通",1100,due,bank)
                val original=StatementFile("yohaku.statement",1,repo.id(),book,card,"JPY","2026-09-01","2026-09-30","occurred_date",true,"原本",emptyList(),emptyList(),
                    StatementInfo(payment_date=due,total=FileMoney("JPY","3000"),status="confirmed",scope="whole_period"))
                repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(original)))
                bill("家電",12000,"2026-10-27",other)
                val cat=repo.saveCategory(book,"買物",EntryKind.EXPENSE,null)
                val expense=repo.saveEntry(book,EntryDraft(accountId=card,categoryId=cat,date="2026-10-13",amount="758",merchant="書店"))
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)
                listOf(book,bank,card,a,expense)
            }
            val (book,bank,card,bill,expense)=ids
            val prefix="$theme-$language-stage2"
            fun capture(tag:String,name:String){
                ui.waitUntil(15000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag(tag).scrollIfScrollable();shot("$prefix-$name")
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("home")}
            capture("cash-risk-open-$bank","home-risk")
            val group="outlook-group-$card:$due:$bank:JPY"
            capture(group,"home-overdue")
            val reminders=runBlocking{repo.reminderItems(vm.preferences)}.filter{it.bookId==book && it.kind=="REPAYMENT"}
            assertEquals(if(language=="ja")"請求2件" else "2笔账单",reminders.single{it.date==due}.title)
            ui.runOnIdle{vm.openReminderBook(book,vm.repository.json.encodeToString(reminders))}
            capture("notification-"+reminders.first().key,"notification-list")
            tapTag("sheet-close")
            val overdue=reminders.single{it.date==due}
            ui.runOnIdle{vm.openReminderBook(book,vm.repository.json.encodeToString(listOf(overdue)))}
            tapTag("finance-debit-unpaid")

            capture("important-payment-bill:$card:$due:$bank:JPY","important")
            ui.runOnIdle{vm.navigate("accounts")};capture("account-$card","accounts-overdue");tapTag("account-$card")
            ui.onNodeWithTag("finance-overview-next").assert(hasAnyDescendant(hasText("10/27 · MUFG")))
            ui.onNodeWithTag("finance-overview-next").assert(!hasAnyDescendant(hasText(due,substring=true)))
            capture("finance-overdue","overview-group")
            capture("event-$expense","credit-expense")
            ui.onNodeWithTag("event-$expense").assert(hasText("−¥758") or hasAnyDescendant(hasText("−¥758")))
            tapTag("finance-tab-statement");tapTag("statement-bill-$bill")
            capture("finance-pay-bill-$bill","period")
            tapTag("finance-pay-bill-$bill");tapTag("finance-debit-unpaid")
            val repay="outlook-group-repay-$card:$due:$bank:JPY"
            ui.runOnIdle{vm.navigate("home")};tapTag("cash-risk-open-$bank")
            tapTag(group,"sheet-body-content")
            ui.onNode(hasTestTag(repay) and hasAnyAncestor(hasTestTag("sheet-body-content"))).performScrollTo()
            shot("$prefix-risk-group")
            tapTag(repay,"sheet-body-content");tapTag("finance-debit-unpaid")
            tapTag("sheet-close")
            ui.runOnIdle{vm.navigate("calendar")}
            capture(repay,"calendar-overdue")
            tapTag(repay)
            capture("finance-debit-check","debit-check")
            val parts=hasText(if(language=="ja")"請求 2 件" else "2 项账单",substring=true)
            ui.onNodeWithTag("finance-debit-parts").assert(parts or hasAnyDescendant(parts))
            tapTag("finance-debit-parts");capture("finance-debit-parts","debit-parts")
            tapTag("finance-debit-unpaid")
            tapTag(group);tapTag("outlook-item-bill:$bill")
            ui.onNodeWithTag("finance-debit-check").assert(hasAnyDescendant(hasText("¥3,000",substring=true)))
            tapTag("finance-debit-as-shown")
            val debit=runBlocking{
                val category=repo.financialReviewState(book).ledger.categories.first{it.name=="買物"}
                repo.saveEntry(book,EntryDraft(accountId=bank,categoryId=category.id,date=due,amount="3000",merchant="Saison 引落"))
            }
            tapTag("finance-repay-use-$debit");tapTag("finance-repay-preview")
            ui.waitUntil(10000){vm.financialLedgerReview.value!=null}
            assertEquals(2,vm.financialLedgerReview.value!!.repaymentInput!!.allocations.size)
            tapTag("finance-repay-review-expand");showSection("finance-repay-review-expand");shot("$prefix-preview-expanded")
            tapTag("finance-ledger-confirm")
            ui.waitUntil(10000){vm.financialState.value?.repayments?.size==1 && !vm.busy.value}
            val payment=vm.financialState.value!!.repayments.single().eventId
            assertEquals(debit,payment)
            assertEquals(1,runBlocking{repo.dao.eventPostings(book,payment).count{it.accountId==bank && it.deltaMinor<0}})
            ui.runOnIdle{vm.navigate("calendar")}
            val paid="outlook-item-payment:$payment"
            capture(paid,"calendar-paid")
            ui.onNodeWithTag(paid).assert(hasText("¥3,000",substring=true) or hasAnyDescendant(hasText("¥3,000",substring=true)))
            tapTag(paid)
            val field=textField((if(language=="ja")"実出金総額" else "实际扣款总额")+" · JPY")
            field.performScrollTo().performClick()
            val automation=InstrumentationRegistry.getInstrumentation().uiAutomation
            val ime=androidx.core.view.WindowInsetsCompat.Type.ime()
            fun keyboardShown()=android.view.inspector.WindowInspector.getGlobalWindowViews().any{
                it.hasWindowFocus() && androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(ime)==true
            }
            ui.waitUntil(10000){keyboardShown()}
            field.performTextReplacement("2999")
            automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            ui.waitUntil(10000){!keyboardShown()}
            automation.waitForIdle(350,5000)
            InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            ui.waitUntil(10000){ui.onAllNodesWithTag("finance-flow").fetchSemanticsNodes().isEmpty()}
            tapTag(paid);field.assertTextEquals("2999")
            showSection("financial-draft-status");shot("$prefix-edit-resumed")
            discardFinancialDraft(ui)
            ui.runOnIdle{vm.navigate("reminders")}
            ui.onNodeWithTag("important-payment-bill:$card:$due:$bank:JPY").assertDoesNotExist()
            assertNull(vm.error.value)
        }
    }

    @Test fun sameBankDebitFromHomeOverduePeriodAndStatementAcrossLooks() {
        for((theme,language) in testLooks(this)){
            val ids=runBlocking{
                val b=repo.createBook("引落 $theme $language",Currency.JPY,theme,language,startDate="2026-09-01")
                val bank=repo.saveAccount(b,"みどり銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-09-01")
                val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-09-01")
                val rule=FinancialRuleVersion("",b,card,FinanceMode.SINGLE,"2026-09-01","Asia/Tokyo",BillingRule(30,true,1,14,bank))
                repo.commitFinancialRule(repo.previewFinancialRule(b,card,rule))
                val cat=repo.saveCategory(b,"購入",EntryKind.EXPENSE,null)
                repo.saveEntry(b,EntryDraft(accountId=card,categoryId=cat,date="2026-09-10",amount="3000",merchant="書店",cardPaymentChoice="SINGLE"))
                val bill=repo.financialReviewState(b).finance.bills.single()
                check(repo.commitFinancialBillConfirmation(repo.previewFinancialBillConfirmation(b,bill.id,KnownBillInput("2026-10-14",2900,2900,0,bank))))
                val header=StatementFile("yohaku.statement",1,repo.id(),b,card,"JPY","2026-09-01","2026-09-30","occurred_date",false,"カード利用明細",emptyList(),emptyList(),
                    StatementInfo(total=FileMoney("JPY","3000"),payment_date="2026-10-14",original_period="2026-09",closing_date="2026-09-30",scope="whole_period",status="confirmed"))
                repo.saveStatement(b,repo.previewStatement(b,FileProtocols.json.encodeToString(header)))
                repo.saveAccount(b,"別カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-09-01")
                val event=repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=cat,date="2026-10-14",amount="3000",merchant="引落"))
                val row=StatementRow(repo.id(),"2026-10-14","out",FileMoney("JPY","3000"),"引落")
                val file=StatementFile("yohaku.statement",1,repo.id(),b,bank,"JPY",row.date,row.date,"posted_date",false,"通帳",emptyList(),listOf(row))
                repo.saveStatement(b,repo.previewStatement(b,FileProtocols.json.encodeToString(file)))
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true));vm.preferences.select(b)
                listOf(b,bank,card,bill.id,event,file.file_id,row.row_id)
            }
            val (book,bank,card,bill,event)=ids
            val batch=ids[5];val row=ids[6]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            fun preview(entry:String,fromBank:Boolean=false){
                if(!fromBank)tapTag("finance-repay-use-"+event)
                tapTag("finance-repay-preview")
                ui.waitUntil(10000){vm.financialLedgerReview.value!=null&&!vm.busy.value}
                val input=checkNotNull(vm.financialLedgerReview.value?.repaymentInput)
                assertEquals(event,input.eventId);assertEquals(bank,input.sourceAccountId)
                assertEquals(bill,input.allocations.single().billId);assertEquals(3000L,input.paid.minor)
                top();shot("$theme-$language-6-$entry")
                if(!fromBank){tapTag("finance-flow-back");discardFinancialDraft(ui)}
            }
            ui.runOnIdle{vm.navigate("home")}
            tapTag("outlook-group-$card:2026-10-14:$bank:JPY")
            ui.onNodeWithTag("debit-review-period").assertExists()
            shot("$theme-$language-debit-mismatch")
            tapTag("debit-correct")
            for(key in listOf("total","principal"))ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("finance-actual-$key"))).performScrollTo().performTextReplacement("3000")
            tapTag("finance-bill-preview");tapTag("finance-bill-confirm")
            ui.waitUntil(10000){ui.onAllNodesWithTag("finance-debit-as-shown").fetchSemanticsNodes().isNotEmpty()&&ui.onAllNodesWithTag("debit-review-period").fetchSemanticsNodes().isEmpty()}
            ui.onNodeWithTag("finance-debit-as-shown").assert(hasText("3,000",substring=true))
            shot("$theme-$language-debit-equal")
            tapTag("finance-debit-as-shown")
            val paidLabel=(if(language=="ja")"実出金総額" else "实际扣款总额")+" · JPY"
            textField(paidLabel).assertTextEquals("3000")
            shot("$theme-$language-debit-selected")
            tapTag("finance-flow-close");tapTag("outlook-group-$card:2026-10-14:$bank:JPY")
            textField(paidLabel).assertTextEquals("3000")
            preview("home")
            tapTag("outlook-group-$card:2026-10-14:$bank:JPY");tapTag("finance-debit-different")
            val paid=textField((if(language=="ja")"実出金総額" else "实际扣款总额")+" · JPY")
            paid.performScrollTo().performTextReplacement("3120")
            tapTag("finance-repay-preview")
            ui.waitUntil(10000){vm.financialLedgerReview.value!=null}
            assertEquals(120L,vm.financialLedgerReview.value!!.change!!.repayment!!.unexplainedMinor)
            top();shot("$theme-$language-6-difference")
            tapTag("finance-flow-back");discardFinancialDraft(ui)
            ui.runOnIdle{vm.navigate("accounts")};tapTag("account-"+card)
            ui.onNodeWithTag("finance-overview-next").assertDoesNotExist()
            ui.onNodeWithTag("finance-overdue-"+bill).scrollIfScrollable()
            shot("$theme-$language-overdue-count")
            tapTag("finance-overdue-"+bill)
            tapTag("finance-debit-as-shown")
            preview("overdue")
            tapTag("finance-tab-statement");tapTag("finance-period-2026-09");tapTag("request-repay");tapTag("finance-debit-as-shown");preview("period")
            runBlocking{
                repo.saveEntry(book,EntryDraft(accountId=card,categoryId=repo.financialReviewState(book).ledger.categories.first{it.name=="購入"}.id,
                    date="2026-10-05",amount="800",merchant="文具",cardPaymentChoice="SINGLE"))
            }
            ui.runOnIdle{vm.selectedStatementBatch.value=batch;vm.navigate("statements")}
            ui.onNodeWithTag("page-scroll").performScrollToNode(hasTestTag("statement-matched-toggle"))
            tapTag("statement-matched-toggle")
            ui.onNodeWithTag("page-scroll").performScrollToNode(hasTestTag("statement-repay-"+row))
            tapTag("statement-repay-"+row)
            val target=if(language=="ja")"返済の対象" else "还款目标"
            tapTag("select-trigger-"+target)
            shot("$theme-$language-6-select")
            ui.onNodeWithTag("repay-picker-$bill").performScrollTo().assertIsOn()
            tapTag("repay-picker-apply")
            tapTag("finance-flow-close")
            ui.onNodeWithTag("sheet-header").assertDoesNotExist()
            ui.onNodeWithTag("statement-status-"+row).assertIsDisplayed()
            tapTag("statement-repay-"+row)
            preview("bank",true)
            ui.onNodeWithText(if(language=="ja")"請求 1 件を精算済み" else "1 笔账单已结清").assertExists()
            ui.onNodeWithText(if(language=="ja")"記録済みの引落を使うため、残高は変わりません" else "复用已记的银行扣款，余额不变").assertExists()
            if(visualEnabled())showSection("finance-repay-review-targets");shot("$theme-$language-6-allocation")
            tapTag("finance-ledger-confirm")
            ui.waitUntil(15000){vm.financialLedgerReview.value==null&&vm.statementReturn.value==null&&!vm.busy.value}
            ui.waitUntil(10000){ui.onAllNodesWithTag("finance-flow").fetchSemanticsNodes().isEmpty()}
            ui.onNodeWithTag("sheet-header").assertDoesNotExist()
            val status=ui.onNodeWithTag("statement-status-"+row)
            status.assertIsDisplayed()
            status.assert(hasText(if(language=="ja")"照合済み" else "已对上") or hasText(if(language=="ja")"関連付け済み" else "已关联",substring=true))
            shot("$theme-$language-6-return")
            val saved=runBlocking{repo.financialReviewState(book)}
            assertEquals(1,saved.ledger.postings.count{it.accountId==bank&&it.deltaMinor<0})
            assertEquals(800L,saved.ledger.balance(saved.ledger.accounts.first{it.id==card}))
            ui.runOnIdle{vm.openAccountPage(card,"rules","statement","2026-10")}
            tapTag("finance-period-2026-09")
            ui.onNodeWithTag("request-repay").assertIsDisplayed().assert(hasText(if(language=="ja")"記録済みの引落を見る" else "查看已记扣款",substring=true))
            ui.onNodeWithTag("request-recorded").assert(hasAnyDescendant(hasText("みどり銀行",substring=true)))
            shot("$theme-$language-debit-recorded")
            tapTag("request-repay");tapTag("finance-flow-close")
            tapTag("sheet-close")
            for(account in listOf(card,bank)){
                ui.runOnIdle{vm.openAccountPage(account,"account-records")}
                ui.onNodeWithTag("page-scroll").performScrollToNode(hasTestTag("event-$event"))
                val label=if(account==card){if(language=="ja")"カード債務の減少" else "卡欠款减少"}else if(language=="ja")"口座から出金" else "银行支出"
                ui.onNodeWithTag("event-$event").assert(hasText(label,substring=true) or hasAnyDescendant(hasText(label,substring=true)))
                shot("$theme-$language-debit-"+if(account==card)"card" else "bank")
            }
        }
    }

    @Test fun saisonMixedChargesBecomeKnownWhenTwoActualDebitsCoverTheGroup() = runBlocking {
        fun yen(amount:Long)=Money(Currency.JPY,amount)
        val date="2026-12-04"
        val book=repo.createBook("分次清偿",Currency.JPY,"objects","zh",startDate="2026-10-01")
        val bank=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,yen(120000),"2026-10-01")
        val card=repo.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,yen(457076),"2026-10-01")
        for((name,p,i) in listOf(Triple("一括",101887L,0L),Triple("利息",1114L,3886L))){
            repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(book,ManualFinancialPlanInput(card,name,FinanceMode.SINGLE,
                listOf(KnownBillInput(date,p+i,p,i,bank)),principalMinor=p,opening=true)))!!
        }
        fun payment(amount:Long)=FinancialRepaymentInput(bank,card,yen(amount),date,periodPaymentDate=date)
        val first=repo.previewRepayment(book,payment(41849))
        assertEquals(ClearingSource.NONE,first.change!!.repayment!!.clearingSource)
        val id=repo.commitFinancialLedger(first)!!
        val last=repo.previewRepayment(book,payment(65038))
        assertEquals(id,last.priorPayments.single().event.id)
        assertEquals(354075L,last.after.balance(last.after.accounts.single{it.id==card}))
        repo.commitFinancialLedger(last)!!
        val result=repo.financialReviewState(book).ledger
        assertTrue(result.repayments.all{it.clearingSource==ClearingSource.DERIVED})
        assertEquals(2,result.postings.count{it.accountId==bank})
        assertEquals(103001L,result.repayments.sumOf{it.principalMinor!!})
        assertEquals(3886L,result.repayments.sumOf{it.interestMinor!!+it.feeMinor!!})
    }

    @Test fun saisonHomeDebitAndLegacyPreviewAcrossLooks() {
        for((theme,language) in testLooks(this)){
            val due="2026-12-04"
            fun yen(n:Long)=Money(Currency.JPY,n)
            val (book,bank,card)=runBlocking{
                val b=repo.createBook("Saison",Currency.JPY,theme,language,startDate="2026-10-01")
                val a=repo.saveAccount(b,"ゆうちょ",AccountType.BANK,Currency.JPY,yen(60000),"2026-10-01")
                val c=repo.saveAccount(b,"Saison",AccountType.CREDIT,Currency.JPY,yen(120000),"2026-10-01")
                repeat(27){n->
                    val amount=if(n==26)2887L else 4000L
                    repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(c,"Saison ${n+1}",FinanceMode.SINGLE,
                        listOf(KnownBillInput(due,amount,amount,0,a)),principalMinor=amount,opening=true)))!!
                }
                val january=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(c,"1月",FinanceMode.SINGLE,
                    listOf(KnownBillInput("2027-01-04",1000,1000,0,a)),principalMinor=1000,opening=true)))!!
                val januaryBill=db.financialDao().bills(b,january).single().id
                val legacy=repo.commitFinancialLedger(repo.previewRepayment(b,FinancialRepaymentInput(a,c,yen(50),"2026-11-01",
                    principal=yen(50),interest=yen(0),fee=yen(0),allocations=listOf(RepaymentAllocationInput(januaryBill,null,50,0,0)),cashOnly=true)))!!
                db.openHelper.writableDatabase.execSQL("UPDATE financial_repayments SET legacyPending=1 WHERE eventId=?",arrayOf(legacy))
                val unresolved=repo.commitFinancialLedger(repo.previewRepayment(b,FinancialRepaymentInput(a,c,yen(20),"2026-11-02",cashOnly=true)))!!
                db.openHelper.writableDatabase.execSQL("UPDATE financial_repayments SET legacyPending=1 WHERE eventId=?",arrayOf(unresolved))
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true));vm.preferences.select(b);Triple(b,a,c)
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("home")}
            val group="outlook-group-$card:$due:$bank:JPY"
            ui.onNodeWithTag(group).scrollIfScrollable();shot("$theme-$language-saison-home")
            tapTag(group)
            val paid=textField((if(language=="ja")"実出金総額" else "实际扣款总额")+" · JPY")
            paid.assertTextEquals("106887");top();shot("$theme-$language-saison-form")
            paid.performScrollTo().performTextReplacement("41849")
            tapTag("finance-repay-preview")
            ui.waitUntil(10000){vm.financialLedgerReview.value!=null}
            assertEquals(ClearingSource.DERIVED,vm.financialLedgerReview.value!!.change!!.repayment!!.clearingSource)
            assertEquals(41849L,vm.financialLedgerReview.value!!.change!!.repayment!!.principalMinor)
            assertEquals(41849L,vm.financialLedgerReview.value!!.unallocatedPrincipalMinor)
            shot("$theme-$language-saison-partial")
            val partial=vm.financialLedgerReview.value!!
            val timeline=partial.after.cashTimeline(partial.before.finance,LocalDate.parse(due),LocalDate.parse("2027-01-05"))
            assertEquals(65038L,timeline.upcomingPaymentGroups().first().cashRequiredMinor)
            tapTag("finance-ledger-confirm")
            ui.waitUntil(15000){vm.financialLedgerReview.value==null&&!vm.busy.value}
            runBlocking{
                val saved=repo.financialReviewState(book)
                val payment=saved.ledger.repayments.single{it.periodPaymentDate==due}
                assertEquals(41849L,payment.periodCreditMinor)
                val remaining=saved.ledger.cashTimeline(saved.finance,LocalDate.parse(due),LocalDate.parse("2027-01-05"))
                assertEquals(65038L,remaining.upcomingPaymentGroups().first().cashRequiredMinor)
                assertEquals("2027-01-04",remaining.upcomingPaymentGroups()[1].key.scheduledDate)
                assertEquals(78151L,saved.ledger.balance(saved.ledger.accounts.single{it.id==card}))
            }
            tapTag(group);paid.assertTextEquals("65038")
            tapTag("finance-repay-details");showSection("finance-repay-details");shot("$theme-$language-saison-composition")
            tapTag("finance-repay-preview");ui.waitUntil(15000){vm.financialLedgerReview.value!=null}
            val full=vm.financialLedgerReview.value!!
            assertEquals(due,full.repaymentInput!!.date);assertEquals(27,(full.priorPayments.flatMap{it.repaymentAllocations}.map{it.billId}+full.repaymentInput!!.allocations.map{it.billId}).distinct().size)
            assertEquals(ClearingSource.DERIVED,full.change!!.repayment!!.clearingSource)
            ui.onNodeWithText(if(language=="ja")"請求 27 件すべて精算済み" else "27 笔账单全部结清").assertExists()
            showSection("finance-repay-review-targets");shot("$theme-$language-saison-funds")
            tapTag("finance-repay-review-expand")
            showSection("finance-repay-review-expand");shot("$theme-$language-saison-funds-expanded")
            tapTag("finance-ledger-confirm");ui.waitUntil(15000){vm.financialLedgerReview.value==null&&!vm.busy.value}
            val state=runBlocking{repo.financialReviewState(book)}
            assertEquals(2,state.ledger.postings.count{it.accountId==bank && it.date==due})
            assertEquals(13113L,state.ledger.balance(state.ledger.accounts.single{it.id==card}))
            assertFalse(state.ledger.financialAttention(state.finance,due,timeline,emptySet()).any{it.reason=="PENDING_CLEARING"})
            ui.runOnIdle{vm.navigate("accounts")};tapTag("account-$card")
            ui.onNodeWithTag("legacy-repayment-open").scrollIfScrollable();shot("$theme-$language-saison-card")
            tapTag("legacy-repayment-open");ui.waitUntil(10000){ui.onAllNodesWithTag("legacy-repayment-apply").fetchSemanticsNodes().isNotEmpty()}
            shot("$theme-$language-saison-legacy")
            tapTag("legacy-repayment-apply")
            ui.waitUntil(10000){vm.financialState.value?.repayments?.count{it.legacyPending}==1&&!vm.busy.value}
            tapTag("legacy-repayment-open")
            ui.onNodeWithText(if(language=="ja")"元の支払に追記" else "补充原付款").performScrollTo().performClick()
            tapTag("finance-repay-preview")
            ui.waitUntil(10000){vm.financialLedgerReview.value!=null}
            assertEquals(ClearingSource.NONE,vm.financialLedgerReview.value!!.change!!.repayment!!.clearingSource)
            tapTag("finance-ledger-confirm")
            ui.waitUntil(10000){vm.financialState.value?.repayments?.none{it.legacyPending}==true&&!vm.busy.value}
        }
    }

    @Test fun existingCrossCurrencyPaymentRetainsFeesTransferAndMultipleAllocationsWhenEdited() {
        for((theme,language) in testLooks(this)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val b=repo.createBook("已有付款 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val reserve=repo.saveAccount(b,"予備資金",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-10-01")
                val bank=repo.saveAccount(b,"支払銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                val loan=repo.saveAccount(b,"人民元借入",AccountType.LOAN,Currency.CNY,Money(Currency.CNY,100000),"2026-10-01")
                val transfer=repo.commitEntryReview(b,repo.previewEntry(b,EntryDraft(kind=EntryKind.TRANSFER,accountId=reserve,toAccountId=bank,amount="30000",toAmount="30000",date="2026-10-10",toDate="2026-10-10",fromConfirmed=true,toConfirmed=true)))!!
                val category=repo.saveCategory(b,"仮払",EntryKind.EXPENSE,null)
                val existing=repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=category,amount="20100",date="2026-10-14",settlementDate="2026-10-15",merchant="既存返済"))
                val plan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(loan,"二期契約",FinanceMode.FIXED_LOAN,listOf(KnownBillInput("2026-10-20",50500,50000,500,bank),KnownBillInput("2026-11-20",50500,50000,500,bank)),principalMinor=100000,opening=true)))!!
                vm.preferences.select(b);listOf(b,bank,loan,transfer,existing,plan)
            }
            val(book,bank,loan,transfer,existing)=ids;val plan=ids[5]
            fun snapshot()=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")};tapTag("account-$loan");tapTag("finance-tab-manage");tapTag("finance-manage-records");tapTag("finance-add-repayment")
            tapTag("finance-repay-link-existing");tapTag("select-trigger-"+text("付款来源","支払の記録"))
            ui.onNode(hasText("既存返済",substring=true) and hasAnyAncestor(hasTestTag("select-menu-frame"))).performScrollTo().performClick()
            textField(text("实际扣款总额","実出金総額")+" · JPY").assertTextEquals("20100")
            tapTag("select-trigger-"+text("先前的换汇或转账","先行する両替・振替"))
            ui.onNode(hasText("10/10 · 予備資金 → 支払銀行 · ¥30,000") and hasAnyAncestor(hasTestTag("select-menu-frame"))).performScrollTo().performClick()
            tapTag("repay-basis-1")
            for((label,value) in listOf(text("平台实际收到","返済先の実受取額") to "1010.00",text("已还本金","返済元金") to "1000.00",text("实付利息","実支払利息") to "6.00",text("平台费用","返済先手数料") to "4.00"))textField(label+" · CNY").performScrollTo().performTextReplacement(value)
            textField(text("利息及平台费用统计合计","利息・返済先手数料の集計合計")+" · JPY").performScrollTo().performTextReplacement("200")
            textField(text("总扣款内含付款端费用","実出金総額に含む出金側手数料")+" · JPY").performScrollTo().performTextReplacement("100")
            tapTag("finance-repay-multiple-targets")
            val bills=vm.financialState.value!!.bills.filter{it.planId==plan}.sortedBy{it.number}
            tapTag("repay-pick-bills");for(bill in bills)tapTag("repay-picker-${bill.id}");tapTag("repay-picker-apply")
            for(i in 0..1) {
                val ancestor="finance-repay-allocation-$i"
                tapTag("finance-repay-row-$i")
                for((label,value) in listOf(text("分配本金","充当元金") to "500.00",text("分配利息","充当利息") to "3.00",text("分配费用","充当手数料") to "2.00"))textField(label,ancestor).performScrollTo().performTextReplacement(value)
            }
            tapTag("finance-repay-preview");ui.waitUntil(10000){vm.financialLedgerReview.value!=null&&!vm.busy.value}
            val review=vm.financialLedgerReview.value!!
            assertEquals("2026-10-15",review.repaymentInput!!.date);assertTrue(review.balances.none{it.account.id==bank});assertEquals(transfer,review.repaymentInput!!.linkedTransferEventId);assertEquals(2,review.repaymentInput!!.allocations.size)
            tapTag("finance-ledger-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.financialLedgerReview.value==null&&snapshot().repayments.isNotEmpty()}
            assertEquals(9900L,snapshot().balance(snapshot().accounts.first{it.id==bank}));assertEquals(0L,snapshot().balance(snapshot().accounts.first{it.id==loan}));assertEquals(2,snapshot().events.size)
            tapTag("finance-repayment-$existing");tapTag("finance-edit-repayment-$existing");tapTag("finance-repay-details")
            textField(text("实际扣款总额","実出金総額")+" · JPY").assertTextEquals("20100")
            textField(text("平台实际收到","返済先の実受取額")+" · CNY").assertTextEquals("1010.00")
            textField(text("利息及平台费用统计合计","利息・返済先手数料の集計合計")+" · JPY").assertTextEquals("200")
            textField(text("总扣款内含付款端费用","実出金総額に含む出金側手数料")+" · JPY").assertTextEquals("100")
            tapTag("finance-repay-row-1")
            textField(text("分配本金","充当元金"),"finance-repay-allocation-1").assertTextEquals("500.00")
            ui.onNodeWithTag("select-trigger-"+text("先前的换汇或转账","先行する両替・振替")).assert(hasText("10/10 · 予備資金 → 支払銀行 · ¥30,000"))
            ui.onNodeWithTag("finance-repay-allocation-summary").assert(hasAnyDescendant(hasText(text("本金 CN¥1,000.00 · 利息 CN¥6.00 · 费用 CN¥4.00","元金 CN¥1,000.00 · 利息 CN¥6.00 · 手数料 CN¥4.00"))))
            if(visualEnabled()) {
                showSection("finance-repay-allocation-summary");shot("$theme-$language-repayment-existing-summary")
                if(visualEnabled())showSection("finance-repay-details");shot("$theme-$language-repayment-existing-details")
                if(visualEnabled())showSection("finance-repay-link-existing");shot("$theme-$language-repayment-existing-links")
                if(visualEnabled())showSection("finance-repay-allocation-1");shot("$theme-$language-repayment-existing-multiple")
            }
            // Collapsing sections never deletes their original values.
            tapTag("finance-repay-details");tapTag("finance-repay-link-existing");tapTag("finance-repay-multiple-targets")
            tapTag("finance-repay-preview");ui.waitUntil(10000){vm.financialLedgerReview.value!=null&&!vm.busy.value}
            assertEquals(review.repaymentInput!!.copy(sourceFeeBase=Money(Currency.JPY,100),expectedEventRevision=snapshot().visibleById.getValue(existing).revision),vm.financialLedgerReview.value!!.repaymentInput)
            tapTag("finance-ledger-confirm");ui.waitUntil(10000){!vm.busy.value&&vm.financialLedgerReview.value==null}
            assertEquals(2,snapshot().events.size);assertEquals(9900L,snapshot().balance(snapshot().accounts.first{it.id==bank}));assertNull(vm.error.value)
        }
    }
}

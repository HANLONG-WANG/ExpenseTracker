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
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*

@RunWith(AndroidJUnit4::class)
class FinancialOutlookFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    @get:Rule(order=1) val failureArtifacts=RegressionFailureArtifacts(ui)
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    @Before fun open() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-25T00:00:00Z"),ZoneId.of("Asia/Tokyo")))
        vm=AppViewModel(repo,testPreferences.preferences, testReferenceRates(testPreferences.preferences,repo.clock))
        ui.setContent{NativeApp(vm)}
    }
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    private fun tapTag(tag:String,ancestor:String?=null) {
        finishFinancialInputBeforeTap(ui,tag)
        val matcher=if(ancestor==null)hasTestTag(tag)else hasTestTag(tag) and hasAnyAncestor(hasTestTag(ancestor))
        ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()}
        val node=ui.onNode(matcher)
        if(tag!="finance-back")node.scrollIfScrollable();ui.waitForIdle()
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
    /** Previews, forms with a saved draft and the calendar are read in the background, which Compose being idle does not cover. */
    private fun shown(matcher:SemanticsMatcher):SemanticsNodeInteraction {
        ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()}
        return ui.onNode(matcher)
    }
    private fun shown(tag:String)=shown(hasTestTag(tag))
    private fun textField(label:String)=shown("field-$label")
    private fun shot(name:String) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(350,5000)
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File(context.getExternalFilesDir(null),"phase-c-outlook/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
        if(name.endsWith("-ime")||name.endsWith("-history")) {
            val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(file.parentFile,"$name-screen.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
    @Test fun riskCalendarAndIncomeActionsUseTheSameAccountsInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@FinancialOutlookFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val b=repo.createBook("資金 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"引落銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100),"2026-10-01")
                val other=repo.saveAccount(b,"他口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,500),"2026-10-01")
                val plan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"翌月カード",FinanceMode.SINGLE,listOf(KnownBillInput("2026-11-05",500,500,0,bank)),principalMinor=500,opening=true)))!!
                val bill=db.financialDao().bills(b,plan).single().id
                val income=repo.commitExpectedIncome(repo.previewExpectedIncome(b,ExpectedIncomeInput("給与見込み",Money(Currency.JPY,600),"2026-10-31",bank)))!!
                vm.preferences.select(b);listOf(b,bank,other,card,bill,income)
            }
            val book=ids[0];val bank=ids[1];val other=ids[2];val bill=ids[4];val income=ids[5]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("home")}
            // Home names the account, the first short day and the gap in one line; the full facts are on the forecast page.
            ui.waitUntil(10000){ui.onAllNodesWithTag("cash-risk-open-$bank").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("cash-risk-open-$bank").performScrollTo().assert(hasText(text("引落銀行 11/5 起差 ¥400","引落銀行 11/5 から ¥400 不足")));shot("$theme-$language-home-risk")
            tapTag("cash-risk-open-$bank");shot("$theme-$language-actions")
            tapTag("risk-transfer-$bank")
            ui.waitUntil(10000){vm.entry.value?.kind==EntryKind.TRANSFER}
            assertEquals(other,vm.entry.value!!.accountId);assertEquals(bank,vm.entry.value!!.toAccountId)
            ui.runOnIdle{vm.leaveEntry(book,false,"home")}
            ui.waitUntil(10000){!vm.busy.value&&(vm.state.value as? AppState.Ready)?.snapshot?.draft==null}
            runBlocking{repo.saveDraft(book,EntryDraft(kind=EntryKind.INCOME,accountId=other,amount="42",date="2026-10-25",note="unfinished"))}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.draft?.note=="unfinished"}
            tapTag("cash-risk-open-$bank");tapTag("risk-actual-income-$bank")
            ui.onNodeWithTag("draft-resume").performClick()
            ui.waitUntil(10000){vm.entry.value?.note=="unfinished"}
            assertEquals(other,vm.entry.value!!.accountId);assertEquals("42",vm.entry.value!!.amount)
            ui.runOnIdle{vm.leaveEntry(book,false,"home")}
            ui.waitUntil(10000){!vm.busy.value&&(vm.state.value as? AppState.Ready)?.snapshot?.draft==null}
            tapTag("cash-risk-open-$bank");tapTag("risk-actual-income-$bank")
            ui.waitUntil(10000){vm.entry.value?.kind==EntryKind.INCOME}
            assertEquals(bank,vm.entry.value!!.accountId);assertEquals("",vm.entry.value!!.amount)
            ui.runOnIdle{vm.leaveEntry(book,false,"home")}
            ui.waitUntil(10000){!vm.busy.value&&(vm.state.value as? AppState.Ready)?.snapshot?.draft==null}
            tapTag("cash-risk-open-$bank");tapTag("risk-expected-income-$bank")
            shown("select-trigger-"+text("到账账户","入金口座")).assert(hasText("引落銀行 · JPY"))
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true") {
                tapTag("field-"+text("名称","名前"))
                ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
                shot("$theme-$language-expected-ime")
                InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                ui.waitForIdle()
            }
            tapTag("sheet-close")
            ui.runOnIdle{vm.navigate("accounts")}
            shown("cash-risk-open-$bank")
            shown("accounts-forecast").performScrollTo()
            shot("$theme-$language-accounts-risk-links")
            tapTag("accounts-calendar")
            tapTag("payment-calendar-next");ui.onNodeWithTag("payment-calendar-month").assertTextEquals("2026年11月")
            shown("outlook-item-bill:$bill").performScrollTo();shot("$theme-$language-calendar")
            tapTag("outlook-item-bill:$bill")
            tapTag("finance-flow-close");tapTag("payment-calendar-prev")
            tapTag("outlook-item-income:$income");tapTag("outlook-income-edit")
            textField(text("名称","名前")).assertTextEquals("給与見込み")
            tapTag("sheet-close")
            tapTag("calendar-open-forecast")
            ui.waitUntil(10000){vm.route.value=="forecast"&&ui.onAllNodesWithTag("cash-risk-$bank").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("cash-risk-$bank").performScrollTo();shot("$theme-$language-forecast")
            tapTag("cash-account-picker");tapTag("cash-account-$other")
            ui.onNodeWithTag("cash-open-bill:$bill").assertDoesNotExist()
            tapTag("cash-account-picker");tapTag("cash-account-all")
            shown("cash-open-bill:$bill").assertHasClickAction()
            val snapshot=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertTrue(snapshot.events.isEmpty());assertEquals(100L,snapshot.balance(snapshot.accounts.first{it.id==bank}));assertEquals(600L,snapshot.expectedIncomes.single().amountMinor)
            tapTag("forecast-range-0")
            tapTag("cash-risk-open-$bank")
            shown(hasText("2026/11/24",substring=true)).assertExists()
            tapTag("risk-transfer-$bank")
            ui.waitUntil(10000){vm.entry.value?.toAccountId==bank}
            textField(text("转出金额","出金額")+" · JPY").performScrollTo().performTextReplacement("400")
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value&&vm.route.value=="ledger"}
            // The tab bar rides on the keyboard, which only starts closing once the ledger has replaced the form.
            ui.waitUntil(10000){ui.onAllNodesWithTag("ledger-view-tabs").fetchSemanticsNodes().isNotEmpty()}
            ui.settleKeyboard()
            ui.onNodeWithTag("nav-accounts").assertIsDisplayed().performClick();ui.waitForIdle()
            assertEquals("$theme-$language","accounts",vm.route.value)
            tapTag("accounts-forecast")
            ui.waitUntil(10000){ui.onAllNodesWithTag("forecast-budget").fetchSemanticsNodes().isNotEmpty()&&ui.onAllNodesWithTag("cash-risk-$bank").fetchSemanticsNodes().isEmpty()}
            val resolved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(500L,resolved.balance(resolved.accounts.first{it.id==bank}));assertEquals(9600L,resolved.balance(resolved.accounts.first{it.id==other}))
            assertEquals(1,resolved.events.size);assertEquals("TRANSFER",resolved.events.single().kind)
            assertEquals("PENDING",resolved.expectedIncomes.single().status);assertEquals(600L,resolved.expectedIncomes.single().amountMinor)
            val risk=resolved.cashTimeline(runBlocking{db.financialDao().graph(book).first()!!},LocalDate.parse("2026-10-25"),LocalDate.parse("2026-11-30")).accountRisks().first{it.opening.account.id==bank}
            assertEquals(0L,risk.currentGapMinor);assertEquals(0L,risk.maximumGapMinor);assertEquals(0L,risk.includingIncomeGapMinor)
            ui.onNodeWithTag("page-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
            shot("$theme-$language-risk-resolved")

            val (overdue,deferred)=runBlocking {
                val card=ids[3]
                val cat=repo.saveCategory(book,"通信",EntryKind.EXPENSE,null)
                val latePlan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(book,
                    ManualFinancialPlanInput(card,"引落確認",FinanceMode.SINGLE,listOf(KnownBillInput("2026-10-24",620,620,0,bank)))))!!
                repo.commitFinancialRule(repo.previewFinancialRule(book,card,FinancialRuleVersion("",book,card,FinanceMode.SINGLE,
                    "2026-10-01","Asia/Tokyo",BillingRule(31,true,1,10,bank))))
                val source=repo.saveEntry(book,EntryDraft(accountId=card,categoryId=cat,date="2026-10-20",amount="1100",
                    merchant="月指定",cardPaymentChoice="DEFERRED",cardPaymentMonth="2026-11"))
                repo.saveRecurrence(book,RecurrenceInput("未定の請求",bank,cat,null,null,true,RecurrenceFrequency.MONTHLY,"2026-11-24"))
                val f=db.financialDao().graph(book).first()!!
                f.bills.single{it.planId==latePlan}.id to f.bills.single{b->f.plans.any{it.id==b.planId&&it.sourceEventId==source}}.id
            }
            ui.runOnIdle{vm.navigate("home")}
            val gap=hasTestTag("cash-risk-open-$bank") and hasText(text("引落銀行 10/25 起差 ¥120","引落銀行 10/25 から ¥120 不足"))
            ui.waitUntil(10000){ui.onAllNodes(gap).fetchSemanticsNodes().isNotEmpty()}
            ui.onNode(gap).performScrollTo();shot("$theme-$language-home-first-gap")
            ui.runOnIdle{vm.navigate("forecast")}
            val riskCard=shown("cash-risk-open-$bank").performScrollTo()
            riskCard.assert(hasText("10/25",substring=true) and hasText("¥120") and hasText(text("11/24 起余额未知","11/24 以降の残高は不明"),substring=true))
            // Nothing past the unknown date is presented as the largest gap.
            riskCard.assert(!hasText(text("最多差","最大不足"),substring=true))
            if(visualEnabled())ui.waitUntil(10000){vm.notice.value==null}
            shot("$theme-$language-first-gap-then-unknown")
            ui.runOnIdle{vm.navigate("accounts")};tapTag("accounts-calendar")
            tapTag("outlook-item-bill:$overdue")
            val check=shown("finance-debit-check")
            check.assert(hasAnyDescendant(hasText("¥620")) and hasAnyDescendant(hasText("10/24 · 引落銀行")))
            shot("$theme-$language-overdue-check")
            tapTag("finance-debit-unpaid")
            tapTag("outlook-item-bill:$overdue")
            tapTag("debit-correct")
            textField(text("本期金额","今回の金額")).performScrollTo().performTextReplacement("630")
            textField(text("其中本金","うち元金")).performScrollTo().performTextReplacement("")
            textField(text("其中息费","うち利息・手数料")).performScrollTo().performTextReplacement("")
            tapTag("finance-bill-preview")
            shown(hasText(text("本期本金未知","当期元金が不明"))).performScrollTo()
            shot("$theme-$language-confirm-total-only")
            tapTag("finance-fix-plan.confirmedPrincipal")
            textField(text("其中本金","うち元金")).assertIsDisplayed()
            textField(text("本期金额","今回の金額")).assertTextContains("630",substring=true)
            tapTag("finance-bill-preview")
            tapTag("finance-bill-confirm");tapTag("finance-debit-unpaid")
            ui.runOnIdle{vm.navigate("accounts")};tapTag("accounts-calendar");tapTag("payment-calendar-next")
            ui.waitUntil(10000){ui.onAllNodesWithTag("outlook-item-bill:$deferred").fetchSemanticsNodes().isNotEmpty()}
            val feeRow=ui.onNodeWithTag("outlook-item-bill:$deferred").performScrollTo()
            feeRow.assert(hasText("≈ −¥1,100") or hasAnyDescendant(hasText("≈ −¥1,100")))
            feeRow.assert(hasText(text("费用未确认，金额是估算","手数料が未確定・金額は見込み"),substring=true) or hasAnyDescendant(hasText(text("费用未确认，金额是估算","手数料が未確定・金額は見込み"),substring=true)))
            shot("$theme-$language-future-fee-estimate")
            assertNull(vm.error.value)
        }
    }
    @Test fun homeNextPaymentsMergeOneCardDebitAndLeaveOrdinaryEntriesOut() {
        for((theme,language) in testLooks(this@FinancialOutlookFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,bank,groups)=runBlocking {
                val b=repo.createBook("付款一覧 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"引落銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),"2026-10-01")
                val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                val cat=repo.saveCategory(b,"買物",EntryKind.EXPENSE,null)
                repo.commitFinancialRule(repo.previewFinancialRule(b,card,FinancialRuleVersion("",b,card,FinanceMode.SINGLE,"2026-10-01","Asia/Tokyo",BillingRule(31,true,1,5,bank))))
                listOf("スーパー" to "1000","レストラン" to "2000","薬局" to "3000").forEach{(m,a)->
                    repo.saveEntry(b,EntryDraft(accountId=card,categoryId=cat,amount=a,date="2026-10-20",merchant=m,cardPaymentChoice="SINGLE"))}
                // A bank expense dated in the future is a ledger entry, not a payment to prepare.
                repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=cat,amount="500",date="2026-10-28",merchant="予約の買物"))
                repo.saveRecurrence(b,RecurrenceInput("家賃",bank,cat,Money(Currency.JPY,80000),null,false,RecurrenceFrequency.MONTHLY,"2026-11-01"))
                val bills=listOf("今月未払" to "2026-10-29","支払記録" to "2026-10-29","支払済" to "2026-10-30").map{(name,date)->
                    val plan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,name,FinanceMode.SINGLE,
                        listOf(KnownBillInput(date,100,100,0,bank)))))!!
                    db.financialDao().bills(b,plan).single().id
                }
                val yen=Money(Currency.JPY,200)
                repo.commitFinancialLedger(repo.previewRepayment(b,FinancialRepaymentInput(bank,card,yen,"2026-10-25",received=yen,principal=yen,interest=Money(Currency.JPY,0),fee=Money(Currency.JPY,0),
                    cashOnly=true,allocations=bills.drop(1).map{RepaymentAllocationInput(it,principalMinor=100,interestMinor=0,feeMinor=0)})))
                val ledger=repo.snapshot(repo.dao.book(b)!!).first()
                val timeline=ledger.cashTimeline(db.financialDao().graph(b).first()!!,LocalDate.parse("2026-10-25"),LocalDate.parse("2026-11-30"))
                vm.preferences.select(b);Triple(b,bank,timeline.upcomingPaymentGroups())
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("home")}
            val cardRow=hasText(text("カード · 3笔","カード · 3件"))
            ui.waitUntil(10000){ui.onAllNodes(cardRow).fetchSemanticsNodes().isNotEmpty()}
            fun rows(prefix:String)=ui.onAllNodes(SemanticsMatcher("outlook $prefix"){it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.TestTag){""}.startsWith("outlook-item-$prefix")})
            rows("bill:").assertCountEquals(1);rows("posting:").assertCountEquals(0);rows("occurrence:").assertCountEquals(1)
            ui.onNode(cardRow).performScrollTo()
            ui.onAllNodesWithText("−¥6,000",substring=true).onFirst().assertExists()
            shot("$theme-$language-home-next-payments")
            ui.onNode(cardRow).performClick()
            tapTag("finance-flow-close")
            val debit=groups.single{it.funding.size==3}
            val groupTag="outlook-group-${debit.key.stableKey}"
            val bill=debit.members.first().id
            val mixed=groups.single{it.paid.isNotEmpty()}
            val mixedTag="outlook-group-${mixed.key.stableKey}"
            tapTag("outlook-item-${mixed.funding.single().id}")
            shown("finance-repay-preview");tapTag("finance-flow-close")
            ui.runOnIdle{vm.navigate("accounts")};tapTag("accounts-calendar")
            shown(mixedTag).assert(hasText(text("另有 1 笔已付，欠款未减","ほか 1 件は支払済み・残債未反映")))
            tapTag(mixedTag)
            ui.onNodeWithTag("outlook-item-${mixed.funding.single().id}").assertExists()
            ui.onNodeWithTag("outlook-item-${mixed.paid.single().id}").performScrollTo()
            shot("$theme-$language-calendar-mixed-paid")
            tapTag("payment-calendar-next")
            ui.waitUntil(10000){ui.onAllNodesWithTag(groupTag).fetchSemanticsNodes().isNotEmpty()}
            val summary=ui.onNodeWithTag(groupTag).performScrollTo()
            summary.assert(hasText("−¥6,000",substring=true))
            ui.onNodeWithTag("outlook-item-$bill").assertDoesNotExist()
            shot("$theme-$language-calendar-group-collapsed")
            tapTag(groupTag);debit.members.forEach{ui.onNodeWithTag("outlook-item-${it.id}").assertExists()}
            ui.onNodeWithTag("outlook-item-${debit.members.last().id}").performScrollTo()
            shot("$theme-$language-calendar-group-expanded")
            tapTag("outlook-item-$bill")
            tapTag("finance-flow-close")
            ui.waitUntil(10000){ui.onAllNodesWithTag("outlook-item-$bill").fetchSemanticsNodes().isNotEmpty()}
            ui.runOnIdle{vm.navigate("home")};tapTag("cash-risk-open-$bank")
            tapTag(groupTag,"sheet-body-content")
            ui.onNodeWithTag("outlook-item-${debit.members.last().id}").performScrollTo()
            shot("$theme-$language-risk-group-expanded")
            ui.onNodeWithTag("risk-timeline").performScrollTo().assertIsDisplayed()
            tapTag("sheet-close")
            ui.runOnIdle{vm.navigate("accounts")};tapTag("account-$bank")
            val bankGroup="bank-group-2026-10-29-${mixed.key.stableKey}"
            tapTag(bankGroup)
            val paidMember=ui.onNodeWithTag("bank-member-${mixed.paid.single().id}")
            paidMember.performScrollTo().assertTextContains(text("已付，欠款未减","支払済み・残債未反映"),substring=true)
            ui.onNodeWithTag("bank-day-2026-10-30").assertDoesNotExist()
            shot("$theme-$language-bank-mixed-clearing")
            assertNull(vm.error.value)
        }
    }

    @Test fun accountProblemsOpenWhereTheyAreFixedInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@FinancialOutlookFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val b=repo.createBook("口座点検 $theme $language",Currency.JPY,theme,language,startDate="2026-09-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                fun yen(minor:Long)=Money(Currency.JPY,minor)
                val bank=repo.saveAccount(b,"ゆうちょ",AccountType.BANK,Currency.JPY,yen(50000),"2026-10-01",statementReminderEnabled=false)
                val listed=repo.saveAccount(b,"三井住友",AccountType.BANK,Currency.JPY,yen(50000),"2026-09-01")
                val card=repo.saveAccount(b,"JCB",AccountType.CREDIT,Currency.JPY,yen(800),"2026-10-01",statementReminderEnabled=false)
                val category=repo.saveCategory(b,"生活",EntryKind.EXPENSE,null)
                val early=repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=category,date="2026-09-20",amount="300",merchant="書店"))
                repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"期首の請求",FinanceMode.SINGLE,
                    listOf(KnownBillInput("2026-11-27",800,800,0,bank)),800,complete=true,opening=true)))
                repo.saveAccount(b,"JCB",AccountType.CREDIT,Currency.JPY,yen(700),"2026-10-01",card)
                val rule=repo.saveRecurrence(b,RecurrenceInput("電気",bank,category,null,null,true,RecurrenceFrequency.MONTHLY,"2026-11-24"))
                val file=StatementFile("yohaku.statement",1,repo.id(),b,listed,"JPY","2026-09-01","2026-09-30","occurred_date",true,"通帳",emptyList(),
                    listOf(StatementRow(repo.id(),"2026-09-10","out",FileMoney("JPY","420"),"薬局")))
                repo.saveStatement(b,repo.previewStatement(b,FileProtocols.json.encodeToString(file)))
                vm.preferences.select(b);listOf(b,bank,listed,card,early,rule)
            }
            val (book,bank,listed,card,early)=ids
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            fun open(tag:String) {
                ui.runOnIdle{vm.navigate("reminders")}
                ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
                tapTag(tag)
            }
            // The statement row opens the period holding it, the early record itself, and the opening both ways to correct it.
            ui.runOnIdle{vm.navigate("reminders")}
            ui.waitUntil(10000){ui.onAllNodesWithTag("outlook-attention-unrecorded:$listed").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("outlook-attention-unrecorded:$listed").performScrollTo();shot("$theme-$language-health-list")
            open("outlook-attention-unrecorded:$listed")
            ui.waitUntil(10000){vm.route.value=="statements"}
            assertEquals(listed,vm.statementPeriod.value?.accountId);assertEquals("2026-09-30",vm.statementPeriod.value?.to)
            open("outlook-attention-early:$bank")
            shown("early-edit-account");shot("$theme-$language-health-early")
            tapTag("early-record-$early")
            ui.waitUntil(10000){vm.route.value=="detail"}
            open("outlook-attention-debt:$card:OPENING_PLANS_EXCEED")
            shown("opening-plans-correct");shot("$theme-$language-health-opening")
            tapTag("opening-plans-account")
            ui.waitUntil(10000){ui.onAllNodesWithTag("account-form").fetchSemanticsNodes().isNotEmpty()}
            tapTag("sheet-close")
            // Every month without an amount are one row, listed nowhere else, and it opens the rule itself.
            ui.runOnIdle{vm.navigate("reminders")}
            val cost=hasText("電気",substring=true) and hasClickAction()
            ui.waitUntil(10000){ui.onAllNodes(cost).fetchSemanticsNodes().isNotEmpty()}
            ui.onAllNodes(cost).assertCountEquals(1)
            // The bank's own "balance unknown" card is left out, so this row carries its date.
            ui.onNode(cost).assert(hasText(text("11/24 起余额未知","11/24 以降の残高は不明"),substring=true))
            ui.onNode(cost).performScrollTo();shot("$theme-$language-health-amount");ui.onNode(cost).performClick()
            ui.waitUntil(10000){vm.route.value=="recurring"&&ui.onAllNodesWithText(text("编辑固定支出","固定費を編集")).fetchSemanticsNodes().isNotEmpty()}
            tapTag("sheet-close")
            assertNull(vm.error.value)
        }
    }

    @Test fun cardRecurringPaymentsForecastBankDebitsAndNameMissingRulesInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@FinancialOutlookFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,bank,items)=runBlocking {
                val b=repo.createBook("カード周期 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"ゆうちょ",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01")
                val card=repo.saveAccount(b,"JCB",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                val bare=repo.saveAccount(b,"Saison",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                val category=repo.saveCategory(b,"通信",EntryKind.EXPENSE,null)
                repo.commitFinancialRule(repo.previewFinancialRule(b,card,FinancialRuleVersion("",b,card,FinanceMode.SINGLE,"2026-10-01","Asia/Tokyo",BillingRule(15,true,1,10,bank))))
                repo.saveRecurrence(b,RecurrenceInput("Galaxy Care",card,category,Money(Currency.JPY,1091),null,false,RecurrenceFrequency.MONTHLY,"2026-11-01",cardPaymentChoice="SINGLE"))
                repo.saveRecurrence(b,RecurrenceInput("動画配信",bare,category,Money(Currency.JPY,990),null,false,RecurrenceFrequency.MONTHLY,"2026-11-05",cardPaymentChoice="SINGLE"))
                val s=repo.snapshot(repo.dao.book(b)!!).first()
                val items=s.cashTimeline(db.financialDao().graph(b).first()!!,LocalDate.parse("2026-10-25"),LocalDate.parse("2027-01-23")).steps.map{it.item}.filter{it.kind=="CARD_RECURRENCE"}
                vm.preferences.select(b);Triple(b,bank,items)
            }
            // Ruled card: purchase 11/01 and 12/01 debit the bank on 12/10 and 1/10; the 1/01 purchase debits after the range.
            val debits=items.filter{it.issue==null}
            assertEquals(listOf("2026-12-10","2027-01-10"),debits.map{it.date})
            assertTrue(debits.all{it.accountId==bank&&it.accountDeltaMinor==-1091L&&it.name=="JCB · Galaxy Care"})
            val missing=items.filter{it.issue!=null}
            assertEquals(listOf("CARD_SINGLE_RULE_INCOMPLETE"),missing.map{it.issue}.distinct());assertEquals(3,missing.size)
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("reminders")}
            ui.waitUntil(10000){ui.onAllNodesWithTag("important-payment-${debits.first().id}").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("important-payment-${debits.first().id}").performScrollTo();shot("$theme-$language-card-recurring-forecast")
            ui.onNodeWithTag("important-payment-${missing.first().id}").performScrollTo()
            ui.onAllNodesWithText(text("一次付规则没填完，扣款日未知","一括払いの条件が途中・引落日不明"),substring=true).onFirst().assertExists()
            shot("$theme-$language-card-recurring-missing-rule")
            ui.runOnIdle{vm.navigate("home")}
            ui.waitUntil(10000){ui.onAllNodesWithTag("outlook-attention-${missing.first().id}").fetchSemanticsNodes().isNotEmpty()}
            debits.forEach{ui.onNodeWithTag("outlook-attention-${it.id}").assertDoesNotExist()}
            ui.onNodeWithTag("outlook-attention-${missing.first().id}").performScrollTo();shot("$theme-$language-card-recurring-attention")
            tapTag("outlook-attention-${missing.first().id}")
            ui.waitUntil(10000){vm.route.value=="rules"&&ui.onAllNodesWithTag("finance-edit-SINGLE").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("finance-tab-manage").assertIsSelected()
            ui.onNodeWithTag("finance-task-title").assertTextEquals(text("计算规则","計算条件"))
            ui.onNodeWithTag("lead-title").assertDoesNotExist()
            // Open the same account through the existing reminder handoff twice with new months.
            val accountId=missing.first().sourceId
            for(month in listOf("2026-11","2026-12")) {
                ui.runOnIdle {
                    vm.reminderItems.value=listOf(com.yohaku.expensetracker.domain.reminders.ReminderItem(book,"navigation-$month","DEADLINE","$month-10","JPY",null,"navigation",targetAccountId=accountId,targetMonth=month))
                    vm.reminderBook.value=book
                }
                ui.waitUntil(10000){vm.reminderBook.value==null && ui.onAllNodes(hasTestTag("finance-statement-month") and hasText("${month.take(4)}年${month.takeLast(2).toInt()}月")).fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("finance-tab-statement").assertIsSelected()
            }
            tapTag("finance-statement-previous")
            runBlocking{repo.saveAccount(book,"ゆうちょ 更新",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01",bank)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.accounts?.any{it.id==bank&&it.name=="ゆうちょ 更新"}==true}
            ui.onNodeWithTag("finance-statement-month").assert(hasText("2026年11月"))
            // No recorded purchase exists. The pending purchase itself must open the applicable rule's preview.
            runBlocking{repo.commitFinancialRule(repo.previewFinancialRule(book,accountId,FinancialRuleVersion("",book,accountId,FinanceMode.SINGLE,
                "2026-12-01","Asia/Tokyo",BillingRule(15,true,1,10,bank))))}
            ui.runOnIdle{vm.navigate("forecast")}
            tapTag("outlook-attention-${missing.first().id}")
            shown("debt-rule-start-confirm").assertExists()
            ui.onNodeWithText("2026-12-01 → 2026-11-05",substring=true).assertExists()
            shot("$theme-$language-recurring-rule-start")
            tapTag("debt-rule-start-confirm")
            ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("outlook-attention-${missing.first().id}").fetchSemanticsNodes().isEmpty()}
            assertTrue(runBlocking{repo.snapshot(repo.dao.book(book)!!).first().events.isEmpty()})
            assertNull(vm.error.value)
            ui.runOnIdle{vm.navigate("home")}
        }
    }
    @Test fun budgetStatesKeepActualOverrunPredictionAndUnknownSeparate() {
        val args=InstrumentationRegistry.getArguments()
        for((theme,language) in testLooks(this@FinancialOutlookFlowTest)) {
            val ids=runBlocking {
                val b=repo.createBook("预算状态",Currency.JPY,theme,language,startDate="2026-10-24")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true,budgetMinor=500))
                val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-24")
                val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,500),"2026-10-24")
                val category=repo.saveCategory(b,"日常",EntryKind.EXPENSE,null)
                repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=category,amount="100",date="2026-10-24"))
                vm.preferences.select(b);listOf(b,bank,card,category)
            }
            val (b,bank,card,category)=ids
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("forecast")}
            tapTag("forecast-budget-details")
            fun check(state:String,amount:String,name:String) {
                val card=hasTestTag("forecast-budget") and hasText(state) and hasText(amount)
                ui.waitUntil(10000){ui.onAllNodes(card).fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("forecast-budget-low-confidence").assertExists()
                ui.onNode(card).performScrollTo()
                shot("$theme-$language-budget-$name")
            }
            check(if(language=="ja")"予算・残り見込み"else"预算 · 月底还剩","≈ ¥100","normal")
            runBlocking{repo.updateBook(repo.dao.book(b)!!.copy(budgetMinor=300))}
            check(if(language=="ja")"予算・超過見込み"else"预算 · 月底可能超","≈ ¥100","projected")
            ui.runOnIdle{vm.navigate("home")}
            shown("home-budget-risk").assert(hasText("¥100",substring=true))
            tapTag("home-budget-risk")
            shown("forecast-budget-low-confidence")
            runBlocking{repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=category,amount="300",date="2026-10-25"))}
            check(if(language=="ja")"予算・超過"else"预算 · 已超","¥100","actual")
            // The note is the month's projected total, not the amount over.
            ui.onNodeWithTag("forecast-budget").assert(hasText("¥1,600",substring=true))
            runBlocking {
                repo.updateBook(repo.dao.book(b)!!.copy(budgetMinor=500))
                repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"未拆分费用",FinanceMode.SINGLE,
                    listOf(KnownBillInput("2026-10-28",500,null,null,bank)),500,opening=true)))
            }
            check(if(language=="ja")"予算"else"预算",if(language=="ja")"判定できません"else"无法判断","unknown")
            val snapshot=runBlocking{repo.snapshot(repo.dao.book(b)!!).first()}
            assertEquals(2,snapshot.events.size);assertEquals(400L,snapshot.monthExpense("2026-10"))
            assertEquals(9600L,snapshot.balance(snapshot.accounts.first{it.id==bank}))
        }
    }

}

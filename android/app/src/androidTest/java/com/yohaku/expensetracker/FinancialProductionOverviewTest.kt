package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.files.*
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.repository.*
import java.time.Instant
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

/** Real MainActivity, system bars, persistent Room and application ViewModel. */
@RunWith(AndroidJUnit4::class)
class FinancialProductionOverviewTest {
    @get:Rule val ui=createEmptyComposeRule()
    private val app get()=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as YohakuApplication
    private val repo get()=app.repository
    private var book:String?=null
    private var previous:String?=null
    private val additionalBooks=mutableListOf<String>()
    @Before fun rememberSelection(){DeviceClock.fixedInstant=Instant.parse("2026-10-16T03:00:00Z");previous=runBlocking{app.preferences.activeBook.first()}}
    @After fun cleanFixture(){DeviceClock.fixedInstant=null;runBlocking {
        previous?.let{app.preferences.select(it)}
        (listOfNotNull(book)+additionalBooks).forEach{id->repo.db.withTransaction {
            for(table in listOf("statement_batches","balance_observations","financial_plan_revisions","financial_bills","financial_plans","financial_rules","credit_limit_configs","expected_incomes","budgets","financial_drafts","occurrences","recurrences","categories","accounts"))repo.db.openHelper.writableDatabase.execSQL("DELETE FROM $table WHERE bookId=?",arrayOf(id))
            repo.db.openHelper.writableDatabase.execSQL("DELETE FROM books WHERE id=?",arrayOf(id))
        }}
    }
    }
    private fun tap(tag:String) {
        ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
        val node=ui.onNodeWithTag(tag)
        if(tag!="nav-accounts" && tag!="finance-back")node.scrollIfScrollable()
        node.performClick();ui.waitForIdle()
    }
    private fun center(node:SemanticsNodeInteraction) {
        node.scrollIfScrollable();ui.waitForIdle()
        val bounds=node.getUnclippedBoundsInRoot()
        val viewport=ui.onNodeWithTag("page-scroll").getUnclippedBoundsInRoot()
        val delta=((bounds.top+bounds.bottom-viewport.top-viewport.bottom)/2).value
        val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        ui.onNodeWithTag("page-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,delta*density)}
        ui.waitForIdle()
    }
    private fun shot(name:String) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(350,5000)
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix").orEmpty()
        val file=File(app.getExternalFilesDir(null),"phase-c-production-overview$suffix/$name.png");file.parentFile!!.mkdirs()
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun accountPaymentHomesAndMoreAcrossLooks() {
        val ids=runBlocking {
            val b=repo.createBook("引落予定",Currency.JPY,"magazine","zh",startDate="2026-10-01");book=b
            repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
            fun yen(n:Long)=Money(Currency.JPY,n)
            val bank=repo.saveAccount(b,"青空銀行",AccountType.BANK,Currency.JPY,yen(400),"2026-10-01")
            val other=repo.saveAccount(b,"中央銀行",AccountType.BANK,Currency.JPY,yen(20000),"2026-10-01")
            val card=repo.saveAccount(b,"ショッピング専用カード",AccountType.CREDIT,Currency.JPY,yen(123456789012),"2026-10-01")
            suspend fun bill(title:String,date:String,amount:Long,payer:String)=requireNotNull(repo.commitManualFinancialPlan(
                repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,title,FinanceMode.SINGLE,
                    listOf(KnownBillInput(date,amount,amount,0,payer)),principalMinor=amount,opening=true))))
            repo.saveAccount(b,"外币现金",AccountType.CASH,Currency.CNY,Money.parse("100",Currency.CNY),"2026-10-01")
            val overdue=bill("交通","2026-10-12",900,bank)
            bill("家電","2026-10-26",7000,bank)
            bill("衣類","2026-10-26",5000,bank)
            bill("書籍","2026-10-26",3200,other)
            val loan=repo.saveAccount(b,"教育ローン",AccountType.LOAN,Currency.JPY,yen(500),"2026-10-01")
            requireNotNull(repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(loan,"教育ローン",FinanceMode.FIXED_LOAN,
                listOf(KnownBillInput("2026-10-26",500,500,0,bank)),principalMinor=500,opening=true))))
            val evidence=StatementFile("yohaku.statement",1,repo.id(),b,card,"JPY","2026-10-01","2026-10-14","posted_date",
                false,"利用明細",emptyList(),listOf(StatementRow(repo.id(),"2026-10-10","out",FileMoney("JPY","800"),"書店")))
            repo.saveStatement(b,repo.previewStatement(b,FileProtocols.json.encodeToString(evidence)))
            val loanSource=evidence.copy(file_id=repo.id(),account_id=loan,source="教育ローン返済明細")
            repo.saveStatement(b,repo.previewStatement(b,FileProtocols.json.encodeToString(loanSource)))
            repo.saveBalanceObservation(requireNotNull(repo.dao.account(b,bank)),"2026-10-14",ReadingPoint.CLOSE,null,
                com.yohaku.expensetracker.data.repository.BalanceBasis.FUNDS,yen(400),"通帳")
            listOf(b,bank,other,card,repo.db.financialDao().bills(b,overdue).single().id,loan)
        }
        val (b,bank,other,card,late)=ids
        for((theme,language) in testLooks(this)){
            val prefix="$theme-$language-stage8"
            runBlocking{repo.updateAppearance(b,theme,language);app.preferences.select(b)}
            ActivityScenario.launch(MainActivity::class.java).use {
                tap("nav-accounts")
                ui.onNodeWithTag("accounts-reference-note").assertExists()
                shot("$prefix-accounts-first-screen")
                val cardCell=ui.onNodeWithTag("account-$card")
                cardCell.performScrollTo()
                ui.waitUntil(10000){ui.onAllNodesWithTag("account-subtitle-$card",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("account-subtitle-$card",useUnmergedTree=true).assertTextContains(if(language=="ja")"期日超過" else "已逾期",substring=true)
                val left=ui.onNodeWithTag("account-$bank").getUnclippedBoundsInRoot()
                val right=ui.onNodeWithTag("account-$other").getUnclippedBoundsInRoot()
                val config=app.resources.configuration
                assertEquals(config.screenWidthDp>360&&config.fontScale<=1.1f,kotlin.math.abs((right.top-left.top).value)<5f)
                ui.onNode(hasText("ショッピング専用カード") and hasAnyAncestor(hasTestTag("account-$card")),useUnmergedTree=true).performSemanticsAction(SemanticsActions.GetTextLayoutResult){action->
                    val result=mutableListOf<androidx.compose.ui.text.TextLayoutResult>();action(result)
                    assertEquals(1,result.single().lineCount)
                }
                ui.onNodeWithTag("account-amount-$card",useUnmergedTree=true).performSemanticsAction(SemanticsActions.GetTextLayoutResult){action->
                    val result=mutableListOf<androidx.compose.ui.text.TextLayoutResult>();action(result)
                    assertFalse(result.single().hasVisualOverflow)
                }
                shot("$prefix-account-subtitle")
                center(ui.onNodeWithTag("accounts-valuation"))
                val panel=ui.onNodeWithTag("accounts-valuation").getUnclippedBoundsInRoot()
                val refresh=ui.onNodeWithTag("accounts-rate-refresh").getUnclippedBoundsInRoot()
                val iconInset=if(theme=="objects")5f else 12f
                val panelInset=when(theme){"objects"->17f;"journal"->19f;else->0f}
                assertEquals("Refresh should align with the panel inset",panelInset,(panel.right-refresh.right).value+iconInset,2f)
                ui.onNodeWithTag("valuation-debt").performSemanticsAction(SemanticsActions.GetTextLayoutResult){action->
                    val result=mutableListOf<androidx.compose.ui.text.TextLayoutResult>();action(result)
                    assertEquals(1,result.single().lineCount)
                    assertFalse(result.single().hasVisualOverflow)
                }
                shot("$prefix-valuation")
                ui.onNodeWithTag("accounts-forecast").performScrollTo()
                ui.onNodeWithTag("accounts-calendar").assertIsDisplayed()
                ui.onNodeWithTag("accounts-important").assertIsDisplayed()
                shot("$prefix-account-directory")
                tap("account-$card")
                ui.onNodeWithTag("lead-amount").assertTextEquals("¥123,456,789,012")
                ui.onNodeWithTag("lead-amount").performSemanticsAction(SemanticsActions.GetTextLayoutResult){action->
                    val result=mutableListOf<androidx.compose.ui.text.TextLayoutResult>();action(result)
                    assertFalse(result.single().hasVisualOverflow)
                }
                shot("$prefix-debt")
                ui.onNodeWithTag("finance-funding-amount-$bank").assertTextEquals("¥12,000")
                ui.onNodeWithTag("finance-funding-amount-$other").assertTextEquals("¥3,200")
                ui.onNodeWithTag("finance-overdue-$late").assert(hasText("¥900") or hasAnyDescendant(hasText("¥900")))
                tap("account-review")
                ui.revealOnPage("statement-summary").assertExists();ui.revealOnPage("statement-batch").assertTextEquals("ショッピング専用カード ▾")
                tap("nav-accounts");tap("account-$card")
                val row=ui.onNodeWithTag("finance-overdue-$late")
                row.performScrollTo();val before=row.getUnclippedBoundsInRoot().top
                tap("finance-overdue-$late");shot("$prefix-overdue")
                tap("finance-debit-unpaid");assertEquals(before,row.getUnclippedBoundsInRoot().top);shot("$prefix-return")
                tap("finance-tab-manage");ui.onNodeWithTag("finance-overview-compare").assertExists();shot("$prefix-more")
                tap("finance-manage-limits");tap("limit-advanced");ui.onNodeWithTag("limit-group-add").performScrollTo();shot("$prefix-limit-advanced")
                tap("nav-accounts");tap("account-$bank")
                ui.waitUntil(10000){ui.onAllNodesWithTag("bank-day-2026-10-26").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("bank-day-2026-10-26").assert(hasAnyDescendant(hasText("−¥13,000",substring=true)))
                ui.onNodeWithTag("bank-day-2026-10-26").assert(hasAnyDescendant(hasText("教育ローン")))
                val lateGroup="bank-overdue-$card:2026-10-12:$bank:JPY"
                ui.onNodeWithTag(lateGroup).performScrollTo();shot("$prefix-bank-overdue")
                tap(lateGroup);tap("finance-debit-unpaid")
                val grouped="bank-group-2026-10-26-$card:2026-10-26:$bank:JPY"
                ui.onAllNodesWithTag(grouped).assertCountEquals(1)
                ui.onNodeWithTag(grouped).performScrollTo();shot("$prefix-bank")
                tap(grouped)
                ui.onAllNodes(SemanticsMatcher("bank member"){it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.TestTag){""}.startsWith("bank-member-")}).assertCountEquals(2)
                ui.onNodeWithTag("bank-day-2026-10-26").assert(hasAnyDescendant(hasText("−¥13,000",substring=true)))
                ui.onNodeWithTag("bank-day-2026-10-26").performScrollTo();shot("$prefix-bank-day")
                tap("account-evidence");ui.onNodeWithTag("statement-target").assertExists();tap("sheet-close")
                tap("nav-accounts");tap("account-${ids[5]}");tap("account-review")
                ui.revealOnPage("statement-summary").assertExists();ui.revealOnPage("statement-batch").assertTextEquals("教育ローン ▾")
            }
        }
    }

    @Test fun accountCellsShowTheirLastLineInFull() {
        val accounts=runBlocking {
            val b=repo.createBook("二列の口座",Currency.JPY,"magazine","zh",startDate="2026-10-01");book=b
            repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
            fun yen(n:Long)=Money(Currency.JPY,n)
            suspend fun account(name:String,type:AccountType,opening:Long)=repo.saveAccount(b,name,type,Currency.JPY,yen(opening),"2026-10-01")
            // Neighbours differ in height: payment and gap, gap only, payment only, neither.
            val both=account("青空銀行",AccountType.BANK,3000)
            val gap=account("みなと信用金庫 駅前支店 普通預金口座",AccountType.BANK,200000)
            val payment=account("中央銀行",AccountType.BANK,50000)
            val plain=account("財布",AccountType.CASH,8000)
            val card=account("ショッピング専用カード",AccountType.CREDIT,90000)
            val loan=account("教育ローン",AccountType.LOAN,1500)
            suspend fun bill(target:String,mode:FinanceMode,date:String,amount:Long,payer:String)=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,
                ManualFinancialPlanInput(target,"予定",mode,listOf(KnownBillInput(date,amount,amount,0,payer)),principalMinor=amount,opening=true)))
            bill(card,FinanceMode.SINGLE,"2026-10-26",1000,both);bill(loan,FinanceMode.FIXED_LOAN,"2026-10-27",1500,payment)
            suspend fun observe(id:String,amount:Long,basis:com.yohaku.expensetracker.data.repository.BalanceBasis)=repo.saveBalanceObservation(
                requireNotNull(repo.dao.account(b,id)),"2026-10-14",ReadingPoint.CLOSE,null,basis,yen(amount),"通帳")
            observe(both,8000,com.yohaku.expensetracker.data.repository.BalanceBasis.FUNDS)
            observe(gap,190000,com.yohaku.expensetracker.data.repository.BalanceBasis.FUNDS)
            observe(card,95000,com.yohaku.expensetracker.data.repository.BalanceBasis.PRINCIPAL)
            listOf(both,gap,payment,plain,card,loan)
        }
        for((theme,language) in testLooks(this)){
            runBlocking{repo.updateAppearance(requireNotNull(book),theme,language);app.preferences.select(requireNotNull(book))}
            ActivityScenario.launch(MainActivity::class.java).use {
                tap("nav-accounts")
                listOf(accounts[0],accounts[2],accounts[4],accounts[5]).forEach{id->
                    ui.waitUntil(10000){ui.onAllNodesWithTag("account-subtitle-$id",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
                }
                val gapText=if(language=="ja")"実際は帳簿より" else "实际比账面"
                listOf(accounts[0],accounts[1],accounts[4]).forEach{ui.onNodeWithTag("account-$it").assert(hasText(gapText,substring=true))}
                accounts.forEachIndexed{index,id->
                    ui.onNodeWithTag("account-$id").performScrollTo()
                    if(index==0||index==accounts.lastIndex)shot("$theme-$language-account-cells-${if(index==0)"funds" else "debts"}")
                    val card=ui.onNodeWithTag("account-$id").fetchSemanticsNode()
                    val texts=ui.onAllNodes(hasAnyAncestor(hasTestTag("account-$id")) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and !hasText("↗"),useUnmergedTree=true).fetchSemanticsNodes()
                    val last=texts.maxBy{it.positionInRoot.y}
                    val result=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                    ui.runOnIdle{last.config[SemanticsActions.GetTextLayoutResult].action!!(result)}
                    // A squeezed line keeps its full height only in its layout result.
                    val height=result.single().let{it.getLineBottom(it.lineCount-1)}
                    val text=result.single().layoutInput.text
                    assertTrue("$theme $language $text: $height > ${last.size.height}",height<=last.size.height+1)
                    assertTrue("$theme $language $text",last.positionInRoot.y+height<=card.positionInRoot.y+card.size.height)
                }
            }
        }
    }

    @Test fun actualActivityShowsThemedDebtCoversAndAnHonestLoanSchedule() {
        val args=InstrumentationRegistry.getArguments()
        val unknown=args.getString("unknown")=="true"
        val ids=runBlocking {
            val b=repo.createBook("日常生活",Currency.JPY,"magazine","zh",startDate="2026-10-01");book=b
            repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
            val bank=repo.saveAccount(b,"人民币生活账户",AccountType.BANK,Currency.CNY,Money.parse("3000",Currency.CNY),"2026-10-01")
            val cardBank=repo.saveAccount(b,"引落銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,18400),"2026-10-01")
            val card=repo.saveAccount(b,"三井住友",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,92000),"2026-10-01")
            val loan=repo.saveAccount(b,"国内借款 · 我的分期",AccountType.LOAN,Currency.CNY,Money.parse("18000",Currency.CNY),"2026-10-01")
            val cardPlan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"本期账单",FinanceMode.SINGLE,listOf(KnownBillInput("2026-10-26",32000,30000,2000,cardBank)),principalMinor=30000,opening=true)))!!
            val plan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(loan,"固定计划",FinanceMode.FIXED_LOAN,listOf(
                KnownBillInput("2026-10-25",850000,if(unknown)null else 800000,50000,bank),KnownBillInput("2026-11-25",530000,500000,30000,bank),KnownBillInput("2026-12-25",520000,500000,20000,bank)),principalMinor=1800000,complete=!unknown,opening=true)))!!
            repo.commitExpectedIncome(repo.previewExpectedIncome(b,ExpectedIncomeInput("給与見込み",Money(Currency.JPY,15500),"2026-10-25",cardBank)))
            repo.commitCreditLimit(repo.previewCreditLimit(b,CreditLimitInput(card,300000,100000,150000,CreditLimitSharing.SEPARATE_CAPS,null,"2026-10-01","2026-10-01",92000,0,0,LimitRecovery.PLATFORM_CONFIRMATION,CreditLimitUsageBasis.PRINCIPAL_ONLY,"Asia/Tokyo",CreditLimitUsageStart.TRANSACTION_DATE)))
            val cardBill=repo.db.financialDao().bills(b,cardPlan).single()
            for(mode in listOf(FinanceMode.INSTALLMENT,FinanceMode.REVOLVING))repo.commitFinancialRule(repo.previewFinancialRule(b,card,FinancialRuleVersion("",b,card,mode,"2026-10-01","Asia/Tokyo",deadlines=listOf(ChangeDeadline(cardBill.id,mode,"2026-10-20","18:00","Asia/Tokyo")))))
            val bills=repo.db.financialDao().bills(b,plan)
            listOf(b,bank,card,loan,plan,bills.first().id,cardPlan,cardBank)
        }
        val (b,bank,card,loan,plan)=ids;val first=ids[5]
        val facts=runBlocking{repo.snapshot(repo.dao.book(b)!!).first()}
        val savedBills=runBlocking{repo.db.financialDao().bills(b,plan)}
        for((theme,language) in testLooks(this@FinancialProductionOverviewTest)) {
            // Unsaved input is kept as a draft on purpose; every look starts without the previous look's drafts.
            runBlocking{repo.db.financialDao().bookDrafts(b).forEach{repo.discardFinancialDraft(b,it.slot)}}
            runBlocking{repo.updateAppearance(b,theme,language);app.preferences.select(b)}
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                tap("nav-accounts");tap("account-$card")
                ui.onNodeWithTag("finance-account-name").assertTextEquals("三井住友")
                ui.onNodeWithTag("lead-amount").assertTextEquals("¥92,000")
                ui.onNodeWithTag("finance-funding-amount-${ids[7]}").assertTextEquals("¥32,000")
                ui.onNodeWithTag("finance-bank-risk-${ids[7]}").assert(hasText("¥13,600",substring=true))
                ui.onNodeWithTag("finance-overview-compare").assertDoesNotExist()
                ui.onAllNodesWithText("2026年10月20日 18:00",substring=true).assertCountEquals(2)
                shot("$theme-$language-card-nav-overview")
                tap("finance-tab-statement")
                ui.onNodeWithTag("lead-title").assertDoesNotExist()
                ui.onNodeWithTag("finance-account-name").assertTextEquals("三井住友")
                ui.onNodeWithTag("finance-tab-statement").assertIsSelected()
                ui.onNodeWithTag("finance-statement-amount").assertTextEquals("¥32,000")
                ui.onNodeWithTag("finance-statement-total").assert(hasAnyDescendant(hasText("¥30,000")))
                ui.onNodeWithTag("finance-statement-total").assert(hasAnyDescendant(hasText("¥2,000")))
                ui.onNodeWithTag("page-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
                shot("$theme-$language-card-statement-header")
                val statementAmount=ui.onNodeWithTag("finance-statement-amount")
                center(statementAmount);statementAmount.assertIsDisplayed();shot("$theme-$language-credit-statement-amount")
                val statementFee=ui.onNode(hasText("¥2,000") and hasAnyAncestor(hasTestTag("finance-statement-total")))
                center(statementFee);statementFee.assertIsDisplayed();shot("$theme-$language-credit-statement")
                tap("finance-statement-next");ui.onNodeWithTag("finance-statement-amount").assertTextEquals("—")
                tap("finance-tab-manage");tap("finance-manage-limits")
                ui.onNodeWithTag("finance-tab-manage").assertIsSelected()
                scenario.recreate()
                ui.waitUntil(10000){ui.onAllNodesWithTag("limit-configure").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("finance-tab-manage").assertIsSelected()
                InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                ui.waitUntil(10000){ui.onAllNodesWithTag("finance-manage-rules").fetchSemanticsNodes().isNotEmpty()}
                tap("finance-tab-statement")
                ui.onNodeWithTag("finance-statement-amount").assertTextEquals("—")
                tap("finance-statement-previous");ui.onNodeWithTag("finance-statement-amount").assertTextEquals("¥32,000")
                tap("finance-tab-plans");ui.onNodeWithTag("lead-title").assertDoesNotExist()
                ui.onNodeWithTag("finance-plan-row-${ids[6]}").assertExists()
                ui.onNodeWithTag("finance-task-title").assertDoesNotExist();shot("$theme-$language-credit-plans")
                tap("finance-tab-statement")
                val cardBill=runBlocking{repo.db.financialDao().bills(b,ids[6]).single()}
                val billRow=ui.onNodeWithTag("statement-bill-${cardBill.id}")
                billRow.performScrollTo();ui.waitForIdle()
                val billRowTop=billRow.getUnclippedBoundsInRoot().top
                tap("statement-bill-${cardBill.id}")
                ui.onNodeWithTag("finance-bill-${cardBill.id}").assertExists()
                scenario.recreate()
                ui.waitUntil(10000){ui.onAllNodesWithTag("finance-bill-${cardBill.id}").fetchSemanticsNodes().isNotEmpty()}
                InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                ui.waitUntil(10000){ui.onAllNodesWithTag("statement-bill-${cardBill.id}").fetchSemanticsNodes().isNotEmpty()}
                assertEquals(billRowTop,billRow.getUnclippedBoundsInRoot().top)
                tap("finance-tab-manage")
                ui.onNodeWithTag("finance-tab-manage").assertIsSelected()
                shot("$theme-$language-card-manage")
                tap("finance-manage-rules")
                ui.onNodeWithTag("lead-title").assertDoesNotExist()
                ui.onNodeWithTag("finance-tab-manage").assertIsSelected()
                ui.onNodeWithTag("finance-task-title").assertTextEquals(if(language=="ja")"計算条件"else"计算规则")
                ui.onNodeWithTag("finance-mode-INSTALLMENT").performScrollTo()
                ui.onAllNodesWithTag("finance-rule-incomplete").assertCountEquals(2)
                shot("$theme-$language-credit-rules")
                tap("finance-back")
                ui.onNodeWithTag("finance-manage-rules").assertExists()
                tap("finance-manage-history")
                ui.onNodeWithTag("finance-plan-history-${ids[6]}").assertExists()
                tap("finance-back")
                ui.onNodeWithTag("finance-manage-drafts").assertDoesNotExist()
                tap("finance-tab-manage");tap("finance-manage-limits")
                ui.waitUntil(10000){ui.onAllNodesWithTag("limit-estimate").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("limit-estimate").assert(hasAnyDescendant(hasText("≈ ¥208,000")))
                ui.onNodeWithTag("limit-estimate").performScrollTo();shot("$theme-$language-credit-limits")
                tap("limit-configure")
                val limit=ui.onNodeWithTag("field-"+(if(language=="ja")"総枠"else"总额度"))
                limit.performScrollTo().performTextReplacement("320000")
                ui.onNodeWithTag("field-"+(if(language=="ja")"現在の利用中の額"else"当前已用")).performScrollTo().performTextReplacement("80000")
                androidx.test.espresso.Espresso.closeSoftKeyboard()
                tap("limit-preview")
                ui.onNodeWithTag("finance-change-summary").assertExists()
                ui.onNodeWithTag("limit-confirm").assertIsDisplayed()
                ui.onNodeWithTag("finance-flow").assert(hasAnyAncestor(isDialog()))
                ui.onNode(hasTestTag("header-book") and hasAnyAncestor(isDialog())).assertDoesNotExist()
                ui.onNode(hasTestTag("header-settings") and hasAnyAncestor(isDialog())).assertDoesNotExist()
                shot("$theme-$language-limit-fullscreen-preview")
                tap("finance-flow-back");limit.assertTextEquals("320000")
                tap("limit-preview")
                InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                ui.waitUntil(10000){ui.onAllNodesWithTag("limit-preview").fetchSemanticsNodes().isNotEmpty()}
                limit.assertTextEquals("320000")
                tap("finance-flow-close");ui.onNodeWithTag("finance-flow").assertDoesNotExist()

                tap("finance-tab-manage");tap("finance-manage-records");tap("finance-add-repayment")
                shot("$theme-$language-repayment-open")
                // A payment recorded from the records page starts without a target.
                tap("select-trigger-"+(if(language=="ja")"返済の対象"else"还款目标"))
                ui.onAllNodes(isOn() and hasAnyAncestor(hasTestTag("finance-flow"))).assertCountEquals(0)
                tap("repay-picker-apply")
                tap("select-trigger-"+(if(language=="ja")"実際の支払口座"else"实际付款账户"))
                shot("$theme-$language-repayment-accounts")
                ui.onNode(hasText("人民币生活账户 · CNY") and hasAnyAncestor(hasTestTag("select-menu-frame"))).performScrollTo().performClick()
                val paid=ui.onNodeWithTag("field-"+(if(language=="ja")"実出金総額"else"实际扣款总额")+" · CNY")
                // The received amount shows how it is composed as a placeholder; both inputs themselves are empty.
                val empty=SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.EditableText,androidx.compose.ui.text.AnnotatedString(""))
                paid.performScrollTo();paid.assert(empty)
                ui.onNodeWithTag("field-"+(if(language=="ja")"返済先の実受取額"else"平台实际收到")+" · JPY").assert(empty)
                ui.onNodeWithTag("repay-basis-1").assertIsNotSelected()
                shot("$theme-$language-repayment-currencies")
                ui.onNode(hasTestTag("date-field-0") and hasAnyAncestor(hasTestTag("finance-repay-payment-date"))).performScrollTo().performClick();ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
                ui.onNode(hasTestTag("date-field-0") and hasAnyAncestor(hasTestTag("finance-repay-clearing-date"))).performScrollTo().performClick();ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
                ui.onNodeWithTag("shared-calendar").performScrollTo();shot("$theme-$language-repayment-calendar")
                // A date without a time has no Done button; the field itself folds its calendar.
                ui.onNode(hasTestTag("date-field-0") and hasAnyAncestor(hasTestTag("finance-repay-clearing-date"))).performScrollTo().performClick();ui.onAllNodesWithTag("shared-calendar").assertCountEquals(0)
                if(args.getString("realIme")=="true") {
                    ui.onNodeWithTag("finance-flow-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
                    paid.performScrollTo().performClick()
                    ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
                    shot("$theme-$language-repayment-ime");shot("$theme-$language-flow-actions-ime")
                    InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                }
                paid.performScrollTo().performTextReplacement("100")
                androidx.test.espresso.Espresso.closeSoftKeyboard()
                tap("finance-repay-preview")
                ui.onNodeWithTag("finance-repay-review-targets").assert(hasAnyDescendant(hasText(if(language=="ja")"個別の請求・契約には充当していません" else "没有算到具体账单或合同")))
                ui.onNodeWithTag("finance-ledger-confirm").assertIsDisplayed().assertIsEnabled()
                shot("$theme-$language-repayment-fullscreen-preview")
                tap("finance-flow-back");paid.assertTextEquals("100")
                tap("finance-repay-preview")
                InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                ui.waitUntil(10000){ui.onAllNodesWithTag("finance-repay-preview").fetchSemanticsNodes().isNotEmpty()}
                paid.assertTextEquals("100")
                tap("finance-flow-close")
                ui.onNodeWithTag("finance-flow").assertDoesNotExist()
                tap("nav-accounts");tap("account-$loan")
                ui.onNodeWithTag("finance-account-name").assertTextEquals("国内借款 · 我的分期")
                ui.onNodeWithTag("lead-amount").assert(hasText(Money.parse("18000",Currency.CNY).display(),substring=true))
                shot("$theme-$language-loan-nav-overview")
                val row=ui.onNodeWithTag("loan-schedule-bill-$first")
                center(row)
                // Each period reads on its own: date and total first, then principal, fee and what is left afterwards.
                row.assert(hasText("10/25"))
                val total=if(unknown)(if(language=="ja")"不明"else"未知")else Money.parse("8500",Currency.CNY).display()
                row.assert(hasText(total))
                if(!unknown)for(value in listOf("8000","500","10000"))row.assert(hasText(Money.parse(value,Currency.CNY).display(),substring=true))
                shot("$theme-$language-loan-schedule"+if(unknown)"-unknown"else"")
                tap("loan-schedule-bill-$first")
                ui.onNodeWithTag("finance-bill-$first").assertExists()
                tap("finance-back")
                ui.onNodeWithTag("finance-tab-overview").assertIsSelected()
                tap("loan-schedule-open")
                ui.onNodeWithTag("finance-plan-row-$plan").assertExists()
                tap("finance-tab-overview")
                tap("finance-tab-statement")
                ui.onNodeWithTag("lead-title").assertDoesNotExist()
                ui.onNodeWithTag("finance-account-name").assertTextEquals("国内借款 · 我的分期")
                ui.onNodeWithTag("finance-tab-statement").assertIsSelected()
                shot("$theme-$language-loan-statement-header")
                tap("finance-tab-manage")
                ui.onNodeWithTag("finance-manage-contracts").assertExists()
                shot("$theme-$language-loan-manage")
                tap("finance-manage-contracts")
                ui.onNodeWithTag("finance-add-borrowing").assertExists()
                ui.onNodeWithTag("finance-add-repayment").assertDoesNotExist()
                ui.onNodeWithTag("finance-tab-manage").assertIsSelected()
                shot("$theme-$language-loan-contracts")
                tap("finance-back");tap("finance-manage-records")
                ui.onNodeWithTag("finance-add-repayment").assertExists()
                ui.onNodeWithTag("finance-add-borrowing").assertDoesNotExist()
                ui.onNodeWithTag("finance-add-opening-contract").assertDoesNotExist()
                shot("$theme-$language-loan-records")
                tap("finance-back")
                tap("finance-tab-overview")
            }
            val now=runBlocking{repo.snapshot(repo.dao.book(b)!!).first()}
            assertEquals(facts.events,now.events);assertEquals(facts.postings,now.postings)
            assertEquals(18400L,now.balance(now.accounts.first{it.id==ids[7]}));assertEquals(facts.expectedIncomes,now.expectedIncomes)
            assertEquals(1800000L,now.balance(now.accounts.first{it.id==loan}));assertEquals(300000L,now.balance(now.accounts.first{it.id==bank}))
            assertEquals(savedBills,runBlocking{repo.db.financialDao().bills(b,plan)})
        }
    }
    @Test fun actualForecastBeginsWithThemedCoverAndBudgetBeforeAccountRisks() {
        val args=InstrumentationRegistry.getArguments()
        val ids=runBlocking {
            val b=repo.createBook("未来资金",Currency.JPY,"magazine","zh",startDate="2026-10-01");book=b
            repo.updateBook(repo.dao.book(b)!!.copy(initialized=true,budgetMinor=1000))
            val bank=repo.saveAccount(b,"引落銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100),"2026-10-01")
            for(name in listOf("ゆうちょ銀行","住信SBIネット銀行","三井住友銀行","みずほ銀行","楽天銀行","セブン銀行"))
                repo.saveAccount(b,name,AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-10-01")
            val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,300),"2026-10-01")
            val plan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"本期账单",FinanceMode.SINGLE,
                listOf(KnownBillInput("2026-10-25",1500,300,1200,bank)),300,complete=true,opening=true)))!!
            // The first deficit and the later maximum belong on one summary above the seven-account selector.
            val later=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"動画配信",FinanceMode.SINGLE,
                listOf(KnownBillInput("2026-11-25",300,300,0,bank)))))!!
            repo.commitExpectedIncome(repo.previewExpectedIncome(b,ExpectedIncomeInput("給与見込み",Money(Currency.JPY,1600),"2026-10-24",bank)))
            listOf(b,bank,card,plan,repo.db.financialDao().bills(b,later).single().id)
        }
        val (b,bank,card,plan,laterBill)=ids
        val original=runBlocking{repo.snapshot(repo.dao.book(b)!!).first()}
        val bills=runBlocking{repo.db.financialDao().bills(b,plan)}
        for((theme,language) in testLooks(this@FinancialProductionOverviewTest)) {
            runBlocking{repo.updateAppearance(b,theme,language);app.preferences.select(b)}
            ActivityScenario.launch(MainActivity::class.java).use {
                tap("nav-accounts");tap("accounts-forecast")
                ui.waitUntil(10000){ui.onAllNodesWithTag("forecast-budget").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("page-title-heading").assertTextEquals(if(language=="ja")"今後の資金と予算リスク"else"未来资金与预算风险")
                ui.onNodeWithTag("forecast-budget").assert(hasText("≈ ¥200"))
                val lead=ui.onNodeWithTag("page-title-heading").getUnclippedBoundsInRoot()
                val budget=ui.onNodeWithTag("forecast-budget").getUnclippedBoundsInRoot()
                assertTrue("page title precedes the budget",lead.top<budget.top)
                assertTrue("budget precedes the timeline",budget.top<ui.onNodeWithTag("future-tab-timeline").getUnclippedBoundsInRoot().top)
                ui.onNodeWithTag("page-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
                shot("$theme-$language-forecast-cover")
                tap("cash-account-picker")
                ui.onNodeWithTag("cash-account-$bank").assertExists()
                shot("$theme-$language-forecast-picker")
                tap("cash-account-$bank")
                ui.onNodeWithTag("forecast-budget").performScrollTo().assertIsDisplayed()
                shot("$theme-$language-forecast-budget")
                tap("forecast-budget-details")
                ui.onAllNodesWithText("¥1,200",substring=true).onFirst().assertExists()
                shot("$theme-$language-forecast-basis")
                val risk=ui.onNodeWithTag("cash-risk-$bank");risk.performScrollTo()
                val summary=ui.onNodeWithTag("cash-risk-open-$bank")
                summary.assertHasClickAction().assert(hasText("10/25",substring=true) and hasText("¥1,400") and hasText("引落銀行",substring=true) and hasText("¥1,700",substring=true))
                shot("$theme-$language-forecast-accounts")
                val timeline=ui.onNodeWithTag("cash-bill:"+bills.single().id)
                timeline.performScrollTo()
                timeline.assert(hasAnyDescendant(hasText(if(language=="ja")"不足 ¥1,400"else"差 ¥1,400")))
                tap("cash-include-income");timeline.performScrollTo()
                timeline.assert(hasAnyDescendant(hasText(if(language=="ja")"残 ≈ ¥200"else"余 ≈ ¥200")))
                ui.onNodeWithTag("cash-open-bill:$laterBill").performScrollTo()
                    .assert(hasText(if(language=="ja")"不足 ≈ ¥100"else"差 ≈ ¥100"))
                fun dateStart(id:String)=ui.onNodeWithTag("cash-date-bill:$id",useUnmergedTree=true).getUnclippedBoundsInRoot().left
                assertEquals(dateStart(bills.single().id),dateStart(laterBill))
                shot("$theme-$language-forecast-timeline")
            }
            val now=runBlocking{repo.snapshot(repo.dao.book(b)!!).first()}
            assertEquals(original.events,now.events);assertEquals(original.postings,now.postings);assertEquals(original.expectedIncomes,now.expectedIncomes)
            assertEquals(100L,now.balance(now.accounts.first{it.id==bank}));assertEquals(300L,now.balance(now.accounts.first{it.id==card}))
            assertEquals(bills,runBlocking{repo.db.financialDao().bills(b,plan)})
        }
    }

    @Test fun importantItemsLinkRealObligationsRisksAndEmptyBooksWithoutRecordingMoney() {
        val args=InstrumentationRegistry.getArguments()
        val ids=runBlocking {
            val b=repo.createBook("重要事项核对",Currency.JPY,"magazine","zh",startDate="2026-10-01");book=b
            repo.updateBook(repo.dao.book(b)!!.copy(initialized=true,budgetMinor=1000))
            val bank=repo.saveAccount(b,"引落銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100),"2026-10-01")
            repo.saveAccount(b,"他口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,300),"2026-10-01")
            val category=repo.saveCategory(b,"固定費",EntryKind.EXPENSE,null)
            val recurrence=repo.saveRecurrence(b,RecurrenceInput("通信費",bank,category,Money(Currency.JPY,400),Money(Currency.JPY,400),false,RecurrenceFrequency.MONTHLY,"2026-10-18",endDate="2026-10-31"))
            val occurrence=repo.dao.occurrences(b).first{it.recurrenceId==recurrence}.id
            val plan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"本期账单",FinanceMode.SINGLE,
                listOf(KnownBillInput("2026-10-25",1500,300,1200,bank)),300,complete=true,opening=true)))!!
            val bill=repo.db.financialDao().bills(b,plan).single().id
            val rule=FinancialRuleVersion("",b,card,FinanceMode.INSTALLMENT,"2026-10-01","Asia/Tokyo",
                deadlines=listOf(ChangeDeadline(bill,FinanceMode.INSTALLMENT,"2026-10-19","18:00","Asia/Tokyo")))
            repo.commitFinancialRule(repo.previewFinancialRule(b,card,rule))
            repo.commitFinancialRule(repo.previewFinancialRule(b,card,rule.copy(deadlines=rule.deadlines.map{it.copy(date="2026-10-20")})))
            repo.commitExpectedIncome(repo.previewExpectedIncome(b,ExpectedIncomeInput("給与見込み",Money(Currency.JPY,2000),"2026-10-17",bank)))
            listOf(b,bank,card,bill,occurrence)
        }
        val (b,bank,card,bill,occurrence)=ids
        val original=runBlocking{repo.snapshot(repo.dao.book(b)!!).first()}
        fun backToImportant() {
            InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            ui.waitUntil(10000){ui.onAllNodesWithTag("important-payment-bill:$card:2026-10-25:$bank:JPY").fetchSemanticsNodes().isNotEmpty()}
        }
        for((theme,language) in testLooks(this@FinancialProductionOverviewTest)) {
            runBlocking{if(repo.dao.occurrence(b,occurrence)!!.status=="CANCELLED")repo.restoreOccurrence(b,occurrence);repo.updateAppearance(b,theme,language);app.preferences.select(b)}
            ActivityScenario.launch(MainActivity::class.java).use {
                tap("home-important")
                ui.waitUntil(10000){ui.onAllNodesWithTag("important-deadline-$bill-INSTALLMENT").fetchSemanticsNodes().isNotEmpty()}
                ui.onAllNodesWithTag("important-deadline-$bill-INSTALLMENT").assertCountEquals(1)
                ui.onNodeWithTag("important-deadline-$bill-INSTALLMENT").assert(hasText("18:00",substring=true))
                ui.onNodeWithTag("important-payment-bill:$card:2026-10-25:$bank:JPY").assert(hasText("¥1,500"))
                ui.onNodeWithTag("important-budget").assert(hasText("≈ ¥600"))
                val riskCard=ui.onNodeWithTag("important-risk-$bank")
                riskCard.assert(hasText(if(language=="ja")"10/18 までに ¥300"else"10/18 前补 ¥300"))
                riskCard.assert(hasText(if(language=="ja")"その後の最大不足 ¥1,800"else"之后最多差 ¥1,800"))
                center(riskCard);shot("$theme-$language-important-risks")
                ui.onNodeWithTag("important-payment-occurrence:$occurrence").assertExists()
                ui.onNodeWithTag("page-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
                shot("$theme-$language-important-cover")
                center(ui.onNodeWithTag("important-payment-bill:$card:2026-10-25:$bank:JPY"));shot("$theme-$language-important-payment-group")
                center(ui.onNodeWithTag("important-settings"));shot("$theme-$language-important-actions")
                center(ui.onNodeWithTag("important-deadline-$bill-INSTALLMENT"));shot("$theme-$language-important-deadline")
                tap("important-deadline-$bill-INSTALLMENT")
                ui.onNodeWithTag("statement-bill-$bill").assertExists();ui.onNodeWithTag("finance-tab-statement").assertIsSelected();ui.onNodeWithTag("lead-title").assertDoesNotExist();backToImportant()
                tap("important-payment-bill:$card:2026-10-25:$bank:JPY");ui.waitUntil(10000){ui.onAllNodesWithTag("finance-repay-preview").fetchSemanticsNodes().isNotEmpty()};backToImportant()
                tap("important-payment-occurrence:$occurrence")
                ui.occurrenceMenu(occurrence)
                tap("cancel-occurrence-$occurrence")
                ui.waitUntil(10000){runBlocking{repo.dao.occurrence(b,occurrence)?.status=="CANCELLED"}}
                backToImportant()
                ui.onAllNodesWithTag("important-payment-occurrence:$occurrence").assertCountEquals(0)
                ui.onNodeWithTag("important-budget").assert(hasText("≈ ¥200"))
                tap("important-risk-$bank");ui.onNodeWithTag("risk-transfer-$bank").assertExists();tap("sheet-close")
                tap("important-budget")
                ui.waitUntil(10000){ui.onAllNodesWithTag("forecast-budget").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("forecast-budget").assert(hasText("≈ ¥200"))
                ui.onNodeWithText(if(language=="ja")"推計の期間"else"推算依据").assertExists()
                backToImportant()
                ui.onNodeWithTag("nav-accounts").performClick();tap("accounts-important")
                ui.onNodeWithTag("important-payment-bill:$card:2026-10-25:$bank:JPY").assertExists()
                val empty=runBlocking {
                    val id=repo.createBook("空白核对",Currency.JPY,theme,language,startDate="2026-10-01");additionalBooks+=id
                    repo.updateBook(repo.dao.book(id)!!.copy(initialized=true));app.preferences.select(id);id
                }
                // Only main pages carry the book's name. With nothing to do, the way in is at the foot of the home page.
                ui.onNodeWithTag("nav-home").performClick()
                ui.waitUntil(10000){ui.onAllNodesWithText("空白核对").fetchSemanticsNodes().isNotEmpty()}
                ui.onAllNodesWithTag("home-todo").assertCountEquals(0);tap("home-reminders")
                ui.waitUntil(10000){ui.onAllNodesWithTag("important-empty").fetchSemanticsNodes().isNotEmpty()}
                ui.onAllNodesWithTag("important-payment-bill:$card:2026-10-25:$bank:JPY").assertCountEquals(0)
                ui.onAllNodesWithTag("important-risk-$bank").assertCountEquals(0)
                shot("$theme-$language-important-empty")
                assertTrue(runBlocking{repo.snapshot(repo.dao.book(empty)!!).first().events.isEmpty()})
            }
            val now=runBlocking{repo.snapshot(repo.dao.book(b)!!).first()}
            assertEquals(original.events,now.events);assertEquals(original.postings,now.postings);assertEquals(original.expectedIncomes,now.expectedIncomes)
            assertEquals(100L,now.balance(now.accounts.first{it.id==bank}));assertEquals(300L,now.balance(now.accounts.first{it.id==card}))
        }
    }

}

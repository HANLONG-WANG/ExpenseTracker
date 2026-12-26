package com.yohaku.expensetracker

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.NoticeTone
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.YohakuTheme
import kotlinx.serialization.encodeToString
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FinancialDraftEditorsTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    @Test fun poolDefaultsAreNotInputAndPartialAmountsSurviveSelection() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val db=Room.inMemoryDatabaseBuilder(instrumentation.targetContext,YohakuDatabase::class.java).build()
        val repo=LedgerRepository(db,java.time.Clock.fixed(java.time.Instant.parse("2026-10-15T00:00:00Z"),java.time.ZoneId.of("Asia/Tokyo")))
        val vm=AppViewModel(repo,testPreferences.preferences,testReferenceRates(testPreferences.preferences,repo.clock))
        try {
            fun yuan(n:Long)=Money(Currency.CNY,n)
            val (s,f,payment)=runBlocking {
                val b=repo.createBook("循环",Currency.CNY,startDate="2026-10-01")
                val bank=repo.saveAccount(b,"银行",AccountType.BANK,Currency.CNY,yuan(0),"2026-10-01")
                val loan=repo.saveAccount(b,"借入",AccountType.LOAN,Currency.CNY,yuan(0),"2026-10-01")
                repo.commitFinancialLedger(repo.previewBorrowing(b,FinancialBorrowingInput(loan,"借入",FinanceMode.CREDIT_LINE,yuan(157752),"2026-10-08",bank,yuan(157752))))
                val rule=FinancialRuleVersion("",b,loan,FinanceMode.CREDIT_LINE,"2026-10-01","Asia/Tokyo",BillingRule(31,true,1,5,bank),
                    revolving=RevolvingRule(InterestRule("0",ChargeFrequency.DAILY,BalanceBasis.EVENT_BALANCE,true,true,365,ChargeRounding.PERIOD_TOTAL,"DOWN",FirstCharge.NORMAL),
                        PaymentMethod.TOTAL_PAYMENT,20000,allocation=AllocationOrder.FEES_FIRST,automatic=true),limitRecovery=LimitRecovery.PAYMENT_DATE)
                repo.commitFinancialRule(repo.previewFinancialRule(b,loan,rule))
                val pay=FinancialRepaymentInput(bank,loan,yuan(1000),"2026-10-11",yuan(1000),yuan(1000),yuan(0),yuan(0),platformConfirmed=true,clearingDate="2026-10-11")
                val id=requireNotNull(repo.commitFinancialLedger(repo.previewRepayment(b,pay)))
                vm.preferences.select(b)
                Triple(repo.snapshot(repo.dao.book(b)!!).first(),db.financialDao().graph(b).first()!!,id)
            }
            val loan=s.accounts.single{it.type==AccountType.LOAN.name}
            val slot=FinancialDraftContext("POOL",loan.id).slot()
            var look by mutableStateOf("magazine" to "zh")
            var open by mutableStateOf(true)
            ui.setContent{YohakuTheme(look.first,look.second){if(open)FinancialPoolEditor(s,loan,f,null,vm,{open=false})}}
            fun waitForForm()=ui.waitUntil(10000){ui.onAllNodesWithTag("pool-opening").fetchSemanticsNodes().isNotEmpty()}
            fun tap(tag:String) {
                finishFinancialInputBeforeTap(ui,tag)
                ui.onNodeWithTag(tag).performScrollTo().performClick()
            }
            waitForForm()
            ui.onNodeWithTag("financial-draft-menu").assertDoesNotExist()
            ui.onNodeWithTag("finance-flow-close").performClick()
            ui.waitForIdle()
            assertNull(runBlocking{db.financialDao().draft(s.book.id,slot)})
            ui.runOnIdle{open=true}
            waitForForm()
            tap("pool-opening-none")
            tap("pool-source-transaction")
            ui.onNodeWithTag("pool-share-$payment-0").assertIsSelected()
            tap("pool-share-$payment-1")
            val field=ui.onNodeWithTag("field-属于循环的金额")
            field.performScrollTo().performTextReplacement("0")
            ui.onNodeWithTag("pool-preview").assertIsNotEnabled()
            field.assertTextEquals("0").performTextInput(".50")
            tap("pool-share-$payment-1")
            field.assertTextEquals("0.50")
            tap("pool-share-$payment-2")
            tap("pool-share-$payment-1")
            ui.onNodeWithTag("pool-preview").assertIsEnabled()
            ui.onNodeWithTag("finance-flow-close").performClick()
            ui.waitUntil(10000){vm.notice.value?.tone==NoticeTone.SUCCESS}
            assertNotNull(runBlocking{db.financialDao().draft(s.book.id,slot)})
            ui.runOnIdle{open=true}
            waitForForm()
            field.assertTextEquals("0.50")
            for(pair in testLooks(this)) {
                ui.runOnIdle{look=pair}
                ui.onNodeWithTag("record-fact-2").performScrollTo()
                ui.onNodeWithText(yuan(157752).display()).assertIsDisplayed()
                if(visualEnabled()) {
                    instrumentation.uiAutomation.waitForIdle(350,5000)
                    val dir=java.io.File(instrumentation.targetContext.filesDir,"verification/pool").apply{mkdirs()}
                    java.io.File(dir,"${pair.first}-${pair.second}-partial.png").outputStream().use{instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
                }
            }
        }finally{vm.viewModelScope.cancel();db.close()}
    }

    @Test fun everyFinancialEditorRestoresItsOwnUnfinishedInputAndDiscardDoesNotChangeFormalFacts() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val repo=LedgerRepository(db,java.time.Clock.fixed(java.time.Instant.parse("2026-10-15T00:00:00Z"),java.time.ZoneId.of("Asia/Tokyo")));val vm=AppViewModel(repo,testPreferences.preferences, testReferenceRates(testPreferences.preferences,repo.clock))
        try {
            val (s,f,l)=runBlocking {
                val b=repo.createBook("下書きの全フォーム",Currency.JPY,"journal","ja")
                val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val loanId=repo.saveAccount(b,"ローン",AccountType.LOAN,Currency.JPY,Money(Currency.JPY,1000),"2026-10-01")
                repo.commitFinancialLedger(repo.previewBorrowing(b,FinancialBorrowingInput(loanId,"期首契約",FinanceMode.FIXED_LOAN,Money(Currency.JPY,1000),"2026-10-01",opening=true)))
                val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"既知",FinanceMode.SINGLE,listOf(KnownBillInput("2026-11-05",10000,10000,0,bank)),principalMinor=10000,opening=true)))
                repo.commitExpectedIncome(repo.previewExpectedIncome(b,ExpectedIncomeInput("予定",Money(Currency.JPY,1000),"2026-10-30",bank)))
                vm.preferences.select(b)
                Triple(repo.snapshot(repo.dao.book(b)!!).first(),db.financialDao().graph(b).first()!!,db.creditLimitDao().graph(b).first()!!)
            }
            val a=s.accounts.first{it.type==AccountType.CREDIT.name};val loan=s.accounts.first{it.type==AccountType.LOAN.name};val plan=f.plans.single();val bill=f.bills.single();val income=s.expectedIncomes.single()
            val resume=FinancialDraftContext("REPAY",a.id,billId=bill.id)
            var screen by mutableStateOf<String?>(null)
            val close={screen=null;Unit}
            var look by mutableStateOf("journal" to "ja")
            ui.setContent{YohakuTheme(look.first,look.second){Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                when(screen) {
                    "RULE"->FinancialRuleEditor(s,a,FinanceMode.SINGLE,null,vm,close)
                    "MANUAL"->ManualFinancialPlanEditor(s,loan,vm,close,s.contracts.single())
                    "PREDICTION"->FinancialPredictionEditor(s,loan,f,null,vm,close,s.contracts.single())
                    "POOL"->FinancialPoolEditor(s,a,f,null,vm,close)
                    "ARRANGEMENT"->FinancialArrangementEditor(s,a,f,plan,vm,close,{},{},{})
                    "BORROW"->FinancialBorrowingEditor(s,loan,vm,close)
                    "RESTORE"->FinancialRepaymentEditor(s,a,f,vm,close,resume=resume)
                    "REPAY"->FinancialRepaymentEditor(s,a,f,vm,close)
                    "BILL"->FinancialBillConfirmationEditor(s,a.id,bill,Currency.JPY,vm,close,KnownBillDraft(bill.date,"1300"))
                    "LIMIT_CONFIG"->CreditLimitConfigEditor(s,a,null,vm,close)
                    "LIMIT_GROUP"->CreditLimitGroupEditor(s,a,null,l,vm,close)
                    "LIMIT_FACT"->CreditLimitFactEditor(s,a,l,"observation",null,vm,close)
                    "EXPECTED"->ExpectedIncomeEditor(s,null,false,vm,close)
                    "ARRIVAL"->ExpectedIncomeEditor(s,income,true,vm,close)
                }
            }}}
            val cases=listOf(
                "RULE" to "締日", "MANUAL" to "元金の合計", "PREDICTION" to "回数", "POOL" to "期首のリボ残高（元金）", "ARRANGEMENT" to "変更手数料", "BORROW" to "借入額", "REPAY" to "実出金総額 · JPY", "BILL" to "今回の金額", "LIMIT_CONFIG" to "総枠", "LIMIT_GROUP" to "名前", "LIMIT_FACT" to "利用可能額", "EXPECTED" to "名前", "ARRIVAL" to "実入金額 · JPY")
            for((kind,label) in cases) {
                ui.runOnIdle{screen=kind}
                val field=ui.onNodeWithTag("field-$label")
                ui.waitUntil(10000){ui.onAllNodesWithTag("field-$label").fetchSemanticsNodes().isNotEmpty()}
                val initial=field.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
                if(kind=="BILL")assertEquals("1300",initial)
                field.performScrollTo().performTextReplacement("1234.")
                if(kind=="REPAY") {
                    ui.onNodeWithTag("repay-basis-1").performScrollTo().performClick()
                    ui.onNodeWithTag("field-返済先の実受取額 · JPY").performScrollTo().performTextReplacement("1200")
                }
                if(kind=="PREDICTION")ui.onNodeWithTag("prediction-current-arrangement").performScrollTo().performClick()
                ui.runOnIdle{screen=null};ui.waitForIdle();ui.runOnIdle{screen=kind}
                ui.waitUntil(10000){ui.onAllNodesWithTag("field-$label").fetchSemanticsNodes().isNotEmpty()}
                field.assertTextEquals("1234.")
                if(kind=="PREDICTION")ui.onNodeWithTag("prediction-current-arrangement").assertIsNotSelected()
                if(kind=="BORROW") {
                    ui.onNodeWithTag("borrow-pool-rules").performScrollTo().performClick()
                    ui.waitUntil(10000){ui.onAllNodesWithTag("finance-rule-preview").fetchSemanticsNodes().isNotEmpty()}
                    ui.onNodeWithTag("finance-flow-close").performClick()
                    field.assertTextEquals("1234.")
                }
                if(kind=="REPAY") {
                    ui.onNodeWithTag("repay-basis-1").assertIsSelected()
                    ui.onNodeWithTag("field-返済先の実受取額 · JPY").assertTextEquals("1200")
                }
                // Starting over drops the draft: the form shows what it was first opened with, now and on the next visit.
                if(kind in setOf("BORROW","BILL")) {
                    fun assertFresh() {
                        ui.waitUntil(10000){ui.onAllNodes(hasTestTag("field-$label") and hasText(initial)).fetchSemanticsNodes().isNotEmpty()}
                        ui.onNodeWithTag("financial-draft-status").assertDoesNotExist()
                    }
                    ui.onNodeWithTag("financial-draft-restart").performScrollTo().performClick()
                    ui.onNodeWithTag("financial-draft-discard-confirm").performClick()
                    assertFresh()
                    ui.runOnIdle{screen=null};ui.waitForIdle();ui.runOnIdle{screen=kind}
                    assertFresh()
                }
                discardFinancialDraft(ui)
                ui.waitUntil(10000){screen==null&&!vm.busy.value}
            }
            for((theme,language) in testLooks(this)){
                ui.runOnIdle{look=theme to language}
                val base=RepaymentDraft(source=bill.paymentAccountId,paid="9000",date=bill.date,clearingDate=bill.date,principal="9000",interest="0",fee="0",
                    rows=listOf(AllocationDraft(billId=bill.id,principal="9000",interest="0",fee="0")),debitObserved=true)
                val withSnapshot=base.copy(suggestion=base.snapshot("previous"))
                for((index,draft) in listOf(base,withSnapshot.copy(paid="4000",principal="4000",rows=listOf(base.rows.single().copy(principal="4000"))),withSnapshot.copy(debitObserved=false)).withIndex()){
                    runBlocking{repo.storeFinancialDraft(resume,s.book.id,repo.json.encodeToString(mapOf("encoded" to repo.json.encodeToString(draft))),"old")}
                    ui.runOnIdle{screen="RESTORE"}
                    val tag=if(index==2)"debit-updated" else "debit-stale"
                    ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
                    val field=ui.onNodeWithTag("field-"+(if(language=="ja")"実出金総額"else "实际扣款总额")+" · JPY")
                    field.assertTextEquals(if(index==2)"10000" else draft.paid)
                    if(visualEnabled()){
                        val instrumentation=InstrumentationRegistry.getInstrumentation()
                        instrumentation.uiAutomation.waitForIdle(350,5000)
                        val dir=java.io.File(context.filesDir,"verification/repayment").apply{mkdirs()}
                        java.io.File(dir,"$theme-$language-restore-$index.png").outputStream().use{instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
                    }
                    if(index!=2){
                        ui.onNodeWithTag(if(index==0)"debit-refresh" else "debit-keep").performScrollTo().performClick()
                        ui.onNodeWithTag("debit-stale").assertDoesNotExist()
                        field.assertTextEquals(draft.paid)
                        val payload=vm.financialDraftSessions.getValue(s.book.id+"/"+resume.slot()).fields.getValue("encoded")
                        val updated=repo.json.decodeFromString<RepaymentDraft>(repo.json.decodeFromString<String>(payload.toString()))
                        assertEquals(if(index==0)"10000" else "4000",updated.rows.single().principal)
                    }
                    discardFinancialDraft(ui)
                    ui.waitUntil(10000){screen==null&&!vm.busy.value}
                }
            }
            assertTrue(runBlocking{db.financialDao().drafts(s.book.id,a.id).first().isEmpty()})
            assertTrue(runBlocking{db.financialDao().drafts(s.book.id,null).first().isEmpty()})
            val after=runBlocking{repo.snapshot(repo.dao.book(s.book.id)!!).first()}
            assertTrue(after.events.isEmpty());assertEquals(10000L,after.balance(a));assertEquals(1,after.expectedIncomes.size)
        }finally{vm.viewModelScope.cancel();db.close()}
    }
}

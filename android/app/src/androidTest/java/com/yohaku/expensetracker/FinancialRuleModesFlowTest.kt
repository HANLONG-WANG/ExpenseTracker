package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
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
class FinancialRuleModesFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    @Before fun open() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-15T00:00:00Z"),ZoneId.of("Asia/Tokyo")))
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
    private fun shot(name:String,windowTag:String?=null) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(350,5000)
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File(context.getExternalFilesDir(null),"phase-c-rule-modes/$name.png");file.parentFile!!.mkdirs()
        val surface=windowTag?.let{ui.onNodeWithTag(it)}?:ui.onRoot()
        file.outputStream().use{surface.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
        if(name.endsWith("-ime")||name.endsWith("-history")) {
            val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(file.parentFile,"$name-screen.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
    @Test fun cardSetupCanSaveAccountWithoutBilling() {
        for((theme,language) in testLooks(this@FinancialRuleModesFlowTest)){
            val book=runBlocking{
                val b=repo.createBook("口座",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true));vm.preferences.select(b);b
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("accounts-add")
            val label=if(language=="ja")"種類"else "账户类型"
            tapTag("select-trigger-$label")
            tapTag("select-option-$label-"+AccountType.CREDIT.ordinal)
            textField(if(language=="ja")"口座名"else "账户名称").performTextReplacement("生活カード")
            ui.onNodeWithTag("account-base-toggle").performScrollTo()
            shot("$theme-$language-card-setup","sheet-scroll")
            tapTag("account-save-button")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.accounts?.any{it.name=="生活カード"}==true}
            assertTrue(runBlocking{db.financialDao().graph(book).first()!!.storedRules.isEmpty()})
        }
    }

    /** An untouched tier table may stay unfinished, as in the rule editor; the account's own billing days may not. */
    @Test fun cardSetupListsMissingBillingBeforePreview() {
        for((theme,language) in testLooks(this@FinancialRuleModesFlowTest)) {
            fun word(zh:String,ja:String)=if(language=="ja")ja else zh
            lateinit var existing:String
            val book=runBlocking{
                val b=repo.createBook("口座",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.saveAccount(b,"支払口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-10-01")
                existing=repo.saveAccount(b,"既存カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true));vm.preferences.select(b);b
            }
            fun blocked(save:String,vararg missing:String) {
                missing.forEach{ui.onNode(hasText(it,substring=true) and hasAnyAncestor(hasTestTag("form-gaps")),useUnmergedTree=true).assertExists()}
                ui.onNodeWithTag(save).assertIsNotEnabled()
            }
            val closing=word("结账日","締日");val payment=word("扣款日","引落日");val payer=word("付款账户","引落口座")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("accounts-add")
            val kind=word("账户类型","種類")
            tapTag("select-trigger-$kind");tapTag("select-option-$kind-"+AccountType.CREDIT.ordinal)
            textField(word("账户名称","口座名")).performTextReplacement("生活カード")
            tapTag("account-base-toggle");tapTag("billing-mode-REVOLVING")
            val method=ui.onNode(hasClickAction() and hasAnyAncestor(hasTestTag("finance-choice-paymentMethod")))
                .performScrollTo().fetchSemanticsNode().config[SemanticsProperties.TestTag]
            tapTag(method);tapTag("select-option-${method.removePrefix("select-trigger-")}-"+(PaymentMethod.BALANCE_TIERS.ordinal+1))
            blocked("account-save-button",closing,payment,payer)
            ui.onNodeWithTag("account-save-button").performScrollTo()
            shot("$theme-$language-card-gaps","sheet-scroll")
            tapTag("form-gaps");ui.onNodeWithTag("billing-closing").assertIsDisplayed()
            tapTag("billing-closing");tapTag("billing-closing-day-15");tapTag("billing-payment");tapTag("billing-payment-day-10")
            blocked("account-save-button",payer)
            tapTag("form-gaps");ui.onNodeWithTag("select-trigger-$payer").assertIsDisplayed()
            shot("$theme-$language-card-gap-payer","sheet-scroll")
            tapTag("select-trigger-$payer");tapTag("select-option-$payer-1")
            ui.onNodeWithTag("form-gaps").assertDoesNotExist()
            tapTag("account-save-button")
            ui.waitUntil(10000){ui.onAllNodesWithTag("finance-flow-close").fetchSemanticsNodes().isNotEmpty()}
            shot("$theme-$language-card-preview")
            val unchecked=isToggleable() and isOff() and hasAnyAncestor(hasTestTag("finance-flow-scroll"))
            while(ui.onAllNodes(unchecked).fetchSemanticsNodes().isNotEmpty()){ui.onAllNodes(unchecked)[0].performScrollTo().performClick();ui.waitForIdle()}
            tapTag("account-save-button")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.accounts?.any{it.name=="生活カード"}==true}
            assertEquals(2,runBlocking{db.financialDao().graph(book).first()!!.storedRules.size})
            ui.waitUntil(10000){ui.onAllNodesWithTag("finance-flow-close").fetchSemanticsNodes().isEmpty()}
            ui.runOnIdle{vm.openAccountPage(existing,"rules","rules")}
            tapTag("billing-base-edit")
            blocked("billing-base-save",closing,payment,payer)
            shot("$theme-$language-base-gaps")
        }
    }

    /** Configure through the native form; fixtures only establish existing debt and a platform bill. */
    @Test fun configureAllModesAndFixedLoanMethodsWithoutChangingKnownFacts() {
        val args=InstrumentationRegistry.getArguments()
        val cases=listOf("SINGLE","INSTALLMENT","REVOLVING","CREDIT_LINE","EQUAL_PRINCIPAL","ANNUITY","INTEREST_ONLY","MANUAL","SPECIAL")
        for((theme,language) in testLooks(this@FinancialRuleModesFlowTest))
        for(case in cases.filter{args.getString("modeCase")?.let{v->v==it}?:true}) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val mode=when(case){"EQUAL_PRINCIPAL","ANNUITY","INTEREST_ONLY","MANUAL"->FinanceMode.FIXED_LOAN;"SPECIAL"->FinanceMode.CREDIT_LINE;else->FinanceMode.valueOf(case)}
            val (book,bank,account,bill)=runBlocking {
                val b=repo.createBook("$case $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"支払口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-10-01")
                val a=repo.saveAccount(b,"既存の債務",if(mode in listOf(FinanceMode.FIXED_LOAN,FinanceMode.CREDIT_LINE))AccountType.LOAN else AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,1000),"2026-10-01")
                val plan=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(a,"既知請求",mode,listOf(KnownBillInput("2026-11-15",1000,null,null,bank)))))!!
                val known=db.financialDao().bills(b,plan).single()
                vm.preferences.select(b);listOf(b,bank,a,known.id)
            }
            val originalBill=runBlocking{db.financialDao().bill(book,bill)!!}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("account-$account");tapTag("finance-tab-manage");tapTag("finance-manage-rules");tapTag("finance-edit-${mode.name}")
            fun field(key:String)=ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("finance-field-$key")))
            fun fill(key:String,value:String){field(key).performScrollTo().performTextReplacement(value)}
            fun choice(key:String,index:Int) {
                val trigger=ui.onNode(hasClickAction() and hasAnyAncestor(hasTestTag("finance-choice-$key")))
                trigger.performScrollTo()
                val tag=trigger.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.TestTag]
                tapTag(tag)
                tapTag("select-option-${tag.removePrefix("select-trigger-")}-$index")
            }
            fun segment(key:String,index:Int){tapTag("finance-choice-$key-$index");ui.onNodeWithTag("finance-choice-$key-$index").assertIsSelected()}
            if(mode in listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)) {
                fill("closing","31");fill("payday","15");segment("closingIncluded",0);fill("monthOffset","1")
                tapTag("select-trigger-"+text("付款账户","引落口座"));ui.onNodeWithText("支払口座 · JPY").performScrollTo().performClick()
            }
            if(mode==FinanceMode.INSTALLMENT) {
                tapTag("finance-periods-3");ui.onNodeWithTag("finance-periods-3").assertIsOn();choice("feeMethod",InstallmentFeeMethod.TOTAL_AMOUNT.ordinal+1);fill("totalFee","30")
            }
            if(mode==FinanceMode.FIXED_LOAN)choice("loanMethod",LoanMethod.valueOf(case).ordinal+1)
            val interest=mode in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)||mode==FinanceMode.FIXED_LOAN&&case!="MANUAL"
            if(interest) {
                fill("apr","12");choice("frequency",ChargeFrequency.MONTHLY.ordinal+1)
                if(mode in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)) {
                    choice("paymentMethod",(if(mode==FinanceMode.REVOLVING)PaymentMethod.FIXED_PRINCIPAL else PaymentMethod.TOTAL_PAYMENT).ordinal+1)
                    fill("payment","200")
                    if(mode==FinanceMode.REVOLVING)segment("automatic",1)else ui.onAllNodesWithTag("finance-choice-automatic").assertCountEquals(0)
                }
            }
            if(case=="SINGLE") {
                ui.onNodeWithTag("billing-example").performScrollTo()
                shot("$theme-$language-closing-example","finance-flow")
            }
            tapTag("finance-advanced")
            if(case=="REVOLVING"){
                // Untouched defaults carry no source; a changed one says who set it.
                ui.onAllNodesWithTag("finance-source-balance").assertCountEquals(0)
                ui.onNodeWithTag("finance-source-confirm").assertExists()
                ui.onNodeWithTag("finance-technical-sources").performScrollTo()
                shot("$theme-$language-technical-sources","finance-flow")
            }
            if(interest) {
                choice("balance",BalanceBasis.OPENING_BALANCE.ordinal+1);choice("first",FirstCharge.NORMAL.ordinal+1);choice("roundAt",ChargeRounding.PERIOD_TOTAL.ordinal+1)
            }
            if(case=="REVOLVING")ui.onNodeWithTag("finance-source-balance").assert(hasText(text("用户修改","手入力"),substring=true) or hasAnyDescendant(hasText(text("用户修改","手入力"),substring=true)))
            if(mode!=FinanceMode.SINGLE)choice("rounding",1)
            if(mode==FinanceMode.INSTALLMENT||case=="EQUAL_PRINCIPAL")choice("principalRemainder",RemainderPlacement.LAST.ordinal+1)
            if(mode==FinanceMode.INSTALLMENT)choice("feeRemainder",RemainderPlacement.FIRST.ordinal+1)
            if(mode in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE,FinanceMode.FIXED_LOAN))choice("allocation",AllocationOrder.FEES_FIRST.ordinal+1)
            ui.onAllNodesWithTag("finance-choice-recovery").assertCountEquals(0)
            if(case=="CREDIT_LINE")ui.onNodeWithTag("finance-rule-recovery-unset").assertExists()
            if(case=="SPECIAL")fill("unsupported",text("平台特殊算法，使用已知计划","返済先独自の計算・既知プランを使用"))
            tapTag("finance-trial")
            if(mode==FinanceMode.FIXED_LOAN)ui.onNodeWithText(text("计息到哪天","計算終了日")).assertDoesNotExist()
            fill("trialAmount","1000")
            if(mode in listOf(FinanceMode.INSTALLMENT,FinanceMode.FIXED_LOAN))fill("trialCount","3")
            if(mode!=FinanceMode.SINGLE) {
                val label=text("首次付款日","初回支払日")
                val trigger=ui.onNode(hasTestTag(when(mode){FinanceMode.INSTALLMENT->"date-field-0";FinanceMode.FIXED_LOAN->"date-field-1";else->"date-field-2"}) and hasText(label))
                trigger.performScrollTo().performClick()
                // With a billing day and payday the calendar already opens on the date the rule gives, 2026-11-15.
                if(mode !in listOf(FinanceMode.INSTALLMENT,FinanceMode.REVOLVING))ui.onNodeWithContentDescription(text("下一月","次の月")).performScrollTo().performClick()
                ui.onNodeWithContentDescription("2026-11-15").performScrollTo().performClick()
            }
            if(args.getString("realIme")=="true") {
                val input=field("trialAmount");input.performScrollTo().performClick();input.performTextReplacement("1000")
                ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
                if(case in listOf("ANNUITY","CREDIT_LINE"))shot("$theme-$language-$case-ime")
            }
            tapTag("finance-calculate")
            ui.waitUntil(10000){!vm.busy.value}
            assertNull("$case: ${vm.error.value}",vm.error.value)
            val principals=when(case){"SINGLE"->listOf(1000L);"INSTALLMENT","EQUAL_PRINCIPAL"->listOf(333L,333L,334L);"REVOLVING"->listOf(200L);"CREDIT_LINE"->listOf(190L);"ANNUITY"->listOf(330L,334L,336L);"INTEREST_ONLY"->listOf(0L,0L,1000L);else->emptyList()}
            val fees=when(case){"SINGLE"->listOf(0L);"INSTALLMENT","INTEREST_ONLY"->listOf(10L,10L,10L);"EQUAL_PRINCIPAL","ANNUITY"->listOf(10L,6L,3L);"REVOLVING","CREDIT_LINE"->listOf(10L);else->emptyList()}
            if(principals.isNotEmpty()) {
                ui.waitUntil(10000){ui.onAllNodesWithTag("finance-flow-back").fetchSemanticsNodes().isNotEmpty()}
                // The result page can also say why nothing could be calculated.
                assertTrue("$case: "+ui.onNodeWithTag("finance-flow-scroll").printToString(20),ui.onAllNodesWithTag("finance-trial-period-${principals.size}").fetchSemanticsNodes().isNotEmpty())
                for(i in principals.indices) {
                    val row=ui.onNodeWithTag("finance-trial-period-${i+1}")
                    row.assert(hasAnyDescendant(hasText(Money(Currency.JPY,principals[i]).display())))
                    row.assert(hasAnyDescendant(hasText(Money(Currency.JPY,fees[i]).display())))
                }
                ui.onNodeWithTag("finance-trial-period-1").performScrollTo();shot("$theme-$language-$case-calculation")
            }else {
                ui.onNode(hasText(if(case=="MANUAL")text("手动模式请填写平台逐期计划。","手動方式では返済先の各回の予定を入力してください。")else text("平台特殊算法，使用已知计划","返済先独自の計算・既知プランを使用")) and !hasSetTextAction()).assertExists()
                ui.onAllNodes(hasTestTag("finance-trial-period-1")).assertCountEquals(0)
            }
            tapTag("finance-flow-back")
            if(case=="CREDIT_LINE") {
                // The calculation above succeeds while availability is still unknown.
                tapTag("finance-rule-open-limits");tapTag("limit-configure")
                ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("limit-total"))).performScrollTo().performTextReplacement("10000")
                ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("limit-used"))).performScrollTo().performTextReplacement("1000")
                tapTag("limit-method")
                for((label,option) in listOf(
                    text("计入已用的金额","利用に数える額") to text("只算本金","元金のみ"),
                    text("从哪天起占用","使用開始の時点") to text("交易当天","取引日"),
                    text("还款后何时恢复","返済後の回復") to text("逐笔确认恢复","回復を個別に確認"))) {
                    tapTag("select-trigger-$label");ui.onNodeWithText(option).performScrollTo().performClick()
                }
                tapTag("limit-preview");tapTag("limit-confirm")
                ui.waitUntil(10000){!vm.busy.value&&vm.creditLimitState.value?.configs?.count{it.accountId==account}==1}
                tapTag("finance-return-rule")
                field("apr").assertTextEquals("12");field("trialAmount").assertTextEquals("1000")
                assertNull(vm.financialRuleReview.value)
                if(ui.onAllNodesWithTag("finance-rule-recovery-current").fetchSemanticsNodes().isEmpty())tapTag("finance-advanced")
                ui.onNodeWithTag("finance-rule-recovery-current").assertTextEquals(text("逐笔确认恢复","回復を個別に確認"))
                ui.onNodeWithTag("finance-rule-recovery-current").performScrollTo();shot("$theme-$language-$case-shared-recovery")
            }
            tapTag("finance-rule-preview")
            ui.waitUntil(10000){vm.financialRuleReview.value!=null&&!vm.busy.value}
            val review=vm.financialRuleReview.value!!
            if(case=="SPECIAL")assertTrue(review.readiness is RuleReadiness.Unsupported)else assertEquals(RuleReadiness.Complete,review.readiness)
            assertEquals(mode,review.rule.mode);assertNull(review.rule.limitRecovery)
            assertEquals(listOf(originalBill),review.retainedConfirmedBills)
            shot("$theme-$language-$case-review")
            if(case=="SINGLE")shot("$theme-$language-rule-first-version-review")
            tapTag("finance-rule-confirm")
            ui.waitUntil(10000){vm.financialRuleReview.value==null&&!vm.busy.value}
            val saved=runBlocking{db.financialDao().rules(book,account).single()}
            val rule=repo.json.decodeFromString<FinancialRuleVersion>(saved.json)
            assertEquals(review.rule.copy(id=rule.id),rule)
            tapTag("finance-edit-${mode.name}")
            if(interest)field("apr").assertTextEquals("12")
            if(case=="SPECIAL"){tapTag("finance-advanced");field("unsupported").assertTextEquals(text("平台特殊算法，使用已知计划","返済先独自の計算・既知プランを使用"))}
            tapTag("finance-flow-close")
            runBlocking {
                val snapshot=repo.snapshot(repo.dao.book(book)!!).first()
                assertTrue(snapshot.events.isEmpty());assertTrue(snapshot.postings.isEmpty())
                assertEquals(20000L,snapshot.balance(snapshot.accounts.first{it.id==bank}))
                assertEquals(1000L,snapshot.balance(snapshot.accounts.first{it.id==account}))
                assertEquals(originalBill,db.financialDao().bill(book,bill))
                if(case=="CREDIT_LINE") {
                    val limits=db.creditLimitDao().graph(book).first()!!
                    assertEquals(1,limits.configs.count{it.accountId==account});assertEquals("MANUAL",limits.configs.single{it.accountId==account}.recovery)
                    assertEquals(9000L,accountCreditLimit(snapshot,db.financialDao().graph(book).first()!!,limits,account,"2026-10-15").effectiveTotalMinor)
                }
                assertNull(originalBill.principalMinor);assertNull(originalBill.feeMinor)
            }
        }
    }
    @Test fun percentageTiersListEveryRequiredFieldBeforeTheNextStep() {
        for((theme,language) in testLooks(this)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,loan)=runBlocking {
                val b=repo.createBook("Tiers $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val a=repo.saveAccount(b,"カードローン",AccountType.LOAN,Currency.JPY,Money(Currency.JPY,100000),"2026-10-01")
                vm.preferences.select(b);b to a
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("account-$loan");tapTag("finance-tab-manage");tapTag("finance-manage-rules");tapTag("finance-edit-CREDIT_LINE")
            fun choice(label:String,index:Int){tapTag("select-trigger-$label");tapTag("select-option-$label-$index")}
            fun input(tag:String,value:String)=ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(tag))).performScrollTo().performTextReplacement(value)
            choice(text("每月还款方式","毎月の支払方式"),PaymentMethod.BALANCE_TIERS.ordinal+1)
            ui.onNodeWithTag("form-gaps").assertDoesNotExist()
            tapTag("toggle-"+text("按余额比例计算含息月还","残高に対する割合で元利月額を計算"))
            fun gaps(expected:String){ui.onNodeWithTag("form-gaps").assertTextContains(expected,substring=true);ui.onNodeWithTag("finance-rule-preview").assertIsNotEnabled()}
            // The hint names the first three and says there are more.
            gaps(text("每档比例、取整单位、月还取整","各区分の割合、丸め単位、月額の端数処理"))
            shot("$theme-$language-tier-gaps","finance-flow")
            input("finance-rule-tier-amount-0","3")
            gaps(text("取整单位、月还取整、可以选哪天扣款","丸め単位、月額の端数処理、選べる返済日"))
            tapTag("form-gaps")
            ui.onNodeWithTag("finance-field-roundUnit").assertIsDisplayed()
            shot("$theme-$language-tier-gaps-jump","finance-flow")
            input("finance-field-roundUnit","1000")
            choice(text("月还取整","月額の端数処理"),1)
            val custom=ui.onNodeWithTag("finance-days-add")
            custom.assertContentDescriptionEquals(text("自定义扣款日","返済日を指定"))
            tapTag("finance-days-add")
            custom.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,text("已展开","展開中")))
            input("finance-days-other","32")
            ui.onNodeWithTag("finance-days-other-add").assertIsNotEnabled()
            ui.onNodeWithTag("finance-days-range").performScrollTo().assertTextContains("31",substring=true)
            shot("$theme-$language-day-range","finance-flow")
            input("finance-days-other","10")
            tapTag("finance-days-other-add")
            ui.onNodeWithTag("finance-days-10").assertIsOn()
            gaps(text("依据","根拠"))
            choice(text("依据","根拠"),1)
            ui.onNodeWithTag("form-gaps").assertDoesNotExist()
            tapTag("finance-rule-preview")
            ui.waitUntil(10000){vm.financialRuleReview.value!=null&&!vm.busy.value}
            assertEquals(listOf(10),vm.financialRuleReview.value!!.rule.revolving!!.percentagePayment!!.allowedPaymentDays)
            tapTag("finance-flow-back");tapTag("finance-flow-close")
        }
    }

    @Test fun editedVersionShowsClearedConditionsAndRefreshesItsComparisonBaseline() {
        for((theme,language) in testLooks(this)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,card)=runBlocking {
                val b=repo.createBook("Rule diff $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"支払口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val a=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                repo.commitFinancialRule(repo.previewFinancialRule(b,a,FinancialRuleVersion("",b,a,FinanceMode.SINGLE,"2026-10-01","Asia/Tokyo",BillingRule(31,true,1,15,bank))))
                val category=repo.saveCategory(b,"買物",EntryKind.EXPENSE,null)
                repo.saveEntry(b,EntryDraft(accountId=a,categoryId=category,amount="800",date="2026-10-10",merchant="書店",cardPaymentChoice="SINGLE"))
                vm.preferences.select(b);b to a
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("account-$card");tapTag("finance-tab-manage");tapTag("finance-manage-rules");tapTag("finance-edit-SINGLE")
            val closing=ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("finance-field-closing")))
            closing.performScrollTo().performTextReplacement("30")
            tapTag("select-trigger-"+text("付款账户","引落口座"))
            tapTag("select-option-"+text("付款账户","引落口座")+"-0")
            tapTag("finance-rule-preview")
            ui.onNodeWithTag("finance-rule-diff-billing.closingDay").assert(hasAnyDescendant(hasContentDescription(text("每月月末结账，次月 15 日扣款 → 每月 30 日结账，次月 15 日扣款","毎月末締め・翌月15日引落 → 毎月30日締め・翌月15日引落"))))
            ui.onNodeWithTag("finance-rule-diff-billing.paymentAccountId").assert(hasAnyDescendant(hasText("支払口座 → "+text("未填写","未入力"))))
            ui.onNodeWithTag("finance-rule-diff-billing.paymentAccountId").assert(hasAnyDescendant(hasText(text("付款账户","引落口座"))))
            assertTrue(vm.financialRuleReview.value!!.periods.any{it.planName=="書店"&&it.reason=="CARD_PAYMENT_ACCOUNT_REQUIRED"})
            ui.onAllNodesWithText(text("卡规则缺付款账户，扣款后余额未知","カード条件に引落口座がない・残高不明")).assertCountEquals(1)
            alignFinancialFlowSection(ui,"finance-rule-diff-billing.closingDay")
            shot("$theme-$language-rule-new-version-diff","finance-flow")
            alignFinancialFlowSection(ui,"rule-impact-periods")
            shot("$theme-$language-rule-period-impact","finance-flow")
            tapTag("finance-flow-back");closing.assertTextEquals("30")
            tapTag("finance-rule-preview")
            val first=vm.financialRuleReview.value!!.rule
            runBlocking{repo.commitFinancialRule(repo.previewFinancialRule(book,card,first.copy(billing=first.billing!!.copy(closingDay=28))))}
            tapTag("finance-rule-confirm")
            ui.waitUntil(10000){vm.financialReviewRefreshed.value&&!vm.busy.value}
            ui.onNodeWithTag("finance-rule-diff-billing.closingDay").assert(hasAnyDescendant(hasContentDescription(text("每月 28 日结账，次月 15 日扣款 → 每月 30 日结账，次月 15 日扣款","毎月28日締め・翌月15日引落 → 毎月30日締め・翌月15日引落"))))
            assertEquals(2,runBlocking{db.financialDao().rules(book,card).size})
            tapTag("finance-review-full-details")
            ui.onNodeWithTag("finance-rule-confirm").assertIsDisplayed()
            tapTag("finance-rule-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.financialRuleReview.value==null}
            runBlocking {
                val versions=db.financialDao().rules(book,card)
                assertEquals(3,versions.size)
                val saved=db.commandDao().source("local-rule:"+versions.maxBy{it.version}.id)!!
                val inverse=vm.commands.prepareUndo(saved.planId)
                val impact=vm.commands.preview(inverse.planId)
                assertTrue(impact.executable)
                vm.commands.confirm(inverse.planId,commandChecks(impact))
                assertEquals(2,db.financialDao().rules(book,card).size)
            }
        }
    }

    @Test fun savingInstallmentRuleShowsChangedProtectedAndBackfilledBills() {
        for((theme,language) in testLooks(this)) {
            val (book,card,history,protectedBill)=runBlocking {
                val b=repo.createBook("分割 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val a=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                val rule=FinancialRuleVersion("",b,a,FinanceMode.INSTALLMENT,"2026-10-01","Asia/Tokyo",BillingRule(20,true,1,5,bank),
                    installment=InstallmentRule(listOf(2),InstallmentFeeMethod.TOTAL_AMOUNT,totalFeeMinor=60,
                        principalRemainder=RemainderPlacement.LAST,feeRemainder=RemainderPlacement.LAST,roundingMode="HALF_UP"))
                repo.commitFinancialRule(repo.previewFinancialRule(b,a,rule))
                val category=repo.saveCategory(b,"買物",EntryKind.EXPENSE,null)
                val purchase=EntryDraft(accountId=a,categoryId=category,amount="1000",date="2026-10-10",merchant="書店",cardPaymentChoice="INSTALLMENT",cardPaymentPeriods="2")
                repo.saveEntry(b,purchase)
                val history=repo.saveEntry(b,purchase.copy(merchant="文具店",amount="900",date="2026-10-12",cardPaymentPeriods="3"))
                val known=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(a,"平台明細",FinanceMode.INSTALLMENT,
                    listOf(KnownBillInput("2026-11-01",400,400,0,bank)))))!!
                vm.preferences.select(b)
                listOf(b,a,history,db.financialDao().bills(b,known).single().id)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("account-$card");tapTag("finance-tab-manage");tapTag("finance-manage-rules");tapTag("finance-edit-INSTALLMENT")
            fun fill(key:String,value:String)=ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("finance-field-$key"))).performScrollTo().performTextReplacement(value)
            tapTag("finance-periods-3");fill("totalFee","100")
            tapTag("finance-rule-preview")
            ui.waitUntil(10000){vm.financialRuleReview.value!=null&&!vm.busy.value}
            val review=vm.financialRuleReview.value!!
            val changed=review.periods.single{it.planName=="書店"&&it.number==1}
            assertEquals("confirmation.rebuilt",changed.reason)
            val rebuilt=ui.onNodeWithTag("rule-impact-period-${changed.billId}")
            val kept=ui.onNodeWithTag("rule-impact-period-$protectedBill")
            val source=ui.onNodeWithTag("rule-impact-source-$history")
            alignFinancialFlowSection(ui,"rule-impact-periods")
            rebuilt.assertIsDisplayed().assert(hasAnyDescendant(hasText("¥530 → ¥550")))
            kept.assertIsDisplayed().assert(hasAnyDescendant(hasText(if(language=="ja")"確定済み・変更なし" else "已确认，不变")))
            source.assertIsDisplayed().assert(hasText("文具店 · 2026-10-12 · ¥900",substring=true))
            shot("$theme-$language-rule-backfill-impact","finance-flow")
            tapTag("finance-rule-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.financialRuleReview.value==null}
            runBlocking {
                assertEquals(550L,db.financialDao().bill(book,changed.billId)!!.totalMinor)
                assertEquals(400L,db.financialDao().bill(book,protectedBill)!!.confirmedTotalMinor)
                val added=db.financialDao().plans(book,card).single{it.sourceEventId==history}
                assertEquals(3,db.financialDao().bills(book,added.id).size)
            }
        }
    }

}

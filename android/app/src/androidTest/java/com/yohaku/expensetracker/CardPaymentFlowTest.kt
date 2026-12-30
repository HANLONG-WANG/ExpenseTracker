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
class CardPaymentFlowTest {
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
        val file=File(context.getExternalFilesDir(null),"phase-c-card/$name.png");file.parentFile!!.mkdirs()
        val surface=windowTag?.let{ui.onNodeWithTag(it)}?:ui.onRoot()
        file.outputStream().use{surface.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
        if(name.endsWith("-ime")||name.endsWith("-history")) {
            val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(file.parentFile,"$name-screen.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
    @Test fun cardPaymentEntryOverviewAndDebitMonthStatementsInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@CardPaymentFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,card,category)=runBlocking {
                val b=repo.createBook("支払月 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"引落銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,700),"2026-10-01")
                repo.saveAccount(b,"別の銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,5000),"2026-10-01")
                val a=repo.saveAccount(b,"手動カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                val cat=repo.saveCategory(b,"買物",EntryKind.EXPENSE,null)
                for(mode in listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT))repo.commitFinancialRule(repo.previewFinancialRule(b,a,FinancialRuleVersion("",b,a,mode,"2026-10-01","Asia/Tokyo",BillingRule(20,true,1,5,bank),installment=if(mode==FinanceMode.INSTALLMENT)InstallmentRule(listOf(3),InstallmentFeeMethod.TOTAL_AMOUNT,totalFeeMinor=60,principalRemainder=RemainderPlacement.LAST,feeRemainder=RemainderPlacement.LAST,roundingMode="HALF_UP")else null)))
                repo.saveEntry(b,EntryDraft(accountId=a,categoryId=cat,amount="2000",date="2026-10-21",merchant="翌々月の利用",cardPaymentChoice="SINGLE"))
                repo.saveEntry(b,EntryDraft(accountId=a,categoryId=cat,amount="400",date="2026-10-15",merchant="未補完の利用"))
                repo.commitExpectedIncome(repo.previewExpectedIncome(b,ExpectedIncomeInput("収入予定",Money(Currency.JPY,500),"2026-11-01",bank)))
                vm.preferences.select(b);Triple(b,a,cat)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            val snapshot=(vm.state.value as AppState.Ready).snapshot!!
            ui.runOnIdle{vm.startEntry(snapshot);vm.changeEntry(book,vm.entry.value!!.copy(accountId=card,categoryId=category));vm.navigate("entry")}
            textField(text("金额","金額")+" · JPY").performScrollTo().performTextReplacement("3000")
            tapTag("select-trigger-"+text("平台当前付款方式","現在の支払方法"))
            ui.onNodeWithText(text("未确认","未確認")).performScrollTo().assertIsDisplayed()
            shot("$theme-$language-card-method-last")
            ui.onNodeWithText(text("指定月一次付","指定月一括")).performScrollTo().performClick()
            val paymentMonth=text("付款月","支払月")
            tapTag("select-trigger-$paymentMonth")
            ui.onNodeWithTag("payment-year-previous").assertIsNotEnabled()
            ui.onNodeWithTag("select-option-$paymentMonth-0").assertTextContains("11月")
            tapTag("payment-year-next")
            ui.onNodeWithTag("select-option-$paymentMonth-11").performScrollTo()
            shot("$theme-$language-card-deferred-month")
            tapTag("select-option-$paymentMonth-11")
            assertEquals("2027-12",vm.entry.value!!.cardPaymentMonth)
            tapTag("select-trigger-"+text("平台当前付款方式","現在の支払方法"))
            ui.onNodeWithText(text("分期","分割払い")).performScrollTo().performClick()
            val periods=textField(text("分期次数","分割回数"));periods.performScrollTo()
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")tapTag("field-"+text("分期次数","分割回数"))
            periods.performTextReplacement("3")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true") {
                ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
                shot("$theme-$language-payment-ime")
            }
            tapTag("entry-notes-toggle")
            val billingMonth=text("账单月","請求月")
            ui.onNodeWithTag("card-billing-month").performScrollTo()
            tapTag("select-trigger-$billingMonth")
            ui.onNodeWithTag("select-option-$billingMonth-0").performScrollTo().assertTextContains(text("自动 · 2026-10","自動 · 2026-10"),substring=true)
            shot("$theme-$language-card-billing-month")
            tapTag("select-option-$billingMonth-0")
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("entry-review-installment").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("entry-review-installment").performScrollTo().assertIsDisplayed()
            shot("$theme-$language-card-installment-review","theme-sheet")
            tapTag("entry-review-confirm")
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val saved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            val event=saved.visibleEvents.single{it.cardPaymentMode=="INSTALLMENT"}
            assertNull(event.cardBillingMonth)
            assertEquals(3,event.cardPaymentPeriods);assertEquals(3,saved.events.size);assertEquals(5400L,saved.balance(saved.accounts.first{it.id==card}));assertEquals(5400L,saved.monthExpense("2026-10"))
            val pending=runBlocking {
                val bank=saved.accounts.single{it.name=="引落銀行"}.id
                val plan=db.financialDao().plans(book,card).single{it.sourceEventId==event.id&&it.active}
                val bill=db.financialDao().bills(book,plan.id).single{it.number==1}
                repo.commitFinancialLedger(repo.previewRepayment(book,FinancialRepaymentInput(bank,card,Money(Currency.JPY,500),"2026-10-15",Money(Currency.JPY,500),Money(Currency.JPY,480),Money(Currency.JPY,0),Money(Currency.JPY,20),cashOnly=true,allocations=listOf(RepaymentAllocationInput(bill.id,null,480,0,20)))))!!
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.repayments?.any{it.eventId==pending}==true}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("account-$card")
            ui.waitUntil(10000){ui.onAllNodesWithTag("finance-overview-next").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("finance-funding-amount-"+saved.accounts.single{it.name=="引落銀行"}.id).assertTextEquals("≈ ¥520")
            ui.onNodeWithTag("finance-overview-next").performScrollTo();if (visualEnabled()) ui.waitUntil(5000){vm.notice.value==null};shot("$theme-$language-card-overview")
            ui.onNodeWithTag("finance-pending-$pending").assertExists()
            ui.onNodeWithTag("finance-overview-repay").assertExists()
            tapTag("finance-attention-CARD_PAYMENT_CHOICE_REQUIRED")
            val unchosen=saved.visibleEvents.single{it.merchant=="未補完の利用"}
            tapTag("finance-unplanned-${unchosen.id}")
            ui.onNodeWithTag("card-payment-choice").performScrollTo().assertIsDisplayed()
            shot("$theme-$language-debt-reason-editor")
            ui.entryAction("entry-cancel-edit").performClick()
            val bank=saved.accounts.single{it.name=="引落銀行"}
            ui.onNodeWithTag("finance-funding-${bank.id}").performScrollTo();shot("$theme-$language-card-funding")
            tapTag("finance-tab-statement")
            ui.onNodeWithTag("finance-statement-amount").assertTextEquals("≈ ¥1,020")
            ui.onNodeWithTag("finance-statement-total").performScrollTo();shot("$theme-$language-card-statement")
            tapTag("statement-unplanned")
            ui.onNodeWithTag("finance-todo").assertIsDisplayed()
            tapTag("finance-tab-statement")
            val later=saved.events.single{it.merchant=="翌々月の利用"}
            val laterBill=vm.financialState.value!!.bills.first{bill->vm.financialState.value!!.plans.any{it.id==bill.planId&&it.sourceEventId==later.id}}
            ui.onNodeWithTag("statement-bill-${laterBill.id}").assertDoesNotExist()
            tapTag("finance-statement-next")
            ui.onNodeWithTag("finance-statement-amount").assertTextEquals("≈ ¥3,020")
            ui.onNodeWithTag("finance-statement-total").assert(hasAnyDescendant(hasText(text("预测 2 笔","予測 2 件"))))
            ui.onNodeWithTag("statement-bill-${laterBill.id}").assertExists()
            ui.onNodeWithTag("finance-statement-total").performScrollTo();shot("$theme-$language-card-next-month")
            val eventBill=vm.financialState.value!!.bills.first{bill->bill.date.take(7)==laterBill.date.take(7)&&vm.financialState.value!!.plans.any{it.id==bill.planId&&it.sourceEventId==event.id}}
            tapTag("statement-bill-${eventBill.id}");tapTag("finance-period-source-${event.id}")
            tapTag("sheet-close")
            ui.runOnIdle{vm.editEntry(saved,event)}
            ui.onNodeWithTag("select-trigger-"+text("平台当前付款方式","現在の支払方法")).assertExists()
            textField(text("分期次数","分割回数")).assertTextEquals("3")
            ui.entryAction("entry-cancel-edit").performClick()
            val final=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(4,final.events.size);assertEquals(200L,final.balance(final.accounts.single{it.name=="引落銀行"}));assertEquals(5400L,final.monthExpense("2026-10"))
            assertNull(vm.error.value)
        }
    }
    @Test fun debtReasonGroupsAllowSelectionAndWaitingUntilStatementClose() {
        for((theme,language) in testLooks(this)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,card,purchases)=runBlocking {
                val b=repo.createBook("支払方法 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,5000),"2026-10-01")
                val a=repo.saveAccount(b,"生活カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,500),"2026-10-01")
                repo.commitFinancialRule(repo.previewFinancialRule(b,a,FinancialRuleVersion("",b,a,FinanceMode.SINGLE,"2026-10-01","Asia/Tokyo",BillingRule(20,true,1,5,bank))))
                val category=repo.saveCategory(b,"買物",EntryKind.EXPENSE,null)
                val events=listOf("書店","文具店","喫茶店").mapIndexed{i,name->
                    repo.saveEntry(b,EntryDraft(accountId=a,categoryId=category,date="2026-10-${10+i}",amount="${(i+1)*100}",merchant=name))
                }
                vm.preferences.select(b);Triple(b,a,events)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("account-$card")
            val choices="finance-attention-CARD_PAYMENT_CHOICE_REQUIRED"
            ui.waitUntil(10000){ui.onAllNodesWithTag(choices).fetchSemanticsNodes().isNotEmpty()}
            val opening=ui.onNodeWithTag("finance-attention-UNASSIGNED_OPENING")
            opening.performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag(choices).assertIsDisplayed().assert(hasText("3"))
            shot("$theme-$language-debt-reason-groups")
            tapTag(choices)
            tapTag("debt-single-preview")
            ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("debt-single-list").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("debt-single-item-${purchases.last()}").assertExists()
            tapTag("debt-single-edit")
            tapTag("debt-single-select-${purchases.last()}")
            tapTag("debt-single-preview")
            ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("debt-single-list").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("debt-single-item-${purchases.last()}").assertDoesNotExist()
            ui.onNodeWithTag("debt-single-item-${purchases[0]}").assertIsDisplayed().assert(hasText("書店"))
            ui.onNodeWithTag("debt-single-item-${purchases[1]}").assertIsDisplayed().assert(hasText("¥200"))
            shot("$theme-$language-batch-single-preview","finance-flow")
            tapTag("debt-single-confirm")
            ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("debt-single-confirm").fetchSemanticsNodes().isEmpty()}
            ui.waitUntil(10000){ui.onAllNodes(hasTestTag(choices) and hasText("1")).fetchSemanticsNodes().isNotEmpty()}
            tapTag(choices);tapTag("debt-wait")
            val waiting=ui.onNodeWithTag("finance-attention-waiting")
            ui.waitUntil(10000){ui.onAllNodesWithTag("finance-attention-waiting").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag(choices).assertDoesNotExist()
            waiting.performScrollTo().assertIsDisplayed()
            shot("$theme-$language-statement-wait-collapsed")
            tapTag("finance-attention-waiting")
            ui.onNodeWithTag(choices).assert(hasText("10/20",substring=true))
            tapTag(choices)
            tapTag("finance-unplanned-${purchases.last()}")
            ui.onNodeWithTag("card-payment-choice").performScrollTo().assertIsDisplayed()
            ui.entryAction("entry-cancel-edit").performClick()
        }
    }

}

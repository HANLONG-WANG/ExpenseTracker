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
class FinancialManualArrangementFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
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
        val file=File(context.getExternalFilesDir(null),"phase-c-manual-arrangement/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
        if(name.endsWith("-ime")||name.endsWith("-history")) {
            val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(file.parentFile,"$name-screen.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
    @Test fun platformScheduleCanBeEnteredComparedAppliedAndViewedWithoutCalculationRules() {
        for((theme,language) in testLooks(this@FinancialManualArrangementFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val b=repo.createBook("手动 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,1000),"2026-10-01")
                val old=repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"原一括",FinanceMode.SINGLE,listOf(KnownBillInput("2026-11-05",1000,1000,0,bank)),1000,complete=true,opening=true)))!!
                vm.preferences.select(b);listOf(b,bank,card,old)
            }
            val book=ids[0];val bank=ids[1];val card=ids[2];val old=ids[3]
            val original=runBlocking{db.financialDao().bills(book,old).single()}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")};tapTag("account-$card");tapTag("finance-tab-plans");openFinancialPlan(ui,vm,old);revealPlanAction(ui,"finance-compare-plan-$old");tapTag("finance-compare-plan-$old")
            ui.onNodeWithTag("arrangement-manual-0").assertIsSelected()
            ui.onNodeWithTag("arrangement-preview").assertIsNotEnabled()
            ui.onNodeWithTag("form-gaps").assertTextContains(text("期数","回数"),substring=true)
            val count=text("期数","回数")
            textField(count).performScrollTo().performTextReplacement("2")
            val fee=text("变更费用","変更手数料")
            textField(fee).performScrollTo().performTextReplacement("100")
            for(i in 0..1)ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("arrangement-manual-total-$i"))).performScrollTo().performTextReplacement("520")
            tapTag("arrangement-manual-complete-1")
            tapTag("arrangement-period-0-toggle")
            ui.onNodeWithTag("arrangement-period-0").assert(hasAnyDescendant(hasText("¥520 + "+text("变更费 ","変更手数料 ")+"¥100 = ¥620")))
            tapTag("date-field-0","arrangement-period-0")
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
            tapTag("arrangement-preview")
            ui.waitUntil(10000){!vm.busy.value&&vm.financialArrangementReview.value?.calculation is Calculation.Ready}
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(0)
            val partial=vm.financialArrangementReview.value!!
            assertFalse(partial.target!!.complete);assertTrue(partial.bills.all{it.principalMinor==null&&it.feeMinor==null})
            ui.onNodeWithTag("finance-comparison-incomplete").performScrollTo().assertIsDisplayed()
            shot("$theme-$language-review-incomplete-inline")
            tapTag("finance-review-full-details")
            val firstDate=partial.comparison!!.proposed.minOf{it.date}
            ui.onNodeWithTag("arrangement-table-scroll-after").performScrollTo()
            ui.onNodeWithTag("arrangement-cell-after-$firstDate-0-principal").assertTextEquals(text("未知","不明"))
            ui.onNodeWithTag("arrangement-cell-after-$firstDate-0-total").assertTextEquals("¥620")
            ui.onNodeWithTag("arrangement-cell-after-$firstDate-0-remaining").assertTextEquals(text("未知","不明"))
            ui.assertRemainingFitsBeforeSwipe(firstDate)
            shot("$theme-$language-manual-partial-table")
            ui.onNodeWithTag("arrangement-table-scroll-after").performTouchInput{swipeLeft()};ui.waitForIdle()
            ui.onNodeWithTag("arrangement-cell-after-$firstDate-0-date").assertIsDisplayed()
            ui.onNodeWithTag("arrangement-cell-after-$firstDate-0-remaining").assertIsDisplayed()
            shot("$theme-$language-manual-partial-table-end")
            tapTag("finance-flow-back");tapTag("arrangement-manual-complete-0")
            // Nothing after these periods: each one has to say how much of it is principal.
            ui.onNodeWithTag("arrangement-preview").assertIsNotEnabled()
            ui.onNodeWithTag("form-gaps").assertTextContains(text("每期本金","各回の元金"),substring=true)
            if(ui.onAllNodesWithTag("arrangement-manual-principal-0").fetchSemanticsNodes().isNotEmpty())tapTag("arrangement-period-0-toggle")
            tapTag("form-gaps");ui.onNodeWithTag("arrangement-manual-principal-0").assertIsDisplayed()
            shot("$theme-$language-manual-principal-gap")
            fun period(part:String,i:Int,amount:String) {
                if(ui.onAllNodesWithTag("arrangement-manual-$part-$i").fetchSemanticsNodes().isEmpty())tapTag("arrangement-period-$i-toggle")
                ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("arrangement-manual-$part-$i"))).performScrollTo().performTextReplacement(amount)
            }
            period("principal",0,"500");period("fee",0,"20")
            // ¥1,000 moves over, so a second period of ¥450 leaves ¥50 out before anything is sent for review.
            period("principal",1,"450")
            ui.onNodeWithTag("form-gaps").assertTextContains("¥50",substring=true);ui.onNodeWithTag("arrangement-preview").assertIsNotEnabled()
            shot("$theme-$language-manual-principal-short")
            // Amount and interest settle the principal by themselves.
            period("principal",1,"");period("fee",1,"20")
            ui.onNodeWithTag("arrangement-preview").assertIsEnabled()
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true") {
                tapTag("field-"+text("其中利息费用","うち利息・手数料"),"arrangement-manual-fee-1")
                ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
                shot("$theme-$language-manual-ime")
            }
            tapTag("arrangement-period-0-toggle");tapTag("date-field-0","arrangement-period-0")
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
            tapTag("arrangement-preview")
            ui.waitUntil(10000){!vm.busy.value&&vm.financialArrangementReview.value?.calculation is Calculation.Ready}
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(0)
            val review=vm.financialArrangementReview.value!!
            assertEquals(listOf(620L,520L),review.bills.map{it.totalMinor});assertEquals(listOf(500L,500L),review.bills.map{it.principalMinor});assertEquals(140L,review.comparison!!.totalExtraFeeMinor)
            ui.onNodeWithTag("comparison-figures").performScrollTo();shot("$theme-$language-manual-review")
            // A plan already settled with the platform is saved from the same page; its time is on the form.
            tapTag("finance-flow-back")
            tapTag("date-field-0","finance-time-applied")
            ui.onAllNodesWithTag("shared-calendar").assertCountEquals(1)
            shot("$theme-$language-application-calendar")
            tapTag("calendar-done");tapTag("arrangement-preview")
            ui.waitUntil(10000){!vm.busy.value&&vm.financialArrangementReview.value?.calculation is Calculation.Ready}
            tapTag("arrangement-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.financialState.value?.arrangements?.any{it.originalPlanId==old}==true}
            val f=runBlocking{db.financialDao().graph(book).first()!!};val s=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            val change=f.arrangements.single();val target=f.plans.first{it.id==change.targetPlanId}
            assertTrue(target.complete);assertNull(target.termsJson);assertTrue(f.rules.isEmpty());assertEquals(original,f.bills.first{it.id==original.id})
            assertEquals(10000L,s.balance(s.accounts.first{it.id==bank}));assertEquals(1000L,s.balance(s.accounts.first{it.id==card}));assertTrue(s.events.isEmpty());assertEquals(0L,s.monthExpense("2026-10"))
            openFinancialPlan(ui,vm,target.id);revealPlanAction(ui,"finance-plan-history-${target.id}");tapTag("finance-plan-history-${target.id}");tapTag("finance-plan-version-open-1")
            ui.onAllNodes(hasText("¥620") and hasAnyAncestor(hasTestTag("finance-plan-version-1"))).onFirst().performScrollTo()
            shot("$theme-$language-manual-history");tapTag("sheet-close")
            assertNull(vm.error.value)
        }
    }
}

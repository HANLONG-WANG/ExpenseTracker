package com.yohaku.expensetracker

import android.view.inspector.WindowInspector
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.repository.reconciliationPool
import com.yohaku.expensetracker.ui.features.AppViewModel

/** Both short JPY examples fit at normal phone width. A clipped last digit can still pass assertIsDisplayed. */
internal fun ComposeContentTestRule.assertRemainingFitsBeforeSwipe(date:String) {
    val config=InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration
    if(config.screenWidthDp<384||config.fontScale>1f)return
    val table=onNodeWithTag("arrangement-table-scroll-after").fetchSemanticsNode().boundsInRoot
    val cell=onNodeWithTag("arrangement-cell-after-$date-0-remaining").assertIsDisplayed().getUnclippedBoundsInRoot()
    val right=with(density){cell.right.toPx()}
    org.junit.Assert.assertTrue("The full remaining amount must fit inside the table ($right vs ${table.right})",right<table.right-1f)
}

/** Exercise the visible list/detail navigation before an existing business operation. */
internal fun openFinancialPlan(ui:ComposeContentTestRule,vm:AppViewModel,id:String) {
    val f=requireNotNull(vm.financialState.value)
    val plan=f.plans.first{it.id==id}
    val destination=if(plan.origin=="POOL_MEMBER")requireNotNull(f.reconciliationPool(plan))else plan
    if(ui.onAllNodesWithTag("finance-plan-detail-${destination.id}").fetchSemanticsNodes().isNotEmpty())return
    if(destination.mode=="SINGLE"&&destination.active) {
        val bill=f.bills.first{it.planId==destination.id&&it.active}
        openStatementPeriod(ui,bill.id,bill.date.take(7))
        ui.onNodeWithTag("finance-period-plan-${destination.id}").performScrollTo().performClick()
        ui.onNodeWithTag("finance-plan-detail-${destination.id}").assertExists()
        return
    }
    ui.onNodeWithTag("finance-tab-plans").scrollIfScrollable().performClick()
    ui.waitForIdle()
    if(!destination.active){
        if(ui.onAllNodesWithTag("finance-archived-${destination.id}").fetchSemanticsNodes().isEmpty())ui.onNodeWithTag("finance-archived-open").performScrollTo().performClick()
        ui.onNodeWithTag("finance-archived-${destination.id}").performScrollTo().performClick()
    }else ui.onNodeWithTag("finance-plan-row-${destination.id}").performScrollTo().performClick()
    ui.onNodeWithTag("finance-plan-detail-${destination.id}").assertExists()
}

internal fun openFinancialPeriod(ui:ComposeContentTestRule,vm:AppViewModel,id:String) {
    if(ui.onAllNodesWithTag("finance-bill-$id").fetchSemanticsNodes().isNotEmpty())return
    val bill=requireNotNull(vm.financialState.value).bills.first{it.id==id}
    openFinancialPlan(ui,vm,bill.planId)
    ui.onNodeWithTag("finance-plan-period-$id").performScrollTo().performClick()
    ui.onNodeWithTag("finance-bill-$id").assertExists()
}

internal fun revealPlanAction(ui:ComposeContentTestRule,tag:String){
    if(ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty())
        ui.onNodeWithTag("plan-more").performScrollTo().performClick()
}

/** Fixed flow actions have no scrolling ancestor; form and short-sheet actions still scroll normally. */
internal fun SemanticsNodeInteraction.scrollIfScrollable():SemanticsNodeInteraction {
    var ancestor=fetchSemanticsNode().parent
    while(ancestor!=null) {
        if(ancestor.config.contains(androidx.compose.ui.semantics.SemanticsActions.ScrollBy))return performScrollTo()
        ancestor=ancestor.parent
    }
    return this
}

/** IME animation is outside Compose's idling clock. Finish text entry in a flow or a sheet before non-keyboard taps.
 * A flow's fixed action taps intentionally keep the IME open to exercise the real keyboard-safe action area. */
internal fun finishFinancialInputBeforeTap(ui:ComposeContentTestRule,tag:String) {
    if(tag.startsWith("field-")||ui.onAllNodes(hasTestTag("finance-flow") or hasTestTag("sheet-viewport")).fetchSemanticsNodes().isEmpty())return
    if(ui.onAllNodes(hasTestTag(tag) and hasAnyAncestor(hasTestTag("finance-flow-actions"))).fetchSemanticsNodes().isNotEmpty())return
    hideFinancialKeyboard(ui)
}

/** The keyboard follows a new focus a moment later, and reports hidden while it is still sliding away: either would move the form
 * under the next tap, and a sheet's main action between the end of its form and its dock. So after each newly focused field, wait
 * until no keyboard is shown and the flow or sheet has kept its size, and its dock, for as long as [settleKeyboard] asks. */
private var settledFields=emptyList<Int>()
internal fun hideFinancialKeyboard(ui:ComposeContentTestRule) {
    val ime=WindowInsetsCompat.Type.ime()
    fun hideIfVisible()=ui.runOnIdle {
        WindowInspector.getGlobalWindowViews().firstOrNull {
            it.hasWindowFocus() && ViewCompat.getRootWindowInsets(it)?.isVisible(ime)==true
        }?.also { ViewCompat.getWindowInsetsController(it)?.hide(ime) }!=null
    }
    // The page behind a sheet keeps its own focused field, so one field alone would not tell a new focus in the sheet.
    val fields=ui.onAllNodes(isFocused() and hasSetTextAction()).fetchSemanticsNodes().map{it.id}
    if(!hideIfVisible()&&fields==settledFields)return
    val resizing=hasTestTag("finance-flow") or hasTestTag("sheet-viewport") or hasTestTag("entry-save-dock")
    var layout=emptyList<Any>();var since=0L
    ui.waitUntil(10000) {
        val visible=hideIfVisible()
        val now=android.os.SystemClock.uptimeMillis()
        val current=ui.onAllNodes(resizing).fetchSemanticsNodes().map{it.id to it.size}
        if(visible||since==0L||current!=layout){layout=current;since=now}
        now-since>=500
    }
    settledFields=fields
}

/** Put the reviewed section at the actual flow viewport top instead of merely at its bottom edge. */
internal fun alignFinancialFlowSection(ui:ComposeContentTestRule,tag:String) {
    val node=ui.onNodeWithTag(tag)
    node.performScrollTo();ui.waitForIdle()
    val viewport=ui.onNodeWithTag("finance-flow-scroll")
    val offset=node.getUnclippedBoundsInRoot().top.value-viewport.getUnclippedBoundsInRoot().top.value-12f
    val density=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
    viewport.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy){it(0f,offset*density)}
    ui.waitForIdle()
}

internal fun openStatementPeriod(ui:ComposeContentTestRule,id:String,month:String) {
    ui.onNodeWithTag("finance-tab-statement").scrollIfScrollable().performClick()
    ui.onNodeWithTag("finance-statement-month").performScrollTo().performClick()
    ui.onNodeWithTag("statement-month-$month").performScrollTo().performClick()
    ui.onNodeWithTag("statement-bill-$id").performScrollTo().performClick()
    ui.onNodeWithTag("finance-bill-$id").assertExists()
}

/** Settings of an account sit behind the ⋯ of its page. */
internal fun ComposeContentTestRule.openAccountMenu(item:String) {
    val button=(hasContentDescription("账户设置") or hasContentDescription("口座の設定")) and hasClickAction()
    waitUntil(10000){onAllNodes(button).fetchSemanticsNodes().isNotEmpty()}
    onNode(button).scrollIfScrollable().performClick()
    waitUntil(10000){onAllNodesWithTag(item).fetchSemanticsNodes().isNotEmpty()}
    onNodeWithTag(item).performClick();waitForIdle()
}

/** Leaves an editor without keeping its draft; before the first input there is only the close button. */
internal fun discardFinancialDraft(ui:ComposeContentTestRule) {
    hideFinancialKeyboard(ui);ui.waitForIdle()
    if(ui.onAllNodesWithTag("financial-draft-menu").fetchSemanticsNodes().isEmpty()) {
        ui.onNode(hasTestTag("finance-flow-close") or hasTestTag("sheet-close")).performClick();ui.waitForIdle();return
    }
    ui.onNodeWithTag("financial-draft-menu").performClick()
    ui.onNodeWithTag("financial-draft-discard").performClick()
    ui.waitUntil(10000){ui.onAllNodesWithTag("financial-draft-discard-confirm").fetchSemanticsNodes().isNotEmpty()}
    ui.onNodeWithTag("financial-draft-discard-confirm").performClick()
    ui.waitUntil(10000){ui.onAllNodesWithTag("financial-draft-discard-confirm").fetchSemanticsNodes().isEmpty()}
}

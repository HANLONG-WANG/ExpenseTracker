package com.yohaku.expensetracker

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry

/** Presses a control wherever it sits: on the page, below a sheet's sticky header, in a docked footer or in a menu. */
internal fun ComposeTestRule.press(matcher:SemanticsMatcher) {
    waitUntil(10000){onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()}
    val node=onNode(matcher)
    if(onAllNodes(matcher and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
        node.performScrollTo();waitForIdle()
        if(onAllNodesWithTag("sheet-header").fetchSemanticsNodes().isNotEmpty()) {
            val header=onNodeWithTag("sheet-header").getUnclippedBoundsInRoot().bottom.value
            val top=node.getUnclippedBoundsInRoot().top.value
            if(top<header+8)onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){
                it(0f,-(header+8-top)*InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density)}
        }
    }
    waitForIdle();node.performClick();waitForIdle()
}
internal fun ComposeTestRule.press(tag:String)=press(hasTestTag(tag))
/** Opens a page's ⋯ menu and picks one of its items. */
internal fun ComposeTestRule.pressMenu(menu:String,item:String){press(menu);press(item)}
/** Turns a switch over. Its row also holds an info mark, which may sit where a touch at the row's centre lands. */
internal fun SemanticsNodeInteraction.flip()=performSemanticsAction(SemanticsActions.OnClick)
/** A control of the open date calendar; the page behind the sheet can hold a month switch with the same names. */
internal fun ComposeTestRule.calendarButton(label:String)=onNode(hasContentDescription(label) and hasAnyAncestor(hasTestTag("shared-calendar")))

package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.pageContentPadding
import com.yohaku.expensetracker.ui.theme.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/** Covers with a number and the page header without one; fixtures never write a ledger. */
@RunWith(AndroidJUnit4::class)
class LeadCoverTest {
    @get:Rule val ui=createComposeRule()
    /** 280dp is about the journal's content width on a 320dp screen, the narrowest supported. */
    @Test fun aLinkMovesBelowATitleItWouldSqueeze(){
        val theme=mutableStateOf("magazine");val title=mutableStateOf("")
        ui.setContent{
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,1f)){YohakuTheme(theme.value,"ja"){
                Column(Modifier.width(280.dp)){YPageHeader(title.value,onBack={},info="説明",action={YLink("資金は足りる？",{},Modifier.testTag("header-link"),arrow=true)})}
            }}
        }
        for(t in listOf("magazine","journal","objects"))for((name,below) in listOf("今日" to false,"支払カレンダー" to true)) {
            ui.runOnIdle{theme.value=t;title.value=name}
            val heading=ui.onNodeWithTag("page-title-heading").getUnclippedBoundsInRoot()
            val link=ui.onNodeWithTag("header-link").assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$t/$name stays on one line",heading.bottom-heading.top<50.dp)
            assertEquals("$t/$name",below,link.top>=heading.bottom)
            assertEquals("$t/$name link ends at the right edge",280f,link.right.value,1f)
        }
    }
    @Test fun aTitleTooLongForOneLineBreaksBetweenWords(){
        fun parts(text:String,locale:Locale)=breakBetweenWords(text,locale).split('\u200b').map{part->part.filter{it!='\u2060'}}
        assertEquals(listOf("支払","カレンダー"),parts("支払カレンダー",Locale.JAPANESE))
        assertEquals("月の",parts("月の振り返り履歴",Locale.JAPANESE).first())
        assertTrue(parts("未来资金与预算风险",Locale.CHINESE).containsAll(listOf("资金","预算","风险")))
        assertEquals("¥600\u00a0多い",parts("残高より ¥600 多い",Locale.JAPANESE).joinToString("").substringAfter(' '))
        assertEquals("12/29\u00a016:30\u00a0前",parts("变更截止 12/29 16:30 前",Locale.CHINESE).joinToString("").substringAfter(' '))
        // Slightly narrower than the title's single line, so only the first word has to leave カレンダー's line.
        val theme=mutableStateOf("magazine");val width=mutableStateOf(Dp.Unspecified)
        ui.setContent{YohakuTheme(theme.value,"ja"){
            Box(Modifier.width(width.value)){HeadingText("支払カレンダー",LocalYohaku.current.type.title,Modifier.testTag("heading"),FontWeight.Normal,1.4f,maxLines=2)}
        }}
        for(t in listOf("magazine","journal","objects")) {
            ui.runOnIdle{theme.value=t;width.value=Dp.Unspecified}
            val heading=ui.onNodeWithTag("heading").assertTextEquals("支払カレンダー")
            val oneLine=heading.getUnclippedBoundsInRoot().run{right-left}
            ui.runOnIdle{width.value=oneLine-4.dp}
            val layouts=mutableListOf<TextLayoutResult>()
            heading.performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(layouts)}
            val layout=layouts.single()
            val lines=(0 until layout.lineCount).map{i->layout.layoutInput.text.text.substring(layout.getLineStart(i),layout.getLineEnd(i)).filter{it.isLetterOrDigit()}}
            assertEquals("$t: $oneLine in one line, then ${layout.lineCount} lines",listOf("支払","カレンダー"),lines)
        }
    }
    @Test fun leadStatesUseThemeFontsAndMeasuredLineBoxes(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val kind=mutableStateOf("setup")
        ui.setContent{YohakuTheme(theme.value,language.value){
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(pageContentPadding()).verticalScroll(rememberScrollState())){
                when(kind.value){
                    "page"->YPageHeader(word("未来资金与预算风险","今後の資金と予算リスク"),onBack={})
                    "text"->YLead(word("本月剩余","今月の残り"),word("未设置 / 待补齐","未設定・未補足"),amountIsText=true)
                    else->YLead(word("账户余额","口座残高"),"¥10,000",status=if(kind.value=="status")word("已付，欠款未减：¥300","支払済み・残債未反映：¥300")else "",info=word("只含截至今日已确认的流水。","本日までの確定記録のみ。"))
                }
            }
        }}
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/lead$suffix").also{it.mkdirs()}
        val rows=mutableListOf<String>()
        for((t,l) in testLooks(this@LeadCoverTest))for(k in listOf("balance","status","text","page")){
            ui.runOnIdle{theme.value=t;language.value=l;kind.value=k}
            ui.waitForIdle()
            ui.onNodeWithTag(if(k=="page")"page-title-heading"else"lead-title").assertBalancedHeading()
            if(k=="balance"||k=="status")ui.onNodeWithTag("lead-amount").assertTextEquals("¥10,000")
            if(k=="text")ui.onNodeWithTag("lead-amount").assertTextEquals(if(l=="zh")"未设置 / 待补齐" else "未設定・未補足")
            ui.onAllNodesWithTag("lead-status").assertCountEquals(if(k=="status")1 else 0)
            val density=i.targetContext.resources.displayMetrics.density
            val tags=if(k=="page")listOf("page-title","page-title-heading")else listOf("lead-cover","lead-title","lead-amount")
            for(tag in tags){
                val r=ui.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
                rows+="$t,$l,$k,$tag,${r.width/density},${r.height/density}"
            }
            Thread.sleep(100)
            val screenshot=i.uiAutomation.takeScreenshot()
            File(folder,"$t-$l-$k.png").outputStream().use{screenshot.compress(Bitmap.CompressFormat.PNG,100,it)};screenshot.recycle()
        }
        if (visualEnabled()) File(folder,"dimensions.csv").writeText(rows.joinToString("\n"))
    }
}

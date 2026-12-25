package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Segments and tabs with the longest Japanese labels, at the page and panel widths of 384dp and 320dp screens. */
@RunWith(AndroidJUnit4::class)
class WholeChoicesTest {
    @get:Rule val ui=createComposeRule()

    @Test fun labelsStayWholeAndMoveToTheNextLineTogether() {
        var look by mutableStateOf("magazine" to "ja")
        var width by mutableStateOf(337);var scale by mutableStateOf(1f)
        ui.setContent {
            val (theme,language)=look
            YohakuTheme(theme,language) {CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {
                Column(Modifier.wrapContentHeight(Alignment.Top,unbounded=true).background(LocalYohaku.current.bg).width(width.dp).testTag("choices"),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    YSegments(listOf(30 to word("30 天","30 日"),60 to word("60 天","60 日"),90 to word("90 天","90 日"),0 to word("自选","指定")),0,{},tag="range")
                    YSegments(listOf(false to word("还没包含","まだ含まない"),true to word("已包含变更费","変更手数料を含む")),true,{},tag="fee")
                    YSegments(listOf(word("按账单推算","請求から計算"),word("按平台明细","返済先の明細"),word("只记扣款","引落のみ")).withIndex().map{it.index to it.value},0,{},tag="basis")
                    YTabs(listOf("timeline" to word("付款时间线","支払予定"),"income" to word("预计收入","収入予定"),"held" to word("预留与在途","確保・送金中")),"timeline","tabs"){}
                    ReceiptInboxTabs("UNSORTED",128){}
                    FinancialTaskTabs("plans"){}
                }
            }}
        }
        val option=SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        for(next in testLooks(this))for((w,s) in listOf(337 to 1f,280 to 1.3f,213 to 1.3f)) {
            ui.runOnIdle{look=next;width=w;scale=s}
            val at="$next ${w}dp ×$s"
            val texts=ui.onAllNodes(hasAnyAncestor(option) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),useUnmergedTree=true)
            assertEquals(at,19,texts.fetchSemanticsNodes().size)
            texts.fetchSemanticsNodes().forEach{node->
                val layouts=mutableListOf<TextLayoutResult>();ui.runOnUiThread{node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts)}
                assertEquals("$at ${layouts.single().layoutInput.text}",1,layouts.single().lineCount)
            }
            val right=ui.onNodeWithTag("choices").getUnclippedBoundsInRoot().right
            val range=(0..3).map{ui.onNodeWithTag("range-$it").getUnclippedBoundsInRoot()}
            assertTrue("$at stays inside",range.all{it.right<=right+1.dp})
            if(s==1f)assertEquals("$at one line",1,range.map{it.top}.distinct().size)
            else if(range.map{it.top}.distinct().size>1)assertTrue("$at touch height",range.all{it.bottom-it.top>=47.5.dp})
            if(visualEnabled()) {
                val context=InstrumentationRegistry.getInstrumentation().targetContext
                val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix").orEmpty()
                val file=File(context.filesDir,"verification/choices$suffix/${next.first}-${next.second}-$w.png").apply{parentFile!!.mkdirs()}
                file.outputStream().use{ui.onNodeWithTag("choices").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
            }
        }
    }
}

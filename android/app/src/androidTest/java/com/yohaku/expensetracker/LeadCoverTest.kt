package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.pageContentPadding
import com.yohaku.expensetracker.ui.theme.*
import org.junit.*
import org.junit.runner.RunWith
import java.io.File

/** Covers with a number and the page header without one; fixtures never write a ledger. */
@RunWith(AndroidJUnit4::class)
class LeadCoverTest {
    @get:Rule val ui=createComposeRule()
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

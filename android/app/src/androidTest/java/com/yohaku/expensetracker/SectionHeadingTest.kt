package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class SectionHeadingTest{
    @get:Rule val ui=createComposeRule()
    @Test fun headingsKeepEachThemesMarkAndCollapsedMargins(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val link=mutableStateOf(false);val gap=mutableIntStateOf(15);var clicked=0
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/section-headings$suffix").also{it.mkdirs()}
        val csv=File(folder,"positions.csv").also{it.writeText("theme,language,link,pageGap,beforeGap,height,afterGap\n")}
        ui.setContent{YohakuTheme(theme.value,language.value){
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=25.dp),verticalArrangement=Arrangement.spacedBy(gap.intValue.dp)){
                Box(Modifier.fillMaxWidth().height(20.dp).testTag("before-section"))
                ThemeSection(word("持有的资金","持っている資金"),word("全部流水","すべて"),if(link.value){{clicked++}}else null,pageGap=gap.intValue)
                Box(Modifier.fillMaxWidth().height(20.dp).testTag("after-section"))
            }
        }}
        for((t,l) in testLooks(this@SectionHeadingTest))for(action in listOf(false,true))for(pageGap in listOf(15,18)){
            ui.runOnIdle{theme.value=t;language.value=l;link.value=action;gap.intValue=pageGap}
            val before=ui.onNodeWithTag("before-section").getUnclippedBoundsInRoot()
            val heading=ui.onNodeWithTag("section-heading").getUnclippedBoundsInRoot()
            val after=ui.onNodeWithTag("after-section").getUnclippedBoundsInRoot()
            val top=(heading.top-before.bottom).value;val height=(heading.bottom-heading.top).value;val bottom=(after.top-heading.bottom).value
            assertEquals("Top margin $t/$l",if(t=="magazine")23f else 20f,top,1f)
            assertEquals("Bottom margin $t/$l",12f,bottom,1f)
            // Each theme opens a block with its own mark and none of the others'.
            for((mark,owner) in listOf("section-stroke" to "magazine","section-star" to "journal","section-tab" to "objects"))
                ui.onAllNodesWithTag(mark,useUnmergedTree=true).assertCountEquals(if(owner==t)1 else 0)
            csv.appendText("$t,$l,$action,$pageGap,$top,$height,$bottom\n")
            if(action){val old=clicked;ui.onNodeWithTag("section-link").performClick();ui.runOnIdle{assertEquals(old+1,clicked)}}
            if(pageGap==15)i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$action.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
        }
    }
}

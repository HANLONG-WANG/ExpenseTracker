package com.yohaku.expensetracker

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.YohakuTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Review actions at the widths left inside the journal page: 283dp on a 390dp screen, 213dp on a 320dp one. */
@RunWith(AndroidJUnit4::class)
class ActionRowLayoutTest {
    @get:Rule val ui=createComposeRule()

    @Test fun primaryKeepsOneLineAndMenuStaysPut() {
        var look by mutableStateOf("magazine" to "zh")
        ui.setContent {
            val (theme,language)=look
            YohakuTheme(theme,language) {
                val zh=language=="zh"
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(20.dp)) {
                    YButton(if(zh)"关联" else "関連付け",{},Modifier.testTag("single"),primary=true,compact=true)
                    for(width in listOf(283,213)) {
                        @Composable fun Case(name:String,primary:String,amount:String?,link:String)=Box(Modifier.width(width.dp).testTag("row-$width-$name")) {
                            YActionRow({YMenuButton("menu",emptyList(),Modifier.testTag("menu-$width-$name"))}) {
                                YButton(primary,{},Modifier.testTag("primary-$width-$name"),primary=true,compact=true)
                                amount?.let{YButton(it,{},Modifier.testTag("amount-$width-$name"),compact=true)}
                                YLink(link,{},Modifier.testTag("link-$width-$name"))
                            }
                        }
                        Case("choose",if(zh)"先选一笔" else "先に記録を選択",null,if(zh)"不是这笔，补记" else "この記録ではない・追加記録")
                        Case("differs",if(zh)"关联，保留差额" else "関連付け・差額を保持",
                            if(zh)"关联并改成 ¥123,456" else "関連付けて ¥123,456 に変更",if(zh)"都不是，补记" else "どれも違う・追加記録")
                    }
                }
            }
        }
        for(next in testLooks(this)) {
            ui.runOnIdle{look=next}
            fun bounds(tag:String)=ui.onNodeWithTag(tag).fetchSemanticsNode().let{it.positionInRoot.y to it.size}
            fun right(tag:String)=ui.onNodeWithTag(tag).fetchSemanticsNode().let{it.positionInRoot.x+it.size.width}
            val single=bounds("single").second.height
            for(width in listOf(283,213))for(name in listOf("choose","differs")) {
                val at="$next $width $name"
                val (top,size)=bounds("primary-$width-$name")
                val (menuTop,menu)=bounds("menu-$width-$name")
                assertEquals("$at primary height",single,size.height)
                assertEquals("$at menu right edge",right("row-$width-$name"),right("menu-$width-$name"),1f)
                assertEquals("$at menu on the primary's line",top+size.height/2f,menuTop+menu.height/2f,2f)
                if(name=="differs")assertEquals("$at amount height",single,bounds("amount-$width-$name").second.height)
            }
        }
    }
}

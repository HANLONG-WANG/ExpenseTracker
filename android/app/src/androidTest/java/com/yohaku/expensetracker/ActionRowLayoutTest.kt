package com.yohaku.expensetracker

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.YohakuTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/** Review actions at the widths left inside the journal page: 283dp on a 390dp screen, 213dp on a 320dp one. */
@RunWith(AndroidJUnit4::class)
class ActionRowLayoutTest {
    @get:Rule val ui=createComposeRule()

    /** The lines the label inside [button] is drawn in, without the invisible break marks. */
    private fun lines(button:String):List<String> {
        val layouts=mutableListOf<TextLayoutResult>()
        ui.onNode(hasAnyAncestor(hasTestTag(button)) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),useUnmergedTree=true).performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(layouts)}
        val shown=layouts.single()
        return (0 until shown.lineCount).map{shown.layoutInput.text.text.substring(shown.getLineStart(it),shown.getLineEnd(it)).filter{ch->ch!='\u200b'&&ch!='\u2060'}.replace('\u00a0',' ')}
    }

    /** At the normal font size every button is one line. Enlarged, a button may wrap only when it already has a line to itself: sharing one never squeezes it. */
    @Test fun buttonsAreNeverSqueezedAndMenuStaysPut() {
        var look by mutableStateOf("magazine" to "zh");var scale by mutableStateOf(1f)
        ui.setContent {
            val (theme,language)=look
            YohakuTheme(theme,language) {CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {
                val zh=language=="zh"
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(20.dp)) {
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
            }}
        }
        for(next in testLooks(this))for(font in listOf(1f,1.3f)) {
            ui.runOnIdle{look=next;scale=font}
            for(width in listOf(283,213))for(name in listOf("choose","differs")) {
                val at="$next ×$font $width $name"
                fun bounds(part:String)=ui.onNodeWithTag("$part-$width-$name").getUnclippedBoundsInRoot()
                val primary=bounds("primary");val menu=bounds("menu")
                assertEquals("$at menu right edge",bounds("row").right.value,menu.right.value,1f)
                assertEquals("$at menu on the primary's line",(primary.top+primary.bottom).value/2,(menu.top+menu.bottom).value/2,1f)
                val buttons=if(name=="differs")listOf("primary","amount")else listOf("primary")
                for(button in buttons) {
                    val shown=lines("$button-$width-$name")
                    if(font==1f)assertEquals("$at $button $shown",1,shown.size)
                    else if(shown.size>1) {
                        assertTrue("$at $button breaks between words $shown",shown.size==2&&shown.all{it.trim().length>1})
                        val own=bounds(button)
                        for(other in buttons+"link"-button)bounds(other).let{assertTrue("$at $button shares its line with $other",it.top>=own.bottom||it.bottom<=own.top)}
                    }
                }
            }
        }
    }

    /** Closing marks never open a line, and the break prefers the end of a clause. */
    @Test fun aWrappedLabelBreaksAfterPunctuation() {
        val label="→ 引き落とされましたか？確認する"
        val joined=breakBetweenWords("「支払」、確認（済）？",Locale.JAPANESE)
        for(mark in "」、）？")assertEquals("$mark in $joined",'\u2060',joined[joined.indexOf(mark)-1])
        assertNull(breakAfterClauses("核对这次扣款"))
        var theme by mutableStateOf("magazine");var width by mutableStateOf(Dp.Unspecified)
        ui.setContent{YohakuTheme(theme,"ja"){Box(Modifier.width(width)){YButton(label,{},Modifier.testTag("button"),inline=true)}}}
        for(next in listOf("magazine","journal","objects")) {
            ui.runOnIdle{theme=next;width=Dp.Unspecified}
            assertEquals(next,listOf(label),lines("button"))
            val natural=ui.onNodeWithTag("button").assertTextEquals(label).getUnclippedBoundsInRoot().run{right-left}
            ui.runOnIdle{width=natural-4.dp}
            assertEquals("$next a little narrower than $natural",listOf("→ 引き落とされましたか？","確認する"),lines("button"))
            if(visualEnabled()) {
                val file=java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir,"verification/button-break/$next.png").apply{parentFile!!.mkdirs()}
                file.outputStream().use{ui.onNodeWithTag("button").captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
            }
            // Too narrow for the first clause: breaks inside it, and ？ still never opens a line.
            for(share in listOf(.75f,.6f,.45f)) {
                ui.runOnIdle{width=natural*share}
                val narrow=lines("button")
                assertEquals("$next $share $narrow",label,narrow.joinToString(""))
                assertTrue("$next $share $narrow",narrow.size>1&&narrow.none{it.first()=='？'})
            }
        }
    }
}

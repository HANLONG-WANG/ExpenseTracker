package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

/** Return action of the page being shown; null on the four main tabs. */
val LocalPageBack=compositionLocalOf<(()->Unit)?>{null}

/**
 * The page's name as its only heading. Each page calls it once, first. A detail view inside a page passes its own [onBack].
 * [action] is one short link or icon button. A link that would squeeze the title out of its line goes below it, at the right.
 */
@Composable fun YPageHeader(title:String,modifier:Modifier=Modifier,onBack:(()->Unit)?=LocalPageBack.current,info:String?=null,titleModifier:Modifier=Modifier,action:(@Composable ()->Unit)?=null) {
    val t=LocalYohaku.current
    val spacing=if(t.id=="magazine")4.dp else 10.dp
    val journal=t.id=="journal"
    Column(modifier.fillMaxWidth().testTag("page-title").padding(bottom=3.dp)) {
        // The journal's pencil line is short and belongs right under the title, so a link moved below shares its band.
        TitleWithAction(Modifier.fillMaxWidth(),spacing,0.dp,action,staysBeside=48.dp,under={if(journal)HeaderMark(false)}) {
            Row(Modifier.heightIn(min=52.dp).padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(spacing)) {
                onBack?.let{YBackButton(it,Modifier.testTag("page-back"))}
                Row(Modifier.weight(1f,fill=false).then(titleModifier),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    // A strip of washi tape marks the journal's title, like a highlighted diary heading.
                    val tape=if(journal)Modifier.drawBehind{
                        withTransform({rotate(-1.2f,Offset.Zero)}){drawRect(Color(0x8fcdd8c8),Offset(-6.dp.toPx(),size.height*.58f),Size(size.width+14.dp.toPx(),size.height*.3f))}
                    } else Modifier
                    HeadingText(title,t.type.title,Modifier.weight(1f,fill=false).then(tape).testTag("page-title-heading"),
                        weight=if(t.id=="objects")FontWeight.Medium else FontWeight.Normal,lineHeightMultiplier=1.4f,letterSpacing=if(t.id=="magazine")-.6f else if(t.id=="objects")-.4f else 0f,maxLines=2)
                    info?.let{YInfo(title,it)}
                }
            }
        }
        if(!journal)HeaderMark(leaf=action==null)
    }
}

/** Masthead rule, pencil double line, and a wooden shelf with something on it. */
@Composable private fun HeaderMark(leaf:Boolean) {
    val t=LocalYohaku.current
    when(t.id) {
        "journal"->Canvas(Modifier.padding(top=3.dp).size(95.dp,7.dp).rotate(-1.5f)) {
            drawLine(t.accent,Offset.Zero,Offset(size.width,0f),2.dp.toPx())
            drawLine(t.accent.copy(alpha=.19f),Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
        }
        "objects"->Box(Modifier.fillMaxWidth().height(if(leaf)19.dp else 8.dp)) {
            if(leaf)YIcon("leaf",Modifier.align(Alignment.TopEnd).padding(end=18.dp).size(16.dp).rotate(-8f),Color(0xffa3ad84))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp).drawBehind{
                drawRoundRect(Color(0x26a47544),Offset(0f,2.dp.toPx()),size,CornerRadius(3.dp.toPx()))
                drawRoundRect(Color(0xffdfc4a0),Offset.Zero,size,CornerRadius(3.dp.toPx()))
            })
        }
        else->Canvas(Modifier.padding(top=2.dp).fillMaxWidth().height(4.dp)) {
            drawRect(t.ink,Offset.Zero,Size(44.dp.toPx(),4.dp.toPx()))
            drawLine(t.ink,Offset(0f,.5.dp.toPx()),Offset(size.width,.5.dp.toPx()),1.dp.toPx())
        }
    }
}

/** Return control shared by page headers and the compact account bars. */
@Composable fun YBackButton(onBack:()->Unit,modifier:Modifier=Modifier) {
    val t=LocalYohaku.current
    val label=word("返回","戻る")
    Box(modifier.size(40.dp).semantics{contentDescription=label}.clickable(role=Role.Button,onClick=onBack),contentAlignment=if(t.id=="magazine")Alignment.CenterStart else Alignment.Center) {
        when(t.id) {
            "journal"->Box(Modifier.size(33.dp,30.dp).rotate(-3f).clip(paperTab).background(Color(0xffe0e4d5)),contentAlignment=Alignment.Center){YIcon("back",Modifier.size(19.dp),t.accent)}
            "objects"->Box(Modifier.size(34.dp).drawBehind{drawRoundRect(Color(0x30bc9d74),Offset(0f,3.dp.toPx()),size,CornerRadius(12.dp.toPx()))}.background(Color(0xffecd9bb),RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){YIcon("back",Modifier.size(18.dp),Color(0xff8a6540))}
            else->YIcon("back",Modifier.size(24.dp),t.ink,stroke=1.2f)
        }
    }
}

/** Wordless end mark for lists long enough to need a "that was all". */
@Composable internal fun YPageEnd() {
    val t=LocalYohaku.current
    Box(Modifier.fillMaxWidth().padding(top=10.dp).height(24.dp).testTag("page-end").clearAndSetSemantics{},contentAlignment=if(t.id=="journal")Alignment.CenterEnd else Alignment.Center) {
        when(t.id) {
            "journal"->YText("✳",16,Modifier.rotate(-8f).padding(end=5.dp),color=t.warm,lineHeightMultiplier=1.3f)
            "objects"->YIcon("leaf",Modifier.size(16.dp),t.muted)
            else->Box(Modifier.size(37.dp,2.dp).background(t.ink))
        }
    }
}

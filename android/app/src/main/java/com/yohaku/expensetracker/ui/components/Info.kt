package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.yohaku.expensetracker.ui.theme.*

/** Stitched/pencilled edge shared by the paper themes. */
internal fun Density.paperDash()=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))

/**
 * Optional explanation behind a tap: two sentences at most.
 * Never put a dangerous consequence, an error, an amount's status or a required input here; those stay on the page.
 * The pointer target reaches 13dp past the mark on every side. In a row that is tappable as a whole, put it at the end,
 * at least 14dp from the arrow or switch: right after the label it can land mid-row and swallow the row's own tap.
 */
@Composable fun YInfo(topic:String,text:String,modifier:Modifier=Modifier,secondary:Boolean=false) {
    var open by remember{mutableStateOf(false)}
    val label=word("${topic}说明","${topic}の説明")
    // Compose widens the pointer target to 48dp; the layout keeps the size of a text line.
    Box(modifier.size(22.dp).testTag("info-$topic").semantics{contentDescription=label}.clickable(role=Role.Button){open=true},contentAlignment=Alignment.Center) {
        InfoMark(secondary)
        if(open) {
            val density=LocalDensity.current
            val position=remember(density){with(density){InfoPosition(2.dp.roundToPx(),8.dp.roundToPx())}}
            // Focusable: outside taps, a second tap on the mark and Back all close it, inside sheets as well.
            Popup(position,{open=false},PopupProperties(focusable=true)){InfoNote(label,text)}
        }
    }
}

private class InfoPosition(private val gap:Int,private val margin:Int):PopupPositionProvider {
    override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize):IntOffset {
        val x=(anchorBounds.center.x-popupContentSize.width/2).coerceIn(margin,(windowSize.width-popupContentSize.width-margin).coerceAtLeast(margin))
        val below=anchorBounds.bottom+gap
        val y=if(below+popupContentSize.height+margin<=windowSize.height)below else (anchorBounds.top-gap-popupContentSize.height).coerceAtLeast(margin)
        return IntOffset(x,y)
    }
}

/** Editorial italic i in a hairline ring; a question circled by hand; a coat button. */
@Composable internal fun InfoMark(secondary:Boolean) {
    val t=LocalYohaku.current
    when(t.id) {
        "journal"->Box(Modifier.size(18.dp).rotate(4f).drawBehind{
            val w=size.width;val h=size.height
            val ring=Path().apply{moveTo(w*.62f,h*.06f);cubicTo(w*.2f,-h*.06f,-w*.08f,h*.34f,w*.06f,h*.66f);cubicTo(w*.22f,h*1.08f,w*.86f,h*1.06f,w*.96f,h*.56f);cubicTo(w*1.02f,h*.24f,w*.78f,h*.02f,w*.44f,h*.1f)}
            drawPath(ring,t.warm,style=Stroke(1.2.dp.toPx(),cap=StrokeCap.Round))
        },contentAlignment=Alignment.Center){YIcon("question",Modifier.size(18.dp),t.warm,stroke=1.9f)}
        "objects"->if(secondary)Box(Modifier.size(15.dp).border(1.dp,t.accent,CircleShape),contentAlignment=Alignment.Center){
            YIcon("info-round",Modifier.size(15.dp),t.accent,stroke=2.4f)
        }else Box(Modifier.size(17.dp).drawBehind{
            drawCircle(Color(0x40906344),center=center.copy(y=center.y+1.5.dp.toPx()))
            drawCircle(t.primaryFill);drawCircle(Color(0xffd9a27c),radius=size.minDimension/2-2.5.dp.toPx(),style=Stroke(1.dp.toPx()))
        },contentAlignment=Alignment.Center){YIcon("info-round",Modifier.size(17.dp),Color(0xfffff6e3),stroke=2.5f)}
        else->Box(Modifier.size(16.dp).border(1.dp,t.accent,CircleShape),contentAlignment=Alignment.Center){YIcon("info-italic",Modifier.size(16.dp),t.accent,stroke=2f)}
    }
}

/** A footnote column, a taped sticky note, a luggage tag. The outer padding leaves room for tape, tilt and shadow inside the popup window. */
@Composable private fun InfoNote(label:String,text:String) {
    val t=LocalYohaku.current
    val paper=Modifier.widthIn(max=280.dp).semantics{paneTitle=label}.testTag("info-note")
    when(t.id) {
        "journal"->Box(Modifier.padding(10.dp).rotate(-1f)) {
            Box(Modifier.matchParentSize().offset(2.dp,3.dp).background(Color(0x30927850)))
            Box(paper.background(Color(0xfffbefb9)).drawBehind{
                drawRect(Color(0xffcdb978),topLeft=Offset(.5.dp.toPx(),.5.dp.toPx()),size=androidx.compose.ui.geometry.Size(size.width-1.dp.toPx(),size.height-1.dp.toPx()),style=Stroke(1.dp.toPx(),pathEffect=paperDash()))
            }.padding(start=15.dp,end=15.dp,top=16.dp,bottom=13.dp)){YText(text,14,lineHeightMultiplier=1.6f)}
            Box(Modifier.align(Alignment.TopCenter).offset(y=(-6).dp).size(54.dp,13.dp).rotate(-3f).background(Color(0xa8c6c3a5)))
        }
        "objects"->Box(Modifier.padding(8.dp)) {
            val shape=RoundedCornerShape(14.dp)
            Box(Modifier.matchParentSize().offset(y=3.dp).background(Color(0x38b48e60),shape))
            Row(paper.background(Color(0xfffff7e5),shape).border(1.dp,Color(0xffdec39c),shape).padding(start=11.dp,end=16.dp,top=12.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)) {
                // The string hole of the tag.
                Box(Modifier.size(12.dp).background(Color(0xffd9b98c),CircleShape).padding(3.dp).background(t.bg,CircleShape))
                YText(text,12,Modifier.weight(1f,fill=false),lineHeightMultiplier=1.65f)
            }
        }
        else->Box(Modifier.padding(4.dp)){Box(paper.background(t.ink).drawBehind{drawLine(t.warm,Offset(0f,1.dp.toPx()),Offset(size.width,1.dp.toPx()),2.dp.toPx())}.padding(horizontal=15.dp,vertical=13.dp)){YText(text,12,color=t.surface,lineHeightMultiplier=1.7f)}}
    }
}

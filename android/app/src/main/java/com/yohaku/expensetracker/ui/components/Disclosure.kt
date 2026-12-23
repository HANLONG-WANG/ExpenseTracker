package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

/** The theme's open/closed mark, shared by selects and disclosures; the row itself announces the state. */
@Composable internal fun OpenMark(open:Boolean) {
    val t=LocalYohaku.current
    val silent=Modifier.clearAndSetSemantics{}
    if(t.id=="objects")Box(silent.size(20.dp).background(Color(0xffdfc4a0),RoundedCornerShape(7.dp)),contentAlignment=Alignment.Center){YText(if(open)"▴" else "▾",14,color=Color(0xff8f683f),lineHeightMultiplier=20f/14,cssLineBox=true)}
    else YText(if(t.id=="journal")if(open)"↑" else "↓" else if(open)"⌃" else "⌄",if(t.id=="journal")18 else 13,silent,color=if(t.id=="journal")t.warm else t.ink,lineHeightMultiplier=if(t.id=="journal")26f/18 else 19f/13,cssLineBox=true)
}

/**
 * One row that folds secondary content away. [summary] says what is inside while it is closed (values already filled in, active filters, counts),
 * so nothing that matters disappears. The caller owns [open].
 */
@Composable fun YDisclosure(title:String,open:Boolean,onToggle:()->Unit,modifier:Modifier=Modifier,summary:String="",info:String?=null,toggleTag:String="disclosure-$title",content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(14.dp)
    val state=if(open)word("已展开","展開中") else word("已收起","折りたたみ")
    val frame=when(t.id) {
        // An index card whose corner is folded down until it is opened.
        "journal"->Modifier.background(t.surface).drawBehind{
            val fold=if(open)0f else 15.dp.toPx();val half=.5.dp.toPx()
            val edge=Path().apply{moveTo(half,half);lineTo(size.width-fold-half,half);lineTo(size.width-half,fold+half);lineTo(size.width-half,size.height-half);lineTo(half,size.height-half);close()}
            if(!open){
                drawPath(Path().apply{moveTo(size.width-fold,0f);lineTo(size.width,0f);lineTo(size.width,fold);close()},t.bg)
                drawPath(Path().apply{moveTo(size.width-fold,0f);lineTo(size.width-fold,fold);lineTo(size.width,fold);close()},Color(0xffe3dcc2))
            }
            drawPath(edge,Color(0xffc8beaa),style=Stroke(1.dp.toPx(),pathEffect=paperDash()))
        }.padding(start=14.dp,end=if(open)14.dp else 20.dp)
        // A drawer: the front keeps its pull, the opened tray is a step darker.
        "objects"->Modifier.drawBehind{drawRoundRect(Color(0xffd9c8a9),Offset(0f,3.dp.toPx()),size,CornerRadius(14.dp.toPx()))}.background(if(open)Color(0xfff3e9d6) else Color(0xfff7eddb),shape).border(1.dp,Color(0xffe3d0b0),shape)
        else->Modifier.drawBehind{
            drawLine(t.line,Offset(0f,.5.dp.toPx()),Offset(size.width,.5.dp.toPx()),1.dp.toPx())
            if(open)drawLine(t.ink,Offset(0f,1.dp.toPx()),Offset(44.dp.toPx(),1.dp.toPx()),2.dp.toPx())
            drawLine(t.line,Offset(0f,size.height-.5.dp.toPx()),Offset(size.width,size.height-.5.dp.toPx()),1.dp.toPx())
        }
    }
    Column(modifier.fillMaxWidth().then(frame)) {
        Row(Modifier.fillMaxWidth().testTag(toggleTag).semantics{stateDescription=state}.clickable(role=Role.Button,onClick=onToggle).heightIn(min=48.dp).padding(horizontal=if(objects)14.dp else 0.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            if(objects)Box(Modifier.size(9.dp).drawBehind{drawCircle(Color(0x33906344),center=center.copy(y=center.y+1.5.dp.toPx()));drawCircle(Color(0xffb98a60))})
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    YText(title,t.type.body,Modifier.weight(1f,fill=false),color=t.accent,weight=if(objects)FontWeight.Medium else FontWeight.Normal,lineHeightMultiplier=1.45f)
                    info?.let{YInfo(title,it)}
                }
                if(!open&&summary.isNotEmpty())YText(summary,t.type.label,Modifier.testTag("$toggleTag-summary"),color=t.muted,lineHeightMultiplier=1.45f,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            OpenMark(open)
        }
        if(open)Column(Modifier.fillMaxWidth().padding(start=if(objects)14.dp else 0.dp,end=if(objects)14.dp else 0.dp,top=4.dp,bottom=if(journal)16.dp else 17.dp),verticalArrangement=Arrangement.spacedBy(16.dp),content=content)
    }
}

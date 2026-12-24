package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.LocalYohaku
import com.yohaku.expensetracker.ui.theme.word

/**
 * An empty page: illustration, one sentence, and the button that creates the first item.
 * [inline] is for an empty section among other content: one quiet line, no illustration.
 */
@Composable fun YEmpty(message:String,onAction:(()->Unit)?=null,action:String="",inline:Boolean=false,actionTag:String="empty-action") {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    if(inline) {
        val frame=when(t.id) {
            "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=paperDash())}.padding(horizontal=2.dp)
            "objects"->Modifier.background(Color(0xfff3e9d6),RoundedCornerShape(12.dp)).padding(horizontal=13.dp)
            else->Modifier.drawBehind{drawLine(t.line,Offset(0f,.5.dp.toPx()),Offset(size.width,.5.dp.toPx()),1.dp.toPx())}
        }
        Row(Modifier.fillMaxWidth().testTag("theme-empty-inline").then(frame).heightIn(min=44.dp).padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            YText(message,t.type.body,Modifier.weight(1f),color=t.muted,lineHeightMultiplier=1.5f)
            if(onAction!=null)YLink(action,onAction,Modifier.testTag(actionTag))
        }
        return
    }
    val shape=RoundedCornerShape(25.dp)
    Box(Modifier.fillMaxWidth().testTag("theme-empty")){
        if(objects)Box(Modifier.matchParentSize().offset(y=4.dp).background(Color(0x19c6ab80),shape))
        val frame=when(t.id){
            "journal"->Modifier.rotate(-.5f).background(t.surface).drawBehind{
                val stroke=1.dp.toPx()
                drawRect(t.line,topLeft=Offset(stroke/2,stroke/2),size=androidx.compose.ui.geometry.Size(size.width-stroke,size.height-stroke),style=Stroke(stroke,pathEffect=paperDash()))
            }
            "objects"->Modifier.background(Color(0xffeee5d3),shape)
            else->Modifier.drawBehind{
                val half=.5.dp.toPx()
                drawLine(t.line,Offset(0f,half),Offset(size.width,half),1.dp.toPx())
                drawLine(t.line,Offset(0f,size.height-half),Offset(size.width,size.height-half),1.dp.toPx())
            }
        }
        Column(Modifier.fillMaxWidth().then(frame).padding(horizontal=20.dp,vertical=if(t.id=="magazine")26.dp else 24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
            AnalysisArtwork(Modifier.size(if(objects)125.dp else 100.dp,if(objects)90.dp else if(journal)80.dp else 96.dp))
            YText(message,if(journal)17 else 15,color=t.ink,lineHeightMultiplier=1.7f,textAlign=TextAlign.Center)
            if(onAction!=null)YButton(action,onAction,Modifier.testTag(actionTag),primary=true)
        }
    }
}

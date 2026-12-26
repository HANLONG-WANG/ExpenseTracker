package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

enum class NoticeTone { SUCCESS, ATTENTION }

/** Final .toast styles; lifetime and actual success are owned by the caller. */
@Composable fun YToast(message:String,modifier:Modifier=Modifier,tone:NoticeTone=NoticeTone.SUCCESS,onUndo:(()->Unit)?=null){
    val attention=tone==NoticeTone.ATTENTION
    val mark=if(attention)"!" else "✓"
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=when(t.id){
        "journal"->RoundedCornerShape(2.dp,5.dp,1.dp,4.dp)
        "objects"->RoundedCornerShape(12.dp,12.dp,17.dp,12.dp)
        else->RoundedCornerShape(0.dp)
    }
    val background=if(journal)Color(0xfffff8e4) else if(objects)Color(0xfffff7e5) else t.ink
    val color=if(journal)t.accent else if(objects)Color(0xff80552f) else t.surface
    Box(modifier.then(if(journal)Modifier.rotate(-1f) else Modifier).testTag("theme-toast").semantics(mergeDescendants=onUndo==null){liveRegion=LiveRegionMode.Polite}){
        if(journal||objects)Box(Modifier.matchParentSize().offset(x=if(journal)3.dp else 0.dp,y=4.dp).background(if(journal)Color(0x20927850) else Color(0x25b48e60),shape))
        val edge=when(t.id){
            "journal"->Modifier.drawBehind{
                val outline=shape.createOutline(size,layoutDirection,this)
                val path=androidx.compose.ui.graphics.Path().apply{addRoundRect((outline as androidx.compose.ui.graphics.Outline.Rounded).roundRect)}
                drawPath(path,t.accent,style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))))
            }
            "objects"->Modifier.border(1.dp,Color(0xffdec39c),shape)
            else->Modifier.drawBehind{drawRect(if(attention)t.warm else Color(0xffbac9ac),Offset.Zero,Size(3.dp.toPx(),size.height))}
        }
        Row(Modifier.background(background,shape).then(edge).padding(start=if(journal||objects)21.dp else 23.dp,end=if(journal||objects)21.dp else 20.dp,top=if(journal||objects)14.dp else 13.dp,bottom=if(journal||objects)14.dp else 13.dp),verticalAlignment=Alignment.CenterVertically){
            if(objects)Box(Modifier.size(20.dp).background(if(attention)Color(0xffefd3ad) else Color(0xffdde5cb),RoundedCornerShape(7.dp)),contentAlignment=Alignment.Center){YText(mark,13,color=if(attention)t.warm else Color(0xff536643),lineHeightMultiplier=1f)}
            else YText(if(journal)"$mark " else mark,if(journal)17 else 13,color=if(journal)t.warm else color,lineHeightMultiplier=if(journal)25f/17 else 1.5f)
            if(!journal)Spacer(Modifier.width(9.dp))
            YText(message,if(journal)14 else 12,Modifier.weight(1f,fill=false),color=color,lineHeightMultiplier=1.45f)
            onUndo?.let{undo->YText(word("撤销","元に戻す"),if(journal)14 else 13,Modifier.testTag("toast-undo").clickable(role=Role.Button,onClick=undo).padding(start=18.dp,top=4.dp,bottom=4.dp),color=if(journal)t.warm else if(objects)t.accent else t.surface,weight=FontWeight.SemiBold,lineHeightMultiplier=1.45f)}
        }
    }
}

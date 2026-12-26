package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

/** Errors and notices keep both languages in one string; show the current one. */
@Composable internal fun bilingual(text:String)=word(text.substringBefore(" / "),text.substringAfter(" / ",text))

/** A single glyph with a spoken name: a bare editorial mark, a pencilled circle, a small button. */
@Composable internal fun YIconAction(icon:String,label:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,active:Boolean=false,warning:Boolean=false,danger:Boolean=false,onLongClick:(()->Unit)?=null,onLongClickLabel:String?=null) {
    val t=LocalYohaku.current
    val tint=if(danger)t.danger else if(warning)t.warm else if(active)t.accent else if(t.id=="objects")Color(0xff8f683f)else t.ink
    Box(modifier.size(44.dp).alpha(if(enabled)1f else .55f).semantics{contentDescription=label}.combinedClickable(enabled=enabled,role=Role.Button,onLongClickLabel=onLongClickLabel,onLongClick=onLongClick,onClick=onClick),contentAlignment=Alignment.Center) {
        val frame=when(t.id) {
            "journal"->Modifier.size(34.dp).rotate(-3f).drawBehind{if(active)drawOval(t.warm,style=Stroke(1.2.dp.toPx()))}
            "objects"->Modifier.size(34.dp).drawBehind{drawCircle(Color(0x30a98c65),center=center.copy(y=center.y+2.dp.toPx()))}.background(if(active)Color(0xffead5b2)else Color(0xfff7ecd8),CircleShape).border(if(active)1.5.dp else 1.dp,if(active)t.accent else Color(0xffe2cba8),CircleShape)
            else->Modifier.size(32.dp).drawBehind{if(active)drawLine(t.ink,Offset(4.dp.toPx(),size.height),Offset(size.width-4.dp.toPx(),size.height),2.dp.toPx())}
        }
        Box(frame,contentAlignment=Alignment.Center){YIcon(icon,Modifier.size(19.dp),tint)}
        if(warning)Box(Modifier.align(Alignment.TopEnd).padding(top=7.dp,end=6.dp).size(7.dp).background(t.warm,CircleShape))
    }
}

/** One tool of a form's tool row: ruled cells, taped labels, drawer fronts. */
@Composable internal fun YTool(icon:String,label:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,media:Boolean=false) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "journal"->Modifier.background(Color(0xffeee9d8)).drawBehind{
            drawRect(Color(0xffb4ad96),style=Stroke(1.dp.toPx(),pathEffect=paperDash()))
            drawRect(Color(0x80c6c3a5),Offset(size.width/2-14.dp.toPx(),-4.dp.toPx()),Size(28.dp.toPx(),8.dp.toPx()))
        }
        "objects"->Modifier.drawBehind{drawRoundRect(Color(0xffdcc8a5),Offset(0f,3.dp.toPx()),size,androidx.compose.ui.geometry.CornerRadius(13.dp.toPx()))}.background(Color(0xfff7eedb),RoundedCornerShape(13.dp)).border(1.dp,Color(0xffe0caa7),RoundedCornerShape(13.dp))
        else->if(media)Modifier.background(t.ink.copy(alpha=.045f))else Modifier.drawBehind{
            drawLine(t.ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx())
            drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
        }
    }
    val cell=modifier.then(frame)
        .combinedClickable(enabled=enabled,role=Role.Button,onClick=onClick).heightIn(min=48.dp)
    val stacked=media&&(LocalLanguage.current=="ja"||LocalDensity.current.fontScale>1.15f)
    @Composable fun content(textModifier:Modifier) {
        YIcon(icon,Modifier.size(18.dp).alpha(if(enabled)1f else .5f),if(t.id=="objects")Color(0xff996939)else t.accent)
        WholeWords(label,textModifier){shown,quiet,onLayout->
            YText(shown,t.type.label+1,quiet,color=if(!enabled)t.muted else if(t.id=="objects")Color(0xff805731)else t.ink,textAlign=TextAlign.Center,lineHeightMultiplier=1.35f,onTextLayout=onLayout)
        }
    }
    if(stacked)Column(cell.padding(horizontal=4.dp,vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterVertically)){content(Modifier)}
    else Row(cell.padding(horizontal=6.dp,vertical=9.dp),horizontalArrangement=Arrangement.spacedBy(7.dp,Alignment.CenterHorizontally),
        verticalAlignment=Alignment.CenterVertically){content(Modifier.weight(1f,false))}
}

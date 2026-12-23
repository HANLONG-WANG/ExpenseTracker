package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate

@Composable internal fun FutureTimelineRow(id:String,date:String,name:String,account:String,amount:String,note:String,atRisk:Boolean=false,last:Boolean=false,details:@Composable ColumnScope.()->Unit={}) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val narrow=LocalConfiguration.current.screenWidthDp<=360
    val day=LocalDate.parse(date)
    val frame=if(objects)Modifier.drawBehind{drawRoundRect(Color(0x24c6aa80),Offset(0f,3.dp.toPx()),cornerRadius=androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()))}.background(if(atRisk)Color(0xfffff3dd)else Color(0xfffff8e8),RoundedCornerShape(14.dp)).border(1.dp,if(atRisk)Color(0xffd7b185)else Color(0xffe3cda8),RoundedCornerShape(14.dp)).padding(horizontal=11.dp,vertical=12.dp)
        else Modifier.drawBehind{if(journal||!last)drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(journal)PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))else null)}.padding(vertical=14.dp)
    Column(Modifier.fillMaxWidth().testTag("future-occurrence-$id").then(if(atRisk&&!objects)Modifier.drawBehind{drawLine(t.warm,Offset.Zero,Offset(0f,size.height),1.dp.toPx())}.padding(start=9.dp)else Modifier).then(frame)) {
        Row(horizontalArrangement=Arrangement.spacedBy(if(narrow)8.dp else 11.dp),verticalAlignment=Alignment.Top) {
            // Date block reads like a calendar tab: month, day, weekday — never the bare "MM\ndd" stack.
            val dateFrame=when(t.id) {
                "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset(size.width,0f),Offset(size.width,size.height),1.dp.toPx())}.padding(end=8.dp)
                "journal"->Modifier.rotate(-2f)
                else->Modifier.background(Color(0xffecddc0),RoundedCornerShape(9.dp)).padding(vertical=5.dp)
            }
            Column(Modifier.width(if(narrow)38.dp else 42.dp).then(dateFrame),horizontalAlignment=if(t.id=="magazine")Alignment.Start else Alignment.CenterHorizontally) {
                val dateInk=if(objects)Color(0xff9c7650)else if(journal)t.warm else t.ink
                YText(word("${day.monthValue}月","${day.monthValue}月"),11,color=if(objects)dateInk else t.muted,lineHeightMultiplier=1.3f)
                YText(day.dayOfMonth.toString(),if(journal)22 else 20,number=true,color=dateInk,lineHeightMultiplier=1.15f)
                YText(weekday(day),11,color=if(objects)dateInk else t.muted,lineHeightMultiplier=1.3f)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                YText(name,if(narrow)12 else if(journal)15 else 13,weight=if(journal)FontWeight.Normal else FontWeight.Medium,lineHeightMultiplier=1.45f)
                YText(account,if(!narrow&&journal)13 else 12,color=t.muted,lineHeightMultiplier=1.5f)
                YText(note,if(!narrow&&journal)13 else 12,color=t.muted,lineHeightMultiplier=1.5f)
            }
            // Long amounts move below on narrow or large-text screens instead of squeezing the name.
            if(!narrow&&LocalDensity.current.fontScale<=1.1f)YText(amount,if(objects)14 else 16,number=true)
        }
        if(narrow||LocalDensity.current.fontScale>1.1f)YText(amount,if(narrow)13 else 16,Modifier.align(Alignment.End).padding(top=6.dp),number=true)
        // Scenario balances and links line up with the text column, not under the date tab.
        Column(Modifier.padding(start=if(narrow)46.dp else 53.dp),content=details)
    }
}
/** Money already spoken for: the amount leads, its state is a small label, the whole card opens where it can be changed. */
@Composable internal fun FutureFundCard(id:String,name:String,value:String,state:String,note:String,openLabel:String,onOpen:()->Unit) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(if(objects)14.dp else 0.dp)
    val frame=when(t.id) {
        "magazine"->Modifier.background(t.soft).drawBehind{drawLine(t.ink,Offset.Zero,Offset(0f,size.height),2.dp.toPx())}
        "journal"->Modifier.background(Color(0xffe7ebdc)).drawBehind{drawRect(t.line,style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))))}
        else->Modifier.background(Color(0xffe8ebda),shape)
    }
    val label=when(t.id) {
        "journal"->Modifier.rotate(-2f).border(1.dp,t.warm).padding(horizontal=7.dp,vertical=1.dp)
        "objects"->Modifier.background(Color(0xfffffaec),RoundedCornerShape(50)).padding(horizontal=10.dp,vertical=3.dp)
        else->Modifier.border(1.dp,t.ink).padding(horizontal=7.dp,vertical=1.dp)
    }
    Row(Modifier.fillMaxWidth().testTag("future-fund-$id").clickable(role=androidx.compose.ui.semantics.Role.Button,onClickLabel=openLabel,onClick=onOpen).then(frame).padding(horizontal=16.dp,vertical=14.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                YText(name,if(journal)16 else 13,Modifier.weight(1f,fill=false),weight=if(journal)FontWeight.Normal else FontWeight.Medium,lineHeightMultiplier=1.4f)
                YText(state,if(journal)13 else 11,label,color=if(journal)t.warm else t.accent,lineHeightMultiplier=1.4f)
            }
            YText(value,22,number=true,lineHeightMultiplier=1.3f)
            YText(note,if(journal)13 else 12,color=t.muted,lineHeightMultiplier=1.5f)
        }
        YMark("next",Modifier.size(15.dp),if(journal)t.warm else t.muted)
    }
}

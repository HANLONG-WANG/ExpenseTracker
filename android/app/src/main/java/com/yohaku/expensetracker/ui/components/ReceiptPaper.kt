package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun ReceiptPaper(packageTree:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "magazine"->if(packageTree)Modifier.background(t.soft).drawBehind { drawLine(t.ink,Offset.Zero,Offset(0f,size.height),2.dp.toPx()) }else Modifier.border(1.dp,t.line)
        "journal"->Modifier.rotate(if(packageTree)-.3f else 0f).background(Color(0xfffff8e7)).drawBehind { drawRect(t.line,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx())))) }
        else->Modifier.shadow(2.dp,RoundedCornerShape(17.dp,17.dp,6.dp,6.dp)).background(if(packageTree)Color(0xfff0e3cd)else Color(0xfffff8e6),RoundedCornerShape(17.dp,17.dp,6.dp,6.dp)).border(1.dp,Color(0xffe2cdab),RoundedCornerShape(17.dp,17.dp,6.dp,6.dp))
    }
    Column(Modifier.fillMaxWidth().padding(vertical=8.dp).then(frame).padding(horizontal=if(t.id=="journal")12.dp else 14.dp,vertical=18.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
}

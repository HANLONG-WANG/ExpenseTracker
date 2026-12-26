package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.LocalYohaku

/** One selectable record, alone or, with [multiple], ticked together with others: an index line with a square proof mark, a slip circled by hand, a drawer tile with a coat button. */
@Composable internal fun EntryChoiceRow(title:String,detail:String,amount:String?,chosen:Boolean,onSelect:()->Unit,modifier:Modifier=Modifier,multiple:Boolean=false) {
    val t=LocalYohaku.current
    val haptics=LocalHaptics.current
    val objects=t.id=="objects";val journal=t.id=="journal"
    val shape=RoundedCornerShape(13.dp)
    val frame=when {
        objects->Modifier.padding(vertical=4.dp).drawBehind{drawRoundRect(Color(0xffd9c8a9),Offset(0f,2.dp.toPx()),size,CornerRadius(13.dp.toPx()))}.background(if(chosen)Color(0xfff0e2ca)else Color(0xfffffaf0),shape).border(1.dp,if(chosen)t.accent else Color(0xffe7d7bc),shape).padding(horizontal=12.dp)
        // Rows can span several notebook lines. Keep only the separator below the text.
        journal->Modifier.background(if(chosen)Color(0xffe4eadf) else t.surface).drawBehind{
            val y=size.height-.5.dp.toPx()
            drawLine(t.line,Offset(0f,y),Offset(size.width,y),1.dp.toPx(),pathEffect=paperDash())
        }.padding(horizontal=4.dp)
        else->Modifier.drawBehind{
            drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
            if(chosen)drawLine(t.ink,Offset(1.5.dp.toPx(),0f),Offset(1.5.dp.toPx(),size.height),3.dp.toPx())
        }.padding(start=12.dp)
    }
    Row(modifier.fillMaxWidth().then(if(multiple)Modifier.toggleable(chosen,role=Role.Checkbox){haptics.perform(if(it)Haptic.ToggleOn else Haptic.ToggleOff);onSelect()}
        else Modifier.selectable(chosen,role=Role.RadioButton){if(!chosen)haptics.perform(Haptic.Select);onSelect()}).then(frame).heightIn(min=56.dp).padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        when {
            objects->Box(Modifier.size(18.dp).border(1.dp,Color(0xff967450),CircleShape).padding(4.dp).background(if(chosen)t.primaryFill else Color.Transparent,CircleShape))
            journal->Box(Modifier.size(18.dp).rotate(-5f).drawBehind{drawOval(if(chosen)t.warm else t.muted,style=Stroke(1.4.dp.toPx()))},contentAlignment=Alignment.Center){if(chosen)YIcon("check",Modifier.size(17.dp),t.warm,stroke=2.3f)}
            else->Box(Modifier.size(14.dp).border(1.dp,t.ink).padding(3.dp).background(if(chosen)t.ink else Color.Transparent))
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            YText(title,t.type.body,lineHeightMultiplier=1.45f)
            if(detail.isNotBlank())YText(detail,t.type.label,color=t.muted,lineHeightMultiplier=1.4f)
        }
        amount?.let{YText(it,t.type.body+2,number=true,lineHeightMultiplier=1.3f)}
    }
}

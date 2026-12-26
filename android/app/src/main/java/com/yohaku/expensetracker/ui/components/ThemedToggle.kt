package com.yohaku.expensetracker.ui.components

import com.yohaku.expensetracker.ui.haptics.*

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.LocalYohaku

@Composable fun YToggle(label:String,value:Boolean,onChange:(Boolean)->Unit,modifier:Modifier=Modifier,labelSize:Int?=null,enabled:Boolean=true,info:String?=null){
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    Row(modifier.fillMaxWidth().testTag("toggle-$label").toggleable(value,enabled=enabled,role=if(journal)Role.Checkbox else Role.Switch,onValueChange={haptics.perform(if(it)Haptic.ToggleOn else Haptic.ToggleOff);onChange(it)}).padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        YText(label,labelSize?:t.type.body,Modifier.weight(1f),color=if(enabled)t.ink else t.muted,lineHeightMultiplier=1.45f)
        info?.let{YInfo(label,it,Modifier.padding(end=2.dp))}
        val control=Modifier.alpha(if(enabled)1f else .55f)
        when(t.id){
            "journal"->Box(control.size(22.dp).rotate(-4f).background(if(value)Color(0xffdae1d3) else Color.Transparent,RoundedCornerShape(2.dp)).border(1.dp,t.accent,RoundedCornerShape(2.dp)),contentAlignment=Alignment.Center){
                if(value)YIcon("check",Modifier.size(22.dp).rotate(-8f),t.accent,stroke=2.2f)
            }
            "objects"->ObjectToggleMark(value,control)
            else->Box(control.size(32.dp,18.dp).background(if(value)t.accent else Color.Transparent).border(1.dp,t.ink)){
                Box(Modifier.offset(x=if(value)18.dp else 4.dp,y=4.dp).size(10.dp).background(if(value)t.surface else t.muted))
            }
        }
    }
}

@Composable internal fun ObjectToggleMark(value:Boolean,modifier:Modifier=Modifier) {
    val t=LocalYohaku.current
    Box(modifier.size(39.dp,23.dp).background(if(value)Color(0xff60734e) else Color(0xffe8d8bd),RoundedCornerShape(10.dp)).border(1.dp,if(value)Color(0xff536643) else Color(0xff967450),RoundedCornerShape(10.dp))){
        val knob=Modifier.offset(x=if(value)19.dp else 4.dp,y=3.dp).size(16.dp)
        Box(knob.offset(y=2.dp).background(Color(0x1abc9c71),RoundedCornerShape(6.dp)))
        Box(knob.background(if(value)Color(0xfffffbef) else t.muted,RoundedCornerShape(6.dp)))
    }
}

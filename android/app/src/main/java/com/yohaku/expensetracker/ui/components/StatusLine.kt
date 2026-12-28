package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*

/** A mode the page is in, with the one way to change it: a ruled margin note, a taped strip, a stitched ribbon. */
@Composable internal fun YStatusLine(text:String,action:String,onAction:()->Unit,modifier:Modifier=Modifier,actionTag:String="status-line-action",haptic:Haptic?=null) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "journal"->Modifier.padding(vertical=4.dp).rotate(-.4f).background(Color(0x66cdd8c8)).drawBehind{for(x in listOf(0f,size.width))drawLine(Color(0x66ffffff),Offset(x,0f),Offset(x,size.height),6.dp.toPx())}.padding(horizontal=14.dp)
        "objects"->Modifier.background(Color(0xffdfe3cb),RoundedCornerShape(14.dp)).drawBehind{drawRoundRect(Color(0xffb4bd97),Offset(4.dp.toPx(),4.dp.toPx()),Size(size.width-8.dp.toPx(),size.height-8.dp.toPx()),androidx.compose.ui.geometry.CornerRadius(11.dp.toPx()),style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(),pathEffect=paperDash()))}.padding(horizontal=16.dp)
        else->Modifier.drawBehind{drawLine(t.accent,Offset(1.5.dp.toPx(),6.dp.toPx()),Offset(1.5.dp.toPx(),size.height-6.dp.toPx()),3.dp.toPx())}.padding(start=14.dp)
    }
    Row(modifier.fillMaxWidth().then(frame).heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        YText(text,if(t.id=="journal")15 else 13,Modifier.weight(1f).padding(vertical=when(t.id){"objects"->10.dp;"journal"->8.dp;else->0.dp}),lineHeightMultiplier=1.4f)
        YLink(action,onAction,Modifier.testTag(actionTag),haptic=haptic)
    }
}

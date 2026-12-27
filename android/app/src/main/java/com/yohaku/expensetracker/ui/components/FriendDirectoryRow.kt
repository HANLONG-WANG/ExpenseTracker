package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun FriendDirectoryRow(id:String,name:String,count:Int,active:Boolean,recent:String?,onOpen:()->Unit) {
    val t=LocalYohaku.current
    val objects=t.id=="objects"
    val frame=if(objects)Modifier.background(Color(0xfffff9eb),RoundedCornerShape(15.dp)).border(1.dp,Color(0xffe5cfac),RoundedCornerShape(15.dp)).padding(horizontal=15.dp,vertical=12.dp)
        else Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(t.id=="journal")PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))else null)}.padding(vertical=14.dp)
    Row(Modifier.fillMaxWidth().testTag("friend-roster-$id").clickable(onClick=onOpen).then(frame),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
        if(objects)Box(Modifier.size(38.dp).background(Color(0xffd2d7bd),RoundedCornerShape(13.dp,13.dp,18.dp,13.dp)),contentAlignment=Alignment.Center){YText(name.takeLast(1),21)}
        else YText(name.takeLast(1),21,color=t.accent)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            YText(name,if(t.id=="journal")17 else 15,color=if(active)t.ink else t.muted)
            recent?.let{YText(it,t.type.label,color=t.muted,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)}
        }
        YText(if(active)word("$count 个活动","シーン $count 件") else word("已停用","停止中"),if(t.id=="journal")14 else 12,color=t.muted)
        YMark("next",Modifier.size(14.dp),if(t.id=="journal")t.warm else t.muted)
    }
}

package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*
import kotlin.math.roundToInt

/** Matching distance in metres: a printed scale, a pencil rule with a paper clip, a bead on a groove. */
@Composable internal fun RadiusSlider(value:Int,onChange:(Int)->Unit,label:String,modifier:Modifier=Modifier,range:IntRange=20..500,step:Int=10) {
    val t=LocalYohaku.current;val haptics=LocalHaptics.current
    val current by rememberUpdatedState(value);val change by rememberUpdatedState(onChange)
    fun set(raw:Float) {
        val next=((raw/step).roundToInt()*step).coerceIn(range)
        if(next!=current){haptics.perform(Haptic.Step);change(next)}
    }
    val fraction=((value-range.first).toFloat()/(range.last-range.first)).coerceIn(0f,1f)
    val announced="$value m"
    Canvas(modifier.fillMaxWidth().height(44.dp).semantics{
        contentDescription=label;stateDescription=announced
        progressBarRangeInfo=ProgressBarRangeInfo(value.toFloat().coerceIn(range.first.toFloat(),range.last.toFloat()),range.first.toFloat()..range.last.toFloat())
        setProgress{set(it);true}
    }.pointerInput(range,step){
        fun at(x:Float)=range.first+((x-14.dp.toPx())/(size.width-28.dp.toPx())).coerceIn(0f,1f)*(range.last-range.first)
        detectTapGestures{set(at(it.x))}
    }.pointerInput(range,step){
        fun at(x:Float)=range.first+((x-14.dp.toPx())/(size.width-28.dp.toPx())).coerceIn(0f,1f)*(range.last-range.first)
        detectHorizontalDragGestures{pointer,_->pointer.consume();set(at(pointer.position.x))}
    }) {
        val left=14.dp.toPx();val right=size.width-left;val y=center.y;val x=left+(right-left)*fraction
        when(t.id) {
            "journal"->{
                drawLine(t.line,Offset(left,y),Offset(right,y),1.5.dp.toPx(),pathEffect=paperDash())
                drawLine(t.warm,Offset(left,y),Offset(x,y),2.dp.toPx(),StrokeCap.Round)
                drawRoundRect(Color(0xfffff8e4),Offset(x-7.dp.toPx(),y-13.dp.toPx()),Size(14.dp.toPx(),26.dp.toPx()),CornerRadius(3.dp.toPx()))
                drawRoundRect(t.warm,Offset(x-7.dp.toPx(),y-13.dp.toPx()),Size(14.dp.toPx(),26.dp.toPx()),CornerRadius(3.dp.toPx()),style=Stroke(1.4.dp.toPx()))
            }
            "objects"->{
                drawRoundRect(Color(0xffe3cda6),Offset(left,y-5.dp.toPx()),Size(right-left,10.dp.toPx()),CornerRadius(5.dp.toPx()))
                drawRoundRect(Color(0xffd7a46b),Offset(left,y-5.dp.toPx()),Size(x-left,10.dp.toPx()),CornerRadius(5.dp.toPx()))
                drawCircle(Color(0x40906344),13.dp.toPx(),Offset(x,y+2.dp.toPx()))
                drawCircle(t.accent,13.dp.toPx(),Offset(x,y));drawCircle(Color(0xfffff9ed),4.dp.toPx(),Offset(x,y))
            }
            else->{
                drawLine(t.ink,Offset(left,y),Offset(right,y),1.dp.toPx())
                for(i in 0..12){val tick=left+(right-left)*i/12;drawLine(t.ink,Offset(tick,y),Offset(tick,y+(if(i%3==0)7 else 4).dp.toPx()),1.dp.toPx())}
                drawRect(t.ink,Offset(x-2.dp.toPx(),y-12.dp.toPx()),Size(4.dp.toPx(),24.dp.toPx()))
            }
        }
    }
}

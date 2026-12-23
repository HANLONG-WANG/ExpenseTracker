package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

/** A share of the whole: ruled line, pencil hatching, or an inlaid strip. The number beside it carries the value for a screen reader. */
@Composable internal fun SpendMeter(rawFraction:Float,modifier:Modifier=Modifier,index:Int=0) {
    val fraction=rawFraction.coerceIn(0f,1f)
    val t=LocalYohaku.current
    when(t.id){
        "journal"->Canvas(modifier.fillMaxWidth().height(6.dp)){
            drawLine(t.line,Offset(0f,size.height-.5.dp.toPx()),Offset(size.width,size.height-.5.dp.toPx()),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())))
            clipRect(right=size.width*fraction,bottom=5.dp.toPx()){
                var x=(-2).dp.toPx()
                while(x<size.width*fraction){drawLine(t.accent,Offset(x,5.dp.toPx()),Offset(x+1.5.dp.toPx(),0f),2.dp.toPx());x+=4.dp.toPx()}
            }
        }
        "objects"->{
            val color=when(index%5){1->Color(0xff8b9c74);2->Color(0xff7d9ba5);else->Color(0xffa8774e)}
            Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(7.dp)).background(Color(0x99e3d3b6))){Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(color,RoundedCornerShape(7.dp)))}
        }
        else->Box(modifier.fillMaxWidth().height(3.dp),contentAlignment=androidx.compose.ui.Alignment.CenterStart){Box(Modifier.fillMaxWidth().height(1.dp).background(t.line));Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(t.accent))}
    }
}

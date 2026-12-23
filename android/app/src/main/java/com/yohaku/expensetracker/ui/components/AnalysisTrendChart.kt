package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

internal data class TrendPoint(val date:String,val amount:Long,val money:String)

/**
 * Bars over an unbroken run of days or months. A bar only moves the selection; the line above the chart opens its records.
 * One month always fits the width; longer runs scroll and start at the newest end.
 */
@Composable internal fun AnalysisTrendChart(points:List<TrendPoint>,selected:String,onPoint:(String)->Unit,modes:(@Composable ()->Unit)?=null,onOpen:((String)->Unit)?=null) {
    val t=LocalYohaku.current
    val objects=t.id=="objects";val journal=t.id=="journal"
    val frame=when(t.id) {
        "magazine"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(bottom=10.dp)
        "journal"->Modifier.background(Color(0xfff6f0e0)).drawBehind{
            // Squared paper from the back of the notebook.
            val step=16.dp.toPx();var x=step;while(x<size.width){drawLine(Color(0x12718695),Offset(x,0f),Offset(x,size.height),1f);x+=step}
            var y=step;while(y<size.height){drawLine(Color(0x12718695),Offset(0f,y),Offset(size.width,y),1f);y+=step}
            drawRect(t.line,style=Stroke(1.dp.toPx(),pathEffect=paperDash()))
        }.padding(horizontal=12.dp,vertical=10.dp)
        else->Modifier.drawBehind{drawRoundRect(Color(0x18a8b192),Offset(0f,4.dp.toPx()),cornerRadius=CornerRadius(24.dp.toPx()))}.background(Color(0xffe4e8dc),RoundedCornerShape(24.dp)).padding(horizontal=15.dp,vertical=12.dp)
    }
    val daily=points.firstOrNull()?.date?.length==10
    val low=minOf(0L,points.minOf{it.amount}).toDouble()
    val top=points.maxBy{it.amount}
    val high=maxOf(0L,top.amount).toDouble()
    val range=(high-low).coerceAtLeast(1.0)
    Column(Modifier.fillMaxWidth().testTag("analysis-trend-chart").then(frame)) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            val point=points.firstOrNull{it.date==selected}
            Row(Modifier.weight(1f).then(if(point!=null&&onOpen!=null)Modifier.testTag("trend-open").clickable(role=Role.Button,onClickLabel=word("查看明细","明細を見る")){onOpen(point.date)} else Modifier).heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(point!=null) {
                    YText(trendLabel(point.date),if(journal)14 else 12,color=t.muted,lineHeightMultiplier=1.3f)
                    YText(point.money,if(journal)20 else 18,Modifier.weight(1f,fill=false).testTag("trend-selected-value"),number=true,lineHeightMultiplier=1.3f)
                    if(onOpen!=null)YMark("next",Modifier.size(14.dp),if(journal)t.warm else t.muted)
                }
            }
            modes?.invoke()
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top=4.dp)) {
            val slot=if(daily)8.dp else 26.dp
            val width=maxOf(maxWidth,slot*points.size)
            val scroll=rememberScrollState()
            LaunchedEffect(points.size,scroll.maxValue){scroll.scrollTo(scroll.maxValue)}
            Row(Modifier.horizontalScroll(scroll).width(width).height(156.dp)) {
                points.forEachIndexed{index,point->
                    val active=point.date==selected
                    Column(Modifier.weight(1f).fillMaxHeight().testTag("trend-point-${point.date}").clickable(role=Role.Button){onPoint(point.date)}.semantics{contentDescription=point.date+" · "+point.money;this.selected=active},horizontalAlignment=Alignment.CenterHorizontally) {
                        Canvas(Modifier.fillMaxWidth().weight(1f).padding(top=17.dp)) {
                            val zero=if(high==0.0&&low==0.0)size.height else(size.height*high/range).toFloat()
                            val y=(size.height*(high-point.amount)/range).toFloat()
                            drawLine(if(journal)t.ink.copy(alpha=.5f) else t.line,Offset(0f,zero),Offset(size.width,zero),1.dp.toPx())
                            // The tallest day sets the scale, so its level is marked right across.
                            if(high>0)drawLine(t.muted.copy(alpha=.45f),Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())))
                            if(point.amount!=0L) {
                                val barWidth=(size.width*.68f).coerceAtMost((if(objects)26 else if(journal)22 else 16).dp.toPx()).coerceAtLeast(2.dp.toPx())
                                val left=(size.width-barWidth)/2;val barTop=minOf(y,zero-1.dp.toPx());val bottom=maxOf(y,zero)
                                val round=if(objects)minOf(barWidth/2,13.dp.toPx()) else 0f
                                val path=Path().apply{addRoundRect(RoundRect(left,barTop,left+barWidth,bottom,topLeftCornerRadius=CornerRadius(round),topRightCornerRadius=CornerRadius(round),bottomLeftCornerRadius=CornerRadius(round/3),bottomRightCornerRadius=CornerRadius(round/3)))}
                                if(journal) {
                                    if(active)drawPath(path,Color(0xffcfd9d3))
                                    clipPath(path) {
                                        var x=left-(bottom-barTop)*.27f
                                        while(x<left+barWidth){drawLine(t.accent.copy(alpha=if(active)1f else .4f),Offset(x,bottom),Offset(x+(bottom-barTop)*.27f,barTop),1.6.dp.toPx());x+=4.dp.toPx()}
                                    }
                                    drawPath(path,if(active)t.warm else t.accent.copy(alpha=.45f),style=Stroke(1.dp.toPx()))
                                }else drawPath(path,if(objects)if(active)Color(0xff7c9065)else Color(0xffb2c09f)else if(active)t.ink else Color(0xffb9c8ac))
                            }else if(active)drawCircle(if(journal)t.warm else t.accent,2.dp.toPx(),Offset(size.width/2,zero))
                        }
                        val labelled=!daily||active||points.size<=10||point.date.takeLast(2).toInt().let{it==1||it%5==0&&it<30}
                        // A neighbour of the selected day gives way so two labels never touch.
                        val crowded=daily&&!active&&points.size>10&&kotlin.math.abs(index-points.indexOfFirst{it.date==selected})==1
                        Box(Modifier.height(22.dp).wrapContentWidth(unbounded=true),contentAlignment=Alignment.Center) {
                            if(labelled&&!crowded)YText(if(daily)point.date.takeLast(2).trimStart('0') else point.date.takeLast(2).trimStart('0')+word("月","月"),if(journal)13 else 11,Modifier.clearAndSetSemantics{},number=true,color=if(active)t.accent else t.muted,lineHeightMultiplier=1.2f,maxLines=1)
                        }
                    }
                }
            }
            if(high>0)YText(top.money,if(journal)13 else 11,Modifier.align(if(points.indexOf(top)<points.size/2)Alignment.TopEnd else Alignment.TopStart).testTag("trend-maximum").clearAndSetSemantics{},number=true,color=t.muted,lineHeightMultiplier=1.2f)
        }
    }
}

@Composable internal fun trendLabel(date:String)=if(date.length==7)word("${date.take(4)}年${date.takeLast(2).toInt()}月","${date.take(4)}年${date.takeLast(2).toInt()}月") else "${date.substring(5,7).toInt()}/${date.takeLast(2).toInt()}"

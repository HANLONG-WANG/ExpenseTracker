package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.ui.theme.*

/** One rate as the page's main figure: a ruled market column, a taped slip with a circled number, a tray with two coins. */
@Composable internal fun RateBoard(from:Currency,to:Currency,rate:String?,pair:@Composable ColumnScope.()->Unit,foot:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val body:@Composable ColumnScope.()->Unit={
        pair()
        if(rate!=null) {
            val row=Modifier.fillMaxWidth().testTag("rate-board-value").clearAndSetSemantics{contentDescription="1 ${from.name} = $rate ${to.name}"}
            @Composable fun number(modifier:Modifier) {
                BasicText(rate,modifier,maxLines=1,
                    style=TextStyle(color=if(journal||objects)t.accent else t.ink,fontFamily=t.number,fontSize=t.type.number.sp,letterSpacing=(-1).sp,fontWeight=if(objects)FontWeight.Medium else FontWeight.Normal),
                    autoSize=TextAutoSize.StepBased(minFontSize=18.sp,maxFontSize=t.type.number.sp,stepSize=1.sp))
            }
            when(t.id) {
                "objects"->Row(row,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Coin(from,Color(0xffd9a441))
                    Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically) {
                        YText("1 =",18,color=t.ink,number=true,lineHeightMultiplier=1.2f)
                        number(Modifier.weight(1f,fill=false))
                    }
                    Coin(to,Color(0xffa9b18a))
                }
                "journal"->Row(row,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    YText("1 ${from.name} =",17,color=t.muted,number=true,lineHeightMultiplier=1.3f)
                    number(Modifier.weight(1f,fill=false).drawBehind{
                        drawOval(t.warm.copy(alpha=.8f),style=Stroke(1.4.dp.toPx()))
                    }.padding(horizontal=11.dp,vertical=3.dp))
                    YText(to.name,17,color=t.muted,number=true,lineHeightMultiplier=1.3f)
                }
                else->Row(row,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    YText("1 ${from.name} =",14,Modifier.alignByBaseline(),color=t.muted,number=true,lineHeightMultiplier=1.3f)
                    number(Modifier.weight(1f,fill=false).alignByBaseline())
                    YText(to.name,14,Modifier.alignByBaseline(),color=t.muted,number=true,lineHeightMultiplier=1.3f)
                }
            }
        }
        foot()
    }
    when(t.id) {
        "journal"->Box(Modifier.fillMaxWidth().testTag("rate-board").rotate(-.3f)) {
            Box(Modifier.matchParentSize().offset(2.dp,3.dp).background(Color(0x188b7859)))
            Column(Modifier.fillMaxWidth().background(Color(0xfffff8e7)).drawBehind{
                drawRect(t.line,style=Stroke(1.dp.toPx(),pathEffect=paperDash()))
                drawRect(Color(0x90c6c3a5),Offset(size.width/2-27.dp.toPx(),-6.dp.toPx()),Size(54.dp.toPx(),13.dp.toPx()))
            }.padding(start=18.dp,end=18.dp,top=22.dp,bottom=10.dp),verticalArrangement=Arrangement.spacedBy(14.dp),content=body)
        }
        "objects"->Box(Modifier.fillMaxWidth().testTag("rate-board")) {
            val shape=RoundedCornerShape(24.dp)
            Box(Modifier.matchParentSize().offset(y=4.dp).background(Color(0x2bc6aa80),shape))
            Column(Modifier.fillMaxWidth().background(Color(0xffeee1c8),shape).border(1.dp,Color(0xffe0cba6),shape).padding(start=16.dp,end=16.dp,top=18.dp,bottom=8.dp),verticalArrangement=Arrangement.spacedBy(14.dp),content=body)
        }
        else->Column(Modifier.fillMaxWidth().testTag("rate-board").drawBehind{
            drawLine(t.ink,Offset(0f,1.dp.toPx()),Offset(size.width,1.dp.toPx()),2.dp.toPx())
            drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
        }.padding(top=18.dp,bottom=6.dp),verticalArrangement=Arrangement.spacedBy(16.dp),content=body)
    }
}

@Composable private fun Coin(currency:Currency,color:Color)=Box(Modifier.size(46.dp).background(color,CircleShape).drawBehind{
    drawCircle(Color(0x55ffffff),size.minDimension/2-4.dp.toPx(),style=Stroke(1.2.dp.toPx()))
},contentAlignment=Alignment.Center){YText(currency.name,12,color=Color(0xff43351f),weight=FontWeight.Medium,lineHeightMultiplier=1.2f)}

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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.yohaku.expensetracker.data.repository.BudgetHeadline
import com.yohaku.expensetracker.data.repository.pendingLabel
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.theme.*

/**
 * What can still be spent, and the bar it comes from: spent | still to pay | left.
 * Editorial figure over an inked ruler, a pencilled strip in the notebook, a wooden tray with three compartments.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun BudgetHero(h:BudgetHeadline,currency:Currency,reserveOpen:Boolean,onReserve:()->Unit,onUnknown:()->Unit,onSet:()->Unit,reserves:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    fun money(n:Long)=Money(currency,n).display()
    val pending=pendingLabel(currency,h.knownReserveMinor,h.unknownCount,LocalLanguage.current=="ja")
    val left=h.leftMinor
    val over=left!=null&&left<0
    val title=when{left==null->word("本月已花","今月の支出");over->word("已超出","予算超過");else->word("还能花","使える額")}
    val figure=if(left==null)money(h.spentMinor)else (if(h.unknownCount>0)word("约 ","約 ")else "")+money(kotlin.math.abs(left))
    val body:@Composable ColumnScope.()->Unit={
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            YText(title,if(journal)17 else 14,Modifier.testTag("budget-hero-title").semantics{heading()},color=if(over)t.warm else if(journal)t.warm else t.muted,weight=if(objects)FontWeight.Medium else FontWeight.Normal,lineHeightMultiplier=1.4f)
            if(left!=null)YInfo(title,if(over)budgetOverInfo(h.unknownCount>0)else word("预算减去已花和这个月还要付的。不计入预算的支出不算在内，收入也不会让它变多。","予算から支出と今月これから払う分を引いた額です。予算に含めない支出は対象外で、入金しても増えません。"))
        }
        androidx.compose.foundation.text.BasicText(figure,Modifier.fillMaxWidth().testTag("budget-hero-amount"),maxLines=1,
            style=TextStyle(color=if(over)t.warm else if(journal||objects)t.accent else t.ink,fontFamily=t.number,fontSize=t.type.number.sp,letterSpacing=(-1).sp,fontWeight=if(objects)FontWeight.Medium else FontWeight.Normal),
            autoSize=androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize=18.sp,maxFontSize=t.type.number.sp,stepSize=1.sp))
        h.limitMinor?.let{limit->
            BudgetBar(h.spentMinor,h.knownReserveMinor,limit,word("预算 ${money(limit)}，已花 ${money(h.spentMinor)}，待付 $pending","予算 ${money(limit)}、支出 ${money(h.spentMinor)}、支払予定 $pending"),Modifier.padding(top=8.dp))
        }
        FlowRow(Modifier.fillMaxWidth().padding(top=4.dp),horizontalArrangement=Arrangement.spacedBy(if(LocalConfiguration.current.screenWidthDp<=360)12.dp else 18.dp),verticalArrangement=Arrangement.spacedBy(2.dp),itemVerticalAlignment=Alignment.CenterVertically) {
            if(left!=null)LegendFigure(BudgetPart.SPENT,word("已花","支出"),money(h.spentMinor))
            if(h.knownReserveMinor>0||h.unknownCount>0) {
                val state=if(reserveOpen)word("已展开","展開中")else word("已收起","折りたたみ")
                LegendFigure(BudgetPart.PENDING,word("待付","支払予定"),pending,Modifier.testTag("budget-reserve-toggle").semantics{stateDescription=state}.clickable(role=Role.Button,onClick=onReserve),if(reserveOpen)"up" else "down")
            }
            h.limitMinor?.let{LegendFigure(null,word("预算","予算"),money(it))}
        }
        if(reserveOpen)Column(Modifier.fillMaxWidth().testTag("budget-reserve-detail"),content=reserves)
        if(h.unknownCount>0)YLink(word("${h.unknownCount} 笔固定支出金额未定","固定費 ${h.unknownCount} 件が金額未定"),onUnknown,Modifier.testTag("budget-unknown-reserve"),arrow=true)
        if(h.limitMinor==null)YButton(word("设置本月预算","今月の予算を設定"),onSet,Modifier.padding(top=8.dp).testTag("budget-edit-total"),primary=true)
    }
    when(t.id) {
        "journal"->Box(Modifier.fillMaxWidth().testTag("budget-hero").rotate(-.4f)) {
            Box(Modifier.matchParentSize().offset(2.dp,3.dp).background(Color(0x188b7859)))
            Column(Modifier.fillMaxWidth().background(Color(0xfffff8e7)).drawBehind{
                var y=size.height-32.dp.toPx();while(y>0){drawLine(Color(0x13718695),Offset(0f,y),Offset(size.width,y),1.dp.toPx());y-=32.dp.toPx()}
                // Punched holes: this page belongs to the month's binder.
                for(i in 1..3)drawCircle(Color(0xffe6dcc5),5.dp.toPx(),Offset(11.dp.toPx(),size.height*i/4))
            }.border(1.dp,t.line).padding(start=28.dp,end=17.dp,top=18.dp,bottom=14.dp),verticalArrangement=Arrangement.spacedBy(6.dp),content=body)
        }
        "objects"->Box(Modifier.fillMaxWidth().testTag("budget-hero")) {
            val shape=RoundedCornerShape(24.dp)
            Box(Modifier.matchParentSize().offset(y=4.dp).background(Color(0x2bc6aa80),shape))
            Column(Modifier.fillMaxWidth().background(Color(0xffeee1c8),shape).border(1.dp,Color(0xffe0cba6),shape).padding(horizontal=18.dp,vertical=18.dp),verticalArrangement=Arrangement.spacedBy(6.dp),content=body)
        }
        else->Column(Modifier.fillMaxWidth().testTag("budget-hero").drawBehind{drawLine(t.ink,Offset(0f,1.dp.toPx()),Offset(size.width,1.dp.toPx()),2.dp.toPx())}.padding(top=18.dp,bottom=6.dp),verticalArrangement=Arrangement.spacedBy(6.dp),content=body)
    }
}

@Composable internal fun budgetOverInfo(unknown:Boolean)=
    word("计入预算的已花金额和待付合计超过了本月预算。","予算に含める支出と支払予定の合計が今月の予算を超えています。")+
        if(unknown)word("金额未定的固定支出尚未计入。","金額未定の固定費はまだ含まれていません。")else ""

private enum class BudgetPart { SPENT, PENDING }

@Composable private fun LegendFigure(part:BudgetPart?,label:String,value:String,modifier:Modifier=Modifier,mark:String?=null) {
    val t=LocalYohaku.current
    Row(modifier.heightIn(min=if(mark!=null)44.dp else 32.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        if(part!=null)Canvas(Modifier.size(11.dp)){budgetPiece(t,part,Rect(Offset.Zero,size))}
        YText(label,if(t.id=="journal")14 else 12,color=t.muted,lineHeightMultiplier=1.3f)
        YText(value,if(t.id=="journal")16 else 14,number=true,lineHeightMultiplier=1.3f)
        mark?.let{YMark(it,Modifier.size(13.dp),t.accent)}
    }
}

private fun DrawScope.budgetPiece(t:ThemeStyle,part:BudgetPart,r:Rect) {
    if(r.width<=0f)return
    val spent=part==BudgetPart.SPENT
    when(t.id) {
        // Pencil: dense strokes for money gone, open strokes for money promised.
        "journal"->clipRect(r.left,r.top,r.right,r.bottom) {
            val step=(if(spent)3.5f else 6f).dp.toPx();var x=r.left-r.height
            while(x<r.right){drawLine(if(spent)t.accent else t.warm,Offset(x,r.bottom),Offset(x+r.height*.7f,r.top),(if(spent)2f else 1.2f).dp.toPx(),StrokeCap.Round);x+=step}
        }
        "objects"->{
            val round=CornerRadius(minOf(r.height,r.width)/2.4f)
            drawRoundRect(if(spent)Color(0xffa8683f) else Color(0xffdcb06a),r.topLeft,r.size,round)
            if(r.width>8.dp.toPx())drawRoundRect(Color(0x33ffffff),Offset(r.left+2.dp.toPx(),r.top+1.5.dp.toPx()),Size(r.width-4.dp.toPx(),r.height*.26f),round)
        }
        else->if(spent)drawRect(t.ink,r.topLeft,r.size)else {
            drawRect(t.accent.copy(alpha=.22f),r.topLeft,r.size)
            clipRect(r.left,r.top,r.right,r.bottom){var x=r.left;while(x<r.right){drawLine(t.accent,Offset(x,r.top),Offset(x,r.bottom),1.dp.toPx());x+=3.dp.toPx()}}
        }
    }
}

/** When more is spoken for than the budget holds, the bar rescales and a mark shows where the budget ended. */
@Composable internal fun BudgetBar(spent:Long,pending:Long,limit:Long,description:String,modifier:Modifier=Modifier) {
    val t=LocalYohaku.current
    val scale=maxOf(limit,spent.coerceAtLeast(0)+pending,1L).toDouble()
    val used=(spent.coerceAtLeast(0)/scale).toFloat();val promised=(pending/scale).toFloat()
    Canvas(modifier.fillMaxWidth().height(if(t.id=="objects")24.dp else if(t.id=="journal")18.dp else 21.dp).testTag("budget-bar").semantics{contentDescription=description}) {
        val line=1.dp.toPx()
        when(t.id) {
            "journal"->{
                val h=size.height
                budgetPiece(t,BudgetPart.SPENT,Rect(0f,2*line,size.width*used,h-2*line))
                budgetPiece(t,BudgetPart.PENDING,Rect(size.width*used,2*line,size.width*(used+promised),h-2*line))
                drawPath(Path().apply{moveTo(2*line,line);cubicTo(size.width*.3f,2.5f*line,size.width*.7f,0f,size.width-line,1.5f*line);lineTo(size.width-2*line,h-line);cubicTo(size.width*.6f,h-2.4f*line,size.width*.3f,h,line,h-1.5f*line);close()},t.ink.copy(alpha=.7f),style=Stroke(1.2.dp.toPx(),join=StrokeJoin.Round))
            }
            "objects"->{
                val pad=4.dp.toPx();val gap=3.dp.toPx();val inner=size.width-2*pad
                drawRoundRect(Color(0xffd8c19a),cornerRadius=CornerRadius(12.dp.toPx()))
                drawRoundRect(Color(0xfff8efdc),Offset(line,2*line),Size(size.width-2*line,size.height-3*line),CornerRadius(11.dp.toPx()))
                val mid=pad+inner*used
                budgetPiece(t,BudgetPart.SPENT,Rect(pad,pad+line,mid,size.height-pad))
                budgetPiece(t,BudgetPart.PENDING,Rect(if(used>0)mid+gap else pad,pad+line,pad+inner*(used+promised),size.height-pad))
            }
            else->{
                val bar=12.dp.toPx()
                budgetPiece(t,BudgetPart.SPENT,Rect(0f,0f,size.width*used,bar))
                budgetPiece(t,BudgetPart.PENDING,Rect(size.width*used,0f,size.width*(used+promised),bar))
                drawLine(t.ink,Offset(0f,bar),Offset(size.width,bar),line)
                for(i in 0..10){val x=(size.width-line)*i/10+line/2;drawLine(t.ink,Offset(x,bar),Offset(x,bar+(if(i%5==0)8 else 4).dp.toPx()),line)}
            }
        }
        if(scale>limit){val x=(size.width*(limit/scale)).toFloat();drawLine(t.warm,Offset(x,0f),Offset(x,size.height),2.dp.toPx())}
    }
}

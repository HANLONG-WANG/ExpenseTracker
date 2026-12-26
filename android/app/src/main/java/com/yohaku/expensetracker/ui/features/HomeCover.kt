package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.*
import com.yohaku.expensetracker.data.repository.BudgetHeadline
import com.yohaku.expensetracker.data.repository.pendingLabel
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import java.time.YearMonth

/** What the month still allows and how it got there. Every theme shows the same figures in its own way: a ruled measure, a sum on lined paper, a purse filled to its level. */
@Composable internal fun HomeCover(currency:Currency,budget:BudgetHeadline,todaySpent:Long,date:LocalDate,reserveOpen:Boolean,onReserve:(()->Unit)?,onBudget:()->Unit) {
    val limit=requireNotNull(budget.limitMinor);val left=requireNotNull(budget.leftMinor)
    val month=date.monthValue
    val over=left<0
    val label=if(over)word("$month 月已超出","${month}月は超過")else word("$month 月还能花","${month}月に使える額")
    val days=YearMonth.from(date).lengthOfMonth()-date.dayOfMonth+1
    // Costs without an amount are not subtracted yet, so the figure is only an estimate.
    val facts=CoverFacts(currency,limit,budget.spentMinor,budget.knownReserveMinor,pendingLabel(currency,budget.knownReserveMinor,budget.unknownCount,LocalLanguage.current=="ja"),Math.abs(left),over,budget.unknownCount>0,label,
        if(over)word("剩 $days 天","残り ${days}日")else word("每天约 ","1日 約")+Money(currency,left/days).display()+" "+keepTogether(word("· 剩 $days 天","・残り${days}日")),
        word("今天已花 ","今日の支出 ")+Money(currency,todaySpent).display(),onReserve?.let{ReserveToggle(reserveOpen,it)})
    Box(Modifier.fillMaxWidth().testTag("home-cover")) {
        when(LocalYohaku.current.id) {
            "magazine"->MagazineCover(facts,onBudget)
            "journal"->JournalCover(facts,onBudget)
            else->ObjectsCover(facts,onBudget)
        }
    }
}

private class ReserveToggle(val open:Boolean,val toggle:()->Unit)
private class CoverFacts(val currency:Currency,val limit:Long,val spent:Long,val pending:Long,val pendingText:String,val left:Long,val over:Boolean,val unknown:Boolean,val label:String,val daily:String,val today:String,val reserve:ReserveToggle?) {
    fun money(value:Long)=Money(currency,value).display()
    /** Share of the limit, capped so an overspent month still fits the drawing. */
    fun share(value:Long)=if(limit<=0)1f else (value.toFloat()/limit).coerceIn(0f,1f)
}

/** The month's name and its figure open the budget together; [content] draws the figure. */
@Composable private fun CoverHeadline(facts:CoverFacts,color:Color,onBudget:()->Unit,modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    Column(modifier.testTag("cover-left").clickable(role=Role.Button,onClickLabel=word("查看预算","予算を見る"),onClick=onBudget)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            YText(facts.label,t.type.body+1,color=if(facts.over)t.warm else color,lineHeightMultiplier=1.5f)
            YInfo(facts.label,if(facts.over)budgetOverInfo(facts.unknown)else word("预算减去已花和待付。每天约按剩余天数平均，含今天。","予算から支出と支払い待ちを引いた額です。1日あたりは今日を含む残り日数で割ります。"))
            YIcon("arrow",Modifier.size(15.dp),if(facts.over)t.warm else color)
        }
        content()
    }
}
@Composable private fun CoverFigure(label:String,value:String,tag:String,modifier:Modifier=Modifier,mark:Color?=null,color:Color=LocalYohaku.current.ink,reserve:ReserveToggle?=null) {
    val t=LocalYohaku.current
    val action=if(reserve==null)Modifier.semantics(mergeDescendants=true){} else {
        val state=if(reserve.open)word("已展开","展開中")else word("已收起","折りたたみ")
        Modifier.semantics{stateDescription=state}.clickable(role=Role.Button,onClick=reserve.toggle)
    }
    Column(modifier.fillMaxHeight().testTag(tag).then(action),verticalArrangement=Arrangement.SpaceBetween) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            if(mark!=null)Box(Modifier.size(7.dp).background(mark))
            YText(label,t.type.label,Modifier.weight(1f,fill=false),color=if(t.id=="objects")Color(0xff6d4d2c)else t.muted,lineHeightMultiplier=1.5f)
            if(reserve!=null)OpenMark(reserve.open)
        }
        androidx.compose.foundation.text.BasicText(value,Modifier.padding(top=2.dp),style=androidx.compose.ui.text.TextStyle(color=color,fontFamily=t.number),maxLines=1,
            autoSize=androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize=MIN_TEXT_SP.sp,maxFontSize=(if(t.id=="journal")19 else 16).sp))
    }
}

@Composable private fun MagazineCover(f:CoverFacts,onBudget:()->Unit) {
    val t=LocalYohaku.current
    val narrow=LocalConfiguration.current.screenWidthDp<=360
    Column(Modifier.fillMaxWidth()) {
        CoverRule(t.ink,2)
        Row(Modifier.fillMaxWidth().padding(top=17.dp),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            CoverHeadline(f,t.muted,onBudget,Modifier.weight(1f)){Box(Modifier.padding(top=6.dp)){CoverMoney(f,if(narrow)40 else 50)}}
            ThemeArtwork(width=if(narrow)52 else 68,height=if(narrow)62 else 78)
        }
        // A measuring rule: solid ink is spent, the hatched stretch is still to pay.
        Canvas(Modifier.fillMaxWidth().padding(top=18.dp,bottom=14.dp).height(9.dp).testTag("cover-measure")) {
            val y=size.height/2;val spent=size.width*f.share(f.spent);val pending=(size.width*f.share(f.pending)).coerceAtMost(size.width-spent)
            drawLine(t.line,Offset(0f,y),Offset(size.width,y),1.dp.toPx())
            for(i in 0..4)drawLine(t.line,Offset(size.width*i/4,0f),Offset(size.width*i/4,size.height),1.dp.toPx())
            drawLine(if(f.over)t.warm else t.ink,Offset(0f,y),Offset(spent,y),4.dp.toPx())
            var x=spent+2.dp.toPx();while(x<spent+pending){drawLine(t.warm,Offset(x,y+3.dp.toPx()),Offset(x+3.dp.toPx(),y-3.dp.toPx()),1.2.dp.toPx());x+=4.dp.toPx()}
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            CoverFigure(word("已花","支出"),f.money(f.spent),"cover-spent",Modifier.weight(1f),t.ink)
            CoverFigure(word("待付",keepTogether("支払い")+keepTogether("待ち")),f.pendingText,"cover-pending",Modifier.weight(1f),t.warm,reserve=f.reserve)
            CoverFigure(word("预算","予算"),f.money(f.limit),"cover-limit",Modifier.weight(1f))
        }
        FlowRow(Modifier.fillMaxWidth().padding(top=15.dp).drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(top=11.dp,bottom=13.dp),horizontalArrangement=Arrangement.SpaceBetween) {
            YText(f.daily,t.type.body,Modifier.padding(end=10.dp).testTag("cover-daily"),lineHeightMultiplier=1.5f)
            YText(f.today,t.type.body,Modifier.testTag("cover-today"),color=t.muted,lineHeightMultiplier=1.5f)
        }
        CoverRule(t.ink)
    }
}

@Composable private fun JournalCover(f:CoverFacts,onBudget:()->Unit) {
    val t=LocalYohaku.current
    val narrow=LocalConfiguration.current.screenWidthDp<=360
    Box(Modifier.fillMaxWidth().rotate(-.6f).background(Color(0xfffff8e7)).border(1.dp,t.line).padding(1.dp)) {
        Canvas(Modifier.matchParentSize()){var y=size.height;while(y>0){drawLine(Color(0x15718695),Offset(0f,y),Offset(size.width,y),1.dp.toPx());y-=32.dp.toPx()}}
        Box(Modifier.align(Alignment.TopCenter).offset(y=(-8).dp).size(88.dp,17.dp).rotate(-3f).background(Color(0x80d6bf86)))
        Column(Modifier.padding(horizontal=if(narrow)10.dp else 18.dp).padding(top=24.dp,bottom=18.dp)) {
            // The month is worked out like a sum in the margin of a diary.
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(if(narrow)3.dp else 6.dp)) {
                CoverFigure(word("预算","予算"),f.money(f.limit),"cover-limit",Modifier.weight(1f))
                YText("−",19,color=t.warm,lineHeightMultiplier=1.3f)
                CoverFigure(word("已花","支出"),f.money(f.spent),"cover-spent",Modifier.weight(1f))
                YText("−",19,color=t.warm,lineHeightMultiplier=1.3f)
                // The two minus signs leave less room here than on the other covers.
                val payment=if(narrow||LocalDensity.current.fontScale>1.1f)"支払" else "支払い"
                CoverFigure(word("待付",keepTogether(payment)+keepTogether("待ち")),f.pendingText,"cover-pending",Modifier.weight(1f),reserve=f.reserve)
            }
            Canvas(Modifier.fillMaxWidth().padding(top=9.dp).height(5.dp)) {
                drawLine(t.accent,Offset(0f,1.dp.toPx()),Offset(size.width,2.dp.toPx()),1.4.dp.toPx());drawLine(t.accent.copy(alpha=.5f),Offset(4.dp.toPx(),size.height),Offset(size.width,size.height-1.dp.toPx()),1.dp.toPx())
            }
            CoverHeadline(f,t.warm,onBudget,Modifier.fillMaxWidth().padding(top=13.dp)){Box(Modifier.rotate(-1.5f)){CoverMoney(f,if(narrow)44 else 53)}}
            Spacer(Modifier.height(12.dp))
            CoverRule(t.line,dashed=true)
            YText(f.daily,t.type.body+1,Modifier.padding(top=11.dp).testTag("cover-daily"),color=t.accent,lineHeightMultiplier=1.5f)
            YText(f.today,t.type.body,Modifier.testTag("cover-today"),color=t.muted,lineHeightMultiplier=1.5f)
        }
    }
}

@Composable private fun ObjectsCover(f:CoverFacts,onBudget:()->Unit) {
    val t=LocalYohaku.current
    val narrow=LocalConfiguration.current.screenWidthDp<=360
    val shape=RoundedCornerShape(25.dp,25.dp,53.dp,37.dp)
    Box(Modifier.fillMaxWidth().padding(top=6.dp).drawBehind{
        val outline=shape.createOutline(size,layoutDirection,this);val drop=5.dp.toPx()
        withTransform({translate(0f,drop)}){drawOutline(outline,Color(0x2cc5a06e))}
    }) {
        Column(Modifier.fillMaxWidth().clip(shape).background(Color(0xfff6e8cd)).drawBehind {
            // The purse is as full as the month's money: full at the start, empty when it is gone.
            val level=size.height*(1f-(if(f.over)0f else f.share(f.left)))
            val wave=Path().apply{moveTo(0f,level);cubicTo(size.width*.3f,level-9.dp.toPx(),size.width*.62f,level+9.dp.toPx(),size.width,level-3.dp.toPx());lineTo(size.width,size.height);lineTo(0f,size.height);close()}
            drawPath(wave,Color(0xffe9d0a2))
        }.border(1.dp,Color(0xffdfc395),shape).padding(horizontal=if(narrow)14.dp else 21.dp).padding(top=30.dp,bottom=24.dp)) {
            CoverHeadline(f,Color(0xff6d4d2c),onBudget,Modifier.fillMaxWidth()){CoverMoney(f,if(narrow)42 else 51)}
            YText(f.daily,t.type.body+1,Modifier.padding(top=4.dp).testTag("cover-daily"),color=Color(0xff653f2c),lineHeightMultiplier=1.5f)
            YText(f.today,t.type.body,Modifier.testTag("cover-today"),color=Color(0xff6d4d2c),lineHeightMultiplier=1.5f)
            Row(Modifier.fillMaxWidth().padding(top=17.dp).height(IntrinsicSize.Max),horizontalArrangement=Arrangement.spacedBy(if(narrow)5.dp else 8.dp)) {
                listOf(Triple(word("已花","支出"),f.money(f.spent),"cover-spent"),Triple(word("待付",keepTogether("支払い")+keepTogether("待ち")),f.pendingText,"cover-pending"),Triple(word("预算","予算"),f.money(f.limit),"cover-limit")).forEach{(label,value,tag)->
                    CoverFigure(label,value,tag,Modifier.weight(1f).background(Color(0xfffcf2dc),RoundedCornerShape(10.dp,10.dp,17.dp,12.dp)).padding(horizontal=6.dp,vertical=10.dp),color=Color(0xff7a4427),reserve=if(tag=="cover-pending")f.reserve else null)
                }
            }
        }
        // The purse's clasp.
        Row(Modifier.align(Alignment.TopCenter).offset(y=(-6).dp)){Box(Modifier.fillMaxWidth(.66f).height(14.dp).background(Color(0xffbd9368),RoundedCornerShape(6.dp)),contentAlignment=Alignment.Center){Box(Modifier.size(17.dp,8.dp).background(Color(0xffe2c08f),RoundedCornerShape(4.dp)))}}
    }
}

@Composable private fun CoverMoney(f:CoverFacts,size:Int) {
    val t=LocalYohaku.current
    val money=Money(f.currency,f.left)
    val ink=if(f.over)t.warm else if(t.id=="journal")t.accent else if(t.id=="objects")Color(0xff8e4826) else t.ink
    val prefix=(if(f.unknown)word("约 ","約 ")else "")+if(f.currency==Currency.JPY)money.displayPrefix else f.currency.name+" "
    val digits=if(f.currency==Currency.JPY)money.magnitudeDigits()else money.digits()
    // One line at any length: the figure shrinks instead of breaking between digits, until its smaller prefix reaches the minimum text size.
    val shown=androidx.compose.ui.text.buildAnnotatedString {
        pushStyle(androidx.compose.ui.text.SpanStyle(fontSize=.44f.em,letterSpacing=0.sp));append(prefix);pop();append(digits)
    }
    androidx.compose.foundation.text.BasicText(shown,Modifier.fillMaxWidth().height(with(LocalDensity.current){(size*1.35f).sp.toDp()}).wrapContentHeight(Alignment.CenterVertically).testTag("cover-main-money"),
        style=androidx.compose.ui.text.TextStyle(color=ink,fontFamily=t.number,letterSpacing=(-1.5f).sp),maxLines=1,
        autoSize=androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize=(MIN_TEXT_SP/.44f).sp,maxFontSize=size.sp))
}
@Composable private fun CoverRule(color:Color,width:Int=1,dashed:Boolean=false) {
    Canvas(Modifier.fillMaxWidth().height(width.dp)){drawLine(color,Offset.Zero,Offset(size.width,0f),width.dp.toPx(),pathEffect=if(dashed)paperDash()else null)}
}

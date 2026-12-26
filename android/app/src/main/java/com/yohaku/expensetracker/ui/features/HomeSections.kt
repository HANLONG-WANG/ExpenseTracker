package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.OccurrenceEntity
import com.yohaku.expensetracker.data.repository.BudgetHeadline
import com.yohaku.expensetracker.data.repository.pendingLabel
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Spending outside the budget; shown only when there is some, so it never repeats the cover's figure. */
@Composable internal fun HomeSpendContext(independent:String,onOpen:()->Unit){
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=paperDash())}.padding(vertical=9.dp)
        "objects"->Modifier.background(Color(0xfff0e6d3),RoundedCornerShape(14.dp)).padding(horizontal=15.dp,vertical=11.dp)
        else->Modifier.padding(vertical=5.dp)
    }
    Row(Modifier.fillMaxWidth().testTag("home-spend-context").clickable(role=Role.Button,onClick=onOpen).then(frame),verticalAlignment=Alignment.CenterVertically){
        YText(word("另有 $independent 不计入预算","予算外の支出 $independent"),t.type.body,Modifier.weight(1f),color=t.muted,lineHeightMultiplier=1.5f)
        YIcon("arrow",Modifier.size(15.dp),t.muted)
    }
}

/** What the plans still to pay are made of. Costs without an amount are named and lead to where the amount is filled in. */
@Composable internal fun HomeReserve(currency:Currency,budget:BudgetHeadline,activityMinor:Long,unknown:List<OccurrenceEntity>,open:Boolean,onToggle:()->Unit,onFill:(OccurrenceEntity)->Unit,onRecurring:()->Unit) {
    val t=LocalYohaku.current
    fun money(value:Long)=Money(currency,value).display()
    @Composable fun pending(o:OccurrenceEntity,more:Int=0) {
        val line=when(t.id){
            "objects"->Modifier.background(t.soft,RoundedCornerShape(13.dp)).padding(horizontal=12.dp)
            "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=paperDash())}
            else->Modifier
        }
        Row(Modifier.fillMaxWidth().then(line),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f).testTag("home-fill-amount-${o.id}").clickable(role=Role.Button){onFill(o)}.heightIn(min=44.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                YText(monthDay(o.scheduledDate)+" "+o.name,t.type.body,Modifier.weight(1f),lineHeightMultiplier=1.5f)
                YText(word("补金额","金額を入力"),t.type.body,color=t.warm,lineHeightMultiplier=1.5f)
                if(more==0)YIcon("arrow",Modifier.size(15.dp),t.warm)
            }
            if(more>0)YLink(word("另 $more 笔","ほか $more 件"),onToggle,Modifier.testTag("home-reserve-more"))
        }
    }
    val details=@Composable {
        RecordFacts(listOfNotNull(word("固定支出","固定費") to pendingLabel(currency,budget.knownReserveMinor-activityMinor,budget.unknownCount,LocalLanguage.current=="ja"),
            if(activityMinor>0)word("活动预留","シーンの確保分") to money(activityMinor)else null),audit=true)
        unknown.forEach{pending(it)}
        YLink(word("固定支出","固定費"),onRecurring,Modifier.testTag("home-open-recurring"),arrow=true)
    }
    if(!open&&unknown.isEmpty()&&budget.limitMinor!=null)return
    Column(Modifier.fillMaxWidth().testTag("home-reserve"),verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(budget.limitMinor==null)YDisclosure(word("待付","支払い待ち"),open,onToggle,
            summary=pendingLabel(currency,budget.knownReserveMinor,budget.unknownCount,LocalLanguage.current=="ja"),toggleTag="home-reserve-toggle"){details()}
        else if(open)details()
        if(!open&&unknown.isNotEmpty())pending(unknown.first(),unknown.size-1)
    }
}

/** Fixed costs whose day has come. They never book themselves, so the page says so next to the button that does it. */
@Composable internal fun HomeDueOccurrences(due:List<OccurrenceEntity>,onConfirm:(OccurrenceEntity)->Unit,onFill:(OccurrenceEntity)->Unit) {
    if(due.isEmpty())return
    val t=LocalYohaku.current
    var all by rememberSaveable(due.first().bookId){mutableStateOf(false)}
    val shown=if(all)due else due.take(3)
    Column(Modifier.fillMaxWidth().testTag("home-due"),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 0.dp)) {
        FlowRow(Modifier.fillMaxWidth().padding(bottom=4.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            YText(word("到期的固定支出","期日になった固定費"),t.type.body+1)
            YText(word("确认后才会记账","確認するまで記録されません"),t.type.label,color=t.warm)
        }
        shown.forEach{o->
            val frame=if(t.id=="objects")Modifier.background(t.surface,RoundedCornerShape(13.dp)).border(1.dp,Color(0xffead6b8),RoundedCornerShape(13.dp)).padding(horizontal=13.dp,vertical=9.dp)
                else Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(t.id=="journal")paperDash()else null)}.padding(vertical=9.dp)
            Row(Modifier.fillMaxWidth().testTag("home-due-${o.id}").then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText(monthDay(o.scheduledDate),t.type.body,color=t.muted,number=true,lineHeightMultiplier=1.5f)
                Column(Modifier.weight(1f)) {
                    YText(o.name,t.type.body+1,lineHeightMultiplier=1.4f)
                    o.amountMinor?.let{YText((if(o.estimated)"≈ "else "")+Money(Currency.valueOf(o.currency),it).display(),t.type.body,number=true,color=t.muted,lineHeightMultiplier=1.4f)}
                    if(o.baseMinor==null)YLink(word("金额未定 · 补金额","金額未定・入力"),{onFill(o)},Modifier.testTag("home-fill-amount-${o.id}"),arrow=true)
                }
                YButton(word("确认付款","支払いを確認"),{onConfirm(o)},Modifier.testTag("home-due-confirm-${o.id}"),inline=true)
            }
        }
        if(due.size>3)YLink(if(all)word("收起","折りたたむ")else word("查看全部 ${due.size} 项","全 ${due.size} 件を見る"),{all=!all},Modifier.testTag("home-due-all"))
    }
}

/** Money in the accounts today, one line per currency; the whole note opens the accounts. */
@Composable internal fun HomeCashNote(amounts:List<Money>,onOpen:()->Unit){
    val t=LocalYohaku.current;val paper=t.id=="journal";val objects=t.id=="objects"
    val frame=when(t.id) {
        "journal"->Modifier.rotate(.3f).background(Color(0xfff8f2df)).drawBehind{drawRect(t.line,style=Stroke(1.dp.toPx(),pathEffect=paperDash()))}.padding(horizontal=19.dp,vertical=14.dp)
        "objects"->Modifier.drawBehind{drawRoundRect(Color(0x22b1b895),topLeft=Offset(0f,3.dp.toPx()),size=size,cornerRadius=CornerRadius(16.dp.toPx()))}.background(Color(0xffe8e9d9),RoundedCornerShape(16.dp)).padding(horizontal=20.dp,vertical=15.dp)
        else->Modifier.background(t.soft).drawBehind{drawLine(t.ink,Offset(1.dp.toPx(),0f),Offset(1.dp.toPx(),size.height),2.dp.toPx())}.padding(horizontal=17.dp,vertical=14.dp)
    }
    Row(Modifier.fillMaxWidth().testTag("home-cash-note").clickable(role=Role.Button,onClick=onOpen).then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Column(Modifier.weight(1f)) {
            if(amounts.isEmpty())YText("—",26,number=true)
            amounts.forEach{amount->Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                YText(amount.currency.name,t.type.label,Modifier.widthIn(min=32.dp),color=if(objects)Color(0xff58633b)else t.muted,letterSpacing=if(paper)0f else .8f)
                YText(amount.display(),if(paper)29 else 26,number=true,lineHeightMultiplier=1.4f)
            }}
        }
        YIcon("arrow",Modifier.size(17.dp),t.accent)
    }
}

internal fun monthDay(date:String)=java.time.LocalDate.parse(date).let{"${it.monthValue}/${it.dayOfMonth}"}

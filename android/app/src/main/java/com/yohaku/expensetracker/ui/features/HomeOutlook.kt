package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate

private class Todo(val mark:String,val icon:String,val text:String,val tag:String,val warning:Boolean=false,val check:Boolean=false,val onClick:()->Unit)

/** Three tasks at first, with the full list available without leaving the home page. */
@Composable internal fun HomeTodo(s:BookSnapshot,vm:AppViewModel,today:LocalDate,read:FinancialOutlookRead,onResume:()->Unit,onRisk:(String)->Unit,onBudget:()->Unit,onAttention:(FinancialAttention)->Unit,onDeadline:(String,String)->Unit,onImportant:()->Unit) {
    val issues=(read as? FinancialOutlookRead.Ready)?.let{homeWarnings(s,it,vm.repository.clock.instant(),today,onRisk,onBudget,onAttention,onDeadline)}.orEmpty()
    val rows=listOfNotNull(
        s.draft?.let{Todo(word("草稿","下書き"),"edit",word("未保存：","未保存：")+homeDraftText(s,it),"home-resume-draft",onClick=onResume)},
        statementTodo(vm,today))+issues
    if(rows.isEmpty()){
        YLink(word("重要事项","大事なこと"),onImportant,Modifier.testTag("home-reminders"),arrow=true)
        return
    }
    var all by rememberSaveable(s.book.id){mutableStateOf(false)}
    val shown=if(all)rows else rows.take(3)
    ThemeSection(word("待办","やること"),word("重要事项","大事なこと"),onImportant,linkTag="home-important")
    Column(Modifier.fillMaxWidth().testTag("home-todo"),verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="objects")8.dp else 0.dp)){
        shown.forEach{TodoRow(it)}
        if(rows.size>3){
            val count=rows.count{it.check}
            val checks=if(count==0)""else word(" · $count 项待核对","・要確認 $count 件")
            YLink(if(all)word("收起","折りたたむ")else word("查看全部 ${rows.size} 项","全 ${rows.size} 件を見る")+checks,{all=!all},Modifier.testTag("home-todo-all"))
        }
    }
}

@Composable private fun statementTodo(vm:AppViewModel,today:LocalDate):Todo? {
    val book=statementPeriodBook(vm,today) ?: return null
    val due=book.reminders.ifEmpty{return null}
    val accounts=due.distinctBy{it.accountId}
    val names=accounts.take(2).joinToString("、"){period->book.evidence.snapshot.accounts.first{it.id==period.accountId}.name}
    val more=if(accounts.size>2)word(" 等 ${accounts.size} 户"," ほか ${accounts.size-2} 口座")else ""
    return Todo(word("核对","照合"),"checklist",names+more+word(" · ${due.size} 期待核"," ・未照合 ${due.size} 期"),"home-statement-due"){vm.openStatementPeriod(due.first().target())}
}

/** Prioritize each currency's earliest and largest gaps without dropping any account from the full list. */
internal data class HomeShortage(val risk:CashAccountRisk,val maximum:Boolean=false,val sameAccount:Boolean=false)
internal fun homeShortages(risks:List<CashAccountRisk>):List<HomeShortage> {
    val shortages=risks.filter{it.firstRiskDate!=null}
    val priority=shortages.groupBy{it.opening.account.currency}.values.flatMap{group->
        val first=group.first()
        val largest=group.filter{(it.maximumGapMinor?:0)>0}.maxByOrNull{it.maximumGapMinor!!}
        val maximum=largest?.takeUnless{it===first&&it.maximumGapMinor==it.firstGapMinor}
        listOfNotNull(HomeShortage(first),maximum?.let{HomeShortage(it,maximum=true,sameAccount=it===first)})
    }
    val listed=priority.map{it.risk.opening.account.id}.toSet()
    return priority+shortages.filterNot{it.opening.account.id in listed}.map{HomeShortage(it)}
}

/** Everything the important-items page holds besides payments and fixed costs, which have their own places on this page. */
@Composable private fun homeWarnings(s:BookSnapshot,ready:FinancialOutlookRead.Ready,now:java.time.Instant,today:LocalDate,onRisk:(String)->Unit,onBudget:()->Unit,onAttention:(FinancialAttention)->Unit,onDeadline:(String,String)->Unit):List<Todo> {
    val mark=word("重要","重要")
    val shortages=homeShortages(ready.risks).map{row->
        val risk=row.risk;val a=risk.opening.account
        if(row.maximum){
            val amount=outlookAmount(a.currency,risk.maximumGapMinor,risk.estimated)
            val date=monthDay(requireNotNull(risk.maximumGapDate))
            Todo(word("最大","最大"),"wallet",word("${a.name} $date 最多差 $amount","${a.name} $date 最大 $amount 不足"),if(row.sameAccount)"cash-risk-max-${a.id}"else "cash-risk-open-${a.id}",true){onRisk(a.id)}
        }else{
            val gap=outlookAmount(a.currency,risk.firstGapMinor,risk.firstGapEstimated);val day=monthDay(requireNotNull(risk.firstRiskDate))
            Todo(word("缺口","不足"),"wallet",if(risk.opening.actualMinor<0)word("${a.name} 余额为负，差 $gap","${a.name} 残高がマイナス・$gap 不足")else word("${a.name} $day 起差 $gap","${a.name} $day から $gap 不足"),"cash-risk-open-${a.id}",true){onRisk(a.id)}
        }
    }
    val tight=ready.risks.filter{it.firstRiskDate==null&&it.currentGapMinor?.let{n->n>0}==true}.map{risk->
        val a=risk.opening.account;val gap=outlookAmount(a.currency,risk.currentGapMinor,risk.nextNeedEstimated)
        Todo(word("缺口","不足"),"wallet",word("${a.name} 最近扣款比余额多 $gap","${a.name} 直近の引落が残高より $gap 多い"),"cash-risk-open-${a.id}",true){onRisk(a.id)}
    }
    val deadlines=ready.deadlines.map{row->
        val d=row.deadline;val expired=now>d.instant();val name="${row.accountName} · ${financeLabel(d.changeType.name)}"
        Todo(word("期限","期限"),"bell",if(expired)word("$name 变更期限已过","${name}の変更締切を経過")else word("$name 变更截止 ${monthDay(d.date)} ","${name}の変更締切 ${monthDay(d.date)} ")+deadlineTime(d),"home-deadline-${d.billId}-${d.changeType.name}",expired){onDeadline(row.accountId,row.billDate.take(7))}
    }
    val unknown=ready.risks.filter{it.firstRiskDate==null&&it.currentGapMinor?.let{n->n>0}!=true&&it.incompleteDate!=null&&!ready.repeatsItem(it)}.map{risk->
        val a=risk.opening.account;val day=monthDay(risk.incompleteDate!!)
        Todo(mark,"wallet",word("${a.name} $day 起余额未知","${a.name} $day 以降の残高は不明"),"cash-risk-open-${a.id}"){onRisk(a.id)}
    }
    // The pending amount block above lists this month's fixed costs without an amount, each with its own way to fill it in.
    val filling=s.budgetPending(today.toString().take(7)).filter{it.baseMinor==null}.map{it.recurrenceId}.toSet()
    val pace=ready.pace
    val over=pace.actualOverMinor?.let{it>0}==true
    val budget=if(over||pace.projectedOverMinor?.let{it>0}==true){
        val amount=outlookAmount(s.book.currency,if(over)pace.actualOverMinor else pace.projectedOverMinor)
        listOf(Todo(word("预算","予算"),"chart",if(over)word("本月已超 $amount","今月 $amount 超過")else word("月底预计超 $amount","月末に $amount 超過見込み"),"home-budget-risk",true,onClick=onBudget))
    }else if(pace.limitMinor!=null&&pace.projectedMinor==null&&filling.isEmpty())listOf(Todo(word("预算","予算"),"chart",word("本月预算无法判断","今月の予算を判定できません"),"home-budget-risk",onClick=onBudget))else emptyList()
    val attention=ready.attentionItems.filterNot{it.reason=="UNKNOWN_AMOUNT"&&it.recurrenceId in filling}.merged().map{item->
        val name=if(item.recurrenceId!=null||item.kind=="RESERVE")attentionSubject(s,item)else listOfNotNull(s.accounts.firstOrNull{it.id==item.accountId}?.name,item.scheduledDate?.let{monthDay(it)}).joinToString(" ")
        Todo(mark,"bell",(if(name.isEmpty())""else "$name · ")+attentionLabel(item.reason),"outlook-attention-${item.id}",check=true){onAttention(item)}
    }
    return shortages+budget+tight+deadlines+unknown+attention
}

/** Enough to recognise the unsaved record: what it was for and how much. */
@Composable internal fun homeDraftText(s:BookSnapshot,d:EntryDraft):String {
    val name=d.merchant.ifBlank{d.categoryId?.let{s.path(it)}.orEmpty()}.ifBlank{entryKindName(d.kind)}
    val currency=d.originalCurrency?:s.accounts.firstOrNull{it.id==d.accountId}?.let{Currency.valueOf(it.currency)}?:Currency.valueOf(s.book.currency)
    val amount=d.amount.takeIf{it.isNotBlank()}?.let{raw->raw.toBigDecimalOrNull()?.let{runCatching{Money.parse(raw,currency).display()}.getOrNull()}?:raw}
    return listOfNotNull(name,amount).joinToString(" ")
}

/** A column mark between hairlines, a red-pen stamp on a dashed line, a labelled tray. */
@Composable private fun TodoRow(todo:Todo) {
    val t=LocalYohaku.current
    val color=if(!todo.warning)t.ink else if(t.id=="objects")Color(0xff953c28)else t.warm
    @Composable fun RowScope.content() {
        WholeWords(todo.text,Modifier.weight(1f)){shown,quiet,onLayout->YText(shown,t.type.body+if(t.id=="journal")0 else 1,quiet,color=color,lineHeightMultiplier=1.45f,onTextLayout=onLayout)}
        YIcon("arrow",Modifier.size(15.dp),color)
    }
    val base=Modifier.fillMaxWidth().testTag(todo.tag).clickable(role=Role.Button,onClick=todo.onClick)
    when(t.id) {
        "magazine"->Row(base.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            YText(todo.mark,t.type.label,Modifier.background(if(todo.warning)t.warm else t.ink).padding(horizontal=6.dp,vertical=2.dp),color=t.surface,letterSpacing=1f,lineHeightMultiplier=1.35f);content()
        }
        "journal"->Row(base.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=paperDash())}.padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            val ink=if(todo.warning)t.warm else t.accent
            YText(todo.mark,t.type.label,Modifier.rotate(-6f).border(1.dp,ink,RoundedCornerShape(3.dp)).padding(horizontal=6.dp,vertical=1.dp),color=ink,lineHeightMultiplier=1.35f);content()
        }
        else->Row(base.background(if(todo.warning)Color(0xfff6dfc6)else t.soft,RoundedCornerShape(14.dp)).padding(horizontal=11.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)) {
            Box(Modifier.size(28.dp).background(if(todo.warning)Color(0xffb97550)else Color(0xfffffaf0),RoundedCornerShape(9.dp)),contentAlignment=Alignment.Center){YIcon(todo.icon,Modifier.size(17.dp),if(todo.warning)Color(0xfffff6e3)else t.accent)};content()
        }
    }
}

/** The next debits, then where to see the rest. Fixed costs already due are listed above with their confirm button. */
@Composable internal fun HomePayments(s:BookSnapshot,read:FinancialOutlookRead,today:LocalDate,onRetry:()->Unit,onCalendar:()->Unit,onItem:(CashTimelineItem)->Unit,onGroup:(OutlookRow.Group)->Unit) {
    ThemeSection(word("接下来的付款","これからのお支払い"),word("日历","カレンダー"),onCalendar,linkTag="home-calendar")
    when(read) {
        FinancialOutlookRead.Loading->YProgress()
        is FinancialOutlookRead.Failure->ReadFailure(word("资金资料读取失败","資金情報を読み込めません"),read.message,onRetry)
        is FinancialOutlookRead.Ready->{
            val unpriced=s.budgetPending(today.toString().take(7)).filter{it.baseMinor==null}.map{it.id}.toSet()
            val groups=read.timeline.upcomingPaymentGroups{it.kind=="RECURRENCE"&&it.sourceId in unpriced||
                it.kind in setOf("RECURRENCE","CARD_RECURRENCE")&&it.scheduledDate<=today.toString()}
            if(groups.isEmpty())YEmpty(word("90 天内没有已知付款","90日以内の支払い予定はありません"),inline=true)
            val homeCard=LocalYohaku.current.id=="objects"
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(homeCard)8.dp else 0.dp)) {
                groups.forEach{g->
                    val item=g.funding.singleOrNull()
                    val total=read.originalTotals[g.key.sourceId to g.key.scheduledDate]
                    val stale=g.funding.firstOrNull{it.issue=="STALE_PLAN"}
                    if(stale!=null || item==null || item.kind=="BILL_GROUP" || item.kind=="BILL" && total!=null)
                        PaymentGroupRow(g,s,{if(stale!=null)onItem(stale)else onGroup(g)},last=g===groups.last(),sourceTotal=total,homeCard=homeCard,
                            onRepay=if(stale!=null&&g.key.scheduledDate<=read.timeline.asOf)({onGroup(g)})else null)
                    else ScheduledCashRow(item,s,{onItem(item)},g===groups.last(),homeCard=homeCard,title=if(item.kind=="BILL")s.accounts.first{it.id==item.sourceId}.name+" · "+item.displayName() else item.displayName())
                }
            }
        }
    }
}

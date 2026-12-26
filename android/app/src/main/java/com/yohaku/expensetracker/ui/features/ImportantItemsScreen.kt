package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun ImportantItemsScreen(s:BookSnapshot,vm:AppViewModel,onItem:(CashTimelineItem)->Unit,onDebit:(List<CashTimelineItem>)->Unit,
    onDeadline:(String,String)->Unit,onRisk:(String)->Unit,onAttention:(FinancialAttention)->Unit,onForecast:()->Unit,onBudget:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    var attempt by remember{mutableIntStateOf(0)}
    val read by rememberFinancialOutlook(s,vm,today.plusDays(90),attempt)
    val statements=statementPeriodBook(vm,today)
    val unrecorded=remember(statements){statements?.let{it.evidence.unrecordedRows(it.reminders)}.orEmpty().associateBy{"unrecorded:"+it.period.accountId}}
    YPageHeader(pageName("reminders"),action={YIconButton("bell",word("提醒设置","通知の設定"),{vm.navigate("notification-settings")},Modifier.testTag("important-settings"))})
    when(val value=read) {
        FinancialOutlookRead.Loading->YProgress()
        is FinancialOutlookRead.Failure->ReadFailure(word("资金资料读取失败","資金情報を読み込めません"),value.message){attempt++}
        is FinancialOutlookRead.Ready->{
            YText(word("未来 90 天","今後 90 日"),LocalYohaku.current.type.body,color=LocalYohaku.current.muted)
            val payments=value.payments.filter{it.item.needsFunding}.billGroups()
            val recurring=value.payments.recurringRows()
            val risks=value.risks.filter{it.needsAttention&&!value.repeatsItem(it)}
            val pace=value.pace
            val overBudget=pace.actualOverMinor?.let{it>0}==true
            // A fixed cost without an amount says itself what it does to the budget.
            val unpriced=if(overBudget||pace.limitMinor==null||pace.projectedMinor!=null)emptySet()else s.budgetPending(today.toString().take(7)).filter{it.baseMinor==null}.map{it.recurrenceId}.toSet()
            fun blocksBudget(p:ImportantPayment)=p.outstandingMinor==null&&p.item.recurrenceId in unpriced
            val budgetRisk=overBudget||pace.projectedOverMinor?.let{it>0}==true||pace.limitMinor!=null&&pace.projectedMinor==null&&recurring.none{blocksBudget(it.payment)}
            val attention=(unrecorded.map{(id,rows)->FinancialAttention(id,"STATEMENT",rows.period.accountId,id,"STATEMENT_ROWS_UNRECORDED",count=rows.count)}+
                value.attentionItems.besides(payments.flatMap{it.payments}+value.payments.filter{it.item.recurrenceId!=null}).merged()).bySeverity()
            if(statements!=null&&payments.isEmpty()&&recurring.isEmpty()&&value.deadlines.isEmpty()&&risks.isEmpty()&&!budgetRisk&&attention.isEmpty())
                Box(Modifier.testTag("important-empty")){YEmpty(word("目前没有未完成事项","未完了の予定はありません"))}
            // These rows name the paying account themselves.
            @Composable fun unknownFrom(items:List<CashTimelineItem>)=value.unknownBalances(items).minOfOrNull{it.date}?.let{word("${monthDay(it)} 起余额未知","${monthDay(it)} 以降の残高は不明")}
            @Composable fun recurringEvents() {
                recurring.forEach{row->
                    val payment=row.payment;val item=payment.item
                    val issue=item.issue?.takeIf{it!="UNKNOWN_AMOUNT"}?.let{cashIssue(it)}
                    ImportantEvent(item.scheduledDate,item.name+if(row.count>1)word(" · ${row.count} 期"," · ${row.count} 回")else "",s.accounts.firstOrNull{it.id==item.accountId}?.name?:word("付款账户未定","引落口座未定"),
                        payment.outstandingMinor?.let{outlookAmount(item.currency,it,item.estimated)},listOfNotNull(issue,word("本月预算因此无法判断","今月の予算を判定できません").takeIf{blocksBudget(payment)},unknownFrom(row.items)).joinToString(" · "),
                        "important-payment-${item.id}",{onItem(item)},overdue=item.overdueAsOf(value.timeline.asOf),last=row===recurring.last())
                }
            }
            if(payments.isNotEmpty()) {
                ThemeSection(word("待还款","返済予定"))
                payments.forEach{group->
                    val item=group.item
                    val bank=s.accounts.firstOrNull{it.id==item.accountId}?.name?:word("付款账户未定","引落口座未定")
                    val amount=group.outstandingMinor?.let{outlookAmount(item.currency,it,group.hasUnconfirmed)}
                    val cash=outlookAmount(item.currency,group.cashRequiredMinor,group.cashEstimated)
                    val detail=listOfNotNull(word("还要准备 $cash","必要額 $cash").takeIf{cash!=amount},
                        word("${group.confirmedCount} 笔已确认","確定 ${group.confirmedCount} 件").takeIf{group.confirmedCount>0},
                        word("${group.predictedCount} 笔为预测","予測 ${group.predictedCount} 件").takeIf{group.predictedCount>0}).joinToString(" · ")
                    val name=s.accounts.first{it.id==item.sourceId}.name+
                        if(group.count>1)word(" · ${group.count}笔"," · ${group.count}件")else""
                    val members=group.payments.map{it.item}
                    val stale=members.firstOrNull{it.issue=="STALE_PLAN"}
                    val overdue=item.scheduledDate<value.timeline.asOf
                    ImportantEvent(item.scheduledDate,name,bank,amount,
                        (listOf(detail)+group.issues.map{issue->cashIssue(issue)}+listOfNotNull(unknownFrom(members))).joinToString(" · "),
                        "important-payment-bill:${group.key.stableKey}",{
                            if(stale!=null)onItem(stale)else if(group.count==1)onItem(item)else onDebit(members)
                        },
                        overdue=overdue,last=group===payments.last()) {
                        if(stale!=null&&item.scheduledDate<=value.timeline.asOf)PaymentGroupCheck(group.key,overdue){onDebit(members)}
                    }
                }
            }
            if(value.deadlines.isNotEmpty()) {
                ThemeSection(word("付款变更期限","支払方法の変更締切"))
                value.deadlines.forEach{row->val d=row.deadline;val expired=vm.repository.clock.instant()>d.instant()
                    ImportantEvent(d.date,row.accountName+" · "+financeLabel(d.changeType.name),
                        deadlineTime(d)+" · "+row.planName,
                        Money(Currency.valueOf(row.currency),row.outstandingMinor).display(),
                        if(expired)word("期限已过，请核对平台实际受理结果。","締切経過。返済先の実際の受付結果を確認してください。")else "",
                        "important-deadline-${d.billId}-${d.changeType.name}",{onDeadline(row.accountId,row.billDate.take(7))},overdue=expired,last=row===value.deadlines.last())
                }
            }
            if(recurring.isNotEmpty()) {ThemeSection(word("待确认的固定支出","未確認の固定費"));recurringEvents()}
            if(budgetRisk) {
                ThemeSection(word("预算风险","予算リスク"))
                val actual=overBudget
                val incomplete=!actual&&pace.projectedMinor==null
                ImportantEvent(null,if(actual)word("本月预算已超出","今月の予算を超過")else if(incomplete)word("本月预算无法判断","今月の予算を判定できません")else word("按现在的花法会超预算","このペースで予算超過の見込み"),
                    if(incomplete)word("有金额待补","未入力の金額があります")else "",
                    if(incomplete)null else outlookAmount(s.book.currency,if(actual)pace.actualOverMinor else pace.projectedOverMinor,!actual),"","important-budget",onBudget,last=true,warning=!incomplete,showMissing=false)
            }
            if(risks.isNotEmpty()) {
                ThemeSection(word("资金","資金"),word("未来资金","今後の資金"),onForecast,linkTag="important-forecast")
                risks.forEach{risk->
                    val id=risk.opening.account.id
                    CashRiskCard(risk,Modifier.testTag("important-risk-$id").clickable(role=Role.Button){onRisk(id)})
                }
            }
            FinancialAttentionList(s,value,{item->unrecorded[item.id]?.let{vm.openStatementPeriod(it.period.target())}?:onAttention(item)},items=attention,accountCards=false)
        }
    }
}

/** The hour on this phone's clock, or with its zone when the issuer keeps another one. */
@Composable internal fun deadlineTime(d:com.yohaku.expensetracker.domain.finance.ChangeDeadline)=if(d.zoneId==java.time.ZoneId.systemDefault().id)word("${d.time.take(5)} 前","${d.time.take(5)} まで")else FinancialDisplayFacts.localTime(java.time.LocalDateTime.parse(d.date+"T"+d.time),d.zoneId,LocalLanguage.current)

/** Day, what, how much; the account sits below. A missing amount and a passed date are marked, anything else only when it is a fact to act on. */
@Composable private fun ImportantEvent(date:String?,title:String,subtitle:String,amount:String?,note:String,tag:String,onClick:()->Unit,overdue:Boolean=false,last:Boolean=false,warning:Boolean=overdue||amount==null,showMissing:Boolean=true,action:@Composable ()->Unit={}) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val density=LocalDensity.current
    val compact=with(density){LocalWindowInfo.current.containerSize.width.toDp()<=360.dp}||density.fontScale>1.1f
    val shape=RoundedCornerShape(12.dp)
    val frame=if(objects)Modifier.background(Color(0xfffff9eb),shape).border(1.dp,t.line,shape).padding(horizontal=13.dp,vertical=13.dp)
        else Modifier.drawBehind{if(journal||!last)drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(journal)paperDash()else null)}.padding(vertical=14.dp)
    @Composable fun figure(){if(amount!=null)YText(amount,16,number=true,color=if(warning)t.warm else t.ink)else if(showMissing)YStatusTag(word("待补金额","金額未入力"),warning=true)}
    Row(Modifier.fillMaxWidth().testTag(tag).clickable(role=Role.Button,onClick=onClick).then(frame),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        if(date!=null)YText(monthDay(date),t.type.body+1,Modifier.widthIn(min=38.dp),color=if(overdue)t.warm else t.muted,number=true,lineHeightMultiplier=1.5f)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            YText(title,t.type.body+1,lineHeightMultiplier=1.5f)
            if(subtitle.isNotEmpty())YText(subtitle,t.type.label,color=t.muted,lineHeightMultiplier=1.5f)
            if(note.isNotEmpty())YText(note,t.type.label,color=if(warning)t.warm else t.muted,lineHeightMultiplier=1.5f,balanced=true)
            if(overdue)YStatusTag(word("已过期","期限経過"),Modifier.padding(top=2.dp),warning=true)
            if(compact)figure()
            action()
        }
        if(!compact)figure()
    }
}

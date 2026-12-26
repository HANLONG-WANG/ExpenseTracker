package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

@Composable internal fun financialAmount(c:Currency,n:Long?)=n?.let{Money(c,it).display()}?:word("未知","不明")
@Composable internal fun List<FinancialStatementRow>.cashLabel(currency:Currency):String {
    val waiting=filter{it.paidTowardEstimateMinor!=null}
    if(waiting.isNotEmpty()) {
        val amount=Money(currency,waiting.sumOf{it.paidTowardEstimateMinor!!}).display()
        val other=filter{it.paidTowardEstimateMinor==null}
        val suffix=if(other.isEmpty())"" else word("；其他仍需 ","・ほかの必要額 ")+outlookAmount(currency.name,other.map{it.cashRequiredMinor}.knownTotal(),other.any{!it.bill.confirmed})
        return word("已付 $amount，等平台确认金额","$amount 支払済み・返済先の金額確定待ち")+suffix
    }
    return outlookAmount(currency.name,map{it.cashRequiredMinor}.knownTotal(),any{!it.bill.confirmed||it.cashIssue=="PENDING_CLEARING_AMOUNT"})
}

@Composable internal fun recordedPaymentLabel(s:BookSnapshot,e:EventEntity):String {
    val mode=e.cardPaymentMode?:s.contracts.firstOrNull{it.fundingEventId==e.id}?.mode
    return if(e.cardPaymentChoice in listOf("BONUS","DEFERRED"))cardPaymentLabel(e.cardPaymentChoice)+e.cardPaymentMonth?.let{" · "+it}.orEmpty()else if(mode==null)cardPaymentLabel(null)else financeLabel(mode)
}
@Composable internal fun FinancialAccountOverview(
    s:BookSnapshot,a:AccountEntity,f:FinancialGraph,vm:AppViewModel,onStatement:(String)->Unit,
    onRepay:(RepaymentAnchor)->Unit,
    onPlan:()->Unit,onRecord:(EventEntity)->Unit,onMovements:()->Unit,onAll:()->Unit,
    onRisk:(String)->Unit,onDebtReason:(String)->Unit,
    onReconcile:(String)->Unit,onPayment:(EventEntity)->Unit,onLimits:()->Unit,
    onPeriod:(FinancialBillEntity)->Unit,toDoModifier:Modifier
) {
    val date by vm.today.collectAsStateWithLifecycle()
    val today=date.toString()
    val c=Currency.valueOf(a.currency)
    val stale=remember(s,f){f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()}
    val revision by vm.referenceRates.cacheRevision.collectAsStateWithLifecycle()
    val rates by produceState<List<com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot>>(emptyList(),s,f,revision){
        value=vm.referenceRates.store.referenceRateCache().rates
        value=cashReferenceRates(s,f,vm.referenceRates)
    }
    val summary=remember(s,f,today,rates){s.financialAccountSummary(f,a.id,today,stale,rates)}
    val due=summary.nextDate
    val timeline=remember(s,f,date,due,rates){s.cashTimeline(f,date,maxOf(date,due?.let(LocalDate::parse)?:date),stale,rates)}
    val requests=timeline.steps.map{it.item}.filter{it.isPaymentRequest()&&it.sourceId==a.id&&it.scheduledDate==due}
    FinancialAccountLead(s,a,today)
    val late=remember(s,summary,today){summary.debits
        .filter{it.needsFunding && it.scheduledDate<today}.groupBy{Triple(it.scheduledDate,it.accountId,it.id.takeIf{_->it.accountId==null})}.values.sortedBy{it.first().scheduledDate}}
    if(late.isNotEmpty()){
        ThemeSection(word("已逾期","期日超過"))
        Column(Modifier.testTag("finance-overdue")){
            late.forEach{items->
                val i=items.first()
                val anchor=items.debitAnchor()
                val count=s.resolveRepaymentScope(anchor,summary,items).rows.size
                val bills=if(count>1)word("$count 项账单 · ","請求 $count 件・")else ""
                val name=s.accounts.find{it.id==i.accountId}?.name?:i.name+" · "+word("付款账户未定","支払口座未定")
                FinancialCompactRow(md(i.scheduledDate)+" · "+name,outlookAmount(a.currency,items.map{it.amountMinor}.knownTotal(),items.any{it.estimated}),
                    bills+word("扣了吗？","引き落とされましたか？"),"finance-overdue-"+i.id.substringAfter(':')){onRepay(anchor)}
            }
        }
    }
    AccountToDo(s,a,f,summary,vm,today,onDebtReason,onReconcile,onPayment,toDoModifier)
    if(requests.isNotEmpty())Column(Modifier.fillMaxWidth().testTag("finance-overview-next"),verticalArrangement=Arrangement.spacedBy(12.dp)){
        ThemeSection(word("下次扣款","次回の引落"))
        requests.groupBy{it.accountId}.forEach{(id,items)->NextDebitPanel(s,c,items,requireNotNull(due),today,timeline,id,onStatement,onRisk,onDebtReason)}
        val affected=summary.nextBillIds
        s.financialDeadlines(f,today,date.plusDays(7).toString()).filter{it.accountId==a.id&&it.deadline.billId in affected&&it.deadline.instant()>=vm.repository.clock.instant()}.forEach{
            YText(financeLabel(it.deadline.changeType.name)+word("变更截止 · ","変更締切 · ")+FinancialDisplayFacts.time(it.deadline.instant(),ZoneId.of(it.deadline.zoneId),LocalLanguage.current),12)
        }
    }
    YButton(word("记录还款","返済を記録"),{onRepay(RepaymentAnchor.Account)},Modifier.fillMaxWidth().testTag("finance-overview-repay"),primary=true)
    val graph by vm.creditLimitState.collectAsStateWithLifecycle()
    graph?.takeIf{it.book.id==s.book.id}?.let{AccountLimitPanel(s,a,f,it,today,onLimits)}
    BalanceGapActions(a)
    AccountRecentEvidence(s,a,f,vm,date)
    AccountRecentRows(s,a,onRecord,onAll)
    val waiting=s.repayments.filter{it.debtAccountId==a.id&&!it.hasPlatformEvidence&&!it.legacyPending}.mapNotNull{p->s.visibleEvents.firstOrNull{it.id==p.eventId}?.let{it to p}}.sortedByDescending{it.first.date}
    if(waiting.isNotEmpty()) {
        var all by rememberSaveable(a.id){mutableStateOf(false)}
        ThemeSection(word("待补明细的还款","明細未入力の返済"))
        Column{(if(all)waiting else waiting.take(3)).forEach{(e,p)->
            FinancialCompactRow(md(e.date),s.accountMoney(e).display(),p.principalMinor?.let{word("本金 ","元金 ")+financialAmount(c,it)}?:word("本金未知","元金不明"),"finance-pending-${e.id}"){onPayment(e)}
        }}
        if(waiting.size>3&&!all)YLink(word("全部 ${waiting.size} 条","全 ${waiting.size} 件"),{all=true},Modifier.testTag("finance-pending-all"))
    }
    if(a.type==AccountType.LOAN.name)FinancialLoanSchedule(summary,c,stale,onPlan,onPeriod)
    FinancialLoanDirectory(s,a,f,onPlan,onMovements)
}

/** Everything about this account that waits for the user, right under its balance. */
@Composable private fun AccountToDo(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,summary:FinancialAccountSummary,vm:AppViewModel,today:String,
    onDebtReason:(String)->Unit,onReconcile:(String)->Unit,onPayment:(EventEntity)->Unit,modifier:Modifier) {
    val c=Currency.valueOf(a.currency)
    val groups=s.debtAttentionItems(a,f,summary,today).filterNot{it.reason=="RECONCILIATION_REMAINDER"}.groupBy{it.reason}
    val waits by vm.preferences.statementWaits.collectAsStateWithLifecycle(emptyList())
    val remainders=summary.currentRemainders(f)
    val legacy=s.repayments.count{it.debtAccountId==a.id&&it.legacyPending&&it.eventId in s.visibleById}
    if(a.type=="CREDIT")UndoLocalReview(vm,s.book.id,"single:${a.id}")
    UndoRuleStart(vm,s.book.id,a.id)
    if(groups.isEmpty()&&remainders.isEmpty()&&legacy==0)return
    val deferred=groups.keys.filter{code->waits.any{it.hides(s.book.id,a.id,code,today)}}.toSet()
    ThemeSection(word("待处理","要対応"))
    Column(modifier.testTag("finance-todo")) {
        @Composable fun row(reason:String) {
            val wait=waits.firstOrNull{it.hides(s.book.id,a.id,reason,today)}
            FinancialCompactRow(attentionLabel(reason),groups.getValue(reason).size.toString(),wait?.let{word("等出账至 ${md(it.until)}","${md(it.until)} まで明細待ち")}.orEmpty(),"finance-attention-$reason"){onDebtReason(reason)}
        }
        (groups.keys-deferred).forEach{row(it)}
        remainders.forEach{r->FinancialCompactRow(word("退款或重新核对后还没安排","返金・再確認後の未割当て"),financialAmount(c,r.principalMinor),f.plans.firstOrNull{it.id==r.planId}?.name.orEmpty(),"finance-remainder-${r.planId}"){onReconcile(r.planId)}}
        if(legacy>0)LegacyRepaymentRow(s,a,legacy,vm,onPayment)
        if(deferred.isNotEmpty()) {
            var open by rememberSaveable(a.id){mutableStateOf(false)}
            YDisclosure(word("等出账","明細待ち"),open,{open=!open},toggleTag="finance-attention-waiting",summary=deferred.size.toString()){deferred.forEach{row(it)}}
        }
    }
}

@Composable private fun NextDebitPanel(s:BookSnapshot,c:Currency,items:List<CashTimelineItem>,due:String,today:String,timeline:CashTimeline,payer:String?,
    onStatement:(String)->Unit,onRisk:(String)->Unit,onDebtReason:(String)->Unit) {
    val t=LocalYohaku.current
    val bank=s.accounts.find{it.id==payer}
    val waiting=items.filter{it.paidTowardEstimateMinor!=null}
    val amount=if(waiting.size==items.size)word("已付 ","支払済み ")+financialAmount(c,waiting.sumOf{requireNotNull(it.paidTowardEstimateMinor)})
        else outlookAmount(c.name,items.map{it.amountMinor}.knownTotal(),items.any{it.estimated})
    val after=timeline.steps.lastOrNull{it.item.accountId==payer&&it.item.date==maxOf(today,due)&&!it.item.incoming}
    AccountDayPanel(md(due)+" · "+(bank?.name?:word("付款账户未定","支払口座未定")),"finance-funding-$payer"){
        YText(amount,24,Modifier.testTag("finance-funding-amount-$payer"),number=true,lineHeightMultiplier=1.25f)
        val predicted=items.filter{it.estimated&&it.paidTowardEstimateMinor==null}.size
        val state=listOfNotNull(word("平台已确认","返済先が確定").takeIf{items.any{it.requestAmountSource=="platform"}},
            word("含 $predicted 项预测","予測 $predicted 件を含む").takeIf{predicted>0},
            word("另有明细待核","未照合の明細あり").takeIf{items.any{it.pendingRequestDetails}})
        if(state.isNotEmpty())YText(state.joinToString(" · "),t.type.label,color=t.muted)
        items.firstNotNullOfOrNull{it.issue}?.let{YText(cashIssue(it),t.type.label,color=t.warm)}
        val balance=after?.baselineAfterMinor
        if(waiting.size==items.size)YLink(word("等平台确认金额","返済先の金額確定待ち"),{onStatement(due.take(7))})
        else if(bank!=null&&balance!=null&&balance<0)YLink(word("该日扣后缺额 ","当日引落後の不足 ")+outlookAmount(bank.currency,-balance,after.baselineEstimated),{onRisk(bank.id)},Modifier.testTag("finance-bank-risk-"+bank.id))
        else if(bank!=null&&balance!=null)YLink((if(after.baselineEstimated)"≈ "else "")+word("余额足够","残高は足りる"),{onRisk(bank.id)},Modifier.testTag("finance-bank-risk-"+bank.id))
        else if(bank!=null)YLink(word("资金是否足够待核","残高の確認が必要"),{onRisk(bank.id)},Modifier.testTag("finance-bank-risk-"+bank.id))
        else YLink(word("补上付款账户","支払口座を設定"),{
            if(items.any{it.kind=="REQUEST"})onStatement(due.take(7))else onDebtReason("BILL_PAYMENT_ACCOUNT")
        })
        if(waiting.size<items.size)waiting.forEach{YText(word("已付 ","支払済み ")+financialAmount(c,it.paidTowardEstimateMinor)+word("，等平台确认金额","・返済先の金額確定待ち"),t.type.label)}
    }
}

/** The platform's own figure when there is one, otherwise the estimate; a shared cap that bites is said in the same place. */
@Composable private fun AccountLimitPanel(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,l:CreditLimitGraph,today:String,onLimits:()->Unit) {
    val t=LocalYohaku.current
    val c=Currency.valueOf(a.currency)
    val limits=accountCreditLimit(s,f,l,a.id,today)
    val observation=l.observations.filter{it.accountId==a.id&&it.scope=="TOTAL"}.maxByOrNull{Instant.parse(it.observedAt)}
    val estimate=limits.effectiveTotalMinor
    if(observation==null&&estimate==null)return
    AccountDayPanel(word("可用额度","利用可能額"),"finance-limit-observed"){
        YText(observation?.let{financialAmount(c,it.availableMinor)}?:("≈ "+financialAmount(c,estimate)),19,number=true)
        YText(observation?.let{word("平台 · ","返済先 · ")+md(OffsetDateTime.parse(it.observedAt).toLocalDate().toString())}?:word("估算","見積もり"),t.type.label,color=t.muted)
        val own=limits.total.availableMinor
        if(limits.groupId!=null&&estimate!=null&&own!=null&&estimate<own)
            YText(word("受「${l.groups.first{it.id==limits.groupId}.name}」限制，可用 ","「${l.groups.first{it.id==limits.groupId}.name}」の制限で利用可能 ")+financialAmount(c,estimate),t.type.label)
        YLink(if("limit.backdated" in limits.issues)word("有补记待核对","追加記録の確認が必要")else word("查看额度","利用枠を見る"),onLimits,Modifier.testTag("finance-limit-open"))
    }
}

@Composable internal fun FinancialStatements(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,vm:AppViewModel,month:String,onMonth:(String)->Unit,onPlan:()->Unit,onBatchRevolving:(String)->Unit={},onPeriod:(String)->Unit,onRepayDate:(String)->Unit,onToDo:()->Unit,onRecord:(EventEntity)->Unit) {
    val t=LocalYohaku.current
    val today by vm.today.collectAsStateWithLifecycle();val c=Currency.valueOf(a.currency)
    val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
    val summary=s.financialAccountSummary(f,a.id,today.toString(),stale)
    val receipts=f.currentRequests().filter{it.accountId==a.id}
    val canPick=summary.rows.isNotEmpty()||receipts.isNotEmpty()
    var picking by remember(canPick){mutableStateOf(false)}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        MonthSteps(month,onMonth,"finance-statement-previous","finance-statement-next","finance-statement-month",
            pickLabel=word("选择扣款月份","引落月を選ぶ"),onPick=if(canPick)({picking=true})else null)
    }
    if(picking)YSheet(word("有账单的月份","請求のある月"),{picking=false}){
        val totals=summary.rows.groupBy{it.bill.date.take(7)}
        Column{(totals.keys+receipts.map{it.paymentDate.take(7)}).distinct().sortedDescending().forEach{m->
            val rows=totals[m].orEmpty()
            FinancialCompactRow(trendLabel(m),if(rows.isEmpty()||rows.any{it.cashIssue=="STALE_PLAN"})"" else rows.statementTotals().let{outlookAmount(c.name,it.totalMinor,it.predicted>0)},"","statement-month-$m"){picking=false;onMonth(m)}
        }}
    }
    val rows=summary.rows.filter{it.bill.date.startsWith(month)};val total=rows.statementTotals()
    val requests=summary.requests.filter{it.request.paymentDate.startsWith(month)}
    val monthDebits=summary.debits.filter{it.scheduledDate.startsWith(month) && it.needsFunding}
    val byDate=rows.groupBy{it.bill.date}
    val debitsByDate=monthDebits.groupBy{it.scheduledDate}
    val dates=(byDate.keys+debitsByDate.keys).sorted()
    val nearest=debitsByDate.keys.minOrNull()
    fun payers(bills:List<FinancialStatementRow>,unknown:String)=bills.map{r->s.accounts.firstOrNull{it.id==r.bill.paymentAccountId}?.name?:unknown}.distinct().joinToString(" / ")
    @Composable fun state(totals:FinancialStatementTotals)=listOfNotNull(
        word("平台已确认 ${totals.confirmed} 笔","返済先で確定 ${totals.confirmed} 件").takeIf{totals.confirmed>0},
        word("预测 ${totals.predicted} 笔","予測 ${totals.predicted} 件").takeIf{totals.predicted>0}
    ).joinToString(" · ")
    @Composable fun facts(date:String,shown:String) {
        val bills=byDate[date].orEmpty()
        val totals=bills.statementTotals()
        if(bills.isEmpty())return
        val unpaid=bills.cashLabel(c)
        RecordFacts(listOfNotNull(word("本金","元金") to financialAmount(c,totals.principalMinor),word("利息与费用","利息・手数料") to financialAmount(c,totals.feeMinor),
            (word("已付，欠款未减","支払済み・残債未反映") to financialAmount(c,totals.pendingMinor)).takeIf{totals.pendingMinor!=0L},
            (word("未付","未払い") to unpaid).takeIf{unpaid!=shown}))
    }
    @Composable fun repay(date:String) {
        if(date in debitsByDate)YButton(word("记录还款","返済を記録"),{onRepayDate(date)},Modifier.fillMaxWidth().testTag("statement-repay-date-$date"),primary=date==nearest)
    }
    @Composable fun billRows(date:String)=Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
        byDate[date].orEmpty().forEach{r->
            val type=if(r.plan.mode=="SINGLE")""else financeLabel(r.plan.mode)+" ${r.bill.number}/${f.bills.count{it.planId==r.plan.id&&it.active}} · "
            val status=when {
                r.outstanding.settled->word("已付","支払済み")
                r.pendingTotalMinor==null||r.pendingTotalMinor>0->word("已付，欠款未减","支払済み・残債未反映")
                r.bill.confirmed->word("平台已确认","返済先が確定")
                else->word("预测","予測")
            }
            FinancialCompactRow(r.plan.name,listOf(r).cashLabel(c),type+status,"statement-bill-${r.bill.id}"){onPeriod(r.bill.id)}
        }
    }
    val unset=word("付款账户未定","支払口座未定")
    // What the month still asks for once a request covers it, otherwise what its bills add up to.
    val known=rows.isNotEmpty()&&rows.none{it.cashIssue=="STALE_PLAN"}
    val amount=if(requests.isNotEmpty())outlookAmount(c.name,monthDebits.map{it.amountMinor}.knownTotal(),monthDebits.any{it.estimated})
        else if(rows.isEmpty())"—" else if(!known)word("待核对","要確認") else outlookAmount(c.name,total.totalMinor,total.predicted>0)
    val only=dates.singleOrNull()
    Column(Modifier.fillMaxWidth().testTag("finance-statement-total"),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        if(only!=null)YText(md(only)+" · "+(payers(byDate[only].orEmpty(),unset).ifBlank{requests.firstOrNull()?.let{r->s.accounts.firstOrNull{it.id==r.request.paymentAccountId}?.name}?:unset}),t.type.body)
        YText(amount,34,Modifier.testTag("finance-statement-amount"),number=known||requests.isNotEmpty(),lineHeightMultiplier=1.25f)
        if(rows.isEmpty()&&requests.isEmpty())YText(word("本月没有账单","この月の請求はありません"),t.type.label,color=t.muted)
        if(rows.isNotEmpty())YText(state(total)+if(only==null)word(" · ${dates.size} 个扣款日"," · 引落日 ${dates.size} 回")else "",t.type.label,color=t.muted)
        if(only!=null)Column(Modifier.testTag("statement-date-$only"),verticalArrangement=Arrangement.spacedBy(9.dp)){facts(only,amount);repay(only)}
    }
    if(only!=null)billRows(only)
    else dates.forEach{date->
        val bills=byDate[date].orEmpty();val debits=debitsByDate[date].orEmpty();val totals=bills.statementTotals()
        val shown=if(bills.isEmpty())outlookAmount(c.name,debits.map{it.amountMinor}.knownTotal(),debits.any{it.estimated})
            else if(bills.none{it.cashIssue=="STALE_PLAN"||it.outstanding.feeUnknown})outlookAmount(c.name,totals.totalMinor,totals.predicted>0)else word("待核对","要確認")
        ThemeAuditPanel(md(date)+(if(bills.isEmpty())"" else " · "+payers(bills,unset)),Modifier.testTag("statement-date-$date")) {
            YText(shown,24,number=true)
            if(bills.isNotEmpty())YText(state(totals),t.type.label,color=t.muted)
            facts(date,shown);repay(date)
        }
        billRows(date)
    }
    if(summary.unplanned.isNotEmpty()) {
        // Future purchases and accounts without a balance may not need attention yet.
        val pending=s.debtAttentionItems(a,f,summary,today.toString()).mapNotNull{it.event?.id}.toSet()
        val (actionable,other)=summary.unplanned.partition{it.id in pending}
        if(actionable.isNotEmpty())YLink(word("${actionable.size} 笔未排期","支払日未定 ${actionable.size} 件"),onToDo,Modifier.testTag("statement-unplanned"),arrow=true)
        if(other.isNotEmpty())FinancialFullDetails("statement-unscheduled-records",word("未排期记录","支払日未定の記録"),other.size.toString()){
            other.forEach{e->FinancialCompactRow(e.merchant.ifBlank{e.date},s.accountMoney(e).display(),if(e.merchant.isBlank())"" else e.date,"statement-unscheduled-${e.id}"){onRecord(e)}}
        }
    }
    var period by remember(month){mutableStateOf<String?>(null)}
    val originalPeriods=(rows.mapNotNull{s.originalMonth(f,it.plan,it.bill)?.toString()}+receipts.filter{it.paymentDate.startsWith(month)}.map{it.originalPeriod}).distinct().ifEmpty{listOf(month)}
    period?.let{FinancialRequestSheet(s,f,vm,a,it,null,{period=null},{bill->period=null;onPeriod(bill)})}
    val convertible=byDate.keys.sorted().filter{vm.repository.batchRevolvingCandidates(s,f,a.id,it).isNotEmpty()}
    var converting by rememberSaveable(month){mutableStateOf(false)}
    YActionRow {
        originalPeriods.forEach{original->YButton(word("核对 $original 账期","$original 請求期間を照合"),{period=original},Modifier.testTag("finance-period-"+original))}
        StatementEvidenceLink(vm,StatementImportSeed(s.book.id,a.id,word("核对本月账单的金额构成","支払月の請求額の内訳を照合"),month=month,paymentDate=byDate.keys.singleOrNull()))
        if(convertible.size==1)YButton(word("转为循环还款","リボに変更"),{onBatchRevolving(convertible.single())},Modifier.testTag("statement-batch-revolving-${convertible.single()}"))
        else if(convertible.size>1)YButton(word("转为循环还款","リボに変更"),{converting=true},Modifier.testTag("statement-more"))
    }
    if(converting)YSheet(word("转哪天的扣款？","どの引落日をリボにしますか？"),{converting=false}){
        convertible.forEach{date->YButton(md(date)+" · "+outlookAmount(c.name,byDate.getValue(date).statementTotals().totalMinor,byDate.getValue(date).statementTotals().predicted>0),{converting=false;onBatchRevolving(date)},Modifier.fillMaxWidth().testTag("statement-batch-revolving-$date"))}
    }
    YLink(word("查看计划","返済予定を見る"),onPlan,Modifier.testTag("statement-plans"),arrow=true)
}

@Composable private fun LegacyRepaymentRow(s:BookSnapshot,account:AccountEntity,pending:Int,vm:AppViewModel,onPayment:(EventEntity)->Unit) {
    var preview by remember(account.id){mutableStateOf<LegacyClearingReview?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    FinancialCompactRow(word("旧还款未减欠款","残債に未反映の過去の返済"),pending.toString(),"","legacy-repayment-open"){if(!busy)vm.execute{preview=vm.repository.previewLegacyClearing(s.book.id,account.id)}}
    preview?.let{review->
        YSheet(word("补减欠款","残債に反映"),{preview=null}){
            review.rows.forEach{row->
                val ledger=review.before.ledger
                val graph=review.before.finance
                val event=row.event
                val payer=ledger.accounts.first{it.id==event.accountId}
                val amount=ledger.accountMoney(event).display()
                YText(md(event.date)+" · "+word("${payer.name} 扣款 $amount","${payer.name} 引落 $amount"),14)
                ledger.repaymentAllocations.filter{it.eventId==event.id}.forEach{allocation->
                    val bill=graph.bills.find{it.id==allocation.billId}
                    val contract=graph.contracts.find{it.id==allocation.contractId}
                    if(bill!=null){
                        val plan=graph.plans.first{it.id==bill.planId}
                        YText(plan.name+" · "+word("第${bill.number}期","第${bill.number}回")+" · "+md(bill.date),12)
                    }else if(contract!=null)YText(contract.name,12)
                }
                RecordFacts(listOf(word("减少本金","元金の減少額") to (row.principal?.display()?:word("待补资料","追加情報が必要"))))
                row.missing?.let{YText(word(it.substringBefore(" / "),it.substringAfter(" / ")),12)
                    YLink(word("补充原付款","元の支払に追記"),{preview=null;onPayment(row.event)})}
            }
            YButton(word("确认减少欠款","残債を減らす"),{vm.execute{vm.repository.applyLegacyClearing(review);preview=null}},
                modifier=Modifier.fillMaxWidth().testTag("legacy-repayment-apply"),primary=true,enabled=!busy&&review.rows.any{it.principal!=null})
        }
    }
}

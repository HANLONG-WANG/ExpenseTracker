package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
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
        return word("已付 $amount，等实际请求额","$amount 支払済み・実請求額待ち")+suffix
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
    onRisk:(String)->Unit,onMore:()->Unit,onDebtReason:(String)->Unit,
    onReconcile:(String)->Unit,onPayment:(EventEntity)->Unit,onLimits:()->Unit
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
    val issue=requests.firstNotNullOfOrNull{it.issue}
    FinancialAccountLead(s,a,summary,today,issue)
    val late=remember(s,summary,today){summary.debits
        .filter{it.needsFunding && it.scheduledDate<today}.groupBy{Triple(it.scheduledDate,it.accountId,it.id.takeIf{_->it.accountId==null})}.values.sortedBy{it.first().scheduledDate}}
    if(late.isNotEmpty()){
        ThemeSection(word("已逾期","期日超過"),"OVERDUE")
        Column(Modifier.testTag("finance-overdue")){
            late.forEach{items->
                val i=items.first()
                val anchor=items.debitAnchor()
                val count=s.resolveRepaymentScope(anchor,summary,items).rows.size
                val bills=if(count>0)word("$count 项账单 · ","請求 $count 件・")else ""
                val name=s.accounts.find{it.id==i.accountId}?.name?:i.name+" · "+word("账户待核","口座未定")
                FinancialCompactRow(i.scheduledDate+" · "+name,outlookAmount(a.currency,items.map{it.amountMinor}.knownTotal(),items.any{it.estimated}),
                    bills+word("扣了吗？","引き落とされましたか？"),"finance-overdue-"+i.id.substringAfter(':')){onRepay(anchor)}
            }
        }
    }
    if(requests.isNotEmpty())Column(Modifier.fillMaxWidth().testTag("finance-overview-next"),verticalArrangement=Arrangement.spacedBy(12.dp)){
        ThemeSection(word("下次扣款","次回の引落"),"NEXT DEBIT")
        requests.groupBy{it.accountId}.forEach{(id,items)->
            val bank=s.accounts.find{it.id==id}
            val waiting=items.filter{it.paidTowardEstimateMinor!=null}
            val amount=if(waiting.size==items.size)word("已付 ","支払済み ")+financialAmount(c,waiting.sumOf{requireNotNull(it.paidTowardEstimateMinor)})
                else outlookAmount(a.currency,items.map{it.amountMinor}.knownTotal(),items.any{it.estimated})
            val after=timeline.steps.lastOrNull{it.item.accountId==id&&it.item.date==maxOf(today,due.orEmpty())&&!it.item.incoming}
            AccountDayPanel(due.orEmpty()+" · "+(bank?.name?:word("付款账户待核","引落口座を確認")),"finance-funding-"+id){
                YText(amount,19,Modifier.testTag("finance-funding-amount-"+id),number=true)
                val balance=after?.baselineAfterMinor
                if(waiting.size==items.size)YLink(word("等实际请求额","実請求額待ち"),{onStatement(requireNotNull(due).take(7))})
                else if(bank!=null&&balance!=null&&balance<0)YLink(word("该日扣后缺额 ","当日引落後の不足 ")+outlookAmount(bank.currency,-balance,after.baselineEstimated),{onRisk(bank.id)},Modifier.testTag("finance-bank-risk-"+id))
                else if(bank!=null&&balance!=null)YLink((if(after.baselineEstimated)"≈ "else "")+word("够","足りる"),{onRisk(bank.id)},Modifier.testTag("finance-bank-risk-"+id))
                else if(bank!=null)YLink(word("资金是否足够待核","残高の確認が必要"),{onRisk(bank.id)},Modifier.testTag("finance-bank-risk-"+id))
                else YLink(word("补齐付款账户","引落口座を補完"),{
                    if(items.any{it.kind=="REQUEST"})onStatement(requireNotNull(due).take(7))else onDebtReason("BILL_PAYMENT_ACCOUNT")
                })
                if(items.any{it.requestAmountSource=="platform"})YText(word("平台确定额","返済先の確定額"),12)
                if(items.any{it.pendingRequestDetails})YText(word("另有明细待核","未照合の明細あり"),12)
                if(waiting.size<items.size)waiting.forEach{YText(word("已付，等实际请求额","支払済み・実請求額待ち")+" · "+financialAmount(c,it.paidTowardEstimateMinor),12)}
            }
        }
    }
    val graph by vm.creditLimitState.collectAsStateWithLifecycle()
    val limits=graph?.takeIf{it.book.id==s.book.id}?.let{accountCreditLimit(s,f,it,a.id,today)}
    val observation=graph?.takeIf{it.book.id==s.book.id}?.observations?.filter{it.accountId==a.id && it.scope=="TOTAL"}?.maxByOrNull{Instant.parse(it.observedAt)}
    observation?.let{obs->
        val day=OffsetDateTime.parse(obs.observedAt).toLocalDate()
        AccountDayPanel(word("平台于 ${day} 显示可用","返済先で ${day} に確認した利用可能額"),"finance-limit-observed"){
            YText(financialAmount(c,obs.availableMinor),19,number=true)
            YLink(if(limits?.issues?.contains("limit.backdated")==true)word("核实基准日之前的补记","基準日より前の記録を確認")else word("查看额度与基准","利用枠と基準を見る"),onLimits)
        }
    }
    if(limits?.groupId!=null&&limits.effectiveTotalMinor!=null&&limits.total.availableMinor!=null&&limits.effectiveTotalMinor<limits.total.availableMinor){
        val group=graph?.groups?.find{it.id==limits.groupId}
        YText(group?.name.orEmpty()+" · "+word("共享组限制后可用","共通枠適用後")+" "+financialAmount(c,limits.effectiveTotalMinor),13)
    }
    val affected=summary.nextBillIds
    s.financialDeadlines(f,today,date.plusDays(7).toString()).filter{it.accountId==a.id&&it.deadline.billId in affected&&it.deadline.instant()>=vm.repository.clock.instant()}.forEach{
        YText(financeLabel(it.deadline.changeType.name)+word("变更截止 · ","変更締切 · ")+FinancialDisplayFacts.time(it.deadline.instant(),ZoneId.of(it.deadline.zoneId),LocalLanguage.current),12)
    }
    summary.currentRemainders(f).forEach{r->
        YLink(word("核对这笔","この予定を確認")+" · "+financialAmount(c,r.principalMinor),{onReconcile(r.planId)})
    }
    AccountRecentEvidence(s,a,f,vm,date)
    BalanceGapActions(a)
    AccountRecentRows(s,a,onRecord,onAll)
    YButton(word("记录还款","返済を記録"),{onRepay(RepaymentAnchor.Account)},Modifier.fillMaxWidth().testTag("finance-overview-repay"),primary=true)
    AccountTaskActions({onStatement((due?:today).take(7))},onPlan,onMore)
    if(a.type=="CREDIT")UndoLocalReview(vm,s.book.id,"single:${a.id}")
    LegacyRepaymentCard(s,a,vm,onPayment)
    val waiting=s.repayments.filter{it.debtAccountId==a.id&&!it.hasPlatformEvidence&&!it.legacyPending&&s.visibleEvents.any{e->e.id==it.eventId}}
    if(waiting.isNotEmpty()) {
        ThemeSection(word("付款历史","支払履歴"),"PAYMENTS")
        waiting.forEach{p->val e=s.visibleEvents.first{it.id==p.eventId}
            RecordFacts(listOf(word("实际付款","実支払") to (e.date+" · "+s.accountMoney(e).display()),word("目标本金","返済先元金") to financialAmount(c,p.principalMinor)))
            YButton(word("补充平台明细","返済先の明細を追加"),{onPayment(e)},Modifier.testTag("finance-pending-${e.id}"))
        }
    }
    if(a.type==AccountType.LOAN.name)FinancialLoanSchedule(summary,c,stale,onPlan)
    val groups=s.debtAttentionItems(a,f,summary,today).filterNot{it.reason=="RECONCILIATION_REMAINDER"}.groupBy{it.reason}
    val waits by vm.preferences.statementWaits.collectAsStateWithLifecycle(emptyList())
    if(groups.isNotEmpty()) {
        ThemeSection(word("尚未完整安排","予定の未補完分"),"NOT YET SCHEDULED")
        val deferred=groups.keys.filter{code->waits.any{it.hides(s.book.id,a.id,code,today)}}
        var showDeferred by androidx.compose.runtime.saveable.rememberSaveable(a.id){mutableStateOf(false)}
        if(deferred.isNotEmpty())FinancialCompactRow(
            word("等出账","明細待ち"),deferred.size.toString(),
            if(showDeferred)word("收起待办","項目を折りたたむ")else word("查看仍可处理的待办","保留中の項目を確認"),
            "finance-attention-waiting"){showDeferred=!showDeferred}
        for((reason,items) in groups){
            if(reason in deferred&&!showDeferred)continue
            val wait=waits.firstOrNull{it.hides(s.book.id,a.id,reason,today)}
            FinancialCompactRow(attentionLabel(reason),items.size.toString(),wait?.let{word("等出账至 ","明細待ち ～ ")+it.until}?:a.name,"finance-attention-$reason"){onDebtReason(reason)}
        }
    }
    FinancialLoanModes(s,a,f,onPlan,onMovements)
}

@Composable internal fun FinancialStatements(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,vm:AppViewModel,month:String,onMonth:(String)->Unit,onPlan:()->Unit,onBatchRevolving:(String)->Unit={},onPeriod:(String)->Unit,onRepayDate:(String)->Unit) {
    val today by vm.today.collectAsStateWithLifecycle();val c=Currency.valueOf(a.currency)
    val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
    val summary=s.financialAccountSummary(f,a.id,today.toString(),stale);val selected=YearMonth.parse(month)
    val receipts=f.currentRequests().filter{it.accountId==a.id}
    val choices=(summary.rows.map{it.bill.date.take(7)}+receipts.map{it.paymentDate.take(7)}+month).distinct().sortedDescending()
    YSelect(word("还款月份","支払月"),month,choices.map{it to it},onMonth,Modifier.testTag("finance-statement-month"))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        YButton(word("上个月","前月"),{onMonth(selected.minusMonths(1).toString())},Modifier.weight(1f).testTag("finance-statement-previous"),inline=true,haptic=Haptic.Step)
        YButton(word("下个月","翌月"),{onMonth(selected.plusMonths(1).toString())},Modifier.weight(1f).testTag("finance-statement-next"),inline=true,haptic=Haptic.Step)
    }
    val rows=summary.rows.filter{it.bill.date.startsWith(month)};val total=rows.statementTotals()
    var period by remember(month){mutableStateOf<String?>(null)}
    val requests=summary.requests.filter{it.request.paymentDate.startsWith(month)}
    val originalPeriods=(rows.mapNotNull{s.originalMonth(f,it.plan,it.bill)?.toString()}+receipts.filter{it.paymentDate.startsWith(month)}.map{it.originalPeriod}).distinct().ifEmpty{listOf(month)}
    YActionRow {
        originalPeriods.forEach{original->YButton(word("核对原账期","元の請求期間を照合")+" · "+original,{period=original},Modifier.testTag("finance-period-"+original))}
    }
    period?.let{FinancialRequestSheet(s,f,vm,a,it,null,{period=null},{bill->period=null;onPeriod(bill)})}
    val monthDebits=summary.debits.filter{it.scheduledDate.startsWith(month) && it.needsFunding}
    val monthNeed=monthDebits.map{it.amountMinor}.knownTotal()
    ThemeAuditPanel(month,Modifier.testTag("finance-statement-total"),showCaption=false) {
        val known=rows.isNotEmpty()&&rows.none{it.cashIssue=="STALE_PLAN"}
        YText(if(requests.isNotEmpty())outlookAmount(c.name,monthNeed,monthDebits.any{it.estimated})else if(rows.isEmpty())"—"else if(!known)word("待核对","要確認")else outlookAmount(c.name,total.totalMinor,total.predicted>0),34,Modifier.testTag("finance-statement-amount"),number=known)
        YText(word("按有效扣款日期归属，不按消费月份筛选。","適用された引落日で集計し、利用月では絞り込みません。"),11)
        if(rows.isNotEmpty())RecordFacts(listOf(word("待清偿本金","未返済元金") to financialAmount(c,total.principalMinor),word("待清偿费用","未返済手数料") to financialAmount(c,total.feeMinor),word("已确认 / 预测期数","確定・予測の回数") to "${total.confirmed} / ${total.predicted}",word("仍需备款","今後必要な資金") to outlookAmount(c.name,monthNeed,monthDebits.any{it.estimated})))
        else if(requests.isEmpty())YText(word("该月没有已保存账单；不代表没有尚未安排的债务。","この月に保存済みの請求はありません。予定未補完の債務がないことは意味しません。"),12)
    }
    val dates=rows.map{it.bill.date}.distinct().sorted().filter{vm.repository.batchRevolvingCandidates(s,f,a.id,it).isNotEmpty()}
    var more by androidx.compose.runtime.saveable.rememberSaveable(month,dates.isNotEmpty()){mutableStateOf(false)}
    YActionRow {
        StatementEvidenceLink(vm,StatementImportSeed(s.book.id,a.id,word("核对本月账单组成","支払月の請求内訳を照合"),month=month,
            paymentDate=rows.map{it.bill.date}.distinct().singleOrNull()))
        if(dates.isNotEmpty())YButton(word("更多","その他"),{more=true},Modifier.testTag("statement-more"))
    }
    if(dates.isNotEmpty()&&more)YSheet(word("本月账单","今月の請求"),{more=false}){
        dates.forEach{date->YButton(date+" · "+word("批量转为循环还款","まとめてリボ"),{more=false;onBatchRevolving(date)},Modifier.testTag("statement-batch-revolving-$date"))}
    }
    val byDate=rows.groupBy{it.bill.date}
    val debitsByDate=monthDebits.groupBy{it.scheduledDate}
    (byDate.keys+debitsByDate.keys).sorted().forEach{date->
        val bills=byDate[date].orEmpty()
        val debits=debitsByDate[date].orEmpty()
        val totals=bills.statementTotals()
        ThemeAuditPanel(date,Modifier.testTag("statement-date-$date"),showCaption=false) {
            val known=bills.none{it.cashIssue=="STALE_PLAN"||it.outstanding.feeUnknown}
            YText(if(bills.isEmpty())outlookAmount(c.name,debits.map{it.amountMinor}.knownTotal(),debits.any{it.estimated})else if(known)outlookAmount(c.name,totals.totalMinor,totals.predicted>0)else word("待核对","要確認"),24,number=known)
            if(bills.isNotEmpty())RecordFacts(listOf(word("已确认 / 预测笔数","確定・予測の件数") to "${totals.confirmed} / ${totals.predicted}",
                word("已付未计入清偿","支払済み・返済未反映") to financialAmount(c,totals.pendingMinor),
                word("逐笔未付（整期覆盖另计）","個別の未払額（期間対象分を含む）") to bills.cashLabel(c),
                word("付款账户","引落口座") to bills.map{r->s.accounts.firstOrNull{it.id==r.bill.paymentAccountId}?.name?:word("未确定","未定")}.distinct().joinToString(" / ")))
            if(debits.isNotEmpty())YButton(word("记录还款","返済を記録"),{onRepayDate(date)},Modifier.testTag("statement-repay-date-$date"),primary=true)

        }
        Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
            bills.forEach{r->
                val type=if(r.plan.mode=="SINGLE")""else financeLabel(r.plan.mode)+" ${r.bill.number}/${f.bills.count{it.planId==r.plan.id&&it.active}} · "
                val status=when {
                    r.outstanding.settled->word("已付","支払済み")
                    r.pendingTotalMinor==null||r.pendingTotalMinor>0->word("已付未计入清偿","支払済み・返済未反映")
                    r.bill.confirmed->word("已确认","確定")
                    else->word("预测","予測")
                }
                FinancialCompactRow(r.plan.name,listOf(r).cashLabel(c),type+status,"statement-bill-${r.bill.id}"){onPeriod(r.bill.id)}
            }
        }
    }
    if(summary.unplanned.isNotEmpty())YText(word("另有${summary.unplanned.size}笔未安排记录，尚不能确定还款月份。","予定未補完の記録が別に${summary.unplanned.size}件あり、支払月は未確定です。"),12,color=LocalYohaku.current.warm)
    YButton(word("管理逐期计划","各回の予定を管理"),onPlan,Modifier.testTag("statement-plans"))
}

@Composable private fun LegacyRepaymentCard(s:BookSnapshot,account:AccountEntity,vm:AppViewModel,onPayment:(EventEntity)->Unit) {
    val pending=s.repayments.count{it.debtAccountId==account.id && it.legacyPending && it.eventId in s.visibleById}
    if(pending==0)return
    var preview by remember(account.id){mutableStateOf<LegacyClearingReview?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    FinancialRepaymentSummary(word("旧还款","過去の返済"),"legacy-repayment-card"){
        YText(word("$pending 笔旧还款尚未减少欠款","過去の返済 ${pending} 件が債務に未反映です"),14)
        YButton(word("预览可入账的清偿","反映できる返済を確認"),{vm.execute{preview=vm.repository.previewLegacyClearing(s.book.id,account.id)}},Modifier.testTag("legacy-repayment-open"),enabled=!busy)
    }
    preview?.let{review->
        YSheet(word("旧还款清偿预览","過去の返済の確認"),{preview=null}){
            review.rows.forEach{row->
                val ledger=review.before.ledger
                val graph=review.before.finance
                val event=row.event
                val payer=ledger.accounts.first{it.id==event.accountId}
                val amount=ledger.accountMoney(event).display()
                YText(event.date+" · "+word("${payer.name} 扣款 $amount","${payer.name} 引落 $amount"),14)
                ledger.repaymentAllocations.filter{it.eventId==event.id}.forEach{allocation->
                    val bill=graph.bills.find{it.id==allocation.billId}
                    val contract=graph.contracts.find{it.id==allocation.contractId}
                    if(bill!=null){
                        val plan=graph.plans.first{it.id==bill.planId}
                        YText(plan.name+" · "+word("第${bill.number}期","第${bill.number}回")+" · "+bill.date,12)
                    }else if(contract!=null)YText(contract.name,12)
                }
                RecordFacts(listOf(word("减少本金","元金の減少額") to (row.principal?.display()?:word("待补资料","追加情報が必要"))))
                row.missing?.let{YText(word(it.substringBefore(" / "),it.substringAfter(" / ")),12)
                    YLink(word("补充原付款","元の支払に追記"),{preview=null;onPayment(row.event)})}
            }
            YButton(word("应用已预览的清偿","確認した返済を反映"),{vm.execute{vm.repository.applyLegacyClearing(review);preview=null}},
                modifier=Modifier.testTag("legacy-repayment-apply"),primary=true,enabled=!busy&&review.rows.any{it.principal!=null})
        }
    }
}

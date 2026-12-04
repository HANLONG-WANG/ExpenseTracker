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
@Composable internal fun FinancialAccountOverview(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,vm:AppViewModel,onStatement:(String)->Unit,onRepayDate:(String?)->Unit,onObserved:(CheckedDebit)->Unit,onActual:(String)->Unit,onCompare:(String)->Unit,onRules:()->Unit,onPlan:()->Unit,onRecord:(EventEntity)->Unit,onMovements:()->Unit={},onFund:((String,String?)->Unit)?=null,onBatchRevolving:(String)->Unit={},onLimits:()->Unit={},onBillAmount:(String)->Unit,onDebtReason:(String)->Unit) {
    BalanceGapActions(a)
    val language=LocalLanguage.current
    val date by vm.today.collectAsStateWithLifecycle();val today=date.toString();val c=Currency.valueOf(a.currency)
    val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
    val rateRevision by vm.referenceRates.cacheRevision.collectAsStateWithLifecycle()
    val rates by produceState<List<com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot>>(emptyList(),s,f,rateRevision){value=vm.referenceRates.store.referenceRateCache().rates;value=cashReferenceRates(s,f,vm.referenceRates)}
    val summary=s.financialAccountSummary(f,a.id,today,stale,rates)
    val totals=summary.next.statementTotals()
    val density=androidx.compose.ui.platform.LocalDensity.current
    val window=androidx.compose.ui.platform.LocalWindowInfo.current
    val compact=with(density){window.containerSize.width.toDp()<=360.dp}||density.fontScale>1.1f
    val graph by vm.creditLimitState.collectAsStateWithLifecycle()
    val limits=graph?.takeIf{it.book.id==s.book.id}?.let{accountCreditLimit(s,f,it,a.id,today)}
    val through=maxOf(date,summary.nextDate?.let(LocalDate::parse)?:date)
    val timeline=s.cashTimeline(f,date,through,stale,rates)
    val risks=timeline.accountRisks().associateBy{it.opening.account.id}
    if(a.type==AccountType.LOAN.name) {
        FinancialLoanNext(s,a,f,summary,limits?.effectiveTotalMinor,stale,onStatement)
        YButton(word("额度与恢复","利用枠と回復"),onLimits,Modifier.testTag("finance-overview-limits"),inline=true)
    }
    if(a.type=="CREDIT")UndoLocalReview(vm,s.book.id,"single:${a.id}")
    val dueDate=summary.nextDate
    StatementEvidenceLink(vm,StatementImportSeed(s.book.id,a.id,word("核对下次扣款与账单","次回引落と請求の照合"),
        month=(dueDate?:today).take(7),paymentDate=dueDate))
    if(summary.overdue.isNotEmpty()) {
        ThemeSection(word("扣了吗？","引き落とされた？"),"PAYMENT CHECK")
        var selected by remember{mutableStateOf<String?>(null)}
        Column(Modifier.testTag("finance-overdue")) {
            summary.overdue.forEach{row->
                FinancialCompactRow(row.plan.name,listOf(row).cashLabel(c),row.bill.date,"finance-overdue-${row.bill.id}"){selected=row.bill.id}
            }
        }
        summary.overdue.firstOrNull{it.bill.id==selected}?.let{row->
            DebitCheckSheet(s,row,{selected=null},onObserved,onBillAmount,onRecord,onActual)
        }
    }
    val waiting=s.repayments.filter{it.debtAccountId==a.id&&!it.platformConfirmed&&s.visibleEvents.any{e->e.id==it.eventId}}
    if(waiting.isNotEmpty()) {
        ThemeSection(word("已付款待确认","支払済み・確認待ち"),"AWAITING CLEARING")
        YText(word("实际资金已按付款记录扣除。分配到本期的已付金额不再重复备款；尚未分配的付款请核对对应义务。","実資金は支払記録で出金済み。当期に充当した支払額を再度準備せず、未充当分は対象債務を確認してください。"),11)
        waiting.forEach{p->val e=s.visibleEvents.first{it.id==p.eventId}
            RecordFacts(listOf(word("实际付款","実支払") to (e.date+" · "+s.accountMoney(e).display()),word("目标本金","返済先元金") to financialAmount(c,p.principalMinor)))
            YButton(word("核对这笔实际付款","この実支払を確認"),{onRecord(e)},Modifier.testTag("finance-pending-${e.id}"))
        }
    }
    YButton(word("记录还款","返済を記録"),{onRepayDate(summary.nextDate)},Modifier.testTag("finance-overview-repay"),primary=true)
    val banks=summary.next.groupBy{it.cashAccountId}
    val ids=summary.next.map{it.bill.id}.toSet()
    val deadlines=f.rules.filter{it.accountId==a.id}.groupBy{it.mode}.values.mapNotNull{versions->versions.filter{it.effectiveFrom<=today}.maxWithOrNull(compareBy<FinancialRuleEntity>{it.effectiveFrom}.thenBy{it.version})}.flatMap{vm.repository.json.decodeFromString<FinancialRuleVersion>(it.json).deadlines}.filter{it.billId in ids}
    @Composable fun FundingContent() {
    val byBank=summary.nextRequests.groupBy{it.request.paymentAccountId}
    (banks.keys+byBank.keys).forEach{id->
        val rows=banks[id].orEmpty()
        val requests=byBank[id].orEmpty()
        requests.forEach{fund->
            YLink(fund.request.originalPeriod+" · "+(if(fund.platform)word("平台确定额","返済先の確定額")else word("本地组成","帳簿の内訳"))+" · "+
                outlookAmount(c.name,fund.minor,fund.estimated),{onStatement(fund.request.paymentDate.take(7))})
            if(fund.pendingDetails)YText(word("另有明细待核","未照合の明細あり"),12)
        }
        val bank=s.accounts.firstOrNull{it.id==id&&!AccountType.valueOf(it.type).debt}
        FinancialFundingGroup(a.type==AccountType.CREDIT.name,id) {
            if(a.type==AccountType.CREDIT.name)RecordFacts(listOf(word("付款账户","引落口座") to (bank?.let{it.name+" · "+it.currency}?:word("尚未确定","未定"))))
            else YText(bank?.name?:word("付款账户未确定","引落口座未定"),18)
            if(bank==null&&rows.any{it.rollingMinor!=0L})YButton(word("补齐付款账户","引落口座を補完"),{onDebtReason("BILL_PAYMENT_ACCOUNT")})
            else if(bank!=null) {
                val bc=Currency.valueOf(bank.currency);val current=s.cashBalanceAt(bank,today)
                val ownNeed=(rows.map{it.rollingMinor}+requests.map{it.minor}).knownTotal()
                val estimated=c!=bc||rows.any{!it.bill.confirmed}||requests.any{it.estimated}
                val rate=rates.filter{it.base==c&&it.quote==bc&&it.date<=today}.maxByOrNull{it.date}
                val need=if(!bank.active)null else if(c==bc)ownNeed else ownNeed?.let{rate?.convert(Money(c,it))?.minor}
                val currentGap=need?.let{Math.subtractExact(it,current).coerceAtLeast(0)}
                val after=timeline.steps.lastOrNull{it.item.accountId==id}
                val fundingFacts=listOf(word("当前实际资金","現在の実資金") to Money(bc,current).display(),word("本次需备款","今回必要な資金") to (if(requests.isEmpty()&&rows.any{it.paidTowardEstimateMinor!=null})rows.cashLabel(c) else outlookAmount(bc.name,need,estimated)),word("当前备款缺口","現在の資金不足") to ((if(estimated&&need!=null)"≈ "else"")+financialAmount(bc,currentGap)))
                RecordFacts(if(a.type==AccountType.CREDIT.name)fundingFacts.take(1)else fundingFacts)
                if(a.type!=AccountType.CREDIT.name)YText(word("扣款日资金预测","引落日の予測"),14)
                RecordFacts(listOf(word("期末余额 · 不含预计收入","期末残高・見込み収入なし") to ((if(after?.baselineEstimated==true)"≈ "else"")+financialAmount(bc,after?.baselineAfterMinor)),word("含预计收入","収入見込みあり") to ((if(after?.includingEstimated==true)"≈ "else"")+financialAmount(bc,after?.includingIncomeAfterMinor))))
                if(a.type==AccountType.CREDIT.name)RecordFacts(fundingFacts.drop(1))
                if(currentGap?.let{it>0}==true)YText(word("现在：该付款账户资金不足。其他账户资金不等于已转入。","現在：この引落口座の資金が不足。他口座の残高は振替済み資金ではありません。"),12,color=LocalYohaku.current.warm)
                if(currentGap!=null&&currentGap>0)StatementEvidenceLink(vm,StatementImportSeed(s.book.id,bank.id,
                    word("核对付款账户缺口","引落口座の不足額を照合")+" · "+Money(bc,currentGap).display(),
                    month=(dueDate?:today).take(7),paymentDate=dueDate))
                BalanceGapActions(bank)
                risks[id]?.let{risk->
                    RiskConclusion(risk)
                    if(risk.firstRiskDate!=null||risk.incompleteDate!=null)RecordFacts(listOf(risk.baselineMaximumGapFact()))
                }
                YText(word("含其他账单、周期、在途及主动预留；金额或折算缺失时保持未知。","他の請求・定期予定・振替途中・資金確保を含み、不明な金額・換算は不明のまま表示します。"),11)
                val other=s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt&&it.id!=bank.id}.sortedByDescending{it.currency==bank.currency}.firstOrNull()
                if(other!=null&&onFund!=null)YButton(word("安排账户转入","口座への振替を記録"),{onFund?.invoke(other.id,bank.id)},Modifier.testTag("finance-fund-transfer-${bank.id}"),haptic=Haptic.Compose)
                if(onFund!=null)YLink(word("补记已实际到账收入","実入金の記録を補完"),{onFund(bank.id,null)},haptic=Haptic.Compose)
            }
        }
    }
    }
    if(a.type==AccountType.CREDIT.name)ThemeAuditPanel(if(compact)word("先看付款账户","実際の引落口座")else word("先看实际付款账户","まず、実際の引落口座"),Modifier.testTag("finance-card-funding")) {
        if(banks.isEmpty()&&summary.nextRequests.isEmpty())YText(word("目前没有已知待扣款。","現在、既知の引落予定はありません。"),12)
        FundingContent()
        RecordFacts(listOf(word("当前未偿本金","現在の未返済元金") to Money(c,s.cashBalanceAt(a,today)).display(),
            word("≈ 可用额度 / 非现金","≈ 利用可能額・現金ではない") to financialAmount(c,limits?.effectiveTotalMinor)))
        FinancialLimitRelationship(limits?.config,c)
        YButton(word("额度与恢复","利用枠と回復"),onLimits,Modifier.testTag("finance-overview-limits"),inline=true)
        val unset=word("未填写","未入力")
        RecordFacts(listOf(FinanceMode.INSTALLMENT,FinanceMode.REVOLVING).map{mode->
            financeLabel(mode.name)+word("变更截止","変更締切") to deadlines.filter{it.changeType==mode}.joinToString(" / "){FinancialDisplayFacts.time(it.instant(),ZoneId.of(it.zoneId),language)}.ifBlank{unset}
        })
        YText(word("本地预计与平台确认分开。额度恢复依核对的规则，信用额度不作为现金；账单不再次加到欠款。未安排部分另列，不代表完整债务预测。","ローカル予測と返済先の確定額を区別。枠回復は確認した条件に従い、枠を現金に含めず、請求を残債へ重複加算しません。未設定分は別に示し、残債全体の予測とは限りません。"),11,color=LocalYohaku.current.muted)
        Column(Modifier.fillMaxWidth().testTag("finance-overview-next"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        YText(word("本期账单组成","当期請求の内訳"),14)

        YText(summary.nextDate?:word("尚无已知待付日期","既知の支払日はありません"),12)
        YText(summary.nextCashLabel(c),19,Modifier.testTag("finance-overview-amount"),number=true)
        if(summary.next.isNotEmpty()) {
            YText(when{totals.predicted==0->word("平台已确认账单","返済先の確定請求");totals.confirmed==0->word("本地预测账单","ローカル予測");else->word("含已确认与本地预测","確定・予測を含みます")},12,color=LocalYohaku.current.accent)
            summary.next.filter{it.cashIssue!=null}.forEach{r->YText(r.plan.name+" · "+cashIssue(r.cashIssue!!),11)}
            RecordFacts(listOf(word("待清偿本金","未返済元金") to financialAmount(c,totals.principalMinor),word("待清偿费用","未返済手数料") to financialAmount(c,totals.feeMinor),word("已付待确认","支払済み・確認待ち") to financialAmount(c,totals.pendingMinor),word("仍需备款","今後必要な資金") to summary.nextCashLabel(c)))
            YActionRow {
                if(vm.repository.batchRevolvingCandidates(s,f,a.id,summary.nextDate!!).isNotEmpty())YButton(word("批量转为循环还款（リボ）","まとめてリボ"),{onBatchRevolving(summary.nextDate!!)},Modifier.testTag("finance-next-batch-revolving"))
                YButton(word("查看该月账单","該当月の明細を見る"),{onStatement(summary.nextDate!!.take(7))},Modifier.testTag("finance-next-statement"))
            }
        }
        }
    }else FundingContent()
    ThemeSection(word("付款与变更","支払と変更"),"PAYMENT & DEADLINES")
    if(deadlines.isEmpty())YText(word("本期付款方式变更截止未填写，不推定机构期限。","当期の変更締切は未入力。会社別の締切を推定しません。"),11)
    deadlines.forEach{d->YText(financeLabel(d.changeType.name)+" · "+FinancialDisplayFacts.time(d.instant(),ZoneId.of(d.zoneId),LocalLanguage.current),12);if(d.instant()<vm.repository.clock.instant())YText(word("期限已过，需核查实际受理结果。","締切を過ぎています。実際の受付結果を確認してください。"),11,color=LocalYohaku.current.warm)}
    val candidates=summary.next.distinctBy{it.plan.id}.filter{r->r.plan.origin=="POOL"||r.plan.origin!="POOL_RETAINED"&&f.arrangements.none{it.originalPlanId==r.plan.id}}
    var choosing by androidx.compose.runtime.saveable.rememberSaveable(a.id){mutableStateOf(false)}
    YActionRow {
        if(candidates.isNotEmpty())YButton(word("比较 / 更改付款方式","支払方法を比較・変更"),{choosing=true},Modifier.testTag("finance-overview-compare"))
        YButton(word("查看 / 补齐用户规则","条件を確認・補完"),onRules,Modifier.testTag("finance-overview-rules"))
    }
    if(choosing)YSheet(word("选择付款安排","支払予定を選択"),{choosing=false}) {
        candidates.forEach{r->FinancialCompactRow(r.plan.name,listOf(r).cashLabel(c),r.bill.date,"finance-compare-candidate-${r.plan.id}"){choosing=false;onCompare(r.plan.id)}}
    }
    if(a.type==AccountType.LOAN.name)FinancialLoanSchedule(summary,c,stale,onPlan)
    val groups=s.debtAttentionItems(a,f,summary,today).groupBy{it.reason}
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
    originalPeriods.forEach{original->YButton(word("核对原账期","元の請求期間を照合")+" · "+original,{period=original},Modifier.fillMaxWidth().testTag("finance-period-"+original))}
    period?.let{FinancialRequestSheet(s,f,vm,a,it,null,{period=null},{bill->period=null;onPeriod(bill)})}
    val covered=summary.requests.flatMap{it.covered}.toSet()
    val separate=s.periodCashRows(f,summary.rows,s.periodRefunds(f,summary.rows)).filter{it.bill.date.startsWith(month)&&it.bill.id !in covered}
    val monthNeed=(separate.map{it.rollingMinor}+requests.map{it.minor}).knownTotal()
    ThemeAuditPanel(month,Modifier.testTag("finance-statement-total")) {
        val known=rows.isNotEmpty()&&rows.none{it.cashIssue=="STALE_PLAN"}
        YText(if(requests.isNotEmpty())outlookAmount(c.name,monthNeed,separate.any{!it.bill.confirmed}||requests.any{it.estimated})else if(rows.isEmpty())"—"else if(!known)word("待核对","要確認")else outlookAmount(c.name,total.totalMinor,total.predicted>0),34,Modifier.testTag("finance-statement-amount"),number=known)
        YText(word("按有效扣款日期归属，不按消费月份筛选。","適用された引落日で集計し、利用月では絞り込みません。"),11)
        if(rows.isNotEmpty())RecordFacts(listOf(word("待清偿本金","未返済元金") to financialAmount(c,total.principalMinor),word("待清偿费用","未返済手数料") to financialAmount(c,total.feeMinor),word("已确认 / 预测期数","確定・予測の回数") to "${total.confirmed} / ${total.predicted}",word("仍需备款","今後必要な資金") to outlookAmount(c.name,monthNeed,separate.any{!it.bill.confirmed}||requests.any{it.estimated})))
        else if(requests.isEmpty())YText(word("该月没有已保存账单；不代表没有尚未安排的债务。","この月に保存済みの請求はありません。予定未補完の債務がないことは意味しません。"),12)
    }
    StatementEvidenceLink(vm,StatementImportSeed(s.book.id,a.id,word("核对本月账单组成","支払月の請求内訳を照合"),month=month,
        paymentDate=rows.map{it.bill.date}.distinct().singleOrNull()))
    rows.groupBy{it.bill.date}.toSortedMap().forEach{(date,bills)->
        val totals=bills.statementTotals()
        ThemeAuditPanel(date,Modifier.testTag("statement-date-$date")) {
            val known=bills.none{it.cashIssue=="STALE_PLAN"||it.outstanding.feeUnknown}
            YText(if(known)outlookAmount(c.name,totals.totalMinor,totals.predicted>0)else word("待核对","要確認"),24,number=known)
            RecordFacts(listOf(word("已确认 / 预测笔数","確定・予測の件数") to "${totals.confirmed} / ${totals.predicted}",
                word("已付待确认","支払済み・確認待ち") to financialAmount(c,totals.pendingMinor),
                word("逐笔未付（整期覆盖另计）","個別の未払額（期間対象分を含む）") to bills.cashLabel(c),
                word("付款账户","引落口座") to bills.map{r->s.accounts.firstOrNull{it.id==r.bill.paymentAccountId}?.name?:word("未确定","未定")}.distinct().joinToString(" / ")))
            if(bills.any{it.outstanding.totalMinor>0&&it.cashRequiredMinor!=0L})YButton(word("记录还款","返済を記録"),{onRepayDate(date)},Modifier.testTag("statement-repay-date-$date"),primary=true)
            if(vm.repository.batchRevolvingCandidates(s,f,a.id,date).isNotEmpty())YButton(word("批量转为循环还款（リボ）","まとめてリボ"),{onBatchRevolving(date)},Modifier.testTag("statement-batch-revolving-$date"))
        }
        Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
            bills.forEach{r->
                val type=if(r.plan.mode=="SINGLE")""else financeLabel(r.plan.mode)+" ${r.bill.number}/${f.bills.count{it.planId==r.plan.id&&it.active}} · "
                val status=when {
                    r.outstanding.settled->word("已付","支払済み")
                    r.pendingTotalMinor==null||r.pendingTotalMinor>0->word("待确认","確認待ち")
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

@Composable private fun FinancialFundingGroup(card:Boolean,id:String?,content:@Composable ColumnScope.()->Unit) {
    val modifier=Modifier.testTag("finance-funding-${id?:"unknown"}")
    if(card)Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
    else Panel(modifier,content=content)
}

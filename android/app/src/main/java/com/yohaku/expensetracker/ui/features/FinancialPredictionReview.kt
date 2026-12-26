package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun FinancialPredictionReviewContent(r:FinancialPredictionReview,vm:AppViewModel,actions:FinancialIssueActions,onOpening:(String)->Unit) {
    val refreshed by vm.financialReviewRefreshed.collectAsStateWithLifecycle()
    val currency=Currency.valueOf(r.plan.currency);val t=LocalYohaku.current
    val previous=r.before.finance.plans.firstOrNull{it.id==r.plan.id}
    val actualRemaining=Math.subtractExact(r.originalPrincipalMinor,r.facts.principalFacts().filter{it.date<=r.facts.asOf}.fold(0L){sum,p->Math.addExact(sum,p.principalMinor)})
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(15.dp)) {
        if(refreshed)FinanceRefreshed()
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            YText(r.plan.name,t.type.section,Modifier.weight(1f))
            if(r.sourceEstimated)YStatusTag(word("估算","概算"))
        }
        when(val calculation=r.calculation) {
            is Calculation.Incomplete->if("plan.retainedBillExceedsPrincipal" in calculation.fields&&previous!=null)
                RetainedIssue(r.before.ledger,r.before.finance,previous,calculation.amounts,vm,r.facts.retainedBills.singleOrNull()?.date,onOpening)
            else FinancialReadiness(RuleReadiness.Incomplete(calculation.fields),word("还不能保存","まだ保存できません"),actions)
            is Calculation.Unsupported->FinancialCalculationResult(calculation,currency,compact=true)
            is Calculation.CannotSettle->FinancialCalculationResult(calculation,currency,compact=true)
            is Calculation.Ready->{
                // Retained bills can have confirmed amounts and partial payments absent from the rule projection.
                val open=remember(r){r.bills.map{r.before.ledger.billOutstanding(it)}.filter{it.hasUnpaidObligation}}
                val (overdue,upcoming)=open.partition{it.bill.date<r.facts.asOf}
                val dates=upcoming.groupBy{it.bill.date}
                val equal=upcoming.map{it.knownTotalMinor}.distinct().singleOrNull()?.takeIf{dates.size>1&&dates.size==upcoming.size}
                val left=calculation.value.principalLeft()?:SchedulePrincipalLeft(0,actualRemaining)
                ResultFigures(listOfNotNull(
                    if(equal!=null)ResultFigure(word("接下来每期","今後の各回"),Money(currency,equal).display()+" × ${upcoming.size}")
                    else dates.keys.minOrNull()?.let{date->ResultFigure(word("下次待付","次回の支払")+"\n"+date,
                        financialAmount(currency,dates.getValue(date).map{it.knownTotalMinor}.knownTotal()),tag="prediction-next")},
                    if(dates.size>1&&equal==null)ResultFigure(if(overdue.isEmpty())word("待付合计","未払合計")else word("未逾期合计","延滞分を除く合計"),
                        financialAmount(currency,upcoming.map{it.knownTotalMinor}.knownTotal()),tag="prediction-upcoming")else null,
                    if(overdue.isNotEmpty())ResultFigure(word("逾期待付","延滞中の支払"),financialAmount(currency,overdue.map{it.knownTotalMinor}.knownTotal()),warning=true,tag="prediction-past-due")else null,
                    ResultFigure(word("待付息费","未払いの利息・手数料"),financialAmount(currency,open.map{it.feeMinor}.knownTotal())),
                    left.overdueMinor.takeIf{it>0}?.let{ResultFigure(word("逾期未还本金","延滞中の元金"),Money(currency,it).display(),warning=true,tag="prediction-overdue")},
                    left.otherMinor.takeIf{it!=0L||left.overdueMinor<=0}?.let{ResultFigure(word("还完后剩","完了後の残り"),Money(currency,it).display(),warning=it!=0L,tag="prediction-remaining")}),"prediction-result")
            }
        }
        RecordFacts(listOf(word("账户余额","口座残高") to word("不变","変化なし")))
        if(r.calculation is Calculation.Ready) {
            FinancialFullDetails(title=word("逐期金额","各回の金額"),summary=scheduleLabel(r.bills.map{it.date}),
                info=word("假设还没付的各期都在付款日付清；逾期没付的不会当作已付。还没确认的费用按付款前的余额计算。","未払いの各回を支払日に支払う前提です。延滞分は支払済みとみなしません。未確定の手数料は支払前の残高で計算します。")) {
                val definition=vm.repository.json.decodeFromString<FinancialPredictionInput>(r.plan.termsJson!!)
                r.bills.forEach{bill->Column(Modifier.testTag("prediction-review-period-${bill.number}"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    FinancialBillFacts(bill,currency)
                    val left=r.before.ledger.billOutstanding(bill).knownTotalMinor
                    if(left!=bill.totalMinor)RecordFacts(listOf(word("扣掉已还后的剩余","返済分を引いた残り") to financialAmount(currency,left)))
                    if(bill.basisJson!=null)FinancialPredictionBasis(bill,definition,r.before.finance,currency,vm,r.before.ledger,historical=bill.id in r.retainedOther.map{it.id})
                }}
            }
        }
        FinancialFullDetails("prediction-review-basis",word("依据","根拠")) {
            FinancialPlanChangeSummary("",FinancialDisplayFacts.plan(previous,r.plan,r.before.finance.bills.filter{it.planId==r.plan.id},r.bills),currency,summary=false)
            RecordFacts(listOf(word("按哪天的欠款算","残高の基準日") to r.facts.asOf,word("扣掉已还和退款后的本金","返済・返金後の元金") to Money(currency,actualRemaining).display()))
        }
    }
}

@Composable internal fun FinancialPredictionReviewActions(r:FinancialPredictionReview,vm:AppViewModel,onSaved:()->Unit,onStale:()->Unit) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val busy by vm.busy.collectAsStateWithLifecycle()
    YButton(word("保存还款计划","返済プランを保存"),{var saved=false;vm.execute(onSuccess={if(saved)onSaved()else onStale()}) {
        saved=commitFinancialDraft(draftSession){vm.repository.commitFinancialPrediction(r)}!=null
        if(saved)vm.financialPredictionReview.value=null
    }},Modifier.testTag("prediction-confirm"),primary=true,enabled=!busy&&r.calculation is Calculation.Ready)
}

@Composable internal fun FinancialPredictionBasis(bill:FinancialBillEntity,input:FinancialPredictionInput,finance:FinancialGraph,currency:Currency,vm:AppViewModel,snapshot:BookSnapshot,historical:Boolean=false,extra:@Composable ColumnScope.()->Unit={}) {
    var open by rememberSaveable(bill.id){mutableStateOf(false)}
    val basis=vm.repository.json.decodeFromString<FinancialCalculationBasis>(bill.basisJson!!)
    val t=LocalYohaku.current
    val rows=basis.ruleIds.mapNotNull{id->finance.rules.firstOrNull{it.id==id}}
    fun money(n:Long)=Money(currency,n).display()
    val principal=periodPrincipal(bill,input,basis,historical)
    YDisclosure(if(bill.confirmed||historical)word("原预测的计算依据","元の予測の計算根拠")else word("计算依据","計算根拠"),open,{open=!open},toggleTag="prediction-basis-${bill.id}") {
        if(basis.segments.isNotEmpty())InterestSegments(basis.segments,currency,bill.id)
        RecordFacts(listOfNotNull(
            basis.minimumBasisMinor?.let{word("最低月还的计算余额","最低月額の基準残高") to "${basis.minimumBasisDate} · ${money(it)}"},
            basis.assumedPrincipalMinor?.let{assumedPrincipalFact(it,principal,currency)},
            basis.additionalFeeMinor.takeIf{it>0}?.let{word("本期追加费用","この回の追加手数料") to money(it)}))
        if(basis.minimumBasisMinor==null)Column(Modifier.testTag("prediction-basis-detail-${bill.id}")){RecordFacts(listOfNotNull(
            (if(principal.balanceOnDue)word("到期时的剩余本金","支払日時点の残り元金")else word("这期付完后的本金","この回の支払後の元金")) to money(basis.remainingPrincipalMinor),
            principal.earlierFact(currency)))}
        basis.paymentSetting?.let{setting->FinancialReviewSection(word("本期的每月还款额","この回の毎月の返済額"),Modifier.testTag("pool-payment-basis-${bill.id}")){PoolPaymentSettingFacts(setting,currency)}}
        FinancialFullDetails("prediction-basis-more-${bill.id}",word("日期、还款与规则","日付・返済と計算条件")) {
            RecordFacts(listOfNotNull(
                basis.start?.let{word("计费区间","計算期間") to "$it → ${basis.end}"},
                basis.closingDate?.let{word("账单日","締日") to it},
                basis.agreementDate?.let{word("合同或消费日","契約・利用日") to it},
                basis.forecastFrom?.let{word("按哪天的欠款算","残高の基準日") to it}))
            basis.principalAdditions.forEach{fact->YText(fact.date+" · "+word("新增本金","追加元金")+" · "+money(fact.principalMinor),t.type.label,number=true)}
            basis.principalFacts.forEach{fact->YText(fact.date+" · "+(if(fact.kind=="REFUND")word("退款","返金")else word("已还本金","返済元金"))+" · "+money(fact.principalMinor),t.type.label,number=true)}
            rows.forEach{row->YText(word("计算规则 ","計算条件 ")+row.effectiveFrom+word(" 起","から"),t.type.label,color=t.muted)}
            rows.firstOrNull{it.id==bill.ruleVersionId}?.let{FinancialRuleFacts(vm.repository.json.decodeFromString<FinancialRuleVersion>(it.json),snapshot,finance.bills)}
        }
        extra()
    }
}

@Composable private fun InterestSegments(segments:List<InterestSegmentSnapshot>,currency:Currency,billId:String) {
    val t=LocalYohaku.current
    val labels=listOf(word("计费日期","計算期間"),word("余额","残高"),word("年率","年利率"),word("天数","日数"))
    val daysInfo=word("计费天数 / 全年天数","利息計算の日数 / 年間日数")
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("prediction-segments-$billId")) {
        val stacked=maxWidth<270.dp*LocalDensity.current.fontScale
        @Composable fun row(values:List<String>,header:Boolean=false) {
            val frame=if(header)Modifier.background(t.soft)else Modifier.drawBehind{
                drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}
            Column(frame.fillMaxWidth().padding(horizontal=4.dp,vertical=7.dp)) {
                if(stacked&&!header)YText(values.first(),t.type.label,number=true,color=t.muted)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    val color=if(header)t.muted else t.ink
                    if(!stacked)YText(values[0],t.type.label,Modifier.weight(1.35f),number=!header,color=color)
                    YText(values[1],t.type.label,Modifier.weight(1.35f),number=!header,color=color,textAlign=TextAlign.End)
                    YText(values[2],t.type.label,Modifier.weight(.85f),number=!header,color=color,textAlign=TextAlign.End)
                    Row(Modifier.weight(1f),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                        YText(values[3],t.type.label,number=!header,color=color)
                        if(header)YInfo(labels[3],daysInfo)
                    }
                }
            }
        }
        Column {
            row(labels,header=true)
            segments.forEach{segment->
                val date=if(segment.start==segment.end)segment.start else segment.start+(if(stacked)" → "else "\n")+segment.end
                val rate=segment.annualRate.toBigDecimal().movePointRight(2).stripTrailingZeros().toPlainString()+"%"
                row(listOf(date,Money(currency,segment.balanceMinor).display(),rate,"${segment.days}/${segment.yearDays}"))
            }
        }
    }
}

/** Overdue principal of one period and of the periods before it, as the calculation behind them saw it. */
internal data class PeriodPrincipal(val overdueMinor:Long,val earlierOverdueMinor:Long,val paidAfterDue:Boolean) {
    /** The calculated balance is the one of the payment date, not the one after paying. */
    val balanceOnDue get()=overdueMinor>0||paidAfterDue
}
/** A period kept from an earlier calculation ([historical]) says nothing about what the current one leaves overdue before it. */
internal fun periodPrincipal(bill:FinancialBillEntity,input:FinancialPredictionInput,basis:FinancialCalculationBasis,historical:Boolean):PeriodPrincipal {
    val date=bill.predictedDate?:bill.date
    return PeriodPrincipal((bill.predictedPrincipalMinor?:bill.principalMinor)?.let{input.overduePrincipal(bill.number,date,it,basis)}?:0,if(historical)0 else input.earlierOverduePrincipal(date),input.paidAfterDue(bill.number,date,basis))
}
@Composable internal fun assumedPrincipalFact(assumedMinor:Long,principal:PeriodPrincipal,currency:Currency)=
    if(principal.overdueMinor>0)word("逾期未付，不算已还","延滞中・返済済みに含めない") to Money(currency,principal.overdueMinor).display()
    else word("本期假设还的本金","この回で返済と仮定する元金") to Money(currency,assumedMinor).display()
@Composable internal fun PeriodPrincipal.earlierFact(currency:Currency)=(word("其中之前逾期未付","うち以前の回の延滞分") to Money(currency,earlierOverdueMinor).display()).takeIf{earlierOverdueMinor>0}

/** What the latest calculation expects for a period whose own amounts are already fixed. */
@Composable internal fun FinancialProjectionFacts(projection:FinancialPeriodProjection,input:FinancialPredictionInput,currency:Currency) {
    val basis=projection.basis
    val assumed=basis.assumedPrincipalMinor?.takeIf{basis.forecastFrom!=null}?:return
    val principal=PeriodPrincipal(input.overduePrincipal(projection.number,projection.date,projection.principalMinor,basis),input.earlierOverduePrincipal(projection.date),input.paidAfterDue(projection.number,projection.date,basis))
    RecordFacts(listOfNotNull(
        (if(principal.balanceOnDue)word("按最新资料算，到期时的剩余本金","最新情報での支払日時点の残り元金")else word("按最新资料算，付完后的本金","最新情報での支払後の元金")) to Money(currency,basis.remainingPrincipalMinor).display(),
        principal.earlierFact(currency),assumedPrincipalFact(assumed,principal,currency)))
}

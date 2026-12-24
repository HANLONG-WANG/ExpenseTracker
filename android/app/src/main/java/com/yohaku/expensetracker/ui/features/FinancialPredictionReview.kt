package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun FinancialPredictionReviewContent(r:FinancialPredictionReview,vm:AppViewModel,onOpening:(String)->Unit) {
    val refreshed by vm.financialReviewRefreshed.collectAsStateWithLifecycle()
    val currency=Currency.valueOf(r.plan.currency)
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(15.dp)) {
        if(refreshed)FinanceRefreshed()
        val previous=r.before.finance.plans.firstOrNull{it.id==r.plan.id}
        FinancialPlanChangeSummary(r.plan.name,FinancialDisplayFacts.plan(previous,r.plan,r.before.finance.bills.filter{it.planId==r.plan.id},r.bills),currency)
        when(val calculation=r.calculation) {
            is Calculation.Incomplete->if("plan.retainedBillExceedsPrincipal" in calculation.fields&&previous!=null)
                RetainedIssue(r.before.ledger,r.before.finance,previous,calculation.amounts,vm,r.facts.retainedBills.singleOrNull()?.date,onOpening)
            else FinancialReadiness(RuleReadiness.Incomplete(calculation.fields),word("预测需要补充或核对","予測に必要な情報・確認"))
            is Calculation.Unsupported->FinancialCalculationResult(calculation,currency,compact=true)
            is Calculation.CannotSettle->FinancialCalculationResult(calculation,currency,compact=true)
            is Calculation.Ready->Unit
        }
        val actualRemaining=Math.subtractExact(r.originalPrincipalMinor,r.facts.principalFacts().filter{it.date<=r.facts.asOf}.fold(0L){sum,p->Math.addExact(sum,p.principalMinor)})
        RecordFacts(listOf(word("计算基准日","計算基準日") to r.facts.asOf,word("实际清偿 / 退款后的来源本金","実返済・返金後の対象元金") to Money(currency,actualRemaining).display()))
        YText(word("已确认、有付款关联和已过期的原账单保留。只假设未来未付本金在对应付款日支付；逾期未付部分不当作已偿还。","確定・支払関連・期日経過の元請求は保持します。将来の未払元金のみ支払日に支払うと仮定し、延滞の未払分を返済済みにはしません。"),11,color=LocalYohaku.current.muted)
        YText(word("未确认本期费用先按付款前余额计算，假设付款影响后续计费；实际清偿按确认日期进入计费余额。","未確定の当期費用は支払前残高から計算し、仮定する支払は後続の計算に反映します。実返済は確定日から計算残高に反映します。"),11,color=LocalYohaku.current.muted)
        if(r.sourceEstimated)YText(word("原消费账户入账尚为预计；此计划也保留预计性质。","元の利用額の口座計上は見込みです。このプランも見込みとして扱います。"),11,color=LocalYohaku.current.warm)
        YText(word("保存只更新预测；已确认金额、原消费、实际资金与欠款余额不变。","保存で更新するのは予測です。確定金額・元の支出・実資金・借入残高は変わりません。"),11,color=LocalYohaku.current.muted)
        when(val calculation=r.calculation) {
            is Calculation.Ready->{
                val remaining=calculation.value.lastOrNull()?.basis?.remainingPrincipalMinor?:actualRemaining
                YText(word("预测范围后的剩余本金：","予測範囲後の残元金：")+Money(currency,remaining).display(),14,Modifier.testTag("prediction-remaining"))
                FinancialFullDetails {
                r.bills.forEach{bill->Column(Modifier.testTag("prediction-review-period-${bill.number}"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    FinancialBillFacts(bill,currency)
                    RecordFacts(listOf(word("实际清偿后本期待付","実返済後の当期残額") to financialAmount(currency,r.before.ledger.billOutstanding(bill).knownTotalMinor)))
                    calculation.value.firstOrNull{it.period.number==bill.number}?.let{FinancialProjectionFacts(it.basis,currency)}
                    if(bill.basisJson!=null)FinancialPredictionBasis(bill,r.before.finance,currency,vm,r.before.ledger,historical=bill.id in r.retainedOther.map{it.id})
                }}
                }
            }
            else->Unit
        }

    }
}

@Composable internal fun FinancialPredictionReviewActions(r:FinancialPredictionReview,vm:AppViewModel,onSaved:()->Unit,onStale:()->Unit) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val busy by vm.busy.collectAsStateWithLifecycle()
    YButton(word("确认保存预测计划","予測プランを保存"),{var saved=false;vm.execute(onSuccess={if(saved)onSaved()else onStale()}) {
        saved=commitFinancialDraft(draftSession){vm.repository.commitFinancialPrediction(r)}!=null
        if(saved)vm.financialPredictionReview.value=null
    }},Modifier.testTag("prediction-confirm"),primary=true,enabled=!busy&&r.calculation is Calculation.Ready)
}

@Composable internal fun FinancialPredictionBasis(bill:FinancialBillEntity,finance:FinancialGraph,currency:Currency,vm:AppViewModel,snapshot:BookSnapshot,historical:Boolean=false,extra:@Composable ColumnScope.()->Unit={}) {
    var open by rememberSaveable(bill.id){mutableStateOf(false)}
    val basis=vm.repository.json.decodeFromString<FinancialCalculationBasis>(bill.basisJson!!)
    val t=LocalYohaku.current
    val rows=basis.ruleIds.mapNotNull{id->finance.rules.firstOrNull{it.id==id}}
    fun money(n:Long)=Money(currency,n).display()
    YDisclosure(if(bill.confirmed||historical)word("原预测的计算依据","元の予測の計算根拠")else word("计算依据","計算根拠"),open,{open=!open},toggleTag="prediction-basis-${bill.id}") {
        RecordFacts(listOfNotNull(
            basis.minimumBasisMinor?.let{word("最低月还的计算余额","最低月額の基準残高") to "${basis.minimumBasisDate} · ${money(it)}"},
            basis.start?.let{word("计费区间","計算期間") to "$it → ${basis.end}"},
            basis.closingDate?.let{word("账单日","締日") to it},
            basis.agreementDate?.let{word("合同或消费日","契約・利用日") to it},
            basis.forecastFrom?.let{word("按哪天的欠款算","残高の基準日") to it},
            basis.assumedPrincipalMinor?.let{word("本期假设还的本金","この回で返済と仮定する元金") to money(it)},
            basis.additionalFeeMinor.takeIf{it>0}?.let{word("本期追加费用","この回の追加手数料") to money(it)}))
        if(basis.minimumBasisMinor==null)Column(Modifier.testTag("prediction-basis-detail-${bill.id}")){RecordFacts(listOf(word("这期付完后的本金","この回の支払後の元金") to money(basis.remainingPrincipalMinor)))}
        basis.paymentSetting?.let{setting->FinancialReviewSection(word("本期的每月还款额","この回の毎月の返済額"),Modifier.testTag("pool-payment-basis-${bill.id}")){PoolPaymentSettingFacts(setting,currency)}}
        basis.segments.forEach{segment->
            YText(segment.start+" → "+segment.end,t.type.label,number=true)
            RecordFacts(listOf(word("计费余额","計算対象残高") to money(segment.balanceMinor),word("年率","年利率") to (segment.annualRate.toBigDecimal().movePointRight(2).stripTrailingZeros().toPlainString()+"%"),word("天数 / 全年天数","日数・年間日数") to "${segment.days} / ${segment.yearDays}"))
        }
        basis.principalAdditions.forEach{fact->YText(fact.date+" · "+word("新增本金","追加元金")+" · "+money(fact.principalMinor),t.type.label,number=true)}
        basis.principalFacts.forEach{fact->YText(fact.date+" · "+(if(fact.kind=="REFUND")word("退款","返金")else word("已还本金","返済元金"))+" · "+money(fact.principalMinor),t.type.label,number=true)}
        rows.forEach{row->YText(word("计算规则 ","計算条件 ")+row.effectiveFrom+word(" 起","から"),t.type.label,color=t.muted)}
        rows.firstOrNull{it.id==bill.ruleVersionId}?.let{FinancialRuleFacts(vm.repository.json.decodeFromString<FinancialRuleVersion>(it.json),snapshot,finance.bills)}
        extra()
    }
}

/** What the latest calculation expects for a period whose own amounts are already fixed. */
@Composable internal fun FinancialProjectionFacts(basis:FinancialCalculationBasis,currency:Currency) {
    val assumed=basis.assumedPrincipalMinor?.takeIf{basis.forecastFrom!=null}?:return
    RecordFacts(listOf(word("按最新资料算，付完后的本金","最新情報での支払後の元金") to Money(currency,basis.remainingPrincipalMinor).display(),word("本期假设还的本金","この回で返済と仮定する元金") to Money(currency,assumed).display()))
}

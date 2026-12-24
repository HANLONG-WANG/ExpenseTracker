package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** What is left of one plan: the amount still owed first, then how far it has been paid. */
@Composable internal fun FinancialPlanProgressView(p:FinancialPlanProgress,plan:FinancialPlanEntity) {
    val currency=Currency.valueOf(plan.currency);val t=LocalYohaku.current
    val unknown=word("未知","不明")
    fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
    val paid=p.listedPeriods-p.unpaidPeriods
    Column(Modifier.testTag("finance-progress-${plan.id}"),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            YText(word("还要付","残りの支払"),t.type.label,color=t.muted)
            YInfo(word("还要付","残りの支払"),word("按现有安排逐期付款、不再新增借入、退款或变更时的金额。其中的利息费用还没有发生。","現在の予定どおりに支払い、追加借入・返金・変更がない場合の金額です。利息・手数料はまだ発生していません。"))
        }
        YText(amount(p.totalMinor),t.type.number,number=true)
        YText(word("本金 ","元金 ")+amount(p.principalMinor)+" · "+word("利息费用 ","利息・手数料 ")+amount(p.feeMinor),t.type.body,number=true)
        YProgress(fraction=if(p.listedPeriods==0)0f else paid.toFloat()/p.listedPeriods)
        YText(word("已还 $paid/${p.listedPeriods} 期","返済済み $paid/${p.listedPeriods} 回")+(p.lastDate?.let{word(" · 到 "," ・最終 ")+it}?:"")+
            (if(p.predictedPeriods>0&&p.confirmedPeriods>0)word(" · 平台确认 ${p.confirmedPeriods} 期"," ・返済先が確定 ${p.confirmedPeriods} 回")else ""),t.type.label,color=t.muted,number=true)
        if(p.nextPayment.isNotEmpty())YText(p.nextLabel(currency),t.type.section,number=true)
        val warnings=p.warnings(currency)
        if(warnings.isNotEmpty())YActionRow{warnings.forEach{YStatusTag(it,warning=true)}}
        if(p.pendingMinor!=0L)RecordFacts(listOf(word("还需准备","これから必要な資金") to outlookAmount(currency.name,p.cashRequiredMinor,p.predictedPeriods>0)))
    }
}

/** Where a loan account's contracts and plans live; the amounts themselves are on those pages. */
@Composable internal fun FinancialLoanDirectory(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,onPlans:()->Unit,onContracts:()->Unit) {
    if(a.type!=AccountType.LOAN.name)return
    val contracts=f.contracts.filter{it.accountId==a.id}
    val plans=f.plans.count{it.accountId==a.id&&it.active&&it.mode!="SINGLE"}
    ThemeSection(word("合同与计划","契約とプラン"))
    FinancialCompactRow(word("借款合同","借入契約"),if(contracts.isEmpty())word("暂无","なし")else word("剩 ","残り ")+Money(Currency.valueOf(a.currency),contracts.sumOf{s.contractRemaining(f,it)}).display(),
        if(contracts.isEmpty())"" else word("${contracts.size} 份","${contracts.size} 件"),"loan-contracts",onContracts)
    FinancialCompactRow(word("还款计划","返済プラン"),word("$plans 个","$plans 件"),"","loan-plans",onPlans)
    if(contracts.any{it.mode=="CREDIT_LINE"}&&f.plans.none{it.accountId==a.id&&it.origin=="POOL"&&it.active})
        ReviewWarning(word("循环借入还没有还款计划","循環借入の返済プランがありません"),Modifier.testTag("loan-pool-missing")){YLink(word("去建立","プランを作成"),onPlans,Modifier.testTag("loan-pool-create"),arrow=true)}
}

/** The plan that repays a contract: its own, or the account's common pool it was merged into. */
internal fun FinancialGraph.contractPlanNames(c:DebtContractEntity):Pair<List<String>,List<String>> {
    val links=contractPlans.filter{it.contractId==c.id}.map{it.planId}.toSet()
    fun owns(plan:FinancialPlanEntity)=plan.id in links||c.fundingEventId!=null&&plan.sourceEventId==c.fundingEventId
    val merged=arrangements.mapNotNull{change->plans.first{it.id==change.targetPlanId}.takeIf(::owns)?.let(::reconciliationPool)?.name}+listOfNotNull(poolOf(c)?.name)
    return plans.filter{it.active&&it.origin!="POOL"&&owns(it)}.map{it.name} to merged.distinct()
}

@Composable internal fun FinancialContractFacts(s:BookSnapshot,f:FinancialGraph,c:DebtContractEntity) {
    val unknown=word("未填写","未入力")
    fun money(currency:String?,minor:Long?)=if(currency==null||minor==null)unknown else Money(Currency.valueOf(currency),minor).display()
    val (plans,merged)=f.contractPlanNames(c)
    if(c.fundingEventId==null)YStatusTag(word("建账前已有","記帳前からの契約"))
    RecordFacts(listOf(word("合同本金","契約元金") to money(c.currency,c.principalMinor),word("剩余本金","残元金") to money(c.currency,s.contractRemaining(f,c)))+
        listOfNotNull((word("并入循环还款计划","リボ・循環返済プランに統合") to merged.joinToString("、")).takeIf{merged.isNotEmpty()},
            (word("还款计划","返済プラン") to if(plans.isEmpty())word("尚未关联","未関連")else plans.joinToString("、")).takeIf{merged.isEmpty()||plans.isNotEmpty()}))
    if(c.fundingEventId!=null) {
        val bank=s.accounts.firstOrNull{it.id==c.fundingAccountId}
        val payer=s.accounts.firstOrNull{it.id==c.separateFeeAccountId}
        RecordFacts(listOf(word("实际到账","実入金") to ((bank?.name?:unknown)+" · "+money(bank?.currency,c.receivedMinor)),
            word("预扣费用","天引き手数料") to money(c.currency,c.withheldFeeMinor),word("另付费用","別払い手数料") to money(payer?.currency?:bank?.currency,c.separateFeeMinor)))
    }
}

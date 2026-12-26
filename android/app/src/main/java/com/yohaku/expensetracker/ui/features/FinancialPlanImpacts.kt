package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.db.FinancialBillEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun FinancialLedgerPlanImpacts(r:FinancialLedgerReview,vm:AppViewModel,local:FinancialIssueActions) {
    if(r.planImpacts.isEmpty())return
    if(r.repaymentInput==null)ThemeSection(word("对还款计划的影响","返済プランへの影響"))
    r.planImpacts.forEach{impact->FinancialReviewSection(impact.original.name,Modifier.testTag("finance-plan-impact-${impact.original.id}")) {
        val currency=Currency.valueOf(impact.original.currency)
        val before=impact.originalBills.filter{it.active}
        val after=impact.nextBills
        fun total(rows:List<FinancialBillEntity>,s:BookSnapshot)=rows.map{s.billOutstanding(it).knownTotalMinor}.knownTotal()
        fun fees(rows:List<FinancialBillEntity>,s:BookSnapshot):Long? {
            if(rows.any{s.billOutstanding(it).feeMinor==null})return null
            return rows.fold(0L){sum,b->Math.addExact(sum,s.billOutstanding(b).feeMinor!!)}
        }
        val unknown=word("未知","不明")
        fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
        RecordFacts(listOfNotNull(word("待付合计","未払合計") to (amount(total(before,r.before.ledger))+" → "+amount(total(after,r.after))),
            (word("待付利息费用","未払いの利息・手数料") to (amount(fees(before,r.before.ledger))+" → "+amount(fees(after,r.after)))).takeIf{fees(before,r.before.ledger)!=fees(after,r.after)}))
        if(impact.updatesPrediction)YText(word("预测同时更新","予測も同時に更新"),LocalYohaku.current.type.label,color=LocalYohaku.current.accent)
        val actions=forecastIssueActions(r.before,impact.original.id,vm,local){vm.financialLedgerReview.value=null}
        impact.issue?.let{FinancialIssueRow(it.name,planImpactIssue(it),warning=false,onFix=actions(it.name))}
        when(val result=impact.forecast?.calculation) {
            is Calculation.Incomplete->FinancialReadiness(RuleReadiness.Incomplete(result.fields),word("此计划暂不能自动重算","この予定は自動再計算できません"),actions)
            is Calculation.Unsupported->FinancialCalculationResult(result,currency,compact=true)
            is Calculation.CannotSettle->FinancialCalculationResult(result,currency,compact=true)
            else->Unit
        }
        FinancialFullDetails(tag="finance-plan-impact-detail-${impact.original.id}",title=word("逐期变化","各回の変化"),summary=word("${after.size} 期","${after.size} 回")) {
        (before+after).distinctBy{it.id}.sortedWith(compareBy<FinancialBillEntity>{it.date}.thenBy{it.number}).forEach{bill->
            val old=before.firstOrNull{it.id==bill.id};val next=after.firstOrNull{it.id==bill.id}
            FinancialReviewSection(word("第${bill.number}期","第${bill.number}回"),Modifier.testTag("finance-plan-impact-period-${impact.original.id}-${bill.number}")) {
                RecordFacts(listOf(word("日期","日付") to ((old?.date?:"—")+" → "+(next?.date?:"—")),
                    word("本金","元金") to ((old?.let{amount(it.principalMinor)}?:"—")+" → "+(next?.let{amount(it.principalMinor)}?:"—")),
                    word("利息 / 费用","利息・手数料") to ((old?.let{amount(it.feeMinor)}?:"—")+" → "+(next?.let{amount(it.feeMinor)}?:"—")),
                    word("待付","未払額") to (amount(if(old==null)0L else r.before.ledger.billOutstanding(old).knownTotalMinor)+" → "+amount(if(next==null)0L else r.after.billOutstanding(next).knownTotalMinor))))
            }
        }
        }
    }}
}

@Composable internal fun planImpactIssue(issue:FinancialPlanImpactIssue)=when(issue) {
    FinancialPlanImpactIssue.POOL_OPENING_CHANGED->word("期初日期或金额已变","期首日・金額が変更済み")
    FinancialPlanImpactIssue.RETAINED_POOL->word("已归入循环计划，金额不变","リボに統合済み・金額変更なし")
    FinancialPlanImpactIssue.RETAINED_ARRANGEMENT->word("仍按原账单核对","元の請求で照合")
    FinancialPlanImpactIssue.MANUAL->word("手动计划不自动重算","手動プランは自動再計算なし")
    FinancialPlanImpactIssue.SOURCE_CHANGED->financialIssueTitle("plan.sourceChanged")
    FinancialPlanImpactIssue.SOURCE_REMOVED->word("原记录在回收站，计划保留","元の記録はごみ箱・プランは維持")
    FinancialPlanImpactIssue.ACCOUNT_INACTIVE->word("计划所在账户已停用","プランの口座が停止中")
    FinancialPlanImpactIssue.PAYMENT_ACCOUNT->financialIssueTitle("pool.paymentAccount")
    FinancialPlanImpactIssue.OPENING_PRINCIPAL->word("可用期初本金已变","利用可能な期首元金が変更済み")
    FinancialPlanImpactIssue.CONTRACT_PRINCIPAL->word("合同与计划本金不符","契約とプランの元金が不一致")
}

/** A forecast may include an unsaved payment or reconciliation. Only edit the saved plan,
 * bill or rule, and return to the draft so the parent must preview its changes again. */
@Composable internal fun forecastIssueActions(
    before:FinancialReviewState,planId:String,vm:AppViewModel,local:FinancialIssueActions,onReturn:()->Unit
):FinancialIssueActions {
    val s=before.ledger
    val f=before.finance
    val plan=f.plans.firstOrNull{it.id==planId&&it.active}?:return local
    val account=s.accounts.first{it.id==plan.accountId}
    val input=remember(plan.termsJson){plan.termsJson?.let{vm.repository.json.decodeFromString<FinancialPredictionInput>(it)}}
    val unknown=f.bills.firstOrNull{it.planId==plan.id&&it.active&&it.principalMinor==null}
    var editor by rememberSaveable(planId){mutableStateOf<String?>(null)}
    val close={editor=null;onReturn()}
    when(editor){
        "bill"->if(unknown!=null)FinancialBillConfirmationEditor(s,account.id,unknown,Currency.valueOf(account.currency),vm,close)
        "rule"->if(input!=null)PoolRuleEditor(s,account,f,input.mode,input.terms.agreementDate,vm,close)
        "plan"->if(plan.origin=="POOL")FinancialPoolEditor(s,account,f,plan,vm,close)
            else FinancialPredictionEditor(s,account,f,plan,vm,close)
    }
    return {code->
        local(code)?:when {
            code=="plan.confirmedPrincipal"||code=="plan.overduePrincipal"->unknown?.let{ {editor="bill"} }
            input==null->null
            code.substringBefore('.') in setOf("rule","interest","revolving","installment","loan","billing")||code=="prediction.cannotSettle"->{ {editor="rule"} }
            code in setOf("arrangement.refreshOriginal","PAYMENT_ACCOUNT","POOL_OPENING_CHANGED","OPENING_PRINCIPAL","CONTRACT_PRINCIPAL","SOURCE_CHANGED")||
                code.startsWith("pool.")||code.startsWith("plan.")||code.startsWith("prediction.")->{ {editor="plan"} }
            else->null
        }
    }
}

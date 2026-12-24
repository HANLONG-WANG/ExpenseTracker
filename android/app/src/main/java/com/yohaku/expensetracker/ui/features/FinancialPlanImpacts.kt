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

@Composable internal fun FinancialLedgerPlanImpacts(r:FinancialLedgerReview) {
    r.repaymentInput?.let{input->
        val unallocated=r.unallocatedPrincipalMinor
        if(unallocated>0)YText(word("还没选算在哪期的已还本金：","充当先が未定の返済元金：")+Money(Currency.valueOf(r.after.accounts.first{it.id==input.debtAccountId}.currency),unallocated).display(),12,color=LocalYohaku.current.warm)
    }
    if(r.planImpacts.isEmpty())return
    ThemeSection(word("对还款计划的影响","返済プランへの影響"))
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
        impact.issue?.let{YText(planImpactIssue(it),LocalYohaku.current.type.label,color=LocalYohaku.current.muted)}
        when(val result=impact.forecast?.calculation) {
            is Calculation.Incomplete->FinancialReadiness(RuleReadiness.Incomplete(result.fields),word("此计划暂不能自动重算","この予定は自動再計算できません"))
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
    FinancialPlanImpactIssue.POOL_OPENING_CHANGED->word("账户的期初日期或金额变了，请重新计算循环还款计划","口座の期首日または金額が変わりました。リボ・循環返済プランを再計算してください")
    FinancialPlanImpactIssue.RETAINED_POOL->word("这份账单已归入循环还款计划，金额不变，由循环计划更新预测","この請求はリボ・循環返済プランに集約済みです。金額はそのままで、予測は循環プランで更新します")
    FinancialPlanImpactIssue.RETAINED_ARRANGEMENT->word("这是更改付款方式后保留的部分，按原账单核对","支払方法の変更後に残した分です。元の請求で確認します")
    FinancialPlanImpactIssue.MANUAL->word("各期金额由你手动填写，不会自动重算","各回の金額は手入力のため、自動では再計算しません")
    FinancialPlanImpactIssue.SOURCE_CHANGED->word("原消费或借入有修改，请重新计算这份计划","元の利用・借入が変わりました。このプランを再計算してください")
    FinancialPlanImpactIssue.SOURCE_REMOVED->word("原消费或借入已在回收站，这份计划仍保留","元の利用・借入はごみ箱にあります。このプランは残っています")
    FinancialPlanImpactIssue.ACCOUNT_INACTIVE->word("计划所在账户已停用","プランの口座が停止中です")
    FinancialPlanImpactIssue.PAYMENT_ACCOUNT->word("付款账户已停用，请换一个付款账户","引落口座が停止中です。別の口座を選んでください")
    FinancialPlanImpactIssue.OPENING_PRINCIPAL->word("期初欠款或其他计划占用的本金变了，请核对这份计划的本金","期首残債または他のプランの元金が変わりました。このプランの元金を確認してください")
    FinancialPlanImpactIssue.CONTRACT_PRINCIPAL->word("合同本金和计划本金不一致，请核对","契約元金とプランの元金が一致しません。確認してください")
}

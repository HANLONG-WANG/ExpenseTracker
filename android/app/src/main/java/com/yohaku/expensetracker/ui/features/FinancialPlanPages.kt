package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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

@Composable internal fun FinancialPlanDetail(s:BookSnapshot, finance:FinancialGraph, plan:FinancialPlanEntity, vm:AppViewModel,
    onPeriod:(String)->Unit,onHistory:(String)->Unit,onPoolPayment:(String)->Unit,onCompare:(String)->Unit,onCalculate:(String)->Unit,onReconcile:(String)->Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val t=LocalYohaku.current
    val stale=vm.repository.financialPredictionStale(s,finance,plan)
    val changes=finance.arrangements.filter{a->a.targetPlanId==plan.id||a.originalPlanId==plan.id||finance.reconciliationPool(finance.plans.first{it.id==a.targetPlanId})?.id==plan.id}
    val outdated=changes.map{a->finance.plans.first{it.id==a.targetPlanId}}.distinctBy{it.id}.filter{vm.repository.arrangementBaselineIssue(s,finance,it)!=null}
    val canChangePlan=plan.active&&(plan.origin=="POOL"||plan.origin!="POOL_RETAINED"&&finance.arrangements.none{it.originalPlanId==plan.id})
    val issue=vm.repository.predictionIssue(s,finance,plan)?.takeUnless{it=="arrangement.parentReview"}
    @Composable fun reconcile(target:FinancialPlanEntity)=YButton(word("重新核对","再確認"),{onReconcile(target.id)},Modifier.testTag("finance-reconcile-${target.id}"),primary=true,enabled=!busy)
    Column(Modifier.testTag("finance-plan-detail-${plan.id}"),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            YText(plan.name,t.type.section,Modifier.weight(1f))
            YText(financeLabel(plan.mode),t.type.label,color=t.muted)
        }
        s.planSource(plan)?.let{YText(it,t.type.label,color=t.muted,number=true)}
        if(!plan.active)YText(word("已被新计划替换，当时的金额在历史版本里。","新しいプランに置き換え済みです。当時の金額は履歴で確認できます。"),t.type.body,color=t.muted)
        outdated.forEach{target->ReviewWarning(word("原消费、退款或还款有变化，请重新核对","元の利用・返金・返済が変わりました。再確認してください")){reconcile(target)}}
        if(issue!=null&&outdated.none{it.id==plan.id})ReviewWarning((if(stale)word("资料已变，预测要重算","情報が変わったため、再計算が必要です")+"\n"else "")+confirmationReason(issue),Modifier.testTag("prediction-stale-${plan.id}"),
            action=if(!canChangePlan)null else {{YButton(word("重新计算","再計算"),{onCalculate(plan.id)},Modifier.testTag("finance-recalculate-${plan.id}"),primary=true,enabled=!busy)}})
        if(plan.active) {
            FinancialPlanProgressView(s.financialPlanProgress(finance,plan,java.time.LocalDate.now(vm.repository.clock).toString(),stale),plan)
        }
        ThemeSection(word("计划操作","プランの操作"))
        if(canChangePlan)FinancialDirectoryRow("compare",word("更改付款方式","支払方法を変更"),"finance-compare-plan-${plan.id}"){onCompare(plan.id)}
        if(plan.active&&plan.origin=="POOL")FinancialDirectoryRow("payment",word("调整每月还款额","毎月の返済額を変更"),"finance-pool-payment-${plan.id}"){onPoolPayment(plan.id)}
        if(canChangePlan&&issue==null)FinancialDirectoryRow("recalculate",if(plan.termsJson==null)word("用计算规则核对","計算条件で検算")else word("重新计算","再計算"),"finance-recalculate-${plan.id}"){onCalculate(plan.id)}
        FinancialDirectoryRow("history",word("历史版本","過去の版"),"finance-plan-history-${plan.id}"){onHistory(plan.id)}
        if(changes.isNotEmpty())FinancialFullDetails("plan-changes",word("变更记录","変更の記録"),word("${changes.size} 次","${changes.size} 件")) {
            changes.forEach{a->
                val original=finance.plans.first{it.id==a.originalPlanId};val target=finance.plans.first{it.id==a.targetPlanId}
                val title=a.effectiveDate+" · "+financeLabel(original.mode)+" → "+financeLabel(target.mode)
                val links:@Composable ()->Unit={
                    YActionRow {
                        YLink(word("原计划","元のプラン"),{onHistory(original.id)},arrow=true)
                        YLink(if(target.origin=="POOL_MEMBER")word("并入记录","統合の記録")else word("新计划","新しいプラン"),{onHistory(target.id)},Modifier.testTag("finance-arrangement-history-${a.id}"),arrow=true)
                        if(target !in outdated&&(target.origin!="POOL_RETAINED"||finance.reconciliationPool(target)!=null))YLink(word("重新核对","再確認"),{onReconcile(target.id)},Modifier.testTag("finance-reconcile-${target.id}"),arrow=true)
                    }
                }
                if(changes.size==1) {
                    YText(title,t.type.body,number=true)
                    links()
                }else FinancialFullDetails("plan-change-${a.id}",title){links()}
            }
        }
        if(plan.active) {
            ThemeSection(word("全部账单","すべての請求"))
            finance.bills.filter{it.planId==plan.id&&it.active}.sortedBy{it.number}.forEach{bill->
                val outstanding=s.billOutstanding(bill)
                FinancialPeriodRow(bill.number,bill.date,if(bill.hasUnknownPredictedFee())word("合计未知","合計不明")else Money(Currency.valueOf(plan.currency),if(outstanding.settled)bill.totalMinor else outstanding.totalMinor).display(),
                    if(outstanding.settled)word("已付清","支払済み")else if(bill.confirmed)word("平台已确认","返済先が確定")else if(stale)word("待重算","再計算待ち")else word("预测","予測"),
                    "finance-plan-period-${bill.id}",{onPeriod(bill.id)})
            }
        }
    }
}

@Composable internal fun FinancialPlanPeriod(s:BookSnapshot,finance:FinancialGraph,plan:FinancialPlanEntity,bill:FinancialBillEntity,vm:AppViewModel,onPay:(String)->Unit,onConfirm:(String)->Unit,onRecord:(EventEntity)->Unit,onPayment:(EventEntity)->Unit,onPlan:()->Unit,onCompare:()->Unit,onHistory:()->Unit,onReconcile:(String)->Unit,onRecalculate:()->Unit) {
    val currency=Currency.valueOf(plan.currency)
    val t=LocalYohaku.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val stale=vm.repository.financialPredictionStale(s,finance,plan)
    val current=plan.termsJson?.let{vm.repository.json.decodeFromString<FinancialPredictionInput>(it)}
    val outstanding=s.billOutstanding(bill)
    val today by vm.today.collectAsStateWithLifecycle()
    val summary=remember(s,finance,today){val staleIds=finance.plans.filter{vm.repository.financialPredictionStale(s,finance,it)}.map{it.id}.toSet()
        s.financialAccountSummary(finance,plan.accountId,today.toString(),staleIds)}
    val manualReview=plan.reconciliation()?.input?.principalMinor==0L
    val historical=manualReview||current?.facts?.retainedBills?.any{it.id==bill.id}==true
    val basis=bill.basisJson?.let{vm.repository.json.decodeFromString<FinancialCalculationBasis>(it)}
    val unknown=word("未知","不明")
    fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
    Column(Modifier.testTag("finance-bill-${bill.id}"),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
            YText(plan.name+" · "+word("第${bill.number}期","第${bill.number}回"),t.type.body,color=t.muted)
            YText(if(outstanding.settled)word("${md(bill.date)} · 已付","${md(bill.date)}・支払済み")else word("${md(bill.date)} · 待付","${md(bill.date)}・未払い"),t.type.section,number=true)
            YText(if(bill.hasUnknownPredictedFee())word("手续费待补，合计未知","手数料未入力・合計不明")else amount(if(outstanding.settled)bill.totalMinor else outstanding.knownTotalMinor),t.type.number,number=true)
            YText(s.accounts.firstOrNull{it.id==bill.paymentAccountId}?.name?:word("付款账户未确定","引落口座未定"),t.type.body,color=if(bill.paymentAccountId==null)t.warm else t.ink)
        }
        vm.repository.predictionIssue(s,finance,plan)?.takeUnless{it=="arrangement.parentReview"}?.let{ReviewWarning(confirmationReason(it),Modifier.testTag("period-stale-${bill.id}"))}
        val missingPrincipal=bill.principalMinor==null&&(bill.confirmed||bill.date<today.toString()&&!bill.hasUnknownPredictedFee())
        if(missingPrincipal)FinancialIssueRow("plan.confirmedPrincipal")
        summary.rows.firstOrNull{it.bill.id==bill.id}?.let{row->FinancialBillPayment(s,row,onPay,onPayment,"period",docked=true,onRecalculate=onRecalculate.takeIf{stale&&plan.active&&plan.termsJson!=null})}
        summary.currentRemainders(finance,bill.id).forEach{r->
            YLink(word("核对这笔","この予定を確認")+" · "+financialAmount(currency,r.principalMinor),{onReconcile(r.planId)},arrow=true)
        }
        YActionRow({
            YMenuButton(word("更多","その他"),listOfNotNull(
                YMenuItem(word("更改付款方式","支払方法を変更"),"finance-compare-plan-${plan.id}",enabled=!busy,onClick=onCompare)
                    .takeIf{plan.active&&(plan.origin=="POOL"||plan.origin!="POOL_RETAINED"&&finance.arrangements.none{it.originalPlanId==plan.id})},
                YMenuItem(word("历史版本","過去の版"),"finance-plan-history-${plan.id}",enabled=!busy,onClick=onHistory)),Modifier.testTag("plan-more"))
        }) {
            YButton(if(missingPrincipal)word("补填本金","元金を入力")else if(bill.confirmed)word("修改金额","金額を修正")else word("确认平台金额","返済先の金額を確定"),{onConfirm(bill.id)},Modifier.testTag("finance-confirm-bill-${bill.id}"),enabled=!busy)
            YLink(word("整个计划","プラン全体"),onPlan,Modifier.testTag("finance-period-plan-${plan.id}"),arrow=true)
        }
        FinancialFullDetails("period-amounts-${bill.id}",word("金额构成","金額の内訳"),word("本金 ","元金 ")+amount(bill.principalMinor)+" · "+word("利息费用 ","利息・手数料 ")+amount(bill.feeMinor)) {
            val principal=if(current!=null&&basis!=null)periodPrincipal(bill,current,basis,historical)else null
            val paidOff=if(principal?.balanceOnDue==true)word("到期时的剩余本金","支払日時点の残り元金")else word("付完后的本金","支払後の元金")
            RecordFacts(listOfNotNull(word("本金","元金") to amount(bill.principalMinor),word("利息费用","利息・手数料") to amount(bill.feeMinor),
                word("合计","合計") to (if(bill.hasUnknownPredictedFee())unknown else amount(bill.totalMinor)),
                bill.predictedTotalMinor?.takeIf{bill.confirmed}?.let{word("原来预测","元の予測") to (if(basis?.additionalFeeUnknown==true)unknown else amount(it))+(bill.predictedDate?.takeIf{it!=bill.date}?.let{" · $it"}?:"")},
                (word("已还本金","返済元金") to amount(outstanding.paidPrincipalMinor)).takeIf{outstanding.paidPrincipalMinor!=0L},
                (word("已付息费","支払済みの利息・手数料") to amount(outstanding.paidFeeMinor)).takeIf{outstanding.paidFeeMinor!=0L},
                paidOff to (basis?.let{(if(stale||manualReview)word("原预测 ","元の予測 ")else "≈ ")+amount(it.remainingPrincipalMinor)}?:word("未推算","未計算")),principal?.earlierFact(currency)),
                info=mapOf(paidOff to if(principal?.balanceOnDue==true)word("这期到期当天的余额，之后才还的没有扣除。不是账户现在的欠款。","この回の支払日時点の残高で、その後の返済は引いていません。現在の残債ではありません。")
                    else word("假设还没到期的各期都按时付款得出，逾期未付的仍算在内。不是账户现在的欠款。","期日前の各回を期日どおりに支払う前提の金額で、延滞分は残っているものとして計算します。現在の残債ではありません。")))
            if(plan.reconciliation()?.input?.bills?.any{it.billId==bill.id}==true)RecordFacts(listOf(word("核对后待付本金","再確認後の未払元金") to amount(outstanding.principalMinor),word("核对后待付息费","再確認後の未払利息・手数料") to amount(outstanding.feeMinor)))
            if(bill.confirmed||historical)current?.projections?.firstOrNull{it.number==bill.number}?.let{FinancialProjectionFacts(it,current,currency)}
        }
        val validate:@Composable ()->Unit={
            if(bill.confirmed&&bill.ruleVersionId!=null&&bill.predictedTotalMinor!=null) {
                if(bill.comparablePredictedTotal()==null)YText(word("原预测的手续费未知，无法核对账单合计","元の予測の手数料が不明なため、請求合計を照合できません"),t.type.body,color=t.warm)
                else YButton(word("检查规则是否算对","計算条件が合っているか確認"),{vm.execute{val result=vm.repository.validateFinancialRule(s.book.id,bill.id);vm.haptic(if(result.dateChanged||result.totalDifferenceMinor!=0L||result.principalDifferenceMinor!=0L||result.feeDifferenceMinor!=0L)Haptic.Warning else Haptic.Done)}},Modifier.testTag("finance-validate-bill-${bill.id}"),enabled=!busy)
            }
        }
        if(current!=null&&basis!=null)FinancialPredictionBasis(bill,current,finance,currency,vm,s,historical=historical){validate()}else validate()
        val poolSources=if(plan.origin=="POOL")poolInput(plan)?.facts?.sources.orEmpty().filter{it.principalMinor>0&&it.date<=bill.date}.mapNotNull{it.eventId}else emptyList()
        val sources=(listOfNotNull(plan.sourceEventId)+poolSources).distinct().mapNotNull{id->s.events.firstOrNull{it.id==id}}
        if(sources.isNotEmpty()) {
            ThemeSection(word("来源","対象の記録"),info=if(poolSources.isEmpty())null else word("循环还款计划合并计算全部借入，这里只列出有关的记录，金额不是本期逐笔的分配。","リボ・循環返済プランは借入をまとめて計算します。ここは関連する記録の一覧で、この回の個別の充当額ではありません。"))
            sources.forEach{event->
                if(event.deletedAt==null)FinancialCompactRow(event.merchant.ifBlank{event.note.ifBlank{word("原记录","元の記録")}},s.accountMoney(event).display(),event.date,"finance-period-source-${event.id}"){onRecord(event)}
                else YText(event.date+" · "+event.merchant.ifBlank{event.note}+word("（已在回收站，这笔账单仍保留）","（ごみ箱にあります。この請求は残っています）"),t.type.body,color=t.muted)
            }
        }
    }
}

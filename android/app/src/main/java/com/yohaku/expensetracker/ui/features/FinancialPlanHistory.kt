package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.flow.*
import java.time.*
import java.time.format.DateTimeFormatter

private data class PlanHistoryItem(val row:FinancialPlanRevisionEntity,val archive:FinancialPlanArchive)
private sealed interface PlanHistoryRead {
    data object Loading:PlanHistoryRead
    data class Ready(val rows:List<PlanHistoryItem>):PlanHistoryRead
    data class Failure(val message:String):PlanHistoryRead
}

@Composable internal fun FinancialPlanHistory(plan:FinancialPlanEntity,vm:AppViewModel,onClose:()->Unit,onCurrent:(String)->Unit={onClose()}) {
    val appState by vm.state.collectAsStateWithLifecycle()
    var attempt by remember(plan.bookId,plan.id){mutableIntStateOf(0)}
    var selected by rememberSaveable(plan.bookId,plan.id){mutableStateOf<Int?>(null)}
    val history=remember(plan.bookId,plan.id,attempt){var retry=attempt>0;vm.repository.db.financialDao().planRevisions(plan.bookId,plan.id)
        .map<List<FinancialPlanRevisionEntity>,PlanHistoryRead>{rows->PlanHistoryRead.Ready(rows.map{PlanHistoryItem(it,vm.repository.json.decodeFromString(it.json))}).also{retry=false}}
        .catch{if(retry){retry=false;vm.haptic(Haptic.Error)};emit(PlanHistoryRead.Failure(it.message?:"版本读取失败 / 版の読込に失敗しました"))}
    }
    val t=LocalYohaku.current
    YSheet(word("历史版本","過去の版"),onClose) {
        // Collect in the dialog composition that consumes the state, including its initial emission.
        val state by history.collectAsStateWithLifecycle(PlanHistoryRead.Loading)
        YText(plan.name,t.type.section)
        FinancialBatchHistoryList(plan.bookId,plan.accountId,vm,onCurrent,plan.id)
        when(val read=state) {
            PlanHistoryRead.Loading->YText(word("正在读取…","読込中…"),12)
            is PlanHistoryRead.Failure->ReadFailure(word("历史版本读取失败","過去の版を読み込めませんでした"),read.message){attempt++}
            is PlanHistoryRead.Ready->{
                if(read.rows.isEmpty())YText(word("还没有历史版本","過去の版はまだありません"),t.type.body,color=t.muted)
                read.rows.forEach{item->
                    val r=item.row;val a=item.archive;val currency=Currency.valueOf(a.plan.currency)
                    val saved=Instant.ofEpochMilli(r.timestamp).atZone(vm.repository.clock.zone)
                    YDisclosure(saved.toLocalDate().toString()+" · "+financialPlanReason(r.reason),selected==r.version,{selected=if(selected==r.version)null else r.version},Modifier.testTag("finance-plan-version-${r.version}"),
                        summary=word("第 ${r.version} 版","第 ${r.version} 版"),toggleTag="finance-plan-version-open-${r.version}") {
                        YStatusTag(word("当时","当時"))
                        FinancialTime(saved.toInstant(),vm.repository.clock.zone,"version-${r.version}",record=true)
                        a.facts?.let{YText(word("还款算到：","返済の集計日：")+it.asOf,t.type.label)}
                        if(r.reason in listOf("ARRANGEMENT_RECONCILED","RECONCILIATION_RECALCULATED"))a.plan.reconciliation()?.let{record->FinancialReconciliationHistory(record,currency,vm.repository.clock.zone)}
                        a.batchArrangement?.let{batch->
                            RecordFacts(listOf(word("原付款日","元の支払日") to batch.paymentDate,word("本批次转入本金","今回の移行元金") to Money(currency,batch.arrangements.sumOf{it.principalMinor}).display()))
                            ArrangementRows(word("办理时的新付款","手続き時の新しい支払"),batch.comparison.proposed,currency,batch.comparison.proposedRemainingPrincipalMinor)
                        }
                        a.poolMerge?.let{proof->
                            val change=vm.repository.json.decodeFromString<FinancialArrangementInput>(proof.arrangement.inputJson)
                            val comparison=vm.repository.json.decodeFromString<FinancialArrangementComparison>(proof.arrangement.comparisonJson)
                            ThemeAuditPanel(word("当时的共同付款","当時の共通支払"),Modifier.testTag("pool-merge-history")) {
                                YText(proof.pool.name,16)
                                RecordFacts(listOf(word("并入本金","統合元金") to Money(currency,proof.arrangement.principalMinor).display(),word("办理费","変更手数料") to Money(currency,proof.arrangement.changeFeeMinor).display(),word("费用付款日","手数料期日") to (change.mergeFeeDate?:word("无费用","手数料なし"))))
                                YText(word("生效日：","適用日：")+proof.arrangement.effectiveDate,11)
                                FinancialTime(Instant.parse(proof.arrangement.appliedAt),ZoneId.of(archivedOperationZone(proof.pool,proof.arrangement.effectiveDate)?:OffsetDateTime.parse(proof.arrangement.appliedAt).offset.id),"merge-${proof.arrangement.id}",label=word("办理时间","手続き日時"))
                                ArrangementRows(word("当时的共同付款","当時の共通支払"),comparison.proposed,currency,comparison.proposedRemainingPrincipalMinor.takeIf{comparison.proposedComplete})
                            }
                        }
                        val input=a.plan.termsJson?.let{vm.repository.json.decodeFromString<FinancialPredictionInput>(it)}
                        if(r.reason=="POOL_PAYMENT_CHANGED")input?.pool?.paymentChanges?.lastOrNull()?.let{change->
                            val snapshot=(appState as? AppState.Ready)?.snapshot?.takeIf{it.book.id==plan.bookId}
                            if(snapshot!=null)PoolPaymentChangeHistory(change,currency,snapshot,ZoneId.of(archivedOperationZone(a.plan,change.effectiveDate)?:OffsetDateTime.parse(change.appliedAt).offset.id))
                        }
                        ArchivedPeriods(a,input,currency,r.version)
                    }
                }
            }
        }
    }
}

@Composable private fun ArchivedPeriods(archive:FinancialPlanArchive,input:FinancialPredictionInput?,currency:Currency,version:Int) {
    val external=input?.pool?.facts?.retained.orEmpty().map{it.bill}.filter{bill->archive.bills.none{it.id==bill.id}}
    val bills=(archive.bills+external).sortedWith(compareBy<FinancialBillEntity>{it.date}.thenBy{it.number})
    if(bills.isEmpty())return
    val facts=archive.facts
    val applied=facts?.repayments.orEmpty().filter{it.repayment.clearingApplied}.flatMap{it.allocations}
    val t=LocalYohaku.current
    var opened by rememberSaveable(archive.plan.id,version){mutableStateOf<String?>(null)}
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            YText(word("付款日","支払日"),t.type.label,Modifier.weight(1f),color=t.muted)
            YText(if(facts==null)word("账单合计","請求合計")else word("当时待付","当時の未払額"),t.type.label,color=t.muted)
        }
        bills.forEach{bill->
            val amount=if(facts==null)bill.totalMinor.takeUnless{bill.hasUnknownPredictedFee()}
                else billOutstandingFrom(bill,applied,facts.billAdjustments).knownTotalMinor
            val difference=if(bill.confirmed)bill.comparablePredictedTotal()?.let{bill.totalMinor-it}else null
            val status=listOfNotNull(
                word("这一版不再使用","この版では対象外").takeUnless{bill.active},
                word("保留的原账单","そのまま残した請求").takeIf{bill.planId!=archive.plan.id},
                if(bill.confirmed)word("平台已确认","返済先が確定")else word("预测","予測"),
                difference?.takeIf{it!=0L}?.let{changeWords(it,currency,word("比预测少","予測より少ない"),word("比预测多","予測より多い"))}
            ).joinToString(" · ")
            val key="$version-${bill.id}"
            Column(Modifier.testTag("finance-plan-history-outstanding-$key")) {
                FinancialPeriodRow(bill.number,bill.date,financialAmount(currency,amount),status,"finance-history-period-$key",
                    {opened=if(opened==bill.id)null else bill.id},expanded=opened==bill.id)
                if(opened==bill.id)Column(Modifier.testTag("finance-history-period-details-$key").padding(bottom=12.dp)) {
                    FinancialBillAmounts(bill,currency)
                    if(bill.planId==archive.plan.id)input?.projections?.firstOrNull{it.number==bill.number}?.let{FinancialProjectionFacts(it,input,currency)}
                }
            }
        }
    }
}

@Composable private fun financialPlanReason(reason:String)=when(reason) {
    "BATCH_REVOLVING"->word("批量转为循环","まとめてリボへ変更")
    "BATCH_REVOLVING_UNDONE"->word("撤销批量转换","一括変更を取消")
    "POOL_MERGED"->word("并入循环还款计划","リボ・循環返済プランに統合")
    "ARRANGEMENT_RECONCILED"->word("重新核对","再確認")
    "RECONCILIATION_POOL"->word("并入的消费重新核对","統合した利用を再確認")
    "RECONCILIATION_SOURCE"->word("关联计划重新核对","関連プランを再確認")
    "RECONCILIATION_RECALCULATED"->word("核对后重新计算","再確認後に再計算")
    "POOL_PAYMENT_CHANGED"->word("调整每月还款额","毎月の返済額を変更")
    "ARRANGEMENT_APPLIED"->word("更改付款方式","支払方法を変更")
    "ARRANGEMENT_CLEARING","ARRANGEMENT_CLEARING_MANUAL"->word("还款改算到其他期","返済の充当先を変更")
    "ARRANGEMENT_CLEARING_REVIEW"->word("还款改算到其他期 · 计划待核对","返済の充当先を変更・要確認")
    "ARRANGEMENT_RETAINED"->word("更改后保留的部分","変更後に残した分")
    "POOL_ADOPTED"->word("归入循环还款计划","リボ・循環返済プランに集約")
    "POOL_UPDATED"->word("欠款变动后重新计算","残債の変動で再計算")
    "CREATED"->word("创建计划","プランを作成")
    "EXISTING"->word("最初的内容","最初の内容")
    "RECALCULATED"->word("重新计算","再計算")
    "RULE_UPDATED"->word("规则变更后重新计算","計算条件の変更で再計算")
    "SOURCE_BILLING_MONTH"->word("更正所属账期","請求月を訂正")
    "SOURCE_UPDATED"->word("原消费有修改","元の利用を修正")
    "SOURCE_PAYMENT_CORRECTED"->word("更正付款方式","支払方式を訂正")
    "SOURCE_TRASHED"->word("原消费已删除","元の利用を削除")
    "CONTRACT_LINKED"->word("关联合同","契約に関連付け")
    "BILL_CONFIRMED"->word("确认或修改平台金额","返済先の金額を確定・修正")
    "REPAYMENT","REPAYMENT_MANUAL"->word("记录还款","返済を記録")
    "BORROWING","BORROWING_MANUAL"->word("记录借入","借入を記録")
    "REPAYMENT_REVIEW"->word("记录还款 · 预测待核对","返済を記録・予測は要確認")
    "BORROWING_REVIEW"->word("记录借入 · 预测待核对","借入を記録・予測は要確認")
    else->word("计划有变更","プランを変更")
}

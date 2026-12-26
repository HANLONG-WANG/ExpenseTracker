package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.withTransaction
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot
import kotlinx.coroutines.CancellationException
import java.time.LocalDate

internal sealed interface FinancialOutlookRead {
    data object Loading:FinancialOutlookRead
    data class Ready(val timeline:CashTimeline,val pace:BudgetPace,val risks:List<CashAccountRisk>,val attentionItems:List<FinancialAttention>,val payments:List<ImportantPayment> = emptyList(),val deadlines:List<FinancialDeadline> = emptyList(),val accountTimeline:CashTimeline=timeline,val originalTotals:Map<Pair<String,String>,StatementSourceTotal> = emptyMap()):FinancialOutlookRead {
        /** One row per account and problem; the important-items page first leaves out what its payments already say. */
        val attention=attentionItems.merged()
        private val explained=attentionItems.flatMap{it.unknown}.map{it.accountId}.toSet()
        /** A balance that only turns unknown through a listed item is not a second problem. */
        fun repeatsItem(risk:CashAccountRisk)=risk.firstRiskDate==null&&risk.currentGapMinor?.let{it>0}!=true&&risk.opening.account.id in explained
        private val moved=risks.filter(::repeatsItem).map{it.opening.account.id}.toSet()
        /** The balances whose own card is left out, so this row has to say from when they are unknown. */
        fun unknownBalances(row:FinancialAttention)=row.unknown.filter{it.accountId in moved}
        fun unknownBalances(items:List<CashTimelineItem>)=items.map{it.id}.toSet().let{ids->attentionItems.filter{it.id in ids}.flatMap{unknownBalances(it)}}
    }
    data class Failure(val message:String):FinancialOutlookRead
}

@Composable internal fun rememberFinancialOutlook(s:BookSnapshot,vm:AppViewModel,through:LocalDate,attempt:Int=0,includeSavedDates:Boolean=false):State<FinancialOutlookRead> {
    val today by vm.today.collectAsStateWithLifecycle()
    val finance by vm.financialState.collectAsStateWithLifecycle()
    val waits by vm.preferences.statementWaits.collectAsStateWithLifecycle(emptyList())
    val rateRevision by vm.referenceRates.cacheRevision.collectAsStateWithLifecycle()
    return key(s.book.id) {
        val handledAttempt=remember{intArrayOf(attempt)}
        produceState<FinancialOutlookRead>(FinancialOutlookRead.Loading,s,finance,today,through,attempt,rateRevision,waits,includeSavedDates) {
        val retry=attempt!=handledAttempt[0];handledAttempt[0]=attempt
        // A refresh replaces the figures in place: going back to loading would drop whatever is open on the page.
        if(value !is FinancialOutlookRead.Ready)value=FinancialOutlookRead.Loading
        try {
            suspend fun read(rates:List<ReferenceRateSnapshot>)=vm.repository.db.withTransaction {
                val state=vm.repository.financialReviewState(s.book.id)
                val stale=state.finance.plans.filter{vm.repository.financialPredictionStale(state.ledger,state.finance,it)}.map{it.id}.toSet()
                val end=maxOf(today,through)
                val accountsEnd=if(includeSavedDates){
                    val plans=state.finance.plans.filter{it.active}.map{it.id}.toSet()
                    val lastBill=state.finance.bills.asSequence().filter{it.active&&it.planId in plans&&state.ledger.billOutstanding(it).hasUnpaidObligation}.maxOfOrNull{it.date}
                    val lastRequest=state.finance.currentRequests().maxOfOrNull{it.paymentDate}
                    LocalDate.parse(listOfNotNull(end.toString(),lastBill,lastRequest).max())
                }else end
                val accountTimeline=state.ledger.cashTimeline(state.finance,today,accountsEnd,stale,rates)
                val timeline=if(accountsEnd==end)accountTimeline else accountTimeline.copy(through=end.toString(),steps=accountTimeline.steps.takeWhile{it.item.date<=end.toString()})
                FinancialOutlookRead.Ready(timeline,state.ledger.budgetPace(today,state.finance,rates),timeline.accountRisks(),state.ledger.financialAttention(state.finance,today.toString(),timeline,stale).filterNot{item->waits.any{it.hides(s.book.id,item.accountId,item.reason,today.toString())&&item.kind=="DEBT_ATTENTION"}},state.ledger.importantPayments(state.finance,timeline),state.ledger.financialDeadlines(state.finance,today.toString(),end.toString()),accountTimeline,state.finance.statementTotalsByDebitDate())
            }
            value=read(vm.referenceRates.store.referenceRateCache().rates)
            finance?.takeIf{it.book.id==s.book.id}?.let{f->
                if(cashReferenceRates(s,f,vm.referenceRates).isNotEmpty())value=read(vm.referenceRates.store.referenceRateCache().rates)
            }
        }catch(e:CancellationException){throw e}catch(e:Exception){if(retry)vm.haptic(Haptic.Error);value=FinancialOutlookRead.Failure(e.message?:"资金资料读取失败 / 資金情報の読込に失敗しました")}
    }
    }
}

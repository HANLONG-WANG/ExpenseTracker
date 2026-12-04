package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.FinancialCalculationBasis
import com.yohaku.expensetracker.domain.model.EntryKind
import kotlinx.serialization.json.Json
import java.time.YearMonth

/** A card refund can reach the issuer after closing even though the prediction has already
 * incorporated it in the original single-payment purchase. Restore that reduction there and
 * apply the credit once in its own closing period. Never move a bank posting. */
data class PeriodRefund(val eventId:String,val billId:String,val accountId:String,val month:YearMonth,val minor:Long,val payer:String?)
internal fun BookSnapshot.periodRefunds(f:FinancialGraph,rows:List<FinancialStatementRow>):List<PeriodRefund> {
    if(confirmedRefunds.isEmpty())return emptyList()
    return buildList {
        for(row in rows) {
            val source=visibleById[row.plan.sourceEventId]?:continue
            if(row.plan.origin!="CARD_ENTRY"||row.plan.mode!="SINGLE"||source.kind!=EntryKind.EXPENSE.name)continue
            val original=originalMonth(f,row.plan,row.bill)?:continue
            val refunds=confirmedRefunds[source.id].orEmpty()
            if(refunds.isEmpty())continue
            val included=row.bill.basisJson?.let{Json.decodeFromString<FinancialCalculationBasis>(it).principalFacts}
                .orEmpty().filter{it.kind=="REFUND"}.associateBy{it.eventId}
            // Explicit principal can already include the rebate. The immutable gross purchase
            // bounds how much can have been absorbed in this bill.
            var absorbed=(accountMoney(source).minor-(row.bill.principalMinor?:continue)).coerceAtLeast(0)
            for(refund in refunds.sortedWith(compareBy({it.date},{it.id}))) {
                val posting=postings.singleOrNull{it.eventId==refund.id&&it.accountId==source.accountId&&it.confirmed&&it.deltaMinor<0}?:continue
                val target=f.rules.billingMonth(refund.copy(date=posting.date,cardPaymentMode="SINGLE"))?:continue
                val amount=Math.negateExact(posting.deltaMinor)
                val used=if(row.bill.confirmed)minOf(absorbed,amount) else minOf(absorbed,included[refund.id]?.principalMinor?:0L)
                absorbed-=used
                if(used>0)add(PeriodRefund(refund.id,row.bill.id,row.plan.accountId,original,used,row.cashAccountId))
                add(PeriodRefund(refund.id,row.bill.id,row.plan.accountId,target,-amount,row.cashAccountId))
            }
        }
    }
}

/** Allocate a period credit only to cash obligations for the same account, period and payer.
 * This projection is never used to write bill principal, fees or payment allocations. */
internal fun BookSnapshot.periodCashRows(f:FinancialGraph,all:List<FinancialStatementRow>,refunds:List<PeriodRefund>):List<FinancialStatementRow> {
    if(refunds.isEmpty())return all
    val changes=mutableMapOf<String,Long>()
    val adjustments=refunds.groupBy{Triple(it.accountId,it.month,it.payer)}
    for((key,movements) in adjustments){
        val group=all.filter{it.plan.accountId==key.first&&it.cashAccountId==key.third&&originalMonth(f,it.plan,it.bill)==key.second}
        movements.filter{it.minor>0}.forEach{changes.merge(it.billId,it.minor,Math::addExact)}
        // Apply each reduction to its original obligation first, if it belongs to this cycle.
        for(m in movements.filter{it.minor<0}){
            var credit=-m.minor
            for(row in group.sortedBy{it.bill.id!=m.billId}){
                val need=row.rollingMinor?:continue
                val use=minOf(credit,(need+(changes[row.bill.id]?:0L)).coerceAtLeast(0))
                changes.merge(row.bill.id,-use,Math::addExact)
                credit-=use
                if(credit==0L)break
            }
        }
    }
    return all.map{row->
        val delta=changes[row.bill.id]?:0L
        if(delta==0L||row.rollingMinor==null)row else row.copy(cashRequiredMinor=Math.addExact(requireNotNull(row.rollingMinor),delta),paidTowardEstimateMinor=null)
    }
}

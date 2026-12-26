package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import kotlinx.serialization.json.Json
import java.lang.Math.addExact
import java.lang.Math.subtractExact

/** Unknown components do not erase the lower bound supplied by known allocations. */
internal fun repaymentAllocationsWithinAmounts(allocations:List<FinancialRepaymentAllocationEntity>,principal:Long?,interest:Long?,fee:Long?,received:Long?,paidInDebtCurrency:Long?):Boolean {
    fun total(value:(FinancialRepaymentAllocationEntity)->Long?)=allocations.fold(0L){sum,a->addExact(sum,value(a)?:0)}
    val p=total{it.principalMinor};val i=total{it.interestMinor};val f=total{it.feeMinor}
    val all=total{row->maxOf(row.creditedMinor?:0,addExact(row.principalMinor?:0,addExact(row.interestMinor?:0,row.feeMinor?:0)))}
    return (principal==null||p<=principal)&&(interest==null||i<=interest)&&(fee==null||f<=fee)&&
        (received==null||all<=received)&&(paidInDebtCurrency==null||all<=paidInDebtCurrency)
}

internal fun FinancialRepaymentAllocationEntity.componentTotal():Long? {
    return addExact(principalMinor?:return null,addExact(interestMinor?:return null,feeMinor?:return null))
}

/** An allocation needs its own evidence. A cash bound alone cannot identify the target. */
internal fun BookSnapshot.pendingCredits():Map<String,Long?> {
    val result=mutableMapOf<String,Long?>()
    val rowsByPayment=repaymentAllocations.groupBy{it.eventId}
    for(payment in repayments.filterNot{it.clearingApplied}) {
        val event=visibleById[payment.eventId]?:continue
        val unit=accounts.first{it.id==payment.debtAccountId}.currency
        val paid=event.amountMinor.takeIf{event.currency==unit}?.let{subtractExact(it,payment.sourceFeeMinor?:0)}
        val rows=rowsByPayment[payment.eventId].orEmpty()
        val converted=payment.explainedInSourceMinor?.let{it in 1..subtractExact(event.amountMinor,payment.sourceFeeMinor?:0)}==true && !payment.paymentEvidence.isNullOrBlank()
        val bounded=(payment.receivedMinor!=null || paid!=null || converted) &&
            repaymentAllocationsWithinAmounts(rows,payment.principalMinor,payment.interestMinor,payment.feeMinor,payment.receivedMinor,paid)
        for(row in rows)result[row.id]=when{
            !bounded->null
            row.creditedMinor==null->row.componentTotal()
            row.creditedCurrency==unit&&!row.creditEvidence.isNullOrBlank()->row.creditedMinor
            else->null
        }
    }
    return result
}

/** A final charge covers all earlier payments on the same bill. A note or a change to
 * another bill is harmless, but the credited principal and total charges must still match. */
internal fun BookSnapshot.requireSettlementShares(
    changing:Set<String>,replacement:List<FinancialRepaymentAllocationEntity> = emptyList()
) {
    if(repaymentAllocations.none{it.finalBillFeeMinor!=null && it.eventId !in changing})return
    val applied=appliedRepaymentAllocations()
    val closed=applied.filter{it.finalBillFeeMinor!=null && it.eventId !in changing}.mapNotNull{it.billId}.toSet()
    fun shares(rows:List<FinancialRepaymentAllocationEntity>)=rows.filter{it.billId in closed}
        .groupBy{it.billId}.mapValues{(_,parts)->parts.sumOf{it.principalMinor!!} to parts.sumOf{addExact(it.interestMinor!!,it.feeMinor!!)}}
    require(shares(applied.filter{it.eventId in changing})==shares(replacement)){
        "这笔付款已计入后续提前结清，请先撤销对应期次的结清，再调整本金或息费 / この支払は繰上完済に含まれています。元金や利息・手数料の変更前に該当回の完済を取り消してください"
    }
}

/** Shared by save and restore, with the candidate event excluded from the other applied payments.
 * A restored payment is bounded by other live payments only: arrangement transfers made while it was in the
 * trash assumed it absent, so restoring marks that arrangement stale and its reconciliation returns the principal. */
internal fun BookSnapshot.validateRepaymentAllocationCapacity(f:FinancialGraph,eventId:String,allocations:List<FinancialRepaymentAllocationEntity>,json:Json,restoring:Boolean=false) {
    allocations.filter{it.billId!=null}.groupBy{it.billId}.forEach{(id,rows)->
        val bill=f.bills.first{it.id==id};val outstanding=billOutstanding(bill,eventId)
        val transfers=if(restoring)billAdjustments.filter{it.billId==id}else emptyList()
        val movedPrincipal=transfers.fold(0L){sum,a->addExact(sum,a.principalMinor)};val movedFee=transfers.fold(0L){sum,a->addExact(sum,a.feeMinor)}
        val principal=rows.fold(0L){sum,a->addExact(sum,a.principalMinor!!)}
        val fee=rows.fold(0L){sum,a->addExact(sum,addExact(a.interestMinor!!,a.feeMinor!!))}
        val finalFee=rows.singleOrNull()?.finalBillFeeMinor
        if(finalFee!=null){
            require(outstanding.principalMinor==principal && finalFee==addExact(outstanding.paidFeeMinor,fee) &&
                appliedRepaymentAllocations(eventId).none{it.billId==id&&it.finalBillFeeMinor!=null} &&
                repaymentAllocations.none{it.billId==id&&it.eventId!=eventId&&it.eventId in visibleById&&repayments.any{p->p.eventId==it.eventId&&!p.clearingApplied}}){
                "提前结清需付清本期剩余本金、核对全部实付息费并处理待确认付款 / 繰上完済には残元金全額と支払済み利息・手数料の確認、未確定支払の処理が必要です"
            }
            return@forEach
        }
        require(rows.none{it.finalBillFeeMinor!=null})
        require(addExact(principal,fee)<=addExact(outstanding.totalMinor,addExact(movedPrincipal,movedFee))&&outstanding.principalMinor?.let{principal<=addExact(it,movedPrincipal)}!=false&&outstanding.feeMinor?.let{fee<=addExact(it,movedFee)}!=false){"这一期累计分配超过剩余待付，请先调整还款关联 / この回の合計充当額が残額を超えています。返済の関連付けを先に調整してください"}
    }
    val contractOf=f.allocationContracts()
    allocations.filter{contractOf(it)!=null}.groupBy(contractOf).forEach{(id,values)->
        val contract=f.contracts.first{it.id==id}
        require(values.fold(0L){sum,a->addExact(sum,a.principalMinor!!)}<=contractUnallocated(f,contract,eventId)){"合同分配超过剩余本金，请先调整还款关联 / 契約への充当額が残元金を超えています。返済の関連付けを先に調整してください"}
    }
    allocations.filter{row->row.contractId!=null&&row.billId!=null&&f.bills.any{b->b.id==row.billId&&f.plans.any{p->p.id==b.planId&&p.origin=="POOL"&&f.contracts.first{it.id==row.contractId}.mode!=p.mode}}}.groupBy{row->f.bills.first{it.id==row.billId}.planId to row.contractId!!}.forEach{(key,rows)->
        val (poolId,contractId)=key
        val transferred=f.poolArrangements(poolId).filter{change->json.decodeFromString<FinancialArrangementBaseline>(change.baselineJson).contractId==contractId}.fold(0L){n,change->addExact(n,change.principalMinor)}
        val paid=appliedRepaymentAllocations(eventId).filter{it.contractId==contractId&&f.bills.any{b->b.id==it.billId&&b.planId==poolId}}.fold(0L){n,row->addExact(n,row.principalMinor!!)}
        require(rows.sumOf{it.principalMinor!!}<=subtractExact(transferred,paid)){"本次分配超过此合同已并入池的剩余本金，请先调整还款关联 / 充当額がこの契約からプールへ統合済みの残元金を超えています。返済の関連付けを先に調整してください"}
    }
}

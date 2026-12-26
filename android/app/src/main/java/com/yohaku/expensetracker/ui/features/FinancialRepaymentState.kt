package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.data.repository.repaymentSuggestion
import com.yohaku.expensetracker.data.repository.FinancialStatementRow
import com.yohaku.expensetracker.data.repository.PoolSettlement
import com.yohaku.expensetracker.data.repository.RepaymentScope
import com.yohaku.expensetracker.data.db.EventEntity
import kotlinx.serialization.Serializable
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money

private fun Long.plain(currency:Currency)=Money(currency,this).decimal.toPlainString()

@Serializable internal data class AllocationDraft(val billId:String?=null,val contractId:String?=null,val principal:String="",val interest:String="",val fee:String="",val credited:String="",val creditEvidence:String="",val settleBill:Boolean=false)
internal fun suggestionBasis(scope:RepaymentScope,payerCurrency:String?,old:EventEntity?) =
    scope.rows.sortedBy{it.bill.id}.joinToString("|") {
        "${it.bill.id}:${it.bill.revision}:${it.outstanding.totalMinor}:${it.rollingMinor}"
    }+"|${scope.suggestedMinor}|${scope.request?.version}|${scope.payer}|$payerCurrency|${old?.id}|${old?.revision}"

@Serializable internal data class RepaymentSuggestionSnapshot(val basis:String,val paid:String,val principal:String,
    val interest:String,val fee:String,val rows:List<AllocationDraft>)

@Serializable internal data class RepaymentDraft(
    val source:String?=null,val paid:String="",val date:String,val received:String="",val principal:String="",val interest:String="",val fee:String="",val feeBase:String="",
    val confirmed:Boolean=false,val clearingDate:String,val type:String="NORMAL",val sourceFee:String="",val sourceFeeBase:String="",
    val rows:List<AllocationDraft> = emptyList(),val linkedTransfer:String?=null,val existing:String?=null,val note:String="",
    val interestManual:Boolean=false,
    // Legacy drafts can have independent allocations and a previously derived interest amount.
    val singleTarget:Boolean?=null,val interestDerived:Boolean=false,
    val debitObserved:Boolean=false,val confirmationChoice:Boolean?=null,val suggestedReceipt:Boolean=false,
    val explainedInSource:String="",val paymentEvidence:String="",val receiptEntered:Boolean=false,
    val platformDate:String?=null,val cashOnly:Boolean=false,val periodOnly:Boolean=false,val enteredComponents:Set<String> = emptySet(),val eventRevision:Int?=null,val requestVersion:Int?=null,
    val suggestion:RepaymentSuggestionSnapshot?=null,
    val allocationsEdited:Boolean=false,val paidManual:Boolean?=null,val dateManual:Boolean=false,
    // Paying a whole pool off: bills follow the pool's remaining debt and the charge actually collected.
    val settlePool:Boolean=false
) {
    fun snapshot(basis:String)=RepaymentSuggestionSnapshot(basis,paid,principal,interest,fee,rows)
    val paidEdited get()=paidManual?:(suggestion?.paid!=paid)
    val untouched get()=!debitObserved && !paidEdited && !allocationsEdited && enteredComponents.isEmpty() && !receiptEntered && suggestion!=null && suggestion==snapshot(suggestion.basis)
    fun reallocated(fresh:RepaymentDraft)=copy(paid=if(paidEdited || debitObserved || existing!=null)paid else fresh.paid,
        principal=fresh.principal,interest=fresh.interest,fee=fresh.fee,rows=fresh.rows,singleTarget=fresh.singleTarget,
        interestManual=fresh.interestManual,interestDerived=fresh.interestDerived,enteredComponents=emptySet(),
        requestVersion=fresh.requestVersion,suggestion=fresh.suggestion,allocationsEdited=false,settlePool=false)
    // Automatic receipt is display-only until the user attests the split. Keeping it out of
    // received preserves the partial-payment and joint-period inference paths.
    val manualReceipt get()=receiptEntered || received.isNotBlank()
    fun receipt(currency:Currency):String = when {
        manualReceipt->received
        periodOnly || rows.isEmpty()&&!settlePool->""
        else->sumAmounts(currency,listOf(principal,interest,fee))
    }
    fun allocate(selected:List<AllocationDraft>,currency:Currency,reset:Boolean=false):RepaymentDraft {
        val locked=if(reset)emptySet() else enteredComponents
        fun column(name:String,old:String,part:(AllocationDraft)->String)=
            if(name in locked)old else sumAmounts(currency,selected.map(part))
        return copy(rows=selected,singleTarget=false,periodOnly=false,allocationsEdited=true,settlePool=false,
            principal=column("principal",principal){it.principal},interest=column("interest",interest){it.interest},
            fee=column("fee",fee){it.fee},enteredComponents=locked,interestDerived=false,interestManual="interest" in locked,
            received=if(reset)"" else received,receiptEntered=!reset&&receiptEntered)
    }
    fun followReceipt(currency:Currency):RepaymentDraft {
        if(paidEdited || debitObserved || existing!=null)return this
        return copy(paid=sumAmounts(currency,listOf(receipt(currency),sourceFee.ifBlank{"0"})),paidManual=false)
    }
    fun earlyDate(today:String):RepaymentDraft {
        if(dateManual || debitObserved || existing!=null || date<=today)return this
        return copy(date=today,clearingDate=if(clearingDate==date)today else clearingDate)
    }
    fun withReceiptInterest(currency:Currency):RepaymentDraft {
        if(allocationsEdited || interestManual || (!interestDerived && interest.isNotBlank()) || suggestedReceipt)return this
        fun minor(value:String)=runCatching{Money.parse(value,currency).minor}.getOrNull()
        val receivedMinor=minor(received)
        val principalMinor=minor(principal)
        val feeMinor=minor(fee)
        val remainder=if(receivedMinor!=null && principalMinor!=null && feeMinor!=null)
            (receivedMinor-principalMinor-feeMinor).takeIf{it>=0} else null
        return copy(interest=remainder?.plain(currency).orEmpty(),interestDerived=remainder!=null)
    }
    /** An explicit bill or contract outside this payoff must never be exchanged for a pool balance. */
    fun targetsPool(pool:PoolSettlement?,onlyPool:Boolean):Boolean =
        pool!=null&&!periodOnly&&if(rows.isEmpty())onlyPool else rows.all{it.contractId==null&&pool.includes(it.billId)}
    /** Interest stays blank until the platform's figure is typed; the pool's own forecast is no evidence of it. */
    fun settled(pool:PoolSettlement,currency:Currency):RepaymentDraft {
        fun minor(value:String)=runCatching{Money.parse(value,currency).minor}.getOrNull()
        val i=minor(interest);val f=minor(fee)
        return copy(singleTarget=false,periodOnly=false,allocationsEdited=true,settlePool=true,interestDerived=false,interestManual=true,
            principal=pool.principalMinor.plain(currency),rows=if(i==null||f==null)emptyList() else pool.split(i,f).map{
                AllocationDraft(billId=it.billId,principal=it.principalMinor.plain(currency),interest=it.interestMinor.plain(currency),fee=it.feeMinor.plain(currency),settleBill=it.replacesCharge)
            })
    }
    fun canShareComposition():Boolean=rows.isEmpty()||rows.singleOrNull()?.let{it.principal==principal&&it.interest==interest&&it.fee==fee}==true
    fun withSingleAllocation():RepaymentDraft=if(singleTarget==true)copy(rows=rows.map{it.copy(principal=principal,interest=interest,fee=fee)})else this
}

/** The form as the user sees it: drafts from older versions gain the choices those versions left implicit.
 * [follows]: the actual debit is kept equal to the amounts it pays. */
internal fun RepaymentDraft.resumed(currency:Currency,follows:(RepaymentDraft)->Boolean):RepaymentDraft {
    val draft=if(singleTarget==null)copy(singleTarget=canShareComposition())else this
    // Resume independent allocations saved by the old editor with stale header suggestions.
    val normalized=if(draft.paidManual==null && draft.singleTarget==false && draft.existing==null && !draft.periodOnly &&
        draft.suggestion!=null && draft.rows!=draft.suggestion.rows){
        val restored=draft.allocate(draft.rows,currency).copy(paidManual=draft.paidEdited)
        if(follows(restored))restored.followReceipt(currency) else restored
    }else draft
    // Pre-v52 drafts could suggest platform confirmation automatically. Only an explicit choice attests it.
    return normalized.copy(confirmed=normalized.confirmationChoice==true,received=normalized.received.takeUnless{normalized.suggestedReceipt}.orEmpty(),suggestedReceipt=false)
}

/** [reconfirm]: true once attested bank facts changed, false once the user decided again, null when neither happened. */
internal data class RepaymentEdit(val draft:RepaymentDraft,val reconfirm:Boolean?)
/** One change to the form as it is now, with everything derived from it worked out again: interest, pool split and, if [follow], the actual debit. */
internal fun RepaymentDraft.edit(currency:Currency,recorded:Boolean,follow:Boolean,follows:(RepaymentDraft)->Boolean,
    settlement:(String)->PoolSettlement?,change:(RepaymentDraft)->RepaymentDraft):RepaymentEdit {
    var next=change(this).withReceiptInterest(currency).withSingleAllocation()
    val dateChanged=next.settlePool&&next.clearingDate!=clearingDate
    if(next.settlePool)next=settlement(next.clearingDate)?.let{next.settled(it,currency)}
        ?:next.copy(settlePool=false,principal="",rows=emptyList())
    if((follow||dateChanged) && follows(next))next=next.followReceipt(currency)
    if(explainedInSource.isNotBlank() && !next.manualReceipt &&
        listOf(next.principal,next.interest,next.fee)!=listOf(principal,interest,fee))next=next.copy(explainedInSource="")
    fun number(value:String)=value.toBigDecimalOrNull()?.stripTrailingZeros()
    // Changing previously attested bank facts requires a fresh clearing decision.
    if((recorded||debitObserved||next.existing!=existing) && confirmationChoice==true && next.confirmationChoice==true && (next.source!=source || next.date!=date ||
            number(next.paid)!=number(paid) || sourceFee.isNotBlank() && next.sourceFee!=sourceFee || existing!=next.existing))
        return RepaymentEdit(next.copy(confirmationChoice=null),true)
    return RepaymentEdit(next,false.takeIf{next.confirmationChoice!=confirmationChoice})
}

internal fun sumAmounts(currency:Currency,values:List<String>):String {
    if(values.isEmpty() || values.any{it.isBlank()})return ""
    return runCatching{values.fold(0L){sum,v->Math.addExact(sum,Money.parse(v,currency).minor)}.plain(currency)}.getOrDefault("")
}

/** Reuses per-bill evidence; unknown amounts stay unfilled. */
internal fun repaymentDateDraft(base:RepaymentDraft,rows:List<FinancialStatementRow>,stale:Set<String>,currency:Currency,sameCurrency:Boolean):RepaymentDraft {
    val suggestions=rows.map{repaymentSuggestion(it,it.plan.id in stale)}
    fun total(values:List<Long?>)=if(values.isNotEmpty()&&values.all{it!=null})values.sumOf{requireNotNull(it)}else null
    fun amount(value:Long?)=value?.let{Money(currency,it).decimal.toPlainString()}.orEmpty()
    return base.copy(paid=amount(total(suggestions.map{it.paid}).takeIf{sameCurrency}),
        principal=amount(total(suggestions.map{it.principal})),interest=amount(total(suggestions.map{it.interest})),fee=amount(total(suggestions.map{it.fee})),
        rows=rows.zip(suggestions).map{(row,s)->AllocationDraft(billId=row.bill.id,principal=amount(s.principal),interest=amount(s.interest),fee=amount(s.fee))},singleTarget=rows.size==1)
}

/** An allocation that asks for more than its bill still owes, with the bill that would cover it. */
internal data class BillOverage(val excessMinor:Long,val totalMinor:Long,val raised:KnownBillDraft)
/** [stated]: the amounts are copied from the platform's details, not worked out from the bill. */
internal fun billOverage(row:FinancialStatementRow,a:AllocationDraft,currency:Currency,stated:Boolean):BillOverage? {
    val owed=row.outstanding
    val principal=a.principal.minorOrNull(currency)?:return null
    val charges=a.chargesMinor(currency)?:return null
    val excess=principal+charges-owed.totalMinor
    if(excess<=0&&principal<=(owed.principalMinor?:principal)&&charges<=(owed.feeMinor?:charges))return null
    val (total,raised)=coveringBill(row,principal,charges,currency,stated)
    return BillOverage(excess,total,raised)
}

/** The bill as the platform's details describe it, once they cover everything it still owes. */
internal fun statedBill(row:FinancialStatementRow,a:AllocationDraft,currency:Currency):KnownBillDraft? {
    val principal=a.principal.minorOrNull(currency)?:return null
    val charges=a.chargesMinor(currency)?:return null
    if(principal+charges<row.outstanding.totalMinor)return null
    return coveringBill(row,principal,charges,currency,true).second
}

private fun AllocationDraft.chargesMinor(currency:Currency):Long? =
    interest.minorOrNull(currency)?.let{i->fee.minorOrNull(currency)?.let{i+it}}

private fun coveringBill(row:FinancialStatementRow,principal:Long,charges:Long,currency:Currency,stated:Boolean):Pair<Long,KnownBillDraft> {
    val owed=row.outstanding
    val excess=principal+charges-owed.totalMinor
    // A part the bill does not know is what was paid so far plus what is stated now, but only when this payment covers the rest.
    val whole=stated&&excess>=0
    val nextPrincipal=row.bill.principalMinor?.plus(owed.principalMinor?.let{(principal-it).coerceAtLeast(0)}?:0)
        ?:(owed.paidPrincipalMinor+principal).takeIf{whole}
    val nextFee=row.bill.feeMinor?.takeUnless{owed.feeUnknown}?.plus(owed.feeMinor?.let{(charges-it).coerceAtLeast(0)}?:0)
        ?:(owed.paidFeeMinor+charges).takeIf{whole}
    val total=if(nextPrincipal!=null&&nextFee!=null)nextPrincipal+nextFee else row.bill.totalMinor+excess.coerceAtLeast(0)
    fun plain(value:Long)=Money(currency,value).decimal.toPlainString()
    return total to KnownBillDraft(row.bill.date,plain(total),nextPrincipal?.let(::plain).orEmpty(),nextFee?.let(::plain).orEmpty(),row.bill.paymentAccountId)
}

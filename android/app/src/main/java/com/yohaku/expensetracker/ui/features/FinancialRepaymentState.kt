package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.data.repository.repaymentSuggestion
import com.yohaku.expensetracker.data.repository.FinancialStatementRow
import com.yohaku.expensetracker.data.repository.RepaymentScope
import com.yohaku.expensetracker.data.db.EventEntity
import kotlinx.serialization.Serializable
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money

private fun Long.plain(currency:Currency)=Money(currency,this).decimal.toPlainString()

@Serializable internal data class AllocationDraft(val billId:String?=null,val contractId:String?=null,val principal:String="",val interest:String="",val fee:String="",val credited:String="",val creditEvidence:String="")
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
    val suggestion:RepaymentSuggestionSnapshot?=null
) {
    fun snapshot(basis:String)=RepaymentSuggestionSnapshot(basis,paid,principal,interest,fee,rows)
    val paidEdited get()=suggestion?.paid!=paid
    val untouched get()=suggestion!=null && suggestion==snapshot(suggestion.basis)
    fun reallocated(fresh:RepaymentDraft)=copy(paid=if(paidEdited)paid else fresh.paid,
        principal=fresh.principal,interest=fresh.interest,fee=fresh.fee,rows=fresh.rows,singleTarget=fresh.singleTarget,
        interestManual=fresh.interestManual,interestDerived=fresh.interestDerived,enteredComponents=emptySet(),
        requestVersion=fresh.requestVersion,suggestion=fresh.suggestion)
    fun withReceiptInterest(currency:Currency):RepaymentDraft {
        if(interestManual || (!interestDerived && interest.isNotBlank()) || suggestedReceipt)return this
        fun minor(value:String)=runCatching{Money.parse(value,currency).minor}.getOrNull()
        val receivedMinor=minor(received)
        val principalMinor=minor(principal)
        val feeMinor=minor(fee)
        val remainder=if(receivedMinor!=null && principalMinor!=null && feeMinor!=null)
            (receivedMinor-principalMinor-feeMinor).takeIf{it>=0} else null
        return copy(interest=remainder?.plain(currency).orEmpty(),interestDerived=remainder!=null)
    }
    fun canShareComposition():Boolean=rows.isEmpty()||rows.singleOrNull()?.let{it.principal==principal&&it.interest==interest&&it.fee==fee}==true
    fun withSingleAllocation():RepaymentDraft=if(singleTarget==true)copy(rows=rows.map{it.copy(principal=principal,interest=interest,fee=fee)})else this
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

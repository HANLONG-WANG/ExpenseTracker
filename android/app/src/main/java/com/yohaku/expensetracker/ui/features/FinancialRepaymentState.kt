package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.data.repository.knownTotal
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.FinancialStatementRow
import com.yohaku.expensetracker.domain.finance.AllocationOrder
import com.yohaku.expensetracker.domain.finance.FinancialCalculationBasis
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money

/** Suggestions describe saved obligations, never platform receipt or payment-side fees. Interest and fee are null when the bill's charge is unknown. */
internal data class RepaymentSuggestion(val paid:Long?,val principal:Long?,val interest:Long?,val fee:Long?) {
    val split:Boolean get()=interest!=null&&fee!=null
    fun differsFromPaid(value:String,currency:Currency):Boolean = paid!=null &&
        value.trim().toBigDecimalOrNull()?.let{it.compareTo(Money(currency,paid).decimal)!=0}==true
}
internal fun RepaymentSuggestion.contractSplit(credited:Long,order:AllocationOrder):RepaymentSuggestion? {
    val p=principal?:return null
    val i=interest?:return null
    val f=fee?:return null
    if(credited !in 1..Math.addExact(p,Math.addExact(i,f)))return null
    val principalPart=if(order==AllocationOrder.PRINCIPAL_FIRST)minOf(p,credited) else (credited-i-f).coerceAtLeast(0)
    val charges=credited-principalPart
    // The contract specifies principal vs charges, but may not prioritize interest vs a platform fee.
    val feePart=when{charges==i+f->f;f==0L||charges==0L->0L;i==0L->charges;else->null}
    return RepaymentSuggestion(credited,principalPart,feePart?.let{charges-it},feePart)
}
internal fun repaymentSuggestion(row:FinancialStatementRow,stale:Boolean):RepaymentSuggestion {
    if(stale&&!row.bill.confirmed)return RepaymentSuggestion(null,null,null,null)
    val paid=row.cashRequiredMinor?.takeIf{it>0}
    val principal=row.outstanding.principalMinor?.let{p->row.pendingPrincipalMinor?.let{p-it}}?.takeIf{it>=0}
    if(row.outstanding.feeUnknown)return RepaymentSuggestion(null,principal,null,null)
    val charges=row.outstanding.feeMinor?.let{f->row.pendingFeeMinor?.let{f-it}}?.takeIf{it>=0}
    // The charge is interest unless a calculation lists an additional fee; interest and fee are summed everywhere downstream.
    val basis=row.bill.basisJson?.let{Json.decodeFromString<FinancialCalculationBasis>(it)}
    val fee=charges?.let{remaining->
        row.pendingPlatformFeeMinor?.let{pending->
            val additional=(basis?.additionalFeeMinor?:0L)-row.outstanding.paidPlatformFeeMinor-pending
            val adjusted=row.bill.feeMinor?.minus(row.outstanding.paidFeeMinor)!=row.outstanding.feeMinor
            when {
                remaining==0L->0L
                basis?.additionalFeeUnknown==true||adjusted&&additional>0->null
                else->additional.takeIf{it in 0L..remaining}
            }
        }
    }
    return RepaymentSuggestion(paid,principal,fee?.let{charges!!-it},fee)
}
private fun Long.plain(currency:Currency)=Money(currency,this).decimal.toPlainString()

@Serializable internal data class CheckedDebit(val billId:String,val date:String,val payer:String,val paid:Money)
internal data class RepaymentGroup(val date:String,val payer:String?,val currency:String?,val unresolvedBill:String?)
internal fun BookSnapshot.repaymentGroups(rows:List<FinancialStatementRow>)=rows
    .filter{it.outstanding.hasUnpaidObligation && it.cashRequiredMinor!=0L && it.paidTowardEstimateMinor==null}
    .groupBy{row->
        val payer=accounts.firstOrNull{it.id==row.cashAccountId && it.active}
        RepaymentGroup(row.bill.date,payer?.id,payer?.currency,row.bill.id.takeIf{payer==null})
    }

@Serializable internal data class AllocationDraft(val billId:String?=null,val contractId:String?=null,val principal:String="",val interest:String="",val fee:String="",val credited:String="",val creditEvidence:String="")
@Serializable internal data class RepaymentDraft(
    val source:String?=null,val paid:String="",val date:String,val received:String="",val principal:String="",val interest:String="",val fee:String="",val feeBase:String="",
    val confirmed:Boolean=false,val clearingDate:String,val type:String="NORMAL",val sourceFee:String="",val sourceFeeBase:String="",
    val rows:List<AllocationDraft> = emptyList(),val linkedTransfer:String?=null,val existing:String?=null,val note:String="",
    val interestManual:Boolean=false,
    // Legacy drafts can have independent allocations and a previously derived interest amount.
    val singleTarget:Boolean?=null,val interestDerived:Boolean=false,
    val debitObserved:Boolean=false,val confirmationChoice:Boolean?=null,val suggestedReceipt:Boolean=false,
    val explainedInSource:String="",val paymentEvidence:String="",val receiptEntered:Boolean=false,
    val enteredComponents:Set<String> = emptySet(),val eventRevision:Int?=null,val requestVersion:Int?=null
) {
    /** Reconcile the bank observation with each confirmed bill before suggesting one-step clearing. */
    fun assessClearing(debt:Currency,sourceCurrency:Currency?,today:String,targets:List<FinancialStatementRow>):RepaymentDraft {
        fun minor(value:String,unit:Currency=debt)=runCatching{Money.parse(value,unit).minor}.getOrNull()
        val byBill=targets.associateBy{it.bill.id}
        val composition=listOf(principal,interest,fee).map{minor(it)}
        val total=composition.takeIf{it.all{v->v!=null}}?.sumOf{it!!}
        val assigned=rows.map{listOf(minor(it.principal),minor(it.interest),minor(it.fee))}
        val fullyAssigned=rows.isNotEmpty() && rows.all{it.billId!=null || it.contractId!=null} &&
            assigned.all{amounts->amounts.all{it!=null}} &&
            composition==composition.indices.map{i->assigned.sumOf{it[i]!!}}
        val creditsAgree=rows.indices.all{i->
            val row=rows[i]
            row.credited.isBlank() || (row.creditEvidence.isNotBlank()&&minor(row.credited)==assigned[i].knownTotal())
        }
        val billEvidence=rows.indices.all{i->
            val target=byBill[rows[i].billId]?:return@all false
            val split=repaymentSuggestion(target,false)
            target.bill.confirmed && target.cashAccountId==source && split.paid!=null &&
                assigned[i]==listOf(split.principal,split.interest,split.fee)
        }
        val complete=fullyAssigned && creditsAgree && (billEvidence || receiptEntered && enteredComponents.containsAll(listOf("principal","interest","fee")))
        val same=debt==sourceCurrency
        val comparable=if(same)total else sourceCurrency?.let{minor(explainedInSource,it)}?.takeIf{paymentEvidence.isNotBlank()}
        val paidMinor=sourceCurrency?.let{minor(paid,it)}
        val fees=sourceCurrency?.let{minor(sourceFee,it)}
        val matches=complete && total!=null && debitObserved && date<=today && clearingDate<=today &&
            comparable!=null && paidMinor!=null && fees!=null && comparable==paidMinor-fees
        val suggest=matches && same && fees==0L && !receiptEntered && (received.isBlank() || suggestedReceipt)
        val receipt=if(suggest)paid else if(suggestedReceipt)"" else received
        return copy(received=receipt,suggestedReceipt=suggest,confirmed=confirmationChoice?:(matches && minor(receipt)==total))
    }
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

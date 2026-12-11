package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.FinancialRequestEntity
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import kotlinx.serialization.Serializable

@Serializable sealed interface RepaymentAnchor {
    @Serializable data object Account:RepaymentAnchor
    @Serializable data object Unassigned:RepaymentAnchor
    @Serializable data class Debit(val date:String,val payer:String?,val members:List<String> = emptyList()):RepaymentAnchor
    @Serializable data class Date(val date:String):RepaymentAnchor
    @Serializable data class Bill(val id:String):RepaymentAnchor
    @Serializable data class Period(val id:String?,val bills:List<String>,val date:String?,val payer:String?):RepaymentAnchor
    @Serializable data class Contract(val id:String):RepaymentAnchor
    @Serializable data class Event(val id:String):RepaymentAnchor
    @Serializable data class Source(val seed:StatementSupplementSeed):RepaymentAnchor
}

internal data class RepaymentScope(
    val rows:List<FinancialStatementRow> = emptyList(),val payer:String?=null,val date:String?=null,
    val suggestedMinor:Long?=null,val contract:String?=null,val event:String?=null,
    val request:FinancialRequestEntity?=null,val source:StatementSupplementSeed?=null,
    val choices:List<RepaymentScope> = emptyList(),val memberIds:List<String> = emptyList(),
    val actualPaid:Money?=null,val actualDate:String?=null,val choiceAnchor:RepaymentAnchor?=null,val resolvedAnchor:RepaymentAnchor?=null
)

internal fun List<CashTimelineItem>.debitAnchor():RepaymentAnchor.Debit {
    val first=first()
    return RepaymentAnchor.Debit(first.scheduledDate,first.accountId,map{it.id}.sorted())
}

internal fun CashTimelineItem.repaymentAnchor():RepaymentAnchor = when(kind){
    "BILL"->RepaymentAnchor.Bill(id.removePrefix("bill:"))
    "REQUEST"->RepaymentAnchor.Period(id.removePrefix("request:"),periodBillIds,scheduledDate,accountId)
    "PAID"->RepaymentAnchor.Event(id.removePrefix("payment:"))
    "BILL_GROUP"->listOf(this).debitAnchor()
    else->error("No repayment target for $kind")
}

internal fun FinancialDraftContext.repaymentTarget():RepaymentAnchor = repaymentAnchor
    ?:statement?.let(RepaymentAnchor::Source)?:targetId?.let(RepaymentAnchor::Event)
    ?:contractId?.let(RepaymentAnchor::Contract)?:requestId?.let{RepaymentAnchor.Period(it,listOfNotNull(billId),paymentDate,null)}
    ?:billId?.let(RepaymentAnchor::Bill)?:paymentDate?.let(RepaymentAnchor::Date)?:RepaymentAnchor.Account

internal fun BookSnapshot.resolveRepaymentScope(anchor:RepaymentAnchor,summary:FinancialAccountSummary,
    items:List<CashTimelineItem>):RepaymentScope {
    val eligible=summary.cashRows.filter{it.outstanding.hasUnpaidObligation && it.rollingMinor!=0L}
    fun scope(parts:List<CashTimelineItem>):RepaymentScope {
        val ids=parts.flatMap{if(it.kind=="BILL")listOf(it.id.removePrefix("bill:"))else it.periodBillIds}.toSet()
        val request=parts.singleOrNull{it.kind=="REQUEST"}?.let{i->summary.requests.find{i.id=="request:"+it.request.requestId}?.request}
        return RepaymentScope(eligible.filter{it.bill.id in ids},parts.first().accountId,parts.first().scheduledDate,
            parts.map{it.amountMinor}.knownTotal(),request=request,memberIds=parts.map{it.id})
    }
    fun groups(parts:List<CashTimelineItem>):RepaymentScope {
        val choices=parts.groupBy{item->
            val payer=accounts.find{it.id==item.accountId&&it.active}
            Triple(item.scheduledDate,payer?.id,item.id.takeIf{payer==null})
        }.values.map(::scope).sortedWith(compareBy({it.date},{it.payer},{it.memberIds.minOrNull()}))
        return choices.singleOrNull()?:RepaymentScope(choices=choices)
    }
    val pending=items.filter{it.needsFunding}
    return when(anchor){
        RepaymentAnchor.Account->{
            val earliest=pending.minOfOrNull{it.scheduledDate}
            groups(pending.filter{it.scheduledDate==earliest})
        }
        RepaymentAnchor.Unassigned->RepaymentScope()
        is RepaymentAnchor.Contract->RepaymentScope(contract=anchor.id)
        is RepaymentAnchor.Event->{
            val e=visibleById[anchor.id]
            val post=e?.let{storedPostingsByEvent[it.id].orEmpty().find{p->p.accountId==e.accountId && p.deltaMinor<0}}
            RepaymentScope(event=anchor.id,payer=e?.accountId,actualDate=post?.date?:e?.date,actualPaid=e?.let(::accountMoney))
        }
        is RepaymentAnchor.Date->groups(pending.filter{it.scheduledDate==anchor.date})
        is RepaymentAnchor.Debit->groups(pending.filter{it.scheduledDate==anchor.date && it.accountId==anchor.payer &&
            (anchor.members.isEmpty() || it.id in anchor.members)})
        is RepaymentAnchor.Bill->{
            val holder=pending.find{it.kind=="BILL" && it.id=="bill:${anchor.id}" || anchor.id in it.periodBillIds}
            val debit=holder?.let{h->pending.filter{it.sourceId==h.sourceId && it.scheduledDate==h.scheduledDate && it.accountId==h.accountId}}.orEmpty()
            if(holder!=null && accounts.any{it.id==holder.accountId && it.active} && (holder.kind!="BILL" || debit.size>1))
                groups(debit).copy(resolvedAnchor=debit.debitAnchor())
            else {
                val row=summary.cashRows.find{it.bill.id==anchor.id}
                RepaymentScope(listOfNotNull(row),row?.cashAccountId,row?.bill?.date,row?.cashRequiredMinor)
            }
        }
        is RepaymentAnchor.Period->{
            val fund=summary.requests.find{it.request.requestId==anchor.id}
            val covered=fund?.covered.orEmpty()
            val outside=eligible.filter{it.bill.id in anchor.bills && it.bill.id !in covered}
            val parts=buildList {
                if(fund!=null)add(items.single{it.id=="request:"+fund.request.requestId})
                outside.forEach{row->
                    val date=if(fund==null)anchor.date?:row.bill.date else row.bill.date
                    val payer=if(fund==null)anchor.payer?:row.cashAccountId else row.cashAccountId
                    add(CashTimelineItem("bill:"+row.bill.id,"BILL",row.plan.accountId,date,row.plan.name,payer,
                        row.plan.currency,row.cashRequiredMinor,false,null))
                }
            }
            val resolved=groups(parts)
            if(resolved.choices.isEmpty())resolved.copy(date=resolved.date?:anchor.date,payer=resolved.payer?:anchor.payer)
            else resolved.copy(choices=resolved.choices.map{choice->
                choice.copy(choiceAnchor=RepaymentAnchor.Period(choice.request?.requestId,choice.rows.map{it.bill.id}.sorted(),choice.date,choice.payer))
            })
        }
        is RepaymentAnchor.Source->{
            val seed=anchor.seed
            val post=storedPostings.find{it.id==seed.reviewedPostingId}
            val event=post?.eventId?:seed.originalEventId
            val date=post?.date?:seed.postedDate
            val actual=post?.let{Money(Currency.valueOf(it.currency),-it.deltaMinor)}?:seed.row.settlement.takeIf{seed.row.direction=="out"}?.let{Money.parse(it.amount,Currency.valueOf(it.currency))}
            val match=pending.filter{it.scheduledDate==date && (seed.row.direction!="out" || it.accountId==seed.accountId)}
            val due=groups(match)
            due.copy(source=seed,event=event,date=date,payer=post?.accountId?:seed.accountId.takeIf{seed.row.direction=="out"}?:due.payer,
                choices=emptyList(),actualPaid=actual,actualDate=date)
        }
    }
}

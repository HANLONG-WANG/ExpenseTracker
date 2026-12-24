package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.model.*

internal enum class OpeningMissing { PARTIAL, UNCONFIRMED, DATE, BILL, COMPLEX, AMOUNT }
internal data class OpeningCheck(
    val account:AccountEntity,val plan:FinancialPlanEntity?,val bill:FinancialBillEntity?,
    val listed:Map<String,Long>,val marked:Map<String,Long>,val missing:Set<OpeningMissing>
){
    val pending=listed-marked.keys
    val expected=listed.values.sum().takeIf{missing.isEmpty()}
}

/** Only one source at a time. A period total is never evidence for an unlisted purchase. */
internal fun openingCheck(account:AccountEntity,source:StatementReviewProjection?,finance:FinancialGraph,paymentDate:String?):OpeningCheck {
    val file=source?.file
    val info=file?.statement_info
    val plans=finance.plans.filter{it.active && it.origin=="OPENING" && it.accountId==account.id && it.currency==account.currency}.associateBy{it.id}
    val bill=finance.bills.singleOrNull{it.active && it.planId in plans && it.date==paymentDate}
    val problems=mutableSetOf<OpeningMissing>()
    if(account.type!="CREDIT"||bill==null||info?.payment_date!=paymentDate)problems+=OpeningMissing.BILL
    if(info?.scope!="whole_period"||info.status!="confirmed")problems+=OpeningMissing.UNCONFIRMED
    if(file==null||!file.complete||file.issues.isNotEmpty()||info?.components_complete!=true)problems+=OpeningMissing.PARTIAL
    val parts=file?.componentEvidence().orEmpty()
    val byRow=parts.groupBy{it.row_id}
    val rows=source?.rows.orEmpty().associateBy{it.row_id}
    val currency=Currency.valueOf(account.currency)
    val amounts=mutableMapOf<String,Long>()
    val marked=mutableSetOf<String>()
    if(source!=null){
        val resolved=StatementReviewRows(source,finance)
        marked+=source.openingRows
        marked+=resolved.openingPurchases.filter{it in resolved.verified}.mapNotNull{parts[it].row_id}
    }
    fun date(row:StatementRow?,part:StatementComponent?)=row?.occurred_date?:row?.date?.takeIf{file?.date_basis=="occurred_date"}?:part?.original_date
    fun simple(payment:StatementPayment?)=payment?.method in setOf(null,"single") && (payment?.installment_count?:1)==1
    for((id,row) in rows){
        val linked=byRow[id].orEmpty()
        val day=date(row,linked.firstOrNull())
        if(day==null){problems+=OpeningMissing.DATE;continue}
        if(day>=account.openingDate)continue
        if(row.direction!="out"||row.event_hint !in setOf(null,"expense")||linked.any{it.kind!="purchase"}){
            problems+=OpeningMissing.COMPLEX;continue
        }
        if(row.settlement.currency!=account.currency){problems+=OpeningMissing.AMOUNT;continue}
        val amount=Money.parse(row.settlement.amount,currency).minor
        amounts[id]=amount
        if(!simple(row.payment))problems+=OpeningMissing.COMPLEX
        if(linked.size!=1||linked.single().amount?.let{it.currency==account.currency&&Money.parse(it.amount,currency).minor==amount}!=true)
            problems+=OpeningMissing.AMOUNT
    }
    for((index,part) in parts.withIndex()){
        if(source!!.ignores(part))continue
        val day=date(rows[part.row_id],part)
        if(day==null){problems+=OpeningMissing.DATE;continue}
        if(day>=account.openingDate)continue
        if(part.kind!="purchase"||!simple(part.payment))problems+=OpeningMissing.COMPLEX
        if(part.amount?.currency!=account.currency)problems+=OpeningMissing.AMOUNT
        else if(part.row_id==null&&part.kind=="purchase")amounts["part:$index"]=Money.parse(part.amount.amount,currency).minor
        if(part.original_period!=null&&info?.original_period!=null&&part.original_period!=info.original_period)problems+=OpeningMissing.COMPLEX
    }
    return OpeningCheck(account,plans[bill?.planId],bill,amounts,amounts.filterKeys{it in marked},problems)
}

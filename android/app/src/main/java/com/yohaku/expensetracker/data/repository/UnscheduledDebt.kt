package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.AccountType
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.YearMonth

@Serializable data class StatementWait(val bookId:String,val accountId:String,val reason:String,val until:String) {
    fun hides(book:String,account:String?,code:String,date:String)=bookId==book&&accountId==account&&reason==code&&date<until
}
internal data class DebtAttentionItem(val reason:String,val event:EventEntity?=null,val mode:String?=null,val planId:String?=null,
    val bill:FinancialBillEntity?=null,val principal:Long?=null,val contract:DebtContractEntity?=null)

internal fun BookSnapshot.debtAttentionItems(a:AccountEntity,f:FinancialGraph,summary:FinancialAccountSummary,asOf:String):List<DebtAttentionItem> = buildList {
    for(row in summary.rows)if(row.cashIssue in setOf("PAYMENT_ACCOUNT_REQUIRED","PAYMENT_ACCOUNT_INACTIVE")&&
        row.rollingMinor!=0L&&row.outstanding.hasUnpaidObligation)
        add(DebtAttentionItem("BILL_PAYMENT_ACCOUNT",planId=row.plan.id,bill=row.bill))
    val early=recordsBeforeOpening(a).map{it.event}
    early.forEach{add(DebtAttentionItem("RECORD_BEFORE_OPENING",it))}
    addAll(settledRemainders(a,f,summary,asOf))
    val credits=pendingCredits()
    val pendingPrincipal=repayments.filter{it.debtAccountId==a.id&&!it.clearingApplied&&
        visibleById[it.eventId]?.date?.let{date->date<=asOf}==true&&(it.receivedMinor!=null||visibleById[it.eventId]?.currency==a.currency||it.explainedInSourceMinor!=null)&&repaymentAllocations.filter{row->row.eventId==it.eventId}.all{row->credits[row.id]!=null&&row.componentTotal()!=null}}
        .sumOf{payment->
            val event=visibleById.getValue(payment.eventId)
            val known=payment.principalMinor?:repaymentAllocations.filter{it.eventId==payment.eventId}.sumOf{it.principalMinor?:0}
            val received=payment.receivedMinor
            val paid=event.amountMinor.takeIf{event.currency==a.currency}?.minus(payment.sourceFeeMinor?:0)
            listOfNotNull(known,received,paid).min().coerceAtLeast(0L)
        }
    if(!a.active||cashBalanceAt(a,asOf)<=pendingPrincipal)return@buildList
    for(e in summary.unplanned.filter{it.date<=asOf}) {
        val mode=e.cardPaymentMode?:contracts.firstOrNull{it.fundingEventId==e.id}?.mode
        val code=when {
            a.type!=AccountType.CREDIT.name->"UNSCHEDULED_BORROWING"
            e.cardPaymentChoice==null&&e.cardPaymentMode==null->"CARD_PAYMENT_CHOICE_REQUIRED"
            mode==null->"CARD_AUTOMATIC_RULE_INCOMPLETE"
            mode in setOf("SINGLE","INSTALLMENT")->cardEntrySchedule(e,accounts,f.rules).issue?:"UNSCHEDULED_PURCHASE"
            else->"UNSCHEDULED_PURCHASE"
        }
        // An earlier rule would not help a purchase the opening amount already holds.
        if(code=="CARD_RULE_STARTS_LATER"&&e in early)continue
        add(DebtAttentionItem(code,e,mode,principal=financialSourcePrincipal(e.id,a.id)?.minor))
    }
    if((summary.unassignedOpeningMinor?:0)>0)add(DebtAttentionItem("UNASSIGNED_OPENING",principal=summary.unassignedOpeningMinor))
    if((summary.unassignedOpeningMinor?:0)<0)add(DebtAttentionItem("OPENING_PLANS_EXCEED",principal=Math.negateExact(summary.unassignedOpeningMinor!!)))
    summary.currentRemainders(f).forEach{add(DebtAttentionItem("RECONCILIATION_REMAINDER",planId=it.planId,principal=it.principalMinor))}
}

internal fun nextStatementClose(f:FinancialGraph,accountId:String,modes:Set<String>,date:LocalDate):LocalDate? {
    val from=date.plusDays(1)
    val versions=f.rules.filter{it.accountId==accountId&&(modes.isEmpty()||it.mode in modes)}
    return versions.groupBy{it.mode}.values.mapNotNull{rows->
        val timeline=rows.groupBy{it.effectiveFrom}.values.map{it.maxBy{row->row.version}}.sortedBy{it.effectiveFrom}
        timeline.firstNotNullOfOrNull{rule->
            val day=Json.decodeFromString<FinancialRuleVersion>(rule.json).billing?.closingDay?.takeIf{it in 1..31}
            if(day==null)null else {
                val start=maxOf(from,LocalDate.parse(rule.effectiveFrom))
                val month=YearMonth.from(start)
                val close=dayInMonth(month,day).takeIf{it>=start}?:dayInMonth(month.plusMonths(1),day)
                close.takeIf{timeline.none{next->next.effectiveFrom>rule.effectiveFrom&&next.effectiveFrom<=close.toString()}}
            }
        }
    }.minOrNull()
}

internal data class SinglePaymentChange(val original:EventEntity,val event:EventEntity,val forecast:FinancialPredictionReview?,val issue:String?)
internal class SinglePaymentReview(val basis:StatementActionBasis,val token:String,val changes:List<SinglePaymentChange>,val impacts:List<StatementPeriodImpact>){
    val before get()=basis.state
    val date get()=basis.today.toString()
}

// Only an unchosen method may be asserted in bulk. Existing payment facts stay editable individually.
internal suspend fun LedgerRepository.previewSinglePayments(bookId:String,accountId:String,ids:List<String>):SinglePaymentReview=db.withTransaction {
    val token=beginLocalReview(bookId,"single:$accountId")
    val basis=statementBasis(bookId)
    val before=basis.state
    val s=before.ledger
    val account=s.accounts.single{it.id==accountId&&it.active&&it.type==AccountType.CREDIT.name}
    val today=LocalDate.now(clock).toString()
    val eligible=s.debtAttentionItems(account,before.finance,s.financialAccountSummary(before.finance,accountId,today),today)
        .filter{it.reason=="CARD_PAYMENT_CHOICE_REQUIRED"}.mapNotNull{it.event?.id}.toSet()
    require(ids.isNotEmpty()&&ids.distinct().size==ids.size&&eligible.containsAll(ids)){"消费已变化，请重新核对 / 利用記録が変わりました。再確認してください"}
    val chosen=ids.associateWith{id->
        val old=s.visibleById.getValue(id)
        before.requireFinancialSourceAvailable(id)
        old.copy(cardPaymentChoice="SINGLE",cardPaymentMode="SINGLE",cardPaymentRuleId=null,revision=Math.addExact(old.revision,1))
    }
    // A purchase an original already lists is scheduled in that original's period from the start.
    val listed=s.copy(events=s.events.map{chosen[it.id]?:it}).let{next->
        val owner=next.storedPostings.associate{it.id to it.eventId}
        next.statementBillingLinks(next.reviewStatements(basis.batches,basis.decisions)).groupBy{owner.getValue(it.postingId)}
            .mapValues{(_,links)->links.map{it.month}.distinct().singleOrNull()}
    }
    val events=chosen.mapValues{(id,event)->event.copy(cardBillingMonth=listed[id])}
    val after=before.copy(ledger=s.copy(events=s.events.map{events[it.id]?:it}))
    val changes=events.map{(id,event)->
        val old=s.visibleById.getValue(id)
        val schedule=cardEntrySchedule(event,s.accounts,before.finance.rules)
        val input=cardPredictionInput(after,event,account,schedule)
        val forecast=input?.let{prepareFinancialPrediction(after,it)}
        SinglePaymentChange(old,event,forecast?.takeIf{it.calculation is Calculation.Ready},schedule.issue?:forecast?.calculationIssues()?.firstOrNull())
    }
    val forecasts=changes.mapNotNull{it.forecast}
    val projected=after.copy(finance=after.finance.copy(plans=after.finance.plans+forecasts.map{it.plan.copy(origin="CARD_ENTRY")},
        bills=after.finance.bills+forecasts.flatMap{it.bills}))
    val months=changes.map{before.finance.rules.billingMonth(it.event)?:YearMonth.parse(it.event.date.take(7))}.distinct().sorted()
    SinglePaymentReview(basis,token,changes,months.map{periodImpact(before,projected,accountId,it,basis.today,basis.batches)})
}

internal suspend fun LedgerRepository.commitSinglePayments(review:SinglePaymentReview):Boolean=db.withTransaction {
    val s=review.before.ledger
    val scope="single:${review.changes.first().event.accountId}"
    if(!isCurrentLocalReview(s.book.id,scope,review.token)||statementBasis(s.book.id)!=review.basis)return@withTransaction false
    withLocalReviewUndo(s.book.id,scope) {
        for(change in review.changes) {
            val e=change.event
            dao.putEvent(e)
            val details=json.encodeToString(s.entryDetails(e.id))
            dao.putRevision(RevisionEntity(e.bookId,id(),e.id,e.revision,clock.millis(),json.encodeToString(change.original),json.encodeToString(e),details,details,skipsDefaults=true))
            change.forecast?.let{writeFinancialPrediction(it,"SOURCE_UPDATED",e.id,"CARD_ENTRY")}
        }
    }
    dropLocalReview(s.book.id,scope)
    true
}

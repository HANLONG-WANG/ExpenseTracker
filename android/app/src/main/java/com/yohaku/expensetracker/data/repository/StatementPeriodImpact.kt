package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.finance.contractualMonth
import com.yohaku.expensetracker.domain.model.AccountType
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.model.Currency
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import com.yohaku.expensetracker.domain.reconcile.periodComponent
import java.time.LocalDate
import java.time.YearMonth

/** A component cites an immutable index in the original file. A revised bill needs review again. */
@Serializable data class StatementComponentLink(val billId:String,val revision:Int,val suppliedAmount:FileMoney?=null)
@Serializable data class OpeningDebtEvidence(val openingDate:String,val openingMinor:Long,val occurredDate:String,val currency:String,val amountMinor:Long)
/** [ignoredRows]: rows the user marked as misread. The original keeps them; see [StatementReviewProjection.rows]. */
@Serializable internal data class StatementLinks(val components:Map<String,StatementComponentLink> = emptyMap(),
    val openingRows:Map<String,OpeningDebtEvidence> = emptyMap(),val ignoredRows:Set<String> = emptySet()) {
    fun stored():String?=when {
        openingRows.isNotEmpty() || ignoredRows.isNotEmpty()->FileProtocols.json.encodeToString(serializer(),this)
        components.isNotEmpty()->FileProtocols.json.encodeToString(components)
        else->null
    }
}
internal fun StatementBatchEntity.links():StatementLinks {
    val raw=componentLinksJson?:return StatementLinks()
    val objectValue=FileProtocols.json.parseToJsonElement(raw).jsonObject
    return if("openingRows" in objectValue || "ignoredRows" in objectValue)FileProtocols.json.decodeFromJsonElement(StatementLinks.serializer(),objectValue)
        else StatementLinks(components=FileProtocols.json.decodeFromString(raw))
}
fun StatementBatchEntity.componentLinks():Map<String,StatementComponentLink> = links().components

internal fun AccountEntity.openingEvidence(file:StatementFile,row:StatementRow):OpeningDebtEvidence? {
    val date=row.occurred_date?:row.date.takeIf{file.date_basis=="occurred_date"}?:return null
    if(type!="CREDIT" || id!=file.account_id || date>=openingDate || row.direction!="out" || row.settlement.currency!=currency ||
        row.event_hint !in setOf(null,"expense") || file.periodComponent(row))return null
    val amount=Money.parse(row.settlement.amount,Currency.valueOf(currency)).minor
    return OpeningDebtEvidence(openingDate,openingMinor,date,currency,amount).takeIf{amount in 1..openingMinor}
}

data class PeriodComponentEvidence(val batchId:String,val index:Int,val rowId:String?,val billId:String?,val active:Boolean,val statementMonth:YearMonth,val originalPeriod:String?,
    val kind:String,val amount:FileMoney?,val locations:List<StatementLocation>,val sourceRef:String?)
data class PeriodComposition(val accountId:String,val month:YearMonth,val currency:String,
    val bills:List<FinancialStatementRow>,val knownMinor:Long,val unknown:List<String>,val evidence:List<PeriodComponentEvidence>,val refunds:List<PeriodRefund> = emptyList(),val adjustments:List<PeriodAdjustment> = emptyList())

internal fun BookSnapshot.originalMonth(finance:FinancialGraph,plan:FinancialPlanEntity,bill:FinancialBillEntity):YearMonth? {
    // The rule and predicted date on the bill identify its original cycle even after a debit-date confirmation.
    val event=visibleById[plan.sourceEventId]
    if((plan.origin=="CARD_ENTRY" || plan.origin=="EVENT" && plan.mode=="SINGLE") && event?.cardBillingMonth!=null && event.cardPaymentChoice !in setOf("BONUS","DEFERRED"))
        return YearMonth.parse(event.cardBillingMonth).plusMonths(bill.number-1L)
    val rule=finance.rules.firstOrNull{it.id==bill.ruleVersionId}
    val billing=rule?.definition()?.billing?:return null
    val offset=billing.paymentMonthOffset?:return null
    val predicted=LocalDate.parse(bill.predictedDate?:bill.date)
    val month=if(billing.shiftWeekend==true||billing.shiftHolidays==true)billing.paymentDay?.let{billing.contractualMonth(predicted,it)} else null
    return (month?:YearMonth.from(predicted)).minusMonths(offset.toLong())
}

internal fun BookSnapshot.openingPurchaseTargets(finance:FinancialGraph,file:StatementFile,c:StatementComponent):List<FinancialBillEntity> {
    val account=accounts.firstOrNull{it.id==file.account_id && it.type=="CREDIT"}?:return emptyList()
    val row=file.rows.find{it.row_id==c.row_id && it.direction=="out"}?:return emptyList()
    val date=row.occurred_date?:row.date.takeIf{file.date_basis=="occurred_date"}?:c.original_date?:return emptyList()
    if(c.kind!="purchase" || date>=account.openingDate || row.settlement.currency!=account.currency)return emptyList()
    val amount=Money.parse(row.settlement.amount,Currency.valueOf(account.currency)).minor
    val plans=finance.plans.filter{it.accountId==account.id && it.active && it.origin=="OPENING"}.map{it.id}.toSet()
    return finance.bills.filter{it.active && it.planId in plans && it.principalMinor==amount &&
        (file.statement_info?.payment_date==null || it.date==file.statement_info.payment_date)}
}

internal fun BookSnapshot.componentTargets(finance:FinancialGraph,file:StatementFile,c:StatementComponent):List<FinancialBillEntity> {
    if(c.kind=="purchase")return openingPurchaseTargets(finance,file,c)
    val plans=finance.plans.filter{it.active&&it.accountId==file.account_id&&it.currency==file.account_currency}.associateBy{it.id}
    return finance.bills.filter{bill->
        val plan=plans[bill.planId]?:return@filter false
        val month=originalMonth(finance,plan,bill)
        bill.active && (c.payment?.installment_number==null||c.payment.installment_number==bill.number) &&
            (c.kind!="installment"||plan.mode in setOf("INSTALLMENT","FIXED_LOAN")) &&
            (c.kind!="revolving"||plan.mode in setOf("REVOLVING","CREDIT_LINE")) &&
            file.closingMonth(cardRules).let{period->period==null||month==null||period==month.toString()}
    }.sortedWith(compareBy<FinancialBillEntity>{it.date}.thenBy{it.number}.thenBy{it.id})
}

internal fun FinancialReviewState.periodComposition(accountId:String,month:YearMonth,asOf:LocalDate,batches:List<StatementBatchEntity> = emptyList()):PeriodComposition = ledger.periodComposition(finance,accountId,month,asOf,batches)

internal fun BookSnapshot.periodComposition(finance:FinancialGraph,accountId:String,month:YearMonth,asOf:LocalDate,batches:List<StatementBatchEntity>,assignedPeriods:Map<String,YearMonth> = emptyMap()):PeriodComposition {
    val ledger=this
    val account=ledger.accounts.single{it.id==accountId}
    val stale=finance.plans.filter{it.active&&it.accountId==accountId&&predictionEvidenceIssue(ledger,finance,it,true)!=null}.map{it.id}.toSet()
    val summary=ledger.buildFinancialAccountSummary(finance,accountId,asOf.toString(),stale,emptyList(),includeRequests=false)
    val incomplete=mutableListOf<String>()
    val periodReceipts=finance.currentRequests().filter{it.accountId==accountId}
    val receiptMonths=periodReceipts.flatMap{r->r.facts().billIds.map{it to YearMonth.parse(r.originalPeriod)}}.groupBy({it.first},{it.second})
    val sourceMonths=finance.requests.filter{it.sourceBatchId!=null}.associate{it.sourceBatchId to it.originalPeriod}
    val allEvidence=batches.filter{it.bookId==ledger.book.id&&it.accountId==accountId}.flatMap{batch->
        val file=FileProtocols.statement(batch.originalJson)
        val statementMonth=YearMonth.parse(file.closingMonth(cardRules)?:assignedPeriods[batch.id]?.toString()?:sourceMonths[batch.id]?:file.to.take(7))
        if(statementMonth==month){
            if(!file.complete||file.issues.isNotEmpty())incomplete+="STATEMENT_PARTIAL"
            if(file.statement_info?.components_complete==false)incomplete+="STATEMENT_COMPONENT_PENDING"
            if(file.statement_info?.status=="provisional")incomplete+="STATEMENT_PROVISIONAL"
        }
        val links=batch.componentLinks()
        val ignored=batch.links().ignoredRows
        file.componentEvidence().mapIndexedNotNull{index,c->
            if(c.row_id in ignored)return@mapIndexedNotNull null
            val link=links[index.toString()]
            val bill=summary.rows.find{it.bill.id==link?.billId}?.bill
            val source=file.rows.find{it.row_id==c.row_id}
            PeriodComponentEvidence(batch.id,index,c.row_id,link?.billId,bill!=null&&bill.revision==link?.revision,statementMonth,c.original_period,c.kind,
                c.amount?:link?.suppliedAmount,c.locations.orEmpty().ifEmpty{source?.locations.orEmpty()},c.source_ref?:source?.source_ref)
        }
    }
    val evidence=allEvidence.filter{it.statementMonth==month}
    val cited=allEvidence.filter{it.active}.groupBy{it.billId}.mapValues{(_,facts)->facts.map{it.statementMonth}.distinct().singleOrNull()}
    val groups=summary.rows.groupBy{ledger.originalMonth(finance,it.plan,it.bill)?:cited[it.bill.id]?:receiptMonths[it.bill.id]?.distinct()?.singleOrNull()}
    val rows=groups[month].orEmpty()
    val unknown=buildList {
        addAll(incomplete)
        if(evidence.any{it.kind in setOf("installment","carryover","interest","fee","revolving")&&(!it.active||it.amount==null)})add("STATEMENT_COMPONENT_PENDING")
        // Distinct imports can repeat the same fee. Compare each document to its bill without summing across documents.
        evidence.filter{it.active&&it.kind in setOf("interest","fee")}.groupBy{it.batchId to it.billId}.forEach{(key,parts)->
            val bill=summary.rows.first{it.bill.id==key.second}.bill
            val evidenced=parts.map{it.amount?.let{m->Money.parse(m.amount,Currency.valueOf(m.currency)).minor}}.knownTotal()
            if(evidenced!=null&&(bill.feeMinor==null||evidenced>bill.feeMinor!!))add("COMPONENT_FEE_DIFFERENCE")
        }
        if(groups[null].orEmpty().any{it.outstanding.hasUnpaidObligation})add("BILLING_MONTH_REQUIRED")
        if(summary.unplanned.any{event->finance.rules.billingMonth(event).let{it==null||it==month}}||
            summary.unassignedOpeningMinor!=0L||summary.reconciliationRemainders.isNotEmpty())add("UNSCHEDULED_PURCHASE")
        for(row in rows)if(row.outstanding.hasUnpaidObligation&&(row.cashRequiredMinor==null||
            row.cashIssue in setOf("FEE_PENDING","STALE_PLAN","PREVIOUS_ESTIMATE","PRINCIPAL_SPLIT_PENDING")))add(row.cashIssue?:"UNKNOWN_AMOUNT")
    }.distinct()
    val refunds=ledger.periodRefunds(finance,summary.rows).filter{it.month==month}
    val cash=ledger.periodCashRows(finance,summary.rows,refunds).associateBy{it.bill.id}
    val adjustments=finance.currentRequests().find{it.accountId==accountId&&it.originalPeriod==month.toString()}?.facts()?.adjustments.orEmpty()
    return PeriodComposition(accountId,month,account.currency,rows,(rows.sumOf{cash[it.bill.id]?.rollingMinor?:0L}+adjustments.sumOf{it.minor}).coerceAtLeast(0),unknown,evidence,refunds,adjustments)
}

@Serializable data class ReviewAmount(val minor:Long?,val currency:String,val issues:List<String> = emptyList(),val estimated:Boolean=false)
@Serializable data class ReviewChange(val before:ReviewAmount,val after:ReviewAmount)
@Serializable data class BankReviewChange(val name:String,val date:String,val change:ReviewChange)
@Serializable data class StatementPeriodImpact(val month:@Serializable(with=BillingMonthSerializer::class) YearMonth,val current:ReviewChange,val following:ReviewChange,val banks:List<BankReviewChange>,
    @kotlinx.serialization.Transient val dates:List<Pair<String?,String?>> = emptyList())

internal fun periodImpact(before:FinancialReviewState,after:FinancialReviewState,accountId:String,month:YearMonth,asOf:LocalDate,beforeBatches:List<StatementBatchEntity> = emptyList(),afterBatches:List<StatementBatchEntity> = beforeBatches,sourceBank:String?=null):StatementPeriodImpact {
    val account=before.ledger.accounts.single{it.id==accountId}
    val debt=AccountType.valueOf(account.type).debt
    fun FinancialReviewState.schedule(group:PeriodComposition):List<Pair<String?,String>> {
        val receipt=finance.currentRequests().find{it.accountId==group.accountId&&it.originalPeriod==group.month.toString()}
        val request=receipt?.let{ledger.requestFunding(finance,group.bills,it)}
        return group.bills.filterNot{it.bill.id in request?.covered.orEmpty()}.map{it.cashAccountId to it.bill.date}+
            listOfNotNull(request?.request?.let{it.paymentAccountId to it.paymentDate})
    }
    fun FinancialReviewState.period(m:YearMonth,batches:List<StatementBatchEntity>):List<PeriodComposition> = if(debt)listOf(periodComposition(accountId,m,asOf,batches))
        else ledger.accounts.filter{AccountType.valueOf(it.type).debt}.map{periodComposition(it.id,m,asOf,batches)}.filter{p->schedule(p).any{it.first==accountId}}
    fun FinancialReviewState.amount(groups:List<PeriodComposition>):ReviewAmount {
        if(!debt && groups.isEmpty())return ReviewAmount(null,account.currency,listOf("NO_DEBT_PERIOD"))
        if(groups.any{it.currency!=account.currency})return ReviewAmount(null,account.currency,listOf("UNKNOWN_CONVERSION"))
        var total=0L
        var estimated=false
        for(group in groups){
            val receipt=finance.currentRequests().find{it.accountId==group.accountId&&it.originalPeriod==group.month.toString()}
            val funding=receipt?.let{ledger.requestFunding(finance,group.bills,it)}
            val rows=group.bills.filter{debt||(if(it.bill.id in funding?.covered.orEmpty())receipt?.paymentAccountId else it.cashAccountId)==accountId}
            total+=rows.sumOf{it.grossMinor()?:0L}+group.refunds.filter{debt||it.payer==accountId}.sumOf{it.minor}
            if(debt||receipt?.paymentAccountId==accountId)total+=group.adjustments.sumOf{it.minor}
            estimated=estimated||rows.any{!it.bill.confirmed&&it.outstanding.hasUnpaidObligation}
        }
        return ReviewAmount(total,account.currency,groups.flatMap{it.unknown}.distinct(),estimated)
    }
    val left=before.period(month,beforeBatches)
    val right=after.period(month,afterBatches)
    val next=month.plusMonths(1)
    val nextLeft=before.period(next,beforeBatches)
    val nextRight=after.period(next,afterBatches)
    val currentDates=left.flatMap{before.schedule(it)}+right.flatMap{after.schedule(it)}
    val nextDates=nextLeft.flatMap{before.schedule(it)}+nextRight.flatMap{after.schedule(it)}
    val payers=if(!debt)setOf(accountId)else (currentDates+nextDates).mapNotNull{it.first}.toSet()+setOfNotNull(sourceBank)
    fun bank(state:FinancialReviewState,id:String,day:LocalDate,issues:List<String>):ReviewAmount {
        val payer=state.ledger.accounts.find{it.id==id}?:return ReviewAmount(null,(after.ledger.accounts+before.ledger.accounts).first{it.id==id}.currency,listOf("PAYMENT_ACCOUNT_ABSENT"))
        val stale=state.finance.plans.filter{it.active&&predictionEvidenceIssue(state.ledger,state.finance,it,true)!=null}.map{it.id}.toSet()
        val timeline=state.ledger.cashTimeline(state.finance,asOf,day,stale)
        val step=timeline.steps.lastOrNull{it.item.accountId==id}
        val balance=if(step!=null)step.baselineAfterMinor else state.ledger.cashBalanceAt(payer,asOf.toString())
        return ReviewAmount(balance,payer.currency,issues+listOfNotNull(if(balance==null)"UNKNOWN_AMOUNT" else null),step?.baselineEstimated==true)
    }
    val banks=payers.sorted().map{id->
        val debitRows=currentDates.filter{it.first==id}.ifEmpty{nextDates.filter{it.first==id}}
        val date=maxOf(asOf,LocalDate.parse(debitRows.maxOfOrNull{it.second}?:asOf.toString()))
        BankReviewChange((after.ledger.accounts.find{it.id==id}?:before.ledger.accounts.first{it.id==id}).name,date.toString(),ReviewChange(
            bank(before,id,date,left.flatMap{it.unknown}.distinct()),bank(after,id,date,right.flatMap{it.unknown}.distinct())))
    }
    // Display metadata only. Persisted command evidence and its digest retain the original schema.
    val headers=afterBatches.filter{it.accountId==accountId}.map{FileProtocols.statement(it.originalJson)}.filter{it.statement_info?.scope=="whole_period"}
        .map{it.closingMonth(after.ledger.cardRules) to requireNotNull(it.statement_info)}
    fun dates(period:YearMonth,schedule:List<Pair<String?,String>>):Pair<String?,String?>{
        val info=headers.filter{it.first==period.toString()}.map{it.second}
        val closing=info.mapNotNull{it.closing_date}.distinct().singleOrNull()
        val payments=info.mapNotNull{it.payment_date}.ifEmpty{schedule.map{it.second}}
        return closing to payments.distinct().singleOrNull()
    }
    return StatementPeriodImpact(month,ReviewChange(before.amount(left),after.amount(right)),ReviewChange(before.amount(nextLeft),after.amount(nextRight)),banks,
        listOf(dates(month,currentDates),dates(next,nextDates)))
}

internal object BillingMonthSerializer:kotlinx.serialization.KSerializer<YearMonth> {
    override val descriptor=kotlinx.serialization.descriptors.PrimitiveSerialDescriptor("BillingMonth",kotlinx.serialization.descriptors.PrimitiveKind.STRING)
    override fun serialize(encoder:kotlinx.serialization.encoding.Encoder,value:YearMonth)=encoder.encodeString(value.toString())
    override fun deserialize(decoder:kotlinx.serialization.encoding.Decoder):YearMonth=YearMonth.parse(decoder.decodeString())
}

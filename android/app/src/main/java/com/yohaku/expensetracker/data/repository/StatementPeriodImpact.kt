package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.finance.FinancialRuleVersion
import com.yohaku.expensetracker.domain.model.AccountType
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.model.Currency
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.YearMonth

/** A component cites an immutable index in the original file. A revised bill needs review again. */
@Serializable data class StatementComponentLink(val billId:String,val revision:Int,val suppliedAmount:FileMoney?=null)
fun StatementBatchEntity.componentLinks():Map<String,StatementComponentLink> =
    componentLinksJson?.let{FileProtocols.json.decodeFromString(it)}?:emptyMap()

data class PeriodComponentEvidence(val batchId:String,val index:Int,val rowId:String?,val billId:String?,val active:Boolean,val statementMonth:YearMonth,val originalPeriod:String?,
    val kind:String,val amount:FileMoney?,val locations:List<StatementLocation>,val sourceRef:String?)
data class PeriodComposition(val accountId:String,val month:YearMonth,val currency:String,
    val bills:List<FinancialStatementRow>,val knownMinor:Long,val unknown:List<String>,val evidence:List<PeriodComponentEvidence>)

internal fun BookSnapshot.originalMonth(finance:FinancialGraph,plan:FinancialPlanEntity,bill:FinancialBillEntity):YearMonth? {
    // The rule and predicted date on the bill identify its original cycle even after a debit-date confirmation.
    val event=visibleById[plan.sourceEventId]
    if(plan.origin=="CARD_ENTRY" && event?.cardBillingMonth!=null && event.cardPaymentChoice !in setOf("BONUS","DEFERRED"))
        return YearMonth.parse(event.cardBillingMonth).plusMonths(bill.number-1L)
    val rule=finance.rules.firstOrNull{it.id==bill.ruleVersionId}
    val offset=rule?.let{Json.decodeFromString<FinancialRuleVersion>(it.json).billing?.paymentMonthOffset}?:return null
    return YearMonth.parse((bill.predictedDate?:bill.date).take(7)).minusMonths(offset.toLong())
}

internal fun BookSnapshot.componentTargets(finance:FinancialGraph,file:StatementFile,c:StatementComponent):List<FinancialBillEntity> {
    val plans=finance.plans.filter{it.active&&it.accountId==file.account_id&&it.currency==file.account_currency}.associateBy{it.id}
    return finance.bills.filter{bill->
        val plan=plans[bill.planId]?:return@filter false
        val month=originalMonth(finance,plan,bill)
        bill.active && (c.payment?.installment_number==null||c.payment.installment_number==bill.number) &&
            (c.kind!="installment"||plan.mode=="INSTALLMENT") &&
            (c.kind!="revolving"||plan.mode in setOf("REVOLVING","CREDIT_LINE")) &&
            (file.statement_info?.original_period==null||month==null||file.statement_info.original_period==month.toString())
    }.sortedWith(compareBy<FinancialBillEntity>{it.date}.thenBy{it.number}.thenBy{it.id})
}

internal fun FinancialReviewState.periodComposition(accountId:String,month:YearMonth,asOf:LocalDate,batches:List<StatementBatchEntity> = emptyList()):PeriodComposition {
    val account=ledger.accounts.single{it.id==accountId}
    val stale=finance.plans.filter{it.active&&it.accountId==accountId&&predictionEvidenceIssue(ledger,finance,it,true)!=null}.map{it.id}.toSet()
    val summary=ledger.financialAccountSummary(finance,accountId,asOf.toString(),stale)
    val incomplete=mutableListOf<String>()
    val allEvidence=batches.filter{it.bookId==ledger.book.id&&it.accountId==accountId}.flatMap{batch->
        val file=FileProtocols.statement(batch.originalJson)
        val statementMonth=YearMonth.parse(file.statement_info?.original_period?:file.statement_info?.closing_date?.take(7)?:file.to.take(7))
        if(statementMonth==month){
            if(!file.complete||file.issues.isNotEmpty())incomplete+="STATEMENT_PARTIAL"
            if(file.statement_info?.components_complete==false)incomplete+="STATEMENT_COMPONENT_PENDING"
            if(file.statement_info?.status=="provisional")incomplete+="STATEMENT_PROVISIONAL"
        }
        val links=batch.componentLinks()
        file.componentEvidence().mapIndexed{index,c->
            val link=links[index.toString()]
            val bill=summary.rows.find{it.bill.id==link?.billId}?.bill
            val source=file.rows.find{it.row_id==c.row_id}
            PeriodComponentEvidence(batch.id,index,c.row_id,link?.billId,bill!=null&&bill.revision==link?.revision,statementMonth,c.original_period,c.kind,
                c.amount?:link?.suppliedAmount,c.locations.orEmpty().ifEmpty{source?.locations.orEmpty()},c.source_ref?:source?.source_ref)
        }
    }
    val evidence=allEvidence.filter{it.statementMonth==month}
    val cited=allEvidence.filter{it.active}.groupBy{it.billId}.mapValues{(_,facts)->facts.map{it.statementMonth}.distinct().singleOrNull()}
    val groups=summary.rows.groupBy{ledger.originalMonth(finance,it.plan,it.bill)?:cited[it.bill.id]}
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
    return PeriodComposition(accountId,month,account.currency,rows,rows.sumOf{it.cashRequiredMinor?:0L},unknown,evidence)
}

@Serializable data class ReviewAmount(val minor:Long?,val currency:String,val issues:List<String> = emptyList(),val estimated:Boolean=false)
@Serializable data class ReviewChange(val before:ReviewAmount,val after:ReviewAmount)
@Serializable data class BankReviewChange(val name:String,val date:String,val change:ReviewChange)
@Serializable data class StatementPeriodImpact(val month:@Serializable(with=BillingMonthSerializer::class) YearMonth,val current:ReviewChange,val following:ReviewChange,val banks:List<BankReviewChange>)

internal fun periodImpact(before:FinancialReviewState,after:FinancialReviewState,accountId:String,month:YearMonth,asOf:LocalDate,beforeBatches:List<StatementBatchEntity> = emptyList(),afterBatches:List<StatementBatchEntity> = beforeBatches,sourceBank:String?=null):StatementPeriodImpact {
    val account=before.ledger.accounts.single{it.id==accountId}
    val debt=AccountType.valueOf(account.type).debt
    fun FinancialReviewState.period(m:YearMonth,batches:List<StatementBatchEntity>):List<PeriodComposition> = if(debt)listOf(periodComposition(accountId,m,asOf,batches))
        else ledger.accounts.filter{AccountType.valueOf(it.type).debt}.map{periodComposition(it.id,m,asOf,batches)}.filter{p->p.bills.any{it.cashAccountId==accountId}}
    fun amount(groups:List<PeriodComposition>):ReviewAmount {
        if(!debt && groups.isEmpty())return ReviewAmount(null,account.currency,listOf("NO_DEBT_PERIOD"))
        if(groups.any{it.currency!=account.currency})return ReviewAmount(null,account.currency,listOf("UNKNOWN_CONVERSION"))
        val rows=groups.flatMap{it.bills}.filter{debt||it.cashAccountId==accountId}
        return ReviewAmount(rows.sumOf{it.cashRequiredMinor?:0L},account.currency,groups.flatMap{it.unknown}.distinct(),rows.any{!it.bill.confirmed&&it.outstanding.hasUnpaidObligation})
    }
    val left=before.period(month,beforeBatches)
    val right=after.period(month,afterBatches)
    val next=month.plusMonths(1)
    val nextLeft=before.period(next,beforeBatches)
    val nextRight=after.period(next,afterBatches)
    val currentRows=(left+right).flatMap{it.bills}
    val payers=if(!debt)setOf(accountId)else (currentRows+(nextLeft+nextRight).flatMap{it.bills}).mapNotNull{it.cashAccountId}.toSet()+setOfNotNull(sourceBank)
    fun bank(state:FinancialReviewState,id:String,day:LocalDate,issues:List<String>):ReviewAmount {
        val payer=state.ledger.accounts.find{it.id==id}?:return ReviewAmount(null,(after.ledger.accounts+before.ledger.accounts).first{it.id==id}.currency,listOf("PAYMENT_ACCOUNT_ABSENT"))
        val stale=state.finance.plans.filter{it.active&&predictionEvidenceIssue(state.ledger,state.finance,it,true)!=null}.map{it.id}.toSet()
        val timeline=state.ledger.cashTimeline(state.finance,asOf,day,stale)
        val step=timeline.steps.lastOrNull{it.item.accountId==id}
        val balance=if(step!=null)step.baselineAfterMinor else state.ledger.cashBalanceAt(payer,asOf.toString())
        return ReviewAmount(balance,payer.currency,issues+listOfNotNull(if(balance==null)"UNKNOWN_AMOUNT" else null),step?.baselineEstimated==true)
    }
    val banks=payers.sorted().map{id->
        val debitRows=currentRows.filter{it.cashAccountId==id}.ifEmpty{(nextLeft+nextRight).flatMap{it.bills}.filter{it.cashAccountId==id}}
        val date=maxOf(asOf,LocalDate.parse(debitRows.maxOfOrNull{it.bill.date}?:asOf.toString()))
        BankReviewChange((after.ledger.accounts.find{it.id==id}?:before.ledger.accounts.first{it.id==id}).name,date.toString(),ReviewChange(
            bank(before,id,date,left.flatMap{it.unknown}.distinct()),bank(after,id,date,right.flatMap{it.unknown}.distinct())))
    }
    return StatementPeriodImpact(month,ReviewChange(amount(left),amount(right)),ReviewChange(amount(nextLeft),amount(nextRight)),banks)
}

internal object BillingMonthSerializer:kotlinx.serialization.KSerializer<YearMonth> {
    override val descriptor=kotlinx.serialization.descriptors.PrimitiveSerialDescriptor("BillingMonth",kotlinx.serialization.descriptors.PrimitiveKind.STRING)
    override fun serialize(encoder:kotlinx.serialization.encoding.Encoder,value:YearMonth)=encoder.encodeString(value.toString())
    override fun deserialize(decoder:kotlinx.serialization.encoding.Decoder):YearMonth=YearMonth.parse(decoder.decodeString())
}

package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.reconcile.*
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** A reflected payment records the debt-side allocation and amount seen by the platform. */
@Serializable data class ReflectedPayment(val eventId:String,val billId:String,val minor:Long)
@Serializable data class PeriodAdjustment(val index:Int,val key:String,val minor:Long,val sourceRow:String?)
@Serializable data class RequestFacts(val billIds:List<String>,val reflected:List<ReflectedPayment>,
    val sourceRows:List<String>,val verifiedRevisions:Map<String,Int>,val reflectedKnown:Boolean=false,
    val adjustments:List<PeriodAdjustment> = emptyList(),val detailsVerified:Boolean=false,
    val observedPayments:List<ReflectedPayment> = reflected)
@Serializable data class FinancialRequestInput(
    val requestId:String,val accountId:String,val originalPeriod:String,val currency:String,val expectedVersion:Int,
    val paymentDate:String,val paymentAccountId:String?,val dateSource:String,val amountMinor:Long?,
    val status:String,val basis:String,val asOf:String?,val coverage:String,val billIds:List<String>,
    val reflected:List<ReflectedPayment> = emptyList(),val sourceBatchId:String?=null,val confirmBillIds:List<String> = emptyList(),
    val reflectedKnown:Boolean=false,val adjustmentIndices:List<Int> = emptyList()
)

internal fun requestId(book:String,account:String,month:String,currency:String)=
    UUID.nameUUIDFromBytes("period/$book/$account/$month/$currency".toByteArray(Charsets.UTF_8)).toString()
internal fun FinancialRequestEntity.facts():RequestFacts=FileProtocols.json.decodeFromString(factsJson)
internal fun FinancialGraph.currentRequests()=requests.groupBy{it.requestId}.values.map{list->list.maxBy{it.version}}
/** A source header can state the gross amount while bill details still await reconciliation. */
internal data class StatementSourceTotal(val money:Money,val status:String?,val closing:String?=null,val month:String?=null)
internal fun FinancialGraph.statementTotalsByDebitDate():Map<Pair<String,String>,StatementSourceTotal> =
    statementBatches.mapNotNull{batch->
        val file=FileProtocols.statement(batch.originalJson)
        val info=file.statement_info?:return@mapNotNull null
        val total=info.total?:return@mapNotNull null
        val date=info.payment_date?:return@mapNotNull null
        if(info.scope=="whole_period")(batch.accountId to date) to StatementSourceTotal(Money.parse(total.amount,Currency.valueOf(total.currency)),info.status,info.closing_date,file.closingMonth(billingRules)) else null
    }.groupBy({it.first},{it.second}).mapNotNull{(key,values)->
        val money=values.map{it.money}.distinct().singleOrNull() ?: return@mapNotNull null
        val status=listOf("confirmed","provisional").firstOrNull{status->values.any{it.status==status}}
        val confirmed=values.filter{it.status==status}
        key to StatementSourceTotal(money,status,confirmed.map{it.closing}.distinct().singleOrNull(),confirmed.map{it.month}.distinct().singleOrNull())
    }.toMap()

internal fun BookSnapshot.recordedPeriodPayments(accountId:String,bills:Set<String>,requestId:String?,date:String?,payer:String?):List<EventEntity> {
    val allocated=repaymentAllocations.filter{it.billId in bills}.map{it.eventId}.toSet()
    return repayments.filter{p->p.debtAccountId==accountId && (p.eventId in allocated ||
        requestId!=null && p.requestId==requestId ||
        date!=null && p.periodPaymentDate==date && visibleById[p.eventId]?.accountId==payer)}
        .mapNotNull{visibleById[it.eventId]}
}

internal fun PeriodComposition.periodLocalTotal(adjustmentMinor:Long)=bills.map{it.grossMinor()}.knownTotal()
    ?.takeUnless{bills.isEmpty()&&unknown.any{it in setOf("BILLING_MONTH_REQUIRED","UNSCHEDULED_PURCHASE")}}
    ?.let{Math.addExact(Math.addExact(it,adjustmentMinor),refunds.sumOf{r->r.minor})}

internal fun FinancialStatementRow.grossMinor():Long? = if(!comparableAmount)null else
    Math.addExact(grossEstimateDifference,Math.addExact(outstanding.totalMinor,Math.addExact(outstanding.paidPrincipalMinor,outstanding.paidFeeMinor)))

internal fun BookSnapshot.allocatedPayments(ids:Set<String>):List<ReflectedPayment>? {
    val allocations=repaymentAllocations.filter{it.billId in ids&&it.eventId in visibleById}
    val known=repayments.filter{it.clearingApplied}.map{it.eventId}.toSet()
    val credits=pendingCredits()
    return allocations.filter{it.eventId in known||credits[it.id]!=null}.groupBy{it.eventId to requireNotNull(it.billId)}.map{(pair,parts)->
        ReflectedPayment(pair.first,pair.second,parts.sumOf{if(it.eventId in known)requireNotNull(it.componentTotal()) else requireNotNull(credits[it.id])})
    }.sortedWith(compareBy({it.eventId},{it.billId}))
}

internal fun remainingRequest(amount:Long,paid:List<ReflectedPayment>?,reflected:List<ReflectedPayment>):Long? {
    if(paid==null||!paid.containsAll(reflected))return null
    return Math.subtractExact(amount,paid.filterNot{it in reflected}.sumOf{it.minor}).coerceAtLeast(0)
}

data class RequestFunding(val request:FinancialRequestEntity,val covered:Set<String>,val minor:Long?,
    val platform:Boolean,val estimated:Boolean,val pendingDetails:Boolean)
internal fun BookSnapshot.requestFunding(f:FinancialGraph,rows:List<FinancialStatementRow>,r:FinancialRequestEntity,facts:RequestFacts=r.facts()):RequestFunding? {
    if(r.coverage=="unknown")return null
    val selected=rows.filter{row->
        val month=originalMonth(f,row.plan,row.bill)?.toString()
        row.plan.accountId==r.accountId && row.plan.currency==r.currency &&
            (month==r.originalPeriod || month==null&&row.bill.id in facts.billIds) &&
            (r.coverage=="period"||row.bill.id in facts.billIds)
    }
    val ids=selected.map{it.bill.id}.toSet()
    val platform=r.status=="confirmed" && r.amountMinor!=null && r.basis!="unknown" && r.asOf!=null && (r.basis=="gross"||facts.reflectedKnown)
    val paid=if(platform)allocatedPayments(ids)else null
    // A newly recorded, backdated payment may already be included in the platform remainder.
    val unknownCutoff=platform&&r.basis=="remaining"&&paid.orEmpty().any{p->
        p !in facts.observedPayments&&visibleById.getValue(p.eventId).date<=OffsetDateTime.parse(r.asOf).toLocalDate().toString()
    }
    val periodPayments=repayments.filter{p->p.periodPaymentDate==r.paymentDate && p.debtAccountId==r.accountId &&
        visibleById[p.eventId]?.accountId==r.paymentAccountId && (p.requestId==r.requestId || p.requestId==null&&r.coverage=="period")}
    val uncertainPeriod=platform && r.basis=="remaining" && periodPayments.any{p->
        visibleById.getValue(p.eventId).date<=OffsetDateTime.parse(r.asOf).toLocalDate().toString()
    }
    // An older platform total may still include the original installment charges. Reconcile
    // only a fully explained change; keep unrelated differences in the platform total.
    val platformDue=if(platform && !unknownCutoff && !uncertainPeriod) {
        val due=remainingRequest(requireNotNull(r.amountMinor),paid,facts.reflected)
        val finalRows=appliedRepaymentAllocations().filter{it.finalBillFeeMinor!=null && it.billId in ids &&
            facts.reflected.none{p->p.eventId==it.eventId && p.billId==it.billId}}
        if(finalRows.isEmpty() || due==null)due else {
            val delta=finalRows.sumOf{a->
                val bill=selected.first{it.bill.id==a.billId}.bill
                val prior=billOutstanding(bill,a.eventId)
                requireNotNull(a.finalBillFeeMinor)-prior.paidFeeMinor-(prior.feeMinor?:0L)
            }
            val local=selected.map{it.rollingMinor}.knownTotal()?.let{it+facts.adjustments.sumOf{a->a.minor}}
            val original=r.amountMinor-(paid.orEmpty()-facts.reflected.toSet()).sumOf{it.minor}
            if(local!=null && original+delta==local)local.coerceAtLeast(0) else due
        }
    }else null
    val gross=if(platform)platformDue
        else if(selected.isEmpty()&&!facts.detailsVerified&&facts.adjustments.isEmpty())null
        else selected.map{it.rollingMinor}.knownTotal()?.let{Math.addExact(it,facts.adjustments.sumOf{a->a.minor}).coerceAtLeast(0)}
    val amount=gross?.let{(it-periodPayments.sumOf{p->requireNotNull(p.periodCreditMinor)}).coerceAtLeast(0)}
    val pending=!facts.detailsVerified||selected.any{it.cashIssue=="PENDING_CLEARING_AMOUNT"}||selected.any{facts.verifiedRevisions[it.bill.id]!=it.bill.revision}
    return RequestFunding(r,ids,amount,platform,!platform&&selected.any{!it.bill.confirmed}&&pending,pending)
}

internal fun BookSnapshot.periodFunding(f:FinancialGraph,rows:List<FinancialStatementRow>,today:LocalDate,accountId:String?=null):List<RequestFunding> {
    val receipts=f.currentRequests().filter{accountId==null||it.accountId==accountId}
    val evidence by lazy { reviewStatements(f.statementBatches.sortedBy{it.createdAt},f.statementDecisions) }
    return receipts.mapNotNull{r->
        if(r.sourceBatchId==null)requestFunding(f,rows,r)
        else requestDetail(f,r.input(),today,evidence,r).funding
    }
}

internal data class RequestDetail(val composition:PeriodComposition,val localMinor:Long?,val comparableMinor:Long?,
    val totalsMatch:Boolean,val detailsVerified:Boolean,val verifiedBills:Set<String>,val pendingRows:List<String>,
    val source:StatementReviewProjection?,val rowBills:Map<String,String>,val adjustments:List<PeriodAdjustment>,val adjustmentOptions:List<PeriodAdjustment>,val funding:RequestFunding?,val outsideMinor:Long?)

internal fun BookSnapshot.requestDetail(f:FinancialGraph,input:FinancialRequestInput,today:LocalDate,
    projections:List<StatementReviewProjection>,saved:FinancialRequestEntity?=null):RequestDetail {
    val p=projections.find{it.batch.id==input.sourceBatchId}
    val composition=periodComposition(f,input.accountId,YearMonth.parse(input.originalPeriod),today,projections.map{it.batch},input.sourceBatchId?.let{mapOf(it to YearMonth.parse(input.originalPeriod))}.orEmpty())
    val rows=composition.bills
    val posts=reconciliationPostings().associateBy{it.postingId}
    val rowBills=mutableMapOf<String,String>()
    val verified=mutableSetOf<String>()
    val pending=mutableListOf<String>()
    val parts=p?.file?.componentEvidence().orEmpty()
    val componentEvidence=composition.evidence.filter{it.batchId==p?.batch?.id}
    val active=componentEvidence.filter{it.active&&it.amount!=null}
    val adjustments=mutableListOf<PeriodAdjustment>()
    val options=mutableListOf<PeriodAdjustment>()
    val matched=mutableSetOf<String>()
    if(p!=null) {
        val file=p.file
        for(row in p.rows) {
            val linked=p.result.exact.find{it.rowId==row.row_id}?.postingId?:
                p.decisions.find{it.saved.rowId==row.row_id&&it.active}?.saved?.postingId
            val post=posts[linked]
            val equal=post!=null&&row.date==file.postingDate(post)&&file.consistent(row,post)&&post.amount.compareTo(row.settlement.amount.toBigDecimal())==0
            val linkedParts=parts.indices.filter{parts[it].row_id==row.row_id && (parts[it].needsPeriodLink() || active.any{a->a.index==it && a.kind=="purchase" && rows.any{r->r.bill.id==a.billId && r.plan.origin=="OPENING"}})}
            // A purchase recorded in another period is not part of this one's composition.
            val elsewhere=post?.takeIf{it.credit&&!file.periodComponent(row)}?.let{visibleById[it.eventId]}?.takeIf{it.accountId==file.account_id&&it.movableCardPurchase()}
                ?.let{recordedMonth(f,it)?.toString()}?.let{it!=input.originalPeriod}==true
            if(row.row_id in p.openingRows)matched+=row.row_id
            else if(elsewhere)pending+=row.row_id
            else if(equal) {
                matched+=row.row_id
                val candidate=rows.singleOrNull{it.plan.sourceEventId==post.eventId&&it.plan.mode=="SINGLE"}
                if(candidate!=null) {
                    rowBills[row.row_id]=candidate.bill.id
                    val bill=candidate.bill
                    val fees=row.fees?.takeIf{it.currency==input.currency}?.let{Money.parse(it.amount,Currency.valueOf(it.currency)).minor}
                    if(bill.principalMinor!=null&&bill.feeMinor!=null&&!candidate.outstanding.feeUnknown&&
                        candidate.grossMinor()==Money.parse(row.settlement.amount,Currency.valueOf(row.settlement.currency)).minor&&
                        (fees==bill.feeMinor || bill.confirmed||bill.feeMinor==0L&&post.paymentMethod=="single"&&(row.payment?.method=="single"||file.rowComponents(row).any{it.payment?.method=="single"})))verified+=bill.id
                }
            }else if(linkedParts.isNotEmpty()&&linkedParts.all{i->active.any{it.index==i}})matched+=row.row_id
            else pending+=row.row_id
        }
        for((billId,facts) in active.groupBy{it.billId}) {
            val b=rows.find{it.bill.id==billId}?.bill?:continue
            val opening=facts.singleOrNull{it.kind=="purchase" && rows.any{row->row.bill.id==billId && row.plan.origin=="OPENING"}}
            if(opening!=null && opening.amount?.let{Money.parse(it.amount,Currency.valueOf(it.currency)).minor}==b.principalMinor && b.feeMinor==0L){
                verified+=b.id
                opening.rowId?.let{rowBills[it]=b.id}
            }
            val amountFacts=facts.filter{it.kind in setOf("installment","revolving","carryover")}
            val fees=facts.filter{it.kind in setOf("interest","fee")}
            fun minor(fact:PeriodComponentEvidence)=requireNotNull(fact.amount).let{Money.parse(it.amount,Currency.valueOf(it.currency)).minor}
            val part=amountFacts.singleOrNull()?:continue
            val component=parts[part.index]
            val sourceRow=file.rows.find{it.row_id==component.row_id}
            val periodNumber=component.payment?.installment_number?:sourceRow?.payment?.installment_number
            val feeEvidence=if(fees.isNotEmpty())fees.sumOf(::minor)else sourceRow?.fees?.takeIf{it.currency==input.currency}
                ?.let{Money.parse(it.amount,Currency.valueOf(it.currency)).minor}
            if((periodNumber==b.number||part.kind=="revolving")&&(minor(part)==b.totalMinor||minor(part)==b.principalMinor)&&
                b.principalMinor!=null&&b.feeMinor!=null&&(feeEvidence==b.feeMinor||b.confirmed&&feeEvidence==null))verified+=b.id
        }
        // Source-only credits and other evidenced adjustments can be attested as separate
        // from bill principal/fees. A matched posting or a bill component already explains
        // the same row. A repeated external reference is one adjustment within this revision.
        for((index,c) in p.components){
            if(c.kind !in setOf("credit","other")||c.amount==null||c.row_id in matched||
                file.componentMonth(c,cardRules)?.let{it!=input.originalPeriod}==true||componentEvidence.any{it.index==index&&it.billId!=null})continue
            val row=file.rows.find{it.row_id==c.row_id}
            if(c.row_id!=null&&(p.result.exact.any{it.rowId==c.row_id}||p.decisions.any{it.saved.rowId==c.row_id}||
                    p.result.differences.any{it.rowId==c.row_id}))continue
            val sign=when{c.kind=="credit"||row?.direction=="in"->-1;row?.direction=="out"->1;else->continue}
            val key=c.source_ref?:row?.source_ref?:row?.row_id?:c.locations?.takeIf{it.isNotEmpty()}?.joinToString{it.file_id+"/"+it.page+"/"+it.line}?:continue
            val adjustment=PeriodAdjustment(index,key,sign*Money.parse(c.amount.amount,Currency.valueOf(c.amount.currency)).minor,c.row_id)
            options+=adjustment
            if(index in input.adjustmentIndices)adjustments+=adjustment
        }
        val resolved=adjustments.map{it.key}.toSet()
        val resolvedIndices=options.filter{it.key in resolved}.map{it.index}.toSet()
        matched+=options.filter{it.key in resolved}.mapNotNull{it.sourceRow}
        pending.removeAll(matched)
        for((index,c) in p.components) {
            if(index in resolvedIndices || c.row_id in pending)continue
            if(c.needsPeriodLink()&&active.none{it.index==index}||
                !c.needsPeriodLink()&&(c.row_id==null||c.row_id !in matched))pending+="component:$index"
        }
        pending+=p.result.ledgerOnly
    }
    val complete=p!=null&&p.file.complete&&p.file.issues.isEmpty()&&p.file.statement_info?.components_complete==true
    val details=complete&&p.file.statement_info.status!="provisional"&&pending.isEmpty()&&composition.unknown.none{it !in setOf("STATEMENT_PARTIAL","STATEMENT_COMPONENT_PENDING","STATEMENT_PROVISIONAL")}&&rows.all{it.bill.id in verified}&&
        (rows.isNotEmpty()||p.rows.isEmpty()&&p.components.isEmpty()||adjustments.isNotEmpty())
    val distinctAdjustments=adjustments.distinctBy{it.key}
    val adjustmentMinor=distinctAdjustments.sumOf{it.minor}
    val local=composition.periodLocalTotal(adjustmentMinor)
    val covered=rows.filter{input.coverage=="period"||it.bill.id in input.billIds}
    val coveredSum=covered.map{it.grossMinor()}.knownTotal()?.let{Math.addExact(Math.addExact(it,adjustmentMinor),composition.refunds.filter{r->input.coverage=="period"||r.billId in input.billIds}.sumOf{r->r.minor})}
    val incomparable=input.coverage=="unknown"||input.basis=="unknown"||input.coverage=="period"&&
        composition.unknown.any{it in setOf("UNSCHEDULED_PURCHASE","BILLING_MONTH_REQUIRED")}
    val comparable=coveredSum?.takeUnless{incomparable}?.let{
        if(input.basis=="remaining"&&(input.asOf==null||!input.reflectedKnown||allocatedPayments(covered.map{r->r.bill.id}.toSet())?.containsAll(input.reflected)!=true))null else (it-input.reflected.sumOf{pmt->pmt.minor}).coerceAtLeast(0)
    }
    val prior=saved?.facts()
    val checked=RequestFacts(if(input.coverage=="period")rows.map{it.bill.id} else input.billIds,input.reflected,
        p?.rows.orEmpty().map{it.row_id},rows.filter{it.bill.id in verified}.associate{it.bill.id to it.bill.revision},
        input.reflectedKnown,distinctAdjustments,details,prior?.observedPayments?:allocatedPayments(covered.map{it.bill.id}.toSet()).orEmpty())
    val r=saved?:input.toEntity(book.id,null,checked)
    val cash=periodCashRows(f,rows,composition.refunds)
    val funding=requestFunding(f,cash,r,checked)
    val outside=if(input.coverage=="unknown")null else cash.filter{it.bill.id !in funding?.covered.orEmpty()}.map{it.rollingMinor}.knownTotal()
    return RequestDetail(composition,local,comparable,comparable!=null&&comparable==input.amountMinor,details,
        verified,pending.distinct(),p,rowBills,distinctAdjustments,options,funding,outside)
}

internal fun FinancialRequestInput.toEntity(book:String,previous:String?,facts:RequestFacts):FinancialRequestEntity {
    val version=Math.addExact(expectedVersion,1)
    return FinancialRequestEntity(book,"$requestId/$version",requestId,version,previous,accountId,originalPeriod,currency,
        paymentDate,paymentAccountId,dateSource,amountMinor,status,basis,asOf,coverage,FileProtocols.json.encodeToString(facts),sourceBatchId)
}
internal fun FinancialRequestEntity.input():FinancialRequestInput {
    val facts=facts()
    return FinancialRequestInput(requestId,accountId,originalPeriod,currency,version,paymentDate,paymentAccountId,dateSource,
        amountMinor,status,basis,asOf,coverage,facts.billIds,facts.reflected,sourceBatchId,reflectedKnown=facts.reflectedKnown,adjustmentIndices=facts.adjustments.map{it.index})
}

internal data class RequestReview(val input:FinancialRequestInput,val before:StatementActionBasis,val detail:RequestDetail)
internal suspend fun LedgerRepository.previewRequest(bookId:String,input:FinancialRequestInput):RequestReview=db.withTransaction {
    val basis=statementBasis(bookId)
    val s=basis.state.ledger
    val f=basis.state.finance
    val a=s.accounts.single{it.id==input.accountId&&it.currency==input.currency&&it.active&&AccountType.valueOf(it.type).debt}
    require(YearMonth.parse(input.originalPeriod).toString()==input.originalPeriod)
    require(input.requestId==requestId(bookId,a.id,input.originalPeriod,a.currency))
    val prior=f.currentRequests().find{it.requestId==input.requestId}
    require(input.expectedVersion==(prior?.version?:0)){"本期扣款信息已更新 / 引落情報が更新されています"}
    LocalDate.parse(input.paymentDate)
    require(input.paymentAccountId==null||s.accounts.any{it.id==input.paymentAccountId&&it.active&&!AccountType.valueOf(it.type).debt})
    require(input.status in setOf("confirmed","provisional","unspecified")&&input.basis in setOf("gross","remaining","unknown"))
    require(input.coverage in setOf("period","selected","unknown")&&input.dateSource in setOf("platform","manual","schedule","weekend"))
    require(input.amountMinor==null||input.amountMinor>=0)
    val at=input.asOf?.let(OffsetDateTime::parse)
    val projections=s.reviewStatements(basis.batches,basis.decisions)
    val detail=s.requestDetail(f,input,basis.today,projections)
    val file=detail.source?.file
    if(input.sourceBatchId!=null){
        val info=requireNotNull(file?.statement_info)
        val original=file.closingMonth(s.cardRules)?:f.requests.firstOrNull{it.sourceBatchId==input.sourceBatchId}?.originalPeriod
        require(file.account_id==a.id&&info.scope=="whole_period"&&(original==null||original==input.originalPeriod))
        require(info.amount_basis==null||info.amount_basis=="unknown"||info.amount_basis==input.basis)
        require(info.amount_as_of==null||info.amount_as_of==input.asOf)
        require(input.status==(info.status?:"unspecified")&&input.amountMinor==info.total?.takeIf{it.currency==a.currency}?.let{Money.parse(it.amount,Currency.valueOf(a.currency)).minor})
        require(info.payment_date==null||input.dateSource=="manual"||input.paymentDate==info.payment_date&&input.dateSource=="platform")
    }
    require(input.dateSource!="platform"||file?.statement_info?.payment_date==input.paymentDate)
    require(input.adjustmentIndices.distinct()==input.adjustmentIndices&&input.adjustmentIndices.all{i->detail.adjustmentOptions.any{it.index==i}})
    require(input.adjustmentIndices.isEmpty()||input.coverage!="unknown")
    val chosenKeys=detail.adjustments.map{it.key}.toSet()
    require(detail.adjustmentOptions.filter{it.key in chosenKeys}.groupBy{it.key}.values.all{options->options.map{it.minor}.distinct().size==1}){
        "同一来源的调整金额不一致 / 同じ出典の調整額が一致しません"
    }
    val bills=detail.composition.bills.map{it.bill.id}.toSet()
    require(input.billIds.distinct().size==input.billIds.size&&(input.coverage!="selected"||bills.containsAll(input.billIds)))
    require(input.coverage!="selected"||input.billIds.isNotEmpty()){"请选择这个金额包含哪些账单 / この金額に含まれる請求を選択してください"}
    val covered=if(input.coverage=="period")bills else input.billIds.toSet()
    val elsewhere=f.currentRequests().filter{it.accountId==input.accountId&&it.requestId!=input.requestId}
    val currentRows=s.statementRows(f,f.plans.filter{it.accountId==a.id&&it.active},emptySet(),basis.today.toString())
    require(elsewhere.none{r->s.requestFunding(f,currentRows,r)?.covered.orEmpty().any{it in detail.funding?.covered.orEmpty()}}){
        "同一账单已算在其他期的扣款信息里，请核对包含的账单 / 同じ請求が他の回の引落情報に含まれています。含まれる請求を確認してください"
    }
    if(input.reflected.isNotEmpty()){
        require(at!=null){"请填写这个金额是什么时候的 / この金額の時点を入力してください"}
        require(input.basis=="remaining"&&input.reflectedKnown&&input.coverage!="unknown")
        val paid=s.allocatedPayments(covered)
        require(input.reflected.distinct()==input.reflected&&paid?.containsAll(input.reflected)==true)
        require(input.reflected.all{s.visibleById.getValue(it.eventId).date<=at.toLocalDate().toString()}){
            "选中的还款晚于这个金额的时间，不可能已经扣掉 / 選んだ返済はこの金額の時点より後のため、差し引き済みにはできません"
        }
    }
    require(input.confirmBillIds.isEmpty()||input.status!="provisional"){"暂定金额不能同时确认账单 / 暫定額では請求を同時に確定できません"}
    require(input.confirmBillIds.distinct()==input.confirmBillIds && input.confirmBillIds.all{id->
        id in covered&&id in detail.verifiedBills&&detail.composition.bills.any{it.bill.id==id&&!it.bill.confirmed}
    }){"只能确认逐行核实的账单 / 行ごとに照合した請求のみ確定できます"}
    RequestReview(input,basis,detail)
}

internal suspend fun LedgerRepository.commitRequest(review:RequestReview,localUndo:Boolean=true)=db.withTransaction {
    val v=review.input
    val bookId=review.before.state.ledger.book.id
    val fresh=previewRequest(bookId,v)
    require(fresh.before==review.before){"资料已变化，请重新预览 / 資料が変わりました。再確認してください"}
    suspend fun write(){
        for(id in v.confirmBillIds) {
            val original=review.detail.composition.bills.single{it.bill.id==id}.bill
            val current=db.financialDao().bill(bookId,id)
            val currentState=financialReviewState(bookId)
            val projections=currentState.ledger.reviewStatements(fresh.before.batches,fresh.before.decisions)
            val live=currentState.ledger.requestDetail(currentState.finance,v,fresh.before.today,projections)
            require(id in live.verifiedBills&&current==original){"期次已变化 / 請求回が変わりました"}
            val single=previewFinancialBillConfirmation(bookId,id,KnownBillInput(original.date,original.totalMinor,original.principalMinor,original.feeMinor,original.paymentAccountId))
            check(commitFinancialBillConfirmation(single))
        }
        if(v.sourceBatchId!=null&&v.confirmBillIds.isNotEmpty()) {
            val batch=requireNotNull(db.fileWorkflowDao().statement(bookId,v.sourceBatchId))
            val links=batch.componentLinks().mapValues{(_,link)->
                val old=review.detail.composition.bills.find{it.bill.id==link.billId}?.bill
                if(link.billId in v.confirmBillIds&&old?.revision==link.revision)link.copy(revision=link.revision+1)else link
            }
            db.fileWorkflowDao().updateComponentLinks(bookId,batch.id,batch.links().copy(components=links).stored())
        }
        val prior=review.before.state.finance.currentRequests().find{it.requestId==v.requestId}
        val verified=review.detail.composition.bills.filter{it.bill.id in review.detail.verifiedBills}.associate{
            it.bill.id to if(it.bill.id in v.confirmBillIds)it.bill.revision+1 else it.bill.revision
        }
        val facts=RequestFacts(if(v.coverage=="period")review.detail.composition.bills.map{it.bill.id} else v.billIds,
            v.reflected,review.detail.source?.rows.orEmpty().map{it.row_id},verified,v.reflectedKnown,review.detail.adjustments,review.detail.detailsVerified,
            review.before.state.ledger.allocatedPayments(review.detail.funding?.covered.orEmpty()).orEmpty())
        db.financialDao().insertRequest(v.toEntity(bookId,prior?.id,facts))
    }
    if(localUndo)withLocalReviewUndo(bookId,"request:"+v.requestId,v.sourceBatchId){write()}else write()
}

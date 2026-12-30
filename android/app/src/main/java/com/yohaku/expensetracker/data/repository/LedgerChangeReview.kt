package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString

/** The exact same prepared change drives both the impact preview and transaction. */
data class PreparedLedgerChange internal constructor(val before:EventEntity?,val event:EventEntity,
    val settlement:SettlementEntity,val postings:List<PostingEntity>,val transfer:TransferEntity?=null,val components:List<ExpenseComponentEntity> = emptyList(),val activityId:String?=null,val occurrenceId:String?=null,val reserveUses:List<ReserveUseEntity> = emptyList(),val treat:PreparedTreat?=null,val merchantId:String?=null,val media:PreparedMedia?=null,val contract:DebtContractEntity?=null,val repayment:FinancialRepaymentEntity?=null,val repaymentAllocations:List<FinancialRepaymentAllocationEntity> = emptyList(),val cardRuleChecked:Boolean=false,val eventPlace:EventPlaceEntity?=null,val merchantConflict:EntryMerchantConflict?=null,
    val merchantLocation:MerchantLocationEntity?=null,val skipsDefaults:Boolean=false,
    /** The other half of a movement recorded twice; it is trashed when this transfer is saved. */
    val replaced:EventEntity?=null,val refundChoice:RefundChoice?=null,val travelPayment:PaymentRequest?=null,val formerSplit:SharedPayment?=null,val sharing:SharedPayment?=null,val ownerParts:List<OwnerPart> = emptyList(),val redistributeTo:Long?=null)
data class LedgerChangeReview internal constructor(val snapshot:BookSnapshot,val change:PreparedLedgerChange,val impacts:List<EntryImpact>,val originalNetBefore:Long?,val originalNetAfter:Long?,internal val statementTrial:StatementActionReview?=null, val affectedDeclarations:List<StatementNoActivityEntity> = emptyList(),val afterRefunds:BookSnapshot?=null,val paymentReview:PaymentReview?=null,val travelImpacts:List<TravelImpact> = emptyList())

@kotlinx.serialization.Serializable
data class LedgerDetails(val settlement:SettlementEntity?=null,val transfer:TransferEntity?=null,val components:List<ExpenseComponentEntity> = emptyList(),val activityId:String?=null,val occurrenceId:String?=null,val reserveUses:List<ReserveUseEntity> = emptyList(),val treat:TreatEntity?=null,val allocations:List<TreatAllocationEntity> = emptyList(),val merchantId:String?=null,val attachmentIds:List<String> = emptyList(),val receiptRevision:Int?=null,val contract:DebtContractEntity?=null,val repayment:FinancialRepaymentEntity?=null,val repaymentAllocations:List<FinancialRepaymentAllocationEntity> = emptyList(),val postings:List<PostingEntity> = emptyList(),
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class) @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val previousShares:List<OwnerPart> = emptyList())

internal suspend fun LedgerRepository.writeChange(change:PreparedLedgerChange,clearDraft:Boolean=false,refreshFinance:Boolean=true,savedAt:Long=clock.millis()):String {
    // Re-resolve inside the commit transaction, including commits prepared by a prior preview.
    val prepared=change.event
    val merchant=if(prepared.kind in listOf("EXPENSE","INCOME"))resolveSavedMerchant(prepared.bookId,EntryKind.valueOf(prepared.kind),change.merchantId,prepared.merchant,dao.merchants(prepared.bookId))else null
    val e=prepared.copy(merchant=merchant?.name?:prepared.merchant)
    val merchantId=merchant?.id
    val beforeDetails=change.before?.let{LedgerDetails(dao.settlement(e.bookId,e.id),dao.transfer(e.bookId,e.id),dao.components(e.bookId,e.id),dao.eventActivity(e.bookId,e.id)?.activityId,dao.eventOccurrences(e.bookId,e.id).firstOrNull{it.status in listOf("PENDING","COMPLETED")}?.id,dao.reserveUses(e.bookId,e.id),dao.eventTreat(e.bookId,e.id),dao.eventTreat(e.bookId,e.id)?.let{t->dao.allocations(e.bookId,t.id)}.orEmpty(),dao.eventMerchant(e.bookId,e.id)?.merchantId,dao.attachments(e.bookId,e.id).map{a->a.fileId},dao.receipt(e.bookId,e.id)?.revision,contract=db.financialDao().fundingContract(e.bookId,e.id),repayment=db.financialDao().repayment(e.bookId,e.id),repaymentAllocations=db.financialDao().repaymentAllocations(e.bookId,e.id),postings=dao.eventPostings(e.bookId,e.id),previousShares=change.formerSplit?.let{db.moneyDao().parts(e.bookId,it.id)}.orEmpty())}
    val converting=if(change.convertsToTransfer())snapshot(requireNotNull(dao.book(e.bookId))).first()else null
    dao.putEvent(e)
    // A captured position belongs to the day it was recorded on, never to a corrected past date.
    if(change.before!=null&&(change.before.date!=e.date||e.kind!=EntryKind.EXPENSE.name))dao.clearEventPlace(e.bookId,e.id)
    if(merchantId==null)change.eventPlace?.let{dao.putEventPlace(it)}
    change.merchantLocation?.let{dao.putMerchantLocation(it)}
    if(e.kind in listOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name)||change.before?.kind in listOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name)) {
        dao.clearEventMerchant(e.bookId,e.id)
        merchantId?.let{dao.putEventMerchant(EventMerchantEntity(e.bookId,e.id,it))}
    }
    if(e.kind==EntryKind.EXPENSE.name||change.before?.kind==EntryKind.EXPENSE.name) {
        change.formerSplit?.let{db.moneyDao().remove(it)}
        if(change.before!=null)refreshSharing(e,change.activityId,change.treat!=null,change.redistributeTo)
        dao.clearReserveUses(e.bookId,e.id);dao.putReserveUses(change.reserveUses)
        dao.clearEventTreat(e.bookId,e.id)
        change.treat?.let{writeTreat(it)}
        change.sharing?.let{row->
            db.moneyDao().save(row)
            change.ownerParts.forEach{db.moneyDao().save(it)}
        }
    }
    change.media?.let{media->
        writeMedia(e.bookId,e.id,media)
        media.transferItems?.let{writeTransferItems(e,media,it)}
    }
    dao.putSettlement(change.settlement)
    dao.clearPostings(e.bookId,e.id)
    dao.putPostings(change.postings)
    change.transfer?.let{dao.putTransfer(it)}
    if(converting!=null) {
        moveStatementLinks(converting,change)
        change.replaced?.let{trashEntrySet(e.bookId,listOf(it))}
    }
    dao.clearComponents(e.bookId,e.id)
    dao.putComponents(change.components)
    dao.clearEventActivity(e.bookId,e.id)
    change.activityId?.let{dao.putEventActivity(EventActivityEntity(e.bookId,e.id,it))}
    if(e.kind==EntryKind.EXPENSE.name)synchronizeRefundMerchant(e)
    if(e.kind==EntryKind.EXPENSE.name)dao.refunds(e.bookId,e.id).filter{it.purgedAt==null}.forEach{refund->
        dao.clearEventActivity(e.bookId,refund.id)
        change.activityId?.let{dao.putEventActivity(EventActivityEntity(e.bookId,refund.id,it))}
    }
    change.occurrenceId?.let{id->val occurrence=dao.occurrence(e.bookId,id)!!;dao.putOccurrence(occurrence.copy(status="COMPLETED",eventId=e.id))}
    recheckOccurrences(e.bookId,e.id)
    change.contract?.let{db.financialDao().putContract(it)}
    change.repayment?.let{
        db.financialDao().putRepayment(it)
        db.financialDao().clearRepaymentAllocations(e.bookId,e.id)
        db.financialDao().insertRepaymentAllocations(change.repaymentAllocations)
    }
    if(e.kind=="REFUND"||e.kind=="EXPENSE"&&change.before!=null)reconcileEvents(e.bookId,setOf(e.id),change.refundChoice)
    if(change.before!=null||change.travelPayment!=null||e.kind=="REFUND")
        recheckPayment(e.bookId,change.settlement.originalEventId?:e.id,change.travelPayment,adjustTotal=change.redistributeTo==e.amountMinor)
    if(refreshFinance) {
        refreshCardPredictions(change)
        refreshFinancialPools(change)
    }
    dao.putRevision(RevisionEntity(e.bookId,id(),e.id,e.revision,savedAt,change.before?.let{json.encodeToString(it)},json.encodeToString(e),beforeDetails?.let{json.encodeToString(it)},json.encodeToString(LedgerDetails(change.settlement,change.transfer,change.components,change.activityId,change.occurrenceId,change.reserveUses,change.treat?.treat,change.treat?.allocations.orEmpty(),merchantId,dao.attachments(e.bookId,e.id).map{it.fileId},dao.receipt(e.bookId,e.id)?.revision,contract=change.contract,repayment=change.repayment,repaymentAllocations=change.repaymentAllocations,postings=change.postings)),skipsDefaults=change.skipsDefaults))
    if(refreshFinance)followListedPeriods(e.bookId,listOf(e))
    if(clearDraft)clearDraft(e.bookId)
    return e.id
}

internal fun BookSnapshot.reviewState()=copy(book=book.copy(theme="",language=""),draft=null,repeatInstallmentCards=emptySet())

suspend fun LedgerRepository.previewEntry(bookId:String,draft:EntryDraft):LedgerChangeReview {
    val review=prepareEntryReview(bookId,draft)
    val origin=draft.statementOrigin?:return review
    val file=com.yohaku.expensetracker.data.files.FileProtocols.statement(requireNotNull(db.fileWorkflowDao().statement(bookId,origin.batchId)).originalJson)
    val row=file.rows.single{it.row_id==origin.rowId}
    val seed=StatementSupplementSeed(bookId,origin.accountId,row,origin.kind,origin.occurredDate,origin.postedDate,origin.originalEventId,origin.batchId)
    if(origin.postingId==null)review.snapshot.requireStatementSupplementFacts(seed,draft)
    val action=StatementAction.Form(origin.rowId,review.change,seed,origin.postingId)
    val trial=previewStatementActions(bookId,origin.batchId,listOf(action))
    return review.copy(statementTrial=trial,affectedDeclarations=trial.affectedDeclarations)
}

private suspend fun LedgerRepository.prepareEntryReview(bookId:String,input:EntryDraft):LedgerChangeReview=db.withTransaction {
    val book=dao.book(bookId) ?: error("账本不存在 / 帳簿がありません")
    val snapshot=snapshot(book).first()
    val draft=snapshot.keepCardPurchase(snapshot.transferMedia(input))
    val prepared=prepareEntryDraft(snapshot,draft)
    val change=withMedia(prepared,draft)
    val e=change.event;val replaced=change.replaced
    val staged=snapshot.copy(events=snapshot.events.filter{it.id!=e.id&&it.id!=replaced?.id}+e+listOfNotNull(replaced?.copy(deletedAt=clock.millis())),
        sharedPayments=snapshot.sharedPayments.filterNot{it.id==change.formerSplit?.id}+listOfNotNull(change.sharing),
        ownerParts=snapshot.ownerParts.filterNot{it.splitId==change.formerSplit?.id}+change.ownerParts,
        postings=snapshot.postings.filter{it.eventId!=e.id&&it.eventId!=replaced?.id}+change.postings.filter{it.confirmed},
        storedPostings=snapshot.storedPostings.filter{it.eventId!=e.id}+change.postings,
        settlements=snapshot.settlements.filter{it.eventId!=e.id}+change.settlement,
        transfers=snapshot.transfers.filter{it.eventId!=e.id}+listOfNotNull(change.transfer),
        expenseComponents=snapshot.expenseComponents.filter{it.eventId!=e.id}+change.components,
        eventActivities=snapshot.eventActivities.filter{it.eventId!=e.id}+listOfNotNull(change.activityId?.let{EventActivityEntity(bookId,e.id,it)}),
        eventMerchants=if(e.kind in listOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name)||change.convertsToTransfer())snapshot.eventMerchants.filter{it.eventId!=e.id}+listOfNotNull(change.merchantId?.let{EventMerchantEntity(bookId,e.id,it)})else snapshot.eventMerchants,
        reserveUses=if(e.kind==EntryKind.EXPENSE.name||change.before?.kind==EntryKind.EXPENSE.name)snapshot.reserveUses.filter{it.eventId!=e.id}+change.reserveUses else snapshot.reserveUses,
        treats=if(e.kind==EntryKind.EXPENSE.name||change.before?.kind==EntryKind.EXPENSE.name)snapshot.treats.filter{it.eventId!=e.id}+listOfNotNull(change.treat?.treat)else snapshot.treats,
        allocations=if(e.kind==EntryKind.EXPENSE.name||change.before?.kind==EntryKind.EXPENSE.name)snapshot.allocations.filter{a->snapshot.treats.none{it.eventId==e.id&&it.id==a.treatId}}+change.treat?.allocations.orEmpty()else snapshot.allocations,
        occurrences=snapshot.occurrences.map{if(it.id==change.occurrenceId)it.copy(status="COMPLETED",eventId=e.id)else it})
    val original=change.settlement.originalEventId?.let{id->snapshot.events.first{it.id==id}}
    val source=original?:e.takeIf{it.kind=="EXPENSE"}
    val shared=staged.sharedPayments.singleOrNull{it.eventId==e.id}
    val adjusted=if(shared==null)staged else {
        val parts=staged.ownerParts.filter{it.splitId==shared.id}.sortedBy{it.position}
        staged.copy(ownerParts=staged.ownerParts-parts.toSet()+shared.repriced(e,parts,change.redistributeTo))
    }
    val distributed=if(source==null)adjusted else adjusted.replay(adjusted.source(source),clock.millis(),e.id,change.refundChoice)
    val payment=change.travelPayment?.let{request->
        require(e.kind=="EXPENSE"&&change.activityId==request.activity)
        val trip=TravelRepository(this@prepareEntryReview)
        val t=trip.editableTrip(bookId,request.activity)
        distributed.match(t,trip.readWork(t),db.accountsFor(t),distributed.source(e),request)
            .copy(guests=db.travelDao().members(bookId,request.activity).filter{it.kind=="GUEST"}.associateBy{it.party()})
    }
    val next=if(payment==null)distributed else distributed.copy(
        reserveUses=distributed.reserveUses.filterNot{u->payment.uses.any{it.eventId==u.eventId&&it.reserveId==u.reserveId}}+payment.uses,
        occurrences=distributed.occurrences.filterNot{o->payment.occurrences.any{it.id==o.id}}+payment.occurrences)
    val months=if(original!=null)listOf(original.date.take(7))else (listOfNotNull(change.before?.date?.take(7),e.date.take(7),replaced?.date?.take(7))+snapshot.expenseComponents.filter{it.eventId==e.id}.map{it.date.take(7)}+change.components.map{it.date.take(7)}+snapshot.occurrences.filter{it.id==change.occurrenceId||it.eventId==e.id}.map{it.scheduledDate.take(7)}+snapshot.reserves.filter{r->change.reserveUses.any{it.reserveId==r.id}||snapshot.reserveUses.any{it.eventId==e.id&&it.reserveId==r.id}}.map{it.date.take(7)}).distinct()
    val balances=snapshot.accounts.mapNotNull{a->val before=snapshot.balance(a);val after=next.balance(a);if(before==after)null else AccountBalanceChange(a,before,after)}
    fun income(s:BookSnapshot,month:String)=s.visibleEvents.filter{it.kind==EntryKind.INCOME.name&&it.date.startsWith(month)}.sumOf{it.baseMinor}
    val impacts=months.mapIndexed{index,month->
        val before=snapshot.budgetHeadline(month);val after=next.budgetHeadline(month)
        EntryImpact(month,Currency.valueOf(book.currency),snapshot.monthExpense(month),next.monthExpense(month),income(snapshot,month),income(next,month),if(index==0)balances else emptyList(),before.spentMinor,after.spentMinor,before.knownReserveMinor,after.knownReserveMinor,if(index==0)snapshot.friendChanges(next)else emptyList(),before.unknownCount,after.unknownCount)
    }
    val purchase=original?:change.before?.takeIf{it.kind==EntryKind.EXPENSE.name}
    val nextPurchase=if(original!=null)original else e.takeIf{it.kind==EntryKind.EXPENSE.name}
    val trips=tripBasis(snapshot,listOfNotNull(snapshot.activityByEvent[purchase?.id],change.activityId,snapshot.activityByEvent[replaced?.id]))
    var travel=emptyList<TravelImpact>()
    val declarations=if(draft.statementOrigin!=null&&trips.isEmpty())emptyList()else
        previewDeclarationWrite(snapshot,validate=trips.isNotEmpty()||shared!=null){
            val savedAt=nextEntrySaveTime(snapshot)
            writeChange(change.withSaveTime(savedAt),savedAt=savedAt)
            if(trips.isNotEmpty())travel=tripChanges(snapshot(book).first(),trips)
        }
    LedgerChangeReview(snapshot,change,impacts,purchase?.let{snapshot.netExpense(it)},nextPurchase?.let{next.netExpense(it)},
        paymentReview=payment,afterRefunds=next.takeIf{it.refundRules!=snapshot.refundRules},
        affectedDeclarations=declarations,travelImpacts=travel)
}

/** null means authoritative data changed: return to a fresh preview instead of committing. */
suspend fun LedgerRepository.commitEntryReview(bookId:String,review:LedgerChangeReview,clearDraft:Boolean=true,merchantConflictConfirmed:Boolean=false):String?=db.withTransaction {
    require(review.change.merchantConflict==null||merchantConflictConfirmed){"请确认商户变化 / お店の変更を確認してください"}
    require(review.change.event.bookId==bookId)
    val book=dao.book(bookId) ?: error("账本不存在 / 帳簿がありません")
    if(snapshot(book).first().reviewState()!=review.snapshot.reviewState())return@withTransaction null
    if(review.change.replaced!=null&&transferDocuments(review.change)!=review.change.media?.documents)return@withTransaction null
    if(changedTrips(review.travelImpacts))return@withTransaction null
    review.paymentReview?.let{if(db.travelDao().trip(bookId,it.trip.activityId)!=it.trip||db.accountsFor(it.trip)!=it.previous)return@withTransaction null}
    val e=review.change.event
    if(review.change.cardRuleChecked&&db.financialDao().rules(bookId,e.accountId).cardRule(e.accountId,e.date,if(e.cardPaymentChoice in listOf("BONUS","DEFERRED"))"SINGLE"else"REVOLVING")?.id!=e.cardPaymentRuleId)return@withTransaction null
    review.statementTrial?.let{trial->
        if(!commitStatementActions(trial))return@withTransaction null
        if(clearDraft)clearDraft(bookId)
        return@withTransaction e.id
    }
    checkDeclarationWrite(review.snapshot,accept={it==review.affectedDeclarations}){
        val savedAt=nextEntrySaveTime(review.snapshot)
        writeChange(review.change.withSaveTime(savedAt),clearDraft=clearDraft,savedAt=savedAt)
    }
}

/** No full graph reads. Caller supplies the current batch snapshot and owns the transaction. */
internal suspend fun LedgerRepository.prepareEntryDraft(snapshot:BookSnapshot,draft:EntryDraft):PreparedLedgerChange {
    val book=snapshot.book;val bookId=book.id
    return if(draft.kind==EntryKind.TRANSFER) {
        val recorded=draft.id?.let(snapshot.eventById::get)?.takeIf{it.kind!=EntryKind.TRANSFER.name}
        val replaced=recorded?.let{replacedTransferSide(snapshot,it,draft)}
        prepareTransfer(bookId,draft).copy(replaced=replaced)
    }else if(draft.kind==EntryKind.REFUND) {
        val original=snapshot.visibleEvents.firstOrNull{it.id==draft.originalEventId} ?: error("原消费不存在 / 元の支出がありません")
        val account=snapshot.accounts.firstOrNull{it.id==draft.accountId} ?: error("请选择退款账户 / 返金先口座を選択してください")
        val originalAmount=Money.parse(draft.amount,Currency.valueOf(original.currency))
        val accountAmount=Money.parse(draft.accountAmount,Currency.valueOf(account.currency))
        val base=when(book.currency) {
            account.currency->accountAmount
            original.currency->original.refundBase(originalAmount)
            else->Money.parse(draft.baseAmount,Currency.valueOf(book.currency))
        }
        prepareRefund(bookId,RefundInput(original.id,originalAmount,account.id,accountAmount,base,draft.date,draft.settlementConfirmed,draft.id,draft.note,draft.rateSource,draft.rateDate,draft.settlementDate)).copy(refundChoice=draft.refundChoice)
    }else prepareEntry(bookId,draft,snapshot)
}

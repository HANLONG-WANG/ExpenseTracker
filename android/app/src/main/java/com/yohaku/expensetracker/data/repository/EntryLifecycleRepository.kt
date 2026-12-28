package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.command.undoMedia
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString


enum class EntryLifecycleOperation { TRASH,RESTORE,PURGE,EMPTY }
class EntryLifecycleReview internal constructor(internal val before:FinancialReviewState,internal val decisions:List<StatementDecisionEntity>,internal val statementBatches:List<StatementBatchEntity>,
    internal val draft:DraftEntity?,internal val financialDrafts:List<FinancialDraftEntity>,
    val operation:EntryLifecycleOperation,val event:EventEntity?,val events:List<EventEntity>,val impacts:List<EntryImpact>,
    val categoryImpacts:List<CategoryProjectionChange>,val fileCount:Int,val statementCount:Int,val planCount:Int,val draftCount:Int,val travelImpacts:List<TravelImpact> = emptyList(),val afterRefunds:BookSnapshot?=null)

suspend fun LedgerRepository.previewEntryLifecycle(bookId:String,eventId:String?,operation:EntryLifecycleOperation):EntryLifecycleReview=db.withTransaction {
    val state=financialReviewState(bookId);val s=state.ledger
    val event=eventId?.let{id->requireNotNull(s.events.find{it.id==id}){"记录不存在 / 記録がありません"}}
    require((operation==EntryLifecycleOperation.EMPTY)==(event==null))
    val events=when(operation) {
        EntryLifecycleOperation.EMPTY->s.events.filter{it.deletedAt!=null}.also{require(it.isNotEmpty())}
        EntryLifecycleOperation.TRASH->{require(event!!.deletedAt==null);listOf(event)+s.linkedLifecycleRefunds(event,false)}
        EntryLifecycleOperation.RESTORE->{
            val group=listOf(event!!)+s.linkedLifecycleRefunds(event,true)
            val restoring=group.map{it.id}.toSet()
            group.forEach{validateEntryRestoration(s,it,restoring)};group
        }
        EntryLifecycleOperation.PURGE->{
            require(event!!.deletedAt!=null)
            val group=listOf(event)+s.linkedLifecycleRefunds(event,true)
            val originals=group.map{it.id}.toSet()
            (group+s.events.filter{r->s.settlements.any{it.eventId==r.id&&it.originalEventId in originals}}).distinctBy{it.id}.also{require(it.all{r->r.deletedAt!=null})}
        }
    }
    val ids=events.map{it.id}.toSet()
    if(operation==EntryLifecycleOperation.TRASH)s.requireSettlementShares(ids)
    val draft=dao.storedDraft(bookId)
    val financialDrafts=db.financialDao().bookDrafts(bookId)
    val decisions=db.fileWorkflowDao().decisions(bookId).first()
    val batches=db.fileWorkflowDao().statements(bookId).first()
    val postingIds=s.storedPostings.filter{it.eventId in ids}.map{it.id}.toSet()
    val impacts=if(operation in listOf(EntryLifecycleOperation.TRASH,EntryLifecycleOperation.RESTORE))s.let{if(operation==EntryLifecycleOperation.TRASH)it.removalImpacts(event!!.id)else it.restorationImpacts(event!!.id)}else emptyList()
    val restored=operation==EntryLifecycleOperation.RESTORE
    val nextEvents=s.events.map{if(it.id in ids)it.copy(deletedAt=if(restored)null else clock.millis())else it}
    val live=nextEvents.filter{it.deletedAt==null}.map{it.id}.toSet()
    val next=s.copy(events=nextEvents,postings=s.storedPostings.filter{it.confirmed&&it.eventId in live})
    if(restored)validateRestoredRepayments(next,state.finance,ids)
    val categoryImpacts=if(impacts.isEmpty())emptyList()else s.categories.flatMap{c->impacts.mapNotNull{impact->
        val before=s.budgetProjection(impact.month,c.id);val after=next.budgetProjection(impact.month,c.id)
        if(before.limitMinor!=null&&before!=after)CategoryProjectionChange(c.id,impact.month,before,after)else null
    }}
    val fileIds=s.attachments.filter{it.eventId in ids}.map{it.fileId}+s.receiptImages.filter{image->s.receipts.any{it.id==image.receiptId&&it.eventId in ids}}.map{it.fileId}
    val editingDraft=draft?.let{json.decodeFromString<EntryDraft>(it.json)}?.takeIf{it.id in ids}
    val stagedFiles=s.stagedMedia.filter{it.sessionId==editingDraft?.mediaSession}.map{it.fileId}
    val affectedFiles=(fileIds+stagedFiles).toSet()
    val fileCount=if(operation==EntryLifecycleOperation.PURGE||operation==EntryLifecycleOperation.EMPTY) {
        val keptReceipts=s.receipts.filter{it.eventId !in ids}.map{it.id}.toSet()
        val keptFiles=s.attachments.filter{it.eventId !in ids}.map{it.fileId}+
            s.receiptImages.filter{it.receiptId in keptReceipts}.map{it.fileId}+
            s.stagedMedia.filter{it.sessionId!=editingDraft?.mediaSession}.map{it.fileId}
        val detached=affectedFiles-keptFiles.toSet()
        (detached-undoMedia(bookId,detached)).count{!dao.travelFileReferenced(bookId,it)}
    }else affectedFiles.size
    val drafts=(if(draft?.let{json.decodeFromString<EntryDraft>(it.json).id in ids}==true)1 else 0)+financialDrafts.count{json.decodeFromString<FinancialDraftContext>(it.contextJson).targetId in ids}
    val trips=tripBasis(s,ids.mapNotNull{s.activityByEvent[it]})
    var travel=emptyList<TravelImpact>()
    var refunds:BookSnapshot?=null
    val review=EntryLifecycleReview(state,decisions,batches,draft,financialDrafts,operation,event,events,impacts,categoryImpacts,fileCount,
        s.reviewStatements(batches,decisions).count{p->p.result.exact.any{it.postingId in postingIds}||p.decisions.any{it.saved.postingId in postingIds}},state.finance.plans.count{it.sourceEventId in ids||state.finance.repaymentAllocations.any{a->a.eventId in ids&&state.finance.bills.any{b->b.id==a.billId&&b.planId==it.id}}},drafts)
    if(impacts.isNotEmpty()&&(trips.isNotEmpty()||s.refundRules.any{it.eventId in ids})){
        previewDeclarationWrite(s,validate=true){
            applyEntryLifecycle(review)
            val checked=snapshot(s.book).first()
            travel=tripChanges(checked,trips)
            refunds=checked.takeIf{it.refundRules!=s.refundRules}
        }
    }
    EntryLifecycleReview(state,decisions,batches,draft,financialDrafts,operation,event,events,impacts,categoryImpacts,fileCount,
        review.statementCount,review.planCount,drafts,travel,refunds)
}
private fun LedgerRepository.validateEntryRestoration(s:BookSnapshot,event:EventEntity,restoring:Set<String> = setOf(event.id)) {
    require(event.deletedAt?.let{it>clock.millis()-recoveryDuration.toMillis()}==true){"记录已超过恢复期限 / 復元期限を過ぎました"}
    val originalId=s.settlements.find{it.eventId==event.id}?.originalEventId
    if(originalId!=null) {
        val original=requireNotNull(s.events.find{it.id==originalId&&(it.deletedAt==null||it.id in restoring)}){"请先恢复原消费 / 元の支出を先に復元してください"}
        require(original.kind==EntryKind.EXPENSE.name&&original.currency==event.currency){"原消费类型或币种已改变，不能恢复退款 / 元の支出の種類・通貨が変わったため返金を復元できません"}
        val other=s.events.filter{e->(e.deletedAt==null||e.id in restoring)&&e.id!=event.id&&s.settlements.any{it.eventId==e.id&&it.originalEventId==originalId}}.fold(0L){n,e->Math.addExact(n,e.amountMinor)}
        require(Math.addExact(other,event.amountMinor)<=original.amountMinor){"恢复后退款超过原消费，请先修正金额 / 復元後の返金総額が元の支出額を超えます"}
    }
    s.reserveUses.filter{it.eventId==event.id}.forEach{use->val reserve=s.reserves.first{it.id==use.reserveId}
        require(!reserve.active||s.reserveUses.filter{it.reserveId==reserve.id&&it.eventId in restoring}.sumOf{it.amountMinor}<=s.reserveRemaining(reserve)){"原预留已被使用或释放，请先调整预留再恢复 / 元の確保は使用・解放済みです。確保を調整してから復元してください"}
    }
}
private fun LedgerRepository.validateRestoredRepayments(restored:BookSnapshot,finance:FinancialGraph,ids:Set<String>) {
    restored.repayments.filter{it.eventId in ids&&it.clearingApplied}.forEach{payment->
        restored.validateRepaymentAllocationCapacity(finance,payment.eventId,restored.repaymentAllocations.filter{it.eventId==payment.eventId},json,restoring=true)
    }
}
suspend fun LedgerRepository.commitEntryLifecycle(review:EntryLifecycleReview):Boolean=db.withTransaction {
    val b=review.before.ledger.book.id
    if(financialReviewState(b)!=review.before||db.fileWorkflowDao().decisions(b).first()!=review.decisions||db.fileWorkflowDao().statements(b).first()!=review.statementBatches||dao.storedDraft(b)!=review.draft||db.financialDao().bookDrafts(b)!=review.financialDrafts)return@withTransaction false
    if(review.operation in setOf(EntryLifecycleOperation.PURGE,EntryLifecycleOperation.EMPTY) &&
        previewEntryLifecycle(b,review.event?.id,review.operation).fileCount!=review.fileCount)return@withTransaction false
    if(changedTrips(review.travelImpacts))return@withTransaction false
    applyEntryLifecycle(review)
    true
}

private suspend fun LedgerRepository.applyEntryLifecycle(review:EntryLifecycleReview){
    val b=review.before.ledger.book.id
    val ids=review.events.map{it.id}.toSet()
    when(review.operation) {
        EntryLifecycleOperation.TRASH->{
            trashEntrySet(b,review.events)
        }
        EntryLifecycleOperation.RESTORE->{
            review.events.forEach{validateEntryRestoration(review.before.ledger,it,ids)}
            val restored=review.before.ledger.copy(events=review.before.ledger.events.map{if(it.id in ids)it.copy(deletedAt=null)else it})
            validateRestoredRepayments(restored,review.before.finance,ids)
            review.events.forEach{e->val restored=e.copy(deletedAt=null,deletionGroupId=null);dao.putEvent(restored);recheckOccurrences(b,e.id)
                if(restored.cardPaymentMode!=null)refreshCardEntryPrediction(restored)
                refreshRefundedPurchase(b,e.id)}
            reconcileEvents(b,ids)
            ids.forEach{recheckPayment(b,dao.settlement(b,it)?.originalEventId?:it,restoring=true)}
        }
        EntryLifecycleOperation.PURGE,EntryLifecycleOperation.EMPTY->{
            review.events.forEach{e->if(dao.event(b,e.id)!=null)purgeEntryGroup(b,e.id)}
        }
    }
}

/** Remove user records and media references without converting a retained loan source into an opening balance. */
internal suspend fun LedgerRepository.purgeEntryGroup(bookId:String,eventId:String) {
    val event=dao.event(bookId,eventId)?:return
    require(event.deletedAt!=null)
    dao.refunds(bookId,eventId).forEach{refund->require(refund.deletedAt!=null);purgeEntryGroup(bookId,refund.id)}
    val sql=db.openHelper.writableDatabase
    val ids=arrayOf(bookId,eventId)
    val money=db.moneyDao()
    for(row in money.source(bookId,eventId)){
        money.links(bookId,row.id).filter{it.claimMinor>0}.forEach{
            money.save(ClaimCheck(bookId,row.activityId,it.portionId,"DISPUTED",""))
        }
        money.remove(row)
    }
    dao.eventOccurrences(bookId,eventId).forEach{dao.putOccurrence(it.copy(eventId=null))}
    sql.execSQL("DELETE FROM financial_repayment_allocations WHERE bookId=? AND eventId=?",ids)
    sql.execSQL("DELETE FROM financial_repayments WHERE bookId=? AND eventId=?",ids)
    sql.execSQL("DELETE FROM credit_limit_recoveries WHERE bookId=? AND eventId=?",ids)
    // Every owned CASCADE row is removable, including receipt images and treat allocations through their parents.
    val tables=sql.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'").use{c->buildList{while(c.moveToNext())add(c.getString(0))}}
    for(table in tables) {
        val columns=sql.query("PRAGMA foreign_key_list(`$table`)").use{c->buildList{while(c.moveToNext())if(c.getString(2)=="events"&&c.getString(4)=="id"&&c.getString(6)=="CASCADE")add(c.getString(3))}}.distinct()
        if(columns.isNotEmpty())sql.execSQL("DELETE FROM `$table` WHERE bookId=? AND ("+columns.joinToString(" OR "){"`$it`=?"}+")",(listOf(bookId)+columns.map{eventId}).toTypedArray())
    }
    dao.storedDraft(bookId)?.let{if(json.decodeFromString<EntryDraft>(it.json).id==eventId)clearDraft(bookId)}
    db.financialDao().bookDrafts(bookId).filter{json.decodeFromString<FinancialDraftContext>(it.contextJson).targetId==eventId}.forEach{db.financialDao().clearDraft(bookId,it.slot)}
    if(scopedReferenceCounts(bookId,"events",eventId).isEmpty())sql.execSQL("DELETE FROM events WHERE bookId=? AND id=?",ids)
    else dao.putEvent(EventEntity(bookId,eventId,event.kind,event.accountId,null,0,event.currency,0,"1970-01-01","","",revision=0,deletedAt=0,purgedAt=clock.millis()))
}

/** Used by a confirmed record deletion and a confirmed CSV batch undo in the enclosing transaction. */
internal suspend fun LedgerRepository.trashEntrySet(bookId:String,events:List<EventEntity>):String {
    val group=id();val now=clock.millis()
    events.forEach { e ->
        val trashed=e.copy(deletedAt=now,deletionGroupId=group)
        dao.putEvent(trashed)
        recheckOccurrences(bookId,e.id)
        // Same protection as editing: confirmed, past-due or repaid card bills stay for explicit review.
        if(trashed.cardPaymentMode!=null)refreshCardEntryPrediction(trashed)
        refreshRefundedPurchase(bookId,e.id)
        db.openHelper.writableDatabase.execSQL("UPDATE statement_decisions SET invalidatedAt=? WHERE bookId=? AND postingId IN (SELECT id FROM postings WHERE bookId=? AND eventId=?)",arrayOf<Any>(now,bookId,bookId,e.id))
    }
    reconcileEvents(bookId,events.mapTo(mutableSetOf()){it.id})
    events.forEach{recheckPayment(bookId,dao.settlement(bookId,it.id)?.originalEventId?:it.id)}
    return group
}

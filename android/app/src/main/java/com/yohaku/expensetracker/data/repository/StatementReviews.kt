package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.reconcile.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
data class ReviewedPostingFact(val bookId:String,val accountId:String,val postingId:String,val eventId:String,
    val currency:String,val amount:String,val direction:String,val postedDate:String,val occurredDate:String,
    val cardFacts:Boolean=false,val method:String?=null,val periods:Int?=null,val month:String?=null)
fun ReconcilePosting.reviewFact()=ReviewedPostingFact(bookId,accountId,postingId,eventId,currency,amount.toPlainString(),direction,postedDate,occurredDate,credit,paymentMethod.takeIf{credit},periods.takeIf{credit},billingMonth.takeIf{credit})
data class ReviewedStatementDifference(val saved:StatementDecisionEntity,val original:ReviewedPostingFact,
    val current:ReviewedPostingFact?,val active:Boolean)
/** What an original says once the rows marked as misread are left out. Every match, total, count, balance and coverage check
 * reads this; [StatementFile.rows] is only for finding one known row and for showing the original itself. */
internal class CountedStatement(val file:StatementFile,ignored:Set<String>) {
    val rows=file.rows.filterNot{it.row_id in ignored}
    /** Each keeps its index in the original, which links and commands refer to. */
    val components by lazy{file.componentEvidence().withIndex().filterNot{it.value.row_id in ignored}}
}
internal fun StatementBatchEntity.counted()=CountedStatement(FileProtocols.statement(originalJson),links().ignoredRows)

data class StatementReviewProjection(val batch:StatementBatchEntity,val file:StatementFile,
    val result:StatementMatchingResult,val decisions:List<ReviewedStatementDifference>,val openingRows:Set<String> = emptySet(),
    val contenders:Map<String,List<Pair<String,String>>> = emptyMap(),
    /** Rows whose linked card purchase is recorded in another statement month, with that purchase's event. */
    val periodConflicts:Map<String,String> = emptyMap(),
    /** Rows marked as misread. They stay in the original and can be restored. */
    val ignoredRows:Set<String> = emptySet()) {
    internal val counted by lazy{CountedStatement(file,ignoredRows)}
    val rows get()=counted.rows
    internal val components get()=counted.components
}

internal class StatementReviewRows(review:StatementReviewProjection?,graph:FinancialGraph?) {
    private val reviewOpeningRows=review?.openingRows.orEmpty()
    val components=review?.file?.componentEvidence().orEmpty()
    private val counted=review?.components.orEmpty().map{it.index}
    val periodIndices=counted.filter{components[it].needsPeriodLink()}
    private val plans=graph?.plans.orEmpty().filter{it.active && it.accountId==review?.batch?.accountId}.map{it.id}.toSet()
    private val bills=graph?.bills.orEmpty().filter{it.active && it.planId in plans}.associateBy{it.id}
    val links=review?.batch?.componentLinks().orEmpty()
    val postingByRow=review?.result?.exact.orEmpty().associate{it.rowId to it.postingId}+
        review?.decisions.orEmpty().filter{it.active}.associate{it.saved.rowId to it.saved.postingId}
    val openingPurchases=counted.filter{index->
        val bill=bills[links[index.toString()]?.billId]
        components[index].kind=="purchase" && bill!=null && graph?.plans?.any{it.id==bill.planId && it.origin=="OPENING"}==true
    }
    val verified=(periodIndices+openingPurchases).filterTo(mutableSetOf()){index->
        val link=links[index.toString()]
        link!=null && bills[link.billId]?.revision==link.revision &&
            (components[index].amount!=null || link.suppliedAmount!=null)
    }
    fun componentResolved(index:Int):Boolean {
        val part=components[index]
        return if(part.row_id in reviewOpeningRows && !part.needsPeriodLink())true else if(part.needsPeriodLink() || index in openingPurchases)index in verified else part.row_id in postingByRow
    }
    private val partsByRow=components.indices.groupBy{components[it].row_id}
    /** The user can still align these; once the bill is settled the difference is only stated. */
    val openPeriodConflicts=review?.periodConflicts.orEmpty().filterValues{graph==null||!graph.periodSettled(it)}.keys
    val rows=review?.rows.orEmpty().partition{row->
        val parts=partsByRow[row.row_id].orEmpty()
        if(row.row_id in openPeriodConflicts)false else row.row_id in reviewOpeningRows || row.row_id in postingByRow || (review?.file?.periodComponent(row)==true || parts.any{it in openingPurchases}) &&
            parts.isNotEmpty() && parts.all(::componentResolved)
    }
    // The batch page handles open rows and period links. The declaration checks all component evidence separately.
    val pendingParts=periodIndices.filter{it !in verified && (components[it].row_id==null || components[it].row_id in postingByRow)}
    val pending=rows.second.size+review?.result?.ledgerOnly.orEmpty().size+pendingParts.size
}

internal fun StatementLinks.reservedOpeningRows(file:StatementFile):Set<String> =
    openingRows.keys + file.componentEvidence().mapIndexedNotNull{index,part->
        part.row_id.takeIf{part.kind=="purchase" && index.toString() in components}
    }
/** The row is free to take a record: not part of the opening balance and not marked as misread. */
internal fun StatementBatchEntity.requireOpenRow(file:StatementFile,rowId:String){
    require(rowId !in links().ignoredRows){"这行已忽略，请先恢复 / この明細は除外済みです。先に戻してください"}
    require(rowId !in links().reservedOpeningRows(file)){"请先解除这行的期初关联 / 先にこの明細の期首関連を解除してください"}
}

/** Manual differences reserve their own posting, but are never promoted to exact matches.
 * Changed facts leave the row awaiting review. Release the old decision before assigning its posting elsewhere.
 */
fun BookSnapshot.reviewStatements(batches:List<StatementBatchEntity>,decisions:List<StatementDecisionEntity>):List<StatementReviewProjection> {
    require(batches.all{it.bookId==book.id}&&decisions.all{it.bookId==book.id})
    val postings=reconciliationPostings()
    val facts=postings.associate{it.postingId to it.reviewFact()}
    val batchIds=batches.map{it.id}.toSet()
    val reviewed=decisions.filter{it.batchId in batchIds}.map { saved ->
        val original=FileProtocols.json.decodeFromString<ReviewedPostingFact>(saved.postingJson)
        val fact=facts[saved.postingId]
        val current=if(!original.cardFacts)fact?.copy(cardFacts=false,method=null,periods=null,month=null)else fact
        ReviewedStatementDifference(saved,original,current,current==original&&saved.invalidatedAt==null)
    }
    // Retain the old decision until it is explicitly released, including its unique database key.
    val occupied=reviewed.map{it.saved.postingId}.toMutableSet()
    val counted=batches.associate{it.id to it.counted()}
    val openingLinks=batches.associate{batch->batch.id to batch.links().reservedOpeningRows(counted.getValue(batch.id).file)}
    val decided=openingLinks.flatMap{(batch,rows)->rows.map{batch to it}}.toSet()+reviewed.map{it.saved.batchId to it.saved.rowId}.toSet()
    data class Identity(val account:String,val currency:String,val basis:String,val date:String,val direction:String,val amount:java.math.BigDecimal)
    val byIdentity=counted.values.flatMap{c->val file=c.file;c.rows.filter{(file.file_id to it.row_id) !in decided && !file.periodComponent(it)}.map{row->
        Identity(file.account_id,row.settlement.currency,file.date_basis,row.date,row.direction,row.settlement.amount.toBigDecimal().stripTrailingZeros()) to (file.file_id to row.row_id)
    }}.groupBy({it.first},{it.second})
    fun sameDay(p:ReconcilePosting):List<Pair<String,String>>{
        val posted=Identity(p.accountId,p.currency,"posted_date",p.postedDate,p.direction,p.amount.stripTrailingZeros())
        return byIdentity[posted].orEmpty()+byIdentity[posted.copy(basis="occurred_date",date=p.occurredDate)].orEmpty()
    }
    val contested=postings.filter{sameDay(it).size>1}.map{it.postingId}.toSet()
    val projected=batches.map { batch ->
        val source=counted.getValue(batch.id)
        val file=source.file
        val manual=reviewed.filter{it.saved.batchId==batch.id}
        val account=accounts.firstOrNull{it.id==batch.accountId}
        val links=batch.links()
        val openingRows=source.rows.filter{row->links.openingRows[row.row_id]?.let{account?.openingEvidence(file,row)==it}==true}.map{it.row_id}.toSet()
        val reservedOpening=openingLinks.getValue(batch.id)
        val excluded=manual.map{it.saved.rowId}.toSet()+reservedOpening
        val result=matchStatement(file.copy(rows=source.rows.filter{it.row_id !in excluded}),postings,occupied,contested,account?.openingDate,
            file.statedClosingMonth(cardRules).takeIf{account?.type=="CREDIT"})
        occupied+=result.exact.map{it.postingId}
        StatementReviewProjection(batch,file,result,manual,openingRows,ignoredRows=links.ignoredRows)
    }
    // Keep occupied candidates visible in both directions without changing availability.
    val contenders=mutableMapOf<String,MutableList<Pair<String,String>>>()
    val matched=projected.flatMap{p->p.result.exact.map{p.batch.id to it.rowId}}.toSet()
    for(p in projected)for(diff in p.result.differences)for(id in diff.candidatePostingIds){
        if(id !in occupied)contenders.getOrPut(id){mutableListOf()}.add(p.batch.id to diff.rowId)
    }
    // The batch also shows occupied entries whose original merchant matches verbatim.
    data class Merchant(val account:String,val currency:String,val direction:String,val name:String)
    val byMerchant=projected.flatMap{p->
        p.rows.mapNotNull{row->
            val key=p.batch.id to row.row_id
            if(key in decided||key in matched||p.file.periodComponent(row)||row.summary.isBlank())null
            else Merchant(p.batch.accountId,row.settlement.currency,row.direction,row.summary.trim().lowercase()) to key
        }
    }.groupBy({it.first},{it.second})
    for(post in postings.filter{it.postingId in occupied}){
        val name=Merchant(post.accountId,post.currency,post.direction,post.merchant.lowercase())
        val rows=(sameDay(post).filterNot{it in matched}+byMerchant[name].orEmpty()).distinct()
        if(rows.isNotEmpty())contenders[post.postingId]=rows.toMutableList()
    }
    // A later overlapping batch can cover a posting absent from an earlier file.
    // Global reservations must be considered before calling anything ledger-only.
    val byPosting=postings.associateBy{it.postingId}
    val conflicts=statementBillingLinks(projected).mapNotNull{link->
        val post=byPosting.getValue(link.postingId)
        if(post.billingMonth==link.month)null else link.batchId to (link.rowId to post.eventId)
    }.groupBy({it.first},{it.second})
    return projected.map { projection ->
        val result=projection.result
        val differences=result.differences.map { it.copy(candidatePostingIds=it.candidatePostingIds.filterNot{candidate->candidate in occupied}) }
        projection.copy(contenders=contenders,periodConflicts=conflicts[projection.batch.id].orEmpty().toMap(),result=result.copy(
            ledgerOnly=result.ledgerOnly.filterNot{it in occupied||differences.any{d->it in d.candidatePostingIds}},uncovered=result.uncovered.filterNot{it in occupied},
            statementOnly=result.statementOnly+differences.filter{it.candidatePostingIds.isEmpty()}.map{it.rowId},
            differences=differences.filter{it.candidatePostingIds.isNotEmpty()}))
    }
}

/** Verify the originating row in the same transaction that will create the actual borrowing or repayment. */
internal suspend fun LedgerRepository.requireOpenFinancialStatementRow(seed:StatementSupplementSeed,s:BookSnapshot) {
    val files=db.fileWorkflowDao()
    val projection=s.reviewStatements(files.statements(seed.bookId).first(),files.decisions(seed.bookId).first())
        .firstOrNull{it.batch.id==seed.batchId}
    require(projection!=null&&projection.file.account_id==seed.accountId&&seed.row in projection.file.rows){"官方明细已变化，请返回核对 / 公式明細が変わりました。照合画面で確認してください"}
    projection.batch.requireOpenRow(projection.file,seed.row.row_id)
    require(!projection.file.periodComponent(seed.row)){"请将这项金额构成关联到对应的账单 / この内訳を該当する請求に関連付けてください"}
    require(seed.postedDate==(seed.row.posted_date?:seed.row.date.takeIf{projection.file.date_basis=="posted_date"}?:seed.postedDate) &&
        seed.occurredDate==(seed.row.occurred_date?:seed.row.date.takeIf{projection.file.date_basis=="occurred_date"}?:seed.occurredDate)){
        "请保留明细行的日期 / 明細行の日付を変更しないでください"
    }
    require(projection.result.exact.none{it.rowId==seed.row.row_id}&&projection.decisions.none{it.active&&it.saved.rowId==seed.row.row_id}){
        "这行已关联记账，请返回查看 / この明細には対応する記録があります。照合画面で確認してください"
    }
}

data class StatementDifferenceReview(val bookId:String,val batchId:String,val row:StatementRow,
    val posting:ReviewedPostingFact,val prior:StatementDecisionEntity?,val note:String)
suspend fun LedgerRepository.previewStatementDifference(bookId:String,batchId:String,rowId:String,postingId:String,note:String):StatementDifferenceReview {
    val book=dao.book(bookId)?:error("账本不存在 / 帳簿がありません")
    val s=snapshot(book).first()
    val batches=db.fileWorkflowDao().statements(bookId).first()
    val decisions=db.fileWorkflowDao().decisions(bookId).first()
    val projections=s.reviewStatements(batches,decisions)
    val projection=projections.firstOrNull{it.batch.id==batchId}?:error("官方明细不存在 / 公式明細がありません")
    val row=projection.file.rows.firstOrNull{it.row_id==rowId}?:error("明细行不存在 / 明細行がありません")
    projection.batch.requireOpenRow(projection.file,rowId)
    val posting=s.reconciliationPostings().firstOrNull{it.postingId==postingId}?:error("资金端已变化 / 資金側の記録が変わりました")
    require(posting.accountId==projection.file.account_id&&posting.direction==row.direction&&posting.currency==row.settlement.currency){"账户、方向或币种不一致 / 口座・方向・通貨が一致しません"}
    projections.requireAvailablePosting(batchId,rowId,postingId)
    return StatementDifferenceReview(bookId,batchId,row,posting.reviewFact(),decisions.find{it.batchId==batchId&&it.rowId==rowId},note.trim())
}
internal fun List<StatementReviewProjection>.requireAvailablePosting(batchId:String,rowId:String,postingId:String) {
    val projections=this
    val occupied=projections.flatMap{p->p.result.exact.filterNot{p.batch.id==batchId&&it.rowId==rowId}.map{it.postingId}+
        p.decisions.filter{it.active&&!(p.batch.id==batchId&&it.saved.rowId==rowId)}.map{it.saved.postingId}}
    require(postingId !in occupied){"这笔账本记录的收支已关联其他明细行 / この入出金は別の明細行に関連付け済みです"}
    require(projections.none{p->p.decisions.any{it.saved.postingId==postingId&&(p.batch.id!=batchId||it.saved.rowId!=rowId)}}){"请先解除其他明细行保留的旧关联 / 別の明細行に残る以前の関連を先に解除してください"}
}

internal suspend fun LedgerRepository.bindStatementPosting(s:BookSnapshot,batchId:String,row:StatementRow,postingId:String,note:String="") {
    val post=s.reconciliationPostings().single{it.postingId==postingId}
    val batch=requireNotNull(db.fileWorkflowDao().statement(s.book.id,batchId))
    require(post.accountId==batch.accountId&&post.direction==row.direction&&post.currency==row.settlement.currency)
    db.fileWorkflowDao().putDecision(StatementDecisionEntity(s.book.id,batchId,row.row_id,postingId,
        FileProtocols.json.encodeToString(post.reviewFact()),note,clock.millis()))
}
suspend fun LedgerRepository.acceptStatementDifference(review:StatementDifferenceReview)=db.withTransaction {
    val fresh=previewStatementDifference(review.bookId,review.batchId,review.row.row_id,review.posting.postingId,review.note)
    require(fresh==review){"预览后资料已变化，请重新检查 / プレビュー後に情報が変わりました。再確認してください"}
    db.fileWorkflowDao().putDecision(StatementDecisionEntity(review.bookId,review.batchId,review.row.row_id,
        review.posting.postingId,FileProtocols.json.encodeToString(review.posting),review.note,clock.millis()))
}
suspend fun LedgerRepository.clearStatementDecision(bookId:String,batchId:String,rowId:String)=db.withTransaction {
    require(dao.book(bookId)!=null)
    db.fileWorkflowDao().clearDecision(bookId,batchId,rowId)
}

/** Local-only permanent removal; deliberately not exposed by the command registry. */
suspend fun LedgerRepository.deleteStatement(bookId:String,batchId:String)=db.withTransaction {
    val batch=requireNotNull(db.fileWorkflowDao().statement(bookId,batchId))
    require(db.financialDao().graph(bookId).first()?.requests.orEmpty().none{it.sourceBatchId==batchId}){
        "本期扣款信息用到了这份官方明细，不能删除 / 引落情報がこの公式明細を参照しているため削除できません"
    }
    revokeDeclarationsForSource(batch,deleting=true)
    db.fileWorkflowDao().clearLocalUndo(bookId,"batch:$batchId")
    db.fileWorkflowDao().deleteStatement(bookId,batchId)
}

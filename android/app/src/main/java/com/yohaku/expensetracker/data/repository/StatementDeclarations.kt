package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.YearMonth

internal enum class StatementDeclarationMode { NO_ACTIVITY, ALL_LISTED }
internal data class StatementRowKey(val batchId:String,val rowId:String)
internal data class DeclarationRow(val key:StatementRowKey,val source:StatementRow,val posting:ReviewedPostingFact?,
    val resolved:Boolean)
internal data class DeclarationComponent(val batchId:String,val index:Int,val source:StatementComponent,
    val dates:ClosedRange<String>,val link:StatementComponentLink?,val resolved:Boolean)
internal data class DeclarationPosting(val posting:PostingEntity,val date:String,val explainedBy:StatementRowKey?)
internal data class StatementIssue(val batchId:String,val text:String)

/** This is the content reviewed by the user, including the exact value an upsert would replace. */
internal data class StatementDeclarationEvaluation(val bookId:String,val accountId:String,val from:String,val to:String,
    val rows:List<DeclarationRow>,val components:List<DeclarationComponent>,val postings:List<DeclarationPosting>,
    val issues:List<StatementIssue>,val sourceTimes:Map<String,Long>,val previous:StatementNoActivityEntity?) {
    // An association may cross a period boundary. Keep its global locator, but do not attest to
    // an empty checklist if the only original explaining a local posting is outside this window.
    private val listedRows=rows.map{it.key}.toSet()
    val conflicts=postings.filter{!it.posting.confirmed || it.explainedBy !in listedRows}
    val blockerCount get()=rows.count{!it.resolved}+components.count{!it.resolved}+conflicts.size+issues.size
    fun eligible(mode:StatementDeclarationMode):Boolean {
        if(issues.isNotEmpty() || conflicts.isNotEmpty() || rows.any{!it.resolved} || components.any{!it.resolved})return false
        return mode==StatementDeclarationMode.ALL_LISTED || rows.isEmpty() && components.isEmpty() && postings.isEmpty()
    }
}

internal data class StatementDeclarationStatus(val row:StatementNoActivityEntity,val evaluation:StatementDeclarationEvaluation) {
    val laterBatches=evaluation.sourceTimes.filterValues{it>row.confirmedAt}.keys
    val valid=laterBatches.isEmpty() && evaluation.eligible(StatementDeclarationMode.ALL_LISTED)
}

/** Transaction rows always use the original's date_basis. Only freestanding components have a separate range. */
private class SourceDates(val file:StatementFile,val account:AccountEntity,val rules:List<FinancialRuleEntity>) {
    val components=file.componentEvidence()
    private val rows=file.rows.associateBy{it.row_id}
    private val scope=file.from..file.to
    private val months=mutableMapOf<String,ClosedRange<String>>()
    val componentDates=components.map { part ->
        val date=rows[part.row_id]?.date ?: part.original_date
        when {
            date!=null -> date..date
            part.original_period!=null -> months.getOrPut(part.original_period) {
                val month=YearMonth.parse(part.original_period)
                val cycle=statementCycles(account,rules).takeWhile{YearMonth.from(it.start)<=month}
                    .firstOrNull{it.closingMonth==month}
                if(cycle!=null)cycle.start.toString()..cycle.end.toString()
                else month.atDay(1).toString()..month.atEndOfMonth().toString()
            }
            else -> scope
        }
    }

    fun hasItems(from:String,to:String)=file.rows.any{it.date in from..to} ||
        componentDates.any{it.start<=to && it.endInclusive>=from}

    fun changesList(from:String,to:String)=hasItems(from,to) ||
        ((!file.complete || file.issues.isNotEmpty()) && file.from<=to && file.to>=from)
}

private class DeclarationBatch(val review:StatementReviewProjection,val dates:SourceDates,graph:FinancialGraph?,
    postingFacts:Map<String,ReviewedPostingFact>) {
    private val reviewRows=StatementReviewRows(review,graph)
    private val settled=reviewRows.rows.first.map{it.row_id}.toSet()
    val rows=review.file.rows.map { row ->
        DeclarationRow(StatementRowKey(review.batch.id,row.row_id),row,postingFacts[reviewRows.postingByRow[row.row_id]],
            row.row_id in settled)
    }
    val components=dates.components.mapIndexed { index,part ->
        DeclarationComponent(review.batch.id,index,part,dates.componentDates[index],reviewRows.links[index.toString()],reviewRows.componentResolved(index))
    }
}

/** Matching and component resolution are global to this immutable book. Coverage never enters eligibility. */
internal class StatementEvidence(val snapshot:BookSnapshot,sourceReviews:List<StatementReviewProjection>,graph:FinancialGraph?,
    declarations:List<StatementNoActivityEntity>,val balances:Map<String,AccountBalances> = emptyMap()) {
    val currentRequests by lazy { graph?.currentRequests().orEmpty().associateBy{it.accountId to it.originalPeriod} }
    private val accounts=snapshot.accounts.associateBy{it.id}
    private val accountDeclarations=declarations.filter{it.accountId in accounts}
    val reviews:List<StatementReviewProjection>
    private val batches:Map<String,List<DeclarationBatch>>
    private val postings:Map<String,List<DeclarationPosting>>
    init {
        val facts=snapshot.reconciliationPostings().associate{it.postingId to it.reviewFact()}
        // File observers can see a newly created account's evidence before the ledger snapshot sees the account.
        val indexed=sourceReviews.mapNotNull { p->
            val account=accounts[p.batch.accountId] ?: return@mapNotNull null
            DeclarationBatch(p,SourceDates(p.file,account,snapshot.cardRules),graph,facts)
        }
        reviews=indexed.map{it.review}
        batches=indexed.groupBy{it.review.batch.accountId}
        val owners=indexed.flatMap{it.rows}.mapNotNull{r->r.posting?.let{it.postingId to r.key}}.toMap()
        postings=snapshot.storedPostings.mapNotNull { post ->
            val event=snapshot.visibleById[post.eventId] ?: return@mapNotNull null
            val account=accounts[post.accountId] ?: return@mapNotNull null
            val date=if(account.type=="CREDIT")event.date else post.date
            DeclarationPosting(post,date,owners[post.id])
        }.sortedBy{it.posting.id}.groupBy{it.posting.accountId}
    }

    fun evaluateStatementDeclaration(accountId:String,from:String,to:String):StatementDeclarationEvaluation {
        require(accountId in accounts && LocalDate.parse(from)<=LocalDate.parse(to))
        val rows=mutableListOf<DeclarationRow>()
        val parts=mutableListOf<DeclarationComponent>()
        val issues=mutableListOf<StatementIssue>()
        val times=mutableMapOf<String,Long>()
        for(batch in batches[accountId].orEmpty()) {
            val file=batch.review.file
            val id=batch.review.batch.id
            if(file.from<=to && file.to>=from) {
                rows+=batch.rows.filter{it.source.date in from..to}
                issues+=file.issues.map{StatementIssue(id,it)}
            }
            parts+=batch.components.filter{it.dates.start<=to && it.dates.endInclusive>=from}
            if(batch.dates.changesList(from,to))times[id]=batch.review.batch.createdAt
        }
        return StatementDeclarationEvaluation(snapshot.book.id,accountId,from,to,rows,parts,
            postings[accountId].orEmpty().filter{it.date in from..to},issues,times,
            accountDeclarations.singleOrNull{it.accountId==accountId && it.from==from})
    }

    val statuses by lazy { accountDeclarations.map{StatementDeclarationStatus(it,evaluateStatementDeclaration(it.accountId,it.from,it.to))} }
}

private suspend fun LedgerRepository.readDeclaration(bookId:String,accountId:String,from:String,to:String):StatementDeclarationEvaluation {
    val snapshot=snapshot(requireNotNull(dao.book(bookId))).first()
    val account=snapshot.accounts.single{it.id==accountId}
    require(account.type in setOf("BANK","CREDIT")){"请选择银行或信用卡 / 銀行またはカードを選んでください"}
    val dao=db.fileWorkflowDao()
    val reviews=snapshot.reviewStatements(dao.statements(bookId).first(),dao.decisions(bookId).first())
    return StatementEvidence(snapshot,reviews,db.financialDao().graph(bookId).first(),dao.noActivity(bookId).first())
        .evaluateStatementDeclaration(accountId,from,to)
}

internal suspend fun LedgerRepository.evaluateStatementDeclaration(bookId:String,accountId:String,from:String,to:String)=
    db.withTransaction { readDeclaration(bookId,accountId,from,to) }

internal sealed interface StatementDeclarationResult {
    data class Saved(val declaration:StatementNoActivityEntity):StatementDeclarationResult
    data class Review(val current:StatementDeclarationEvaluation):StatementDeclarationResult
}

internal suspend fun LedgerRepository.confirmStatementDeclaration(bookId:String,accountId:String,from:String,to:String,
    mode:StatementDeclarationMode,seen:StatementDeclarationEvaluation):StatementDeclarationResult=db.withTransaction {
    val fresh=readDeclaration(bookId,accountId,from,to)
    if(fresh!=seen || !fresh.eligible(mode))return@withTransaction StatementDeclarationResult.Review(fresh)
    // Keep successive replacements distinguishable even with a millisecond clock.
    val time=maxOf(clock.millis(), (fresh.previous?.confirmedAt ?: -1L)+1L, fresh.sourceTimes.values.maxOrNull() ?: 0L)
    val row=StatementNoActivityEntity(bookId,accountId,from,to,time)
    db.fileWorkflowDao().putNoActivity(row)
    StatementDeclarationResult.Saved(row)
}

internal suspend fun LedgerRepository.confirmNoActivity(bookId:String,accountId:String,from:String,to:String,
    seen:StatementDeclarationEvaluation)=confirmStatementDeclaration(bookId,accountId,from,to,StatementDeclarationMode.NO_ACTIVITY,seen)

suspend fun LedgerRepository.confirmNoActivity(bookId:String,accountId:String,from:String,to:String) {
    val seen=evaluateStatementDeclaration(bookId,accountId,from,to)
    require(confirmNoActivity(bookId,accountId,from,to,seen) is StatementDeclarationResult.Saved){
        "区间证据已变化或有交易，请重新核对 / 期間の根拠が変わったか取引があります。再確認してください"
    }
}

/** Call after duplicate detection on insert, or before deleting the original, inside its transaction. */
internal suspend fun LedgerRepository.revokeDeclarationsForSource(file:StatementFile,createdAt:Long,deleting:Boolean) {
    val files=db.fileWorkflowDao()
    val candidates=files.noActivity(file.book_id).first().filter{it.accountId==file.account_id && it.confirmedAt>=createdAt}
    if(candidates.isEmpty())return
    val snapshot=snapshot(requireNotNull(dao.book(file.book_id))).first()
    val dates=SourceDates(file,snapshot.accounts.single{it.id==file.account_id},snapshot.cardRules)
    for(row in candidates) {
        val affected=if(deleting)dates.hasItems(row.from,row.to) else dates.changesList(row.from,row.to)
        if(affected)files.deleteNoActivity(row.bookId,row.accountId,row.from)
    }
}

package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.YearMonth

internal enum class StatementDeclarationMode { NO_ACTIVITY, ALL_LISTED, MANUAL }

@Serializable internal data class ManualStatementMember(val postingId:String,val accountId:String,val direction:String,
    val currency:String,val amountMinor:Long,val periodDate:String,val confirmed:Boolean)
@Serializable internal data class ManualStatementSnapshot(val version:Int,val members:List<ManualStatementMember>)
internal data class StatementRowKey(val batchId:String,val rowId:String)
internal data class DeclarationRow(val key:StatementRowKey,val source:StatementRow,val posting:ReviewedPostingFact?,
    val resolved:Boolean)
internal data class DeclarationComponent(val batchId:String,val index:Int,val source:StatementComponent,
    val dates:ClosedRange<String>,val link:StatementComponentLink?,val resolved:Boolean)
/** [periodDate] places the posting in a cycle. It differs from [date] only for a purchase carried to another
 * statement month that no original lists yet, which is awaited in that month's cycle. */
internal data class DeclarationPosting(val posting:PostingEntity,val date:String,val explainedBy:StatementRowKey?,val direction:String,
    val billingMonth:String?=null,val carriedTo:String?=null,val periodDate:String=date) {
    fun member()=ManualStatementMember(posting.id,posting.accountId,direction,posting.currency,
        kotlin.math.abs(posting.deltaMinor),date,posting.confirmed)
}
internal data class StatementIssue(val batchId:String,val text:String)

/** This is the content reviewed by the user, including the exact value an upsert would replace. */
internal data class StatementDeclarationEvaluation(val bookId:String,val accountId:String,val from:String,val to:String,
    val rows:List<DeclarationRow>,val components:List<DeclarationComponent>,val postings:List<DeclarationPosting>,
    val issues:List<StatementIssue>,val sourceTimes:Map<String,Long>,val previous:StatementNoActivityEntity?) {
    // An association may cross a period boundary. Keep its global locator, but do not attest to
    // an empty checklist if the only original explaining a local posting is outside this window.
    private val listedRows=rows.map{it.key}.toSet()
    val conflicts=postings.filter{!it.posting.confirmed || it.explainedBy !in listedRows}
    /** What stands between this checklist and a confirmation, by kind. */
    val blockers get()=StatementTodos(rows.filterNot{it.resolved}.map{it.key},components.filterNot{it.resolved},conflicts,issues)
    fun eligible(mode:StatementDeclarationMode):Boolean {
        if(issues.isNotEmpty() || rows.any{!it.resolved} || components.any{!it.resolved})return false
        return when(mode) {
            StatementDeclarationMode.MANUAL -> postings.isNotEmpty()
            StatementDeclarationMode.ALL_LISTED -> conflicts.isEmpty()
            StatementDeclarationMode.NO_ACTIVITY -> rows.isEmpty() && components.isEmpty() && postings.isEmpty()
        }
    }
}

internal data class StatementDeclarationStatus(val row:StatementNoActivityEntity,val evaluation:StatementDeclarationEvaluation) {
    val laterBatches=evaluation.sourceTimes.filterValues{it>row.confirmedAt}.keys
    val mode=row.mode?.let(StatementDeclarationMode::valueOf) ?: if(evaluation.rows.isEmpty() && evaluation.components.isEmpty())
        StatementDeclarationMode.NO_ACTIVITY else StatementDeclarationMode.ALL_LISTED
    val manualSnapshot=if(mode==StatementDeclarationMode.MANUAL)Json.decodeFromString<ManualStatementSnapshot>(requireNotNull(row.manualSnapshotJson)) else null
    val valid=laterBatches.isEmpty() && when {
        row.mode==null -> evaluation.eligible(StatementDeclarationMode.ALL_LISTED)
        mode==StatementDeclarationMode.MANUAL -> evaluation.eligible(mode) &&
            manualSnapshot==
            ManualStatementSnapshot(1,evaluation.postings.map{it.member()})
        else -> evaluation.eligible(mode)
    }
}

/** Transaction rows always use the original's date_basis. Only freestanding components have a separate range.
 * [ignored] rows and their components count for no date; components keep their index in the original. */
private class SourceDates(val file:StatementFile,val account:AccountEntity,val rules:List<FinancialRuleEntity>,val ignored:Set<String>) {
    val components=file.componentEvidence()
    private val rows=file.rows.associateBy{it.row_id}
    private val scope=file.from..file.to
    private val months=mutableMapOf<String,ClosedRange<String>>()
    val componentDates=components.map { part ->
        val date=rows[part.row_id]?.date ?: part.original_date
        when {
            date!=null -> date..date
            part.original_period!=null -> months.getOrPut(part.original_period) {
                val month=YearMonth.parse(file.componentMonth(part,rules))
                val cycle=statementCycles(account,rules).takeWhile{YearMonth.from(it.start)<=month}
                    .firstOrNull{it.closingMonth==month}
                if(cycle!=null)cycle.start.toString()..cycle.end.toString()
                else month.atDay(1).toString()..month.atEndOfMonth().toString()
            }
            else -> scope
        }
    }

    fun hasItems(from:String,to:String)=file.rows.any{it.row_id !in ignored && it.date in from..to} ||
        components.indices.any{i->components[i].row_id !in ignored && componentDates[i].let{it.start<=to && it.endInclusive>=from}}

    fun changesList(from:String,to:String)=hasItems(from,to) ||
        ((!file.complete || file.issues.isNotEmpty()) && file.from<=to && file.to>=from)
}

private class DeclarationBatch(val review:StatementReviewProjection,val dates:SourceDates,graph:FinancialGraph?,
    postingFacts:Map<String,ReviewedPostingFact>) {
    private val reviewRows=StatementReviewRows(review,graph)
    private val settled=reviewRows.rows.first.map{it.row_id}.toSet()
    val rows=review.rows.map { row ->
        DeclarationRow(StatementRowKey(review.batch.id,row.row_id),row,postingFacts[reviewRows.postingByRow[row.row_id]],
            row.row_id in settled)
    }
    val components=dates.components.mapIndexedNotNull { index,part ->
        if(review.ignores(part))null else DeclarationComponent(review.batch.id,index,part,dates.componentDates[index],reviewRows.links[index.toString()],reviewRows.componentResolved(index))
    }
}

/** Matching and component resolution are global to this immutable book. Coverage never enters eligibility. */
internal class StatementEvidence(val snapshot:BookSnapshot,sourceReviews:List<StatementReviewProjection>,val graph:FinancialGraph?,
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
            DeclarationBatch(p,SourceDates(p.file,account,snapshot.cardRules,p.ignoredRows),graph,facts)
        }
        reviews=indexed.map{it.review}
        batches=indexed.groupBy{it.review.batch.accountId}
        val owners=indexed.flatMap{it.rows}.mapNotNull{r->r.posting?.let{it.postingId to r.key}}.toMap()
        val cycles=mutableMapOf<Pair<String,String>,StatementCycle?>()
        fun cycle(account:AccountEntity,month:String)=cycles.getOrPut(account.id to month){
            statementCycles(account,snapshot.cardRules).takeWhile{YearMonth.from(it.start)<=YearMonth.parse(month)}.firstOrNull{it.closingMonth.toString()==month}
        }
        postings=snapshot.storedPostings.mapNotNull { post ->
            val event=snapshot.visibleById[post.eventId] ?: return@mapNotNull null
            val account=accounts[post.accountId] ?: return@mapNotNull null
            val date=if(account.type=="CREDIT")event.date else post.date
            val own=account.type=="CREDIT"&&event.accountId==account.id
            val carried=if(own&&owners[post.id]==null)snapshot.cardRules.carriedMonth(event)else null
            val target=carried?.let{cycle(account,it)}
            DeclarationPosting(post,date,owners[post.id],if((post.deltaMinor>0)==(account.type=="CREDIT"))"out" else "in",
                if(own)snapshot.cardRules.billingMonth(event)?.toString()else null,carried.takeIf{target!=null},target?.let{date.coerceIn(it.start.toString(),it.end.toString())}?:date)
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
            postings[accountId].orEmpty().filter{it.periodDate in from..to},issues,times,
            accountDeclarations.singleOrNull{it.accountId==accountId && it.from==from})
    }

    val statuses by lazy { accountDeclarations.map{StatementDeclarationStatus(it,evaluateStatementDeclaration(it.accountId,it.from,it.to))} }
}

/** Use the archive's insertion order for competing source matches, just as on the period page. */
internal data class DeclarationChange(val row:StatementNoActivityEntity,val validAfter:Boolean)

internal suspend fun LedgerRepository.declarationChanges(before:BookSnapshot,after:BookSnapshot,
    graph:FinancialGraph,afterGraph:FinancialGraph):List<DeclarationChange> {
    val files=db.fileWorkflowDao()
    val rows=files.noActivity(before.book.id).first()
    if(rows.isEmpty())return emptyList()
    val order=files.statements(before.book.id).first().mapIndexed{i,b->b.id to i}.toMap()
    fun valid(ledger:BookSnapshot,finance:FinancialGraph):Set<StatementNoActivityEntity>{
        val batches=finance.statementBatches.sortedBy{order[it.id] ?: Int.MAX_VALUE}
        val reviews=ledger.reviewStatements(batches,finance.statementDecisions)
        return StatementEvidence(ledger,reviews,finance,rows).statuses.filter{it.valid}.map{it.row}.toSet()
    }
    val previous=valid(before,graph)
    val next=valid(after,afterGraph)
    return rows.filter{(it in previous)!=(it in next)}.map{DeclarationChange(it,it in next)}
}

internal suspend fun LedgerRepository.affectedDeclarations(before:BookSnapshot,after:BookSnapshot,
    graph:FinancialGraph,afterGraph:FinancialGraph)=
    declarationChanges(before,after,graph,afterGraph).filterNot{it.validAfter}.map{it.row}

/** Trial and commit run the same database-only write, including bill revisions and source links.
 * A savepoint lets a rejected change roll back independently inside an enclosing command transaction. */
internal suspend fun <T> LedgerRepository.checkDeclarationWrite(before:BookSnapshot,graph:FinancialGraph?=null,
    accept:(List<StatementNoActivityEntity>)->Boolean,write:suspend ()->T):T? {
    val bookId=before.book.id
    if(db.fileWorkflowDao().noActivity(bookId).first().isEmpty())return if(accept(emptyList()))write() else null
    val previous=graph ?: requireNotNull(db.financialDao().graph(bookId).first())
    val sql=db.openHelper.writableDatabase
    sql.execSQL("SAVEPOINT declaration_impact")
    var retain=false
    try {
        val result=write()
        val next=snapshot(before.book).first()
        val nextGraph=requireNotNull(db.financialDao().graph(bookId).first())
        retain=accept(affectedDeclarations(before,next,previous,nextGraph))
        return if(retain)result else null
    }finally{
        // The leading semicolon keeps Android SQLiteSession from treating ROLLBACK TO as an outer rollback.
        if(!retain)sql.execSQL(";ROLLBACK TO declaration_impact")
        sql.execSQL("RELEASE declaration_impact")
    }
}

internal suspend fun LedgerRepository.previewDeclarationWrite(before:BookSnapshot,graph:FinancialGraph?=null,
    write:suspend ()->Unit):List<StatementNoActivityEntity> {
    var affected=emptyList<StatementNoActivityEntity>()
    checkDeclarationWrite(before,graph,accept={affected=it;false},write=write)
    return affected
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
    mode:StatementDeclarationMode,seen:StatementDeclarationEvaluation,checked:Set<ManualStatementMember> = emptySet()):StatementDeclarationResult=db.withTransaction {
    val fresh=readDeclaration(bookId,accountId,from,to)
    val manual=if(mode==StatementDeclarationMode.MANUAL)ManualStatementSnapshot(1,fresh.postings.map{it.member()}) else null
    if(fresh!=seen || !fresh.eligible(mode) || manual!=null && checked!=manual.members.toSet())return@withTransaction StatementDeclarationResult.Review(fresh)
    // Keep successive replacements distinguishable even with a millisecond clock.
    val time=maxOf(clock.millis(), (fresh.previous?.confirmedAt ?: -1L)+1L, fresh.sourceTimes.values.maxOrNull() ?: 0L)
    val row=StatementNoActivityEntity(bookId,accountId,from,to,time,mode.name,manual?.let{Json.encodeToString(it)})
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

internal suspend fun LedgerRepository.withdrawStatementDeclaration(seen:StatementNoActivityEntity)=db.withTransaction {
    val files=db.fileWorkflowDao()
    require(files.noActivity(seen.bookId).first().singleOrNull{it.accountId==seen.accountId && it.from==seen.from}==seen){
        "声明已变化，请重新打开历史核对 / 確認内容が変わりました。照合履歴を開き直してください"
    }
    files.deleteNoActivity(seen.bookId,seen.accountId,seen.from)
}

/** Call after duplicate detection on insert, or before deleting the original, inside its transaction. */
internal suspend fun LedgerRepository.revokeDeclarationsForSource(batch:StatementBatchEntity,deleting:Boolean) {
    val files=db.fileWorkflowDao()
    val candidates=files.noActivity(batch.bookId).first().filter{it.accountId==batch.accountId && it.confirmedAt>=batch.createdAt}
    if(candidates.isEmpty())return
    val snapshot=snapshot(requireNotNull(dao.book(batch.bookId))).first()
    val dates=SourceDates(FileProtocols.statement(batch.originalJson),snapshot.accounts.single{it.id==batch.accountId},snapshot.cardRules,batch.links().ignoredRows)
    for(row in candidates) {
        val affected=if(deleting)dates.hasItems(row.from,row.to) else dates.changesList(row.from,row.to)
        if(affected)files.deleteNoActivity(row.bookId,row.accountId,row.from)
    }
}

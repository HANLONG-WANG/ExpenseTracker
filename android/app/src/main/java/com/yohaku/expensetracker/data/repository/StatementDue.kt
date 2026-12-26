package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.reconcile.covers
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.YearMonth

internal data class StatementPeriodTarget(val bookId:String,val accountId:String,val from:String?=null,val to:String?=null,val focusPosting:String?=null)
internal data class StatementTaskLocation(val account:StatementPeriodTarget,val coverage:String?)

// A range is evidence for one cycle only when both ends fit. A payment month alone on
// a card is ambiguous: callers can be asking about a debit month or an original period.
internal fun CloudTaskEntity.statementLocation(s:BookSnapshot):StatementTaskLocation? {
    if(type!="statement" || bookId!=s.book.id)return null
    val account=s.accounts.find{it.id==accountId} ?: return null
    val target=statementTarget()?.takeIf{it.bookId==bookId && it.accountId==account.id}
    val from=target?.from
    val to=target?.to
    val cycles=statementCycles(account,s.cardRules)
    val cycle=when {
        target==null || account.type !in setOf("BANK","CREDIT")->null
        from!=null && to!=null->cycles.takeWhile{it.start.toString()<=from}.lastOrNull()?.takeIf{from<=to && to<=it.end.toString()}
        from!=null || to!=null->null
        target.paymentDate!=null && account.type=="CREDIT"->cycles.takeWhile{it.start.toString()<=target.paymentDate}
            .filter{it.paymentDate?.toString()==target.paymentDate}.singleOrNull()
        target.month!=null && account.type=="BANK"->cycles.takeWhile{it.start.toString().take(7)<=target.month}
            .firstOrNull{it.closingMonth.toString()==target.month}
        else->null
    }
    val coverage=if(from!=null && to!=null)if(from==to)from else "$from — $to" else target?.month
    return StatementTaskLocation(StatementPeriodTarget(bookId,account.id,cycle?.start?.toString(),cycle?.end?.toString()),coverage)
}

internal fun List<CloudTaskView>.statementLocations(snapshot:BookSnapshot)=filter{
    it.phase!=CloudPhase.ARCHIVED && it.task.remoteStatus!="archived"
}.mapNotNull{view->view.task.statementLocation(snapshot)?.let{view to it}}

const val STATEMENT_DUE_DELAY_DAYS=2L

internal data class StatementCycle(val start:LocalDate,val end:LocalDate,val closingMonth:YearMonth,val paymentDate:LocalDate?)
internal fun statementCycles(account:AccountEntity,rules:List<FinancialRuleEntity>)=sequence {
    var start=LocalDate.parse(account.openingDate)
    while(true) {
        val billing=if(account.type=="CREDIT")cardBilling(rules,account.id,start) else null
        val dates=billing?.let{billingDates(start,it)}
        val end=when {
            dates==null -> YearMonth.from(start).atEndOfMonth()
            billing.closingDayInCurrentBill==true -> dates.closingDate
            else -> dates.closingDate.minusDays(1)
        }
        yield(StatementCycle(start,end,YearMonth.from(dates?.closingDate ?: end),dates?.paymentDate))
        start=end.plusDays(1)
    }
}

private fun cardBilling(rules:List<FinancialRuleEntity>,accountId:String,start:LocalDate)=
    rules.cardBillings(accountId,start.toString()).firstOrNull{it.issues().isEmpty()}

internal enum class StatementPeriodStatus { SKIPPED, PENDING, MISSING, COMPLETE }
internal enum class StatementGapReason { NO_FILE, PARTIAL, ISSUES }
internal data class StatementGap(val from:LocalDate,val to:LocalDate,val reason:StatementGapReason,val batchId:String?=null)
internal data class StatementTodos(val rows:List<StatementRowKey>,val components:List<DeclarationComponent>,
    val postings:List<DeclarationPosting>,val issues:List<StatementIssue>) {
    val independent=components.filterNot{c->c.source.row_id?.let{StatementRowKey(c.batchId,it)} in rows}
    val count get()=rows.size+independent.size+postings.size+issues.size
    val empty get()=rows.isEmpty() && components.isEmpty() && postings.isEmpty() && issues.isEmpty()
}
internal fun List<StatementDeclarationStatus>.manuallyChecked()=filter{it.valid && it.mode==StatementDeclarationMode.MANUAL}
    .flatMap{it.evaluation.postings}.map{it.posting.id}.toSet()

internal data class StatementDuePeriod(val accountId:String,val start:LocalDate,val end:LocalDate,val card:Boolean,
    val paymentDate:LocalDate?,val status:StatementPeriodStatus,val gaps:List<StatementGap>,val todos:StatementTodos,
    val evaluation:StatementDeclarationEvaluation,val batches:List<StatementReviewProjection>,val history:List<StatementDeclarationStatus>,
    val skip:StatementReviewSkipEntity?,val balanceDifferences:List<BalanceGap>,val cardDues:List<BalanceGap>,
    val cardRequest:FinancialRequestEntity?,val started:Boolean,val ended:Boolean,val closed:Boolean,
    val originalsCoverWhole:Boolean,val cloudTask:CloudTaskView?)

internal val StatementDuePeriod.availableFrom get()=end.plusDays(STATEMENT_DUE_DELAY_DAYS)
internal val StatementDuePeriod.unfinished get()=closed && status in setOf(StatementPeriodStatus.MISSING,StatementPeriodStatus.PENDING)
internal val StatementDuePeriod.unchecked get()=closed && status==StatementPeriodStatus.MISSING && skip==null && batches.isEmpty() && history.isEmpty()

private data class Coverage(val from:LocalDate,val to:LocalDate,val reason:StatementGapReason?,val batchId:String?=null)

/** Boundaries, not individual days. Reliable coverage wins even if another document has an issue there. */
private fun statementGaps(start:LocalDate,end:LocalDate,coverage:List<Coverage>):List<StatementGap> {
    val boundaries=sortedSetOf(start,end.plusDays(1))
    for(source in coverage) {
        boundaries+=maxOf(source.from,start)
        boundaries+=minOf(source.to,end).plusDays(1)
    }
    val gaps=mutableListOf<StatementGap>()
    for((from,until) in boundaries.zipWithNext()) {
        val sources=coverage.filter{from in it.from..it.to}
        if(sources.any{it.reason==null})continue
        val reason=when {
            sources.any{it.reason==StatementGapReason.ISSUES} -> StatementGapReason.ISSUES
            sources.isNotEmpty() -> StatementGapReason.PARTIAL
            else -> StatementGapReason.NO_FILE
        }
        val to=until.minusDays(1)
        val batchId=sources.mapNotNull{it.batchId}.distinct().singleOrNull()
        val last=gaps.lastOrNull()
        if(last?.reason==reason && last.batchId==batchId && last.to.plusDays(1)==from)gaps[gaps.lastIndex]=last.copy(to=to)
        else gaps+=StatementGap(from,to,reason,batchId)
    }
    return gaps
}

/** Historical cycles are available independently of reminder settings. */
internal fun StatementEvidence.statementPeriods(today:LocalDate,skips:List<StatementReviewSkipEntity>)=
    statementPeriods(today,skips,null,null)

internal fun StatementEvidence.statementPeriods(today:LocalDate,skips:List<StatementReviewSkipEntity>,
    requestedAccount:String?,requestedEnd:String?,locations:List<Pair<CloudTaskView,StatementTaskLocation>> = emptyList()):List<StatementDuePeriod> {
    val taskEnds=locations.map{it.second.account}.filter{it.to!=null}.groupBy{it.accountId}
        .mapValues{(_,targets)->targets.map{requireNotNull(it.to)}.toSet()}
    val activeTasks=locations.filter{it.first.phase !in setOf(CloudPhase.IMPORTED,CloudPhase.ARCHIVED)}
        .groupBy({it.second.account},{it.first}).mapValues{(_,tasks)->
            tasks.minWith(compareBy<CloudTaskView>{when {
                it.phase==CloudPhase.NEEDS_INFO->0
                // One the site no longer has must not hide the one sent in its place.
                it.task.missing->4
                it.claimable!=null->1
                it.phase in setOf(CloudPhase.BLOCKED,CloudPhase.PREPARING,CloudPhase.UPLOADING)->2
                else->3
            }}.thenByDescending{it.task.createdAt})
        }
    val skipByEnd=skips.associateBy{it.accountId to it.periodEnd}
    val files=reviews.groupBy{it.file.account_id}
    val history=statuses.groupBy{it.row.accountId}
    return snapshot.accounts.filter{(it.active || it.id in taskEnds) && it.type in setOf("BANK","CREDIT")}.flatMap{account->
        val closedThrough=today.minusDays(STATEMENT_DUE_DELAY_DAYS)
        val requested=requestedEnd?.takeIf{account.id==requestedAccount}?.let(LocalDate::parse)
        val ends=taskEnds[account.id].orEmpty()
        val limit=maxOf(closedThrough,requested ?: closedThrough,ends.maxOrNull()?.let(LocalDate::parse) ?: closedThrough)
        statementCycles(account,snapshot.cardRules).takeWhile{it.end<=limit}
            .filter{account.active && it.end<=closedThrough || it.end==requested || it.end.toString() in ends}.map{cycle->
            val from=cycle.start.toString()
            val to=cycle.end.toString()
            val facts=evaluateStatementDeclaration(account.id,from,to)
            val accountFiles=files[account.id].orEmpty()
            val windows=accountFiles.filter{it.file.from<=to && it.file.to>=from}
            val declarations=history[account.id].orEmpty().filter{it.row.from<=to && it.row.to>=from}
            val originals=windows.map{p->
                val file=p.file
                val reason=when {
                    file.issues.isNotEmpty() -> StatementGapReason.ISSUES
                    !file.complete -> StatementGapReason.PARTIAL
                    else -> null
                }
                Coverage(LocalDate.parse(file.from),LocalDate.parse(file.to),reason,p.batch.id)
            }
            val coverage=originals+declarations.filter{it.valid}.map{Coverage(LocalDate.parse(it.row.from),LocalDate.parse(it.row.to),null)}
            // A dated standalone component can refer to an earlier cycle than its enclosing file.
            val independent=facts.components.filter{it.source.row_id==null}
            val componentWindows=independent.map{Coverage(LocalDate.parse(it.dates.start),LocalDate.parse(it.dates.endInclusive),StatementGapReason.PARTIAL,it.batchId)}
            val gaps=statementGaps(cycle.start,cycle.end,coverage+componentWindows)
            val componentBatchIds=independent.map{it.batchId}.toSet()
            val sources=(windows+accountFiles.filter{it.batch.id in componentBatchIds}).distinctBy{it.batch.id}
            // In an uncovered window an unexplained posting is a declaration conflict, not a missing original row.
            val manuallyChecked=declarations.manuallyChecked()
            val pendingPosts=facts.conflicts.filter { p->
                // The same coverage as on the original's own page: another cycle's document never proves this one incomplete.
                val covered=accountFiles.any{it.file.complete&&it.file.issues.isEmpty()&&
                        it.file.covers(if(it.file.date_basis=="posted_date")p.posting.date else p.date,p.billingMonth,p.carriedTo!=null,it.file.statedClosingMonth(snapshot.cardRules).takeIf{account.type=="CREDIT"})} ||
                    declarations.any{it.valid && p.periodDate in it.row.from..it.row.to}
                p.posting.id !in manuallyChecked && (!p.posting.confirmed || p.explainedBy==null) && covered
            }
            val todos=StatementTodos(facts.rows.filterNot{it.resolved}.map{it.key},facts.components.filterNot{it.resolved},
                pendingPosts,facts.issues)
            val skip=skipByEnd[account.id to to]
            val status=when {
                skip!=null -> StatementPeriodStatus.SKIPPED
                !todos.empty -> StatementPeriodStatus.PENDING
                gaps.isNotEmpty() -> StatementPeriodStatus.MISSING
                else -> StatementPeriodStatus.COMPLETE
            }
            val readings=balances[account.id]
            val batchReadings=accountFiles.flatMap{p->
                val originalPeriod=p.file.closingMonth(snapshot.cardRules)
                readings?.batches?.get(p.batch.id)?.readings.orEmpty().filter{r->
                    if(r.basis==BalanceBasis.DUE && originalPeriod!=null)originalPeriod==cycle.closingMonth.toString()
                    else r.date in from..to
                }
                    .map{BalanceGap(it,p.batch.id,p.file.source)}
            }
            val notes=readings?.observations.orEmpty().filter{it.second.date in from..to}.map{(note,r)->BalanceGap(r,null,note.source)}
            val (due,balancesInPeriod)=(batchReadings+notes).partition{it.reading.basis==BalanceBasis.DUE}
            val differences=balancesInPeriod.filter{it.reading.difference?.signum()?.let{n->n!=0}==true}
            StatementDuePeriod(account.id,cycle.start,cycle.end,account.type=="CREDIT",cycle.paymentDate,status,gaps,todos,
                facts,sources,declarations,skip,differences,due,
                currentRequests[account.id to cycle.closingMonth.toString()],cycle.start<=today,cycle.end<today,cycle.end<=closedThrough,
                statementGaps(cycle.start,cycle.end,originals.filter{it.reason==null}).isEmpty(),
                activeTasks[StatementPeriodTarget(snapshot.book.id,account.id,from,to)])
        }.toList()
    }.sortedByDescending{it.end}
}

internal fun StatementEvidence.homeStatementPeriods(today:LocalDate,skips:List<StatementReviewSkipEntity>):List<StatementDuePeriod> {
    return homeStatementPeriods(statementPeriods(today,skips))
}

internal fun StatementEvidence.homeStatementPeriods(periods:List<StatementDuePeriod>):List<StatementDuePeriod> {
    val reminders=snapshot.accounts.filter{it.statementReminderEnabled}.map{it.id}.toSet()
    return periods.filter{it.accountId in reminders && it.unfinished}
}

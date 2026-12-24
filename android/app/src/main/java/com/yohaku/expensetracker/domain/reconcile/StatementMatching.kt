package com.yohaku.expensetracker.domain.reconcile

import com.yohaku.expensetracker.data.files.StatementFile
import com.yohaku.expensetracker.data.files.StatementRow
import java.math.BigDecimal
import java.text.Normalizer
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** A real confirmed account posting, not an original foreign amount or a forecast. */
data class ReconcilePosting(
    val bookId: String, val accountId: String, val postingId: String, val eventId: String,
    val currency: String, val amount: BigDecimal, val direction: String,
    val postedDate: String, val occurredDate: String,
    val merchant:String="", val kind:String?=null,val paymentMethod:String?=null,val periods:Int?=null,
    val billingMonth:String?=null,val credit:Boolean=false,val revision:Int?=null,
    /** The billing month was set explicitly to a period other than the one its date gives. */
    val carried:Boolean=false,
)
data class StatementMatch(val rowId: String, val postingId: String)
data class StatementDifference(val rowId: String, val candidatePostingIds: List<String>)
data class StatementMatchingResult(
    val exact: List<StatementMatch>, val statementOnly: List<String>,
    val differences: List<StatementDifference>, val ledgerOnly: List<String>,
    val uncovered: List<String>,
)

fun StatementFile.postingDate(p:ReconcilePosting)=if(date_basis=="posted_date")p.postedDate else p.occurredDate
fun StatementFile.dayDifference(row:StatementRow,p:ReconcilePosting)=ChronoUnit.DAYS.between(LocalDate.parse(row.date),LocalDate.parse(postingDate(p)))
fun StatementFile.rowComponents(row:StatementRow)=statement_info?.components.orEmpty().filter{it.row_id==row.row_id}
fun StatementFile.periodComponent(row:StatementRow):Boolean {
    if((row.payment?.installment_number?:1)>1)return true
    val parts=rowComponents(row)
    return parts.isNotEmpty()&&parts.all{it.kind in setOf("carryover","interest","fee","revolving") ||
        it.kind=="installment" && it.payment?.installment_number!=1}
}
fun StatementFile.paymentConflict(row:StatementRow,p:ReconcilePosting):Boolean {
    val payments=listOfNotNull(row.payment)+rowComponents(row).mapNotNull{it.payment}
    return payments.any{it.method!=null&&it.method!=p.paymentMethod || it.installment_count!=null&&it.installment_count!=p.periods}
}
/** Whether this file speaks for a card purchase. A carried one belongs to its billing month wherever its date falls;
 * the others need the file's own date range, because several files can split one cycle. */
fun StatementFile.covers(date:String,month:String?,carried:Boolean,billingMonth:String?)=when {
    billingMonth==null || month==null -> date in from..to
    carried -> month==billingMonth
    else -> month==billingMonth && date in from..to
}
/** The original decides a card purchase's period, so a match is not limited to the ledger's predicted billing month. */
fun StatementFile.consistent(row:StatementRow,p:ReconcilePosting):Boolean {
    return (row.event_hint==null || p.kind==null || row.event_hint==p.kind) && !periodComponent(row) && !paymentConflict(row,p) &&
        (row.occurred_date==null || row.occurred_date==p.occurredDate) && (row.posted_date==null || row.posted_date==p.postedDate)
}

private fun comparableName(text:String)=Normalizer.normalize(text,Normalizer.Form.NFKC).lowercase().filter(Char::isLetterOrDigit)
/** 0..1: the same name, one inside the other, or shared letter pairs. Below half the overlap says nothing and counts as 0. */
fun nameSimilarity(left:String,right:String):Double {
    val a=comparableName(left);val b=comparableName(right)
    if(a.isEmpty()||b.isEmpty())return 0.0
    if(a==b)return 1.0
    if(minOf(a.length,b.length)>=2 && (a in b||b in a))return .9
    val x=a.windowed(2).toSet();val y=b.windowed(2).toSet()
    if(x.isEmpty()||y.isEmpty())return 0.0
    return (2.0*(x intersect y).size/(x.size+y.size)).takeIf{it>=.5}?:0.0
}

/** Compatibility determines the searchable list. Four days is a ranking preference, then the closer name wins.
 * [merchant] is what this wording was filed under before. Ranking never links anything. */
fun StatementFile.rankedCandidates(row:StatementRow,postings:List<ReconcilePosting>,openingDate:String?=null,merchant:String?=null):List<ReconcilePosting> {
    val amount=row.settlement.amount.toBigDecimal()
    val candidates=postings.filter{it.bookId==book_id&&it.accountId==account_id&&it.currency==row.settlement.currency&&it.direction==row.direction}
    val days=candidates.associate{it.postingId to abs(dayDifference(row,it))}
    fun priority(p:ReconcilePosting):Int {
        val daysApart=days.getValue(p.postingId)
        val sameAmount=p.amount.compareTo(amount)==0
        return when {
            sameAmount&&daysApart<=4->0
            daysApart==0L->1
            sameAmount->2
            daysApart<=4->3
            else->4
        }
    }
    val plausible=if(openingDate!=null && row.date<openingDate)candidates.filter{
        postingDate(it)<openingDate || days.getValue(it.postingId)<=4 || it.merchant.isNotBlank() && it.merchant.equals(row.summary.trim(),true)
    }else candidates
    val names=plausible.associate{it.postingId to maxOf(nameSimilarity(row.summary,it.merchant),merchant?.let{known->nameSimilarity(known,it.merchant)}?:0.0)}
    return plausible.sortedWith(compareBy<ReconcilePosting>(::priority).thenByDescending{names.getValue(it.postingId)}.thenBy{days.getValue(it.postingId)}
        .thenBy{(it.amount-amount).abs()}.thenBy{it.postingId})
}

/** A free record that fits a linked row better by name than the record it is linked to. Offered as a relink; never applied by itself. */
fun StatementFile.closerCandidate(row:StatementRow,current:ReconcilePosting,free:List<ReconcilePosting>,merchant:String?=null):ReconcilePosting? {
    fun fit(p:ReconcilePosting)=maxOf(nameSimilarity(row.summary,p.merchant),merchant?.let{nameSimilarity(it,p.merchant)}?:0.0)
    return rankedCandidates(row,free.filter{it.amount.compareTo(row.settlement.amount.toBigDecimal())==0 && abs(dayDifference(row,it))<=4 && fit(it)>fit(current)},merchant=merchant).firstOrNull()
}

/** One row occupies one posting globally. Caller supplies postings occupied by other batches.
 * Only this file's account defines coverage. No cross-account inference. [billingMonth] is the card original's
 * proven closing month, see [covers].
 */
fun matchStatement(file: StatementFile, postings: List<ReconcilePosting>,
    occupiedPostingIds: Set<String> = emptySet(), contestedExact:Set<String> = emptySet(), openingDate:String?=null,
    billingMonth:String?=null): StatementMatchingResult {
    val scoped = postings.filter { it.bookId == file.book_id && it.accountId == file.account_id && it.currency == file.account_currency }
    fun date(p: ReconcilePosting) = if (file.date_basis == "posted_date") p.postedDate else p.occurredDate
    val available = scoped.filter { it.postingId !in occupiedPostingIds }.sortedBy { it.postingId }
    val used = occupiedPostingIds.toMutableSet()
    val exact = mutableListOf<StatementMatch>()
    val remaining = mutableListOf<com.yohaku.expensetracker.data.files.StatementRow>()
    // Allocate exact matches first: a loose candidate must never consume another row's exact match.
    fun key(date:String,direction:String,amount:BigDecimal)=Triple(date,direction,amount.stripTrailingZeros())
    val exactPostings=available.groupBy{key(date(it),it.direction,it.amount)}
    val rowCounts=file.rows.filterNot(file::periodComponent).groupingBy{key(it.date,it.direction,it.settlement.amount.toBigDecimal())}.eachCount()
    file.rows.forEach { row ->
        if(file.periodComponent(row))return@forEach
        val identity=key(row.date,row.direction,row.settlement.amount.toBigDecimal())
        val p=exactPostings[identity]?.singleOrNull()
        val competingRows=rowCounts.getValue(identity)
        if (p == null || competingRows>1 || p.postingId in contestedExact || !file.consistent(row,p)) remaining += row else { used += p.postingId; exact += StatementMatch(row.row_id, p.postingId) }
    }
    val differences = mutableListOf<StatementDifference>()
    val statementOnly = mutableListOf<String>()
    remaining.forEach { row ->
        val candidates = file.rankedCandidates(row,available.filter{it.postingId !in used &&
            (date(it)==row.date || it.amount.compareTo(row.settlement.amount.toBigDecimal())==0 ||
                it.merchant.isNotBlank() && it.merchant.equals(row.summary.trim(),ignoreCase=true))},openingDate)
        if (candidates.isEmpty()) statementOnly += row.row_id
        else differences += StatementDifference(row.row_id, candidates.map { it.postingId })
    }
    val unmatched = scoped.filter { it.postingId !in used }
    val ambiguous=differences.flatMap{it.candidatePostingIds}.toSet()
    val covered = unmatched.filter { file.covers(date(it),it.billingMonth.takeIf{_->it.credit},it.carried,billingMonth) && file.complete && file.issues.isEmpty() && it.postingId !in ambiguous }
    return StatementMatchingResult(exact, statementOnly, differences, covered.map { it.postingId },
        unmatched.filter { it !in covered && (!file.complete || file.issues.isNotEmpty() || it.postingId !in ambiguous) }.map { it.postingId })
}

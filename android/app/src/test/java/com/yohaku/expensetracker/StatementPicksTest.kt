package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.reconcile.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class StatementPicksTest {
    // Files are validated, so every id is a stable UUID made from a readable name.
    private val names=mutableMapOf<String,String>()
    private fun uid(name:String)=UUID.nameUUIDFromBytes(name.toByteArray()).toString().also{names[it]=name}
    private val book=BookEntity(uid("b"),"生活","JPY","2026-11-01")
    private val card=AccountEntity(book.id,uid("card"),"card","CREDIT","JPY",50_000,"2026-11-01")
    private fun row(id:String,date:String,amount:String,summary:String="店",posted:String?=null)=StatementRow(uid(id),date,"out",FileMoney("JPY",amount),summary,posted_date=posted)
    private fun file(id:String,vararg rows:StatementRow)=StatementFile("yohaku.statement",1,uid(id),book.id,card.id,"JPY","2026-10-16","2026-11-15","occurred_date",true,"test",rows=rows.toList(),issues=emptyList())
    private fun batch(file:StatementFile,links:StatementLinks=StatementLinks())=StatementBatchEntity(book.id,file.file_id,card.id,file.file_id,FileProtocols.json.encodeToString(file),0L,links.stored())
    private fun ledger(vararg entries:Triple<String,String,Long>,merchants:Map<String,String> = emptyMap())=BookSnapshot(book,listOf(card),emptyList(),
        entries.map{(id,date,amount)->EventEntity(book.id,id,"EXPENSE",card.id,null,amount,"JPY",amount,date,merchants[id].orEmpty(),"")},
        entries.map{(id,date,amount)->PostingEntity(book.id,"p-$id",id,card.id,amount,"JPY",date)},null)
    private fun BookSnapshot.review(vararg batches:StatementBatchEntity,decisions:List<StatementDecisionEntity> = emptyList())=reviewStatements(batches.toList(),decisions)

    @Test fun onlyOneToOneIdenticalPairsAreOffered() {
        // A booking date the ledger only guessed keeps the pair from matching by itself, but does not contradict it.
        val f=file("f",row("ok","2026-11-03","758",posted="2026-11-05"),
            row("twin1","2026-11-04","1000",posted="2026-11-06"),row("twin2","2026-11-04","1000",posted="2026-11-06"),
            row("two","2026-11-07","500",posted="2026-11-08"),row("near","2026-11-09","300",posted="2026-11-10"))
        val s=ledger(Triple("ok","2026-11-03",758L),Triple("ok-later","2026-11-08",758L),Triple("twin","2026-11-04",1000L),
            Triple("two-a","2026-11-07",500L),Triple("two-b","2026-11-07",500L),Triple("near","2026-11-10",300L))
        val reviews=s.review(batch(f))
        assertTrue(reviews.single().result.exact.isEmpty())
        assertEquals(listOf(StatementAction.Associate(uid("ok"),"p-ok")),reviews.identicalPairs(uid("f"),s.reconciliationPostings()))
        // The same purchase listed by a second original is a conflict, not a pair.
        val other=file("g",row("again","2026-11-03","758",posted="2026-11-06"))
        assertTrue(s.review(batch(f),batch(other)).identicalPairs(uid("f"),s.reconciliationPostings()).isEmpty())
        // A record that already belongs to another row is not offered.
        val fact=FileProtocols.json.encodeToString(s.reconciliationPostings().single{it.postingId=="p-ok"}.reviewFact())
        val linked=StatementDecisionEntity(book.id,uid("f"),uid("near"),"p-ok",fact,"",0L)
        assertTrue(s.review(batch(f),decisions=listOf(linked)).identicalPairs(uid("f"),s.reconciliationPostings()).isEmpty())
    }

    @Test fun openingMarksCoverUnlinkedPurchasesBeforeTheOpeningDayOnly() {
        val f=file("f",row("before","2026-10-20","900"),row("last","2026-10-31","70"),row("day","2026-11-01","80"),row("marked","2026-10-21","60"),
            row("wrong","2026-10-22","50"),row("too-big","2026-10-23","60000"))
        val s=ledger()
        val evidence=card.openingEvidence(f,f.rows.single{it.row_id==uid("marked")})!!
        val review=s.review(batch(f,StatementLinks(openingRows=mapOf(uid("marked") to evidence),ignoredRows=setOf(uid("wrong"))))).single()
        assertEquals(listOf("before","last"),review.openingMarks(card).map{names[it.rowId]})
    }

    @Test fun ignoredRowsLeaveMatchingCountsAndCoverageUntilRestored() {
        val f=file("f",row("real","2026-11-02","127","セブン"),row("misread","2026-11-04","127","セブン"))
        val s=ledger(Triple("seven","2026-11-02",127L))
        val before=s.review(batch(f)).single()
        assertEquals(1,StatementReviewRows(before,null).pending)
        val stored=batch(f,StatementLinks(ignoredRows=setOf(uid("misread"))))
        assertEquals(setOf(uid("misread")),stored.links().ignoredRows)
        val review=s.review(stored).single()
        assertEquals(listOf(uid("real")),review.rows.map{it.row_id});assertEquals(2,review.file.rows.size)
        assertEquals(listOf(uid("real")),review.result.exact.map{it.rowId})
        assertTrue(review.result.statementOnly.isEmpty()&&review.result.differences.isEmpty())
        assertEquals(0,StatementReviewRows(review,null).pending)
        val evaluated=StatementEvidence(s,listOf(review),null,emptyList()).evaluateStatementDeclaration(card.id,"2026-11-01","2026-11-15")
        assertTrue(evaluated.eligible(StatementDeclarationMode.ALL_LISTED));assertEquals(1,evaluated.rows.size)
        assertThrows(IllegalArgumentException::class.java){stored.requireOpenRow(f,uid("misread"))}
        assertEquals(1,StatementReviewRows(s.review(stored.copy(componentLinksJson=stored.links().copy(ignoredRows=emptySet()).stored())).single(),null).pending)
    }

    @Test fun anOriginalWithOnlyIgnoredRowsLeavesAnEarlierDeclarationValid() {
        val f=file("f",row("misread","2026-11-04","127"),row("part","2026-11-05","300")).let{it.copy(statement_info=StatementInfo(
            components=listOf(StatementComponent("purchase",FileMoney("JPY","300"),uid("part")))))}
        val declared=StatementNoActivityEntity(book.id,card.id,"2026-11-01","2026-11-15",5L,StatementDeclarationMode.NO_ACTIVITY.name)
        fun valid(vararg ignored:String):Boolean {
            val later=batch(f,StatementLinks(ignoredRows=ignored.map(::uid).toSet())).copy(createdAt=10L)
            return StatementEvidence(ledger(),ledger().review(later),null,listOf(declared)).statuses.single().valid
        }
        assertTrue(valid("misread","part"))
        assertFalse(valid("misread"));assertFalse(valid("part"))
    }

    @Test fun closerNamesRankFirstAmongEquallyGoodCandidates() {
        val f=file("f",row("prime","2026-11-13","300","Amazonプライム会費"),row("gas","2026-11-13","300","ﾄｳｷﾖｳｶﾞｽ"))
        val s=ledger(Triple("lottery","2026-11-13",300L),Triple("amazon","2026-11-15",300L),Triple("tokyo","2026-11-16",300L),
            merchants=mapOf("lottery" to "宝くじ","amazon" to "Amazon プライム","tokyo" to "东京瓦斯"))
        fun ranked(row:String,merchant:String?=null)=f.rankedCandidates(f.rows.single{it.row_id==uid(row)},s.reconciliationPostings(),merchant=merchant).map{it.eventId}
        assertEquals(listOf("amazon","lottery","tokyo"),ranked("prime"))
        assertEquals("lottery",ranked("gas").first())
        assertEquals("tokyo",ranked("gas","东京瓦斯").first())
        // A row linked to the wrong neighbour gets the better name offered; the right link gets nothing.
        val posts=s.reconciliationPostings().associateBy{it.eventId}
        fun closer(linked:String)=f.closerCandidate(f.rows.first(),posts.getValue(linked),posts.values.filter{it.eventId!=linked})?.eventId
        assertEquals("amazon",closer("lottery"));assertNull(closer("amazon"))
        assertEquals(0.0,nameSimilarity("宝くじ","Amazonプライム会費"),0.0)
    }
}

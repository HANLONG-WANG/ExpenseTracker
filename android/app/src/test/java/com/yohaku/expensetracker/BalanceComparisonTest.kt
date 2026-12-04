package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.reconcile.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class BalanceComparisonTest {
    private val day="2026-10-10"
    private val bank=AccountEntity("b","a","Bank","BANK","JPY",1000,"2026-10-01")
    private val book=BookEntity("b","Book","JPY","2026-10-01")
    private fun money(n:Int)=FileMoney("JPY",n.toString())
    private fun posting(id:String,n:Long)=PostingEntity("b",id,id,"a",n,"JPY",day)
    private fun snapshot(vararg postings:PostingEntity,account:AccountEntity=bank)=BookSnapshot(book,listOf(account),emptyList(),
        postings.map{EventEntity("b",it.id,"EXPENSE",account.id,null,100,"JPY",100,it.date,it.id,"")},postings.toList(),null)
    private fun row(id:String,n:Int,time:String?=null,after:Int?=null)=StatementRow(id,day,"out",money(n),id,
        occurred_at=time?.let{"${day}T${it}:00+09:00"},balance_after=after?.let(::money))
    private fun file(rows:List<StatementRow>,opening:Int?,close:Int)=StatementFile("yohaku.statement",1,"f","b","a","JPY",
        day,day,"occurred_date",true,"original",emptyList(),rows,opening_balance=opening?.let{StatementBalance(day,money(it))},
        closing_balance=StatementBalance(day,money(close)))
    private fun trace(s:BookSnapshot,file:StatementFile,links:List<StatementMatch>,notes:List<BalanceObservationEntity> = emptyList()):AccountBalances {
        val projection=StatementReviewProjection(StatementBatchEntity("b","f","a","","",0),file,
            StatementMatchingResult(links,emptyList(),emptyList(),emptyList(),emptyList()),emptyList())
        return s.compareBalances(listOf(projection),notes).getValue("a")
    }
    private val links=listOf(StatementMatch("first","p"),StatementMatch("second","q"))

    @Test fun sameDayUsesOrderedPostingsAndUnknownOrderOnlyIdentifiesInterval() {
        val s=snapshot(posting("p",-100),posting("q",-180))
        val first=row("first",100,"09:00")
        val second=row("second",200,"12:00",700)
        val f=file(listOf(second,first),1000,700)
        val known=trace(s,f,links).batches.getValue("f")
        assertEquals("second",known.firstRow!!.rowId)
        assertEquals(720.toBigInteger(),known.firstRow!!.ledger)
        assertEquals(900.toBigInteger(),known.readings.single{it.rowId=="first"}.ledger)
        assertNull(known.interval)
        val unknown=f.copy(rows=f.rows.map{it.copy(occurred_at=null)})
        val uncertain=trace(s,unknown,links)
        assertNull(uncertain.batches.getValue("f").firstRow)
        assertEquals(day to day,uncertain.batches.getValue("f").interval)
        assertEquals((-20).toBigInteger(),uncertain.gap!!.reading.difference)
        assertNull(uncertain.suggestedOpening)
    }

    @Test fun openingRequiresContinuousEqualMovementsAfterBookStartAndActualAnchor() {
        val s=snapshot(posting("p",-100),posting("q",-200))
        val f=file(listOf(row("second",200,"12:00",650),row("first",100,"09:00",850)),null,650)
        val good=trace(s,f,links)
        assertEquals(950L,good.suggestedOpening)
        assertNull(good.batches.getValue("f").firstRow)
        assertEquals((-50).toBigInteger(),good.gap!!.reading.difference)
        assertEquals(700L,s.cashTimeline(null,LocalDate.parse(day),LocalDate.parse(day)).openings.single().actualMinor)
        assertNull(trace(s,f.copy(complete=false),links).suggestedOpening)
        assertNull(trace(s,f.copy(issues=listOf("page 2 missing")),links).suggestedOpening)
        assertNull(trace(s,f,links.take(1)).suggestedOpening)
        assertNull(trace(s,f.copy(rows=f.rows.map{it.copy(balance_after=null)}),links).suggestedOpening)
        assertNull(trace(s.copy(book=book.copy(startDate=day)),f,links).suggestedOpening)
        val changed=trace(s.copy(accounts=listOf(bank.copy(openingMinor=950))),f,links)
        assertNull(changed.gap)
        assertNull(changed.suggestedOpening)
    }

    @Test fun priorDayCarryIncludesItsPostingsAndAFileGapBlocksBackwardProof() {
        val previous="2026-10-09"
        val s=snapshot(posting("previous",-50).copy(date=previous),posting("p",-100),posting("q",-200))
        val f=file(listOf(row("first",100,after=800),row("second",200,after=600)),null,600)
            .copy(opening_balance=StatementBalance(previous,money(900)))
        val trace=trace(s,f,links)
        val carried=trace.batches.getValue("f").readings.first()
        assertEquals(ReadingPoint.CLOSE,carried.point)
        assertEquals(950.toBigInteger(),carried.ledger)
        assertEquals(950L,trace.suggestedOpening)
        fun candidate(priorDate:String):AccountBalances {
            val earlier=f.copy(file_id="earlier",from=priorDate,to=priorDate,opening_balance=null,closing_balance=null,
                rows=listOf(row("other",50).copy(date=priorDate)))
            fun review(file:StatementFile,pairs:List<StatementMatch>)=StatementReviewProjection(
                StatementBatchEntity("b",file.file_id,"a","","",0),file,StatementMatchingResult(pairs,emptyList(),emptyList(),emptyList(),emptyList()),emptyList())
            val posts=s.postings.map{if(it.id=="previous")it.copy(date=priorDate)else it}
            return s.copy(postings=posts).compareBalances(listOf(review(earlier,listOf(StatementMatch("other","previous"))),review(f,links)),emptyList()).getValue("a")
        }
        assertEquals(950L,candidate(previous).suggestedOpening)
        assertNull(candidate("2026-10-07").suggestedOpening)
    }

    @Test fun manualReadingsRecalculateAfterPostingAndCardPrincipalIsSeparateFromClaim() {
        val account=bank.copy(type="CREDIT",openingMinor=-200)
        val observation=BalanceObservationEntity("b","note","a",day,"CLOSE",null,"PRINCIPAL","JPY",-100,"Card app",1)
        val before=snapshot(account=account).compareBalances(emptyList(),listOf(observation)).getValue("a")
        assertEquals(100.toBigInteger(),before.gap!!.reading.difference)
        val s=snapshot(posting("p",100),account=account)
        val f=file(listOf(row("first",100,after=-100)),-200,-100).copy(statement_info=StatementInfo(total=money(80)))
        val after=trace(s,f,links.take(1),listOf(observation))
        assertNull(after.gap)
        val due=after.batches.getValue("f").readings.single{it.basis==BalanceBasis.DUE}
        assertEquals(80.toBigInteger(),due.source)
        assertNull(due.ledger)
        assertNull(s.compareBalances(emptyList(),listOf(observation.copy(point="TIME",time="10:00"))).getValue("a").observations.single().second.ledger)
    }
}

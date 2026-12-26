package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.reconcile.StatementMatchingResult
import org.junit.Assert.*
import org.junit.Test

class StatementMatchesTest {
    private fun expense(id:String,merchant:String,date:String,note:String="",amount:Long=1000)=EventEntity("b",id,"EXPENSE","card","food",amount,"JPY",amount,date,merchant,note)
    private fun row(summary:String,amount:String="1000",date:String="2026-10-05",direction:String="out")=StatementRow("r",date,direction,FileMoney("JPY",amount),summary)
    private val base=BookSnapshot(BookEntity("b","生活","JPY","2026-10-01"),emptyList(),emptyList(),emptyList(),emptyList(),null)

    @Test fun confirmedWordingsLeadToTheirMerchantAndNamesInsideThemAreOnlySuggestions() {
        val s=base.copy(events=listOf(expense("linked","东京瓦斯","2026-10-01"),expense("supplement","711","2026-10-02",note="TOKYO GAS"),expense("later","东京瓦斯","2026-10-03",note="ＦＡＭＩＬＹ")),
            merchants=listOf(MerchantEntity("b","gas","东京瓦斯"),MerchantEntity("b","seven","711"),MerchantEntity("b","cafe","Doutor"),MerchantEntity("b","cafe2","Doutor Coffee"),MerchantEntity("b","off","Suica",active=false)),
            eventMerchants=listOf(EventMerchantEntity("b","linked","gas"),EventMerchantEntity("b","supplement","seven"),EventMerchantEntity("b","later","gas")),
            storedPostings=listOf(PostingEntity("b","p","linked","card",-1000,"JPY","2026-10-01")))
        val file=StatementFile("yohaku.statement",1,"batch","b","card","JPY","2026-10-01","2026-10-31","posted_date",true,"card",emptyList(),listOf(row("TOKYO GAS")))
        val batch=StatementBatchEntity("b","batch","card","batch","",0)
        val saved=StatementDecisionEntity("b","batch","r","p","","",0)
        val fact=ReviewedPostingFact("b","card","p","linked","JPY","1000","out","2026-10-01","2026-10-01")
        val result=StatementMatchingResult(emptyList(),emptyList(),emptyList(),emptyList(),emptyList())
        fun aliases(active:Boolean)=s.statementMerchantAliases(listOf(StatementReviewProjection(batch,file,result,listOf(ReviewedStatementDifference(saved,fact,fact,active)))))
        assertTrue(aliases(false).isEmpty())
        val aliases=aliases(true)
        fun suggested(text:String)=s.suggestStatementMerchant(text,aliases)?.let{it.merchant.id to it.confirmed}
        assertEquals("gas" to true,suggested("tokyo gas"))
        assertNull(suggested("family"))
        assertEquals("cafe2" to false,suggested("DOUTOR COFFEE 渋谷"))
        assertNull(suggested("SUICA チャージ"));assertNull(suggested("不明"))
    }

    @Test fun billsAndTheirPaymentsFindEachOtherByAccountAmountAndDay() {
        val bill=OccurrenceEntity("b","rent","rule","2026-10-03","月额","card","food","JPY",1000,1000,false)
        val about=bill.copy(id="power",scheduledDate="2026-10-04",amountMinor=5000,baseMinor=5000,estimated=true)
        val s=base.copy(occurrences=listOf(bill,about),events=listOf(expense("far","A","2026-10-20"),expense("near","A","2026-10-05"),expense("power-paid","B","2026-10-06",amount=5600)))
        assertEquals("near",s.recordedPaymentFor(bill)?.id)
        assertEquals("power-paid",s.recordedPaymentFor(about)?.id)
        assertNull(s.copy(occurrences=listOf(bill,bill.copy(id="other",status="COMPLETED",eventId="near"))).recordedPaymentFor(bill))
        val two=s.copy(occurrences=listOf(bill,bill.copy(id="other",scheduledDate="2026-10-05")))
        assertEquals(listOf("other","rent"),two.occurrencesForStatementRow("card",row("月额")).map{it.id})
        assertTrue(s.occurrencesForStatementRow("bank",row("月额")).isEmpty())
        assertTrue(s.occurrencesForStatementRow("card",row("月额",direction="in")).isEmpty())
        assertTrue(s.occurrencesForStatementRow("card",row("月额",amount="1001")).isEmpty())
    }
}

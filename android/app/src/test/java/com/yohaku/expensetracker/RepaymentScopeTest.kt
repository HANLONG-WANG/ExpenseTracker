package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.EntryKind
import org.junit.Assert.*
import org.junit.Test

class RepaymentScopeTest {
    @Test fun entryAnchorsKeepDebitFactsAndExcludeOtherDates() {
        val x=CashProjectionFixture()
        val s=x.snapshot()
        val second=x.bill.copy(id="second")
        val later=x.bill.copy(id="later",confirmedDate="2026-11-20")
        val graph=x.graph.copy(bills=listOf(x.bill,second,later))
        val summary=s.financialAccountSummary(graph,x.card.id,x.due)
        val req=FinancialRequestEntity("b","r1","r",1,null,"card","2026-09","JPY",x.due,"bank","manual",500,"confirmed","gross",
            x.due+"T00:00:00+09:00","selected","{}",null)
        val funded=summary.copy(requests=listOf(RequestFunding(req,setOf(x.bill.id),500,true,false,false)))
        val items=s.repaymentTimelineItems(funded.cashRows,funded.requests,x.due)
        val debit=items.filter{it.scheduledDate==x.due}.debitAnchor()
        val source=StatementSupplementSeed("b","bank",StatementRow("line",x.due,"out",FileMoney("JPY","1300"),"引落"),
            EntryKind.REPAYMENT,x.due,x.due,batchId="source")
        val both=setOf("bill","second")
        data class Case(val anchor:RepaymentAnchor,val ids:Set<String>,val amount:Long?,val date:String?=x.due)
        for(test in listOf(
            Case(debit,both,1300),Case(RepaymentAnchor.Account,both,1300),Case(RepaymentAnchor.Date(x.due),both,1300),
            Case(RepaymentAnchor.Bill("bill"),both,1300),Case(RepaymentAnchor.Bill("later"),setOf("later"),800,"2026-11-20"),
            Case(RepaymentAnchor.Period("r",emptyList(),null,null),setOf("bill"),500),
            Case(RepaymentAnchor.Period("r",both.toList(),x.due,"bank"),both,1300),
            Case(RepaymentAnchor.Period(null,both.toList(),x.due,"bank"),both,1600),
            Case(RepaymentAnchor.Source(source),both,1300),
            Case(FinancialDraftContext("REPAY","card",repaymentAnchor=debit).repaymentTarget(),both,1300),
            Case(RepaymentAnchor.Contract("contract"),emptySet(),null,null),Case(RepaymentAnchor.Event("event"),emptySet(),null,null),
            Case(RepaymentAnchor.Unassigned,emptySet(),null,null)
        )){
            val scope=s.resolveRepaymentScope(test.anchor,funded,items)
            assertEquals(test.anchor.toString(),test.ids,scope.rows.map{it.bill.id}.toSet())
            assertEquals(test.amount,scope.suggestedMinor);assertEquals(test.date,scope.date)
            if(test.ids.isNotEmpty())assertEquals("bank",scope.payer)
            when(test.anchor){
                is RepaymentAnchor.Bill->assertEquals(if(test.anchor.id=="bill")debit else null,scope.resolvedAnchor)
                is RepaymentAnchor.Contract->assertEquals("contract",scope.contract)
                is RepaymentAnchor.Event->assertEquals("event",scope.event)
                is RepaymentAnchor.Source->assertEquals(source,scope.source)
                else->Unit
            }
        }
        val partial=x.pending(s,300).let{it.copy(repayments=it.repayments.map{p->p.copy(periodCreditMinor=300,periodPaymentDate=x.due)},repaymentAllocations=emptyList())}
        val reduced=partial.repaymentTimelineItems(summary.cashRows,emptyList(),x.due)
        val group=reduced.single{it.kind=="BILL_GROUP"}
        assertNull(group.planOrigin)
        val resolved=partial.resolveRepaymentScope(RepaymentAnchor.Bill("bill"),summary,reduced)
        assertEquals(listOf(group).debitAnchor(),resolved.resolvedAnchor)
        assertEquals(1300L,resolved.suggestedMinor)
        val unknown=items.filter{it.scheduledDate==x.due}.map{it.copy(accountId=null)}
        assertEquals(2,s.resolveRepaymentScope(unknown.debitAnchor(),funded,unknown).choices.size)
    }
}

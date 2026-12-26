package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PoolContractBalanceTest {
    private val book=BookEntity("b","帳簿","JPY","2026-11-01")
    private val loan=AccountEntity("b","loan","借入先","LOAN","JPY",28310,"2026-11-01")
    private fun contract(id:String,minor:Long,date:String,mode:String="CREDIT_LINE")=DebtContractEntity("b",id,loan.id,date,mode,"JPY",minor,date,id,"bank",minor,0,0,null,null,null,0)
    private val first=contract("first",157752,"2026-12-01")
    private fun borrowed(c:DebtContractEntity)=EventEntity("b",c.id,"BORROWING",loan.id,null,c.principalMinor,"JPY",0,c.date,"","") to
        PostingEntity("b","${c.id}:debt",c.id,loan.id,c.principalMinor,"JPY",c.date)
    private fun ledger(vararg contracts:DebtContractEntity)=contracts.map(::borrowed).let{rows->
        BookSnapshot(book,listOf(loan),emptyList(),rows.map{it.first},rows.map{it.second},null,contracts=contracts.toList())
    }
    private fun BookSnapshot.repay(id:String,date:String,principal:Long,interest:Long,rows:List<FinancialRepaymentAllocationEntity> = emptyList(),revision:Int=1)=copy(
        events=events.filterNot{it.id==id}+EventEntity("b",id,"REPAYMENT","bank",null,principal+interest,"JPY",0,date,"","",revision=revision),
        repayments=repayments.filterNot{it.eventId==id}+FinancialRepaymentEntity("b",id,loan.id,principal+interest,principal,interest,0,0,date,true,"NORMAL",null,"",null,null),
        repaymentAllocations=repaymentAllocations.filterNot{it.eventId==id}+rows)
    private fun share(event:String,bill:String?,contract:String?,principal:Long,interest:Long)=
        FinancialRepaymentAllocationEntity("b","$event:$bill:$contract",event,bill,contract,principal,interest,0)
    private val bill=FinancialBillEntity("b","bill","pool",1,null,null,"2026-12-30",0,1533,1533,null,null,null,null,null,null)
    private val terms=FinancialScheduleTerms(loan.openingDate,listOf(bill.date),listOf(AccrualWindow("2026-11-01","2026-12-30")))
    private fun graph(s:BookSnapshot,input:FinancialPredictionInput)=FinancialGraph(book,emptyList(),
        listOf(FinancialPlanEntity("b","pool",loan.id,"月々の返済","CREDIT_LINE","POOL",null,"JPY",186062,true,0,termsJson=Json.encodeToString(input))),
        listOf(bill),emptyList(),s.contracts,s.repayments,s.repaymentAllocations,emptyList(),emptyList(),emptyList())
    /** Saves the pool against the given ledger, as a recalculation does. */
    private fun saved(s:BookSnapshot,shares:Map<String,Long>):FinancialGraph {
        val input=FinancialPredictionInput(loan.id,"月々の返済",FinanceMode.CREDIT_LINE,terms,planId="pool",
            pool=FinancialPoolInput(28310,PoolSourceDate.TRANSACTION,shares),
            projections=listOf(FinancialPeriodProjection(1,bill.date,0,1533,FinancialCalculationBasis(emptyList(),0,emptyList()))))
        val facts=currentPoolFacts(s,graph(s,input),input,"2026-12-20"){null}
        assertEquals(emptyList<String>(),facts.issues)
        return graph(s,input.copy(pool=input.pool!!.copy(facts=facts)))
    }

    @Test fun clearingThePoolClearsTheContractsInsideIt() {
        val before=ledger(first)
        val f=saved(before,emptyMap())
        assertEquals(157752L,before.contractRemaining(f,first))
        // The repayment is attributed even before the pool itself is recalculated.
        val paid=before.repay("payoff","2026-12-18",186062,1545)
        assertEquals(0L,paid.contractRemaining(graph(paid,Json.decodeFromString(f.plans.single().termsJson!!)),first))
        assertEquals(0L,paid.contractRemaining(saved(paid,mapOf("payoff" to 186062L)),first))
        // New allocations are still bounded by what names this contract.
        assertEquals(157752L,paid.contractUnallocated(graph(paid,Json.decodeFromString(f.plans.single().termsJson!!)),first))
    }

    @Test fun partialRepaymentsClearTheOpeningThenOlderBorrowingsAndRespectNamedTargets() {
        val second=contract("second",50000,"2026-12-10")
        val s=ledger(first,second).repay("early","2026-12-05",30000,0).repay("named","2026-12-12",20000,0,listOf(share("named",null,"second",20000,0)))
        val f=saved(s,mapOf("early" to 30000L))
        assertEquals(157752L-1690,s.contractRemaining(f,first))
        assertEquals(30000L,s.contractRemaining(f,second))
        // Beside debt outside the pool, an undeclared repayment is not guessed to belong to it.
        val fixed=contract("fixed",8000,"2026-12-01","FIXED_LOAN")
        val mixed=ledger(first,fixed).repay("unknown","2026-12-05",40000,0)
        val input=Json.decodeFromString<FinancialPredictionInput>(f.plans.single().termsJson!!)
        assertEquals(157752L,mixed.contractRemaining(graph(mixed,input.copy(pool=input.pool!!.copy(unallocatedShares=emptyMap()))),first))
        assertEquals(8000L,mixed.contractRemaining(graph(mixed,input),fixed))
    }

    @Test fun aRepaidPlanInsideThePoolCountsOnceForItsOwnContract() {
        val second=contract("second",50000,"2026-12-10")
        val kept=FinancialPlanEntity("b","kept",loan.id,"元の予定","CREDIT_LINE","POOL_RETAINED",second.id,"JPY",50000,true,0)
        val keptBill=FinancialBillEntity("b","kept-bill",kept.id,1,null,null,"2026-12-15",20000,0,20000,null,null,null,null,null,null)
        fun remaining(rows:List<FinancialRepaymentAllocationEntity>):List<Long> {
            val s=ledger(first,second).repay("paid","2026-12-15",20000,0,rows)
            val input=FinancialPredictionInput(loan.id,"月々の返済",FinanceMode.CREDIT_LINE,terms,planId="pool",pool=FinancialPoolInput(28310,PoolSourceDate.TRANSACTION,emptyMap()))
            val f=graph(s,input).let{it.copy(plans=it.plans+kept,bills=it.bills+keptBill)}
            return listOf(s.contractRemaining(f,first),s.contractRemaining(f,second))
        }
        assertEquals(listOf(157752L,30000L),remaining(listOf(share("paid",keptBill.id,second.id,20000,0))))
        assertEquals(listOf(157752L,30000L),remaining(listOf(share("paid",keptBill.id,null,20000,0))))
        // The pool's own bills belong to no contract and still clear the opening first.
        assertEquals(listOf(157752L,50000L),remaining(listOf(share("paid",bill.id,null,20000,0))))
    }

    @Test fun onlyPrincipalChangesMakeAPoolForecastStale() {
        val paid=ledger(first).repay("payoff","2026-12-18",186062,1545)
        val f=saved(paid,mapOf("payoff" to 186062L))
        fun issue(s:BookSnapshot,graph:FinancialGraph=f)=predictionEvidenceIssue(s,graph.copy(repayments=s.repayments,repaymentAllocations=s.repaymentAllocations),f.plans.single(),true)
        assertNull(issue(paid))
        val interestMoved=paid.repay("payoff","2026-12-18",186062,1545,listOf(share("payoff",bill.id,null,0,1545).copy(finalBillFeeMinor=1545)),revision=2)
        assertNull(issue(interestMoved))
        // Taking the interest back off that period is just as harmless.
        assertNull(issue(paid,saved(interestMoved,mapOf("payoff" to 186062L))))
        assertNotNull(issue(paid.repay("payoff","2026-12-18",186000,1607,revision=2)))
        assertNotNull(issue(paid.repay("payoff","2026-12-17",186062,1545,revision=2)))
    }

    @Test fun settlingThePoolReplacesTheInterestPredictedForThePeriodInProgress() {
        val before=ledger(first)
        val f=saved(before,emptyMap())
        val settlement=before.poolSettlement(f,loan.id,before.statementRows(f,f.plans,emptySet(),"2026-12-18"),"2026-12-18")!!
        assertEquals(186062L,settlement.principalMinor)
        val part=settlement.split(1545,0).single()
        assertEquals(PoolSettlementBill(bill.id,0,1545,0,1533),part);assertTrue(part.replacesCharge)
        fun paid(principal:Long)=before.repay("payoff","2026-12-18",principal,1545,listOf(share("payoff",bill.id,null,0,1545).copy(finalBillFeeMinor=1545))).let{s->
            s.copy(repayments=s.repayments.map{it.copy(paymentType=RepaymentType.SETTLEMENT.name)})}
        assertTrue(paid(186062).billOutstanding(bill).settled)
        val input=Json.decodeFromString<FinancialPredictionInput>(f.plans.single().termsJson!!)
        fun shares(s:BookSnapshot)=input.withSettlementShare(s,f.copy(repayments=s.repayments,repaymentAllocations=s.repaymentAllocations),"payoff").pool!!.unallocatedShares
        assertEquals(mapOf("payoff" to 186062L),shares(paid(186062)))
        // Only the exact rest of the pool is assigned without asking.
        assertTrue(shares(paid(180000)).isEmpty())
    }

    @Test fun historicalSettlementExcludesTheEditedPaymentAndLaterDebt() {
        val effective="2026-12-10"
        val later=contract("later",50000,"2026-12-15")
        val ledger=ledger(first,later).repay("edit",effective,10000,0).repay("laterPayment","2026-12-18",1000,0)
        val credit=PostingEntity("b","edit:cleared","edit",loan.id,-10000,"JPY",effective)
        val paid=ledger.copy(postings=ledger.postings+credit,storedPostings=ledger.storedPostings+credit)
        val f=saved(paid,mapOf("edit" to 10000L,"laterPayment" to 1000L))
        val (book,graph)=paid.withoutRepayment(f,"edit")
        val rows=book.statementRows(graph,graph.plans,emptySet(),effective)
        val settlement=book.poolSettlement(graph,loan.id,rows,effective)!!
        assertEquals(186062L,settlement.principalMinor)
        assertEquals(235062L,book.poolSettlement(graph,loan.id,rows,"2026-12-20")!!.principalMinor)
        val edited=paid.repay("edit","2026-12-19",186062,0).let{result->
            result.copy(repayments=result.repayments.map{if(it.eventId=="edit")it.copy(paymentType="SETTLEMENT",clearingDate=effective)else it})
        }
        val input=Json.decodeFromString<FinancialPredictionInput>(f.plans.single().termsJson!!)
        assertEquals(mapOf("edit" to 186062L,"laterPayment" to 1000L),input.withSettlementShare(edited,f,"edit").pool!!.unallocatedShares)
    }

    @Test fun contractOnlyPaymentAfterTransferBlocksAutomaticPayoffFromItsClearingDate() {
        val fixed=contract("fixed",10000,"2026-12-01","FIXED_LOAN")
        val s=ledger(fixed).repay("partial","2026-12-12",3000,0,listOf(share("partial",null,fixed.id,3000,0)))
        val input=FinancialPredictionInput(loan.id,"月々の返済",FinanceMode.CREDIT_LINE,terms,planId="pool",
            pool=FinancialPoolInput(0,PoolSourceDate.TRANSACTION))
        val original=FinancialPlanEntity("b","old",loan.id,"原契約",fixed.mode,"EVENT",fixed.id,"JPY",10000,true,0)
        val baseline=FinancialArrangementBaseline(10000,fixed.date,listOf(original.id),fixed.id,emptyList(),emptyList(),emptyList(),0)
        for(merged in listOf(true,false)){
            val member=original.copy(id="member",mode=input.mode.name,origin=if(merged)"POOL_MEMBER" else "POOL_RETAINED")
            val change=FinancialArrangementInput(original.id,"移行",input.mode,terms,null,mergePoolId=input.planId.takeIf{merged})
            val arrangement=FinancialArrangementEntity("b","move",original.id,member.id,"2026-12-05","2026-12-05T00:00:00Z",
                10000,0,"RETAIN",false,Json.encodeToString(baseline),Json.encodeToString(change),"{}",0)
            val f=graph(s,input).let{it.copy(plans=it.plans+original+member,arrangements=listOf(arrangement))}
            assertEquals(10000L,s.poolSettlement(f,loan.id,emptyList(),"2026-12-11")!!.principalMinor)
            assertNull(s.poolSettlement(f,loan.id,emptyList(),"2026-12-12"))
            assertTrue("arrangement.allocateClearing" in currentPoolFacts(s,f,input,"2026-12-20"){null}.issues)
        }
    }

    @Test fun largerForecastAfterNewBorrowingDoesNotHideHistoricalPrincipalOrTakeItsPayment() {
        val s=ledger(contract("later",50000,"2026-12-15"))
        val input=FinancialPredictionInput(loan.id,"月々の返済",FinanceMode.CREDIT_LINE,terms,planId="pool",
            pool=FinancialPoolInput(5000,PoolSourceDate.TRANSACTION))
        val f=graph(s,input).copy(bills=listOf(bill.copy(predictedPrincipalMinor=20000,predictedTotalMinor=21533)))
        val rows=s.statementRows(f,f.plans,emptySet(),"2026-12-20")
        val payoff=s.poolSettlement(f,loan.id,rows,"2026-12-10")!!
        assertEquals(5000L,payoff.principalMinor)
        assertTrue(payoff.split(50,0).isEmpty())
        val paid=s.repay("payoff","2026-12-10",5000,50).let{it.copy(repayments=it.repayments.map{p->p.copy(paymentType="SETTLEMENT")})}
        assertEquals(mapOf("payoff" to 5000L),input.withSettlementShare(paid,f,"payoff").pool!!.unallocatedShares)
    }

    @Test fun changingTheContractOfAPrincipalAllocationRequiresANewShare() {
        val second=contract("second",50000,"2026-12-10")
        fun paid(contract:String,interest:Long)=ledger(first,second).repay("pay","2026-12-12",10000,interest,
            listOf(share("pay",null,contract,4000,interest)))
        val f=saved(paid(first.id,0),mapOf("pay" to 6000L))
        val interestOnly=paid(first.id,100)
        assertEquals(0L,interestOnly.repaymentPrincipalNeedingAllocation(f,loan.id))
        val moved=paid(second.id,100)
        assertEquals(6000L,moved.repaymentPrincipalNeedingAllocation(f,loan.id))
        assertEquals("pool.repaymentShare",poolPredictionIssue(moved,f,f.plans.single(),true))
    }

    @Test fun declaredPoolPrincipalStaysDeclaredWhileThatPaymentIsUnchanged() {
        val s=ledger(first).repay("early","2026-12-05",1540,0)
        val f=saved(s,mapOf("early" to 1540L))
        fun graph(s:BookSnapshot)=f.copy(contracts=s.contracts,repayments=s.repayments,repaymentAllocations=s.repaymentAllocations)
        assertEquals(0L,s.repaymentPrincipalNeedingAllocation(f,loan.id))
        // A later payment makes the forecast stale but leaves the earlier share as declared.
        val next=s.repay("late","2026-12-18",182891,0)
        assertNotNull(predictionEvidenceIssue(next,graph(next),f.plans.single(),true))
        assertEquals(mapOf("late" to 182891L),next.unallocatedPrincipalByPayment(graph(next),loan.id))
        val edited=s.repay("early","2026-12-05",2000,0,revision=2)
        assertEquals(mapOf("early" to 2000L),edited.unallocatedPrincipalByPayment(graph(edited),loan.id))
    }
}

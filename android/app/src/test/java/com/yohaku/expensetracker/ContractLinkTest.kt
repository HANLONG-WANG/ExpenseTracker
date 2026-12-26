package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ContractLinkTest {
    private val book=BookEntity("b","帳簿","JPY","2026-11-01")
    private val loan=AccountEntity("b","loan","借入先","LOAN","JPY",1600,"2026-11-01")
    private fun contract(id:String,minor:Long)=DebtContractEntity("b",id,loan.id,id,"FIXED_LOAN","JPY",minor,"2026-10-01",null,null,null,null,null,null,null,null,0)
    private val fixed=contract("fixed",800);private val other=contract("other",800)
    private val plan=FinancialPlanEntity("b","plan",loan.id,"返済","FIXED_LOAN","OPENING",null,"JPY",800,true,0)
    private val bill=FinancialBillEntity("b","bill",plan.id,1,null,null,"2026-12-10",800,0,800,null,null,null,null,null,null)
    private fun allocation(event:String,billId:String?,contractId:String?)=FinancialRepaymentAllocationEntity("b","$event:row",event,billId,contractId,800,0,0)
    /** The plan repaid in full, with the allocation saved the way it was at that time. */
    private fun repaid(contractId:String?,vararg contracts:DebtContractEntity)=BookSnapshot(book,listOf(loan),emptyList(),
        listOf(EventEntity("b","paid","REPAYMENT","bank",null,800,"JPY",0,"2026-12-10","","")),emptyList(),null,contracts=contracts.toList(),
        repayments=listOf(FinancialRepaymentEntity("b","paid",loan.id,800,800,0,0,0,"2026-12-10",true,"NORMAL",null,"",null,null)),
        repaymentAllocations=listOf(allocation("paid",bill.id,contractId)))
    private fun graph(s:BookSnapshot,vararg links:FinancialContractPlanEntity)=FinancialGraph(book,emptyList(),listOf(plan),listOf(bill),emptyList(),
        s.contracts,s.repayments,s.repaymentAllocations,links.toList(),emptyList(),emptyList())
    private val link=FinancialContractPlanEntity("b",plan.id,fixed.id)

    @Test fun aPlanCountsTowardsItsContractWhetherItWasRepaidBeforeOrAfterTheLink() {
        val before=repaid(null,fixed);val after=repaid(fixed.id,fixed)
        assertEquals(800L,before.contractRemaining(graph(before),fixed))
        assertEquals(0L,before.contractRemainingLinked(graph(before),fixed,plan.id))
        assertEquals(0L,before.contractRemaining(graph(before,link),fixed))
        assertEquals(0L,after.contractRemaining(graph(after,link),fixed))
        assertTrue(before.billOutstanding(bill).settled)
        // A contract that is paid off takes no second repayment.
        assertThrows(IllegalArgumentException::class.java){before.validateRepaymentAllocationCapacity(graph(before,link),"again",listOf(allocation("again",null,fixed.id)),Json)}
        // The same plan is more than a smaller contract can take.
        val small=contract("small",700);val s=repaid(null,small)
        assertEquals(-100L,s.contractRemainingLinked(graph(s),small,plan.id))
    }

    @Test fun anAllocationThatNamesItsContractStaysThere() {
        val s=repaid(other.id,fixed,other);val f=graph(s,link)
        assertEquals(800L,s.contractRemaining(f,fixed));assertEquals(0L,s.contractRemaining(f,other))
    }
}

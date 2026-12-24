package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import org.junit.Assert.*
import org.junit.Test

class TrashGroupTest {
    private fun event(id:String,amount:Long,date:String,group:String?,kind:String="EXPENSE")=EventEntity("b",id,kind,"bank",null,amount,"JPY",amount,date,id,"",deletedAt=1000,deletionGroupId=group)
    private fun settled(id:String,amount:Long,original:String?=null)=SettlementEntity("b",id,amount,"JPY",true,"2026-12-22","manual","2026-12-22",amount,amount,original)
    private fun snapshot(vararg events:EventEntity,settlements:List<SettlementEntity> = emptyList())=
        BookSnapshot(BookEntity("b","生活","JPY","2026-12-01"),emptyList(),emptyList(),events.toList(),emptyList(),null,settlements=settlements)

    @Test fun undoneImportIsOneBatchNamingEveryRecord() {
        val group=snapshot(event("Coffee",320,"2026-12-22","import"),event("Sakura",500,"2026-12-21","import")).trashGroups().single()
        assertTrue(group.batch);assertEquals(listOf("Sakura","Coffee"),group.events.map{it.id});assertEquals(820L,group.totalMinor)
        val mixed=snapshot(event("Coffee",320,"2026-12-22","import"),event("Salary",500,"2026-12-21","import","INCOME")).trashGroups().single()
        assertTrue(mixed.batch);assertNull(mixed.totalMinor)
    }
    @Test fun purchaseWithItsRefundIsNotABatchAndOtherDeletionsStayApart() {
        val settlements=listOf(settled("shop",1000),settled("back",200,"shop"),settled("old",300),settled("old-back",100,"old"))
        val groups=snapshot(event("shop",1000,"2026-12-20","one"),event("back",200,"2026-12-22","one","REFUND"),event("tea",400,"2026-12-22","two"),
            event("old",300,"2026-12-01",null),event("old-back",100,"2026-12-02",null,"REFUND"),settlements=settlements).trashGroups()
        assertEquals(mapOf("shop" to 2,"tea" to 1,"old" to 2),groups.associate{it.lead.id to it.events.size})
        assertTrue(groups.none{it.batch})
    }
}

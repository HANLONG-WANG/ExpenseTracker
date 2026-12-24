package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.data.repository.monthlyCandidates
import com.yohaku.expensetracker.domain.finance.AccrualWindow
import com.yohaku.expensetracker.domain.finance.FinanceMode
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class MergeScheduleTest {
    private data class Row(override val date:String,val amount:String="",override val typed:Set<String> = emptySet(),
        override val start:String=date,override val end:String=date):DatedPeriod
    private fun dates(vararg values:String)=values.map{it to AccrualWindow(it,it)}
    private fun merge(rows:List<Row>,dates:ScheduleDates,release:(Int,String)->Boolean={_,_->false})=
        mergeSchedule(rows,dates,release){old,date,window,typed->Row(date,old?.amount.orEmpty(),typed,window.start,window.end)}
    private val amounts=listOf(Row("2027-01-27","100"),Row("2027-02-27","200"),Row("2027-03-27","300"))

    /** What an editor does on every change: all rows it holds, the count typed so far, the current first date. */
    private fun reschedule(rows:List<Row>,count:Int?,first:String,mode:FinanceMode=FinanceMode.INSTALLMENT,release:(Int,String)->Boolean={_,_->false}):List<Row> {
        val day=LocalDate.parse(first)
        return merge(rows,monthlyCandidates(schedulePeriods(count,rows.size),LocalDate.parse("2026-10-15"),day,day,null,mode),release)
    }

    @Test fun changedDatesKeepTypedAmountsByPeriodNumber() {
        val moved=merge(amounts,dates("2027-02-10","2027-03-10","2027-04-10","2027-05-10"))
        assertEquals(listOf("2027-02-10","2027-03-10","2027-04-10","2027-05-10"),moved.map{it.date})
        assertEquals(listOf("100","200","300",""),moved.map{it.amount})
    }

    @Test fun lumpSumTurnedIntoInstalmentsIsDatedByTheInstalments() {
        val single=reschedule(emptyList(),1,"2026-10-15",FinanceMode.SINGLE)
        val switched=reschedule(single,null,"2026-11-27")
        assertEquals(listOf("2026-11-27","2026-12-27","2027-01-27"),reschedule(switched,3,"2026-11-27").map{it.date})
    }

    @Test fun datesSetByHandSurviveEveryChangeButTheirOwn() {
        val own=reschedule(emptyList(),3,"2026-11-27").mapIndexed{i,row->if(i==1)row.copy(date="2026-12-30",typed=setOf("date"))else row}
        assertEquals(listOf("2026-11-10","2026-12-30","2027-01-10"),reschedule(own,3,"2026-11-10").map{it.date})
        // The row waits behind a shorter count and comes back as it was; the others follow the new first date.
        val shorter=reschedule(own,1,"2026-11-10")
        assertEquals(listOf("2026-11-10","2026-12-30","2027-01-10","2027-02-10"),reschedule(shorter,4,"2026-11-10").map{it.date})
        assertEquals(listOf("2026-11-10","2026-12-10","2027-01-10"),reschedule(own,3,"2026-11-10"){_,_->true}.map{it.date})
        // Typing the first payment date is about the first row.
        val first=own.mapIndexed{i,row->if(i==0)row.copy(date="2026-11-30",typed=setOf("date"))else row}
        assertEquals(listOf("2026-11-05","2026-12-30","2027-01-05"),reschedule(first,3,"2026-11-05"){i,field->i==0&&field=="date"}.map{it.date})
    }

    @Test fun savedDatesOffTheScheduleCountAsSetByHand() {
        val auto="2026-12-27" to AccrualWindow("2026-11-15","2026-12-15")
        assertEquals(emptySet<String>(),handSetDates("2026-12-27",null,auto))
        assertEquals(setOf("date","end"),handSetDates("2026-12-28",AccrualWindow("2026-11-15","2026-12-16"),auto))
    }
}

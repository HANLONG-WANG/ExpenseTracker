package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.domain.finance.AccrualWindow
import org.junit.Assert.assertEquals
import org.junit.Test

class MergeScheduleTest {
    private data class Row(val date:String,val amount:String)
    private fun dates(vararg values:String)=values.map{it to AccrualWindow(it,it)}
    private fun merge(rows:List<Row>,dates:ScheduleDates,redate:Boolean=true)=
        mergeSchedule(rows,dates,redate){old,date,_->Row(date,old?.amount.orEmpty())}
    private val typed=listOf(Row("2027-01-27","100"),Row("2027-02-27","200"),Row("2027-03-27","300"))

    @Test fun changedDatesKeepTypedAmountsByPeriodNumber() {
        assertEquals(
            listOf(Row("2027-02-10","100"),Row("2027-03-10","200"),Row("2027-04-10","300"),Row("2027-05-10","")),
            merge(typed,dates("2027-02-10","2027-03-10","2027-04-10","2027-05-10")))
    }

    @Test fun fewerPeriodsKeepTheRowsPastTheCount() {
        val shorter=merge(typed,dates("2027-01-27"))
        assertEquals(typed,shorter)
        assertEquals(typed,merge(shorter,dates("2027-01-27","2027-02-27","2027-03-27")))
    }

    @Test fun longerScheduleLeavesHandDatedRowsAlone() {
        val own=listOf(Row("2027-01-30","100"))
        assertEquals(own+Row("2027-02-27",""),merge(own,dates("2027-01-27","2027-02-27"),redate=false))
    }
}

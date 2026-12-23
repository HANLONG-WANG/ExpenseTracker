package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.reminders.*
import org.junit.Assert.*
import org.junit.Test

class ReminderTextTest {
    private fun item(kind:String,amount:Long?=1200,estimated:Boolean=false,account:String="Saison",title:String="12 月账单")=
        ReminderItem("b","id",kind,"2026-12-27","JPY",amount,title,account=account,estimated=estimated)
    @Test fun titleNamesTheAccountOrTheCostFirst() {
        assertEquals("12/27 Saison 还款",ReminderText(item("REPAYMENT"),false).title)
        assertEquals("12/27 房租",ReminderText(item("RECURRING",title="房租"),false).title)
        assertEquals("Saison 残高不足",ReminderText(item("FUNDS"),true).subject)
    }
    @Test fun unknownAndEstimatedAmountsStayMarked() {
        assertEquals("预计 ¥1,200 · 12 月账单",ReminderText(item("REPAYMENT",estimated=true),false).body)
        assertEquals("12/27 房租 金额未定",ReminderText(item("RECURRING",amount=null,title="房租"),false).line)
        assertEquals("已超出 ¥1,200",ReminderText(item("BUDGET"),false).body)
        assertEquals("≈ ¥1,200",ReminderText(item("BUDGET",estimated=true),false).amountText)
    }
}

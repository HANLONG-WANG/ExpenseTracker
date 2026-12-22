package com.yohaku.expensetracker.domain.finance

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.temporal.TemporalAdjusters

/**
 * Japanese bank business days under the current Holiday Act (rules in force since 2020; the one-off
 * 2019–2021 moves are not modelled). Equinox days use the standard approximation valid for 1980–2099.
 * Banks are also closed on 12/31, 1/2 and 1/3.
 */
object JapaneseBankCalendar {
    private val cache=HashMap<Int,Set<LocalDate>>()

    fun holidays(year:Int):Set<LocalDate> = synchronized(cache){cache.getOrPut(year){compute(year)}}

    fun isBankHoliday(date:LocalDate):Boolean =
        date.dayOfWeek==DayOfWeek.SATURDAY || date.dayOfWeek==DayOfWeek.SUNDAY || date in holidays(date.year) ||
            date.month==Month.DECEMBER && date.dayOfMonth==31 || date.month==Month.JANUARY && date.dayOfMonth in 2..3

    fun nextBusinessDay(date:LocalDate):LocalDate {
        var day=date
        while(isBankHoliday(day))day=day.plusDays(1)
        return day
    }

    private fun compute(year:Int):Set<LocalDate> {
        fun monday(month:Int,nth:Int)=LocalDate.of(year,month,1).with(TemporalAdjusters.dayOfWeekInMonth(nth,DayOfWeek.MONDAY))
        val offset=year-1980
        val vernal=(20.8431+0.242194*offset-offset/4).toInt()
        val autumnal=(23.2488+0.242194*offset-offset/4).toInt()
        val base=sortedSetOf(
            LocalDate.of(year,1,1),monday(1,2),LocalDate.of(year,2,11),LocalDate.of(year,2,23),LocalDate.of(year,3,vernal),
            LocalDate.of(year,4,29),LocalDate.of(year,5,3),LocalDate.of(year,5,4),LocalDate.of(year,5,5),monday(7,3),
            LocalDate.of(year,8,11),monday(9,3),LocalDate.of(year,9,autumnal),monday(10,2),LocalDate.of(year,11,3),LocalDate.of(year,11,23))
        val result=base.toMutableSet()
        // 国民の休日: an ordinary day between two holidays.
        base.forEach{day->
            val next=day.plusDays(2)
            if(next in base && day.plusDays(1) !in base && day.plusDays(1).dayOfWeek!=DayOfWeek.SUNDAY)result+=day.plusDays(1)
        }
        // 振替休日: a Sunday holiday moves to the next day that is not already a holiday.
        base.filter{it.dayOfWeek==DayOfWeek.SUNDAY}.forEach{day->
            var substitute=day.plusDays(1)
            while(substitute in result)substitute=substitute.plusDays(1)
            result+=substitute
        }
        return result
    }
}

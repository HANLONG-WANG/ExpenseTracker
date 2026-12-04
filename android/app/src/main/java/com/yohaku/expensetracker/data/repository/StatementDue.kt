package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.AccountType
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.YearMonth

/** The latest period eligible for a reminder, and days not covered by reliable transaction evidence. */
data class StatementDuePeriod(val accountId:String,val start:LocalDate,val end:LocalDate,val card:Boolean,
    val paymentDate:LocalDate?,val missing:List<Pair<LocalDate,LocalDate>>)

const val STATEMENT_DUE_DELAY_DAYS=2L

fun statementDuePeriods(accounts:List<AccountEntity>,rules:List<FinancialRuleEntity>,coverage:Map<String,List<Pair<LocalDate,LocalDate>>>,
    skipped:Set<Pair<String,String>>,today:LocalDate):List<StatementDuePeriod> = accounts
    .filter{it.active&&it.statementReminderEnabled&&it.type in setOf(AccountType.BANK.name,AccountType.CREDIT.name)}
    .mapNotNull{account->
        val card=account.type==AccountType.CREDIT.name
        var start=LocalDate.parse(account.openingDate)
        var latest:StatementDuePeriod?=null
        while(start<=today) {
            val billing=if(card)cardBilling(rules,account.id,start) else null
            val dates=billing?.let{billingDates(start,it)}
            val end=when {
                dates==null->YearMonth.from(start).atEndOfMonth()
                billing.closingDayInCurrentBill==true->dates.closingDate
                else->dates.closingDate.minusDays(1)
            }
            if(today<end.plusDays(STATEMENT_DUE_DELAY_DAYS))break
            latest=StatementDuePeriod(account.id,start,end,card,dates?.paymentDate,emptyList())
            start=end.plusDays(1)
        }
        latest?.takeUnless{(account.id to it.end.toString()) in skipped}?.let{p->
            val missing=uncoveredDays(p.start,p.end,coverage[account.id].orEmpty())
            p.copy(missing=missing).takeIf{missing.isNotEmpty()}
        }
    }

private fun cardBilling(rules:List<FinancialRuleEntity>,accountId:String,start:LocalDate)=
    rules.billingBase(accountId,start.toString())?.definition()?.billing ?: listOf(FinanceMode.SINGLE,FinanceMode.REVOLVING,FinanceMode.INSTALLMENT).firstNotNullOfOrNull{mode->
        rules.cardRule(accountId,start.toString(),mode.name)?.let{Json.decodeFromString<FinancialRuleVersion>(it.json).billing}?.takeIf{it.issues().isEmpty()}
    }

internal fun uncoveredDays(start:LocalDate,end:LocalDate,ranges:List<Pair<LocalDate,LocalDate>>)=buildList {
    var next=start
    for((from,to) in ranges.sortedBy{it.first}) {
        if(from>end || next>end)break
        if(to<next)continue
        if(from>next)add(next to from.minusDays(1))
        next=to.plusDays(1)
    }
    if(next<=end)add(next to end)
}

package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import kotlinx.serialization.json.Json
import com.yohaku.expensetracker.domain.finance.*
import java.time.LocalDate

/** Candidate dates are suggestions; neither this function nor the command protocol asserts platform facts. */
fun predictionCandidates(mode:FinanceMode,count:Int,start:LocalDate,firstDate:LocalDate,firstEnd:LocalDate,
    rule:FinancialRuleVersion?,event:EventEntity?=null):List<Pair<String,AccrualWindow>> {
    val n=if(mode==FinanceMode.SINGLE)1 else count
    require(n in 1..1200){"请输入1至1200期 / 1〜1200回を入力してください"}
    val payment=if(mode==FinanceMode.SINGLE&&rule?.billing?.issues()?.isEmpty()==true)
        event?.takeIf{it.cardPaymentChoice in listOf("BONUS","DEFERRED")}?.let{recordedSinglePaymentDate(it,rule)}?:billingDates(start,rule.billing).paymentDate
        else firstDate
    return monthlyCandidates(n,start,payment,firstEnd,rule,mode)
}

internal fun monthlyCandidates(count:Int,start:LocalDate,payment:LocalDate,firstEnd:LocalDate,
    rule:FinancialRuleVersion?,mode:FinanceMode):List<Pair<String,AccrualWindow>> {
    val paymentDay=if(mode==FinanceMode.FIXED_LOAN && rule!=null)start.dayOfMonth else rule?.billing?.paymentDay
    val interest=rule?.revolving?.interest
    val fixedMonth=if(mode==FinanceMode.CREDIT_LINE && rule?.revolving?.percentagePayment!=null && paymentDay!=null){
        val month=java.time.YearMonth.from(payment)
        // With forward business-day adjustment a delayed month-end can fall in the next month.
        if(rule.billing?.shiftHolidays==true && dayInMonth(month,paymentDay)>payment)month.minusMonths(1)
        else rule.billing?.contractualMonth(payment,paymentDay)?:month
    }else null
    return List(count){i->
        val previous=monthlyDate(firstEnd,i-1L,rule?.billing?.closingDay)
        val nextStart=if(i==0)start else if(interest?.frequency==ChargeFrequency.MONTHLY||interest?.includeStart==true&&interest.includeEnd==true)previous.plusDays(1)
            else if(interest?.includeStart==false&&interest.includeEnd==false)previous.minusDays(1)else previous
        (if(i>0 && fixedMonth!=null)requireNotNull(rule?.billing).paymentCandidate(dayInMonth(fixedMonth.plusMonths(i.toLong()),requireNotNull(paymentDay)))
         else rule?.billing?.monthlyPayment(payment,i.toLong()) ?: monthlyDate(payment,i.toLong(),paymentDay)).toString() to AccrualWindow(nextStart.toString(),monthlyDate(firstEnd,i.toLong(),rule?.billing?.closingDay).toString())
    }
}

internal data class PoolBillingCandidate(val rule:FinancialRuleVersion?,val start:LocalDate,val end:LocalDate?,
    val payment:LocalDate?,val number:Int,val bank:String?)

internal fun FinancialGraph.poolBillingCandidate(account:AccountEntity,mode:FinanceMode,asOf:String,ruleDate:String?=null):PoolBillingCandidate {
    val plansForMode=plans.filter{it.active&&it.accountId==account.id&&it.mode==mode.name}.map{it.id}.toSet()
    val first=bills.filter{it.active && it.confirmed && it.planId in plansForMode && it.date>=asOf}
        .minWithOrNull(compareBy<FinancialBillEntity>{it.date}.thenBy{it.number}.thenBy{it.id})
    val basis=first?.basisJson?.let{Json.decodeFromString<FinancialCalculationBasis>(it)}
    val start=LocalDate.parse(basis?.start?:account.openingDate)
    val rule=(rules.cardRule(account.id,ruleDate?:start.toString(),mode.name)
        ?:rules.cardRule(account.id,asOf,mode.name)?.takeIf{mode==FinanceMode.CREDIT_LINE && it.definition().revolving?.percentagePayment!=null})?.definition()
    val base=storedRules.billingBase(account.id,start.toString())?.definition()
    val selected=rule?:base
    val billing=selected?.billing
    val dates=billing?.takeIf{it.issues().isEmpty()}?.let{billingDates(start,it)}
    // A credit line can specify a contractual payday without a card closing cycle.
    val fixed=billing?.paymentDay?.takeIf{mode==FinanceMode.CREDIT_LINE && it in 1..31}?.let{day->
        val from=LocalDate.parse(asOf)
        val month=java.time.YearMonth.from(from)
        billing.paymentCandidate(dayInMonth(month,day)).takeUnless{it<from}
            ?:billing.paymentCandidate(dayInMonth(month.plusMonths(1),day))
    }
    val creditPay=fixed?.takeIf{mode==FinanceMode.CREDIT_LINE && (dates==null || dates.paymentDate<LocalDate.parse(asOf))}
    return PoolBillingCandidate(selected,start,basis?.end?.let(LocalDate::parse)?:creditPay?:dates?.closingDate?:fixed,
        first?.date?.let(LocalDate::parse)?:creditPay?:dates?.paymentDate?:fixed,first?.number?:1,first?.paymentAccountId?:billing?.paymentAccountId)
}

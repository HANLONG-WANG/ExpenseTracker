package com.yohaku.expensetracker.domain.finance

import java.time.LocalDate

/** User-supplied trial amounts; this does not create a contract, bill, or payment. */
data class RulePreviewInput(val principalMinor:Long,val periods:Int,val start:LocalDate,val end:LocalDate,val paymentDate:LocalDate)
fun calculateRulePreview(rule:FinancialRuleVersion,input:RulePreviewInput):Calculation<List<PaymentPeriod>> {
    when(val readiness=rule.readiness()) {
        is RuleReadiness.Incomplete->return Calculation.Incomplete(readiness.fields)
        is RuleReadiness.Unsupported->return Calculation.Unsupported(readiness.reason)
        RuleReadiness.Complete->Unit
    }
    require(input.principalMinor>0&&input.periods>0){"金额和期数应大于零 / 金額と回数は0より大きくしてください"}
    return when(rule.mode) {
        FinanceMode.SINGLE->{val date=billingDates(input.start,rule.billing!!).paymentDate
            Calculation.Ready(listOf(PaymentPeriod(1,date,input.principalMinor,0,0,listOf("billing.single"))))}
        FinanceMode.INSTALLMENT->installmentPlan(input.principalMinor,input.periods,List(input.periods){rule.billing!!.monthlyPayment(input.paymentDate,it.toLong())},rule.installment!!)
        FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE->when(val period=revolvingPeriod(1,input.principalMinor,input.start,input.end,input.paymentDate,rule.revolving!!)) {
            is Calculation.Ready->Calculation.Ready(listOf(period.value))
            is Calculation.Incomplete->period
            is Calculation.Unsupported->period
            is Calculation.CannotSettle->period
        }
        FinanceMode.FIXED_LOAN->if(rule.loanMethod==LoanMethod.MANUAL)Calculation.Unsupported("loan.manual")else
            fixedLoanPlan(input.principalMinor,input.start,List(input.periods){monthlyDate(input.paymentDate,it.toLong(),input.start.dayOfMonth)},rule.loanMethod!!,rule.loanInterest,rule.loanPrincipalRemainder)
    }
}

/** Dates a trial starts from until the user picks one: the bill this rule puts the purchase on, or today without a complete rule. */
data class TrialDates(val start:LocalDate,val end:LocalDate,val payment:LocalDate)
fun trialDates(start:LocalDate,billing:BillingRule?,today:LocalDate):TrialDates {
    if(billing==null||billing.issues().isNotEmpty())return TrialDates(start,today,today)
    val bill=billingDates(start,billing)
    return TrialDates(start,bill.closingDate,bill.paymentDate)
}

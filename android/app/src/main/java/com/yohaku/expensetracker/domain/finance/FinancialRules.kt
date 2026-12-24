package com.yohaku.expensetracker.domain.finance

import com.yohaku.expensetracker.domain.model.SchemaRange
import com.yohaku.expensetracker.domain.model.SchemaFormat
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.serialization.Serializable

@Serializable enum class FinanceMode { SINGLE, INSTALLMENT, REVOLVING, FIXED_LOAN, CREDIT_LINE }
@Serializable enum class RemainderPlacement { FIRST, LAST }
@Serializable enum class ChargeFrequency { DAILY, MONTHLY }
@Serializable enum class ChargeRounding { EACH_DAY, PERIOD_TOTAL }
@Serializable enum class BalanceBasis { EVENT_BALANCE, OPENING_BALANCE }
@Serializable enum class PaymentMethod { FIXED_PRINCIPAL, TOTAL_PAYMENT, BALANCE_TIERS }
@Serializable enum class TierBalanceDate { BILL_CLOSING, PAYMENT_DATE, LAST_BORROWING }
@Serializable enum class LoanMethod { EQUAL_PRINCIPAL, ANNUITY, INTEREST_ONLY, MANUAL }
@Serializable enum class AllocationOrder { FEES_FIRST, PRINCIPAL_FIRST }
@Serializable enum class LimitRecovery { PAYMENT_DATE, PLATFORM_CONFIRMATION, MANUAL }
@Serializable data class TechnicalParameter(val field:String,val source:TechnicalSource)
@Serializable enum class TechnicalSource { SYSTEM_DEFAULT, USER_EDITED, STATEMENT }
@Serializable enum class FirstCharge { NORMAL, WAIVED }

internal const val RATE_PATTERN = "^[+]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)(?:[eE][+-]?[0-9]+)?$"
private val ratePattern = Regex(RATE_PATTERN)
internal fun String.rateValue() = takeIf { ratePattern.matches(it) }?.toBigDecimalOrNull()

internal fun FinancialRuleVersion.requireValidRates() {
    revolving?.percentagePayment?.let { require(mode==FinanceMode.CREDIT_LINE && it.valid() && revolving.method==PaymentMethod.BALANCE_TIERS && revolving.tiers.isEmpty() && revolving.tierPaymentIncludesFees==true) { "请核对比例阶梯及其取整规则 / 割合区分と端数処理を確認してください" } }
    for (rate in listOfNotNull(loanInterest?.annualRate, revolving?.interest?.annualRate, installment?.totalRate) +
        installment?.feeTable.orEmpty().map { it.feePerHundred }) {
        require(rate.rateValue() != null) { "费率须为非负数 / 料率には0以上の数値を入力してください ($rate)" }
    }
}

/** Rates are decimal fractions (18% = "0.18"); amounts are account-currency minor units. */
@Serializable data class InterestRule(
    @SchemaFormat("nonnegative-decimal") val annualRate: String? = null,
    val frequency: ChargeFrequency? = null,
    val balanceBasis: BalanceBasis? = null,
    val includeStart: Boolean? = null,
    val includeEnd: Boolean? = null,
    @SchemaRange(minimum=1,condition="DAILY interest calculation; ignored for MONTHLY. Saving an incomplete rule remains allowed.") val yearDays: Int? = null,
    val rounding: ChargeRounding? = null,
    val roundingMode: String? = null,
    val firstCharge: FirstCharge? = null
) {
    fun issues(): List<String> = buildList {
        if (annualRate?.rateValue() == null) add("interest.annualRate")
        if (frequency == null) add("interest.frequency")
        if (balanceBasis == null) add("interest.balanceBasis")
        if (frequency == ChargeFrequency.DAILY) {
            if (includeStart == null) add("interest.includeStart")
            if (includeEnd == null) add("interest.includeEnd")
            if (yearDays == null || yearDays <= 0) add("interest.yearDays")
        }
        if (rounding == null) add("interest.rounding")
        if (roundingMode !in RoundingMode.entries.map { it.name }) add("interest.roundingMode")
        if (firstCharge == null) add("interest.firstCharge")
        if (frequency == ChargeFrequency.MONTHLY && rounding == ChargeRounding.EACH_DAY) add("interest.monthlyRounding")
    }
}

@Serializable data class PaymentTier(@SchemaRange(minimum=1,condition="BALANCE_TIERS calculation; final upToMinor is null. Saving an incomplete rule remains allowed.") val upToMinor: Long?, @SchemaRange(minimum=1,condition="BALANCE_TIERS calculation; final upToMinor is null. Saving an incomplete rule remains allowed.") val paymentMinor: Long)
@Serializable data class RateTier(val upToMinor:Long?, @SchemaFormat("nonnegative-decimal") val rate:String)
@Serializable enum class RuleEvidence { RULE_PAGE, USER_DESCRIPTION }
@Serializable data class PercentagePayment(
    val tiers:List<RateTier>, @SchemaRange(minimum=1) val roundingUnitMinor:Long,
    val roundingMode:String, val allowedPaymentDays:List<Int>, val source:RuleEvidence
) {
    fun valid():Boolean {
        val bounds=tiers.dropLast(1).mapNotNull{it.upToMinor}
        return tiers.isNotEmpty() && tiers.last().upToMinor==null && bounds.size==tiers.size-1 &&
            bounds.all{it>0} && bounds.zipWithNext().all{(a,b)->a<b} &&
            tiers.all{(it.rate.rateValue()?.signum()?:0)>0} && roundingUnitMinor>0 &&
            roundingMode in listOf("UP","DOWN","HALF_UP") && allowedPaymentDays.isNotEmpty() &&
            allowedPaymentDays.all{it in 1..31} && allowedPaymentDays.distinct()==allowedPaymentDays
    }
    fun minimum(balance:Long):Long {
        require(valid() && balance>=0)
        val tier=tiers.first{it.upToMinor==null || balance<=it.upToMinor}
        val unit=roundingUnitMinor.toBigDecimal()
        return balance.toBigDecimal().multiply(tier.rate.toBigDecimal())
            .divide(unit,0,RoundingMode.valueOf(roundingMode)).multiply(unit).longValueExact()
    }
}

@Serializable data class RevolvingRule(
    val interest: InterestRule = InterestRule(),
    val method: PaymentMethod? = null,
    @SchemaRange(minimum=1,condition="FIXED_PRINCIPAL or TOTAL_PAYMENT calculation; saving an incomplete rule remains allowed.") val paymentMinor: Long? = null,
    val tiers: List<PaymentTier> = emptyList(),
    val tierPaymentIncludesFees: Boolean? = null,
    val allocation: AllocationOrder? = null,
    val automatic: Boolean? = null,
    val tierBalanceDate: TierBalanceDate? = null,
    val percentagePayment:PercentagePayment?=null
) {
    fun issues(): List<String> = interest.issues() + buildList {
        if (method == null) add("revolving.method")
        if (method != PaymentMethod.BALANCE_TIERS && (paymentMinor == null || paymentMinor <= 0)) add("revolving.payment")
        if (method == PaymentMethod.BALANCE_TIERS) {
            if (percentagePayment!=null) {
                if (!percentagePayment.valid() || tiers.isNotEmpty() || tierPaymentIncludesFees!=true) add("revolving.percentagePayment")
            } else if (tiers.isEmpty() || tiers.last().upToMinor != null || tiers.any { it.paymentMinor <= 0 } ||
                tiers.dropLast(1).any { it.upToMinor == null || it.upToMinor <= 0 } ||
                tiers.dropLast(1).zipWithNext().any { (a,b) -> a.upToMinor!! >= b.upToMinor!! }) add("revolving.tiers")
            if (tierPaymentIncludesFees == null) add("revolving.tierPaymentIncludesFees")
            if (tierBalanceDate == null) add("revolving.tierBalanceDate")
        }
        if (allocation == null) add("revolving.allocation")
    }
}

@Serializable data class InstallmentFee(@SchemaRange(minimum=1,condition="PER_HUNDRED_TABLE installment calculation; saving an incomplete rule remains allowed.") val periods: Int, @SchemaFormat("nonnegative-decimal") val feePerHundred: String)
@Serializable enum class InstallmentFeeMethod { TOTAL_AMOUNT, TOTAL_RATE, PER_HUNDRED_TABLE }
@Serializable data class InstallmentRule(
    @SchemaRange(minimum=1,items=true,condition="Installment calculation; saving an incomplete rule remains allowed.") val supportedPeriods: List<Int> = emptyList(),
    val feeMethod: InstallmentFeeMethod? = null,
    @SchemaRange(minimum=0,condition="TOTAL_AMOUNT installment calculation; saving an incomplete rule remains allowed.") val totalFeeMinor: Long? = null,
    @SchemaFormat("nonnegative-decimal") val totalRate: String? = null,
    val feeTable: List<InstallmentFee> = emptyList(),
    val principalRemainder: RemainderPlacement? = null,
    val feeRemainder: RemainderPlacement? = null,
    val roundingMode: String? = null
) {
    fun issues(): List<String> = buildList {
        if (supportedPeriods.isEmpty() || supportedPeriods.any { it <= 0 } || supportedPeriods.distinct().size != supportedPeriods.size) add("installment.supportedPeriods")
        if (feeMethod == null) add("installment.feeMethod")
        when (feeMethod) {
            InstallmentFeeMethod.TOTAL_AMOUNT -> if (totalFeeMinor == null || totalFeeMinor < 0) add("installment.totalFee")
            InstallmentFeeMethod.TOTAL_RATE -> if (totalRate?.rateValue() == null) add("installment.totalRate")
            InstallmentFeeMethod.PER_HUNDRED_TABLE -> if (feeTable.any { it.periods <= 0 || it.feePerHundred.rateValue() == null } || supportedPeriods.any { p -> feeTable.count { it.periods == p } != 1 }) add("installment.feeTable")
            null -> Unit
        }
        if (principalRemainder == null) add("installment.principalRemainder")
        if (feeRemainder == null) add("installment.feeRemainder")
        if (roundingMode !in RoundingMode.entries.map { it.name }) add("installment.roundingMode")
    }
}

@Serializable data class BillingRule(
    @SchemaRange(minimum=1,maximum=31,condition="Billing calculation requires these bounds; saving an incomplete rule remains allowed.") val closingDay: Int? = null, val closingDayInCurrentBill: Boolean? = null,
    @SchemaRange(minimum=0,condition="Billing calculation requires these bounds; saving an incomplete rule remains allowed.") val paymentMonthOffset: Int? = null, @SchemaRange(minimum=1,maximum=31,condition="Billing calculation requires these bounds; saving an incomplete rule remains allowed.") val paymentDay: Int? = null,
    val paymentAccountId: String? = null, val shiftWeekend: Boolean? = null, val shiftHolidays:Boolean?=null
) {
    fun issues(): List<String> = buildList {
        if (closingDay == null || closingDay !in 1..31) add("billing.closingDay")
        if (closingDayInCurrentBill == null) add("billing.closingBoundary")
        if (paymentMonthOffset == null || paymentMonthOffset < 0) add("billing.paymentMonthOffset")
        if (paymentDay == null || paymentDay !in 1..31) add("billing.paymentDay")
        if (paymentAccountId.isNullOrBlank()) add("billing.paymentAccount")
        if (paymentMonthOffset==0&&closingDay!=null&&paymentDay!=null&&paymentDay<closingDay) add("billing.paymentOrder")
    }
}

/** A mode may override individual inherited fields. All fields on legacy standalone rules retain their original meaning. */
internal fun BillingRule.withExceptions(exception:BillingRule?) = if(exception==null)this else BillingRule(
    exception.closingDay ?: closingDay,exception.closingDayInCurrentBill ?: closingDayInCurrentBill,
    exception.paymentMonthOffset ?: paymentMonthOffset,exception.paymentDay ?: paymentDay,
    exception.paymentAccountId ?: paymentAccountId,exception.shiftWeekend ?: shiftWeekend,exception.shiftHolidays ?: shiftHolidays
)

internal fun BillingRule.exceptionsFrom(base:BillingRule)=BillingRule(
    closingDay.takeIf{it!=base.closingDay},closingDayInCurrentBill.takeIf{it!=base.closingDayInCurrentBill},
    paymentMonthOffset.takeIf{it!=base.paymentMonthOffset},paymentDay.takeIf{it!=base.paymentDay},
    paymentAccountId.takeIf{it!=base.paymentAccountId},shiftWeekend.takeIf{it!=base.shiftWeekend},shiftHolidays.takeIf{it!=base.shiftHolidays}
).takeUnless{it==BillingRule()}

@Serializable data class FinancialRuleVersion(
    val id: String, val bookId: String, val accountId: String, val mode: FinanceMode,
    @SchemaFormat("date") val effectiveFrom: String, @SchemaFormat("zone-id") val zoneId: String,
    val billing: BillingRule? = null,
    val installment: InstallmentRule? = null,
    val revolving: RevolvingRule? = null,
    val loanMethod: LoanMethod? = null,
    val loanInterest: InterestRule? = null,
    val allocation: AllocationOrder? = null,
    // Historical input only. Operational recovery is versioned in the account credit-limit settings.
    val limitRecovery: LimitRecovery? = null,
    val unsupportedReason: String? = null,
    val loanPrincipalRemainder: RemainderPlacement? = null,
    val deadlines: List<ChangeDeadline> = emptyList(),
    val bonusPayments: List<BonusPaymentWindow> = emptyList(),
    val billingBaseOnly: Boolean = false,
    val billingBaseId: String? = null,
    val technicalDefaultsVersion: Int? = null,
    val technicalSources: List<TechnicalParameter> = emptyList()
) {
    fun issues(): List<String> = buildList {
        if (runCatching { LocalDate.parse(effectiveFrom) }.isFailure) add("rule.effectiveFrom")
        if (runCatching { ZoneId.of(zoneId) }.isFailure) add("rule.zoneId")
        if (deadlines.any { it.billId.isBlank() || it.changeType !in listOf(FinanceMode.INSTALLMENT,FinanceMode.REVOLVING) || runCatching { it.instant() }.isFailure } ||
            deadlines.map { it.billId to it.changeType }.distinct().size != deadlines.size) add("rule.deadlines")
        if (billingBaseOnly) { addAll(billing?.issues() ?: listOf("billing")); return@buildList }
        when (mode) {
            FinanceMode.SINGLE -> { addAll(billing?.issues() ?: listOf("billing"));addAll(bonusPaymentIssues(bonusPayments)) }
            FinanceMode.INSTALLMENT -> { addAll(billing?.issues() ?: listOf("billing")); addAll(installment?.issues() ?: listOf("installment")) }
            FinanceMode.REVOLVING -> { addAll(billing?.issues() ?: listOf("billing")); addAll(revolving?.issues() ?: listOf("revolving")); if(revolving!=null&&revolving.automatic==null)add("revolving.automatic") }
            FinanceMode.FIXED_LOAN -> {
                if (loanMethod == null) add("loan.method")
                if (loanMethod == LoanMethod.EQUAL_PRINCIPAL && loanPrincipalRemainder == null) add("loan.principalRemainder")
                if (loanMethod != LoanMethod.MANUAL) addAll(loanInterest?.issues() ?: listOf("loan.interest"))
                if (allocation == null) add("loan.allocation")
            }
            FinanceMode.CREDIT_LINE -> addAll(revolving?.issues() ?: listOf("revolving"))
        }
    }
}

/** Deadline belongs to a bill and a change type, with an explicit financial timezone. */
@Serializable data class ChangeDeadline(val billId: String, val changeType: FinanceMode, @SchemaFormat("date") val date: String, @SchemaFormat("local-time") val time: String, @SchemaFormat("zone-id") val zoneId: String) {
    fun instant() = LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(ZoneId.of(zoneId)).toInstant()
}

/** Statements follow the issuer's own clock, which the account currency tells us. */
internal fun defaultRuleZone(currency:com.yohaku.expensetracker.domain.model.Currency)=
    if(currency==com.yohaku.expensetracker.domain.model.Currency.CNY)"Asia/Shanghai" else "Asia/Tokyo"

fun dayInMonth(month: YearMonth, day: Int): LocalDate {
    require(day in 1..31)
    return month.atDay(minOf(day, month.lengthOfMonth()))
}

/** Keep the contractual day when this first date is its clipped occurrence, or use the chosen day. */
fun monthlyDate(first:LocalDate, offset:Long, ruleDay:Int?=null):LocalDate {
    val month = YearMonth.from(first)
    val day = ruleDay?.takeIf { it in 1..31 && dayInMonth(month,it) == first } ?: first.dayOfMonth
    return dayInMonth(month.plusMonths(offset),day)
}

/** Holiday shifting moves to the next Japanese bank business day, which also skips weekends. */
fun BillingRule.paymentCandidate(date:LocalDate):LocalDate = when {
    shiftHolidays==true -> JapaneseBankCalendar.nextBusinessDay(date)
    shiftWeekend==true && date.dayOfWeek.value>=6 -> date.plusDays((8-date.dayOfWeek.value).toLong())
    else -> date
}

/** Keep the contractual month even when its weekend debit moves into the following month.
 * A manually chosen first payment remains the first date. */
internal fun BillingRule.monthlyPayment(first:LocalDate,offset:Long):LocalDate {
    if(offset==0L)return first
    val day=paymentDay ?: return monthlyDate(first,offset)
    val originalMonth=contractualMonth(first,day)
    return if(originalMonth!=null)paymentCandidate(dayInMonth(originalMonth.plusMonths(offset),day))
        else paymentCandidate(monthlyDate(first,offset,day))
}

internal fun BillingRule.contractualMonth(payment:LocalDate,day:Int):YearMonth? {
    val month=YearMonth.from(payment)
    return listOf(month.minusMonths(1),month).firstOrNull{paymentCandidate(dayInMonth(it,day))==payment}
}

/** The contractual month of an actual debit. Banks only move a debit forward, so a date up to a week past
 * last month's payday still belongs to last month even when it is not the date the rule would predict. */
internal fun BillingRule.debitMonth(payment:LocalDate):YearMonth {
    val day=requireNotNull(paymentDay)
    contractualMonth(payment,day)?.let{return it}
    val month=YearMonth.from(payment)
    val previous=month.minusMonths(1)
    return if(payment<dayInMonth(month,day) && payment<=dayInMonth(previous,day).plusDays(7))previous else month
}

/** [paymentMonth] is contractual; [paymentDate] can fall in the next month after a business-day shift. */
data class BillDates(val closingDate: LocalDate, val paymentDate: LocalDate, val monthEndAdjusted: Boolean, val paymentMonth: YearMonth)
fun billingDates(transactionDate: LocalDate, rule: BillingRule, actualPaymentDate: LocalDate? = null): BillDates {
    require(rule.issues().isEmpty())
    var month = YearMonth.from(transactionDate)
    val boundary = dayInMonth(month, rule.closingDay!!)
    if (transactionDate > boundary || transactionDate == boundary && rule.closingDayInCurrentBill == false) month = month.plusMonths(1)
    val paymentMonth = month.plusMonths(rule.paymentMonthOffset!!.toLong())
    val scheduled = dayInMonth(paymentMonth, rule.paymentDay!!)
    val candidate = rule.paymentCandidate(scheduled)
    return BillDates(dayInMonth(month, rule.closingDay), actualPaymentDate ?: candidate,
        rule.closingDay > month.lengthOfMonth() || rule.paymentDay!! > paymentMonth.lengthOfMonth(), paymentMonth)
}

sealed interface RuleReadiness {
    data object Complete: RuleReadiness
    data class Incomplete(val fields: List<String>): RuleReadiness
    data class Unsupported(val reason: String): RuleReadiness
}

fun FinancialRuleVersion.readiness(): RuleReadiness {
    if (!unsupportedReason.isNullOrBlank()) return RuleReadiness.Unsupported(unsupportedReason)
    val missing = issues()
    return if (missing.isEmpty()) RuleReadiness.Complete else RuleReadiness.Incomplete(missing)
}

package com.yohaku.expensetracker.domain.finance

import com.yohaku.expensetracker.domain.model.SchemaRange
import com.yohaku.expensetracker.domain.model.SchemaFormat
import com.yohaku.expensetracker.domain.model.Money
import kotlinx.serialization.Serializable

@Serializable enum class ClearingSource { NONE, DERIVED, PLATFORM }
@Serializable enum class RepaymentType { NORMAL, PARTIAL, EARLY, SETTLEMENT }
@Serializable data class FinancialBorrowingInput(
    val accountId:String,val name:String,val mode:FinanceMode,@SchemaRange(minimum=1,property="minor") val principal:Money,@SchemaFormat("date") val date:String,
    val fundingAccountId:String?=null,@SchemaRange(minimum=0,property="minor",condition="Actual borrowing (opening=false); ignored for opening contracts.") val received:Money?=null,@SchemaRange(minimum=0,property="minor",condition="Actual borrowing (opening=false); ignored for opening contracts.") val withheldFee:Money?=null,@SchemaRange(minimum=0,property="minor",condition="Actual borrowing with a nonzero fee in foreign currency; otherwise derived or ignored.") val withheldFeeBase:Money?=null,
    val separateFeeAccountId:String?=null,@SchemaRange(minimum=0,property="minor",condition="Actual borrowing (opening=false); ignored for opening contracts.") val separateFee:Money?=null,@SchemaRange(minimum=0,property="minor",condition="Actual borrowing with a nonzero fee in foreign currency; otherwise derived or ignored.") val separateFeeBase:Money?=null,
    val opening:Boolean=false,val eventId:String?=null,val contractId:String?=null,val note:String="",@SchemaFormat("date") val receivedDate:String?=null
)
@Serializable data class RepaymentAllocationInput(
    val billId:String?=null,val contractId:String?=null,@SchemaRange(minimum=0) val principalMinor:Long?=null,@SchemaRange(minimum=0) val interestMinor:Long?=null,@SchemaRange(minimum=0) val feeMinor:Long?=null,
    @SchemaRange(minimum=0,property="minor") val credited:Money?=null,val creditEvidence:String?=null,
    @SchemaRange(minimum=0) val finalBillFeeMinor:Long?=null
)
@Serializable data class DebitCandidate(val eventId:String,@SchemaRange(minimum=1) val revision:Int)
@Serializable data class FinancialRepaymentInput(
    val sourceAccountId:String,val debtAccountId:String,@SchemaRange(minimum=1,property="minor") val paid:Money,@SchemaFormat("date") val date:String,
    @SchemaRange(minimum=0,property="minor") val received:Money?=null,@SchemaRange(minimum=0,property="minor") val principal:Money?=null,@SchemaRange(minimum=0,property="minor") val interest:Money?=null,@SchemaRange(minimum=0,property="minor") val fee:Money?=null,@SchemaRange(minimum=0,property="minor",condition="Only when the corresponding fee is used and nonzero in foreign currency; otherwise derived or ignored. Debt-side feeBase applies to both derived and platform clearing.") val feeBase:Money?=null,
    val platformConfirmed:Boolean=false,@SchemaFormat("date") val clearingDate:String?=null,val type:RepaymentType=RepaymentType.NORMAL,
    @SchemaRange(minimum=0,property="minor") val sourceFee:Money?=null,@SchemaRange(minimum=0,property="minor",condition="Only when the corresponding fee is used and nonzero in foreign currency; otherwise derived or ignored. Debt-side feeBase applies to both derived and platform clearing.") val sourceFeeBase:Money?=null,
    val allocations:List<RepaymentAllocationInput> = emptyList(),val linkedTransferEventId:String?=null,
    val eventId:String?=null,val note:String="",
    @SchemaRange(minimum=0,property="minor") val explainedInSource:Money?=null,
    val paymentEvidence:String?=null,val expectedEventRevision:Int?=null,
    val requestId:String?=null,val requestVersion:Int?=null,
    @SchemaFormat("date") val platformConfirmationDate:String?=null,
    @SchemaFormat("date") val periodPaymentDate:String?=null,val cashOnly:Boolean=false,val separateDebitCandidates:List<DebitCandidate> = emptyList()
)

/** Compare documented amounts in the debit currency. A positive remainder is still unexplained.
 * A known receipt takes precedence over its components. An actual conversion must refer to the receipt or the evidenced components. */
internal fun FinancialRepaymentInput.unexplainedPayment(debtCurrency:String):Money? {
    val components=listOfNotNull(principal,interest,fee).takeIf{it.isNotEmpty()}?.fold(0L){n,v->Math.addExact(n,v.minor)}
    val assigned=allocations.mapNotNull{row->
        val parts=listOfNotNull(row.principalMinor,row.interestMinor,row.feeMinor)
        val knownParts=parts.takeIf{it.isNotEmpty()}?.fold(0L,Math::addExact)
        listOfNotNull(row.credited?.minor,knownParts).maxOrNull()
    }.takeIf{it.isNotEmpty()}?.fold(0L,Math::addExact)
    val debtExplained=received?.minor?:listOfNotNull(components,assigned).maxOrNull()
    val converted=explainedInSource
    if(converted!=null)require(debtExplained!=null && paid.currency.name!=debtCurrency &&
        converted.currency==paid.currency && converted.minor>=0 && !paymentEvidence.isNullOrBlank()) {
        "请提供实收或已知的金额构成，以及折合付款币种的依据 / 受取額または判明した金額の内訳と、支払通貨への換算根拠を入力してください"
    }
    val payerFee=effectiveSourceFee(debtCurrency)?:return null
    val explained=if(paid.currency.name==debtCurrency)debtExplained else converted?.minor
    return explained?.let{Money(paid.currency,Math.subtractExact(paid.minor-payerFee.minor,it))}
}

internal fun FinancialRepaymentInput.effectiveSourceFee(debtCurrency:String):Money? =
    sourceFee ?: Money(paid.currency,0).takeIf{paid.currency.name==debtCurrency}

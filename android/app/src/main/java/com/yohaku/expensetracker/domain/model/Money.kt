package com.yohaku.expensetracker.domain.model

import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

@Serializable
enum class Currency(val symbol:String,val riskFloorMinor:Long,val billingZone:String) {
    JPY("¥",100,"Asia/Tokyo"), CNY("CN¥",500,"Asia/Shanghai"), USD("US$",100,"Asia/Tokyo"),
    THB("THB ",2500,"Asia/Bangkok"), SGD("SGD ",100,"Asia/Singapore"), IDR("IDR ",1000000,"Asia/Jakarta"),
    MYR("MYR ",300,"Asia/Kuala_Lumpur"), PHP("PHP ",4000,"Asia/Manila"), VND("VND ",20000,"Asia/Ho_Chi_Minh");

    val scale get()=com.yohaku.expensetracker.domain.travel.QuoteCurrency.valueOf(name).digits
    companion object {
        // Adding a quote currency alone never enables a new account or book currency.
        val supported=listOf(JPY,CNY,USD,THB,SGD,IDR,MYR,PHP,VND)
    }
}
@Serializable
data class Money(val currency: Currency, val minor: Long) {
    val decimal: BigDecimal get() = BigDecimal.valueOf(minor, currency.scale)
    val displayPrefix: String get() = if (minor < 0) "−" + currency.symbol else currency.symbol
    fun magnitudeDigits(): String = java.text.DecimalFormat("#,##0" + if(currency.scale==2)".00" else "", java.text.DecimalFormatSymbols(java.util.Locale.JAPAN)).format(decimal.abs())
    fun digits(): String = (if (minor < 0) "−" else "") + magnitudeDigits()
    fun display(): String = displayPrefix + magnitudeDigits()
    companion object {
        fun parse(text: String, currency: Currency): Money {
            return parseSigned(text,currency).also {
                require(it.minor >= 0) { "金额不能为负 / 金額は0以上にしてください" }
            }
        }
        fun parseSigned(text: String, currency: Currency): Money {
            val decimal = text.trim().toBigDecimalOrNull() ?: error("请输入有效金额 / 有効な金額を入力してください")
            if(decimal.stripTrailingZeros().scale()>currency.scale)throw ArithmeticException(
                if(currency.scale==0)"这个币种的金额不能有小数 / この通貨の金額に小数は使えません" else "金额最多 ${currency.scale} 位小数 / 金額の小数は${currency.scale}桁までです")
            return Money(currency, decimal.setScale(currency.scale, RoundingMode.UNNECESSARY).movePointRight(currency.scale).longValueExact())
        }
    }
}
@Serializable
enum class AccountType { CASH, BANK, CREDIT, LOAN, IC;
    val debt: Boolean get() = this == CREDIT || this == LOAN
}
@Serializable
enum class EntryKind { EXPENSE, INCOME, TRANSFER, REPAYMENT, BORROWING, REFUND }
/** Only the merchant fields at editor opening; null on legacy drafts. */
@Serializable
data class MerchantBaseline(val name:String,val id:String?)
@Serializable
data class EntryDraft(
    val id: String? = null, val kind: EntryKind = EntryKind.EXPENSE,
    val merchantBaseline:MerchantBaseline?=null,
    val merchantSyncVersion:Long=0,
    val categoryId: String? = null, val accountId: String? = null,
    val amount: String = "", val baseAmount: String = "", val date: String = java.time.LocalDate.now().toString(),
    val capturedPlace:CapturedPlace?=null, val merchant: String = "", val merchantId:String?=null,val merchantManuallyEdited:Boolean=false,val merchantLocated:Boolean=false,val note: String = "", val historicalIncluded: Boolean = false, val budgetExcluded:Boolean = false,
    val originalCurrency: Currency? = null, val accountAmount: String = "",
    val settlementConfirmed: Boolean = true, val settlementDate: String = date,
    val rateSource: String = "manual", val rateDate: String = date,
    val originalEventId: String? = null, val manualRate: String = "",
    val toAccountId:String?=null,val toAmount:String="",val toDate:String=date,
    val fromConfirmed:Boolean=false,val toConfirmed:Boolean=false,
    val feeAmount:String="",val feeCurrency:Currency?=null,val feeAccountAmount:String="",val feeBaseAmount:String="",val feePosition:TransferFeePosition=TransferFeePosition.INCLUDED_FROM,
    val feeAccountId:String?=null,val feeDate:String=date,val feeConfirmed:Boolean=false,
    val estimateDirection:String="TO",val activityId:String?=null,val occurrenceId:String?=null,
    val reserveId:String?=null,val reserveAmount:String="",val treatEnabled:Boolean=false,val treatFriends:List<String> = emptyList(),
    val mediaSession:String=java.util.UUID.randomUUID().toString(),val mediaInitialized:Boolean=false,val attachmentIds:List<String> = emptyList(),val receiptFileIds:List<String> = emptyList(),
    val treatMode:TreatSplitMode=TreatSplitMode.EQUAL,val treatWeights:Map<String,String> = emptyMap(),
    val referenceQueryDate:String?=null,val referenceAccountLinked:Boolean=false,val referenceBaseLinked:Boolean=false,
    val referenceExpectedFromMinor:Long?=null,val referenceExpectedToMinor:Long?=null,
    val referenceExpectedAccountMinor:Long?=null,val referenceExpectedBaseMinor:Long?=null,
    val referenceRates:List<com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot> = emptyList(),
    val occurrenceLinkEventId:String?=null,
    val cardPaymentChoice:String?=null,val cardPaymentPeriods:String="",val cardPaymentRecheck:Boolean=false,val cardPaymentMonth:String="",val cardPaymentFee:String="",
    // 普通草稿和云端命令沿用原来的 JSON。
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val merchantPlace:EntryMerchantPlace?=null,
    /** Started from an entry template; the save does not become a remembered default. */
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val fromTemplate:Boolean=false,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val statementOrigin:StatementEntryOrigin?=null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val cardBillingMonth:String?=null,
    /** The user picked the account or the price currency; category defaults and account switches keep it. */
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val accountChosen:Boolean=false,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val currencyChosen:Boolean=false,
    /** 收支改为转账时，被合并进来的另一端记录。 */
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val replacesEventId:String?=null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val travelPayment:com.yohaku.expensetracker.data.travel.PaymentRequest?=null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val moveParties:Map<String,String>?=null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val redistributeTo:Long?=null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER)
    val refundChoice:com.yohaku.expensetracker.data.repository.RefundChoice?=null
)

@Serializable data class StatementEntryOrigin(val batchId:String,val rowId:String,val accountId:String,
    val kind:EntryKind,val occurredDate:String,val postedDate:String,val originalEventId:String?=null,val postingId:String?=null)

/** 勾选时绑定商户和位置，恢复草稿后可用新定位核对。 */
@Serializable
data class EntryMerchantPlace(val merchantId:String,val position:CapturedPlace,val name:String="")

@Serializable
enum class TransferFeePosition { INCLUDED_FROM, DEDUCTED_TO, SEPARATE }

@Serializable
enum class RecurrenceFrequency { WEEKLY, MONTHLY, YEARLY }

@Serializable
enum class TreatSplitMode { EQUAL, AMOUNTS, PERCENT }

@kotlinx.serialization.Serializable
data class CapturedPlace(val latitude:Double,val longitude:Double,val accuracyMeters:Double)

package com.yohaku.expensetracker.domain.ledger

import com.yohaku.expensetracker.domain.model.*
import java.math.BigDecimal
import java.math.RoundingMode

/** Manual or reference quote is applied only to an unconfirmed side. Actual inputs win. */
fun estimateTransfer(d:EntryDraft,from:Currency,to:Currency,direction:String):EntryDraft {
    val rate=if(from==to)BigDecimal.ONE else d.manualRate.toBigDecimalOrNull()?:error("请填写汇率 / レートを入力してください")
    require(rate.signum()>0){"汇率须大于零 / レートは0より大きくしてください"}
    fun fee(currency:Currency):BigDecimal {
        if(d.feeAmount.isBlank())return BigDecimal.ZERO
        val original=d.feeCurrency?:currency
        return Money.parse(if(original==currency)d.feeAmount else d.feeAccountAmount,currency).decimal
    }
    val sourceFee=if(d.feePosition==TransferFeePosition.INCLUDED_FROM)fee(from)else BigDecimal.ZERO
    val targetFee=if(d.feePosition==TransferFeePosition.DEDUCTED_TO)fee(to)else BigDecimal.ZERO
    val value=if(direction=="TO") {
        require(!d.toConfirmed){"实际到账金额已确认，请先改为预计 / 実入金額は確認済み。先に見込みへ変更してください"}
        val principal=Money.parse(d.amount,from).decimal.subtract(sourceFee)
        val incoming=principal.multiply(rate).subtract(targetFee)
        require(incoming.signum()>0){"费用后预计到账须大于零 / 手数料控除後の入金見込みは0より大きくしてください"}
        d.copy(toAmount=incoming.setScale(to.scale,RoundingMode.HALF_UP).toPlainString(),estimateDirection="TO")
    }else {
        require(!d.fromConfirmed){"实际转出金额已确认，请先改为预计 / 実出金額は確認済み。先に見込みへ変更してください"}
        val outgoing=Money.parse(d.toAmount,to).decimal.add(targetFee).divide(rate,12,RoundingMode.HALF_UP).add(sourceFee)
        d.copy(amount=outgoing.setScale(from.scale,RoundingMode.HALF_UP).toPlainString(),estimateDirection="FROM")
    }
    return if(d.referenceRates.any{it.base==from&&it.quote==to})value.copy(referenceExpectedFromMinor=Money.parse(value.amount,from).minor,referenceExpectedToMinor=Money.parse(value.toAmount,to).minor)else value
}

/** Editing a rate or included fee invalidates the dependent amount until it can be computed again. */
fun refreshTransferEstimate(d:EntryDraft,from:Currency,to:Currency,direction:String):EntryDraft {
    if(if(direction=="TO")d.toConfirmed else d.fromConfirmed)return d
    return when(val result=transferEstimateResult(d,from,to,direction)){
        is TransferEstimateResult.Ready->result.draft
        is TransferEstimateResult.Incomplete->{
            val pending=d.copy(estimateDirection=direction,referenceExpectedFromMinor=null,referenceExpectedToMinor=null)
            if(direction=="TO")pending.copy(toAmount="") else pending.copy(amount="")
        }
    }
}

/** Two accounts in one currency differ only by a stated fee. Null while an amount cannot be read yet. */
fun sameCurrencyArrival(d:EntryDraft,currency:Currency)=sameCurrencySide(d,currency,true)
fun sameCurrencyOutgoing(d:EntryDraft,currency:Currency)=sameCurrencySide(d,currency,false)
private fun sameCurrencySide(d:EntryDraft,currency:Currency,arrival:Boolean):String? = runCatching {
    fun value(text:String)=Money.parse(text,currency).decimal
    val fee=if(d.feeAmount.isBlank()||d.feePosition==TransferFeePosition.SEPARATE)BigDecimal.ZERO
        else value(if((d.feeCurrency?:currency)==currency)d.feeAmount else d.feeAccountAmount)
    (if(arrival)value(d.amount).subtract(fee)else value(d.toAmount).add(fee)).takeIf{it.signum()>0}?.toPlainString()
}.getOrNull()
fun arrivalFollowsAmount(d:EntryDraft,currency:Currency)=d.toAmount.isBlank()||
    runCatching{Money.parse(d.toAmount,currency).decimal.compareTo(BigDecimal(sameCurrencyArrival(d,currency)))==0}.getOrDefault(false)
/** An arrival typed separately stays; otherwise it follows the outgoing amount and fee. */
fun followSameCurrencyAmount(before:EntryDraft,next:EntryDraft,currency:Currency):EntryDraft =
    if(arrivalFollowsAmount(before,currency))next.copy(toAmount=sameCurrencyArrival(next,currency).orEmpty())else next

/** The still open side that no longer fits after [changed] was edited: "TO" or "FROM", null when that side is confirmed. */
fun staleTransferSide(d:EntryDraft,changed:String?=null):String? = when(changed) {
    "FROM"->"TO".takeIf{!d.toConfirmed}
    "TO"->"FROM".takeIf{!d.fromConfirmed}
    else->if(!d.toConfirmed&&(d.fromConfirmed||d.estimateDirection!="FROM"))"TO" else "FROM".takeIf{!d.fromConfirmed}
}
/** The reference rate fills the unconfirmed side, and refills it when another day's rate replaces the one used before.
 * [stale] is a side whose saved amount belongs to what was there before the edit, so it is replaced.
 * Null when both sides are the user's own amounts, or nothing can be converted yet. */
fun followReferenceTransfer(d:EntryDraft,from:Currency,to:Currency,rate:com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot,stale:String?=null):EntryDraft? {
    if(stale!=null) {
        val own=d.manualRate.isNotBlank()&&d.referenceRates.none{it.base==from&&it.quote==to}
        if(own||(if(stale=="TO")d.toConfirmed else d.fromConfirmed))return null
        return (transferEstimateResult(d,from,to,stale,rate) as? TransferEstimateResult.Ready)?.draft
    }
    if(d.fromConfirmed&&d.toConfirmed||d.referenceRates.any{it==rate})return null
    val linked=d.referenceRates.any{it.base==from&&it.quote==to}
    if(!linked&&d.manualRate.isNotBlank())return null
    fun open(direction:String)=if(direction=="TO")!d.toConfirmed&&(linked||d.toAmount.isBlank())else !d.fromConfirmed&&(linked||d.amount.isBlank())
    val direction=listOf(d.estimateDirection,"TO","FROM").firstOrNull(::open)?:return null
    return (transferEstimateResult(d,from,to,direction,rate) as? TransferEstimateResult.Ready)?.draft
}

/** Form validation is an explicit result; callers keep the draft unchanged until estimation succeeds. */
sealed interface TransferEstimateResult {
    data class Ready(val draft:EntryDraft):TransferEstimateResult
    data class Incomplete(val message:String):TransferEstimateResult
}

fun transferEstimateResult(d:EntryDraft,from:Currency,to:Currency,direction:String,
    reference:com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot?=null):TransferEstimateResult {
    // A mismatched quote is a programming error, not unfinished user input.
    if(reference!=null)require(reference.base==from&&reference.quote==to)
    return try {
        TransferEstimateResult.Ready(if(reference==null)estimateTransfer(d,from,to,direction)
            else applyReferenceTransfer(d,from,to,reference,direction))
    }catch(e:IllegalArgumentException) {
        TransferEstimateResult.Incomplete(requireNotNull(e.message))
    }catch(e:IllegalStateException) {
        TransferEstimateResult.Incomplete(requireNotNull(e.message))
    }catch(_:ArithmeticException) {
        TransferEstimateResult.Incomplete("请补全金额并核对币种小数位 / 金額を入力し、通貨の小数桁を確認してください")
    }
}

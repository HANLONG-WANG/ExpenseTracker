package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*

internal data class LegacyClearingRow(val event:EventEntity,val principal:Money?,val missing:String?)
internal data class LegacyClearingReview(val before:FinancialReviewState,val accountId:String,val rows:List<LegacyClearingRow>)
private class PreviewFinished(val preview:LegacyClearingReview):RuntimeException(null,null,false,false)

internal fun FinancialReviewState.savedRepaymentInput(payment:FinancialRepaymentEntity):FinancialRepaymentInput {
    val event=ledger.visibleById.getValue(payment.eventId)
    val unit=Currency.valueOf(ledger.accounts.first{it.id==payment.debtAccountId}.currency)
    val source=Currency.valueOf(event.currency)
    val base=Currency.valueOf(ledger.book.currency)
    fun money(n:Long?,currency:Currency=unit)=n?.let{Money(currency,it)}
    val allocations=ledger.repaymentAllocations.filter{it.eventId==event.id}.map{
        RepaymentAllocationInput(it.billId,it.contractId,it.principalMinor,it.interestMinor,it.feeMinor,money(it.creditedMinor),it.creditEvidence,it.finalBillFeeMinor)
    }
    return FinancialRepaymentInput(event.accountId,payment.debtAccountId,Money(source,event.amountMinor),event.date,
        money(payment.receivedMinor),money(payment.principalMinor),money(payment.interestMinor),money(payment.feeMinor),money(payment.feeBaseMinor,base),
        clearingDate=payment.clearingDate?:event.date,type=RepaymentType.valueOf(payment.paymentType),sourceFee=money(payment.sourceFeeMinor,source),
        sourceFeeBase=money(payment.sourceFeeBaseMinor,base),allocations=allocations,linkedTransferEventId=payment.linkedTransferEventId,
        eventId=event.id,note=event.note,explainedInSource=money(payment.explainedInSourceMinor,source),paymentEvidence=payment.paymentEvidence,
        expectedEventRevision=event.revision)
}

/** Run the batch sequentially, so each preview includes the preceding payment's allocation. */
private suspend fun LedgerRepository.legacyBatch(before:FinancialReviewState,accountId:String):LegacyClearingReview {
    val s=before.ledger
    val payments=s.repayments.filter{it.legacyPending && it.debtAccountId==accountId && it.eventId in s.visibleById}
        .sortedWith(compareBy({s.visibleById.getValue(it.eventId).date},{it.eventId}))
    val rows=payments.map{payment->
        val state=financialReviewState(s.book.id)
        val event=s.visibleById.getValue(payment.eventId)
        val review=try{prepareRepayment(state,state.savedRepaymentInput(payment))}catch(e:IllegalArgumentException){
            return@map LegacyClearingRow(event,null,e.message)
        }
        if(review.change?.repayment?.clearingApplied==true){
            checkNotNull(commitFinancialLedger(review))
            LegacyClearingRow(event,review.repaymentInput!!.principal,null)
        }else LegacyClearingRow(event,null,review.clearingNote)
    }
    return LegacyClearingReview(before,accountId,rows)
}

internal suspend fun LedgerRepository.previewLegacyClearing(bookId:String,accountId:String):LegacyClearingReview =
    try{db.withTransaction{throw PreviewFinished(legacyBatch(financialReviewState(bookId),accountId))}}
    catch(done:PreviewFinished){done.preview}

internal suspend fun LedgerRepository.applyLegacyClearing(review:LegacyClearingReview)=db.withTransaction {
    val current=financialReviewState(review.before.ledger.book.id)
    require(current==review.before){"还款资料已变化，请重新预览 / 返済記録が変更されました。再確認してください"}
    check(legacyBatch(current,review.accountId).rows==review.rows)
}

package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.Calculation
import com.yohaku.expensetracker.domain.model.*
import java.time.LocalDate

/** The principal each of the three records should hold once [target] is the verified share of this bill. */
internal data class OpeningTargets(val accountMinor:Long,val planMinor:Long,val billMinor:Long)

/** The account may already hold the corrected opening debt, so the share outside this plan comes from
 * the other opening plans. Opening debt that no plan covers yet stays in the account. */
internal fun FinancialGraph.openingTargets(account:AccountEntity,plan:FinancialPlanEntity,bill:FinancialBillEntity,target:Long):OpeningTargets {
    val current=requireNotNull(plan.principalMinor)
    val rest=bills.filter{it.planId==plan.id&&it.active&&it.id!=bill.id}
    val next=if(rest.isEmpty())target else Math.addExact(target,rest.map{it.principalMinor}.knownTotal()?:Math.subtractExact(current,bill.principalMinor?:0))
    val moved=Math.addExact(account.openingMinor,Math.subtractExact(next,current))
    val others=allocatedOpeningPrincipal(account.id,plan.id)?:return OpeningTargets(moved,next,target)
    val planned=Math.addExact(others,next)
    val unplanned=account.openingMinor>Math.addExact(others,current)
    return OpeningTargets(if(account.openingMinor!=planned&&unplanned)moved else planned,next,target)
}

internal class OpeningCorrectionBlocked(val issues:List<String>,val amounts:Map<String,Long>):Exception()

/** Writes the account, plan and bill together. Each write is checked against the principal available
 * at that moment, so a decrease starts from the bill and an increase from the account. */
internal suspend fun LedgerRepository.commitOpeningCorrection(account:AccountEntity,plan:FinancialPlanEntity,bill:FinancialBillEntity,target:Long)=db.withTransaction {
    require(target>0){"本金必须大于零 / 元金は0より大きくしてください"}
    val book=account.bookId
    val before=financialReviewState(book)
    require(before.ledger.accounts.any{it==account}&&before.finance.plans.any{it==plan}&&before.finance.bills.any{it==bill}){"资料已变化，请重新核对 / 資料が変わりました。再確認してください"}
    val goal=before.finance.openingTargets(account,plan,bill,target)
    suspend fun saveOpening(){
        val pools=before.finance.plans.filter{it.active&&it.origin=="POOL"&&it.accountId==account.id}
            .filterNot{json.decodeFromString<FinancialPredictionInput>(requireNotNull(it.termsJson)).poolOpeningChanged(account)}
        saveAccount(book,account.name,AccountType.valueOf(account.type),Currency.valueOf(account.currency),Money(Currency.valueOf(account.currency),goal.accountMinor),account.openingDate,account.id)
        // The revolving share itself is unchanged; only the account total recorded with it moves.
        for(pool in pools) {
            val input=json.decodeFromString<FinancialPredictionInput>(pool.termsJson!!)
            val facts=input.pool?.facts?.copy(accountOpeningMinor=goal.accountMinor)
            val review=prepareFinancialPrediction(financialReviewState(book),input.copy(planId=pool.id,pool=input.pool?.copy(facts=facts)))
            if(review.calculation is Calculation.Ready)writeFinancialPrediction(review,"RECALCULATED")
        }
    }
    suspend fun savePlan(){
        val state=financialReviewState(book)
        val current=state.finance.plans.first{it.id==plan.id}
        val terms=current.termsJson
        if(terms==null) {
            val rows=state.finance.bills.filter{it.planId==plan.id}
            state.finance.requireOpeningPrincipal(state.ledger.accounts.first{it.id==account.id},goal.planMinor,exceptPlanId=plan.id)
            archiveExistingPlan(current,rows)
            val next=current.copy(principalMinor=goal.planMinor,complete=plan.complete,revision=Math.addExact(current.revision,1))
            db.financialDao().updatePlan(next)
            archiveFinancialPlan(next,rows,"RECALCULATED",facts=predictionFacts(state.ledger,state.finance,plan.id,null,LocalDate.now(clock).toString()))
            return
        }
        val input=json.decodeFromString<FinancialPredictionInput>(terms).copy(planId=plan.id,openingPrincipalMinor=goal.planMinor)
        val review=prepareFinancialPrediction(state,input)
        when(val result=review.calculation) {
            is Calculation.Ready->writeFinancialPrediction(review,"RECALCULATED")
            is Calculation.Incomplete->throw OpeningCorrectionBlocked(result.fields,result.amounts)
            is Calculation.Unsupported->throw OpeningCorrectionBlocked(listOf(result.reason),emptyMap())
            is Calculation.CannotSettle->throw OpeningCorrectionBlocked(listOf("prediction.cannotSettle"),emptyMap())
        }
    }
    suspend fun saveBill(){
        val current=requireNotNull(db.financialDao().bill(book,bill.id))
        if(current.principalMinor==target&&current.feeMinor==0L)return
        check(commitFinancialBillConfirmation(previewFinancialBillConfirmation(book,bill.id,KnownBillInput(bill.date,target,target,0,bill.paymentAccountId))))
    }
    val lowersBill=(bill.principalMinor?:target)>target
    if(goal.accountMinor>account.openingMinor)saveOpening()
    if(lowersBill)saveBill()
    if(goal.planMinor!=plan.principalMinor)savePlan()
    if(!lowersBill)saveBill()
    if(goal.accountMinor<account.openingMinor)saveOpening()
}

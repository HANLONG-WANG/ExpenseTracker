package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.encodeToString
import java.time.LocalDate

/** Moving a rule's first day earlier. A rule no real bill has verified keeps its version; [updated] then holds the
 * rows edited in place, with the account base it inherits from. A verified rule stays as it was and gains a version. */
class FinancialRuleStartReview internal constructor(internal val review:FinancialRuleReview,internal val updated:List<FinancialRuleEntity>,val previousStart:String) {
    val periods get()=review.periods
    val issues get()=review.issues
    val retainedFacts get()=review.retainedFacts
    val start get()=review.rule.effectiveFrom
}

internal fun ruleStartScope(accountId:String)="rule-start:$accountId"

suspend fun LedgerRepository.previewRuleStart(bookId:String,accountId:String,mode:FinanceMode,date:String):FinancialRuleStartReview=db.withTransaction {
    LocalDate.parse(date)
    val state=financialReviewState(bookId)
    val account=requireNotNull(state.ledger.accounts.firstOrNull{it.id==accountId}){"账户不属于本账本 / 別の帳簿の口座です"}
    requireMode(account,mode)
    val f=state.finance
    val old=requireNotNull(f.storedRules.filter{it.accountId==accountId&&it.mode==mode.name}
        .minWithOrNull(compareBy<FinancialRuleEntity>{it.effectiveFrom}.thenByDescending{it.version})?.takeIf{it.effectiveFrom>date}){
        "规则已变化，请重新核对 / 条件が変わりました。再確認してください"}
    val stored=old.definition()
    val base=stored.billingBaseId?.let{id->f.storedRules.single{it.id==id}}
    if(f.validations.any{it.ruleVersionId==old.id}) {
        val inherited=f.storedRules.billingBase(accountId,date)?.id==stored.billingBaseId
        val billing=f.rules.single{it.id==old.id}.definition().billing
        val input=if(stored.billingBaseId==null||inherited)stored else stored.copy(billing=billing,billingBaseId=null)
        return@withTransaction FinancialRuleStartReview(previewFinancialRule(bookId,accountId,input.copy(id="",effectiveFrom=date)),emptyList(),old.effectiveFrom)
    }
    fun moved(row:FinancialRuleEntity)=row.copy(effectiveFrom=date,json=json.encodeToString(row.definition().copy(effectiveFrom=date)))
    val row=moved(old)
    val updated=listOfNotNull(row,base?.takeIf{it.effectiveFrom>date}?.let(::moved))
    val rule=f.rules.single{it.id==old.id}.definition().copy(effectiveFrom=date)
    val asOf=LocalDate.now(clock).toString()
    // Only the added days change for a purchase schedule; a pool calculation reads the whole rule timeline.
    val until=old.effectiveFrom.takeUnless{mode==FinanceMode.REVOLVING||mode==FinanceMode.CREDIT_LINE}
    FinancialRuleStartReview(FinancialRuleReview(state,rule,old.version,row,until,asOf,rulePlanImpacts(state,rule,updated,until,asOf)),updated,old.effectiveFrom)
}

suspend fun LedgerRepository.commitRuleStart(start:FinancialRuleStartReview):Boolean=db.withTransaction {
    val r=start.review
    if(LocalDate.now(clock).toString()!=r.asOf||financialReviewState(r.rule.bookId)!=r.before)return@withTransaction false
    withLocalReviewUndo(r.rule.bookId,ruleStartScope(r.rule.accountId)) {
        if(start.updated.isEmpty())commitFinancialRule(r)
        else {
            for(row in start.updated)db.financialDao().updateRule(row)
            writeRuleImpacts(r)
        }
    }
    true
}

package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.StatementComponent
import com.yohaku.expensetracker.data.files.StatementFile
import com.yohaku.expensetracker.data.files.StatementRow
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.reconcile.rowComponents
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.YearMonth

/** ACCOUNT_RULE is resolved once at purchase, with the immutable rule version retained. */
enum class CardPaymentChoice { SINGLE, BONUS, DEFERRED, INSTALLMENT, REVOLVING, ACCOUNT_RULE }
internal fun List<FinancialRuleEntity>.cardRule(accountId:String,date:String,mode:String)=filter{it.accountId==accountId&&it.mode==mode&&it.effectiveFrom<=date}
    .maxWithOrNull(compareBy<FinancialRuleEntity>{it.effectiveFrom}.thenBy{it.version})
internal fun resolvedCardPaymentMode(choice:CardPaymentChoice,automatic:Boolean?):String? =
    if(choice==CardPaymentChoice.ACCOUNT_RULE)when(automatic){true->FinanceMode.REVOLVING.name;false->FinanceMode.SINGLE.name;null->null}
    else if(choice in listOf(CardPaymentChoice.BONUS,CardPaymentChoice.DEFERRED))FinanceMode.SINGLE.name else choice.name

/** The day the first applicable rule starts, when [date] is earlier. Null when a rule applies or none was ever saved. */
internal fun List<FinancialRuleEntity>.cardRuleStart(accountId:String,date:String,choice:CardPaymentChoice):String? {
    fun start(mode:FinanceMode)=if(cardRule(accountId,date,mode.name)!=null)null else filter{it.accountId==accountId&&it.mode==mode.name}.minOfOrNull{it.effectiveFrom}
    if(choice==CardPaymentChoice.INSTALLMENT)return start(FinanceMode.INSTALLMENT)
    if(choice==CardPaymentChoice.REVOLVING)return start(FinanceMode.REVOLVING)
    if(choice!=CardPaymentChoice.ACCOUNT_RULE)return start(FinanceMode.SINGLE)
    val revolving=cardRule(accountId,date,FinanceMode.REVOLVING.name)?:return start(FinanceMode.REVOLVING)
    val automatic=Json.decodeFromString<FinancialRuleVersion>(revolving.json).revolving?.automatic
    return if(automatic==false)start(FinanceMode.SINGLE)else null
}
/** Entry dates outside what the account can account for: before its opening day, or before the card rule that dates the debit. */
data class EntryDateGap(val accountId:String,val openingDate:String?,val ruleStart:String?)
fun BookSnapshot.entryDateGap(accountId:String,date:String,cardChoice:String?):EntryDateGap? {
    val account=accounts.firstOrNull{it.id==accountId}?:return null
    val opening=account.openingDate.takeIf{date<it}
    val rule=cardChoice?.takeIf{account.type==AccountType.CREDIT.name}?.let{cardRules.cardRuleStart(accountId,date,CardPaymentChoice.valueOf(it))}
    return if(opening==null&&rule==null)null else EntryDateGap(accountId,opening,rule)
}

internal fun retainCardPayment(old:EventEntity?,draft:EntryDraft)=old!=null&&!draft.cardPaymentRecheck&&old.accountId==draft.accountId&&old.date==draft.date&&old.cardPaymentChoice==draft.cardPaymentChoice
internal suspend fun LedgerRepository.cardPayment(event:EventEntity,draft:EntryDraft,old:EventEntity?,account:AccountEntity):EventEntity {
    val card=event.kind in listOf(EntryKind.EXPENSE.name,EntryKind.TRANSFER.name)&&account.type==AccountType.CREDIT.name
    val prepared=if(card)chosenCardPayment(event,draft,old,account)else event
    // Only an ordinary one-time or installment purchase has a statement month; the form's choice is explicit.
    val month=draft.cardBillingMonth?.takeIf{card&&prepared.movableCardPurchase()}
        ?.also{require(runCatching{YearMonth.parse(it).toString()==it}.getOrDefault(false)){"归属账单月格式应为 YYYY-MM / 請求締め月は YYYY-MM 形式です"}}
    if(old!=null && old.cardBillingMonth!=month && old.movableCardPurchase()) {
        val state=financialReviewState(event.bookId)
        if(card && old.accountId==account.id && prepared.movableCardPurchase())billingMonthMove(state,old.id,month).allowed()
        // Another account or payment method drops the month; a recorded obligation still depends on it.
        else state.ledger.billingMonthHold(state.finance,old.id)?.let{throw IllegalArgumentException(it)}
    }
    return prepared.copy(cardBillingMonth=month)
}
private suspend fun LedgerRepository.chosenCardPayment(event:EventEntity,draft:EntryDraft,old:EventEntity?,account:AccountEntity):EventEntity {
    val choice=draft.cardPaymentChoice?.let{CardPaymentChoice.valueOf(it)}?:return event
    val periods=if(choice==CardPaymentChoice.INSTALLMENT)draft.cardPaymentPeriods.toIntOrNull()?.also{require(it>0){"分期次数须大于0 / 分割回数は0より大きくしてください"}} else null
    if(choice==CardPaymentChoice.INSTALLMENT)require(periods!=null){"请填写分期次数 / 分割回数を入力してください"}
    if(choice==CardPaymentChoice.ACCOUNT_RULE&&retainCardPayment(old,draft))return event.copy(cardPaymentChoice=choice.name,cardPaymentMode=old!!.cardPaymentMode,cardPaymentRuleId=old.cardPaymentRuleId)
    val row=if(choice==CardPaymentChoice.ACCOUNT_RULE)db.financialDao().rules(event.bookId,account.id).cardRule(account.id,event.date,FinanceMode.REVOLVING.name)else null
    val automatic=row?.let{json.decodeFromString<FinancialRuleVersion>(it.json).revolving?.automatic}
    val mode=resolvedCardPaymentMode(choice,automatic)
    val single=if(choice in listOf(CardPaymentChoice.BONUS,CardPaymentChoice.DEFERRED))db.financialDao().rules(event.bookId,account.id).cardRule(account.id,event.date,"SINGLE")?.let{json.decodeFromString<FinancialRuleVersion>(it.json)}else null
    var month:String?=null;var fee:Long?=null
    if(choice==CardPaymentChoice.BONUS) {
        val date=single?.takeIf{bonusPaymentIssues(it.bonusPayments).isEmpty()}?.let{bonusPaymentDate(LocalDate.parse(event.date),it.bonusPayments)}
        require(date!=null){"请先填写奖金月付款的设置 / 先にボーナス払いの設定を入力してください"}
        month=YearMonth.from(date).toString()
    }
    if(choice==CardPaymentChoice.DEFERRED) {
        require(single?.billing?.issues()?.isEmpty()==true){"请先填写一次付的账单日与扣款日 / 先に一括払いの締日と引落日を入力してください"}
        month=YearMonth.parse(draft.cardPaymentMonth).toString()
        deferredPaymentDate(LocalDate.parse(event.date),YearMonth.parse(month),single.billing!!)
        fee=draft.cardPaymentFee.takeIf{it.isNotBlank()}?.let{Money.parse(it,Currency.valueOf(account.currency)).minor}
        require(fee==null||fee>=0){"手续费不能为负 / 手数料は0以上にしてください"}
    }
    return event.copy(cardPaymentChoice=choice.name,cardPaymentMode=mode,cardPaymentRuleId=row?.id?:single?.id,cardPaymentPeriods=periods,cardPaymentMonth=month,cardPaymentFeeMinor=fee)
}

internal fun recordedSinglePaymentDate(event:EventEntity,rule:FinancialRuleVersion):LocalDate=when(event.cardPaymentChoice) {
    "BONUS"->requireNotNull(rule.billing).paymentCandidate(requireNotNull(bonusPaymentDate(LocalDate.parse(event.date),rule.bonusPayments)){"请先填写奖金月付款的设置 / 先にボーナス払いの設定を入力してください"})
    "DEFERRED"->deferredPaymentDate(LocalDate.parse(event.date),YearMonth.parse(event.cardPaymentMonth!!),rule.billing!!)
    else->event.cardBillingMonth?.let { month->
        val billing=requireNotNull(rule.billing)
        billing.paymentCandidate(dayInMonth(YearMonth.parse(month).plusMonths(billing.paymentMonthOffset!!.toLong()),billing.paymentDay!!))
    }?:billingDates(LocalDate.parse(event.date),rule.billing!!).paymentDate
}

internal data class CardEntrySchedule(val terms:FinancialScheduleTerms?=null,val paymentAccountId:String?=null,val issue:String?=null)

/** Validate draft and saved payment terms with the same version, payer and period checks. */
private inline fun <T> checkedCardRule(
    accountId:String,date:String,choice:String?,mode:FinanceMode,periods:Int?,
    accounts:List<AccountEntity>,rules:List<FinancialRuleEntity>,
    failed:(String)->T, ready:(FinancialRuleVersion,BillingRule,String,Int)->T
):T {
    val incomplete=if(mode==FinanceMode.INSTALLMENT)"CARD_INSTALLMENT_RULE_INCOMPLETE"else if(choice=="BONUS")"CARD_BONUS_RULE_INCOMPLETE"else "CARD_SINGLE_RULE_INCOMPLETE"
    val row=rules.cardRule(accountId,date,mode.name)
        ?:return failed(if(rules.any{it.accountId==accountId&&it.mode==mode.name})"CARD_RULE_STARTS_LATER"else incomplete)
    val rule=row.definition()
    val billing=rule.billing?:return failed(incomplete)
    val payer=accounts.firstOrNull{it.id==billing.paymentAccountId}
        ?:return failed("CARD_PAYMENT_ACCOUNT_REQUIRED")
    if(AccountType.valueOf(payer.type).debt)return failed("CARD_PAYMENT_ACCOUNT_REQUIRED")
    if(!payer.active)return failed("CARD_PAYMENT_ACCOUNT_INACTIVE")
    if(rule.readiness()!=RuleReadiness.Complete)return failed(incomplete)
    if(choice=="BONUS"&&(bonusPaymentIssues(rule.bonusPayments).isNotEmpty()||bonusPaymentDate(LocalDate.parse(date),rule.bonusPayments)==null))return failed(incomplete)
    val count=if(mode==FinanceMode.SINGLE)1 else periods?:return failed("CARD_INSTALLMENT_PERIODS_UNSUPPORTED")
    if(mode==FinanceMode.INSTALLMENT&&count !in rule.installment!!.supportedPeriods)return failed("CARD_INSTALLMENT_PERIODS_UNSUPPORTED")
    return ready(rule,billing,payer.id,count)
}

internal fun BookSnapshot.installmentIssue(accountId:String,date:String,periods:Int):String? =
    checkedCardRule(accountId,date,"INSTALLMENT",FinanceMode.INSTALLMENT,periods,accounts,cardRules,{it}){_,_,_,_->null}

/** Shared by recorded CARD_ENTRY predictions and pending recurring purchases. */
internal fun cardEntrySchedule(event:EventEntity,accounts:List<AccountEntity>,rules:List<FinancialRuleEntity>):CardEntrySchedule =
    checkedCardRule(event.accountId,event.date,event.cardPaymentChoice,FinanceMode.valueOf(event.cardPaymentMode!!),
        event.cardPaymentPeriods,accounts,rules,{CardEntrySchedule(issue=it)}){rule,billing,payerId,count->
    if(event.cardPaymentChoice=="DEFERRED"&&YearMonth.parse(event.cardPaymentMonth)<billingDates(LocalDate.parse(event.date),billing).paymentMonth)
        return@checkedCardRule CardEntrySchedule(issue="plan.deferredMonth")
    val first=recordedSinglePaymentDate(event,rule)
    val dates=if(count==1)listOf(first.toString())else (0 until count).map{billing.monthlyPayment(first,it.toLong()).toString()}
    CardEntrySchedule(FinancialScheduleTerms(event.date,dates,additionalFees=event.cardPaymentFeeMinor?.let{listOf(AdditionalPeriodFee(1,it))}.orEmpty()),payerId)
}

internal suspend fun LedgerRepository.refreshCardPredictions(change:PreparedLedgerChange,stateProvider:(suspend ()->FinancialReviewState)? = null) {
    if(change.before!=null||change.event.cardPaymentChoice!=null)refreshCardEntryPrediction(change.event,change.before,stateProvider)
    refreshRefundedPurchase(change.event.bookId,change.event.id,stateProvider)
}
/** A refund changes what its purchase will be charged, whether it is saved, trashed or restored. */
internal suspend fun LedgerRepository.refreshRefundedPurchase(bookId:String,refundId:String,stateProvider:(suspend ()->FinancialReviewState)? = null) {
    val purchase=dao.settlement(bookId,refundId)?.originalEventId?.let{dao.event(bookId,it)}?:return
    if(purchase.cardPaymentMode!=null&&purchase.deletedAt==null)refreshCardEntryPrediction(purchase,stateProvider=stateProvider)
}

/** A local obligation only; writing it never creates money, income or a second purchase. [before] tells an
 * explicit statement-month change, already checked by [billingMonthMove], which may re-date an overdue forecast. */
internal suspend fun LedgerRepository.refreshCardEntryPrediction(event:EventEntity,before:EventEntity?=null,stateProvider:(suspend ()->FinancialReviewState)? = null) {
    val moved=before!=null && before.accountId==event.accountId && before.cardBillingMonth!=event.cardBillingMonth
    if(event.kind !in listOf(EntryKind.EXPENSE.name,EntryKind.TRANSFER.name))return
    var state=stateProvider?.invoke()?:financialReviewState(event.bookId)
    val account=state.ledger.accounts.first{it.id==event.accountId}
    val existing=state.finance.plans.filter{it.active&&it.sourceEventId==event.id}
    var old=existing.singleOrNull()
    if(existing.isNotEmpty()&&(old?.origin!="CARD_ENTRY"||state.finance.arrangements.any{it.originalPlanId==old!!.id||it.targetPlanId==old.id}))return
    if(old!=null) {
        val bills=state.finance.bills.filter{it.planId==old!!.id&&it.active}
        val ids=bills.map{it.id}.toSet()
        val protected=bills.any{it.confirmed||!moved&&it.date<LocalDate.now(clock).toString()}||state.finance.repaymentAllocations.any{it.billId in ids}
        if(protected||old.reconciliationJson!=null||state.finance.billAdjustments.any{it.billId in ids})return // Preserve real/overdue obligations; their explicit review path remains available.
        val expectedCount=if(event.cardPaymentMode=="SINGLE")1 else event.cardPaymentPeriods
        if(event.deletedAt!=null||old.mode!=event.cardPaymentMode||old.accountId!=account.id||expectedCount!=bills.size||event.historicalIncluded||account.type!=AccountType.CREDIT.name) {
            val retired=old.copy(active=false,revision=Math.addExact(old.revision,1))
            archiveExistingPlan(old,bills)
            val archived=bills.map{it.copy(active=false,revision=Math.addExact(it.revision,1))}
            db.financialDao().updatePlan(retired);archived.forEach{db.financialDao().updateBill(it)}
            archiveFinancialPlan(retired,archived,if(event.deletedAt!=null)"SOURCE_TRASHED"else"SOURCE_PAYMENT_CORRECTED",event.id)
            old=null;state=stateProvider?.invoke()?:financialReviewState(event.bookId)
        }
    }
    // A trashed source keeps no unprotected local prediction; restoring it regenerates one from current rules.
    if(!account.active||event.deletedAt!=null||event.historicalIncluded||account.type!=AccountType.CREDIT.name||event.cardPaymentMode !in listOf("SINGLE","INSTALLMENT"))return
    // Inactive applied members still own the source; editing it must not recreate a standalone plan.
    if(state.financialSourceOwned(event.id,old?.id))return
    val schedule=cardEntrySchedule(event,state.ledger.accounts,state.finance.rules)
    val input=cardPredictionInput(state,event,account,schedule,old?.id)?:return
    val review=prepareFinancialPrediction(state,input,confirmedBillingMove=moved&&old!=null)
    if(review.calculation is Calculation.Ready)writeFinancialPrediction(review,"SOURCE_UPDATED",event.id,origin="CARD_ENTRY")
}

internal fun cardPredictionInput(state:FinancialReviewState,event:EventEntity,account:AccountEntity,schedule:CardEntrySchedule,oldId:String?=null):FinancialPredictionInput? {
    val mode=FinanceMode.valueOf(event.cardPaymentMode!!)
    val terms=schedule.terms?:return null
    // A full refund clears an existing forecast; without one there is nothing to schedule.
    if(state.ledger.financialSourcePrincipal(event.id,account.id)?.minor?.let{it>0||it==0L&&oldId!=null}!=true)return null
    return FinancialPredictionInput(account.id,event.merchant.ifBlank{event.note.ifBlank{event.date}},mode,terms,sourceEventId=event.id,planId=oldId,currentArrangementConfirmed=true,additionalFeeUnknown=event.cardPaymentChoice=="DEFERRED"&&event.cardPaymentFeeMinor==null)
}

internal fun List<FinancialRuleEntity>.billingMonth(event:EventEntity):YearMonth? =
    event.cardBillingMonth?.let{YearMonth.parse(it)} ?: ruleBillingMonth(event.accountId,event.date,event.cardPaymentMode?:"SINGLE")

/** The closing month the account rules give a purchase date, ignoring any explicit statement month. */
internal fun List<FinancialRuleEntity>.ruleBillingMonth(accountId:String,date:String,mode:String):YearMonth? {
    val billing=cardRule(accountId,date,mode)?.definition()?.billing ?: billingBase(accountId,date)?.definition()?.billing ?:return null
    if(billing.issues().isNotEmpty())return null
    return YearMonth.from(billingDates(LocalDate.parse(date),billing).closingDate)
}

/** The payment mode under which this draft has its own statement month, or null when the choice has none. */
internal fun BookSnapshot.statementMonthMode(d:EntryDraft):String? {
    val choice=d.cardPaymentChoice?.let(CardPaymentChoice::valueOf)?.takeIf{it !in listOf(CardPaymentChoice.BONUS,CardPaymentChoice.DEFERRED)}?:return null
    if(d.historicalIncluded)return null
    // Saving keeps the version an unchanged automatic choice was recorded with.
    val old=d.id?.let(visibleById::get)
    val mode=if(choice==CardPaymentChoice.ACCOUNT_RULE&&retainCardPayment(old,d))old?.cardPaymentMode
        else resolvedCardPaymentMode(choice,cardRules.cardRule(d.accountId.orEmpty(),d.date,FinanceMode.REVOLVING.name)?.definition()?.revolving?.automatic)
    return mode?.takeIf{it in setOf(FinanceMode.SINGLE.name,FinanceMode.INSTALLMENT.name)}
}

internal fun EventEntity.movableCardPurchase()=!historicalIncluded && kind in setOf("EXPENSE","TRANSFER") &&
    cardPaymentMode in setOf("SINGLE","INSTALLMENT") && cardPaymentChoice !in setOf("BONUS","DEFERRED")

/** The explicit month when it places the purchase outside the period its date and rule give. */
internal fun List<FinancialRuleEntity>.carriedMonth(event:EventEntity):String? =
    event.cardBillingMonth?.takeIf{event.movableCardPurchase() && it!=ruleBillingMonth(event.accountId,event.date,event.cardPaymentMode?:"SINGLE")?.toString()}

/** Whether a purchase may take another statement month. The form, explicit moves and originals share this decision. */
internal sealed interface BillingMonthMove {
    data class Blocked(val reason:String):BillingMonthMove
    /** A null [forecast] records the month only: its period is unchanged, or the purchase has no schedule to re-date. */
    data class Allowed(val before:EventEntity,val event:EventEntity,val forecast:FinancialPredictionReview?):BillingMonthMove
}
internal fun BillingMonthMove.allowed():BillingMonthMove.Allowed=when(this) {
    is BillingMonthMove.Allowed->this
    is BillingMonthMove.Blocked->throw IllegalArgumentException(reason)
}

/** Why recorded obligations pin this purchase to its current period, or null when nothing does. */
internal fun BookSnapshot.billingMonthHold(finance:FinancialGraph,eventId:String):String? {
    val plan=finance.plans.singleOrNull{it.active&&it.sourceEventId==eventId}
    if(plan!=null && plan.origin!="CARD_ENTRY" || financialSourceOwned(finance,eventId,plan?.id))
        return "这笔已有办理或已并入余额池，归属账单月须保留 / 手続き済みまたはプール統合済みのため、請求締め月は変更できません"
    return "这笔的账单已确认、已关联还款或已办理变更，归属账单月须保留 / 請求の確定・支払充当・手続きがあるため、請求締め月は変更できません".takeIf{finance.periodSettled(eventId)}
}

/** A confirmed, paid, adjusted or arranged bill records a real obligation in its period. */
internal fun FinancialGraph.periodSettled(eventId:String):Boolean {
    // An arranged purchase keeps its original plan beside the new one.
    val plan=plans.filter{it.active&&it.sourceEventId==eventId}.let{if(it.size>1)return true else it.singleOrNull()}?:return false
    val own=bills.filter{it.active&&it.planId==plan.id}
    val ids=own.map{it.id}.toSet()
    return plan.origin!="CARD_ENTRY" || own.any{it.confirmed} || repaymentAllocations.any{it.billId in ids} || plan.reconciliationJson!=null ||
        billAdjustments.any{it.billId in ids} || arrangements.any{it.originalPlanId==plan.id||it.targetPlanId==plan.id}
}

/** The purchase's own period. A recorded bill keeps that of the rule it was made with, even after the rule was replaced. */
internal fun BookSnapshot.recordedMonth(finance:FinancialGraph,event:EventEntity):YearMonth? {
    val plan=finance.plans.singleOrNull{it.active&&it.sourceEventId==event.id}
    val first=finance.bills.filter{it.active&&it.planId==plan?.id}.minByOrNull{it.number}
    return first?.let{originalMonth(finance,requireNotNull(plan),it)?.minusMonths(it.number-1L)} ?: cardRules.billingMonth(event)
}

internal fun LedgerRepository.billingMonthMove(state:FinancialReviewState,eventId:String,month:String?):BillingMonthMove {
    val old=state.ledger.visibleById.getValue(eventId)
    val account=state.ledger.accounts.single{it.id==old.accountId}
    if(!account.active || account.type!="CREDIT" || !old.movableCardPurchase())
        return BillingMonthMove.Blocked("请选择普通一次付或分期消费 / 通常の一括・分割払いの利用を選んでください")
    val event=old.copy(cardBillingMonth=month,revision=Math.addExact(old.revision,1))
    val finance=state.finance
    val plan=finance.plans.singleOrNull{it.active&&it.sourceEventId==eventId}
    val bills=finance.bills.filter{it.active&&it.planId==plan?.id}
    if(state.ledger.cardRules.billingMonth(event)==state.ledger.recordedMonth(finance,old))return BillingMonthMove.Allowed(old,event,null)
    state.ledger.billingMonthHold(finance,eventId)?.let{return BillingMonthMove.Blocked(it)}
    if(plan!=null && (plan.accountId!=old.accountId || plan.mode!=old.cardPaymentMode || bills.size!=(if(plan.mode=="SINGLE")1 else old.cardPaymentPeriods)))
        return BillingMonthMove.Blocked("原预测与现在的卡或付款方式不同，请先处理原账单 / 予測が現在のカード・支払方法と異なります。先に元の請求を確認してください")
    val after=state.copy(ledger=state.ledger.copy(events=state.ledger.events.map{if(it.id==eventId)event else it}))
    // Without a plan nothing contradicts the month; it dates the forecast once the rule is complete.
    val input=cardPredictionInput(after,event,account,cardEntrySchedule(event,state.ledger.accounts,finance.rules),plan?.id)
        ?: return if(plan==null)BillingMonthMove.Allowed(old,event,null)
            else BillingMonthMove.Blocked("请先补全付款规则与付款银行 / 支払条件と引落口座を先に設定してください")
    val forecast=prepareFinancialPrediction(after,input,confirmedBillingMove=plan!=null)
    return when {
        forecast.calculation is Calculation.Ready->BillingMonthMove.Allowed(old,event,forecast)
        plan==null->BillingMonthMove.Allowed(old,event,null)
        else->BillingMonthMove.Blocked("无法重建受影响的账期 / 対象回を再計算できません")
    }
}

internal suspend fun LedgerRepository.writeBillingMonthMove(ledger:BookSnapshot,move:BillingMonthMove.Allowed) {
    val details=json.encodeToString(LedgerDetails.serializer(),ledger.entryDetails(move.event.id))
    dao.putEvent(move.event)
    dao.putRevision(RevisionEntity(move.event.bookId,id(),move.event.id,move.event.revision,clock.millis(),
        json.encodeToString(EventEntity.serializer(),move.before),json.encodeToString(EventEntity.serializer(),move.event),details,details,skipsDefaults=true))
    move.forecast?.let{writeFinancialPrediction(it,"SOURCE_BILLING_MONTH",move.event.id,"CARD_ENTRY")}
}

/** Explicit source-period correction. Posting dates, payment choice, actual amounts and fees stay on the purchase. */
internal suspend fun LedgerRepository.moveCardBillingMonth(bookId:String,eventId:String,month:String?) {
    month?.let{require(it.length==7&&YearMonth.parse(it).toString()==it)}
    val state=financialReviewState(bookId)
    val move=billingMonthMove(state,eventId,month).allowed()
    if(move.before.cardBillingMonth!=month)writeBillingMonthMove(state.ledger,move)
}

/** The month the user chose for a deferred payment, read back from its possibly shifted debit date. */
internal fun List<FinancialRuleEntity>.deferredMonth(source:EventEntity,debit:String):String {
    val billing=cardRule(source.accountId,source.date,"SINGLE")?.definition()?.billing?.takeIf{it.issues().isEmpty()}
    val date=LocalDate.parse(debit)
    return (billing?.debitMonth(date)?:YearMonth.from(date)).toString()
}

/** Billing terms that can date a card cycle: the shared base first, then each payment mode. */
internal fun List<FinancialRuleEntity>.cardBillings(accountId:String,date:String):Sequence<BillingRule> =
    (sequenceOf(billingBase(accountId,date))+sequenceOf(FinanceMode.SINGLE,FinanceMode.REVOLVING,FinanceMode.INSTALLMENT)
        .map{cardRule(accountId,date,it.name)}).mapNotNull{it?.definition()?.billing}

/** The closing month proven by the original's closing date, or by its payment date through the account rule. */
internal fun StatementFile.statedClosingMonth(rules:List<FinancialRuleEntity>):String? {
    val info=statement_info?:return null
    info.closing_date?.let{return it.take(7)}
    val payment=info.payment_date?.let(LocalDate::parse)?:return null
    val billing=rules.cardBillings(account_id,to).firstOrNull{it.paymentDay in 1..31&&(it.paymentMonthOffset?:-1)>=0}?:return null
    return billing.debitMonth(payment).minusMonths(requireNotNull(billing.paymentMonthOffset).toLong()).toString()
}

/** Japanese originals often print the payment month as their period, so the printed label is only a last resort. */
internal fun StatementFile.closingMonth(rules:List<FinancialRuleEntity>):String? =
    statedClosingMonth(rules)?:statement_info?.original_period

/** A component's printed period, read with the same labelling as its document's own period. */
internal fun StatementFile.componentMonth(c:StatementComponent,rules:List<FinancialRuleEntity>):String? {
    val printed=c.original_period?.let(YearMonth::parse)?:return null
    val label=statement_info?.original_period?.let(YearMonth::parse)
    val closing=statedClosingMonth(rules)?.let(YearMonth::parse)
    return (if(label==null||closing==null)printed else printed.plusMonths(label.until(closing,java.time.temporal.ChronoUnit.MONTHS))).toString()
}

/** The period a row's money belongs to: an earlier one named by its component, otherwise the document's own. */
internal fun StatementFile.rowPeriod(row:StatementRow,rules:List<FinancialRuleEntity>):String? =
    rowComponents(row).firstNotNullOfOrNull{componentMonth(it,rules)}?:closingMonth(rules)

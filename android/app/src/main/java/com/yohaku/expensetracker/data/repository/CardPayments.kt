package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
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

internal fun retainCardPayment(old:EventEntity?,draft:EntryDraft)=old!=null&&!draft.cardPaymentRecheck&&old.accountId==draft.accountId&&old.date==draft.date&&old.cardPaymentChoice==draft.cardPaymentChoice
internal suspend fun LedgerRepository.cardPayment(event:EventEntity,draft:EntryDraft,old:EventEntity?,account:AccountEntity):EventEntity {
    if(event.kind !in listOf(EntryKind.EXPENSE.name,EntryKind.TRANSFER.name)||account.type!=AccountType.CREDIT.name)return event
    val source=event.copy(cardBillingMonth=old?.takeIf{it.accountId==account.id}?.cardBillingMonth)
    val choice=draft.cardPaymentChoice?.let{CardPaymentChoice.valueOf(it)}?:return source
    val periods=if(choice==CardPaymentChoice.INSTALLMENT)draft.cardPaymentPeriods.toIntOrNull()?.also{require(it>0){"分期次数须大于0 / 分割回数は0より大きくしてください"}} else null
    if(choice==CardPaymentChoice.INSTALLMENT)require(periods!=null){"请填写分期次数 / 分割回数を入力してください"}
    if(choice==CardPaymentChoice.ACCOUNT_RULE&&retainCardPayment(old,draft))return source.copy(cardPaymentChoice=choice.name,cardPaymentMode=old!!.cardPaymentMode,cardPaymentRuleId=old.cardPaymentRuleId)
    val row=if(choice==CardPaymentChoice.ACCOUNT_RULE)db.financialDao().rules(event.bookId,account.id).cardRule(account.id,event.date,FinanceMode.REVOLVING.name)else null
    val automatic=row?.let{json.decodeFromString<FinancialRuleVersion>(it.json).revolving?.automatic}
    val mode=resolvedCardPaymentMode(choice,automatic)
    val single=if(choice in listOf(CardPaymentChoice.BONUS,CardPaymentChoice.DEFERRED))db.financialDao().rules(event.bookId,account.id).cardRule(account.id,event.date,"SINGLE")?.let{json.decodeFromString<FinancialRuleVersion>(it.json)}else null
    var month:String?=null;var fee:Long?=null
    if(choice==CardPaymentChoice.BONUS) {
        val date=single?.takeIf{bonusPaymentIssues(it.bonusPayments).isEmpty()}?.let{bonusPaymentDate(LocalDate.parse(event.date),it.bonusPayments)}
        require(date!=null){"需补齐ボーナス払い设置 / ボーナス払い設定の補完が必要です"}
        month=YearMonth.from(date).toString()
    }
    if(choice==CardPaymentChoice.DEFERRED) {
        require(single?.billing?.issues()?.isEmpty()==true){"需补齐一次付规则 / 一括払い条件の補完が必要です"}
        month=YearMonth.parse(draft.cardPaymentMonth).toString()
        deferredPaymentDate(LocalDate.parse(event.date),YearMonth.parse(month),single.billing!!)
        fee=draft.cardPaymentFee.takeIf{it.isNotBlank()}?.let{Money.parse(it,Currency.valueOf(account.currency)).minor}
        require(fee==null||fee>=0){"手续费不能为负 / 手数料は0以上にしてください"}
    }
    return source.copy(cardPaymentChoice=choice.name,cardPaymentMode=mode,cardPaymentRuleId=row?.id?:single?.id,cardPaymentPeriods=periods,cardPaymentMonth=month,cardPaymentFeeMinor=fee)
}

internal fun recordedSinglePaymentDate(event:EventEntity,rule:FinancialRuleVersion):LocalDate=when(event.cardPaymentChoice) {
    "BONUS"->requireNotNull(rule.billing).paymentCandidate(requireNotNull(bonusPaymentDate(LocalDate.parse(event.date),rule.bonusPayments)){"需补齐ボーナス払い设置 / ボーナス払い設定の補完が必要です"})
    "DEFERRED"->deferredPaymentDate(LocalDate.parse(event.date),YearMonth.parse(event.cardPaymentMonth!!),rule.billing!!)
    else->event.cardBillingMonth?.let { month->
        val billing=requireNotNull(rule.billing)
        billing.paymentCandidate(dayInMonth(YearMonth.parse(month).plusMonths(billing.paymentMonthOffset!!.toLong()),billing.paymentDay!!))
    }?:billingDates(LocalDate.parse(event.date),rule.billing!!).paymentDate
}

internal data class CardEntrySchedule(val terms:FinancialScheduleTerms?=null,val paymentAccountId:String?=null,val issue:String?=null)

/** Shared by recorded CARD_ENTRY predictions and pending recurring purchases. */
internal fun cardEntrySchedule(event:EventEntity,accounts:List<AccountEntity>,rules:List<FinancialRuleEntity>):CardEntrySchedule {
    val account=accounts.first{it.id==event.accountId}
    fun failed(issue:String)=CardEntrySchedule(issue=issue)
    val mode=FinanceMode.valueOf(event.cardPaymentMode!!)
    val incomplete=if(mode==FinanceMode.INSTALLMENT)"CARD_INSTALLMENT_RULE_INCOMPLETE"else if(event.cardPaymentChoice=="BONUS")"CARD_BONUS_RULE_INCOMPLETE"else "CARD_SINGLE_RULE_INCOMPLETE"
    val row=rules.cardRule(account.id,event.date,mode.name)?:return failed(incomplete)
    val rule=Json.decodeFromString<FinancialRuleVersion>(row.json)
    val billing=rule.billing?:return failed(incomplete)
    val payer=accounts.firstOrNull{it.id==billing.paymentAccountId}
        ?:return failed("CARD_PAYMENT_ACCOUNT_REQUIRED")
    if(AccountType.valueOf(payer.type).debt)return failed("CARD_PAYMENT_ACCOUNT_REQUIRED")
    if(!payer.active)return failed("CARD_PAYMENT_ACCOUNT_INACTIVE")
    if(rule.readiness()!=RuleReadiness.Complete)return failed(incomplete)
    if(event.cardPaymentChoice=="BONUS"&&(bonusPaymentIssues(rule.bonusPayments).isNotEmpty()||bonusPaymentDate(LocalDate.parse(event.date),rule.bonusPayments)==null))return failed(incomplete)
    val count=if(mode==FinanceMode.SINGLE)1 else event.cardPaymentPeriods?:return failed("CARD_INSTALLMENT_PERIODS_UNSUPPORTED")
    if(mode==FinanceMode.INSTALLMENT&&count !in rule.installment!!.supportedPeriods)return failed("CARD_INSTALLMENT_PERIODS_UNSUPPORTED")
    if(event.cardPaymentChoice=="DEFERRED"&&YearMonth.parse(event.cardPaymentMonth)<YearMonth.from(billingDates(LocalDate.parse(event.date),billing).paymentDate))
        return failed("plan.deferredMonth")
    val first=recordedSinglePaymentDate(event,rule)
    val dates=if(count==1)listOf(first.toString())else (0 until count).map{billing.monthlyPayment(first,it.toLong()).toString()}
    return CardEntrySchedule(FinancialScheduleTerms(event.date,dates,additionalFees=event.cardPaymentFeeMinor?.let{listOf(AdditionalPeriodFee(1,it))}.orEmpty()),payer.id)
}

/** A local obligation only; writing it never creates money, income or a second purchase. */
internal suspend fun LedgerRepository.refreshCardEntryPrediction(event:EventEntity,stateProvider:(suspend ()->FinancialReviewState)? = null) {
    if(event.kind !in listOf(EntryKind.EXPENSE.name,EntryKind.TRANSFER.name))return
    var state=stateProvider?.invoke()?:financialReviewState(event.bookId)
    val account=state.ledger.accounts.first{it.id==event.accountId}
    val existing=state.finance.plans.filter{it.active&&it.sourceEventId==event.id}
    var old=existing.singleOrNull()
    if(existing.isNotEmpty()&&(old?.origin!="CARD_ENTRY"||state.finance.arrangements.any{it.originalPlanId==old!!.id||it.targetPlanId==old.id}))return
    if(old!=null) {
        val bills=state.finance.bills.filter{it.planId==old!!.id&&it.active}
        val ids=bills.map{it.id}.toSet()
        val protected=bills.any{it.confirmed||it.date<LocalDate.now(clock).toString()}||state.finance.repaymentAllocations.any{it.billId in ids}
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
    val review=prepareFinancialPrediction(state,input)
    if(review.calculation is Calculation.Ready)writeFinancialPrediction(review,"SOURCE_UPDATED",event.id,origin="CARD_ENTRY")
}

internal fun cardPredictionInput(state:FinancialReviewState,event:EventEntity,account:AccountEntity,schedule:CardEntrySchedule,oldId:String?=null):FinancialPredictionInput? {
    val mode=FinanceMode.valueOf(event.cardPaymentMode!!)
    val terms=schedule.terms?:return null
    if(state.ledger.financialSourcePrincipal(event.id,account.id)?.minor?.let{it>0}!=true)return null
    return FinancialPredictionInput(account.id,event.merchant.ifBlank{event.note.ifBlank{event.date}},mode,terms,sourceEventId=event.id,planId=oldId,currentArrangementConfirmed=true,additionalFeeUnknown=event.cardPaymentChoice=="DEFERRED"&&event.cardPaymentFeeMinor==null)
}

internal fun List<FinancialRuleEntity>.billingMonth(event:EventEntity):YearMonth? {
    event.cardBillingMonth?.let{return YearMonth.parse(it)}
    val billing=cardRule(event.accountId,event.date,event.cardPaymentMode?:"SINGLE")
        ?.definition()?.billing ?: billingBase(event.accountId,event.date)?.definition()?.billing ?:return null
    if(billing.issues().isNotEmpty())return null
    return YearMonth.from(billingDates(LocalDate.parse(event.date),billing).closingDate)
}

/** Explicit source-period correction. Posting dates, payment choice, actual amounts and fees stay on the purchase. */
internal suspend fun LedgerRepository.moveCardBillingMonth(bookId:String,eventId:String,month:String?) {
    val state=financialReviewState(bookId)
    val old=state.ledger.visibleById.getValue(eventId)
    val account=state.ledger.accounts.single{it.id==old.accountId&&it.active&&it.type=="CREDIT"}
    require(old.kind in setOf("EXPENSE","TRANSFER") && !old.historicalIncluded &&
        old.cardPaymentMode in setOf("SINGLE","INSTALLMENT") && old.cardPaymentChoice !in setOf("BONUS","DEFERRED")){
        "请选择普通一次付或分期消费 / 通常の一括・分割払いの利用を選んでください"
    }
    month?.let{require(it.length==7&&YearMonth.parse(it).toString()==it)}
    if(old.cardBillingMonth==month)return
    val plan=state.finance.plans.singleOrNull{it.active&&it.sourceEventId==eventId}
    state.requireFinancialSourceAvailable(eventId,plan?.id)
    require(plan==null || plan.origin=="CARD_ENTRY"){"已有办理占用 / 手続き済みの予定があります"}
    val event=old.copy(cardBillingMonth=month,revision=Math.addExact(old.revision,1))
    val after=state.copy(ledger=state.ledger.copy(events=state.ledger.events.map{if(it.id==eventId)event else it}))
    val schedule=cardEntrySchedule(event,state.ledger.accounts,state.finance.rules)
    val input=requireNotNull(cardPredictionInput(after,event,account,schedule,plan?.id)){
        "请先补全付款规则与付款银行 / 支払条件と引落口座を先に設定してください"
    }
    val forecast=prepareFinancialPrediction(after,input,confirmedBillingMove=plan!=null)
    require(forecast.calculation is Calculation.Ready){"无法重建受影响的账期 / 対象回を再計算できません"}
    val details=json.encodeToString(LedgerDetails.serializer(),state.ledger.entryDetails(eventId))
    dao.putEvent(event)
    dao.putRevision(RevisionEntity(bookId,id(),eventId,event.revision,clock.millis(),
        json.encodeToString(EventEntity.serializer(),old),json.encodeToString(EventEntity.serializer(),event),details,details))
    writeFinancialPrediction(forecast,"SOURCE_BILLING_MONTH",eventId,"CARD_ENTRY")
}

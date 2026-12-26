package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.LocalDate

@Serializable data class FinancialPeriodProjection(val number:Int,val date:String,val principalMinor:Long,val feeMinor:Long,val basis:FinancialCalculationBasis)
@Serializable data class FinancialPredictionInput(
    val accountId:String,val name:String,val mode:FinanceMode,val terms:FinancialScheduleTerms,
    val sourceEventId:String?=null,val openingPrincipalMinor:Long?=null,val paymentAccountId:String?=null,val planId:String?=null,
    val currentArrangementConfirmed:Boolean=false,val facts:FinancialPredictionFacts?=null,val projections:List<FinancialPeriodProjection> = emptyList(),val pool:FinancialPoolInput?=null,val additionalFeeUnknown:Boolean=false,val confirmationIssues:List<String> = emptyList(),val confirmationBlockedBills:List<String> = emptyList()
)
/** A pool numbers its bills on their own; its payments refer to the place of the date in the schedule. */
private fun FinancialPredictionInput.scheduleNumber(number:Int,date:String)=if(pool==null)number else terms.paymentDates.indexOf(date)+1
internal fun FinancialPredictionInput.overduePrincipal(number:Int,date:String,principalMinor:Long,basis:FinancialCalculationBasis):Long =
    basis.overduePrincipal(scheduleNumber(number,date),principalMinor)
internal fun FinancialPredictionInput.paidAfterDue(number:Int,date:String,basis:FinancialCalculationBasis)=basis.paidAfterDue(scheduleNumber(number,date),date)
/** Overdue principal of the periods before [date], which the balance after that period still contains. */
internal fun FinancialPredictionInput.earlierOverduePrincipal(date:String):Long =
    projections.filter{it.date<date}.fold(0L){sum,p->Math.addExact(sum,overduePrincipal(p.number,p.date,p.principalMinor,p.basis))}
class FinancialPredictionReview internal constructor(
    internal val before:FinancialReviewState,val input:FinancialPredictionInput,val plan:FinancialPlanEntity,
    val calculation:Calculation<List<PredictedSchedulePeriod>>,val bills:List<FinancialBillEntity>,
    val retainedConfirmed:List<FinancialBillEntity>,val retainedOther:List<FinancialBillEntity>,val facts:FinancialPredictionFacts,val originalPrincipalMinor:Long,val withdrawn:List<FinancialBillEntity>,val sourceEstimated:Boolean
)

fun BookSnapshot.financialSourcePrincipal(eventId:String,accountId:String):Money? {
    val event=visibleById[eventId]?.takeIf{it.accountId==accountId}?:return null
    val original=accountMoney(event)
    val delta=confirmedRefunds[event.id].orEmpty().flatMap{storedPostingsByEvent[it.id].orEmpty()}
        .filter{it.confirmed&&it.accountId==accountId}.fold(0L){sum,p->Math.addExact(sum,p.deltaMinor)}
    return original.copy(minor=Math.addExact(original.minor,delta))
}

/** Fixed contracts lock the rule on agreement. Revolving periods use each version in their accrual window. */
internal fun FinancialPredictionInput.ruleWindow(bill:FinancialBillEntity,basis:FinancialCalculationBasis):AccrualWindow {
    if(basis.minimumBasisMinor!=null)return AccrualWindow(bill.date,bill.date)
    if(mode!=FinanceMode.REVOLVING&&mode!=FinanceMode.CREDIT_LINE) {
        val agreement=basis.agreementDate?:terms.agreementDate
        return AccrualWindow(agreement,agreement)
    }
    if(basis.start!=null&&basis.end!=null)return AccrualWindow(basis.start,basis.end)
    // Pool bill numbers remain stable across replanning. The payment date locates the terms for that period.
    val index=if(pool==null)bill.number-1 else terms.paymentDates.indexOf(bill.date)
    return terms.accrualWindows[index]
}

fun LedgerRepository.financialPredictionStale(s:BookSnapshot,finance:FinancialGraph,plan:FinancialPlanEntity):Boolean = predictionIssue(s,finance,plan)!=null

internal fun LedgerRepository.predictionIssue(s:BookSnapshot,finance:FinancialGraph,plan:FinancialPlanEntity,includeConfirmation:Boolean=true):String? =
    predictionEvidenceIssue(s,finance,plan,includeConfirmation)

internal fun predictionEvidenceIssue(s:BookSnapshot,finance:FinancialGraph,plan:FinancialPlanEntity,includeConfirmation:Boolean):String? {
    if(plan.origin=="POOL_MEMBER")return arrangementEvidenceIssue(s,finance,plan)
    if(plan.origin=="POOL_RETAINED")return arrangementEvidenceIssue(s,finance,plan)
    if(plan.origin=="POOL")return poolPredictionIssue(s,finance,plan,includeConfirmation)
    if(finance.arrangements.any{it.originalPlanId==plan.id})return null
    arrangementEvidenceIssue(s,finance,plan)?.let{return it}
    if(plan.reconciliation()?.input?.principalMinor==0L)return null
    val arranged=finance.arrangements.any{it.targetPlanId==plan.id}
    if(!arranged&&plan.sourceEventId!=null) {
        val source=s.visibleById[plan.sourceEventId]?:return "plan.sourceChanged"
        if(source.cardPaymentMode!=null&&source.cardPaymentMode!=plan.mode)return "plan.sourceChanged"
        if(plan.origin=="CARD_ENTRY"&&plan.mode=="INSTALLMENT"&&source.cardPaymentPeriods!=finance.bills.count{it.planId==plan.id&&it.active})return "plan.sourceChanged"
    }
    val input=plan.termsJson?.let{kotlinx.serialization.json.Json.decodeFromString<FinancialPredictionInput>(it)}?:return null
    val savedFacts=input.facts?:return "plan.missingBasis"
    val current=predictionFacts(s,finance,plan.id,input.sourceEventId,savedFacts.asOf)
        .withoutJoinedContract(savedFacts,plan.principalMinor.takeIf{!arranged&&input.sourceEventId==null})
    // A forecast bill can become retained by falling due or by receiving only interest.
    // Its amounts are still the generated projection, so the principal timeline has not moved.
    val adjusted=finance.billAdjustments.map{it.billId}.toSet()
    fun forecastOnly(row:PredictionBillFact)=!row.confirmed&&row.id !in adjusted&&
        input.projections.any{it.number==row.number&&it.date==row.date&&it.principalMinor==row.principalMinor&&it.feeMinor==row.feeMinor}
    val savedIds=savedFacts.retainedBills.map{it.id}.toSet()
    val currentIds=current.retainedBills.map{it.id}.toSet()
    val compared=current.copy(retainedBills=current.retainedBills.filterNot{it.id !in savedIds&&forecastOnly(it)}).forecastBasis()
    val basis=savedFacts.copy(retainedBills=savedFacts.retainedBills.filterNot{it.id !in currentIds&&forecastOnly(it)}).forecastBasis()
    if(compared!=basis)return "plan.factsChanged"
    input.sourceEventId?.takeUnless{arranged}?.let{id->
        val source=s.visibleEvents.firstOrNull{it.id==id}?:return "plan.sourceChanged"
        if(plan.origin=="CARD_ENTRY") {
            if(source.cardPaymentMode!=plan.mode)return "plan.sourceChanged"
            // The chosen month is contractual: a year-end debit can fall in the following month.
            if(source.cardPaymentChoice=="DEFERRED"&&(source.cardPaymentMonth!=input.terms.paymentDates.singleOrNull()?.let{finance.rules.deferredMonth(source,it)}||
                source.cardPaymentFeeMinor!=input.terms.additionalFees.singleOrNull()?.minor))return "plan.sourceChanged"
        }
        if(source.date!=input.terms.agreementDate||s.financialSourcePrincipal(id,plan.accountId)?.minor!=plan.principalMinor||source.accountId!=plan.accountId||source.historicalIncluded)return "plan.sourceChanged"
    }
    if(plan.origin=="OPENING"&&savedFacts.contract==null) {
        val account=s.accounts.first{it.id==plan.accountId}
        val other=finance.allocatedOpeningPrincipal(account.id,plan.id)
        if(other==null||(plan.principalMinor?:0L)>account.openingMinor-other)return "OPENING_PRINCIPAL"
    }
    val rules=finance.rules.filter{it.accountId==plan.accountId&&it.mode==plan.mode}.groupBy{it.effectiveFrom}.values.map{it.maxBy{v->v.version}}
    fun at(date:String)=rules.filter{it.effectiveFrom<=date}.maxByOrNull{it.effectiveFrom}?.id
    val preserved=savedFacts.retainedBills.map{it.id}.toSet()+input.confirmationBlockedBills
    val changedRule=finance.bills.filter{it.planId==plan.id&&it.active&&!it.confirmed&&it.id !in preserved&&it.basisJson!=null}.any{bill->
        val basis=kotlinx.serialization.json.Json.decodeFromString<FinancialCalculationBasis>(bill.basisJson!!)
        val w=input.ruleWindow(bill,basis)
        val expected=(listOfNotNull(at(w.start))+rules.filter{it.effectiveFrom>w.start&&it.effectiveFrom<=w.end}.map{it.id}).toSet()
        basis.ruleIds.toSet()!=expected||finance.rules.filter{it.id in basis.ruleIds}.any{kotlinx.serialization.json.Json.decodeFromString<FinancialRuleVersion>(it.json).readiness()!=RuleReadiness.Complete}
    }
    return if(changedRule)"interest.ruleVersion" else input.confirmationIssues.firstOrNull().takeIf{includeConfirmation&&input.confirmationBlockedBills.isNotEmpty()}
}

/** Uses account-currency obligations, never base-currency consumption statistics. */
private fun FinancialReviewState.sourcePrincipal(input:FinancialPredictionInput,account:AccountEntity,old:FinancialPlanEntity?):Pair<Long,Boolean> {
    finance.currentArrangements.firstOrNull{it.targetPlanId==old?.id}?.let{arrangement->
        val facts=predictionFacts(ledger,finance,old!!.id,old.sourceEventId,input.terms.agreementDate)
        require(input.terms.agreementDate==arrangement.effectiveDate){"请保留已办理生效日 / 手続き済みの適用日を維持してください"}
        return Math.subtractExact(arrangement.principalMinor,facts.refunds.fold(0L){sum,r->Math.addExact(sum,r.principalMinor)}) to false
    }
    input.sourceEventId?.let{eventId->
        val event=requireNotNull(ledger.visibleEvents.firstOrNull{it.id==eventId&&it.accountId==account.id}){"请选择本账户仍有效的记录 / この口座の有効な記録を選択してください"}
        require(event.isFinancialSource(account))
        require(input.terms.agreementDate==event.date){"消费日期已变化，请重新打开计划 / 利用日が変わりました。プランを開き直してください"}
        require(!event.historicalIncluded){"该记录已包含于期初，请使用期初欠款计划 / この記録は期首に含まれています。期首残高のプランを使用してください"}
        val settlement=ledger.settlements.firstOrNull{it.eventId==event.id}
        val original=ledger.accountMoney(event)
        require(original.currency.name==account.currency)
        return requireNotNull(ledger.financialSourcePrincipal(event.id,account.id)).minor to (settlement?.confirmed==false)
    }
    val amount=input.openingPrincipalMinor?:old?.principalMinor?:error("请填写期初已有本金 / 期首の既存元金を入力してください")
    require(amount>0)
    if(old?.origin!="MANUAL") {
        finance.requireOpeningPrincipal(account,amount,exceptPlanId=old?.id)
    }
    return amount to false
}

suspend fun LedgerRepository.previewFinancialPrediction(bookId:String,input:FinancialPredictionInput):FinancialPredictionReview=db.withTransaction {
    prepareFinancialPrediction(financialReviewState(bookId),input)
}

internal fun LedgerRepository.prepareFinancialPrediction(state:FinancialReviewState,requested:FinancialPredictionInput,keepBefore:String?=null,completedPeriods:MutableList<PredictedSchedulePeriod>?=null,confirmedBillingMove:Boolean=false):FinancialPredictionReview {
    if(requested.pool!=null)return prepareFinancialPool(state,requested,keepBefore=keepBefore,completedPeriods=completedPeriods)
    val cardSource=state.ledger.visibleEvents.firstOrNull{it.id==requested.sourceEventId&&it.cardPaymentChoice in listOf("BONUS","DEFERRED")}?.takeIf{requested.mode==FinanceMode.SINGLE&&state.finance.arrangements.none{a->a.targetPlanId==requested.planId}}
    val cardRule=cardSource?.let{state.finance.rules.cardRule(it.accountId,it.date,"SINGLE")}?.let{json.decodeFromString<FinancialRuleVersion>(it.json)}
    val cardIssue=when {
        cardSource==null->null
        cardSource.cardPaymentChoice=="BONUS"&&(cardRule==null||bonusPaymentIssues(cardRule.bonusPayments).isNotEmpty()||bonusPaymentDate(LocalDate.parse(cardSource.date),cardRule.bonusPayments)==null)->"bonus.settings"
        cardRule?.billing?.issues()?.isEmpty()!=true->"billing"
        else->null
    }
    val input=if(cardSource!=null&&cardIssue==null)requested.copy(terms=requested.terms.copy(paymentDates=listOf(recordedSinglePaymentDate(cardSource,cardRule!!).toString()),additionalFees=cardSource.cardPaymentFeeMinor?.let{listOf(AdditionalPeriodFee(1,it))}.orEmpty()),additionalFeeUnknown=cardSource.cardPaymentChoice=="DEFERRED"&&cardSource.cardPaymentFeeMinor==null)else requested
    val bookId=state.ledger.book.id
    val account=requireNotNull(state.ledger.accounts.firstOrNull{it.id==input.accountId}){"账户不属于本账本 / 別の帳簿の口座です"}
    requireMode(account,input.mode)
    input.paymentAccountId?.let{id->require(state.ledger.accounts.any{it.id==id&&it.active&&!AccountType.valueOf(it.type).debt}){"请选择本账本的资金账户 / この帳簿の資金口座を選択してください"}}
    require(input.name.isNotBlank()){"请输入计划名称 / プラン名を入力してください"}
    val old=input.planId?.let{id->requireNotNull(state.finance.plans.firstOrNull{it.id==id&&it.accountId==account.id&&it.active})}
    require(old!=null||input.mode !in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)||state.finance.plans.none{it.active&&it.origin=="POOL"&&it.accountId==account.id}){"本账户循环部分已由余额池计算，请从余额池更新 / この口座の循環分はプールで計算中です。プールから更新してください"}
    require(state.finance.arrangements.none{it.originalPlanId==old?.id}){"此安排已变更，保留的待付请核对原账单 / この予定は変更済みです。残した未払いは元の請求を確認してください"}
    require(old?.origin!="POOL_MEMBER"){"已并入账户余额池，请从原池核对 / 口座プールに統合済みです。元のプールから確認してください"}
    require(old?.origin!="POOL_RETAINED"){"此计划已归并余额池，请核对原账单并从余额池重算 / この予定は残高プールに統合済みです。元の請求を確認し、プールで再計算してください"}
    val incoming=state.finance.currentArrangements.firstOrNull{it.targetPlanId==old?.id}
    require(old!=null||input.currentArrangementConfirmed){"请确认这是平台当前已采用的安排；拟办理方案请先试算 / 返済先で現在適用中のプランであることを確認してください。変更予定は先に試算してください"}
    old?.termsJson?.let{saved->
        val previous=json.decodeFromString<FinancialPredictionInput>(saved)
        if(incoming!=null)require(input.terms.additionalFees.filter{it.minor!=0L}.sortedBy{it.number}==previous.terms.additionalFees.filter{it.minor!=0L}.sortedBy{it.number}){"重算须保留已办理手续费及所属账期；费用变更请记录已办理调整 / 再計算では手続き済みの手数料と対象回を維持してください。変更は手続き済みの変更として記録してください"}
        if(input.mode in listOf(FinanceMode.INSTALLMENT,FinanceMode.FIXED_LOAN))require(previous.terms.paymentDates.size==input.terms.paymentDates.size&&previous.terms.firstPeriodNumber==input.terms.firstPeriodNumber){"期数变更需记录已办理方案，不能仅重算覆盖 / 回数変更は手続き済みのプランとして記録してください。再計算だけでは変更できません"}
    }
    if(old!=null)require(old.mode==input.mode.name&&old.sourceEventId==input.sourceEventId){"重算不能改换债务来源或模式，请记录已办理变更 / 再計算で対象債務・方式は変更できません。手続き済みの変更を記録してください"}
    input.sourceEventId?.let{state.requireFinancialSourceAvailable(it,old?.id)}
    input.sourceEventId?.takeIf{incoming==null}?.let{source->state.finance.contracts.firstOrNull{it.fundingEventId==source}?.let{contract->
        require(contract.mode==input.mode.name){"计划方式须与借款合同一致，变更需单独记录已办理 / プランの方式は借入契約と一致させてください。変更は手続き済みとして別途記録してください"}
    }}
    val (principal,estimated)=state.sourcePrincipal(input,account,old)
    val existing=state.finance.bills.filter{it.planId==old?.id}
    val confirmed=existing.filter{it.confirmed}
    require(confirmed.all{it.number<=input.terms.paymentDates.size}){"新范围必须保留已确认账期 / 新しい範囲に確定済みの回を含めてください"}
    val versions=state.finance.rules.filter{it.accountId==account.id}.map{EffectiveFinancialRule(it.version,json.decodeFromString<FinancialRuleVersion>(it.json))}
    val protectedFacts=predictionFacts(state.ledger,state.finance,old?.id,input.sourceEventId,LocalDate.now(clock).toString())
    val facts=if(confirmedBillingMove) {
        require(old?.origin=="CARD_ENTRY" && old.reconciliationJson==null && protectedFacts.repayments.isEmpty() &&
            protectedFacts.billAdjustments.isEmpty() && existing.none{it.confirmed} &&
            state.finance.repaymentAllocations.none{a->existing.any{it.id==a.billId}} &&
            state.finance.arrangements.none{it.originalPlanId==old.id||it.targetPlanId==old.id}){
            "已确认、有关联付款或已有办理的账期须保留 / 確定・支払充当・手続き済みの請求回は維持してください"
        }
        protectedFacts.copy(retainedBills=emptyList())
    }else protectedFacts
    val earlier=existing.filter{it.active&&keepBefore!=null&&it.date<keepBefore&&facts.retainedBills.none{fact->fact.id==it.id}}
    val retainedPeriods=facts.retainedPeriods()+earlier.map{ConfirmedSchedulePeriod(it.number,it.principalMinor,it.feeMinor,it.totalMinor,LocalDate.parse(it.date))}
    val retainedIds=facts.retainedBills.map{it.id}.toSet()+earlier.map{it.id}
    require(facts.retainedBills.all{it.number<=input.terms.paymentDates.size}){"重算范围须保留已确认、有付款关联或已过期的账期 / 再計算の範囲には確定・支払関連・期日経過の請求を含めてください"}
    val gross=if(incoming!=null)incoming.principalMinor else if(input.sourceEventId!=null)state.ledger.accountMoney(state.ledger.visibleEvents.first{it.id==input.sourceEventId}).minor else principal
    val baselineIssue=old?.let{arrangementBaselineIssue(state.ledger,state.finance,it)}
    val result=if(cardSource!=null && requested.terms.hasPaymentBeforeSource())Calculation.Incomplete(listOf("plan.billBeforeSource"))
        else if(cardIssue!=null)Calculation.Incomplete(listOf(cardIssue))
        else if(baselineIssue!=null)Calculation.Incomplete(listOf(baselineIssue))
        else if(principal<0)Calculation.Incomplete(listOf("plan.noPrincipal"))
        else if(gross<=0)Calculation.Incomplete(listOf("plan.noPrincipal"))
        else if(incoming==null&&input.sourceEventId==null&&input.mode==FinanceMode.INSTALLMENT&&input.terms.remainingFeeMinor==null&&input.terms.overrides.size!=input.terms.paymentDates.size)Calculation.Incomplete(listOf("plan.remainingFees"))
        else reconciledSchedule(gross,input.mode,input.terms,versions,retainedPeriods,facts.principalFacts(),LocalDate.parse(facts.asOf),completedPeriods=completedPeriods)
    val periods=(result as? Calculation.Ready)?.value?:completedPeriods.orEmpty()
    val plan=FinancialPlanEntity(bookId,old?.id?:id(),account.id,input.name.trim(),input.mode.name,old?.origin?:if(input.sourceEventId==null)"OPENING"else"EVENT",
        input.sourceEventId,account.currency,principal,(!input.additionalFeeUnknown||existing.isNotEmpty()&&existing.all{it.confirmed||state.ledger.billOutstanding(it).settled})&&result is Calculation.Ready&&(periods.lastOrNull()?.period?.remainingPrincipalMinor?:Math.subtractExact(gross,facts.principalFacts().filter{it.date<=input.terms.paymentDates.last()}.fold(0L){sum,p->Math.addExact(sum,p.principalMinor)}))==0L,old?.createdAt?:clock.millis(),
        if(old==null)1 else Math.addExact(old.revision,1),true,json.encodeToString(input.copy(planId=old?.id,confirmationIssues=emptyList(),confirmationBlockedBills=emptyList(),facts=facts,projections=periods.map{FinancialPeriodProjection(it.period.number,it.period.date.toString(),it.period.principalMinor,it.period.feeMinor,it.basis)})),reconciliationJson=old?.reconciliationJson)
    val bills=periods.map{p->
        val previous=existing.firstOrNull{it.number==p.period.number}
        if(previous?.id in retainedIds) {
            val kept=requireNotNull(previous)
            if(kept.predictedTotalMinor!=null)kept.copy(active=true) else kept.copy(ruleVersionId=p.ruleId,predictedDate=p.period.date.toString(),
                predictedPrincipalMinor=p.period.principalMinor,predictedFeeMinor=p.period.feeMinor,predictedTotalMinor=p.period.totalMinor,
                basisJson=json.encodeToString(p.basis),revision=Math.addExact(kept.revision,1),active=true)
        }else FinancialBillEntity(bookId,previous?.id?:id(),plan.id,p.period.number,
            input.paymentAccountId?:versions.firstOrNull{it.rule.id==p.ruleId}?.rule?.billing?.paymentAccountId,
            p.ruleId,p.period.date.toString(),p.period.principalMinor,if(input.additionalFeeUnknown)null else p.period.feeMinor,p.period.totalMinor,json.encodeToString(p.basis.copy(additionalFeeUnknown=input.additionalFeeUnknown,
                previousFeeInclusiveTotalMinor=previous?.takeIf{input.additionalFeeUnknown&&old?.currency==account.currency&&
                    old?.sourceEventId==input.sourceEventId&&it.predictedDate==p.period.date.toString()&&it.predictedPrincipalMinor==p.period.principalMinor}
                    ?.let{prior->
                        if(prior.predictedFeeMinor!=null)prior.predictedTotalMinor
                        else prior.basisJson?.let{raw->json.decodeFromString<FinancialCalculationBasis>(raw).previousFeeInclusiveTotalMinor}
                            ?:input.sourceEventId?.let{state.ledger.legacyDeferredFees[DeferredFeePeriod(it,prior.id,prior.date,p.period.principalMinor,account.currency)]}
                    })),
            null,null,null,null,null,if(previous==null)1 else Math.addExact(previous.revision,1))
    }
    val withdrawn=existing.filter{result is Calculation.Ready&&it.active&&it.id !in retainedIds&&it.number !in bills.map{b->b.number}}.map{it.copy(active=false,revision=Math.addExact(it.revision,1))}
    return FinancialPredictionReview(state,input,plan,result,bills,confirmed,existing.filter{it.id in retainedIds&&!it.confirmed},facts,gross,withdrawn,estimated)
}

suspend fun LedgerRepository.commitFinancialPrediction(review:FinancialPredictionReview):String?=db.withTransaction {
    require(review.calculation is Calculation.Ready)
    if(financialReviewState(review.plan.bookId)!=review.before)return@withTransaction null
    writeFinancialPrediction(review,"RECALCULATED")
}

internal suspend fun LedgerRepository.writeFinancialPrediction(review:FinancialPredictionReview,reason:String,causeEventId:String?=null,origin:String?=null,adoptMembers:Boolean=true):String {
    val dao=db.financialDao()
    if(adoptMembers&&review.input.pool!=null)writeFinancialPoolAdoption(review)
    review.before.finance.plans.firstOrNull{it.id==review.plan.id}?.let{old->archiveExistingPlan(old,review.before.finance.bills.filter{it.planId==old.id},predictionFacts(review.before.ledger,review.before.finance,old.id,old.sourceEventId,LocalDate.now(clock).toString()))}
    val plan=if(origin==null)review.plan else review.plan.copy(origin=origin)
    val existed=review.before.finance.plans.any{it.id==plan.id}
    if(!existed)dao.insertPlan(plan)else dao.updatePlan(plan)
    for(bill in review.bills) {
        val old=dao.bill(bill.bookId,bill.id)
        if(old==null)dao.insertBills(listOf(bill))else if(old!=bill)dao.updateBill(bill)
    }
    review.withdrawn.forEach{dao.updateBill(it)}
    archiveFinancialPlan(plan,dao.bills(review.plan.bookId,review.plan.id),if(!existed)"CREATED"else reason,causeEventId,review.facts)
    return review.plan.id
}


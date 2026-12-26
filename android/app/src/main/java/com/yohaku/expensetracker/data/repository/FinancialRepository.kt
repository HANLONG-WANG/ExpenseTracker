package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.domain.model.SchemaRange
import com.yohaku.expensetracker.domain.model.SchemaFormat
import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.AccountType
import com.yohaku.expensetracker.domain.model.EntryKind
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import java.time.LocalDate
import java.time.ZoneId

internal data class FinancialReviewState(val ledger:BookSnapshot,val finance:FinancialGraph,val limits:CreditLimitGraph)
internal suspend fun LedgerRepository.financialReviewState(bookId:String,includeTrashedBook:Boolean=false,preserveLedgerInputs:Boolean=false):FinancialReviewState {
    val book=(if(includeTrashedBook)dao.storedBook(bookId)else dao.book(bookId))?:error("账本不存在 / 帳簿がありません")
    val graph=db.financialDao().graph(bookId).first()!!
    val limits=db.creditLimitDao().graph(bookId).first()!!
    val ledger=snapshot(book).first()
    // Financial comparisons omit appearance/drafts; commands also need the original editable inputs.
    return FinancialReviewState(if(preserveLedgerInputs)ledger else ledger.reviewState(),graph.copy(
        book=graph.book.copy(theme="",language=""),requests=graph.requests.sortedBy{it.id},storedRules=graph.storedRules.sortedBy{it.id},plans=graph.plans.sortedBy{it.id},
        bills=graph.bills.sortedBy{it.id},validations=graph.validations.sortedBy{it.id},contracts=graph.contracts.sortedBy{it.id},repayments=graph.repayments.sortedBy{it.eventId},repaymentAllocations=graph.repaymentAllocations.sortedBy{it.id},contractPlans=graph.contractPlans.sortedBy{it.planId},arrangements=graph.arrangements.sortedBy{it.id},billAdjustments=graph.billAdjustments.sortedBy{it.id}),limits.copy(book=limits.book.copy(theme="",language=""),configs=limits.configs.sortedBy{it.id},groups=limits.groups.sortedBy{it.id},members=limits.members.sortedBy{it.accountId},recoveries=limits.recoveries.sortedBy{it.id},observations=limits.observations.sortedBy{it.id}))
}

class FinancialRuleReview internal constructor(
    internal val before:FinancialReviewState,val rule:FinancialRuleVersion,val version:Int,
    internal val row:FinancialRuleEntity,val untilExclusive:String?,val asOf:String,
    internal val impacts:List<RulePlanImpact>
) {
    val periods=impacts.flatMap{it.periods}
    val retainedFacts=impacts.flatMap{it.facts}.distinctBy{it.id}
    val issues=impacts.flatMap{it.issues}.distinct()
    val retainedConfirmedBills=before.finance.bills.filter{it.confirmed&&periods.any{p->p.billId==it.id}}
    val affectedPredictions=before.finance.bills.filter{bill->periods.any{it.billId==bill.id&&it.reason in setOf("confirmation.rebuilt","confirmation.withdrawn")}}
    val readiness:RuleReadiness get()=rule.readiness() }

internal fun requireMode(account:AccountEntity,mode:FinanceMode) {
    val allowed=if(account.type==AccountType.CREDIT.name)setOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)
        else if(account.type==AccountType.LOAN.name)setOf(FinanceMode.FIXED_LOAN,FinanceMode.CREDIT_LINE)else emptySet()
    require(account.active&&mode in allowed){"请选择相应的信用卡或贷款账户 / 対応するカード・ローン口座を選択してください"}
}

internal suspend fun LedgerRepository.requirePaymentAccount(bookId:String,id:String?) {
    if(id==null)return
    val account=dao.account(bookId,id)
    require(account!=null&&account.active&&!AccountType.valueOf(account.type).debt){"请选择本账本的资金账户 / この帳簿の資金口座を選択してください"}
}

suspend fun LedgerRepository.previewFinancialRule(bookId:String,accountId:String,input:FinancialRuleVersion):FinancialRuleReview=db.withTransaction {
    require(input.bookId==bookId&&input.accountId==accountId)
    val state=financialReviewState(bookId)
    val account=requireNotNull(state.ledger.accounts.firstOrNull{it.id==accountId}){"账户不属于本账本 / 別の帳簿の口座です"}
    requireMode(account,input.mode)
    input.requireValidRates()
    if(input.technicalSources.isNotEmpty()) {
        val sources=input.technicalSources.associate { it.field to it.source }
        val actual=input.toForm(com.yohaku.expensetracker.domain.model.Currency.valueOf(account.currency))
        require(sources.size==input.technicalSources.size && sources.all{(key,source)->
            key in technicalDefaults && actual[key].isNotBlank() &&
                (source!=TechnicalSource.SYSTEM_DEFAULT || input.technicalDefaultsVersion==1 && actual[key]==technicalDefaults[key])
        }){"请核对技术参数的实际值、来源与版本 / 技術設定の値・根拠・版を確認してください"}
    }
    LocalDate.parse(input.effectiveFrom);ZoneId.of(input.zoneId)
    input.deadlines.forEach{deadline->
        deadline.instant()
        require(input.mode==deadline.changeType){"变更期限须属于当前配置模式 / 変更締切は設定中の方式を指定してください"}
        val bill=state.finance.bills.firstOrNull{it.id==deadline.billId}
        require(bill!=null&&state.finance.plans.any{it.id==bill.planId&&it.accountId==accountId}){"请选择本账户的具体账期 / この口座の対象請求を選択してください"}
    }
    val scope = if (input.billingBaseOnly) BILLING_BASE else input.mode.name
    if (input.billingBaseOnly) {
        require(input.mode in setOf(FinanceMode.SINGLE,FinanceMode.CREDIT_LINE) && input.billingBaseId == null)
        require(input.billing != null && input.billing.issues().isEmpty()){
            "请填完结账日、扣款日和付款账户；当月扣款时，扣款日不能早于结账日 / 締日・引落日・引落口座をすべて入力してください。当月引落の場合、引落日は締日以降にしてください"
        }
        require(input.copy(id="", billing=null, billingBaseOnly=false) ==
            FinancialRuleVersion("",bookId,accountId,input.mode,input.effectiveFrom,input.zoneId))
    }
    val base = input.billingBaseId?.let { id ->
        require(input.mode != FinanceMode.FIXED_LOAN)
        requireNotNull(state.finance.storedRules.billingBase(accountId,input.effectiveFrom)?.takeIf{it.id==id}){
            "账户的账单日设置已变化，请重新选择 / 口座の締日設定が変わりました。選び直してください"
        }
    }
    val stored = input.copy(id=id())
    val rule = stored.copy(billing=base?.definition()?.billing?.withExceptions(stored.billing) ?: stored.billing)
    rule.revolving?.percentagePayment?.let{p->
        require(rule.billing?.paymentDay?.let{it in p.allowedPaymentDays}!=false){"付款日超出规则范围 / 選択した返済日は条件の対象外です"}
    }
    requirePaymentAccount(bookId,rule.billing?.paymentAccountId)
    val old=state.finance.storedRules.filter{it.accountId==accountId&&it.mode==scope}
    val version=Math.addExact(old.maxOfOrNull{it.version}?:0,1)
    val until=old.filter{it.effectiveFrom>rule.effectiveFrom}.minOfOrNull{it.effectiveFrom}
    val row=FinancialRuleEntity(bookId,rule.id,accountId,scope,version,rule.effectiveFrom,json.encodeToString(stored),clock.millis())
    val asOf=LocalDate.now(clock).toString()
    FinancialRuleReview(state,rule,version,row,until,asOf,if(input.billingBaseOnly)emptyList() else rulePlanImpacts(state,rule,listOf(row),until,asOf))
}

/** Incomplete rules may be stored. Their readiness remains explicit, never "validated". */
suspend fun LedgerRepository.commitFinancialRule(review:FinancialRuleReview):String?=db.withTransaction {
    val r=review.rule
    if(LocalDate.now(clock).toString()!=review.asOf||financialReviewState(r.bookId)!=review.before)return@withTransaction null
    db.financialDao().insertRule(review.row)
    writeRuleImpacts(review)
    r.id
}

internal suspend fun LedgerRepository.writeRuleImpacts(review:FinancialRuleReview) {
    for(impact in review.impacts)impact.forecast?.let{forecast->
        writeFinancialPrediction(forecast,"RULE_UPDATED",origin="CARD_ENTRY".takeIf{impact.backfill},adoptMembers=false)
    }
}

suspend fun LedgerRepository.effectiveFinancialRule(bookId:String,accountId:String,mode:FinanceMode,date:LocalDate):FinancialRuleVersion? {
    val selected=db.financialDao().rules(bookId,accountId).filter{it.mode==mode.name&&it.effectiveFrom<=date.toString()}
        .maxWithOrNull(compareBy<FinancialRuleEntity>{it.effectiveFrom}.thenBy{it.version})?:return null
    return json.decodeFromString(selected.json)
}

/** Partial known schedules are useful even when total debt or its breakdown is unknown. */
@kotlinx.serialization.Serializable data class KnownBillInput(
    @SchemaFormat("date") val date:String,@SchemaRange(minimum=0) val totalMinor:Long,@SchemaRange(minimum=0) val principalMinor:Long?=null,@SchemaRange(minimum=0) val feeMinor:Long?=null,val paymentAccountId:String?=null
)
@kotlinx.serialization.Serializable data class ManualFinancialPlanInput(
    val accountId:String,val name:String,val mode:FinanceMode,val periods:List<KnownBillInput>,
    @SchemaRange(minimum=1) val principalMinor:Long?=null,val complete:Boolean=false,val opening:Boolean=false,val sourceEventId:String?=null
)
class ManualFinancialPlanReview internal constructor(
    internal val before:FinancialReviewState,val plan:FinancialPlanEntity,val bills:List<FinancialBillEntity>
)

internal fun validateKnownBill(input:KnownBillInput) {
    LocalDate.parse(input.date)
    require(input.totalMinor>=0&&input.principalMinor?.let{it>=0}!=false&&input.feeMinor?.let{it>=0}!=false){"金额不能为负 / 金額は0以上にしてください"}
    if(input.principalMinor!=null&&input.feeMinor!=null)require(Math.addExact(input.principalMinor,input.feeMinor)==input.totalMinor){"本金与费用合计不符 / 元金と手数料の合計が一致しません"}
    require(input.principalMinor?.let{it<=input.totalMinor}!=false&&input.feeMinor?.let{it<=input.totalMinor}!=false){"金额构成中的单项超过总额 / 金額の内訳に合計を超える項目があります"}
}

suspend fun LedgerRepository.previewManualFinancialPlan(bookId:String,input:ManualFinancialPlanInput):ManualFinancialPlanReview=db.withTransaction {
    val state=financialReviewState(bookId)
    val account=requireNotNull(state.ledger.accounts.firstOrNull{it.id==input.accountId}){"账户不属于本账本 / 別の帳簿の口座です"}
    requireMode(account,input.mode)
    require(state.finance.plans.none{it.active&&it.origin=="POOL"&&it.accountId==account.id&&it.mode==input.mode.name}){"本账户循环部分已由余额池计算，请从余额池更新 / この口座の循環分はプールで計算中です。プールから更新してください"}
    require(input.name.isNotBlank()&&input.periods.isNotEmpty()){ "请输入计划名称和至少一期金额 / プラン名と1回以上の支払額を入力してください" }
    input.periods.forEach { validateKnownBill(it);requirePaymentAccount(bookId,it.paymentAccountId) }
    require(input.periods.zipWithNext().all{(a,b)->a.date<b.date}){"请按还款日期顺序填写 / 支払日順に入力してください"}
    require(input.principalMinor?.let{it>0}!=false){"总本金应大于零，不清楚就留空 / 元金の合計は0より大きくしてください。不明なら空欄にしてください"}
    if(input.complete) {
        require(input.principalMinor!=null&&input.periods.all{it.principalMinor!=null}){"完整计划需要本金资料 / 全期間のプランには元金の情報が必要です"}
        require(input.periods.fold(0L){sum,p->Math.addExact(sum,p.principalMinor!!)}==input.principalMinor){"逐期本金与计划本金不符 / 各回の元金合計がプラン元金と一致しません"}
    }else if(input.principalMinor!=null) {
        require(input.periods.fold(0L){sum,p->Math.addExact(sum,p.principalMinor?:0)}<=input.principalMinor){"各期本金加起来超过了总本金 / 各回の元金の合計が元金の合計を超えています"}
    }
    require(!input.opening||input.sourceEventId==null)
    if(input.opening)state.finance.requireOpeningPrincipal(account,input.principalMinor,input.periods.fold(0L){sum,p->Math.addExact(sum,p.principalMinor?:0)})
    input.sourceEventId?.let{eventId->
        val event=state.ledger.visibleEvents.firstOrNull{it.id==eventId}
        require(event!=null&&event.accountId==account.id&&event.isFinancialSource(account)){"请选择本账户的消费或借入记录 / この口座の支出・借入記録を選択してください"}
        state.requireFinancialSourceAvailable(eventId)
    }
    input.sourceEventId?.let{source->state.finance.contracts.firstOrNull{it.fundingEventId==source}?.let{contract->
        require(contract.mode==input.mode.name){"计划方式须与借款合同一致，变更需单独记录已办理 / プランの方式は借入契約と一致させてください。変更は手続き済みとして別途記録してください"}
    }}
    val plan=FinancialPlanEntity(bookId,id(),account.id,input.name.trim(),input.mode.name,
        if(input.opening)"OPENING" else if(input.sourceEventId!=null)"EVENT" else "MANUAL",input.sourceEventId,account.currency,input.principalMinor,input.complete,clock.millis())
    val bills=input.periods.mapIndexed{index,p->FinancialBillEntity(bookId,id(),plan.id,index+1,p.paymentAccountId,null,
        null,null,null,null,null,p.date,p.principalMinor,p.feeMinor,p.totalMinor,clock.millis())}
    ManualFinancialPlanReview(state,plan,bills)
}

suspend fun LedgerRepository.commitManualFinancialPlan(review:ManualFinancialPlanReview):String?=db.withTransaction {
    if(financialReviewState(review.plan.bookId)!=review.before)return@withTransaction null
    db.financialDao().insertPlan(review.plan)
    db.financialDao().insertBills(review.bills)
    val created=review.before.finance.copy(plans=review.before.finance.plans+review.plan,bills=review.before.finance.bills+review.bills)
    archiveFinancialPlan(review.plan,review.bills,"CREATED",facts=predictionFacts(review.before.ledger,created,review.plan.id,review.plan.sourceEventId,LocalDate.now(clock).toString()))
    review.plan.id
}

class BillConfirmationReview internal constructor(
    internal val before:FinancialReviewState,val original:FinancialBillEntity,val bill:FinancialBillEntity,
    internal val updates:List<ConfirmationPlanUpdate>,val kind:String,val asOf:String
) {
    val periods=updates.flatMap{it.periods}.distinctBy{it.billId}
    val issues get()=updates.flatMap{it.issues}.distinct()
    val retainedFacts=buildList<ConfirmationRetainedFact> {
        val f=before.finance
        val ids=periods.map{it.billId}.toSet()+bill.id
        val payments=f.repaymentAllocations.filter{it.billId in ids}.map{it.eventId}.toSet()
        for(e in before.ledger.visibleEvents.filter{it.id in payments}) {
            val bank=before.ledger.accounts.first{it.id==e.accountId}
            add(ConfirmationRetainedFact(e.id,"confirmation.paid",e.date,bank.name,e.amountMinor,e.currency))
        }
        for(id in updates.flatMap{it.arrangementIds}.distinct()) {
            val change=f.currentArrangements.first{it.id==id}
            val plan=f.plans.first{it.id==change.targetPlanId}
            add(ConfirmationRetainedFact(id,"confirmation.arranged",change.effectiveDate,plan.name,change.principalMinor,plan.currency))
        }
        for(update in updates)for(change in poolInput(update.plan)?.paymentChanges.orEmpty()) {
            add(ConfirmationRetainedFact(change.id,"confirmation.poolPayment",change.effectiveDate,update.plan.name,change.setting.paymentMinor,update.plan.currency))
        }
    }.sortedWith(compareBy<ConfirmationRetainedFact>{it.date}.thenBy{it.id})
    val totalDifferenceMinor:Long? get()=bill.comparablePredictedTotal()?.let{Math.subtractExact(bill.confirmedTotalMinor!!,it)}
    val dateChanged:Boolean? get()=bill.predictedDate?.let{it!=bill.confirmedDate}
}

/** Also used for an explicit correction of a confirmed bill; rule edits never take this path. */
suspend fun LedgerRepository.previewFinancialBillConfirmation(bookId:String,billId:String,input:KnownBillInput):BillConfirmationReview=db.withTransaction {
    val state=financialReviewState(bookId)
    val old=state.finance.bills.firstOrNull{it.id==billId}?:error("账单不存在 / 請求がありません")
    require(old.active){"此预测已退出当前计划 / この予測は現在のプランから除外されています"}
    validateKnownBill(input);requirePaymentAccount(bookId,input.paymentAccountId)
    if(state.ledger.appliedRepaymentAllocations().any{it.billId==old.id&&it.finalBillFeeMinor!=null})
        require(input.principalMinor==old.principalMinor){"请先核对提前结清记录，再调整本金 / 元金を変更する前に繰上完済の記録を確認してください"}
    val next=old.copy(paymentAccountId=input.paymentAccountId,confirmedDate=input.date,confirmedPrincipalMinor=input.principalMinor,
        confirmedFeeMinor=input.feeMinor,confirmedTotalMinor=input.totalMinor,confirmedAt=clock.millis(),revision=Math.addExact(old.revision,1))
    val unchanged=old.totalMinor==next.totalMinor&&old.principalMinor==next.principalMinor&&old.feeMinor==next.feeMinor&&
        old.date==next.date&&old.paymentAccountId==next.paymentAccountId
    val after=state.copy(finance=state.finance.copy(bills=state.finance.bills.map{if(it.id==old.id)next else it}))
    val owner=state.finance.plans.first{it.id==old.planId}
    val affected=listOf(owner)+state.finance.plans.filter{it.active&&it.origin=="POOL"&&it.accountId==owner.accountId&&it.mode==owner.mode&&owner.origin=="POOL_RETAINED"}
    val updates=affected.map{confirmationUpdate(state,after,it,old,next,unchanged)}
    val kind=when{next.principalMinor==null->"plan.confirmedPrincipal";unchanged->"confirmation.original";else->"confirmation.changed"}
    BillConfirmationReview(state,old,next,updates,kind,LocalDate.now(clock).toString())
}

suspend fun LedgerRepository.commitFinancialBillConfirmation(review:BillConfirmationReview):Boolean=db.withTransaction {
    val state=review.before
    if(LocalDate.now(clock).toString()!=review.asOf||financialReviewState(review.bill.bookId)!=state)return@withTransaction false
    val dao=db.financialDao()
    val existing=state.finance.bills.associateBy{it.id}
    for(update in review.updates) {
        val old=state.finance.plans.first{it.id==update.plan.id}
        archiveExistingPlan(old,existing.values.filter{it.planId==old.id},predictionFacts(state.ledger,state.finance,old.id,old.sourceEventId,review.asOf))
    }
    dao.updateBill(review.bill)
    val updatedBills=existing.toMutableMap()
    updatedBills[review.bill.id]=review.bill
    for(update in review.updates) {
        dao.updatePlan(update.plan)
        for(b in update.bills) {
            if(b.id in existing)dao.updateBill(b)else dao.insertBills(listOf(b))
            updatedBills[b.id]=b
        }
    }
    val updated=state.finance.copy(plans=state.finance.plans.map{p->review.updates.firstOrNull{it.plan.id==p.id}?.plan?:p},bills=updatedBills.values.toList())
    for(update in review.updates) {
        val p=update.plan
        archiveFinancialPlan(p,updated.bills.filter{it.planId==p.id},"BILL_CONFIRMED",facts=predictionFacts(state.ledger,updated,p.id,p.sourceEventId,review.asOf))
    }
    true
}

/** The stored forecast can be a principal-only estimate, even after the actual bill was confirmed. */
internal fun FinancialBillEntity.comparablePredictedTotal()=predictedTotalMinor?.takeUnless{predictedFeeWasUnknown()}

suspend fun LedgerRepository.validateFinancialRule(bookId:String,billId:String):FinancialRuleValidationEntity=db.withTransaction {
    val bill=db.financialDao().bill(bookId,billId)?:error("账单不存在 / 請求がありません")
    require(bill.confirmed&&bill.ruleVersionId!=null&&bill.predictedDate!=null&&bill.predictedTotalMinor!=null){"需要同一期的预测与确认账单 / 同じ回の予測と確定請求が必要です"}
    val predicted=requireNotNull(bill.comparablePredictedTotal()){"原预测的手续费未知，无法核对账单合计 / 元の予測の手数料が不明なため、請求合計を照合できません"}
    val validation=FinancialRuleValidationEntity(bookId,id(),bill.ruleVersionId,bill.id,bill.revision,
        if(bill.confirmedPrincipalMinor!=null&&bill.predictedPrincipalMinor!=null)Math.subtractExact(bill.confirmedPrincipalMinor,bill.predictedPrincipalMinor)else null,
        if(bill.confirmedFeeMinor!=null&&bill.predictedFeeMinor!=null)Math.subtractExact(bill.confirmedFeeMinor,bill.predictedFeeMinor)else null,
        Math.subtractExact(bill.confirmedTotalMinor!!,predicted),bill.confirmedDate!=bill.predictedDate,clock.millis())
    db.financialDao().insertValidation(validation);validation
}

/** A later discrepancy or a changed bill invalidates an earlier passing comparison. */
fun FinancialGraph.ruleValidationStatus(ruleId:String):String {
    var status="UNVERIFIED"
    for(check in validations.filter{it.ruleVersionId==ruleId}){
        val bill=bills.firstOrNull{it.id==check.billId&&it.revision==check.billRevision}?:continue
        if(check.dateChanged||check.principalDifferenceMinor?.let{it!=0L}==true)return "DIFFERENT"
        // Older validation rows may have compared the actual total with just the predicted principal.
        if(bill.comparablePredictedTotal()==null){status="INCOMPLETE";continue}
        if(check.totalDifferenceMinor!=0L||check.feeDifferenceMinor?.let{it!=0L}==true)return "DIFFERENT"
        if(check.principalDifferenceMinor==null||check.feeDifferenceMinor==null)status="INCOMPLETE"
        else if(status=="UNVERIFIED")status="VERIFIED"
    }
    return status
}

internal enum class ComparedAmount { FEE, PRINCIPAL, TOTAL }
internal data class RuleDeviation(val amount:ComparedAmount,val minor:Long,val date:String)

/** Compare consecutive bills of one plan using the same rule and amount component. */
internal fun FinancialGraph.repeatedRuleDeviation(ruleId:String):RuleDeviation? {
    val rule=rules.firstOrNull{it.id==ruleId}?.definition()?:return null
    if(rule.technicalSources.none{it.source==TechnicalSource.SYSTEM_DEFAULT})return null
    fun difference(b:FinancialBillEntity,amount:ComparedAmount):Long? {
        val (actual,predicted)=when(amount){
            ComparedAmount.FEE->b.confirmedFeeMinor to b.predictedFeeMinor?.takeUnless{b.predictedFeeWasUnknown()}
            ComparedAmount.PRINCIPAL->b.confirmedPrincipalMinor to b.predictedPrincipalMinor
            ComparedAmount.TOTAL->b.confirmedTotalMinor to b.comparablePredictedTotal()
        }
        return if(actual==null||predicted==null)null else actual-predicted
    }
    return bills.filter{it.active && it.confirmed && it.ruleVersionId==ruleId}.groupBy{it.planId}.values.mapNotNull{group->
        val pair=group.sortedByDescending{it.number}.take(2)
        if(pair.size!=2 || pair[0].number!=pair[1].number+1)return@mapNotNull null
        ComparedAmount.entries.firstNotNullOfOrNull{amount->
            val last=difference(pair[0],amount)?:return@firstNotNullOfOrNull null
            val prior=difference(pair[1],amount)?:return@firstNotNullOfOrNull null
            if(last!=0L && last.compareTo(0L)==prior.compareTo(0L))RuleDeviation(amount,last,pair[0].date)else null
        }
    }.maxByOrNull{it.date}
}

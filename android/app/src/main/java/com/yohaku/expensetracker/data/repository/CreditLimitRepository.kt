package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.*

@Serializable data class CreditLimitInput(val accountId:String,@SchemaRange(minimum=0) val totalMinor:Long?,@SchemaRange(minimum=0) val installmentMinor:Long?,@SchemaRange(minimum=0) val revolvingMinor:Long?,val sharing:CreditLimitSharing?,@SchemaRange(minimum=0) val combinedMinor:Long?,
    @SchemaFormat("date") val effectiveFrom:String,@SchemaFormat("date") val basisDate:String,@SchemaRange(minimum=0) val usedTotalMinor:Long?,@SchemaRange(minimum=0) val usedInstallmentMinor:Long?,@SchemaRange(minimum=0) val usedRevolvingMinor:Long?,val recovery:LimitRecovery?,val usageBasis:CreditLimitUsageBasis?,@SchemaFormat("zone-id") val zoneId:String,val usageStart:CreditLimitUsageStart?=null,@SchemaRange(minimum=0) val recoveryDelayDays:Int=0,val basisCheck:LimitBasisCheck?=null)
@Serializable data class GroupObservationAdoption(val observationId:String,val previousRevision:Int,val evidence:String)
@Serializable data class CreditLimitGroupInput(val name:String,val currency:Currency,@SchemaRange(minimum=0) val totalMinor:Long?,@SchemaRange(minimum=0) val usedMinor:Long?,@SchemaFormat("date") val basisDate:String,val accountIds:List<String>,val id:String?=null,val adoption:GroupObservationAdoption?=null)
@Serializable data class CreditLimitRecoveryInput(val accountId:String,val eventId:String,@SchemaFormat("date") val date:String,@SchemaRange(minimum=1) val principalMinor:Long,@SchemaRange(minimum=0) val installmentMinor:Long?,@SchemaRange(minimum=0) val revolvingMinor:Long?)
@Serializable data class CreditLimitGroupArchive(val group:CreditLimitGroupEntity,val accountIds:List<String>)
class CreditLimitReview internal constructor(internal val before:FinancialReviewState,val config:CreditLimitConfigEntity?,val group:CreditLimitGroupEntity?,val members:List<String>,val recovery:CreditLimitRecoveryEntity?,val observation:CreditLimitObservationEntity?,val estimate:AccountCreditLimit?,val groupEstimate:GroupCreditLimit?)

private fun checkAmounts(vararg amounts:Long?){require(amounts.filterNotNull().all{it>=0}){"额度和占用金额不能为负 / 利用枠・使用額は0以上にしてください"}}
private fun FinancialReviewState.account(id:String)=requireNotNull(ledger.accounts.firstOrNull{it.id==id&&it.active&&AccountType.valueOf(it.type).debt}){"请选择本账本启用的债务账户 / この帳簿の有効な借入口座を選択してください"}
private fun LedgerRepository.today(zone:String)=LocalDate.now(clock.withZone(ZoneId.of(zone))).toString()

/** A decision covers one previously unanchored movement. Other late entries stay pending. */
fun CreditLimitConfigEntity.revisedInput(check:LimitBasisCheck,effective:String):CreditLimitInput {
    val movement=requireNotNull(check.movement)
    fun revised(old:Long?,delta:Long?)=if(check.decision==LimitBasisDecision.ALREADY_INCLUDED)old
        else if(old==null||delta==null)null else Math.addExact(old,delta)
    return CreditLimitInput(accountId,totalMinor,installmentMinor,revolvingMinor,sharing?.let(CreditLimitSharing::valueOf),
        combinedMinor,effective,basisDate,revised(usedTotalMinor,movement.total),revised(usedInstallmentMinor,movement.installment),
        revised(usedRevolvingMinor,movement.revolving),recovery?.let(LimitRecovery::valueOf),usageBasis?.let(CreditLimitUsageBasis::valueOf),
        zoneId,usageStart?.let(CreditLimitUsageStart::valueOf),recoveryDelayDays,check)
}

private fun LedgerRepository.checkedAnchor(state:FinancialReviewState,input:CreditLimitInput,basis:List<LimitMovement>,today:String):LimitAnchor {
    val check=input.basisCheck?:return LimitAnchor(basis)
    val old=state.limits.currentConfig(input.accountId,today)
    require(input.effectiveFrom==today && old?.id==check.previousConfigId && check.evidence.isNotBlank()){
        "请核对当前基准版本并注明依据 / 現在の基準版と確認根拠を指定してください"
    }
    if(check.decision==LimitBasisDecision.ADOPT_OBSERVATION){
        val obs=state.limits.observations.single{it.id==check.observationId && it.accountId==input.accountId}
        require(check.movement==null && input.basisDate==OffsetDateTime.parse(obs.observedAt).toLocalDate().toString())
        fun available(cap:Long?,used:Long?)=if(cap!=null && used!=null)(cap-used).coerceAtLeast(0) else null
        val total=available(input.totalMinor,input.usedTotalMinor)
        val sub=when{
            obs.scope=="TOTAL" || input.sharing==CreditLimitSharing.TOTAL_ONLY->total
            input.sharing==CreditLimitSharing.SHARED_SUBPOOL->available(input.combinedMinor,
                input.usedInstallmentMinor?.let{x->input.usedRevolvingMinor?.let{Math.addExact(x,it)}})
            obs.scope=="INSTALLMENT"->available(input.installmentMinor,input.usedInstallmentMinor)
            else->available(input.revolvingMinor,input.usedRevolvingMinor)
        }
        val group=state.limits.members.find{it.accountId==input.accountId}?.let{m->state.limits.groups.single{it.id==m.groupId}}
        val groupAvailable=group?.takeIf{it.basisDate<=input.basisDate}?.let{
            groupCreditLimit(state.ledger,state.finance,state.limits,it.id,input.basisDate).total.availableMinor
        }
        require(total!=null && sub!=null && (group==null || groupAvailable!=null) &&
            minOf(total,sub,groupAvailable?:Long.MAX_VALUE)==obs.availableMinor &&
            (input.sharing!=null || state.account(input.accountId).type==AccountType.LOAN.name) &&
            input.recovery!=null && input.usageStart!=null && input.usageBasis==CreditLimitUsageBasis.PRINCIPAL_ONLY){
            "请核实同一范围的上限、实际占用、共享限制及恢复规则 / 同じ対象の枠・実使用額・共通枠の制限・回復条件を確認してください"
        }
        // Start from what was recorded at observation time. Later backfills still need individual review.
        val envelope=json.decodeFromString<List<String?>>(obs.basisJson)
        val captured=json.decodeFromString<Map<String,List<String?>>>(requireNotNull(envelope.first())).getValue(input.accountId)
        val observedMoves=json.decodeFromString<List<LimitMovement>>(requireNotNull(captured[1]))
        val observedIds=observedMoves.map{it.id}.toSet()
        val atObservation=basis.filter{it.id in observedIds}
        require(observedMoves.all{it in atObservation}){
            "观测时的记录已变，请重新记录平台值 / 確認時の記録が変更されています。返済先の値を再確認してください"
        }
        return LimitAnchor(atObservation,check,group?.id,group?.revision)
    }
    requireNotNull(old)
    val anchor=json.decodeFromString<LimitAnchor>(old.basisJson)
    val m=requireNotNull(check.movement)
    require(anchor.movements.all{it in basis} && check.observationId==null && m.date<old.basisDate && m in basis && anchor.movements.none{it.id==m.id} &&
        input==old.revisedInput(check,today) && (check.decision!=LimitBasisDecision.NOT_INCLUDED || m.total!=null && input.usedTotalMinor!=null)){
        "补记或基准已变化，请重新核对 / 遡及記録または基準が変更されています。再確認してください"
    }
    return anchor.copy(movements=(anchor.movements+m).sortedBy{it.id},check=check)
}

suspend fun LedgerRepository.previewCreditLimit(bookId:String,input:CreditLimitInput):CreditLimitReview=db.withTransaction {
    val state=financialReviewState(bookId);val a=state.account(input.accountId)
    checkAmounts(input.totalMinor,input.installmentMinor,input.revolvingMinor,input.combinedMinor,input.usedTotalMinor,input.usedInstallmentMinor,input.usedRevolvingMinor)
    require(input.recoveryDelayDays>=0){"恢复天数必须大于等于0 / 回復日数は0以上にしてください"}
    val now=today(input.zoneId);require(LocalDate.parse(input.basisDate)<=LocalDate.parse(now)&&LocalDate.parse(input.effectiveFrom)<=LocalDate.parse(now)){"日期不能晚于今天 / 日付は今日以前にしてください"}
    require(input.basisDate<=input.effectiveFrom){"已用额度的日期不能晚于生效日 / 利用中の額の日付は適用日以前にしてください"}
    input.usedTotalMinor?.let{total->require(listOfNotNull(input.usedInstallmentMinor,input.usedRevolvingMinor).all{it<=total}){"分期或循环还款的已用额度不能超过总已用额度 / 分割・リボの利用中の額は合計以内にしてください"}}
    if(input.usedTotalMinor!=null&&input.usedInstallmentMinor!=null&&input.usedRevolvingMinor!=null)require(Math.addExact(input.usedInstallmentMinor,input.usedRevolvingMinor)<=input.usedTotalMinor){"分期与循环还款的已用额度合计不能超过总已用额度 / 分割・リボの利用中の額の合計は総額以内にしてください"}
    require(a.type==AccountType.CREDIT.name||input.installmentMinor==null&&input.revolvingMinor==null&&input.combinedMinor==null&&input.usedInstallmentMinor==null&&input.usedRevolvingMinor==null)
    val version=(state.limits.configs.filter{it.accountId==a.id}.maxOfOrNull{it.version}?:0)+1
    val basis=creditLimitMovements(state.ledger,state.finance,state.limits,a.id,input.basisDate,input.recovery?.name,input.usageStart?.name,input.recoveryDelayDays)
    val c=CreditLimitConfigEntity(bookId,id(),a.id,version,input.effectiveFrom,a.currency,input.totalMinor,input.installmentMinor,input.revolvingMinor,input.sharing?.name,input.combinedMinor,
        input.basisDate,input.usedTotalMinor,input.usedInstallmentMinor,input.usedRevolvingMinor,json.encodeToString(checkedAnchor(state,input,basis,now)),input.recovery?.name,input.usageBasis?.name,input.usageStart?.name,input.zoneId,clock.millis(),input.recoveryDelayDays)
    val next=state.limits.copy(configs=state.limits.configs+c)
    CreditLimitReview(state,c,null,emptyList(),null,null,accountCreditLimit(state.ledger,state.finance,next,a.id,now),null)
}
suspend fun LedgerRepository.previewCreditLimitGroup(bookId:String,input:CreditLimitGroupInput):CreditLimitReview=db.withTransaction {
    val state=financialReviewState(bookId);checkAmounts(input.totalMinor,input.usedMinor)
    require(input.name.isNotBlank()){"请填写共享额度组的名称 / 共通枠の名前を入力してください"}
    require(input.accountIds.distinct().size==input.accountIds.size){"同一账户不能重复加入 / 同じ口座を重複して追加できません"}
    require(input.accountIds.size>=2){"共享额度至少要有 2 个账户 / 共通枠には口座が 2 件以上必要です"}
    require(LocalDate.parse(input.basisDate)<=LocalDate.now(clock)){"日期不能晚于今天 / 日付は今日以前にしてください"}
    val old=input.id?.let{id->requireNotNull(state.limits.groups.firstOrNull{it.id==id})}
    require(old==null||old.currency==input.currency.name){"共享池币种不可直接改写 / 共通枠の通貨は直接変更できません"}
    val selected=input.accountIds.map{state.account(it)}
    require(selected.all{it.currency==input.currency.name}){"共享额度只组合相同币种账户，不按参考汇率拼接 / 共通枠は同じ通貨の口座のみ指定してください"}
    require(state.limits.members.none{it.accountId in input.accountIds&&it.groupId!=old?.id}){"账户已属于另一共享额度池 / 別の共通枠に所属している口座があります"}
    val configs=selected.associate{it.id to state.limits.currentConfig(it.id,input.basisDate)?.id}
    val movements=selected.associate{a->val config=state.limits.currentConfig(a.id,input.basisDate);a.id to creditLimitMovements(state.ledger,state.finance,state.limits,a.id,input.basisDate,config?.recovery,config?.usageStart,config?.recoveryDelayDays?:0)}
    input.adoption?.let{check->
        val obs=state.limits.observations.single{it.id==check.observationId && it.groupId==requireNotNull(old).id}
        require(old?.revision==check.previousRevision && check.evidence.isNotBlank() && input.basisDate==OffsetDateTime.parse(obs.observedAt).toLocalDate().toString())
        require(input.usedMinor!=null && input.totalMinor!=null && (input.totalMinor-input.usedMinor).coerceAtLeast(0)==obs.availableMinor){
            "总额度减去已用，要等于平台显示的可用额 / 総枠から利用中の額を引いた額を、返済先の利用可能額と一致させてください"
        }
        require(state.limits.members.filter{it.groupId==old.id}.map{it.accountId}.toSet()==input.accountIds.toSet() &&
            creditLimitObservationBasis(state,null,old.id,input.basisDate)==obs.basisJson &&
            configs.values.all{id->state.limits.configs.any{it.id==id && it.recovery!=null && it.usageStart!=null && it.usageBasis=="PRINCIPAL_ONLY"}}){
            "请重新核对共享组成员、配置和观测日记录 / 共通枠の所属口座・条件・確認日の記録を再確認してください"
        }
    }
    val g=CreditLimitGroupEntity(bookId,old?.id?:id(),input.name.trim(),input.currency.name,input.totalMinor,input.usedMinor,input.basisDate,json.encodeToString(GroupLimitAnchor(configs,movements,input.adoption)),(old?.revision?:0)+1,clock.millis())
    val next=state.limits.copy(groups=state.limits.groups.filter{it.id!=g.id}+g,members=state.limits.members.filter{it.groupId!=g.id}+input.accountIds.map{CreditLimitGroupMemberEntity(bookId,it,g.id)})
    CreditLimitReview(state,null,g,input.accountIds,null,null,null,groupCreditLimit(state.ledger,state.finance,next,g.id,LocalDate.now(clock).toString()))
}
suspend fun LedgerRepository.previewCreditLimitRecovery(bookId:String,input:CreditLimitRecoveryInput):CreditLimitReview=db.withTransaction {
    val state=financialReviewState(bookId);val a=state.account(input.accountId)
    val payment=requireNotNull(limitPayments(state.ledger,state.finance,a.id).firstOrNull{it.eventId==input.eventId})
    val principal=requireNotNull(payment.principalMinor){"请先核对实际归还本金，不能按实付总额恢复额度 / 実返済元金を先に確認してください。出金総額で枠を回復しません"}
    checkAmounts(input.installmentMinor,input.revolvingMinor);require(input.principalMinor>0){"请填写恢复的本金 / 回復する元金を入力してください"}
    require(listOfNotNull(input.installmentMinor,input.revolvingMinor).all{it<=input.principalMinor}){"分期或循环还款的恢复额不能超过恢复的本金 / 分割・リボの回復額は回復する元金以内にしてください"}
    val config=state.limits.currentConfig(a.id,LocalDate.now(clock).toString())
    require(input.date>=payment.date&&LocalDate.parse(input.date)<=LocalDate.parse(today(config?.zoneId?:clock.zone.id))){"恢复日要在付款日到今天之间 / 回復日は支払日から今日までにしてください"}
    val prior=state.limits.recoveries.filter{it.accountId==a.id&&it.eventId==payment.eventId&&it.voidedAt==null}
    require(prior.all{it.sourceProof==payment.proof}){"已有恢复确认的付款资料已变，请先核查并作废旧确认 / 既存の枠回復確認の支払根拠が変わっています。確認して旧確認を無効にしてください"}
    require(Math.addExact(prior.fold(0L){sum,r->Math.addExact(sum,r.principalMinor)},input.principalMinor)<=principal){"额度恢复不能超过此付款尚未确认恢复的本金 / この支払の未回復確認元金を超える枠回復はできません"}
    payment.installmentMinor?.let{known->input.installmentMinor?.let{n->require(Math.addExact(prior.sumOf{it.installmentMinor?:0},n)<=known){"分期部分的恢复额超过了这笔还款里的分期本金 / 分割分の回復額が、この返済の分割元金を超えています"}}}
    payment.revolvingMinor?.let{known->input.revolvingMinor?.let{n->require(Math.addExact(prior.sumOf{it.revolvingMinor?:0},n)<=known){"循环部分的恢复额超过了这笔还款里的循环本金 / リボ分の回復額が、この返済のリボ元金を超えています"}}}
    if(input.installmentMinor!=null&&input.revolvingMinor!=null)require(Math.addExact(input.installmentMinor,input.revolvingMinor)<=input.principalMinor){"分期和循环部分加起来超过了恢复的本金 / 分割分とリボ分の合計が回復する元金を超えています"}
    require(a.type==AccountType.CREDIT.name||input.installmentMinor==null&&input.revolvingMinor==null)
    val r=CreditLimitRecoveryEntity(bookId,id(),a.id,payment.eventId,input.date,input.principalMinor,input.installmentMinor,input.revolvingMinor,payment.proof,clock.millis())
    val next=state.limits.copy(recoveries=state.limits.recoveries+r)
    CreditLimitReview(state,null,null,emptyList(),r,null,accountCreditLimit(state.ledger,state.finance,next,a.id,LocalDate.now(clock).toString()),null)
}
internal fun LedgerRepository.creditLimitObservationBasis(state:FinancialReviewState,accountId:String?,groupId:String?,date:String):String {
    val ids=accountId?.let{listOf(it)}?:state.limits.members.filter{it.groupId==groupId}.map{it.accountId}.sorted()
    val data=ids.associateWith{id->val c=state.limits.currentConfig(id,date);listOf(c?.id,json.encodeToString(creditLimitMovements(state.ledger,state.finance,state.limits,id,date,c?.recovery,c?.usageStart,c?.recoveryDelayDays?:0)))}
    return json.encodeToString(listOf(json.encodeToString(data),groupId?.let{id->state.limits.groups.first{it.id==id}.revision.toString()}))
}
suspend fun LedgerRepository.previewCreditLimitObservation(bookId:String,accountId:String?,groupId:String?,scope:String,availableMinor:Long,observedAt:String):CreditLimitReview=db.withTransaction {
    val state=financialReviewState(bookId);require((accountId!=null)!=(groupId!=null));checkAmounts(availableMinor)
    require(scope in listOf("TOTAL","INSTALLMENT","REVOLVING"));require(groupId==null||scope=="TOTAL")
    accountId?.let{state.account(it)};groupId?.let{id->require(state.limits.groups.any{it.id==id})}
    require(Instant.parse(observedAt)<=clock.instant()){"观测时间不能在未来 / 確認時刻を未来に設定できません"}
    val date=OffsetDateTime.parse(observedAt).toLocalDate().toString()
    val obs=CreditLimitObservationEntity(bookId,id(),accountId,groupId,scope,availableMinor,observedAt,creditLimitObservationBasis(state,accountId,groupId,date),clock.millis())
    CreditLimitReview(state,null,null,emptyList(),null,obs,null,null)
}
suspend fun LedgerRepository.commitCreditLimit(review:CreditLimitReview):Boolean=db.withTransaction {
    if(financialReviewState(review.before.ledger.book.id)!=review.before)return@withTransaction false
    val dao=db.creditLimitDao()
    review.config?.let{dao.insertConfig(it)}
    review.group?.let{g->dao.putGroup(g);dao.clearMembers(g.bookId,g.id);dao.insertMembers(review.members.map{CreditLimitGroupMemberEntity(g.bookId,it,g.id)});dao.insertGroupRevision(CreditLimitGroupRevisionEntity(g.bookId,g.id,g.revision,json.encodeToString(CreditLimitGroupArchive(g,review.members)),clock.millis()))}
    review.recovery?.let{dao.insertRecovery(it)};review.observation?.let{dao.insertObservation(it)}
    true
}
suspend fun LedgerRepository.voidCreditLimitRecovery(bookId:String,id:String)=db.withTransaction {
    require(db.creditLimitDao().graph(bookId).first()!!.recoveries.any{it.id==id&&it.voidedAt==null})
    db.creditLimitDao().voidRecovery(bookId,id,clock.millis())
}

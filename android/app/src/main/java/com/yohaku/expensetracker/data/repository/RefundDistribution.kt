package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.activity.apportion
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable data class RefundChoice(val method:String,val amounts:Map<String,String> = emptyMap(),val target:String?=null,val expected:String?=null)
@Serializable data class PortionValue(val party:String,val minor:Long,val base:Long,val friendId:String?=null)
data class PaymentSource(val key:String,val activityId:String?,val title:String,val date:String,val currency:String,
    val amount:Long,val base:Long?,val payer:String,val parts:List<PortionValue>,val categoryId:String?,val revision:Int,
    val eventId:String?=null,val treatId:String?=null,val splitId:String?=null,val active:Boolean=true) {
    fun owns(r:RefundRule)=when{
        eventId!=null->r.originalEventId==eventId
        treatId!=null->r.treatId==treatId
        else->r.splitId==splitId
    }
}
fun BookSnapshot.source(event:EventEntity):PaymentSource {
    val treat=treats.find{it.eventId==event.id}
    val split=sharedPayments.find{it.eventId==event.id&&it.deletedAt==null}
    require(treat==null||split==null){"请先解除原分摊 / 元の分担を解除してください"}
    val raw=when{
        treat!=null->parts(treat)
        split!=null->parts(split)
        else->listOf(PortionValue("ME",event.amountMinor,event.baseMinor))
    }
    require(raw.sumOf{it.minor}==event.amountMinor){"请先调整分摊金额 / 分担額を調整してください"}
    val values=if(raw.sumOf{it.base}==event.baseMinor)raw else {
        val bases=apportion(event.baseMinor,raw.map{it.minor.toBigDecimal()})
        raw.mapIndexed{i,v->v.copy(base=bases[i])}
    }
    return PaymentSource("E:"+event.id,activityByEvent[event.id],event.merchant.ifBlank{event.note.ifBlank{path(event.categoryId)}},
        event.date,event.currency,event.amountMinor,event.baseMinor,"ME",values,event.categoryId,event.revision,eventId=event.id,active=event.deletedAt==null)
}
fun BookSnapshot.parts(t:TreatEntity):List<PortionValue> {
    val saved=Json.decodeFromString<Map<String,String>>(t.weightsJson).keys
    val ids=refundRules.filter{it.treatId==t.id||t.eventId!=null&&it.originalEventId==t.eventId}.map{it.id}.toSet()
    val prior=refundShares.filter{it.refundId in ids}.sortedBy{it.position}.map{it.party}
    val order=(listOf("ME")+prior+saved+participants.filter{it.activityId==t.activityId}.sortedBy{it.position}.map{it.friendId}).distinct()
    return allocations.filter{it.treatId==t.id}.sortedBy{order.indexOf(it.participant).takeIf{it>=0}?:Int.MAX_VALUE}
        .map{PortionValue(it.participant,it.amountMinor,it.baseMinor,it.friendId)}
}
fun BookSnapshot.parts(t:SharedPayment)=ownerParts.filter{it.splitId==t.id}.sortedBy{it.position}
    .map{PortionValue(it.party,it.minor,it.baseMinor?:0,it.friendId)}
fun BookSnapshot.source(t:TreatEntity):PaymentSource = t.eventId?.let{source(eventById.getValue(it))}?:PaymentSource(
    "T:"+t.id,t.activityId,t.name,t.date,t.currency,t.amountMinor,t.baseMinor,requireNotNull(t.payerFriendId),parts(t),null,t.revision,
    treatId=t.id,active=t.deletedAt==null)
fun BookSnapshot.source(t:SharedPayment):PaymentSource=t.eventId?.let{source(eventById.getValue(it))}?:PaymentSource(
    "S:"+t.id,t.activityId,t.title,t.date,t.currency,t.amountMinor,t.baseMinor,t.payer,parts(t),t.categoryId,t.revision,
    splitId=t.id,active=t.deletedAt==null)
fun BookSnapshot.paymentSources(a:String)=activityExpenses(a).map{source(it)}+
    liveTreats(a).filter{it.eventId==null}.map{source(it)}+
    sharedPayments.filter{it.activityId==a&&it.eventId==null&&it.deletedAt==null}.map{source(it)}
fun RefundRule.choice()=RefundChoice(method,assigned?.let{Json.decodeFromString<Map<String,Long>>(it)}
    ?.mapValues{Money(Currency.valueOf(currency),it.value).decimal.toPlainString()}.orEmpty(),target)
fun BookSnapshot.benefits(id:String)=refundShares.filter{it.refundId==id}.sortedBy{it.position}
fun BookSnapshot.activeReturns(p:PaymentSource)=refundRules.filter{p.owns(it)&&it.status=="CONFIRMED"&&
    (it.eventId==null||it.eventId in visibleById)}.sortedBy{it.sequence}
fun BookSnapshot.netParts(p:PaymentSource):List<PortionValue> {
    val paid=activeReturns(p)
    val refunded=if(p.eventId!=null)confirmedRefunds[p.eventId].orEmpty().sumOf{it.amountMinor} else paid.sumOf{it.amountMinor}
    if(p.eventId!=null&&p.parts.singleOrNull()?.party=="ME"){
        return listOf(PortionValue("ME",p.amount-refunded,netExpense(eventById.getValue(p.eventId))))
    }
    if(refunded==p.amount) {
        val difference=(p.base?:0)-if(p.eventId==null)paid.sumOf{it.baseMinor}else confirmedRefunds[p.eventId].orEmpty().sumOf{it.baseMinor}
        return listOf(PortionValue(p.payer,0,difference,p.parts.find{it.party==p.payer}?.friendId))
    }
    val byParty=paid.flatMap{benefits(it.id)}.groupBy{it.party}
    return p.parts.map{part->
        val credits=byParty[part.party].orEmpty()
        part.copy(minor=part.minor-credits.sumOf{it.minor},base=part.base-credits.sumOf{it.baseMinor})
    }
}

/** Reproduce the confirmation sequence, even across trash and restore. Pending amounts never reduce weights. */
internal fun BookSnapshot.replay(p:PaymentSource,now:Long,edit:String?=null,choice:RefundChoice?=null,
    other:RefundRule?=null):BookSnapshot {
    val previous=refundRules.filter(p::owns)
    val remaining=p.parts.associate{it.party to it.minor}.toMutableMap()
    val rules=previous.associateBy{it.id}.toMutableMap()
    var sequence=previous.maxOfOrNull{it.sequence?:0}?:0
    if(other!=null){
        val old=rules[other.id]
        rules[other.id]=if(old!=null&&other.status=="VOID")other.copy(revision=old.revision+1,
            history=listOfNotNull(old.history,Json.encodeToString(RefundHistory(old.copy(history=null),benefits(old.id)))).joinToString("\n"))else other
    }
    if(p.eventId!=null)for(st in settlements.filter{it.originalEventId==p.eventId}){
        val e=eventById[st.eventId]?:continue
        if(e.deletedAt!=null)continue
        val old=rules[e.id]
        val option=choice?.takeIf{edit==e.id}
        val method=option?.method?:old?.method?:"AUTO"
        require(method in listOf("AUTO","ASSIGNED")||method=="LEGACY"&&old?.method=="LEGACY")
        option?.expected?.let{key->
            val forecast=rules.getValue(key)
            require(forecast.eventId==null&&forecast.status=="EXPECTED"&&forecast.currency==e.currency)
            rules[key]=forecast.copy(status="VOID",revision=forecast.revision+1,
                history=listOfNotNull(forecast.history,Json.encodeToString(RefundHistory(forecast.copy(history=null),emptyList())),e.id).joinToString("\n"))
        }
        val assigned=if(option==null)old?.assigned else option.serialized(p.currency)
        rules[e.id]=RefundRule(book.id,e.id,p.eventId,e.id,null,null,method,
            old?.sequence?:if(st.confirmed)++sequence else null,
            if(old?.sequence!=null)old.confirmedAt else now.takeIf{st.confirmed},e.amountMinor,e.baseMinor,e.date,
            if(st.confirmed)"CONFIRMED" else "PENDING",e.currency,e.revision,old?.revision?:1,assigned,old?.history,
            if(option==null)old?.target else option.target)
    }
    val live=rules.values.filter{it.status!="VOID"&&(it.eventId==null||it.eventId in visibleById)}
    require(live.all{it.currency==p.currency&&it.amountMinor>0&&it.baseMinor>0}&&
        live.filter{it.status!="EXPECTED"}.fold(0L){v,r->Math.addExact(v,r.amountMinor)}<=p.amount){
        "请核对原币和累计退款 / 元の通貨と返金合計を確認してください"
    }
    val changed=mutableMapOf<String,List<RefundShare>>()
    for(rule in live.sortedBy{it.sequence?:Long.MAX_VALUE}){
        val old=previous.find{it.id==rule.id}
        val prior=benefits(rule.id)
        val actual=rule.status=="CONFIRMED"
        val parts=if(rule.status=="EXPECTED")emptyList() else when(rule.method){
            "LEGACY"->emptyList()
            "AUTO","ASSIGNED"->{
                val keys=p.parts.map{it.party}
                val amounts=if(rule.method=="ASSIGNED"){
                    val specified=Json.decodeFromString<Map<String,Long>>(requireNotNull(rule.assigned))
                    require(specified.keys.all{it in remaining}&&specified.values.fold(0L,Math::addExact)==rule.amountMinor&&
                        specified.all{(id,m)->m in 0..remaining.getValue(id)}){
                        "${rule.date} 指定退款与剩余份额冲突 / 指定返金額が残りの分担額と一致しません"
                    }
                    keys.map{specified[it]?:0}
                }else apportion(rule.amountMinor,keys.map{remaining.getValue(it).toBigDecimal()})
                val bases=apportion(rule.baseMinor,amounts.map{it.toBigDecimal()})
                if(!actual)emptyList() else p.parts.mapIndexed{i,v->
                    remaining[v.party]=remaining.getValue(v.party)-amounts[i]
                    RefundShare(book.id,rule.id+":"+v.party,rule.id,v.party,v.friendId,i,amounts[i],bases[i])
                }
            }
            else->error("未知分配方式 / 不明な分配方法")
        }
        changed[rule.id]=parts
        val next=if(actual&&rule.sequence==null)rule.copy(sequence=++sequence,confirmedAt=now)else rule
        rules[rule.id]=if(old!=null&&(next!=old||prior!=parts))next.copy(revision=old.revision+1,
            history=listOfNotNull(old.history,Json.encodeToString(RefundHistory(old.copy(history=null),prior))).joinToString("\n")) else next
    }
    return copy(refundRules=refundRules.filterNot(p::owns)+rules.values,
        refundShares=refundShares.filterNot{it.refundId in changed}+changed.values.flatten())
}
@Serializable private data class RefundHistory(val rule:RefundRule,val shares:List<RefundShare>)
internal fun RefundChoice.serialized(code:String)=if(method=="ASSIGNED")Json.encodeToString(
    amounts.filterValues{it.isNotBlank()}.mapValues{Money.parse(it.value,Currency.valueOf(code)).minor}) else null

internal suspend fun LedgerRepository.persistRefunds(before:BookSnapshot,after:BookSnapshot) {
    val dao=db.moneyDao()
    (before.refundShares-after.refundShares.toSet()).forEach{dao.remove(it)}
    (after.refundRules-before.refundRules.toSet()).forEach{dao.save(it)}
    (after.refundShares-before.refundShares.toSet()).forEach{dao.save(it)}
}
internal suspend fun LedgerRepository.reconcileEvents(book:String,ids:Set<String>,choice:RefundChoice?=null) {
    val originals=ids.mapNotNull{id->dao.settlement(book,id)?.originalEventId?:id.takeIf{dao.refunds(book,id).isNotEmpty()}}.distinct()
    for(id in originals){
        val s=snapshot(requireNotNull(dao.book(book))).first()
        val original=s.visibleById[id]?:continue
        val after=s.replay(s.source(original),clock.millis(),ids.singleOrNull(),choice)
        persistRefunds(s,after)
    }
}

data class OtherRefundReview(val before:BookSnapshot,val after:BookSnapshot,val source:PaymentSource,val refund:RefundRule)
fun BookSnapshot.previewOtherRefund(p:PaymentSource,r:RefundRule,choice:RefundChoice,now:Long):OtherRefundReview {
    require(p.active&&p.owns(r)&&r.eventId==null&&r.bookId==book.id)
    require(r.status in setOf("EXPECTED","PENDING","CONFIRMED","VOID")&&choice.method in setOf("ASSIGNED","AUTO"))
    require(p.eventId==null||r.status in setOf("EXPECTED","VOID"))
    java.time.LocalDate.parse(r.date)
    require(r.amountMinor>0&&r.baseMinor>0&&r.currency==p.currency&&(p.currency!=book.currency||r.amountMinor==r.baseMinor))
    val prior=refundRules.find{it.id==r.id}
    require(prior==null||p.owns(prior)&&prior.eventId==null)
    val next=r.copy(method=choice.method,assigned=choice.serialized(p.currency),target=choice.target,sequence=prior?.sequence,
        confirmedAt=prior?.confirmedAt,revision=prior?.revision?:1,history=prior?.history)
    return OtherRefundReview(this,replay(p,now,other=next),p,next)
}
suspend fun LedgerRepository.commitOtherRefund(review:OtherRefundReview)=db.withTransaction {
    val current=snapshot(requireNotNull(dao.book(review.before.book.id))).first()
    require(current.reviewState()==review.before.reviewState()){"资料已变化，请重新预览 / 再確認してください"}
    val p=current.paymentSources(requireNotNull(review.source.activityId)).single{it.key==review.source.key}
    val r=review.refund
    val checked=current.previewOtherRefund(p,r,r.choice(),clock.millis())
    persistRefunds(current,checked.after)
    recheckPayment(current.book.id,requireNotNull(p.eventId?:p.treatId?:p.splitId))
}

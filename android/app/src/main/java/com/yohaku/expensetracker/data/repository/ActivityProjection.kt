package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.model.*
import java.math.RoundingMode

fun BookSnapshot.activityExpenses(activityId:String)=visibleEvents.filter{e->e.kind==EntryKind.EXPENSE.name&&activityByEvent[e.id]==activityId}
fun BookSnapshot.activitySpent(activityId:String,categoryId:String?=null):Long {
    val ids=categoryId?.let{id->setOf(id)+categories.filter{it.parentId==id}.map{it.id}}
    val expense=activityExpenses(activityId).filter{ids==null||it.categoryId in ids}.fold(0L){sum,e->Math.addExact(sum,netExpense(e))}
    return if(ids!=null)expense else visibleComponents().filter{c->activityByEvent[c.eventId]==activityId}.fold(expense){sum,c->Math.addExact(sum,c.baseMinor)}
}
fun BookSnapshot.reserveRemaining(reserve:ActivityReserveEntity,ignoringEventId:String?=null):Long {
    if(!reserve.active)return 0
    val live=visibleEvents.map{it.id}.toSet()
    val used=reserveUses.filter{it.reserveId==reserve.id&&it.eventId in live&&it.eventId!=ignoringEventId}.fold(0L){sum,u->Math.addExact(sum,u.amountMinor)}
    return Math.subtractExact(Math.subtractExact(reserve.amountMinor,reserve.releasedMinor),used)
}
fun BookSnapshot.reserveAccountRemaining(reserve:ActivityReserveEntity):Money? {
    val amount=reserve.accountMinor?:return null
    return Money(Currency.valueOf(reserve.accountCurrency!!),amount.toBigDecimal().multiply(reserveRemaining(reserve).toBigDecimal()).divide(reserve.amountMinor.toBigDecimal(),0,RoundingMode.HALF_UP).longValueExact())
}
fun BookSnapshot.activityHeld(activityId:String)=reserves.filter{it.activityId==activityId}.fold(0L){sum,r->Math.addExact(sum,reserveRemaining(r))}
fun BookSnapshot.liveTreats(activityId:String)=treats.filter{t->t.activityId==activityId&&t.deletedAt==null&&(t.eventId==null||visibleEvents.any{it.id==t.eventId})}
data class FriendPayment(val source:PaymentSource,val treat:TreatEntity?,val portion:Long)
data class FriendBalance(val friend:FriendEntity,val iGive:Long,val theyGive:Long,val hasHistory:Boolean) {
    val difference get()=Math.subtractExact(iGive,theyGive)
}

/** Keep shared travel payments and ordinary treats in the same pair history. A
 * fully refunded payment leaves only the payer in netParts, so adds no row. */
fun BookSnapshot.friendHistory(activityId:String):Map<String,List<FriendPayment>> {
    val histories=linkedMapOf<String,MutableList<FriendPayment>>()
    fun history(id:String)=histories.getOrPut(id){mutableListOf()}
    participants.filter{it.activityId==activityId}.forEach{history(it.friendId)}
    fun include(payment:PaymentSource,treat:TreatEntity?) {
        // Preserve membership even when a third friend paid for the group.
        payment.parts.mapNotNull{it.friendId}.forEach{history(it)}
        if(payment.payer!="ME"&&friends.any{it.id==payment.payer})history(payment.payer)
        for(part in netParts(payment)) {
            val friend=when {
                payment.payer=="ME"->part.friendId
                part.party=="ME"&&payment.payer in histories->payment.payer
                else->null
            }?:continue
            history(friend).add(FriendPayment(payment,treat,part.base))
        }
    }
    liveTreats(activityId).forEach{include(source(it),it)}
    sharedPayments.filter{it.activityId==activityId&&it.deletedAt==null&&(it.eventId==null||it.eventId in visibleById)}
        .forEach{include(source(it),null)}
    return histories
}
fun BookSnapshot.friendBalances(activityId:String):List<FriendBalance> = friendHistory(activityId).map{(id,history)->
    val (mine,theirs)=history.partition{it.source.payer=="ME"}
    FriendBalance(friends.first{it.id==id},mine.sumOf{it.portion},theirs.sumOf{it.portion},history.isNotEmpty())
}

data class FriendBalanceChange(val activityName:String,val friendName:String,val before:Long,val after:Long)
fun BookSnapshot.friendChanges(next:BookSnapshot):List<FriendBalanceChange> = activities.flatMap{activity->
    val before=friendBalances(activity.id);val after=next.friendBalances(activity.id)
    (before.map{it.friend.id}+after.map{it.friend.id}).distinct().mapNotNull{id->
        val previous=before.find{it.friend.id==id};val following=after.find{it.friend.id==id}
        val from=previous?.difference?:0L;val to=following?.difference?:0L
        if(from==to)null else FriendBalanceChange(activity.name,(previous?:following)!!.friend.name,from,to)
    }
}

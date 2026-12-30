package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import java.time.YearMonth

/** Historical membership remains readable; deleted scenes contribute to daily spending. */
fun BookSnapshot.currentActivityId(eventId:String):String?=activityByEvent[eventId]?.takeIf{id->activities.any{it.id==id&&it.deletedAt==null}}
val BookSnapshot.availableActivities get()=activities.filter{it.deletedAt==null}

/** A refund adjusts its original purchase. A split attached to that purchase follows it into trash. */
internal data class ActivityRecordCounts(
    val expenses:Int,
    val trashedExpenses:Int,
    val treats:Int,
    val trashedTreats:Int,
    val outsideExpenses:Int,
    val outsideFriendPayments:Int
) {
    val hasOutsidePayments get()=outsideExpenses>0 || outsideFriendPayments>0
}

internal fun BookSnapshot.activityRecordCounts(a:ActivityEntity):ActivityRecordCounts {
    val dates=a.startDate..a.endDate
    val purchases=events.filter{it.kind==EntryKind.EXPENSE.name && activityByEvent[it.id]==a.id}
    val trashedExpenses=purchases.count{it.deletedAt!=null}
    var active=0
    var trashed=0
    var outsideFriends=0
    fun countSplit(eventId:String?,deletedAt:Long?,date:String) {
        if(deletedAt!=null || eventId!=null && eventId !in visibleById)trashed++
        else {
            active++
            if(eventId==null && date !in dates)outsideFriends++
        }
    }
    for(t in treats)if(t.activityId==a.id)countSplit(t.eventId,t.deletedAt,t.date)
    for(p in sharedPayments)if(p.activityId==a.id)countSplit(p.eventId,p.deletedAt,p.date)
    return ActivityRecordCounts(purchases.size-trashedExpenses,trashedExpenses,active,trashed,
        purchases.count{it.deletedAt==null && it.date !in dates},outsideFriends)
}

class ActivityDeletionReview internal constructor(internal val before:BookSnapshot,internal val after:BookSnapshot,val activity:ActivityEntity,
    val releasedMinor:Long,val cancelledCount:Int,val draftConverted:Boolean,
    val months:List<Pair<BudgetProjection,BudgetProjection>>,val categoryBudgets:List<CategoryProjectionChange>,val trip:Trip?) {
    internal val records=before.activityRecordCounts(activity)
    val recordCount get()=records.expenses
    val treatCount get()=records.treats
    val templateCount get()=before.templates.count{it.activityId==activity.id}
    /** Months whose budget moves at all: spending, planned payments or reserved money. The money held across every month is not a month's own figure. */
    val budgetMonths get()=months.filter{(before,after)->before.copy(fundReserveMinor=0)!=after.copy(fundReserveMinor=0)}
}

suspend fun LedgerRepository.previewActivityDeletion(bookId:String,activityId:String):ActivityDeletionReview=db.withTransaction {
    val s=snapshot(requireNotNull(dao.book(bookId))).first()
    val a=requireNotNull(s.activities.find{it.id==activityId&&it.deletedAt==null}){"活动不存在或已删除 / シーンは存在しないか削除済みです"}
    val events=s.eventActivities.filter{it.activityId==a.id}.map{it.eventId}.toSet()
    val pendingIds=s.pendingOccurrences().filter{it.activityId==a.id}.map{it.id}.toSet()
    val converted=s.draft?.let{it.id==null&&it.activityId==a.id}==true
    val next=s.copy(activities=s.activities.map{if(it.id==a.id)it.copy(deletedAt=clock.millis())else it},
        templates=s.templates.map{if(it.activityId==a.id)it.copy(activityId=null)else it},
        recurrences=s.recurrences.map{if(it.activityId==a.id)it.copy(active=false)else it},
        occurrences=s.occurrences.map{if(it.activityId==a.id&&(it.id in pendingIds||it.status=="WITHDRAWN"))it.copy(status="CANCELLED")else it},
        reserves=s.reserves.map{if(it.activityId==a.id)it.copy(active=false)else it},
        features=s.features?.let{if(it.activeActivityId==a.id)it.copy(activeActivityId=null)else it},
        draft=if(converted)s.draft!!.copy(activityId=null,travelPayment=null,reserveId=null,reserveAmount="",occurrenceId=null,treatEnabled=false,treatFriends=emptyList(),treatWeights=emptyMap())else s.draft)
    val months=(s.events.filter{it.id in events}.map{it.date.take(7)}+s.reserves.filter{it.activityId==a.id}.map{it.date.take(7)}+
        s.occurrences.filter{it.activityId==a.id}.map{it.scheduledDate.take(7)}+YearMonth.now(clock).toString()).distinct().sorted()
    ActivityDeletionReview(s,next,a,s.activityHeld(a.id),pendingIds.size,converted,
        months.map{s.budgetProjection(it) to next.budgetProjection(it)},s.categories.flatMap{c->months.mapNotNull{m->
            val before=s.budgetProjection(m,c.id);val after=next.budgetProjection(m,c.id)
            if(before.limitMinor!=null&&before!=after)CategoryProjectionChange(c.id,m,before,after)else null
        }},seal(bookId,activityId))
}
suspend fun LedgerRepository.commitActivityDeletion(review:ActivityDeletionReview):Boolean=db.withTransaction {
    val b=review.activity.bookId
    if(snapshot(requireNotNull(dao.book(b))).first()!=review.before)return@withTransaction false
    if(seal(b,review.activity.id)!=review.trip)return@withTransaction false
    val old=review.before;val next=review.after
    dao.putActivity(next.activities.first{it.id==review.activity.id})
    next.templates.filter{it!=old.templates.find{t->t.id==it.id}}.forEach{dao.putTemplate(it)}
    next.recurrences.filter{it!=old.recurrences.find{r->r.id==it.id}}.forEach{dao.putRecurrence(it)}
    next.occurrences.filter{it!=old.occurrences.find{o->o.id==it.id}}.forEach{dao.putOccurrence(it)}
    next.reserves.filter{it!=old.reserves.find{r->r.id==it.id}}.forEach{dao.putReserve(it)}
    if(next.features!=old.features)next.features?.let{dao.putFeatures(it)}
    if(next.draft!=old.draft)next.draft?.let{saveDraft(b,it)}
    syncTravel(b,review.activity.id)
    true
}

/** Restore visibility only. Released reservations, stopped rules and converted templates/drafts
 * remain as reviewed at deletion; command undo is the operation that restores all original rows. */
suspend fun LedgerRepository.restoreActivity(bookId:String,activityId:String)=db.withTransaction {
    val activity=requireNotNull(dao.activity(bookId,activityId)){"活动不存在 / シーンがありません"}
    require(activity.deletedAt!=null){"活动未在回收站 / シーンはごみ箱にありません"}
    dao.putActivity(activity.copy(deletedAt=null))
    syncTravel(bookId,activityId)
}

package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString

data class RevisitPreview(val trip:Trip,val activity:ActivityReview,val value:Itinerary,val prep:Preparation,
    val copies:Revisit,val slots:List<String>,val favorites:List<Favorite>,val alternatives:List<Pair<Edition,Itinerary>>)
suspend fun TravelRepository.copyPreview(t:Trip,name:String,start:String,end:String,options:CopyOptions)=db.withTransaction{
    val (b,a)=t
    val old=requireNotNull(details(b,a))
    require(old.trip==t && t.enabled)
    val s=ledger.snapshot(requireNotNull(ledger.dao.book(b))).first()
    val activity=s.availableActivities.single{it.id==a}
    val base=Currency.valueOf(s.book.currency)
    val budgets=if(options.budget)s.activityBudgets.filter{it.activityId==a&&s.categoryEnabled(it.categoryId)}.associate{it.categoryId to Money(base,it.amountMinor)}else emptyMap()
    val input=ActivityInput(name,start,end,activity.budgetMinor?.takeIf{options.budget}?.let{Money(base,it)},budgets,
        newTrip=old.settings().copy(cover=if(t.coverKind=="PHOTO")"ART" else t.coverKind,friends=emptyList(),guests=old.members.count{it.active&&it.kind!="ME"}))
    val review=ledger.previewActivity(b,input)
    val copies=Revisit(activity.startDate,start,end,options)
    val target=Itinerary(TravelDates(start,end).dates().map{DayPlan(it.toString(),zone=t.defaultZone)}.toList(),basis=t.budgetBasis,base=s.book.currency,
        defaultStart=t.startTime,walkLimit=t.walkLimit)
    val people=old.members.filter{it.active}.associate{it.id to uid()}
    val slots=people.values.toList()
    val value=copies.project(readWork(t),target,slots,people)
    val prep=copies.prepare(dao.preparation(b,a)?.read()?:Preparation())
    val versions=if(options.plan&&options.alternatives)plans.editions(b,a).filter{it.reason=="ALT" && it.scope().all{d->copies.date(d) in start..end}}.map{v->
        v to copies.project(plans.load(b,a,v.id).decode(),target,slots,people)
    }else emptyList()
    RevisitPreview(t,review,value,prep,copies,slots,if(options.favorites)places.favorites(b,a).first()else emptyList(),versions)
}
suspend fun TravelRepository.copyTrip(review:RevisitPreview):String=db.withTransaction{
    val (b,a)=review.trip
    require(editableTrip(b,a)==review.trip && ledger.commitActivity(review.activity)){"资料已变更，请重新核对 / 変更があります。再確認してください"}
    val id=review.activity.activity.id
    val root=editableTrip(b,id)
    val members=dao.members(b,id)
    val daoDays=dao.days(b,id)
    fun remap(p:Itinerary):Itinerary{
        val keys=members.map{it.id}
        val slots=review.slots.zip(keys).toMap()
        val days=daoDays.associateBy{it.date}
        return p.copy(days=p.days.map{it.copy(uid=days.getValue(it.date).uid)},orders=p.orders.map{it.copy(people=keys)},
            costs=p.costs.map{cost->
                val payer=cost.quote.portions.first().payer?.let{slots.getValue(it)}
                cost.copy(quote=cost.quote.allocate(keys,payer))
            })
    }
    val p=bind(root,remap(review.value))
    p.validatePlan()
    store(root,p)
    for(item in review.favorites)places.save(item.copy(activityId=id,uid=uid(),rev=1,updatedAt=ledger.clock.millis()))
    if(review.favorites.isNotEmpty())places.tag(places.tags(b,a).first().map{it.copy(activityId=id,scope=id)})
    dao.save(PrepRow(b,id,planJson.encodeToString(review.prep)))
    touch(root.copy(planRev=root.planRev+1))
    for((v,version)in review.alternatives){
        saveVersion(state(b,id),v.name,v.scope().map(review.copies::date),bind(root,remap(version)),period=v.period,activate=false)
    }
    id
}

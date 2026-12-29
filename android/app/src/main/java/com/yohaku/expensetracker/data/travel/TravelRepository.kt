package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.time.*

@kotlinx.serialization.Serializable
data class TripSettings(
    val zone:String=ZoneId.systemDefault().id, val basis:String="PAID", val cities:List<City> = emptyList(),
    val guests:Int=0, val mode:String="TRANSIT", val startTime:String?=null, val stayMinutes:Int?=null,
    val walkLimit:Int?=null, val walking:String="NORMAL", val cover:String="ART",
    val friends:List<String>?=null, val claims:Map<String,String> = emptyMap(),val shift:Boolean=false,val restart:Boolean=false
) {
    fun validate(book:String) {
        checkZone(zone)
        require(basis in listOf("PAID","MINE","GROUP") && mode in listOf("TRANSIT","WALK","CAR","BIKE","TAXI"))
        require(walking in listOf("NORMAL","LESS","MORE") && cover in listOf("ART","CITY","PHOTO","FLIGHT"))
        require(guests>=0 && (stayMinutes==null || stayMinutes>0) && (walkLimit==null || walkLimit>=0)) {
            "请核对人数与时长 / 人数と所要時間を確認してください"
        }
        startTime?.let { LocalTime.parse(it) }
        require(cities.distinctBy{it.id}.size==cities.size)
        cities.forEach { require(it.bookId==book); it.validate() }
    }
}

fun City.validate() {
    require(name.isNotBlank() && country.isNotBlank()) { "请填城市与国家或地区 / 都市と国・地域を入力してください" }
    checkZone(zoneId)
    require((latE7==null)==(lngE7==null))
    if(latE7!=null) require(latE7 in -900000000..900000000 && lngE7!! in -1800000000..1800000000 &&
        !coordSource.isNullOrBlank() && !coordLicense.isNullOrBlank() && !coordVersion.isNullOrBlank() &&
        coordUses.isNotBlank() && !attribution.isNullOrBlank())
}

data class TripDetails(val trip:Trip,val cities:List<City>,val members:List<Member>,val days:List<TripDay>) {
    fun settings() = with(trip) { TripSettings(defaultZone,budgetBasis,cities,members.count{it.active&&it.kind=="GUEST"},
        defaultMode,startTime,stayMinutes,walkLimit,walkPreference,coverKind,
        members.filter{it.active}.mapNotNull{it.friendId}) }
}

enum class TripAction { SAVE, CLOSE, PURGE }
data class TripReview internal constructor(val before:BookSnapshot,val activity:ActivityEntity,val current:TripDetails?,
    val action:TripAction,val settings:TripSettings?,val home:TripHome?,val holdings:TravelHoldings) {
    val spent get()=before.activitySpent(activity.id)
    val datesChanged get()=current?.trip?.let{it.reviewedStart!=activity.startDate || it.reviewedEnd!=activity.endDate}==true
}

class TravelRepository(internal val ledger:LedgerRepository) {
    internal val db=ledger.db
    val dao=db.travelDao()
    suspend fun details(b:String,a:String):TripDetails? = db.withTransaction {
        val root=ledger.seal(b,a)?:return@withTransaction null
        TripDetails(root,dao.destinations(b,a).map{dao.city(b,it.cityId)!!},dao.members(b,a),dao.days(b,a))
    }

    suspend fun preview(b:String,a:String,action:TripAction,settings:TripSettings?=null):TripReview=db.withTransaction {
        val s=ledger.snapshot(requireNotNull(ledger.dao.book(b))).first()
        require(s.features?.activityMode==true) { "请先开启活动功能 / シーン機能を有効にしてください" }
        val activity=s.availableActivities.single{it.id==a}
        val old=details(b,a)
        when(action) {
            TripAction.SAVE -> {
                val input=requireNotNull(settings)
                input.validate(b)
                val roster=old?.members.orEmpty()
                require(input.claims.values.distinct().size==input.claims.size&&input.claims.all{(id,friend)->
                    roster.any{it.id==id&&it.kind=="GUEST"&&it.active}&&roster.none{it.friendId==friend}&&
                        friend in input.friends.orEmpty()&&s.friends.any{it.id==friend&&it.active}
                }){"请核对同行人和朋友，不能重复指定 / 同行者と友達の重複を確認してください"}
            }
            TripAction.CLOSE -> require(old?.trip?.enabled==true)
            TripAction.PURGE -> require(old!=null)
        }
        TripReview(s,activity,old,action,settings,dao.home(b).first()?.takeIf{it.selectedActivityId==a},holdings(b,a))
    }

    suspend fun commit(review:TripReview):Boolean {
        val (b,a)=review.activity
        suspend fun write()=db.withTransaction {
            val fresh=preview(b,a,review.action,review.settings)
            if(fresh.copy(before=fresh.before.reviewState())!=review.copy(before=review.before.reviewState()))return@withTransaction false
            if(review.action!=TripAction.SAVE)fresh.before.draft?.takeIf{it.travelPayment?.activity==a}?.let{
                ledger.saveDraft(b,it.copy(travelPayment=null))
            }
            when(review.action) {
                TripAction.SAVE -> save(review.activity,review.before,review.settings!!)
                TripAction.CLOSE -> {
                    val trip=review.current!!.trip
                    dao.save(trip.copy(enabled=false,revision=trip.revision+1,updatedAt=ledger.clock.millis()))
                    dao.resetHome(b,a)
                }
                TripAction.PURGE -> {
                    // Anonymous trip-only shares disappear. Ledger refunds remain, as do formal
                    // relationships with friends. Never leave an assigned refund pointing at a removed guest.
                    val removed=fresh.before.sharedPayments.filter{it.tripId==a}.mapNotNull{it.eventId}.toSet()
                    val targets=db.moneyDao().costLinks(b,a).map{it.portionId}.toSet()
                    val m=db.moneyDao()
                    fresh.before.refundRules.filter{it.target in targets||it.originalEventId in removed}.forEach{r->
                        val reset=r.originalEventId in removed&&r.method=="ASSIGNED"
                        m.save(r.copy(target=null,method=if(reset)"AUTO"else r.method,
                            assigned=if(reset)null else r.assigned,revision=r.revision+1))
                    }
                    val target=review.current!!.trip.tripUuid
                    db.exchangeDao().purge(b,target)
                    db.exchangeDao().jobs(b,target).forEach{db.cloudDao().deleteAcks(it);db.cloudDao().deleteTask(it)}
                    dao.purge(b,a)
                    ledger.reconcileEvents(b,removed)
                }
            }
            true
        }
        if(review.action!=TripAction.PURGE)return write()
        val committed=ledger.mediaWrites.withLock { write() }
        if(committed) ledger.collectUnusedMedia()
        return committed
    }

    internal suspend fun save(activity:ActivityEntity,s:BookSnapshot,input:TripSettings) {
        val (b,a)=activity
        input.validate(b)
        val old=ledger.seal(b,a)
        if(input.cover=="PHOTO")require(places.assets(b,a).first().any{it.kind=="COVER"})
        val cities=input.cities.map{city->
            val stored=dao.city(b,city.id)
            require(stored==null || stored==city) { "城市资料已改变，请重新核对 / 都市情報が変更されました" }
            if(stored==null)dao.save(city)
            city
        }
        val destinations=dao.destinations(b,a)
        val planChanged=old==null || old.reviewedStart!=activity.startDate || old.reviewedEnd!=activity.endDate ||
            old.budgetBasis!=input.basis || old.defaultZone!=input.zone || old.defaultMode!=input.mode || old.startTime!=input.startTime ||
            old.stayMinutes!=input.stayMinutes || old.walkLimit!=input.walkLimit || old.walkPreference!=input.walking ||
            destinations.map{it.cityId}!=cities.map{it.id}
        val trip=Trip(b,a,old?.tripUuid?:uid(),true,(old?.revision?:0)+1,(old?.planRev?:0)+if(planChanged)1 else 0,
            activity.startDate,activity.endDate,input.zone,input.basis,input.mode,input.startTime,input.stayMinutes,
            input.walkLimit,input.walking,input.cover,ledger.clock.millis()).schedule(activity.startDate,ledger.clock.millis(),old,input.restart)
        dao.save(trip)
        if(destinations.map{it.cityId}!=cities.map{it.id}) {
            dao.releasePositions(b,a)
            cities.forEachIndexed{i,city->
                val prior=destinations.find{it.cityId==city.id}
                dao.save(prior?.copy(position=i,rev=prior.rev+if(i!=prior.position)1 else 0)?:Destination(b,a,city.id,i))
            }
            destinations.filter{d->cities.none{it.id==d.cityId}}.forEach{d->
                dao.days(b,a).filter{it.destinationId==d.id}.forEach{dao.save(it.copy(destinationId=null,rev=it.rev+1))}
                dao.removeDestination(b,a,d.id)
            }
        }
        input.friends?.let { ids->
            val current=ledger.dao.participants(b,a).map{it.friendId}
            (current-ids.toSet()).forEach{ledger.changeParticipant(b,a,it,false)}
            (ids-current.toSet()).forEach{ledger.changeParticipant(b,a,it,true)}
        }
        input.claims.forEach { (guest,friend)->
            val members=dao.members(b,a)
            val slot=members.single{it.id==guest&&it.kind=="GUEST"&&it.active}
            require(members.none{it.friendId==friend} && ledger.dao.participants(b,a).any{it.friendId==friend}) {
                "朋友已有同行记录 / すでに同行履歴があります"
            }
            dao.save(slot.copy(identityKey="CLAIM:${slot.id}",kind="FRIEND",friendId=friend,rev=slot.rev+1))
        }
        val historical=s.friends.filter{s.sharedTreats(a,it.id).isNotEmpty()}.map{it.id}
        ledger.syncMembers(trip,historical,input.guests)
        ledger.syncDays(trip,input.shift)
        if(old!=null && planChanged)ledger.remapPlan(old,trip,input.shift)
        if(!active(trip,activity))dao.resetHome(b,a)
    }

    suspend fun selectHome(b:String,a:String,mode:Boolean)=db.withTransaction {
        val old=dao.home(b).first()
        require(ledger.dao.features(b)?.activityMode==true && active(requireNotNull(dao.trip(b,a)),ledger.dao.activity(b,a)!!))
        dao.save(TripHome(b,a,if(mode)"TRAVEL" else "NORMAL",(old?.rev?:0)+1))
    }
}

/** Also used after a v2/v3 inverse wrote the original ledger tables directly. */
internal suspend fun LedgerRepository.syncTravel(b:String,a:String,shift:Boolean=false) {
    val dao=db.travelDao()
    val trip=seal(b,a)?:return
    val activity=requireNotNull(this.dao.activity(b,a))
    val changed=trip.enabled && (trip.reviewedStart!=activity.startDate || trip.reviewedEnd!=activity.endDate)
    val next=trip.copy(revision=trip.revision+1,planRev=trip.planRev+if(changed)1 else 0,
        reviewedStart=if(changed)activity.startDate else trip.reviewedStart,
        reviewedEnd=if(changed)activity.endDate else trip.reviewedEnd,updatedAt=clock.millis()).schedule(activity.startDate,clock.millis(),trip)
    dao.save(next)
    syncMembers(next)
    if(changed){syncDays(next,shift);remapPlan(trip,next,shift)}
    if(!TravelRepository(this).active(next,activity))dao.resetHome(b,a)
}

private suspend fun LedgerRepository.syncMembers(t:Trip,history:List<String> = emptyList(),guests:Int?=null) {
    val (b,a)=t
    val travel=db.travelDao()
    val members=travel.members(b,a)
    if(members.none{it.kind=="ME"})travel.save(Member(b,a,"ME",0,"ME"))
    val friends=dao.participants(b,a).sortedBy{it.position}.map{it.friendId}
    val all=(friends+history+members.mapNotNull{it.friendId}).distinct()
    // A slot keeps its display number after a claim, departure or roster change.
    // Participant order for new plans is read separately from activity_participants.
    var last=members.maxOfOrNull{it.position}?:0
    for(id in all){
        val old=members.find{it.friendId==id}
        val next=old?.copy(active=id in friends)?:Member(b,a,"ROSTER:$id",++last,"FRIEND",id,id in friends)
        if(old!=next) travel.save(next.copy(rev=(old?.rev?:0)+1))
    }
    val slots=members.filter{it.kind=="GUEST" && it.active}
    val n=guests?:slots.size
    slots.drop(n).forEach{slot->travel.save(slot.copy(active=false,rev=slot.rev+1))}
    for(i in slots.size until n)travel.save(Member(b,a,uid(),++last,"GUEST"))
}

private suspend fun LedgerRepository.syncDays(t:Trip,shift:Boolean=false) {
    val (b,a)=t
    val travel=db.travelDao()
    val dates=TravelDates(t.reviewedStart,t.reviewedEnd)
    if(shift){
        // Assign the existing day identities before moving any nodes. Vacate overlapping
        // dates together, then put displaced held identities on the unused source dates.
        val prior=travel.days(b,a)
        val mapping=prior.filterNot{it.held}.zip(dates.dates().map{it.toString()}.toList())
        val source=mapping.map{it.first.date}.toSet()
        val target=mapping.map{it.second}.toSet()
        val displaced=prior.filter{it.date in target-source}.zip((source-target).toList())
        val moves=(mapping+displaced).filter{(row,date)->row.date!=date}
        moves.forEach{(row,_)->travel.save(row.copy(date="@"+row.id))}
        moves.forEach{(row,date)->travel.save(row.copy(date=date,rev=row.rev+1))}
    }
    val old=travel.days(b,a).associateBy{it.date}
    for(day in old.values) {
        val held=day.date !in t.reviewedStart..t.reviewedEnd
        val zone=if(day.destinationId==null)t.defaultZone else day.zoneId
        if(day.held!=held || day.zoneId!=zone)travel.save(day.copy(held=held,zoneId=zone,rev=day.rev+1))
    }
    for(date in dates.dates())if(date.toString() !in old)travel.save(TripDay(b,a,date.toString(),t.defaultZone))
}

internal suspend fun TravelRepository.active(t:Trip,a:ActivityEntity)=t.enabled&&!a.ended&&a.deletedAt==null&&
    readWork(t).today(ledger.clock.instant(),t.defaultZone).phase==Phase.TODAY

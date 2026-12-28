package com.yohaku.expensetracker.domain.travel

import kotlinx.serialization.Serializable
import java.time.*
import java.util.UUID

fun newKey() = UUID.randomUUID().toString()

/** Keep the original civil time and the chosen offset even after an update to tzdata. */
@Serializable data class Stamp(val date:String,val time:String,val zone:String,val offset:Int?=null) {
    val local get()=LocalDateTime.of(LocalDate.parse(date),LocalTime.parse(time))
    val offsets get()=ZoneId.of(zone).rules.getValidOffsets(local)
    fun confirmed():Stamp {
        val options=offsets
        require(options.isNotEmpty()){"该时刻不存在 / 存在しない時刻です"}
        val choice=offset?.let{ZoneOffset.ofTotalSeconds(it)}?:options.singleOrNull()
        require(choice!=null && choice in options){"请确认时区偏移 / 時差を確認してください"}
        return copy(offset=choice.totalSeconds)
    }
    val instant:Instant get()=local.toInstant(ZoneOffset.ofTotalSeconds(offset?:confirmed().offset!!))
    val changed get()=offset!=null && offsets.none{it.totalSeconds==offset}
    override fun toString()="$date $time $zone"
}
fun Instant.clockAt(zone:String)=atZone(ZoneId.of(zone)).toLocalTime().withSecond(0).withNano(0).toString()
fun Instant.plusMinutes(minutes:Int)=plusSeconds(60L*minutes)
fun Instant.untilMinutes(end:Instant)=Duration.between(this,end).toMinutes().toInt()

@Serializable data class DayPlan(val date:String,val title:String="",val note:String="",val zone:String="",
    val start:String?=null,val origin:String?=null,val destination:String?=null,val city:String?=null,
    val resumeAt:Long?=null,val resumeBefore:String?=null,val uid:String?=null,val walkLimit:Int?=null)

enum class CurrentHours { CLOSED, INCOMPLETE }

@Serializable data class OperatingEvidence(val status:String,val opening:String="",val special:String="",val verifiedDate:String?=null,
    val unlisted:Boolean=false,val weekly:String="",val zone:String?=null,val currentState:CurrentHours?=null)

@Serializable data class Stop(
    val id:String=newKey(),val date:String,val title:String,val kind:String="STOP",val mode:String="ORDER",
    val place:String?=null,val revision:String?=null,val zone:String?=null,val time:String?=null,val minutes:Int?=null,
    val buffer:Int=0,val note:String="",val locked:Boolean=false,val skipped:Boolean=false,val beforeMove:Boolean=true,
    val order:String?=null,val segment:String?=null,val start:Stamp?=null,val end:Stamp?=null,
    val earliest:Stamp?=null,val deadline:Stamp?=null,val exitPlace:String?=null,val area:String="",
    val opens:String="",val closes:String="",val closed:String="",val lastEntry:String="",val side:String?=null,val photos:List<String> = emptyList(),val business:OperatingEvidence?=null
) {
    val fixed get()=mode=="FIXED"
    val geographic get()=place!=null || kind !in listOf("FREE","NOTE","BUFFER","BAG")
    val endpoint get()=exitPlace?:place
    val system get()=kind=="ANCHOR"
    val immovable get()=locked || fixed || order!=null || system
    fun copied(day:String)=Stop(date=day,title=title,kind=if(order!=null)"STOP" else kind,
        mode=if(minutes==null)"ORDER" else "FLEX",place=place,revision=revision,zone=zone,time=time,
        minutes=minutes,buffer=buffer,note=note,beforeMove=beforeMove,area=area,opens=opens,closes=closes,
        closed=closed,lastEntry=lastEntry)
}
@Serializable data class Actual(val node:String,val arrival:Long?,val departure:Long?,val visit:String?=null,val city:String?=null)
@Serializable data class TransitPart(val from:String,val to:String,val serviceDate:String,val run:String,val path:List<List<Double>>,val real:Boolean,val version:String,val source:String)
@Serializable data class Move(val from:String,val to:String,val id:String=newKey(),val mode:String="WALK",
    val minutes:Int?=null,val meters:Int?=null,val walk:Int?=null,val wait:Int=0,val buffer:Int=0,
    val summary:String="",val departure:Stamp?=null,val arrival:Stamp?=null,val order:String?=null,
    val origin:String?=null,val destination:String?=null,val date:String?=null,val active:Boolean=true,
    val fares:Map<String,TravelPrice> = emptyMap(),val selected:String?=null,val transit:List<TransitPart> = emptyList()) {
    val ride get()=departure?.instant?.untilMinutes(arrival!!.instant)?:minutes
    val pair get()=from to to
    fun preserveRun(previous:Move?,a:Stop,b:Stop):Move {
        val unchanged=previous!=null && previous.matches(a,b) && pair==previous.pair && mode==previous.mode &&
            departure?.instant==previous.departure?.instant && arrival?.instant==previous.arrival?.instant
        return copy(transit=if(unchanged)previous.transit else emptyList())
    }
}

@Serializable enum class Vehicle(val fields:List<String>) {
    FLIGHT(listOf("airline","flight","terminal","arrivalTerminal","gate","baggage","checkin","boarding")),
    SHINKANSEN(listOf("train","platform","coach","class")),EXPRESS(SHINKANSEN.fields),TRAIN(SHINKANSEN.fields),
    BUS(listOf("service","meeting")),NIGHT(BUS.fields),METRO(listOf("line","direction","transfer","exit")),
    TRAM(METRO.fields),LOCAL(METRO.fields),RENTAL(listOf("model","insurance","pickup","return","confirmation")),
    DRIVE(listOf("model","insurance")),SHIP(listOf("line","cabin","boarding")),TAXI(listOf("confirmation","actualFare"))
}
@Serializable data class Segment(val id:String=newKey(),val mode:Vehicle,val from:String,val to:String,
    val depart:Stamp,val arrive:Stamp,val meet:Stamp?=null,val origin:String?=null,val destination:String?=null,
    val details:Map<String,String> = emptyMap(),val seats:Map<String,String> = emptyMap(),val operator:String="",
    val state:String?=null,val replaces:String?=null,val originRev:String?=null,val destinationRev:String?=null,val checkInOpens:Stamp?=null)

@Serializable data class Stay(val checkIn:Stamp,val checkOut:Stamp,val latest:Stamp?=null,val arrive:Stamp?=null,
    val leave:Stamp?=null,val drop:Stamp?=null,val pickup:Stamp?=null,val room:String="",val breakfast:String="",
    val late:String="",val storage:String="",val autoStart:Boolean=true,val autoEnd:Boolean=true) {
    val nights get()=generateSequence(LocalDate.parse(checkIn.date)){it.plusDays(1)}
        .takeWhile{it<LocalDate.parse(checkOut.date)}.map{it.toString()}.toList()
}
@Serializable data class Order(val id:String=newKey(),val title:String,val type:String,val state:String="PENDING",
    val place:String?=null,val revision:String?=null,val address:String="",val phone:String="",val provider:String="",
    val reference:String="",val website:String="",val terms:String="",val note:String="",val people:List<String> = emptyList(),
    val count:Int=1,val start:Stamp?=null,val end:Stamp?=null,val deadline:Stamp?=null,val cancelBy:Stamp?=null,
    val cancelFee:TravelPrice?=null,val stay:Stay?=null,val segments:List<Segment> = emptyList(),
    val assets:List<String> = emptyList(),val detail:String="",val linkedNode:String?=null,val original:Stop?=null,val originalBefore:String?=null,val fields:Map<String,String> = emptyMap(),val sale:Stamp?=null,val lead:Int?=null) {
    val confirmed get()=state in setOf("BOOKED","CHANGED","USED")
    val active get()=state!="CANCELLED" && state!="INTENT"
    val date get()=stay?.checkIn?.date?:segments.firstOrNull()?.depart?.date?:start?.date
}
@Serializable data class Change(val order:Order,val at:Long,val after:String)
@Serializable data class Proof(val asset:String,val member:String?=null,val segment:String?=null,val page:Int=1)
@Serializable data class UsePass(val segment:String,val member:String,val fare:TravelPrice?,val extra:TravelPrice?,
    val usedAt:Long?=null)
@Serializable data class Ticket(val id:String=newKey(),val name:String,val type:String,val state:String="VALID",
    val order:String?=null,val people:List<String> = emptyList(),val segments:List<String> = emptyList(),
    val proofs:List<Proof> = emptyList(),val url:String="",val instructions:String="",val start:Stamp?=null,
    val end:Stamp?=null,val region:String="",val coverage:String="",val activation:String="",val activated:Stamp?=null,
    val uses:List<UsePass> = emptyList(),val account:String?=null) {
    fun saving(cost:TravelPrice?,future:Boolean):TravelPriceDelta? {
        if(cost==null)return null
        var total=-cost.minor
        for(u in uses.filter{future||it.usedAt!=null}){
            if(u.fare?.currency!=cost.currency || (u.extra!=null && u.extra.currency!=cost.currency))return null
            total+=u.fare.minor-(u.extra?.minor?:0)
        }
        return TravelPriceDelta(total,cost.currency)
    }
}
data class TravelPriceDelta(val minor:Long,val currency:String){
    fun display()=(if(minor<0)"−" else "")+TravelPrice(kotlin.math.abs(minor),currency).display()
}

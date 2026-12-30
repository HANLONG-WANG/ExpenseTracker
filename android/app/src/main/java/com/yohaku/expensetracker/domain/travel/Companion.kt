package com.yohaku.expensetracker.domain.travel

import java.time.*
import kotlinx.serialization.Serializable

@Serializable data class CheckItem(
    val title:String,val group:String="",val packing:Boolean=false,val quantity:Int=1,val packed:Int=0,
    val due:Stamp?=null,val daysBefore:Int?=null,val at:String="09:00",val order:String?=null,val id:String=newKey()
) {
    val done get()=packed==quantity
    fun deadline(start:String,zone:String)=daysBefore?.let{Stamp(LocalDate.parse(start).minusDays(it.toLong()).toString(),at,zone)}?:due
    fun reset()=copy(id=newKey(),packed=0,order=null,due=null)
    fun validate(){
        require(title.isNotBlank() && quantity>0 && packed in 0..quantity && (packing||quantity==1))
        require((daysBefore?:0)>=0 && (daysBefore==null||due==null))
        LocalTime.parse(at)
        due?.confirmed()
    }
}

enum class DuplicateItem { SKIP, MERGE, KEEP }

data class TemplatePreview(val items:List<CheckItem>,val repeated:Set<String>)

/** New ids are allocated once when opening the template. Preserve existing progress and reminder keys. */
fun Preparation.previewTemplate(incoming:List<CheckItem>,policy:DuplicateItem):TemplatePreview {
    fun CheckItem.key()=Triple(packing,group.trim().lowercase(),title.trim().lowercase())
    val rows=items.toMutableList()
    val first=mutableMapOf<Triple<Boolean,String,String>,Int>()
    rows.forEachIndexed{i,item->first.putIfAbsent(item.key(),i)}
    val repeated=mutableSetOf<String>()
    for(item in incoming){
        val index=first.getOrPut(item.key()){rows.size}
        if(index==rows.size)rows+=item
        else {
            repeated+=item.id
            when(policy){
                DuplicateItem.KEEP->rows+=item
                DuplicateItem.SKIP->Unit
                DuplicateItem.MERGE->if(item.packing){
                    val old=rows[index]
                    rows[index]=old.copy(quantity=old.quantity+item.quantity)
                }
            }
        }
    }
    return TemplatePreview(rows,repeated)
}

enum class AlertKind(val minutes:Int) { CANCEL(1440),CHECKIN(0),RIDE(30),MEAL(30),OUT(60),SALE(0),FIRST(60),TASK(0),OTHER(30) }
@Serializable data class AlertRule(val enabled:Boolean,val minutes:Int)
@Serializable data class Preparation(val items:List<CheckItem> = emptyList(),val enabled:Boolean=false,
    val rules:Map<String,AlertRule> = emptyMap(),val calendars:Set<String> = setOf("FLIGHT","TRANSPORT","STAY","OTHER"),
    val reviewed:Set<String> = emptySet()){
    fun rule(kind:AlertKind)=rules[kind.name]?:AlertRule(true,kind.minutes)
    fun validate(){
        require(items.distinctBy{it.id}.size==items.size)
        items.forEach{it.validate()}
        require(rules.values.all{it.minutes>=0})
    }
}
data class JourneyEvent(val key:String,val title:String,val kind:AlertKind,val start:Stamp,
    val order:String?=null,val end:Stamp?=null,val calendar:String?=null,val lead:Int?=null,val node:String?=null,val task:String?=null,
    val completed:Boolean=false,val validUntil:Instant?=null){
    val occurrence get()="$key/${start.instant.toEpochMilli()}"
    fun reviewed(prep:Preparation)=occurrence in prep.reviewed
    // An opening is actionable until its service starts. Its boundary is independent
    // of the alert lead and never changes the calendar event's duration.
    fun expires(prep:Preparation):Instant {
        validUntil?.let{return it}
        val at=start.instant
        if(rule(prep).minutes!=0)return at.plusMillis(1)
        // Inexact wake-up allowance for one-time events requested at their start.
        return minOf(at.plusSeconds(3600),end?.instant?.takeIf{it>at}?:Instant.MAX)
    }
    fun active(now:Instant,prep:Preparation)=!completed&&!reviewed(prep)&&now<expires(prep)
    fun eligible(now:Instant,prep:Preparation,muted:Set<String>)=
        prep.enabled && rule(prep).enabled && occurrence !in muted && active(now,prep)
    fun deliveryState(now:Instant,prep:Preparation,muted:Set<String>,armed:Boolean,sent:Boolean):Delivery {
        if(!eligible(now,prep,muted))return Delivery.EXPIRED
        val due=trigger(prep)
        return when{
            now<due->Delivery.ARM
            sent->Delivery.KEEP
            armed||now==due->Delivery.POST
            else->Delivery.EXPIRED
        }
    }

    fun rule(prep:Preparation):AlertRule {
        val rule=prep.rules[key]?:prep.rule(kind)
        return if(calendar==null)rule else rule.copy(minutes=lead?:prep.rule(kind).minutes)
    }
    fun trigger(prep:Preparation)=start.instant.plusMinutes(-rule(prep).minutes)
    fun delivery(prep:Preparation)="$key/${trigger(prep).toEpochMilli()}/${rule(prep).minutes}"
}

fun Itinerary.events(prep:Preparation,zone:String,includeHistory:Boolean=false):List<JourneyEvent> = buildList {
    val done=facts.map{it.node}.toSet()
    val tripEnd=days.lastOrNull()?.let{LocalDate.parse(it.date).plusDays(1).atStartOfDay(ZoneId.of(it.zone.ifBlank{zone})).toInstant()}?:Instant.MAX
    for(o in orders.filter{it.state!="CANCELLED"}){
        if(!o.confirmed && o.sale!=null){
            val service=o.stay?.checkIn?:o.segments.filter{it.state!="CANCELLED"}.minByOrNull{it.depart.instant}?.depart?:o.start
            val until=minOf(service?.instant?:tripEnd,tripEnd)
            if(o.sale.instant<until)add(JourneyEvent(o.id+"/sale",o.title,AlertKind.SALE,o.sale,o.id,validUntil=until))
        }
        if(!o.active)continue
        val used=o.state=="USED"
        val confirmed=nodes.filter{it.order==o.id&&it.id in done}

        fun addEvent(id:String,k:AlertKind,start:Stamp?,end:Stamp?=null,calendar:String?=null,title:String=o.title,until:Instant?=null){
            val completed=used || when(id.substringBefore('/')){
                "ride","meet","checkin"->if('/' in id){
                    val segment=id.substringAfter('/')
                    o.segments.any{it.id==segment&&it.state=="USED"} || confirmed.any{it.segment==segment}
                }else confirmed.isNotEmpty()
                "stay"->confirmed.any{it.kind=="STAY_IN"}
                "out"->confirmed.any{it.kind=="STAY_OUT"}
                "start"->confirmed.any{it.kind=="RESERVATION"}
                else->false
            }
            if(start!=null&&(!completed||includeHistory))add(JourneyEvent("${o.id}/$id",title,k,start,o.id,end,calendar,
                if(calendar!=null)o.lead else null,completed=completed,validUntil=until))
        }
        addEvent("cancel",AlertKind.CANCEL,o.cancelBy)
        for(s in o.segments.filter{it.state!="CANCELLED"}){
            val title="${s.from} → ${s.to}"
            addEvent("checkin/"+s.id,AlertKind.CHECKIN,s.checkInOpens,title=title,until=minOf(tripEnd,s.depart.instant))
            addEvent("meet/"+s.id,AlertKind.RIDE,s.meet,title=title)
            addEvent("ride/"+s.id,AlertKind.RIDE,s.depart,s.arrive,if(s.mode==Vehicle.FLIGHT)"FLIGHT" else "TRANSPORT",title)
        }
        o.stay?.let{
            addEvent("stay",AlertKind.OTHER,it.checkIn,it.checkOut,"STAY")
            addEvent("out",AlertKind.OUT,it.checkOut)
        }
        addEvent("meet",AlertKind.RIDE,o.deadline)
        addEvent("start",if(o.type=="MEAL")AlertKind.MEAL else AlertKind.OTHER,o.start,o.end,"OTHER")
    }
    for(item in prep.items.filterNot{it.done}){
        if(item.order!=null && orders.none{it.id==item.order&&it.state!="CANCELLED"})continue
        val due=item.deadline(days.first().date,zone)?:continue
        add(JourneyEvent("item/"+item.id,item.title,AlertKind.TASK,due,task=item.id,validUntil=tripEnd))
    }
    for(d in days){
        val rows=times(d.date).rows.filterNot{it.stop.system||it.stop.skipped||it.begin==null}
        for(row in rows.filter{it.stop.fixed && it.stop.order==null && it.stop.id !in done}){
            val z=row.begin!!.atZone(ZoneId.of(row.zone))
            val whenLocal=Stamp(z.toLocalDate().toString(),z.toLocalTime().toString(),row.zone,z.offset.totalSeconds)
            add(JourneyEvent("node/"+row.stop.id,row.stop.title,AlertKind.OTHER,whenLocal,node=row.stop.id))
        }
        val first=rows.firstOrNull()?:continue
        val n=first.stop
        if(d==days.first()||n.id in done||n.fixed&&n.order==null)continue
        val booking=orders.find{it.id==n.order}
        if(booking!=null&&(!booking.active||booking.state=="USED"||
                booking.segments.any{it.id==n.segment&&it.state in setOf("USED","CANCELLED")}))continue
        val at=first.begin!!
        // Keep this independent of the rule switches: disabling the canonical
        // reminder must not make a duplicate first-stop reminder appear.
        val related=listOfNotNull(n.order,first.move?.order)
        if(any{it.order in related && it.kind in setOf(AlertKind.RIDE,AlertKind.MEAL,AlertKind.OUT,AlertKind.OTHER)
                && it.start.instant==at})continue
        val z=at.atZone(ZoneId.of(first.zone))
        val stamp=Stamp(z.toLocalDate().toString(),z.toLocalTime().toString(),first.zone,z.offset.totalSeconds)

        add(JourneyEvent("first/"+n.id,n.title,AlertKind.FIRST,stamp,node=n.id))
    }
}.sortedBy{it.start.instant}

enum class Phase { BEFORE, TODAY, RETURNED, ENDED }
data class Today(val phase:Phase,val day:DayPlan,val number:Int,val current:Timed?,val confirmed:Boolean,
    val pending:List<Timed>,val upcoming:List<Timed>,val ticket:Ticket?,val hotel:Order?,val starts:Instant,val ends:Instant)

fun Itinerary.today(now:Instant,zone:String,ended:Boolean=false,selected:String?=null):Today {
    fun DayPlan.midnight(offset:Long=0)=LocalDate.parse(date).plusDays(offset).atStartOfDay(ZoneId.of(this.zone)).toInstant()
    val start=days.first().midnight()
    val end=days.last().midnight(1)
    val phase=when{ended->Phase.ENDED;now<start->Phase.BEFORE;now>=end->Phase.RETURNED;else->Phase.TODAY}
    val possible=days.filter{now>=it.midnight() && now<it.midnight(1)}
    val ongoing=facts.filter{it.arrival!=null && it.arrival<=now.toEpochMilli()}.maxByOrNull{it.arrival!!}?.takeIf{it.departure==null}
    val actual=nodes.find{it.id==ongoing?.node}
    val ride=orders.filter{it.active}.flatMap{it.segments}.find{it.state!="CANCELLED" && now>=it.depart.instant && now<it.arrive.instant}
    val local=now.atZone(ZoneId.of(zone)).toLocalDate().toString()
    val d=days.find{it.date==selected}?:possible.find{it.date==actual?.date}?:days.find{it.date==ride?.depart?.date}
        ?:possible.find{it.date==local}?:possible.firstOrNull()?:days.lastOrNull{it.midnight()<=now}?:days.first()
    val rows=times(d.date).rows.filterNot{it.stop.system||it.stop.skipped}
    val remaining=rows.filterNot{r->facts.any{it.node==r.stop.id}}
    val current=rows.find{it.stop.id==actual?.id}?:remaining.find{it.begin!=null&&it.finish!=null&&now>=it.begin&&now<it.finish}
    val (pending,upcoming)=remaining.filterNot{it==current}.partition{(it.finish?:it.begin)?.let{at->at<=now}==true}
    val targets=(listOfNotNull(current)+upcoming).flatMap{listOfNotNull(it.stop.order,it.move?.order)}
    val ticket=tickets.filter{it.state=="VALID" && (it.end==null||it.end.instant>now) &&
        (it.order==null||orders.any{o->o.id==it.order && o.active && o.state!="USED"}) &&
        (it.order in targets || it.start?.date==d.date)}.minByOrNull{targets.indexOf(it.order).takeIf{i->i>=0}?:Int.MAX_VALUE}
    return Today(phase,d,days.indexOf(d)+1,current,current!=null&&current.stop==actual,pending,upcoming,ticket,
        orders.find{it.active&&d.date in it.stay?.nights.orEmpty()},start,end)
}

/** A late system wake-up can deliver only an event armed before its trigger. */
enum class Delivery { ARM, POST, KEEP, EXPIRED }


fun AlertKind.label(ja:Boolean):String {
    val pair=when(this){
        AlertKind.CANCEL->"免费取消截止" to "無料キャンセル期限"
        AlertKind.CHECKIN->"值机开放" to "チェックイン開始"
        AlertKind.RIDE->"集合与发车" to "集合・出発"
        AlertKind.MEAL->"餐厅预约" to "レストラン予約"
        AlertKind.OUT->"退房" to "チェックアウト"
        AlertKind.SALE->"开售" to "発売"
        AlertKind.FIRST->"次日首项" to "翌日の最初の予定"
        AlertKind.TASK->"行前待办" to "出発前のタスク"
        AlertKind.OTHER->"入住与其他预约" to "チェックイン・その他の予約"
    }
    return if(ja)pair.second else pair.first
}

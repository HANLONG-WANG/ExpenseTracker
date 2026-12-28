package com.yohaku.expensetracker.domain.travel

import java.time.*

data class TransitStop(val id:String,val name:String,val point:GeoPoint?,val zone:String?,val parent:String?=null)
data class TransitCall(val stop:String,val seq:Int,val arrival:Int,val departure:Int,
                       val pickup:Int=0,val dropOff:Int=0,val distance:Double?=null)
data class TransitRun(val id:String,val route:String,val service:String,val shape:String?,val calls:List<TransitCall>)
data class TransitTransfer(val from:String,val to:String,val type:Int,val seconds:Int,
                           val fromRoute:String?=null,val toRoute:String?=null,
                           val fromTrip:String?=null,val toTrip:String?=null)
data class TransitFare(val key:String,val yen:Long,val transfers:Int?,val validSeconds:Int?,
                       val route:String?,val origin:String?,val destination:String?,val via:String?=null)
data class ShapeVertex(val point:GeoPoint,val distance:Double?)
data class TransitLeg(val serviceDate:LocalDate,val run:TransitRun,val start:TransitCall,val end:TransitCall,
                      val board:Instant,val arrive:Instant,val waitSeconds:Long,val transfer:TransitTransfer?)
data class TransitResult(val legs:List<TransitLeg>,val fares:List<Long?>) {
    val totalYen get()=if(fares.any{it==null})null else fares.filterNotNull().sum()
}
data class TransitFeed(
    val version:String,val start:LocalDate,val end:LocalDate,val zone:ZoneId,
    val stops:Map<String,TransitStop>,val routes:Map<String,String>,val days:Map<LocalDate,Set<String>>,
    val runs:List<TransitRun>,val transfers:List<TransitTransfer>,val fares:List<TransitFare>,
    val shapes:Map<String,List<ShapeVertex>>
) {
    private val changes=transfers.groupBy{it.from}
    private val byStation=runs.flatMap { run -> run.calls.mapIndexedNotNull { i,c ->
        if(c.pickup==0) c.stop to (run to i) else null
    }}.groupBy({it.first},{it.second})
    private val activeDaysBack=runs.maxOf{it.calls.last().departure}/86400
    private fun midnight(date:LocalDate)=date.atTime(LocalTime.NOON).atZone(zone).toInstant().minusSeconds(43200)
    private data class Label(val stop:String,val at:Instant,val legs:List<TransitLeg>)

    /** Only board on the requested local date. A later transfer may continue into the following day. */
    fun earliest(origin:String,destination:String,ready:Instant,maxTransfers:Int=3):TransitResult? {
        require(origin!=destination && origin in stops && destination in stops)
        val date=ready.atZone(zone).toLocalDate()
        require(date in start..end.plusDays(activeDaysBack.toLong()))
        val firstCutoff=date.plusDays(1).atStartOfDay(zone).toInstant()
        val daysToScan=(-activeDaysBack..1).map{date.plusDays(it.toLong())}.filter{it in start..end}
        var frontier=listOf(Label(origin,ready,emptyList()))
        var best:Label?=null
        for(round in 0..maxTransfers) {
            if(frontier.isEmpty())break
            val next=mutableMapOf<Pair<String,String>,Label>()
            for(l in frontier) {
                val last=l.legs.lastOrNull()?.run
                val links=if(last==null)emptyList() else changes[l.stop].orEmpty().filter {
                    (it.fromTrip==null||it.fromTrip==last.id) && (it.fromRoute==null||it.fromRoute==last.route)
                }
                val boarding=links.mapTo(mutableSetOf(l.stop)){it.to}
                for(station in boarding) for((run,index) in byStation[station].orEmpty()) {
                    val call=run.calls[index]
                    val change=links.filter{it.to==station && (it.toRoute==null||it.toRoute==run.route) &&
                        (it.toTrip==null||it.toTrip==run.id)}.maxByOrNull{
                        listOf(it.fromTrip,it.toTrip).count{key->key!=null}*3+
                            listOf(it.fromRoute,it.toRoute).count{key->key!=null}
                    }
                    if(change?.type==3 || (station!=l.stop && change==null)) continue
                    val required=change?.seconds?:0
                    for(day in daysToScan) {
                        if(run.service !in days[day].orEmpty())continue
                        if(last?.id==run.id && l.legs.last().serviceDate==day)continue
                        val startTime=midnight(day)
                        val board=startTime.plusSeconds(call.departure.toLong())
                        val wait=Duration.between(l.at,board).seconds-required
                        if(wait<0 || (last==null && board>=firstCutoff))continue
                        for(i in index+1 until run.calls.size) {
                            val exit=run.calls[i]
                            if(exit.dropOff!=0)continue
                            val at=startTime.plusSeconds(exit.arrival.toLong())
                            if(best!=null && at>=best.at)break
                            val key=exit.stop to run.id
                            if(next[key]?.let{it.at<=at}==true)continue
                            val leg=TransitLeg(day,run,call,exit,board,at,wait,change)
                            val label=Label(exit.stop,at,l.legs+leg)
                            if(exit.stop==destination) best=label else next[key]=label
                        }
                    }
                }
            }
            frontier=next.values.toList()
        }
        return best?.let{TransitResult(it.legs,prices(it.legs))}
    }

    fun journeys(origin:String,destination:String,ready:Instant):List<TransitResult> {
        val local=ready.atZone(zone).toLocalDate()
        var at=ready
        return buildList {
            while(size<5 && at.atZone(zone).toLocalDate()==local){
                val trip=earliest(origin,destination,at)?:break
                add(trip)
                at=trip.legs.first().board.plusSeconds(1)
            }
        }
    }

    private fun prices(legs:List<TransitLeg>):List<Long?> {
        var pass:TransitFare?=null
        var first=0
        return legs.mapIndexed { i,leg ->
            val from=stops.getValue(leg.start.stop).zone
            val to=stops.getValue(leg.end.stop).zone
            val via=leg.run.calls.filter{it.seq in leg.start.seq..leg.end.seq}.map{stops.getValue(it.stop).zone}
            val eligible=fares.filter{(it.origin==null || it.origin==from) && (it.destination==null || it.destination==to) &&
                (it.route==null || it.route==leg.run.route)}.groupBy{it.key}.values.filter { rules ->
                rules.all{it.via==null || it.via in via}
            }.map{it.first()}
            val old=pass
            if(old!=null && eligible.any{it.key==old.key} && (old.transfers==null || i-first<=old.transfers) &&
                (old.validSeconds==null || Duration.between(legs[first].board,leg.board).seconds<=old.validSeconds)) {
                0L
            } else {
                first=i
                pass=eligible.singleOrNull()
                eligible.map{it.yen}.distinct().singleOrNull()
            }
        }
    }

    private data class Match(val edge:Int,val fraction:Double,val point:GeoPoint,val error:Double)

    /** Project onto each segment, not just vertices. Long straight roads may have no vertex at a stop. */
    private fun locate(stop:GeoPoint,distance:Double?,line:List<ShapeVertex>,after:Match?):Match? {
        val scale=kotlin.math.cos(Math.toRadians(stop.lat))
        var best:Match?=null
        for(i in (after?.edge?:0) until line.lastIndex) {
            val a=line[i]
            val b=line[i+1]
            val dx=(b.point.lon-a.point.lon)*scale
            val dy=b.point.lat-a.point.lat
            val length2=dx*dx+dy*dy
            if(length2==0.0)continue
            val t=if(distance!=null && a.distance!=null && b.distance!=null && a.distance<b.distance) {
                if(distance !in a.distance..b.distance)continue
                (distance-a.distance)/(b.distance-a.distance)
            } else ((stop.lon-a.point.lon)*scale*dx+(stop.lat-a.point.lat)*dy)/length2
            val f=t.coerceIn(if(i==after?.edge)after.fraction else 0.0,1.0)
            val q=GeoPoint(a.point.lat+dy*f,a.point.lon+(b.point.lon-a.point.lon)*f)
            val error=q.metersTo(stop)
            if(best==null || error<best.error)best=Match(i,f,q,error)
        }
        return best?.takeIf{it.error<=150}
    }

    fun path(leg:TransitLeg):List<GeoPoint> {
        val line=shapes[leg.run.shape]?:return emptyList()
        var first:Match?=null
        var prior:Match?=null
        for(call in leg.run.calls) {
            val stop=stops.getValue(call.stop).point?:return emptyList()
            val m=locate(stop,call.distance,line,prior)?:return emptyList()
            prior=m
            if(call.seq==leg.start.seq)first=m
            if(call.seq==leg.end.seq && first!=null) {
                if(first.edge==m.edge && first.fraction==m.fraction)return emptyList()
                return buildList {
                    add(first.point)
                    for(i in first.edge+1..m.edge)if(line[i].point!=last())add(line[i].point)
                    if(last()!=m.point)add(m.point)
                }
            }
        }
        return emptyList()
    }
}

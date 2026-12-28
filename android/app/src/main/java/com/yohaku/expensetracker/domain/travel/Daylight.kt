package com.yohaku.expensetracker.domain.travel

import java.time.*
import kotlin.math.*

data class GeoPoint(val lat:Double,val lon:Double) {
    init { require(lat in -90.0..90.0 && lon in -180.0..180.0) }
    fun metersTo(other:GeoPoint):Double {
        val a=sin(Math.toRadians(other.lat-lat)/2).pow(2)+
            cos(Math.toRadians(lat))*cos(Math.toRadians(other.lat))*sin(Math.toRadians(other.lon-lon)/2).pow(2)
        return 12_742_000*asin(sqrt(a.coerceIn(0.0,1.0)))
    }
}

data class Daylight(val rise:ZonedDateTime?,val set:ZonedDateTime?)

/** Solar centre crosses -0.833° at a level horizon. Search the actual civil day, including DST. */
fun daylight(point:GeoPoint,date:LocalDate,zone:ZoneId):Daylight {
    val lat=Math.toRadians(point.lat)
    fun altitude(epoch:Long):Double {
        val d=epoch/86400.0-10957.5 // J2000.0
        val anomaly=Math.toRadians((357.529+0.98560028*d)%360)
        val lambda=Math.toRadians((280.459+0.98564736*d+1.915*sin(anomaly)+0.020*sin(2*anomaly))%360)
        val obliquity=Math.toRadians(23.439-0.00000036*d)
        val ra=atan2(cos(obliquity)*sin(lambda),cos(lambda))
        val dec=asin(sin(obliquity)*sin(lambda))
        val angle=Math.toRadians((280.46061837+360.98564736629*d+point.lon)%360)-ra
        return sin(lat)*sin(dec)+cos(lat)*cos(dec)*cos(angle)+sin(Math.toRadians(0.833))
    }
    var t=date.atStartOfDay(zone).toEpochSecond()
    val end=date.plusDays(1).atStartOfDay(zone).toEpochSecond()
    var up=altitude(t)>=0
    var rise:ZonedDateTime?=null
    var set:ZonedDateTime?=null
    while(t<end) {
        val next=min(t+300,end)
        if((altitude(next)>=0)!=up) {
            var a=t
            var b=next
            while(b-a>1) {
                val mid=(a+b)/2
                if((altitude(mid)>=0)==up) a=mid else b=mid
            }
            val crossing=Instant.ofEpochSecond(b).atZone(zone)
            if(b<end) {
                if(up) set=crossing else rise=crossing
            }
            up=!up
        }
        t=next
    }
    return Daylight(rise,set)
}

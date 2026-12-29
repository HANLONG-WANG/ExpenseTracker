package com.yohaku.expensetracker.domain.travel

import java.time.*

enum class Sku(val monthly:Int?,val method:String) {
    MAP(null,"MAP"), COMPLETE(10000,"COMPLETE"),
    TEXT_ID(null,"TEXT"), TEXT_PRO(5000,"TEXT"), TEXT_ENTERPRISE(1000,"TEXT"), TEXT_REVIEWS(1000,"TEXT"),
    NEARBY_PRO(5000,"NEARBY"), NEARBY_ENTERPRISE(1000,"NEARBY"), NEARBY_REVIEWS(1000,"NEARBY"),
    DETAILS_ID(null,"DETAILS"), DETAILS_BASE(10000,"DETAILS"), DETAILS_PRO(5000,"DETAILS"),
    DETAILS_ENTERPRISE(1000,"DETAILS"), DETAILS_REVIEWS(1000,"DETAILS"), PHOTO(1000,"PHOTO"), PHOTO_BYTES(null,"PHOTO_BYTES"),
    ROUTE_BASE(10000,"ROUTE"), ROUTE_PRO(5000,"ROUTE"), ROUTE_ENTERPRISE(1000,"ROUTE"),
    MATRIX_BASE(10000,"MATRIX"), MATRIX_PRO(5000,"MATRIX"), MATRIX_ENTERPRISE(1000,"MATRIX"),
    FORECAST(300000,"FORECAST"), GTFS(null,"GTFS");

    val google get()=this!=FORECAST && this!=GTFS && this!=PHOTO_BYTES
    val places get()=when(method){
        "COMPLETE","TEXT","NEARBY","DETAILS","PHOTO"->true
        else->false
    }
    val unit get()=if(method=="MATRIX")"ELEMENT" else "REQUEST"
    // Per-method quotas alone must cover the most expensive field mask the method can trigger.
    val strictDaily get()=if(places)null else entries.filter{it.method==method}.mapNotNull{it.monthly}.minOrNull()?.let{it/31-1}
}

data class UsageCharge(val sku:Sku,val fields:Set<String> = emptySet(),val units:Int=1,val session:String?=null) {
    init { require(units>0) }
}

object RequestCosts {
    private val ids=setOf("id","name","movedPlace","movedPlaceId","attributions")
    private val base=setOf("formattedAddress","location","types","addressComponents","shortFormattedAddress","viewport")
    private val pro=setOf("displayName","businessStatus","openingDate","googleMapsUri","googleMapsLinks",
        "primaryType","primaryTypeDisplayName","timeZone","utcOffsetMinutes")
    private val enterprise=setOf("nationalPhoneNumber","internationalPhoneNumber","websiteUri","currentOpeningHours",
        "regularOpeningHours","rating","userRatingCount","priceLevel","priceRange")
    private val allowed=ids+base+pro+enterprise+setOf("reviews","photos")
    fun places(method:String,fields:Set<String>,terminating:Boolean=false):UsageCharge {
        require(method in setOf("NEARBY","TEXT","DETAILS") && fields.isNotEmpty() && fields.all{it in allowed})
        require(!terminating || method=="DETAILS")
        val tier=when {
            "reviews" in fields -> "REVIEWS"
            fields.any{it in enterprise} -> "ENTERPRISE"
            method=="NEARBY" || fields.any{it in pro} || method=="TEXT" && fields.any{it !in ids}->"PRO"
            fields.any{it in base} -> "BASE"
            else -> "ID"
        }
        val suffix=if(terminating && tier in setOf("PRO","ENTERPRISE"))"REVIEWS" else tier
        return UsageCharge(Sku.valueOf("${method}_$suffix"),fields)
    }

    fun routes(matrix:Boolean,origins:Int=1,destinations:Int=1,traffic:Boolean=false,
               enterprise:Boolean=false,transit:Boolean=false,optimal:Boolean=false):UsageCharge {
        val limit=if(matrix) { if(transit||optimal)100 else 625 } else 1
        require(origins in 1..limit && destinations in 1..limit && origins*destinations<=limit)
        val method=if(matrix)"MATRIX" else "ROUTE"
        val tier=when { enterprise->"ENTERPRISE";traffic||optimal->"PRO";else->"BASE" }
        return UsageCharge(Sku.valueOf("${method}_$tier"),units=origins*destinations)
    }
}

data class UsagePeriod(val day:LocalDate,val dayEnd:Instant,val monthStart:Instant,val monthEnd:Instant) {
    companion object {
        val pacific:ZoneId=ZoneId.of("America/Los_Angeles")
        fun at(now:Instant,zone:ZoneId=pacific):UsagePeriod {
            val day=now.atZone(zone).toLocalDate()
            val month=day.withDayOfMonth(1)
            return UsagePeriod(day,day.plusDays(1).atStartOfDay(zone).toInstant(),
                month.atStartOfDay(zone).toInstant(),month.plusMonths(1).atStartOfDay(zone).toInstant())
        }
    }
}

/** Covers all projects billed to the same account, including builds and installations sharing them. */
data class SupplierLimit(val verified:Instant,val validUntil:Instant,val unit:String,val sharedDaily:Int,
                         val allocatedDaily:Int,val allocatedMonthly:Int,val enforced:Boolean,
                         val isolated:Boolean,val mobileVerified:Boolean,val wholeMonthProven:Boolean) {
    fun sufficient(sku:Sku,now:Instant):Boolean {
        val daily=sku.strictDaily?:return false
        return enforced && isolated && mobileVerified && verified<=now && now<validUntil &&
            unit==sku.unit && sharedDaily in 1..daily && allocatedDaily in 1..sharedDaily &&
            allocatedMonthly in 1 until requireNotNull(sku.monthly)
    }
}

/** Sent includes ambiguous attempts. The verified baseline covers only rows through its own watermark. */
data class UsageTotals(val requests:Int,val sent:Int,val reserved:Int,val base:Int?,val included:Int=0) {
    val used get()=(base?:0)+sent-included+reserved
    fun remaining(limit:Int):Int?=base?.let{(limit-used).coerceAtLeast(0)}
}

enum class Block { CONFIGURATION, CLOCK, UNKNOWN, DAILY, MONTHLY, MINUTE, HOUR }

fun checkGoogleUsage(charge:UsageCharge,proof:SupplierLimit?,now:Instant,day:UsageTotals,month:UsageTotals,
                     localLimit:Int,enabled:Boolean,clockTrusted:Boolean):Block? {
    val sku=charge.sku
    require(sku.google)
    if(!enabled)return Block.CONFIGURATION
    if(sku.monthly==null)return null
    if(!clockTrusted)return Block.CLOCK
    if(sku.places)return null
    if(proof==null || !proof.sufficient(sku,now))return Block.CONFIGURATION
    if((day.base==null || month.base==null) && !proof.wholeMonthProven)return Block.UNKNOWN
    if(day.used.toLong()+charge.units>proof.allocatedDaily)return Block.DAILY
    if(month.used.toLong()+charge.units>minOf(localLimit,proof.allocatedMonthly))return Block.MONTHLY
    return null
}

// Conservative sliding windows avoid assuming provider reset time. Free endpoint only, no key.
val forecastWindows=listOf(60L to (599 to Block.MINUTE),3600L to (4999 to Block.HOUR),
    86400L to (9999 to Block.DAILY),31*86400L to (299999 to Block.MONTHLY))

package com.yohaku.expensetracker.domain.travel

import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class TravelDates(val start:LocalDate,val end:LocalDate) {
    constructor(start:String,end:String):this(LocalDate.parse(start),LocalDate.parse(end))
    init { require(!end.isBefore(start)) }
    val nights get() = ChronoUnit.DAYS.between(start,end)
    val days get() = nights+1
    fun number(date:LocalDate) = ChronoUnit.DAYS.between(start,date)+1
    fun dates() = generateSequence(start) { if(it<end) it.plusDays(1) else null }
}

fun checkZone(id:String) {
    require(id in ZoneId.getAvailableZoneIds()) { "请选择有效时区 / 有効なタイムゾーンを選択してください" }
}

fun coordinates(lat:String,lon:String):Pair<Int?,Int?> {
    if(lat.isBlank() && lon.isBlank()) return null to null
    fun axis(value:String,range:Int):Int {
        val n=value.trim().toBigDecimalOrNull()
        require(n!=null && n.abs()<=range.toBigDecimal() && n.stripTrailingZeros().scale()<=7) {
            "请核对经纬度，最多 7 位小数 / 緯度・経度は小数点以下7桁以内で確認してください"
        }
        return n.movePointRight(7).intValueExact()
    }
    return axis(lat,90) to axis(lon,180)
}

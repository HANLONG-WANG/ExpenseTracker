package com.yohaku.expensetracker.domain.travel

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Plan quotes are independent of the currencies enabled for ledger accounts. */
enum class QuoteCurrency(val digits:Int) {
    JPY(0), CNY(2), USD(2), THB(2), SGD(2), IDR(2), MYR(2), PHP(2), VND(0);
    fun parse(text:String):TravelPrice {
        val value=text.trim().toBigDecimalOrNull()
        require(value!=null && value.signum()>=0 && value.stripTrailingZeros().scale()<=digits) {
            "$name 金额须非负，最多 $digits 位小数 / $name は0以上、小数点以下 $digits 桁までです"
        }
        return TravelPrice(value.movePointRight(digits).longValueExact(),name)
    }
}

@Serializable data class TravelPrice(val minor:Long,val currency:String) {
    init { require(minor>=0); QuoteCurrency.valueOf(currency) }
    val decimal get()=BigDecimal.valueOf(minor,QuoteCurrency.valueOf(currency).digits)
    fun display()=currency+" "+DecimalFormat(if(decimal.scale()==0)"#,##0" else "#,##0.00",
        DecimalFormatSymbols(Locale.JAPAN)).format(decimal)
}

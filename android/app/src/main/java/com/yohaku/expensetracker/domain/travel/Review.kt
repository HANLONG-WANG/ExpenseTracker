package com.yohaku.expensetracker.domain.travel

data class Distance(val planned:Long,val used:Long,val missing:Int)
fun Itinerary.distance():Distance{
    val edges=days.flatMap{stops(it.date).pairs()}.filterNot{(a,b)->a.endpoint!=null&&a.endpoint==b.place}
    val ids=orders.flatMap{it.segments}.filter{it.state=="USED"}.map{it.id}.toSet()
    val valid=edges.mapNotNull{(a,b)->moves.find{it.active&&it.from==a.id&&it.to==b.id}}.distinctBy{it.id}
    return Distance(valid.sumOf{it.meters?.toLong()?:0},valid.filter{it.id in ids}.sumOf{it.meters?.toLong()?:0},
        edges.size-valid.count{it.meters!=null})
}
fun Itinerary.departureEstimate(me:String):Long?{
    var total=0L
    for(c in effective()){
        val value=c.baseAmount(base)?:return null
        val amount=c.amount?.minor?:return null
        if(amount==0L)continue
        val selected=when(basis){
            "MINE"->c.quote.portions.sumOf{it.shares[me]?:0}
            "PAID"->{if(c.quote.portions.any{it.payer==null})return null;c.quote.portions.filter{it.payer==me}.sumOf{it.minor!!}}
            else->amount
        }
        total+=value.toBigDecimal().multiply(selected.toBigDecimal()).divide(amount.toBigDecimal(),0,java.math.RoundingMode.HALF_UP).longValueExact()
    }
    return total
}

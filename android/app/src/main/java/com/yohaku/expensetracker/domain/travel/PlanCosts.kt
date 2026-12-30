package com.yohaku.expensetracker.domain.travel

import kotlinx.serialization.Serializable
import java.math.RoundingMode

@Serializable data class RateQuote(val base:String,val rate:String,val date:String,val source:String="MANUAL") {
    fun convert(price:TravelPrice):Long {
        val value=rate.toBigDecimal()
        require(value.signum()>0)
        return price.decimal.multiply(value).movePointRight(QuoteCurrency.valueOf(base).digits)
            .setScale(0,RoundingMode.HALF_UP).longValueExact()
    }
}
@Serializable data class Portion(val kind:String,val minor:Long?,val payer:String?,val shares:Map<String,Long>,
    val due:Stamp?=null,val declared:Long=0,val paidDate:String?=null,val id:String=newKey())
@Serializable data class Quote(val unit:TravelPrice?,val count:Int=1,val perPerson:Boolean=false,
    val rate:RateQuote?=null,val mode:String="UNKNOWN",val portions:List<Portion> = emptyList(),
    val id:String=newKey(),val createdAt:Long=System.currentTimeMillis()) {
    // Trip packages and copied plans may carry a specific payer on an UNKNOWN quote.
    // The actual portions also drive paid totals. Keep explicit allocation strategies.
    val payerChoice get()=when(mode){
        "EACH","CUSTOM"->mode
        else->portions.map{it.payer}.distinct().singleOrNull()?:"UNKNOWN"
    }
    val total get()=unit?.let{it.copy(minor=Math.multiplyExact(it.minor,if(perPerson)count.toLong() else 1L))}
    val declared get()=portions.sumOf{it.declared}
    fun validate() {
        require(count>0 && portions.isNotEmpty())
        require(portions.all { p->p.minor?.let { m-> p.declared in 0..m && p.shares.values.all{it>=0} &&
            p.shares.values.fold(0L,Math::addExact)==m }?: (p.declared==0L && p.shares.isEmpty()) })
        require(if(total==null) portions.all{it.minor==null} else portions.fold(0L){v,p->Math.addExact(v,p.minor!!)}==total!!.minor){
            "分期金额与总价不符 / 分割額の合計が一致しません"
        }
        if(rate!=null && total!=null)rate.convert(total!!)
    }
}

/** A change of route timing or notes must not rebuild payment terms, including
 * installments and links that are not editable in the route form. */
fun Itinerary.editMove(move:Move,updatePrice:Boolean,estimate:()->Cost?):Itinerary {
    val next=withMove(move)
    if(!updatePrice)return next
    val old=costs.find{it.target==move.id}
    val draft=estimate()
    val revised=if(old==null || draft==null)draft else old.copy(
        quote=draft.quote,category=draft.category,categoryName=draft.categoryName)
    return next.price(revised,move.id)
}
@Serializable data class Cost(val target:String,val title:String,val quote:Quote,val category:String?=null,
    val categoryName:String="",val committed:Boolean=false,val related:List<String> = emptyList(),
    val dates:List<String> = emptyList(),val id:String=newKey(),val cancelled:Boolean=false) {
    val amount get()=quote.total
    fun baseAmount(base:String):Long? {
        val total=amount?:return null
        if(total.currency==base)return total.minor
        return quote.rate?.takeIf{it.base==base}?.convert(total)
    }
}
fun distribute(minor:Long,people:List<String>):Map<String,Long> {
    require(people.isNotEmpty() && people.distinct().size==people.size)
    return people.mapIndexed{i,id->id to (minor/people.size+if(i<minor%people.size)1 else 0)}.toMap()
}

fun Quote.allocate(people:List<String>,payer:String?,deposit:Long=0,paid:Long=0,due:Stamp?=null,
                   custom:Map<String,Long> = emptyMap(),shares:Map<String,Long> = emptyMap(),paidDate:String?=null):Quote {
    val amount=total?.minor
    require(deposit in 0..(amount?:0) && paid in 0..(amount?:0)){"请核对订金与已付金额 / 手付金・支払額を確認してください"}
    if(amount==null)return copy(portions=listOf(Portion("ESTIMATE",null,payer,emptyMap(),due)))
    val weights=shares.ifEmpty{distribute(amount,people)}
    require(weights.values.sum()==amount && weights.values.all{it>=0} && weights.keys.all{it in people})
    var leftPaid=paid
    val remaining=weights.toMutableMap()
    val result=mutableListOf<Portion>()
    fun add(kind:String,m:Long,who:String?,values:Map<String,Long>) {
        val paidHere=minOf(m,leftPaid)
        leftPaid-=paidHere
        result+=Portion(kind,m,who,values,if(kind=="DEPOSIT")null else due,paidHere,if(paidHere>0)paidDate else null)
        values.forEach{(id,n)->remaining[id]=remaining.getValue(id)-n}
    }
    val payers=when(mode){
        "EACH"->weights
        "CUSTOM"->custom
        else->mapOf(payer to amount)
    }
    require(payers.values.sum()==amount && payers.values.all{it>=0}){"付款合计不符 / 支払額が一致しません"}
    var advance=deposit
    payers.forEach{(who,part)->
        val first=minOf(part,advance)
        advance-=first
        for((kind,n) in listOf("DEPOSIT" to first,(if(deposit>0)"BALANCE" else "ESTIMATE") to part-first)){
            if(n==0L && (kind=="DEPOSIT" || amount>0))continue
            val available=remaining.values.sum()
            val slice=if(mode=="EACH")mapOf(who!! to n) else if(n==available)remaining.toMap() else {
                val pieces=remaining.mapValues{(_,v)->(v.toBigInteger()*n.toBigInteger()/available.toBigInteger()).longValueExact()}.toMutableMap()
                var extra=n-pieces.values.sum()
                for((k,v) in pieces)if(extra>0 && v<remaining.getValue(k)){pieces[k]=v+1;extra--}
                pieces
            }
            add(kind,n,who,slice)
        }
    }
    return copy(portions=result).also{it.validate()}
}
data class CostSummary(val estimate:Long,val due:Long,val declared:Long,val missingPrice:Int,val missingRate:Int){
    val total get()=estimate+due+declared
}
fun List<Cost>.summary(base:String,date:String?=null):CostSummary {
    var estimate=0L;var due=0L;var declared=0L;var missingPrice=0;var missingRate=0
    for(cost in distinctBy{it.id}){
        val amount=cost.amount
        if(amount==null){missingPrice++;continue}
        val total=cost.baseAmount(base)
        if(total==null){missingRate++;continue}
        val paid=if(amount.minor==0L)0 else (total.toBigInteger()*cost.quote.declared.toBigInteger()/amount.minor.toBigInteger()).longValueExact()
        fun slice(v:Long)=if(date==null||cost.dates.isEmpty())v else distribute(v,cost.dates)[date]?:0
        declared+=slice(paid)
        if(cost.committed)due+=slice(total)-slice(paid) else estimate+=slice(total)-slice(paid)
    }
    return CostSummary(estimate,due,declared,missingPrice,missingRate)
}

fun Cost.installments(amounts:List<Long>):Cost {
    require(quote.portions.size==1&&amounts.size>=2&&amounts.all{it>0}&&amounts.fold(0L,Math::addExact)==amount?.minor){
        "按同一付款方拆期，分期合计须等于总价 / 支払者を一人選び、分割額を合計に合わせてください"
    }
    val part=quote.portions.single()
    var declared=part.declared
    val remaining=part.shares.toMutableMap()
    val next=amounts.mapIndexed{i,n->
        val values=com.yohaku.expensetracker.domain.activity.apportion(n,remaining.values.map{it.toBigDecimal()})
        val shares=remaining.keys.zip(values).toMap()
        shares.forEach{(id,value)->remaining[id]=remaining.getValue(id)-value}
        val paid=minOf(n,declared);declared-=paid
        part.copy(kind="INSTALLMENT",minor=n,shares=shares,declared=paid,id=newKey(),paidDate=part.paidDate.takeIf{paid>0})
    }
    return copy(quote=quote.copy(portions=next))
}

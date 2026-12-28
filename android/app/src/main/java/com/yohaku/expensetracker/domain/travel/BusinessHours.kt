package com.yohaku.expensetracker.domain.travel

import java.time.*

private val dateToken=Regex("""(?:(\d{4})[-/])?(\d{1,2})[-/月](\d{1,2})日?""")
private val clockToken=Regex("""(\d{1,2})(?::([0-5]\d)|時(?:([0-5]?\d)分)?)""")
private val separators=Regex("""[\s・、,，;；]+|(?<!\d)/""")
private val weekdayPrefixes=Regex("""毎週|每周|星期|周|週|曜日|曜""")
private val dash=Regex("[〜～~–—至到]")

/** Only evaluate the supported civil calendar notation. Unknown qualifiers (e.g. holidays)
 * must not silently authorize a visit. */
private fun String.applies(day:LocalDate):Boolean? {
    val weekday=day.dayOfWeek.value
    val raw=trim()
    if(raw==day.dayOfWeek.name)return true
    if(raw=="平日" || raw=="工作日")return weekday<=5
    if(raw=="周末")return weekday>=6
    if(raw in setOf("毎日","每天","全日"))return true
    val parts=raw.split(separators).filter{it.isNotEmpty()}
    var unknown=false
    for(part in parts){
        val date=dateToken.matchEntire(part)
        if(date!=null){
            val (year,m,d)=date.destructured
            if((year=="" || year.toInt()==day.year) && m.toInt()==day.monthValue && d.toInt()==day.dayOfMonth)return true
            continue
        }
        val days=part.replace(weekdayPrefixes,"").replace(dash,"-").replace('天','日')
        fun index(c:Char)=maxOf("一二三四五六日".indexOf(c),"月火水木金土日".indexOf(c))+1
        if(days.length==3 && days[1]=='-' && index(days.first())>0 && index(days.last())>0){
            val a=index(days.first());val b=index(days.last())
            if((weekday-a+7)%7<=(b-a+7)%7)return true
        } else if(days.isEmpty() || days.any{index(it)==0})unknown=true
        else if(days.any{index(it)==weekday})return true
    }
    return if(unknown || parts.isEmpty())null else false
}

private fun String.closedOn(day:LocalDate)=when(trim()){
    "","无","なし","無休","年中無休","全年无休"->false
    else->applies(day)
}

private data class Hours(val selector:String,val open:Int,val close:Int)
private fun ranges(raw:String):List<Hours>? {
    val clocks=clockToken.findAll(raw).toList()
    if(clocks.isEmpty() || clocks.size%2!=0 || raw.substring(clocks.last().range.last+1).isNotBlank())return null
    fun MatchResult.minutes()=groupValues[1].toInt()*60+(groupValues[2].ifEmpty{groupValues[3]}.toIntOrNull()?:0)
    var last=0
    var label="毎日"
    return clocks.chunked(2).map{(first,second)->
        val prefix=raw.substring(last,first.range.first).trim(' ',',','，','、',';','；','\n',':','：')
        if(prefix.isNotEmpty())label=prefix
        last=second.range.last+1
        val start=first.minutes();val end=second.minutes()
        if(start>=1440 || end>1440 || start==end)return null
        Hours(label,start,if(end<start)end+1440 else end)
    }
}

internal fun Stop.business(day:String,zone:String,begin:Instant?,finish:Instant?):List<Issue> = buildList {
    if(kind!="STOP" && kind!="RESERVATION")return@buildList
    val z=ZoneId.of(business?.zone?:zone)
    val date=begin?.atZone(z)?.toLocalDate()?:LocalDate.parse(day)
    fun LocalDate.at(minutes:Int)=atStartOfDay().plusMinutes(minutes.toLong()).atZone(z).toInstant()
    if(begin!=null && lastEntry.isNotBlank()){
        val limit=date.atTime(LocalTime.parse(lastEntry)).atZone(z).toInstant()
        if(begin>limit)add(Issue(Problem.LAST_ENTRY,id,limit.untilMinutes(begin)))
    }
    val evidence=business
    if(evidence!=null){
        val unavailable=evidence.status in setOf("CLOSED_TEMPORARILY","CLOSED_PERMANENTLY") ||
            evidence.status=="FUTURE_OPENING" && evidence.opening.isNotEmpty() && date.toString()<evidence.opening
        if(evidence.unlisted || unavailable || evidence.status!="OPERATIONAL"){
            add(Issue(if(unavailable && !evidence.unlisted)Problem.CLOSED else Problem.HOURS,id))
            return@buildList
        }
    }
    val observed=evidence?.verifiedDate?.let{LocalDate.parse(it)}
    val supplied=evidence!=null && evidence.weekly==opens && closes.isBlank()
    val weekly="$opens $closes".trim()
    val regular=if(weekly.lowercase() in setOf("24","24h","24小时","24小时营业","24時間","24時間営業"))
        listOf(Hours("毎日",0,1440)) else ranges(weekly)
    val special=evidence?.special?.takeIf{it.isNotBlank()}?.let(::ranges)
    fun calendar(d:LocalDate):List<Hours>? {
        if(!supplied || observed==null || d !in observed..observed.plusDays(6))return regular
        return when(evidence.currentState){
            CurrentHours.CLOSED->emptyList()
            CurrentHours.INCOMPLETE->null
            null->if(evidence.special.isBlank())regular else special
        }
    }
    val windows=mutableListOf<Pair<Instant,Instant>>()
    var uncertain=closed.closedOn(date)==null || calendar(date)==null
    var unknownAfter:Instant?=null
    // Each civil day chooses its own source, including a visit crossing the seven-day boundary.
    val last=finish?.minusNanos(1)?.atZone(z)?.toLocalDate()?:date
    for(d in generateSequence(date.minusDays(1)){it.plusDays(1)}.takeWhile{it<=maxOf(date,last)}){
        val rules=calendar(d)
        if(d>date && (rules==null || closed.closedOn(d)==null) && unknownAfter==null)unknownAfter=d.at(0)
        for(rule in rules.orEmpty()){
            if(d<date && rule.close<=1440)continue
            val match=rule.selector.applies(d)
            if(match==null || closed.closedOn(d)==null)uncertain=true
            else if(match && closed.closedOn(d)==false)windows+=d.at(rule.open) to d.at(rule.close)
        }
    }
    val today=windows.filter{it.second>date.at(0) && it.first<date.at(1440)}
    var current=begin?.let{start->today.filter{start>=it.first && start<it.second}.maxByOrNull{it.second}}
    for(w in windows.sortedBy{it.first}){
        val span=current?:break
        if(w.first<=span.second && w.second>span.second)current=span.first to w.second
    }
    when{
        current==null && closed.closedOn(date)==true->add(Issue(Problem.CLOSED,id))
        supplied && !uncertain && today.isEmpty()->add(Issue(Problem.CLOSED,id))
        uncertain || today.isEmpty()->add(Issue(Problem.HOURS,id))
        begin==null->Unit
        current==null->{
            val next=today.map{it.first}.filter{it>begin}.minOrNull()
            if(next==null)add(Issue(Problem.CLOSED,id)) else add(Issue(Problem.EARLY,id,begin.untilMinutes(next)))
        }
        unknownAfter!=null && current.second>=unknownAfter->add(Issue(Problem.HOURS,id))
        finish!=null && finish>current.second->add(Issue(Problem.SHORT,id,current.second.untilMinutes(finish)))
    }
}

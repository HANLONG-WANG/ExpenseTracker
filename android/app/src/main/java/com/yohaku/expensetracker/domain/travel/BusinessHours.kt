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
    val z=ZoneId.of(zone)
    val date=begin?.atZone(z)?.toLocalDate()?:LocalDate.parse(day)
    fun LocalDate.at(minutes:Int)=atStartOfDay().plusMinutes(minutes.toLong()).atZone(z).toInstant()
    if(begin!=null && lastEntry.isNotBlank()){
        val limit=date.atTime(LocalTime.parse(lastEntry)).atZone(z).toInstant()
        if(begin>limit)add(Issue(Problem.LAST_ENTRY,id,limit.untilMinutes(begin)))
    }
    val hours="$opens $closes".trim()
    val allDay=hours.lowercase() in setOf("24","24h","24小时","24小时营业","24時間","24時間営業")
    val rules=if(allDay)listOf(Hours("毎日",0,1440)) else ranges(hours)
    var uncertain=closed.closedOn(date)==null || rules==null
    val windows=mutableListOf<Pair<Instant,Instant>>()
    for(rule in rules.orEmpty()){
        for(d in listOf(date.minusDays(1),date)){
            if(d<date && rule.close<=1440)continue
            val match=rule.selector.applies(d)
            if(match==null || closed.closedOn(d)==null)uncertain=true
            else if(match && closed.closedOn(d)==false)windows+=d.at(rule.open) to d.at(rule.close)
        }
    }
    val current=begin?.let{start->windows.filter{start>=it.first && start<it.second}.maxByOrNull{it.second}}
    when{
        current==null && closed.closedOn(date)==true->add(Issue(Problem.CLOSED,id))
        uncertain || windows.isEmpty()->add(Issue(Problem.HOURS,id))
        begin==null->Unit
        current==null->{
            val next=windows.map{it.first}.filter{it>begin}.minOrNull()
            if(next==null)add(Issue(Problem.CLOSED,id)) else add(Issue(Problem.EARLY,id,begin.untilMinutes(next)))
        }
        finish!=null && finish>current.second && !allDay->add(Issue(Problem.SHORT,id,current.second.untilMinutes(finish)))
    }
}

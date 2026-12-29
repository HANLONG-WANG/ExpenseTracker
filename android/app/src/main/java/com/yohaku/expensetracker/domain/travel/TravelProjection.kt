package com.yohaku.expensetracker.domain.travel

enum class Use { LOCAL, BACKUP, CLIPBOARD, TRIP, CLOUD, CALENDAR, PDF, IMAGE, PUBLIC, WEATHER, MAP, ROUTE, VIEWER }
@kotlinx.serialization.Serializable data class ProjectedField(val path:String,val value:String,val version:String,val origin:String,val attribution:String,
    val uses:String,val sensitive:Boolean=false,val license:String="OWNER")
data class OutboundSelection(val purpose:Use,val version:String,val fields:Set<String>,val sensitive:Set<String> = emptySet(),
    val acceptedThirdPartyRisk:Boolean=false,val targetService:String?=null)
data class Projection(val fields:List<ProjectedField>,val withheld:Set<String>)

/** A supplied mask can narrow a source grant. It cannot turn a provider value into an independent position. */
object TravelProjection {
    private val savedGoogle=setOf(Use.LOCAL,Use.BACKUP,Use.TRIP,Use.CLOUD,Use.PDF,Use.IMAGE,Use.PUBLIC)
    fun grant(origin:String)=when(origin) {
        "USER","OWNER","OPEN"->Use.entries.toSet()
        "GOOGLE_PLACES"->savedGoogle+setOf(Use.VIEWER,Use.MAP,Use.ROUTE)
        "MERCHANT"->setOf(Use.LOCAL,Use.BACKUP,Use.TRIP,Use.PDF,Use.IMAGE,Use.PUBLIC,Use.CLOUD)
        "MATERIAL"->setOf(Use.LOCAL,Use.BACKUP,Use.VIEWER)
        else->emptySet()
    }
    fun uses(origin:String)=grant(origin).joinToString(","){it.name}
    fun project(values:List<ProjectedField>,request:OutboundSelection):Projection {
        val accepted=values.filter { f->
            val providerAction=f.origin=="GOOGLE_PLACES" && when(request.purpose){
                Use.MAP,Use.ROUTE->request.targetService=="google" && f.path in setOf("name","localName","coordinates","mapUri")
                Use.VIEWER->request.targetService==f.path && f.path in setOf("phone","website","mapUri")
                else->false
            }
            f.version==request.version && f.path in request.fields && request.purpose in grant(f.origin) &&
                request.purpose.name in f.uses.split(',') && f.attribution.isNotBlank() && f.license.isNotBlank() &&
                (!f.sensitive || f.path in request.sensitive || request.purpose in setOf(Use.LOCAL,Use.BACKUP)) &&
                (f.origin!="GOOGLE_PLACES" || request.purpose in setOf(Use.LOCAL,Use.BACKUP) ||
                    providerAction || request.acceptedThirdPartyRisk && request.targetService==null && request.purpose in savedGoogle)
        }
        return Projection(accepted,request.fields-accepted.map{it.path}.toSet())
    }
}

fun ProjectedField.displayValue():String=if(path!="coordinates")value else value.split(',').joinToString(","){
    java.math.BigDecimal.valueOf(it.toLong(),7).stripTrailingZeros().toPlainString()
}

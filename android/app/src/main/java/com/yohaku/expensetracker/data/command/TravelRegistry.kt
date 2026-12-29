package com.yohaku.expensetracker.data.command

import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*

@Serializable data class AdjustDates(val startDate:String,val endDate:String,val shift:Boolean=false)
@Serializable data class AdjustTrip(val basis:String,val mode:String,val startTime:String?=null,val walkLimit:Int?=null)
@Serializable data class EnableJourney(val enabled:Boolean)
@Serializable data class AddMembers(val guests:Int)
@Serializable data class MarkVisit(val uid:String,val arrival:Stamp)
@Serializable data class CompleteItem(val uid:String,val packed:Int)
@Serializable data class VersionName(val name:String)
@Serializable data class ChooseVersion(val uid:String,val dates:List<String>)
@Serializable data class AllocatePayment(val event:String,val portion:String,val original:Long,val order:Long)
@Serializable data class UnlinkPayment(val event:String)
@Serializable data class AllocateRefund(val event:String,val refund:String,val shares:List<AnonymousShare> = emptyList())
@Serializable data class AnonymousShare(val member:String,val minor:Long)
@Serializable data class IndependentCost(val payer:String,val title:String,val date:String,val amount:TravelPrice,val baseMinor:Long?)
@Serializable data class SelectFund(val portion:String,val reserve:String?)
@Serializable data class MoveNode(val uid:String,val date:String,val before:String?=null)
@Serializable data class ExchangeDays(val first:String,val second:String)
@Serializable data class CreateJourney(val name:String,val startDate:String?,val endDate:String?,val zone:String,
    val people:Int=1,val budgetMinor:Long?=null,val basis:String="GROUP",val cities:List<DestinationInfo> = emptyList())
@Serializable data class SuggestLocation(val name:String,val address:String="",val group:String="",val category:String="")
@Serializable data class SuggestDay(val date:String,val title:String,val start:String?=null,val zone:String?=null,val dayNumber:Int?=null)
/** Strict wire union shared by node.save and booking.save. A version is not a local place ID. */
internal sealed interface TravelPlaceRef {
    data class Submitted(val version:String):TravelPlaceRef
    data class Created(val step:CommandRef):TravelPlaceRef
}
internal fun JsonElement?.travelPlaceRef():TravelPlaceRef?=when(this){
    null,JsonNull->null
    is JsonPrimitive->{require(isString&&content.isNotBlank());TravelPlaceRef.Submitted(content)}
    else->TravelPlaceRef.Created(commandJson.decodeFromJsonElement<CommandRef>(this).also{require(it.output=="place")})
}

@Serializable data class SuggestStop(val title:String,val date:String,val time:String?=null,val minutes:Int?=null,
    val uid:String?=null,val place:JsonElement?=null,val zone:String?=null,val fixed:Boolean=false,val dayNumber:Int?=null)
@Serializable data class SuggestOrder(val title:String,val type:String,val start:Stamp,val end:Stamp?=null,
    val address:String="",val reference:String="",val cancelBy:Stamp?=null,val segments:List<Segment> = emptyList(),
    val place:JsonElement?=null,val room:String="",val note:String="",val sourceUid:String?=null)
@Serializable data class SuggestRoute(val from:JsonElement,val to:JsonElement,val mode:String,val summary:String,
    val depart:Stamp?=null,val arrive:Stamp?=null,val minutes:Int?=null,val transfers:List<String> = emptyList(),
    val fare:TravelPrice?=null,val fareKind:String="CASH",val group:String?=null,val wait:Int=0)
@Serializable data class SelectRoute(val route:CommandRef)
@Serializable data class SuggestPrice(val target:JsonElement,val amount:TravelPrice,val title:String,val count:Int=1,val perPerson:Boolean=false)
@Serializable data class SuggestCheck(val title:String,val group:String="",val packing:Boolean=false,val quantity:Int=1,
    val due:Stamp?=null,val order:JsonElement?=null)
@Serializable data class SuggestAlert(val target:JsonElement,val minutes:Int,val kind:String="start")
@Serializable data class AttachOrder(val order:String,val sourceUid:String)
@Serializable data class SuggestTicket(val title:String,val order:JsonElement,val sourceUid:String?=null,val page:Int=1)
@Serializable data class TravelEdits(val excluded:Set<String> = emptySet(),val inputs:Map<String,JsonObject> = emptyMap(),
    val keep:Set<String> = emptySet(),val choices:Map<String,Boolean> = emptyMap(),val alternative:Boolean=false,val revision:Int=0)

private inline fun <reified T> travelCapability(name:String,output:String,example:T,description:String,
    refs:Map<String,JsonElement> = emptyMap()):CommandCapability{
    val schema=patchSchema(descriptorSchema(serializer<T>().descriptor),refs)
    return CommandCapability(name,1,schema,mapOf(output to output),"No payment, notification, booking or calendar action.",
        "Selected travel scope and unchanged source identity",listOf(ConfirmationKind.INFORMATION,ConfirmationKind.RISK),
        listOf("target","date","zone","time","price","evidence","dependencies"),description,encoded(example).jsonObject,
        "Undo the complete batch unless edited or referenced.")
}
private val allTravel by lazy{
    val stamp=Stamp("2030-02-10","15:00","Asia/Tokyo")
    val place=mapOf("place" to nullableSchema(referenceSchema("place")))
    val order=mapOf("order" to referenceSchema("booking"))
    listOf(
        travelCapability("trip.setEnabled","trip",EnableJourney(false),"Enable or suspend the selected trip. Requires individual confirmation."),
        travelCapability("trip.reschedule","trip",AdjustDates("2030-02-08","2030-02-15"),"Change trip dates. Never shift booked orders or ledger dates."),
        travelCapability("trip.settings","trip",AdjustTrip("MINE","TRANSIT"),"Edit selected trip preferences."),
        travelCapability("member.save","member",AddMembers(1),"Add anonymous guest slots."),
        travelCapability("visit.set","visit",MarkVisit("n1",stamp),"Propose a visit. User must verify the fact."),
        travelCapability("checkItem.complete","check",CompleteItem("item1",1),"Update packing count after verification."),
        travelCapability("version.save","version",VersionName("冬"),"Save a named version."),
        travelCapability("alternative.save","version",VersionName("雨の日"),"Save an alternative for selected dates."),
        travelCapability("version.restore","version",ChooseVersion("v1",listOf(stamp.date)),"Restore authorized dates from the selected version."),
        travelCapability("alternative.apply","version",ChooseVersion("v1",listOf(stamp.date)),"Switch the selected alternative."),
        travelCapability("payment.link","payment",AllocatePayment("event","portion",1200,1200),"Allocate a selected existing payment. No new entry or reserve use."),
        travelCapability("payment.unlink","payment",UnlinkPayment("event"),"Detach a selected payment from planned amounts."),
        travelCapability("refund.allocate","refund",AllocateRefund("event","refund"),"Recalculate the chosen refund and later allocations. Empty shares use remaining weights."),
        travelCapability("companion.save","payment",IndependentCost("guest","昼食",stamp.date,TravelPrice(900,"JPY"),900),"Individual companion spending, never an expense or a debt."),
        travelCapability("fund.link","fund",SelectFund("portion","reserve"),"Match one selected reserve to a planned portion."),
        travelCapability("node.move","node",MoveNode("n1",stamp.date),"Move an unlocked selected item."),
        travelCapability("node.unplace","node",MoveNode("n1",""),"Return an unlocked item to the unplaced list."),
        travelCapability("day.exchange","day",ExchangeDays("2030-02-10","2030-02-11"),"Swap unlocked items between fully selected dates."),
        travelCapability("trip.create","trip",CreateJourney("冬の旅",stamp.date,"2030-02-12",stamp.zone),"Create one dated trip. Missing dates require local correction."),
        travelCapability("place.save","place",SuggestLocation("運河",group="小樽"),"Add a place and optionally group the favorite."),
        travelCapability("tripDay.save","day",SuggestDay(stamp.date,"小樽"),"Set one selected day."),
        travelCapability("node.save","node",SuggestStop("運河",stamp.date,"09:37",60),"Insert an item or edit an unlocked selected uid. For time-only edits echo the exact submitted title, including placeholders. Never infer a hidden title.",place),
        travelCapability("booking.attach","asset",AttachOrder("existing-order","selected-source"),"Attach an authorized receipt to one selected existing booking. Do not change status, price or payment."),
        travelCapability("booking.save","booking",SuggestOrder("宿","STAY",stamp,stamp.copy(date="2030-02-12")),"Candidate stay, transport or reservation. Supply both endpoints and local zones.",place),
        travelCapability("route.save","route",SuggestRoute(JsonPrimitive("n1"),JsonPrimitive("n2"),"TRAIN","快速",minutes=33),
            "Create a candidate for the selected adjacent pair. Group mutually exclusive proposals.",mapOf("from" to referenceSchema("node"),"to" to referenceSchema("node"))),
        travelCapability("route.select","move",SelectRoute(CommandRef("r1","route")),"Replace one ordinary move using the preceding candidate."),
        travelCapability("tripCost.save","cost",SuggestPrice(JsonPrimitive("n1"),TravelPrice(980,"JPY"),"運賃"),
            "Estimate only. Price once; do not repeat route fare.",mapOf("target" to buildJsonObject{put("anyOf",JsonArray(listOf("node","booking","move").map(::referenceSchema)))})),
        travelCapability("checkItem.save","check",SuggestCheck("防寒具",packing=true),"Add a packing item or task.",mapOf("order" to nullableSchema(referenceSchema("booking")))),
        travelCapability("reminder.save","reminder",SuggestAlert(JsonPrimitive("b1"),45),"Suggest a reminder, disabled until reviewed.",mapOf("target" to referenceSchema("booking"))),
        travelCapability("ticket.save","ticket",SuggestTicket("乗車券",JsonPrimitive("b1")),"Candidate proof, never an activated ticket.",order)
    )
}
// Retain the exact v1 catalogue for already sealed jobs. An old string-shaped
// slot was never permission to use an existing place.
private val versionedTravel by lazy {
    val reference=nullableSchema(referenceSchema("place"))
    val slot=JsonObject(reference+buildJsonObject{
        put("x-travel-version","trip.fields[].version")
        put("description","Use the exact version string of a disclosed place, or a preceding place.save output. Never send a place ID.")
    })
    allTravel.map{cap->if(cap.name !in setOf("node.save","booking.save"))cap else cap.copy(
        description=cap.description+" For a selected place set place to its trip.fields[].version string. This links the version without creating or editing a place.",
        inputSchema=patchSchema(cap.inputSchema,mapOf("place" to slot)))}
}

class TravelRegistry(val names:List<String>,private val versioned:Boolean=true){
    val commands=(if(versioned)versionedTravel else allTravel).filter{it.name in names}
    init{require(commands.size==names.size)}
    private val body=buildJsonObject{
        put("format","yohaku.capabilities");put("version",1);put("profile",TRAVEL_PROFILE)
        put("commands",encoded(commands));put("limits",buildJsonObject{put("steps",500);put("targets",5000)})
        put("localOnly",encoded(travelLocalOnly))
    }
    val catalogDigest=digest(body)
    fun export()=JsonObject(body+("catalogDigest" to JsonPrimitive(catalogDigest)))
    fun schema()=if(commands.isNotEmpty())CommandRegistry().planSchema(commands)else patchSchema(
        descriptorSchema(CommandPlan.serializer().descriptor),mapOf("steps" to buildJsonObject{put("type","array");put("maxItems",0)}))
    fun validate(steps:List<CommandStep>){
        require(steps.size<=500)
        val prior=mutableMapOf<String,Map<String,String>>()
        for(step in steps){
            require(step.id.matches(Regex("[A-Za-z][A-Za-z0-9_-]{0,63}"))&&step.id !in prior&&step.command_version==1&&step.evidence==null)
            require(step.depends_on.distinct()==step.depends_on&&step.depends_on.all{it in prior})
            val cap=commands.single{it.name==step.command}
            validateSchema(step.input,cap.inputSchema,step.id,prior)
            for(ref in step.references())require(ref.ref in prior&&prior[ref.ref]?.containsKey(ref.output)==true)
            prior[step.id]=cap.outputs
        }
    }
    internal fun placeVersions(steps:List<CommandStep>,ctx:TravelContext):Set<String>{
        val requested=steps.mapNotNull{step->
            if(step.command=="node.save"||step.command=="booking.save")
                (step.input["place"].travelPlaceRef() as? TravelPlaceRef.Submitted)?.version else null
        }.toSet()
        if(requested.isEmpty())return requested
        val permitted=ctx.trip?.fields.orEmpty().mapTo(mutableSetOf()){it.version}
        require(versioned&&ctx.mode=="PLAN"&&requested.all{it.isNotBlank()&&it in permitted}){
            "地点版本未获本次授权，请重新选择 / この依頼で許可した場所の版を選び直してください"}
        return requested
    }
    companion object{
        internal fun forSubmission(ctx:TravelContext):TravelRegistry{
            val current=TravelRegistry(ctx.allowedActions)
            if(current.catalogDigest==ctx.catalogDigest)return current
            return TravelRegistry(ctx.allowedActions,false).also{require(it.catalogDigest==ctx.catalogDigest)}
        }
        val all get()=allTravel.map{it.name}
        val individual=setOf("trip.setEnabled","trip.reschedule","trip.settings","member.save","visit.set","checkItem.complete","version.save",
            "alternative.save","version.restore","alternative.apply","payment.link","payment.unlink","refund.allocate","companion.save","fund.link")
        fun allowed(goal:String,mode:String,new:Boolean):List<String>{
            if(mode!="PLAN")return emptyList()
            if(goal in individual){require(!new);return listOf(goal)}
            val set=when(goal){
                "ROUTE"->setOf("route.save","route.select","tripCost.save")
                "PLACE","LIBRARY"->setOf("place.save")
                "ORDER"->setOf("booking.attach","booking.save","ticket.save","place.save","tripCost.save","reminder.save","checkItem.save")
                else->all.toSet()-individual
            }
            return all.filter{if(it=="trip.create")new&&goal!="LIBRARY" else it in set&&(!new||it!="booking.attach")}
        }
    }
}
internal fun CommandStep.references()=input.values.filterIsInstance<JsonObject>().filter{"ref" in it}.map{commandJson.decodeFromJsonElement<CommandRef>(it)}
internal fun TravelEdits.selected(plan:CommandPlan):List<CommandStep>{
    val removed=excluded.toMutableSet()
    val steps=plan.steps.map{it.copy(input=inputs[it.id]?:it.input)}
    return steps.filter{step->
        if((step.depends_on+step.references().map{it.ref}).any{it in removed})removed+=step.id
        step.id !in removed
    }
}

internal fun travelArtifacts():Map<String,JsonElement>{
    val registry=TravelRegistry(TravelRegistry.all)
    val profile=TravelProfile(1,listOf(1),listOf(1),listOf(1),listOf("ANSWER","PLAN","PACKAGE"),
        listOf("SOURCE","TRIP","GENERATED"),200,100000000,24000000,96,1000000,"24h incomplete uploads",noCharge=true)
    val seal=TravelSeal("task","submission",6,listOf(TravelFileIdentity("f","ticket.png",9,"a".repeat(64))),"")
    val hash=digest(JsonObject(encoded(seal).jsonObject-"inputSetHash"))
    val plan=CommandPlan("yohaku.command-plan",1,"11111111-1111-4111-8111-111111111111","book",registry.catalogDigest,"b".repeat(64),
        steps=listOf("trip.create","node.save").mapIndexed{i,key->CommandStep("s$i",key,1,registry.commands.single{it.name==key}.example,depends_on=if(i==0)emptyList()else listOf("s0"))})
    val result=TravelAnswer("yohaku.travel-result",1,"PLAN","submission","task",6,hash,"book",null,null,
        plan.catalog_digest,plan.context_digest,plan.plan_id,"小樽",emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),plan)
    return mapOf(
        "examples/travel-capabilities.valid.json" to registry.export(),
        "examples/travel-profile.valid.json" to encoded(profile),
        "examples/travel-seal.valid.json" to encoded(seal.copy(inputSetHash=hash)),
        "examples/travel-result.valid.json" to encoded(result),
        "travel-plan.v1.schema.json" to registry.schema(),
        "travel-profile.v1.schema.json" to descriptorSchema(TravelProfile.serializer().descriptor),
        "travel-context.v1.schema.json" to descriptorSchema(TravelContext.serializer().descriptor),
        "travel-records.v1.schema.json" to descriptorSchema(TravelRecords.serializer().descriptor),
        "travel-source.v1.schema.json" to descriptorSchema(SourceDescriptor.serializer().descriptor),
        "travel-submit.v1.schema.json" to descriptorSchema(SealRequest.serializer().descriptor),
        "travel-seal.v1.schema.json" to descriptorSchema(TravelSeal.serializer().descriptor),
        "travel-result.v1.schema.json" to descriptorSchema(TravelAnswer.serializer().descriptor),
        "travel-part.v1.schema.json" to descriptorSchema(ResultPart.serializer().descriptor),
        "travel-changes.v1.schema.json" to descriptorSchema(TravelChanges.serializer().descriptor),
        "travel-failure.v1.schema.json" to descriptorSchema(TravelFailure.serializer().descriptor),
        "travel-draft.v1.schema.json" to descriptorSchema(TravelEdits.serializer().descriptor),
        "trip-manifest.v1.schema.json" to descriptorSchema(TripManifest.serializer().descriptor),
        "trip-header.v1.schema.json" to descriptorSchema(TripHeader.serializer().descriptor),
        "trip-version.v1.schema.json" to descriptorSchema(TripEdition.serializer().descriptor),
        "trip-plan.v1.schema.json" to descriptorSchema(Itinerary.serializer().descriptor),
        "trip-assets.v1.schema.json" to descriptorSchema(serializer<List<TripAsset>>().descriptor)
    ).mapValues{canonical(it.value)}
}

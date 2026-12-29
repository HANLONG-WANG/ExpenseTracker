package com.yohaku.expensetracker.data.cloud

import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.travel.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import java.io.File

const val TRAVEL_PROFILE="travel-v1"
@Serializable data class TravelProfile(val profileRevision:Int,val contextVersions:List<Int>,val planVersions:List<Int>,
    val tripFormats:List<Int>,val resultModes:List<String>,val supportedInputKinds:List<String>,val maxFiles:Int,
    val maxFileBytesExclusive:Long,val maxResultBytes:Long,val maxParts:Int,val maxPartBytes:Long,val retention:String,
    // Optional for compatibility with older profiles and saved submissions. Never used for negotiation.
    val noCharge:Boolean=false)
internal fun TravelProfile.requireSameCapabilities(authorized:TravelProfile?){
    require(authorized?.copy(noCharge=noCharge)==this){"工作台能力发生变化，请重新核对 / 機能が変更されました。再確認してください"}
}
internal fun JsonObject.travelProfile(mode:String,files:List<CloudTransferEntity>):TravelProfile{
    val entry=get("profiles")?.jsonObject?.get(TRAVEL_PROFILE)
    val message="工作台不支持本次旅行办理。资料保留在本机。 / この旅行の依頼には対応していません。資料は端末に残ります。"
    val p=cloudJson.decodeFromJsonElement<TravelProfile>(requireNotNull(entry){message})
    require(p.profileRevision==1&&1 in p.contextVersions&&1 in p.planVersions&&mode in p.resultModes&&
        (mode!="PACKAGE"||1 in p.tripFormats)&&p.retention.isNotBlank()&&p.maxResultBytes>0&&p.maxParts>0&&p.maxPartBytes>0){message}
    require(files.size<=minOf(200,p.maxFiles)&&files.all{it.size in 1 until minOf(CLOUD_FILE_LIMIT,p.maxFileBytesExclusive)}){"资料超过传输上限，请缩小范围 / 資料が上限を超えています"}
    return p
}
@Serializable data class SourceDescriptor(val sourceUid:String,val name:String,val mime:String,val bytes:Long,val sha256:String,
    val role:String,val page:Int?=null,val crop:List<Int> = emptyList(),val order:Int=0,val purpose:String="",val rights:String="USER_CONFIRMED",val containerUid:String?=null)
data class TravelSource(val file:File,val meta:SourceDescriptor)
@Serializable data class TravelTarget(val tripUuid:String,val activityId:String,val name:String,val startDate:String,val endDate:String,
    val zone:String,val planRev:Long,val days:List<String>,val nodes:List<TravelNode>,val from:String?=null,val to:String?=null,
    val fields:List<com.yohaku.expensetracker.domain.travel.ProjectedField> = emptyList(),val locks:List<String> = emptyList(),val selection:SelectedFacts?=null,val enabled:Boolean=true,val orders:List<TravelOrder> = emptyList())
@Serializable data class TravelOrder(val uid:String,val title:String,val date:String?,val locked:Boolean)
@Serializable data class FactRef(val uid:String,val title:String,val amount:Long?=null,val currency:String?=null,val revision:Long?=null)
@Serializable data class SelectedFacts(val members:List<String> = emptyList(),val portions:List<FactRef> = emptyList(),
    val checks:List<FactRef> = emptyList(),val editions:List<FactRef> = emptyList(),val refunds:List<FactRef> = emptyList(),
    val reserves:List<FactRef> = emptyList(),val payments:List<FactRef> = emptyList(),val guard:String="")
@Serializable data class TravelNode(val uid:String,val date:String,val title:String,val time:String?,val minutes:Int?,val locked:Boolean)
@Serializable data class TravelContext(val format:String="yohaku.travel-context",val version:Int=1,val book_id:String,
    val bookCurrency:String,val asOfDate:String,val zoneId:String,val language:String,val submissionId:String,val mode:String,
    val goal:String,val requestHash:String,val allowedActions:List<String>,val catalogDigest:String,val sources:List<SourceDescriptor>,
    val generated:Map<String,String>,val trip:TravelTarget?=null,val baseRootHash:String?=null,val contextDigest:String="")
@Serializable data class TravelRecord(val id:String,val date:String,val currency:String,val minor:Long,val revision:Long)
@Serializable data class TravelRecords(val format:String="yohaku.travel-records",val version:Int=1,val scope:String="selected_ids",val records:List<TravelRecord>)
@Serializable data class TravelFileIdentity(val fileId:String,val name:String,val bytes:Long,val sha256:String,val role:String="input")
@Serializable data class TravelSeal(val taskId:String,val submissionId:String,val inputRevision:Int,val files:List<TravelFileIdentity>,val inputSetHash:String)
@Serializable data class SealRequest(val submissionId:String,val previousSubmissionId:String?,val expectedInputRevision:Int,val expectedFiles:List<TravelFileIdentity>)
@Serializable data class TravelEvidence(val evidenceId:String,val sourceUid:String,val fileId:String,val sha256:String,val locator:String,
    val origin:String,val quote:String?=null,val uncertainties:List<String> = emptyList())
@Serializable data class TravelObject(val uid:String,val fieldPath:String,val reason:String,val evidenceIds:List<String>,val stepId:String?=null)
@Serializable data class ResultPart(val index:Int,val fileId:String,val offset:Long,val bytes:Long,val sha256:String)
@Serializable data class ResultArtifact(val artifactId:String,val role:String,val name:String,val bytes:Long,val sha256:String,val parts:List<ResultPart>)
@Serializable data class TravelAnswer(val format:String,val version:Int,val mode:String,val submissionId:String,val taskId:String,
    val inputRevision:Int,val inputSetHash:String,val book_id:String,val tripUuid:String?,val baseRootHash:String?,
    val catalog_digest:String,val context_digest:String,val plan_id:String,val summary:String,val questions:List<String>,
    val issues:List<String>,val evidence:List<TravelEvidence>,val objects:List<TravelObject>,val artifacts:List<ResultArtifact>,val plan:CommandPlan?=null)
@Serializable data class TravelChanges(val format:String="yohaku.travel-changes",val version:Int=1,val baseRootHash:String,val rootHash:String,
    val changed:List<String>,val summary:String,val objects:List<TravelObject> = emptyList(),
    val evidence:List<TravelEvidence> = emptyList(),val issues:List<String> = emptyList(),val questions:List<String> = emptyList(),val removed:List<String> = emptyList())
@Serializable data class TravelFailure(val code:String,val message:String,val retryable:Boolean)
@Serializable data class TravelAuthorization(val context:TravelContext,val baseline:TravelWork?,val sources:List<SourceDescriptor>,val profile:TravelProfile?=null,
    val packageScope:TripScope?=null,
    // Only previously authorized credit lines, never the private excerpts or consent state.
    val credits:Map<String,String> = emptyMap(),
    val libraryFields:List<com.yohaku.expensetracker.domain.travel.ProjectedField> = emptyList())
internal fun TravelUpload.creditText()=files.filter{it.meta.purpose==PLACE_CREDITS}
    .associate{it.meta.name to mentions.attributions()}
// Review data stays in local drafts. Consent belongs to one review session, never to the wire.
@Serializable data class TravelMention(val source:String,val name:String,val excerpt:String,val index:Int=0,
    val credits:List<String> = emptyList())

internal const val PLACE_SELECTION="PLACE_SELECTION"
internal val SourceDescriptor.placeOnly get()=purpose==PLACE_CREDITS||purpose==PLACE_SELECTION
internal fun TravelUpload.libraryFields():List<com.yohaku.expensetracker.domain.travel.ProjectedField>{
    val source=files.singleOrNull{it.meta.purpose==PLACE_SELECTION}?:return emptyList()
    require(context.trip==null&&context.goal=="LIBRARY"&&sha256(source.file)==source.meta.sha256)
    return commandJson.decodeFromString(source.file.readText())
}
internal const val PLACE_CREDITS="PLACE_ATTRIBUTION"
internal fun Collection<TravelMention>.attributions()=filter{it.credits.isNotEmpty()}.flatMap{m->
    m.credits.map{credit->m.name+" — "+credit}
}.distinct().joinToString("\n")
data class TravelUpload(val context:TravelContext,val title:String,val request:String,val baseline:TravelWork?,
    val files:List<TravelSource>,val supplement:String?=null,val mentions:List<TravelMention> = emptyList(),
    val priorSubmission:String?=null,val packageScope:TripScope?=null){
    val requiresGoogleConsent get()=mentions.any{it.credits.isNotEmpty()}
    fun requireConsent(approved:Set<TravelMention>,googleAccepted:Boolean=false){
        if(requiresGoogleConsent){
            require(googleAccepted){"请先确认 Google 地点的存储与分发风险 / Google の保存・配布に関するリスクを確認してください"}
            val credit=files.singleOrNull{it.meta.purpose==PLACE_CREDITS}
            require(credit?.meta?.sha256==com.yohaku.expensetracker.data.command.sha256(mentions.attributions())){
                "署名不符，请返回重新核对 / 帰属表示が一致しません。戻って確認してください"}
        }
        require(approved.containsAll(mentions)){"请逐项确认文字中的地点名称 / 文中の場所名を一件ずつ確認してください"}
    }
}

internal val TravelAuthorization.requiresGoogleReview get()=sources.any{it.purpose==PLACE_CREDITS} ||
    packageScope?.risk==true || libraryFields.any{it.origin=="GOOGLE_PLACES"} || context.trip?.fields.orEmpty().any{it.origin=="GOOGLE_PLACES"}
internal fun TravelSubmission.auth()=readCommandDocument<TravelAuthorization>(context)
internal fun TravelContext.digestValue()=digest(JsonObject(encoded(this).jsonObject-"contextDigest"))
internal fun TravelSeal.validate(request:SealRequest,task:String){
    require(taskId==task&&submissionId==request.submissionId&&inputRevision==request.expectedInputRevision&&files==request.expectedFiles)
    require(inputSetHash==digest(JsonObject(encoded(this).jsonObject-"inputSetHash"))){"封存摘要不一致 / 確定した入力のハッシュが一致しません"}
}
internal fun CloudTask.sealRequest(row:TravelSubmission,inputs:List<CloudTransferEntity>):SealRequest{
    val files=files.filter{it.role=="input"}.map{TravelFileIdentity(it.id,it.name,it.size,it.sha256)}.sortedBy{it.fileId}
    val authorized=inputs.map{TravelFileIdentity(requireNotNull(it.fileId),it.name,it.size,it.sha256)}.sortedBy{it.fileId}
    require(files==authorized&&files.distinctBy{it.fileId}==files){"实际文件与授权清单不一致 / 入力ファイルが許可した一覧と異なります"}
    return SealRequest(row.submissionId,row.previous,inputRevision,files)
}
internal fun TravelAnswer.validate(sub:TravelSubmission,remote:CloudTask){
    val auth=sub.auth()
    val c=auth.context
    require(sub.status=="SUBMITTED"&&format=="yohaku.travel-result"&&version==1&&mode==c.mode&&
        inputRevision==sub.revision&&remote.inputRevision==inputRevision&&inputSetHash==sub.inputHash&&submissionId==sub.submissionId&&
        taskId==remote.id&&book_id==c.book_id&&tripUuid==c.trip?.tripUuid&&baseRootHash==c.baseRootHash&&
        catalog_digest==c.catalogDigest&&context_digest==c.contextDigest&&c.digestValue()==context_digest&&
        java.util.UUID.fromString(plan_id).toString()==plan_id){"结果与封存输入不符 / 結果が確定した入力と一致しません"}
    val creditIds=auth.sources.filter{it.placeOnly}.map{it.sourceUid}.toSet()
    require(evidence.none{it.sourceUid in creditIds}&&plan?.steps.orEmpty().none{it.input["sourceUid"]?.jsonPrimitive?.contentOrNull in creditIds}){
        "地点资料不能作为订单凭证或行程证据 / 場所の参考情報は予約の証明や旅程の根拠に使えません"}
    require(evidence.distinctBy{it.evidenceId}==evidence&&evidence.all{e->
        auth.sources.any{s->s.sourceUid==e.sourceUid&&s.sha256==e.sha256&&remote.files.any{it.id==e.fileId&&it.name==s.name&&it.role=="input"&&it.sha256==s.sha256}}&&e.locator.isNotBlank()
    })
    require(objects.all{o->o.evidenceIds.all{id->evidence.any{it.evidenceId==id}}})
    val registry=TravelRegistry.forSubmission(c)
    if(mode=="PACKAGE"){
        require(plan==null&&artifacts.size==2&&artifacts.map{it.role}.toSet()==setOf("TRIP","CHANGES")&&artifacts.distinctBy{it.artifactId}==artifacts)
        val limits=requireNotNull(auth.profile)
        require(artifacts.sumOf{it.parts.size}<=minOf(limits.maxParts,256))
        for(a in artifacts){
            require(a.bytes in 1..minOf(limits.maxResultBytes,TripArchive.LIMIT)&&a.parts.isNotEmpty())
            var offset=0L
            for((i,p) in a.parts.withIndex()){
                require(p.index==i&&p.offset==offset&&p.bytes in 1..minOf(limits.maxPartBytes,99_999_999L)&&
                    remote.files.any{it.id==p.fileId&&it.role=="travel_part"&&p.sha256==it.sha256&&p.bytes==it.size})
                offset+=p.bytes
            }
            require(offset==a.bytes)
        }
    }else{
        require(artifacts.isEmpty()&&plan!=null&&plan.book_id==book_id&&plan.plan_id==plan_id&&plan.catalog_digest==catalog_digest&&
            plan.context_digest==context_digest&&plan.format=="yohaku.command-plan"&&plan.version==1)
        require((mode=="ANSWER")==plan.steps.isEmpty())
        registry.validate(plan.steps)
        registry.placeVersions(plan.steps,c)
        // References are not write grants, including when the returned uid happens to be a known local place.
        for(step in plan.steps){
            val uid=step.input["uid"]?.jsonPrimitive?.contentOrNull
            if(uid!=null&&step.command in setOf("node.save","node.move","node.unplace"))
                require(c.trip?.nodes?.any{it.uid==uid&&!it.locked}==true){"未授权修改该站点 / この予定の変更は許可されていません"}
            if(step.command=="booking.attach")
                require(c.trip?.orders?.any{it.uid==step.input["order"]?.jsonPrimitive?.contentOrNull}==true){
                    "未授权使用该订单 / この予約は対象外です"}
        }
        require(objects.all{o->o.stepId==null||plan.steps.any{it.id==o.stepId}})
    }
}

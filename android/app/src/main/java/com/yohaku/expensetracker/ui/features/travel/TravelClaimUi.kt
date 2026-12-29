package com.yohaku.expensetracker.ui.features.travel

import android.content.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.*

import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.command.*
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.serialization.json.*

// Keep transient input ("", "12.") separate from protocol integers.
internal fun claimMinor(text:String,code:String):Long? {
    if(!text.matches(Regex("[0-9]+([.][0-9]+)?")))return null
    return try{QuoteCurrency.valueOf(code).parse(text).minor}
        catch(_:ArithmeticException){null}
        catch(_:IllegalArgumentException){null}
}
private fun CommandStep.amountUnit(key:String,ctx:TravelContext):String?{
    val raw=input[key]
    val facts=ctx.trip?.selection
    return when{
        raw is JsonObject&&"minor" in raw->raw.getValue("currency").jsonPrimitive.content
        key=="baseMinor"||key=="budgetMinor"->ctx.bookCurrency
        command=="payment.link"&&key=="original"->facts?.payments?.find{it.uid==input["event"]?.jsonPrimitive?.content}?.currency
        command=="payment.link"&&key=="order"->facts?.portions?.find{it.uid==input["portion"]?.jsonPrimitive?.content}?.currency
        else->null
    }
}
private fun JsonElement.asPrice(code:String):TravelPrice?{
    val number=if(this is JsonObject)get("minor") else this
    return number?.jsonPrimitive?.longOrNull?.takeIf{it>=0}?.let{TravelPrice(it,code)}
}
private fun CommandStep.moneyKey(k:String,v:JsonElement)=k=="baseMinor"||k=="budgetMinor"||
    command=="payment.link"&&k in listOf("original","order")||v is JsonObject&&"minor" in v
@Composable private fun CommandStep.fieldLabel(k:String)=
    if(command=="payment.link"&&k=="order")word("订单金额","予約金額")else travelFieldName(k)

@Composable internal fun TravelClaimPage(vm:AppViewModel,initial:TravelResultRow,close:()->Unit){
    val cloud=vm.cloud?:return
    var row by remember(initial){mutableStateOf(initial)}
    val answer=remember(row){row.answer()}
    val plan=answer.plan
    val editable=row.state=="DRAFT"
    val busy by vm.busy.collectAsStateWithLifecycle()
    var rejecting by remember{mutableStateOf(false)}
    var edit by remember{mutableStateOf<CommandStep?>(null)}
    var preview by remember{mutableStateOf<ImportReview?>(null)}
    var history by remember{mutableStateOf(false)}
    val choices=row.selection()
    val targets=plan?.let{choices.selected(it)}.orEmpty()
    fun update(next:TravelEdits,again:Boolean=false){
        vm.execute{
            val updated=cloud.editTravel(row,next)
            row=updated
            preview=if(again)cloud.travelReview(updated)else null
        }
    }
    val review=preview
    if(review!=null){
        ConfirmImport(vm,review,{preview=null},{key,use->update(choices.copy(choices=choices.choices+(key to use)),true)}){
            vm.execute(close){cloud.confirmTravel(row,review)}
        }
        return
    }
    val auth by produceState<TravelAuthorization?>(null,row){value=vm.repository.db.exchangeDao().latest(row.localId)?.auth()}
    TravelPage(word("领取与核对","受け取りと確認"),close){
        TravelGroup{
            YText(answer.summary,18,bold=true)
            val trip=auth?.context?.trip
            val create=targets.firstOrNull{it.command=="trip.create"}?.input
            val name=trip?.name?:create?.get("name")?.jsonPrimitive?.contentOrNull
            if(name!=null){
                YText(name+"   ·   v"+row.version)
                val start=trip?.startDate?:create?.get("startDate")?.jsonPrimitive?.contentOrNull
                val end=trip?.endDate?:create?.get("endDate")?.jsonPrimitive?.contentOrNull
                YText(if(start==null||end==null)word("请补齐日期","日付を入力してください")else "$start — $end")
            }
            (answer.issues+answer.questions).forEach{YText(it)}
        }
        if(answer.mode=="PACKAGE"){
            val file=cloud.packageFile(row)
            if(file.exists())SaveProduct(vm,file,TripArchive.MIME,word("保存修改版","修正版を保存"))
            answer.artifacts.forEach{FactRow(it.name,"${it.parts.size} · ${it.bytes} B")}
        }
        answer.objects.forEach{obj->
            Fold(obj.reason.ifBlank{obj.uid}){
                YText(obj.fieldPath)
                answer.evidence.filter{it.evidenceId in obj.evidenceIds}.forEach{e->
                    YText(e.origin+" · "+e.locator)
                    e.quote?.let{YText(it)}
                    e.uncertainties.forEach{YText(it)}
                    val original by produceState<IncomingFile?>(null,row,e){
                        val f=vm.repository.db.cloudDao().transfers(row.localId).singleOrNull{it.fileId==e.fileId&&it.sha256==e.sha256}
                        if(f!=null&&File(f.path).exists())value=IncomingFile(f.name,f.mime,File(f.path),f.size,f.sha256)
                    }
                    original?.let{IncomingRow(it)}
                }
            }
        }
        plan?.steps?.forEachIndexed{i,step->
            val actual=step.copy(input=choices.inputs[step.id]?:step.input)
            val title=actual.input["title"]?.jsonPrimitive?.content?:actual.input["name"]?.jsonPrimitive?.content?:
                actual.input["summary"]?.jsonPrimitive?.content?:travelActionLabel(step.command)
            TravelGroup{
                if(editable){
                    YToggle("${i+1} · "+title,targets.any{it.id==step.id},{checked->
                        val remove=choices.excluded.toggle(step.id,!checked)
                        update(choices.copy(excluded=remove,choices=emptyMap()))
                    },enabled=!busy&&(targets.any{it.id==step.id}||step.id in choices.excluded))
                }else YText(title)
                for((k,v) in actual.input)if(v!=JsonNull&&v.toString() !in setOf("[]","{}","\"\"")){
                    if(k in setOf("uid","title","name","summary","sourceUid"))continue
                    val shown=when{
                        k=="place"&&v is JsonPrimitive->auth?.context?.trip?.fields.orEmpty().filter{it.version==v.content}
                            .sortedBy{when(it.path){"name"->0;"localName"->1;"address"->2;else->3}}
                            .take(2).joinToString(" · "){it.labelWithSource()}
                        actual.moneyKey(k,v)->auth?.context?.let{actual.amountUnit(k,it)}?.let{v.asPrice(it)?.display()}?:"—"
                        k=="shares"&&v is JsonArray->{
                            val code=auth?.context?.trip?.selection?.payments?.find{it.uid==actual.input["event"]?.jsonPrimitive?.content}?.currency
                            v.joinToString(" · "){share->code?.let{share.asPrice(it)?.display()}?:"—"}
                        }
                        v is JsonPrimitive&&v.booleanOrNull!=null->if(v.boolean)word("是","はい")else word("否","いいえ")
                        v is JsonPrimitive->auth?.context?.trip?.nodes?.find{it.uid==v.content}?.title?:auth?.context?.trip?.orders?.find{it.uid==v.content}?.title?:v.content
                        v is JsonObject&&"ref" in v->"№ "+(plan.steps.indexOfFirst{it.id==v["ref"]?.jsonPrimitive?.content}+1)
                        v is JsonObject&&"zone" in v->listOf("date","time","zone").mapNotNull{v[it]?.jsonPrimitive?.contentOrNull}.joinToString("  ")
                        else->displayTravelValue(v)
                    }
                    FactRow(actual.fieldLabel(k),shown)
                }
                if(editable)YLink(word("校正","修正"),{edit=actual},Modifier.testTag("travel-edit-"+step.id))
            }
        }
        if(editable){
            auth?.sources?.filter{it.role=="SOURCE"&&!it.placeOnly}?.forEach{m->
                if(plan?.steps?.any{it.input["sourceUid"]==JsonPrimitive(m.sourceUid)}==true)
                    YToggle(word("保留凭证","証明書を保存")+" · "+m.name,m.sourceUid in choices.keep,{update(choices.copy(keep=choices.keep.toggle(m.sourceUid,it)))})
            }
            if(answer.tripUuid!=null&&auth?.context?.goal !in TravelRegistry.individual)YToggle(word("另存备选方案","別プランとして保存"),choices.alternative,{update(choices.copy(alternative=it))})
            YButton(word("拒绝方案","案を拒否"),{rejecting=true},danger=true)
            YLink(word("暂存，稍后核对","保留して後で確認"),close)
            SheetDock{YButton(word("预览变更","変更を確認"),{vm.execute{preview=cloud.travelReview(row)}},Modifier.testTag("travel-review"),primary=true,
                enabled=!busy&&(answer.mode=="PACKAGE"||targets.isNotEmpty()))}
        }else if(row.batch!=null)YLink(travelText(R.string.travel_history),{history=true})
    }
    if(history)ExchangeHistory(vm,answer.book_id,null){history=false}
    if(rejecting)DangerSheet(word("拒绝方案","案を拒否"),word("将不能再应用这个版本，原行程不变。","この版を適用できなくなります。元の旅程は変わりません。"),{rejecting=false}){
        vm.execute(close){cloud.editTravel(row,null,true)}
    }
    edit?.let{step->
        val context=auth?.context?:return@let
        var input by remember(step){mutableStateOf(step.input)}
        val amounts=remember(step){mutableStateMapOf<String,String>()}
        TravelDraft(word("校正","修正"),step.input!=input||amounts.isNotEmpty(),busy,{edit=null}){
            var valid=true
            fun set(key:String,value:JsonElement){input=JsonObject(input+(key to value))}
            val keys=step.input.keys+when(step.command){
                "trip.create"->listOf("budgetMinor")
                "companion.save"->listOf("baseMinor")
                "node.save"->listOf("time","minutes")
                "booking.save"->listOf("address","reference","note")
                else->emptyList()
            }
            for(k in keys){
                val v=input[k]?:JsonNull
                if(k in setOf("uid","sourceUid","group")||v is JsonObject&&"ref" in v)continue
                when{
                    step.moneyKey(k,v)->{
                        val code=step.amountUnit(k,context)
                        if(code==null){
                            valid=false
                            YText(word("请重新核对金额来源","金額の参照元を再確認してください"))
                            continue
                        }
                        val text=amounts[k]?:v.asPrice(code).input()
                        val optional=k=="baseMinor"||k=="budgetMinor"
                        val number=claimMinor(text,code)
                        val allowed=number!=null||optional&&text.isEmpty()
                        if(!allowed)valid=false
                        YField(step.fieldLabel(k)+" · "+code,text,{next->
                            amounts[k]=next
                            val minor=claimMinor(next,code)
                            if(minor!=null)set(k,if(v is JsonObject)JsonObject(v+("minor" to JsonPrimitive(minor)))else JsonPrimitive(minor))
                            else if(next.isEmpty()&&optional)set(k,JsonNull)
                        },numeric=true,inputTag="travel-money-"+k)
                        if(!allowed){
                            val digits=QuoteCurrency.valueOf(code).digits
                            YText(word("请输入有效的非负金额，最多 $digits 位小数","0 以上、小数点以下 $digits 桁までの金額を入力してください"),color=LocalYohaku.current.warm)
                        }
                    }
                    k in setOf("date","startDate","endDate")->{
                        var owner by remember{mutableStateOf<YDateSelection?>(null)}
                        YDateFields(listOf(YDateField(k,travelFieldName(k),v.jsonPrimitive.contentOrNull.orEmpty())),owner,{owner=it},{_,d->set(k,JsonPrimitive(d))})
                    }
                    v is JsonObject&&"zone" in v->{
                        YText(travelFieldName(k))
                        for(key in listOf("date","time","zone"))YField(travelFieldName(key),v.getValue(key).jsonPrimitive.content,{
                            set(k,JsonObject(v+(key to JsonPrimitive(it))+("offset" to JsonNull)))
                        })
                    }
                    v is JsonPrimitive&&v.booleanOrNull!=null->YToggle(travelFieldName(k),v.boolean,{set(k,JsonPrimitive(it))})
                    v is JsonPrimitive&&k !in setOf("place","order","from","to","fare","start","end","due","depart","arrive","cancelBy")->{
                        val numeric=k in setOf("minutes","dayNumber","people","quantity","count","page","wait")
                        YField(travelFieldName(k),v.contentOrNull.orEmpty(),{
                            set(k,if(numeric)it.toLongOrNull()?.let(::JsonPrimitive)?:JsonNull else JsonPrimitive(it))
                        },numeric=numeric)
                    }
                }
            }
            YButton(word("保存校正","修正を保存"),{update(choices.copy(inputs=choices.inputs+(step.id to input),choices=emptyMap()));edit=null},Modifier.testTag("travel-edit-save"),primary=true,enabled=valid&&!busy)
        }
    }
}
private fun displayTravelValue(v:JsonElement):String=when(v){
    JsonNull->""
    is JsonPrimitive->v.content
    is JsonObject->v.filterKeys{it !in setOf("uid","id","sourceUid")}.values.map(::displayTravelValue).filter{it.isNotBlank()}.joinToString(" · ")
    else->v.jsonArray.joinToString(" → "){displayTravelValue(it)}
}
@Composable internal fun travelFieldName(key:String)=when(key){
    "date"->word("日期","日付");"time"->word("时刻","時刻");"zone"->word("时区","時間帯")
    "dayNumber"->word("第几天","何日目");"minutes"->word("分钟","分");"title","name"->word("名称","名前");"startDate"->word("开始日期","開始日")
    "endDate"->word("结束日期","終了日");"address"->word("地址","住所");"reference"->word("预约号","予約番号")
    "people"->word("人数","人数");"note"->word("备注","メモ");"budgetMinor"->word("预算","予算")
    "depart","start"->word("开始","開始");"arrive","end"->word("结束","終了");"fare"->word("票价","運賃")
    "wait"->word("等待","待ち時間");"mode"->word("方式","手段");"transfers"->word("换乘","乗り換え")
    "summary"->word("路线摘要","経路の概要");"fixed"->word("固定时刻","時刻を固定");"locked"->word("锁定","固定");"buffer"->word("缓冲","余裕時間")
    "group"->word("分组","グループ");"category"->word("分类","カテゴリ");"place"->word("地点","場所")
    "count","quantity"->word("数量","数量");"packed"->word("已收拾","準備済み");"packing"->word("行李","持ち物")
    "due","deadline"->word("期限","期限");"cancelBy"->word("取消期限","キャンセル期限");"type","kind"->word("类型","種類")
    "guests"->word("匿名同行人","匿名の同行者");"amount"->word("金额","金額");"route"->word("路线","経路")
    "from"->word("出发","出発");"to"->word("到达","到着");"dates"->word("日期","日付")
    "basis"->word("费用口径","集計方法");"cities"->word("城市","都市")
    "shift"->word("按天序平移","日数で移動");"perPerson"->word("按人","一人あたり");"room"->word("房型","部屋")
    "enabled"->word("开启","オン");"target"->word("对象","対象");"order"->word("订单","予約")
    "segments"->word("区间","区間");"fareKind"->word("票价类型","運賃種別");"page"->word("页码","ページ")
    "startTime"->word("出发时刻","出発時刻");"walkLimit"->word("步行上限","徒歩上限")
    "first","second"->word("日期","日付");"before"->word("排在此项前","この予定の前")
    "original"->word("原币金额","元通貨の金額");"baseMinor"->word("本币金额","基準通貨の金額")
    "payer"->word("付款人","支払者");"event"->word("流水","明細");"reserve"->word("预留","確保額")
    "refund"->word("退款","返金");"shares"->word("分摊","負担");"portion"->word("份额","負担額");"arrival"->word("到达","到着")
    else->key
}

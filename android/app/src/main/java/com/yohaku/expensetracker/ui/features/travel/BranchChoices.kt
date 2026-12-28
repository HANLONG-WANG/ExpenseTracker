package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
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
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable internal fun lockLabel(value:Boolean)=if(value)word("锁定","固定") else word("可调整","変更可")
@Composable internal fun PlanUi.placeLabel(id:String?,revision:String?=null):String {
    if(id==null)return word("未指定","未指定")
    if(id.isEmpty())return word("不使用","使用しない")
    val current=place(id)
    val item=if(revision==null || revision==current?.place?.currentRevisionId)current?.fields else {
        val saved by produceState<PlaceFields?>(null,id,revision){
            value=vm.travel.places.revisions(t.bookId,id).first().find{it.id==revision}?.fields
        }
        saved
    }
    return item?.let{listOfNotNull(it.name,it.address.opt()).joinToString(" · ")}?:word("地点待核","場所を要確認")
}

@Composable internal fun PlanUi.ConflictChoice(change:BranchConflict,f:Fields,local:Itinerary,incoming:Itinerary){
    val label=when(change.field){
        "title"->word("名称","名前");"note"->word("备注","メモ");"start","time"->word("时间","時刻")
        "minutes"->word("停留","滞在");"move"->word("移动","移動");"price"->word("费用","費用")
        "sequence"->word("顺序","順序");"zone"->word("地区和时区","地域と時間帯");"origin"->word("出发地","出発地")
        "destination"->word("目的地","目的地");"walk"->word("步行上限","徒歩上限")
        "skip"->word("跳过","スキップ");"lock"->word("锁定","固定");"buffer"->word("缓冲","余裕")
        "before"->word("位置","位置");"place"->word("地点","場所");"kind"->word("类型","種類")
        else->word("安排","予定")
    }
    @Composable fun describe(value:Any?,plan:Itinerary):String {
        val n=plan.nodes.find{it.id==change.id.substringAfter(':').substringBeforeLast('/')}
        val minutes=word(" 分钟"," 分")
        fun join(vararg parts:String?)=parts.filterNotNull().filter{it.isNotBlank()}.joinToString(" · ")
        return when {
            change.field in setOf("origin","destination")->placeLabel(value as? String)
            change.field=="place" && n!=null->join(placeLabel(n.place,n.revision),n.opens,n.closed,n.lastEntry,
                cities.find{it.id==n.area}?.displayName())
            change.field=="time" && n!=null->join(n.date,n.time,n.end?.time,n.zone,when(n.mode){
                "FIXED"->travelText(R.string.travel_fixed);"FLEX"->travelText(R.string.travel_flex)
                else->travelText(R.string.travel_only_order)})
            value==null->if(change.field in setOf("stop","move","price"))word("移出","削除") else word("未指定","未指定")
            value is Stop->join(value.title,value.date,value.time,value.minutes?.let{"$it$minutes"},value.note,
                value.place?.let{placeLabel(it,value.revision)},if(value.skipped)word("跳过","スキップ") else null,
                if(value.locked)lockLabel(true) else null)
            value is Move->join(moveLabel(value),value.departure?.toString(),value.arrival?.toString(),value.summary,
                plan.costs.find{it.target==value.id}?.amount?.display(),value.wait.takeIf{it>0}?.let{word("等候","待ち")+it+minutes},
                value.buffer.takeIf{it>0}?.let{word("缓冲","余裕")+it+minutes})
            value is Cost->join(value.title,value.amount?.display()?:word("待核价","金額未確認"),value.categoryName,
                value.quote.rate?.let{"× "+it.rate+" "+it.base},value.quote.portions.mapNotNull{part->
                    part.payer?.let{join(member(it),part.minor?.let{n->value.amount?.copy(minor=n)?.display()})}
                }.joinToString())
            value is Pair<*,*>->join(cities.find{it.id==value.first}?.displayName(),value.second as? String)
            value is Boolean->when(change.field){
                "skip"->if(value)word("跳过","スキップ") else word("保留","残す")
                "before"->if(value)word("移动前","移動前") else word("移动后","移動後")
                else->lockLabel(value)
            }
            value is Int->"$value$minutes"
            value is String && change.field=="kind"->kindName(value)
            value is String->value.ifBlank{word("留空","空欄")}
            else->word("未指定","未指定")
        }
    }
    YText(change.title+" · "+label,16)
    YRadioRow(word("本机 ","端末 ")+describe(change.local,local),f[change.id]=="local",{f[change.id]="local"},
        Modifier.testTag("local-"+change.field))
    YRadioRow(word("方案 ","プラン ")+describe(change.incoming,incoming),f[change.id]=="branch",{f[change.id]="branch"},
        Modifier.testTag("incoming-"+change.field))
}

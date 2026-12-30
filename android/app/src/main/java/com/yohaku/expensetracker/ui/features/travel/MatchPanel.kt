package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.BuildConfig
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.MediaSource
import java.io.File
import com.yohaku.expensetracker.domain.travel.newKey
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*

/** Test harness supplies a Transport-backed synthetic service. Production has no override. */
internal val LocalPlaceSearch=staticCompositionLocalOf<TravelServices?>{null}

@Composable internal fun MatchEntry(vm:AppViewModel,s:BookSnapshot,item:PlaceItem,trip:Trip?,binding:Listing?){
    val b=item.place.bookId
    val r=vm.travel
    var find by remember(item){mutableStateOf(false)}
    var combine by remember(item){mutableStateOf(false)}
    var review by remember(item){mutableStateOf<PlaceMatch?>(null)}
    var loaded by remember(item){mutableStateOf<List<LoadedImage>>(emptyList())}
    val online=LocalPlaceSearch.current!=null || BuildConfig.TRAVEL_PLACES.isNotBlank()
    YButton(if(binding==null)word("查找并关联","検索して連携")else word("重新关联","再関連付け"),
        {find=true},Modifier.testTag("place-match-search"),enabled=online)
    if(!online && binding==null)YText(placesUnavailable(),13)
    YLink(word("合并已有地点","保存した場所を統合"),{combine=true},Modifier.testTag("place-match-local"))
    if(find)SearchPage(vm,s,trip,null,{find=false},relink={result,images->
        find=false
        loaded=images
        vm.execute{review=r.previewMatch(item,result)}
    })
    if(combine)MatchPicker(vm,b,item.place.id,{combine=false}){other->
        combine=false
        loaded=emptyList()
        vm.execute{review=r.previewMatch(item,localOther=other.place.id)}
    }
    review?.let{MatchPanel(vm,s,trip,it,loaded,{review=null},{review=null})}
}

@Composable internal fun MatchPicker(vm:AppViewModel,b:String,exclude:String?,close:()->Unit,pick:(PlaceItem)->Unit){
    val items by remember(b){vm.travel.places.currentLibrary(b)}.collectAsStateWithLifecycle(emptyList())
    var q by remember{mutableStateOf("")}
    YSheet(word("选择保留的地点","残す場所を選択").takeIf{exclude==null}?:word("选择要合并的地点","統合する場所を選択"),close){
        YSearch(word("名称或地址","名前・住所"),q,{q=it})
        for(v in items.filter{it.place.id!=exclude && it.place.state!="ARCHIVED" &&
            (it.fields.name.contains(q,true) || it.fields.address.contains(q,true))})
            YListRow(v.fields.name,Modifier.testTag("match-pick-"+v.place.id),note=v.fields.address,onClick={pick(v)})
    }
}

@Composable private fun Preference.display(part:PrivatePart)=when(part){
    PrivatePart.NOTE->note
    PrivatePart.RESERVATION->reservation
    PrivatePart.PRIORITY->placePriority(priority)
    PrivatePart.MINUTES->minutes.toString()
    PrivatePart.ESTIMATE->listOfNotNull(estimate?.display(),
        if(priceUnit=="PERSON")word("每人","1人あたり")else word("合计","合計"),
        partySize?.let{word("$it 人","$it 人")}).joinToString(" · ")
}

@Composable private fun MatchSummary(vm:AppViewModel,side:MatchSide,cities:List<City>,keep:Boolean){
    val (place,fields)=side.item
    val theme=LocalYohaku.current
    val versions by remember(place.bookId,place.id){
        vm.travel.places.familyVersions(place.bookId,place.id)
    }.collectAsStateWithLifecycle(emptyList())
    TravelGroup {
        val role=if(keep)word("保留","残す場所")else word("并入","統合元")
        YText(role+" · "+fields.name,theme.type.section,bold=true,color=if(keep)theme.accent else theme.warm)
        val city=cities.find{it.id==place.cityId}?.displayName()
        val area=listOfNotNull(city,fields.address.ifBlank{null}).joinToString(" · ")
        if(area.isNotBlank())YText(area)
        val version=versions.firstOrNull{it.id==place.currentRevisionId}
        val updated=java.time.Instant.ofEpochMilli(place.updatedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val facts=listOfNotNull(version?.let{"v"+it.seq},updated.toString(),place.preference.note.ifBlank{null})
        YText(facts.joinToString(" · "),theme.type.label,color=theme.muted)
        YText(listOf(word("到访","訪問")+" "+side.visits,word("收藏","保存")+" "+side.favorites.size,
            word("商户","お店")+" "+side.links.size,word("原件","原本")+" "+side.assets).joinToString(" · "),theme.type.label)
    }
}

@Composable internal fun MatchPanel(vm:AppViewModel,s:BookSnapshot,trip:Trip?,review:PlaceMatch,
    images:List<LoadedImage>,close:()->Unit,done:()->Unit){
    val own=review.original.item
    val other=review.duplicate
    val answer=review.details
    val heading=if(other==null)word("确认同一地点","同じ場所か確認")else word("合并地点","場所を統合")
    val ctx=LocalContext.current
    val cities by remember(own.place.bookId){vm.travel.dao.cities(own.place.bookId)}.collectAsStateWithLifecycle(emptyList())
    var choice by remember(review){mutableStateOf(MatchDecision(answer?.id?:own.place.id))}
    var busy by remember(review){mutableStateOf(false)}
    val cityIds=listOfNotNull(own.place.cityId,other?.item?.place?.cityId).distinct()
    val conflicts=review.preferences.flatMap{(a,pair)->pair.first.conflictsWith(pair.second).map{PrivateChoice(a,it)}}
    val canApply=conflicts.all{it in choice.takeOther} && (review.branches.size<2 || choice.branch!=null) &&
        (cityIds.size<2 || choice.city!=null)
    YSheet(heading,close){
        if(other==null){
            YText(own.fields.name,18,bold=true)
            if(own.fields.address.isNotBlank())YText(own.fields.address)
        }else MatchSummary(vm,review.original,cities,true)
        if(review.former.isNotEmpty())YText(word("此条目曾有其他关联","以前の連携履歴があります"))
        if(other!=null){
            MatchSummary(vm,other,cities,false)
            if(answer==null && other.binding!=null)YText(word("解除并入地点的 Google 关联","統合元の Google 連携を解除します"))
            YText(word("合并会转移收藏、分组和商户关联，旧版本与到访保留。无法自动撤销。",
                "お気に入り・グループ・店舗との連携を移します。旧版と訪問履歴は残ります。元に戻せません。"))
        }
        if(answer!=null){
            if(review.original.binding?.externalId?.let{it!=answer.id}==true)
                YText(word("确认后将替换原 Google 关联","確認すると現在の Google 連携を置き換えます"))
            if(other?.binding?.delisted!=null || other?.binding?.moved!=null)
                YText(word("原条目已下架或迁址，请核实分店","旧掲載は終了または移転しています。支店をご確認ください"))
            ExtraDetails(answer.extra)
            val labels=mapOf("name" to word("名称","名前"),"address" to word("地址","住所"),"category" to word("类别","種類"),
                "coordinates" to word("坐标","座標"),"hours" to word("营业时间","営業時間"),"phone" to word("电话","電話"),
                "website" to word("官网","公式サイト"),"mapUri" to word("地图链接","地図リンク"))
            for((key,value) in answer.fields.values()){
                val old=own.fields.values()[key]
                fun pretty(raw:String)=if(key=="coordinates")raw.split(",").joinToString(", "){(it.toDouble()/1e7).toString()}else raw
                val label=labels[key].orEmpty()+" · "
                if(old!=null && old!=value)YToggle(label+pretty(old)+" → "+pretty(value),key in choice.replace,{
                    choice=choice.copy(replace=if(it)choice.replace+key else choice.replace-key)
                })else YText(label+pretty(value))
            }
            YText(word("长期保存 Google 地点资料可能与服务条款冲突","Google の場所情報の長期保存は利用規約に抵触する可能性があります"),13)
        }
        for(key in conflicts){
            val (a,b)=review.preferences.getValue(key.activity)
            val scope=if(key.activity.isEmpty())word("个人","個人")else s.activities.find{it.id==key.activity}?.name.orEmpty()
            val label=when(key.field){
                PrivatePart.NOTE->word("备注","メモ")
                PrivatePart.PRIORITY->word("想去程度","行きたい度")
                PrivatePart.MINUTES->word("停留分钟","滞在分数")
                PrivatePart.ESTIMATE->word("预计开销","見積もり")
                PrivatePart.RESERVATION->word("预约要求","予約条件")
            }
            YText(scope+" · "+label,16,bold=true)
            for((take,pref) in listOf(false to a,true to b))YRadioRow(pref.display(key.field),choice.takeOther[key]==take,{
                choice=choice.copy(takeOther=choice.takeOther+(key to take))
            },Modifier.testTag("match-"+key.activity.ifBlank{"personal"}+"-"+key.field+"-"+take))
        }
        if(cityIds.size>1){
            YText(word("保留城市","残す都市"))
            for(c in cities.filter{it.id in cityIds})YRadioRow(c.displayName(),choice.city==c.id,{choice=choice.copy(city=c.id)})
        }
        if(review.branches.size>1){
            YText(word("选择保留的分店，其余关联会解除。","残す支店を選択してください。ほかの支店との連携は解除されます。"))
            for(v in review.original.branches+other?.branches.orEmpty()){
                val merchant=s.merchants.find{it.id==v.merchantId}?.name.orEmpty()
                YRadioRow(merchant+" · "+v.name,choice.branch==v.id,{choice=choice.copy(branch=v.id)})
            }
        }
        if(review.future.isNotEmpty()){
            YText(word("选中才更新位置并重核接驳，原预订保留。","選択した予定の位置と移動を再確認します。元の予約は維持されます。"))
            for(row in review.future){
                val label=listOfNotNull(s.activities.find{it.id==row.trip.activityId}?.name,row.stop.date,row.stop.title).joinToString(" · ")
                if(row.protected)YText(label+" · "+word("保留","維持"))
                else YToggle(label,row in choice.move,{choice=choice.copy(move=if(it)choice.move+row else choice.move-row)})
            }
        }
        if(other!=null && answer!=null && other.binding?.delisted==null && other.binding?.moved==null){
            YButton(word("改用已有地点，保留两处","既存の場所を使い両方残す"),{
                busy=true
                vm.execute({
                    vm.notifyDone(own.place.bookId,"已复用 "+other.item.fields.name,other.item.fields.name+" を使用しました")
                    done()
                },{busy=false}){vm.travel.useMatchedOwner(review,trip)}
            },enabled=!busy)
        }
        YButton(if(other==null)word("确认关联","連携する")else word("确认合并","統合する"),{
            busy=true
            val selected=choice.copy(mergeId=other?.item?.place?.id)
            vm.execute(done,{busy=false}){
                stageSearchPhotos(ctx,images){vm.travel.commitMatch(review,selected,it)}
            }
        },Modifier.testTag("place-match-confirm"),primary=true,enabled=canApply && !busy,danger=other!=null)
    }
}

internal suspend fun stageSearchPhotos(ctx:android.content.Context,images:List<LoadedImage>,
    save:suspend (List<Pair<Incoming,String>>)->Unit){
    val dir=File(ctx.cacheDir,"travel-images")
    val staged=mutableListOf<Pair<Incoming,String>>()
    try{
        for(photo in images){
            val source=MediaSource("Google Maps.jpg","image/jpeg"){photo.bytes.inputStream()}
            staged+=stageIncoming(dir,newKey(),listOf(source)) to photo.ref.credit
        }
        save(staged)
    }finally{staged.forEach{File(dir,it.first.id).deleteRecursively()}}
}

@Composable internal fun FormerPanel(vm:AppViewModel,s:BookSnapshot,trip:Trip?,review:FormerReview,preview:Boolean,
    close:()->Unit,confirm:()->Unit){
    var inspecting by remember(review){mutableStateOf<PlaceItem?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    YSheet(word("核对原关联","以前の連携を確認"),close){
        val fields=review.result.fields
        YText(fields.name,18,bold=true)
        if(fields.address.isNotBlank())YText(fields.address)
        YText("Google Maps",13)
        YText(word("曾关联的地点","以前の連携先"),16,bold=true)
        for(item in review.originals)YListRow(item.fields.name,Modifier.testTag("former-view-"+item.place.id),
            note=item.fields.address,onClick={inspecting=item})
        if(review.canSeparate){
            YText(word("另存不会更改原地点、收藏或安排。","別の場所として保存しても、元の場所・お気に入り・予定は変わりません。"))
            YButton(if(preview)word("作为新地点试排","新しい場所として仮配置")else word("作为新地点收藏","新しい場所として保存"),confirm,Modifier.testTag("former-confirm"),
                primary=true,enabled=!busy)
        }else YText(word("条目已下架、停业或迁址，请先核实。","掲載終了・閉業・移転の情報を先に確認してください。"))
    }
    inspecting?.let{item->
        val a=trip?.activityId
        val favorites by remember(s.book.id,a){vm.travel.places.favorites(s.book.id,a.orEmpty())}.collectAsStateWithLifecycle(emptyList())
        val tags by remember(s.book.id,a){vm.travel.places.tags(s.book.id,a.orEmpty())}.collectAsStateWithLifecycle(emptyList())
        PlaceDetail(s,vm,trip,item,favorites.find{it.placeId==item.place.id},tags.filter{it.placeId==item.place.id},
            modal=true,close={inspecting=null})
    }
}

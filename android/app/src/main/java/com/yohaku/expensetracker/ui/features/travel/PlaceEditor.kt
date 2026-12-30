package com.yohaku.expensetracker.ui.features.travel

import com.yohaku.expensetracker.R
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.*

internal fun coord(n:Int?)=n?.let{java.math.BigDecimal.valueOf(it.toLong(),7).stripTrailingZeros().toPlainString()}.orEmpty()

internal fun PlanUi.suggestedCity()=if(day.city==null)cities.singleOrNull() else cities.find{it.id==day.city}

@Composable internal fun PlaceEditor(s:BookSnapshot,vm:AppViewModel,trip:Trip?,item:PlaceItem?,favorite:Favorite?,
    labels:List<PlaceTag>,merchant:MerchantEntity?,branch:MerchantLocationEntity?,close:()->Unit,saved:(String)->Unit) {
    val b=s.book.id
    val old=remember{item?.place}
    val previous=remember{favorite}
    val original=remember{item?.fields?:merchant?.let{branch?.asPlace(it.name)?:PlaceFields(it.name)}?:PlaceFields("")}
    val pref=remember{favorite?.preference?:old?.preference?:Preference()}
    val initial=remember{Tags.from(labels,old?.id.orEmpty())}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val cities by remember(b){vm.travel.dao.cities(b)}.collectAsStateWithLifecycle(emptyList())
    var v by rememberSaveable(stateSaver=Saver<PlaceFields,String>(save={Json.encodeToString(it)},restore={Json.decodeFromString(it)})){mutableStateOf(original)}
    var lat by rememberSaveable{mutableStateOf(coord(v.latE7))}
    var lon by rememberSaveable{mutableStateOf(coord(v.lngE7))}
    var cityJson by rememberSaveable{mutableStateOf<String?>(null)}
    val plan=LocalPlan.current?.takeIf{it.t.tripUuid==trip?.tripUuid}
    val suggested by produceState<City?>(null,trip,old,plan?.day?.city) {
        value=if(old!=null || trip==null)null else if(plan!=null)plan.suggestedCity()
            else vm.travel.details(b,trip.activityId)?.cities?.singleOrNull()
    }
    val city=cityJson?.let{Json.decodeFromString<City>(it)}?:cities.find{it.id==old?.cityId}?:suggested
    var cityPicker by rememberSaveable{mutableStateOf(false)}
    var supplement by rememberSaveable{mutableStateOf(false)}
    var liked by rememberSaveable{mutableStateOf(pref.liked)}
    var priority by rememberSaveable{mutableIntStateOf(pref.priority)}
    var minutes by rememberSaveable{mutableStateOf(pref.minutes?.toString().orEmpty())}
    var amount by rememberSaveable{mutableStateOf(pref.estimate?.decimal?.toPlainString().orEmpty())}
    var currency by rememberSaveable{mutableStateOf(pref.estimate?.currency?:s.book.currency)}
    var unit by rememberSaveable{mutableStateOf(pref.priceUnit)}
    var party by rememberSaveable{mutableStateOf(pref.partySize?.toString().orEmpty())}
    var reservation by rememberSaveable{mutableStateOf(pref.reservation)}
    var note by rememberSaveable{mutableStateOf(pref.note)}
    var tags by rememberSaveable{mutableStateOf(initial.tags.joinToString(", "))}
    var groups by rememberSaveable{mutableStateOf(initial.groups.joinToString(", "))}
    var extra by rememberSaveable{mutableStateOf(false)}
    var submitted by rememberSaveable{mutableStateOf(false)}
    val fields=listOf(v.toString(),lat,lon,cityJson,liked.toString(),priority.toString(),minutes,amount,currency,unit,party,reservation,note,tags,groups)
    val atOpen=rememberSaveable{ArrayList(fields)}
    val title=if(previous!=null)word("本次偏好","今回の設定")else if(old==null)travelText(R.string.travel_place)else word("编辑地点","場所を編集")
    val changed=atOpen!=fields
    GuardUnsavedChanges(changed)
    ActivityDraftSheet(title,changed,busy,close) {
        if(previous==null) {
            YField(word("地点名","場所の名前"),v.name,{v=v.copy(name=it)},inputTag="place-name")
            if(submitted && v.name.isBlank())ActivityFieldError(word("请填地点名","場所の名前を入力してください"))
            YListRow(word("城市","都市"),Modifier.testTag("place-city"),value=city?.displayName()?:word("选择城市","都市を選択"),note=city?.subtitle().orEmpty(),onClick={cityPicker=true})
            if(cityPicker)CityPicker(vm,b,trip?.defaultZone?:ZoneId.systemDefault().id,emptyList(),{cityPicker=false}){c->
                cityJson=Json.encodeToString(c);cityPicker=false
            }
            YField(word("地址","住所"),v.address,{v=v.copy(address=it)})
            CoordinatesForm(lat,lon,{lat=it},{lon=it})
            YDisclosure(word("营业时间与联系信息","営業時間・連絡先"),extra,{extra=!extra}) {
                YField(word("当地名称","現地名"),v.localName,{v=v.copy(localName=it)})
                YField(word("类别","種類"),v.category,{v=v.copy(category=it)})
                YField(word("营业时间","営業時間"),v.hours,{v=v.copy(hours=it)},multiline=true)
                YField(word("休息日","休業日"),v.closed,{v=v.copy(closed=it)})
                YField(word("电话","電話"),v.phone,{v=v.copy(phone=it)})
                YField(word("官网","公式サイト"),v.website,{v=v.copy(website=it)})
                YField(word("地图链接","地図リンク"),v.mapUri,{v=v.copy(mapUri=it)})
                YField(word("攻略链接","ガイドリンク"),v.guide,{v=v.copy(guide=it)})
            }
        }
        YToggle(word("喜欢","お気に入り"),liked,{liked=it})
        TravelChoice(word("想去程度","行きたい度"),priority.toString(),(0..3).map{it.toString() to placePriority(it)}){priority=it.toInt()}
        YField(word("标签","タグ"),tags,{tags=it},placeholder=word("逗号分隔","カンマ区切り"),inputTag="place-tags")
        YField(word("分组","グループ"),groups,{groups=it},placeholder=word("逗号分隔","カンマ区切り"))
        YDisclosure(word("停留、估价和预约","滞在・見積もり・予約"),supplement,{supplement=!supplement},summary=pref.estimate?.display().orEmpty(),toggleTag="place-estimate") {
            YField(word("停留分钟","滞在時間（分）"),minutes,{minutes=it},numeric=true)
            TravelChoice(word("原币","通貨"),currency,QuoteCurrency.entries.map{it.name to it.name}){currency=it}
            YField(word("估价","見積額")+" · "+currency,amount,{amount=it},numeric=true,inputTag="place-amount")
            YTabs(listOf("TOTAL" to word("总额","合計"),"PERSON" to word("人均","1人分")),unit,"price-unit"){unit=it}
            if(unit=="PERSON")YField(word("人数","人数"),party,{party=it},numeric=true)
            YField(word("预约要求","予約条件"),reservation,{reservation=it})
        }
        YField(if(previous==null)word("个人备注","個人メモ")else word("旅行备注","今回の旅のメモ"),note,{note=it},multiline=true)
        SheetDock {
            YButton(word("保存","保存"),{
                submitted=true
                var result=""
                vm.execute({saved(result)}) {
                    val point=coordinates(lat,lon)
                    val quote=if(amount.isBlank())null else QuoteCurrency.valueOf(currency).parse(amount)
                    fun number(text:String)=if(text.isBlank())null else requireNotNull(text.toIntOrNull()){"请填整数 / 整数を入力してください"}
                    val preference=Preference(liked,priority,number(minutes),quote,unit,if(unit=="PERSON")number(party)else null,reservation,note)
                    val names=Tags(tags.split(',', '、','，'),groups.split(',', '、','，'))
                    result=if(previous==null)vm.travel.savePlace(b,old,v.copy(name=v.name.trim(),latE7=point.first,lngE7=point.second),
                        preference,names,city,merchant,branch,trip?.activityId).id
                    else {vm.travel.editFavorite(previous,preference,names);previous.placeId}
                }
            },Modifier.testTag("place-save"),primary=true,enabled=!busy&&v.name.isNotBlank())
        }
    }
}

@Composable internal fun VisitEditor(vm:AppViewModel,p:Place,t:Trip?,versions:List<PlaceRevision>,close:()->Unit,
    initialRevision:String=p.currentRevisionId,saved:()->Unit=close) {
    val day=LocalTravelDay.current?.takeIf{t!=null && it.isNotBlank()}
    val cities by remember(p.bookId){vm.travel.dao.cities(p.bookId)}.collectAsStateWithLifecycle(emptyList())
    val state by vm.state.collectAsStateWithLifecycle()
    val snapshot=(state as? AppState.Ready)?.snapshot?.takeIf{it.book.id==p.bookId}
    val trips by remember(p.bookId){vm.travel.dao.observeTrips(p.bookId)}.collectAsStateWithLifecycle(emptyList())
    val options=trips.filter{it.enabled}.mapNotNull{trip->
        snapshot?.availableActivities?.find{it.id==trip.activityId}?.let{a->trip to (a.name+" · "+a.startDate)}
    }.sortedByDescending{it.first.reviewedStart}
    var activity by rememberSaveable{mutableStateOf(t?.activityId.orEmpty())}
    val owner=if(t!=null)t else options.find{it.first.activityId==activity}?.first
    val zone=owner?.defaultZone?:ZoneId.systemDefault().id
    var selected by rememberSaveable{mutableStateOf<String?>(null)}
    val city=selected?.let{Json.decodeFromString<City>(it)}?:cities.find{it.id==p.cityId}
    var choosing by rememberSaveable{mutableStateOf(false)}
    val today=LocalDate.now(vm.repository.clock.withZone(ZoneId.of(city?.zoneId?:zone))).toString()
    var chosen by rememberSaveable{mutableStateOf<String?>(null)}
    val date=chosen?:day?:t?.let{today.coerceIn(it.reviewedStart,it.reviewedEnd)}?:today
    val outside=owner!=null && date !in owner.reviewedStart..owner.reviewedEnd
    var confirmed by rememberSaveable(date,city?.id,activity,owner?.reviewedStart,owner?.reviewedEnd){mutableStateOf(false)}
    var version by rememberSaveable{mutableStateOf(initialRevision)}
    var note by rememberSaveable{mutableStateOf("")}
    GuardFormChanges(chosen,selected,version,activity,note)
    var picker by remember{mutableStateOf<YDateSelection?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    YSheet(travelText(R.string.travel_visit),close){
        YText(versions.find{it.id==version}?.fields?.name.orEmpty(),LocalYohaku.current.type.section)
        if(t==null && (options.isNotEmpty() || activity.isNotEmpty())){
            TravelChoice(word("关联旅行","関連する旅"),activity,
                listOf("" to word("个人到访","個人の訪問"))+options.map{it.first.activityId to it.second}){activity=it}
        }
        YListRow(word("到访城市","訪問した都市"),value=city?.displayName()?:word("未指定","未指定"),
            note=city?.zoneId?:zone,onClick={choosing=true})
        if(choosing)CityPicker(vm,p.bookId,zone,emptyList(),{choosing=false}){selected=Json.encodeToString(it);choosing=false}
        YDateFields(listOf(YDateField("visit",word("日期","日付"),date,true)),picker,{picker=it},{_,d->chosen=d})
        if(date>today)ActivityFieldError(word("当地今天是 $today，不能提前确认","現地の今日は $today です。未来の訪問は記録できません"))
        else if(outside)YToggle(word("确认补录旅期外的到访","旅行期間外の訪問として記録する"),confirmed,{confirmed=it})
        if(versions.size>1)TravelChoice(word("当时资料","訪問当時の情報"),version,versions.map{
            it.id to listOf("v${it.seq}",it.fields.name,it.fields.address).filter(String::isNotBlank).joinToString(" · ")
        }){version=it}
        YField(word("到访备注","訪問メモ"),note,{note=it})
        SheetDock {
            YButton(word("确认到访","訪問を確定"),{
                vm.execute({
                    saved()
                    vm.notifyDone(p.bookId,"已记录到访","訪問を記録しました")
                }){vm.travel.visit(p,owner?.activityId,versions.first{it.id==version},date,note,city,confirmed)}
            },Modifier.testTag("visit-confirm"),primary=true,
                enabled=!busy && (activity.isEmpty() || owner!=null) && date<=today && (!outside||confirmed) &&
                    versions.any{it.id==version} && (p.cityId==null||city!=null))
        }
    }
}

@Composable internal fun placePriority(value:Int)=when(value){
    1->word("有空再去","時間があれば")
    2->word("优先","優先")
    3->word("必去","必ず行く")
    else->word("未定","未定")
}

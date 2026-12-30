package com.yohaku.expensetracker.ui.features.travel

import com.yohaku.expensetracker.R
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.Alignment
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.flow.*
import java.time.*

internal fun Trip.target(p:String?=null)=FileTarget(bookId,activityId,p,tripUuid=tripUuid)

@Composable internal fun TripLibraryActions(s:BookSnapshot,t:Trip,vm:AppViewModel) {
    var sheet by rememberSaveable(t.tripUuid){mutableStateOf("")}
    val places by remember(t){vm.travel.places.favorites(t.bookId,t.activityId)}.collectAsStateWithLifecycle(emptyList())
    val assets by remember(t){vm.travel.places.assets(t.bookId,t.activityId)}.collectAsStateWithLifecycle(emptyList())
    val planner=LocalPlan.current
    YList {
        YListRow(travelText(R.string.travel_favorites),Modifier.testTag("trip-favorites"),value=places.size.toString(),
            leading={YIcon("life",Modifier.size(23.dp))},onClick={vm.navigate("places/"+t.bookId+"/"+t.activityId)})
        if(planner!=null)YListRow(word("旅行照片","旅の写真"),Modifier.testTag("trip-album"),
            value=assets.count{it.isAlbumPhoto()}.toString(),leading={YIcon("image",Modifier.size(23.dp))},
            onClick={planner.show("album")})
        YListRow(travelText(R.string.travel_offline),Modifier.testTag("trip-files"),value=assets.size.toString(),
            leading={CategoryGlyph("folder",Modifier.size(23.dp))},onClick={sheet="files"})
    }
    when(sheet){
        "files"->TripFileSheet(t,vm){sheet=""}
    }
}

@Composable internal fun TripFileSheet(t:Trip,vm:AppViewModel,dismiss:()->Unit) {
    YSheet(travelText(R.string.travel_offline),dismiss){
        FileSection(vm,t.target().copy(date=LocalTravelDay.current?.ifBlank{null}))
    }
}

@Composable internal fun PlaceLibrary(s:BookSnapshot,vm:AppViewModel,trip:Trip?,dismiss:()->Unit) {
    val b=s.book.id
    val a=trip?.activityId
    val dao=vm.travel.places
    val library by remember(b){dao.currentLibrary(b)}.collectAsStateWithLifecycle(emptyList())
    val favorites by remember(b,a){dao.favorites(b,a.orEmpty())}.collectAsStateWithLifecycle(emptyList())
    val cities by remember(b){vm.travel.dao.cities(b)}.collectAsStateWithLifecycle(emptyList())
    var pick by rememberSaveable{mutableStateOf(false)}
    val libraryFilter=rememberSaveable{mutableStateOf("")}
    val libraryQuery=rememberSaveable{mutableStateOf("")}
    val pickerFilter=rememberSaveable{mutableStateOf("")}
    val pickerQuery=rememberSaveable{mutableStateOf("")}
    var filter by if(pick)pickerFilter else libraryFilter
    var query by if(pick)pickerQuery else libraryQuery
    var selected by rememberSaveable{mutableStateOf(listOf<String>())}
    var detail by rememberSaveable{mutableStateOf<String?>(null)}
    var choosing by rememberSaveable{mutableStateOf(false)}
    var action by rememberSaveable{mutableStateOf("")}
    val normalGrid=rememberLazyGridState()
    val pickerGrid=rememberLazyGridState()
    val grid=if(pick)pickerGrid else normalGrid
    val multi=pick||choosing
    val t=LocalYohaku.current
    var create by rememberSaveable{mutableStateOf(false)}
    var branch by rememberSaveable{mutableStateOf(false)}
    var merchant by rememberSaveable{mutableStateOf<String?>(null)}
    var location by rememberSaveable{mutableStateOf<String?>(null)}
    var originals by rememberSaveable{mutableStateOf(false)}
    var archived by rememberSaveable{mutableStateOf(false)}
    val scope=if(pick)"" else a.orEmpty()
    val tags by key(scope){remember(b,scope){dao.tags(b,scope)}.collectAsStateWithLifecycle(emptyList())}
    val showAll=trip==null||pick
    val visits by remember(b,a,pick){dao.familyVisited(b,if(showAll)null else a)}.collectAsStateWithLifecycle(emptyList())
    val personal by remember(b){dao.assets(b,null)}.collectAsStateWithLifecycle(emptyList())
    val assets by remember(b,a){if(a==null)flowOf(emptyList())else dao.assets(b,a)}.collectAsStateWithLifecycle(emptyList())
    val roots=s.placeAliases
    LaunchedEffect(roots,detail){roots[detail]?.let{detail=it}}
    val photos=remember(personal,assets,pick,roots){(if(showAll)personal else assets+personal)
        .filter{it.placeId!=null && it.mime.startsWith("image/")}.groupBy{roots[it.placeId]?:it.placeId}}
    val favoritesById=favorites.associateBy{it.placeId}
    val grouped=tags.groupBy{it.placeId}
    val rows=library.filter{item->if(showAll)(item.place.state=="ARCHIVED")==archived && (item.place.state!="REFERENCE" || query.isNotBlank() || pick) else item.place.id in favoritesById}
    val labels=tags.filter{tag->rows.any{it.place.id==tag.placeId}}.distinctBy{it.kind to it.normalized}
    val shown=rows.filter{(place,fields)->
        val pref=if(showAll)place.preference else favoritesById.getValue(place.id).preference
        val city=cities.find{it.id==place.cityId}
        val own=grouped[place.id].orEmpty()
        (query.isBlank() || listOf(fields.name,fields.localName,fields.address,fields.category,pref.note).any{it.contains(query,true)} ||
            city?.matches(query)==true || own.any{it.label.contains(query,true)}) && when(filter){
            ""->true
            "LIKE"->pref.liked
            "VISITED"->place.id in visits
            "NEW"->place.id !in visits
            "PRIORITY"->pref.priority>=2
            else->own.any{it.kind+":"+it.normalized==filter}
        }
    }
    var search by remember{mutableStateOf(false)}
    var allFilters by rememberSaveable{mutableStateOf(false)}
    var importing by remember{mutableStateOf(false)}
    if(search)SearchPage(vm,s,trip,null,{search=false})
    val featureFirst=t.id=="magazine" && shown.size%2==1
    val name=if(showAll)travelText(R.string.travel_library)else travelText(R.string.travel_favorites)
    fun finishPick(){if(pick){pickerFilter.value="";pickerQuery.value="";archived=false};pick=false;choosing=false;selected=emptyList();action=""}
    fun back(){when{detail!=null->detail=null;multi->finishPick();else->dismiss()}}
    BackHandler{back()}
    val item=library.firstOrNull{it.place.id==detail && (a==null || detail in favoritesById)}
    if(item!=null){
        val fav=favoritesById[detail]
        key(item.place.id){
            PlaceDetail(s,vm,trip,item,fav,grouped[detail].orEmpty()){detail=null}
        }
    }else Column(Modifier.fillMaxSize().padding(pageContentPadding()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YPageHeader(if(multi)word("已选 ${selected.size} 个地点","${selected.size} 件を選択中")else name,onBack=::back) {
            if(multi)YLink(word("取消","キャンセル"),::finishPick)
            else Row(verticalAlignment=Alignment.CenterVertically){
                YLink(word("选择","選択"),{choosing=true},Modifier.testTag("places-multi"))
                YIconButton("add",word("手填地点","手入力"),{merchant=null;location=null;create=true},Modifier.testTag("place-create"))
            }
        }
        YSearch(word("名称、城市、标签","名称・都市・タグ"),query,{query=it;grid.requestScrollToItem(0)})
        val choices=listOf("" to word("全部","すべて"),"LIKE" to word("喜欢","お気に入り"),"VISITED" to word("去过","訪問済み"),
                "NEW" to word("未去","未訪問"),"PRIORITY" to word("优先","優先"))+
                labels.map{it.kind+":"+it.normalized to (if(it.kind=="TAG")"#" else "")+it.label}
        fun selectFilter(key:String){filter=key;grid.requestScrollToItem(0);allFilters=false}
        val filtersScroll=rememberScrollState()
        Row(verticalAlignment=Alignment.CenterVertically){
            Row(Modifier.weight(1f).horizontalScroll(filtersScroll),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                choices.forEach{(k,label)->YRadioChip(label,filter==k,{selectFilter(k)},Modifier.testTag("filter-"+k))}
            }
            if(labels.isNotEmpty() || filtersScroll.maxValue>0)
                YIconButton("more",word("全部筛选","すべての絞り込み"),{allFilters=true},Modifier.testTag("filter-more"))
        }
        if(allFilters)YSheet(word("筛选地点","場所を絞り込む"),{allFilters=false}){
            choices.forEach{(k,label)->YRadioRow(label,filter==k,{selectFilter(k)})}
        }
        if(!multi) WholeChoices(Modifier.fillMaxWidth(),12.dp){
            YLink(travelText(R.string.travel_import),{importing=true})
            if(!archived)CloudStart(vm,trip,trip?.target()?:FileTarget(b,kind="PLACE"),"cloud-places")
            YLink(word("搜索地点","スポット検索"),{search=true},Modifier.testTag("library-search"))
            YLink(word("商户分店","お店・支店"),{branch=true},Modifier.testTag("place-branch"))
            if(trip!=null)YLink(word("从个人库选择","個人から選択"),{pick=true;pickerGrid.requestScrollToItem(0)},Modifier.testTag("place-pick"))
            else YLink(word("原件","原本"),{originals=true},Modifier.testTag("library-files"))
            if(showAll&&library.any{it.place.state=="ARCHIVED"})YLink(if(archived)word("返回个人库","一覧に戻る")else word("已归档","アーカイブ"),{archived=!archived;filter="";grid.requestScrollToItem(0)})
        }
        if(shown.isEmpty())Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
            PlaceEmpty(query.isNotEmpty()||filter.isNotEmpty(),pick){merchant=null;location=null;create=true}
        }
        else LazyVerticalGrid(GridCells.Fixed(2),state=grid,modifier=Modifier.weight(1f).testTag("place-grid"),
            contentPadding=PaddingValues(top=8.dp,bottom=32.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),
            verticalArrangement=Arrangement.spacedBy(if(t.id=="journal")22.dp else 14.dp)){
            itemsIndexed(shown,key={_,row->row.place.id},span={i,_->GridItemSpan(if(featureFirst && i==0)2 else 1)}){index,row->
                val id=row.place.id
                val included=pick && id in favoritesById
                PlaceCard(vm,index,row,if(showAll)row.place.preference else favoritesById.getValue(id).preference,
                    cities.find{it.id==row.place.cityId},grouped[id].orEmpty(),photos[id]?.firstOrNull(),
                    id in visits,multi,id in selected || included,included,featured=featureFirst && index==0){
                    if(multi)selected=if(id in selected)selected-id else selected+id else detail=id
                }
            }
        }
        if(multi) {
            val chosen=rows.map{it.place}.filter{it.id in selected}
            val canApply=chosen.isNotEmpty() && chosen.size==selected.size
            WholeChoices(Modifier.fillMaxWidth().padding(bottom=8.dp),8.dp){
                if(pick||trip==null)YButton(word("加入旅行","旅に追加"),{
                    if(pick && a!=null)vm.execute(::finishPick){vm.travel.addFavorites(b,a,selected)}
                    else action="include"
                },Modifier.testTag("place-include"),primary=true,enabled=canApply,compact=true)
                if(!pick){
                    if(!archived)CloudStart(vm,trip,trip?.target()?:FileTarget(b,kind="PLACE"),
                        "cloud-saved",CloudSeed(versions=chosen.map{it.currentRevisionId}.toSet()),buttonEnabled=canApply)
                    YButton(word("分组","グループ"),{action="group"},Modifier.testTag("place-group"),enabled=canApply,compact=true)
                    if(!archived)YButton(word("移出","外す"),{action="remove"},enabled=canApply,danger=true,compact=true)
                }
            }
            if(action.isNotEmpty())BatchActions(vm,s,trip,chosen,action,{action=""},::finishPick)
        }
    }
    if(importing)YSheet(travelText(R.string.travel_import),{importing=false}){ImportControls(vm,trip?.target()?.copy(kind="PLACE")?:FileTarget(b,kind="PLACE"))}
    if(originals)YSheet(word("个人资料","個人の資料"),{originals=false}){FileSection(vm,FileTarget(b))}
    if(branch)MerchantPicker(s,vm,{branch=false}){m,l->
        val existing=l?.let{row->s.placeMerchants.firstOrNull{it.locationId==row.id}}
        if(existing!=null) {
            if(trip!=null)vm.execute({detail=existing.placeId}){vm.travel.addFavorites(b,trip.activityId,listOf(existing.placeId))}
            else detail=existing.placeId
        }else {merchant=m.id;location=l?.id;create=true}
        branch=false
    }
    if(create)PlaceEditor(s,vm,trip,null,null,emptyList(),s.merchants.find{it.id==merchant},s.merchantLocations.find{it.id==location},
        {create=false}){create=false;detail=it}
}

@Composable private fun MerchantPicker(s:BookSnapshot,vm:AppViewModel,close:()->Unit,choose:(MerchantEntity,MerchantLocationEntity?)->Unit) {
    var q by rememberSaveable{mutableStateOf("")}
    var creating by rememberSaveable{mutableStateOf<String?>(null)}
    val query=q.trim()
    val recorded=remember(s){
        s.visibleEvents.filter{it.kind=="EXPENSE" && it.merchant.isNotBlank() && it.id !in s.merchantByEvent}
            .groupBy{normalizedMerchantName(it.merchant)}.values.sortedByDescending{it.size}
    }.filter{it.first().merchant.contains(query,true)}
    val merchants=s.merchants.filter{it.active}
    val branches=s.merchantLocations.groupBy{it.merchantId}
    val results=merchants.mapNotNull{merchant->
        val locations=branches[merchant.id].orEmpty().filter{(merchant.name+" "+it.name).contains(query,true)}
        if(locations.isEmpty() && !merchant.name.contains(query,true))null else merchant to locations
    }
    YSheet(word("选择商户或分店","お店・支店を選択"),close) {
        YSearch(word("名称或分店","店名・支店名"),q,{q=it})
        if(results.isEmpty() && recorded.isEmpty())YEmpty(word("没有匹配的商户或分店","該当するお店・支店がありません"),inline=true)
        YLink(word("新建商户","お店を新規登録"),{creating=""},Modifier.testTag("place-new-merchant"))
        YList {
            for((m,locations) in results){
                if(m.name.contains(query,true))YListRow(m.name,onClick={choose(m,null)})
                for(l in locations){
                    val point=if(l.latitude==null || l.longitude==null)null else
                        "%.5f, %.5f".format(java.util.Locale.ROOT,l.latitude,l.longitude)
                    YListRow(l.name,note=listOfNotNull(m.name,point).joinToString(" · "),onClick={choose(m,l)})
                }
            }
        }
        if(recorded.isNotEmpty()){
            YText(word("还没保存的商户","まだ保存していないお店"),LocalYohaku.current.type.section)
            YList {
                for(events in recorded){
                    val name=events.first().merchant
                    YListRow(name,note=word("${events.size} 笔","${events.size} 件"),
                        trailing={YLink(word("保存","保存"),{creating=name})},arrow=false)
                }
            }
        }
    }
    creating?.let{name->
        MerchantEditor(s,null,name,vm,{creating=null},draftName=name.ifBlank{query}){id->
            q=s.merchants.find{it.id==id}?.name.orEmpty()
        }
    }
}

@Composable internal fun PlaceDetail(s:BookSnapshot,vm:AppViewModel,trip:Trip?,item:PlaceItem,
    favorite:Favorite?,tags:List<PlaceTag>,modal:Boolean=false,revision:String?=null,insertAfter:String?=null,close:()->Unit) {
    val p=item.place
    val (b,id)=p
    val t=LocalYohaku.current
    val r=vm.travel
    val planner=LocalPlan.current?.takeIf{it.t.bookId==b && it.t.tripUuid==trip?.tripUuid}
    val record=LocalPlaceRecord.current?:planner?.record
    val versions by remember(b,id){r.places.familyVersions(b,id)}.collectAsStateWithLifecycle(emptyList())
    val visits by remember(b,id){r.places.familyVisits(b,id)}.collectAsStateWithLifecycle(emptyList())
    val history=visits.filter{v->v.activityId==null || s.availableActivities.any{it.id==v.activityId}}
    val links=s.placeMerchants.filter{it.placeId==id}
    val pref=favorite?.preference?:p.preference
    val target=trip?.target(id)?.copy(date=LocalTravelDay.current?.ifBlank{null})?:FileTarget(b,placeId=id)
    var sheet by rememberSaveable{mutableStateOf("")}
    var removal by remember{mutableStateOf<PlaceRemoval?>(null)}
    var event by remember{mutableStateOf<EventEntity?>(null)}
    var visit by remember{mutableStateOf<Visit?>(null)}
    var focus by rememberSaveable(b,id,revision){mutableStateOf(revision)}
    var atVisit by rememberSaveable(b,id,revision){mutableStateOf<String?>(null)}
    val selected=versions.find{it.id==(focus?:p.currentRevisionId)}?:return
    val family=versions.map{it.placeId}.toSet()
    val prior=history.find{it.activityId.orEmpty()+"/"+it.id==atVisit}
    val old=selected.id!=p.currentRevisionId
    val sources by key(selected.id){produceState<List<FieldSource>>(emptyList()){value=r.places.sources(b,selected.id)}}
    val hide={sheet=""}
    val cities by remember(b){r.dao.cities(b)}.collectAsStateWithLifecycle(emptyList())
    val city=if(prior!=null)prior.cityId else selected.cityAtSameLocation(item)
    val title=word("地点详情","スポット詳細")
    @Composable fun action(){
        when{
            old || atVisit!=null->YLink(word("当前资料","現在の情報"),{focus=null;atVisit=null},Modifier.testTag("place-current"))
            trip!=null && favorite==null->YLink(word("收藏","保存"),{vm.execute{r.addFavorites(b,trip.activityId,listOf(id))}},Modifier.testTag("place-favorite"))
            else->YLink(if(favorite==null)word("编辑","編集")else word("本次偏好","今回の設定"),{sheet="edit"},Modifier.testTag("place-edit"))
        }
    }
    @Composable fun content(){
        prior?.let{YText(it.date+" · "+word("到访时的资料","訪問時の情報"),t.type.label,color=t.warm)}
        PlaceHero(vm,item.copy(fields=selected.fields),trip,cities.find{it.id==city},selected,versions,sources,insertAfter){
            if(trip==null && selected.placeId==id)YButton(travelText(R.string.travel_visit),{sheet="visit"},Modifier.testTag("visit-add"),primary=true)
        }
        CloudStart(vm,trip,trip?.target()?:FileTarget(b,kind="PLACE"),"cloud-place",CloudSeed(versions=setOf(selected.id)))
        val credits=sources.map{if(it.origin=="USER")word("手填","手入力")else it.attribution}.filter{it.isNotBlank()}.distinct()
        val recorded=Instant.ofEpochMilli(selected.recordedAt).atZone(ZoneId.systemDefault()).toLocalDate()
        YText((listOf("v"+selected.seq)+credits+recorded.toString()).joinToString(" · "),
            t.type.label,Modifier.testTag("place-version-"+selected.id),color=t.muted)
        if(planner!=null){
            TravelSection("01",word("我的旅行","わたしの旅"))
        }
        LabelStrip(tags,true)
        planner?.PlaceArrangements(family)
        val facts=listOfNotNull(
            if(pref.liked)word("最喜欢","お気に入り")else null,
            if(pref.priority>0)placePriority(pref.priority)else null,
            pref.estimate?.let{it.display()+if(pref.priceUnit=="PERSON")word(" / 人"," / 人")else ""},
            pref.minutes?.let{word("$it 分钟","$it 分")},pref.reservation.ifBlank{null})
        if(facts.isNotEmpty())YText(facts.joinToString(" · "),t.type.label,color=t.muted)
        if(favorite!=null && pref.note.isNotBlank())FactRow(word("旅行备注","今回のメモ"),pref.note)
        if(p.preference.note.isNotBlank())FactRow(word("个人备注","個人メモ"),p.preference.note)
        if(trip!=null){
            if(favorite!=null){
                if(old || atVisit!=null)YLink(word("本次偏好","今回の設定"),{sheet="edit"},Modifier.testTag("place-edit"))
                YLink(word("移出本次收藏","今回のお気に入りから外す"),{sheet="unfavorite"},danger=true)
            }else if(old || atVisit!=null)YLink(word("加入旅行收藏","旅に保存"),{vm.execute{r.addFavorites(b,trip.activityId,listOf(id))}},Modifier.testTag("place-favorite"))
        }
        YList {
            if(trip!=null)YListRow(word("个人地点资料","個人の場所情報"),onClick={sheet="personal"})
            YListRow(word("资料版本","情報の履歴"),Modifier.testTag("place-versions"),value=versions.size.toString(),onClick={sheet="versions"})
            YListRow(word("商户与消费","お店と支出"),value=links.size.toString(),onClick={sheet="merchant"})
            YListRow(travelText(R.string.travel_assets),Modifier.testTag("place-files"),onClick={sheet="files"})
            if(planner!=null && !old)YListRow(word("分享地点","場所を共有"),onClick={planner.show("product","site:"+id)})
        }
        TravelSection(if(trip!=null)"02" else "",word("到访记录","訪問履歴"))
        if(trip!=null && selected.placeId==id)YButton(travelText(R.string.travel_visit),{sheet="visit"},Modifier.testTag("visit-add"),primary=true)
        else if(history.isEmpty())YEmpty(word("还没有到访","訪問履歴はありません"),inline=true)
        PlaceVisits(vm,s,planner,p,history,versions,cities,{v->
            atVisit=v.activityId.orEmpty()+"/"+v.id;focus=v.revisionId
        },{visit=it},{e->if(record!=null)record(e)else event=e})
        if(trip==null){
            if(p.state!="SAVED")YLink(word("加入个人收藏","マイスポットに保存"),{vm.execute{r.unarchive(p)}})
            YLink(word("删除地点","場所を削除"),{vm.execute{removal=r.removal(p)}},danger=true)
        }
    }
    key(focus,atVisit){
        if(modal)TravelPage(title,close,action={action()}){content()}
        else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pageContentPadding()).padding(bottom=36.dp),
            verticalArrangement=Arrangement.spacedBy(13.dp)){
            YPageHeader(title,onBack=close){action()}
            content()
        }
    }
    when(sheet){
        "personal"->{
            val personal by remember(b){r.places.tags(b,"")}.collectAsStateWithLifecycle(emptyList())
            CompositionLocalProvider(LocalPlan provides null,LocalPlaceRecord provides record){
                PlaceDetail(s,vm,null,item,null,personal.filter{it.placeId==id},modal=true,close=hide)
            }
        }
        "files"->YSheet(travelText(R.string.travel_assets),hide){FileSection(vm,target)}
        "edit"->PlaceEditor(s,vm,trip,item,favorite,tags,null,null,hide){hide()}
        "visit"->VisitEditor(vm,p,trip,versions.filter{it.placeId==id},hide,selected.id)
        "versions"->YSheet(word("地点版本","場所の履歴"),hide) {
            versions.forEach{v->
                Panel {
                    YListRow("v"+v.seq+" · "+v.fields.name,Modifier.testTag("place-open-"+v.id),note=v.fields.address,
                        status=Instant.ofEpochMilli(v.recordedAt).atZone(ZoneId.systemDefault()).toLocalDate().toString(),
                        onClick={focus=v.id;atVisit=null;hide()})
                    CloudStart(vm,trip,trip?.target()?:FileTarget(b,kind="PLACE"),
                        "cloud-version-"+v.id,CloudSeed(versions=setOf(v.id)))
                }
            }
        }
        "merchant"->YSheet(word("商户与消费","お店と支出"),hide){
            YButton(word("关联商户或分店","お店・支店を関連付ける"),{sheet="link"})
            links.forEach{l->
                val branch=s.merchantLocations.find{it.id==l.locationId}
                YListRow(s.merchants.single{it.id==l.merchantId}.name,note=branch?.name.orEmpty(),
                    trailing={YLink(word("解除","解除"),{sheet="detach:"+l.matchKey},danger=true)},arrow=false)
            }
            if(links.isNotEmpty()){
                YText(word("相关商户的全部消费","関連店舗の全支出"),t.type.section)
                s.visibleEvents.filter{e->e.kind=="EXPENSE"&&links.any{it.merchantId==s.merchantByEvent[e.id]}}.forEach{e->
                    EventRow(s,e,{if(record!=null){hide();record(e)}else event=e})
                }
            }
        }
        "link"->MerchantPicker(s,vm,{sheet="merchant"}){m,l->vm.execute({sheet="merchant"}){r.linkMerchant(b,id,m.id,l?.id)}}
        "unfavorite"->DangerSheet(word("移出本次收藏？","今回のお気に入りから外しますか？"),
            word("删除本次偏好与分组，保留地点、原件和其他旅行。","今回の設定とグループを削除し、場所・原本・ほかの旅は残します。"),hide,word("移出收藏","お気に入りから外す")){
                vm.execute(close){r.editFavorite(favorite!!,null)}
            }
    }
    if(sheet.startsWith("detach:"))links.find{it.matchKey==sheet.removePrefix("detach:")}?.let{link->
        DangerSheet(word("解除关联？","関連を解除しますか？"),word("商户、地点和流水均保留。","お店・場所・明細は残ります。"),hide,word("解除关联","関連を解除")){
            vm.execute(hide){r.places.unlink(link)}
        }
    }
    event?.let{e->YSheet(word("消费详情","支出の詳細"),{event=null}){
        RecordDetailCore(s,e)
        RecordMediaPanel(s,e,vm)
    }}
    visit?.let{v->DangerSheet(word("移除这次到访？","今回の訪問を削除しますか？"),
        word("删除到访时间和备注，地点仍保留。","訪問日時とメモを削除し、場所は保持します。"),{visit=null},word("移除到访","訪問を削除")){
            vm.execute({visit=null}){r.undoVisit(v)}
        }}
    removal?.let{review->
        val archive=review.archiveOnly
        DangerSheet(if(archive)word("归档地点？","場所をアーカイブしますか？")else word("永久删除地点？","場所を完全に削除しますか？"),
            word("收藏 ${review.favorites.size} · 到访 ${review.history.size} · 商户 ${links.size} · 版本 ${review.versions} · 原件 ${review.assets.size}",
                "お気に入り ${review.favorites.size} · 訪問 ${review.history.size} · 店舗 ${links.size} · 版 ${review.versions} · 原本 ${review.assets.size}")+"\n"+
                if(archive)word("仍有引用，仅从个人库隐藏。","参照があるため個人ライブラリで非表示にします。")
                else word("删除资料、版本和独占文件，解除商户关联，无法撤销。","情報・履歴・専用ファイルを削除し、店舗との関連を解除します。元に戻せません。"),
            {removal=null},if(archive)word("归档地点","アーカイブ")else word("永久删除","完全に削除")){vm.execute(close){r.remove(review)}}
    }
}
@Composable internal fun DangerSheet(title:String,message:String,close:()->Unit,confirmLabel:String=word("确认","確認"),confirm:()->Unit) {
    YSheet(title,close,danger=true) {
        YText(message)
        YButton(confirmLabel,confirm,primary=true,danger=true)
        YButton(word("取消","キャンセル"),close)
    }
}

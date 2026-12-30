package com.yohaku.expensetracker.ui.features.travel

import android.content.*
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.FileBlobEntity
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.availableActivities
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.category.suggestCategoryIcons
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.flow.flowOf

@Composable internal fun PlaceImage(vm:AppViewModel,photo:Asset?,category:String,modifier:Modifier,hero:Boolean=false) {
    val t=LocalYohaku.current
    val icon=remember(category){when{
        listOf("寿司","餐馆","餐飲","すし").any{it in category}->"tools-kitchen-2"
        listOf("甜品","洋菓子","デザート").any{it in category}->"cake"
        listOf("景点","景點","観光").any{it in category}->"camera"
        listOf("商店","店铺","店鋪").any{it in category}->"shopping-cart"
        else->suggestCategoryIcons(category).firstOrNull()?:"map-pin"
    }}
    val blob by produceState<FileBlobEntity?>(null,photo?.fileId){
        value=photo?.fileId?.let{vm.repository.dao.file(photo.bookId,it)}
    }
    val surface=when(t.id){
        "journal"->Modifier.rotate(-1f).background(Color(0xffeee8d8)).border(1.dp,t.line)
        "objects"->Modifier.clip(RoundedCornerShape(15.dp)).background(categoryIconTint(icon).first.copy(alpha=.76f))
        else->Modifier.background(t.soft)
    }
    Box(modifier.then(surface),contentAlignment=Alignment.Center){
        val current=blob
        if(current!=null)MediaThumbnail(vm.repository,current,Modifier.fillMaxSize(),crop=true)
        else CategoryIconBadge(icon,if(hero)CategoryBadge.HERO else CategoryBadge.FIELD)
    }
}

@Composable internal fun LabelStrip(labels:List<PlaceTag>,all:Boolean=false){
    val t=LocalYohaku.current
    val list=if(all)labels else labels.take(3)
    if(list.isEmpty())return
    FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
        list.forEachIndexed{i,tag->
            val shape=when(t.id){
                "journal"->Modifier.rotate(if(i%2==0)-2f else 1.5f).background(if(i%2==0)Color(0xffdce6da)else Color(0xfff4dfb8))
                "objects"->Modifier.background(if(i%2==0)t.soft else Color(0xfff9e0d3),CircleShape)
                else->Modifier.border(1.dp,t.line)
            }
            YText(tag.label,t.type.label,shape.padding(horizontal=6.dp,vertical=2.dp),color=t.accent,
                maxLines=if(all)Int.MAX_VALUE else 1,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun Tape(modifier:Modifier) {
    Box(modifier.rotate(-5f).size(54.dp,15.dp).background(Color(0xc5dbbb82)))
}

@Composable internal fun PlaceCard(vm:AppViewModel,index:Int,item:PlaceItem,pref:Preference,city:City?,
    tags:List<PlaceTag>,photo:Asset?,visited:Boolean,multi:Boolean,selected:Boolean,included:Boolean,featured:Boolean,open:()->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    val objects=t.id=="objects"
    val frame=when {
        journal->Modifier.rotate(if(index%2==0)-1.4f else 1.3f).shadow(2.dp).background(t.surface).padding(8.dp)
        objects->Modifier.shadow(3.dp,RoundedCornerShape(20.dp)).background(t.surface).border(1.dp,t.line,RoundedCornerShape(20.dp)).padding(8.dp)
        else->Modifier
    }
    val mark=if(selected)Modifier.border(2.dp,t.accent, RoundedCornerShape(if(objects)20.dp else 1.dp))else Modifier
    val state=if(included)word("已加入","追加済み")else if(selected)word("已选择","選択済み")else word("未选择","未選択")
    val fields=item.fields
    Box(Modifier.fillMaxWidth().testTag(if(multi)"place-select-"+item.place.id else "place-"+item.place.id)
        .then(mark).semantics(mergeDescendants=true){if(multi)stateDescription=state}
        .clickable(enabled=!included,role=if(multi)Role.Checkbox else Role.Button,onClick=open)) {
        Column(frame,verticalArrangement=Arrangement.spacedBy(6.dp)){
            Box {
                val image=if(photo!=null)Modifier.aspectRatio(if(featured)2.0f else if(objects)1.28f else 1.45f)
                    else Modifier.height(when{journal->72.dp;objects->64.dp;else->52.dp})
                PlaceImage(vm,photo,fields.category,Modifier.fillMaxWidth().then(image),featured && photo!=null)
                if(!journal&&!objects)YText((index+1).toString().padStart(2,'0'),13,
                    Modifier.background(t.ink).padding(horizontal=7.dp,vertical=3.dp),color=t.surface,number=true)
                if(multi||pref.liked)Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(27.dp)
                    .background(if(selected)t.primaryFill else t.surface,CircleShape),contentAlignment=Alignment.Center){
                    if(multi)YText(if(selected)"✓" else "○",15,color=if(selected)t.surface else t.accent)
                    else CategoryGlyph("heart",Modifier.size(17.dp),t.warm)
                }
            }
            val inset=when {
                objects->Modifier.padding(horizontal=5.dp)
                multi && !journal->Modifier.padding(start=8.dp,end=8.dp,bottom=8.dp)
                else->Modifier
            }
            Column(inset,verticalArrangement=Arrangement.spacedBy(5.dp)){
                YText(fields.name,if(featured)t.type.section else t.type.body+1,bold=!journal,lineHeightMultiplier=1.4f,maxLines=3,overflow=TextOverflow.Ellipsis)
                ListingBadge(vm,item.place.bookId,item.place.id)
                val sub=listOfNotNull(city?.displayName(),fields.category.ifBlank{null},if(visited)word("去过","訪問済み")else null)
                if(sub.isNotEmpty())YText(sub.joinToString(" · "),t.type.label,color=t.muted)
                LabelStrip(tags)
                pref.estimate?.let{YText(it.display(),t.type.body,color=t.accent,number=true)}
            }
        }
        if(journal)Tape(Modifier.align(Alignment.TopCenter).offset(y=(-5).dp))
    }
}

@Composable internal fun PlaceEmpty(filtered:Boolean,picking:Boolean,create:()->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id){
        "journal"->Modifier.rotate(-2f).shadow(2.dp).background(t.surface).padding(26.dp)
        "objects"->Modifier.background(t.surface,RoundedCornerShape(28.dp)).padding(28.dp)
        else->Modifier.fillMaxWidth().padding(vertical=20.dp)
    }
    Box{
        Column(frame,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(20.dp)){
            CategoryIconBadge(if(filtered)"map-pin" else "map",CategoryBadge.HERO)
            YText(if(filtered)word("没有匹配的地点","一致する場所がありません")else word("还没有地点","場所はまだありません"),t.type.section)
            if(!filtered&&!picking)YButton(word("添加地点","場所を追加"),create,primary=true)
        }
        if(t.id=="journal")Tape(Modifier.align(Alignment.TopCenter))
    }
}

@Composable internal fun PlaceHero(vm:AppViewModel,item:PlaceItem,trip:Trip?,city:City?,
    version:PlaceRevision,versions:List<PlaceRevision>,sources:List<FieldSource>,insertAfter:String?=null,visit:@Composable ()->Unit){
    val (p,f)=item
    val t=LocalYohaku.current
    val personal by remember(p.id){vm.travel.places.assets(p.bookId,null)}.collectAsStateWithLifecycle(emptyList())
    val current by remember(p.id,trip){if(trip==null)flowOf(emptyList()) else vm.travel.places.assets(p.bookId,trip.activityId)}.collectAsStateWithLifecycle(emptyList())
    val planner=LocalPlan.current
    val family=versions.map{it.placeId}.toSet()
    val historical=version.id!=p.currentRevisionId
    // A photo loaded after this revision was saved can still belong to its period.
    // Do not use a later archive member's photos just because both now share a root.
    val next=versions.firstOrNull{it.placeId==version.placeId && it.seq==version.seq+1}
    val pinned=planner?.p?.nodes.orEmpty().filter{it.place==version.placeId && it.revision==version.id}.flatMap{it.photos}.toSet()
    val photos=(current+personal).filter{asset->
        asset.mime.startsWith("image/") && if(historical)asset.placeId==version.placeId &&
            (asset.id in pinned || next==null || asset.createdAt<next.recordedAt)
        else asset.placeId in family
    }.distinctBy{it.fileId}
    var preview by remember{mutableStateOf<FileBlobEntity?>(null)}
    @Composable fun pictures(){
        if(photos.isNotEmpty())LazyRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
            items(photos,key={it.uid}){photo->
                Column(Modifier.fillParentMaxWidth()){
                val label=word("查看照片","写真を見る")
                PlaceImage(vm,photo,f.category,Modifier.fillMaxWidth().height(177.dp).testTag("place-photo-"+photo.id).clickable(onClickLabel=label){
                    vm.execute{preview=vm.repository.dao.file(p.bookId,photo.fileId!!)}
                },true)
                if(photo.origin=="GOOGLE_PLACES")YText(photo.attribution,12)
                }
            }
        }
    }
    @Composable fun title(){
        val sub=listOfNotNull(city?.displayName(),f.category.ifBlank{null}?.let{placeCategory(it)}).joinToString(" · ")
        if(sub.isNotEmpty())YText(sub,t.type.label,color=t.warm)
        YText(f.name,t.type.title,lineHeightMultiplier=1.35f,bold=t.id=="objects")
        if(f.localName.isNotBlank())YText(f.localName,t.type.body,color=t.muted)
    }
    when(t.id){
        "journal"->Box(Modifier.padding(top=7.dp)){
            Column(Modifier.rotate(-.7f).shadow(2.dp).background(t.surface).padding(11.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(photos.isNotEmpty()){title();pictures()}
                else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Column(Modifier.weight(1f)){title()}
                    PlaceImage(vm,null,f.category,Modifier.size(54.dp))
                }
            }
            Tape(Modifier.align(Alignment.TopEnd).offset(x=(-9).dp,y=(-6).dp))
        }
        "objects"->Column(Modifier.shadow(4.dp,RoundedCornerShape(24.dp)).background(t.surface).padding(10.dp),
            verticalArrangement=Arrangement.spacedBy(9.dp)){
            if(photos.isNotEmpty()){
                pictures();Column(Modifier.padding(horizontal=6.dp)){title()}
            }else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                PlaceImage(vm,null,f.category,Modifier.size(62.dp))
                Column(Modifier.weight(1f)){title()}
            }
        }
        else->{
            pictures()
            Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Box(Modifier.width(3.dp).fillMaxHeight().background(t.warm))
                Column(Modifier.weight(1f)){title()}
            }
        }
    }
    visit()
    var nearby by remember{mutableStateOf(false)}
    MapActions(vm,Endpoint(f.name,version.placeId,version.id),trip=trip){
        PlaceAction("place-nearby","search",word("搜附近","周辺"),f.geo()!=null){nearby=true}
        for(key in listOf("website","phone")){
            val phone=key=="phone"
            val context=LocalContext.current
            val active=sources.any{it.revisionId==version.id && it.fieldPath==key && "VIEWER" in it.uses.split(',')}
            PlaceAction("place-action-"+key,if(phone)"phone" else "world",if(phone)word("电话","電話")else word("官网","公式"),active){
                openContact(vm,version,context,key)
            }
        }
    }
    PlaceContacts(vm,version,sources)
    if(nearby)(vm.state.value as? AppState.Ready)?.snapshot?.let{state->
        SearchPage(vm,state,trip,f.geo(),{nearby=false},initialRevision=version.id,after=planner?.p?.nodes?.firstOrNull{it.place==version.placeId && it.date==planner.date}?.id)
    }
    OnlinePlace(vm,item,version,trip,sources)
    if(planner!=null && p.id !in planner.aliases && !historical)YButton(word("加入行程","旅程に追加")+" · "+planner.label(planner.date),{
        planner.map.searchAfter=insertAfter;planner.show("insert",p.id)
    },Modifier.testTag("place-to-plan"),primary=true)
    if(f.address.isNotBlank())YText(f.address,t.type.body)
    if(f.latE7!=null){
        var coordinates by rememberSaveable(version.id){mutableStateOf(false)}
        YDisclosure(word("坐标","座標"),coordinates,{coordinates=!coordinates}){
            YText(coord(f.latE7)+", "+coord(f.lngE7),t.type.label,color=t.muted)
        }
    }
    if(f.hours.isNotBlank() && sources.any{it.fieldPath=="hours" && it.origin=="GOOGLE_PLACES"})PlaceHours(f.hours,true)
    else YText(word("营业时间","営業時間")+" · "+f.hours.ifBlank{word("待查","未確認")})
    if(f.closed.isNotBlank())YText(word("休息日","休業日")+" · "+f.closed)
    preview?.let{MediaPreview(vm.repository,it,{preview=null})}
}

@Composable private fun PlaceContacts(vm:AppViewModel,version:PlaceRevision,sources:List<FieldSource>){
    val context=LocalContext.current
    val fields=version.fields.values()
    val t=LocalYohaku.current
    val actions=listOf("address" to word("复制地址","住所をコピー"),"mapUri" to word("地图链接","地図リンク"),"guide" to word("攻略","ガイド"))
        .filter{(key,_)->key in fields && sources.any{it.fieldPath==key && it.revisionId==version.id && (key!="address" || "CLIPBOARD" in it.uses.split(','))}}
    if(actions.isEmpty())return
    FlowRow(horizontalArrangement=Arrangement.spacedBy(7.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        actions.forEach{(field,name)->
            val copy=field=="address"
            val glyph=when(field){"phone"->"phone";"address"->"clipboard";"mapUri"->"map";"guide"->"book";else->"world"}
            val frame=when(t.id){
                "journal"->Modifier.rotate(-1f).border(1.dp,t.line).background(t.surface)
                "objects"->Modifier.background(t.soft,RoundedCornerShape(14.dp))
                else->Modifier
            }
            Column(Modifier.testTag("place-action-"+field).then(frame).clickable(role=Role.Button){
                var value=""
                vm.execute(onSuccess={
                    if(copy){
                        context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(name,value))
                        vm.desktopNotice(version.bookId,"地址已复制","住所をコピーしました",NoticeTone.SUCCESS)
                    }else try{
                        val intent=if(field=="phone")Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",value,null))
                            else Intent(Intent.ACTION_VIEW,Uri.parse(value)).addCategory(Intent.CATEGORY_BROWSABLE)
                        context.startActivity(intent)
                    }catch(_:ActivityNotFoundException){vm.error.value="没有可用的应用 / 対応するアプリがありません"}
                }){
                    val use=if(copy)Use.CLIPBOARD else Use.VIEWER
                    val selection=OutboundSelection(use,version.id,setOf(field),setOf(field),targetService=field)
                    value=vm.travel.project(version,selection).fields.singleOrNull()?.value?.trim()
                        ?:error("该资料不允许外传 / この情報は外部へ送れません")
                    if(!copy && field!="phone"){
                        if("://" !in value)value="https://"+value
                        val uri=Uri.parse(value)
                        require(uri.scheme in setOf("https","http") && !uri.host.isNullOrBlank()){"请核对网址 / URLを確認してください"}
                    }
                }
            }.widthIn(min=54.dp).padding(horizontal=8.dp,vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally){
                CategoryGlyph(glyph,Modifier.size(20.dp),t.accent)
                YText(name,t.type.label,color=t.accent)
            }
        }
    }
}

@Composable internal fun BatchActions(vm:AppViewModel,s:BookSnapshot,trip:Trip?,chosen:List<Place>,action:String,close:()->Unit,done:()->Unit) {
    val b=s.book.id
    val busy by vm.busy.collectAsStateWithLifecycle()
    when(action) {
        "include"->YSheet(word("加入旅行","旅に追加"),close){
            val trips by remember(b){vm.travel.dao.observeTrips(b)}.collectAsStateWithLifecycle(emptyList())
            val options=s.availableActivities.filter{a->s.features?.activityMode==true && trips.any{it.activityId==a.id && it.enabled}}
            if(options.isEmpty())YEmpty(word("还没有已开启的旅行","有効な旅がありません"),inline=true)
            options.forEach{a->YListRow(a.name,note=a.startDate+" — "+a.endDate,onClick={
                vm.execute({done();vm.desktopNotice(b,"已加入 "+a.name,a.name+" に追加しました")}){vm.travel.addFavorites(b,a.id,chosen.map{it.id})}
            })}
        }
        "group"->YSheet(word("添加分组与标签","グループとタグを追加"),close){
            var groups by rememberSaveable{mutableStateOf("")}
            var tags by rememberSaveable{mutableStateOf("")}
            GuardFormChanges(groups,tags)
            YField(word("分组","グループ"),groups,{groups=it},inputTag="batch-group")
            YField(word("标签","タグ"),tags,{tags=it},inputTag="batch-tags")
            YButton(word("添加","追加"),{vm.execute(done){
                vm.travel.organize(b,trip,chosen,Tags(tags.split(',', '、','，'),groups.split(',', '、','，')))
            }},Modifier.testTag("batch-confirm"),primary=true,enabled=!busy&&(groups.isNotBlank()||tags.isNotBlank()))
        }
        "remove"->DangerSheet(word("移出 ${chosen.size} 个地点？","${chosen.size} 件の場所を外しますか？"),
            if(trip==null)word("地点移入归档，保留旅行收藏、到访和原件。","場所をアーカイブします。旅のお気に入り・訪問・原本は残ります。")
            else word("移除本次收藏、分组和偏好，保留个人库和到访。","今回のお気に入り・グループ・設定を削除し、個人ライブラリと訪問を残します。"),
            close,if(trip==null)word("归档地点","アーカイブ")else word("移出收藏","お気に入りから外す")){
                vm.execute(done){vm.travel.organize(b,trip,chosen,Tags(),remove=true)}
            }
    }
}

@Composable internal fun RowScope.PlaceAction(tag:String,glyph:String,label:String,enabled:Boolean=true,run:()->Unit){
    val t=LocalYohaku.current
    val style=when(t.id){
        "journal"->Modifier.rotate(-1f).border(1.dp,t.line,RoundedCornerShape(5.dp)).background(t.surface)
        "objects"->Modifier.shadow(3.dp,RoundedCornerShape(14.dp)).background(t.surface)
        else->Modifier
    }
    Column(Modifier.weight(1f).testTag(tag).then(style).alpha(if(enabled)1f else .52f)
        .clickable(enabled=enabled,role=Role.Button,onClick=run).padding(vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally){
        if(glyph in setOf("locate","search"))YIcon(glyph,Modifier.size(20.dp),t.accent)
        else CategoryGlyph(glyph,Modifier.size(20.dp),t.accent)
        YText(label,12,color=t.accent)
    }
}

private fun openContact(vm:AppViewModel,version:PlaceRevision,context:Context,key:String){
    var intent:Intent?=null
    vm.execute({openExternal(context,vm,requireNotNull(intent))}){
        val selection=OutboundSelection(Use.VIEWER,version.id,setOf(key),setOf(key),targetService=key)
        val value=vm.travel.project(version,selection).fields.single().value.trim()
        intent=if(key=="phone")Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",value,null)) else {
            val uri=Uri.parse(if("://" in value)value else "https://$value")
            require(uri.scheme in setOf("https","http") && !uri.host.isNullOrBlank()){"请核对网址 / URLを確認してください"}
            Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE)
        }
    }
}

@Composable internal fun placeCategory(raw:String)=when(raw){
    "store"->word("商店","店舗")
    "train_station"->word("车站","駅")
    "tourist_attraction"->word("景点","観光地")
    "convenience_store"->word("便利店","コンビニ")
    "supermarket"->word("超市","スーパー")
    "restaurant"->word("餐厅","レストラン")
    "cafe"->word("咖啡","カフェ")
    "drugstore"->word("药妆","ドラッグストア")
    "shopping_mall"->word("购物","モール")
    "parking"->word("停车场","駐車場")
    "public_bathroom"->word("厕所","トイレ")
    else->raw
}

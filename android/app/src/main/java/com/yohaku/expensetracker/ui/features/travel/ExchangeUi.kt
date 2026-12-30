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

internal fun ProjectedField.labelWithSource()=if(attribution in setOf("OWNER","USER"))displayValue()else displayValue()+" · "+attribution
internal fun <T> Set<T>.toggle(item:T,selected:Boolean)=if(selected)this+item else this-item
@Composable internal fun Fold(title:String,count:Int?=null,open:Boolean=false,tag:String?=null,content:@Composable ColumnScope.()->Unit){
    var visible by remember{mutableStateOf(open)}
    TravelGroup{
        YListRow(title,modifier=if(tag==null)Modifier else Modifier.testTag(tag),value=listOfNotNull(count?.toString(),if(visible)"−" else "+").joinToString("  "),onClick={visible=!visible})
        if(visible)content()
    }
}

@Composable internal fun SaveProduct(vm:AppViewModel,file:File,mime:String,title:String,tag:String="export-save",suggestedName:String=file.name,afterSave:suspend ()->Unit={}){
    val context=LocalContext.current
    val b=vm
    var saved by remember(file){mutableStateOf(false)}
    val launcher=rememberLauncherForActivityResult(CreateDocument(mime)){uri->
        if(uri!=null)b.execute({saved=true}){
            requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use{out->file.inputStream().use{it.copyTo(out)}}
            afterSave()
        }
    }
    YButton(if(saved)word("再次保存","もう一度保存")else title,{launcher.launch(suggestedName)},Modifier.testTag(tag),primary=true)
    if(saved)Flag(word("已保存","保存しました"))
}

@Composable internal fun PlanUi.ExchangeMenu(){
    TravelPage(travelText(R.string.travel_exchange),close){
        val look=LocalYohaku.current
        TravelGroup{
            TripArt(if(look.id=="magazine")"FLIGHT" else "STAY",Modifier.fillMaxWidth().height(if(look.id=="objects")118.dp else 142.dp))
            YText(s.activities.single{it.id==t.activityId}.name,22,bold=true)
            YText(t.reviewedStart+"  —  "+t.reviewedEnd,14,number=true)
        }
        TravelSection("01",word("阅读与打印","閲覧と印刷"))
        TravelGroup{
            listOf("group" to word("同行人行程单","同行者用の日程表"),"guide" to word("个人手册","旅のしおり"),
                "review" to word("旅行回顾","旅の振り返り")).forEach{(k,v)->
                YListRow(v,Modifier.testTag("product-$k"),onClick={show("product",k)})
            }
        }
        TravelSection("02",word("继续编辑","編集を続ける"))
        TravelGroup{
            YListRow(travelText(R.string.travel_package),Modifier.testTag("trip-package"),value=".yohaku-trip",onClick={show("package")})
            YListRow(travelText(R.string.travel_import),onClick={show("files")})
            YListRow(travelText(R.string.travel_cloud),Modifier.testTag("exchange-cloud"),onClick={show("travel-cloud")})
            YListRow(travelText(R.string.travel_history),onClick={show("exchange-history")})
        }
    }
}

@Composable internal fun PlaceScope(repo:TravelRepository,versions:List<PlaceRevision>,scope:TripScope,use:Use,edit:(TripScope)->Unit){
    if(versions.isEmpty())return
    val values by produceState<Map<PlaceRevision,List<ProjectedField>>>(emptyMap(),versions,use){
        value=versions.associateWith{repo.project(it,OutboundSelection(use,it.id,allPlaceFields,allPlaceFields,true)).fields}
    }
    val masks=values.mapValues{(r,list)->scope.mask(r,list,use)}
    val unnamed=masks.values.count{"name" !in it&&"localName" !in it}
    if(masks.isNotEmpty())YText(word("有名称 ${masks.size-unnamed} · 匿名 $unnamed","名称あり ${masks.size-unnamed} · 匿名 $unnamed"),13,Modifier.testTag("place-summary"))
    Fold(word("地点资料","場所の情報"),masks.values.sumOf{it.size},tag="places-fold"){
        val bulk=listOf("name" to word("名称","名称"),"coordinates" to word("坐标","位置"))
        for((path,label) in bulk){
            val available=values.filterValues{list->list.any{it.path==path&&(it.origin!="GOOGLE_PLACES"||scope.risk)}}
            if(available.isNotEmpty())YToggle(label+" · "+available.size,available.keys.all{path in masks.getValue(it)},{on->
                edit(scope.copy(fields=scope.fields+available.keys.associate{it.id to masks.getValue(it).toggle(path,on)}))
            },Modifier.testTag("bulk-"+path))
        }
        if(values.values.flatten().any{it.origin=="GOOGLE_PLACES"}){
            YToggle(word("本次使用 Google 资料，已核对署名与存储、分发条款风险","Google の情報を使用。帰属表示と保存・配布の規約上のリスクを確認"),
                scope.risk,{on->
                    val google=values.map{(r,list)->
                        val keys=list.filter{it.origin=="GOOGLE_PLACES"}.map{it.path}.toSet()
                        val prior=masks.getValue(r)
                        r.id to if(on&&use!=Use.CLOUD)prior+(keys intersect setOf("name","localName"))else prior-keys
                    }.toMap()
                    edit(scope.copy(risk=on,fields=scope.fields+google))
                },Modifier.testTag("places-risk"))
        }
        for((r,list) in values){
            val selected=masks.getValue(r)
            Fold(r.fields.name+" · v"+r.seq,selected.size){
                list.forEach{f->
                    val google=f.origin=="GOOGLE_PLACES"
                    if(!google||scope.risk)YToggle(f.displayValue()+(if(google)" · "+f.attribution else ""),f.path in selected,{
                        edit(scope.copy(fields=scope.fields+(r.id to selected.toggle(f.path,it))))})
                    else YText(f.displayValue()+" · "+f.attribution,13,color=LocalYohaku.current.muted)
                }
            }
        }
    }
}
@Composable internal fun AssetScope(assets:List<Asset>,scope:TripScope,edit:(TripScope)->Unit){
    if(assets.isEmpty())return
    Fold(word("照片与原件","写真と原本"),scope.assets.size){
        if(assets.any{it.origin=="GOOGLE_PLACES"}&&!scope.risk)YToggle(word("已核对 Google 署名及分发条款风险","Google の帰属表示と配布規約上のリスクを確認"),false,{edit(scope.copy(risk=it))})
        assets.forEach{a->
            YToggle(a.originalName.ifBlank{a.text.orEmpty().take(60)}+" · "+a.date.orEmpty(),a.id in scope.assets,{
                edit(scope.copy(assets=scope.assets.toggle(a.id,it),originalsConfirmed=false))})
            if(a.origin=="GOOGLE_PLACES")YText(a.attribution,13)
        }
        if(scope.assets.isNotEmpty())YToggle(word("我有权提供所选原件，已检查票码、个人信息及元数据","選んだ原本の提供権限・チケットコード・個人情報・メタデータを確認"),
            scope.originalsConfirmed,{edit(scope.copy(originalsConfirmed=it))})
    }
}
@Composable internal fun PrivateFields(selected:List<Itinerary>,scope:TripScope,edit:(TripScope)->Unit){
        val notes=selected.flatMap{plan->plan.nodes.map{Triple(it.id,it.title,it.note)}+plan.days.map{Triple(it.date,it.date,it.note)}+
            plan.orders.map{Triple(it.id,it.title,listOfNotNull(it.note,it.detail,it.terms,it.stay?.breakfast,it.stay?.late,it.stay?.storage).filter{v->v.isNotBlank()}.joinToString(" · "))}+plan.tickets.map{Triple(it.id,it.name,it.instructions)}+plan.moves.map{Triple(it.id,it.date.orEmpty(),it.summary)}}.filter{it.third.isNotBlank()}.distinctBy{it.first}
        if(notes.isNotEmpty())Fold(word("私人备注","個人メモ"),scope.notes.size){
            notes.forEach{(id,title,note)->YToggle("$title · $note",id in scope.notes,{edit(scope.copy(notes=scope.notes.toggle(id,it)))})}
        }
        val orders=selected.flatMap{plan->plan.orders.map{it.id to it.title}+plan.tickets.map{it.id to it.name}}.distinct()
        if(orders.isNotEmpty())Fold(word("预约号、地址与票券详情","予約番号・住所・チケット詳細"),scope.references.size){
            orders.forEach{(id,title)->YToggle(title,id in scope.references,{edit(scope.copy(references=scope.references.toggle(id,it)))})}
        }
}

@Composable internal fun PlanUi.PackageExport(){
    val context=LocalContext.current
    var scope by remember(t){mutableStateOf(TripScope())}
    val busy by vm.busy.collectAsStateWithLifecycle()
    var output by remember(t,scope){mutableStateOf<Pair<File,TripPackage>?>(null)}
    val selected by produceState(listOf(p),t,scope.versions){value=listOf(p)+scope.versions.map{vm.travel.version(t,it)}}
    val revisions by produceState<List<PlaceRevision>>(emptyList(),selected){value=vm.travel.locations(t,selected)}
    TravelDraft(travelText(R.string.travel_package),scope!=TripScope()&&output==null,busy,close){
        val name=s.activities.single{it.id==t.activityId}.name
        TravelGroup{
            YText(name,21,bold=true)
            YText(t.reviewedStart+" — "+t.reviewedEnd+" · R"+t.planRev)
            YText(word("${p.days.size} 天  ·  ${p.nodes.count{!it.system}} 站  ·  ${p.orders.size} 笔预订",
                "${p.days.size} 日  ·  ${p.nodes.count{!it.system}} 件の予定  ·  予約 ${p.orders.size} 件"))
        }
        Fold(word("方案与历史版本","別プランと履歴"),1+scope.versions.size){
            Flag(word("当前行程","現在の旅程"))
            state.versions.forEach{v->YToggle(v.name.ifBlank{v.reason}+" · R"+v.revision,v.id in scope.versions,{
                scope=scope.copy(versions=scope.versions.toggle(v.id,it),fields=emptyMap(),notes=emptySet(),references=emptySet())})}
        }
        PlaceScope(vm.travel,revisions,scope,Use.TRIP){scope=it}
        PrivateFields(selected,scope){scope=it}
        AssetScope(assets.filter{a->a.activityId==t.activityId||revisions.any{it.placeId==a.placeId}},scope){scope=it}
        output?.let{(file,pkg)->
            TravelSection("02",word("导出预览","書き出しの確認"))
            FactRow(word("备注","メモ"),scope.notes.size.toString())
            FactRow(word("预约详情","予約詳細"),scope.references.size.toString())
            FactRow(word("清单","リスト"),pkg.header.prep.items.size.toString())
            FactRow(word("匿名站点","匿名の予定"),pkg.work.nodes.count{it.revision!=null&&it.title==anonymousTitle(it.revision)}.toString())
            FactRow(word("版本","版"),pkg.versions.size.toString())
            FactRow(word("原件","原本"),pkg.assets.size.toString())
            FactRow(word("文件大小","サイズ"),android.text.format.Formatter.formatFileSize(context,file.length()))
            pkg.header.budgetMinor?.let{FactRow(word("预算","予算"),TravelPrice(it,pkg.header.currency).display())}
            pkg.assets.forEach{YText(it.name+" · "+android.text.format.Formatter.formatFileSize(context,it.bytes))}
            pkg.header.places.flatMap{it.fields}.forEach{YText(it.labelWithSource())}
            YText(word("文件未加密，交给他人后无法收回。","ファイルは暗号化されません。渡した後は回収できません。"))
            val coordinates=pkg.header.places.count{v->v.fields.any{it.path=="coordinates"}}
            var agreed by remember(file){mutableStateOf(false)}
            if(coordinates>0)YToggle(word("同意携带 $coordinates 处坐标","位置情報 $coordinates 件を含める"),agreed,{agreed=it},Modifier.testTag("trip-coordinates"))
            if(coordinates==0||agreed)SaveProduct(vm,file,TripArchive.MIME,word("保存文件","ファイルを保存"),
                suggestedName=pkg.header.name.replace('/','_').replace('\\','_').take(60)+".yohaku-trip"){vm.travel.recordExport(t,pkg)}
        }?:SheetDock{
            YButton(word("预览旅行包","内容を確認"),{
                val file=File(TravelCopies(context.cacheDir).preview(t),"journey.yohaku-trip")
                vm.execute{output=file to vm.travel.writeTrip(t,scope,file,rememberExport=false)}
            },Modifier.testTag("package-preview"),primary=true,enabled=!busy&&(scope.assets.isEmpty()||scope.originalsConfirmed))
        }
    }
}

@Composable internal fun ExchangeHistory(vm:AppViewModel,b:String,trip:String?,close:()->Unit){
    val rows by remember(b){vm.travel.exchanges(b)}.collectAsStateWithLifecycle(emptyList())
    var all by remember{mutableStateOf(trip==null)}
    var undo by remember{mutableStateOf<ExchangeRow?>(null)}
    TravelPage(travelText(R.string.travel_history),close){
        if(trip!=null)YToggle(word("全部旅行","すべての旅"),all,{all=it})
        val visible=rows.filter{(all||it.target==trip)&&it.state in setOf("APPLIED","UNDONE")}
        if(visible.isEmpty()){
            TripArt("STAY",Modifier.fillMaxWidth().height(140.dp))
            YText(word("暂无导入记录","読み込み履歴はありません"))
        }
        visible.forEach{row->TravelGroup{
            YText(row.title,17,bold=true)
            YText(Instant.ofEpochMilli(row.at).atZone(ZoneId.systemDefault()).toLocalDateTime().toString().take(16).replace('T',' '))
            if(row.state=="UNDONE")Flag(word("已撤销","取り消し済み"))
            else{
                Fold(word("本批行程","今回の日程")){
                    row.batch().after.plan.nodes.filterNot{it.system}.forEach{YText(it.date+" · "+it.time.orEmpty()+" "+it.title)}
                }
                YLink(word("撤销本批","今回の変更を取り消す"),{undo=row},danger=true)
            }
        }}
    }
    undo?.let{r->YSheet(word("撤销导入？","読み込みを取り消しますか？"),{undo=null},danger=true){
        val batch=remember(r){r.batch()}
        YText(if(batch.attached)word("将移除本批开启的旅行计划和独占原件，保留原活动、预算、消费与朋友往来。已发送的文件无法收回。","今回追加した旅と専用の原本を削除し、元のシーン・予算・支出・友達との記録を保持します。送信済みファイルは回収できません。")
            else if(batch.created)word("将删除本批新建的活动、旅行和独占原件。已发送的文件无法收回。","今回作成したシーン、旅、専用の原本を削除します。送信済みファイルは回収できません。")
            else word("恢复本批修改，删除本批新增项目与独占原件。已发送的文件无法收回。","今回の変更を元に戻し、追加した予定と専用原本を削除します。送信済みファイルは回収できません。"))
        YButton(word("确认撤销","取り消す"),{vm.execute({undo=null}){vm.travel.undoExchange(r)}},danger=true)
    }}
}

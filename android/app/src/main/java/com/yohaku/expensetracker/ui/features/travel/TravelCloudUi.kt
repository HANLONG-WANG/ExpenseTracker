package com.yohaku.expensetracker.ui.features.travel

import android.content.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.*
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

@Composable internal fun TravelDesk(vm:AppViewModel,book:String,target:Trip?,close:()->Unit,focus:String?=null){
    val context=LocalContext.current
    val cloud=vm.cloud
    var review by remember(book){mutableStateOf<CloudTaskView?>(null)}
    val jobs=if(cloud==null)emptyList()else remember(book){cloud.tasks(book)}.collectAsStateWithLifecycle(emptyList()).value
    var all by remember{mutableStateOf(target==null)}
    var compose by remember{mutableStateOf(false)}
    var supplement by remember{mutableStateOf<String?>(null)}
    var history by remember{mutableStateOf(false)}
    var result by remember{mutableStateOf<TravelResultRow?>(null)}
    var draft by remember{mutableStateOf<TravelUpload?>(null)}
    var remove by remember{mutableStateOf<TravelUpload?>(null)}
    val local=remember(book){TravelDrafts(context,book)}
    var reload by remember{mutableIntStateOf(0)}
    val drafts by produceState<Map<String,Result<TravelUpload>>>(emptyMap(),reload){
        value=withContext(Dispatchers.IO){local.entries()}
    }
    val staged=drafts.values.mapNotNull{it.getOrNull()}
    var damaged by remember{mutableStateOf<String?>(null)}
    damaged?.let{id->DangerSheet(word("删除损坏草稿","破損した下書きを削除"),word("将永久删除这份草稿与暂存副本。","この下書きと保留中のコピーを完全に削除します。"),{damaged=null}){
        vm.execute({damaged=null;reload++}){local.discard(id)}
    }}
    val tasks=jobs.filter{it.task.purpose=="travel"}.sortedByDescending{it.task.localId==focus}
    TravelPage(travelText(R.string.travel_cloud),close){
        TravelGroup{
            YButton(word("发起办理","新しい依頼"),{compose=true},Modifier.testTag("travel-new-task"),primary=true)
            YLink(travelText(R.string.travel_history),{history=true})
        }
        if(target!=null)YToggle(word("全部旅行","すべての旅"),all,{all=it})
        val pending=staged.filter{all||it.context.trip?.tripUuid==target?.tripUuid}
        if(pending.isNotEmpty())TravelSection("01",word("本机暂存","端末に保留"))
        drafts.filterValues{it.isFailure}.keys.forEach{id->
            YLink(word("草稿损坏 · 删除","下書きが破損 · 削除")+" "+id.take(6),{damaged=id},danger=true)
        }
        pending.forEach{item->
            TravelGroup{
                YListRow(item.title,note=item.context.trip?.name.orEmpty(),onClick={draft=item})
                YLink(word("删除草稿","下書きを削除"),{remove=item},danger=true)
            }
        }
        for(job in tasks)key(job.task.localId){
            val id=job.task.localId
            val visible by produceState<Boolean?>(null,id,all){value=all||vm.repository.db.exchangeDao().latest(id)?.target==target?.tripUuid}
            if(visible==true&&cloud!=null){
                val saved by remember(id){cloud.travelResults(id)}.collectAsStateWithLifecycle(emptyList())
                TravelGroup{
                    YText(job.task.title,18,bold=true)
                    FactRow(job.phase.label(),"${job.transfers.count{it.fileId!=null}} / ${job.transfers.size}")
                    job.latestEventMessages.firstOrNull()?.let{YText(it)}
                    job.task.lastError?.let{YText(errorReason(it,LocalLanguage.current)?:it)}
                    WholeChoices(Modifier.fillMaxWidth(),8.dp){
                        if(job.task.taskId!=null)YLink(word("刷新","更新"),{vm.execute{cloud.refresh(id)}})
                        if(job.task.reviewUpload)YLink(word("核对上传","送信内容を確認"),{review=job},Modifier.testTag("travel-retry-$id"))
                        else if(job.phase==CloudPhase.BLOCKED&&!job.task.missing)YLink(word("继续传输","転送を再開"),{vm.execute{cloud.retryTransfer(job)}})
                        if(job.phase==CloudPhase.NEEDS_INFO)YLink(word("补件","資料を追加"),{supplement=id;compose=true})
                        if(job.claimable!=null&&job.phase!=CloudPhase.IMPORTED)YButton(word("领取结果","結果を受け取る"),{
                            vm.execute{result=cloud.receiveTravel(cloud.claim(id))}
                        },primary=true)
                    }
                    saved.forEach{row->YListRow(row.answer().summary,Modifier.testTag("travel-result-"+row.resultId),value="v"+row.version,onClick={result=row})}
                }
            }
        }
        if(tasks.isEmpty()&&drafts.isEmpty()){
            TripArt("FLIGHT",Modifier.fillMaxWidth().height(158.dp))
            YText(word("暂无办理任务","依頼はありません"))
        }
    }
    if(cloud!=null)review?.let{TransferReview(vm,cloud,it){review=null}}
    if(compose)TravelComposer(vm,book,target,FileTarget(book,target?.activityId,tripUuid=target?.tripUuid),
        supplement=supplement,back={compose=false;supplement=null}){compose=false;supplement=null;reload++}
    if(history)ExchangeHistory(vm,book,target?.tripUuid){history=false}
    draft?.let{item->ReviewUpload(vm,item,true,{draft=null}){draft=null;reload++}}
    remove?.let{item->DangerSheet(word("删除草稿","下書きを削除"),word("将永久删除本机暂存的要求与资料副本。","保留中の依頼と資料のコピーを完全に削除します。"),{remove=null}){
        vm.execute({remove=null;reload++}){local.remove(item)}
    }}
    result?.let{TravelClaimPage(vm,it){result=null}}
}

internal data class CloudSeed(val days:Set<String> = emptySet(),val stops:Set<String> = emptySet(),
    val versions:Set<String> = emptySet(),val proofPage:Int?=null)

internal fun Itinerary.cloudSeed(selected:Set<String>):CloudSeed{
    val rows=nodes.filter{it.id in selected&&!it.system}
    return CloudSeed(rows.map{it.date}.toSet(),rows.map{it.id}.toSet())
}

/** Open above the source page. No pop, navigation reset or commit of the parent's draft. */
@Composable internal fun CloudStart(vm:AppViewModel,trip:Trip?,initial:FileTarget,tag:String,
    seed:CloudSeed=CloudSeed(),asset:Asset?=null,buttonEnabled:Boolean?=null){
    var active by remember{mutableStateOf(false)}
    var file by remember{mutableStateOf<Incoming?>(null)}
    val title=if(asset==null)travelText(R.string.travel_cloud)else word("用原件办理","原本を使って依頼")
    fun start(){
        if(asset==null)active=true
        else vm.execute({active=true}){
            require(asset.origin=="MATERIAL"&&asset.bookId==initial.bookId)
            val blob=asset.fileId?.let{requireNotNull(vm.repository.dao.file(initial.bookId,it))}
            file=Incoming(newKey(),listOfNotNull(blob?.let{IncomingFile(asset.originalName,asset.mime,
                vm.repository.mediaFile(it),it.size,it.checksum)}),asset.text)
        }
    }
    if(buttonEnabled==null)YLink(title,::start,Modifier.testTag(tag))
    else YButton(title,::start,Modifier.testTag(tag),enabled=buttonEnabled,compact=true)
    if(active){
        val selection=remember{seed}
        val start=remember{initial}
        val current=remember{trip}
        val close={active=false;file=null}
        TravelComposer(vm,start.bookId,current,start,file,seed=selection,back=close,done=close)
    }
}

@Composable private fun goalLabel(goal:String,closed:Boolean=false)=when(goal){
    "PLAN"->word("行程规划","旅程の計画")
    "ORDER"->word("订单与票据","予約・チケット")
    "PLACE"->word("地点收藏","場所の保存")
    "ROUTE"->word("一段交通","経路")
    "LIBRARY"->word("只存个人地点库","個人ライブラリのみに保存")
    "trip.setEnabled"->if(closed)word("重开旅行","旅を再開")else travelActionLabel(goal)
    else->travelActionLabel(goal)
}

@Composable private fun resultLabel(mode:String)=when(mode){
    "ANSWER"->word("只读检查","確認のみ")
    "PACKAGE"->word("修改旅行包","旅行ファイルの修正")
    else->word("可编辑草案","編集可能な案")
}

@Composable private fun requestHint(goal:String,mode:String)=when(goal){
    "PLAN"->when(mode){
        "ANSWER"->word("要核对的时间或行程冲突","確認したい時間や予定の重複")
        "PACKAGE"->word("要修改的日期和安排","変更する日付と予定")
        else->word("目的地、日期和行程偏好","行き先・日程・希望する過ごし方")
    }
    "ORDER"->if(mode=="ANSWER")word("要核对的订单和票面信息","確認したい予約や券面の情報")
        else word("要整理的预订、票券或凭证","整理したい予約・チケット・証明書")
    "ROUTE"->if(mode=="ANSWER")word("要核对的班次或换乘","確認したい便や乗り換え")
        else word("出发时间和交通偏好","出発時刻と希望の移動手段")
    "LIBRARY","PLACE"->if(mode=="ANSWER")word("要核对的地点资料","確認したい場所の情報")
        else if(goal=="LIBRARY")word("要入库的地点和分组","ライブラリに追加する場所とグループ")
        else word("要收藏的地点和城市","保存したい場所と都市")
    "trip.setEnabled"->word("要开启或暂停的旅行","再開または停止する旅")
    "trip.reschedule"->word("新的出发和返程日期","変更後の出発日と帰着日")
    "trip.settings"->word("预算口径、出发时间或交通偏好","予算の基準・出発時刻・移動手段")
    "member.save"->word("新增同行人数","追加する同行者の人数")
    "visit.set"->word("到访的站点和时间","訪れた場所と到着時刻")
    "checkItem.complete"->word("已完成的事项或装包数量","完了した項目や荷造り済みの数量")
    "version.save","alternative.save"->word("版本或备选方案名称","版または別プランの名前")
    "version.restore","alternative.apply"->word("要采用的版本和日期","適用する版と日付")
    "payment.link"->word("付款对应的费用和金额","支払いに対応する費用と金額")
    "payment.unlink"->word("要解除关联的付款","関連付けを解除する支払い")
    "refund.allocate"->word("退款金额和分配方式","返金額と配分方法")
    "companion.save"->word("同行人自付的项目和金额","同行者が支払った項目と金額")
    "fund.link"->word("预留资金对应的费用","確保した金額に対応する費用")
    else->word("希望办理的具体内容","依頼する内容")
}

@Composable private fun GoalPicker(goal:String,options:List<Pair<String,String>>,change:(String)->Unit){
    var open by rememberSaveable{mutableStateOf(false)}
    YSelectTrigger(word("办理内容","依頼内容"),open,{open=!open}){
        YText(options.first{it.first==goal}.second)
    }
    if(open){
        val (individual,common)=options.partition{it.first in TravelRegistry.individual}
        val choose:(String)->Unit={change(it);open=false}
        common.forEach{(id,label)->YRadioRow(label,id==goal,{choose(id)})}
        if(individual.isNotEmpty())Fold(word("单项办理","個別の操作"),open=goal in TravelRegistry.individual){
            individual.forEach{(id,label)->YRadioRow(label,id==goal,{choose(id)})}
        }
    }
}

@Composable internal fun TravelComposer(vm:AppViewModel,book:String,target:Trip?,initial:FileTarget,
    input:Incoming?=null,supplement:String?=null,seed:CloudSeed=CloudSeed(),back:()->Unit,done:()->Unit){
    val context=LocalContext.current
    val language=LocalLanguage.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    // "All trips" can open a supplement for a different trip than the current page.
    val directory by produceState<File?>(null,book,target?.tripUuid,supplement){
        val owner=if(supplement==null)target?.tripUuid else vm.repository.db.exchangeDao().latest(supplement)?.target
        value=TravelCopies(context.cacheDir).preview(book,owner)
    }
    val dir=directory?:return
    val trip by produceState<PlanState?>(null,target){if(target?.enabled==true)value=vm.travel.state(book,target.activityId)}
    val graph by produceState<BookSnapshot?>(null,book){value=vm.repository.snapshot(vm.repository.dao.book(book)!!).first()}
    val assets by remember(target){vm.travel.places.assets(book,target?.activityId)}.collectAsStateWithLifecycle(emptyList())
    val initialGoal=when{
        target?.enabled==false->"trip.setEnabled"
        initial.kind=="PLACE"->if(target==null)"LIBRARY" else "PLACE"
        initial.kind=="ROUTE"&&target!=null->"ROUTE"
        initial.kind in setOf("TICKET","ORDER")->"ORDER"
        else->"PLAN"
    }
    var goal by remember{mutableStateOf(initialGoal)}
    val initialMode=if(initial.kind=="PACKAGE"&&initialGoal=="PLAN"&&target!=null)"PACKAGE" else "PLAN"
    var mode by remember{mutableStateOf(initialMode)}
    val taskName=goalLabel(goal,target?.enabled==false)
    val tripName=target?.let{graph?.activities?.find{it.id==target.activityId}?.name}
    val purpose=if(mode=="PLAN")taskName else resultLabel(mode)+" · "+taskName
    val titleDefault=if(supplement!=null)word("补充资料","追加資料") else
        listOfNotNull(tripName,purpose).joinToString(" · ").takeIf{it.length<=150}?:purpose
    var title by remember{mutableStateOf("")}
    var request by remember{mutableStateOf("")}
    var pasted by remember{mutableStateOf(input?.text.orEmpty())}
    var scope by remember{mutableStateOf(TripScope())}
    val selectedVersions by produceState<List<Itinerary>>(emptyList(),trip,scope.versions){
        if(target!=null&&trip!=null)value=listOf(trip!!.plan)+scope.versions.map{vm.travel.version(target,it)}
    }
    var places by remember{mutableStateOf(seed.versions)}
    val locations by produceState<List<PlaceRevision>>(emptyList(),selectedVersions,goal,book,places){
        // Keep a deliberately chosen historical revision visible even after leaving PACKAGE.
        val candidates=when{
            supplement!=null->emptyList()
            target!=null&&selectedVersions.isNotEmpty()->vm.travel.locations(target,selectedVersions)
            target==null&&goal=="LIBRARY"->vm.travel.libraryVersions(book,false)
            else->emptyList()
        }
        value=candidates+((seed.versions+places)-candidates.map{it.id}.toSet()).chunked(400).flatMap{vm.travel.places.pinned(book,it)}
    }
    val initialDays=seed.days+setOfNotNull(initial.date)
    val initialStops=seed.stops+setOfNotNull(initial.from,initial.to)
    val initialOrders=if(initialGoal=="ORDER")setOfNotNull(initial.order) else emptySet()
    var days by remember{mutableStateOf(initialDays)}
    var stops by remember{mutableStateOf(initialStops)}
    var orderIds by remember{mutableStateOf(initialOrders)}
    var events by remember{mutableStateOf(emptySet<String>())}
    var authorized by remember{mutableStateOf(emptySet<String>())}
    var from by remember{mutableStateOf(initial.from)}
    var to by remember{mutableStateOf(initial.to)}
    var pages by remember{mutableStateOf<List<SourcePage>>(emptyList())}
    var skipped by remember{mutableStateOf(setOf<Pair<File,Int?>>())}
    var focus by remember{mutableStateOf<Int?>(null)}
    var review by remember{mutableStateOf<TravelUpload?>(null)}
    var ready by remember{mutableStateOf(input==null)}
    LaunchedEffect(input){
        if(input!=null)vm.execute({ready=true}){
            pages=input.files.flatMap{it.pages()}
            // Only the displayed PDF page starts selected, never the rest of the ticket file.
            if(seed.proofPage!=null)skipped=pages.filter{it.input.mime=="application/pdf"&&it.index!=seed.proofPage}
                .map{it.input.path to it.index}.toSet()
        }
    }
    val files=rememberLauncherForActivityResult(OpenMultipleDocuments()){uris->
        if(uris.isNotEmpty())vm.execute{
            require(uris.all{it.scheme=="content"&&it.authority!=context.packageName+".files"})
            val incoming=stageIncoming(dir,newKey(),uris.map{mediaSource(context,it)})
            require(!incoming.backup&&incoming.packages.isEmpty()){"请从导入入口打开余量文件 / 余量ファイルは読み込み画面から開いてください"}
            pages=pages+incoming.files.flatMap{it.pages()}
        }
    }
    val special=goal in TravelRegistry.individual
    val goalIds=if(target?.enabled==false)listOf("trip.setEnabled") else
        listOf("PLAN","ORDER","PLACE") + if(target!=null)listOf("ROUTE")+TravelRegistry.individual else listOf("LIBRARY")
    val goals=goalIds.map{it to goalLabel(it,target?.enabled==false)}
    val selected=pages.filter{it.input.path to it.index !in skipped}
    val value=review
    if(value!=null){
        ReviewUpload(vm,value,false,{review=null},done)
        return
    }
    val plan=trip?.plan
    val used=plan?.nodes.orEmpty().filter{it.id in stops&&it.date in days}.mapNotNull{it.revision}.toSet()+
        plan?.orders.orEmpty().filter{it.id in orderIds}.flatMap{it.cloudVersions()}
    val visible=used+places
    val caption=if(supplement==null)travelText(R.string.travel_cloud)else titleDefault
    TravelDraft(caption,title.isNotBlank()||request.isNotBlank()||pasted!=input?.text.orEmpty()||pages.any{it.input !in input?.files.orEmpty()}||
        days!=initialDays||stops!=initialStops||orderIds!=initialOrders||goal!=initialGoal||mode!=initialMode||
        places!=seed.versions||scope!=TripScope()||events.isNotEmpty()||authorized.isNotEmpty(),busy,back){
        if(supplement==null){
            if(goals.size==1)FactRow(word("办理内容","依頼内容"),taskName)
            else GoalPicker(goal,goals){next->
                if(next!=goal){
                    if(next=="ROUTE"||goal=="ROUTE"||next in TravelRegistry.individual){days=emptySet();stops=emptySet();from=null;to=null}
                    if(next=="ROUTE"||next in TravelRegistry.individual||target==null)places=emptySet()
                    goal=next
                    if(next in TravelRegistry.individual||mode=="PACKAGE")mode="PLAN"
                    orderIds=emptySet();authorized=emptySet();events=emptySet()
                    scope=TripScope(fields=scope.fields.filterKeys{it in visible},risk=scope.risk&&visible.isNotEmpty())
                }
            }
            val modes=if(target!=null&&goal=="PLAN")listOf("PLAN","ANSWER","PACKAGE")else listOf("PLAN","ANSWER")
            if(!special)TravelChoice(word("回件","結果"),mode,modes.map{it to resultLabel(it)}){next->
                    if(mode!=next){
                        mode=next
                        // Keep explicit exclusions across modes. Never carry a prior package's originals or notes.
                        scope=TripScope(fields=scope.fields.filterKeys{it in visible},risk=scope.risk)
                    }
                }
            YField(word("任务名称","依頼名"),title,{title=it},placeholder=titleDefault)
            YField(word("要求","依頼内容"),request,{request=it},multiline=true,inputTag="travel-request",minLines=2,placeholder=requestHint(goal,mode))
            if(plan!=null&&target!=null){
                TravelSection("01",word("授权范围","許可する範囲"))
                if(mode=="PACKAGE")YText(word("整包包含全程安排、预订、估价和清单。仅所选日期和未锁定站点可调整。","全日程・予約・見積もり・リストを送ります。変更できるのは選択した日と未固定の予定だけです。"))
                if(goal=="ROUTE"){
                    val pairs=plan.days.flatMap{plan.stops(it.date).pairs()}
                    TravelChoice(word("区间","区間"),to.orEmpty(),pairs.map{(a,b)->b.id to (a.date+" · "+a.title+" → "+b.title)}){key->
                        val pair=pairs.single{it.second.id==key}
                        from=pair.first.id;to=key;days=setOf(pair.first.date);stops=setOf(pair.first.id,key)
                    }
                }else Fold(word("日期与站点","日付と予定"),days.size,goal in setOf("PLAN","ORDER")){
                    for(day in plan.days){
                        val ids=plan.stops(day.date).filterNot{it.system}.map{it.id}.toSet()
                        YToggle(day.date,day.date in days,{on->
                            days=days.toggle(day.date,on)
                            // Choosing a destination day for saved places grants no existing stops.
                            stops=if(!on)stops-ids else if(places.isEmpty())stops+ids else stops
                        },Modifier.testTag("travel-day-"+day.date))
                        if(day.date in days)for(n in plan.stops(day.date).filterNot{it.system})YToggle(n.title,n.id in stops,{stops=stops.toggle(n.id,it)},Modifier.testTag("travel-stop-"+n.id))
                    }
                }
                if(goal=="ORDER"&&plan.orders.isNotEmpty())Fold(word("已有订单","既存の予約"),orderIds.size,true){
                    for(o in plan.orders.filter{it.state!="CANCELLED"})YToggle(o.title+" · "+o.date.orEmpty(),o.id in orderIds,{orderIds=orderIds.toggle(o.id,it)},Modifier.testTag("travel-order-"+o.id))
                }
                if(mode=="PACKAGE"){
                    val editions=trip!!.versions
                    if(editions.isNotEmpty())Fold(word("其他版本","ほかの版"),scope.versions.size){
                        editions.forEach{v->YToggle(v.name.ifBlank{v.reason}+" · "+v.revision,v.id in scope.versions,{scope=scope.copy(versions=scope.versions.toggle(v.id,it),notes=emptySet(),references=emptySet())})}
                    }
                    PrivateFields(selectedVersions,scope){scope=it}
                    AssetScope(assets,scope){scope=it}
                }
                val records=graph?.activityExpenses(target.activityId).orEmpty()
                val editPayments=goal in setOf("payment.link","payment.unlink","refund.allocate")
                if(records.isNotEmpty())key(editPayments){Fold(
                    if(editPayments)word("选择付款流水","支払い明細を選択")else word("仅供对照的流水","照合する明細"),events.size,editPayments){
                    records.forEach{e->YToggle(e.date+" · "+TravelPrice(e.amountMinor,e.currency).display(),e.id in events,{events=events.toggle(e.id,it)})}
                }}
                if(special)ActionGrants(goal,trip!!,graph,events,authorized){authorized=it}
            }
            if(!special&&goal!="ROUTE"&&(target!=null||goal=="LIBRARY")){
                val choices=locations.filter{it.id !in used||it.id in places}
                if(choices.isNotEmpty())Fold(if(target==null)word("个人地点库","個人ライブラリ")else word("参考地点","参考にする場所"),
                    places.size,seed.versions.isNotEmpty(),"travel-places"){
                    for(r in choices)YToggle(r.fields.name+" · v"+r.seq,r.id in places,{on->
                        places=places.toggle(r.id,on)
                        if(!on)scope=scope.copy(fields=if(r.id in used)scope.fields+(r.id to emptySet())else scope.fields-r.id)
                    },Modifier.testTag("travel-place-"+r.id))
                }
            }
            val allowed=locations.filter{it.id in visible}
            key(allowed){PlaceScope(vm.travel,allowed,scope,Use.CLOUD){scope=it}}
        }
        TravelSection(if(supplement==null&&plan!=null)"02" else "01",word("资料","資料"))
        if(!ready)YProgress()
        pages.forEachIndexed{i,page->
            val id=page.input.path to page.index
            val enabled=id !in skipped
            TravelGroup{
                val label=page.input.name+(page.index?.let{" · P$it"}?:"")
                YToggle(label,enabled,{skipped=skipped.toggle(id,!it)})
                if(enabled){
                    if(page.index!=null)PageImage(page,360)
                    WholeChoices(Modifier.fillMaxWidth(),6.dp){
                        if(page.index!=null)YLink(word("查看与裁剪","表示・切り抜き"),{focus=i},Modifier.testTag("travel-crop-$i"))
                        if(i>0)YLink(word("上移","上へ"),{pages=pages.toMutableList().apply{add(i-1,removeAt(i))}})
                        if(i<pages.lastIndex)YLink(word("下移","下へ"),{pages=pages.toMutableList().apply{add(i+1,removeAt(i))}})
                        YLink(word("移出","外す"),{pages=pages-page})
                    }
                    TravelChoice(word("用途","用途"),page.purpose,listOf("" to word("同任务","依頼と同じ"))+goals){v->pages=pages.toMutableList().apply{set(i,page.copy(purpose=v))}}
                }
            }
        }
        YButton(word("追加文件","ファイルを追加"),{files.launch(arrayOf("*/*"))})
        YField(word("文字或链接","テキスト・リンク"),pasted,{pasted=it},multiline=true)
        val issue=supplement==null&&when{
            goal=="ROUTE"->from==null||to==null
            goal=="ORDER"&&selected.isNotEmpty()->false
            mode=="PACKAGE"->days.isEmpty()
            target!=null&&mode=="PLAN"&&goal in setOf("PLAN","ORDER")->days.isEmpty()&&orderIds.isEmpty()&&places.isEmpty()
            else->false
        }
        SheetDock{
            YButton(word("核对提交","送信内容を確認"),{
                val chosen=selected
                val localText=pasted
                val checkedScope=scope.copy(fields=scope.fields.filterKeys{it in visible})
                val r=TravelRequest(book,target,title.ifBlank{titleDefault},request.ifBlank{titleDefault},goal,mode,language,days,stops,
                    events,from.takeIf{goal=="ROUTE"},to.takeIf{goal=="ROUTE"},checkedScope,supplement,authorized,orderIds,places)
                vm.execute{
                    val sources=preparePages(chosen,dir).toMutableList()
                    if(localText.isNotBlank()){
                        val file=File(dir,newKey()+".txt").apply{writeText(localText)}
                        sources+=source(file,file.name,"text/plain",i=sources.size)
                    }
                    review=vm.travel.outbound(context,r,sources,dir)
                }
            },Modifier.testTag("travel-inspect"),primary=true,enabled=ready&&!busy&&!issue&&(supplement!=null||target?.enabled!=true||plan!=null)&&
                (supplement!=null||request.isNotBlank())&&(input==null&&supplement==null||selected.isNotEmpty()||pasted.isNotBlank()))
        }
    }
    focus?.let{index->
        val page=pages[index]
        YSheet(word("裁剪副本","コピーを切り抜く"),{focus=null}){
            PageImage(page,1200,true)
            val look=LocalYohaku.current
            val labels=listOf(word("左","左"),word("上","上"),word("右","右"),word("下","下"))
            labels.forEachIndexed{i,label->
                val min=if(i<2)0 else page.crop[i-2]+20
                val max=if(i<2)page.crop[i+2]-20 else 1000
                YText(label+" · "+page.crop[i]/10f+"%")
                androidx.compose.material3.Slider(page.crop[i].toFloat(),{value->
                    val crop=page.crop.toMutableList().apply{set(i,value.toInt())}
                    pages=pages.toMutableList().apply{set(index,page.copy(crop=crop))}
                },Modifier.semantics{contentDescription=label},valueRange=min.toFloat()..max.toFloat(),
                    colors=androidx.compose.material3.SliderDefaults.colors(thumbColor=look.warm,
                        activeTrackColor=look.accent,inactiveTrackColor=look.line))
            }
            YButton(word("完成","完了"),{focus=null},Modifier.testTag("crop-done"),primary=true)
        }
    }
}
@Composable private fun PageImage(page:SourcePage,max:Int,cropping:Boolean=false){
    val bitmap by produceState<Result<android.graphics.Bitmap>?>(null,page,max){
        if(cropping&&value!=null)delay(80)
        value=withContext(Dispatchers.IO){runCatching{page.bitmap(max)}}
    }
    val result=bitmap
    when{
        result==null->YProgress()
        result.isFailure->YText(word("本页无法预览，请检查文件或选区。","このページを表示できません。ファイルと選択範囲を確認してください。"))
        else->Image(result.getOrThrow().asImageBitmap(),page.input.name+" · "+page.index,
            Modifier.fillMaxWidth().height(if(max<500)116.dp else if(cropping)148.dp else 274.dp)
                .then(if(cropping)Modifier.testTag("crop-preview") else Modifier))
    }
}

@Composable internal fun GoogleTextRisk(accepted:Boolean,change:(Boolean)->Unit){
    YToggle(word("同意本次署名使用 Google 地名，接受存储和分发可能违反条款的风险",
        "Google の地名を出典付きで使い、保存・配布が規約に抵触するリスクを了承します"),
        accepted,change,Modifier.testTag("google-text-risk"))
}

@Composable private fun ReviewUpload(vm:AppViewModel,u:TravelUpload,saved:Boolean,back:()->Unit,done:()->Unit){
    val context=LocalContext.current
    val c=u.context
    val drafts=remember{TravelDrafts(context,c.book_id)}
    val cloud=vm.cloud
    val connection=cloud?.connection?.collectAsStateWithLifecycle()?.value
    var accepted by remember(u,connection){mutableStateOf(false)}
    var approved by remember(u,connection){mutableStateOf(emptySet<TravelMention>())}
    var googleAccepted by remember(u,connection){mutableStateOf(false)}
    val reviewed=approved.containsAll(u.mentions)&&(!u.requiresGoogleConsent||googleAccepted)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val visible=if(u.supplement==null)u.files else u.files.filter{it.meta.role=="SOURCE"}
    TravelPage(word("确认发送范围","送信範囲の確認"),back){
        YText(u.title,20,bold=true)
        if(u.supplement==null){
            FactRow(word("办理内容","依頼内容"),goalLabel(c.goal,c.trip?.enabled==false))
            if(c.goal !in TravelRegistry.individual)FactRow(word("回件","結果"),resultLabel(c.mode))
            YText(u.request)
        }
        FactRow(word("发送到","送信先"),connection?.origin?:word("未连接工作台","未接続"))
        if(u.mentions.isNotEmpty()){
            TravelGroup{
                YText(word("文中地点 · 不新增修改权限","文中の場所名・編集権限は追加しません"),16,bold=true)
                val groups=u.mentions.withIndex().groupBy{(_,m)->Triple(m.source,m.index,m.excerpt)}
                for((key,entries) in groups){
                    val source=when(key.first){
                        "file"->word("资料","資料")+" "+key.second
                        "title"->word("任务名称","依頼名")
                        "request"->word("要求","依頼内容")
                        "package"->word("旅行包","旅行ファイル")
                        else->word("旅行资料","旅の情報")
                    }
                    YText(source+" · "+key.third)
                    for((i,mention) in entries){
                        if(mention.credits.isNotEmpty())YText(mention.credits.joinToString(" · "),13)
                        YToggle(word("照发「${mention.name}」","「${mention.name}」を含める"),mention in approved,
                            {approved=approved.toggle(mention,it)},Modifier.testTag("mention-$i"))
                    }
                }
                if(u.requiresGoogleConsent)GoogleTextRisk(googleAccepted){googleAccepted=it}
                YLink(if(saved)word("返回暂存列表","保留一覧に戻る")else word("返回修改或移除资料","戻って編集・除外"),back,Modifier.testTag("mentions-back"))
            }
        }
        if(u.supplement==null)c.trip?.let{trip->
            if(trip.days.isNotEmpty())YText(trip.days.joinToString(" · "))
            YText(trip.name+" · R"+trip.planRev)
            trip.orders.forEach{YText(it.title+" · "+it.date.orEmpty())}
            trip.nodes.forEach{YText(it.date+" "+it.time.orEmpty()+" · "+it.title)}
            trip.fields.forEach{YText(it.labelWithSource())}
        }
        TravelSection("01",word("实际发送","送信する内容")+" · "+android.text.format.Formatter.formatFileSize(context,visible.sumOf{it.meta.bytes}))
        val tripFile=visible.find{it.meta.role=="TRIP"}
        val packageCheck by produceState<Result<TripPackage>?>(null,tripFile){
            if(tripFile!=null)value=withContext(Dispatchers.IO){runCatching{TripArchive.read(tripFile.file,TravelCopies(context.cacheDir).preview(c.book_id,c.trip?.tripUuid))}}
        }
        val generated=visible.filter{it.meta.role=="GENERATED"}
        generated.find{it.meta.name=="yohaku-travel-records-v1.json"}?.let{records->
            val items=remember(records){commandJson.decodeFromString<TravelRecords>(records.file.readText()).records}
            TravelGroup{
                Flag(word("所选流水","選択した明細"))
                for(r in items)FactRow(r.date,TravelPrice(r.minor,r.currency).display())
            }
        }
        if(generated.isNotEmpty())Fold(word("协议与授权清单","仕様と許可一覧"),generated.size){
            for((file,m) in generated){
                if(m.name.contains("records")||m.name.contains("context"))Fold(m.name){YText(file.readText(),12)}
                else YText(m.name+" · "+android.text.format.Formatter.formatFileSize(context,m.bytes),12)
            }
        }
        for((index,item) in visible.filter{it.meta.role!="GENERATED"}.withIndex()){
                val (file,m)=item
                val sourceLabel=if(m.purpose==PLACE_SELECTION)word("所选地点","選択した場所")else if(m.purpose==PLACE_CREDITS)word("地点署名","場所の帰属表示")else m.containerUid?.let{key->
                    val index=visible.mapNotNull{it.meta.containerUid}.distinct().indexOf(key)+1
                    word("资料","資料")+" "+index+" · "+m.name.substringAfterLast('.').uppercase()
                }?:if(m.role=="SOURCE")word("资料","資料")+" "+(index+1)+" · "+m.name.substringAfterLast('.').uppercase()
                else word("旅行包","旅行ファイル")
                YText(sourceLabel+" · "+android.text.format.Formatter.formatFileSize(context,m.bytes))
                if(m.page!=null)YText("P${m.page} → "+m.crop.joinToString(" · "){(it/10f).toString()+"%"})
                if(m.mime=="image/png"){
                    val page=SourcePage(IncomingFile(m.name,m.mime,file,m.bytes,m.sha256),1)
                    PageImage(page,360)
                    Fold(word("放大核对","拡大して確認")){PageImage(page,1200)}
                }
                if(m.purpose==PLACE_SELECTION)remember(u){u.libraryFields()}.forEach{YText(it.labelWithSource())}
                if(m.mime=="text/plain"&&m.bytes<64000)YText(file.readText())
                if(m.role=="TRIP"){
                    if(packageCheck==null)YProgress()
                    if(packageCheck?.isFailure==true)YText(word("旅行包无法通过校验","ファイルを検証できません"))
                    packageCheck?.getOrNull()?.let{pkg->
                        YText(pkg.header.name+" · "+pkg.header.startDate+" — "+pkg.header.endDate)
                        FactRow(word("版本","版"),pkg.versions.size.toString())
                        FactRow(word("预订","予約"),pkg.work.orders.size.toString())
                        FactRow(word("清单","リスト"),pkg.header.prep.items.size.toString())
                        FactRow(word("匿名站点","匿名の予定"),pkg.work.nodes.count{it.revision!=null&&it.title==anonymousTitle(it.revision)}.toString())
                        pkg.assets.forEach{YText(listOfNotNull(it.name,android.text.format.Formatter.formatFileSize(context,it.bytes),
                            it.attribution.takeUnless{a->a in setOf("USER","OWNER")}).joinToString(" · "))}
                        pkg.header.places.flatMap{it.fields}.forEach{YText(it.labelWithSource())}
                    }
                    if(reviewed)SaveProduct(vm,file,TripArchive.MIME,word("另存核对包","確認用ファイルを保存"))
                }
        }
        if(u.supplement==null&&c.goal in TravelRegistry.individual){
            Flag(travelActionLabel(c.goal))
            c.trip?.selection?.let{facts->
                for(v in facts.checks+facts.editions+facts.portions+facts.refunds+facts.reserves+facts.payments)YText(v.title+" "+(v.amount?.let{minor->v.currency?.let{TravelPrice(minor,it).display()}?:minor.toString()}?:""))
                if(facts.members.isNotEmpty())YText(word("匿名人数","匿名の人数")+" · "+facts.members.size)
            }
        }
        if(!saved)YButton(word("仅暂存到本机","端末に保留"),{vm.execute(done){drafts.save(u)}},Modifier.testTag("travel-stage"),enabled=!busy)
        YToggle(word("我有权提供以上资料。已核对选区与隐私，发送后不能撤回。","提供権限・選択範囲・個人情報を確認しました。送信後は回収できません。"),accepted,{accepted=it},Modifier.testTag("travel-send-confirm"))
        SheetDock{
            YButton(word("交给云端办理","クラウドに送信"),{
                vm.execute(done){
                    val service=requireNotNull(cloud){"请先连接云端 / 先に接続してください"}
                    require(connection!=null&&service.connection.value==connection){"请先连接工作台 / 先に接続してください"}
                    if(u.supplement!=null)service.supplementTravel(u,approved,googleAccepted)else service.prepareTravel(u,approved,googleAccepted)
                    if(saved)drafts.remove(u)
                }
            },Modifier.testTag("travel-send"),primary=true,enabled=!busy&&accepted&&reviewed&&(tripFile==null||packageCheck?.isSuccess==true))
        }
    }
}

@Composable internal fun travelActionLabel(key:String)=when(key){
    "booking.attach"->word("补充凭证","証明書を追加")
    "route.select"->word("采用班次","この便を選択")
    "tripCost.save"->word("计划费用","予定費用")
    "reminder.save"->word("提醒","通知")
    "day.exchange"->word("交换两日","日程の入れ替え")
    "node.move"->word("移动站点","予定を移動")
    "node.unplace"->word("移回待安排","未定に戻す")
    "trip.setEnabled"->word("开启或关闭旅行","旅のオン・オフ")
    "trip.reschedule"->word("调整旅行日期","日程を変更")
    "trip.settings"->word("旅行设置","旅の設定")
    "member.save"->word("新增匿名同行人","匿名の同行者を追加")
    "visit.set"->word("登记到访","訪問を記録")
    "checkItem.complete"->word("核对清单","リストを確認")
    "version.save"->word("保存版本","版を保存")
    "alternative.save"->word("保存备选","別プランを保存")
    "version.restore"->word("恢复版本","版を復元")
    "alternative.apply"->word("切换方案","プランを切り替える")
    "payment.link"->word("关联已有付款","既存の支払いを関連付ける")
    "payment.unlink"->word("解除付款关联","支払いの関連を解除")
    "refund.allocate"->word("分配退款","返金を分配")
    "companion.save"->word("同行人自费","同行者の支出")
    "fund.link"->word("关联预留","確保額を関連付ける")
    else->key
}
@Composable private fun ActionGrants(action:String,state:PlanState,s:BookSnapshot?,events:Set<String>,selection:Set<String>,update:(Set<String>)->Unit){
    val t=state.trip
    val rows=when(action){
        "checkItem.complete"->state.prep.items.map{it.id to it.title}
        "version.restore","alternative.apply"->state.versions.filter{(action=="alternative.apply")== (it.reason=="ALT")}.map{it.id to it.name.ifBlank{it.reason}}
        "payment.link","payment.unlink","fund.link"->state.plan.costs.flatMap{cost->cost.quote.portions.mapIndexed{index,part->
            val amount=part.minor?.let{cost.quote.unit?.copy(minor=it)?.display()}
            val phase=if(cost.quote.portions.size>1)"#${index+1}" else null
            part.id to listOfNotNull(cost.title,phase,part.due?.date?:cost.dates.firstOrNull(),amount).joinToString(" · ")
        }}+
            if(action=="fund.link")s?.reserves.orEmpty().filter{it.activityId==t.activityId&&it.active}.map{it.id to it.name}else emptyList()
        "refund.allocate"->s?.refundRules.orEmpty().filter{it.originalEventId in events&&it.status=="CONFIRMED"}
            .map{it.id to it.date+" · "+TravelPrice(it.amountMinor,it.currency).display()}
        else->emptyList()
    }
    if(rows.isNotEmpty())Fold(travelActionLabel(action),selection.size,true){
        rows.forEach{(id,title)->YToggle(title,id in selection,{update(selection.toggle(id,it))})}
    }
}

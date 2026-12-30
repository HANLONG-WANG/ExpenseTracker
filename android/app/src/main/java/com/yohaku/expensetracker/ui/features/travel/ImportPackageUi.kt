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
import com.yohaku.expensetracker.platform.JourneyTarget
import java.time.*

@Composable internal fun ImportPackage(vm:AppViewModel,books:List<BookEntity>,initial:FileTarget?,file:IncomingFile,
    stop:()->Unit,done:()->Unit){
    val context=LocalContext.current
    val pkg by produceState<Result<TripPackage>?>(null,file){
        value=withContext(Dispatchers.IO){runCatching{TripArchive.read(file.path,TravelCopies(context.cacheDir).incoming())}}
    }
    val parsed=pkg?.getOrNull()
    if(parsed==null){
        YSheet(travelText(R.string.travel_package),stop){
            if(pkg==null)YProgress()else{
                YText(word("文件损坏、缺件或版号不受支持，未写入任何内容。","ファイルの破損、欠落、または未対応の版です。変更はありません。"))
                pkg?.exceptionOrNull()?.message?.takeIf{" / " in it}?.let{YText(it)}
                YButton(word("关闭","閉じる"),stop)
            }
        }
        return
    }
    var b by remember{mutableStateOf(initial?.bookId?:books.firstOrNull()?.id.orEmpty())}
    key(b){
        val book=books.find{it.id==b}
        var graph by remember(book){mutableStateOf<BookSnapshot?>(null)}
        LaunchedEffect(book){if(book!=null)graph=vm.repository.snapshot(book).first()}

        val trips by remember{vm.travel.dao.observeTrips(b)}.collectAsStateWithLifecycle(emptyList())
        val receipts by remember{vm.travel.exchanges(b)}.collectAsStateWithLifecycle(emptyList())
        val (m,h)=parsed
        val source=receipts.filter{it.source==m.tripUuid||it.state=="EXPORTED"&&it.rootHash==m.baseRootHash}
        val known=trips.filter{t->t.tripUuid==m.tripUuid||source.any{it.target==t.tripUuid}}
        val valid=trips.filter{t->t.enabled&&graph?.availableActivities?.any{it.id==t.activityId&&!it.ended}==true}
        val busy by vm.busy.collectAsStateWithLifecycle()
        var options by remember{mutableStateOf(ImportOptions(b,ImportMode.RESTORE,version=m.activeVersionUid))}
        var review by remember{mutableStateOf<ImportReview?>(null)}
        var owner by remember{mutableStateOf<YDateSelection?>(null)}
        fun update(o:ImportOptions){options=o;review=null}
        var imported by remember{mutableStateOf<Trip?>(null)}
        var forward by remember{mutableStateOf(false)}
        val installed=imported
        val checked=review
        if(installed!=null){
            fun openTrip(){
                done()
                vm.journeyTarget.value=JourneyTarget(b,installed.activityId,installed.tripUuid,"imported","","")
            }
            if(forward)TravelComposer(vm,b,installed,FileTarget(b,installed.activityId,kind="PACKAGE",tripUuid=installed.tripUuid),
                back={forward=false},done=::openTrip)
            else YSheet(word("已导入","読み込み完了"),::openTrip){
                YText(graph?.activities?.find{it.id==installed.activityId}?.name?:h.name,20,bold=true)
                YButton(word("查看旅行","旅を見る"),::openTrip,Modifier.testTag("trip-import-done"),primary=true)
                YLink(word("交给云端调整行程","クラウドに旅程の調整を依頼"),{forward=true})
            }
        }else if(checked!=null){
            ConfirmImport(vm,checked,{review=null},{key,take->
                val next=options.copy(choices=options.choices+(key to take))
                vm.execute{val result=vm.travel.trialImport(vm.travel.reviewImport(parsed,next));options=next;review=result}
            }){
                vm.execute{
                    val row=vm.travel.applyImport(checked)
                    imported=requireNotNull(vm.travel.dao.trip(b,row.activity))
                }
            }
        }
        else TravelPage(travelText(R.string.travel_package),stop){
            val work=parsed.versions.entries.single{it.key.uid==options.version}.value
            val days=work.days
            TravelGroup{
                YText(h.name,22,bold=true)
                YText("${days.first().date} — ${days.last().date}   ·   R${m.baseRevision}")
                YText("v${m.formatVersion}   /   "+Instant.ofEpochMilli(m.exportedAt).atZone(ZoneId.systemDefault()).toLocalDate()+"  ·  "+android.text.format.Formatter.formatFileSize(context,file.size))
                val stations=work.nodes.count{!it.system}
                YText(word("${work.days.size} 天 · $stations 站 · ${work.orders.size} 笔预订 · ${parsed.assets.size} 份原件",
                    "${work.days.size} 日間 · 予定 $stations 件 · 予約 ${work.orders.size} 件 · 原本 ${parsed.assets.size} 件"))
                if(parsed.assets.isNotEmpty())Fold(word("原件","原本"),parsed.assets.size){
                    parsed.assets.forEach{YText(it.name+" · "+android.text.format.Formatter.formatFileSize(context,it.bytes))}
                }
                h.places.flatMap{it.fields}.map{it.attribution}.filterNot{it in setOf("USER","OWNER")}.distinct().forEach{YText(it,13)}
            }
            TravelChoice(travelText(R.string.travel_book),b,books.map{it.id to it.name}){b=it}
            if(graph?.features?.activityMode==false){
                YButton(word("开启活动","シーンをオンにする"),{vm.execute{vm.repository.setActivityMode(b,true);graph=vm.repository.snapshot(book!!).first()}})
                return@TravelPage
            }
            val current=word("当前行程","現在の旅程")
            TravelChoice(word("版本","版"),options.version,parsed.versions.keys.map{it.uid to it.name.ifBlank{if(it.uid=="work")current else it.reason}}){
                update(options.copy(version=it,attachActivity=null))
            }
            for(t in known.filter{it !in valid}){
                val activity=graph?.activities?.find{it.id==t.activityId}
                YText(when{
                    activity?.deletedAt!=null->word("活动在回收站。先恢复活动或另存。","ごみ箱からシーンを復元するか別名で保存してください。")
                    !t.enabled->word("旅行已关闭。先重新开启或另存。","旅はオフです。再開するか別名で保存してください。")
                    else->word("活动已结束，请另存。","終了したシーンです。別名で保存してください。")
                })
            }
            if(known.any{it !in valid}||source.any{it.state=="PURGED"})YButton(word("另存为新旅行","新しい旅として保存"),{
                update(ImportOptions(b,ImportMode.RESTORE,version=options.version,independent=true))
            })
            if(source.any{it.state=="PURGED"})YText(word("原旅行已清理，只能独立恢复。","元の旅は削除済みです。新しい旅として復元してください。"))
            if(source.any{it.exportId==m.exportId&&it.state=="APPLIED"&&it.batch().pending.isEmpty()})YText(word("此版本已处理","この版は処理済みです"))
            val matches=graph?.availableActivities.orEmpty().filter{it.startDate==days.first().date&&it.endDate==days.last().date}
            val eligible=matches.filter{a->!a.ended&&trips.none{it.activityId==a.id}}.sortedByDescending{it.name==h.name}
            val duplicate=matches.filter{it.name==h.name}
            val link=options.attachActivity
            val selected=if(link==null)options.mode.name else "ATTACH"
            val modes=buildList{
                add("RESTORE" to word("独立恢复","新しい旅として復元"))
                if(eligible.isNotEmpty())add("ATTACH" to word("关联已有活动","既存のシーンに追加"))
                add("COPY" to word("按新日期复制","日付を変えてコピー"))
                if(valid.isNotEmpty()){
                    add("MERGE" to word("合并到旅行","旅に統合"))
                    add("ALTERNATIVE" to word("另存方案","別プランとして保存"))
                }
            }
            fun choose(mode:String){
                if(mode==selected)return
                val target=if(mode in setOf("MERGE","ALTERNATIVE"))known.singleOrNull{it in valid}?:valid.find{it.tripUuid==initial?.tripUuid} else null
                val attach=if(mode=="ATTACH")eligible.first().id else null
                update(options.copy(mode=if(attach==null)ImportMode.valueOf(mode)else ImportMode.RESTORE,target=target,
                    choices=emptyMap(),independent=attach!=null,attachActivity=attach,friends=if(attach!=null)emptyMap()else options.friends))
            }
            if(duplicate.isNotEmpty())TravelGroup{
                Flag(word("已有同名、同日期的活动","同名・同期間のシーンがあります"))
                duplicate.forEach{a->
                    val kind=if(trips.any{it.activityId==a.id})word("旅行","旅")else word("普通活动","通常のシーン")
                    FactRow(kind,word("已花 ","支出 ")+TravelPrice(graph!!.activitySpent(a.id),book!!.currency).display())
                }
                modes.forEach{(id,label)->YRadioRow(label,selected==id,{choose(id)})}
                if(selected=="RESTORE")YText(word("将新建旅行，原活动的消费不会带入。","新しい旅を作成します。既存の支出は引き継がれません。"),14)
            }else TravelChoice(word("导入方式","読み込み方法"),selected,modes,::choose)
            if(link!=null){
                TravelChoice(word("目标活动","対象のシーン"),link,eligible.map{a->
                    a.id to a.name+" · "+TravelPrice(graph!!.activitySpent(a.id),book!!.currency).display()
                }){update(options.copy(attachActivity=it,friends=emptyMap()))}
                YText(word("为原活动开启旅行计划，保留预算、消费和朋友往来。","元のシーンに旅を追加し、予算・支出・友達との記録を保持します。"),14)
            }
            val new=options.mode in setOf(ImportMode.COPY,ImportMode.RESTORE)
            if(!new)TravelChoice(word("目标旅行","対象の旅"),options.target?.tripUuid.orEmpty(),valid.map{t->
                t.tripUuid to graph!!.activities.single{it.id==t.activityId}.name+" · "+t.reviewedStart
            }){key->update(options.copy(target=valid.single{it.tripUuid==key}))}
            if(selected=="RESTORE"&&source.isNotEmpty())YToggle(word("另建独立旅行","独立した旅を新規作成"),options.independent,{update(options.copy(independent=it))})
            if(options.mode==ImportMode.COPY){
                YDateFields(listOf(YDateField("start",word("开始日期","開始日"),options.start,true),
                    YDateField("end",word("结束日期","終了日"),options.end,true)),owner,{owner=it},{id,v->
                    update(if(id=="start")options.copy(start=v,end=LocalDate.parse(v).plusDays(days.size.toLong()-1).toString())else options.copy(end=v))
                })
                val c=options.copy
                Fold(word("复制范围","コピー範囲")){
                    YToggle(word("行程","旅程"),c.plan,{update(options.copy(copy=c.copy(plan=it)))})
                    YToggle(word("收藏","お気に入り"),c.favorites,{update(options.copy(copy=c.copy(favorites=it)))})
                    YToggle(word("交通","交通"),c.transport,{update(options.copy(copy=c.copy(transport=it)))})
                    YToggle(word("住宿候选","宿泊候補"),c.hotels,{update(options.copy(copy=c.copy(hotels=it)))})
                    YToggle(word("清单","リスト"),c.checklist,{update(options.copy(copy=c.copy(checklist=it)))})
                    YToggle(word("预算","予算"),c.budget,{update(options.copy(copy=c.copy(budget=it)))})
                    YToggle(word("提醒规则","通知ルール"),c.alerts,{update(options.copy(copy=c.copy(alerts=it)))})
                }
            }
            graph?.let{s->
                if(h.currency!=s.book.currency){
                    val codes=parsed.versions.values.flatMap{it.costs}.filterNot{it.cancelled}.mapNotNull{it.amount?.currency}.toMutableSet()
                    if(h.budgetMinor!=null&&link==null)codes+=h.currency
                    for(code in codes-s.book.currency){
                        val primary=code==h.currency
                        YField("1 $code → ${s.book.currency}",if(primary)options.rate else options.rates[code].orEmpty(),{
                            update(if(primary)options.copy(rate=it)else options.copy(rates=options.rates+(code to it)))},numeric=true)
                    }
                }
                if(h.members.size>1||h.categories.isNotEmpty()||h.places.isNotEmpty())Fold(word("分类、同行人与商户","カテゴリ・同行者・お店")){
                    h.categories.forEach{(id,label)->TravelChoice(label,options.categories[id].orEmpty(),
                        listOf("" to word("未分类","未分類"))+s.categories.filter{it.kind=="EXPENSE"&&s.categoryEnabled(it.id)}.map{it.id to it.name}){
                        update(options.copy(categories=options.categories+(id to it)))}}
                    h.members.drop(1).forEachIndexed{i,id->TravelChoice(word("同行人","同行者")+" ${i+1}",options.friends[id].orEmpty(),
                        listOf("" to word("匿名","匿名"))+s.friends.filter{f->f.active&&(link==null||s.participants.any{it.activityId==link&&it.friendId==f.id})}.map{it.id to it.name}){
                        update(options.copy(friends=options.friends+(id to it)))}}
                    h.places.distinctBy{it.uid}.forEach{v->TravelChoice(v.values().name,options.merchants[v.uid].orEmpty(),
                        listOf("" to word("不关联","関連付けなし"))+s.merchants.map{it.id to it.name}){
                        update(options.copy(merchants=options.merchants+(v.uid to it)))}}
                }
            }
            SheetDock{YButton(word("核对变更","変更を確認"),{vm.execute{review=vm.travel.trialImport(vm.travel.reviewImport(parsed,options))}},
                Modifier.testTag("trip-import-review"),enabled=!busy&&graph!=null&&(new||options.target!=null),primary=true)}
        }
    }
}

@Composable internal fun ConfirmImport(vm:AppViewModel,review:ImportReview,close:()->Unit,choose:(String,Boolean)->Unit,commit:()->Unit){
    val busy by vm.busy.collectAsStateWithLifecycle()
    var accepted by remember(review){mutableStateOf(false)}
    val p=review.after.plan
    TravelPage(word("变更预览","変更の確認"),close){
        val total=p.total()
        review.attach?.let{target->
            TravelGroup{
                Flag(word("开启旅行计划","旅を有効にする"))
                YText(target.activity.name,19,bold=true)
                YText(target.activity.startDate+" — "+target.activity.endDate)
                target.activity.budgetMinor?.let{FactRow(word("保留原预算","元の予算を維持"),TravelPrice(it,p.base).display())}
                FactRow(word("保留已花金额","既存の支出を維持"),TravelPrice(target.spent,p.base).display())
            }
        }
        review.create?.activity?.budgetMinor?.let{FactRow(word("新预算","新しい予算"),TravelPrice(it,p.base).display())}
        if(review.options.mode!=ImportMode.LIBRARY)FactRow(word("计划费用","予定費用"),TravelPrice(total.total,p.base).display())
        if(total.missingRate+total.missingPrice>0)FactRow(word("未计入 · 待补价格或汇率","金額・レート未定のため集計外"),(total.missingRate+total.missingPrice).toString())
        for(d in review.differences.sortedByDescending{it.conflict}){
            TravelGroup{
                if(d.key.startsWith("photo/")){
                    YText(word("保留原地点和照片。要换地点，请先解除照片关联再核对。","元の場所と写真を保持します。場所を変えるには写真の関連付けを外し、再確認してください。"),color=LocalYohaku.current.accent)
                }else if(d.deletion){
                    if(d.protected)Flag(word("保留本机站点及照片、锁定或付款关联","写真・固定・支払いに関連する予定を保持"))
                    else YText(word("采用删除将移除该站和它的私人备注","削除を適用すると、この予定と個人メモが消えます"),color=LocalYohaku.current.accent)
                }else if(d.conflict)Flag(word("双方都有修改","双方に変更あり"))
                val title=if(LocalLanguage.current=="ja")d.label.substringAfter(" / ")else d.label.substringBefore(" / ")+if(" / " in d.label&&" · " in d.label)" · "+d.label.substringAfter(" · ")else ""
                val label=if(d.field!=null)title+" · "+travelFieldName(d.field) else title
                if(d.protected)YText(label,16,bold=true)
                else if(d.omitted){
                    YText(label,16,bold=true)
                    if(!d.key.startsWith("header/")&&!d.key.startsWith("version/"))YText(word("来件未包含，保留本机项目","受信内容にないため端末の項目を保持"))
                }else if(d.required)YText(label+word(" · 已选项目需要"," · 選択項目に必要"),16,bold=true)
                else if(review.operation!=null||review.options.mode==ImportMode.LIBRARY)YText(label,16,bold=true)
                else YToggle(label,d.take,{choose(d.key,it)})
                if(d.conflict&&!d.deletion)FactRow(word("共同版本","共通の版"),d.before)
                FactRow(word("本机","端末"),d.local)
                FactRow(word("来件","受信"),d.remote)
                if(d.photoEffects.isNotEmpty()){
                    Flag(word("一并跳过的变更","併せて見送る変更"))
                    for(effect in d.photoEffects){
                        val label=when(effect.kind){
                            "time"->word("时间","日時")
                            "leg"->word("路段","移動")
                            else->word("估价","見積もり")
                        }
                        FactRow(if(effect.removed)word("删除","削除 · ")+label else label,effect.text)
                    }
                }
            }
        }
        p.nodes.filter{it.date.isBlank()}.takeIf{it.isNotEmpty()}?.let{unplaced->
            Fold(word("待安排","未定"),unplaced.size,true){unplaced.forEach{YText(it.title)}}
        }
        val dates=p.days.map{it.date}.toSet()
        val outside=p.orders.mapNotNull{o->
            val datesAway=(listOfNotNull(o.date,o.end?.date,o.stay?.checkOut?.date)+
                o.segments.flatMap{listOf(it.depart.date,it.arrive.date)}).distinct().sorted().filter{it !in dates}
            if(datesAway.isEmpty())null else o.title to datesAway.joinToString(" · ")
        }
        if(outside.isNotEmpty())Fold(word("旅期外预约 · 保留原日期","期間外の予約・元の日付を保持"),outside.size,true){
            outside.forEach{(title,datesAway)->FactRow(title,datesAway)}
        }
        p.days.forEachIndexed{i,day->Fold("D${i+1} · "+day.date,p.stops(day.date).size,i==0){
            val times=p.times(day.date)
            times.rows.filterNot{it.stop.system}.forEach{r->FactRow(r.begin?.clockAt(r.zone)?:"—",r.stop.title)}
            times.issues.forEach{YText(problem(it))}
        }}
        val action=review.operation?.step?.command
        val text=when{
            action!=null->travelActionLabel(action)+word(" · 我已核实上述事实与变更后果"," · 内容と変更の影響を確認しました")
            review.options.mode==ImportMode.LIBRARY->word("确认加入个人地点库","個人ライブラリに保存する")
            review.attach!=null->word("保留活动原有记录。导入的计划费用不会自动关联已有消费。","既存の記録は保持され、予定費用は支出と自動で紐付けられません。")
            review.localId==null||review.returnedPackage->word("已核对日期、费用和原件。原付款记录不会带入。导入不会付款或确认预订。",
                "日付・費用・原本を確認しました。元の支払履歴は引き継がれず、支払いや予約確定も行いません。")
            else->word("已核对日期、费用和原件。导入不会付款或确认预订。","日付・費用・原本を確認。支払いや予約確定は行いません。")
        }
        if(review.nothingSelected)YText(word("没有选中的变更","変更が選択されていません"))
        else YToggle(text,accepted,{accepted=it},Modifier.testTag("trip-import-accept"))
        SheetDock{YButton(if(review.attach!=null)word("关联并开启旅行","関連付けて旅を開始")else word("确认应用","適用する"),commit,Modifier.testTag("trip-import-apply"),primary=true,enabled=!busy&&accepted&&!review.nothingSelected)}
    }
}

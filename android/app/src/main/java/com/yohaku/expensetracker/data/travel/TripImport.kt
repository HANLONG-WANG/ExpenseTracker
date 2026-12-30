package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.backup.BackupArchive
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.*
import java.io.File

enum class ImportMode { RESTORE, COPY, MERGE, ALTERNATIVE, LIBRARY }
data class ImportOptions(val book:String,val mode:ImportMode,val target:Trip?=null,val start:String="",val end:String="",
    val choices:Map<String,Boolean> = emptyMap(),val categories:Map<String,String> = emptyMap(),
    val friends:Map<String,String> = emptyMap(),val merchants:Map<String,String> = emptyMap(),val rate:String="",
    val copy:CopyOptions=CopyOptions(),val version:String=CURRENT,val independent:Boolean=false,val rates:Map<String,String> = emptyMap(),
    val attachActivity:String?=null)
@Serializable internal data class IdMap(val people:Map<String,String> = emptyMap(),val places:Map<String,String> = emptyMap(),
    val revisions:Map<String,String> = emptyMap(),val files:Map<String,String> = emptyMap(),val cities:Map<String,String> = emptyMap(),
    val categories:Map<String,String> = emptyMap())
@Serializable internal data class ImportedBatch(val keys:IdMap,val before:TravelWork,val after:TravelWork,val baseline:TravelWork,
    val created:Boolean,val editions:Map<String,String>,val addedPlaces:List<String>,val addedFiles:List<String>,val revision:Long,
    val activityHash:String,val addedFavorites:List<String> = emptyList(),val inverse:TravelInverse?=null,
    val pending:Set<String> = emptySet(),val editionsBySource:Map<String,String> = emptyMap(),
    val settingsBefore:ImportSettings?=null,val settingsAfter:ImportSettings?=null,val unknown:Set<String> = emptySet(),
    val attached:Boolean=false)
@ConsistentCopyVisibility
data class ImportReview internal constructor(val source:TripPackage,val options:ImportOptions,val before:TravelWork,
    val after:TravelWork,val differences:List<TravelDifference>,internal val ids:IdMap,internal val create:ActivityReview?,
    internal val mapped:Map<TripEdition,Itinerary>,internal val baseline:TravelWork,val batch:String,val targetCurrency:String,internal val operation:TravelOperation?=null,internal val resultId:String?=null,internal val selectionRevision:Int=0,internal val localId:String?=null,internal val returnedPackage:Boolean=false,
    internal val scope:MergeScope?=null,internal val priorReceipt:String?=null,internal val unknown:Set<String> = emptySet(),
    internal val placeRoots:Map<String,String> = emptyMap(),internal val attach:TripReview?=null){
    val nothingSelected get()=scope!=null&&options.mode==ImportMode.MERGE&&(differences.none{it.take&&!it.omitted}||
        before==after&&scope.places.isEmpty()&&scope.favorites.isEmpty()&&scope.files.isEmpty()&&scope.versions.isEmpty()&&scope.prior==scope.next)
}
internal fun ExchangeRow.batch()=readCommandDocument<ImportedBatch>(payload)
internal val TravelRepository.exchange get()=db.exchangeDao()
fun TravelRepository.exchanges(book:String)=exchange.history(book)

private fun TravelWork.preservePrivate(local:TravelWork,scope:TripScope):TravelWork{
    val p=local.plan
    return copy(plan=plan.copy(
        days=plan.days.map{d->p.days.find{it.date==d.date}?.let{old->d.copy(uid=old.uid,
            note=if(d.date in scope.notes)d.note else old.note,resumeAt=old.resumeAt,resumeBefore=old.resumeBefore)}?:d},
        nodes=plan.nodes.map{n->p.nodes.find{it.id==n.id}?.let{old->n.copy(
            note=if(n.id in scope.notes)n.note else old.note,photos=(old.photos+n.photos).distinct(),business=old.business,
            area=old.area,skipped=old.skipped,opens=old.opens,closed=old.closed,closes=old.closes,lastEntry=old.lastEntry,
            title=if(old.place==n.place&&n.revision!=null&&scope.fields[n.revision].orEmpty().none{it=="name"||it=="localName"}&&
                n.title==anonymousTitle(n.revision))old.title else n.title)}?:n},
        orders=plan.orders.map{o->p.orders.find{it.id==o.id}?.let{old->
            val hide=o.id !in scope.references
            o.copy(state=old.state,reference=if(hide)old.reference else o.reference,address=if(hide)old.address else o.address,
                website=if(hide)old.website else o.website,phone=if(hide)old.phone else o.phone,fields=if(hide)old.fields else o.fields,
                note=if(o.id in scope.notes)o.note else old.note,terms=if(o.id in scope.notes)o.terms else old.terms,
                stay=o.stay?.let{s->old.stay?.let{q->s.copy(room=if(hide)q.room else s.room,
                    breakfast=if(o.id in scope.notes)s.breakfast else q.breakfast,late=if(o.id in scope.notes)s.late else q.late,
                    storage=if(o.id in scope.notes)s.storage else q.storage)}?:s},
                detail=if(o.id in scope.notes)o.detail else old.detail,assets=(old.assets+o.assets).distinct(),
                segments=o.segments.map{s->old.segments.find{it.id==s.id}?.let{prior->
                    s.copy(state=prior.state,seats=if(hide)prior.seats else s.seats,details=prior.details+s.details)}?:s})
        }?:o},
        tickets=plan.tickets.map{t->p.tickets.find{it.id==t.id}?.let{old->
            val hidden=t.id !in scope.references
            t.copy(state=old.state,account=old.account,activated=old.activated,uses=old.uses,
                activation=if(hidden)old.activation else t.activation,url=if(hidden)old.url else t.url,
                proofs=(old.proofs+t.proofs).distinct(),instructions=if(t.id in scope.notes)t.instructions else old.instructions)
        }?:t},
        costs=plan.costs.map{c->p.costs.find{it.id==c.id}?.takeIf{it.quote.declared>0}?:c}))
}

private fun ExchangeRow.blocks(opt:ImportOptions):Boolean{
    if(state!="APPLIED"||opt.mode==ImportMode.COPY||opt.independent&&opt.target==null)return false
    if(opt.target!=null&&opt.target.tripUuid!=target)return false
    return (mode==opt.mode.name||opt.mode==ImportMode.MERGE&&mode=="RESTORE")&&batch().pending.isEmpty()
}

suspend fun TravelRepository.reviewImport(source:TripPackage,opt:ImportOptions,submitted:TravelWork?=null):ImportReview=db.withTransaction{
    source.validate()
    val (m,h,versions,assets)=source
    val b=opt.book
    val snapshot=ledger.snapshot(requireNotNull(ledger.dao.book(b))).first()
    require(!snapshot.book.archived&&snapshot.book.deletedAt==null&&snapshot.features?.activityMode==true){"请先开启活动 / シーンをオンにしてください"}
    val currency=snapshot.book.currency
    val target=opt.target
    val copy=opt.mode==ImportMode.COPY
    require((target==null)==(opt.mode in setOf(ImportMode.COPY,ImportMode.RESTORE)))
    val old=exchange.receipts(b,m.exportId)
    require(old.all{it.rootHash==m.rootHash}){"文件身份与内容冲突 / ファイルの識別情報が一致しません"}
    require(old.none{it.blocks(opt)}){
        "此版本已处理 / この版は処理済みです"
    }
    val current=target?.let{require(it.bookId==b&&editableTrip(b,it.activityId)==it){"${h.name} · 目标旅行已变化，请重选 / 読込先の旅を選び直してください"}
        require(snapshot.availableActivities.single{a->a.id==it.activityId}.ended.not()){"活动已结束，请另存 / 終了したシーンです。別名で保存してください"}
        state(b,it.activityId)}
    val previousRow=target?.let{exchange.previous(b,m.tripUuid,it.tripUuid)}
    val previous=previousRow?.batch()
    val exported=target?.let{exchange.exportBase(b,it.tripUuid,m.baseRootHash?:m.rootHash)}?.let{readCommandDocument<ExportBaseline>(it.payload)}
    val keys=previous?.keys?:exported?.ids?:IdMap()
    val same=target?.tripUuid==m.tripUuid
    val active=versions.entries.single{it.key.uid==opt.version}.value
    val start=if(copy)opt.start else active.days.first().date
    val end=if(copy)opt.end else active.days.last().date
    require(start.isNotBlank()&&end.isNotBlank()&&TravelDates(start,end).days<=5000){"请选择起止日期 / 開始日と終了日を選択してください"}
    val cities=h.cities.map{City(b,id=keys.cities[it.uid]?:if(same)it.uid else uid(),name=it.name,country=it.country,region=it.region,zoneId=it.zone)}
    val friends=opt.friends.filterValues{it.isNotEmpty()}
    require(friends.keys.all{it in h.members.drop(1)}&&friends.values.distinct().size==friends.size&&friends.values.all{id->snapshot.friends.any{it.id==id&&it.active}}){"请为每位同行人选择不同且可用的好友 / 同行者ごとに異なる有効な友達を選んでください"}
    fun rate(code:String):RateQuote{
        val input=if(code==h.currency)opt.rate else opt.rates[code]
        require(input?.toBigDecimalOrNull()?.signum()==1){"请填写汇率 / レートを入力してください · $code → $currency"}
        return RateQuote(currency,requireNotNull(input),start)
    }
    val budget=h.budgetMinor?.takeIf{opt.attachActivity==null&&(!copy||opt.copy.budget)}?.let{
        if(currency==h.currency)it else if(target==null)rate(h.currency).convert(TravelPrice(it,h.currency)) else null
    }
    val settings=TripSettings(h.defaultZone,h.budgetBasis,cities,h.members.size-1-friends.size,h.mode,h.startTime,h.stay,h.walk,h.walking,
        friends=friends.values.toList())
    val attach=opt.attachActivity?.let{a->
        require(opt.mode==ImportMode.RESTORE&&submitted==null)
        require(snapshot.availableActivities.any{it.id==a&&!it.ended&&it.startDate==start&&it.endDate==end}&&dao.trip(b,a)==null){
            "请选择日期一致且未开启旅行的普通活动 / 同じ期間で旅を設定していないシーンを選んでください"}
        // Enable the plan without replacing the activity's roster, budgets or financial history.
        val participants=snapshot.participants.filter{it.activityId==a}.map{it.friendId}
        require(friends.values.all{it in participants}){"请选择活动中的朋友 / シーンに参加している友達を選んでください"}
        preview(b,a,TripAction.SAVE,settings.copy(friends=null))
    }
    val create=if(target!=null||attach!=null)null else ledger.previewActivity(b,ActivityInput(h.name,start,end,
        budget?.let{Money(Currency.valueOf(currency),it)},newTrip=settings))
    val existing=target?.let{dao.members(b,it.activityId)}.orEmpty()
    val members=h.members.mapIndexed{i,id->id to when{
        target==null->id
        i==0->existing.single{it.kind=="ME"}.id
        else->existing.find{it.id==keys.people[id]||same&&it.uid==id||friends[id]!=null&&it.friendId==friends[id]}?.id
            ?:existing.filter{it.active&&it.kind=="GUEST"}.getOrNull(i-1)?.id
            ?:error("请先添加匿名同行人或选择已有成员 / 匿名の同行者を追加するか既存のメンバーを選択してください")
    }}.toMap()
    require(members.values.distinct().size==members.size){"同行人重复，请重选 / 同行者が重複しています。選び直してください"}
    fun key(id:String,known:Map<String,String>)=known[id]?:if(same)id else uid()
    val files=if(copy)emptyMap() else assets.associate{asset->asset.uid to key(asset.uid,keys.files)}
    val mappings=IdMap(members,keys.places+h.places.map{it.uid}.distinct().associateWith{key(it,keys.places)},
        keys.revisions+h.places.associate{it.version to key(it.version,keys.revisions)},keys.files+files,keys.cities+h.cities.map{it.uid}.zip(cities.map{it.id}).toMap(),
        (keys.categories+opt.categories).filterValues{it.isNotBlank()})
    require(mappings.categories.values.all{id->snapshot.categories.any{it.id==id&&it.kind=="EXPENSE"&&snapshot.categoryEnabled(id)}}){"请重新选择可用的支出分类 / 有効な支出カテゴリを選び直してください"}
    val copier=if(copy)Revisit(active.days.first().date,start,end,opt.copy)else null
    val shell=Itinerary(TravelDates(start,end).dates().map{DayPlan(it.toString(),zone=h.defaultZone)}.toList(),basis=h.budgetBasis,
        walkLimit=h.walk,defaultStart=h.startTime,base=currency)
    val mapped=versions.mapValues{(_,v)->
        val p=v.rekey(members,mappings.places,mappings.revisions,files,mappings.categories,mappings.cities,currency)
        val adjusted=copier?.project(p,shell,members.values.toList(),members)?:p
        if(currency==h.currency)adjusted else adjusted.copy(costs=adjusted.costs.map{cost->
            val code=cost.amount?.currency
            if(code==null||code==currency||cost.cancelled||cost.quote.rate!=null)cost
            else{
                val known=current?.plan?.costs?.find{it.id==cost.id&&it.amount?.currency==code}?.quote?.rate
                val input=if(code==h.currency)opt.rate else opt.rates[code]
                val quote=if(input.isNullOrBlank()&&known!=null)known else rate(code)
                cost.copy(quote=cost.quote.copy(rate=quote))
            }
        })
    }
    val before=current?.let{TravelWork(it.plan,it.prep)}?:TravelWork(shell,Preparation())
    val remote=TravelWork(mapped.entries.single{it.key.uid==opt.version}.value,copier?.prepare(h.prep)?:h.prep)
    val base=submitted?:previous?.baseline?:exported?.let{sent->
        val binding=existing.associate{it.uid to it.id}+sent.ids.people
        fun id(keys:Collection<String>)=keys.associateWith{it}
        val plan=sent.plan
        TravelWork(plan.rekey(binding,id(plan.requiredPlaces())+sent.ids.places,id(plan.nodes.mapNotNull{it.revision}+
            plan.orders.flatMap{listOfNotNull(it.revision,it.original?.revision)+it.segments.flatMap{s->listOfNotNull(s.originRev,s.destinationRev)}})+sent.ids.revisions,
            id(plan.requiredFiles())+sent.ids.files,mappings.categories,id(plan.days.mapNotNull{it.city})+sent.ids.cities,currency),sent.prep)
    }?:TravelWork(Itinerary(),Preparation())
    val photoConflicts=mutableListOf<TravelDifference>()
    val normalized=if(current==null)remote else if(submitted!=null){
        // Direct offline comparisons can supply just the projected revision mask. Normal cloud
        // claims always compare against the actual bytes, including older placeholder formats.
        val titles=source.sentTitles.ifEmpty{
            val masks=h.places.associate{mappings.revisions[it.version] to it.fields.map{f->f.path}}
            submitted.plan.nodes.mapNotNull{n->n.revision?.takeIf{rev->masks[rev]?.none{it=="name"||it=="localName"}==true}
                ?.let{rev->n.id to anonymousTitle(rev)}}.toMap()
        }
        val suggestion=packageProposal(b,submitted,remote,source.edits,titles)
        suggestion.copy(plan=suggestion.plan.keepPhotoSites(submitted.plan,before.plan,photoConflicts))
    }
        else remote.copy(plan=remote.plan.inWindow(before.plan)).preservePrivate(before,m.scope)
    val removed=if(submitted!=null)base.removedBy(normalized)else emptySet()
    val safe=if(submitted==null)emptySet()else before.plan.nodes.filter{n->
        "node/"+n.id in removed&&(n.photos.isNotEmpty()||before.plan.locked(n)||before.plan.costs.any{c->c.target==n.id&&current?.accounts?.locked(c)==true})
    }.map{"node/"+it.id}.toSet()
    val labels=h.places.flatMap{p->listOf(mappings.places[p.uid] to p.values().name,mappings.revisions[p.version] to p.values().name)}
        .filter{it.first!=null}.associate{it.first!! to it.second}
    val merge=when{
        current==null->WorkMerge(remote,emptyList())
        opt.mode==ImportMode.ALTERNATIVE->{
            val alternative=normalized.plan.copy(days=before.plan.days.map{d->normalized.plan.days.find{it.date==d.date}?:d.copy(title="",note="",origin=null,destination=null)},
                selected=emptyMap(),branchDays=emptyMap())
            WorkMerge(TravelWork(alternative,before.prep),emptyList())
        }
        else->WorkMerger(opt.choices,removed=removed,bundleRoutes=submitted!=null,protected=safe,labels=labels,
            unknown=if(submitted==null)previous?.unknown.orEmpty()else emptySet()).run(base,before,normalized)
    }
    val differences=(photoConflicts+merge.differences).toMutableList()
    val chosen=merge.result.pauseNewAlerts(before,h.defaultZone)
    val scope=target?.let{scopeFor(source,opt,it,chosen.plan,mappings,mapped,previous,differences,submitted!=null)}
    val rejected=if(scope!=null&&submitted==null)assets.filter{it.uid !in scope.files}.mapNotNull{files[it.uid]}.toSet()-before.plan.requiredFiles() else emptySet()
    val aligned=chosen.plan.withoutFiles(rejected).reconcile()
    val next=chosen.copy(plan=if(scope==null)aligned else aligned.copy(basis=scope.next.basis,walkLimit=scope.next.walk,defaultStart=scope.next.start))
    val plan=next.plan
    if(opt.mode!=ImportMode.ALTERNATIVE)require(plan.facts.all{f->before.plan.nodes.find{it.id==f.node}==plan.nodes.find{it.id==f.node}}&&
        before.plan.orders.filter{it.confirmed}.all{it in plan.orders}){"已订或已到访项目有变动，请保留本机版本 / 予約・訪問済みの予定は元のままにしてください"}
    require(plan.nodes.all{n->n.order==null||plan.orders.any{it.id==n.order}}&&next.prep.items.all{c->c.order==null||plan.orders.any{it.id==c.order}}){"请同时选择关联订单，或取消其下的项目 / 関連する予約も選ぶか、付随する予定を外してください"}
    if(opt.mode!=ImportMode.ALTERNATIVE)current?.accounts?.checkTerms(before.plan,plan)
    next.checkGraph()
    val accepted=if(current==null||submitted!=null)next else merge.baseline.let{it.copy(plan=it.plan.withoutFiles(rejected))}
    ImportReview(source,opt,before,next,differences,mappings,create,mapped.mapValues{it.value.withoutFiles(rejected)},accepted,uid(),currency,
        returnedPackage=submitted!=null,scope=scope,priorReceipt=previousRow?.id,unknown=merge.unknown,
        placeRoots=h.places.map{mappings.places.getValue(it.uid)}.distinct().associateWith{places.canonical(b,it)},attach=attach)
}

private suspend fun TravelRepository.installPlaces(t:Trip,review:ImportReview):Pair<List<String>,List<String>>{
    val (b,a)=t
    val ids=review.ids
    val now=ledger.clock.millis()
    val created=mutableListOf<String>()
    val favorites=mutableListOf<String>()
    for((id,versions) in review.source.header.places.groupBy{it.uid}){
        if(review.scope!=null&&id !in review.scope.places&&id !in review.scope.favorites)continue
        val p=ids.places.getValue(id)
        val active=versions.firstOrNull{it.favorite!=null}?:versions.last()
        if(places.get(b,p)==null){
            places.save(Place(b,p,currentRevisionId=ids.revisions.getValue(active.version),updatedAt=now))
            created+=p
            review.options.merchants[id]?.takeIf{it.isNotBlank()}?.let{linkMerchant(b,p,it,null)}
        }
        val known=places.revisions(b,p).first()
        for((i,row) in versions.withIndex()){
            val revision=ids.revisions.getValue(row.version)
            if(known.any{it.id==revision})continue
            val values=row.values()
            places.insert(PlaceRevision(b,revision,p,(known.maxOfOrNull{it.seq}?:0)+1+i,values,now))
            places.insert(values.values().keys.map{k->
                val f=row.fields.find{it.path==k}
                FieldSource(b,revision,k,f?.origin?:"USER",now,f?.attribution?:"USER",f?.uses?:TravelProjection.uses("USER"),f?.license?:"OWNER")
            })
            val data=row.fields.associate{it.path to it.value}
            val extra=PlaceExtra(data["rating"]?.toDouble(),data["ratingCount"]?.toInt(),
                row.fields.filter{it.path.startsWith("reviews/")}.map{ReviewText(it.attribution,"",it.value,0,"")},
                row.fields.filter{it.origin=="GOOGLE_PLACES"}.map{it.attribution}.distinct(),current=data["currentHours"].orEmpty())
            if(extra!=PlaceExtra())places.save(OnlineDetail(b,revision,planJson.encodeToString(extra)))
        }
        // Historical package revision keys still refer to p. Only current identity follows a merge.
        val root=places.canonical(b,p)
        if((review.scope==null||id in review.scope.favorites)&&active.favorite!=null&&review.options.mode!=ImportMode.ALTERNATIVE&&review.options.copy.favorites&&places.holders(b,root).none{it.activityId==a}){
            places.save(Favorite(b,a,root,preference=active.favorite,updatedAt=now))
            places.tag(Tags(active.tags,active.groups).rows(b,root,a))
            favorites+=root
        }
    }
    return created to favorites
}

private suspend fun TravelRepository.installFiles(t:Trip,review:ImportReview,moved:MutableList<File>,trial:Boolean):List<String>{
    val (b,a)=t
    val existing=places.assets(b,a).first()
    val added=mutableListOf<String>()
    for((index,asset) in review.source.assets.withIndex()){
        if(review.scope!=null&&asset.uid !in review.scope.files)continue
        val id=review.ids.files[asset.uid]?:continue
        val path=review.source.blobs.getValue(asset.sha256)
        require(path.length()==asset.bytes&&BackupArchive.sha256(path)==asset.sha256){"${asset.name} · 原件已变化，请重新导入文件 / 原本が変更されました。読み込み直してください"}
        existing.find{it.id==id}?.let{old->
            require(old.fileId?.let{ledger.dao.file(b,it)?.checksum}==asset.sha256||old.text?.let{sha256(it)}==asset.sha256){"${asset.name} · 与原件不符，请另存旅行 / 保管中の原本と異なります。別の旅に保存してください"}
        }
        if(existing.any{it.id==id})continue
        val blob=if(asset.text)null else places.sameBytes(b,asset.sha256,asset.bytes).find{
            ledger.mediaFile(it).let{file->file.isFile&&BackupArchive.sha256(file)==asset.sha256}
        }?:run{
            val key=uid()
            val row=FileBlobEntity(b,key,"$b/$key",asset.name,asset.mime,asset.bytes,asset.sha256)
            if(!trial){
            val dest=ledger.mediaFile(row)
            dest.parentFile!!.mkdirs()
            check(dest.createNewFile())
            moved+=dest
            path.copyTo(dest,overwrite=true)
            check(BackupArchive.sha256(dest)==asset.sha256)
            }
            ledger.dao.putFile(row)
            row
        }
        val kind=if(asset.kind=="COVER"&&review.options.target!=null)"PHOTO" else asset.kind
        places.attach(Asset(b,id,fileId=blob?.id,text=if(asset.text)path.readText()else null,activityId=a,
            placeId=review.ids.places[asset.place],date=asset.date,kind=kind,originalName=asset.name,mime=asset.mime,
            origin=asset.origin,uses=asset.uses,attribution=asset.attribution,createdAt=ledger.clock.millis(),requestId=review.batch,position=index))
        added+=id
    }
    return added
}

internal fun ActivityEntity.signature()=sha256(toString())
private class TrialImport:RuntimeException(null,null,false,false)
internal suspend fun TravelRepository.trialImport(review:ImportReview):ImportReview{
    if(review.operation!=null)return review
    try{writeImport(review,true){throw TrialImport()}}
    catch(_:TrialImport){return review}
    error("Import preview unexpectedly committed")
}
suspend fun TravelRepository.applyImport(review:ImportReview,onCommit:suspend (ExchangeRow)->Unit={}):ExchangeRow=
    writeImport(review,false,onCommit)

private suspend fun TravelRepository.writeImport(review:ImportReview,trial:Boolean,onCommit:suspend (ExchangeRow)->Unit):ExchangeRow=withContext(Dispatchers.IO){
    val source=review.source
    val (m,h)=source
    val opt=review.options
    val b=opt.book
    ledger.mediaWrites.withLock{
        val moved=mutableListOf<File>()
        try{db.withTransaction{
            require(exchange.receipts(b,m.exportId).none{it.id==review.batch||it.rootHash!=m.rootHash||it.blocks(opt)}){"此版本已处理 / この版は処理済みです"}
            if(review.scope!=null&&opt.target!=null)require(exchange.previous(b,m.tripUuid,opt.target.tripUuid)?.id==review.priorReceipt){
                "导入历史已变化，请重新核对 / 履歴が変わりました。再確認してください"}
            if(review.nothingSelected){
                val skipped=ExchangeRow(b,review.batch,m.tripUuid,opt.target!!.tripUuid,opt.target.activityId,m.exportId,m.rootHash,opt.mode.name,
                    ledger.clock.millis(),h.name,"SKIPPED","")
                if(trial)onCommit(skipped)
                return@withTransaction skipped
            }
            if(opt.mode==ImportMode.LIBRARY){
                val ids=mutableListOf<String>()
                for(v in h.places){
                    val item=savePlace(b,null,v.values(),v.favorite?:Preference(),Tags(v.tags,v.groups))
                    ids+=item.id
                }
                require(ids.isNotEmpty())
                val receipt=ImportedBatch(IdMap(),review.before,review.after,review.after,false,emptyMap(),ids,emptyList(),0,"")
                val row=ExchangeRow(b,review.batch,m.tripUuid,"library","",m.exportId,m.rootHash,"LIBRARY",ledger.clock.millis(),
                    h.name,"APPLIED",storeCommandJson(commandJson.encodeToString(receipt)))
                exchange.insert(row);onCommit(row)
                return@withTransaction row
            }
            if(review.operation!=null){
                val result=performAction(review.operation)
                require(review.operation.expected==result.comparison){"核对内容已经变化 / 確認内容が変更されました"}
                exchange.insert(result.row)
                onCommit(result.row)
                return@withTransaction result.row
            }
            require(review.placeRoots.all{(id,root)->places.canonical(b,id)==root}){
                "地点已合并，请重新核对 / 場所が統合されました。再度ご確認ください"}
            val creation=review.create?.activity?:review.attach?.activity
            val approved=when{
                review.create!=null->ledger.commitActivity(review.create)
                review.attach!=null->commit(review.attach)
                else->true
            }
            require(approved){"${h.name} · 活动已变化，请重新核对 / シーンが変わりました。確認し直してください"}
            val a=creation?.id?:requireNotNull(opt.target).activityId
            val t=editableTrip(b,a)
            require(creation!=null||t==opt.target&&readWork(t)==review.before.plan&&(dao.preparation(b,a)?.read()?:Preparation())==review.before.prep&&ledger.dao.activity(b,a)?.ended==false){"行程已变更 / 旅程が変更されました"}
            // An unchanged package asset is evidence of the submission, not a request to
            // resurrect a local file that the owner removed while waiting.
            val (newPlaces,newFavorites)=if(review.returnedPackage)emptyList<String>() to emptyList() else installPlaces(t,review)
            val newFiles=if(review.returnedPackage)emptyList()else installFiles(t,review,moved,trial)
            val members=dao.members(b,a)
            val guests=members.filter{it.kind=="GUEST"}.iterator()
            val roster=if(creation==null)review.ids.people else h.members.mapIndexed{i,key->key to when{
                i==0->members.single{it.kind=="ME"}.id
                !opt.friends[key].isNullOrBlank()->members.single{it.friendId==opt.friends[key]}.id
                else->guests.next().id
            }}.toMap()
            fun resolved(p:Itinerary):Itinerary{
                if(creation==null)return p
                val ids=review.ids
                fun identity(keys:Collection<String>)=keys.associateWith{it}
                return p.rekey(roster,identity(ids.places.values),identity(ids.revisions.values),identity(ids.files.values),
                    identity(ids.categories.values),identity(ids.cities.values),review.targetCurrency)
            }
            val plan=bind(t,resolved(review.after.plan))
            TravelWork(plan,review.after.prep).checkGraph()
            val prior=plans.editions(b,a).map{it.id}.toSet()
            val alternative=opt.mode==ImportMode.ALTERNATIVE
            val before=review.before
            if(!alternative){
                if(creation==null){
                    db.accountsFor(t).checkTerms(before.plan,plan)
                    capture(t,before.plan,"BEFORE_REPLACE",owned=readBase(t,ORIGIN))
                }
                plans.editions(b,a).filter{it.id in setOf(UNDO,AFTER,UNDO_ORIGIN)}.forEach{plans.remove(it)}
                store(t,plan.copy(selected=if(creation==null)plan.selected else emptyMap(),branchDays=if(creation==null)plan.branchDays else emptyMap()))
                dao.save(PrepRow(b,a,planJson.encodeToString(review.after.prep)))
            }
            if(alternative)saveVersion(state(b,a),h.name,plan.days.map{it.date},plan,activate=false)
            if((creation!=null||review.scope?.versions?.isNotEmpty()==true)&&opt.copy.alternatives){
                val selection=mutableMapOf<String,String>()
                val branchDays=mutableMapOf<String,Map<String,String>>()
                for((v,p) in review.mapped)if(v.uid!=opt.version&&(creation!=null||v.uid in review.scope!!.versions)){
                    val adjusted=resolved(p).copy(selected=emptyMap(),branchDays=emptyMap())
                    val name=v.name.ifBlank{v.reason+" · "+v.revision}
                    if(v.reason=="ALT"){
                        val dates=if(opt.mode==ImportMode.COPY)v.dates.map(Revisit(h.startDate,opt.start,opt.end,opt.copy)::date)else v.dates
                        if(dates.isEmpty()||dates.any{d->plan.days.none{it.date==d}})continue
                        val edition=saveVersion(state(b,a),name,dates,adjusted,period=v.period,activate=false)
                        if(creation!=null&&v.uid in plan.selected.values){
                            selection[edition.groupId!!]=edition.id
                            plan.branchDays[v.uid]?.let{branchDays[edition.id]=it}
                            recordEntry(t,edition,plan)
                        }
                    }else capture(t,adjusted,"NAMED",name)
                }
                if(selection.isNotEmpty())store(t,plan.copy(selected=selection,branchDays=branchDays))
            }
            val cover=creation!=null&&places.assets(b,a).first().any{it.kind=="COVER"}
            val metadata=review.scope
            if(metadata!=null){
                val activity=ledger.dao.activity(b,a)!!
                require(t.metadata(activity)==metadata.prior){"旅行设置已变化，请重新核对 / 設定を再確認してください"}
                if(metadata.prior!=metadata.next)ledger.dao.putActivity(metadata.next.activity(activity))
            }
            val updated=(metadata?.next?.trip(t)?:t).copy(planRev=t.planRev+1,revision=t.revision+1,updatedAt=ledger.clock.millis(),coverKind=if(cover)"PHOTO" else t.coverKind)
            dao.save(updated)
            val after=TravelWork(readWork(updated),dao.preparation(b,a)?.read()?:Preparation())
            val editions=plans.editions(b,a).filter{it.id !in prior&&it.id!=CURRENT}.associate{it.id to digest(encoded(plans.load(b,a,it.id).decode()))}
            val payload=ImportedBatch(review.ids.copy(people=roster),before,after,if(creation!=null)after else review.baseline,
                review.create!=null,editions,newPlaces,newFiles,updated.revision,ledger.dao.activity(b,a)!!.signature(),newFavorites,
                pending=metadata?.pending.orEmpty(),editionsBySource=metadata?.knownVersions?:review.mapped.keys.associate{it.uid to it.part},
                settingsBefore=metadata?.prior,settingsAfter=metadata?.next,unknown=review.unknown,attached=review.attach!=null)
            val row=ExchangeRow(b,review.batch,m.tripUuid,t.tripUuid,a,m.exportId,m.rootHash,opt.mode.name,ledger.clock.millis(),
                h.name,"APPLIED",storeCommandJson(commandJson.encodeToString(payload)))
            require(row.payload.toByteArray().size<1_800_000){"单次变更过大，请分批 / 変更量が多いため分割してください"}
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{require(!it.moveToFirst())}
            exchange.insert(row)
            onCommit(row)
            row
        }}catch(e:Throwable){
            withContext(NonCancellable){
                if(exchange.receipts(b,m.exportId).none{it.id==review.batch})moved.forEach{it.delete()}
            }
            throw e
        }
    }
}

suspend fun TravelRepository.undoExchange(row:ExchangeRow) {
    val b=row.bookId
    val a=row.activity
    ledger.mediaWrites.withLock{db.withTransaction{
        require(row.state=="APPLIED"&&row in exchange.receipts(b,row.exportId))
        val batch=row.batch()
        if(row.mode=="LIBRARY"){
            for(id in batch.addedPlaces){
                val place=requireNotNull(places.get(b,id))
                val check=removal(place)
                require(place.rev==1L&&!check.archiveOnly&&check.assets.isEmpty()&&check.links.isEmpty()&&check.versions==1){"地点已修改或被使用 / 使用中または編集済みの場所です"}
                places.delete(place)
            }
            exchange.update(row.copy(state="UNDONE",payload=""))
            exchange.undone(row.id)
            return@withTransaction
        }
        if(batch.inverse!=null){
            reverseAction(row,batch)
            exchange.update(row.copy(state="UNDONE",payload=""))
            exchange.undone(row.id)
            return@withTransaction
        }
        val t=editableTrip(b,a)
        val conflict="已有编辑、付款或关联，请先核对 / 編集・支払い・関連付けを確認してください"
        require(t.tripUuid==row.target&&ledger.dao.activity(b,a)!!.signature()==batch.activityHash){conflict}
        val state=state(b,a)
        val live=TravelWork(state.plan,state.prep)
        val versions=plans.editions(b,a)
        batch.editions.forEach{(id,hash)->
            require(versions.any{it.id==id}&&digest(encoded(plans.load(b,a,id).decode()))==hash){conflict}
        }
        require(batch.addedPlaces.none{places.hasAlias(b,it)}){conflict}
        if(batch.created||batch.attached){
            val s=ledger.snapshot(ledger.dao.book(b)!!).first()
            val removableActivity=s.features?.activeActivityId!=a&&s.eventActivities.none{it.activityId==a}&&
                s.reserves.none{it.activityId==a}&&s.treats.none{it.activityId==a}&&s.sharedPayments.none{it.activityId==a}
            require(t.revision==batch.revision&&live==batch.after&&(batch.attached||removableActivity)&&
                s.sharedPayments.none{it.tripId==a}&&s.draft?.travelPayment?.activity!=a&&dao.home(b).first()?.selectedActivityId!=a&&
                versions.none{it.id!=CURRENT&&it.id !in batch.editions&&it.reason!="DEPARTURE"}){conflict}
            dao.purge(b,a)
            if(!batch.attached){
                ledger.dao.participants(b,a).forEach{ledger.dao.removeParticipant(b,a,it.friendId)}
                exchange.removeActivity(b,a)
            }
        }else{
            val result=WorkMerger(emptyMap(),undo=true).run(batch.after,live,batch.before).result
            val p=result.plan
            val changed=batch.after.plan.nodes.filter{it !in batch.before.plan.nodes}.map{it.id}.toSet()
            val modified=changed+batch.after.plan.moves.filter{it !in batch.before.plan.moves}.map{it.id}+
                batch.after.plan.orders.filter{it !in batch.before.plan.orders}.flatMap{o->listOf(o.id)+o.segments.map{it.id}}+
                batch.after.plan.costs.filter{it !in batch.before.plan.costs}.map{it.target}
            require(live.plan.costs.none{c->c.target in modified&&state.accounts.locked(c)}){conflict}
            require(live.plan.facts.none{it.node in changed}&&p.selected.values.none{it in batch.editions}&&
                p.moves.none{it.active&&(it.from in changed||it.to in changed)&&it !in batch.before.plan.moves}&&
                p.costs.none{it.target in changed&&it !in batch.before.plan.costs}&&
                result.prep.items.all{c->c.order==null||p.orders.any{it.id==c.order}}){conflict}
            state.accounts.checkTerms(live.plan,p)
            result.checkGraph()
            versions.filter{it.id in batch.editions}.forEach{plans.remove(it)}
            store(t,p)
            dao.save(PrepRow(b,a,planJson.encodeToString(result.prep)))
            places.assets(b,a).first().filter{it.id in batch.addedFiles}.forEach{require(it.rev==1L&&plans.assets(b,it.id).isEmpty()){conflict};places.remove(it)}
            places.favorites(b,a).first().filter{it.placeId in batch.addedFavorites}.forEach{require(it.rev==1L){conflict};places.remove(it)}
            plans.collect(b,a)
            val prior=batch.settingsBefore
            if(prior!=null&&prior!=batch.settingsAfter){
                val activity=ledger.dao.activity(b,a)!!
                require(t.metadata(activity)==batch.settingsAfter){conflict}
                ledger.dao.putActivity(prior.activity(activity))
            }
            touch((if(prior!=null&&prior!=batch.settingsAfter)prior.trip(t)else t).copy(planRev=t.planRev+1))
        }
        for(id in batch.addedPlaces){
            val place=places.get(b,id)?:continue
            val held=removal(place)
            if(!held.archiveOnly&&place.rev==1L&&held.assets.isEmpty()&&held.links.isEmpty()){
                places.delete(place)
            }
        }
        exchange.update(row.copy(state="UNDONE",payload=""))
        exchange.undone(row.id)
    }}
    ledger.collectUnusedMedia()
}

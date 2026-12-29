package com.yohaku.expensetracker.data.command

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID

fun TravelResultRow.answer()=readCommandDocument<TravelAnswer>(data)
fun TravelResultRow.selection()=commandJson.decodeFromString<TravelEdits>(edits)

internal fun validatePackageChanges(original:TripPackage,received:TripPackage,description:TravelChanges,target:TravelTarget){
    val a=original.manifest
    val z=received.manifest
    require(a.copy(baseRootHash=z.baseRootHash,exportedAt=z.exportedAt,exportId=z.exportId,entries=z.entries,rootHash=z.rootHash)==z&&a.exportId!=z.exportId){
        "行程基线或授权已变化，请重新办理 / 元の旅程か許可範囲が変わりました。再依頼してください"}
    for((v,p) in original.versions){
        val (meta,plan)=received.versions.entries.single{it.key.uid==v.uid}
        require(meta.copy(part=v.part)==v&&(v.uid==original.manifest.activeVersionUid||plan==p)){
            "${v.name} · 方案版本不一致，请重新办理 / プランの版が一致しません。再依頼してください"}
    }
    val p=original.work
    val q=received.work
    val changed=mutableSetOf<String>()
    val removed=mutableSetOf<String>()
    val permitted=target.nodes.filterNot{it.locked}.map{it.uid}.toSet()
    val old=p.nodes.associateBy{it.id}
    val now=q.nodes.associateBy{it.id}
    val added=now.keys-old.keys
    val editable=permitted+added
    val reason="超出授权范围，请重新选择日期和站点 / 許可した日付と予定を選び直してください"
    require(p.copy(nodes=q.nodes,moves=q.moves,costs=q.costs)==q){reason}
    for((id,n) in old)if(id !in now){
        require(id in permitted&&!p.locked(n)&&n.photos.isEmpty()&&n.date in target.days){reason+" · "+n.title}
        removed+=id
    }
    for((id,n) in now){
        val prev=old[id]
        if(n==prev)continue
        require(id in editable&&n.date in target.days&&(prev==null||prev.date in target.days&&!p.locked(prev))){reason+" · "+n.title}
        val allowed=(prev?:Stop(id,n.date,n.title)).copy(title=n.title,date=n.date,time=n.time,minutes=n.minutes,place=n.place,revision=n.revision)
        require(n==allowed&&n.order==null&&n.start==null&&
            (prev?.revision==n.revision||prev?.photos.isNullOrEmpty()&&(n.place==null&&n.revision==null||original.header.places.any{it.version==n.revision&&it.uid==n.place&&it.fields.any{f->f.path=="name"}}))){
            "请保留锁定内容及已授权地点 / 固定内容と許可した場所を保持してください · "+n.title}
        changed+=id
    }
    fun frozen(plan:Itinerary)=plan.nodes.map{it.id}.filter{it !in editable}
    require(frozen(p)==frozen(q)){reason}
    for(date in target.days){
        val shared=p.stops(date).map{it.id}.filter{now[it]?.date==date}
        val next=q.stops(date).map{it.id}.filter{it in shared}
        shared.forEachIndexed{i,id->if(next[i]!=id&&id in permitted)changed+=id}
    }
    val pairs=q.days.flatMap{q.stops(it.date).pairs()}.associateBy{it.first.id to it.second.id}
    val routes=q.moves.associateBy{it.id}
    val prices=q.costs.associateBy{it.id}
    val oldRoutes=p.moves.associateBy{it.id}
    val oldPrices=p.costs.associateBy{it.id}
    val repriced=mutableSetOf<String>()
    for(m in p.moves)require(m.id in routes){"请保留原路段并标为待补 / 元の経路を保持してください"}
    for(m in q.moves){
        val prev=oldRoutes[m.id]
        val adjacent=pairs[m.pair]?.let{(a,b)->m.matches(a,b)}==true
        require(!m.active||adjacent){"路段端点不相邻，请重新选择 / 隣接する予定を選択してください · "+m.summary}
        if(m==prev)continue
        val detached=prev!=null&&!adjacent&&prev.active&&m==prev.copy(active=false)&&
            (m.from in editable||m.to in editable)
        require(m.order==null&&(detached||m.from in editable&&m.to in editable&&adjacent&&m.active&&
            (prev==null||prev.pair==m.pair)&&m.date in target.days&&m.transit.isEmpty()&&m.departure==null&&m.arrival==null&&
            m.mode in Vehicle.entries.map{it.name}+listOf("WALK","CAR","BIKE","BICYCLE","TRANSIT")&&(m.minutes?:-1)>=0&&
            m.meters==null&&m.walk==null&&m.wait==0&&m.buffer==0&&(m.fares.isEmpty()&&m.selected==null||m.fares.keys==setOf("CASH")&&m.selected=="CASH"))){reason}
        if(!detached)repriced+=m.id
        changed+=m.id
    }
    val priced=editable+q.moves.filter{it.active&&it.order==null&&it.from in editable&&it.to in editable}.map{it.id}
    for(c in p.costs)if(c.id !in prices){
        require(c.target in priced&&!c.committed){reason+" · "+c.title}
        removed+=c.id
    }
    for(c in q.costs){
        val prior=oldPrices[c.id]
        if(c==prior)continue
        require(c.target in priced&&(prior==null||prior.target==c.target&&!prior.committed)&&!c.committed&&!c.cancelled&&c.related.isEmpty()&&
            c.dates.isEmpty()&&c.category==null&&c.categoryName.isEmpty()&&c.quote.rate==null&&c.quote.count==1&&
            !c.quote.perPerson&&c.quote.mode=="UNKNOWN"&&c.quote.id==c.id+":quote"&&c.quote.createdAt==0L&&
            c.quote.portions.size==1&&c.quote.portions.single().let{it.kind=="ESTIMATE"&&it.id==c.id+":portion"&&it.due==null&&it.payer==original.header.members.first()&&
                it.shares==distribute(requireNotNull(c.amount).minor,original.header.members)}){reason+" · "+c.title}
        changed+=c.id
    }
    for(id in repriced){
        val m=routes.getValue(id)
        val fare=m.selected?.let{m.fares[it]}
        require(q.costs.find{it.target==id}?.amount==fare){"新路段与估价不一致 / 経路と運賃が一致しません"}
    }
    require(changed.sorted()==description.changed.sorted()&&removed.sorted()==description.removed.sorted()&&
        (changed.isNotEmpty()||removed.isNotEmpty())){"说明与实际变更不符，请重新办理 / 変更内容が一致しません。再依頼してください"}
}

private inline fun <reified T> CommandStep.typed()=commandJson.decodeFromJsonElement<T>(input)
internal suspend fun TravelRepository.planProposal(auth:TravelAuthorization,answer:TravelAnswer,edits:TravelEdits,
    transfers:List<CloudTransferEntity>,options:ImportOptions):ImportReview=db.withTransaction{
    val ctx=auth.context
    val target=ctx.trip
    require(ctx.book_id==options.book&&target?.tripUuid==options.target?.tripUuid&&
        (options.target==null||options.target.bookId==ctx.book_id&&options.target.activityId==target?.activityId))
    val grant=TravelRegistry.forSubmission(ctx)
    val steps=edits.selected(requireNotNull(answer.plan))
    grant.validate(steps)
    require(steps.isNotEmpty()){"请选择要应用的项目 / 適用する項目を選んでください"}
    if(ctx.goal=="LIBRARY"){
        require(options.target==null)
        val locations=steps.map{step->
            require(step.command=="place.save")
            val location=step.typed<SuggestLocation>()
            val version=newKey()
            val fields=PlaceFields(location.name,category=location.category,address=location.address).also{it.validate()}
            PortablePlace(newKey(),version,fields.values().map{(k,v)->ProjectedField(k,v,version,"USER","USER",TravelProjection.uses("USER"))},
                Preference(),groups=listOf(location.group).filter{it.isNotBlank()})
        }
        val manifest=TripManifest(tripUuid=answer.plan_id,exportId=answer.plan_id,exportedAt=0,baseRevision=1,scope=TripScope(),
            selectedVersions=emptyList(),entries=emptyList(),rootHash=digest(encoded(steps)))
        val header=TripHeader(answer.summary,"","",ctx.zoneId,"GROUP",ctx.bookCurrency,null,emptyList(),emptyList(),
            "TRANSIT",null,null,null,"NORMAL",Preparation(),locations,emptyMap())
        val work=TravelWork(Itinerary(),Preparation())
        return@withTransaction ImportReview(TripPackage(manifest,header,emptyMap(),emptyList(),emptyMap()),options.copy(mode=ImportMode.LIBRARY),work,work,
            locations.map{TravelDifference(it.uid,it.values().name,"","—",it.values().address,false,true)},IdMap(),null,emptyMap(),work,newKey(),ctx.bookCurrency)
    }
    val create=steps.singleOrNull{it.command=="trip.create"}?.typed<CreateJourney>()
    require((target==null)==(create!=null)){"请保留新建旅行步骤并补齐日期 / 旅の作成手順を残して日付を入力してください"}
    val start=target?.startDate?:requireNotNull(create?.startDate){"请补齐开始日期 / 開始日を入力してください"}
    val end=target?.endDate?:requireNotNull(create?.endDate){"请补齐结束日期 / 終了日を入力してください"}
    require(start.isNotBlank()&&end.isNotBlank()&&start<=end){"请按顺序填写起止日 / 開始日と終了日を順に入力してください"}
    val dates=TravelDates(start,end)
    require(dates.days<=5000){"旅期过长，请分段办理 / 期間が長すぎます。分割してください"}
    val zone=target?.zone?:create!!.zone
    val days=target?.days?.toSet()?:dates.dates().map{it.toString()}.toSet()
    val name=target?.name?:create!!.name
    // Legacy drafts may contain a placeholder calendar but no actual departure date.
    val undated=answer.plan.steps.firstOrNull{it.command=="trip.create"}?.typed<CreateJourney>()?.startDate.isNullOrBlank()
    val placeholder=if(create!=null&&undated)answer.plan.steps.filter{it.command in setOf("node.save","tripDay.save")}
        .mapNotNull{it.input["date"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)}.filterNot{it in days}.minOrNull() else null
    fun calendar(step:CommandStep,date:String,number:Int?):String{
        val offset=when{
            step.id in edits.inputs&&date in days->return date
            number!=null->number.toLong()-1
            date in days->return date
            placeholder!=null&&date.isNotBlank()->java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(placeholder),java.time.LocalDate.parse(date))
            else->return ""
        }
        return if(offset in 0 until dates.days)java.time.LocalDate.parse(start).plusDays(offset).toString().takeIf{it in days}.orEmpty()else ""
    }
    val outputs=mutableMapOf<String,String>()
    val routes=mutableMapOf<String,SuggestRoute>()
    val locations=mutableListOf<PortablePlace>()
    val kept=mutableListOf<TripAsset>()
    val files=mutableMapOf<String,File>()
    val groups=mutableSetOf<String>()
    val seed=answer.plan_id
    fun id(key:String)=UUID.nameUUIDFromBytes("$seed/$key".toByteArray()).toString()
    fun resolve(v:JsonElement):String=if(v is JsonPrimitive){
        val key=v.content
        require(target?.nodes?.any{it.uid==key}==true){"请重选授权站点 / 許可した予定を選び直してください"}
        key
    }else outputs.getValue(commandJson.decodeFromJsonElement<CommandRef>(v).ref)
    fun retain(key:String?):String?{
        if(key==null||key !in edits.keep)return null
        val meta=auth.sources.single{it.sourceUid==key&&it.role=="SOURCE"&&!it.placeOnly}
        val f=File(transfers.single{it.name==meta.name&&it.sha256==meta.sha256}.path)
        require(f.isFile&&f.length()==meta.bytes&&com.yohaku.expensetracker.data.cloud.sha256(f)==meta.sha256){"${meta.name} · 资料已变更，请重新补件 / 元の資料を再度追加してください"}
        if(kept.none{it.uid==key})kept+=TripAsset(key,meta.name,meta.mime,meta.bytes,meta.sha256,"TICKET",null,null,
            "MATERIAL","USER",TravelProjection.uses("MATERIAL"))
        files[meta.sha256]=f
        return key
    }
    val current=options.target?.let{t->require(editableTrip(t.bookId,t.activityId)==t){"${ctx.trip?.name} · 旅行已变化，请重新核对 / 旅程が変わりました。確認し直してください"};state(t.bookId,t.activityId)}
    val members=options.target?.let{dao.members(it.bookId,it.activityId).filter{m->m.active}.map{m->m.id}}?:
        List(requireNotNull(create).people.also{require(it in 1..500){"${name} · 人数须为 1 到 500 / 人数は 1～500 人です"}}){id("member-$it")}
    var p=auth.baseline?.plan?:Itinerary(days=dates.dates().map{DayPlan(it.toString(),zone=zone)}.toList(),
        base=ctx.bookCurrency,basis=create!!.basis)
    var prep=auth.baseline?.prep?:Preparation()
    val me=members.first()
    val costTargets=mutableSetOf<String>()
    fun price(key:String,title:String,amount:TravelPrice,count:Int=1,perPerson:Boolean=false){
        require(costTargets.add(key)){"${title} · 每项请只选一笔估价 / 同じ項目の見積りは一件を選んでください"}
        val quote=Quote(amount,count,perPerson,id=id("quote-$key"),createdAt=0).allocate(members,me)
        p=p.price(Cost(key,title,quote.copy(portions=quote.portions.map{it.copy(id=id("portion-$key"))}),id=id("cost-$key")),key)
    }
    // Recheck the final edited selection. Resolve only disclosed revisions in this
    // ledger. They are references, never imported places or undo-owned creations.
    val versions=grant.placeVersions(steps,ctx)
    val pinned=versions.chunked(400).flatMap{places.pinned(ctx.book_id,it)}.associateBy{it.id}
    require(pinned.keys==versions){"原地点版本已失效，请重新办理 / 元の場所の版がありません。依頼し直してください"}
    data class Site(val uid:String,val version:String)
    fun place(key:JsonElement?):Site?=when(val ref=key.travelPlaceRef()){
        null->null
        is TravelPlaceRef.Submitted->pinned.getValue(ref.version).let{Site(it.placeId,it.id)}
        is TravelPlaceRef.Created->locations.single{it.uid==outputs.getValue(ref.step.ref)}.let{Site(it.uid,it.version)}
    }
    for(step in steps){
        val key=id(step.id)
        outputs[step.id]=key
        when(step.command){
            "trip.create"->require(step==steps.first()){"请把新建旅行放在第一步 / 先に旅を作成してください"}
            "place.save"->{
                val d=step.typed<SuggestLocation>()
                val version=id(step.id+"/revision")
                val values=PlaceFields(d.name,category=d.category,address=d.address).also{it.validate()}.values()
                locations+=PortablePlace(key,version,values.map{(k,v)->ProjectedField(k,v,version,"USER","AI · "+answer.plan_id.take(8),
                    TravelProjection.uses("USER"),k=="address")},Preference(),groups=listOf(d.group).filter{it.isNotBlank()})
            }
            "tripDay.save"->{
                val raw=step.typed<SuggestDay>()
                val d=raw.copy(date=calendar(step,raw.date,raw.dayNumber))
                if(d.date.isEmpty()){
                    p=p.insert(Stop(key,"",d.title,kind="NOTE"))
                    continue
                }
                p=p.copy(days=p.days.map{if(it.date==d.date)it.copy(title=d.title,start=d.start,zone=d.zone?:it.zone)else it})
            }
            "node.move","node.unplace"->{
                val m=step.typed<MoveNode>()
                val label=p.nodes.find{it.id==m.uid}?.title.orEmpty()
                require(target?.nodes?.any{it.uid==m.uid&&!it.locked}==true){"${label} · 请重选未锁定站点 / 固定されていない予定を選択してください"}
                val date=if(step.command=="node.unplace")"" else m.date.also{require(it in days){"${label} · ${it} 不在所选旅期，请改日期 / 期間内の日付を選び直してください"}}
                require(m.before==null||target.nodes.any{it.uid==m.before&&it.date==date}){"${label} · 请重选同一天的后续站点 / 同じ日の次の予定を選び直してください"}
                p=p.transfer(setOf(m.uid),date,before=m.before)
                outputs[step.id]=m.uid
            }
            "day.exchange"->{
                val d=step.typed<ExchangeDays>()
                require(d.first in days&&d.second in days&&d.first!=d.second){"${d.first} · ${d.second} · 请重选两个不同日期 / 異なる二日を選択してください"}
                require((p.stops(d.first)+p.stops(d.second)).all{n->n.system||target?.nodes?.any{it.uid==n.id&&!it.locked}==true}){
                    "${d.first} · ${d.second} · 有未授权或锁定站点，请核对 / 未選択または固定済みの予定を確認してください"}
                p=p.swap(d.first,d.second)
            }
            "node.save"->{
                val raw=step.typed<SuggestStop>()
                val n=raw.copy(date=calendar(step,raw.date,raw.dayNumber))
                require(n.date.isNotBlank()||n.uid==null){"${n.title} · 请重新选择授权日期 / 許可した日付を選び直してください"}
                val before=n.uid?.let{uid->
                    require(target?.nodes?.any{it.uid==uid&&!it.locked}==true){"${n.title} · 站点已锁定或未授权 / 予定が固定済みまたは対象外です"}
                    p.nodes.single{it.id==uid&&!p.locked(it)}
                }
                val site=place(n.place)
                val title=before?.returnedTitle(target?.nodes?.find{it.uid==before.id}?.title,n.title)?:n.title
                val revised=(before?:Stop(key,n.date,n.title)).copy(date=n.date,title=title,time=n.time,minutes=n.minutes,
                    mode=if(n.date.isBlank())"ORDER" else if(n.fixed)"FIXED" else if(n.minutes==null)"ORDER" else "FLEX",zone=n.zone?:before?.zone,
                    place=site?.uid?:before?.place,revision=site?.version?:before?.revision,start=null,end=null)
                    .returnedSite(before,pinned[site?.version])
                outputs[step.id]=revised.id
                p=p.insert(revised)
            }
            "booking.attach"->{
                val v=step.typed<AttachOrder>()
                val order=p.orders.singleOrNull{it.id==v.order}
                require(order!=null&&target?.orders?.any{it.uid==order.id}==true&&current?.plan?.orders?.find{it.id==order.id}==order){
                    "订单未授权或已变化，请重新选择 / 予約が対象外または変更済みです。選び直してください"}
                val proof=requireNotNull(retain(v.sourceUid)){"${order.title} · 请勾选保留凭证 / 証明書の保存を選んでください"}
                p=p.copy(orders=p.orders.map{if(it==order)it.copy(assets=(it.assets+proof).distinct())else it})
            }
            "booking.save"->{
                val d=step.typed<SuggestOrder>()
                require(d.start.date in days){"${d.title} · ${d.start.date} 不在所选旅期，核对真实订单日期 / 期間外です。予約日を確認してください"}
                require(d.type in setOf("STAY","TRANSPORT","MEAL","ENTRY","PASS","OTHER","INSURANCE")){"${d.title} · 请核对预订类型 / 予約の種類を確認してください"}
                val site=place(d.place)
                val stay=if(d.type=="STAY"){
                    val out=requireNotNull(d.end){"${d.title} · 请填写退房时间 / チェックアウト日時を入力してください"}
                    require(out.date>d.start.date&&out.instant>d.start.instant){"${d.title} · 请核对入住与退房日期 / 宿泊日を確認してください"}
                    Stay(d.start,out,room=d.room)
                }else null
                require((d.type=="TRANSPORT")==d.segments.isNotEmpty()){"${d.title} · 请核对交通分段 / 乗車区間を確認してください"}
                val segments=d.segments.mapIndexed{i,s->
                    require(s.depart.date in days&&s.arrive.instant>=s.depart.instant){"${s.from} → ${s.to} · 请核对出发日及到达时刻 / 出発日と到着時刻を確認してください"}
                    s.copy(id=id("$key/$i"),origin=null,destination=null,seats=emptyMap(),state=null,replaces=null,originRev=null,destinationRev=null)
                }
                val order=Order(key,d.title,d.type,"PENDING",site?.uid,site?.version,d.address,reference=d.reference,
                    people=members,count=members.size,start=d.start.takeIf{stay==null&&segments.isEmpty()},end=d.end.takeIf{stay==null&&segments.isEmpty()},
                    note=d.note,cancelBy=d.cancelBy,stay=stay,segments=segments,assets=listOfNotNull(retain(d.sourceUid)))
                p=p.reserve(order,0)
            }
            "route.save"->routes[key]=step.typed<SuggestRoute>()
            "route.select"->{
                val choice=step.typed<SelectRoute>()
                require(choice.route.output=="route")
                val r=routes.getValue(outputs.getValue(choice.route.ref))
                val from=resolve(r.from);val to=resolve(r.to)
                require(target?.from==null||target.from==from&&target.to==to){"${r.summary} · 端点已变化，请重选区间 / 区間を選び直してください"}
                val date=p.nodes.single{it.id==from}.date
                require(date in days&&groups.add("$from/$to")&&(r.group==null||groups.add(r.group))){"同一区间只能选择一条路线 / 同じ区間は一つの経路を選択してください"}
                val old=p.moves.singleOrNull{it.active&&it.from==from&&it.to==to}
                require(old?.order==null&&p.stops(date).pairs().any{it.first.id==from&&it.second.id==to}){"${r.summary} · 请选相邻且未订的两站 / 隣接する未予約の予定を選んでください"}
                val move=Move(from,to,old?.id?:key,r.mode,r.minutes,wait=r.wait,summary=(listOf(r.summary)+r.transfers).joinToString(" → "),
                    departure=r.depart,arrival=r.arrive,fares=r.fare?.let{mapOf(r.fareKind to it)}.orEmpty(),selected=r.fare?.let{r.fareKind})
                outputs[step.id]=move.id
                val previous=old?.let{m->p.costs.find{it.target==m.id}}
                require(previous==null||previous.quote.declared==0L&&current?.accounts?.locked(previous)!=true){
                    "${previous?.title} · 已有付款或预留，先核对原路段 / 支払いや確保額を確認してください"}
                p=p.withMove(move)
                if(previous!=null&&r.fare==null)p=p.price(null,move.id)
                if(r.fare!=null)price(move.id,r.summary,r.fare)
            }
            "tripCost.save"->{
                val c=step.typed<SuggestPrice>()
                val dest=resolve(c.target)
                require(p.nodes.any{it.id==dest&&!p.locked(it)}||p.orders.any{it.id==dest&&!it.confirmed}||p.moves.any{it.id==dest&&it.order==null}){"${c.title} · 请选未锁定的估价对象 / 固定されていない対象を選択してください"}
                price(dest,c.title,c.amount,c.count,c.perPerson)
            }
            "checkItem.save"->{
                val d=step.typed<SuggestCheck>()
                val order=d.order?.let(::resolve)
                require(order==null||p.orders.any{it.id==order}){"${d.title} · 请一并选择关联订单 / 関連する予約も選択してください"}
                prep=prep.copy(items=prep.items+CheckItem(d.title,d.group,d.packing,d.quantity,due=d.due,order=order,id=key))
            }
            "reminder.save"->{
                val d=step.typed<SuggestAlert>()
                val o=resolve(d.target)
                require(p.orders.any{it.id==o}&&d.kind in setOf("start","stay","out","cancel","sale")){"请为提醒重新选择订单和时间 / 通知する予約と日時を選び直してください"}
                prep=prep.copy(rules=prep.rules+("$o/${d.kind}" to AlertRule(false,d.minutes)))
            }
            "ticket.save"->{
                val d=step.typed<SuggestTicket>()
                val order=resolve(d.order)
                require(p.orders.any{it.id==order}){"${d.title} · 请一并选择关联订单 / 関連する予約も選択してください"}
                val proof=retain(d.sourceUid)?.let{Proof(it,page=d.page)}
                p=p.copy(tickets=p.tickets+Ticket(key,d.title,"FILE","CANDIDATE",order,members,proofs=listOfNotNull(proof)))
            }
            else->error(step.command)
        }
    }
    p=p.anchors().reconcile()
    val photoConflicts=mutableListOf<TravelDifference>()
    if(current!=null){
        val requested=p
        p=requested.keepPhotoSites(requireNotNull(auth.baseline).plan,current.plan,photoConflicts)
        if(photoConflicts.isNotEmpty()){
            val excluded=requested.requiredPlaces()-p.requiredPlaces()
            locations.removeAll{it.uid in excluded}
        }
    }
    p.validatePlan();prep.validate()
    val edition=TripEdition("work","WORK",name,0,1,emptyList(),null,"","")
    val scope=TripScope(originalsConfirmed=true,notes=p.orders.map{it.id}.toSet(),references=p.orders.map{it.id}.toSet(),assets=kept.map{it.uid}.toSet(),fields=locations.associate{it.version to it.fields.map{f->f.path}.toSet()})
    val manifest=TripManifest(tripUuid=target?.tripUuid?:seed,exportId=seed,exportedAt=0,baseRevision=1,scope=scope,
        selectedVersions=listOf("work"),entries=emptyList(),rootHash=digest(encoded(steps)))
    val header=TripHeader(name,start,end,zone,p.basis,p.base,create?.budgetMinor,members,create?.cities.orEmpty(),
        "TRANSIT",null,null,null,"NORMAL",prep,locations,emptyMap())
    val pkg=TripPackage(manifest,header,mapOf(edition to p),kept,files)
    if(current==null)return@withTransaction reviewImport(pkg,options)
    val local=TravelWork(current.plan,current.prep)
    val baseline=requireNotNull(auth.baseline)
    val result=WorkMerger(edits.choices,bundleRoutes=true,removed=(baseline.plan.costs.map{it.id}-p.costs.map{it.id}.toSet()).map{"cost/$it"}.toSet()).run(baseline,local,TravelWork(p,prep))
    val checked=result.result.pauseNewAlerts(local,zone)
    val notices=(photoConflicts+result.differences).toMutableList()
    val pending=checked.plan.moves.filter{m->m.active&&m.order==null&&m.fares.isEmpty()&&local.plan.costs.any{it.target==m.id}&&checked.plan.costs.none{it.target==m.id}}
    pending.forEach{m->notices+=TravelDifference("fare/"+m.id,"待补票价 / 運賃未定","",local.plan.costs.first{it.target==m.id}.amount?.display().orEmpty(),"—",false,true,required=true)}
    val next=checked.plan
    require(current.plan.days.map{it.date}==next.days.map{it.date}&&current.plan.nodes.filter{current.plan.locked(it)&&!it.system}.all{it in next.nodes}){
        "旅期或锁定项目已变化，请重新核对 / 期間または固定予定が変更されました。確認し直してください"}
    require(current.plan.orders.filter{it.confirmed}.all{old->next.orders.any{it.copy(assets=old.assets)==old&&it.assets.containsAll(old.assets)}}&&next.nodes.all{n->n.order==null||next.orders.any{it.id==n.order}}){"请保留已订项目及关联订单 / 予約済みの予定と関連する予約を残してください"}
    for(m in next.moves.filter{it.active})require(next.stops(m.date.orEmpty()).pairs().any{(a,b)->m.matches(a,b)&&m.pair==(a.id to b.id)}){
        "${m.summary} · 路段已变化，请重选相邻站点 / 隣接する予定を選び直してください"}
    current.accounts.checkTerms(current.plan,next)
    next.validatePlan();result.result.prep.validate()
    val ids=IdMap(members.associateWith{it},locations.associate{it.uid to it.uid},locations.associate{it.version to it.version},
        kept.associate{it.uid to it.uid})
    val previous=exchange.previous(options.book,manifest.tripUuid,current.trip.tripUuid)
    val permittedScope=scopeFor(pkg,options.copy(choices=edits.choices),current.trip,next,ids,mapOf(edition to p),null,notices,false,proposal=true)
    val filesDeclined=kept.map{it.uid}.toSet()-permittedScope.files
    val selected=checked.copy(plan=next.withoutFiles(filesDeclined))
    ImportReview(pkg,options,local,selected,notices,ids,null,mapOf(edition to p),selected,newKey(),p.base,scope=permittedScope,priorReceipt=previous?.id,
        placeRoots=pinned.values.map{it.placeId}.distinct().associateWith{places.canonical(ctx.book_id,it)})
}

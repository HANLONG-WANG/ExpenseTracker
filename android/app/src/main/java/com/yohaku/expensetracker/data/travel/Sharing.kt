package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.encodeToString

data class ShareInput(val payer:String,val people:List<String>,val total:Money,val base:Money?,val title:String,val date:String,
    val mode:TreatSplitMode,val weights:Map<String,String>,val category:String?=null,val id:String?=null,val event:String?=null,val followShares:Boolean=false,val treatId:String?=null)
data class ShareReview(val before:BookSnapshot,val trip:Trip,val input:ShareInput,val after:BookSnapshot,
    val payment:SharedPayment?,val treat:PreparedTreat?,val parts:List<OwnerPart>,
    val portionId:String?=null,val impacts:List<TravelImpact> = emptyList(),val projects:List<Pair<String,Boolean>> = emptyList())

private suspend fun TravelRepository.prepareSharing(t:Trip,input:ShareInput):ShareReview=db.withTransaction{
    val (b,a)=t
    require(editableTrip(b,a)==t)
    val s=ledger.snapshot(ledger.dao.book(b)!!).first()
    val roster=dao.members(b,a)
    val members=roster.associateBy{it.party()}
    val (payer,people,total,base,title,date,mode,weights,category,id,event)=input
    // Travel payments made by a friend can be backed by the original activity treat.
    // Keep that identity, including its existing refund and cost links, on edit.
    input.treatId?.let{key->
        require(id==null && event==null && !input.followShares && "ME" in people)
        val original=s.liveTreats(a).single{it.id==key&&it.eventId==null}
        val priorCategory=db.moneyDao().treatCategories(b,a).find{it.treatId==key}?.categoryId
        require(category==null||category==priorCategory||s.categories.any{it.id==category&&it.kind=="EXPENSE"&&s.categoryEnabled(category)})
        val request=OtherTreatInput(a,payer,total,requireNotNull(base){"请填写折合金额 / 換算額を入力してください"},
            date,title,people-"ME",mode,weights,original.id)
        val prepared=ledger.prepareTreat(b,a,null,request,request.friendIds,mode,weights)
        val next=s.copy(treats=s.treats.filterNot{it.id==key}+prepared.treat,
            allocations=s.allocations.filterNot{it.treatId==key}+prepared.allocations)
        return@withTransaction ShareReview(s,t,input,next.replay(next.source(prepared.treat),ledger.clock.millis()),null,prepared,emptyList())
    }
    val old=id?.let{key->s.sharedPayments.single{it.id==key&&it.activityId==a&&it.deletedAt==null}}
    val prior=old?.let{s.parts(it).map{v->v.party}+it.payer}.orEmpty()
    require(people.isNotEmpty()&&people.distinct()==people&&(people+payer).all{members[it]?.active==true||it in prior}){
        "请选择付款人与参与人 / 支払者と参加者を選択してください"
    }
    // A historical guest and the explicitly linked friend may not both be added to a split.
    require(roster.none{m->people.count{m.includesParty(it)}>1}){
        "同一位同行人只能选择一次 / 同じ同行者は一度だけ選択してください"
    }
    require(title.isNotBlank()&&total.minor>0&&LocalDate.parse(date).toString()==date)
    require((payer=="ME")== (event!=null))
    if(old!=null)require(old.eventId==event)
    if(event!=null){
        val e=s.activityExpenses(a).single{it.id==event}
        require(e.currency==total.currency.name&&e.amountMinor==total.minor&&e.baseMinor==base?.minor&&e.date==date)
        require(s.treats.none{it.eventId==event}&&s.sharedPayments.none{it.eventId==event&&it.id!=id})
    }
    require(category==null||s.categories.any{it.id==category&&it.kind=="EXPENSE"&&(s.categoryEnabled(it.id)||it.id==old?.categoryId)})
    require(base==null||base.currency.name==s.book.currency&&base.minor>0)
    require(total.currency.name!=s.book.currency||total==base)
    val shares=treatPortions(total,people,mode,weights)
    val bases=base?.let{shares.pieces(it.minor)}
    val formal=if(event!=null)people.any{members[it]?.friendId!=null}
        else members[payer]?.friendId!=null&&people.any{it=="ME"&&shares[people.indexOf(it)]>0}
    require(!formal||base!=null){"正式往来需要本位币金额 / やり取りには基準通貨額が必要です"}
    if(formal&&id==null&&event!=null&&"ME" in people&&people.all{it=="ME"||members[it]?.friendId!=null}){
        val prepared=ledger.prepareTreat(b,a,s.eventById.getValue(event),null,people-"ME",mode,weights)
        val next=s.copy(treats=s.treats+prepared.treat,allocations=s.allocations+prepared.allocations)
        return@withTransaction ShareReview(s,t,input,next.replay(next.source(prepared.treat),ledger.clock.millis()),null,prepared,emptyList())
    }
    if(formal&&id==null&&event==null&&payer in people&&people.all{it=="ME"||members[it]?.friendId!=null}){
        val request=OtherTreatInput(a,payer,total,base!!,date,title,people-"ME",mode,weights)
        val prepared=ledger.previewOtherTreat(b,request).change
        val next=s.copy(treats=s.treats+prepared.treat,allocations=s.allocations+prepared.allocations)
        return@withTransaction ShareReview(s,t,input,next,null,prepared,emptyList())
    }
    val row=SharedPayment(b,id?:uid(),a,event,a.takeUnless{formal},payer,members[payer]?.friendId,title,date,total.currency.name,
        total.minor,base?.minor,category.takeIf{event==null},mode.name,(old?.revision?:0)+1)
    val parts=people.mapIndexed{i,key->OwnerPart(b,row.id+":"+key,row.id,key,members[key]?.friendId,i,shares[i],bases?.get(i),weights[key])}
    val next=s.copy(sharedPayments=s.sharedPayments.filter{it.id!=id}+row,ownerParts=s.ownerParts.filter{it.splitId!=id}+parts)
    ShareReview(s,t,input,next.replay(next.source(row),ledger.clock.millis()),row,null,parts)
}
suspend fun TravelRepository.previewSharing(t:Trip,input:ShareInput,portionId:String?=null):ShareReview=db.withTransaction{
    val prepared=prepareSharing(t,input).copy(portionId=portionId)
    val prior=ledger.tripBasis(prepared.before,listOf(t.activityId))
    var result=prepared
    ledger.previewDeclarationWrite(prepared.before,validate=true){
        saveSharing(prepared,portionId)
        val source=prepared.payment?.let{prepared.after.source(it)}?:prepared.after.source(prepared.treat!!.treat)
        val data=db.accountsFor(t)
        val row=data.payments.find{it.activeKey==source.key}
        val costs=readWork(t).effective()
        val projects=data.links.filter{it.paymentId==row?.id}.map{l->
            (costs.find{it.id==l.costId}?.title?:source.title) to (row?.state=="VALID")
        }
        val after=ledger.snapshot(prepared.before.book).first()
        result=prepared.copy(impacts=ledger.tripChanges(after,prior),projects=projects)
    }
    result
}

suspend fun TravelRepository.commitSharing(review:ShareReview,portionId:String?=review.portionId)=db.withTransaction{
    val checked=prepareSharing(review.trip,review.input)
    require(checked.before.reviewState()==review.before.reviewState()){"分摊已改变 / 分担が変更されました"}
    require(review.portionId==null||review.portionId==portionId)
    saveSharing(checked,portionId)
}

private suspend fun TravelRepository.saveSharing(checked:ShareReview,portionId:String?){
    val review=checked
    val money=db.moneyDao()
    val (b,a)=review.trip
    val treat=checked.treat
    if(treat!=null){
        ledger.writeTreat(treat)
        ledger.persistRefunds(checked.before,checked.after)
        val event=treat.treat.eventId
        if(event==null){
            val previous=money.treatCategories(b,a).find{it.treatId==treat.treat.id}
            val category=review.input.category
            if(category!=null)money.save(TreatCategory(b,previous?.id?:uid(),a,treat.treat.id,category))
            else previous?.let{money.remove(it)}
        }
        if(portionId==null){
            val key=event?:treat.treat.id
            if(money.source(b,key).isEmpty())touch(review.trip)else ledger.recheckPayment(b,key)
        }
    }else{
        val payment=requireNotNull(checked.payment)
        money.save(payment)
        checked.before.ownerParts.filter{it.splitId==payment.id&&it !in checked.parts}.forEach{money.remove(it)}
        checked.parts.forEach{money.save(it)}
        ledger.persistRefunds(checked.before,checked.after)
        val key=payment.eventId?:payment.id
        if(portionId==null){if(money.source(b,key).isEmpty())touch(review.trip) else ledger.recheckPayment(b,key)}
    }
    if(portionId!=null){
        val amount=review.input.total.minor
        val id=treat?.treat?.eventId?:treat?.treat?.id?:requireNotNull(checked.payment).let{it.eventId?:it.id}
        val c=readWork(review.trip).effective().single{cost->cost.quote.portions.any{it.id==portionId}}
        require(c.amount?.currency==review.input.total.currency.name){"不同币种请先记付款再手动关联 / 通貨が異なるため支払い記録の後に関連付けてください"}
        val planned=if(review.input.followShares){
            val part=c.quote.portions.single{it.id==portionId}
            db.accountsFor(review.trip).plannedShares(part,dao.members(b,a),amount)
        }else emptyMap()
        val line=MatchLine(portionId,amount,amount,assigned=planned)
        ledger.recheckPayment(b,id,PaymentRequest(review.trip.tripUuid,a,review.trip.revision,listOf(line),review.input.followShares))
    }
}
suspend fun TravelRepository.shareDeleted(t:Trip,id:String,deleted:Boolean)=db.withTransaction{
    val (b,a)=t
    require(editableTrip(b,a)==t)
    val s=ledger.snapshot(ledger.dao.book(b)!!).first()
    val old=s.sharedPayments.single{it.id==id&&it.activityId==a}
    require(old.eventId==null)
    db.moneyDao().save(old.copy(deletedAt=if(deleted)ledger.clock.millis()else null,revision=old.revision+1))
    if(db.moneyDao().source(b,id).isEmpty())touch(t)else ledger.recheckPayment(b,id,restoring=!deleted)
}
suspend fun TravelRepository.connectFunds(t:Trip,part:String,reserveId:String?,occurrenceId:String?)=db.withTransaction{
    val (b,a)=t
    require(editableTrip(b,a)==t)
    val m=db.moneyDao()
    val prior=m.fundLinks(b,a).find{it.id==part}
    val cost=readWork(t).effective().single{it.quote.portions.any{v->v.id==part}}
    val portion=cost.quote.portions.single{it.id==part}
    require(cost.committed&&!cost.cancelled&&portion.payer==dao.members(b,a).single{it.kind=="ME"}.id)
    val occurrence=occurrenceId?.let{ledger.dao.occurrence(b,it)!!}
    require(occurrence==null||occurrence.status=="PENDING"&&occurrence.activityId==a)
    val reserve=reserveId?.let{ledger.dao.reserve(b,it)!!}
    require(reserve==null||reserve.activityId==a&&reserve.active)
    val links=m.fundLinks(b,a).filter{it.id!=part}
    require(links.none{reserveId!=null&&it.reserveId==reserveId||occurrenceId!=null&&it.occurrenceId==occurrenceId}){
        "这项资金已关联其他付款期次 / 別の支払いに関連付けられています"
    }
    require(reserve?.occurrenceId==null||reserve.occurrenceId==occurrenceId){
        "请同时选择已有预留对应的固定支出 / 確保に対応する固定費も選択してください"
    }
    if(reserve!=null&&occurrence!=null){
        require(reserve.date.take(7)==occurrence.scheduledDate.take(7)&&occurrence.baseMinor!=null){
            "请先按月拆分或调整预留 / 同じ月に分けて確保してください"
        }
        val s=ledger.snapshot(ledger.dao.book(b)!!).first()
        require(s.reserves.none{it.id!=reserve.id&&it.occurrenceId==occurrence.id}){
            "这期固定支出已有其他预留 / この回の固定費は確保済みです"
        }
        ledger.dao.putReserve(reserve.copy(occurrenceId=occurrence.id))
    }
    if(reserve!=null||occurrence!=null)m.save(FundLink(b,part,a,reserveId,occurrenceId))
    else prior?.let{m.remove(it)}
    touch(t)
}

internal suspend fun TravelRepository.freezeDay(t:Trip,plan:Itinerary,accounts:TripAccounts):TripAccounts {
    val local=plan.today(ledger.clock.instant(),t.defaultZone)
    if(local.phase!=Phase.TODAY)return accounts
    val today=local.day.date
    if(plan.days.none{it.date==today})return accounts
    val missing=listOf("PAID","MINE","GROUP").filter{mode->accounts.openings.none{it.date==today&&it.basis==mode}}
    if(missing.isEmpty())return accounts
    val (b,a)=t
    val s=ledger.snapshot(ledger.dao.book(b)!!).first()
    val members=dao.members(b,a)
    // Rebuild the opening projection, including the obligations today's payments replaced.
    // Adding today's cash to the current free amount would count a covered payment twice.
    val todayKeys=s.paymentSources(a).filter{it.date==today}.map{it.key}.toSet()
    val rows=accounts.payments.filter{it.activeKey in todayKeys}.map{it.id}.toSet()
    val initial=accounts.copy(payments=accounts.payments.filterNot{it.id in rows},links=accounts.links.filterNot{it.paymentId in rows})
    val before=s.copy(
        events=s.events.filterNot{e->when(e.kind){
            "EXPENSE"->e.date==today&&s.activityByEvent[e.id]==a
            "REFUND"->(s.settlementByEvent[e.id]?.settlementDate?:e.date)==today
            else->false
        }},
        expenseComponents=s.expenseComponents.filterNot{it.date==today},
        treats=s.treats.filterNot{it.eventId==null&&it.date==today},
        sharedPayments=s.sharedPayments.filterNot{it.eventId==null&&it.date==today},
        refundRules=s.refundRules.filterNot{it.eventId==null&&it.date==today})
    val new=missing.mapNotNull{mode->
        val prior=before.travelTotals(t,plan,initial,members,mode)
        val partial=!prior.complete
        val result=if(partial)s.travelTotals(t,plan,accounts,members,mode)else prior
        val free=result.free?.takeIf{result.complete}?:return@mapNotNull null
        val covered=result.points.filter{it.kind in setOf("CLAIM","DUE")}.groupBy{it.key}.mapValues{(_,v)->v.sumOf{it.base}}
        DayOpening(b,"$a:$today:$mode",a,today,mode,free,plan.days.count{it.date>=today},ledger.json.encodeToString(covered),t.revision,partial)
    }
    new.forEach{db.moneyDao().save(it)}
    return accounts.copy(openings=accounts.openings+new)
}

suspend fun TravelRepository.updateBudget(t:Trip,s:BookSnapshot,basis:String,cap:Long?,exclude:Boolean)=db.withTransaction{
    val (b,a)=t
    require(editableTrip(b,a)==t&&basis in listOf("MINE","PAID","GROUP")&&(cap==null||cap>=0))
    require(ledger.snapshot(ledger.dao.book(b)!!).first().reviewState()==s.reviewState()){"预算已改变 / 予算が変更されました"}
    val activity=s.activities.single{it.id==a}
    ledger.dao.putActivity(activity.copy(budgetMinor=cap,excludeMonthly=exclude))
    touch(t.copy(budgetBasis=basis))
}

internal suspend fun LedgerRepository.refreshSharing(e:EventEntity,activity:String?,hasTreat:Boolean,redistributeTo:Long?=null) {
    val m=db.moneyDao()
    val payment=m.shared(e.bookId,e.id)?:return
    require(!hasTreat&&payment.activityId==activity&&e.kind=="EXPENSE"&&payment.currency==e.currency){
        "请先在原活动解除分摊 / 元のシーンで分担を解除してください"
    }
    val parts=m.parts(e.bookId,payment.id)
    payment.repriced(e,parts,redistributeTo).forEach{m.save(it)}
    m.save(payment.copy(title=e.merchant.ifBlank{payment.title},date=e.date,amountMinor=e.amountMinor,
        baseMinor=e.baseMinor,revision=payment.revision+1))
}

internal fun SharedPayment.repriced(e:EventEntity,parts:List<OwnerPart>,redistributeTo:Long?):List<OwnerPart>{
    val currency=Currency.valueOf(e.currency)
    val revise=e.amountMinor!=amountMinor&&mode=="AMOUNTS"
    val shares=when {
        e.amountMinor==amountMinor->parts.map{it.minor}
        revise->{
            require(redistributeTo==e.amountMinor){"请先确认按原比例调整分摊 / 元の比率で分担を変更することを確認してください"}
            parts.map{it.minor}.pieces(e.amountMinor)
        }
        else->treatPortions(Money(currency,e.amountMinor),parts.map{it.party},TreatSplitMode.valueOf(mode),
            parts.associate{it.party to it.weight.orEmpty()})
    }
    val bases=shares.pieces(e.baseMinor)
    return parts.mapIndexed{i,part->part.copy(minor=shares[i],baseMinor=bases[i],
        weight=if(revise)Money(currency,shares[i]).decimal.toPlainString()else part.weight)}
}

fun BookSnapshot.unshare(event:String):BookSnapshot {
    val payment=sharedPayments.single{it.eventId==event}
    val next=copy(sharedPayments=sharedPayments-payment,ownerParts=ownerParts.filterNot{it.splitId==payment.id})
    return next.replay(next.source(eventById.getValue(event)),0L)
}

data class UnshareReview(val before:BookSnapshot,val event:String,val after:BookSnapshot,val impacts:List<TravelImpact>)

suspend fun LedgerRepository.previewUnshare(before:BookSnapshot,event:String)=db.withTransaction{
    val prior=tripBasis(before,listOfNotNull(before.activityByEvent[event]))
    var impacts=emptyList<TravelImpact>()
    previewDeclarationWrite(before,validate=true){
        unshare(before,event)
        impacts=tripChanges(snapshot(before.book).first(),prior)
    }
    UnshareReview(before,event,before.unshare(event),impacts)
}

suspend fun LedgerRepository.commitUnshare(review:UnshareReview)=db.withTransaction{
    require(!changedTrips(review.impacts)){"分摊已改变 / 分担が変更されました"}
    unshare(review.before,review.event)
}

suspend fun LedgerRepository.unshare(before:BookSnapshot,event:String)=db.withTransaction{
    val b=before.book.id
    require(snapshot(dao.book(b)!!).first().reviewState()==before.reviewState())
    val next=before.unshare(event)
    db.moneyDao().remove(before.sharedPayments.single{it.eventId==event})
    persistRefunds(before,next)
    recheckPayment(b,event)
}

/** An explicit user decision, never a heuristic merge by date or amount. */
data class TreatMatch(val before:BookSnapshot,val after:BookSnapshot,val trip:Trip,
    val split:SharedPayment,val treat:TreatEntity,val old:TripPayment?,val allocations:List<CostLink>,val projects:List<ProjectChange>)

suspend fun TravelRepository.previewTreatMatch(t:Trip,split:String,treat:String):TreatMatch=db.withTransaction{
    val (b,a)=t
    require(editableTrip(b,a)==t)
    val s=ledger.snapshot(ledger.dao.book(b)!!).first()
    val from=s.sharedPayments.single{it.id==split&&it.activityId==a&&it.deletedAt==null&&it.eventId==null}
    val to=s.liveTreats(a).single{it.id==treat&&it.eventId==null}
    require(from.currency==to.currency&&from.amountMinor==to.amountMinor){"请核对原币金额 / 元の金額を確認してください"}
    val accounts=db.accountsFor(t)
    val previous=accounts.payments.singleOrNull{it.splitId==from.id}
    require(previous==null||accounts.payments.none{it.treatId==treat}){
        "请先解除重复的分配 / 重複する割り当てを先に解除してください"
    }
    val next=s.copy(sharedPayments=s.sharedPayments-from,ownerParts=s.ownerParts.filterNot{it.splitId==split},
        refundRules=s.refundRules.map{if(it.splitId==split)it.copy(splitId=null,treatId=treat,sequence=null,revision=it.revision+1)else it})
    val source=next.source(to)
    val replayed=next.replay(source,ledger.clock.millis())
    val old=accounts.links.filter{it.paymentId==previous?.id}
    val resolved=source.resolve(old.map{it.line()},previous,old)
    val cells=source.grid(resolved.map{it.line})
    val links=old.mapIndexed{i,row->row.copy(allocation=resolved[i].allocation,cells=ledger.json.encodeToString(cells[i]),baseMinor=cells[i].sumOf{it.base},revision=row.revision+1)}
    replayed.netGrid(source,links)
    val titles=readWork(t).costs.associate{it.id to it.title}
    val changed=accounts.copy(payments=accounts.payments.map{
        if(it==previous)it.copy(originalParts=ledger.json.encodeToString(source.originalParts()))else it
    },links=accounts.links-old.toSet()+links)
    TreatMatch(s,replayed,t,from,to,previous,links,accounts.projectRows(titles).changes(changed.projectRows(titles)))
}

suspend fun TravelRepository.commitTreatMatch(review:TreatMatch)=db.withTransaction{
    val value=previewTreatMatch(review.trip,review.split.id,review.treat.id)
    require(value.before.reviewState()==review.before.reviewState())
    val (b,a)=value.trip
    val dao=db.moneyDao()
    val to=value.treat
    ledger.persistRefunds(value.before,value.after)
    value.old?.let{old->
        dao.save(old.copy(splitId=null,treatId=to.id,activeKey=old.activeKey?.let{"T:"+to.id},sourceRevision=to.revision,originalParts=ledger.json.encodeToString(value.after.source(to).originalParts())))
        value.allocations.forEach{dao.save(it)}
    }
    value.split.categoryId?.let{category->
        if(dao.treatCategories(b,a).none{it.treatId==to.id})dao.save(TreatCategory(b,uid(),a,to.id,category))
    }
    dao.remove(value.split)
    touch(value.trip)
}

suspend fun TravelRepository.treatCategory(t:Trip,expected:BookSnapshot,id:String,category:String?)=db.withTransaction{
    val (b,a)=t
    require(editableTrip(b,a)==t)
    val s=ledger.snapshot(ledger.dao.book(b)!!).first()
    require(s.reviewState()==expected.reviewState()&&s.liveTreats(a).any{it.id==id&&it.eventId==null})
    require(category==null||s.categories.any{it.id==category&&it.kind=="EXPENSE"&&s.categoryEnabled(category)})
    val m=db.moneyDao()
    val old=m.treatCategories(b,a).singleOrNull{it.treatId==id}
    if(category==null)old?.let{m.remove(it)}else m.save(TreatCategory(b,old?.id?:uid(),a,id,category))
    touch(t)
}

/** A partial payment draws from each beneficiary's unfilled order-currency share. Use the
 * original price, never the net after refunds, for the amount already covered. */
internal fun TripAccounts.plannedShares(part:Portion,members:List<Member>,amount:Long):Map<String,Long>{
    val roster=members.associateBy{it.id}
    val weights=part.shares.toMutableMap()
    val owners=buildMap{
        for(id in weights.keys)for(key in roster.getValue(id).partyKeys())put(key,id)
    }
    links.filter{it.portionId==part.id&&active(it)}.forEach{link->
        val cells=link.parts()
        // Apportion in the original order before resolving aliases. A claim must
        // never move a rounding unit from one beneficiary to another.
        val covered=cells.map{it.original}.pieces(link.orderMinor)
        cells.forEachIndexed{i,v->owners[v.party]?.let{id->
            weights[id]=(weights.getValue(id)-covered[i]).coerceAtLeast(0)
        }}
    }
    val positive=weights.filterValues{it>0}
    require(positive.isNotEmpty()){"请核对剩余份额 / 残りの分担を確認してください"}
    return positive.keys.map{roster.getValue(it).party()}.zip(positive.values.toList().pieces(amount)).toMap()
}

internal data class PlannedEntry(val request:PaymentRequest?,val treat:PreparedTreat?,val shared:SharedPayment?,val rows:List<OwnerPart>)

internal suspend fun LedgerRepository.plannedEntry(event:EventEntity,request:PaymentRequest):PlannedEntry {
    val b=event.bookId
    val a=request.activity
    val repo=TravelRepository(this)
    val t=repo.editableTrip(b,a)
    require(t.tripUuid==request.trip&&t.revision==request.revision){"费用计划已变化，请重新选择 / 費用計画が変更されました"}
    val members=db.travelDao().members(b,a)
    val accounts=db.accountsFor(t)
    val parts=repo.readWork(t).effective().flatMap{it.quote.portions}.associateBy{it.id}
    val totals=linkedMapOf<String,Long>()
    val lines=request.lines.map{line->
        val values=accounts.plannedShares(parts.getValue(line.portion),members,line.original)
        values.forEach{(k,v)->totals[k]=Math.addExact(totals[k]?:0,v)}
        line.copy(assigned=values)
    }
    val extra=event.amountMinor-totals.values.sum()
    require(extra>=0){"分配超过原款 / 元の支払額を超えています"}
    if(extra>0)totals["ME"]=(totals["ME"]?:0)+extra
    require(totals.keys.all{k->members.any{it.party()==k&&it.active}}){"有同行人已退出，请重新核对分摊 / 離脱した同行者の分担を確認してください"}
    return allocateEntry(event,a,totals,request.copy(lines=lines))
}

internal suspend fun LedgerRepository.allocateEntry(event:EventEntity,a:String,totals:Map<String,Long>,result:PaymentRequest?):PlannedEntry{
    val b=event.bookId
    val members=db.travelDao().members(b,a)
    val friends=dao.participants(b,a).map{it.friendId}.toSet()
    require(totals.keys.all{k->k=="ME"||k in friends||members.any{it.active&&it.party()==k}}){
        "请选择本活动的成员 / このシーンのメンバーを選択してください"
    }
    if(totals.keys==setOf("ME"))return PlannedEntry(result,null,null,emptyList())
    val weights=totals.mapValues{Money(Currency.valueOf(event.currency),it.value).decimal.toPlainString()}
    if("ME" in totals&&totals.keys.all{it=="ME"||it in friends}){
        val treat=prepareTreat(b,a,event,null,totals.keys.toList()-"ME",TreatSplitMode.AMOUNTS,weights)
        return PlannedEntry(result,treat,null,emptyList())
    }
    val payment=SharedPayment(b,uid(),a,event.id,a.takeUnless{totals.keys.any{it in friends}},"ME",null,
        event.merchant,event.date,event.currency,event.amountMinor,event.baseMinor,null,TreatSplitMode.AMOUNTS.name)
    val bases=totals.values.toList().pieces(event.baseMinor)
    val rows=totals.entries.mapIndexed{i,(key,n)->OwnerPart(b,payment.id+":"+key,payment.id,key,
        key.takeIf{it in friends},i,n,bases[i],weights[key])}
    return PlannedEntry(result,null,payment,rows)
}

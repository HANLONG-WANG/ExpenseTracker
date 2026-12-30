package com.yohaku.expensetracker.data.command

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.model.TreatSplitMode
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.*
import kotlinx.serialization.json.*

private val finance=setOf("payment.link","payment.unlink","companion.save","refund.allocate","fund.link")
@Serializable internal data class TravelInverse(val action:String,val settings:TripSettings,val enabled:Boolean,
    val start:String,val end:String,val money:List<UndoRowChange>,val visit:String?,val selection:SelectedFacts,
    val home:String?=null,val memberIds:List<String> = emptyList())
internal data class TravelOperation(val trip:Trip,val step:CommandStep,val grant:TravelTarget,val planId:String,
    val expected:String="",val now:Long)
internal data class ActionOutcome(val row:ExchangeRow,val comparison:String,val effects:List<TravelDifference>)

internal suspend fun TravelRepository.selectedFacts(t:Trip,goal:String,ids:Set<String>,events:Set<String>,projection:SharedPlaces?=null):SelectedFacts{
    val (b,a)=t
    val s=ledger.snapshot(ledger.dao.book(b)!!).first()
    val accounts=db.accountsFor(t)
    val roster=dao.members(b,a).filter{it.active}
    val plan=readWork(t)
    val check=dao.preparation(b,a)?.read()?:Preparation()
    val items=if(goal=="checkItem.complete")check.items.filter{it.id in ids}.map{FactRef(it.id,it.title,it.packed.toLong())}else emptyList()
    val versions=if(goal in setOf("version.restore","alternative.apply"))plans.editions(b,a).filter{
        it.id in ids&&it.reason in setOf("NAMED","ALT","DEPARTURE","BEFORE_REPLACE","BEFORE_RESTORE")
    }.map{FactRef(it.id,it.name,revision=it.revision)}else emptyList()
    val selected=if(goal in finance)s.activityExpenses(a).filter{it.id in events}else emptyList()
    val payments=selected.map{FactRef(it.id,it.date,it.amountMinor,it.currency,it.revision.toLong())}
    val members=if(goal in setOf("companion.save","member.save","refund.allocate"))roster.map{it.uid}else emptyList()
    val portions=if(goal in setOf("payment.link","fund.link","payment.unlink"))plan.costs.flatMap{cost->
        cost.quote.portions.filter{it.id in ids}.map{FactRef(it.id,cost.title,it.minor,cost.amount?.currency)}
    }else emptyList()
    val reserves=if(goal=="fund.link")s.reserves.filter{it.activityId==a&&it.id in ids&&it.active}
        .map{FactRef(it.id,it.name,it.amountMinor,s.book.currency)}else emptyList()
    val rules=s.refundRules.filter{it.originalEventId in events}
    val refunds=if(goal=="refund.allocate")rules.filter{it.id in ids}.map{FactRef(it.id,it.date,it.amountMinor,it.currency,it.revision.toLong())}else emptyList()
    val sources=accounts.payments.filter{it.eventId in events}
    val links=accounts.links.filter{link->sources.any{it.id==link.paymentId}||portions.any{it.uid==link.portionId}}
    val guard=digest(buildJsonObject{
        put("payments",encoded(sources));put("links",encoded(links))
        put("refunds",encoded(rules));put("funds",encoded(accounts.funds.filter{it.id in ids}))
        put("party",encoded(roster.map{it.uid to it.rev}))
        put("preferences",t.budgetBasis+"|"+t.defaultMode+"|"+t.startTime+"|"+t.walkLimit)
    })
    // Rechecking an already sealed action compares local facts and sends nothing.
    fun List<FactRef>.safe()=onEach{projection?.checked(it.title)}
    return SelectedFacts(members,portions.safe(),items.safe(),versions.safe(),refunds,reserves.safe(),payments,guard)
}

private suspend fun TravelRepository.recheck(t:Trip,action:String,facts:SelectedFacts):SelectedFacts{
    val ids=(facts.editions+facts.refunds+facts.checks+facts.portions+facts.reserves).map{it.uid}.toSet()
    return selectedFacts(t,action,ids,facts.payments.map{it.uid}.toSet())
}
private class Trial(val result:ActionOutcome):RuntimeException(null,null,false,false)

internal suspend fun TravelRepository.actionReview(auth:TravelAuthorization,answer:TravelAnswer,edits:TravelEdits,options:ImportOptions):ImportReview{
    val steps=edits.selected(requireNotNull(answer.plan))
    val c=auth.context
    TravelRegistry(c.allowedActions).validate(steps)
    val step=steps.single()
    val target=requireNotNull(c.trip)
    val trip=requireNotNull(options.target)
    require(!edits.alternative&&step.command==c.goal&&target.tripUuid==trip.tripUuid)
    val operation=TravelOperation(trip,step,target,answer.plan_id,now=ledger.clock.millis())
    val preview=try{db.withTransaction{throw Trial(performAction(operation))}}catch(e:Trial){e.result}
    val batch=preview.row.batch()
    val manifest=TripManifest(tripUuid=trip.tripUuid,exportId=answer.plan_id,exportedAt=operation.now,
        baseRevision=trip.revision,scope=TripScope(),selectedVersions=listOf("work"),entries=emptyList(),rootHash=preview.comparison)
    val header=TripHeader(target.name,target.startDate,target.endDate,target.zone,trip.budgetBasis,c.bookCurrency,null,
        emptyList(),emptyList(),trip.defaultMode,null,null,null,trip.walkPreference,Preparation(),emptyList(),emptyMap())
    return ImportReview(TripPackage(manifest,header,emptyMap(),emptyList(),emptyMap()),options,batch.before,batch.after,preview.effects,
        IdMap(),null,emptyMap(),batch.before,answer.plan_id,c.bookCurrency,operation.copy(expected=preview.comparison))
}

private suspend fun TravelRepository.changeDates(t:Trip,d:AdjustDates){
    require(TravelDates(d.startDate,d.endDate).days<=5000)
    val (b,a)=t
    val s=ledger.snapshot(ledger.dao.book(b)!!).first()
    val active=s.availableActivities.single{it.id==a&&!it.ended}
    val currency=Currency.valueOf(s.book.currency)
    val limits=s.activityBudgets.filter{it.activityId==a}.associate{it.categoryId to Money(currency,it.amountMinor)}
    val review=ledger.previewActivity(b,ActivityInput(active.name,d.startDate,d.endDate,active.budgetMinor?.let{Money(currency,it)},
        limits,active.excludeMonthly,id=a,shift=d.shift))
    require(ledger.commitActivity(review))
}

internal suspend fun TravelRepository.performAction(op:TravelOperation):ActionOutcome{
    val (t,step,grant,planId,_,now)=op
    val (b,a)=t
    val before=details(b,a)!!
    val action=step.command
    val facts=requireNotNull(grant.selection)
    require(t==before.trip&&grant.tripUuid==t.tripUuid&&grant.enabled==t.enabled&&t.planRev==grant.planRev&&
        (t.enabled||action=="trip.setEnabled")&&recheck(t,action,facts)==facts){"授权对象已变化，请重新办理 / 対象が変わりました。依頼をやり直してください"}
    val activity=ledger.dao.activity(b,a)!!
    require(!activity.ended&&activity.deletedAt==null&&activity.startDate==grant.startDate&&activity.endDate==grant.endDate)
    val s=ledger.snapshot(ledger.dao.book(b)!!).first()
    val home=dao.home(b).first()?.takeIf{it.selectedActivityId==a}?.mode
    val prior=TravelWork(readWork(t),dao.preparation(b,a)?.read()?:Preparation())
    val editions=plans.editions(b,a).map{it.id}
    val settings=before.settings()
    val journal=CommandUndoJournal(ledger,b)
    val money=if(action in finance)journal.travelMoneySnapshot()else emptyMap()
    val effects=mutableListOf<TravelDifference>()
    var visit:String?=null
    fun line(name:String,old:Any?,next:Any?){
        effects+=TravelDifference(action,name,"",old?.toString()?:"—",next?.toString()?:"—",false,true)
    }
    when(action){
        "trip.setEnabled"->{
            val value=commandJson.decodeFromJsonElement<EnableJourney>(step.input)
            require(value.enabled!=t.enabled&&s.draft?.travelPayment?.activity!=a)
            require(commit(if(value.enabled)preview(b,a,TripAction.SAVE,settings)else preview(b,a,TripAction.CLOSE)))
            line("旅行与提醒 / 旅と通知",t.enabled,value.enabled)
            if(!value.enabled)line("暂停提醒和桌面展示 / 通知と表示を停止",home,"OFF")
        }
        "trip.reschedule"->{
            val d=commandJson.decodeFromJsonElement<AdjustDates>(step.input)
            changeDates(t,d)
            line("日期 / 日程",activity.startDate+" – "+activity.endDate,d.startDate+" – "+d.endDate)
            line("固定预订与原付款日期不变 / 予約と支払日は変更なし",null,prior.plan.orders.size)
            val original=s.activityRecordCounts(activity)
            val updated=s.activityRecordCounts(activity.copy(startDate=d.startDate,endDate=d.endDate))
            if(original.outsideExpenses>0||updated.outsideExpenses>0)
                line("旅期外消费（保留关联） / 期間外の支出（関連を維持）",original.outsideExpenses,updated.outsideExpenses)
            if(original.outsideFriendPayments>0||updated.outsideFriendPayments>0)
                line("旅期外朋友付款（保留关联） / 期間外の友人の支払い（関連を維持）",original.outsideFriendPayments,updated.outsideFriendPayments)
        }
        "trip.settings"->{
            val d=commandJson.decodeFromJsonElement<AdjustTrip>(step.input)
            val next=settings.copy(basis=d.basis,mode=d.mode,startTime=d.startTime,walkLimit=d.walkLimit)
            require(commit(preview(b,a,TripAction.SAVE,next)))
            line("预算与交通 / 予算と移動",listOf(settings.basis,settings.mode,settings.startTime,settings.walkLimit),listOf(d.basis,d.mode,d.startTime,d.walkLimit))
        }
        "member.save"->{
            val n=commandJson.decodeFromJsonElement<AddMembers>(step.input).guests
            require(n in 1..100)
            require(commit(preview(b,a,TripAction.SAVE,settings.copy(guests=settings.guests+n))))
            line("匿名同行人 / 匿名の同行者",settings.guests,settings.guests+n)
        }
        "visit.set"->{
            val v=commandJson.decodeFromJsonElement<MarkVisit>(step.input)
            val n=prior.plan.nodes.single{it.id==v.uid}
            require(grant.nodes.any{it.uid==n.id}&&prior.plan.facts.none{it.node==n.id}&&v.arrival.date==n.date&&v.arrival.confirmed().instant.toEpochMilli()<=now)
            val fact=Actual(n.id,v.arrival.instant.toEpochMilli(),null,planId)
            val next=prior.plan.copy(facts=prior.plan.facts+fact)
            require(applyPlan(previewPlan(state(b,a),next,"FACT")))
            if(n.place!=null)visit=planId
            line("本人确认到访 / 訪問を確認 · "+n.title,null,v.arrival)
        }
        "checkItem.complete"->{
            val v=commandJson.decodeFromJsonElement<CompleteItem>(step.input)
            require(facts.checks.any{it.uid==v.uid})
            val item=prior.prep.items.single{it.id==v.uid}
            savePrep(t,prior.prep.copy(items=prior.prep.items.map{if(it.id==v.uid)it.copy(packed=v.packed)else it}))
            line(item.title,item.packed,v.packed)
        }
        "version.save","alternative.save"->{
            val name=commandJson.decodeFromJsonElement<VersionName>(step.input).name
            val dates=if(action=="version.save")emptyList()else grant.days.also{require(it.isNotEmpty())}
            saveVersion(state(b,a),name,dates,activate=false)
            line("保存版本 / 版を保存",null,name+" "+dates.joinToString())
        }
        "version.restore","alternative.apply"->{
            val v=commandJson.decodeFromJsonElement<ChooseVersion>(step.input)
            require(facts.editions.any{it.uid==v.uid}&&v.dates.isNotEmpty()&&v.dates.all{it in grant.days})
            val current=state(b,a)
            val version=current.versions.single{it.id==v.uid}
            require((action=="alternative.apply")== (version.reason=="ALT"))
            val restore=previewRestore(current,version,v.dates.toSet(),false,false,replaceOverlap=true)
            require(applyPlan(restore))
            line("应用版本 / 版の適用",null,version.name+" "+v.dates.joinToString())
        }
        "payment.link","payment.unlink"->{
            val attach=action=="payment.link"
            val value=if(attach)commandJson.decodeFromJsonElement<AllocatePayment>(step.input)else null
            val event=value?.event?:commandJson.decodeFromJsonElement<UnlinkPayment>(step.input).event
            require(facts.payments.any{it.uid==event}&&(value==null||facts.portions.any{it.uid==value.portion}))
            val lines=value?.let{listOf(MatchLine(it.portion,it.original,it.order))}.orEmpty()
            val payment=previewPayment(b,"E:"+event,PaymentRequest(t.tripUuid,a,t.revision,lines))
            val old=payment.previous.links.filter{it.paymentId==payment.existing?.id}
            require(old.all{link->facts.portions.any{it.uid==link.portionId}}&&payment.uses.isEmpty()&&payment.occurrences.isEmpty()&&payment.released.isEmpty())
            line(payment.source.title,old.map{payment.titles[it.costId] to it.originalMinor},payment.links.map{payment.titles[it.costId] to it.originalMinor})
            savePayment(payment)
        }
        "companion.save"->{
            val v=commandJson.decodeFromJsonElement<IndependentCost>(step.input)
            val member=before.members.single{it.uid==v.payer&&it.kind!="ME"&&it.active}
            require(v.payer in facts.members&&v.date in grant.days)
            val owner=member.party()
            val input=ShareInput(owner,listOf(owner),Money(Currency.valueOf(v.amount.currency),v.amount.minor),
                v.baseMinor?.let{Money(Currency.valueOf(s.book.currency),it)},v.title,v.date,TreatSplitMode.EQUAL,emptyMap())
            val review=previewSharing(t,input)
            require(review.treat==null&&review.payment?.tripId==a)
            commitSharing(review)
            line("同行人自费 / 同行者の支出 · "+v.title,null,v.amount.display())
        }
        "fund.link"->{
            val v=commandJson.decodeFromJsonElement<SelectFund>(step.input)
            require(facts.portions.any{it.uid==v.portion}&&(v.reserve==null||facts.reserves.any{it.uid==v.reserve}))
            val old=db.accountsFor(t).funds.find{it.id==v.portion}
            require(old?.occurrenceId==null&&(old==null||facts.reserves.any{it.uid==old.reserveId}))
            connectFunds(t,v.portion,v.reserve,null)
            line("预留 / 確保",facts.reserves.find{it.uid==old?.reserveId}?.title,facts.reserves.find{it.uid==v.reserve}?.title)
        }
        "refund.allocate"->{
            val v=commandJson.decodeFromJsonElement<AllocateRefund>(step.input)
            require(facts.payments.any{it.uid==v.event}&&facts.refunds.any{it.uid==v.refund})
            val p=s.source(s.eventById.getValue(v.event))
            val rule=s.refundRules.single{it.id==v.refund&&it.originalEventId==v.event&&it.status=="CONFIRMED"}
            val amounts=v.shares.associate{share->
                val member=before.members.single{it.uid==share.member&&it.uid in facts.members}
                val key=p.parts.single{member.includesParty(it.party)}.party
                key to TravelPrice(share.minor,p.currency).decimal.toPlainString()
            }
            require(amounts.size==v.shares.size)
            val choice=RefundChoice(if(amounts.isEmpty())"AUTO" else "ASSIGNED",amounts,rule.target)
            val next=s.replay(p,now,v.refund,choice)
            require(next.refundRules.filter{it !in s.refundRules}.all{r->facts.refunds.any{it.uid==r.id}}){"请选择受影响的后续退款 / 影響を受ける後続の返金を選択してください"}
            for(r in next.refundRules.filter{it !in s.refundRules}){
                line("退款 / 返金 · "+r.date,s.benefits(r.id).map{it.minor},next.benefits(r.id).map{it.minor})
            }
            ledger.persistRefunds(s,next)
            touch(t)
        }
        else->error("Unknown travel operation")
    }
    val updated=details(b,a)!!
    val next=TravelWork(readWork(updated.trip),dao.preparation(b,a)?.read()?:Preparation())
    val rows=if(action in finance)journal.changes(money,after=journal.travelMoneySnapshot())else emptyList()
    if(action in finance)require(rows.isNotEmpty()){"没有费用变更 / 費用の変更はありません"}
    val versions=plans.editions(b,a).filter{it.id !in editions&&it.id!=CURRENT}.associate{it.id to digest(encoded(plans.load(b,a,it.id).decode()))}
    val inverse=TravelInverse(action,settings,t.enabled,activity.startDate,activity.endDate,rows,visit,recheck(updated.trip,action,facts),home,
        updated.members.filter{n->before.members.none{it.id==n.id}}.map{it.id})
    val payload=ImportedBatch(IdMap(),prior,next,next,false,versions,emptyList(),emptyList(),updated.trip.revision,ledger.dao.activity(b,a)!!.signature(),inverse=inverse)
    val comparison=digest(buildJsonObject{
        put("step",encoded(step));put("before",encoded(prior));put("facts",encoded(facts))
        put("after",encoded(next.copy(plan=next.plan.copy(days=next.plan.days.map{it.copy(uid=null)}))))
        put("effects",encoded(effects.map{listOf(it.label,it.local,it.remote)}))
    })
    val row=ExchangeRow(b,planId,t.tripUuid,t.tripUuid,a,planId,comparison,action,now,grant.name,"APPLIED",storeCommandJson(commandJson.encodeToString(payload)))
    return ActionOutcome(row,comparison,effects)
}

internal suspend fun TravelRepository.reverseAction(row:ExchangeRow,batch:ImportedBatch){
    val b=row.bookId;val a=row.activity
    val inverse=requireNotNull(batch.inverse)
    val t=details(b,a)!!.trip
    val reason="目标或关联已改变，不能撤销 / 対象または関連が変更されました"
    val activity=ledger.dao.activity(b,a)!!
    require(t.tripUuid==row.target&&activity.signature()==batch.activityHash&&activity.deletedAt==null&&
        recheck(t,inverse.action,inverse.selection)==inverse.selection){reason}
    val current=TravelWork(readWork(t),dao.preparation(b,a)?.read()?:Preparation())
    when(inverse.action){
        in finance->{
            require(t.enabled){reason}
            CommandUndoJournal(ledger,b).restoreTravelMoney(inverse.money)
            touch(t)
        }
        "checkItem.complete"->savePrep(t,WorkMerger(emptyMap(),true).run(batch.after,current,batch.before).result.prep)
        "version.save","alternative.save"->{
            for((id,hash) in batch.editions){
                val e=plans.editions(b,a).single{it.id==id}
                require(t.baselineId!=id&&id !in current.plan.selected.values&&plans.editions(b,a).none{it.parent==id&&it.id !in batch.editions}&&
                    digest(encoded(version(t,id)))==hash){reason}
                plans.remove(e)
            }
            plans.collect(b,a)
            touch(t)
        }
        "visit.set"->{
            val created=batch.after.plan.facts.single{it !in batch.before.plan.facts}
            require(created in current.plan.facts&&current.plan.nodes.single{it.id==created.node} in batch.after.plan.nodes){reason}
            inverse.visit?.let{key->places.remove(dao.history(b).first().single{it.activityId==a&&it.id==key&&it.rev==1L})}
            store(t,current.plan.copy(facts=current.plan.facts-created))
            touch(t.copy(planRev=t.planRev+1))
        }
        "version.restore","alternative.apply"->{
            require(current.plan==batch.after.plan){reason}
            val undo=previewUndo(state(b,a))
            require(undo.after.nodes==batch.before.plan.nodes&&applyPlan(undo)){reason}
        }
        else->{
            require(t.revision==batch.revision&&current==batch.after){reason}
            if(inverse.action=="trip.reschedule"){
                changeDates(t,AdjustDates(inverse.start,inverse.end))
                val root=editableTrip(b,a)
                store(root,batch.before.plan)
            }else if(!inverse.enabled)require(commit(preview(b,a,TripAction.CLOSE)))
            else require(commit(preview(b,a,TripAction.SAVE,inverse.settings)))
            if(inverse.home!=null&&dao.home(b).first()==null)dao.save(TripHome(b,a,inverse.home))
        }
    }
}

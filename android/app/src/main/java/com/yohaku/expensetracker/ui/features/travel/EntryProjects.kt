package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable private fun activeTrip(s:BookSnapshot,a:String?,vm:AppViewModel):Trip?{
    if(a==null||s.features?.activityMode!=true||s.availableActivities.none{it.id==a})return null
    val trips by remember(s.book.id){vm.travel.dao.observeTrips(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    return trips.find{it.activityId==a&&it.enabled}
}

@Composable internal fun RecordTrip(s:BookSnapshot,e:EventEntity,vm:AppViewModel,open:(EventEntity)->Unit,begin:(EntryDraft)->Unit){
    val t=activeTrip(s,s.activityByEvent[e.id],vm)?:return
    val ui=rememberPlan(vm,s,t,e.date,{},{},{})?:return
    ui.record=open
    ui.begin=begin
    val source="E:"+e.id
    ui.state.accounts.assigned(source).forEach{l->
        val cost=ui.projects.find{it.id==l.costId}?:return@forEach
        YListRow(ui.p.projectLabel(cost),value=TravelPrice(l.orderMinor,l.orderCurrency).display(),onClick={ui.show("cost",l.costId)})
    }
    if(ui.available.size>1&&s.treats.none{it.eventId==e.id})
        YLink(word("同行人分摊","同行者と分担"),{ui.show("bill",source)})
    YLink(word("分配到旅行项目","旅の項目に割り当て"),{ui.show("link",source)})
    ui.Sheets()
}

@Composable internal fun TravelEntryOptions(s:BookSnapshot,d:EntryDraft,vm:AppViewModel,onPending:(Boolean)->Unit={}){
    if(d.kind!=EntryKind.EXPENSE&&d.kind!=EntryKind.REFUND)return
    val a=if(d.kind==EntryKind.REFUND)s.activityByEvent[d.originalEventId]else d.activityId
    val active=activeTrip(s,a,vm)
    if(d.kind==EntryKind.EXPENSE&&d.id!=null&&s.activityByEvent[d.id]!=a){
        val members by produceState<List<Member>>(emptyList(),active){active?.let{value=vm.travel.dao.members(it.bookId,it.activityId)}}
        MoveSplitOptions(s,d,members){vm.changeEntry(s.book.id,it)}
    }
    val amount=runCatching{AmountExpression.money(d.amount,d.originalCurrency?:Currency.valueOf(s.accounts.single{it.id==d.accountId}.currency))}.getOrNull()
    val split=d.id?.let{id->s.sharedPayments.singleOrNull{it.eventId==id&&it.activityId==a&&it.mode=="AMOUNTS"}}
    if(split!=null&&amount!=null&&amount.minor>0&&amount.currency.name==split.currency&&split.amountMinor!=amount.minor){
        val parts=s.parts(split)
        val revised=parts.map{it.minor}.pieces(amount.minor)
        val guests by produceState<List<Member>>(emptyList(),active){active?.let{value=vm.travel.dao.members(it.bookId,it.activityId)}}
        YToggle(word("按原比例调整分摊","元の比率で分担を変更"),d.redistributeTo==amount.minor,{
            vm.changeEntry(s.book.id,d.copy(redistributeTo=amount.minor.takeIf{_->it}))
        },Modifier.testTag("expense-redistribute"))
        parts.forEachIndexed{i,v->
            val name=s.partyName(v.party,guests.find{it.includesParty(v.party)})
            FactRow(name,amount.copy(minor=v.minor).display()+" → "+amount.copy(minor=revised[i]).display())
        }
    }
    val trip=active?:return
    val state by produceState<PlanState?>(null,trip){value=vm.travel.state(trip.bookId,trip.activityId)}
    val current=state?.takeIf{it.trip.tripUuid==trip.tripUuid}?:return
    val plan=current.plan
    val costs=plan.effective()
    fun change(next:EntryDraft)=vm.changeEntry(s.book.id,next)
    if(d.kind==EntryKind.REFUND){
        val links=current.accounts.assigned("E:"+d.originalEventId)
        if(links.size>1){
            val choice=d.refundChoice?:RefundChoice("AUTO")
            YSelect(word("退款项目","返金項目"),choice.target,listOf(null to word("按份额","比例配分"))+links.map{link->
                link.portionId as String? to (costs.find{it.id==link.costId}?.let{plan.projectLabel(it)}.orEmpty()+" · "+TravelPrice(link.originalMinor,d.originalCurrency!!.name).display())
            },{change(d.copy(refundChoice=choice.copy(target=it)))})
        }
        return
    }
    val charge=d.travelPayment
    if(charge!=null&&charge.revision!=trip.revision){
        YStatusLine(word("费用计划已变化","費用計画が変更されました"),word("重新选择","選び直す"),{change(d.copy(travelPayment=null))})
        return
    }
    val line=charge?.lines?.singleOrNull()
    val selected=costs.find{cost->cost.quote.portions.any{it.id==line?.portion}}
    val items=costs.flatMap{cost->cost.quote.portions.mapNotNull{v->
        val coverage=current.accounts.coverage(v,cost.cancelled)
        val left=coverage.unbooked.takeIf{it>0}?:coverage.remaining?:0
        if(left<=0||cost.amount==null)null else Triple(cost,v,left)
    }}
    fun update(lines:List<MatchLine>){
        val request=if(lines.isEmpty())null else PaymentRequest(trip.tripUuid,trip.activityId,trip.revision,lines,charge?.followShares==true)
        change(d.copy(travelPayment=request))
    }
    // Valid allocations already live in EntryDraft. Only raw input that cannot
    // be recovered from the draft needs a separate discard confirmation.
    var pending=false
    SideEffect{onPending(pending)}
    fun Fields.orderMinor(code:String)=runCatching{money("order",code)?.minor}.getOrNull()
    if(charge!=null&&charge.lines.size>1){
        val unit=amount?.currency?:d.originalCurrency?:Currency.valueOf(s.book.currency)
        charge.lines.forEach{part->
            val item=items.find{it.second.id==part.portion}
            YStatusLine(item?.first?.let{plan.projectLabel(it)}?:word("项目已变更","項目が変更されました"),word("解除","解除"),{update(charge.lines-part)})
            val code=item?.first?.amount?.currency?:return@forEach
            val f=fields(part.portion,unit.name,code,editing=false){
                this["paid"]=Money(unit,part.original).decimal.toPlainString()
                this["order"]=TravelPrice(part.order,code).input()
            }
            fun paidMinor()=runCatching{Money.parse(f["paid"],unit).minor}.getOrNull()
            if(paidMinor()!=part.original || unit.name!=code&&f.orderMinor(code)!=part.order)pending=true
            fun patch(next:MatchLine)=update(charge.lines.map{if(it.portion==next.portion)next else it})
            YField(word("分配原款","割当額")+" · "+unit.name,f["paid"],{value->
                f["paid"]=value
                val n=paidMinor()?:0
                patch(part.copy(original=n,order=if(unit.name==code)minOf(n,item.third)else part.order))
            },numeric=true,inputTag="project-amount-"+part.portion)
            if(unit.name!=code)YField(word("订单核销","予約の支払額")+" · "+code,f["order"],{value->
                f["order"]=value
                patch(part.copy(order=f.orderMinor(code)?:0))
            },numeric=true)
            if(current.accounts.funds.any{it.id==part.portion&&it.reserveId!=null})
                YToggle(word("使用预留","確保を使用"),part.useReserve,{patch(part.copy(useReserve=it))})
            YToggle(word("本次结清","今回で精算"),part.final,{patch(part.copy(final=it))})
            if(part.final)YField(word("差额原因","差額の理由"),part.reason,{patch(part.copy(reason=it))})
        }
        if(amount!=null)FactRow(word("未分配","未配分"),amount.copy(minor=amount.minor-charge.lines.sumOf{it.original}).display())
    }else if(line!=null){
        YStatusLine(selected?.let{plan.projectLabel(it)}?:word("项目已变更","項目が変更されました"),word("解除","解除"),{change(d.copy(travelPayment=null))})
        if(selected==null)return
        val code=selected.amount!!.currency
        val part=selected.quote.portions.single{it.id==line.portion}
        val cover=current.accounts.coverage(part)
        val expected=cover.unbooked.takeIf{it>0}?:cover.remaining?:0L
        val order=if(amount?.currency?.name==code)minOf(expected,amount.minor)else line.order
        val updated=line.copy(original=amount?.minor?:line.original,order=order)
        fun patch(next:MatchLine)=change(d.copy(travelPayment=charge.copy(lines=listOf(next))))
        LaunchedEffect(updated){if(updated!=line)patch(updated)}
        if(amount!=null&&(amount.currency.name!=code||amount.minor!=expected)){
            if(amount.currency.name!=code){
                val f=fields(part.id,code,editing=false){this["order"]=TravelPrice(line.order,code).input()}
                pending=f.orderMinor(code)!=line.order
                YField(word("订单核销","予約の支払額")+" · "+code,f["order"],{value->
                    f["order"]=value
                    patch(updated.copy(order=f.orderMinor(code)?:0))
                },numeric=true)
            }
            YToggle(word("本次结清","今回で精算"),line.final,{patch(updated.copy(final=it))})
            if(line.final)YField(word("差额原因","差額の理由"),line.reason,{patch(updated.copy(reason=it))})
        }
    }else if(d.id==null){
        val possible=s.placeMerchants.filter{it.merchantId==d.merchantId && it.locationId!=null}.map{it.placeId}.toSet()
        val nodes=plan.nodes.filter{n->n.date==d.date && !n.skipped && s.placeRoot(n.place) in possible}
        val options=items
        val matches=options.filter{(c,_,_)->nodes.any{it.id==c.target||it.order==c.target}}
        if(options.isNotEmpty())YSelect(if(matches.isEmpty())word("旅行项目","旅の項目")else word("关联今日行程","今日の旅程を関連付け"),"",
            listOf("" to word("暂不关联","関連付けなし"))+(matches+options).distinct().map{(c,v,left)->
                v.id to (plan.projectLabel(c)+" · "+c.amount!!.copy(minor=left).display())
            },{id->options.find{it.second.id==id}?.let{(_,v,left)->
                change(d.copy(travelPayment=PaymentRequest(trip.tripUuid,trip.activityId,trip.revision,listOf(MatchLine(v.id,left,left)),followShares=!d.treatEnabled)))
            }})
    }
    if(charge!=null){
        val members=vm.travel.dao
        val roster by produceState<List<Member>>(emptyList(),trip){value=members.members(trip.bookId,trip.activityId)}
        if(roster.isNotEmpty()&&!d.treatEnabled&&(roster.size>1||charge.followShares)){
            YToggle(word("沿用项目分摊","項目の分担を引き継ぐ"),charge.followShares,{change(d.copy(travelPayment=charge.copy(followShares=it)))})
            if(charge.followShares)for(l in charge.lines){
                val v=items.find{it.second.id==l.portion}?.second?:continue
                if(l.original>0)current.accounts.plannedShares(v,roster,l.original).forEach{(key,n)->
                    val label=s.partyName(key,roster.find{it.includesParty(key)})
                    FactRow(label,Money(amount?.currency?:d.originalCurrency?:Currency.valueOf(s.book.currency),n).display())
                }
            }
        }
        if(line!=null&&current.accounts.funds.any{it.id==line.portion&&it.reserveId!=null})
            YToggle(word("使用项目预留","項目の確保を使用"),line.useReserve,{update(listOf(line.copy(useReserve=it)))})
        val options=items.filter{(_,v,_)->charge.lines.none{it.portion==v.id}}
        if(options.isNotEmpty())YSelect(word("合付其他项目","他の項目もまとめて支払う"),"",
            listOf("" to word("选择项目","項目を選択"))+options.map{(c,v,n)->v.id to (plan.projectLabel(c)+" · "+c.amount!!.copy(minor=n).display())},
            {id->options.find{it.second.id==id}?.let{(_,v,n)->
                val lines=charge.lines.map{l->
                    val prior=items.find{it.second.id==l.portion}
                    if(line!=null&&prior!=null&&amount?.currency?.name==prior.first.amount!!.currency)
                        l.copy(original=minOf(l.original,prior.third),order=minOf(l.order,prior.third))else l
                }
                update(lines+MatchLine(v.id,n,n))
            }})
    }
}

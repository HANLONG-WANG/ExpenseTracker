package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

internal val LocalPlaceRecord=compositionLocalOf<((EventEntity)->Unit)?>{null}

@Composable private fun Prices(items:List<Cost>){
    for(c in items){
        val label=if(c.committed)word("订单金额","予約金額")else word("预计","見積もり")
        YText(label+" · "+c.amount!!.display(),14,color=LocalYohaku.current.accent)
    }
}

@Composable private fun Timed.range():String {
    val n=stop
    if(n.skipped)return word("已跳过","スキップ済み")
    val start=begin?:return travelText(R.string.travel_only_order)
    if(finish==null || finish==start)return start.clockAt(zone)
    val endZone=n.end?.zone?:zone
    val date=finish.atZone(ZoneId.of(endZone)).toLocalDate().toString()
    return start.clockAt(zone)+"–"+(if(date==n.date)"" else date+" ")+finish.clockAt(endZone)
}

@Composable internal fun PlanUi.PlaceArrangements(family:Set<String>) {
    val schedule=remember(p,family){p.atPlace(family)}
    YList {
        for(row in schedule.rows){
            val n=row.stop
            val minutes=if(row.begin!=null && row.finish!=null)row.begin.untilMinutes(row.finish) else n.minutes
            val facts=listOfNotNull(kindName(n.kind).ifBlank{null},
                minutes?.takeIf{it>0 && !n.skipped}?.let{word("$it 分钟","$it 分")},
                n.note.ifBlank{null}).joinToString(" · ")
            val canEdit=n.order==null && !n.system && p.facts.none{it.node==n.id}
            val range=row.range()
            val long=range.length>11
            YListRow(label(n.date),Modifier.testTag("place-stop-"+n.id),
                note=listOfNotNull(range.takeIf{long},facts.ifBlank{null}).joinToString(" · "),
                value=if(long)"" else range,openLabel=if(canEdit)word("编辑安排","予定を編集")else word("查看安排","予定を見る"),
                onClick={
                    select(n.date)
                    show(if(canEdit)"edit" else "node",n.id)
                },below={Prices(schedule.prices[n.id].orEmpty())})
        }
        for(o in schedule.bookings){
            YListRow(o.title,Modifier.testTag("place-order-"+o.id),
                note=listOfNotNull(word("关联预订","予約情報"),o.date).joinToString(" · "),status=statusName(o.state),
                onClick={show("order",o.id)},below={Prices(schedule.prices[o.id].orEmpty())})
        }
    }
}

@Composable internal fun PlaceVisits(vm:AppViewModel,s:BookSnapshot,plan:PlanUi?,place:Place,
    history:List<Visit>,versions:List<PlaceRevision>,cities:List<City>,
    open:(Visit)->Unit,remove:(Visit)->Unit,receipt:(EventEntity)->Unit){
    if(history.isEmpty())return
    val b=place.bookId
    val trips by remember(b){vm.travel.dao.observeTrips(b)}.collectAsStateWithLifecycle(emptyList())
    val currency=Currency.valueOf(s.book.currency)
    for((activity,visits) in history.groupBy{it.activityId}){
        if(activity==null){
            TravelGroup {
                YText(word("个人到访","個人の訪問"),LocalYohaku.current.type.section)
                YList {
                    for(v in visits){
                        VisitRow(v,versions,cities,"",open)
                        YLink(word("移除这次到访","今回の訪問を削除"),{remove(v)},danger=true)
                    }
                }
            }
            continue
        }
        val name=s.availableActivities.find{it.id==activity}?.name?:continue
        val owner=trips.find{it.activityId==activity}?:continue
        val here=plan?.takeIf{it.t.tripUuid==owner.tripUuid && it.t.bookId==b}
        val basis=here?.basis?.value?:owner.budgetBasis
        val data by key(owner.tripUuid,basis){
            produceState<PlaceHistory?>(null,owner,s,visits){
                value=vm.travel.placeHistory(s,place,owner,visits,basis)
            }
        }
        @Composable fun spend(v:CostPoint){
            val event=v.eventId?.let{s.eventById[it]}
            val action:(()->Unit)?=when{
                event!=null->{ {receipt(event)} }
                here!=null->{ {here.show("bill",v.key)} }
                else->null
            }
            val detail=if(event!=null)word("原流水与小票","元の明細・レシート")else null
            YListRow(v.title,Modifier.testTag("place-spend-"+v.key),
                note=listOfNotNull(v.paymentDate,basisName(basis)).joinToString(" · "),status=detail.orEmpty(),
                onClick=action,below={YText(Money(currency,v.base).display(),16,color=LocalYohaku.current.accent)})
        }
        TravelGroup {
            YText(name,LocalYohaku.current.type.section)
            YList {
                for(v in visits){
                    val fact=data?.facts?.get(v.id)
                    val actual=listOfNotNull(fact?.arrival,fact?.departure).joinToString("–"){Instant.ofEpochMilli(it).clockAt(v.zoneId)}
                    VisitRow(v,versions,cities,actual,open)
                    data?.spending?.filter{it.visitId==v.id}?.forEach{spend(it.point)}
                    if(here!=null)YLink(word("移除这次到访","今回の訪問を削除"),{remove(v)},danger=true)
                }
                data?.spending?.filter{it.visitId==null}?.groupBy{it.point.date}?.forEach{(date,rows)->
                    YText(listOfNotNull(date,word("地点消费","この場所での支出")).joinToString(" · "),14)
                    rows.forEach{spend(it.point)}
                }
            }
        }
    }
}

@Composable private fun VisitRow(v:Visit,versions:List<PlaceRevision>,cities:List<City>,actual:String,open:(Visit)->Unit){
    val old=versions.find{it.id==v.revisionId}
    val details=listOfNotNull(cities.find{it.id==v.cityId}?.displayName(),old?.fields?.name,
        old?.fields?.address,v.note).filter{it.isNotBlank()}.joinToString(" · ")
    YListRow(v.date,Modifier.testTag("place-visit-"+v.id),value=actual,note=details,
        openLabel=word("当时的地点资料","訪問時の場所情報"),onClick={open(v)})
}

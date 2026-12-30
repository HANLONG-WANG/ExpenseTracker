package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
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
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable internal fun editionName(e:Edition):String=e.name.ifBlank{when(e.reason){
    "DEPARTURE"->word("出发版","出発時")+" · "+e.generation
    "BEFORE_RESTORE"->word("恢复前","復元前")
    else->word("替换前","置換前")
}}
@Composable private fun delta(label:String,old:Any?,new:Any?){
    if(old==new)return
    fun render(v:Any?)=v?.toString()?.ifBlank{null}?:"—"
    FactRow(label,render(old)+" → "+render(new))
}

@Composable private fun PlanUi.DayDifferences(a:Itinerary,b:Itinerary,optimizing:Boolean){
    val theme=LocalYohaku.current
    val dates=(a.days+b.days).map{it.date}.distinct().sorted()
    for(d in dates){
        val before=a.days.find{it.date==d}
        val after=b.days.find{it.date==d}
        val x=before?.let{a.times(d)}
        val y=after?.let{b.times(d)}
        if(before==after && x==y)continue
        TripCard(Modifier.fillMaxWidth()){
            YText(d+after?.title.opt()?.let{" · "+it}.orEmpty(),17,bold=true)
            if(before!=null && after!=null){
                delta(word("标题","タイトル"),before.title,after.title)
                delta(word("备注","メモ"),before.note,after.note)
                delta(word("步行上限","徒歩の上限"),before.walkLimit,after.walkLimit)
                delta(word("起点","出発地"),placeLabel(before.origin),placeLabel(after.origin))
                delta(word("终点","到着地"),placeLabel(before.destination),placeLabel(after.destination))
                delta(word("出发","出発"),before.start,after.start)
                delta(word("时区","時間帯"),before.zone,after.zone)
            }
            if(optimizing && x!=null && y!=null){
                val change=x.routeDelta(y)
                if(change==null){
                    YText(word("接驳待核对，暂不计算时间差","接続の確認後に時間差を計算"),color=theme.warm)
                }else{
                    fun minutes(old:Int,new:Int,diff:Int)="$old → $new min ("+(if(diff>0)"+" else "")+diff+")"
                    FactRow(word("移动含候车与缓冲","移動・待ち・余裕"),minutes(x.routeMinutes,y.routeMinutes,change.elapsed))
                    delta(word("候车（分）","待ち時間（分）"),x.waitMinutes,y.waitMinutes)
                    for(row in y.rows){
                        val old=x.rows.find{it.stop.id==row.stop.id}?:continue
                        if(row.eta!=old.eta && row.stop.geographic)
                            delta(row.stop.title+" · "+word("抵达","到着"),old.eta?.clockAt(old.zone),row.eta?.clockAt(row.zone))
                    }
                    FactRow(word("步行","徒歩"),change.walking?.let{minutes(x.walking,y.walking,it)}?:word("待查","未確認"))
                }
            }else if(x!=null && y!=null){
                delta(word("移动（分）","移動（分）"),x.ride,y.ride)
                delta(word("步行（分）","徒歩（分）"),x.walking,y.walking)
            }
            val earlier=x?.rows.orEmpty().associateBy{it.stop.id}
            val later=y?.rows.orEmpty().associateBy{it.stop.id}
            val commonBefore=earlier.keys.filter{it in later}
            val commonAfter=later.keys.filter{it in earlier}
            if(optimizing && earlier.keys.toList()==later.keys.toList() && x?.rows?.map{it.move}==y?.rows?.map{it.move})
                YText(word("顺序不变，仅调整时间","順序はそのまま、時刻のみ調整"),color=theme.accent)
            for((id,row) in later){
                val old=earlier[id]
                val clock=row.begin?.clockAt(row.zone)
                if(old==null){
                    val prior=a.nodes.find{it.id==id}
                    val position=later.keys.indexOf(id)+1
                    val slot=word("第 ${position} 站","${position} 番目")
                    val from=prior?.date?.opt()?.let{"$it → $d"}
                    val whenPlanned=clock?:word("时刻待定","時刻未定")
                    FactRow("+ "+row.stop.title,listOfNotNull(from,slot,whenPlanned).joinToString(" · "))
                    if(prior?.time!=null && prior.time!=row.stop.time)
                        delta(row.stop.title+" · "+word("指定时间","指定時刻"),prior.time,row.stop.time)
                    continue
                }
                if(commonBefore.indexOf(id)!=commonAfter.indexOf(id))
                    delta(row.stop.title+" · "+word("顺序","順序"),earlier.keys.indexOf(id)+1,later.keys.indexOf(id)+1)
                if(old.stop.time!=row.stop.time)delta(row.stop.title+" · "+word("指定时间","指定時刻"),old.stop.time,row.stop.time)
                else if(!optimizing || old.eta==row.eta || old.begin!=old.eta || row.begin!=row.eta || x?.unknown==true || y?.unknown==true)
                    delta(row.stop.title,old.begin?.clockAt(old.zone),clock)
            }
            if(y!=null){
                val conflicts=y.clockConflicts()
                for((prior,next) in conflicts){
                    YText(word("时间冲突","時刻が逆転")+" · "+
                        prior.stop.title+" "+prior.begin!!.clockAt(prior.zone)+" → "+
                        next.stop.title+" "+next.begin!!.clockAt(next.zone),color=theme.warm)
                }
                if(optimizing)MissingLegs(y)
                y.issues.filter{it !in x?.issues.orEmpty() && (it.warning && it.code!=Problem.DETACHED ||
                    it.code==Problem.GAP || optimizing && it.code==Problem.UNKNOWN_STOP)}.forEach{i->
                    YText(problem(i)+" "+later[i.node]?.stop?.title.orEmpty(),13,color=if(i.warning)theme.warm else theme.accent)
                }
            }
            var expanded by rememberSaveable(d){mutableStateOf(false)}
            YDisclosure(word("完整行程对比","旅程全体を比較"),expanded,{expanded=!expanded},toggleTag="compare-day-$d"){
                for((timeline,prefix) in listOf(x to word("原","前"),y to word("新","後"))){
                    if(timeline==null)continue
                    YText(prefix+(if(timeline.rows.isEmpty())" —" else " · ")+timeline.rows.joinToString(" → "){row->
                        val time=row.begin?.clockAt(row.zone).orEmpty()
                        val name=if(row.stop.skipped)"("+row.stop.title+")" else row.stop.title
                        "$time $name".trim()
                    },14,color=if(timeline===x)theme.muted else theme.ink)
                    timeline.issues.filter{it.warning || it.code==Problem.GAP}.forEach{i->
                        YText(problem(i)+" "+timeline.rows.find{it.stop.id==i.node}?.stop?.title.orEmpty(),13,color=if(i.warning)theme.warm else theme.accent)
                    }
                }
            }
        }
    }
}

@Composable internal fun PlanUi.Comparison(a:Itinerary,b:Itinerary,optimizing:Boolean=false){
    val theme=LocalYohaku.current
    if(a.samePlan(b)){
        YText(word("没有变化","変更なし"))
        return
    }
    val scope=basis.value?:t.budgetBasis
    val left=totals(scope,plan=a);val right=totals(scope,plan=b)
    fun total(value:Long)=cash(value)
    val routeCostsKnown=!optimizing || a.days.all{day->
        val x=a.times(day.date)
        val y=b.times(day.date)
        x==y || x.routeDelta(y)!=null && a.routePricesKnown(x) && b.routePricesKnown(y)
    }
    if(!routeCostsKnown || optimizing && (!left.complete || !right.complete)){
        YText(word("费用差待查","費用差は未確認"),color=theme.warm)
    }else if(left.total!=right.total || left.complete!=right.complete || optimizing){
        YText(basisName(scope),13,color=theme.muted)
        YText(total(left.total)+" → "+total(right.total),17,number=true)
        if(left.complete && right.complete)
            YText(word("差额 ","差額 ")+TravelPriceDelta(right.total-left.total,b.base).display())
        else YText(word("价格或汇率待查","価格・レート未確認"))
    }
    if(left!=right){
        if(left.due!=right.due)YText(word("待付 ","支払予定 ")+total(left.due)+" → "+total(right.due))
        if(left.declared!=right.declared)YText(word("已付声明 ","支払申告 ")+total(left.declared)+" → "+total(right.declared))
    }
    if(a.selected!=b.selected)YText(word("更新当前生效方案","適用中のプランを変更"))
    @Composable fun route(plan:Itinerary,m:Move):String {
        val source=when {
            m.transit.isNotEmpty()->m.transit.joinToString(" · "){it.run+" "+it.version}
            m.order!=null->word("预订","予約")
            else->word("手填路段","手入力の区間")
        }
        val from=plan.nodes.find{it.id==m.from}
        val to=plan.nodes.find{it.id==m.to}
        val endpoints=if(from!=null && to!=null)
            (place(from.exitPlace)?.fields?.name?:from.title)+" → "+to.title else null
        return listOfNotNull(endpoints,moveLabel(m),m.summary.opt(),m.departure?.time,m.arrival?.time,
            if(m.buffer>0)word("缓冲 ","余裕 ")+m.buffer+" min" else null,source).joinToString(" · ")
    }
    if(a.moves.any{old->old.active && old.transit.isNotEmpty() &&
            b.moves.any{it.active && it.pair==old.pair && it.transit.isEmpty() && it.order==null}}){
        YText(word("改为手填路段，原班次与线路将不再使用","手入力の区間に変更し、元の便と経路を使わなくなります"),color=theme.warm)
    }
    a.moves.filter{it.active && it !in b.moves}.forEach{m->
        val next=b.moves.find{it.id==m.id}
        if(next!=null && !next.active && b.moves.none{it.active && it.pair==m.pair})
            YText(word("需重接 · ","再接続が必要 · ")+route(a,m),color=theme.warm)
        else if(next==null || next.copy(date=m.date)!=m)YText("− "+route(a,m))
    }
    b.moves.filter{it.active && it !in a.moves}.forEach{m->
        val old=a.moves.find{it.id==m.id}
        if(old!=null && old.copy(date=m.date)==m)delta(route(b,m),old.date,m.date)
        else YText("+ "+route(b,m))
    }
    DayDifferences(a,b,optimizing)
    for(n in a.nodes.filter{n->b.nodes.none{it.id==n.id}})YText(word("移出 ","削除 ")+n.title,color=theme.warm)
    for(n in b.nodes){
        val old=a.nodes.find{it.id==n.id}?:continue
        if(n==old)continue
        delta(word("名称","名前"),old.title,n.title)
        delta(n.title+" · "+word("停留","滞在"),old.minutes,n.minutes)
        delta(n.title+" · "+word("备注","メモ"),old.note,n.note)
        delta(n.title+" · "+word("营业","営業時間"),old.opens,n.opens)
        delta(n.title+" · "+word("休息日","休業日"),old.closed,n.closed)
        delta(n.title+" · "+word("停止入场","最終入場"),old.lastEntry,n.lastEntry)
        delta(n.title+" · "+word("缓冲（分）","余裕（分）"),old.buffer,n.buffer)
        delta(n.title+" · "+word("锁定","固定"),lockLabel(old.locked),lockLabel(n.locked))
        if(old.skipped!=n.skipped)FactRow(n.title,if(n.skipped)word("跳过","スキップ") else word("恢复安排","予定を再開"))
        delta(n.title+" · "+word("地点","場所"),placeLabel(old.place),placeLabel(n.place))
    }
    a.costs.filter{old->b.costs.none{it.id==old.id}}.forEach{old->
        YText("− "+old.title+" · "+(old.amount?.display()?:word("待查","未確認")),color=theme.warm)
    }
    b.costs.filter{it !in a.costs}.forEach{cost->
        val previous=a.costs.find{it.id==cost.id}
        val prior=previous?.let{it.amount?.display()?:word("待查","未確認")}
        if(previous!=null){
            @Composable fun shares(q:Quote)=q.portions.flatMap{it.shares.entries}.groupBy{it.key}.map{(id,v)->
                member(id)+" "+q.unit?.copy(minor=v.sumOf{it.value})?.display().orEmpty()
            }.joinToString()
            @Composable fun payers(q:Quote)=q.portions.map{it.payer?.let{key->member(key)}?:word("待定","未定")}.joinToString()
            delta(cost.title+" · "+word("付款人","支払者"),payers(previous.quote),payers(cost.quote))
            delta(word("分摊","分担"),shares(previous.quote),shares(cost.quote))
            delta(word("使用日期","利用日"),previous.dates.joinToString(),cost.dates.joinToString())
        }
        YText(cost.title+" · "+prior?.let{"$it → "}.orEmpty()+(cost.amount?.display()?:word("待查","未確認"))+cost.categoryName.opt()?.let{" · "+it}.orEmpty())
        if(cost.quote.perPerson)YText(cost.quote.unit?.display().orEmpty()+" × "+cost.quote.count)
        cost.quote.rate?.let{YText("1 "+cost.amount?.currency+" = "+it.rate+" "+it.base+" · "+it.date)}
    }
    b.orders.filter{it !in a.orders}.forEach{o->
        TripCard(Modifier.fillMaxWidth()){
            val old=a.orders.find{it.id==o.id}
            if(old!=null){
                YText(o.title,18)
                delta(word("名称","名前"),old.title,o.title)
                delta(word("状态","状態"),statusName(old.state),statusName(o.state))
                delta(word("备注","メモ"),old.note,o.note)
                delta(word("订单号","予約番号"),old.reference,o.reference)
                delta(word("预订平台","予約先"),old.provider,o.provider)
                delta(word("电话","電話"),old.phone,o.phone)
                delta(word("办理网站","予約サイト"),old.website,o.website)
                delta(word("地址","住所"),old.address,o.address)
                delta(word("条款","条件"),old.terms,o.terms)
                delta(word("取消费","取消料"),old.cancelFee?.display(),o.cancelFee?.display())
                delta(word("取消期限","取消期限"),old.cancelBy,o.cancelBy)
                delta(word("人数","人数"),old.count,o.count)
                delta(word("同行人","同行者"),old.people.map{member(it)}.joinToString(),o.people.map{member(it)}.joinToString())
                delta(word("地点","場所"),place(old.place)?.fields?.name,place(o.place)?.fields?.name)
                delta(word("原件","原本"),old.assets.mapNotNull{id->assets.find{it.id==id}?.originalName}.joinToString(),
                    o.assets.mapNotNull{id->assets.find{it.id==id}?.originalName}.joinToString())
                delta(word("预约开始","予約開始"),old.start,o.start)
                delta(word("预约结束","予約終了"),old.end,o.end)
                delta(word("集合","集合"),old.deadline,o.deadline)
                delta(word("入住","チェックイン"),old.stay?.checkIn,o.stay?.checkIn)
                delta(word("退房","チェックアウト"),old.stay?.checkOut,o.stay?.checkOut)
                delta(word("房型","部屋タイプ"),old.stay?.room,o.stay?.room)
                delta(word("计划到店","到着予定"),old.stay?.arrive,o.stay?.arrive)
                delta(word("计划离店","出発予定"),old.stay?.leave,o.stay?.leave)
                delta(word("早餐","朝食"),old.stay?.breakfast,o.stay?.breakfast)
                delta(word("最晚入住","最終チェックイン"),old.stay?.latest,o.stay?.latest)
                delta(word("行李","荷物"),old.stay?.storage,o.stay?.storage)
                delta(word("深夜入住","深夜チェックイン"),old.stay?.late,o.stay?.late)
                delta(word("默认出发","出発地にする"),old.stay?.autoStart?.let{if(it)"✓" else "—"},o.stay?.autoStart?.let{if(it)"✓" else "—"})
                delta(word("默认返回","帰着地にする"),old.stay?.autoEnd?.let{if(it)"✓" else "—"},o.stay?.autoEnd?.let{if(it)"✓" else "—"})
                delta(word("寄存","預入"),old.stay?.drop,o.stay?.drop)
                delta(word("取件","引取"),old.stay?.pickup,o.stay?.pickup)
                for(k in old.fields.keys+o.fields.keys)delta(fieldName(k),old.fields[k],o.fields[k])
                for(seg in o.segments){
                    val prev=old.segments.find{it.id==seg.id}
                    val prefix=if(o.segments.size>1)(o.segments.indexOf(seg)+1).toString()+" · " else ""
                    delta(prefix+word("交通方式","交通手段"),prev?.let{vehicleName(it.mode.name)},vehicleName(seg.mode.name))
                    delta(prefix+word("运营方","運行会社"),prev?.operator,seg.operator)
                    delta(prefix+word("区间","区間"),prev?.let{it.from+" → "+it.to},seg.from+" → "+seg.to)
                    delta(prefix+word("出发","出発"),prev?.depart,seg.depart)
                    delta(prefix+word("抵达","到着"),prev?.arrive,seg.arrive)
                    delta(prefix+word("集合","集合"),prev?.meet,seg.meet)
                    delta(prefix+word("出发地点","出発地"),place(prev?.origin)?.fields?.name,place(seg.origin)?.fields?.name)
                    delta(prefix+word("抵达地点","到着地"),place(prev?.destination)?.fields?.name,place(seg.destination)?.fields?.name)
                    for(m in prev?.seats.orEmpty().keys+seg.seats.keys)
                        delta(prefix+word("座位","座席")+" · "+member(m),prev?.seats?.get(m),seg.seats[m])
                    delta(prefix+word("状态","状態"),prev?.state?.let{statusName(it)},seg.state?.let{statusName(it)})
                    for(k in prev?.details.orEmpty().keys+seg.details.keys)delta(prefix+fieldName(k),prev?.details?.get(k),seg.details[k])
                }
                if(old.changesService(o) && a.tickets.any{it.order==o.id && it.state=="VALID" && b.tickets.find{t->t.id==it.id}?.state=="CANDIDATE"})
                    YText(word("班次、地点、日期或乘客变动，需重新核对票面","便・場所・日時・利用者の変更により券面を再確認してください"),color=theme.warm)
                return@TripCard
            }
            YText(o.title+" · "+statusName(o.state),18)
            if(o.type!="TRANSPORT" && o.stay==null)YText(listOfNotNull(o.start,o.end,o.deadline).joinToString(" → "))
            if(o.address.isNotBlank())YText(o.address)
            if(o.reference.isNotBlank())YText(o.reference)
            o.stay?.let{h->YText(h.checkIn.toString()+" → "+h.checkOut.toString()+" · "+h.nights.size+word(" 晚"," 泊"))}
            o.segments.forEach{s->
                YText(s.from+" → "+s.to);YText(s.depart.toString()+" → "+s.arrive)
                YText(s.depart.instant.untilMinutes(s.arrive.instant).toString()+word(" 分"," 分"))
                s.details.values.forEach{YText(it)}
            }
            o.cancelFee?.let{YText(word("取消费 ","取消料 ")+it.display())}
            if(o.terms.isNotBlank())YText(o.terms)
        }
    }
    b.tickets.filter{it !in a.tickets}.forEach{ticket->
        YText(ticket.name+" · "+statusName(ticket.state)+" · "+ticket.proofs.size+word(" 份原件"," 件の原本"))
        val prior=a.tickets.find{it.id==ticket.id}
        ticket.proofs.forEachIndexed{i,proof->
            val old=prior?.proofs?.getOrNull(i)
            if(old!=proof){
                val label=listOfNotNull(assets.find{it.id==proof.asset}?.originalName,proof.member?.let{member(it)},
                    word("第 ${i+1} 张 · 页码","${i+1} 枚目・ページ")).joinToString(" · ")
                delta(label,old?.page,proof.page)
            }
        }
    }
    b.tickets.filter{it.type=="PASS" && (it !in a.tickets || a.rides(it)!=b.rides(it))}.forEach{ticket->
        if(ticket.state=="VALID" && b.rides(ticket).size<ticket.uses.size)
            YText(word("超出有效期或适用范围的乘次不抵扣","有効期間・対象外の乗車は割引対象外です"),color=theme.warm)
        b.saving(ticket,false)?.let{FactRow(word("实际节省","実際の節約"),it.display())}
        b.saving(ticket,true)?.let{FactRow(word("预计节省","節約見込み"),it.display())}
    }
    if(a.facts!=b.facts)YText(word("记录实际到访，保留原计划","訪問を記録し、元の予定は保持します"))
}
@Composable internal fun PlanUi.Versions(alternatives:Boolean){
    val ui=this
    val f=fields(editing=false){
        this["date"]=date;this["last"]=date;this["scope"]="DAY";this["left"]="work"
        stack.value.lastOrNull()?.takeIf{it.startsWith("alt|compare:")}?.let{this["right"]=it.substringAfter("alt|compare:")}
    }
    GuardFormChanges(f["name"],f["scope"],f["last"],f["date"],f["family"])
    val options=state.versions.filter{(it.reason=="ALT")==alternatives}
    val target=options.find{it.id==f["right"]}
    val left=state.versions.find{it.id==f["left"]}
    val selection=stack.value.lastOrNull()=="alt|selection"
    val selected=if(selection)picked.value.toSet() else emptySet()
    val current=travelText(R.string.travel_version_current)
    val scopes=when(f["scope"]){
        "TRIP"->p.days.map{it.date}
        "RANGE"->p.days.map{it.date}.filter{it in f["date"]..f["last"]}
        else->listOf(f["date"])
    }
    val range=if(selection)p.nodes.filter{it.id in selected}.map{it.date}.distinct() else scopes
    val family=if(selection)state.selectionFamily(range.toSet(),selected) else null
    val selectionGroups=if(selection && family?.members()!=selected)
        state.selectionCandidates(range.toSet(),selected) else emptyList()
    val group=f["family"].ifBlank{family?.groupId?:"new"}
    YSheet(if(alternatives)travelText(R.string.travel_alternatives) else travelText(R.string.travel_versions),close){
        if(!alternatives){
            YText(when(t.baseline){
                "PENDING"->word("等待出发封存","出発時に保存")
                "UNAVAILABLE"->word("原出发计划缺失","出発時の旅程なし")
                "CANDIDATE"->word("出发版待确认","出発版の確認待ち")
                else->word("已采用出发版","出発版を採用中")
            })
            if(!t.departed && t.baseline!="PENDING")YLink(word("确认已出发","出発を記録"),{
                vm.execute({ui.close()}){vm.travel.chooseBaseline(state,null)}
            })
        }
        f.field("name",if(alternatives)word("方案名","プラン名") else word("版本名","版の名前"))
        if(alternatives){
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                listOf(travelText(R.string.travel_weather_sunny),travelText(R.string.travel_weather_rain)).forEach{name->YActionChip(name,f["name"]==name,{f["name"]=name})}
            }
            if(!selection)f.choice("scope",word("范围","範囲"),listOf("DAY" to word("当天","一日"),"AM" to word("上午","午前"),
                "PM" to word("下午","午後"),"RANGE" to word("多日","複数日"),"TRIP" to word("整趟","全日程")))
            if(!selection && f["scope"]!="TRIP")f.choice("date",word("起始日","開始日"),p.days.map{it.date to label(it.date)})
            if(f["scope"]=="RANGE")f.choice("last",word("结束日","終了日"),p.days.map{it.date to label(it.date)})
            if(selected.isNotEmpty())YText(word("已选 ","選択中 ")+selected.size)
            if(selectionGroups.isNotEmpty()){
                val shared=selectionGroups.any{it.members().any(selected::contains)}
                val separate=if(shared)word("新建并停用重叠选区","新規作成し、重なる範囲を解除") else word("独立选区","別の範囲")
                TravelChoice(word("选区归属","選択範囲"),group,listOf("new" to separate)+
                    selectionGroups.map{it.groupId!! to word("替换 ","入れ替え ")+it.name}){f["family"]=it}
            }
        }
        if(alternatives && f["scope"] in listOf("AM","PM")){
            val window=p.halfDay(range.toSet(),f["scope"])
            val unknown=p.times(f["date"]).rows.filter{it.begin==null && !it.stop.system && it.stop.order==null}
            if(unknown.isNotEmpty())YText(word("时刻未定，按相邻站归组。也可多选站点另存。","時刻未定の予定は隣の予定とまとめます。複数選択でも保存できます。"))
            YText(p.nodes.filter{it.id in window}.joinToString(" → "){it.title})
        }
        if(alternatives)state.versions.filter{it.id in p.selected.values &&
            (state.liveDates(it).any(range::contains) || it.members().any(selected::contains))}.forEach{
            YText(word("另存并启用，保留原方案","別名で保存して適用。元のプランは保持")+" · "+it.name)
        }
        YButton(if(alternatives)word("另存并启用","別名で保存して適用") else travelText(R.string.travel_named_save),{
            vm.execute({f["name"]=""}){
                val dates=if(alternatives)range else emptyList()
                val window=if(f["scope"] in listOf("AM","PM"))p.halfDay(dates.toSet(),f["scope"]).toList() else selected.toList()
                if(f["scope"] in listOf("AM","PM"))require(window.isNotEmpty() || options.any{it.period==f["scope"] && it.scope()==dates.toSet()}){
                    "未确定时段，请多选站点另存 / 時間帯が不明です。予定を複数選択して保存してください"
                }
                val source=p.copy(window=window)
                vm.travel.saveVersion(state,f["name"],dates,source,
                    group=if(selectionGroups.isEmpty())null else group,period=f["scope"].takeIf{it=="AM"||it=="PM"}.orEmpty())
            }
        },Modifier.testTag("version-save"),primary=true,enabled=f["name"].isNotBlank() && scopes.isNotEmpty())
        if(options.isNotEmpty())f.choice("left",word("比较基准","比較元"),listOf("work" to current)+state.versions.map{it.id to editionName(it)})
        options.forEach{e->
            val local=Instant.ofEpochMilli(e.at).atZone(ZoneId.of(t.defaultZone))
            YListRow(editionName(e),Modifier.testTag("version-"+e.id),value=if(e.id in p.selected.values || e.id==t.baselineId)"✓" else "",
                note=local.toLocalDate().toString()+" · "+local.toLocalTime().withSecond(0).withNano(0)+
                    if(alternatives)" · "+state.liveDates(e).joinToString()+when(e.period){"AM"->word(" 上午"," 午前");"PM"->word(" 下午"," 午後");else->""} else "",onClick={f["overlap"]="0";f["bring"]="0";f["shift"]="";f["right"]=e.id})
        }
        if(!alternatives)YLink(travelText(R.string.travel_alternatives),{show("alt")})
        p.orders.filter{it.state=="INTENT" || it.active}.groupBy{it.type}.filterValues{it.size>1}.forEach{(type,orders)->
            YDisclosure(word("比较","比較")+" · "+bookingType(type),f.yes(type),{f[type]=if(f.yes(type))"0" else "1"}){
                orders.forEach{o->
                    TripCard(Modifier.fillMaxWidth().clickable{show("order",o.id)}){
                        YText(o.title+" · "+statusName(o.state))
                        o.segments.forEach{YText(it.depart.toString()+" → "+it.arrive+it.details.values.joinToString().opt()?.let{v->" · "+v}.orEmpty())}
                        o.stay?.let{YText(it.checkIn.toString()+" → "+it.checkOut+it.storage.opt()?.let{v->" · "+v}.orEmpty())}
                        YText(p.costs.find{it.target==o.id}?.amount?.display()?:word("待查","未確認"))
                        YText(o.terms+" "+o.cancelFee?.display().orEmpty())
                    }
                }
            }
        }
    }
    if(target==null)return
    val versions by produceState<Pair<Itinerary,Itinerary>?>(null,target,left,state){
        value=(left?.let{vm.travel.version(t,it.id)}?:p) to vm.travel.version(t,target.id)
    }
    val (a,b)=versions?:return
    val shift=if(f["shift"].isBlank())alternatives && p.shiftedFrom(b) else f.yes("shift")
    val calendar=b.dateMap(p.days.map{it.date},shift)
    val projected=state.projected(target,calendar)
    val overlap=if(alternatives)projected.overlaps(target) else emptyList()
    val choices=fields(target.id,shift,f["bring"])
    val decisions=choices.values.mapValues{it.value=="branch"}
    val merge by key(target.id,shift,f["bring"]){
        produceState<BranchMerge?>(null,state,b,decisions){
            if(target.parent!=null)value=vm.travel.mergePreview(state,target,target.scope(),f.yes("bring"),shift,decisions)
        }
    }
    val conflicts=merge?.conflicts.orEmpty()
    YSheet(editionName(target),{f["right"]=""}){
        if(!alternatives || left!=null)Comparison(a,b)
        if(alternatives){
            state.versions.filter{it.id in p.selected.values && it.id!=target.id && (it.groupId==target.groupId || it in overlap)}.forEach{
                YText(word("切换前将保存当前方案内的修改，原稿保留在版本中","変更を現在のプランに保存し、変更前の版も残します")+" · "+it.name)
            }
            if(conflicts.none{it.field=="scope"} || choices["scope"].isNotBlank())merge?.let{Comparison(p,it.plan)}
        }
        if(a==b || b.nodes.isNotEmpty()){
            var expanded by rememberSaveable{mutableStateOf(false)}
            YDisclosure(word("逐日查看原稿","保存した旅程を表示"),expanded,{expanded=!expanded}){
                b.days.forEach{d->
                    val sequence=b.times(d.date)
                    YText(d.date+d.title.opt()?.let{" · "+it}.orEmpty(),16)
                    for(row in sequence.rows)YText(listOfNotNull(row.begin?.clockAt(row.zone),row.stop.title,
                        b.costs.find{it.target==row.stop.id}?.amount?.display()).joinToString(" · "))
                }
            }
        }
        b.orders.filter{saved->saved.confirmed && p.orders.any{it.id==saved.id && it.state=="CANCELLED"}}.forEach{old->
            YText(old.title+" · "+statusName("CANCELLED"))
            YLink(word("作为新意向核对","新しい候補として確認"),{show("book","copy/"+old.id)})
        }
        val requested=if(alternatives)target.scope() else f["restore"].opt()?.let{setOf(it)}?:p.days.map{it.date}.toSet()
        val dates=if(alternatives)projected.liveDates(target) else requested.intersect(calendar.values.toSet())
        if(!alternatives){
            f.choice("restore",word("恢复范围","復元範囲"),listOf("" to word("整趟","全日程"))+p.days.map{it.date to label(it.date)})
            if(target.reason=="NAMED")YLink(word("用作出发对照","出発時の比較に使用"),{
                vm.execute({ui.clear()}){vm.travel.chooseBaseline(state,target.id)}
            })
            f.field("altName",word("另存方案名称","別プラン名"))
            YButton(word("另存备选","別プランとして保存"),{
                vm.execute({ui.clear()}){
                    val draft=if(b.days.map{it.date}==p.days.map{it.date})b else p.restore(b,dates,f.yes("bring"),shift)
                    vm.travel.saveVersion(state,f["altName"],dates.toList(),draft,activate=false)
                }
            },enabled=f["altName"].isNotBlank() && dates.isNotEmpty())
        }
        if(b.days.map{it.date}!=p.days.map{it.date})YToggle(word("按天序映射到当前日期","現在の日程に日順で割り当てる"),
            shift,{f["shift"]=if(it)"1" else "0";f["overlap"]="0"},Modifier.testTag("version-shift"))
        val missing=(if(alternatives)requested else b.days.map{it.date}.toSet())-calendar.keys
        if(missing.isNotEmpty())YText(word("不在当前范围，保留原稿 · ","日程外のため元の版に保持 · ")+missing.joinToString())
        val selectedIds=if(target.selection)projected.switchScopes(target).target.ids else null
        val moved=b.onDates(calendar).nodes.filter{n->(selectedIds==null || n.id in selectedIds) && p.nodes.any{it.id==n.id && (it.date in dates)!=(n.date in dates)}}
        if(moved.isNotEmpty()){
            moved.forEach{n->YText(n.title+" · "+p.nodes.single{it.id==n.id}.date+" → "+n.date)}
            if(!target.selection)f.toggle("bring",word("从其他日期移回，关闭则跳过","ほかの日から戻す（オフで除外）"))
        }
        for(change in conflicts){
            if(change.field=="scope"){
                YText(word("本机与原稿的差异","端末と保存したプランの差分"),16)
                if(choices["scope"]!="branch")Comparison(change.local as Itinerary,change.incoming as Itinerary)
                YRadioRow(word("保留本机的单边修改","端末だけの変更を残す"),choices["scope"]=="local",
                    {choices["scope"]="local"},Modifier.testTag("local-scope"))
                YRadioRow(word("采用范围内的原稿","範囲内の保存内容を使う"),choices["scope"]=="branch",
                    {choices["scope"]="branch"},Modifier.testTag("incoming-scope"))
            }else ConflictChoice(change,choices,p,b)
        }
        if(overlap.isNotEmpty()){
            overlap.forEach{YText(it.name+" · "+state.liveDates(it).intersect(dates).ifEmpty{state.liveDates(it)}.joinToString())}
            YText(word("保留切换范围外的安排","切替範囲外の予定は残します"))
            YToggle(word("停用并保留重叠方案","重なるプランを保存して解除"),f.yes("overlap"),
                {f["overlap"]=if(it)"1" else "0"},Modifier.testTag("replace-overlap"))
        }
        YText(word("保留当前有效预订、票券、实际到访和账务。","現在の予約・チケット・訪問・明細は保持します。"))
        SheetDock{YButton(if(alternatives)travelText(R.string.travel_switch_preview) else travelText(R.string.travel_restore_preview),{
            vm.execute{review.value=vm.travel.previewRestore(state,target,requested,f.yes("bring"),shift,f.yes("overlap"),choices.values.mapValues{it.value=="branch"})}
        },Modifier.testTag("version-preview"),primary=true,enabled=dates.isNotEmpty() && (!alternatives || merge!=null && conflicts.all{choices[it.id].isNotBlank()}) && (overlap.isEmpty()||f.yes("overlap")))}
    }
}

@Composable private fun PlanUi.MissingLegs(timeline:Timeline){
    fun name(stop:Stop)=stop.title.ifBlank{place(stop.place)?.fields?.name.orEmpty()}
    for((a,b) in timeline.missingLegs()){
        val from=place(a.exitPlace)?.fields?.name?:name(a)
        YText(word("路段待查 · ","区間未確認 · ")+from+" → "+name(b),13,
            Modifier.testTag("missing-leg-"+a.id+"-"+b.id),color=LocalYohaku.current.warm)
    }
}

@Composable internal fun PlanUi.Optimize(remaining:Boolean=false){
    val f=fields(date,editing=false){
        this["window"]=if(remaining)"REST" else "ALL"
        this["origin"]=day.origin?.ifBlank{"-"}.orEmpty()
        this["destination"]=day.destination?.ifBlank{"-"}.orEmpty()
    }
    var choice by remember(date,p,f.values.toMap()){mutableStateOf<Optimization?>(null)}
    YSheet(travelText(R.string.travel_optimization),close){
        f.choice("window",word("范围","範囲"),listOf("ALL" to word("全天","終日"),"REST" to word("余程","残り"),
            "AM" to word("上午","午前"),"PM" to word("下午","午後")))
        PlacePicker(f,"origin",travelText(R.string.travel_origin),true)
        PlacePicker(f,"destination",travelText(R.string.travel_destination_end),true)
        f.toggle("preferCost",word("优先降低费用","費用を優先"))
        val initial=remember(p,date){p.times(date)}
        val gaps=initial.missingLegs()
        val stays=initial.rows.filter{row->row.issues.any{it.code==Problem.UNKNOWN_STOP}}
        val missingStart=initial.rows.firstOrNull{!it.stop.skipped}?.begin==null && initial.rows.any{!it.stop.skipped}
        val missingCount=gaps.size+stays.size+if(missingStart)1 else 0
        if(missingCount>0){
            var open by rememberSaveable(date){mutableStateOf(false)}
            YDisclosure(word("待补时间 · $missingCount","時刻の未設定 · $missingCount"),open,{open=!open}){
                if(missingStart)YLink(word("当日出发时间","当日の出発時刻"),{show("day")})
                gaps.forEach{(a,b)->YLink(word("移动 · ","移動 · ")+a.title+" → "+b.title,{show("leg",b.id)})}
                stays.forEach{row->
                    YLink(word("停留 · ","滞在 · ")+row.stop.title,{show("node",row.stop.id)})
                }
            }
        }
        val locks=f.ids("locks").toSet()
        var showLocks by rememberSaveable(date){mutableStateOf(false)}
        YDisclosure(word("锁定安排","固定する予定"),showLocks,{showLocks=!showLocks},summary=locks.size.toString()){
            p.stops(date).filter{!p.locked(it)}.forEach{n->YToggle(n.title,n.id in locks,{f.flip("locks",n.id);choice=null})}
        }
        val allowed=p.optimizationScope(initial,f["window"],now,locks)
        val free=p.stops(date).filter{it.id in allowed}
        val tomorrow=p.days.getOrNull(p.days.indexOf(day)+1)
        if(f["window"]=="REST" && tomorrow!=null && free.isNotEmpty()){
            f.choice("tomorrow",word("挪到明天","翌日に移動"),listOf("" to word("不移动","移動なし"))+free.map{it.id to it.title})
        }
        if(free.any{(it.minutes?:0)>0})f.field("shorten",word("灵活停留最多缩短（分）","自由な滞在を短縮（分）"),true)
        YButton(word("比较顺序","順序を比較"),{vm.execute{
            val at=now
            fun anchor(k:String)=when(f[k]){"-"->"";""->null;else->f[k]}
            val config=day.copy(origin=anchor("origin"),destination=anchor("destination"))
            var input=p.copy(days=p.days.map{if(it.date==date)config else it}).anchors().reconcile()
            if(f["window"]=="REST" && tomorrow!=null && f["tomorrow"] in allowed)
                input=input.transfer(setOf(f["tomorrow"]),tomorrow.date)
            if(f["window"]=="REST" && LocalDate.now(vm.repository.clock.withZone(ZoneId.of(day.zone))).toString()==date){
                val first=input.stops(date).firstOrNull{n->!n.system&&!n.skipped&&input.facts.none{it.node==n.id}}
                if(first!=null)input=input.copy(days=input.days.map{if(it.date==date)it.copy(resumeAt=at,resumeBefore=first.id)else it})
            }
            val max=f.int("shorten")?:0
            if(max>0){
                val late=input.times(date).rows.firstOrNull{r->r.issues.any{it.code==Problem.LATE || it.code==Problem.MISSED}}
                if(late!=null){
                    val last=input.stops(date).takeWhile{it.id!=late.stop.id}.lastOrNull{it.id !in locks && it in free && (it.minutes?:0)>1}
                    if(last!=null){
                        val delta=late.issues.first{it.code==Problem.LATE || it.code==Problem.MISSED}.minutes!!
                        input=input.copy(nodes=input.nodes.map{if(it==last)it.copy(minutes=(it.minutes!!-minOf(max,delta)).coerceAtLeast(1))else it})
                    }
                }
            }
            val proposal=input.optimize(date,f["window"],at,locks,f.yes("preferCost")){candidate->
                totals(plan=candidate).takeIf{it.complete}?.total
            }
            choice=proposal.copy(changed=!proposal.result.samePlan(p))
        }},Modifier.testTag("optimize-compare"))
        choice?.let{option->
            when(option.outcome){
                OptimizationOutcome.NO_REORDER->YText(word("所选范围内没有可调换的站点","選んだ範囲に入れ替えられる予定がありません"))
                OptimizationOutcome.INCOMPLETE_TIMING->YText(word("时间资料不全，无法比较顺序","時刻や所要時間が不足しているため順序を比較できません"))
                OptimizationOutcome.MISSING_LEGS->YText(word("其他顺序缺少路段时间，无法比较","区間の時間が不明で、別の順序は比較できません"),
                    modifier=Modifier.testTag("optimize-missing-legs"))
                OptimizationOutcome.PARTIAL->YText(word("部分顺序缺少时间资料，其余顺序未见改善","時間が不明な順序を除いて比較し、改善案はありませんでした"))
                OptimizationOutcome.COMPARED->YText(word("已比较可用的调整，未发现更好的顺序","候補を比較しましたが、より良い順序は見つかりませんでした"))
                OptimizationOutcome.GROUPED->YText(word("按区域分组","地域別の提案"),17,Modifier.testTag("optimize-grouped"),bold=true)
                OptimizationOutcome.IMPROVED->Unit
            }
            if(option.outcome in setOf(OptimizationOutcome.MISSING_LEGS,OptimizationOutcome.PARTIAL))
                option.missingExample?.let{(a,b)->YText(word("缺少路段 · ","不足している区間 · ")+a.title+" → "+b.title, color=LocalYohaku.current.warm)}
            if(option.changed){
                Comparison(p,option.result,optimizing=true)
                val timeOnly=option.result.nodes.map{it.id to it.date}==p.nodes.map{it.id to it.date} && option.result.moves==p.moves
                YButton(if(timeOnly)word("核对时间调整","時刻の調整を確認") else word("采用建议","提案を採用"),
                    {propose{option.result}},Modifier.testTag("optimize-adopt"),primary=true)
            }else if(option.missing){
                if(missingStart)YLink(word("补充出发时间","出発時刻を入力"),{show("day")})
                gaps.firstOrNull()?.let{(a,b)->YLink(word("补充移动 · ","移動を入力 · ")+a.title+" → "+b.title,{show("leg",b.id)})}
                stays.firstOrNull()?.let{row->YLink(word("补充停留 · ","滞在を入力 · ")+row.stop.title,{show("node",row.stop.id)})}
            }
        }
    }
}

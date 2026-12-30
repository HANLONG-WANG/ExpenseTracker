package com.yohaku.expensetracker.ui.features.travel

import com.yohaku.expensetracker.R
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

internal fun PlanUi.request(lines:List<MatchLine>)=PaymentRequest(t.tripUuid,t.activityId,t.revision,lines)
private fun PlanUi.payDraft(c:Cost,part:Portion,n:Long):EntryDraft {
    val code=Currency.valueOf(requireNotNull(c.amount).currency)
    val node=p.nodes.find{it.id==c.target}
    val order=p.orders.find{it.id==c.target}
    val root=s.placeRoot(node?.place?:order?.place)
    val merchant=s.placeMerchants.singleOrNull{it.placeId==root}?.merchantId
    val account=p.tickets.find{it.id==c.target&&it.type=="IC"}?.account
    val date=part.paidDate?.takeIf{state.accounts.coverage(part).unbooked>0}?:LocalDate.now(vm.repository.clock.withZone(ZoneId.of(t.defaultZone))).toString()
    val d=s.newEntryDraft(EntryKind.EXPENSE,date,t.activityId,merchantId=merchant,accountId=account,categoryId=c.category)
    val use=state.accounts.funds.find{it.id==part.id}?.reserveId
    val same=code.name==s.accounts.find{it.id==d.accountId}?.currency
    return d.copy(amount=Money(code,n).decimal.toPlainString(),originalCurrency=code,currencyChosen=true,
        settlementConfirmed=same,merchant=d.merchant.ifBlank{c.title},
        travelPayment=request(listOf(MatchLine(part.id,n,n,useReserve=use!=null))).copy(followShares=true))
}

@Composable internal fun PlanUi.CostDetails(id:String){
    val c=projects.find{it.id==id}?:return
    val ui=this
    val accounts=state.accounts
    val amount=c.amount
    TravelPage(p.projectLabel(c),close){
        YLead(if(c.committed)word("订单总价","予約総額")else word("预计金额","見積額"),amount?.display()?:"—",status=c.categoryName,fitAmount=true)
        c.quote.rate?.let{FactRow(it.date,"1 "+amount?.currency+" = "+it.rate+" "+it.base)}
        RefundStatus(c)
        if(c.target.startsWith("manual:"))YLink(word("编辑费用","費用を編集"),{show("expense",c.id)})
        p.orders.find{it.id==c.target}?.let{YLink(word("打开订单","予約を見る"),{show("order",it.id)})}
        p.nodes.find{it.id==c.target}?.let{n->YLink(word("打开行程","旅程を見る"),{select(n.date);show("node",n.id)})}
        c.quote.portions.forEachIndexed{i,part->
            val cover=accounts.coverage(part,c.cancelled)
            val title=when(part.kind){"DEPOSIT"->word("订金","手付金");"BALANCE"->word("尾款","残金");"INSTALLMENT"->word("第 ${i+1} 期","${i+1} 回目");else->word("付款","支払い")}
            TravelSection((i+1).toString().padStart(2,'0'),title+" · "+(part.payer?.let{member(it)}?:word("付款人待定","支払者未定")))
            if(amount==null||part.minor==null){YText(word("金额待查","金額未確認"));return@forEachIndexed}
            fun showAmount(n:Long)=amount.copy(minor=n).display()
            FactRow(title,showAmount(part.minor))
            part.due?.let{FactRow(word("付款期限","支払期限"),it.date+" · "+it.time)}
            if(cover.paid>0)FactRow(word("已关联","照合済み"),showAmount(cover.paid))
            val independent=accounts.unresolved(part,amount.currency,s.paymentSources(t.activityId))
            if(independent){
                val states=accounts.links.filter{it.portionId==part.id&&it.claimMinor>0&&!accounts.active(it)}.map{link->
                    accounts.payments.single{it.id==link.paymentId}.state
                }
                val issue=when{
                    !cover.disputed->word("疑似已有流水","同じ支払いの可能性")
                    "TRASH" in states->word("原付款已删除","元の支払いは削除済みです")
                    "MOVED" in states->word("原付款已移出活动","元の支払いはシーン外に移動しました")
                    "REVIEW" in states->word("原付款需重新分配","元の支払いは再配分が必要です")
                    else->word("原付款已解除关联","元の支払いは関連解除済みです")
                }
                YStatusLine(issue,if(cover.disputed)word("确认仍已付","支払済みと確認")else word("确认为另一笔","別の支払いと確認"),{
                    vm.execute{vm.travel.independent(t,part.id,s)}
                })
            }
            if(cover.unbooked>0){
                FactRow(if(independent)word("待核金额","要照合額")else word("已付未入账","記帳前の支払い"),showAmount(cover.unbooked))
                var correcting by remember(t.revision,part.id){mutableStateOf(false)}
                YLink(word("更正已付声明","支払申告を訂正"),{correcting=true},Modifier.testTag("correct-"+part.id))
                if(correcting)YSheet(word("更正已付声明","支払申告を訂正"),{correcting=false},danger=true){
                    YText(c.title+" · "+title)
                    FactRow(word("撤回未核销金额","未照合分を取り消す"),showAmount(cover.unbooked))
                    if(cover.paid>0)FactRow(word("保留已关联付款","照合済みの支払いを維持"),showAmount(cover.paid))
                    YText(word("仅撤回声明，保留真实流水、预留和已核销金额。","申告のみ取り消します。明細・確保・照合済みの金額は残ります。"))
                    YButton(word("确认未付并撤回","未払いを確認して取り消す"),{vm.execute({correcting=false}){
                        vm.travel.withdrawClaim(state,part.id)
                    }},Modifier.testTag("withdraw-claim"),danger=true)
                }
            }
            val balance=cover.remaining?:0
            if(balance>0)FactRow(word("未付","未払い"),showAmount(balance))
            for(link in accounts.links.filter{it.portionId==part.id}){
                val row=accounts.payments.single{it.id==link.paymentId}
                val source=s.paymentSources(t.activityId).find{it.key==row.activeKey}
                if(source!=null)YListRow(source.title,Modifier.testTag("linked-"+link.id),value=showAmount(link.orderMinor),note=source.date+" "+link.reason,onClick={show("bill",source.key)})
            }
            val due=if(cover.unbooked>0)cover.unbooked else balance
            if(due>0||cover.disputed){
                if(due>0&&!independent){
                    val payer=members.find{it.id==part.payer&&it.active}
                    val mine={val d=payDraft(c,part,due);ui.clear();begin(d)}
                    val other={show("share","part:"+part.id)}
                    val who=word("本人付款","自分が支払う")
                    val friendLabel=travelText(R.string.travel_money_share)
                    when(payer?.kind){
                        "ME"->{
                            YButton(if(cover.unbooked>0)word("补记付款","支払いを追記")else word("记录付款","支払いを記録"),mine,Modifier.testTag("pay-"+part.id),primary=true)
                            if(available.size>1)YLink(friendLabel,other)
                        }
                        null->{
                            YButton(who,mine,Modifier.testTag("pay-me-"+part.id))
                            if(available.size>1)YButton(friendLabel,other,Modifier.testTag("pay-other-"+part.id))
                        }
                        else->{
                            YButton(member(payer.id)+word("付款","が支払う"),other,Modifier.testTag("pay-"+part.id),primary=true)
                            YLink(word("改由本人付款","自分が代わりに支払う"),mine)
                        }
                    }
                }
                YLink(travelText(R.string.travel_money_link),{show("link",part.id)})
            }
            if(c.committed&&!c.cancelled&&part.payer==me&&balance>0&&!s.activities.single{it.id==t.activityId}.ended)
                YLink(word("关联预留或固定支出","確保・固定費を関連付け"),{show("fund",part.id)})
            if(balance>0&&!cover.disputed){
                val f=fields(part.id,t.revision){this["paid"]=showAmountInput(amount,balance);this["date"]=date}
                var open by rememberSaveable{mutableStateOf(false)}
                YDisclosure(word("标记已付未入账","未記帳の支払いを申告"),open,{open=!open}){
                    f.field("paid",word("已付","支払額")+" · "+amount.currency,true)
                    f.paymentDayField(word("付款日","支払日"))
                    YButton(word("核对声明","申告を確認"),{propose{
                        val m=f.money("paid",amount.currency)!!.minor
                        require(m in 1..balance)
                        val revised=part.copy(declared=part.declared+m,paidDate=LocalDate.parse(f["date"]).toString())
                        p.price(c.copy(quote=c.quote.copy(id=newKey(),portions=c.quote.portions.map{if(it.id==part.id)revised else it})),c.target)
                    }})
                }
            }
        }
    }
}
private fun showAmountInput(price:TravelPrice,n:Long)=price.copy(minor=n).input()

@Composable internal fun PlanUi.CostEditor(id:String){
    val c=p.costs.find{it.id==id}
    val f=priceFields(c)
    val extra=fields(id){this["title"]=c?.title.orEmpty();this["date"]=c?.dates?.firstOrNull()?:date;this["committed"]=if(c?.committed==true)"1" else "0"
        if(c?.quote?.portions?.firstOrNull()?.kind=="INSTALLMENT"){
            this["phases"]=c.quote.portions.size.toString()
            c.quote.portions.forEachIndexed{i,v->
                this["amount$i"]=c.amount?.copy(minor=v.minor!!).input()
                put("due$i",v.due)
            }
        }
    }
    val busy by vm.busy.collectAsStateWithLifecycle()
    TravelDraft(word("费用项目","費用項目"),f.changed() or extra.changed(),busy,close){
        extra.field("title",word("名称","名称"))
        extra.paymentDayField(word("使用日","利用日"))
        extra.toggle("committed",word("确定待付","支払確定"))
        val phases=extra.int("phases")?:0
        PriceEditor(f,true,installments=phases>0)
        if(phases==0)YLink(word("拆成分期","分割払いにする"),{
            extra["phases"]="2"
            // Carry the original final deadline to the last installment only.
            listOf("","D","Z","O").forEach{suffix->
                f.values["due"+suffix]?.let{extra["due1"+suffix]=it}
            }
        })
        repeat(phases){i->
            ThemeAuditPanel(word("第 ${i+1} 期","${i+1} 回目")){
                extra.field("amount$i",word("金额","金額")+" · "+f["currency"],true)
                extra.paymentDeadline("due$i",word("付款期限","支払期限"),extra["date"],day.zone)
            }
        }
        if(phases>0){
            var removing by rememberSaveable(phases){mutableStateOf(false)}
            val cancel=phases==2
            val action=if(cancel)word("取消分期","分割払いをやめる")else word("移除末期","最後の分割を削除")
            val removed=if(cancel)0 until phases else phases-1 until phases
            fun remove(){
                removed.forEach{i->
                    extra.values.remove("amount$i")
                    listOf("","D","Z","O").forEach{extra.values.remove("due$i"+it)}
                }
                extra["phases"]=if(cancel)"0" else (phases-1).toString()
            }
            YButton(word("增加一期","分割を追加"),{extra["phases"]=(phases+1).toString()})
            YLink(action,{
                if(removed.any{extra["amount$it"].isNotBlank()||extra["due$it"].isNotBlank()})removing=true else remove()
            },danger=true)
            if(removing)YSheet(action,{removing=false},danger=true){
                YText(if(cancel)word("将清除两期金额和期限，保留费用总额。","2 回分の金額と期限を消去し、総額は維持します。")
                    else word("将清除末期金额和期限，费用总额不变。","最後の分割の金額と期限を消去し、総額は維持します。"))
                YButton(action,{removing=false;remove()},danger=true)
            }
        }
        if(c!=null&&!state.accounts.locked(c))
            YLink(word("移除费用项目","費用項目を削除"),{propose{p.price(null,c.target)}},danger=true)
        SheetDock{YButton(word("核对费用","費用を確認"),{
            if(extra.checkFields(listOf("title","date")+List(phases){"amount$it"},emptyList())&&f.checkDue())propose{
                val target=c?.target?:"manual:"+newKey()
                var cost=price(f,target,extra["title"].trim(),extra.yes("committed"),listOf(LocalDate.parse(extra["date"]).toString()))
                if(phases>0){
                    val split=cost.installments(List(phases){i->requireNotNull(extra.money("amount$i",f["currency"])).minor})
                    cost=split.copy(quote=split.quote.copy(portions=split.quote.portions.mapIndexed{i,v->
                        v.copy(due=extra.stamp("due$i",extra["date"],day.zone))
                    }))
                }
                p.price(cost,target)
            }
        },primary=true,enabled=c==null||f.changed()||extra.changed())}
    }
}

@Composable internal fun Fields.paymentDayField(label:String){
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    YDateFields(listOf(YDateField("date",label,this["date"])),owner,{owner=it},{_,v->this["date"]=v})
}

@Composable internal fun Fields.paymentDeadline(key:String,label:String,date:String,zone:String){
    var open by rememberSaveable{mutableStateOf(false)}
    val active=this[key].isNotEmpty()
    val z=v(key+"Z",zone)
    val d=v(key+"D",date)
    val time=this[key].ifBlank{"09:00"}
    YSelectTrigger(label,open,{open=!open}){
        YText(if(active)"$d · $time" else word("选择日期与时间","日時を選択"))
    }
    if(open){
        FieldCalendar(YDateField(key,label,d+"T"+time,true),{_,value->
            this[key+"D"]=value.substringBefore('T')
            this[key]=value.substringAfter('T')
            values.remove(key+"O")
        },{
            if(this[key].isBlank()){
                this[key+"D"]=d
                this[key]=time
            }
            open=false
        })
    }
    if(active){
        ZonePicker(z,d){this[key+"Z"]=it;values.remove(key+"O")}
        YLink(word("清除期限","期限をクリア"),{
            listOf("","D","Z","O").forEach{values.remove(key+it)}
            open=false
        })
        val offsets=Stamp(d,time,z).offsets
        if(offsets.size==2)choice(key+"O",word("时差","時差"),offsets.map{it.totalSeconds.toString() to it.toString()})
        if(offsets.isEmpty())ActivityFieldError(word("该时刻不存在","存在しない時刻です"))
    }
}

@Composable internal fun PlanUi.MatchPayment(target:String){
    val ui=this
    val options=remember(s,t.activityId){
        s.paymentSources(t.activityId)+s.visibleEvents.filter{it.kind=="EXPENSE"&&s.activityByEvent[it.id]!=t.activityId}.map{s.source(it)}
    }
    val filters=fields(target,editing=false)
    val preselected=target.takeIf{it.startsWith("E:")||it.startsWith("T:")||it.startsWith("S:")}
    var key by rememberSaveable(target){mutableStateOf(preselected)}
    val source=options.find{it.key==key}
    var preview by remember{mutableStateOf<PaymentReview?>(null)}
    var move by remember{mutableStateOf<LedgerChangeReview?>(null)}
    TravelPage(travelText(R.string.travel_money_link),{if(preselected==null&&source!=null)key=null else close()}){
        if(source==null){
            val trips by remember(t.bookId){vm.travel.dao.observeTrips(t.bookId)}.collectAsStateWithLifecycle(emptyList())
            val local=word("日常","日常")
            val current=word("本次旅行","この旅行")
            val trip=word("旅行","旅行")
            val ordinary=word("普通活动","通常のシーン")
            val names=remember(trips,s.activities,current,trip,ordinary){
                val active=trips.filter{it.enabled}.map{it.activityId}.toSet()
                s.activities.associate{a->
                    val kind=when(a.id){t.activityId->current;in active->trip;else->ordinary}
                    a.id to "$kind · ${a.name}"
                }
            }
            filters.field("query",word("搜索消费或金额","支出・金額を検索"))
            val sources=options.map{it.activityId}.distinct()
            filters.choice("source",word("来源","記録元"),listOf("" to word("全部来源","すべて"))+
                sources.map{(it?:"-") to (names[it]?:local)})
            var owner by remember{mutableStateOf<YDateSelection?>(null)}
            val any=word("不限","指定なし")
            val dates=listOf("start" to word("起始日期","開始日"),"end" to word("结束日期","終了日"))
            YDateFields(dates.map{(k,label)->YDateField(k,label,filters[k].opt()?:if(k=="start")p.days.first().date else p.days.last().date)},
                owner,{owner=it},{k,v->filters[k]=v},dates.map{filters[it.first].opt()?:any})
            if(filters.values.values.any{it.isNotBlank()})YLink(word("重置筛选","絞り込みをクリア"),{filters.values.clear();owner=null})
            val query=filters["query"].trim().replace(",","")
            val matches=options.filter{row->
                (filters["source"].isBlank()||filters["source"]==(row.activityId?:"-")) &&
                (filters["start"].isBlank()||row.date>=filters["start"]) &&
                (filters["end"].isBlank()||row.date<=filters["end"]) &&
                (query.isBlank()||row.title.contains(query,true)||TravelPrice(row.amount,row.currency).input().contains(query))
            }
            var limit by rememberSaveable(filters.values.toMap()){mutableIntStateOf(30)}
            matches.take(limit).forEach{row->
                val name=names[row.activityId]?:local
                YListRow(row.title,value=TravelPrice(row.amount,row.currency).display(),note=row.date+" · "+name,onClick={key=row.key})
            }
            if(matches.size>limit)YLink(word("显示更多","さらに表示"),{limit+=30})
            if(matches.isEmpty())YText(word("暂无可关联消费","関連付ける支出はありません"))
        }else if(source.activityId!=t.activityId){
            YLead(source.title,TravelPrice(source.amount,source.currency).display(),status=source.date)
            val e=s.eventById.getValue(requireNotNull(source.eventId))
            var draft by remember(e,t.activityId){mutableStateOf(s.editingEntryDraft(e).copy(activityId=t.activityId,
                reserveId=null,reserveAmount="",occurrenceId=null,treatEnabled=false,treatFriends=emptyList(),treatWeights=emptyMap()))}
            GuardFormChanges(draft.moveParties)
            val needsChoice=source.parts.any{it.party!="ME"}
            if(needsChoice)MoveSplitOptions(s,draft,available){draft=it}
            YButton(word("预览转入本活动","このシーンへの移動を確認"),{vm.execute{
                move=vm.repository.previewEntry(t.bookId,draft)
            }},enabled=!needsChoice||draft.moveParties!=null)
        }else{
            val current=state.accounts.payments.find{it.activeKey==source.key}
            val old=state.accounts.links.filter{it.paymentId==current?.id}
            val f=fields(source.key,t.revision){
                for(cost in projects)for(v in cost.quote.portions){
                    val stored=old.find{it.portionId==v.id}
                    if(stored==null&&v.id!=target)continue
                    this[v.id]="1"
                    val due=state.accounts.coverage(v,cost.cancelled)
                    val suggested=due.unbooked.takeIf{it>0}?:due.remaining?:0
                    val original=stored?.originalMinor?:minOf(source.amount,suggested).takeIf{source.currency==cost.amount?.currency}?:source.amount
                    this["amount"+v.id]=TravelPrice(original,source.currency).input()
                    this["order"+v.id]=cost.amount?.copy(minor=stored?.orderMinor?:suggested).input()
                    this["final"+v.id]=if(stored?.final==true)"1" else "0"
                    if(stored!=null&&source.parts.size>1&&current?.state=="VALID"){
                        if(stored.allocation=="MANUAL")this["custom"+v.id]="1"
                        stored.parts().forEach{this[v.id+it.party]=TravelPrice(it.original,source.currency).input()}
                    }
                    if(stored?.projectReserve!=null)this["reserve"+v.id]="1"
                    this["reason"+v.id]=stored?.reason.orEmpty()
                    this["dates"+v.id]=stored?.days()?.joinToString(",").orEmpty()
                }
            }
            YLead(source.title,TravelPrice(source.amount,source.currency).display(),status=source.date)
            val selected=mutableListOf<Pair<Cost,Portion>>()
            for(cost in projects)for(v in cost.quote.portions){
                val price=cost.amount?:continue
                val k=v.id
                val remaining=state.accounts.coverage(v,cost.cancelled)
                val unpaid=remaining.unbooked+(remaining.remaining?:0)
                if(unpaid==0L&&!remaining.disputed&&old.none{it.portionId==k})continue
                val part=if(cost.quote.portions.size>1)" · #"+(cost.quote.portions.indexOf(v)+1) else ""
                f.toggle(k,p.projectLabel(cost)+part+" · "+price.copy(minor=v.minor?:0).display())
                if(!f.yes(k))continue
                selected+=cost to v
                f.field("amount$k",word("分配原款","割当額")+" · "+source.currency,true)
                if(source.currency!=price.currency)f.field("order$k",word("订单核销","予約の支払額")+" · "+price.currency,true)
                f.toggle("final$k",word("本次结清","今回で精算"))
                if(f.yes("final$k"))f.field("reason$k",word("差额原因","差額の理由"))
                f.field("dates$k",word("使用日","利用日"),hint=p.datesFor(cost).joinToString(","))
                if(state.accounts.funds.any{it.id==k&&it.reserveId!=null})f.toggle("reserve$k",word("使用预留","確保を使用"))
                if(source.parts.size>1){
                    f.toggle("custom$k",word("指定本项份额","この項目の負担額を指定"))
                    val saved=old.find{it.portionId==k}
                    if(f.yes("custom$k"))source.parts.forEach{v->
                        val m=members.find{it.includesParty(v.party)}
                        f.field(k+v.party,if(m==null||m.party()!=v.party)s.partyName(v.party,m)else member(m.id),true)
                    }
                    else if(saved!=null&&current?.state=="VALID"&&saved.allocation!="MANUAL"){
                        YText(if(saved.allocation=="PLAN")word("原计划份额","元の予定の分担")else word("原自动分配","元の自動配分"))
                        saved.parts().filter{it.original>0}.forEach{v->
                            val m=members.find{it.includesParty(v.party)}
                            FactRow(if(m==null||m.party()!=v.party)s.partyName(v.party,m)else member(m.id),TravelPrice(v.original,source.currency).display())
                        }
                    }
                }
            }
            SheetDock{YButton(if(selected.isEmpty()&&old.isNotEmpty())word("预览解除关联","関連解除を確認")else word("预览分配","割り当てを確認"),{vm.execute{
                val lines=selected.map{(cost,v)->
                    val k=v.id
                    val n=requireNotNull(f.money("amount$k",source.currency)){"请填写金额 / 金額を入力してください"}.minor
                    val code=cost.amount!!.currency
                    val stored=old.find{it.portionId==k}
                    val order=when{
                        source.currency!=code->requireNotNull(f.money("order$k",code)).minor
                        n==stored?.originalMinor->stored.orderMinor
                        else->minOf(n,v.minor!!)
                    }
                    val shares=if(f.yes("custom$k"))source.parts.associate{it.party to (f.money(k+it.party,source.currency)?.minor?:0)}else emptyMap()
                    MatchLine(k,n,order,f.yes("final$k"),f["reason$k"],f["dates$k"].opt()?.split(',','，')?.map{it.trim()}?:stored?.days()?.takeIf{it.isEmpty()},
                        shares,f.yes("reserve$k"),resetShares=stored?.allocation=="MANUAL"&&!f.yes("custom$k")&&
                            (source.parts.size>1||stored.originalMinor!=n))
                }
                preview=vm.travel.previewPayment(t.bookId,source.key,request(lines))
            }},Modifier.testTag("preview-assignment"),primary=true,enabled=selected.isNotEmpty()||old.isNotEmpty())}
        }
    }
    move?.let{review->
        var confirming by remember(review){mutableStateOf(false)}
        fun commit(accepted:Boolean){
            vm.execute({move=null}){
                if(vm.repository.commitEntryReview(t.bookId,review,clearDraft=false,merchantConflictConfirmed=accepted)==null){
                    move=null
                    error("账务资料已变化，请重新预览 / 記録が変わりました。再確認してください")
                }
            }
        }
        EntryReviewSheet(review,false,false,{if(review.change.merchantConflict==null)commit(false)else confirming=true},{move=null})
        if(confirming)YSheet(word("确认商户归属","お店の関連付けを確認"),{confirming=false}){
            val conflict=review.change.merchantConflict!!
            YText(conflict.current.name+" → "+conflict.requested.name)
            YButton(word("使用我的商户并转入","入力したお店で移動"),{confirming=false;commit(true)},primary=true)
        }
    }
    preview?.let{r->
        val unlink=r.links.isEmpty()
        YSheet(if(unlink)word("核对解除关联","関連解除を確認")else word("核对分配","割り当ての確認"),{preview=null}){
        YLead(r.source.title,TravelPrice(r.source.amount,r.source.currency).display(),status=r.source.date)
        val removed=r.previous.links.filter{it.paymentId==r.payment.id&&r.links.none{v->v.portionId==it.portionId}}
        if(removed.isNotEmpty()){
            ThemeSection(word("解除关联，保留原消费","関連を解除し、元の支出は維持"))
            removed.forEach{link->
                FactRow(projects.find{it.id==link.costId}?.let{p.projectLabel(it)}?:r.titles[link.costId]?:word("原费用项目","元の費用項目"),
                    TravelPrice(link.orderMinor,link.orderCurrency).display())
            }
            if(r.links.isNotEmpty())ThemeSection(word("分配到","割り当て先"))
        }
        r.links.forEach{link->
            FactRow(p.projectLabel(projects.single{it.id==link.costId}),TravelPrice(link.orderMinor,link.orderCurrency).display())
            if(link.claimMinor>0)FactRow(word("核销已付声明","支払申告と照合"),TravelPrice(link.claimMinor,link.orderCurrency).display())
        }
        ProjectShares(s,r.changes,r.guests)
        FactRow(word("未分配","未配分"),TravelPrice(r.unused,r.source.currency).display())
        r.uses.forEach{FactRow(word("使用预留","確保を使用"),cash(it.amountMinor))}
        val independent=s.reserveUses.filter{it.eventId==r.payment.eventId&&it !in r.releasable&&it !in r.uses}
        independent.forEach{u->FactRow(word("保留原预留使用","元の確保使用を維持"),cash(u.amountMinor))}
        r.releasable.forEach{u->
            val name=s.reserves.single{it.id==u.reserveId}.name
            YToggle(word("撤销预留使用 · ","確保の使用を取り消す · ")+name+" "+cash(u.amountMinor),u in r.released,{release->
                val selected=r.request.release
                preview=r.copy(request=r.request.copy(release=if(release)selected+u.reserveId else selected-u.reserveId))
            })
        }
        val mode=basis.value?:t.budgetBasis
        val next=s.travelTotals(t,p,r.after,members,mode)
        FactRow(basisName(mode)+" · "+word("预计总额","合計見込み"),cash(totals(mode).total)+" → "+cash(next.total))
        SheetDock{YButton(if(unlink)word("确认解除关联","関連解除を確定")else word("确认分配","割り当てを確定"),{vm.execute({
            preview=null
            ui.clear()
            if(unlink)vm.notifyDone(t.bookId,"已解除费用关联","費用との関連を解除しました"){
                vm.execute{vm.travel.undoDetach(r)}
            }
        }){vm.travel.commitPayment(r)}},Modifier.testTag("confirm-assignment"),primary=true)}
    }}
}

@Composable internal fun PlanUi.RefundStatus(c:Cost){
    val amount=c.amount?:return
    val fee=p.orders.find{it.id==c.target}?.cancelFee?.minor?:0L
    val balance=s.orderBalance(t.activityId,c,state.accounts,fee)
    if(balance.uncertain)return
    fun value(n:Long)=amount.copy(minor=n).display()
    if(balance.refunded>0){
        FactRow(requireNotNull(returnLabel(c)),value(balance.refunded))
        FactRow(word("实付净额","支払純額"),value(balance.net))
    }
    if(balance.dueBack>0)FactRow(word("待退","返金待ち"),value(balance.dueBack))
    if(balance.pending>0)FactRow(word("预计或待到账","予定・入金待ち"),value(balance.pending))
}

@Composable internal fun MoveSplitOptions(s:BookSnapshot,d:EntryDraft,roster:List<Member>,change:(EntryDraft)->Unit){
    val source=s.eventById[d.id]?.let{s.source(it)}?:return
    val parts=source.parts.filter{it.party!="ME"}
    if(parts.isEmpty())return
    val candidates=d.activityId?.let{s.treatFriends(it).map{f->f.id to f.name}}.orEmpty()+
        roster.filter{it.kind=="GUEST"&&it.active}.map{it.party() to guestName(it)}
    val mode=when{d.moveParties==null->"";d.moveParties.isEmpty()->"REMOVE";else->"MAP"}
    val blank=word("请选择","選択してください")
    YSelect(word("原分摊","元の分担"),mode,buildList{
        add("" to blank)
        if(candidates.size>=parts.size)add("MAP" to word("对应到新活动成员","移動先のメンバーに対応"))
        add("REMOVE" to word("解除原分摊","元の分担を解除"))
    },{selected->
        val mapping=when(selected){
            "MAP"->parts.associate{p->p.party to (candidates.find{it.first==p.party}?.first?:"")}
            "REMOVE"->emptyMap()
            else->null
        }
        change(d.copy(moveParties=mapping,treatEnabled=false,treatFriends=emptyList(),treatWeights=emptyMap()))
    })
    for(part in parts){
        val amount=Money(Currency.valueOf(source.currency),part.minor).display()
        val label=s.partyName(part.party)+" · "+amount
        if(mode=="MAP")YSelect(label,d.moveParties?.get(part.party).orEmpty(),listOf("" to blank)+candidates,
            {value->change(d.copy(moveParties=d.moveParties.orEmpty()+(part.party to value)))})
        else YText(label)
    }
}

@Composable internal fun PlanUi.returnLabel(c:Cost):String?{
    if(c.amount==null)return null
    val fee=p.orders.find{it.id==c.target}?.cancelFee?.minor?:0L
    val v=s.orderBalance(t.activityId,c,state.accounts,fee)
    return when{
        v.uncertain->word("待核","要確認")
        v.refunded>0&&(v.dueBack>0||!c.cancelled&&v.net>0)->word("部分已退","一部返金済み")
        v.refunded>0->word("已退","返金済み")
        v.dueBack>0->word("待退","返金待ち")
        v.pending>0->word("预计或待到账","予定・入金待ち")
        else->null
    }
}

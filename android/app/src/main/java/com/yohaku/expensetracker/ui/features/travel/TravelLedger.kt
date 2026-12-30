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
import kotlinx.coroutines.flow.first

@Composable internal fun PlanUi.ShareEditor(target:String,dismiss:(()->Unit)?=null){
    val ui=this
    val old=s.sharedPayments.find{it.id==target}
    val treat=if(target.startsWith("T:"))s.liveTreats(t.activityId).singleOrNull{it.id==target.removePrefix("T:")&&it.eventId==null}?:return else null
    val friends=treat?.let{s.treatFriends(t.activityId,it.id)}
    val event=s.activityExpenses(t.activityId).find{it.id==(old?.eventId?:target.removePrefix("E:"))}
    val part=target.removePrefix("part:")
    val cost=projects.find{it.quote.portions.any{v->v.id==part}}
    val portion=cost?.quote?.portions?.find{it.id==part}
    val due=portion?.let{state.accounts.coverage(it)}
    val f=fields(target){
        val first=available.firstOrNull{it.kind!="ME"}
        this["payer"]=if(event!=null)"ME" else treat?.payerFriendId?:old?.payer?:members.find{it.id==portion?.payer&&it.kind!="ME"}?.party()?:first?.party().orEmpty()
        this["people"]=when{
            treat!=null->s.parts(treat).map{it.party}
            old!=null->s.parts(old).map{it.party}
            portion!=null->members.filter{it.id in portion.shares}.map{it.party()}
            else->available.map{it.party()}
        }.joinToString(",")
        this["mode"]=treat?.mode?:old?.mode?:if(portion!=null)"PLAN" else "EQUAL"
        this["currency"]=event?.currency?:treat?.currency?:old?.currency?:cost?.amount?.currency?:p.base
        this["title"]=event?.merchant?.ifBlank{s.path(event.categoryId)}?:treat?.name?:old?.title?:cost?.title.orEmpty()
        this["date"]=event?.date?:treat?.date?:old?.date?:portion?.paidDate?.takeIf{(due?.unbooked?:0)>0}?:date
        this["category"]=state.accounts.categories.find{it.treatId==treat?.id}?.categoryId?:old?.categoryId?:cost?.category.orEmpty()
        this["amount"]=(event?.amountMinor?:treat?.amountMinor?:old?.amountMinor?:due?.unbooked?.takeIf{it>0}?:due?.remaining)?.let{TravelPrice(it,this["currency"]).input()}.orEmpty()
        this["base"]=(event?.baseMinor?:treat?.baseMinor?:old?.baseMinor)?.let{TravelPrice(it,p.base).input()}.orEmpty()
        if(treat!=null)vm.repository.json.decodeFromString<Map<String,String>>(treat.weightsJson).forEach{(key,value)->
            this[if(key=="__tail")"tail" else "weight"+key]=value
        }
        old?.let{v->s.ownerParts.filter{it.splitId==v.id}.forEach{this["weight"+it.party]=it.weight.orEmpty()}}
    }
    val busy by vm.busy.collectAsStateWithLifecycle()
    var review by remember{mutableStateOf<ShareReview?>(null)}
    var adding by rememberSaveable{mutableStateOf(false)}
    val payer=f["payer"]
    // Keep the original key when editing an anonymous payment after a claim.
    val recorded=old?.let{s.parts(it).map{v->v.party}+it.payer}.orEmpty()
    fun Member.editKey()=recorded.firstOrNull{includesParty(it)}?:party()
    val title=when{
        event!=null->word("分配支出","支出の分担")
        old!=null||treat!=null->word("修改朋友付款","友達の支払いを編集")
        else->travelText(R.string.travel_money_share)
    }
    TravelDraft(title,f.changed(),busy,dismiss?:close){
        if(event==null){
            f.field("title",word("项目","項目"))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),
                verticalAlignment=androidx.compose.ui.Alignment.Bottom){
                Column(Modifier.weight(1.65f)){f.field("amount",word("金额","金額"),true)}
                Column(Modifier.weight(1f)){
                    YSelect(word("原币","通貨"),f["currency"],Currency.supported.map{it.name to it.name},{f["currency"]=it})
                }
            }
            if(f["currency"]!=p.base)f.field("base",word("折合","換算額")+" · "+p.base,true)
            f.paymentDayField(word("付款日","支払日"))
            f.choice("category",word("分类","カテゴリ"),listOf("" to word("未分类","未分類"))+
                s.categories.filter{it.kind=="EXPENSE"&&(s.categoryEnabled(it.id)||it.id==f["category"])}.map{it.id to s.path(it.id)})
            val payers=friends?.map{it.id to it.name}?:members.filter{it.kind!="ME"&&(it.active||it.editKey()==payer)}
                .map{it.editKey() to if(it.editKey()==it.party())member(it.id)else s.partyName(it.editKey(),it)}
            TravelChoice(word("付款人","支払者"),payer,payers){key->
                f["payer"]=key
                if(treat!=null && key !in f.ids("people"))f.flip("people",key)
            }
            if(treat==null)YLink(word("仅付款人自费","支払者だけの支出"),{f["people"]=payer;f["mode"]="EQUAL"},Modifier.testTag("travel-self-only"))
        }else YLead(f["title"],Money(Currency.valueOf(event.currency),event.amountMinor).display())
        ThemeSection(word("谁承担","負担する人"))
        if(members.any{it.editKey()!=it.party()})YText(word("原匿名份额不计朋友往来","匿名時の分担は友達との精算に含めません"))
        val participants=if(friends!=null)listOf("ME" to s.partyName("ME"))+friends.map{it.id to it.name}
            else members.filter{it.active||it.editKey() in f.ids("people")}.map{m->
                val key=m.editKey()
                key to if(key==m.party())member(m.id)else s.partyName(key,m)
            }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            participants.forEach{(key,name)->
                YToggleChip(name,key in f.ids("people"),{if(f["mode"]=="PLAN")f["mode"]="EQUAL";f.flip("people",key)},
                    enabled=treat==null||key!="ME"&&key!=payer)
            }
        }
        if(event==null)YLink(word("添加同行朋友","同行する友達を追加"),{adding=true})
        if(portion!=null){
            YToggle(word("沿用项目分摊","項目の分担を引き継ぐ"),f["mode"]=="PLAN",{
                f["mode"]=if(it)"PLAN" else "EQUAL"
                if(it)f["people"]=members.filter{m->m.id in portion.shares}.joinToString(","){m->m.party()}
            })
        }
        val planned=if(f["mode"]=="PLAN"&&portion!=null){
            val n=runCatching{f.money("amount",f["currency"])?.minor}.getOrNull()
            n?.takeIf{it>0}?.let{state.accounts.plannedShares(portion,members,it)}
        }else null
        planned?.forEach{(key,n)->FactRow(member(members.single{it.party()==key}.id),TravelPrice(n,f["currency"]).display())}
        if(f["mode"]!="PLAN")YTabs(listOf("EQUAL" to word("均分","均等"),"AMOUNTS" to word("金额","金額"),"PERCENT" to word("比例","割合")),f["mode"],"travel-split"){f["mode"]=it}
        val parties=f.ids("people")
        if(f["mode"]=="PERCENT")f.choice("tail",word("尾差归属","端数の割り当て"),listOf("" to word("最后一人","最後の人"))+
            parties.map{it to s.partyName(it)})
        if(f["mode"] in setOf("AMOUNTS","PERCENT"))parties.forEach{key->f.field("weight$key",s.partyName(key)+" · "+if(f["mode"]=="PERCENT")"%"else f["currency"],true)}
        SheetDock{YButton(word("核对分摊","分担を確認"),{vm.execute{
            val total=Money.parse(f["amount"],Currency.valueOf(f["currency"]))
            val base=if(total.currency.name==p.base)total else f["base"].opt()?.let{Money.parse(it,Currency.valueOf(p.base))}
            val input=ShareInput(payer,planned?.keys?.toList()?:parties,total,base,f["title"],f["date"],
                if(planned!=null)TreatSplitMode.AMOUNTS else TreatSplitMode.valueOf(f["mode"]),
                planned?.mapValues{Money(total.currency,it.value).decimal.toPlainString()}?:
                parties.associateWith{f["weight$it"]}+if(f["mode"]=="PERCENT"&&f["tail"].isNotEmpty())mapOf("__tail" to f["tail"])else emptyMap(),f["category"].opt(),old?.id,event?.id,followShares=planned!=null,treatId=treat?.id)
            review=vm.travel.previewSharing(t,input,portion?.id)
        }},Modifier.testTag("travel-share-review"),primary=true)}
    }
    if(adding)AddFriendsSheet(s,s.activities.single{it.id==t.activityId},vm,{adding=false}){ids->
        if(payer.isBlank())f["payer"]=ids.first()
        if(f["mode"]=="PLAN")f["mode"]="EQUAL"
        f["people"]=(f.ids("people")+ids).distinct().joinToString(",")
    }
    review?.let{v->YSheet(word("确认分摊","分担の確認"),{review=null}){
        val row=v.payment?.let{v.after.source(it)}?:v.after.source(v.treat!!.treat)
        YLead(row.title,TravelPrice(row.amount,row.currency).display(),status=row.date)
        FactRow(word("付款人","支払者"),s.partyName(row.payer))
        if(row.currency!=p.base)FactRow(word("折合总额","換算合計"),cash(row.base))
        ThemeSection(word("承担金额","負担額"))
        row.parts.forEach{v->
            val m=members.find{it.includesParty(v.party)}
            FactRow(if(m==null||m.party()!=v.party)s.partyName(v.party,m)else member(m.id),TravelPrice(v.minor,row.currency).display())
        }
        v.projects.forEach{(title,valid)->FactRow(title,if(valid)word("已关联","照合済み")else word("需重新分配","再割当が必要"))}
        TravelChanges(s,v.impacts)
        BenefitChanges(s,v.after)
        s.friendChanges(v.after).forEach{FactRow(word("与${it.friendName}的往来","${it.friendName}とのやり取り"),cash(it.before)+" → "+cash(it.after))}
        SheetDock{YButton(word("确认并保存","確認して保存"),{vm.execute({review=null
            when{dismiss!=null->dismiss();treat!=null||old!=null->ui.close();else->ui.clear()}
        }){vm.travel.commitSharing(v)}},Modifier.testTag("travel-share-save"),primary=true,enabled=!busy)}
    }}
}

@Composable internal fun PlanUi.PeopleReport(){
    val rows=s.paymentSources(t.activityId)
    TravelPage(travelText(R.string.travel_money_people),close){
        YLead(word("全团已记录","全員の記録分"),cash(totals("GROUP").spent))
        for(m in members){
            val amounts=s.memberPayments(m,rows)
            ThemeAuditPanel(member(m.id),Modifier.testTag("party-"+m.id)){
                FactRow(word("实付","支払額"),cash(amounts.paid));FactRow(word("承担","負担額"),cash(amounts.share))
                if(amounts.rows.isEmpty())YText(word("暂无付款或分摊","支払・分担なし"))
                if(amounts.missingRate)YText(word("合计不含缺汇率的付款","未換算の支払いは合計対象外"),color=LocalYohaku.current.warm)
                amounts.rows.forEach{v->
                    val paid=m.includesParty(v.payer)
                    val share=s.netParts(v).filter{m.includesParty(it.party)}.sumOf{it.minor}
                    val own=TravelPrice(share,v.currency).display()
                    val note=if(paid){
                        val refunded=v.eventId?.let{event->s.confirmedRefunds[event].orEmpty().sumOf{it.amountMinor}}
                            ?:s.activeReturns(v).sumOf{it.amountMinor}
                        word("实付 ","支払 ")+TravelPrice(v.amount-refunded,v.currency).display()
                    }else word("参与分摊 · 原款 ","分担のみ · 元の金額 ")+TravelPrice(v.amount,v.currency).display()
                    YListRow(v.title,note=v.date+" · "+note,status=word("承担 ","負担 ")+own,onClick={show("bill",v.key)})
                }
            }
        }
        Issues(totals("MINE"))
        if(available.size>1)YButton(travelText(R.string.travel_money_share),{show("share")})
    }
}

@Composable internal fun PlanUi.Bill(id:String){
    val ui=this
    val source=s.paymentSources(t.activityId).singleOrNull{it.key==id}?:return
    val links=state.accounts.assigned(id)
    var deleting by remember{mutableStateOf(false)}
    var match by remember{mutableStateOf<TreatMatch?>(null)}
    match?.let{v->
        YSheet(word("合并到已有互请","既存のごちそうに統合"),{match=null},danger=true){
            YText(v.split.title+" → "+s.treatDisplayName(v.treat))
            YText(word("仅保留互请的付款人与份额。原独立记录将删除，已关联的项目和退款随之重算。",
                "ごちそうの支払者と分担を残します。単独の記録を削除して、関連する項目と返金を再計算します。"))
            ProjectShares(s,v.projects,members.filter{it.kind=="GUEST"}.associateBy{it.party()})
            v.after.netParts(v.after.source(v.treat)).forEach{FactRow(s.partyName(it.party),cash(it.base))}
            s.friendChanges(v.after).forEach{FactRow(it.friendName,cash(it.before)+" → "+cash(it.after))}
            YButton(word("确认合并","統合する"),{vm.execute({match=null;ui.clear()}){vm.travel.commitTreatMatch(v)}},danger=true)
        }
    }
    var removed by remember{mutableStateOf<UnshareReview?>(null)}
    removed?.let{review->
        val after=review.after
        YSheet(word("解除分摊","分担を解除"),{removed=null},danger=true){
            YText(word("消费保留，改由本人承担。","支出を残し、本人の全額負担に変更します。"))
            TravelChanges(s,review.impacts)
            BenefitChanges(s,after)
            s.friendChanges(after).forEach{FactRow(it.friendName,cash(it.before)+" → "+cash(it.after))}
            YButton(word("确认解除","解除する"),{vm.execute({removed=null}){vm.repository.commitUnshare(review)}},danger=true)
        }
    }
    TravelPage(source.title,close){
        YLead(s.partyName(source.payer),TravelPrice(source.amount,source.currency).display(),status=source.date)
        s.netParts(source).forEach{v->FactRow(s.partyName(v.party),cash(v.base))}
        source.eventId?.let{event->
            YButton(word("原流水与小票","元の明細・レシート"),{record(s.eventById.getValue(event))},Modifier.testTag("travel-receipt"),primary=true)
            if(s.sharedPayments.any{it.eventId==event})YLink(word("解除分摊","分担を解除"),{vm.execute{removed=vm.repository.previewUnshare(s,event)}},danger=true)
            if(available.size>1&&s.treats.none{it.eventId==event})YLink(word("分配支出","支出の分担"),{show("share",s.sharedPayments.find{it.eventId==event}?.id?:id)})
        }
        for(link in links){
            val c=projects.find{it.id==link.costId}?:continue
            YListRow(p.projectLabel(c),note=link.days().joinToString(" · "),value=TravelPrice(link.orderMinor,link.orderCurrency).display(),onClick={show("cost",c.id)})
        }
        val remaining=source.amount-links.sumOf{it.originalMinor}
        if(remaining>0)FactRow(word("未分配","未配分"),TravelPrice(remaining,source.currency).display())
        YLink(if(links.isEmpty())word("关联费用","費用を関連付け")else word("修改或解除关联","割り当てを変更・解除"),{show("link",id)},Modifier.testTag("edit-assignment"))
        source.treatId?.takeIf{source.eventId==null}?.let{treat->
            YLink(word("修改朋友付款","友達の支払いを編集"),{show("share",source.key)})
            val chosen=state.accounts.categories.find{it.treatId==treat}?.categoryId
            YSelect(word("分类","カテゴリ"),chosen,listOf(null to word("未分类","未分類"))+
                s.categories.filter{it.kind=="EXPENSE"&&(it.id==chosen||s.categoryEnabled(it.id))}.map{it.id as String? to s.path(it.id)},
                {value->if(value!=chosen)vm.execute{vm.travel.treatCategory(t,s,treat,value)}})
        }
        if(source.eventId==null)OtherRefunds(s,source,vm,links.map{link->
            link.portionId to (projects.find{it.id==link.costId}?.title.orEmpty()+" · "+TravelPrice(link.originalMinor,source.currency).display())
        })
        if(source.splitId!=null){
            val choices=s.liveTreats(t.activityId).filter{it.eventId==null&&it.amountMinor==source.amount&&it.currency==source.currency}
            if(choices.isNotEmpty())YSelect(word("对应已有互请","既存のごちそうに照合"),"",
                listOf("" to word("独立记录","単独の記録"))+choices.map{it.id to (it.date+" · "+s.treatDisplayName(it)+" · "+s.partyName(it.payerFriendId!!))},
                {key->if(key.isNotEmpty())vm.execute{match=vm.travel.previewTreatMatch(t,source.splitId,key)}})
            YLink(word("修改","編集"),{show("share",source.splitId)})
            YLink(word("删除","削除"),{deleting=true},danger=true)
        }
    }
    if(deleting)YSheet(word("移除这笔消费与分摊？","この支出と分担を削除しますか？"),{deleting=false},danger=true){
        YText(word("关联付款转为待核，可在全部流水恢复。","関連する支払いは要確認になります。すべての明細から復元できます。"))
        YButton(word("确认删除","削除を確定"),{vm.execute({ui.clear()}){vm.travel.shareDeleted(t,source.splitId!!,true)}},danger=true)
    }
}

internal class CostLocations(val pinned:Map<String,PlaceRevision>,val directory:List<City>,private val ui:PlanUi){
    fun placeId(v:CostPoint)=pinned[v.placeRevisionId]?.placeId?:v.branchPlaceId?:
        ui.library.find{it.place.currentRevisionId==v.placeRevisionId}?.place?.id
    fun name(v:CostPoint)=pinned[v.placeRevisionId]?.fields?.name?:v.branchName?.opt()
    fun areaName(v:CostPoint)=area(v)?.let{id->directory.find{it.id==id}?.name}
    fun area(v:CostPoint):String?{
        val item=ui.place(placeId(v))?:return null
        val id=v.placeRevisionId?:return item.place.cityId
        return pinned[id]?.historicalArea(item,ui.p.nodes,pinned,ui.p.costs.find{it.id==v.costId})
    }
}
@Composable internal fun PlanUi.costLocations(all:List<CostPoint>):CostLocations{
    val required=if(all.isNotEmpty())(all.mapNotNull{it.placeRevisionId}+p.nodes.mapNotNull{it.revision}).distinct()else emptyList()
    val pinned by produceState(state.accounts.places,required,state.accounts.places){
        value=state.accounts.places+(required-state.accounts.places.keys).chunked(500).flatMap{vm.travel.places.pinned(t.bookId,it)}.associateBy{it.id}
    }
    val directory by remember(t.bookId){vm.travel.dao.cities(t.bookId)}.collectAsStateWithLifecycle(cities)
    return CostLocations(pinned,directory,this)
}

@Composable internal fun PlanUi.TravelLedger(map:Boolean,filter:String){
    val f=fields(filter,editing=false){
        this["group"]=if(map)"PLACE"else "DAY"
        this["basis"]=basis.value?:t.budgetBasis
        when{
            filter.startsWith("place:")->this["place"]=filter.removePrefix("place:")
            filter.startsWith("budget:")->{
                val (_,layer,category)=filter.split(':',limit=3)
                this["planned"]=if(layer=="planned")"1" else "0"
                this["category"]=category
            }
            else->this["category"]=filter
        }
    }
    val rows=s.paymentSources(t.activityId)
    val total=totals(f["basis"])
    fun effectiveGroup(group:String)=if(group=="PAID" && (f.yes("planned") || f.yes("visits")))"DAY" else group
    fun byPayment(group:String)=effectiveGroup(group)=="PAID"
    fun selectKind(planned:Boolean,visits:Boolean=false){
        val wasPayment=byPayment(f["group"])
        f["planned"]=if(planned)"1" else "0"
        f["visits"]=if(visits)"1" else "0"
        if(wasPayment!=byPayment(f["group"]))f["date"]=""
    }
    val cashDates=byPayment(f["group"])
    val all=if(cashDates)s.cashPoints(t.activityId,state.accounts,f["basis"],byPlace=map)else total.points
    val places=costLocations(if(map || f["group"] in setOf("AREA","PLACE"))all else emptyList())
    val pinned=places.pinned
    val directory=places.directory
    fun root(id:String?)=s.placeRoot(id)
    fun placeId(v:CostPoint)=root(places.placeId(v))
    fun placeName(v:CostPoint)=places.name(v)
    fun area(v:CostPoint)=places.area(v)
    val visitsWithoutSpend=if(map)p.visitsWithoutSpend(total.points,aliases,places::placeId) else emptyList()
    fun visitArea(n:Stop):String? {
        n.area.opt()?.let{return it}
        val item=place(n.place)?:return null
        return pinned[n.revision]?.cityAtSameLocation(item)
    }
    fun filterName(id:String,items:List<CostPoint>)=items.filter{placeId(it)==id}
        .mapNotNull(::placeName).distinct().joinToString(" / ").ifBlank{place(id)?.fields?.name.orEmpty()}
    fun inLayer(v:CostPoint)=(v.kind!="ACTUAL")==f.yes("planned")
    val layer=all.filter(::inLayer)
    val points=layer.filter{v->!map||(f["area"].isEmpty()||f["area"]==area(v))&&(f["place"].isEmpty()||f["place"]==placeId(v))}.filter{
        (f["category"].isBlank()||f["category"]==(it.category?:"-"))&&(f["date"].isBlank()||it.date==f["date"])}
    var filtering by rememberSaveable{mutableStateOf(false)}
    val groupChoices=listOf("DAY" to word("使用日","利用日"),"PAID" to word("付款日","支払日"),
        "PLACE" to word("地点","場所"),"AREA" to word("区域","エリア"),"CATEGORY" to word("分类","カテゴリ"))
    @Composable fun filters(input:Fields){
        val payment=byPayment(input["group"])
        TravelChoice(word("分组","集計"),effectiveGroup(input["group"]),groupChoices.filter{effectiveGroup(it.first)==it.first}){group->
            if(payment!=byPayment(group))input["date"]=""
            input["group"]=group
        }
        val candidates=if(payment==cashDates)all else if(payment)s.cashPoints(t.activityId,state.accounts,f["basis"],byPlace=map)else total.points
        val dates=if(payment)candidates.mapNotNull{it.date}.distinct().sorted()else p.days.map{it.date}
        input.choice("date",if(payment)word("付款日","支払日")else word("使用日","利用日"),listOf("" to word("全程","全日程"))+dates.map{it to it})
        if(map){
            val choices=if(payment==cashDates)layer else candidates.filter(::inLayer)
            val places=if(f.yes("visits"))visitsWithoutSpend.mapNotNull{root(it.place)}.toSet() else choices.mapNotNull(::placeId).toSet()
            val areas=if(f.yes("visits"))visitsWithoutSpend.mapNotNull(::visitArea).toSet() else choices.mapNotNull(::area).toSet()
            if(areas.isNotEmpty() || input["area"].isNotEmpty())input.choice("area",word("区域","エリア"),
                listOf("" to word("全部","すべて"))+directory.filter{it.id in areas || it.id==input["area"]}.map{it.id to it.name})
            if(places.isNotEmpty() || input["place"].isNotEmpty())input.choice("place",word("地点","場所"),
                listOf("" to word("全部","すべて"))+library.filter{it.place.id in places || it.place.id==input["place"]}.map{
                    it.place.id to if(f.yes("visits"))it.fields.name else filterName(it.place.id,choices)})
        }
        input.choice("category",word("分类","カテゴリ"),listOf("" to word("全部","すべて"),"-" to word("未分类","未分類"))+
            s.categories.filter{c->c.id==input["category"] || candidates.any{it.category==c.id}}.map{it.id to s.path(it.id)})
    }
    if(map&&filtering){
        val input=fields(editing=false){values.putAll(f.values)}
        YSheet(word("筛选","絞り込み"),{filtering=false}){
            filters(input)
            SheetDock{YButton(word("应用筛选","適用"),{
                f.values.putAll(input.values)
                filtering=false
            },Modifier.testTag("cost-filter-apply"),primary=true)}
        }
    }
    TravelPage(if(map)travelText(R.string.travel_money_map)else travelText(R.string.travel_money_ledger),close,action={
        YLink(if(!map&&filtering)word("收起","閉じる")else word("筛选","絞り込み"),{filtering=!filtering},Modifier.testTag("cost-filter"))
    }){
        YTabs(listOf("MINE" to word("承担","負担"),"PAID" to word("实付","支払"),"GROUP" to word("全团","全員")),f["basis"],"report"){f["basis"]=it;basis.value=it}
        if(map){
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                val kind=if(f.yes("visits"))"visits" else if(f.yes("planned"))"planned" else "actual"
                for((key,name) in listOf("actual" to word("已花","支出済み"),"planned" to word("预计","見積もり"),
                    "visits" to word("到访未消费","訪問のみ"))){
                    YRadioChip(name,kind==key,{
                        if(kind==key)return@YRadioChip
                        selectKind(key=="planned",key=="visits")
                        f["category"]=""
                    },Modifier.testTag("cost-kind-"+key))
                }
            }
            val active=listOfNotNull(f["date"].opt(),directory.find{it.id==f["area"]}?.displayName(),
                if(!f.yes("visits"))f["place"].opt()?.let{filterName(it,layer)} else place(f["place"])?.fields?.name,f["category"].opt()?.let{if(it=="-")word("未分类","未分類")else s.path(it)})
            if(active.isNotEmpty())YLink(active.joinToString(" · ")+" ×",{listOf("date","area","place","category").forEach{f[it]=""}})
        }else{
            if(filtering)filters(f)
            else{
                val group=groupChoices.single{it.first==effectiveGroup(f["group"])}.second
                val category=f["category"].opt()?.let{if(it=="-")word("未分类","未分類")else s.path(it)}
                val summary=listOfNotNull(group,f["date"].opt()?:word("全程","全日程"),category).joinToString(" · ")
                YLink(summary,{filtering=true},Modifier.testTag("ledger-filter-summary"),arrow=true)
            }
            YToggle(word("查看预计","予定を見る"),f.yes("planned"),{selectKind(it)})
        }
        val visited=visitsWithoutSpend.filter{n->
            (f["date"].isEmpty() || f["date"]==n.date) && (f["place"].isEmpty() || f["place"]==root(n.place)) &&
            (f["area"].isEmpty() || visitArea(n)==f["area"])}
        if(map){
            val pins=if(f.yes("visits"))visited.mapNotNull{n->
                val revision=pinned[n.revision]
                val place=place(n.place)?.takeIf{it.place.currentRevisionId==n.revision}
                (revision?.fields?:place?.fields)?.geo()?.let{Pin(n.id,n.title,"✓",it)}
            }else costPins(points,pinned)
            val areaFrame=remember(directory,f["area"]){destinationRegion(directory.filter{it.id==f["area"]})}
            GeoMap(pins,emptyList(),Modifier.fillMaxWidth().height(289.dp),region=areaFrame,onPin={
                if(f.yes("visits"))show("node",it.key)else openPoint(points[it.key.substringAfter(':').toInt()])
            })
            if(f.yes("visits")){
                visited.forEach{n->YListRow(n.title,note=n.date,onClick={show("node",n.id)})}
                if(visited.isEmpty())YText(word("暂无记录","記録なし"))
                return@TravelPage
            }
        }
        FactRow(word("合计","合計"),cash(points.sumOf{it.base}))
        if(points.isEmpty()&&(map||f.yes("planned")||f["category"].isNotBlank()||f["date"].isNotBlank()||rows.isEmpty()))
            YText(word("没有符合的记录","該当する記録はありません"))
        val noPlace=word("无地点","場所なし")
        val groups=points.groupBy{v->
            val place=library.find{it.place.id==placeId(v)}
            val revision=pinned[v.placeRevisionId]
            when(effectiveGroup(f["group"])){
                "DAY"->v.date
                "PAID"->if(map && v.latitude==null && v.placeRevisionId==null)
                    listOfNotNull(v.paymentDate,noPlace).joinToString(" · ") else v.paymentDate
                "PLACE"->revision?.fields?.name?:v.branchName.opt()?:place?.fields?.name?:v.latitude?.let{lat->
                    s.eventById[v.eventId]?.merchant.opt()?:v.title.ifBlank{"$lat, ${v.longitude}"}
                }?:noPlace
                "AREA"->places.areaName(v)?:noPlace
                else->v.category?.let{s.path(it)}
            }
        }
        groups.forEach{(key,items)->
            ThemeAuditPanel(key?:word("未分配","未配分"),status=cash(items.sumOf{it.base})){
                items.forEach{v->
                    val note=if(map && cashDates)listOfNotNull(placeName(v),if(v.base<0)word("退款","返金")else null,
                        if(v.placeRevisionId!=null && v.latitude==null)word("未定位","位置なし")else null).joinToString(" · ")else v.date.orEmpty()
                    val context=if(v.kind=="ACTUAL"||map)null else p.costs.find{it.id==v.costId}?.let{p.projectContext(it,v.date)}
                    YListRow(v.title,note=context?:note,value=cash(v.base),onClick={
                    when{v.kind!="ACTUAL"->show("cost",v.costId!!);v.key.startsWith("F:")->record(s.eventById.getValue(v.eventId!!));else->show("bill",v.key)}
                })}
            }
        }
        if(map){
            if(!cashDates)visited.forEach{n->
                YListRow(n.title,note=word("已到访，无消费记录","訪問済み・支出記録なし"),onClick={show("node",n.id)})
            }
        }else{
            if(f["category"].isBlank()&&f["date"].isBlank()&&!f.yes("planned"))rows.filter{v->
                (f["basis"]!="PAID"||v.eventId!=null)&&points.none{it.key==v.key}
            }.forEach{v->
                YListRow(v.title,note=v.date,onClick={show("bill",v.key)})
            }
            s.sharedPayments.filter{it.activityId==t.activityId&&it.deletedAt!=null}.forEach{old->
                YStatusLine(old.title,word("恢复","復元"),{vm.execute{vm.travel.shareDeleted(t,old.id,false)}})
            }
        }
    }
}

@Composable internal fun PlanUi.ReserveTarget(id:String){
    val ui=this
    val existing=state.accounts.funds.find{it.id==id}
    val f=fields(id){this["reserve"]=existing?.reserveId.orEmpty();this["occurrence"]=existing?.occurrenceId.orEmpty()}
    val none="" to word("不关联","関連付けなし")
    YSheet(word("资金预留","資金の確保"),close){
        f.choice("reserve",word("活动预留","シーンの確保"),listOf(none)+s.reserves.filter{it.activityId==t.activityId&&it.active}.map{it.id to it.name+" · "+cash(s.reserveRemaining(it))})
        f.choice("occurrence",word("固定支出","固定費"),listOf(none)+s.pendingOccurrences().filter{it.activityId==t.activityId}.map{it.id to it.name+" · "+it.scheduledDate})
        YButton(word("确认关联","関連付けを確定"),{vm.execute({ui.close()}){vm.travel.connectFunds(t,id,f["reserve"].opt(),f["occurrence"].opt())}},primary=true)
    }
}

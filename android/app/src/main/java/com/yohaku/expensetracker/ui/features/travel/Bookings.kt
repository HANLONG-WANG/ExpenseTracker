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
import android.content.Intent
import android.net.Uri

@Composable private fun PlanUi.paymentLabel(c:Cost?):String {
    if(c?.amount==null)return word("待核价","金額未確認")
    returnLabel(c)?.let{return it}
    val rows=c.quote.portions.map{state.accounts.coverage(it,c.cancelled)}
    return when{
        rows.any{it.unbooked>0}->word("已付未入账","記帳前の支払い")
        rows.none{it.paid>0}->word("未付","未払い")
        rows.any{(it.remaining?:0)>0}->word("部分已付","一部支払い済み")
        else->word("已付","支払済み")
    }
}
@Composable internal fun PlanUi.OrderList(){
    var type by rememberSaveable{mutableStateOf("")}
    var filter by rememberSaveable{mutableStateOf(false)}
    val f=fields(editing=false)
    val all=word("全部","すべて")
    val ui=this
    TravelPage(travelText(R.string.travel_orders),close,action={
        YIconButton("file",word("从文件导入","資料を保存"),{show("files")})
        YIconButton("add",word("新增","追加"),{show("book",type.ifBlank{"TRANSPORT"})},Modifier.testTag("new-order"))
    }){
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
            (listOf("")+bookingTypes).forEach{key->YToggleChip(if(key=="")all else bookingType(key),type==key,{type=key})}
        }
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            @Composable fun action(glyph:String,label:String,invoke:()->Unit){
                Row(Modifier.heightIn(min=42.dp).clickable(role=Role.Button,onClick=invoke),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    YIcon(glyph,Modifier.size(17.dp),LocalYohaku.current.accent)
                    YText(label,13,color=LocalYohaku.current.accent)
                }
            }
            action("card",travelText(R.string.travel_wallet)){show("tickets")}
            action("checklist",travelText(R.string.travel_check_offline)){show("offline")}
            action("settings",word("筛选","絞り込み")){filter=!filter}
            CloudStart(vm,t,t.target().copy(kind="ORDER"),"cloud-orders")
        }
        if(filter){
            f.choice("date",word("使用日","利用日"),listOf("" to all)+p.days.map{it.date to label(it.date)})
            f.choice("state",word("状态","状態"),listOf("" to all)+p.orders.map{it.state}.distinct().map{it to statusName(it)})
            val labels=p.orders.map{o->paymentLabel(p.costs.find{it.target==o.id})}.distinct()
            f.choice("paid",word("付款进度","支払状況"),listOf("" to all)+labels.map{it to it})
            f.toggle("urgent",word("48 小时内到期","48 時間以内に期限"))
            YLink(word("清除","クリア"),{f.values.clear();type=""})
        }
        val orders=p.orders.sortedBy{it.date}.filter{o->
            val expires=listOfNotNull(o.cancelBy,o.deadline,o.stay?.latest,o.stay?.checkOut).any{it.instant.toEpochMilli()-now in 0..172800000}
            (type.isBlank()||type==o.type) && (f["state"].isBlank()||f["state"]==o.state) &&
                (f["paid"].isBlank() || f["paid"]==paymentLabel(p.costs.find{it.target==o.id})) &&
                (f["date"].isBlank() || f["date"]==o.date || f["date"] in o.stay?.nights.orEmpty() ||
                    o.segments.any{it.depart.date==f["date"] || it.arrive.date==f["date"]}) && (!f.yes("urgent")||expires)
        }
        if(orders.isEmpty()){
            if(p.orders.isEmpty()){
                TripArt("EMPTY",Modifier.fillMaxWidth().height(124.dp))
                YButton(word("添加预订","予約を追加"),{show("book",type.ifBlank{"TRANSPORT"})},primary=true)
            }else{
                YText(word("没有符合条件的预订","該当する予約はありません"),color=LocalYohaku.current.muted)
                if(!filter)YButton(word("清除筛选","絞り込みを解除"),{f.values.clear();type=""})
            }
        }
        orders.groupBy{it.date}.forEach{(date,rows)->
                if(date!=null){
                    val d=LocalDate.parse(date)
                    TravelSection(date.takeLast(5).replace('-','/'),word("周","")+word("一二三四五六日","月火水木金土日")[d.dayOfWeek.value-1]+word("","曜日"))
                }
                rows.forEach{o->
                    val cost=p.costs.find{it.target==o.id}
                    OrderRow(o,cost?.amount?.display(),paymentLabel(cost)){show("order",o.id)}
                }
            }
    }
}

@Composable internal fun PlanUi.OrderSheet(o:Order){
    val year=p.days.firstOrNull()?.date?.take(4)
    @Composable fun localTime(label:String,stamp:Stamp,sharedZone:String?=null){
        val date=if(stamp.date.take(4)==year)stamp.date.takeLast(5) else stamp.date
        FactRow(label,date.replace('-','/')+" "+stamp.time)
        if(stamp.zone!=sharedZone)FactRow(word("当地时区","現地の時間帯"),stamp.zone)
    }
    val ui=this
    val c=p.costs.find{it.target==o.id}
    val f=fields{this["fee"]=o.cancelFee.input()}
    var daysOpen by rememberSaveable(o.id){mutableStateOf(false)}
    var cancel by rememberSaveable{mutableStateOf(false)}
    val context=LocalContext.current
    val next=p.tickets.firstOrNull{it.order==o.id && ticketState(it)=="VALID"}
    val editable=o.state !in setOf("CANCELLED","USED")
    TravelPage(bookingType(o.type),close,action={
        if(editable)YIconButton("edit",travelText(R.string.travel_edit_booking),{show("book",o.id)},Modifier.testTag("edit-order"))
    }){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
            Flag(statusName(o.state))
            if(o.reference.isNotBlank() && LocalConfiguration.current.screenWidthDp>=350 && LocalDensity.current.fontScale<1.25f)
                YText(o.reference,13,Modifier.weight(1f).padding(horizontal=10.dp),number=true)
            Flag(paymentLabel(c),false)
        }
        Fold(travelText(R.string.travel_import)){
            ImportControls(vm,t.target().copy(kind="ORDER",date=o.date,order=o.id))
        }
        if(o.state!="CANCELLED")CloudStart(vm,t,t.target().copy(kind="ORDER",order=o.id),"cloud-order")
        PrepLinks(o.id)
        if(o.segments.isEmpty()){
            ReservationCard(o,c.takeIf{o.stay!=null})
            TravelSection(if(o.stay!=null && c?.amount!=null)"02" else "01",word("预订信息","予約情報"))
            TravelGroup{
            FactRow(word("订单号","予約番号"),o.reference)
            FactRow(word("同行人","同行者"),o.people.map{member(it)}.joinToString())
            FactRow(word("预订平台","予約先"),o.provider)
            val zone=o.stay?.checkIn?.zone?:o.start?.zone?:o.end?.zone?:o.deadline?.zone
            zone?.let{FactRow(word("当地时区","現地の時間帯"),it)}
            o.stay?.let{h->
                localTime(word("计划到店","到着予定"),(h.arrive?:h.checkIn),zone)
                h.latest?.let{localTime(word("最晚入住","チェックイン期限"),it,zone)}
                localTime(word("计划离店","出発予定"),(h.leave?:h.checkOut),zone)
                localTime(word("退房截止","チェックアウト期限"),h.checkOut,zone)
                FactRow(word("深夜入住","深夜チェックイン"),h.late)
                FactRow(word("行李寄存","荷物預かり"),h.storage)
                h.drop?.let{localTime(word("寄存时间","預入時刻"),it,zone)}
                h.pickup?.let{localTime(word("取件时间","引取時刻"),it,zone)}
            }
            o.start?.let{localTime(word("开始","開始"),it,zone)}
            o.end?.let{localTime(word("结束","終了"),it,zone)}
            o.deadline?.let{localTime(word("集合或停止入场","集合・最終入場"),it,zone)}
            o.fields.forEach{(k,v)->FactRow(fieldName(k),v)}
            FactRow(word("地址","住所"),o.address)
            MapActions(vm,Endpoint(o.address.ifBlank{o.title},o.place,o.revision),trip=t)
            }
            if(o.stay==null && c!=null)ReservationAmounts(o,c,"02")
        }
        o.segments.forEachIndexed{i,s->
            if(o.segments.size>1)TravelSection((i+1).toString(),vehicleName(s.mode.name)+" · "+statusName(s.state?:o.state))
            TicketCard(o,s)
            TravelGroup{
                FactRow(word("运营方","運行会社"),s.operator)
                FactRow(word("出发时区","出発地の時間帯"),s.depart.zone)
                if(s.arrive.zone!=s.depart.zone)FactRow(word("抵达时区","到着地の時間帯"),s.arrive.zone)
                s.meet?.let{localTime(word("集合时间","集合時刻"),it,s.depart.zone)}
                p.costs.find{it.target==s.id}?.let{part->
                    YText(part.amount?.display()?:word("待核价","金額未確認"),16,number=true)
                    YText(paymentLabel(part))
                }
                s.details.forEach{(k,v)->FactRow(fieldName(k),v)}
                s.seats.forEach{(id,seat)->FactRow(word("座位","座席")+" · "+member(id),seat)}
                MapActions(vm,Endpoint(s.to,s.destination,s.destinationRev),Endpoint(s.from,s.origin,s.originRev),t)
                p.tickets.filter{s.id in it.segments}.forEach{YLink(it.name,{show("ticket",it.id)})}
            }
        }
        if(o.segments.isNotEmpty()){
            FactRow(word("名称","名前"),o.title)
            FactRow(word("同行人","同行者"),o.people.map{member(it)}.joinToString())
            FactRow(word("预订平台","予約先"),o.provider)
            FactRow(word("订单号","予約番号"),o.reference)
        }
        FactRow(word("付款与取消","支払・取消条件"),o.terms)
        FactRow(word("备注","メモ"),o.note)
        o.cancelBy?.let{localTime(word("免费取消至","無料取消期限"),it)}
        o.cancelFee?.let{YText(word("取消费 ","取消料 ")+it.display())}
        c?.amount?.let{amount->
            if(o.segments.isNotEmpty()){
                YText(amount.display(),22,number=true)
                YText(paymentLabel(c))
            }
            c.quote.portions.forEach{portion->
                val price=amount.copy(minor=portion.minor!!)
                YText((if(portion.kind=="DEPOSIT")travelText(R.string.travel_deposit)else word("应付","支払額"))+" · "+price.display())
                val covered=state.accounts.coverage(portion,c.cancelled)
                if(covered.paid>0)YText(word("已关联 ","照合済み ")+price.copy(minor=covered.paid).display())
                if(covered.unbooked>0){
                    val unresolved=state.accounts.unresolved(portion,amount.currency,s.paymentSources(t.activityId))
                    YText((if(unresolved)word("待核 ","要照合 ")else word("已付未入账 ","記帳前の支払い "))+price.copy(minor=covered.unbooked).display())
                }
                portion.due?.let{localTime(word("付款期限","支払期限"),it)}
            }
            RefundStatus(c)
        }
        for(k in listOf("fuel","parking","toll"))p.costs.find{it.target==o.id+":"+k}?.let{
            YText(fieldName(k)+" · "+it.amount?.display().orEmpty())
        }
        c?.let{ProjectRow(it)}
        YLink(word("核对活动流水","明細を確認"),{ui.clear();tab("fees")})
        if(o.website.isNotBlank())YLink(word("办理网站","予約サイト"),{openWeb(context,vm,o.website)})
        if(o.phone.isNotBlank())YLink(word("电话","電話"),{openExternal(context,vm,Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",o.phone,null)))})
        if(o.active) {
            p.nodes.filter{it.order==o.id && !it.system}.distinctBy{it.date}.forEach{n->
                YLink(label(n.date)+" · "+n.title,{select(n.date);ui.clear();tab("plan")})
            }
            if(o.stay!=null)YDisclosure(word("每天的起终点","日別の出発・帰着地点"),daysOpen,{daysOpen=!daysOpen}){
                (o.stay.nights+o.stay.checkOut.date).filter{d->p.days.any{it.date==d}}.forEach{d->
                    YListRow(label(d),note=p.stops(d).filter{it.side!=null}.joinToString(" → "){it.title},onClick={select(d);show("day")})
                }
            }
        }
        p.tickets.filter{it.order==o.id}.forEach{YListRow(it.name,value=statusName(it.state),onClick={show("ticket",it.id)})}
        o.assets.forEach{id->assets.find{it.id==id}?.let{asset->
            YListRow(asset.originalName.ifBlank{asset.text.orEmpty()},onClick={show("ticket","asset:"+id)})
        }}
        if(o.state!="CANCELLED")YLink(word("添加票券","チケット追加"),{show("proof","order:"+o.id)})
        if(editable || next!=null)SheetDock{
            YActionRow{
                if(editable)YButton(travelText(R.string.travel_edit_booking),{show("book",o.id)},primary=next==null)
                if(next!=null)YButton(travelText(R.string.travel_show),{show("ticket",next.id)},Modifier.testTag("order-show"),primary=true)
            }
        }
        if(editable){
            if(o.confirmed)YLink(word("确认已使用","使用済みにする"),{propose("ORDER",external=true){p.reserve(o.copy(state="USED"),now)}})
            YLink(travelText(R.string.travel_cancellation),{cancel=true},danger=true)
        }
        p.history.filter{it.order.id==o.id}.forEach{h->
            val prev=h.order
            YText(prev.date.orEmpty()+" · "+statusName(prev.state)+" → "+statusName(h.after))
            YText(listOf(prev.title,prev.reference,prev.terms,prev.address,prev.stay?.arrive?.toString().orEmpty()).filter{it.isNotBlank()}.joinToString(" · "))
            prev.segments.forEach{YText(it.from+" → "+it.to+" · "+it.depart)}
        }
    }
    if(cancel)YSheet(travelText(R.string.travel_cancellation),{cancel=false},danger=true){
        YText(word("解除未来安排和应付，关联票券作废，保留原件和付款记录。不会自动退款。","今後の予定と支払予定を解除し、チケットを無効にします。原本と支払記録は保持し、自動返金は行いません。"))
        f.field("fee",travelText(R.string.travel_fee),true)
        if(o.confirmed)f.toggle("confirm",word("已在原平台取消","予約元で取消済み"))
        YButton(word("核对取消","取消を確認"),{
            propose("ORDER",external=true){p.reserve(o.copy(state="CANCELLED",cancelFee=f.money("fee",c?.amount?.currency?:p.base)),now,covered=c?.let{state.accounts.covered(it)})}
        },enabled=!o.confirmed||f.yes("confirm"),danger=true)
    }
}

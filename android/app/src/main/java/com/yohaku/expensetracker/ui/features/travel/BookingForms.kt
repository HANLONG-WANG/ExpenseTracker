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

@Composable internal fun vehicleName(code:String)=when(code){
    "FLIGHT"->word("飞机","飛行機");"SHINKANSEN"->word("新干线","新幹線");"EXPRESS"->word("特急","特急")
    "TRAIN"->word("普通列车","普通列車");"BUS"->word("高速大巴","高速バス");"NIGHT"->word("夜行巴士","夜行バス")
    "METRO"->word("地铁","地下鉄");"TRAM"->word("电车","路面電車");"LOCAL"->word("市内公交","路線バス")
    "RENTAL"->word("租车","レンタカー");"DRIVE"->word("自驾","自家用車");"SHIP"->word("轮船","船")
    "TAXI"->word("出租车","タクシー");else->travelText(R.string.travel_move)
}
@Composable internal fun bookingType(code:String)=when(code){
    "MEAL"->word("餐厅","レストラン");"ENTRY"->word("门票","入場券");"INSURANCE"->word("保险","保険")
    "TRANSPORT"->travelText(R.string.travel_transport);"STAY"->travelText(R.string.travel_stay);"PASS"->travelText(R.string.travel_pass)
    else->word("其他预约","その他の予約")
}
internal val bookingTypes=listOf("TRANSPORT","STAY","MEAL","ENTRY","INSURANCE","OTHER","PASS")
@Composable internal fun statusName(code:String)=when(code){
    "INTENT"->word("意向","検討中");"PENDING","CANDIDATE"->word("待确认","確認待ち");"BOOKED"->word("已订","予約済み")
    "CHANGED"->word("已变更","変更済み");"USED"->word("已使用","使用済み");"VOID"->word("已作废","無効")
    "VALID"->word("有效","有効");"EXPIRED"->word("已过期","期限切れ");else->word("已取消","取消済み")
}
@Composable internal fun fieldName(code:String)=when(code){
    "airline"->word("航空公司","航空会社");"flight"->word("航班号","便名");"terminal"->word("出发航站楼","出発ターミナル")
    "arrivalTerminal"->word("抵达航站楼","到着ターミナル");"gate"->word("登机口","搭乗口");"baggage"->word("行李额度","手荷物許容量")
    "checkin"->word("值机","チェックイン");"boarding"->word("登机或登船","搭乗・乗船")
    "train"->word("车次","列車番号");"platform"->word("站台","番線");"coach"->word("车厢","号車")
    "class"->word("指定席或自由席","指定席・自由席");"service"->travelText(R.string.travel_transport_number)
    "meeting"->word("集合地点","集合場所");"line"->word("线路","路線");"direction"->word("方向","方面")
    "transfer"->word("换乘","乗り換え");"exit"->word("出口","出口");"model"->word("车型","車種")
    "insurance"->word("保险","保険");"pickup"->word("取车处","貸出場所");"return"->word("还车处","返却場所")
    "confirmation"->word("预约信息","予約情報");"cabin"->word("舱位","船室");"actualFare"->word("实际费用（仅记录）","実際の運賃（メモ）")
    "table"->word("桌位","席");"course"->word("套餐","コース");"allergy"->word("过敏信息","アレルギー")
    "entrance"->word("入口","入口");"tier"->word("票种","券種");"sale"->word("开售时间","発売日時")
    "policy"->word("保单号","保険証券番号");"line24"->word("紧急联系","緊急連絡先");"person"->word("联系人","担当者")
    "fuel"->word("油费","燃料費");"parking"->word("停车","駐車料金");"toll"->word("路费","通行料")
    else->code
}
@Composable internal fun PlanUi.AssetPicker(f:Fields,key:String){
    ImportControls(vm,t.target().copy(date=date,kind="TICKET"))
    assets.filter{it.activityId==t.activityId && it.kind!="COVER"}.forEach{asset->
        YToggle(asset.originalName.ifBlank{asset.text.orEmpty().take(60)},asset.id in f.ids(key),{f.flip(key,asset.id)})
    }
}
private fun Fields.loadOrder(o:Order?,ui:PlanUi,type:String,linked:Stop?){
    this["id"]=o?.id?:newKey()
    this["title"]=o?.title?:linked?.title.orEmpty();this["type"]=type
    this["status"]=o?.state?:"PENDING"
    this["people"]=o?.people?.joinToString(",")?:ui.available.joinToString(","){it.id}
    this["count"]=(o?.count?:ui.available.size).toString()
    this["provider"]=o?.provider.orEmpty();this["reference"]=o?.reference.orEmpty()
    this["terms"]=o?.terms.orEmpty();this["phone"]=o?.phone.orEmpty();this["web"]=o?.website.orEmpty()
    this["place"]=o?.place?:linked?.place.orEmpty();this["address"]=o?.address.orEmpty();this["note"]=o?.note.orEmpty()
    put("sale",o?.sale);this["lead"]=o?.lead?.toString().orEmpty()
    this["cancelFee"]=o?.cancelFee.input();put("cancelBy",o?.cancelBy);put("deadline",o?.deadline)
    this["assets"]=o?.assets.orEmpty().joinToString(",")
    put("start",o?.start?:linked?.start);put("end",o?.end)
    o?.fields?.forEach{(k,v)->this[k]=v}
    val h=o?.stay
    if(h!=null){
        put("in",h.checkIn);put("out",h.checkOut);put("latest",h.latest);put("arrival",h.arrive);put("leave",h.leave)
        put("drop",h.drop);put("pickup",h.pickup)
        this["room"]=h.room;this["breakfast"]=h.breakfast;this["late"]=h.late;this["storage"]=h.storage
    }
    this["autoStart"]=if(h?.autoStart!=false)"1" else "0";this["autoEnd"]=if(h?.autoEnd!=false)"1" else "0"
    this["size"]=(o?.segments?.size?.coerceAtLeast(1)?:1).toString()
    listOf("fuel","parking","toll").forEach{k->this[k]=ui.p.costs.find{it.target==o?.id+":"+k}?.amount.input()}
    o?.segments?.forEachIndexed{i,s->
        this["id$i"]=s.id;this["mode$i"]=s.mode.name;this["from$i"]=s.from;this["to$i"]=s.to
        this["operator$i"]=s.operator;this["origin$i"]=s.origin.orEmpty();this["destination$i"]=s.destination.orEmpty()
        this["state$i"]=s.state.orEmpty();put("depart$i",s.depart);put("arrive$i",s.arrive);put("meet$i",s.meet)
        put("opens$i",s.checkInOpens)
        s.details.forEach{(k,v)->this["$k$i"]=v}
        s.seats.forEach{(k,v)->this["seat$i-$k"]=v}
    }
}
@Composable private fun PlanUi.SegmentEditor(f:Fields,i:Int){
    val mode=Vehicle.valueOf(f.v("mode$i","TRAIN"))
    TravelGroup{
        YText(word("第 ${i+1} 段","区間 ${i+1}"),17)
        TravelChoice(word("交通方式","交通手段"),mode.name,Vehicle.entries.map{it.name to vehicleName(it.name)}){f["mode$i"]=it}

        f.field("from$i",when(mode){Vehicle.FLIGHT->word("出发机场","出発空港");Vehicle.SHIP->word("出发码头","出港地");else->word("上车点","出発地")})

        f.dateTime("depart$i",travelText(R.string.travel_start),date,day.zone)
        f.field("to$i",when(mode){Vehicle.FLIGHT->word("抵达机场","到着空港");Vehicle.SHIP->word("抵达码头","入港地");else->word("下车点","到着地")})

        f.dateTime("arrive$i",travelText(R.string.travel_arrive),f.v("depart${i}D",date),f.v("depart${i}Z",day.zone))
        var extra by rememberSaveable{mutableStateOf(false)}
        f.revealOnError("meet$i"){extra=true}
        f.revealOnError("opens$i"){extra=true}
        YDisclosure(word("班次、座位与关联地点","便名・座席・場所"),extra,{extra=!extra},toggleTag="segment-extra-$i"){
        f.field("operator$i",word("运营方","運行会社"))
        PlacePicker(f,"origin$i",word("关联出发地点","出発地を選択"))
        PlacePicker(f,"destination$i",word("关联抵达地点","到着地を選択"))
        f.dateTime("meet$i",word("集合时间","集合時刻"),f.v("depart${i}D",date),f.v("depart${i}Z",day.zone),true)
        if(mode==Vehicle.FLIGHT)f.dateTime("opens$i",word("值机开放","チェックイン開始"),f.v("depart${i}D",date),f.v("depart${i}Z",day.zone),true)
        mode.fields.forEach{k->f.field("$k$i",fieldName(k))}
        if(mode !in setOf(Vehicle.DRIVE,Vehicle.RENTAL,Vehicle.TAXI))
            f.ids("people").forEach{m->f.field("seat$i-$m",word("座位","座席")+" · "+member(m))}
        f.choice("state$i",word("区间状态","区間の状態"),listOf("" to word("同订单","予約に合わせる"))+
            listOf("CANCELLED","USED").map{it to statusName(it)})
        }
    }
}

@Composable private fun PlanUi.StayEditor(f:Fields){
    val start=f.v("inD",date)
    val finish=f.v("outD",p.days.getOrNull(p.days.indexOf(day)+1)?.date?:date)
    val zone=f.v("inZ",day.zone)
    f.dateTime("in",word("入住开放","チェックイン開始"),date,day.zone)
    f.dateTime("latest",word("最晚入住","チェックイン期限"),start,zone,true)
    f.dateTime("arrival",word("计划到店","到着予定"),start,zone,true)
    f.dateTime("out",word("退房截止","チェックアウト期限"),finish,zone)
    f.dateTime("leave",word("计划离店","出発予定"),finish,zone,true)
    f.toggle("autoStart",word("默认从这里出发","出発地にする"))
    f.toggle("autoEnd",word("默认返回这里","帰着地にする"))
    f.field("room",word("房型","部屋タイプ"));f.field("breakfast",word("早餐","朝食"))
    f.field("late",word("深夜入住","深夜チェックイン"));f.field("storage",word("行李寄存","荷物預かり"))
    f.dateTime("drop",word("寄存时间","預ける時刻"),start,zone,true)
    f.dateTime("pickup",word("取件时间","受け取る時刻"),finish,zone,true)
}

@Composable internal fun PlanUi.OrderForm(key:String){
    val ui=this
    val old=p.orders.find{it.id==key}
    val candidate=if(key.startsWith("copy/"))p.orders.find{it.id==key.substringAfter('/')} else null
    val type=old?.type?:candidate?.type?:key.substringBefore('/').substringBefore('@')
    val before=key.substringAfter('@',"").opt()
    val linked=p.nodes.find{it.id==key.substringAfter('/',"")}
    val replace=if(type=="TRANSPORT" && linked!=null)p.stops(date).pairs().find{it.second==linked} else null
    val f=fields{
        loadOrder(old?:candidate?.copy(id=newKey(),state="INTENT",reference="",assets=emptyList(),linkedNode=null,
            segments=candidate.segments.map{it.copy(id=newKey(),state=null,replaces=null,seats=emptyMap())}),ui,type,linked.takeIf{replace==null})
        if(replace!=null){
            this["from0"]=place(replace.first.endpoint)?.fields?.name?:replace.first.title
            this["to0"]=replace.second.title
            this["origin0"]=replace.first.endpoint.orEmpty();this["destination0"]=replace.second.place.orEmpty()
        }
    }
    val activeType=f["type"]
    val edge=p.moves.find{replace!=null && it.active && it.to==linked?.id}
    val estimate=p.costs.find{it.target==(old?.id?:edge?.id?:linked?.id)}
    val money=priceFields(estimate)
    val bySegment=activeType=="TRANSPORT" && f["size"].toInt()>1
    val prices=if(bySegment)List(f["size"].toInt()){i->
        val id=old?.segments?.getOrNull(i)?.id
        priceFields(p.costs.find{it.target==id})
    }else emptyList()
    var more by rememberSaveable{mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val originalSplit=old?.segments?.any{seg->p.costs.any{it.target==seg.id}}==true
    var split by rememberSaveable{mutableStateOf(originalSplit)}
    val actual=(old?.confirmed!=true && f["status"]=="BOOKED") || old!=null && f["status"]!=old.state && old.confirmed ||
        (0 until f["size"].toInt()).any{f["state$it"].opt()!=old?.segments?.getOrNull(it)?.state}
    var terms by rememberSaveable{mutableStateOf(false)}
    val moneyChanged=money.changed()
    val splitChanges=prices.map{it.changed()}.any{it}
    TravelDraft(bookingType(activeType),f.changed() or moneyChanged or splitChanges or (split!=originalSplit),busy,close){
        TravelGroup{
        if(linked!=null && replace==null){
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                listOf("MEAL","ENTRY","OTHER").forEach{k->YToggleChip(bookingType(k),activeType==k,{f["type"]=k},Modifier.testTag("link-"+k))}
            }
            linked.place?.let{place(it)}?.fields?.address?.takeIf{it.isNotBlank()}?.let{YText(it)}
        }
        if(old==null && linked==null)f.choice("type",word("预订类型","予約の種類"),bookingTypes.map{it to bookingType(it)})
        f.field("title",travelText(R.string.travel_stop_name))

        f.choice("status",word("状态","状態"),(if(old?.confirmed==true)listOf(old.state,"CHANGED").distinct() else listOf("INTENT","PENDING","BOOKED")).map{it to statusName(it)})
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Column(Modifier.weight(1f)){People(f)}
            Column(Modifier.width(82.dp)){f.field("count",word("人数","人数"),true)}
        }
        if(activeType!="TRANSPORT" && linked==null && old?.linkedNode==null){
            PlacePicker(f,"place",word("关联地点","場所"))
            f.field("address",word("当地地址","現地の住所"))
        }
        }
        TravelSection("01",if(activeType=="TRANSPORT")word("班次与时间","便と日時") else word("时间","日時"))
        when(activeType){
            "STAY"->TravelGroup{StayEditor(f)}
            "TRANSPORT"->{
                val size=f["size"].toInt()
                repeat(size){SegmentEditor(f,it)}
                if(replace==null){
                    YLink(word("添加联程","乗り継ぎを追加"),{f["size"]=(size+1).toString();f["from$size"]=f["to${size-1}"]})
                    YLink(word("添加返程","復路を追加"),{
                        f["size"]=(size+1).toString();f["from$size"]=f["to${size-1}"];f["to$size"]=f["from0"]
                        f["origin$size"]=f["destination${size-1}"];f["destination$size"]=f["origin0"]
                    })
                    if(size>maxOf(1,old?.segments?.size?:0))YLink(word("移除末段","最後の区間を外す"),{f["size"]=(size-1).toString()},danger=true)
                }
            }
            else->TravelGroup{
                f.dateTime("start",word("开始","開始"),date,day.zone)
                f.dateTime("end",word("结束","終了"),f.v("startD",date),f.v("startZ",day.zone),true)
                f.dateTime("deadline",word("集合或停止入场","集合・最終入場"),f.v("startD",date),f.v("startZ",day.zone),true)
                orderFields[activeType].orEmpty().forEach{f.field(it,fieldName(it))}
            }
        }
        f.field("lead",word("提前提醒（分，留空随类别）","通知（分前、空欄は種類に従う）"),true)
        if(f["lead"].isNotBlank()&&!prep.enabled)YText(word("本次旅行提醒已关闭","この旅の通知はオフです"),color=LocalYohaku.current.warm)
        f.dateTime("sale",word("开售","発売"),date,day.zone,true)
        TravelSection("02",word("价格","料金"))
        TravelGroup{
        if(bySegment)YToggle(word("按区间定价","区間ごとに見積もる"),split,{split=it})
        if(bySegment && split)prices.forEachIndexed{i,value->
            YText(f["from$i"]+" → "+f["to$i"],17)
            PriceEditor(value,true)
        }else PriceEditor(money,true)
        if(activeType=="TRANSPORT" && (0 until f["size"].toInt()).any{f["mode$it"] in listOf("DRIVE","RENTAL")})
            listOf("fuel","parking","toll").forEach{f.field(it,fieldName(it),true)}
        }
        TravelSection("03",word("预订资料","予約情報"))
        TravelGroup{
        f.revealOnError("cancelBy"){terms=true}
        YDisclosure(word("平台、订单号与条款","予約先・番号・条件"),terms,{terms=!terms},toggleTag="booking-terms"){
        f.field("provider",word("预订平台","予約先"))
        f.field("reference",word("订单号","予約番号"))
        f.dateTime("cancelBy",travelText(R.string.travel_deadline),date,day.zone,true)
        f.field("cancelFee",travelText(R.string.travel_fee),true)
        f.field("terms",word("付款与取消条款","支払・取消条件"))
        f.field("web",word("办理网站","予約サイト"))
        f.field("phone",word("电话","電話番号"))
        }
        f.field("note",word("备注","メモ"))
        YDisclosure(word("票券与原件","チケット・原本"),more,{more=!more}){AssetPicker(f,"assets")}
        }
        if(actual || old?.confirmed==true)f.toggle("confirmed",word("已在原平台确认","予約元で確認済み"))
        val required=when(activeType){
            "STAY"->listOf("in","out")
            "TRANSPORT"->(0 until f["size"].toInt()).flatMap{i->listOf("from$i","to$i","depart$i","arrive$i")}
            else->listOf("start")
        }
        SheetDock(aboveKeyboard=true){YButton(travelText(R.string.travel_review_booking),{
            val clocks=when(activeType){
                "STAY"->listOf("in","latest","arrival","out","leave","drop","pickup")
                "TRANSPORT"->(0 until f["size"].toInt()).flatMap{i->listOf("depart$i","arrive$i","meet$i")+if(f["mode$i"]=="FLIGHT")listOf("opens$i")else emptyList()}
                else->listOf("start","end","deadline")
            }
            if(!f.checkFields(required+listOf("title","count"),clocks+"cancelBy"+"sale"))return@YButton
            if(!(if(bySegment && split)prices else listOf(money)).all{it.checkDue()})return@YButton
            propose("ORDER",external=f.yes("confirmed")){
                buildOrder(old,linked,replace,f,money,if(split)prices else emptyList(),before,moneyChanged)
            }
        },Modifier.testTag("booking-preview"),primary=true,enabled=!busy && (!actual || f.yes("confirmed")))}
    }
}


private fun PlanUi.buildOrder(old:Order?,linked:Stop?,replace:Pair<Stop,Stop>?,f:Fields,money:Fields,prices:List<Fields>,before:String?,moneyChanged:Boolean):Itinerary {
    val type=f["type"]
    val code=money["currency"]
    val people=f.ids("people")
    val title=f["title"]
    var plan=p
    val segments=if(type!="TRANSPORT")emptyList() else List(f["size"].toInt()){i->
        val vehicle=Vehicle.valueOf(f.v("mode$i","TRAIN"))
        val start=requireNotNull(f.stamp("depart$i",date,day.zone))
        val end=requireNotNull(f.stamp("arrive$i",start.date,start.zone))
        val prior=old?.segments?.getOrNull(i)
        val edge=if(i==0 && replace!=null){
            require(start.date==date && end.date==date)
            p.moves.find{it.active && it.to==replace.second.id}?:Move(replace.first.id,replace.second.id).also{plan=p.withMove(it)}
        }else null
        Segment(prior?.id?:newKey(),vehicle,f["from$i"],f["to$i"],start,end,f.stamp("meet$i",start.date,start.zone),
            f["origin$i"].opt(),f["destination$i"].opt(),vehicle.fields.associateWith{f["$it$i"]}.filterValues{it.isNotBlank()},
            people.associateWith{f["seat$i-$it"]}.filterValues{it.isNotBlank()},f["operator$i"],f["state$i"].opt(),
            prior?.replaces?:edge?.id,prior?.originRev?.takeIf{prior.origin==f["origin$i"]},
            prior?.destinationRev?.takeIf{prior.destination==f["destination$i"]},if(vehicle==Vehicle.FLIGHT)f.stamp("opens$i",start.date,start.zone) else null)
    }
    val stay=if(type!="STAY")null else {
        val start=requireNotNull(f.stamp("in",date,day.zone))
        val end=requireNotNull(f.stamp("out",p.days.getOrNull(p.days.indexOf(day)+1)?.date?:date,start.zone))
        Stay(start,end,f.stamp("latest",start.date,start.zone),f.stamp("arrival",start.date,start.zone),
            f.stamp("leave",end.date,end.zone),f.stamp("drop",start.date,start.zone),f.stamp("pickup",end.date,end.zone),
            f["room"],f["breakfast"],f["late"],f["storage"],f.yes("autoStart"),f.yes("autoEnd"))
    }
    val start=if(stay==null && segments.isEmpty())requireNotNull(f.stamp("start",date,day.zone))else null
    val draft=Order(id=f["id"],title=title,type=type,state=f["status"],place=f["place"].opt(),
        revision=old?.revision?.takeIf{old.place==f["place"]}?:linked?.revision?.takeIf{replace==null},address=f["address"],phone=f["phone"],
        provider=f["provider"],reference=f["reference"],website=f["web"],terms=f["terms"],note=f["note"],
        people=people,count=f["count"].toInt(),start=start,end=start?.let{f.stamp("end",it.date,it.zone)},
        deadline=start?.let{f.stamp("deadline",it.date,it.zone)},cancelBy=f.stamp("cancelBy",date,day.zone),sale=f.stamp("sale",date,day.zone),lead=f.int("lead"),
        cancelFee=f.money("cancelFee",code),stay=stay,segments=segments,assets=f.ids("assets"),
        fields=orderFields[type].orEmpty().associateWith{f[it]}.filterValues{it.isNotBlank()},
        linkedNode=old?.linkedNode?:linked?.id?.takeIf{replace==null})
    val o=if(old?.confirmed==true && old.changesService(draft))draft.copy(state="CHANGED") else draft
    val dates=stay?.nights?:listOfNotNull(o.date)
    val targets=segments.map{it.id}+stay?.nights.orEmpty().map{o.id+":"+it}
    val inherit=(o.linkedNode!=null && p.costs.any{it.target==o.linkedNode} && (money["amount"].isBlank() || old==null && !moneyChanged && !o.confirmed)) ||
        old!=null && p.costs.none{it.target==o.id} && !moneyChanged && money["amount"].isBlank()
    val cost=if(prices.isEmpty() && !inherit)price(money,o.id,title,o.confirmed,dates,targets)else null
    plan=plan.reserve(o,now,before).price(cost,o.id)
    segments.forEachIndexed{i,seg->
        val part=prices.getOrNull(i)?.let{price(it,seg.id,seg.from+" → "+seg.to,o.confirmed,listOf(seg.depart.date))
            .copy(cancelled=seg.state=="CANCELLED")}
        plan=plan.price(part,seg.id)
    }
    for(k in listOf("fuel","parking","toll")){
        val target=o.id+":"+k
        val amount=f.money(k,code)
        if(amount==null){plan=plan.price(null,target);continue}
        val q=Quote(amount).allocate(people,null)
        plan=plan.price(Cost(target,title+" · "+k,q,related=listOf(o.id),dates=dates),target)
    }
    return plan
}

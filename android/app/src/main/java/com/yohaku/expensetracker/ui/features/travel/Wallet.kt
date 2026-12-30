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
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.yohaku.expensetracker.data.backup.BackupArchive
import kotlinx.coroutines.*

internal val ticketTypes=listOf("QR","BOARDING","PDF","PHOTO","SCREEN","EMAIL","FILE","LINK","DYNAMIC","PASS","IC")
@Composable internal fun ticketName(k:String)=when(k){
    "QR"->word("电子码","電子コード");"BOARDING"->travelText(R.string.travel_boarding);"PDF"->"PDF"
    "PHOTO"->word("照片","写真");"SCREEN"->word("截图","スクリーンショット");"EMAIL"->word("确认邮件","確認メール")
    "LINK"->word("链接","リンク");"DYNAMIC"->word("动态码","動的コード");"PASS"->travelText(R.string.travel_pass)
    "IC"->word("交通 IC 卡","交通系 IC カード");else->word("文件","ファイル")
}
internal fun PlanUi.ticketTime(t:Ticket):Long?=t.start?.instant?.toEpochMilli()?:p.orders.firstOrNull{it.id==t.order}?.let{o->
    (o.start?:o.stay?.checkIn?:o.segments.firstOrNull{t.segments.isEmpty()||it.id in t.segments}?.depart)?.instant?.toEpochMilli()
}
internal fun PlanUi.ticketState(t:Ticket)=if(t.state=="VALID" && (t.end?.instant?.toEpochMilli()?:Long.MAX_VALUE)<=now)"EXPIRED" else t.state
@Composable internal fun PlanUi.TicketLink(n:Stop){
    val order=n.order?:p.moves.find{it.active && it.to==n.id}?.order?:return
    p.tickets.filter{it.order==order && (it.segments.isEmpty()||n.segment==null||n.segment in it.segments)}.forEach{ticket->
        YLink(travelText(R.string.travel_show)+" · "+ticket.name,{show("ticket",ticket.id)},Modifier.testTag("show-"+ticket.id))
    }
}
@Composable internal fun PlanUi.passSavingText(ticket:Ticket,future:Boolean=false):String{
    val saving=s.passSaving(p,ticket,state.accounts,future)
    return when{
        saving!=null->saving.display()
        p.saving(ticket,future)==null->word("缺价格","価格未確認")
        else->word("待核","要確認")
    }
}

@Composable internal fun PlanUi.Wallet(){
    var pass by rememberSaveable{mutableStateOf(false)}
    val list=p.tickets.filter{!pass || it.type in setOf("IC","PASS")}.sortedWith(compareBy<Ticket>{ticketState(it)!="VALID"}
        .thenBy{ticketTime(it)?.let{v->v<now}?:false}.thenBy{ticketTime(it)?:Long.MAX_VALUE})
    TravelPage(travelText(R.string.travel_wallet),close,action={
        YIconButton("file",word("导入原件","原本を保存"),{show("files")})
        YIconButton("add",word("新增","追加"),{show("proof",if(pass)"new-pass" else "")},Modifier.testTag("new-ticket"))
    }){
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            YLink(travelText(R.string.travel_check_offline),{show("offline")},Modifier.testTag("offline-check"))
            CloudStart(vm,t,t.target().copy(kind="TICKET"),"cloud-wallet")
            YToggleChip("Pass · IC",pass,{pass=!pass},Modifier.testTag("wallet-pass"))
        }
        if(list.isEmpty()){
            TripArt("EMPTY",Modifier.fillMaxWidth().height(124.dp))
            if(pass)YText(word("还没有周游券或 IC 卡","周遊券・IC カードはありません"))
            YButton(word("添加票券","チケットを追加"),{show("proof",if(pass)"new-pass" else "")},primary=true)
        }
        val next=list.firstOrNull{ticketState(it)=="VALID"}
        if(next!=null){
            val booking=p.orders.find{it.id==next.order}
            val leg=booking?.segments?.firstOrNull{it.state!="CANCELLED" && (next.segments.isEmpty() || it.id in next.segments)}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){TravelSection("01",word("下一张票","次のチケット"))}
                if(booking!=null)YLink(travelText(R.string.travel_orders),{show("order",booking.id)})
                YIconButton("edit",word("编辑","編集")+" · "+next.name,{show("proof",next.id)},Modifier.testTag("wallet-edit-"+next.id))
            }
            Column(Modifier.fillMaxWidth().testTag("wallet-"+next.id).clickable{show("ticket",next.id)}){
                if(booking!=null && leg!=null)TicketCard(booking,leg)
                else if(booking!=null && booking.segments.isEmpty()){
                    ReservationCard(booking,p.costs.find{it.target==booking.id},inWallet=true)
                    FactRow(ticketName(next.type),next.name)
                }else {
                    val kind=booking?.art()?:next.type
                    if(kind=="STAY")TripArt(kind,Modifier.fillMaxWidth().height(108.dp).clip(RoundedCornerShape(9.dp)))
                    YText(next.name,21,bold=true)
                    YText(ticketName(next.type)+" · "+statusName(ticketState(next)),14)
                    next.start?.let{YText(it.toString(),14)}
                }
                if(next.proofs.isEmpty() && next.url.isNotBlank())YText(travelText(R.string.travel_only_online),color=LocalYohaku.current.warm)
            }
            SheetDock(aboveKeyboard=true){YButton(travelText(R.string.travel_show),{show("ticket",next.id)},Modifier.testTag("wallet-show"),primary=true)}
        }
        if(list.any{it!=next})TravelSection("02",word("其他凭证","ほかのチケット"))
        list.forEach{ticket->
            if(ticket!=next || ticket.type in setOf("PASS","IC"))TravelGroup{
                if(ticket!=next)Row(Modifier.fillMaxWidth().testTag("wallet-"+ticket.id).clickable{show("ticket",ticket.id)},
                    horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                    ArtTile(p.orders.find{it.id==ticket.order}?.art()?:ticket.type)
                    Column(Modifier.weight(1f)){
                        YText(ticket.name,17,bold=true)
                        YText(ticketName(ticket.type)+" · "+statusName(ticketState(ticket)))
                        ticket.start?.let{YText(it.toString(),13)}
                        if(ticket.proofs.isEmpty() && ticket.url.isNotBlank())YText(travelText(R.string.travel_only_online),color=LocalYohaku.current.warm)
                    }
                    YIcon("arrow",Modifier.size(16.dp))
                }
                if(ticket.type=="PASS"){
                    YText(listOf(ticket.region,ticket.coverage).filter{it.isNotBlank()}.joinToString(" · "))
                    if(ticket.state=="VALID" && p.rides(ticket).size!=ticket.uses.size)
                        YText(word("有乘次不在有效期或适用范围内","有効期間・対象外の乗車あり"),color=LocalYohaku.current.warm)
                    YText(word("实际节省 ","実際の節約 ")+passSavingText(ticket,false))
                    YText(word("全期预计 ","全期間の見込み ")+passSavingText(ticket,true))
                }
                (p.costs.find{it.target==ticket.id}?:p.costs.find{it.target==ticket.order})?.let{ProjectRow(it)}
                p.effective().filter{it.target.startsWith("supplement:")&&ticket.id in it.related}.forEach{ProjectRow(it)}
                if(ticket.type=="IC"){
                    val ic=s.accounts.find{it.id==ticket.account}
                    YText(ic?.name?:word("未关联账户","口座未連携"))
                    if(ic?.active==true)YLink(word("充值 · 转账","チャージ・振替"),{
                        val draft=s.newTransferDraft(LocalDate.now(vm.repository.clock).toString(),toAccountId=ic.id)
                        clear();begin(draft)
                    })
                }
                if(ticket!=next)YLink(word("编辑","編集"),{show("proof",ticket.id)},Modifier.testTag("wallet-edit-"+ticket.id))
            }
        }
    }
}

@Composable private fun TicketOptions(f:Fields,old:Ticket?){
    val types=ticketTypes.map{it to ticketName(it)}
    val states=listOf("CANDIDATE","VALID","USED","VOID","EXPIRED").map{it to statusName(it)}
    val typeLabel=word("类型","種類")
    val stateLabel=word("状态","状態")
    val locked=old!=null && old.type in listOf("PASS","IC")
    if(LocalConfiguration.current.screenWidthDp<360 || LocalDensity.current.fontScale>1.15f){
        Column{
            if(locked)Flag(ticketName(f["type"])) else f.choice("type",typeLabel,types)
            f.choice("state",stateLabel,states)
        }
        return
    }
    var opened by rememberSaveable{mutableStateOf("")}
    @Composable fun trigger(key:String,label:String,value:String){
        YSelectTrigger(label,opened==key,{opened=if(opened==key)"" else key}){
            YText(value,14,Modifier.weight(1f),lineHeightMultiplier=1.35f)
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1.2f)){
            if(locked)Flag(ticketName(f["type"])) else trigger("type",typeLabel,ticketName(f["type"]))
        }
        Column(Modifier.weight(1f)){trigger("state",stateLabel,statusName(f["state"]))}
    }
    if(opened.isNotBlank())Column{
        for((value,label)in if(opened=="type")types else states){
            YRadioRow(label,f[opened]==value,{f[opened]=value;opened=""})
        }
    }
}

@Composable internal fun PlanUi.TicketForm(id:String){
    val ui=this
    val old=p.tickets.find{it.id==id}
    val q=p.costs.find{it.target==old?.id}
    val price=priceFields(q)
    val f=fields{
        this["order"]=old?.order?:id.substringAfter("order:","")
        this["type"]=old?.type?:if(id=="new-pass")"PASS" else "QR";this["name"]=old?.name.orEmpty()
        this["state"]=old?.state?:"VALID"
        this["url"]=old?.url.orEmpty();this["instructions"]=old?.instructions.orEmpty()
        this["account"]=old?.account.orEmpty()
        this["people"]=old?.people?.joinToString(",")?:me
        this["segments"]=old?.segments.orEmpty().joinToString(",")
        this["assets"]=old?.proofs.orEmpty().map{it.asset}.distinct().joinToString(",")
        old?.proofs?.groupBy{it.asset}?.forEach{(asset,rows)->
            this["copies"+asset]=rows.size.toString()
            rows.forEachIndexed{i,proof->
                val key="$asset/$i"
                this["person"+key]=proof.member.orEmpty()
                this["leg"+key]=proof.segment.orEmpty()
                this["page"+key]=proof.page.toString()
            }
        }
        put("start",old?.start);put("end",old?.end);put("active",old?.activated)
        this["region"]=old?.region.orEmpty();this["coverage"]=old?.coverage.orEmpty();this["activation"]=old?.activation.orEmpty()
        old?.uses?.forEach{u->
            val key=u.segment+u.member
            this[key]="1";this["fare$key"]=u.fare.input();this["extra$key"]=u.extra.input()
            if(u.usedAt!=null)this["used$key"]="1"
        }
    }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val pass=f["type"]=="PASS"
    val ic=f["type"]=="IC"
    val people=f.ids("people")
    val segments=p.orders.filter{if(pass)it.active || it.segments.any{s->s.id in old?.segments.orEmpty()} else it.id==f["order"]}.flatMap{it.segments}
    val selection=segments.filter{it.id in f.ids("segments")}
    TravelDraft(travelText(R.string.travel_save_ticket),f.changed() or price.changed(),busy,close){
        TravelGroup{
        f.field("name",word("票名","チケット名"))
        TicketOptions(f,old)
        Column{
            f.choice("order",travelText(R.string.travel_orders),listOf("" to word("独立票券","単独チケット"))+
                p.orders.filter{it.active || it.id==old?.order}.map{it.id to it.title})
        }
        YText(word("持有人","利用者"))
        People(f)
        }
        TravelSection("01",word("有效期","有効期間"))
        TravelGroup{
        f.dateTime("start",word("生效时间","有効開始"),date,day.zone,true)
        f.dateTime("end",travelText(R.string.travel_valid_until),date,day.zone,true)
        if(ic){
            f.choice("account",word("交通 IC 账户","交通系 IC 口座"),listOf("" to word("不关联","連携なし"))+
                s.accounts.filter{it.type=="IC" && it.active}.map{it.id to it.name})
        }
        if(pass){
            f.field("region",word("地区","地域"));f.field("coverage",word("适用范围","適用範囲"))
            f.field("activation",word("启用规则","利用開始条件"))
            f.dateTime("active",word("实际启用","利用開始"),date,day.zone,true)
            PriceEditor(price,true)
        }
        }
        if(segments.isNotEmpty())TravelSection("02",word("乘次","乗車区間"))
        segments.forEach{seg->
            YToggle(seg.from+" → "+seg.to+" · "+seg.depart.date.takeLast(5).replace('-','/')+" "+seg.depart.time,seg in selection,{f.flip("segments",seg.id)},Modifier.testTag("pass-leg-"+seg.id))
            if(pass && seg in selection)people.forEach{m->
                val key=seg.id+m
                YToggle(member(m),f.yes(key),{f[key]=if(it)"1" else "0"},Modifier.testTag("pass-rider-"+key))
                if(f.yes(key)){
                    f.field("fare$key",word("普通票价","通常運賃"),true)
                    f.field("extra$key",word("另付补差","追加料金"),true)
                    f.toggle("used$key",word("已乘坐","乗車済み"))
                }
            }
        }
        TravelSection(if(segments.isEmpty())"02" else "03",word("出示","提示"))
        f.field("url",word("线上入口","オンライン URL"),hint="https://")
        f.field("instructions",word("使用说明","利用方法"))
        AssetPicker(f,"assets")
        val controls=assets.filter{it.id in f.ids("assets")}
        val proofs=controls.flatMap{asset->
            val copies=f.v("copies"+asset.id,"1").toInt()
            List(copies){asset to (asset.id+"/"+it)}
        }
        proofs.forEach{(asset,key)->
            YText(asset.originalName,16)
            f.choice("person"+key,travelText(R.string.travel_ticket_holder),listOf("" to word("共用","共通"))+people.map{it to member(it)})
            if(selection.isNotEmpty())f.choice("leg"+key,word("区间","区間"),listOf("" to word("全程","全区間"))+
                selection.map{it.id to (it.from+" → "+it.to)})
            if(asset.mime=="application/pdf")f.field("page"+key,word("PDF 页码","PDF ページ"),true)
            val copies=f.v("copies"+asset.id,"1").toInt()
            if(key.endsWith("/"+(copies-1)))FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                YLink(word("增加票面","券面を追加"),{f["copies"+asset.id]=(copies+1).toString()})
                if(copies>1)YLink(word("取消此页关联","ページの関連を解除"),{f["copies"+asset.id]=(copies-1).toString()},danger=true)
            }
        }
        if(old!=null && old.proofs.any{it.asset !in f.ids("assets")})
            YText(word("将解除票面与原件的关联，资料仍保存在本机。","チケットとの関連を解除します。原本は端末に残ります。"),color=LocalYohaku.current.warm)
        SheetDock(aboveKeyboard=true){YButton(travelText(R.string.travel_review_ticket),{
            if(!f.checkFields(emptyList(),listOf("start","end","active")))return@YButton
            if(pass && !price.checkDue())return@YButton
            propose("TICKET"){
                val uses=if(!pass)emptyList()else selection.flatMap{seg->people.mapNotNull{m->
                    val key=seg.id+m
                    if(!f.yes(key))null else UsePass(seg.id,m,f.money("fare$key",price["currency"]),
                        f.money("extra$key",price["currency"]),if(f.yes("used$key"))old?.uses?.find{it.member==m && it.segment==seg.id}?.usedAt?:now else null)
                }}
                val ticket=Ticket(old?.id?:newKey(),f["name"],f["type"],f["state"],f["order"].opt(),people,
                    selection.map{it.id},proofs.map{(a,key)->Proof(a.id,f["person"+key].takeIf{it in people},
                        f["leg"+key].takeIf{value->selection.any{it.id==value}},f.int("page"+key)?:1)},
                    f["url"],f["instructions"],f.stamp("start",date,day.zone),f.stamp("end",date,day.zone),
                    f["region"],f["coverage"],f["activation"],f.stamp("active",date,day.zone),uses,if(ic)f["account"].opt()else null)
                require(uses.none{it.usedAt!=null} || ticket.state!="CANDIDATE"){"候选券不能核销 / 候補のパスは利用済みにできません"}
                var result=p.copy(tickets=p.tickets.filterNot{it.id==ticket.id}+ticket)
                for(use in uses.filter{it.usedAt!=null && it !in old?.uses.orEmpty()}){
                    require(result.covers(ticket.copy(state="VALID"),use.copy(usedAt=null))){"请核对乘车人、区间与有效期 / 利用者・区間・有効期間を確認してください"}
                }
                if(pass){
                    val committed=ticket.state in setOf("VALID","USED","EXPIRED") || q?.committed==true && ticket.state!="VOID"
                    val cost=price(price,ticket.id,ticket.name,committed,listOf(ticket.start?.date?:q?.dates?.firstOrNull()?:date))
                    result=result.price(cost.copy(cancelled=ticket.state=="VOID"),ticket.id)
                }
                result
            }
        },Modifier.testTag("ticket-preview"),enabled=!busy && people.isNotEmpty() && f["name"].isNotBlank() &&
            (ic||pass||controls.isNotEmpty()||f["url"].startsWith("https://")),primary=true)}
    }
}

// A single document can back an order and several ticket pages. Read and hash it just once.
private suspend fun PlanUi.localPages(asset:Asset):Int {
    asset.text?.let{return if(it.isNotBlank() && !it.trimStart().startsWith("https://",true))1 else 0}
    val blob=asset.fileId?.let{vm.repository.dao.file(t.bookId,it)}?:return 0
    return try{
        val file=vm.repository.mediaFile(blob)
        if(!file.isFile || file.length()!=blob.size || BackupArchive.sha256(file)!=blob.checksum)0
        else if(asset.mime=="application/pdf"){
            ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{fd->
                PdfRenderer(fd).use{it.pageCount}
            }
        }else{
            val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
            android.graphics.BitmapFactory.decodeFile(file.path,bounds)
            if(bounds.outWidth>0 && bounds.outHeight>0)1 else 0
        }
    }catch(_:java.io.IOException){0}
    catch(_:SecurityException){0} // Password-protected PDF.
}

@Composable internal fun PlanUi.Offline(){
    val orders=p.orders.filter{it.active}.sortedBy{it.date}
    val tickets=p.tickets.sortedBy{ticketTime(it)}
    val result by produceState<Map<String,Int>?>(null,p,assets){
        value=null
        value=withContext(Dispatchers.IO){
            val required=orders.flatMap{it.assets}.toSet()+tickets.flatMap{ticket->ticket.proofs.map{it.asset}}
            assets.filter{it.id in required}.associate{it.id to localPages(it)}
        }
    }
    val checking=word("检查中","確認中")
    val online=travelText(R.string.travel_only_online)
    @Composable fun availability(count:Int,verified:Int):String=when{
        count==0->word("无原件","原本なし")
        result==null->checking
        verified==count->word("本机已核对 $count 份","端末で $count 件確認済み")
        else->word("已核对 $verified / $count · 请检查原件或页码","確認済み $verified / $count · 原本・ページを確認")
    }
    YSheet(travelText(R.string.travel_check_offline),close){
        if(orders.isEmpty() && tickets.isEmpty()){
            TripArt("EMPTY",Modifier.fillMaxWidth().height(108.dp))
            YText(word("暂无可检查的预订或票券","確認できる予約・チケットはありません"))
            YActionRow{
                YButton(word("添加票券","チケットを追加"),{show("proof")})
                YButton(word("添加预订","予約を追加"),{show("book","TRANSPORT")},primary=true)
            }
            return@YSheet
        }
        if(orders.isNotEmpty()){
            TravelSection("01",travelText(R.string.travel_orders)+" · "+orders.size)
            for(o in orders)key(o.id){
                val placeId=o.place
                val current=place(placeId)
                val fields by produceState<PlaceFields?>(null,placeId,o.revision,current){
                    value=if(placeId!=null && o.revision!=null && current?.place?.currentRevisionId!=o.revision)
                        vm.travel.places.revisions(t.bookId,placeId).first().find{it.id==o.revision}?.fields
                    else current?.fields
                }
                val address=o.address.ifBlank{fields?.address.orEmpty()}
                val linked=tickets.filter{it.order==o.id}
                val note=buildList{
                    if(o.stay!=null || placeId!=null || address.isNotBlank()){
                        add(if(address.isBlank())word("缺地址","住所なし") else address)
                        add(if(fields?.latE7!=null)word("坐标已保存 · 底图需联网","座標保存済み · 地図はオンライン")
                            else word("未保存坐标","座標なし"))
                    }
                    val verified=o.assets.count{(result?.get(it)?:0)>0}
                    add(availability(o.assets.size,verified))
                    if(linked.isNotEmpty())add(word("关联票券 ${linked.size} 张","関連チケット ${linked.size} 枚"))
                }
                YListRow(o.title,note=note.joinToString("\n"),onClick={show("order",o.id)})
            }
        }
        if(tickets.isNotEmpty())TravelSection(if(orders.isEmpty())"01" else "02",travelText(R.string.travel_wallet)+" · "+tickets.size)
        for(ticket in tickets){
            val verified=ticket.proofs.count{it.page in 1..(result?.get(it.asset)?:0)}
            val proof=availability(ticket.proofs.size,verified)
            val status=when{
                ticket.type=="DYNAMIC"->word("动态码 · ","動的コード · ")+online
                ticket.proofs.isEmpty() && ticket.url.isNotBlank()->online
                else->""
            }
            YListRow(ticket.name,note=statusName(ticketState(ticket))+" · "+proof,status=status,onClick={show("proof",ticket.id)})
        }
    }
}

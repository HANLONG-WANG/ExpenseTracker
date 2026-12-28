package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.data.travel.orderBalance
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.window.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.vector.PathParser

@Composable internal fun TravelPage(title:String,close:()->Unit,action:(@Composable ()->Unit)?=null,content:@Composable ColumnScope.()->Unit){
    val theme=LocalYohaku.current
    val journal=theme.id=="journal"
    val objects=theme.id=="objects"
    val footer=remember{SheetFooter()}
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        val window=(LocalView.current.parent as DialogWindowProvider).window
        SideEffect{
            androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).isAppearanceLightStatusBars=true
        }
        Column(Modifier.fillMaxSize().background(theme.bg).drawBehind{
            if(journal){
                val step=29.dp.toPx()
                repeat((size.height/step).toInt()){i->drawLine(theme.line.copy(alpha=.36f),Offset(0f,i*step),Offset(size.width,i*step))}
            }
        }.systemBarsPadding().imePadding().padding(horizontal=if(objects)15.dp else 20.dp)){
            Row(Modifier.fillMaxWidth().testTag("sheet-header").padding(vertical=4.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                YIconButton("back",word("返回","戻る"),close,Modifier.testTag("sheet-close"))
                YText(title,19,Modifier.weight(1f),bold=objects)
                action?.invoke()
            }
            if(!objects)Box(Modifier.fillMaxWidth().height(if(journal)1.dp else 2.dp).background(if(journal)theme.line else theme.ink))
            CompositionLocalProvider(LocalSheetFooter provides footer){
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).testTag("sheet-scroll")
                    .padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(9.dp),content=content)
            }
            footer.content?.invoke()
        }
    }
}

@Composable internal fun TravelDraft(title:String,changed:Boolean,busy:Boolean,close:()->Unit,content:@Composable ColumnScope.()->Unit){
    GuardUnsavedChanges(changed)
    var leaving by rememberSaveable{mutableStateOf(false)}
    TravelPage(title,{if(!busy){if(changed)leaving=true else close()}},content=content)
    if(leaving)YSheet(word("放弃未保存的修改？","未保存の変更を破棄しますか？"),{leaving=false},danger=true){
        YActionRow{
            YButton(word("继续填写","入力を続ける"),{leaving=false})
            YButton(word("放弃修改","変更を破棄"),close,Modifier.testTag("activity-discard"),primary=true,danger=true)
        }
    }
}

@Composable internal fun TravelSection(index:String,title:String){
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    Row(Modifier.fillMaxWidth().padding(top=8.dp,bottom=3.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)){
        if(t.id=="magazine"){
            if(index.isNotBlank()){
                YText(index,16,color=t.accent,number=true,fontStyle=androidx.compose.ui.text.font.FontStyle.Italic)
                Box(Modifier.size(1.dp,17.dp).background(t.line))
            }
        }else Box(Modifier.rotate(if(journal)8f else -12f).size(if(journal)5.dp else 10.dp,17.dp)
            .background(t.warm,RoundedCornerShape(if(journal)0.dp else 3.dp)))
        YText((if(t.id!="magazine" && "/" in index)index+"  " else "")+title,17,Modifier.then(if(journal)Modifier.background(Color(0x41e8b24c)) else Modifier),bold=t.id=="objects")
        Box(Modifier.weight(1f).height(1.dp).background(t.line))
    }
}
@Composable internal fun TravelGroup(content:@Composable ColumnScope.()->Unit){
    val t=LocalYohaku.current
    when(t.id){
        "magazine"->Column(Modifier.fillMaxWidth().padding(bottom=7.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
        "journal"->Column(Modifier.fillMaxWidth().padding(vertical=3.dp).shadow(2.dp).background(Color(0xfffffaea))
            .border(1.dp,t.line).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
        else->Column(Modifier.fillMaxWidth().shadow(3.dp,RoundedCornerShape(19.dp)).background(t.surface)
            .padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp),content=content)
    }
}

@Composable internal fun FactRow(label:String,value:String){
    if(value.isBlank())return
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
        YText(label,13,Modifier.weight(.38f),color=LocalYohaku.current.muted)
        YText(value,14,Modifier.weight(.62f),textAlign=TextAlign.End)
    }
}
@Composable internal fun Flag(text:String,marked:Boolean=true){
    val t=LocalYohaku.current
    val shape=RoundedCornerShape(when(t.id){"journal"->3.dp;"objects"->12.dp;else->0.dp})
    YText(text,12,Modifier.then(if(marked)Modifier.background(t.soft,shape) else Modifier.border(1.dp,t.line,shape))
        .padding(horizontal=7.dp,vertical=2.dp),color=if(marked)t.accent else t.muted,lineHeightMultiplier=1.35f)
}

internal fun Order.art()=if(segments.firstOrNull()?.mode==Vehicle.FLIGHT)"FLIGHT" else type
internal fun Segment.serviceLabel()=details["train"]?:details["flight"]?:details["service"]?:details["line"]

@Composable internal fun TravelGlyph(kind:String,modifier:Modifier=Modifier){
    val t=LocalYohaku.current
    val path=when(kind){
        "FLIGHT"->"M3 12l7 2 -1 6 2 1 3 -6 6 2 1 -2 -6 -4 4 -7 -2 -1 -6 6 -7 -1 -1 1 5 3 -2 1"
        "WALK"->"M13 6a2 2 0 1 1 .1 0 M5 13l3 -4 4 -1 3 4 4 1 M12 8l-2 6 5 3 1 5 M10 14l-1 4 -4 4"
        "STAY","ANCHOR","STAY_IN","STAY_OUT"->"M3 5v15 M21 20v-8q0 -3 -3 -3h-7v6 M3 15h18 M7 8a2 2 0 1 0 .1 0"
        "TICKET","ENTRY","PASS"->"M3 5h18v5a2 2 0 0 0 0 4v5H3v-5a2 2 0 0 0 0 -4Z M15 5v3 M15 11v2 M15 16v3"
        else->null
    }
    if(path!=null){
        val icon=remember(path){PathParser().parsePathString(path).toPath()}
        Canvas(modifier){with(drawContext.canvas){
            save();scale(size.width/24f,size.height/24f)
            drawPath(icon,t.ink,style=Stroke(1.6f,cap=StrokeCap.Round,join=StrokeJoin.Round))
            restore()
        }}
    }else YIcon(when(kind){"MEAL"->"food";"INSURANCE"->"shield";"IC"->"wallet";"OTHER"->"tag";else->"train"},modifier)
}
@Composable internal fun ArtTile(kind:String){
    val t=LocalYohaku.current
    val graphic=kind in setOf("FLIGHT","TRANSPORT","STAY")
    when(t.id){
        "magazine"->if(graphic)TripArt(kind,Modifier.size(76.dp,88.dp))
            else Box(Modifier.size(55.dp).background(t.soft),contentAlignment=Alignment.Center){TravelGlyph(kind,Modifier.size(28.dp))}
        "journal"->Box(Modifier.rotate(3f).shadow(2.dp).background(Color.White).padding(4.dp)){
            if(graphic)TripArt(kind,Modifier.size(60.dp))
            else Box(Modifier.size(50.dp).background(t.soft),contentAlignment=Alignment.Center){TravelGlyph(kind,Modifier.size(27.dp))}
            Box(Modifier.align(Alignment.TopEnd).offset(y=(-7).dp).rotate(6f).size(31.dp,9.dp).background(Color(0xb8d8bc89)))
        }
        else->{
            val color=when(kind){"FLIGHT"->Color(0xffd2e3f0);"STAY","MEAL"->Color(0xffffc394);else->Color(0xffbdd9c3)}
            Box(Modifier.rotate(-5f).shadow(2.dp,RoundedCornerShape(13.dp)).background(color).size(44.dp),contentAlignment=Alignment.Center){
                TravelGlyph(kind,Modifier.size(22.dp))
            }
        }
    }
}

@Composable internal fun OrderRow(o:Order,amount:String?,status:String,onClick:()->Unit){
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    val mod=Modifier.fillMaxWidth().testTag("order-"+o.id).clickable(role=Role.Button,onClick=onClick)
    val leg=o.segments.firstOrNull()
    val period=when{
        leg!=null->leg.depart.time+" – "+o.segments.last().arrive.time
        o.stay!=null->o.stay.nights.size.toString()+word(" 晚"," 泊")
        else->o.start?.time.orEmpty()
    }
    TravelGroup{
        Row(mod,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            if(!journal)ArtTile(o.art())
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                YText(listOf(if(leg==null)bookingType(o.type) else vehicleName(leg.mode.name),period,
                    o.count.toString()+word(" 人"," 人")).filter{it.isNotBlank()}.joinToString(" · "),12,color=t.muted)
                YText(o.title,17,bold=true,lineHeightMultiplier=1.4f)
                if(leg!=null && leg.from !in o.title)YText(leg.from+" → "+o.segments.last().to,14)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Flag(statusName(o.state));Flag(status,false)
                }
                if(amount!=null)YText(amount,14,number=true)
            }
            if(journal)ArtTile(o.art()) else YIcon("arrow",Modifier.size(15.dp))
        }
    }
}

@Composable internal fun PlanUi.TicketCard(o:Order,leg:Segment,compact:Boolean=false){
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    val objects=t.id=="objects"
    val narrow=LocalConfiguration.current.screenWidthDp<=340 || LocalDensity.current.fontScale>1.2f
    if(compact){
        val shape=RoundedCornerShape(if(objects)16.dp else 1.dp)
        val card=when{
            objects->Modifier.shadow(3.dp,shape).background(Color(0xffe5eddc))
            journal->Modifier.shadow(2.dp).background(Color(0xfffffaea)).padding(4.dp).drawBehind{
                drawRect(t.line,style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(6f,4f))))
            }
            else->Modifier.background(t.soft).drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),2.dp.toPx())}
        }
        Row(Modifier.fillMaxWidth().padding(vertical=5.dp).then(card).height(IntrinsicSize.Min),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f).padding(9.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    TravelGlyph(o.art(),Modifier.size(16.dp))
                    YText(leg.serviceLabel()?:o.title,13,color=t.accent)
                }
                YText(leg.from+" → "+leg.to,16,bold=true)
                val cost=p.costs.find{it.target==leg.id || it.target==o.id}
                YText(listOfNotNull(statusName(leg.state?:o.state),cost?.amount?.display()).joinToString(" · "),12,color=t.warm)
                YText(leg.depart.time+" – "+leg.arrive.time+" · "+leg.depart.instant.untilMinutes(leg.arrive.instant)+word(" 分"," 分"),12,number=true)
            }
            val ticket=p.tickets.firstOrNull{it.order==o.id && (it.segments.isEmpty() || leg.id in it.segments) && ticketState(it)=="VALID"}
            if(ticket!=null)Box(Modifier.fillMaxHeight().width(42.dp).background(if(objects)Color(0xff426755) else Color.Transparent)
                .drawBehind{drawLine(t.line,Offset.Zero,Offset(0f,size.height),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(7f,4f)))},
                contentAlignment=Alignment.Center){
                YIconButton("card",travelText(R.string.travel_show),{show("ticket",ticket.id)},Modifier.testTag("show-"+ticket.id),if(objects)Color.White else t.accent)
            }
        }
        return
    }
    val shape=RoundedCornerShape(if(objects)20.dp else 1.dp)
    val paper=if(journal)Color(0xfffffae9) else if(objects)Color(0xfffffbef) else t.surface
    val header=if(objects)Brush.verticalGradient(listOf(Color(0xff994c28),Color(0xffc07848))) else
        Brush.verticalGradient(listOf(paper,paper))
    Column(Modifier.fillMaxWidth().padding(vertical=4.dp).shadow(if(journal || objects)4.dp else 0.dp,shape).background(header)
        .then(if(!objects)Modifier.border(1.dp,t.line,shape) else Modifier.padding(10.dp))){
        Row(Modifier.fillMaxWidth().background(if(journal || objects)Color.Transparent else t.primaryFill)
            .padding(13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
            if(journal || objects)TripArt(o.art(),Modifier.rotate(-6f).size(if(narrow)44.dp else 65.dp,48.dp))
            else YIcon(if(leg.mode==Vehicle.FLIGHT)"open" else "train",Modifier.size(19.dp),if(journal)t.ink else Color.White)
            YText(leg.serviceLabel()?:o.title,16,Modifier.weight(1f),bold=true,color=if(journal)t.ink else Color.White)
            if(journal && !narrow)Box(Modifier.rotate(15f).size(48.dp).border(2.dp,t.warm,CircleShape),contentAlignment=Alignment.Center){
                YText(leg.depart.date.takeLast(5).replace('-','/'),12,color=t.warm,number=true)
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(if(objects)13.dp else 0.dp)).background(paper)){
            Row(Modifier.fillMaxWidth().padding(horizontal=if(narrow)8.dp else 14.dp,vertical=16.dp),verticalAlignment=Alignment.CenterVertically){
                @Composable fun End(stamp:Stamp,name:String,end:Boolean){
                    Column(Modifier.weight(1f),horizontalAlignment=if(end)Alignment.End else Alignment.Start){
                        YText(stamp.date.takeLast(5).replace('-','/'),12,number=true,color=t.muted)
                        YText(stamp.time,if(narrow)21 else if(objects)30 else 32,number=true,color=if(journal)t.warm else t.ink,lineHeightMultiplier=1.25f)
                        YText(name,16,bold=true)
                    }
                }
                End(leg.depart,leg.from,false)
                Column(Modifier.width(if(narrow)58.dp else 73.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    TravelGlyph(o.art(),Modifier.size(19.dp))
                    Box(Modifier.padding(vertical=5.dp).height(1.dp).fillMaxWidth().background(t.accent))
                    YText(leg.depart.instant.untilMinutes(leg.arrive.instant).toString()+word(" 分"," 分"),12,color=t.muted)
                }
                End(leg.arrive,leg.to,true)
            }
            Canvas(Modifier.fillMaxWidth().height(12.dp)){
                drawLine(t.line,Offset(0f,center.y),Offset(size.width,center.y),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(6f,5f)))
                for(x in listOf(0f,size.width))drawCircle(if(objects)Color(0xffb76539) else t.bg,6.dp.toPx(),Offset(x,center.y))
            }
            val items=buildList{
                for(k in listOf("platform","coach","terminal","gate","class","cabin"))leg.details[k]?.let{add((if(k=="class")word("席别","席種") else fieldName(k)) to it)}
                leg.seats.forEach{(m,v)->add((if(leg.seats.size==1)word("座位","座席")else member(m)) to v)}
            }
            items.chunked(if(narrow)2 else if(items.size==5)3 else 4).forEach{chunk->
                Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    chunk.forEach{(label,value)->Column(Modifier.weight(1f)){
                        YText(label,12,color=t.muted);YText(value,15,bold=true)
                    }}
                }
            }
            if(o.reference.isNotBlank() && !objects)YText(o.reference,13,Modifier.align(Alignment.End).padding(8.dp),color=t.muted,number=true)
        }
    }
}

/** The wallet and the booking screen present the same local voucher details. */
@Composable internal fun PlanUi.ReservationCard(o:Order,c:Cost?,inWallet:Boolean=false){
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    val objects=t.id=="objects"
    val narrow=LocalConfiguration.current.screenWidthDp<350 || LocalDensity.current.fontScale>1.2f
    val paper=if(journal)Color(0xfffffaea) else t.surface
    val shape=RoundedCornerShape(if(objects)20.dp else 0.dp)
    val stay=o.stay
    val frame=Modifier.fillMaxWidth().padding(vertical=5.dp).shadow(if(objects)5.dp else if(journal)3.dp else 0.dp,shape)
        .background(paper).border(1.dp,t.line,shape)
    val headColor=if(objects && stay!=null)Color.White else t.ink
    @Composable fun heading(modifier:Modifier){
        Column(modifier){
            YText(o.provider.takeIf{stay!=null && it.isNotBlank()}?:bookingType(o.type),12,
                color=if(objects && stay!=null)Color(0xffffe4bd) else t.muted)
            YText(o.title,if(narrow)17 else if(journal)19 else 21,bold=true,color=headColor,lineHeightMultiplier=1.35f)
            if(stay==null){
                val start=o.start
                YText(listOfNotNull(start?.date?.takeLast(5)?.replace('-','/'),start?.time,
                    o.count.toString()+word(" 人"," 人")).joinToString(" · "),14,Modifier.padding(top=7.dp))
            }
        }
    }
    if(stay==null){
        Row(frame.padding(if(journal)16.dp else 12.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(13.dp)){
            val art=Modifier.fillMaxWidth(.32f).height(if(narrow)85.dp else 105.dp)
                .then(if(journal)Modifier.rotate(-4f).shadow(2.dp).background(Color.White).padding(4.dp)
                    else Modifier.clip(RoundedCornerShape(if(objects)15.dp else 0.dp)))
            if(o.type=="MEAL")Box(art.background(if(objects)Color(0xffffce99)else t.soft),contentAlignment=Alignment.Center){
                YIcon("food",Modifier.size(36.dp),t.accent)
            }else TripArt(if(o.type=="PASS")"STAMP" else "CANAL",art)
            heading(Modifier.weight(1f))
        }
    }else{
        @Composable fun room(){
            Row(Modifier.fillMaxWidth().background(if(objects)Color.Transparent else t.soft).padding(11.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                YIcon("people",Modifier.size(18.dp))
                YText(listOf(o.count.toString()+word(" 人"," 人"),stay.room,stay.breakfast).filter(String::isNotBlank).joinToString(" · "),14)
            }
        }
        @Composable fun dates(){
            Row(Modifier.fillMaxWidth().padding(horizontal=if(narrow)8.dp else 14.dp,vertical=13.dp),
                horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                @Composable fun endpoint(label:String,stamp:Stamp,right:Boolean){
                    Column(Modifier.weight(1f),horizontalAlignment=if(right)Alignment.End else Alignment.Start){
                        YText(label,12,color=t.muted)
                        YText(stamp.date.takeLast(5).replace('-','/'),if(narrow)20 else 29,
                            color=if(journal)t.warm else t.ink,number=true,lineHeightMultiplier=1.3f)
                        YText(stamp.time,15,number=true,bold=true)
                    }
                }
                endpoint(word("入住","チェックイン"),stay.checkIn,false)
                Column(horizontalAlignment=Alignment.CenterHorizontally){
                    TravelGlyph("STAY",Modifier.size(21.dp))
                    YText(stay.nights.size.toString()+word(" 晚"," 泊"),13,color=t.muted)
                }
                endpoint(word("退房","チェックアウト"),stay.checkOut,true)
            }
        }
        when(t.id){
            "journal"->Column(frame){
                Row(Modifier.fillMaxWidth().padding(13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    TripArt("STAY",Modifier.fillMaxWidth(.35f).height(78.dp).rotate(-4f).shadow(2.dp).background(Color.White).padding(4.dp))
                    heading(Modifier.weight(1f).rotate(-2f))
                }
                dates();room()
            }
            "objects"->Column(frame.background(Brush.verticalGradient(listOf(Color(0xff955430),Color(0xffc16d3c)))).padding(10.dp)){
                Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    TripArt("STAY",Modifier.fillMaxWidth(.36f).height(84.dp))
                    heading(Modifier.weight(1f))
                }
                Column(Modifier.fillMaxWidth().background(paper,RoundedCornerShape(13.dp))){
                    room();dates()
                }
            }
            else->Column(frame){
                TripArt("STAY",Modifier.fillMaxWidth().height(110.dp))
                heading(Modifier.padding(horizontal=14.dp,vertical=10.dp))
                dates();room()
            }
        }
    }
    if(c!=null){
        ReservationAmounts(o,c,if(inWallet)"" else "01")
        if(inWallet)RefundStatus(c)
    }
}

@Composable internal fun PlanUi.ReservationAmounts(o:Order,c:Cost,index:String){
    val amount=c.amount?:return
    val narrow=LocalConfiguration.current.screenWidthDp<350 || LocalDensity.current.fontScale>1.2f
    val t=LocalYohaku.current
    val stay=o.stay
    val balance=s.orderBalance(this.t.activityId,c,state.accounts,o.cancelFee?.minor?:0L)
    val rows=c.quote.portions.map{state.accounts.coverage(it,c.cancelled)}
    val paid=rows.sumOf{it.paid}-balance.refunded
    val due=rows.sumOf{it.remaining?:0}
    TravelSection(index,word("付款记录","支払記録"))
    TravelGroup{
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
            @Composable fun amountCell(name:String,value:Long,align:TextAlign,color:Color){
                Column(Modifier.weight(1f)){
                    YText(name,12,Modifier.fillMaxWidth(),color=t.muted,textAlign=align)
                    val formatted=amount.copy(minor=value).display()
                    YText(if(amount.currency=="JPY")formatted.replace("JPY ","¥") else formatted,if(narrow)13 else 16,
                        Modifier.fillMaxWidth(),color=color,textAlign=align,number=true,bold=true)
                }
            }
            amountCell(word("总价","合計"),amount.minor,TextAlign.Start,t.ink)
            amountCell(word("实付净额","支払純額"),paid,TextAlign.Center,t.ink)
            val remaining=when{
                !o.confirmed->word("预计剩余","残額見込")
                stay!=null->word("到店应付","現地払い")
                else->word("待付","支払予定")
            }
            amountCell(remaining,due,TextAlign.End,t.warm)
        }
        val claim=rows.sumOf{it.unbooked}
        if(claim>0)FactRow(if(balance.uncertain)word("待核","要照合")else word("已付未入账","未記帳"),amount.copy(minor=claim).display())
    }
}

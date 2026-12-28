package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.relocation.*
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

internal class Fields(initial:Map<String,String> = emptyMap()){
    val values=mutableStateMapOf<String,String>().apply{putAll(initial)}
    @Composable fun changed():Boolean {
        val start=rememberSaveable{Json.encodeToString(values.toMap())}
        return Json.decodeFromString<Map<String,String>>(start)!=values.toMap()
    }
    operator fun get(key:String)=values[key].orEmpty()
    fun v(key:String,default:String)=values[key]?:default
    operator fun set(key:String,x:String){values[key]=x}
    fun yes(key:String)=this[key]=="1"
    fun int(key:String)=this[key].takeIf{it.isNotBlank()}?.toInt()
    private var invalid by mutableStateOf("")
    @Composable fun revealOnError(key:String,expand:()->Unit){
        if(invalid==key)LaunchedEffect(attempt){expand()}
    }
    fun checkDue()=checkFields(emptyList(),listOf("due"))
    private var attempt by mutableIntStateOf(0)
    fun checkFields(required:List<String>,clocks:List<String>):Boolean {
        invalid=(required+clocks).firstOrNull{key->
            key in required && this[key].isBlank() || key in clocks && this[key].isNotBlank() &&
                runCatching{LocalTime.parse(this[key])}.isFailure
        }.orEmpty()
        attempt++
        return invalid.isEmpty()
    }
    @Composable fun field(key:String,label:String,numeric:Boolean=false,hint:String?=null){
        val focus=remember{BringIntoViewRequester()}
        val ime=WindowInsets.ime.getBottom(LocalDensity.current)
        val manager=LocalFocusManager.current
        Column(Modifier.bringIntoViewRequester(focus).padding(top=5.dp,bottom=if(invalid==key)16.dp else 0.dp)){
            YField(label,this@Fields[key],{this@Fields[key]=it;if(invalid==key)invalid=""},numeric=numeric,placeholder=hint,inputTag="plan-field-"+key)
            val bad=invalid==key
            if(bad && this@Fields[key].isBlank())ActivityFieldError(word("请填写","入力してください")+" · "+label)
            else if(hint=="HH:mm" && (bad || this@Fields[key].length>=5) && runCatching{LocalTime.parse(this@Fields[key])}.isFailure)
                ActivityFieldError(word("请输入 24 小时时刻，如 09:30","24時間表記で入力（例 09:30）"))
            if(bad)LaunchedEffect(attempt,ime){
                manager.clearFocus()
                withFrameNanos{}
                focus.bringIntoView()
            }
        }
    }
    @Composable fun toggle(key:String,label:String){YToggle(label,yes(key),{this[key]=if(it)"1" else "0"})}
    @Composable fun choice(key:String,label:String,options:List<Pair<String,String>>){
        TravelChoice(label,this[key],options){this[key]=it}
    }
    @Composable fun dateTime(key:String,label:String,date:String,zone:String,optional:Boolean=false){
        val day=v(key+"D",date)
        val z=v(key+"Z",zone)
        var calendar by rememberSaveable{mutableStateOf(false)}
        var zoneOpen by rememberSaveable{mutableStateOf(false)}
        val active=!optional || this[key].isNotBlank()
        if(active && LocalConfiguration.current.screenWidthDp>340 && LocalDensity.current.fontScale<1.25f){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Column(Modifier.weight(.56f)){
                    YSelectTrigger(word("当地日期","現地の日付"),calendar,{calendar=!calendar}){YText(day.replace('-','/'),14,number=true)}
                }
                Column(Modifier.weight(.44f)){field(key,label,false,"HH:mm")}
            }
        }else{
            field(key,label,false,"HH:mm")
            if(active)YSelectTrigger(word("当地日期","現地の日付"),calendar,{calendar=!calendar}){YText(day,14,number=true)}
        }
        if(active){
            if(calendar)FieldCalendar(YDateField(key+"D",word("当地日期","現地の日付"),day,true),
                {_,value->this[key+"D"]=value},{calendar=false})
            if(zoneOpen)ZonePicker(z){this[key+"Z"]=it;zoneOpen=false}
            else YLink(z,{zoneOpen=true},arrow=true)
            val offsets=runCatching{Stamp(day,this[key],z).offsets}.getOrNull()
            if(offsets?.size==2)choice(key+"O",word("时差","時差"),offsets.map{it.totalSeconds.toString() to it.toString()})
            if(offsets?.isEmpty()==true)ActivityFieldError(word("该时刻不存在","存在しない時刻です"))
        }
    }
    fun stamp(key:String,date:String,zone:String):Stamp?=this[key].ifBlank{null}?.let{
        Stamp(v(key+"D",date),it,v(key+"Z",zone),int(key+"O")).confirmed()
    }
    fun put(key:String,time:Stamp?){
        if(time!=null){this[key]=time.time;this[key+"D"]=time.date;this[key+"Z"]=time.zone
            if(time.offset!=null && time.offsets.size>1)this[key+"O"]=time.offset.toString()}
    }
}
@Composable internal fun fields(vararg keys:Any?,init:Fields.()->Unit={}):Fields=rememberSaveable(*keys,
    saver=Saver<Fields,String>(save={Json.encodeToString(it.values.toMap())},restore={Fields(Json.decodeFromString(it))})){Fields().apply(init)}

@Composable internal fun PlanUi.PlacePicker(f:Fields,key:String,label:String,anchors:Boolean=false){
    var query by rememberSaveable{mutableStateOf("")}
    var open by rememberSaveable{mutableStateOf(false)}
    val automatic=if(anchors)word("按住宿","宿泊先に合わせる") else word("暂不关联","関連付けなし")
    YSelectTrigger(label,open,{open=!open}){
        YText(place(f[key])?.fields?.name?:if(f[key]=="-")word("取消一次","今回のみ解除")else automatic)
    }
    if(open){
        YField(word("搜索个人库","保存済みの場所を検索"),query,{query=it})
        YRadioRow(automatic,f[key].isBlank(),{f[key]="";open=false})
        if(anchors)YRadioRow(word("取消一次","今回のみ解除"),f[key]=="-",{f[key]="-";open=false})
        scopedPlaces(query,f[key]).forEach{item->
            YRadioRow(item.fields.name,item.place.id==f[key],{f[key]=item.place.id;open=false},note=item.fields.address)
        }
    }
}

@Composable internal fun PlanUi.People(f:Fields,key:String="people"){
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        members.filter{it.active || it.id in f.ids(key)}.forEach{m->YToggleChip(member(m.id),m.id in f.ids(key),{f.flip(key,m.id)})}
    }
}
internal fun Fields.ids(key:String)=this[key].split(",").filter{it.isNotEmpty()}
internal fun Fields.flip(key:String,id:String){val ids=ids(key);this[key]=(if(id in ids)ids-id else ids+id).joinToString(",")}
internal fun String?.opt()=this?.ifBlank{null}
internal fun TravelPrice?.input()=this?.decimal?.toPlainString().orEmpty()
internal fun Fields.money(key:String,code:String)=this[key].opt()?.let{QuoteCurrency.valueOf(code).parse(it)}

@Composable internal fun PlanUi.priceFields(c:Cost?,count:Int=available.size):Fields=fields {
    val q=c?.quote
    this["currency"]=q?.unit?.currency?:p.base
    this["amount"]=q?.unit.input()
    this["count"]=(q?.count?:count).toString()
    this["basis"]=if(q?.perPerson==true)"PERSON" else "TOTAL"
    this["rate"]=q?.rate?.rate.orEmpty()
    this["rateDate"]=q?.rate?.date?:date
    this["category"]=c?.category.orEmpty()
    this["payer"]=when(q?.mode){"SINGLE"->q.portions.first().payer.orEmpty();else->q?.mode?:"UNKNOWN"}
    this["people"]=q?.portions?.flatMap{it.shares.keys}?.distinct()?.joinToString(",")?.ifEmpty{null}?:available.joinToString(","){it.id}
    if(q!=null && q.unit!=null){
        this["deposit"]=q.portions.filter{it.kind=="DEPOSIT"}.sumOf{it.minor?:0}.takeIf{it>0}?.let{q.unit.copy(minor=it).input()}.orEmpty()
        this["declared"]=q.declared.takeIf{it>0}?.let{q.unit.copy(minor=it).input()}.orEmpty()
        this["paidDate"]=q.portions.firstNotNullOfOrNull{it.paidDate}.orEmpty()
        put("due",q.portions.firstNotNullOfOrNull{it.due})
        val beneficiaries=q.portions.flatMap{it.shares.entries}.groupBy{it.key}.mapValues{it.value.sumOf{share->share.value}}
        if(beneficiaries.isNotEmpty() && beneficiaries!=distribute(q.total!!.minor,beneficiaries.keys.toList())){
            this["assigned"]="1"
            beneficiaries.forEach{(id,n)->this["share$id"]=q.unit.copy(minor=n).input()}
        }
        if(q.mode=="CUSTOM")q.portions.groupBy{it.payer}.forEach{(id,parts)->this["pay$id"]=q.unit.copy(minor=parts.sumOf{it.minor!!}).input()}
    }
}
private fun PlanUi.payers(f:Fields)=members.filter{it.active || it.id==f["payer"] || "pay"+it.id in f.values}
@Composable internal fun PlanUi.PriceEditor(f:Fields,contract:Boolean=false){
    var open by rememberSaveable{mutableStateOf(false)}
    f.choice("currency",word("原币","通貨"),QuoteCurrency.entries.map{it.name to it.name})
    f.field("amount",word("预计金额","見積額")+" · "+f["currency"],true,word("待查","未確認"))
    YTabs(listOf("TOTAL" to word("总额","合計"),"PERSON" to travelText(R.string.travel_per_person)),f["basis"],"quote"){f["basis"]=it}
    if(f["basis"]=="PERSON")f.field("count",word("人数","人数"),true)
    if(f["currency"]!=p.base){
        f.field("rate","1 "+f["currency"]+" → "+p.base,true,word("缺汇率","レート未確認"))
        if(f["rate"].isNotBlank())f.field("rateDate",word("汇率日期","レートの日付"))
    }
    if(contract){
        f.field("deposit",travelText(R.string.travel_deposit),true)
        f.field("declared",travelText(R.string.travel_claim),true)
        if(f["declared"].isNotBlank())f.field("paidDate",word("付款日","支払日"),hint="YYYY-MM-DD")
    }
    f.revealOnError("due"){open=true}
    YDisclosure(word("付款人、分摊与分类","支払者・分担・カテゴリ"),open,{open=!open},toggleTag="quote-details"){
        f.choice("category",word("分类","カテゴリ"),listOf("" to word("未分类","未分類"))+
            s.categories.filter{it.kind=="EXPENSE" && it.active}.map{it.id to it.name})
        f.choice("payer",travelText(R.string.travel_expected_payer),listOf("UNKNOWN" to word("未定","未定"),
            "EACH" to travelText(R.string.travel_split_equal),"CUSTOM" to word("分别指定","個別指定"))+payers(f).map{it.id to member(it.id)})
        if(f["payer"]=="CUSTOM")payers(f).forEach{f.field("pay"+it.id,member(it.id),true)}
        YText(word("受益人","分担する人"))
        People(f)
        f.toggle("assigned",word("指定分摊金额","分担額を指定"))
        if(f.yes("assigned"))f.ids("people").forEach{f.field("share"+it,member(it),true)}
        f.dateTime("due",travelText(R.string.travel_balance),date,day.zone,true)
    }
}
internal fun PlanUi.price(f:Fields,target:String,title:String,committed:Boolean=false,dates:List<String> = emptyList(),
        related:List<String> = emptyList()):Cost {
    val currency=f["currency"]
    val rate=f["rate"].opt()?.takeIf{currency!=p.base}?.let{RateQuote(p.base,it,LocalDate.parse(f["rateDate"]).toString())}
    val people=f.ids("people")
    require(people.isNotEmpty()){"请选择受益人 / 分担する人を選択してください"}
    val mode=f["payer"].takeIf{it in setOf("UNKNOWN","EACH","CUSTOM")}?:"SINGLE"
    val custom=payers(f).mapNotNull{m->f.money("pay"+m.id,currency)?.let{m.id to it.minor}}.toMap()
    val shares=if(f.yes("assigned"))people.associateWith{f.money("share"+it,currency)?.minor?:0} else emptyMap()
    val quote=Quote(f.money("amount",currency),f.int("count")?:1,f["basis"]=="PERSON",rate,mode)
        .allocate(people,f["payer"].takeIf{mode=="SINGLE"},f.money("deposit",currency)?.minor?:0,
            f.money("declared",currency)?.minor?:0,f.stamp("due",date,day.zone),custom,shares,
            f["paidDate"].opt()?.let{LocalDate.parse(it).toString()})
    val category=s.categories.find{it.id==f["category"]}
    val prior=p.costs.find{it.target==target}
    val original=prior?.quote
    val same=original!=null && original.copy(id=quote.id,createdAt=quote.createdAt,
        portions=original.portions.mapIndexed{i,part->part.copy(id=quote.portions.getOrNull(i)?.id?:part.id)})==quote
    return Cost(target,title,if(same)original!! else quote,category?.id,category?.name.orEmpty(),committed,related,dates)
}
@Composable internal fun PlanUi.CostSummaryRow(){
    val total=p.total()
    YListRow(word("旅行费用计划","旅の費用計画"),Modifier.testTag("plan-costs"),value=TravelPrice(total.total,p.base).display(),
        note=word("全团估价 · 与流水分列","全員の見積もり・明細とは別集計"),onClick={show("costs")})
}
@Composable internal fun PlanUi.Costs(){
    val ui=this
    YSheet(travelText(R.string.travel_trip_costs),close){
        val summary=p.total()
        listOf(word("预计","見積もり") to summary.estimate,travelText(R.string.travel_due) to summary.due,
            word("未核已付声明","未照合の支払申告") to summary.declared).forEach{(label,value)->
            YListRow(label,value=TravelPrice(value,p.base).display(),arrow=false)
        }
        if(summary.missingRate>0)YText(word("缺汇率","レート未確認")+" · "+summary.missingRate)
        if(summary.missingPrice>0)YText(word("未知价格","価格未確認")+" · "+summary.missingPrice)
        p.effective().forEach{c->
            val n=p.nodes.find{it.id==c.target}
            val o=p.orders.find{it.id==c.target.substringAfter(":") || it.id in c.related || it.segments.any{s->s.id==c.target}}
            val m=p.moves.find{it.id==c.target}
            YListRow(c.title,value=c.amount?.display()?:word("待查","未確認"),note=c.categoryName,onClick={
                when{n!=null->{select(n.date);show("node",n.id)};o!=null->show("order",o.id)
                    m!=null->{select(m.date!!);show("leg",m.to)};else->show("tickets")}
            })
        }
        YLink(word("查看原活动流水","シーンの明細"),{ui.clear();tab("fees")})
    }
}

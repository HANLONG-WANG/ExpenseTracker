package com.yohaku.expensetracker.ui.features.travel

import com.yohaku.expensetracker.R
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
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


internal fun PlanUi.cash(value:Long?)=value?.let{Money(Currency.valueOf(p.base),it).display()}?:"—"
internal fun PlanUi.totals(mode:String=t.budgetBasis,plan:Itinerary=p,day:String?=null)=s.travelTotals(t,plan,state.accounts,members,mode,day)
internal val PlanUi.projects get()=(p.effective()+p.costs.filter{c->state.accounts.links.any{it.costId==c.id}}).distinctBy{it.id}
internal fun Itinerary.projectContext(c:Cost,useDate:String?=null):String {
    val leg=moves.find{it.id==c.target}
    val date=useDate?:datesFor(c).firstOrNull()?:leg?.let{move->nodes.find{it.id==move.from}?.date}
    val route=leg?.let{move->
        listOfNotNull(nodes.find{it.id==move.from}?.title,nodes.find{it.id==move.to}?.title).joinToString(" → ")
    }?:nodes.find{it.id==c.target}?.title?:orders.find{it.id==c.target}?.title
    return listOfNotNull(date,route?.takeIf{it.isNotBlank()&&it!=c.title}).joinToString(" · ")
}
internal fun Itinerary.projectLabel(c:Cost)=listOf(c.title,projectContext(c)).filter{it.isNotBlank()}.joinToString(" · ")

internal fun PlanUi.categorySpent(id:String):Long {
    val ids=s.categories.filter{it.id==id||it.parentId==id}.map{it.id}
    return totals(basis.value?:t.budgetBasis).points.filter{it.kind=="ACTUAL"&&it.category in ids}.sumOf{it.base}
}
@Composable private fun BasisTabs(value:String,select:(String)->Unit){
    YTabs(listOf("MINE" to word("我承担","自分負担"),"PAID" to word("我实付","自分支払"),"GROUP" to word("全团","全員")),value,"travel-basis",select)
}
@Composable internal fun PlanUi.MoneyBoard(){
    val theme=LocalYohaku.current
    val mode=basis.value?:t.budgetBasis
    val amount=totals(mode)
    var open by rememberSaveable{mutableStateOf(false)}
    val budget=amount.budget
    val scope=if(amount.complete)"" else word(" · 已知部分"," · 確認分")
    val headline=(if(budget==null)word("已花","支出")else word("旅行还能花","旅の残り予算"))+scope
    val figure=cash(if(budget==null)amount.spent else amount.free)
    val cap=(budget?:amount.total).coerceAtLeast(1)
    val ratio=(amount.spent.toFloat()/cap).coerceIn(0f,1f)
    val narrow=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp<355||
        androidx.compose.ui.platform.LocalDensity.current.fontScale>1.15f
    BasisTabs(mode){basis.value=it}
    val detailAction=if(open)word("收起费用明细","費用の内訳を閉じる")else word("展开费用明细","費用の内訳を開く")
    val trigger=Modifier.fillMaxWidth().testTag("trip-paid").clickable(
        role=androidx.compose.ui.semantics.Role.Button,onClickLabel=detailAction
    ){open=!open}
    @Composable fun bar(round:Int){
        val sections=listOf(amount.spent to theme.accent,amount.declared to theme.warm.copy(alpha=.56f),
            amount.due to theme.warm,amount.estimate to androidx.compose.ui.graphics.Color(0xff9da98b))
        Canvas(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(round.dp)).background(theme.line)){
            var x=0f
            val all=maxOf(cap,amount.total)
            for((n,color) in sections){
                val w=size.width*n.coerceAtLeast(0)/all
                drawRect(color,androidx.compose.ui.geometry.Offset(x,0f),androidx.compose.ui.geometry.Size(w,size.height))
                x+=w
            }
        }
    }
    @Composable fun figures(){
        val items=listOf(word("已花","支出済み") to cash(amount.spent),word("确定待付","支払予定") to cash(amount.due),
            word("其他预计","見積もり") to cash(amount.estimate))
        if(narrow||items.any{it.second.length>9})items.forEach{FactRow(it.first,it.second)}
        else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            items.forEach{(key,money)->Column{
                YText(key,12,color=theme.muted)
                YText(money,16,number=true,bold=true)
            }}
        }
    }
    @Composable fun lead(){
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                YText(headline,14,color=if(theme.id=="journal")theme.warm else theme.ink)
                YText(figure,when{figure.length>11->20;narrow->24;else->32},number=true,bold=theme.id!="magazine",lineHeightMultiplier=1.28f)
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    YText(budget?.let{word("总预算 ","予算 ")+cash(it)}?:word("未设预算","予算なし"),12,color=theme.muted)
                    YMark("next",Modifier.size(12.dp).rotate(if(open)-90f else 90f),theme.muted)
                }
            }
            val motif=Modifier.size(if(narrow)54.dp else 78.dp)
            when(theme.id){
                "journal"->TripArt("STAMP",motif.rotate(8f))
                "objects"->TripArt("BAG",motif)
                else->Box(motif,contentAlignment=androidx.compose.ui.Alignment.Center){
                    Canvas(Modifier.fillMaxSize().padding(6.dp)){
                        val stroke=androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx())
                        drawCircle(theme.line,style=stroke)
                        if(ratio>0)drawArc(theme.accent,-90f,360f*ratio,false,style=stroke)
                    }
                    YText("${(ratio*100).toInt()}%",if(narrow)11 else 16,number=true)
                }
            }
        }
    }
    @Composable fun last(){
        if(amount.declared>0)FactRow(word("已付未入账","支払済み・未記帳"),cash(amount.declared))
        Box(Modifier.fillMaxWidth().height(1.dp).background(theme.line))
        FactRow((if(budget==null)word("预计总额","合計見込み")else word("按计划还能安排","計画後の余裕"))+scope,
            cash(if(budget==null)amount.total else amount.planned))
    }
    when(theme.id){
        "journal"->Column(trigger.padding(vertical=10.dp).rotate(-.45f).background(theme.soft).padding(16.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            lead();figures();bar(3);last()
        }
        "objects"->Column(trigger.padding(vertical=10.dp).background(theme.soft,RoundedCornerShape(24.dp)).padding(18.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            lead();bar(8);figures();last()
        }
        else->Column(trigger.padding(vertical=14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Box(Modifier.fillMaxWidth().height(2.dp).background(theme.ink))
            lead();bar(0);figures();last()
        }
    }
    if(open)RecordFacts(listOf(word("预计合计","合計見込み") to cash(amount.total),word("账面剩余","帳簿残高") to cash(amount.balance)),audit=true)
    DailyAllowance(amount,mode)
    Issues(amount)
}

@Composable private fun PlanUi.DailyAllowance(total:TravelTotals,mode:String,details:Boolean=false){
    val current=p.today(journeyNow(vm),t.defaultZone,s.activities.single{it.id==t.activityId}.ended)
    if(current.phase!=Phase.BEFORE && current.phase!=Phase.TODAY)return
    val before=current.phase==Phase.BEFORE
    val today=current.day.date
    val opening=state.accounts.openings.find{!before&&it.date==today&&it.basis==mode}
    val days=opening?.daysLeft?:if(before)p.days.size else p.days.count{it.date>=today}
    val free=total.free
    val label=if(before)word("行前日均可花","出発前の一日予算")else word("今天还能花","今日の残り")
    val warning=when{
        free==null->word("未设预算","予算なし")
        !total.complete->word("待核对","要確認")
        else->null
    }
    val value=warning?:cash(if(opening!=null)total.today(opening)else total.dailyShare(requireNotNull(free),days))
    if(!details){
        YListRow(label,value=value,note=if(opening?.estimated==true||(!before&&opening==null&&warning==null))word("当前估算","現在の見込み") else "",onClick={show("limits")})
        return
    }
    TravelSection("01",label)
    if(warning!=null){
        YText(warning,color=LocalYohaku.current.warm)
        return
    }
    FactRow(if(before)word("日均可花","一日予算")else word("今日剩余","今日の残り"),value)
    val initial=opening?.freeMinor?:requireNotNull(free)
    val calculation=cash(initial)+" ÷ "+word("$days 天","$days 日")
    FactRow(if(opening==null || opening.estimated)word("当前估算","現在の見込み")else word("日初份额","一日の予算"),calculation)
    if(!before){
        FactRow(word("今日已花","今日の支出"),cash(s.cashPoints(t.activityId,state.accounts,mode,byPlace=false).filter{it.paymentDate==today}.sumOf{it.base}))
        if(opening!=null)FactRow(word("自由额度变化","自由枠の変化"),cash(requireNotNull(free)-initial))
        FactRow(word("趋势预测","支出予測"),cash(total.trend(p.days.map{it.date},today)))
    }
}
@Composable internal fun PlanUi.Issues(total:TravelTotals){
    val count=total.reviewCosts.size+total.reviewSources.size
    if(count==0)return
    var open by rememberSaveable{mutableStateOf(false)}
    val reasons=buildList {
        if(total.missingPrice>0)add(word("价格或付款方待核","金額・支払者未確認"))
        if(total.missing.isNotEmpty())add(word("缺汇率","レート未確認"))
        if(total.disputed.isNotEmpty())add(word("付款待核","支払い要確認"))
    }
    val action=if(open&&count>1)word("收起","閉じる")else word("核对 $count 项","$count 件を確認")
    YStatusLine(reasons.joinToString(" · "),action,{
        when{
            count>1->open=!open
            total.reviewCosts.isNotEmpty()->show("cost",total.reviewCosts.single())
            else->show("bill",total.reviewSources.single())
        }
    },actionTag="review-costs")
    if(count>1&&!open)return
    val warm=LocalYohaku.current.warm
    total.missing.forEach{(code,n)->YText(word("缺汇率 ","レート未確認 ")+TravelPrice(n,code).display(),color=warm)}
    if(total.unassigned>0)YText(word("历史退款尚未归人 ","過去の返金・未配分 ")+cash(total.unassigned),color=warm)
    total.pendingClaims.forEach{(title,amount)->FactRow(word("待核 ","要照合 ")+title,amount.display())}
    if(count>1){
        projects.filter{it.id in total.reviewCosts}.forEach{ProjectRow(it,review=true)}
        s.paymentSources(t.activityId).filter{it.key in total.reviewSources}.forEach{v->
            YListRow(v.title,note=v.date,value=TravelPrice(v.amount,v.currency).display(),onClick={show("bill",v.key)})
        }
    }
}
@Composable internal fun PlanUi.MoneyActions(){
    val actions=listOf(
        Triple("plan-costs","costs",travelText(R.string.travel_money_plan)),
        Triple("money-cash","cash",travelText(R.string.travel_money_ledger)),
        Triple("money-party","party",travelText(R.string.travel_money_people)),
        Triple("money-map-cost","map-cost",travelText(R.string.travel_money_map)),
        Triple("money-limits","limits",word("预算与每日可花","予算と一日分")),
        Triple("travel-link","link",travelText(R.string.travel_money_link))
    )
    val theme=LocalYohaku.current
    val columns=if(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp<355||
        androidx.compose.ui.platform.LocalDensity.current.fontScale>1.15f)1 else 2
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        actions.chunked(columns).forEachIndexed{row,items->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                items.forEachIndexed{col,(tag,page,title)->
                    val cell=Modifier.weight(1f).fillMaxHeight().testTag(tag)
                    if(theme.id=="magazine"){
                        Row(cell.clickable(role=androidx.compose.ui.semantics.Role.Button){show(page)}.heightIn(min=48.dp),
                            verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                            YText("0${row*columns+col+1}",11,color=theme.accent,number=true)
                            YText(title,13,Modifier.weight(1f))
                            YMark("next",Modifier.size(13.dp),theme.muted)
                        }
                    }else YButton(title,{show(page)},cell)
                }
            }
            if(theme.id=="magazine")Box(Modifier.fillMaxWidth().height(1.dp).background(theme.line))
        }
    }
}
@Composable internal fun PlanUi.Limits(){
    val ui=this
    val a=s.activities.single{it.id==t.activityId}
    val f=fields(t.tripUuid){this["budget"]=a.budgetMinor?.let{Money(Currency.valueOf(p.base),it).decimal.toPlainString()}.orEmpty();this["basis"]=basis.value?:t.budgetBasis;this["exclude"]=if(a.excludeMonthly)"1" else "0"}
    val mode=f["basis"]
    val total=totals(mode)
    TravelPage(word("旅行预算","旅の予算"),close){
        BasisTabs(mode){f["basis"]=it}
        f.field("budget",word("活动预算","シーン予算")+" · "+p.base,true)
        f.toggle("exclude",word("不计入月预算","月予算から除外"))
        val cap=runCatching{f.money("budget",p.base)?.minor}.getOrNull()
        DailyAllowance(total.copy(budget=cap),mode,details=true)
        for(key in listOf("MINE","PAID","GROUP")){
            val x=totals(key)
            YListRow(basisName(key),value=cash(x.spent),note=word("剩余 ","残り ")+cash(cap?.minus(x.spent)),arrow=false)
        }
        Issues(total)
        TravelSection("02",word("分类","カテゴリ"))
        total.points.groupBy{it.category}.forEach{(key,list)->
            val actual=list.filter{it.kind=="ACTUAL"}.sumOf{it.base}
            val hasPlan=list.any{it.kind!="ACTUAL"}
            val title=key?.let{s.path(it)}?:word("未分类","未分類")
            YListRow(title,value=cash(actual),
                note=if(hasPlan)word("待付及预计 ","未払い・見込み ")+cash(list.sumOf{it.base}-actual)else "",
                onClick={
                    basis.value=mode
                    show("cash","budget:${if(hasPlan)"planned" else "actual"}:${key?:"-"}")
                })
        }
        s.activityExpenses(t.activityId).groupBy{it.accountId}.forEach{(id,rows)->
            FactRow(s.accounts.single{it.id==id}.name,cash(rows.sumOf{s.netExpense(it)}))
        }
        SheetDock{YButton(word("确认预算","予算を確定"),{vm.execute({basis.value=null;ui.close()}){
            vm.travel.updateBudget(t,s,mode,f.money("budget",p.base)?.minor,f.yes("exclude"))
        }},primary=true)}
    }
}
@Composable internal fun PlanUi.ProjectRow(c:Cost,review:Boolean=false){
    val status=c.quote.portions.map{state.accounts.coverage(it,c.cancelled)}
    val code=c.amount?.currency
    val hint=returnLabel(c)?:when{
        code==null->word("待查","未確認")
        c.cancelled->word("已取消","取消済み")
        status.any{it.unbooked>0}->word("已付未入账","記帳前の支払い")
        status.all{it.remaining==0L}->word("已结清","精算済み")
        else->{
            val remaining=status.sumOf{it.remaining?:0}
            val label=if(c.committed)word("待付","支払予定")else word("预计","見込み")
            if(remaining==c.amount?.minor)label else label+" "+TravelPrice(remaining,code).display()
        }
    }
    YListRow(c.title,Modifier.testTag((if(review)"review-cost-"else "cost-")+c.id),
        value=c.amount?.display()?:"—",note=p.projectContext(c),status=hint,onClick={show("cost",c.id)})
}
@Composable internal fun PlanUi.Costs(){
    val mode=basis.value?:t.budgetBasis
    val total=totals(mode)
    TravelPage(travelText(R.string.travel_money_plan),close,action={YLink(word("新增","追加"),{show("expense")})}){
        YLead(basisName(mode),cash(total.total),fitAmount=true)
        RecordFacts(listOf(word("已花","支出") to cash(total.spent),word("已付未入账","記帳前の支払い") to cash(total.declared),
            word("确定待付","支払予定") to cash(total.due),word("其他预计","その他見積") to cash(total.estimate)))
        Issues(total)
        projects.forEach{ProjectRow(it)}
        YLink(travelText(R.string.travel_money_link),{show("link")})
    }
}

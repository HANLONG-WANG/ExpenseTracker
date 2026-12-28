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
import java.time.*

internal fun PlanUi.cash(value:Long?)=value?.let{Money(Currency.valueOf(p.base),it).display()}?:"—"
internal fun PlanUi.totals(mode:String=t.budgetBasis,plan:Itinerary=p,day:String?=null)=s.travelTotals(t,plan,state.accounts,members,mode,day)
internal val PlanUi.projects get()=(p.effective()+p.costs.filter{c->state.accounts.links.any{it.costId==c.id}}).distinctBy{it.id}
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
    val headline=if(budget==null)word("已花","支出")else word("旅行还能花","旅の残り予算")
    val figure=if(budget==null)cash(amount.spent) else if(amount.complete)cash(amount.free)else "—"
    val cap=(budget?:amount.total).coerceAtLeast(1)
    val ratio=(amount.spent.toFloat()/cap).coerceIn(0f,1f)
    val narrow=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp<355||
        androidx.compose.ui.platform.LocalDensity.current.fontScale>1.15f
    BasisTabs(mode){basis.value=it}
    val trigger=Modifier.fillMaxWidth().testTag("trip-paid").clickable{open=!open}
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
                YText(budget?.let{word("总预算 ","予算 ")+cash(it)}?:word("未设预算","予算なし"),12,color=theme.muted)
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
        FactRow(if(budget==null)word("预计总额","合計見込み")else word("按计划还能安排","計画後の余裕"),
            if(amount.complete)cash(if(budget==null)amount.total else amount.planned)else "—")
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
    Issues(amount)
    val today=p.today(journeyNow(vm),t.defaultZone).let{if(it.phase==Phase.TODAY)it.day.date else LocalDate.now(vm.repository.clock.withZone(ZoneId.of(t.defaultZone))).toString()}
    if(today in t.reviewedStart..t.reviewedEnd){
        val opening=state.accounts.openings.find{it.date==today&&it.basis==mode}
        val remaining=if(opening!=null&&amount.free!=null&&amount.complete)amount.today(opening)else null
        YListRow(word("今天还能花","今日の残り"),value=cash(remaining),note=if(opening?.estimated==true)word("当前估算","現在の見込み") else "",onClick={show("limits")})
    }
}
@Composable internal fun PlanUi.Issues(total:TravelTotals){
    val warm=LocalYohaku.current.warm
    total.missing.forEach{(code,n)->YText(word("缺汇率 ","レート未確認 ")+TravelPrice(n,code).display(),color=warm)}
    if(total.missingPrice>0)YText(word("价格或付款方待核","金額・支払者未確認")+" · "+total.missingPrice,color=warm)
    if(total.unassigned>0)YText(word("历史退款尚未归人 ","過去の返金・未配分 ")+cash(total.unassigned),color=warm)
    total.pendingClaims.forEach{(title,amount)->FactRow(word("待核 ","要照合 ")+title,amount.display())}
    total.disputed.filterNot{v->total.pendingClaims.any{it.first==v}}.forEach{YText(word("待核对 ","要照合 ")+it,color=warm)}
}
@Composable internal fun PlanUi.MoneyActions(){
    YList{
        YListRow(travelText(R.string.travel_money_plan),Modifier.testTag("plan-costs"),value=cash(totals(basis.value?:t.budgetBasis).total),onClick={show("costs")})
        YListRow(word("预算与每日可花","予算と一日分"),Modifier.testTag("money-limits"),value=basisName(t.budgetBasis),onClick={show("limits")})
        YListRow(travelText(R.string.travel_money_link),Modifier.testTag("travel-link"),onClick={show("link")})
        YListRow(travelText(R.string.travel_money_people),Modifier.testTag("money-party"),value=available.size.toString(),onClick={show("party")})
        YListRow(travelText(R.string.travel_money_ledger),Modifier.testTag("money-cash"),onClick={show("cash")})
        YListRow(travelText(R.string.travel_money_map),Modifier.testTag("money-map-cost"),onClick={show("map-cost")})
    }
}
@Composable internal fun PlanUi.Limits(){
    val ui=this
    val a=s.activities.single{it.id==t.activityId}
    val f=fields(t.tripUuid){this["budget"]=a.budgetMinor?.let{Money(Currency.valueOf(p.base),it).decimal.toPlainString()}.orEmpty();this["basis"]=t.budgetBasis;this["exclude"]=if(a.excludeMonthly)"1" else "0"}
    val mode=f["basis"]
    val total=totals(mode)
    val today=p.today(journeyNow(vm),t.defaultZone).let{if(it.phase==Phase.TODAY)it.day.date else LocalDate.now(vm.repository.clock.withZone(ZoneId.of(t.defaultZone))).toString()}
    TravelPage(word("旅行预算","旅の予算"),close){
        BasisTabs(mode){f["basis"]=it}
        f.field("budget",word("活动预算","シーン予算")+" · "+p.base,true)
        f.toggle("exclude",word("不计入月预算","月予算から除外"))
        val cap=runCatching{f.money("budget",p.base)?.minor}.getOrNull()
        for(key in listOf("MINE","PAID","GROUP")){
            val x=totals(key)
            YListRow(basisName(key),value=cash(x.spent),note=word("剩余 ","残り ")+cash(cap?.minus(x.spent)),arrow=false)
        }
        Issues(total)
        state.accounts.openings.find{it.date==today&&it.basis==mode}?.let{o->
            TravelSection("01",word("今天","今日"))
            FactRow(if(o.estimated)word("当前估算","現在の見込み")else word("日初份额","一日の予算"),cash(total.copy(budget=o.freeMinor,spent=0,due=0,declared=0).today(o)))
            FactRow(word("含今天剩余天数","今日を含む残りの日数"),o.daysLeft.toString())
            FactRow(word("今日已花","今日の支出"),cash(s.cashPoints(t.activityId,state.accounts,mode,byPlace=false).filter{it.paymentDate==today}.sumOf{it.base}))
            FactRow(word("自由额度变化","自由枠の変化"),cash(total.free?.let{it-o.freeMinor}))
            FactRow(word("趋势预测","支出予測"),cash(total.trend(p.days.map{it.date},today)))
        }
        TravelSection("02",word("分类","カテゴリ"))
        total.points.groupBy{it.category}.forEach{(key,list)->
            YListRow(key?.let{s.path(it)}?:word("未分类","未分類"),value=cash(list.filter{it.kind=="ACTUAL"}.sumOf{it.base}),
                note=word("预计 ","見込み ")+cash(list.sumOf{it.base}),onClick={show("cash",key?:"-")})
        }
        s.activityExpenses(t.activityId).groupBy{it.accountId}.forEach{(id,rows)->
            FactRow(s.accounts.single{it.id==id}.name,cash(rows.sumOf{s.netExpense(it)}))
        }
        SheetDock{YButton(word("确认预算","予算を確定"),{vm.execute({basis.value=null;ui.close()}){
            vm.travel.updateBudget(t,s,mode,f.money("budget",p.base)?.minor,f.yes("exclude"))
        }},primary=true)}
    }
}
@Composable internal fun PlanUi.ProjectRow(c:Cost){
    val status=c.quote.portions.map{state.accounts.coverage(it,c.cancelled)}
    val code=c.amount?.currency
    val hint=returnLabel(c)?:when{
        code==null->word("待查","未確認")
        c.cancelled->word("已取消","取消済み")
        status.any{it.unbooked>0}->word("已付未入账","記帳前の支払い")
        status.all{it.remaining==0L}->word("已结清","精算済み")
        else->(if(c.committed)word("待付 ","支払予定 ")else word("预计 ","見込み "))+TravelPrice(status.sumOf{it.remaining?:0},code).display()
    }
    YListRow(c.title,Modifier.testTag("cost-"+c.id),value=c.amount?.display()?:"—",note=hint,onClick={show("cost",c.id)})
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

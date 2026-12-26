package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.domain.category.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

@Composable internal fun analysisModuleName(module:AnalysisModule)=when(module) {
    AnalysisModule.CATEGORIES->word("分类","カテゴリ");AnalysisModule.MERCHANTS->word("商户","お店");AnalysisModule.TREND->word("趋势","推移");AnalysisModule.ACTIVITIES->word("活动","シーン");AnalysisModule.COMPARISON->word("同期对比","同期間の比較")
}
private fun shareOf(amount:Long,total:Long)=if(total<=0L)0f else (amount.toDouble()/total).toFloat()
private fun percentOf(amount:Long,total:Long)=if(total==0L)"—"else amount.toBigDecimal().multiply(100.toBigDecimal()).divide(total.toBigDecimal(),0,java.math.RoundingMode.HALF_UP).toPlainString()+"%"
@Composable private fun analysisCategoryItems(s:BookSnapshot,report:AnalysisReport,currency:Currency)=s.categoryGroups(report).map{g->AnalysisListItem(g.key,if(g.key=="FEES")word("手续费","手数料")else s.categories.first{it.id==g.key}.name,Money(currency,g.amount).display(),g.count,shareOf(g.amount,report.total),percentOf(g.amount,report.total),if(g.key=="FEES")"transfer"else"bag",if(g.key=="FEES")null else resolveCategoryIcon(g.key,s.categories))}
@Composable private fun analysisMerchantItems(s:BookSnapshot,report:AnalysisReport,currency:Currency)=report.groups{it.merchantKey}.map{g->AnalysisListItem(g.key,s.merchantLabel(g.key).ifBlank{word("未填写商户","お店未入力")},Money(currency,g.amount).display(),g.count,shareOf(g.amount,report.total),percentOf(g.amount,report.total))}

/** "12/1 – 12/31"; the year appears only when the period spans two of them. */
internal fun shortPeriod(start:String,end:String):String {
    val years=start.take(4)!=end.take(4)
    fun short(date:String)=(if(years)date.take(4)+"/" else "")+date.substring(5,7).toInt()+"/"+date.takeLast(2).toInt()
    return if(start==end)short(start) else short(start)+" – "+short(end)
}
private fun wholeMonth(start:String,end:String)=YearMonth.parse(start.take(7)).takeIf{it.atDay(1).toString()==start&&it.atEndOfMonth().toString()==end}

@Composable internal fun AnalysisScreen(s:BookSnapshot,vm:AppViewModel,onRecord:(EventEntity)->Unit,onCategories:()->Unit,onRecurring:(String)->Unit,onRisk:(String,String)->Unit={_,_->},onTimelineItem:(CashTimelineItem)->Unit={},onAttention:(FinancialAttention)->Unit={}) {
    val today by vm.today.collectAsStateWithLifecycle()
    var start by rememberSaveable(s.book.id){mutableStateOf(YearMonth.from(today).atDay(1).toString())}
    var end by rememberSaveable(s.book.id){mutableStateOf(YearMonth.from(today).atEndOfMonth().toString())}
    var category by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var merchant by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var activity by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var tab by rememberSaveable(s.book.id){mutableStateOf("spend")}
    var budgetMonth by rememberSaveable(s.book.id){mutableStateOf(YearMonth.from(today).toString())}
    var editor by rememberSaveable(s.book.id){mutableStateOf(false)}
    var filtering by rememberSaveable(s.book.id){mutableStateOf(false)}
    var detail by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var comparisonPeriod by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    val filter=AnalysisFilter(start,end,category,merchant,activity)
    fun apply(value:AnalysisFilter){start=value.start;end=value.end;category=value.categoryId;merchant=value.merchantKey;activity=value.activityId}
    val requested by vm.openAnalysis.collectAsStateWithLifecycle()
    LaunchedEffect(requested){requested?.let{apply(it);tab="spend";detail=null;vm.openAnalysis.value=null}}
    val report=remember(s,filter){s.analysis(filter)}
    val modules=vm.repository.analysisModules(s);val pinned=vm.repository.analysisPins(s)
    val ordered=modules.filter{it in pinned}+modules.filter{it !in pinned}
    val currency=Currency.valueOf(s.book.currency)
    fun money(minor:Long)=Money(currency,minor).display()
    LaunchedEffect(s.book.id,start,end,tab,s.recurrences) {
        if(tab=="future")vm.execute {
            var month=YearMonth.parse(start.take(7));val last=YearMonth.parse(end.take(7))
            while(month<=last){vm.repository.ensureOccurrences(s.book.id,month.toString());month=month.plusMonths(1)}
        }
    }
    YTabs(listOf("spend" to word("消费","支出"),"budget" to word("预算","予算"),"future" to word("未来","未来")),tab,{tab=it})
    if(tab!="budget")AnalysisPeriodBar(start,end,tab=="spend"&&(category!=null||merchant!=null||activity!=null),{from,to->start=from;end=to},{filtering=true},
        if(tab=="spend")listOf(YMenuItem(word("调整模块","表示する項目"),"analysis-customize"){editor=true})else emptyList())
    when(tab) {
        "spend"->{
            if(category!=null||merchant!=null||activity!=null)FlowRow(Modifier.fillMaxWidth().testTag("analysis-conditions"),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                category?.let{id->YConditionChip(s.path(id),{category=null},Modifier.testTag("analysis-condition-category"))}
                merchant?.let{key->YConditionChip(s.merchantLabel(key).ifBlank{word("未填写商户","お店未入力")},{merchant=null},Modifier.testTag("analysis-condition-merchant"))}
                activity?.let{id->YConditionChip(s.activities.find{it.id==id}?.name?:word("日常","日常"),{activity=null},Modifier.testTag("analysis-condition-activity"))}
            }
            if(report.facts.isEmpty())YEmpty(word("这段时间没有消费","この期間の支出はありません"))
            else {
                val provisional=report.events.any{event->s.settlementByEvent[event.id]?.confirmed==false}
                YLead(word("净消费","純支出"),money(report.total),status="${report.events.size} "+word("笔","件")+if(provisional)word(" · ≈ 含未确认换算","・≈ 未確定の換算を含む")else "",
                    info=word("包括不计入预算的消费和手续费。退款从原来那笔消费的日期里扣除。","予算に含めない支出と手数料も含みます。返金は元の支出の日付から差し引きます。"))
                if(report.refunds!=0L||report.fees!=0L)YText(analysisFormula(report,currency),LocalYohaku.current.type.label,Modifier.testTag("analysis-formula"),color=LocalYohaku.current.muted,number=true)
            }
            ordered.filter{report.facts.isNotEmpty()||it==AnalysisModule.COMPARISON&&s.compareAnalysis(filter,today).previous.facts.isNotEmpty()}.forEach{module->
                when(module) {
                    AnalysisModule.CATEGORIES->ThemeSection(analysisModuleName(module),word("管理分类","カテゴリ管理"),onCategories,linkTag="analysis-manage-categories")
                    AnalysisModule.MERCHANTS->ThemeSection(analysisModuleName(module),word("商户与地点","お店と場所"),{vm.navigate("merchants")},linkTag="analysis-manage-merchants")
                    else->ThemeSection(analysisModuleName(module))
                }
                AnalysisModuleContent(module,s,filter,report,today,{detail=it},{period,key->comparisonPeriod=period;detail=key})
            }
        }
        "budget"->BudgetOverview(s,vm,budgetMonth,{budgetMonth=it},onRecurring,onCategories)
        "future"->AnalysisFutureView(s,filter,vm,{onRecurring(YearMonth.from(today).toString())},{vm.navigate("life/$it")},onRecord,onRisk,onTimelineItem,onAttention)
    }
    if(editor)AnalysisPreferenceEditor(s,vm,filter,today,{editor=false})
    if(filtering)AnalysisFilterEditor(s,filter,vm,today,tab=="spend",{filtering=false}){apply(it);filtering=false}
    detail?.let{key->
        val selectedReport=comparisonPeriod?.let{period->val comparison=s.compareAnalysis(filter,today);if(period=="previous")comparison.previous else comparison.current}?:report
        AnalysisDetail(s,selectedReport,key,onRecord,{detail=null;comparisonPeriod=null},{vm.navigate("life/$it")},comparisonPeriod,{comparisonPeriod=it})
    }
}

@Composable private fun analysisFormula(report:AnalysisReport,currency:Currency):String {
    fun money(minor:Long)=Money(currency,minor).display()
    return word("消费 ","支出 ")+money(report.gross)+(if(report.refunds!=0L)word(" − 退款 "," − 返金 ")+money(report.refunds)else "")+if(report.fees!=0L)word(" + 手续费 "," ＋ 手数料 ")+money(report.fees)else ""
}

/** Steps through whole months; any other period shows as dates and opens the date choice. */
@Composable private fun AnalysisPeriodBar(start:String,end:String,filtered:Boolean,onPeriod:(String,String)->Unit,onFilter:()->Unit,menu:List<YMenuItem>) {
    val t=LocalYohaku.current
    val month=wholeMonth(start,end)
    val stacked=LocalConfiguration.current.screenWidthDp<=345||LocalDensity.current.fontScale>1.2f
    @Composable fun RowScope.period() {
        if(month!=null)MonthSteps(month.toString(),{YearMonth.parse(it).let{m->onPeriod(m.atDay(1).toString(),m.atEndOfMonth().toString())}},"analysis-month-previous","analysis-month-next","analysis-period",onPick=onFilter)
        else Box(Modifier.weight(1f).heightIn(min=44.dp).testTag("analysis-period").clickable(role=Role.Button,onClickLabel=word("选择日期范围","期間を選ぶ"),onClick=onFilter),contentAlignment=Alignment.CenterStart) {MonthTitle(shortPeriod(start,end))}
    }
    @Composable fun actions() {
        YIconAction("filter",word("筛选","絞り込み"),onFilter,Modifier.testTag("analysis-filter").semantics{selected=filtered},active=filtered)
        if(menu.isNotEmpty())YMenuButton(word("分析的更多操作","分析のその他の操作"),menu,Modifier.testTag("analysis-more"))
    }
    if(stacked)Column(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){period()};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){actions()}}
    else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){period();Spacer(Modifier.width(6.dp));actions()}
}

@Composable private fun AnalysisModuleContent(module:AnalysisModule,s:BookSnapshot,filter:AnalysisFilter,report:AnalysisReport,today:LocalDate,onOpen:((String)->Unit)?,onCompare:((String,String)->Unit)?) {
    val currency=Currency.valueOf(s.book.currency)
    when(module) {
        AnalysisModule.CATEGORIES->{
            val totals=s.categoryGroups(report).associate{it.key to it.amount}
            AnalysisCategoryList(analysisCategoryItems(s,report,currency),{rest->Money(currency,rest.sumOf{totals.getValue(it.id)}).display()},onOpen?.let{open->{id->open(if(id=="FEES")"fees"else"category:$id")}})
        }
        AnalysisModule.MERCHANTS->AnalysisMerchantList(analysisMerchantItems(s,report,currency),onOpen?.let{open->{id->open("merchant:$id")}})
        AnalysisModule.ACTIVITIES->AnalysisActivityModule(s,report,currency,onOpen)
        AnalysisModule.TREND->AnalysisTrend(report,currency,onOpen)
        AnalysisModule.COMPARISON->AnalysisComparisonView(s,filter,today,currency,onCompare)
    }
}

@Composable private fun AnalysisTrend(report:AnalysisReport,currency:Currency,onDetail:((String)->Unit)?) {
    val haptics=LocalHaptics.current
    val short=ChronoUnit.DAYS.between(LocalDate.parse(report.filter.start),LocalDate.parse(report.filter.end))<62
    var mode by rememberSaveable(report.filter.start,report.filter.end){mutableStateOf(if(short)"day" else "month")}
    var selected by rememberSaveable(mode,report.filter.start,report.filter.end){mutableStateOf<String?>(null)}
    val values=remember(report,mode){report.trend(mode=="day")}
    val points=remember(values,currency){values.map{TrendPoint(it.key,it.amount,Money(currency,it.amount).display())}}
    AnalysisTrendChart(points,selected?:(values.lastOrNull{it.count>0}?:values.last()).key,{haptics.perform(Haptic.Select);selected=it},
        {YSegments(listOf("day" to word("日","日"),"month" to word("月","月")),mode,{mode=it},tag="trend-mode")},
        onDetail?.let{open->{key->open((if(mode=="month")"month:"else "day:")+key)}})
}

@Composable private fun AnalysisComparisonView(s:BookSnapshot,filter:AnalysisFilter,today:LocalDate,currency:Currency,onDetail:((String,String)->Unit)?=null) {
    val comparison=remember(s,filter,today){s.compareAnalysis(filter,today)}
    fun display(n:Long)=Money(currency,n).display()
    fun period(report:AnalysisReport)=Triple(shortPeriod(report.filter.start,report.filter.end),display(report.total),report.total)
    val percent=comparison.previous.total.takeIf{it>0}?.let{before->
        val value=comparison.change.toBigDecimal().multiply(100.toBigDecimal()).divide(before.toBigDecimal(),0,java.math.RoundingMode.HALF_UP).toLong()
        (if(value>0)"+" else "")+"$value%"
    }
    ComparisonHero(signedMoney(currency,comparison.change),percent,comparison.change>0,period(comparison.current),period(comparison.previous),
        if(comparison.partialMonth)word("本月还没过完，只和上个月同样的天数比较。","今月はまだ途中なので、前月の同じ日数と比べています。")else null)
    val fees=word("手续费","手数料");val noMerchant=word("未填写商户","お店未入力");val everyday=word("日常","日常")
    val views=listOf(
        Triple("category",word("分类","カテゴリ"),analysisCauses(s.categoryGroups(comparison.current),s.categoryGroups(comparison.previous)).map{c->(if(c.key=="FEES")"fees"else"category:${c.key}") to (s.categories.find{it.id==c.key}?.name?:fees) to c}),
        Triple("merchant",word("商户","お店"),analysisCauses(comparison.current.groups{it.merchantKey},comparison.previous.groups{it.merchantKey}).map{c->"merchant:${c.key}" to s.merchantLabel(c.key).ifBlank{noMerchant} to c}),
        Triple("activity",word("活动","シーン"),analysisCauses(comparison.current.groups{it.activityId.orEmpty()},comparison.previous.groups{it.activityId.orEmpty()}).map{c->"activity:${c.key}" to (s.activities.find{it.id==c.key}?.name?:everyday) to c}))
    if(views.all{it.third.isEmpty()})return
    var view by rememberSaveable(s.book.id){mutableStateOf("category")}
    var all by rememberSaveable(s.book.id,view){mutableStateOf(false)}
    YSegments(views.map{it.first to it.second},view,{view=it},tag="comparison-view")
    val causes=views.first{it.first==view}.third
    val shown=if(all||causes.size<=6)causes else causes.take(5)
    if(causes.isEmpty())YText(word("没有变化","変化なし"),LocalYohaku.current.type.label,color=LocalYohaku.current.muted)
    else ComparisonCauseList(view,shown.map{(id,c)->ComparisonCause(id.first,id.second,display(c.before),display(c.after),signedMoney(currency,c.change),c.change>0)},onDetail?.let{action->{key->action("current",key)}})
    if(causes.size>6)YLink(if(all)word("收起","折りたたむ")else word("其余 ${causes.size-shown.size} 项","ほか ${causes.size-shown.size} 件"),{all=!all},Modifier.testTag("comparison-more"))
}

/** Only what was spent inside the period; everyday spending closes the list. The whole trip lives on its own page. */
@Composable private fun AnalysisActivityModule(s:BookSnapshot,report:AnalysisReport,currency:Currency,onPeriod:((String)->Unit)?) {
    val groups=report.groups{it.activityId.orEmpty()}.sortedBy{it.key.isEmpty()}
    YList(Modifier.testTag("analysis-activity-list")) {
        groups.forEachIndexed{index,g->
            YListRow(s.activities.find{it.id==g.key}?.name?:word("日常","日常"),Modifier.testTag("analysis-activity-period-"+g.key.ifEmpty{"daily"}),value=Money(currency,g.amount).display(),
                note=percentOf(g.amount,report.total)+" · ${g.count} "+word("笔","件"),dim=g.key.isEmpty(),onClick=onPeriod?.let{open->{open("activity:${g.key}")}}){SpendMeter(shareOf(g.amount,report.total),Modifier.padding(top=5.dp),index)}
        }
    }
}

@Composable private fun AnalysisDetail(s:BookSnapshot,report:AnalysisReport,key:String,onRecord:(EventEntity)->Unit,onDismiss:()->Unit,onActivity:(String)->Unit,period:String?=null,onPeriod:(String)->Unit={}) {
    val facts=when {
        key.startsWith("category:")->report.facts.filter{it.categoryId==key.removePrefix("category:")||s.categories.any{c->c.id==it.categoryId&&c.parentId==key.removePrefix("category:")}}
        key.startsWith("merchant:")->report.facts.filter{it.merchantKey==key.removePrefix("merchant:")}
        key.startsWith("activity:")->report.facts.filter{it.activityId.orEmpty()==key.removePrefix("activity:")}
        key.startsWith("month:")->report.facts.filter{it.date.startsWith(key.removePrefix("month:"))}
        key.startsWith("day:")->report.facts.filter{it.date==key.removePrefix("day:")}
        else->report.facts.filter{it.fee>0}
    }
    val selected=AnalysisReport(report.filter,facts)
    val currency=Currency.valueOf(s.book.currency)
    fun money(minor:Long)=Money(currency,minor).display()
    val title=when {
        key.startsWith("category:")->s.path(key.removePrefix("category:"))
        key.startsWith("merchant:")->s.merchantLabel(key.removePrefix("merchant:")).ifBlank{word("未填写商户","お店未入力")}
        key.startsWith("activity:")->s.activities.find{it.id==key.removePrefix("activity:")}?.name?:word("日常","日常")
        key.startsWith("month:")||key.startsWith("day:")->trendLabel(key.substringAfter(':'))
        else->word("手续费","手数料")
    }
    val children=if(key.startsWith("category:"))s.categoryChildren(selected,key.removePrefix("category:")).filter{it.amount!=0L} else emptyList()
    val showChildren=children.any{it.key!="UNSPECIFIED"}
    var chosen by rememberSaveable(key,period){mutableStateOf<String?>(null)}
    val child=chosen?.takeIf{id->showChildren&&children.any{it.key==id}}
    val visible=if(child==null)selected else AnalysisReport(report.filter,facts.filter{it.categoryId==(if(child=="UNSPECIFIED")key.removePrefix("category:")else child)})
    YSheet(title,onDismiss) {
        // Opened from a comparison row: the same sheet switches between the current and the previous period.
        if(period!=null)YTabs(listOf("current" to word("本期","今期"),"previous" to word("上期","前期")),period,onPeriod)
        AnalysisDetailCover(money(visible.total),(if(key.startsWith("month:")||key.startsWith("day:"))"" else shortPeriod(report.filter.start,report.filter.end)+" · ")+visible.events.size+word(" 笔"," 件"))
        s.activities.find{key=="activity:"+it.id&&it.deletedAt==null}?.let{a->
            YList{YListRow(word("全程 ","全期間 ")+money(s.activitySpent(a.id)),Modifier.testTag("analysis-activity-open-${a.id}"),note=a.budgetMinor?.let{word("预算 ","予算 ")+money(it)}.orEmpty(),onClick={onActivity(a.id)})}
        }
        if(visible.refunds!=0L||visible.fees!=0L&&visible.gross!=0L)YText(analysisFormula(visible,currency),LocalYohaku.current.type.label,Modifier.testTag("analysis-detail-formula"),color=LocalYohaku.current.muted,number=true)
        if(showChildren) {
            AnalysisChildFilter(listOf(Triple<String?,String,String>(null,word("全部","すべて"),""))+children.map{g->Triple(g.key,s.categories.find{it.id==g.key}?.name?:word("其他（未细分）","その他（内訳なし）"),money(g.amount))},child){chosen=it}
        }
        val expenses=visible.events.filter{it.kind==EntryKind.EXPENSE.name}
        if(visible.facts.isEmpty())YEmpty(word("没有记录","記録はありません"),inline=true)
        if(expenses.isNotEmpty())Column(Modifier.fillMaxWidth()){expenses.forEach{e->EventRow(s,e,{onDismiss();onRecord(e)},last=e===expenses.last())}}
        val fees=visible.facts.filter{it.fee>0}
        if(fees.isNotEmpty()) {
            ThemeSection(word("手续费","手数料"))
            YList{fees.forEach{f->YListRow(f.date,Modifier.testTag("analysis-fee-${f.event.id}"),value=money(f.fee),openLabel=word("查看关联转账","関連する振替を見る"),onClick={onDismiss();onRecord(f.event)})}}
        }
        val refunds=s.confirmedRefunds(visible)
        if(refunds.isNotEmpty()) {
            ThemeSection(word("退款","返金"),info=word("退款从原来那笔消费的日期里扣除，所以可能在这个期间之后才到账。","返金は元の支出の日付から差し引くため、入金はこの期間より後のこともあります。"))
            Column(Modifier.fillMaxWidth()){refunds.forEach{e->EventRow(s,e,{onDismiss();onRecord(e)},last=e===refunds.last())}}
        }
    }
}

@Composable private fun AnalysisPreferenceEditor(s:BookSnapshot,vm:AppViewModel,filter:AnalysisFilter,today:LocalDate,onDismiss:()->Unit) {
    val moduleSaver=listSaver<List<AnalysisModule>,String>(save={it.map{module->module.name}},restore={it.map(AnalysisModule::valueOf)})
    var modules by rememberSaveable(s.book.id,stateSaver=moduleSaver){mutableStateOf(vm.repository.analysisModules(s))}
    val pinSaver=listSaver<Set<AnalysisModule>,String>(save={it.map{module->module.name}},restore={it.map(AnalysisModule::valueOf).toSet()})
    var pinned by rememberSaveable(s.book.id,stateSaver=pinSaver){mutableStateOf(vm.repository.analysisPins(s))}
    var preview by rememberSaveable(s.book.id){mutableStateOf<AnalysisModule?>(null)}
    // What is pinned really stands first, so the rows are the page's order.
    val order=modules.filter{it in pinned}+modules.filter{it !in pinned}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val report=remember(s,filter){s.analysis(filter)}
    @Composable fun row(m:AnalysisModule,handle:(@Composable ()->Unit)?) {
        AnalysisPreferenceRow(m.name,analysisModuleName(m),m in modules,m in pinned,preview==m,
            {enabled->modules=if(enabled)order+m else order-m;if(!enabled)pinned=pinned-m},{preview=if(preview==m)null else m},{enabled->pinned=if(enabled)pinned+m else pinned-m;modules=order},handle) {
            if(report.facts.isEmpty()&&m!=AnalysisModule.COMPARISON)YEmpty(word("这段时间没有消费","この期間の支出はありません"),inline=true)
            else AnalysisModuleContent(m,s,filter,report,today,null,null)
        }
    }
    YSheet(word("调整模块","表示する項目"),onDismiss) {
        val gap=if(LocalYohaku.current.id=="objects")9.dp else 0.dp
        Column(verticalArrangement=Arrangement.spacedBy(gap)) {
            val split=order.count{it in pinned}
            listOf(order.take(split) to 0,order.drop(split) to split).forEach{(group,offset)->
                if(group.size==1)row(group.single(),null)
                else if(group.isNotEmpty())YReorderColumn(group,{it.name},{analysisModuleName(it)},{from,to->
                    modules=order.toMutableList().apply{add(offset+to,removeAt(offset+from))}
                },gap=gap){m,handle->row(m,handle)}
            }
        }
        Column(verticalArrangement=Arrangement.spacedBy(gap)){AnalysisModule.entries.filter{it !in modules}.forEach{m->key(m){row(m,null)}}}
        YButton(word("保存","保存"),{vm.execute(onSuccess={vm.haptic(Haptic.Done);onDismiss()}){vm.repository.saveAnalysisPreferences(s.book.id,order,pinned)}},Modifier.testTag("analysis-preferences-save"),primary=true,enabled=!busy&&modules.isNotEmpty())
    }
}

@Composable private fun AnalysisFilterEditor(s:BookSnapshot,old:AnalysisFilter,vm:AppViewModel,today:LocalDate,conditions:Boolean,onDismiss:()->Unit,onApply:(AnalysisFilter)->Unit) {
    var start by rememberSaveable{mutableStateOf(old.start)};var end by rememberSaveable{mutableStateOf(old.end)}
    var category by rememberSaveable{mutableStateOf(old.categoryId)};var merchant by rememberSaveable{mutableStateOf(old.merchantKey)};var activity by rememberSaveable{mutableStateOf(old.activityId)}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val month=YearMonth.from(today)
    fun months(from:YearMonth,to:YearMonth)=from.atDay(1).toString() to to.atEndOfMonth().toString()
    val ranges=listOf("month" to months(month,month),"last" to months(month.minusMonths(1),month.minusMonths(1)),"three" to months(month.minusMonths(2),month),"year" to months(YearMonth.of(month.year,1),YearMonth.of(month.year,12)))
    var range by rememberSaveable{mutableStateOf(ranges.firstOrNull{it.second==old.start to old.end}?.first?:"custom")}
    YSheet(if(conditions)word("筛选","絞り込み")else word("日期范围","期間"),onDismiss) {
        if(conditions&&(category!=null||merchant!=null||activity!=null))Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){YLink(word("清除条件","条件を解除"),{category=null;merchant=null;activity=null},Modifier.testTag("analysis-filter-clear"),haptic=Haptic.Select)}
        FlowRow(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            listOf("month" to word("本月","今月"),"last" to word("上月","先月"),"three" to word("近3个月","3か月"),"year" to word("今年","今年"),"custom" to word("自定义","期間を指定")).forEach{(id,label)->
                YRadioChip(label,range==id,{range=id;ranges.firstOrNull{it.first==id}?.second?.let{(from,to)->start=from;end=to}},Modifier.testTag("analysis-range-$id"))
            }
        }
        if(range=="custom")YDateFields(listOf(YDateField("start",word("开始日期","開始日"),start),YDateField("end",word("结束日期","終了日"),end)),owner,{owner=it},{index,value->if(index=="start")start=value else end=value})
        if(conditions) {
            YSelect(word("分类","カテゴリ"),category,listOf(null to word("全部","すべて"))+s.categories.filter{it.kind==EntryKind.EXPENSE.name}.map{it.id as String? to s.path(it.id)},{category=it})
            val keys=s.visibleEvents.filter{it.kind==EntryKind.EXPENSE.name||it.kind==EntryKind.TRANSFER.name}.map{s.merchantKey(it)}.distinct()
            YSelect(word("商户","お店"),merchant,listOf(null to word("全部","すべて"))+keys.map{it as String? to s.merchantLabel(it).ifBlank{word("未填写商户","お店未入力")}},{merchant=it})
            YSelect(word("活动","シーン"),activity,listOf(null to word("全部","すべて"),"" to word("日常","日常"))+s.availableActivities.map{it.id as String? to it.name},{activity=it})
        }
        val value=AnalysisFilter(start,end,category,merchant,activity)
        YButton(word("应用","適用"),{vm.execute(onSuccess={onApply(value)}){s.analysis(value)}},Modifier.testTag("analysis-filter-apply"),primary=true,enabled=!busy,haptic=Haptic.Select)
    }
}

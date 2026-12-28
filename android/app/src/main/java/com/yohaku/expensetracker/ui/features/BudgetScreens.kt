package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.BudgetEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.domain.category.*
import java.time.YearMonth

/** Every page steps through months the same way. With [onPick] the month itself opens a choice of dates. */
@Composable internal fun RowScope.MonthSteps(month:String,onMonth:(String)->Unit,previousTag:String,nextTag:String,monthTag:String,previousEnabled:Boolean=true,pickLabel:String=word("选择日期范围","期間を選ぶ"),onPick:(()->Unit)?=null) {
    val haptics=LocalHaptics.current
    fun shift(by:Long){haptics.perform(Haptic.Step);onMonth(YearMonth.parse(month).plusMonths(by).toString())}
    if(previousEnabled)YIconButton("previous",word("上个月","前の月"),{shift(-1)},Modifier.testTag(previousTag))else Spacer(Modifier.width(40.dp))
    val pick=onPick?.let{Modifier.clickable(role=Role.Button,onClickLabel=pickLabel,onClick=it)}?:Modifier
    Box(Modifier.weight(1f).heightIn(min=44.dp).testTag(monthTag).then(pick).semantics(mergeDescendants=true){},contentAlignment=androidx.compose.ui.Alignment.Center) {MonthTitle(trendLabel(month))}
    YIconButton("next",word("下个月","次の月"),{shift(1)},Modifier.testTag(nextTag))
}
@Composable internal fun MonthTitle(text:String)=YText(text,if(LocalYohaku.current.id=="journal")19 else 17,number=true,textAlign=androidx.compose.ui.text.style.TextAlign.Center,lineHeightMultiplier=1.3f)
@Composable internal fun MonthChooser(month:String,onMonth:(String)->Unit,previousTag:String="month-previous",nextTag:String="month-next",monthTag:String="month-current",previousEnabled:Boolean=true) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {MonthSteps(month,onMonth,previousTag,nextTag,monthTag,previousEnabled)}
}
/** What a confirmed change does to a month's budget, in the same figures as Home and the budget page. */
@Composable internal fun BudgetChanges(before:BudgetHeadline,after:BudgetHeadline,currency:Currency,nextCurrency:Currency=currency) {
    val t=LocalYohaku.current
    val japanese=LocalLanguage.current=="ja"
    val unset=word("不设预算","予算なし");val about=word("约 ","約 ")
    fun row(label:String,value:(BudgetHeadline,Currency)->String)=label to value(before,currency).let{old->val new=value(after,nextCurrency);if(old==new)new else "$old → $new"}
    RecordFacts(listOfNotNull(
        row(word("预算","予算")){h,c->h.limitMinor?.let{Money(c,it).display()}?:unset},
        row(word("已花","支出")){h,c->Money(c,h.spentMinor).display()},
        row(word("待付","支払予定")){h,c->pendingLabel(c,h.knownReserveMinor,h.unknownCount,japanese)},
        if(before.leftMinor==null&&after.leftMinor==null)null else row(word("还能花","使える額")){h,c->h.leftMinor?.let{(if(h.unknownCount>0)about else "")+Money(c,it).display()}?:unset}
    ),audit=true)
    val unknown=maxOf(before.unknownCount,after.unknownCount)
    if(unknown>0)YText(if(after.unknownCount>0)word("另有 ${after.unknownCount} 笔待付金额未定，没有算进去。","ほかに金額未定の支払予定が ${after.unknownCount} 件あり、含めていません。")
        else word("变化前有 $unknown 笔待付金额未定，没有算进去。","変更前は金額未定の支払予定が $unknown 件あり、含めていません。"),t.type.label,Modifier.testTag("budget-changes-unknown"),color=t.warm)
}
@Composable internal fun BudgetScreen(s:BookSnapshot,vm:AppViewModel,onRecurring:(String)->Unit,onCategories:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    var month by rememberSaveable(s.book.id){mutableStateOf(YearMonth.from(today).toString())}
    val requestedMonth by vm.openBudgetMonth.collectAsStateWithLifecycle()
    LaunchedEffect(requestedMonth){requestedMonth?.let{month=it;vm.openBudgetMonth.value=null}}
    YPageHeader(pageName("budget"))
    BudgetOverview(s,vm,month,{month=it},onRecurring,onCategories)
    YList(Modifier.padding(top=10.dp).testTag("budget-monthly")) {
        YListRow(word("固定支出","固定費"),Modifier.testTag("budget-recurring"),onClick={onRecurring(month)})
        YListRow(word("月度计划","月の計画"),Modifier.testTag("budget-monthly-plan"),onClick={vm.navigate("monthly-plan")})
        YListRow(word("月度评语","月の振り返り"),Modifier.testTag("budget-monthly-history"),onClick={vm.navigate("monthly-history")})
    }
}

/** The month's budget as one thing: the budget page and the analysis tab show exactly this. */
@Composable internal fun BudgetOverview(s:BookSnapshot,vm:AppViewModel,month:String,onMonth:(String)->Unit,onRecurring:(String)->Unit,onCategories:()->Unit) {
    var editor by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var reservesOpen by rememberSaveable(s.book.id){mutableStateOf(false)}
    LaunchedEffect(s.book.id,month,s.recurrences){vm.materializeMonth(s.book.id,month)}
    val currency=Currency.valueOf(s.book.currency)
    fun money(minor:Long)=Money(currency,minor).display()
    val projection=s.budgetProjection(month)
    val headline=s.budgetHeadline(month)
    MonthChooser(month,onMonth)
    BudgetHero(headline,currency,reservesOpen,{reservesOpen=!reservesOpen},{onRecurring(month)},{editor=""}) {
        val fixed=headline.knownReserveMinor-projection.activityReserveMinor
        YList {
            YListRow(word("固定支出","固定費"),Modifier.testTag("budget-reserve-recurring"),value=pendingLabel(currency,fixed,headline.unknownCount,LocalLanguage.current=="ja"),onClick={onRecurring(month)})
            if(projection.activityReserveMinor>0)YListRow(word("活动预留","シーンの確保"),value=money(projection.activityReserveMinor))
        }
    }
    s.provisionalExpenseCount(month).takeIf{it>0}?.let{BudgetEstimateNote(it)}
    if(projection.independentMinor!=0L)Row(Modifier.testTag("independent-budget-note"),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        YText(word("另有不计入预算 ","ほかに予算に含めない支出 ")+money(projection.independentMinor),LocalYohaku.current.type.label,color=LocalYohaku.current.muted)
        YInfo(word("不计入预算","予算に含めない支出"),word("也是真实花掉的钱，只是不占用月预算和分类预算。","実際に使ったお金ですが、月予算とカテゴリ予算には数えません。"))
    }
    if(headline.limitMinor!=null)YButton(word("调整本月预算","この月の予算を変更"),{editor=""},Modifier.testTag("budget-edit-total"),primary=true)
    ThemeSection(word("分类预算","カテゴリ予算"),word("管理分类","カテゴリ管理"),onCategories,info=word("一级分类已经包含它的子分类和未细分的消费，不会重复相加。","親カテゴリには子カテゴリと内訳のない支出が含まれ、二重には数えません。"))
    val roots=s.categories.filter{s.categoryEnabled(it.id)&&it.kind==EntryKind.EXPENSE.name&&it.parentId==null}
    if(roots.isEmpty())YEmpty(word("还没有支出分类","支出カテゴリはまだありません"),onCategories,word("创建分类","カテゴリを作成"))
    val ordered=roots.flatMap{root->listOf(root)+s.categories.filter{it.active&&it.parentId==root.id}}
    BudgetLimitList(ordered.map{c->val p=s.budgetProjection(month,c.id);MonthlyBudgetItem(c.id,c.parentId,c.name,resolveCategoryIcon(c.id,s.categories),p.spentMinor,p.limitMinor)},currency){editor=it}
    editor?.let{scope->key(month,scope){BudgetEditor(s,month,scope.ifEmpty{null},vm){editor=null}}}
}

@Composable private fun BudgetEditor(s:BookSnapshot,month:String,categoryId:String?,vm:AppViewModel,onClose:()->Unit) {
    val currency=Currency.valueOf(s.book.currency)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val review=rememberFormReview(s)
    fun text(minor:Long?)=minor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty()
    fun money(minor:Long)=Money(currency,minor).display()
    var amount by rememberSaveable{mutableStateOf(text(s.budgetLimit(month,categoryId)))}
    GuardFormChanges(amount)
    fun parsed()=amount.takeIf{it.isNotBlank()}?.let{Money.parse(it,currency)}
    val entered=runCatching{parsed()}
    val next=entered.getOrNull().let{limit->s.copy(budgets=s.budgets.filter{it.month!=month||it.scope!=categoryId.orEmpty()}+BudgetEntity(s.book.id,month,categoryId.orEmpty(),categoryId,limit?.minor))}
    val previous=s.budgetLimit(YearMonth.parse(month).minusMonths(1).toString(),categoryId)
    val t=LocalYohaku.current
    YSheet((if(categoryId==null)word("月预算","月予算")else s.path(categoryId))+" · "+trendLabel(month),onClose) {
        YField(word("预算金额","予算額")+" · "+currency.name,amount,{amount=it},numeric=true,placeholder=word("不设预算","予算を設定しない"),inputTag="budget-amount")
        previous?.let{YActionChip(word("上月 ","前月 ")+money(it),text(it)==amount,{amount=text(it)},Modifier.testTag("budget-previous"))}
        if(entered.isSuccess) {
            val before=s.budgetHeadline(month,categoryId);val after=next.budgetHeadline(month,categoryId)
            val none=word("不设预算","予算なし")
            val estimate=if(after.unknownCount>0)word("约 ","約 ")else ""
            fun shown(n:Long?)=n?.let{estimate+money(it)}?:none
            RecordFacts(listOf(word("还能花","使える額") to if(before.leftMinor==after.leftMinor)shown(after.leftMinor)else shown(before.leftMinor)+" → "+shown(after.leftMinor)),total=true)
            categoryId?.let{id->
                val category=s.categories.first{it.id==id};val parent=category.parentId?:id
                val limit=next.budgetLimit(month,parent)
                val children=s.categories.filter{it.parentId==parent&&it.active}.sumOf{next.budgetLimit(month,it.id)?:0L}
                if(limit!=null&&children>limit)YText(word("子分类合计超出 ","子カテゴリの合計が超過 ")+s.path(parent)+" "+money(children-limit),t.type.label,Modifier.testTag("budget-editor-over"),color=t.warm)
            }
        }
        FormChangedNote(review)
        YText(word("之后的月份沿用此金额，除非单独设置","以降の月も、個別に設定しない限りこの金額を使います"),t.type.label,color=t.muted)
        YButton(word("保存","保存"),{var saved=false;vm.execute({if(saved){vm.haptic(Haptic.Done);onClose()}else vm.haptic(Haptic.Warning)}) {
            val limit=parsed()
            saved=review.save({vm.repository.previewBudget(s.book.id,month,categoryId,limit)},{it.snapshot}){vm.repository.commitBudget(it)}
        }},Modifier.testTag("budget-save"),primary=true,enabled=!busy)
        categoryId?.let{id->YLink(word("查看这类消费","このカテゴリの支出を見る"),{
            onClose()
            val range=YearMonth.parse(month)
            vm.openAnalysis.value=AnalysisFilter(range.atDay(1).toString(),range.atEndOfMonth().toString(),id);vm.navigate("analysis")
        },Modifier.testTag("budget-category-records"),arrow=true)}
    }
}

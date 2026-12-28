package com.yohaku.expensetracker.ui.features.command

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.YearMonth

/** Magazine spread, ruled notebook, and a soft keepsake card are separate theme compositions. */
@Composable internal fun MonthlyPanel(tag:String,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    when(t.id) {
        "magazine"->Column(Modifier.fillMaxWidth().testTag(tag).drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),3.dp.toPx())}.padding(top=14.dp,bottom=14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            content()
        }
        "journal"->Column(Modifier.fillMaxWidth().testTag(tag).background(t.surface).drawBehind{val line=30.dp.toPx();var y=line;while(y<size.height){drawLine(t.line,Offset(0f,y),Offset(size.width,y),.5.dp.toPx());y+=line}}.padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            content()
        }
        else->Column(Modifier.fillMaxWidth().testTag(tag).background(t.surface,RoundedCornerShape(24.dp)).border(1.dp,t.line,RoundedCornerShape(24.dp)).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            content()
        }
    }
}

@Composable internal fun MonthlyPlanScreen(s:BookSnapshot,vm:AppViewModel) {
    YPageHeader(pageName("monthly-plan"),info=word("整个账本共用一份。每次提交月度评语时，会把当时的原文一起保存，之后再改不影响过去的评语。","帳簿全体でひとつの計画です。月の振り返りを依頼するたびに当時の原文を保存し、あとで編集しても過去の振り返りは変わりません。"))
    var text by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    var saved by remember(s.book.id){mutableStateOf<String?>(null)}
    LaunchedEffect(s.book.id){
        saved=withContext(Dispatchers.IO){vm.repository.db.monthlyDao().plan(s.book.id)?.text.orEmpty()}
        if(text==null)text=saved
    }
    val changed=saved!=null && text!=saved
    com.yohaku.expensetracker.ui.features.GuardUnsavedChanges(changed)
    val label=word("月度计划","月の計画")
    Column(Modifier.fillMaxWidth().testTag("monthly-plan"),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        text?.let{value->YField(label,value,{text=it.take(20000)},Modifier.testTag("monthly-plan-text"),multiline=true,minLines=5,labelHidden=true,readOnly=s.book.archived,placeholder=word("这个月想把钱花在哪里？","今月は何にお金を使いたいですか？"))}
        if(s.book.archived)YText(word("账本已归档，不能修改","帳簿はアーカイブ済みのため変更できません"),13,color=LocalYohaku.current.warm)
        YButton(word("保存","保存"),{val value=text?:return@YButton;vm.execute(onSuccess={vm.navigate("budget")}){vm.repository.saveMonthlyPlan(s.book.id,value);vm.haptic(Haptic.Done)}},Modifier.fillMaxWidth().testTag("monthly-plan-save"),primary=changed,enabled=!busy&&changed&&!s.book.archived)
        YLink(word("月度评语","月の振り返り"),{vm.navigate("monthly-history")},arrow=true)
    }
}

/** Reviews always cover a calendar month, independently of card billing cycles. */
@Composable internal fun reviewMonthName(month:String):String {
    val value=YearMonth.parse(month)
    val year=if(value.year==YearMonth.now().year)"" else word("${value.year} 年 ","${value.year}年")
    return year+word("${value.monthValue} 月","${value.monthValue}月")
}

@Composable internal fun MonthlySubmitScreen(s:BookSnapshot,vm:AppViewModel) {
    val cloud=vm.cloud?:return
    val selected by vm.monthlyReviewMonth.collectAsStateWithLifecycle()
    val month=selected?:YearMonth.now(vm.repository.clock).minusMonths(1).toString()
    val name=reviewMonthName(month)
    YPageHeader(word("${name}评语","${name}の振り返り"))
    var bundle by remember(s.book.id,month){mutableStateOf<MonthlyReviewBundle?>(null)}
    var submitted by remember(s.book.id,month){mutableStateOf<MonthlyReviewEntity?>(null)}
    var error by remember(s.book.id,month){mutableStateOf<String?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(s.book.id,month) {
        try {
            val ready=withContext(Dispatchers.IO){vm.repository.db.monthlyDao().review(s.book.id,month) to vm.repository.monthlyReviewBundle(s.book.id,month,vm.preferences)}
            submitted=ready.first;bundle=ready.second
        }
        catch(e:CancellationException){throw e}catch(e:Exception){error=e.message}
    }
    error?.let{YText(localizedCommand(it),13,color=LocalYohaku.current.warm)}
    val ready=bundle
    if(ready==null){if(error==null)YProgress();return}
    Column(Modifier.fillMaxWidth().testTag("monthly-submit"),verticalArrangement=Arrangement.spacedBy(18.dp)) {
        MonthlySummaryCard(ready.summary)
        MonthlyUpload(ready)
    }
    val title=word("${name}评语","${name}の振り返り")
    val request=word("请按所附月度汇总、月度计划与账本结构，评估本月情况。评语写入 message，可选建议写入 steps，不得代替用户声明事实。请用中文回复。","添付の月次集計・計画・帳簿構成から今月を振り返ってください。コメントは message、任意の提案は steps に記載し、利用者の事実確認を代行しないでください。日本語で回答してください。")
    val connected=cloudReady(vm)
    var connecting by rememberSaveable(s.book.id,month){mutableStateOf(false)}
    if(connecting)CloudConnectSheet(vm,cloud,{connecting=false},{connecting=false})
    PageDock("monthly-dock") {
        val sent=submitted
        if(sent!=null)YButton(word("查看进度","進捗を見る"),{sent.planId?.let(vm::openCommandPlan)?:vm.openCloudTask(sent.localId)},Modifier.fillMaxWidth().testTag("monthly-submit-progress"),primary=true)
        else if(!connected)YButton(word("连接云端","クラウドに接続"),{connecting=true},Modifier.fillMaxWidth().testTag("monthly-connect"),primary=true,enabled=!busy)
        else YButton(word("提交 ${name}评语","${name}の振り返りを依頼"),{vm.execute(onSuccess={vm.navigate("monthly-history")}){cloud.prepareCommandTask(s.book.id,emptyList(),title,request,CommandExportBundle(ready.context,null),ready);vm.haptic(Haptic.Done)}},Modifier.fillMaxWidth().testTag("monthly-submit-confirm"),primary=true,enabled=!busy)
    }
}

/** The month in two figures and one bar; the assistant sees the same ones. */
@Composable private fun MonthlySummaryCard(summary:MonthlySummary) {
    val t=LocalYohaku.current
    val budget=summary.budgets.first()
    Column(Modifier.fillMaxWidth().testTag("monthly-summary"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            listOf(word("收入","収入") to summary.incomeMinor,word("净消费","純支出") to summary.expenseMinor).forEach{(label,value)->Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                YText(label,12,color=t.muted);YText(monthlyAmount(summary.currency,value),24,number=true,lineHeightMultiplier=1.3f)
            }}
        }
        budget.limitMinor?.let{limit->
            YProgress(fraction=if(limit>0)(budget.spentMinor.toFloat()/limit).coerceIn(0f,1f)else 1f)
            YText(word("月预算 ","月予算 ")+monthlyAmount(summary.currency,limit)+word(" · 已用 ","・使用済み ")+monthlyAmount(summary.currency,budget.spentMinor),13,color=if(budget.spentMinor>limit)t.warm else t.ink)
        }
        if(summary.provisionalExpenseCount>0)YText(word("${summary.provisionalExpenseCount} 笔消费金额还没确认","支出 ${summary.provisionalExpenseCount} 件は金額の確定待ちです"),13,color=t.warm)
        if(summary.monthlyPlan.isNotBlank())YText(word("月度计划：","月の計画：")+summary.monthlyPlan,13,maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable private fun monthlyAmount(currency:String,value:Long?)=value?.let{Money(Currency.valueOf(currency),it).display()}?:word("未设置","未設定")

/** Everything that leaves the phone, each group open to inspection. */
@Composable private fun MonthlyUpload(bundle:MonthlyReviewBundle) {
    val s=bundle.summary
    var open by rememberSaveable{mutableStateOf("")}
    fun toggle(key:String){open=if(open==key)"" else key}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalArrangement=Arrangement.spacedBy(6.dp)) {
            YText(word("将上传","送信内容"),17,Modifier.align(Alignment.CenterVertically).padding(end=10.dp))
            YStatusTag(word("不含具体交易、图片和文件","個別の取引・画像・ファイルは含みません"),Modifier.align(Alignment.CenterVertically).testTag("monthly-no-records"))
        }
        val categories=word("分类与预算","カテゴリと予算")
        YDisclosure(categories,open=="categories",{toggle("categories")},Modifier.testTag("monthly-upload-categories"),summary=word("${s.categories.size+s.budgets.size} 项","${s.categories.size+s.budgets.size} 件"),toggleTag="monthly-toggle-categories",
            info=word("按账本币种汇总。退款算回原消费的月份，手续费算在发生当天。预算不包含独立活动和标记为不计入预算的支出。","基準通貨で集計します。返金は購入月に戻し、手数料は発生日に計上します。予算には独立シーンと「予算に含めない」支出を含みません。")) {
            YList {
                s.categories.forEach{row->YListRow(if(row.id==null)localizedCommand(row.name)else row.name,value=monthlyAmount(s.currency,row.amountMinor),note=if(row.kind=="INCOME")word("收入","収入")else word("支出","支出"))}
                s.budgets.forEach{b->YListRow(if(b.categoryId==null)localizedCommand(b.name)else b.name+word(" 预算"," の予算"),value=monthlyAmount(s.currency,b.limitMinor),
                    note=word("已用 ","使用済み ")+monthlyAmount(s.currency,b.spentMinor)+word(" · 剩余 ","・残額 ")+monthlyAmount(s.currency,b.remainingMinor)) {
                    b.limitMinor?.takeIf{it>0}?.let{limit->YProgress(fraction=(b.spentMinor.toFloat()/limit).coerceIn(0f,1f))}
                }}
            }
        }
        YDisclosure(word("账户变化","口座の変動"),open=="accounts",{toggle("accounts")},Modifier.testTag("monthly-upload-accounts"),summary=word("${s.accounts.size} 个","${s.accounts.size} 件"),toggleTag="monthly-toggle-accounts",
            info=word("按各账户币种和已确认的入账日期计算。当月开立的账户，变化里包含期初资金。","各口座の通貨と確定した計上日で計算します。月中に開設した口座の変動には期首資金を含みます。")) {
            val absent=word("尚未开立","未開設")
            YList {s.accounts.forEach{a->
                YListRow(a.name) {
                    a.changeMinor?.let{change->
                        val delta=(if(change>0)"+" else "")+monthlyAmount(a.currency,change)
                        YText(word("本月变化 ","当月の変動 ")+delta,13,color=LocalYohaku.current.accent)
                    }
                    Row(Modifier.fillMaxWidth().testTag("monthly-balances-${a.id}"),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        listOf("月初" to a.beforeMinor,"月末" to a.afterMinor).forEach{(label,amount)->
                            Column(Modifier.weight(1f)){
                                YText(label,12,color=LocalYohaku.current.muted)
                                YText(amount?.let{monthlyAmount(a.currency,it)}?:absent,15,number=amount!=null)
                            }
                        }
                    }
                }
            }}
        }
        YDisclosure(word("账本结构（含当前余额）","帳簿の構成（現在の残高を含む）"),open=="structure",{toggle("structure")},Modifier.testTag("monthly-upload-structure"),summary=word("${bundle.context.items.size} 项","${bundle.context.items.size} 件"),toggleTag="monthly-toggle-structure",
            info=word("包含账户余额、分类、商户与地点、朋友、模板、预算、固定支出、计算规则与计划、额度、活动、偏好、CSV 导入概要和月度计划。不含连接配置、草稿和过去的评语。","口座残高、カテゴリ、お店と場所、友人、テンプレート、予算、固定費、計算条件と返済プラン、利用枠、シーン、設定、CSV取込の概要、月の計画を含みます。接続設定・下書き・過去の振り返りは含みません。")) {
            bundle.context.items.forEach{item->
                val name=when(item.kind){"preference"->localizedCommand(monthlyPreferenceName(item.name));"financial_rule"->word("计算规则","計算条件");"financial_bill"->word("第 ${item.name} 期付款","${item.name} 回目の支払");"rule_validation","financial_arrangement","contract_plan","credit_limit_recovery","credit_limit_observation","activity_budget","analysis_preferences","monthly_plan"->localizedCommand(item.name);else->item.name}
                YText(name,12)
            }
        }
    }
}

// Preference keys are protocol identifiers, never display them as labels.
private fun monthlyPreferenceName(key:String)=when(key){"scanAutoCapture"->"小票自动拍摄 / レシートの自動撮影";"scanAutoProcess"->"小票自动裁剪 / レシートの自動切り抜き";"activeBook"->"当前账本 / 現在の帳簿";"reminders"->"提醒设置 / 通知設定";"automaticRates"->"自动汇率 / 自動レート";"photoOriginal"->"照片保存 / 写真保存";"haptics"->"触感反馈 / 触覚フィードバック";"location"->"定位 / 位置情報";else->"偏好 / 設定"}

@Composable internal fun MonthlyHistoryScreen(s:BookSnapshot,vm:AppViewModel) {
    YPageHeader(pageName("monthly-history"),action={YLink(word("月度计划","月の計画"),{vm.navigate("monthly-plan")},Modifier.testTag("monthly-open-plan"))})
    val cloud=vm.cloud?:return
    val history by remember(s.book.id){vm.repository.db.monthlyDao().history(s.book.id)}.collectAsStateWithLifecycle(null)
    val plans by remember(s.book.id){cloud.commands.history(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val reviews=history?:return
    val first=YearMonth.parse(s.book.startDate.take(7))
    val months=generateSequence(YearMonth.now(vm.repository.clock).minusMonths(1)){it.minusMonths(1)}.takeWhile{it>=first}.map{it.toString()}.toList()
    if(months.isEmpty())YEmpty(word("第一个月结束后，可以在这里请云端写评语","最初の月が終わると、ここで振り返りを依頼できます"))
    var all by rememberSaveable(s.book.id){mutableStateOf(false)}
    // A long ledger has many months nobody asked about; the recent year is enough until more is wanted.
    val shown=if(all)months else months.filterIndexed{index,month->index<12||reviews.any{it.month==month}}
    Column(Modifier.fillMaxWidth().testTag("monthly-history"),verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="objects")12.dp else 4.dp)) {
        shown.forEach{month->key(month) {
            val review=reviews.find{it.month==month}
            val row=review?.planId?.let{id->plans.firstOrNull{it.planId==id}}
            val plan=remember(row?.planJson){row?.let{readCommandDocument<CommandPlan>(it.planJson)}}
            MonthlyRow(month,review!=null,plan,monthlySuggestionStatus(row,plan),onAsk={vm.openMonthlyReview(month)}) {
                if(row!=null)vm.openCommandPlan(row.planId)else review?.let{vm.openCloudTask(it.localId)}
            }
        }}
        if(shown.size<months.size)YLink(word("更早的 ${months.size-shown.size} 个月","以前の ${months.size-shown.size} か月"),{all=true},Modifier.testTag("monthly-earlier"))
    }
}

/** One month of the timeline: its review in three lines, or the button that asks for one. */
@Composable private fun MonthlyRow(month:String,submitted:Boolean,plan:CommandPlan?,status:String,onAsk:()->Unit,onOpen:()->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(vertical=14.dp)
        "journal"->Modifier.drawBehind{drawLine(t.warm.copy(alpha=.45f),Offset(4.dp.toPx(),0f),Offset(4.dp.toPx(),size.height),1.dp.toPx());drawCircle(t.warm,4.dp.toPx(),Offset(4.dp.toPx(),24.dp.toPx()))}.padding(start=20.dp,top=12.dp,bottom=12.dp)
        else->Modifier.background(t.surface,RoundedCornerShape(18.dp)).border(1.dp,Color(0xffebdcc1),RoundedCornerShape(18.dp)).padding(15.dp)
    }
    Row(Modifier.fillMaxWidth().testTag("monthly-history-$month").then(if(submitted)Modifier.clickable(role=Role.Button,onClick=onOpen)else Modifier).then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            YText(reviewMonthName(month),if(t.id=="journal")19 else 17,bold=t.id=="objects")
            if(plan!=null&&plan.message.isNotBlank())YText(plan.message,14,maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,lineHeightMultiplier=1.6f)
            if(submitted)YText(status,12,color=t.muted)
        }
        if(submitted)YMark("next",Modifier.size(14.dp),t.muted)
        else YButton(word("生成评语","振り返りを依頼"),onAsk,Modifier.testTag("monthly-ask-$month"),compact=true)
    }
}

/** The review itself on the plan page, with the plan the month was judged by. */
@Composable internal fun MonthlyReviewNote(plan:CommandPlan?,review:MonthlyReviewEntity) {
    val saved=remember(review.snapshotJson){readCommandDocument<MonthlyReviewBundle>(review.snapshotJson)}
    var open by rememberSaveable{mutableStateOf(false)}
    MonthlyPanel("monthly-review") {
        plan?.let{YText(it.message,15,lineHeightMultiplier=1.7f);it.questions.forEach{q->YText("• $q",13)}}
        if(saved.summary.monthlyPlan.isNotBlank())YDisclosure(word("当时的月度计划","送信時の月の計画"),open,{open=!open},toggleTag="monthly-review-plan"){YText(saved.summary.monthlyPlan,13)}
    }
}

@Composable internal fun MonthlySuggestions(row:CommandPlanEntity,plan:CommandPlan,busy:Boolean,onPreview:()->Unit) {
    val open=row.status in listOf("PENDING","FAILED")
    CommandSection(word("${plan.steps.size} 条建议","提案 ${plan.steps.size} 件"),"monthly-suggestions") {
        plan.steps.forEachIndexed{index,step->YText("${index+1}. "+commandName(step.command),14)}
        if(open)YButton(word("看看会改什么","変わる内容を見る"),onPreview,Modifier.fillMaxWidth().testTag("monthly-preview-suggestions"),primary=true,enabled=!busy)
        else YText(monthlySuggestionStatus(row,plan),13,color=LocalYohaku.current.muted)
    }
}

@Composable internal fun monthlySuggestionStatus(row:CommandPlanEntity?,plan:CommandPlan?):String=when {
    plan==null->word("等待云端写评语","クラウドの振り返り待ち")
    plan.steps.isEmpty()->word("只有评语","コメントのみ")
    row?.status=="UNDONE"->word("建议执行后已撤销","提案は実行後に取消済み")
    row?.status=="EXECUTED"->word("建议已执行","提案を実行済み")
    row?.status=="REJECTED"->word("没有采用建议","提案は採用せず")
    else->word("${plan.steps.size} 条建议待看","提案 ${plan.steps.size} 件が未確認")
}

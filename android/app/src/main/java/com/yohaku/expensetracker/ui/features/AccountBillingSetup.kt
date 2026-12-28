package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import com.yohaku.expensetracker.data.command.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.encodeToString

internal enum class RestDay { NONE,WEEKEND,BANK }
internal fun BillingRule.restDay()=when {
    shiftHolidays==true->RestDay.BANK
    shiftWeekend==true->RestDay.WEEKEND
    shiftWeekend==false->RestDay.NONE
    else->null
}
/** Both stored fields are always written: later calculations read each of them on its own. */
internal fun BillingRule.with(rest:RestDay)=copy(shiftWeekend=rest!=RestDay.NONE,shiftHolidays=rest==RestDay.BANK)
@Composable private fun RestDay.label()=when(this) {
    RestDay.NONE->word("不顺延","そのまま")
    RestDay.WEEKEND->word("周末顺延到周一","土日は月曜に繰り下げ")
    RestDay.BANK->word("顺延到下个银行营业日","翌銀行営業日に繰り下げ")
}
@Composable private fun billingDay(day:Int)=if(day==31)word("月末","月末")else word("$day 日","${day}日")
@Composable private fun billingMonth(offset:Int)=when(offset) {
    0->word("当月","当月")
    1->word("次月","翌月")
    2->word("再下月","翌々月")
    else->word("$offset 个月后","$offset か月後")
}

/** Closing and payment days are always written this way, wherever they appear. */
@Composable internal fun billingSummary(billing:BillingRule?):String? {
    if(billing?.closingDay==null||billing.paymentDay==null||billing.paymentMonthOffset==null)return null
    return billingDaysText(billing)
}

/** The parts filled in so far, each kept on one line: "每月 25 日结账，次月 10 日扣款". */
@Composable internal fun billingDaysText(billing:BillingRule):String? {
    // "毎月末", "翌月末": the month before it already says 月. The Chinese date takes a space only before a figure.
    @Composable fun day(month:String,value:Int)=if(value!=31)month+(if(month.isEmpty())"" else word(" ",""))+billingDay(value)
        else month+if(month.endsWith("月"))word("月末","末")else billingDay(value)
    val closing=billing.closingDay?.let{day(word("每月","毎月"),it)+word("结账","締め")}
    val payment=billing.paymentDay?.let{day(billing.paymentMonthOffset?.let{offset->billingMonth(offset)}.orEmpty(),it)+word("扣款","引落")}
    return listOfNotNull(closing,payment).map(::keepTogether).takeIf{it.isNotEmpty()}?.joinToString(word("，","・"))
}

/** The sentence itself is the form: tap a blank to choose its day or month. */
@Composable private fun BillingSentence(billing:BillingRule,targets:FormTargets,onChange:((BillingRule)->BillingRule)->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    var open by rememberSaveable{mutableStateOf<String?>(null)}
    @Composable fun blank(id:String,value:String?,name:String,target:String) {
        val shape=RoundedCornerShape(if(objects)10.dp else 0.dp)
        val active=open==id
        val frame=if(objects)Modifier.background(Color(0xfff4ead8),shape).border(if(active)2.dp else 1.dp,if(active)Color(0xffb97550)else Color(0xffe5d0b0),shape)
            else Modifier.drawBehind{
                if(active)drawRect(if(journal)Color(0x55dce2d2)else t.soft)
                drawLine(if(active)t.warm else t.ink,Offset(0f,size.height),Offset(size.width,size.height),(if(active)2 else 1).dp.toPx(),pathEffect=if(journal)PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))else null)
            }
        Box(targets.at(target).testTag("billing-$id").semantics{contentDescription=name+" "+value.orEmpty()}.clickable(role=Role.Button){open=if(active)null else id}.defaultMinSize(minWidth=52.dp,minHeight=44.dp).then(frame).padding(horizontal=10.dp),contentAlignment=Alignment.Center) {
            YText(value?:word("选择","選択"),17,color=if(value==null)t.accent else t.ink,number=value!=null)
        }
    }
    @Composable fun words(text:String)=Box(Modifier.heightIn(min=44.dp),contentAlignment=Alignment.Center){YText(text,16)}
    FlowRow(Modifier.fillMaxWidth().testTag("billing-sentence"),horizontalArrangement=Arrangement.spacedBy(7.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
        words(word("每月","毎月"));blank("closing",billing.closingDay?.let{billingDay(it)},word("结账日","締日"),"billing.closingDay");words(word("结账，","締め・"))
        blank("month",billing.paymentMonthOffset?.let{billingMonth(it)},word("扣款月","引落月"),"billing.paymentMonthOffset");blank("payment",billing.paymentDay?.let{billingDay(it)},word("扣款日","引落日"),"billing.paymentDay");words(word("扣款","引落"))
    }
    when(open) {
        "month"->YSegments((0..2).map{it to billingMonth(it)}+listOfNotNull(billing.paymentMonthOffset?.takeIf{it>2}?.let{it to billingMonth(it)}),billing.paymentMonthOffset?:-1,{onChange{rule->rule.copy(paymentMonthOffset=it)};open=null},tag="billing-month",onReselect={open=null})
        "closing","payment"->{
            val closing=open=="closing"
            DayOfMonthGrid(if(closing)billing.closingDay else billing.paymentDay,if(closing)"billing-closing-day"else "billing-payment-day"){day->
                onChange{rule->if(closing)rule.copy(closingDay=day)else rule.copy(paymentDay=day)};open=null
            }
        }
    }
}

/** 1–31, where 31 is the end of every month. */
@Composable private fun DayOfMonthGrid(selected:Int?,tag:String,onPick:(Int)->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(if(objects)16.dp else 0.dp)
    val frame=when {
        objects->Modifier.background(Color(0xfffff9ed),shape).border(1.dp,Color(0xffe5d0b0),shape)
        journal->Modifier.background(Color(0xfffff8e4)).drawBehind{drawRect(Color(0xffb6b39a),style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))))}
        else->Modifier.border(1.dp,t.ink)
    }
    Column(Modifier.fillMaxWidth().then(frame).padding(8.dp).selectableGroup()) {
        (1..31).chunked(7).forEach{week->Row(Modifier.fillMaxWidth()) {
            week.forEach{day->
                val chosen=day==selected
                val mark=when {
                    !chosen->Modifier
                    objects->Modifier.background(Color(0xffb37b50),RoundedCornerShape(10.dp))
                    journal->Modifier.drawBehind{drawOval(t.warm,style=Stroke(1.5.dp.toPx()))}
                    else->Modifier.background(t.ink)
                }
                Box(Modifier.weight(if(day==31)2f else 1f).height(42.dp).testTag("$tag-$day").selectable(chosen,role=Role.RadioButton){onPick(day)}.padding(3.dp).then(mark),contentAlignment=Alignment.Center) {
                    YText(if(day==31)word("月末","月末")else day.toString(),14,color=if(chosen&&!journal)t.surface else t.ink,number=day<31)
                }
            }
            if(week.size<7)Spacer(Modifier.weight((6-week.size).toFloat()))
        }}
    }
}

/** An account's own billing days are saved only once they are complete; each gap points at its field in [BaseBillingFields]. */
@Composable private fun billingGaps(billing:BillingRule)=billing.issues().map{issue->when(issue) {
    "billing.closingDay"->FormGap(issue,word("结账日","締日"))
    "billing.closingBoundary"->FormGap(issue,word("结账日当天的消费","締日当日の利用"))
    "billing.paymentMonthOffset"->FormGap(issue,word("扣款月","引落月"))
    "billing.paymentDay"->FormGap(issue,word("扣款日","引落日"))
    "billing.paymentAccount"->FormGap(issue,word("付款账户","引落口座"))
    else->FormGap("billing.paymentDay",word("不早于结账日的扣款日","締日以降の引落日"))
}}

@Composable private fun BaseBillingFields(s:BookSnapshot,date:String,billing:BillingRule,targets:FormTargets,onChange:((BillingRule)->BillingRule)->Unit) {
    BillingSentence(billing,targets,onChange)
    YToggle(word("结账日当天的消费算本期","締日当日の利用を今回に含める"),billing.closingDayInCurrentBill==true,{onChange{rule->rule.copy(closingDayInCurrentBill=it)}},targets.at("billing.closingBoundary"))
    val rest=billing.restDay()
    YSelect(word("扣款日遇休息日","引落日が休業日のとき"),rest,listOfNotNull(if(rest==null)null to word("选择","選択")else null)+RestDay.entries.map{it as RestDay? to it.label()},
        {it?.let{r->onChange{rule->rule.with(r)}}},Modifier.testTag("billing-rest-day"),info=word("银行营业日按日本的周末和节假日计算。","銀行営業日は日本の土日・祝日で計算します。"))
    YSelect(word("付款账户","引落口座"),billing.paymentAccountId,listOf(null to word("选择账户","口座を選択"))+
        s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to it.name},{onChange{rule->rule.copy(paymentAccountId=it)}},targets.at("billing.paymentAccount"))
    BillingExample(billing,date)
}

private enum class OpeningPlan { LATER,FIRST_BILL,REVOLVING }

@Composable internal fun AccountBillingSetup(s:BookSnapshot,vm:AppViewModel,name:String,type:AccountType,currency:Currency,
    opening:String,date:String,cardDefault:String?,reminder:Boolean?,accountGaps:List<FormGap>,targets:FormTargets,onSaved:(String)->Unit) {
    var openPool by rememberSaveable { mutableStateOf<String?>(null) }
    val target=openPool
    if(target!=null) {
        val graph by vm.financialState.collectAsStateWithLifecycle()
        val account=s.accounts.firstOrNull{it.id==target}
        graph?.takeIf{it.book.id==s.book.id && account!=null}?.let{
            FinancialPoolEditor(s,requireNotNull(account),it,null,vm,{onSaved(target)})
        }
        return
    }
    val json=vm.repository.json
    var shared by rememberSaveable{mutableStateOf(false)}
    var raw by rememberSaveable{mutableStateOf(json.encodeToString(BillingRule(closingDayInCurrentBill=true,paymentMonthOffset=1,shiftWeekend=false,shiftHolidays=false)))}
    val base=json.decodeFromString<BillingRule>(raw)
    var limit by rememberSaveable{mutableStateOf("")}
    var amount by rememberSaveable{mutableStateOf("")}
    var pay by rememberSaveable(date){mutableStateOf(date)}
    var openingPlan by rememberSaveable{mutableStateOf(OpeningPlan.LATER)}
    val guidePool=openingPlan==OpeningPlan.REVOLVING
    val first=openingPlan==OpeningPlan.FIRST_BILL
    var picker by remember{mutableStateOf<YDateSelection?>(null)}
    var modes by rememberSaveable{mutableStateOf(emptyList<String>())}
    var definitions by rememberSaveable{mutableStateOf("{}")}
    val drafts=json.decodeFromString<Map<String,FinancialRuleDraft>>(definitions)
    val zone=currency.billingZone
    fun modeDraft(mode:FinanceMode,from:Map<String,FinancialRuleDraft> = drafts)=(from[mode.name]?:newRuleDraft(mode,date,zone)).with("effective",date).with("zone",zone)
    val cards=type==AccountType.CREDIT
    val selected=if(!shared)emptyList() else modes.map{FinanceMode.valueOf(it)}
    var openingMode by rememberSaveable(type){mutableStateOf(if(cards)FinanceMode.SINGLE else FinanceMode.CREDIT_LINE)}
    val hasOpening=opening.toBigDecimalOrNull()?.signum()==1
    GuardFormChanges(shared.toString(),raw,limit,amount,pay,openingPlan.name,modes.toString(),definitions,openingMode.name)
    val combined=guidePool&&hasOpening || shared || cards&&limit.isNotBlank() || first&&hasOpening
    var review by remember(name,type,currency,opening,date,cardDefault,reminder,shared,raw,limit,amount,pay,first,modes,definitions,openingMode,guidePool){mutableStateOf<AccountInitializationReview?>(null)}
    var checks by remember(review){mutableStateOf(emptySet<String>())}
    val gaps=accountGaps+(if(shared)billingGaps(base)else emptyList())+buildList {
        for(mode in selected){
            val label=financeLabel(mode.name)
            modeDraft(mode).missingPaymentTiers(currency).forEach{add(FormGap("mode-${mode.name}",label+" · "+paymentTierGap(it)))}
        }
        if(first&&hasOpening&&(amount.minorOrNull(currency)?:0)<=0)add(FormGap("amount",word("下次账单金额","次回の請求額")))
    }
    val required=review?.model?.requirements.orEmpty().filter{it.kind!=ConfirmationKind.INFORMATION}
    var busy by remember{mutableStateOf(false)}
    fun submit() {
        val current=review
        busy=true
        var saved:String?=null
        vm.execute(onSuccess={saved?.let{if(guidePool&&hasOpening)openPool=it else onSaved(it)}},onComplete={busy=false}){
            if(current!=null)try { saved=vm.commands.commitInitialization(current,checks) }
            catch(stale:CommandRepreviewRequired){review=null;throw stale}
            else {
                val input=AccountInitialization(s.book.id,name,type,Money.parseSigned(opening,currency),date,cardDefault,reminder,
                    base.takeIf{shared},selected.map{modeDraft(it)},limit.takeIf{cards&&it.isNotBlank()}?.let{Money.parse(it,currency).minor},
                    if(first&&hasOpening)KnownBillInput(pay,Money.parse(amount,currency).minor,paymentAccountId=base.paymentAccountId.takeIf{shared})else null,
                    openingMode)
                if(combined)review=vm.commands.previewInitialization(input)
                else saved=vm.repository.saveAccount(input.book,name,type,currency,input.opening,date,defaultCardPayment=cardDefault,statementReminderEnabled=reminder)
            }
        }
    }
    val editMode=targets.returnToField{review=null}
    review?.let{r->
        FinancialFlow(word("核对新账户","新しい口座を確認"),1,{review=null},{review=null},actions={
            YButton(word("添加账户","口座を追加"),{submit()},Modifier.fillMaxWidth().testTag("account-save-button"),primary=true,enabled=!busy&&required.all{it.key in checks})
        }) {
            val v=r.input
            val rest=v.base?.restDay()?.label()
            RecordFacts(buildList {
                add(word("账户","口座") to v.name)
                add((if(type.debt)word("开始记账时的欠款","記録開始時の借入残高")else word("开始记账时的余额","記録開始時の残高")) to v.opening.display())
                v.cardDefault?.let{add(word("默认付款方式","既定の支払方法") to cardPaymentLabel(it))}
                v.totalLimit?.let{add(word("总额度","総利用枠") to Money(currency,it).display())}
                billingSummary(v.base)?.let{add(word("账单日与扣款日","締日と引落日") to it)}
                rest?.let{add(word("扣款日遇休息日","引落日が休業日のとき") to it)}
                v.base?.paymentAccountId?.let{id->add(word("付款账户","引落口座") to s.accounts.firstOrNull{it.id==id}?.name.orEmpty())}
                v.firstBill?.let{add(word("下次账单","次回の請求") to md(it.date)+" · "+Money(currency,it.totalMinor).display())}
                if(guidePool&&hasOpening)add(word("期初欠款","期首残債") to word("保存后设置循环还款","保存後にリボを設定"))
            })
            for(draft in v.modes) {
                val rule=draft.build(s.book.id,"",currency).copy(billing=v.base)
                YText(financeLabel(rule.mode.name),14)
                FinancialReadiness(rule.readiness()){ {editMode("mode-${rule.mode.name}")} }
                if(rule.mode!=FinanceMode.SINGLE) FinancialFullDetails(tag="new-card-"+rule.mode.name,title=word("计算条件","計算条件")){
                    FinancialRuleFacts(rule,s,currency=currency)
                }
            }
            for(item in required)YToggle(word(item.zh,item.ja),item.key in checks,{checks=if(it)checks+item.key else checks-item.key})
        }
        return
    }
    Column(Modifier.fillMaxWidth().testTag("account-billing-setup"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(cards)YField(word("总额度（选填）","総利用枠（任意）")+" · "+currency.name,limit,{limit=it},numeric=true)
        YToggle(word("设置账单日与扣款日","締日と引落日を設定"),shared,{shared=it},Modifier.testTag("account-base-toggle"))
        if(shared) {
            BaseBillingFields(s,date,base,targets){raw=json.edited(raw,it)}
            YText(word("也用于","適用する支払方式"),14)
            val available=if(cards)listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)else listOf(FinanceMode.CREDIT_LINE)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                for(mode in available)YToggleChip(financeLabel(mode.name),mode in selected,{modes=if(mode.name in modes)modes-mode.name else modes+mode.name},Modifier.testTag("billing-mode-${mode.name}"))
            }
            for(mode in available)if(mode in selected && mode!=FinanceMode.SINGLE) {
                YText(financeLabel(mode.name),14,targets.at("mode-${mode.name}"),bold=true)
                ModeBusinessFields(mode,modeDraft(mode),currency){k,v->definitions=json.edited<Map<String,FinancialRuleDraft>>(definitions){it+(mode.name to modeDraft(mode,it).with(k,v))}}
            }
        }
        if(hasOpening) {
            YText(word("期初欠款如何还","期首残債の返し方"),14)
            Column(Modifier.selectableGroup()) {
                listOf(OpeningPlan.LATER to word("稍后安排","あとで設定"),OpeningPlan.FIRST_BILL to word("已知下次账单","次回の請求が分かっている"),OpeningPlan.REVOLVING to word("循环还款","リボで返済")).forEach{(plan,label)->
                    YRadioRow(label,openingPlan==plan,{openingPlan=plan},Modifier.testTag("opening-plan-$plan"))
                }
            }
            if(first) {
                val modesForBill=if(cards)listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)else listOf(FinanceMode.CREDIT_LINE,FinanceMode.FIXED_LOAN)
                YSelect(word("付款方式","支払方式"),openingMode,modesForBill.map{it to financeLabel(it.name)},{openingMode=it})
                YField(word("下次账单金额","次回の請求額")+" · "+currency.name,amount,{amount=it},targets.at("amount"),numeric=true,info=word("这是上面欠款的一部分，不会再加一份欠款。","上の残債の一部です。残債が増えることはありません。"))
                YDateFields(listOf(YDateField("pay",word("扣款日","引落日"),pay,upcoming=true)),picker,{picker=it},{_,v->pay=v})
            }
        }
        FormGapHint(gaps,targets)
        YButton(if(combined)word("预览","確認へ進む")else word("保存账户","口座を保存"),{submit()},Modifier.fillMaxWidth().testTag("account-save-button"),primary=true,enabled=!busy&&gaps.isEmpty())
    }
}

@Composable internal fun paymentTierGap(key:String)=when(key) {
    "rateTiers"->word("每档比例","各区分の割合")
    "roundUnit"->word("取整单位","丸め単位")
    "paymentRound"->word("月还取整","月額の端数処理")
    "allowedDays"->word("可以选哪天扣款","選べる返済日")
    "ruleSource"->word("依据","根拠")
    else->word("每档金额","各区分の金額")
}

/** What each payment method currently follows, with the change behind it. */
@Composable internal fun AccountBaseVersions(s:BookSnapshot,account:AccountEntity,graph:FinancialGraph,vm:AppViewModel) {
    val t=LocalYohaku.current
    var editing by rememberSaveable(account.id){mutableStateOf(false)}
    val today=java.time.LocalDate.now(vm.repository.clock).toString()
    val current=graph.storedRules.billingBase(account.id,today)
    val title=word("账单日与扣款日","締日と引落日")
    Panel(Modifier.testTag("billing-base")) {
        val now=current?.definition()?.billing
        YText(title,18)
        YText(billingSummary(now)?:word("未设置","未設定"),t.type.body,color=if(now==null)t.muted else t.ink)
        if(now!=null)YText(listOfNotNull(s.accounts.firstOrNull{it.id==now.paymentAccountId}?.name,now.restDay()?.takeIf{it!=RestDay.NONE}?.label()).joinToString(" · "),t.type.label,color=t.muted)
        YButton(if(now==null)word("设置","設定する")else word("修改","変更"),{editing=true},Modifier.testTag("billing-base-edit"))
    }
    if(!editing)return
    var date by rememberSaveable{mutableStateOf(today)}
    var calendar by remember{mutableStateOf<YDateSelection?>(null)}
    var raw by rememberSaveable{mutableStateOf(vm.repository.json.encodeToString(current?.definition()?.billing?:BillingRule(closingDayInCurrentBill=true,paymentMonthOffset=1,shiftWeekend=false,shiftHolidays=false)))}
    val billing=vm.repository.json.decodeFromString<BillingRule>(raw)
    var selected by rememberSaveable{mutableStateOf(emptyList<String>())}
    var review by remember(raw,date,selected){mutableStateOf<LocalFinanceReview<FinancialRuleVersion>?>(null)}
    var checks by remember(review){mutableStateOf(emptySet<String>())}
    var busy by remember{mutableStateOf(false)}
    val targets=remember{FormTargets()}
    val gaps=billingGaps(billing)
    val r=review
    fun submit() {
        busy=true
        vm.execute(onComplete={busy=false}){
            if(r==null){
                val mode=if(account.type==AccountType.CREDIT.name)FinanceMode.SINGLE else FinanceMode.CREDIT_LINE
                val base=FinancialRuleVersion("",s.book.id,account.id,mode,date,
                    com.yohaku.expensetracker.domain.model.Currency.valueOf(account.currency).billingZone,billing=billing,billingBaseOnly=true)
                val definitions=selected.map { name->
                    graph.storedRules.cardRule(account.id,date,name)?.definition()
                        ?:newRuleDraft(FinanceMode.valueOf(name),date,base.zoneId).build(s.book.id,account.id,Currency.valueOf(account.currency))
                }
                review=vm.commands.previewLocalFinance(base,s.book.id,account.name,billingRevisionSteps(base,definitions))
            }else{
                try { vm.commands.commitLocalFinance(r,checks) }catch(stale:CommandRepreviewRequired){review=null;throw stale}
                editing=false
            }
        }
    }
    FinancialFlow(title,if(r==null)0 else 1,{editing=false},{review=null},actions={
        if(r==null)FormGapHint(gaps,targets)
        YButton(if(r==null)word("预览","確認へ進む")else word("保存","保存"),{submit()},Modifier.fillMaxWidth().testTag("billing-base-save"),primary=true,
            enabled=!busy&&(r!=null||gaps.isEmpty())&&r?.model?.requirements.orEmpty().all{it.kind==ConfirmationKind.INFORMATION||it.key in checks})
    }) {
        if(r!=null) {
            for(step in r.model.steps)com.yohaku.expensetracker.ui.features.command.StepSummary(step,s,r.model)
            for(item in r.model.requirements.filter{it.kind!=ConfirmationKind.INFORMATION})
                YToggle(word(item.zh,item.ja),item.key in checks,{yes->checks=if(yes)checks+item.key else checks-item.key})
            return@FinancialFlow
        }
        BaseBillingFields(s,date,billing,targets){raw=vm.repository.json.edited(raw,it)}
        YDateFields(listOf(YDateField("baseDate",word("从哪天开始生效","適用を始める日"),date)),calendar,{calendar=it},{_,v->date=v})
        YText(word("应用到","適用先"),14)
        val modes=if(account.type==AccountType.CREDIT.name)listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)else listOf(FinanceMode.CREDIT_LINE)
        for(mode in modes) {
            val stored=graph.storedRules.cardRule(account.id,date,mode.name)?.definition()
            val own=graph.rules.cardRule(account.id,date,mode.name)?.definition()?.billing
            val state=when {
                stored==null->word("未设置","未設定")
                stored.billingBaseId!=null&&stored.billing==null->word("与账户相同","口座と同じ")
                else->word("单独设置","個別設定")+billingSummary(own)?.let{"："+it}.orEmpty()
            }
            EntryChoiceRow(financeLabel(mode.name),state,null,mode.name in selected,{selected=if(mode.name in selected)selected-mode.name else selected+mode.name},Modifier.testTag("billing-apply-${mode.name}"),multiple=true)
        }
    }
}

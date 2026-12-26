package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.finance.toForm
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.encodeToString
import java.time.LocalDate

@Composable internal fun FinanceFormSection(title:String,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth().drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(t.id=="journal")PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))else null)}.padding(top=18.dp,bottom=6.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        YText(title,if(t.id=="objects")15 else 18,weight=FontWeight(if(t.id=="objects")650 else 450),lineHeightMultiplier=1.8f,cssLineBox=true)
        content()
    }
}

@Composable internal fun FinancialRuleEditor(s:BookSnapshot,account:AccountEntity,mode:FinanceMode,original:FinancialRuleVersion?,vm:AppViewModel,onClose:()->Unit,onLimits:(()->Unit)?=null) {
    FinancialDraftHost(s,FinancialDraftContext("RULE",account.id,mode=mode.name),vm,onClose){FinancialRuleEditorContent(s,account,mode,original,vm,onClose,onLimits)}
}

@Composable private fun FinancialRuleEditorContent(s:BookSnapshot,account:AccountEntity,mode:FinanceMode,original:FinancialRuleVersion?,vm:AppViewModel,onClose:()->Unit,onLimits:(()->Unit)?=null) {
    val currency=Currency.valueOf(account.currency)
    var encoded by financialField("encoded"){vm.repository.json.encodeToString(original?.takeIf{it.id.isNotBlank()}?.toForm(currency)?:newRuleDraft(mode,original?.effectiveFrom?:LocalDate.now(vm.repository.clock).toString(),original?.zoneId?:defaultRuleZone(currency)))}
    val draft=vm.repository.json.decodeFromString<FinancialRuleDraft>(encoded)
    var trial by remember{mutableStateOf<Calculation<List<PaymentPeriod>>?>(null)}
    // A field that merely loses focus reports its text once more; that is no change and must not close the trial it just started.
    fun edit(change:(FinancialRuleDraft)->FinancialRuleDraft){val text=vm.repository.json.edited(encoded,change);if(text!=encoded){encoded=text;trial=null}}
    fun change(key:String,value:String)=edit{it.with(key,value)}
    var advanced by financialField("advanced"){false}
    var calendar by remember{mutableStateOf<YDateSelection?>(null)}
    var trialCalendar by remember{mutableStateOf<YDateSelection?>(null)}
    var deadlineCalendar by remember{mutableStateOf<YDateSelection?>(null)}
    var deadlineBill by financialField<String?>("deadlineBill"){null}
    var deadlineAt by financialField("deadlineAt"){LocalDate.now(vm.repository.clock).toString()+"T09:00"}
    val financialGraph by vm.financialState.collectAsStateWithLifecycle()
    val base=financialGraph?.storedRules?.billingBase(account.id,draft["effective"])
    val raw=financialGraph?.storedRules?.firstOrNull{it.id==original?.id}?.definition()
    var inherit by financialField("inheritBilling"){ original == null || original.id.isBlank() || original.billingBaseId != null && raw?.billing == null }
    var linked by financialField("linkedBilling"){original==null || original.id.isBlank() || original.billingBaseId!=null}
    fun input():FinancialRuleVersion {
        val built=draft.build(s.book.id,account.id,currency)
        return if(mode!=FinanceMode.FIXED_LOAN && inherit && base!=null)built.copy(billing=null,billingBaseId=base.id) else if(linked && mode!=FinanceMode.FIXED_LOAN && base!=null)built.copy(billingBaseId=base.id,billing=built.billing?.exceptionsFrom(requireNotNull(base.definition().billing))) else built
    }
    /** The dates this form currently means, whichever place they are filled in. */
    val billing=if(mode==FinanceMode.FIXED_LOAN)null else if(base!=null&&inherit)base.definition().billing else runCatching{draft.build(s.book.id,account.id,currency).billing}.getOrNull()
    val accountPlans=financialGraph?.takeIf{it.book.id==s.book.id}?.plans?.filter{it.accountId==account.id}.orEmpty()
    val accountBills=financialGraph?.bills?.filter{bill->bill.active&&accountPlans.any{it.id==bill.planId}}.orEmpty()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val review by vm.financialRuleReview.collectAsStateWithLifecycle()
    var trying by financialField("trying"){false}
    var deadlinesOpen by financialField("deadlinesOpen"){false}
    val interestMode=mode in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)||mode==FinanceMode.FIXED_LOAN&&draft["loanMethod"]!=LoanMethod.MANUAL.name
    val revolving=mode in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)
    val r=review?.takeIf{it.rule.accountId==account.id&&it.rule.mode==mode}
    val targets=remember{FormTargets()}
    // A rule may be saved incomplete; only what cannot even be read as one is asked for first.
    val gaps=(if(revolving)draft.missingPaymentTiers(currency)else emptyList()).map{FormGap(it,paymentTierGap(it))}
    val editField=targets.returnToField{target->
        if(target=="advanced"||target.startsWith("advanced-"))advanced=true
        if(target=="deadlines")deadlinesOpen=true
        trial=null
        vm.financialRuleReview.value=null
    }
    val fixes:FinancialIssueActions={code->
        val target=when(code){
            "rule.deadlines"->"deadlines"
            "rule.effectiveFrom"->"effective"
            "rule.zoneId"->"advanced-zone"
            "billing.closingDay"->"closing"
            "billing.closingBoundary"->"boundary"
            "billing.paymentDay"->"payday"
            "billing.paymentMonthOffset","billing.paymentOrder"->"monthOffset"
            "billing.paymentAccount","CARD_PAYMENT_ACCOUNT_REQUIRED"->"bank"
            "revolving.payment"->"payment"
            "revolving.tierBalanceDate"->"tierBalanceDate"
            "revolving.tierPaymentIncludesFees"->"tierIncludes"
            "revolving.automatic"->"automatic"
            "revolving.tiers"->"tiers"
            "revolving.percentagePayment"->"rateTiers"
            "interest.annualRate","loan.interest"->"apr"
            "interest.rounding","interest.monthlyRounding"->"advanced-roundAt"
            "interest.balanceBasis"->"advanced-balance"
            "interest.yearDays"->"advanced-yearDays"
            "interest.firstCharge"->"advanced-first"
            "interest.includeStart"->"advanced-includeStart"
            "interest.includeEnd"->"advanced-includeEnd"
            "loan.principalRemainder","installment.principalRemainder"->"advanced-principalRemainder"
            "installment.feeRemainder"->"advanced-feeRemainder"
            "loan.allocation","revolving.allocation"->"advanced-allocation"
            "interest.frequency"->"frequency"
            "revolving.method"->"paymentMethod"
            "loan.method"->"loanMethod"
            "installment.feeMethod"->"feeMethod"
            "installment.totalFee"->"totalFee"
            "installment.totalRate"->"totalRate"
            "installment.feeTable","installment.supportedPeriods"->"periods"
            "interest.roundingMode","installment.roundingMode"->"rounding"
            else->when(code.substringBefore('.')){
                "rule","bonus","interest","revolving","installment","loan"->"advanced"
                "billing"->"closing"
                else->null
            }
        }
        target?.let{field->{editField(if(base!=null&&inherit&&(code.startsWith("billing")||field=="bank"))"inherit" else field)}}
    }
    val formScroll=rememberScrollState();val resultScroll=rememberScrollState()
    LaunchedEffect(r,trial){resultScroll.scrollTo(0)}
    FinancialFlow(word("计算规则","計算条件"),step=if(r!=null||trial!=null)1 else 0,
        onClose={vm.financialRuleReview.value=null;onClose()},onBack={vm.financialRuleReview.value=null;trial=null},trial=trial!=null&&r==null,
        scrollState=if(r!=null||trial!=null)resultScroll else formScroll,actions={
            if(r!=null)FinancialRuleReviewActions(r,vm,onClose)else {
                FormGapHint(gaps,targets)
                YButton(word("下一步","次へ"),{vm.execute{vm.financialReviewRefreshed.value=false;vm.financialRuleReview.value=vm.repository.previewFinancialRule(s.book.id,account.id,input())}},Modifier.testTag("finance-rule-preview"),primary=true,enabled=!busy&&gaps.isEmpty())
            }
        }) {
        if(r!=null){FinancialRuleReviewContent(r,vm,fixes);return@FinancialFlow}
        if(trial!=null){FinancialCalculationResult(trial!!,currency,compact=true,actions=fixes);return@FinancialFlow}
        YText(account.name+" · "+financeLabel(mode.name),LocalYohaku.current.type.section)
        FinancialDraftNotice()
        if(mode!=FinanceMode.FIXED_LOAN)FinanceFormSection(word("账单日与扣款日","締日と引落日")) {
            if(base!=null)YToggle(word("沿用账户的设置","口座の設定を使用"),inherit,{enabled->
                if(!enabled && inherit) {
                    val seeded=base.definition().toForm(currency)
                    val keys=setOf("closing","closingIncluded","monthOffset","payday","bank","shiftWeekend","shiftHolidays")
                    edit{d->d.copy(values=(d.values-keys)+seeded.values.filterKeys{it in keys})}
                }
                linked=true;inherit=enabled;trial=null
            },targets.at("inherit"))
            if(base!=null && inherit)BillingExample(billing,draft["effective"])
            else {
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    RuleText(draft,"closing",word("账单日","締日"),{k,v->change(k,v)},targets.at("closing").weight(1f),true)
                    RuleText(draft,"payday",word("扣款日","引落日"),{k,v->change(k,v)},targets.at("payday").weight(1f),true)
                }
                RuleText(draft,"monthOffset",word("账单后第几个月扣款（0 = 当月）","締月の何か月後に引落し（0 = 当月）"),{k,v->change(k,v)},targets.at("monthOffset"),numeric=true)
                RuleSegments(draft,"closingIncluded",word("账单日当天的消费","締日当日の利用"),listOf("true" to word("算本期","当期"),"false" to word("算下期","翌期")),{k,v->change(k,v)},targets.at("boundary"))
                if(billing?.issues()?.contains("billing.paymentOrder")==true)FinancialIssueRow("billing.paymentOrder")
                RestDayChoice(draft,{edit(it)})
                YSelect(word("付款账户","引落口座"),draft["bank"],listOf("" to word("未填写","未入力"))+s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id to (it.name+" · "+it.currency)},{change("bank",it)},targets.at("bank"),columns=2)
                BillingExample(billing,draft["effective"])
            }
        }
        ModeBusinessFields(mode,draft,currency,targets){k,v->change(k,v)}
        if(mode!=FinanceMode.SINGLE)TechnicalField(draft,"rounding",{edit(it)}){RuleChoice(draft,"rounding",word("零头怎么处理","端数の扱い"),listOf("DOWN","HALF_UP","UP"),{k,v->change(k,v)},targets.at("rounding"))}
        Box(targets.at("effective")){YDateFields(listOf(YDateField("effective",word("从哪天起适用","適用開始日"),draft["effective"])),calendar,{calendar=it;trialCalendar=null;deadlineCalendar=null},{_,v->change("effective",v)})}
        if(mode in listOf(FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)&&(accountBills.isNotEmpty()||draft.deadlines.isNotEmpty()))YDisclosure(word("变更截止","変更締切"),deadlinesOpen,{deadlinesOpen=!deadlinesOpen},targets.at("deadlines"),summary=word("${draft.deadlines.size} 条","${draft.deadlines.size} 件"),toggleTag="finance-deadlines") {
            draft.deadlines.forEach{d->
                val bill=accountBills.firstOrNull{it.id==d.billId}
                Row(verticalAlignment=Alignment.CenterVertically) {
                    YText((bill?.let{word("第${it.number}期","第${it.number}回")+" · "+it.date}?:word("找不到对应的账期","対象の請求が見つかりません"))+" · "+FinancialDisplayFacts.localTime(java.time.LocalDateTime.parse(d.date+"T"+d.time),d.zoneId,LocalLanguage.current),LocalYohaku.current.type.body,Modifier.weight(1f))
                    YIconButton("trash",word("移除这条截止时间","この締切を削除"),{edit{now->now.copy(deadlines=now.deadlines.filterNot{it==d})}})
                }
            }
            if(accountBills.isNotEmpty()) {
                YSelect(word("哪一期","対象の回"),deadlineBill,listOf(null to word("请选择","選択してください"))+accountBills.sortedBy{it.date}.map{b->b.id as String? to (accountPlans.first{it.id==b.planId}.name+" · "+word("第${b.number}期","第${b.number}回")+" · "+b.date)},{deadlineBill=it},Modifier.testTag("finance-deadline-bill"))
                YDateFields(listOf(YDateField("deadlineAt",word("截止时间","締切日時"),deadlineAt,upcoming=true)),deadlineCalendar,{deadlineCalendar=it;calendar=null;trialCalendar=null},{_,v->deadlineAt=v},
                    displayValues=listOf(FinancialDisplayFacts.localTime(java.time.LocalDateTime.parse(deadlineAt),draft["zone"],LocalLanguage.current)),group="deadline")
                YButton(word("加上这条","この締切を追加"),{
                    val billId=deadlineBill?:return@YButton
                    val d=ChangeDeadline(billId,mode,deadlineAt.substringBefore("T"),deadlineAt.substringAfter("T"),draft["zone"])
                    edit{now->now.copy(deadlines=now.deadlines.filterNot{it.billId==billId&&it.changeType==mode}+d)};deadlineBill=null
                },Modifier.testTag("finance-deadline-apply"),enabled=!busy&&deadlineBill!=null,haptic=Haptic.Select)
            }
        }
        val defaultZone=defaultRuleZone(currency)
        YDisclosure(word("更多参数","その他の設定"),advanced,modifier=targets.at("advanced"),onToggle={advanced=!advanced},summary=listOfNotNull(
            zoneLabel(draft["zone"]).takeIf{draft["zone"]!=defaultZone},
            word("${draft.sources.count{it.value!=TechnicalSource.SYSTEM_DEFAULT}} 项已改","${draft.sources.count{it.value!=TechnicalSource.SYSTEM_DEFAULT}} 件変更済み").takeIf{draft.sources.any{it.value!=TechnicalSource.SYSTEM_DEFAULT}}).joinToString(" · "),toggleTag="finance-advanced") {
            if(mode==FinanceMode.SINGLE)BonusFields(draft,{k,v->change(k,v)})
            if(mode!=FinanceMode.SINGLE)Column(Modifier.testTag("finance-technical-sources"),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                if(interestMode) {
                    TechnicalField(draft,"balance",{edit(it)}){RuleChoice(draft,"balance",word("按哪个余额计息","利息計算の対象残高"),BalanceBasis.entries.map{it.name},{k,v->change(k,v)},targets.at("advanced-balance"))}
                    if(draft["frequency"]==ChargeFrequency.DAILY.name) {
                        TechnicalField(draft,"yearDays",{edit(it)}){RuleText(draft,"yearDays",word("一年按多少天算","1年の日数"),{k,v->change(k,v)},targets.at("advanced-yearDays"),numeric=true)}
                        TechnicalField(draft,"includeStart",{edit(it)}){RuleSegments(draft,"includeStart",word("开始那天","開始日"),listOf("true" to word("计息","利息あり"),"false" to word("不计息","利息なし")),{k,v->change(k,v)},targets.at("advanced-includeStart"))}
                        TechnicalField(draft,"includeEnd",{edit(it)}){RuleSegments(draft,"includeEnd",word("截止那天","終了日"),listOf("true" to word("计息","利息あり"),"false" to word("不计息","利息なし")),{k,v->change(k,v)},targets.at("advanced-includeEnd"))}
                    }
                    TechnicalField(draft,"first",{edit(it)}){RuleChoice(draft,"first",word("第一期的手续费","初回の手数料"),FirstCharge.entries.map{it.name},{k,v->change(k,v)},targets.at("advanced-first"))}
                    TechnicalField(draft,"roundAt",{edit(it)}){RuleChoice(draft,"roundAt",word("什么时候去零头","端数処理の時点"),ChargeRounding.entries.filterNot{it==ChargeRounding.EACH_DAY&&draft["frequency"]=="MONTHLY"}.map{it.name},{k,v->change(k,v)},targets.at("advanced-roundAt"))}
                }
                if(mode==FinanceMode.INSTALLMENT||mode==FinanceMode.FIXED_LOAN&&draft["loanMethod"]==LoanMethod.EQUAL_PRINCIPAL.name)TechnicalField(draft,"principalRemainder",{edit(it)}){RuleChoice(draft,"principalRemainder",word("除不尽的本金","割り切れない元金"),RemainderPlacement.entries.map{it.name},{k,v->change(k,v)},targets.at("advanced-principalRemainder"))}
                if(mode==FinanceMode.INSTALLMENT)TechnicalField(draft,"feeRemainder",{edit(it)}){RuleChoice(draft,"feeRemainder",word("除不尽的手续费","割り切れない手数料"),RemainderPlacement.entries.map{it.name},{k,v->change(k,v)},targets.at("advanced-feeRemainder"))}
                if(revolving||mode==FinanceMode.FIXED_LOAN)TechnicalField(draft,"allocation",{edit(it)}){RuleChoice(draft,"allocation",word("还款先抵什么","返済額の充当順"),AllocationOrder.entries.map{it.name},{k,v->change(k,v)},targets.at("advanced-allocation"))}
                ConfirmedParameter(draft,{edit(it)})
            }
            if(mode!=FinanceMode.FIXED_LOAN)FinancialRuleRecovery(s,account,vm,onLimits)
            ZoneField(word("时区","タイムゾーン"),draft["zone"],vm.repository.clock.zone,{change("zone",it)},targets.at("advanced-zone").testTag("finance-zone"))
            RuleText(draft,"unsupported",word("App 算不了的特殊算法","アプリで計算できない特殊条件"),{k,v->change(k,v)},info=word("填写后不再自动计算，改用你录入的计划。","入力すると自動計算を行わず、登録した予定を使います。"))
        }
        YDisclosure(word("试算一笔","試しに計算"),trying,{trying=!trying},toggleTag="finance-trial") {
            RuleText(draft,"trialAmount",word("本金","元金")+" · "+currency.name,{k,v->change(k,v)},numeric=true)
            if(mode in listOf(FinanceMode.INSTALLMENT,FinanceMode.FIXED_LOAN))RuleText(draft,"trialCount",word("期数","回数"),{k,v->change(k,v)},numeric=true)
            val today=LocalDate.now(vm.repository.clock)
            val defaults=trialDates(draft["trialStart"].ifBlank{null}?.let(LocalDate::parse)?:today,billing,today)
            val dates=mapOf("trialStart" to defaults.start,"trialEnd" to defaults.end,"trialPayment" to defaults.payment)
                .mapValues{(key,date)->draft[key].ifBlank{null}?.let(LocalDate::parse)?:date}
            val dateKeys=when(mode){FinanceMode.SINGLE->listOf("trialStart");FinanceMode.INSTALLMENT->listOf("trialPayment");FinanceMode.FIXED_LOAN->listOf("trialStart","trialPayment");else->listOf("trialStart","trialEnd","trialPayment")}
            YDateFields(dateKeys.map{key->YDateField(key,if(key=="trialStart")word("消费或借入日","利用日・借入日")else if(key=="trialEnd")word("计息到哪天","計算終了日")else word("首次付款日","初回支払日"),dates.getValue(key).toString())},trialCalendar,{trialCalendar=it;calendar=null;deadlineCalendar=null},{i,v->change(i,v)},group="trial")
            YButton(word("算一下","計算する"),{val captured=draft;val capturedEncoded=encoded;var computed:Calculation<List<PaymentPeriod>>?=null;vm.execute(onSuccess={if(encoded==capturedEncoded)trial=computed}) {
                val r=input().let{if(it.billingBaseId!=null)it.copy(billing=base?.definition()?.billing?.withExceptions(it.billing))else it}
                val count=if(mode in listOf(FinanceMode.INSTALLMENT,FinanceMode.FIXED_LOAN))captured["trialCount"].toIntOrNull()?:error("请输入有效期数 / 有効な回数を入力してください")else 1
                computed=calculateRulePreview(r,RulePreviewInput(Money.parse(captured["trialAmount"],currency).minor,count,dates.getValue("trialStart"),dates.getValue("trialEnd"),dates.getValue("trialPayment")))
            }},Modifier.testTag("finance-calculate"),enabled=!busy&&gaps.isEmpty()&&(draft["trialAmount"].minorOrNull(currency)?:0)>0)
        }
    }
}

@Composable private fun RuleText(draft:FinancialRuleDraft,key:String,label:String,onChange:(String,String)->Unit,modifier:Modifier=Modifier,numeric:Boolean=false,info:String?=null)=YField(label,draft[key],{onChange(key,it)},modifier.testTag("finance-field-$key"),numeric=numeric,info=info)
@Composable private fun RuleChoice(draft:FinancialRuleDraft,key:String,label:String,options:List<String>,onChange:(String,String)->Unit,modifier:Modifier=Modifier)=YSelect(label,draft[key],listOf("" to word("未填写","未入力"))+options.map{it to financeLabel(it)},{onChange(key,it)},modifier.testTag("finance-choice-$key"))

/** Two exclusive answers side by side; neither is lit until one is chosen. */
@Composable private fun RuleSegments(draft:FinancialRuleDraft,key:String,label:String,options:List<Pair<String,String>>,onChange:(String,String)->Unit,modifier:Modifier=Modifier) {
    Column(modifier,verticalArrangement=Arrangement.spacedBy(6.dp)) {
        YText(label,LocalYohaku.current.type.label,color=LocalYohaku.current.muted)
        YSegments(options,draft[key],{onChange(key,it)},Modifier.testTag("finance-choice-$key"),"finance-choice-$key")
    }
}

/** One question for two stored answers, because postponing for holidays already covers weekends. */
@Composable private fun RestDayChoice(draft:FinancialRuleDraft,onEdit:((FinancialRuleDraft)->FinancialRuleDraft)->Unit) {
    val current=when {
        draft["shiftHolidays"]=="true"->"ALL"
        draft["shiftWeekend"]=="true"->"WEEKEND"
        draft["shiftWeekend"]=="false"->"NONE"
        else->""
    }
    YSelect(word("扣款日遇到休息日","引落日が休日の場合"),current,listOf("" to word("未填写","未入力"),"NONE" to word("不顺延","繰り下げない"),"WEEKEND" to word("周末顺延","土日のみ繰り下げ"),"ALL" to word("周末和节假日都顺延","土日・祝日とも繰り下げ")),{choice->
        onEdit{if(choice.isEmpty())it.with("shiftWeekend","").with("shiftHolidays","")else it.with("shiftWeekend",(choice!="NONE").toString()).with("shiftHolidays",(choice=="ALL").toString())}
    },Modifier.testTag("finance-choice-restDay"),info=word("顺延到下一个银行营业日，节假日包括日本祝日、振替休日和 12/31–1/3。没有 31 日时按月末，以平台账单日期为准。","祝日には日本の祝日・振替休日・年末年始（12/31〜1/3）を含め、翌銀行営業日に繰り下げます。31日がない月は月末とし、請求書の日付を優先します。"))
}

/** A parameter with where its value came from, shown only once it is no longer the built-in default. */
@Composable private fun TechnicalField(draft:FinancialRuleDraft,key:String,onEdit:((FinancialRuleDraft)->FinancialRuleDraft)->Unit,control:@Composable ()->Unit) {
    val source=draft.sources[key]
    var choosing by remember(key){mutableStateOf(false)}
    Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
        control()
        if(draft[key].isNotBlank()&&source!=TechnicalSource.SYSTEM_DEFAULT) {
            if(choosing) {
                val options=TechnicalSource.entries.filter{it!=TechnicalSource.SYSTEM_DEFAULT || draft.defaultsVersion==1 && draft[key]==technicalDefaults[key]}
                YSelect(word("这个值从哪来","この値の根拠"),source,options.map{it as TechnicalSource? to technicalSourceLabel(it)},{picked->picked?.let{source->onEdit{it.copy(sources=it.sources+(key to source))}};choosing=false})
            }else YLink(technicalSourceLabel(source),{choosing=true},Modifier.testTag("finance-source-$key"))
        }
    }
}

/** Marks a default as checked against a real statement, without changing its value. */
@Composable private fun ConfirmedParameter(draft:FinancialRuleDraft,onEdit:((FinancialRuleDraft)->FinancialRuleDraft)->Unit) {
    val defaults=technicalDefaults.keys.filter{draft[it].isNotBlank()&&draft.sources[it]==TechnicalSource.SYSTEM_DEFAULT}
    if(defaults.isEmpty())return
    var marking by remember{mutableStateOf(false)}
    if(!marking)YLink(word("有参数已按账单核对过","明細で確認した項目がある"),{marking=true},Modifier.testTag("finance-source-confirm"))
    else YSelect(word("哪一项已按账单核对","明細で確認した項目"),null as String?,listOf(null to word("请选择","選択してください"))+defaults.map{it as String? to technicalFieldLabel(it)},{key->
        key?.let{field->onEdit{it.copy(sources=it.sources+(field to TechnicalSource.STATEMENT))}};marking=false
    })
}

@Composable private fun BonusFields(draft:FinancialRuleDraft,onChange:(String,String)->Unit) {
    (0..1).forEach{i->
        YToggle(word("奖金月付款 ${i+1}","ボーナス払い ${i+1}"),draft["bonus${i}Enabled"]=="true",{onChange("bonus${i}Enabled",it.toString())},Modifier.testTag("finance-bonus-$i"),
            info=if(i==0)word("消费落在这段期间内，就在期间结束后的付款月日扣款。没有该日的月份按月末。","この期間の利用分は、期間終了後の支払月日に引き落とします。該当日がない月は月末です。")else null)
        if(draft["bonus${i}Enabled"]=="true")listOf(
            ("StartMonth" to word("消费从几月","利用開始の月")) to ("StartDay" to word("几日","日")),
            ("EndMonth" to word("到几月","利用終了の月")) to ("EndDay" to word("几日","日")),
            ("PaymentMonth" to word("几月扣款","支払月")) to ("PaymentDay" to word("几日","日"))
        ).forEach{(month,day)->Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            RuleText(draft,"bonus$i${month.first}",month.second,onChange,Modifier.weight(1f),true)
            RuleText(draft,"bonus$i${day.first}",day.second,onChange,Modifier.weight(1f),true)
        }}
    }
}

@Composable private fun FinancialRuleRecovery(s:BookSnapshot,a:AccountEntity,vm:AppViewModel,onLimits:(()->Unit)?) {
    val t=LocalYohaku.current
    val graph by vm.creditLimitState.collectAsStateWithLifecycle()
    val limits=graph?.takeIf{it.book.id==s.book.id}?:return
    val config=limits.currentConfig(a.id,LocalDate.now(vm.repository.clock).toString())
    Row(Modifier.fillMaxWidth().testTag("finance-rule-recovery"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            YText(word("额度何时恢复","利用枠の回復"),t.type.label,color=t.muted)
            if(config==null)YText(word("还没设置额度","利用枠は未設定です"),t.type.body,Modifier.testTag("finance-rule-recovery-unset"))
            else YText(limitLabel(config.recovery,config.recoveryDelayDays),t.type.body,Modifier.testTag("finance-rule-recovery-current"))
        }
        if(onLimits!=null)YLink(if(config==null)word("去设置","設定する")else word("去修改","変更する"),onLimits,Modifier.testTag("finance-rule-open-limits"),arrow=true)
    }
}

/** Follow a purchase on the effective date through closing and debit. */
@Composable internal fun BillingExample(billing:BillingRule?,effective:String) {
    if(billing==null||billing.issues().isNotEmpty())return
    val t=LocalYohaku.current
    val spent=LocalDate.parse(effective)
    val dates=billingDates(spent,billing)
    YText(word("例：${md(spent.toString())} 消费 → ${md(dates.closingDate.toString())} 出账 → ${md(dates.paymentDate.toString())} 扣款",
        "例：${md(spent.toString())} 利用 → ${md(dates.closingDate.toString())} 締め → ${md(dates.paymentDate.toString())} 引落し"),t.type.body,Modifier.testTag("billing-example"),color=t.accent,number=true)
}

@Composable internal fun technicalSourceLabel(source:TechnicalSource?)=when(source){
    TechnicalSource.SYSTEM_DEFAULT->word("系统默认","システム既定")
    TechnicalSource.USER_EDITED->word("用户修改","手入力")
    TechnicalSource.STATEMENT->word("账单有据","明細で確認")
    null->word("旧版未录来源","以前の版・根拠未記録")
}
@Composable internal fun technicalFieldLabel(key:String)=when(key){
    "yearDays"->word("年度天数","年間日数")
    "balance"->word("计费余额","計算対象残高")
    "includeStart"->word("计入起日","開始日算入")
    "includeEnd"->word("计入止日","終了日算入")
    "roundAt"->word("取整时点","端数処理の時点")
    "rounding"->word("取整方向","端数処理の方向")
    "first"->word("首次计费","初回手数料")
    "allocation"->word("分配顺序","充当順序")
    "principalRemainder"->word("本金尾差","元金の端数")
    "feeRemainder"->word("费用尾差","手数料の端数")
    else->key
}

@Composable internal fun ModeBusinessFields(mode:FinanceMode,draft:FinancialRuleDraft,currency:Currency,targets:FormTargets=remember{FormTargets()},onChange:(String,String)->Unit) {
    val revolving=mode in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)
    val interestMode=revolving || mode==FinanceMode.FIXED_LOAN && draft["loanMethod"]!=LoanMethod.MANUAL.name
    if(mode==FinanceMode.INSTALLMENT)FinanceFormSection(word("分期手续费","分割手数料")) {
        val periods=draft["periods"].split(',').mapNotNull{it.trim().toIntOrNull()}
        Box(targets.at("periods")){NumberChips(word("可以分几期","選べる回数"),word("分期期数","分割回数"),periods,listOf(3,6,10,12,15,18,20,24),{word("$it 期","$it 回")},"finance-periods",{onChange("periods",it.joinToString(","))})}
        RuleChoice(draft,"feeMethod",word("分期计算方式","分割計算方式"),InstallmentFeeMethod.entries.map{it.name},onChange,targets.at("feeMethod"))
        when(draft["feeMethod"]) {
            "TOTAL_AMOUNT"->RuleText(draft,"totalFee",word("总费用","総手数料")+" · "+currency.name,onChange,targets.at("totalFee"),numeric=true)
            "TOTAL_RATE"->RuleText(draft,"totalRate",word("适用总费率（%）","適用総料率（%）"),onChange,targets.at("totalRate"),numeric=true)
            "PER_HUNDRED_TABLE"->FeeTable(draft,periods,currency,onChange)
        }
    }
    if(mode==FinanceMode.FIXED_LOAN)FinanceFormSection(word("借款计算方式","借入の計算方式")) {
        RuleChoice(draft,"loanMethod",word("还款计算方式","返済計算方式"),LoanMethod.entries.map{it.name},onChange,targets.at("loanMethod"))
    }
    if(interestMode)FinanceFormSection(word("利息与还款","利息と返済")) {
        RuleText(draft,"apr",word("年手续费率 / 利率（%）","年手数料率・利率（%）"),onChange,targets.at("apr"),numeric=true)
        RuleChoice(draft,"frequency",word("计费方式","計算方式"),ChargeFrequency.entries.map{it.name},onChange,targets.at("frequency"))
        if(revolving) {
            RuleChoice(draft,"paymentMethod",word("每月还款方式","毎月の支払方式"),PaymentMethod.entries.map{it.name},onChange,targets.at("paymentMethod"))
            if(draft["paymentMethod"]==PaymentMethod.BALANCE_TIERS.name) {
                if(mode==FinanceMode.CREDIT_LINE)YToggle(word("按余额比例计算含息月还","残高に対する割合で元利月額を計算"),draft["tierType"]=="PERCENT",{onChange("tierType",if(it)"PERCENT" else "")})
                val percent=draft["tierType"]=="PERCENT"
                Box(targets.at(if(percent)"rateTiers" else "tiers")){PaymentTierFields(draft,percent,onChange)}
                if(percent){
                    RuleText(draft,"roundUnit",word("取整单位","丸め単位")+" · "+currency.name,onChange,targets.at("roundUnit"),numeric=true)
                    RuleChoice(draft,"paymentRound",word("月还取整","月額の端数処理"),listOf("UP","DOWN","HALF_UP"),onChange,targets.at("paymentRound"))
                    Box(targets.at("allowedDays")){NumberChips(word("可以选哪天扣款","選べる返済日"),word("扣款日","返済日"),draft["allowedDays"].split(',').mapNotNull{it.trim().toIntOrNull()},listOf(5,10,15,20,25,27,31),{if(it==31)word("月末","月末")else word("$it 日","$it 日")},"finance-days",{onChange("allowedDays",it.joinToString(","))},31)}
                    RuleChoice(draft,"ruleSource",word("依据","根拠"),RuleEvidence.entries.map{it.name},onChange,targets.at("ruleSource"))
                }
                YSelect(word("按哪天的余额选档","区分を決める残高"),draft["tierBalanceDate"],listOf("" to word("未填写","未入力"),"LAST_BORROWING" to financeLabel("LAST_BORROWING"),"BILL_CLOSING" to word("计费截止日的余额","計算終了日の残高"),"PAYMENT_DATE" to word("付款日还款前的余额","支払日の返済前残高")),{onChange("tierBalanceDate",it)},targets.at("tierBalanceDate"))
                if(!percent)RuleSegments(draft,"tiersIncludeFees",word("表里的金额","表の金額"),listOf("true" to word("已含利息费用","利息・手数料込み"),"false" to word("只是本金","元金のみ")),onChange,targets.at("tierIncludes"))
            }else {
                RuleText(draft,"payment",word("每月还款额","毎月の返済額")+" · "+currency.name,onChange,targets.at("payment"),numeric=true)
                if(draft["payment"].isNotBlank()&&(draft["payment"].minorOrNull(currency)?:0)<=0)
                    YText(word("每月还款额须大于 0","毎月の返済額は0より大きい金額にします"),LocalYohaku.current.type.label,color=LocalYohaku.current.warm)
            }
            if(mode==FinanceMode.REVOLVING)RuleSegments(draft,"automatic",word("消费自动转循环还款","利用分を自動でリボに"),listOf("true" to word("是","はい"),"false" to word("否","いいえ")),onChange,targets.at("automatic"))
        }
    }
}

@Composable internal fun PaymentTierFields(draft:FinancialRuleDraft,percent:Boolean,onChange:(String,String)->Unit){
    val key=if(percent)"rateTiers" else "tiers"
    val rows=draft[key].ifBlank{"*:"}.split(',').map{it.substringBefore(':').trim().takeIf{bound->bound!="*"}.orEmpty() to it.substringAfter(':',"").trim()}
    TierTable(rows,if(percent)word("比例（%）","割合（%）")else word("每月还","毎月の返済"),{next->
        onChange(key,next.mapIndexed{i,(bound,value)->(if(i==next.lastIndex)"*" else bound)+":"+value}.joinToString(","))
    },"finance-rule")
}

/** Common values one tap away; anything else is typed once and then behaves the same. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun NumberChips(label:String,field:String,selected:List<Int>,common:List<Int>,text:@Composable (Int)->String,tag:String,onChange:(List<Int>)->Unit,maximum:Int=1200) {
    var adding by remember{mutableStateOf(false)}
    var other by remember{mutableStateOf("")}
    Column(Modifier.testTag(tag),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(label,LocalYohaku.current.type.label,color=LocalYohaku.current.muted)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            (common+selected).distinct().sorted().forEach{n->YToggleChip(text(n),n in selected,{onChange((if(n in selected)selected-n else selected+n).sorted())},Modifier.testTag("$tag-$n"))}
            val custom=word("自定义$field","${field}を指定")
            YExpandChip("＋",adding,{adding=!adding},Modifier.testTag("$tag-add").semantics{contentDescription=custom})
        }
        if(adding){
            val n=other.toIntOrNull()?.takeIf{it in 1..maximum}
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Bottom) {
                YField(field,other,{other=it},Modifier.weight(1f).testTag("$tag-other"),numeric=true)
                YButton(word("加上","追加"),{onChange((selected+n!!).distinct().sorted());other="";adding=false},Modifier.testTag("$tag-other-add"),enabled=n!=null,inline=true)
            }
            if(other.isNotEmpty()&&n==null)YText(word("请输入 1–$maximum 的整数","1〜${maximum}の整数を入力してください"),
                LocalYohaku.current.type.body,Modifier.testTag("$tag-range").semantics{liveRegion=LiveRegionMode.Polite},color=LocalYohaku.current.warm)
        }
    }
}

/** One fee per offered number of periods. */
@Composable private fun FeeTable(draft:FinancialRuleDraft,periods:List<Int>,currency:Currency,onChange:(String,String)->Unit) {
    val t=LocalYohaku.current
    val fees=draft["feeTable"].split(',').filter{':' in it}.associate{it.substringBefore(':').trim() to it.substringAfter(':').trim()}
    if(periods.isEmpty()){YText(word("先选上面的期数","先に上の回数を選んでください"),t.type.body,color=t.warm);return}
    Column(Modifier.testTag("finance-fee-table"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        periods.forEach{n->Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Bottom) {
            YText(word("$n 期","$n 回"),t.type.body,Modifier.width(64.dp).padding(bottom=14.dp),number=true)
            YField(word("每 100 ${currency.name} 收多少","100 ${currency.name} あたりの手数料"),fees[n.toString()].orEmpty(),{value->
                onChange("feeTable",periods.mapNotNull{p->(if(p==n)value else fees[p.toString()].orEmpty()).takeIf{it.isNotBlank()}?.let{"$p:$it"}}.joinToString(","))
            },Modifier.weight(1f).testTag("finance-fee-$n"),numeric=true)
        }}
    }
}

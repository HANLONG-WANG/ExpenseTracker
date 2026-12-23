package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import com.yohaku.expensetracker.data.command.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.encodeToString

@Composable internal fun BaseBillingFields(s:BookSnapshot,date:String,billing:BillingRule,onChange:(BillingRule)->Unit) {
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        YField(word("结账日","締日"),billing.closingDay?.toString().orEmpty(),{onChange(billing.copy(closingDay=it.toIntOrNull()))},Modifier.weight(1f),numeric=true)
        YField(word("扣款日","引落日"),billing.paymentDay?.toString().orEmpty(),{onChange(billing.copy(paymentDay=it.toIntOrNull()))},Modifier.weight(1f),numeric=true)
    }
    YField(word("付款月距结账月","締月から支払月までの月数"),billing.paymentMonthOffset?.toString().orEmpty(),{onChange(billing.copy(paymentMonthOffset=it.toIntOrNull()))},numeric=true)
    YToggle(word("结账日当天计入本期","締日当日を当期に含む"),billing.closingDayInCurrentBill==true,{onChange(billing.copy(closingDayInCurrentBill=it))})
    YToggle(word("周末顺延至周一","土日は月曜に繰り下げ"),billing.shiftWeekend==true,{onChange(billing.copy(shiftWeekend=it))})
    YToggle(word("周末和日本节假日顺延至下个银行营业日","土日・祝日は翌銀行営業日へ繰り下げ"),billing.shiftHolidays==true,{onChange(billing.copy(shiftHolidays=it))})
    YSelect(word("付款银行","引落口座"),billing.paymentAccountId,listOf(null to word("选择账户","口座を選択"))+
        s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to it.name},{onChange(billing.copy(paymentAccountId=it))})
    BillingExample(billing,date,s)
}

@Composable internal fun AccountBillingSetup(s:BookSnapshot,vm:AppViewModel,name:String,type:AccountType,currency:Currency,
    opening:String,date:String,cardDefault:String?,reminder:Boolean?,onSaved:(String)->Unit) {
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
    var raw by rememberSaveable{mutableStateOf(json.encodeToString(BillingRule(closingDayInCurrentBill=true,paymentMonthOffset=1,shiftWeekend=false)))}
    val base=json.decodeFromString<BillingRule>(raw)
    var limit by rememberSaveable{mutableStateOf("")}
    var amount by rememberSaveable{mutableStateOf("")}
    var pay by rememberSaveable(date){mutableStateOf(date)}
    var guidePool by rememberSaveable{mutableStateOf(false)}
    var first by rememberSaveable{mutableStateOf(false)}
    var picker by remember{mutableStateOf<YDateSelection?>(null)}
    var modes by rememberSaveable{mutableStateOf(emptyList<String>())}
    var definitions by rememberSaveable{mutableStateOf("{}")}
    val drafts=json.decodeFromString<Map<String,FinancialRuleDraft>>(definitions)
    val zone=if(currency==Currency.CNY)"Asia/Shanghai"else "Asia/Tokyo"
    fun modeDraft(mode:FinanceMode)=(drafts[mode.name]?:newRuleDraft(mode,date,zone)).with("effective",date).with("zone",zone)
    val cards=type==AccountType.CREDIT
    val selected=if(!shared)emptyList() else modes.map{FinanceMode.valueOf(it)}
    var openingMode by rememberSaveable(type){mutableStateOf(if(cards)FinanceMode.SINGLE else FinanceMode.CREDIT_LINE)}
    val hasOpening=opening.toBigDecimalOrNull()?.signum()==1
    val combined=guidePool&&hasOpening || shared || cards&&limit.isNotBlank() || first&&hasOpening
    var review by remember(name,type,currency,opening,date,cardDefault,reminder,shared,raw,limit,amount,pay,first,modes,definitions,openingMode,guidePool){mutableStateOf<AccountInitializationReview?>(null)}
    var checks by remember(review){mutableStateOf(emptySet<String>())}
    val required=review?.model?.requirements.orEmpty().filter{it.kind!=ConfirmationKind.INFORMATION}
    var busy by remember{mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().testTag("account-billing-setup"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(cards)YField(word("总额度（选填）","総利用枠（任意）")+" · "+currency.name,limit,{limit=it},numeric=true)
        YToggle(word("设置基础账期","共通の締日・引落条件を設定"),shared,{shared=it},Modifier.testTag("account-base-toggle"))
        if(shared)FinancialReviewSection(word("基础账期 v1","共通条件 v1")) {
            BaseBillingFields(s,date,base){raw=json.encodeToString(it)}
            YText(word("同时启用的方式","同時に設定する支払方式"),14)
            for(mode in if(cards)listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)else listOf(FinanceMode.CREDIT_LINE)) {
                YToggle(financeLabel(mode.name),mode in selected,{modes=if(it)modes+mode.name else modes-mode.name})
                if(mode in selected && mode!=FinanceMode.SINGLE) {
                    val draft=modeDraft(mode)
                    ModeBusinessFields(mode,draft,currency){k,v->definitions=json.encodeToString(drafts+(mode.name to draft.with(k,v)))}
                }
            }
        }
        if(hasOpening) {
            YToggle(word("记录已知首期扣款","判明している初回請求を入力"),first,{first=it;if(it)guidePool=false},info=word("这是上面欠款的还款安排，不会再加一份欠款。","上の借入残高の返済予定です。借入を重ねて計上しません。"))
            if(first) {
                val modesForBill=if(cards)listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)else listOf(FinanceMode.CREDIT_LINE,FinanceMode.FIXED_LOAN)
                YSelect(word("首期付款方式","初回の支払方式"),openingMode,modesForBill.map{it to financeLabel(it.name)},{openingMode=it})
                YField(word("首期账单金额","初回請求額")+" · "+currency.name,amount,{amount=it},numeric=true)
                YDateFields(listOf(YDateField("pay",word("首期实际付款日","初回の支払日"),pay)),picker,{picker=it},{_,v->pay=v})
            }else YToggle(word("建户后继续归入循环池","口座作成後に循環プランを設定"),guidePool,{guidePool=it})
        }
        review?.let{r->FinancialReviewSection(word("核对建户内容","作成内容を確認")) {
            val v=r.input
            RecordFacts(buildList {
                add(word("账户","口座") to v.name)
                add(word("期初","期首") to v.opening.display())
                v.cardDefault?.let{add(word("默认付款","既定の支払") to cardPaymentLabel(it))}
                v.totalLimit?.let{add(word("总额度","総利用枠") to Money(currency,it).display())}
                if(v.base!=null)add(word("基础账期","共通条件") to "v1 · "+v.date)
                v.modes.forEach{add(financeLabel(it.mode.name) to "v1")}
                if(guidePool && hasOpening)add(word("保存后继续","保存後の操作") to word("核对期初循环本金","循環分の期首元金を確認"))
                v.firstBill?.let{add(word("期初首期","期首の初回請求") to it.date+" · "+Money(currency,it.totalMinor).display())}
            })
            for(draft in v.modes) {
                val rule=draft.build(s.book.id,"",currency).copy(billing=v.base)
                YText(financeLabel(rule.mode.name),14)
                FinancialReadiness(rule.readiness())
                if(rule.mode!=FinanceMode.SINGLE) FinancialFullDetails(tag="new-card-"+rule.mode.name,title=word("查看方式条件","支払条件の詳細")){
                    FinancialRuleFacts(rule,s,currency=currency)
                }
            }
            BillingExample(v.base,v.date,s)
            for(item in required)YToggle(word(item.zh,item.ja),item.key in checks,{checks=if(it)checks+item.key else checks-item.key})
            YButton(word("返回填写","入力に戻る"),{review=null})
        }}
        YButton(if(review!=null)word("确认建户","口座を作成")else if(combined)word("预览建户内容","作成内容を確認")else word("保存账户信息","口座情報を保存"),{
            val current=review
            busy=true
            var saved:String?=null
            vm.execute(onSuccess={saved?.let{if(guidePool&&hasOpening)openPool=it else onSaved(it)}},onComplete={busy=false}){
                if(current!=null)try { saved=vm.commands.commitInitialization(current,checks) }
                catch(stale:CommandRepreviewRequired){review=null;throw stale}
                else {
                    val input=AccountInitialization(s.book.id,name,type,Money.parseSigned(opening,currency),date,cardDefault,reminder,
                        base.takeIf{shared},selected.map(::modeDraft),limit.takeIf{cards&&it.isNotBlank()}?.let{Money.parse(it,currency).minor},
                        if(first&&hasOpening)KnownBillInput(pay,Money.parse(amount,currency).minor,paymentAccountId=base.paymentAccountId.takeIf{shared})else null,
                        openingMode)
                    if(combined)review=vm.commands.previewInitialization(input)
                    else saved=vm.repository.saveAccount(input.book,name,type,currency,input.opening,date,defaultCardPayment=cardDefault,statementReminderEnabled=reminder)
                }
            }
        },Modifier.fillMaxWidth().testTag("account-save-button"),primary=true,enabled=!busy && required.all{it.key in checks})
    }
}

@Composable internal fun AccountBaseVersions(s:BookSnapshot,account:AccountEntity,graph:FinancialGraph,vm:AppViewModel) {
    var editing by rememberSaveable(account.id){mutableStateOf(false)}
    val today=java.time.LocalDate.now(vm.repository.clock).toString()
    val current=graph.storedRules.billingBase(account.id,today)
    YButton(word("账户基础账期","口座共通の締日・引落条件")+(current?.let{" · v"+it.version}.orEmpty()),{editing=!editing},Modifier.testTag("billing-base-edit"))
    if(!editing)return
    var date by rememberSaveable{mutableStateOf(today)}
    var calendar by remember{mutableStateOf<YDateSelection?>(null)}
    var raw by rememberSaveable{mutableStateOf(vm.repository.json.encodeToString(current?.definition()?.billing?:BillingRule(closingDayInCurrentBill=true,paymentMonthOffset=1)))}
    val billing=vm.repository.json.decodeFromString<BillingRule>(raw)
    var selected by rememberSaveable{mutableStateOf(emptyList<String>())}
    var review by remember(raw,date,selected){mutableStateOf<LocalFinanceReview<FinancialRuleVersion>?>(null)}
    var checks by remember(review){mutableStateOf(emptySet<String>())}
    var busy by remember{mutableStateOf(false)}
    FinancialReviewSection(word("基础设置","共通設定")) {
        YDateFields(listOf(YDateField("baseDate",word("生效日","適用日"),date)),calendar,{calendar=it},{_,v->date=v})
        BaseBillingFields(s,date,billing){raw=vm.repository.json.encodeToString(it)}
        val modes=if(account.type==AccountType.CREDIT.name)listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)else listOf(FinanceMode.CREDIT_LINE)
        RecordFacts(modes.map{mode->
            val active=graph.storedRules.cardRule(account.id,date,mode.name)?.definition()
            financeLabel(mode.name) to when {
                active==null->word("尚未启用","未設定")
                active.billingBaseId==null->word("模式单独设置","方式別の条件")
                active.billing!=null->word("基础版本与模式例外","共通条件と方式別例外")+" v"+graph.storedRules.single{it.id==active.billingBaseId}.version
                else->word("沿用基础版本","参照する共通条件")+" v"+graph.storedRules.single{it.id==active.billingBaseId}.version
            }
        })
        for(mode in modes){
            val stored=graph.storedRules.cardRule(account.id,date,mode.name)?.definition()
            if(stored?.billingBaseId!=null && stored.billing!=null){
                val exception=stored.billing
                RecordFacts(listOfNotNull(
                    exception.closingDay?.let{word("例外结账日","個別の締日") to it.toString()},
                    exception.paymentDay?.let{word("例外扣款日","個別の引落日") to it.toString()},
                    exception.paymentMonthOffset?.let{word("付款月偏移","支払月の繰越") to it.toString()},
                    exception.paymentAccountId?.let{id->word("例外银行","個別の引落口座") to s.accounts.firstOrNull{it.id==id}?.name.orEmpty()},
                    exception.closingDayInCurrentBill?.let{word("当天计入本期","締日当日を含む") to if(it)word("是","はい")else word("否","いいえ")},
                    exception.shiftWeekend?.let{word("周末顺延","土日の繰り下げ") to if(it)word("是","はい")else word("否","いいえ")},
                    exception.shiftHolidays?.let{word("节假日顺延","祝日の繰り下げ") to if(it)word("是","はい")else word("否","いいえ")}
                ))
            }
            YToggle(financeLabel(mode.name)+" · "+word("应用新版账期","新しい共通条件を適用"),mode.name in selected,
            {selected=if(it)selected+mode.name else selected-mode.name})
        }
        val r=review
        r?.let{
            for(step in it.model.steps)com.yohaku.expensetracker.ui.features.command.StepSummary(step,s,it.model)
            for(item in it.model.requirements.filter{it.kind!=ConfirmationKind.INFORMATION})
                YToggle(word(item.zh,item.ja),item.key in checks,{yes->checks=if(yes)checks+item.key else checks-item.key})
        }
        YText(word("新基础版本仅应用到勾选的方式；未选方式保留原版本与例外。","選択した方式だけに新しい共通条件を適用します。他の方式は元の版と個別条件を保持します。"),12)
        YButton(if(r==null)word("预览基础版本","共通条件を確認")else word("保存基础版本","共通条件を保存")+" v"+((graph.storedRules.filter{it.accountId==account.id&&it.mode==BILLING_BASE}.maxOfOrNull{it.version}?:0)+1),{
            busy=true
            vm.execute(onComplete={busy=false}){
                if(r==null){
                    val mode=if(account.type==AccountType.CREDIT.name)FinanceMode.SINGLE else FinanceMode.CREDIT_LINE
                    val base=FinancialRuleVersion("",s.book.id,account.id,mode,date,
                        if(account.currency=="CNY")"Asia/Shanghai" else "Asia/Tokyo",billing=billing,billingBaseOnly=true)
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
        },Modifier.fillMaxWidth(),primary=true,enabled=!busy&&r?.model?.requirements.orEmpty().all{it.kind==ConfirmationKind.INFORMATION||it.key in checks})
    }
}

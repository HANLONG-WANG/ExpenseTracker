package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun FinancialReadiness(readiness:RuleReadiness,title:String?=null,actions:FinancialIssueActions={null}) {
    when(readiness) {
        RuleReadiness.Complete->YText(word("条件已填完整","計算条件は入力済み"),LocalYohaku.current.type.label,Modifier.testTag("finance-rule-complete"),color=LocalYohaku.current.accent)
        is RuleReadiness.Incomplete->androidx.compose.foundation.layout.Column(Modifier.testTag("finance-rule-incomplete")) {
            YText(title?:word("还差这些条件","不足している条件"),LocalYohaku.current.type.body,color=LocalYohaku.current.warm)
            readiness.fields.forEach{FinancialIssueRow(it,warning=false,onFix=actions(it))}
        }
        is RuleReadiness.Unsupported->{YText(word("App 算不了，改用你录入的计划","アプリでは計算できないため、入力した予定を使います"),LocalYohaku.current.type.body);YText(readiness.reason,LocalYohaku.current.type.label)}
    }
}

@Composable internal fun FinancialCalculationResult(result:Calculation<List<PaymentPeriod>>,currency:Currency,compact:Boolean=false,actions:FinancialIssueActions={null}) {
    when(result) {
        is Calculation.Incomplete->FinancialReadiness(RuleReadiness.Incomplete(result.fields),word("还算不出来","まだ計算できません"),actions)
        is Calculation.Unsupported->if(result.reason=="arrangement.samePoolMode")FinancialIssueRow(result.reason)else YText(when(result.reason){
            "billing.singleRequiresOnePeriod"->word("一次付自动预测需明确单个账期；多账期请分别关联来源或保留手动计划。","一括払いの自動予測には単一の対象請求が必要です。複数請求は対象を分けるか手動プランを保持してください。")
            "loan.actualEventsRequireAdjustedPlan"->word("该模式的实际本金变动需先确认调整后的平台计划。","この方式での実元金の変動は、返済先の変更後の予定を先に確認してください。")
            "installment.periods"->word("规则未包含所选期数。","条件に選択した回数がありません。")
            "interest.changedMethodWithinPeriod"->word("本期内计费方式发生改变，请使用平台已知计划。","期間中に計算方式が変わっています。返済先の既知プランを使用してください。")
            "interest.monthlyRateBoundary"->word("月计费中途变更利率的归属未明确，请使用平台已知计划。","月の途中での利率変更の扱いが未確定です。返済先の既知プランを使用してください。")
            "interest.monthlyEventBalance"->word("月内逐日余额的月计方案需手动已知计划。","月内増減の月単位計算には既知の手動プランを使用してください。")
            "loan.manual"->word("手动模式请填写平台逐期计划。","手動方式では返済先の各回の予定を入力してください。")
            "loan.annuityRequiresRegularMonthlyInterest"->word("等额本息需常规月计息及逐月付款日；特殊约定请录入平台计划。","元利均等には通常の月単位利息と月ごとの支払日が必要です。特殊条件は返済先の予定を入力してください。")
            // Rule codes are internal; anything else is the reason the user typed.
            else->if(Regex("[a-z]+\\.[A-Za-z.]+").matches(result.reason))word("这种情况算不了，请按平台给出的计划录入。","この条件は計算できません。返済先の予定を入力してください。")else result.reason
        },LocalYohaku.current.type.body,color=LocalYohaku.current.warm)
        is Calculation.CannotSettle->{
            val title=word("无法按此金额结清","この金額では完済できません")
            val facts=listOf(word("本金","元金") to Money(currency,result.principalMinor).display(),word("本期费用","当期手数料") to Money(currency,result.feeMinor).display(),word("设定付款","設定支払額") to Money(currency,result.paymentMinor).display())
            if(compact)FinancialReviewSection(title){RecordFacts(facts)}else ThemeAuditPanel(title){RecordFacts(facts)}
        }
        is Calculation.Ready->{
            val periods=result.value.sortedBy{it.date}
            ArrangementRows(word("≈ 预计各期","≈ 各回の予測"),periods.map{ArrangementMoneyRow(it.date.toString(),it.principalMinor,it.feeMinor,it.totalMinor,null)},currency,
                basisId="trial",remainingByRow=periods.map{it.remainingPrincipalMinor},periodNumbers=periods.map{it.number},rowTag={"finance-trial-period-${periods[it].number}"})

        }
    }
}

// The scheduling check and the rule editor refer to the same missing payer by different keys.
private fun ruleIssueKey(code:String)=if(code=="billing.paymentAccount")"CARD_PAYMENT_ACCOUNT_REQUIRED" else code

@Composable internal fun RuleImpactRows(periods:List<ConfirmationPeriodImpact>,issues:List<String>,retained:List<ConfirmationRetainedFact>,currency:Currency,actions:FinancialIssueActions={null}) {
    val blockers=issues.map(::ruleIssueKey).distinct()
    fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:"—"
    @Composable fun status(code:String):String {
        val number=blockers.indexOf(ruleIssueKey(code))+1
        return if(number==0)confirmationReason(code)
            else word("缺资料","情報不足")+if(blockers.size>1)" ($number)" else ""
    }
    blockers.forEachIndexed{i,code->
        FinancialIssueRow(code,(if(blockers.size>1)"(${i+1}) " else "")+confirmationReason(code),12,onFix=actions(code))
    }
    retained.forEach{fact->
        YText(listOfNotNull(status(fact.reason),fact.name,fact.date,fact.amountMinor?.let{Money(Currency.valueOf(fact.currency),it).display()}).joinToString(" · "),
            12,Modifier.testTag("rule-impact-source-${fact.id}"))
    }
    periods.sortedWith(compareBy<ConfirmationPeriodImpact>{it.reason=="rule.backfill"}.thenBy{it.date}.thenBy{it.planName}).forEach{p->
        val value=if(p.previousMinor==p.nextMinor)amount(p.nextMinor) else amount(p.previousMinor)+" → "+amount(p.nextMinor)
        Column(Modifier.testTag("rule-impact-period-${p.billId}")) {
            YText(p.planName+" · "+word("第${p.number}期","第${p.number}回")+" · "+(p.previousDate?.let{"$it → "}.orEmpty())+p.date,12)
            RecordFacts(listOf(status(p.reason) to value))
        }
    }
}

@Composable internal fun FinancialRuleReviewContent(r:FinancialRuleReview,vm:AppViewModel,actions:FinancialIssueActions) {
    val refreshed by vm.financialReviewRefreshed.collectAsStateWithLifecycle()
    if(refreshed)FinanceRefreshed()
    val previous=r.before.finance.rules.cardRule(r.rule.accountId,r.rule.effectiveFrom,r.rule.mode.name)
        ?.let{vm.repository.json.decodeFromString<FinancialRuleVersion>(it.json)}
    val t=LocalYohaku.current
    val account=r.before.ledger.accounts.first{it.id==r.rule.accountId}
    val currency=Currency.valueOf(account.currency)
    YText(account.name+" · "+financeLabel(r.rule.mode.name),t.type.body,color=t.muted)
    YText(r.untilExclusive?.let{word("${r.rule.effectiveFrom} 起，到 $it 前","${r.rule.effectiveFrom} から $it の前日まで")}?:word("${r.rule.effectiveFrom} 起","${r.rule.effectiveFrom} から"),t.type.section,number=true)
    val names=r.before.finance.storedRules.filter{it.mode==BILLING_BASE}.associate{it.id to word("${it.effectiveFrom} 起的账单日设置","${it.effectiveFrom} からの締日設定")}+r.before.ledger.accounts.associate{it.id to it.name}+r.before.finance.bills.associate{bill->bill.id to ((r.before.finance.plans.firstOrNull{it.id==bill.planId}?.name?.plus(" · ").orEmpty())+word("第${bill.number}期","第${bill.number}回")+" · "+bill.date)}
    val unavailable=word("找不到原资料","元の情報が見つかりません")
    FinancialRuleChangeSummary(previous,r.rule,r.before.ledger,currency,referenceName={names[it]?:unavailable})
    when(val readiness=r.readiness) {
        is RuleReadiness.Incomplete->{
            val explained=r.issues.map(::ruleIssueKey).toSet()
            val fields=readiness.fields.filterNot{ruleIssueKey(it) in explained}
            if(fields.isNotEmpty())FinancialReadiness(RuleReadiness.Incomplete(fields),actions=actions)
        }
        else->FinancialReadiness(readiness)
    }
    if(r.periods.isNotEmpty()||r.issues.isNotEmpty()||r.retainedFacts.isNotEmpty())FinancialReviewSection(financialIssueTitle("rule.impact"),Modifier.testTag("rule-impact-periods")) {
        RuleImpactRows(r.periods,r.issues,r.retainedFacts,currency,actions)
        r.retainedConfirmedBills.size.takeIf{it>0}?.let{YText(word("已确认的 $it 张账单不变","確定済みの請求 $it 件は変わりません"),t.type.body,color=t.muted)}
    }
    FinancialFullDetails(title=word("全部条件","すべての条件")) {
        BillingExample(r.rule.billing,r.rule.effectiveFrom)
        r.rule.revolving?.percentagePayment?.let{p->
            FinancialReviewSection(word("每月还款额怎么算","毎月の返済額の計算")){
                RecordFacts(listOf(word("依据","根拠") to financeLabel(p.source.name),
                    word("按哪天的余额","基準残高") to financeLabel(r.rule.revolving.tierBalanceDate?.name.orEmpty()),
                    word("取整","端数処理") to (Money(currency,p.roundingUnitMinor).display()+" · "+financeLabel(p.roundingMode)),
                    word("可以选哪天扣款","選べる返済日") to p.allowedPaymentDays.map{if(it==31)word("月末","月末")else it.toString()}.joinToString(" / ")))
                RecordFacts(p.tiers.map{tier->(tier.upToMinor?.let{"≤ "+Money(currency,it).display()}?:word("以上","それ以上")) to (tier.rate.toBigDecimal().movePointRight(2).stripTrailingZeros().toPlainString()+"%")})
            }
        }
        FinancialRuleFacts(r.rule,r.before.ledger,r.before.finance.bills)
    }
}

@Composable internal fun FinancialRuleReviewActions(r:FinancialRuleReview,vm:AppViewModel,onSaved:()->Unit) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val label=if(r.readiness is RuleReadiness.Incomplete)word("先保存未完整规则","未完成のまま保存")else word("保存规则","条件を保存")
    YButton(label,{var saved=false;vm.execute(onSuccess={if(saved)onSaved()}) {
                saved=commitFinancialDraft(draftSession){vm.commands.commitReviewedRule(r)}!=null
                if(saved)vm.financialRuleReview.value=null else {
                    val stored=r.row.definition()
                    val current=if(stored.billingBaseId!=null)vm.repository.db.financialDao().storedRules(stored.bookId,stored.accountId)
                        .billingBase(stored.accountId,stored.effectiveFrom)?.id else null
                    if(stored.billingBaseId!=null && current==null)vm.financialRuleReview.value=null
                    else vm.financialRuleReview.value=vm.repository.previewFinancialRule(stored.bookId,stored.accountId,stored.copy(billingBaseId=current))
                    vm.financialReviewRefreshed.value=true
                }
            }},Modifier.testTag("finance-rule-confirm"),primary=true,enabled=!busy)
}

@Composable internal fun FinanceRefreshed()=YText(word("刚才有资料变了，结果已重新计算，请再看一遍。","情報が変わったため再計算しました。もう一度確認してください。"),LocalYohaku.current.type.body,Modifier.testTag("finance-review-refreshed"),color=LocalYohaku.current.warm)

@Composable internal fun FinancialRuleFacts(rule:FinancialRuleVersion,s:BookSnapshot,bills:List<FinancialBillEntity> = emptyList(),currency:Currency=Currency.valueOf(s.accounts.first{it.id==rule.accountId}.currency),history:Boolean=false) {
    if(history){
        rule.technicalDefaultsVersion?.let{YText(word("默认参数","既定の設定")+" v"+it,LocalYohaku.current.type.label)}
        if(rule.technicalSources.isNotEmpty())RecordFacts(rule.technicalSources.map{technicalFieldLabel(it.field) to technicalSourceLabel(it.source)})
        else if(rule.mode!=FinanceMode.SINGLE)YText(word("没有记录参数来源","設定の根拠は記録されていません"),LocalYohaku.current.type.label)
    }
    val values=rule.toForm(currency).values
    val names=listOf(
        "closing" to financialFieldLabel("billing.closingDay"),"closingIncluded" to financialFieldLabel("billing.closingBoundary"),
        "monthOffset" to financialFieldLabel("billing.paymentMonthOffset"),"payday" to financialFieldLabel("billing.paymentDay"),"bank" to financialFieldLabel("billing.paymentAccount"),
        "apr" to word("年率（%）","年利率（%）"),"frequency" to financialFieldLabel("interest.frequency"),"balance" to financialFieldLabel("interest.balanceBasis"),
        "includeStart" to financialFieldLabel("interest.includeStart"),"includeEnd" to financialFieldLabel("interest.includeEnd"),"yearDays" to financialFieldLabel("interest.yearDays"),
        "roundAt" to financialFieldLabel("interest.rounding"),"rounding" to financialFieldLabel("interest.roundingMode"),"first" to financialFieldLabel("interest.firstCharge"),
        "paymentMethod" to financialFieldLabel("revolving.method"),"payment" to financialFieldLabel("revolving.payment"),"tiers" to word("余额阶梯表","残高別コース表"),
        "rateTiers" to word("余额上限及比例（%）","上限残高と割合（%）"),"ruleSource" to word("规则来源","条件の根拠"),"paymentRound" to word("月还取整","月額の丸め"),"allowedDays" to word("可选付款日","選択可能な返済日"),"roundUnit" to word("取整单位","丸め単位"),"tierBalanceDate" to financialFieldLabel("revolving.tierBalanceDate"),"tiersIncludeFees" to financialFieldLabel("revolving.tierPaymentIncludesFees"),"automatic" to financialFieldLabel("revolving.automatic"),
        "periods" to financialFieldLabel("installment.supportedPeriods"),"feeMethod" to financialFieldLabel("installment.feeMethod"),"totalFee" to financialFieldLabel("installment.totalFee"),
        "totalRate" to word("总费率（%）","総料率（%）"),"feeTable" to word("每100单位费用表","100通貨単位当たり手数料表"),
        "principalRemainder" to financialFieldLabel("installment.principalRemainder"),"feeRemainder" to financialFieldLabel("installment.feeRemainder"),
        "loanMethod" to financialFieldLabel("loan.method"),"allocation" to financialFieldLabel("loan.allocation"),"unsupported" to word("特殊算法说明","特殊な計算条件"))
    val choices=setOf("paymentRound","ruleSource","frequency","balance","roundAt","rounding","first","paymentMethod","feeMethod","principalRemainder","feeRemainder","loanMethod","allocation")
    val booleans=setOf("closingIncluded","includeStart","includeEnd","tiersIncludeFees","automatic")
    RecordFacts(names.filter{!values[it.first].isNullOrBlank()&&(it.first!="automatic"||rule.mode==FinanceMode.REVOLVING)}.map{(key,label)->val raw=values.getValue(key)
        label to when {key in setOf("apr","totalRate") && raw.rateValue()==null->word("无效费率","無効な料率")+" · "+raw
            key=="bank"->s.accounts.firstOrNull{it.id==raw}?.name?:word("账户已不可用","口座が利用できません")
            key=="tierBalanceDate"->if(raw=="LAST_BORROWING")financeLabel(raw)else if(raw=="BILL_CLOSING")word("本期计费截止余额","当期計算終了時点の残高")else word("付款日还本前余额","支払日の元金返済前残高")
            key in choices->financeLabel(raw)
            key in booleans->if(raw=="true")word("是","はい")else word("否","いいえ")
            key in setOf("payment","totalFee")->raw+" "+currency.name
            else->raw}
    })
    rule.bonusPayments.forEachIndexed{i,w->RecordFacts(listOf(word("奖金月期间 ${i+1}","ボーナス期間${i+1}") to "${w.startMonth}/${w.startDay}〜${w.endMonth}/${w.endDay} → ${w.paymentMonth}/${w.paymentDay}"))}
    rule.limitRecovery?.let{previous->
        RecordFacts(listOf(word("当时填写的额度恢复","当時入力した枠の回復") to limitLabel(previous.name)))
    }
    rule.deadlines.forEach{d->
        val bill=bills.firstOrNull{it.id==d.billId}
        YText((bill?.let{word("第${it.number}期","第${it.number}回")+" · "+it.date}?:word("账期资料待核查","対象請求を要確認"))+" · "+financeLabel(d.changeType.name)+" · "+FinancialDisplayFacts.localTime(java.time.LocalDateTime.parse(d.date+"T"+d.time),d.zoneId,LocalLanguage.current),11)
    }
}

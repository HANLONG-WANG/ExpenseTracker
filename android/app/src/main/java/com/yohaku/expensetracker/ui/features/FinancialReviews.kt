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

@Composable internal fun FinancialReadiness(readiness:RuleReadiness,title:String?=null) {
    when(readiness) {
        RuleReadiness.Complete->YText(word("计算条件已填写完整 · 尚需实际账单验证","計算条件入力済み・実際の請求での検証が必要"),12,Modifier.testTag("finance-rule-complete"),color=LocalYohaku.current.accent)
        is RuleReadiness.Incomplete->androidx.compose.foundation.layout.Column(Modifier.testTag("finance-rule-incomplete")) {
            YText(title?:word("规则尚缺以下资料","次の条件が不足しています"),14,color=LocalYohaku.current.warm)
            readiness.fields.forEach{YText("• "+financialIssueName(it),11)}
        }
        is RuleReadiness.Unsupported->{YText(word("此算法需使用手动计划","手動プランが必要"),14);YText(readiness.reason,11)}
    }
}

@Composable internal fun FinancialCalculationResult(result:Calculation<List<PaymentPeriod>>,currency:Currency,compact:Boolean=false) {
    when(result) {
        is Calculation.Incomplete->FinancialReadiness(RuleReadiness.Incomplete(result.fields),word("预测需要补充或核对","予測に必要な情報・確認"))
        is Calculation.Unsupported->YText(when(result.reason){
            "arrangement.samePoolMode"->financialIssueName(result.reason)
            "billing.singleRequiresOnePeriod"->word("一次付自动预测需明确单个账期；多账期请分别关联来源或保留手动计划。","一括払いの自動予測には単一の対象請求が必要です。複数請求は対象を分けるか手動プランを保持してください。")
            "loan.actualEventsRequireAdjustedPlan"->word("该模式的实际本金变动需先确认调整后的平台计划。","この方式での実元金の変動は、返済先の変更後の予定を先に確認してください。")
            "installment.periods"->word("规则未包含所选期数。","条件に選択した回数がありません。")
            "interest.changedMethodWithinPeriod"->word("本期内计费方式发生改变，请使用平台已知计划。","期間中に計算方式が変わっています。返済先の既知プランを使用してください。")
            "interest.monthlyRateBoundary"->word("月计费中途变更利率的归属未明确，请使用平台已知计划。","月の途中での利率変更の扱いが未確定です。返済先の既知プランを使用してください。")
            "interest.monthlyEventBalance"->word("月内逐日余额的月计方案需手动已知计划。","月内増減の月単位計算には既知の手動プランを使用してください。")
            "loan.manual"->word("手动模式请填写平台逐期计划。","手動方式では返済先の各回の予定を入力してください。")
            "loan.annuityRequiresRegularMonthlyInterest"->word("等额本息需常规月计息及逐月付款日；特殊约定请录入平台计划。","元利均等には通常の月単位利息と月ごとの支払日が必要です。特殊条件は返済先の予定を入力してください。")
            else->result.reason
        },12,color=LocalYohaku.current.warm)
        is Calculation.CannotSettle->{
            val title=word("无法按此金额结清","この金額では完済できません")
            val facts=listOf(word("本金","元金") to Money(currency,result.principalMinor).display(),word("本期费用","当期手数料") to Money(currency,result.feeMinor).display(),word("设定付款","設定支払額") to Money(currency,result.paymentMinor).display())
            if(compact)FinancialReviewSection(title){RecordFacts(facts)}else ThemeAuditPanel(title,showCaption=false){RecordFacts(facts)}
        }
        is Calculation.Ready->{
            YText(word("仅计算预览，不创建计划或付款。","計算プレビューのみ。プラン・支払は作成しません。"),11,color=LocalYohaku.current.muted)
            val periods=result.value.sortedBy{it.date}
            ArrangementRows(word("≈ 预计各期","≈ 各回の予測"),periods.map{ArrangementMoneyRow(it.date.toString(),it.principalMinor,it.feeMinor,it.totalMinor,null)},currency,
                basisId="trial",remainingByRow=periods.map{it.remainingPrincipalMinor},periodNumbers=periods.map{it.number},rowTag={"finance-trial-period-${periods[it].number}"})

        }
    }
}

// The scheduling check and the rule editor refer to the same missing payer by different keys.
private fun ruleIssueKey(code:String)=if(code=="billing.paymentAccount")"CARD_PAYMENT_ACCOUNT_REQUIRED" else code

@Composable internal fun RuleImpactRows(periods:List<ConfirmationPeriodImpact>,issues:List<String>,retained:List<ConfirmationRetainedFact>,currency:Currency) {
    val blockers=issues.map(::ruleIssueKey).distinct()
    fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:"—"
    @Composable fun status(code:String):String {
        val number=blockers.indexOf(ruleIssueKey(code))+1
        return if(number==0)confirmationReason(code)
            else word("待补资料","要確認")+if(blockers.size>1)" ($number)" else ""
    }
    blockers.forEachIndexed{i,code->
        YText((if(blockers.size>1)"(${i+1}) " else "")+confirmationReason(code),12,color=LocalYohaku.current.warm)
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

@Composable internal fun FinancialRuleReviewContent(r:FinancialRuleReview,vm:AppViewModel) {
    val refreshed by vm.financialReviewRefreshed.collectAsStateWithLifecycle()
    if(refreshed)FinanceRefreshed()
    val previous=r.before.finance.rules.cardRule(r.rule.accountId,r.rule.effectiveFrom,r.rule.mode.name)
        ?.let{vm.repository.json.decodeFromString<FinancialRuleVersion>(it.json)}
    YText(word("新版本","新バージョン")+" · "+r.version,12)
    val account=r.before.ledger.accounts.first{it.id==r.rule.accountId}
    FinancialReviewSection(account.name+" · "+financeLabel(r.rule.mode.name),Modifier.testTag("rule-impact-periods")) {
        YText(r.rule.effectiveFrom+(r.untilExclusive?.let{word(" 至 $it 前"," ～ $it の前日まで")}?:word(" 起"," から")),12)
        ConfirmationImpactFacts("rule.impact",r.periods,r.issues,r.retainedFacts,Currency.valueOf(account.currency))
    }
    r.rule.billingBaseId?.let{id->r.before.finance.storedRules.single{it.id==id}.let{base->
        YText(word("引用账户基础账期","参照する口座共通条件")+" · v"+base.version+" · "+base.effectiveFrom,12)
    }}
    r.rule.revolving?.percentagePayment?.let{p->
        val c=Currency.valueOf(account.currency)
        FinancialReviewSection(word("最低月还依据","最低返済額の根拠")){
            RecordFacts(listOf(word("来源","根拠") to financeLabel(p.source.name),
                word("余额取值","基準残高") to financeLabel(r.rule.revolving.tierBalanceDate?.name.orEmpty()),
                word("取整","端数処理") to (Money(c,p.roundingUnitMinor).display()+" · "+financeLabel(p.roundingMode)),
                word("可选付款日","選択できる返済日") to p.allowedPaymentDays.joinToString(" / "){if(it==31) "月末" else it.toString()}))
            p.tiers.forEach{tier->RecordFacts(listOf((tier.upToMinor?.let{"≤ "+Money(c,it).display()}?:word("剩余档","最終区分")) to (tier.rate.toBigDecimal().movePointRight(2).toPlainString()+"%")))}
        }
    }
    BillingExample(r.rule.billing,r.rule.effectiveFrom,r.before.ledger)
    when(val readiness=r.readiness) {
        is RuleReadiness.Incomplete->{
            val explained=r.issues.map(::ruleIssueKey).toSet()
            val fields=readiness.fields.filterNot{ruleIssueKey(it) in explained}
            if(fields.isNotEmpty())FinancialReadiness(RuleReadiness.Incomplete(fields))
        }
        else->FinancialReadiness(readiness)
    }
    val names=r.before.finance.storedRules.filter{it.mode==BILLING_BASE}.associate{it.id to ("v"+it.version+" · "+it.effectiveFrom)}+r.before.ledger.accounts.associate{it.id to it.name}+r.before.finance.bills.associate{bill->bill.id to ((r.before.finance.plans.firstOrNull{it.id==bill.planId}?.name?.plus(" · ").orEmpty())+word("第${bill.number}期","第${bill.number}回")+" · "+bill.date)}
    val unavailable=word("原资料待核查","元の情報を要確認")
    FinancialRuleChangeSummary(FinancialDisplayFacts.rule(previous,r.rule),r.before.ledger,Currency.valueOf(r.before.ledger.accounts.first{it.id==r.rule.accountId}.currency),referenceName={names[it]?:unavailable})
    YText(word("保存新版本不会覆盖已确认账单，也不会办理金融操作。","新バージョンを保存しても確定請求は書き換えず、金融手続きも行いません。"),11,color=LocalYohaku.current.muted)
    FinancialFullDetails { FinancialRuleFacts(r.rule,r.before.ledger,r.before.finance.bills) }
}

@Composable internal fun FinancialRuleReviewActions(r:FinancialRuleReview,vm:AppViewModel,onSaved:()->Unit) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val busy by vm.busy.collectAsStateWithLifecycle()
    YButton(word("确认保存规则版本","条件バージョンを保存"),{var saved=false;vm.execute(onSuccess={if(saved)onSaved()}) {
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

@Composable internal fun FinanceRefreshed()=YText(word("资料已变化，请确认重新计算的结果。","情報が変わりました。再計算した結果を確認してください。"),12,Modifier.testTag("finance-review-refreshed"),color=LocalYohaku.current.warm)

@Composable internal fun FinancialRuleFacts(rule:FinancialRuleVersion,s:BookSnapshot,bills:List<FinancialBillEntity> = emptyList(),currency:Currency=Currency.valueOf(s.accounts.first{it.id==rule.accountId}.currency)) {
    rule.technicalDefaultsVersion?.let{YText(word("技术默认版本","技術設定の既定版")+" v"+it,12)}
    if(rule.technicalSources.isNotEmpty())RecordFacts(rule.technicalSources.map{technicalFieldLabel(it.field) to technicalSourceLabel(it.source)})
    else if(rule.mode!=FinanceMode.SINGLE)YText(word("未记录技术参数来源","技術設定の根拠は未記録"),12)
    val values=rule.toForm(currency).values
    val names=listOf(
        "closing" to financialIssueName("billing.closingDay"),"closingIncluded" to financialIssueName("billing.closingBoundary"),
        "monthOffset" to financialIssueName("billing.paymentMonthOffset"),"payday" to financialIssueName("billing.paymentDay"),"bank" to financialIssueName("billing.paymentAccount"),
        "apr" to word("年率（%）","年利率（%）"),"frequency" to financialIssueName("interest.frequency"),"balance" to financialIssueName("interest.balanceBasis"),
        "includeStart" to financialIssueName("interest.includeStart"),"includeEnd" to financialIssueName("interest.includeEnd"),"yearDays" to financialIssueName("interest.yearDays"),
        "roundAt" to financialIssueName("interest.rounding"),"rounding" to financialIssueName("interest.roundingMode"),"first" to financialIssueName("interest.firstCharge"),
        "paymentMethod" to financialIssueName("revolving.method"),"payment" to financialIssueName("revolving.payment"),"tiers" to word("余额阶梯表","残高別コース表"),
        "rateTiers" to word("余额上限及比例（%）","上限残高と割合（%）"),"ruleSource" to word("规则来源","条件の根拠"),"paymentRound" to word("月还取整","月額の丸め"),"allowedDays" to word("可选付款日","選択可能な返済日"),"roundUnit" to word("取整单位","丸め単位"),"tierBalanceDate" to financialIssueName("revolving.tierBalanceDate"),"tiersIncludeFees" to financialIssueName("revolving.tierPaymentIncludesFees"),"automatic" to financialIssueName("revolving.automatic"),
        "periods" to financialIssueName("installment.supportedPeriods"),"feeMethod" to financialIssueName("installment.feeMethod"),"totalFee" to financialIssueName("installment.totalFee"),
        "totalRate" to word("总费率（%）","総料率（%）"),"feeTable" to word("每100单位费用表","100通貨単位当たり手数料表"),
        "principalRemainder" to financialIssueName("installment.principalRemainder"),"feeRemainder" to financialIssueName("installment.feeRemainder"),
        "loanMethod" to financialIssueName("loan.method"),"allocation" to financialIssueName("loan.allocation"),"unsupported" to word("特殊算法说明","特殊な計算条件"))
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
        RecordFacts(listOf(word("此版本曾填写的恢复条件","このバージョンの枠回復入力") to limitLabel(previous.name)))
        YText(word("此处保留原输入；实际额度预测采用“额度与恢复”的独立设置。","以前の入力記録です。実際の枠予測は「利用枠と回復」の個別設定を使用します。"),11,color=LocalYohaku.current.muted)
    }
    rule.deadlines.forEach{d->
        val bill=bills.firstOrNull{it.id==d.billId}
        YText((bill?.let{word("第${it.number}期","第${it.number}回")+" · "+it.date}?:word("账期资料待核查","対象請求を要確認"))+" · "+financeLabel(d.changeType.name)+" · "+FinancialDisplayFacts.localTime(java.time.LocalDateTime.parse(d.date+"T"+d.time),d.zoneId,LocalLanguage.current),11)
    }
}

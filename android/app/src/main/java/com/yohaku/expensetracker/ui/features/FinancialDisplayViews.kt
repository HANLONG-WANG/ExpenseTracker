package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.FinancialDisplayFacts.RuleLine
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.json.*

@Composable internal fun FinancialRuleChangeSummary(before:FinancialRuleVersion?,after:FinancialRuleVersion,s:BookSnapshot,currency:Currency=Currency.valueOf(s.book.currency),referenceName:(String)->String={id->s.accounts.firstOrNull{it.id==id}?.name?:id}) {
    val changes=remember(before,after){FinancialDisplayFacts.rule(before,after)}
    FinancialChangeSummary {
        YText(if(changes.firstVersion)word("第一次填写","初めて設定")else word("改了什么","変更点"),LocalYohaku.current.type.body)
        if(!changes.firstVersion&&changes.lines.all{it==RuleLine.EFFECTIVE||it==RuleLine.ZONE})YText(word("计算条件没有变化","計算条件に変更はありません"),LocalYohaku.current.type.body)
        val empty=word("未填写","未入力")
        val otherZone=changes.firstVersion&&after.zoneId!=defaultRuleZone(currency)
        (changes.lines+listOfNotNull(RuleLine.ZONE.takeIf{otherZone})).forEach{line->
            Column(Modifier.testTag("finance-rule-diff-${line.fields.first()}"),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                YText(ruleLineName(line,after),11,color=LocalYohaku.current.muted)
                val next=ruleLineValue(line,after,currency,referenceName)?:empty
                YText(if(before==null)next else (ruleLineValue(line,before,currency,referenceName)?:empty)+" → "+next,14)
            }
        }
    }
}

@Composable private fun ruleLineName(line:RuleLine,rule:FinancialRuleVersion):String=when(line) {
    RuleLine.BILLING_DAYS->word("账单日和扣款日","締日と引落日")
    RuleLine.PAYMENT_ACCOUNT->financialIssueName("billing.paymentAccount")
    RuleLine.BONUS->word("奖金月付款","ボーナス払い")
    RuleLine.PERIODS->word("可以分","選べる回数")
    RuleLine.FEE->word("总手续费","総手数料")
    RuleLine.LOAN_METHOD->word("怎么还","返済方式")
    RuleLine.RATE->financialIssueName("interest.annualRate")
    RuleLine.PAYMENT_METHOD->financialIssueName("revolving.method")
    RuleLine.PAYMENT->word("每月还款额","毎月の返済額")
    RuleLine.PERCENTAGE->word("每月按余额的比例还","毎月の返済割合")
    RuleLine.UNSUPPORTED->word("App 算不了的特殊算法","アプリで計算できない特殊条件")
    RuleLine.CLOSING_DAY_PURCHASES->word("账单日当天的消费","締日当日の利用")
    RuleLine.REST_DAYS->word("扣款日遇到休息日","引落日が休日の場合")
    RuleLine.BILLING_BASE->word("沿用账户的账单日设置","口座の締日設定を使用")
    RuleLine.FREQUENCY->financialIssueName("interest.frequency")
    RuleLine.BALANCE->financialIssueName("interest.balanceBasis")
    RuleLine.START_DAY->word("开始那天","開始日")
    RuleLine.END_DAY->word("截止那天","終了日")
    RuleLine.YEAR_DAYS->financialIssueName("interest.yearDays")
    RuleLine.FIRST_CHARGE->financialIssueName("interest.firstCharge")
    RuleLine.ROUND_AT->financialIssueName("interest.rounding")
    RuleLine.ROUNDING->word("零头怎么处理","端数の扱い")
    RuleLine.PRINCIPAL_REMAINDER->word("除不尽的本金","割り切れない元金")
    RuleLine.FEE_REMAINDER->word("除不尽的手续费","割り切れない手数料")
    RuleLine.TIER_FEES->financialIssueName("revolving.tierPaymentIncludesFees")
    RuleLine.TIER_BALANCE->financialIssueName("revolving.tierBalanceDate")
    RuleLine.ALLOCATION->word("还款先抵什么","返済額の充当順")
    RuleLine.AUTOMATIC->word("消费自动转循环还款","利用分を自動でリボに")
    RuleLine.DEADLINES->word("改付款方式的截止时间","支払方法の変更締切")
    RuleLine.LIMIT_RECOVERY->word("额度什么时候恢复","利用枠の回復時期")
    RuleLine.SOURCES->word("参数从哪来","設定の根拠")
    RuleLine.EFFECTIVE->word("从哪天起适用","適用開始日")
    RuleLine.ZONE->word("时区","タイムゾーン")
}

/** The whole answer on one line, or null while it is still blank. */
@Composable private fun ruleLineValue(line:RuleLine,rule:FinancialRuleVersion,currency:Currency,referenceName:(String)->String):String? {
    val billing=rule.billing;val installment=rule.installment;val revolving=rule.revolving
    val interest=revolving?.interest?:rule.loanInterest
    val stop=word("；","、")
    fun money(n:Long)=Money(currency,n).display()
    fun percent(raw:String)=raw.rateValue()?.movePointRight(2)?.stripTrailingZeros()?.toPlainString()?.plus("%")?:raw
    @Composable fun yesNo(v:Boolean?,yes:String=word("是","はい"),no:String=word("否","いいえ"))=v?.let{if(it)yes else no}
    @Composable fun tiers(rows:List<Pair<Long?,String>>):String? {
        val above=word("以上","それ以上")
        return rows.map{(upTo,value)->(upTo?.let{"≤ "+money(it)}?:above)+" "+value}.takeIf{it.isNotEmpty()}?.joinToString(stop)
    }
    return when(line) {
        RuleLine.BILLING_DAYS->billing?.let{billingDaysText(it)}
        RuleLine.PAYMENT_ACCOUNT->billing?.paymentAccountId?.let(referenceName)
        RuleLine.BONUS->rule.bonusPayments.map{word("${it.startMonth}/${it.startDay}–${it.endMonth}/${it.endDay} 的消费，${it.paymentMonth}/${it.paymentDay} 扣款","${it.startMonth}/${it.startDay}〜${it.endMonth}/${it.endDay} の利用は ${it.paymentMonth}/${it.paymentDay} 引落し")}.takeIf{it.isNotEmpty()}?.joinToString(stop)
        RuleLine.PERIODS->installment?.supportedPeriods?.takeIf{it.isNotEmpty()}?.sorted()?.let{word(it.joinToString("、")+" 期",it.joinToString("・")+"回")}
        RuleLine.FEE->when(installment?.feeMethod) {
            InstallmentFeeMethod.TOTAL_AMOUNT->installment.totalFeeMinor?.let(::money)
            InstallmentFeeMethod.TOTAL_RATE->installment.totalRate?.let{word("本金的 ","元金の ")+percent(it)}
            InstallmentFeeMethod.PER_HUNDRED_TABLE->installment.feeTable.map{word("${it.periods} 期每 100 收 ${it.feePerHundred}","${it.periods}回 100当たり${it.feePerHundred}")}.takeIf{it.isNotEmpty()}?.joinToString(stop)
            null->null
        }
        RuleLine.LOAN_METHOD->rule.loanMethod?.let{financeLabel(it.name)}
        RuleLine.RATE->interest?.annualRate?.let(::percent)
        RuleLine.PAYMENT_METHOD->revolving?.method?.let{financeLabel(it.name)}
        RuleLine.PAYMENT->if(revolving?.method==PaymentMethod.BALANCE_TIERS)tiers(revolving.tiers.map{it.upToMinor to money(it.paymentMinor)})else revolving?.paymentMinor?.let(::money)
        RuleLine.PERCENTAGE->revolving?.percentagePayment?.let{p->
            val monthEnd=word("月末","月末")
            listOfNotNull(tiers(p.tiers.map{it.upToMinor to percent(it.rate)}),
                word("按 ${money(p.roundingUnitMinor)} 取整，","${money(p.roundingUnitMinor)}単位・")+financeLabel(p.roundingMode),
                word("可选扣款日 ","選べる返済日 ")+p.allowedPaymentDays.joinToString(" / "){if(it==31)monthEnd else it.toString()},
                word("依据：","根拠：")+financeLabel(p.source.name)).joinToString(stop)
        }
        RuleLine.UNSUPPORTED->rule.unsupportedReason?.ifBlank{null}
        RuleLine.CLOSING_DAY_PURCHASES->yesNo(billing?.closingDayInCurrentBill,word("算本期","当期"),word("算下期","翌期"))
        RuleLine.REST_DAYS->when {
            billing?.shiftHolidays==true->word("周末和节假日都顺延","土日・祝日とも繰り下げ")
            billing?.shiftWeekend==true->word("周末顺延","土日のみ繰り下げ")
            billing?.shiftWeekend==false||billing?.shiftHolidays==false->word("不顺延","繰り下げない")
            else->null
        }
        RuleLine.BILLING_BASE->rule.billingBaseId?.let(referenceName)?:word("否","いいえ")
        RuleLine.FREQUENCY->interest?.frequency?.let{financeLabel(it.name)}
        RuleLine.BALANCE->interest?.balanceBasis?.let{financeLabel(it.name)}
        RuleLine.START_DAY->yesNo(interest?.includeStart,word("计息","利息あり"),word("不计息","利息なし"))
        RuleLine.END_DAY->yesNo(interest?.includeEnd,word("计息","利息あり"),word("不计息","利息なし"))
        RuleLine.YEAR_DAYS->interest?.yearDays?.toString()
        RuleLine.FIRST_CHARGE->interest?.firstCharge?.let{financeLabel(it.name)}
        RuleLine.ROUND_AT->interest?.rounding?.let{financeLabel(it.name)}
        RuleLine.ROUNDING->(installment?.roundingMode?:interest?.roundingMode)?.let{financeLabel(it)}
        RuleLine.PRINCIPAL_REMAINDER->(installment?.principalRemainder?:rule.loanPrincipalRemainder)?.let{financeLabel(it.name)}
        RuleLine.FEE_REMAINDER->installment?.feeRemainder?.let{financeLabel(it.name)}
        RuleLine.TIER_FEES->yesNo(revolving?.tierPaymentIncludesFees)
        RuleLine.TIER_BALANCE->revolving?.tierBalanceDate?.let{if(it==TierBalanceDate.PAYMENT_DATE)word("付款日前的余额","支払前の残高")else financeLabel(it.name)}
        RuleLine.ALLOCATION->(revolving?.allocation?:rule.allocation)?.let{financeLabel(it.name)}
        RuleLine.AUTOMATIC->yesNo(revolving?.automatic)
        RuleLine.DEADLINES->rule.deadlines.map{referenceName(it.billId)+" "+FinancialDisplayFacts.localTime(java.time.LocalDateTime.parse(it.date+"T"+it.time),zoneLabel(it.zoneId),LocalLanguage.current)}.takeIf{it.isNotEmpty()}?.joinToString(stop)
        RuleLine.LIMIT_RECOVERY->rule.limitRecovery?.let{limitLabel(it.name)}
        RuleLine.SOURCES->(rule.technicalSources.map{technicalFieldLabel(it.field)+" "+technicalSourceLabel(it.source)}+
            listOfNotNull(rule.technicalDefaultsVersion?.let{word("默认参数","既定の設定")+" v"+it})).takeIf{it.isNotEmpty()}?.joinToString(stop)
        RuleLine.EFFECTIVE->rule.effectiveFrom
        RuleLine.ZONE->zoneLabel(rule.zoneId)
    }
}

/** "每月 25 日结账，次月 10 日扣款"; only the parts that have been filled in. */
@Composable private fun billingDaysText(rule:BillingRule):String? {
    val closing=rule.closingDay?.let{if(it==31)word("每月月末结账","毎月末締め")else word("每月 $it 日结账","毎月${it}日締め")}
    val month=when(val offset=rule.paymentMonthOffset) {
        null->""
        0->word("当月","当月")
        1->word("次月","翌月")
        2->word("2 个月后的","翌々月")
        else->word("$offset 个月后的","${offset}か月後の")
    }
    val payment=rule.paymentDay?.let{if(it==31)month+word("月末扣款","末日引落し")else month+word(" $it 日扣款","${it}日引落し").let{text->if(month.isEmpty())text.trimStart()else text}}
    return listOfNotNull(closing,payment).takeIf{it.isNotEmpty()}?.joinToString(word("，","・"))
}

@Composable internal fun FinancialDateComparison(value:FinancialArrangementComparison,currency:Currency,s:BookSnapshot,accountName:(String)->String={id->s.accounts.firstOrNull{it.id==id}?.name?:id}) {
    val t=LocalYohaku.current
    var changesOnly by remember(value){mutableStateOf(true)}
    val rows=remember(value){FinancialDisplayFacts.dates(value.original,value.proposed)}
    YText(word("逐日对比","支払日ごとの比較"),t.type.section)
    if(!value.originalComplete||!value.proposedComplete)YText(word("有一边的付款没有列全，只比较已列出的日期。","片方の支払予定がそろっていないため、記載済みの日付だけを比較しています。"),t.type.body,Modifier.testTag("finance-comparison-incomplete"),color=t.warm)
    if(rows.any{it.changed}&&rows.any{!it.changed})YToggle(word("只看有变化的日期","変更のある日だけ表示"),changesOnly,{changesOnly=it},Modifier.testTag("finance-comparison-changes-only"))
    val visible=if(changesOnly&&rows.any{it.changed})rows.filter{it.changed}else rows
    if(rows.none{it.changed})YText(word("每个日期的金额和付款账户都没有变化。","各日付の金額・引落口座に変更はありません。"),t.type.body)
    val none=word("无","なし")
    fun money(n:Long?)=n?.let{Money(currency,it).display()}?:none
    val unknown=word("未知","不明")
    fun component(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
    val unassignedAccount=word("未定","未定")
    val tableRows=visible.map{row->
        val notes=mutableListOf<String>()
        // A missing side has no payment to compare;
        // the complete basis retains the new/removed payment's account and composition.
        if(row.before!=null&&row.after!=null) {
            val before=row.before;val after=row.after
            val oldAccounts=before.rows.groupBy{it.paymentAccountId}.mapValues{(_,rows)->rows.sumOf{it.totalMinor}}
            val newAccounts=after.rows.groupBy{it.paymentAccountId}.mapValues{(_,rows)->rows.sumOf{it.totalMinor}}
            fun accounts(values:Map<String?,Long>,amounts:Boolean)=values.entries.joinToString("、"){(id,n)->(id?.let(accountName)?:unassignedAccount)+if(amounts)" "+money(n)else ""}
            if(oldAccounts.keys!=newAccounts.keys)notes+=word("付款账户：","引落口座：")+accounts(oldAccounts,false)+" → "+accounts(newAccounts,false)
            else if(oldAccounts.size>1&&oldAccounts!=newAccounts)notes+=word("账户分配：","口座別金額：")+accounts(oldAccounts,true)+" → "+accounts(newAccounts,true)
            if(before.principalMinor!=after.principalMinor||before.feeMinor!=after.feeMinor) {
                fun composition(side:FinancialDisplayFacts.DateSide)=component(side.principalMinor)+"/"+component(side.feeMinor)
                notes+=word("本金/费用：","元金/費用：")+composition(before)+" → "+composition(after)
            }else if(before.rows.map{it.principalMinor to it.feeMinor}.groupingBy{it}.eachCount()!=after.rows.map{it.principalMinor to it.feeMinor}.groupingBy{it}.eachCount()) {
                notes+=word("当天各笔的本金和费用分法变了","その日の元金・手数料の内訳が変わりました")
            }
        }
        if(row.changed&&row.deltaMinor==0L&&notes.isEmpty())notes+=word("当天的付款拆分变了","その日の支払の分け方が変わりました")
        FinancialComparisonLine(row.date,money(row.before?.totalMinor),money(row.after?.totalMinor),
            (if(row.deltaMinor<0)"−"else if(row.deltaMinor>0)"+"else "")+Money(currency,kotlin.math.abs(row.deltaMinor)).display(),
            notes.joinToString("；"),row.changed)
    }
    if(tableRows.isNotEmpty())FinancialComparisonTable(tableRows)
    val unassigned=word("付款账户未定","引落口座未定")
    FinancialFullDetails(title=word("两边的逐期明细","両方の各回の明細")) {
        ArrangementRows(word("现在","変更前"),value.original,currency,value.originalUnscheduledPrincipalMinor.takeIf{value.originalComplete},"before",accountName={it?.let(accountName)?:unassigned})
        ArrangementRows(word("改后","変更後"),value.proposed,currency,value.proposedRemainingPrincipalMinor.takeIf{value.proposedComplete},"after",accountName={it?.let(accountName)?:unassigned})
    }
}

/** Listed bill amounts are not outstanding debt; preservation is based on the two snapshots. */
@Composable internal fun FinancialPlanChangeSummary(name:String,changes:FinancialDisplayFacts.PlanChanges,currency:Currency,summary:Boolean=true) {
    val facts:@Composable ()->Unit={
        if(name.isNotBlank())YText(name,LocalYohaku.current.type.section)
        val unknown=word("未知","不明")
        fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
        fun change(old:String?,next:String)=if(old!=null&&old!=next)"$old → $next"else next
        val noListed=word("没有","なし")
        fun first(side:FinancialDisplayFacts.PlanSide)=side.bills.minByOrNull{it.payment.date}?.let{it.payment.date+" · "+amount(it.payment.totalMinor.takeIf{_->it.totalKnown})}?:noListed
        RecordFacts(listOf(
            word("第一次付款","初回の支払") to change(changes.before?.let(::first),first(changes.after)),
            word("本金","元金") to change(changes.before?.let{amount(it.principalMinor)},amount(changes.after.principalMinor)),
            word("期数 / 合计","回数・合計") to change(changes.before?.let{"${it.bills.size} / ${amount(it.totalMinor)}"},"${changes.after.bills.size} / ${amount(changes.after.totalMinor)}"),
            word("其中息费","うち利息・手数料") to change(changes.before?.let{amount(it.feeMinor)},amount(changes.after.feeMinor))))
        if(!changes.after.complete)YText(word("后面还有没列出的期次，总费用和还清日期还不知道。","未記載の回があるため、総費用と完済日はまだ分かりません。"),LocalYohaku.current.type.body,Modifier.testTag("finance-plan-scope-incomplete"),color=LocalYohaku.current.warm)
        if(changes.before!=null) {
            RecordFacts(listOfNotNull((word("保留不变的账单","そのまま残る請求") to (changes.retainedConfirmed+changes.retainedOther).toString()).takeIf{changes.retainedConfirmed+changes.retainedOther>0},
                (word("不再需要的预测期次","不要になる予測の回") to changes.withdrawn.toString()).takeIf{changes.withdrawn>0}))
        }
    }
    if(summary)FinancialChangeSummary {facts()}else facts()
}

@Composable internal fun FinancialFieldChanges(changes:List<FinancialDisplayFacts.RuleDifference>,currency:Currency,first:Boolean=false) {
    val unknown=word("未知","不明")
    val removed=word("已移除","削除済み")
    val empty=word("未填写","未入力")
    val yes=word("是","はい");val no=word("否","いいえ")
    changes.forEach{change->
        val key=change.fieldKey
        fun value(v:JsonElement?):String {
            if(v==null)return removed
            val raw=(v as? JsonPrimitive)?.contentOrNull?:return unknown
            if(raw.isBlank())return empty
            if(key.endsWith("Minor"))return Money(currency,raw.toLong()).display()
            if(raw=="true")return yes
            if(raw=="false")return no
            return raw
        }
        @Composable fun display(v:JsonElement?,previous:Boolean=false)=when {
            v==null&&previous->word("原无此项","元の項目なし")
            key in setOf("sharing","usageBasis","usageStart","recovery")&&v!=null->limitLabel(v.jsonPrimitive.contentOrNull)
            key=="sourceDate"->when(v?.jsonPrimitive?.contentOrNull){"TRANSACTION"->word("交易当天","取引日");"ACCOUNT_POSTING"->word("入账那天","口座計上日");else->value(v)}
            else->value(v)
        }
        val before=display(change.before,previous=true);val after=display(change.after)
        val label=when(key){"totalMinor"->word("总额度","総枠");"openingMinor"->word("期初循环欠款","期首の循環残高");"principalMinor"->word("转入的本金","移した元金");"sourceDate"->word("新消费从哪天算","新しい利用の起算日");else->com.yohaku.expensetracker.ui.features.command.fieldName(key)}
        RecordFacts(listOf(label to if(first)after else "$before → $after"))
    }
}

@Composable internal fun FinancialPoolScopeFacts(scope:FinancialDisplayFacts.PoolScope,currency:Currency) {
    RecordFacts(listOf(word("期初循环欠款","期首の循環残高") to ((scope.beforeOpeningMinor?.takeIf{it!=scope.openingMinor}?.let{Money(currency,it).display()+" → "}).orEmpty()+Money(currency,scope.openingMinor).display()),
        word("计入的消费和还款","含まれる利用・返済") to word("${scope.sources} 笔","${scope.sources} 件"),word("保留不变的账单","そのまま残る請求") to word("${scope.retained} 张","${scope.retained} 件")))
}


@Composable internal fun FinancialTime(value:java.time.Instant,zone:java.time.ZoneId,semanticId:String,record:Boolean=false) {
    YText((if(record)word("记录时间：","記録日時：")else "")+FinancialDisplayFacts.time(value,zone,com.yohaku.expensetracker.ui.theme.LocalLanguage.current),11,
        Modifier.testTag("finance-time-$semanticId"))
}

@Composable internal fun FinancialTimeField(value:String,zone:java.time.ZoneId,owner:YDateSelection?,onOwner:(YDateSelection?)->Unit,onChange:(String)->Unit) {
    val instant=java.time.Instant.parse(value)
    val local=instant.atZone(zone).toLocalDateTime()
    androidx.compose.foundation.layout.Column(Modifier.testTag("finance-time-applied")) {
        YDateFields(listOf(YDateField("appliedAt",word("实际办理时间","実際の手続き時刻"),local.toString())),owner,onOwner,{_,raw->
            val edited=java.time.LocalDateTime.parse(raw)
            // Opening/closing a calendar, or selecting the existing minute, never rewrites seconds/nanos.
            val next=financialEditedTime(value,edited,zone)
            if(next!=value)onChange(next)
        },displayValues=listOf(FinancialDisplayFacts.time(instant,zone,com.yohaku.expensetracker.ui.theme.LocalLanguage.current)),group="application-time")
    }
}

@Composable internal fun FinancialLimitRelationship(config:com.yohaku.expensetracker.data.db.CreditLimitConfigEntity?,currency:Currency,omitCaps:Set<String> = emptySet()) {
    FinancialLimitRelationship(FinancialDisplayFacts.limitRelationship(config),currency,omitCaps)
}

@Composable internal fun FinancialLimitRelationship(facts:FinancialDisplayFacts.LimitRelationship,currency:Currency,omitCaps:Set<String> = emptySet()) {
    fun amount(value:Long?)=value?.let{Money(currency,it).display()}
    val unknown=word("未知","不明")
    androidx.compose.foundation.layout.Column(Modifier.testTag("finance-limit-relationship")) {
        when(facts.sharing) {
            "TOTAL_ONLY"->YText(word("分期与循环还款共用总额度","分割・リボが共用する総枠")+if("totalMinor" !in omitCaps)" "+(amount(facts.total)?:unknown)else"",12)
            "SEPARATE_CAPS"->{
                RecordFacts(listOf(Triple("totalMinor",word("总额度","総枠"),facts.total),Triple("installmentMinor",word("└ 分期上限","└ 分割の上限"),facts.installment),Triple("revolvingMinor",word("└ 循环还款上限","└ リボの上限"),facts.revolving)).filterNot{it.first in omitCaps}.map{it.second to (amount(it.third)?:unknown)})
            }
            "SHARED_SUBPOOL"->{
                RecordFacts(listOf(Triple("totalMinor",word("总额度","総枠"),facts.total),Triple("combinedMinor",word("└ 分期与循环还款共用","└ 分割・リボ共通"),facts.combined)).filterNot{it.first in omitCaps}.map{it.second to (amount(it.third)?:unknown)})
            }
            else->YText(if(facts.configured)word("额度关系未知","枠の関係は不明")else word("额度关系未设置","枠の関係は未設定"),12)
        }
    }
}

/** Called only by an actual date/time edit, never by presentation or recomposition. */
internal fun financialEditedTime(original:String,edited:java.time.LocalDateTime,zone:java.time.ZoneId):String {
        val local=java.time.Instant.parse(original).atZone(zone).toLocalDateTime()
        return if(edited.withSecond(0).withNano(0)==local.withSecond(0).withNano(0))original else edited.atZone(zone).toInstant().toString()
    }

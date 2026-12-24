package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.rateValue
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.command.fieldName
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.json.*

@Composable internal fun FinancialRuleChangeSummary(changes:FinancialDisplayFacts.RuleChanges,s:BookSnapshot,currency:Currency=Currency.valueOf(s.book.currency),referenceName:(String)->String={id->s.accounts.firstOrNull{it.id==id}?.name?:id}) {
    FinancialChangeSummary {
        YText(if(changes.firstVersion)word("第一次填写","初めて設定")else word("改了什么","変更点"),LocalYohaku.current.type.body)
        val conditions=changes.fields.filterNot{it.fieldKey in setOf("effectiveFrom","zoneId","version","mode")}
        if(conditions.isEmpty()&&!changes.firstVersion)YText(word("计算条件没有变化","計算条件に変更はありません"),LocalYohaku.current.type.body)
        val visible=if(changes.firstVersion)conditions.filter{it.fieldKey in setOf("billing.closingDay","billing.paymentDay","billing.paymentAccountId","installment.feeMethod","installment.totalFeeMinor","installment.totalRate","revolving.interest.annualRate","revolving.method","revolving.paymentMinor","loanMethod","loanInterest.annualRate","unsupportedReason")||listOf("installment.supportedPeriods.","installment.feeTable.","revolving.tiers.","revolving.percentagePayment.","bonusPayments.").any{prefix->it.fieldKey.startsWith(prefix)}}else conditions
        visible.forEach{d->
            val key=d.fieldKey.substringAfterLast('.')
            Column(Modifier.testTag("finance-rule-diff-${d.fieldKey}"),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                val parts=d.fieldKey.split('.').map{if(it.toIntOrNull()!=null)(it.toInt()+1).toString()else if(it=="billId")word("对应账期","対象請求")else if(it=="changeType")word("变更方式","変更方式")else if(it=="time")word("截止时间","締切時刻")else if(it=="annualRate")word("年率（%）","年利率（%）")else if(it=="totalRate")word("总费率（%）","総料率（%）")else fieldName(it)}
                YText(when(d.fieldKey){
                    "billing.paymentAccountId"->financialIssueName("billing.paymentAccount")
                    "billing.closingDay","billing.paymentDay"->financialIssueName(d.fieldKey)
                    else->parts.joinToString(" · ")
                },11,color=LocalYohaku.current.muted)
                val before=ruleDisplayValue(d.before,key,currency,referenceName);val after=ruleDisplayValue(d.after,key,currency,referenceName)
                YText(if(changes.firstVersion)after else "$before → $after",14)
            }
        }
        changes.fields.filter{it.fieldKey in setOf("effectiveFrom","zoneId","mode")}.forEach{d->
            YText(fieldName(d.fieldKey)+" · "+(if(changes.firstVersion)""else ruleDisplayValue(d.before,d.fieldKey,currency,referenceName)+" → ")+ruleDisplayValue(d.after,d.fieldKey,currency,referenceName),12)
        }
    }
}

@Composable private fun ruleDisplayValue(value:JsonElement?,key:String,currency:Currency,referenceName:(String)->String):String {
    if(key=="upToMinor"&&value==JsonNull)return word("无上限","上限なし")
    if(value==null)return word("已移除","削除済み")
    val raw=(value as? JsonPrimitive)?.contentOrNull
    if(raw==null)return word("未填写","未入力")
    if(key in setOf("annualRate","totalRate","rate")) {
        val rate=raw.rateValue() ?: return word("无效费率","無効な料率")+" · "+raw
        return rate.movePointRight(2).stripTrailingZeros().toPlainString()+"%"
    }
    if(raw.isEmpty())return word("未填写","未入力")
    if(key=="source" && raw in listOf("RULE_PAGE","USER_DESCRIPTION"))return financeLabel(raw)
    if(key=="field")return technicalFieldLabel(raw)
    if(key=="source")com.yohaku.expensetracker.domain.finance.TechnicalSource.entries.firstOrNull{it.name==raw}?.let{return technicalSourceLabel(it)}
    if(key in setOf("billingBaseId","paymentAccountId","billId"))return referenceName(raw)
    if(key.endsWith("Minor"))return Money(currency,raw.toLong()).display()
    if(raw=="true")return word("是","はい")
    if(raw=="false")return word("否","いいえ")
    if(key in setOf("frequency","balanceBasis","rounding","roundingMode","firstCharge","method","allocation","feeMethod","principalRemainder","feeRemainder","loanMethod","loanPrincipalRemainder","mode","changeType"))return financeLabel(raw)
    if(key=="tierBalanceDate")return if(raw=="LAST_BORROWING")financeLabel(raw)else if(raw=="BILL_CLOSING")word("计费截止余额","計算終了時点の残高")else word("付款日前余额","支払前残高")
    if(key=="limitRecovery")return limitLabel(raw)
    return raw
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
    fun money(n:Long?)=n?.let{Money(currency,it).display()}?:"—"
    val unknown=word("未知","不明")
    fun component(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
    val unassignedAccount=word("未定","未定")
    val tableRows=visible.map{row->
        val notes=mutableListOf<String>()
        // A missing side has no payment to compare. The dash and legend describe it;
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
                RecordFacts(listOf(Triple("totalMinor",word("总额度上限","総枠上限"),facts.total),Triple("installmentMinor",word("分期子额度上限","分割個別枠上限"),facts.installment),Triple("revolvingMinor",word("循环还款子额度上限","リボ個別枠上限"),facts.revolving)).filterNot{it.first in omitCaps}.map{it.second to (amount(it.third)?:unknown)})
                YText(word("各子额度仍受总额度约束，不能相加使用。","各個別枠も総枠の制限を受け、合算して利用できません。"),11)
            }
            "SHARED_SUBPOOL"->{
                RecordFacts(listOf(Triple("totalMinor",word("总额度上限","総枠上限"),facts.total),Triple("combinedMinor",word("其中：分期与循环还款共用子额度","うち分割・リボの共通枠"),facts.combined)).filterNot{it.first in omitCaps}.map{it.second to (amount(it.third)?:unknown)})
                YText(word("共用子额度包含在总额度内，分期与循环还款共同使用。","共通の個別枠は総枠の内枠です。分割・リボで共用します。"),11)
            }
            else->YText(if(facts.configured)word("额度关系未知，不推定独立子额度。","枠の関係が不明です。独立した個別枠とは推定しません。")else word("额度关系尚未配置。","枠の関係は未設定です。"),12)
        }
    }
}

/** Called only by an actual date/time edit, never by presentation or recomposition. */
internal fun financialEditedTime(original:String,edited:java.time.LocalDateTime,zone:java.time.ZoneId):String {
        val local=java.time.Instant.parse(original).atZone(zone).toLocalDateTime()
        return if(edited.withSecond(0).withNano(0)==local.withSecond(0).withNano(0))original else edited.atZone(zone).toInstant().toString()
    }

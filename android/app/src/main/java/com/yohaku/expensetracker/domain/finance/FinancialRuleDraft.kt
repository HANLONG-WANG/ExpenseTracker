package com.yohaku.expensetracker.domain.finance

import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import kotlinx.serialization.Serializable

internal val technicalDefaults = mapOf("balance" to "EVENT_BALANCE","includeStart" to "false","includeEnd" to "true",
    "yearDays" to "365","roundAt" to "PERIOD_TOTAL","rounding" to "DOWN","first" to "NORMAL",
    "allocation" to "FEES_FIRST","principalRemainder" to "LAST","feeRemainder" to "LAST")

internal fun newRuleDraft(mode:FinanceMode,effective:String,zone:String):FinancialRuleDraft {
    val keys = when(mode) {
        FinanceMode.SINGLE -> emptySet()
        FinanceMode.INSTALLMENT -> setOf("principalRemainder","feeRemainder","rounding")
        FinanceMode.FIXED_LOAN -> technicalDefaults.keys - "feeRemainder"
        else -> technicalDefaults.keys - setOf("principalRemainder","feeRemainder")
    }
    val defaults = technicalDefaults.filterKeys { it in keys }
    return FinancialRuleDraft(mode, mapOf("effective" to effective,"zone" to zone) + defaults,
        defaultsVersion=1.takeIf { defaults.isNotEmpty() },
        sources=defaults.keys.associateWith { TechnicalSource.SYSTEM_DEFAULT })
}

/** Text remains editable until preview; invalid text is never converted to an unknown/zero. */
@Serializable internal data class FinancialRuleDraft(val mode:FinanceMode,val values:Map<String,String> = emptyMap(),val deadlines:List<ChangeDeadline> = emptyList(),val defaultsVersion:Int?=null,val sources:Map<String,TechnicalSource> = emptyMap()) {
    operator fun get(key:String)=values[key].orEmpty()
    fun with(key:String,value:String):FinancialRuleDraft {
        if(key=="frequency"&&value=="MONTHLY"&&get("roundAt")=="EACH_DAY") {
            return copy(values=values+mapOf(key to value,"roundAt" to "PERIOD_TOTAL"),
                sources=sources+("roundAt" to TechnicalSource.SYSTEM_DEFAULT))
        }
        return copy(values=values+(key to value), sources=when {
            key !in technicalDefaults -> sources
            value.isBlank() -> sources-key
            else -> sources+(key to TechnicalSource.USER_EDITED)
        })
    }
    /** Fields of a tiered monthly payment that [build] cannot do without. */
    fun missingPaymentTiers(currency:Currency):List<String> {
        if(get("paymentMethod")!=PaymentMethod.BALANCE_TIERS.name)return emptyList()
        val percent=get("tierType")=="PERCENT"
        val key=if(percent)"rateTiers" else "tiers"
        fun amount(text:String)=runCatching{Money.parse(text.trim(),currency)}.isSuccess
        // An untouched amount table is an incomplete rule, which may be saved; a half-filled one cannot be read.
        val filled=if(get(key).isBlank())!percent else get(key).split(',').all{row->
            val bound=row.substringBefore(':').trim();val value=row.substringAfter(':',"")
            (bound=="*"||amount(bound))&&if(percent)value.trim().toBigDecimalOrNull()!=null else amount(value)
        }
        return listOfNotNull(key.takeUnless{filled})+if(percent)listOf("roundUnit","paymentRound","allowedDays","ruleSource").filter{get(it).isBlank()}else emptyList()
    }
    private fun optional(key:String)=get(key).takeIf{it.isNotBlank()}
    private fun integer(key:String)=optional(key)?.let{it.toIntOrNull()?:error("请输入整数 / 整数を入力してください")}
    private fun amount(key:String,currency:Currency)=optional(key)?.let{Money.parse(it,currency).minor}
    private inline fun <reified E:Enum<E>> choice(key:String):E?=optional(key)?.let{enumValueOf<E>(it)}
    private fun boolean(key:String):Boolean?=optional(key)?.let{it.toBooleanStrict()}
    fun build(bookId:String,accountId:String,currency:Currency):FinancialRuleVersion {
        val interest=InterestRule(optional("apr")?.let{(it.toBigDecimalOrNull()?:error("请输入有效年率 / 有効な年利率を入力してください")).movePointLeft(2).toPlainString()},
            choice("frequency"),choice("balance"),boolean("includeStart"),boolean("includeEnd"),integer("yearDays"),choice("roundAt"),optional("rounding"),choice("first"))
        val percent=if(get("tierType")=="PERCENT" && get("paymentMethod")=="BALANCE_TIERS") {
            val rows=get("rateTiers").split(',').map{entry->
                val bound=entry.substringBefore(':')
                RateTier(if(bound=="*")null else Money.parse(bound,currency).minor,
                    requireNotNull(entry.substringAfter(':').toBigDecimalOrNull()){"请输入分档比例 / 区分の割合を入力してください"}.movePointLeft(2).toPlainString())
            }
            PercentagePayment(rows,requireNotNull(amount("roundUnit",currency)){"请填写月还取整单位 / 月額の丸め単位を入力してください"},get("paymentRound"),
                get("allowedDays").split(',').map{requireNotNull(it.trim().toIntOrNull()){"请核对可选付款日 / 選択可能な返済日を確認してください"}},requireNotNull(choice<RuleEvidence>("ruleSource")){"请选择规则来源 / 条件の根拠を選択してください"})
        }else null
        val revolving=RevolvingRule(interest,choice("paymentMethod"),amount("payment",currency),optional("tiers")?.takeIf{percent==null}?.split(',')?.map{entry->
            val fields=entry.trim().split(':')
            require(fields.size==2){"阶梯格式为上限:月金额，末档用 * / 残高上限:月額の形式、最終区分は *"}
            PaymentTier(if(fields[0].trim()=="*")null else Money.parse(fields[0],currency).minor,Money.parse(fields[1],currency).minor)
        }.orEmpty(),if(percent!=null)true else boolean("tiersIncludeFees"),choice("allocation"),if(mode==FinanceMode.REVOLVING)boolean("automatic") else null,choice("tierBalanceDate"),percent)
        val installment=InstallmentRule(optional("periods")?.split(',')?.map{it.trim().toIntOrNull()?:error("请输入逗号分隔的期数 / 回数をカンマ区切りで入力してください")}.orEmpty(),
            choice("feeMethod"),amount("totalFee",currency),optional("totalRate")?.let{(it.toBigDecimalOrNull()?:error("请输入有效费率 / 有効な料率を入力してください")).movePointLeft(2).toPlainString()},
            optional("feeTable")?.split(',')?.map{entry->val fields=entry.trim().split(':');require(fields.size==2){"费用表格式为期数:每100单位费用 / 回数:100通貨単位当たり手数料の形式で入力してください"}
                InstallmentFee(fields[0].trim().toIntOrNull()?:error("期数必须是整数 / 回数は整数です"),fields[1].trim())}.orEmpty(),
            choice("principalRemainder"),choice("feeRemainder"),optional("rounding"))
        return FinancialRuleVersion("",bookId,accountId,mode,get("effective"),get("zone"),
            if(mode in listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)||mode==FinanceMode.CREDIT_LINE && listOf("closing","closingIncluded","monthOffset","payday","bank","shiftWeekend","shiftHolidays").any{get(it).isNotBlank()})BillingRule(integer("closing"),boolean("closingIncluded"),integer("monthOffset"),integer("payday"),optional("bank"),boolean("shiftWeekend"),boolean("shiftHolidays"))else null,
            if(mode==FinanceMode.INSTALLMENT)installment else null,if(mode in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE))revolving else null,
            if(mode==FinanceMode.FIXED_LOAN)choice("loanMethod")else null,if(mode==FinanceMode.FIXED_LOAN)interest else null,
            if(mode==FinanceMode.FIXED_LOAN||revolving.allocation!=null)choice("allocation")else null,null,optional("unsupported"),loanPrincipalRemainder=choice("principalRemainder"),deadlines=deadlines,technicalDefaultsVersion=defaultsVersion,technicalSources=sources.map{TechnicalParameter(it.key,it.value)},bonusPayments=if(mode==FinanceMode.SINGLE)(0..1).filter{get("bonus${it}Enabled")=="true"}.map{i->BonusPaymentWindow(integer("bonus${i}StartMonth")?:0,integer("bonus${i}StartDay")?:0,integer("bonus${i}EndMonth")?:0,integer("bonus${i}EndDay")?:0,integer("bonus${i}PaymentMonth")?:0,integer("bonus${i}PaymentDay")?:0)}else emptyList()).also { it.requireValidRates() }
    }
}

internal fun FinancialRuleVersion.toForm(currency:Currency):FinancialRuleDraft {
    val values=mutableMapOf("effective" to effectiveFrom,"zone" to zoneId)
    fun put(key:String,value:Any?){if(value!=null)values[key]=value.toString()}
    fun amount(key:String,value:Long?)=put(key,value?.let{Money(currency,it).decimal.toPlainString()})
    billing?.let{put("closing",it.closingDay);put("closingIncluded",it.closingDayInCurrentBill);put("monthOffset",it.paymentMonthOffset);put("payday",it.paymentDay);put("bank",it.paymentAccountId);put("shiftWeekend",it.shiftWeekend);put("shiftHolidays",it.shiftHolidays)}
    bonusPayments.forEachIndexed{i,w->put("bonus${i}Enabled",true);put("bonus${i}StartMonth",w.startMonth);put("bonus${i}StartDay",w.startDay);put("bonus${i}EndMonth",w.endMonth);put("bonus${i}EndDay",w.endDay);put("bonus${i}PaymentMonth",w.paymentMonth);put("bonus${i}PaymentDay",w.paymentDay)}
    val interest=revolving?.interest?:loanInterest
    interest?.let{put("apr",it.annualRate?.let { rate -> rate.rateValue()?.movePointRight(2)?.toPlainString() ?: rate });put("frequency",it.frequency);put("balance",it.balanceBasis)
        put("includeStart",it.includeStart);put("includeEnd",it.includeEnd);put("yearDays",it.yearDays);put("roundAt",it.rounding);put("rounding",it.roundingMode);put("first",it.firstCharge)}
    revolving?.let{put("paymentMethod",it.method);amount("payment",it.paymentMinor);put("tiers",it.tiers.joinToString(","){tier->(tier.upToMinor?.let{n->Money(currency,n).decimal.toPlainString()}?:"*")+":"+Money(currency,tier.paymentMinor).decimal.toPlainString()});put("tiersIncludeFees",it.tierPaymentIncludesFees);put("tierBalanceDate",it.tierBalanceDate);put("allocation",it.allocation);put("automatic",it.automatic)}
    revolving?.percentagePayment?.let{p->
        put("tierType","PERCENT");put("rateTiers",p.tiers.joinToString(","){(it.upToMinor?.let{n->Money(currency,n).decimal.toPlainString()}?:"*")+":"+it.rate.toBigDecimal().movePointRight(2).stripTrailingZeros().toPlainString()})
        amount("roundUnit",p.roundingUnitMinor);put("paymentRound",p.roundingMode)
        put("allowedDays",p.allowedPaymentDays.joinToString(","));put("ruleSource",p.source)
    }
    installment?.let{put("periods",it.supportedPeriods.joinToString(","));put("feeMethod",it.feeMethod);amount("totalFee",it.totalFeeMinor);put("totalRate",it.totalRate?.let { rate -> rate.rateValue()?.movePointRight(2)?.toPlainString() ?: rate });put("feeTable",it.feeTable.joinToString(","){f->"${f.periods}:${f.feePerHundred}"});put("principalRemainder",it.principalRemainder);put("feeRemainder",it.feeRemainder);put("rounding",it.roundingMode)}
    put("loanMethod",loanMethod);put("principalRemainder",loanPrincipalRemainder?:installment?.principalRemainder);put("allocation",allocation?:revolving?.allocation);put("recovery",limitRecovery);put("unsupported",unsupportedReason)
    return FinancialRuleDraft(mode,values,deadlines,technicalDefaultsVersion,technicalSources.associate{it.field to it.source})
}

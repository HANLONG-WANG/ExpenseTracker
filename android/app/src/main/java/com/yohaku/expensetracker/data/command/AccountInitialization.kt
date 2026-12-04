package com.yohaku.expensetracker.data.command

import com.yohaku.expensetracker.data.repository.*
import kotlinx.serialization.json.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*

internal data class AccountInitialization(
    val book:String,val name:String,val type:AccountType,val opening:Money,val date:String,
    val cardDefault:String?,val reminder:Boolean?,val base:BillingRule?,val modes:List<FinancialRuleDraft>,
    val totalLimit:Long?,val firstBill:KnownBillInput?,val openingMode:FinanceMode
)

internal typealias AccountInitializationReview = LocalFinanceReview<AccountInitialization>
internal data class LocalFinanceReview<T>(val input:T,val plan:CommandPlan,val normalized:NormalizedPlan,val model:ConfirmationModel)

internal fun AccountInitialization.steps() = buildList {
    val currency=opening.currency
    val zone=if(currency==Currency.CNY)"Asia/Shanghai" else "Asia/Tokyo"
    val account=encoded(CommandRef("card","account"))
    val limit=totalLimit?.let { JsonObject(encoded(CreditLimitInput("",it,null,null,null,null,date,date,null,null,null,null,null,zone)).jsonObject-"accountId") }
    add(CommandStep("card","account.save",1,encoded(AccountCommandInput(name,currency.name,opening.minor,date,type=type.name,
        creditLimit=limit,defaultCardPayment=cardDefault,statementReminderEnabled=reminder)).jsonObject))
    base?.let{rule("base",account,FinancialRuleVersion("",book,"",if(type==AccountType.LOAN)FinanceMode.CREDIT_LINE else FinanceMode.SINGLE,
        date,zone,billing=it,billingBaseOnly=true),false)}
    modes.forEach{rule(it.mode.name.lowercase(),account,it.build(book,"",currency).copy(billing=null),base!=null)}
    firstBill?.let{
        val manual=ManualFinancialPlanInput("",name,openingMode,listOf(it),opening=true)
        add(CommandStep("opening","financialManualPlan.save",1,JsonObject(encoded(manual).jsonObject+("accountId" to account))))
    }
}

private fun MutableList<CommandStep>.rule(id:String,account:JsonElement,value:FinancialRuleVersion,inherit:Boolean) {
    val definition=encoded(value).jsonObject-setOf("id","bookId","accountId")
    val linked=if(inherit)definition+("billingBaseId" to encoded(CommandRef("base","rule")))else definition
    add(CommandStep(id,"financialRule.addVersion",1,encoded(RuleCommandInput(account,JsonObject(linked))).jsonObject))
}

internal fun billingRevisionSteps(base:FinancialRuleVersion,modes:List<FinancialRuleVersion>)=buildList {
    val account=JsonPrimitive(base.accountId)
    rule("base",account,base,false)
    for(mode in modes)rule(mode.mode.name.lowercase(),account,mode.copy(effectiveFrom=base.effectiveFrom,billing=mode.billing.takeIf{mode.billingBaseId!=null},billingBaseId=null),true)
}

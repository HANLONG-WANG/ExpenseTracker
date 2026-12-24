package com.yohaku.expensetracker.ui.features.command

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.ui.components.YText
import com.yohaku.expensetracker.ui.features.RecordFacts
import com.yohaku.expensetracker.ui.features.receiptCurrencyText
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.json.*

/** Display the saved proposal itself. A deferred draft is not a set of existing ledger targets.
 * Do not infer attachments from sibling steps: attachSource targets a record, not this draft. */
@Composable internal fun CommandDraftPreview(step:StepEffect,s:BookSnapshot,model:ConfirmationModel) {
    val draft=step.objects.firstOrNull{it.type=="entryDraft"}?.after as? JsonObject?:return
    fun text(key:String)=draft[key]?.jsonPrimitive?.contentOrNull?.takeIf{it.isNotBlank()}
    fun accountCurrency(key:String):String? {
        val id=text(key)?:return null
        return s.accounts.firstOrNull{it.id==id}?.currency?:(model.steps.flatMap{it.objects}+model.net)
            .firstOrNull{it.type=="account"&&it.key==id}?.let{(it.after as? JsonObject)?:it.before as? JsonObject}
            ?.get("currency")?.jsonPrimitive?.contentOrNull
    }
    fun amount(key:String,currency:String?)=text(key)?.let{if(currency==null)it else receiptCurrencyText(it,currency)}
    fun name(key:String)=text(key)?.let{resolveName(it,s,model)}
    val currency=text("originalCurrency")?:accountCurrency("accountId")
    val transfer=text("kind")=="TRANSFER"
    // The fields the form cannot be saved without; whatever is empty is named on one line.
    val needed=buildList {
        add(Triple(word("金额","金額"),amount("amount",currency),"amount"))
        add(Triple(if(transfer)word("转出账户","出金口座")else word("账户","口座"),name("accountId"),"account"))
        if(!transfer)add(Triple(word("分类","カテゴリ"),name("categoryId"),"category"))
        add(Triple(word("日期","日付"),text("date"),"date"))
        if(transfer) {
            add(Triple(word("转入账户","入金口座"),name("toAccountId"),"toAccount"))
            if(accountCurrency("toAccountId").let{it!=null&&it!=currency}||text("toAmount")!=null)add(Triple(word("转入金额","入金額"),amount("toAmount",accountCurrency("toAccountId")),"toAmount"))
        }
    }
    Column(Modifier.testTag("command-draft-preview-${step.stepId}")) {
        DraftPreviewFact(word("种类","種類"),fieldValue((draft["kind"]?:JsonNull) to null,"kind",s.book.currency,s,model),"kind")
        needed.forEach{(label,value,tag)->if(value!=null)DraftPreviewFact(label,value,tag)}
        text("merchant")?.let{DraftPreviewFact(word("商户","お店"),it,"merchant")}
        text("note")?.let{DraftPreviewFact(word("备注","メモ"),it,"note")}
        if(transfer)text("toDate")?.let{DraftPreviewFact(word("到账日期","入金日"),it,"toDate")}
        amount("accountAmount",accountCurrency("accountId"))?.let{DraftPreviewFact(word("账户币金额","口座通貨額"),it,"accountAmount")}
        amount("baseAmount",s.book.currency)?.let{DraftPreviewFact(word("账本币金额","基準通貨額"),it,"baseAmount")}
        text("settlementDate")?.takeIf{it!=text("date")}?.let{DraftPreviewFact(word("入账日期","計上日"),it,"settlementDate")}
        for(key in listOf("originalEventId","activityId","occurrenceId","reserveId","cardPaymentChoice","cardPaymentPeriods","cardPaymentMonth","cardPaymentFee","feeAmount","manualRate")) {
            if(text(key)!=null) {
                val label=when(key){"feeAmount"->word("手续费","手数料");"cardPaymentFee"->word("付款费用","支払手数料");else->fieldName(key)}
                val value=when(key){"feeAmount"->amount(key,text("feeCurrency")?:currency).orEmpty();"cardPaymentFee"->amount(key,accountCurrency("accountId")).orEmpty();else->fieldValue(draft.getValue(key) to null,key,currency?:s.book.currency,s,model)}
                DraftPreviewFact(label,value,key)
            }
        }
        val settings=buildList {
            for(key in listOf("historicalIncluded","budgetExcluded","fromConfirmed","toConfirmed","feeConfirmed","treatEnabled"))
                if(draft[key]==JsonPrimitive(true))add(key)
            if(draft["settlementConfirmed"]==JsonPrimitive(false))add("settlementConfirmed")
            if(text("feeAmount")!=null)addAll(listOf("feePosition","feeAccountId"))
            if(draft["treatEnabled"]==JsonPrimitive(true))addAll(listOf("treatMode","treatFriends","treatWeights"))
        }
        settings.forEach{key->draft[key]?.takeUnless{it==JsonNull}?.let{value->
            DraftPreviewFact(fieldName(key),fieldValue(value to null,key,currency?:s.book.currency,s,model),key)
        }}
        val files=listOf("attachmentIds","receiptFileIds").flatMap{key->(draft[key] as? JsonArray).orEmpty().map{it.jsonPrimitive.content}}.distinct()
        if(files.isNotEmpty())DraftPreviewFact(word("附件","添付"),files.joinToString("、"){resolveName(it,s,model)},"files")
        val media=text("requestedMedia")?:"NONE"
        if(media!="NONE")DraftPreviewFact(word("需要你补的图片","追加が必要な画像"),fieldValue(JsonPrimitive(media) to null,"requestedMedia",s.book.currency,s,model),"media")
        val missing=needed.filter{it.second==null}.joinToString(word("、","・")){it.first}
        if(missing.isNotEmpty())YText(word("待补：","入力が必要：")+missing,13,Modifier.testTag("command-draft-missing"),color=LocalYohaku.current.warm)
        YText(word("执行后打开草稿，由你保存","実行後に下書きを開き、ご自身で保存します"),12,color=LocalYohaku.current.muted)
    }
}

@Composable private fun DraftPreviewFact(label:String,value:String,tag:String) {
    Column(Modifier.testTag("command-draft-field-$tag")){RecordFacts(listOf(label to value))}
}

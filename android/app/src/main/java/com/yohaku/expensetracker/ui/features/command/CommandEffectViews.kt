package com.yohaku.expensetracker.ui.features.command

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.StatementPeriodImpact
import com.yohaku.expensetracker.ui.features.ReviewImpactPanel
import com.yohaku.expensetracker.data.repository.treatDisplayName
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.financeLabel
import com.yohaku.expensetracker.ui.features.cumulativePaymentChange
import com.yohaku.expensetracker.ui.features.FinancialIssueRow
import com.yohaku.expensetracker.ui.features.cashIssue
import com.yohaku.expensetracker.ui.features.limitLabel
import com.yohaku.expensetracker.ui.features.observationScopeName
import com.yohaku.expensetracker.ui.features.ThemeAuditPanel
import com.yohaku.expensetracker.ui.features.RequestVerification
import com.yohaku.expensetracker.ui.features.RecordFacts
import com.yohaku.expensetracker.ui.features.FinancialDisplayFacts
import com.yohaku.expensetracker.ui.features.FinancialLimitRelationship
import com.yohaku.expensetracker.ui.features.FinancialBatchSummary
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.json.*

@Composable internal fun CommandEstimates(effects:List<ObjectEffect>,s:BookSnapshot,model:ConfirmationModel) {
    val estimates=remember(effects,s.book.currency){commandEstimates(effects,s.book.currency)}
    val quotes=model.context.referenceRates
    if(quotes.isNotEmpty() && effects.any{it.type=="budgetForecast" && it.before!=it.after && it.after is JsonObject &&
        (it.after["pace"] as? JsonObject)?.get("conversions")==null}) {
        var ratesOpen by rememberSaveable{mutableStateOf(false)}
        YDisclosure(word("试算时的参考汇率","試算時の参考レート"),ratesOpen,{ratesOpen=!ratesOpen},toggleTag="command-legacy-quotes") {
            YText(word("旧方案未记录各笔预算采用的汇率。","以前のプランでは、各予算額に使ったレートは記録されていません。"),12,color=LocalYohaku.current.muted)
            quotes.forEach{rate->YText("1 ${rate.base} = ${rate.rate} ${rate.quote} · ${rate.date}",13)}
        }
    }
    if(estimates.isEmpty())return
    var expanded by rememberSaveable{mutableStateOf(false)}
    (if(expanded)estimates else estimates.take(3)).forEach{estimate->
        val rate=estimate.rate
        val quote="1 ${rate.base} = ${rate.rate} ${rate.quote}"
        YListRow(estimate.name?:resolveName(estimate.source,s,model),value=estimate.amount.display(),
            note=word("按 $quote 估算 · ${rate.date}","$quote で概算・${rate.date}"))
    }
    if(estimates.size>3)YLink(if(expanded)word("收起","閉じる")else word("另有 ${estimates.size-3} 项估算","ほか ${estimates.size-3} 件の概算"),{expanded=!expanded})
}

/** The three main changes of a step and a way to the rest; without [onDetails] nothing is left out. */
@Composable internal fun StepSummary(step:StepEffect,s:BookSnapshot,model:ConfirmationModel,onDetails:(()->Unit)?=null) {
    val limit=if(onDetails==null)Int.MAX_VALUE else 3
    if(step.command=="entry.prepareDraft"){CommandDraftPreview(step,s,model);return}
    if(step.command in setOf("financialRepayment.save","financialRepayment.confirm")&&step.objects.any{it.type=="entry"&&it.after is JsonObject}){CommandRepaymentSummary(step,s,model);CommandFinancialChanges(step,s,model);return}
    step.objects.find{it.type=="requestPeriod"&&it.after is JsonObject&&"totalsMatch" in it.after}?.after?.let{value->
        val period=value.jsonObject
        val currency=Currency.valueOf(period.getValue("currency").jsonPrimitive.content)
        fun money(key:String)=period[key]?.jsonPrimitive?.longOrNull?.let{Money(currency,it).display()}?:"—"
        ThemeAuditPanel(word("本期扣款信息","今回の引落情報")+" · "+com.yohaku.expensetracker.ui.features.billMonthName(period.getValue("originalPeriod").jsonPrimitive.content),Modifier.testTag("command-request-period")){
            RecordFacts(listOf(word("扣款日","引落日") to period.getValue("paymentDate").jsonPrimitive.content,
                word("账本 / 平台","帳簿 / 返済先") to (money("comparableMinor")+" / "+money("platformMinor")),
                word("要从账户备好","口座に必要な額") to money("coveredNeedMinor"),word("不在这笔里的待付","この引落に含まれない未払い") to money("outsideMinor")))
            RequestVerification(currency,period["platformMinor"]?.jsonPrimitive?.longOrNull,period["comparableMinor"]?.jsonPrimitive?.longOrNull,
                period.getValue("totalsMatch").jsonPrimitive.boolean,period.getValue("detailsVerified").jsonPrimitive.boolean,
                period.getValue("pendingRows").jsonArray.size)
        }
    }
    CommandFinancialChanges(step,s,model)
    step.objects.filter{it.type in setOf("billConfirmation","ruleImpact")&&it.after is JsonObject}.forEach{effect->
        val impact=effect.after.jsonObject
        com.yohaku.expensetracker.ui.features.ConfirmationImpactFacts(impact.getValue("kind").jsonPrimitive.content,
            commandJson.decodeFromJsonElement<List<com.yohaku.expensetracker.data.repository.ConfirmationPeriodImpact>>(impact.getValue("periods")),
            impact.getValue("issues").jsonArray.map{it.jsonPrimitive.content},
            commandJson.decodeFromJsonElement<List<com.yohaku.expensetracker.data.repository.ConfirmationRetainedFact>>(impact.getValue("retained")),Currency.valueOf(impact.getValue("currency").jsonPrimitive.content))
    }
    step.objects.filter{it.type=="merchantImpact"}.forEach{EffectSummary(it,s,model)}
    val changed=step.objects.filter{it.before!=it.after}
    val restoredCategories=if(step.command in setOf("local.restoreExecution","local.entry.restoreCategory"))changed.filter {
        it.type=="entry"&&it.before is JsonObject&&it.after is JsonObject&&it.before["categoryId"]!=it.after["categoryId"]
    }else emptyList()
    if(restoredCategories.isNotEmpty())CategoryRestoreSummary(restoredCategories,limit,s,model)
    val summarizedPlans=step.objects.filter{it.type=="prediction"&&it.after is JsonObject}.map{it.key}.toSet()
    val summarized=changed.filterNot{effect->
        effect.after is JsonObject&&(effect.type in setOf("prediction","creditLimitConfig","creditLimitGroupSetting","arrangementReconciliation")||effect.type=="bill"&&effect.after["planId"]?.jsonPrimitive?.contentOrNull in summarizedPlans)
    }.filter{it !in restoredCategories&&(it.type in workflowTypes||it.type in financeObjectTypes||it.type in setOf("monthlyPlan","book","account","category","merchant","merchantLocation","friend","entry","template","rule","prediction","bill","budgetSetting","activity","activityBalance","reserve","treat","recurrence","occurrence","expectedIncome","activityMode","activityParticipant"))}
    summarized.take(limit).forEach{EffectSummary(it,s,model)}
    val rest=(summarized.size-limit).coerceAtLeast(0)+(restoredCategories.size-limit).coerceAtLeast(0)
    if(rest>0&&onDetails!=null)YLink(word("另有 $rest 项","ほか $rest 件"),onDetails,Modifier.testTag("command-rest-${step.stepId}"),arrow=true)
}

@Composable private fun CategoryRestoreSummary(entries:List<ObjectEffect>,limit:Int,s:BookSnapshot,model:ConfirmationModel) {
    val uncategorized=word("未分类","未分類")
    fun category(value:JsonElement)=value.jsonObject["categoryId"]?.jsonPrimitive?.contentOrNull?.let{resolveName(it,s,model)}?:uncategorized
    Column(Modifier.testTag("command-category-restoration"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(word("${entries.size} 笔记录将恢复分类","${entries.size} 件のカテゴリを元に戻します"),15)
        entries.take(limit).forEach{entry->
            val value=entry.after.jsonObject
            val amount=Money(Currency.valueOf(value.getValue("currency").jsonPrimitive.content),value.getValue("amountMinor").jsonPrimitive.long).display()
            CommandChange(resolveName(entry.key,s,model)+" · "+amount,listOf(CommandDelta("",category(entry.before),category(entry.after))))
        }
    }
}

@Composable internal fun EffectSummary(effect:ObjectEffect,s:BookSnapshot,model:ConfirmationModel) {
    if(effect.type in workflowTypes){WorkflowSummary(effect,s,model);return}
    if(effect.type=="merchantImpact") {
        val facts=effect.after.jsonObject
        Column(Modifier.testTag("command-merchant-impact"),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                val topic=word("商户整理范围","お店の整理範囲")
                YText(topic,14)
                YInfo(topic,word("一笔记录可能同时属于几类，所以数量不能相加。临时位置会保留，可在商户资料里保存或放弃。","記録は複数の分類に入ることがあるため、件数は合計できません。一時位置は残ります。お店の情報で保存・破棄できます。"))
            }
            YText(merchantOperationLabel(facts["operation"]?.jsonPrimitive?.content.orEmpty()),13)
            val original=facts["originalName"]?.jsonPrimitive?.contentOrNull
            val target=facts["targetName"]?.jsonPrimitive?.contentOrNull
            if(target!=null)YText(listOfNotNull(original,target).joinToString(" → "),14)
            val nonzero=facts.filter{(key,value)->key !in setOf("operation","originalName","targetName")&&value.jsonPrimitive.intOrNull!=0}
            if(nonzero.isEmpty())YText(word("不影响其他记录","ほかの記録には影響しません"),12)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns=if(maxWidth/LocalDensity.current.fontScale<260.dp)1 else 2
                Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    nonzero.entries.chunked(columns).forEach{row->
                        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            row.forEach{(key,value)->YText(fieldName(key)+"："+value.jsonPrimitive.content,12,modifier=Modifier.weight(1f))}
                            if(row.size<columns)Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        return
    }
    val before=effect.before as? JsonObject;val after=effect.after as? JsonObject
    val currency=(after?.get("currency")?:before?.get("currency"))?.jsonPrimitive?.contentOrNull?:s.book.currency
    val deltas=effectDeltas(effect,s,model)
    val mark=if(effect.type in projectedTypes)CommandMark.CHANGED else if(before==null)CommandMark.ADDED else if(after==null)CommandMark.REMOVED else CommandMark.CHANGED
    CommandChange(effectTitle(effect,s,model),deltas.take(4),mark,number=effect.type in projectedTypes) {
        if(deltas.size>4)YText(word("还有 ${deltas.size-4} 处变化，见详情","ほか ${deltas.size-4} か所の変更は詳細へ"),11,color=LocalYohaku.current.muted)
        if(effect.type=="activityParticipant"&&after==null)YText(word("已有的互请和差额保留，之后不再出现在新互请里","既存のごちそうと差額は残り、新しいごちそうの候補から外れます"),12)
        if(after?.get("ended")==JsonPrimitive(true)&&before?.get("ended")!=JsonPrimitive(true))YText(word("固定支出只保留活动期间内的安排","固定費の予定はシーン期間内のものだけ残ります"),12)
        if(effect.type=="creditLimitGroup") {
            val row=after?:before
            YText(word("跨账户共享上限：","口座間の共通枠上限：")+(commandSummaryAmount(row,(row?.get("group") as? JsonObject)?.get("totalMinor"),currency)?:word("未知","不明")),12)
        }
        if(effect.type=="creditLimit") {
            FinancialLimitRelationship(FinancialDisplayFacts.limitRelationship((after?:before)?.get("config") as? JsonObject),Currency.valueOf(currency))
            (after?:before)?.get("groupId")?.jsonPrimitive?.contentOrNull?.let{groupId->
                YText(word("受共享额度组限制：","共通枠の制限：")+resolveName(groupId,s,model)+word(" · 本账户预计可用 "," ・ この口座の利用可能見込み ")+
                    (commandSummaryAmount(after?:before,(after?:before)?.get("effectiveTotalMinor"),currency)?:word("未知","不明")),12)
            }
        }
    }
}

/** Figures the ledger derives. They always exist, so a first value is not something "added". */
private val projectedTypes=setOf("balance","bill","budget","budgetSetting","activityBudget","activityBalance","creditLimit","creditLimitGroup")

/** What to show of one effect without opening the details: the figure it is about, or the fields that moved. */
@Composable private fun effectDeltas(effect:ObjectEffect,s:BookSnapshot,model:ConfirmationModel):List<CommandDelta> {
    val before=effect.before as? JsonObject;val after=effect.after as? JsonObject
    val none=word("无","なし");val unknown=word("未知","不明");val unset=word("未设定","未設定")
    fun amount(row:JsonObject?,value:JsonElement?)=commandSummaryAmount(row,value,s.book.currency)
    fun moved(label:String,old:String,new:String)=if(old==new)null else CommandDelta(label,old,new)
    return when(effect.type) {
        "balance"->listOf(CommandDelta("",amount(before,before?.get("ledgerMinor"))?:none,amount(after,after?.get("ledgerMinor"))?:unknown))
        "budgetSetting","activityBudget"->listOf(CommandDelta("",amount(before,before?.get("amountMinor"))?:unset,amount(after,after?.get("amountMinor"))?:unset))
        "monthlyPlan"->listOf(CommandDelta("",before?.get("text")?.jsonPrimitive?.content?:unset,after?.get("text")?.jsonPrimitive?.content?:unset))
        "activityBalance"->{
            val counts=listOf("outsideExpenses","outsideFriendPayments","dailyExpenses","retainedTreats","trashedExpenses","trashedTreats").mapNotNull{field->
                val from=before?.get(field)?.jsonPrimitive?.contentOrNull
                val to=after?.get(field)?.jsonPrimitive?.contentOrNull
                if(from==to)null else CommandDelta(fieldName(field),from,to)
            }
            counts+listOfNotNull(moved(word("预留","確保"),amount(before,before?.get("reserveMinor"))?:none,amount(after,after?.get("reserveMinor"))?:none),
                moved(word("预留后可用","確保後の残額"),amount(before,before?.get("availableMinor"))?:unset,amount(after,after?.get("availableMinor"))?:unset))
        }
        "budget"->{
            fun held(row:JsonObject?)=(row?.get("projection") as? JsonObject)?.get("reserveMinor")
            listOfNotNull(moved(word("剩余","残り"),amount(before,before?.get("remainingMinor"))?:unset,amount(after,after?.get("remainingMinor"))?:unset),
                moved(word("月预算预留","月予算の確保"),amount(before,held(before))?:unknown,amount(after,held(after))?:unknown))
        }
        "creditLimit","creditLimitGroup"->{
            fun free(row:JsonObject?)=amount(row,(row?.get("total") as? JsonObject)?.get("availableMinor"))?:unknown
            listOf(CommandDelta(word("可用","利用可能"),free(before),free(after)))
        }
        "bill"->{
            val confirmed=word("已确认","確定");val predicted=word("预测","予測")
            fun bill(row:JsonObject?):String {
                if(row==null)return none
                val sure=row.commandBillConfirmed
                return listOf(row[if(sure)"confirmedDate"else"predictedDate"]?.jsonPrimitive?.contentOrNull.orEmpty(),amount(row,row.commandBillTotal())?:unknown,if(sure)confirmed else predicted).joinToString(" · ")
            }
            listOf(CommandDelta("",bill(before),bill(after)))
        }
        else->if(before!=null&&after!=null) {
            val trash=word("回收站","ごみ箱");val normal=word("正常","通常")
            val facts=commandFacts(effect,listOf(effect),s,model).filter{it.changed&&!it.technical}
            val main=facts.find{it.path=="amountMinor"}
            facts.filterNot{it.path=="baseMinor"&&it.before==main?.before&&it.after==main?.after}.map{fact->
                if(fact.path=="deletedAt")(if(after["deletedAt"].let{it==null||it==JsonNull})CommandDelta("",trash,normal)else CommandDelta("",normal,trash))
                else CommandDelta(fact.label,fact.before,fact.after)
            }
        }else {
            val row=after?:before
            val value=row?.let{summaryLine(effect,it,s,model)}.orEmpty()
            if(value.isEmpty())emptyList()else listOf(if(after==null)CommandDelta("",value,null)else CommandDelta("",null,value))
        }
    }
}

/** An object that appears or disappears, in one line: how much, when, where. */
@Composable private fun summaryLine(effect:ObjectEffect,row:JsonObject,s:BookSnapshot,model:ConfirmationModel):String {
    val withdrawn=word("不再按规则安排","ルール対象外");val differs=word("日期有差异","日付に相違");val unknown=word("未知","不明")
    val money=when(effect.type){"ruleValidation"->"totalDifferenceMinor";"contractBalance"->"remainingMinor";"creditLimitObservation"->"availableMinor";"creditLimitGroupSetting","creditLimitConfig"->"totalMinor";"activity"->"budgetMinor";else->listOf("amountMinor","principalMinor","openingMinor").firstOrNull{it in row}}
    val title=effectTitle(effect,s,model)
    fun text(key:String)=row[key]?.jsonPrimitive?.contentOrNull?.takeIf{it.isNotBlank()}
    return listOfNotNull(money?.takeIf{it in row}?.let{commandSummaryAmount(row,row[it],s.book.currency)?:unknown},
        listOf("date","scheduledDate","startDate","effectiveDate","basisDate","clearingDate","effectiveFrom","openingDate").firstNotNullOfOrNull(::text)?.takeIf{it !in title},
        text("observedAt")?.let{FinancialDisplayFacts.time(java.time.Instant.parse(it),java.time.OffsetDateTime.parse(it).offset,s.book.language)},
        text("accountId")?.let{resolveName(it,s,model)}?.takeIf{it !in title},
        (text("categoryId")?:(row["valuesJson"] as? JsonObject)?.get("category")?.jsonPrimitive?.contentOrNull)?.let{resolveName(it,s,model)},
        text("defaultCardPayment")?.let{com.yohaku.expensetracker.ui.features.cardPaymentLabel(it)},
        differs.takeIf{effect.type=="ruleValidation"&&row["dateChanged"]==JsonPrimitive(true)},
        withdrawn.takeIf{effect.type=="occurrence"&&text("status")=="WITHDRAWN"}).joinToString(" · ")
}

/** One field of an object. [technical] fields keep the calculation reproducible; nobody decides by them. */
internal data class CommandFact(val path:String,val label:String,val before:String?,val after:String?,val changed:Boolean,val technical:Boolean)
private val technicalFields=setOf("version","revision","zoneId","technicalDefaultsVersion","technicalSources","sortOrder","size","mime","latitude","longitude","accuracyMeters","radiusMeters","sourceProof",
    "receiptRevision","record_revision","receipt_revision","billRevision","ruleVersionId","cardPaymentRuleId","billingBaseId","billingBaseOnly","setupStep","initialized","sessionId","mediaSession",
    "contextJson","originalInputJson","baselineJson","basisJson","conversions","referenceRatesJson","accountEstimateJson","source_ref","original")

@Composable internal fun commandFacts(effect:ObjectEffect,effects:List<ObjectEffect>,s:BookSnapshot,model:ConfirmationModel):List<CommandFact> {
    val beforeMoney=remember(effects){CommandMoneyFacts(s,effects,after=false)}
    val afterMoney=remember(effects){CommandMoneyFacts(s,effects,after=true)}
    val oldUnit=beforeMoney.rootCurrency(effect.type,effect.key);val newUnit=afterMoney.rootCurrency(effect.type,effect.key)
    val before=remember(effect,effects){flattenCommandFacts(workflowDisplayFacts(effect.type,effect.before),beforeMoney,oldUnit)}
    val after=remember(effect,effects){flattenCommandFacts(workflowDisplayFacts(effect.type,effect.after),afterMoney,newUnit)}
    return (before.keys+after.keys).map{path->
        val old=before[path];val new=after[path]
        val segments=path.split('.')
        val leaf=segments.last()
        val key=if(effect.type=="saveOrder")"eventId"else if(leaf.toIntOrNull()!=null)path.substringBeforeLast('.').substringAfterLast('.')else leaf
        val label=segments.mapIndexed{index,part->when {
            part=="ME"->word("本人","自分")
            segments.getOrNull(index-1)=="treatWeights"&&part!="__tail"->resolveName(part,s,model)
            part.startsWith("@")||part.matches(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F-]{27,}"))->resolveName(part,s,model)
            else->fieldName(if(part=="position"&&effect.type in setOf("activityParticipant","receipt_images"))"sortOrder"else part)
        }}.joinToString(" / ")+if(effect.type=="creditLimit"&&path in setOf("installment.capacityMinor","revolving.capacityMinor"))word("（受总额度约束）","（総枠で制限）")else ""
        CommandFact(path,label,
            old?.let{fieldValue(it,key,oldUnit,s,model,(effect.before as? JsonObject)?.takeIf{key=="appliedAt"}?.let{commandFieldZone(it,path,effects,after=false)})},
            new?.let{fieldValue(it,key,newUnit,s,model,(effect.after as? JsonObject)?.takeIf{key=="appliedAt"}?.let{commandFieldZone(it,path,effects,after=true)})},
            changed=old!=new,technical=segments.any{it in technicalFields}||leaf=="position"&&effect.type in setOf("activityParticipant","receipt_images"))
    }
}

/** Every object of a plan or step. What changes comes first, by kind of change; the values that stay are one tap away. */
@Composable internal fun CommandEffectsSheet(effects:List<ObjectEffect>,s:BookSnapshot,model:ConfirmationModel,impact:StatementPeriodImpact?=null,onClose:()->Unit) {
    val (moving,same)=remember(effects){effects.partition{it.before!=it.after||it.type=="merchantScope"}}
    val sorted=remember(moving){moving.sortedBy{if(it.before==JsonNull)0 else if(it.after==JsonNull)2 else 1}}
    var showSame by remember{mutableStateOf(moving.isEmpty())}
    YSheet(word("逐项核对","項目ごとの確認"),onClose) {
        impact?.let{ReviewImpactPanel(it)}
        EffectPages(sorted,effects,s,model,grouped=true)
        if(same.isNotEmpty())YDisclosure(word("没有变化的相关值","変わらない関連値"),showSame,{showSame=!showSame},summary=word("${same.size} 项","${same.size} 件"),toggleTag="command-same") {
            EffectPages(same,effects,s,model,grouped=false)
        }
    }
}

@Composable private fun EffectPages(list:List<ObjectEffect>,effects:List<ObjectEffect>,s:BookSnapshot,model:ConfirmationModel,grouped:Boolean) {
    var page by remember(list){mutableIntStateOf(0)}
    val pages=(list.size+11)/12
    val shown=list.drop(page*12).take(12)
    val added=word("新增","追加");val removed=word("移除","削除");val changed=word("修改","変更")
    fun group(effect:ObjectEffect)=if(effect.before==JsonNull)added else if(effect.after==JsonNull)removed else changed
    shown.forEachIndexed{index,effect->key(effect.type,effect.key,page) {
        if(grouped&&(index==0||group(shown[index-1])!=group(effect)))YText(group(effect),13,bold=true,color=LocalYohaku.current.accent)
        EffectDetail(effect,effects,s,model)
    }}
    if(pages>1)YActionRow {
        YButton(word("上一页","前へ"),{page--},enabled=page>0,haptic=Haptic.Step)
        YText("${page+1} / $pages",12,number=true)
        YButton(word("下一页","次へ"),{page++},enabled=page+1<pages,haptic=Haptic.Step)
    }
}

@Composable private fun EffectDetail(effect:ObjectEffect,effects:List<ObjectEffect>,s:BookSnapshot,model:ConfirmationModel) {
    val title=effectTitle(effect,s,model)
    if(effect.type=="merchantScope") {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            YText(title,16,Modifier.weight(1f,fill=false))
            YInfo(title,word("确认时还会核对名称、关联、退款、引用和待整理的位置。数量相同但内容变了，也要重新试算。","確定時に名前・関連付け・返金・参照・未整理の位置も照合します。件数が同じでも内容が変われば再試算が必要です。"))
        }
        return
    }
    Panel {
        if(effect.type=="merchantImpact"){EffectSummary(effect,s,model);return@Panel}
        YText(title,16)
        if(effect.type=="revolvingBatchArchive") {
            FinancialBatchSummary(commandJson.decodeFromJsonElement(com.yohaku.expensetracker.data.repository.BatchRestorationFacts.serializer(),effect.before))
            return@Panel
        }
        if(effect.type=="creditLimit") {
            val row=(effect.after as? JsonObject)?:effect.before as? JsonObject
            FinancialLimitRelationship(FinancialDisplayFacts.limitRelationship(row?.get("config") as? JsonObject),Currency.valueOf(row?.get("currency")?.jsonPrimitive?.contentOrNull?:s.book.currency))
        }
        CommandEstimates(listOf(effect),s,model)
        val facts=commandFacts(effect,effects,s,model)
        if(facts.isEmpty()){YText(word("没有明细","明細なし"),12);return@Panel}
        // An object that is new or goes away has one set of values, not a before and an after.
        val single=effect.before==JsonNull||effect.after==JsonNull
        val none=word("无","なし")
        fun row(fact:CommandFact)=fact.label to if(single||!fact.changed)(fact.after?:fact.before).orEmpty()else (fact.before?:none)+" → "+(fact.after?:none)
        val (technical,plain)=facts.partition{it.technical}
        val (moved,stay)=plain.partition{single||it.changed}
        if(moved.isNotEmpty())RecordFacts(moved.map(::row),audit=true)
        var staying by remember{mutableStateOf(false)}
        var tech by remember{mutableStateOf(false)}
        val unchanged=effect.before==effect.after
        if(stay.isNotEmpty()&&unchanged)RecordFacts(stay.map(::row),audit=true)
        else if(stay.isNotEmpty())YDisclosure(word("未变化的 ${stay.size} 项","変わらない ${stay.size} 項目"),staying,{staying=!staying},toggleTag="command-facts-same-${effect.key}"){RecordFacts(stay.map(::row),audit=true)}
        if(technical.isNotEmpty())YDisclosure(word("技术信息","技術情報"),tech,{tech=!tech},summary=technical.count{!single&&it.changed}.takeIf{it>0}?.let{word("$it 项有变化","$it 件に変更")}.orEmpty(),toggleTag="command-facts-technical-${effect.key}"){RecordFacts(technical.map(::row),audit=true)}
    }
}

internal fun resolveName(id:String,s:BookSnapshot,model:ConfirmationModel):String {
    fun label(zh:String,ja:String)=if(s.book.language=="ja")ja else zh
    val current=s.book.takeIf{it.id==id}?.name?:s.merchants.firstOrNull{it.id==id}?.name?:s.merchantLocations.firstOrNull{it.id==id}?.name?:s.friends.firstOrNull{it.id==id}?.name?:s.templates.firstOrNull{it.id==id}?.name?:s.accounts.firstOrNull{it.id==id}?.name?:s.categories.firstOrNull{it.id==id}?.let{s.path(it.id)}
        ?:s.events.firstOrNull{it.id==id}?.let{"${it.date} ${it.merchant}"}
        ?:s.activities.firstOrNull{it.id==id}?.name?:s.treats.firstOrNull{it.id==id}?.let{s.treatDisplayName(it)}?:s.occurrences.firstOrNull{it.id==id}?.let{it.name+" · "+it.scheduledDate}
        ?:s.recurrences.firstOrNull{it.id==id}?.name?:s.reserves.firstOrNull{it.id==id}?.name
        ?:s.receipts.firstOrNull{it.id==id}?.let{receipt->s.events.firstOrNull{it.id==receipt.eventId}?.let{it.date+" · "+it.merchant}}
        ?:s.storedPostings.firstOrNull{it.id==id}?.let{p->s.accounts.firstOrNull{it.id==p.accountId}?.name+" · "+p.date}
        ?:s.expectedIncomes.firstOrNull{it.id==id}?.name?:s.files.firstOrNull{it.id==id}?.originalName
    if(current!=null)return current
    return (model.steps.flatMap{it.objects}+model.net).firstNotNullOfOrNull{effect->
        if(effect.key!=id)null else {
            val value=(effect.after as? JsonObject)?:effect.before as? JsonObject
            (if(effect.type=="occurrence")value?.let{it["name"]?.jsonPrimitive?.contentOrNull+" · "+it["scheduledDate"]?.jsonPrimitive?.contentOrNull}else null)?:value?.get("name")?.jsonPrimitive?.contentOrNull?:(value?.get("group") as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?:when(effect.type) {
                "monthlyPlan"->label("月度计划","月の計画")
                "preference"->workflowFieldLabels[id]?.let{label(it.first,it.second)}
                "csvBatch"->value?.get("fileName")?.jsonPrimitive?.contentOrNull
                "statementAssociation"->value?.let{listOfNotNull(it["sourceDate"]?.jsonPrimitive?.contentOrNull,it["sourceSummary"]?.jsonPrimitive?.contentOrNull).joinToString(" · ")}
                "receiptProducts"->value?.get("receiptId")?.jsonPrimitive?.contentOrNull?.let{resolveName(it,s,model)}
                "budgetSetting"->value?.let{it["month"]?.jsonPrimitive?.contentOrNull.orEmpty()+" · "+(it["categoryId"]?.jsonPrimitive?.contentOrNull?.let{category->resolveName(category,s,model)}?:label("月预算","月予算"))}
                "activityBudget","activityParticipant"->value?.get("activityId")?.jsonPrimitive?.contentOrNull?.let{resolveName(it,s,model)}
                "treat_allocations"->value?.get("treatId")?.jsonPrimitive?.contentOrNull?.let{resolveName(it,s,model)}
                "reserve_uses"->value?.get("reserveId")?.jsonPrimitive?.contentOrNull?.let{resolveName(it,s,model)}
                "activityMode"->label("活动记录模式","シーン記録モード")
                "entry"->value?.let{listOfNotNull(it["date"]?.jsonPrimitive?.contentOrNull,it["merchant"]?.jsonPrimitive?.contentOrNull?.takeIf{it.isNotBlank()},it["note"]?.jsonPrimitive?.contentOrNull?.takeIf{it.isNotBlank()}).joinToString(" · ").ifBlank{label("记录","記録")}}
                "contractBalance"->value?.get("name")?.jsonPrimitive?.contentOrNull
                "ruleValidation"->value?.get("billId")?.jsonPrimitive?.contentOrNull?.let{resolveName(it,s,model)}
                "arrangement","arrangementReconciliation"->value?.let{(it["targetPlanId"]?:it["planId"])?.jsonPrimitive?.contentOrNull?.let{plan->resolveName(plan,s,model)}}
                "repayment","repaymentAllocation"->value?.let{(it["debtAccountId"]?:it["contractId"]?:it["billId"])?.jsonPrimitive?.contentOrNull?.let{target->resolveName(target,s,model)}}
                "creditLimitConfig","creditLimitRecovery","creditLimitObservation","creditLimitMember"->value?.let{(it["accountId"]?:it["groupId"])?.jsonPrimitive?.contentOrNull?.let{target->resolveName(target,s,model)}}
                "financialDraft"->label("预计收入草稿","収入予定の下書き")
                "rule"->value?.let{label("计算规则","計算条件")+" · "+it["effectiveFrom"]?.jsonPrimitive?.content.orEmpty()}
                "bill"->value?.let{bill->
                    val planId=bill["planId"]?.jsonPrimitive?.contentOrNull
                    val plan=(model.steps.flatMap{it.objects}+model.net).firstOrNull{it.type=="prediction"&&it.key==planId}
                        ?.let{(it.after as? JsonObject)?:it.before as? JsonObject}
                    val account=plan?.get("accountId")?.jsonPrimitive?.contentOrNull?.let{resolveName(it,s,model)}
                    val period=label("第","第")+bill["number"]?.jsonPrimitive?.content.orEmpty()+label("期","回")
                    val date=bill["confirmedDate"]?.jsonPrimitive?.contentOrNull?:bill["predictedDate"]?.jsonPrimitive?.contentOrNull
                    listOfNotNull(account,planId?.let{resolveName(it,s,model)},period,date).joinToString(" · ")
                }
                else->null
            }
        }
    }?:label("关联对象","関連する対象")
}
@Composable private fun merchantOperationLabel(operation:String):String=when(operation) {
    "CREATE"->word("创建正式商户","お店を新規作成")
    "CREATE_FROM_ORIGINAL_NAME"->word("从原名创建商户","元の名前からお店を作成")
    "ASSIGN_ORIGINAL_NAME"->word("原名归入已有商户","元の名前を既存のお店に取り込み")
    "RENAME"->word("商户改名","お店の名前を変更")
    "CHANGE_NOTE"->word("修改商户备注","お店のメモを変更")
    "CHANGE_ACTIVE"->word("商户启停状态","お店の有効状態")
    else->operation
}

private val commandReferenceFields=setOf(
    "account", "accountId", "accountIds", "activeActivityId", "activityId",
    "allocationId", "arrangementId", "attachmentIds", "billId", "cardPaymentRuleId",
    "category", "categoryId", "contractId", "debtAccountId", "entryId",
    "eventId", "feeAccountId", "fileId", "friendId", "fundingAccountId",
    "fundingEventId", "groupId", "linkedTransferEventId", "merchantId", "mergePoolId",
    "occurrenceId", "occurrenceLinkEventId", "originalEventId", "originalPlanId", "parentId",
    "parentReviewId", "participant", "payerFriendId", "paymentAccountId", "planId",
    "poolBillId", "poolId", "receiptFileIds", "receiptId", "recurrenceId",
    "reserveId", "retainedBillIds", "ruleIds", "ruleVersionId", "scope",
    "separateFeeAccountId", "sourceAccountId", "sourceEventId", "sourceId", "sourcePlanIds",
    "targetPlanId", "toAccountId", "treatFriends", "treatId", "__tail"
)
private val commandEnumFields=setOf(
    "activityMode", "adjustmentKind", "allocation", "balanceBasis", "cardPaymentMode",
    "originalFeeTreatment", "paymentType", "feeMethod", "feeRemainder", "feeTreatment", "firstCharge", "frequency",
    "kind", "loanMethod", "loanPrincipalRemainder", "method", "mode",
    "origin", "principalRemainder", "recovery", "rounding", "roundingMode",
    "sharing", "sourceDate", "splitMode", "status", "tierBalanceDate",
    "treatMode", "type", "usageBasis", "usageStart"
)

@Composable internal fun fieldValue(value:Pair<JsonElement,String?>?,key:String,currency:String,s:BookSnapshot,model:ConfirmationModel,zone:java.time.ZoneId?=null):String {
    if(value==null)return word("无此项","項目なし")
    val raw=value.first
    if(raw is JsonArray&&raw.isEmpty())return word("无","なし")
    if(raw !is JsonPrimitive&&raw!=JsonNull)return readableCommandJson(raw,key,value.second?:currency,s,model,zone)
    if(raw==JsonNull)return word("未知 / 未设定","不明・未設定")
    val text=(raw as? JsonPrimitive)?.content?:raw.toString()
    if((key.endsWith("Json")||key in setOf("json","encoded","sourceProof"))&&raw is JsonPrimitive&&raw.isString&&text.trimStart().let{it.startsWith("{")||it.startsWith("[")})return readableCommandJson(commandJson.parseToJsonElement(text),key,value.second?:currency,s,model,zone)
    if(key in setOf("active","archived","initialized","favorite","historicalIncluded","budgetExcluded","confirmed","fromConfirmed","toConfirmed","complete")&&raw.jsonPrimitive.longOrNull!=null)return if(raw.jsonPrimitive.long==0L)word("否","いいえ")else word("是","はい")
    if(key.endsWith("At")&&raw.jsonPrimitive.longOrNull!=null)return word("记录时间：","記録日時：")+FinancialDisplayFacts.time(java.time.Instant.ofEpochMilli(raw.jsonPrimitive.long),java.time.ZoneId.systemDefault(),s.book.language)
    if(key in setOf("appliedAt","observedAt","recordedAt")&&raw.jsonPrimitive.isString)return (if(key=="recordedAt")word("记录时间：","記録日時：")else "")+FinancialDisplayFacts.time(java.time.Instant.parse(text),if(key=="observedAt")java.time.OffsetDateTime.parse(text).offset else zone?:java.time.OffsetDateTime.parse(text).offset,s.book.language)
    if(isCommandMoneyField(key)&&raw.jsonPrimitive.longOrNull!=null) {
        // Older saved reviews may lack both explicit units and their now-deleted source record.
        if(value.second==null)return word("币种缺失，最小单位：","通貨不明、最小単位：")+text
        if(key=="currentReductionMinor")return cumulativePaymentChange(raw.jsonPrimitive.long,Currency.valueOf(requireNotNull(value.second)))
        return commandMoneyDisplay(value)
    }
    if(key in setOf("automaticRates","location","haptics","scanAutoCapture","scanAutoProcess","enabled"))return if(text=="true"||text=="1")word("开","オン")else word("关","オフ")
    if(key=="photoOriginal")return if(text=="true")word("原样保存","そのまま保存")else word("节省空间","省容量")
    if(key=="activeBook")return resolveName(text,s,model)
    if(key in setOf("modulesJson","pinnedJson"))return when(text){"CATEGORIES"->word("分类","カテゴリ");"MERCHANTS"->word("商户","お店");"TREND"->word("趋势","推移");"ACTIVITIES"->word("活动","シーン");"COMPARISON"->word("对比","比較");else->word("无","なし")}
    if(key=="uncertain_fields")return fieldName(text)
    if(key=="requestedMedia")return when(text){"NONE"->word("无","なし");"ATTACHMENT"->word("在表单中选择附件","フォームで添付を選択");"RECEIPT_IMAGES"->word("在表单中选择小票图片","フォームでレシート画像を選択");"RECEIPT_CAMERA"->receiptCameraGuide();else->word("补全记账资料","記録情報を補完")}
    if(key=="permission")return if(text=="LOCATION")word("前台定位","前景の位置情報")else word("系统通知","システム通知")
    if(key=="direction")return if(text=="in")word("流入","入金")else word("流出","出金")
    if(key=="mode"&&text in setOf("interactive","post-commit"))return if(text=="interactive")word("需要你在本机操作","端末での操作が必要")else word("提交后执行","保存後に実行")
    if(key=="theme")return when(text){"magazine"->word("杂志","マガジン");"journal"->word("手账","手帳");"objects"->word("小物","小物");else->word("未设定","未設定")}
    if(key=="language")return if(text=="ja")"日本語"else"中文"
    if(key=="icon")return com.yohaku.expensetracker.domain.category.categoryIconOf(text)?.let{word(it.zh,it.ja)}?:word("自动 / 继承","自動・親に従う")
    if(key=="rateSource")return when(text){"manual"->word("手填","手入力");else->text}
    if(key=="scope"&&text in setOf("TOTAL","INSTALLMENT","REVOLVING"))return observationScopeName(text)
    if(key in setOf("sourceId","sourceKey","movementId","key")&&(text.startsWith("source:")||text.startsWith("charge:")||text.startsWith("refund:")||text.startsWith("rule:")||text.startsWith("actual:")||text.startsWith("arrangement:")||text.startsWith("refund-allocation:")))return word("相关本金／额度变动","関連する元金・利用枠の変動")
    if(key=="scope"&&text.isEmpty())return word("月预算","月予算")
    if(key=="position"||key=="feePosition")return when(text){"INCLUDED_FROM"->word("包含在转出金额","出金額に含む");"DEDUCTED_TO"->word("从到账金额扣除","入金額から差引");"SEPARATE"->word("单独付款","別途支払");"WITHHELD"->word("预扣费用","天引手数料");"INCLUDED_PAYMENT"->word("包含于还款的费用","返済に含む手数料");else->text}
    if(key=="participant"&&text=="ME")return word("本人","自分")
    if(key in commandReferenceFields)return resolveName(text,s,model)
    if(key in setOf("issue","issues")&&text.startsWith("limit."))return limitLabel(text)
    if(key=="issue")return cashIssue(text)
    if(key=="defaultCardPayment")return com.yohaku.expensetracker.ui.features.cardPaymentLabel(text)
    if(key=="cardPaymentChoice")return when(text){"BONUS"->word("奖金月付款","ボーナス払い");"DEFERRED"->word("指定月付款","支払月を指定");"ACCOUNT_RULE"->word("按账户规则","口座の条件に従う");else->financeLabel(text)}
    if(!raw.jsonPrimitive.isString && raw.jsonPrimitive.booleanOrNull!=null)
        return if(raw.jsonPrimitive.boolean)word("是","はい")else word("否","いいえ")
    if(key in setOf("firstCharge","loanMethod"))return financeLabel(text)
    if(key !in commandEnumFields)return text
    return when(text){"SORTED"->word("已整理","整理済み");"NORMAL"->word("通常","通常");"CARD_ENTRY"->word("信用卡消费预测","カード利用の予測");"RULE_BASED"->word("按规则预测","条件による予測");"POOL"->word("循环还款计划","リボ・循環返済プラン");"POOL_MEMBER"->word("已并入循环还款计划","リボ・循環返済プランへ統合済み");"POOL_RETAINED"->word("计划内保留的待付","循環返済プラン内に保持する支払");"CANCELLED_ARRANGEMENT"->word("已撤销安排","取消済みの予定");"MANUAL"->word("手工记录","手入力");"EXPECTED"->word("预计收入草稿","収入予定の下書き");"TRANSACTION"->word("交易日","取引日");"ACCOUNT_POSTING"->word("账户入账日","口座計上日");"RETAIN"->word("保留原费用","元の手数料を保持");"CANCELLED_BY_PLATFORM"->word("平台已取消费用","返済先が手数料を取消済み");"PARTIAL"->word("部分还款","一部返済");"EARLY"->word("提前还款","繰上返済");"SETTLEMENT"->word("全部还清","完済");"ADDITION"->word("新增本金","元金追加");"REFUND_ALLOCATION"->word("退款本金归属","返金元金の帰属");"CHARGE"->word("用掉的额度","利用中の枠");"ACTUAL_RECOVERY"->word("平台实际恢复","返済先の実回復");"RECOVERY_CHANGED"->word("恢复依据已变化","回復の根拠が変更済み");"RULE_RECOVERY"->word("按规则恢复","条件による回復");"ARRANGEMENT"->word("办理变更","手続き変更");"ARRANGEMENT_LIMIT_UNKNOWN"->word("安排变更的额度影响未知","予定変更の枠への影響が不明");"UNSORTED"->word("未整理","未整理");"ARRIVED"->word("已到账","入金済み");"WEEKLY"->word("每周","毎週");"MONTHLY"->word("每月","毎月");"YEARLY"->word("每年","毎年");"PENDING"->word("待处理","未処理");"COMPLETED"->word("已完成","完了");"CANCELLED"->word("已取消","取消済み");"WITHDRAWN"->word("已撤回","取下げ済み");"EQUAL"->word("均分","均等");"AMOUNTS"->word("按金额分摊","金額で分担");"PERCENT"->word("按比例分摊","割合で分担");"ME"->word("本人","自分");"OPENING"->word("期初欠款","期首残高");"EVENT"->word("记录来源","記録が対象");"EXPENSE"->word("支出","支出");"INCOME"->word("收入","収入");"TRANSFER"->word("转账","振替");"REFUND"->word("退款","返金");"REPAYMENT"->word("还款","返済");"BORROWING"->word("借入","借入");"BILL"->word("账单","請求");"POSTING"->word("入账","計上");"CARD_RECURRENCE"->word("信用卡固定支出预计扣款","カード固定費の引落見込み");"RECURRENCE"->word("固定支出计划","固定費の予定");"RESERVE"->word("预留","確保");"EXPECTED_INCOME"->word("预计收入","入金予定");else->when {
        key in setOf("mode","method","frequency","balanceBasis","rounding","roundingMode","allocation","tierBalanceDate","feeMethod","principalRemainder","feeRemainder","loanPrincipalRemainder","cardPaymentMode") -> financeLabel(text)
        key in setOf("sharing","recovery","usageBasis","usageStart") -> limitLabel(text)
        key=="type"&&text in setOf("CASH","BANK","CREDIT","LOAN","IC") -> com.yohaku.expensetracker.ui.features.accountTypeName(com.yohaku.expensetracker.domain.model.AccountType.valueOf(text))
        else->text
    }}
}
@Composable private fun readableCommandJson(value:JsonElement,key:String,currency:String,s:BookSnapshot,model:ConfirmationModel,zone:java.time.ZoneId?=null):String {
    val parts=mutableListOf<String>()
    val currencies=CommandMoneyFacts(s,model.net,after=true)
    when(value) {
        is JsonObject->for((field,v) in currencies.displayRow(value)) {
            if(field in setOf("id","bookId","createdAt","deletionGroupId"))continue
            val label=if(field=="ME")word("本人","自分")else if((key=="treatWeights" && field!="__tail")||field.startsWith("@")||field.matches(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F-]{27,}")))resolveName(field,s,model)else fieldName(field)
            val unit=currencies.fieldCurrency(value,field,currencies.objectCurrency(value,currency))
            val rendered=if(isCommandMoneyField(field)&&v is JsonPrimitive&&v.longOrNull!=null)fieldValue(v to unit,field,currency,s,model,zone)
                else readableCommandJson(v,field,unit?:currency,s,model,zone)
            parts+=label+"："+rendered
        }
        is JsonArray->for(v in value)parts+=readableCommandJson(v,key,currency,s,model,zone)
        else->return fieldValue(value to currency,key,currency,s,model,zone)
    }
    return parts.joinToString(" · ")
}
@Composable private fun effectTitle(e:ObjectEffect,s:BookSnapshot,model:ConfirmationModel):String {
    val origin=((e.after as? JsonObject)?:e.before as? JsonObject)?.get("origin")?.jsonPrimitive?.contentOrNull
    val kind=financeObjectLabel(e.type)?:if(e.type=="prediction"&&origin=="POOL")word("循环还款计划","リボ・循環返済プラン")else if(e.type=="prediction"&&origin=="MANUAL")word("手工逐期计划","手入力の各回予定")else when(e.type){"statementValidity"->word("账期确认状态","期間の確認状態");"statementNoActivity"->word("无交易确认","取引なしの確認");"financialRequestRevision","requestPeriod"->word("本期扣款信息","今回の引落情報");"statementComponents"->word("明细与账单的对应","明細と請求の対応");"merchantScope"->word("商户确认依据","お店の確認内容");"merchantImpact"->word("商户整理范围","お店の整理範囲");"monthlyPlan"->word("月度计划","月の計画");"preference"->word("偏好设置","設定");"analysisPreference"->word("分析设置","分析設定");"statementAssociation","statementRow"->word("流水核对","明細の照合");"receiptProducts"->word("商品明细","商品明細");"receipt","receiptSource","receiptImage"->word("小票来源","レシートの出典");"attachment"->word("附件","添付");"entryDraft"->word("待补完草稿","補完待ちの下書き");"followup"->word("后续步骤","後続の処理");"csvBatch","csvEntry"->word("CSV 导入批次","CSV取込バッチ");"attachment_links"->word("记录附件关联","記録の添付関係");"receipts"->word("本地小票","端末のレシート");"receipt_images"->word("小票图片关联","レシート画像の関連");"activity"->word("活动","シーン");"activityBalance"->word("活动余量","シーンの残額");"reserve"->word("活动预留","シーンの確保");"treat"->word("他人请客","友達のごちそう");"recurrence"->word("固定支出","固定費");"occurrence"->word("固定支出期次","固定費の予定");"expectedIncome"->word("预计收入","収入予定");"activityMode"->word("活动模式","シーンモード");"activityBudget"->word("活动分类预算","シーンのカテゴリ予算");"activityParticipant"->word("活动参与人","シーンの参加者");"treat_allocations"->word("请客份额","ごちそうの取り分");"reserve_uses"->word("预留使用","確保の使用");"drafts"->word("记账草稿","記録の下書き");"draft_media"->word("草稿暂存附件","下書きの添付資料");"book"->word("账本","帳簿");"merchant"->word("商户","お店");"merchantLocation"->word("保存地点","保存した場所");"friend"->word("朋友","友達");"template"->word("记账模板","記録テンプレート");"budgetSetting"->word("预算设置","予算設定");"event_places"->word("记录地点","記録の場所");"settlements"->word("结算","決済");"transfers"->word("转账两端","振替の両側");"expense_components"->word("手续费","手数料");"postings"->word("入账","計上");"account"->word("账户","口座");"balance"->word("余额 / 欠款","残高・残債");"entry"->word("记录","記録");"entryDetails"->word("结算与关联资料","決済・関連情報");"entryCategory","category"->word("分类","カテゴリ");"budget","budgetForecast"->word("预算与预测","予算・予測");"rule"->word("计算规则","計算条件");"prediction"->word("还款计划","返済プラン");"predictionFacts"->word("预测依据","予測の根拠");"bill"->word("逐期付款","各回の支払");"ruleImpact"->word("保存规则的影响","条件保存の影響");"billConfirmation"->word("本期确认影响","当期確定の影響");"cashForecast"->word("资金预测","資金予測");"creditLimit","creditLimitGroup"->word("信用额度","利用枠");"saveOrder","entryDefaults","entryCategoryDefaults"->word("保存顺序 / 默认值依据","保存順・初期値の根拠");"unknownRuleFields"->word("规则缺项","条件の不足項目");else->word("连带影响","関連する影響")}
    val name=resolveName(e.key,s,model)
    // Opaque row IDs are available in the protocol, not useful as UI headings.
    return if(name!=e.key)"$kind · $name"else kind
}

@Composable internal fun fieldName(key:String):String {
    if(key.toIntOrNull()!=null)return word("第 $key 项","$key 件目")
    val names=mapOf(
        "amount" to ("金额" to "金額"),
        "baseAmount" to ("本位币金额" to "基準通貨額"),
        "accountAmount" to ("账户币金额" to "口座通貨額"),
        "toAmount" to ("转入金额" to "入金額"),
        "feePosition" to ("手续费位置" to "手数料の扱い"),
        "feeAccountId" to ("手续费付款账户" to "手数料の支払口座"),
        "feeAmount" to ("手续费" to "手数料"),
        "feeCurrency" to ("手续费币种" to "手数料通貨"),
        "feeAccountAmount" to ("手续费账户币金额" to "手数料の口座通貨額"),
        "feeBaseAmount" to ("手续费本位币金额" to "手数料の基準通貨額"),
        "feeDate" to ("手续费日期" to "手数料の日付"),
        "feeConfirmed" to ("手续费已确认" to "手数料確定済み"),
        "settlementConfirmed" to ("结算已确认" to "決済確定済み"),
        "treatEnabled" to ("互请分摊" to "ごちそうの分担"),
        "treatMode" to ("分摊方式" to "分担方法"),
        "treatFriends" to ("分摊朋友" to "分担する友達"),
        "__tail" to ("尾差承担人" to "端数の負担者"),
        "treatWeights" to ("分摊份额" to "分担割合"),
        "reserveAmount" to ("使用预留金额" to "使用する確保額"),
        "outsideExpenses" to ("范围外消费（保留关联）" to "期間外の支出（関連を維持）"),
        "outsideFriendPayments" to ("范围外朋友付款（保留关联）" to "期間外の友達の支払（関連を維持）"),
        "dailyExpenses" to ("归入日常的消费" to "日常に移す支出"),
        "retainedTreats" to ("保留的互请与分摊" to "残るごちそう・分担"),
        "trashedExpenses" to ("留在回收站的消费" to "ごみ箱に残る支出"),
        "trashedTreats" to ("已删除的互请与分摊" to "削除済みのごちそう・分担"),
        "estimateDirection" to ("估算方向" to "見積もりの方向"),
        "receiptFileIds" to ("小票图片" to "レシート画像"),
        "requestedMedia" to ("本机补充方式" to "端末での補完方法"),
        "cardPaymentRecheck" to ("需要核对付款方式" to "支払方法の再確認"),
        "cardPaymentFee" to ("付款费用" to "支払手数料"),
        "operation" to ("操作" to "操作"),"originalName" to ("来源原名" to "元の名前"),"targetName" to ("目标商户名称" to "保存先のお店名"),
        "normalRecords" to ("正常记录" to "通常の記録"),"affectedRecords" to ("受影响记录" to "対象記録"),"newlyLinkedRecords" to ("新关联记录" to "新規関連の記録"),"renamedRecords" to ("改名记录" to "名前を変更する記録"),
        "trashedRecords" to ("其中回收站记录" to "うちごみ箱の記録"),"linkedRefunds" to ("关联退款" to "関連する返金"),"templates" to ("模板" to "テンプレート"),
        "recurrenceRules" to ("固定支出" to "固定費"),"savedLocations" to ("保存地点" to "保存場所"),"pendingPlaces" to ("待整理位置" to "未整理の位置"),"drafts" to ("草稿" to "下書き"),
        "endDate" to ("结束日期" to "終了日"),"anchorDate" to ("首次安排日期" to "最初の予定日"),"excludeMonthly" to ("不计入月预算" to "月予算から独立"),"ended" to ("已结束" to "終了済み"),"activityMode" to ("活动模式" to "シーンモード"),"activeActivityId" to ("当前活动" to "現在のシーン"),"recurrenceId" to ("固定支出" to "固定費"),"reserveId" to ("预留" to "確保"),"releasedMinor" to ("已释放金额" to "解放済み額"),"payerFriendId" to ("请客的朋友" to "ごちそうした友達"),"accountEstimateJson" to ("预计到账换算依据" to "入金見込の換算根拠"),"categoryBudgets" to ("分类预算" to "カテゴリ予算"),"friendBalances" to ("互请往来" to "ごちそうのやり取り"),"iGiveMinor" to ("我请对方" to "自分からのおごり"),"theyGiveMinor" to ("对方请我" to "相手からのおごり"),"differenceMinor" to ("互请差额" to "ごちそうの差額"),"receiptId" to ("小票" to "レシート"),"sessionId" to ("附件所属草稿" to "添付先の下書き"),"fileId" to ("附件" to "添付資料"),"mediaSession" to ("草稿附件会话" to "下書きの添付先"),
        "original" to ("原对象" to "元の対象"),"settlements" to ("相关结算" to "関連する決済"),"plans" to ("关联计划" to "関連プラン"),"bills" to ("关联账期" to "関連する請求"),"occurrences" to ("关联的固定支出期次" to "関連する固定費の予定"),"statementDecisions" to ("明细行关联" to "明細との関連"),"postingJson" to ("入账核对依据" to "計上照合の根拠"),"status" to ("状态" to "状態"),"recoveryDeadline" to ("恢复期限" to "復元期限"),"accounts" to ("账户数" to "口座数"),"records" to ("记录数" to "記録数"),"files" to ("文件数" to "ファイル数"),"financialPlans" to ("还款计划数" to "返済プラン数"),"statements" to ("官方明细份数" to "公式明細の件数"),"theme" to ("主题" to "テーマ"),"language" to ("语言" to "言語"),"startDate" to ("开始日期" to "開始日"),"budgetMinor" to ("预算金额" to "予算額"),"initialized" to ("已完成设置" to "設定完了"),"setupStep" to ("设置步骤" to "設定ステップ"),"archived" to ("已归档" to "アーカイブ済み"),
        "latitude" to ("纬度" to "緯度"),"longitude" to ("经度" to "経度"),"radiusMeters" to ("匹配半径（米）" to "選択半径（m）"),"accuracyMeters" to ("定位精度（米）" to "測位精度（m）"),"sortOrder" to ("排序位置" to "並び順"),
        "toAccountId" to ("转入账户" to "入金口座"),"toMinor" to ("到账金额" to "入金額"),"fromCurrency" to ("转出币种" to "出金通貨"),"toCurrency" to ("到账币种" to "入金通貨"),"fromDate" to ("转出日期" to "出金日"),"toDate" to ("到账日期" to "入金日"),"fromConfirmed" to ("转出已确认" to "出金確定"),"toConfirmed" to ("到账已确认" to "入金確定"),"expectedToMinor" to ("预计到账金额" to "入金見込額"),"expectedToCurrency" to ("预计到账币种" to "入金見込通貨"),"position" to ("手续费位置" to "手数料の扱い"),"deltaMinor" to ("入账变化" to "計上の変化"),"originalMinor" to ("原币金额" to "原通貨額"),"originalCurrency" to ("原币" to "原通貨"),"invalidatedAt" to ("明细行关联失效日" to "明細関連の失効日"),"participant" to ("参与人" to "参加者"),"friendId" to ("朋友" to "友達"),"treatId" to ("互请记录" to "ごちそう記録"),"weightsJson" to ("分摊份额" to "分担割合"),
        "object" to ("对象存在状态" to "対象の存在状態"),"references" to ("关联资料数量" to "関連情報の件数"),"draftKeys" to ("引用此账户的草稿" to "この口座を参照する下書き"),
        "settlement" to ("结算" to "決済"),"transfer" to ("转账" to "振替"),"components" to ("手续费等支出的金额构成" to "手数料などの支出内訳"),"activityId" to ("活动" to "シーン"),"occurrenceId" to ("固定支出期次" to "固定費の回"),"reserveUses" to ("预留使用" to "確保の使用"),"treat" to ("请客" to "おごり"),"allocations" to ("分摊" to "分担"),"merchantId" to ("商户" to "お店"),"attachmentIds" to ("附件" to "添付資料"),"receiptRevision" to ("小票版本" to "レシートの版"),"contract" to ("合同" to "契約"),"repayment" to ("还款" to "返済"),"repaymentAllocations" to ("还款分配" to "返済の充当"),"postings" to ("入账" to "計上"),"createdAt" to ("创建时间" to "作成日時"),"events" to ("记录" to "記録"),
        "text" to ("月度计划原文" to "月の計画の原文"),"value" to ("内容" to "内容"),"name" to ("名称" to "名前"),"type" to ("类型" to "種類"),"kind" to ("种类" to "種類"),"currency" to ("币种" to "通貨"),"openingMinor" to ("期初余额 / 欠款" to "期首残高・残債"),"statementReminderEnabled" to ("在首页提醒核对" to "ホームで照合を知らせる"),"defaultCardPayment" to ("卡片默认付款方式" to "カードの既定支払方法"),"openingDate" to ("期初日期" to "期首日"),"active" to ("启用" to "有効"),
        "date" to ("日期" to "日付"),"amountMinor" to ("金额" to "金額"),"baseMinor" to ("账本币金额" to "基準通貨額"),"accountId" to ("账户" to "口座"),"categoryId" to ("分类" to "カテゴリ"),"merchant" to ("商户" to "お店"),"note" to ("备注" to "メモ"),"historicalIncluded" to ("包含于期初" to "期首に含む"),"budgetExcluded" to ("不计入预算" to "予算に含めない"),"deletedAt" to ("回收站时间" to "削除日時"),"purgedAt" to ("清理时间" to "消去日時"),"originalEventId" to ("原记录" to "元の記録"),"eventId" to ("记录" to "記録"),
        "accountMinor" to ("入账金额" to "計上額"),"accountCurrency" to ("账户币种" to "口座通貨"),"confirmed" to ("已确认" to "確定済み"),"settlementDate" to ("入账日" to "計上日"),"rateSource" to ("汇率来源" to "レートの出典"),"rateDate" to ("汇率日期" to "レートの日付"),"expectedAccountMinor" to ("预计入账" to "計上見込"),"expectedBaseMinor" to ("预计账本币金额" to "基準通貨の見込額"),"manualRate" to ("手填汇率" to "手入力レート"),"expectedAccountCurrency" to ("预计账户币种" to "見込口座通貨"),"referenceRatesJson" to ("参考汇率" to "参考レート"),
        "cardBillingMonth" to ("实际归属账期" to "実際の請求締め月"),"cardPaymentMode" to ("付款模式" to "支払方式"),"cardPaymentChoice" to ("付款选择" to "支払の選択"),"cardPaymentPeriods" to ("分期期数" to "分割回数"),"cardPaymentMonth" to ("指定付款月" to "指定支払月"),"cardPaymentFeeMinor" to ("付款费用" to "支払手数料"),"cardPaymentRuleId" to ("付款规则" to "支払条件"),
        "ledgerMinor" to ("已确认余额" to "確定残高"),"asOfMinor" to ("当日余额" to "当日の残高"),"debt" to ("债务账户" to "借入口座"),"negative" to ("负余额" to "残高不足"),"parentId" to ("一级分类" to "親カテゴリ"),"favorite" to ("收藏" to "お気に入り"),"icon" to ("图标" to "アイコン"),
        "scope" to ("范围" to "範囲"),"projection" to ("预算计算" to "予算計算"),"month" to ("月份" to "月"),"limitMinor" to ("预算上限" to "予算上限"),"spentMinor" to ("已用" to "使用済み"),"allExpenseMinor" to ("全部支出" to "全支出"),"independentMinor" to ("不计入预算的支出" to "予算に含めない支出"),"reserveMinor" to ("预留" to "確保額"),"pendingCount" to ("待处理数量" to "未処理件数"),"fixedReserveMinor" to ("固定支出待付" to "固定費の予定額"),"activityReserveMinor" to ("活动预留" to "シーン確保額"),"fundReserveMinor" to ("资金预留" to "資金確保額"),"remainingMinor" to ("剩余" to "残り"),"availableMinor" to ("可用" to "利用可能"),"overBudget" to ("超预算" to "予算超過"),"overAvailable" to ("可用不足" to "利用可能額不足"),
        "config" to ("额度配置" to "利用枠設定"),"total" to ("总额度" to "総枠"),"installment" to ("分期" to "分割"),"revolving" to ("循环还款" to "リボ"),"capacityMinor" to ("上限" to "上限"),"usedMinor" to ("已用额度" to "利用中の額"),"excessMinor" to ("超额" to "超過額"),"issues" to ("待核对" to "要確認"),"effectiveTotalMinor" to ("限制后本账户预计可用" to "制限後の当口座の予測利用可能額"),"groupId" to ("共享额度组" to "共通枠"),"version" to ("版本" to "バージョン"),"effectiveFrom" to ("生效日期" to "適用日"),"totalMinor" to ("合计" to "合計"),"installmentMinor" to ("分期子额度上限" to "分割個別枠上限"),"revolvingMinor" to ("循环还款子额度上限" to "リボ個別枠上限"),"sharing" to ("额度共用方式" to "枠の共有方式"),"combinedMinor" to ("共用子额度上限" to "共通の内枠上限"),"basisDate" to ("已用额度的日期" to "利用中の額の基準日"),"usedTotalMinor" to ("合计已用" to "利用中の合計額"),"usedInstallmentMinor" to ("分期已用" to "分割の利用中額"),"usedRevolvingMinor" to ("循环已用" to "リボの利用中額"),"recovery" to ("额度恢复方式" to "枠の回復方式"),"recoveryDelayDays" to ("恢复延迟天数" to "回復までの日数"),"usageBasis" to ("已用额度的算法" to "利用中の額の計算方法"),"usageStart" to ("从何时开始占用额度" to "利用枠を使い始める時点"),"zoneId" to ("时区" to "タイムゾーン"),
        "mode" to ("模式" to "方式"),"json" to ("规则内容" to "条件内容"),"billing" to ("账期" to "請求期間"),"billingBaseId" to ("引用的账单日与扣款日" to "参照する締日と引落日"),"billingBaseOnly" to ("只保存账单日与扣款日" to "締日と引落日だけを保存"),"technicalDefaultsVersion" to ("技术默认版本" to "技術設定の既定版"),"technicalSources" to ("参数来源" to "設定の根拠"),"shiftWeekend" to ("周末顺延" to "土日の繰り下げ"),"closingDay" to ("结账日" to "締日"),"closingDayInCurrentBill" to ("结账日计入本期" to "締日を当期に含む"),"paymentMonthOffset" to ("付款月份偏移" to "支払月の繰越"),"paymentDay" to ("付款日" to "支払日"),"paymentAccountId" to ("付款账户" to "引落口座"),"bonusPayments" to ("奖金月付款" to "ボーナス払い"),"startMonth" to ("开始月份" to "開始月"),"startDay" to ("开始日" to "開始日"),"endMonth" to ("结束月份" to "終了月"),"endDay" to ("结束日" to "終了日"),"paymentMonth" to ("付款月份" to "支払月"),
        "percentagePayment" to ("比例月还" to "割合による月額"),"roundingUnitMinor" to ("取整单位" to "丸め単位"),"allowedPaymentDays" to ("可选付款日" to "選択可能な返済日"),"rate" to ("比例" to "割合"),"minimumPaymentOnly" to ("仅预计下次最低月还" to "次回の最低月額のみ予測"),"shiftHolidays" to ("节假日顺延" to "祝日繰り下げ"),
        "interest" to ("计息" to "利息計算"),"annualRate" to ("年率（小数）" to "年利率（小数）"),"frequency" to ("频率" to "頻度"),"balanceBasis" to ("余额依据" to "残高の基準"),"includeStart" to ("包含开始日" to "開始日を含む"),"includeEnd" to ("包含结束日" to "終了日を含む"),"yearDays" to ("年度天数" to "年間日数"),"rounding" to ("取整时点" to "端数処理の時点"),"roundingMode" to ("取整方向" to "端数処理の方向"),"firstCharge" to ("首次计费" to "初回手数料"),"method" to ("还款方式" to "返済方式"),"paymentMinor" to ("月设定金额" to "月設定額"),"tiers" to ("阶梯" to "残高別コース"),"upToMinor" to ("余额上限" to "残高上限"),"tierPaymentIncludesFees" to ("阶梯金额含费用" to "コース額に手数料を含む"),"allocation" to ("分配顺序" to "充当順序"),"automatic" to ("自动循环" to "自動リボ"),"tierBalanceDate" to ("阶梯余额判定日" to "残高コース判定日"),
        "supportedPeriods" to ("支持期数" to "対応回数"),"feeMethod" to ("费用算法" to "手数料の計算方式"),"totalFeeMinor" to ("总费用" to "総手数料"),"totalRate" to ("总费率（小数）" to "総料率（小数）"),"feeTable" to ("费用表" to "手数料表"),"periods" to ("期数" to "回数"),"feePerHundred" to ("每100单位费用" to "100通貨単位当たり手数料"),"principalRemainder" to ("本金尾差" to "元金端数"),"feeRemainder" to ("费用尾差" to "手数料端数"),"loanMethod" to ("贷款算法" to "ローン計算方式"),"loanInterest" to ("贷款计息" to "ローン利息"),"loanPrincipalRemainder" to ("贷款本金尾差" to "ローン元金端数"),"limitRecovery" to ("历史恢复规则" to "旧回復条件"),"unsupportedReason" to ("不适用原因" to "未対応の理由"),"deadlines" to ("办理期限" to "手続き期限"),
        "planId" to ("计划" to "プラン"),"sourceEventId" to ("来源记录" to "対象記録"),"origin" to ("来源" to "対象"),"principalMinor" to ("本金" to "元金"),"feeMinor" to ("费用" to "手数料"),"complete" to ("完整预测" to "全期間の予測"),"termsJson" to ("预测条件" to "予測条件"),"reconciliationJson" to ("核对依据" to "照合の根拠"),"terms" to ("日期与金额条件" to "日付・金額の条件"),"agreementDate" to ("合同或期初日期" to "契約・期首の日付"),"paymentDates" to ("付款日期" to "支払日"),"accrualWindows" to ("计息区间" to "計算期間"),"start" to ("开始" to "開始"),"end" to ("截止" to "終了"),"overrides" to ("平台逐期金额" to "返済先の各回金額"),"firstPeriodNumber" to ("合同起始期数" to "契約の開始回数"),"remainingFeeMinor" to ("剩余总费用" to "残手数料"),"currentArrangementConfirmed" to ("本机事实确认要求" to "端末での事実確認要件"),
        "number" to ("期数" to "回数"),"ruleVersionId" to ("计算规则" to "計算条件"),"predictedDate" to ("预测日期" to "予測日"),"predictedPrincipalMinor" to ("预测本金" to "予測元金"),"predictedFeeMinor" to ("预测费用" to "予測手数料"),"predictedTotalMinor" to ("预测合计" to "予測合計"),"confirmedDate" to ("确认日期" to "確定日"),"confirmedPrincipalMinor" to ("确认本金" to "確定元金"),"confirmedFeeMinor" to ("确认费用" to "確定手数料"),"confirmedTotalMinor" to ("确认合计" to "確定合計"),"basisJson" to ("计算依据" to "計算根拠"),"basis" to ("依据" to "根拠"),"facts" to ("实际事实" to "実際の事実"),"projections" to ("逐期预测" to "各回の予測"),"asOf" to ("基准日期" to "基準日"),"retainedBills" to ("保留账期" to "保持する請求"),"repayments" to ("实际还款" to "実返済"),"refunds" to ("退款" to "返金"),"revision" to ("事实修订" to "事実の改訂"),
        "firstRiskDate" to ("首次不足日期" to "初回不足日"),"firstGapMinor" to ("首次不足额" to "初回不足額"),
        "firstGapEstimated" to ("首次不足含估值" to "初回不足は見込み"),"firstGapLowerBoundMinor" to ("可证的最低不足额" to "根拠のある最小不足額"),
        "incompleteDate" to ("余额未知起始日" to "残高不明の開始日"),"lowerBoundMinor" to ("已知尚欠本金" to "既知の残元金"),
        "paidTowardEstimateMinor" to ("已付，欠款未减" to "支払済み・実請求額待ち"),"previousFeeInclusiveTotalMinor" to ("上次含费估值" to "前回の手数料込み見込額"),
        "confirmationIssues" to ("后续预测待核对" to "後続予測の要確認事項"),
        "conversions" to ("预算折算" to "予算の換算"),
        "item" to ("资金事项" to "資金項目"),"sourceId" to ("来源" to "対象"),"incoming" to ("流入" to "入金"),"accountDeltaMinor" to ("账户变动" to "口座の変動"),"estimated" to ("估算" to "見込"),"issue" to ("待核对" to "要確認"),"scheduledDate" to ("计划日期" to "予定日"),"referenceRate" to ("参考汇率" to "参考レート"),"baselineAfterMinor" to ("付款后余额" to "支払後の残高"),"includingIncomeAfterMinor" to ("包含预计收入后余额" to "入金見込を含む残高"),"baselineEstimated" to ("余额含估算" to "残高に見込を含む"),"includingEstimated" to ("合计余额含估算" to "合計残高に見込を含む")
    )
    return (workflowFieldLabels[key]?:financeFieldLabels[key]?:names[key])?.let{word(it.first,it.second)}?:word("补充依据","補足の根拠")
}

@Composable internal fun CommandRiskNotices(risks:List<CommandRisk>,s:BookSnapshot,model:ConfirmationModel) {
    for(risk in risks) {
        val missing=risk.code=="RULE_INCOMPLETE"||risk.code=="PREDICTION_INCOMPLETE"
        val step=if(missing)model.steps.firstOrNull{it.stepId==risk.subject}else null
        val subject=when {
            risk.code.startsWith("BUDGET")->risk.subject.substringBefore(':')+risk.subject.substringAfter(':',"").takeIf{it.isNotEmpty()}?.let{" · "+resolveName(it,s,model)}.orEmpty()
            step!=null->step.targets.joinToString{resolveName(it,s,model)}.ifBlank{commandName(step.command)}
            else->resolveName(risk.subject,s,model)
        }
        val amount=if(risk.currency!=null&&risk.minor!=null)(if(risk.detail=="ESTIMATED")"≈ "else "")+Money(Currency.valueOf(risk.currency),risk.minor).display()else ""
        val text=when(risk.code) {
            "STATEMENT_INVALIDATED"->word("保存后需重新核对 · $subject · ${risk.date} — ${risk.detail}",
                "保存後に再照合が必要 · $subject · ${risk.date} — ${risk.detail}")
            "NEGATIVE_BALANCE"->word("账户「$subject」余额为 $amount。","口座「$subject」の残高は $amount です。")
            "LIMIT_EXCESS"->{
                val scope=when(risk.detail){"installment"->word("分期额度","分割枠");"revolving"->word("循环额度","リボ枠");else->word("总额度","総枠")}
                word("「$subject」的${scope}预计超出 $amount。","「$subject」の${scope}は $amount の超過見込みです。")
            }
            "LIMIT_ISSUE"->"$subject · "+limitLabel(risk.detail)
            "BUDGET_EXCESS"->word("$subject 预算超出 $amount。","$subject の予算を $amount 超過します。")
            "BUDGET_FORECAST_EXCESS"->word("$subject 预算预计超出 $amount。","$subject の予算は $amount の超過見込みです。")
            "CASH_SHORTAGE"->word("账户「$subject」在 ${risk.date} 的预测余额为 $amount。","口座「$subject」の ${risk.date} の予測残高は $amount です。")
            "CASH_ISSUE"->"$subject · ${risk.date.orEmpty()} · "+cashIssue(risk.detail.orEmpty())
            else->"$subject · "+commandIssue(risk.detail.orEmpty())
        }
        if(missing)FinancialIssueRow(risk.detail.orEmpty(),text,12)
        else YText(text,12,color=LocalYohaku.current.warm)
    }
}

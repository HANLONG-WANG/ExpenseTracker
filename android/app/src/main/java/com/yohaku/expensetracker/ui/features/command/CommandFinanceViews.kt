package com.yohaku.expensetracker.ui.features.command

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.db.BILLING_BASE
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.domain.finance.FinancialRuleVersion
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.LocalYohaku
import kotlinx.serialization.json.*
import com.yohaku.expensetracker.ui.theme.word

internal val financeObjectTypes=setOf("revolvingBatchArchive","ruleValidation","contract","contractBalance","repayment","repaymentFunding","repaymentAllocation","contractPlan","arrangement","arrangementReconciliation","poolPaymentChange","billAdjustment","creditLimitConfig","creditLimitGroupSetting","creditLimitMember","creditLimitRecovery","creditLimitObservation","financialDraft")
internal val financeObjectLabels=mapOf("revolvingBatchArchive" to ("批量转换前的状态" to "一括変更前の状態"),
    "ruleValidation" to ("规则与账单核对" to "条件と請求の照合"),"contract" to ("借款合同" to "借入契約"),"contractBalance" to ("借贷剩余本金" to "借入の残元金"),
    "repaymentFunding" to ("这期还要还" to "この回の残り"),"repayment" to ("还款记录" to "返済の記録"),"repaymentAllocation" to ("还款分配" to "返済の充当"),"contractPlan" to ("合同与计划关联" to "契約とプランの関連"),
    "arrangement" to ("已办理安排" to "手続き済みの予定"),"arrangementReconciliation" to ("安排重新核对" to "予定の再確認"),"poolPaymentChange" to ("共同月付款变更" to "共通月払いの変更"),
    "billAdjustment" to ("原账单调整" to "元の請求の調整"),"creditLimitConfig" to ("额度设置" to "利用枠の設定"),"creditLimitGroupSetting" to ("共享额度组" to "共通利用枠"),
    "creditLimitMember" to ("共享额度成员" to "共通利用枠の所属口座"),"creditLimitRecovery" to ("额度恢复确认" to "利用枠回復の確認"),"creditLimitObservation" to ("平台可用额度" to "返済先の利用可能枠"),"financialDraft" to ("未完成草稿" to "未完了の下書き")
)
internal val financeFieldLabels=mapOf(
    "finalBillFeeMinor" to ("结清时的利息与手续费合计" to "完済時の利息・手数料累計"),
    "creditedMinor" to ("可抵扣金额" to "充当できる額"),"creditedCurrency" to ("抵扣币种" to "充当の通貨"),"creditEvidence" to ("依据" to "根拠"),
    "paid" to ("实际扣款" to "実出金額"),"received" to ("实际到账／实收" to "実入金・受取額"),"principal" to ("本金" to "元金"),"interest" to ("利息" to "利息"),"fee" to ("费用" to "手数料"),"sourceFee" to ("付款端费用" to "出金側手数料"),"feeBase" to ("费用本位币金额" to "手数料の基準通貨額"),"sourceFeeBase" to ("付款端费用本位币金额" to "出金側手数料の基準通貨額"),
    "principalDifferenceMinor" to ("本金差额" to "元金の差額"),"feeDifferenceMinor" to ("费用差额" to "手数料の差額"),"totalDifferenceMinor" to ("账单合计差额" to "請求合計の差額"),"dateChanged" to ("付款日期不同" to "支払日の相違"),"billRevision" to ("核对时的账单版本" to "照合時の請求の版"),
    "sourceCurrency" to ("付款端币种" to "出金側の通貨"),"fundingCurrency" to ("到账账户币种" to "入金先口座の通貨"),"separateFeeCurrency" to ("另付费用币种" to "別払い手数料の通貨"),
    "contractId" to ("借款合同" to "借入契約"),"fundingEventId" to ("借入记录" to "借入記録"),"fundingAccountId" to ("到账账户" to "入金先口座"),"receivedMinor" to ("实际到账／实收" to "実入金・受取額"),"withheldFeeMinor" to ("预扣费用" to "天引手数料"),"withheldFeeBaseMinor" to ("预扣费用本位币金额" to "天引手数料の基準通貨額"),
    "separateFeeMinor" to ("另付费用" to "別払い手数料"),"separateFeeAccountId" to ("另付费用账户" to "別払い手数料の口座"),"separateFeeBaseMinor" to ("另付费用本位币金额" to "別払い手数料の基準通貨額"),"sourceAccountId" to ("实际付款账户" to "実際の出金口座"),"debtAccountId" to ("债务账户" to "債務口座"),"interestMinor" to ("利息" to "利息"),"feeBaseMinor" to ("费用本位币金额" to "手数料の基準通貨額"),
    "clearingSource" to ("还款依据" to "返済の根拠"),"platformConfirmationDate" to ("平台确认日" to "返済先の確認日"),"clearingDate" to ("还款生效日" to "返済の適用日"),"platformConfirmed" to ("平台已确认还款" to "返済先が返済を確定"),"paymentType" to ("还款类型" to "返済の種類"),"linkedTransferEventId" to ("关联换汇记录" to "関連する両替記録"),"unexplainedMinor" to ("还没说明的差额" to "未解明の差額"),"unexplainedCurrency" to ("差额币种" to "差額の通貨"),"explainedInSourceMinor" to ("已说明部分折合付款币种" to "説明済み分の支払通貨換算額"),"explainedInSource" to ("已说明部分折合付款币种" to "説明済み分の支払通貨換算額"),"paymentEvidence" to ("付款核对依据" to "支払照合の根拠"),"sourceFeeMinor" to ("付款端费用" to "出金側の手数料"),"sourceFeeBaseMinor" to ("付款端费用本位币金额" to "出金側手数料の基準通貨額"),"originalInputJson" to ("最初录入的还款资料" to "最初の返済入力"),
    "arrangementId" to ("已办理安排" to "手続き済みの予定"),"originalPlanId" to ("原计划" to "元のプラン"),"targetPlanId" to ("变更后计划" to "変更後のプラン"),"effectiveDate" to ("生效日期" to "適用日"),"appliedAt" to ("实际办理时间" to "実際の手続き日時"),"changeFeeMinor" to ("变更手续费" to "変更手数料"),"feeTreatment" to ("原费用处理" to "元の手数料の扱い"),"originalFeeTreatment" to ("原费用处理" to "元の手数料の扱い"),"exceptionAccepted" to ("平台接受期限外办理" to "返済先が期限外手続きを受理"),
    "baselineJson" to ("办理前依据" to "手続き前の根拠"),"inputJson" to ("已办理变更内容" to "手続き済みの変更内容"),"comparisonJson" to ("办理前后比较" to "手続き前後の比較"),"reconciliationJson" to ("重新核对依据" to "再確認の根拠"),"parentReviewId" to ("前序核对" to "前の確認"),"physicalRefunds" to ("实际退款" to "実際の返金"),"verifiedBills" to ("已核对账期" to "確認済みの請求"),"unassignedOriginalMinor" to ("原计划未分配本金" to "元プランの未割当元金"),
    "pool" to ("循环还款计划" to "リボ・循環返済プラン"),"poolId" to ("循环还款计划" to "リボ・循環返済プラン"),"mergePoolId" to ("并入的循环还款计划" to "統合先のリボ・循環返済プラン"),"sourceDate" to ("起算日期" to "対象日付の基準"),"adoptExisting" to ("并入已有安排" to "既存の予定を統合"),"unallocatedShares" to ("未分配还款的计划归属" to "未充当返済の循環返済プラン帰属"),"paymentChanges" to ("月付款变更历史" to "月払い変更履歴"),"adoptedFees" to ("并入安排的费用" to "統合予定の手数料"),"includedInRetained" to ("已包含于保留账期" to "保持する請求に含む"),"waivedMinor" to ("已免除费用" to "免除済み手数料"),
    "setting" to ("月付款设置" to "月払い設定"),"fromPaymentDate" to ("从此付款日起生效" to "この支払日から適用"),"feeDate" to ("费用日期" to "手数料の日付"),"feeIncludedInRetained" to ("费用已含于保留账期" to "手数料を保持する請求に含む"),"mergeFeeDate" to ("合并费用日期" to "統合手数料の日付"),"mergeFeeIncludedInRetained" to ("合并费用已含于保留账期" to "統合手数料を保持する請求に含む"),"transferPrincipalMinor" to ("转入本金" to "移行元金"),"loanLimitDeltaMinor" to ("贷款已用额度的变化" to "ローン枠の利用中額の変化"),
    "accountIds" to ("成员账户" to "所属口座"),"sourceProof" to ("额度恢复的还款依据" to "利用枠回復の返済根拠"),"observedAt" to ("平台额度核对时间" to "利用枠の確認日時"),"voidedAt" to ("已作废" to "無効化済み"),"contextJson" to ("草稿用途" to "下書きの用途"),"valuesJson" to ("草稿内容" to "下書きの内容"),"category" to ("分类" to "カテゴリ"),
    "original" to ("原对象" to "元の対象"),"proposed" to ("变更后安排" to "変更後の予定"),"firstDueDate" to ("累计扣款截止日" to "支払累計の基準日"),"currentReductionMinor" to ("截至该日的累计扣款差额" to "基準日までの支払累計の差額"),"feesInOriginalHorizonMinor" to ("原范围内费用" to "元の期間内の手数料"),"feesInProposedHorizonMinor" to ("变更后范围内费用" to "変更後の期間内の手数料"),"totalExtraFeeMinor" to ("全期新增费用" to "全期間の追加手数料"),"originalUnscheduledPrincipalMinor" to ("原未安排本金" to "元の未予定元金"),"proposedRemainingPrincipalMinor" to ("变更后剩余本金" to "変更後の残元金"),"funding" to ("付款账户资金比较" to "出金口座の資金比較"),"fundingThrough" to ("资金预测截止日" to "資金予測の終了日"),"fundingUnassigned" to ("存在未指定付款账户" to "未指定の出金口座あり"),"fundingRates" to ("资金换算依据" to "資金換算の根拠"),"originalComplete" to ("原安排覆盖全期" to "元の予定は全期間を含む"),"proposedComplete" to ("变更后覆盖全期" to "変更後は全期間を含む"),"beforeGapMinor" to ("原来最多还差" to "元の最大不足額"),"afterGapMinor" to ("变更后最多还差" to "変更後の最大不足額"),"beforeIncomeGapMinor" to ("算上预计收入，原来还差" to "収入見込を含む元の不足額"),"afterIncomeGapMinor" to ("算上预计收入，现在还差" to "収入見込を含む新しい不足額"),"beforeRiskDate" to ("原风险日期" to "元の不足日"),"afterRiskDate" to ("变更后风险日期" to "変更後の不足日"),"referenceEstimated" to ("采用参考换算估值" to "参考換算による見込額"),"sourceGrossMinor" to ("来源本金总额" to "対象元金の総額"),"sourcePlanIds" to ("来源计划" to "対象プラン"),"retainedBillIds" to ("保留账期" to "保持する請求"),"exists" to ("来源仍存在" to "対象が存在する"),"grossMinor" to ("来源总额" to "対象の総額"),"contractPrincipalMinor" to ("合同本金" to "契約元金"),"contractMode" to ("合同方式" to "契約方式"),"openingSourceMinor" to ("核对后的期初本金" to "確認後の期首元金"),"manualComplete" to ("手工安排覆盖全期" to "手入力予定が全期間を含む"),"poolSourceDate" to ("循环还款计划的起算日期" to "リボ・循環返済プランの対象日基準"),"poolUnallocatedShares" to ("循环还款计划未分配还款归属" to "リボ・循環返済プランの未充当返済の帰属"),"undoGroupId" to ("批量转换批次" to "一括リボ変更"),
    "sources" to ("本金来源" to "元金の対象"),"payments" to ("实际还款" to "実際の返済"),"clearings" to ("已还本金" to "返済元金"),"adjustments" to ("欠款调整" to "残債の調整"),"billAdjustments" to ("账单调整" to "請求の調整"),"retained" to ("保留账期" to "保持する請求"),"arrangementFees" to ("已办理安排费用" to "手続き済み予定の手数料"),"explicitMinor" to ("明确归属金额" to "明示した帰属額"),"unallocatedMinor" to ("未分配本金" to "未充当元金"),"accountOpeningMinor" to ("账户期初欠款" to "口座の期首残高"),"targetMinor" to ("归属于本安排的本金" to "この予定に帰属する元金"),"allocationId" to ("还款分配" to "返済の充当"),"clearingMoves" to ("还款分配变更" to "返済充当の移行"),"poolSelection" to ("从循环还款计划转出范围" to "リボ・循環返済プランからの移行範囲"),"poolBillId" to ("循环还款计划内账期" to "循環返済プラン内の請求"),"cancelledFeeMinor" to ("平台取消费用" to "返済先が取消した手数料"),"unbilledPrincipalMinor" to ("尚未出账本金" to "未請求の元金"),"paymentSettings" to ("逐期付款设置" to "各回の支払設定"),"source" to ("原始来源" to "元の対象"),"input" to ("核对内容" to "確認内容"),"comparison" to ("前后比较" to "変更前後の比較")
)
@Composable internal fun financeObjectLabel(type:String):String?=financeObjectLabels[type]?.let{word(it.first,it.second)}

/** Only step snapshots are used here; no current-state repayment inference or confirmation. */
@Composable internal fun CommandRepaymentSummary(step:StepEffect,s:BookSnapshot,model:ConfirmationModel) {
    val entryEffect=step.objects.single{it.type=="entry"}
    val payment=step.objects.first{it.type=="repayment"&&it.key==entryEffect.key}
    val after=payment.after.jsonObject
    val entry=entryEffect.after.jsonObject
    val currency=Currency.valueOf(entry.getValue("currency").jsonPrimitive.content)
    val debtCurrency=Currency.valueOf(after.getValue("currency").jsonPrimitive.content)
    val source=after["clearingSource"]?.jsonPrimitive?.content?:if(after.getValue("platformConfirmed").jsonPrimitive.boolean)"PLATFORM" else "NONE"
    val unknown=word("未知","不明")
    fun money(row:JsonObject?,key:String,unit:Currency=debtCurrency)=row?.get(key)?.jsonPrimitive?.longOrNull?.let{Money(unit,it).display()}?:unknown
    val payer=entry.getValue("accountId").jsonPrimitive.content
    val debt=after["debtAccountId"]?.jsonPrimitive?.contentOrNull
    val paid=Money(currency,entry.getValue("amountMinor").jsonPrimitive.long).display()
    Column(Modifier.testTag("command-repayment-${step.stepId}"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        val from=resolveName(payer,s,model)
        val to=debt?.let{resolveName(it,s,model)}
        YText(if(to==null)word("从 $from 扣 $paid","$from から $paid")else word("从 $from 扣 $paid → 还 $to","$from から $paid → $to へ返済"),17,Modifier.testTag("command-repayment-headline"),bold=true,lineHeightMultiplier=1.45f)
        YStatusTag(clearingLabel(com.yohaku.expensetracker.domain.finance.ClearingSource.valueOf(source)))
        fun balance(id:String?)=step.objects.firstOrNull{it.type=="balance"&&it.key==id&&it.before!=it.after}
        val owed=balance(debt);val bank=balance(payer)
        val moves=listOfNotNull(owed?.let{CommandDelta(word("欠款","残債"),money(it.before as? JsonObject,"ledgerMinor"),money(it.after as? JsonObject,"ledgerMinor"))},
            bank?.let{CommandDelta(word("$from 余额","$from の残高"),money(it.before as? JsonObject,"ledgerMinor",currency),money(it.after as? JsonObject,"ledgerMinor",currency))})
        if(moves.isNotEmpty())CommandChange(to?:from,moves,number=true)
        // Zero costs are left to the details; an unknown one is always named.
        val extras=buildList {
            fun cost(label:String,key:String,unit:Currency){val value=after[key]?.jsonPrimitive?.longOrNull;if(value!=0L)add(label to (value?.let{Money(unit,it).display()}?:unknown))}
            cost(word("利息","利息"),"interestMinor",debtCurrency)
            cost(word("手续费","手数料"),"feeMinor",debtCurrency)
            cost(word("付款端手续费","出金側の手数料"),"sourceFeeMinor",currency)
            cost(word("还没说明的差额","未解明の差額"),"unexplainedMinor",currency)
            val effective=after["clearingDate"]?.jsonPrimitive?.contentOrNull
            if(source!="NONE"&&effective!=entry["date"]?.jsonPrimitive?.contentOrNull)add(word("还款生效日","返済の適用日") to (effective?:unknown))
        }
        if(extras.isNotEmpty())RecordFacts(extras)
        val targets=step.objects.filter{it.type=="repaymentAllocation"&&(it.after as? JsonObject)?.get("eventId")==JsonPrimitive(payment.key)}
        val funding=step.objects.filter{it.type=="repaymentFunding"}.associateBy{it.key}
        fun left(effect:ObjectEffect?):List<CommandDelta> {
            val old=effect?.before as? JsonObject;val now=effect?.after as? JsonObject
            return if(effect==null)emptyList()else listOf(CommandDelta("due",money(old,"outstandingMinor"),money(now,"outstandingMinor")),CommandDelta("cash",money(old,"cashRequiredMinor"),money(now,"cashRequiredMinor"))).filter{it.before!=it.after}
        }
        val due=word("这期还要还","この回の残り");val cash=word("还需准备","準備が必要な額")
        fun named(deltas:List<CommandDelta>)=deltas.map{it.copy(label=if(it.label=="due")due else cash)}
        YText(word("算在哪几期","充当先"),13,color=LocalYohaku.current.muted)
        if(targets.isEmpty())YText(word("没有指定账单或借款","請求・借入の指定なし"),13)
        targets.forEach{effect->
            val part=effect.after.jsonObject
            val bill=part["billId"]?.jsonPrimitive?.contentOrNull
            CommandChange(listOfNotNull(bill,part["contractId"]?.jsonPrimitive?.contentOrNull).joinToString(" · "){resolveName(it,s,model)},named(left(funding[bill])),number=true) {
                YText(repaymentComposition(money(part,"principalMinor"),money(part,"interestMinor"),money(part,"feeMinor")),13)
                part["finalBillFeeMinor"]?.jsonPrimitive?.longOrNull?.let{YText(word("结清时的利息与手续费合计","完済時の利息・手数料累計")+" · "+money(part,"finalBillFeeMinor"),12)}
            }
        }
        val allocated=targets.mapNotNull{it.after.jsonObject["billId"]?.jsonPrimitive?.contentOrNull}.toSet()
        funding.values.filter{it.key !in allocated&&left(it).isNotEmpty()}.forEach{CommandChange(resolveName(it.key,s,model),named(left(it)),number=true)}
    }
}

/** Only the command's captured before/after facts are used, including earlier steps in this batch. */
@Composable internal fun CommandFinancialChanges(step:StepEffect,s:BookSnapshot,model:ConfirmationModel) {
    val effects=step.objects
    effects.filter{it.type=="revolvingBatchArchive"}.forEach{effect->
        val evidence=effect.before.jsonObject
        val decoder=Json { ignoreUnknownKeys=true }
        FinancialBatchSummary(decoder.decodeFromJsonElement(com.yohaku.expensetracker.data.repository.BatchRestorationFacts.serializer(),evidence))
    }
    effects.filter{it.before!=it.after&&it.after is JsonObject&&it.type in setOf("arrangement","poolPaymentChange","creditLimitObservation")}.forEach{effect->
        val row=effect.after.jsonObject
        val observed=row["observedAt"]?.jsonPrimitive?.contentOrNull
        val raw=observed?:row["appliedAt"]?.jsonPrimitive?.contentOrNull
        if(raw!=null)FinancialTime(java.time.Instant.parse(raw),if(observed!=null)java.time.OffsetDateTime.parse(raw).offset else commandFinancialZone(row,effects)?:java.time.OffsetDateTime.parse(raw).offset,"command-${effect.key}",
            label=if(observed==null)word("办理时间","手続き日時")else word("核对时间","確認日時"))
    }
    val rules=if(step.command=="financialRule.addVersion")effects.filter{it.type=="rule"}else emptyList()
    rules.filter{it.before!=it.after&&it.after is JsonObject}.forEach{effect->
        val after=effect.after.jsonObject
        val account=after["accountId"]
        val mode=after["mode"]
        val previous=(effect.before as? JsonObject)?:rules.mapNotNull{it.before as? JsonObject}
            .filter{it["accountId"]==account&&it["mode"]==mode&&it.getValue("effectiveFrom").jsonPrimitive.content<=after.getValue("effectiveFrom").jsonPrimitive.content}
            .maxWithOrNull(compareBy<JsonObject>{it.getValue("effectiveFrom").jsonPrimitive.content}.thenBy{it.getValue("version").jsonPrimitive.int})
        val definition=after["json"] as? JsonObject
        if(definition!=null) {
            Column(Modifier.testTag("command-finance-rule-diff")) {
                val rule=commandJson.decodeFromJsonElement<FinancialRuleVersion>(definition)
                YText(financeLabel(if(rule.billingBaseOnly)BILLING_BASE else rule.mode.name)+" · "+word("${rule.effectiveFrom} 起","${rule.effectiveFrom} から"),13)
                com.yohaku.expensetracker.ui.features.FinancialRuleChangeSummary(
                    (previous?.get("json") as? JsonObject)?.let{commandJson.decodeFromJsonElement<FinancialRuleVersion>(it)},rule,s,
                    Currency.valueOf(effects.firstOrNull{it.type=="account"&&it.key==account?.jsonPrimitive?.contentOrNull}?.let{(it.after as? JsonObject)?.get("currency")?.jsonPrimitive?.contentOrNull}?:s.book.currency),
                    referenceName={stepFinanceName(it,step,s.book.language)})
            }
        }
    }
    effects.filter{it.type=="prediction"&&it.after is JsonObject}.forEach{effect->
        val after=effect.after.jsonObject;val before=effect.before as? JsonObject
        val retainedBefore=FinancialDisplayFacts.poolRetainedBillIds(before)
        val retainedAfter=FinancialDisplayFacts.poolRetainedBillIds(after)
        fun belongs(row:JsonObject,retained:Set<String>)=row["planId"]==JsonPrimitive(effect.key)||row["id"]?.jsonPrimitive?.contentOrNull in retained
        val bills=effects.filter{it.type=="bill"&&((it.before as? JsonObject)?.let{v->belongs(v,retainedBefore)}==true||(it.after as? JsonObject)?.let{v->belongs(v,retainedAfter)}==true)}
        if(effect.before!=effect.after||bills.any{it.before!=it.after}) {
            val oldBills=bills.mapNotNull{it.before as? JsonObject}.filter{belongs(it,retainedBefore)}
            val newBills=bills.mapNotNull{it.after as? JsonObject}.filter{belongs(it,retainedAfter)}
            val currency=Currency.valueOf(after.getValue("currency").jsonPrimitive.content)
            Column(Modifier.testTag("command-finance-plan-${effect.key}"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                FinancialPlanChangeSummary(after.getValue("name").jsonPrimitive.content,FinancialDisplayFacts.plan(before,after,oldBills,newBills),currency)
                val oldPool=(before?.get("termsJson") as? JsonObject)?.get("pool") as? JsonObject
                val pool=(after["termsJson"] as? JsonObject)?.get("pool") as? JsonObject
                if(pool!=null) {
                    FinancialFieldChanges(FinancialDisplayFacts.fields(oldPool,pool,FinancialDisplayFacts.poolFields),currency,first=oldPool==null)
                    if(pool["facts"] is JsonObject)FinancialPoolScopeFacts(FinancialDisplayFacts.poolScope(pool,oldPool),currency)
                }
            }
        }
    }
    effects.filter{it.type=="creditLimitConfig"&&it.before!=it.after&&it.after is JsonObject}.forEach{effect->
        val after=effect.after.jsonObject
        val capturedLimit=effects.firstOrNull{it.type=="creditLimit"&&JsonPrimitive(it.key)==after["accountId"]}?.before as? JsonObject
        val before=(effect.before as? JsonObject)?:effects.filter{it.type=="creditLimitConfig"}.mapNotNull{it.before as? JsonObject}
            .filter{it["accountId"]==after["accountId"]}.maxByOrNull{it.getValue("version").jsonPrimitive.int}
            ?:(capturedLimit?.get("config") as? JsonObject)
        val changes=FinancialDisplayFacts.limitChanges(before,after)
        FinancialLimitRelationship(FinancialDisplayFacts.limitRelationship(after),Currency.valueOf(after.getValue("currency").jsonPrimitive.content),omitCaps=changes.map{it.fieldKey}.toSet())
        FinancialChangeSummary {
            FinancialFieldChanges(changes,Currency.valueOf(after.getValue("currency").jsonPrimitive.content),first=before==null)
        }
    }
    effects.filter{it.type=="creditLimitGroupSetting"&&it.before!=it.after&&it.after is JsonObject}.forEach{effect->
        val after=effect.after.jsonObject;val before=effect.before as? JsonObject
        FinancialChangeSummary { FinancialFieldChanges(FinancialDisplayFacts.fields(before,after,FinancialDisplayFacts.limitGroupFields),Currency.valueOf(after.getValue("currency").jsonPrimitive.content),first=before==null) }
    }
    effects.filter{it.type=="arrangementReconciliation"&&it.before!=it.after&&it.after is JsonObject}.forEach{effect->
        val after=effect.after.jsonObject
        val before=(effect.before as? JsonObject)?:effects.filter{it.type=="arrangementReconciliation"}.mapNotNull{it.before as? JsonObject}.firstOrNull{it["planId"]==after["planId"]}
        val input=after.getValue("input").jsonObject;val old=before?.get("input") as? JsonObject
        val plan=effects.first{it.type=="prediction"&&JsonPrimitive(it.key)==after["planId"]}.after.jsonObject
        val loanAccount=effects.first{it.type=="account"&&JsonPrimitive(it.key)==plan["accountId"]}.after.jsonObject["type"]==JsonPrimitive("LOAN")
        FinancialChangeSummary {
            FinancialFieldChanges(FinancialDisplayFacts.reconciliation(old,input,loanAccount),Currency.valueOf(after.getValue("currency").jsonPrimitive.content),first=old==null)
        }
    }
}

/** Detailed comparison follows the step's summary and visible blockers. */
@Composable internal fun CommandFinancialComparison(step:StepEffect,s:BookSnapshot,model:ConfirmationModel) {
    val effects=step.objects
    effects.filter{it.before!=it.after&&it.type in setOf("arrangement","poolPaymentChange")}.forEach{effect->
        val after=effect.after as? JsonObject
        val archived=(after?.get("comparisonJson")?:after?.get("comparison")) as? JsonObject
        if(archived!=null) {
            val comparison=Json { ignoreUnknownKeys=true }.decodeFromJsonElement(com.yohaku.expensetracker.data.repository.FinancialArrangementComparison.serializer(),archived)
            val currency=Currency.valueOf(after?.get("currency")?.jsonPrimitive?.contentOrNull?:s.book.currency)
            Column(Modifier.testTag("command-finance-comparison"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ResultFigures(listOf(comparison.cumulativePaymentFigure(currency)),"command-payment-through")
                FinancialDateComparison(comparison,currency,s,accountName={stepFinanceName(it,step,s.book.language)})
            }
        }
    }
}

/** Names, too, belong to this step; later steps/current data must not replace the baseline. */
private fun stepFinanceName(id:String,step:StepEffect,language:String):String {
    val effect=step.objects.firstOrNull{it.key==id}
    val row=(effect?.after as? JsonObject)?:effect?.before as? JsonObject
    row?.get("name")?.jsonPrimitive?.contentOrNull?.let{return it}
    if(effect?.type=="bill"&&row!=null)return listOfNotNull(row["number"]?.jsonPrimitive?.contentOrNull,row["confirmedDate"]?.jsonPrimitive?.contentOrNull?:row["predictedDate"]?.jsonPrimitive?.contentOrNull).joinToString(" · ")
    return if(language=="ja")"元の情報を要確認"else"原资料待核查"
}


/** Uses this step's captured rule versions, never today's database configuration. */
internal fun commandFinancialZone(row:JsonObject,effects:List<ObjectEffect>,after:Boolean=true):java.time.ZoneId? {
    fun text(v:JsonObject?,key:String)=(v?.get(key) as? JsonPrimitive)?.contentOrNull
    text(row,"zoneId")?.let{return java.time.ZoneId.of(it)}
    val input=row["inputJson"] as? JsonObject
    val planId=text(input,"mergePoolId")?:text(row,"planId")?:text(row,"targetPlanId")
    fun value(effect:ObjectEffect)=(if(after)effect.after else effect.before) as? JsonObject
    val plan=effects.firstOrNull{it.type=="prediction"&&it.key==planId}?.let(::value)?:row.takeIf{it["termsJson"] is JsonObject}
    val date=text(row,"effectiveDate")?:text(input?.get("terms") as? JsonObject,"agreementDate")
        ?:text((plan?.get("termsJson") as? JsonObject)?.get("terms") as? JsonObject,"agreementDate")?:"9999-12-31"
    val mode=text(input,"mode")?:text(plan,"mode")
    val accountId=text(plan,"accountId")?:text(row,"accountId")
    val stored=(((plan?.get("termsJson") as? JsonObject)?.get("pool") as? JsonObject)?.get("facts") as? JsonObject)?.get("rules") as? JsonArray
    val rules=stored?.map{it.jsonObject}?:effects.filter{it.type=="rule"}.mapNotNull(::value).filter{accountId!=null&&text(it,"accountId")==accountId}
    val rule=rules.filter{text(it,"mode")==mode&&(text(it,"effectiveFrom")?:"9999-12-31")<=date}
        .maxWithOrNull(compareBy<JsonObject>{text(it,"effectiveFrom")}.thenBy{it["version"]?.jsonPrimitive?.intOrNull?:0})
    return (rule?.get("json") as? JsonObject)?.let{text(it,"zoneId")}?.let(java.time.ZoneId::of)
}

/** A nested historical payment change uses its own effective date, not the outer plan's latest date. */
internal fun commandFieldZone(root:JsonObject,path:String,effects:List<ObjectEffect>,after:Boolean):java.time.ZoneId? {
    var value:JsonElement=root
    val parents=mutableListOf(root)
    for(part in path.split('.').dropLast(1)) {
        value=when(val current=value){is JsonObject->current[part];is JsonArray->part.toIntOrNull()?.let{current.getOrNull(it - 1)};else->null}?:break
        if(value is JsonObject)parents+=value
    }
    val operation=parents.lastOrNull{it.containsKey("appliedAt")}?:root
    val plan=parents.lastOrNull{it.containsKey("termsJson")}
    val scoped=if(plan!=null)JsonObject(plan+operation+mapOf("planId" to plan.getValue("id")))else operation
    return commandFinancialZone(scoped,effects,after)
}

@Composable internal fun commandRequirementText(requirement:ConfirmationRequirement,model:ConfirmationModel):String {
    val language=com.yohaku.expensetracker.ui.theme.LocalLanguage.current
    val text=if(language=="ja")requirement.ja else requirement.zh
    val step=model.steps.firstOrNull{it.stepId==requirement.stepId}?:return text
    if(!step.command.startsWith("financial")&&!step.command.startsWith("creditLimit"))return text
    val effects=step.objects
    return Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}:\\d{2})").replace(text){match->
        val raw=match.value
        val row=effects.mapNotNull{it.after as? JsonObject}.firstOrNull{it["appliedAt"]==JsonPrimitive(raw)||it["observedAt"]==JsonPrimitive(raw)}
        val zone=if(row?.get("observedAt")!=null)java.time.OffsetDateTime.parse(raw).offset else row?.let{commandFinancialZone(it,effects)}?:java.time.OffsetDateTime.parse(raw).offset
        FinancialDisplayFacts.time(java.time.Instant.parse(raw),zone,language)
    }
}

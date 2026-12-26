package com.yohaku.expensetracker.ui.features.command

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.json.*
import java.time.Instant
import java.time.ZoneId

@Composable internal fun CommandHistoryScreen(s:BookSnapshot,vm:AppViewModel) {
    YPageHeader(pageName("command-history"))
    val commands=vm.commands
    val loaded by remember(s.book.id){commands.history(s.book.id)}.collectAsStateWithLifecycle(null)
    val history=loaded?:return
    if(history.isEmpty())YEmpty(word("还没有方案","プランはまだありません"),{vm.navigate("command-submit")},word("让云端帮我记账","クラウドに記帳を頼む"))
    val fallback=word("办理方案","手続きプラン")
    val localRules=word("付款规则","支払条件")
    YList {history.forEach{row->key(row.planId) {
        val plan=remember(row.planJson){runCatching{readCommandDocument<CommandPlan>(row.planJson)}.getOrNull()}
        val excluded=remember(row.excludedStepsJson){commandJson.decodeFromString<List<String>>(row.excludedStepsJson).size}
        val steps=(plan?.steps?.size?:0)-excluded
        val done=row.status in listOf("EXECUTED","UNDONE")
        val effects by remember(row.planId){commands.effects(row.planId)}.collectAsStateWithLifecycle(emptyList())
        val open=if(done)effects.count{it.status in listOf("WAITING","RETRY")}else 0
        val title=when {
            row.undoOf!=null->undoTitle(history.firstOrNull{it.planId==row.undoOf})
            plan==null->word("无法识别的方案","読み取れないプラン")
            else->planTitle(plan,if(row.origin=="local")localRules else fallback)
        }
        val state=commandStatus(row.status)
        val warned=row.status in listOf("PENDING","FAILED")
        YListRow(title,Modifier.testTag("command-open-${row.planId}"),
            note=listOfNotNull(planDay(row.undoneAt?:row.executedAt?:row.createdAt),
                if(row.status=="ANSWER")word("回答","回答")else if(warned)null else state,
                if(steps>0&&row.undoOf==null)word("$steps 步","$steps 件")else null).joinToString(" · "),
            status=if(warned)state else if(open>0)word("待继续 $open","続きあり $open 件")else "",onClick={vm.openCommandPlan(row.planId)})
    }}}
}

private fun planDay(at:Long):String {
    val day=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    return (if(day.year==java.time.LocalDate.now().year)"" else "${day.year}/")+"${day.monthValue}/${day.dayOfMonth}"
}

/** The first words of the assistant's message, without Markdown heading marks. */
@Composable internal fun planTitle(plan:CommandPlan,fallback:String):String=
    localizedCommand(plan.message).lineSequence().firstOrNull{it.isNotBlank()}?.trim()?.trimStart('#')?.trim()?.take(100)?.takeIf{it.isNotEmpty()}?:fallback

@Composable internal fun undoTitle(original:CommandPlanEntity?):String {
    val fallback=word("办理方案","手続きプラン")
    val plan=remember(original?.planJson){original?.let{readCommandDocument<CommandPlan>(it.planJson)}}
    val title=plan?.let{planTitle(it,fallback)}?:fallback
    return word("撤销「${title}」","「${title}」を取り消す")
}
@Composable internal fun undoObjectType(table:String)=when(table) {
    "financial_requests"->word("本期扣款信息的修改","引落情報の変更")
    "statement_no_activity"->word("无交易确认","取引なしの確認")
    "statement_batches"->word("官方明细","公式明細")
    "balance_observations"->word("实际余额记录","実際の残高の記録")
    "receipt_item_documents"->word("商品明细","商品明細");"analysis_preferences"->word("分析设置","分析項目");"attachment_links"->word("记录附件关系","記録の添付関係");"receipts"->word("小票归属","レシートの帰属");"receipt_images"->word("小票图片关系","レシート画像の関連");
    "activities"->word("活动","シーン");"activity_reserves"->word("预留","確保");"recurrences"->word("固定支出","固定費");"occurrences"->word("固定支出期次","固定費の予定");"expected_incomes"->word("预计收入","収入予定");"treats"->word("请客记录","ごちそう記録");"activity_budgets"->word("活动分类预算","シーンのカテゴリ予算");"activity_participants"->word("活动参与关系","シーンの参加関係");"book_features"->word("活动模式设置","シーンモード設定");"treat_allocations"->word("请客份额","ごちそうの取り分");"reserve_uses"->word("预留使用关系","確保の使用関係");"draft_media"->word("草稿暂存附件关系","下書きの添付関係");
    "books"->word("账本","帳簿");"categories"->word("分类","カテゴリ");"merchants"->word("商户","お店");"merchant_locations"->word("保存地点","保存した場所");"friends"->word("朋友","友達");"entry_templates"->word("记账模板","記録テンプレート");"budgets"->word("预算设置","予算設定");"settlements"->word("结算","決済");"transfers"->word("转账","振替");"expense_components"->word("手续费","手数料");"event_places"->word("记录地点","記録の場所");
    "financial_rule_validations"->word("规则核对记录","条件の検証記録");"debt_contracts"->word("借款合同","借入契約");"financial_repayments"->word("还款","返済");"financial_repayment_allocations"->word("还款分配关系","返済の充当関係");"financial_contract_plans"->word("合同与计划关联","契約とプランの関連");"financial_arrangements"->word("已办理的安排","手続き済みの予定");"financial_bill_adjustments"->word("账单调整","請求の調整");"credit_limit_groups"->word("共享额度组","共通利用枠");"credit_limit_group_members"->word("共享额度成员关系","共通利用枠の所属関係");"credit_limit_group_revisions"->word("共享额度更新","共通利用枠の更新履歴");"credit_limit_recoveries"->word("额度恢复确认","利用枠回復の確認");"credit_limit_observations"->word("可用额度记录","利用可能枠の確認");
    "monthly_plans"->word("月度计划","月の計画");"accounts"->word("账户","口座");"financial_rules"->word("计算规则","計算条件");"financial_plans"->word("还款计划","返済プラン");"financial_bills"->word("账期","請求期間");"financial_plan_revisions"->word("预测更新","予測の履歴");"credit_limit_configs"->word("额度设置","利用枠の設定")
    "events"->word("记录","記録");"revisions"->word("记录更新","記録の更新履歴");"drafts","financial_drafts"->word("草稿","下書き");"postings"->word("入账","計上");else->word("关联资料","関連情報")
}
@Composable internal fun commandTime(value:Long)=com.yohaku.expensetracker.ui.features.FinancialDisplayFacts.time(Instant.ofEpochMilli(value),ZoneId.systemDefault(),LocalLanguage.current)
@Composable internal fun commandConflictValue(value:JsonElement,conflict:UndoConflict,s:BookSnapshot,model:ConfirmationModel):String {
    if(value==JsonNull)return word("不存在 / 无值","存在しない／値なし")
    if(value !is JsonPrimitive)return word("关联内容已变化","関連する内容が変わりました")
    val currency=s.accounts.firstOrNull{it.id==conflict.key}?.currency?:s.events.firstOrNull{it.id==conflict.key}?.currency?:(model.net.firstOrNull{it.key==conflict.key}?.let{(it.before as? JsonObject)?:it.after as? JsonObject})?.get("currency")?.jsonPrimitive?.contentOrNull?:s.book.currency
    val key=if(conflict.type=="preference")conflict.key else conflict.field.substringAfterLast('.')
    if(conflict.type=="statement_no_activity" && key=="confirmedAt")value.longOrNull?.let{return commandTime(it)}
    val unit=if(key=="baseMinor"||key.endsWith("BaseMinor"))s.book.currency else currency
    return fieldValue(value to unit,key,currency,s,model)
}
@Composable internal fun commandConflictField(field:String)=field.split('.').map{fieldName(it)}.joinToString(" / ")

@Composable internal fun commandName(name:String):String {
    val namePair=commandBusinessName(name)
    return word(namePair.first,namePair.second)
}
@Composable internal fun commandStepName(number:Int,command:String):String {
    val title=commandStepTitle(number,command)
    return word(title.first,title.second)
}
@Composable internal fun commandStatus(status:String)=when(status){"ANSWER"->word("回答","回答");"PENDING"->word("待确认","確認待ち");"EXECUTED"->word("已执行","実行済み");"UNDONE"->word("已撤销","取消済み");"REJECTED"->word("已拒绝","拒否済み");else->word("失败","失敗")}
@Composable internal fun localizedCommand(text:String)=if(LocalLanguage.current=="ja")text.substringAfter(" / ",text)else text.substringBefore(" / ")
@Composable internal fun commandIssue(text:String)=when(text){"previousStep.incomplete"->word("前一步缺资料，这一步还没有试算","前のステップの情報不足により、まだ試算できません");else->when {
    text.startsWith("limit.")->limitLabel(text)
    text in setOf("REVOLVING_OCCURRENCE_UNCOVERED","PAYMENT_ACCOUNT_INACTIVE","INCOME_RECEIPT_CHANGED","REFERENCE_CONVERSION","FEE_PENDING","PRINCIPAL_SPLIT_PENDING","AWAITING_ACTUAL_REQUEST","PREVIOUS_ESTIMATE","STALE_PLAN","PENDING_POSTING","DEBT_PAYMENT_UNSCHEDULED","PAYMENT_ACCOUNT_REQUIRED","RESERVE_ACCOUNT_REQUIRED","UNKNOWN_CONVERSION","PENDING_CLEARING_AMOUNT","PENDING_CLEARING")->cashIssue(text)
    else->financialIssueTitle(text)
}}

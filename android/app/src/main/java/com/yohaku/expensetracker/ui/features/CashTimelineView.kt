package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate

@Composable internal fun CashTimelineView(s:BookSnapshot,filter:AnalysisFilter,vm:AppViewModel,onRecurring:()->Unit,onActivity:(String)->Unit,onRecord:(EventEntity)->Unit,onFinancial:(String)->Unit,outlook:FinancialOutlookRead?=null,onTimelineItem:((CashTimelineItem)->Unit)?=null,onRetry:(()->Unit)?=null,beforeTimeline:@Composable ()->Unit={}) {
    var attempt by remember{mutableIntStateOf(0)}
    val read=outlook?:rememberFinancialOutlook(s,vm,LocalDate.parse(filter.end),attempt).value

    when(val state=read) {
        FinancialOutlookRead.Loading->{YText(word("正在计算资金安排…","資金予定を計算中…"),12);beforeTimeline()}
        is FinancialOutlookRead.Failure->{YText(state.message,12);YButton(word("重新读取","再読込"),{if(onRetry!=null)onRetry()else attempt++});beforeTimeline()}
        is FinancialOutlookRead.Ready->{
            val t=state.timeline
            FinancialBudgetScenario(state.pace,Currency.valueOf(s.book.currency))
            beforeTimeline()
            YText(word("以今天实际资金为起点，按账户独立推算；分类、商户与活动筛选不移除其他扣款。未到账收入另列情景。","本日の実資金を起点に口座別に推計。他の引落はカテゴリ・お店・シーンの絞込で除外しません。未入金の収入は別シナリオです。"),11)
            ThemeSection(word("实际付款账户的时间线","引落口座ごとの予定"))
            YText(t.asOf+" → "+t.through,12)
            if(t.openings.isNotEmpty())RecordFacts(t.openings.map{o->o.account.name+" · "+o.account.currency to Money(Currency.valueOf(o.account.currency),o.actualMinor).display()})
            YText(word("同一天未配置扣款顺序，先扣后入；活动预留从可安排资金中扣除，不是真实支出。待确认金额影响后，余额显示未知。","同日の処理順が未設定のため出金を先に計算。シーン確保額は予定に使える資金から差し引き、実支出にはしません。未確定額の影響後は残高を不明と表示します。"),11,color=LocalYohaku.current.muted)
            val rows=t.steps.filter{it.item.date>=maxOf(filter.start,t.asOf) && !(it.item.amountMinor==0L && it.item.estimated)}
            if(rows.isEmpty())YEmpty(word("这个期间没有已知资金安排。","この期間の既知の資金予定はありません。"))
            rows.forEach{step->
                val item=step.item;val account=s.accounts.firstOrNull{it.id==item.accountId}
                Column(Modifier.testTag("cash-${item.id}")) {
                    FutureTimelineRow(item.id,item.date,if(item.name in EntryKind.entries.map{it.name})entryKindName(EntryKind.valueOf(item.name))else item.name,account?.let{it.name+" · "+it.currency}?:word("付款账户未确定","引落口座未定"),
                        item.signedAmount(),
                        when(item.kind){"REQUEST"->(if(item.requestAmountSource=="platform")word("平台确定额","返済先の確定額")else word("本地组成","帳簿内訳"))+" · "+requestTerm(item.requestCoverage.orEmpty())+if(item.pendingRequestDetails)word(" · 另有明细待核"," · 未照合の明細あり")else ""; "EXPECTED_INCOME"->word("预计收入 · 尚未到账","収入予定・未入金");"RESERVE"->word("主动资金预留 · 非实际支出","自分で設定した資金確保・実支出ではない");else->if(item.estimated)word("预计 / 待确认安排","見込み・確認待ち予定")else word("已知安排","既知の予定")},atRisk=step.baselineAfterMinor?.let{it<0}==true,last=step===rows.last()) {
                    val unknown=word("未知 / 请补充资料","不明・情報を補足してください")
                    fun amount(n:Long?,estimated:Boolean=false)=if(account==null||n==null)unknown else (if(estimated)"≈ "else"")+Money(Currency.valueOf(account.currency),n).display()
                    YText(word("不含预计收入，安排后：","収入見込みなし・予定後：")+amount(step.baselineAfterMinor,step.baselineEstimated),11,Modifier.padding(top=9.dp),color=if(step.baselineAfterMinor?.let{it<0}==true)LocalYohaku.current.warm else LocalYohaku.current.muted)
                    YText(word("含预计收入情景：","収入見込みあり：")+amount(step.includingIncomeAfterMinor,step.includingEstimated),11,color=LocalYohaku.current.muted)
                    if(step.baselineAfterMinor?.let{it<0}==true)YText(word("基础情景存在本账户资金缺口：","基本シナリオでこの口座に不足：")+amount(Math.negateExact(step.baselineAfterMinor),step.baselineEstimated),13,Modifier.testTag("cash-gap-${item.id}"),color=LocalYohaku.current.warm)
                    if(item.scheduledDate!=item.date)YText(word("原安排 / 记录日期：","元の予定・記録日：")+item.scheduledDate,11,color=LocalYohaku.current.muted)
                    item.referenceRate?.let{ReferenceRateFacts(it)}
                    CashItemEvidence(item)
                    if(onTimelineItem!=null)YLink(word("查看并处理安排","予定を確認・対応"),{onTimelineItem(item)},Modifier.testTag("cash-open-${item.id}"))
                    else when(item.kind) {
                        "REQUEST","BILL","CARD_RECURRENCE"->YLink(word("查看账单与调整方案","請求・支払方法を見る"),{onFinancial(item.sourceId)},Modifier.testTag("cash-open-${item.id}"))
                        "RECURRENCE"->YLink(word("查看固定支出","固定費を見る"),onRecurring)
                        "RESERVE"->YLink(word("查看活动预留","シーンの確保を見る"),{onActivity(item.sourceId)})
                        "ACTUAL","TRANSFER"->s.visibleEvents.firstOrNull{it.id==item.sourceId}?.let{e->YLink(word("查看实际记录","実際の記録を見る"),{onRecord(e)})}
                    }
                    }
                }
            }
        }
    }
}
@Composable internal fun CashItemEvidence(item:CashTimelineItem) {
    item.paidTowardEstimateMinor?.let{
        val amount=outlookAmount(item.currency,it)
        YText(word("已付 $amount，等实际请求额","$amount 支払済み・実請求額待ち"),12)
    }
    item.lowerBoundMinor?.let{
        YText(word("已知尚欠本金 ","既知の残元金 ")+outlookAmount(item.currency,it),11)
    }
    item.issue?.let{YText(cashIssue(it),11,color=LocalYohaku.current.warm)}
}

@Composable internal fun cashIssue(code:String)=when(code) {
    "REVOLVING_OCCURRENCE_UNCOVERED"->word("这笔固定支出尚未记账，循环还款预测尚未覆盖其扣款。","この固定費は未記帳のため、リボ返済予測に含まれていません。")
    "CARD_PAYMENT_CHOICE_REQUIRED"->word("固定支出尚未指定信用卡付款方式，请补上。","固定費のカード支払方法が未指定です。固定費を編集してください。")
    "CARD_AUTOMATIC_RULE_INCOMPLETE"->word("自动循环还款设置未补齐，请核对消费日期有效的卡规则。","自動リボ設定が未補完です。利用日に有効なカード条件を確認してください。")
    "CARD_SINGLE_RULE_INCOMPLETE"->word("一次付尚无已确定账单，请核对原件或消费日适用的规则。","一括払いの請求が未確定です。原本または利用日時点の条件をご確認ください。")
    "CARD_RULE_STARTS_LATER"->word("消费日早于卡规则的生效日，未进入扣款预测。","利用日がカード条件の適用日より前のため、引落予測に入っていません。")
    "CARD_BONUS_RULE_INCOMPLETE"->word("奖金月付款规则未补齐，请核对适用期间和付款日期。","ボーナス払い条件が未補完です。利用期間と支払日を確認してください。")
    "CARD_INSTALLMENT_RULE_INCOMPLETE"->word("分期规则未补齐，请核对期数、费用和付款日期。","分割払い条件が未補完です。回数・手数料・支払日を確認してください。")
    "CARD_INSTALLMENT_PERIODS_UNSUPPORTED"->word("固定支出的分期回数未填写或不受卡规则支持，请核对分期规则及固定支出。","固定費の分割回数が未指定またはカード条件の対象外です。分割条件と固定費を確認してください。")
    "CARD_PAYMENT_ACCOUNT_REQUIRED"->word("卡规则未指定有效资金付款账户，请补齐付款账户。","カード条件に有効な資金引落口座がありません。引落口座を設定してください。")
    "CARD_PAYMENT_ACCOUNT_INACTIVE"->word("卡规则的付款账户已停用，请重新指定付款账户。","カード条件の引落口座が停止中です。引落口座を指定し直してください。")
    "CARD_ACCOUNT_INACTIVE"->word("信用卡账户已停用，请核对账户及固定支出。","カード口座が停止中です。口座と固定費を確認してください。")
    "PAYMENT_ACCOUNT_INACTIVE"->word("所选资金账户已停用，请重新确认实际收付款账户。","選択した資金口座は停止中です。実際の入出金口座を再確認してください。")
    "INCOME_RECEIPT_CHANGED"->word("关联的实际收入已删除或改变，请核对到账。","関連する実収入が削除・変更されています。入金を確認してください。")
    "REFERENCE_CONVERSION"->word("折算按参考汇率估计，扣后余额暂估，请核对实际汇率和费用。","参考レート換算のため残高は見込みです。実際のレートと手数料を確認してください。")
    "PRINCIPAL_SPLIT_PENDING"->word("前期本金未拆分，本期备款沿用估值，请补前期本金。","前回の元金内訳が不明で当期の必要額は見込みです。前回の元金を入力してください。")
    "FEE_PENDING"->word("费用未确认，备款为估值，请核对账单费用。","手数料が未確定のため必要額は見込みです。明細の手数料を確認してください。")
    "AWAITING_ACTUAL_REQUEST"->word("实际请求额未确认，剩余备款待核，请补平台账单。","実請求額が未確定で必要残額は要確認です。返済先の明細を追加してください。")
    "PREVIOUS_ESTIMATE"->word("沿用上次同一期的估值","同じ回の前回見込額を使用")
    "STALE_PLAN"->word("原预测资料已变化，请核查并重算后再判断缺口。","予測の根拠が変わっています。確認・再計算してから不足を判定してください。")
    "PENDING_POSTING"->word("资金端尚未确认；此处按已填日期/金额预测，不代表已到账。","出入金は未確認。入力日・金額からの予測で、入金済みを意味しません。")
    "DEBT_PAYMENT_UNSCHEDULED"->word("此安排使用债务账户，尚无实际资金扣款安排。","この予定は借入口座を使用し、実資金の引落予定が未設定です。")
    "PAYMENT_ACCOUNT_REQUIRED","RESERVE_ACCOUNT_REQUIRED"->word("付款账户未定，扣后余额未知，请指定实际付款账户。","引落口座が未定で引落後残高は不明です。実際の口座を指定してください。")
    "UNKNOWN_CONVERSION"->word("缺少币种折算，账户变动额未知，请核对实际到账或扣款金额。","換算額が未確定で口座の増減額は不明です。実際の入出金額を確認してください。")
    "PENDING_CLEARING_AMOUNT"->word("已有实扣，充当本期的金额待核对。","実出金を記録済みです。当期への充当額を確認してください。")
    "PENDING_CLEARING"->word("这笔付款尚未计入清偿，备款金额已扣除分配到本期的付款。","この支払は返済に未反映です。この回に割り当てた支払額は準備額から差し引いています。")
    else->word("金额未知，请补充实际安排。","金額が不明です。実際の予定を補足してください。")
}

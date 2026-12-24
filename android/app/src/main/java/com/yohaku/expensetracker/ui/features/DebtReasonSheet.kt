package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun DebtReasonSheet(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,vm:AppViewModel,reason:String,onClose:()->Unit,
    onRecord:(EventEntity)->Unit,onRule:(String,String)->Unit,onPlan:(String?)->Unit,onBill:(String)->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val items=remember(s,a,f,today,reason){
        val stale=f.plans.filter{it.accountId==a.id&&vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
        s.debtAttentionItems(a,f,s.financialAccountSummary(f,a.id,today.toString(),stale),today.toString()).filter{it.reason==reason}
    }
    var preview by remember(a.id,reason){mutableStateOf<SinglePaymentReview?>(null)}
    var startReview by remember(a.id,reason){mutableStateOf<FinancialRuleStartReview?>(null)}
    var excluded by rememberSaveable(a.id,reason){mutableStateOf(emptyList<String>())}
    var waiting by rememberSaveable(a.id,reason){mutableStateOf(false)}
    val knownClose=nextStatementClose(f,a.id,items.mapNotNull{it.mode}.toSet(),today)
    var closing by rememberSaveable(a.id,reason,knownClose){mutableStateOf(knownClose?.toString().orEmpty())}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val reviews=balanceReviewProjections()
    val sheetScroll=rememberScrollState()
    LaunchedEffect(preview,startReview){sheetScroll.scrollTo(0)}
    YSheet(attentionLabel(reason),onClose,sheetScroll) {
        if(reason=="CARD_PAYMENT_CHOICE_REQUIRED")UndoLocalReview(vm,s.book.id,"single:${a.id}")
        val review=preview
        val start=startReview
        if(start!=null)RuleStartReview(a,start,vm,onSaved=onClose,onBack={startReview=null})
        else if(review!=null) {
            ThemeAuditPanel(word("确认以下消费均为一次付","以下の利用分を一括払いとして確認"),Modifier.testTag("debt-single-list")) {
                YText(a.name+" · "+word("已选 ${review.changes.size} 笔","選択 ${review.changes.size} 件"),13)
                for(change in review.changes) {
                    val e=change.original
                    FinancialCompactRow(e.merchant.ifBlank{e.note.ifBlank{e.date}},s.accountMoney(e).display(),e.date,"debt-single-item-${e.id}"){onRecord(e)}
                    for(b in change.forecast?.bills.orEmpty())YText(b.date+" · "+financialAmount(Currency.valueOf(a.currency),b.totalMinor),12)
                    change.issue?.let{YText(attentionLabel(it),11)}
                    YLink(word("剔除此项","この項目を除外"),{
                        val keep=review.changes.map{it.original.id}.filterNot{it==e.id}
                        excluded=excluded+e.id;preview=null
                        if(keep.isNotEmpty())vm.execute{preview=vm.repository.previewSinglePayments(s.book.id,a.id,keep)}
                    })
                }
            }
            review.impacts.forEach{ReviewImpactPanel(it)}
            YLink(word("调整所选消费","対象の利用分を選び直す"),{preview=null},Modifier.testTag("debt-single-edit"))
            YButton(word("确认设为一次付","一括払いに設定"),{vm.execute(onSuccess=onClose){
                if(!vm.repository.commitSinglePayments(review)){
                    preview=null
                    preview=vm.repository.previewSinglePayments(s.book.id,a.id,review.changes.map{it.original.id})
                    error("资料已变化，请重新预览 / 情報が変わりました。再確認してください")}
            }},Modifier.testTag("debt-single-confirm"),enabled=!busy,primary=true)
        }else {
            if(items.isEmpty())YEmpty(word("当前没有此项待办","現在、この確認項目はありません"))
            for(item in items)ThemeAuditPanel(item.event?.let{it.merchant.ifBlank{it.note.ifBlank{it.date}}}
                ?:item.planId?.let{id->f.plans.first{it.id==id}.name}?:a.name,Modifier.testTag("debt-item-${item.event?.id?:item.bill?.id?:item.planId?:reason}")) {
                val currency=Currency.valueOf(a.currency)
                YText(listOfNotNull(item.event?.date?:item.bill?.date,(item.principal?:item.bill?.totalMinor)?.let{financialAmount(currency,it)}).joinToString(" · "),13)
                if(reason=="CARD_PAYMENT_CHOICE_REQUIRED"&&item.event!=null)YToggle(word("纳入一次付预览","一括払いの確認対象"),item.event.id !in excluded,
                    {include->excluded=if(include)excluded-item.event.id else excluded+item.event.id})
                item.event?.let{e->
                    if(e.cardPaymentChoice!=null)YText(recordedPaymentLabel(s,e),12)
                    e.cardPaymentChoice?.let{f.rules.cardRuleStart(a.id,e.date,CardPaymentChoice.valueOf(it))}?.let{from->
                        YText(word("消费日 ${e.date} 早于规则生效日 $from","利用日 ${e.date} は条件の適用日 $from より前です"),12,Modifier.testTag("debt-rule-gap-${e.id}"),color=LocalYohaku.current.warm)
                    }
                }
                if(reason=="CARD_SINGLE_RULE_INCOMPLETE" && item.event!=null) {
                    val event=item.event
                    val ids=s.storedPostingsByEvent[event.id].orEmpty().map{it.id}
                    for(p in reviews.filter{it.batch.accountId==a.id}) {
                        val rowId=p.result.exact.firstOrNull{it.postingId in ids}?.rowId
                            ?: p.decisions.firstOrNull{it.active && it.saved.postingId in ids}?.saved?.rowId ?: continue
                        val row=p.file.rows.first{it.row_id==rowId}
                        val facts=p.file.singlePurchaseBill(row,a,event.date)
                        for((zh,ja) in facts.missing)YText(word(zh,ja),12)
                        YLink(word("查看原件明细","元の明細を見る"),{onClose();vm.openStatementBatch(p.batch.id,source=CommandStatementSource(p.batch.id,rowId,null,true))})
                    }
                }
                YActionRow {
                    item.event?.let{e->YLink(word("核对原记录","元の記録を確認"),{onRecord(e)},Modifier.testTag("finance-unplanned-${e.id}"))}
                    when {
                        item.bill!=null->YButton(word("核对该期付款账户","この回の引落口座を確認"),{onBill(item.bill.id)})
                        item.planId!=null->YButton(word("打开对应计划","対象の予定を開く"),{onPlan(item.planId)})
                        reason=="UNASSIGNED_OPENING"->YButton(word("填写已知期初账单","既知の期首請求を入力"),{onPlan(null)})
                        item.event!=null&&reason !in setOf("CARD_PAYMENT_CHOICE_REQUIRED","UNSCHEDULED_BORROWING","CARD_RULE_STARTS_LATER")->YButton(word("核对对应付款规则","該当する支払条件を確認"),{onRule(item.mode?:"REVOLVING",item.event.date)},Modifier.testTag("debt-rule-${item.event.id}"))
                    }
                }
            }
            if(reason=="CARD_PAYMENT_CHOICE_REQUIRED"&&items.isNotEmpty()&&a.active)YButton(word("预览所选消费设为一次付","選択した利用分を一括払いにする内容を確認"),{
                vm.execute{preview=vm.repository.previewSinglePayments(s.book.id,a.id,items.map{it.event!!.id}.filterNot{it in excluded})}
            },Modifier.testTag("debt-single-preview"),enabled=!busy&&items.any{it.event?.id !in excluded},primary=true)
            if(reason=="CARD_RULE_STARTS_LATER"&&a.active)items.filter{it.event!=null&&it.mode!=null}.groupBy{it.mode!!}.forEach{(mode,rows)->
                val date=rows.minOf{it.event!!.date}
                YButton((if(items.map{it.mode}.distinct().size>1)financeLabel(mode)+" · "else"")+word("把生效日提前到 $date","適用日を $date に早める"),{
                    vm.execute{startReview=vm.repository.previewRuleStart(s.book.id,a.id,com.yohaku.expensetracker.domain.finance.FinanceMode.valueOf(mode),date)}
                },Modifier.testTag("debt-rule-start-$mode"),enabled=!busy,primary=true)
            }
            if(items.isNotEmpty()&&reason !in setOf("BILL_PAYMENT_ACCOUNT","CARD_RULE_STARTS_LATER")) {
                if(!waiting)YLink(word("等平台出账，稍后再看","明細が出るまで保留"),{waiting=true},Modifier.testTag("debt-wait"))
                else {
                    if(knownClose==null)YDateFields(listOf(YDateField("closing",word("下个结账日","次の締め日"),closing.ifBlank{today.toString()})),owner,{owner=it},{_,v->closing=v})
                    else YText(word("下个结账日","次の締め日")+" · "+closing,13)
                    YButton(word("收起到结账日","締め日まで保留"),{vm.execute(onSuccess=onClose){vm.preferences.waitForStatement(StatementWait(s.book.id,a.id,reason,closing))}},
                        Modifier.testTag("debt-wait-confirm"),enabled=closing>today.toString()&&!busy)
                }
            }
        }
    }
}

/** What an earlier first day adds. A verified rule is kept and gains a version, so the header says which one happens. */
@Composable private fun RuleStartReview(a:AccountEntity,start:FinancialRuleStartReview,vm:AppViewModel,onSaved:()->Unit,onBack:()->Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    RecordFacts(listOf(word("规则生效日","条件の適用日") to (start.previousStart+" → "+start.start)))
    if(start.updated.isEmpty())YText(word("原规则已由账单核对过，将为提前的这段日期新增一版。","元の条件は明細で確認済みのため、早めた期間用に新しい版を追加します。"),12)
    RuleImpactRows(start.periods,start.issues,start.retainedFacts,Currency.valueOf(a.currency))
    YButton(word("确认提前","この日付に変更"),{vm.execute(onSuccess=onSaved){
        if(!vm.repository.commitRuleStart(start))error("资料已变化，请重新预览 / 情報が変わりました。再確認してください")
    }},Modifier.testTag("debt-rule-start-confirm"),primary=true,enabled=!busy)
    YLink(word("返回","戻る"),onBack,Modifier.testTag("debt-rule-start-back"))
}

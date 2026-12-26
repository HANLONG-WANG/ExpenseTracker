package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun DebtReasonSheet(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,vm:AppViewModel,reason:String,onClose:()->Unit,
    onRecord:(EventEntity)->Unit,onRule:(String,String)->Unit,onPlan:(String?)->Unit,onBill:(String)->Unit,onContracts:()->Unit,onAccount:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val items=remember(s,a,f,today,reason){
        val stale=f.plans.filter{it.accountId==a.id&&vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
        s.debtAttentionItems(a,f,s.financialAccountSummary(f,a.id,today.toString(),stale),today.toString()).filter{it.reason==reason}
    }
    if(reason=="RECORD_BEFORE_OPENING"){RecordsBeforeOpeningSheet(s,a,onClose,onRecord,onAccount);return}
    if(reason=="OPENING_PLANS_EXCEED"){OpeningPlansSheet(s,a,f,vm,onClose,{onPlan(it)},onAccount);return}
    var startReview by remember(a.id,reason){mutableStateOf<FinancialRuleStartReview?>(null)}
    val reviews=balanceReviewProjections()
    val sheetScroll=rememberScrollState()
    if(reason=="CARD_PAYMENT_CHOICE_REQUIRED"){SinglePaymentFlow(s,a,f,vm,items,onClose,onRecord);return}
    LaunchedEffect(startReview){sheetScroll.scrollTo(0)}
    YSheet(attentionLabel(reason),onClose,sheetScroll) {
        val t=LocalYohaku.current
        val start=startReview
        if(start!=null)RuleStartReview(a,start,vm,onSaved=onClose,onBack={startReview=null})
        else {
            if(items.isEmpty())YEmpty(word("已经处理完了","対応は完了しています"),inline=true)
            for(item in items)ThemeAuditPanel(null,Modifier.testTag("debt-item-${item.event?.id?:item.bill?.id?:item.planId?:item.contract?.id?:reason}")) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        YText(item.event?.let{it.merchant.ifBlank{it.note.ifBlank{word("无名称","名称なし")}}}?:item.planId?.let{id->f.plans.first{it.id==id}.name}?:item.contract?.name?:attentionLabel(reason),t.type.body+1)
                        (item.event?.date?:item.bill?.date?:item.contract?.date)?.let{YText(md(it),t.type.label,color=t.muted)}
                    }
                    (item.principal?:item.bill?.totalMinor)?.let{YText(financialAmount(Currency.valueOf(a.currency),it),t.type.body+2,number=true)}
                }
                item.event?.let{e->
                    if(e.cardPaymentChoice!=null)YText(recordedPaymentLabel(s,e),12)
                    e.cardPaymentChoice?.let{f.rules.cardRuleStart(a.id,e.date,CardPaymentChoice.valueOf(it))}?.let{from->
                        YText(word("账单日设置从 ${md(from)} 起生效","締日の設定は ${md(from)} から有効です"),12,Modifier.testTag("debt-rule-gap-${e.id}"),color=LocalYohaku.current.warm)
                    }
                }
                if(reason=="CARD_SINGLE_RULE_INCOMPLETE" && item.event!=null) {
                    val event=item.event
                    val ids=s.storedPostingsByEvent[event.id].orEmpty().map{it.id}
                    for(p in reviews.filter{it.batch.accountId==a.id}) {
                        val rowId=p.result.exact.firstOrNull{it.postingId in ids}?.rowId
                            ?: p.decisions.firstOrNull{it.active && it.saved.postingId in ids}?.saved?.rowId ?: continue
                        val row=p.file.rows.first{it.row_id==rowId}
                        val facts=p.counted.singlePurchaseBill(row,a,event.date)
                        for((zh,ja) in facts.missing)YText(word(zh,ja),12)
                        YLink(word("查看官方明细","公式明細を見る"),{onClose();vm.openStatementBatch(p.batch.id,source=CommandStatementSource(p.batch.id,rowId,null,true))})
                    }
                }
                YActionRow {
                    item.event?.let{e->YLink(word("打开原记录","元の記録を開く"),{onRecord(e)},Modifier.testTag("finance-unplanned-${e.id}"))}
                    when {
                        item.bill!=null->YButton(word("设置付款账户","引落口座を設定"),{onBill(item.bill.id)})
                        item.contract!=null->YButton(word("打开合同","契約を開く"),onContracts,Modifier.testTag("debt-contract-${item.contract.id}"))
                        item.planId!=null->YButton(word("打开计划","プランを開く"),{onPlan(item.planId)})
                        reason=="UNASSIGNED_OPENING"->YButton(word("填写期初账单","期首の請求を入力"),{onPlan(null)})
                        item.event!=null&&reason !in setOf("UNSCHEDULED_BORROWING","CARD_RULE_STARTS_LATER")->YButton(word("补全计算规则","計算条件を補完"),{onRule(item.mode?:"REVOLVING",item.event.date)},Modifier.testTag("debt-rule-${item.event.id}"))
                    }
                }
            }
            if(reason=="CARD_RULE_STARTS_LATER"&&a.active)items.filter{it.event!=null&&it.mode!=null}.groupBy{it.mode!!}.forEach{(mode,rows)->
                val date=rows.minOf{it.event!!.date}
                YButton((if(items.map{it.mode}.distinct().size>1)financeLabel(mode)+" · "else"")+word("把生效日提前到 $date","適用日を $date に早める"),{
                    vm.execute{startReview=vm.repository.previewRuleStart(s.book.id,a.id,com.yohaku.expensetracker.domain.finance.FinanceMode.valueOf(mode),date)}
                },Modifier.testTag("debt-rule-start-$mode"),enabled=!busy,primary=true)
            }
            if(items.isNotEmpty()&&reason !in setOf("BILL_PAYMENT_ACCOUNT","CARD_RULE_STARTS_LATER","SETTLED_WITH_REMAINDER"))WaitForStatement(s,a,f,vm,reason,items,onClose)
        }
    }
}

/** Either the record is already inside the opening amount, or the account opened earlier than it says: both fixes start here. */
@Composable internal fun RecordsBeforeOpeningSheet(s:BookSnapshot,a:AccountEntity,onClose:()->Unit,onRecord:(EventEntity)->Unit,onAccount:()->Unit) {
    val items=remember(s,a){s.recordsBeforeOpening(a)}
    val c=Currency.valueOf(a.currency)
    val debt=com.yohaku.expensetracker.domain.model.AccountType.valueOf(a.type).debt
    YSheet(word("早于期初日的记录","期首日より前の記録"),onClose) {
        if(items.isEmpty()){YEmpty(word("已经处理完了","対応は完了しています"),inline=true);return@YSheet}
        RecordFacts(listOf(word("账户","口座") to a.name,word("期初日","期首日") to a.openingDate,(if(debt)word("期初欠款","期首残債")else word("期初余额","期首残高")) to Money(c,a.openingMinor).display()),
            info=mapOf(word("期初日","期首日") to word("期初里算过的，打开记录选“期初余额已包含这笔”；没算过的，把期初日改早。","期首に含まれる記録は、開いて「期首残高に含まれる」を選びます。含まれていなければ期首日を早めます。")))
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="objects")8.dp else 0.dp)) {
            items.forEach{(e,delta)->FinancialCompactRow(e.merchant.ifBlank{e.note.ifBlank{entryKindName(com.yohaku.expensetracker.domain.model.EntryKind.valueOf(e.kind))}},signedMoney(c,delta),md(e.date),"early-record-${e.id}"){onRecord(e)}}
        }
        YButton(word("修改期初日","期首日を変更"),onAccount,Modifier.testTag("early-edit-account"))
    }
}

/** The account's opening debt beside what its plans took from it; either side can be the wrong one. */
@Composable private fun OpeningPlansSheet(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,vm:AppViewModel,onClose:()->Unit,onPlan:(String)->Unit,onAccount:()->Unit) {
    val c=Currency.valueOf(a.currency)
    val plans=f.openingAllocations(a.id)
    val total=plans.map{it.second}.knownTotal()
    // One opening plan with one bill can be corrected here, account and plan together.
    val check=plans.singleOrNull()?.first?.takeIf{it.origin=="OPENING"}?.let{plan->f.bills.singleOrNull{it.active&&it.planId==plan.id}}?.let{openingCheck(a,null,f,it.date)}?.takeIf{it.bill!=null&&it.plan!=null}
    var correcting by rememberSaveable(a.id){mutableStateOf(false)}
    if(correcting&&check!=null){OpeningCorrectionSheet(s,f,check,vm){correcting=false};return}
    YSheet(attentionLabel("OPENING_PLANS_EXCEED"),onClose) {
        if(total==null||total<=a.openingMinor){YEmpty(word("已经处理完了","対応は完了しています"),inline=true);return@YSheet}
        RecordFacts(listOf(word("账户期初欠款","口座の期首残債") to Money(c,a.openingMinor).display(),word("期初计划合计","期首プランの合計") to Money(c,total).display(),word("多出","超過") to Money(c,total-a.openingMinor).display()))
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="objects")8.dp else 0.dp)) {
            plans.forEach{(plan,minor)->FinancialCompactRow(plan.name,financialAmount(c,minor),financeLabel(plan.mode),"opening-plan-${plan.id}"){onPlan(plan.id)}}
        }
        YActionRow {
            if(check!=null)YButton(word("修改期初本金","期首元金を修正"),{correcting=true},Modifier.testTag("opening-plans-correct"),primary=true)
            YButton(word("修改账户期初","口座の期首を変更"),onAccount,Modifier.testTag("opening-plans-account"))
        }
    }
}

/** Puts the reminder off until the bill is out: one tap when the closing day is known, otherwise the day first. */
@Composable private fun WaitForStatement(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,vm:AppViewModel,reason:String,items:List<DebtAttentionItem>,onClose:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val known=nextStatementClose(f,a.id,items.mapNotNull{it.mode}.toSet(),today)
    fun wait(until:String)=vm.execute(onSuccess=onClose){vm.preferences.waitForStatement(StatementWait(s.book.id,a.id,reason,until))}
    if(known!=null){
        YLink(word("出账后再提醒（${md(known.toString())}）","締め後に再通知（${md(known.toString())}）"),{if(!busy)wait(known.toString())},Modifier.testTag("debt-wait"))
        return
    }
    var open by rememberSaveable(a.id,reason){mutableStateOf(false)}
    var closing by rememberSaveable(a.id,reason){mutableStateOf(today.plusDays(1).toString())}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    if(!open){YLink(word("出账后再提醒","締め後に再通知"),{open=true},Modifier.testTag("debt-wait"));return}
    YDateFields(listOf(YDateField("closing",word("下个结账日","次の締め日"),closing,upcoming=true)),owner,{owner=it},{_,v->closing=v})
    YButton(word("到那天再提醒","この日に再通知"),{wait(closing)},Modifier.testTag("debt-wait-confirm"),enabled=closing>today.toString()&&!busy)
}

/** Tick the purchases that were paid in one go; the preview only shows the result. */
@Composable private fun SinglePaymentFlow(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,vm:AppViewModel,items:List<DebtAttentionItem>,onClose:()->Unit,onRecord:(EventEntity)->Unit) {
    val t=LocalYohaku.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    var preview by remember(a.id){mutableStateOf<SinglePaymentReview?>(null)}
    var excluded by rememberSaveable(a.id){mutableStateOf(emptyList<String>())}
    val events=items.mapNotNull{it.event}
    val chosen=events.filter{it.id !in excluded}
    val currency=Currency.valueOf(a.currency)
    val review=preview
    fun name(e:EventEntity)=e.merchant.ifBlank{e.note.ifBlank{e.date}}
    val sum=chosen.map{s.accountMoney(it).minor}.fold(0L,Math::addExact)
    val chooseScroll=rememberScrollState();val reviewScroll=rememberScrollState()
    LaunchedEffect(review){if(review!=null)reviewScroll.scrollTo(0)}
    FinancialFlow(attentionLabel("CARD_PAYMENT_CHOICE_REQUIRED"),if(review==null)0 else 1,onClose,{preview=null},scrollState=if(review==null)chooseScroll else reviewScroll,
        showActions=review!=null||events.isNotEmpty()&&a.active,actions={
            if(review==null)YButton(word("设为一次付（${chosen.size} 笔 · ${Money(currency,sum).display()}）","一括払いに設定（${chosen.size} 件・${Money(currency,sum).display()}）"),{
                vm.execute{preview=vm.repository.previewSinglePayments(s.book.id,a.id,chosen.map{it.id})}
            },Modifier.fillMaxWidth().testTag("debt-single-preview"),enabled=!busy&&chosen.isNotEmpty(),primary=true)
            else YButton(word("确认设为一次付","一括払いに設定"),{vm.execute(onSuccess=onClose){
                if(!vm.repository.commitSinglePayments(review)){
                    preview=null
                    preview=vm.repository.previewSinglePayments(s.book.id,a.id,review.changes.map{it.original.id})
                    error("资料已变化，请重新预览 / 情報が変わりました。再確認してください")}
            }},Modifier.fillMaxWidth().testTag("debt-single-confirm"),enabled=!busy,primary=true)
        }) {
        if(review!=null) {
            Column(Modifier.testTag("debt-single-list")) {
                for(change in review.changes) {
                    val e=change.original
                    Row(Modifier.fillMaxWidth().testTag("debt-single-item-${e.id}").semantics(mergeDescendants=true){}.padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            YText(name(e),t.type.body)
                            val bills=change.forecast?.bills.orEmpty()
                            YText(if(bills.isEmpty())md(e.date)else md(e.date)+" → "+bills.joinToString("、"){md(it.date)}+word(" 扣款"," 引落"),t.type.label,color=t.muted)
                            change.issue?.let{YText(attentionLabel(it),t.type.label,color=t.warm)}
                        }
                        YText(s.accountMoney(e).display(),t.type.body+2,number=true)
                    }
                }
            }
            review.impacts.forEach{ReviewImpactPanel(it)}
            YLink(word("返回修改","戻って修正"),{preview=null},Modifier.testTag("debt-single-edit"))
            return@FinancialFlow
        }
        UndoLocalReview(vm,s.book.id,"single:${a.id}")
        if(events.isEmpty()){YEmpty(word("已经处理完了","対応は完了しています"),inline=true);return@FinancialFlow}
        val all=chosen.size==events.size
        YLink(if(all)word("全不选","すべて解除")else word("全选","すべて選択"),{excluded=if(all)events.map{it.id}else emptyList()},Modifier.testTag("debt-single-all"))
        Column {
            events.forEach{e->Row(Modifier.fillMaxWidth().testTag("debt-item-${e.id}"),verticalAlignment=Alignment.CenterVertically) {
                EntryChoiceRow(name(e),md(e.date),s.accountMoney(e).display(),e.id !in excluded,{excluded=if(e.id in excluded)excluded-e.id else excluded+e.id},Modifier.weight(1f).testTag("debt-single-select-${e.id}"),multiple=true)
                YIconAction("next",word("打开 ${name(e)}","${name(e)} を開く"),{onRecord(e)},Modifier.testTag("finance-unplanned-${e.id}"))
            }}
        }
        WaitForStatement(s,a,f,vm,"CARD_PAYMENT_CHOICE_REQUIRED",items,onClose)
    }
}

/** What an earlier first day adds. A verified rule is kept and gains a version, so the header says which one happens. */
@Composable internal fun RuleStartReview(a:AccountEntity,start:FinancialRuleStartReview,vm:AppViewModel,onSaved:()->Unit,onBack:()->Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    RecordFacts(listOf(word("规则生效日","条件の適用日") to (start.previousStart+" → "+start.start)))
    if(start.updated.isEmpty())YText(word("原规则已由账单核对过，将为提前的这段日期新增一版。","元の条件は明細で確認済みのため、早めた期間用に新しい版を追加します。"),12)
    RuleImpactRows(start.periods,start.issues,start.retainedFacts,Currency.valueOf(a.currency))
    YButton(word("确认提前","この日付に変更"),{vm.execute(onSuccess=onSaved){
        if(!vm.repository.commitRuleStart(start))error("资料已变化，请重新预览 / 情報が変わりました。再確認してください")
    }},Modifier.testTag("debt-rule-start-confirm"),primary=true,enabled=!busy)
    YLink(word("返回","戻る"),onBack,Modifier.testTag("debt-rule-start-back"))
}

package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.AccountEntity
import com.yohaku.expensetracker.data.db.FinancialBillEntity
import com.yohaku.expensetracker.data.files.FileProtocols
import com.yohaku.expensetracker.data.files.StatementFile
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.reconcile.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** What the confirm button of one change says; the same words name it in a longer list. */
@Composable internal fun statementActionLabel(action:StatementAction,file:StatementFile):String {
    val amount=file.rows.find{it.row_id==action.rowId}?.settlement?.let{receiptCurrencyText(it.amount,it.currency)}.orEmpty()
    return when(action) {
        is StatementAction.Form->word("保存记录","記録を保存")
        is StatementAction.Add->word("补记 $amount","$amount を追加記録")
        is StatementAction.Associate->word("关联","関連付け")
        is StatementAction.Unlink->word("解除关联","関連を解除")
        is StatementAction.Amount->word("改成 $amount","$amount に変更")
        is StatementAction.Bill->word("建立账单","請求を登録")
        is StatementAction.Method->word("改为 ${reviewMethodLabel(action.choice,action.periods)}","${reviewMethodLabel(action.choice,action.periods)}に訂正")
        is StatementAction.Move->word("移到 ${billMonthName(action.month)}","${billMonthName(action.month)}に移す")
        is StatementAction.Opening->if(action.included)word("标为已含在期初","期首に含める")else word("取消期初标记","期首の記録を取り消す")
        is StatementAction.Ignore->if(action.ignored)word("忽略这行","この行を除外")else word("恢复这行","この行を戻す")
        is StatementAction.Component->when {
            action.billId==null->word("解除账单关联","請求との関連を解除")
            file.componentEvidence()[action.index].kind=="purchase"->word("标为已含在期初","期首に含める")
            else->word("关联到这期账单","この請求に関連付け")
        }
    }
}

/** The one confirmation every change on a statement goes through: what changes, what it does, then the button that does it. */
@Composable internal fun StatementChangeSheet(review:StatementActionReview,file:StatementFile,account:AccountEntity,opening:OpeningCheck?,stale:Boolean,busy:Boolean,replaced:Int,
    onClose:()->Unit,onExclude:(StatementAction)->Unit,onConfirm:()->Unit,onMore:(()->Unit)?) {
    val t=LocalYohaku.current
    val book=review.basis.state.ledger
    val currency=Currency.valueOf(account.currency)
    val postings=remember(review){book.reconciliationPostings().associateBy{it.postingId}}
    // Two writes on one row are one decision ("link and correct the amount"), so there is nothing to leave out.
    val single=review.actions.size==1 || review.actions.map{it.rowId}.let{it.first()!=null && it.distinct().size==1}
    YSheet(word("核对变更","変更内容を確認"),onClose) {
        if(stale)ReviewWarning(word("资料已变化，请重新核对下列金额","資料が変わりました。次の金額を再確認してください"))
        if(replaced>0)ReviewWarning(word("确认后将移除所选明细中重叠的 $replaced 笔待补记","確定すると該当する $replaced 件の追加記録の選択を解除します"))
        if(single)review.actions.forEach{a->
            val row=file.rows.find{it.row_id==a.rowId}
            val linked=when(a) {
                is StatementAction.Associate->postings[a.posting]?.let{postingFacts(file,it,book,separator="\n")}
                is StatementAction.Unlink->postingFacts(file,FileProtocols.json.decodeFromString<ReviewedPostingFact>(
                    review.basis.decisions.single{it.batchId==review.batchId&&it.rowId==a.rowId}.postingJson),book,separator="\n")
                else->null
            }
            if(row!=null&&linked!=null){
                ReviewComparison(rowFacts(file,row,separator="\n"),linked)
                if(a is StatementAction.Unlink)YText(word("明细和账本记录都保留","明細と帳簿の記録は残ります"),13)
            }else ChangeRow(a,review,file,postings,account,null)
        }else YList{review.actions.forEach{a->ChangeRow(a,review,file,postings,account){onExclude(a)}}}
        OpeningTotal(review.actions,file,account,opening)
        BillChanges(review,currency)
        DeclarationImpact(review.affectedDeclarations,book)
        ReviewImpactPanel(review.impact)
        SheetDock {
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                val label=if(!single)word("确认 ${review.actions.size} 项","${review.actions.size} 件を確定")
                    else if(review.actions.size>1)word("关联并","関連付けて ")+statementActionLabel(review.actions.first(),file)
                    else statementActionLabel(review.actions.single(),file)
                YButton(label,onConfirm,Modifier.fillMaxWidth().testTag("review-confirm"),primary=true,enabled=!busy)
                onMore?.let{YLink(word("继续选择其他明细","ほかの明細も選ぶ"),it,Modifier.testTag("review-choose-more"))}
            }
        }
    }
}

/** One change as a line; [onExclude] leaves it out of a longer list. */
@Composable private fun ChangeRow(a:StatementAction,review:StatementActionReview,file:StatementFile,postings:Map<String,ReconcilePosting>,account:AccountEntity,onExclude:(()->Unit)?) {
    val t=LocalYohaku.current
    val book=review.basis.state.ledger
    val row=file.rows.find{it.row_id==a.rowId}
    val post=when(a){is StatementAction.Associate->a.posting;is StatementAction.Move->a.posting;is StatementAction.Amount->a.posting;is StatementAction.Method->a.posting;is StatementAction.Bill->a.posting;else->null}?.let(postings::get)
    val title=row?.summary?:post?.displayMerchant(book)?:(a as? StatementAction.Component)?.let{componentFacts(file,it.index)}?:account.name
    val detail=when(a) {
        is StatementAction.Associate->listOfNotNull(row?.date?.let(::md),post?.let{"⇄ "+postingFacts(file,it,book)})
        is StatementAction.Add->listOfNotNull(md(a.seed.occurredDate),(a.merchant?:row?.summary)?.takeIf{it!=row?.summary}?.let{word("商户 ","お店 ")+it},
            book.path(a.category),if(account.type=="CREDIT")cardPaymentLabel(a.method)else null,
            if(a.method=="DEFERRED")word("付款月 ","支払月 ")+trendLabel(a.paymentMonth)else null,
            if(a.fee.isNotBlank())word("手续费 ","手数料 ")+receiptCurrencyText(a.fee,account.currency)else null,
            if(a.baseAmount.isNotBlank())word("折合 ","換算額 ")+receiptCurrencyText(a.baseAmount,book.book.currency)else null,
            word("入账 ","計上 ")+md(a.seed.postedDate),
            a.occurrence?.let{id->book.occurrences.find{it.id==id}}?.let{word("支付固定支出「${it.name}」","固定費「${it.name}」の支払い")+" · "+md(it.scheduledDate)})
        is StatementAction.Move->listOfNotNull(post?.let{md(file.postingDate(it))},post?.billingMonth?.let{billMonthName(it)+" → "+billMonthName(a.month)})
        is StatementAction.Amount->listOfNotNull(post?.let{receiptCurrencyText(it.amount.toPlainString(),it.currency)+" → "+receiptCurrencyText(requireNotNull(row).settlement.amount,it.currency)})
        else->listOfNotNull(row?.date?.let(::md),statementActionLabel(a,file))
    }.joinToString(" · ")
    Column(Modifier.fillMaxWidth().testTag("review-change-${a.rowId ?: post?.postingId}"),verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FlowRow(Modifier.weight(1f),horizontalArrangement=Arrangement.SpaceBetween) {
                YText(title,t.type.body+1,Modifier.padding(end=8.dp),bold=true)
                row?.let{YText(receiptCurrencyText(it.settlement.amount,it.settlement.currency),t.type.body+1,number=true)}
            }
            onExclude?.let{YIconButton("close",word("剔除 $title","$title を除外"),it,Modifier.testTag("review-exclude-${a.rowId}"),tint=t.muted)}
        }
        YText(detail,12,color=t.muted)
        if(a is StatementAction.Add&&a.occurrence!=null&&review.basis.paymentDraft.isOccurrencePaymentDraft(a.occurrence))
            ReviewWarning(word("确认后会清除这期付款草稿及其暂存附件","確定すると、この回の支払いの下書きと一時保存した添付ファイルを削除します"),Modifier.testTag("review-clear-payment-draft"))
        if(a is StatementAction.Component)ComponentChange(a,review,file,Currency.valueOf(account.currency))
    }
}

/** The bill a component is tied to or released from, and the amount filled in where the original gives none. */
@Composable private fun ComponentChange(a:StatementAction.Component,review:StatementActionReview,file:StatementFile,currency:Currency) {
    val before=review.basis.batches.single{it.id==review.batchId}.componentLinks()[a.index.toString()]
    val bills=review.basis.state.finance.bills.associateBy{it.id}
    val none=word("无","なし")
    @Composable fun bill(id:String?)=id?.let{bills[it]?.let{b->componentBill(b,currency)}?:word("账单已删除","削除済みの請求")}?:none
    val old=before?.suppliedAmount?.let{receiptCurrencyText(it.amount,it.currency)}
    val new=a.suppliedAmount?.takeIf{it.isNotBlank()}?.let{receiptCurrencyText(it,currency.name)}
    @Composable fun change(was:String?,now:String?)=if(was==null||was==now)now?:none else was+" → "+(now?:none)
    RecordFacts(listOfNotNull(
        word("对应账单","対応する請求") to change(before?.let{bill(it.billId)},a.billId?.let{bill(it)}),
        if(file.componentEvidence()[a.index].amount==null&&(old!=null||new!=null))word("手填金额","手入力の金額") to change(old,new)else null),audit=true)
}

@Composable private fun OpeningTotal(actions:List<StatementAction>,file:StatementFile,account:AccountEntity,opening:OpeningCheck?) {
    if(opening==null)return
    val rows=actions.filter{it is StatementAction.Opening&&it.included||it is StatementAction.Component&&it.billId!=null&&file.componentEvidence()[it.index].kind=="purchase"}.mapNotNull{it.rowId}.toSet()
    if(rows.isEmpty())return
    val currency=Currency.valueOf(account.currency)
    val marked=opening.marked+opening.listed.filterKeys{it in rows}
    val total=word("标记后合计","記録後の合計")
    RecordFacts(listOfNotNull(total to word("${marked.size} 笔 · ","${marked.size} 件・")+Money(currency,marked.values.sum()).display(),
        opening.plan?.let{it.name to financialAmount(currency,it.principalMinor)}),audit=true,info=mapOf(total to word("明细可能没有列全，两个金额不要求相等。","明細にすべて載っていない場合があり、金額の一致は必須ではありません。")))
}

/** Bills this changes, one line each. Bills it touches without changing stay folded with the reason they are kept. */
@Composable private fun BillChanges(review:StatementActionReview,currency:Currency) {
    val finance=review.basis.state.finance
    var open by remember(review){mutableStateOf(false)}
    val ordered=review.periods.sortedWith(compareBy({(before,after)->(before?:after)?.number},{(before,_)->if(before==null)1 else 0}))
    val (kept,changed)=ordered.partition{(before,after)->before!=null&&before==after}
    @Composable fun label(b:FinancialBillEntity)=word("第 ${b.number} 期 · ${md(b.date)} 扣款 · ","第 ${b.number} 回・${md(b.date)} 引落・")+Money(currency,b.totalMinor).display()
    if(changed.isNotEmpty())ThemeAuditPanel(word("账单变化","請求の変化"),Modifier.testTag("review-bill-changes")) {
        changed.forEach{(before,after)->when {
            before==null->YText(word("新增 ","追加 ")+label(requireNotNull(after)),13)
            after==null->YText(word("撤下 ","取り下げ ")+label(before),13)
            else->YText(label(before)+"\n→ "+label(after),13)
        }}
    }
    if(kept.isNotEmpty())YDisclosure(word("另有 ${kept.size} 期不变","ほかの ${kept.size} 回は変更なし"),open,{open=!open},toggleTag="review-bills-kept") {
        kept.forEach{(bill,_)->
            requireNotNull(bill)
            val plan=finance.plans.first{it.id==bill.planId}
            val reasons=listOfNotNull(
                if(finance.repaymentAllocations.any{it.billId==bill.id})word("已有付款","支払いあり")else null,
                if(bill.confirmed)word("平台已确认","請求確定済み")else null,
                if(finance.billAdjustments.any{it.billId==bill.id}||finance.arrangements.any{it.originalPlanId==plan.id||it.targetPlanId==plan.id})
                    word("办理过改期或分期","変更手続きあり")else null,
                if(plan.reconciliationJson!=null)word("已核对账单","請求照合済み")else null,
                if(bill.date<review.basis.today.toString())word("已过扣款日","引落日を経過")else null)
            YText(label(bill)+reasons.takeIf{it.isNotEmpty()}?.joinToString("、","\n").orEmpty(),12)
        }
    }
}

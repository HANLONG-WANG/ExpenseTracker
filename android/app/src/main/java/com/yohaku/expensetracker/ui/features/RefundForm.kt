package com.yohaku.expensetracker.ui.features

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun RefundForm(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit,onSave:()->Unit,
    busy:Boolean,onCancel:()->Unit,mediaContent:@Composable ()->Unit={},photoOption:EntryPhotoOption?=null,onTrash:()->Unit={}) {
    val original=s.visibleEvents.find{it.id==d.originalEventId}
    if(original==null) {
        YText(word("原消费已被删除，请先恢复。","元の支出が削除されています。先に復元してください。"),modifier=Modifier.testTag("refund-original-missing"))
        YButton(word("打开回收站","ごみ箱を開く"),onTrash,Modifier.testTag("refund-open-trash"),primary=true)
        return
    }
    val originalAccount=d.id?.let{s.eventById[it]?.accountId}
    val accounts=s.accounts.filter{it.active||it.id==originalAccount||it.id==d.statementOrigin?.accountId}
    val account=accounts.find{it.id==d.accountId}
    val refundCurrency=Currency.valueOf(original.currency)
    val fromStatement=d.statementOrigin!=null
    // Once opened, the two fields stay independent even while editing through an equal value.
    var separate by rememberSaveable(d.mediaSession,account?.currency) {
        val equal=d.amount.toBigDecimalOrNull()?.stripTrailingZeros()==d.accountAmount.toBigDecimalOrNull()?.stripTrailingZeros()
        mutableStateOf(account?.currency!=original.currency||!equal)
    }
    var issue by remember(d.amount,d.accountId,d.accountAmount,d.baseAmount){mutableStateOf<String?>(null)}
    var attempt by remember{mutableIntStateOf(0)}
    @Composable fun missing(field:String,text:String){if(issue==field)MissingNote(text,"refund-issue",attempt)}
    val amountFocus=remember{FocusRequester()};val accountAmountFocus=remember{FocusRequester()};val baseFocus=remember{FocusRequester()}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        RefundSource(s,original)
        YField(word("退款金额","返金額")+" · "+original.currency,d.amount,{value->onChange(d.copy(amount=value,accountAmount=if(separate||fromStatement)d.accountAmount else value))},Modifier.focusRequester(amountFocus).testTag("refund-amount"),numeric=true)
        val forecasts=s.refundRules.filter{it.originalEventId==original.id&&it.status=="EXPECTED"}
        if(forecasts.isNotEmpty()&&d.id==null){
            YSelect(word("对应预计退款","返金予定と照合"),d.refundChoice?.expected,
                listOf(null to word("不关联","関連付けなし"))+forecasts.map{it.id as String? to (it.date+" · "+Money(refundCurrency,it.amountMinor).display())},
                {key->val selected=forecasts.find{it.id==key}
                    onChange(d.copy(refundChoice=(selected?.choice()?:RefundChoice("AUTO")).copy(expected=key)))
                })
        }
        BenefitEditor(s,s.source(original),d.refundChoice?:RefundChoice("AUTO")){onChange(d.copy(refundChoice=it))}
        missing("amount",word("请填写退款金额","返金額を入力してください"))
        if(fromStatement) {
            RecordFacts(listOf(word("到账账户","入金口座") to account?.name.orEmpty(),
                word("实际到账","実際の入金額") to account?.let{Money.parse(d.accountAmount,Currency.valueOf(it.currency)).display()}.orEmpty(),
                word("到账日","入金日") to d.settlementDate))
        }else {
            YSelect(word("到账账户","入金口座"),account?.id,accounts.map{it.id as String? to it.name},{id->
                val next=s.accounts.first{it.id==id}
                onChange(d.copy(accountId=id,accountAmount=if(next.currency==account?.currency)d.accountAmount else if(next.currency==original.currency)d.amount else "",baseAmount=if(next.currency==account?.currency)d.baseAmount else ""))
            },columns=2)
            missing("account",word("请选择到账账户","入金口座を選択してください"))
            if(separate)YField((if(d.settlementConfirmed)word("实际到账","実際の入金額")else word("预计到账","入金見込額"))+" · "+(account?.currency?:"—"),d.accountAmount,{onChange(d.copy(accountAmount=it))},Modifier.focusRequester(accountAmountFocus).testTag("refund-account-amount"),numeric=true)
            else YLink(word("单独填写到账金额","入金額を別に入力"),{separate=true},Modifier.testTag("refund-edit-arrival"))
            missing("accountAmount",word("请填写到账金额","入金額を入力してください"))
        }
        val base=Currency.valueOf(s.book.currency)
        val exact=when(s.book.currency) {
            account?.currency->d.accountAmount
            original.currency->runCatching{original.refundBase(Money.parse(d.amount,refundCurrency)).decimal.toPlainString()}.getOrDefault("")
            else->null
        }
        val month=original.date.take(7)
        if(exact==null)YField(word("冲减 $month 支出","$month の支出から控除")+" · "+s.book.currency,d.baseAmount,{onChange(d.copy(baseAmount=it))},Modifier.focusRequester(baseFocus).testTag("refund-base-amount"),numeric=true)
        else {
            val label=word("冲减 $month 支出","$month の支出から控除")
            Box(Modifier.testTag("refund-base-fact")){RecordFacts(listOf(label to (runCatching{Money.parse(exact,base).display()}.getOrNull()?:"—")),
                info=mapOf(label to word("退款冲减原消费月的支出，沿用原分类与活动，不增加到账月的预算。","返金は元の購入月の支出から控除し、カテゴリとシーンを引き継ぎます。入金月の予算は増えません。")))}
        }
        missing("baseAmount",word("请填写冲减金额","控除額を入力してください"))
        if(!fromStatement) {
            YToggle(word("已到账","入金済み"),d.settlementConfirmed,{onChange(d.copy(settlementConfirmed=it))},Modifier.testTag("refund-confirmed"),info=word("还没到账的退款不会提前冲减支出。","未入金の返金は支出から控除しません。"))
            var owner by remember{mutableStateOf<YDateSelection?>(null)}
            YDateFields(listOf(YDateField("date",word("退款日期","返金日"),d.date),
                YDateField("settlementDate",if(d.settlementConfirmed)word("到账日","入金日")else word("预计到账日","入金予定日"),d.settlementDate,upcoming=!d.settlementConfirmed)),owner,{owner=it},{key,date->
                onChange(if(key=="date")d.copy(date=date)else d.copy(settlementDate=date,rateDate=date))
            })
        }else RecordFacts(listOf(word("退款日期","返金日") to d.date))
        mediaContent()
        EntryNotes(d.id,d.note,{onChange(d.copy(note=it))},photo=photoOption)
        val resultHaptic=LocalResultHaptic.current
        EntrySaveArea(d.id!=null,busy,accounts.isNotEmpty(),{
            fun positive(text:String,unit:String)=runCatching{Money.parse(text,Currency.valueOf(unit)).minor>0}.getOrDefault(false)
            issue=when {
                !positive(d.amount,original.currency)->"amount"
                account==null->"account"
                !positive(d.accountAmount,account.currency)->"accountAmount"
                exact==null&&!positive(d.baseAmount,s.book.currency)->"baseAmount"
                else->null
            }
            if(issue==null)onSave()else {
                attempt++;when(issue){"amount"->amountFocus;"accountAmount"->accountAmountFocus;"baseAmount"->baseFocus;else->null}?.requestFocus()
                resultHaptic(Haptic.Error)
            }
        },onCancel,word("预览并保存","確認して保存"),runCatching{Money.parse(d.amount,refundCurrency)}.getOrNull()?.takeIf{it.minor>0}?.display(),aboveKeyboard=true)
    }
}

/** A preview is not a save. Closing one says so and leaves the choice open; any flow that previews before saving can use it. */
@Composable internal fun UnsavedPreviewSheet(onContinue:()->Unit,onBack:()->Unit) {
    YSheet(word("尚未保存","まだ保存していません"),onContinue) {
        YText(word("这笔还没有写入账本。","この記録はまだ帳簿に保存されていません。"),modifier=Modifier.testTag("unsaved-preview"))
        YButton(word("继续确认","確認を続ける"),onContinue,Modifier.testTag("unsaved-preview-continue"),primary=true)
        YButton(word("返回修改","戻って修正"),onBack,Modifier.testTag("unsaved-preview-back"))
    }
}

/** Becoming a transfer is one-way: names what the record loses, and why the trash does not undo it. */
@Composable private fun ConversionConsequence(review:LedgerChangeReview) {
    val s=review.snapshot;val loss=s.conversionLoss(setOfNotNull(review.change.before?.id,review.change.replaced?.id));val warm=LocalYohaku.current.warm
    val facts=listOfNotNull(
        loss.shares.takeIf{it.isNotEmpty()}?.let{all->word("朋友份额","友達の分") to all.joinToString(" · "){(friend,money)->s.friends.first{it.id==friend}.name+" "+money.display()}},
        loss.reserves.takeIf{it.isNotEmpty()}?.let{all->word("预留的使用","確保の使用") to all.joinToString(" · "){(reserve,money)->s.reserves.first{it.id==reserve}.name+" "+money.display()}},
        loss.activities.takeIf{it.isNotEmpty()}?.let{all->word("所属活动","シーン") to all.joinToString(" · "){id->s.activities.first{it.id==id}.name}})
    if(review.change.replaced!=null)review.change.media?.let{media->
        val kept=listOfNotNull(
            media.attachments.size.takeIf{it>0}?.let{word("附件 $it 个","添付 $it 件")},
            media.receiptImages.size.takeIf{it>0}?.let{word("小票图片 $it 张","レシート画像 $it 枚")},
            media.transferItems?.let{word("商品明细 ${it.items.size} 条","商品明細 ${it.items.size} 件")})
        if(kept.isNotEmpty())RecordFacts(listOf(word("转账保留","振替に引き継ぐもの") to kept.joinToString(" · ")),audit=true)
    }
    if(facts.isNotEmpty())ThemeAuditPanel(word("改为转账后会删去","振替に変えると削除されるもの"),Modifier.testTag("conversion-loss")){RecordFacts(facts,audit=true)}
    YText(word("保存后不能再改回支出或收入。","保存後は支出・収入に戻せません。")+if(review.change.replaced==null)"" else word("从回收站恢复被合并的那笔不会撤销合并，只会重复入账。","まとめた記録をごみ箱から戻しても元には戻らず、二重の記録になります。"),13,Modifier.testTag("conversion-irreversible"),color=warm)
}

@Composable internal fun EntryReviewSheet(review:LedgerChangeReview,refreshed:Boolean,busy:Boolean,onConfirm:()->Unit,onBack:()->Unit) {
    val e=review.change.event
    val occurrence=review.snapshot.occurrences.firstOrNull{it.id==review.change.occurrenceId}
    var leaving by rememberSaveable{mutableStateOf(false)}
    BackHandler{if(!busy)leaving=!leaving}
    if(leaving){UnsavedPreviewSheet({leaving=false},onBack);return}
    YSheet(word("确认变化","変更内容を確認"),{if(!busy)leaving=true}) {
        if(refreshed)YText(word("账务资料已变化。以下是重新计算的影响，请再次确认。","記録が変わりました。再計算した影響をもう一度確認してください。"),12,color=LocalYohaku.current.warm)
        review.change.replaced?.let{other->YText(word("另一端的记录「${other.merchant.ifBlank{review.snapshot.path(other.categoryId)}}」会合并进来，并移入回收站。","もう一方の記録「${other.merchant.ifBlank{review.snapshot.path(other.categoryId)}}」はこの振替にまとめ、ごみ箱に移ります。"),13,Modifier.testTag("entry-review-replaced"),color=LocalYohaku.current.warm)}
        if(review.change.convertsToTransfer())ConversionConsequence(review)
        review.change.merchantConflict?.let{conflict->
            ThemeAuditPanel(word("请确认商户归属","お店の関連付けを確認"),Modifier.testTag("entry-merchant-conflict")) {
                YText(if(conflict.legacy)word("这份旧草稿的商户与当前记录不同。请确认是否使用草稿中的商户。","以前保存した下書きのお店は現在の記録と異なります。下書きのお店を使うか確認してください。")
                    else word("你修改了商户，同时原记录的商户也已变化。请确认是否使用你的输入覆盖当前归属。","編集中に元の記録のお店も変わりました。入力したお店で現在の関連付けを変更するか確認してください。"),12)
                RecordFacts(listOf(word("记录当前商户","記録の現在のお店") to conflict.current.name.ifBlank{"—"},
                    word("本次保存商户","今回保存するお店") to conflict.requested.name.ifBlank{"—"}),audit=true)
            }
        }
        ThemeAuditPanel(e.merchant.ifBlank{if(e.kind==EntryKind.TRANSFER.name)word("账户转账","口座振替")else word("这一笔","この一筆")}) {
            val transfer=review.change.transfer
            if(transfer!=null) {
                TransferFacts(review.snapshot,e,transfer,review.change.components,review.change.settlement.expectedMoney())
            }else RecordFacts(listOf(
                word("原币金额","原通貨額") to Money(Currency.valueOf(e.currency),e.amountMinor).display(),
                (if(review.change.settlement.confirmed)word("实际账户金额","口座の実額")else word("预计账户金额","口座の見込額")) to Money(Currency.valueOf(review.change.settlement.accountCurrency),review.change.settlement.accountMinor).display(),
            )+(if(occurrence!=null)listOf(word("原固定支出预计","元の固定費の見込み") to (occurrence.amountMinor?.let{Money(Currency.valueOf(occurrence.currency),it).display()}?:word("金额未定","金額未定")))
                else review.change.settlement.expectedMoney().takeIf{it.currency.name!=review.change.settlement.accountCurrency||it.minor!=review.change.settlement.accountMinor}?.let{listOf(word("原预计入账","元の計上見込み") to it.display())}.orEmpty())+
                listOf(word("入账日期","計上日") to review.change.settlement.settlementDate),audit=true)
        }
        if(review.originalNetBefore!=null&&review.originalNetAfter!=null&&review.originalNetBefore!=review.originalNetAfter)RecordFacts(listOf(word("原消费剩余净支出","元の購入の純支出残額") to
            (Money(Currency.valueOf(review.snapshot.book.currency),review.originalNetBefore).display()+" → "+Money(Currency.valueOf(review.snapshot.book.currency),review.originalNetAfter).display())),audit=true)
        if(review.change.before?.kind=="EXPENSE"&&review.snapshot.activityByEvent[e.id]!=review.change.activityId){
            val old=review.snapshot.source(requireNotNull(review.change.before))
            if(old.parts.any{it.party!="ME"}){
                ThemeSection(word("移出原活动的分摊","移動前の分担"))
                old.parts.forEach{v->YText(review.snapshot.partyName(v.party)+" · "+Money(Currency.valueOf(old.currency),v.minor).display())}
                if(review.change.treat==null&&review.change.sharing==null)
                    YText(word("解除原分摊，改由本人承担","元の分担を解除し、本人の全額負担に変更します"),color=LocalYohaku.current.warm)
            }
        }
        if(review.change.ownerParts.isNotEmpty()){
            ThemeSection(word("同行人分摊","同行者の分担"))
            review.change.ownerParts.forEach{v->
                val guest=review.paymentReview?.guests?.get(v.party)
                val label=if(guest==null)review.snapshot.partyName(v.party) else guest.alias?:word("同行人 ","同行者 ")+guest.position
                YText(label+" · "+Money(Currency.valueOf(e.currency),v.minor).display())
            }
        }
        review.change.treat?.let{change->
            ThemeSection(word("这次互请的份额","今回のごちそうの取り分"))
            change.allocations.forEach{a->YText((if(a.participant=="ME")word("本人","自分")else review.snapshot.friends.first{it.id==a.friendId}.name)+" · "+Money(Currency.valueOf(e.currency),a.amountMinor).display(),14)}

        }
        review.snapshot.reserveUses.filter{old->old.eventId==e.id&&
            review.change.reserveUses.none{it.reserveId==old.reserveId}&&review.paymentReview?.uses?.none{it.reserveId==old.reserveId}!=false
        }.forEach{old->
            val reserve=review.snapshot.reserves.single{it.id==old.reserveId}
            YText(word("移除预留使用 · ","確保の使用を解除 · ")+reserve.name+" · "+Money(Currency.valueOf(review.snapshot.book.currency),old.amountMinor).display())
        }
        review.change.reserveUses.filterNot{v->review.paymentReview?.uses?.any{it.reserveId==v.reserveId}==true}.forEach{use->YText(word("使用预留：","確保を使用：")+review.snapshot.reserves.first{it.id==use.reserveId}.name+" · "+Money(Currency.valueOf(review.snapshot.book.currency),use.amountMinor).display(),13)}
        DeclarationImpact(review.affectedDeclarations,review.snapshot)
        review.statementTrial?.let{ReviewImpactPanel(it.impact)}
        review.paymentReview?.let{payment->
            ThemeAuditPanel(word("分配付款","支払の割り当て")){
                payment.links.forEach{link->
                    val price=com.yohaku.expensetracker.domain.travel.TravelPrice(link.orderMinor,link.orderCurrency)
                    RecordFacts(listOf(payment.titles.getValue(link.costId) to price.display()),audit=true)
                    if(link.claimMinor>0)YText(word("核销已付声明 ","支払申告と照合 ")+price.copy(minor=link.claimMinor).display())
                    if(link.reason.isNotBlank())YText(link.reason)
                }
                payment.uses.forEach{YText(word("核销预留 ","確保を使用 ")+Money(Currency.valueOf(review.snapshot.book.currency),it.amountMinor).display())}
            }
        }
        TravelChanges(review.snapshot,review.travelImpacts)
        review.afterRefunds?.let{BenefitChanges(review.snapshot,it)}
        review.impacts.forEach{impact->EntryImpactPreview(review.snapshot,e,impact,java.time.YearMonth.now().toString())}
        val confirmLabel=when {
            review.change.merchantConflict!=null->word("使用我的商户并保存","入力したお店で保存")
            review.change.transfer?.let{!it.fromConfirmed&&!it.toConfirmed}==true->word("保存为计划","予定として保存")
            else->word("确认并保存","確認して保存")
        }
        YButton(confirmLabel,onConfirm,Modifier.testTag("entry-review-confirm"),primary=true,enabled=!busy)
        YLink(word("返回修改","戻って修正"),onBack,Modifier.testTag("entry-review-back"))
    }
}

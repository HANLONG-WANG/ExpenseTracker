package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.*

@Composable internal fun TransferForm(s:BookSnapshot,d:EntryDraft,vm:AppViewModel,busy:Boolean,onAccount:()->Unit,onCancel:()->Unit,onRules:(String)->Unit={}) {
    val t=LocalYohaku.current
    val recorded=d.id?.let{s.eventById[it]}
    val converting=recorded!=null&&recorded.kind!=EntryKind.TRANSFER.name
    val original=remember(s,d.id){recorded?.takeIf{!converting}?.let{s.editingEntryDraft(it)}}
    val eligible=s.transferSources(original?.accountId?:recorded?.accountId)
    val targets=s.transferTargets(original?.toAccountId?:recorded?.accountId)
    val from=eligible.find{it.id==d.accountId};val to=targets.find{it.id==d.toAccountId}
    val source=Currency.valueOf(from?.currency?:s.book.currency);val target=Currency.valueOf(to?.currency?:s.book.currency)
    val origin=d.statementOrigin
    val fixedFrom=origin!=null&&origin.accountId==d.accountId&&(origin.postingId==null||origin.postingId==d.id+":from")
    val fixedTo=origin!=null&&origin.accountId==d.toAccountId&&(origin.postingId==null||origin.postingId==d.id+":to")
    val different=source!=target
    val knownPair=from!=null&&to!=null
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    var menu by remember{mutableStateOf<String?>(null)}
    var manualRate by rememberSaveable(d.mediaSession){mutableStateOf(d.manualRate.isNotBlank()&&d.referenceRates.isEmpty())}
    fun change(value:EntryDraft)=vm.changeEntry(s.book.id,value)
    // Opening a saved transfer keeps its amounts; only an edit makes the still open side need the rate again.
    var stale by rememberSaveable(d.mediaSession){mutableStateOf<String?>(null)}
    fun edited(next:EntryDraft,changed:String?=null){stale=if(d.id!=null&&next.manualRate.isBlank())staleTransferSide(next,changed)else null}
    fun changeSide(next:EntryDraft,side:String) {edited(next,side);vm.changeTransferAmount(s.book.id,next,source,target,if(side=="FROM")"TO" else "FROM")}
    fun changeAccounts(fromId:String?,toId:String?) {
        val next=s.withTransferAccounts(d,fromId,toId)
        stale=if(d.id==null)null else if(next.amount.isBlank())"FROM" else if(next.toAmount.isBlank())"TO" else null
        change(next)
    }
    fun rateDay(next:EntryDraft){if(d.id!=null&&d.referenceRates.isNotEmpty())stale=staleTransferSide(next);change(next)}
    var separateArrival by rememberSaveable(d.mediaSession){mutableStateOf(false)}
    /** Rates, amounts and fees move the side that is still open; one currency needs no rate at all. */
    fun changeAmounts(next:EntryDraft){
        if(!knownPair)change(next)
        else if(!different) {
            if(fixedTo) {
                val follows=d.amount.isBlank()||arrivalFollowsAmount(d,source)
                change(if(follows&&next.amount==d.amount)next.copy(amount=sameCurrencyOutgoing(next,source).orEmpty())else next)
            }else change(if(separateArrival)next else followSameCurrencyAmount(d,next,source))
        }
        else {
            edited(next)
            val direction=when{next.fromConfirmed->"TO";next.toConfirmed->"FROM";else->next.estimateDirection}
            change(if(next.manualRate.isNotBlank()||d.manualRate.isNotBlank())refreshTransferEstimate(next,source,target,direction)else next)
        }
    }
    val resultHaptic=LocalResultHaptic.current
    val fromFocus=remember{FocusRequester()};val toFocus=remember{FocusRequester()}
    var issue by remember(d.amount,d.toAmount,d.accountId,d.toAccountId,d.cardPaymentChoice,d.cardPaymentPeriods,d.cardPaymentMonth,d.date,d.feeAmount,d.feePosition,d.feeCurrency,d.feeAccountId,d.feeAccountAmount,d.feeBaseAmount){mutableStateOf<String?>(null)}
    var attempt by remember{mutableIntStateOf(0)}
    val feeAccounts=s.accounts.filter{it.active||it.id==original?.takeIf{o->o.feePosition==TransferFeePosition.SEPARATE}?.feeAccountId}
    val following=knownPair&&!different&&arrivalFollowsAmount(d,source)
    fun positive(text:String,unit:Currency)=runCatching{Money.parse(text,unit).minor>0}.getOrDefault(false)
    fun save() {
        issue=when {
            from==null->"fromAccount"
            to==null->"toAccount"
            !positive(d.amount,source)->"from"
            !positive(d.toAmount,target)->"to"
            s.cardPaymentGap(d)!=null->"payment"
            d.feeGap(feePayer(d,from,to,feeAccounts),Currency.valueOf(s.book.currency))!=null->"fee"
            else->null
        }
        attempt++
        when(issue) {
            "from"->fromFocus.requestFocus()
            "to"->if(!following||separateArrival)toFocus.requestFocus()else if(fixedFrom)separateArrival=true else fromFocus.requestFocus()
            null->{vm.saveEntry(s.book.id);return}
        }
        resultHaptic(Haptic.Error)
    }
    @Composable fun missing(side:String,text:String){if(issue==side)YText(if(text.isBlank())word("请填写金额","金額を入力してください")else word("金额应大于零，并核对手续费","金額と手数料を確認してください"),12,Modifier.testTag("transfer-issue"),color=t.danger)}
    if(d.canSwitchEntryKind())CategoryKindTabs(d.kind){vm.switchEntryKind(s,it)}
    CompositionLocalProvider(LocalDismissFieldCalendar provides {owner=null}) {
    Column(Modifier.fillMaxWidth().testTag("transfer-form"),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        if(converting)TransferCounterpartChoices(s,d,recorded!!){change(s.withTransferCounterpart(d,it))}
        val fromLabel=word("转出账户","出金口座");val toLabel=word("转入账户","入金口座")
        TransferPair({
            if(fixedFrom)StatementTransferSide(fromLabel,from,d.amount,d.date,word("已转出","出金済み"))
            else {
                YSelectTrigger(fromLabel,menu=="from",{menu=if(menu=="from")null else "from"},word("转出","出金"),if(from?.type==AccountType.CREDIT.name)word("计入该卡账单，不计消费。","カードの請求に計上し、支出には含めません。")else null){YText(from?.name?:word("选择账户","口座を選ぶ"),t.type.body,Modifier.weight(1f),lineHeightMultiplier=1.4f,cssLineBox=true)}
                if(issue=="fromAccount")MissingNote(word("请选择账户","口座を選んでください"),"transfer-issue",attempt)
                YField(word("转出金额","出金額")+" · "+(from?.currency?:"—"),d.amount,{value->
                    if(knownPair&&different)changeSide(d.copy(amount=value),"FROM")else changeAmounts(d.copy(amount=value))
                },Modifier.focusRequester(fromFocus).testTag("transfer-from-amount"),numeric=true,compactNumber=true,displayLabel=from?.currency?:word("金额","金額"))
                missing("from",d.amount)
                YToggle(word("已转出","出金済み"),d.fromConfirmed,{stale=null;change(d.copy(fromConfirmed=it))},Modifier.testTag("transfer-from-confirmed"))
            }
        },{
            if(fixedTo)StatementTransferSide(toLabel,to,d.toAmount,d.toDate,word("已到账","入金済み"))
            else {
                YSelectTrigger(toLabel,menu=="to",{menu=if(menu=="to")null else "to"},word("转入","入金")){YText(to?.name?:word("选择账户","口座を選ぶ"),t.type.body,Modifier.weight(1f),lineHeightMultiplier=1.4f,cssLineBox=true)}
                if(issue=="toAccount")MissingNote(word("请选择账户","口座を選んでください"),"transfer-issue",attempt)
                if(following&&!separateArrival)TransferArrival(d.toAmount.ifBlank{"0"}.let{runCatching{Money.parse(it,target).display()}.getOrDefault("—")},to?.currency.orEmpty()){separateArrival=true}
                else YField(word("到账金额","入金額")+" · "+(to?.currency?:"—"),d.toAmount,{value->
                    if(knownPair&&different)changeSide(d.copy(toAmount=value),"TO")else change(d.copy(toAmount=value))
                },Modifier.focusRequester(toFocus).testTag("transfer-to-amount"),numeric=true,compactNumber=true,displayLabel=(to?.currency?:word("金额","金額"))+if(different&&!d.toConfirmed)word(" · 预计"," · 見込み")else "")
                missing("to",d.toAmount)
                YToggle(word("已到账","入金済み"),d.toConfirmed,{stale=null;change(d.copy(toConfirmed=it))},Modifier.testTag("transfer-to-confirmed"))
            }
        },onSwap={
            // A card only pays out, so it can never become the receiving side.
            changeAccounts(d.toAccountId,d.accountId)
        }.takeIf{!fixedFrom&&!fixedTo&&targets.any{it.id==d.accountId}&&eligible.any{it.id==d.toAccountId}})
        when(menu) {
            "from"->ThemedSelectMenu(fromLabel,d.accountId,eligible.filterNot{fixedTo&&it.id==d.toAccountId}.map{it.id as String? to it.name},{id->menu=null;changeAccounts(id,d.toAccountId.takeIf{it!=id})},columns=2)
            "to"->ThemedSelectMenu(toLabel,d.toAccountId,targets.filter{it.id!=from?.id}.map{it.id as String? to it.name},{id->menu=null;changeAccounts(d.accountId,id)},columns=2)
        }
        if(eligible.none{sourceAccount->targets.any{it.id!=sourceAccount.id}})YButton(word("添加资金账户","資金口座を追加"),onAccount,primary=true)
        if(knownPair&&different) {
            val reference=rememberReferenceRate(vm.referenceRates,source,target,d.referenceQueryDate?:d.date,listOf(d.amount,d.toAmount,d.fromConfirmed,d.toConfirmed,d.feeAmount,d.feePosition,d.feeCurrency,d.feeAccountAmount)){q->
                val next=if(stale!=null||d.id==null||converting)followReferenceTransfer(d,source,target,q,stale)else null
                if(next!=null){stale=null;change(next)}}
            val ratio=runCatching{exchangeRate(Money.parse(d.amount,source),Money.parse(d.toAmount,target))}.getOrNull()
            CurrencyEntryNote {
                ReferenceRateRow(reference,source,target,ratio?.takeIf{d.fromConfirmed&&d.toConfirmed||d.referenceRates.isEmpty()}?.let{word("综合","総合")+" 1 ${source.name} = ${it.toPlainString()} ${target.name}"},
                    if(d.fromConfirmed&&d.toConfirmed)null else {q->
                        val direction=if(!d.toConfirmed)if(d.fromConfirmed)"TO" else d.estimateDirection else "FROM"
                        when(val result=transferEstimateResult(d,source,target,direction,q)){is TransferEstimateResult.Ready->change(result.draft);is TransferEstimateResult.Incomplete->throw IllegalArgumentException(result.message)}
                    },{manualRate=!manualRate},word("综合汇率由两端金额反算，可能含费用影响。","総合レートは両側の金額から算出し、費用の影響を含む場合があります。"))
                if(manualRate) {
                    YField(word("手填汇率","手入力レート")+" · 1 ${source.name} = ${target.name}",d.manualRate,{changeAmounts(d.copy(manualRate=it,rateSource="manual",rateDate=d.referenceQueryDate?:d.date,referenceExpectedFromMinor=null,referenceExpectedToMinor=null,referenceRates=emptyList()))},Modifier.testTag("transfer-manual-rate"),numeric=true,
                        info=word("只推算还没确认的一端，已确认的金额不会改变。","未確認の側だけを計算し、確認済みの金額は変わりません。"))
                    YDateFields(listOf(YDateField("referenceQueryDate",word("汇率日期","レートの日付"),d.referenceQueryDate?:d.date)),owner,{owner=it},{_,value->rateDay(d.copy(referenceQueryDate=value))},group="rate-date")
                }
            }
        }
        if(from?.type==AccountType.CREDIT.name){
            CardPaymentFields(s,d,{change(it)})
            if(issue=="payment")s.cardPaymentGap(d)?.let{CardPaymentGapNote(it,"transfer-issue",attempt){onRules(from.id)}}
        }
        val dates=listOf(YDateField("date",if(d.fromConfirmed)word("转出日","出金日")else word("预计转出日","出金予定日"),d.date,upcoming=!d.fromConfirmed),YDateField("toDate",if(d.toConfirmed)word("到账日","入金日")else word("预计到账日","入金予定日"),d.toDate,upcoming=!d.toConfirmed)).filterNot{if(it.id=="date")fixedFrom else fixedTo}
        YDateFields(dates,owner,{owner=it},{index,value->if(index=="date")rateDay(d.copy(date=value,toDate=if(!fixedTo&&d.toDate==d.date)value else d.toDate,feeDate=if(d.feeDate==d.date)value else d.feeDate))else change(d.copy(toDate=value))})
        EntryDateNotice(s,d,{change(it)},onRules)
        TransferFeeFields(s,d,from,to,feeAccounts,owner,{owner=it},{change(it)},{changeAmounts(it)},attempt.takeIf{issue=="fee"})
        YField(word("名称","名称"),d.merchant,{change(d.copy(merchant=it))})
        EntryMediaPanel(s,d,vm)
        EntryNotes(d.id,d.note,{change(d.copy(note=it))},listOfNotNull(d.cardBillingMonth?.takeIf{from?.type==AccountType.CREDIT.name}?.let{word("归属 $it 期","$it 締め")}),firstPhotoOption(s,d,vm)){if(from?.type==AccountType.CREDIT.name)CardBillingMonthField(s,d,{change(it)})}
        val planned=!d.fromConfirmed&&!d.toConfirmed
        val review=d.transferNeedsReview(knownPair&&!different)
        val label=when {
            planned&&review->word("预览并保存为计划","予定を確認して保存")
            planned->word("保存为计划","予定として保存")
            review->word("预览并保存","確認して保存")
            else->null
        }
        EntrySaveArea(d.id!=null,busy,eligible.any{sourceAccount->targets.any{it.id!=sourceAccount.id}},{save()},onCancel,label,
            runCatching{Money.parse(d.amount,source)}.getOrNull()?.takeIf{it.minor>0}?.display(),d.date,aboveKeyboard=true)
    }}
}

@Composable private fun StatementTransferSide(label:String,account:AccountEntity?,amount:String,date:String,status:String) {
    val t=LocalYohaku.current
    YText(label,t.type.label,color=t.muted)
    YText(account?.name.orEmpty(),t.type.body)
    YText(account?.let{Money.parse(amount,Currency.valueOf(it.currency)).display()}?:"—",if(t.id=="journal")26 else 21,number=true)
    YText(status,t.type.body,color=t.accent)
    YText(date,t.type.body,number=true)
}

private fun feePayer(d:EntryDraft,from:AccountEntity?,to:AccountEntity?,accounts:List<AccountEntity>)=when(d.feePosition){TransferFeePosition.INCLUDED_FROM->from;TransferFeePosition.DEDUCTED_TO->to;TransferFeePosition.SEPARATE->accounts.find{it.id==d.feeAccountId}}

/** An explicitly charged fee only: what it costs, where it was taken from, and when. [missingAttempt] is set while saving stopped here. */
@Composable private fun TransferFeeFields(s:BookSnapshot,d:EntryDraft,from:AccountEntity?,to:AccountEntity?,accounts:List<AccountEntity>,owner:YDateSelection?,onOwner:(YDateSelection?)->Unit,change:(EntryDraft)->Unit,changeAmounts:(EntryDraft)->Unit,missingAttempt:Int?) {
    val payer=feePayer(d,from,to,accounts)
    val feeCurrency=d.feeCurrency?:Currency.valueOf(payer?.currency?:from?.currency?:s.book.currency)
    var open by rememberSaveable(d.mediaSession){mutableStateOf(d.feeAmount.isNotBlank())}
    LaunchedEffect(missingAttempt){if(missingAttempt!=null)open=true}
    val gap=if(missingAttempt==null)null else d.feeGap(payer,Currency.valueOf(s.book.currency))
    @Composable fun missing(kind:FeeGap,text:String){if(gap==kind)MissingNote(text,"transfer-issue",missingAttempt!!)}
    val summary=if(d.feeAmount.isBlank())word("无","なし")else runCatching{Money.parse(d.feeAmount,feeCurrency).display()}.getOrDefault(d.feeAmount)+" · "+feePositionName(d.feePosition)
    YDisclosure(word("手续费","手数料"),open,{open=!open},Modifier.testTag("transfer-fee"),summary=summary,info=word("手续费计入支出。已包含在转出或到账金额里的，不会再扣一次余额。","手数料は支出に含めます。出金額・入金額に含まれる分は残高から二重に引きません。"),toggleTag="transfer-fee-toggle") {
        YField(word("手续费金额","手数料の金額")+" · "+feeCurrency.name,d.feeAmount,{changeAmounts(d.copy(feeAmount=it))},Modifier.testTag("transfer-fee-amount"),numeric=true)
        missing(FeeGap.AMOUNT,word("手续费应大于零，没有就留空","手数料は0より大きく、ない場合は空欄にしてください"))
        if(d.feeAmount.isNotBlank()) {
            // Moving the fee to another payer keeps the currency it was written in.
            YSelect(word("手续费如何扣收","手数料の扱い"),d.feePosition.name,TransferFeePosition.entries.map{it.name as String? to feePositionName(it)},{changeAmounts(d.copy(feePosition=TransferFeePosition.valueOf(it!!),feeCurrency=feeCurrency,feeAccountAmount="",feeBaseAmount=""))})
            YSelect(word("费用币种","手数料通貨"),feeCurrency.name,Currency.supported.map{it.name as String? to it.name},{changeAmounts(d.copy(feeCurrency=Currency.valueOf(it!!),feeAccountAmount="",feeBaseAmount=""))})
            if(d.feePosition==TransferFeePosition.SEPARATE)YSelect(word("另扣手续费的账户","別途手数料の口座"),payer?.id,accounts.map{it.id as String? to it.name},{changeAmounts(d.copy(feeAccountId=it,feeCurrency=feeCurrency,feeAccountAmount="",feeBaseAmount=""))},columns=2)
            missing(FeeGap.ACCOUNT,word("请选择手续费账户","手数料の口座を選択してください"))
            if(payer!=null) {
                if(feeCurrency.name!=payer.currency)YField(word("费用在账户中的金额","口座通貨での手数料額")+" · "+payer.currency,d.feeAccountAmount,{changeAmounts(d.copy(feeAccountAmount=it))},numeric=true)
                missing(FeeGap.CHARGED,word("请填写金额","金額を入力してください"))
                if(payer.currency!=s.book.currency)YField(word("手续费本位币统计金额","手数料の基準通貨集計額")+" · "+s.book.currency,d.feeBaseAmount,{change(d.copy(feeBaseAmount=it))},numeric=true)
                missing(FeeGap.BASE,word("请填写金额","金額を入力してください"))
            }
            if(d.feePosition==TransferFeePosition.SEPARATE) {
                YDateFields(listOf(YDateField("feeDate",if(d.feeConfirmed)word("手续费扣收日","手数料の引落日")else word("手续费预计扣收日","手数料の引落予定日"),d.feeDate,upcoming=!d.feeConfirmed)),owner,onOwner,{_,value->change(d.copy(feeDate=value))},group="fee-date")
                YToggle(word("手续费已扣收","手数料は引落済み"),d.feeConfirmed,{change(d.copy(feeConfirmed=it))})
            }
        }
    }
}

/** An expense and an income that were one movement: the chosen one is folded into this transfer. */
@Composable private fun TransferCounterpartChoices(s:BookSnapshot,d:EntryDraft,recorded:EventEntity,onSelect:(EventEntity?)->Unit) {
    val candidates=remember(s,d.id){s.transferCounterparts(d)}
    if(candidates.isEmpty())return
    val income=recorded.kind==EntryKind.INCOME.name
    val near=5
    var all by rememberSaveable(d.mediaSession){mutableStateOf(candidates.drop(near).any{it.id==d.replacesEventId})}
    Column(Modifier.selectableGroup().testTag("transfer-counterparts")) {
        ThemeSection(if(income)word("转出这一端已经记成支出？","出金側を支出で記録済みですか？")else word("到账这一端已经记成收入？","入金側を収入で記録済みですか？"),
            info=word("选中后两笔合成一笔转账，流水核对的关联一并保留；被合并的那笔移入回收站。","選ぶと二件を一件の振替にまとめ、明細との照合も引き継ぎます。まとめた記録はごみ箱に移ります。"))
        EntryChoiceRow(word("没有，只改这一笔","いいえ、この記録だけ変更"),"",null,d.replacesEventId==null,{onSelect(null)},Modifier.testTag("transfer-counterpart-none"))
        (if(all)candidates else candidates.take(near)).forEach{e->EntryChoiceRow(e.merchant.ifBlank{s.path(e.categoryId)},s.settlementByEvent.getValue(e.id).settlementDate+" · "+s.accounts.first{it.id==e.accountId}.name,s.accountMoney(e).display(),d.replacesEventId==e.id,{onSelect(e)},Modifier.testTag("transfer-counterpart-${e.id}"))}
        if(!all&&candidates.size>near)YLink(word("显示其余 ${candidates.size-near} 笔","ほかの ${candidates.size-near} 件を表示"),{all=true},Modifier.testTag("transfer-counterpart-more"),arrow=false)
        if(d.replacesEventId!=null)YText(word("保存后，被合并的记录会移入回收站。","保存すると、まとめた記録はごみ箱に移ります。"),12,Modifier.padding(top=8.dp),color=LocalYohaku.current.warm)
    }
}

@Composable internal fun feePositionName(position:TransferFeePosition)=when(position){
    TransferFeePosition.INCLUDED_FROM->word("已包含在转出总额","出金総額に含む")
    TransferFeePosition.DEDUCTED_TO->word("已从到账金额扣除","入金額から控除済")
    TransferFeePosition.SEPARATE->word("另行扣收","別途引落")
}

@Composable internal fun TransferFacts(s:BookSnapshot,e:EventEntity,transfer:TransferEntity,components:List<ExpenseComponentEntity>,expectedFrom:Money?=null) {
    val out=Money(Currency.valueOf(transfer.fromCurrency),e.amountMinor);val arrived=Money(Currency.valueOf(transfer.toCurrency),transfer.toMinor)
    val expected=Money(Currency.valueOf(transfer.expectedToCurrency),transfer.expectedToMinor)
    fun name(id:String?)=s.accounts.find{it.id==id}?.name.orEmpty()
    val facts=listOf(
        word("转出","出金") to name(e.accountId)+" · "+out.display(),
        word("转出日","出金日") to transfer.fromDate+" · "+if(transfer.fromConfirmed)word("已转出","出金済み")else word("未转出","未出金"),
        word("转入","入金") to name(transfer.toAccountId)+" · "+arrived.display(),
        word("到账日","入金日") to transfer.toDate+" · "+if(transfer.toConfirmed)word("已到账","入金済み")else word("待到账","未入金")
    )+listOfNotNull(
        // An estimate is worth a line only where the actual amount came out differently.
        expectedFrom?.takeIf{it!=out}?.let{word("原预计转出","元の出金見込み") to it.display()},
        expected.takeIf{it!=arrived}?.let{word("原预计到账","元の入金見込み") to it.display()}
    )+components.flatMap{c->
        val original=Money(Currency.valueOf(c.originalCurrency),c.originalMinor);val charged=Money(Currency.valueOf(c.currency),c.amountMinor);val base=Money(Currency.valueOf(s.book.currency),c.baseMinor)
        listOf(word("手续费","手数料") to listOf(original,charged,base).distinct().joinToString(" → "){it.display()},
            word("扣收方式","手数料の扱い") to feePositionName(TransferFeePosition.valueOf(c.position)),
            word("扣收日","手数料の引落日") to c.date+" · "+if(c.confirmed)word("已扣收","引落済み")else word("未扣收","未引落"))
    }
    RecordFacts(facts,audit=true)
}

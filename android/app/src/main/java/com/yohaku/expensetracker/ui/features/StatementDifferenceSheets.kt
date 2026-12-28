package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.domain.reconcile.*

internal data class PendingSettlements(val postings:List<PostingEntity>,val repayments:List<EventEntity>)
internal fun BookSnapshot.statementPendingSettlements(file:StatementFile,direction:String):PendingSettlements {
    val debt=AccountType.valueOf(accounts.first{it.id==file.account_id}.type).debt
    val posts=storedPostings.filter{post->
        !post.confirmed&&post.accountId==file.account_id&&post.deltaMinor!=0L&&
            (if(debt)post.deltaMinor>0 else post.deltaMinor<0)==(direction=="out")&&visibleById[post.eventId]?.kind in setOf("EXPENSE","INCOME","REFUND","TRANSFER")
    }
    val transfers=if(direction=="in")repayments.filter{it.debtAccountId==file.account_id&&!it.hasPlatformEvidence}.mapNotNull{visibleById[it.eventId]}else emptyList()
    return PendingSettlements(posts,transfers)
}

/** The statement line itself, once, with whatever else it printed about the amount. */
@Composable internal fun StatementLine(row:StatementRow) {
    val t=LocalYohaku.current
    YText(row.summary,t.type.section)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        YText(row.date,13,Modifier.weight(1f),color=t.muted,number=true)
        YText((if(row.direction=="out")"−" else "+")+receiptCurrencyText(row.settlement.amount,row.settlement.currency),t.type.section,number=true)
    }
    StatementExtras(row)
}

@Composable private fun StatementExtras(row:StatementRow) {
    val t=LocalYohaku.current
    val extra=listOfNotNull(row.original?.let{receiptCurrencyText(it.amount,it.currency)+row.exchange_rate?.let{rate->" × $rate"}.orEmpty()},
        row.fees?.let{word("手续费 ","手数料 ")+receiptCurrencyText(it.amount,it.currency)},row.note)
    if(extra.isNotEmpty())YText(extra.joinToString(" · "),12,color=t.muted)
}

private const val PICK_POSTING="post:"
private const val PICK_PENDING="pending:"
/** Shows what a row is linked to, or lets the user pick what it should be linked to. The choice goes back to the page, which confirms it like any other change. */
@Composable internal fun StatementDifferenceSheet(s:BookSnapshot,p:StatementReviewProjection,all:List<StatementReviewProjection>,row:StatementRow,
    vm:AppViewModel,aliases:Map<String,String>,onClose:()->Unit,onActual:(String,String,String)->Unit,onRepayment:(EventEntity)->Unit,
    onAssociate:(String,String)->Unit,onUnlink:()->Unit,onAdd:(()->Unit)?=null,onCloud:(()->Unit)?=null) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val manual=p.decisions.find{it.saved.rowId==row.row_id}
    var changing by rememberSaveable(p.batch.id,row.row_id,manual?.saved){mutableStateOf(manual==null)}
    YSheet(if(changing)word("选择对应记录","対応する記録を選ぶ")else word("查看关联","関連を確認"),{if(!busy)onClose()}) {
        if(changing)StatementLine(row)
        val question=word("核对这行差额","この明細行の差額を照合")+" · "+row.date+" · "+row.summary+" · "+receiptCurrencyText(row.settlement.amount,row.settlement.currency)
        val menu=buildList {
            add(YMenuItem(statementUploadLabel(s.accounts.first{it.id==p.batch.accountId}.type),"statement-evidence-${row.row_id}"){
                vm.openStatementEvidence(p.evidenceTarget(question,row.row_id),onClose)
            })
            onCloud?.let{add(YMenuItem(word("另发云端办理","クラウドに依頼"),"statement-send-command",onClick=it))}
        }
        @Composable fun Menu()=YMenuButton(word("其他处理","その他の処理"),menu,Modifier.testTag("statement-difference-menu"))
        if(manual!=null&&!changing) {
            if(!manual.active) {
                val now=manual.current
                ReviewWarning(word("账本记录在关联后改动过","関連付け後に帳簿の記録が変わりました"),Modifier.testTag("statement-decision-stale"))
                RecordFacts(if(now==null)listOf(word("账本记录","帳簿の記録") to word("已不存在","存在しません")) else listOfNotNull(
                    (word("金额","金額") to receiptCurrencyText(manual.original.amount,manual.original.currency)+" → "+receiptCurrencyText(now.amount,now.currency)).takeIf{manual.original.amount.toBigDecimal().compareTo(now.amount.toBigDecimal())!=0},
                    (word("消费日","利用日") to md(manual.original.occurredDate)+" → "+md(now.occurredDate)).takeIf{manual.original.occurredDate!=now.occurredDate},
                    (word("入账日","計上日") to md(manual.original.postedDate)+" → "+md(now.postedDate)).takeIf{manual.original.postedDate!=now.postedDate},
                    (word("付款方式","支払方法") to reviewMethodLabel(manual.original.method?.uppercase(),manual.original.periods)+" → "+reviewMethodLabel(now.method?.uppercase(),now.periods)).takeIf{manual.original.method!=now.method||manual.original.periods!=now.periods},
                    (word("账期","締め月") to ((manual.original.month?:"—")+" → "+(now.month?:"—"))).takeIf{manual.original.month!=now.month}),audit=true)
            }
            ReviewComparison(rowFacts(p.file,row,separator="\n"),postingFacts(p.file,manual.current?:manual.original,s,separator="\n"))
            StatementExtras(row)
            if(manual.saved.note.isNotBlank())YText(manual.saved.note,12)
            YActionRow({Menu()}) {
                YButton(word("换一笔","別の記録にする"),{changing=true},Modifier.testTag("statement-change-link"),enabled=!busy)
                YLink(word("解除关联","関連を解除"),onUnlink,Modifier.testTag("statement-unlink"))
            }
        }
        if(changing)CandidateChoice(s,p,all,row,aliases,manual,busy,onActual,onRepayment,onAssociate,onAdd){Menu()}
    }
}

@Composable private fun CandidateChoice(s:BookSnapshot,p:StatementReviewProjection,all:List<StatementReviewProjection>,row:StatementRow,aliases:Map<String,String>,manual:ReviewedStatementDifference?,
    busy:Boolean,onActual:(String,String,String)->Unit,onRepayment:(EventEntity)->Unit,onAssociate:(String,String)->Unit,onAdd:(()->Unit)?,menu:@Composable ()->Unit) {
    val t=LocalYohaku.current
    val occupied=remember(all,row){all.flatMap{other->other.result.exact.filterNot{other.batch.id==p.batch.id&&it.rowId==row.row_id}.map{it.postingId}+
        other.decisions.filterNot{other.batch.id==p.batch.id&&it.saved.rowId==row.row_id}.map{it.saved.postingId}}.toSet()}
    val candidates=remember(s,p,row,occupied,aliases){p.file.rankedCandidates(row,s.reconciliationPostings(),s.accounts.first{it.id==p.batch.accountId}.openingDate,
        s.suggestStatementMerchant(row.summary,aliases)?.merchant?.name).filter{it.postingId !in occupied}}
    val pending=remember(s,p,row){s.statementPendingSettlements(p.file,row.direction)}
    val only=(candidates.map{PICK_POSTING+it.postingId}+pending.postings.map{PICK_PENDING+it.id}).singleOrNull()
    var selected by rememberSaveable(p.batch.id,row.row_id,manual?.saved){mutableStateOf(manual?.saved?.postingId?.takeIf{id->candidates.any{it.postingId==id}}?.let{PICK_POSTING+it}?:only)}
    var note by rememberSaveable(p.batch.id,row.row_id,manual?.saved){mutableStateOf(manual?.saved?.note.orEmpty())}
    var noteOpen by rememberSaveable(p.batch.id,row.row_id){mutableStateOf(false)}
    var limit by rememberSaveable(p.batch.id,row.row_id){mutableIntStateOf(5)}
    val knownPosted=row.posted_date?:row.date.takeIf{p.file.date_basis=="posted_date"}
    var posted by rememberSaveable(p.batch.id,row.row_id){mutableStateOf(knownPosted?:row.occurred_date?:row.date)}
    GuardFormChanges(selected,note,posted)
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    if(candidates.isEmpty()&&pending.postings.isEmpty()&&pending.repayments.isEmpty())YText(word("账本里没有可对应的记录","帳簿に対応する記録がありません"),14,Modifier.testTag("statement-no-candidate"),color=t.muted)
    // Records still waiting to be booked belong to the same question, so they share the list.
    YList(Modifier.testTag("statement-candidates")) {
        pending.postings.forEach{post->
            val event=s.visibleById.getValue(post.eventId)
            EntryChoiceRow(event.merchant.ifBlank{s.path(event.categoryId).ifBlank{entryKindName(EntryKind.valueOf(event.kind))}},
                listOfNotNull(word("待入账","未計上"),if(post.id==event.id+":fee")word("手续费","手数料")else null,md(post.date)).joinToString(" · "),
                Money(Currency.valueOf(post.currency),kotlin.math.abs(post.deltaMinor)).display(),selected==PICK_PENDING+post.id,{selected=PICK_PENDING+post.id},Modifier.testTag("statement-pending-${post.id}"))
        }
        candidates.take(limit).forEach{post->
            val days=kotlin.math.abs(p.file.dayDifference(row,post));val delta=row.settlement.amount.toBigDecimal()-post.amount
            EntryChoiceRow(post.displayMerchant(s),listOfNotNull(md(p.file.postingDate(post)),if(days!=0L)word("相差 $days 天","${days} 日差")else null,
                if(delta.signum()!=0)word("金额差 ","金額差 ")+receiptCurrencyText(delta.abs().toPlainString(),post.currency)else null).joinToString(" · "),
                receiptCurrencyText(post.amount.toPlainString(),post.currency),selected==PICK_POSTING+post.postingId,{selected=PICK_POSTING+post.postingId},Modifier.testTag("statement-candidate-${post.postingId}"))
        }
        pending.repayments.forEach{event->YListRow(event.merchant.ifBlank{entryKindName(EntryKind.REPAYMENT)},Modifier.testTag("statement-confirm-clearing-${event.id}"),
            value=s.accountMoney(event).display(),note=md(event.date)+" · "+word("还款，待补平台明细","返済・返済先の明細を追加"),onClick={onRepayment(event)})}
    }
    if(candidates.size>limit)YLink(word("另有 ${candidates.size-limit} 笔","ほかに ${candidates.size-limit} 件"),{limit+=20},Modifier.testTag("statement-more-candidates"))
    val chosen=candidates.find{PICK_POSTING+it.postingId==selected}
    val waiting=pending.postings.find{PICK_PENDING+it.id==selected}
    if(waiting!=null&&knownPosted==null)YDateFields(listOf(YDateField("posted",word("入账日 · 按消费日推算","計上日・利用日から推定"),posted)),dateOwner,{dateOwner=it},{_,value->posted=value})
    if(chosen!=null)YDisclosure(word("加备注","メモを追加"),noteOpen,{noteOpen=!noteOpen},summary=note,toggleTag="statement-note"){
        YField(word("备注","メモ"),note,{note=it},multiline=true,inputTag="statement-association-note")
    }
    YActionRow(menu) {
        onAdd?.let{YLink(word("都不是，补记","どれも違う・追加記録"),it,Modifier.testTag("statement-add-instead"))}
    }
    if(waiting!=null)SheetDock {
        YButton(word("按 ${md(posted)} 入账","${md(posted)} に計上"),{onActual(waiting.eventId,posted,waiting.id)},
            Modifier.fillMaxWidth().testTag("statement-confirm-actual-${waiting.eventId}"+if(waiting.id==waiting.eventId+":fee")"-fee"else""),primary=true,enabled=!busy)
    }else if(candidates.isNotEmpty())SheetDock {
        val differs=chosen!=null&&chosen.amount.compareTo(row.settlement.amount.toBigDecimal())!=0
        YButton(if(chosen==null)word("先选一笔","先に記録を選択")else if(differs)word("关联，保留差额","関連付け・差額を保持")else word("关联","関連付け"),
            {onAssociate(requireNotNull(chosen).postingId,note)},Modifier.fillMaxWidth().testTag("statement-preview-difference"),primary=true,enabled=!busy&&chosen!=null)
    }
}

@Composable internal fun StatementSupplementSheet(s:BookSnapshot,source:CountedStatement,row:StatementRow,vm:AppViewModel,aliases:Map<String,String>,
    onClose:()->Unit,onFindExisting:(()->Unit)?,onAdd:(StatementAction.Add)->Unit,onStart:(StatementSupplementSeed)->Unit,onFinancial:(StatementSupplementSeed,String)->Unit,previous:StatementAction.Add?,reservedBills:Set<String>) {
    val t=LocalYohaku.current
    val file=source.file
    val account=s.accounts.first{it.id==file.account_id}
    val debt=AccountType.valueOf(account.type).debt
    val known=remember(s,aliases,row){s.suggestStatementMerchant(row.summary,aliases)}
    val ordinary=if(row.direction=="out")EntryKind.EXPENSE else EntryKind.INCOME.takeUnless{debt}
    var kind by rememberSaveable(row.row_id){mutableStateOf(previous?.seed?.kind ?: ordinary?.takeIf{
        row.event_hint==it.name.lowercase()||row.event_hint==null&&s.statementCategorySuggestion(row,it,known?.merchant)!=null
    })}
    var original by rememberSaveable(row.row_id){mutableStateOf<String?>(null)}
    var debtAccount by rememberSaveable(row.row_id){mutableStateOf(account.id.takeIf{debt})}
    val knownOccurred=row.occurred_date?:row.date.takeIf{file.date_basis=="occurred_date"}
    val knownPosted=row.posted_date?:row.date.takeIf{file.date_basis=="posted_date"}
    var occurred by rememberSaveable(row.row_id){mutableStateOf(previous?.seed?.occurredDate?:knownOccurred?:knownPosted?:row.date)}
    var posted by rememberSaveable(row.row_id){mutableStateOf(previous?.seed?.postedDate?:knownPosted?:row.occurred_date?:row.date)}
    GuardFormChanges(kind,original,debtAccount,occurred,posted)
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val targets=remember(row.row_id){FormTargets()}
    val options=buildList<EntryKind> {
        if(row.direction=="out") {
            add(EntryKind.EXPENSE)
            if(account.type!=AccountType.LOAN.name)add(EntryKind.TRANSFER)
            if(!debt)add(EntryKind.REPAYMENT)
            if(account.type==AccountType.LOAN.name)add(EntryKind.BORROWING)
        }else {
            if(!debt){add(EntryKind.INCOME);add(EntryKind.TRANSFER);add(EntryKind.BORROWING)}
            else add(EntryKind.REPAYMENT)
            add(EntryKind.REFUND)
        }
    }
    @Composable fun Submit(label:String,tag:String,gaps:List<FormGap>,go:()->Unit)=SheetDock {
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            FormGapHint(gaps,targets)
            YButton(label,go,Modifier.fillMaxWidth().testTag(tag),primary=true,enabled=gaps.isEmpty())
        }
    }
    val posting=word("入账 ${md(posted)}","${md(posted)} 計上")
    YSheet(word("补记","追加記録"),onClose) {
        StatementLine(row)
        YSegments(options.map{it to entryKindName(it)},kind,{if(kind!=it){kind=it;original=null;debtAccount=account.id.takeIf{debt}}},Modifier.testTag("statement-supplement-kind"),"statement-supplement-kind")
        val chosen=kind
        if(chosen==null)YText(word("先选这笔是什么","この取引の種類を選んでください"),13,color=t.muted)
        else {
            YDateFields(listOf(YDateField("occurred",if(knownOccurred==null)word("消费日 · 推算","利用日・推定")else word("消费日","利用日"),occurred),
                YDateField("posted",if(knownPosted==null)word("入账日 · 推算","計上日・推定")else word("入账日","計上日"),posted)),owner,{owner=it},{i,date->if(i=="occurred")occurred=date else posted=date})
        }
        val choose=word("请选择","選択してください")
        when(chosen) {
            null->{}
            EntryKind.EXPENSE,EntryKind.INCOME->OrdinarySupplement(s,source,row,account,chosen,occurred,posted,known,previous,reservedBills,posting,targets,{label,tag,gaps,go->Submit(label,tag,gaps,go)},onAdd,{vm.openAccountPage(account.id,"rules")})
            EntryKind.REPAYMENT,EntryKind.BORROWING->{
                val debtLabel=if(chosen==EntryKind.REPAYMENT)word("还给","返済先")else word("借款账户","借入口座")
                YSelect(debtLabel,debtAccount,listOf(null to choose)+s.accounts.filter{it.active&&AccountType.valueOf(it.type).debt&&(chosen!=EntryKind.BORROWING||it.type==AccountType.LOAN.name)}.map{it.id as String? to it.name},{debtAccount=it},targets.at("debt"),columns=2)
                Submit(if(chosen==EntryKind.REPAYMENT)word("继续填写还款","返済の入力へ")else word("继续填写借入","借入の入力へ"),"statement-start-supplement",listOfNotNull(FormGap("debt",debtLabel).takeIf{debtAccount==null})){
                    onFinancial(StatementSupplementSeed(s.book.id,account.id,row,chosen,occurred,posted),requireNotNull(debtAccount))
                }
            }
            else->{
                if(chosen==EntryKind.REFUND)YSelect(word("原消费","元の支出"),original,listOf(null to choose)+s.visibleEvents.filter{it.kind==EntryKind.EXPENSE.name}.map{it.id as String? to (it.date+" · "+it.merchant+" · "+Money(Currency.valueOf(it.currency),it.amountMinor).display())},{original=it},targets.at("original"))
                Submit(if(chosen==EntryKind.REFUND)word("继续填写退款","返金の入力へ")else word("继续填写转账","振替の入力へ"),"statement-start-supplement",listOfNotNull(FormGap("original",word("原消费","元の支出")).takeIf{chosen==EntryKind.REFUND&&original==null})){
                    onStart(StatementSupplementSeed(s.book.id,account.id,row,chosen,occurred,posted,original))
                }
            }
        }
        onFindExisting?.let{YLink(word("查找已有记录","既存の記録を探す"),it,Modifier.testTag("statement-find-existing"))}
    }
}

/** An expense or income the page can preview itself. Suggestions fill the fields and say they are suggestions; saving is what confirms them. */
@Composable private fun OrdinarySupplement(s:BookSnapshot,source:CountedStatement,row:StatementRow,account:AccountEntity,kind:EntryKind,occurred:String,posted:String,known:StatementMerchant?,
    previous:StatementAction.Add?,reservedBills:Set<String>,posting:String,targets:FormTargets,submit:@Composable (String,String,List<FormGap>,()->Unit)->Unit,onAdd:(StatementAction.Add)->Unit,onRules:()->Unit) {
    val t=LocalYohaku.current
    val saved=previous?.takeIf{it.seed.kind==kind}
    val waiting=remember(s,row,kind,occurred,reservedBills){
        if(kind==EntryKind.EXPENSE)s.occurrencesForStatementRow(account.id,row,occurred).filterNot{it.id in reservedBills}else emptyList()
    }
    var selectedBill by rememberSaveable(row.row_id,kind){mutableStateOf(saved?.occurrence)}
    val bill=waiting.find{it.id==selectedBill}
    val offered=known?.merchant?.takeIf{kind==EntryKind.EXPENSE}
    val rule=bill?.let{b->s.recurrences.find{it.id==b.recurrenceId}}?.takeIf{it.merchant.isNotBlank()}
    var typedMerchant by rememberSaveable(row.row_id,kind){mutableStateOf(saved?.takeIf{it.merchantEdited}?.merchant)}
    val merchant=typedMerchant?:rule?.merchant?:offered?.name?:row.summary
    val suggestedCategory=remember(s,row,kind,offered){s.statementCategorySuggestion(row,kind,offered)}
    val suggestion=bill?.categoryId?.takeIf(s::categoryEnabled)?:suggestedCategory
    // A chosen category survives switching bills. A bill's own suggestion lasts only while it is selected.
    var chosenCategory by rememberSaveable(row.row_id,kind){mutableStateOf(saved?.takeIf{it.categoryChosen}?.category?.takeIf(s::categoryEnabled))}
    val category=chosenCategory?:suggestion
    val seed=StatementSupplementSeed(s.book.id,account.id,row,kind,occurred,posted,batchId=source.file.file_id)
    val baseRequired=s.book.currency!=account.currency && row.original?.currency!=s.book.currency
    var baseAmount by rememberSaveable(row.row_id){mutableStateOf(previous?.baseAmount.orEmpty())}
    val card=account.type=="CREDIT"&&kind==EntryKind.EXPENSE
    val stated=row.payment?.method?.uppercase()?.takeIf{it in setOf("SINGLE","INSTALLMENT","REVOLVING","BONUS","DEFERRED")}
    var method by rememberSaveable(row.row_id,kind){mutableStateOf(previous?.method?:stated)}
    var periods by rememberSaveable(row.row_id,kind){mutableStateOf((previous?.periods?:row.payment?.installment_count)?.toString().orEmpty())}
    var paymentMonth by rememberSaveable(row.row_id,kind){mutableStateOf(saved?.paymentMonth.orEmpty())}
    var fee by rememberSaveable(row.row_id,kind){mutableStateOf(saved?.fee.orEmpty())}
    GuardFormChanges(selectedBill,typedMerchant,chosenCategory,baseAmount,method,periods,paymentMonth,fee)
    val suggested=word("建议","候補")
    val linkedId=when {
        typedMerchant!=null->null
        rule!=null->rule.merchantId
        else->offered?.id
    }
    val suggestedMerchant=typedMerchant==null&&(rule!=null||offered!=null&&!known.confirmed)
    val occurrenceTag=Modifier.testTag("statement-supplement-occurrence")
    if(waiting.size==1){
        val candidate=waiting.single()
        YToggle(word("这是固定支出「${candidate.name}」${md(candidate.scheduledDate)}","固定費「${candidate.name}」${md(candidate.scheduledDate)} の支払い"),
            bill!=null,{selectedBill=if(it)candidate.id else null},occurrenceTag)
    }else if(waiting.isNotEmpty()){
        YSelect(word("关联固定支出","固定費に関連付け"),bill?.id,listOf(null to word("不关联","関連付けない"))+
            waiting.map{it.id as String? to (it.name+" · "+md(it.scheduledDate))},{selectedBill=it},occurrenceTag)
    }
    YField(word("商户","お店"),merchant,{typedMerchant=it},displayLabel=word("商户","お店")+if(suggestedMerchant)" · $suggested" else "",inputTag="statement-supplement-merchant")
    val categories=s.categories.filter{it.kind==kind.name}
    CategorySelectField(word("分类","カテゴリ")+if(chosenCategory==null&&suggestion!=null)" · $suggested" else "",categories,categories.filter{s.categoryEnabled(it.id)},category,{chosenCategory=it},targets.at("category").testTag("review-category"))
    // Only a card purchase has a payment method; a count belongs to instalments alone.
    val choice=method.takeIf{card}
    val payment=EntryDraft(kind=kind,accountId=account.id,date=occurred,cardPaymentChoice=choice,cardPaymentPeriods=periods,
        cardPaymentMonth=paymentMonth,cardPaymentFee=fee)
    val gap=s.cardPaymentGap(payment)
    if(card){
        YSelect(word("付款方式","支払方法"),method,listOf(null to cardPaymentLabel(null))+
            listOf("SINGLE","INSTALLMENT","REVOLVING","BONUS","DEFERRED").map{it as String? to cardPaymentLabel(it)},{method=it},targets.at("method").testTag("statement-supplement-method"))
        if(method=="SINGLE"){
            val single=source.singlePurchaseBill(row,account,occurred)
            single.input?.let{YText(word("本期扣款 ","今回の引落 ")+md(it.date)+" · "+Money(Currency.valueOf(account.currency),it.totalMinor).display(),12)}
            if(single.missing.isNotEmpty()){
                var details by rememberSaveable(row.row_id){mutableStateOf(false)}
                YDisclosure(word("扣款日和金额暂按预计","引落日と金額は見込み"),details,{details=!details},
                    toggleTag="statement-supplement-estimated"){
                    single.missing.forEach{(zh,ja)->YText(word(zh,ja),LocalYohaku.current.type.body)}
                }
            }
        }
        if(method=="INSTALLMENT")YField(word("分期次数","分割回数"),periods,{periods=it},targets.at("periods"),numeric=true)
        if(choice=="DEFERRED")Column(targets.at("month"),verticalArrangement=Arrangement.spacedBy(8.dp)){
            CardPaymentDetails(s,payment){paymentMonth=it.cardPaymentMonth;fee=it.cardPaymentFee}
        }
        if(gap==CardPaymentGap.BONUS_RULE||gap==CardPaymentGap.SINGLE_RULE)YLink(word("填写卡片设置","カード設定を入力"),onRules,Modifier.testTag("statement-supplement-rules"),arrow=true)
    }
    if(baseRequired)YField(word("折合 ${s.book.currency}","${s.book.currency} 換算額"),baseAmount,{baseAmount=it},targets.at("base"),numeric=true,inputTag="statement-supplement-base")
    submit(word("补记 · ","追加記録・")+posting,"review-add",buildList {
        if(category==null)add(FormGap("category",word("分类","カテゴリ")))
        if(gap==CardPaymentGap.PERIODS)add(FormGap("periods",word("分期次数","分割回数")))
        if(gap==CardPaymentGap.BONUS_RULE)add(FormGap("method",word("卡片的奖金月付款设置","カードのボーナス払い設定")))
        if(gap==CardPaymentGap.SINGLE_RULE)add(FormGap("method",word("卡片的账单日与扣款日","カードの締日と引落日")))
        if(gap==CardPaymentGap.MONTH)add(FormGap("month",word("付款月","支払月")))
        if(choice=="DEFERRED"&&fee.isNotBlank()&&fee.minorOrNull(Currency.valueOf(account.currency))==null)add(FormGap("month",word("有效的手续费","正しい手数料")))
        if(baseRequired&&baseAmount.minorOrNull(Currency.valueOf(s.book.currency))==null)add(FormGap("base",word("折合 ${s.book.currency}","${s.book.currency} 換算額")))
    }){
        onAdd(StatementAction.Add(seed,requireNotNull(category),if(baseRequired)baseAmount else "",choice,periods.toIntOrNull().takeIf{choice=="INSTALLMENT"},
            merchant=merchant.trim().ifBlank{row.summary},merchantId=linkedId,occurrence=bill?.id,merchantEdited=typedMerchant!=null,categoryChosen=chosenCategory!=null,
            paymentMonth=paymentMonth.takeIf{choice=="DEFERRED"}.orEmpty(),fee=fee.takeIf{choice=="DEFERRED"}.orEmpty()))
    }
}

@Composable internal fun StatementFundingSource(s:BookSnapshot,seed:StatementSupplementSeed) {
    FinancialReviewSection(s.accounts.first{it.id==seed.accountId}.name+" · "+word("明细","明細")) {
        StatementLine(seed.row)
        RecordFacts(listOf(word("消费日","利用日") to seed.occurredDate,word("入账日","計上日") to seed.postedDate))
    }
}

@Composable internal fun StatementBillChooser(s:BookSnapshot,p:StatementReviewProjection,graph:FinancialGraph?,onClose:()->Unit,onSelect:(String)->Unit,onManage:()->Unit) {
    val account=s.accounts.first{it.id==p.file.account_id}
    val plans=graph?.plans?.filter{it.accountId==account.id}?.map{it.id}.orEmpty().toSet()
    val bills=graph?.bills?.filter{it.active&&it.planId in plans}.orEmpty().sortedBy{it.date}
    val debt=AccountType.valueOf(account.type).debt
    YSheet(word("对应哪期账单","対応する請求"),onClose) {
        StatementInfoFacts(requireNotNull(p.file.statement_info),showTitle=false)
        if(bills.isEmpty())YEmpty(word("还没有可对应的账单","対応できる請求がありません"),if(debt)onManage else null,word("去建立账单","請求を作成"))
        else YList{bills.forEach{bill->YListRow(word("${md(bill.date)} 扣款 · 第 ${bill.number} 期","${md(bill.date)} 引落・第 ${bill.number} 回"),Modifier.testTag("statement-bill-${bill.id}"),
            value=Money(Currency.valueOf(account.currency),bill.totalMinor).display(),onClick={onSelect(bill.id)})}}
        if(debt&&bills.isNotEmpty())YLink(word("管理账单","請求を管理"),onManage)
    }
}

@Composable internal fun eventHintLabel(hint:String)=when(hint){"expense"->word("消费","支出");"income"->word("收入","収入");"transfer"->word("转账","振替");"repayment"->word("还款","返済");"refund"->word("退款","返金");else->word("借入","借入")}

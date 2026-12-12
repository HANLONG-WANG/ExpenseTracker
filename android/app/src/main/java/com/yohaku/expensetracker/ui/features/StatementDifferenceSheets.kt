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
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.domain.reconcile.rankedCandidates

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

@Composable internal fun StatementDifferenceSheet(s:BookSnapshot,p:StatementReviewProjection,all:List<StatementReviewProjection>,row:StatementRow,
    vm:AppViewModel,onClose:()->Unit,onActual:(String,String,String)->Unit,onRepayment:(EventEntity)->Unit,onUnlink:()->Unit,onAdd:(()->Unit)?=null,onCloud:(()->Unit)?=null) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val manual=p.decisions.find{it.saved.rowId==row.row_id}
    val occupied=all.flatMap{other->other.result.exact.filterNot{other.batch.id==p.batch.id&&it.rowId==row.row_id}.map{it.postingId}+
        other.decisions.filterNot{other.batch.id==p.batch.id&&it.saved.rowId==row.row_id}.map{it.saved.postingId}}.toSet()
    val candidates=p.file.rankedCandidates(row,s.reconciliationPostings(),s.accounts.first{it.id==p.batch.accountId}.openingDate).filter{it.postingId !in occupied}
    var selected by rememberSaveable(p.batch.id,row.row_id,manual?.saved){mutableStateOf(manual?.saved?.postingId?.takeIf{id->candidates.any{it.postingId==id}})}
    var note by rememberSaveable(p.batch.id,row.row_id,manual?.saved){mutableStateOf(manual?.saved?.note.orEmpty())}
    var review by remember(p.batch.id,row.row_id){mutableStateOf<StatementDifferenceReview?>(null)}
    var trial by remember(p.batch.id,row.row_id){mutableStateOf<StatementActionReview?>(null)}
    val knownPosted=row.posted_date?:row.date.takeIf{p.file.date_basis=="posted_date"}
    var posted by rememberSaveable(p.batch.id,row.row_id){mutableStateOf(knownPosted?:row.occurred_date?:row.date)}
    var confirmedDate by rememberSaveable(p.batch.id,row.row_id){mutableStateOf(knownPosted!=null)}
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    YSheet(if(manual!=null)word("查看关联","関連を確認")else word("选择对应记录","対応する記録を選ぶ"),{if(!busy)onClose()},showCaption=false) {
        if(manual?.active==false)ReviewWarning(word("原关联已失效：账本记录在关联后被修改过","記録が関連付け後に変更されたため、元の関連は無効です"))
        ThemeAuditPanel(word("外部流水","外部明細"),caption=rowRef(p.file,row)) {
            RecordFacts(listOf(word("日期","日付") to row.date,word("方向","方向") to if(row.direction=="in")word("流入","入金")else word("流出","出金"),
                (if(s.accounts.first{it.id==p.batch.accountId}.type=="BANK")word("入账金额","計上額")else word("金额","金額")) to (receiptCurrencyText(row.settlement.amount,row.settlement.currency))))
            YText(row.summary,12)
            row.original?.let{YText(word("原币辅助资料：","元通貨の補足：")+receiptCurrencyText(it.amount,it.currency),11,color=LocalYohaku.current.muted)}
            row.fees?.let{YText(word("文件手续费（辅助）：","明細手数料（補足）：")+receiptCurrencyText(it.amount,it.currency),11,color=LocalYohaku.current.muted)}
            row.exchange_rate?.let{YText(word("文件汇率（辅助）：","明細レート（補足）：")+it,11,color=LocalYohaku.current.muted)}
            row.note?.let{YText(it,11,color=LocalYohaku.current.muted)}
            row.event_hint?.let{hint->
                YText(word("转换辅助类型：","変換の補助種別：")+eventHintLabel(hint),11,color=LocalYohaku.current.muted)
            }
        }
        val question=word("核对这行差额","この明細行の差額を照合")+" · "+row.date+" · "+row.summary+" · "+receiptCurrencyText(row.settlement.amount,row.settlement.currency)
        StatementEvidenceLink(vm,p.evidenceTarget(question,row.row_id),onOpen=onClose)
        if(manual!=null) {
            ReviewComparison(rowFacts(p.file,row,separator="\n"),postingFacts(p.file,manual.original,s,separator="\n"))
            RecordFacts(listOf(word("原决定依据","旧判断の根拠") to "${manual.original.postedDate} · ${manual.original.currency} ${manual.original.amount}",
                word("当前依据","現在の根拠") to (manual.current?.let{"${it.postedDate} · ${it.currency} ${it.amount}"}?:word("已不存在","存在しません"))))
            if(manual.saved.note.isNotBlank())YText(manual.saved.note,12)
            YButton(word("解除关联","関連を解除"),onUnlink,Modifier.testTag("statement-unlink"),enabled=!busy)
        }
        val currentReview=review
        if(currentReview!=null) {
            ThemeAuditPanel(reviewAssociationLabel(row.settlement.amount,currentReview.posting.amount),caption=word("对照","照合")) {
                val posting=currentReview.posting
                ReviewComparison(rowFacts(p.file,row,separator="\n"),postingFacts(p.file,posting,s,separator="\n"))
                RecordFacts(listOf(word("记账实际金额","記録の実金額") to receiptCurrencyText(posting.amount,posting.currency),
                    word("记账入账日","記録の計上日") to posting.postedDate,word("记账发生日","記録の利用日") to posting.occurredDate))
                trial?.let{DeclarationImpact(it.affectedDeclarations,s);ReviewImpactPanel(it.impact)}
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    YButton(word("确认关联","関連付けを確定"),{vm.execute(onSuccess=onClose){if(!vm.repository.commitStatementActions(requireNotNull(trial))){
                        val action=StatementAction.Associate(row.row_id,currentReview.posting.postingId,note)
                        trial=vm.repository.previewStatementActions(s.book.id,p.batch.id,listOf(action))
                        error("资料已变化，请重新核对预览 / 資料が変わりました。プレビューを再確認してください")
                    };vm.haptic(Haptic.Done)}},Modifier.testTag("statement-confirm-difference"),primary=true,enabled=!busy)
                    YButton(word("返回选择","候補に戻る"),{review=null},enabled=!busy)
                }
            }
        }else if(candidates.isNotEmpty()) {
            YSelect(word("账本里的候选记录","帳簿の候補記録"),selected,listOf(null to word("请选择","選択してください"))+candidates.map{post->post.postingId as String? to
                postingFacts(p.file,post,s)},{selected=it},Modifier.testTag("statement-posting-candidate"))
            YField(word("差异说明","差異のメモ"),note,{note=it},multiline=true)
            YButton(word("预览关联","関連付けを確認"),{var r:StatementDifferenceReview?=null;vm.execute(onSuccess={review=r}){r=vm.repository.previewStatementDifference(s.book.id,p.batch.id,row.row_id,selected!!,note)
                trial=vm.repository.previewStatementActions(s.book.id,p.batch.id,listOf(StatementAction.Associate(row.row_id,selected!!,note)))}},Modifier.fillMaxWidth().testTag("statement-preview-difference"),primary=true,enabled=!busy&&selected!=null)
        }
        if(review==null)YActionRow {
            onAdd?.let{YLink(word("另行补记","別の記録として追加"),it)}
            onCloud?.let{YLink(word("另发云端办理","別のクラウド手続きを依頼"),it)}
        }
        val (pending,pendingRepayments)=s.statementPendingSettlements(p.file,row.direction)
        if(pending.isNotEmpty()||pendingRepayments.isNotEmpty()) {
            ThemeSection(word("预计资金端，实际入账待确认","見込みの資金側・実計上未確認"),"ACTUAL SETTLEMENT")
            if(knownPosted==null) {
                YText(word("原件缺少入账日，建议沿用发生日。请核实实际入账日。","原本に計上日がないため、利用日を候補として表示しています。実際の計上日をご確認ください。"),12,color=LocalYohaku.current.warm)
                YDateFields(listOf(YDateField("posted",word("实际入账日（建议）","実計上日（候補）"),posted)),dateOwner,{dateOwner=it},{_,value->posted=value})
                YToggle(word("已确认实际入账日","実計上日を確認済み"),confirmedDate,{confirmedDate=it})
            }
            pendingRepayments.forEach{event->YButton(word("查看原还款，补充平台明细","元の返済記録に明細を追加"),{onRepayment(event)},Modifier.testTag("statement-confirm-clearing-${event.id}"),enabled=!busy)}
            pending.forEach { post->
                val event=s.visibleEvents.first{it.id==post.eventId}
                val fee=post.id==event.id+":fee"
                YText(post.date+" · "+event.merchant+" · "+(if(fee)word("独立手续费","別途手数料")else word("尚未确认实际","実計上未確認"))+" · "+receiptCurrencyText(Money(Currency.valueOf(post.currency),kotlin.math.abs(post.deltaMinor)).decimal.toPlainString(),post.currency),12)
                YButton(word("进入原记录，预览实际确认","元記録で実計上を確認"),{onActual(event.id,posted,post.id)},Modifier.testTag("statement-confirm-actual-${event.id}"+if(fee)"-fee"else""),enabled=!busy&&confirmedDate)
            }
        }
    }
}

@Composable internal fun StatementSupplementSheet(s:BookSnapshot,file:StatementFile,row:StatementRow,vm:AppViewModel,
    onClose:()->Unit,onFindExisting:(()->Unit)?,onAdd:(StatementAction.Add)->Unit,onStart:(StatementSupplementSeed)->Unit,onFinancial:(StatementSupplementSeed,String)->Unit) {
    val account=s.accounts.first{it.id==file.account_id}
    val debt=AccountType.valueOf(account.type).debt
    val ordinary=if(row.direction=="out")EntryKind.EXPENSE else EntryKind.INCOME.takeUnless{debt}
    var kind by rememberSaveable(row.row_id){mutableStateOf(ordinary?.takeIf{
        row.event_hint==it.name.lowercase()||row.event_hint==null&&s.statementCategorySuggestion(row,it)!=null
    }?.name)}
    var original by rememberSaveable(row.row_id){mutableStateOf<String?>(null)}
    var debtAccount by rememberSaveable(row.row_id){mutableStateOf(account.id.takeIf{debt})}
    val knownOccurred=row.occurred_date?:row.date.takeIf{file.date_basis=="occurred_date"}
    val knownPosted=row.posted_date?:row.date.takeIf{file.date_basis=="posted_date"}
    var occurred by rememberSaveable(row.row_id){mutableStateOf(knownOccurred?:knownPosted?:row.date)}
    var posted by rememberSaveable(row.row_id){mutableStateOf(knownPosted?:row.occurred_date?:row.date)}
    var dateConfirmed by rememberSaveable(row.row_id){mutableStateOf(knownOccurred!=null&&knownPosted!=null)}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val options=buildList<Pair<String?,String>> {
        add(null to word("请选择类型","種類を選択"))
        if(row.direction=="out") {
            add(EntryKind.EXPENSE.name to word("消费支出","消費支出"))
            if(account.type!=AccountType.LOAN.name)add(EntryKind.TRANSFER.name to word("账户转账 / 换汇","口座振替・両替"))
            if(!debt)add(EntryKind.REPAYMENT.name to word("偿还信用卡 / 借款","カード・借入返済"))
            if(account.type==AccountType.LOAN.name)add(EntryKind.BORROWING.name to word("借入，非收入","借入・収入ではありません"))
        }else {
            if(!debt){add(EntryKind.BORROWING.name to word("借入到账","借入金の入金"));add(EntryKind.INCOME.name to word("实际收入","実際の収入"));add(EntryKind.TRANSFER.name to word("账户转账 / 换汇","口座振替・両替"))}
            if(debt)add(EntryKind.REPAYMENT.name to word("偿还信用卡 / 借款","カード・借入返済"))
            add(EntryKind.REFUND.name to word("原消费的退款","元購入の返金"))
        }
    }
    YSheet(word("补记","追加記録"),onClose,showCaption=false) {
        YText(row.date+" · "+receiptCurrencyText(row.settlement.amount,row.settlement.currency)+" · "+row.summary,13)
        YSelect(word("补记类型","記録の種類"),kind,options,{if(kind!=it){kind=it;original=null;debtAccount=account.id.takeIf{debt}}},Modifier.testTag("statement-supplement-kind"))
        if(kind!=null){
            YDateFields(listOf(YDateField("occurred",if(knownOccurred==null)word("交易发生日（建议）","利用日（候補）")else word("交易发生日","利用日"),occurred),
                YDateField("posted",if(knownPosted==null)word("实际入账日（建议）","実計上日（候補）")else word("实际入账日","実計上日"),posted)),owner,{owner=it},{i,date->if(i=="occurred")occurred=date else posted=date})
            if(knownOccurred==null||knownPosted==null) {
                YText(if(knownPosted==null)word("原件只有消费日，入账日先按同一天填写，请核实。","原本には利用日のみのため、計上日も同じ日で仮入力しています。ご確認ください。")
                    else word("原件只有入账日，消费日先按同一天填写，请核实。","原本には計上日のみのため、利用日も同じ日で仮入力しています。ご確認ください。"),11,color=LocalYohaku.current.warm)
                YToggle(word("已核对缺少的日期","不足している日付を確認済み"),dateConfirmed,{dateConfirmed=it})
            }
        }
        val ordinaryEntry=kind in setOf("EXPENSE","INCOME")
        var deferredSeed:StatementSupplementSeed?=null
        if(ordinaryEntry) {
            val entryKind=EntryKind.valueOf(requireNotNull(kind))
            val suggestion=s.statementCategorySuggestion(row,entryKind)
            var category by rememberSaveable(row.row_id,kind){mutableStateOf(suggestion)}
            val seed=StatementSupplementSeed(s.book.id,account.id,row,entryKind,occurred,posted,batchId=file.file_id)
            val baseRequired=s.book.currency!=account.currency && row.original?.currency!=s.book.currency
            var baseAmount by rememberSaveable(row.row_id){mutableStateOf("")}
            val card=account.type=="CREDIT"&&entryKind==EntryKind.EXPENSE
            val stated=row.payment?.method?.uppercase()?.takeIf{it in setOf("SINGLE","INSTALLMENT","REVOLVING","BONUS","DEFERRED")}
            var method by rememberSaveable(row.row_id,kind){mutableStateOf(stated)}
            var periods by rememberSaveable(row.row_id,kind){mutableStateOf(row.payment?.installment_count?.toString().orEmpty())}
            if(card){
                YSelect(word("本次付款方式","今回の支払方法"),method,listOf(null to cardPaymentLabel(null))+
                    listOf("SINGLE","INSTALLMENT","REVOLVING","BONUS","DEFERRED").map{it as String? to cardPaymentLabel(it)},{method=it})
                if(method=="SINGLE"){
                    val bill=file.singlePurchaseBill(row,account,occurred)
                    bill.input?.let{YText(word("采用原件应付","原本の請求額を使用")+" · "+it.date+" · "+Money(Currency.valueOf(account.currency),it.totalMinor).display(),12)}
                    if(bill.missing.isNotEmpty()){
                        val gaps=bill.missing.map{if(s.book.language=="ja")it.second else it.first}
                        YText(gaps.joinToString(""){it.removeSuffix("。")+"。"}+word("暂按预测处理。","今回は見込みとして記録します。"),13)
                    }
                }
                if(method=="INSTALLMENT")YField(word("分期次数","分割回数"),periods,{periods=it},numeric=true)
            }
            if(row.event_hint!=null)YText(word("云端推测类型","クラウドによる種別の推定")+" · "+eventHintLabel(row.event_hint),11)
            suggestion?.let{id->YText(word("历史同名商户建议","同名店舗の履歴による提案")+" · "+s.categories.first{it.id==id}.name,11)}
            val categories=s.categories.filter{it.kind==entryKind.name}
            CategorySelectField(word("记账分类","記録のカテゴリ"),categories,categories.filter{s.categoryEnabled(it.id)},
                category,{category=it},Modifier.testTag("review-category"))
            if(category!=null)YLink(word("清除分类选择","カテゴリの選択を解除"),{category=null})
            if(baseRequired)YField(word("本位币金额","基準通貨額")+" · "+s.book.currency,baseAmount,{baseAmount=it},numeric=true)
            YButton(word("预览补记","追加記録を確認"),{onAdd(StatementAction.Add(seed,requireNotNull(category),baseAmount,method,periods.toIntOrNull()))},
                Modifier.fillMaxWidth().testTag("review-add"),primary=true,enabled=dateConfirmed&&category!=null&&(!baseRequired||baseAmount.isNotBlank())&&
                    method!="DEFERRED"&&(method!="INSTALLMENT"||(periods.toIntOrNull()?:0)>0))
            if(method=="DEFERRED")deferredSeed=seed
        }else if(kind==EntryKind.REPAYMENT.name||kind==EntryKind.BORROWING.name) {
            YSelect(word("债务账户","債務口座"),debtAccount,listOf(null to word("请选择","選択してください"))+s.accounts.filter{it.active&&AccountType.valueOf(it.type).debt&&(kind!=EntryKind.BORROWING.name||it.type==AccountType.LOAN.name)}.map{it.id as String? to it.name},{debtAccount=it},columns=2)
            YButton(word("打开正式金融表单","正式な金融フォームを開く"),{onFinancial(StatementSupplementSeed(s.book.id,account.id,row,EntryKind.valueOf(kind!!),occurred,posted),debtAccount!!)},Modifier.testTag("statement-start-supplement"),primary=true,enabled=debtAccount!=null&&dateConfirmed)
        }else if(kind!=null) {
            if(kind==EntryKind.REFUND.name)YSelect(word("关联原消费","元の支出と関連付け"),original,listOf(null to word("请选择","選択してください"))+s.visibleEvents.filter{it.kind==EntryKind.EXPENSE.name}.map{it.id as String? to (it.date+" · "+it.merchant+" · "+Money(Currency.valueOf(it.currency),it.amountMinor).display())},{original=it})
            YButton(word("打开普通记账表单","通常の記録フォームを開く"),{onStart(StatementSupplementSeed(s.book.id,account.id,row,EntryKind.valueOf(kind!!),occurred,posted,original))},Modifier.testTag("statement-start-supplement"),primary=true,enabled=dateConfirmed&&(kind!=EntryKind.REFUND.name||original!=null))
        }
        if(ordinaryEntry||onFindExisting!=null)YActionRow {
            deferredSeed?.let{seed->YLink(word("打开原表单填写指定月和费用","通常フォームで指定月と手数料を入力"),{onStart(seed)})}
            if(ordinaryEntry)YLink(word("暂留这行","この行を保留"),onClose)
            onFindExisting?.let{YLink(word("查找已有记账","既存の記録を探す"),it)}
        }
    }
}

@Composable internal fun StatementFundingSource(s:BookSnapshot,seed:StatementSupplementSeed) {
    val row=seed.row
    FinancialReviewSection(s.accounts.first{it.id==seed.accountId}.name+" · "+word("原流水","元明細")) {
        YText(row.summary,13)
        RecordFacts(listOf(word("发生日 / 入账日","利用日・計上日") to (seed.occurredDate+" / "+seed.postedDate),
            (if(s.accounts.first{it.id==seed.accountId}.type=="BANK")word("入账金额","計上額")else word("金额","金額")) to receiptCurrencyText(row.settlement.amount,row.settlement.currency))+
            listOfNotNull(row.original?.let{word("原币金额","元通貨額") to receiptCurrencyText(it.amount,it.currency)}))
        YText(word("来源行","元の行")+" · "+(row.source_ref?:row.row_id),11)
    }
}

@Composable internal fun StatementBillChooser(s:BookSnapshot,p:StatementReviewProjection,graph:FinancialGraph?,onClose:()->Unit,onSelect:(String)->Unit,onManage:()->Unit) {
    val account=s.accounts.first{it.id==p.file.account_id}
    val info=p.file.statement_info!!
    val plans=graph?.plans?.filter{it.accountId==account.id}?.map{it.id}.orEmpty().toSet()
    val bills=graph?.bills?.filter{it.active&&it.planId in plans}.orEmpty()
    YSheet(word("选择账单补充资料的目标","請求補足資料の対象を選択"),onClose) {
        StatementInfoFacts(info)
        if(bills.isEmpty())YEmpty(word("还没有可对应的账单，请先在金融账户中建立。","対応できる請求がありません。先に金融口座で作成してください。"))
        bills.forEach { bill->YButton(bill.date+" · "+Money(Currency.valueOf(account.currency),bill.totalMinor).display(),{onSelect(bill.id)},Modifier.testTag("statement-bill-${bill.id}"),haptic=Haptic.Select) }
        if(AccountType.valueOf(account.type).debt)YLink(word("打开金融账户管理","金融口座の管理を開く"),onManage)
    }
}

@Composable internal fun eventHintLabel(hint:String)=when(hint){"expense"->word("消费","支出");"income"->word("收入","収入");"transfer"->word("转账","振替");"repayment"->word("还款","返済");"refund"->word("退款","返金");else->word("借入","借入")}

package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.domain.finance.JapaneseBankCalendar
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth

@Composable internal fun requestTerm(code:String)=when(code){
    "period"->word("本期全部账单","この期間のすべての請求")
    "selected"->word("只含选中的账单","選んだ請求のみ")
    "gross"->word("本期应付总额","今回の請求総額")
    "remaining"->word("扣掉已还后的剩余","返済分を引いた残り")
    "confirmed"->word("已确定","確定")
    "provisional"->word("暂定","暫定")
    "unspecified"->word("平台没说明","記載なし")
    else->word("还没说明","未確認")
}

@Composable internal fun FinancialRequestSheet(s:BookSnapshot,f:FinancialGraph,vm:AppViewModel,
    account:AccountEntity,month:String,batchId:String?,onClose:()->Unit,onBill:((String)->Unit)?=null){
    val today by vm.today.collectAsStateWithLifecycle()
    val all=balanceReviewProjections()
    val id=requestId(s.book.id,account.id,month,account.currency)
    val history=f.requests.filter{it.requestId==id}.sortedByDescending{it.version}
    val current=history.firstOrNull()
    val sources=all.filter{p->val info=p.file.statement_info
        p.file.account_id==account.id&&info?.scope=="whole_period"&&p.file.closingMonth(s.cardRules)==month}
    val source=if(batchId!=null)all.find{it.batch.id==batchId} else if(current!=null)all.find{it.batch.id==current.sourceBatchId} else sources.lastOrNull()
    val info=source?.file?.statement_info
    val currency=Currency.valueOf(account.currency)
    val composition=remember(s,f,all,today,month){s.periodComposition(f,account.id,YearMonth.parse(month),today,all.map{it.batch})}
    val seed=remember(current,source,composition){
        val prior=current?.input()
        val same=prior!=null&&prior.sourceBatchId==source?.batch?.id
        if(same)requireNotNull(prior) else FinancialRequestInput(id,account.id,month,account.currency,current?.version?:0,
            info?.payment_date?:prior?.paymentDate?:composition.bills.map{it.bill.date}.distinct().singleOrNull().orEmpty(),
            prior?.paymentAccountId?:composition.bills.map{it.cashAccountId}.distinct().singleOrNull(),
            if(info?.payment_date!=null)"platform"else "schedule",info?.total?.takeIf{it.currency==account.currency}?.let{Money.parse(it.amount,currency).minor},
            info?.status?:"unspecified",info?.amount_basis?:"unknown",info?.amount_as_of,
            if(info?.scope=="whole_period")"period"else "unknown",emptyList(),sourceBatchId=source?.batch?.id)
    }
    var v by remember(seed){mutableStateOf(seed)}
    var editing by remember(id){mutableStateOf(false)}
    var explain by remember(id){mutableStateOf<String?>(null)}
    val targets=remember(id){FormTargets()}
    LaunchedEffect(editing,explain){explain?.let{if(editing){withFrameNanos{};targets.show(it);explain=null}}}
    val seedAmount=seed.amountMinor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty()
    var raw by remember(seed){mutableStateOf(seedAmount)}
    var review by remember(seed){mutableStateOf<RequestReview?>(null)}
    var drill by remember(id){mutableStateOf<String?>(null)}
    val detail=remember(s,f,v,today,all,editing){s.requestDetail(f,v,today,all,current?.takeIf{!editing&&it.input()==v})}
    val pending=detail.pendingRows
    val blank=v.sourceBatchId==null&&raw.isBlank()
    val confirmable=if(!blank&&v.status=="provisional")emptyList()else composition.bills.filter{!it.bill.confirmed&&it.bill.id in detail.verifiedBills&&(v.coverage=="period"||it.bill.id in v.billIds)}
    val contents=androidx.compose.runtime.saveable.rememberSaveable(id){mutableStateOf(false)}
    fun process(key:String){
        if(source==null)return
        onClose()
        if(key in source.result.ledgerOnly){
            val cycle=statementCycles(account,s.cardRules).takeWhile{YearMonth.from(it.start)<=YearMonth.parse(month)}
                .singleOrNull{it.closingMonth.toString()==month}
            vm.openStatementPeriod(StatementPeriodTarget(s.book.id,account.id,cycle?.start?.toString(),cycle?.end?.toString(),key))
        }else{
            val index=key.takeIf{it.startsWith("component:")}?.substringAfter(':')?.toIntOrNull()
            vm.openStatementBatch(source.batch.id,vm.statementPeriod.value,CommandStatementSource(source.batch.id,key.takeIf{index==null},index,true))
        }
    }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val periodName=periodDisplayName(info?.closing_date,v.paymentDate,month)
    val title=if(LocalYohaku.current.id=="journal")periodName.replace(" · ","\n").replace("・","\n")else periodName
    val amount={n:Long?->n?.let{Money(currency,it).display()}?:"—"}
    val currentReview=review
    val changed=v!=seed||raw!=seedAmount
    GuardUnsavedChanges(changed)
    var abandoning by remember(id){mutableStateOf(false)}
    fun reset(){v=seed;raw=seedAmount;editing=false}
    fun close(){when{
        review!=null->{review=null;if(!editing)reset()}
        editing->if(changed)abandoning=true else editing=false
        drill!=null->drill=null
        else->onClose()
    }}
    if(abandoning)YSheet(word("放弃修改？","変更を破棄しますか？"),{abandoning=false},danger=true) {
        YText(word("刚才填的内容不会保存。","入力した内容は保存されません。"),LocalYohaku.current.type.body)
        YButton(word("放弃修改","変更を破棄"),{abandoning=false;reset()},Modifier.testTag("request-abandon"),primary=true,danger=true)
    }
    var paying by androidx.compose.runtime.saveable.rememberSaveable(id){mutableStateOf(false)}
    val opening=remember(account,source,f,v.paymentDate){if(account.type=="CREDIT")openingCheck(account,source,f,v.paymentDate)else null}
    var correctingOpening by remember(id){mutableStateOf(false)}
    if(correctingOpening&&opening!=null){OpeningCorrectionSheet(s,f,opening,vm){correctingOpening=false};return}
    var recorded by remember(id){mutableStateOf<String?>(null)}
    recorded?.let{FinancialRepaymentEditor(s,account,f,vm,{recorded=null},RepaymentAnchor.Event(it));return}
    if(paying){
        FinancialRepaymentEditor(s,account,f,vm,{paying=false},RepaymentAnchor.Period(id,composition.bills.map{it.bill.id}.sorted(),v.paymentDate.takeIf{it.isNotBlank()},v.paymentAccountId))
        return
    }
    fun preview(input:FinancialRequestInput){vm.execute{review=vm.repository.previewRequest(s.book.id,input);v=input}}
    YSheet(if(currentReview!=null)word("确认修改","変更を確認")else if(editing)word("修改本期扣款信息","今回の引落情報を修正")else title,{close()}) {
        val t=LocalYohaku.current
        YText(account.name,t.type.body,color=t.muted)
        if(currentReview!=null){
            RequestReviewFacts(s,f,vm,currentReview,current,detail,composition.bills,today)
            SheetDock{YButton(word("保存","保存"),{vm.execute(onSuccess={review=null;editing=false}){vm.repository.commitRequest(currentReview)}},
                Modifier.fillMaxWidth().testTag("request-confirm"),primary=true,enabled=!busy)}
        }else if(editing) {
            RequestForm(s,vm,info,composition,detail,confirmable,v,{v=it},raw,{raw=it},currency,today,targets,contents)
            val printedAsOf=info?.amount_as_of?.takeIf{v.sourceBatchId!=null}
            val changedSourceTime=printedAsOf!=null&&v.asOf!=printedAsOf
            SheetDock{Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                // Beside the button it blocks, so the reason is never out of sight.
                if(changedSourceTime){
                    YText(word("时点和官方明细不同","日時が公式明細と異なります"),t.type.body,color=t.warm)
                    Row(horizontalArrangement=Arrangement.spacedBy(18.dp)) {
                        YLink(word("恢复","元に戻す"),{v=v.reviseScope(asOf=printedAsOf)},Modifier.testTag("request-time-restore"))
                        YLink(word("改用手动金额","手入力の金額に切り替える"),{v=v.detached()},Modifier.testTag("request-time-manual"))
                    }
                }
                val gaps=buildList {
                    if(v.paymentDate.isBlank())add(FormGap("date",word("扣款日","引落日")))
                    if(v.sourceBatchId==null&&!blank&&raw.minorOrNull(currency)==null)add(FormGap("amount",word("有效的平台金额","返済先の正しい金額")))
                    if(!blank&&v.reflected.isNotEmpty()&&v.asOf==null)add(FormGap("time",word("算到什么时候","いつ時点か")))
                    if(v.coverage=="selected"&&v.billIds.isEmpty())add(FormGap("contents",word("包含哪些账单","含まれる請求")))
                }
                FormGapHint(gaps,targets){if(it=="contents")contents.value=true}
                YButton(word("预览","確認する"),{preview(v.asShown(raw.minorOrNull(currency),confirmable.map{it.bill.id}.toSet(),s.payingAccounts().map{it.id}.toSet()))},
                    Modifier.fillMaxWidth().testTag("request-preview"),primary=true,enabled=!busy&&!changedSourceTime&&gaps.isEmpty())
            }}
        }else {
            Column(Modifier.fillMaxWidth().testTag("request-status"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                RequestVerification(currency,v.amountMinor,detail.comparableMinor,detail.totalsMatch,detail.detailsVerified,pending.size)
                val ledger=detail.comparableMinor?:detail.localMinor
                ReviewComparison(outlookAmount(currency.name,ledger,composition.bills.any{!it.bill.confirmed&&it.bill.id !in detail.verifiedBills}),
                    v.amountMinor?.let{outlookAmount(currency.name,it,v.status=="provisional")}?:word("没给","記載なし"),word("账本","帳簿"),word("平台","返済先")+if(v.basis=="unknown"||v.amountMinor==null)"" else " · "+requestTerm(v.basis))
                val platform=v.amountMinor
                if(source!=null&&source.batch.id==v.sourceBatchId&&platform!=null&&detail.comparableMinor!=null&&!detail.totalsMatch&&v.paymentDate.isNotBlank()) {
                    val difference=remember(s,f,source,v,detail){s.periodDifference(f,source,v.paymentDate,platform,detail.comparableMinor)}
                    PeriodDifferenceParts(difference,currency)
                }
            }
            RequestTodo(s,v,detail,composition,source,opening,amount,busy,{preview(v.reviseScope(basis="gross"))},
                {target->if(v.basis=="unknown"&&target=="time")v=v.reviseScope(basis="remaining");explain=target;editing=true},
                {correctingOpening=true},{process(it)},{target->onClose();vm.openStatementConversion(target)},{batch->onClose();vm.openStatementBatch(batch)},
                {row->if(onBill!=null)onBill(row.bill.id)else{onClose();vm.openAccountPage(account.id,"rules","plans/${row.plan.id}/${row.bill.id}")}})
            RequestBankPanel(s,f,vm,v,detail,current,today,amount)
            val ids=composition.bills.map{it.bill.id}.toSet()
            val payments=s.recordedPeriodPayments(account.id,ids,id,v.paymentDate,v.paymentAccountId)
            val remaining=composition.bills.map{it.outstanding.knownTotalMinor}.knownTotal()
                ?.takeIf{composition.bills.isNotEmpty()}
            if(payments.isNotEmpty())ThemeAuditPanel(word("已记的扣款","記録済みの引落"),Modifier.testTag("request-recorded")){
                val allocated=s.allocatedPayments(ids)
                payments.forEach{e->
                    val bank=s.accounts.first{it.id==e.accountId}
                    val paid=s.accountMoney(e).display()
                    val applied=amount(allocated?.filter{it.eventId==e.id}?.sumOf{it.minor})
                    FinancialCompactRow(md(e.date)+" · "+bank.name,paid,if(applied==paid)"" else word("其中算到本期 ","うち今回分 ")+applied,"request-payment-${e.id}"){recorded=e.id}
                }
            }
            FinancialFullDetails("request-composition",word("金额构成","金額の内訳"),word("${composition.bills.size} 项账单","請求 ${composition.bills.size} 件")) {
                composition.bills.forEach{r->
                    val b=r.bill
                    val purchase=s.visibleById[r.plan.sourceEventId]?.date
                    val subtitle=listOfNotNull(purchase?.let{word("${md(it)} 消费","${md(it)} 利用")},word("第${b.number}期","第${b.number}回"),word("${md(b.date)} 扣款","${md(b.date)} 引落")).joinToString(" · ")
                    FinancialCompactRow(billDetailName(r.plan.name,r.plan.origin),amount(r.grossMinor()),subtitle,"request-bill-"+b.id){drill=if(drill==b.id)null else b.id}
                    if(drill==b.id){
                        Column(Modifier.testTag("request-bill-details")) {
                            RecordFacts(listOf(word("本金","元金") to amount(b.principalMinor),word("息费","利息・手数料") to amount(b.feeMinor)))
                        }
                        detail.source?.file?.let{file->
                            file.rows.filter{detail.rowBills[it.row_id]==b.id}.forEach{row->
                                YText(rowRef(file,row)+" · "+row.summary,t.type.label)
                            }
                        }
                        if(onBill!=null)YLink(word("打开这期账单","この回の請求を開く"),{onBill(b.id)},arrow=true)
                    }
                }
                RecordFacts(detail.adjustments.map{a->detail.adjustmentLabel(a) to signedMoney(currency,a.minor)}+
                    composition.refunds.groupBy{it.eventId}.map{(event,parts)->word("退款","返金")+" · "+s.visibleById[event]?.date?.let{md(it)}.orEmpty() to signedMoney(currency,parts.sumOf{it.minor})})
            }
            val waiting=if(source==null)emptyList()else pending.mapNotNull{key->
                val row=source.file.rows.find{it.row_id==key}
                val index=key.removePrefix("component:").toIntOrNull()
                val post=s.reconciliationPostings().find{it.postingId==key}
                when{
                    row!=null->key to rowFacts(source.file,row)
                    index!=null->key to componentFacts(source.file,index,source.batch.componentLinks()[index.toString()])
                    post!=null->key to postingFacts(source.file,post,s)
                    else->null
                }
            }
            if(composition.evidence.isNotEmpty()||source!=null)FinancialFullDetails("request-evidence",word("官方明细与依据","公式明細と根拠"),
                listOfNotNull(word("${composition.evidence.size} 条已关联","関連済み ${composition.evidence.size} 件").takeIf{composition.evidence.isNotEmpty()},word("${waiting.size} 项没核","未照合 ${waiting.size} 件").takeIf{waiting.isNotEmpty()}).joinToString(" · ")) {
                source?.let{ExpandableSource(it.file.source)}
                composition.evidence.forEach{e->
                    val origin=all.first{it.batch.id==e.batchId}
                    YLink(componentFacts(origin.file,e.index,origin.batch.componentLinks()[e.index.toString()]),{
                        onClose();vm.openCommandStatement(s.book.id,CommandStatementSource(e.batchId,e.rowId,e.index))
                    })
                }
                waiting.forEach{(key,label)->YLink(word("去核对 · ","照合する · ")+label,{process(key)},arrow=true)}
            }
            if(history.isNotEmpty())FinancialFullDetails("request-history",word("修改记录","変更履歴"),word("${history.size} 次","${history.size} 回")) {
                RecordFacts(history.map{r->word("第${r.version}次 · ${md(r.paymentDate)}","第${r.version}回 · ${md(r.paymentDate)}") to amount(r.amountMinor)+" · "+(s.accounts.find{it.id==r.paymentAccountId}?.name?:"—")})
            }
            UndoLocalReview(vm,s.book.id,"request:"+id) {
                YLink(word("修改本期扣款信息","今回の引落情報を修正"),{editing=true},Modifier.testTag("request-edit"),arrow=true)
            }
            val settled=payments.isNotEmpty()&&remaining==0L
            if(!settled||payments.size==1)SheetDock {
                val label=when{
                    settled->word("查看已记扣款","記録済みの引落を見る")
                    payments.isNotEmpty()&&remaining!=null&&remaining>0->word("记剩下的扣款 · 还差 ","残りの引落を記録・不足 ")+amount(remaining)
                    else->word("记这笔扣款","この引落を記録")
                }
                YButton(label,{if(settled)recorded=payments.single().id else paying=true},Modifier.fillMaxWidth().testTag("request-repay"),primary=true)
            }
        }
    }
}

/** The adjustment key is for deduplication. Identify the evidence by its printed row or component. */
@Composable private fun RequestDetail.adjustmentLabel(adjustment:PeriodAdjustment):String {
    val file=requireNotNull(source).file
    val row=file.rows.firstOrNull{it.row_id==adjustment.sourceRow}
    if(row!=null)return rowRef(file,row)+" · "+row.summary
    val part=file.componentEvidence()[adjustment.index]
    return listOfNotNull(componentLabel(part.kind),part.original_date?.let(::md)?:part.original_period,
        word("金额构成第 ${adjustment.index+1} 项","金額の内訳 ${adjustment.index+1}")).joinToString(" · ")
}

/** Typed amounts replace the original as the basis, so nothing that relied on the file stays selected. */
private fun FinancialRequestInput.detached()=copy(sourceBatchId=null,status="unspecified",confirmBillIds=emptyList(),adjustmentIndices=emptyList(),
    dateSource=if(dateSource=="platform")"manual" else dateSource)

private fun BookSnapshot.payingAccounts()=accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}
/** “None deducted” is an explicit answer, valid only for the same amount basis, bills and time. */
internal fun FinancialRequestInput.reviseScope(
    basis:String=this.basis,coverage:String=this.coverage,asOf:String?=this.asOf,
    billIds:List<String> = if(coverage==this.coverage)this.billIds else emptyList()
):FinancialRequestInput {
    val changedBills=coverage!=this.coverage||billIds!=this.billIds
    if(!changedBills&&basis==this.basis&&asOf==this.asOf)return this
    return copy(basis=basis,coverage=coverage,asOf=asOf,billIds=billIds,reflected=emptyList(),reflectedKnown=false,
        confirmBillIds=if(changedBills)emptyList()else confirmBillIds,
        adjustmentIndices=if(coverage!=this.coverage)emptyList()else adjustmentIndices)
}

/** What the form shows is what gets saved: a choice whose field is hidden waits there for its field to return, but never goes along. */
internal fun FinancialRequestInput.asShown(typedMinor:Long?,confirmable:Set<String>,payers:Set<String>):FinancialRequestInput {
    val amount=if(sourceBatchId==null)typedMinor else amountMinor
    val blank=sourceBatchId==null&&amount==null
    val remaining=!blank&&basis=="remaining"
    return copy(paymentAccountId=paymentAccountId?.takeIf{it in payers},amountMinor=amount,status=if(blank)"unspecified"else status,basis=if(blank)"unknown"else basis,
        reflected=if(remaining)reflected else emptyList(),reflectedKnown=remaining&&reflectedKnown,confirmBillIds=confirmBillIds.filter{it in confirmable})
}

/** Only what still needs someone; finished checks leave no trace here. */
@Composable private fun RequestTodo(s:BookSnapshot,v:FinancialRequestInput,detail:RequestDetail,composition:PeriodComposition,source:StatementReviewProjection?,opening:OpeningCheck?,amount:(Long?)->String,busy:Boolean,
    onGross:()->Unit,onExplain:(String)->Unit,onOpening:()->Unit,onProcess:(String)->Unit,onSupplement:(StatementImportSeed)->Unit,onOriginal:(String)->Unit,onBill:(FinancialStatementRow)->Unit) {
    val t=LocalYohaku.current
    val info=source?.file?.statement_info
    var supplementing by remember{mutableStateOf(false)}
    val missingDate=v.paymentDate.isBlank()||source!=null&&info?.payment_date==null&&v.dateSource=="schedule"
    val unconfirmedAmount=source!=null&&v.amountMinor!=null&&v.status!="confirmed"
    val asksBasis=v.amountMinor!=null&&v.basis=="unknown"
    val asksRemaining=v.amountMinor!=null&&v.basis=="remaining"&&(v.asOf==null||!v.reflectedKnown)
    val incomplete=!detail.detailsVerified&&source!=null&&(info?.components_complete!=true||!source.file.complete)
    val unconfirmed=composition.bills.firstOrNull{!it.bill.confirmed&&it.bill.id !in detail.verifiedBills}.takeIf{!detail.detailsVerified}
    val pending=detail.pendingRows.takeIf{source!=null&&!detail.detailsVerified}.orEmpty()
    val unchecked=!detail.detailsVerified&&source!=null&&pending.isEmpty()&&unconfirmed==null&&!incomplete
    val openingOpen=opening!=null&&composition.bills.any{it.plan.origin=="OPENING"}&&(opening.expected==null||opening.expected!=opening.bill?.principalMinor)
    if(openingOpen)OpeningCheckPanel(requireNotNull(opening),onOpening)
    if(!missingDate&&!unconfirmedAmount&&!asksBasis&&!asksRemaining&&!incomplete&&unconfirmed==null&&pending.isEmpty()&&!unchecked&&composition.unknown.isEmpty())return
    ThemeAuditPanel(word("还要做","残りの作業"),Modifier.testTag("request-todo")) {
        if(missingDate)YLink(if(v.paymentDate.isBlank())word("填写扣款日","引落日を入力")else word("官方明细未列扣款日，核对预计日期","公式明細に引落日の記載なし・予定日を確認"),
            {onExplain("date")},Modifier.testTag("request-check-date"),arrow=true)
        if(unconfirmedAmount)YText(word("平台尚未确定本期金额","返済先の今回の金額は未確定です"),t.type.body,Modifier.testTag("request-pending-total"),color=t.warm)
        if(asksBasis)Column(Modifier.testTag("request-explain"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            YText(word("平台写的 ${amount(v.amountMinor)} 是？","返済先の ${amount(v.amountMinor)} はどちらですか？"),t.type.body+1,number=true)
            YActionRow {
                YButton(requestTerm("gross"),onGross,Modifier.testTag("request-basis-gross"),enabled=!busy)
                YButton(requestTerm("remaining"),{onExplain("time")},Modifier.testTag("request-basis-remaining"),enabled=!busy)
            }
        }
        if(asksRemaining)YLink(listOfNotNull(word("补上算到什么时候","いつ時点かを入力").takeIf{v.asOf==null},word("选出已经扣掉的还款","差し引き済みの返済を選ぶ").takeIf{!v.reflectedKnown}).joinToString(word("，","・")),{onExplain(if(v.asOf==null)"time" else "payments")},Modifier.testTag("request-explain"),arrow=true)
        if(incomplete) {
            val rows=source.rows.size
            val parts=source.components.size
            val counts=if(rows>0||parts==0)word("只有 $rows 行","$rows 行のみ")else word("只有 $parts 项","$parts 件のみ")
            val reopen=source.decisions.any{it.active}
            YLink(word("官方明细未列全（$counts），去补充","公式明細が不足（$counts）・補足する"),{if(reopen)supplementing=true else onSupplement(source.evidenceTarget(""))},Modifier.testTag("request-supplement"),arrow=true)
            if(supplementing)YSheet(word("补充这份官方明细？","この公式明細を補足しますか？"),{supplementing=false}) {
                SupplementNotice()
                YButton(word("去补充","補足する"),{supplementing=false;onSupplement(source.evidenceTarget(""))},Modifier.testTag("request-supplement-confirm"),primary=true)
            }
        }
        if(pending.isNotEmpty())YLink(word("${pending.size} 项没核，去核对","未照合 ${pending.size} 件・照合する"),{onProcess(pending.first())},Modifier.testTag("request-process"),arrow=true)
        unconfirmed?.let{row->YLink(word("${md(row.bill.date)} 的账单还没确认","${md(row.bill.date)} の請求が未確定"),{onBill(row)},Modifier.testTag("request-unconfirmed"),arrow=true)}
        if(unchecked)YLink(word("金额构成待核对，查看官方明细","金額の内訳が未照合・公式明細を見る"),{onOriginal(source!!.batch.id)},arrow=true)
        composition.unknown.forEach{issue->YText(reviewIssue(issue),t.type.body,color=t.warm)}
    }
}

/** One sentence about the bank: when, how much, and what is left. */
@Composable private fun RequestBankPanel(s:BookSnapshot,f:FinancialGraph,vm:AppViewModel,v:FinancialRequestInput,detail:RequestDetail,current:FinancialRequestEntity?,today:LocalDate,amount:(Long?)->String) {
    val t=LocalYohaku.current
    val bank=s.accounts.find{it.id==v.paymentAccountId}
    val dated=v.dateSource=="platform"||v.dateSource=="manual"
    ThemeAuditPanel(word("从哪扣","引落口座"),Modifier.testTag("request-funding"),info=if(detail.funding?.platform==true)word("金额按平台确定的数字。","金額は返済先の確定額です。")else word("金额按账本里的账单计算。","金額は帳簿の請求から計算しています。")) {
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            val day=v.paymentDate.takeIf{it.isNotBlank()}?.let{md(it)}?:word("日期未定","日付未定")
            YText(if(bank==null)word("$day 扣 ${amount(detail.funding?.minor)}，付款账户没填","$day に ${amount(detail.funding?.minor)} 引落・口座未設定")
                else word("$day 从 ${bank.name} 扣 ${amount(detail.funding?.minor)}","$day に ${bank.name} から ${amount(detail.funding?.minor)} 引落"),t.type.body+1,Modifier.weight(1f,fill=false),number=true)
            if(!dated)YStatusTag(word("预计日期","予定日"))
        }
        if(current!=null&&bank!=null){
            val end=maxOf(today,LocalDate.parse(current.paymentDate))
            val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
            val step=s.cashTimeline(f,today,end,stale).steps.lastOrNull{it.item.accountId==bank.id}
            YText(word("扣后余 ","引落後の残高 ")+outlookAmount(bank.currency,if(step==null)s.cashBalanceAt(bank,today.toString()) else step.baselineAfterMinor,step?.baselineEstimated==true),t.type.body,Modifier.testTag("request-bank"),number=true)
            BalanceGapActions(bank)
        }
        if(detail.outsideMinor!=0L)YText(word("另有 ${amount(detail.outsideMinor)} 不在这笔里","別に ${amount(detail.outsideMinor)} はこの引落に含まれません"),t.type.body,color=t.warm)
    }
}

@Composable private fun RequestForm(s:BookSnapshot,vm:AppViewModel,info:com.yohaku.expensetracker.data.files.StatementInfo?,composition:PeriodComposition,detail:RequestDetail,confirmable:List<FinancialStatementRow>,v:FinancialRequestInput,onChange:(FinancialRequestInput)->Unit,
    raw:String,onRaw:(String)->Unit,currency:Currency,today:LocalDate,targets:FormTargets,contents:MutableState<Boolean>) {
    val t=LocalYohaku.current
    var calendar by remember{mutableStateOf<YDateSelection?>(null)}
    fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:"—"
    Column(targets.at("date").testTag("request-date"),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        YDateFields(listOf(YDateField("paymentDate",word("扣款日","引落日"),v.paymentDate.ifEmpty{today.toString()},upcoming=true)),
            calendar,{calendar=it},{_,date->onChange(v.copy(paymentDate=date,dateSource="manual"))},
            displayValues=listOf(v.paymentDate.ifEmpty{word("选择日期","日付を選択")}),group="request-payment")
        val day=runCatching{LocalDate.parse(v.paymentDate)}.getOrNull()
        if(info?.payment_date==null&&day!=null&&JapaneseBankCalendar.isBankHoliday(day)){
            val next=JapaneseBankCalendar.nextBusinessDay(day).toString()
            YLink(word("这天银行休息，顺延到 ${md(next)}","銀行休業日のため ${md(next)} に繰り下げ"),{onChange(v.copy(paymentDate=next,dateSource="weekend"))},Modifier.testTag("request-next-business-day"))
        }
    }
    YSelect(word("从哪扣","引落口座"),v.paymentAccountId?.takeIf{id->s.payingAccounts().any{it.id==id}},listOf(null to word("未定","未定"))+
        s.payingAccounts().map{it.id as String? to it.name},{onChange(v.copy(paymentAccountId=it))},Modifier.testTag("request-payer"))
    if(v.sourceBatchId!=null&&info?.total!=null)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            YText(word("平台金额","返済先の金額"),t.type.label,color=t.muted)
            YText(amount(v.amountMinor)+" · "+requestTerm(v.status),t.type.body+1,number=true)
        }
        YLink(word("改用手动金额","手入力に切り替える"),{onChange(v.detached())},Modifier.testTag("request-amount-manual"))
    }else {
        YField(word("平台金额","返済先の金額"),raw,{onRaw(it);if(v.sourceBatchId!=null)onChange(v.detached())},targets.at("amount").testTag("request-amount"),numeric=true,placeholder=word("平台没给就留空","不明なら空欄"))
        if(raw.isNotBlank())YSegments(listOf("confirmed","provisional","unspecified").map{it to requestTerm(it)},v.status,{onChange(v.copy(status=it))},Modifier.testTag("request-amount-status"),"request-amount-status")
    }
    val known=if(v.sourceBatchId==null)raw.isNotBlank()else v.amountMinor!=null
    val remaining=known&&v.basis=="remaining"
    if(known)Column(targets.at("basis").testTag("request-basis"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(word("这个金额是","この金額は"),t.type.label,color=t.muted)
        YRadioRow(requestTerm("gross"),v.basis=="gross",{onChange(v.reviseScope(basis="gross"))},Modifier.testTag("request-form-gross"),note=word("结账时算出的，没扣之后的还款","締日に計算された額・その後の返済は引いていない"))
        YRadioRow(requestTerm("remaining"),v.basis=="remaining",{onChange(v.reviseScope(basis="remaining"))},Modifier.testTag("request-form-remaining"),note=word("已经扣掉还过的部分","返済済みの分を引いた額"))
    }
    val ids=composition.bills.filter{v.coverage=="period"||it.bill.id in v.billIds}.map{it.bill.id}.toSet()
    val timed=remaining||v.asOf!=null
    if(timed)Column(targets.at("time")) {
        RequestAsOfField(v.asOf,vm.repository.clock,calendar,{calendar=it}){asOf->onChange(v.reviseScope(asOf=asOf))}
    }
    if(remaining)Column(targets.at("payments"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        // A payment made after that moment cannot be part of the amount.
        val until=v.asOf?.let{OffsetDateTime.parse(it).toLocalDate().toString()}
        val paid=s.allocatedPayments(ids).orEmpty().filter{p->until==null||s.visibleById.getValue(p.eventId).date<=until}
        paid.forEach{p->YToggle(word("已扣掉 ${s.visibleById[p.eventId]?.date?.let{md(it)}.orEmpty()} 的还款 ${amount(p.minor)}","${s.visibleById[p.eventId]?.date?.let{md(it)}.orEmpty()} の返済 ${amount(p.minor)} を差し引き済み"),
            p in v.reflected,{on->
                val checked=if(on)v.reflected+p else v.reflected-p
                onChange(v.copy(reflectedKnown=checked.isNotEmpty(),reflected=checked))
            },Modifier.testTag("request-reflected-${p.eventId}"))}
        if(!v.reflectedKnown||v.reflected.isEmpty())YToggle(if(paid.isEmpty())word("那时还没有还过款","その時点で返済はなかった")else word("以上都没扣掉","上の返済はどれも差し引かれていない"),v.reflectedKnown,{onChange(v.copy(reflectedKnown=it,reflected=emptyList()))},Modifier.testTag("request-reflected-none"))
    }
    val adjustments=if(v.coverage=="unknown")emptyList()else detail.adjustmentOptions.distinctBy{it.key}
    Column(targets.at("contents")){FinancialFullDetails("request-contents",word("这个金额包含什么","この金額に含まれるもの"),requestTerm(v.coverage),state=contents) {
        YSelect(word("包含哪些账单","含まれる請求"),v.coverage,listOf("unknown","period","selected").map{it to requestTerm(it)},{onChange(v.reviseScope(coverage=it))},Modifier.testTag("request-coverage"))
        if(v.coverage=="selected")composition.bills.forEach{r->YToggle(r.plan.name+word(" 第${r.bill.number}期"," 第${r.bill.number}回"),r.bill.id in v.billIds,{on->
            onChange(v.reviseScope(billIds=if(on)v.billIds+r.bill.id else v.billIds-r.bill.id))
        })}
        adjustments.forEach{a->
            YToggle(word("还包含账单外的调整 · ","請求外の調整も含む · ")+detail.adjustmentLabel(a)+" · "+signedMoney(currency,a.minor),a.index in v.adjustmentIndices,
                {onChange(v.copy(adjustmentIndices=if(it)v.adjustmentIndices+a.index else v.adjustmentIndices-a.index))})
        }
        if(!timed)RequestAsOfField(v.asOf,vm.repository.clock,calendar,{calendar=it}){asOf->onChange(v.reviseScope(asOf=asOf))}
    }}
    val confirming=confirmable.count{it.bill.id in v.confirmBillIds}
    if(confirmable.isNotEmpty())FinancialFullDetails("request-confirm-bills",word("同时确认账单","請求も同時に確定"),if(confirming==0)"" else word("$confirming 张","$confirming 件"),
        info=word("确认后的账单不再随规则重算。","確定した請求は条件変更で再計算されません。")) {
        confirmable.forEach{row->val bill=row.bill
            YToggle(row.plan.name+word(" 第${bill.number}期"," 第${bill.number}回"),bill.id in v.confirmBillIds,{onChange(v.copy(confirmBillIds=if(it)v.confirmBillIds+bill.id else v.confirmBillIds-bill.id))},Modifier.testTag("request-confirm-bill-${bill.id}"))
        }
    }
}

/** What the bank ends up with first, then only the fields that change. */
@Composable private fun RequestReviewFacts(s:BookSnapshot,f:FinancialGraph,vm:AppViewModel,review:RequestReview,current:FinancialRequestEntity?,detail:RequestDetail,bills:List<FinancialStatementRow>,today:LocalDate) {
    val t=LocalYohaku.current
    val v=review.input
    val currency=Currency.valueOf(v.currency)
    val unset=word("没填","未入力")
    @Composable fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:unset
    val before=review.before.state
    val candidate=v.toEntity(s.book.id,current?.id,RequestFacts(detail.funding?.covered.orEmpty().toList(),v.reflected,emptyList(),emptyMap(),v.reflectedKnown,detail.adjustments,detail.detailsVerified))
    val projected=before.finance.copy(requests=before.finance.requests+candidate)
    val payers=(listOfNotNull(current?.paymentAccountId,v.paymentAccountId)+bills.mapNotNull{it.cashAccountId}).distinct()
    val end=maxOf(today,LocalDate.parse(v.paymentDate),current?.paymentDate?.let(LocalDate::parse)?:bills.maxOfOrNull{LocalDate.parse(it.bill.date)}?:today)
    val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
    val old=s.cashTimeline(before.finance,today,end,stale)
    val revised=s.cashTimeline(projected,today,end,stale)
    payers.forEach{id->val bank=s.accounts.first{it.id==id}
        fun balance(timeline:CashTimeline):Long? {
            val step=timeline.steps.lastOrNull{it.item.accountId==bank.id}?:return s.cashBalanceAt(bank,today.toString())
            return step.baselineAfterMinor
        }
        val was=outlookAmount(bank.currency,balance(old));val next=outlookAmount(bank.currency,balance(revised))
        Column(Modifier.testTag("request-review-bank-$id"),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            YText(bankBalanceTitle(bank.name,end.toString()),t.type.label,color=t.muted)
            YText(if(was==next)next+word("（不变）","（変化なし）")else "$was → $next",t.type.section+2,number=true)
        }
    }
    val prior=current?.input()
    @Composable fun time(value:String?)=value?.let(OffsetDateTime::parse)?.let{FinancialDisplayFacts.time(it.toInstant(),it.offset,LocalLanguage.current)}?:unset
    @Composable fun bank(id:String?)=s.accounts.find{it.id==id}?.name?:unset
    val facts=listOf(Triple(word("扣款日","引落日"),prior?.paymentDate,v.paymentDate),Triple(word("从哪扣","引落口座"),prior?.let{bank(it.paymentAccountId)},bank(v.paymentAccountId)),
        Triple(word("平台金额","返済先の金額"),prior?.let{amount(it.amountMinor)},amount(v.amountMinor)),Triple(word("金额状态","金額の状態"),prior?.let{requestTerm(it.status)},requestTerm(v.status)),
        Triple(word("这个金额是","この金額は"),prior?.let{requestTerm(it.basis)},requestTerm(v.basis)),Triple(word("算到什么时候","いつ時点か"),prior?.let{time(it.asOf)},time(v.asOf)),
        Triple(word("包含哪些账单","含まれる請求"),prior?.let{requestTerm(it.coverage)},requestTerm(v.coverage)),
        Triple(word("已扣掉的还款","差し引き済みの返済"),prior?.let{amount(it.reflected.sumOf{p->p.minor})},amount(v.reflected.sumOf{it.minor})))
    RecordFacts(facts.filter{(_,was,next)->if(prior==null)next!=unset&&next!=amount(0) else was!=next}.map{(label,was,next)->label to if(was==null)next else "$was → $next"}+
        listOfNotNull((word("要从账户备好","口座に必要な額") to amount(detail.funding?.minor)).takeIf{detail.funding?.minor!=null},
            (word("不在这笔里的待付","この引落に含まれない未払い") to amount(detail.outsideMinor)).takeIf{detail.outsideMinor!=0L}))
    if(v.confirmBillIds.isNotEmpty())ReviewWarning(word("会同时确认 ${v.confirmBillIds.size} 张账单，之后不再随规则重算","請求 ${v.confirmBillIds.size} 件も確定し、以降は条件変更で再計算されません"),Modifier.testTag("request-review-bills"))
}

@Composable internal fun SupplementNotice()=YText(word("补充后会重新整理这份官方明细，已做的关联若失效需要重新确认","補足すると公式明細が更新され、無効になった関連は再確認が必要です"),LocalYohaku.current.type.body)

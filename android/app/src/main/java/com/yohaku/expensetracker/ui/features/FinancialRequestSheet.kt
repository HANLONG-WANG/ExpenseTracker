package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth

@Composable internal fun requestTerm(code:String)=when(code){
    "period"->word("本账户整期","この口座の請求期間全体")
    "selected"->word("选定账单","指定した請求")
    "gross"->word("抵付前应付","充当前の請求額")
    "remaining"->word("截至时点的剩余应付","基準時点の支払残額")
    "confirmed"->word("确定","確定")
    "provisional"->word("暂定","暫定")
    "unspecified"->word("原件未说明","原本に記載なし")
    "platform"->word("原件扣款日","原本の引落日")
    "manual"->word("手动核实","手動で確認")
    "weekend"->word("周末顺延候选","週末繰延の候補")
    "schedule"->word("计划候选","予定日の候補")
    else->word("待核对","要確認")
}

@Composable internal fun FinancialRequestSheet(s:BookSnapshot,f:FinancialGraph,vm:AppViewModel,
    account:AccountEntity,month:String,batchId:String?,onClose:()->Unit,onBill:((String)->Unit)?=null){
    val today by vm.today.collectAsStateWithLifecycle()
    val all=balanceReviewProjections()
    val id=requestId(s.book.id,account.id,month,account.currency)
    val history=f.requests.filter{it.requestId==id}.sortedByDescending{it.version}
    val current=history.firstOrNull()
    val sources=all.filter{p->val info=p.file.statement_info
        p.file.account_id==account.id&&info?.scope=="whole_period"&&(info.original_period?:info.closing_date?.take(7))==month}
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
    var explain by remember(id){mutableStateOf(false)}
    val focus=remember(id){BringIntoViewRequester()}
    val field=when{
        seed.basis!="remaining"->"basis"
        seed.asOf==null->"time"
        else->"payments"
    }
    fun anchor(key:String)=if(field==key)Modifier.bringIntoViewRequester(focus)else Modifier
    LaunchedEffect(editing,explain){if(editing&&explain){withFrameNanos{};focus.bringIntoView();explain=false}}
    var manual by remember(id){mutableStateOf(false)}
    var raw by remember(seed){mutableStateOf(seed.amountMinor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty())}
    var review by remember(seed){mutableStateOf<RequestReview?>(null)}
    var drill by remember(id){mutableStateOf<String?>(null)}
    val detail=remember(s,f,v,today,all,editing){s.requestDetail(f,v,today,all,current?.takeIf{!editing&&it.input()==v})}
    val pending=detail.pendingRows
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
    fun close(){when{
        review!=null->review=null
        editing->{v=seed;raw=seed.amountMinor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty();manual=false;editing=false}
        drill!=null->drill=null
        else->onClose()
    }}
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
    YSheet(if(currentReview!=null)word("确认本版凭据","今回の証憑を確定")else if(editing)word("修订整期凭据","請求期間の証憑を改訂")else title,::close,showCaption=false) {
        YText(account.name+" · "+account.currency,18,bold=true)
        if(currentReview!=null){
            val asOf = v.asOf?.let(OffsetDateTime::parse)
            RecordFacts(listOf(word("修订版本","改訂番号") to "v${v.expectedVersion} → v${v.expectedVersion+1}",
                word("实际扣款日","引落日") to v.paymentDate,word("付款银行","引落口座") to (s.accounts.find{it.id==v.paymentAccountId}?.name?:"—"),
                word("截至时点","基準日時") to (asOf?.let{ FinancialDisplayFacts.time(it.toInstant(),it.offset,LocalLanguage.current) } ?: word("未指定","未指定")),
                word("覆盖范围","対象範囲") to requestTerm(v.coverage),word("覆盖项备款","対象分の準備額") to amount(detail.funding?.minor),
                word("覆盖外义务","対象外の支払") to amount(detail.outsideMinor),
                word("已抵实付","反映済み支払") to amount(v.reflected.sumOf{it.minor}),word("同时确认的账单","同時に確定する請求") to v.confirmBillIds.size.toString()))
            val before=currentReview.before.state
            val candidate=v.toEntity(s.book.id,current?.id,RequestFacts(detail.funding?.covered.orEmpty().toList(),v.reflected,emptyList(),emptyMap(),v.reflectedKnown,detail.adjustments,detail.detailsVerified))
            val projected=before.finance.copy(requests=before.finance.requests+candidate)
            val payers=(listOfNotNull(current?.paymentAccountId,v.paymentAccountId)+composition.bills.mapNotNull{it.cashAccountId}).distinct()
            val end=maxOf(today,LocalDate.parse(v.paymentDate),current?.paymentDate?.let(LocalDate::parse)?:composition.bills.maxOfOrNull{LocalDate.parse(it.bill.date)}?:today)
            val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
            val old=s.cashTimeline(before.finance,today,end,stale)
            val revised=s.cashTimeline(projected,today,end,stale)
            payers.forEach{id->val bank=s.accounts.first{it.id==id}
                fun balance(timeline:CashTimeline):Long? {
                    val step=timeline.steps.lastOrNull{it.item.accountId==bank.id}?:return s.cashBalanceAt(bank,today.toString())
                    return step.baselineAfterMinor
                }
                YText(bankBalanceTitle(bank.name,end.toString()),12)
                YText(outlookAmount(bank.currency,balance(old))+" → "+outlookAmount(bank.currency,balance(revised)),16,number=true)
            }
            YButton(word("确认此版本","この版を確定"),{vm.execute(onSuccess={review=null;editing=false}){vm.repository.commitRequest(currentReview)}},
                Modifier.fillMaxWidth().testTag("request-confirm"),primary=true,enabled=!busy)
        }else if(editing){
            var calendar by remember { mutableStateOf<YDateSelection?>(null) }
            var timeReset by remember { mutableIntStateOf(0) }
            val printedAsOf = info?.amount_as_of?.takeIf { v.sourceBatchId != null }
            val changedSourceTime = printedAsOf != null && v.asOf != printedAsOf
            Column(Modifier.testTag("request-date")) {
                YDateFields(listOf(YDateField("paymentDate", word("扣款日","引落日"), v.paymentDate.ifEmpty { today.toString() })),
                    calendar, { calendar=it }, { _, date -> v=v.copy(paymentDate=date,dateSource="manual") },
                    displayValues=listOf(v.paymentDate.ifEmpty { word("选择日期","日付を選択") }), group="request-payment")
            }
            YText(requestTerm(v.dateSource),12)
            val day=runCatching{LocalDate.parse(v.paymentDate)}.getOrNull()
            if(info?.payment_date==null&&day?.dayOfWeek in setOf(DayOfWeek.SATURDAY,DayOfWeek.SUNDAY)){
                val next=requireNotNull(day).plusDays(if(day.dayOfWeek==DayOfWeek.SATURDAY)2 else 1).toString()
                YLink(requestTerm("weekend")+" · "+next,{v=v.copy(paymentDate=next,dateSource="weekend")})
            }
            YSelect(word("付款银行","引落口座"),v.paymentAccountId,listOf(null to word("未指定","未指定"))+
                s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to it.name},{v=v.copy(paymentAccountId=it)})
            if(info!=null&&v.sourceBatchId!=null&&info.total==null)YLink(word("另录已核实的平台金额","確認した金額を別途手入力"),{
                manual=true;v=v.copy(sourceBatchId=null,dateSource="manual",status="unspecified",confirmBillIds=emptyList(),adjustmentIndices=emptyList())
            })
            if(v.sourceBatchId==null){
                YLink(word("手输平台合计","返済先の合計を手入力"),{manual=!manual})
                if(manual){
                    YField(word("平台合计","返済先の合計")+" · "+account.currency,raw,{raw=it},numeric=true)
                    YSelect(word("金额状态","請求状態"),v.status,listOf("confirmed","provisional","unspecified").map{it to requestTerm(it)},{v=v.copy(status=it)})
                }
            }
            Column(anchor("basis").testTag("request-basis")){
            YSelect(word("金额口径","金額の基準"),v.basis,listOf("unknown","gross","remaining").map{it to requestTerm(it)},{v=v.copy(basis=it,reflected=emptyList())})
            YText(word("抵付前应付：结账时算出的金额，不扣结账后的还款","充当前の請求額：締日時点で計算された金額。締日後の返済は差し引かない"),12)
            YText(word("剩余应付：截至某个时点、扣掉已还部分后的余额","支払残額：ある時点までの返済を差し引いた残額"),12)
            }
            Column(anchor("time")){key(timeReset) {
                RequestAsOfField(v.asOf, vm.repository.clock, calendar, { calendar=it }) { asOf ->
                    v=v.copy(asOf=asOf, reflectedKnown=false, reflected=emptyList())
                }
            }
            }
            if (changedSourceTime) {
                YText(word("截至时点与原件不同。另录手动凭据后，请核实平台金额与状态。",
                    "基準日時が原本と異なります。手入力の証憑に切り替え、請求額と状態を確認してください。"), 13)
                YActionRow {
                    YLink(word("恢复原件时点","原本の基準日時に戻す"), { v=v.copy(asOf=printedAsOf); timeReset++ })
                    YLink(word("改用手动凭据","手入力の証憑に切り替える"), {
                        manual=true
                        v=v.copy(sourceBatchId=null, status="unspecified", confirmBillIds=emptyList(), adjustmentIndices=emptyList(),
                            dateSource=if(v.dateSource=="platform") "manual" else v.dateSource)
                    })
                }
            }
            YSelect(word("覆盖范围","対象範囲"),v.coverage,listOf("unknown","period","selected").map{it to requestTerm(it)},{v=v.copy(coverage=it,billIds=emptyList(),reflected=emptyList(),confirmBillIds=emptyList(),adjustmentIndices=emptyList())})
            if(v.coverage=="selected")composition.bills.forEach{r->YToggle(r.plan.name+" · #"+r.bill.number,r.bill.id in v.billIds,{on->
                v=v.copy(billIds=if(on)v.billIds+r.bill.id else v.billIds-r.bill.id,reflected=emptyList(),confirmBillIds=emptyList())
            })}
            if(v.coverage!="unknown")detail.adjustmentOptions.distinctBy{it.key}.forEach{a->
                YToggle(word("已核实独立调整（尚未计入账单）","請求に未算入の独立調整を確認")+" · "+a.key+" · "+signedMoney(currency,a.minor),
                    a.index in v.adjustmentIndices,{v=v.copy(adjustmentIndices=if(it)v.adjustmentIndices+a.index else v.adjustmentIndices-a.index)})
            }
            val ids=composition.bills.filter{v.coverage=="period"||it.bill.id in v.billIds}.map{it.bill.id}.toSet()
            if(v.basis=="remaining")Column(anchor("payments")){YToggle(word("已核对截至时点包含的付款","基準時刻までに反映された支払を確認済み"),v.reflectedKnown,
                {v=v.copy(reflectedKnown=it,reflected=emptyList())})}
            if(v.basis=="remaining"&&v.reflectedKnown)s.allocatedPayments(ids).orEmpty().forEach{p->YToggle(word("已反映在余额中","残額に反映済み")+" · "+s.visibleById[p.eventId]?.date+" · "+amount(p.minor),
                p in v.reflected,{v=v.copy(reflected=if(it)v.reflected+p else v.reflected-p)})}
            composition.bills.filter{v.status!="provisional"&&!it.bill.confirmed&&it.bill.id in detail.verifiedBills&&it.bill.id in ids}.forEach{row->
                val bill=row.bill
                YToggle(word("同时确认已核账单","照合済み請求も確定")+" · "+row.plan.name+" #"+bill.number,bill.id in v.confirmBillIds,
                    {v=v.copy(confirmBillIds=if(it)v.confirmBillIds+bill.id else v.confirmBillIds-bill.id)})
            }
            YButton(word("预览本次修订","改訂内容を確認"),{vm.execute{
                val input=if(v.sourceBatchId==null&&manual)v.copy(amountMinor=raw.takeIf{it.isNotBlank()}?.let{Money.parse(it,currency).minor})else v
                review=vm.repository.previewRequest(s.book.id,input);v=input
            }},Modifier.fillMaxWidth().testTag("request-preview"),primary=true,enabled=!busy && !changedSourceTime && v.paymentDate.isNotBlank())
        }else{
            ReviewRowFrame(month,"request-status",sourceLabel=word("本地","帳簿"),ledgerLabel=word("平台","返済先"),source={
                YText(word("组成合计","内訳合計"),12)
                YText(outlookAmount(currency.name,detail.localMinor,composition.bills.any{!it.bill.confirmed&&it.bill.id !in detail.verifiedBills}),24,number=true)
            },evidence={
                val count=composition.bills.count{it.plan.sourceEventId!=null}
                YText(listOfNotNull(word("建账前欠款","記録開始前の残高").takeIf{composition.bills.any{it.plan.origin=="OPENING"}},
                    word("消费 $count 项","利用 $count 件").takeIf{count>0},
                    word("其他账单","その他の請求").takeIf{composition.bills.any{it.plan.sourceEventId==null&&it.plan.origin!="OPENING"}}).joinToString(" + "),12)
            },ledger={
                if(v.amountMinor==null)YText(word("原件未列合计","原本に合計の記載なし"),15)
                else{
                    YText(word("平台合计","返済先の合計")+" · "+requestTerm(v.status),12)
                    YText(outlookAmount(currency.name,v.amountMinor,v.status=="provisional"),22,number=true)
                }
                source?.let{ExpandableSource(it.file.source)}
                if(v.amountMinor!=null)YText(requestTerm(v.basis),12)
                if(detail.comparableMinor!=null&&detail.comparableMinor!=detail.localMinor){
                    YText(word("本地同口径","同じ基準の帳簿額")+" · "+amount(detail.comparableMinor),12)
                }
            },actions={
                RequestVerification(currency,v.amountMinor,detail.comparableMinor,detail.totalsMatch,detail.detailsVerified,0)
                if(v.amountMinor!=null && (v.basis=="unknown"||v.basis=="remaining"&&(v.asOf==null||!v.reflectedKnown))){
                    if(v.basis=="unknown"){
                        val a=amount(v.amountMinor);val b=amount(detail.localMinor)
                        YText(if(v.amountMinor==detail.localMinor)word("原件和账本的数字都是 $a","原本と帳簿はどちらも $a です")else word("原件 $a · 账本 $b","原本 $a・帳簿 $b"),14,bold=true)
                        YText(word("原件没写这个金额是「结账时算出的请求额」还是「扣掉已还部分后的余额」，所以暂不判定。","この金額が「締日時点の請求額」か「返済分を差し引いた残額」か原本に書かれていないため、判定を保留しています。"),13)
                    }else{
                        if(v.asOf==null)YText(word("缺截至时点","基準日時が未入力"),13)
                        if(!v.reflectedKnown)YText(word("未核对截至时点前的付款","基準日時までの支払が未確認"),13)
                    }
                    YButton(word("说明金额口径","金額の基準を指定"),{explain=true;editing=true},Modifier.testTag("request-explain"))
                }
                if(!detail.detailsVerified){
                    if(source!=null && (info?.components_complete!=true||!source.file.complete)){
                        val rows=source.file.rows.size
                        val parts=source.file.componentEvidence().size
                        val counts=if(rows>0 || parts==0)word("原件 $rows 行","原本 $rows 行")else word("$parts 项组成","内訳 $parts 件")
                        YText(word("本批没有列全本期明细（$counts）。","この資料には今回分の明細がすべて載っていません（$counts）。"),13)
                        YLink(word("补充这份原件","この原本を補足"),{onClose();vm.openStatementConversion(source.evidenceTarget(""))},Modifier.testTag("request-supplement"))
                        SupplementNotice()
                    }
                    if(source!=null && pending.isNotEmpty()){
                        val n=pending.size
                        YLink(word("还有 $n 项待核 · 去处理","未照合 $n 件・処理する"),{process(pending.first())},Modifier.testTag("request-process"))
                    }
                    val unconfirmed=composition.bills.firstOrNull{!it.bill.confirmed&&it.bill.id !in detail.verifiedBills}
                    if(unconfirmed!=null)YLink(word("账单未确认 · 查看账单","請求が未確定・請求を見る"),{
                        if(onBill!=null)onBill(unconfirmed.bill.id)else{onClose();vm.openAccountPage(account.id,"rules","plans/${unconfirmed.plan.id}/${unconfirmed.bill.id}")}
                    })
                    if(source!=null&&pending.isEmpty()&&unconfirmed==null&&source.file.complete&&info?.components_complete==true)
                        YLink(word("组成未核 · 查看原件","内訳が未照合・原本を見る"),{onClose();vm.openStatementBatch(source.batch.id)})
                }
            })
            if(opening!=null&&composition.bills.any{it.plan.origin=="OPENING"})OpeningCheckPanel(opening){correctingOpening=true}
            ThemeAuditPanel(word("银行备款","引落口座の準備額"),Modifier.testTag("request-funding"),caption=word("应付","請求額")){
                YText(requestTerm(v.coverage)+" · "+if(detail.funding?.platform==true)word("按平台确定额","返済先の確定額を使用")else word("按本地组成","帳簿内訳から計算"),12)
                RecordFacts(listOf(word("覆盖项仍需","対象分の必要額") to amount(detail.funding?.minor),word("另计覆盖外","対象外の必要額") to amount(detail.outsideMinor),
                    word("扣款日","引落日") to (v.paymentDate+" · "+requestTerm(v.dateSource))))
                val bank=s.accounts.find{it.id==v.paymentAccountId}
                if(current!=null&&bank!=null){
                    val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
                    val timeline=s.cashTimeline(f,today,maxOf(today,LocalDate.parse(current.paymentDate)),stale)
                    val step=timeline.steps.lastOrNull{it.item.accountId==bank.id}
                    YText(bankBalanceTitle(bank.name,maxOf(today,LocalDate.parse(current.paymentDate)).toString())+" "+
                        outlookAmount(bank.currency,if(step==null)s.cashBalanceAt(bank,today.toString()) else step.baselineAfterMinor,step?.baselineEstimated==true),15,Modifier.testTag("request-bank"))
                    BalanceGapActions(bank)
                }
            }
            val ids=composition.bills.map{it.bill.id}.toSet()
            val payments=s.recordedPeriodPayments(account.id,ids,id,v.paymentDate,v.paymentAccountId)
            val remaining=composition.bills.map{it.outstanding.knownTotalMinor}.knownTotal()
                ?.takeIf{composition.bills.isNotEmpty()}
            if(payments.isNotEmpty())ThemeAuditPanel(word("已记扣款","記録済みの引落"),Modifier.testTag("request-recorded"),caption=word("应付","請求額")){
                val allocated=s.allocatedPayments(ids)
                payments.forEach{e->
                    val bank=s.accounts.first{it.id==e.accountId}
                    val paid=s.accountMoney(e).display()
                    val applied=amount(allocated?.filter{it.eventId==e.id}?.sumOf{it.minor})
                    YText("${e.date} · ${bank.name}",14,bold=true)
                    ReviewComparison(paid,applied,word("银行出账","口座からの出金"),word("分到本期","今回分へ充当"),receipt=true)
                    if(remaining!=0L||payments.size>1)YLink(word("查看记录","記録を見る"),{recorded=e.id})
                }
            }
            val settled=payments.isNotEmpty()&&remaining==0L
            if(!settled||payments.size==1){
                val label=when{
                    settled->word("查看已记扣款","記録済みの引落を見る")+(if(LocalYohaku.current.id=="journal")"\n" else " · ")+payments.single().date+" · "+s.accountMoney(payments.single()).display()
                    payments.isNotEmpty()&&remaining!=null&&remaining>0->word("记录剩余扣款 · 还差 ","残りの引落を記録・残り ")+amount(remaining)
                    else->word("核对本期实际扣款","この期間の実出金を確認")
                }
                YButton(label,{if(settled)recorded=payments.single().id else paying=true},Modifier.fillMaxWidth().testTag("request-repay"),primary=true)
            }
            UndoLocalReview(vm,s.book.id,"request:"+id) {
                YButton(word("核对或修订本期","この請求期間を確認・改訂"),{editing=true},Modifier.testTag("request-edit"))
            }
            ReviewGroup(1,word("组成与依据","内訳と根拠"),word("账单 ${composition.bills.size} 项","請求 ${composition.bills.size} 件"))
            composition.bills.forEach{r->
                val b=r.bill
                val purchase=s.visibleById[r.plan.sourceEventId]?.date
                val subtitle=(purchase?.let{word("消费日 ","利用日 ")+md(it)+" · "}.orEmpty())+"#"+b.number+word(" · 扣款 ","・引落 ")+md(b.date)
                FinancialCompactRow(billDetailName(r.plan.name,r.plan.origin),amount(r.grossMinor()),subtitle,"request-bill-"+b.id){drill=if(drill==b.id)null else b.id}
                if(drill==b.id){
                    val rule=f.rules.find{it.id==b.ruleVersionId}
                    Column(Modifier.testTag("request-bill-details")) {
                        RecordFacts(listOf(word("规则版本","条件の版") to (rule?.let{"v"+it.version+" · "+it.effectiveFrom}?:"—"),
                            word("本金","元金") to amount(b.principalMinor),word("息费","利息・手数料") to amount(b.feeMinor)))
                    }
                    detail.rowBills.filterValues{it==b.id}.keys.forEach{row->YText(source?.file?.rows?.find{it.row_id==row}?.summary?:row,12)}
                    if(onBill!=null)YLink(word("打开账单期次","請求回を開く"),{onBill(b.id)})
                }
            }
            detail.adjustments.forEach{a->YText(word("有据调整","根拠のある調整")+" · "+a.key+" · "+signedMoney(currency,a.minor),13)}
            composition.refunds.groupBy{it.eventId}.forEach{(event,parts)->
                YText(word("退款归期","返金の計上月")+" · "+s.visibleById[event]?.date+" · "+signedMoney(currency,parts.sumOf{it.minor}),13)
            }
            composition.evidence.forEach{e->
                val file=all.first{it.batch.id==e.batchId}.file
                YLink(componentFacts(file,e.index),{
                    onClose();vm.openCommandStatement(s.book.id,CommandStatementSource(e.batchId,e.rowId,e.index))
                })
            }
            composition.unknown.forEach{issue->YText(reviewIssue(issue),12,color=LocalYohaku.current.warm)}
            if(source!=null)pending.forEach{key->
                val row=source.file.rows.find{it.row_id==key}
                val index=key.removePrefix("component:").toIntOrNull()
                val post=s.reconciliationPostings().find{it.postingId==key}
                val label=when{
                    row!=null->rowFacts(source.file,row)
                    index!=null->componentFacts(source.file,index)
                    post!=null->postingFacts(source.file,post,s)
                    else->return@forEach
                }
                YLink(word("待核","要照合")+" · "+label,{
                    process(key)
                })
            }
            if(history.isNotEmpty())ThemeAuditPanel(word("凭据修订记录","証憑の改訂履歴"),showCaption=false){
                history.forEach{r->YText("v"+r.version+" · "+r.paymentDate+" · "+(s.accounts.find{it.id==r.paymentAccountId}?.name?:"—")+" · "+amount(r.amountMinor),12)}
            }
        }
    }
}

@Composable internal fun SupplementNotice()=YText(word("补充后会重新整理这份原件，已做的关联若失效需要重新确认","補足すると原本が更新され、無効になった関連は再確認が必要です"),12,color=LocalYohaku.current.muted)

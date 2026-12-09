package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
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
    var manual by remember(id){mutableStateOf(false)}
    var raw by remember(seed){mutableStateOf(seed.amountMinor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty())}
    var review by remember(seed){mutableStateOf<RequestReview?>(null)}
    var drill by remember(id){mutableStateOf<String?>(null)}
    val detail=remember(s,f,v,today,all,editing){s.requestDetail(f,v,today,all,current?.takeIf{!editing&&it.input()==v})}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val billingMonth=YearMonth.parse(month).monthValue
    val title=word("${billingMonth} 月账期","${billingMonth}月締め")+v.paymentDate.takeIf{it.isNotBlank()}?.let{
        val day=LocalDate.parse(it)
        val date="${day.monthValue}/${day.dayOfMonth}"
        word(" · $date 扣款"," · $date 引落")
    }.orEmpty()
    val amount={n:Long?->n?.let{Money(currency,it).display()}?:"—"}
    val currentReview=review
    fun close(){when{
        review!=null->review=null
        editing->{v=seed;raw=seed.amountMinor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty();manual=false;editing=false}
        drill!=null->drill=null
        else->onClose()
    }}
    var paying by androidx.compose.runtime.saveable.rememberSaveable(id){mutableStateOf(false)}
    if(paying){
        FinancialRepaymentEditor(s,account,f,vm,{paying=false},RepaymentAnchor.Period(id,composition.bills.map{it.bill.id}.sorted(),v.paymentDate.takeIf{it.isNotBlank()},v.paymentAccountId))
        return
    }
    YSheet(if(currentReview!=null)word("确认本版凭据","今回の証憑を確定")else if(editing)word("修订整期凭据","請求期間の証憑を改訂")else title,::close) {
        YText(account.name+" · "+month+" · "+account.currency,18,bold=true)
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
                YText(bank.name+" · "+end+" · "+word("扣后余额","引落後残高"),12)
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
            YSelect(word("金额口径","金額の基準"),v.basis,listOf("unknown","gross","remaining").map{it to requestTerm(it)},{v=v.copy(basis=it,reflected=emptyList())})
            key(timeReset) {
                RequestAsOfField(v.asOf, vm.repository.clock, calendar, { calendar=it }) { asOf ->
                    v=v.copy(asOf=asOf, reflectedKnown=false, reflected=emptyList())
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
            if(v.basis=="remaining")YToggle(word("已核对截至时点包含的付款","基準時刻までに反映された支払を確認済み"),v.reflectedKnown,
                {v=v.copy(reflectedKnown=it,reflected=emptyList())})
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
                YText(word("本地组成合计","帳簿の内訳合計"),12)
                YText(outlookAmount(currency.name,detail.localMinor,composition.bills.any{!it.bill.confirmed&&it.bill.id !in detail.verifiedBills}),24,number=true)
            },evidence={YText(source?.file?.source?:word("本地账单","帳簿の請求"),12)},ledger={
                YText(word("平台合计","返済先の合計")+" · "+requestTerm(v.status),12)
                YText(outlookAmount(currency.name,v.amountMinor,v.status=="provisional"),22,number=true)
                YText(requestTerm(v.basis),12)
                if(detail.comparableMinor!=null){
                    YText(word("本地同口径","同じ基準の帳簿額")+" · "+amount(detail.comparableMinor),12)
                }
            },actions={
                RequestVerification(currency,v.amountMinor,detail.comparableMinor,detail.totalsMatch,detail.detailsVerified,detail.pendingRows.size)
            })
            ThemeAuditPanel(word("银行备款","引落口座の準備額"),Modifier.testTag("request-funding")){
                YText(requestTerm(v.coverage)+" · "+if(detail.funding?.platform==true)word("按平台确定额","返済先の確定額を使用")else word("按本地组成","帳簿内訳から計算"),12)
                RecordFacts(listOf(word("覆盖项仍需","対象分の必要額") to amount(detail.funding?.minor),word("另计覆盖外","対象外の必要額") to amount(detail.outsideMinor),
                    word("扣款日","引落日") to (v.paymentDate+" · "+requestTerm(v.dateSource))))
                val bank=s.accounts.find{it.id==v.paymentAccountId}
                if(current!=null&&bank!=null){
                    val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
                    val timeline=s.cashTimeline(f,today,maxOf(today,LocalDate.parse(current.paymentDate)),stale)
                    val step=timeline.steps.lastOrNull{it.item.accountId==bank.id}
                    YText(bank.name+" · "+word("扣后余额","引落後残高")+" "+
                        outlookAmount(bank.currency,if(step==null)s.cashBalanceAt(bank,today.toString()) else step.baselineAfterMinor,step?.baselineEstimated==true),15,Modifier.testTag("request-bank"))
                    BalanceGapActions(bank)
                }
            }
            YButton(word("核对本期实际扣款","この期間の実出金を確認"),{paying=true},Modifier.fillMaxWidth().testTag("request-repay"),primary=true)
            UndoLocalReview(vm,s.book.id,"request:"+id) {
                YButton(word("核对或修订本期","この請求期間を確認・改訂"),{editing=true},Modifier.testTag("request-edit"))
            }
            ReviewGroup(1,word("组成与依据","内訳と根拠"),composition.bills.size)
            composition.bills.forEach{r->
                val b=r.bill
                FinancialCompactRow(r.plan.name,amount(r.grossMinor()),"#"+b.number+" · "+b.date,"request-bill-"+b.id){drill=if(drill==b.id)null else b.id}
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
            composition.evidence.forEach{e->YLink(listOfNotNull(componentLabel(e.kind),e.originalPeriod,e.amount?.amount,e.sourceRef,
                e.locations.joinToString{"p."+it.page}).joinToString(" · "),{
                    onClose();vm.openCommandStatement(s.book.id,CommandStatementSource(e.batchId,e.rowId,e.index))
                })}
            composition.unknown.forEach{issue->YText(reviewIssue(issue),12,color=LocalYohaku.current.warm)}
            detail.pendingRows.forEach{key->
                val row=source?.file?.rows?.find{it.row_id==key}
                if(row!=null)YLink(word("待核","要照合")+" · "+row.summary,{onClose();vm.openCommandStatement(s.book.id,CommandStatementSource(source.batch.id,key,null))})
                else YText(word("待核","要照合")+" · "+key,13)
            }
            if(history.isNotEmpty())ThemeAuditPanel(word("凭据修订记录","証憑の改訂履歴")){
                history.forEach{r->YText("v"+r.version+" · "+r.paymentDate+" · "+(s.accounts.find{it.id==r.paymentAccountId}?.name?:"—")+" · "+amount(r.amountMinor),12)}
            }
        }
    }
}

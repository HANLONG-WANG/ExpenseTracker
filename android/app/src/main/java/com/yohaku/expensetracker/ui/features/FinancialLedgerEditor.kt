package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.LocalDate

private fun amount(currency:String,value:Long?)=value?.let{Money(Currency.valueOf(currency),it).decimal.toPlainString()}.orEmpty()
private fun money(currency:String,value:String)=value.takeIf{it.isNotBlank()}?.let{Money.parse(it,Currency.valueOf(currency))}
@Serializable private data class BorrowingDraft(
    val name:String="",val mode:String=FinanceMode.FIXED_LOAN.name,val principal:String="",val date:String,
    val funds:String?=null,val received:String="",val withheld:String="",val withheldBase:String="",
    val separatePayer:String?=null,val separate:String="",val separateBase:String="",val note:String="",val receivedDate:String?=null
)

@Composable internal fun FinancialBorrowingEditor(s:BookSnapshot,account:AccountEntity,vm:AppViewModel,onClose:()->Unit,opening:Boolean=false,contract:DebtContractEntity?=null,eventId:String?=contract?.fundingEventId,statementSeed:StatementSupplementSeed?=null) {
    FinancialDraftHost(s,FinancialDraftContext("BORROW",account.id,targetId=eventId,contractId=contract?.id,opening=opening,statement=statementSeed),vm,onClose){FinancialBorrowingEditorContent(s,account,vm,onClose,opening,contract,eventId,statementSeed)}
}

@Composable private fun FinancialBorrowingEditorContent(s:BookSnapshot,account:AccountEntity,vm:AppViewModel,onClose:()->Unit,opening:Boolean=false,contract:DebtContractEntity?=null,eventId:String?=contract?.fundingEventId,statementSeed:StatementSupplementSeed?=null) {
    val graph by vm.financialState.collectAsStateWithLifecycle()
    val previousMode=eventId?.let{source->graph?.plans?.firstOrNull{it.active && it.sourceEventId==source}?.mode}
    val original=eventId?.let{id->s.events.firstOrNull{it.id==id}}
    val legacyReceipt=if(contract==null&&original!=null)s.storedPostings.firstOrNull{it.eventId==original.id&&it.deltaMinor>=0&&s.accounts.any{a->a.id==it.accountId&&!AccountType.valueOf(a.type).debt}}else null
    var encoded by financialField("encoded"){vm.repository.json.encodeToString(
        BorrowingDraft(contract?.name?:original?.merchant.orEmpty(),contract?.mode?:previousMode?:FinanceMode.CREDIT_LINE.name,amount(account.currency,contract?.principalMinor?:original?.amountMinor),contract?.date?:original?.date?:if(opening)account.openingDate else LocalDate.now(vm.repository.clock).toString(),
            (contract?.fundingAccountId?:legacyReceipt?.accountId),amount(s.accounts.firstOrNull{it.id==(contract?.fundingAccountId?:legacyReceipt?.accountId)}?.currency?:account.currency,contract?.receivedMinor?:legacyReceipt?.deltaMinor),amount(account.currency,contract?.withheldFeeMinor),amount(s.book.currency,contract?.withheldFeeBaseMinor),contract?.separateFeeAccountId,
            amount(s.accounts.firstOrNull{it.id==contract?.separateFeeAccountId}?.currency?:account.currency,contract?.separateFeeMinor),amount(s.book.currency,contract?.separateFeeBaseMinor),original?.note.orEmpty(),eventId?.let{id->s.storedPostings.firstOrNull{it.id==id+":received"}?.date?.takeIf{it!=original?.date}}).let{draft->
            if(statementSeed==null)draft else {
                val seed=statementSeed.borrowingSeed(account.currency)
                draft.copy(name=seed.name,note=seed.name,date=seed.date,receivedDate=seed.receivedDate,
                    funds=seed.funds,received=seed.received,principal=seed.principal)
            }
        }
    )}
    val d=vm.repository.json.decodeFromString<BorrowingDraft>(encoded)
    fun update(v:BorrowingDraft){encoded=vm.repository.json.encodeToString(v)}
    val funds=s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}
    val currency=s.accounts.firstOrNull{it.id==d.funds}?.currency?:account.currency
    val today=LocalDate.now(vm.repository.clock).toString()
    val candidate=graph?.poolBillingCandidate(account,FinanceMode.CREDIT_LINE,maxOf(today,d.date),ruleDate=d.date)
    val hasPool=graph?.plans.orEmpty().any{it.accountId==account.id && it.active && it.origin=="POOL"}
    val members=graph?.plans.orEmpty().filter{it.accountId==account.id && it.active && it.mode==FinanceMode.CREDIT_LINE.name}
    var createPool by financialField("createPool"){false}
    var adopt by financialField("adoptPool"){false}
    var poolOpening by financialField("poolOpening"){if(account.openingMinor==0L)"0" else ""}
    var firstDate by financialField<String?>("poolFirstDate"){null}
    val firstPayment=firstDate?:candidate?.payment?.toString()
    val feeCurrency=s.accounts.firstOrNull{it.id==(d.separatePayer?:d.funds)}?.currency?:currency
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val review by vm.financialLedgerReview.collectAsStateWithLifecycle()
    val formScroll=rememberScrollState();val reviewScroll=rememberScrollState()
    LaunchedEffect(review){if(review!=null)reviewScroll.scrollTo(0)}
    val r=review?.takeIf{it.borrowingInput?.accountId==account.id&&it.before.ledger.book.id==s.book.id}
    FinancialFlow(if(opening)word("补充期初借款合同","期首の借入契約を補完")else word("实际借入","実際の借入"),step=if(r!=null)1 else 0,
        onClose={vm.financialLedgerReview.value=null;onClose()},onBack={vm.financialLedgerReview.value=null},
        scrollState=if(r!=null)reviewScroll else formScroll,
        showActions=r!=null,actions={if(r!=null)FinancialLedgerReviewActions(r,vm,onClose)}) {
        if(r!=null){FinancialLedgerReviewContent(r,vm,onClose);return@FinancialFlow}
        FinancialDraftNotice()
        statementSeed?.let{StatementFundingSource(s,it)}
        FinancialReviewSection(account.name){YText(if(opening)word("期初欠款已包含在账户余额中，此处只补充合同，不再次增加本金或到账。","期首債務は口座残高に含まれています。契約のみ補完し、元金・入金を再加算しません。")else word("合同本金、实际到账与费用分别记录。未知费用留空，不把到账差额自动当作费用。","契約元金・実入金・手数料を分けて記録します。不明な手数料は空欄にし、入金差額から推定しません。"),11)}
        YField(word("合同名称","契約名"),d.name,{update(d.copy(name=it))})
        var more by financialField("moreModes"){d.mode==FinanceMode.FIXED_LOAN.name}
        YButton(word("更多借款方式","その他の借入方式"),{more=!more})
        if(!more)YText(financeLabel(d.mode),12)
        if(more)YSelect(word("借款模式","借入方式"),d.mode,listOf(FinanceMode.FIXED_LOAN,FinanceMode.CREDIT_LINE).map{it.name to financeLabel(it.name)},{update(d.copy(mode=it))})
        YField(word("合同本金","契約元金")+" · "+account.currency,d.principal,{update(d.copy(principal=it))},numeric=true)
        YDateFields(listOf(YDateField("date",word("借入日期","借入日"),d.date)),dateOwner,{dateOwner=it},{_,v->update(d.copy(date=v))})
        if(!opening) {
            if(statementSeed!=null||d.receivedDate!=null)YDateFields(listOf(YDateField("receipt",word("实际到账日","実入金日"),d.receivedDate?:d.date)),dateOwner,{dateOwner=it},{_,v->update(d.copy(receivedDate=v))},group="receipt-date")
            YSelect(word("实际到账账户","実際の入金先口座"),d.funds,listOf(null to word("请选择","選択してください"))+funds.map{it.id as String? to (it.name+" · "+it.currency)},{update(d.copy(funds=it,received="",separatePayer=null,separate="",separateBase=""))},columns=2)
            YField(word("实际到账","実入金額")+" · "+currency,d.received,{update(d.copy(received=it))},numeric=true)
            YField(word("预扣费用 / 不明留空","天引手数料・不明なら空欄")+" · "+account.currency,d.withheld,{update(d.copy(withheld=it))},numeric=true)
            if(account.currency!=s.book.currency)YField(word("预扣费用统计金额","天引手数料の集計額")+" · "+s.book.currency,d.withheldBase,{update(d.copy(withheldBase=it))},numeric=true)
            YSelect(word("另付费用账户","別払い手数料の口座"),d.separatePayer,listOf(null to word("同到账账户","入金先と同じ"))+funds.map{it.id as String? to it.name},{update(d.copy(separatePayer=it,separate="",separateBase=""))},columns=2)
            YField(word("另付费用 / 未知留空","別払い手数料・不明なら空欄")+" · "+feeCurrency,d.separate,{update(d.copy(separate=it))},numeric=true)
            if(feeCurrency!=s.book.currency)YField(word("另付费用统计金额","別払い手数料の集計額")+" · "+s.book.currency,d.separateBase,{update(d.copy(separateBase=it))},numeric=true)
            YField(word("备注","メモ"),d.note,{update(d.copy(note=it))})
        }
        if(!opening && d.mode==FinanceMode.CREDIT_LINE.name && !hasPool){
            val available=candidate?.rule?.revolving!=null && firstPayment!=null && candidate.bank!=null
            if(available){
                YToggle(word("同本次到账建立共同月还计划","入金と一緒に共通月払いを設定"),createPool,{createPool=it},Modifier.testTag("borrow-create-pool"))
                if(createPool){
                    YField(word("期初欠款中归入共同月还的本金","共通月払いに含める期首元金"),poolOpening,{poolOpening=it},numeric=true)
                    YDateFields(listOf(YDateField("first",word("首期付款日候选 · 按平台核对","初回返済日の候補・返済先で確認"),requireNotNull(firstPayment))),dateOwner,{dateOwner=it},{_,v->firstDate=v},group="borrow-pool-date")
                    if(members.isNotEmpty())YToggle(word("确认并入已有计划","既存の予定を統合する"),adopt,{adopt=it})
                }
            }else YText(word("本次可只记到账。共同月还还需核对以下资料。","入金だけ記録できます。共通月払いには次の情報を確認してください。"),12)
            if(!available)YText(listOfNotNull(if(candidate?.rule?.revolving==null)word("月还规则","月額条件")else null,
                if(firstPayment==null)word("首期付款日","初回返済日")else null,if(candidate?.bank==null)word("付款账户","引落口座")else null).joinToString(" · "),12)
        }
        YButton(word("预览借入记录","借入記録を確認"),{vm.execute {
            val input=FinancialBorrowingInput(account.id,d.name,FinanceMode.valueOf(d.mode),requireNotNull(money(account.currency,d.principal)),d.date,
                if(opening)null else d.funds,if(opening)null else money(currency,d.received),if(opening)null else money(account.currency,d.withheld),if(opening)null else money(s.book.currency,d.withheldBase),
                if(opening)null else d.separatePayer,if(opening)null else money(feeCurrency,d.separate),if(opening)null else money(s.book.currency,d.separateBase),opening,eventId,contract?.id,d.note,d.receivedDate)
            vm.financialReviewRefreshed.value=false;vm.financialLedgerReview.value=vm.repository.previewBorrowing(s.book.id,input,if(createPool && candidate?.bank!=null && firstPayment!=null && candidate.rule?.revolving!=null && !hasPool && !opening && d.mode==FinanceMode.CREDIT_LINE.name){
                val seed=requireNotNull(candidate)
                val rule=requireNotNull(seed.rule)
                val start=LocalDate.parse(maxOf(account.openingDate,rule.effectiveFrom))
                val payment=LocalDate.parse(requireNotNull(firstPayment))
                require(payment>=LocalDate.parse(d.date)){"首期付款日早于借入日 / 初回返済日が借入日より前です"}
                val rows=monthlyCandidates(12,start,payment,seed.end?.coerceIn(start,payment)?:payment,rule,FinanceMode.CREDIT_LINE)
                FinancialPredictionInput(account.id,account.name,FinanceMode.CREDIT_LINE,FinancialScheduleTerms(account.openingDate,rows.map{it.first},rows.map{it.second},firstPeriodNumber=seed.number),
                    paymentAccountId=seed.bank,pool=FinancialPoolInput(requireNotNull(money(account.currency,poolOpening)){"请填写归入共同月还的期初本金 / 共通月払いに含める期首元金を入力してください"}.minor,PoolSourceDate.TRANSACTION,adoptExisting=adopt,
                    minimumPaymentOnly=rule.revolving?.percentagePayment!=null && rule.revolving.interest.issues().isNotEmpty()))
            }else null)
        }},Modifier.testTag("finance-borrow-preview"),primary=true,enabled=!busy)
    }
}

@Composable internal fun repaymentTypeLabel(type:RepaymentType)=when(type){RepaymentType.NORMAL->word("正常还款","通常返済");RepaymentType.PARTIAL->word("部分还款","一部返済");RepaymentType.EARLY->word("提前还款","繰上返済");RepaymentType.SETTLEMENT->word("结清","完済")}

@Composable internal fun FinancialLedgerReviewContent(r:FinancialLedgerReview,vm:AppViewModel,onClose:()->Unit,afterTargets:@Composable ()->Unit={}) {
    val refreshed by vm.financialReviewRefreshed.collectAsStateWithLifecycle()
    val draftSession=LocalFinancialDraft.current
    val seed=draftSession?.context?.statement
    var issue by remember(r,seed){mutableStateOf<String?>(null)}
    LaunchedEffect(r,seed){
        draftSession?.statementTrial=null
        if(draftSession!=null && seed!=null && seed.batchId!=null)try{
            val action=StatementAction.Form(seed.row.row_id,requireNotNull(r.change),seed,financial=r)
            draftSession.statementTrial=vm.repository.previewStatementActions(seed.bookId,seed.batchId,listOf(action))
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){issue=e.message}
    }
    issue?.let{YText(bilingual(it),12,color=LocalYohaku.current.warm)}
    draftSession?.statementTrial?.takeIf{(it.actions.singleOrNull() as? StatementAction.Form)?.financial===r}?.let{ReviewImpactPanel(it.impact)}
    DeclarationImpact(if(seed!=null)draftSession.statementTrial?.affectedDeclarations.orEmpty() else r.affectedDeclarations,r.before.ledger)
    if(refreshed)FinanceRefreshed()
    r.borrowingInput?.let{input->
        FinancialChangeSummary {
            YText(input.name,18)
            val unknown=word("未知","不明")
            RecordFacts(listOf(word("合同本金","契約元金") to input.principal.display()))
            if(input.mode==FinanceMode.CREDIT_LINE && !input.opening){
                val impact=r.planImpacts.firstOrNull{it.original.origin=="POOL"}
                val pool=r.firstPool?:impact?.forecast
                val memberPlans=r.before.finance.plans.filter{it.accountId==input.accountId && it.mode==input.mode.name && it.active}.map{it.id}.toSet()
                val beforeBills=r.before.finance.bills.filter{it.active && it.planId in memberPlans}
                val today=LocalDate.now(vm.repository.clock).toString()
                val afterBills=(pool?.bills.orEmpty()+pool?.input?.pool?.facts?.retained.orEmpty().map{it.bill}).distinctBy{it.id}
                val next=afterBills.filter{it.active && it.date>=today}.minByOrNull{it.date}
                val old=beforeBills.filter{it.date==next?.date}.takeIf{it.isNotEmpty()}?.sumOf{it.totalMinor}
                val nextAmount=next?.let{b->afterBills.filter{it.active && it.date==b.date}.sumOf{it.totalMinor}}
                val currency=input.principal.currency
                val rule=next?.ruleVersionId?.let{id->r.before.finance.rules.firstOrNull{it.id==id}}
                val amount=nextAmount?.let{Money(currency,it).display()}?:unknown
                val delta=r.balances.firstOrNull{it.account.id==input.accountId}?.let{it.after-it.before}?:0L
                FinancialReviewSection(word("共同月还","共通月払い"),Modifier.testTag("borrow-pool-summary")){
                    if(pool!=null){
                        RecordFacts(listOf(word("实际到账","実入金額") to (input.received?.display()?:unknown),
                            word("共同本金增量","共通元金の増減") to Money(currency,delta).display(),
                            word("每月固定日","毎月の返済日") to (rule?.definition()?.billing?.paymentDay?.let{if(it==31)word("月末","月末")else word("${it}日","${it}日")}?:unknown),
                            word("下次预计月还","次回の予測月額") to ((old?.let{Money(currency,it).display()}?:if(r.firstPool!=null && pool.input.pool?.openingMinor==0L && r.before.ledger.contracts.none{it.accountId==input.accountId})Money(currency,0).display() else unknown)+" → "+amount)))
                        next?.basisJson?.let{vm.repository.json.decodeFromString<FinancialCalculationBasis>(it)}?.minimumBasisMinor?.let{n->
                            val percent=rule?.definition()?.revolving?.percentagePayment
                            val rate=percent?.tiers?.firstOrNull{it.upToMinor==null || n<=it.upToMinor}?.rate?.toBigDecimal()
                            if(rate!=null)YText(Money(currency,n).display()+" × "+rate.movePointRight(2).stripTrailingZeros().toPlainString()+"% = "+
                                java.text.DecimalFormat("#,##0.####",java.text.DecimalFormatSymbols(java.util.Locale.JAPAN)).format(Money(currency,n).decimal.multiply(rate))+" → "+amount,12)
                        }
                        if(old!=null && old==nextAmount)YText(word("月还额不变","月額は変わりません"),12)
                        rule?.let{YText("v${it.version} · "+(it.definition().revolving?.percentagePayment?.source?.let{s->financeLabel(s.name)}?:word("账户规则","口座の条件")),12)}
                        next?.let{YText(word("候选付款日","返済日候補")+" · "+it.date+" · "+(if(rule?.definition()?.billing?.shiftHolidays==true)word("节假日顺延，以平台日期为准","祝日は翌営業日。返済先の日付を確認")else word("以平台日期为准","返済先の日付を確認")),11)}
                        (pool.calculation as? Calculation.Incomplete)?.let{FinancialReadiness(RuleReadiness.Incomplete(it.fields))}
                    }else YText(word("只记到账，未建立新计划","入金を記録し、新しい予定は作成しません"),12)
                }
            }
            if(!input.opening)RecordFacts(listOf(word("实际到账日","実入金日") to r.change!!.postings.first{it.id.endsWith(":received")}.date,word("实际到账","実入金額") to (input.received?.display()?:unknown),
                word("预扣费用","天引手数料") to (input.withheldFee?.display()?:unknown),word("另付费用","別払い手数料") to (input.separateFee?.display()?:unknown)))
        }
    }
    r.repaymentInput?.let{input->
        FinancialRepaymentSummary(word("分配目标与待付变化","充当先・未払額の変化"),"finance-repay-review-targets") {
            val currency=Currency.valueOf(r.after.accounts.first{it.id==input.debtAccountId}.currency)
            val unknown=word("未知","不明")
            fun value(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
            val today=LocalDate.now(vm.repository.clock).toString()
            val changedPlans=r.planImpacts.filter{it.updatesPrediction}
            val graph=r.before.finance.copy(plans=r.before.finance.plans.map{p->changedPlans.find{it.original.id==p.id}?.forecast?.plan?:p},repayments=r.after.repayments,repaymentAllocations=r.after.repaymentAllocations,
                bills=r.before.finance.bills.filter{b->changedPlans.none{it.original.id==b.planId}}+changedPlans.flatMap{it.nextBills})
            fun summary(s:BookSnapshot,f:FinancialGraph):FinancialAccountSummary {
                val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
                return s.financialAccountSummary(f,input.debtAccountId,today,stale)
            }
            val before=remember(r){summary(r.before.ledger,r.before.finance)}
            val after=remember(r){summary(r.after,graph)}
            val source=r.after.accounts.first{it.id==input.sourceAccountId}
            val cashBefore=Money(input.paid.currency,r.before.ledger.balance(source))
            val cashAfter=Money(input.paid.currency,r.after.balance(source))
            RecordFacts(listOf(source.name+"\n"+word("付款账户余额","支払口座残高") to (cashBefore.display()+" → "+cashAfter.display())))
            val reusesDebit=cashBefore==cashAfter && r.before.ledger.storedPostingsByEvent[input.eventId].orEmpty().any{
                it.accountId==source.id && it.currency==input.paid.currency.name && it.deltaMinor== -input.paid.minor
            }
            if(reusesDebit)YText(if(source.type==AccountType.BANK.name)
                word("复用已记的银行扣款，余额不变","記録済みの引落を使うため、残高は変わりません")
                else word("复用已记的付款，余额不变","記録済みの支払を使うため、残高は変わりません"),12)
            if(cashAfter.minor<0){
                YText(word("扣款后余额为负","引落後の残高がマイナスです")+" · "+cashAfter.display(),13,color=LocalYohaku.current.warm)
            }
            val firstGap by produceState<String?>(null,r){
                val rates=vm.referenceRates.store.referenceRateCache().rates
                fun first(s:BookSnapshot,f:FinancialGraph):String? {
                    val day=LocalDate.parse(today)
                    val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
                    return s.cashTimeline(f,day,day.plusDays(90),stale,rates).accountRisks().find{it.opening.account.id==source.id}?.firstRiskDate
                }
                val previous=first(r.before.ledger,r.before.finance)
                value=first(r.after,graph)?.takeIf{it>today && (previous==null||it<previous)}
            }
            firstGap?.let{YText(word("首次资金缺口提前至","最初の資金不足が早まります")+" "+it+" · "+source.name,13,color=LocalYohaku.current.warm)}
            val debt=r.after.accounts.first{it.id==input.debtAccountId}
            RecordFacts(listOf(word("账户剩余本金","口座の残元金") to (value(r.before.ledger.balance(debt))+" → "+value(r.after.balance(debt)))))
            for(req in after.requests.filter{q->input.allocations.any{it.billId in q.covered}}){
                val prior=before.requests.find{it.request.requestId==req.request.requestId}
                RecordFacts(listOf((req.request.originalPeriod+" · "+word("整期仍需备款","期間の準備残額")) to (value(prior?.minor)+" → "+value(req.minor))))
            }
            if(r.change?.repayment?.clearingSource==ClearingSource.NONE&&input.cashOnly)
                YText(word("本次只记扣款，不会减少欠款。","今回は出金のみ記録し、債務は減りません。"),13,color=LocalYohaku.current.warm)
            val settledFees=input.allocations.filter{it.finalBillFeeMinor!=null}
            if(settledFees.isNotEmpty()){
                val saved=settledFees.mapNotNull{a->before.rows.find{it.bill.id==a.billId}?.let{row->
                    r.before.ledger.billOutstanding(row.bill,input.eventId).feeMinor?.let{(it-a.interestMinor!!-a.feeMinor!!).coerceAtLeast(0)}
                }}.sum()
                YText(word("按实际息费结清 ${settledFees.size} 期","実際の利息・手数料で ${settledFees.size} 回分を完済"),13)
                if(saved>0)YText(word("减免息费，不计支出","免除された利息・手数料（支出に含めません）")+" · "+value(saved),13,color=LocalYohaku.current.accent)
            }
            r.clearingNote?.takeIf{r.change?.repayment?.clearingSource!=ClearingSource.NONE||input.cashOnly}?.let{YText(word(it.substringBefore(" / "),it.substringAfter(" / ")),13,color=LocalYohaku.current.warm)}
            for(prior in r.priorPayments){
                val payment=requireNotNull(prior.repayment)
                RecordFacts(listOf(word("同时修订的实扣","同時に更新する支払")+" · "+prior.event.date to value(prior.event.amountMinor),
                    word("本金 / 息费","元金 / 利息・手数料") to (value(payment.principalMinor)+" / "+value(payment.interestMinor!!+payment.feeMinor!!))))
            }
            val billIds=(input.allocations.mapNotNull{it.billId}+r.priorPayments.flatMap{c->c.repaymentAllocations.mapNotNull{it.billId}}).toSet()
            val bills=r.before.finance.bills.filter{it.id in billIds}
            if(bills.isNotEmpty()){
                val remaining=bills.map{r.after.billOutstanding(graph.bills.find{next->next.id==it.id}?:it)}
                val settled=remaining.count{it.settled}
                val partial=remaining.count{!it.settled && (it.paidPrincipalMinor>0 || it.paidFeeMinor>0)}
                val unpaid=bills.size-settled-partial
                YText(if(settled==1 && bills.size==1)word("1 笔账单已结清","請求 1 件を精算済み")
                    else if(settled==bills.size)word("${bills.size} 笔账单全部结清","請求 ${bills.size} 件すべて精算済み")
                    else listOfNotNull(word("已结清 $settled 笔","精算済み ${settled} 件").takeIf{settled>0},
                        word("部分结清 $partial 笔","一部支払済み ${partial} 件").takeIf{partial>0},
                        word("待付 $unpaid 笔","未払い ${unpaid} 件").takeIf{unpaid>0}).joinToString(" · "),14)
            }
            var expanded by remember(r){mutableStateOf(false)}
            if(input.allocations.isNotEmpty())YDisclosure(word("逐笔明细","充当の明細"),expanded,{expanded=!expanded},toggleTag="finance-repay-review-expand",
                summary=word("${input.allocations.size} 项","${input.allocations.size} 件"))
            {input.allocations.forEachIndexed{index,a->
                val theme=LocalYohaku.current
                val frame=when(theme.id){
                    "journal"->Modifier.drawBehind{drawLine(theme.accent,Offset.Zero,Offset(0f,size.height),2.dp.toPx())}.padding(start=10.dp,top=4.dp,bottom=8.dp)
                    "objects"->Modifier.background(theme.surface,RoundedCornerShape(9.dp)).padding(10.dp)
                    else->Modifier.drawBehind{drawLine(theme.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(vertical=9.dp)
                }
                Column(Modifier.fillMaxWidth().testTag("repayment-review-row-$index").then(frame),verticalArrangement=Arrangement.spacedBy(4.dp)){

                a.billId?.let{id->r.before.finance.bills.first{it.id==id}.let{b->
                    YText(r.before.finance.plans.first{it.id==b.planId}.let{billDetailName(it.name,it.origin)}+" · "+word("第${b.number}期","第${b.number}回")+" · "+b.date,12)
                    val prior=before.rows.find{it.bill.id==id}
                    val next=after.rows.find{it.bill.id==id}
                    val outstandingBefore=r.before.ledger.billOutstanding(b).knownTotalMinor
                    val outstandingAfter=r.after.billOutstanding(next?.bill?:b).knownTotalMinor
                    RecordFacts(listOf(word("账单待付","請求残額") to (value(outstandingBefore)+" → "+value(outstandingAfter))))
                    if(prior?.rollingMinor!=outstandingBefore || next?.rollingMinor!=outstandingAfter)
                        RecordFacts(listOf(word("本目标仍需备款","この対象の準備残額") to (value(prior?.rollingMinor)+" → "+value(next?.rollingMinor))))
                }}
                a.contractId?.let{id->r.before.finance.contracts.first{it.id==id}.let{c->
                    YText(c.name,12)
                    RecordFacts(listOf(word("合同剩余本金","契約の残元金") to (value(r.before.ledger.contractRemaining(r.before.finance,c))+" → "+value(r.after.contractRemaining(r.before.finance.copy(contracts=r.after.contracts,repayments=r.after.repayments,repaymentAllocations=r.after.repaymentAllocations),c)))))
                }}
                if(a.credited==null && listOf(a.principalMinor,a.interestMinor,a.feeMinor).any{it==null})
                    YText(word("本目标可抵额待核，暂保留备款。","この対象の充当額は要確認です。準備額を維持します。"),12,color=LocalYohaku.current.warm)
                if(a.credited!=null && input.paid.currency!=currency && input.received==null && input.explainedInSource==null)
                    YText(word("实际换算待核，此目标暂保留备款。","実際の換算額を要確認。この対象の準備額を維持します。"),12,color=LocalYohaku.current.warm)
                a.credited?.let{RecordFacts(listOf(word("目标可抵额","対象の充当可能額") to it.display(),word("归属依据","帰属の根拠") to a.creditEvidence.orEmpty()))}
                a.finalBillFeeMinor?.let{YText(word("本期结清 · 累计实付息费","完済・この回の支払利息と手数料の累計")+" · "+value(it),12)}
                YText(repaymentComposition(value(a.principalMinor),value(a.interestMinor),value(a.feeMinor)),12)
                }
            }}
            if(input.allocations.isEmpty())YText(word("未分配到具体账单或合同","個別の請求・契約に未充当"),12)
        }
        afterTargets()
    }
    r.repaymentInput?.let{input->
        FinancialRepaymentSummary(word("付款与清偿","支払・返済確定"),"finance-repay-review-summary") {
            YText(clearingLabel(requireNotNull(r.change?.repayment).clearingSource),12,color=LocalYohaku.current.accent)
            RecordFacts(listOf(word("实际付款账户","実際の支払口座") to r.after.accounts.first{it.id==input.sourceAccountId}.name,
                word("实际扣款","実出金額") to input.paid.display(),word("实际付款日期","実際の支払日") to input.date))
            val unknown=word("未知","不明")
            RecordFacts(listOf(word("实付利息","実支払利息") to (input.interest?.display()?:unknown),
                word("平台费用","返済先手数料") to (input.fee?.display()?:unknown),
                word("付款端费用","出金側手数料") to (input.sourceFee?.display()?:unknown)))
            val payment=requireNotNull(r.change?.repayment)
            val debtCurrency=Currency.valueOf(r.after.accounts.first{it.id==input.debtAccountId}.currency)
            val reduction=r.balances.firstOrNull{it.account.id==input.debtAccountId}?.let{Math.subtractExact(it.before,it.after)}?:0L
            RecordFacts(listOf(word("清偿金额","返済充当額") to (input.received?.display()?:unknown),
                word("本次本金减少额","今回の元金減少額") to Money(debtCurrency,reduction).display(),
                word("清偿日期","返済確定日") to (payment.clearingDate?:unknown)))
            payment.periodCreditMinor?.let{RecordFacts(listOf(word("本期未指定账单","期間のみの充当額") to Money(input.paid.currency,it).display()))}
            payment.platformConfirmationDate?.let{RecordFacts(listOf(word("平台确认日","返済先の確認日") to it))}
            PaymentDifferenceFacts(payment,input.paid.currency)
            if(input.eventId!=null)YText(word("修订已有付款，请按下方前后值核对资金变化。","既存の支払を修正します。下の変更前後で資金の変化をご確認ください。"),11)

        }
    }
    val otherBalances=r.balances.filter{it.account.id!=r.repaymentInput?.sourceAccountId && it.account.id!=r.repaymentInput?.debtAccountId}
    if(r.repaymentInput==null || otherBalances.isNotEmpty() || r.expenses.isNotEmpty())
        ThemeSection(word("余额与支出变化","残高・支出の変化"))
    if(r.repaymentInput==null && r.balances.isEmpty())YText(word("实际账户余额不变","実際の口座残高は変わりません"),12)
    val changes=otherBalances.map{b->b.account.name to (Money(Currency.valueOf(b.account.currency),b.before).display()+" → "+Money(Currency.valueOf(b.account.currency),b.after).display())}+
        r.expenses.map{e->e.month+" · "+word("预算支出","予算支出") to (Money(Currency.valueOf(r.after.book.currency),e.beforeMinor).display()+" → "+Money(Currency.valueOf(r.after.book.currency),e.afterMinor).display())}
    if(changes.isNotEmpty())RecordFacts(changes)
    if(r.repaymentInput!=null)FinancialLedgerPlanImpacts(r)
    if(r.limitImpacts.isNotEmpty()) {
        ThemeSection(word("额度预计变化","利用枠の予測変化"))
        r.limitImpacts.forEach{impact->
            val currency=Currency.valueOf(impact.account.currency)
            fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:"?"
            YText(impact.account.name,14)
            RecordFacts(listOf(word("≈ 预计可用 / 共享约束后","≈ 予測利用可能額・共通枠適用後") to (amount(impact.before.effectiveTotalMinor)+" → "+amount(impact.after.effectiveTotalMinor))))
            impact.after.issues.forEach{YText(limitLabel(it),12,color=LocalYohaku.current.warm)}
        }
        YText(word("预计额度不是现金，也不代表平台已恢复可用额度。","予測枠は現金ではなく、返済先での回復確定も意味しません。"),11)
    }
    if(r.repaymentInput==null)FinancialLedgerPlanImpacts(r)
    FinancialFullDetails {
        r.contract?.let{FinancialBorrowingFacts(r.after,it)}
    r.repaymentInput?.let{input->
        ThemeSection(word("完整付款资料","支払の全情報"))
        YText(repaymentTypeLabel(input.type),14)
        FinancialRepaymentFacts(r.after,r.change!!.event,r.change.repayment!!)
    }

    }
}

@Composable internal fun repaymentComposition(principal:String,interest:String,fee:String)=
    word("本金 $principal · 利息 $interest · 费用 $fee","元金 $principal · 利息 $interest · 手数料 $fee")

@Composable internal fun clearingLabel(source:ClearingSource)=when(source){
    ClearingSource.NONE->word("仅记录实扣","実出金のみ記録")
    ClearingSource.DERIVED->word("按实扣推导，已入账清偿","実出金から算出し、返済に計上")
    ClearingSource.PLATFORM->word("平台已确认清偿","返済先が返済を確定")
}

@Composable internal fun FinancialRepaymentFacts(s:BookSnapshot,event:EventEntity,p:FinancialRepaymentEntity,vm:AppViewModel?=null) {
    val debt=s.accounts.first{it.id==p.debtAccountId}
    val unknown=word("未知","不明")
    fun value(n:Long?)=n?.let{Money(Currency.valueOf(debt.currency),it).display()}?:unknown
    YText(clearingLabel(p.clearingSource),12,color=LocalYohaku.current.accent)
    RecordFacts(listOf(word("实际扣款","実出金額") to Money(Currency.valueOf(event.currency),event.amountMinor).display(),word("还款目标","返済先") to debt.name,word("清偿金额","返済充当額") to value(p.receivedMinor),word("清偿本金","返済元金") to value(p.principalMinor),word("实付利息","実支払利息") to value(p.interestMinor),word("平台费用","返済先手数料") to value(p.feeMinor),word("清偿日期","返済確定日") to (p.clearingDate?:word("待确认","未確定")),word("总扣款内含付款端费用","実出金総額に含む出金側手数料") to (p.sourceFeeMinor?.let{Money(Currency.valueOf(event.currency),it).display()}?:word("未知","不明"))))
    PaymentDifferenceFacts(p,Currency.valueOf(event.currency))
    if(vm!=null&&p.unexplainedMinor!=null&&p.unexplainedMinor!=0L)StatementEvidenceLink(vm,StatementImportSeed(s.book.id,event.accountId,
        "",
        month=event.date.take(7),paymentDate=event.date))
    p.linkedTransferEventId?.let{RecordFacts(listOf(word("先前的换汇或转账","先行する両替・振替") to transferLabel(s,it)))}
}

@Composable private fun PaymentDifferenceFacts(payment:FinancialRepaymentEntity,source:Currency) {
    val difference=payment.unexplainedMinor?.let{Money(Currency.valueOf(requireNotNull(payment.unexplainedCurrency)),it).display()}
    RecordFacts(buildList {
        payment.explainedInSourceMinor?.let{add(word("实收或已知组成折合付款币种","受取額・既知内訳の支払通貨換算額") to Money(source,it).display())}
        add(word("付款与清偿之差","支払と充当の差額") to (difference?:word("尚未说明","未記入")))
        payment.paymentEvidence?.let{add(word("付款核对凭据","支払照合の根拠") to it)}
    })
}

@Composable internal fun FinancialBorrowingFacts(s:BookSnapshot,c:DebtContractEntity) {
    val unknown=word("未知","不明")
    fun display(currency:String,n:Long?)=n?.let{Money(Currency.valueOf(currency),it).display()}?:unknown
    RecordFacts(listOf(word("合同本金","契約元金") to display(c.currency,c.principalMinor),word("借款模式","借入方式") to financeLabel(c.mode),word("借入日期","借入日") to c.date))
    if(c.fundingEventId==null)YText(word("期初合同 · 不产生新的资金变动","期首契約・新しい資金変動は発生しません"),11)
    else {
        val funds=s.accounts.first{it.id==c.fundingAccountId}
        RecordFacts(listOf(word("实际到账账户","実際の入金先口座") to funds.name,word("实际到账日","実入金日") to (s.storedPostingsByEvent[c.fundingEventId]?.firstOrNull{it.id.endsWith(":received")}?.date?:c.date),word("实际到账","実入金額") to display(funds.currency,c.receivedMinor),word("预扣费用","天引手数料") to display(c.currency,c.withheldFeeMinor),word("另付费用","別払い手数料") to display(s.accounts.firstOrNull{it.id==c.separateFeeAccountId}?.currency?:funds.currency,c.separateFeeMinor)))
    }
}

@Composable internal fun FinancialLedgerReviewActions(r:FinancialLedgerReview,vm:AppViewModel,onClose:()->Unit,enabled:Boolean=true,onStale:()->Unit={}) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val seed=draftSession.context.statement
    val trial=draftSession.statementTrial?.takeIf{(it.actions.singleOrNull() as? StatementAction.Form)?.financial===r}
    YButton(word("确认保存实际记录","実際の記録を保存"),{var saved=false;vm.execute(onSuccess={
            if(saved){
                onClose()
                vm.financialRecordSaved(seed)
            }
        }) {
            saved=commitFinancialDraft(draftSession){
                if(seed?.batchId!=null)r.change?.event?.id?.takeIf{vm.repository.commitStatementActions(requireNotNull(trial))}
                else vm.repository.commitFinancialLedger(r)
            }!=null
            if(saved)vm.financialLedgerReview.value=null else {
                vm.financialLedgerReview.value=if(r.borrowingInput!=null && r.firstPool==null)vm.repository.previewBorrowing(r.before.ledger.book.id,r.borrowingInput)else null
                onStale()
                vm.financialReviewRefreshed.value=true
            }
        }},Modifier.testTag("finance-ledger-confirm"),primary=true,enabled=enabled&&(r.firstPool==null || r.firstPool.calculation is Calculation.Ready)&&!busy&&(seed?.batchId==null||trial!=null))
}

package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.time.LocalDate

@Serializable private data class PoolAdoptedFeeDraft(val arrangementId:String,val date:String,val included:Boolean=false,val waived:String="0")

@Serializable private data class PoolPeriodDraft(override val date:String,override val start:String,override val end:String,val calendarId:String=java.util.UUID.randomUUID().toString(),override val typed:Set<String> = emptySet()):DatedPeriod

@Composable internal fun FinancialPoolEditor(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,old:FinancialPlanEntity?,vm:AppViewModel,onClose:()->Unit,onBill:((String)->Unit)?=null,onRule:(()->Unit)?=null) {
    FinancialDraftHost(s,FinancialDraftContext("POOL",a.id,targetId=old?.id),vm,onClose){FinancialPoolEditorContent(s,a,f,old,vm,onClose,onBill,onRule)}
}

@Composable private fun FinancialPoolEditorContent(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,old:FinancialPlanEntity?,vm:AppViewModel,onClose:()->Unit,onBill:((String)->Unit)?,onRule:(()->Unit)?) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val c=Currency.valueOf(a.currency);val mode=if(a.type==AccountType.CREDIT.name)FinanceMode.REVOLVING else FinanceMode.CREDIT_LINE
    val saved=remember(old?.id){old?.termsJson?.let{vm.repository.json.decodeFromString<FinancialPredictionInput>(it)}}
    val candidate=f.poolBillingCandidate(a,mode,LocalDate.now(vm.repository.clock).toString())
    var minimumOnly by financialField("minimumOnly"){saved?.pool?.minimumPaymentOnly ?: (candidate.rule?.revolving?.percentagePayment!=null && candidate.rule.revolving.interest.issues().isNotEmpty())}
    var name by financialField("name"){old?.name?:a.name}
    var opening by financialField("opening"){saved?.pool?.openingMinor?.let{Money(c,it).decimal.toPlainString()}.orEmpty()}
    var sourceDate by financialField("sourceDate"){saved?.pool?.sourceDate?.name}
    var bank by financialField("bank"){if(saved!=null)saved.paymentAccountId else candidate.bank}
    var count by financialField("count"){saved?.terms?.paymentDates?.size?.toString()?:"12"}
    var firstNumber by financialField("firstNumber"){(saved?.terms?.firstPeriodNumber?:candidate.number).toString()}
    var firstStart by financialField("firstStart"){saved?.terms?.accrualWindows?.firstOrNull()?.start?:candidate.start.toString()}
    var firstPay by financialField("firstPay"){saved?.terms?.paymentDates?.firstOrNull()?:candidate.payment?.toString()?:LocalDate.now(vm.repository.clock).toString()}
    var firstEnd by financialField("firstEnd"){saved?.terms?.accrualWindows?.firstOrNull()?.end?:candidate.end?.toString()?:LocalDate.now(vm.repository.clock).toString()}
    val memberPlans=f.plans.filter{it.active&&it.accountId==a.id&&it.mode==mode.name&&it.id!=old?.id}
    val retained=f.bills.filter{b->b.active&&(memberPlans.any{it.id==b.planId}||b.planId==old?.id)&&(b.confirmed||b.date<LocalDate.now(vm.repository.clock).toString()||s.repaymentAllocations.any{it.billId==b.id}||s.billAdjustments.any{it.billId==b.id})}
    fun schedule(count:Int):ScheduleDates {
        val rule=f.rules.cardRule(a.id,firstStart,mode.name)?.definition()?:f.storedRules.billingBase(a.id,firstStart)?.definition()
        // A saved bill in the same month is the period itself, whatever day a rule would suggest.
        val kept=retained.map{it.date}.associateBy{it.take(7)}
        return monthlyCandidates(count,LocalDate.parse(firstStart),LocalDate.parse(firstPay),LocalDate.parse(firstEnd),rule,mode).map{(date,window)->(kept[date.take(7)]?:date) to window}
    }
    var encoded by financialField("encoded"){
        val auto=saved?.terms?.paymentDates?.let{schedule(it.size)}.orEmpty()
        vm.repository.json.encodeToString(saved?.terms?.paymentDates?.mapIndexed{i,d->val w=saved.terms.accrualWindows[i];PoolPeriodDraft(d,w.start,w.end,typed=handSetDates(d,w,auto[i]))}.orEmpty())
    }
    var shareJson by financialField("shareJson"){vm.repository.json.encodeToString(saved?.pool?.unallocatedShares.orEmpty().mapValues{Money(c,it.value).decimal.toPlainString()})}
    var adopt by financialField("adopt"){saved?.pool?.adoptExisting?:false}
    val adoptable=f.adoptedArrangements(a.id,mode.name,true).filter{it.changeFeeMinor>0}
    var adoptedFeeJson by financialField("adoptedFees"){vm.repository.json.encodeToString(adoptable.map{change->
        val previous=saved?.pool?.adoptedFees?.firstOrNull{it.arrangementId==change.id}
        val first=f.bills.filter{it.planId==change.targetPlanId}.minByOrNull{it.number}?.date.orEmpty()
        PoolAdoptedFeeDraft(change.id,previous?.date?:first,previous?.includedInRetained?:false,Money(c,previous?.waivedMinor?:0).decimal.toPlainString())
    })}
    val feeDrafts=vm.repository.json.decodeFromString<List<PoolAdoptedFeeDraft>>(adoptedFeeJson)
    fun fee(row:PoolAdoptedFeeDraft,change:PoolAdoptedFeeDraft.()->PoolAdoptedFeeDraft){adoptedFeeJson=vm.repository.json.edited<List<PoolAdoptedFeeDraft>>(adoptedFeeJson){now->
        now.filter{it.arrangementId!=row.arrangementId}+(now.firstOrNull{it.arrangementId==row.arrangementId}?:row).change()}}
    var calendar by remember{mutableStateOf<YDateSelection?>(null)}
    var review by remember{mutableStateOf<FinancialPredictionReview?>(null)}
    var stale by remember{mutableStateOf(false)}
    val rows=remember(encoded){vm.repository.json.decodeFromString<List<PoolPeriodDraft>>(encoded)}
    val shares=vm.repository.json.decodeFromString<Map<String,String>>(shareJson)
    val busy by vm.busy.collectAsStateWithLifecycle();val form=rememberScrollState();val preview=rememberScrollState()
    LaunchedEffect(review){if(review!=null)preview.scrollTo(0)}
    val t=LocalYohaku.current
    val targets=remember{FormTargets()}
    fun reschedule(release:(Int,String)->Boolean={_,_->false}) {
        val current=vm.repository.json.decodeFromString<List<PoolPeriodDraft>>(encoded)
        encoded=vm.repository.json.encodeToString(mergeSchedule(current,schedule(schedulePeriods(count.periodCount(),current.size)),release){row,date,window,typed->
            row?.copy(date=date,start=window.start,end=window.end,typed=typed)?:PoolPeriodDraft(date,window.start,window.end)})
        calendar=null
    }
    /** Interest cannot start before the books do: move the first period to the opening date and follow from there. */
    fun startAtOpening() {
        firstStart=a.openingDate
        while(firstEnd<firstStart){firstEnd=LocalDate.parse(firstEnd).plusMonths(1).toString();firstPay=LocalDate.parse(firstPay).plusMonths(1).toString()}
        reschedule{_,_->true}
    }
    LaunchedEffect(Unit){if(encoded=="[]"&&candidate.end!=null&&candidate.payment!=null)reschedule()}
    val periods=count.periodCount()?.let(rows::take).orEmpty()
    val missingDates=retained.map{it.date}.distinct().filter{date->periods.none{it.date==date}}.sorted()
    val beforeOpening=periods.any{it.start<a.openingDate}
    val openingMinor=opening.minorOrNull(c)
    val holdsAll=openingMinor!=null&&s.poolHoldsAllDebt(f,a.id,mode.name,openingMinor)
    val unallocated=poolUnallocatedPayments(s,a.id).filter{it.minor>0||it.eventId in shares}
    fun text(n:Long)=Money(c,n).decimal.toPlainString()
    // With no other debt on the account, all of a repayment belongs here until someone says otherwise.
    val resolvedShares=unallocated.associate{p->p.eventId to (shares[p.eventId]?:if(holdsAll)text(p.minor)else null)}
    val feeChanges=f.adoptedArrangements(a.id,mode.name,adopt).filter{it.changeFeeMinor>0}
    fun feeOf(id:String)=feeDrafts.firstOrNull{it.arrangementId==id}?:PoolAdoptedFeeDraft(id,"")
    fun feeBills(date:String)=retained.filter{it.date==date}
    val percentage=candidate.rule?.revolving?.percentagePayment!=null||saved?.pool?.minimumPaymentOnly==true
    val fullPlanIssues=candidate.rule?.revolving?.interest?.issues().orEmpty()
    val scheduleOpen=rememberSaveable{mutableStateOf(false)}
    val gaps=buildList {
        if(openingMinor==null)add(FormGap("opening",word("期初循环欠款","期首のリボ残高")))
        if(sourceDate==null)add(FormGap("source",word("从哪天计入","いつから加えるか")))
        if(count.periodCount()==null)add(FormGap("count",word("期数","回数")))else if(periods.isEmpty())add(FormGap("first",word("第一次扣款","初回の引落")))
        if((firstNumber.toIntOrNull()?:0)<=0)add(FormGap("number",word("第一次是第几期","初回は何回目か")))
        if(missingDates.isNotEmpty()||beforeOpening)add(FormGap("schedule",word("付款日程","支払日程")))
        if(memberPlans.isNotEmpty()&&!adopt)add(FormGap("adopt",word("合并已有的循环计划","既存の循環プランの統合")))
        feeChanges.forEach{change->val row=feeOf(change.id)
            if(periods.none{it.date==row.date})add(FormGap("fees",word("手续费算进哪次","手数料を加える支払日")))
            else if(feeBills(row.date).isNotEmpty()&&!row.included&&(row.waived.minorOrNull(c)?:0)<change.changeFeeMinor)add(FormGap("fees",word("账单是否包含手续费","請求に手数料を含むか")))}
        if(resolvedShares.values.any{it?.minorOrNull(c)==null})add(FormGap("shares",word("还款属于循环的部分","返済のうちリボ分")))
    }
    FinancialFlow(word("循环还款计划","リボ・循環返済プラン"),step=if(review!=null)1 else 0,onClose=onClose,onBack={review=null},
        scrollState=if(review==null)form else preview,actions={
            val r=review
            if(r!=null) {
                YButton(word("保存还款计划","返済プランを保存"),{var ok=false;vm.execute(onSuccess={if(ok)onClose()else{review=null;stale=true}}){ok=commitFinancialDraft(draftSession){vm.repository.commitFinancialPrediction(r)}!=null}},Modifier.testTag("pool-confirm"),primary=true,enabled=!busy&&r.calculation is Calculation.Ready)
            }else {
            FormGapHint(gaps,targets){if(it=="count"||it=="number"||it=="source"&&saved!=null)scheduleOpen.value=true}
            YButton(word("预览","確認する"),{encoded=vm.repository.json.encodeToString(periods);vm.execute {
                val source=PoolSourceDate.valueOf(requireNotNull(sourceDate))
                val initial=Money.parse(opening,c).minor
                val number=firstNumber.toInt()
                val terms=(saved?.terms?:FinancialScheduleTerms(a.openingDate,emptyList())).copy(agreementDate=a.openingDate,paymentDates=periods.map{it.date},accrualWindows=periods.map{AccrualWindow(it.start,it.end)},firstPeriodNumber=number)
                val values=resolvedShares.mapValues{Money.parse(requireNotNull(it.value),c).minor}
                val pool=(saved?.pool?:FinancialPoolInput(initial,source)).copy(openingMinor=initial,sourceDate=source,unallocatedShares=values,adoptExisting=adopt,minimumPaymentOnly=minimumOnly,adoptedFees=feeChanges.map{change->feeOf(change.id).let{PoolAdoptedFee(it.arrangementId,it.date,it.included,Money.parse(it.waived.ifBlank{"0"},c).minor)}},facts=saved?.pool?.facts?.let{facts->facts.copy(openingDate=a.openingDate,accountOpeningMinor=a.openingMinor,payments=facts.payments.filter{it.eventId !in values.keys})})
                review=vm.repository.previewFinancialPool(s.book.id,FinancialPredictionInput(a.id,name.ifBlank{old?.name?:a.name},mode,terms,paymentAccountId=bank,planId=old?.id,currentArrangementConfirmed=true,pool=pool))
            }},Modifier.testTag("pool-preview"),primary=true,enabled=!busy&&gaps.isEmpty())
            }
        }) {
        if(stale)FinanceRefreshed()
        val r=review
        if(r!=null)PoolReviewContent(r,s,c,vm)
        else {
            FinancialDraftNotice()
            PlanNameField(name,{name=it},"pool-name",old?.name?:a.name)
            Column(targets.at("opening")) {
                YField(word("期初循环欠款（本金）","期首のリボ残高（元金）"),opening,{opening=it},Modifier.testTag("pool-opening"),numeric=true,
                    info=word("建账那天（${a.openingDate}）已经在按循环还款的本金，不含分期、固定贷款和一次付。","記帳開始日（${a.openingDate}）時点でリボ・循環返済中の元金です。分割・固定ローン・一括払いは含めません。"),
                    labelAccessory={YLink(word("没有","なし"),{opening="0"},Modifier.testTag("pool-opening-none"))})
            }
            Column(targets.at("first").testTag("pool-first-pay")) {
                YDateFields(listOf(YDateField("firstPay",word("第一次扣款","初回の引落"),firstPay,upcoming=true)),calendar,{calendar=it},{_,v->firstPay=v;reschedule{i,field->i==0&&field=="date"}},group="first-pay")
            }
            YSelect(word("从哪个账户扣","引落口座"),bank,listOf(null to word("未确定","未定"))+s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to it.name},{bank=it},columns=2)
            val sourceChoice:@Composable ()->Unit={Column(targets.at("source"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                YText(word("新的消费或借入从哪天计入","新しい利用・借入をいつから加えるか"),t.type.label,color=t.muted)
                YRadioRow(word("消费或借入当天","利用・借入の当日"),sourceDate=="TRANSACTION",{sourceDate="TRANSACTION"},Modifier.testTag("pool-source-transaction"))
                YRadioRow(word("账户入账日","口座への計上日"),sourceDate=="ACCOUNT_POSTING",{sourceDate="ACCOUNT_POSTING"},Modifier.testTag("pool-source-posting"))
            }}
            if(saved==null)sourceChoice()
            if(mode==FinanceMode.CREDIT_LINE&&percentage)Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                YRadioRow(word("只算下次最低还款","次回の最低返済額だけ計算"),minimumOnly,{minimumOnly=true},Modifier.testTag("pool-minimum-only"))
                YRadioRow(word("算完整计划","全体のプランを計算"),!minimumOnly,{minimumOnly=false},Modifier.testTag("pool-full-plan"),enabled=fullPlanIssues.isEmpty(),
                    note=if(fullPlanIssues.isEmpty())"" else word("计算规则还缺：","計算条件の不足：")+fullPlanIssues.map{financialIssueName(it)}.joinToString("、"))
            }
            val ruleIssues=if(candidate.rule==null)listOf(word("还款规则","返済条件"))else candidate.rule.billing?.issues().orEmpty().takeIf{candidate.end==null||candidate.payment==null}.orEmpty().map{financialIssueName(it)}
            if(ruleIssues.isNotEmpty())ReviewWarning(word("计算规则缺：","計算条件の不足：")+ruleIssues.joinToString("、"),Modifier.testTag("pool-rule-missing")){onRule?.let{YLink(word("去补齐","条件を補う"),it,Modifier.testTag("pool-open-rule"),arrow=true)}}
            Column(targets.at("schedule"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if(beforeOpening)ReviewWarning(word("计费从 ${periods.minOf{it.start}} 开始，早于建账日 ${a.openingDate}","計算開始日 ${periods.minOf{it.start}} が記帳開始日 ${a.openingDate} より前です"),Modifier.testTag("pool-before-opening")){
                    YButton(word("从建账日算起并重新排期","記帳開始日から計算して並べ直す"),{startAtOpening()},Modifier.testTag("pool-start-at-opening"))}
                if(missingDates.isNotEmpty()&&periods.isNotEmpty())ReviewWarning(word("日程没有包含已有的账单：","既存の請求日が日程に入っていません：")+missingDates.joinToString("、"),Modifier.testTag("pool-missing-dates")){
                    if(missingDates.first()<periods.first().date)YButton(word("从 ${missingDates.first()} 开始排期","${missingDates.first()} から並べ直す"),{
                        val back=java.time.temporal.ChronoUnit.MONTHS.between(java.time.YearMonth.parse(missingDates.first().take(7)),java.time.YearMonth.parse(firstPay.take(7)))
                        firstPay=missingDates.first();firstEnd=LocalDate.parse(firstEnd).minusMonths(back).toString();firstStart=maxOf(a.openingDate,minOf(firstStart,LocalDate.parse(firstEnd).minusMonths(1).plusDays(1).toString()));reschedule{_,_->true}
                    })
                }
                FinancialFullDetails("pool-schedule",word("排期细节","日程の詳細"),listOfNotNull(scheduleLabel(periods.map{it.date}).ifEmpty{null},periods.firstOrNull()?.let{word("首次计费到 ","初回の計算終了 ")+md(it.end)}).joinToString(" · "),state=scheduleOpen) {
                    YField(word("算多少期","計算する回数"),count,{if(it!=count){count=it;reschedule()}},targets.at("count").testTag("pool-count"),numeric=true)
                    YField(word("第一次是第几期","初回は何回目か"),firstNumber,{firstNumber=it},targets.at("number").testTag("pool-first-number"),numeric=true)
                    if(saved!=null)sourceChoice()
                    Box(Modifier.testTag("pool-first-window")){YDateFields(listOf(YDateField("firstStart",word("首期计费开始","初回計算開始"),firstStart),YDateField("firstEnd",word("首期计费结束","初回計算終了"),firstEnd)),calendar,{calendar=it},{i,v->if(i=="firstStart")firstStart=v else firstEnd=v;reschedule{n,field->n==0&&field==if(i=="firstStart")"start" else "end"}})}
                    YLink(word("重新按月排期","月ごとに並べ直す"),{reschedule{_,_->true}},Modifier.testTag("pool-generate"))
                    periods.forEachIndexed{i,row->key(row.calendarId){Column(Modifier.testTag("pool-draft-period-$i"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        val number=(firstNumber.toIntOrNull()?:1)+i
                        YText(word("第${number}期","第${number}回"),t.type.label,color=t.muted)
                        YDateFields(listOf(YDateField("date",word("付款日","支払日"),row.date,upcoming=true),YDateField("start",word("计费开始","計算開始"),row.start),YDateField("end",word("计费结束","計算終了"),row.end)),calendar,{calendar=it},{field,v->encoded=vm.repository.json.edited<List<PoolPeriodDraft>>(encoded){now->now.mapIndexed{index,p->if(index!=i)p else when(field){"date"->p.copy(date=v);"start"->p.copy(start=v);else->p.copy(end=v)}.copy(typed=p.typed+field)}}},group="period-${row.calendarId}")
                    }}}
                }
            }
            if(memberPlans.isNotEmpty())YToggle(word("合并「${memberPlans.first().name}」${if(memberPlans.size>1)"等 " else ""}${memberPlans.size} 个循环计划","「${memberPlans.first().name}」${if(memberPlans.size>1)"など" else ""} ${memberPlans.size} 件の循環プランを統合"),adopt,{adopt=it},targets.at("adopt").testTag("pool-adopt"),
                info=word("已确认的账单和付款记录都保留。","確定した請求と支払記録はそのまま残ります。"))
            if(feeChanges.isNotEmpty())Column(targets.at("fees"),verticalArrangement=Arrangement.spacedBy(12.dp)) {feeChanges.forEach{change->
                val row=feeOf(change.id);val existing=feeBills(row.date)
                Column(Modifier.testTag("pool-adopted-fee-${change.id}"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    YSelect(Money(c,change.changeFeeMinor).display()+word(" 手续费算进"," の手数料を加える支払日"),row.date,listOf("" to word("请选择","選択してください"))+periods.map{it.date to it.date},{fee(row){copy(date=it,included=false)}},Modifier.testTag("pool-adopted-fee-date-${change.id}"))
                    if(existing.isNotEmpty()&&(row.waived.minorOrNull(c)?:0)<change.changeFeeMinor) {
                        existing.forEach{bill->YText(md(bill.date)+word(" 账单的费用："," の請求の手数料：")+financialAmount(c,bill.feeMinor),t.type.body,number=true)}
                        YText(word("这张账单已经包含它吗？","この請求に含まれていますか？"),t.type.body)
                        YSegments(listOf(false to word("还没有","まだ"),true to word("已包含","含まれている")),row.included,{fee(row){copy(included=it)}},Modifier.testTag("pool-adopted-fee-included-${change.id}"),"pool-adopted-fee-included-${change.id}")
                        if(!row.included&&onBill!=null)existing.forEach{bill->YLink(word("去改这张账单","この請求を修正"),{onBill(bill.id)},Modifier.testTag("pool-adopted-fee-bill-${bill.id}"),arrow=true)}
                    }
                    FinancialFullDetails("pool-adopted-fee-waiver-${change.id}",word("平台已取消一部分","返済先が一部を取り消した"),if((row.waived.minorOrNull(c)?:0)>0)Money(c,row.waived.minorOrNull(c)!!).display()else "") {
                        YField(word("取消的金额","取り消された金額"),row.waived,{fee(row){copy(waived=it,included=false)}},Modifier.testTag("pool-adopted-fee-waived-${change.id}"),numeric=true)
                    }
                }
            }}
            if(unallocated.isNotEmpty())Column(targets.at("shares"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                ThemeSection(word("这些还款有多少属于循环","返済のうちリボ・循環の分"))
                unallocated.forEach{p->
                    val share=resolvedShares[p.eventId];val minor=share?.minorOrNull(c)
                    val choice=when{share==null->null;minor==p.minor->"ALL";minor==0L->"NONE";else->"PART"}
                    fun set(value:String){shareJson=vm.repository.json.edited<Map<String,String>>(shareJson){it+(p.eventId to value)}}
                    Column(Modifier.testTag("pool-share-${p.eventId}"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        YText(md(p.date)+word(" 已还本金 "," 返済元金 ")+Money(c,p.minor).display(),t.type.body+1,number=true)
                        YSegments(listOf("ALL" to word("全部","全額"),"PART" to word("部分","一部"),"NONE" to word("不属于","対象外")),choice,{set(when(it){"ALL"->text(p.minor);"NONE"->"0";else->""})},Modifier.testTag("pool-share-choice-${p.eventId}"),"pool-share-${p.eventId}")
                        if(choice=="PART") {
                            YField(word("属于循环的金额","リボ・循環の金額"),share.orEmpty(),{set(it)},Modifier.testTag("pool-share-amount-${p.eventId}"),numeric=true)
                            val facts=saved?.pool?.facts
                            RecordFacts(listOfNotNull(word("期初循环本金","期首のリボ元金") to (openingMinor?.let{Money(c,it).display()}?:word("未填写","未入力")),
                                facts?.let{word("之后新增的本金","その後に増えた元金") to Money(c,it.sources.sumOf{source->source.principalMinor}).display()},
                                facts?.let{word("已算进循环的还款","リボに充当済みの返済") to Money(c,it.payments.sumOf{pay->pay.allocations.sumOf{row->row.principalMinor?:0}+(pay.explicitMinor?:0)}).display()}))
                        }
                    }
                }
            }
            (shares.keys-poolUnallocatedPayments(s,a.id).map{it.eventId}.toSet()).forEach{id->
                ReviewWarning(word("有一笔还款已删除或改动，之前填的金额作废","返済が削除または変更されたため、以前の入力は無効です")){YLink(word("移除","削除"),{shareJson=vm.repository.json.edited<Map<String,String>>(shareJson){it-id}})}
            }
        }
    }
}

@Composable private fun PoolReviewContent(r:FinancialPredictionReview,s:BookSnapshot,c:Currency,vm:AppViewModel) {
    val t=LocalYohaku.current
    val pool=r.input.pool!!;val facts=pool.facts!!
    val previous=r.before.finance.plans.firstOrNull{it.id==r.plan.id}
    val previousPool=previous?.let(::poolInput)
    val periods=(r.calculation as? Calculation.Ready)?.value.orEmpty()
    YText(r.plan.name,t.type.section)
    when(val result=r.calculation) {
        is Calculation.Incomplete->FinancialReadiness(RuleReadiness.Incomplete(result.fields),word("需要核对","確認が必要"))
        is Calculation.Unsupported->FinancialCalculationResult(result,c,compact=true)
        is Calculation.CannotSettle->FinancialCalculationResult(result,c,compact=true)
        is Calculation.Ready->{
            val first=periods.firstOrNull{it.period.date.toString()>=facts.openingDate&&it.period.totalMinor>0}?.period
            val left=periods.principalLeft()?:SchedulePrincipalLeft(0,0)
            if(pool.minimumPaymentOnly) {
                ResultFigures(listOfNotNull(first?.let{ResultFigure(word("下次最低还款","次回の最低返済額"),"≈ "+Money(c,it.totalMinor).display())},first?.let{ResultFigure(word("扣款日","引落日"),it.date.toString())}),"pool-result")
                YText(word("本金与利息怎么拆分，等平台确认","元金と利息の内訳は返済先の確定待ちです"),t.type.body,color=t.warm)
            }else ResultFigures(listOfNotNull(first?.let{ResultFigure(word("下次还款","次回の返済"),"≈ "+Money(c,it.totalMinor).display())},
                ResultFigure(word("总利息费用","利息・手数料の合計"),"≈ "+Money(c,periods.sumOf{it.period.feeMinor}).display()),
                left.overdueMinor.takeIf{it!=0L}?.let{ResultFigure(word("逾期未还本金","延滞中の元金"),Money(c,it).display(),warning=true,tag="pool-overdue")},
                if(left.otherMinor==0L&&left.overdueMinor!=0L)null else if(left.otherMinor==0L)ResultFigure(word("预计还清","完済予定"),periods.lastOrNull{it.period.totalMinor>0}?.period?.date?.let{"${it.year}/${it.monthValue}"}?:"—",tag="pool-remaining")
                else ResultFigure(word("${periods.size} 期后还剩","${periods.size} 回後の残り"),Money(c,left.otherMinor).display(),warning=true,tag="pool-remaining")),"pool-result")
        }
    }
    if(pool.paymentChanges.isNotEmpty()) {
        YStatusTag(word("使用已办理的每月还款额","手続き済みの毎月の返済額を適用"))
        PoolPaymentSettingFacts(pool.paymentChanges.last().setting,c)
    }
    pool.adoptedFees.filter{it.waivedMinor>0}.forEach{fee->YText(word("平台取消手续费 ","返済先が取り消した手数料 ")+Money(c,fee.waivedMinor).display()+word("，已付的钱不会自动退回。","。支払済みの金額は自動では戻りません。"),t.type.body)}
    if(previousPool!=null)FinancialFieldChanges(FinancialDisplayFacts.fields(vm.repository.json.encodeToJsonElement(FinancialPoolInput.serializer(),previousPool).jsonObject,
        vm.repository.json.encodeToJsonElement(FinancialPoolInput.serializer(),pool).jsonObject,FinancialDisplayFacts.poolFields),c)
    RecordFacts(listOf(word("账户余额","口座残高") to word("不变","変化なし")))
    if(periods.isNotEmpty())FinancialFullDetails(title=word("逐期金额","各回の金額"),summary=scheduleLabel(periods.map{it.period.date.toString()})) {
        ArrangementRows(word("≈ 预计各期","≈ 各回の予測"),periods.map{ArrangementMoneyRow(it.period.date.toString(),it.period.principalMinor,it.period.feeMinor,it.period.totalMinor,null)},c,basisId="pool",
            remainingByRow=periods.map{it.period.remainingPrincipalMinor},periodNumbers=periods.map{it.period.number},rowTag={"pool-period-${periods[it].period.number}"})
    }
    FinancialFullDetails("pool-basis",word("依据","根拠")) {
        val retainedBefore=previousPool?.facts?.retained.orEmpty().map{it.bill.id}.toSet()
        FinancialPlanChangeSummary("",FinancialDisplayFacts.plan(previous,r.plan,r.before.finance.bills.filter{it.planId==r.plan.id||it.id in retainedBefore},(r.bills+facts.retained.map{it.bill}).distinctBy{it.id}),c,summary=false)
        FinancialPoolScopeFacts(FinancialDisplayFacts.poolScope(vm.repository.json.encodeToJsonElement(FinancialPoolInput.serializer(),pool).jsonObject,previousPool?.let{vm.repository.json.encodeToJsonElement(FinancialPoolInput.serializer(),it).jsonObject}),c)
        facts.arrangementFees.forEach{fee->YText(fee.date+" · "+word("变更手续费 ","変更手数料 ")+Money(c,fee.minor).display(),t.type.label,number=true)}
        if(facts.retained.isNotEmpty())YText(word("保留的账单：","そのまま残す請求：")+facts.retained.joinToString("、"){it.bill.date+" "+Money(c,it.totalMinor).display()},t.type.label,Modifier.testTag("pool-retained-details"),number=true)
        facts.sources.forEach{source->YText(source.date+" · "+Money(c,source.principalMinor).display()+" · "+(source.eventId?.let{id->s.events.firstOrNull{it.id==id}?.merchant}.orEmpty()),t.type.label,number=true)}
        facts.payments.forEach{p->YText(p.date+" · "+word("已还本金 ","返済元金 ")+Money(c,p.allocations.sumOf{it.principalMinor?:0}+(p.explicitMinor?:0)).display(),t.type.label,number=true)}
    }
}

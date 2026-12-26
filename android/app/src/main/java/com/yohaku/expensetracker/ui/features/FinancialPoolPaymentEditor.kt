package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
import java.time.*

@Serializable private data class PaymentTierDraft(val bound:String="",val amount:String="")

@Composable internal fun FinancialPoolPaymentEditor(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,plan:FinancialPlanEntity,vm:AppViewModel,onClose:()->Unit,onReviewPool:(()->Unit)?=null,onReviewBill:((String)->Unit)?=null) {
    FinancialDraftHost(s,FinancialDraftContext("POOL_PAYMENT",a.id,targetId=plan.id),vm,onClose) {
        FinancialPoolPaymentEditorContent(s,a,f,plan,vm,onClose,onReviewPool,onReviewBill)
    }
}

/** What the pool pays today: a recorded change first, then the rule behind its next forecast. */
internal fun currentPoolPayment(f:FinancialGraph,plan:FinancialPlanEntity,from:String):RevolvingPaymentSetting? {
    val json=kotlinx.serialization.json.Json
    val definition=json.decodeFromString<FinancialPredictionInput>(plan.termsJson!!)
    val bill=f.bills.firstOrNull{it.planId==plan.id&&it.active&&it.date==from}
    val basis=bill?.basisJson?.let{json.decodeFromString<FinancialCalculationBasis>(it)}
    val rule=f.rules.firstOrNull{it.id==bill?.ruleVersionId}?.definition()?.revolving
    return basis?.paymentSetting?:definition.pool!!.paymentChanges.map{it.setting}.sortedBy{it.fromPaymentDate}.lastOrNull{it.fromPaymentDate<=from}
        ?:rule?.let{RevolvingPaymentSetting(from,it.method,it.paymentMinor,it.tiers,it.tierPaymentIncludesFees,it.tierBalanceDate)}
}

@Composable private fun FinancialPoolPaymentEditorContent(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,plan:FinancialPlanEntity,vm:AppViewModel,onClose:()->Unit,onReviewPool:(()->Unit)?,onReviewBill:((String)->Unit)?) {
    val session=requireNotNull(LocalFinancialDraft.current);val c=Currency.valueOf(a.currency)
    val t=LocalYohaku.current
    val definition=vm.repository.json.decodeFromString<FinancialPredictionInput>(plan.termsJson!!)
    val today=LocalDate.now(vm.repository.clock).toString()
    var effective by financialField("effective"){today}
    var from by financialField<String?>("from"){definition.terms.paymentDates.firstOrNull{it>=today}}
    val current=remember(f,plan,from){from?.let{currentPoolPayment(f,plan,it)}}
    var method by financialField<String?>("method"){current?.method?.name}
    var amount by financialField("amount"){""}
    var tiersJson by financialField("tiers"){"[]"}
    var includes by financialField<Boolean?>("includes"){current?.tierPaymentIncludesFees}
    var tierDate by financialField<String?>("tierDate"){current?.tierBalanceDate?.name}
    var fee by financialField("fee"){""}
    var feeDate by financialField<String?>("feeDate"){null}
    var feeIncluded by financialField("feeIncluded"){false}
    var appliedAt by financialField("appliedAt"){vm.repository.clock.instant().toString()}
    val tiers=vm.repository.json.decodeFromString<List<PaymentTierDraft>>(tiersJson).ifEmpty{listOf(PaymentTierDraft())}
    var review by remember{mutableStateOf<PoolPaymentChangeReview?>(null)}
    var applying by remember{mutableStateOf(false)}
    var exception by remember{mutableStateOf(false)}
    var refreshed by remember{mutableStateOf(false)}
    var calendar by remember{mutableStateOf<YDateSelection?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val targets=remember{FormTargets()}
    val formScroll=rememberScrollState();val previewScroll=rememberScrollState();val applyScroll=rememberScrollState()
    LaunchedEffect(review,applying){if(applying)applyScroll.scrollTo(0)else if(review!=null)previewScroll.scrollTo(0)}
    val editIssue=targets.returnToField{review=null}
    val r=review
    val byTier=method==PaymentMethod.BALANCE_TIERS.name
    val feeMinor=fee.minorOrNull(c)
    val dates=definition.terms.paymentDates.filter{it>=effective}
    val feeBills=f.bills.filter{it.active&&it.date==feeDate&&(it.planId==plan.id||definition.pool!!.facts?.retained?.any{r->r.bill.id==it.id}==true)}
    val gaps=buildList {
        if(method==null)add(FormGap("amount",word("还款方式","返済方式")))
        else if(byTier) {
            if(tiers.any{it.amount.minorOrNull(c)==null}||tiers.dropLast(1).any{it.bound.minorOrNull(c)==null})add(FormGap("amount",word("每档金额","各区分の金額")))
            if(includes==null)add(FormGap("tier",word("金额是否含利息","金額に利息を含むか")))
            if(tierDate==null)add(FormGap("tier",word("按哪天的余额分档","残高を判定する日")))
        }else if((amount.minorOrNull(c)?:0)<=0)add(FormGap("amount",word("新的每月金额","新しい毎月の金額")))
        if(from !in dates)add(FormGap("from",word("从哪次还款开始","適用する最初の返済")))
        if(feeMinor==null)add(FormGap("fee",word("办理手续费","変更手数料")))
        else if(feeMinor>0&&feeDate !in dates)add(FormGap("fee",word("手续费付款日","手数料の支払日")))
    }
    FinancialFlow(word("调整每月还款额","毎月の返済額を変更"),step=if(applying)2 else if(r!=null)1 else 0,processing=true,
        onClose={review=null;exception=false;onClose()},
        onBack={if(applying){applying=false;exception=false}else review=null},
        scrollState=if(applying)applyScroll else if(review!=null)previewScroll else formScroll,actions={
            when {
                r==null->{
                    FormGapHint(gaps,targets)
                    YButton(word("比较现在和改后","現在と変更後を比較"),{vm.execute {
                        val setting=RevolvingPaymentSetting(requireNotNull(from),method?.let{PaymentMethod.valueOf(it)},amount.takeIf{!byTier}?.let{Money.parse(it,c).minor},
                            if(byTier)tiers.mapIndexed{i,row->PaymentTier(if(i==tiers.lastIndex)null else Money.parse(row.bound,c).minor,Money.parse(row.amount,c).minor)}else emptyList(),includes,tierDate?.let{TierBalanceDate.valueOf(it)})
                        exception=false
                        review=vm.repository.previewPoolPaymentChange(s.book.id,PoolPaymentChangeInput(plan.id,effective,setting,feeMinor,feeDate.takeIf{(feeMinor?:0)>0},feeIncluded&&(feeMinor?:0)>0,cashReferenceRates(s,f,vm.referenceRates)))
                    }},Modifier.testTag("pool-payment-preview"),primary=true,enabled=!busy&&gaps.isEmpty())
                }
                !applying->YButton(word("已在平台办理，记录结果","返済先で手続き済み・結果を記録"),{applying=true;exception=false},Modifier.testTag("pool-payment-record"),primary=true,enabled=!busy&&r.calculation is Calculation.Ready)
                else->{
                    val late=r.deadlines.any{Instant.parse(appliedAt)>it.instant()}
                    if(late)YToggle(word("平台已接受期限外变更","返済先が期限後の変更を受理した"),exception,{exception=it},Modifier.testTag("pool-payment-exception"))
                    YButton(word("平台已办理，保存","返済先で手続き済み・保存"),{var saved=false;vm.execute(onSuccess={if(saved)onClose()else{review=null;applying=false;refreshed=true}}) {
                        saved=commitFinancialDraft(session){vm.repository.commitPoolPaymentChange(r,appliedAt,true,exception)}!=null
                    }},Modifier.testTag("pool-payment-confirm"),primary=true,enabled=!busy&&(!late||exception))
                }
            }
        }) {
        if(r==null) {
            FinancialDraftNotice()
            if(refreshed)FinanceRefreshed()
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText(plan.name,t.type.section,Modifier.weight(1f))
                if(onReviewPool!=null)YLink(word("查看计划","プランを確認"),onReviewPool,Modifier.testTag("pool-payment-review-original"),arrow=true)
            }
            YSelect(word("还款方式","返済方式"),method,listOf(null to word("请选择","選択してください"))+PaymentMethod.entries.map{it.name as String? to poolPaymentMethod(it)},{method=it},Modifier.testTag("pool-payment-method"))
            Column(targets.at("amount"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                if(byTier) {
                    RecordFacts(listOf(word("现在","現在") to poolPaymentLabel(current,c)))
                    TierTable(tiers.map{it.bound to it.amount},word("每月还","毎月の返済"),{rows->tiersJson=vm.repository.json.encodeToString(rows.map{PaymentTierDraft(it.first,it.second)})},"pool-payment")
                }else Row(verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        YText(word("现在","現在"),t.type.label,color=t.muted)
                        YText(poolPaymentLabel(current,c),t.type.section+2,Modifier.padding(bottom=12.dp).testTag("pool-payment-current"),number=true)
                    }
                    YField(word("新的每月金额","新しい毎月の金額"),amount,{amount=it},Modifier.weight(1.2f).testTag("pool-payment-amount"),numeric=true,compactNumber=true)
                }
            }
            if(byTier)Column(targets.at("tier"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                YSelect(word("每档金额","各区分の金額"),includes,listOf(null to word("请选择","選択してください"),false to word("只是本金，利息另加","元金のみ・利息は別"),true to word("已含利息费用","利息・手数料込み")),{includes=it})
                YSelect(word("按哪天的余额分档","残高を判定する日"),tierDate,listOf(null to word("请选择","選択してください"),TierBalanceDate.BILL_CLOSING.name to word("计费截止日","計算終了日"),TierBalanceDate.PAYMENT_DATE.name to word("付款日（还本前）","支払日（元金返済前）"))+
                    listOfNotNull((TierBalanceDate.LAST_BORROWING.name as String? to financeLabel("LAST_BORROWING")).takeIf{tierDate==TierBalanceDate.LAST_BORROWING.name}),{tierDate=it})
            }
            Column(targets.at("from"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                YDateFields(listOf(YDateField("effective",word("从哪天起","適用開始日"),effective)),calendar,{calendar=it},{_,v->effective=v;if(from?.let{it<v}==true)from=definition.terms.paymentDates.firstOrNull{it>=v}})
                YSelect(word("从哪次还款开始","適用する最初の返済"),from,listOf(null to word("请选择","選択してください"))+dates.map{it as String? to it},{from=it},Modifier.testTag("pool-payment-from"))
            }
            Column(targets.at("fee"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                FeeField(word("办理手续费","変更手数料"),fee,{fee=it},Modifier.testTag("pool-payment-fee"))
                if((feeMinor?:0)>0) {
                    YSelect(word("手续费付款日","手数料の支払日"),feeDate,listOf(null to word("请选择","選択してください"))+dates.map{it as String? to it},{feeDate=it;feeIncluded=false},Modifier.testTag("pool-payment-fee-date"))
                    feeBills.forEach{bill->
                        YText(md(bill.date)+word(" 账单的费用："," の請求の手数料：")+financialAmount(c,bill.feeMinor),t.type.body,number=true)
                        YSegments(listOf(false to word("还没包含","まだ含まない"),true to word("已包含手续费","手数料を含む")),feeIncluded,{feeIncluded=it},Modifier.testTag("pool-payment-fee-included"),"pool-payment-fee-included")
                        if(!feeIncluded&&onReviewBill!=null)YLink(word("去改这张账单","この請求を修正"),{onReviewBill(bill.id)},Modifier.testTag("pool-payment-bill-${bill.id}"),arrow=true)
                    }
                }
            }
            val past=definition.pool!!.paymentChanges
            if(past.isNotEmpty())FinancialFullDetails("pool-payment-past",word("以前的调整","これまでの変更"),word("${past.size} 次","${past.size} 回")) {past.forEach{PoolPaymentSettingFacts(it.setting,c)}}
        }else if(!applying) {
            PoolPaymentChangeComparison(r,c,s){code->
                when(code){
                    "arrangement.refreshOriginal"->onReviewPool
                    "pool.paymentChangeDate"->{ {editIssue("from")} }
                    "pool.mergeFeeDate","pool.mergeFeeConfirmation","arrangement.changeFee"->{ {editIssue("fee")} }
                    "revolving.tiers","revolving.payment","prediction.cannotSettle"->{ {editIssue(if(byTier)"tier" else "amount")} }
                    else->null
                }
            }
        }else {
            YText(plan.name,t.type.section)
            RecordFacts(listOf(word("新的每月还款","新しい毎月の返済") to poolPaymentLabel(r.input.setting,c),word("从哪次还款开始","適用する最初の返済") to r.input.setting.fromPaymentDate,word("办理手续费","変更手数料") to financialAmount(c,r.input.feeMinor),word("账户余额","口座残高") to word("不变","変化なし")))
            RecordOnlyNotice(undoable=false)
            FinancialTimeField(appliedAt,ZoneId.of(r.zoneId),calendar,{calendar=it},{appliedAt=it})
        }
    }
}

/** Balance bands and what each of them pays; the last band has no upper limit by construction. */
@Composable internal fun TierTable(rows:List<Pair<String,String>>,valueLabel:String,onChange:(List<Pair<String,String>>)->Unit,tag:String) {
    val t=LocalYohaku.current
    fun replace(index:Int,row:Pair<String,String>)=onChange(rows.mapIndexed{i,old->if(i==index)row else old})
    Column(Modifier.testTag("finance-tier-table"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        rows.forEachIndexed{i,(bound,value)->
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Bottom) {
                if(i==rows.lastIndex)YText(if(rows.size==1)word("不分档","区分なし")else word("以上","それ以上"),t.type.body,Modifier.weight(1f).padding(bottom=14.dp))
                else YField(word("余额上限（含）","残高上限（以下）"),bound,{replace(i,it to value)},Modifier.weight(1f).testTag("$tag-tier-bound-$i"),numeric=true)
                YField(valueLabel,value,{replace(i,bound to it)},Modifier.weight(1f).testTag("$tag-tier-amount-$i"),numeric=true)
                if(rows.size>1)YIconButton("trash",if(i==rows.lastIndex)word("删除最后一档","最後の区分を削除")else word("删除第${i+1}档","第${i+1}区分を削除"),{onChange(rows.filterIndexed{k,_->k!=i}.mapIndexed{k,row->if(k==rows.lastIndex-1)"" to row.second else row})},Modifier.testTag("$tag-tier-remove-$i"))
            }
        }
        val bounds=rows.dropLast(1).mapNotNull{it.first.toBigDecimalOrNull()}
        if(bounds.any{it.signum()<=0}||bounds.zipWithNext().any{(a,b)->a>=b})
            YText(word("余额上限须大于 0，且逐档递增","残高上限は正の数で小さい順に入力します"),t.type.label,color=t.warm)
        if(rows.any{it.second.toBigDecimalOrNull()?.signum()==0})
            YText(word("$valueLabel 须大于 0","${valueLabel}は0より大きい値にします"),t.type.label,color=t.warm)
        YLink(word("＋ 添加一档","＋ 区分を追加"),{onChange(rows.dropLast(1)+listOf("" to "","" to rows.last().second))},Modifier.testTag("$tag-add-tier"))
    }
}

@Composable internal fun poolPaymentLabel(setting:RevolvingPaymentSetting?,c:Currency):String=when {
    setting==null->word("按规则计算","条件どおりに計算")
    setting.method==PaymentMethod.BALANCE_TIERS->word("按余额分 ${setting.tiers.size} 档","残高別 ${setting.tiers.size} 区分")
    else->setting.paymentMinor?.let{Money(c,it).display()+if(setting.method==PaymentMethod.FIXED_PRINCIPAL)word("（不含利息）","（利息別）")else ""}?:word("未填写","未入力")
}

@Composable internal fun poolPaymentMethod(method:PaymentMethod)=when(method) {
    PaymentMethod.FIXED_PRINCIPAL->word("本金定额","元金定額")
    PaymentMethod.TOTAL_PAYMENT->word("含费用总额","手数料込み総額")
    PaymentMethod.BALANCE_TIERS->word("余额阶梯","残高別コース")
}

@Composable internal fun PoolPaymentSettingFacts(setting:RevolvingPaymentSetting,c:Currency) {
    val t=LocalYohaku.current
    RecordFacts(listOf(word("从 ${setting.fromPaymentDate} 起","${setting.fromPaymentDate} から") to poolPaymentLabel(setting,c)))
    if(setting.method==PaymentMethod.BALANCE_TIERS) {
        RecordFacts(setting.tiers.map{(it.upToMinor?.let{n->"≤ "+Money(c,n).display()}?:word("以上","それ以上")) to Money(c,it.paymentMinor).display()})
        YText((if(setting.tierPaymentIncludesFees==true)word("已含利息费用","利息・手数料込み")else word("利息另加","利息は別"))+" · "+when(setting.tierBalanceDate){TierBalanceDate.LAST_BORROWING->financeLabel("LAST_BORROWING");TierBalanceDate.BILL_CLOSING->word("按计费截止日的余额","計算終了日の残高で判定");else->word("按付款日还本前的余额","支払日の返済前残高で判定")},t.type.label,color=t.muted)
    }
}

@Composable private fun PoolPaymentChangeComparison(r:PoolPaymentChangeReview,c:Currency,s:BookSnapshot,actions:FinancialIssueActions) {
    val t=LocalYohaku.current
    when(val result=r.calculation) {
        is Calculation.Incomplete->FinancialReadiness(RuleReadiness.Incomplete(result.fields),word("还不能比较","まだ比較できません"),actions)
        is Calculation.Unsupported->FinancialCalculationResult(result,c,compact=true)
        is Calculation.CannotSettle->FinancialCalculationResult(result,c,compact=true)
        is Calculation.Ready->Unit
    }
    val comparison=r.comparison?.takeIf{r.calculation is Calculation.Ready}
    Column(Modifier.testTag("pool-payment-comparison"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        YText(r.original.name,t.type.section)
        val before=currentPoolPayment(r.before.finance,r.original,r.input.setting.fromPaymentDate)
        YText(poolPaymentLabel(before,c)+" → "+poolPaymentLabel(r.input.setting,c),t.type.section,number=true)
        if(r.input.setting.method==PaymentMethod.BALANCE_TIERS)PoolPaymentSettingFacts(r.input.setting,c)
    }
    comparison?.let{ArrangementFigures(it,c)}
    ComparisonDoubts(listOfNotNull(word("没有设置变更截止时间，以平台为准","変更の締切が未設定です。返済先の案内に従ってください").takeIf{r.deadlines.isEmpty()})+comparison?.doubts(c).orEmpty())
    r.deadlines.forEach{RecordFacts(listOf(word("变更截止","変更の締切") to FinancialDisplayFacts.time(it.instant(),ZoneId.of(it.zoneId),LocalLanguage.current)))}
    RecordFacts(listOf(word("账户余额","口座残高") to word("不变","変化なし")))
    comparison?.let{FinancialDateComparison(it,c,s);FundingComparison(it,s)}
}

/** Archived and cloud reviews keep the same figures, doubts and tables as the live comparison. */
@Composable internal fun PoolPaymentComparisonFacts(value:FinancialArrangementComparison,c:Currency,s:BookSnapshot) {
    ArrangementFigures(value,c)
    ComparisonDoubts(value.doubts(c))
    FinancialDateComparison(value,c,s)
    FundingComparison(value,s)
}

@Composable internal fun PoolPaymentChangeHistory(change:PoolPaymentChange,c:Currency,s:BookSnapshot,zone:ZoneId) {
    ThemeAuditPanel(word("每月还款额变更","毎月の返済額の変更"),Modifier.testTag("pool-payment-history")) {
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            PoolPaymentSettingFacts(change.setting,c)
            RecordFacts(listOfNotNull(word("变更生效日","変更の適用日") to change.effectiveDate,
                word("办理手续费","変更手数料") to Money(c,change.feeMinor).display()+change.feeDate?.let{" · $it"}.orEmpty()+if(change.feeIncludedInRetained)word("（账单已包含）","（請求に含む）")else "",
                (word("期限外变更","期限後の変更") to word("平台已接受","返済先が受理済み")).takeIf{change.exceptionAccepted}))
            FinancialTime(Instant.parse(change.appliedAt),zone,"pool-payment-${change.id}",label=word("办理时间","手続き日時"))
            change.comparison?.let{PoolPaymentComparisonFacts(it,c,s)}
        }
    }
}

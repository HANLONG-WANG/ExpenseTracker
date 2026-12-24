package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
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
import java.time.*

@Composable internal fun BatchRevolvingEditor(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,date:String,vm:AppViewModel,onClose:()->Unit,onPool:((String?)->Unit)?=null) {
    var editingPool by remember{mutableStateOf(false)}
    var poolTarget by remember{mutableStateOf<String?>(null)}
    if(editingPool){FinancialPoolEditor(s,a,f,f.plans.firstOrNull{it.id==poolTarget},vm,{editingPool=false});return}
    FinancialDraftHost(s,FinancialDraftContext("BATCH_REVOLVING",a.id,targetId=date),vm,onClose) {
        BatchRevolvingEditorContent(s,a,f,date,vm,onClose,onPool?:{poolTarget=it;editingPool=true})
    }
}

@Composable private fun BatchRevolvingEditorContent(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,date:String,vm:AppViewModel,onClose:()->Unit,onPool:(String?)->Unit) {
    val session=requireNotNull(LocalFinancialDraft.current)
    val c=Currency.valueOf(a.currency);val busy by vm.busy.collectAsStateWithLifecycle()
    val pool=f.plans.firstOrNull{it.accountId==a.id&&it.active&&it.origin=="POOL"&&it.mode=="REVOLVING"}
    var effective by financialField("effective"){LocalDate.now(vm.repository.clock).toString()}
    val candidates=vm.repository.batchRevolvingCandidates(s,f,a.id,date,effective)
    var selected by financialField("selected"){candidates.map{it.planId}}
    val eligible=selected.filter{id->candidates.any{it.planId==id}}
    val total=candidates.filter{it.planId in eligible}.sumOf{it.principalMinor}
    var amount by financialField("amount"){Money(c,total).decimal.toPlainString()}
    var fee by financialField("fee"){""};var feeDate by financialField<String?>("feeDate"){null}
    var included by financialField("included"){false}
    var owner by remember{mutableStateOf<YDateSelection?>(null)};var review by remember{mutableStateOf<BatchRevolvingReview?>(null)}
    var applying by remember{mutableStateOf(false)};var platform by remember{mutableStateOf(false)};var exception by remember{mutableStateOf(false)}
    var appliedAt by financialField("appliedAt"){vm.repository.clock.instant().toString()}
    var stale by remember{mutableStateOf(false)}
    val value=review
    val formScroll=rememberScrollState();val reviewScroll=rememberScrollState();val applyScroll=rememberScrollState()
    LaunchedEffect(value,applying){if(applying)applyScroll.scrollTo(0)else if(value!=null)reviewScroll.scrollTo(0)}
    FinancialFlow(word("转为循环还款","リボに変更"),step=if(applying)2 else if(value!=null)1 else 0,processing=true,
        onClose={review=null;platform=false;exception=false;onClose()},
        onBack={if(applying){applying=false;platform=false;exception=false}else review=null},
        scrollState=if(applying)applyScroll else if(value!=null)reviewScroll else formScroll,actions={
            if(value==null){if(pool!=null){YButton(word("比较新旧安排","変更前後を比較"),{vm.execute{
                review=vm.repository.previewBatchRevolving(s.book.id,BatchRevolvingInput(a.id,date,eligible,Money.parse(amount,c).minor,pool.id,effective,fee.takeIf{it.isNotBlank()}?.let{Money.parse(it,c).minor},feeDate.takeUnless{fee.toBigDecimalOrNull()?.signum()==0},included&&fee.toBigDecimalOrNull()?.signum()!=0));stale=false
            }},Modifier.testTag("batch-revolving-preview"),primary=true,enabled=!busy&&eligible.isNotEmpty())}}else if(!applying){YButton(word("记录已办理","手続き済みを記録"),{applying=true;platform=false;exception=false},Modifier.testTag("batch-revolving-record"),primary=true,enabled=!busy&&value.calculation is Calculation.Ready)}else {YButton(word("确认记录","記録を確定"),{var saved=false;vm.execute(onSuccess={if(saved)onClose()else{review=null;applying=false;stale=true}}){saved=commitFinancialDraft(session){vm.repository.commitBatchRevolving(value,appliedAt,platform,exception)}!=null}},Modifier.testTag("batch-revolving-confirm"),primary=true,enabled=!busy&&platform)}
        }) {
        YText(a.name+" · "+word("${md(date)} 扣款","${md(date)} 引落"),18)
        if(value==null)FinancialDraftNotice()
        if(stale)FinanceRefreshed()
        if(pool==null) {
            YText(word("还没有循环还款计划","リボのプランがまだありません"))
            YButton(word("建立循环还款计划","リボのプランを作成"),{onPool(null)},Modifier.testTag("batch-revolving-create-pool"),primary=true)
        }else if(value==null) {
            FinancialReviewSection(word("选择要转的消费","変更する利用を選択")) {
                // The amount is spread by purchase date, so only the last chosen purchase can be split.
                var left=runCatching{Money.parse(amount,c).minor}.getOrNull()
                candidates.forEach{part->val p=f.plans.first{it.id==part.planId}
                    val chosen=part.planId in eligible
                    val moved=left?.takeIf{chosen}?.let{minOf(maxOf(it,0),part.principalMinor)}
                    if(chosen)left=left?.minus(moved?:0)
                    val split=if(moved!=null&&moved<part.principalMinor)word("转 ${Money(c,moved).display()} / 留 ${Money(c,part.principalMinor-moved).display()}","変更 ${Money(c,moved).display()} / 残り ${Money(c,part.principalMinor-moved).display()}")else null
                    EntryChoiceRow(p.name,listOfNotNull(md(part.date),split).joinToString(" · "),Money(c,part.principalMinor).display(),chosen,{
                        selected=if(!chosen)(eligible+part.planId).distinct()else eligible-part.planId
                        amount=Money(c,candidates.filter{it.planId in selected}.sumOf{it.principalMinor}).decimal.toPlainString()
                    },Modifier.testTag("batch-revolving-select-${part.planId}"),multiple=true)
                }
                if(candidates.isEmpty())YText(word("没有可转的消费","変更できる利用はありません"))
                RecordFacts(listOf(word("所选合计","選択の合計") to Money(c,total).display()))
            }
            YField(word("转换金额","変更額"),amount,{amount=it},Modifier.testTag("batch-revolving-amount"),numeric=true)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText(word("转入：","変更先：")+pool.name,LocalYohaku.current.type.body,Modifier.weight(1f))
                YLink(word("查看计划","プランを見る"),{onPool(pool.id)},Modifier.testTag("batch-revolving-pool"),arrow=true)
            }
            YDateFields(listOf(YDateField("effective",word("变更生效日","変更適用日"),effective)),owner,{owner=it},{_,v->effective=v})
            FeeField(word("手续费","手数料"),fee,{fee=it},Modifier.testTag("batch-revolving-fee"))
            if(fee.toBigDecimalOrNull()?.signum()!=0) {
                val dates=vm.repository.json.decodeFromString<FinancialPredictionInput>(pool.termsJson!!).terms.paymentDates.filter{it>=effective}
                YSelect(word("手续费计入哪天","手数料を含める引落日"),feeDate,listOf(null to word("选择","選択"))+dates.map{it as String? to md(it)},{feeDate=it;included=false})
                YToggle(word("该期账单已包含这笔手续费","その回の請求にこの手数料が含まれている"),included,{included=it})
            }
        }else if(!applying) {
            FinancialChangeSummary {
            value.transfers.forEach{part->
                YText(f.plans.first{it.id==part.planId}.name,14)
                RecordFacts(listOf(word("转为循环还款","リボに変更") to Money(c,part.principalMinor).display(),word("保留一次付","一括払いのまま") to Money(c,part.retainedPrincipalMinor).display()))
            }}
            when(val result=value.calculation) {
                is Calculation.Ready->PoolPaymentComparisonFacts(value.comparison!!,c,s)
                is Calculation.Incomplete->FinancialReadiness(RuleReadiness.Incomplete(result.fields))
                is Calculation.Unsupported->FinancialCalculationResult(result,c,compact=true)
                is Calculation.CannotSettle->FinancialCalculationResult(result,c,compact=true)
            }
            val deadlines=value.reviews.flatMap{it.deadlines}.distinct()
            val deadline=word("变更截止：","変更締切：")
            if(deadlines.isEmpty())YText(deadline+word("未知，请向平台确认","不明・返済先に確認"),12,color=LocalYohaku.current.warm)
            deadlines.forEach{YText(deadline+FinancialDisplayFacts.time(it.instant(),ZoneId.of(it.zoneId),LocalLanguage.current),12)}

        }else {
            RecordFacts(listOf(word("转为循环还款","リボに変更") to Money(c,value.input.principalMinor).display(),word("手续费","手数料") to Money(c,value.input.feeMinor!!).display()))
            YText(word("仅记录，不会替你向平台办理。可在办理历史撤销。","記録のみで、返済先への手続きは行いません。手続き履歴から取り消せます。"),LocalYohaku.current.type.body)
            val zone=ZoneId.of(value.reviews.first().zoneId)
            FinancialTimeField(appliedAt,zone,owner,{owner=it},{appliedAt=it})
            YToggle(word("已在平台办理成功","返済先で手続き済み"),platform,{platform=it},Modifier.testTag("batch-revolving-platform"))
            if(value.reviews.any{r->r.deadlines.any{Instant.parse(appliedAt)>it.instant()}})YToggle(word("平台已接受这次截止后的变更","返済先が締切後の変更を受理した"),exception,{exception=it})

        }
    }
}

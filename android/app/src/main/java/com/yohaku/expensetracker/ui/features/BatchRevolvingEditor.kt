package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.foundation.rememberScrollState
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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
    var applying by remember{mutableStateOf(false)};var exception by remember{mutableStateOf(false)}
    var appliedAt by financialField("appliedAt"){vm.repository.clock.instant().toString()}
    var stale by remember{mutableStateOf(false)}
    val value=review
    val t=LocalYohaku.current
    val targets=remember{FormTargets()}
    val editIssue=targets.returnToField{review=null}
    val feeMinor=fee.minorOrNull(c)
    val amountMinor=amount.minorOrNull(c)
    val dates=pool?.let{vm.repository.json.decodeFromString<FinancialPredictionInput>(it.termsJson!!).terms.paymentDates.filter{date->date>=effective}}.orEmpty()
    val gaps=buildList {
        if(eligible.isEmpty())add(FormGap("amount",word("要转的消费","変更する利用")))
        else if(amountMinor==null||amountMinor !in 1..total)add(FormGap("amount",word("不超过 ${Money(c,total).display()} 的转换金额","${Money(c,total).display()} 以内の変更額")))
        if(feeMinor==null)add(FormGap("fee",word("办理手续费","変更手数料")))
        else if(feeMinor>0&&feeDate !in dates)add(FormGap("fee",word("手续费付款日","手数料の支払日")))
    }
    val formScroll=rememberScrollState();val reviewScroll=rememberScrollState();val applyScroll=rememberScrollState()
    LaunchedEffect(value,applying){if(applying)applyScroll.scrollTo(0)else if(value!=null)reviewScroll.scrollTo(0)}
    FinancialFlow(word("转为循环还款","リボに変更"),step=if(applying)2 else if(value!=null)1 else 0,processing=true,
        onClose={review=null;exception=false;onClose()},
        onBack={if(applying){applying=false;exception=false}else review=null},
        scrollState=if(applying)applyScroll else if(value!=null)reviewScroll else formScroll,actions={
            when {
                value==null&&pool==null->YButton(word("先建立循环还款计划","先に循環返済プランを作成"),{onPool(null)},Modifier.testTag("batch-revolving-create-pool"),primary=true)
                value==null->{
                    FormGapHint(gaps,targets)
                    YButton(word("比较现在和改后","現在と変更後を比較"),{vm.execute{
                        review=vm.repository.previewBatchRevolving(s.book.id,BatchRevolvingInput(a.id,date,eligible,Money.parse(amount,c).minor,requireNotNull(pool).id,effective,fee.takeIf{it.isNotBlank()}?.let{Money.parse(it,c).minor},feeDate,included));stale=false
                    }},Modifier.testTag("batch-revolving-preview"),primary=true,enabled=!busy&&gaps.isEmpty())
                }
                !applying->YButton(word("已在平台办理，记录结果","返済先で手続き済み・結果を記録"),{applying=true;exception=false},Modifier.testTag("batch-revolving-record"),primary=true,enabled=!busy&&value.calculation is Calculation.Ready)
                else->{
                    val late=value.reviews.any{r->r.deadlines.any{Instant.parse(appliedAt)>it.instant()}}
                    if(late)YToggle(word("平台已接受期限外变更","返済先が期限後の変更を受理した"),exception,{exception=it},Modifier.testTag("batch-revolving-exception"))
                    YButton(word("平台已办理，保存","返済先で手続き済み・保存"),{var saved=false;vm.execute(onSuccess={if(saved)onClose()else{review=null;applying=false;stale=true}}){saved=commitFinancialDraft(session){vm.repository.commitBatchRevolving(value,appliedAt,true,exception)}!=null}},Modifier.testTag("batch-revolving-confirm"),primary=true,enabled=!busy&&(!late||exception))
                }
            }
        }) {
        YText(word("${a.name} · ${md(date)} 扣款","${a.name} · ${md(date)} 引落"),t.type.section,number=true)
        if(value==null)FinancialDraftNotice()
        if(stale)FinanceRefreshed()
        if(pool==null) {
            YText(word("这个账户还没有循环还款计划","この口座にはまだ循環返済プランがありません"),t.type.body)
        }else if(value==null) {
            Column(targets.at("amount"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                // The amount is spread by purchase date, so only the last chosen purchase can be split.
                var left=amountMinor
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
                if(candidates.isEmpty())YEmpty(word("这一期没有可以转的消费","この回に変更できる利用はありません"),inline=true)
                YField(word("一共转多少","変更する合計額"),amount,{amount=it},Modifier.testTag("batch-revolving-amount"),numeric=true,
                    info=word("按消费日先后转，最后一笔可以只转一部分。没转的本金和原来的费用仍在原付款日扣。","利用日の古い順に変更し、最後の1件は一部だけ変更できます。残りの元金と元の手数料は元の支払日に引き落とします。"))
            }
            Box(targets.at("effective")){YDateFields(listOf(YDateField("effective",word("从哪天起","変更適用日"),effective)),owner,{owner=it},{_,v->effective=v})}
            Column(targets.at("fee"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                FeeField(word("办理手续费","変更手数料"),fee,{fee=it;if(it.minorOrNull(c)==0L){feeDate=null;included=false}},Modifier.testTag("batch-revolving-fee"),placeholder=word("必填","必須"))
                if(feeMinor!=0L) {
                    YSelect(word("手续费付款日","手数料の支払日"),feeDate,listOf(null to word("请选择","選択してください"))+dates.map{it as String? to it},{feeDate=it;included=false},Modifier.testTag("batch-revolving-fee-date"))
                    if(feeDate!=null&&f.bills.any{it.planId==pool.id&&it.active&&it.confirmed&&it.date==feeDate})
                        YSegments(listOf(false to word("还没包含","まだ含まない"),true to word("已包含手续费","手数料を含む")),included,{included=it},Modifier.testTag("batch-revolving-fee-included"),"batch-revolving-fee-included")
                }
            }
            FinancialDirectoryRow("pool",word("转入「${pool.name}」","「${pool.name}」へ変更"),"batch-revolving-pool"){onPool(pool.id)}
        }else if(!applying) {
            when(val result=value.calculation) {
                is Calculation.Ready->PoolPaymentComparisonFacts(value.comparison!!,c,s)
                is Calculation.Incomplete->{
                    val source=value.reviews.last().original
                    val sourceFix=forecastIssueActions(value.before,source.id,vm,{null}){review=null}
                    val poolFix=forecastIssueActions(value.before,pool.id,vm,{null}){review=null}
                    FinancialReadiness(RuleReadiness.Incomplete(result.fields)){code->
                        when(code){
                            "pool.mergeFeeDate","pool.mergeFeeConfirmation","arrangement.changeFee"->{ {editIssue("fee")} }
                            "arrangement.effectiveBeforeOriginal","arrangement.reviewEffectiveDate","plan.accrualBeforeAgreement"->{ {editIssue("effective")} }
                            "arrangement.partialAmount","arrangement.partialSingle","arrangement.noEligiblePrincipal","arrangement.poolSelection"->{ {editIssue("amount")} }
                            "arrangement.refreshOriginal"->sourceFix(code)
                            "arrangement.refreshPool","arrangement.poolChanged","arrangement.poolChoice","pool.mergeHorizon"->{ {review=null;onPool(pool.id)} }
                            else->poolFix(code)
                        }
                    }
                }
                is Calculation.Unsupported->FinancialCalculationResult(result,c,compact=true)
                is Calculation.CannotSettle->FinancialCalculationResult(result,c,compact=true)
            }
            FinancialFullDetails("batch-revolving-transfers",word("转了哪些消费","変更する利用"),word("${value.transfers.size} 笔","${value.transfers.size} 件")) {
                RecordFacts(value.transfers.map{part->f.plans.first{it.id==part.planId}.name to Money(c,part.principalMinor).display()+if(part.retainedPrincipalMinor>0)word("（留 ${Money(c,part.retainedPrincipalMinor).display()}）","（残り ${Money(c,part.retainedPrincipalMinor).display()}）")else ""})
            }
            val deadlines=value.reviews.flatMap{it.deadlines}.distinct()
            if(deadlines.isEmpty())YText(word("没填变更截止时间，请向平台确认","変更締切は未入力です。返済先で確認してください"),t.type.body,color=t.warm)
            deadlines.forEach{YText(word("变更截止 ","変更締切 ")+FinancialDisplayFacts.time(it.instant(),ZoneId.of(it.zoneId),LocalLanguage.current),t.type.body)}

        }else {
            RecordFacts(listOf(word("转入循环还款","リボへ変更") to Money(c,value.input.principalMinor).display(),word("办理手续费","変更手数料") to Money(c,value.input.feeMinor!!).display(),word("账户余额","口座残高") to word("不变","変化なし")))
            RecordOnlyNotice()
            val zone=ZoneId.of(value.reviews.first().zoneId)
            FinancialTimeField(appliedAt,zone,owner,{owner=it},{appliedAt=it})
        }
    }
}

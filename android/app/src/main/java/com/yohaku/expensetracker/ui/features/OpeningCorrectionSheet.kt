package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.YearMonth

@Composable internal fun OpeningCheckPanel(check:OpeningCheck,onCorrect:()->Unit){
    val a=check.account
    val c=Currency.valueOf(a.currency)
    val bill=check.bill
    val plan=check.plan
    val expected=check.expected
    ThemeAuditPanel(word("核对期初欠款","期首残債の確認"),Modifier.testTag("opening-check")){
        fun count(rows:Map<String,Long>,unit:String)="${rows.size} $unit "+Money(c,rows.values.sum()).display()
        val unit=word("条","件")
        if(bill!=null&&expected!=null){
            ReviewComparison(Money(c,expected).display(),financialAmount(c,bill.principalMinor),word("官方明细合计","公式明細の合計"),word("${md(bill.date)} 账单本金","${md(bill.date)} 請求の元金"))
            val delta=bill.principalMinor?.let{expected-it}
            YText(when(delta){
                0L->word("两边一致","一致しています")
                null->word("账单本金未知","請求の元金は不明です")
                else->word("相差 ","差額 ")+signedMoney(c,delta)
            },if(delta==0L)14 else 17,Modifier.testTag("opening-complete"),color=if(delta==0L)LocalYohaku.current.ink else LocalYohaku.current.warm,bold=true)
        }
        RecordFacts(buildList {
            add(word("${md(a.openingDate)} 期初欠款","${md(a.openingDate)} 期首残債") to Money(c,a.openingMinor).display())
            if(bill!=null&&plan!=null&&expected==null)add(plan.name+word(" · ${md(bill.date)} 账单本金"," · ${md(bill.date)} 請求の元金") to financialAmount(c,bill.principalMinor))
            add(word("建账前消费","記録開始前の利用") to count(check.listed,unit))
            add(word("已标期初 / 待处理","期首に含めた・未処理") to count(check.marked,unit)+" / "+count(check.pending,unit))
        })
        if(bill==null||plan?.principalMinor==null){
            YText(if(bill==null)word("这个扣款日没有唯一的期初计划账单，请在账户页分别核对","この引落日に期首プランの請求が1件に定まらないため、口座画面で個別に確認してください")
                else word("计划本金未知，请先在账户页核实","プランの元金は不明です。先に口座画面で確認してください"),13)
        }else{
            if(expected==null){
                val reasons=mutableListOf<String>()
                for(reason in check.missing)reasons+=when(reason){
                    OpeningMissing.PARTIAL->word("只有部分明细，或有疑点","一部の明細のみ、または要確認")
                    OpeningMissing.UNCONFIRMED->word("未确定整期范围或金额","請求範囲または金額が未確定")
                    OpeningMissing.COMPLEX->word("含分期、费用或其他期的账单","分割・手数料・別の請求分を含む")
                    OpeningMissing.DATE->word("缺消费日","利用日が不明")
                    OpeningMissing.BILL->word("扣款日待核","引落日が未確認")
                    OpeningMissing.AMOUNT->word("金额构成待核","金額の内訳が未確認")
                }
                YText(word("无法核对：","照合できません：")+reasons.joinToString("、"),13,Modifier.testTag("opening-partial"),color=LocalYohaku.current.warm)
            }
            if(expected==null || expected!=bill.principalMinor || expected!=plan.principalMinor)
                YButton(if(expected!=null)word("修改期初本金","期首元金を修正")else word("我已对照完整明细，修改期初本金","全明細と照合済み・期首元金を修正"),onCorrect,Modifier.fillMaxWidth().testTag("opening-correct"))
        }
    }
}

@Composable internal fun OpeningCorrectionSheet(s:BookSnapshot,f:FinancialGraph,check:OpeningCheck,vm:AppViewModel,onClose:()->Unit){
    val account=check.account
    val bill=check.bill?:return
    val plan=check.plan?:return
    val c=Currency.valueOf(account.currency)
    val theme=LocalYohaku.current
    val day=md(bill.date)
    val key="${s.book.id}/${plan.id}/${bill.id}"
    // Opened from a bill or plan form, the correction replaces what that unfinished form would save.
    val draft=LocalFinancialDraft.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val targets=remember(key){FormTargets()}
    var raw by rememberSaveable(key){mutableStateOf(check.expected?.let{Money(c,it).decimal.toPlainString()}.orEmpty())}
    GuardFormChanges(raw)
    val target=raw.toBigDecimalOrNull()?.let{runCatching{Money.parse(raw,c).minor}.getOrNull()}?.takeIf{it>=0}
    val options=target?.takeIf{it>0}?.let{runCatching{f.openingTargets(account,plan,bill,it)}.getOrNull()}
    var goal by remember(key,account.openingMinor,options){mutableStateOf(options?.singleOrNull())}
    var blocked by remember(key,goal){mutableStateOf<OpeningCorrectionBlocked?>(null)}
    val today by vm.today.collectAsStateWithLifecycle()
    val total=remember(s,f,bill,today){
        val month=s.originalMonth(f,plan,bill)?:f.currentRequests().singleOrNull{it.accountId==account.id&&it.paymentDate==bill.date}?.let{YearMonth.parse(it.originalPeriod)}
        month?.let{s.periodComposition(f,account.id,it,today,f.statementBatches).run{periodLocalTotal(adjustments.sumOf{it.minor})}}
            ?:s.financialAccountSummary(f,account.id,today.toString(),emptySet()).rows.filter{it.bill.date==bill.date}.map{it.grossMinor()}.knownTotal()
    }
    val confirmed=f.statementTotalsByDebitDate()[account.id to bill.date]?.takeIf{it.status=="confirmed"&&it.money.currency==c}
    YSheet(word("修改期初本金","期首元金を修正"),onClose){
        YField(word("$day 扣款中，建账前的消费","$day 引落分のうち、記録開始前の利用"),raw,{raw=it},targets.at("target").testTag("opening-target"),numeric=true)
        if(check.expected!=null&&target==check.expected)YText(word("按官方明细逐行合计","公式明細の各行を合計した金額"),12,color=theme.muted)
        if(target==0L)ReviewWarning(word("计划的本金必须大于零。请到账户页核对是否仍需保留这份计划。","プランの元金は 0 より大きい金額が必要です。口座画面でこのプランが必要か確認してください。"))
        if(options?.isEmpty()==true)ReviewWarning(word("请先核实其他期初计划的本金","先に他の期首プランの元金を確認してください"))
        val choose=options!=null&&options.size>1
        val unplanned=word("未排期本金","支払日未定の元金")
        if(choose)Column(Modifier.selectableGroup()){
            for(option in options.orEmpty()){
                val keep=option.accountMinor==account.openingMinor
                EntryChoiceRow(
                    if(keep)word("保持账户期初","口座の期首残債を維持") else word("同步调整账户期初","口座の期首残債も変更"),
                    unplanned+" "+financialAmount(c,option.unplannedMinor),financialAmount(c,option.accountMinor),
                    goal==option,{goal=option},Modifier.testTag(if(keep)"opening-keep" else "opening-sync"))
            }
        }
        @Composable fun change(old:Long?,new:Long?)=if(old==new)financialAmount(c,old) else financialAmount(c,old)+" → "+(new?.let{Money(c,it).display()}?:"—")
        val preview=options?.firstOrNull()
        val done=goal?.let{it.accountMinor==account.openingMinor&&it.planMinor==plan.principalMinor&&it.billMinor==bill.principalMinor&&bill.feeMinor==0L}==true
        RecordFacts(buildList {
            if(!choose){
                add(word("账户期初欠款","口座の期首残債") to change(account.openingMinor,preview?.accountMinor))
                preview?.unplannedMinor?.takeIf{it>0}?.let{add(unplanned to financialAmount(c,it))}
            }
            add(plan.name+word(" · 计划本金"," · 元金") to change(plan.principalMinor,preview?.planMinor))
            add(word("$day 账单本金","$day 請求の元金") to change(bill.principalMinor,target))
            if(bill.feeMinor!=0L)add(word("$day 账单息费","$day 請求の利息・手数料") to change(bill.feeMinor,0))
            add(word("$day 扣款合计","$day 引落合計") to change(total,if(total!=null&&target!=null)total-bill.totalMinor+target else null))
            if(confirmed!=null)add(word("官方明细确定额","公式明細の確定額") to confirmed.money.display())
        })
        blocked?.let{problem->
            problem.issues.forEach{Column(Modifier.testTag("opening-blocked")){FinancialIssueRow(it)}}
            YLink(word("查看这份计划","このプランを見る"),{vm.openAccountPage(account.id,"rules","plans/${plan.id}")})
        }
        if(done)YText(word("金额已一致，无需修改","金額は一致しています。修正は不要です"),15,Modifier.testTag("opening-done"),bold=true)
        else {
            if(target==null)FormGapHint(listOf(FormGap("target",if(raw.isBlank())word("建账前的消费金额","記録開始前の利用額")else word("有效的金额","正しい金額"))),targets)
            YButton(word("保存","保存"),{
                val selected=requireNotNull(goal)
                var problem:OpeningCorrectionBlocked?=null
                vm.execute(onSuccess={if(problem!=null)blocked=problem else onClose()}){
                    try{
                        val save:suspend()->String?={vm.repository.commitOpeningCorrection(account,plan,bill,selected);plan.id}
                        if(draft!=null)commitFinancialDraft(draft,save) else save()
                    }catch(e:OpeningCorrectionBlocked){problem=e}
                }
            },Modifier.fillMaxWidth().testTag("opening-save"),primary=true,enabled=!busy&&target!=null&&target>0&&goal!=null)
        }
    }
}

@Composable internal fun RetainedIssue(s:BookSnapshot,f:FinancialGraph,plan:FinancialPlanEntity,amounts:Map<String,Long>,vm:AppViewModel,date:String?,onOpening:(String)->Unit){
    val reserved=amounts["reserved"]
    val available=amounts["available"]
    val c=Currency.valueOf(plan.currency)
    val message=if(reserved!=null&&available!=null){
        val r=Money(c,reserved).display()
        val a=Money(c,available).display()
        val diff=Money(c,reserved-available).display()
        word("这份计划保留的未付本金 $r，可用本金 $a，相差 $diff。","このプランで保持する未払元金は $r、充当できる元金は $a、差額は $diff です。")
    }else financialIssueTitle("plan.retainedBillExceedsPrincipal")
    YText(message,14,Modifier.testTag("retained-issue"),color=LocalYohaku.current.warm)
    val account=s.accounts.first{it.id==plan.accountId}
    val check=if(account.type=="CREDIT"&&plan.origin=="OPENING")openingCheck(account,null,f,date)else null
    if(check?.plan?.id==plan.id&&check.plan.principalMinor!=null){
        YLink(word("修改期初本金","期首元金を修正"),{onOpening(requireNotNull(date))},Modifier.testTag("retained-opening"))
    }else YLink(word("查看这份计划","このプランを見る"),{vm.financialBillReview.value=null;vm.financialPredictionReview.value=null;vm.openAccountPage(account.id,"rules","plans/${plan.id}")})
}

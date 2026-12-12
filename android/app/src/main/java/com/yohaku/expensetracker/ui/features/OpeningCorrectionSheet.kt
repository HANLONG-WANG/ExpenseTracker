package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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
    val date=md(a.openingDate)
    val expected=check.expected
    ThemeAuditPanel(word("核对期初欠款","期首残高の確認"),Modifier.testTag("opening-check"),caption=word("期初","期首")){
        RecordFacts(buildList {
            add(word("建账日 · 账户期初本金","記録開始日・口座の期首元金") to ("$date · "+Money(c,a.openingMinor).display()))
            if(bill!=null&&plan!=null){
                val day=md(bill.date)
                add((plan.name+word("（建账前欠款的 $day 扣款部分）本金","（記録開始前の残高のうち $day 引落分）元金")) to financialAmount(c,bill.principalMinor))
            }
        })
        fun count(rows:Map<String,Long>,unit:String)="${rows.size} $unit "+Money(c,rows.values.sum()).display()
        val unit=word("条","件")
        YText(word("本原件列出的建账前消费","この原本にある記録開始前の利用")+" · "+count(check.listed,unit),14,bold=true)
        YText(word("已标期初 ","期首に含めた ")+count(check.marked,unit)+word(" · 待处理 ","・未処理 ")+count(check.pending,unit),13)
        if(bill==null||plan?.principalMinor==null){
            YText(if(bill==null)word("这个扣款日没有唯一的期初计划账单，请在账户页分别核对","この引落日に期首プランの請求が1件に定まらないため、口座画面で個別に確認してください")
                else word("计划本金未知，请先在账户页核实","プランの元金は不明です。先に口座画面で確認してください"),13)
        }else{
            if(expected!=null){
                val amount=Money(c,expected).display()
                val delta=bill.principalMinor?.let{expected-it}
                YText(word("原件已列全本期明细：建账前属于本期的消费合计 $amount","原本に今回分の明細がすべて載っています：記録開始前の今回分の利用は合計 $amount")+when(delta){
                    0L->word("，与上面的本金一致","、上の元金と一致しています")
                    null->word("，账单本金未知","、請求の元金は不明です")
                    else->word("，与上面的本金相差 ","、上の元金との差 ")+signedMoney(c,delta)
                },13,Modifier.testTag("opening-complete"))
            }else{
                val reasons=mutableListOf<String>()
                for(reason in check.missing)reasons+=when(reason){
                    OpeningMissing.PARTIAL->word("只列了部分明细或有疑点","一部の明細のみ、または要確認")
                    OpeningMissing.UNCONFIRMED->word("未确定整期范围或金额","請求範囲または金額が未確定")
                    OpeningMissing.COMPLEX->word("含分期、费用或其他期次","分割・手数料・別の請求分を含む")
                    OpeningMissing.DATE->word("缺消费日","利用日が不明")
                    OpeningMissing.BILL->word("扣款日待核","引落日が未確認")
                    OpeningMissing.AMOUNT->word("组成金额待核","内訳金額が未確認")
                }
                val why=reasons.joinToString("、")
                YText(word("本原件无法直接核对本期明细（$why），无法据此判断期初本金是否正确。","この原本だけでは今回分の明細を照合できないため（$why）、期首元金が正しいかは判断できません。"),13,Modifier.testTag("opening-partial"))
            }
            if(expected==null || expected!=bill.principalMinor || expected!=plan.principalMinor)
                YButton(if(expected!=null)word("核对期初本金","期首元金を確認")else word("我已对照完整明细，核对期初本金","全明細と照らして期首元金を確認"),onCorrect,Modifier.fillMaxWidth().testTag("opening-correct"))
        }
    }
}

// While a correction is in progress the account may already have been changed but the plan not yet saved.
internal data class OpeningProgress(val accountMinor:Long,val planMinor:Long,val other:Long,val target:Long)

@Composable internal fun OpeningCorrectionSheet(s:BookSnapshot,f:FinancialGraph,check:OpeningCheck,vm:AppViewModel,onClose:()->Unit){
    val account=check.account
    val bill=check.bill?:return
    val plan=check.plan?:return
    val c=Currency.valueOf(account.currency)
    val theme=LocalYohaku.current
    val day=md(bill.date)
    fun plain(value:Long)=Money(c,value).decimal.toPlainString()
    // Keep the non-target portion stable as the account and plan refresh independently.
    val progressKey="${s.book.id}/${plan.id}/${bill.id}"
    val progress=vm.openingCorrections[progressKey]?.takeIf{it.accountMinor==account.openingMinor && it.planMinor==plan.principalMinor}
    val now=listOf(account.openingMinor,plan.principalMinor,bill.principalMinor)
    val initial=rememberSaveable(progressKey){ArrayList(now+bill.feeMinor)}
    val other=rememberSaveable(progressKey){progress?.other?:account.openingMinor-requireNotNull(plan.principalMinor)}
    var raw by rememberSaveable(progressKey){mutableStateOf((progress?.target?:check.expected)?.let(::plain).orEmpty())}
    val target=raw.toBigDecimalOrNull()?.let{runCatching{Money.parse(raw,c).minor}.getOrNull()}?.takeIf{it>=0}
    val opening=target?.let{other+it}
    var editor by rememberSaveable(plan.id){mutableIntStateOf(0)}
    val back={editor=0}
    when(editor){
        1->{AccountEditor(s,vm,back,account.id,suggestedOpening=opening);return}
        2->{FinancialPredictionEditor(s,account,f,plan,vm,back,suggestedPrincipal=target);return}
        3->{val value=plain(requireNotNull(target));FinancialBillConfirmationEditor(s,account.id,bill,c,vm,back,KnownBillDraft(bill.date,value,value,"0",bill.paymentAccountId));return}
    }
    val today by vm.today.collectAsStateWithLifecycle()
    val total=remember(s,f,bill,today){
        val month=s.originalMonth(f,plan,bill)?:f.currentRequests().singleOrNull{it.accountId==account.id&&it.paymentDate==bill.date}?.let{YearMonth.parse(it.originalPeriod)}
        month?.let{s.periodComposition(f,account.id,it,today,f.statementBatches).run{periodLocalTotal(adjustments.sumOf{it.minor})}}
            ?:s.financialAccountSummary(f,account.id,today.toString(),emptySet()).rows.filter{it.bill.date==bill.date}.map{it.grossMinor()}.knownTotal()
    }
    val confirmed=f.statementTotalsByDebitDate()[account.id to bill.date]?.takeIf{it.status=="confirmed"&&it.money.currency==c}
    YSheet(word("核对期初本金","期首元金を確認"),onClose,showCaption=false){
        YField(word("核实后的建账前本期部分","確認済みの記録開始前の今回分"),raw,{raw=it},Modifier.testTag("opening-target"),numeric=true)
        if(check.expected!=null&&target==check.expected)YText(word("按原件逐行合计","原本の明細を合計した値"),12)
        if(target==0L)ReviewWarning(word("预测计划的本金必须大于零。请到账户页核对是否仍需保留这份计划。","予測プランの元金は正の金額が必要です。口座画面でこのプランが必要か確認してください。"))
        val goal=listOf(opening,target,target)
        val done=now.indices.map{target!=null && now[it]==goal[it] && (it!=2||bill.feeMinor==0L)}
        SideEffect{
            if(done.all{it})vm.openingCorrections.remove(progressKey)
            else if(done[0])vm.openingCorrections[progressKey]=OpeningProgress(account.openingMinor,requireNotNull(plan.principalMinor),other,requireNotNull(target))
        }
        if(done.all{it}){
            val changed=initial!=now+bill.feeMinor
            YText(if(changed)word("三项均已达到目标","3 項目とも目標額に一致しました")else word("无需修改","修正は不要です"),15,Modifier.testTag("opening-done"),bold=true)
        }
        val titles=listOf(word("账户期初本金","口座の期首元金"),plan.name+word(" 本金"," の元金"),
            word("$day 扣款账单（第 ${bill.number} 期）本金","$day 引落の請求（第 ${bill.number} 回）元金"))
        val journal=theme.id=="journal"
        val objects=theme.id=="objects"
        for(i in now.indices){
            val n=i+1
            val prefix=if(journal)"①②③"[i].toString() else if(objects&&done[i])"✓"else n.toString()
            Row(Modifier.fillMaxWidth().then(if(objects)Modifier.background(theme.surface,RoundedCornerShape(14.dp)).padding(10.dp)else Modifier.padding(vertical=5.dp)),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                YText(prefix,17,if(objects)Modifier.background(theme.soft,RoundedCornerShape(20.dp)).padding(horizontal=9.dp)else Modifier,color=theme.warm)
                Column(Modifier.weight(1f)){
                    YText(titles[i],14,bold=true)
                    YText(financialAmount(c,now[i])+" → "+(goal[i]?.let{Money(c,it).display()}?:"—"),15,number=true)
                    if(i==2)YText(word("息费 ","利息・手数料 ")+financialAmount(c,bill.feeMinor)+" → "+Money(c,0).display(),12)
                    if(!done[i])YButton(word("去修改","修正する"),{editor=n},Modifier.testTag("opening-step-$n"),compact=true,enabled=target!=null&&target>0&&done.take(i).all{it})
                    else if(!objects)YText(if(journal)word("✓ 已改","✓ 修正済み")else word("✓ 完成","✓ 完了"),12,color=theme.warm,bold=true)
                }
            }
        }
        val after=if(total!=null&&target!=null)total-bill.totalMinor+target else null
        YText(word("$day 扣款应付合计 ","$day 引落分の合計 ")+financialAmount(c,total)+" → "+(after?.let{Money(c,it).display()}?:"—"),15,bold=true)
        if(confirmed!=null)YText(word("原件确定额 ","原本の確定額 ")+confirmed.money.display(),13)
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
    }else financialIssueName("plan.retainedBillExceedsPrincipal")
    YText(message,14,Modifier.testTag("retained-issue"),color=LocalYohaku.current.warm)
    val account=s.accounts.first{it.id==plan.accountId}
    val check=if(account.type=="CREDIT"&&plan.origin=="OPENING")openingCheck(account,null,f,date)else null
    if(check?.plan?.id==plan.id&&check.plan.principalMinor!=null){
        YLink(word("核对期初本金","期首元金を確認"),{onOpening(requireNotNull(date))},Modifier.testTag("retained-opening"))
    }else YLink(word("查看这份计划","このプランを見る"),{vm.financialBillReview.value=null;vm.financialPredictionReview.value=null;vm.openAccountPage(account.id,"rules","plans/${plan.id}")})
}

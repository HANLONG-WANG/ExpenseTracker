package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Single purchases live with their statements; an opening debt has no purchase to be found from. */
internal val FinancialPlanEntity.listedAsPlan get()=mode!="SINGLE"||origin=="OPENING"

/** Plans one by one; a long run of one-off opening debts folds into a single line. */
@Composable internal fun PlanGroups(plans:List<FinancialPlanEntity>,row:@Composable (FinancialPlanEntity)->Unit) {
    val opening=plans.filter{it.mode=="SINGLE"}
    val folds=opening.size>3
    var open by rememberSaveable{mutableStateOf(false)}
    plans.filterNot{folds&&it.mode=="SINGLE"}.forEach{row(it)}
    if(folds)YDisclosure(word("期初一次付","期首の一括払い"),open,{open=!open},summary=word("${opening.size} 个","${opening.size} 件"),toggleTag="finance-opening-plans"){opening.forEach{row(it)}}
}

/** "1/27 扣 ¥12,300", or that nothing is left to pay. */
@Composable internal fun FinancialPlanProgress.nextLabel(currency:Currency)=nextPayment.firstOrNull()?.let{first->
    val amount=nextPayment.cashLabel(currency)
    word("${md(first.bill.date)} 扣 $amount","${md(first.bill.date)} 引落 $amount")
}?:word("没有待付的期次","未払いの回はありません")

@Composable internal fun FinancialPlanProgress.warnings(currency:Currency):List<String> {
    val unknown=word("金额未知","金額不明")
    return listOfNotNull(word("待重算","再計算待ち").takeIf{stale},word("逾期 $overduePeriods 期","延滞 $overduePeriods 回").takeIf{overduePeriods>0},
        (word("已付，欠款未减 ","支払済み・残債未反映 ")+(pendingMinor?.let{Money(currency,it).display()}?:unknown)).takeIf{pendingMinor==null||pendingMinor>0},
        word("有多付或分配差额，请核对","過払いまたは充当の差額あり・要確認").takeIf{needsReconciliation},
        word("只录了部分期次","一部の回のみ記録").takeIf{!complete})
}

/** The record a plan pays for, when its title no longer says so: titles stay as saved while a merchant can be renamed. */
@Composable internal fun BookSnapshot.planSource(plan:FinancialPlanEntity):String? {
    val event=events.firstOrNull{it.id==plan.sourceEventId}?:return null
    val name=event.merchant.ifBlank{event.note}
    if(name.isBlank()||name in plan.name)return null
    return word("来源 ","対象 ")+md(event.date)+" · "+name
}

@Composable internal fun FinancialPlanSummary(s:BookSnapshot,f:FinancialGraph,plan:FinancialPlanEntity,vm:AppViewModel,onOpen:()->Unit) {
    val today=java.time.LocalDate.now(vm.repository.clock).toString()
    val p=s.financialPlanProgress(f,plan,today,vm.repository.financialPredictionStale(s,f,plan))
    val currency=Currency.valueOf(plan.currency)
    val paid=p.listedPeriods-p.unpaidPeriods
    FinancialPlanRow(plan.name,s.planSource(plan),financeLabel(plan.mode),p.nextLabel(currency),if(p.listedPeriods==0)0f else paid.toFloat()/p.listedPeriods,
        word("已还 $paid/${p.listedPeriods} 期 · 还要付 ","返済済み $paid/${p.listedPeriods} 回・残り ")+(p.totalMinor?.let{Money(currency,it).display()}?:word("未知","不明")),
        p.warnings(currency),"finance-plan-row-${plan.id}",onOpen)
}

@Composable internal fun FinancialAddArrangement(onClose:()->Unit,onManual:()->Unit,onPrediction:()->Unit,onPool:()->Unit,contract:Boolean=false) {
    YSheet(word("添加还款计划","返済プランを追加"),onClose) {
        ArrangementOption("table",word("平台给了每期金额","各回の金額が分かっている"),"finance-add-plan",onManual)
        ArrangementOption("calendar",word("只知道利率和期数","利率と回数だけ分かっている"),"finance-add-prediction",onPrediction)
        if(!contract)ArrangementOption("exchange",word("每月合并还款（循环）","毎月まとめて返済（リボ・循環）"),"finance-pool-open",onPool)
    }
}

/** One way to start a plan: a ruled index entry, a taped slip, a drawer front. */
@Composable private fun ArrangementOption(icon:String,title:String,tag:String,onOpen:()->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "journal"->Modifier.background(Color(0xfffff8e4)).drawBehind{drawRect(Color(0xffb6b39a),style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))));drawRect(Color(0x88f0d98a),Offset(size.width/2-22.dp.toPx(),-5.dp.toPx()),Size(44.dp.toPx(),10.dp.toPx()))}
        "objects"->Modifier.background(Color(0xfffff9ed),RoundedCornerShape(14.dp)).border(1.dp,Color(0xffe1caa4),RoundedCornerShape(14.dp))
        else->Modifier.drawBehind{drawLine(t.ink,Offset(0f,0f),Offset(size.width,0f),1.dp.toPx())}
    }
    Row(Modifier.fillMaxWidth().testTag(tag).clickable(role=Role.Button,onClick=onOpen).then(frame).heightIn(min=68.dp).padding(horizontal=if(t.id=="magazine")0.dp else 16.dp,vertical=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        YIcon(icon,Modifier.size(24.dp),t.accent)
        YText(title,t.type.body+1,Modifier.weight(1f))
        YText("›",t.type.section,color=t.accent)
    }
}

/** Mirrors the existing link transaction, including current links and applied payments. */
internal fun contractPlanCandidates(s:BookSnapshot,f:FinancialGraph,c:DebtContractEntity):List<FinancialPlanEntity> = f.plans.filter{p->
    p.accountId==c.accountId&&p.active&&p.origin!="POOL"&&p.sourceEventId==c.fundingEventId&&p.mode==c.mode&&
        f.contractPlans.none{link->link.contractId==c.id&&link.planId!=p.id&&f.plans.any{it.id==link.planId&&it.active&&f.arrangements.none{a->a.originalPlanId==it.id}}}&&
        (f.contractPlans.firstOrNull{it.planId==p.id}?.contractId.let{it==null||it==c.id}||s.appliedRepaymentAllocations().none{a->f.bills.any{it.planId==p.id&&it.id==a.billId}})
}

@Composable internal fun FinancialContractPlanPicker(s:BookSnapshot,f:FinancialGraph,c:DebtContractEntity,vm:AppViewModel,created:String?,onClose:()->Unit,onCreate:()->Unit,onLink:(String)->Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val candidates=contractPlanCandidates(s,f,c).sortedByDescending{it.id==created}
    var chosen by rememberSaveable(c.id,created){mutableStateOf(created?:f.contractPlans.firstOrNull{link->link.contractId==c.id&&candidates.any{it.id==link.planId}}?.planId)}
    YSheet(word("关联还款计划","返済プランを関連付け"),onClose,info=word("只列出同一笔借入、同一方式的计划。已关联并有还款记录的计划不能改关联；循环还款计划由全部借入共用，不关联单份合同。",
        "同じ借入・同じ方式のプランだけを表示します。返済記録のあるプランの関連付けは変更できません。リボ・循環返済プランは借入全体で共有するため、個別の契約には関連付けません。")) {
        YText(c.name,LocalYohaku.current.type.section)
        if(created!=null)YText(word("新计划已保存，选它完成关联","新しいプランを保存しました。選んで関連付けてください"),LocalYohaku.current.type.body,Modifier.testTag("finance-contract-saved"),color=LocalYohaku.current.accent)
        if(candidates.isEmpty())YText(word("没有可关联的计划","関連付けできるプランがありません"),LocalYohaku.current.type.body,Modifier.testTag("finance-contract-link-empty"))
        candidates.forEach{p->
            val periods=f.bills.count{it.planId==p.id&&it.active}
            YRadioRow(p.name,chosen==p.id,{chosen=p.id},Modifier.testTag("finance-contract-candidate-${p.id}"),
                note=(if(p.id==created&&periods==0)word("正在读取期次…","各回の予定を読込中…")else word("$periods 期","$periods 回"))+if(p.complete)"" else " · "+word("只录了部分期次","一部の回のみ記録"),enabled=!busy)
        }
        YLink(word("＋ 新建计划","＋ プランを作成"),onCreate,Modifier.testTag("finance-contract-create-plan"))
        if(candidates.isNotEmpty())SheetDock{Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            // Repayments already made on the plan count towards the contract from here on.
            val plan=candidates.firstOrNull{it.id==chosen}
            val before=s.contractRemaining(f,c)
            val after=plan?.let{s.contractRemainingLinked(f,c,it.id)}?:before
            fun money(n:Long)=Money(Currency.valueOf(c.currency),n).display()
            if(after<0)YText(bilingual(contractLinkExcess(c.currency,-after)),LocalYohaku.current.type.body,Modifier.testTag("finance-contract-link-excess"),color=LocalYohaku.current.warm,number=true)
            else if(after!=before)RecordFacts(listOf(word("合同剩余本金","契約の残元金") to money(before)+" → "+money(after)))
            YButton(word("关联","関連付ける"),{chosen?.let(onLink)},Modifier.fillMaxWidth().testTag("finance-contract-link-confirm"),primary=true,enabled=!busy&&plan!=null&&after>=0)
        }}
    }
}

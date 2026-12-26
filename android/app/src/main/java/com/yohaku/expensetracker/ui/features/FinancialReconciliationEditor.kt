package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable private data class ReconciliationBillProof(val revision:Int,val principal:Long?,val fee:Long?,val total:Long,val paidPrincipal:Long,val paidFee:Long)
@Serializable private data class ReconciliationBillDraft(val id:String,val principal:String,val fee:String,val keep:Boolean,val billRevision:Int?=null,val basis:ReconciliationBillProof?=null)
@Serializable private data class ReconciliationRefundDraft(val id:String,val target:String="",val bills:Map<String,String> = emptyMap())
@Serializable internal data class ReconciliationMoveDraft(val id:String,val billId:String?,val principal:String,val interest:String,val fee:String)
internal fun refreshClearingMoves(saved:List<ReconciliationMoveDraft>,current:List<ReconciliationMoveDraft>):List<ReconciliationMoveDraft> {
    val parts=saved.groupBy{it.id}
    return current.flatMap{original->
        val split=parts[original.id]?:return@flatMap listOf(original)
        // One destination always takes the whole repayment, including after removing a split.
        if(split.size==1)listOf(original.copy(billId=split.single().billId))else split
    }
}

@Composable internal fun FinancialReconciliationEditor(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,target:FinancialPlanEntity,vm:AppViewModel,onClose:()->Unit,onBill:((String)->Unit)?=null,onParent:((String)->Unit)?=null) {
    FinancialDraftHost(s,FinancialDraftContext("ARRANGEMENT_REVIEW",a.id,targetId=target.id),vm,onClose) {
        FinancialReconciliationEditorContent(s,a,f,target,vm,onClose,onBill,onParent)
    }
}

@Composable private fun FinancialReconciliationEditorContent(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,target:FinancialPlanEntity,vm:AppViewModel,onClose:()->Unit,onBill:((String)->Unit)?,onParent:((String)->Unit)?) {
    val session=requireNotNull(LocalFinancialDraft.current);val c=Currency.valueOf(a.currency)
    val applied=f.currentArrangements.first{it.targetPlanId==target.id};val source=f.plans.first{it.id==applied.originalPlanId}
    val physical=vm.repository.reconciliationSource(s,f,applied)
    fun value(n:Long?)=n?.let{Money(c,it).decimal.toPlainString()}.orEmpty()
    val sourcePool=source.takeIf{it.origin=="POOL"}
    val sourceBills=f.reconciliationSourceBills(source)
    val sourceBillIds=sourceBills.map{it.id}.toSet()
    val destinationPool=f.reconciliationPool(target)
    val targetBills=f.reconciliationTargetBills(target)
    val allBills=sourceBills+targetBills
    val ids=allBills.map{it.id}.toSet()
    val baseline=remember(applied.baselineJson){vm.repository.json.decodeFromString<FinancialArrangementBaseline>(applied.baselineJson)}
    val previous=remember(target.reconciliationJson){target.reconciliation()}
    val contract=baseline.contractId
    val clearings=s.appliedRepaymentAllocations().filter{it.billId in ids||it.billId==null&&it.contractId!=null&&it.contractId==contract}
    val references=s.repaymentAllocations.filter{row->s.visibleEvents.any{it.id==row.eventId}}.mapNotNull{it.billId}.toSet()
    fun billProof(b:FinancialBillEntity)=s.billOutstanding(b).let{ReconciliationBillProof(b.revision,it.principalMinor,it.feeMinor,it.totalMinor,it.paidPrincipalMinor,it.paidFeeMinor)}
    fun changed(row:ReconciliationBillDraft,b:FinancialBillEntity)=if(row.basis!=null)row.basis!=billProof(b)else row.billRevision!=null&&row.billRevision!=b.revision
    fun mandatoryBill(b:FinancialBillEntity,zero:Boolean=false):Boolean {
        val known=b.confirmed||b.id in references||b.date<LocalDate.now(vm.repository.clock).toString()
        val adjusted=s.billAdjustments.any{it.billId==b.id}
        return if(b.id in sourceBillIds)sourcePool==null||known||adjusted else known||s.billAdjustments.any{it.billId==b.id&&(destinationPool!=null||it.arrangementId!=applied.id)}||destinationPool==null&&zero
    }
    val refunds=vm.repository.reconciliationRefundChoices(s,f,target)
    var effective by financialField("effective"){applied.effectiveDate}
    var principal by financialField("principal"){value(applied.principalMinor)}
    var opening by financialField("opening"){value(sourcePool?.let{poolInput(it)!!.openingMinor}?:source.principalMinor)}
    var poolDate by financialField("poolDate"){sourcePool?.let{poolInput(it)!!.sourceDate.name}.orEmpty()}
    var poolSharesJson by financialField("poolShares"){vm.repository.json.encodeToString(sourcePool?.let{poolInput(it)!!.unallocatedShares}.orEmpty().mapValues{value(it.value)})}
    val unallocated=if(sourcePool==null)emptyList()else poolUnallocatedPayments(s,a.id).filter{it.date>=a.openingDate&&it.minor>0}
    val poolShares=vm.repository.json.decodeFromString<Map<String,String>>(poolSharesJson).filterKeys{id->unallocated.any{it.eventId==id}}
    var limitDelta by financialField("limitDelta"){vm.repository.json.decodeFromString<FinancialArrangementInput>(applied.inputJson).loanLimitDeltaMinor?.let{value(it)}.orEmpty()}
    var note by financialField("note"){""}
    var complete by financialField("manualComplete"){target.complete}
    var billJson by financialField("bills"){vm.repository.json.encodeToString(allBills.map{b->val due=s.billOutstanding(b);ReconciliationBillDraft(b.id,value(due.principalMinor),value(due.feeMinor),mandatoryBill(b),b.revision,billProof(b))})}
    var refundJson by financialField("refunds"){vm.repository.json.encodeToString(refunds.map{fact->
        val old=previous?.refunds?.firstOrNull{it.fact==fact}
        ReconciliationRefundDraft(fact.eventId,old?.let{value(it.targetMinor)}.orEmpty(),old?.bills?.associate{it.billId to value(it.principalMinor)}.orEmpty())
    })}
    val currentMoves=clearings.map{ReconciliationMoveDraft(it.id,it.billId,value(it.principalMinor),value(it.interestMinor),value(it.feeMinor))}
    var moveJson by financialField("moves"){vm.repository.json.encodeToString(currentMoves)}
    val savedBills=vm.repository.json.decodeFromString<List<ReconciliationBillDraft>>(billJson)
    val changedBills=allBills.filter{b->savedBills.any{it.id==b.id&&changed(it,b)}}
    // Edits start from these, never from the copies drawn on screen.
    fun currentBills():List<ReconciliationBillDraft> {
        val rows=vm.repository.json.decodeFromString<List<ReconciliationBillDraft>>(billJson)
        return allBills.map{b->val saved=rows.firstOrNull{it.id==b.id}
            if(saved!=null&&!changed(saved,b))saved else s.billOutstanding(b).let{ReconciliationBillDraft(b.id,value(it.principalMinor),value(it.feeMinor),saved?.keep?:mandatoryBill(b),b.revision,billProof(b))}
        }
    }
    fun currentShares():List<ReconciliationRefundDraft> {
        val rows=vm.repository.json.decodeFromString<List<ReconciliationRefundDraft>>(refundJson)
        return refunds.map{rows.firstOrNull{r->r.id==it.eventId}?:ReconciliationRefundDraft(it.eventId)}
    }
    val bills=currentBills();val shares=currentShares()
    // Deleted repayments leave and new ones join by themselves; typed splits stay.
    fun refreshedMoves()=refreshClearingMoves(vm.repository.json.decodeFromString<List<ReconciliationMoveDraft>>(moveJson),currentMoves)
    val moves=refreshedMoves()
    fun bill(id:String,change:ReconciliationBillDraft.()->ReconciliationBillDraft){billJson=vm.repository.json.encodeToString(currentBills().map{if(it.id==id)it.change()else it})}
    fun share(id:String,change:ReconciliationRefundDraft.()->ReconciliationRefundDraft) {
        val shares=currentShares()
        fun taken(rows:List<ReconciliationRefundDraft>,id:String)=rows.sumOf{it.bills[id].orEmpty().minorOrNull(c)?:0}
        val next=shares.map{if(it.id==id)it.change()else it}
        // The unpaid principal follows the refund only while it still shows the calculated amount.
        val adjusted=currentBills().map{b->
            val due=allBills.first{it.id==b.id}.takeIf{it.id in sourceBillIds}?.let{s.billOutstanding(it).principalMinor}?:return@map b
            if(taken(shares,b.id)!=taken(next,b.id)&&b.principal.minorOrNull(c)==due-taken(shares,b.id))b.copy(principal=value((due-taken(next,b.id)).coerceAtLeast(0)))else b
        }
        billJson=vm.repository.json.encodeToString(adjusted);refundJson=vm.repository.json.encodeToString(next)
    }
    var review by remember{mutableStateOf<ArrangementReconciliationReview?>(null)}
    var refreshed by remember{mutableStateOf(false)}
    var calendar by remember{mutableStateOf<YDateSelection?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle();val formScroll=rememberScrollState();val previewScroll=rememberScrollState()
    LaunchedEffect(review){if(review!=null)previewScroll.scrollTo(0)}
    val t=LocalYohaku.current
    val targets=remember{FormTargets()}
    val blockers=(listOfNotNull(source.id.takeIf{id->f.currentArrangements.any{it.targetPlanId==id}})+
        (if(sourcePool==null)emptyList()else f.poolArrangements(source.id).filter{!f.isPoolReturn(it,source.id)}.map{it.targetPlanId}))
        .map{id->f.plans.first{it.id==id}}.filter{vm.repository.arrangementBaselineIssue(s,f,it)!=null}
    val zero=principal.minorOrNull(c)==0L
    val newRefunds=refunds.filter{fact->if(previous!=null)previous.refunds.none{it.fact==fact}else baseline.refunds.none{it.eventId==fact.eventId}}.map{it.eventId}.toSet()
    val newPayments=clearings.filter{row->baseline.clearings.none{it.eventId==row.eventId}}.map{it.id}.toSet()
    val updatedBills=allBills.filter{b->previous?.verifiedBills?.firstOrNull{it.id==b.id}?.let{it.revision!=b.revision}==true}.map{it.id}.toSet()
    val sourceChanged=physical.exists&&physical.grossMinor!=null&&physical.grossMinor!=baseline.sourceGrossMinor
    fun needsBill(b:FinancialBillEntity)=b.id in updatedBills||changedBills.any{it.id==b.id}||s.billOutstanding(b).let{it.principalMinor==null||it.feeMinor==null}||
        shares.any{!it.bills[b.id].isNullOrBlank()}
    val openingMismatch=physical.contractPrincipalMinor!=null&&physical.grossMinor!=physical.contractPrincipalMinor
    val ownOpening=source.sourceEventId==null&&f.arrangements.none{it.targetPlanId==source.id}
    val sameOpen=rememberSaveable{mutableStateOf(false)};val moreOpen=rememberSaveable{mutableStateOf(false)}
    // What the new plan's bills have to add up to, by the same calculation the review uses.
    val remaining=if(destinationPool!=null)null else remember(s,f,target.id,effective,principal,refundJson,moveJson) {
        val transferred=principal.minorOrNull(c);val amounts=moves.map{listOf(it.principal,it.interest,it.fee).map{n->n.minorOrNull(c)}}
        val later=refunds.filter{it.date>effective}.map{fact->shares.first{it.id==fact.eventId}.target.minorOrNull(c)}
        if(transferred==null||amounts.any{null in it}||null in later)null else {
            val cleared=s.repayments.associate{it.eventId to it.clearingDate}
            val placed=moves.mapIndexed{i,m->clearings.first{it.id==m.id}.copy(id="${m.id}-$i",billId=m.billId,principalMinor=amounts[i][0],interestMinor=amounts[i][1],feeMinor=amounts[i][2])}
                .filterNot{it.billId==null&&cleared[it.eventId].orEmpty()<=effective}
            val rows=s.repaymentAllocations.filter{row->clearings.none{it.id==row.id}}+placed
            reconciledTargetPrincipal(transferred,later.sumOf{it!!},predictionFacts(s.copy(repaymentAllocations=rows),f.copy(repaymentAllocations=rows),target.id,target.sourceEventId,LocalDate.now(vm.repository.clock).toString()))
        }
    }?.takeIf{it>=0}
    val finished=target.termsJson==null&&complete
    val keptTarget=bills.filter{row->row.id !in sourceBillIds&&(row.keep||mandatoryBill(allBills.first{it.id==row.id},zero))}
    val urgentRefunds=refunds.filter{it.eventId in newRefunds||it.date>effective&&shares.first{row->row.id==it.eventId}.target.isBlank()}
    val splitIds=moves.groupBy{it.id}.filterValues{it.size>1}.keys
    val urgentPayments=clearings.map{it.id}.filter{it in newPayments||it in splitIds}
    val gaps=buildList {
        if(principal.minorOrNull(c)==null)add(FormGap("principal",word("转入的本金","移した元金")))
        if(ownOpening&&opening.minorOrNull(c)==null)add(FormGap("opening",word("建账前的本金","記帳前の元金")))
        refunds.forEach{fact->
            val row=shares.first{it.id==fact.eventId}
            val target=if(fact.date>effective)row.target.minorOrNull(c)else 0L
            val portions=row.bills.values.filter{it.isNotBlank()}.map{it.minorOrNull(c)}
            val key="refund-${fact.eventId}"
            if(target==null||null in portions)add(FormGap(key,word("退款从哪里减","返金をどこから減らすか")))
            else if(target+portions.sumOf{it!!}>fact.principalMinor)add(FormGap(key,word("分配金额超过退款","配分額が返金額を超えています"),problem=true))
        }
        unallocated.forEach{p->
            val amount=poolShares[p.eventId].orEmpty().minorOrNull(c)
            val key="share-${p.eventId}"
            if(amount==null)add(FormGap(key,word("还款里有多少属于循环计划","返済のうち循環プラン分")))
            else if(amount>p.minor)add(FormGap(key,word("循环部分超过未分配本金","リボ分が未配分の元金を超えています"),problem=true))
        }
        // An amount the bill itself has must be stated; one it never had stays unknown.
        bills.forEach{row->val b=allBills.first{it.id==row.id}
            if(row.keep||mandatoryBill(b,zero)) {
                val owner=if(b.id in sourceBillIds)word("原计划","元のプラン")else if(destinationPool!=null)word("循环还款计划","循環返済プラン")else word("新计划","新しいプラン")
                if(b.principalMinor!=null&&row.principal.minorOrNull(c)==null)add(FormGap("bill-${b.id}",word("${owner}第${b.number}期还剩本金","${owner} 第${b.number}回の残りの元金")))
                if(b.feeMinor!=null&&row.fee.minorOrNull(c)==null)add(FormGap("bill-${b.id}",word("${owner}第${b.number}期还剩息费","${owner} 第${b.number}回の残りの利息・手数料")))
            }}
        clearings.forEach{source->
            val parts=moves.filter{it.id==source.id}
            val key="move-${source.id}"
            if(parts.any{m->listOf(m.principal,m.interest,m.fee).any{it.minorOrNull(c)==null}})
                add(FormGap(key,word("拆开的还款金额","分けた返済の金額")))
            else if(parts.sumOf{it.principal.minorOrNull(c)!!}!=source.principalMinor||
                parts.sumOf{it.interest.minorOrNull(c)!!}!=source.interestMinor||parts.sumOf{it.fee.minorOrNull(c)!!}!=source.feeMinor)
                add(FormGap(key,word("拆开的还款与原来的金额不符","分けた返済が元の金額と一致しません"),problem=true))
        }
        if(a.type==AccountType.LOAN.name&&limitDelta.isNotBlank()&&runCatching{Money.parseSigned(limitDelta,c)}.isFailure)
            add(FormGap("limit",word("请核对占用额度变化","利用枠の増減を確認してください"),problem=true))
        if(destinationPool==null) {
            val unknown=keptTarget.map{row->allBills.first{it.id==row.id}}.firstOrNull{finished&&it.principalMinor==null}
            val owed=keptTarget.map{it.principal.minorOrNull(c)}
            if(unknown!=null)add(FormGap("bill-${unknown.id}",word("新计划第${unknown.number}期的本金还未知，先到账单里补上，或选“后面还有”","新しいプラン第${unknown.number}回の元金が不明です。請求で補うか「以降もあり」を選んでください"),problem=true))
            else if(remaining!=null)principalDifference(owed,remaining,finished)?.let{off->
                // A period left out of the check is the usual reason the sum falls short.
                val left=targetBills.firstOrNull{b->off<0&&keptTarget.none{it.id==b.id}}
                val gap=principalGap((left?.id?:keptTarget.lastOrNull()?.id)?.let{"bill-$it"}?:"principal",off,remaining,finished,c)
                add(if(left==null)gap else gap.copy(label=word("新计划第${left.number}期还没核对，","新しいプラン第${left.number}回が未確認：")+gap.label))}
        }
    }
    fun openIssue(key:String){
        if(key=="effective"||key=="limit"||key=="opening"&&!openingMismatch)moreOpen.value=true
        if(allBills.any{"bill-${it.id}"==key&&!needsBill(it)}||
            key.startsWith("refund-")&&urgentRefunds.none{"refund-${it.eventId}"==key}||
            key.startsWith("move-")&&urgentPayments.none{"move-$it"==key})sameOpen.value=true
    }
    val editIssue=targets.returnToField{target->review=null;openIssue(target)}
    FinancialFlow(word("重新核对","再確認"),step=if(review!=null)1 else 0,
        onClose=onClose,onBack={review=null},scrollState=if(review==null)formScroll else previewScroll,actions={
            val r=review
            if(r==null&&blockers.isNotEmpty()) {
                if(onParent!=null)blockers.first().let{first->YButton(word("先核对「${first.name}」","先に「${first.name}」を確認"),{onParent(first.id)},Modifier.testTag("reconciliation-parent-${first.id}"),primary=true,enabled=!busy)}
            }else if(r==null) {
                FormGapHint(gaps,targets){openIssue(it)}
                YButton(word("预览","確認する"),{vm.execute {
                    val rows=bills.filter{row->val b=allBills.first{it.id==row.id};row.keep||mandatoryBill(b,zero)}.map{ReconciledBillObligation(it.id,it.principal.takeIf{v->v.isNotBlank()}?.let{v->Money.parse(v,c).minor},it.fee.takeIf{v->v.isNotBlank()}?.let{v->Money.parse(v,c).minor})}
                    val allocations=moves.map{ReconciledClearingMove(it.id,it.billId,Money.parse(it.principal,c).minor,Money.parse(it.interest,c).minor,Money.parse(it.fee,c).minor)}
                    val refundParts=refunds.map{fact->val row=shares.first{it.id==fact.eventId};ReconciledRefundShare(fact.eventId,if(fact.date<=effective)0 else Money.parse(row.target,c).minor,row.bills.filterValues{it.isNotBlank()}.map{ReconciledRefundBill(it.key,Money.parse(it.value,c).minor)})}
                    review=vm.repository.previewArrangementReconciliation(s.book.id,ArrangementReconciliationInput(target.id,effective,Money.parse(principal,c).minor,rows,refundParts,allocations,if(ownOpening)Money.parse(opening,c).minor else null,complete,note,limitDelta.takeIf{it.isNotBlank()}?.let{Money.parseSigned(it,c).minor},sourcePool?.let{PoolSourceDate.valueOf(poolDate)},sourcePool?.let{poolShares.filterValues{it.isNotBlank()}.mapValues{Money.parse(it.value,c).minor}}))
                }},Modifier.testTag("reconciliation-preview"),primary=true,enabled=!busy&&gaps.isEmpty())
            }else if(r.calculation is Calculation.Ready) {
                YButton(word("与平台一致，保存","返済先と一致・保存"),{var ok=false;vm.execute(onSuccess={if(ok)onClose()else{review=null;refreshed=true}}) {
                    ok=commitFinancialDraft(session){vm.repository.commitArrangementReconciliation(r,true)}!=null
                }},Modifier.testTag("reconciliation-save"),primary=true,enabled=!busy)
            }
        }) {
        val r=review
        if(r!=null){
            ReconciliationReviewFacts(r,c,vm,{review=null}){code->
                val field=when(code){
                    "plan.clearedExceedsSource","plan.retainedBillExceedsPrincipal","arrangement.reviewPrincipalCap","arrangement.sourcePrincipal"->"principal"
                    "plan.clearingBeforeSource","plan.accrualBeforeAgreement","plan.billBeforeSource"->"effective"
                    "plan.confirmedPrincipal","plan.overduePrincipal"->bills.firstOrNull{it.principal.isBlank()}?.let{"bill-${it.id}"}
                    "arrangement.reviewContractPrincipal"->if(ownOpening)"opening" else "principal"
                    "arrangement.reviewEffectiveDate","arrangement.effectiveBeforeOriginal"->"effective"
                    "arrangement.reviewRefundShares","arrangement.allocateRefund"->refunds.firstOrNull()?.let{"refund-${it.eventId}"}
                    "arrangement.reviewEarlierClearing","arrangement.allocateClearing","arrangement.clearingSplit","arrangement.clearingExceedsBill"->clearings.firstOrNull()?.let{"move-${it.id}"}
                    "arrangement.reviewBillBreakdown","arrangement.reviewOriginalPrincipal"->sourceBills.firstOrNull{it.principalMinor==null||it.feeMinor==null}?.let{"bill-${it.id}"}
                    "arrangement.reviewBills","arrangement.reviewBillCap","arrangement.reviewManualComplete"->(allBills.firstOrNull(::needsBill)?:allBills.firstOrNull())?.let{"bill-${it.id}"}
                    "arrangement.limitDelta"->"limit".takeIf{a.type==AccountType.LOAN.name}
                    else->null
                }
                field?.let{key->{editIssue(key)}}
            }
            return@FinancialFlow
        }
        FinancialDraftNotice()
        if(refreshed)FinanceRefreshed()
        YText(target.name,t.type.section)
        if(blockers.isNotEmpty()) {
            YText(word("它建立在另一份计划上，那份计划还没核对完。","このプランの元になったプランの再確認がまだ終わっていません。"),t.type.body)
            blockers.drop(1).forEach{plan->if(onParent!=null)FinancialDirectoryRow(plan.id,plan.name,"reconciliation-parent-${plan.id}"){onParent(plan.id)}}
            return@FinancialFlow
        }
        val since=listOfNotNull(word("原消费或借入 1 笔","元の利用・借入 1 件").takeIf{sourceChanged},
            word("退款 ${newRefunds.size} 笔","返金 ${newRefunds.size} 件").takeIf{newRefunds.isNotEmpty()},
            word("还款 ${newPayments.size} 笔","返済 ${newPayments.size} 件").takeIf{newPayments.isNotEmpty()},
            word("账单 ${updatedBills.size} 张","請求 ${updatedBills.size} 件").takeIf{updatedBills.isNotEmpty()})
        if(since.isNotEmpty())YText(word("自上次核对后变了：","前回の確認後に変わったもの：")+since.joinToString("、"),t.type.body+1,Modifier.testTag("reconciliation-since"))
        if(!physical.exists)ReviewWarning(word("原记录已删除。请先恢复它；如果平台也取消了，把转入的本金和各期待付改成 0。实际还款不会被删除。","元の記録は削除済みです。先に復元するか、返済先でも取消済みなら移した元金と各回の未払額を0にしてください。実際の返済は削除されません。"))
        if(changedBills.isNotEmpty())YText(word("有账单刚更新，已换成最新的待付金额","更新された請求は最新の未払額に置き換えました"),t.type.label,Modifier.testTag("reconciliation-bills-refreshed"),color=t.muted)

        Column(targets.at("principal"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            YField(word("${md(effective)} 转入了多少本金","${md(effective)} に移した元金"),principal,{principal=it},Modifier.testTag("reconciliation-principal"),numeric=true)
            YText(word("现在的来源金额 ","現在の元の金額 ")+(physical.grossMinor?.let{Money(c,it).display()}?:word("未知","不明")),t.type.label,color=if(sourceChanged)t.warm else t.muted,number=true)
            if(ownOpening&&openingMismatch)YField(word("其中建账前就有的本金","記帳前からの元金"),opening,{opening=it},targets.at("opening").testTag("reconciliation-opening"),numeric=true)
        }

        val refundRows:@Composable (List<PredictionRefundFact>)->Unit={rows->rows.forEach{fact->
            Box(targets.at("refund-${fact.eventId}")){RefundQuestion(fact,shares.first{it.id==fact.eventId},fact.date>effective,sourceBills,c){change->share(fact.eventId,change)}}
        }}
        if(urgentRefunds.isNotEmpty())Column(verticalArrangement=Arrangement.spacedBy(12.dp)){refundRows(urgentRefunds)}

        val paymentRows:@Composable (List<String>)->Unit={ids->clearings.filter{it.id in ids}.forEach{original->
            Box(targets.at("move-${original.id}")){PaymentQuestion(s,original,moves.filter{it.id==original.id},allBills,sourceBillIds,c){change->
                val (own,rest)=refreshedMoves().partition{it.id==original.id};moveJson=vm.repository.json.encodeToString(rest+change(own))}}
        }}
        if(urgentPayments.isNotEmpty())Column(verticalArrangement=Arrangement.spacedBy(12.dp)){paymentRows(urgentPayments)}

        if(unallocated.isNotEmpty())Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            unallocated.forEach{p->
                fun put(v:String){poolSharesJson=vm.repository.json.edited<Map<String,String>>(poolSharesJson){it+(p.eventId to v)}}
                YField(word("${md(p.date)} 的还款，有多少还的是循环计划","${md(p.date)} の返済のうち循環プラン分"),poolShares[p.eventId].orEmpty(),{put(it)},targets.at("share-${p.eventId}").testTag("reconciliation-pool-share-${p.eventId}"),numeric=true,
                    labelAccessory={YLink(word("没有","なし"),{put("0")});YLink(word("全部","全額"),{put(value(p.minor))},Modifier.testTag("reconciliation-pool-share-all-${p.eventId}"))})
            }
        }

        val billRows:@Composable (List<ReconciliationBillDraft>)->Unit={rows->rows.forEach{row->
            val b=allBills.first{it.id==row.id}
            Box(targets.at("bill-${b.id}")){ReconciliationBillRow(row,b,s.billOutstanding(b),if(b.id in sourceBillIds)word("原计划","元のプラン")else if(destinationPool!=null)word("循环还款计划","循環返済プラン")else word("新计划","新しいプラン"),mandatoryBill(b,zero),c,{change->bill(row.id,change)},onBill)}
        }}
        val (urgentBills,sameBills)=bills.partition{row->needsBill(allBills.first{it.id==row.id})}
        billRows(urgentBills)

        val foldedRefunds=refunds.filterNot{it in urgentRefunds};val foldedPayments=clearings.map{it.id}.filterNot{it in urgentPayments}
        if(sameBills.isNotEmpty()||foldedRefunds.isNotEmpty()||foldedPayments.isNotEmpty())FinancialFullDetails("reconciliation-same",
            if(sameBills.isEmpty())word("之前核对过的","前回確認済みの項目")else if(urgentBills.isEmpty())word("${sameBills.size} 期待付金额","${sameBills.size} 回分の未払額")else word("其余 ${sameBills.size} 期","残りの ${sameBills.size} 回"),
            word("与平台不同才需要改","返済先と違う場合だけ修正"),state=sameOpen) {
            billRows(sameBills);refundRows(foldedRefunds);paymentRows(foldedPayments)
        }
        FinancialFullDetails("reconciliation-more",word("更多","その他"),word("生效日 ","適用日 ")+md(effective),state=moreOpen) {
            Box(targets.at("effective")){YDateFields(listOf(YDateField("effective",word("生效日","適用日"),effective)),calendar,{calendar=it},{_,v->effective=v})}
            if(ownOpening&&!openingMismatch)YField(word("建账前就有的本金","記帳前からの元金"),opening,{opening=it},targets.at("opening").testTag("reconciliation-opening"),numeric=true)
            if(sourcePool!=null)YSelect(word("新消费从哪天算进循环欠款","新しい利用を残高に入れる日"),poolDate,listOf(PoolSourceDate.TRANSACTION.name to word("交易当天","取引日"),PoolSourceDate.ACCOUNT_POSTING.name to word("入账那天","口座計上日")),{poolDate=it})
            if(a.type==AccountType.LOAN.name)YField(word("占用额度变了多少","利用枠の増減"),limitDelta,{limitDelta=it},targets.at("limit").testTag("reconciliation-limit"),numeric=true,placeholder=word("未知","不明"))
            if(target.termsJson==null)ScheduleEnd(complete,{complete=it},"reconciliation-complete")
            YField(word("备注","メモ"),note,{note=it},Modifier.testTag("reconciliation-note"))
        }
    }
}

/** One refund, one question: which plan or bill it takes principal away from. */
@Composable private fun RefundQuestion(fact:PredictionRefundFact,row:ReconciliationRefundDraft,later:Boolean,sourceBills:List<FinancialBillEntity>,c:Currency,onChange:(ReconciliationRefundDraft.()->ReconciliationRefundDraft)->Unit) {
    val t=LocalYohaku.current
    val full=Money(c,fact.principalMinor).decimal.toPlainString()
    fun minor(text:String)=text.minorOrNull(c)?:0
    val used=row.bills.filterValues{minor(it)!=0L}
    val target=if(later)row.target else "0"
    val answered=target.minorOrNull(c)!=null
    val whole=when {
        !answered->null
        minor(target)==fact.principalMinor&&used.isEmpty()->"TARGET"
        minor(target)==0L&&used.size==1&&minor(used.values.single())==fact.principalMinor->used.keys.single()
        minor(target)==0L&&used.isEmpty()->"REST"
        else->"SPLIT"
    }
    var splitting by remember(row.id){mutableStateOf(whole=="SPLIT"||row.bills.values.any{it.isNotBlank()&&it.minorOrNull(c)==null})}
    Column(Modifier.fillMaxWidth().testTag("reconciliation-refund-${fact.eventId}"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(word("${md(fact.date)} 退款 ${Money(c,fact.principalMinor).display()}，从哪里减？","${md(fact.date)} の返金 ${Money(c,fact.principalMinor).display()} をどこから減らしますか？"),t.type.body+1,number=true)
        YSelect(word("从哪里减","減らす先"),if(splitting)"SPLIT" else whole,listOfNotNull((null as String? to word("请选择","選択してください")).takeIf{!answered},
            ("TARGET" as String? to word("新计划","新しいプラン")).takeIf{later})+sourceBills.map{it.id as String? to word("原计划 ${md(it.date)}","元のプラン ${md(it.date)}")}+
            listOf("REST" as String? to word("原计划还没排期的本金","元のプランの未予定の元金"),"SPLIT" as String? to word("分开填","分けて入力")),{choice->
                splitting=choice=="SPLIT"
                when(choice){
                    "TARGET"->onChange{copy(target=full,bills=emptyMap())}
                    "REST"->onChange{copy(target="0",bills=emptyMap())}
                    "SPLIT",null->Unit
                    else->onChange{copy(target="0",bills=mapOf(choice to full))}
                }
            },Modifier.testTag("reconciliation-refund-choice-${fact.eventId}"))
        if(splitting) {
            if(later)YField(word("新计划减少","新しいプランから"),row.target,{onChange{copy(target=it)}},Modifier.testTag("reconciliation-refund-target-${fact.eventId}"),numeric=true)
            sourceBills.forEach{b->YField(word("原计划 ${md(b.date)} 减少","元のプラン ${md(b.date)} から"),row.bills[b.id].orEmpty(),{onChange{copy(bills=bills+(b.id to it))}},Modifier.testTag("reconciliation-refund-bill-${fact.eventId}-${b.id}"),numeric=true)}
            val left=fact.principalMinor-minor(target)-row.bills.values.sumOf(::minor)
            YText(if(left<0)word("超出退款 ${Money(c,-left).display()}","返金額を ${Money(c,-left).display()} 超えています")else word("剩下 ${Money(c,left).display()} 从原计划还没排期的本金里减","残り ${Money(c,left).display()} は元のプランの未予定の元金から減らします"),t.type.label,color=if(left<0)t.danger else t.muted,number=true)
        }
    }
}

/** A repayment belongs to one period unless someone splits it. */
@Composable private fun PaymentQuestion(s:BookSnapshot,original:FinancialRepaymentAllocationEntity,parts:List<ReconciliationMoveDraft>,bills:List<FinancialBillEntity>,sourceIds:Set<String>,c:Currency,onChange:((List<ReconciliationMoveDraft>)->List<ReconciliationMoveDraft>)->Unit) {
    val t=LocalYohaku.current
    val date=s.repayments.first{it.eventId==original.eventId}.clearingDate.orEmpty()
    val total=Money(c,original.principalMinor!!+original.interestMinor!!+original.feeMinor!!).display()
    Column(Modifier.fillMaxWidth().testTag("reconciliation-clearing-${original.id}"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(word("${md(date)} 还款 $total，算在哪期？","${md(date)} の返済 $total はどの回に充てますか？"),t.type.body+1,number=true)
        parts.forEachIndexed{index,row->
            fun replace(change:ReconciliationMoveDraft.()->ReconciliationMoveDraft)=onChange{now->now.mapIndexed{i,p->if(i==index)p.change()else p}}
            YSelect(word("算在哪期","充当する回")+if(parts.size>1)" ${index+1}" else "",row.billId,listOf(null to word("不算到具体期次","特定の回に充てない"))+bills.map{it.id as String? to ((if(it.id in sourceIds)word("原计划","元のプラン")else word("新计划","新しいプラン"))+" "+md(it.date))},{replace{copy(billId=it)}},Modifier.testTag("reconciliation-clearing-destination-${original.id}-$index"))
            if(parts.size>1) {
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    YField(word("本金","元金"),row.principal,{replace{copy(principal=it)}},Modifier.weight(1f).testTag("reconciliation-clearing-principal-${original.id}-$index"),numeric=true)
                    YField(word("利息","利息"),row.interest,{replace{copy(interest=it)}},Modifier.weight(1f),numeric=true)
                    YField(word("费用","手数料"),row.fee,{replace{copy(fee=it)}},Modifier.weight(1f),numeric=true)
                }
                YLink(word("移除这部分","この部分を削除"),{onChange{now->now.filterIndexed{i,_->i!=index}}},danger=true)
            }
        }
        YLink(word("分给另一期","別の回にも分ける"),{onChange{it+ReconciliationMoveDraft(original.id,it.last().billId,"","0","0")}},Modifier.testTag("reconciliation-clearing-split-${original.id}"))
    }
}

/** What the platform still shows for one period, already filled with the calculated amount. */
@Composable private fun ReconciliationBillRow(row:ReconciliationBillDraft,b:FinancialBillEntity,due:FinancialBillOutstanding,owner:String,required:Boolean,c:Currency,onChange:(ReconciliationBillDraft.()->ReconciliationBillDraft)->Unit,onBill:((String)->Unit)?) {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth().testTag("reconciliation-bill-${b.id}"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                YText(owner+" · "+word("第${b.number}期","第${b.number}回")+" · "+md(b.date),t.type.body,number=true)
                YText(word("待付 ","未払い ")+financialAmount(c,due.knownTotalMinor),t.type.label,color=t.muted,number=true)
            }
            if(onBill!=null)YLink(word("看账单","請求を見る"),{onBill(b.id)},Modifier.testTag("reconciliation-open-bill-${b.id}"),arrow=true)
        }
        if(!required)YToggle(word("平台已给出这期金额，不重新计算","返済先の確定額として再計算しない"),row.keep,{onChange{copy(keep=it)}},Modifier.testTag("reconciliation-bill-keep-${b.id}"))
        if(required||row.keep)Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Bottom) {
            YField(word("还剩本金","残りの元金"),row.principal,{onChange{copy(principal=it)}},Modifier.weight(1f).testTag("reconciliation-bill-principal-${b.id}"),numeric=true,placeholder=if(b.principalMinor==null)word("未知","不明")else null)
            YField(word("还剩息费","残りの利息・手数料"),row.fee,{onChange{copy(fee=it)}},Modifier.weight(1f).testTag("reconciliation-bill-fee-${b.id}"),numeric=true,placeholder=if(b.feeMinor==null)word("未知","不明")else null)
        }
    }
}

@Composable private fun ReconciliationReviewFacts(r:ArrangementReconciliationReview,c:Currency,vm:AppViewModel,onReturn:()->Unit,actions:FinancialIssueActions) {
    val t=LocalYohaku.current
    val finance=r.before.finance
    val loan=r.before.ledger.accounts.first{it.id==r.original.accountId}.type==AccountType.LOAN.name
    val sourceId=finance.arrangements.first{it.targetPlanId==r.original.id}.originalPlanId
    val poolSource=r.record?.baseline?.pool!=null
    val forecasts=if(poolSource)listOf(false to r.prediction,true to r.poolPrediction)else listOf((r.poolPrediction!=null) to (r.poolPrediction?:r.prediction))
    Column(Modifier.testTag("reconciliation-review"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        YText(r.original.name,t.type.section)
        when(val result=r.calculation) {
            is Calculation.Incomplete->FinancialReadiness(RuleReadiness.Incomplete(result.fields),word("还不能保存","まだ保存できません"),actions)
            is Calculation.Unsupported->FinancialCalculationResult(result,c,compact=true)
            is Calculation.CannotSettle->FinancialCalculationResult(result,c,compact=true)
            is Calculation.Ready->{
                val record=r.record!!
                val kept=r.input.bills.map{row->finance.bills.first{it.id==row.billId}}.filter{it.planId!=sourceId}.map{it.id to r.projectedLedger.billOutstanding(it).knownTotalMinor}
                val next=(kept+forecasts.first().second?.bills.orEmpty().map{it.id to it.totalMinor}).distinctBy{it.first}.filter{it.second!=0L}
                val known=next.all{it.second!=null}
                ResultFigures(listOfNotNull(
                    ResultFigure(word("改后还剩","変更後の残り"),word("${next.size} 期","${next.size} 回")+if(known)" · "+Money(c,next.sumOf{it.second!!}).display()else "",tag="reconciliation-result"),
                    ResultFigure(word("计划里的本金","プランの元金"),Money(c,r.plans.first{it.id==r.original.id}.principalMinor!!).display()),
                    record.unassignedOriginalMinor.takeIf{it>0}?.let{ResultFigure(word("原计划还没排期","元のプランの未予定分"),Money(c,it).display(),warning=true)}),"reconciliation-figures")
                if(r.input.bills.any{it.principalMinor==null||it.feeMinor==null})ReviewWarning(word("有账单的本金或息费仍未知，合计可能不准","元金または利息・手数料が不明な請求があり、合計は正確でない可能性があります"),Modifier.testTag("reconciliation-unknown"))
                if(r.original.termsJson==null&&r.input.manualComplete!=true)ReviewWarning(word("后面还有没列出的期次，总费用和还清日期还不知道","未記載の回があるため、総費用と完済日はまだ分かりません"))
                if(loan&&record.input.loanLimitDeltaMinor==null)ReviewWarning(word("占用额度变了多少还不知道，额度暂不调整","利用枠の増減が不明のため、枠は調整しません"))
                // A typed plan with nothing after it has no later periods to work out.
                val listed=r.original.termsJson==null&&r.input.manualComplete==true
                forecasts.filterNot{(shared,forecast)->listed&&!shared&&forecast==null}.forEach{(shared,forecast)->
                    val fixes=if(forecast!=null)forecastIssueActions(r.before,forecast.plan.id,vm,actions,onReturn)else actions
                    ReconciliationForecast(shared,forecast,poolSource,c,fixes)
                }
                val previous=r.original.reconciliation()?.input
                FinancialReviewSection(word("改了什么","変更点")) {
                    FinancialFieldChanges(FinancialDisplayFacts.reconciliation(previous?.let{vm.repository.json.encodeToJsonElement(ArrangementReconciliationInput.serializer(),it).jsonObject},
                        vm.repository.json.encodeToJsonElement(ArrangementReconciliationInput.serializer(),r.input).jsonObject,loanAccount=loan),c,first=previous==null)
                    if(loan&&record.input.loanLimitDeltaMinor!=null)RecordFacts(listOf(word("占用额度变动","利用枠の増減") to Money(c,record.input.loanLimitDeltaMinor).display()))
                    record.refunds.forEach{refund->
                        val rest=refund.fact.principalMinor-refund.targetMinor-refund.bills.sumOf{it.principalMinor}
                        RecordFacts(listOfNotNull((word("${md(refund.fact.date)} 退款 → 新计划","${md(refund.fact.date)} の返金 → 新しいプラン") to Money(c,refund.targetMinor).display()).takeIf{refund.targetMinor>0})+
                            refund.bills.map{part->val bill=finance.bills.first{it.id==part.billId};word("${md(refund.fact.date)} 退款 → 原计划 ${md(bill.date)}","${md(refund.fact.date)} の返金 → 元のプラン ${md(bill.date)}") to Money(c,part.principalMinor).display()}+
                            listOfNotNull((word("${md(refund.fact.date)} 退款 → 原计划未排期","${md(refund.fact.date)} の返金 → 元のプランの未予定分") to Money(c,rest).display()).takeIf{rest>0}))
                    }
                }
                if(r.input.bills.isNotEmpty())FinancialFullDetails(title=word("逐期待付","各回の未払額"),summary=word("${r.input.bills.size} 期","${r.input.bills.size} 回")) {
                    val unknown=word("未知","不明")
                    fun amount(n:Long?)=n?.let{Money(c,it).display()}?:unknown
                    val pool=finance.reconciliationPool(r.original)
                    r.input.bills.forEach{bill->
                        val original=finance.bills.first{it.id==bill.billId}
                        val current=r.projectedLedger.billOutstanding(original)
                        val owner=if(original.planId==r.original.id)word("新计划","新しいプラン")else if(pool!=null&&original.planId!=sourceId)word("循环还款计划","循環返済プラン")else word("原计划","元のプラン")
                        Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            YText(owner+" · "+word("第${original.number}期","第${original.number}回")+" · "+md(original.date),t.type.body,number=true)
                            RecordFacts(listOf(word("还剩本金 / 息费","残りの元金 / 利息・手数料") to (amount(bill.principalMinor)+" / "+amount(bill.feeMinor)),word("待付合计","未払合計") to financialAmount(c,current.knownTotalMinor)))
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ReconciliationForecast(shared:Boolean,forecast:FinancialPredictionReview?,poolSource:Boolean,c:Currency,actions:FinancialIssueActions) {
    val title=if(shared)word("整个循环计划的付款","循環プラン全体の支払")else word("新计划的付款","新しいプランの支払")
    when(val result=forecast?.calculation) {
        is Calculation.Ready->FinancialFullDetails(if(shared)"reconciliation-pool-details"else"reconciliation-prediction-details",title,word("${result.value.size} 期","${result.value.size} 回")) {
            result.value.forEach{p->RecordFacts(listOf(p.period.date.toString() to Money(c,p.period.totalMinor).display()+word("（本金 ","（元金 ")+Money(c,p.period.principalMinor).display()+word("）","）")))}
        }
        // Saving still works; the forecast stays as it was until these are filled in.
        is Calculation.Incomplete->FinancialReadiness(RuleReadiness.Incomplete(result.fields),(if(poolSource)title+"："else "")+word("保存后还需补","保存後に入力が必要"),actions)
        null->YText(word("保存后，之后的期次还要再核对","保存後、以降の回は引き続き確認が必要です"),LocalYohaku.current.type.body,color=LocalYohaku.current.warm)
        is Calculation.Unsupported,is Calculation.CannotSettle->{
            YText((if(poolSource)title+"："else "")+word("可以保存，但后面的预测算不出来，会保留原预测","保存できますが、以降は計算できないため元の予測を残します"),LocalYohaku.current.type.body,color=LocalYohaku.current.warm)
            FinancialCalculationResult(result,c,compact=true)
        }
    }
}

@Composable internal fun FinancialReconciliationHistory(r:ArrangementReconciliation,c:Currency,zone:ZoneId) {
    ThemeAuditPanel(word("核对记录","確認の記録"),Modifier.testTag("reconciliation-history")) {
        FinancialTime(Instant.parse(r.recordedAt),zone,"reconciliation",record=true)
        RecordFacts(listOf(word("来源金额","元の金額") to (r.source.grossMinor?.let{Money(c,it).display()}?:word("未知","不明")),word("转入的本金","移した元金") to Money(c,r.input.principalMinor!!).display(),word("原计划还没排期","元のプランの未予定分") to Money(c,r.unassignedOriginalMinor).display())+
            r.refunds.map{word("${md(it.fact.date)} 退款 → 新计划","${md(it.fact.date)} の返金 → 新しいプラン") to Money(c,it.fact.principalMinor).display()+" → "+Money(c,it.targetMinor).display()})
        if(r.input.note.isNotBlank())YText(r.input.note,LocalYohaku.current.type.body)
    }
}

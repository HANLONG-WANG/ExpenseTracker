package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun StatementsScreen(s:BookSnapshot,vm:AppViewModel,onRecord:(EventEntity)->Unit,
    onSupplement:(StatementSupplementSeed)->Unit,onActual:(String,String,StatementRow,String,String,String)->Unit,onFinancial:(String)->Unit,onEdit:(EventEntity)->Unit,onAdd:(EntryKind,String,String)->Unit,modifier:Modifier,head:@Composable ()->Unit) {
    val selected by vm.selectedStatementBatch.collectAsStateWithLifecycle()
    val target by vm.statementPeriod.collectAsStateWithLifecycle()
    val evidence=statementEvidence() ?: return
    val guide by vm.statementGuide.collectAsStateWithLifecycle()
    val route by vm.route.collectAsStateWithLifecycle()
    val currentGuide=guide?.takeIf{it.period==target && it.period.bookId==s.book.id && route=="statements"}
    if(currentGuide!=null && evidence.reviews.any{it.batch.id==currentGuide.batchId}) {
        GuidedStatementReview(evidence,vm,currentGuide,selected,onRecord)
    }
    val batch=evidence.reviews.firstOrNull{it.batch.id==selected}
    if(batch==null) {
        val today by vm.today.collectAsStateWithLifecycle()
        val book=statementPeriodBook(vm,today,target?.takeIf{it.bookId==s.book.id}) ?: return
        StatementPeriodWorkspace(book,vm,target?.takeIf{it.bookId==s.book.id},vm::selectStatementPeriod,onRecord,onEdit,onAdd,
            onClose=vm::back,modifier=modifier,head=head,cloudTasks=book.cloudTasks)
        return
    }
    StatementBatchScreen(evidence.snapshot,vm,batch,onRecord,onSupplement,onActual,onFinancial,modifier,head)
}

/** Wait for the saved batch in the live projection before choosing a destination. */
@Composable private fun GuidedStatementReview(evidence:StatementEvidence,vm:AppViewModel,guide:StatementImportGuide,
    selected:String?,onRecord:(EventEntity)->Unit) {
    val period=guide.period
    val from=requireNotNull(period.from)
    val to=requireNotNull(period.to)
    val facts=remember(evidence,period){evidence.evaluateStatementDeclaration(period.accountId,from,to)}
    val row=facts.rows.firstOrNull{!it.resolved}
    val part=facts.components.firstOrNull{!it.resolved}
    val blocker=when {
        row!=null->CommandStatementSource(row.key.batchId,row.key.rowId,null,focusReview=true)
        part!=null->CommandStatementSource(part.batchId,null,part.index,focusReview=true)
        facts.issues.isNotEmpty()->CommandStatementSource(facts.issues.first().batchId,null,null,focusReview=true)
        else->null
    }
    val conflict=facts.conflicts.firstOrNull{it.posting.id !in evidence.statuses.manuallyChecked()}
    // A manual return to the period should not bounce back to the same unfinished row.
    LaunchedEffect(guide,blocker,conflict,selected) {
        if(guide.reviewing){
            if(conflict!=null)vm.statementGuide.value=null
            return@LaunchedEffect
        }
        if(blocker!=null && guide.located!=blocker) {
            vm.statementGuide.value=guide.copy(located=blocker,locatedPosting=null)
            vm.openStatementBatch(blocker.batch,period,blocker,replace=selected!=null || !guide.startedOnPeriod)
        }else if(blocker==null && conflict!=null && conflict.posting.id!=guide.locatedPosting){
            vm.statementGuide.value=guide.copy(located=null,locatedPosting=conflict.posting.id)
            if(selected!=null)vm.showGuidedPeriod(guide)
            onRecord(evidence.snapshot.visibleById.getValue(conflict.posting.eventId))
        }else if(facts.eligible(StatementDeclarationMode.ALL_LISTED)){
            if(selected!=null)vm.showGuidedPeriod(guide)
            vm.statementGuide.value=guide.copy(reviewing=true)
        }
    }
    if(guide.reviewing && selected==null && conflict==null)StatementDeclarationConfirmSheet(evidence,vm,period.accountId,from,to,
        onClose={vm.statementGuide.value=null},
        onBatch={id,r,i->
            val source=CommandStatementSource(id,r,i,focusReview=true)
            vm.statementGuide.value=guide.copy(located=source,reviewing=false)
            vm.openStatementBatch(id,period,source)
        },
        onPosting={onRecord(evidence.snapshot.visibleById.getValue(it.posting.eventId))})
}

/** One account a transfer or repayment touches. [how] is null while nothing has confirmed that side. */
internal enum class SideCheck { MATCHED, LINKED, MANUAL }
internal data class StatementSide(val account:String,val how:SideCheck?)
internal fun BookSnapshot.statementSides(event:EventEntity,projections:List<StatementReviewProjection>,statuses:List<StatementDeclarationStatus>):List<StatementSide> {
    val postings=storedPostings.filter{it.eventId==event.id}
    val exact=projections.flatMap{it.result.exact}.map{it.postingId}.toSet()
    val linked=projections.flatMap{it.decisions}.filter{it.active}.map{it.saved.postingId}.toSet()
    fun name(id:String)=accounts.first{it.id==id}.name
    return postings.map{posting->StatementSide(name(posting.accountId),when {
        posting.id in exact->SideCheck.MATCHED
        posting.id in linked->SideCheck.LINKED
        statuses.any{it.valid && it.mode==StatementDeclarationMode.MANUAL && it.row.accountId==posting.accountId && it.evaluation.postings.any{p->p.posting.id==posting.id}}->SideCheck.MANUAL
        else->null
    })}+listOfNotNull(repayments.find{it.eventId==event.id&&postings.none{p->p.accountId==it.debtAccountId}}?.let{StatementSide(name(it.debtAccountId),null)})
}

@Composable internal fun StatementSideFacts(s:BookSnapshot,event:EventEntity,projections:List<StatementReviewProjection>,statuses:List<StatementDeclarationStatus>) {
    RecordFacts(s.statementSides(event,projections,statuses).map{side->side.account to when(side.how) {
        SideCheck.MATCHED->word("已对上明细","明細と照合済み")
        SideCheck.LINKED->word("已关联明细","明細に関連付け済み")
        SideCheck.MANUAL->word("已手工核对","手動で照合済み")
        null->word("未核对","未照合")
    }})
}

@Composable internal fun RecordStatementSides(s:BookSnapshot,event:EventEntity,vm:AppViewModel) {
    if(s.storedPostings.none{p->p.eventId==event.id && s.accounts.any{it.id==p.accountId && it.type in setOf("BANK","CREDIT")}})return
    val batches by remember(s.book.id){vm.repository.db.fileWorkflowDao().statements(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val decisions by remember(s.book.id){vm.repository.db.fileWorkflowDao().decisions(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val declarations by remember(s.book.id){vm.repository.db.fileWorkflowDao().noActivity(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val graph by vm.financialState.collectAsStateWithLifecycle()
    val evidence by produceState<StatementEvidence?>(null,s,batches,decisions,graph,declarations) {
        value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){
            StatementEvidence(s,s.reviewStatements(batches,decisions),graph?.takeIf{it.book.id==s.book.id},declarations).also{it.statuses}
        }
    }
    val current=evidence?.takeIf{it.snapshot==s} ?: return
    ThemeAuditPanel(word("流水核对状态","明細の照合状態"),Modifier.testTag("record-statement-sides")) {StatementSideFacts(s,event,current.reviews,current.statuses)}
}

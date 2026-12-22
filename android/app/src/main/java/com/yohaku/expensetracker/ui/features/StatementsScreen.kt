package com.yohaku.expensetracker.ui.features

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.cloud.statementTarget
import com.yohaku.expensetracker.data.cloud.statementOrigins
import com.yohaku.expensetracker.domain.reconcile.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.YearMonth
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.Haptic

@Composable internal fun StatementsScreen(s:BookSnapshot,vm:AppViewModel,onRecord:(EventEntity)->Unit,
    onSupplement:(StatementSupplementSeed)->Unit,onActual:(String,String,StatementRow,String,String,String)->Unit,onFinancial:(String)->Unit,onEdit:(EventEntity)->Unit,onAdd:(EntryKind,String,String)->Unit,modifier:Modifier,chrome:PageChrome) {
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
            onClose=vm::back,modifier=modifier,chrome=chrome,cloudTasks=book.cloudTasks)
        return
    }
    StatementBatchScreen(evidence.snapshot,vm,batch,onRecord,onSupplement,onActual,onFinancial,modifier,chrome)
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

@Composable private fun StatementBatchScreen(s:BookSnapshot,vm:AppViewModel,active:StatementReviewProjection,onRecord:(EventEntity)->Unit,
    onSupplement:(StatementSupplementSeed)->Unit,onActual:(String,String,StatementRow,String,String,String)->Unit,onFinancial:(String)->Unit,
    modifier:Modifier,chrome:PageChrome) {
    val context=LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val postings=remember(s){s.reconciliationPostings().associateBy{it.postingId}}
    val evidence=statementEvidence() ?: return
    val confirmations=evidence.statuses
    val projections=balanceReviewProjections()
    val batches=remember(projections){projections.map{it.batch}}
    val batchId=active.batch.id
    val sourceTasks by remember(s.book.id,active.batch.accountId){vm.repository.db.cloudDao().savedStatementTasks(s.book.id,active.batch.accountId)}.collectAsStateWithLifecycle(emptyList())
    val origins=remember(sourceTasks,batchId){sourceTasks.flatMap{it.statementOrigins(batchId)}.sortedBy{it.receipt.importedAt}}
    val related=remember(sourceTasks,batchId,origins){
        (origins.flatMap{it.relatedBatches}+sourceTasks.filter{it.task.statementTarget()?.batchId==batchId}.flatMap{t->t.imports.map{it.localRef}})
            .distinct().filter{it!=batchId}
    }
    var originalPage by remember(batchId){mutableStateOf<OriginalPage?>(null)}
    var showSources by rememberSaveable(batchId){mutableStateOf(false)}
    var rowId by rememberSaveable(batchId){mutableStateOf<String?>(null)}
    var focus by rememberSaveable(batchId){mutableStateOf<String?>(null)}
    val listState=rememberSaveable(batchId,saver=LazyListState.Saver){LazyListState()}
    val scope=rememberCoroutineScope()
    fun selectFocus(key:String) {
        focus=key
        scope.launch{listState.animateScrollToItem(2)}
    }
    var editComponent by rememberSaveable(batchId){mutableStateOf(false)}
    var sourceComponent by rememberSaveable(batchId){mutableStateOf<Int?>(null)}
    val commandRow by vm.commandStatementSource.collectAsStateWithLifecycle()
    LaunchedEffect(batchId,commandRow){
        commandRow?.takeIf{it.batch==batchId}?.let{source->
            when {
                source.component!=null && source.focusReview->{
                    val part=active.file.componentEvidence().getOrNull(source.component)
                    if(part?.needsPeriodLink()==true)selectFocus("part:${source.component}")
                    else {editComponent=false;sourceComponent=source.component}
                }
                source.component!=null->{editComponent=false;sourceComponent=source.component}
                source.focusReview->source.row?.let{selectFocus("row:$it")}
                else->rowId=source.row
            }
            vm.commandStatementSource.value=null
        }
    }
    var supplement by rememberSaveable(batchId){mutableStateOf<String?>(null)}
    var deleting by rememberSaveable(batchId){mutableStateOf(false)}
    var showSides by rememberSaveable(s.book.id){mutableStateOf(false)}
    var matchedOpen by rememberSaveable(batchId){mutableStateOf(false)}
    var chosenPeriod by rememberSaveable(batchId){mutableStateOf("")}
    var requestOpen by rememberSaveable(batchId){mutableStateOf(false)}
    var billChooser by rememberSaveable(batchId){mutableStateOf(false)}
    var billId by rememberSaveable(batchId){mutableStateOf<String?>(null)}
    var financialSeedJson by rememberSaveable(batchId){mutableStateOf<String?>(null)}
    var repaymentRow by rememberSaveable(batchId){mutableStateOf<String?>(null)}
    val seed=financialSeedJson?.let{vm.repository.json.decodeFromString<StatementSupplementSeed>(it)}
    val route by vm.route.collectAsStateWithLifecycle()
    val returned by vm.statementReturn.collectAsStateWithLifecycle()
    var financialKind by rememberSaveable(batchId){mutableStateOf<String?>(null)}
    var financialAccount by rememberSaveable(batchId){mutableStateOf<String?>(null)}
    val finance by vm.financialState.collectAsStateWithLifecycle()
    val graph=finance?.takeIf{it.book.id==s.book.id}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        val batch=active.batch
        if(uri!=null)vm.execute {
            writeNewTreeDocument(context,uri,"yohaku-statement-${batch.id}.json","application/json"){it.write(batch.originalJson.toByteArray(Charsets.UTF_8))}
        }
    }
    val activeAccount=s.accounts.first{it.id==active.file.account_id}
    val exactByRow=remember(active){active.result.exact.associateBy{it.rowId}}
    val decisionsByRow=remember(active){active.decisions.associateBy{it.saved.rowId}}
    val differences=remember(active){active.result.differences.map{it.rowId}.toSet()}
    val reviewRows=remember(active,graph){StatementReviewRows(active,graph)}
    val components=reviewRows.components
    val periodIndices=reviewRows.periodIndices
    val verified=reviewRows.verified
    val (settledRows,openRows)=reviewRows.rows
    var actions by remember(batchId){mutableStateOf(emptyList<StatementAction>())}
    var trial by remember(batchId){mutableStateOf<StatementActionReview?>(null)}
    var choosingMore by remember(batchId){mutableStateOf(false)}
    var stale by remember(batchId){mutableStateOf(false)}
    fun preview(next:List<StatementAction>) {
        vm.repository.dropLocalReview(s.book.id,"batch:$batchId")
        trial=null;actions=next;stale=false;choosingMore=false
        if(next.isNotEmpty())vm.execute{trial=vm.repository.previewStatementActions(s.book.id,batchId,next)}
    }
    fun stage(action:StatementAction) {
        val rest=if(action is StatementAction.Add)actions.filterIsInstance<StatementAction.Add>().filter{it.rowId!=action.rowId}else emptyList()
        preview(rest+action)
    }
    val owners=remember(projections){buildMap {
        projections.forEach{p->
            val owned=p.result.exact.map{it.postingId to it.rowId}+p.decisions.map{it.saved.postingId to it.saved.rowId}
            for((post,row) in owned)put(post,p.batch.id to row)
        }
    }}
    fun cloudRequest(p:StatementReviewProjection,row:StatementRow) {
        vm.statementCommandSeed.value=p.evidenceTarget(row.summary,row.row_id)
        vm.navigate("command-submit")
    }
    @Composable fun ComponentFields(index:Int) {
        val p=active
        val c=components[index]
        val source=p.file.rows.find{it.row_id==c.row_id}
        val link=p.batch.componentLinks()[index.toString()]
        val bills=graph?.let{s.componentTargets(it,p.file,c)}.orEmpty()
        var bill by rememberSaveable(batchId,index,link){mutableStateOf(link?.billId)}
        var supplied by rememberSaveable(batchId,index,link){mutableStateOf(link?.suppliedAmount?.amount.orEmpty())}
        YText(listOfNotNull(componentLabel(c.kind),c.original_period,c.original_date,
            c.amount?.let{receiptCurrencyText(it.amount,it.currency)},c.source_ref?:source?.source_ref).joinToString(" · "),13)
        StatementLocationLinks(c.locations.orEmpty().ifEmpty{source?.locations.orEmpty()},origins){originalPage=it}
        if(link!=null)YText(if(index in verified)word("已关联期次","請求回に関連済み")else word("需核实期次或组成金额","請求回または内訳金額を要確認"),12)
        YSelect(word("选择期次","請求回を選択"),bill,listOf(null to word("请选择","選んでください"))+bills.map{b->
            b.id as String? to (graph!!.plans.first{it.id==b.planId}.name+" · "+b.date+" · #"+b.number)
        },{bill=it})
        if(c.amount==null)YField(word("原件上的组成金额（可暂留）","原本の内訳金額（保留可）")+" · "+p.file.account_currency,
            supplied,{supplied=it},numeric=true)
        YButton(word("关联到期次","請求回に関連付け"),{sourceComponent=null;stage(StatementAction.Component(index,bill,c.row_id,supplied))},
            Modifier.testTag("review-component-$index"),primary=true,compact=true,enabled=bills.any{it.id==bill}&&!busy)
        if(link!=null)YLink(word("解除期次关联","請求回との関連を解除"),{sourceComponent=null;stage(StatementAction.Component(index,null,c.row_id))})
    }
    val suggestions=remember(active){active.result.differences.associate{it.rowId to it.candidatePostingIds}}
    fun methodConflict(file:StatementFile,row:StatementRow,post:ReconcilePosting)=post.credit&&post.direction=="out"&&
        post.kind in setOf("expense","transfer")&&s.visibleById[post.eventId]?.accountId==post.accountId&&file.paymentConflict(row,post)
    val opening=remember(activeAccount,active,graph){
        if(activeAccount.type=="CREDIT"&&graph!=null)openingCheck(activeAccount,active,graph,active.file.statement_info?.payment_date)else null
    }
    var correctingOpening by rememberSaveable(batchId){mutableStateOf(false)}
    if(correctingOpening&&opening!=null&&graph!=null){
        OpeningCorrectionSheet(s,graph,opening,vm){correctingOpening=false}
        return
    }
    fun rowGroup(file:StatementFile,row:StatementRow):Int {
        if(row.row_id in reviewRows.openPeriodConflicts)return 7
        if(file.periodComponent(row))return 5
        if(opening!=null && row.row_id !in exactByRow && row.row_id !in decisionsByRow &&
            (row.row_id in active.batch.links().reservedOpeningRows(file) || activeAccount.openingEvidence(file,row)!=null ||
                components.any{it.row_id==row.row_id && graph!=null && s.openingPurchaseTargets(graph,file,it).isNotEmpty()}))return 6
        val ids=suggestions[row.row_id].orEmpty()+listOfNotNull(decisionsByRow[row.row_id]?.saved?.postingId)
        return when {
            ids.mapNotNull(postings::get).any{methodConflict(file,row,it)}->4
            ids.isNotEmpty()->3
            else->1
        }
    }
    val activeDebts=remember(s.accounts){s.accounts.filter{it.active && AccountType.valueOf(it.type).debt}}
    val scheduledDebits by remember(s,graph,activeAccount.id){
        lazy{
            val today=java.time.LocalDate.now(vm.repository.clock).toString()
            graph?.let{f->
                val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
                activeDebts.flatMap{s.financialAccountSummary(f,it.id,today,stale).debits}
                    .filter{it.needsFunding && it.accountId==activeAccount.id}.groupBy{it.scheduledDate}
            }.orEmpty()
        }
    }
    fun matchingDebts(row:StatementRow,date:String):List<AccountEntity>{
        val named=activeDebts.filter{row.summary.contains(it.name,ignoreCase=true)}
        if(named.isNotEmpty())return named
        val amount=Money.parse(row.settlement.amount,Currency.valueOf(row.settlement.currency)).minor
        val groups=scheduledDebits[date].orEmpty().filter{it.currency==row.settlement.currency}.groupBy{it.sourceId}
        return activeDebts.filter{debt->groups[debt.id]?.let{items->
            items.map{it.amountMinor}.knownTotal()==amount || items.any{it.amountMinor==amount}
        }==true}
    }
    fun suspectedRepayment(row:StatementRow)=activeDebts.isNotEmpty() &&
        (row.event_hint=="repayment" || matchingDebts(row,row.posted_date?:row.date).isNotEmpty())
    @Composable fun RowReference(key:Pair<String,String>,occupied:Boolean,from:String){
        val other=projections.first{it.batch.id==key.first}
        val row=other.file.rows.first{it.row_id==key.second}
        val prefix=if(key.first!=batchId)batchTitle(activeAccount.name,other.file)+" · " else ""
        val name=prefix+rowFacts(other.file,row)
        if(occupied)ReviewWarning(word("以下原件已使用这笔记录","この記録を使用中の原本")+"\n"+name)else YText(name,13)
        YLink(word("查看","見る"),{
            if(key.first==batchId)selectFocus("row:${key.second}")
            else vm.openCommandStatement(s.book.id,CommandStatementSource(key.first,key.second,null,focusReview=true))
        },Modifier.testTag("review-reference-$from-${key.second}"))
    }
    @Composable fun StatementRowView(row:StatementRow) {
        val p=active
        val file=p.file
        val exact=exactByRow[row.row_id]
        val manual=decisionsByRow[row.row_id]
        val balanceLink=row.row_id in p.batch.links().openingRows
        val balanceResolved=row.row_id in p.openingRows
        val linkedOpening=components.indices.firstOrNull{i->components[i].kind=="purchase" && components[i].row_id==row.row_id && i.toString() in reviewRows.links}
        val openingIndex=linkedOpening ?: components.indices.firstOrNull{i->components[i].row_id==row.row_id &&
            graph?.let{s.openingPurchaseTargets(it,file,components[i]).isNotEmpty()}==true}
        val group=rowGroup(file,row)
        val sourceAmount=row.settlement.amount.toBigDecimal()
        val candidates=remember(p,row,postings,owners){
            val suggested=suggestions[row.row_id].orEmpty()
            if(exact!=null||group==5||group==6||openingIndex in verified)emptyList() else file.rankedCandidates(row,postings.values.toList(),activeAccount.openingDate).filter{post->
                post.postingId in suggested||post.postingId==manual?.saved?.postingId||
                    manual!=null&&!manual.active&&(post.eventId==manual.original.eventId ||
                        kotlin.math.abs(file.dayDifference(row,post))<=4 && post.amount.compareTo(sourceAmount)==0)||
                    post.postingId in owners&&(file.postingDate(post)==row.date&&post.amount.compareTo(sourceAmount)==0||
                        post.merchant.isNotBlank()&&post.merchant.equals(row.summary.trim(),ignoreCase=true))
            }
        }
        fun occupied(post:ReconcilePosting)=owners[post.postingId]?.takeUnless{it==(batchId to row.row_id)}
        val available=candidates.filter{occupied(it)==null}
        val tied=group==3&&manual==null&&available.any{file.postingDate(it)==row.date&&it.amount.compareTo(sourceAmount)==0&&file.consistent(row,it)}
        val needsSelection=candidates.size>1||tied||available.any{p.contenders[it.postingId].orEmpty().size>1}
        // A picker choice belongs to the current decision, including its absence.
        var selectedId by rememberSaveable(batchId,row.row_id,manual?.saved){mutableStateOf<String?>(null)}
        val chosenId=selectedId?:manual?.saved?.postingId
        val selectedPost=available.find{it.postingId==chosenId}?:available.singleOrNull()?.takeUnless{needsSelection}
        val paymentFacts=listOfNotNull(row.payment)+file.rowComponents(row).mapNotNull{it.payment}
        val statedCount=paymentFacts.firstNotNullOfOrNull{it.installment_count}
        val statedMethod=paymentFacts.firstNotNullOfOrNull{it.method}?.uppercase()?:statedCount?.let{"INSTALLMENT"}
        val correction=group==4&&(selectedPost==null||methodConflict(file,row,selectedPost))
        val pending=remember(s,file,row.direction){s.statementPendingSettlements(file,row.direction)}
        var method by rememberSaveable(row.row_id,selectedPost?.postingId){mutableStateOf(statedMethod?.takeUnless{it=="OTHER"})}
        var periods by rememberSaveable(row.row_id,selectedPost?.postingId){mutableStateOf(statedCount?.toString().orEmpty())}
        var paymentMonth by rememberSaveable(row.row_id,selectedPost?.postingId){mutableStateOf("")}
        var fee by rememberSaveable(row.row_id,selectedPost?.postingId){mutableStateOf("")}
        val status=when{
            balanceResolved || openingIndex in verified->word("已含在期初欠款","期首債務に計上済み")
            balanceLink || linkedOpening!=null->word("期初资料有变，请重新核对","期首情報が変わりました。再確認してください")
            group==6->word("待核对期初","期首を要確認")
            file.periodComponent(row)->if(row in settledRows)word("已关联期次","請求回に関連済み")else word("待关联期次","請求回の確認待ち")
            exact!=null->word("自动对上","自動照合")
            manual?.active==true->{
                val post=postings.getValue(manual.saved.postingId)
                val diff=sourceAmount-post.amount
                val days=kotlin.math.abs(file.dayDifference(row,post))
                word("已关联 · ","関連付け済み・")+post.displayMerchant(s)+" "+md(file.postingDate(post))+
                    (if(diff.signum()!=0)word(" · 保留金额差异 ","・金額差 ")+signedMoney(Currency.valueOf(post.currency),Money.parseSigned(diff.toPlainString(),Currency.valueOf(post.currency)).minor)else "")+
                    if(days!=0L)word(" · 相差 $days 天","・${days} 日差")else ""
            }
            manual!=null->word("记账已改动，需重新核对","記録が変わったため再照合")
            candidates.isNotEmpty()&&available.isEmpty()->word("对应记账已被占用","対応記録は使用中")
            row.row_id in differences->word("待核对","要照合")
            else->word("没有对应的记账","対応する記録なし")
        }
        val linkedPost=postings[exact?.postingId?:manual?.saved?.postingId]
        val linked=linkedPost?.let{s.visibleById[it.eventId]}
        val repay=row.direction=="out" && activeAccount.type==AccountType.BANK.name &&
            (manual==null || manual.active) && (linked?.kind=="REPAYMENT" ||
                ((linked?.kind=="EXPENSE" || linked==null && group==1) && suspectedRepayment(row)))
        ReviewRowFrame(row.date,"statement-row-${row.row_id}",source={
            val separator=if(LocalYohaku.current.id=="magazine")"\n" else " · "
            val facts=word("原件：","原本：")+rowFacts(file,row,separator)
            if(group in 3..4&&available.size<=1&&manual==null)
                YLink(facts,{rowId=row.row_id},Modifier.testTag("statement-details-${row.row_id}"))
            else ExpandableSource(facts,lines=6,size=14,bold=true)
            row.balance_after?.let{YText(word("行后余额","取引後残高")+" · "+receiptCurrencyText(it.amount,it.currency),11)}
        },evidence={
            if(group!=5) {
                StatementLocationLinks(row.locations?.filter{loc->origins.any{o->o.sources.any{it.file.id==loc.file_id}}},origins){originalPage=it}
                row.source_ref?.takeIf{row.locations.isNullOrEmpty()}?.let{YText((if(LocalYohaku.current.id=="journal")"📎 "else word("来源行","元の行")+" · ")+it,10)}
            }
        },ledger={
            YText(status,12,Modifier.testTag("statement-status-${row.row_id}"),color=LocalYohaku.current.warm)
            if(row.row_id in p.periodConflicts)YText(word("账本归属 ${linkedPost?.billingMonth} 期，原件列在 ${file.statedClosingMonth(s.cardRules)} 期。","帳簿は ${linkedPost?.billingMonth} 締め、原本は ${file.statedClosingMonth(s.cardRules)} 締めです。")+
                (if(group!=7)word("账单已确认或已还款，保留账本归属。","請求の確定・支払済みのため帳簿の締め月を維持します。")else ""),12,Modifier.testTag("statement-period-conflict-${row.row_id}"),color=LocalYohaku.current.warm)
            if(manual!=null&&!manual.active){
                val old=manual.original
                YText(word("原确认","前回の確認")+" · "+old.occurredDate+" / "+old.postedDate+" · "+old.currency+" "+old.amount,12)
                manual.current?.let{post->YText(word("当前记账","現在の記録")+" · "+post.occurredDate+" / "+post.postedDate+" · "+post.currency+" "+post.amount,12)}
            }
            val posting=exact?.postingId ?: manual?.takeIf{it.active}?.saved?.postingId
            if(linked?.ordinarySinglePurchase==true && posting!=null && graph!=null &&
                !s.financialSourceOwned(graph,linked.id) && file.singlePurchaseBill(row,activeAccount,linked.date).input!=null)
                YButton(word("采用原件建立实际账单","原本から確定請求を登録"),{stage(StatementAction.Bill(row.row_id,posting))},compact=true)
            if(linked!=null)YLink(if(manual?.active==true)word("查看记录","記録を見る")else word("对应记账","対応記録")+" · "+linked.merchant.ifBlank{linked.date},{onRecord(linked)},Modifier.testTag("statement-open-record-${row.row_id}"))
        },candidates={
            val candidate=selectedPost?.postingId?:manual?.saved?.postingId?:exact?.postingId?:available.firstOrNull()?.postingId
            val others=p.contenders[candidate].orEmpty().filterNot{it==(batchId to row.row_id)}
            if(others.isNotEmpty()){
                val n=others.size+1
                ReviewWarning(if(manual?.active==true||exact!=null)word("另有 ${others.size} 条原件也以这笔记录为候选","ほかの原本明細 ${others.size} 件もこの記録を候補としています")
                    else word("这笔账本记录同时是 $n 条原件的候选。\n请对照两边内容后选择。","この記録は原本 $n 行の候補です。\n両方の内容を見比べて選んでください。"))
                others.forEach{RowReference(it,false,row.row_id)}
            }else if(manual==null&&available.isNotEmpty())YText(word("请核对两边是否为同一笔","同じ取引か両方の内容をご確認ください"),13,bold=true)
            var limit by rememberSaveable(batchId,row.row_id){mutableIntStateOf(5)}
            if(manual?.active!=true)for(post in candidates.take(limit)){
                val owner=occupied(post)
                val days=kotlin.math.abs(file.dayDifference(row,post))
                val delta=sourceAmount-post.amount
                val detail=listOfNotNull(word("账本：","帳簿：")+postingFacts(file,post,s),
                    when(delta.signum()) {
                        -1 -> word("原件低于账面","原本の方が少ない")+" "+receiptCurrencyText(delta.toPlainString(),post.currency)
                        1 -> word("原件高于账面","原本の方が多い")+" +"+receiptCurrencyText(delta.toPlainString(),post.currency)
                        else -> null
                    },
                    if(days!=0L)word("相差 ${days} 天","${days} 日差")else null).joinToString(" · ")
                if(owner!=null){
                    ReviewCandidate(detail,false,false,"review-candidate-${row.row_id}-${post.postingId}"){}
                    RowReference(owner,true,row.row_id)
                }else if(needsSelection) {
                    ReviewCandidate(detail,post==selectedPost,true,
                        "review-candidate-${row.row_id}-${post.postingId}"){selectedId=post.postingId}
                }else YText(detail,13,bold=true)
                if(owner==null&&group==4&&methodConflict(file,row,post))ReviewMethodDifference(post,statedMethod,statedCount)
            }
            if(manual?.active!=true&&candidates.size>limit)
                YLink(word("继续查看","続きを見る")+" · "+(candidates.size-limit),{limit+=20})
            if(manual==null&&available.size>1)
                YLink(word("查看候选与差异","候補と差異を見る"),{rowId=row.row_id},Modifier.testTag("statement-candidates-${row.row_id}"))
            if(manual?.active==true&&correction&&selectedPost!=null){
                ReviewMethodDifference(selectedPost,statedMethod,statedCount)
            }
        },actions={
            @Composable fun RepayLink()=YLink(word("核对实际还款","実際の返済を確認"),{repaymentRow=row.row_id},
                Modifier.testTag("statement-repay-"+row.row_id))
            if(group==6){
                val date=md(activeAccount.openingDate)
                val principal=Money(Currency.valueOf(activeAccount.currency),activeAccount.openingMinor).display()
                val reserved=balanceLink||linkedOpening!=null
                val resolved=balanceResolved||openingIndex in verified
                if(!resolved){
                    YText(word("建账日 $date 之前的消费。标记只说明这笔已含在期初欠款里，不改账户本金（现为 $principal）","記録開始日 $date より前の利用です。期首残高に含まれることを記録するだけで、口座の元金（現在 $principal）は変わりません"),13)
                    val label=if(reserved)word("重新确认","再確認")else word("这笔已含在期初欠款","この利用額は期首債務に計上済み")
                    if(openingIndex==null || balanceLink){
                        if(activeAccount.openingEvidence(file,row)!=null)YButton(label,{stage(StatementAction.Opening(row.row_id,true,reconfirm=balanceLink))},
                            Modifier.testTag("review-opening-"+row.row_id),primary=true,compact=true)
                    }else graph?.let{s.openingPurchaseTargets(it,file,components[openingIndex])}.orEmpty().forEach{bill->
                        YButton(label+" · "+bill.date,{stage(StatementAction.Component(openingIndex,bill.id,row.row_id))},
                            Modifier.testTag("review-opening-"+row.row_id),primary=true,compact=true)
                    }
                }
                if(reserved)YLink(word("取消标记","記録を取り消す"),{
                    stage(if(balanceLink)StatementAction.Opening(row.row_id,false)else StatementAction.Component(requireNotNull(linkedOpening),null,row.row_id))
                })else if(activeAccount.active)YLink(word("期初里没有这笔 · 补记","期首に含まれていない・追加記録"),{supplement=row.row_id},Modifier.testTag("statement-supplement-${row.row_id}"))
            }
            if(group==6)Unit else if(group==7)linkedPost?.let{post->s.statementMoveTarget(file,post,row)?.let{month->
                YButton(word("按原件归到 $month 期","原本に合わせ $month 締めにする"),{stage(StatementAction.Move(post.postingId,month,row.row_id))},Modifier.testTag("review-align-${row.row_id}"),primary=true,compact=true,enabled=!busy)
            }.also{if(manual!=null)YLink(word("查看关联","関連を確認"),{rowId=row.row_id},Modifier.testTag("statement-decision-${row.row_id}"))}}else if(group==5){
                periodIndices.filter{components[it].row_id==row.row_id}.forEach{index->ComponentFields(index)}
                if(row !in settledRows)YLink(word("另发云端办理","別のクラウド手続きを依頼"),{cloudRequest(p,row)})
            }else if(exact==null){
                if(correction&&selectedPost!=null) {
                    if(statedMethod==null||statedMethod=="OTHER")YSelect(word("核实的付款方式","確認した支払方法"),method,
                        listOf("SINGLE","INSTALLMENT","REVOLVING","BONUS","DEFERRED").map{it as String? to cardPaymentLabel(it)},{method=it})
                    if(method=="INSTALLMENT"&&statedCount==null)YField(word("核对分期次数","分割回数を確認"),periods,{periods=it},numeric=true)
                    if(method=="DEFERRED"){
                        YField(word("付款月（YYYY-MM）","支払月（YYYY-MM）"),paymentMonth,{paymentMonth=it})
                        YField(word("手续费（未知留空）","手数料（不明なら空欄）"),fee,{fee=it},numeric=true)
                    }
                }
                if(selectedPost!=null&&manual?.active!=true)ReviewComparison(rowFacts(file,row,separator="\n"),postingFacts(file,selectedPost,s,separator="\n"))
                when {
                    group==1&&activeAccount.active->YButton(word("补记","追加記録"),{supplement=row.row_id},
                        Modifier.testTag("statement-supplement-${row.row_id}"),primary=true,compact=true,enabled=!busy)
                    correction->YButton(word("更正付款方式","支払方法を訂正"),{
                        stage(StatementAction.Method(row.row_id,requireNotNull(selectedPost).postingId,requireNotNull(method),periods.toIntOrNull(),paymentMonth,fee))
                    },Modifier.testTag("review-method-${row.row_id}"),primary=true,compact=true,
                        enabled=!busy&&selectedPost!=null&&method!=null&&(method!="INSTALLMENT"||(periods.toIntOrNull()?:0)>0)&&
                            (method!="DEFERRED"||runCatching{YearMonth.parse(paymentMonth)}.isSuccess))
                    group==3||group==4->if(manual?.active!=true && (openingIndex==null || available.isNotEmpty()))YButton(word("关联此记录","この記録に関連付け"),{
                        stage(StatementAction.Associate(row.row_id,requireNotNull(selectedPost).postingId))
                    },Modifier.testTag("review-link-${row.row_id}"),primary=true,compact=true,enabled=!busy&&selectedPost!=null)
                }
                if(group==3&&manual?.active!=true&&activeAccount.active)
                    YButton(word("都不是 · 补记这笔","どれも違う・この明細を追加記録"),{supplement=row.row_id},Modifier.testTag("statement-supplement-${row.row_id}"),compact=true,enabled=!busy)
                YActionRow {
                    if(repay)RepayLink()
                    if(group==1)YLink(word("另发云端办理","別のクラウド手続きを依頼"),{cloudRequest(p,row)})
                    if(!correction&&selectedPost!=null&&selectedPost.amount.compareTo(sourceAmount)!=0&&
                        selectedPost.kind in setOf("expense","income","transfer","refund"))
                        YLink(word("改为流水金额","明細金額に変更")+" "+receiptCurrencyText(row.settlement.amount,row.settlement.currency),
                            {stage(StatementAction.Amount(row.row_id,selectedPost.postingId))})
                    selectedPost?.let{post->s.statementMoveTarget(file,post,row)?.let{month->
                        YLink(word("修正归期","締め月を訂正")+" → "+month,{stage(StatementAction.Move(post.postingId,month,row.row_id))})
                    }}
                    when {
                        manual!=null->YLink(word("查看关联","関連を確認"),{rowId=row.row_id},Modifier.testTag("statement-decision-${row.row_id}"))
                        pending.postings.isNotEmpty()||pending.repayments.isNotEmpty()->YLink(word("核实待入账记录","未計上の記録を確認"),{rowId=row.row_id},Modifier.testTag("statement-actual-${row.row_id}"))
                    }
                }
            }else if(repay)RepayLink()
        },actionPanel=false)
    }
    val origin=returned?.takeIf{route=="statements" && it.bookId==s.book.id && it.batchId==batchId}
    val matched=settledRows.find{it.row_id==origin?.row?.row_id}
    LaunchedEffect(origin,matched){
        if(matched!=null){
            selectFocus("row:${matched.row_id}")
            vm.statementReturn.value=null
        }
    }
    val period=vm.statementPeriod.collectAsStateWithLifecycle().value
    val periodFacts=period?.takeIf{it.accountId==active.file.account_id && it.from!=null && it.to!=null}
    val checklist=remember(evidence,periodFacts){periodFacts?.let{
        evidence.evaluateStatementDeclaration(it.accountId,requireNotNull(it.from),requireNotNull(it.to))
    }}
    val manuallyChecked=confirmations.manuallyChecked()
    val conflicts=checklist?.conflicts.orEmpty().filterNot{it.posting.id in manuallyChecked}
    val remaining=checklist?.rows.orEmpty().filterNot{it.resolved}
    val file=active.file
    val groups=openRows.groupBy{rowGroup(file,it)}
    // Opening purchases are outside the period window but still belong to this batch.
    val nextRow=if(checklist==null)openRows.firstOrNull() else
        remaining.firstOrNull{it.key.batchId==batchId}?.source ?: groups[6]?.firstOrNull()
    val explicitRow=active.file.rows.find{focus=="row:${it.row_id}"}
    val explicitPart=focus?.removePrefix("part:")?.toIntOrNull()?.takeIf{it in periodIndices}
    val focused=if(explicitPart!=null)null else explicitRow ?: nextRow
    val currentPart=explicitPart ?: reviewRows.pendingParts.firstOrNull()?.takeIf{focused==null && periodFacts==null}
    // Keep the displayed item selected as saving moves it from pending to settled.
    LaunchedEffect(batchId,focused?.row_id,currentPart){
        if(focus==null)focus=focused?.let{"row:${it.row_id}"} ?: currentPart?.let{"part:$it"}
    }
    val nextPart=checklist?.components?.firstOrNull{!it.resolved}
    val otherRow=remaining.firstOrNull{it.key.batchId!=batchId}
    // A card original with a known closing month lists the period's purchases; what it lacks is "not in this original".
    val closing=remember(file,s){file.statedClosingMonth(s.cardRules).takeIf{activeAccount.type==AccountType.CREDIT.name}}
    val carried=remember(s,active,closing){closing?.let{month->s.visibleEvents.filter{e->
        val by=e.cardBillingMonth
        e.accountId==file.account_id && by!=null && by>month && e.movableCardPurchase() && e.id !in active.periodConflicts.values &&
            s.cardRules.ruleBillingMonth(e.accountId,e.date,e.cardPaymentMode?:"SINGLE")?.let{it.toString()<=month}==true
    }.sortedBy{it.date}}.orEmpty()}
    // A carried purchase waits only until some original lists it.
    val listedEvents=remember(evidence,closing){s.statementBillingLinks(evidence.reviews).mapNotNull{link->postings[link.postingId]?.takeIf{it.billingMonth==link.month}?.eventId}.toSet()}
    val labels=listOf(word("明细有、账本无","明細のみ"),if(closing!=null)word("本期原件未包含","今期の原本にない記録")else word("仅账本有","帳簿のみ"),word("金额或日期接近","金額・日付が近い記録"),
        word("卡付款方式不同","カードの支払方法が異なる"),word("往期分期、结转或息费","過去の分割・繰越・利息と手数料"),word("建账日之前","記録開始日より前"),word("归属账期不一致","締め月が原本と異なる"))
    val parts=labels.mapIndexed{i,label->label to when(i+1){
        2->active.result.ledgerOnly.size.takeIf{file.complete && file.issues.isEmpty()}
        5->groups[5].orEmpty().size
        else->groups[i+1].orEmpty().size
    }}+listOf(word("另核组成","別途確認する内訳") to reviewRows.pendingParts.size)
    val hasBalances=file.opening_balance!=null || file.closing_balance!=null || file.rows.any{it.balance_after!=null} || file.statement_info?.total!=null
    var issuesOpen by rememberSaveable(batchId){mutableStateOf(false)}
        val upload={
            val period=vm.statementPeriod.value?.takeIf{it.bookId==s.book.id && it.accountId==active.file.account_id}
            val seed=active.evidenceTarget("")
            vm.openStatementConversion(seed.copy(from=period?.from ?: seed.from,to=period?.to ?: seed.to))
        }
    LazyPage(chrome,batchId,modifier,listState,top={
        YTitle(batchTitle(activeAccount.name,active.file),pageFlow=true,compact=true)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
            YLink(word("查看账期","照合期間を見る"),{
                vm.openStatementPeriod(vm.statementPeriod.value?.takeIf{it.bookId==s.book.id && it.accountId==active.file.account_id}
                    ?: StatementPeriodTarget(s.book.id,active.file.account_id))
            },Modifier.testTag("statement-batch-period"),arrow=true)
        }
        if(projections.size>1)YSelect(if(projections.all{it.batch.accountId==activeAccount.id})word("本账户的原件","この口座の原本")else word("整个账本","帳簿全体"),active.batch.id,projections.map{
            it.batch.id to ((s.accounts.find{a->a.id==it.batch.accountId}?.name?:"")+" · "+it.file.from+" · "+word("原件 ${it.file.rows.size} 行","原本 ${it.file.rows.size} 行"))
        },{vm.openStatementBatch(it)},Modifier.testTag("statement-batch"))
        if(choosingMore&&actions.isNotEmpty())YButton(word("预览所选补记","選択した追加記録を確認")+" · "+actions.size,{preview(actions)})
        active.let { p->
            val file=p.file
            val account=s.accounts.first{it.id==file.account_id}
            UndoLocalReview(vm,s.book.id,"batch:${p.batch.id}")
            val overlaps=projections.filter{it.batch.id!=p.batch.id&&it.file.account_id==file.account_id&&it.file.from<=file.to&&it.file.to>=file.from}
            ThemeAuditPanel(account.name,Modifier.testTag("statement-summary"),caption=word("原件概览","原本の概要"),showRule=projections.size==1) {
                if(file.source!=account.name)ExpandableSource(file.source)
                YText(word("原件覆盖","原本の範囲")+" · "+rangeText(file.from,file.to),12,color=LocalYohaku.current.muted)
                ReviewCounts(settledRows.size,openRows.size,parts)
                if(!file.complete||file.issues.isNotEmpty())YText(word("原件覆盖不完整，无法判定仅账本有的笔数。整期状态见账期页。","原本が一部のため帳簿のみの件数は判定できません。全期間の状態は照合期間で確認できます。"),12,Modifier.padding(top=8.dp))
                if(focused==null && currentPart==null && reviewRows.pending==0 && file.issues.isEmpty()&&conflicts.isEmpty()){
                    val conclusion=if(settledRows.isEmpty() && verified.isEmpty())word("本批没有待核项目","この資料に未照合の項目はありません")
                        else word("本批所列项目已全部对上","この資料の記載項目はすべて照合済み")
                    YText(conclusion,14,Modifier.testTag("statement-batch-complete"),bold=true,color=LocalYohaku.current.accent)
                }
                if(file.complete&&file.issues.isEmpty())YText(word("交易区间完整","取引期間の明細が揃っています"),12,Modifier.padding(top=8.dp))
                val adjacentFrom=java.time.LocalDate.parse(file.from).minusDays(1).toString()
                val adjacentTo=java.time.LocalDate.parse(file.to).plusDays(1).toString()
                confirmations.filter{it.row.accountId==account.id && it.row.to>=adjacentFrom && it.row.from<=adjacentTo}.forEach {
                    YText(statementDeclarationLabel(it),12)
                }
                val target=origins.lastOrNull()?.target
                RecordFacts(listOfNotNull(
                    target?.month?.let{word("请求月份","依頼月") to it},
                    target?.from?.takeIf{it!=file.from||target.to!=file.to}?.let{word("本期核对范围","今回の照合範囲") to "$it — ${target.to}"},target?.paymentDate?.let{word("扣款日","引落日") to it},
                    target?.note?.takeIf{it.isNotBlank()}?.let{word("待查问题","確認したい点") to it}))
                listOfNotNull(file.opening_balance?.let{word("原件期初余额","原本の期首残高") to it},
                    file.closing_balance?.let{word("原件期末余额","原本の期末残高") to it}).forEach{(label,endpoint)->
                    YText(label+" · "+endpoint.date+" · "+receiptCurrencyText(endpoint.balance.amount,endpoint.balance.currency),12)
                    StatementLocationLinks(endpoint.locations,origins){originalPage=it}
                }
                YLink(word("查看来源与原件","出典と原本を見る"),{showSources=true},Modifier.testTag("statement-sources"))
                if(!account.active)YText(word("此账户已停用。补记前请先启用账户。","この口座は停止中です。追加記録するには口座を有効にしてください。"),12,color=LocalYohaku.current.warm)
                if(file.issues.size>1)YLink(word("原件有 ${file.issues.size} 处疑点 ›","原本に要確認箇所 ${file.issues.size} 件 ›"),{issuesOpen=!issuesOpen})
                if(issuesOpen || file.issues.size==1)file.issues.forEach{YText(it,11,color=LocalYohaku.current.warm)}
                if(overlaps.isNotEmpty())YText(word("与 ${overlaps.size} 份已导入流水的区间重叠。","取込済みの明細 ${overlaps.size} 件と期間が重なっています。"),12,color=LocalYohaku.current.warm)
                YActionRow {
                    if(reviewRows.pending>0 || nextPart!=null || otherRow!=null || active.file.issues.isNotEmpty())
                        YLink(statementUploadLabel(account.type),upload,Modifier.testTag("statement-import-entry"))
                    else YButton(statementUploadLabel(account.type),upload,Modifier.testTag("statement-import-entry"),primary=true,enabled=!busy)
                }
            }
        }
    }) {
        if(focused!=null || currentPart!=null || checklist!=null)item("review-current"){StatementItem{
            if(focused!=null){
                ThemeSection(if(focused in settledRows)word("已核明细","照合済み明細")else if(focused in groups[6].orEmpty())word("建账日之前","記録開始日より前")else if(periodFacts!=null)word("本期待核明细","この期間の未照合明細")else word("待核明细","未照合明細"),"REVIEW")
                key(focused.row_id){StatementRowView(focused)}
            }else currentPart?.let{index->ThemeAuditPanel(word("本期待核组成","この期間の未照合内訳"),caption=word("原件","原本")){ComponentFields(index)}}
            if((focused!=null && focused in settledRows) || (currentPart!=null && currentPart in verified)) {
                val part=if(checklist==null)reviewRows.pendingParts.firstOrNull() else null
                when {
                    nextRow!=null->{
                        val detail=rowFacts(file,nextRow)
                        YButton(word("下一项 · ","次の項目・")+detail+" ›",{selectFocus("row:${nextRow.row_id}")},Modifier.testTag("review-next"),primary=true)
                    }
                    part!=null->YButton(word("下一项 · 组成 ","次の項目・内訳 ")+(components[part].original_date ?: componentLabel(components[part].kind))+" ›",
                        {selectFocus("part:$part")},Modifier.testTag("review-next"),primary=true)
                    checklist!=null && (nextPart!=null || otherRow!=null || checklist.issues.isNotEmpty() || conflicts.isNotEmpty())->Unit
                    active.result.ledgerOnly.isNotEmpty()->{
                        val n=active.result.ledgerOnly.size
                        YLink(if(closing!=null)word("还剩 $n 笔本期原件未包含","今期の原本にない記録が残り $n 件")else word("还剩 $n 笔仅账本记录","帳簿のみの記録が残り $n 件"),{
                            val firstGroup=groups[1].orEmpty()
                            scope.launch{listState.animateScrollToItem(3+(if(hasBalances)1 else 0)+(if(firstGroup.isEmpty())0 else 1+firstGroup.size))}
                        })
                    }
                    file.issues.isNotEmpty()->YLink(word("原件有疑点，请查看来源","原本に要確認箇所があります"),{showSources=true})
                    periodFacts!=null && (openRows.isNotEmpty() || reviewRows.pendingParts.isNotEmpty())->YLink(word("查看账期","照合期間を見る"),{vm.openStatementPeriod(periodFacts)})
                    else->YText(word("本批已全部对上","この資料はすべて照合済み"),13)
                }
            }
            if(nextRow==null && checklist!=null) {
                val issue=checklist.issues.firstOrNull()
                val conflict=conflicts.firstOrNull()
                val posting=conflict?.posting
                when {
                    otherRow!=null -> YButton(word("本期待核明细","この期間の未照合明細")+" · "+otherRow.source.summary,{
                        vm.openStatementBatch(otherRow.key.batchId,period,CommandStatementSource(otherRow.key.batchId,otherRow.key.rowId,null,true))
                    })
                    nextPart!=null -> YButton(word("本期待核组成","この期間の未照合内訳"),{
                        vm.openStatementBatch(nextPart.batchId,period,CommandStatementSource(nextPart.batchId,null,nextPart.index,true))
                    })
                    issue!=null -> YButton(word("本期资料疑点","この期間の要確認箇所")+" · "+issue.text,{
                        if(issue.batchId==batchId)showSources=true else vm.openStatementBatch(issue.batchId,period)
                    })
                    posting!=null -> {
                        val event=s.visibleById.getValue(posting.eventId)
                        val name=event.merchant.ifBlank{entryKindName(EntryKind.valueOf(event.kind))}
                        val amount=Money(Currency.valueOf(posting.currency),kotlin.math.abs(posting.deltaMinor)).display()
                        val fact="${md(conflict.date)} $name $amount"
                        YButton(word("账本有、原件没有 · $fact · 去核实","帳簿にだけある記録・$fact・確認する"),{
                            vm.openStatementPeriod(requireNotNull(periodFacts).copy(focusPosting=posting.id))
                        },Modifier.testTag("statement-check-posting-${posting.id}"))
                        YLink(word("查看记录","記録を見る"),{onRecord(event)})
                    }
                }
            }
        }}
        active.let{p->
            val file=p.file
            if(hasBalances)item("balance-comparison"){StatementItem{StatementBalances(s,activeAccount,p,vm){rowId=it}}}
            val standalone=(reviewRows.pendingParts+verified.filter{matchedOpen && file.rows.none{row->row.row_id==components[it].row_id && file.periodComponent(row)}}).distinct()-listOfNotNull(currentPart).toSet()
            for(index in 1..7){
                if(index==6&&opening!=null&&(opening.listed.isNotEmpty()||active.batch.links().openingRows.isNotEmpty()))
                    item("opening-check"){StatementItem{OpeningCheckPanel(opening){correctingOpening=true}}}
                val group=groups[index].orEmpty().filterNot{it==focused}
                val label=labels[index-1]
                val count=when(index){2->p.result.ledgerOnly.size+carried.size;5->group.size+standalone.size;else->group.size}
                if(count==0)continue
                item{StatementItem{
                    val unit=when(index){
                        2->listOfNotNull(word("账本 ${p.result.ledgerOnly.size} 笔","帳簿 ${p.result.ledgerOnly.size} 件").takeIf{p.result.ledgerOnly.isNotEmpty()},
                            word("已顺延 ${carried.size} 笔","繰越 ${carried.size} 件").takeIf{carried.isNotEmpty()}).joinToString(" · ")
                        5->listOfNotNull(word("原件 ${group.size} 行","原本 ${group.size} 行").takeIf{group.isNotEmpty()},
                            word("${standalone.size} 项组成","内訳 ${standalone.size} 件").takeIf{standalone.isNotEmpty()}).joinToString(" · ")
                        else->word("原件 $count 行","原本 $count 行")
                    }
                    ReviewGroup(index,label,unit)
                }}
                items(group,key={"row-"+it.row_id}){row->StatementItem{
                    ReviewCompactRow(row.locations?.firstNotNullOfOrNull{it.line},row.date,row.summary,
                        (if(row.direction=="out")"−" else "+")+receiptCurrencyText(row.settlement.amount,row.settlement.currency),
                        "review-compact-${row.row_id}",{selectFocus("row:${row.row_id}")})
                }}
                if(index==2)items(p.result.ledgerOnly,key={"ledgerOnly-"+it}){id->StatementItem{
                    val post=postings.getValue(id)
                    val event=s.visibleById.getValue(post.eventId)
                    val byDate=s.cardRules.carriedMonth(event)?.let{s.cardRules.ruleBillingMonth(event.accountId,event.date,requireNotNull(event.cardPaymentMode))}
                    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        ReviewCompactRow(null,file.postingDate(post),event.merchant.ifBlank{event.note}+
                            (byDate?.let{word(" · 从 $it 期顺延"," · $it 期から繰越")}?:""),
                            (if(post.direction=="out")"−"else "+")+receiptCurrencyText(post.amount.toPlainString(),post.currency),"review-ledger-$id",{onRecord(event)})
                        val held=graph?.let{s.billingMonthHold(it,event.id)}
                        if(held!=null)YText(localizedRepositoryMessage(held),11,color=LocalYohaku.current.muted)
                        else s.statementMoveTarget(file,post)?.let{next->
                            YLink(word("顺延到下期 · 待 $next 期原件确认（推荐）","翌期へ繰越・$next 期の原本で確認（推奨）"),
                                {stage(StatementAction.Move(id,next))},Modifier.testTag("review-move-$id"))
                            YText(word("卡公司晚入账时会列在下期原件。不是这张卡的消费或金额有误，请点开记录修改。","計上が遅れると翌期の原本に載ります。このカードの利用でない・金額違いなら記録を開いて修正してください。"),11,color=LocalYohaku.current.muted)
                        }
                    }
                }}
                if(index==2&&carried.isNotEmpty()){
                    item("carried-header"){StatementItem{YText(word("已顺延到之后的账期 · ${carried.size} 笔","後の期へ繰越済み・${carried.size} 件"),13,color=LocalYohaku.current.muted)}}
                    items(carried,key={"carried-"+it.id}){event->StatementItem{
                        ReviewCompactRow(null,event.date,event.merchant.ifBlank{event.note}+(if(event.id in listedEvents)word(" · 已由 ${event.cardBillingMonth} 期原件确认"," · ${event.cardBillingMonth} 期の原本で確認済み")
                                else word(" · 待 ${event.cardBillingMonth} 期原件确认"," · ${event.cardBillingMonth} 期の原本で確認")),
                            "−"+s.accountMoney(event).display(),"review-carried-${event.id}",{onRecord(event)})
                    }}
                }
                if(index==5)items(standalone,key={"component-$it"}){i->StatementItem{
                    val c=components[i]
                    if(i in verified)ThemeAuditPanel(word("原件组成","原本の内訳"),showCaption=false){ComponentFields(i)}
                    else ReviewCompactRow(c.locations?.firstNotNullOfOrNull{it.line},c.original_date ?: c.original_period.orEmpty(),componentLabel(c.kind),
                        c.amount?.let{receiptCurrencyText(it.amount,it.currency)} ?: word("金额未知","金額不明"),"review-compact-component-$i",{selectFocus("part:$i")})
                }}
            }
            val otherMatched=settledRows.filterNot{it==focused}
            if(otherMatched.isNotEmpty()) {
                item{StatementItem{RecurringProcessedHeader(word("已匹配","一致済み"),word("原件 ${otherMatched.size} 行","原本 ${otherMatched.size} 行"),matchedOpen,"statement-matched-toggle"){matchedOpen=!matchedOpen}}}
                if(matchedOpen)items(otherMatched,key={"row-"+it.row_id}){StatementItem{StatementRowView(it)}}
            }
            item{StatementItem{
                val file=p.file
                file.statement_info?.let{info->ThemeAuditPanel(word("账单补充资料","請求補足資料"),showCaption=false) {
                    StatementInfoFacts(info,showTitle=false)
                    StatementLocationLinks(info.locations,origins){originalPage=it}
                    if(verified.isNotEmpty()&&!matchedOpen)YLink(word("查看已核组成","照合済み内訳を見る")+" · "+verified.size,{matchedOpen=true})
                    if(file.singleBillEvidence()&&activeAccount.type in listOf("CREDIT","LOAN"))YButton(word("选择正式账单并预览确认","正式な請求を選び確認"),{billChooser=true},Modifier.testTag("statement-confirm-bill-info"),enabled=!busy)
                    else if(info.scope=="whole_period"&&activeAccount.type in listOf("CREDIT","LOAN")){
                        YButton(word("核对本期应付","この期間の支払額を照合"),{requestOpen=true},Modifier.fillMaxWidth().testTag("statement-open-request"),primary=true,enabled=graph!=null)
                    }else YText(word("资料已存 · 待对正","資料を保存済み・照合待ち"),12,Modifier.testTag("statement-head-evidence-only"))
                }}
                YActionRow {
                    YLink(word("查看转账 / 还款两端关联","振替・返済の両側の関連を見る"),{showSides=true},Modifier.testTag("statement-sides"))
                    YButton(word("导出识别结果 JSON","認識結果を JSON で保存"),{export.launch(null)},Modifier.testTag("statement-export-original"),enabled=!busy)
                    YLink(word("删除此核对资料","この照合資料を削除"),{deleting=true},Modifier.testTag("statement-delete"))
                }
            }}
        }
    }
    active.let{p->
        val file=p.file
        val account=activeAccount
        sourceComponent?.let{index->components.getOrNull(index)?.let{component->
            if(originalPage==null)YSheet(word("原件组成","原本の内訳"),{sourceComponent=null}){
                val source=file.rows.find{it.row_id==component.row_id}
                if(editComponent && index in periodIndices)ComponentFields(index)
                else {
                    YText(listOfNotNull(componentLabel(component.kind),component.original_period?:file.statement_info?.original_period,
                        component.amount?.let{receiptCurrencyText(it.amount,it.currency)},source?.summary,component.source_ref?:source?.source_ref).joinToString(" · "),15)
                    StatementLocationLinks(component.locations.orEmpty().ifEmpty{source?.locations.orEmpty()},origins){originalPage=it}
                    if(editComponent){
                        if(source!=null)YButton(word("核对所属明细","対応する明細を照合"),{sourceComponent=null;selectFocus("row:${source.row_id}")})
                        else StatementEvidenceLink(vm,p.evidenceTarget(""),onOpen={sourceComponent=null})
                    }
                }
            }
        }}
        rowId?.let{id->file.rows.find{it.row_id==id}?.let { row-> StatementDifferenceSheet(s,p,projections,row,vm,{rowId=null},{eventId,postedDate,postingId->rowId=null;onActual(eventId,file.account_id,row,postedDate,postingId,p.batch.id)},{event->rowId=null;onRecord(event)},
            onUnlink={rowId=null;selectFocus("row:$id");stage(StatementAction.Unlink(id))},
            onAdd=if(account.active&&decisionsByRow[id]?.active!=true)({rowId=null;supplement=id})else null,
            onCloud={rowId=null;cloudRequest(p,row)}) } }
        if(actions.isNotEmpty()&&trial==null&&!busy&&!choosingMore)YSheet(word("所选操作","選択した操作"),{actions=emptyList()}){
            YButton(word("重新预览","再プレビュー"),{preview(actions)})
        }
        trial?.let{current->YSheet(word("核对变更","変更内容を確認"),{trial=null;actions=emptyList()},showCaption=false){
            if(stale)YText(word("资料已变化，请重新核对下列金额","資料が変わりました。次の金額を再確認してください"),12)
            current.actions.forEach{a->
                val r=file.rows.find{it.row_id==a.rowId}
                if(a is StatementAction.Unlink || a is StatementAction.Associate){
                    val book=current.basis.state.ledger
                    val source=requireNotNull(r)
                    val post=(a as? StatementAction.Associate)?.let{action->book.reconciliationPostings().first{it.postingId==action.posting}}
                    val other=if(post!=null)postingFacts(file,post,book,separator="\n")
                        else postingFacts(file,FileProtocols.json.decodeFromString<ReviewedPostingFact>(current.basis.decisions.single{it.batchId==batchId&&it.rowId==a.rowId}.postingJson),book,separator="\n")
                    YText(if(a is StatementAction.Unlink)word("解除关联","関連を解除")
                        else reviewAssociationLabel(source.settlement.amount,requireNotNull(post).amount.toPlainString()),15,bold=true)
                    ReviewComparison(rowFacts(file,source,separator="\n"),other)
                    if(a is StatementAction.Unlink)YText(word("解除后，原件和账本记录都保留","関連を解除しても明細と記録は残ります"),13)
                    YLink(word("剔除此项","この項目を除外"),{preview(actions-a)})
                    return@forEach
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    YText((r?.summary?:account.name)+" · "+when(a){
                        is StatementAction.Form->word("从原流水保存","元明細から保存")
                        is StatementAction.Add->word("补记","追加記録")+" · "+current.basis.state.ledger.categories.first{it.id==a.category}.name+if(account.type=="CREDIT")" · "+cardPaymentLabel(a.method)else ""
                        is StatementAction.Unlink,is StatementAction.Associate->error("shown above")
                        is StatementAction.Amount->word("改为流水金额","明細金額に変更")+" "+r?.settlement?.amount.orEmpty()
                        is StatementAction.Bill->word("采用原件建立实际账单","原本から確定請求を登録")
                        is StatementAction.Method->word("更正付款方式","支払方法を訂正")+" · "+reviewMethodLabel(a.choice,a.periods)
                        is StatementAction.Move->word("移至账期","請求締め月を変更")+" "+a.month
                        is StatementAction.Opening->if(a.included)word("已含在期初欠款","期首債務に含まれる利用")else word("解除期初关联","期首との関連を解除")
                        is StatementAction.Component->word("核对组成与期次","内訳と請求回を照合")
                    },13,Modifier.weight(1f))
                    YLink(word("剔除此项","この項目を除外"),{preview(actions-a)})
                }
            }
            val mark=current.actions.singleOrNull()
            if(opening!=null && (mark is StatementAction.Opening&&mark.included||mark is StatementAction.Component&&mark.billId!=null&&components[mark.index].kind=="purchase")){
                val marked=opening.marked+opening.listed.filterKeys{it==mark.rowId}
                val c=Currency.valueOf(account.currency)
                val sum=Money(c,marked.values.sum()).display()
                val name=opening.plan?.name
                val amount=financialAmount(c,opening.plan?.principalMinor)
                YText(word("标记后：本原件已标期初 ${marked.size} 条 $sum","記録後：この原本で期首に含めた明細 ${marked.size} 件 $sum")+
                    if(name!=null)word("；$name 本金 $amount。原件可能没有列全，两者不要求相等。","、$name の元金 $amount。原本に全明細がない場合もあり、一致は必須ではありません。")else "",13)
            }
            current.periods.sortedWith(compareBy<Pair<FinancialBillEntity?,FinancialBillEntity?>>({(before,after)->(before?:after)?.number},{(before,_)->if(before==null)1 else 0})).forEach{(before,after)->
                val finance=current.basis.state.finance
                fun label(b:FinancialBillEntity?)=b?.let{it.date+" · "+Money(Currency.valueOf(account.currency),it.totalMinor).display()}?:"—"
                val period="#"+(before?:after)?.number+" · "
                if(before!=null&&before==after){
                    val plan=finance.plans.first{it.id==before.planId}
                    val reasons=listOfNotNull(
                        if(finance.repaymentAllocations.any{it.billId==before.id})word("已有付款分配","支払充当済み")else null,
                        if(before.confirmed)word("平台已确认","請求確定済み")else null,
                        if(finance.billAdjustments.any{it.billId==before.id}||finance.arrangements.any{it.originalPlanId==plan.id||it.targetPlanId==plan.id})
                            word("已有办理记录","手続き済み")else null,
                        if(plan.reconciliationJson!=null)word("已有账单核对","請求照合済み")else null,
                        if(before.date<current.basis.today.toString())word("已过预计日","予定日経過")else null)
                    YText(word("保留","保持")+" "+period+label(before),12)
                    if(reasons.isNotEmpty())YText(reasons.joinToString(" · "),11,color=LocalYohaku.current.warm)
                }else if(before==null&&after!=null){
                    val date=md(after.date)
                    YText(word("新增账单 · $date 扣款 · ","請求を追加・$date 引落・")+Money(Currency.valueOf(account.currency),after.totalMinor).display(),13)
                }else if(after==null)YText(word("撤下原账单 ","元の請求を取り下げ ")+period+label(before),13)
                else YText(word("更新账单 ","請求を更新 ")+period+label(before)+" → "+label(after),13)
            }
            DeclarationImpact(current.affectedDeclarations,s)
            ReviewImpactPanel(current.impact){
                YButton(word("确认这 ${current.actions.size} 项","この ${current.actions.size} 件を確定"),{vm.execute{
                    if(vm.repository.commitStatementActions(current)){trial=null;actions=emptyList();vm.haptic(Haptic.Done)}
                    else {trial=null;stale=true;trial=vm.repository.previewStatementActions(s.book.id,p.batch.id,actions)}
                }},Modifier.fillMaxWidth().testTag("review-confirm"),primary=true,enabled=!busy)
            }
            if(current.actions.all{it is StatementAction.Add})YLink(word("继续选择其他流水","ほかの明細も選ぶ"),{trial=null;choosingMore=true})
        }}
        repaymentRow?.let{id->file.rows.find{it.row_id==id}?.let{row->
            val post=postings[exactByRow[id]?.postingId?:decisionsByRow[id]?.takeIf{it.active}?.saved?.postingId]
            var bankDate by rememberSaveable(batchId,id){mutableStateOf(row.posted_date?:row.date)}
            var dateChecked by rememberSaveable(batchId,id){mutableStateOf(false)}
            val previous=s.repayments.find{it.eventId==post?.eventId}
            val debts=s.accounts.filter{AccountType.valueOf(it.type).debt && (if(previous!=null)it.id==previous.debtAccountId else it.active)}
            fun open(debt:String){
                val draft=StatementSupplementSeed(s.book.id,account.id,row,EntryKind.REPAYMENT,
                    post?.occurredDate?:row.occurred_date?:row.date,post?.postedDate?:bankDate,
                    batchId=p.batch.id,reviewedPostingId=post?.postingId,reviewedEventRevision=post?.let{s.visibleById[it.eventId]?.revision})
                financialSeedJson=vm.repository.json.encodeToString(StatementSupplementSeed.serializer(),draft)
                financialAccount=debt;financialKind=EntryKind.REPAYMENT.name;repaymentRow=null
            }
            val candidates=if(previous!=null)debts else matchingDebts(row,bankDate).ifEmpty{debts}
            if(post==null&&file.date_basis!="posted_date"&&row.posted_date==null&&!dateChecked){
                YSheet(word("先核实扣款日","引落日の確認"),{repaymentRow=null}){
                    YText(word("原件只有发生日，填写实际入账日后可继续还款。","原本には利用日のみ記載されています。実際の出金日を入力して続けてください。"),13)
                    var owner by remember{mutableStateOf<YDateSelection?>(null)}
                    YDateFields(listOf(YDateField("posted",word("实际入账日","実計上日"),bankDate)),owner,{owner=it},{_,date->bankDate=date})
                    YButton(word("按此入账日继续","この出金日で続ける"),{dateChecked=true},primary=true)
                }
            }else if(candidates.size==1){LaunchedEffect(id){open(candidates.single().id)}}
            else YSheet(word("选择还款账户","返済先を選択"),{repaymentRow=null}){
                YText(word("无法唯一确定这笔扣款对应的债务账户，请选择。","この引落の返済先を特定できません。口座を選択してください。"),13)
                candidates.forEach{d->YButton(d.name+" · "+d.currency,{open(d.id)},Modifier.fillMaxWidth())}
                if(debts.isEmpty())YText(word("此账本还没有可选的债务账户","この帳簿には選択可能な債務口座がありません"),13)
            }
        }}
        if(account.active)supplement?.let{id->file.rows.find{it.row_id==id}?.let{row->StatementSupplementSheet(s,file,row,vm,{supplement=null},
            if(postings.values.any{it.accountId==account.id&&it.direction==row.direction&&it.currency==row.settlement.currency&&it.postingId !in owners})
                ({supplement=null;rowId=id})else null,{add->supplement=null;stage(add)},{draft->supplement=null;onSupplement(draft.copy(batchId=p.batch.id))},{draft:StatementSupplementSeed,debt:String->
            supplement=null;financialAccount=debt;financialKind=draft.kind.name
            val origin=draft.copy(batchId=p.batch.id)
            financialSeedJson=vm.repository.json.encodeToString(StatementSupplementSeed.serializer(),origin)
            vm.selectedStatementBatch.value=p.batch.id
        })}}
        if(origin!=null && origin.kind !in setOf(EntryKind.REPAYMENT,EntryKind.BORROWING) && matched==null){
            file.rows.find{it.row_id==origin.row.row_id}?.let{row->
                StatementDifferenceSheet(s,p,projections,row,vm,{vm.statementReturn.value=null},{event,date,posting->
                    vm.statementReturn.value=null;onActual(event,file.account_id,row,date,posting,p.batch.id)
                },{vm.statementReturn.value=null;onRecord(it)},onUnlink={vm.statementReturn.value=null;selectFocus("row:${row.row_id}");stage(StatementAction.Unlink(row.row_id))})
            }
        }
        if(deleting)YSheet(word("删除核对资料","照合資料を削除"),{deleting=false}) {
            YText(word("删除本批原件与核对关联，并撤回依赖其明细的区间确认。手动账目保留。","このバッチの原本と照合関連を削除し、明細に基づく期間確認を取り消します。手動記録は保持されます。"),13)
            YButton(word("确认删除资料","資料の削除を確認"),{vm.execute(onSuccess={deleting=false}){vm.repository.deleteStatement(s.book.id,p.batch.id);vm.haptic(Haptic.Removed)}},Modifier.testTag("statement-delete-confirm"),primary=true,enabled=!busy)
            YLink(word("取消","キャンセル"),{if(!busy)deleting=false})
        }
        if(showSources&&originalPage==null)YSheet(word("来源与原件","出典と原本"),{showSources=false}){
            RecordFacts(listOf(word("核对方式","照合方法") to if(file.date_basis=="posted_date")word("按入账日对账","計上日で照合")else word("按利用日对账","利用日で照合")))
            file.issues.forEach{YText(it,12,color=LocalYohaku.current.warm)}
            if(origins.none{it.sources.isNotEmpty()})YText(word("本机没有这份原件的图片（备份不含原图）","この端末には原本の画像がありません（バックアップに画像は含まれません）"),12)
            origins.forEach{origin->
                val r=origin.receipt
                ThemeAuditPanel(word("结果版本","結果バージョン")+" ${r.resultVersion}",showCaption=false){
                    RecordFacts(listOf(word("归档日期","保存日") to Instant.ofEpochMilli(r.importedAt).atZone(ZoneId.systemDefault()).toLocalDate().toString()))
                    origin.target?.previousResult?.let{previous->
                        RecordFacts(listOf(word("补图所依据的结果","追加資料の元の結果") to "v${previous.version}"))
                    }
                    origin.sources.forEach{src->YLink(src.file.name,{originalPage=OriginalPage(src,null)},Modifier.testTag("statement-source-${src.file.id}"))}
                }
            }
            related.mapNotNull{id->batches.find{it.id==id}}.forEach{other->
                val f=FileProtocols.statement(other.originalJson)
                YLink(word("查看关联批次","関連資料を見る")+" · "+f.source+" · "+f.from,{showSources=false;vm.openStatementBatch(other.id)})
            }
        }
        originalPage?.let{StatementSourceSheet(it,vm){originalPage=null}}
        if(requestOpen&&graph!=null){
            val supplied=file.closingMonth(s.cardRules)
            var periodAccepted by remember(batchId){mutableStateOf(false)}
            val saved=graph.requests.find{it.sourceBatchId==batchId}?.originalPeriod
            val month=supplied?:saved?:chosenPeriod.takeIf{periodAccepted}
            if(month==null)YSheet(word("核实原账期","元の請求期間を確認"),{requestOpen=false}){
                YField(word("原账期（YYYY-MM）","元の締め月（YYYY-MM）"),chosenPeriod,{chosenPeriod=it})
                YButton(word("查看本期组成","この期間の内訳を見る"),{periodAccepted=true},primary=true,enabled=runCatching{YearMonth.parse(chosenPeriod).toString()==chosenPeriod}.getOrDefault(false))
            }else FinancialRequestSheet(s,graph,vm,account,month,p.batch.id,{requestOpen=false})
        }
        if(billChooser&&file.singleBillEvidence())StatementBillChooser(s,p,graph,{billChooser=false},{billId=it;billChooser=false},{billChooser=false;onFinancial(account.id)})
        if(file.singleBillEvidence())billId?.let { id->graph?.bills?.firstOrNull{it.id==id}?.let { bill->
            val info=file.statement_info
            fun value(money:FileMoney?)=money?.takeIf{it.currency==account.currency}?.amount.orEmpty()
            FinancialBillConfirmationEditor(s,account.id,bill,Currency.valueOf(account.currency),vm,{billId=null},
                initial=KnownBillDraft(info?.payment_date?:bill.date,value(info?.total),value(info?.principal),value(info?.fees),bill.paymentAccountId))
        } }
    }
    if(showSides)StatementSidesSheet(s,projections,{showSides=false},onRecord)
    val debt=s.accounts.find{it.id==financialAccount}
    fun closeFinancialEditor(){financialSeedJson=null;financialKind=null;financialAccount=null}
    if(financialKind==EntryKind.REPAYMENT.name&&debt!=null&&graph!=null)FinancialRepaymentEditor(s,debt,graph,vm,::closeFinancialEditor,RepaymentAnchor.Source(requireNotNull(seed)))
    if(financialKind==EntryKind.BORROWING.name&&debt!=null)FinancialBorrowingEditor(s,debt,vm,::closeFinancialEditor,eventId=seed?.reviewedPostingId?.let{postings[it]?.eventId},statementSeed=seed)
}

@Composable private fun StatementItem(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().padding(pageContentPadding()).padding(top=15.dp),verticalArrangement=Arrangement.spacedBy(15.dp),content=content)
}

@Composable internal fun StatementSideFacts(s:BookSnapshot,event:EventEntity,projections:List<StatementReviewProjection>,
    statuses:List<StatementDeclarationStatus> = statementEvidence()?.statuses.orEmpty()) {
    val postings=s.storedPostings.filter{it.eventId==event.id}
    val exact=projections.flatMap{it.result.exact}.map{it.postingId}.toSet()
    val manual=projections.flatMap{it.decisions}.filter{it.active}.map{it.saved.postingId}.toSet()
    RecordFacts(postings.map { posting->
        val account=s.accounts.first{it.id==posting.accountId}
        val appChecked=statuses.any{it.valid && it.mode==StatementDeclarationMode.MANUAL &&
            it.row.accountId==account.id && it.evaluation.postings.any{p->p.posting.id==posting.id}}
        account.name to when {
            posting.id in exact->StatementDeclarationMode.ALL_LISTED.label()+" · "+word("自动对上","自動照合")
            posting.id in manual->StatementDeclarationMode.ALL_LISTED.label()+" · "+word("已关联","関連付け済み")
            appChecked->StatementDeclarationMode.MANUAL.label()
            else->word("未核对","未照合")
        }
    })
    s.repayments.find{it.eventId==event.id&&postings.none{p->p.accountId==it.debtAccountId}}?.let { r->
        YText((s.accounts.find{it.id==r.debtAccountId}?.name.orEmpty())+" · "+word("未核对","未照合"),11,color=LocalYohaku.current.muted)
    }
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
    ThemeAuditPanel(word("流水核对状态","明細の照合状態"),Modifier.testTag("record-statement-sides"),showCaption=false) {StatementSideFacts(s,event,current.reviews,current.statuses)}
}

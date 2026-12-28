package com.yohaku.expensetracker.ui.features

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.cloud.statementTarget
import com.yohaku.expensetracker.data.cloud.statementOrigins
import com.yohaku.expensetracker.domain.reconcile.*
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.Haptic

/** One statement: how far it is, the item being checked, then everything else. */
@Composable internal fun StatementBatchScreen(s:BookSnapshot,vm:AppViewModel,active:StatementReviewProjection,onRecord:(EventEntity)->Unit,
    onSupplement:(StatementSupplementSeed)->Unit,onActual:(String,String,StatementRow,String,String,String)->Unit,onFinancial:(String)->Unit,
    modifier:Modifier,head:@Composable ()->Unit) {
    val context=LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val postings=remember(s){s.reconciliationPostings().associateBy{it.postingId}}
    val evidence=statementEvidence() ?: return
    val confirmations=evidence.statuses
    val projections=balanceReviewProjections()
    val batches=remember(projections){projections.map{it.batch}}
    val batchId=active.batch.id
    val file=active.file
    val undoScope="batch:$batchId"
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
    val order=remember(batchId){LazyOrder()}
    val scope=rememberCoroutineScope()
    fun scrollTo(key:String)=scope.launch{withFrameNanos{};order.indexOf(key)?.let{listState.animateScrollToItem(it)}}
    fun selectFocus(key:String){focus=key;scrollTo("review-current")}
    var editComponent by rememberSaveable(batchId){mutableStateOf(false)}
    var sourceComponent by rememberSaveable(batchId){mutableStateOf<Int?>(null)}
    val commandRow by vm.commandStatementSource.collectAsStateWithLifecycle()
    LaunchedEffect(batchId,commandRow){
        commandRow?.takeIf{it.batch==batchId}?.let{source->
            when {
                source.component!=null && source.focusReview->{
                    val part=file.componentEvidence().getOrNull(source.component)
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
    var ignoredOpen by rememberSaveable(batchId){mutableStateOf(false)}
    var detailsOpen by rememberSaveable(batchId){mutableStateOf(false)}
    var batchOpen by rememberSaveable(batchId){mutableStateOf(false)}
    var issuesOpen by rememberSaveable(batchId){mutableStateOf(false)}
    var chosenPeriod by rememberSaveable(batchId){mutableStateOf(file.to.take(7))}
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
    val activeAccount=s.accounts.first{it.id==file.account_id}
    val currency=Currency.valueOf(activeAccount.currency)
    val exactByRow=remember(active){active.result.exact.associateBy{it.rowId}}
    val decisionsByRow=remember(active){active.decisions.associateBy{it.saved.rowId}}
    val differences=remember(active){active.result.differences.map{it.rowId}.toSet()}
    val reviewRows=remember(active,graph){StatementReviewRows(active,graph)}
    val components=reviewRows.components
    val periodIndices=reviewRows.periodIndices
    val verified=reviewRows.verified
    val (settledRows,openRows)=reviewRows.rows
    // What each wording was filed under before; candidates and new records use it, nothing is decided by it.
    val aliases=remember(s,projections){s.statementMerchantAliases(projections)}
    var actions by remember(batchId){mutableStateOf(emptyList<StatementAction>())}
    var trial by remember(batchId){mutableStateOf<StatementActionReview?>(null)}
    var failure by remember(batchId){mutableStateOf<Exception?>(null)}
    var chosenAdds by remember(batchId){mutableStateOf(emptyList<StatementAction.Add>())}
    var stale by remember(batchId){mutableStateOf(false)}
    var leavingTrial by remember(batchId){mutableStateOf(false)}
    var supplementDraft by remember(batchId){mutableStateOf<StatementAction.Add?>(null)}
    fun reservedBills(rowId:String)=chosenAdds.filterNot{it.rowId==rowId}.mapNotNull{it.occurrence}.toSet()
    suspend fun loadPreview(next:List<StatementAction>) {
        try {trial=vm.repository.previewStatementActions(s.book.id,batchId,next)}
        catch(e:CancellationException){throw e}
        catch(e:Exception){failure=e;vm.haptic(Haptic.Error)}
    }
    fun preview(next:List<StatementAction>) {
        vm.repository.dropLocalReview(s.book.id,undoScope)
        trial=null;actions=next;stale=false;failure=null
        if(next.firstOrNull() is StatementAction.Add)chosenAdds=next.filterIsInstance<StatementAction.Add>()
        if(next.isNotEmpty())vm.execute{loadPreview(next)}
    }
    fun exclude(action:StatementAction) {
        if(action is StatementAction.Add)chosenAdds=chosenAdds-action
        preview(actions-action)
    }
    fun stage(action:StatementAction) {
        val rest=if(action is StatementAction.Add)chosenAdds.filter{it.rowId!=action.rowId}else emptyList()
        preview(rest+action)
    }
    val owners=remember(projections){buildMap {
        projections.forEach{p->
            val owned=p.result.exact.map{it.postingId to it.rowId}+p.decisions.map{it.saved.postingId to it.saved.rowId}
            for((post,row) in owned)put(post,p.batch.id to row)
        }
    }}
    fun cloudRequest(row:StatementRow) {
        vm.statementCommandSeed.value=active.evidenceTarget(row.summary,row.row_id)
        vm.navigate("command-submit")
    }
    @Composable fun ComponentFields(index:Int)=Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(15.dp)) {
        val c=components[index]
        val source=file.rows.find{it.row_id==c.row_id}
        val link=reviewRows.links[index.toString()]
        val bills=graph?.let{s.componentTargets(it,file,c)}.orEmpty()
        var bill by rememberSaveable(batchId,index,link){mutableStateOf(link?.billId)}
        var supplied by rememberSaveable(batchId,index,link){mutableStateOf(link?.suppliedAmount?.amount.orEmpty())}
        GuardFormChanges(bill,supplied)
        YText(listOfNotNull(componentLabel(c.kind),c.original_period?.let{billMonthName(it)},c.original_date?.let(::md)).joinToString(" · "),13,color=LocalYohaku.current.muted)
        c.amount?.let{YText(receiptCurrencyText(it.amount,it.currency),22,number=true)}
        StatementLocationLinks(c.locations.orEmpty().ifEmpty{source?.locations.orEmpty()},origins){originalPage=it}
        if(link!=null)YStatusTag(if(index in verified)word("已关联账单","請求に関連済み")else word("账单已改动，待核对","請求が変更・要確認"),warning=index !in verified)
        val targets=remember(index){FormTargets()}
        YSelect(word("对应哪期账单","対応する請求"),bill,listOf(null to word("请选择","選んでください"))+bills.map{b->
            b.id as String? to componentBill(b,currency)
        },{bill=it},targets.at("bill"))
        if(c.amount==null)YField(word("金额","金額"),supplied,{supplied=it},targets.at("amount"),numeric=true,placeholder=word("可稍后填写","後で入力できます"))
        val gaps=buildList {
            if(bills.none{it.id==bill})add(FormGap("bill",word("对应哪期账单","対応する請求")))
            if(c.amount==null&&supplied.isNotBlank()&&supplied.minorOrNull(currency)==null)add(FormGap("amount",word("有效的金额","正しい金額")))
        }
        FormGapHint(gaps,targets)
        YButton(word("关联到这期账单","この請求に関連付け"),{sourceComponent=null;stage(StatementAction.Component(index,bill,c.row_id,supplied))},
            Modifier.testTag("review-component-$index"),primary=true,compact=true,enabled=gaps.isEmpty()&&!busy)
        if(link!=null)YLink(word("解除账单关联","請求との関連を解除"),{sourceComponent=null;stage(StatementAction.Component(index,null,c.row_id))})
    }
    val suggestions=remember(active){active.result.differences.associate{it.rowId to it.candidatePostingIds}}
    fun methodConflict(row:StatementRow,post:ReconcilePosting)=post.credit&&post.direction=="out"&&
        post.kind in setOf("expense","transfer")&&s.visibleById[post.eventId]?.accountId==post.accountId&&file.paymentConflict(row,post)
    val opening=remember(activeAccount,active,graph){
        if(activeAccount.type=="CREDIT"&&graph!=null)openingCheck(activeAccount,active,graph,file.statement_info?.payment_date)else null
    }
    var correctingOpening by rememberSaveable(batchId){mutableStateOf(false)}
    if(correctingOpening&&opening!=null&&graph!=null){
        OpeningCorrectionSheet(s,graph,opening,vm){correctingOpening=false}
        return
    }
    val billedOpening=remember(s,graph,active){components.filter{c->graph!=null&&s.openingPurchaseTargets(graph,file,c).isNotEmpty()}.mapNotNull{it.row_id}.toSet()}
    fun rowGroup(row:StatementRow):Int {
        if(row.row_id in reviewRows.openPeriodConflicts)return 7
        if(file.periodComponent(row))return 5
        if(opening!=null && row.row_id !in exactByRow && row.row_id !in decisionsByRow &&
            (row.row_id in active.batch.links().reservedOpeningRows(file) || activeAccount.openingEvidence(file,row)!=null || row.row_id in billedOpening))return 6
        val ids=suggestions[row.row_id].orEmpty()+listOfNotNull(decisionsByRow[row.row_id]?.saved?.postingId)
        return when {
            ids.mapNotNull(postings::get).any{methodConflict(row,it)}->4
            ids.isNotEmpty()->3
            else->1
        }
    }
    val activeDebts=remember(s.accounts){s.accounts.filter{it.active && AccountType.valueOf(it.type).debt}}
    val scheduledDebits by remember(s,graph,activeAccount.id){
        lazy{
            val today=LocalDate.now(vm.repository.clock).toString()
            graph?.let{f->
                val stalePlans=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
                activeDebts.flatMap{s.financialAccountSummary(f,it.id,today,stalePlans).debits}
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
    @Composable fun RowReference(key:Pair<String,String>,from:String){
        val other=projections.first{it.batch.id==key.first}
        val row=other.file.rows.first{it.row_id==key.second}
        val prefix=if(key.first!=batchId)batchTitle(activeAccount.name,other.file)+" · " else ""
        val name=prefix+rowFacts(other.file,row)
        YLink(name,{
            if(key.first==batchId)selectFocus("row:${key.second}")
            else vm.openCommandStatement(s.book.id,CommandStatementSource(key.first,key.second,null,focusReview=true))
        },Modifier.fillMaxWidth().testTag("review-reference-$from-${key.second}"),arrow=true)
    }
    @Composable fun StatementRowView(row:StatementRow) {
        val t=LocalYohaku.current
        val exact=exactByRow[row.row_id]
        val manual=decisionsByRow[row.row_id]
        val balanceLink=row.row_id in active.batch.links().openingRows
        val balanceResolved=row.row_id in active.openingRows
        val linkedOpening=components.indices.firstOrNull{i->components[i].kind=="purchase" && components[i].row_id==row.row_id && i.toString() in reviewRows.links}
        val openingIndex=linkedOpening ?: components.indices.firstOrNull{i->components[i].row_id==row.row_id &&
            graph?.let{s.openingPurchaseTargets(it,file,components[i]).isNotEmpty()}==true}
        val group=rowGroup(row)
        val sourceAmount=row.settlement.amount.toBigDecimal()
        val sourceMoney=receiptCurrencyText(row.settlement.amount,row.settlement.currency)
        val known=remember(s,aliases,row){s.suggestStatementMerchant(row.summary,aliases)?.merchant?.name}
        val candidates=remember(active,row,postings,owners,known){
            val suggested=suggestions[row.row_id].orEmpty()
            if(exact!=null||group==5||group==6||openingIndex in verified)emptyList() else file.rankedCandidates(row,postings.values.toList(),activeAccount.openingDate,known).filter{post->
                post.postingId in suggested||post.postingId==manual?.saved?.postingId||
                    manual!=null&&!manual.active&&(post.eventId==manual.original.eventId ||
                        kotlin.math.abs(file.dayDifference(row,post))<=4 && post.amount.compareTo(sourceAmount)==0)||
                    post.postingId in owners&&(file.postingDate(post)==row.date&&post.amount.compareTo(sourceAmount)==0||
                        post.merchant.isNotBlank()&&post.merchant.equals(row.summary.trim(),ignoreCase=true))
            }
        }
        fun occupied(post:ReconcilePosting)=owners[post.postingId]?.takeUnless{it==(batchId to row.row_id)}
        val (available,taken)=candidates.partition{occupied(it)==null}
        val tied=group==3&&manual==null&&available.any{file.postingDate(it)==row.date&&it.amount.compareTo(sourceAmount)==0&&file.consistent(row,it)}
        val needsSelection=candidates.size>1||tied||available.any{active.contenders[it.postingId].orEmpty().size>1}
        // A picker choice belongs to the current decision, including its absence.
        var selectedId by rememberSaveable(batchId,row.row_id,manual?.saved){mutableStateOf<String?>(null)}
        val chosenId=selectedId?:manual?.saved?.postingId
        val selectedPost=available.find{it.postingId==chosenId}?:available.singleOrNull()?.takeUnless{needsSelection}
        val paymentFacts=listOfNotNull(row.payment)+file.rowComponents(row).mapNotNull{it.payment}
        val statedCount=paymentFacts.firstNotNullOfOrNull{it.installment_count}
        val statedMethod=paymentFacts.firstNotNullOfOrNull{it.method}?.uppercase()?:statedCount?.let{"INSTALLMENT"}
        val correction=group==4&&(selectedPost==null||methodConflict(row,selectedPost))
        val pending=remember(s,file,row.direction){s.statementPendingSettlements(file,row.direction)}
        var method by rememberSaveable(row.row_id,selectedPost?.postingId){mutableStateOf(statedMethod?.takeUnless{it=="OTHER"})}
        var periods by rememberSaveable(row.row_id,selectedPost?.postingId){mutableStateOf(statedCount?.toString().orEmpty())}
        var paymentMonth by rememberSaveable(row.row_id,selectedPost?.postingId){mutableStateOf("")}
        var fee by rememberSaveable(row.row_id,selectedPost?.postingId){mutableStateOf("")}
        GuardFormChanges(selectedId,method,periods,paymentMonth,fee)
        val linkedPost=postings[exact?.postingId?:manual?.saved?.postingId]
        val linked=linkedPost?.let{s.visibleById[it.eventId]}
        val (status,attention)=when{
            balanceResolved || openingIndex in verified->word("已含在期初欠款","期首残債に計上済み") to false
            balanceLink || linkedOpening!=null->word("期初资料有变，请重新核对","期首情報が変わりました。再確認してください") to true
            group==6->word("待核对期初","期首を要確認") to true
            file.periodComponent(row)->if(row in settledRows)word("已关联账单","請求に関連済み") to false else word("待关联账单","請求の確認待ち") to true
            group==7->word("交易匹配，账期待核","取引一致・締め月を要確認") to true
            exact!=null->word("已对上","照合済み") to false
            manual?.active==true->word("已关联","関連付け済み") to false
            manual!=null->word("记录已改动，待重新核对","記録が変わったため再照合") to true
            candidates.isNotEmpty()&&available.isEmpty()->word("记录已被占用","対応記録は使用中") to true
            row.row_id in differences->word("待核对","要照合") to true
            else->word("账本没有这笔","帳簿に記録なし") to true
        }
        val waitingBills=if(group==1&&manual==null&&exact==null)remember(s,row,chosenAdds){
            val reserved=reservedBills(row.row_id)
            s.occurrencesForStatementRow(activeAccount.id,row).filterNot{it.id in reserved}
        }else emptyList()
        val repay=row.direction=="out" && activeAccount.type==AccountType.BANK.name &&
            (manual==null || manual.active) && (linked?.kind=="REPAYMENT" ||
                ((linked?.kind=="EXPENSE" || linked==null && group==1) && suspectedRepayment(row)))
        val byPosting=file.date_basis=="posted_date"
        val basis=if(byPosting)word("入账","計上")else word("消费","利用")
        val amount=(if(row.direction=="out")"−"else "+")+sourceMoney
        ReviewRowFrame(row.date,basis,"statement-row-${row.row_id}",source={
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically){
                if(group in 3..4&&available.size<=1&&manual==null)
                    YLink(row.summary,{rowId=row.row_id},Modifier.testTag("statement-details-${row.row_id}"),arrow=true)
                else ExpandableSource(row.summary,lines=3,size=16,bold=true)
                val price=if(t.id=="objects")Modifier.background(t.surface,RoundedCornerShape(7.dp)).padding(horizontal=7.dp)else Modifier
                YText(amount,if(t.id=="magazine")19 else 16,price,number=true,bold=true)
            }
        },status={
            YStatusTag(status,Modifier.testTag("statement-status-${row.row_id}"),warning=attention)
        },evidence={
            val otherDate=if(byPosting)row.occurred_date else row.posted_date
            val dates=listOfNotNull(rowRef(file,row),if(t.id!="journal")basis+" "+md(row.date)else null,
                otherDate?.takeIf{it!=row.date}?.let{(if(byPosting)word("消费 ","利用 ")else word("入账 ","計上 "))+md(it)})
            YText(dates.joinToString(" · "),12,color=t.muted)
            row.balance_after?.let{YText(word("余额","残高")+" "+receiptCurrencyText(it.amount,it.currency),t.type.label,color=t.muted)}
            if(group!=5) {
                StatementLocationLinks(row.locations?.filter{loc->origins.any{o->o.sources.any{it.file.id==loc.file_id}}},origins){originalPage=it}
                row.source_ref?.takeIf{row.locations.isNullOrEmpty()}?.let{YText((if(t.id=="journal")"📎 "else "")+it,t.type.label,color=t.muted)}
            }
        },ledger={
            if(manual?.active==true)linkedPost?.let{post->
                val diff=sourceAmount-post.amount
                val days=kotlin.math.abs(file.dayDifference(row,post))
                val kept=listOfNotNull(
                    if(diff.signum()!=0)word("金额差 ","金額差 ")+signedMoney(Currency.valueOf(post.currency),Money.parseSigned(diff.toPlainString(),Currency.valueOf(post.currency)).minor)else null,
                    if(days!=0L)word("相差 $days 天","${days} 日差")else null)
                if(kept.isNotEmpty())YText(kept.joinToString(" · "),12,Modifier.testTag("statement-difference-${row.row_id}"))
            }
            if(row.row_id in active.periodConflicts)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                val ledgerMonth=linkedPost?.billingMonth?.let{billMonthName(it)}.orEmpty()
                val statedMonth=file.statedClosingMonth(s.cardRules)?.let{billMonthName(it)}.orEmpty()
                YText(word("账本 $ledgerMonth ⇄ 明细 $statedMonth","帳簿 $ledgerMonth ⇄ 明細 $statedMonth"),13,Modifier.weight(1f,fill=false).testTag("statement-period-conflict-${row.row_id}"),color=if(group==7)t.warm else t.muted)
            }
            if(row.row_id in active.periodConflicts&&group!=7)YText(word("账单已确认或已还款，保留账本账期","請求確定・支払済みのため帳簿の締め月を維持"),12,color=t.muted)
            if(manual!=null&&!manual.active){
                val old=manual.original
                YText(word("关联时 ","関連付け時 ")+old.occurredDate+" · "+receiptCurrencyText(old.amount,old.currency),12)
                manual.current?.let{post->YText(word("现在 ","現在 ")+post.occurredDate+" · "+receiptCurrencyText(post.amount,post.currency),12)}
            }
            if(waitingBills.isNotEmpty())YText(waitingBills.singleOrNull()?.let{word("可能是固定支出：","固定費の可能性：")+it.name+" · "+md(it.scheduledDate)}
                ?:word("有 ${waitingBills.size} 笔相近的固定支出","固定費の候補 ${waitingBills.size} 件"),12,Modifier.testTag("statement-occurrence-${row.row_id}"))
            val posting=exact?.postingId ?: manual?.takeIf{it.active}?.saved?.postingId
            if(linked?.ordinarySinglePurchase==true && posting!=null && graph!=null &&
                !s.financialSourceOwned(graph,linked.id) && active.counted.singlePurchaseBill(row,activeAccount,linked.date).input!=null)
                YButton(word("按明细金额建立账单","明細の金額で請求を登録"),{stage(StatementAction.Bill(row.row_id,posting))},compact=true)
            if(linked!=null)YLink(linked.merchant.ifBlank{s.path(linked.categoryId).ifBlank{linked.date}}+" "+md(linked.date),{onRecord(linked)},Modifier.testTag("statement-open-record-${row.row_id}"))
        },candidates={
            val closer=if(manual?.active==true&&linkedPost!=null)file.closerCandidate(row,linkedPost,postings.values.filter{it.postingId !in owners},known)else null
            if(closer!=null)YStatusLine(word("名称更像：","名前が近い記録：")+postingFacts(file,closer,s),word("改连","関連先を変更"),{stage(StatementAction.Associate(row.row_id,closer.postingId))},
                Modifier.testTag("review-relink-${row.row_id}"),"review-relink-link-${row.row_id}")
            val candidate=selectedPost?.postingId?:manual?.saved?.postingId?:exact?.postingId?:available.firstOrNull()?.postingId
            val others=active.contenders[candidate].orEmpty().filterNot{it==(batchId to row.row_id)}
            @Composable fun candidateFacts(post:ReconcilePosting):String {
                val days=kotlin.math.abs(file.dayDifference(row,post))
                val delta=sourceAmount-post.amount
                return listOfNotNull(postingFacts(file,post,s),
                    when(delta.signum()) {
                        -1 -> word("明细少 ","明細が少ない ")+receiptCurrencyText(delta.negate().toPlainString(),post.currency)
                        1 -> word("明细多 ","明細が多い ")+receiptCurrencyText(delta.toPlainString(),post.currency)
                        else -> null
                    },
                    if(days!=0L)word("相差 $days 天","${days} 日差")else null).joinToString(" · ")
            }
            var limit by rememberSaveable(batchId,row.row_id){mutableIntStateOf(5)}
            if(manual?.active!=true) {
                if(needsSelection&&available.isNotEmpty())YText(word("账本候选 · ${available.size} 笔","帳簿の候補・${available.size} 件"),13,bold=true)
                for(post in available.take(limit)){
                    val detail=candidateFacts(post)
                    if(needsSelection)YRadioRow(detail,post==selectedPost,{selectedId=post.postingId},
                        Modifier.testTag("review-candidate-${row.row_id}-${post.postingId}"),
                        note=s.visibleById[post.eventId]?.note?.takeIf{available.size>1&&it!=post.merchant}.orEmpty())
                    else YText(detail,13,bold=true)
                    if(group==4&&methodConflict(row,post))ReviewMethodDifference(post,statedMethod,statedCount)
                }
                if(available.size>limit)YLink(word("另有 ${available.size-limit} 笔","ほかに ${available.size-limit} 件"),{limit+=20})
            }
            if(others.isNotEmpty())ReviewReferences(word("也可能对应这笔记录 · ${others.size} 行","同じ記録に近い明細・${others.size} 行")){
                others.forEach{RowReference(it,row.row_id)}
            }
            if(manual?.active!=true&&taken.isNotEmpty())ReviewReferences(word("已关联其他明细 · ${taken.size} 笔","ほかの明細に関連済み・${taken.size} 件")){
                var show by rememberSaveable(batchId,row.row_id){mutableIntStateOf(3)}
                for(post in taken.take(show)){
                    ReviewOccupied(candidateFacts(post),"review-candidate-${row.row_id}-${post.postingId}")
                    RowReference(requireNotNull(occupied(post)),row.row_id)
                }
                if(taken.size>show)YLink(word("另有 ${taken.size-show} 笔","ほかに ${taken.size-show} 件"),{show+=20})
            }
            if(manual?.active==true&&correction&&selectedPost!=null)ReviewMethodDifference(selectedPost,statedMethod,statedCount)
        },actions={
            val menu=mutableListOf<YMenuItem>()
            val ignore=YMenuItem(word("识别错误，忽略此行","読み取り誤り・この行を除外"),"statement-ignore-${row.row_id}",enabled=!busy){stage(StatementAction.Ignore(row.row_id,true))}
            val cloud=YMenuItem(word("另发云端办理","クラウドに依頼"),"statement-cloud-${row.row_id}"){cloudRequest(row)}
            val repayItem=YMenuItem(word("核对实际还款","実際の返済を確認"),"statement-repay-${row.row_id}"){repaymentRow=row.row_id}
            val decisionItem=YMenuItem(word("查看关联","関連を確認"),"statement-decision-${row.row_id}"){rowId=row.row_id}
            @Composable fun RepayLink()=YLink(repayItem.label,repayItem.onClick,Modifier.testTag(repayItem.tag))
            @Composable fun Menu(){if(menu.isNotEmpty())YMenuButton(word("其他处理","その他の処理"),menu,Modifier.testTag("review-menu-${row.row_id}"))}
            val moveItem=selectedPost?.let{post->s.statementMoveTarget(file,post,row)?.let{month->
                YMenuItem(word("移到 ${billMonthName(month)}","${billMonthName(month)}に移す"),"review-move-row-${row.row_id}"){stage(StatementAction.Move(post.postingId,month,row.row_id))}
            }}
            if(group==6){
                val reserved=balanceLink||linkedOpening!=null
                val resolved=balanceResolved||openingIndex in verified
                val label=if(reserved)word("重新确认","再確認")else word("已含在期初欠款里","期首残債に含まれている")
                val note=word("只做标记，不改账户本金 ","記録のみで、口座の元金は変わりません：")+Money(currency,activeAccount.openingMinor).display()
                if(!resolved && activeAccount.active && !reserved)menu+=ignore
                YActionRow({Menu()}) {
                    if(!resolved) {
                        if(openingIndex==null || balanceLink){
                            if(activeAccount.openingEvidence(file,row)!=null)YButton(label,{stage(StatementAction.Opening(row.row_id,true,reconfirm=balanceLink))},
                                Modifier.testTag("review-opening-"+row.row_id),primary=true,compact=true)
                        }else graph?.let{s.openingPurchaseTargets(it,file,components[openingIndex])}.orEmpty().forEach{bill->
                            YButton(label+" · "+md(bill.date),{stage(StatementAction.Component(openingIndex,bill.id,row.row_id))},
                                Modifier.testTag("review-opening-"+row.row_id),primary=true,compact=true)
                        }
                        YInfo(label,note)
                    }
                    if(reserved)YLink(word("取消标记","記録を取り消す"),{
                        stage(if(balanceLink)StatementAction.Opening(row.row_id,false)else StatementAction.Component(requireNotNull(linkedOpening),null,row.row_id))
                    },Modifier.testTag("review-opening-undo-"+row.row_id))
                    else if(activeAccount.active)YLink(word("没有含，补记","含まれていない・追加記録"),{supplement=row.row_id},Modifier.testTag("statement-supplement-${row.row_id}"))
                }
            }else if(group==7)linkedPost?.let{post->
                if(manual!=null)menu+=decisionItem
                YActionRow({Menu()}) {
                    s.statementMoveTarget(file,post,row)?.let{month->
                        YButton(word("按明细移到 ${billMonthName(month)}","明細に合わせ${billMonthName(month)}に移す"),{stage(StatementAction.Move(post.postingId,month,row.row_id))},Modifier.testTag("review-align-${row.row_id}"),primary=true,compact=true,enabled=!busy)
                    }
                }
            }else if(group==5){
                periodIndices.filter{components[it].row_id==row.row_id}.forEach{index->ComponentFields(index)}
                if(row !in settledRows){menu+=cloud;menu+=ignore;YActionRow({Menu()}) {}}
            }else if(exact!=null || manual?.active==true){
                if(manual?.active==true) {
                    selectedPost?.takeIf{!correction&&it.amount.compareTo(sourceAmount)!=0&&it.kind in setOf("expense","income","transfer","refund")}?.let{post->
                        menu+=YMenuItem(word("记录改成 $sourceMoney","記録を $sourceMoney に変更"),"review-amount-${row.row_id}"){stage(StatementAction.Amount(row.row_id,post.postingId))}
                    }
                    moveItem?.let{menu+=it}
                    if(repay)menu+=repayItem
                    YActionRow({Menu()}) {YLink(decisionItem.label,decisionItem.onClick,Modifier.testTag(decisionItem.tag))}
                }else {
                    menu+=ignore
                    YActionRow({Menu()}) {if(repay)RepayLink()}
                }
            }else {
                val targets=remember(row.row_id){FormTargets()}
                val methodDraft=if(correction&&selectedPost!=null)remember(s,selectedPost,method,periods,paymentMonth){
                    s.editingEntryDraft(s.visibleById.getValue(selectedPost.eventId)).copy(cardPaymentChoice=method,cardPaymentPeriods=periods,cardPaymentMonth=paymentMonth)
                }else null
                val methodGap=methodDraft?.let{s.cardPaymentGap(it)}
                if(methodDraft!=null) {
                    if(statedMethod==null||statedMethod=="OTHER")YSelect(word("付款方式","支払方法"),method,
                        listOf("SINGLE","INSTALLMENT","REVOLVING","BONUS","DEFERRED").map{it as String? to cardPaymentLabel(it)},{method=it},targets.at("method"))
                    if(method=="INSTALLMENT"&&statedCount==null)YField(word("分期次数","分割回数"),periods,{periods=it},targets.at("periods"),numeric=true)
                    if(method=="DEFERRED"){
                        DeferredMonthField(s,methodDraft,targets.at("month").testTag("review-payment-month")){paymentMonth=it}
                        YField(word("手续费","手数料"),fee,{fee=it},targets.at("fee"),numeric=true,placeholder=word("未知可留空","不明なら空欄"))
                    }
                }
                if(selectedPost!=null)ReviewComparison(rowFacts(file,row,separator="\n"),postingFacts(file,selectedPost,s,separator="\n"))
                val differs=selectedPost!=null&&!correction&&selectedPost.amount.compareTo(sourceAmount)!=0&&selectedPost.kind in setOf("expense","income","transfer","refund")
                var adjust by rememberSaveable(row.row_id,selectedPost?.postingId,selectedPost?.amount){mutableStateOf(false)}
                if(differs){
                    YRadioRow(word("保留差额","差額を保持"),!adjust,{adjust=false},Modifier.testTag("review-link-keep-${row.row_id}"))
                    YRadioRow(word("账本改为 $sourceMoney","帳簿を $sourceMoney に変更"),adjust,{adjust=true},Modifier.testTag("review-link-amount-${row.row_id}"))
                }
                val waiting=pending.postings.isNotEmpty()||pending.repayments.isNotEmpty()
                val actualItem=YMenuItem(word("用待入账的记录","未計上の記録を使う"),"statement-actual-${row.row_id}"){rowId=row.row_id}
                moveItem?.let{menu+=it}
                if(manual!=null)menu+=decisionItem
                if(available.size>1)menu+=YMenuItem(word("比较全部候选","候補を比較"),"statement-candidates-${row.row_id}"){rowId=row.row_id}
                if(group!=1){if(waiting&&manual==null)menu+=actualItem;if(repay)menu+=repayItem}
                else if(repay&&waiting&&manual==null)menu+=actualItem
                menu+=cloud
                if(manual==null)menu+=ignore
                val methodGaps=if(!correction||selectedPost==null)emptyList()else buildList {
                    if(method==null)add(FormGap("method",word("付款方式","支払方法")))
                    when(methodGap) {
                        CardPaymentGap.PERIODS->add(FormGap("periods",word("分期次数","分割回数")))
                        CardPaymentGap.MONTH->add(FormGap("month",word("付款月","支払月")))
                        CardPaymentGap.BONUS_RULE->add(FormGap("rules",word("卡片的奖金月付款设置","カードのボーナス払い設定")))
                        CardPaymentGap.SINGLE_RULE->add(FormGap("rules",word("卡片的账单日与扣款日","カードの締日と引落日")))
                        else->{}
                    }
                    if(method=="DEFERRED"&&fee.isNotBlank()&&fee.minorOrNull(currency)==null)add(FormGap("fee",word("有效的手续费","正しい手数料")))
                }
                if(methodGap==CardPaymentGap.BONUS_RULE||methodGap==CardPaymentGap.SINGLE_RULE)
                    YLink(word("填写卡片设置","カード設定を入力"),{vm.openAccountPage(activeAccount.id,"rules")},targets.at("rules").testTag("review-method-rules-${row.row_id}"),arrow=true)
                FormGapHint(methodGaps,targets)
                YActionRow({Menu()}) {
                    when {
                        group==1&&activeAccount.active->YButton(word("补记","追加記録"),{supplement=row.row_id},
                            Modifier.testTag("statement-supplement-${row.row_id}"),primary=true,compact=true,enabled=!busy)
                        correction->YButton(if(selectedPost==null)word("先选一笔","先に記録を選択")else word("更正付款方式","支払方法を訂正"),{
                            stage(StatementAction.Method(row.row_id,requireNotNull(selectedPost).postingId,requireNotNull(method),periods.toIntOrNull().takeIf{method=="INSTALLMENT"},paymentMonth.takeIf{method=="DEFERRED"}.orEmpty(),fee.takeIf{method=="DEFERRED"}.orEmpty()))
                        },Modifier.testTag("review-method-${row.row_id}"),primary=true,compact=true,
                            enabled=!busy&&selectedPost!=null&&methodGaps.isEmpty())
                        group==3||group==4->if(openingIndex==null || available.isNotEmpty()) {
                            YButton(if(selectedPost==null)word("先选一笔","先に記録を選択")else word("关联","関連付け"),{
                                val post=requireNotNull(selectedPost).postingId
                                val link=StatementAction.Associate(row.row_id,post)
                                if(differs&&adjust)preview(listOf(StatementAction.Amount(row.row_id,post),link))else stage(link)
                            },Modifier.testTag("review-link-${row.row_id}"),primary=true,compact=true,enabled=!busy&&selectedPost!=null)
                        }
                    }
                    if(group==1) {
                        if(repay)RepayLink()
                        else if(waiting&&manual==null)YLink(actualItem.label,actualItem.onClick,Modifier.testTag(actualItem.tag))
                    }
                    if(group==3&&activeAccount.active)YLink(if(available.size>1)word("都不是，补记","どれも違う・追加記録")else word("不是这笔，补记","この記録ではない・追加記録"),
                        {supplement=row.row_id},Modifier.testTag("statement-supplement-${row.row_id}"))
                }
            }
        })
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
    val periodFacts=period?.takeIf{it.accountId==file.account_id && it.from!=null && it.to!=null}
    // The period the page was opened from narrows the queue only when this original has something in it; another month's original is worked through as a whole.
    val checklist=remember(evidence,periodFacts,file){periodFacts?.let{
        evidence.evaluateStatementDeclaration(it.accountId,requireNotNull(it.from),requireNotNull(it.to))
    }?.takeIf{c->file.from<=c.to && file.to>=c.from || c.components.any{it.batchId==batchId}}}
    val manuallyChecked=confirmations.manuallyChecked()
    val conflicts=checklist?.conflicts.orEmpty().filterNot{it.posting.id in manuallyChecked}
    val remaining=checklist?.rows.orEmpty().filterNot{it.resolved}
    val groups=openRows.groupBy{rowGroup(it)}
    // Opening purchases are outside the period window but still belong to this batch.
    val waitingRows=if(checklist==null)openRows else (remaining.filter{it.key.batchId==batchId}.mapNotNull{r->openRows.find{it.row_id==r.key.rowId}}+groups[6].orEmpty()).distinct()
    val waitingParts=if(checklist==null)reviewRows.pendingParts else emptyList()
    val queue=waitingRows.map{"row:${it.row_id}"}+waitingParts.map{"part:$it"}
    val explicitRow=active.rows.find{focus=="row:${it.row_id}"}
    val explicitPart=focus?.removePrefix("part:")?.toIntOrNull()?.takeIf{it in periodIndices}
    val focused=if(explicitPart!=null)null else explicitRow ?: waitingRows.firstOrNull()
    val currentPart=explicitPart ?: waitingParts.firstOrNull()?.takeIf{focused==null}
    val currentKey=focused?.let{"row:${it.row_id}"} ?: currentPart?.let{"part:$it"}
    val nextPart=checklist?.components?.firstOrNull{!it.resolved}
    val otherRow=remaining.firstOrNull{it.key.batchId!=batchId}
    /** Handled items leave the queue and the page moves on to the next one. An item opened from outside the queue has no next: the page stays and shows the result. */
    fun confirm(current:StatementActionReview) {
        val done=current.actions.mapNotNull{a->when(a){
            is StatementAction.Associate,is StatementAction.Add->"row:${a.rowId}"
            is StatementAction.Opening->"row:${a.rowId}".takeIf{a.included}
            is StatementAction.Ignore->"row:${a.rowId}".takeIf{a.ignored}
            is StatementAction.Move->a.rowId?.let{"row:$it"}
            is StatementAction.Component->if(a.billId==null)null else if("part:${a.index}" in queue)"part:${a.index}" else a.rowId?.let{"row:$it"}
            else->null
        }}.toSet()
        val count=current.actions.size
        vm.execute{
            if(vm.repository.commitStatementActions(current)){
                chosenAdds=chosenAdds.filterNot{add->current.actions.any{it.rowId==add.rowId}}
                trial=null;actions=emptyList();vm.haptic(Haptic.Done)
                val at=queue.indexOf(currentKey)
                if(at>=0 && currentKey in done){
                    focus=(queue.drop(at+1)+queue.take(at)).firstOrNull{it !in done}
                    scrollTo("review-current")
                }
                val token=vm.repository.db.fileWorkflowDao().localUndoToken(s.book.id,undoScope).first()
                vm.notifyDone(s.book.id,"已保存 $count 项","$count 件を保存しました",undo=token?.let{saved->{
                    vm.execute(onSuccess={vm.haptic(Haptic.Restored)}){vm.repository.undoLocalReview(s.book.id,undoScope,saved)}
                }})
            }else {trial=null;stale=true;loadPreview(actions)}
        }
    }
    // A card original with a known closing month lists the period's purchases; what it lacks is "not in this original".
    val closing=remember(file,s){file.statedClosingMonth(s.cardRules).takeIf{activeAccount.type==AccountType.CREDIT.name}}
    val carried=remember(s,active,closing){closing?.let{month->s.visibleEvents.filter{e->
        val by=e.cardBillingMonth
        e.accountId==file.account_id && by!=null && by>month && e.movableCardPurchase() && e.id !in active.periodConflicts.values &&
            s.cardRules.ruleBillingMonth(e.accountId,e.date,e.cardPaymentMode?:"SINGLE")?.let{it.toString()<=month}==true
    }.sortedBy{it.date}}.orEmpty()}
    // A carried purchase waits only until some original lists it.
    val listedEvents=remember(evidence,closing){s.statementBillingLinks(evidence.reviews).mapNotNull{link->postings[link.postingId]?.takeIf{it.billingMonth==link.month}?.eventId}.toSet()}
    val labels=listOf(word("明细有、账本没有","明細のみ"),if(closing!=null)word("本期明细没有","今期の明細にない記録")else word("账本有、明细没有","帳簿のみ"),word("金额或日期接近","金額・日付が近い記録"),
        word("付款方式不同","支払方法が異なる"),word("往期分期、结转或息费","過去の分割・繰越・利息と手数料"),word("建账日之前","記録開始日より前"),word("账期不一致","締め月が異なる"))
    val hasBalances=file.opening_balance!=null || file.closing_balance!=null || active.rows.any{it.balance_after!=null} || file.statement_info?.total!=null
    val upload={
        val target=vm.statementPeriod.value?.takeIf{it.bookId==s.book.id && it.accountId==file.account_id}
        val request=active.evidenceTarget("")
        vm.openStatementConversion(request.copy(from=target?.from ?: request.from,to=target?.to ?: request.to))
    }
    val identical=remember(projections,postings,batchId){projections.identicalPairs(batchId,postings.values.toList())}
    val openingMarks=remember(active,activeAccount,billedOpening){active.openingMarks(activeAccount,billedOpening)}
    LazyPage(head,batchId,modifier,listState,top={
        val t=LocalYohaku.current
        val switchable=projections.size>1
        val picker=word("官方明细","公式明細")
        val title=if(!switchable)activeAccount.name else activeAccount.name+if(batchOpen)" ▴"else " ▾"
        val trigger=if(!switchable)Modifier else Modifier.testTag("statement-batch").clickable(role=Role.Button,onClickLabel=picker){batchOpen=!batchOpen}
        YPageHeader(title,titleModifier=trigger,action={YMenuButton(word("更多","その他"),listOf(
            YMenuItem(word("转账与还款的两端","振替・返済の両側"),"statement-sides"){showSides=true},
            YMenuItem(word("导出识别结果","認識結果を書き出す"),"statement-export-original",enabled=!busy){export.launch(null)},
            YMenuItem(word("删除这份明细","この明細を削除"),"statement-delete",danger=true){deleting=true}),Modifier.testTag("statement-more"))})
        if(batchOpen&&switchable){
            val oneAccount=projections.all{it.batch.accountId==activeAccount.id}
            ThemedSelectMenu(picker,batchId,projections.map{p->
                p.batch.id to listOfNotNull(if(oneAccount)null else s.accounts.find{it.id==p.batch.accountId}?.name,
                    periodTitle(LocalDate.parse(p.file.from),LocalDate.parse(p.file.to)),p.file.source,word("${p.rows.size} 行","${p.rows.size} 行")).joinToString(" · ")
            },{batchOpen=false;vm.openStatementBatch(it)})
        }
        val complete=focused==null && currentPart==null && reviewRows.pending==0 && file.issues.isEmpty()&&conflicts.isEmpty()
        Column(Modifier.fillMaxWidth().testTag("statement-summary"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            StatementProgress(settledRows.size,settledRows.size+openRows.size)
            if(complete)YText(if(settledRows.isEmpty() && verified.isEmpty())word("没有要核对的项目","照合する項目はありません")else word("这份明细已全部对上","この明細はすべて照合済み"),
                14,Modifier.testTag("statement-batch-complete"),bold=true,color=t.accent)
            if(!file.complete)YText(word("明细不完整，账本多出的记录无法判断","明細が一部のため、帳簿のみの記録は判定できません"),12,Modifier.testTag("statement-partial"),color=t.warm)
            if(file.issues.isNotEmpty())YDisclosure(word("明细有 ${file.issues.size} 处疑点","明細に要確認箇所 ${file.issues.size} 件"),issuesOpen,{issuesOpen=!issuesOpen},toggleTag="statement-issues"){file.issues.forEach{YText(it,12,color=t.warm)}}
            if(!activeAccount.active)YText(word("账户已停用，补记前请先启用","口座が停止中です。追加記録の前に有効にしてください"),12,color=t.warm)
        }
    }) { order.fill(this) {
        val issue=checklist?.issues?.firstOrNull()
        val conflict=conflicts.firstOrNull()
        val elsewhere=currentKey==null && (otherRow!=null || nextPart!=null || issue!=null || conflict!=null)
        if(currentKey!=null || elsewhere)item("review-current"){StatementItem{
            if(currentKey!=null){
                val title=if(currentPart!=null)word("金额构成","請求内訳")else if(focused in settledRows)word("已核对","照合済み")else labels[rowGroup(requireNotNull(focused))-1]
                ReviewQueueHeader(title,queue.indexOf(currentKey),queue.size,{step->
                    val at=queue.indexOf(currentKey)
                    selectFocus(queue[if(at<0)0 else (at+step+queue.size)%queue.size])
                })
                key(currentKey){
                    if(currentPart!=null)ThemeAuditPanel(null){ComponentFields(currentPart)}else StatementRowView(requireNotNull(focused))
                }
            }else when {
                otherRow!=null -> YButton(word("下一份明细 · ","次の明細・")+otherRow.source.summary,{
                    vm.openStatementBatch(otherRow.key.batchId,period,CommandStatementSource(otherRow.key.batchId,otherRow.key.rowId,null,true))
                },primary=true)
                nextPart!=null -> YButton(word("核对金额构成","請求内訳を照合"),{
                    vm.openStatementBatch(nextPart.batchId,period,CommandStatementSource(nextPart.batchId,null,nextPart.index,true))
                },primary=true)
                issue!=null -> YButton(word("查看疑点 · ","要確認箇所を見る・")+issue.text,{
                    if(issue.batchId==batchId)showSources=true else vm.openStatementBatch(issue.batchId,period)
                })
                conflict!=null -> {
                    val posting=conflict.posting
                    val event=s.visibleById.getValue(posting.eventId)
                    val name=event.merchant.ifBlank{entryKindName(EntryKind.valueOf(event.kind))}
                    val amount=Money(Currency.valueOf(posting.currency),kotlin.math.abs(posting.deltaMinor)).display()
                    YButton(word("账本多一笔 · ","帳簿のみ・")+"${md(conflict.date)} $name $amount",{
                        vm.openStatementPeriod(requireNotNull(periodFacts).copy(focusPosting=posting.id))
                    },Modifier.testTag("statement-check-posting-${posting.id}"))
                    YLink(word("查看记录","記録を見る"),{onRecord(event)})
                }
            }
        }}
        item("review-tools"){StatementItem{
            if(chosenAdds.isNotEmpty())YButton(word("预览所选补记 · ${chosenAdds.size}","選択した追加記録を確認・${chosenAdds.size}"),{preview(chosenAdds)},Modifier.testTag("review-preview-chosen"),primary=true,enabled=!busy)
            val overlaps=projections.filter{it.batch.id!=batchId&&it.file.account_id==file.account_id&&it.file.from<=file.to&&it.file.to>=file.from}
            if(identical.isNotEmpty()||openingMarks.size>1)YActionRow {
                if(identical.isNotEmpty())YButton(word("关联 ${identical.size} 笔完全一致的","完全に一致する ${identical.size} 件を関連付け"),{preview(identical)},Modifier.testTag("review-accept-identical"),compact=true,enabled=!busy)
                if(openingMarks.size>1)YButton(word("建账前 ${openingMarks.size} 笔都含在期初","記録開始前の ${openingMarks.size} 件を期首に含める"),{preview(openingMarks)},Modifier.testTag("review-opening-all"),compact=true,enabled=!busy)
            }
            UndoLocalReview(vm,s.book.id,undoScope)
            val summary=rangeText(file.from,file.to)
            YDisclosure(word("明细信息","明細の情報"),detailsOpen,{detailsOpen=!detailsOpen},summary=summary,toggleTag="statement-details-toggle") {
                if(overlaps.isNotEmpty())YText(word("与 ${overlaps.size} 份明细日期重叠","明細 ${overlaps.size} 件と期間が重複"),12,color=LocalYohaku.current.warm)
                val target=origins.lastOrNull()?.target
                RecordFacts(listOfNotNull(
                    word("来源","出典") to file.source,
                    target?.month?.let{word("请求月份","依頼月") to it},
                    target?.from?.takeIf{it!=file.from||target.to!=file.to}?.let{word("核对范围","照合範囲") to "$it — ${target.to}"},
                    target?.paymentDate?.let{word("扣款日","引落日") to it},
                    target?.note?.takeIf{it.isNotBlank()}?.let{word("待查问题","確認したい点") to it}))
                listOfNotNull(file.opening_balance?.let{word("期初余额","期首残高") to it},
                    file.closing_balance?.let{word("期末余额","期末残高") to it}).forEach{(label,endpoint)->
                    YText(label+" · "+md(endpoint.date)+" · "+receiptCurrencyText(endpoint.balance.amount,endpoint.balance.currency),12)
                    StatementLocationLinks(endpoint.locations,origins){originalPage=it}
                }
                val adjacentFrom=LocalDate.parse(file.from).minusDays(1).toString()
                val adjacentTo=LocalDate.parse(file.to).plusDays(1).toString()
                confirmations.filter{it.row.accountId==activeAccount.id && it.row.to>=adjacentFrom && it.row.from<=adjacentTo}.forEach {
                    YText(statementDeclarationLabel(it),12)
                }
                YActionRow {
                    YLink(word("查看来源文件","元ファイルを見る"),{showSources=true},Modifier.testTag("statement-sources"))
                    YLink(statementUploadLabel(activeAccount.type),upload,Modifier.testTag("statement-import-entry"))
                }
            }
            YLink(word("查看账期","照合期間を見る"),{
                vm.openStatementPeriod(vm.statementPeriod.value?.takeIf{it.bookId==s.book.id && it.accountId==file.account_id}
                    ?: StatementPeriodTarget(s.book.id,file.account_id))
            },Modifier.testTag("statement-batch-period"),arrow=true)
        }}
        if(hasBalances)item("balance-comparison"){StatementItem{StatementBalances(s,activeAccount,active,vm){rowId=it}}}
        val standalone=(reviewRows.pendingParts+verified.filter{matchedOpen && file.rows.none{row->row.row_id==components[it].row_id && file.periodComponent(row)}}).distinct()-listOfNotNull(currentPart).toSet()
        for(index in 1..7){
            if(index==6&&opening!=null&&(opening.listed.isNotEmpty()||active.batch.links().openingRows.isNotEmpty()))
                item("opening-check"){StatementItem{OpeningCheckPanel(opening){correctingOpening=true}}}
            val group=groups[index].orEmpty().filterNot{it==focused}
            val label=labels[index-1]
            val ledgerOnly=active.result.ledgerOnly
            val count=when(index){2->ledgerOnly.size+carried.size;5->group.size+standalone.size;else->group.size}
            if(count==0)continue
            item("group-$index"){StatementItem{
                val unit=when(index){
                    2->listOfNotNull(word("${ledgerOnly.size} 笔","${ledgerOnly.size} 件").takeIf{ledgerOnly.isNotEmpty()},
                        word("已移 ${carried.size} 笔","移動済み ${carried.size} 件").takeIf{carried.isNotEmpty()}).joinToString(" · ")
                    5->listOfNotNull(word("${group.size} 行","${group.size} 行").takeIf{group.isNotEmpty()},
                        word("${standalone.size} 项","${standalone.size} 項目").takeIf{standalone.isNotEmpty()}).joinToString(" · ")
                    else->word("$count 行","$count 行")
                }
                ReviewGroup(index,label,unit,if(index==2&&closing!=null)word("卡公司入账晚时会列在下期明细，可先移过去。不是这张卡的消费或金额有误，点开记录修改。",
                    "計上が遅れると翌期の明細に載ります。先に移しておけます。このカードの利用でない・金額違いなら記録を開いて修正してください。")else null)
            }}
            items(group,{"row-"+it.row_id}){row->StatementItem{
                ReviewCompactRow(row.locations?.firstNotNullOfOrNull{it.line},row.date,row.summary,
                    (if(row.direction=="out")"−" else "+")+receiptCurrencyText(row.settlement.amount,row.settlement.currency),
                    "review-compact-${row.row_id}",{selectFocus("row:${row.row_id}")})
            }}
            if(index==2)items(ledgerOnly,{"ledgerOnly-$it"}){id->StatementItem{
                val post=postings.getValue(id)
                val event=s.visibleById.getValue(post.eventId)
                val byDate=s.cardRules.carriedMonth(event)?.let{s.cardRules.ruleBillingMonth(event.accountId,event.date,requireNotNull(event.cardPaymentMode))}
                val held=graph?.let{s.billingMonthHold(it,event.id)}
                val target=if(held==null)s.statementMoveTarget(file,post)else null
                Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    ReviewCompactRow(null,file.postingDate(post),event.merchant.ifBlank{event.note}+
                        (byDate?.let{word(" · 从 ${billMonthName(it.toString())} 移来","・${billMonthName(it.toString())}から移動")}?:""),
                        (if(post.direction=="out")"−"else "+")+receiptCurrencyText(post.amount.toPlainString(),post.currency),"review-ledger-$id",{onRecord(event)})
                    if(held!=null)YText(bilingual(held),11,color=LocalYohaku.current.muted)
                    else target?.let{next->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                        YLink(word("移到 ${billMonthName(next)}","${billMonthName(next)}に移す"),{stage(StatementAction.Move(id,next))},Modifier.testTag("review-move-$id"))
                    }}
                }
            }}
            if(index==2&&carried.isNotEmpty()){
                item("carried-header"){StatementItem{YText(word("已移到之后的账期 · ${carried.size} 笔","後の期へ移動済み・${carried.size} 件"),13,color=LocalYohaku.current.muted)}}
                items(carried,{"carried-"+it.id}){event->StatementItem{
                    val month=billMonthName(requireNotNull(event.cardBillingMonth))
                    ReviewCompactRow(null,event.date,event.merchant.ifBlank{event.note}+(if(event.id in listedEvents)word(" · $month 明细已确认"," · ${month}の明細で確認済み")
                            else word(" · 待 $month 明细确认"," · ${month}の明細で確認")),
                        "−"+s.accountMoney(event).display(),"review-carried-${event.id}",{onRecord(event)})
                }}
            }
            if(index==5)items(standalone,{"component-$it"}){i->StatementItem{
                val c=components[i]
                if(i in verified)ThemeAuditPanel(null){ComponentFields(i)}
                else ReviewCompactRow(c.locations?.firstNotNullOfOrNull{it.line},c.original_date ?: c.original_period.orEmpty(),componentLabel(c.kind),
                    componentAmount(c,reviewRows.links[i.toString()]),"review-compact-component-$i",{selectFocus("part:$i")})
            }}
        }
        val otherMatched=settledRows.filterNot{it==focused}
        if(otherMatched.isNotEmpty()) {
            item("matched"){StatementItem{RecurringProcessedHeader(word("已对上","照合済み"),word("${otherMatched.size} 行","${otherMatched.size} 行"),matchedOpen,"statement-matched-toggle"){matchedOpen=!matchedOpen}}}
            if(matchedOpen)items(otherMatched,{"row-"+it.row_id}){StatementItem{StatementRowView(it)}}
        }
        val ignored=file.rows.filter{it.row_id in active.ignoredRows}
        if(ignored.isNotEmpty()) {
            item("ignored"){StatementItem{RecurringProcessedHeader(word("已忽略","除外済み"),word("${ignored.size} 行，不计入核对","${ignored.size} 行・照合に含めません"),ignoredOpen,"statement-ignored-toggle"){ignoredOpen=!ignoredOpen}}}
            if(ignoredOpen)items(ignored,{"ignored-"+it.row_id}){row->StatementItem{
                YListRow(row.summary,Modifier.testTag("statement-ignored-${row.row_id}"),value=receiptCurrencyText(row.settlement.amount,row.settlement.currency),note=md(row.date),dim=true,
                    trailing={YLink(word("恢复","戻す"),{stage(StatementAction.Ignore(row.row_id,false))},Modifier.testTag("statement-restore-${row.row_id}"))})
            }}
        }
        file.statement_info?.let{info->item("statement-info"){StatementItem{ThemeAuditPanel(word("账单信息","請求情報")) {
            StatementInfoFacts(info,showTitle=false)
            StatementLocationLinks(info.locations,origins){originalPage=it}
            if(verified.isNotEmpty()&&!matchedOpen)YLink(word("已核对的金额构成 · ${verified.size}","照合済みの内訳・${verified.size}"),{matchedOpen=true})
            if(file.singleBillEvidence()&&activeAccount.type in listOf("CREDIT","LOAN"))YButton(word("用它确认一期账单","この資料で請求を確認"),{billChooser=true},Modifier.testTag("statement-confirm-bill-info"),enabled=!busy)
            else if(info.scope=="whole_period"&&activeAccount.type in listOf("CREDIT","LOAN"))
                YButton(word("核对本期应付","この期間の支払額を照合"),{requestOpen=true},Modifier.fillMaxWidth().testTag("statement-open-request"),primary=currentKey==null,enabled=graph!=null)
            else YText(word("已保存，还不能对应到账单","保存済み・対応する請求は未確定"),12,Modifier.testTag("statement-head-evidence-only"),color=LocalYohaku.current.muted)
        }}}}
    }}
    sourceComponent?.let{index->components.getOrNull(index)?.let{component->
        if(originalPage==null)YSheet(word("金额构成","請求内訳"),{sourceComponent=null}){
            val source=file.rows.find{it.row_id==component.row_id}
            if(editComponent && index in periodIndices)ComponentFields(index)
            else {
                YText(listOfNotNull(componentLabel(component.kind),(component.original_period?:file.statement_info?.original_period)?.let{billMonthName(it)},source?.summary).joinToString(" · "),13,color=LocalYohaku.current.muted)
                component.amount?.let{YText(receiptCurrencyText(it.amount,it.currency),22,number=true)}
                StatementLocationLinks(component.locations.orEmpty().ifEmpty{source?.locations.orEmpty()},origins){originalPage=it}
                if(editComponent){
                    if(source!=null)YButton(word("核对这行明细","この明細を照合"),{sourceComponent=null;selectFocus("row:${source.row_id}")})
                    else StatementEvidenceLink(vm,active.evidenceTarget(""),onOpen={sourceComponent=null})
                }
            }
        }
    }}
    rowId?.let{id->file.rows.find{it.row_id==id}?.let{row->StatementDifferenceSheet(s,active,projections,row,vm,aliases,{rowId=null},
        onActual={eventId,postedDate,postingId->rowId=null;onActual(eventId,file.account_id,row,postedDate,postingId,batchId)},
        onRepayment={event->rowId=null;onRecord(event)},
        onAssociate={posting,note->rowId=null;stage(StatementAction.Associate(id,posting,note))},
        onUnlink={rowId=null;selectFocus("row:$id");stage(StatementAction.Unlink(id))},
        onAdd=if(activeAccount.active&&decisionsByRow[id]?.active!=true)({rowId=null;supplement=id})else null,
        onCloud={rowId=null;cloudRequest(row)})}}
    failure?.takeIf{actions.isNotEmpty()&&trial==null}?.let{reason->YSheet(word("预览没有成功","確認内容を作成できませんでした"),{failure=null;actions=emptyList()}){
        val failed=(reason as? StatementActionFailure)?.action
        val message=bilingual(reason.message?:"请重试 / もう一度お試しください")
        if(failed==null)YText(message,14,Modifier.testTag("review-failure"),color=LocalYohaku.current.warm)
        val separate=actions.map{it.rowId}.distinct().size>1
        YList{actions.forEach{a->
            val row=file.rows.find{it.row_id==a.rowId}
            val title=listOfNotNull(row?.let{rowRef(file,it)},row?.summary,statementActionLabel(a,file)).joinToString(" · ")
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    YText(title,13)
                    if(failed==a)YText(message,14,Modifier.testTag("review-failure"),color=LocalYohaku.current.warm)
                }
                if(separate||a is StatementAction.Add)YIconButton("close",word("剔除 $title","$title を除外"),{exclude(a)},
                    Modifier.testTag("review-exclude-${a.rowId}"),enabled=!busy)
            }
        }}
        YButton(word("重试","再試行"),{preview(actions)},Modifier.fillMaxWidth().testTag("review-retry"),primary=true,enabled=!busy)
    }}
    if(leavingTrial)UnsavedPreviewSheet({leavingTrial=false},{
        leavingTrial=false;trial=null
        // One record goes back to its form; several stay chosen on the page.
        val single=actions.singleOrNull() as? StatementAction.Add
        if(single!=null){supplementDraft=single;supplement=single.rowId;chosenAdds=emptyList()}
        actions=emptyList()
    })
    // Closing a preview of new records would drop them silently; other choices are one tap to repeat.
    else trial?.let{current->StatementChangeSheet(current,file,activeAccount,opening,stale,busy,
        replaced=chosenAdds.count{add->current.actions.any{it !is StatementAction.Add&&it.rowId==add.rowId}},
        onClose={if(current.actions.any{it is StatementAction.Add})leavingTrial=true else {trial=null;actions=emptyList()}},
        onExclude={exclude(it)},onConfirm={confirm(current)},
        onMore=if(current.actions.all{it is StatementAction.Add})({trial=null;actions=emptyList()})else null)}
    repaymentRow?.let{id->file.rows.find{it.row_id==id}?.let{row->
        val post=postings[exactByRow[id]?.postingId?:decisionsByRow[id]?.takeIf{it.active}?.saved?.postingId]
        var bankDate by rememberSaveable(batchId,id){mutableStateOf(row.posted_date?:row.date)}
        var dateChecked by rememberSaveable(batchId,id){mutableStateOf(false)}
        val previous=s.repayments.find{it.eventId==post?.eventId}
        val debts=s.accounts.filter{AccountType.valueOf(it.type).debt && (if(previous!=null)it.id==previous.debtAccountId else it.active)}
        fun open(debt:String){
            val draft=StatementSupplementSeed(s.book.id,activeAccount.id,row,EntryKind.REPAYMENT,
                post?.occurredDate?:row.occurred_date?:row.date,post?.postedDate?:bankDate,
                batchId=batchId,reviewedPostingId=post?.postingId,reviewedEventRevision=post?.let{s.visibleById[it.eventId]?.revision})
            financialSeedJson=vm.repository.json.encodeToString(StatementSupplementSeed.serializer(),draft)
            financialAccount=debt;financialKind=EntryKind.REPAYMENT.name;repaymentRow=null
        }
        val debit=md(bankDate)+" · "+receiptCurrencyText(row.settlement.amount,row.settlement.currency)
        val candidates=if(previous!=null)debts else matchingDebts(row,bankDate).ifEmpty{debts}
        if(post==null&&file.date_basis!="posted_date"&&row.posted_date==null&&!dateChecked){
            YSheet(word("这笔哪天扣的？","引落日はいつですか？"),{repaymentRow=null}){
                var owner by remember{mutableStateOf<YDateSelection?>(null)}
                YDateFields(listOf(YDateField("posted",word("扣款日 · 按消费日推算","引落日・利用日から推定"),bankDate)),owner,{owner=it},{_,date->bankDate=date})
                YButton(word("继续","続ける"),{dateChecked=true},primary=true)
            }
        }else if(candidates.size==1){LaunchedEffect(id){open(candidates.single().id)}}
        else YSheet(word("还的是哪个账户？","どの口座への返済ですか？"),{repaymentRow=null}){
            YText(debit,20,number=true)
            candidates.forEach{d->YListRow(d.name,note=d.currency,onClick={open(d.id)})}
            if(debts.isEmpty()){
                YText(word("还没有信用卡或借款账户","カード・借入口座がありません"),13)
                YButton(word("新建账户","口座を追加"),{repaymentRow=null;vm.navigate("accounts")},primary=true)
            }
        }
    }}
    if(activeAccount.active)supplement?.let{id->file.rows.find{it.row_id==id}?.let{row->StatementSupplementSheet(s,active.counted,row,vm,aliases,{supplement=null;supplementDraft=null},
        if(postings.values.any{it.accountId==activeAccount.id&&it.direction==row.direction&&it.currency==row.settlement.currency&&it.postingId !in owners})
            ({supplement=null;rowId=id})else null,{add->supplement=null;supplementDraft=null;stage(add)},{draft->supplement=null;onSupplement(draft.copy(batchId=batchId))},{draft:StatementSupplementSeed,debt:String->
        supplement=null;financialAccount=debt;financialKind=draft.kind.name
        financialSeedJson=vm.repository.json.encodeToString(StatementSupplementSeed.serializer(),draft.copy(batchId=batchId))
        vm.selectedStatementBatch.value=batchId
    },previous=supplementDraft?.takeIf{it.rowId==id}?:chosenAdds.find{it.rowId==id},reservedBills=reservedBills(id))}}
    if(origin!=null && origin.kind !in setOf(EntryKind.REPAYMENT,EntryKind.BORROWING) && matched==null){
        file.rows.find{it.row_id==origin.row.row_id}?.let{row->
            StatementDifferenceSheet(s,active,projections,row,vm,aliases,{vm.statementReturn.value=null},onActual={event,date,posting->
                vm.statementReturn.value=null;onActual(event,file.account_id,row,date,posting,batchId)
            },onRepayment={vm.statementReturn.value=null;onRecord(it)},
                onAssociate={posting,note->vm.statementReturn.value=null;stage(StatementAction.Associate(row.row_id,posting,note))},
                onUnlink={vm.statementReturn.value=null;selectFocus("row:${row.row_id}");stage(StatementAction.Unlink(row.row_id))})
        }
    }
    if(deleting)YSheet(word("删除这份明细","この明細を削除"),{if(!busy)deleting=false},danger=true) {
        YText(word("删除这份明细和核对关联，并撤回依赖它的账期确认。账本里的记录保留。","この明細と照合の関連を削除し、これに基づく期間の確認を取り消します。帳簿の記録は残ります。"),13)
        YButton(word("删除明细","明細を削除"),{vm.execute(onSuccess={deleting=false}){vm.repository.deleteStatement(s.book.id,batchId);vm.haptic(Haptic.Removed)}},Modifier.testTag("statement-delete-confirm"),primary=true,danger=true,enabled=!busy)
    }
    if(showSources&&originalPage==null)StatementOriginsSheet(file,origins,related.mapNotNull{id->batches.find{it.id==id}},{showSources=false},{originalPage=it},{showSources=false;vm.openStatementBatch(it)})
    originalPage?.let{StatementSourceSheet(it,vm){originalPage=null}}
    if(requestOpen&&graph!=null){
        val supplied=file.closingMonth(s.cardRules)
        var periodAccepted by remember(batchId){mutableStateOf(false)}
        val saved=graph.requests.find{it.sourceBatchId==batchId}?.originalPeriod
        val month=supplied?:saved?:chosenPeriod.takeIf{periodAccepted}
        if(month==null)YSheet(word("这是哪个月的账单？","何月の請求ですか？"),{requestOpen=false}){
            MonthChooser(chosenPeriod,{chosenPeriod=it},"statement-period-previous","statement-period-next","statement-period-month")
            YButton(word("继续","続ける"),{periodAccepted=true},Modifier.testTag("statement-period-confirm"),primary=true)
        }else FinancialRequestSheet(s,graph,vm,activeAccount,month,batchId,{requestOpen=false})
    }
    if(billChooser&&file.singleBillEvidence())StatementBillChooser(s,active,graph,{billChooser=false},{billId=it;billChooser=false},{billChooser=false;onFinancial(activeAccount.id)})
    if(file.singleBillEvidence())billId?.let { id->graph?.bills?.firstOrNull{it.id==id}?.let { bill->
        val info=file.statement_info
        fun value(money:FileMoney?)=money?.takeIf{it.currency==activeAccount.currency}?.amount.orEmpty()
        FinancialBillConfirmationEditor(s,activeAccount.id,bill,currency,vm,{billId=null},
            initial=KnownBillDraft(info?.payment_date?:bill.date,value(info?.total),value(info?.principal),value(info?.fees),bill.paymentAccountId))
    } }
    if(showSides)StatementSidesSheet(s,projections,{showSides=false},onRecord)
    val debt=s.accounts.find{it.id==financialAccount}
    fun closeFinancialEditor(){financialSeedJson=null;financialKind=null;financialAccount=null}
    if(financialKind==EntryKind.REPAYMENT.name&&debt!=null&&graph!=null)FinancialRepaymentEditor(s,debt,graph,vm,{closeFinancialEditor()},RepaymentAnchor.Source(requireNotNull(seed)))
    if(financialKind==EntryKind.BORROWING.name&&debt!=null)FinancialBorrowingEditor(s,debt,vm,{closeFinancialEditor()},eventId=seed?.reviewedPostingId?.let{postings[it]?.eventId},statementSeed=seed)
}

@Composable private fun StatementItem(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().padding(pageContentPadding()).padding(top=15.dp),verticalArrangement=Arrangement.spacedBy(15.dp),content=content)
}

/** How many statement rows are settled, drawn once for the page and the period card. */
@Composable internal fun StatementProgress(done:Int,total:Int) {
    if(total==0)return
    val spoken=word("共 $total 行，已对上 $done 行","全 $total 行中 $done 行を照合済み")
    Row(Modifier.fillMaxWidth().testTag("statement-progress").clearAndSetSemantics{contentDescription=spoken},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        YProgress(Modifier.weight(1f),done.toFloat()/total)
        YText("$done / $total",15,number=true)
    }
}

/** Which open item is on screen, and the way to skip it. [at] is negative while an already settled row is shown. */
@Composable private fun ReviewQueueHeader(title:String,at:Int,count:Int,onStep:(Int)->Unit) {
    val t=LocalYohaku.current
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        YText(title,t.type.section,Modifier.weight(1f).semantics{heading()})
        if(count>0){
            if(at>=0)YText("${at+1} / $count",14,Modifier.testTag("review-position"),number=true,color=t.muted)
            if(count>1||at<0){
                if(at>=0)YIconButton("previous",word("上一项","前の項目"),{onStep(-1)},Modifier.testTag("review-previous"))
                YIconButton("next",word("下一项","次の項目"),{onStep(1)},Modifier.testTag("review-next"))
            }
        }
    }
}

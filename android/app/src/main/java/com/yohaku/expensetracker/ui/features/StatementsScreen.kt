package com.yohaku.expensetracker.ui.features

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.cloud.statementTarget
import com.yohaku.expensetracker.data.cloud.statementOrigins
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.Haptic

@Composable internal fun StatementsScreen(s:BookSnapshot,vm:AppViewModel,onRecord:(EventEntity)->Unit,
    onSupplement:(StatementSupplementSeed)->Unit,onActual:(String,String,StatementRow,String,String)->Unit,onFinancial:(String)->Unit,modifier:Modifier,chrome:PageChrome) {
    val context=LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val batches by remember(s.book.id){vm.repository.db.fileWorkflowDao().statements(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val decisions by remember(s.book.id){vm.repository.db.fileWorkflowDao().decisions(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val selected by vm.selectedStatementBatch.collectAsStateWithLifecycle()
    val postings=remember(s){s.reconciliationPostings().associateBy{it.postingId}}
    val projections=remember(s,batches,decisions){s.reviewStatements(batches,decisions)}
    val active=projections.find{it.batch.id==selected}?:projections.lastOrNull()
    val batchId=active?.batch?.id
    val sourceTasks by remember(s.book.id,active?.batch?.accountId){vm.repository.db.cloudDao().savedStatementTasks(s.book.id,active?.batch?.accountId.orEmpty())}.collectAsStateWithLifecycle(emptyList())
    val origins=remember(sourceTasks,batchId){sourceTasks.flatMap{it.statementOrigins(batchId.orEmpty())}.sortedBy{it.receipt.importedAt}}
    val related=remember(sourceTasks,batchId,origins){
        (origins.flatMap{it.relatedBatches}+sourceTasks.filter{it.task.statementTarget()?.batchId==batchId}.flatMap{t->t.imports.map{it.localRef}})
            .distinct().filter{it!=batchId}
    }
    var originalPage by remember(batchId){mutableStateOf<OriginalPage?>(null)}
    var showSources by rememberSaveable(batchId){mutableStateOf(false)}
    var rowId by rememberSaveable(active?.batch?.id){mutableStateOf<String?>(null)}
    var supplement by rememberSaveable(active?.batch?.id){mutableStateOf<String?>(null)}
    var deleting by rememberSaveable(active?.batch?.id){mutableStateOf(false)}
    var showSides by rememberSaveable(s.book.id){mutableStateOf(false)}
    var matchedOpen by rememberSaveable(active?.batch?.id){mutableStateOf(false)}
    var billChooser by rememberSaveable(active?.batch?.id){mutableStateOf(false)}
    var billId by rememberSaveable(active?.batch?.id){mutableStateOf<String?>(null)}
    var financialSeedJson by rememberSaveable(active?.batch?.id){mutableStateOf<String?>(null)}
    val seed=financialSeedJson?.let{vm.repository.json.decodeFromString<StatementSupplementSeed>(it)}
    val route by vm.route.collectAsStateWithLifecycle()
    val returned by vm.statementReturn.collectAsStateWithLifecycle()
    var financialKind by rememberSaveable(active?.batch?.id){mutableStateOf<String?>(null)}
    var financialAccount by rememberSaveable(active?.batch?.id){mutableStateOf<String?>(null)}
    val finance by vm.financialState.collectAsStateWithLifecycle()
    val graph=finance?.takeIf{it.book.id==s.book.id}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        val batch=active?.batch
        if(uri!=null&&batch!=null)vm.execute {
            writeNewTreeDocument(context,uri,"yohaku-statement-${batch.id}.json","application/json"){it.write(batch.originalJson.toByteArray(Charsets.UTF_8))}
        }
    }
    val activeAccount=s.accounts.firstOrNull{it.id==active?.file?.account_id}
    val exactByRow=remember(active){active?.result?.exact.orEmpty().associateBy{it.rowId}}
    val decisionsByRow=remember(active){active?.decisions.orEmpty().associateBy{it.saved.rowId}}
    val differences=remember(active){active?.result?.differences.orEmpty().map{it.rowId}.toSet()}
    val (settledRows,openRows)=remember(active){active?.file?.rows.orEmpty().partition{it.row_id in exactByRow||decisionsByRow[it.row_id]?.active==true}}
    @Composable fun StatementRowView(row:StatementRow) {
        val exact=exactByRow[row.row_id]
        val manual=decisionsByRow[row.row_id]
        val line=LocalYohaku.current.line
        Column(Modifier.fillMaxWidth().testTag("statement-row-${row.row_id}").drawBehind{drawLine(line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=18.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            YText(row.date+" · "+(if(row.direction=="in")"+"else "−")+receiptCurrencyText(row.settlement.amount,row.settlement.currency),13,bold=true)
            YText(row.summary,12)
            val status=when {
                exact!=null->word("已匹配","一致")
                manual?.active==true->word("已确认差异","差異確認済み")
                manual!=null->word("记账已改动，需重新核对","記録が変わったため再照合")
                row.row_id in differences->word("待确认差异","差異の確認待ち")
                else->word("没有对应的记账","対応する記録なし")
            }
            YText(status,if(LocalYohaku.current.id=="journal")12 else 10,color=if(exact!=null)LocalYohaku.current.accent else LocalYohaku.current.warm,modifier=Modifier.fillMaxWidth().background(LocalYohaku.current.soft,RoundedCornerShape(4.dp)).padding(horizontal=7.dp,vertical=4.dp).testTag("statement-status-${row.row_id}"))
            val postingId=exact?.postingId?:manual?.saved?.postingId
            val posting=postings[postingId]
            val event=posting?.let{post->s.visibleById[post.eventId]}
            if(event!=null)YLink(word("对应记账：","対応記録：")+event.merchant.ifBlank{event.date},{onRecord(event)},Modifier.testTag("statement-open-record-${row.row_id}"))
            if(exact==null) {
                YActionRow {
                    YButton(word("查看候选与差异","候補と差異を見る"),{rowId=row.row_id},Modifier.testTag("statement-candidates-${row.row_id}"),enabled=!busy)
                    if(activeAccount?.active==true&&manual?.active!=true)YLink(word("选择类型补记","種類を選んで記録"),{supplement=row.row_id},Modifier.testTag("statement-supplement-${row.row_id}"))
                }
            }
            row.balance_after?.let{YText(word("行后余额","取引後残高")+" · "+receiptCurrencyText(it.amount,it.currency),11)}
            StatementLocationLinks(row.locations,origins){originalPage=it}
            row.source_ref?.let{YText(word("来源行：","元の行：")+it,10,color=LocalYohaku.current.muted)}
        }
    }
    LazyPage(chrome,s.book.id,modifier,top={
        YTitle(word("核对，心里更有数。","照合して、確かめる。"),"CHECK, DON’T DUPLICATE",word("流水独立保存，手动账目始终为准。","明細は別に保存。手動記録が基準です。"),pageFlow=true)
        Box(Modifier.heightIn(min=44.dp).testTag("statement-import-entry").clickable(enabled=!busy){vm.navigate("statement-import")},contentAlignment=androidx.compose.ui.Alignment.CenterStart) {
            YText(word("＋ 交给云端转换流水","＋ クラウドで明細を変換"),10,Modifier.border(1.dp,LocalYohaku.current.line,RoundedCornerShape(20.dp)).padding(horizontal=12.dp,vertical=8.dp),color=LocalYohaku.current.muted)
        }
        if(projections.isEmpty())YEmpty(word("还没有核对资料。把原始流水交给云端转换，结果确认后会出现在这里。","照合資料はまだありません。元明細をクラウドで変換し、確認した結果がここに並びます。"))
        if(projections.size>1)YSelect(word("核对批次","照合バッチ"),active?.batch?.id,projections.map{it.batch.id as String? to ((s.accounts.find{a->a.id==it.batch.accountId}?.name?:"")+" · "+it.file.from+" / "+it.file.rows.size)},{vm.selectedStatementBatch.value=it},Modifier.testTag("statement-batch"))
        active?.let { p->
            val file=p.file
            val account=s.accounts.first{it.id==file.account_id}
            val overlaps=projections.filter{it.batch.id!=p.batch.id&&it.file.account_id==file.account_id&&it.file.from<=file.to&&it.file.to>=file.from}
            ThemeAuditPanel(account.name,Modifier.testTag("statement-summary")) {
                RecordFacts(listOf(word("文件区间","明細期間") to "${file.from} — ${file.to}",
                    word("完全匹配 / 待确认 / 仅流水","完全一致・要確認・明細のみ") to "${p.result.exact.size} / ${p.result.differences.size+p.decisions.count{!it.active}} / ${p.result.statementOnly.size}",
                    word("匹配日期语义","照合する日付") to if(file.date_basis=="posted_date")word("实际入账日","実計上日")else word("发生日","利用日")))
                listOfNotNull(file.opening_balance?.let{word("期初账面余额","期首帳簿残高") to it},
                    file.closing_balance?.let{word("期末账面余额","期末帳簿残高") to it}).forEach{(label,endpoint)->
                    YText(label+" · "+endpoint.date+" · "+receiptCurrencyText(endpoint.balance.amount,endpoint.balance.currency),12)
                    StatementLocationLinks(endpoint.locations,origins){originalPage=it}
                }
                val target=origins.firstNotNullOfOrNull{it.target}
                target?.let{t->RecordFacts(listOfNotNull(t.month?.let{word("请求月份","依頼月") to it},
                    t.from?.let{word("待核期间","照合期間") to "$it — ${t.to}"},t.paymentDate?.let{word("扣款日","引落日") to it},
                    word("待查问题","確認したい点") to t.note))}
                StatementEvidenceLink(vm,p.evidenceTarget(word("补充本期截图","この期間の画像を追加")))
                if(origins.isNotEmpty()||related.isNotEmpty())YLink(word("查看来源与原件","出典と原本を見る"),{showSources=true},Modifier.testTag("statement-sources"))
                if(!account.active)YText(word("此账户已停用。补记前请先启用账户。","この口座は停止中です。追加記録するには口座を有効にしてください。"),12,color=LocalYohaku.current.warm)
                if(!file.complete)YText(word("这份流水不完整。","この明細は一部のみです。"),12,color=LocalYohaku.current.warm)
                file.issues.forEach{YText(it,11,color=LocalYohaku.current.warm)}
                if(overlaps.isNotEmpty())YText(word("与 ${overlaps.size} 份已导入流水的区间重叠。","取込済みの明細 ${overlaps.size} 件と期間が重なっています。"),12,color=LocalYohaku.current.warm)
            }
        }
    }) {
        active?.let{p->
            items(openRows,key={"row-"+it.row_id}){StatementItem{StatementRowView(it)}}
            if(settledRows.isNotEmpty()) {
                item{StatementItem{RecurringProcessedHeader(word("已匹配","一致済み"),word("${settledRows.size} 笔","${settledRows.size} 件"),matchedOpen,"statement-matched-toggle"){matchedOpen=!matchedOpen}}}
                if(matchedOpen)items(settledRows,key={"row-"+it.row_id}){StatementItem{StatementRowView(it)}}
            }
            if(p.result.ledgerOnly.isNotEmpty()) {
                item{StatementItem{ThemeSection(word("流水里没有的记账","明細にない記録"),"REVIEW")}}
                items(p.result.ledgerOnly,key={"ledgerOnly-"+it}){id->StatementItem{StatementPostingLink(s,postings[id],onRecord)}}
            }
            if(p.result.uncovered.isNotEmpty()) {
                item{StatementItem{ThemeSection(word("未覆盖 / 待核对","未確認・照合待ち"),"NOT COVERED")}}
                items(p.result.uncovered,key={"uncovered-"+it}){id->StatementItem{StatementPostingLink(s,postings[id],onRecord)}}
            }
            item{StatementItem{
                val file=p.file
                file.statement_info?.let{info->ThemeAuditPanel(word("账单补充资料","請求補足資料")) {
                    StatementInfoFacts(info)
                    StatementLocationLinks(info.locations,origins){originalPage=it}
                    info.components.orEmpty().forEach{c->
                        val row=file.rows.firstOrNull{it.row_id==c.row_id}
                        YText(listOfNotNull(componentLabel(c.kind),c.amount?.let{receiptCurrencyText(it.amount,it.currency)},c.original_period,
                            c.original_date,c.source_ref?:row?.summary,c.payment?.installment_number?.let{"$it / ${c.payment.installment_count?:"?"}"}).joinToString(" · "),12)
                        StatementLocationLinks(c.locations?.takeIf{it.isNotEmpty()}?:row?.locations,origins){originalPage=it}
                    }
                    if(file.singleBillEvidence()&&activeAccount?.type in listOf("CREDIT","LOAN"))YButton(word("选择正式账单并预览确认","正式な請求を選び確認"),{billChooser=true},Modifier.testTag("statement-confirm-bill-info"),enabled=!busy)
                    else YText(word("资料已存 · 待对正","資料を保存済み・照合待ち"),12,Modifier.testTag("statement-head-evidence-only"))
                }}
                YButton(word("导出识别结果 JSON","認識結果を JSON で保存"),{export.launch(null)},Modifier.testTag("statement-export-original"),enabled=!busy)
                YLink(word("删除此核对资料","この照合資料を削除"),{deleting=true},Modifier.testTag("statement-delete"))
            }}
        }
        item{StatementItem{
            ThemeAuditPanel(word("转账，两端各核对一次","振替は両側を照合")) {
                YLink(word("查看转账 / 还款两端关联","振替・返済の両側の関連を見る"),{showSides=true},Modifier.testTag("statement-sides"))
            }
        }}
    }
    active?.let{p->
        val file=p.file
        val account=requireNotNull(activeAccount)
        rowId?.let{id->file.rows.find{it.row_id==id}?.let { row-> StatementDifferenceSheet(s,p,projections,row,vm,{rowId=null},{eventId,postedDate,postingId->rowId=null;onActual(eventId,file.account_id,row,postedDate,postingId)},{event->rowId=null;onRecord(event)}) } }
        if(account.active)supplement?.let{id->file.rows.find{it.row_id==id}?.let{row->StatementSupplementSheet(s,file,row,vm,{supplement=null},{draft->supplement=null;onSupplement(draft.copy(batchId=p.batch.id))},{draft:StatementSupplementSeed,debt:String->
            supplement=null;financialAccount=debt;financialKind=draft.kind.name
            val origin=draft.copy(batchId=p.batch.id)
            financialSeedJson=vm.repository.json.encodeToString(StatementSupplementSeed.serializer(),origin)
            vm.selectedStatementBatch.value=p.batch.id
        })}}
        returned?.takeIf{route=="statements"&&it.bookId==s.book.id&&it.batchId==p.batch.id}?.let{origin->
            val row=file.rows.firstOrNull{it.row_id==origin.row.row_id}
            if(row!=null) {
                val match=exactByRow[row.row_id]
                if(match!=null)YSheet(word("返回原流水","元の明細に戻る"),{vm.statementReturn.value=null}) {
                    YText(row.summary+" · "+row.date,14)
                    StatementPostingLink(s,postings[match.postingId]){vm.statementReturn.value=null;onRecord(it)}
                }else StatementDifferenceSheet(s,p,projections,row,vm,{vm.statementReturn.value=null},{event,date,posting->
                    vm.statementReturn.value=null;onActual(event,file.account_id,row,date,posting)
                },{vm.statementReturn.value=null;onRecord(it)})
            }
        }
        if(deleting)YSheet(word("删除核对资料","照合資料を削除"),{deleting=false}) {
            YText(word("只移除本批原文件和核对关联，不删除或修改手动账目。","このバッチの元ファイルと照合関連だけを削除し、手動記録は削除・変更しません。"),13)
            YButton(word("确认删除资料","資料の削除を確認"),{vm.execute(onSuccess={deleting=false}){vm.repository.deleteStatement(s.book.id,p.batch.id);vm.haptic(Haptic.Removed)}},Modifier.testTag("statement-delete-confirm"),primary=true,enabled=!busy)
        }
        if(showSources&&originalPage==null)YSheet(word("来源与原件","出典と原本"),{showSources=false}){
            origins.forEach{origin->
                val r=origin.receipt
                ThemeAuditPanel(word("结果版本","結果バージョン")+" ${r.resultVersion}"){
                    RecordFacts(listOf(word("任务","依頼") to r.taskId,word("结果","結果") to r.resultId))
                    origin.target?.previousResult?.let{previous->
                        RecordFacts(listOf(word("补图所依据的结果","追加資料の元の結果") to "v${previous.version} · ${previous.resultId}"))
                    }
                    origin.sources.forEach{src->YLink(src.file.name,{originalPage=OriginalPage(src,null)},Modifier.testTag("statement-source-${src.file.id}"))}
                }
            }
            related.mapNotNull{id->batches.find{it.id==id}}.forEach{other->
                val f=FileProtocols.statement(other.originalJson)
                YLink(word("查看关联批次","関連資料を見る")+" · "+f.source+" · "+f.from,{showSources=false;vm.selectedStatementBatch.value=other.id})
            }
        }
        originalPage?.let{StatementSourceSheet(it,vm){originalPage=null}}
        if(billChooser&&file.singleBillEvidence())StatementBillChooser(s,p,graph,{billChooser=false},{billId=it;billChooser=false},{billChooser=false;onFinancial(account.id)})
        if(file.singleBillEvidence())billId?.let { id->graph?.bills?.firstOrNull{it.id==id}?.let { bill->
            val info=file.statement_info
            fun value(money:FileMoney?)=money?.takeIf{it.currency==account.currency}?.amount.orEmpty()
            FinancialBillConfirmationEditor(s,account.id,bill,Currency.valueOf(account.currency),vm,{billId=null},
                initial=KnownBillDraft(info?.payment_date?:bill.date,value(info?.total),value(info?.principal),value(info?.fees),bill.paymentAccountId))
        } }
    }
    if(showSides)YSheet(word("同一交易，两端各核对","同じ取引の両側を照合"),{showSides=false}) {
        val events=s.visibleEvents.filter{it.kind in listOf(EntryKind.TRANSFER.name,EntryKind.REPAYMENT.name)}
        if(events.isEmpty())YEmpty(word("尚无转账或还款记录。","振替・返済記録はありません。"))
        events.forEach{event->ThemeAuditPanel(event.merchant.ifBlank{event.date}){StatementSideFacts(s,event,projections);YLink(word("查看原记账","元の記録を見る"),{showSides=false;onRecord(event)})}}
    }
    val debt=s.accounts.find{it.id==financialAccount}
    fun returnToRow(){vm.statementReturn.value=seed;financialSeedJson=null;financialKind=null;financialAccount=null}
    if(financialKind==EntryKind.REPAYMENT.name&&debt!=null&&graph!=null)FinancialRepaymentEditor(s,debt,graph,vm,::returnToRow,statementSeed=seed)
    if(financialKind==EntryKind.BORROWING.name&&debt!=null)FinancialBorrowingEditor(s,debt,vm,::returnToRow,statementSeed=seed)
}

@Composable private fun StatementItem(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().padding(pageContentPadding()).padding(top=15.dp),verticalArrangement=Arrangement.spacedBy(15.dp),content=content)
}

@Composable private fun StatementPostingLink(s:BookSnapshot,posting:com.yohaku.expensetracker.domain.reconcile.ReconcilePosting?,onRecord:(EventEntity)->Unit) {
    if(posting==null)return
    val event=s.visibleById[posting.eventId]?:return
    YLink(posting.postedDate+" · "+event.merchant+" · "+receiptCurrencyText(posting.amount.toPlainString(),posting.currency),{onRecord(event)})
}
@Composable internal fun StatementSideFacts(s:BookSnapshot,event:EventEntity,projections:List<StatementReviewProjection>) {
    val postings=s.storedPostings.filter{it.eventId==event.id}
    val exact=projections.flatMap{it.result.exact}.map{it.postingId}.toSet()
    val manual=projections.flatMap{it.decisions}.filter{it.active}.map{it.saved.postingId}.toSet()
    RecordFacts(postings.map { posting->
        val account=s.accounts.first{it.id==posting.accountId}
        account.name to when {posting.id in exact->word("已匹配","一致");posting.id in manual->word("已确认差异","差異確認済み");else->word("未核对","未照合")}
    })
    s.repayments.find{it.eventId==event.id&&postings.none{p->p.accountId==it.debtAccountId}}?.let { r->
        YText((s.accounts.find{it.id==r.debtAccountId}?.name.orEmpty())+" · "+word("未核对","未照合"),11,color=LocalYohaku.current.muted)
    }
}

@Composable internal fun RecordStatementSides(s:BookSnapshot,event:EventEntity,vm:AppViewModel) {
    if(event.kind !in listOf(EntryKind.TRANSFER.name,EntryKind.REPAYMENT.name))return
    val batches by remember(s.book.id){vm.repository.db.fileWorkflowDao().statements(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val decisions by remember(s.book.id){vm.repository.db.fileWorkflowDao().decisions(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val projections=remember(s,batches,decisions){s.reviewStatements(batches,decisions)}
    ThemeAuditPanel(word("两端核对状态","両側の照合状態"),Modifier.testTag("record-statement-sides")) {StatementSideFacts(s,event,projections)}
}

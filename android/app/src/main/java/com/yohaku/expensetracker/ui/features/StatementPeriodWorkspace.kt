package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class StatementPeriodBook(val evidence:StatementEvidence,val periods:List<StatementDuePeriod>,
    val skips:List<StatementReviewSkipEntity>,val cloudTasks:List<Pair<CloudTaskView,StatementTaskLocation>> = emptyList()) {
    val reminders=evidence.homeStatementPeriods(periods)
}

@Composable internal fun statementPeriodBook(vm:AppViewModel,today:LocalDate,target:StatementPeriodTarget?=null):StatementPeriodBook? {
    val evidence=statementEvidence() ?: return null
    val snapshot=evidence.snapshot
    val bookId=snapshot.book.id
    val tasks by remember(vm.cloud,bookId){vm.cloud?.tasks(bookId) ?: kotlinx.coroutines.flow.flowOf(emptyList())}.collectAsStateWithLifecycle(null)
    val views=tasks ?: return null
    val locations=remember(views,snapshot.accounts,snapshot.cardRules){
        views.statementLocations(snapshot)
    }
    return key(bookId) {
        remember(evidence,today,target,locations) {
            vm.repository.db.fileWorkflowDao().reviewSkips(bookId).map { skips->
                val periods=evidence.statementPeriods(today,skips,target?.accountId,target?.to,locations)
                StatementPeriodBook(evidence,periods,skips,locations)
            }.flowOn(Dispatchers.Default)
        }.collectAsStateWithLifecycle(null).value
    }
}

internal fun StatementDuePeriod.target()=StatementPeriodTarget(evaluation.bookId,accountId,start.toString(),end.toString())
/** Period without the current year, for a picker sharing its line with the account picker. */
internal fun shortRange(from:LocalDate,to:LocalDate,year:Int)=if(from.year==year && to.year==year)
    rangeText("%02d-%02d".format(from.monthValue,from.dayOfMonth),"%02d-%02d".format(to.monthValue,to.dayOfMonth))
    else rangeText(from.toString(),to.toString())

internal class StatementPicker(val label:String,val selected:String,val options:List<Pair<String,String>>,val shown:String,
    val tag:String,val onSelect:(String)->Unit)

/** Account and period pickers share one line; the open menu spans the full width below them. */
@Composable private fun StatementPickers(pickers:List<StatementPicker>,pendingOnly:Boolean,onFilter:(Boolean)->Unit) {
    if(pickers.isEmpty())return
    val t=LocalYohaku.current
    var open by rememberSaveable{mutableStateOf<String?>(null)}
    val menu=pickers.find{it.label==open}
    val requester=remember{BringIntoViewRequester()}
    LaunchedEffect(open){if(open!=null){withFrameNanos{};requester.bringIntoView()}}
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            pickers.forEach{p->Column(Modifier.weight(1f).testTag(p.tag)) {
                YSelectTrigger(p.label,open==p.label,{open=if(open==p.label)null else p.label}) {
                    YText(p.shown,if(t.id=="journal")14 else 12,Modifier.weight(1f),lineHeightMultiplier=if(t.id=="journal")20f/14 else 17f/12,cssLineBox=true)
                }
            }}
        }
        menu?.let{p->
            if(p.tag=="statement-account")YToggle(word("只看待核","未完了の期間がある口座のみ"),pendingOnly,onFilter,Modifier.testTag("statement-pending-filter"))
            if(p.options.isEmpty())YEmpty(word("没有待核账户","未完了の期間がある口座はありません"))else ThemedSelectMenu(p.label,p.selected,p.options,{p.onSelect(it);open=null},Modifier.bringIntoViewRequester(requester))}
    }
}

@Composable internal fun StatementDuePeriod.label(year:Int):String {
    val n=todos.count
    val local=when {
        !started->word("未开始","未開始")
        !ended->word("进行中","進行中")+if(n==0)"" else word(" · 待核 $n 项","・要確認 $n 件")
        !closed->shortRange(availableFrom,availableFrom,year)+word(" 起可核"," から照合可")
        status==StatementPeriodStatus.SKIPPED->word("已跳过","スキップ済み")
        status==StatementPeriodStatus.PENDING->word("待核 $n 项","要確認 $n 件")
        unchecked->word("未核对","未照合")
        status==StatementPeriodStatus.MISSING->word("资料不全","資料不足")
        else->word("已完成","照合済み")
    }
    return local+cloudTask?.let{" · "+it.statementStatus()}.orEmpty()
}

@Composable internal fun StatementPeriodWorkspace(book:StatementPeriodBook,vm:AppViewModel,target:StatementPeriodTarget?,
    onSelect:(StatementPeriodTarget)->Unit,onRecord:(EventEntity)->Unit,onEdit:(EventEntity)->Unit,
    onAdd:(com.yohaku.expensetracker.domain.model.EntryKind,String,String)->Unit,onClose:()->Unit,
    modifier:Modifier,head:@Composable ()->Unit,cloudTasks:List<Pair<CloudTaskView,StatementTaskLocation>>) {
    val evidence=book.evidence
    val s=evidence.snapshot
    val accounts=s.accounts.filter{a->a.active && a.type in setOf("BANK","CREDIT") || evidence.reviews.any{it.batch.accountId==a.id} || cloudTasks.any{it.second.account.accountId==a.id}}
    val counts=book.periods.filter{it.unfinished}.groupingBy{it.accountId}.eachCount()
    val account=accounts.find{it.id==target?.accountId} ?: accounts.find{it.id==book.reminders.firstOrNull()?.accountId} ?: accounts.firstOrNull{it.id in counts} ?: accounts.firstOrNull()
    val periods=book.periods.filter{it.accountId==account?.id}
    var pendingOnly by rememberSaveable(s.book.id){mutableStateOf(false)}
    val period=periods.find{it.start.toString()==target?.from && it.end.toString()==target?.to} ?: periods.firstOrNull{it.unfinished} ?: periods.firstOrNull{it.closed}
    val chosen=period?.target() ?: account?.let{StatementPeriodTarget(s.book.id,it.id)}
    LaunchedEffect(chosen){if(chosen!=null && target?.from==null && target!=chosen)onSelect(chosen)}
    val files=evidence.reviews.filter{it.batch.accountId==account?.id}.sortedByDescending{it.batch.createdAt}
    var requestBatch by rememberSaveable(chosen){mutableStateOf<String?>(null)}
    if(requestBatch!=null && account!=null){
        val graph by vm.financialState.collectAsStateWithLifecycle()
        val source=evidence.reviews.find{it.batch.id==requestBatch}
        var month by rememberSaveable(requestBatch){mutableStateOf(source?.file?.closingMonth(s.cardRules)?:period?.cardRequest?.takeIf{it.sourceBatchId==requestBatch}?.originalPeriod)}
        if(month==null)YSheet(word("选择账期","照合期間を選択"),{requestBatch=null}){
            periods.forEach{p->YRadioRow(periodTitle(p.start,p.end,LocalDate.now(vm.repository.clock).year),false,{
                month=statementCycles(account,s.cardRules).first{it.start==p.start}.closingMonth.toString()
            },Modifier.testTag("statement-request-period-${p.end}"))}
        }else graph?.let{FinancialRequestSheet(s,it,vm,account,requireNotNull(month),requestBatch,{requestBatch=null})}
    }
    var browse by rememberSaveable(account?.id){mutableStateOf(false)}
    var more by rememberSaveable{mutableStateOf(false)}
    var sides by rememberSaveable{mutableStateOf(false)}
    var history by rememberSaveable{mutableStateOf(false)}
    var declarationAccount by rememberSaveable{mutableStateOf<String?>(null)}
    var from by rememberSaveable{mutableStateOf("")}
    var to by rememberSaveable{mutableStateOf("")}
    var checked by rememberSaveable(chosen,from,to){mutableStateOf(arrayListOf<String>())}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val cloud=vm.cloud
    val connection=cloud?.connection?.collectAsStateWithLifecycle()?.value
    val connected=connection?.bound==true && !connection.needsReconnect
    var claim by remember(s.book.id){mutableStateOf<CloudReview?>(null)}
    var connecting by rememberSaveable{mutableStateOf(false)}
    val tasksHere=cloudTasks.filter{it.second.account.accountId==account?.id}
    val accountTasks=tasksHere.filter{it.second.account.from==null}
    val periodTasks=tasksHere.filter{it.second.account.from!=null && it.second.account==chosen}
    @Composable fun taskLine(view:CloudTaskView,location:StatementTaskLocation){
        StatementTaskLine(view,location.coverage,evidence.importedSource(view),connected && connection?.origin==view.task.origin,busy,
            onClaim={var result:CloudReview?=null
                vm.execute(onSuccess={claim=result}){
                    val service=requireNotNull(cloud)
                    result=service.prepareReview(vm,s.book.id,service.claim(view.task.localId))
                }},onConnect={connecting=true},onView={vm.openCloudTask(view.task.localId)})
    }
    if(connecting && cloud!=null)CloudConnectSheet(vm,cloud,{connecting=false},{connecting=false})
    claim?.let{c->CloudClaimReview(s,vm,requireNotNull(cloud),c,{claim=null},{msg->
        claim=null;vm.desktopNotice(s.book.id,msg.substringBefore(" / "),msg.substringAfter(" / "),NoticeTone.SUCCESS)
    })}
    var focusPosting by rememberSaveable{mutableStateOf<String?>(null)}
    fun review(id:String,start:String,end:String) { vm.statementGuide.value=null;focusPosting=null;declarationAccount=id;from=start;to=end }
    LaunchedEffect(target,period?.end){
        val id=target?.focusPosting?:return@LaunchedEffect
        val member=period?.evaluation?.postings?.find{it.posting.id==id}?:return@LaunchedEffect
        val gap=period.gaps.find{member.date in it.from.toString()..it.to.toString()}
        review(period.accountId,(gap?.from?:period.start).toString(),(gap?.to?:period.end).toString())
        focusPosting=id
        onSelect(period.target())
    }
    fun openBatch(id:String,row:String?,component:Int?,origin:StatementPeriodTarget?=chosen) {
        chosen?.let(onSelect)
        vm.openStatementBatch(id,origin,if(row!=null || component!=null)CommandStatementSource(id,row,component,focusReview=true) else null)
    }
    fun record(event:EventEntity) {
        chosen?.let(onSelect)
        onRecord(event)
    }
    val next=periods.firstOrNull{it.unfinished && period!=null && it.end<period.end}
        ?: periods.firstOrNull{it.unfinished && it!=period}
        ?: book.periods.firstOrNull{it.accountId!=account?.id && it.unfinished}
    val nextAccount=next?.takeIf{it.accountId!=account?.id}?.let{p->accounts.first{it.id==p.accountId}.name}
    val year=LocalDate.now(vm.repository.clock).year
    // Skipping only hides a period from the reminders, so it is applied at once and can be taken back from the notice or the card.
    fun skip(p:StatementDuePeriod,on:Boolean):Unit=vm.execute(onSuccess={
        vm.haptic(if(on)Haptic.Done else Haptic.Restored)
        val name=s.accounts.first{it.id==p.accountId}.name
        if(on)vm.notifyDone(s.book.id,"$name · 已跳过本期","$name · この期間をスキップしました",undo={skip(p,false)})
    }){
        val dao=vm.repository.db.fileWorkflowDao()
        if(on)dao.putReviewSkips(listOf(StatementReviewSkipEntity(s.book.id,p.accountId,p.end.toString(),vm.repository.clock.millis())))
        else dao.deleteReviewSkip(s.book.id,p.accountId,p.end.toString())
    }
    @Composable fun FileRows(){YList{files.forEach{p->
        val total=p.rows.size
        val pending=remember(p){StatementReviewRows(p,evidence.graph).pending}
        YListRow(shortRange(LocalDate.parse(p.file.from),LocalDate.parse(p.file.to),year),Modifier.testTag("statement-file-${p.batch.id}"),note=p.file.source,
            value=if(pending==0)"$total / $total" else "",status=if(pending==0)"" else word("待核 $pending","要確認 $pending"),onClick={browse=false;openBatch(p.batch.id,null,null)})
    }}}
    LazyPage(head,s.book.id,modifier,top={
        val reminders=account?.takeIf{it.type in setOf("BANK","CREDIT")}
        YPageHeader(pageName("statements"),action={YIconButton("more",word("更多","その他"),{more=true},Modifier.testTag("statement-more"))})
        if(account!=null) {
            Column {
                StatementPickers(listOfNotNull(
                    StatementPicker(word("核对账户","照合口座"),account.id,accounts.filter{!pendingOnly || it.id in counts}.map{a->
                        val n=counts[a.id] ?: 0
                        a.id to (a.name+" · "+word("待核 ${n} 期","未完了 ${n} 期"))
                    },account.name,"statement-account"){id->
                        onSelect((book.periods.firstOrNull{it.accountId==id && it.unfinished} ?: book.periods.firstOrNull{it.accountId==id && it.closed})?.target() ?: StatementPeriodTarget(s.book.id,id))
                    },
                    if(periods.isNotEmpty() && (period==null || periods.size>1))StatementPicker(word("选择账期","照合期間"),period?.end?.toString().orEmpty(),periods.map{
                        it.end.toString() to (shortRange(it.start,it.end,year)+" · "+it.label(year))
                    },period?.let{shortRange(it.start,it.end,year)} ?: word("选择账期","照合期間を選択"),"statement-period"){end->onSelect(periods.first{it.end.toString()==end}.target())}
                    else null),pendingOnly){pendingOnly=it}
                if(accountTasks.isNotEmpty())ThemeAuditPanel(word("云端","クラウド"),Modifier.testTag("statement-account-tasks")){
                    Column(verticalArrangement=Arrangement.spacedBy(10.dp)){accountTasks.forEach{(view,location)->taskLine(view,location)}}
                }
                if(period!=null) {
                    StatementPeriodCard(s,account,period,next!=null,nextAccount,year,previous=next!=null && next.accountId==period.accountId && next.end<period.end,onRequest={requestBatch=it},
                        tasks=periodTasks,taskLine={view,location->taskLine(view,location)},
                        onReview={start,end->onSelect(period.target());review(account.id,start,end)},
                        onBatch={id,row,part->openBatch(id,row,part)},onPosting={record(s.visibleById.getValue(it.posting.eventId))},
                        onImport={seed->chosen?.let(onSelect);vm.openStatementConversion(seed)},
                        onSkip={onSelect(period.target());skip(period,true)},
                        onRestore={onSelect(period.target());skip(period,false)},
                        onDone={if(next!=null)onSelect(next.target())else onClose()})
                }else if(account.type=="LOAN"&&files.isNotEmpty())FileRows()
                else YEmpty(if(account.type=="LOAN")word("还没有贷款明细","借入明細はまだありません")else word("还没有可核对的账期","照合できる期間はまだありません"))
            }
        }else YEmpty(word("还没有可核对的账户","照合できる口座はまだありません"))
        if(period==null && account!=null && account.type in statementUploadTypes)YButton(statementUploadLabel(account.type),{
            vm.openStatementConversion(StatementImportSeed(s.book.id,account.id,""))
        },Modifier.testTag("statement-import-entry"),primary=true)
        YActionRow {
            YLink(word("核对历史","照合履歴"),{history=true},Modifier.testTag("statement-due-history"))
            if(files.isNotEmpty() && !(period==null&&account?.type=="LOAN"))YLink(word("全部明细","すべての明細")+" (${files.size})",{browse=true},Modifier.testTag("statement-workspace-batch"))
        }
        if(more)YSheet(word("更多","その他"),{more=false}){
            reminders?.let{a->YToggle(word("在首页提醒核对","ホームで照合を知らせる"),a.statementReminderEnabled,{on->vm.execute{vm.repository.dao.setStatementReminder(s.book.id,a.id,on)}},Modifier.testTag("statement-reminder-toggle"))}
            YLink(word("转账与还款的两端","振替・返済の両側"),{more=false;sides=true},Modifier.testTag("statement-sides"))
        }
    }){}
    if(browse && account!=null)YSheet(account.name+word(" · 全部明细"," · すべての明細"),{browse=false}){FileRows()}
    if(sides)StatementSidesSheet(s,evidence.reviews,{sides=false},onRecord)
    val reviewed=declarationAccount
    if(reviewed!=null) {
        StatementDeclarationConfirmSheet(evidence,vm,reviewed,from,to,{declarationAccount=null},
            onBatch={id,row,part->
                val origin=if(!history)chosen else book.periods.firstOrNull{
                    it.accountId==reviewed && it.evaluation.from<=to && it.evaluation.to>=from
                }?.target() ?: StatementPeriodTarget(s.book.id,reviewed)
                declarationAccount=null
                openBatch(id,row,part,origin)
            },
            onPosting={declarationAccount=null;record(s.visibleById.getValue(it.posting.eventId))},
            onEdit={declarationAccount=null;onEdit(s.visibleById.getValue(it.posting.eventId))},
            onAdd={kind->declarationAccount=null;onAdd(kind,reviewed,to)},
            focusPosting=focusPosting,checked=checked,onCheck={member,on->
                checked=ArrayList(checked.filterNot{it.drop(1)==member}+((if(on)"+"else "-")+member))
            },
            onSaved={checked=arrayListOf();declarationAccount=null},
            whole=period?.let{it.accountId==reviewed && it.evaluation.from==from && it.evaluation.to==to}==true)
    }else if(history)StatementPeriodHistory(book,vm,{history=false},{id,start,end->review(id,start,end)})
}

/** Everything confirmed or skipped, by account. A line opens to say when and how, and to take it back. */
@Composable private fun StatementPeriodHistory(book:StatementPeriodBook,vm:AppViewModel,onClose:()->Unit,onReview:(String,String,String)->Unit) {
    val evidence=book.evidence
    val t=LocalYohaku.current
    val accounts=evidence.snapshot.accounts.associateBy{it.id}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val year=LocalDate.now(vm.repository.clock).year
    var withdrawal by remember{mutableStateOf<StatementNoActivityEntity?>(null)}
    var opened by rememberSaveable{mutableStateOf<String?>(null)}
    fun title(row:StatementNoActivityEntity)=periodTitle(LocalDate.parse(row.from),LocalDate.parse(row.to),year)
    withdrawal?.let{seen->
        YSheet(word("撤回这份确认","この確認を取り消す"),{if(!busy)withdrawal=null},danger=true) {
            YText(accounts.getValue(seen.accountId).name+" · "+title(seen),16,bold=true)
            YText(word("只撤回确认，账目和关联不变。","確認だけを取り消します。記録と関連はそのままです。"),14,Modifier.testTag("statement-withdraw-consequence"))
            YButton(word("撤回确认","確認を取り消す"),{vm.execute(onComplete={withdrawal=null}){
                vm.repository.withdrawStatementDeclaration(seen);vm.haptic(Haptic.Removed)
            }},Modifier.testTag("statement-withdraw-confirm"),primary=true,danger=true,enabled=!busy)
            YButton(word("取消","キャンセル"),{withdrawal=null},Modifier.testTag("statement-withdraw-cancel"),enabled=!busy)
        }
        return
    }
    YSheet(word("核对历史","照合履歴"),onClose) {
        if(book.skips.isEmpty() && evidence.statuses.isEmpty())YEmpty(word("还没有核对记录","照合の記録はまだありません"))
        val ids=(evidence.statuses.map{it.row.accountId}+book.skips.map{it.accountId}).distinct().sortedBy{id->accounts.keys.indexOf(id)}
        for(id in ids) {
            ThemeSection(accounts[id]?.name ?: id)
            YList {
                evidence.statuses.filter{it.row.accountId==id}.sortedByDescending{it.row.to}.forEach{status->
                    val row=status.row
                    val key="${row.accountId}-${row.from}"
                    YListRow(title(row),Modifier.testTag("statement-history-$key"),note=if(status.valid)word("已核对","照合済み")else "",status=if(status.valid)"" else word("已失效，需重新核对","内容が変わったため再照合が必要"),arrow=false,
                        trailing=if(status.valid)null else({YLink(word("重新核对","再照合"),{onReview(row.accountId,row.from,row.to)},Modifier.testTag("statement-history-review-$key"))}),
                        onClick={opened=if(opened==key)null else key},below=if(opened!=key)null else({
                            YText(status.mode.label()+" · "+Instant.ofEpochMilli(row.confirmedAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),12,color=t.muted)
                            YLink(word("撤回确认","確認を取り消す"),{withdrawal=row},Modifier.testTag("no-activity-revoke-$key"),danger=true)
                        }))
                }
                book.skips.filter{it.accountId==id}.sortedByDescending{it.periodEnd}.forEach{skip->
                    val period=book.periods.find{it.accountId==id && it.end.toString()==skip.periodEnd}
                    YListRow(period?.let{periodTitle(it.start,it.end,year)}?:md(skip.periodEnd),note=word("已跳过","スキップ済み"),dim=true,arrow=false,
                        trailing={YLink(word("恢复","再開"),{if(!busy)vm.execute(onSuccess={vm.haptic(Haptic.Restored)}){vm.repository.db.fileWorkflowDao().deleteReviewSkip(skip.bookId,id,skip.periodEnd)}},Modifier.testTag("statement-restore-$id-${skip.periodEnd}"))})
                }
            }
        }
    }
}

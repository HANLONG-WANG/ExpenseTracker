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
    modifier:Modifier,chrome:PageChrome,cloudTasks:List<Pair<CloudTaskView,StatementTaskLocation>>) {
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
        val info=source?.file?.statement_info
        var month by rememberSaveable(requestBatch){mutableStateOf(info?.original_period?:info?.closing_date?.take(7)?:period?.cardRequest?.originalPeriod)}
        if(month==null)YSheet(word("选择账期","照合期間を選択"),{requestBatch=null}){
            periods.forEach{p->YButton(periodTitle(p.start,p.end),{
                month=statementCycles(account,s.cardRules).first{it.start==p.start}.closingMonth.toString()
            })}
        }else graph?.let{FinancialRequestSheet(s,it,vm,account,requireNotNull(month),requestBatch,{requestBatch=null})}
    }
    var browse by rememberSaveable(account?.id){mutableStateOf(false)}
    var more by rememberSaveable{mutableStateOf(false)}
    var sides by rememberSaveable{mutableStateOf(false)}
    var history by rememberSaveable{mutableStateOf(false)}
    var action by rememberSaveable{mutableStateOf<String?>(null)}
    var declarationAccount by rememberSaveable{mutableStateOf<String?>(null)}
    var from by rememberSaveable{mutableStateOf("")}
    var to by rememberSaveable{mutableStateOf("")}
    var checked by rememberSaveable(chosen,from,to){mutableStateOf(arrayListOf<String>())}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val cloud=vm.cloud
    val connection=cloud?.connection?.collectAsStateWithLifecycle()?.value
    val connected=connection?.bound==true && !connection.needsReconnect
    if(cloud!=null)RefreshCloudTasks(cloud,s.book.id,connected,cloudTasks.map{it.first},statementOnly=true)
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
    LazyPage(chrome,s.book.id,modifier,top={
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
                if(accountTasks.isNotEmpty())ThemeAuditPanel(word("账户的云端任务","口座のクラウドタスク"),Modifier.testTag("statement-account-tasks"),showCaption=false){
                    Column(verticalArrangement=Arrangement.spacedBy(10.dp)){accountTasks.forEach{(view,location)->taskLine(view,location)}}
                }
                if(period!=null) {
                    StatementPeriodCard(s,account,period,next!=null,nextAccount,year,previous=next!=null && next.accountId==period.accountId && next.end<period.end,onRequest={requestBatch=it},
                        tasks=periodTasks,taskLine={view,location->taskLine(view,location)},
                        onReview={start,end->onSelect(period.target());review(account.id,start,end)},
                        onBatch={id,row,part->openBatch(id,row,part)},onPosting={record(s.visibleById.getValue(it.posting.eventId))},
                        onImport={seed->chosen?.let(onSelect);vm.openStatementConversion(seed)},
                        onSkip={onSelect(period.target());action="skip"},
                        onRestore={onSelect(period.target());action="restore"},
                        onDone={if(next!=null)onSelect(next.target())else onClose()})
                }else YEmpty(if(account.type=="LOAN")word("借款账户按导入批次核对。","借入口座は取込資料ごとに照合します。")
                    else if(periods.isNotEmpty())word("还没有已封账的账期。可在上方选择进行中的账期查看。","締め済みの照合期間はまだありません。上で進行中の期間を選んで確認できます。")
                    else word("此账户还没有可核对的已封账期。","この口座にはまだ照合できる締め期間がありません。"))
            }
        }else YEmpty(word("尚无可核对的账户。","照合できる口座はまだありません。"))
        if(period==null && account!=null && account.type in setOf("BANK","CREDIT"))YButton(statementUploadLabel(account.type),{
            vm.openStatementConversion(StatementImportSeed(s.book.id,account.id,""))
        },Modifier.testTag("statement-import-entry"),primary=true)
        YActionRow {
            YLink(word("核对历史","照合履歴"),{history=true},Modifier.testTag("statement-due-history"))
            if(files.isNotEmpty())YLink(word("全部批次","全取込資料")+" (${files.size})",{browse=true},Modifier.testTag("statement-workspace-batch"))
            YLink(word("更多","その他"),{more=true},Modifier.testTag("statement-more"))
        }
    }){}
    if(more)YSheet(word("更多","その他"),{more=false},showCaption=false){
            if(account?.statementReminderEnabled==true && account.type in setOf("BANK","CREDIT")) {
                YLink(word("关闭此户首页提醒","この口座のホーム表示をオフ"),{more=false;chosen?.let(onSelect);action="disable"},
                    Modifier.testTag("statement-due-disable-${account.id}-${period?.end}"))
            }
            if(account?.statementReminderEnabled==false && account.type in setOf("BANK","CREDIT")) {
                YLink(word("重新在首页提醒","ホームでの通知を再開"),{
                    more=false;vm.execute{vm.repository.dao.setStatementReminder(s.book.id,account.id,true)}
                },Modifier.testTag("statement-reminder-enable"))
            }
            YLink(word("转账 / 还款的两端","振替・返済の両側"),{more=false;sides=true},Modifier.testTag("statement-sides"))
    }
    if(browse && account!=null)YSheet(word("本账户的原件","この口座の原本"),{browse=false}){
        YText(account.name,15,bold=true)
        files.forEach{p->YButton(p.file.source+" · "+rangeText(p.file.from,p.file.to),{browse=false;openBatch(p.batch.id,null,null)},
            Modifier.fillMaxWidth().testTag("statement-file-${p.batch.id}"))}
    }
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
    }else if(history)StatementPeriodHistory(book,vm,{history=false},::review)
    else if(action!=null && account!=null && (period!=null || action=="disable")) {
        val skip=action=="skip"
        val restore=action=="restore"
        val title=when{
            skip->word("跳过本期核对？","この期間をスキップしますか？")
            restore->word("恢复本期核对？","この期間の照合を再開しますか？")
            else->word("关闭此户首页提醒？","この口座のホーム表示をオフにしますか？")
        }
        YSheet(title,{if(!busy)action=null}) {
            ThemeAuditPanel(account.name,showCaption=false) {
                if(skip || restore)YText(rangeText(requireNotNull(period).start.toString(),period.end.toString()),15)
                YText(if(skip)word("可从核对历史恢复本期。","照合履歴からこの期間を再開できます。")
                    else if(restore)word("将按现有资料重新显示本期状态。","現在の資料に基づいて照合状態を表示します。")
                    else word("此户仍可在这里核对。可在这里重新开启首页提醒。","この口座は引き続きここで照合できます。ホーム表示はここで再開できます。"),13)
            }
            YButton(if(skip)word("确认跳过","スキップする")else if(restore)word("恢复核对","照合を再開")else word("确认关闭","ホーム表示をオフにする"),{
                vm.execute(onSuccess={vm.haptic(Haptic.Done);action=null
                    if(skip)vm.desktopNotice(s.book.id,"${account.name} · 已跳过本期，可在本页恢复","${account.name} · この期間をスキップしました。この画面から再開できます",NoticeTone.SUCCESS)}){
                    val dao=vm.repository.db.fileWorkflowDao()
                    when {
                        skip->dao.putReviewSkips(listOf(StatementReviewSkipEntity(s.book.id,account.id,requireNotNull(period).end.toString(),vm.repository.clock.millis())))
                        restore->dao.deleteReviewSkip(s.book.id,account.id,requireNotNull(period).end.toString())
                        else->vm.repository.dao.setStatementReminder(s.book.id,account.id,false)
                    }
                }
            },Modifier.testTag("statement-due-confirm"),primary=true,enabled=!busy)
            YLink(word("取消","キャンセル"),{if(!busy)action=null},Modifier.testTag("statement-due-cancel"))
        }
    }
}

@Composable private fun StatementPeriodHistory(book:StatementPeriodBook,vm:AppViewModel,onClose:()->Unit,onReview:(String,String,String)->Unit) {
    val evidence=book.evidence
    val accounts=evidence.snapshot.accounts.associateBy{it.id}
    val dao=vm.repository.db.fileWorkflowDao()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var withdrawal by remember{mutableStateOf<StatementNoActivityEntity?>(null)}
    withdrawal?.let{seen->
        YSheet(word("撤回这份区间确认？","この期間の確認を取り消しますか？"),{withdrawal=null},showCaption=false) {
            ThemeAuditPanel(accounts.getValue(seen.accountId).name,showCaption=false) {
                YText(rangeText(seen.from,seen.to),16,bold=true)
                YText(word("只撤回这个区间的确认。账目、原件关联和同次云端办理的其他操作都会保留。",
                    "この期間の確認だけを取り消します。記録・明細との関連・同じクラウド依頼のほかの操作は保持されます。"),13)
            }
            YButton(word("撤回这份确认","この確認を取り消す"),{vm.execute(onComplete={withdrawal=null}){
                vm.repository.withdrawStatementDeclaration(seen)
            }},Modifier.testTag("statement-withdraw-confirm"),primary=true,enabled=!busy)
        }
        return
    }
    YSheet(word("核对历史","照合履歴"),onClose,showCaption=false) {
        if(book.skips.isEmpty() && evidence.statuses.isEmpty())YEmpty(word("暂无跳过或确认记录。","スキップ・確認の履歴はまだありません。"))
        for(status in evidence.statuses.sortedByDescending{it.row.confirmedAt}) {
            val row=status.row
            ThemeAuditPanel(accounts.getValue(row.accountId).name,showCaption=false) {
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    YText(statementDeclarationLabel(status),15,balanced=true)
                    YText(word("确认时间","確認日時")+" · "+Instant.ofEpochMilli(row.confirmedAt).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),12)
                    if(!status.valid)YButton(word("重新核实此区间","この期間を再確認"),{onReview(row.accountId,row.from,row.to)},primary=true)
                    if(!busy)YLink(word("撤回这份确认","この確認を取り消す"),{withdrawal=row},
                        Modifier.testTag("no-activity-revoke-${row.accountId}-${row.from}"))
                }
            }
        }
        for(skip in book.skips.sortedByDescending{it.periodEnd}) {
            ThemeAuditPanel(accounts[skip.accountId]?.name ?: skip.accountId,showCaption=false) {
                YText(word("已跳过 · 截至 ","スキップ済み · 締め日 ")+skip.periodEnd,15)
                YButton(word("恢复本期核对","この期間の照合を再開"),{vm.execute{dao.deleteReviewSkip(skip.bookId,skip.accountId,skip.periodEnd)}},
                    Modifier.padding(top=8.dp).testTag("statement-restore-${skip.accountId}-${skip.periodEnd}"),enabled=!busy)
            }
        }
    }
}

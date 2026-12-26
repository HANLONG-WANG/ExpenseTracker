package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.db.AccountEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.haptics.LocalHaptics
import kotlinx.coroutines.launch
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.domain.model.EntryKind
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate

private fun StatementDeclarationEvaluation.mode()=when {
    postings.isNotEmpty() && conflicts.isNotEmpty() -> StatementDeclarationMode.MANUAL
    rows.isEmpty() && components.isEmpty() -> StatementDeclarationMode.NO_ACTIVITY
    else -> StatementDeclarationMode.ALL_LISTED
}

@Composable private fun StatementDeclarationEvaluation.confirmLabel(whole:Boolean):String {
    val n=rows.size
    return when {
        mode()==StatementDeclarationMode.MANUAL->word("确认"+(if(whole)"本期" else "这段时间")+"就是这 ${postings.size} 笔",
            (if(whole)"この期間" else "この日付範囲")+"はこの ${postings.size} 件のみと確認")
        whole && mode()==StatementDeclarationMode.ALL_LISTED->word("完成本期核对","この期間の照合を完了")
        n>0->word("确认这几天只有这 ${n} 笔","この日付範囲はこの ${n} 件のみと確認")
        components.isNotEmpty()->word("确认只有所列明细","記載の明細ですべてと確認")
        whole->word("确认无交易并完成","取引なしで照合を完了")
        else->word("确认这几天无交易","この日付範囲は取引なしと確認")
    }
}

/** The journal keeps dates in the margin, Objects files each item in a tray, Magazine aligns amounts in a column. */
@Composable private fun PeriodFact(date:String,description:String,amount:String?=null) {
    val t=LocalYohaku.current
    when(t.id) {
        "journal"->{
            val line=Modifier.fillMaxWidth().drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}
                .padding(vertical=8.dp)
            if(" — " in date)Column(line) {
                YText(date,11,color=t.accent)
                YText(description,14)
                amount?.let{YText(it,15,number=true)}
            }else Row(line,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText(date,11,Modifier.widthIn(min=48.dp),color=t.accent)
                Column(Modifier.weight(1f)){YText(description,14);amount?.let{YText(it,15,number=true)}}
            }
        }
        "objects"->Column(Modifier.fillMaxWidth().background(t.surface,RoundedCornerShape(13.dp)).padding(12.dp),
            verticalArrangement=Arrangement.spacedBy(3.dp)){
            YText(date,11,color=t.muted);YText(description,14);amount?.let{YText(it,17,number=true)}
        }
        else->Row(Modifier.fillMaxWidth().drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}
            .padding(vertical=8.dp),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1.4f)){YText(date,11,color=t.muted);YText(description,14)}
            amount?.let{YText(it,16,Modifier.weight(1f).drawBehind{drawLine(t.line,Offset.Zero,Offset(0f,size.height),1.dp.toPx())}
                .padding(start=8.dp),number=true)}
        }
    }
}

/** Dates as a heading: the year only when it is not the current one, the month only once inside one month. */
internal fun periodTitle(from:LocalDate,to:LocalDate,year:Int?=null):String {
    fun day(d:LocalDate,y:Boolean,m:Boolean)=(if(y)"${d.year}年" else "")+(if(m)"${d.monthValue}月" else "")+"${d.dayOfMonth}日"
    val years=from.year!=to.year
    if(from==to)return day(from,from.year!=year,true)
    return day(from,years || from.year!=year,true)+" — "+day(to,years,years || from.monthValue!=to.monthValue)
}

/** Why the card has nothing to do yet, or null while its own buttons say it. */
@Composable private fun StatementDuePeriod.state(year:Int,needsInfo:Boolean):String?=when {
    needsInfo->word("云端待补资料","クラウドで追加資料待ち")
    !closed->{
        val date=shortRange(availableFrom,availableFrom,year)
        if(!started)word("未开始 · $date 起可核对","未開始・$date から照合可")
        else if(!ended)word("进行中 · $date 起可核对","進行中・$date から照合可")
        else word("$date 起可核对","$date から照合可")
    }
    status==StatementPeriodStatus.SKIPPED->word("已跳过","スキップ済み")
    else->null
}

/** The one mark of a finished period: a rubber stamp, a ruled tick, a sewn label. */
@Composable private fun CompletionMark(modifier:Modifier) {
    val t=LocalYohaku.current
    val label=word("核对完成","照合済")
    when(t.id) {
        "journal"->YText(label,18,modifier.rotate(-5f).border(2.dp,t.accent,RoundedCornerShape(3.dp)).padding(horizontal=10.dp,vertical=3.dp),bold=true,color=t.accent)
        "objects"->YText(label,16,modifier.background(Color(0xffdfe4d3),RoundedCornerShape(9.dp)).border(1.dp,Color(0xffbfc8ac),RoundedCornerShape(9.dp)).padding(horizontal=12.dp,vertical=6.dp),bold=true,color=t.accent)
        else->YText("✓  $label",19,modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),3.dp.toPx())}.padding(top=8.dp))
    }
}

/** A stretch the originals do not cover, with both ways to close it. */
@Composable private fun GapBar(range:String,reason:StatementGapReason,uploadPrimary:Boolean,uploadTag:String,reviewTag:String,blocked:Boolean,onUpload:()->Unit,onReview:()->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "objects"->Modifier.background(t.surface,RoundedCornerShape(13.dp)).padding(horizontal=12.dp,vertical=10.dp)
        "journal"->Modifier.drawBehind{drawLine(t.warm,Offset(1.dp.toPx(),4.dp.toPx()),Offset(1.dp.toPx(),size.height-4.dp.toPx()),2.dp.toPx())}.padding(start=12.dp,top=6.dp,bottom=6.dp)
        else->Modifier.drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(vertical=10.dp)
    }
    Column(Modifier.fillMaxWidth().then(frame),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            YText(range,15,Modifier.weight(1f),number=true)
            YIcon(when(reason){StatementGapReason.NO_FILE->"file";StatementGapReason.PARTIAL->"list";StatementGapReason.ISSUES->"search"},Modifier.size(16.dp),t.warm)
            YStatusTag(when(reason){StatementGapReason.NO_FILE->word("无明细","明細なし");StatementGapReason.PARTIAL->word("不完整","一部のみ");StatementGapReason.ISSUES->word("有疑点","要確認")},warning=true)
        }
        YActionRow {
            YButton(if(reason==StatementGapReason.PARTIAL)word("补全","明細を追加")else word("上传明细","明細を送る"),onUpload,Modifier.testTag(uploadTag),primary=uploadPrimary,compact=true)
            YButton(if(reason!=StatementGapReason.NO_FILE||blocked)word("核对","照合")else word("确认无交易","取引なしを確認"),onReview,Modifier.testTag(reviewTag),compact=true)
        }
    }
}

@Composable internal fun StatementPeriodCard(s:BookSnapshot,account:AccountEntity,p:StatementDuePeriod,hasNext:Boolean,nextAccount:String?,year:Int,
    onRequest:(String)->Unit,onReview:(String,String)->Unit,onBatch:(String,String?,Int?)->Unit,onPosting:(DeclarationPosting)->Unit,
    tasks:List<Pair<CloudTaskView,StatementTaskLocation>>,taskLine:@Composable (CloudTaskView,StatementTaskLocation)->Unit,previous:Boolean=false,onImport:(StatementImportSeed)->Unit,onSkip:()->Unit,onRestore:()->Unit,onDone:()->Unit) {
    val facts=p.evaluation
    val from=facts.from
    val to=facts.to
    val id="${account.id}-$to"
    val t=LocalYohaku.current
    val needsInfo=p.cloudTask?.phase==CloudPhase.NEEDS_INFO && p.status==StatementPeriodStatus.MISSING && p.todos.empty
    val complete=p.closed && p.status==StatementPeriodStatus.COMPLETE
    val uploadLabel=statementUploadLabel(account.type)
    fun send(gap:StatementGap?=null)=onImport(StatementImportSeed(facts.bookId,account.id,"",
        from=gap?.from?.toString()?:from,to=gap?.to?.toString()?:to,paymentDate=p.paymentDate?.toString(),
        batchId=if(gap!=null)gap.batchId else p.batches.singleOrNull()?.batch?.id))
    @Composable fun upload(primary:Boolean,modifier:Modifier=Modifier)=YButton(uploadLabel,{send()},modifier.testTag("statement-due-import-$id"),primary=primary)
    ThemeAuditPanel(periodTitle(p.start,p.end,year),Modifier.testTag("statement-due-$id"),showRule=false) {
        Column(verticalArrangement=Arrangement.spacedBy(11.dp)) {
            p.state(year,needsInfo)?.let{YStatusTag(it,Modifier.testTag("statement-period-status"),warning=needsInfo)}
            if(!complete)tasks.forEach{(view,location)->taskLine(view,location)}
            val ready=facts.eligible(facts.mode())
            val showCompletion=p.closed && facts.mode()!=StatementDeclarationMode.MANUAL && p.todos.empty && ready && p.batches.isNotEmpty() &&
                (facts.mode()==StatementDeclarationMode.ALL_LISTED || p.gaps.none{it.reason==StatementGapReason.NO_FILE})
            if(!complete && p.status!=StatementPeriodStatus.SKIPPED)StatementProgress(facts.rows.count{it.resolved},facts.rows.size)
            p.history.filterNot{it.valid}.forEach{status->
                val samePeriod=status.row.from==from && status.row.to==to
                YText(statementDeclarationLabel(status,includeDates=!samePeriod),14,color=t.warm)
                ManualChangeReason(status,s)
                if(!samePeriod)YLink(word("重新核对这段时间","この期間を再照合"),{onReview(status.row.from,status.row.to)})
            }
            if(complete) {
                val manualIds=p.history.manuallyChecked()
                val n=facts.rows.count{it.resolved}
                val extra=facts.postings.count{it.posting.id in manualIds && facts.rows.none{r->r.posting?.postingId==it.posting.id}}
                val counted=listOfNotNull(if(n>0)word("明细 $n 行","明細 $n 行")else null,if(extra>0)word("手工核对 $extra 笔","手動照合 $extra 件")else null)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp),itemVerticalAlignment=Alignment.CenterVertically) {
                    CompletionMark(Modifier.testTag("statement-complete-$id"))
                    if(counted.isNotEmpty())YText(counted.joinToString(" · "),14,color=t.muted)
                }
                if(p.balanceDifferences.isNotEmpty()) {
                    YText(word("余额有 ${p.balanceDifferences.size} 处差异","残高差 ${p.balanceDifferences.size} 件"),14,bold=true,color=t.warm)
                    p.balanceDifferences.forEach{BalanceRow(account,it.reading)}
                }
                YButton(if(nextAccount!=null)word("下一账户 · $nextAccount","次の口座 · $nextAccount")else if(previous)word("上一未完成期","前の未完了期間")else if(hasNext)word("下一未完成期","次の未完了期間")else word("返回","戻る"),onDone,Modifier.testTag("statement-period-done"),primary=true)
                var basisOpen by rememberSaveable(id){mutableStateOf(false)}
                val sources=p.batches.filter{it.file.complete && it.file.issues.isEmpty() && it.file.from<=to && it.file.to>=from}
                YDisclosure(word("核对依据","照合の根拠"),basisOpen,{basisOpen=!basisOpen},toggleTag="statement-basis-$id") {
                    sources.forEach{
                        val count=facts.rows.count{row->row.key.batchId==it.batch.id}
                        PeriodFact(shortRange(LocalDate.parse(it.file.from),LocalDate.parse(it.file.to),year),it.file.source,
                            if(count==0)word("本期无明细","この期間の明細なし") else word("本期 $count 行","この期間 $count 行"))
                    }
                    p.history.filter{it.valid}.forEach{YText(statementDeclarationLabel(it,includeDates=it.row.from!=from || it.row.to!=to),13)}
                    tasks.forEach{(view,location)->taskLine(view,location)}
                }
            }else if(p.status==StatementPeriodStatus.SKIPPED) {
                YButton(word("恢复核对","照合を再開"),onRestore,Modifier.testTag("statement-period-restore"),primary=true)
            }else {
                val component=p.todos.components.firstOrNull()
                val row=p.todos.rows.firstOrNull()
                val post=p.todos.postings.firstOrNull()
                val issue=p.todos.issues.firstOrNull()
                // Even when blocked the checklist explains why and takes the user to the source.
                @Composable fun review(primary:Boolean,modifier:Modifier=Modifier)=YButton(
                    if(!p.closed)word("查看清单","照合リストを見る")else if(facts.mode()==StatementDeclarationMode.MANUAL)word("逐笔核对","一件ずつ照合")
                    else if(ready && facts.mode()==StatementDeclarationMode.NO_ACTIVITY)word("确认本期无交易","当期の取引なしを確認")
                    else if(ready)facts.confirmLabel(true)else word("查看清单","照合リストを見る"),
                    {onReview(from,to)},modifier.testTag("statement-period-review"),primary=primary)
                // One primary for the next step: open todos, then a ready confirmation, then missing material.
                val lead=when {
                    !p.closed && !p.todos.empty->"todo"
                    !p.closed && !needsInfo->"open"
                    needsInfo->"cloud"
                    facts.mode()==StatementDeclarationMode.MANUAL && facts.rows.none{!it.resolved} && facts.components.none{!it.resolved} && facts.issues.isEmpty()->"review"
                    !p.todos.empty->"todo"
                    showCompletion->"review"
                    p.gaps.isNotEmpty()->"import"
                    else->"review"
                }
                // A ready "only these rows" confirmation covers the gaps, and a wholly missing period is the card's own two buttons.
                val gaps=if(p.closed && !showCompletion)p.gaps.filterNot{it.from==p.start && it.to==p.end && it.reason==StatementGapReason.NO_FILE}else emptyList()
                when(lead) {
                    "todo"->YButton(word("处理 ${p.todos.count} 项","${p.todos.count} 件を確認"),{
                        when {
                            row!=null->onBatch(row.batchId,row.rowId,null)
                            component!=null->onBatch(component.batchId,component.source.row_id,component.index.takeIf{component.source.row_id==null})
                            post!=null->onPosting(post)
                            issue!=null->onBatch(issue.batchId,null,null)
                        }
                    },Modifier.testTag("statement-period-todo"),primary=true)
                    "cloud","open"->Unit
                    "review"->review(true)
                    else->if(gaps.isEmpty())upload(p.cloudTask==null)
                }
                gaps.forEachIndexed{index,gap->
                    GapBar(shortRange(gap.from,gap.to,year),gap.reason,index==0 && lead=="import" && p.cloudTask==null,
                        if(index==0)"statement-due-import-$id" else "statement-gap-import-${gap.from}","no-activity-gap-${account.id}-${gap.from}",
                        facts.conflicts.any{it.periodDate in gap.from.toString()..gap.to.toString()},{send(gap)}){onReview(gap.from.toString(),gap.to.toString())}
                }
                for((batch,issues) in facts.issues.groupBy{it.batchId}) {
                    val file=p.batches.first{it.batch.id==batch}.file
                    issues.forEach{YText(it.text,13,color=t.warm)}
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        YText(file.source,12,Modifier.weight(1f),color=t.muted)
                        YButton(word("处理疑点","疑問点を確認"),{onBatch(batch,null,null)},inline=true)
                    }
                }
                if(gaps.isNotEmpty()) {
                    if(lead!="review")review(false,Modifier.fillMaxWidth())
                }else if(lead=="todo" || lead=="open") {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        // Allow room for the longer Japanese labels at the current font scale.
                        val scale=androidx.compose.ui.platform.LocalDensity.current.fontScale
                        val minButton=26.dp+(if(t.id=="journal")13.dp else 12.dp)*uploadLabel.length*scale
                        if(maxWidth>=minButton*2+10.dp) {
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                val fill=Modifier.weight(1f).fillMaxHeight()
                                review(false,fill)
                                upload(false,fill)
                            }
                        }else Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                            review(false,Modifier.fillMaxWidth())
                            upload(false,Modifier.fillMaxWidth())
                        }
                    }
                }else if(lead=="review" || lead=="cloud")upload(false,Modifier.fillMaxWidth())
                else review(false,Modifier.fillMaxWidth())
                YActionRow {
                    YLink(word("本期不核对","今期はスキップ"),onSkip,Modifier.testTag("statement-due-skip-$id"))
                }
            }
            if(!complete && p.balanceDifferences.isNotEmpty()) {
                YText(word("余额差","残高差"),14,bold=true)
                p.balanceDifferences.forEach{BalanceRow(account,it.reading)}
            }
            if(p.cardDues.isNotEmpty() || p.cardRequest!=null)YText(word("本期应付","今回の請求額"),14,bold=true)
            p.cardDues.forEach{gap->
                BalanceRow(account,gap.reading,showTitle=false)
                val batch=gap.batchId
                val file=p.batches.find{it.batch.id==batch}?.file
                val info=file?.statement_info
                if(batch!=null&&info?.scope=="whole_period"){
                    // What is missing is asked for on the page this opens.
                    val noMonth=file.closingMonth(s.cardRules)==null && p.cardRequest?.sourceBatchId!=batch
                    YListRow(if(noMonth)word("选择账期","照合期間を選択")else word("核对本期应付","今回の請求を照合"),Modifier.testTag("period-request-$batch"),
                        status=if(gap.reading.ledger==null)word("待核对","要照合")else "",onClick={onRequest(batch)})
                }
            }
            p.cardRequest?.let{PeriodFact(it.paymentDate,word("还款请求","支払請求"),financialAmount(Currency.valueOf(it.currency),it.amountMinor))}
        }
    }
}

@Composable private fun ManualChangeReason(status:StatementDeclarationStatus,s:BookSnapshot) {
    val previous=status.manualSnapshot?.members?.associateBy{it.postingId} ?: return
    val posts=status.evaluation.postings
    val current=posts.associate{it.posting.id to it.member()}
    val added=(current.keys-previous.keys).size
    val removed=(previous.keys-current.keys).size
    val changed=current.values.filter{it.postingId in previous && previous[it.postingId]!=it}
    val reasons=mutableListOf<String>()
    if(added>0)reasons+=word("新增 ${added} 笔","追加 ${added} 件")
    if(removed>0)reasons+=word("移出 ${removed} 笔","期間外・削除 ${removed} 件")
    if(changed.size==1 && added+removed==0){
        val now=changed.single()
        val old=previous.getValue(now.postingId)
        val post=posts.first{it.posting.id==now.postingId}
        val event=s.visibleById[post.posting.eventId]
        val name=event?.merchant?.ifBlank{event.note}.orEmpty()
        val changes=mutableListOf<String>()
        if(old.amountMinor!=now.amountMinor || old.currency!=now.currency)
            changes+=word("金额","金額")+" "+financialAmount(Currency.valueOf(old.currency),old.amountMinor)+" → "+financialAmount(Currency.valueOf(now.currency),now.amountMinor)
        if(old.periodDate!=now.periodDate)changes+=old.periodDate+" → "+now.periodDate
        if(old.direction!=now.direction)changes+=if(now.direction=="in")word("改为转入","入金に変更")else word("改为转出","出金に変更")
        if(old.confirmed!=now.confirmed)changes+=if(now.confirmed)word("已确认入账","計上が確定")else word("改为待入账","未確定に変更")
        reasons+=listOf(now.periodDate.takeLast(5),name,changes.joinToString(" · ")).filter{it.isNotBlank()}.joinToString(" ")
    }else if(changed.isNotEmpty())reasons+=word("变更 ${changed.size} 笔","変更 ${changed.size} 件")
    if(reasons.isEmpty())reasons+=word("导入资料已变化，请核实明细","取込資料が変わりました。明細を確認してください")
    YText(reasons.joinToString(" · "),13,Modifier.testTag("manual-change-reason"),color=LocalYohaku.current.warm)
}

@Composable internal fun StatementDeclarationConfirmSheet(evidence:StatementEvidence,vm:AppViewModel,accountId:String,
    from:String,to:String,onClose:()->Unit,onBatch:(String,String?,Int?)->Unit,onPosting:(DeclarationPosting)->Unit,
    whole:Boolean=true,onEdit:(DeclarationPosting)->Unit=onPosting,onAdd:((EntryKind)->Unit)?=null,
    focusPosting:String?=null,checked:List<String> = emptyList(),onCheck:(String,Boolean)->Unit={_,_->},onSaved:()->Unit=onClose) {
    val snapshot=evidence.snapshot
    val account=snapshot.accounts.first{it.id==accountId}
    val files=remember(evidence){evidence.reviews.associate{it.batch.id to it.file.source}}
    val current=remember(evidence,accountId,from,to){evidence.evaluateStatementDeclaration(accountId,from,to)}
    var facts by remember(snapshot.book.id,accountId,from,to){mutableStateOf(current)}
    var changed by remember(accountId,from,to){mutableStateOf(false)}
    // If the open checklist changes, show the new facts before the next submission.
    LaunchedEffect(current){if(current!=facts){facts=current;changed=true}}
    var submitting by remember(accountId,from,to){mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val mode=facts.mode()
    val manual=mode==StatementDeclarationMode.MANUAL
    val members=facts.postings.map{it.member()}
    val linked=facts.rows.mapNotNull{it.posting?.postingId}.toSet()
    val matched=facts.postings.filter{it.posting.id in linked}
    val unmatched=facts.postings-matched.toSet()
    // Store overrides, including explicit unchecks. Re-importing the source or changing the member resets that choice.
    val keys=facts.postings.associate{post->
        val key=post.explainedBy
        post.member() to (Json.encodeToString(post.member())+"|$key|${facts.sourceTimes[key?.batchId]}|${post.posting.id in linked}")
    }
    val checkedMembers=members.filter{m->val key=keys.getValue(m)
        ("+$key" in checked || m.postingId in linked && "-$key" !in checked)
    }.toSet()
    var matchedOpen by remember(from,to){mutableStateOf(false)}
    var checkedOpen by remember(from,to){mutableStateOf(false)}
    val focusRow=remember{BringIntoViewRequester()}
    val firstOpen=remember{BringIntoViewRequester()}
    val scope=rememberCoroutineScope()
    if(focusPosting!=null&&manual)LaunchedEffect(focusPosting){withFrameNanos{};focusRow.bringIntoView()}
    fun submit() {
        if(submitting)return
        submitting=true
        val seen=facts
        var result:StatementDeclarationResult?=null
        vm.execute(onSuccess={
            when(val saved=requireNotNull(result)){
                is StatementDeclarationResult.Saved->{vm.haptic(Haptic.Done);onSaved()}
                is StatementDeclarationResult.Review->{facts=saved.current;changed=true}
            }
        },onComplete={submitting=false}){result=vm.repository.confirmStatementDeclaration(seen.bookId,accountId,from,to,mode,seen,checkedMembers)}
    }
    val year=LocalDate.now(vm.repository.clock).year
    val t=LocalYohaku.current
    val openRows=facts.rows.filterNot{it.resolved}.sortedBy{it.source.date}
    val openParts=facts.components.filterNot{it.resolved}
    val conflicts=if(manual)emptyList()else facts.conflicts
    val unchecked=members.count{it !in checkedMembers}
    val left=openRows.size+openParts.size+facts.issues.size+conflicts.size
    fun shown(row:com.yohaku.expensetracker.data.files.StatementRow)=(if(row.direction=="out")"−" else "+")+receiptCurrencyText(row.settlement.amount,row.settlement.currency)
    val sources=facts.sourceTimes.keys.mapNotNull(files::get).distinct()
    @Composable fun rowNote(item:DeclarationRow)=listOfNotNull(md(item.source.date),files[item.key.batchId]?.takeIf{sources.size>1},item.source.source_ref,item.posting?.let{post->
        val date=if(account.type=="CREDIT")post.occurredDate else post.postedDate
        if(date!=item.source.date || post.amount.toBigDecimal().compareTo(item.source.settlement.amount.toBigDecimal())!=0)word("账本 ","帳簿 ")+md(date)+" "+receiptCurrencyText(post.amount,post.currency)else null
    }).joinToString(" · ")
    @Composable fun partRow(part:DeclarationComponent,onOpen:(()->Unit)?) {
        val parent=facts.rows.find{it.key.batchId==part.batchId && it.key.rowId==part.source.row_id}
        YListRow(componentLabel(part.source.kind),value=if(part.source.amount==null&&part.link?.suppliedAmount==null)"" else componentAmount(part.source,part.link),onClick=onOpen,
            note=listOfNotNull(rangeText(part.dates.start,part.dates.endInclusive),part.source.source_ref,files[part.batchId]?.takeIf{sources.size>1},parent?.source?.summary).joinToString(" · "))
    }
    @Composable fun postingRow(post:DeclarationPosting,modifier:Modifier=Modifier) {
        val event=snapshot.visibleById[post.posting.eventId]
        val name=event?.let{it.merchant.ifBlank{it.note}.ifBlank{entryKindName(EntryKind.valueOf(it.kind))}}.orEmpty()
        val sign=if((post.posting.deltaMinor>0)==(account.type=="CREDIT"))"−" else "+"
        val amount=sign+receiptCurrencyText(Money(Currency.valueOf(post.posting.currency),post.posting.deltaMinor).decimal.abs().toPlainString(),post.posting.currency)
        if(!manual) {
            val why=if(post.carriedTo!=null)word("移到本期，待明细确认","今期に移動・明細で確認待ち")else if(post.posting.confirmed)word("明细里没有","明細に記載なし")else word("还没入账","未計上")
            YListRow(name,modifier,value=amount,note=md(post.date),status=why,onClick={onPosting(post)})
            return
        }
        val member=post.member()
        val original=facts.rows.find{it.posting?.postingId==member.postingId}
        StatementCheckRow(member in checkedMembers,post.date,name,amount,original?.let{word("明细 ","明細 ")+md(it.source.date)+" "+it.source.summary+" "+shown(it.source)},member.postingId,
            {onCheck(keys.getValue(member),it)},{onEdit(post)},if(member.postingId==focusPosting)modifier.bringIntoViewRequester(focusRow).background(t.soft)else modifier)
    }
    YSheet(if(manual)word("逐笔核对","一件ずつ照合")else word("核对清单","照合リスト"),{if(!busy && !submitting)onClose()}) {
        Column(Modifier.fillMaxWidth().testTag("statement-declaration-sheet"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            YText(account.name+" · "+periodTitle(LocalDate.parse(from),LocalDate.parse(to),year),14,color=t.muted)
            facts.previous?.let{old->YText(word("会替换 ","次の確認を置き換えます：")+rangeText(old.from,old.to)+word(" 的确认",""),13,color=t.warm)}
            if(changed)ReviewWarning(word("资料已变化，请再核对一遍","資料が変わりました。もう一度確認してください"))
            evidence.reviews.filter{it.batch.id in facts.sourceTimes}.mapNotNull{it.file.statement_info?.takeIf{info->info.scope=="whole_period"}?.total}.forEach{total->
                val label=word("本期应付总额","今回の請求総額")
                Row(verticalAlignment=Alignment.CenterVertically) {
                    YText(label+" "+receiptCurrencyText(total.amount,total.currency),14,bold=true)
                    YInfo(label,word("这里核对的是这段时间的交易，和本期应付总额不是同一个数。","この一覧は期間内の取引を照合するもので、請求総額とは一致しません。"))
                }
            }
            if(left>0) {
                YText(word("还需处理 $left","要処理 $left"),t.type.section,Modifier.testTag("statement-list-open").bringIntoViewRequester(firstOpen),bold=true)
                YList {
                    openRows.forEach{item->YListRow(item.source.summary,Modifier.testTag("statement-open-row-${item.key.rowId}"),value=shown(item.source),note=rowNote(item),onClick={onBatch(item.key.batchId,item.key.rowId,null)})}
                    openParts.forEach{part->partRow(part){onBatch(part.batchId,null,part.index)}}
                    facts.issues.forEach{issue->YListRow(issue.text,note=files[issue.batchId].orEmpty(),onClick={onBatch(issue.batchId,null,null)})}
                    conflicts.forEach{postingRow(it)}
                }
            }
            if(manual) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    YText(word("账本记录 ${checkedMembers.size} / ${members.size}","帳簿の記録 ${checkedMembers.size} / ${members.size}"),t.type.section,Modifier.weight(1f).testTag("manual-pending"),bold=true)
                    if(unchecked>0)YLink(word("全部勾选","すべてチェック"),{members.filterNot{it in checkedMembers}.forEach{onCheck(keys.getValue(it),true)}},Modifier.testTag("manual-check-all"))
                }
                val first=unmatched.sortedBy{it.date}.firstOrNull{it.member() !in checkedMembers}
                YList{unmatched.sortedBy{it.date}.forEach{postingRow(it,if(it==first && left==0)Modifier.bringIntoViewRequester(firstOpen)else Modifier)}}
                if(matched.isNotEmpty())RecurringProcessedHeader(word("已对上明细","明細と照合済み"),word("${matched.count{it.member() in checkedMembers}} / ${matched.size} 笔","${matched.count{it.member() in checkedMembers}} / ${matched.size} 件"),matchedOpen,"manual-matched"){matchedOpen=!matchedOpen}
                if(matchedOpen)YList{matched.sortedBy{it.date}.forEach{postingRow(it)}}
            }
            val doneRows=facts.rows.filter{it.resolved && (!manual || it.posting==null)}.sortedBy{it.source.date}
            val doneParts=facts.components.filter{it.resolved && (!manual || it.source.row_id==null)}
            if(doneRows.size+doneParts.size>0) {
                RecurringProcessedHeader(word("已对上","照合済み"),word("${doneRows.size+doneParts.size} 行","${doneRows.size+doneParts.size} 行"),checkedOpen,"statement-list-done"){checkedOpen=!checkedOpen}
                if(checkedOpen)YList {
                    doneRows.forEach{item->YListRow(item.source.summary,value=shown(item.source),note=rowNote(item),dim=true)}
                    doneParts.forEach{partRow(it,null)}
                }
            }
            if(facts.rows.isEmpty())GapBalanceEvidence(evidence.reviews.filter{it.file.account_id==accountId}.map{it.file},
                LocalDate.parse(from),LocalDate.parse(to))
            if(onAdd!=null) {
                var adding by remember{mutableStateOf(false)}
                YDisclosure(word("明细有、账本没有","明細にだけある取引"),adding,{adding=!adding},toggleTag="manual-add"){YActionRow {
                    YButton(word("补记支出","支出を記録"),{onAdd(EntryKind.EXPENSE)},Modifier.testTag("manual-add-expense"),inline=true)
                    if(account.type=="BANK")YButton(word("补记收入","収入を記録"),{onAdd(EntryKind.INCOME)},inline=true)
                }}
            }
        }
        SheetDock {
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                val eligible=facts.eligible(mode)
                val ready=eligible && unchecked==0 || eligible && !manual
                // The claim the confirmation stands for, right above the button that makes it.
                if(ready && manual)YText(word("${account.name}在这段时间没有其他交易","この期間に${account.name}のほかの取引はありません"),13,Modifier.testTag("manual-period-claim"))
                YButton(when {
                    ready->facts.confirmLabel(whole)
                    left>0->word("还有 $left 项未处理","未処理 $left 件")
                    else->word("还差 $unchecked 笔未勾选","未チェック $unchecked 件")
                },{if(ready)submit()else {if(left==0&&unmatched.all{it.member() in checkedMembers})matchedOpen=true;scope.launch{withFrameNanos{};firstOpen.bringIntoView()}}},
                    Modifier.testTag(if(ready)"no-activity-confirm" else "no-activity-conflicts"),primary=ready,enabled=!submitting && !busy)
            }
        }
    }
}

/** One record against the paper statement: the whole line ticks it, the arrow opens it. */
@Composable private fun StatementCheckRow(checked:Boolean,date:String,name:String,amount:String,detail:String?,id:String,onCheck:(Boolean)->Unit,onOpen:()->Unit,modifier:Modifier=Modifier) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val haptics=LocalHaptics.current
    val spoken=listOf(md(date),name,amount,if(checked)word("已核对","照合済み")else word("未核对","未照合")).joinToString(" ")
    val shape=RoundedCornerShape(13.dp)
    val frame=when(t.id) {
        "objects"->Modifier.background(if(checked)Color(0xfff6eddc)else t.surface,shape).border(1.dp,Color(0xffebdcc1),shape).padding(start=12.dp)
        "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=paperDash())}
        else->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}
    }
    Row(modifier.fillMaxWidth().then(frame),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).testTag("manual-check-$id").semantics{contentDescription=spoken}.toggleable(checked,role=Role.Checkbox){haptics.perform(Haptic.Select);onCheck(it)}.heightIn(min=52.dp).padding(vertical=9.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(20.dp).then(when {
                journal->Modifier.rotate(-4f).border(1.4.dp,if(checked)t.warm else t.line,RoundedCornerShape(2.dp))
                objects->Modifier.background(if(checked)t.accent else Color(0xfff0e2ca),RoundedCornerShape(7.dp)).border(1.dp,Color(0xffcfb38c),RoundedCornerShape(7.dp))
                else->Modifier.border(1.dp,t.ink).background(if(checked)t.ink else Color.Transparent)
            }),contentAlignment=Alignment.Center){if(checked)YMark("check",Modifier.size(12.dp),if(journal)t.warm else t.surface)}
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                YText(md(date)+" "+name,if(journal)16 else 14,color=if(checked)t.muted else t.ink,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,lineHeightMultiplier=1.4f)
                detail?.let{YText(it,12,color=t.muted,lineHeightMultiplier=1.4f)}
            }
            YText(amount,if(journal)17 else 15,number=true,color=if(checked)t.muted else t.ink)
        }
        YIconButton("next",word("打开 $name","$name を開く"),onOpen,Modifier.testTag("manual-edit-$id"),tint=t.muted)
    }
}

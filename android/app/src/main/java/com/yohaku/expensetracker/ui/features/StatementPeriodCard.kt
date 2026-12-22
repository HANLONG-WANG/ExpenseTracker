package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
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
        n>0->word("确认，这几天只有这 ${n} 笔","この日付範囲はこの ${n} 件のみと確認")
        components.isNotEmpty()->word("确认，只有所列组成","記載の内訳ですべてと確認")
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
            Column(Modifier.weight(1.4f)){YText(date,10,color=t.muted);YText(description,14)}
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

@Composable private fun StatementDuePeriod.summary(year:Int,showCompletion:Boolean):String {
    if(!closed) {
        val date=shortRange(availableFrom,availableFrom,year)
        return when {
            !started->word("本期尚未开始 · ${date} 起可核对","この期間はまだ始まっていません・${date} から照合可")
            !ended->word("本期进行中，${date} 起可核对","この期間は進行中です。${date} から照合できます")
            else->word("本期已结束，${date} 起可核对","この期間は終了しました。${date} から照合できます")
        }+if(todos.empty)"" else word(" · 还有 ${todos.count} 项待核","・未照合 ${todos.count} 件")
    }
    if(status==StatementPeriodStatus.SKIPPED)return word("已跳过本期","この期間はスキップ済み")
    val pending=todos.count
    val rowCount=evaluation.rows.size
    if(showCompletion) {
        return if(rowCount>0)word("原件 ${rowCount} 行已对上，请确认整期资料是否齐全","原本 ${rowCount} 行は照合済み。全期間の資料をご確認ください")
            else if(evaluation.components.isNotEmpty())word("组成已核清，确认后本期完成","内訳は照合済み。確認で完了")
            else word("资料中没有交易，确认后本期完成","資料に取引はありません。確認で完了")
    }
    val missing=when(gaps.size) {
        0->null
        1->{
            val gap=gaps.single()
            val range=shortRange(gap.from,gap.to,year)
            when(gap.reason) {
                StatementGapReason.NO_FILE->{
                    val blocked=evaluation.conflicts.any{it.periodDate in gap.from.toString()..gap.to.toString()}
                    when {
                        cloudTask!=null->word("本机尚无这段明细","この期間の明細は端末に未保存です")
                        gap.from==start && gap.to==end->if(blocked)word("可对照官方明细逐笔核对，或上传明细截图","公式明細で一件ずつ照合するか、明細の画像をアップロードしてください")
                            else word("本期还没有资料：补截图或确认无交易","この期間の資料がありません。画像を追加するか取引なしを確認")
                        blocked->word("还差 $range 的截图","$range の画像が必要")
                        else->word("还差 $range：补截图或确认无交易","$range の資料待ち。画像を追加するか取引なしを確認")
                    }
                }
                StatementGapReason.PARTIAL->word("$range 只有部分明细，需补全或确认","$range は一部の明細のみ。追加または確認が必要")
                StatementGapReason.ISSUES->word("$range 的资料有疑点","$range の資料に要確認箇所あり")
            }
        }
        else->word("还差 ${gaps.size} 段","${gaps.size} 区間の資料待ち")
    }
    return listOfNotNull(if(pending>0)word("还有 $pending 项待核","未照合 $pending 件")else null,missing).joinToString(" · ")
}

@Composable private fun StatementGap.reasonText()=when(reason) {
    StatementGapReason.NO_FILE->word("尚无资料","資料未提出")
    StatementGapReason.PARTIAL->word("这段只有部分明细，需补全或确认","この区間は一部の明細のみ。追加または確認が必要")
    StatementGapReason.ISSUES->word("资料有疑点","資料に要確認箇所あり")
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
    val dates=periodTitle(p.start,p.end,year)
    val uploadLabel=statementUploadLabel(account.type)
    @Composable fun upload(primary:Boolean,modifier:Modifier=Modifier)=YButton(uploadLabel,{
        onImport(StatementImportSeed(facts.bookId,account.id,"",from=from,to=to,paymentDate=p.paymentDate?.toString(),
            batchId=p.batches.maxByOrNull{it.batch.createdAt}?.batch?.id))
    },modifier.testTag("statement-due-import-$id"),primary=primary)
    ThemeAuditPanel(dates,Modifier.testTag("statement-due-$id"),caption=word("账期统计区间","照合期間の集計"),showRule=false) {
        Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
            if(complete && t.id=="journal")YText(word("核对完成","照合済"),16,Modifier.rotate(-5f)
                .border(2.dp,t.accent,RoundedCornerShape(3.dp)).padding(horizontal=9.dp,vertical=3.dp),bold=true,color=t.accent)
            if(!complete)tasks.forEach{(view,location)->taskLine(view,location)}
            val ready=facts.eligible(facts.mode())
            val showCompletion=p.closed && facts.mode()!=StatementDeclarationMode.MANUAL && p.todos.empty && ready && p.batches.isNotEmpty() &&
                (facts.mode()==StatementDeclarationMode.ALL_LISTED || p.gaps.none{it.reason==StatementGapReason.NO_FILE})
            val summary=if(needsInfo && p.closed)word("云端待补资料，请查看任务中的补充要求。","クラウドで追加資料を求めています。タスクの依頼内容を確認してください。") else if(complete)null else p.summary(year,showCompletion)
            if(p.unfinished && !showCompletion && facts.rows.isNotEmpty()) {
                val checked=facts.rows.count{it.resolved}
                YText(word("本期原件已对上 $checked / ${facts.rows.size} 行","今回の原本明細 照合済み $checked / ${facts.rows.size} 行"),13,color=t.muted)
            }
            val singleGap=p.gaps.singleOrNull()
            val statusGap=singleGap?.takeIf{
                p.unfinished && !showCompletion &&
                    (it.from!=p.start || it.to!=p.end || it.reason==StatementGapReason.PARTIAL)
            }
            if(summary!=null) {
                val text=summary
                if(statusGap==null)YText(text,13,Modifier.testTag("statement-period-status"),color=t.muted)
                else Row(Modifier.fillMaxWidth().testTag("no-activity-gap-${account.id}-${statusGap.from}")
                    .clickable(role=Role.Button){onReview(statusGap.from.toString(),statusGap.to.toString())},
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    YText(text,13,Modifier.weight(1f).testTag("statement-period-status"),color=t.muted)
                    YText("›",16,color=t.accent)
                }
            }
            p.history.filterNot{it.valid}.forEach{status->
                val samePeriod=status.row.from==from && status.row.to==to
                YText(statementDeclarationLabel(status,includeDates=!samePeriod),14,color=t.warm)
                ManualChangeReason(status,s)
                if(!samePeriod)YLink(word("重新核实这段时间","この日付範囲を再確認"),{onReview(status.row.from,status.row.to)})
            }
            if(complete) {
                val manualIds=p.history.manuallyChecked()
                val n=facts.rows.count{it.resolved}
                val extra=facts.postings.count{it.posting.id in manualIds && facts.rows.none{r->r.posting?.postingId==it.posting.id}}
                YText(word("本期已完成","この期間の照合が完了"),19,Modifier.testTag("statement-complete-$id"))
                YText(word("原件 $n 行已对上","原本 $n 行照合済み")+if(extra>0)word(" · 另核账本 $extra 笔","・帳簿 $extra 件を追加確認")else "",14)
                if(p.balanceDifferences.isNotEmpty()) {
                    val n=p.balanceDifferences.size
                    YText(word("余额有 $n 处差异","残高差 $n 件"),14,bold=true,color=t.warm)
                    p.balanceDifferences.forEach{BalanceRow(account,it.reading)}
                }
                val sources=p.batches.filter{it.file.complete && it.file.issues.isEmpty() && it.file.from<=to && it.file.to>=from}
                if(sources.isNotEmpty())YText(word("资料来源","資料の出典"),14,bold=true)
                sources.forEach{
                    val count=facts.rows.count{row->row.key.batchId==it.batch.id}
                    PeriodFact(word("原件 ","原本 ")+shortRange(LocalDate.parse(it.file.from),LocalDate.parse(it.file.to),year),it.file.source,
                        if(count==0)word("本期无明细","この期間の明細なし") else word("本期 $count 笔","この期間 $count 件"))
                }
                p.history.filter{it.valid}.forEach{YText(statementDeclarationLabel(it,includeDates=it.row.from!=from || it.row.to!=to),13)}
                if(tasks.isNotEmpty()) {
                    YText(word("相关云端任务","関連するクラウドタスク"),14,bold=true)
                    if(p.cloudTask!=null && p.originalsCoverWhole)YText(word("本期已由已导入的原件完整覆盖","この期間は取込済みの原本で全期間を確認済みです"),13)
                    tasks.forEach{(view,location)->taskLine(view,location)}
                }
                YButton(if(nextAccount!=null)word("下一账户 · $nextAccount","次の口座 · $nextAccount")else if(previous)word("上一未完成期","前の未完了期間")else if(hasNext)word("下一未完成期","次の未完了期間")else word("返回","戻る"),onDone,Modifier.testTag("statement-period-done"),primary=true)
            }else if(p.status==StatementPeriodStatus.SKIPPED) {
                YButton(word("恢复本期核对","この期間の照合を再開"),onRestore,primary=true)
            }else {
                val component=p.todos.components.firstOrNull()
                val row=p.todos.rows.firstOrNull()
                val post=p.todos.postings.firstOrNull()
                val issue=p.todos.issues.firstOrNull()
                // Even when blocked the checklist explains why and takes the user to the source.
                @Composable fun review(primary:Boolean,modifier:Modifier=Modifier)=YButton(
                    if(!p.closed)word("查看本期清单","照合リストを見る")else if(facts.mode()==StatementDeclarationMode.MANUAL)word("逐笔核对","一件ずつ照合")
                    else if(ready && facts.mode()==StatementDeclarationMode.NO_ACTIVITY)word("确认本期无交易","当期の取引なしを確認")
                    else if(ready)facts.confirmLabel(true)else word("查看本期清单","照合リストを見る"),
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
                when(lead) {
                    "todo"->YButton(word("处理待核项目","未照合の項目を確認"),{
                        when {
                            row!=null->onBatch(row.batchId,row.rowId,null)
                            component!=null->onBatch(component.batchId,component.source.row_id,component.index.takeIf{component.source.row_id==null})
                            post!=null->onPosting(post)
                            issue!=null->onBatch(issue.batchId,null,null)
                        }
                    },Modifier.testTag("statement-period-todo"),primary=true)
                    "cloud","open"->Unit
                    "review"->review(true)
                    else->upload(p.cloudTask==null)
                }
                // A ready "only these rows" confirmation covers the gaps, so they are not listed as work.
                if(p.closed && !showCompletion)for(gap in p.gaps) {
                    if(gap==statusGap || gap.from==p.start && gap.to==p.end && gap.reason!=StatementGapReason.PARTIAL)continue
                    Row(Modifier.fillMaxWidth().testTag("no-activity-gap-${account.id}-${gap.from}")
                        .clickable(role=Role.Button){onReview(gap.from.toString(),gap.to.toString())},
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)){PeriodFact(shortRange(gap.from,gap.to,year),gap.reasonText())}
                        YText("›",16,color=t.accent)
                    }
                }
                for((batch,issues) in facts.issues.groupBy{it.batchId}) {
                    val file=p.batches.first{it.batch.id==batch}.file
                    issues.forEach{YText(it.text,13,color=t.warm)}
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        YText(file.source,12,Modifier.weight(1f),color=t.muted)
                        YButton(word("处理疑点","疑問点を確認"),{onBatch(batch,null,null)},inline=true)
                    }
                }
                if(lead=="todo" || lead=="open") {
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
            if(p.cardDues.isNotEmpty() || p.cardRequest!=null)YText(word("本期应付","当期の請求額"),14,bold=true)
            p.cardDues.forEach{gap->
                BalanceRow(account,gap.reading,showTitle=false)
                val batch=gap.batchId
                val file=p.batches.find{it.batch.id==batch}?.file
                val info=file?.statement_info
                if(batch!=null&&info?.scope=="whole_period"){
                    val saved=p.cardRequest?.takeIf{it.sourceBatchId==batch}
                    val noMonth=file.closingMonth(s.cardRules)==null && saved==null
                    if(gap.reading.ledger==null)YText(when{
                        noMonth->word("缺原件账期月份","原本の締め月が不明")
                        info.payment_date==null->word("缺扣款日","引落日が不明")
                        (saved?.basis?:info.amount_basis) in setOf(null,"unknown")->word("缺金额口径","金額の基準が不明")
                        info.status!="confirmed"->word("原件金额未确定","原本の金額が未確定")
                        facts.components.any{!it.resolved}||info.components_complete!=true->word("组成未核","内訳が未照合")
                        else->word("账单未确认","請求が未確定")
                    },13,color=t.warm)
                    YLink(if(noMonth)word("选择账期","照合期間を選択")else word("核对本期应付","今回の請求を確認"),{onRequest(batch)},Modifier.testTag("period-request-$batch"))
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
    var expanded by remember(from,to){mutableStateOf(false)}
    val requester=remember{BringIntoViewRequester()}
    if(focusPosting!=null&&manual)LaunchedEffect(focusPosting){withFrameNanos{};requester.bringIntoView()}

    var confirming by remember(facts){mutableStateOf(false)}
    fun submit() {
        if(submitting)return
        submitting=true
        val seen=facts
        var result:StatementDeclarationResult?=null
        vm.execute(onSuccess={
            when(val saved=requireNotNull(result)){
                is StatementDeclarationResult.Saved->{vm.haptic(Haptic.Done);onSaved()}
                is StatementDeclarationResult.Review->{facts=saved.current;changed=true;confirming=false}
            }
        },onComplete={submitting=false}){result=vm.repository.confirmStatementDeclaration(seen.bookId,accountId,from,to,mode,seen,checkedMembers)}
    }
    if(confirming) {
        YSheet(if(whole)word("确认本期清单","期間の明細を確定") else word("确认这段时间的清单","この日付範囲の明細を確定"),{if(!submitting)confirming=false},showCaption=false) {
            ThemeAuditPanel(account.name,showCaption=false,showRule=false) {
                YText(rangeText(from,to),16,bold=true)
                YText(word("已对照官方明细核对 ${members.size} 笔。请确认${account.name}在这段时间没有其他交易。",
                    "公式明細と ${members.size} 件を照合しました。この期間に${account.name}のほかの取引がないことを確認してください。"),14)
            }
            YButton(facts.confirmLabel(whole),::submit,Modifier.testTag("manual-period-confirm"),primary=true,enabled=!busy && !submitting)
        }
        return
    }
    YSheet(if(manual)word("对照${account.name}官方明细逐笔核对","${account.name}の公式明細と一件ずつ照合")else word("核实区间清单","期間の明細を確認"),{if(!busy && !submitting)onClose()},showCaption=false) {
        ThemeAuditPanel(account.name,Modifier.testTag("statement-declaration-sheet"),showCaption=false,showRule=false) {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                YText(periodTitle(LocalDate.parse(from),LocalDate.parse(to),LocalDate.now(vm.repository.clock).year),16,bold=true)
                facts.previous?.let{old->YText(word("这次确认将替换同一起日的区间","今回の確認で同じ開始日の確認を置き換えます")+
                    " · "+rangeText(old.from,old.to),13,color=LocalYohaku.current.warm)}
                if(changed)YText(word("资料已变化，请再核对以下清单。","資料が変わりました。以下の明細を再確認してください。"),13,color=LocalYohaku.current.warm)
                val sources=facts.sourceTimes.keys.mapNotNull(files::get).distinct()
                evidence.reviews.filter{it.batch.id in facts.sourceTimes}.forEach{review->
                    val info=review.file.statement_info
                    val total=info?.total
                    if(info?.scope=="whole_period" && total!=null){
                        YText(word("原件整期应付","原本の今回請求額")+" "+receiptCurrencyText(total.amount,total.currency),14,bold=true)
                        YText(word("本清单核对的是这段时间的交易，不与整期金额相减","この一覧は期間内の取引の照合で、請求額とは差し引きしません"),12,color=LocalYohaku.current.muted)
                    }
                }
                val importedCount=facts.rows.count{it.resolved}
                if(!manual || facts.rows.isNotEmpty())YText(word("已核原件 $importedCount 行","照合済み原本 $importedCount 行"),15,bold=true)
                facts.rows.filter{!manual||it.posting==null}.sortedBy{it.source.date}.forEach{item->
                    val row=item.source
                    val amount=(if(row.direction=="out")"−" else "+")+receiptCurrencyText(row.settlement.amount,row.settlement.currency)
                    PeriodFact(row.date,row.summary,amount)
                    val reference=listOfNotNull(files[item.key.batchId]?.takeIf{sources.size>1},row.source_ref).joinToString(" · ")
                    if(reference.isNotBlank())YText(reference,12,color=LocalYohaku.current.muted)
                    item.posting?.let{post->
                        val date=if(account.type=="CREDIT")post.occurredDate else post.postedDate
                        if(date!=row.date || post.amount.toBigDecimal().compareTo(row.settlement.amount.toBigDecimal())!=0)
                            YText(word("对应账目","対応記録")+" · "+date+" · "+receiptCurrencyText(post.amount,post.currency),12)
                    }
                    if(!item.resolved)YButton(word("核对这笔","この明細を照合"),{onBatch(item.key.batchId,item.key.rowId,null)})
                }
                facts.components.filter{!manual||!it.resolved||it.source.row_id==null}.forEach{part->
                    val amount=part.source.amount ?: part.link?.suppliedAmount
                    PeriodFact(rangeText(part.dates.start,part.dates.endInclusive),componentLabel(part.source.kind)+
                        part.source.source_ref?.let{" · "+it}.orEmpty(),amount?.let{receiptCurrencyText(it.amount,it.currency)})
                    val parent=facts.rows.find{it.key.batchId==part.batchId && it.key.rowId==part.source.row_id}
                    val reference=listOfNotNull(files[part.batchId]?.takeIf{sources.size>1},parent?.source?.summary).joinToString(" · ")
                    if(reference.isNotBlank())YText(reference,12,color=LocalYohaku.current.muted)
                    if(!part.resolved)YButton(word("核实这项组成","この内訳を確認"),{onBatch(part.batchId,null,part.index)})
                }
                if(manual && checkedMembers.size<members.size)YLink(word("全部标为已对上","すべて照合済みにする"),{members.filterNot{it in checkedMembers}.forEach{onCheck(keys.getValue(it),true)}},Modifier.testTag("manual-check-all"))
                if(manual)YText(word("账本已勾选 ${checkedMembers.size} / ${members.size} 笔","帳簿のチェック済み ${checkedMembers.size} / ${members.size} 件"),16,bold=true)
                @Composable fun postingRow(post:DeclarationPosting){
                    val event=snapshot.visibleById[post.posting.eventId]
                    val label=if(post.carriedTo!=null)word("已顺延到本期，待原件确认","今期へ繰越・原本で確認待ち")else if(post.posting.confirmed)word("缺少对应原件","対応する原本なし")else word("账目尚未确认","記録が未確定")
                    val money=Money(Currency.valueOf(post.posting.currency),post.posting.deltaMinor)
                    val sign=if((post.posting.deltaMinor>0)==(account.type=="CREDIT"))"−" else "+"
                    val name=event?.let{it.merchant.ifBlank{it.note}.ifBlank{entryKindName(EntryKind.valueOf(it.kind))}}.orEmpty()
                    if(!manual)PeriodFact(post.date,"$label · $name",
                        sign+receiptCurrencyText(money.decimal.abs().toPlainString(),post.posting.currency))
                    if(manual){
                        val member=post.member()
                        val original=facts.rows.find{it.posting?.postingId==member.postingId}
                        val file=original?.let{r->evidence.reviews.first{it.batch.id==r.key.batchId}.file}
                        val modifier=if(member.postingId==focusPosting)Modifier.bringIntoViewRequester(requester).background(LocalYohaku.current.soft)else Modifier
                        if(file!=null)YText(rowFacts(file,original.source),12,color=LocalYohaku.current.muted)
                        YText(post.date+" · "+name+" · "+sign+receiptCurrencyText(money.decimal.abs().toPlainString(),post.posting.currency),13,modifier,bold=true)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                        YToggle(if(member in checkedMembers)word("✓ 我已核实","✓ 確認済み")else word("待我核实","未確認"),member in checkedMembers,{onCheck(keys.getValue(member),it)},
                            Modifier.weight(1f).testTag("manual-check-"+member.postingId))
                        YLink(word("编辑","編集"),{onEdit(post)},Modifier.testTag("manual-edit-"+member.postingId))}
                    }else if(event!=null)YButton(word("查看对应账目","対応記録を見る"),{onPosting(post)})
                }
                if(manual){
                    if(matched.isNotEmpty()){
                        val n=matched.size
                        val suffix=if(matched.all{it.member() in checkedMembers})word("（已勾选）","（チェック済み）")else ""
                        YLink(word("已与原件对上 · $n 笔","原本と照合済み・$n 件")+suffix+if(expanded)" ▴"else" ▾",{expanded=!expanded},Modifier.testTag("manual-matched"))
                        if(expanded)matched.sortedBy{it.date}.forEach{postingRow(it)}
                    }
                    if(unmatched.isNotEmpty()){
                        val left=unmatched.count{it.member() !in checkedMembers}
                        val label=if(left==unmatched.size)word("待对照官方明细 · $left 笔","公式明細で確認・$left 件")
                            else if(left==0)word("已对照官方明细 · ${unmatched.size} 笔","公式明細で確認済み・${unmatched.size} 件")else word("对照官方明细 · 还需核实 $left 笔","公式明細で確認・残り $left 件")
                        YText(label,15,Modifier.testTag("manual-pending"),bold=true)
                        unmatched.sortedBy{it.date}.forEach{postingRow(it)}
                    }
                }else facts.conflicts.forEach{postingRow(it)}
                for(issue in facts.issues){
                    YText(issue.text,13,color=LocalYohaku.current.warm)
                    YButton(word("处理资料疑点","資料の疑問点を確認"),{onBatch(issue.batchId,null,null)})
                }
                if(facts.rows.isEmpty())GapBalanceEvidence(evidence.reviews.filter{it.file.account_id==accountId}.map{it.file},
                    LocalDate.parse(from),LocalDate.parse(to))
            }
        }
        if(onAdd!=null) {
            var adding by remember{mutableStateOf(false)}
            YLink(word("官方明细有、账本没有 · 补记","公式明細にだけある取引を記録"),{adding=!adding},Modifier.testTag("manual-add"))
            if(adding)YActionRow {
                YButton(word("补记支出","支出を記録"),{onAdd(EntryKind.EXPENSE)},Modifier.testTag("manual-add-expense"),inline=true)
                if(account.type=="BANK")YButton(word("补记收入","収入を記録"),{onAdd(EntryKind.INCOME)},inline=true)
            }
        }
        val ready=facts.eligible(mode) && (!manual || checkedMembers.size==members.size)
        if(!ready)YText(if(manual && facts.eligible(mode))word("请先勾选每笔已对上的账目。","一致した記録すべてにチェックしてください。")
            else word("请先处理上述未核项目。","上記の未解決項目を先に確認してください。"),14,Modifier.testTag("no-activity-conflicts"))
        YButton(if(manual && whole)word("核实本期清单","期間の明細を確認") else if(manual)word("确认这段时间的清单","この日付範囲の明細を確定") else facts.confirmLabel(whole),
            {if(manual)confirming=true else submit()},Modifier.testTag("no-activity-confirm"),primary=true,enabled=!submitting && !busy && ready)
    }
}

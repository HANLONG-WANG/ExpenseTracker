package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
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
import com.yohaku.expensetracker.data.db.AccountEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate

private fun StatementDeclarationEvaluation.mode()=if(rows.isEmpty() && components.isEmpty())
    StatementDeclarationMode.NO_ACTIVITY else StatementDeclarationMode.ALL_LISTED

@Composable private fun StatementDeclarationEvaluation.confirmLabel(whole:Boolean):String {
    val n=rows.size
    return when {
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
    if(status==StatementPeriodStatus.SKIPPED)return word("已跳过本期","この期間はスキップ済み")
    val pending=todos.rows.size+todos.components.size+todos.postings.size+todos.issues.size
    val rowCount=evaluation.rows.size
    if(showCompletion) {
        return if(rowCount>0)word("${rowCount} 笔都已对上，确认后本期完成","${rowCount} 件すべて照合済み。確認で完了")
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
                    val blocked=evaluation.conflicts.any{it.date in gap.from.toString()..gap.to.toString()}
                    when {
                        gap.from==start && gap.to==end->if(blocked)word("本期还没有资料，请补截图","この期間の資料がありません。画像を追加してください")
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

@Composable internal fun StatementPeriodCard(account:AccountEntity,p:StatementDuePeriod,hasNext:Boolean,year:Int,showAccount:Boolean,
    onReview:(String,String)->Unit,onBatch:(String,String?,Int?)->Unit,onPosting:(DeclarationPosting)->Unit,
    onImport:(StatementImportSeed)->Unit,onSkip:()->Unit,onRestore:()->Unit,onDisable:(()->Unit)?,onDone:()->Unit,onHistory:(()->Unit)?=null) {
    val facts=p.evaluation
    val from=facts.from
    val to=facts.to
    val id="${account.id}-$to"
    val t=LocalYohaku.current
    val complete=p.status==StatementPeriodStatus.COMPLETE
    val dates=periodTitle(p.start,p.end,year)
    val title=if(complete && t.id=="objects")word("已核对","照合済み")+" · "+dates else dates
    @Composable fun upload(primary:Boolean,modifier:Modifier=Modifier)=YButton(statementUploadLabel(),{
        onImport(StatementImportSeed(facts.bookId,account.id,"",from=from,to=to,paymentDate=p.paymentDate?.toString(),
            batchId=p.batches.maxByOrNull{it.batch.createdAt}?.batch?.id))
    },modifier.testTag("statement-due-import-$id"),primary=primary)
    ThemeAuditPanel(title,Modifier.testTag("statement-due-$id")) {
        Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
            if(complete && t.id=="journal")YText(word("核对完成","照合済"),16,Modifier.rotate(-5f)
                .border(2.dp,t.accent,RoundedCornerShape(3.dp)).padding(horizontal=9.dp,vertical=3.dp),bold=true,color=t.accent)
            val ready=facts.eligible(facts.mode())
            val showCompletion=p.todos.empty && ready && p.batches.isNotEmpty() &&
                (facts.mode()==StatementDeclarationMode.ALL_LISTED || p.gaps.none{it.reason==StatementGapReason.NO_FILE})
            val summary=if(complete)null else p.summary(year,showCompletion)
            val singleGap=p.gaps.singleOrNull()
            val statusGap=singleGap?.takeIf{
                p.unfinished && !showCompletion &&
                    (it.from!=p.start || it.to!=p.end || it.reason==StatementGapReason.PARTIAL)
            }
            if(showAccount || summary!=null) {
                val text=listOfNotNull(if(showAccount)account.name else null,summary).joinToString(" · ")
                if(statusGap==null)YText(text,13,Modifier.testTag("statement-period-status"),color=t.muted)
                else Row(Modifier.fillMaxWidth().testTag("no-activity-gap-${account.id}-${statusGap.from}")
                    .clickable(role=Role.Button){onReview(statusGap.from.toString(),statusGap.to.toString())},
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    YText(text,13,Modifier.weight(1f).testTag("statement-period-status"),color=t.muted)
                    YText("›",16,color=t.accent)
                }
            }
            if(complete) {
                val n=facts.rows.count{it.resolved}
                YText(word("已核 $n 笔","照合済み $n 件"),19,Modifier.testTag("statement-complete-$id"))
                val sources=p.batches.filter{it.file.complete && it.file.issues.isEmpty() && it.file.from<=to && it.file.to>=from}
                if(sources.isNotEmpty())YText(word("覆盖来源","期間を裏付ける資料"),14,bold=true)
                sources.forEach{
                    PeriodFact(shortRange(LocalDate.parse(maxOf(from,it.file.from)),LocalDate.parse(minOf(to,it.file.to)),year),it.file.source)
                }
                p.history.filter{it.valid}.forEach{YText(statementDeclarationLabel(it,includeDates=it.row.from!=from || it.row.to!=to),13)}
                YButton(if(hasNext)word("下一期","次の期間")else word("返回","戻る"),onDone,Modifier.testTag("statement-period-done"),primary=true)
            }else if(p.status==StatementPeriodStatus.SKIPPED) {
                YButton(word("恢复本期核对","この期間の照合を再開"),onRestore,primary=true)
            }else {
                val component=p.todos.components.firstOrNull()
                val row=p.todos.rows.firstOrNull()
                val post=p.todos.postings.firstOrNull()
                val issue=p.todos.issues.firstOrNull()
                // Even when blocked the checklist explains why and takes the user to the source.
                @Composable fun review(primary:Boolean,modifier:Modifier=Modifier)=YButton(
                    if(ready && facts.mode()==StatementDeclarationMode.NO_ACTIVITY)word("确认本期无交易","当期の取引なしを確認")
                    else if(ready)facts.confirmLabel(true)else word("查看本期清单","照合リストを見る"),
                    {onReview(from,to)},modifier.testTag("statement-period-review"),primary=primary)
                // One primary for the next step: open todos, then a ready confirmation, then missing material.
                val lead=when {
                    !p.todos.empty->"todo"
                    showCompletion->"review"
                    p.gaps.isNotEmpty()->"import"
                    else->"review"
                }
                when(lead) {
                    "todo"->YButton(word("处理待核项目","未照合の項目を確認"),{
                        when {
                            component!=null->onBatch(component.batchId,null,component.index)
                            row!=null->onBatch(row.batchId,row.rowId,null)
                            post!=null->onPosting(post)
                            issue!=null->onBatch(issue.batchId,null,null)
                        }
                    },Modifier.testTag("statement-period-todo"),primary=true)
                    "review"->review(true)
                    else->upload(true)
                }
                // A ready "only these rows" confirmation covers the gaps, so they are not listed as work.
                if(!showCompletion)for(gap in p.gaps) {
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
                p.history.filterNot{it.valid}.forEach{status->
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        YText(statementDeclarationLabel(status),13,Modifier.weight(1f))
                        YButton(word("重新核实","再確認"),{onReview(status.row.from,status.row.to)},inline=true)
                    }
                }
                if(lead=="todo") {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        // Allow room for the longer Japanese labels at the current font scale.
                        val scale=androidx.compose.ui.platform.LocalDensity.current.fontScale
                        val minButton=26.dp+(if(t.id=="journal")13.dp else 12.dp)*statementUploadLabel().length*scale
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
                }else if(lead=="review")upload(false,Modifier.fillMaxWidth())
                else review(false,Modifier.fillMaxWidth())
                YActionRow {
                    YLink(word("本期不核对","今期はスキップ"),onSkip,Modifier.testTag("statement-due-skip-$id"))
                    onDisable?.let{YLink(word("关闭此户提醒","口座通知をオフ"),it,Modifier.testTag("statement-due-disable-$id"))}
                    onHistory?.let{YLink(word("核对历史","照合履歴"),it,Modifier.testTag("statement-due-history"))}
                }
            }
            if(complete)onHistory?.let{YLink(word("核对历史","照合履歴"),it,Modifier.testTag("statement-due-history"))}
            if(p.balanceDifferences.isNotEmpty())YText(word("余额差","残高差"),14,bold=true)
            p.balanceDifferences.forEach{BalanceRow(account,it.reading)}
            if(p.cardDues.isNotEmpty() || p.cardRequest!=null)YText(word("本期应付","当期の請求額"),14,bold=true)
            p.cardDues.forEach{BalanceRow(account,it.reading)}
            p.cardRequest?.let{PeriodFact(it.paymentDate,word("还款请求","支払請求"),financialAmount(Currency.valueOf(it.currency),it.amountMinor))}
        }
    }
}

@Composable internal fun StatementDeclarationConfirmSheet(evidence:StatementEvidence,vm:AppViewModel,accountId:String,
    from:String,to:String,onClose:()->Unit,onBatch:(String,String?,Int?)->Unit,onPosting:(DeclarationPosting)->Unit,
    whole:Boolean=true) {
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
    YSheet(word("核实区间清单","期間の明細を確認"),{if(!busy && !submitting)onClose()}) {
        ThemeAuditPanel(account.name,Modifier.testTag("statement-declaration-sheet")) {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                YText(periodTitle(LocalDate.parse(from),LocalDate.parse(to),LocalDate.now(vm.repository.clock).year),16,bold=true)
                facts.previous?.let{old->YText(word("这次确认将替换同一起日的区间","今回の確認で同じ開始日の確認を置き換えます")+
                    " · "+rangeText(old.from,old.to),13,color=LocalYohaku.current.warm)}
                if(changed)YText(word("资料已变化，请再核对以下清单。","資料が変わりました。以下の明細を再確認してください。"),13,color=LocalYohaku.current.warm)
                val sources=facts.sourceTimes.keys.mapNotNull(files::get).distinct()
                sources.singleOrNull()?.let{YText(it,13,color=LocalYohaku.current.muted)}
                val checked=facts.rows.count{it.resolved}
                YText(word("已核明细 $checked 笔","照合済み明細 $checked 件"),15,bold=true)
                facts.rows.sortedBy{it.source.date}.forEach{item->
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
                facts.components.forEach{part->
                    val amount=part.source.amount ?: part.link?.suppliedAmount
                    PeriodFact(rangeText(part.dates.start,part.dates.endInclusive),componentLabel(part.source.kind)+
                        part.source.source_ref?.let{" · "+it}.orEmpty(),amount?.let{receiptCurrencyText(it.amount,it.currency)})
                    val parent=facts.rows.find{it.key.batchId==part.batchId && it.key.rowId==part.source.row_id}
                    val reference=listOfNotNull(files[part.batchId]?.takeIf{sources.size>1},parent?.source?.summary).joinToString(" · ")
                    if(reference.isNotBlank())YText(reference,12,color=LocalYohaku.current.muted)
                    if(!part.resolved)YButton(word("核实这项组成","この内訳を確認"),{onBatch(part.batchId,null,part.index)})
                }
                facts.conflicts.forEach{post->
                    val event=snapshot.visibleById[post.posting.eventId]
                    val label=if(post.posting.confirmed)word("缺少对应原件","対応する原本なし")else word("账目尚未确认","記録が未確定")
                    val money=Money(Currency.valueOf(post.posting.currency),post.posting.deltaMinor)
                    val sign=if((post.posting.deltaMinor>0)==(account.type=="CREDIT"))"−" else "+"
                    PeriodFact(post.date,label+" · "+event?.let{it.merchant.ifBlank{it.note}}.orEmpty(),
                        sign+receiptCurrencyText(money.decimal.abs().toPlainString(),post.posting.currency))
                    if(event!=null)YButton(word("查看对应账目","対応記録を見る"),{onPosting(post)})
                }
                for(issue in facts.issues){
                    YText(issue.text,13,color=LocalYohaku.current.warm)
                    YButton(word("处理资料疑点","資料の疑問点を確認"),{onBatch(issue.batchId,null,null)})
                }
                if(facts.rows.isEmpty())GapBalanceEvidence(evidence.reviews.filter{it.file.account_id==accountId}.map{it.file},
                    LocalDate.parse(from),LocalDate.parse(to))
            }
        }
        val mode=facts.mode()
        if(!facts.eligible(mode))YText(word("请先处理上述未核项目。","上記の未解決項目を先に確認してください。"),14,Modifier.testTag("no-activity-conflicts"))
        YButton(facts.confirmLabel(whole),{
            if(submitting)return@YButton
            submitting=true
            val seen=facts
            var result:StatementDeclarationResult?=null
            vm.execute(onSuccess={
                when(val saved=requireNotNull(result)){
                    is StatementDeclarationResult.Saved->{vm.haptic(Haptic.Done);onClose()}
                    is StatementDeclarationResult.Review->{facts=saved.current;changed=true}
                }
            },onComplete={submitting=false}){result=vm.repository.confirmStatementDeclaration(seen.bookId,accountId,from,to,mode,seen)}
        },Modifier.testTag("no-activity-confirm"),primary=true,enabled=!submitting && !busy && facts.eligible(mode))
    }
}

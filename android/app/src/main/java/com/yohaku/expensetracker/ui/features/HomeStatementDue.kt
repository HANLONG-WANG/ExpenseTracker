package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.StatementReviewSkipEntity
import com.yohaku.expensetracker.data.files.StatementFile
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.YearMonth
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Home line for closed bank/card periods still waiting for a statement and access to skip and no-activity history. */
@Composable internal fun HomeStatementDue(s:BookSnapshot,vm:AppViewModel,today:LocalDate) {
    val current=statementEvidence() ?: return
    val reminders by remember(current,today){
        vm.repository.db.fileWorkflowDao().reviewSkips(s.book.id)
            .map{skips->Triple(current,skips,current.homeStatementPeriods(today,skips))}.flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(null)
    val (evidence,skips,due)=reminders ?: return
    val statuses=evidence.statuses
    var open by rememberSaveable(s.book.id){mutableStateOf(false)}
    val accounts=evidence.snapshot.accounts.associateBy { it.id }
    val history=remember(skips,accounts){skips.filter { it.accountId in accounts }.sortedByDescending { it.periodEnd }}
    if(due.isEmpty() && history.isEmpty() && statuses.isEmpty()) {
        LaunchedEffect(Unit){open=false}
        return
    }
    fun name(id:String)=accounts.getValue(id).name
    @Composable fun label(p:StatementDuePeriod):String {
        val m=YearMonth.from(p.end)
        return (if(m.year==today.year)"${m.monthValue}月" else "${m.year}年${m.monthValue}月")+
            if(p.card)word("账单","請求分")else word("流水","明細")
    }
    val parts=due.take(2).map{name(it.accountId)+" "+label(it)}
    val historyTitle=word("已跳过与已确认","スキップ・確認の履歴")
    val summary=if(due.isEmpty()) historyTitle else parts.joinToString("、")+" · "+
        word("共 ${due.size} 期可核对","照合できる期間 ${due.size} 件")
    HomeStatementDueLine(summary){open=true}
    if(!open)return
    var showingHistory by rememberSaveable(s.book.id){mutableStateOf(due.isEmpty())}
    var action by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedKey by rememberSaveable { mutableStateOf("") }
    var gapStart by rememberSaveable { mutableStateOf("") }
    val selected=due.find{"${it.accountId}-${it.end}"==selectedKey}
    var periodLimit by rememberSaveable { mutableIntStateOf(12) }
    val listScroll=rememberScrollState()
    val busy by vm.busy.collectAsStateWithLifecycle()
    if(showingHistory) {
        YSheet(historyTitle,{if(due.isEmpty())open=false else showingHistory=false}) {
            if(history.isNotEmpty())YText(word("已跳过的账期","スキップした期間"),14)
            history.forEach { item ->
                ThemeAuditPanel(name(item.accountId)) {
                    RecordFacts(listOf(word("账期截止日","期間終了日") to item.periodEnd),audit=true)
                }
            }
            if(statuses.isNotEmpty())YText(word("区间确认","期間の確認"),14)
            statuses.forEach { status ->
                val row=status.row
                ThemeAuditPanel(accounts[row.accountId]?.name?:row.accountId) {
                    YText(statementDeclarationLabel(status),14)
                    RecordFacts(listOf(word("确认时间","確認日時") to Instant.ofEpochMilli(row.confirmedAt)
                        .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))),audit=true)
                    YLink(word("撤销确认","確認を取り消す"),{
                        vm.execute { vm.repository.db.fileWorkflowDao().deleteNoActivity(row.bookId,row.accountId,row.from) }
                    },Modifier.testTag("no-activity-revoke-${row.accountId}-${row.from}"))
                }
            }
            if(history.isEmpty()&&statuses.isEmpty())YText(word("暂无历史记录。","履歴はありません。"),14)
        }
    } else if(action=="gap" && selected!=null) {
        val gap=selected.gaps.find{it.from.toString()==gapStart}
        if(gap==null) LaunchedEffect(Unit){action=null}
        else {
            val (from,to)=gap
            val facts=evidence.evaluateStatementDeclaration(selected.accountId,from.toString(),to.toString())
            val eligible=facts.eligible(StatementDeclarationMode.NO_ACTIVITY)
            YSheet(word("确认这几天无交易？","この期間に取引はありませんか？"),{if(!busy)action=null}) {
                ThemeAuditPanel(name(selected.accountId)) {
                    RecordFacts(listOf(word("日期范围","対象期間") to rangeText(from.toString(),to.toString())),audit=true)
                    GapBalanceEvidence(evidence.reviews.map{it.file}.filter{it.account_id==selected.accountId},from,to)
                    if(!eligible)YText(word("这几天有记账或流水证据需要核对","この期間の記録または明細を照合してください"),14,Modifier.testTag("no-activity-conflicts"))
                    facts.postings.forEach { fact ->
                        val post=fact.posting
                        val event=evidence.snapshot.visibleById.getValue(post.eventId)
                        val summary=listOf(event.merchant,event.note).filter{it.isNotBlank()}.joinToString(" · ")
                            .ifEmpty{entryKindName(com.yohaku.expensetracker.domain.model.EntryKind.valueOf(event.kind))}
                        val amount=receiptCurrencyText(Money(Currency.valueOf(post.currency),post.deltaMinor).decimal.abs().toPlainString(),post.currency)
                        YText("${fact.date} · $summary · "+(if((post.deltaMinor>0)==selected.card)"−" else "+")+amount,12)
                    }
                }
                YActionRow {
                    if(eligible)YButton(word("确认无交易","取引なしと確認"),{
                        vm.execute(onSuccess={vm.haptic(Haptic.Done);action=null}) {
                            require(vm.repository.confirmNoActivity(s.book.id,selected.accountId,from.toString(),to.toString(),facts) is StatementDeclarationResult.Saved){
                                "区间证据已变化，请重新核对 / 期間の根拠が変わりました。再確認してください"
                            }
                        }
                    },Modifier.testTag("no-activity-confirm"),primary=true,enabled=!busy)
                    YLink(word("取消","キャンセル"),{action=null})
                }
            }
        }
    } else if(action!=null && selected!=null) {
        val skip=action=="skip"
        val title=if(skip)word("跳过本期核对？","この期間をスキップしますか？") else word("关闭此户提醒？","この口座の通知をオフにしますか？")
        YSheet(title,{if(!busy)action=null}) {
            ThemeAuditPanel(name(selected.accountId)) {
                if(skip) RecordFacts(listOf(label(selected) to "${selected.start} — ${selected.end}"),audit=true)
                YText(if(skip)word("跳过后可在历史中查看本期。","スキップ後は履歴で確認できます。")
                    else word("此账户的所有账期将停止提醒，可在账户编辑中重新开启。","この口座の全期間の通知を停止します。口座の編集で再開できます。"),14)
            }
            YActionRow {
                YButton(if(skip)word("确认跳过","スキップする") else word("确认关闭","通知をオフにする"),{
                    vm.execute(onSuccess={vm.haptic(Haptic.Done);action=null}){
                        if(skip) vm.repository.db.fileWorkflowDao().putReviewSkips(listOf(StatementReviewSkipEntity(s.book.id,selected.accountId,selected.end.toString(),System.currentTimeMillis())))
                        else vm.repository.dao.setStatementReminder(s.book.id,selected.accountId,false)
                    }
                },Modifier.testTag("statement-due-confirm"),primary=true,enabled=!busy)
                YLink(word("取消","キャンセル"),{action=null},Modifier.testTag("statement-due-cancel"))
            }
        }
    } else YSheet(word("可以核对的流水","照合できる明細"),{open=false},scrollState=listScroll) {
        YLink(historyTitle+" (${history.size+statuses.size})",{showingHistory=true},Modifier.testTag("statement-due-history"))
        if(due.isEmpty())YText(word("目前没有待核对的账期。","現在、照合待ちの期間はありません。"),14)
        due.take(periodLimit).forEach{p->
            val id=p.accountId
            val periodKey="$id-${p.end}"
            val relevant=p.batches
            val prior=relevant.maxByOrNull{it.batch.createdAt}
            val gaps=p.gaps.joinToString("、"){"${it.from} — ${it.to}"}
            val absent=p.gaps.filter{it.reason==StatementGapReason.NO_FILE}.joinToString("、"){"${it.from} — ${it.to}"}
            val question=if(prior==null || gaps.isEmpty())word("核对本期流水","この期間の明細を照合")else listOfNotNull(
                if(absent.isNotEmpty()&&absent!=gaps)word("尚无资料：","資料未提出：")+absent else null,
                word("待补区间：","補完が必要な期間：")+gaps).joinToString("\n")
            ThemeAuditPanel(name(id),Modifier.testTag("statement-due-$periodKey")) {
                RecordFacts(listOf(label(p) to "${p.start} — ${p.end}"),audit=true)
                prior?.file?.let{file->YText(word("已提供资料","届いている資料")+" · ${file.from} — ${file.to}",12)}
                if(prior!=null)YText(question,12,Modifier.testTag("statement-due-missing-$periodKey"))
                p.history.filterNot{it.valid}.forEach {
                    YText(statementDeclarationLabel(it),12)
                }
                // Only a complete, issue-free statement beside the gap makes "no activity" a narrow claim;
                // an incomplete file still needs its missing pages.
                if(relevant.any{it.file.complete&&it.file.issues.isEmpty()})p.gaps.forEach { (from,to) ->
                    YLink(rangeText(from.toString(),to.toString())+" · "+word("确认这几天无交易","この期間の取引なしを確認"),{
                        selectedKey=periodKey;gapStart=from.toString();action="gap"
                    },Modifier.testTag("no-activity-gap-$id-$from"))
                }
                // The primary action keeps its own line; Japanese labels are too long to share it with two links.
                YButton(word("选截图核对","画像を選んで照合"),{
                    open=false
                    vm.statementImportSeed.value=StatementImportSeed(s.book.id,id,question,from=p.start.toString(),to=p.end.toString(),
                        paymentDate=p.paymentDate?.toString(),batchId=prior?.batch?.id)
                },Modifier.fillMaxWidth().padding(vertical=12.dp).testTag("statement-due-import-$periodKey"),primary=true)
                YActionRow {
                    YLink(word("本期不核对","今回は照合しない"),{
                        selectedKey=periodKey;action="skip"
                    },Modifier.testTag("statement-due-skip-$periodKey"))
                    YLink(word("关闭此户提醒","この口座の通知をオフ"),{
                        selectedKey=periodKey;action="disable"
                    },Modifier.testTag("statement-due-disable-$periodKey"))
                }
            }
        }
        if(due.size>periodLimit)YLink(word("查看更多账期","さらに期間を表示"),{periodLimit+=12})
    }
}

private fun rangeText(from:String,to:String)=if(from==to)from else "$from — $to"

@Composable internal fun statementDeclarationLabel(status:StatementDeclarationStatus):String {
    val dates=rangeText(status.row.from,status.row.to)
    val n=status.evaluation.rows.size
    return when {
        !status.valid -> word("$dates 确认证据已变化，需重新核对","$dates 確認の根拠が変わりました。要再照合")
        n>0 || status.evaluation.components.isNotEmpty() -> word("$dates 已确认所列明细齐全","$dates 記載明細が揃っていることを確認済み")
        else -> word("$dates 已确认无交易","$dates 取引なしを確認済み")
    }
}

@Composable private fun GapBalanceEvidence(files:List<StatementFile>,from:LocalDate,to:LocalDate) {
    val closings=files.mapNotNull{it.closing_balance}.filter{it.date==from.minusDays(1).toString()}
    val openings=files.mapNotNull{it.opening_balance}.filter{it.date==to.plusDays(1).toString()}
    for(end in closings.distinctBy{it.balance})for(start in openings.distinctBy{it.balance}) {
        if(end.balance.currency!=start.balance.currency)continue
        val currency=end.balance.currency
        val diff=start.balance.amount.toBigDecimal()-end.balance.amount.toBigDecimal()
        val before=end.date+word(" 日终 "," 日末 ")+receiptCurrencyText(end.balance.amount,currency)
        val after=start.date+word(" 交易前 "," 取引前 ")+receiptCurrencyText(start.balance.amount,currency)
        YText(if(diff.signum()==0)word("余额前后衔接：","前後の残高が一致：")+before+" ＝ "+after
            else before+" → "+after+word("，差额 ", "、差額 ")+receiptCurrencyText(diff.toPlainString(),currency),12)
    }
}

@Composable private fun HomeStatementDueLine(text:String,onOpen:()->Unit) {
    val t=LocalYohaku.current
    val base=Modifier.fillMaxWidth().testTag("home-statement-due").clickable(role=Role.Button,onClick=onOpen)
    when(t.id) {
        // Magazine: an editorial kicker between hairlines.
        "magazine"->Row(base.drawBehind{
            drawLine(t.line,Offset(0f,0f),Offset(size.width,0f),1.dp.toPx());drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
        }.padding(vertical=13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            YText("RECONCILE",8,color=t.muted,letterSpacing=1.4f,lineHeightMultiplier=1.4f)
            YText(text,12,Modifier.weight(1f),lineHeightMultiplier=1.6f)
            YText("→",12,color=t.ink)
        }
        // Journal: a red-pen stamp beside a dashed note line.
        "journal"->Row(base.drawBehind{
            drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())))
        }.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)) {
            YText(word("核对","照合"),11,Modifier.rotate(-6f).border(1.dp,t.accent,RoundedCornerShape(3.dp)).padding(horizontal=5.dp,vertical=1.dp),color=t.accent,lineHeightMultiplier=1.4f)
            YText(text,14,Modifier.weight(1f),color=t.accent,lineHeightMultiplier=1.6f)
        }
        // Objects: a soft tray strip with a colored dot.
        else->Row(base.background(t.soft,RoundedCornerShape(14.dp)).padding(horizontal=14.dp,vertical=13.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(8.dp).background(t.accent,CircleShape))
            YText(text,12,Modifier.weight(1f),lineHeightMultiplier=1.6f)
            YText("›",15,color=t.muted)
        }
    }
}

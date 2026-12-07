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
import com.yohaku.expensetracker.data.files.FileProtocols
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import java.time.YearMonth

/** Home line for closed bank/card periods still waiting for a statement and access to skipped periods. */
@Composable internal fun HomeStatementDue(s:BookSnapshot,vm:AppViewModel,today:LocalDate) {
    val batches by remember(s.book.id){vm.repository.db.fileWorkflowDao().statements(s.book.id)}.collectAsStateWithLifecycle(null)
    val skips by remember(s.book.id){vm.repository.db.fileWorkflowDao().reviewSkips(s.book.id)}.collectAsStateWithLifecycle(null)
    val rules=s.cardRules
    val files=remember(batches){batches.orEmpty().map{it to FileProtocols.statement(it.originalJson)}}
    val due=remember(s.accounts,files,skips,rules,today) {
        if(batches==null||skips==null)emptyList()
        else statementDuePeriods(s.accounts,rules,
            files.map{it.second}.filter{it.complete&&it.issues.isEmpty()}
                .groupBy({it.account_id},{LocalDate.parse(it.from) to LocalDate.parse(it.to)}),
            skips!!.map{it.accountId to it.periodEnd}.toSet(),today)
    }
    var open by rememberSaveable(s.book.id){mutableStateOf(false)}
    val accounts=s.accounts.associateBy { it.id }
    val history=remember(skips,s.accounts){skips.orEmpty().filter { it.accountId in accounts }.sortedByDescending { it.periodEnd }}
    if(due.isEmpty() && history.isEmpty()) {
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
    val historyTitle=word("已跳过的账期","スキップした期間")
    val summary=if(due.isEmpty()) historyTitle else parts.joinToString("、")+" · "+
        word("共 ${due.size} 期可核对","照合できる期間 ${due.size} 件")
    HomeStatementDueLine(summary){open=true}
    if(!open)return
    var showingHistory by rememberSaveable(s.book.id){mutableStateOf(due.isEmpty())}
    var action by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedKey by rememberSaveable { mutableStateOf("") }
    val selected=due.find{"${it.accountId}-${it.end}"==selectedKey}
    var periodLimit by rememberSaveable { mutableIntStateOf(12) }
    val listScroll=rememberScrollState()
    val busy by vm.busy.collectAsStateWithLifecycle()
    if(showingHistory) {
        YSheet(historyTitle,{if(due.isEmpty())open=false else showingHistory=false}) {
            history.forEach { item ->
                ThemeAuditPanel(name(item.accountId)) {
                    RecordFacts(listOf(word("账期截止日","期間終了日") to item.periodEnd),audit=true)
                }
            }
            if(history.isEmpty())YText(word("还没有跳过的账期。","スキップした期間はありません。"),14)
        }
    } else if(action!=null && selected!=null) {
        val skip=action=="skip"
        val title=if(skip)word("跳过本期核对？","この期間をスキップしますか？") else word("关闭此户提醒？","この口座の通知をオフにしますか？")
        YSheet(title,{if(!busy)action=null}) {
            ThemeAuditPanel(name(selected.accountId)) {
                if(skip) RecordFacts(listOf(label(selected) to "${selected.start} — ${selected.end}"),audit=true)
                YText(if(skip)word("跳过后可在「已跳过的账期」中查看本期。","スキップ後は「スキップした期間」で確認できます。")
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
        YLink(historyTitle+" (${history.size})",{showingHistory=true},Modifier.testTag("statement-due-history"))
        if(due.isEmpty())YText(word("目前没有待核对的账期。","現在、照合待ちの期間はありません。"),14)
        due.take(periodLimit).forEach{p->
            val id=p.accountId
            val periodKey="$id-${p.end}"
            val relevant=files.filter{(_,f)->f.account_id==id&&f.from<=p.end.toString()&&f.to>=p.start.toString()}
            val prior=relevant.maxByOrNull{it.first.createdAt}
            val gaps=p.missing.joinToString("、"){"${it.first} — ${it.second}"}
            val withoutFiles=uncoveredDays(p.start,p.end,relevant.map{(_,f)->LocalDate.parse(f.from) to LocalDate.parse(f.to)})
            val absent=withoutFiles.joinToString("、"){"${it.first} — ${it.second}"}
            val question=if(prior==null)word("核对本期流水","この期間の明細を照合")else listOfNotNull(
                if(absent.isNotEmpty()&&absent!=gaps)word("尚无资料：","資料未提出：")+absent else null,
                word("待补区间：","補完が必要な期間：")+gaps).joinToString("\n")
            ThemeAuditPanel(name(id),Modifier.testTag("statement-due-$periodKey")) {
                RecordFacts(listOf(label(p) to "${p.start} — ${p.end}"),audit=true)
                prior?.second?.let{file->YText(word("已提供资料","届いている資料")+" · ${file.from} — ${file.to}",12)}
                if(prior!=null)YText(question,12,Modifier.testTag("statement-due-missing-$periodKey"))
                // The primary action keeps its own line; Japanese labels are too long to share it with two links.
                YButton(word("选截图核对","画像を選んで照合"),{
                    open=false
                    vm.statementImportSeed.value=StatementImportSeed(s.book.id,id,question,from=p.start.toString(),to=p.end.toString(),
                        paymentDate=p.paymentDate?.toString(),batchId=prior?.first?.id)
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

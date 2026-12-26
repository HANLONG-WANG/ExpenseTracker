package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import java.time.LocalDate

private val CashTimelineItem.isDebtDebit get()=kind in setOf("BILL","REQUEST","BILL_GROUP")
internal fun CashTimelineItem.isPaymentRequest()=isDebtDebit && (needsFunding || paidTowardEstimateMinor!=null)

@Composable internal fun AccountDayPanel(title:String,tag:String,fullWidth:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    val modifier=Modifier.fillMaxWidth().testTag(tag)
    val t=LocalYohaku.current
    when(t.id){
        "magazine"->Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)){
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(LocalYohaku.current.ink))
            if(fullWidth) {
                YText(title,13,bold=true)
                content()
            }else Row(Modifier.padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                YText(title,13,Modifier.weight(.8f),bold=true,balanced=true)
                Column(Modifier.weight(1.2f),verticalArrangement=Arrangement.spacedBy(4.dp),content=content)
            }
        }
        "journal"->Column(modifier.background(t.surface).drawBehind{
            drawLine(t.warm,Offset(10.dp.toPx(),0f),Offset(10.dp.toPx(),size.height),1.dp.toPx())
            drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
        }.padding(start=18.dp,end=10.dp,top=5.dp,bottom=7.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
            YText(title,13,color=t.accent)
            content()
        }
        else->Column(modifier.padding(vertical=3.dp).background(t.soft,RoundedCornerShape(16.dp))
            .border(1.dp,t.line,RoundedCornerShape(16.dp)).padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            YText(title,14,bold=true)
            content()
        }
    }
}

@Composable private fun BankDayTotals(total:String?,short:Boolean,after:String){
    val t=LocalYohaku.current
    val facts=listOfNotNull(total?.let{word("合计","合計") to it},word("扣后预计余额","引落後の予測残高") to after)
    if(t.id=="journal"){
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(t.line))
        facts.forEachIndexed{index,(label,amount)->YText("$label  $amount",13,color=if(short&&index==facts.lastIndex)t.warm else t.ink)}
    }else{
        @Composable fun value(index:Int,modifier:Modifier){
            val (label,amount)=facts[index]
            val panel=if(t.id=="objects")Modifier.background(t.surface,RoundedCornerShape(8.dp)).padding(6.dp)else Modifier
            Column(modifier.then(panel)){
                YText(label,t.type.label,color=t.muted)
                BasicText(amount,Modifier.fillMaxWidth(),maxLines=1,style=TextStyle(color=if(short&&index==facts.lastIndex)t.warm else t.ink,fontFamily=t.number),
                    autoSize=TextAutoSize.StepBased(minFontSize=11.sp,maxFontSize=16.sp,stepSize=.5.sp))
            }
        }
        if(facts.size==1||facts.any{it.second.length>11})Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            facts.indices.forEach{value(it,Modifier.fillMaxWidth())}
        }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            facts.indices.forEach{value(it,Modifier.weight(1f))}
        }
    }
}

/** Settings of the account itself, behind the page's ⋯. */
@Composable internal fun AccountMenu(a:AccountEntity,vm:AppViewModel?,onEdit:()->Unit,onManage:()->Unit) {
    var balances by rememberSaveable(a.id){mutableStateOf(false)}
    YMenuButton(word("账户设置","口座の設定"),listOfNotNull(
        YMenuItem(word("编辑账户","口座を編集"),"account-detail-edit",onClick=onEdit),
        YMenuItem(word("实际余额记录","実際の残高の記録"),"balance-observations"){balances=true}.takeIf{vm!=null},
        YMenuItem(if(a.active)word("停用或删除","停止・削除")else word("启用或删除","再開・削除"),"account-manage",onClick=onManage)),Modifier.testTag("account-menu"))
    if(balances&&vm!=null)AccountBalanceHistory(a,vm){balances=false}
}

@Composable internal fun AccountRecentRows(s:BookSnapshot,a:AccountEntity,onRecord:(EventEntity)->Unit,onAll:()->Unit) {
    val recent=remember(s,a.id){s.visibleEvents.filter{e->e.accountId==a.id||s.storedPostingsByEvent[e.id].orEmpty().any{it.accountId==a.id}}
        .sortedByDescending{s.transactionRowDate(it,a.id)}.take(3)}
    ThemeSection(word("最近流水","最近の記録"),if(recent.isEmpty())"" else word("全部","すべて"),onAll.takeIf{recent.isNotEmpty()},linkTag="account-all-records")
    if(recent.isEmpty())YEmpty(word("还没有流水","記録はまだありません"),inline=true)
    recent.forEach{e->EventRow(s,e,{onRecord(e)},a.id,last=e==recent.last())}
}

@Composable internal fun AccountRecentEvidence(s:BookSnapshot,a:AccountEntity,f:FinancialGraph?,vm:AppViewModel,today:LocalDate){
    val book=statementPeriodBook(vm,today) ?: return
    val periods=book.periods.filter{it.accountId==a.id}
    val nextReview=periods.firstOrNull{it.unfinished} ?: periods.firstOrNull{it.closed}
    val review=book.evidence.reviews.filter{it.batch.accountId==a.id}.maxByOrNull{it.batch.createdAt}
    when {
        nextReview!=null->{
            val others=periods.count{it.unfinished&&it!=nextReview}
            FinancialCompactRow(word("对账 ","照合 ")+rangeText(nextReview.start.toString(),nextReview.end.toString()),"",
                nextReview.label(today.year)+if(others>0)word("，另有 $others 期未完成","・ほか $others 期が未完了")else "","account-review"){vm.openStatementPeriod(nextReview.target())}
        }
        review!=null->{
            val file=review.file
            val pending=remember(review,f){StatementReviewRows(review,f).pending}
            FinancialCompactRow(word("对账 ","照合 ")+rangeText(file.from,file.to),"",
                (if(file.complete&&file.issues.isEmpty())"" else word("资料不全 · ","資料不足 · "))+word("待处理 $pending","要確認 $pending 件"),"account-review"){vm.openStatementBatch(review.batch.id)}
        }
        else->YLink(statementUploadLabel(a.type),{vm.openStatementConversion(StatementImportSeed(s.book.id,a.id,"",month=today.toString().take(7)))},Modifier.testTag("account-evidence"),arrow=true)
    }
}

@Composable internal fun AccountTransitPanel(s:BookSnapshot,a:AccountEntity) {
    val transit=remember(s,a.id){s.inTransitTransfers().filter{it.toAccountId==a.id||s.eventById[it.eventId]?.accountId==a.id}}
    if(transit.isNotEmpty())ThemeAuditPanel(word("在途资金 · 尚未计入收款余额","送金中・入金残高に未反映")) {
        transit.forEach{t->YText(Money(Currency.valueOf(t.toCurrency),t.toMinor).display()+" · "+t.toDate,15,number=true)}
    }
}

@Composable private fun BankDebitGroup(s:BookSnapshot,day:String,group:OutlookRow.Group) {
    val t=LocalYohaku.current
    val key=group.key
    var expanded by rememberSaveable(day,key.stableKey){mutableStateOf(false)}
    val state=if(expanded)word("已展开","展開中")else word("已收起","折りたたみ")
    val frame=when(t.id){
        "objects"->Modifier.background(t.surface,RoundedCornerShape(12.dp)).padding(8.dp)
        "journal"->Modifier.padding(vertical=3.dp)
        else->Modifier.drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(vertical=5.dp)
    }
    Column(Modifier.fillMaxWidth().then(frame)){
        val n=group.fundingCount()
        val name=s.accounts.first{it.id==key.sourceId}.name
        val paid=s.paidFor(group.members) ?: group.paid.mapNotNull{it.paidTowardEstimateMinor}.takeIf{it.isNotEmpty()}?.sum()
        Column(Modifier.fillMaxWidth().testTag("bank-group-$day-${key.stableKey}").semantics{stateDescription=state}.clickable(role=Role.Button){expanded=!expanded}){
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                YText((if(t.id=="journal")"· " else "")+name+word(" · $n 笔"," · $n 件").takeIf{n>0}.orEmpty(),13,Modifier.weight(1f),bold=true)
                val amount=if(n>0)outlookAmount(key.currency,group.cashRequiredMinor,group.cashEstimated) else word("已付 ","支払済み ")+outlookAmount(key.currency,paid)
                YText(amount,15,number=true)
                YIcon(if(expanded)"up"else "down",Modifier.size(16.dp),t.accent)
            }
            val awaiting=group.paid.count{it.paidTowardEstimateMinor!=null}
            val uncleared=group.paid.size-awaiting
            if(awaiting>0)YText(if(n==0)word("等平台确认金额","返済先の金額確定待ち")else word("另有 $awaiting 笔已付，等平台确认金额","ほか $awaiting 件は支払済み・返済先の金額確定待ち"),11,color=t.warm)
            if(uncleared>0)YText(word("已付 $uncleared 笔，欠款未减","$uncleared 件は支払済み・残債未反映"),11,color=t.warm)
        }
        if(expanded)group.members.forEach{member->
            val amount=when {
                member.needsFunding->outlookAmount(member.currency,member.amountMinor,member.estimated)
                member.paidTowardEstimateMinor!=null->word("已付 ","支払済み ")+outlookAmount(member.currency,member.paidTowardEstimateMinor)
                else->word("已付，欠款未减","支払済み・残債未反映")
            }
            YText((if(t.id=="journal")"· " else "")+member.displayName()+" · "+amount,
                12,Modifier.padding(start=8.dp,top=4.dp).testTag("bank-member-${member.id}"))
        }
    }
}

@Composable internal fun BankAccountHome(s:BookSnapshot,a:AccountEntity,vm:AppViewModel,today:LocalDate,
    onRecord:(EventEntity)->Unit,onAll:()->Unit,onEntry:()->Unit,onRisk:()->Unit,onEdit:()->Unit,onManage:()->Unit,onTransfer:()->Unit,onGroup:(OutlookRow.Group)->Unit,modifier:Modifier,head:@Composable ()->Unit) {
    var attempt by rememberSaveable{mutableIntStateOf(0)}
    val read by rememberFinancialOutlook(s,vm,today.plusDays(90),attempt,includeSavedDates=true)
    val graph by vm.financialState.collectAsStateWithLifecycle()
    LazyPage(head,a.id,modifier,top={
        YPageHeader(a.name,action={AccountMenu(a,vm,onEdit,onManage)})
        YLead(word("当前余额","現在の残高"),Money(Currency.valueOf(a.currency),s.cashBalanceAt(a,today.toString())).display(),status=bankBalanceStatus(a),fitAmount=true)
        if(a.active)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            YButton(word("记一笔","記録する"),onEntry,Modifier.weight(1f).testTag("bank-entry"),primary=true)
            YButton(word("转账","振替"),onTransfer,Modifier.weight(1f).testTag("account-detail-transfer"),haptic=Haptic.Compose)
        }
        BalanceGapActions(a)
        AccountTransitPanel(s,a)
        ThemeSection(word("从本行扣款","この口座の引落予定"),word("未来资金","今後の資金"),onRisk,linkTag="account-cash-risk")
        when(val result=read){
            FinancialOutlookRead.Loading->YProgress()
            is FinancialOutlookRead.Failure->{YText(result.message,12);YLink(word("重新读取","再読込"),{attempt++})}
            is FinancialOutlookRead.Ready->{
                val steps=result.accountTimeline.steps.filter{it.item.accountId==a.id}
                val groups=steps.map{it.item}.filter{it.isDebtDebit && it.scheduledDate>=today.toString()}.groupBy{it.date}
                    .filterValues{day->day.any{it.isPaymentRequest()}}
                val risk=result.risks.find{it.opening.account.id==a.id}
                if(risk?.firstRiskDate!=null&&(groups.isEmpty()||risk.firstRiskDate<groups.keys.first()))
                    YLink(md(risk.firstRiskDate)+" · "+word("首次不足 ","初回不足 ")+outlookAmount(a.currency,risk.firstGapMinor,risk.firstGapEstimated),onRisk)
                val overdue=steps.map{it.item}.filter{it.isPaymentRequest() && it.needsFunding && it.scheduledDate<today.toString()}.outlookRows().filterIsInstance<OutlookRow.Group>()
                if(overdue.isNotEmpty()){
                    val t=LocalYohaku.current
                    YText(word("已逾期","期日超過"),14,bold=true,color=t.warm)
                    overdue.forEach{g->
                        val frame=when(t.id){
                            "magazine"->Modifier.border(1.dp,t.warm).padding(6.dp)
                            "journal"->Modifier.drawBehind{drawLine(t.warm,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=5.dp)
                            else->Modifier.background(t.warm.copy(alpha=.12f),RoundedCornerShape(12.dp)).padding(9.dp)
                        }
                        val name=s.accounts.first{it.id==g.key.sourceId}.name
                        YText(md(g.key.scheduledDate)+" · "+name+word(" · ${g.fundingCount()} 笔 ","・${g.fundingCount()} 件 ")+
                            outlookAmount(g.key.currency,g.cashRequiredMinor,g.cashEstimated)+" ›",13,
                            Modifier.fillMaxWidth().testTag("bank-overdue-${g.key.stableKey}").clickable(role=Role.Button){onGroup(g)}.then(frame),color=t.warm)
                    }
                }
                if(groups.isNotEmpty() && overdue.isNotEmpty())YText(word("今日起的扣款","本日以降の引落"),14,bold=true)
                if(groups.isEmpty())YText(if(overdue.isEmpty())word("90 天内没有扣款","90 日以内の引落はありません")else word("今日起没有其他扣款","本日以降の引落はほかにありません"),13)
                var expanded by rememberSaveable(a.id){mutableStateOf(false)}
                val days=groups.entries.toList()
                (if(expanded)days else days.take(3)).forEach{(day,rows)->
                    // Keep paid companions only when the same debit still has a request.
                    val dayRows=rows.outlookRows().filterIsInstance<OutlookRow.Group>().filter{g->g.members.any{it.isPaymentRequest()}}
                    AccountDayPanel(md(day),"bank-day-$day",fullWidth=dayRows.any{it.members.size>1}){
                        dayRows.forEach{row->
                            if(row.members.size>1){BankDebitGroup(s,day,row);return@forEach}
                            val item=row.members.single()
                            val t=LocalYohaku.current
                            val frame=if(t.id=="objects")Modifier.fillMaxWidth().background(t.surface,RoundedCornerShape(10.dp)).padding(8.dp)else Modifier
                            Column(frame){
                                YText(s.accounts.find{it.id==item.sourceId}?.name?:item.name,12)
                                YText(item.paidTowardEstimateMinor?.let{word("已付 ","支払済み ")+outlookAmount(item.currency,it)}?:outlookAmount(item.currency,item.amountMinor,item.estimated),16)
                                if(item.paidTowardEstimateMinor!=null)YText(word("等平台确认金额","返済先の金額確定待ち"),12)
                            }
                        }
                        val after=steps.last{it.item.date==day&&!it.item.incoming}
                        val requests=rows.filter{it.isPaymentRequest()}
                        BankDayTotals(if(requests.size>1)outlookAmount(a.currency,requests.map{it.accountDeltaMinor?.let(Math::negateExact)}.knownTotal(),requests.any{it.estimated})else null,after.baselineAfterMinor?.let{it<0}==true,
                            outlookAmount(a.currency,after.baselineAfterMinor,after.baselineEstimated))
                    }
                }
                if(days.size>3)YLink(if(expanded)word("收起扣款日","引落日を折りたたむ")else word("全部扣款日（${days.size}）","すべての引落日（${days.size}）"),{expanded=!expanded})
            }
        }
        AccountRecentEvidence(s,a,graph,vm,today)
        AccountRecentRows(s,a,onRecord,onAll)
    }){}
}

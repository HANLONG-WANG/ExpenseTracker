package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.drawBehind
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

internal fun CashTimelineItem.isPaymentRequest()=kind in setOf("BILL","REQUEST","BILL_GROUP")&&
    (needsFunding||paidTowardEstimateMinor!=null)

@Composable internal fun AccountDayPanel(title:String,tag:String,content:@Composable ColumnScope.()->Unit) {
    val modifier=Modifier.fillMaxWidth().testTag(tag)
    val t=LocalYohaku.current
    when(t.id){
        "magazine"->Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)){
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(LocalYohaku.current.ink))
            Row(Modifier.padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                YText(title,13,Modifier.weight(.8f),bold=true)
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

@Composable private fun BankDayTotals(total:String,after:String){
    val t=LocalYohaku.current
    val facts=listOf(word("合计","合計") to total,word("扣后预计余额","引落後の予測残高") to after)
    if(t.id=="journal"){
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(t.line))
        facts.forEach{(label,amount)->YText("$label  $amount",13,color=t.ink)}
    }else{
        @Composable fun value(label:String,amount:String,modifier:Modifier){
            val panel=if(t.id=="objects")Modifier.background(t.surface,RoundedCornerShape(8.dp)).padding(6.dp)else Modifier
            Column(modifier.then(panel)){
                YText(label,10,color=t.muted)
                BasicText(amount,Modifier.fillMaxWidth(),maxLines=1,style=TextStyle(color=t.ink,fontFamily=t.number),
                    autoSize=TextAutoSize.StepBased(minFontSize=8.sp,maxFontSize=16.sp,stepSize=.5.sp))
            }
        }
        if(facts.any{it.second.length>11})Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            facts.forEach{(label,amount)->value(label,amount,Modifier.fillMaxWidth())}
        }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            facts.forEach{(label,amount)->value(label,amount,Modifier.weight(1f))}
        }
    }
}

@Composable internal fun AccountTaskActions(statement:()->Unit,plans:()->Unit,more:()->Unit) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        for((id,action) in listOf("statement" to statement,"plans" to plans,"manage" to more)){
            val modifier=Modifier.weight(1f).testTag("finance-tab-$id")
            if(LocalYohaku.current.id=="magazine")YLink(financialTaskLabel(id),action,modifier)
            else YButton(financialTaskLabel(id),action,modifier,inline=true)
        }
    }
}

@Composable internal fun AccountRecentRows(s:BookSnapshot,a:AccountEntity,onRecord:(EventEntity)->Unit,onAll:()->Unit) {
    val recent=remember(s,a.id){s.visibleEvents.filter{e->e.accountId==a.id||s.storedPostingsByEvent[e.id].orEmpty().any{it.accountId==a.id}}
        .sortedByDescending{s.transactionRowDate(it,a.id)}.take(3)}
    ThemeSection(word("原流水","元の取引"),"RECENT")
    recent.forEach{e->EventRow(s,e,{onRecord(e)},a.id,last=e==recent.last())}
    YLink(word("全部流水","すべての記録"),onAll,Modifier.testTag("account-all-records"),arrow=true)
}

@Composable internal fun AccountRecentEvidence(s:BookSnapshot,a:AccountEntity,f:FinancialGraph?,vm:AppViewModel,today:LocalDate){
    val book=statementPeriodBook(vm,today) ?: return
    val periods=book.periods.filter{it.accountId==a.id}
    val nextReview=periods.firstOrNull{it.unfinished} ?: periods.firstOrNull()
    val review=book.evidence.reviews.filter{it.batch.accountId==a.id}.maxByOrNull{it.batch.createdAt}
    ThemeSection(word("最近对账","直近の照合"),"RECONCILE")
    when {
        nextReview!=null->{
            val n=periods.count{it.unfinished}
            YText(rangeText(nextReview.start.toString(),nextReview.end.toString())+" · "+nextReview.status.label(),15,Modifier.testTag("account-review-period"))
            if(nextReview.status==StatementPeriodStatus.COMPLETE){
                val declarations=nextReview.history.filter{it.valid}
                declarations.forEach{YText(statementDeclarationLabel(it,includeDates=it.row.from!=nextReview.evaluation.from || it.row.to!=nextReview.evaluation.to),13)}
                if(declarations.isEmpty())YText(StatementDeclarationMode.ALL_LISTED.label(),13)
            }
            YText(word("还有 ${n} 期未完成","未照合の期間は ${n} 件"),13)
            YButton(word("查看账期","照合期間を見る"),{vm.openStatementPeriod(nextReview.target())},Modifier.testTag("account-review"))
        }
        review!=null->{
            val file=review.file
            val pending=remember(review,f){StatementReviewRows(review,f).pending}
            YText(rangeText(file.from,file.to)+" · "+(if(file.complete&&file.issues.isEmpty())word("完整","全期間")else word("资料不全","資料不足"))+
                " · "+word("待处理 $pending","要確認 $pending 件"),13)
            YButton(word("去对正","明細を照合"),{vm.openStatementBatch(review.batch.id)},Modifier.testTag("account-review"))
        }
        else->{
            YButton(statementUploadLabel(),{vm.statementImportSeed.value=StatementImportSeed(s.book.id,a.id,"",month=today.toString().take(7))},
                Modifier.testTag("account-evidence"))
        }
    }
}

@Composable internal fun AccountTransitPanel(s:BookSnapshot,a:AccountEntity) {
    val transit=remember(s,a.id){s.inTransitTransfers().filter{it.toAccountId==a.id||s.eventById[it.eventId]?.accountId==a.id}}
    if(transit.isNotEmpty())ThemeAuditPanel(word("在途资金 · 尚未计入收款余额","送金中・入金残高に未反映")) {
        transit.forEach{t->YText(Money(Currency.valueOf(t.toCurrency),t.toMinor).display()+" · "+t.toDate,15,number=true)}
    }
}

@Composable internal fun BankAccountHome(s:BookSnapshot,a:AccountEntity,vm:AppViewModel,today:LocalDate,
    onRecord:(EventEntity)->Unit,onAll:()->Unit,onEntry:()->Unit,onRisk:()->Unit,onEdit:()->Unit,onManage:()->Unit,onTransfer:()->Unit,modifier:Modifier,chrome:PageChrome) {
    var attempt by rememberSaveable{mutableIntStateOf(0)}
    val read by rememberFinancialOutlook(s,vm,today.plusDays(90),attempt,includeSavedDates=true)
    val graph by vm.financialState.collectAsStateWithLifecycle()
    LazyPage(chrome,a.id,modifier,top={
        YLead(a.name,word("当前余额","現在の残高"),"BANK / BALANCE",Money(Currency.valueOf(a.currency),s.cashBalanceAt(a,today.toString())).display(),
            bankBalanceStatus(a),fitAmount=true,pageFlow=true)
        AccountTransitPanel(s,a)
        ThemeSection(word("从本行扣款","この口座の引落予定"),"SCHEDULED DEBITS")
        when(val result=read){
            FinancialOutlookRead.Loading->YText(word("读取中…","読込中…"),12)
            is FinancialOutlookRead.Failure->{YText(result.message,12);YLink(word("重新读取","再読込"),{attempt++})}
            is FinancialOutlookRead.Ready->{
                val steps=result.accountTimeline.steps.filter{it.item.accountId==a.id}
                val groups=steps.filter{it.item.isPaymentRequest()&&it.item.scheduledDate>=today.toString()}.groupBy{it.item.date}
                val risk=result.accountTimeline.accountRisks().find{it.opening.account.id==a.id}
                if(risk?.firstRiskDate!=null&&(groups.isEmpty()||risk.firstRiskDate<groups.keys.first()))
                    YLink(risk.firstRiskDate+" · "+word("余额不足 ","不足 ")+outlookAmount(a.currency,risk.firstGapMinor,risk.firstGapEstimated),onRisk)
                if(groups.isEmpty())YText(word("期间内没有已知请求","期間内の引落予定はありません"),13)
                var expanded by rememberSaveable(a.id){mutableStateOf(false)}
                val days=groups.entries.toList()
                (if(expanded)days else days.take(3)).forEach{(day,rows)->
                    AccountDayPanel(day,"bank-day-$day"){
                        rows.forEach{val item=it.item
                            val t=LocalYohaku.current
                            val frame=if(t.id=="objects")Modifier.fillMaxWidth().background(t.surface,RoundedCornerShape(10.dp)).padding(8.dp)else Modifier
                            Column(frame){
                                YText(s.accounts.find{it.id==item.sourceId}?.name?:item.name,12)
                                YText(item.paidTowardEstimateMinor?.let{word("已付 ","支払済み ")+outlookAmount(item.currency,it)}?:outlookAmount(item.currency,item.amountMinor,item.estimated),16)
                                if(item.paidTowardEstimateMinor!=null)YText(word("等实际请求额","実請求額待ち"),12)
                            }
                        }
                        val after=steps.last{it.item.date==day&&!it.item.incoming}
                        BankDayTotals(outlookAmount(a.currency,rows.map{it.item.accountDeltaMinor?.let(Math::negateExact)}.knownTotal(),rows.any{it.item.estimated}),
                            outlookAmount(a.currency,after.baselineAfterMinor,after.baselineEstimated))
                    }
                }
                if(days.size>3)YLink(if(expanded)word("收起扣款日","引落日を折りたたむ")else word("全部扣款日（${days.size}）","すべての引落日（${days.size}）"),{expanded=!expanded})
            }
        }
        AccountRecentEvidence(s,a,graph,vm,today)
        AccountRecentRows(s,a,onRecord,onAll)
        if(a.active)YButton(word("记一笔","記録する"),onEntry,Modifier.fillMaxWidth().testTag("bank-entry"),primary=true)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            YLink(word("资金风险","資金不足"),onRisk,Modifier.weight(1f).testTag("account-cash-risk"))
            if(a.active)YLink(word("转账","振替"),onTransfer,Modifier.weight(1f).testTag("account-detail-transfer"),haptic=Haptic.Compose)
            YLink(word("编辑账户","口座を編集"),onEdit,Modifier.weight(1f).testTag("account-detail-edit"))
        }
        AccountBalanceEvidence(a,vm) {
            YLink(word("账户状态与停用","口座の状態・停止"),onManage,Modifier.testTag("account-manage"))
        }
    }){}
}

package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

@Composable internal fun outlookAmount(currency:String,value:Long?,estimated:Boolean=false,sign:String="")=value?.let{(if(estimated)"≈ "else"")+sign+Money(Currency.valueOf(currency),it).display()}?:word("未知","不明")

@Composable internal fun CashTimelineItem.signedAmount()=amountMinor?.takeUnless{it==0L&&issue=="FEE_PENDING"}?.let{
    outlookAmount(currency,it,estimated,if(incoming)"+"else"−")
}?:word("金额未知","金額不明")

@Composable internal fun outlookNarrow()=with(LocalDensity.current){LocalWindowInfo.current.containerSize.width.toDp()}<=360.dp||LocalDensity.current.fontScale>1.1f

/** One cash row per theme: magazine rule, journal dashed line, objects paper card. */
@Composable private fun outlookRowFrame(last:Boolean,homeCard:Boolean):Modifier {
    val t=LocalYohaku.current
    return when(t.id) {
        "magazine"->Modifier.drawBehind{if(!last)drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=17.dp)
        "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())))}.padding(vertical=17.dp)
        else->Modifier.shadow(2.dp,RoundedCornerShape(14.dp)).background(Color(0xfffff8e8),RoundedCornerShape(14.dp)).border(1.dp,Color(0xffe3cda8),RoundedCornerShape(14.dp)).padding(horizontal=11.dp,vertical=if(homeCard)12.dp else 20.dp)
    }
}

/** Members sit under the group's title column: magazine hairline, journal dashed margin note, objects light rule inside the card. */
@Composable private fun memberFrame():Modifier {
    val t=LocalYohaku.current
    return Modifier.drawBehind{val dash=if(t.id=="journal")PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))else null
        drawLine(if(t.id=="magazine")t.line.copy(alpha=.6f)else t.line,Offset(0f,0f),Offset(size.width,0f),1.dp.toPx(),pathEffect=dash)}
        .padding(vertical=if(t.id=="objects")9.dp else 11.dp)
}

private fun outlookDateSize(t:ThemeStyle)=if(t.id=="objects")12 else 16
/** The whole date column, so a title and the members below it start at the same line; the objects tab has 5dp of room on each side. */
@Composable private fun outlookDateWidth(narrow:Boolean):Dp {
    val t=LocalYohaku.current
    return dateColumnWidth(if(t.id=="objects")60.dp else if(narrow)42.dp else 48.dp,ColumnText(monthDayTexts,outlookDateSize(t),number=true),padding=if(t.id=="objects")10.dp else 0.dp)
}

@Composable private fun OutlookDate(date:String,narrow:Boolean,overdue:Boolean,homeCard:Boolean) {
    val t=LocalYohaku.current
    val marker=when {
        t.id=="objects"->Modifier.background(if(overdue)t.warm.copy(alpha=.16f) else Color(0xffeee2cb),RoundedCornerShape(7.dp)).padding(5.dp,8.dp)
        // The stamp is drawn around the date without taking room, or an overdue row would start its title further right.
        overdue && t.id=="journal"->Modifier.rotate(-3f).drawBehind{
            val room=2.dp.toPx()
            drawRoundRect(t.warm,Offset(-room,-room),androidx.compose.ui.geometry.Size(size.width+room*2,size.height+room*2),androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),Stroke(1.dp.toPx()))
        }
        overdue->Modifier.drawBehind{drawLine(t.warm,Offset(0f,size.height),Offset(size.width,size.height),2.dp.toPx())}.padding(bottom=3.dp)
        else->Modifier
    }
    YText(date.takeLast(5).replace('-','/'),outlookDateSize(t),
        Modifier.width(outlookDateWidth(narrow)).then(marker).then(if(homeCard)Modifier.wrapContentWidth() else Modifier),number=true,color=if(overdue)t.warm else t.muted)
}

@Composable private fun OutlookAmount(amount:String,known:Boolean,narrow:Boolean,member:Boolean=false) {
    val t=LocalYohaku.current
    val size=if(!known)if(narrow)12 else 13 else if(member)14 else if(narrow)16 else if(t.id=="magazine")19 else 17
    YText(amount,size,number=known,color=if(known)t.ink else t.warm)
}

@Composable internal fun billDisplayName(name:String,origin:String?)=if(origin=="OPENING")
    word("建账前欠款 · 本期部分","記録開始前の残高・今回分") else name

@Composable internal fun billDetailName(name:String,origin:String?):String{
    val generic=billDisplayName(name,origin)
    return if(name.isNotBlank()&&name!=generic)"$generic（$name）"else generic
}

@Composable internal fun CashTimelineItem.displayName()=when {
    kind=="BILL"->billDisplayName(name,planOrigin)
    name in EntryKind.entries.map{it.name}->entryKindName(EntryKind.valueOf(name))
    else->name
}

internal fun OutlookRow.Group.fundingCount()=funding.sumOf{if(it.kind=="BILL_GROUP")it.periodBillIds.size else 1}

@Composable internal fun ScheduledCashRow(item:CashTimelineItem,s:BookSnapshot,onClick:()->Unit,last:Boolean=false,member:Boolean=false,postingKind:String?=null,risk:Boolean=false,title:String=item.displayName(),homeCard:Boolean=false) {
    val t=LocalYohaku.current;val journal=t.id=="journal"
    val narrow=outlookNarrow()
    val paid=remember(s,item){s.paidFor(listOf(item))}?:item.paidTowardEstimateMinor
    val amount=if(item.kind=="PAID")word("已付 ","支払済み ")+outlookAmount(item.currency,item.amountMinor) else paid.takeUnless{item.needsFunding}?.let{word("已付 ","支払済み ")+outlookAmount(item.currency,it)}?:if(item.amountMinor==0L&&!item.needsFunding)outlookAmount(item.currency,0)else item.signedAmount()
    val account=s.accounts.firstOrNull{it.id==item.accountId}
    val overdue=item.overdueAsOf(item.date)
    // One state per row, beside the account; a confirmed plan is the default and says nothing.
    val status=when {
        overdue->word("已逾期","期日超過")
        postingKind=="EXPENSE"->word("已记支出，等入账","支出記録済み・出金待ち")
        postingKind=="INCOME"->word("已记收入，等入账","収入記録済み・入金待ち")
        postingKind=="REFUND"->word("未到账","未入金")
        item.kind=="PAID"->""
        item.paidTowardEstimateMinor!=null->cashIssue("AWAITING_ACTUAL_REQUEST")
        item.amountMinor==0L&&item.issue=="PENDING_CLEARING"->cashIssue("PENDING_CLEARING")
        item.kind=="EXPECTED_INCOME"->word("未到账","未入金")
        item.kind=="RESERVE"->word("预留","確保分")
        item.kind=="REQUEST"&&item.pendingRequestDetails->word("有明细待核对","未照合の明細あり")
        item.issue=="PREVIOUS_ESTIMATE"->cashIssue("PREVIOUS_ESTIMATE")
        else->""
    }
    val warning=overdue||item.amountMinor==null||item.issue!=null&&item.issue !in setOf("PREVIOUS_ESTIMATE","REFERENCE_CONVERSION")
    Column(Modifier.fillMaxWidth().testTag("outlook-item-${item.id}").clickable(role=Role.Button,onClick=onClick).then(if(member)memberFrame()else outlookRowFrame(last,homeCard)),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy(if(narrow)8.dp else 11.dp),
            verticalAlignment=if(homeCard)Alignment.CenterVertically else Alignment.Top) {
            if(!member)OutlookDate(item.scheduledDate,narrow,overdue,homeCard)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                val suffix=word("本期部分","今回分")
                val shown=if(item.planOrigin=="OPENING"&&title.endsWith(suffix))title.removeSuffix(suffix)+keepTogether(suffix)else title
                YText(shown,if(member)t.type.label else if(journal)15 else 13,balanced=true)
                val subtitle=listOf(if(member)"" else account?.name?:word("缺付款账户","引落口座が未定"),status).filter{it.isNotEmpty()}.joinToString(" · ")
                if(subtitle.isNotEmpty())YText(subtitle,t.type.label,color=if(warning)t.warm else t.muted,balanced=true)
                if(narrow)OutlookAmount(amount,item.amountMinor!=null,true,member)
            }
            if(!narrow)OutlookAmount(amount,item.amountMinor!=null,false,member)
        }
        if(paid!=null && item.needsFunding)YText(word("已付 ","支払済み ")+outlookAmount(item.currency,paid),t.type.label,color=t.accent)
        if((risk||member)&&account!=null&&account.currency!=item.currency)AccountImpact(account.currency,item.accountDeltaMinor,item.estimated)
        val inset=if(member)0.dp else outlookDateWidth(narrow)+(if(narrow)8.dp else 11.dp)
        item.lowerBoundMinor?.let{YText(word("本金至少还欠 ","元金は少なくとも ")+outlookAmount(item.currency,it),t.type.label,Modifier.padding(start=inset),color=t.muted)}
        item.issue?.let{cashIssue(it)}?.takeIf{it!=status&&it!=amount&&!(account==null&&item.issue=="PAYMENT_ACCOUNT_REQUIRED")}?.let{
            YText(it,t.type.label,Modifier.padding(start=inset),color=if(warning)t.warm else t.muted,balanced=true)
        }
    }
}

@Composable private fun AccountImpact(currency:String,delta:Long?,estimated:Boolean) {
    YText(word("付款账户 ","引落口座 ")+outlookAmount(currency,delta,estimated),LocalYohaku.current.type.label,color=LocalYohaku.current.muted)
}

/** Same geometry as a single row; the toggle line and members stay under the title column. */
@Composable internal fun PaymentGroupRow(group:OutlookRow.Group,s:BookSnapshot,onClick:()->Unit,
    expanded:Boolean?=null,risk:Boolean=false,last:Boolean=false,sourceTotal:StatementSourceTotal?=null,onRepay:(()->Unit)?=null,homeCard:Boolean=false,details:@Composable ()->Unit={}) {
    val t=LocalYohaku.current;val journal=t.id=="journal"
    val narrow=outlookNarrow()
    val payer=s.accounts.firstOrNull{it.id==group.key.accountId}
    val debt=s.accounts.first{it.id==group.key.sourceId}.name
    val count=group.fundingCount()
    val paid=remember(s,group){s.paidFor(group.members)}
    val title=if(count>0)debt+word(" · ${count}笔"," · ${count}件")else debt+word(" · 已付款","・支払済み")
    val sourced=sourceTotal?.let{it.status=="confirmed" && it.money.currency.name==group.key.currency && it.money.minor==group.cashRequiredMinor && paid==null}==true
    val overdue=group.funding.any{it.overdueAsOf(it.date)}
    val original=sourceTotal?.let{word("官方明细 ","公式明細 ")+it.money.display()+
        if(it.status=="provisional")word("（暂定）","（暫定）")else ""}
    val amount=if(count==0)outlookAmount(group.key.currency,paid) else group.cashRequiredMinor?.let{outlookAmount(group.key.currency,it,group.cashEstimated && !sourced,if(it==0L)""else "−")}?:word("金额未知","金額不明")
    val folded=if(expanded==true)word("已展开","展開中")else word("已收起","折りたたみ中")
    val indent=outlookDateWidth(narrow)+(if(narrow)8.dp else 11.dp)
    Column(Modifier.fillMaxWidth().then(outlookRowFrame(last,homeCard))) {
        Row(Modifier.fillMaxWidth().testTag("outlook-group-${group.key.stableKey}")
            .then(if(expanded==null)Modifier else Modifier.semantics{stateDescription=folded})
            .clickable(role=Role.Button,onClick=onClick),horizontalArrangement=Arrangement.spacedBy(if(narrow)8.dp else 11.dp),
            verticalAlignment=if(homeCard)Alignment.CenterVertically else Alignment.Top) {
            OutlookDate(group.key.scheduledDate,narrow,overdue,homeCard)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                YText(title,if(journal)15 else 13)
                val state=when {
                    count==0->listOfNotNull(
                        cashIssue("AWAITING_ACTUAL_REQUEST").takeIf{group.paid.any{it.paidTowardEstimateMinor!=null}},
                        cashIssue("PENDING_CLEARING").takeIf{group.paid.any{it.paidTowardEstimateMinor==null}}).joinToString(" / ")
                    overdue->word("已逾期","期日超過")
                    group.cashEstimated&&!sourced->word("预计","見込み")
                    else->""
                }
                YText(listOfNotNull(payer?.name?:word("缺付款账户","引落口座が未定"),state.takeIf{it.isNotEmpty()},original).joinToString(" · "),t.type.label,color=if(overdue||payer==null)t.warm else t.muted)
                if(expanded!=true&&group.funding.any{it.issue=="STALE_PLAN"})YText(cashIssue("STALE_PLAN"),t.type.label,color=t.warm)
                if(count>0&&paid!=null)YText(word("已付 ","支払済み ")+outlookAmount(group.key.currency,paid),t.type.label,color=t.accent)
                if(count>0 && group.paid.isNotEmpty()){
                    val awaitingAmount=group.paid.count{it.paidTowardEstimateMinor!=null}
                    val unapplied=group.paid.size-awaitingAmount
                    if(unapplied>0)YText(word("另有 $unapplied 笔已付，欠款未减","ほか ${unapplied} 件は支払済み・残債未反映"),t.type.label,color=t.warm)
                    if(awaitingAmount>0)YText(word("另有 $awaitingAmount 笔已付，等平台确认金额","ほか ${awaitingAmount} 件は支払済み・返済先の金額確定待ち"),t.type.label,color=t.warm)
                }
                if(narrow)OutlookAmount(amount,group.cashRequiredMinor!=null,true)
            }
            if(!narrow)OutlookAmount(amount,group.cashRequiredMinor!=null,false)
            if(expanded!=null)OpenMark(expanded)
        }
        if(risk&&payer!=null&&payer.currency!=group.key.currency)Box(Modifier.padding(start=indent,top=6.dp)){AccountImpact(payer.currency,group.accountDeltaMinor,group.cashEstimated)}
        if(onRepay!=null)Box(Modifier.padding(start=indent,top=6.dp)){
            PaymentGroupCheck(group.key,overdue,onRepay)
        }
        if(expanded==true)Column(Modifier.padding(start=indent,top=10.dp)){details()}
    }
}

@Composable internal fun PaymentGroupCheck(key:ImportantBillGroupKey,overdue:Boolean,onRepay:()->Unit) {
    val t=LocalYohaku.current;val objects=t.id=="objects"
    val label=if(overdue)word("扣了吗？去核对","引き落とされましたか？確認する")else word("核对这次扣款","今回の引落を確認")
    val tag=Modifier.testTag("outlook-group-repay-${key.stableKey}")
    if(t.id=="journal")YLink(label,onRepay,tag.drawBehind{
        val y=size.height-8.dp.toPx()
        val underline=Path().apply {
            moveTo(0f,y)
            quadraticTo(size.width*.45f,y+2.dp.toPx(),size.width,y-1.dp.toPx())
        }
        drawPath(underline,t.accent,style=Stroke(width=1.4.dp.toPx(),cap=StrokeCap.Round))
    }) else YButton((if(objects)"" else "→ ")+label,onRepay,tag,inline=objects)
}

@Composable internal fun OutlookRows(rows:List<OutlookRow>,s:BookSnapshot,expandedKeys:MutableState<List<String>>,asOf:String,onItem:(CashTimelineItem)->Unit,onGroup:(OutlookRow.Group)->Unit,originalTotals:Map<Pair<String,String>,StatementSourceTotal>,risk:Boolean=false) {
    val valid=rows.filterIsInstance<OutlookRow.Group>().filter{it.members.size>1}.map{it.key.stableKey}
    LaunchedEffect(valid){expandedKeys.value=expandedKeys.value.filter{it in valid}}
    rows.forEachIndexed{index,row->
        @Composable fun single(item:CashTimelineItem,member:Boolean=false,last:Boolean=index==rows.lastIndex) {
            ScheduledCashRow(item,s,{onItem(item)},last,member,s.pendingPostingKind(item,asOf),risk)
        }
        when(row) {
            is OutlookRow.Single->single(row.item)
            is OutlookRow.Group->if(row.members.size==1){
                val item=row.members.single()
                val total=originalTotals[row.key.sourceId to row.key.scheduledDate]
                if(item.kind in setOf("BILL","BILL_GROUP") && (total!=null||item.issue=="STALE_PLAN") && item.needsFunding)
                    PaymentGroupRow(row,s,{onItem(item)},risk=risk,last=index==rows.lastIndex,sourceTotal=total,
                        onRepay=if(item.issue=="STALE_PLAN"&&item.scheduledDate<=asOf)({onGroup(row)})else null)
                else single(item)
            }else {
                val id=row.key.stableKey
                val expanded=id in expandedKeys.value
                PaymentGroupRow(row,s,{expandedKeys.value=if(expanded)expandedKeys.value-id else expandedKeys.value+id},expanded,risk,index==rows.lastIndex,originalTotals[row.key.sourceId to row.key.scheduledDate],
                    onRepay=if(row.funding.isNotEmpty() && row.funding.all{it.kind in setOf("BILL","REQUEST","BILL_GROUP")} &&
                        row.key.scheduledDate<=asOf && s.accounts.any{it.id==row.key.accountId && it.active})({onGroup(row)})else null) {
                    row.members.forEach{single(it,true)}
                }
            }
        }
    }
}

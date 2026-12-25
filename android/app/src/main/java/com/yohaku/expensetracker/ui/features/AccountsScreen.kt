package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.AccountEntity
import com.yohaku.expensetracker.data.repository.*
import java.time.LocalDate
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.ReferenceRates
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun AccountsScreen(s:BookSnapshot,onAdd:()->Unit,onSelect:(AccountEntity)->Unit,referenceService:ReferenceRates?=null,financialContent:@Composable ()->Unit={},today:LocalDate=LocalDate.now(),timeline:CashTimeline?=null,attentionAccounts:Set<String> = emptySet(),onTransfer:()->Unit={}) {
    val t=LocalYohaku.current
    val ordered=remember(s.accounts,timeline,today){
        val overdue=timeline?.steps.orEmpty().map{it.item}.filter{
            it.isPaymentRequest() && it.needsFunding && it.scheduledDate<today.toString()
        }.flatMap{item->listOfNotNull(item.sourceId,item.accountId).map{it to item.scheduledDate}}
            .groupBy({it.first},{it.second}).mapValues{it.value.min()}
        s.accounts.sortedWith(compareBy({it.id !in overdue},{overdue[it.id]}))
    }
    val funds=ordered.filter{!AccountType.valueOf(it.type).debt}
    val debts=ordered.filter{AccountType.valueOf(it.type).debt}
    val totals=funds.groupBy{it.currency}.mapValues{(_,accounts)->accounts.fold(0L){total,a->Math.addExact(total,s.cashBalanceAt(a,today.toString()))}}
    val base=Currency.valueOf(s.book.currency)
    val debtTotals=debts.groupBy{it.currency}.map{(currency,accounts)->Money(Currency.valueOf(currency),accounts.fold(0L){total,a->Math.addExact(total,s.cashBalanceAt(a,today.toString()))}).display()}
    val twoColumns=LocalConfiguration.current.screenWidthDp>360 && LocalDensity.current.fontScale<=1.1f
    AccountsOverview(today,totals.map{(currency,value)->Money(Currency.valueOf(currency),value).display()}.ifEmpty{listOf(Money(base,0).display())},
        debtTotals,twoColumns)
    // The account lists come before valuation and planning so the page opens on the accounts themselves.
    ThemeSection(word("持有的资金","持っている資金"),if(funds.isEmpty())"" else word("＋ 添加","＋ 追加"),onAdd.takeIf{funds.isNotEmpty()},linkTag="accounts-add")
    // Two accounts share a line; narrow screens and enlarged text keep one card per line.
    @Composable fun Accounts(list:List<AccountEntity>,modifier:Modifier,empty:@Composable ()->Unit={}){
        Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(twoColumns&&t.id=="magazine")0.dp else 13.dp)){
            if(list.isEmpty())empty()
            if(twoColumns)list.chunked(2).forEachIndexed{row,pair->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(if(t.id=="magazine")0.dp else 12.dp)){
                    pair.forEachIndexed{column,a->AccountCell(s,a,row*2+column,{onSelect(a)},today,column,row==(list.size-1)/2,Modifier.weight(1f).fillMaxHeight(),accountScheduleNote(s,a,timeline,a.id in attentionAccounts))}
                    if(pair.size==1)Spacer(Modifier.weight(1f))
                }
            }
            else list.forEachIndexed{i,a->AccountCard(s,a,i,{onSelect(a)},today,i==list.lastIndex,accountScheduleNote(s,a,timeline,a.id in attentionAccounts))}
        }
    }
    Accounts(funds,Modifier.padding(top=8.dp,bottom=12.dp).testTag("funds-account-list")){YEmpty(word("添加第一个账户","最初の口座を追加"),onAdd,word("添加账户","口座を追加"),actionTag="accounts-add")}
    if(funds.size>1)YLink(word("转账 / 换汇","振替・両替"),onTransfer,Modifier.testTag("accounts-transfer"),arrow=true)
    if(debts.isNotEmpty()) {
        ThemeSection(word("信用卡与借款","カードと借入"),previousBottomPadding=12)
        Accounts(debts,Modifier.padding(top=8.dp,bottom=12.dp).testTag("debt-account-list"))
    }
    if(referenceService!=null)ReferenceAssetValuation(s,referenceService,today)
    ThemeSection(word("资金提醒","資金のお知らせ"))
    financialContent()
}

@Composable private fun AccountsOverview(today:LocalDate,funds:List<String>,debt:List<String>,twoColumns:Boolean) {
    val t=LocalYohaku.current
    val magazine=t.id=="magazine"
    val journal=t.id=="journal"
    val objects=t.id=="objects"
    val frame=when(t.id){
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),2.dp.toPx())}.padding(vertical=6.dp)
        "journal"->Modifier.rotate(.3f).background(Color(0xfff8f2df)).dashedAccountBorder(t.line).padding(11.dp)
        else->Modifier.shadow(2.dp,RoundedCornerShape(16.dp)).background(Color(0xffe8e9d9)).padding(10.dp)
    }
    @Composable fun totals(label:String,values:List<String>,modifier:Modifier) {
        val tray=if(objects)Modifier.background(t.surface,RoundedCornerShape(12.dp)).padding(7.dp)else Modifier
        Column(modifier.then(tray)){
            YText(label,if(journal)14 else 12,color=t.muted)
            values.forEach{value->BasicText(value,Modifier.fillMaxWidth(),maxLines=1,style=TextStyle(color=t.ink,fontFamily=t.number,
                textAlign=if(magazine)androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start),
                autoSize=TextAutoSize.StepBased(minFontSize=11.sp,maxFontSize=24.sp,stepSize=.5.sp))}
        }
    }
    Column(Modifier.fillMaxWidth().testTag("accounts-overview").then(frame),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Row(Modifier.fillMaxWidth().testTag("accounts-reference-note"),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically){
            YText(word("截至 ","")+shortRange(today,today,LocalDate.now().year)+word(""," 時点"),t.type.label,color=t.muted)
            YInfo(word("统计口径","集計の範囲"),word("只算到这一天为止已记的流水。信用额度和欠款都不算进资金。","この日までに記録した入出金だけで集計します。利用枠と借入残高は資金に含みません。"))
        }
        val left=word("资金","資金")
        val right=word("欠款","借入残高")
        if(debt.isEmpty())totals(left,funds,Modifier.fillMaxWidth())
        else if(twoColumns)Row(Modifier.fillMaxWidth().drawBehind{
            if(!objects)drawLine(t.line,Offset(size.width/2,0f),Offset(size.width/2,size.height),1.dp.toPx(),
                pathEffect=if(journal)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))else null)
        },horizontalArrangement=Arrangement.spacedBy(8.dp)){
            totals(left,funds,Modifier.weight(1f))
            totals(right,debt,Modifier.weight(1f))
        }else {
            totals(left,funds,Modifier.fillMaxWidth())
            totals(right,debt,Modifier.fillMaxWidth())
        }
    }
}

@Composable internal fun AccountCard(s:BookSnapshot,a:AccountEntity,index:Int,onClick:()->Unit,today:LocalDate=LocalDate.now(),last:Boolean=false,schedule:AccountScheduleNote?=null) {
    val t=LocalYohaku.current
    val debt=AccountType.valueOf(a.type).debt
    val amount=Money(Currency.valueOf(a.currency),s.cashBalanceAt(a,today.toString())).display()
    val alerts=accountAlerts(s,a,today)
    val click=Modifier.testTag("account-"+a.id).fillMaxWidth().clickable(role=Role.Button,onClick=onClick)
    when(t.id){
        "magazine"->Column(click){
            Column(Modifier.padding(vertical=15.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                    AccountTypeIcon(a,t.accent)
                    YText(a.currency,11,Modifier.drawBehind{drawLine(t.line,Offset(size.width,0f),Offset(size.width,size.height),1.dp.toPx())}.padding(end=6.dp),color=t.accent)
                    YText(a.name,13,Modifier.weight(1f),bold=true,maxLines=1,overflow=TextOverflow.Ellipsis)
                    YText("↗",13,color=t.muted)
                }
                AccountAmount(amount,a.id,20,t.ink)
                AccountSubtitle(schedule,a.id)
                AccountAlerts(alerts)
            }
            if(!last)Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
        }
        "journal"->Box(click.rotate(if(index%2==0)-.3f else .4f).background(Color(0xfffff8e7)).dashedAccountBorder(t.line)){
            Column(Modifier.padding(start=15.dp,end=15.dp,top=21.dp,bottom=18.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                    AccountTypeIcon(a,t.accent)
                    YText(a.name,16,lineHeightMultiplier=1.8f,cssLineBox=true,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                AccountAmount(amount,a.id,23,t.ink)
                AccountSubtitle(schedule,a.id)
                AccountAlerts(alerts,Modifier.padding(top=6.dp))
            }
            YText(a.currency,11,Modifier.offset(x=13.dp,y=(-7).dp).rotate(-4f).background(Color(0xfffff3d8)).border(1.dp,t.warm).padding(horizontal=8.dp,vertical=4.dp),color=t.warm,lineHeightMultiplier=17f/10,cssLineBox=true)
        }
        else->{
            val shape=RoundedCornerShape(12.dp,12.dp,23.dp,19.dp)
            val even=index%2==1
            val bg=if(debt)Color(0xfff0dfce) else if(even)Color(0xffe5e8d7) else Color(0xffede0c5)
            val border=if(debt)Color(0xffdfc5a8) else if(even)Color(0xffd0d5bd) else Color(0xffdcc49b)
            Box(click.padding(top=6.dp).background(bg,shape).border(1.dp,border,shape)){
                Column(Modifier.padding(start=20.dp,end=20.dp,top=29.dp,bottom=21.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        AccountTypeIcon(a,Color(0xffae815a))
                        YText(a.name,13,bold=true,lineHeightMultiplier=1.8f,cssLineBox=true,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    Box(Modifier.padding(top=16.dp,bottom=8.dp)){AccountAmount(amount,a.id,29,Color(0xffad7951))}
                    AccountSubtitle(schedule,a.id)
                    AccountAlerts(alerts,Modifier.padding(top=4.dp,end=16.dp))
                }
                YText(a.currency,11,Modifier.offset(x=18.dp,y=(-6).dp).background(if(even&&!debt)Color(0xffa1ae87) else Color(0xffb99065),RoundedCornerShape(6.dp)).padding(horizontal=9.dp,vertical=4.dp),color=Color(0xfffff8e8),lineHeightMultiplier=1.2f,cssLineBox=true)
                YText("↗",13,Modifier.align(Alignment.BottomEnd).padding(end=17.dp,bottom=21.dp),color=Color(0xffb0936c),lineHeightMultiplier=19f/13,cssLineBox=true)
            }
        }
    }
}

@Composable private fun AccountAmount(amount:String,id:String,size:Int,color:Color) {
    val style=TextStyle(color=color,fontFamily=LocalYohaku.current.number)
    val measurer=rememberTextMeasurer();val density=LocalDensity.current
    // Autosized text tells a row of equal cells the height of the default font size, then draws larger and pushes the last line out.
    val line=remember(amount,style,size,density){with(density){measurer.measure(amount,style.copy(fontSize=size.sp),softWrap=false,maxLines=1).size.height.toDp()}}
    BasicText(amount,Modifier.fillMaxWidth().heightIn(min=line).testTag("account-amount-$id"),style=style,maxLines=1,
        autoSize=TextAutoSize.StepBased(minFontSize=11.sp,maxFontSize=size.sp,stepSize=.5.sp))
}

/** What kind of account it is; the section title already tells funds from debts. */
@Composable private fun AccountTypeIcon(a:AccountEntity,color:Color) {
    val type=AccountType.valueOf(a.type)
    val name=accountTypeName(type)
    YIcon(when(type){AccountType.CASH->"wallet";AccountType.BANK->"bank";AccountType.CREDIT->"card";AccountType.LOAN->"loan";AccountType.IC->"train"},
        Modifier.size(16.dp).semantics{contentDescription=name},color)
}

/** Lines that need a look, each on its own row; an account without any stays quiet. */
@Composable private fun accountAlerts(s:BookSnapshot,a:AccountEntity,today:LocalDate)=listOfNotNull(
    word("已停用","停止中").takeUnless{a.active},balanceGapLabel(a),
    if(AccountType.valueOf(a.type).debt)pendingRepaymentLabel(s,a.id,today.toString())else null)
@Composable private fun AccountAlerts(lines:List<String>,modifier:Modifier=Modifier) {
    if(lines.isEmpty())return
    val t=LocalYohaku.current
    Column(modifier,verticalArrangement=Arrangement.spacedBy(2.dp)){lines.forEach{YText(it,t.type.label,color=t.warm,lineHeightMultiplier=1.45f)}}
}

/** One of two accounts on a line. */
@Composable private fun AccountCell(s:BookSnapshot,a:AccountEntity,index:Int,onClick:()->Unit,today:LocalDate,column:Int,lastRow:Boolean,modifier:Modifier,schedule:AccountScheduleNote?) {
    val t=LocalYohaku.current
    val debt=AccountType.valueOf(a.type).debt
    val amount=Money(Currency.valueOf(a.currency),s.cashBalanceAt(a,today.toString())).display()
    val alerts=accountAlerts(s,a,today)
    val click=modifier.testTag("account-"+a.id).clickable(role=Role.Button,onClick=onClick)
    @Composable fun Name(size:Int,lineHeight:Float,bold:Boolean)=Text(a.name,maxLines=1,overflow=TextOverflow.Ellipsis,color=t.ink,fontSize=size.sp,lineHeight=(size*lineHeight).sp,fontFamily=t.body,fontWeight=if(bold)FontWeight.SemiBold else FontWeight.Normal)
    @Composable fun Facts(size:Int,color:Color,end:Int=0){
        AccountAmount(amount,a.id,size,color)
        AccountSubtitle(schedule,a.id)
        AccountAlerts(alerts,Modifier.padding(top=3.dp,end=end.dp))
    }
    when(t.id){
        // An index table: a hairline between the columns and between rows, none after the last row.
        "magazine"->Column(click.drawBehind{
            if(column==1)drawLine(t.line,Offset.Zero,Offset(0f,size.height),1.dp.toPx())
            if(!lastRow)drawLine(t.line,Offset(0f,size.height-.5.dp.toPx()),Offset(size.width,size.height-.5.dp.toPx()),1.dp.toPx())
        }.padding(start=if(column==1)12.dp else 0.dp,end=12.dp,top=16.dp,bottom=16.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                AccountTypeIcon(a,t.accent)
                YText(a.currency,11,Modifier.weight(1f).padding(start=6.dp),color=t.accent,letterSpacing=1f,lineHeightMultiplier=1.3f,cssLineBox=true)
                YText("↗",12,color=t.muted,lineHeightMultiplier=17f/12,cssLineBox=true)
            }
            Box(Modifier.padding(top=5.dp)){Name(13,1.5f,true)}
            Spacer(Modifier.height(8.dp))
            Facts(20,t.ink)
        }
        "journal"->Box(click.rotate(if(index%2==0)-.3f else .4f).background(Color(0xfffff8e7)).dashedAccountBorder(t.line)){
            Column(Modifier.fillMaxHeight().padding(start=12.dp,end=12.dp,top=20.dp,bottom=14.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){AccountTypeIcon(a,t.accent);Name(15,1.5f,false)}
                Spacer(Modifier.height(6.dp))
                Facts(21,t.ink)
            }
            YText(a.currency,11,Modifier.offset(x=13.dp,y=(-7).dp).rotate(-4f).background(Color(0xfffff3d8)).border(1.dp,t.warm).padding(horizontal=8.dp,vertical=4.dp),color=t.warm,lineHeightMultiplier=17f/10,cssLineBox=true)
        }
        else->{
            val shape=RoundedCornerShape(12.dp,12.dp,23.dp,19.dp)
            val even=index%2==1
            val bg=if(debt)Color(0xfff0dfce) else if(even)Color(0xffe5e8d7) else Color(0xffede0c5)
            val border=if(debt)Color(0xffdfc5a8) else if(even)Color(0xffd0d5bd) else Color(0xffdcc49b)
            Box(click.padding(top=6.dp).background(bg,shape).border(1.dp,border,shape)){
                Column(Modifier.fillMaxHeight().padding(start=14.dp,end=14.dp,top=24.dp,bottom=15.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){AccountTypeIcon(a,Color(0xffae815a));Name(13,1.5f,true)}
                    Spacer(Modifier.height(8.dp))
                    // Alerts leave room for the arrow at the bottom corner.
                    Facts(21,Color(0xffad7951),end=16)
                }
                YText(a.currency,11,Modifier.offset(x=14.dp,y=(-6).dp).background(if(even&&!debt)Color(0xffa1ae87) else Color(0xffb99065),RoundedCornerShape(6.dp)).padding(horizontal=9.dp,vertical=4.dp),color=Color(0xfffff8e8),lineHeightMultiplier=1.2f,cssLineBox=true)
                YText("↗",12,Modifier.align(Alignment.BottomEnd).padding(end=13.dp,bottom=17.dp),color=Color(0xffb0936c),lineHeightMultiplier=17f/12,cssLineBox=true)
            }
        }
    }
}

private fun Modifier.dashedAccountBorder(color:Color)=drawBehind{
    drawRect(color,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))))
}

internal data class AccountScheduleNote(val full:String,val compact:String=full)

@Composable private fun AccountSubtitle(note:AccountScheduleNote?,id:String) {
    if(note==null)return
    var width by remember{mutableIntStateOf(0)}
    val t=LocalYohaku.current
    val measure=rememberTextMeasurer()
    val label=if(width>0&&measure.measure(note.full,TextStyle(fontFamily=t.body,fontSize=12.sp),softWrap=false).size.width>width)note.compact else note.full
    YText(label,12,Modifier.fillMaxWidth().onSizeChanged{width=it.width}.testTag("account-subtitle-$id"),lineHeightMultiplier=1.45f)
}

@Composable private fun accountScheduleNote(s:BookSnapshot,a:AccountEntity,timeline:CashTimeline?,attention:Boolean):AccountScheduleNote? {
    if(timeline==null)return null
    val debt=AccountType.valueOf(a.type).debt
    if(!debt&&a.type!="BANK")return null
    val steps=timeline.steps.filter{it.item.isPaymentRequest()&&(if(debt)it.item.sourceId==a.id else it.item.accountId==a.id)}
    val future=steps.filter{it.item.needsFunding}.sortedBy{it.item.scheduledDate}
    val day=future.firstOrNull()?.item?.scheduledDate?:return if(attention||steps.isNotEmpty())AccountScheduleNote(word("待核","要確認"))else null
    val due=future.takeWhile{it.item.scheduledDate==day}
    val date=(if(day<timeline.asOf)word("已逾期 ","期日超過 ")else "")+day.drop(5).replace('-','/')
    val estimate=due.any{it.item.estimated}
    val check=if(due.any{it.item.pendingRequestDetails||it.item.amountMinor==null}||attention)word(" · 待核","・要確認")else ""
    val banks=due.map{it.item.accountId}.distinct()
    if(debt){
        if(banks.size>1&&null !in banks)return AccountScheduleNote(date+" · "+word("${banks.size} 家银行","${banks.size} 口座")+(if(estimate)" ≈" else "")+check)
        val amount=outlookAmount(a.currency,due.map{it.item.amountMinor}.knownTotal(),estimate)
        val bank=s.accounts.find{it.id==banks.singleOrNull()}
        return AccountScheduleNote("$date $amount · "+(bank?.name?:word("待核","要確認"))+check,"$date $amount"+check)
    }
    val after=timeline.steps.last{it.item.accountId==a.id&&it.item.date==maxOf(day,timeline.asOf)&&!it.item.incoming}
    val balance=after.baselineAfterMinor
    if(balance!=null&&balance<0)return AccountScheduleNote(date+" · "+word("扣后缺额 ","引落後不足 ")+outlookAmount(a.currency,-balance,after.baselineEstimated))
    val amount=outlookAmount(a.currency,due.map{it.item.accountDeltaMinor?.let(Math::negateExact)}.knownTotal(),estimate)
    val debit=date+" "+word("扣 ","引落 ")+amount
    return AccountScheduleNote(debit+" · "+word("扣后 ","残 ")+outlookAmount(a.currency,after.baselineAfterMinor,after.baselineEstimated),debit)
}

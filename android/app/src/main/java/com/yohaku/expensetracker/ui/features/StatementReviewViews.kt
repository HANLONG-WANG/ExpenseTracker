package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.domain.model.EntryKind
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.reconcile.ReconcilePosting
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun ReviewCounts(exact:Int,pending:Int,parts:List<Pair<String,Int?>>) {
    val t=LocalYohaku.current
    val total=exact+pending
    YText(word("原件 $total 行：已对上 $exact · 待处理 $pending","原本 $total 行：照合済み $exact・未処理 $pending"),15,bold=true,balanced=true)
    Spacer(Modifier.height(8.dp))
    val breakdown=parts.mapIndexedNotNull{index,(label,n)->when{
        n==null||n==0->null
        index==1->label+word(" $n 笔"," $n 件")
        index==6->label+word(" $n 项"," $n 件")
        else->label+word(" $n 行"," $n 行")
    }}
    if(breakdown.isEmpty())return
    val prefix=word("分类","分類")
    if(t.id=="objects")FlowRow(Modifier.testTag("review-count-parts"),horizontalArrangement=Arrangement.spacedBy(4.dp)){
        YText(prefix,11,color=t.muted)
        breakdown.forEach{YText(it,11,Modifier.background(t.soft,RoundedCornerShape(12.dp)).padding(horizontal=6.dp),color=t.muted)}
    }else {
        if(t.id=="magazine")Spacer(Modifier.fillMaxWidth().height(1.dp).background(t.line))
        YText(prefix+" "+breakdown.joinToString(" · "),11,Modifier.testTag("review-count-parts").padding(top=8.dp),color=t.muted)
    }
}

@Composable internal fun ReviewCompactRow(line:Int?,date:String,title:String,amount:String,tag:String,onClick:()->Unit,
    trailing:@Composable RowScope.()->Unit={}) {
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    val frame=when(t.id){
        "objects"->Modifier.background(t.soft,RoundedCornerShape(12.dp)).padding(horizontal=8.dp)
        else->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),
            pathEffect=if(journal)androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))else null)}
    }
    Row(Modifier.fillMaxWidth().testTag(tag).clickable(role=Role.Button,onClick=onClick).then(frame).heightIn(min=38.dp),
        verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        val day=date.takeLast(5)
        if(journal && date.isNotEmpty())YText(day.replace('-','/'),11,color=t.muted)
        val number=line?.let{word("第 $it 行","$it 行目")}
        YText(listOfNotNull(number,day.takeIf{!journal && it.isNotEmpty()},title).joinToString(" · "),if(journal)14 else 13,Modifier.weight(1f))
        val tray=if(t.id=="objects")Modifier.background(t.surface,RoundedCornerShape(8.dp)).padding(horizontal=6.dp,vertical=2.dp) else Modifier
        YText(amount,13,tray,number=true)
        trailing()
        YText("›",14,color=t.accent)
    }
}

@Composable internal fun ReviewGroup(index:Int,label:String,count:String) {
    val t=LocalYohaku.current
    Row(Modifier.fillMaxWidth().testTag("review-group-$index"),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        YText(when(t.id){"magazine"->index.toString().padStart(2,'0');"journal"->"✳";else->"▌"},14,color=t.accent)
        YText(label,16,Modifier.weight(1f),bold=true)
        YText(count,13,bold=true)
    }
}

@Composable internal fun ReviewRowFrame(date:String,tag:String,source:@Composable ()->Unit,evidence:@Composable ()->Unit,ledger:@Composable ()->Unit,actions:@Composable ()->Unit,ledgerOnly:Boolean=false,sourceLabel:String?=null,ledgerLabel:String?=null,actionPanel:Boolean=true,candidates:@Composable ()->Unit={}) {
    val t=LocalYohaku.current
    val line=t.line
    val space=Arrangement.spacedBy(6.dp)
    val base=Modifier.fillMaxWidth().testTag(tag)
    when(t.id){
        "magazine"->Column(base.drawBehind{drawLine(line,Offset.Zero,Offset(size.width,0f))}.padding(vertical=10.dp),verticalArrangement=space){
            Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                Column(Modifier.weight(.47f),verticalArrangement=space){
                    if(ledgerOnly){YText(word("原件","原本"),11,color=t.muted);ledger()}else{if(sourceLabel!=null)YText(sourceLabel,11);source();evidence()}
                }
                Spacer(Modifier.fillMaxHeight().width(1.dp).background(line))
                Column(Modifier.weight(.53f),verticalArrangement=space){
                    if(ledgerOnly){YText(date,11);source()}else ledger()
                }
            }
            candidates()
            actions()
        }
        "journal"->Row(base.padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            YText(if(date.length==7)date.takeLast(2)+"月" else date.takeLast(5).replace('-','/'),12,Modifier.widthIn(min=40.dp),number=true)
            Column(Modifier.weight(1f).drawBehind{drawLine(line,Offset.Zero,Offset(0f,size.height))}.padding(start=12.dp),verticalArrangement=space){
                source();Column(Modifier.fillMaxWidth(),horizontalAlignment=androidx.compose.ui.Alignment.End){evidence()};YText("↳ "+if(ledgerOnly)word("原件","原本")else ledgerLabel?:word("账本","帳簿"),11,color=t.muted);ledger();candidates();actions()
            }
        }
        else->Column(base.background(t.soft,RoundedCornerShape(18.dp)).padding(14.dp),verticalArrangement=space){
            if(ledgerOnly||sourceLabel!=null)YText(if(ledgerOnly)word("账本记录","帳簿の記録")else sourceLabel.orEmpty(),11,color=t.muted)
            source();evidence()
            YText("⇣  "+if(ledgerOnly)word("原件","原本")else ledgerLabel?:word("账本记录","帳簿の記録"),11,color=t.muted)
            Column(Modifier.fillMaxWidth().background(t.surface,RoundedCornerShape(10.dp)).padding(10.dp),verticalArrangement=space){ledger();candidates()}
            // Statement rows keep their actions on the card itself; a second inset panel made them read as a separate block.
            if(actionPanel)Column(Modifier.fillMaxWidth().background(t.bg,RoundedCornerShape(10.dp)).padding(8.dp),verticalArrangement=space){actions()}
            else actions()
        }
    }
}

@Composable internal fun ReviewCandidate(detail:String,selected:Boolean,enabled:Boolean,tag:String,onSelect:()->Unit) {
    val t=LocalYohaku.current
    val style=when(t.id){
        "objects"->Modifier.background(if(selected)t.soft else t.surface,RoundedCornerShape(9.dp))
            .border(1.dp,if(selected)t.accent else t.line,RoundedCornerShape(9.dp)).padding(7.dp)
        "journal"->Modifier.padding(start=4.dp,top=3.dp,bottom=3.dp)
        else->Modifier.padding(vertical=3.dp)
    }
    val mark=when{!enabled->"⊘";selected->"●";else->"○"}
    YText("$mark  $detail",12,Modifier.fillMaxWidth().testTag(tag).selectable(selected,enabled,Role.RadioButton,onClick=onSelect).then(style),
        bold=true,color=if(enabled)t.ink else t.muted,lineHeightMultiplier=1.4f)
}

@Composable internal fun reviewMethodLabel(choice:String?,count:Int?):String {
    val name=if(choice=="OTHER")word("其他方式","その他の支払方法")else cardPaymentLabel(choice)
    return if(count==null)name else name+" "+word("${count} 期","${count} 回")
}

@Composable internal fun ReviewMethodDifference(post:ReconcilePosting,statedMethod:String?,statedCount:Int?) {
    YText(word("账本","帳簿")+" "+reviewMethodLabel(post.paymentMethod?.uppercase(),post.periods)+" → "+
        word("原件","原本")+" "+reviewMethodLabel(statedMethod,statedCount),12,bold=true)
}

@Composable internal fun reviewAssociationLabel(sourceAmount:String,postingAmount:String)=
    if(sourceAmount.toBigDecimal().compareTo(postingAmount.toBigDecimal())==0)word("关联此记录","この記録に関連付け")
    else word("关联此记录，保留金额差异","記録に関連付け、金額差を保持")

@Composable internal fun reviewIssue(code:String)=when(code){
    "PAYMENT_ACCOUNT_ABSENT"->word("该时点尚无此付款银行","この時点で引落口座が未登録")
    "NO_DEBT_PERIOD"->word("没有对应的债务期次","対象の債務回なし")
    "STATEMENT_PARTIAL"->word("交易区间有缺页或待核项","取引明細に不足・要確認項目あり")
    "STATEMENT_PROVISIONAL"->word("平台账单暂定","請求額は暫定")
    "STATEMENT_COMPONENT_PENDING"->word("组成或期次待核","内訳・請求回を要確認")
    "COMPONENT_FEE_DIFFERENCE"->word("原件息费与账单待对正","原本の利息・手数料と請求額を要照合")
    "BILLING_MONTH_REQUIRED"->word("归属账期待核","締め月を要確認")
    else->attentionLabel(code)
}

@Composable internal fun ReviewImpactPanel(impact:StatementPeriodImpact,confirm:@Composable ()->Unit={}) {
    val t=LocalYohaku.current
    @Composable fun amount(a:ReviewAmount):String {
        val unknown=word("未知","不明")
        val value=a.minor?.let{(if(a.estimated)"≈ " else "")+Money(Currency.valueOf(a.currency),it).display()}?:return unknown
        return if(a.issues.isEmpty())value else "$value + $unknown"
    }
    @Composable fun label(index:Int):String{
        val dates=impact.dates.getOrNull(index)
        return periodDisplayName(dates?.first,dates?.second,impact.month.plusMonths(index.toLong()).toString())+word(" 应付"," の請求")
    }
    val rows=listOf(label(0) to impact.current,label(1) to impact.following)+
        impact.banks.map{bankBalanceTitle(it.name,it.date) to it.change}
    val fold=t.warm
    val frame=when(t.id){
        "journal"->Modifier.background(t.soft).drawBehind{
            val n=16.dp.toPx();drawPath(Path().apply{moveTo(size.width-n,0f);lineTo(size.width,n);lineTo(size.width-n,n);close()},fold)
        }.padding(12.dp)
        "objects"->Modifier.background(t.soft,RoundedCornerShape(16.dp)).padding(12.dp)
        else->Modifier.border(1.dp,t.line).padding(10.dp)
    }
    Column(Modifier.fillMaxWidth().testTag("statement-impact").then(frame),verticalArrangement=Arrangement.spacedBy(8.dp)){
        YText(when(t.id){"magazine"->word("变更影响","変更の影響");"journal"->word("这样改之后","変更後の見込み");else->word("影响预览","変更の影響")},14,bold=true)
        @Composable fun cell(label:String,change:ReviewChange,mod:Modifier=Modifier){
            val before=amount(change.before)
            val same=change.before==change.after
            val after=if(same)word("不变","変更なし")else amount(change.after)
            val changed=change.before.minor!=change.after.minor
            val ink=if(changed)t.accent else t.muted
            if(t.id=="magazine")Row(mod.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                YText(label,11,Modifier.weight(1.05f),color=t.muted)
                YText(before,13,Modifier.weight(1.15f),number=true,lineHeightMultiplier=1.25f,balanced=true)
                YText("→",12)
                YText(after,13,Modifier.weight(1.15f),color=ink,number=true,bold=changed,lineHeightMultiplier=1.25f,balanced=true)
            }else Column(mod.then(if(t.id=="objects")Modifier.background(t.surface,RoundedCornerShape(9.dp)).padding(7.dp)else Modifier)){
                YText(label,11,color=t.muted)
                if(t.id=="objects"){
                    YText(before,14,number=true,lineHeightMultiplier=1.3f)
                    YText("→ "+after,13,color=ink,number=true,bold=changed,lineHeightMultiplier=1.3f)
                }else Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    YText(before,14,number=true);YText("→",12,color=t.muted);YText(after,14,color=ink,number=true,bold=changed)
                }
            }
        }
        if(t.id=="magazine")Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Spacer(Modifier.weight(1.05f));YText(word("变更前","変更前"),10,Modifier.weight(1.15f));Spacer(Modifier.width(12.dp));YText(word("变更后","変更後"),10,Modifier.weight(1.15f))
        }
        if(t.id=="objects")Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            rows.take(2).forEach{(label,v)->cell(label,v,Modifier.weight(1f))}
        }else rows.take(2).forEach{(label,v)->cell(label,v)}
        rows.drop(2).forEach{(label,v)->cell(label,v,Modifier.fillMaxWidth())}
        if(impact.banks.isEmpty())YText(word("付款银行扣后余额 · 未知，尚未确定付款银行","引落後残高 · 不明、引落口座が未確定"),12)
        val issues=rows.flatMap{(_,change)->change.before.issues+change.after.issues}.distinct()
        if(issues.isNotEmpty())YText(word("未知部分","不明分")+" · "+issues.map{reviewIssue(it)}.joinToString(" / "),11,
            Modifier.testTag("review-impact-issues"),color=t.muted)
        confirm()
    }
}

@Composable internal fun DeclarationImpact(rows:List<com.yohaku.expensetracker.data.db.StatementNoActivityEntity>,s:BookSnapshot) {
    if(rows.isEmpty())return
    ThemeAuditPanel(word("保存后需重新核对","保存後に再照合が必要な期間"),Modifier.testTag("statement-declaration-impact"),showCaption=false) {
        for(row in rows)YText(s.accounts.first{it.id==row.accountId}.name+" · "+rangeText(row.from,row.to),14)
    }
}

@Composable internal fun UndoLocalReview(vm:AppViewModel,bookId:String,scope:String,action:(@Composable ()->Unit)?=null){
    val token by remember(bookId,scope){vm.repository.db.fileWorkflowDao().localUndoToken(bookId,scope)}.collectAsState(initial=null)
    var selected by remember(bookId,scope){mutableStateOf<String?>(null)}
    val undoLink:@Composable ()->Unit={
        token?.let{current->YLink(word("撤销这里的上次修改","ここでの直前の変更を取り消す"),{selected=current},Modifier.testTag("review-undo"))}
    }
    if(action!=null)YActionRow { action();undoLink() } else undoLink()
    selected?.let{current->YSheet(word("撤销上次核对","直前の照合を取り消す"),{selected=null}){
        YText(word("只恢复上次在此处修改的账目和关联。要撤回账期确认，请打开核对历史。","ここで直前に変更した記録と関連を戻します。期間の確認は照合履歴から取り消せます。"),13)
        YButton(word("确认撤销","取消を確定"),{vm.execute(onSuccess={selected=null}){vm.repository.undoLocalReview(bookId,scope,current)}},Modifier.testTag("review-undo-confirm"),primary=true)
    }}
}

@Composable internal fun StatementSidesSheet(s:BookSnapshot,projections:List<StatementReviewProjection>,onClose:()->Unit,onRecord:(EventEntity)->Unit) {
    YSheet(word("同一交易，两端各核对","同じ取引の両側を照合"),onClose) {
        val events=s.visibleEvents.filter{it.kind in listOf(EntryKind.TRANSFER.name,EntryKind.REPAYMENT.name)}
        if(events.isEmpty())YEmpty(word("尚无转账或还款记录。","振替・返済記録はありません。"))
        events.forEach{event->ThemeAuditPanel(event.merchant.ifBlank{event.date},showCaption=false){StatementSideFacts(s,event,projections);YLink(word("查看原记账","元の記録を見る"),{onClose();onRecord(event)})}}
    }
}

@Composable internal fun ExpandableSource(value:String,lines:Int=2,size:Int=13,bold:Boolean=false){
    var expanded by remember(value){mutableStateOf(false)}
    var overflow by remember(value){mutableStateOf(false)}
    YText(value,size,bold=bold,balanced=lines>2,maxLines=if(expanded)Int.MAX_VALUE else lines,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        onTextLayout={if(!expanded)overflow=it.hasVisualOverflow})
    if(overflow)YLink(if(expanded)word("收起","閉じる")else word("展开","すべて表示"),{expanded=!expanded})
}

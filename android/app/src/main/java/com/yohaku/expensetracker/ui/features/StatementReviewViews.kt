package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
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

@Composable internal fun ReviewGroup(index:Int,label:String,count:String,info:String?=null) {
    val t=LocalYohaku.current
    Row(Modifier.fillMaxWidth().testTag("review-group-$index"),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        YText(when(t.id){"magazine"->"—";"journal"->"✳";else->"▌"},14,color=t.accent)
        Row(Modifier.weight(1f),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            YText(label,16,Modifier.weight(1f,fill=false),bold=true)
            info?.let{YInfo(label,it)}
        }
        YText(count,13,bold=true)
    }
}

/** Journal dates occupy the margin. Elsewhere the date and its basis stay with the line reference. */
@Composable internal fun ReviewRowFrame(date:String,basis:String,tag:String,source:@Composable ()->Unit,status:@Composable ()->Unit,
    evidence:@Composable ()->Unit,ledger:@Composable ()->Unit,candidates:@Composable ()->Unit,actions:@Composable ()->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    val frame=when(t.id){
        "magazine"->Modifier.drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f))}.padding(top=10.dp)
        "journal"->Modifier.padding(vertical=6.dp)
        else->Modifier.background(t.soft,RoundedCornerShape(18.dp)).padding(14.dp)
    }
    Column(Modifier.fillMaxWidth().testTag(tag).then(frame),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
            if(journal)Column(Modifier.widthIn(min=40.dp),horizontalAlignment=Alignment.CenterHorizontally){
                YText(basis,12,color=t.muted)
                YText(md(date),14,number=true)
            }
            val rail=if(journal)Modifier.drawBehind{drawLine(t.line,Offset.Zero,Offset(0f,size.height))}.padding(start=10.dp)else Modifier
            Column(Modifier.weight(1f).then(rail),verticalArrangement=Arrangement.spacedBy(4.dp)){
                BoxWithConstraints(Modifier.fillMaxWidth()){
                    val scale=LocalDensity.current.fontScale
                    // Cap long labels without squeezing the merchant into a few characters.
                    val statusWidth=minOf(maxWidth*.65f,maxWidth-132.dp*scale)
                    if(maxWidth<245.dp*scale)
                        Column(verticalArrangement=Arrangement.spacedBy(5.dp)){source();status()}
                    else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Column(Modifier.weight(1f)){source()}
                        Box(Modifier.widthIn(max=statusWidth)){status()}
                    }
                }
                evidence()
            }
        }
        ledger()
        candidates()
        actions()
    }
}

/** An occupied record is evidence only. Its owning line immediately below is the navigation target. */
@Composable internal fun ReviewOccupied(detail:String,tag:String) {
    val t=LocalYohaku.current
    Row(Modifier.fillMaxWidth().testTag(tag).semantics(mergeDescendants=true){disabled()},
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        YIcon("lock",Modifier.size(15.dp),t.muted)
        YText(detail,13,color=t.muted)
    }
}

/** Related lines and unavailable records follow the choices, separated by a rule, a pencil line or an inset. */
@Composable internal fun ReviewReferences(title:String,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "journal"->Modifier.drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f),
            pathEffect=androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx())))}.padding(top=9.dp)
        "objects"->Modifier.background(t.surface,RoundedCornerShape(10.dp)).padding(horizontal=10.dp,vertical=6.dp)
        else->Modifier.drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f))}.padding(top=7.dp)
    }
    Column(Modifier.fillMaxWidth().then(frame),verticalArrangement=Arrangement.spacedBy(3.dp)) {
        YText(title,13,bold=true,color=t.warm)
        content()
    }
}

@Composable internal fun reviewMethodLabel(choice:String?,count:Int?):String {
    val name=if(choice=="OTHER")word("其他方式","その他の支払方法")else cardPaymentLabel(choice)
    return if(count==null)name else name+" "+word("${count} 期","${count} 回")
}

@Composable internal fun ReviewMethodDifference(post:ReconcilePosting,statedMethod:String?,statedCount:Int?) {
    YText(word("账本","帳簿")+" "+reviewMethodLabel(post.paymentMethod?.uppercase(),post.periods)+" → "+
        word("明细","明細")+" "+reviewMethodLabel(statedMethod,statedCount),12,bold=true)
}

@Composable internal fun reviewIssue(code:String)=when(code){
    "PAYMENT_ACCOUNT_ABSENT"->word("该时点尚无此付款银行","この時点で引落口座が未登録")
    "NO_DEBT_PERIOD"->word("没有对应的账单","対応する請求なし")
    "STATEMENT_PARTIAL"->word("交易区间有缺页或待核项","取引明細に不足・要確認項目あり")
    "STATEMENT_PROVISIONAL"->word("平台账单暂定","請求額は暫定")
    "STATEMENT_COMPONENT_PENDING"->word("金额构成待核","請求内訳を要確認")
    "COMPONENT_FEE_DIFFERENCE"->word("明细的息费与账单不同","明細の利息・手数料が請求と相違")
    "BILLING_MONTH_REQUIRED"->word("账期待核","締め月を要確認")
    else->attentionLabel(code)
}

/** Amounts a change moves. Unchanged ones stay folded; what cannot be computed is always named. */
@Composable internal fun ReviewImpactPanel(impact:StatementPeriodImpact) {
    val t=LocalYohaku.current
    @Composable fun amount(a:ReviewAmount):String {
        val unknown=word("未知","不明")
        val value=a.minor?.let{(if(a.estimated)"≈ " else "")+Money(Currency.valueOf(a.currency),it).display()}?:return unknown
        return if(a.issues.isEmpty())value else "$value + $unknown"
    }
    @Composable fun label(index:Int):String{
        val dates=impact.dates.getOrNull(index)
        return periodDisplayName(dates?.first,dates?.second,billMonthName(impact.month.plusMonths(index.toLong()).toString()))+word(" 应付"," の請求")
    }
    val rows=listOf(label(0) to impact.current,label(1) to impact.following)+
        impact.banks.map{bankBalanceTitle(it.name,it.date) to it.change}
    val (same,changed)=rows.partition{(_,change)->change.before==change.after}
    val issues=rows.flatMap{(_,change)->change.before.issues+change.after.issues}.distinct()
    @Composable fun Unknowns() {
        if(issues.isNotEmpty())YText(word("未知部分","不明分")+" · "+issues.map{reviewIssue(it)}.joinToString(" / "),11,
            Modifier.testTag("review-impact-issues"),color=t.muted)
    }
    if(changed.isEmpty()) {
        Column(Modifier.fillMaxWidth().testTag("statement-impact"),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            YText(word("账单和余额不变","請求と残高は変わりません"),13)
            Unknowns()
        }
        return
    }
    var open by remember(impact){mutableStateOf(false)}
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
        @Composable fun Cell(label:String,change:ReviewChange){
            val before=amount(change.before);val after=amount(change.after)
            if(t.id=="magazine")Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                WholeWords(label,Modifier.weight(1.05f)){shown,quiet,onLayout->YText(shown,11,quiet,color=t.muted,onTextLayout=onLayout)}
                YText(before,13,Modifier.weight(1.15f),number=true,lineHeightMultiplier=1.25f,balanced=true)
                YText("→",12)
                YText(after,13,Modifier.weight(1.15f),color=t.accent,number=true,bold=true,lineHeightMultiplier=1.25f,balanced=true)
            }else Column(Modifier.fillMaxWidth().then(if(t.id=="objects")Modifier.background(t.surface,RoundedCornerShape(9.dp)).padding(9.dp)else Modifier)){
                YText(label,11,color=t.muted)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    YText(before,14,number=true);YText("→",12,color=t.muted);YText(after,14,color=t.accent,number=true,bold=true)
                }
            }
        }
        changed.forEach{(label,change)->Cell(label,change)}
        if(impact.banks.isEmpty())YText(word("还没有确定付款银行，扣后余额未知","引落口座が未確定のため、引落後の残高は不明です"),12)
        Unknowns()
        if(same.isNotEmpty())YDisclosure(word("另有 ${same.size} 项不变","ほかの ${same.size} 項目は変更なし"),open,{open=!open},toggleTag="review-impact-same") {
            same.forEach{(label,change)->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                YText(label,12,Modifier.weight(1f),color=t.muted);YText(amount(change.after),12,number=true)
            }}
        }
    }
}

@Composable internal fun DeclarationImpact(rows:List<com.yohaku.expensetracker.data.db.StatementNoActivityEntity>,s:BookSnapshot) {
    if(rows.isEmpty())return
    ThemeAuditPanel(word("保存后需重新核对","保存後に再照合が必要な期間"),Modifier.testTag("statement-declaration-impact")) {
        for(row in rows)YText(s.accounts.first{it.id==row.accountId}.name+" · "+rangeText(row.from,row.to),14)
    }
}

@Composable private fun ReviewEdit.label()=when(this) {
    ReviewEdit.ADD->word("补记","追加記録")
    ReviewEdit.EDIT->word("修改账本记录","帳簿の記録を修正")
    ReviewEdit.LINK->word("关联明细行","明細行を関連付け")
    ReviewEdit.UNLINK->word("解除关联","関連を解除")
    ReviewEdit.BILL->word("账单变动","請求の変更")
    ReviewEdit.REQUEST->word("扣款信息变动","引落情報の変更")
    ReviewEdit.RULE->word("规则变动","ルールの変更")
    ReviewEdit.PLAN->word("还款计划变动","返済プランの変更")
    ReviewEdit.PAYMENT->word("固定支出变动","固定費の変更")
    ReviewEdit.DRAFT->word("付款草稿变动","支払いの下書きの変更")
    ReviewEdit.OPENING->word("期初标记变动","期首記録の変更")
    ReviewEdit.IGNORE->word("忽略明细行","明細行を除外")
    ReviewEdit.RESTORE->word("恢复明细行","明細行を復元")
    ReviewEdit.COMPONENT->word("金额构成变动","金額の内訳の変更")
}

@Composable internal fun UndoLocalReview(vm:AppViewModel,bookId:String,scope:String,label:String=word("撤销这里的上次修改","ここでの直前の変更を取り消す"),tag:String="review-undo",action:(@Composable ()->Unit)?=null){
    val token by remember(bookId,scope){vm.repository.db.fileWorkflowDao().localUndoToken(bookId,scope)}.collectAsState(initial=null)
    var selected by remember(bookId,scope){mutableStateOf<String?>(null)}
    var edits by remember(bookId,scope){mutableStateOf(emptyMap<ReviewEdit,List<String>>())}
    val undoLink:@Composable ()->Unit={
        token?.let{current->YLink(label,{vm.execute(onSuccess={selected=current}){
            edits=vm.repository.localReviewEdits(bookId,scope,current)
        }},Modifier.testTag(tag))}
    }
    if(action!=null)YActionRow { action();undoLink() } else undoLink()
    selected?.let{current->YSheet(word("撤销上次修改","直前の変更を取り消す"),{selected=null}){
        if(edits.isNotEmpty())Column(Modifier.testTag("review-undo-changes"),verticalArrangement=Arrangement.spacedBy(8.dp)){
            edits.forEach{(kind,items)->
                val title=kind.label()+" · "+word("${items.size} 项","${items.size} 件")
                val names=items.filter{it.isNotBlank()}.distinct().let{if(kind==ReviewEdit.BILL)it.sorted()else it}
                if(names.size>3){
                    var open by remember(kind){mutableStateOf(false)}
                    YDisclosure(title,open,{open=!open},summary=names.take(3).joinToString("、")+"…"){
                        names.forEach{YText(it,14)}
                    }
                }else YText((listOf(title)+names).joinToString(" · "),14)
            }
        }
        YText(word("上次在这里改动的账目和关联都会恢复原样。","ここで直前に変更した記録と関連をすべて元に戻します。"),13)
        YButton(word("撤销","取り消す"),{vm.execute(onSuccess={selected=null}){vm.repository.undoLocalReview(bookId,scope,current)}},Modifier.testTag("review-undo-confirm"),primary=true)
    }}
}

@Composable internal fun UndoRuleStart(vm:AppViewModel,bookId:String,accountId:String)=
    UndoLocalReview(vm,bookId,ruleStartScope(accountId),word("撤销提前生效日","適用日の前倒しを取り消す"),"review-undo-rule-start")

/** Transfers and repayments with a side no statement has confirmed yet; the rest stay folded. */
@Composable internal fun StatementSidesSheet(s:BookSnapshot,projections:List<StatementReviewProjection>,onClose:()->Unit,onRecord:(EventEntity)->Unit) {
    val statuses=statementEvidence()?.statuses.orEmpty()
    val rows=remember(s,projections,statuses){s.visibleEvents.filter{it.kind in listOf(EntryKind.TRANSFER.name,EntryKind.REPAYMENT.name)}.map{it to s.statementSides(it,projections,statuses)}}
    val (checked,open)=rows.partition{(_,sides)->sides.all{it.how!=null}}
    var showChecked by remember{mutableStateOf(false)}
    @Composable fun Side(event:EventEntity,sides:List<StatementSide>) {
        val gap=word("未核对","未照合")
        YListRow(event.merchant.ifBlank{entryKindName(EntryKind.valueOf(event.kind))},Modifier.testTag("statement-side-${event.id}"),value=s.accountMoney(event).display(),
            note=md(event.date)+" · "+sides.joinToString(" → "){it.account+" "+(if(it.how!=null)"✓" else gap)},onClick={onClose();onRecord(event)})
    }
    YSheet(word("转账与还款的两端","振替・返済の両側"),onClose) {
        if(rows.isEmpty())YEmpty(word("还没有转账或还款","振替・返済の記録はありません"))
        else if(open.isEmpty())YText(word("两端都已核对","両側とも照合済み"),14)
        if(open.isNotEmpty())YList{open.forEach{(event,sides)->Side(event,sides)}}
        if(checked.isNotEmpty())YDisclosure(word("已核对 ${checked.size} 笔","照合済み ${checked.size} 件"),showChecked,{showChecked=!showChecked},toggleTag="statement-sides-checked"){checked.forEach{(event,sides)->Side(event,sides)}}
    }
}

@Composable internal fun ExpandableSource(value:String,lines:Int=2,size:Int=13,bold:Boolean=false){
    var expanded by remember(value){mutableStateOf(false)}
    var overflow by remember(value){mutableStateOf(false)}
    YText(value,size,bold=bold,balanced=lines>2,maxLines=if(expanded)Int.MAX_VALUE else lines,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        onTextLayout={if(!expanded)overflow=it.hasVisualOverflow})
    if(overflow)YLink(if(expanded)word("收起","閉じる")else word("展开","すべて表示"),{expanded=!expanded})
}

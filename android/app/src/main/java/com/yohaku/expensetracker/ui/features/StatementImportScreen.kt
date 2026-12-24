package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.Haptic

/** Some request seeds locate a row or a bill. Only an actual account cycle is a whole-period target. */
private fun StatementImportPreview.guidedPeriod(s:BookSnapshot,seed:StatementImportSeed?):StatementPeriodTarget? {
    val from=seed?.from ?: return null
    val to=seed.to ?: return null
    if(seed.bookId!=s.book.id || file.account_id!=seed.accountId || duplicateBatchId!=null)return null
    if(file.from>to || file.to<from || file.complete && file.issues.isEmpty() && file.from<=from && file.to>=to)return null
    val account=s.accounts.firstOrNull{it.id==seed.accountId && it.active && it.type in setOf("BANK","CREDIT")} ?: return null
    val cycle=statementCycles(account,s.cardRules).takeWhile{it.start.toString()<=from}.lastOrNull() ?: return null
    return if(cycle.start.toString()==from && cycle.end.toString()==to)StatementPeriodTarget(seed.bookId,seed.accountId,from,to) else null
}

@Composable internal fun StatementPreviewContent(s:BookSnapshot,vm:AppViewModel,p:StatementImportPreview,
    seed:StatementImportSeed?,busy:Boolean,onCancel:()->Unit,onSaved:()->Unit,
    save:suspend (Boolean)->String={overlap->vm.repository.saveStatement(s.book.id,p,overlap)},
    allowArchive:Boolean=false) {
    LaunchedEffect(p){if(p.duplicateBatchId!=null||p.overlappingBatchIds.isNotEmpty())vm.haptic(Haptic.Warning)}
    val period=remember(s.accounts,s.cardRules,p,seed){p.guidedPeriod(s,seed)}
    val trial=period?.let{target->key(p,target){
        remember(s,p,target){vm.repository.previewDeclaration(s,p,requireNotNull(target.from),requireNotNull(target.to))}
            .collectAsStateWithLifecycle(null).value
    }}
    var selected by rememberSaveable(p.fingerprint,period){mutableStateOf(false)}
    var overlap by rememberSaveable(p.fingerprint){mutableStateOf(false)}
    var saving by remember(p){mutableStateOf(false)}
    val canGuide=trial!=null && trial.issues.isEmpty() && p.file.issues.isEmpty()
    val guided=selected && canGuide
    val canSave=!saving && !busy && (p.duplicateBatchId!=null || p.replacedFile!=null || p.overlappingBatchIds.isEmpty() || overlap)
    fun submit(open:Boolean) {
        if(saving)return
        saving=true
        val destination=period.takeIf{guided}
        var id:String?=null
        vm.execute(onSuccess={
            vm.haptic(Haptic.Done)
            onSaved()
            if(open)vm.reviewImportedStatement(requireNotNull(id),destination)
        },onComplete={saving=false}){id=save(overlap)}
    }
    val t=LocalYohaku.current
    val file=p.file
    val info=file.statement_info
    var allRows by rememberSaveable(p.fingerprint){mutableStateOf(false)}
    var details by rememberSaveable(p.fingerprint){mutableStateOf(false)}
    Panel(Modifier.testTag("statement-preview")) {
        val year=java.time.LocalDate.now(vm.repository.clock).year
        YText(periodTitle(java.time.LocalDate.parse(file.from),java.time.LocalDate.parse(file.to),year),t.type.section)
        if(file.rows.isEmpty())YText(if(file.complete&&file.issues.isEmpty())word("明细写明 0 笔","明細の記載は 0 件")else word("没有识别到交易","取引を読み取れませんでした"),14,Modifier.testTag("statement-explicit-zero"))
        else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            YText(word("${file.rows.size} 笔","${file.rows.size} 件"),15,number=true)
            if(p.outgoing.signum()!=0)YText(word("出 ","出金 ")+receiptCurrencyText(p.outgoing.toPlainString(),file.account_currency),15,number=true)
            if(p.incoming.signum()!=0)YText(word("入 ","入金 ")+receiptCurrencyText(p.incoming.toPlainString(),file.account_currency),15,number=true)
        }
        if(!file.complete)YText(word("明细不完整，缺少的部分之后可以补传","明細が一部のみです。不足分は後から追加できます"),12,Modifier.testTag("statement-preview-partial"),color=t.warm)
        Column(Modifier.fillMaxWidth().testTag("statement-conversion-issues"),verticalArrangement=Arrangement.spacedBy(4.dp)){file.issues.forEach{YText(it,12,color=t.warm)}}
        if(file.rows.isNotEmpty())YList {
            (if(allRows)file.rows else file.rows.take(3)).forEach{row->Row(Modifier.fillMaxWidth().padding(vertical=5.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText(md(row.date)+"  "+row.summary,13,Modifier.weight(1f))
                YText((if(row.direction=="out")"−" else "+")+receiptCurrencyText(row.settlement.amount,row.settlement.currency),13,number=true)
            }}
        }
        if(file.rows.size>3)YLink(if(allRows)word("收起","閉じる")else word("查看全部 ${file.rows.size} 笔","全 ${file.rows.size} 件を見る"),{allRows=!allRows},Modifier.testTag("statement-preview-all"))
        p.replacedFile?.let { old->
            val source=old.source+" · "+rangeText(old.from,old.to)
            YText(word("会替换已导入的明细（$source），没有变化的行保留核对结果。","取込済みの明細（$source）を置き換えます。変わらない行の照合結果は残ります。"),13,Modifier.testTag("statement-preview-replaces"))
        }
        if(p.duplicateBatchId!=null) {
            YText(word("这份明细已经导入过","この明細は取込済みです"),13,color=t.warm)
            YButton(word("查看已导入的明细","取込済みの明細を見る"),{vm.openStatementBatch(p.duplicateBatchId)},Modifier.testTag("statement-open-duplicate"))
        }
        if(p.overlappingBatchIds.isNotEmpty()&&p.duplicateBatchId==null) {
            YText(word("与已导入的 ${p.overlappingBatchIds.size} 份明细日期重叠","取込済みの明細 ${p.overlappingBatchIds.size} 件と期間が重なっています"),13,color=t.warm)
            if(p.replacedFile==null)YToggle(word("仍然单独导入这一份","この明細も別に取り込む"),overlap,{overlap=it},Modifier.testTag("statement-accept-overlap"))
        }
        if(period!=null){
            if(period.from!=file.from || period.to!=file.to)YText(word("要核对的账期 ","照合する期間 ")+rangeText(requireNotNull(period.from),requireNotNull(period.to)),12,color=t.muted)
            StatementImportGuideOption(trial,guided,canGuide && !busy && !saving,{selected=it})
        }
    }
    YDisclosure(word("详情","詳細"),details,{details=!details},toggleTag="statement-preview-details") {
        RecordFacts(listOf(word("来源","出典") to file.source,
            word("核对日期","照合する日付") to if(file.date_basis=="posted_date")word("入账日","計上日")else word("消费日","利用日")))
        info?.let{StatementInfoFacts(it)}
    }
    SheetDock { Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        YButton(word("导入并核对","取り込んで照合"),{submit(true)},Modifier.fillMaxWidth().testTag("statement-confirm-import"),primary=true,enabled=canSave)
        // Confirming the whole period goes straight on to its checklist, so "import only" is no choice there.
        if(allowArchive && !guided)YButton(word("只导入","取り込みのみ"),{submit(false)},Modifier.fillMaxWidth().testTag("statement-archive-only"),enabled=canSave)
        if(!busy && !saving)YLink(if(allowArchive)word("稍后","あとで")else word("取消","キャンセル"),onCancel,Modifier.testTag(if(allowArchive)"cloud-claim-later" else "statement-cancel-preview"))
    }}
}

/** "明细 30 行、账本多出 60 笔": what a count of things to do is made of. */
@Composable internal fun StatementTodos.breakdown()=listOfNotNull(
    if(rows.isNotEmpty())word("明细 ${rows.size} 行","明細 ${rows.size} 行")else null,
    if(independent.isNotEmpty())word("金额构成 ${independent.size} 项","請求内訳 ${independent.size} 件")else null,
    if(postings.isNotEmpty())word("明细里没有的账本记录 ${postings.size} 笔","明細にない帳簿の記録 ${postings.size} 件")else null,
    if(issues.isNotEmpty())word("疑点 ${issues.size} 处","要確認箇所 ${issues.size} 件")else null).joinToString(word("、","・"))

@Composable private fun StatementImportGuideOption(trial:StatementDeclarationEvaluation?,
    selected:Boolean,enabled:Boolean,onChange:(Boolean)->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id){
        "journal"->Modifier.background(Color(0xfffff7e3)).drawBehind{
            drawLine(t.warm,Offset(4.dp.toPx(),0f),Offset(4.dp.toPx(),size.height),1.dp.toPx())
        }
        "objects"->Modifier.background(Color(0xffe8e9dc),RoundedCornerShape(16.dp))
        else->Modifier.drawBehind{
            drawLine(t.ink,Offset.Zero,Offset(size.width,0f),2.dp.toPx())
            drawLine(t.line,Offset.Zero,Offset(0f,size.height),1.dp.toPx())
        }
    }
    Column(Modifier.fillMaxWidth().then(frame).padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        YToggle(word("导入，这就是本期全部","この期間はこれですべてとして取り込む"),selected,onChange,
            Modifier.testTag("statement-guide-toggle"),enabled=enabled)
        YText(when {
            trial==null->word("正在试核对…","照合中…")
            trial.blockers.empty->word("全部对得上","すべて一致しています")
            else->word("导入后要处理：","取込後に確認：")+trial.blockers.breakdown()
        },13,Modifier.testTag("statement-guide-estimate"),color=if(trial?.blockers?.empty==false)t.warm else t.accent)
        trial?.issues?.map{it.text}?.distinct()?.forEach{YText(it,12,color=t.warm)}
    }
}

/** What the bill header states. What checking needs and the header lacks is one line, not a row of blanks. */
@Composable internal fun StatementInfoFacts(info:StatementInfo,showTitle:Boolean=true) {
    val t=LocalYohaku.current
    if(showTitle)YText(word("账单信息","請求情報"),t.type.body,bold=true)
    fun money(value:FileMoney?)=value?.let{receiptCurrencyText(it.amount,it.currency)}
    val head=listOfNotNull(when(info.scope){"whole_period"->word("整期账单","請求期間全体");"single_installment"->word("其中一期","個別の支払回");else->null},
        info.original_period?.let{billMonthName(it)},when(info.status){"confirmed"->word("已确定","確定");"provisional"->word("暂定","暫定");else->null})
    if(head.isNotEmpty())YText(head.joinToString(" · "),14)
    val total=word("合计","合計");val payment=word("扣款日","引落日")
    RecordFacts(listOfNotNull(info.period_from?.let{word("账期","請求期間") to "$it — ${info.period_to?:"…"}"},
        info.closing_date?.let{word("账单日","締日") to it},info.payment_date?.let{payment to it},
        money(info.principal)?.let{word("本金","元金") to it},money(info.fees)?.let{word("息费","利息・手数料") to it},money(info.total)?.let{total to it}))
    val missing=listOfNotNull(payment.takeIf{info.payment_date==null},total.takeIf{info.total==null},
        word("完整的金额构成","請求内訳の全件").takeIf{info.components_complete!=true})
    if(missing.isNotEmpty())YText(word("缺：","不足：")+missing.joinToString(word("、","・")),12,Modifier.testTag("statement-info-missing"),color=t.warm)
}

@Composable internal fun componentLabel(kind:String)=when(kind) {
    "purchase"->word("消费","利用");"installment"->word("分期","分割");"revolving"->word("循环还款","リボ")
    "interest"->word("利息","利息");"fee"->word("费用","手数料");"carryover"->word("上期转来","前期繰越")
    "credit"->word("抵减","差引");else->word("其他","その他")
}

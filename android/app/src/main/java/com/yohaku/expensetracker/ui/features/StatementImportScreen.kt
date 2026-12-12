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
    Panel(Modifier.testTag("statement-preview")) {
        RecordFacts(listOf(
            word("原件实际范围","原本の対象期間") to "${p.file.from} — ${p.file.to}",word("笔数","件数") to p.file.rows.size.toString(),
            word("转出合计","出金合計") to receiptCurrencyText(p.outgoing.toPlainString(),p.file.account_currency),
            word("转入合计","入金合計") to receiptCurrencyText(p.incoming.toPlainString(),p.file.account_currency)))
        if(p.file.complete && p.file.rows.isEmpty() && p.file.issues.isEmpty())
            YText(word("原件列示 0 笔","原本の記載は 0 件"),14,Modifier.testTag("statement-explicit-zero"))
        val line=LocalYohaku.current.line
        Column(Modifier.fillMaxWidth().drawBehind{drawLine(line,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(top=7.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            p.file.rows.take(3).forEach{row->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText(row.date+" · "+row.summary,13,Modifier.weight(1f),color=LocalYohaku.current.muted)
                YText(receiptCurrencyText(row.settlement.amount,row.settlement.currency),13,number=true)
            }}
        }
        p.replacedFile?.let { old->
            val source=old.source+" · "+rangeText(old.from,old.to)
            YText(word("将替换原资料（$source），已核对且未变化的明细会保留。","元の資料（$source）を更新します。内容が変わらない明細の照合結果は引き継がれます。"),13)
        }
        if(p.duplicateBatchId!=null) {
            YText(word("这份流水已经导入过。","この明細は取込済みです。"),12,color=LocalYohaku.current.warm)
            YButton(word("查看已有核对资料","既存の照合資料を見る"),{vm.openStatementBatch(p.duplicateBatchId)},Modifier.testTag("statement-open-duplicate"))
        }
        if(p.overlappingBatchIds.isNotEmpty()&&p.duplicateBatchId==null) {
            YText(word("与已导入的 ${p.overlappingBatchIds.size} 份流水区间重叠。","取込済みの明細 ${p.overlappingBatchIds.size} 件と期間が重なっています。"),12,color=LocalYohaku.current.warm)
            if(p.replacedFile==null)YToggle(word("仍然单独导入这一份","この明細も別に取り込む"),overlap,{overlap=it},Modifier.testTag("statement-accept-overlap"))
        }
        if(period!=null){
            if(period.from!=p.file.from || period.to!=p.file.to)YText(word("目标账期","対象期間")+" · "+rangeText(requireNotNull(period.from),requireNotNull(period.to)),12,color=LocalYohaku.current.muted)
            StatementImportGuideOption(trial,guided,canGuide && !busy && !saving,{selected=it})
        }
    }
    ThemeAuditPanel(word("转换说明","変換メモ"),Modifier.testTag("statement-conversion-issues"),showCaption=false) {
        RecordFacts(listOf(word("资料覆盖","資料の範囲") to if(p.file.complete)word("完整","全件")else word("部分","一部"),
            word("核对方式","照合方法") to if(p.file.date_basis=="posted_date")word("按入账日对账","計上日で照合")else word("按利用日对账","利用日で照合")))
        YText(word("来源：","出典：")+p.file.source,11)
        p.file.issues.forEach{YText(it,12,color=LocalYohaku.current.warm)}
        p.file.statement_info?.let{StatementInfoFacts(it)}
    }
    YButton(word("确认导入，开始核对","確認して照合開始"),{submit(true)},Modifier.fillMaxWidth().testTag("statement-confirm-import"),primary=true,enabled=canSave)
    if(allowArchive) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            YButton(word("仅归档","保存のみ"),{submit(false)},Modifier.weight(1f).testTag("statement-archive-only"),compact=true,enabled=canSave && !guided)
            if(!busy && !saving)YLink(word("稍后再领取","あとで受け取る"),onCancel,Modifier.weight(1f).testTag("cloud-claim-later"))
        }
    }else YButton(word("放弃预览","確認を中止"),onCancel,Modifier.fillMaxWidth().testTag("statement-cancel-preview"),compact=true,enabled=!busy && !saving)
}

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
            trial.blockerCount==0->word("导入后可直接核实整期清单","取込後に期間全体の明細を確認できます")
            else->word("需先处理 ${trial.blockerCount} 项","${trial.blockerCount} 件の確認が先に必要です")
        },13,Modifier.testTag("statement-guide-estimate"),color=t.accent)
        trial?.issues?.map{it.text}?.distinct()?.forEach{YText(it,12,color=t.warm)}
    }
}

@Composable internal fun StatementInfoFacts(info:StatementInfo,showTitle:Boolean=true) {
    if(showTitle)YText(word("独立账单补充资料","独立した請求補足資料"),14)
    fun money(value:FileMoney?)=value?.let{receiptCurrencyText(it.amount,it.currency)}
    val unknown=word("未知","不明")
    val scope=when(info.scope){"whole_period"->word("整期账单","請求期間全体");"single_installment"->word("单个期次","個別の支払回");else->word("范围未说明","範囲の記載なし")}
    val status=when(info.status){"confirmed"->word("确定","確定");"provisional"->word("暂定","暫定");"unspecified"->word("原件未说明","原本に記載なし");else->word("未提供状态","状態の情報なし")}
    YText(listOfNotNull(scope,info.original_period,status).joinToString(" · "),14)
    RecordFacts(listOfNotNull(info.period_from?.let{word("原账期","元の請求期間") to "$it — ${info.period_to?:"…"}"},
        info.closing_date?.let{word("结账日","締日") to it},
        word("应付组成","請求内訳") to when(info.components_complete){true->word("完整","全件あり");false->word("待补","要補完");null->unknown}))
    RecordFacts(listOf(word("本金","元金") to (money(info.principal)?:unknown),word("费用","手数料") to (money(info.fees)?:unknown),word("账单合计","請求合計") to (money(info.total)?:unknown),word("还款日","返済日") to (info.payment_date?:unknown)))
}

@Composable internal fun componentLabel(kind:String)=when(kind) {
    "purchase"->word("消费","利用");"installment"->word("分期","分割");"revolving"->word("循环","リボ")
    "interest"->word("利息","利息");"fee"->word("费用","手数料");"carryover"->word("往期结转","前期繰越")
    "credit"->word("抵减","差引");else->word("其他","その他")
}

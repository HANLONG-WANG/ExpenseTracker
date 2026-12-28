package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.math.BigInteger
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

private data class BalanceEvidence(val accounts:Map<String,AccountBalances> = emptyMap(),val statements:StatementEvidence?=null) {
    val reviews get()=statements?.reviews.orEmpty()
}
private val LocalEvidence=compositionLocalOf { BalanceEvidence() }
private val LocalReview=compositionLocalOf<(String)->Unit> { {} }
private val LocalAddRecord=compositionLocalOf<(AccountEntity,EntryKind)->Unit> { {_,_->} }
private val LocalOpenEvidence=compositionLocalOf<(StatementImportSeed)->Unit> { {} }

@Composable internal fun BalanceEvidenceHost(s:BookSnapshot,vm:AppViewModel,enabled:Boolean,onAdd:(AccountEntity,EntryKind)->Unit,
    onEvidence:(StatementImportSeed)->Unit,onReview:(String)->Unit,content:@Composable ()->Unit) {
    val accountIds=remember(s.accounts){s.accounts.map{it.id}.toSet()}
    val evidence=if(enabled) key(s.book.id,accountIds){
        val dao=vm.repository.db.fileWorkflowDao()
        val finance by vm.financialState.collectAsStateWithLifecycle()
        val graph=finance?.takeIf{it.book.id==s.book.id}
        val flow=remember(s,graph){
            combine(dao.statements(s.book.id),dao.decisions(s.book.id),dao.observations(s.book.id),dao.noActivity(s.book.id)){b,d,o,declarations->
                val reviews=if(b.isEmpty())emptyList() else s.reviewStatements(b,d)
                val balances=s.compareBalances(reviews,o,graph)
                BalanceEvidence(balances,StatementEvidence(s,reviews,graph,declarations,balances))
            }.flowOn(Dispatchers.Default)
        }
        flow.collectAsStateWithLifecycle(BalanceEvidence()).value
    }else BalanceEvidence()
    CompositionLocalProvider(LocalEvidence provides evidence,LocalAddRecord provides onAdd,LocalOpenEvidence provides onEvidence,LocalReview provides onReview,content=content)
}

@Composable internal fun statementEvidence()=LocalEvidence.current.statements
@Composable internal fun balanceReviewProjections()=LocalEvidence.current.reviews
@Composable internal fun balanceGapLabel(a:AccountEntity)=LocalEvidence.current.accounts[a.id]?.gap?.let{
    comparisonDirection(requireNotNull(it.reading.difference),a)
}
@Composable internal fun balanceGapAccounts()=LocalEvidence.current.accounts.filterValues{it.gap!=null}.keys

private fun BigInteger.amount(a:AccountEntity):String {
    val c=Currency.valueOf(a.currency)
    return (if(signum()<0)"−"else "")+c.symbol+DecimalFormat(if(c.scale==0)"#,##0" else "#,##0.00",DecimalFormatSymbols(Locale.JAPAN)).format(abs().toBigDecimal(c.scale))
}
@Composable private fun comparisonDirection(delta:BigInteger, account:AccountEntity):String = when(delta.signum()) {
    -1 -> word("实际比账面少 ","実際は帳簿より少ない ")+delta.abs().amount(account)
    1 -> word("实际比账面多 ","実際は帳簿より多い ")+delta.amount(account)
    else -> word("与账面相符","帳簿と一致")
}
@Composable private fun BalanceBasis.label()=when(this){
    BalanceBasis.FUNDS->word("账户余额","口座残高")
    BalanceBasis.PRINCIPAL->word("剩余本金","未返済元金")
    BalanceBasis.DUE->word("本期应还总额","当期請求総額")
}
@Composable private fun ReadingPoint.label()=when(this){
    ReadingPoint.OPEN->word("日初","日初")
    ReadingPoint.CLOSE->word("日终","日末")
    ReadingPoint.TIME->word("具体时间","時刻を指定")
    ReadingPoint.AFTER->word("行后","取引後")
}

@Composable internal fun BalanceRow(a:AccountEntity,r:BalanceReading,highlight:Boolean=false,manual:Boolean=false,showTitle:Boolean=true) {
    val t=LocalYohaku.current
    val title=if(highlight)word("从这笔开始对不上","ここから一致しません") else r.basis.label()
    val frame=when(t.id){
        "objects"->Modifier.background(if(highlight)Color(0xffffe0ba)else t.surface,RoundedCornerShape(12.dp))
            .border(1.dp,if(highlight)t.warm else t.line,RoundedCornerShape(12.dp)).padding(12.dp)
        "journal"->Modifier.drawBehind{drawLine(if(highlight)t.warm else t.line,Offset(0f,size.height),Offset(size.width,size.height),
            (if(highlight)2 else 1).dp.toPx())}.padding(vertical=9.dp)
        else->Modifier.drawBehind{drawLine(if(highlight)t.ink else t.line,Offset.Zero,Offset(0f,size.height),
            (if(highlight)5 else 1).dp.toPx())}.padding(start=10.dp,top=5.dp,bottom=5.dp)
    }
    val source=if(manual)word("实际","実際") else if(r.derived)word("按官方明细推算","公式明細から計算") else word("官方明细","公式明細")
    Column(Modifier.fillMaxWidth().then(if(highlight)Modifier.testTag("balance-first-row")else Modifier).then(frame),
        verticalArrangement=Arrangement.spacedBy(3.dp)){
        if(showTitle)YText(title,15,bold=highlight,color=if(highlight)t.warm else t.ink)
        val point=if(r.basis==BalanceBasis.DUE)r.paymentDate?.let{" · "+word("扣款","引落")+" "+md(it)}.orEmpty() else " · "+r.point.label()+r.time?.let{" "+it}.orEmpty()
        YText(md(r.date)+point+if(r.label.isBlank())"" else " · "+r.label,12)
        val book=word("账面","帳簿")
        val unknown=word("无法比较","比較できません")
        if(t.id=="magazine")Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Column(Modifier.weight(1f)){YText(source,t.type.label,color=t.muted);YText(r.source.amount(a),17,number=true)}
            Column(Modifier.weight(1f)){YText(book,t.type.label,color=t.muted);YText(r.ledger?.amount(a)?:unknown,17,number=r.ledger!=null)}
        }else{
            YText("$source  "+r.source.amount(a),16)
            YText("$book  "+(r.ledger?.amount(a)?:unknown),14)
        }
        r.difference?.let{YText(comparisonDirection(it,a),14,color=if(it.signum()!=0)t.warm else t.muted)}
    }
}

@Composable internal fun BalanceGapActions(a:AccountEntity) {
    val evidence=LocalEvidence.current
    val gap=evidence.accounts[a.id]?.gap?:return
    val r=gap.reading
    val delta=requireNotNull(r.difference)
    val question=comparisonDirection(delta,a)
    val p=evidence.reviews.find{it.batch.id==gap.batchId}
    val note="$question · ${r.date}"
    val target=p?.evidenceTarget(note,r.rowId)?:StatementImportSeed(a.bookId,a.id,note,from=r.date,to=r.date)
    val open=LocalOpenEvidence.current
    val review=LocalReview.current
    val add=LocalAddRecord.current
    var choose by rememberSaveable(a.id){mutableStateOf(false)}
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth().testTag("balance-gap-"+a.id),verticalArrangement=Arrangement.spacedBy(5.dp)){
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically){
            YText(question+" · "+md(r.date),16,Modifier.weight(1f,false),bold=true,color=t.warm)
            YInfo(word("余额差异","残高の差"),word("资金预测仍按账面余额计算，补齐记录后会一起更新。","資金予測は帳簿残高から計算します。記録を補うと一緒に更新されます。"))
        }
        val moment=if(r.basis==BalanceBasis.DUE)r.basis.label()+r.paymentDate?.let{" · "+word("扣款日 ","引落日 ")+md(it)}.orEmpty() else r.point.label()+r.time?.let{" "+it}.orEmpty()
        YText(gap.sourceName+" · "+moment,t.type.label,color=t.muted)
        YActionRow {
            if(p!=null)YButton(word("查看官方明细","公式明細を見る"),{review(p.batch.id)},Modifier.testTag("balance-gap-review"),primary=true)
            YButton(statementUploadLabel(a.type),{open(target)},Modifier.testTag("balance-gap-image"),primary=p==null)
            if(a.active)YLink(word("补记交易","取引を追加"),{choose=true},Modifier.testTag("balance-gap-add"))
        }
    }
    if(choose)YSheet(word("补记交易","取引を追加"),{choose=false}){
        val kinds=when(a.type){
            "LOAN"->listOf(EntryKind.BORROWING,EntryKind.REPAYMENT)
            "CREDIT"->listOf(EntryKind.EXPENSE,EntryKind.REPAYMENT)
            else->listOf(EntryKind.EXPENSE,EntryKind.INCOME,EntryKind.TRANSFER)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            kinds.forEach{kind->YButton(entryKindName(kind),{choose=false;add(a,kind)},Modifier.weight(1f))}
        }
    }
}

/** Balances the user has read off a bank app or passbook, newest first. */
@Composable internal fun AccountBalanceHistory(a:AccountEntity,vm:AppViewModel,onClose:()->Unit) {
    val notes=LocalEvidence.current.accounts[a.id]?.observations.orEmpty().asReversed()
    var edit by rememberSaveable(a.id){mutableStateOf(false)}
    var removing by rememberSaveable(a.id){mutableStateOf<String?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    if(edit){ActualBalanceEditor(a,vm){edit=false};return}
    YSheet(word("实际余额记录","実際の残高の記録"),onClose){
        if(notes.isEmpty())YEmpty(word("还没有记录","記録はまだありません"),inline=true)
        notes.forEach{(note,r)->
            Row(Modifier.fillMaxWidth().testTag("balance-observation-${note.id}"),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Box(Modifier.weight(1f)){BalanceRow(a,r,manual=true)}
                YMenuButton(word("${md(r.date)} 的记录","${md(r.date)} の記録"),listOf(YMenuItem(word("删除","削除"),"balance-observation-remove",danger=true){removing=note.id}))
            }
            if(removing==note.id){
                YText(word("删除这条余额记录？账面不会改变。","この残高の記録を削除しますか？帳簿は変わりません。"),LocalYohaku.current.type.body)
                YActionRow {
                    YButton(word("保留","残す"),{removing=null})
                    YButton(word("删除","削除"),{vm.execute(onSuccess={removing=null}){vm.repository.db.fileWorkflowDao().deleteObservation(a.bookId,note.id)}},Modifier.testTag("balance-observation-remove-confirm"),danger=true,enabled=!busy)
                }
            }
        }
        YButton(word("记录实际余额","実際の残高を記録"),{edit=true},Modifier.fillMaxWidth().testTag("balance-observation-new"),primary=true)
    }
}

@Composable private fun ActualBalanceEditor(a:AccountEntity,vm:AppViewModel,onClose:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    val bankApp=word("银行 App","銀行アプリ");val passbook=word("存折","通帳")
    var date by rememberSaveable{mutableStateOf(today.toString())}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    var paymentDate by rememberSaveable{mutableStateOf(today.toString())}
    var source by rememberSaveable{mutableStateOf(bankApp)}
    var other by rememberSaveable{mutableStateOf("")}
    var amount by rememberSaveable{mutableStateOf("")}
    var basis by rememberSaveable{mutableStateOf(a.balanceBasis())}
    var point by rememberSaveable{mutableStateOf(ReadingPoint.CLOSE)}
    // The date field turns into date and time once a clock time is what the balance refers to.
    var time by rememberSaveable{mutableStateOf(java.time.LocalTime.now(vm.repository.clock).toString().take(5))}
    GuardFormChanges(date,paymentDate,source,other,amount,basis,point,time)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val targets=remember{FormTargets()}
    YSheet(word("记录实际余额","実際の残高を記録"),onClose){
        YText(a.name,15)
        if(a.type=="CREDIT")YSelect(word("金额类型","金額の種類"),basis,listOf(BalanceBasis.PRINCIPAL,BalanceBasis.DUE).map{it to it.label()},
            {basis=it;if(it==BalanceBasis.DUE)point=ReadingPoint.CLOSE},info=word("“本期应还总额”填这个扣款日的账单总额，含息费，不减去已付金额。","「当期請求総額」には、この引落日の請求合計を入力します。利息・手数料を含み、支払済みの金額は引きません。"))
        YField(basis.label()+" · "+a.currency,amount,{amount=it},targets.at("amount"),numeric=true,inputTag="balance-observation-amount")
        Column(targets.at("date")){YDateFields(listOfNotNull(if(point==ReadingPoint.TIME)YDateField("date",word("日期与时间","日付と時刻"),date+"T"+time)else YDateField("date",word("日期","日付"),date),
            if(basis==BalanceBasis.DUE)YDateField("payment",word("扣款日","引落日"),paymentDate,upcoming=true)else null),owner,{owner=it},
            {field,v->if(field=="payment")paymentDate=v else{date=v.substringBefore("T");if("T" in v)time=v.substringAfter("T").take(5)}})}
        if(basis!=BalanceBasis.DUE)YSelect(word("余额时点","残高の時点"),point,listOf(ReadingPoint.CLOSE,ReadingPoint.OPEN,ReadingPoint.TIME).map{it to it.label()},{point=it})
        YSelect(word("来源","出典"),source,listOf(bankApp,passbook,"").map{it to it.ifEmpty{word("其他","その他")}},{source=it},Modifier.testTag("balance-observation-source"))
        if(source.isEmpty())YField(word("来源名称","出典名"),other,{other=it},targets.at("source"),inputTag="balance-observation-source-other")
        val origin=source.ifEmpty{other}
        val currency=Currency.valueOf(a.currency)
        val value=runCatching{if(basis==BalanceBasis.DUE)Money.parse(amount,currency)else Money.parseSigned(amount,currency)}.getOrNull()
        val gaps=buildList {
            if(value==null)add(FormGap("amount",if(amount.isBlank())basis.label()else word("有效的金额","正しい金額")))
            if(date<a.openingDate||date>today.toString())add(FormGap("date",word("${a.openingDate} 到今天之间的日期","${a.openingDate} から今日までの日付")))
            if(origin.isBlank())add(FormGap("source",word("来源名称","出典名")))
        }
        FormGapHint(gaps,targets)
        YButton(word("保存","保存"),{vm.execute(onSuccess=onClose){
            vm.repository.saveBalanceObservation(a,date,point,time,basis,requireNotNull(value),origin,paymentDate)
        }},Modifier.fillMaxWidth().testTag("balance-observation-save"),primary=true,enabled=!busy&&gaps.isEmpty())
    }
}

@Composable internal fun StatementBalances(s:BookSnapshot,a:AccountEntity,p:StatementReviewProjection,vm:AppViewModel,onRow:(String)->Unit) {
    val evidence=LocalEvidence.current.accounts[a.id]?:return
    val batch=evidence.batches[p.batch.id]?:return
    if(batch.readings.isEmpty())return
    var expanded by rememberSaveable(p.batch.id){mutableStateOf(false)}
    var exhausted by remember(batch,evidence.suggestedOpening){mutableStateOf(false)}
    var preview by rememberSaveable(p.batch.id){mutableStateOf(false)}
    val proposal=evidence.suggestedOpening.takeIf{evidence.openingBatch==p.batch.id}
    ThemeAuditPanel(if(batch.readings.all{it.basis==BalanceBasis.DUE})word("本期应还总额","今回の請求総額")else word("余额对照","残高の照合"),Modifier.testTag("balance-comparison")){
        YText(a.name+" · "+a.currency,12)
        batch.firstRow?.let{row->
            BalanceRow(a,row,true)
            row.rowId?.let{id->YLink(word("核对这笔","この明細を照合"),{onRow(id)})}
        }
        batch.interval?.let{(from,to)->
            YText(word("待核区间","要確認の期間")+"  "+from+" — "+to,15,Modifier.testTag("balance-interval"),color=LocalYohaku.current.warm)
        }
        val principal=batch.readings.filter{it.basis!=BalanceBasis.DUE}
        val brief=principal.lastOrNull{it.ledger!=null}?:principal.lastOrNull()
        brief?.takeUnless{it==batch.firstRow}?.let{BalanceRow(a,it)}
        batch.readings.filter{it.basis==BalanceBasis.DUE}.forEach{BalanceRow(a,it,showTitle=principal.isNotEmpty())}
        val rest=principal.filter{it!=brief && it!=batch.firstRow}
        if(rest.isNotEmpty())YLink(if(expanded)word("收起余额明细","残高明細を閉じる")else word("逐笔余额","取引ごとの残高"),{expanded=!expanded})
        if(expanded)rest.forEach{BalanceRow(a,it)}
        if(proposal!=null){
            YText(word("差额早于最早的官方明细。可能是期初有误，也可能缺少更早的记录。","差は最古の公式明細より前にあります。期首残高の誤りか、それ以前の記録漏れの可能性があります。"),13)
            YToggle(word("已查过，没有更早的记录可补","確認済み。補える以前の記録はない"),exhausted,{exhausted=it},Modifier.testTag("balance-evidence-exhausted"))
            if(exhausted)YButton(word("修正期初余额","期首残高を修正"),{preview=true},Modifier.fillMaxWidth().testTag("balance-opening-preview"),primary=true)
        }
    }
    if(preview && exhausted && proposal!=null)YSheet(word("修正期初余额","期首残高を修正"),{preview=false}){
        val currency=Currency.valueOf(a.currency)
        val anchor=batch.readings.first{!it.derived && it.basis!=BalanceBasis.DUE}
        val observed=requireNotNull(anchor.ledger)
        val targets=remember(proposal){FormTargets()}
        var opening by rememberSaveable(proposal){mutableStateOf(Money(currency,proposal).decimal.toPlainString())}
        GuardFormChanges(opening)
        val busy by vm.busy.collectAsStateWithLifecycle()
        val value=runCatching{Money.parseSigned(opening,currency).minor}.getOrNull()
        val shift=value?.let{BigInteger.valueOf(it)-BigInteger.valueOf(a.openingMinor)}
        RecordFacts(listOf(word("官方明细","公式明細") to p.file.source,
            word("依据","根拠") to md(anchor.date)+" · "+anchor.point.label()+" "+anchor.source.amount(a),
            word("已核对","照合済み") to word("${evidence.earliestCoveredDate} 起 ${evidence.openingRows} 笔","${evidence.earliestCoveredDate} から ${evidence.openingRows} 件")))
        YField(word("期初余额","期首残高")+" · "+a.currency,opening,{opening=it},targets.at("opening"),numeric=true,inputTag="balance-opening-amount",
            info=word("${a.openingDate} 开始前的余额。","${a.openingDate} の開始前の残高。"))
        if(value==null)FormGapHint(listOf(FormGap("opening",if(opening.isBlank())word("期初余额","期首残高")else word("有效的金额","正しい金額"))),targets)
        if(shift!=null)RecordFacts(listOf(word("期初余额","期首残高") to Money(currency,a.openingMinor).display()+" → "+Money(currency,value).display(),
            word("之后每天的余额","以降の毎日の残高") to (if(shift.signum()>0)"+"else "")+shift.amount(a),
            word("${md(anchor.date)} 账面余额","${md(anchor.date)} の帳簿残高") to observed.amount(a)+" → "+(observed+shift).amount(a)))
        if(value!=null)OpeningFundingPreview(s,a,value,vm){
            YButton(word("保存期初余额","期首残高を保存"),{vm.execute(onSuccess={preview=false}){
                vm.repository.withOpeningProof(OpeningProof(a,p.batch.id,batch,proposal)){vm.repository.saveAccount(s.book.id,a.name,AccountType.valueOf(a.type),currency,Money(currency,value),a.openingDate,a.id)}
            }},Modifier.fillMaxWidth().testTag("balance-edit-opening"),primary=true,enabled=!busy&&value!=a.openingMinor)
        }
    }
}

@Composable private fun OpeningFundingPreview(s:BookSnapshot,a:AccountEntity,proposed:Long,vm:AppViewModel,edit:@Composable ()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    val graph by vm.financialState.collectAsStateWithLifecycle()
    val finance=graph?.takeIf{it.book.id==s.book.id}
    if(finance==null){YProgress();return}
    val revision by vm.referenceRates.cacheRevision.collectAsStateWithLifecycle()
    val risks by produceState<List<Pair<CashAccountRisk,CashAccountRisk>>?>(null,s,finance,proposed,today,revision){
        val rates=vm.referenceRates.store.referenceRateCache().rates
        value=kotlinx.coroutines.withContext(Dispatchers.Default){
            fun outlook(snapshot:BookSnapshot):List<CashAccountRisk> {
                val stale=finance.plans.filter{it.active&&vm.repository.financialPredictionStale(snapshot,finance,it)}.map{it.id}.toSet()
                return snapshot.cashTimeline(finance,today,today.plusDays(90),stale,rates).accountRisks()
            }
            val after=s.copy(accounts=s.accounts.map{if(it.id==a.id)it.copy(openingMinor=proposed)else it})
            outlook(s).zip(outlook(after)).filter{(old,new)->old.opening.account.id==a.id||old!=new}
        }
    }
    YText(word("未来 90 天要准备","今後90日間に必要な金額"),15,bold=true)
    val changes=risks
    if(changes==null)YProgress()
    else if(changes.isEmpty())YText(word("现有扣款安排下，付款账户的预计缺口不变。","現在の引落予定では、引落口座の予測不足額は変わりません。"),12)
    else changes.forEach{(old,new)->
        val bank=old.opening.account
        YText(bank.name,13)
        RecordFacts(listOf(word("当前账面","現在の帳簿残高") to
            (outlookAmount(bank.currency,old.opening.actualMinor)+" → "+outlookAmount(bank.currency,new.opening.actualMinor)),
            word("最多还差","最大の不足額") to
            (outlookAmount(bank.currency,old.maximumGapMinor,old.estimated)+" → "+outlookAmount(bank.currency,new.maximumGapMinor,new.estimated))))
    }
    if(changes!=null)edit()
}

@Composable internal fun bankBalanceStatus(a:AccountEntity):String {
    val balances=LocalEvidence.current.accounts[a.id]
    val last=(balances?.batches.orEmpty().values.flatMap{it.readings}+balances?.observations.orEmpty().map{it.second})
        .filter{it.basis==BalanceBasis.FUNDS&&it.difference!=null}
        .maxWithOrNull(compareBy<BalanceReading>{it.date}.thenBy{it.point==ReadingPoint.CLOSE}.thenBy{it.point!=ReadingPoint.OPEN}.thenBy{it.time.orEmpty()})
        ?:return word("余额待核","残高未照合")
    val delta=requireNotNull(last.difference)
    if(delta.signum()==0)return word("已与 ${last.date} 余额对上","${last.date} の残高と一致")
    val interval=balances?.batches.orEmpty().values.firstOrNull{last in it.readings}?.interval
    return (interval?.let{it.first+" — "+it.second}?:last.date)+" · "+comparisonDirection(delta,a)
}

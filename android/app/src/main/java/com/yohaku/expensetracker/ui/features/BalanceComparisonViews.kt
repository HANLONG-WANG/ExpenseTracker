package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
    it.reading.basis.label()+" · "+comparisonDirection(requireNotNull(it.reading.difference),a)
}
@Composable internal fun balanceGapAccounts()=LocalEvidence.current.accounts.filterValues{it.gap!=null}.keys

private fun BigInteger.amount(a:AccountEntity):String {
    val c=Currency.valueOf(a.currency)
    return (if(signum()<0)"−"else "")+c.symbol+DecimalFormat(if(c.scale==0)"#,##0" else "#,##0.00",DecimalFormatSymbols(Locale.JAPAN)).format(abs().toBigDecimal(c.scale))
}
@Composable private fun comparisonDirection(delta:BigInteger, account:AccountEntity):String = when(delta.signum()) {
    -1 -> word("观察值低于账面","観察値が帳簿より少ない")+" "+delta.amount(account)
    1 -> word("观察值高于账面","観察値が帳簿より多い")+" +"+delta.amount(account)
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
    ReadingPoint.TIME->word("日内时刻","日中の時刻")
    ReadingPoint.AFTER->word("行后","取引後")
}

@Composable internal fun BalanceRow(a:AccountEntity,r:BalanceReading,highlight:Boolean=false,manual:Boolean=false,showTitle:Boolean=true) {
    val t=LocalYohaku.current
    val title=if(highlight)word("首个可证不一致行","最初に差を確認できる明細") else r.basis.label()
    val frame=when(t.id){
        "objects"->Modifier.background(if(highlight)Color(0xffffe0ba)else t.surface,RoundedCornerShape(12.dp))
            .border(1.dp,if(highlight)t.warm else t.line,RoundedCornerShape(12.dp)).padding(12.dp)
        "journal"->Modifier.drawBehind{drawLine(if(highlight)t.warm else t.line,Offset(0f,size.height),Offset(size.width,size.height),
            (if(highlight)2 else 1).dp.toPx())}.padding(vertical=9.dp)
        else->Modifier.drawBehind{drawLine(if(highlight)t.ink else t.line,Offset.Zero,Offset(0f,size.height),
            (if(highlight)5 else 1).dp.toPx())}.padding(start=10.dp,top=5.dp,bottom=5.dp)
    }
    val source=if(manual)word("手输观察","手入力") else if(r.derived)word("按原件推算","原本から計算") else word("原件","原本")
    Column(Modifier.fillMaxWidth().then(if(highlight)Modifier.testTag("balance-first-row")else Modifier).then(frame),
        verticalArrangement=Arrangement.spacedBy(3.dp)){
        if(showTitle)YText(title,15,bold=highlight,color=if(highlight)t.warm else t.ink)
        val point=if(r.basis==BalanceBasis.DUE)r.paymentDate?.let{" · "+word("扣款","引落")+" "+it}.orEmpty() else " · "+r.point.label()+r.time?.let{" "+it}.orEmpty()
        YText(r.date+point+if(r.label.isBlank())"" else " · "+r.label,12)
        val book=word("账面","帳簿")
        val unknown=word("待核","要確認")
        if(t.id=="magazine")Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Column(Modifier.weight(1f)){YText(source,11);YText(r.source.amount(a),17,number=true)}
            Column(Modifier.weight(1f)){YText(book,11);YText(r.ledger?.amount(a)?:unknown,17,number=r.ledger!=null)}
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
    val question=r.basis.label()+" · "+comparisonDirection(delta,a)
    val p=evidence.reviews.find{it.batch.id==gap.batchId}
    val note="$question · ${r.date}"
    val target=p?.evidenceTarget(note,r.rowId)?:StatementImportSeed(a.bookId,a.id,note,from=r.date,to=r.date)
    val open=LocalOpenEvidence.current
    val review=LocalReview.current
    val add=LocalAddRecord.current
    var choose by rememberSaveable(a.id){mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().testTag("balance-gap-"+a.id),verticalArrangement=Arrangement.spacedBy(5.dp)){
        YText(question,16,bold=true,color=LocalYohaku.current.warm)
        val moment=if(r.basis==BalanceBasis.DUE)r.paymentDate?.let{word("扣款日 ","引落日 ")+it}.orEmpty() else r.point.label()+r.time?.let{" "+it}.orEmpty()
        YText(r.date+" "+moment+" · "+gap.sourceName+" · "+word("预测从账面起算","予測は帳簿残高から計算"),12)
        YActionRow {
            YLink(statementUploadLabel(a.type),{open(target)},Modifier.testTag("balance-gap-image"))
            if(p!=null)YLink(word("查看原流水并补记","元明細を見て追加記録"),{review(p.batch.id)})
            if(a.active)YLink(word("补记真实交易","実際の取引を追加"),{choose=true},Modifier.testTag("balance-gap-add"))
        }
    }
    if(choose)YSheet(word("补记真实交易","実際の取引を追加"),{choose=false}){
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

@Composable internal fun AccountBalanceEvidence(a:AccountEntity,vm:AppViewModel,otherActions:@Composable ()->Unit={}) {
    val account=LocalEvidence.current.accounts[a.id]
    BalanceGapActions(a)
    var history by rememberSaveable(a.id){mutableStateOf(false)}
    var edit by rememberSaveable(a.id){mutableStateOf(false)}
    var removeId by rememberSaveable(a.id){mutableStateOf<String?>(null)}
    YActionRow {
        YLink(word("手输余额与观察记录","残高の手入力・観察記録"),{history=true},Modifier.testTag("balance-observations"))
        otherActions()
    }
    if(history&&!edit)YSheet(word("余额观察","残高の観察記録"),{history=false}){
        account?.observations.orEmpty().asReversed().forEach{(note,r)->
            BalanceRow(a,r,manual=true)
            if(r.ledger==null)YText(word("此时点或请款口径尚无可比账面数。","この時点・請求範囲と比較できる帳簿額は未確定です。"),12)
            if(removeId==note.id){
                YActionRow {
                    YButton(word("确认移除此观察","この観察記録を削除する"),{vm.execute(onSuccess={removeId=null}){vm.repository.db.fileWorkflowDao().deleteObservation(a.bookId,note.id)}})
                    YButton(word("保留","残す"),{removeId=null})
                }
            }else YLink(word("移除此观察","この観察記録を削除"),{removeId=note.id})
        }
        YButton(word("记录一次观察","観察値を記録"),{edit=true},Modifier.fillMaxWidth().testTag("balance-observation-new"),primary=true)
    }
    if(edit)ObservationEditor(a,vm){edit=false}
}

@Composable private fun ObservationEditor(a:AccountEntity,vm:AppViewModel,onClose:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    var date by rememberSaveable{mutableStateOf(today.toString())}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    var paymentDate by rememberSaveable{mutableStateOf(today.toString())}
    var source by rememberSaveable{mutableStateOf("")}
    var amount by rememberSaveable{mutableStateOf("")}
    var basis by rememberSaveable{mutableStateOf(a.balanceBasis())}
    var point by rememberSaveable{mutableStateOf(ReadingPoint.CLOSE)}
    var time by rememberSaveable{mutableStateOf("")}
    val busy by vm.busy.collectAsStateWithLifecycle()
    YSheet(word("记录余额观察","残高の観察値を記録"),onClose){
        YText(a.name+" · "+a.currency,15)
        if(a.type=="CREDIT")YSelect(word("观察口径","観察する金額"),basis,listOf(BalanceBasis.PRINCIPAL,BalanceBasis.DUE).map{it to it.label()},
            {basis=it;if(it==BalanceBasis.DUE)point=ReadingPoint.CLOSE})
        else YText(basis.label(),14)
        if(basis==BalanceBasis.DUE)YText(word("填指定扣款日的请款合计，含息费、未扣除付款。","指定引落日の利息・手数料込み、支払充当前の請求合計を記入。"),12)
        YDateFields(listOfNotNull(YDateField("date",word("观察日","観察日"),date),
            if(basis==BalanceBasis.DUE)YDateField("payment",word("扣款日","引落日"),paymentDate)else null),owner,{owner=it},
            {field,v->if(field=="date")date=v else paymentDate=v})
        if(basis!=BalanceBasis.DUE)YSelect(word("余额时点","残高の時点"),point,listOf(ReadingPoint.OPEN,ReadingPoint.CLOSE,ReadingPoint.TIME).map{it to it.label()},{point=it})
        if(point==ReadingPoint.TIME)YField(word("原件当地时间 HH:mm","原本の現地時刻 HH:mm"),time,{time=it})
        YField(word("来源（如银行 App）","出典（銀行アプリなど）"),source,{source=it},inputTag="balance-observation-source")
        YField(basis.label()+" · "+a.currency,amount,{amount=it},inputTag="balance-observation-amount")
        YButton(word("保存观察","観察値を保存"),{vm.execute(onSuccess=onClose){
            val currency=Currency.valueOf(a.currency)
            val value=if(basis==BalanceBasis.DUE)Money.parse(amount,currency)else Money.parseSigned(amount,currency)
            vm.repository.saveBalanceObservation(a,date,point,time,basis,value,source,paymentDate)
        }},Modifier.fillMaxWidth().testTag("balance-observation-save"),primary=true,enabled=!busy&&source.isNotBlank()&&amount.isNotBlank())
    }
}

@Composable internal fun StatementBalances(s:BookSnapshot,a:AccountEntity,p:StatementReviewProjection,vm:AppViewModel,onRow:(String)->Unit) {
    val evidence=LocalEvidence.current.accounts[a.id]?:return
    val batch=evidence.batches[p.batch.id]?:return
    if(batch.readings.isEmpty())return
    var expanded by rememberSaveable(p.batch.id){mutableStateOf(false)}
    var exhausted by remember(batch,evidence.suggestedOpening){mutableStateOf(false)}
    var preview by rememberSaveable(p.batch.id){mutableStateOf(false)}
    var editor by rememberSaveable(p.batch.id){mutableStateOf(false)}
    val proposal=evidence.suggestedOpening.takeIf{evidence.openingBatch==p.batch.id}
    ThemeAuditPanel(if(batch.readings.all{it.basis==BalanceBasis.DUE})word("本期应还总额","今回の請求総額")else word("余额对照","残高の照合"),Modifier.testTag("balance-comparison"),caption=word("对照","照合")){
        YText(a.name+" · "+a.currency,12)
        batch.firstRow?.let{row->
            BalanceRow(a,row,true)
            row.rowId?.let{id->YLink(word("核对此行与账本分录","この明細と帳簿記録を照合"),{onRow(id)})}
        }
        batch.interval?.let{(from,to)->
            YText(word("待核区间","要確認の期間")+"  "+from+" — "+to,15,Modifier.testTag("balance-interval"),color=LocalYohaku.current.warm)
        }
        val principal=batch.readings.filter{it.basis!=BalanceBasis.DUE}
        val brief=principal.lastOrNull{it.ledger!=null}?:principal.lastOrNull()
        brief?.takeUnless{it==batch.firstRow}?.let{BalanceRow(a,it)}
        batch.readings.filter{it.basis==BalanceBasis.DUE}.forEach{BalanceRow(a,it,showTitle=principal.isNotEmpty())}
        val rest=principal.filter{it!=brief && it!=batch.firstRow}
        if(rest.isNotEmpty())YLink(if(expanded)word("收起余额明细","残高明細を閉じる")else word("逐行查看余额","取引ごとの残高を見る"),{expanded=!expanded})
        if(expanded)rest.forEach{BalanceRow(a,it)}
        if(proposal!=null){
            YText(word("最早流水前已存在同额差异。请先查找可补记或更正的凭据。","最古の明細より前から同額の差があります。追加・訂正できる証憑を先に確認してください。"),13)
            YToggle(word("已查找，没有其他凭据可补记或更正","確認済み。追加・訂正できるほかの証憑はない"),exhausted,{exhausted=it},Modifier.testTag("balance-evidence-exhausted"))
            if(exhausted)YButton(word("预览建议期初","期首残高の提案を確認"),{preview=true},Modifier.fillMaxWidth().testTag("balance-opening-preview"),primary=true)
        }
    }
    if(preview && exhausted && proposal!=null && !editor)YSheet(word("建议期初预览","期首残高の変更プレビュー"),{preview=false}){
        val shift=requireNotNull(batch.openingShift)
        val anchor=batch.readings.first{!it.derived && it.basis!=BalanceBasis.DUE}
        YText(a.name+" · "+p.file.source,16)
        YText(anchor.date+" · "+anchor.point.label()+" "+anchor.source.amount(a)+" · "+
            word("自 ${evidence.earliestCoveredDate} 起已核对 ${evidence.openingRows} 行","${evidence.earliestCoveredDate} から連続 ${evidence.openingRows} 件を照合済み"),13)
        YText(word("只能定位差额早于最早流水，仍无法断定期初填错。","差が最古の明細より前にあることまで分かります。期首残高が誤りかは特定できません。"),12)
        if(s.book.startDate!=a.openingDate)YText(word("建账日","帳簿の開始日")+" "+s.book.startDate,12)
        val before=Money(Currency.valueOf(a.currency),a.openingMinor).display()
        val after=Money(Currency.valueOf(a.currency),proposal).display()
        RecordFacts(listOf(word("原期初 → 建议期初","元の期首残高 → 提案額") to "$before → $after",
            word("历史余额平移","過去の残高の移動額") to (a.openingDate+" ～  "+shift.amount(a))))
        val observed=requireNotNull(anchor.ledger)
        YText(anchor.date+" · "+word("账面余额","帳簿残高")+"  "+observed.amount(a)+" → "+(observed+shift).amount(a),13)
        OpeningFundingPreview(s,a,proposal,vm){
            YButton(word("去账户编辑","口座編集へ"),{editor=true},Modifier.fillMaxWidth().testTag("balance-edit-opening"),primary=true)
        }
    }
    if(editor && exhausted && proposal!=null)AccountEditor(s,vm,{editor=false;preview=false},a.id,openingProof=OpeningProof(a,p.batch.id,batch,proposal))
}

@Composable private fun OpeningFundingPreview(s:BookSnapshot,a:AccountEntity,proposed:Long,vm:AppViewModel,edit:@Composable ()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    val graph by vm.financialState.collectAsStateWithLifecycle()
    val finance=graph?.takeIf{it.book.id==s.book.id}
    if(finance==null){YText(word("正在读取备款安排…","資金準備の予定を読込中…"),12);return}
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
    YText(word("未来 90 天备款","今後90日間の資金準備"),15,bold=true)
    val changes=risks
    if(changes==null)YText(word("正在计算…","計算中…"),12)
    else if(changes.isEmpty())YText(word("现有扣款安排下，付款账户的预计缺口不变。","現在の引落予定では、引落口座の予測不足額は変わりません。"),12)
    else changes.forEach{(old,new)->
        val bank=old.opening.account
        YText(bank.name,13)
        RecordFacts(listOf(word("当前账面","現在の帳簿残高") to
            (outlookAmount(bank.currency,old.opening.actualMinor)+" → "+outlookAmount(bank.currency,new.opening.actualMinor)),
            word("最大备款缺口","最大の資金不足") to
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

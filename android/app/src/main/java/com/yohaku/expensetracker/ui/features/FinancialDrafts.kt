package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewModelScope
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.finance.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.format.DateTimeFormatter
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import kotlinx.serialization.encodeToString
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

internal val LocalFinancialDraft=staticCompositionLocalOf<FinancialDraftSession?>{null}

internal class FinancialDraftSession(val vm:AppViewModel,val bookId:String,val context:FinancialDraftContext,basis:String,stored:FinancialDraftEntity?,var close:()->Unit) {
    var statementTrial by mutableStateOf<StatementActionReview?>(null)
    internal val fields=mutableStateMapOf<String,JsonElement>().apply{if(stored!=null)putAll(vm.repository.json.decodeFromString<Map<String,JsonElement>>(stored.valuesJson))}
    internal val defaultBases=mutableMapOf<String,String?>()
    internal val defaults=mutableMapOf<String,JsonElement>()
    var resumed by mutableStateOf(stored!=null);private set
    private var currentBasis by mutableStateOf(basis)
    val changed get()=originalBasis!=currentBasis
    private var latestWrite:Job?=null
    var failure by mutableStateOf<String?>(null);private set
    @Volatile private var generation=0
    @Volatile private var savedGeneration=-1
    @Volatile var consumed=false;private set
    var hasInput by mutableStateOf(stored!=null);private set
    /** Whether the user has already been told that closing keeps the input. */
    private var announced=stored!=null
    private val originalBasis=stored?.basis?:basis
    val key=bookId+"/"+context.slot()
    fun resume(basis:String,onClose:()->Unit){resumed=true;announced=true;currentBasis=basis;close=onClose}
    internal var restart:()->Unit={}
    fun updateBasis(basis:String){currentBasis=basis}
    private val writes=Mutex()
    private fun payload()=vm.repository.json.encodeToString(defaults+fields.toMap())
    private suspend fun store(payload:String,version:Int=generation) {
        vm.repository.storeFinancialDraft(context,bookId,payload,originalBasis)
        savedGeneration=version
    }
    fun announceOnClose() {
        if(!hasInput||consumed||announced)return
        val pending=latestWrite
        vm.viewModelScope.launch {
            pending?.join()
            if(!consumed&&!announced&&savedGeneration==generation) {
                announced=true
                vm.desktopNotice(bookId,"已存为草稿","下書きに保存しました",NoticeTone.SUCCESS)
            }
        }
    }
    // A journey request may leave the book while the last automatic save is pending.
    suspend fun readyToLeave():Boolean {
        latestWrite?.join()
        return consumed || generation==0 || savedGeneration==generation
    }
    suspend fun flush()=writes.withLock{if(hasInput&&!consumed)store(payload())}
    private var initializing=false
    /** Derived defaults are part of the form, but only persist them once there is user input. */
    fun initialize(fill:()->Unit) {
        initializing=true
        try{fill()}finally{initializing=false}
    }
    fun changed() {
        if(initializing&&!hasInput)return
        hasInput=true
        val version=++generation;val snapshot=payload();failure=null
        latestWrite=vm.viewModelScope.launch(Dispatchers.IO) {
            try{writes.withLock{if(!consumed&&version==generation)store(snapshot,version)}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){withContext(Dispatchers.Main){
                if(version==generation&&savedGeneration!=version){
                    failure=e.message?:"草稿保存失败 / 下書き保存失敗"
                    vm.error.value=failure
                }
            }}
        }
    }
    suspend fun commit(action:suspend()->String?):String?=writes.withLock {
        // Flush the latest input before trying the transaction; rejection/failure keeps it resumable.
        store(payload())
        vm.repository.commitFinancialDraft(bookId,context.slot(),action).also{
            if(it!=null){consumed=true;generation++;vm.financialDraftSessions.remove(key,this)}
            vm.haptic(if(it!=null)Haptic.Done else Haptic.Warning)
        }
    }
    suspend fun discard()=writes.withLock {
        vm.repository.discardFinancialDraft(bookId,context.slot());consumed=true;generation++;vm.financialDraftSessions.remove(key,this);vm.haptic(Haptic.Removed)
    }
}

/**
 * Changes one part of a form stored as text, starting from the text as it is now. Never write back a copy decoded during
 * composition: Compose keeps a `::localFunction` callback as long as its name is equal, whatever it captured, so such a
 * callback would put an old form back over everything typed since.
 */
internal inline fun <reified T> kotlinx.serialization.json.Json.edited(text:String,change:(T)->T):String=encodeToString(change(decodeFromString<T>(text)))

@Composable internal inline fun <reified T> financialField(key:String,basis:String?=null,noinline initial:()->T):ReadWriteProperty<Any?,T> {
    val session=requireNotNull(LocalFinancialDraft.current)
    val json=session.vm.repository.json
    if(key !in session.fields && (key !in session.defaults || session.defaultBases[key]!=basis)){
        session.defaults[key]=json.encodeToJsonElement(initial())
        session.defaultBases[key]=basis
    }
    return object:ReadWriteProperty<Any?,T> {
        override fun getValue(thisRef:Any?,property:KProperty<*>)=json.decodeFromJsonElement<T>(session.fields[key]?:session.defaults.getValue(key))
        override fun setValue(thisRef:Any?,property:KProperty<*>,value:T) {
            val encoded=json.encodeToJsonElement(value)
            if(encoded!=(session.fields[key]?:session.defaults[key])){session.fields[key]=encoded;session.changed()}
        }
    }
}

internal suspend fun commitFinancialDraft(session:FinancialDraftSession,action:suspend()->String?):String?=session.commit(action)
internal suspend fun discardFinancialDraft(vm:AppViewModel,bookId:String,context:FinancialDraftContext) {
    val session=vm.financialDraftSessions[bookId+"/"+context.slot()]
    if(session!=null)session.discard()else {vm.repository.discardFinancialDraft(bookId,context.slot());vm.haptic(Haptic.Removed)}
}

private sealed interface DraftRead {
    data object Loading:DraftRead
    data class Ready(val draft:FinancialDraftEntity?):DraftRead
    data class Failure(val message:String):DraftRead
}
private sealed interface DraftRowsRead {
    data object Loading:DraftRowsRead
    data class Ready(val rows:List<FinancialDraftEntity>):DraftRowsRead
    data class Failure(val message:String):DraftRowsRead
}

@Composable internal fun FinancialDraftHost(s:BookSnapshot,context:FinancialDraftContext,vm:AppViewModel,onClose:()->Unit,content:@Composable ()->Unit) {
    key(s.book.id,context){FinancialDraftHostContent(s,context,vm,onClose,content)}
}

@Composable private fun FinancialDraftHostContent(s:BookSnapshot,context:FinancialDraftContext,vm:AppViewModel,onClose:()->Unit,content:@Composable ()->Unit) {
    val finance by vm.financialState.collectAsStateWithLifecycle()
    val limitGraph by vm.creditLimitState.collectAsStateWithLifecycle()
    var attempt by remember(s.book.id,context){mutableIntStateOf(0)}
    // produceState keeps its last value when only its keys change, which would open the new session on the draft just deleted.
    val read by key(attempt){produceState<DraftRead>(DraftRead.Loading) {
        value=try{DraftRead.Ready(vm.repository.db.financialDao().draft(s.book.id,context.slot()))}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(attempt>0)vm.haptic(Haptic.Error);DraftRead.Failure(e.message?:"草稿读取失败 / 下書き読込失敗")}
    }}
    // Reading usually takes a frame or two; only a slow read deserves the editor's shell.
    @Composable fun shell(content:@Composable ColumnScope.()->Unit) {
        if(context.kind in setOf("EXPECTED","BILL"))YSheet(financialDraftLabel(context.kind),onClose,content=content)
        else FinancialFlow(financialDraftLabel(context.kind),0,onClose,onClose,showActions=false,actions={},content=content)
    }
    @Composable fun waiting() {
        val late by produceState(false){delay(300);value=true}
        if(late)shell{YProgress(Modifier.testTag("financial-draft-loading"))}
    }
    when(val result=read) {
        DraftRead.Loading->waiting()
        is DraftRead.Failure->shell{ReadFailure(word("草稿读取失败","下書きを読み込めません"),result.message){attempt++}}
        is DraftRead.Ready->{
            val a=s.accounts.firstOrNull{it.id==context.accountId}
            val f=finance?.takeIf{it.book.id==s.book.id}
            val limits=limitGraph?.takeIf{it.book.id==s.book.id}
            if(a!=null&&(f==null||limits==null)){
                val failure=(if(f==null)vm.financialReadFailure else vm.creditLimitReadFailure).collectAsStateWithLifecycle().value
                if(failure==null)waiting()
                else shell{
                    if(f==null)ReadFailure(word("财务资料读取失败","お金の情報を読み込めません"),failure,vm::retryRead)
                    else CreditLimitPending(vm)
                }
                return
            }
            val basis=listOf(s.book.currency,a?.currency,a?.openingDate,a?.openingMinor,s.events.firstOrNull{it.id==context.targetId}?.revision,s.contracts.firstOrNull{it.id==context.contractId},f?.plans?.firstOrNull{it.id==context.targetId}?.revision,f?.bills?.firstOrNull{it.id==context.billId}?.revision,f?.rules?.filter{it.accountId==a?.id&&it.mode==context.mode}?.maxByOrNull{it.version}?.id,s.expectedIncomes.firstOrNull{it.id==context.targetId},limits?.configs?.filter{it.accountId==a?.id}?.maxByOrNull{it.version}?.id,limits?.groups?.firstOrNull{it.id==context.targetId}?.revision).joinToString("|")
            val session=remember(s.book.id,context,attempt){
                val key=s.book.id+"/"+context.slot()
                vm.financialDraftSessions[key]?.takeUnless{it.consumed||!it.hasInput}?.also{it.resume(basis,onClose)}
                    ?:FinancialDraftSession(vm,s.book.id,context,basis,result.draft,onClose).also{vm.financialDraftSessions[key]=it}
            }
            SideEffect{session.updateBasis(basis);session.close=onClose;session.restart={attempt++}}
            val activity=LocalActivity.current
            val edits=LocalPendingEdits.current
            DisposableEffect(session,edits){
                edits?.saving?.add(session)
                onDispose{
                    edits?.saving?.remove(session)
                    if(activity?.isChangingConfigurations!=true)session.announceOnClose()
                }
            }
            CompositionLocalProvider(LocalFinancialDraft provides session,LocalFlowMenu provides {FinancialDraftMenu()}){content()}
        }
    }
}

/** A failed read: what could not be read, a way to retry, and the original error for whoever needs it. */
@Composable internal fun ReadFailure(title:String,detail:String,onRetry:()->Unit) {
    var open by rememberSaveable{mutableStateOf(false)}
    YText(title,LocalYohaku.current.type.body,Modifier.testTag("read-failure"),color=LocalYohaku.current.warm)
    YButton(word("重新读取","再読込"),onRetry,Modifier.testTag("read-retry"))
    YDisclosure(word("错误详情","エラーの詳細"),open,{open=!open},toggleTag="read-failure-detail"){YText(bilingual(detail),LocalYohaku.current.type.label)}
}

/** Removing a draft loses typed work, so it always asks first. */
@Composable internal fun DiscardDraftDialog(onDismiss:()->Unit,busy:Boolean,onDiscard:()->Unit) {
    YSheet(word("删除这份草稿？","この下書きを削除しますか？"),onDismiss,danger=true) {
        YText(word("已填内容不能恢复。","入力した内容は元に戻せません。"),LocalYohaku.current.type.body)
        YButton(word("删除草稿","下書きを削除"),onDiscard,Modifier.testTag("financial-draft-discard-confirm"),primary=true,danger=true,enabled=!busy)
    }
}

/** ⋯ of an editor that keeps a draft; there is nothing to discard before the first input. */
@Composable internal fun FinancialDraftMenu() {
    val session=LocalFinancialDraft.current?:return
    if(!session.hasInput)return
    val busy by session.vm.busy.collectAsStateWithLifecycle()
    var asking by remember{mutableStateOf(false)}
    YMenuButton(word("更多操作","その他の操作"),listOf(YMenuItem(word("删除草稿并关闭","下書きを削除して閉じる"),"financial-draft-discard",danger=true,enabled=!busy){asking=true}),Modifier.testTag("financial-draft-menu"))
    if(asking)DiscardDraftDialog({asking=false},busy){session.vm.execute(onSuccess={asking=false;session.close()}){session.discard()}}
}

/** Only what the user must know about the draft: it failed to save, it came from an earlier visit, or its basis moved on. */
@Composable internal fun FinancialDraftNotice() {
    val session=LocalFinancialDraft.current?:return
    val busy by session.vm.busy.collectAsStateWithLifecycle()
    val t=LocalYohaku.current
    var asking by remember{mutableStateOf(false)}
    session.failure?.let{YText(bilingual(it),t.type.label,Modifier.testTag("financial-draft-failure"),color=t.warm)}
    if(session.resumed)YActionRow {
        YText(word("继续上次的草稿","前回の下書きの続き"),t.type.label,Modifier.testTag("financial-draft-status"),color=t.muted)
        YLink(word("重新开始","最初からやり直す"),{asking=true},Modifier.testTag("financial-draft-restart"))
    }
    if(session.changed)YText(word("原资料有更新，请重新核对。","元の情報が更新されています。再確認してください。"),t.type.label,Modifier.testTag("financial-draft-changed"),color=t.warm)
    if(asking)DiscardDraftDialog({asking=false},busy){session.vm.execute(onSuccess={asking=false;session.restart()}){session.discard()}}
}

@Composable private fun financialDraftLabel(kind:String)=when(kind) {
    "RULE"->word("计算规则","計算条件")
    "MANUAL"->word("已知每期金额","各回の金額が分かる予定")
    "PREDICTION"->word("按规则预测","条件による予測")
    "POOL"->word("循环还款计划","リボ・循環返済プラン")
    "BATCH_REVOLVING"->word("批量转为循环还款（リボ）","まとめてリボ")
    "POOL_PAYMENT"->word("调整每月还款","毎月の返済額を変更")
    "ARRANGEMENT"->word("更改付款方式","支払方法を変更")
    "ARRANGEMENT_REVIEW"->word("重新核对还款安排","返済予定の再確認")
    "BORROW"->word("借入","借入")
    "REPAY"->word("还款","返済")
    "EXPECTED"->word("预计收入","収入予定")
    "BILL"->word("本期平台账单","当期の返済先請求")
    "LIMIT_CONFIG"->word("额度","利用枠")
    "LIMIT_GROUP"->word("跨账户共享额度","口座間の共通枠")
    "LIMIT_FACT"->word("平台额度与恢复","返済先の枠・回復")
    else->kind
}

@Composable internal fun FinancialDraftList(s:BookSnapshot,account:AccountEntity?,vm:AppViewModel,onResume:(FinancialDraftContext)->Unit,onOpen:(()->Unit)?=null,alwaysExpanded:Boolean=false) {
    var attempt by remember(s.book.id,account?.id){mutableIntStateOf(0)}
    val read by remember(s.book.id,account?.id,attempt){var retry=attempt>0;vm.repository.db.financialDao().drafts(s.book.id,account?.id)
        .map<List<FinancialDraftEntity>,DraftRowsRead>{retry=false;DraftRowsRead.Ready(it)}
        .catch{if(retry){retry=false;vm.haptic(Haptic.Error)};emit(DraftRowsRead.Failure(it.message?:"草稿读取失败 / 下書き読込失敗"))}
    }.collectAsStateWithLifecycle(DraftRowsRead.Loading)
    var expanded by rememberSaveable(s.book.id,account?.id){mutableStateOf(false)}
    val rows=when(val result=read){DraftRowsRead.Loading->return;is DraftRowsRead.Ready->result.rows;is DraftRowsRead.Failure->{ReadFailure(word("草稿读取失败","下書きを読み込めません"),result.message){attempt++};return}}
    if(rows.isEmpty()){if(alwaysExpanded)YEmpty(word("没有未完成的草稿","未完了の下書きはありません"),inline=true);return}
    val finance by vm.financialState.collectAsStateWithLifecycle()
    val title=word("未完成草稿","未完了の下書き")
    @Composable fun list()=rows.forEach{row->
        val context=vm.repository.json.decodeFromString<FinancialDraftContext>(row.contextJson)
        val time=Instant.ofEpochMilli(row.updatedAt).atZone(vm.repository.clock.zone).toLocalDateTime()
        FinancialCompactRow(listOfNotNull(financialDraftLabel(context.kind),draftSubject(context,s,finance?.takeIf{it.book.id==s.book.id})).joinToString(" · "),
            "%02d:%02d".format(time.hour,time.minute),"%d/%d".format(time.monthValue,time.dayOfMonth),"financial-draft-resume-${context.kind}"){onResume(context)}
    }
    when {
        alwaysExpanded->list()
        onOpen!=null->YLink(title+" · ${rows.size}",onOpen,Modifier.testTag("financial-drafts-open"),arrow=true)
        else->YDisclosure(title,expanded,{expanded=!expanded},summary=rows.size.toString(),toggleTag="financial-drafts-open"){list()}
    }
}

/** What tells two drafts of one kind apart: the plan, purchase, contract or date they belong to. */
@Composable private fun draftSubject(context:FinancialDraftContext,s:BookSnapshot,f:FinancialGraph?):String? {
    val bill=f?.bills?.firstOrNull{it.id==context.billId}
    val plan=f?.plans?.firstOrNull{it.id==(bill?.planId?:context.targetId)}
    return when {
        plan!=null->plan.name+if(bill!=null)" · "+word("第${bill.number}期","第${bill.number}回")else ""
        context.contractId!=null->f?.contracts?.firstOrNull{it.id==context.contractId}?.name
        context.kind=="RULE"->context.mode?.let{financeLabel(it)}
        context.paymentDate!=null->context.paymentDate
        else->s.events.firstOrNull{it.id==context.targetId}?.let{it.merchant.ifBlank{it.note}.ifBlank{it.date}}?:s.expectedIncomes.firstOrNull{it.id==context.targetId}?.name
    }
}

/** The draft outlived what it was about. It is kept until the user says otherwise. */
@Composable internal fun UnavailableDraft(vm:AppViewModel,bookId:String,context:FinancialDraftContext,onClose:()->Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    var asking by remember{mutableStateOf(false)}
    YText(word("草稿还在，但它对应的记录或计划已删除、替换或完成。恢复原资料后可以继续。","下書きは残っていますが、対象の記録・予定が削除・置換・完了しています。元に戻すと続けられます。"),LocalYohaku.current.type.body)
    YButton(word("删除草稿","下書きを削除"),{asking=true},Modifier.testTag("financial-draft-unavailable-discard"),danger=true,enabled=!busy)
    if(asking)DiscardDraftDialog({asking=false},busy){vm.execute(onSuccess={asking=false;onClose()}){discardFinancialDraft(vm,bookId,context)}}
}

@Composable internal fun FinancialDraftResume(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,context:FinancialDraftContext,vm:AppViewModel,onClose:()->Unit,onOpenAdjustment:(FinancialDraftContext)->Unit,onBill:((String)->Unit)?=null,onParent:((String)->Unit)?=null,onLimits:(()->Unit)?=null,onPlanSaved:((String,String?)->Unit)?=null,onPool:((String?)->Unit)?=null) {
    val plan=f.plans.firstOrNull{it.id==context.targetId&&it.accountId==a.id&&(it.active||context.kind=="ARRANGEMENT_REVIEW")}
    val contract=f.contracts.firstOrNull{it.id==context.contractId&&it.accountId==a.id}
    val event=s.visibleEvents.firstOrNull{it.id==context.targetId}
    val limits by vm.creditLimitState.collectAsStateWithLifecycle()
    val l=limits?.takeIf{it.book.id==s.book.id}
    if(context.kind.startsWith("LIMIT_")&&l==null){
        YSheet(financialDraftLabel(context.kind),onClose){CreditLimitPending(vm)}
        return
    }
    val obs=l?.observations?.find{it.id==context.targetId}
    val config=l?.currentConfig(a.id,java.time.LocalDate.now(vm.repository.clock).toString())
    val late=if(context.mode=="late" && l!=null && config!=null)pendingLimitMovements(s,f,l,config).find{it.id==context.targetId}else null
    val available=when(context.kind) {
        "ARRANGEMENT"->plan!=null&&(plan.origin=="POOL"||f.arrangements.none{it.originalPlanId==plan.id})
        "ARRANGEMENT_REVIEW"->plan!=null&&f.arrangements.any{it.targetPlanId==plan.id}
        "POOL_PAYMENT"->plan?.origin=="POOL"
        "PREDICTION","POOL"->context.targetId==null||plan!=null
        "BORROW","REPAY"->(context.targetId==null||event!=null)&&(context.contractId==null||contract!=null)&&(context.billId==null||f.bills.any{it.id==context.billId&&it.active})
        "RULE","MANUAL","BATCH_REVOLVING"->true
        "BILL"->f.bills.any{it.id==context.billId&&it.active}
        "LIMIT_CONFIG"->when(context.mode){"adopt"->obs?.accountId==a.id;"late"->late!=null;else->true}
        "LIMIT_GROUP"->if(context.mode=="adopt")obs?.groupId!=null else context.targetId==null||l?.groups?.any{it.id==context.targetId}==true
        "LIMIT_FACT"->when(context.mode){"recovery"->event!=null;"group-observation"->l?.groups?.any{it.id==context.targetId}==true;else->true}
        else->false
    }
    if(!available) {
        YSheet(word("原资料待核对","元の情報を要確認"),onClose) {
            UnavailableDraft(vm,s.book.id,context,onClose)
        };return
    }
    when(context.kind) {
        "RULE"->{val mode=FinanceMode.valueOf(requireNotNull(context.mode));val rule=f.rules.filter{it.accountId==a.id&&it.mode==mode.name}.maxByOrNull{it.version};FinancialRuleEditor(s,a,mode,rule?.let{vm.repository.json.decodeFromString(it.json)},vm,onClose,onLimits)}
        "MANUAL"->ManualFinancialPlanEditor(s,a,vm,onClose,onSaved=onPlanSaved,opening=context.opening)
        "PREDICTION"->FinancialPredictionEditor(s,a,f,plan,vm,onClose,onSaved=onPlanSaved)
        "POOL"->FinancialPoolEditor(s,a,f,plan,vm,onClose,onBill)
        "BATCH_REVOLVING"->BatchRevolvingEditor(s,a,f,requireNotNull(context.targetId),vm,onClose,onPool)
        "POOL_PAYMENT","ARRANGEMENT"->LaunchedEffect(context){onOpenAdjustment(context)}
        "ARRANGEMENT_REVIEW"->FinancialReconciliationEditor(s,a,f,requireNotNull(plan),vm,onClose,onBill,onParent)
        "BORROW"->FinancialBorrowingEditor(s,a,vm,onClose,context.opening,contract,context.targetId,context.statement)
        "REPAY"->FinancialRepaymentEditor(s,a,f,vm,onClose,resume=context)
        "BILL"->FinancialBillConfirmationEditor(s,a.id,f.bills.first{it.id==context.billId},Currency.valueOf(a.currency),vm,onClose)
        "LIMIT_CONFIG"->when(context.mode){
            "late"->FinancialDraftHost(s,context,vm,onClose){LateLimitEditor(s,requireNotNull(config),requireNotNull(late),vm,onClose)}
            "adopt"->FinancialDraftHost(s,context,vm,onClose){CreditLimitConfigEditorContent(s,a,config,vm,onClose,requireNotNull(obs))}
            else->CreditLimitConfigEditor(s,a,config,vm,onClose)
        }
        "LIMIT_GROUP"->if(l!=null && context.mode=="adopt")FinancialDraftHost(s,context,vm,onClose){
            CreditLimitGroupEditorContent(s,a,l.groups.single{it.id==obs?.groupId},l,vm,onClose,requireNotNull(obs))
        }else if(l!=null)CreditLimitGroupEditor(s,a,l.groups.firstOrNull{it.id==context.targetId},l,vm,onClose)
        "LIMIT_FACT"->if(l!=null)CreditLimitFactEditor(s,a,l,requireNotNull(context.mode),context.targetId,vm,onClose)
    }
}

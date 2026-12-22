package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*

import com.yohaku.expensetracker.ui.features.command.*

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.*
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.merchant.MerchantObjectType
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString

internal val LocalResultHaptic=staticCompositionLocalOf<(Haptic)->Unit>{{}}

@Composable fun NativeApp(vm:AppViewModel,backupResult:String?=null,onDismissBackupResult:()->Unit={},haptics:HapticOutput=rememberSystemHapticOutput()) {
    val hapticsEnabled by vm.hapticsEnabled.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val reminderBook by vm.reminderBook.collectAsStateWithLifecycle()
    val route by vm.route.collectAsStateWithLifecycle()
    val entryReturnRoute by vm.entryReturnRoute.collectAsStateWithLifecycle()
    val draft by vm.entry.collectAsStateWithLifecycle()
    val financialDraft by vm.activeFinancialDraft.collectAsStateWithLifecycle()
    val pendingNegative by vm.negativeBalanceReview.collectAsStateWithLifecycle()
    val occurrenceConfirmation by vm.occurrenceConfirmation.collectAsStateWithLifecycle()
    val amountFocusSession by vm.amountFocusSession.collectAsStateWithLifecycle()
    val pendingReview by vm.entryReview.collectAsStateWithLifecycle()
    val occurrenceLinkReview by vm.occurrenceLinkReview.collectAsStateWithLifecycle()
    val occurrenceLinkRefreshed by vm.occurrenceLinkRefreshed.collectAsStateWithLifecycle()
    val reviewRefreshed by vm.reviewRefreshed.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val context=androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(context,vm){
        val receiver=object:android.content.BroadcastReceiver(){
            override fun onReceive(context:android.content.Context,intent:android.content.Intent){vm.refreshToday()}
        }
        androidx.core.content.ContextCompat.registerReceiver(context,receiver,android.content.IntentFilter().apply{
            addAction(android.content.Intent.ACTION_DATE_CHANGED)
            addAction(android.content.Intent.ACTION_TIME_CHANGED)
            addAction(android.content.Intent.ACTION_TIMEZONE_CHANGED)
        },androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose{context.unregisterReceiver(receiver)}
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME){vm.refreshToday()}
    val storedFirstSetup by vm.setupDraft.collectAsStateWithLifecycle()
    val openingBook by vm.selectedBookMetadata.collectAsStateWithLifecycle()
    val ready=state as? AppState.Ready;val snapshot=ready?.snapshot
    val entryReview=pendingReview?.takeIf{it.snapshot.book.id==snapshot?.book?.id&&draft!=null&&draft?.mediaSession==vm.reviewSession}
    val negativeBalanceReview=pendingNegative?.takeIf{it.review.snapshot.book.id==snapshot?.book?.id&&draft!=null&&draft?.mediaSession==vm.reviewSession}
    val firstSetup=ready?.firstSetup ?: storedFirstSetup
    var sheet by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedStatement by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedStatementActual by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedEntryKind by rememberSaveable{mutableStateOf(EntryKind.EXPENSE.name)}
    var requestedActivity by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedTreatFriend by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedMerchant by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedDate by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedOccurrenceAmount by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedOccurrenceBase by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedTemplate by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedOccurrence by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedEntryAccount by rememberSaveable{mutableStateOf<String?>(null)}
    var detailReturnRoute by rememberSaveable{mutableStateOf("home")}
    var pendingRecordAction by rememberSaveable{mutableStateOf("edit")}
    var selectedEventId by rememberSaveable{mutableStateOf<String?>(null)}
    val selectedEvent=snapshot?.events?.find{it.id==selectedEventId}
    var recordMerchantHistory by rememberSaveable(selectedEventId){mutableStateOf(false)}
    val detailScroll=rememberSaveable(selectedEventId,saver=ScrollState.Saver){ScrollState(0)}
    val accountPage by vm.accountPage.collectAsStateWithLifecycle()
    val selectedAccountId=accountPage?.id
    var balanceAccountId by rememberSaveable{mutableStateOf<String?>(null)}
    var requestedDestination by rememberSaveable{mutableStateOf<String?>(null)}
    var recurringInitialMonth by rememberSaveable{mutableStateOf<String?>(null)}
    var repaymentTarget by rememberSaveable{mutableStateOf<String?>(null)}
    var repaymentAccount by rememberSaveable{mutableStateOf<String?>(null)}
    var repaymentReturn by rememberSaveable{mutableStateOf<String?>(null)}
    var mixedItems by rememberSaveable{mutableStateOf<String?>(null)}
    var riskAccountId by rememberSaveable{mutableStateOf<String?>(null)}
    var incomeTarget by rememberSaveable{mutableStateOf<String?>(null)}
    var incomeAccount by rememberSaveable{mutableStateOf<String?>(null)}
    var incomeArriving by rememberSaveable{mutableStateOf(false)}
    val financialPages=rememberSaveableStateHolder()
    val savedStatementVisits=remember(vm){mutableSetOf<Pair<String,Long>>()}
    var editAccountId by rememberSaveable{mutableStateOf<String?>(null)}
    var editBookId by rememberSaveable{mutableStateOf<String?>(null)}
    var leaveTarget by rememberSaveable{mutableStateOf("home")}
    var categoryParent by remember{mutableStateOf<String?>(null)}
    var categoryKind by remember{mutableStateOf(EntryKind.EXPENSE)}
    var editCategory by remember{mutableStateOf<CategoryEntity?>(null)}
    var switchTarget by remember{mutableStateOf<String?>(null)}
    val libraryAppearance=ready?.books?.firstOrNull{it.deletedAt==null}?:ready?.books?.firstOrNull()
    val book=snapshot?.book
    YohakuTheme(book?.theme?:openingBook?.theme?:libraryAppearance?.theme?:firstSetup?.theme?:"magazine",book?.language?:openingBook?.language?:libraryAppearance?.language?:firstSetup?.language?:"zh") {
        val t=LocalYohaku.current
        CompositionLocalProvider(LocalHaptics provides remember(haptics,t.id,hapticsEnabled){Haptics(haptics,t.id,hapticsEnabled==true)},LocalResultHaptic provides vm::haptic) {
        val currentHaptics by rememberUpdatedState(LocalHaptics.current)
        LaunchedEffect(vm){vm.haptics.collect{currentHaptics.perform(it)}}
        var backupAnnounced by rememberSaveable(backupResult){mutableStateOf(false)}
        LaunchedEffect(backupResult,hapticsEnabled,state!=AppState.Loading){
            if(backupResult!=null&&!backupAnnounced&&hapticsEnabled!=null&&state!=AppState.Loading){backupAnnounced=true;vm.haptic(if(backupResult.startsWith("恢复完成，"))Haptic.Done else Haptic.Error)}
        }
        val accessibility=LocalAccessibilityManager.current
        LaunchedEffect(notice?.id){notice?.let{
            delay(accessibility?.calculateRecommendedTimeoutMillis(3000L,containsIcons=true,containsText=true,containsControls=false) ?: 3000L)
            vm.dismissNotice(it.id)
        }}
        Box(Modifier.fillMaxSize()){
        if(state is AppState.Failure) ReadFailureScreen((state as AppState.Failure).message,vm::retryRead)
        else if(state==AppState.Loading || book==null&&firstSetup==null) YStartup()
        else if(route=="backup"&&book?.initialized!=true) {
            BackHandler {vm.back()}
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(pageContentPadding()),verticalArrangement=Arrangement.spacedBy(15.dp)) {
                YBackBar(word("备份与恢复","バックアップと復元"),{vm.back()})
                BackupScreen()
            }
        }
        else if(book==null&&ready!=null&&ready.books.isNotEmpty())BookLibrary(ready,vm)
        else if(book?.initialized!=true) Setup(vm,snapshot,firstSetup ?: SetupDraft())
        else {
            val openEntry=draft!=null && route in listOf("entry","category-picker")
            val returnPage=if(openEntry)entryReturnRoute else route
            val baseRoute=if(returnPage=="detail")detailReturnRoute else returnPage
            var managedAccountId by rememberSaveable(book.id){mutableStateOf<String?>(null)}
            fun openRecord(event:EventEntity){selectedEventId=event.id;detailReturnRoute=baseRoute;vm.navigate("detail")}
            fun editRecord(event:EventEntity) {
                selectedEventId=event.id
                if(event.kind in listOf(EntryKind.BORROWING.name,EntryKind.REPAYMENT.name))sheet="finance-edit"
                else if(snapshot.draft!=null){pendingRecordAction="edit";sheet="record-existing-draft"}
                else vm.editEntry(snapshot,event)
            }
            fun startRequestedEntry(current:BookSnapshot) {
                requestedTemplate?.let{id->
                    val template=current.templates.firstOrNull{it.id==id}
                    if(template!=null&&current.templateIssue(template)==null)vm.startTemplate(current,template)
                    else {vm.navigate("templates");vm.desktopTemplateEditor.value=template?.id;vm.desktopNotice(current.book.id,"模板已变更，请检查后重试。","テンプレートが変更されました。確認してください。")}
                    return
                }
                val kind=EntryKind.valueOf(requestedEntryKind)
                if(kind==EntryKind.TRANSFER)vm.startTransfer(current,requestedEntryAccount,requestedDestination)
                else if(!vm.startEntry(current,kind,requestedActivity,requestedTreatFriend,requestedMerchant,accountId=requestedEntryAccount))return
                requestedDate?.let{date->vm.entry.value?.let{d->vm.changeEntry(book.id,d.copy(date=date,settlementDate=if(d.settlementDate==d.date)date else d.settlementDate))}}
                vm.markEntryBaseline()
            }
            fun requestEntry(kind:EntryKind=EntryKind.EXPENSE,accountId:String?=null,activityId:String?=null,treatFriendId:String?=null,merchantId:String?=null,toAccountId:String?=null,date:String?=null){
                requestedTemplate=null;requestedDate=date;requestedMerchant=merchantId;requestedTreatFriend=treatFriendId;requestedActivity=activityId;requestedEntryKind=kind.name;requestedEntryAccount=accountId;requestedDestination=toAccountId;requestedOccurrence=null
                if(snapshot.draft!=null)sheet="existing-draft"else startRequestedEntry(snapshot)
            }
            fun startStatementRequest() {
                requestedStatement?.let{vm.startStatementSupplement(snapshot,vm.repository.json.decodeFromString<StatementSupplementSeed>(it))}
                requestedStatementActual?.let{vm.startStatementActual(snapshot,vm.repository.json.decodeFromString<StatementActualSeed>(it))}
                requestedStatement=null;requestedStatementActual=null
            }
            fun requestStatement(seed:StatementSupplementSeed) {
                requestedStatement=vm.repository.json.encodeToString(seed);requestedStatementActual=null
                if(snapshot.draft!=null)sheet="statement-existing-draft"else startStatementRequest()
            }
            fun requestStatementActual(eventId:String,accountId:String,row:com.yohaku.expensetracker.data.files.StatementRow,date:String,postingId:String,batchId:String) {
                requestedStatementActual=vm.repository.json.encodeToString(StatementActualSeed(eventId,accountId,row,date,postingId,batchId));requestedStatement=null
                if(snapshot.draft!=null)sheet="statement-existing-draft"else startStatementRequest()
            }
            fun openFinancial(id:String,month:String?=null,target:String=if(month==null)"overview"else"statement") {
                // A new external request resumes inputs, never an earlier uncommitted review.
                vm.financialRuleReview.value=null;vm.financialPredictionReview.value=null;vm.manualFinancialPlanReview.value=null
                vm.financialArrangementReview.value=null;vm.financialLedgerReview.value=null;vm.financialBillReview.value=null
                sheet=null
                vm.openAccountPage(id,"rules",if(target.startsWith("attention/"))target else FinancialDestination.from(target).path,month)
            }
            fun openRepayment(account:String,target:RepaymentAnchor){
                repaymentReturn=sheet.takeIf{it=="cash-risk"||it=="notification-items"}
                repaymentTarget=vm.repository.json.encodeToString<RepaymentAnchor>(target)
                repaymentAccount=account
                vm.financialLedgerReview.value=null
                sheet="upcoming-repayment"
            }
            fun openGroup(group:OutlookRow.Group){
                val members=group.funding
                if(members.all{it.kind in setOf("BILL","REQUEST","BILL_GROUP")})openRepayment(group.key.sourceId,members.debitAnchor())
                else {mixedItems=vm.repository.json.encodeToString(members);sheet="payment-members"}
            }
            fun openTimelineItem(item:CashTimelineItem) {
                when(item.kind) {
                    "PAID"->{openRepayment(item.sourceId,item.repaymentAnchor());return}
                    "BILL","REQUEST","BILL_GROUP"->{
                        val paid=snapshot.paymentsFor(item)
                        if(!item.needsFunding && paid.isNotEmpty()){
                            if(paid.size==1)openRepayment(item.sourceId,RepaymentAnchor.Event(paid.single().id))
                            else {mixedItems=vm.repository.json.encodeToString(paid.map{snapshot.paidTimelineItem(it,item.sourceId)});sheet="payment-members"}
                        }else openRepayment(item.sourceId,item.repaymentAnchor())
                        return
                    }
                }
                sheet=null
                when(item.kind) {
                    "CARD_RECURRENCE"->when(item.issue) {
                        "REVOLVING_OCCURRENCE_UNCOVERED","CARD_PAYMENT_CHOICE_REQUIRED","CARD_INSTALLMENT_PERIODS_UNSUPPORTED","UNKNOWN_AMOUNT"->{recurringInitialMonth=item.scheduledDate.take(7);vm.navigate("recurring")}
                        "CARD_AUTOMATIC_RULE_INCOMPLETE","CARD_SINGLE_RULE_INCOMPLETE","CARD_BONUS_RULE_INCOMPLETE","CARD_INSTALLMENT_RULE_INCOMPLETE","CARD_PAYMENT_ACCOUNT_REQUIRED","CARD_PAYMENT_ACCOUNT_INACTIVE"->{openFinancial(item.sourceId,target="rules")}
                        else->openFinancial(item.sourceId)
                    }
                    "RECURRENCE"->{recurringInitialMonth=item.scheduledDate.take(7);vm.navigate("recurring")}
                    "RESERVE"->{vm.openActivity.value=item.sourceId;vm.navigate("life")}
                    "ACTUAL","TRANSFER","RECORD"->snapshot.visibleEvents.firstOrNull{it.id==item.sourceId}?.let{openRecord(it)}
                    "OPENING"->{vm.openAccountPage(item.sourceId,"account-detail")}
                    "EXPECTED_INCOME"->{incomeTarget=item.sourceId;sheet="income-actions"}
                }
            }
            fun openAttention(item:com.yohaku.expensetracker.data.repository.FinancialAttention) {
                if(item.kind=="DEBT_ATTENTION")openFinancial(item.sourceId,target="attention/"+item.reason)
                else if(item.kind=="ACCOUNT")openFinancial(item.sourceId)
                else openTimelineItem(com.yohaku.expensetracker.data.repository.CashTimelineItem(item.id,item.kind,item.sourceId,item.scheduledDate?:today.toString(),item.name.orEmpty(),item.accountId,book.currency,null,false,null,issue=item.reason))
            }
            fun openCalendar(){financialPages.removeState("calendar/"+book.id);vm.navigate("calendar")}
            fun openRisk(id:String){riskAccountId=id;sheet="cash-risk"}
            val desktopTarget by vm.desktopTarget.collectAsStateWithLifecycle()
            LaunchedEffect(book.id,desktopTarget) {
                val target=desktopTarget?.takeIf{it.bookId==book.id}?:return@LaunchedEffect
                vm.desktopTarget.value=null;sheet=null
                val templateId=target.templateId
                if(templateId!=null) {
                    val template=snapshot.templates.firstOrNull{it.id==templateId}
                    val issue=template?.let{snapshot.templateIssue(it)}
                    if(template==null||issue!=null) {
                        vm.navigate("templates")
                        vm.desktopTemplateEditor.value=template?.id
                        if(templateId.isNotEmpty())vm.desktopNotice(book.id,
                            if(template==null)"模板已删除，请选择或创建模板。"else "模板暂不可用，请检查并编辑。",
                            if(template==null)"テンプレートは削除済みです。選択または作成してください。"else "テンプレートが利用できません。内容を確認して編集してください。")
                    }else {
                        requestedTemplate=template.id
                        if(snapshot.draft!=null)sheet="existing-draft"else vm.startTemplate(snapshot,template)
                    }
                }
            }
            fun openReminder(target:com.yohaku.expensetracker.domain.reminders.ReminderItem) {
                when(target.kind){
                    "REPAYMENT"->target.targetAccountId?.let{id->
                        openRepayment(id,RepaymentAnchor.Debit(target.date,target.payerId,target.memberIds))
                    }
                    "DEADLINE"->target.targetAccountId?.let{openFinancial(it,target.targetMonth?:target.date.take(7))}
                    "MONTHLY_REVIEW"->{sheet=null;target.targetMonth?.let{vm.openMonthlyReview(it)}}
                    "RECURRING"->{sheet=null;recurringInitialMonth=target.date.take(7);vm.navigate("recurring")}
                    "BUDGET"->{sheet=null;vm.navigate("forecast")}
                    "FUNDS"->target.targetAccountId?.let{openRisk(it)}
                }
            }
            LaunchedEffect(book.id,reminderBook) {
                if(reminderBook==book.id){
                    vm.entry.value=null;sheet=null;vm.navigate("reminders")
                    val listed=vm.reminderItems.value
                    if(listed.size==1)openReminder(listed.single()) else if(listed.isNotEmpty())sheet="notification-items"
                    vm.reminderBook.value=null
                }
            }
            fun requestLeave(target:String=entryReturnRoute,switchBook:String?=null) {
                if(vm.entryHasManualInput()){if(switchBook!=null){switchTarget=switchBook;sheet="switch-entry"}else{leaveTarget=target;sheet="leave-entry"}}
                else vm.leaveEntry(book.id,false,if(target=="new-book"||switchBook!=null)"home"else target){if(switchBook!=null)vm.selectBook(switchBook);sheet=if(target=="new-book")"new-book"else null}
            }
            fun requestOccurrence(occurrence:OccurrenceEntity,amount:String,baseAmount:String) {
                requestedOccurrenceAmount=amount;requestedOccurrenceBase=baseAmount
                requestedTemplate=null;requestedDate=null;requestedMerchant=null;requestedTreatFriend=null;requestedActivity=null;requestedEntryKind=EntryKind.EXPENSE.name;requestedEntryAccount=null;requestedDestination=null;requestedOccurrence=occurrence.id
                if(snapshot.draft!=null)sheet="existing-draft"else vm.startOccurrence(snapshot,occurrence,amount,baseAmount)
            }
            LaunchedEffect(book.id,YearMonth.from(today).toString(),snapshot.recurrences){vm.materializeMonth(book.id,YearMonth.from(today).toString())}
            BackHandler(enabled=occurrenceConfirmation!=null || occurrenceLinkReview!=null || entryReview!=null || sheet!=null || route !in listOf("home","analysis","life","accounts")) {
                if(occurrenceConfirmation!=null){if(occurrenceConfirmation!!.confirmingNegative)vm.dismissOccurrenceNegative()else vm.dismissOccurrenceConfirmation()} else if(negativeBalanceReview!=null)vm.dismissNegativeBalance() else if(occurrenceLinkReview!=null)vm.occurrenceLinkReview.value=null else if(entryReview!=null)vm.dismissEntryReview() else if(sheet!=null)sheet=null else if(openEntry){requestLeave()} else vm.back()
            }
            LaunchedEffect(baseRoute){if(baseRoute!="recurring")recurringInitialMonth=null}
            val contentScroll=rememberSaveable(baseRoute,book.id,saver=ScrollState.Saver){ScrollState(0)}
            // The entry sheet leaves composition while a sub-sheet covers it or its draft waits on another page,
            // so its place is kept per draft here: only a different draft starts from the top.
            val entryScroll=rememberSaveable(saver=ScrollState.Saver){ScrollState(0)}
            var entryScrollDraft by rememberSaveable{mutableStateOf<String?>(null)}
            SideEffect{draft?.mediaSession?.takeIf{it!=entryScrollDraft}?.let{entryScrollDraft=it;entryScroll.dispatchRawDelta(-entryScroll.value.toFloat())}}
            val statementBatch by vm.selectedStatementBatch.collectAsStateWithLifecycle()
            val statementPeriod by vm.statementPeriod.collectAsStateWithLifecycle()
            var submittedStatement by rememberSaveable(book.id,route,accountPage,statementPeriod,statementBatch){mutableStateOf<String?>(null)}
            BalanceEvidenceHost(snapshot,vm,enabled=baseRoute in setOf("home","accounts","account-detail","account-records","forecast","rules","reminders","statements","cloud") || sheet=="cash-risk",
                onAdd={account,kind->
                    sheet=null
                    when(kind){
                        EntryKind.BORROWING,EntryKind.REPAYMENT->{balanceAccountId=account.id;sheet=if(kind==EntryKind.BORROWING)"balance-borrow" else "balance-repay"}
                        else->requestEntry(kind,account.id)
                    }
                },onEvidence={seed->sheet=null;vm.openStatementConversion(seed)},onReview={id->
                    sheet=null;vm.openStatementBatch(id)
                }){
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                val chrome=PageChrome(
                    {YAppHeader(book.name,{if(openEntry||financialDraft?.hasInput==true)sheet="books" else vm.navigate("books")},{if(openEntry){requestLeave("settings")}else vm.navigate("settings")})},
                    {
                        PageEdition(if(baseRoute=="rules")if(snapshot.accounts.firstOrNull{it.id==selectedAccountId}?.type==AccountType.LOAN.name)"loan"else"credit"else baseRoute)
                        if(baseRoute !in listOf("home","analysis","life","accounts")) YBackBar(pageName(baseRoute,snapshot.accounts.firstOrNull{it.id==selectedAccountId}?.name),{if(openEntry){requestLeave("home")}else vm.back()})
                    },
                    {PageFootnote(baseRoute)})
                val detailAccount=snapshot.accounts.find{it.id==selectedAccountId}
                // Pages listing every record own a lazy list instead of the shared scrolling column.
                if(baseRoute=="ledger"){
                    val receiptItems by remember(snapshot.book.id){vm.repository.db.fileWorkflowDao().items(snapshot.book.id)}.collectAsStateWithLifecycle(emptyList())
                    LedgerScreen(snapshot,{openRecord(it)},{requestEntry(it)},{requestEntry(date=it)},today,Modifier.weight(1f),chrome,receiptItems)
                }
                else if(baseRoute=="statements")key(book.id){
                    val visit by vm.statementVisit.collectAsStateWithLifecycle()
                    SideEffect {
                        savedStatementVisits+=book.id to visit
                        val retained=vm.retainedStatementVisits()
                        savedStatementVisits.removeAll{(id,v)->
                            (id!=book.id || v !in retained).also{if(it)financialPages.removeState("statement/$id/$v")}
                        }
                    }
                    financialPages.SaveableStateProvider("statement/${book.id}/$visit"){StatementsScreen(snapshot,vm,{openRecord(it)},{requestStatement(it)},::requestStatementActual,{openFinancial(it)},::editRecord,
                        {kind,id,date->requestEntry(kind,id,date=date)},Modifier.weight(1f),chrome)}}

                else if(baseRoute=="account-detail"&&detailAccount?.type=="BANK") financialPages.SaveableStateProvider("bank/"+detailAccount.id){BankAccountHome(snapshot,detailAccount,vm,today,{openRecord(it)},{vm.navigate("account-records")},{requestEntry(accountId=detailAccount.id)},{openRisk(detailAccount.id)},{editAccountId=detailAccount.id;sheet="account"},{managedAccountId=detailAccount.id},{requestEntry(EntryKind.TRANSFER,detailAccount.id)},::openGroup,Modifier.weight(1f),chrome)}
                else if(baseRoute in setOf("account-detail","account-records")&&detailAccount!=null)detailAccount.let{a->AccountDetail(snapshot,a,{editAccountId=a.id;sheet="account"},{openRecord(it)},{requestEntry(EntryKind.TRANSFER,a.id)},today,{openRisk(a.id)},{managedAccountId=a.id},Modifier.weight(1f),chrome,onEvidence={seed->vm.openStatementConversion(seed)},balanceContent={actions->AccountBalanceEvidence(a,vm,actions)})}
                else if(baseRoute=="rules"&&detailAccount!=null) financialPages.SaveableStateProvider(book.id+"/"+detailAccount.id) {
                    FinancialAccountScreen(snapshot,detailAccount,vm,requireNotNull(accountPage).tab,{openRecord(it)},accountPage?.month,
                        requestId=requireNotNull(accountPage).requestId,modifier=Modifier.weight(1f),onBack={vm.back()},head=chrome.head,onAll={vm.navigate("account-records")},onRisk={openRisk(it)})
                }
                else Column(Modifier.weight(1f).verticalScroll(contentScroll).testTag("page-scroll")) {
                chrome.head()
                Column(Modifier.padding(pageContentPadding()).padding(bottom=28.dp),verticalArrangement=Arrangement.spacedBy(15.dp)) {
                    chrome.top()
                    when(baseRoute) {
                        "home"->HomeScreen(snapshot,{vm.navigate(it)},{requestEntry()},{vm.resumeEntry(snapshot)},{openRecord(it)},{vm.navigate("budget")},today=today,onRecurring={recurringInitialMonth=null;vm.navigate("recurring")},onTemplate={t->requestedTemplate=t.id;requestedOccurrence=null;if(snapshot.draft!=null)sheet="existing-draft"else vm.startTemplate(snapshot,t)},statementDue={HomeStatementDue(vm,today)},financialContent={HomeFinancialOutlook(snapshot,vm,{openCalendar()},{vm.navigate("forecast")},{openRisk(it)},::openTimelineItem,::openGroup,{openAttention(it)},{vm.navigate("reminders")})})
                        "books"->BooksScreen(ready.overviews.filter{!it.book.archived&&it.book.deletedAt==null},book.id,{vm.selectBook(it)},{sheet="new-book"},{editBookId=it;sheet="rename-book"},{vm.navigate("book-management")})
                        "book-management"->BookManagementScreen(ready.overviews,book.id,vm,{sheet="new-book"})
                        "accounts"->{
                            var attempt by remember{mutableIntStateOf(0)}
                            val outlook by rememberFinancialOutlook(snapshot,vm,today.plusDays(90),attempt,includeSavedDates=true)
                            AccountsScreen(snapshot,{editAccountId=null;sheet="account"},{if(AccountType.valueOf(it.type).debt)openFinancial(it.id)else{vm.openAccountPage(it.id,"account-detail")}},vm.referenceRates,financialContent={AccountsFinancialOutlook(snapshot,vm,{requestEntry(EntryKind.TRANSFER)},{openCalendar()},{vm.navigate("forecast")},{openRisk(it)},{openAttention(it)},{vm.navigate("reminders")},outlook,{attempt++})},today=today,timeline=(outlook as? FinancialOutlookRead.Ready)?.accountTimeline,attentionAccounts=(outlook as? FinancialOutlookRead.Ready)?.attention.orEmpty().mapNotNull{it.accountId}.toSet())
                        }
                        "calendar"->financialPages.SaveableStateProvider("calendar/"+book.id){PaymentCalendarScreen(snapshot,vm,{openTimelineItem(it)},::openGroup,{vm.navigate("forecast")})}
                        "notification-settings"->NotificationSettingsScreen(snapshot,vm)
                        "reminders"->ImportantItemsScreen(snapshot,vm,::openTimelineItem,{members->openRepayment(members.first().sourceId,members.debitAnchor())},{account,month->openFinancial(account,month)},{openRisk(it)},{openAttention(it)},{vm.navigate("forecast")})
                        "forecast"->FinancialForecastScreen(snapshot,vm,{openRecord(it)},{openFinancial(it)},{openRisk(it)},{openAttention(it)},{openTimelineItem(it)})
                        "categories"->CategoryManagement(snapshot,{parent,kind->categoryParent=parent;categoryKind=kind;editCategory=null;sheet="category"},{c->editCategory=c;categoryParent=c.parentId;categoryKind=EntryKind.valueOf(c.kind);sheet="category"},{c->vm.execute{vm.repository.toggleCategoryFavorite(book.id,c.id)}},
                            {c->vm.execute{if(vm.repository.commitCategoryOperation(vm.repository.previewCategoryOperation(book.id,c.id,CategoryOperation.UNARCHIVE))){vm.haptic(Haptic.Restored);vm.reminders?.rebuildSafely(false)}else{vm.haptic(Haptic.Warning);editCategory=c;categoryParent=c.parentId;categoryKind=EntryKind.valueOf(c.kind);sheet="category"}}})
                        "csv-import"->CsvImportScreen(snapshot,vm)
                        "backup"->BackupScreen()
                        "appearance"->AppearanceScreen(snapshot,{vm.appearance(book.id,theme=it)})
                        "settings"->SettingsScreen(snapshot,{vm.navigate("appearance")},{vm.appearance(book.id,language=if(book.language=="zh")"ja" else "zh")},{vm.navigate("categories")},{vm.navigate("books")},{vm.navigate("trash")},{editBookId=book.id;sheet="rename-book"},{vm.navigate("reference-rates")},{vm.openStatementPeriod()},{vm.navigate("notification-settings")},{vm.navigate("cloud")},{vm.navigate("receipts")},{vm.navigate("backup")},{vm.navigate("csv-import")},{vm.navigate("merchants")},onTemplates={vm.navigate("templates")},vm=vm)
                        "cloud"->financialPages.SaveableStateProvider("cloud/"+book.id){CloudScreen(snapshot,vm)}
                        "monthly-plan"->key(book.id){MonthlyPlanScreen(snapshot,vm)}
                        "monthly-submit"->key(book.id){MonthlySubmitScreen(snapshot,vm)}
                        "monthly-history"->key(book.id){MonthlyHistoryScreen(snapshot,vm)}
                        "command-submit"->key(book.id){CommandSubmitScreen(snapshot,vm)}
                        "command-history"->key(book.id){CommandHistoryScreen(snapshot,vm)}
                        "command-preview"->key(book.id){CommandPreviewScreen(snapshot,vm)}
                        "reference-rates"->ReferenceRatesScreen(vm)
                        "trash"->TrashScreen(snapshot,vm)
                        "budget"->BudgetScreen(snapshot,vm,{vm.navigate("recurring")},{vm.navigate("categories")})
                        "recurring"->RecurringScreen(snapshot,vm,{vm.previewOccurrence(snapshot,it)},{openRecord(it)},{vm.navigate("accounts")},{vm.navigate("categories")},recurringInitialMonth)
                        "analysis"->AnalysisScreen(snapshot,vm,{openRecord(it)},{vm.navigate("categories")},{id->openFinancial(id,target="plans")},onTimelineItem={item->
                            val bill=vm.financialState.value?.bills?.firstOrNull{item.id=="bill:${it.id}"}
                            if(bill!=null)openFinancial(item.sourceId,target="plans/${bill.planId}/${bill.id}")else openTimelineItem(item)
                        })
                        "receipts"->ReceiptsScreen(snapshot,vm,{openRecord(it)})
                        "templates"->TemplatesScreen(snapshot,vm)
                        "merchants"->MerchantsScreen(snapshot,vm,{openRecord(it)},{requestEntry(merchantId=it)})
                        "friends"->FriendsScreen(snapshot,vm)
                        "life"->ActivityScreen(snapshot,vm,{id,friend->requestEntry(activityId=id,treatFriendId=friend)},{openRecord(it)})
                    }
                    chrome.foot()
                }
                }
                if(baseRoute!="statements" || statementBatch!=null)submittedStatement?.let{StatementSubmissionStatus(book.id,it,vm)}
                YBottomNav(baseRoute,{p->if(openEntry){requestLeave(p)}else vm.navigate(p)},{if(!openEntry)requestEntry()})
            }
            if(route=="detail"&&sheet==null&&entryReview==null)selectedEvent?.let{event->
                if(recordMerchantHistory)MerchantHistorySheet(snapshot.book.id,vm,MerchantHistoryScope(
                    objectType=if(event.kind==EntryKind.REFUND.name)MerchantObjectType.REFUND else MerchantObjectType.EVENT,objectId=event.id),{recordMerchantHistory=false})
                else YSheet(word("这一笔的详情","この一筆の詳細"),{vm.back()},detailScroll){Detail(snapshot,event,{editRecord(event)},{sheet="delete"},vm,
                    onRefund={if(snapshot.draft!=null)sheet="refund-existing-draft"else vm.startRefund(snapshot,event)},
                    onConfirm={if(snapshot.draft!=null){pendingRecordAction="confirm";sheet="record-existing-draft"}else vm.confirmActual(snapshot,event)},onRecord={selectedEventId=it.id},onMerchantHistory={recordMerchantHistory=true})}
            }
            if(openEntry&&sheet==null&&entryReview==null&&negativeBalanceReview==null&&occurrenceLinkReview==null) {
                val activeDraft=draft!!
                val fromCurrency=snapshot.accounts.find{it.id==activeDraft.accountId}?.currency
                val toCurrency=snapshot.accounts.find{it.id==activeDraft.toAccountId}?.currency
                val transferTitle=if(fromCurrency!=null&&toCurrency!=null&&fromCurrency==toCurrency)word("账户转账","口座振替")else word("换汇与转账","両替と振替")
                YSheet(if(activeDraft.kind==EntryKind.TRANSFER)transferTitle else if(activeDraft.kind==EntryKind.REFUND)word("退款 · 原币与实际到账","返金・原通貨と実入金") else if(route=="category-picker")word("先选一个分类","まずカテゴリを選ぶ") else if(draft?.id!=null)word("编辑这笔记录","この記録を編集") else if(activeDraft.occurrenceId!=null)word("确认周期账单","定期支払を確認") else word("记一笔","一筆を記録"),{requestLeave()},if(route=="category-picker")rememberScrollState() else entryScroll){
                    if(activeDraft.kind==EntryKind.TRANSFER)TransferForm(snapshot,activeDraft,vm,busy,{editAccountId=null;sheet="account"},{vm.leaveEntry(book.id,false,entryReturnRoute)})
                    else if(activeDraft.kind==EntryKind.REFUND)RefundForm(snapshot,activeDraft,{vm.changeEntry(book.id,it)},{vm.saveEntry(book.id)},busy,{vm.leaveEntry(book.id,false,entryReturnRoute)},mediaContent={EntryMediaPanel(snapshot,activeDraft,vm)},mediaOption={MediaPreserveToggle(activeDraft,vm)})
                    else if(route=="category-picker")CategoryPicker(vm,snapshot,activeDraft,{vm.changeEntry(book.id,it)},{categoryParent=it;categoryKind=activeDraft.kind;editCategory=null;sheet="category"},{vm.finishCategoryPick()})
                    else EntryForm(snapshot,activeDraft,{vm.changeEntry(book.id,it)},{vm.saveEntry(book.id)},{editAccountId=null;sheet="account"},{vm.navigate("category-picker")},busy,{
                        val returnToDetail=entryReturnRoute !in setOf("detail","rules","statements")&&activeDraft.id!=null
                        if(returnToDetail){selectedEventId=activeDraft.id;detailReturnRoute=entryReturnRoute}
                        vm.leaveEntry(book.id,false,entryReturnRoute){if(returnToDetail)vm.navigate("detail")}
                    },focusAmount=amountFocusSession==activeDraft.mediaSession,onAmountFocused={vm.amountFocusSession.value=null},onSaveTemplate={sheet="save-template"},referenceService=vm.referenceRates,onPreviewExisting={eventId->vm.previewOccurrenceLink(book.id,activeDraft.occurrenceId!!,eventId)},onRate={sheet="manual-rate"},locationContent={EntryLocation(snapshot,activeDraft,vm){vm.changeEntry(book.id,it)}},onExitActivity={vm.execute{vm.repository.setActivityMode(book.id,true)};vm.changeEntry(book.id,activeDraft.copy(activityId=null,reserveId=null,reserveAmount="",treatEnabled=false,treatFriends=emptyList(),treatWeights=emptyMap()))},mediaContent={EntryMediaPanel(snapshot,activeDraft,vm)},mediaOption={MediaPreserveToggle(activeDraft,vm)})
                }
            }
            occurrenceConfirmation?.takeIf{it.bookId==book.id}?.let{c->OccurrenceConfirmationSheet(snapshot,c,vm){
                vm.dismissOccurrenceConfirmation()
                if(vm.occurrenceConfirmation.value==null)requestOccurrence(snapshot.occurrences.first{it.id==c.occurrenceId},c.draft.amount,c.draft.baseAmount)
            }}
            StatementTargetHandoff(snapshot,vm){submittedStatement=it}
            managedAccountId?.let{id->snapshot.accounts.firstOrNull{it.id==id}?.let{account->AccountManagementSheet(account,vm,{managedAccountId=null},{vm.navigate("accounts")})}}
            negativeBalanceReview?.let{NegativeBalanceSheet(it.review.negativeBalanceChanges(),busy,{vm.confirmNegativeBalance(book.id)},{vm.dismissNegativeBalance()})}
            entryReview?.let{EntryReviewSheet(it,reviewRefreshed,busy,{vm.confirmEntryReview(book.id)},{vm.dismissEntryReview()})}
            occurrenceLinkReview?.takeIf{it.occurrence.bookId==book.id}?.let{r->
                OccurrenceLinkReviewSheet(r,occurrenceLinkRefreshed,busy,openEntry,{vm.occurrenceLinkReview.value=null},{vm.confirmOccurrenceLink()})
            }
            when(sheet) {
                "upcoming-repayment"->{
                    val finance by vm.financialState.collectAsStateWithLifecycle()
                    val debt=snapshot.accounts.find{it.id==repaymentAccount}
                    val target=repaymentTarget
                    finance?.takeIf{it.book.id==book.id}?.let{f->if(debt!=null&&target!=null)
                        FinancialRepaymentEditor(snapshot,debt,f,vm,{sheet=repaymentReturn},vm.repository.json.decodeFromString<RepaymentAnchor>(target))
                    }
                }
                "notification-items"->YSheet(word("本次提醒","今回の通知"),{sheet=null}){
                    val reminders by vm.reminderItems.collectAsStateWithLifecycle()
                    reminders.forEach{i->FinancialCompactRow(i.title,outlookAmount(i.currency,i.amountMinor,i.estimated),i.account+" · "+i.date,"notification-${i.key}"){openReminder(i)}}
                }
                "payment-members"->YSheet(word("这次扣款的项目","今回の引落の項目"),{sheet=null}){
                    vm.repository.json.decodeFromString<List<CashTimelineItem>>(requireNotNull(mixedItems)).forEach{i->
                        FinancialCompactRow(i.name,outlookAmount(i.currency,i.amountMinor),i.scheduledDate,"payment-member-${i.id}"){openTimelineItem(i)}
                    }
                }
                "cash-risk"->riskAccountId?.let{id->FinancialRiskActions(snapshot,vm,id,{sheet=null},{openTimelineItem(it)},::openGroup,{sheet=null;vm.navigate("forecast")},{incomeAccount=it;incomeTarget=null;incomeArriving=false;sheet="outlook-income"},{from,to->sheet=null;requestEntry(EntryKind.TRANSFER,from,toAccountId=to)},{sheet=null;requestEntry(EntryKind.INCOME,it)})}
                "outlook-income"->{
                    val old=snapshot.expectedIncomes.firstOrNull{it.id==incomeTarget}
                    if(incomeTarget==null||old!=null)ExpectedIncomeEditor(snapshot,old,incomeArriving,vm,{sheet=null},incomeAccount)
                }
                "income-actions"->snapshot.expectedIncomes.firstOrNull{it.id==incomeTarget}?.let{income->YSheet(word("核对预计收入","収入予定を確認"),{sheet=null}) {
                    YText(income.name,18)
                    RecordFacts(listOf(word("预计金额 / 日期","予定額・日付") to (Money(Currency.valueOf(income.currency),income.amountMinor).display()+" · "+income.date)))
                    if(income.status!="CANCELLED"&&snapshot.expectedIncomeArrival(income)==null) {
                        YActionRow {
                            YButton(word("确认实际到账","入金の確認"),{incomeArriving=true;sheet="outlook-income"},Modifier.testTag("outlook-income-arrive"),primary=true)
                            YButton(word("修改预计安排","収入予定を修正"),{incomeArriving=false;sheet="outlook-income"},Modifier.testTag("outlook-income-edit"))
                            YButton(word("取消预计收入","収入予定を取消"),{vm.execute(onSuccess={sheet=null}){vm.repository.cancelExpectedIncome(book.id,income.id);vm.haptic(Haptic.Removed)}},Modifier.testTag("outlook-income-cancel"))
                        }
                    }else snapshot.expectedIncomeArrival(income)?.let{event->YButton(word("查看实际收入","実収入を見る"),{sheet=null;openRecord(event)})}?:YText(word("此预计收入已取消。","この収入予定は取消済みです。"))
                }}

                "balance-borrow"->snapshot.accounts.find{it.id==balanceAccountId}?.let{FinancialBorrowingEditor(snapshot,it,vm,{sheet=null})}
                "balance-repay"->snapshot.accounts.find{it.id==balanceAccountId}?.let{a->
                    val finance by vm.financialState.collectAsStateWithLifecycle()
                    finance?.takeIf{it.book.id==book.id}?.let{FinancialRepaymentEditor(snapshot,a,it,vm,{sheet=null})}
                }
                "finance-edit"->selectedEvent?.let{event->
                    val finance by vm.financialState.collectAsStateWithLifecycle()
                    val graph=finance?.takeIf{it.book.id==book.id}
                    val contract=snapshot.contracts.firstOrNull{it.fundingEventId==event.id}
                    val repayment=snapshot.repayments.firstOrNull{it.eventId==event.id}
                    if(event.kind==EntryKind.BORROWING.name)FinancialBorrowingEditor(snapshot,snapshot.accounts.first{it.id==event.accountId},vm,{sheet=null},contract=contract,eventId=event.id)
                    else if(graph!=null) {
                        val debt=repayment?.debtAccountId?:snapshot.storedPostings.firstOrNull{it.eventId==event.id&&snapshot.accounts.any{a->a.id==it.accountId&&AccountType.valueOf(a.type).debt}}?.accountId
                        snapshot.accounts.firstOrNull{it.id==debt}?.let{FinancialRepaymentEditor(snapshot,it,graph,vm,{sheet=null},RepaymentAnchor.Event(event.id))}
                    }
                }
                "manual-rate"->draft?.let{ManualRateEditor(snapshot,it,vm,{sheet=null})}
                "record-existing-draft"->selectedEvent?.let{event->YSheet(word("还有一笔草稿","下書きが残っています"),{sheet=null}) {
                    YButton(word("继续这笔草稿","下書きを続ける"),{vm.resumeEntry(snapshot);sheet=null},primary=true)
                    YButton(word("放弃草稿，继续当前操作","下書きを破棄して操作を続ける"),{vm.execute({
                        if(pendingRecordAction=="confirm")vm.confirmActual(snapshot,event)else vm.editEntry(snapshot,event)
                        sheet=null
                    }){vm.repository.clearDraft(book.id);vm.haptic(Haptic.Removed)}})
                }}
                "statement-existing-draft"->YSheet(word("还有一笔草稿","下書きが残っています"),{sheet=null;requestedStatement=null;requestedStatementActual=null}) {
                    YText(word("先继续已有草稿，或明确放弃后打开流水对应表单。核对文件不会自动记账。","既存の下書きを続けるか、破棄を確認して明細のフォームを開いてください。照合ファイルは自動記録しません。"),13)
                    YButton(word("继续已有草稿","既存の下書きを続ける"),{requestedStatement=null;requestedStatementActual=null;sheet=null;vm.resumeEntry(snapshot)})
                    YButton(word("放弃草稿，打开流水表单","下書きを破棄して明細フォームを開く"),{vm.execute(onSuccess={sheet=null;startStatementRequest()}){vm.repository.clearDraft(book.id);vm.haptic(Haptic.Removed)}},primary=true)
                }
                "refund-existing-draft"->selectedEvent?.let{original->YSheet(word("还有一笔草稿","下書きが残っています"),{sheet=null}) {
                    YButton(word("继续这笔草稿","下書きを続ける"),{vm.resumeEntry(snapshot);sheet=null},primary=true)
                    YButton(word("放弃草稿，记录退款","下書きを破棄して返金を記録"),{vm.execute({vm.startRefund(snapshot,original);sheet=null}){vm.repository.clearDraft(book.id);vm.haptic(Haptic.Removed)}})
                }}

                "account"->AccountEditor(snapshot,vm,{sheet=null},editAccountId,debtOnly=if(openEntry&&draft?.kind in listOf(EntryKind.INCOME,EntryKind.TRANSFER))false else null)
                "category"->CategoryEditor(snapshot,categoryKind,categoryParent,editCategory,vm,{sheet=null},
                    onUse=if(openEntry&&route=="category-picker"&&editCategory==null){id->vm.entry.value?.let{vm.changeEntry(book.id,it.copy(categoryId=id));vm.finishCategoryPick()};sheet=null} else null)
                "books"->YSheet(word("切换账本","帳簿を切替"),{sheet=null}) {
                    ready.books.filter{!it.archived&&it.deletedAt==null}.forEach{b->YButton(b.name+(if(b.id==book.id)" ✓" else ""),{if(b.id==book.id)sheet=null else if(openEntry){requestLeave(switchBook=b.id)}else if(financialDraft?.hasInput==true){switchTarget=b.id;sheet="switch-financial"}else{vm.selectBook(b.id);sheet=null}},Modifier.fillMaxWidth(),haptic=Haptic.Select)}
                    YButton(word("＋ 创建独立账本","＋ 独立した帳簿を作成"),{if(openEntry){requestLeave("new-book")}else sheet="new-book"},primary=true)
                }
                "save-template"->draft?.let{SaveTemplateSheet(snapshot,it,vm){sheet=null}}
                "existing-draft"->YSheet(word("还有一笔草稿","下書きが残っています"),{sheet=null}) {
                    YButton(word("继续这笔草稿","下書きを続ける"),{vm.resumeEntry(snapshot);sheet=null},primary=true)
                    YButton(word("放弃草稿，记新的一笔","下書きを破棄して新しく記録"),{vm.execute({if(requestedOccurrence!=null)vm.startOccurrence(snapshot,snapshot.occurrences.first{it.id==requestedOccurrence},requestedOccurrenceAmount,requestedOccurrenceBase)else startRequestedEntry(snapshot.copy(draft=null));sheet=null}){vm.repository.clearDraft(book.id);vm.haptic(Haptic.Removed)}})
                }
                "new-book"->BookEditor(null,book,vm,{sheet=null})
                "rename-book"->(ready.books.find{it.id==editBookId} ?: book).let{editing->BookEditor(editing,book,vm,{sheet=null},hasRecords=ready.overviews.firstOrNull{it.book.id==editing.id}?.let{it.recordCount>0||it.planningCount>0} ?: snapshot.events.isNotEmpty(),monthlyBudgetMinor=ready.overviews.firstOrNull{it.book.id==editing.id}?.monthlyBudgetMinor)}
                "leave-entry"->YSheet(word("这笔还未保存","この記録は未保存です"),{sheet=null}) {
                    YText(word("可以保留草稿，下次继续。原记录不会被未保存内容修改。","下書きを残して後で続行できます。元の記録は変更されません。"))
                    YButton(word("保留草稿并返回","下書きを残して戻る"),{vm.leaveEntry(book.id,true,if(leaveTarget=="new-book")"home" else leaveTarget){sheet=if(leaveTarget=="new-book")"new-book" else null}},primary=true)
                    YActionRow {
                        YButton(word("放弃修改","変更を破棄"),{vm.leaveEntry(book.id,false,if(leaveTarget=="new-book")"home" else leaveTarget){vm.haptic(Haptic.Removed);sheet=if(leaveTarget=="new-book")"new-book" else null}})
                        YButton(word("继续编辑","編集を続ける"),{sheet=null})
                    }
                }
                "switch-financial"->financialDraft?.let{session->YSheet(word("切换前保存草稿？","切替前に下書きを残しますか？"),{sheet=null}) {
                    val target=requireNotNull(switchTarget)
                    YButton(word("保留草稿并切换","下書きを残して切替"),{vm.execute(onSuccess={session.close();vm.navigate("home");sheet=null}){session.flush();vm.preferences.select(target)}},Modifier.testTag("financial-draft-switch-keep"),primary=true,enabled=!busy)
                    YActionRow {
                        YButton(word("放弃草稿并切换","下書きを破棄して切替"),{vm.execute(onSuccess={session.close();vm.navigate("home");sheet=null}){session.discard();vm.preferences.select(target)}},Modifier.testTag("financial-draft-switch-discard"),enabled=!busy)
                        YButton(word("继续编辑","編集を続ける"),{sheet=null},Modifier.testTag("financial-draft-switch-continue"))
                    }
                }}
                "switch-entry"->YSheet(word("切换前保存草稿？","切替前に下書きを残しますか？"),{sheet=null}) {
                    val target=switchTarget!!
                    YButton(word("保留草稿并切换","下書きを残して切替"),{vm.leaveEntry(book.id,true){sheet=null;vm.selectBook(target)}},primary=true)
                    YActionRow {
                        YButton(word("放弃草稿并切换","下書きを破棄して切替"),{vm.leaveEntry(book.id,false){vm.haptic(Haptic.Removed);sheet=null;vm.selectBook(target)}})
                        YButton(word("继续编辑","編集を続ける"),{sheet=null})
                    }
                }
                "delete"->selectedEvent?.takeIf{it.deletedAt==null}?.let{event->EntryLifecycleSheet(snapshot,vm,event.id,EntryLifecycleOperation.TRASH,{sheet=null},{sheet=null;vm.returnToRoute("ledger")})}

            }
            }
        }
        BookOperationConfirmation(vm)
        if(backupResult!=null)YSheet(word("备份与恢复","バックアップと復元"),onDismissBackupResult) {
            YText(if(LocalLanguage.current=="ja")backupResult.substringAfter(" / ",backupResult)else backupResult.substringBefore(" / "))
            YButton(word("知道了","確認"),onDismissBackupResult,primary=true)
        }
        if(error!=null) YSheet(word("请检查","確認してください"),{vm.error.value=null}) {val language=LocalLanguage.current;YText(error!!.lineSequence().joinToString("\n"){line->if(language=="ja")line.substringAfter(" / ",line)else line.substringBefore(" / ")});YButton(word("知道了","確認"),{vm.error.value=null},primary=true)}
        notice?.takeIf{it.bookId==book?.id&&error==null}?.let{
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom=95.dp),contentAlignment=Alignment.BottomCenter){
                YToast(word(it.zh,it.ja),Modifier.widthIn(max=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp*.9f),tone=it.tone)
            }
        }
        }
    }
    }
}

@Composable private fun Detail(s:BookSnapshot,e:EventEntity,onEdit:()->Unit,onDelete:()->Unit,vm:AppViewModel,onRefund:()->Unit,onConfirm:()->Unit,onRecord:(EventEntity)->Unit,onMerchantHistory:()->Unit) {
    RecordDetailCore(s,e)
    s.settlements.find{it.eventId==e.id}?.takeIf{it.settlementDate!=e.date||it.rateSource=="statement"||it.accountCurrency!=e.currency||!it.confirmed||e.kind==EntryKind.REFUND.name}?.let{settlement->
        RecordFacts(listOf(
            word("原币金额","原通貨額") to Money(Currency.valueOf(e.currency),e.amountMinor).display(),
            (if(settlement.confirmed)word("账户实际入账","口座の実計上額")else word("预计入账 · 待确认","計上見込み・確認待ち")) to Money(Currency.valueOf(settlement.accountCurrency),settlement.accountMinor).display(),
            word("原预计入账","元の計上見込み") to settlement.expectedMoney().display(),
            word("实际 / 预计入账日期","実際・予定計上日") to settlement.settlementDate,
            word("保存的换算来源 / 日期","保存した換算情報・日付") to ((when(settlement.rateSource){"manual"->word("手动填写","手入力");"statement"->word("核对流水","照合明細");else->settlement.rateSource})+" · "+settlement.rateDate)
        ),audit=true)
    }
    if(e.cardPaymentChoice!=null) {
        val finance by vm.financialState.collectAsStateWithLifecycle()
        CardPaymentFacts(e,finance?.takeIf{it.book.id==s.book.id}?.rules?.firstOrNull{it.id==e.cardPaymentRuleId},s.accounts.first{it.id==e.accountId}.currency)
    }
    StoredReferenceRates(s.settlements.firstOrNull{it.eventId==e.id}?.referenceRatesJson)
    if(e.currency!=s.book.currency&&e.kind in listOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name,EntryKind.REFUND.name))YText(word("本位币统计：","基準通貨集計：")+Money(Currency.valueOf(s.book.currency),e.baseMinor).display(),12,number=true)
    if(e.kind==EntryKind.EXPENSE.name&&e.budgetExcluded)YText(word("不计入预算","予算に含めない"),11)
    if(e.historicalIncluded)YText(word("已包含在期初余额","期首残高に含まれます"),11)
    val settlement=s.settlements.find{it.eventId==e.id}
    if(e.kind in listOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name,EntryKind.REFUND.name)&&settlement!=null&&(settlement.accountCurrency!=e.currency||!settlement.confirmed))YButton(word("确认实际入账金额","実計上額を確認"),onConfirm,primary=true)
    s.repayments.firstOrNull{it.eventId==e.id}?.let{FinancialRepaymentFacts(s,e,it,vm)}
    RecordStatementSides(s,e,vm)
    s.contracts.firstOrNull{it.fundingEventId==e.id}?.let{FinancialBorrowingFacts(s,it)}
    s.transfers.find{it.eventId==e.id}?.let{TransferFacts(s,e,it,s.expenseComponents.filter{c->c.eventId==e.id})}
    val linked=s.settlements.filter{it.originalEventId==e.id}
    val refunds=s.visibleEvents.filter{r->linked.any{it.eventId==r.id}}
    val expense=e.kind==EntryKind.EXPENSE.name
    if(expense) {
        if(refunds.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().testTag("refund-history"),verticalArrangement=Arrangement.spacedBy(15.dp)) {
            ThemeSection(word("原消费与退款","元の購入と返金"),"REFUND HISTORY")
            RecordFacts(listOf(
                word("原币累计退款","原通貨の返金合計") to Money(Currency.valueOf(e.currency),refunds.filter{r->linked.any{it.eventId==r.id&&it.confirmed}}.sumOf{it.amountMinor}).display(),
                word("原消费月剩余净支出","元の購入月の純支出残額") to Money(Currency.valueOf(s.book.currency),s.netExpense(e)).display()
            ),audit=true)
            val confirmedOriginal=refunds.filter{r->linked.any{it.eventId==r.id&&it.confirmed}}.sumOf{it.amountMinor}
            if(confirmedOriginal==e.amountMinor&&s.netExpense(e)!=0L)YText(word("原币已全额退款，剩余为退款换算 / 收支差异，不据此认定手续费。","原通貨は全額返金済み。残額は換算・収支の差額で、手数料とは断定しません。"),11,color=LocalYohaku.current.muted)
            TransactionList(s,refunds.sortedByDescending{it.date},onRecord)
            }
        }
    }
    // Edit shares the refund line at the refund button's height; without a refund it keeps that slot alone.
    YActionRow {
        YButton("↺ "+word("编辑记录","記録を編集"),onEdit,Modifier.testTag("record-edit-button"),primary=true,compact=true)
        if(expense&&refunds.sumOf{it.amountMinor}<e.amountMinor)YButton(word("记录退款","返金を記録"),onRefund)
    }
    if(expense&&refunds.sumOf{it.amountMinor}>=e.amountMinor)YText(word("原币退款已全部记录，实际收支差额仍保留在原消费月。","原通貨の返金は全額記録済み。実収支の差額は元の購入月に保持します。"),11)
    settlement?.originalEventId?.let{id->s.visibleEvents.find{it.id==id}?.let{original->YLink(word("查看原消费","元の購入を見る"),{onRecord(original)})}}
    s.occurrences.filter{it.eventId==e.id}.takeIf{it.isNotEmpty()}?.let{list->RecordFacts(list.map{o->word("关联周期实例","関連する定期予定") to (o.name+" · "+o.scheduledDate)},audit=true)}
    s.treats.find{it.eventId==e.id}?.let{treat->
        ThemeSection(word("活动内互请份额","シーンのごちそうの取り分"),"SHARED PORTIONS")
        s.allocations.filter{it.treatId==treat.id}.forEach{a->YText((if(a.participant=="ME")word("本人","自分")else s.friends.first{it.id==a.friendId}.name)+" · "+Money(Currency.valueOf(treat.currency),a.amountMinor).display(),14)}
    }
    s.reserveUses.filter{it.eventId==e.id}.forEach{u->YText(word("使用预留：","使用した確保：")+s.reserves.first{it.id==u.reserveId}.name+" · "+Money(Currency.valueOf(s.book.currency),u.amountMinor).display(),13)}
    RecordMediaPanel(s,e,vm)
    RevisionHistory(s,e,vm)
    YActionRow {
        YLink(word("商户操作历史","お店の操作履歴"),onMerchantHistory,Modifier.testTag("record-merchant-history"))
        YLink(word("移至回收站","ごみ箱に移動"),onDelete,Modifier.testTag("record-trash-preview"))
    }
}

@Composable private fun CategoryPicker(vm:AppViewModel,s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit,onCreate:(String?)->Unit,onChoose:()->Unit) {
    val t=LocalYohaku.current
    CategoryCover(income=d.kind==EntryKind.INCOME)
    if(d.id==null&&d.occurrenceId==null&&d.kind!=EntryKind.REFUND)CategoryKindTabs(d.kind){vm.switchEntryKind(s,it)}
    CategorySectionCaption()
    var search by rememberSaveable(s.book.id,d.kind){mutableStateOf("")}
    var expanded by rememberSaveable(s.book.id,d.kind){mutableStateOf(s.categories.find{it.id==d.categoryId}?.let{listOf(it.parentId?:it.id)} ?: emptyList())}
    val categories=s.categories.filter{s.categoryEnabled(it.id)&&it.kind==d.kind.name}
    val roots=categories.filter{it.parentId==null}
    fun matches(root:CategoryEntity,query:String)=root.name.contains(query.trim(),true)||categories.any{it.parentId==root.id&&it.name.contains(query.trim(),true)}
    val recentIds by remember(s.book.id,d.kind){vm.recentCategories(s.book.id,d.kind)}.collectAsStateWithLifecycle(emptyList())
    val recent=recentIds.mapNotNull{id->categories.find{it.id==id}}
    val favorite=categories.filter{it.favorite}
    if(favorite.isNotEmpty())CategoryShortcuts(word("我的常用 · 一步选择","よく使うカテゴリ・直接選択"),favorite.map{it.id to ("★ "+s.path(it.id))}){id->onChange(d.copy(categoryId=id));onChoose()}
    if(recent.isNotEmpty())CategoryShortcuts(word("最近使用 · 直接选择","最近使ったカテゴリ・直接選択"),recent.map{it.id to s.path(it.id)}){id->onChange(d.copy(categoryId=id));onChoose()}
    if(categories.isNotEmpty())YSearch(word("搜索分类","カテゴリを検索"),search,{query->
        search=query
        if(query.isNotBlank())expanded=(expanded+roots.filter{matches(it,query)}.map{it.id}).distinct()
    },category=true,displayPlaceholder=word("搜索一级或二级分类","親・子カテゴリを検索"))
    val visibleRoots=roots.filter{search.isBlank()||matches(it,search)}
    // Magazine groups are separated by their own hairline; the other themes use card gaps.
    if(visibleRoots.isNotEmpty())Column(Modifier.fillMaxWidth().padding(top=5.dp,bottom=7.dp),verticalArrangement=Arrangement.spacedBy(if(t.id=="magazine")0.dp else 12.dp)){
        visibleRoots.forEach{c->
            val children=categories.filter{it.parentId==c.id}
            CategoryGroup(c.name,roots.indexOf(c),children.map{it.id to it.name},c.id in expanded,
                {if(children.isEmpty()){onChange(d.copy(categoryId=c.id));onChoose()}else expanded=if(c.id in expanded)expanded-c.id else expanded+c.id},
                {onChange(d.copy(categoryId=c.id));onChoose()},
                {id->onChange(d.copy(categoryId=id));onChoose()},{onCreate(c.id)},id=c.id,icon=resolveCategoryIcon(c.id,s.categories)){resolveCategoryIcon(it,s.categories)}
        }
    }
    if(search.isNotBlank()&&visibleRoots.isEmpty())YText(word("没有找到分类，可以新建自己的分类。","カテゴリがありません。自分で追加できます。"),12,Modifier.testTag("category-no-results"),color=t.muted)
    if(categories.isEmpty())YEmpty(word("还没有分类，从你自己的用途开始。","カテゴリはまだありません。自分の使い道から。"),{onCreate(null)},word("创建第一个分类","最初のカテゴリを作成"))
    else YButton(word("＋ 新建分类","＋ カテゴリを作成"),{onCreate(null)},primary=true)
    CategoryStepFooter()
}

@Composable private fun EntryFieldColumn(content:@Composable ColumnScope.(MutableState<YDateSelection?>)->Unit) {
    val activeDate=remember{mutableStateOf<YDateSelection?>(null)}
    CompositionLocalProvider(LocalDismissFieldCalendar provides { activeDate.value=null }) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp)) { content(activeDate) }
    }
}

@Composable internal fun EntryForm(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit,onSave:()->Unit,onAccount:()->Unit,onCategory:()->Unit,busy:Boolean,onCancelEdit:()->Unit,onRate:()->Unit={},onPreviewExisting:(String)->Unit={},onExitActivity:()->Unit={},referenceService:ReferenceRates?=null,mediaContent:@Composable ()->Unit={},mediaOption:@Composable ()->Unit={},locationContent:@Composable ()->Unit={},focusAmount:Boolean=false,onAmountFocused:()->Unit={},onSaveTemplate:()->Unit={}) {
    val t=LocalYohaku.current;val eligible=s.entryAccounts(d.kind,d.accountId.takeIf{d.id!=null});val a=eligible.find{it.id==d.accountId};val currency=a?.currency ?: s.book.currency
    val foreign=d.originalCurrency!=null&&d.originalCurrency.name!=currency
    val occurrence=s.occurrences.find{it.id==d.occurrenceId}
    val confirmingOccurrence=occurrence!=null&&d.id==null
    val existingId=d.occurrenceLinkEventId
    val accountText=if(foreign)d.accountAmount else d.amount
    fun changeAccountAmount(value:String) {
        val clearBase=d.referenceBaseLinked
        val next=if(foreign)d.copy(accountAmount=value,referenceAccountLinked=false)else d.copy(amount=value)
        onChange(next.copy(baseAmount=if(clearBase)""else d.baseAmount))
    }
    val amountFocus=remember{androidx.compose.ui.focus.FocusRequester()}
    LaunchedEffect(focusAmount){if(focusAmount){withFrameNanos{};amountFocus.requestFocus();onAmountFocused()}}
    EntrySummary(s.book.name,s.path(d.categoryId),d.id!=null,onCategory)
    if(confirmingOccurrence) {
        ThemeAuditPanel(occurrence!!.name,Modifier.testTag("occurrence-payment-context")) {
            RecordFacts(listOf(
                word("周期安排日期","定期予定日") to occurrence.scheduledDate,
                word("原预计金额","元の見込み額") to (occurrence.amountMinor?.let{Money(Currency.valueOf(occurrence.currency),it).display()}?:word("金额未定","金額未定"))
            ),audit=true)
        }
    }
    EntryFieldColumn { activeDate ->
        Column(Modifier.fillMaxWidth().padding(bottom=4.dp)){
            YField(word("金额","金額")+" · "+currency,accountText,{changeAccountAmount(it)},Modifier.focusRequester(amountFocus).testTag("entry-amount"),numeric=true,emphasizeAmount=true,expressionCurrency=Currency.valueOf(currency),amountSymbol=Currency.valueOf(currency).symbol.takeLast(1),displayLabel=(if(confirmingOccurrence&&d.settlementConfirmed)word("实际支付金额","実際の支払額")else if(!d.settlementConfirmed)word("预计入账金额","計上見込額")else if(foreign||currency!=s.book.currency)word("账户实际入账金额","口座の実際の計上額")else word("金额","金額"))+" · "+currency)
            EntryCurrencyControls(d,currency,onChange)
            if(foreign&&referenceService!=null)ReferenceRatePanel(referenceService,d.originalCurrency!!,Currency.valueOf(currency),d.referenceQueryDate?:d.date,
                enabled=!d.settlementConfirmed,autoKey=d.amount+"/"+d.accountAmount+"/"+d.settlementConfirmed,
                onAuto={q->if(d.id==null&&!d.settlementConfirmed&&d.accountAmount.isBlank()&&runCatching{Money.parse(d.amount,q.base).minor>0}.getOrDefault(false))onChange(applyReferenceAccountAmount(d,Currency.valueOf(currency),q))},
                onUse={q->onChange(applyReferenceAccountAmount(d,Currency.valueOf(currency),q))})
            val baseText=if(currency==s.book.currency)accountText else d.baseAmount
            val base=if(baseText.isBlank()){if(currency==s.book.currency)Money(Currency.valueOf(s.book.currency),0) else null} else runCatching{if(currency==s.book.currency)AmountExpression.money(baseText,Currency.valueOf(s.book.currency))else Money.parse(baseText,Currency.valueOf(s.book.currency))}.getOrNull()
            YText(word("本位币参考","基準通貨の参考")+" "+(base?.display()?:"—"),if(t.id=="journal")11 else 9,Modifier.padding(top=16.dp).testTag("entry-base-caption"),color=t.muted,lineHeightMultiplier=1.9f,cssLineBox=true)
            if(foreign||currency!=s.book.currency)YLink(word("查看 / 手动填写换算","換算を確認・手入力"),onRate)
        }
        if(currency!=s.book.currency) {
            YField(word("本位币统计金额","基準通貨の集計額")+" · "+s.book.currency,d.baseAmount,{onChange(d.copy(baseAmount=it,referenceBaseLinked=false))},numeric=true)
            if(referenceService!=null)ReferenceRatePanel(referenceService,Currency.valueOf(currency),Currency.valueOf(s.book.currency),d.referenceQueryDate?:d.date,
                autoKey=accountText+"/"+d.baseAmount,
                onAuto={q->if(d.id==null&&d.baseAmount.isBlank()&&runCatching{AmountExpression.money(accountText,q.base).minor>0}.getOrDefault(false))onChange(applyReferenceBaseAmount(d,Currency.valueOf(currency),Currency.valueOf(s.book.currency),q))},
                onUse={q->onChange(applyReferenceBaseAmount(d,Currency.valueOf(currency),Currency.valueOf(s.book.currency),q))})
        }
        if(eligible.isNotEmpty())YSelect(if(d.kind==EntryKind.INCOME)word("到账账户","入金口座") else word("付款账户","支払口座"),d.accountId,eligible.map{it.id as String? to it.name},{id->
            val next=eligible.first{it.id==id}
            onChange(if(a!=null&&a.currency!=next.currency)d.copy(accountId=id,originalCurrency=d.originalCurrency?:Currency.valueOf(a.currency),accountAmount="",baseAmount="",settlementConfirmed=false,manualRate="",rateSource="manual",referenceExpectedFromMinor=null,referenceExpectedToMinor=null,referenceExpectedAccountMinor=null,referenceExpectedBaseMinor=null,referenceRates=emptyList())
                else d.copy(accountId=id))
        },columns=2)
        else {YText(if(d.kind==EntryKind.INCOME)word("还没有到账账户","入金口座がありません") else word("还没有付款账户","支払口座がありません"),14);YButton(word("添加第一个账户","最初の口座を追加"),onAccount,primary=true)}
        if(d.kind==EntryKind.EXPENSE&&a?.type==AccountType.CREDIT.name)CardPaymentFields(s,d,onChange)
        if((s.features?.activityMode==true||d.activityId!=null)&&d.kind==EntryKind.EXPENSE) {
            s.features?.activeActivityId?.let{id->s.activities.find{it.id==id}?.let{YText(word("正在记录：","記録中：")+it.name,13);YLink(word("退出活动记录模式","シーンの記録モードを終了"),onExitActivity)}}
            YSelect(word("活动 / 可选","シーン・任意"),d.activityId,listOf(null to word("日常","日常"))+s.activities.filter{it.deletedAt==null||d.id!=null&&it.id==d.activityId}.map{it.id as String? to (it.name+if(it.deletedAt!=null)word(" · 已删除，计入日常","・削除済み、日常に計上")else "")},{onChange(d.copy(activityId=it,reserveId=null,reserveAmount="",treatEnabled=false,treatFriends=emptyList(),treatWeights=emptyMap()))})
            d.activityId?.let{activityId->
                val choices=s.reserves.filter{it.activityId==activityId&&(it.id==d.reserveId||it.active&&s.reserveRemaining(it,d.id)>0)}
                if(choices.isNotEmpty()) {
                    YSelect(word("使用预留 / 可选","確保を使用・任意"),d.reserveId,listOf(null to word("不使用","使用しない"))+choices.map{it.id as String? to it.name+" · "+Money(Currency.valueOf(s.book.currency),s.reserveRemaining(it,d.id)).display()},{onChange(d.copy(reserveId=it,reserveAmount=""))})
                    if(d.reserveId!=null)YField(word("使用金额 / 留空按本次支出","使用額・空欄なら今回の支出額"),d.reserveAmount,{onChange(d.copy(reserveAmount=it))},numeric=true)
                }
                YToggle(word("本人付款 · 活动内互请","自分の支払・シーンのごちそう"),d.treatEnabled,{onChange(d.copy(treatEnabled=it))})
                if(d.treatEnabled)TreatSplitFields(s,activityId,d.originalCurrency?:Currency.valueOf(currency),d.treatFriends,d.treatMode,d.treatWeights,{onChange(d.copy(treatFriends=it))},{onChange(d.copy(treatMode=it))},{onChange(d.copy(treatWeights=it))})
            }
        }
        if(d.kind==EntryKind.EXPENSE)locationContent()
        if(d.kind==EntryKind.EXPENSE)EntryMerchantInput(s,d,onChange)
        else YField(word("名称 / 说明","名称 / 内容"),d.merchant,{onChange(d.copy(merchant=it,merchantId=null,merchantManuallyEdited=true))})
        YDateFields(listOf(YDateField("date",if(confirmingOccurrence)word("实际付款日期","実際の支払日")else word("日期","日付"),d.date))+if(foreign||!d.settlementConfirmed||d.settlementDate!=d.date||d.rateSource=="statement"||d.id!=null)listOf(YDateField("settlementDate",word("实际 / 预计入账日期","実際・予定計上日"),d.settlementDate))else emptyList(),activeDate.value,{activeDate.value=it},{index,date->
            onChange(if(index=="date")d.copy(date=date,settlementDate=if(d.settlementDate==d.date)date else d.settlementDate)else d.copy(settlementDate=date))
        })
        EntryNotes(d.id,d.note,{onChange(d.copy(note=it))}){
            Column {
                if(a!=null)HistoricalOpeningToggle(a.openingDate,d.historicalIncluded){onChange(d.copy(historicalIncluded=it))}
                if(d.kind==EntryKind.EXPENSE)BudgetExcludedToggle(d.budgetExcluded,topDivider=false){onChange(d.copy(budgetExcluded=it))}
            }
            if(d.kind==EntryKind.EXPENSE&&a?.type==AccountType.CREDIT.name)CardBillingMonthField(s,d,onChange)
            mediaOption()
        }
        mediaContent()
        if(confirmingOccurrence) {
            val candidates=s.visibleEvents.filter{e->e.kind==EntryKind.EXPENSE.name&&s.occurrences.none{it.eventId==e.id&&it.status=="COMPLETED"&&it.id!=d.occurrenceId}}
            YSelect(word("关联已记流水，或新增一次","既存記録に関連付け、または新規"),existingId,
                listOf(null to word("尚未记账，确认后新增","未記録・確認後に追加"))+candidates.map{it.id as String? to (it.date+" · "+it.merchant.ifBlank{s.path(it.categoryId)}+" · "+s.accountMoney(it).display())},{onChange(d.copy(occurrenceLinkEventId=it))})
            YText(if(existingId==null&&!d.settlementConfirmed)word("这笔消费按预计入账金额计入预算，保存后解除原周期预留，避免双算。账户实际金额仍待确认；已记过时请选择已有流水。","この支出は計上見込額で予算に含め、保存後に元の定期予定を解除して二重計算を防ぎます。口座の実額は確認待ちです。記録済みなら既存記録を選んでください。")else if(existingId==null)word("已手动记过时请选择对应流水，避免重复记账。实际确认后解除这次预留。","手動記録済みなら関連する記録を選択。重複せず、実際の確認後に予定を解除します。")else word("采用所选已有支出的金额和日期，不使用本表单输入，也不新增记录或附件；确认后解除这次预留。","選択した既存支出の金額・日付を使用します。このフォームの入力や添付は追加せず、確認後に予定を解除します。"),11,Modifier.testTag("occurrence-payment-note"),color=t.muted)
        }
        // Docked in the sheet footer normally; inline while the keyboard is up, where its own 12dp above and below keep the former 25dp / 14dp gaps.
        val saveAmount=if(existingId!=null)null else runCatching{AmountExpression.money(accountText,Currency.valueOf(currency))}.getOrNull()?.takeIf{it.minor>0}?.display()
        Box(Modifier.padding(top=13.dp)){EntrySaveArea(d.id!=null,busy,existingId!=null||a!=null,{existingId?.let(onPreviewExisting)?:onSave()},onCancelEdit,if(existingId!=null)word("预览关联已有支出","既存支出との関連を確認")else if(confirmingOccurrence&&!d.settlementConfirmed)word("记录消费并解除预留","支出を記録して予定を解除")else if(confirmingOccurrence)word("确认付款并解除预留","支払を確認して予定を解除")else null,saveAmount)}
        if(d.id==null&&d.occurrenceId==null&&d.kind in listOf(EntryKind.EXPENSE,EntryKind.INCOME))Box(Modifier.fillMaxWidth().padding(top=2.dp),contentAlignment=Alignment.Center){YLink(word("把这笔存为模板","この記録をテンプレートに保存"),onSaveTemplate,Modifier.testTag("entry-save-template"))}
    }
}

@Composable internal fun CategoryManagement(s:BookSnapshot,onCreate:(String?,EntryKind)->Unit,onEdit:(CategoryEntity)->Unit,onFavorite:(CategoryEntity)->Unit,onRestore:(CategoryEntity)->Unit) {
    YLead(word("用途有层次，记录更清楚。","使い道を、親と子で整理。"),word("一级归纳，二级细分。直接记入一级的消费列为未细分。","親で集計、子で詳細。親への直接記録は内訳未分類。"),"CATEGORIES / TWO LEVELS",pageFlow=true)
    listOf(EntryKind.EXPENSE,EntryKind.INCOME).forEachIndexed{index,kind->
        ThemeSection(if(kind==EntryKind.EXPENSE)word("支出分类","支出カテゴリ") else word("收入分类","収入カテゴリ"),previousBottomPadding=if(index==0)10 else 0)
        val roots=s.categories.filter{it.kind==kind.name&&it.parentId==null&&it.active}
        if(roots.isEmpty()&&s.categories.none{it.kind==kind.name})YEmpty(word("从自己的用途开始，尚无预建分类。","自分の使い道から。初期カテゴリはありません。"))
        else Column(Modifier.fillMaxWidth().padding(top=5.dp,bottom=17.dp),verticalArrangement=Arrangement.spacedBy(17.dp)){roots.forEach{root->
            CategoryManageGroup(root.id,root.name,root.favorite,s.categories.filter{it.parentId==root.id&&it.active}.map{it.id to (it.name+(if(it.favorite)" ★" else ""))},{onEdit(root)},
                {id->onEdit(s.categories.first{it.id==id})},{onCreate(root.id,kind)},first=root===roots.first(),icon=resolveCategoryIcon(root.id,s.categories),iconOf={resolveCategoryIcon(it,s.categories)}){id->s.categories.first{it.id==id}.icon.let{it==null||categoryIconOf(it)==null}}
        }}
        YButton(word("＋ 添加一级分类","＋ 親カテゴリを追加"),{onCreate(null,kind)},Modifier.testTag("category-kind-add-${kind.name}"),primary=true)
        CategoryArchiveShelf(s,kind,onEdit,onRestore)
    }
    CategoryFavorites(s,onFavorite)
}

@Composable private fun CategoryEditor(s:BookSnapshot,kind:EntryKind,parentId:String?,original:CategoryEntity?,vm:AppViewModel,onClose:()->Unit,onUse:((String)->Unit)?=null) {
    var managing by remember(original?.id){mutableStateOf(false)}
    if(managing&&original!=null){CategoryManagementSheet(s,original,vm,onClose);return}
    var name by remember(original?.id){mutableStateOf(original?.name.orEmpty())}
    var parent by remember(original?.id,parentId){mutableStateOf(parentId)}
    var saving by remember(original?.id){mutableStateOf(false)}
    var icon by remember(original?.id){mutableStateOf(original?.icon)}
    var picked by remember(original?.id){mutableStateOf(original!=null)}
    var picking by remember(original?.id){mutableStateOf(false)}
    val parentCategory=s.categories.find{it.id==parent}
    val parentIcon=parentCategory?.let{resolveCategoryIcon(it.id,s.categories)}
    // A new category follows its name until the user picks; a child keeps only a suggestion that differs from its parent.
    val chosen=if(picked)icon else suggestCategoryIcons(name).firstOrNull()?.takeIf{it!=parentIcon}
    val shown=chosen?:parentIcon?:DEFAULT_CATEGORY_ICON
    if(picking){CategoryIconSheet(name.trim(),shown,parentCategory?.name,{icon=it;picked=true;picking=false},{icon=null;picked=true;picking=false},{picking=false});return}
    YSheet(if(original==null)word("创建一级 / 二级分类","親・子カテゴリを作成") else word("编辑分类","カテゴリを編集"),onClose) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp)){
            Box(Modifier.padding(top=if(LocalYohaku.current.id=="objects")15.dp else 0.dp)){
                YText(word("一级归纳用途，二级记录细节。最多两级，也可以只用一级。","親で用途をまとめ、子で詳しく記録。最大2階層、親だけでも使えます。"),11,Modifier.testTag("category-editor-intro"),color=LocalYohaku.current.muted,lineHeightMultiplier=1.9f,cssLineBox=true)
            }
            YField(word("分类名称","カテゴリ名"),name,{name=it})
            CategoryIconField(shown,when{chosen!=null&&picked->word("已自选","自分で選択");chosen!=null->word("按名称推荐","名前からおすすめ");parentCategory!=null->word("沿用一级「${parentCategory.name}」","親「${parentCategory.name}」と同じ");else->word("通用图标","標準アイコン")},
                suggestCategoryIcons(name).filter{it!=shown}.take(5),{picking=true}){icon=it;picked=true}
            if(original==null)YSelect(word("分类层级","階層"),parent,listOf(null to word("无 · 创建为一级分类","なし・親カテゴリとして作成"))+s.categories.filter{s.categoryEnabled(it.id)&&it.kind==kind.name&&it.parentId==null}.map{it.id as String? to it.name},{parent=it},displayLabel=word("归属一级分类","親カテゴリ"))
            else Box(Modifier.padding(vertical=4.dp)){
                SetupNote(if(s.categories.any{it.parentId==original.id})word("已有子分类，保持为一级分类。","子カテゴリがあるため親カテゴリを保持。") else word("归属一级分类","親カテゴリ")+" · "+(s.categories.firstOrNull{it.id==original.parentId}?.name?:word("无 · 一级分类","なし・親カテゴリ")),pageFlow=false,modifier=Modifier.testTag("category-parent-fixed"))
            }
            if(original!=null)YLink(if(original.active)word("归档、调整归属或删除","アーカイブ・親の変更・削除") else word("取消归档、调整归属或删除","アーカイブ解除・親の変更・削除"),{managing=true},Modifier.testTag("category-manage"))
            Box(Modifier.padding(top=15.dp)){
                YButton(if(onUse!=null)word("创建并使用","作成して使う") else word("保存分类","カテゴリを保存"),{
                    if(saving)return@YButton
                    saving=true
                    val submittedName=name;val submittedParent=parent;val submittedFavorite=original?.favorite?:false;val submittedIcon=chosen
                    var savedId:String?=null
                    vm.execute(onSuccess={vm.haptic(Haptic.Done);if(onUse!=null)onUse(savedId!!) else onClose()},onComplete={saving=false}){savedId=vm.repository.saveCategory(s.book.id,submittedName,kind,submittedParent,original?.id,submittedFavorite,CategoryIconChoice.Set(submittedIcon))}
                },Modifier.testTag("category-editor-save"),primary=true,enabled=!saving)
            }
        }
    }
}

@Composable internal fun AccountEditor(s:BookSnapshot,vm:AppViewModel,onClose:()->Unit,accountId:String?=null,debtOnly:Boolean?=null,openingProof:OpeningProof?=null,suggestedOpening:Long?=null) {
    val original=s.accounts.firstOrNull{it.id==accountId}
    if(accountId!=null&&original==null) {
        YSheet(word("编辑账户与期初信息","口座・期首情報を編集"),onClose) {
            YText(word("待编辑账户已不存在，请关闭后重新选择账户。","編集する口座が見つかりません。閉じて口座を選び直してください。"),modifier=Modifier.testTag("account-edit-missing"))
            YButton(word("关闭","閉じる"),onClose,Modifier.testTag("account-edit-missing-close"))
        }
        return
    }
    val types=AccountType.entries.filter{debtOnly==null||it.debt==debtOnly}
    var name by rememberSaveable(original?.id){mutableStateOf(original?.name.orEmpty())}
    var type by rememberSaveable(original?.id,debtOnly){mutableStateOf(original?.let{AccountType.valueOf(it.type)} ?: types.first())}
    var currency by rememberSaveable(original?.id){mutableStateOf(Currency.valueOf(original?.currency ?: s.book.currency))}
    var opening by rememberSaveable(original?.id){mutableStateOf(original?.let{Money(currency,suggestedOpening?:openingProof?.suggested?:it.openingMinor).decimal.toPlainString()} ?: "0")}
    var date by rememberSaveable(original?.id){mutableStateOf(original?.openingDate ?: s.book.startDate)}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    var saving by remember(original?.id){mutableStateOf(false)}
    var reminderChange by rememberSaveable(original?.id){mutableStateOf<Boolean?>(null)}
    var cardDefault by rememberSaveable(original?.id){mutableStateOf(original?.defaultCardPayment?:"SINGLE")}
    var hasHistory by remember(original?.id){mutableStateOf(original!=null)}
    LaunchedEffect(original?.id,s) {if(original!=null)vm.execute{hasHistory=vm.repository.accountUsage(s.book.id,original.id).inUse}}
    YSheet(if(original==null)word("添加账户与期初信息","口座・期首情報を追加") else word("编辑账户与期初信息","口座・期首情報を編集"),onClose) {
        Column(Modifier.fillMaxWidth().testTag("account-form")){
        Box(Modifier.padding(bottom=20.dp)){SetupNote(if(!s.book.initialized)word("首次设置 · 不计收入或消费","初回設定・収入と支出に含めません") else word("账户币种决定余额与实际入账金额","口座通貨が残高と計上額の基準"),pageFlow=false,modifier=Modifier.testTag("account-setup-label"))}
        if(original==null)YSelect(word("账户类型","種類"),type,types.map{it to accountTypeName(it)},{type=it},modifier=Modifier.padding(bottom=16.dp),displayLabel=word("账户类型","口座の種類"))
        else Box(Modifier.padding(bottom=16.dp)){RecordFacts(listOf(word("账户类型","口座の種類") to accountTypeName(type)))}
        YField(word("账户名称","口座名"),name,{name=it},Modifier.padding(bottom=if(hasHistory)17.dp else 16.dp))
        if(!hasHistory)YSelect(word("账户币种","通貨"),currency,Currency.entries.map{it to (it.name+" · "+when(it){Currency.JPY->word("日元","日本円");Currency.CNY->word("人民币","人民元");Currency.USD->word("美元","米ドル")})},{currency=it},modifier=Modifier.padding(bottom=16.dp),displayLabel=word("账户币种","口座通貨"))
        else Box(Modifier.padding(bottom=17.dp)){AccountCurrencyFixed(currency.name)}
        if(type in listOf(AccountType.CREDIT,AccountType.BANK))YToggle(word("在首页提醒核对","ホームで照合を知らせる"),reminderChange?:original?.statementReminderEnabled?:true,{reminderChange=it},Modifier.testTag("account-statement-reminder"))
        if(type==AccountType.CREDIT)YSelect(word("卡片默认付款方式","カードの既定支払方法"),cardDefault,cardPaymentDefaults.map{it to cardPaymentLabel(it)},{cardDefault=it},Modifier.testTag("account-default-card-payment"))
        YField(if(type.debt)word("期初欠款","期首借入残高") else word("期初余额","期首残高"),opening,{opening=it},Modifier.padding(bottom=16.dp),numeric=true,displayLabel=(if(type.debt)word("期初未还本金","期首未返済元金") else word("期初实际余额","期首実残高"))+" · "+currency.name)
        if(suggestedOpening!=null)YText(word("预填值来自期初校正，请核对后保存","期首の確認から入力した値です。確認して保存してください"),13)
        YDateFields(listOf(YDateField("date",word("余额 / 欠款对应日期","残高・借入の基準日"),date)),owner,{owner=it},{_,v->date=v})
        if(original!=null){
            val proposed=opening.toBigDecimalOrNull()?.let{runCatching{Money.parseSigned(opening,currency).minor}.getOrNull()}
            if(proposed!=null&&proposed!=original.openingMinor)YText(word("保存后账户余额：","保存後の残高：")+Money(currency,Math.addExact(s.balance(original)-original.openingMinor,proposed)).display(),16,Modifier.padding(top=16.dp),number=true)
        }
        if(original==null && type.debt)key(type){AccountBillingSetup(s,vm,name,type,currency,opening,date,cardDefault.takeIf{type==AccountType.CREDIT},reminderChange){id->
            vm.haptic(Haptic.Done);onClose();vm.entry.value?.takeIf{it.accountId==null}?.let{vm.changeEntry(s.book.id,it.copy(accountId=id))}
        }}else YButton(word("保存账户信息","口座情報を保存"),{
            if(saving)return@YButton
            saving=true
            val submittedName=name;val submittedType=type;val submittedCurrency=currency;val submittedOpening=opening;val submittedDate=date
            var id:String?=null
            vm.execute(onSuccess={vm.haptic(Haptic.Done);onClose();vm.entry.value?.takeIf{it.accountId==null}?.let{vm.changeEntry(s.book.id,it.copy(accountId=id))}},onComplete={saving=false}){
                id=vm.repository.withOpeningProof(openingProof){vm.repository.saveAccount(s.book.id,submittedName,submittedType,submittedCurrency,Money.parseSigned(submittedOpening,submittedCurrency),submittedDate,accountId,cardDefault.takeIf{submittedType==AccountType.CREDIT},reminderChange)}
            }
        },Modifier.padding(top=31.dp).testTag("account-save-button"),primary=true,enabled=!saving)
        }
    }
}

@Composable internal fun BookEditor(original:BookEntity?,current:BookEntity,vm:AppViewModel,onClose:()->Unit,hasRecords:Boolean=false,monthlyBudgetMinor:Long?=original?.budgetMinor) {
    var name by rememberSaveable(original?.id){mutableStateOf(original?.name.orEmpty())};var currency by rememberSaveable(original?.id){mutableStateOf(Currency.valueOf(original?.currency?:current.currency))}
    val month=rememberSaveable(original?.id){YearMonth.now(vm.repository.clock).toString()}
    var budget by rememberSaveable(original?.id){mutableStateOf(monthlyBudgetMinor?.let{Money(Currency.valueOf(original?.currency?:current.currency),it).decimal.toPlainString()}.orEmpty())}
    var review by remember{mutableStateOf<BudgetChangeReview?>(null)}
    var refreshed by remember{mutableStateOf(false)}
    var saving by remember(original?.id){mutableStateOf(false)}
    if(review!=null) {
        val value=review!!
        YSheet(word("账本与月预算变化","帳簿と月予算の変化"),{review=null}) {
            if(refreshed)YText(word("资料已变化，请重新确认。","情報が変わりました。再確認してください。"),12)
            RecordFacts(listOf(word("账本名称","帳簿名") to (value.snapshot.book.name+" → "+value.bookUpdate!!.name),word("统计币种","基準通貨") to (value.snapshot.book.currency+" → "+value.bookUpdate!!.currency),word("预算月份","予算の月") to month),audit=true)
            BudgetChanges(value.before,value.after)
            YActionRow {
                YButton(word("确认保存账本与预算","帳簿と予算を保存"),{
                    if(saving)return@YButton
                    saving=true
                    var saved=false
                    vm.execute(onSuccess={if(saved){vm.haptic(Haptic.Done);onClose()}},onComplete={saving=false}) {
                        saved=vm.repository.commitBudget(value)
                        if(!saved){review=vm.repository.previewBookBudget(value.bookUpdate!!,month,value.setting.amountMinor?.let{Money(Currency.valueOf(value.bookUpdate!!.currency),it)});refreshed=true;vm.haptic(Haptic.Warning)}
                    }
                },primary=true,enabled=!saving)
                YLink(word("返回继续编辑","戻って編集"),{review=null})
            }
        }
        return
    }
    YSheet(if(original==null)word("创建独立账本","独立した帳簿を作成") else word("账本资料","帳簿情報"),onClose) {
        YField(word("账本名称","帳簿名"),name,{name=it})
        if(original==null||!hasRecords)YSelect(word("统计本位币","基準通貨"),currency,Currency.entries.map{it to it.name},{currency=it})
        else YText(word("本位币：","基準通貨：")+original.currency+word(" · 已有账务或预算资料，不可直接改写"," · 記録・予算情報があるため直接変更できません"))
        if(original?.initialized==true) {
            YText(month,11,number=true)
            YField(word("月预算 / 可稍后设置","月予算・後から設定可"),budget,{budget=it},numeric=true)
        }
        YText(word("账户、分类、余额和记录全都独立。","口座、カテゴリ、残高、記録はすべて独立です。"),12)
        YButton(word("保存账本","帳簿を保存"),{
            if(saving)return@YButton
            saving=true
            val submittedName=name;val submittedCurrency=currency;val submittedBudget=budget
            var saved=false
            vm.execute(onSuccess={if(saved){vm.haptic(Haptic.Done);onClose()}},onComplete={saving=false}) {
                if(original==null){vm.preferences.select(vm.repository.createBook(submittedName,submittedCurrency,current.theme,current.language));saved=true}
                else {
                    val updated=original.copy(name=submittedName,currency=submittedCurrency.name)
                    val amount=submittedBudget.takeIf{it.isNotBlank()}?.let{Money.parse(it,submittedCurrency)}
                    if(original.initialized&&amount?.minor!=monthlyBudgetMinor){review=vm.repository.previewBookBudget(updated,month,amount);refreshed=false}
                    else {vm.repository.updateBook(updated);saved=true}
                }
            }
        },primary=true,enabled=!saving)
    }
}

@Composable internal fun accountTypeName(type:AccountType)=when(type){AccountType.CASH->word("现金","現金");AccountType.BANK->word("银行账户 / 储蓄卡","銀行口座");AccountType.CREDIT->word("信用卡","クレジットカード");AccountType.LOAN->word("网贷","借入");AccountType.IC->word("交通 IC 卡","交通系IC")}


@Composable private fun Setup(vm:AppViewModel,s:BookSnapshot?,first:SetupDraft) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current
    val language=LocalLanguage.current
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val step=s?.book?.setupStep ?: first.step
    val setupKey=s?.book?.id ?: "first"
    var name by rememberSaveable(setupKey){mutableStateOf(s?.book?.name ?: first.name.ifBlank{if(first.language=="ja")"日々の暮らし" else "日常生活"})}
    var currency by rememberSaveable(setupKey){mutableStateOf(Currency.valueOf(s?.book?.currency ?: first.currency))}
    var date by rememberSaveable(setupKey){mutableStateOf(s?.book?.startDate ?: first.date)}
    var budget by rememberSaveable(setupKey){mutableStateOf(s?.book?.budgetMinor?.let{Money(Currency.valueOf(s.book.currency),it).decimal.toPlainString()} ?: first.budget)}
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    var accountSheet by rememberSaveable{mutableStateOf(false)}
    var originalAccountId by rememberSaveable{mutableStateOf<String?>(null)}
    var settingsSheet by rememberSaveable{mutableStateOf(false)}
    var creating by remember(setupKey){mutableStateOf(false)}
    val setupScroll=rememberScrollState()
    LaunchedEffect(step,setupKey){setupScroll.scrollTo(0)}
    fun persistFirst(theme:String=first.theme,language:String=first.language,stage:Int=step) {
        if(creating)return
        if(s==null)vm.saveSetup(SetupDraft(stage,name,currency.name,date,budget,theme,language))
        else vm.appearance(s.book.id,theme,language)
    }
    fun move(next:Int) { if(s==null)persistFirst(stage=next) else vm.setupStep(s.book.id,next) }
    BackHandler(enabled=step>0||accountSheet){if(accountSheet)accountSheet=false else move(step-1)}
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Column(Modifier.weight(1f).testTag("setup-viewport").verticalScroll(setupScroll).testTag("setup-scroll")) {
        YAppHeader(null,{},{focus.clearFocus();keyboard?.hide();settingsSheet=true})
        Column(Modifier.padding(pageContentPadding()).padding(bottom=28.dp).testTag("setup-page"),verticalArrangement=Arrangement.spacedBy(15.dp)) {
        PageEdition("onboarding")
        if(step==0) {
            YLead(word("从今天开始，留一点余量。","今日から、少し余白を。"),word("不用补齐所有过去。从现有余额和欠款开始，慢慢记下日常。","過去の全記録は不要。今の残高と借入から、日々を少しずつ。"),"YOUR FIRST PAGE",word("你好，余量。","こんにちは、ヨハク。"),word("分类从空白开始","カテゴリは空白から"),amountIsText=true,pageFlow=true)
            SetupIntro(listOf(word("一本独立的账本","独立した帳簿") to word("账户、预算、活动和资料各自独立。","口座・予算・シーン・資料を独立管理。"),word("期初不是新的消费","期首残高は新しい支出ではない") to word("现有余额、欠款和已确认账单分别填写。","今の残高・借入・確定明細を分けて入力。"),word("复杂规则可以稍后补齐","計算条件は後からでも") to word("没有规则时，只展示已知安排，不假装能准确预测。","条件未設定なら既知の予定のみ。正確な予測を装いません。")))
            YButton(word("从备份恢复","バックアップから復元"),{vm.navigate("backup")},Modifier.testTag("setup-restore"))
            YButton(word("开始设置我的账本","マイ帳簿を設定"),{move(1)},Modifier.padding(top=if(t.id=="journal")23.dp else if(t.id=="objects")24.dp else 0.dp).testTag("setup-start-button"),primary=true)
        } else {
            SetupProgress(step,pageFlow=true)
            when(step) {
                1->{
                    YLead(word("先给日常，一个名字。","日々に、名前を。"),word("本位币用于预算和分析；账户仍可持有不同币种。","基準通貨は予算・分析用。口座は別の通貨も持てます。"),"FIRST STEPS / 01",pageFlow=true,afterSetupProgress=true)
                    Column(Modifier.fillMaxWidth().testTag("setup-book-form")){
                    YField(word("账本名称","帳簿名"),name,{name=it;if(s==null)persistFirst()},Modifier.padding(bottom=16.dp))
                    YSelect(word("统计本位币","基準通貨"),currency,Currency.entries.map{it to (it.name+" · "+when(it){Currency.JPY->word("日元","日本円");Currency.CNY->word("人民币","人民元");Currency.USD->word("美元","米ドル")})},{currency=it;if(s==null)persistFirst()},Modifier.padding(bottom=16.dp),displayLabel=word("统计本位币","集計の基準通貨"))
                    YField(word("月预算 / 可稍后设置","月予算・後から設定可"),budget,{budget=it;if(s==null)persistFirst()},modifier=Modifier.padding(bottom=16.dp),numeric=true,displayLabel=word("月预算 / 可稍后设置","月予算・後から設定可")+" · "+currency.name)
                    YDateFields(listOf(YDateField("date",word("开始记账日期","記録の開始日"),date)),dateOwner,{dateOwner=it},{_,v->date=v;if(s==null)persistFirst()})
                    Box(Modifier.padding(vertical=15.dp)){SetupNote(word("新账本没有预建分类，也不复制其他账本的账户和记录。","新しい帳簿はカテゴリ未作成。他の口座・記録はコピーしません。"))}
                    YButton(word("下一步：资金账户","次へ：資金口座"),{
                        if(creating)return@YButton
                        creating=true
                        val submittedName=name;val submittedCurrency=currency;val submittedDate=date;val submittedBudget=budget;val submittedTheme=t.id;val submittedLanguage=language
                        vm.execute(onSuccess={vm.haptic(Haptic.Done)},onComplete={creating=false}) {
                        LocalDate.parse(submittedDate)
                        val budgetMinor=submittedBudget.takeIf{it.isNotBlank()}?.let{Money.parse(it,submittedCurrency).minor}
                        if(s==null){
                            val id=vm.repository.createBook(submittedName,submittedCurrency,submittedTheme,submittedLanguage,submittedDate,budgetMinor)
                            vm.preferences.select(id);vm.preferences.clearSetup()
                        }else vm.repository.updateBook(s.book.copy(name=submittedName,currency=submittedCurrency.name,startDate=submittedDate,budgetMinor=budgetMinor,setupStep=2))
                    }},Modifier.padding(top=15.dp).testTag("setup-next-button"),primary=true,enabled=!creating)
                    }
                }
                2,3->{
                    val debt=step==3
                    YLead(if(debt)word("已有的欠款，接着记。","今ある借入も、ここから。") else word("现在的钱，放在哪里？","今のお金は、どこに？"),if(debt)word("本金、已确认账单和未来计划分开，不重复计债务。","元金・確定明細・将来計画を区別。借入を重複計上しません。") else word("填入开始日期的实际余额，不当作收入。","開始日の実残高を入力。収入として計上しません。"),"FIRST STEPS / 0$step",pageFlow=true,afterSetupProgress=true)
                    val accounts=s?.accounts?.filter{AccountType.valueOf(it.type).debt==debt}.orEmpty()
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Column(Modifier.fillMaxWidth().testTag("setup-account-list"),verticalArrangement=Arrangement.spacedBy(14.dp)){
                        if(accounts.isEmpty())YEmpty(if(debt)word("可以稍后补齐本金和还款安排。","元金と返済予定は後で補足できます。") else word("从现金或常用银行账户开始。外币账户也可以加入。","現金やよく使う銀行から。外貨口座も追加できます。"))
                        accounts.forEach{a->SetupAccountCard(a){originalAccountId=a.id;accountSheet=true}}
                    }
                    if(s!=null)YButton(if(debt)word("＋ 添加已有信用卡 / 借款","＋ カード・借入を追加") else word("＋ 添加资金账户","＋ 資金口座を追加"),{originalAccountId=null;accountSheet=true},Modifier.fillMaxWidth().testTag("setup-add-account"))
                    }
                    SetupNote(if(debt)word("已确认账单是期初债务的还款安排，不会再叠加一份欠款。","確定明細は期首借入の返済予定。借入額に重ねません。") else word("每个账户保留原币余额。只有汇总展示才做参考换算。","口座残高は元通貨を保持。集計表示だけ参考換算。"))
                    YButton(if(accounts.isEmpty())word("先跳过，稍后添加","後で追加して次へ") else word("保存这一页，继续","このページを保存して次へ"),{move(step+1)},Modifier.padding(top=15.dp).testTag("setup-next-button"),primary=true)
                }
                4->{
                    YLead(word("检查一下，就可以开始。","確認して、はじめよう。"),word("分类由你自己创建，分析重点也由你选择。","カテゴリも、分析の視点も、自分で選択。"),"FIRST STEPS / 04",pageFlow=true,afterSetupProgress=true)
                    s?.let{
                        SetupReview(it){a->originalAccountId=a.id;accountSheet=true}
                        YButton(word("完成，进入我的空白账本","完了・空白のマイ帳簿へ"),{vm.updateBook(it.book.copy(initialized=true))},Modifier.padding(top=20.dp).testTag("setup-finish-button"),primary=true)
                    }
                }
            }
            SetupBackLink{move(step-1)}
        }
        PageFootnote("onboarding")
        }
        }
    }
    if(settingsSheet)YSheet(word("设置","設定"),{settingsSheet=false}){
        Column(Modifier.fillMaxWidth()){themeChoices().forEach{(id,label)->SetupSettingOption(label+(if(id==t.id)" ✓" else ""),{haptics.perform(Haptic.Select,theme=id);persistFirst(id,language);settingsSheet=false})}}
        SetupSettingOption(word("备份与恢复","バックアップと復元"),{settingsSheet=false;vm.navigate("backup")})
        SetupSettingOption(word("切换为日语","中国語へ切替"),{haptics.perform(Haptic.Select);persistFirst(t.id,if(language=="zh")"ja" else "zh")},Modifier.testTag("settings-language"))
    }
    if(accountSheet&&s!=null)AccountEditor(s,vm,{accountSheet=false},originalAccountId,debtOnly=if(step==4)null else step==3)
}

@Composable internal fun AccountDetail(s:BookSnapshot,a:AccountEntity,onEdit:()->Unit,onEvent:(EventEntity)->Unit,onTransfer:()->Unit={},today:LocalDate=LocalDate.now(),onRisk:(()->Unit)?=null,onManage:(()->Unit)?=null,modifier:Modifier=Modifier,chrome:PageChrome=PageChrome(),onEvidence:((StatementImportSeed)->Unit)?=null,balanceContent:@Composable (@Composable ()->Unit)->Unit={actions->actions()}) {
    val entries=remember(s,a.id){s.visibleEvents.filter{e->e.accountId==a.id||s.storedPostingsByEvent[e.id].orEmpty().any{it.accountId==a.id}}}
    val rows=rememberTransactionRows(s,entries,a.id,byDay=false)
    LazyPage(chrome,s.book.id to a.id,modifier,top={
        val debt=AccountType.valueOf(a.type).debt
        val amount=Money(Currency.valueOf(a.currency),s.cashBalanceAt(a,today.toString())).display()
        YLead(a.name,a.currency+" · "+if(AccountType.valueOf(a.type).debt)word("账户原币欠款","口座の元通貨借入残高") else word("账户原币余额","口座の元通貨残高"),"AVAILABLE BALANCE",amount,word("本位币参考","基準通貨参考")+" "+if(a.currency==s.book.currency)amount else "—",pageFlow=true,supportingText=if(debt)pendingRepaymentLabel(s,a.id,today.toString()).orEmpty()else "")
        balanceContent {
            if(onEvidence!=null && a.id !in balanceGapAccounts() && a.type in listOf("BANK","CREDIT","LOAN")) {
                YLink(statementUploadLabel(a.type),{onEvidence(StatementImportSeed(s.book.id,a.id,"",month=today.toString().take(7)))},Modifier.testTag("account-evidence"))
            }
        }
        if(a.type!=AccountType.LOAN.name&&a.active)AccountTransferShortcut(onTransfer)
        if(!debt&&onRisk!=null)YButton(word("核对未来资金安排","将来の資金予定を確認"),onRisk,Modifier.testTag("account-cash-risk"))
        if(!debt)YText(today.toString()+" · "+word("仅含截至今日已确认流水。未来已记流水在时间线中另列。","本日までの確定記録のみ。将来日付の記録は予定に別掲。"),11)
        Box(Modifier.padding(top=12.dp)){YButton(word("编辑账户","口座を編集"),onEdit,Modifier.fillMaxWidth().testTag("account-detail-edit"))}
        AccountTransitPanel(s,a)
        ThemeSection(word("账户流水","口座の記録"),"RECENT")
    }){
        transactionItems(s,rows,onEvent,{YEmpty(word("还没有流水，余额来自期初状态。","記録はまだありません。残高は期首情報から。"))},accountId=a.id,startGap=15.dp)
        onManage?.let{manage->item("account-manage"){Box(Modifier.padding(pageContentPadding()).padding(top=15.dp)){YButton(word("账户状态与停用","口座の状態・停止"),manage,Modifier.testTag("account-manage"))}}}
    }
}

@Composable internal fun entryKindName(kind:EntryKind)=when(kind){
    EntryKind.EXPENSE->word("支出","支出")
    EntryKind.INCOME->word("收入","収入")
    EntryKind.TRANSFER->word("转账","振替")
    EntryKind.REPAYMENT->word("还款","返済")
    EntryKind.BORROWING->word("借入","借入")
    EntryKind.REFUND->word("退款","返金")
}

@Composable internal fun pageName(route:String,accountName:String?=null)=when(route){
    "csv-import"->word("从 CSV 导入","CSV から移行")
    "backup"->word("备份与恢复","バックアップと復元")
    "appearance"->word("外观主题","テーマ")
    "books"->word("切换账本","帳簿を切替");"book-management"->word("账本管理","帳簿の管理")
    "account-records"->word("账户流水","口座の記録");"account-detail","rules"->accountName?:word("账户","口座");"calendar"->word("付款日历","支払カレンダー")
    "notification-settings"->word("重要提醒设置","大事な通知の設定");"reminders"->word("重要事项","大事なこと")
    "forecast"->word("未来资金与预算风险","今後の資金と予算リスク");"ledger"->word("全部流水","すべての記録")
    "categories"->word("分类管理","カテゴリ管理");"settings"->word("设置","設定")
    "statements"->word("流水核对","明細の照合")
    "cloud"->word("云端分析","クラウド分析")
    "monthly-plan"->word("月度计划","月の計画");"monthly-submit"->word("提交月度评语","振り返りを送信");"monthly-history"->word("月度评语历史","月の振り返り履歴")
    "command-submit"->word("云端办理","クラウド手続き");"command-history"->word("方案历史","プラン履歴");"command-preview"->word("方案预览","プランの確認")
    "reference-rates"->word("参考汇率","参考レート");"trash"->word("回收站","ごみ箱")
    "budget"->word("预算","予算");"recurring"->word("周期账单","定期支払")
    "templates"->word("记账模板","記録テンプレート")
    "receipts"->word("小票图片","レシート画像");"merchants"->word("商户与地点","お店と場所")
    "friends"->word("朋友名册","友人リスト");else->""
}

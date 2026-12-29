package com.yohaku.expensetracker.ui.features

import androidx.activity.compose.BackHandler
import com.yohaku.expensetracker.ui.features.travel.*
import androidx.compose.foundation.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.cloud.HTTP_DETAIL
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.merchant.MerchantObjectType
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.command.*
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString

internal val LocalResultHaptic=staticCompositionLocalOf<(Haptic)->Unit>{{}}
/** Shows a short success toast (Chinese, Japanese) for screens that do not own the view model. */
internal val LocalResultNotice=staticCompositionLocalOf<(String,String)->Unit>{{_,_->}}

@Composable fun NativeApp(vm:AppViewModel,backupResult:String?=null,onDismissBackupResult:()->Unit={},haptics:HapticOutput=rememberSystemHapticOutput()) {
    val hapticsEnabled by vm.hapticsEnabled.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val reminderBook by vm.reminderBook.collectAsStateWithLifecycle()
    val route by vm.route.collectAsStateWithLifecycle()
    val entryReturnRoute by vm.entryReturnRoute.collectAsStateWithLifecycle()
    val draft by vm.entry.collectAsStateWithLifecycle()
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
    var requestedPayment by rememberSaveable{mutableStateOf<String?>(null)}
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
    var riskThrough by rememberSaveable{mutableStateOf<String?>(null)}
    var earlyAccountId by rememberSaveable{mutableStateOf<String?>(null)}
    var incomeTarget by rememberSaveable{mutableStateOf<String?>(null)}
    var incomeAccount by rememberSaveable{mutableStateOf<String?>(null)}
    var incomeArriving by rememberSaveable{mutableStateOf(false)}
    val financialPages=rememberSaveableStateHolder()
    val pendingEdits=remember{PendingEdits()}
    var journeyPage by rememberSaveable{mutableIntStateOf(0)}
    val activityPages=key(journeyPage){rememberSaveableStateHolder()}
    val activityReviews=remember(vm){mutableMapOf<String,FormReview>()}
    val savedStatementVisits=remember(vm){mutableSetOf<Pair<String,Long>>()}
    var editAccountId by rememberSaveable{mutableStateOf<String?>(null)}
    var editBookId by rememberSaveable{mutableStateOf<String?>(null)}
    var leaveTarget by rememberSaveable{mutableStateOf("home")}
    var switchBookId by rememberSaveable{mutableStateOf<String?>(null)}
    var categoryParent by remember{mutableStateOf<String?>(null)}
    var categoryKind by remember{mutableStateOf(EntryKind.EXPENSE)}
    var categoryName by remember{mutableStateOf("")}
    var editCategory by remember{mutableStateOf<CategoryEntity?>(null)}
    val libraryAppearance=ready?.books?.firstOrNull{it.deletedAt==null}?:ready?.books?.firstOrNull()
    val book=snapshot?.book
    var incomingBackup by rememberSaveable{mutableStateOf<android.net.Uri?>(null)}
    YohakuTheme(book?.theme?:openingBook?.theme?:libraryAppearance?.theme?:firstSetup?.theme?:"magazine",book?.language?:openingBook?.language?:libraryAppearance?.language?:firstSetup?.language?:"zh") {
        val t=LocalYohaku.current
        val slots=if(book==null)emptyMap()else key(book.id){
            val rows by remember(book.id){vm.travel.dao.guestSlots(book.id)}.collectAsStateWithLifecycle(emptyList())
            remember(rows){rows.associateBy{"guest:"+it.id}}
        }
        CompositionLocalProvider(LocalPendingEdits provides pendingEdits,LocalGuestSlots provides slots,LocalHaptics provides remember(haptics,t.id,hapticsEnabled){Haptics(haptics,t.id,hapticsEnabled==true)},LocalResultHaptic provides vm::haptic,LocalResultNotice provides {zh,ja->book?.let{vm.desktopNotice(it.id,zh,ja,NoticeTone.SUCCESS)}}) {
        val currentHaptics by rememberUpdatedState(LocalHaptics.current)
        LaunchedEffect(vm){vm.haptics.collect{currentHaptics.perform(it)}}
        val restored=backupResult?.startsWith("恢复完成，")==true
        var backupAnnounced by rememberSaveable(backupResult){mutableStateOf(false)}
        LaunchedEffect(backupResult,hapticsEnabled,state!=AppState.Loading){
            if(backupResult!=null&&!backupAnnounced&&hapticsEnabled!=null&&state!=AppState.Loading){backupAnnounced=true;vm.haptic(if(restored)Haptic.Done else Haptic.Error)}
        }
        // A finished restore needs no answer; only a failure stops the user.
        LaunchedEffect(restored,book?.id){if(restored&&book!=null){vm.desktopNotice(book.id,"已恢复","復元しました",NoticeTone.SUCCESS);onDismissBackupResult()}}
        val accessibility=LocalAccessibilityManager.current
        LaunchedEffect(notice?.id){notice?.let{
            // An undo has to be read and reached, not only read.
            val time=if(it.undo==null)3000L else 6000L
            delay(accessibility?.calculateRecommendedTimeoutMillis(time,containsIcons=true,containsText=true,containsControls=it.undo!=null) ?: time)
            vm.dismissNotice(it.id)
        }}
        Box(Modifier.fillMaxSize()){
        if(state is AppState.Failure) ReadFailureScreen((state as AppState.Failure).message,vm::retryRead)
        else if(state==AppState.Loading || book==null&&firstSetup==null) YStartup()
        else if(route=="backup"&&book?.initialized!=true) {
            BackHandler {vm.back()}
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(pageContentPadding()),verticalArrangement=Arrangement.spacedBy(15.dp)) {
                CompositionLocalProvider(LocalPageBack provides {vm.back()}){BackupScreen(incomingBackup){incomingBackup=null}}
            }
        }
        else if(book==null&&ready!=null&&ready.books.isNotEmpty())BookLibrary(ready,vm)
        else if(book?.initialized!=true) Setup(vm,snapshot,firstSetup ?: SetupDraft())
        else {
            val openEntry=draft!=null && route in listOf("entry","category-picker")
            // A picker can temporarily replace the entry sheet. Keep unsynced allocation
            // input protected until its editor returns or the entry session ends.
            var pendingAllocation by rememberSaveable(draft?.mediaSession,draft?.travelPayment?.trip){mutableStateOf(false)}
            GuardUnsavedChanges(openEntry && pendingAllocation)
            val returnPage=if(openEntry)entryReturnRoute else route
            val baseRoute=if(returnPage=="detail")detailReturnRoute else returnPage
            var managedAccountId by rememberSaveable(book.id){mutableStateOf<String?>(null)}
            var recurringRuleReview by remember(book.id){mutableStateOf<Pair<String,FinancialRuleStartReview>?>(null)}
            fun openRecord(event:EventEntity){selectedEventId=event.id;detailReturnRoute=baseRoute;vm.navigate("detail")}
            fun editRecord(event:EventEntity) {
                selectedEventId=event.id
                if(event.kind in listOf(EntryKind.BORROWING.name,EntryKind.REPAYMENT.name))sheet="finance-edit"
                else if(snapshot.draft!=null){pendingRecordAction="edit";sheet="record-existing-draft"}
                else vm.editEntry(snapshot,event)
            }
            fun startRequestedEntry(current:BookSnapshot) {
                requestedPayment?.let{raw->
                    requestedPayment=null
                    vm.startPlannedEntry(current,vm.repository.json.decodeFromString<EntryDraft>(raw))
                    return
                }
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
                requestedPayment=null;requestedTemplate=null;requestedDate=date;requestedMerchant=merchantId;requestedTreatFriend=treatFriendId;requestedActivity=activityId;requestedEntryKind=kind.name;requestedEntryAccount=accountId;requestedDestination=toAccountId;requestedOccurrence=null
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
                vm.openAccountPage(id,"rules",if(target.startsWith("attention/")||target.startsWith("recalculate/"))target else FinancialDestination.from(target).path,month)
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
            /** A cost still to come lacks its amount in the rule itself; one whose day has come is confirmed with the amount paid. */
            fun openRecurring(item:CashTimelineItem) {
                if(item.issue=="UNKNOWN_AMOUNT"&&item.scheduledDate>today.toString())vm.openRecurrence.value=item.recurrenceId
                recurringInitialMonth=item.scheduledDate.take(7);vm.navigate("recurring")
            }
            fun openTimelineItem(item:CashTimelineItem) {
                // A forecast whose evidence changed needs recalculating; recording a payment here would invent one.
                if(item.issue=="STALE_PLAN") {
                    openFinancial(item.sourceId,target="recalculate/"+item.stalePlanIds.first())
                    return
                }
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
                        "REVOLVING_OCCURRENCE_UNCOVERED","CARD_PAYMENT_CHOICE_REQUIRED","CARD_INSTALLMENT_PERIODS_UNSUPPORTED","UNKNOWN_AMOUNT"->openRecurring(item)
                        "CARD_RULE_STARTS_LATER"->vm.execute {
                            val mode=com.yohaku.expensetracker.domain.finance.FinanceMode.valueOf(requireNotNull(item.ruleStartMode))
                            recurringRuleReview=item.name to vm.repository.previewRuleStart(book.id,item.sourceId,mode,item.scheduledDate)
                        }
                        "CARD_AUTOMATIC_RULE_INCOMPLETE","CARD_SINGLE_RULE_INCOMPLETE","CARD_BONUS_RULE_INCOMPLETE","CARD_INSTALLMENT_RULE_INCOMPLETE","CARD_PAYMENT_ACCOUNT_REQUIRED","CARD_PAYMENT_ACCOUNT_INACTIVE"->{openFinancial(item.sourceId,target="rules")}
                        else->openFinancial(item.sourceId)
                    }
                    "RECURRENCE"->openRecurring(item)
                    "RESERVE"->vm.navigate("life/"+item.sourceId)
                    "ACTUAL","TRANSFER","RECORD"->snapshot.visibleEvents.firstOrNull{it.id==item.sourceId}?.let{openRecord(it)}
                    "OPENING"->{vm.openAccountPage(item.sourceId,"account-detail")}
                    "EXPECTED_INCOME"->{incomeTarget=item.sourceId;sheet="income-actions"}
                }
            }
            fun openAttention(item:com.yohaku.expensetracker.data.repository.FinancialAttention) {
                if(item.kind=="DEBT_ATTENTION")openFinancial(item.sourceId,target="attention/"+item.reason)
                else if(item.kind=="STALE_PLAN")openFinancial(requireNotNull(item.accountId),target="recalculate/"+item.sourceId)
                else if(item.kind=="RECORD_BEFORE_OPENING"){earlyAccountId=item.sourceId;sheet="records-before-opening"}
                else openTimelineItem(CashTimelineItem(item.id,item.kind,item.sourceId,item.scheduledDate?:today.toString(),item.name.orEmpty(),item.accountId,book.currency,null,false,null,issue=item.reason,recurrenceId=item.recurrenceId.takeIf{item.count==1},ruleStartMode=item.ruleStartMode))
            }
            fun openCalendar(){financialPages.removeState("calendar/"+book.id);vm.navigate("calendar")}
            fun openRisk(id:String,through:String=today.plusDays(90).toString()){riskAccountId=id;riskThrough=through;sheet="cash-risk"}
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
                    "BUDGET"->{sheet=null;vm.navigate("forecast/budget")}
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
            val entryBooks=if(openEntry)ready.overviews.filter{it.book.deletedAt==null&&(!it.book.archived||it.book.id==book.id)}else emptyList()
            fun leave(keep:Boolean,target:String,nextBook:String?) {
                vm.leaveEntry(book.id,keep,target){
                    if(!keep&&sheet=="leave-entry")vm.haptic(Haptic.Removed)
                    sheet=null
                    nextBook?.let(vm::selectBook)
                }
            }
            fun requestLeave(target:String=entryReturnRoute,nextBook:String?=null) {
                if(vm.entryHasManualInput()){leaveTarget=target;switchBookId=nextBook;sheet="leave-entry"}
                else leave(false,target,nextBook)
            }
            fun resumeDraft(){requestedStatement=null;requestedStatementActual=null;vm.resumeEntry(snapshot);sheet=null}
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
            // A detail is its own page ("merchants/id"): it opens at the top, and the list behind it keeps its place.
            val pageGroup=baseRoute.substringBefore('/')
            val pageItem=baseRoute.substringAfter('/',"").ifEmpty{null}
            val trips by key(book.id){remember(book.id){vm.travel.dao.observeTrips(book.id)}.collectAsStateWithLifecycle(emptyList())}
            val placesPage=pageGroup=="places"
            val tripId=when {
                placesPage->pageItem?.substringAfter('/',"")?.ifBlank{null}
                pageGroup=="life"->pageItem
                else->null
            }
            val trip=trips.find{it.enabled && it.activityId==tripId &&
                snapshot.features?.activityMode==true && snapshot.availableActivities.any{a->a.id==tripId}}
            // Room emits the trip after the first restored composition. Do not consume
            // the saved trip state under the temporary null identity.
            var selectedTravelDay by key(book.id,tripId,trip?.tripUuid){rememberSaveable{mutableStateOf<String?>(null)}}
            val travelDay=selectedTravelDay?.takeIf{trip!=null && it in trip.reviewedStart..trip.reviewedEnd}
            var tripTab by key(book.id,tripId,trip?.tripUuid){rememberSaveable{mutableStateOf("overview")}}
            var adding by key(book.id,tripId,trip?.tripUuid){rememberSaveable{mutableStateOf(false)}}
            val tripPages=key(book.id,trip?.tripUuid){rememberSaveableStateHolder()}
            val groupScroll=rememberSaveable(if(placesPage)"life" else pageGroup,book.id,saver=ScrollState.Saver){ScrollState(0)}
            val scrollRoute=if(placesPage && tripId!=null)"life/$tripId" else baseRoute
            val itemScroll=rememberSaveable(scrollRoute,book.id,saver=ScrollState.Saver){ScrollState(0)}
            val feeScroll=rememberSaveable(scrollRoute,book.id,saver=ScrollState.Saver){ScrollState(0)}
            val contentScroll=when{pageItem==null->groupScroll;trip!=null&&tripTab=="fees"->feeScroll;else->itemScroll}
            LaunchedEffect(trip?.tripUuid){if(trip!=null && vm.openActivityFriend.value?.first==pageItem)tripTab="fees"}
            // The entry sheet leaves composition while a sub-sheet covers it or its draft waits on another page,
            // so its place is kept per draft here: only a different draft, or the same one becoming a transfer, starts from the top.
            val entryScroll=rememberSaveable(saver=ScrollState.Saver){ScrollState(0)}
            var entryScrollDraft by rememberSaveable{mutableStateOf<String?>(null)}
            SideEffect{draft?.let{it.mediaSession+if(it.kind==EntryKind.TRANSFER)"/transfer" else ""}?.takeIf{it!=entryScrollDraft}?.let{entryScrollDraft=it;entryScroll.dispatchRawDelta(-entryScroll.value.toFloat())}}
            val statementBatch by vm.selectedStatementBatch.collectAsStateWithLifecycle()
            val statementPeriod by vm.statementPeriod.collectAsStateWithLifecycle()
            var submittedStatement by rememberSaveable(book.id,route,accountPage,statementPeriod,statementBatch){mutableStateOf<String?>(null)}
            vm.cloud?.let{RefreshCloudTasks(it,book.id,everything=baseRoute in setOf("statements","cloud"))}
            BalanceEvidenceHost(snapshot,vm,enabled=baseRoute in setOf("home","accounts","account-detail","account-records","forecast","forecast/budget","rules","reminders","statements","cloud") || sheet=="cash-risk",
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
                // The import wizard has its own step buttons at the bottom.
                var csvWizard by remember{mutableStateOf(false)}
                val mainPage=baseRoute in listOf("home","analysis","life","accounts")
                val pageDock=remember{SheetFooter()}
                val head:@Composable ()->Unit={if(mainPage)YAppHeader(book.name,{if(openEntry)sheet="entry-books" else vm.navigate("books")},{if(openEntry){requestLeave("settings")}else vm.navigate("settings")})}
                val pageBack:(()->Unit)?=if(mainPage)null else {{if(openEntry){requestLeave("home")}else vm.back()}}
                // Pages own their headers; the way back is the same for all of them.
                val plan=key(trip?.tripUuid){rememberPlan(vm,snapshot,trip,travelDay,{selectedTravelDay=it},{tripTab=it}){
                    if(trip!=null)requestEntry(activityId=trip.activityId,date=it)
                }}
                JourneyNavigation(vm,snapshot,plan,openEntry,{
                    sheet=null;adding=false;journeyPage++;activityReviews.clear()
                    managedAccountId=null;recurringRuleReview=null
                    vm.dismissOccurrenceConfirmation()
                    vm.occurrenceLinkReview.value=null
                    vm.statementUpload.value=null
                }){id,d->requestEntry(activityId=id,date=d)}
                if(plan!=null){
                    plan.record={openRecord(it)}
                    plan.begin={draft->
                        requestedOccurrence=null;requestedTemplate=null
                        requestedPayment=vm.repository.json.encodeToString(draft)
                        if(snapshot.draft!=null)sheet="existing-draft"else startRequestedEntry(snapshot)
                    }
                }
                CompositionLocalProvider(LocalPlan provides plan,LocalPlaceRecord provides ::openRecord,LocalPageBack provides pageBack,LocalPageDock provides pageDock,
                    LocalTravelDay provides travelDay, LocalSelectTravelDay provides {selectedTravelDay=it}) {
                val detailAccount=snapshot.accounts.find{it.id==selectedAccountId}
                // Pages listing every record own a lazy list instead of the shared scrolling column.
                if(!placesPage && trip!=null && tripTab in listOf("plan","map")) {
                    tripPages.SaveableStateProvider(tripTab){if(tripTab=="map")plan?.MapBoard(Modifier.weight(1f)) else plan?.Board(Modifier.weight(1f))}
                    if(adding && plan!=null)YSheet(word("添加","追加"),{adding=false}) {
                        TravelDaySelector(snapshot.activities.single{it.id==trip.activityId})
                        plan.AddRows{adding=false}
                        if(plan.available.size>1)YListRow(word("朋友付的","友達が支払い"),onClick={adding=false;plan.show("share")})
                        YListRow(word("记一笔","記録"),onClick={adding=false;plan.entry()})
                        YListRow(travelText(com.yohaku.expensetracker.R.string.travel_import),onClick={adding=false;plan.show("files")})
                    }
                } else if(placesPage) {
                    if(pageItem?.substringBefore('/')!=book.id || tripId!=null && trip==null) {
                        LaunchedEffect(book.id,tripId){
                            if(pageItem?.substringBefore('/')!=book.id || snapshot.features?.activityMode!=true ||
                                tripId!=null && (vm.travel.dao.trip(book.id,tripId)?.enabled!=true || snapshot.availableActivities.none{it.id==tripId}))
                                vm.returnToRoute("life")
                        }
                    } else key(book.id,trip?.tripUuid){PlaceLibrary(snapshot,vm,trip){vm.back()}}
                } else if(baseRoute=="ledger"){
                    val receiptItems by remember(snapshot.book.id){vm.repository.db.fileWorkflowDao().items(snapshot.book.id)}.collectAsStateWithLifecycle(emptyList())
                    LedgerScreen(snapshot,{openRecord(it)},{requestEntry()},{requestEntry(date=it)},today,Modifier.weight(1f),head,receiptItems)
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
                    financialPages.SaveableStateProvider("statement/${book.id}/$visit"){StatementsScreen(snapshot,vm,{openRecord(it)},{requestStatement(it)},{event,account,row,date,posting,batch->requestStatementActual(event,account,row,date,posting,batch)},{openFinancial(it)},{editRecord(it)},
                        {kind,id,date->requestEntry(kind,id,date=date)},Modifier.weight(1f),head)}}

                else if(baseRoute=="account-detail"&&detailAccount?.type=="BANK") financialPages.SaveableStateProvider("bank/"+detailAccount.id){BankAccountHome(snapshot,detailAccount,vm,today,{openRecord(it)},{vm.navigate("account-records")},{requestEntry(accountId=detailAccount.id)},{openRisk(detailAccount.id)},{editAccountId=detailAccount.id;sheet="account"},{managedAccountId=detailAccount.id},{requestEntry(EntryKind.TRANSFER,detailAccount.id)},{openGroup(it)},Modifier.weight(1f),head)}
                else if(baseRoute in setOf("account-detail","account-records")&&detailAccount!=null)detailAccount.let{a->AccountDetail(snapshot,a,{openRecord(it)},{requestEntry(EntryKind.TRANSFER,a.id)},today,{openRisk(a.id)},Modifier.weight(1f),head,onEvidence={seed->vm.openStatementConversion(seed)},menu={AccountMenu(a,vm,{editAccountId=a.id;sheet="account"},{managedAccountId=a.id})})}
                else if(baseRoute=="rules"&&detailAccount!=null) financialPages.SaveableStateProvider(book.id+"/"+detailAccount.id) {
                    FinancialAccountScreen(snapshot,detailAccount,vm,requireNotNull(accountPage).tab,{openRecord(it)},accountPage?.month,
                        requestId=requireNotNull(accountPage).requestId,modifier=Modifier.weight(1f),onBack={vm.back()},head=head,onAll={vm.navigate("account-records")},onRisk={openRisk(it)},
                        onAccount={editAccountId=detailAccount.id;sheet="account"},
                        menu={AccountMenu(detailAccount,vm,{editAccountId=detailAccount.id;sheet="account"},{managedAccountId=detailAccount.id})})
                }
                else if(baseRoute=="csv-import")CsvImportScreen(snapshot,vm,Modifier.weight(1f)){csvWizard=it}
                else Column(Modifier.weight(1f).verticalScroll(contentScroll).testTag("page-scroll")) {
                head()
                Column(Modifier.padding(pageContentPadding()).padding(bottom=28.dp),verticalArrangement=Arrangement.spacedBy(15.dp)) {
                    when(pageGroup) {
                        "home"->{
                            var attempt by remember{mutableIntStateOf(0)}
                            val outlook by rememberFinancialOutlook(snapshot,vm,today.plusDays(90),attempt)
                            TripHomeCard(snapshot,vm,trips){id,d->requestEntry(activityId=id,date=d)}
                            HomeScreen(snapshot,{vm.navigate(it)},{requestEntry()},{openRecord(it)},today,onRecurring={recurringInitialMonth=null;vm.navigate("recurring")},
                                onFill={vm.openRecurrence.value=it.recurrenceId;recurringInitialMonth=it.scheduledDate.take(7);vm.navigate("recurring")},onConfirm={vm.previewOccurrence(snapshot,it)},
                                onTemplate={t->requestedTemplate=t.id;requestedOccurrence=null;if(snapshot.draft!=null)sheet="existing-draft"else vm.startTemplate(snapshot,t)},
                                todo={HomeTodo(snapshot,vm,today,outlook,{vm.resumeEntry(snapshot)},{openRisk(it)},{vm.navigate("forecast/budget")},{openAttention(it)},{account,month->openFinancial(account,month)},{vm.navigate("reminders")})},
                                payments={HomePayments(snapshot,outlook,today,{attempt++},{openCalendar()},{openTimelineItem(it)},{openGroup(it)})})
                        }
                        "books"->BooksScreen(ready.overviews.filter{!it.book.archived&&it.book.deletedAt==null},book.id,{vm.selectBook(it)},{sheet="new-book"},{editBookId=it;sheet="rename-book"},{vm.navigate("book-management")})
                        "book-management"->BookManagementScreen(ready.overviews,book.id,vm,{sheet="new-book"},{editBookId=it;sheet="rename-book"})
                        "accounts"->{
                            var attempt by remember{mutableIntStateOf(0)}
                            val outlook by rememberFinancialOutlook(snapshot,vm,today.plusDays(90),attempt,includeSavedDates=true)
                            AccountsScreen(snapshot,{editAccountId=null;sheet="account"},{if(AccountType.valueOf(it.type).debt)openFinancial(it.id)else{vm.openAccountPage(it.id,"account-detail")}},vm.referenceRates,financialContent={AccountsFinancialOutlook(snapshot,{openCalendar()},{vm.navigate("forecast")},{openRisk(it)},{openAttention(it)},{vm.navigate("reminders")},outlook,{attempt++})},today=today,timeline=(outlook as? FinancialOutlookRead.Ready)?.accountTimeline,attentionAccounts=(outlook as? FinancialOutlookRead.Ready)?.attention.orEmpty().mapNotNull{it.accountId}.toSet(),onTransfer={requestEntry(EntryKind.TRANSFER)})
                        }
                        "calendar"->financialPages.SaveableStateProvider("calendar/"+book.id){PaymentCalendarScreen(snapshot,vm,{openTimelineItem(it)},{openGroup(it)},{vm.navigate("forecast")})}
                        "notification-settings"->NotificationSettingsScreen(snapshot,vm)
                        "reminders"->ImportantItemsScreen(snapshot,vm,{openTimelineItem(it)},{members->openRepayment(members.first().sourceId,members.debitAnchor())},{account,month->openFinancial(account,month)},{openRisk(it)},{openAttention(it)},{vm.navigate("forecast")},{vm.navigate("forecast/budget")})
                        "forecast"->FinancialForecastScreen(snapshot,vm,{openRecord(it)},::openRisk,{openAttention(it)},{openTimelineItem(it)},showBudget=pageItem=="budget")
                        "categories"->CategoryManagement(snapshot,{parent,kind->categoryParent=parent;categoryKind=kind;categoryName="";editCategory=null;sheet="category"},{c->editCategory=c;categoryParent=c.parentId;categoryKind=EntryKind.valueOf(c.kind);sheet="category"},{c->vm.execute{vm.repository.toggleCategoryFavorite(book.id,c.id)}},
                            {vm.archiveCategory(it,false)})
                        "backup"->BackupScreen(incomingBackup){incomingBackup=null}
                        "appearance"->AppearanceScreen(snapshot,{vm.appearance(book.id,theme=it)})
                        "settings"->SettingsScreen(snapshot,{vm.navigate(it)},{vm.appearance(book.id,language=it)},{vm.openStatementPeriod()},vm)
                        "cloud"->financialPages.SaveableStateProvider("cloud/"+book.id){CloudScreen(snapshot,vm)}
                        "monthly-plan"->key(book.id){MonthlyPlanScreen(snapshot,vm)}
                        "monthly-submit"->key(book.id){MonthlySubmitScreen(snapshot,vm)}
                        "monthly-history"->key(book.id){MonthlyHistoryScreen(snapshot,vm)}
                        "command-submit"->key(book.id){CommandSubmitScreen(snapshot,vm)}
                        "command-history"->key(book.id){CommandHistoryScreen(snapshot,vm)}
                        "command-preview"->key(book.id){CommandPreviewScreen(snapshot,vm){openRecord(it)}}
                        "reference-rates"->ReferenceRatesScreen(vm)
                        "trash"->TrashScreen(snapshot,vm)
                        "budget"->BudgetScreen(snapshot,vm,{recurringInitialMonth=it;vm.navigate("recurring")},{vm.navigate("categories")})
                        "recurring"->RecurringScreen(snapshot,vm,{vm.previewOccurrence(snapshot,it)},{openRecord(it)},{vm.navigate("accounts")},{vm.navigate("categories")},recurringInitialMonth)
                        "analysis"->AnalysisScreen(snapshot,vm,{openRecord(it)},{vm.navigate("categories")},{recurringInitialMonth=it;vm.navigate("recurring")},::openRisk,onAttention={openAttention(it)},onTimelineItem={item->
                            val bill=vm.financialState.value?.bills?.firstOrNull{item.id=="bill:${it.id}"}
                            if(bill!=null&&item.issue!="STALE_PLAN")openFinancial(item.sourceId,target="plans/${bill.planId}/${bill.id}")else openTimelineItem(item)
                        })
                        "receipts"->ReceiptsScreen(snapshot,vm,{openRecord(it)},{requestEntry()})
                        "templates"->TemplatesScreen(snapshot,vm)
                        "merchants"->MerchantsScreen(snapshot,pageItem,vm,{openRecord(it)},{requestEntry(merchantId=it)})
                        "friends"->FriendsScreen(snapshot,pageItem,vm)
                        "life"->ActivityScreen(snapshot,pageItem,vm,activityPages,activityReviews,route==baseRoute&&sheet==null,trips,tripTab,{tripTab=it},adding,{adding=false},{id,friend->requestEntry(activityId=id,treatFriendId=friend)},{openRecord(it)})
                    }
                }
                }
                }
                if(baseRoute!="statements" || statementBatch!=null)submittedStatement?.let{StatementSubmissionStatus(book.id,it,vm)}
                if(!openEntry && sheet==null)CompositionLocalProvider(LocalPlan provides plan){plan?.Sheets()}
                pageDock.content?.invoke()
                if(!placesPage && trip!=null)YBottomNav(tripTab,{if(!openEntry)tripTab=it},{if(!openEntry)adding=true},travel=true)
                else if(!placesPage && (baseRoute!="csv-import"||!csvWizard))YBottomNav(pageGroup,{p->if(openEntry){requestLeave(p)}else vm.navigate(p)},{if(!openEntry)requestEntry()})
            }
            if(route=="detail"&&sheet==null&&entryReview==null)selectedEvent?.let{event->
                if(recordMerchantHistory)MerchantHistorySheet(snapshot.book.id,vm,MerchantHistoryScope(
                    objectType=if(event.kind==EntryKind.REFUND.name)MerchantObjectType.REFUND else MerchantObjectType.EVENT,objectId=event.id),{recordMerchantHistory=false})
                else YSheet(word("记录","記録"),{vm.back()},detailScroll){Detail(snapshot,event,{editRecord(event)},{sheet="delete"},vm,
                    onRefund={if(snapshot.draft!=null)sheet="refund-existing-draft"else vm.startRefund(snapshot,event)},
                    onConfirm={if(snapshot.draft!=null){pendingRecordAction="confirm";sheet="record-existing-draft"}else vm.confirmActual(snapshot,event)},onRecord={selectedEventId=it.id},onMerchantHistory={recordMerchantHistory=true},onPayment={draft->
                        requestedOccurrence=null;requestedTemplate=null
                        requestedPayment=vm.repository.json.encodeToString(draft)
                        if(snapshot.draft!=null)sheet="existing-draft"else startRequestedEntry(snapshot)
                    })}
            }
            val categoryState=key(draft?.mediaSession,route){rememberSaveableStateHolder()}
            // Date and friend sheets replace the entry dialog, but its inactive split is still being edited.
            val entryForms=key(draft?.mediaSession){rememberSaveableStateHolder()}
            if(openEntry&&sheet==null&&entryReview==null&&negativeBalanceReview==null&&occurrenceLinkReview==null) {
                val activeDraft=draft!!
                val fromCurrency=snapshot.accounts.find{it.id==activeDraft.accountId}?.currency
                val toCurrency=snapshot.accounts.find{it.id==activeDraft.toAccountId}?.currency
                val transferTitle=if(activeDraft.id!=null)word("编辑转账","振替を編集")else if(fromCurrency!=null&&toCurrency!=null&&fromCurrency!=toCurrency)word("换汇","両替")else word("转账","振替")
                YSheet(if(activeDraft.kind==EntryKind.TRANSFER)transferTitle else if(activeDraft.kind==EntryKind.REFUND)word("退款","返金") else if(route=="category-picker")word("选分类","カテゴリを選ぶ") else if(draft?.id!=null)word("编辑记录","記録を編集") else if(activeDraft.occurrenceId!=null)word("确认固定支出","固定費を確認") else word("记一笔","一筆を記録"),{requestLeave()},if(route=="category-picker")rememberScrollState() else entryScroll,
                    headerExtra=if(activeDraft.kind==EntryKind.EXPENSE && activeDraft.id==null && activeDraft.occurrenceId==null &&
                        (activeDraft.activityId!=null || snapshot.features?.activityMode==true && snapshot.availableActivities.isNotEmpty())) ({
                        EntryDestination(snapshot,activeDraft){sheet="entry-payment-date"}
                    }) else null,
                    action=if(entryBooks.size>1)({YBookSwitch(book.name,Modifier.padding(horizontal=6.dp).widthIn(max=110.dp).testTag("entry-book")){sheet="entry-books"}})else null){
                    if(activeDraft.kind==EntryKind.TRANSFER)TransferForm(snapshot,activeDraft,vm,busy,{editAccountId=null;sheet="account"},{requestLeave()},onRules={vm.openAccountPage(it,"rules","rules")})
                    else if(activeDraft.kind==EntryKind.REFUND){TravelEntryOptions(snapshot,activeDraft,vm);RefundForm(snapshot,activeDraft,{vm.changeEntry(book.id,it)},{vm.saveEntry(book.id)},busy,{requestLeave()},mediaContent={EntryMediaPanel(snapshot,activeDraft,vm)},photoOption=firstPhotoOption(snapshot,activeDraft,vm),onTrash={vm.navigate("trash")})}
                    else if(route=="category-picker")categoryState.SaveableStateProvider(activeDraft.kind.name){CategoryPicker(vm,snapshot,activeDraft,{vm.changeEntry(book.id,it)},{parent,name->categoryParent=parent;categoryName=name;categoryKind=activeDraft.kind;editCategory=null;sheet="category"},{vm.finishCategoryPick()})}
                    else entryForms.SaveableStateProvider("entry") {
                        TravelEntryOptions(snapshot,activeDraft,vm){pendingAllocation=it}
                        EntryForm(snapshot,activeDraft,{vm.changeEntry(book.id,it)},{vm.saveEntry(book.id)},{editAccountId=null;sheet="account"},{vm.navigate("category-picker")},busy,{requestLeave()},focusAmount=amountFocusSession==activeDraft.mediaSession,onAmountFocused={vm.amountFocusSession.value=null},onSaveTemplate={sheet="save-template"},referenceService=vm.referenceRates,onPreviewExisting={eventId->vm.previewOccurrenceLink(book.id,activeDraft.occurrenceId!!,eventId)},onRate={sheet="manual-rate"},location={rememberEntryLocation(snapshot,activeDraft,vm)},onRules={vm.openAccountPage(it,"rules","rules")},onConvert={vm.convertToTransfer(snapshot)},onAddFriend={sheet="entry-friends"},onExitActivity={vm.execute{vm.repository.setActivityMode(book.id,true)};vm.changeEntry(book.id,activeDraft.copy(activityId=null,reserveId=null,reserveAmount="",treatEnabled=false,treatFriends=emptyList(),treatWeights=emptyMap()))},mediaContent={EntryMediaPanel(snapshot,activeDraft,vm)},photoOption=firstPhotoOption(snapshot,activeDraft,vm))
                    }
                }
            }
            occurrenceConfirmation?.takeIf{it.bookId==book.id}?.let{c->OccurrenceConfirmationSheet(snapshot,c,vm){
                vm.dismissOccurrenceConfirmation()
                if(vm.occurrenceConfirmation.value==null)requestOccurrence(snapshot.occurrences.first{it.id==c.occurrenceId},c.draft.amount,c.draft.baseAmount)
            }}
            StatementTargetHandoff(snapshot,vm){submittedStatement=it}
            managedAccountId?.let{id->snapshot.accounts.firstOrNull{it.id==id}?.let{account->AccountManagementSheet(account,vm,{managedAccountId=null},{vm.navigate("accounts")})}}
            negativeBalanceReview?.let{NegativeBalanceSheet(it.review.negativeBalanceChanges(),busy,{vm.confirmNegativeBalance(book.id)},{vm.dismissNegativeBalance()},previewNext=it.needsReview)}
            entryReview?.let{EntryReviewSheet(it,reviewRefreshed,busy,{vm.confirmEntryReview(book.id)},{vm.dismissEntryReview()})}
            occurrenceLinkReview?.takeIf{it.occurrence.bookId==book.id}?.let{r->
                OccurrenceLinkReviewSheet(r,occurrenceLinkRefreshed,busy,openEntry,{vm.occurrenceLinkReview.value=null},{vm.confirmOccurrenceLink()})
            }
            recurringRuleReview?.let{(name,start)->
                val account=snapshot.accounts.first{it.id==start.review.rule.accountId}
                val close:()->Unit={recurringRuleReview=null}
                YSheet(word("提前规则生效日","条件の適用日を早める"),close) {
                    YText(name+" · "+financeLabel(start.review.rule.mode.name),LocalYohaku.current.type.body)
                    RuleStartReview(account,start,vm,onSaved=close,onBack=close)
                }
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
                "records-before-opening"->snapshot.accounts.firstOrNull{it.id==earlyAccountId}?.let{a->RecordsBeforeOpeningSheet(snapshot,a,{sheet=null},{sheet=null;openRecord(it)}){editAccountId=a.id;sheet="account"}}
                "cash-risk"->riskAccountId?.let{id->FinancialRiskActions(snapshot,vm,id,requireNotNull(riskThrough),{sheet=null},{openTimelineItem(it)},{openGroup(it)},{sheet=null;vm.navigate("forecast")},{incomeAccount=it;incomeTarget=null;incomeArriving=false;sheet="outlook-income"},{from,to->sheet=null;requestEntry(EntryKind.TRANSFER,from,toAccountId=to)},{sheet=null;requestEntry(EntryKind.INCOME,it)})}
                "outlook-income"->{
                    val old=snapshot.expectedIncomes.firstOrNull{it.id==incomeTarget}
                    if(incomeTarget==null||old!=null)ExpectedIncomeEditor(snapshot,old,incomeArriving,vm,{sheet=null},incomeAccount)
                }
                "income-actions"->snapshot.expectedIncomes.firstOrNull{it.id==incomeTarget}?.let{income->
                    ExpectedIncomeActions(snapshot,vm,income,{sheet=null},{incomeArriving=true;sheet="outlook-income"},{incomeArriving=false;sheet="outlook-income"}){sheet=null;openRecord(it)}
                }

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
                "record-existing-draft"->selectedEvent?.let{event->DraftConflictSheet(snapshot,if(pendingRecordAction=="confirm")word("放弃草稿，确认入账","下書きを破棄して計上を確認")else word("放弃草稿，编辑记录","下書きを破棄して記録を編集"),busy,{resumeDraft()},
                    {vm.execute({if(pendingRecordAction=="confirm")vm.confirmActual(snapshot,event)else vm.editEntry(snapshot,event);sheet=null}){vm.repository.clearDraft(book.id);vm.haptic(Haptic.Removed)}},{sheet=null})}
                "statement-existing-draft"->DraftConflictSheet(snapshot,word("放弃草稿，按明细行记账","下書きを破棄して明細行から記録"),busy,{resumeDraft()},
                    {vm.execute(onSuccess={sheet=null;startStatementRequest()}){vm.repository.clearDraft(book.id);vm.haptic(Haptic.Removed)}},{sheet=null;requestedStatement=null;requestedStatementActual=null})
                "refund-existing-draft"->selectedEvent?.let{original->DraftConflictSheet(snapshot,word("放弃草稿，记录退款","下書きを破棄して返金を記録"),busy,{resumeDraft()},
                    {vm.execute({vm.startRefund(snapshot,original);sheet=null}){vm.repository.clearDraft(book.id);vm.haptic(Haptic.Removed)}},{sheet=null})}

                "account"->AccountEditor(snapshot,vm,{sheet=null},editAccountId,debtOnly=if(openEntry&&draft?.kind in listOf(EntryKind.INCOME,EntryKind.TRANSFER))false else null)
                "category"->CategoryEditor(snapshot,categoryKind,categoryParent,editCategory,vm,{sheet=null},initialName=categoryName,
                    onUse=if(openEntry&&route=="category-picker"&&editCategory==null){id->vm.entry.value?.let{vm.changeEntry(book.id,it.copy(categoryId=id));vm.finishCategoryPick()};sheet=null} else null)
                "entry-payment-date"->draft?.let{EntryPaymentDate(snapshot,it,{next->vm.changeEntry(book.id,next)},{sheet=null})}
                "entry-friends"->draft?.activityId?.let{id->snapshot.activities.find{it.id==id}}?.let{activity->AddFriendsSheet(snapshot,activity,vm,{sheet=null}){ids->
                    vm.entry.value?.takeIf{it.activityId==activity.id}?.let{vm.changeEntry(book.id,it.copy(treatFriends=(it.treatFriends+ids).distinct()))}
                }}
                "save-template"->draft?.let{SaveTemplateSheet(snapshot,it,vm){sheet=null}}
                "existing-draft"->DraftConflictSheet(snapshot,word("放弃草稿，记新的一笔","下書きを破棄して新しく記録"),busy,{resumeDraft()},
                    {vm.execute({if(requestedOccurrence!=null)vm.startOccurrence(snapshot,snapshot.occurrences.first{it.id==requestedOccurrence},requestedOccurrenceAmount,requestedOccurrenceBase)else startRequestedEntry(snapshot.copy(draft=null));sheet=null}){vm.repository.clearDraft(book.id);vm.haptic(Haptic.Removed)}},{sheet=null})
                "new-book"->BookEditor(null,book,vm,{sheet=null})
                "rename-book"->(ready.overviews.firstOrNull{it.book.id==editBookId}).let{editing->BookEditor(editing?.book?:book,book,vm,{sheet=null},hasRecords=editing?.hasPlanningOrRecords?:snapshot.events.isNotEmpty(),monthlyBudgetMinor=editing?.monthlyBudgetMinor)}
                "entry-books"->YSheet(word("切换账本","帳簿を切り替える"),{sheet=null}){
                    entryBooks.forEach{row->
                        BookCard(row,row.book.id==book.id){
                            if(row.book.id==book.id)sheet=null else requestLeave("home",row.book.id)
                        }
                    }
                }
                "leave-entry"->draft?.let{d->
                    LeaveEntrySheet(snapshot,d,busy,{leave(true,leaveTarget,switchBookId)},{leave(false,leaveTarget,switchBookId)},{sheet=null})
                }
                "delete"->selectedEvent?.takeIf{it.deletedAt==null}?.let{event->
                    EntryLifecycleSheet(snapshot,vm,event.id,EntryLifecycleOperation.TRASH,{sheet=null}){
                        sheet=null
                        vm.returnToRoute(if(detailReturnRoute.startsWith("life/"))detailReturnRoute else "ledger")
                    }
                }

            }
            }
        }
        if(ready!=null)InboxHost(vm,ready.books,book){uri->incomingBackup=uri;vm.navigate("backup")}
        BookOperationConfirmation(vm)
        if(backupResult!=null&&!restored)RestoreFailureSheet(backupResult,onDismissBackupResult)
        error?.let{ErrorSheet(it){vm.error.value=null}}
        notice?.takeIf{it.bookId==book?.id&&error==null}?.let{
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom=95.dp),contentAlignment=Alignment.BottomCenter){
                YToast(word(it.zh,it.ja),Modifier.widthIn(max=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp*.9f),tone=it.tone,onUndo=it.undo?.let{undo->{vm.dismissNotice(it.id);undo()}})
            }
        }
        }
    }
    }
}

/** Application messages are supplied as a Chinese/Japanese pair. File names and server details can use either script. */
private fun toldLine(line:String)=!line.startsWith(HTTP_DETAIL)&&" / " in line
/** What an error says to the user in [language], one line per reason; null when it holds only technical text. */
internal fun errorReason(message:String,language:String)=message.lines().filter(::toldLine).ifEmpty{null}
    ?.joinToString("\n"){if(language=="ja")it.substringAfter(" / ",it)else it.substringBefore(" / ")}
internal fun errorDetails(message:String)=message.lines().filterNot(::toldLine).joinToString("\n").trim().ifEmpty{null}

/**
 * Something the app refused or could not do, saving or not. What was written for the user is shown in the user's language;
 * technical lines go behind "详情".
 */
@Composable internal fun ErrorSheet(message:String,onClose:()->Unit) {
    var details by remember(message){mutableStateOf(false)}
    YSheet(word("没有完成","完了できませんでした"),onClose) {
        errorReason(message,LocalLanguage.current)?.let{YText(it,LocalYohaku.current.type.body+1,Modifier.testTag("error-message"))}
        errorDetails(message)?.let{YDisclosure(word("详情","詳細"),details,{details=!details},toggleTag="error-details"){YText(it,LocalYohaku.current.type.body,Modifier.testTag("error-details-text"))}}
        YButton(word("知道了","確認"),onClose,Modifier.testTag("error-close"),primary=true)
    }
}

@Composable internal fun pageName(route:String,accountName:String?=null)=when(route){
    "csv-import"->word("CSV 导入","CSV 取り込み")
    "backup"->word("备份","バックアップ")
    "appearance"->word("主题","テーマ")
    "books"->word("账本","帳簿");"book-management"->word("账本管理","帳簿の管理")
    "account-records"->word("账户流水","口座の記録");"account-detail","rules"->accountName?:word("账户","口座");"calendar"->word("付款日历","支払カレンダー")
    "notification-settings"->word("提醒","通知");"reminders"->word("重要事项","大事なこと")
    "forecast"->word("未来资金与预算风险","今後の資金と予算リスク");"ledger"->word("流水","記録")
    "categories"->word("分类","カテゴリ");"settings"->word("设置","設定")
    "statements"->word("流水核对","明細の照合")
    "cloud"->word("云端","クラウド")
    "monthly-plan"->word("月度计划","月の計画");"monthly-submit"->word("提交月度评语","振り返りを送信");"monthly-history"->word("月度评语历史","月の振り返り履歴")
    "command-submit"->word("云端办理","クラウド手続き");"command-history"->word("方案历史","プラン履歴");"command-preview"->word("方案预览","プランの確認")
    "reference-rates"->word("参考汇率","参考レート");"trash"->word("回收站","ごみ箱")
    "budget"->word("预算","予算");"recurring"->word("固定支出","固定費")
    "templates"->word("模板","テンプレート")
    "receipts"->word("小票","レシート");"merchants"->word("商户与地点","お店と場所")
    "friends"->word("朋友","友達");else->""
}

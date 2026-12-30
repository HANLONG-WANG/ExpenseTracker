package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*

import com.yohaku.expensetracker.ui.components.NoticeTone
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.yohaku.expensetracker.YohakuApplication
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

sealed interface AppState {
    data object Loading:AppState
    data class Ready(val books:List<BookEntity>,val snapshot:BookSnapshot?,val firstSetup:SetupDraft?=null,val overviews:List<BookOverview> = emptyList()):AppState
    data class Failure(val message:String):AppState
}
data class OccurrenceConfirmation(val bookId:String,val occurrenceId:String,val draft:EntryDraft,val foreignCurrency:Boolean,val review:LedgerChangeReview?=null,val issue:String?=null,val refreshed:Boolean=false,val confirmingNegative:Boolean=false)
data class PendingEntrySave(val review:LedgerChangeReview,val needsReview:Boolean)
data class MediaImportProgress(val session:String,val current:Int,val total:Int)
typealias StatementImportSeed = com.yohaku.expensetracker.data.cloud.StatementRequestTarget
data class MediaImportOption(val session:String,val preserveOriginal:Boolean)
data class AppNotice(val id:Long,val bookId:String,val zh:String,val ja:String,val tone:NoticeTone=NoticeTone.SUCCESS,val undo:(()->Unit)?=null)
internal data class StatementImportGuide(val period:StatementPeriodTarget,val batchId:String,
    val located:CommandStatementSource?=null,val locatedPosting:String?=null,val reviewing:Boolean=false,val startedOnPeriod:Boolean=false)

internal data class CommandStatementSource(val batch:String,val row:String?,val component:Int?,val focusReview:Boolean=false)

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(val repository:LedgerRepository,val preferences:AppPreferences,val referenceRates:ReferenceRates=ReferenceRates(preferences,clock=repository.clock),val reminders:com.yohaku.expensetracker.platform.ReminderCoordinator?=null,val locationSource:com.yohaku.expensetracker.platform.CurrentLocationSource?=null,val cloud:com.yohaku.expensetracker.data.cloud.CloudRepository?=null,val travel:com.yohaku.expensetracker.data.travel.TravelRepository=com.yohaku.expensetracker.data.travel.TravelRepository(repository)):ViewModel() {
    private val writes=Mutex()
    private val readRequests=MutableStateFlow(0L)
    val today=MutableStateFlow(LocalDate.now(repository.clock))
    fun refreshToday(){today.value=LocalDate.now(repository.clock)}
    fun retryRead(){readRequests.update{it+1}}
    val error=MutableStateFlow<String?>(null)
    val inbox=com.yohaku.expensetracker.platform.TravelInbox(viewModelScope,error,travel)
    val notice=MutableStateFlow<AppNotice?>(null)
    private var noticeSequence=0L
    fun dismissNotice(id:Long){if(notice.value?.id==id)notice.value=null}
    val selectedBookMetadata=MutableStateFlow<BookEntity?>(null)
    val route=MutableStateFlow("home")
    val statementReturn=MutableStateFlow<StatementSupplementSeed?>(null)
    val commands by lazy{cloud?.commands?:com.yohaku.expensetracker.data.command.CommandRepository(repository,preferences=preferences)}
    internal val commandStatementSource=MutableStateFlow<CommandStatementSource?>(null)
    val selectedStatementBatch=MutableStateFlow<String?>(null)
    internal val statementPeriod=MutableStateFlow<StatementPeriodTarget?>(null)

    internal val statementGuide=MutableStateFlow<StatementImportGuide?>(null)
    internal val cloudTaskFocus=MutableStateFlow<String?>(null)
    internal fun openCloudTask(id:String){cloudTaskFocus.value=id;navigate("cloud")}
    internal data class StatementUpload(val bookId:String,val target:StatementImportSeed?=null)
    internal val statementUpload=MutableStateFlow<StatementUpload?>(null)

    internal fun openStatementConversion(target:StatementImportSeed){statementUpload.value=StatementUpload(target.bookId,target)}
    internal fun openStatementConversion(bookId:String){statementUpload.value=StatementUpload(bookId)}

    internal fun selectStatementPeriod(target:StatementPeriodTarget?) {
        if(statementGuide.value?.period!=target)statementGuide.value=null
        statementPeriod.value=target
    }

    internal fun reviewImportedStatement(batchId:String,period:StatementPeriodTarget?) {
        if(period==null){openStatementBatch(batchId);return}
        val onPeriod=route.value=="statements" && selectedStatementBatch.value==null && statementPeriod.value==period
        openStatementPeriod(period)
        statementGuide.value=StatementImportGuide(period,batchId,startedOnPeriod=onPeriod)
    }

    internal fun showGuidedPeriod(guide:StatementImportGuide) {
        val previous=backStack.lastOrNull()
        if(guide.startedOnPeriod && previous?.route=="statements" && previous.batch==null && previous.period==guide.period)
            returnToRoute("statements")
        else openStatementPeriod(guide.period,replace=true)
    }

    internal fun financialRecordSaved(seed:StatementSupplementSeed?) {
        if(route.value=="detail" && backStack.lastOrNull()?.route=="statements")back()
        if(seed?.batchId!=null) {
            if(route.value!="statements" || selectedStatementBatch.value!=seed.batchId)openStatementBatch(seed.batchId)
            statementReturn.value=seed
        }
    }

    internal val statementVisit=MutableStateFlow(0L)
    private var visitSequence=0L

    private fun showStatement(target:StatementPeriodTarget?,batch:String?,source:CommandStatementSource?,replace:Boolean) {
        if(route.value!="statements" || !replace && (batch!=selectedStatementBatch.value || target!=statementPeriod.value)) {
            backStack.add(currentPage())
            statementVisit.value=++visitSequence
        }
        selectStatementPeriod(target)
        selectedStatementBatch.value=batch
        commandStatementSource.value=source
        statementReturn.value=null
        setRoute("statements")
    }
    internal fun openStatementPeriod(target:StatementPeriodTarget?=null,replace:Boolean=false) =
        showStatement(target,null,null,replace)

    internal fun openStatementBatch(batch:String,period:StatementPeriodTarget?=null,source:CommandStatementSource?=null,replace:Boolean=false) =
        showStatement(period,batch,source,replace)
    /** Target stays attached to the local picker until submitted or dismissed. */
    val statementCommandSeed=MutableStateFlow<StatementImportSeed?>(null)
    internal val financialDraftSessions=java.util.concurrent.ConcurrentHashMap<String,FinancialDraftSession>()
    val entry=MutableStateFlow<EntryDraft?>(null)
    val occurrenceConfirmation=MutableStateFlow<OccurrenceConfirmation?>(null)
    val amountFocusSession=MutableStateFlow<String?>(null)
    private var occurrencePreviewJob:Job?=null
    val entryReview=MutableStateFlow<LedgerChangeReview?>(null)
    val reviewRefreshed=MutableStateFlow(false)
    val entryReturnRoute=MutableStateFlow("home")
    private val writing=MutableStateFlow(false)
    internal val mediaScanning=MutableStateFlow(false)
    val busy=combine(writing,mediaScanning){write,scan->write||scan}.stateIn(viewModelScope,SharingStarted.Eagerly,false)
    val hapticsEnabled=preferences.hapticsEnabled.map<Boolean,Boolean?>{it}.stateIn(viewModelScope,SharingStarted.Eagerly,null)
    fun setHapticsEnabled(value:Boolean)=execute{preferences.setHapticsEnabled(value)}
    private val hapticEvents=MutableSharedFlow<Haptic>(extraBufferCapacity=8)
    val haptics=hapticEvents.asSharedFlow()
    fun haptic(h:Haptic){hapticEvents.tryEmit(h)}
    val photoSaveOriginal=preferences.photoSaveOriginal.map<Boolean,Boolean?>{it}.stateIn(viewModelScope,SharingStarted.Eagerly,null)
    val mediaImportOption=MutableStateFlow<MediaImportOption?>(null)
    val mediaImportProgress=MutableStateFlow<MediaImportProgress?>(null)
    fun setMediaImportOption(session:String,preserveOriginal:Boolean){mediaImportOption.value=MediaImportOption(session,preserveOriginal)}
    private var savingEntry=false
    private var entryBaseline:EntryDraft?=null
    val negativeBalanceReview=MutableStateFlow<PendingEntrySave?>(null)
    fun entryHasManualInput()=entry.value?.hasManualInput(entryBaseline)==true
    private fun syncOpenMerchant(before:BookSnapshot?,after:BookSnapshot) {
        fun EntryDraft.synced():EntryDraft {
            if(id!=null||kind==EntryKind.REFUND)return after.syncEditingMerchant(this).copy(
                merchantSyncVersion=maxOf(merchantSyncVersion,after.draft?.takeIf{it.mediaSession==mediaSession}?.merchantSyncVersion?:0))
            val prior=before?.draft?.takeIf{it.mediaSession==mediaSession}
            val stored=after.draft?.takeIf{it.mediaSession==mediaSession}
            val next=if(prior!=null&&stored!=null&&merchantFields()==prior.merchantFields())
                copy(merchant=stored.merchant,merchantId=stored.merchantId,merchantLocated=stored.merchantLocated)
            else this
            val formal=after.merchants.firstOrNull{it.id==next.merchantId}
            val previousName=before?.merchants?.firstOrNull{it.id==next.merchantId}?.name
            return (if(formal!=null&&previousName!=null&&previousName!=formal.name)next.copy(merchant=formal.name)else next).clearMissingMerchant(after.merchants)
                .copy(merchantSyncVersion=maxOf(merchantSyncVersion,stored?.merchantSyncVersion?:0))
        }
        entry.value=entry.value?.synced()
        entryBaseline=entryBaseline?.synced()
    }
    fun markEntryBaseline(){entryBaseline=entry.value}
    private fun openDraft(bookId:String){persistDraft(bookId);markEntryBaseline()}
    internal data class AccountPage(val id:String,val tab:String,val month:String?,val requestId:Long)
    internal val accountPage=MutableStateFlow<AccountPage?>(null)
    private var accountRequestSequence=0L
    internal fun openAccountPage(id:String,page:String,tab:String="overview",month:String?=null) {
        navigate(page)
        accountPage.value=AccountPage(id,tab,month,++accountRequestSequence)
    }
    private data class Page(val route:String,val visit:Long=0,val period:StatementPeriodTarget?=null,
        val batch:String?=null,val account:AccountPage?=null)
    private val backStack=mutableListOf<Page>()
    private fun currentPage()=if(route.value=="statements")
        Page("statements",statementVisit.value,statementPeriod.value,selectedStatementBatch.value) else Page(route.value,account=accountPage.value.takeIf{route.value in setOf("rules","account-detail","account-records")})
    private fun restore(page:Page) {
        if(page.route=="statements" && statementVisit.value!=page.visit) {
            statementVisit.value=page.visit
            selectStatementPeriod(page.period)
            selectedStatementBatch.value=page.batch
            commandStatementSource.value=null
            statementReturn.value=null
        }
        page.account?.let{accountPage.value=it}
        setRoute(page.route)
    }
    internal fun retainedStatementVisits()=(backStack.filter{it.route=="statements"}.map{it.visit}+statementVisit.value).toSet()
    private fun setRoute(page:String) {
        val inStatementFlow=page=="statements" || page=="detail" ||
            page in setOf("category-picker","entry") && entryReturnRoute.value in setOf("statements","detail")
        if(!inStatementFlow)statementGuide.value=null
        route.value=page
    }
    fun navigate(page:String) {
        if(page==route.value)return
        if(page in listOf("home","analysis","life","accounts"))backStack.clear() else backStack.add(currentPage())
        setRoute(page)
    }
    fun returnToRoute(page:String){
        val index=backStack.indexOfLast{it.route==page}
        val destination=backStack.getOrNull(index) ?: Page(page)
        if(index>=0)backStack.subList(index,backStack.size).clear() else backStack.clear()
        restore(destination)
    }
    private fun clearEntrySession(){
        entry.value=null
        entryBaseline=null
        negativeBalanceReview.value=null
        entryReview.value=null
        reviewRefreshed.value=false
        reviewSession=null
    }
    var reviewSession:String?=null
        private set
    fun back(){
        if(route.value=="statements")statementGuide.value=null
        restore(backStack.removeLastOrNull() ?: Page("home"))
    }
    // Loading appears only initially and for an explicit retry. A subscription restarted after the app returns
    // from the background (camera, another app) keeps the last state, so open sheets and page positions stay composed.
    private var merchantSnapshot:BookSnapshot?=null
    private var servedReadRequest=0L
    private var failedReadRequest=0L
    private fun readFailed(request:Long){if(request>0&&failedReadRequest!=request){failedReadRequest=request;haptic(Haptic.Error)}}
    val state=combine(readRequests,today){request,date->request to date}.flatMapLatest{(request,date)->
        val retry=request!=servedReadRequest;servedReadRequest=request;var retryPending=retry
        combine(repository.dao.bookOverviews(java.time.YearMonth.from(date).toString()),preferences.activeBook,preferences.setupDraft){overviews,id,first->Triple(overviews,overviews.map{it.book}.let{books->books.find{it.id==id&&it.deletedAt==null} ?: books.firstOrNull{!it.archived&&it.deletedAt==null}},first).also{selectedBookMetadata.value=it.second}}
        .flatMapLatest{(overviews,book,first)-> val books=overviews.map{it.book};if(book==null)flowOf<AppState>(AppState.Ready(books,null,first,overviews)) else combine(repository.snapshot(book),preferences.installmentCards(book.id)){snapshot,cards->
            AppState.Ready(books,if(cards.isEmpty())snapshot else snapshot.copy(repeatInstallmentCards=cards),first,overviews)
        }}
        .onEach{value->
            retryPending=false
            (value as? AppState.Ready)?.snapshot?.let{s->
                if(statementGuide.value?.period?.bookId!=s.book.id)statementGuide.value=null
                val previous=merchantSnapshot?.takeIf{it.book.id==s.book.id}
                if(previous!=null)syncOpenMerchant(previous,s)
                merchantSnapshot=s
            }
        }
        .catch{if(retryPending){retryPending=false;readFailed(request)};emit(AppState.Failure(it.message ?: "数据库读取失败 / データ読込失敗"))}
        .onStart{if(retry)emit(AppState.Loading)}
    }
        .stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),AppState.Loading)
    val financialReadFailure=MutableStateFlow<String?>(null)
    private var handledFinancialReadRequest=0L
    val financialState=combine(state.map{(it as? AppState.Ready)?.snapshot?.book?.id}.distinctUntilChanged(),readRequests){bookId,request->bookId to request}
        .flatMapLatest{(bookId,request)->
            financialReadFailure.value=null
            if(bookId==null)flowOf(null)else repository.db.financialDao().graph(bookId)
                .onEach{handledFinancialReadRequest=request}
                .catch{if(request>handledFinancialReadRequest)readFailed(request);handledFinancialReadRequest=request;financialReadFailure.value=it.message ?: "金融资料读取失败 / 金融情報の読込に失敗しました";error.value=financialReadFailure.value;emit(null)}
        }
        .stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),null)
    val financialPredictionReview=MutableStateFlow<FinancialPredictionReview?>(null)
    val financialRuleReview=MutableStateFlow<FinancialRuleReview?>(null)
    val manualFinancialPlanReview=MutableStateFlow<ManualFinancialPlanReview?>(null)
    val creditLimitReadFailure=MutableStateFlow<String?>(null)
    // A failed credit read can retry in place without reloading the whole ledger.
    private val creditReadRequests=MutableStateFlow(0L)
    fun retryCreditLimitRead(){creditReadRequests.update{it+1}}
    private var handledCreditReadRequest=0L
    val creditLimitState=combine(state.map{(it as? AppState.Ready)?.snapshot?.book?.id}.distinctUntilChanged(),creditReadRequests){bookId,request->bookId to request}
        .flatMapLatest{(bookId,request)->
            creditLimitReadFailure.value=null
            if(bookId==null)flowOf(null)else repository.db.creditLimitDao().graph(bookId)
                .onEach{handledCreditReadRequest=request}
                .catch{
                    if(request>handledCreditReadRequest)haptic(Haptic.Error)
                    handledCreditReadRequest=request
                    creditLimitReadFailure.value=it.message ?: "额度资料读取失败 / 利用枠情報の読込に失敗しました"
                    error.value=creditLimitReadFailure.value
                    emit(null)
                }
        }
        .stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),null)
    val financialArrangementReview=MutableStateFlow<FinancialArrangementReview?>(null)
    val financialLedgerReview=MutableStateFlow<FinancialLedgerReview?>(null)
    val financialBillReview=MutableStateFlow<BillConfirmationReview?>(null)
    val financialReviewRefreshed=MutableStateFlow(false)
    val setupDraft=state.mapNotNull{(it as? AppState.Ready)?.firstSetup}.map<SetupDraft,SetupDraft?>{it}.stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),null)
    init { execute { repository.purgeExpired();preferences.pruneBookPreferences(repository.books.first().map{it.id}.toSet()) } }
    fun execute(onSuccess:()->Unit={},onComplete:()->Unit={},action:suspend()->Unit) { viewModelScope.launch {
        writes.withLock {
            writing.value=true
            try { withContext(Dispatchers.IO){action()};onSuccess() }
            catch(e:CancellationException){throw e}
            catch(e:Exception){error.value=e.message ?: "操作失败 / 操作できませんでした";haptic(Haptic.Error)}
            finally {writing.value=false;onComplete()}
        }
    } }
    fun createBook(name:String,currency:Currency,theme:String,language:String)=execute {
        preferences.select(repository.createBook(name,currency,theme,language))
    }
    val journeyTarget=MutableStateFlow<com.yohaku.expensetracker.platform.JourneyTarget?>(null)
    val reminderBook=MutableStateFlow<String?>(null)
    val reminderItems=MutableStateFlow(emptyList<com.yohaku.expensetracker.domain.reminders.ReminderItem>())
    fun openReminderBook(bookId:String,itemJson:String?=null)=execute(onSuccess={clearEntrySession();returnToRoute("home");reminderBook.value=bookId}) {
        val book=repository.dao.book(bookId)?:error("账本不存在 / 帳簿がありません")
        require(book.initialized)
        val listed=itemJson?.let{raw->
            if(raw.startsWith("["))repository.json.decodeFromString<List<com.yohaku.expensetracker.domain.reminders.ReminderItem>>(raw)
            else listOf(repository.json.decodeFromString<com.yohaku.expensetracker.domain.reminders.ReminderItem>(raw))
        }.orEmpty()
        require(listed.all{it.bookId==bookId})
        val liveRepayments=if(listed.any{it.kind=="REPAYMENT"})repository.reminderItems(preferences)
            .filter{it.bookId==bookId && it.kind=="REPAYMENT"}.associateBy{it.key} else emptyMap()
        reminderItems.value=listed.mapNotNull{if(it.kind=="REPAYMENT")liveRepayments[it.key] else it}
        preferences.select(bookId)
    }
    val desktopTarget=MutableStateFlow<com.yohaku.expensetracker.platform.desktop.DesktopTarget?>(null)
    val desktopTemplateEditor=MutableStateFlow<String?>(null)
    fun desktopNotice(bookId:String,zh:String,ja:String,tone:NoticeTone=NoticeTone.ATTENTION) {notice.value=AppNotice(++noticeSequence,bookId,zh,ja,tone)}
    /** A small change applied at once: says so and offers the way back. */
    fun notifyDone(bookId:String,zh:String,ja:String,undo:(()->Unit)?=null) {notice.value=AppNotice(++noticeSequence,bookId,zh,ja,undo=undo)}
    /** Archiving hides a category from new entries and keeps everything recorded, so it is applied at once and can be taken back. */
    fun archiveCategory(c:CategoryEntity,archive:Boolean,undoable:Boolean=true):Unit=execute(onSuccess={
        haptic(if(archive)Haptic.Done else Haptic.Restored)
        notice.value=if(archive)AppNotice(++noticeSequence,c.bookId,"已归档「${c.name}」","「${c.name}」をアーカイブしました",undo={archiveCategory(c,false,false)})
            else AppNotice(++noticeSequence,c.bookId,"已取消归档「${c.name}」","「${c.name}」のアーカイブを解除しました",undo=if(undoable)({archiveCategory(c,true,false)})else null)
    }) {
        val review=repository.previewCategoryOperation(c.bookId,c.id,if(archive)CategoryOperation.ARCHIVE else CategoryOperation.UNARCHIVE)
        check(repository.commitCategoryOperation(review)){"资料已变化，请重试 / 情報が変わりました。もう一度お試しください"}
        reminders?.rebuildSafely(false)
    }
    fun openDesktopBook(target:com.yohaku.expensetracker.platform.desktop.DesktopTarget)=execute(onSuccess={
        clearEntrySession();returnToRoute("home");desktopTarget.value=target
    }) {
        val book=repository.dao.book(target.bookId)
        require(book!=null&&book.deletedAt==null){"账本不可用，请重新选择小组件账本 / 帳簿が利用できません。ウィジェットの帳簿を選び直してください"}
        preferences.select(book.id)
    }
    fun selectBook(bookId:String)=execute({clearEntrySession();returnToRoute("home")}) { require(repository.dao.book(bookId)!=null){"账本不可用 / 帳簿が利用できません"};preferences.select(bookId) }
    val bookOperationReview=MutableStateFlow<BookLifecycleReview?>(null)
    val bookOperationRefreshed=MutableStateFlow(false)
    fun previewBookOperation(bookId:String,operation:BookOperation)=execute {
        bookOperationReview.value=repository.previewBookOperation(bookId,operation);bookOperationRefreshed.value=false
    }
    fun commitBookOperation() {
        val review=bookOperationReview.value?:return
        var saved=false
        execute(onSuccess={
            if(saved){haptic(when(review.operation){BookOperation.TRASH,BookOperation.PURGE->Haptic.Removed;BookOperation.RESTORE,BookOperation.UNARCHIVE->Haptic.Restored;BookOperation.ARCHIVE->Haptic.Done});bookOperationReview.value=null;clearEntrySession();backStack.clear();setRoute("book-management")}
        }) {
            saved=repository.commitBookOperation(review)
            if(!saved) {
                bookOperationReview.value=repository.previewBookOperation(review.scope.book.id,review.operation);bookOperationRefreshed.value=true;haptic(Haptic.Warning)
            }else {
                if(preferences.activeBook.first()==review.scope.book.id&&review.operation in listOf(BookOperation.ARCHIVE,BookOperation.TRASH,BookOperation.PURGE))preferences.clearSelection()
                if(review.operation!=BookOperation.PURGE)repository.collectUnusedMedia()
                preferences.pruneBookPreferences(repository.books.first().map{it.id}.toSet())
                reminders?.rebuildSafely(false)
            }
        }
    }
    fun recentCategories(bookId:String,kind:EntryKind)=repository.dao.recentCategoryIds(bookId,kind.name)
    fun updateBook(book:BookEntity)=execute { repository.updateBook(book);haptic(Haptic.Done) }
    fun appearance(bookId:String,theme:String?=null,language:String?=null)=execute {repository.updateAppearance(bookId,theme,language)}
    fun saveSetup(draft:SetupDraft)=execute {preferences.saveSetup(draft)}
    fun setupStep(bookId:String,step:Int)=execute {repository.setupStep(bookId,step)}
    fun leaveEntry(bookId:String,keep:Boolean,target:String="home",onDone:()->Unit={}) {
        val draft=entry.value
        execute(onSuccess=done@{
            if(entry.value?.mediaSession!=draft?.mediaSession)return@done
            clearEntrySession()
            returnToRoute(target);onDone();if(!keep)execute{repository.collectUnusedMedia()}
        }) {
            if(entry.value?.mediaSession!=draft?.mediaSession)return@execute
            if(keep&&draft!=null) {
                val current=entry.value?.takeIf{it.mediaSession==draft.mediaSession}?:return@execute
                // Read after earlier writes/synchronization, then check again inside the DB transaction.
                check(repository.saveDraft(bookId,current){entry.value==current}){"草稿已更新，请重试 / 下書きが更新されました。再試行してください"}
            } else repository.clearDraft(bookId)
        }
    }
    fun startEntry(snapshot:BookSnapshot,kind:EntryKind=EntryKind.EXPENSE,activityId:String?=null,treatFriendId:String?=null,merchantId:String?=null,accountId:String?=null):Boolean {
        statementGuide.value=null
        if(kind==EntryKind.TRANSFER){startTransfer(snapshot,accountId);return true}
        val next=try { snapshot.newEntryDraft(kind,LocalDate.now(repository.clock).toString(),activityId,treatFriendId,merchantId,accountId) }
        catch(e:IllegalArgumentException){error.value=e.message;haptic(Haptic.Error);return false}
        entryReturnRoute.value=route.value
        entry.value=next
        navigate("category-picker");openDraft(snapshot.book.id)
        return true
    }
    fun startPlannedEntry(snapshot:BookSnapshot,draft:EntryDraft){
        if(draft.kind==EntryKind.TRANSFER){
            startTransfer(snapshot,draft.accountId,draft.toAccountId)
            return
        }
        require(draft.activityId in snapshot.availableActivities.map{it.id})
        statementGuide.value=null
        entryReturnRoute.value=route.value
        entry.value=draft
        navigate(if(draft.categoryId==null)"category-picker" else "entry")
        openDraft(snapshot.book.id)
    }
    fun resumeEntry(snapshot:BookSnapshot) { entryBaseline=null;entryReturnRoute.value=route.value;entry.value=snapshot.draft?.let{snapshot.syncEditingMerchant(it)};navigate(if(snapshot.draft?.categoryId==null&&snapshot.draft?.kind!=EntryKind.TRANSFER)"category-picker" else "entry");persistDraft(snapshot.book.id) }
    fun editEntry(snapshot:BookSnapshot,event:EventEntity) {
        if(event.kind==EntryKind.TRANSFER.name){editTransfer(snapshot,event);return}
        entryReturnRoute.value=route.value
        entry.value=snapshot.editingEntryDraft(event)
        navigate("entry");openDraft(snapshot.book.id)
    }
    fun offerLocatedMerchant(bookId:String,session:String,candidates:List<MerchantCandidate>) {
        val d=entry.value?:return
        val current=(state.value as? AppState.Ready)?.snapshot?.takeIf{it.book.id==bookId}?:return
        val candidate=candidates.singleOrNull()?.takeIf{it.trustworthy}?:return
        if(d.mediaSession!=session||d.id!=null||d.kind!=EntryKind.EXPENSE||d.date!=LocalDate.now(repository.clock).toString()||d.merchantManuallyEdited||d.merchant.isNotBlank()||d.merchantId!=null)return
        val merchant=current.merchants.firstOrNull{it.bookId==bookId&&it.id==candidate.merchant.id&&it.active}?:return
        if(current.merchantLocations.none{it==candidate.location})return
        changeEntry(bookId,d.copy(merchantId=merchant.id,merchant=merchant.name,merchantLocated=true))
    }
    /** Leaves the category step for the form; an amount still unwritten takes focus so the keyboard opens there. */
    fun finishCategoryPick() {
        entry.value?.takeIf{it.amount.isBlank()&&it.accountAmount.isBlank()}?.let{amountFocusSession.value=it.mediaSession}
        navigate("entry")
    }
    fun changeEntry(bookId:String,draft:EntryDraft) {
        if(savingEntry)return
        val snapshot=(state.value as? AppState.Ready)?.snapshot?.takeIf{it.book.id==bookId}
        val current=entry.value
        var next=draft
        if(current?.accountId!=draft.accountId) {
            if(draft.kind in listOf(EntryKind.EXPENSE,EntryKind.INCOME))next=next.copy(accountChosen=true)
            if(snapshot!=null)next=snapshot.withRememberedCardPayment(next)
        }
        else if(current?.categoryId!=draft.categoryId&&snapshot!=null) {
            next=snapshot.withRememberedAccount(draft)
            // Defaults that follow the category are not something the user wrote.
            if(next!=draft)entryBaseline=entryBaseline?.copy(accountId=next.accountId,originalCurrency=next.originalCurrency,settlementConfirmed=next.settlementConfirmed,
                cardPaymentChoice=next.cardPaymentChoice,cardPaymentPeriods=next.cardPaymentPeriods)
        }
        val today=LocalDate.now(repository.clock).toString()
        if(next.date!=today&&next.merchantLocated&&!next.merchantManuallyEdited)next=next.copy(merchant="",merchantId=null,merchantLocated=false)
        if(next.date!=today||next.kind!=EntryKind.EXPENSE)next=next.copy(capturedPlace=null,merchantPlace=null)
        else if(next.merchantPlace?.merchantId!=next.merchantId&&next.merchantPlace!=null)next=next.copy(merchantPlace=null)
        if(next.replacesEventId!=null&&snapshot!=null)next=snapshot.keepTransferCounterpart(next)
        entryReview.value=null;negativeBalanceReview.value=null;entry.value=next;persistDraft(bookId)
    }
    /** Continues the open edit as a transfer: same record, with the money already recorded as one side. */
    fun convertToTransfer(snapshot:BookSnapshot) {
        val current=entry.value?:return
        if(current.statementOrigin!=null)return
        val event=snapshot.events.firstOrNull{it.id==current.id}?:return
        val next=try{snapshot.convertedTransferDraft(event,current)}catch(e:IllegalArgumentException){error.value=e.message;haptic(Haptic.Error);return}
        changeEntry(snapshot.book.id,next)
    }
    fun switchEntryKind(snapshot:BookSnapshot,kind:EntryKind) {
        if(savingEntry)return
        val current=entry.value?:return
        if(!current.canSwitchEntryKind()||current.kind==kind)return
        val next=if(kind==EntryKind.TRANSFER)snapshot.newTransferDraft(current.date)else snapshot.withRememberedAccount(EntryDraft(kind=kind,date=current.date,activityId=if(kind==EntryKind.EXPENSE)snapshot.features?.takeIf{it.activityMode}?.activeActivityId else null))
        // Defaults of the new kind are clean; retained user content must stay outside that baseline.
        entryBaseline=next.copy(date=entryBaseline?.date?:current.date,mediaSession=current.mediaSession,mediaInitialized=current.mediaInitialized)
        entry.value=next.copy(note=current.note,mediaSession=current.mediaSession,mediaInitialized=current.mediaInitialized,attachmentIds=current.attachmentIds,receiptFileIds=current.receiptFileIds)
        setRoute(if(kind==EntryKind.TRANSFER)"entry"else"category-picker");persistDraft(snapshot.book.id)
    }
    fun persistDraft(bookId:String) {
        val original=entry.value?:return
        val snapshot=(state.value as? AppState.Ready)?.snapshot?.takeIf{it.book.id==bookId}
        val d=if(!original.mediaInitialized&&snapshot!=null)original.copy(mediaInitialized=true,attachmentIds=original.id?.let{snapshot.entryAttachments(it).map{f->f.id}}.orEmpty(),receiptFileIds=original.id?.let{snapshot.entryReceiptImages(it).map{f->f.id}}.orEmpty())else original
        entry.value=d;execute{
            val current=entry.value?.takeIf{it.mediaSession==d.mediaSession}?:return@execute
            repository.saveDraft(bookId,current){entry.value==current}
        }
    }
    val openBudgetMonth=MutableStateFlow<String?>(null)
    val openRecurrence=MutableStateFlow<String?>(null)
    val openAnalysis=MutableStateFlow<AnalysisFilter?>(null)
    val openActivityFriend=MutableStateFlow<Pair<String,String>?>(null)
    val occurrenceLinkReview=MutableStateFlow<OccurrenceLinkReview?>(null)
    val occurrenceLinkRefreshed=MutableStateFlow(false)
    fun materializeMonth(bookId:String,month:String)=execute{repository.ensureOccurrences(bookId,month)}
    fun previewOccurrenceLink(bookId:String,occurrenceId:String,eventId:String)=execute {
        occurrenceLinkReview.value=repository.previewOccurrenceLink(bookId,occurrenceId,eventId);occurrenceLinkRefreshed.value=false
    }
    fun confirmOccurrenceLink(onDone:()->Unit={}) {
        val review=occurrenceLinkReview.value?:return
        val paymentDraft=entry.value?.takeIf{it.isOccurrencePaymentDraft(review.occurrence.id)}
        var saved=false
        execute(onSuccess={if(saved){
            haptic(Haptic.Done);occurrenceLinkReview.value=null
            if(paymentDraft!=null){entry.value=null;backStack.clear();setRoute(entryReturnRoute.value);execute{repository.collectUnusedMedia()}}
            onDone()
        }}) {
            saved=repository.commitOccurrenceLink(review,discardPaymentDraft=paymentDraft!=null)
            if(!saved){occurrenceLinkReview.value=repository.previewOccurrenceLink(review.occurrence.bookId,review.occurrence.id,review.event.id);occurrenceLinkRefreshed.value=true;haptic(Haptic.Warning)}
        }
    }
    fun startTemplate(snapshot:BookSnapshot,template:EntryTemplateEntity) {
        entryReturnRoute.value=route.value
        entry.value=snapshot.templateDraft(template,LocalDate.now(repository.clock).toString())
        amountFocusSession.value=entry.value!!.mediaSession
        navigate("entry");openDraft(snapshot.book.id)
    }
    fun previewOccurrence(snapshot:BookSnapshot,occurrence:OccurrenceEntity) {
        val draft=snapshot.occurrencePaymentDraft(occurrence)
        occurrenceConfirmation.value=OccurrenceConfirmation(snapshot.book.id,occurrence.id,draft,occurrence.currency!=snapshot.book.currency)
        refreshOccurrencePreview()
    }
    fun changeOccurrenceAmount(amount:String) {
        val current=occurrenceConfirmation.value?:return
        if(savingEntry)return
        // An edited foreign amount invalidates the rule's base-currency estimate.
        occurrenceConfirmation.value=current.copy(draft=current.draft.withOccurrenceAmount(amount,current.foreignCurrency),review=null,issue=null,confirmingNegative=false)
        refreshOccurrencePreview()
    }
    private fun refreshOccurrencePreview() {
        occurrencePreviewJob?.cancel()
        val current=occurrenceConfirmation.value?:return
        occurrencePreviewJob=viewModelScope.launch {
            delay(150)
            try {
                require(!current.foreignCurrency||current.draft.baseAmount.isNotBlank()){"请在完整表单中填写本位币金额 / フォームで基準通貨額を入力してください"}
                require(current.draft.cardPaymentChoice!="DEFERRED"){"指定月付款需要逐笔填写付款月与手续费，请修改后再记 / 指定月払いは支払月と手数料の入力が必要です。編集して記録してください"}
                val review=withContext(Dispatchers.IO){repository.previewEntry(current.bookId,current.draft)}
                if(occurrenceConfirmation.value==current)occurrenceConfirmation.value=current.copy(review=review,issue=null)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(occurrenceConfirmation.value==current)occurrenceConfirmation.value=current.copy(review=null,issue=e.message?:"无法预览，请修改后再记 / プレビューできません。編集して記録してください")}
        }
    }
    fun dismissOccurrenceConfirmation() {if(!savingEntry){occurrencePreviewJob?.cancel();occurrenceConfirmation.value=null}}
    fun dismissOccurrenceNegative() {if(!savingEntry)occurrenceConfirmation.value=occurrenceConfirmation.value?.copy(confirmingNegative=false)}
    fun confirmOccurrence(negativeAccepted:Boolean=false) {
        if(savingEntry)return
        val current=occurrenceConfirmation.value?:return
        val review=current.review?:return
        if(!negativeAccepted&&review.negativeBalanceChanges().isNotEmpty()) {
            occurrenceConfirmation.value=current.copy(confirmingNegative=true);haptic(Haptic.Warning);return
        }
        savingEntry=true
        var saved=false
        execute(onSuccess={
            if(saved){haptic(Haptic.Saved);occurrenceConfirmation.value=null;notice.value=AppNotice(++noticeSequence,current.bookId,"已保存","保存しました")}
            else {haptic(Haptic.Warning);occurrenceConfirmation.value=current.copy(review=null,refreshed=true,confirmingNegative=false);refreshOccurrencePreview()}
        },onComplete={savingEntry=false}) {
            saved=repository.commitOccurrencePayment(current.bookId,review)!=null
        }
    }
    fun startOccurrence(snapshot:BookSnapshot,occurrence:OccurrenceEntity,amount:String?=null,baseAmount:String?=null) {
        entryReturnRoute.value=route.value
        val initial=snapshot.occurrencePaymentDraft(occurrence)
        entry.value=initial.copy(amount=amount?:initial.amount,baseAmount=baseAmount?:initial.baseAmount)
        navigate("entry");openDraft(snapshot.book.id)
    }
    fun changeTransferAmount(bookId:String,d:EntryDraft,from:Currency,to:Currency,direction:String) {
        val next=if(from!=to&&d.manualRate.isBlank())d.copy(estimateDirection=direction)
            else com.yohaku.expensetracker.domain.ledger.refreshTransferEstimate(d,from,to,direction)
        changeEntry(bookId,next)
    }
    fun startTransfer(snapshot:BookSnapshot,fromId:String?=null,toAccountId:String?=null) {
        entryReturnRoute.value=route.value
        entry.value=snapshot.newTransferDraft(LocalDate.now(repository.clock).toString(),fromId,toAccountId)
        navigate("entry");openDraft(snapshot.book.id)
    }
    private fun editTransfer(snapshot:BookSnapshot,event:EventEntity) {
        entryReturnRoute.value=route.value
        entry.value=snapshot.editingEntryDraft(event)
        navigate("entry");openDraft(snapshot.book.id)
    }
    fun startRefund(snapshot:BookSnapshot,original:EventEntity) {
        entryReturnRoute.value=route.value
        if(snapshot.settlements.filter{it.originalEventId==original.id}.map{it.eventId}.let{ids->snapshot.visibleEvents.filter{it.id in ids}.sumOf{it.amountMinor}}>=original.amountMinor)return
        entry.value=snapshot.refundDraft(original,LocalDate.now(repository.clock).toString())
        navigate("entry");openDraft(snapshot.book.id)
    }
    fun confirmActual(snapshot:BookSnapshot,event:EventEntity) {
        editEntry(snapshot,event)
        entry.value=entry.value!!.copy(settlementConfirmed=true)
        persistDraft(snapshot.book.id)
    }
    /** [session] pins a restored scan to its original draft. [onFinish] runs on Main and reports
     * whether every URI was committed; only a true result permits deleting scan recovery files. */
    fun importFiles(context:android.content.Context,bookId:String,uris:List<android.net.Uri>,receipt:Boolean,session:String?=entry.value?.mediaSession,replaceReceiptId:String?=null,preserveOriginalOverride:Boolean?=null,onFinish:(Boolean)->Unit={}) {
        if(uris.isEmpty()||session==null){onFinish(false);return}
        val selected=preserveOriginalOverride?:mediaImportOption.value?.takeIf{it.session==session}?.preserveOriginal?:photoSaveOriginal.value
        var allImported=false
        execute(onComplete={onFinish(allImported)}) {
            var success=0;var fallback=0;var failed=0;var firstFailure:String?=null
            try {
                val preserveOriginal=selected?:preferences.photoSaveOriginal.first()
                uris.forEachIndexed{index,uri->
                    currentCoroutineContext().ensureActive();mediaImportProgress.value=MediaImportProgress(session,index+1,uris.size)
                    try {
                        val result=repository.importUri(context,bookId,session,uri,receipt,preserveOriginal,replaceReceiptId);val imported=result.blob
                        success++;if(result.optimizationFailed)fallback++
                        withContext(Dispatchers.Main){entry.value?.takeIf{it.mediaSession==session}?.let{current->
                            entry.value=if(receipt)current.copy(receiptFileIds=if(replaceReceiptId==null)(current.receiptFileIds+imported.id).distinct()else current.receiptFileIds.map{if(it==replaceReceiptId)imported.id else it})else current.copy(attachmentIds=(current.attachmentIds+imported.id).distinct())
                        }}
                    }catch(e:CancellationException){throw e}catch(e:Exception){failed++;if(firstFailure==null)firstFailure=e.message?:"无法导入文件 / ファイルを取り込めません"}
                }
                allImported=success==uris.size
                importNotice(bookId,MediaBatchResult(success,fallback,failed,firstFailure))
            }finally{mediaImportProgress.value=null}
        }
    }
    /** Adds a record's first receipts using the global photo setting. [onFinish] reports full commit on Main. */
    fun importRecordReceipts(context:android.content.Context,bookId:String,eventId:String,uris:List<android.net.Uri>,onFinish:(Boolean)->Unit={}) {
        if(uris.isEmpty()){onFinish(false);return}
        var allImported=false
        execute(onComplete={onFinish(allImported)}) {
            try {
                val result=repository.importRecordReceipts(bookId,eventId,uris.map{mediaSource(context,it)},preferences.photoSaveOriginal.first()){mediaImportProgress.value=MediaImportProgress(eventId,it,uris.size)}
                allImported=result.success==uris.size
                importNotice(bookId,result)
            }finally{mediaImportProgress.value=null}
        }
    }
    // Kept by the ViewModel: a recreated Activity observes the same import instead of starting it again.
    internal val receiptScanImport=MutableStateFlow<ReceiptScanImport?>(null)
    internal fun importReceiptScan(context:android.content.Context,scan:PendingReceiptScan,retry:Boolean=false) {
        val path=requireNotNull(scan.outputPath)
        val previous=receiptScanImport.value?.takeIf{it.path==path}
        if(previous!=null&&(!retry||previous.status!=ReceiptScanImportStatus.FAILED))return
        receiptScanImport.value=ReceiptScanImport(path,ReceiptScanImportStatus.IMPORTING)
        val file=java.io.File(path)
        val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".files",file)
        val finish:(Boolean)->Unit={imported->
            if(!imported)receiptScanImport.value=ReceiptScanImport(path,ReceiptScanImportStatus.FAILED)
            else viewModelScope.launch {
                withContext(Dispatchers.IO){com.yohaku.expensetracker.receipt.scan.ScanTemporaryFiles.discard(file.parentFile!!)}
                receiptScanImport.value=ReceiptScanImport(path,ReceiptScanImportStatus.IMPORTED)
            }
        }
        when(val target=scan.target) {
            is ReceiptTarget.Record->importRecordReceipts(context,scan.bookId,target.eventId,listOf(uri),finish)
            is ReceiptTarget.Draft->importFiles(context,scan.bookId,listOf(uri),true,target.session,
                replaceReceiptId=target.replaceFileId,preserveOriginalOverride=scan.preserveOriginal,onFinish=finish)
        }
    }
    private suspend fun importNotice(bookId:String,result:MediaBatchResult)=withContext(Dispatchers.Main){
        val (success,fallback,failed,firstFailure)=result
        haptic(when{success==0->Haptic.Error;failed>0->Haptic.Warning;else->Haptic.Done})
        val zh=listOfNotNull("已导入 $success 个文件",fallback.takeIf{it>0}?.let{"$it 张图片无法优化，已原样保存"},firstFailure?.let{"失败 $failed 个：${it.substringBefore(" / ")}"}).joinToString("；")
        val ja=listOfNotNull("$success 件を取り込みました",fallback.takeIf{it>0}?.let{"$it 枚は最適化できず、そのまま保存しました"},firstFailure?.let{"失敗 $failed 件：${it.substringAfter(" / ",it)}"}).joinToString("。")
        notice.value=AppNotice(++noticeSequence,bookId,zh,ja,if(failed>0||fallback>0)NoticeTone.ATTENTION else NoticeTone.SUCCESS)
    }
    private fun entrySaved(bookId:String,d:EntryDraft) {
        haptic(Haptic.Saved)
        clearEntrySession()
        val origin=entryReturnRoute.value
        val source=if(origin=="detail")backStack.getOrNull(backStack.indexOfLast{it.route=="detail"}-1)?.route else origin
        when {
            source=="statements"->returnToRoute("statements")
            source?.startsWith("life/")==true&&(origin=="detail"||source=="life/${d.activityId}")->returnToRoute(source)
            else->{backStack.clear();setRoute(if(origin=="rules")"rules" else "ledger")}
        }
        execute{repository.collectUnusedMedia()}
        notice.value=AppNotice(++noticeSequence,bookId,if(d.id==null)"已保存" else "已更新",if(d.id==null)"保存しました" else "更新しました")
    }
    fun dismissEntryReview(){if(!savingEntry){entryReview.value=null;reviewRefreshed.value=false}}
    val commandPlanId=kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val monthlyReviewMonth=MutableStateFlow<String?>(null)
    fun openMonthlyReview(month:String){monthlyReviewMonth.value=month;navigate("monthly-submit")}
    internal fun openCommandStatement(bookId:String,source:CommandStatementSource)=execute(onSuccess={
        openStatementBatch(source.batch,source=source)
    }){
        requireNotNull(repository.db.fileWorkflowDao().statement(bookId,source.batch)){"原批次已移除 / 元の明細バッチは削除されています"}
    }
    fun openCommandPlan(id:String){commandPlanId.value=id;navigate("command-preview")}
    fun saveEntry(bookId:String) {
        if(savingEntry)return
        var d=entry.value ?: return
        savingEntry=true
        var saved=false
        var review:LedgerChangeReview?=null
        var negative:PendingEntrySave?=null
        var stale=false
        execute(onSuccess={if(saved)entrySaved(bookId,d)else if(entry.value?.mediaSession==d.mediaSession){reviewSession=d.mediaSession;negativeBalanceReview.value=negative;entryReview.value=review;reviewRefreshed.value=stale;if(negative!=null||stale)haptic(Haptic.Warning)}},onComplete={savingEntry=false}) {
            if(entry.value?.mediaSession!=d.mediaSession)return@execute
            val account=repository.dao.account(bookId,d.accountId?:error("请选择账户 / 口座を選択してください"))?:error("账户不存在 / 口座がありません")
            val resolved=if(d.kind in listOf(EntryKind.EXPENSE,EntryKind.INCOME))runCatching{d.resolveAmountExpression(Currency.valueOf(account.currency))}.getOrElse{haptic(Haptic.Error);return@execute}else d
            if(resolved!=d){d=resolved;entry.value=d;check(repository.saveDraft(bookId,d){entry.value==d}){"草稿已更新，请重试 / 下書きが更新されました。再試行してください"}}
            val prepared=repository.previewEntry(bookId,d)
            val needsReview=prepared.travelImpacts.size>1||prepared.paymentReview!=null||prepared.afterRefunds!=null||prepared.affectedDeclarations.isNotEmpty()||prepared.statementTrial!=null||prepared.change.merchantConflict!=null||repository.entryNeedsReview(bookId,d)
            if(prepared.negativeBalanceChanges().isNotEmpty())negative=PendingEntrySave(prepared,needsReview)
            else if(needsReview)review=prepared else {
                saved=repository.commitEntryReview(bookId,prepared)!=null
                if(!saved){stale=true;val fresh=repository.previewEntry(bookId,d);if(fresh.negativeBalanceChanges().isNotEmpty())negative=PendingEntrySave(fresh,true)else review=fresh}
            }
        }
    }
    fun dismissNegativeBalance(){if(!savingEntry)negativeBalanceReview.value=null}
    fun confirmNegativeBalance(bookId:String) {
        val pending=negativeBalanceReview.value?:return
        if(savingEntry)return
        if(bookId!=pending.review.snapshot.book.id||entry.value?.mediaSession!=reviewSession)return
        if(pending.needsReview){negativeBalanceReview.value=null;entryReview.value=pending.review;reviewRefreshed.value=false;return}
        val d=entry.value?:return
        savingEntry=true
        var saved=false;var stale=false
        // A stale commit replays the normal save path, which reports Saved or a fresh Warning itself.
        execute(onSuccess={negativeBalanceReview.value=null;if(saved)entrySaved(bookId,d)},onComplete={savingEntry=false;if(stale)saveEntry(bookId)}){
            if(entry.value?.mediaSession!=d.mediaSession)return@execute
            saved=repository.commitEntryReview(bookId,pending.review)!=null;stale=!saved
        }
    }
    fun confirmEntryReview(bookId:String) {
        if(savingEntry)return
        val review=entryReview.value ?: return
        if(bookId!=review.snapshot.book.id||entry.value?.mediaSession!=reviewSession)return
        val d=entry.value ?: return
        savingEntry=true
        var saved=false
        var refreshed:LedgerChangeReview?=null
        execute(onSuccess={if(saved)entrySaved(bookId,d)else if(entry.value?.mediaSession==d.mediaSession){haptic(Haptic.Warning);entryReview.value=refreshed?.takeIf{it.negativeBalanceChanges().isEmpty()};negativeBalanceReview.value=refreshed?.takeIf{it.negativeBalanceChanges().isNotEmpty()}?.let{PendingEntrySave(it,true)};reviewRefreshed.value=true}},onComplete={savingEntry=false}) {
            if(entry.value?.mediaSession!=d.mediaSession)return@execute
            saved=repository.commitEntryReview(bookId,review,merchantConflictConfirmed=true)!=null
            if(!saved)refreshed=repository.previewEntry(bookId,d)
        }
    }
    fun discardEntry(bookId:String) =execute({haptic(Haptic.Removed);clearEntrySession();returnToRoute("home");execute{repository.collectUnusedMedia()}}) {repository.clearDraft(bookId)}
    fun keepEntry(bookId:String) {leaveEntry(bookId,keep=true)}
    companion object {
        fun factory(application:YohakuApplication)=object:ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T = AppViewModel(application.repository,application.preferences,reminders=application.reminders,locationSource=com.yohaku.expensetracker.platform.ForegroundLocation(application),cloud=application.cloud,travel=application.travel) as T
        }
    }
}

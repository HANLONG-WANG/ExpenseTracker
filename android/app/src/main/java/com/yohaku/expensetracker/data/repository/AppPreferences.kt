package com.yohaku.expensetracker.data.repository

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.preferencesDataStore
import com.yohaku.expensetracker.domain.model.SetupDraft
import com.yohaku.expensetracker.domain.reminders.ReminderPreferences
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import com.yohaku.expensetracker.domain.currency.ReferenceRateCache
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

private val Context.preferences by preferencesDataStore("app")
// Stage-6 queued effects and undo snapshots predate this field; decode its documented default.
internal fun completeCommandPreference(key:String,value:JsonElement):JsonElement=
    if(key=="reminders"&&value is JsonObject&&"monthlyReview" !in value)JsonObject(value+("monthlyReview" to JsonPrimitive(true)))else value

class AppPreferences(private val context: Context,private val storage:DataStore<Preferences> = context.preferences):ReferenceRateStore {
    private fun installmentKey(bookId:String)=stringSetPreferencesKey("repeat_installment_cards_$bookId")
    fun installmentCards(bookId:String)=storage.data.map{it[installmentKey(bookId)].orEmpty()}.distinctUntilChanged()
    suspend fun setRepeatInstallments(bookId:String,accountId:String,repeat:Boolean) {
        val key=installmentKey(bookId)
        storage.edit{prefs->
            val current=prefs[key].orEmpty()
            prefs[key]=if(repeat)current+accountId else current-accountId
        }
    }
    private val hapticsKey=booleanPreferencesKey("haptics_enabled")
    val hapticsEnabled=storage.data.map{it[hapticsKey]?:true}.distinctUntilChanged()
    suspend fun setHapticsEnabled(value:Boolean){storage.edit{it[hapticsKey]=value}}
    private val photoOriginalKey=booleanPreferencesKey("photo_save_original")
    val photoSaveOriginal=storage.data.map{it[photoOriginalKey]?:false}.distinctUntilChanged()
    suspend fun setPhotoSaveOriginal(value:Boolean){storage.edit{it[photoOriginalKey]=value}}
    private val scanAutoCaptureKey=booleanPreferencesKey("scan_auto_capture")
    val scanAutoCapture=storage.data.map{it[scanAutoCaptureKey]?:false}.distinctUntilChanged()
    suspend fun setScanAutoCapture(value:Boolean){storage.edit{it[scanAutoCaptureKey]=value}}
    private val scanAutoProcessKey=booleanPreferencesKey("scan_auto_process")
    val scanAutoProcess=storage.data.map{it[scanAutoProcessKey]?:true}.distinctUntilChanged()
    suspend fun setScanAutoProcess(value:Boolean){storage.edit{it[scanAutoProcessKey]=value}}
    private val scanZoom2xKey = booleanPreferencesKey("scan_zoom_2x")
    val scanZoom2x = storage.data.map { it[scanZoom2xKey] ?: false }.distinctUntilChanged()
    suspend fun setScanZoom2x(value: Boolean) { storage.edit { it[scanZoom2xKey] = value } }
    private val lastBackupExportKey=longPreferencesKey("last_backup_export")
    /** Newest successfully exported snapshot. A cloud retry can finish writing an older snapshot later. */
    val lastBackupExport=storage.data.map{it[lastBackupExportKey]?.let(java.time.Instant::ofEpochMilli)}.distinctUntilChanged()
    suspend fun recordBackupExport(at:java.time.Instant){storage.edit{
        it[lastBackupExportKey]=maxOf(it[lastBackupExportKey]?:Long.MIN_VALUE,at.toEpochMilli())
    }}
    private val rateCache = stringPreferencesKey("reference_rates_v2_ecb")
    private val automaticRates = booleanPreferencesKey("automatic_reference_rates")
    override val automaticReferenceRates=storage.data.map{it[automaticRates]?:true}
    override suspend fun automaticReferenceRatesEnabled()=automaticReferenceRates.first()
    override suspend fun setAutomaticReferenceRates(enabled:Boolean){storage.edit{it[automaticRates]=enabled}}
    override suspend fun referenceRateCache()=storage.data.first()[rateCache]?.let{json.decodeFromString<ReferenceRateCache>(it)}?:ReferenceRateCache()
    override suspend fun saveReferenceRateCache(cache:ReferenceRateCache){storage.edit{it[rateCache]=json.encodeToString(cache)}}
    private val reminderSettingsKey = stringPreferencesKey("reminder_settings_v1")
    private val reminderDeliveryKey = stringPreferencesKey("reminder_delivery_v1")
    private val reminderPlanKey = stringPreferencesKey("reminder_plan_v1")
    val reminderRateChanges=storage.data.map{it[rateCache]}.distinctUntilChanged()
    val reminderSettings=storage.data.map{it[reminderSettingsKey]?.let{raw->json.decodeFromString<Map<String,com.yohaku.expensetracker.domain.reminders.ReminderPreferences>>(raw)}?:emptyMap()}.distinctUntilChanged()
    suspend fun saveReminderSettings(bookId:String,value:ReminderPreferences)=updateReminderSettings(bookId){value}
    suspend fun updateReminderSettings(bookId:String,change:(ReminderPreferences)->ReminderPreferences) {
        storage.edit { prefs ->
            val old=prefs[reminderSettingsKey]?.let{json.decodeFromString<Map<String,ReminderPreferences>>(it)}?:emptyMap()
            val value=change(old[bookId]?:ReminderPreferences())
            value.validate()
            prefs[reminderSettingsKey]=json.encodeToString(old+(bookId to value))
        }
    }
    suspend fun reminderDelivery()=storage.data.first()[reminderDeliveryKey]?.let{json.decodeFromString<com.yohaku.expensetracker.domain.reminders.ReminderDeliveryState>(it)}?:com.yohaku.expensetracker.domain.reminders.ReminderDeliveryState()
    suspend fun saveReminderRuntime(value:com.yohaku.expensetracker.domain.reminders.ReminderDeliveryState,plan:List<com.yohaku.expensetracker.domain.reminders.ReminderSlot>) {
        storage.edit{it[reminderDeliveryKey]=json.encodeToString(value);it[reminderPlanKey]=json.encodeToString(plan)}
    }
    suspend fun savedReminderPlan()=storage.data.first()[reminderPlanKey]?.let{json.decodeFromString<List<com.yohaku.expensetracker.domain.reminders.ReminderSlot>>(it)}?:emptyList()
    private val waitsKey=stringPreferencesKey("statement_waits")
    private fun waits(p:Preferences)=p[waitsKey]?.let{json.decodeFromString<List<StatementWait>>(it)}.orEmpty()
    val statementWaits=storage.data.map(::waits).distinctUntilChanged()
    suspend fun waitForStatement(wait:StatementWait) {
        java.time.LocalDate.parse(wait.until)
        storage.edit{p->p[waitsKey]=json.encodeToString(waits(p).filterNot{it.bookId==wait.bookId&&it.accountId==wait.accountId&&it.reason==wait.reason}+wait)}
    }
    private val locationBooksKey = stringSetPreferencesKey("foreground_location_books")
    val foregroundLocationBooks=storage.data.map{it[locationBooksKey]?:emptySet()}.distinctUntilChanged()
    suspend fun setForegroundLocation(bookId:String,enabled:Boolean) {
        storage.edit{prefs->val books=prefs[locationBooksKey]?:emptySet();prefs[locationBooksKey]=if(enabled)books+bookId else books-bookId}
    }
    // The featured activity is a display preference on this device, independent of the default expense target.
    private val lifePinsKey=stringPreferencesKey("life_pins")
    private fun lifePins(p:Preferences)=p[lifePinsKey]?.let{json.decodeFromString<Map<String,String>>(it)}.orEmpty()
    fun featuredActivity(bookId:String)=storage.data.map{lifePins(it)[bookId]}.distinctUntilChanged()
    suspend fun featureActivity(bookId:String,activityId:String?) {
        storage.edit{p->
            val pins=lifePins(p)
            p[lifePinsKey]=json.encodeToString(if(activityId==null)pins-bookId else pins+(bookId to activityId))
        }
    }
    private val active = stringPreferencesKey("active_book")
    private val setup = stringPreferencesKey("first_setup")
    private val json = Json { encodeDefaults = true }
    val activeBook = storage.data.map { it[active] }
    val setupDraft = storage.data.map { prefs ->
        prefs[setup]?.let { json.decodeFromString<SetupDraft>(it) } ?: SetupDraft(
            language = if (context.resources.configuration.locales[0].language == "ja") "ja" else "zh"
        )
    }
    suspend fun clearSelection(){storage.edit{it.remove(active)}}
    suspend fun pruneBookPreferences(retained:Set<String>) {
        storage.edit { prefs ->
            prefs[waitsKey]=json.encodeToString(waits(prefs).filter{it.bookId in retained})
            val settings=prefs[reminderSettingsKey]?.let{json.decodeFromString<Map<String,com.yohaku.expensetracker.domain.reminders.ReminderPreferences>>(it)}
            if(settings!=null)prefs[reminderSettingsKey]=json.encodeToString(settings.filterKeys{it in retained})
            prefs[locationBooksKey]?.let{prefs[locationBooksKey]=it.intersect(retained)}
            if(lifePinsKey in prefs)prefs[lifePinsKey]=json.encodeToString(lifePins(prefs).filterKeys{it in retained})
            if(prefs[active]?.let{it !in retained}==true)prefs.remove(active)
        }
    }
    suspend fun select(id: String) { storage.edit { it[active] = id } }
    suspend fun saveSetup(draft: SetupDraft) { storage.edit { it[setup] = json.encodeToString(draft) } }
    suspend fun clearSetup() { storage.edit { it.remove(setup) } }
    // A preference write and its effect receipt must commit in the SAME DataStore edit. A Room
    // completion marker alone would replay a preference after a crash and overwrite later edits.
    private val commandReceipts=stringSetPreferencesKey("command_effect_receipts_v1")
    private fun commandValue(p:Preferences,bookId:String,key:String):JsonElement=when(key) {
        "activeBook"->p[active]?.let(::JsonPrimitive)?:JsonNull
        "automaticRates"->JsonPrimitive(p[automaticRates]?:true)
        "photoOriginal"->JsonPrimitive(p[photoOriginalKey]?:false)
        "scanAutoCapture"->JsonPrimitive(p[scanAutoCaptureKey]?:false)
        "scanAutoProcess"->JsonPrimitive(p[scanAutoProcessKey]?:true)
        "haptics"->JsonPrimitive(p[hapticsKey]?:true)
        "location"->JsonPrimitive(bookId in (p[locationBooksKey]?:emptySet()))
        "reminders"->json.encodeToJsonElement(p[reminderSettingsKey]?.let{json.decodeFromString<Map<String,com.yohaku.expensetracker.domain.reminders.ReminderPreferences>>(it)}?.get(bookId)?:com.yohaku.expensetracker.domain.reminders.ReminderPreferences())
        else->error("Unknown preference: $key")
    }
    suspend fun commandValues(bookId:String):Map<String,JsonElement> {
        val p=storage.data.first()
        return listOf("activeBook","automaticRates","photoOriginal","scanAutoCapture","scanAutoProcess","haptics","location","reminders").associateWith{commandValue(p,bookId,it)}
    }
    suspend fun commandPreferenceApplied(effectId:String)=effectId in (storage.data.first()[commandReceipts]?:emptySet())
    suspend fun applyCommandPreference(effectId:String,bookId:String,key:String,before:JsonElement,after:JsonElement) {
        if(key=="reminders")json.decodeFromJsonElement<com.yohaku.expensetracker.domain.reminders.ReminderPreferences>(after).validate()
        storage.edit { p->
            val receipts=p[commandReceipts]?:emptySet()
            if(effectId !in receipts) {
                require(commandValue(p,bookId,key)==completeCommandPreference(key,before)){"偏好在确认后已变化，请恢复预览中的原值后重试 / 確定後に設定が変わりました。元の値に戻して再試行してください"}
                when(key) {
                    "activeBook"->if(after==JsonNull)p.remove(active)else p[active]=after.jsonPrimitive.content
                    "automaticRates"->p[automaticRates]=after.jsonPrimitive.boolean
                    "photoOriginal"->p[photoOriginalKey]=after.jsonPrimitive.boolean
                    "scanAutoCapture"->p[scanAutoCaptureKey]=after.jsonPrimitive.boolean
                    "scanAutoProcess"->p[scanAutoProcessKey]=after.jsonPrimitive.boolean
                    "haptics"->p[hapticsKey]=after.jsonPrimitive.boolean
                    "location"->{val books=p[locationBooksKey]?:emptySet();p[locationBooksKey]=if(after.jsonPrimitive.boolean)books+bookId else books-bookId}
                    "reminders"->{val old=p[reminderSettingsKey]?.let{json.decodeFromString<Map<String,com.yohaku.expensetracker.domain.reminders.ReminderPreferences>>(it)}?:emptyMap();p[reminderSettingsKey]=json.encodeToString(old+(bookId to json.decodeFromJsonElement<com.yohaku.expensetracker.domain.reminders.ReminderPreferences>(after)))}
                    else->error("Unknown preference: $key")
                }
                p[commandReceipts]=receipts+effectId
            }
        }
    }
    suspend fun backup():com.yohaku.expensetracker.data.backup.BackupPreferences {
        val p=storage.data.first()
        return com.yohaku.expensetracker.data.backup.BackupPreferences(
            p[automaticRates]?:true,
            p[rateCache]?.let{json.decodeFromString<ReferenceRateCache>(it)}?:ReferenceRateCache(),
            p[reminderSettingsKey]?.let{json.decodeFromString(it)}?:emptyMap(),
            p[reminderDeliveryKey]?.let{json.decodeFromString(it)}?:com.yohaku.expensetracker.domain.reminders.ReminderDeliveryState(),
            p[locationBooksKey]?:emptySet(),p[active],p[setup]?.let{json.decodeFromString<SetupDraft>(it)},p[photoOriginalKey]?:false,p[commandReceipts]?:emptySet(),hapticsEnabled=p[hapticsKey]?:true,
            scanAutoCapture=p[scanAutoCaptureKey]?:false,scanAutoProcess=p[scanAutoProcessKey]?:true,statementWaits=waits(p)
        )
    }
    /** What is true of this phone rather than of the books is kept from [device]; a backup never carries it. */
    suspend fun restoreBackup(value:com.yohaku.expensetracker.data.backup.BackupPreferences,device:AppPreferences=this) {
        value.validate()
        val local=device.storage.data.first()
        storage.edit { p ->
            p.clear()
            local[lifePinsKey]?.let{p[lifePinsKey]=it}
            local[scanZoom2xKey]?.let{p[scanZoom2xKey]=it}
            local[lastBackupExportKey]?.let{p[lastBackupExportKey]=it}
            p[commandReceipts]=value.commandEffectReceipts
            p[automaticRates]=value.automaticReferenceRates
            p[photoOriginalKey]=value.photoSaveOriginal
            p[hapticsKey]=value.hapticsEnabled
            p[scanAutoCaptureKey]=value.scanAutoCapture
            p[scanAutoProcessKey]=value.scanAutoProcess
            p[waitsKey]=json.encodeToString(value.statementWaits)
            p[rateCache]=json.encodeToString(value.referenceRates)
            p[reminderSettingsKey]=json.encodeToString(value.reminderSettings)
            p[reminderDeliveryKey]=json.encodeToString(value.reminderDelivery)
            p[locationBooksKey]=value.foregroundLocationBooks
            value.activeBook?.let{p[active]=it}
            value.setupDraft?.let{p[setup]=json.encodeToString(it)}
            // Alarm times are device-local derived state and are rebuilt after process restart.
        }
    }
}

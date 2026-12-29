package com.yohaku.expensetracker
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import com.yohaku.expensetracker.data.repository.*
class YohakuApplication:android.app.Application() {
    val repository by lazy { LedgerRepository(com.yohaku.expensetracker.data.backup.openYohakuDatabase(this),mediaRoot=java.io.File(filesDir,"attachments"),
        travelCopies=com.yohaku.expensetracker.data.travel.TravelCopies(cacheDir)) }
    val travel by lazy { com.yohaku.expensetracker.data.travel.TravelRepository(repository) }
    val cloud by lazy { com.yohaku.expensetracker.data.cloud.CloudRepository(this,repository) }
    private val applicationScope=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()+kotlinx.coroutines.Dispatchers.IO)
    val journey by lazy { com.yohaku.expensetracker.platform.JourneyCoordinator(this) }
    val reminders by lazy { com.yohaku.expensetracker.platform.ReminderCoordinator(this) }
    val desktop by lazy { com.yohaku.expensetracker.platform.desktop.DesktopCoordinator(this) }
    override fun onCreate() {
        super.onCreate()
        if(getProcessName()!=packageName)return
        org.maplibre.android.MapLibre.getInstance(this)
        val version=packageManager.getPackageInfo(packageName,0).versionName
        org.maplibre.android.module.http.HttpRequestUtil.setOkHttpClient(okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder()
                .header("User-Agent","Yohaku/$version (Android; com.yohaku.expensetracker)").build()) }.build())
        com.yohaku.expensetracker.data.backup.RestoreFiles.recoverOnStartup(this)
        // The default ContentProvider initializer runs BEFORE Application.onCreate. Delay it so no
        // surviving worker can open Room while an interrupted restore is being rolled back.
        androidx.work.WorkManager.initialize(this,androidx.work.Configuration.Builder().build())
        reminders.start()
        journey.start()
        desktop.start()
        com.yohaku.expensetracker.platform.LocalMaintenanceWorker.schedule(this)
        com.yohaku.expensetracker.receipt.scan.ScannerWarmupWorker.schedule(this)
        applicationScope.launch { com.yohaku.expensetracker.receipt.scan.ScanTemporaryFiles.cleanExpired(cacheDir) }
        applicationScope.launch { try { cloud.resumePending() } catch(e:Exception) { android.util.Log.e("YohakuCloud","Cloud resume skipped",e) } }
    }
    override fun onConfigurationChanged(config:android.content.res.Configuration) {
        super.onConfigurationChanged(config)
        if(getProcessName()==packageName)desktop.requestRefresh()
    }
    suspend fun stopForRestore() {
        applicationScope.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin()
        journey.stop()
        reminders.stopForRestore()
        desktop.stopForRestore()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            // RestoreActivity stops this process before replacing files. Pending jobs
            // keep their generation so a rollback can resume them without losing unrelated work.
            repository.db.close()
        }
    }
    val preferences by lazy { AppPreferences(this) }
}

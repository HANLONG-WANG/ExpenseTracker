package com.yohaku.expensetracker
import android.os.Bundle
import androidx.activity.viewModels
import com.yohaku.expensetracker.platform.target
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import android.graphics.Color
import com.yohaku.expensetracker.ui.features.*
class MainActivity:ComponentActivity() {
    private val model by viewModels<AppViewModel> { AppViewModel.factory(application as YohakuApplication) }
    private val desktopTarget=kotlinx.coroutines.flow.MutableStateFlow<com.yohaku.expensetracker.platform.desktop.DesktopTarget?>(null)
    private val reminderBook=kotlinx.coroutines.flow.MutableStateFlow<Pair<String,String?>?>(null)
    override fun onNewIntent(intent:android.content.Intent) {super.onNewIntent(intent);if(intent.action!=com.yohaku.expensetracker.platform.JOURNEY_OPEN)setIntent(intent);readReminderIntent(intent);model.inbox.receive(this,intent)}
    private fun readReminderIntent(intent:android.content.Intent) {
        target(intent)?.let{model.journeyTarget.value=it}
        com.yohaku.expensetracker.platform.desktop.DesktopIntent.consume(intent)?.let{desktopTarget.value=it}
        if(intent.action==com.yohaku.expensetracker.platform.ReminderCoordinator.ACTION_OPEN) {
            intent.getStringExtra(com.yohaku.expensetracker.platform.ReminderCoordinator.EXTRA_BOOK)?.let { book ->
                reminderBook.value=book to intent.getStringExtra(com.yohaku.expensetracker.platform.ReminderCoordinator.EXTRA_ITEM)
            }
            intent.removeExtra(com.yohaku.expensetracker.platform.ReminderCoordinator.EXTRA_BOOK)
            intent.removeExtra(com.yohaku.expensetracker.platform.ReminderCoordinator.EXTRA_ITEM)
        }
    }
    override fun onResume() {
        super.onResume()
        (application as YohakuApplication).desktop.requestRefresh()
        (application as YohakuApplication).journey.refresh()
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null)readReminderIntent(intent)
        if(com.yohaku.expensetracker.data.backup.RestoreFiles.layout(this).journal.exists())
            model.error.value="恢复已完成，旧文件清理未完成，请重启应用重试 / 復元済みです。古いファイルの削除はアプリの再起動で再試行します"
        model.inbox.restore(this)
        if(savedInstanceState==null && intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY==0)model.inbox.receive(this,intent)
        enablePaperSystemBars()
        val resultFile=java.io.File(noBackupFilesDir,"backup-result.txt")
        val resultText=resultFile.takeIf{it.exists()}?.readText()
        resultFile.delete()
        setContent {val vm=model
            val desktop=desktopTarget.collectAsState().value
            LaunchedEffect(desktop){desktop?.let{vm.openDesktopBook(it);desktopTarget.value=null}}
            val target=reminderBook.collectAsState().value
            androidx.compose.runtime.LaunchedEffect(target){target?.let{vm.openReminderBook(it.first,it.second);reminderBook.value=null}}
            var backupResult by rememberSaveable {mutableStateOf(resultText)}
            ReceiptCameraHost(vm){NativeApp(vm,backupResult,{backupResult=null})}
        }
    }
}

internal fun ComponentActivity.enablePaperSystemBars() {
    // All three app designs use light paper backgrounds, independently of system night mode.
    enableEdgeToEdge(
        statusBarStyle=SystemBarStyle.light(Color.TRANSPARENT,Color.TRANSPARENT),
        navigationBarStyle=SystemBarStyle.light(Color.TRANSPARENT,Color.TRANSPARENT)
    )
}

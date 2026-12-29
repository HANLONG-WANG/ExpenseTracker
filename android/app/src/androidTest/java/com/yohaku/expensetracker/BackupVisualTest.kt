package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.backup.*
import com.yohaku.expensetracker.ui.components.LocalPageBack
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Device-run visual evidence for the actual shared native components, never an HTML approximation. */
class BackupVisualTest {
    @get:Rule val ui=createComposeRule()
    @Test fun capturePageAndConfirmationInSixAppearances() {
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        var theme by mutableStateOf("magazine")
        var language by mutableStateOf("zh")
        var state by mutableStateOf(BackupUiState())
        var failure by mutableStateOf<String?>(null)
        val manifest=BackupManifest(format="yohaku.backup",formatVersion=1,versionName="0.5.0",versionCode=5,schemaVersion=29,createdAt="2026-10-26T03:30:00Z",
            books=listOf(BackupBook("daily","日常生活 / 毎日の暮らし",156),BackupBook("travel","京都旅行",28)),attachmentCount=24,attachmentBytes=12345678,entries=emptyList())
        ui.setContent {
            YohakuTheme(theme,language) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(22.dp).testTag("backup-page"),verticalArrangement=Arrangement.spacedBy(15.dp)) {
                    CompositionLocalProvider(LocalPageBack provides {}){
                        BackupContent(state,onExport={
                            state=state.beforeExport().copy(error="无法写入文件 / ファイルを書き込めません",errorDetail="ENOSPC")
                        },onOpen={state=BackupUiState(review=File("preview") to manifest)},onDismiss={state=BackupUiState()},
                            onRestore={error("The visual preview must never perform a restore")},onSkip={state=state.skipExport()})
                        failure?.let{RestoreFailureSheet(it){failure=null}}
                    }
                }
            }
        }
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val output=InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let{File(it)}?:context.getExternalFilesDir(null)
        val directory=File(output,"backup-visual").apply{mkdirs()}
        fun capture(tag:String,name:String) {
            if (!visualEnabled()) return
            ui.onNodeWithTag(tag).captureToImage().asAndroidBitmap().let{bitmap->
                File(directory,name).outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
                bitmap.recycle()
            }
        }
        for((t,l) in testLooks(this@BackupVisualTest)) {
            ui.runOnIdle{theme=t;language=l;state=BackupUiState();failure=null}
            ui.onNodeWithTag("backup-export").performScrollTo().assertIsDisplayed()
            capture("backup-page","$t-$l-page.png")
            ui.onNodeWithTag("backup-open").performScrollTo().performClick()
            ui.onNodeWithTag("backup-confirm").performScrollTo().assertIsDisplayed()
            capture("theme-sheet","$t-$l-confirmation.png")
            ui.onNodeWithTag("backup-export-first").performScrollTo().performClick()
            ui.onNodeWithTag("backup-confirm").assertDoesNotExist()
            ui.onNodeWithTag("backup-error").performScrollTo().assertIsDisplayed()
            capture("theme-sheet","$t-$l-export-failed.png")
            ui.onNodeWithTag("backup-skip-export").performScrollTo().performClick()
            ui.onNodeWithTag("backup-confirm").performScrollTo().assertIsDisplayed()
            ui.runOnIdle{state=BackupUiState();failure=RestoreFailure.result(java.io.IOException("ENOSPC: /storage/备份"))}
            ui.onNodeWithTag("restore-failure").assertTextContains(if(l=="ja")"空き容量" else "剩余空间",substring=true)
            ui.onNodeWithText("ENOSPC",substring=true).assertDoesNotExist()
            capture("theme-sheet","$t-$l-restore-failed.png")
            ui.onNodeWithTag("restore-error-detail").performClick()
            ui.onNodeWithTag("restore-error-text").assertTextContains("ENOSPC",substring=true)
        }
    }
}

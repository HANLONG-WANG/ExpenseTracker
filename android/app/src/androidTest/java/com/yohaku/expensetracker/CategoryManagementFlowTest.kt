package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CategoryManagementFlowTest {
    @get:Rule val ui=createComposeRule()
    private fun tap(tag:String) {
        ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
        val node=ui.onNodeWithTag(tag).performScrollTo();ui.waitForIdle()
        if(ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().isNotEmpty()) {
            val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            val top=node.getUnclippedBoundsInRoot().top.value
            val header=ui.onNodeWithTag("sheet-header").getUnclippedBoundsInRoot().bottom.value
            if(top<header+8)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-(header+8-top)*density)}
        }
        ui.waitForIdle();node.performClick();ui.waitForIdle()
    }
    private fun shot(name:String) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.waitForIdle(350,5000)
        val context=instrumentation.targetContext
        val file=File(context.getExternalFilesDir(null),"phase-e-category-management/$name.png");file.parentFile!!.mkdirs();writeManagementVisualBounds(ui,file)
        val image=instrumentation.uiAutomation.takeScreenshot()
        file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }
    private fun pageShot(name:String,focus:String) {
        if (!visualEnabled()) return
        // Bring the expanded shelf above the bottom navigation before capturing.
        ui.onNodeWithTag(focus).performScrollTo();ui.onRoot().performTouchInput{swipeUp(startY=centerY,endY=centerY-height*.25f,durationMillis=900)}
        ui.waitForIdle()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.waitForIdle(350,5000)
        val file=File(instrumentation.targetContext.getExternalFilesDir(null),"phase-e-category-management/$name.png");file.parentFile!!.mkdirs()
        val image=instrumentation.uiAutomation.takeScreenshot()
        file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }
    @Test fun archiveRestoreMoveAndMergeAcrossAppearances()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(context.cacheDir,"category-ui-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val repo=LedgerRepository(db);val vm=AppViewModel(repo,prefs, testReferenceRates(prefs,repo.clock))
        fun current()=(vm.state.value as? AppState.Ready)?.snapshot
        try {
            ui.setContent{NativeApp(vm)}
            for((theme,language) in testLooks(this@CategoryManagementFlowTest)) {
                fun label(zh:String,ja:String)=if(language=="ja")ja else zh
                val b=repo.createBook("生活 / 暮らし",Currency.JPY,theme,language)
                repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
                val a=repo.saveAccount(b,"現金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val parent=repo.saveCategory(b,"食事",EntryKind.EXPENSE,null)
                val child=repo.saveCategory(b,"コーヒー",EntryKind.EXPENSE,parent)
                val target=repo.saveCategory(b,"日常",EntryKind.EXPENSE,null)
                repo.saveEntry(b,EntryDraft(accountId=a,categoryId=child,amount="500",date="2026-10-16"))
                repo.dao.putBudget(BudgetEntity(b,"2026-10",child,child,1000))
                prefs.select(b);ui.waitUntil(10000){current()?.book?.id==b}
                ui.runOnIdle{vm.navigate("categories")}
                tap("category-manage-parent-$parent");tap("category-archive")
                ui.waitUntil(10000){current()?.categories?.firstOrNull{it.id==parent}?.active==false&&!vm.busy.value}
                tap("category-archive-toggle-EXPENSE");ui.onNodeWithTag("category-archived-child-$child").assertExists();pageShot("$theme-$language-archive-group","category-archived-child-$child")
                tap("category-restore-$parent")
                ui.waitUntil(10000){current()?.categoryEnabled(child)==true&&!vm.busy.value}
                tap("category-manage-child-$child");tap("category-archive")
                ui.waitUntil(10000){current()?.categories?.firstOrNull{it.id==child}?.active==false&&!vm.busy.value}
                ui.onAllNodesWithTag("category-manage-child-$child").assertCountEquals(0)
                // Archiving is applied at once, so its message can take it back.
                ui.onNodeWithTag("toast-undo").performClick()
                ui.waitUntil(10000){current()?.categoryEnabled(child)==true&&!vm.busy.value}
                tap("category-manage-child-$child");tap("category-archive")
                ui.waitUntil(10000){current()?.categories?.firstOrNull{it.id==child}?.active==false&&!vm.busy.value}
                tap("category-archive-toggle-EXPENSE");pageShot("$theme-$language-archive-shelf","category-restore-$child")
                tap("category-restore-$child")
                ui.waitUntil(10000){current()?.categoryEnabled(child)==true&&!vm.busy.value}
                fun pick(field:String,option:String="日常"){tap("select-trigger-"+field);ui.onNode(hasText(option) and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role,androidx.compose.ui.semantics.Role.RadioButton)).performClick()}
                // Its budget moves along with it, so this move shows the change first.
                tap("category-manage-child-$child");pick(label("分类层级","階層"));tap("category-editor-save")
                ui.waitUntil(10000){ui.onAllNodesWithTag("confirm-category-operation").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("category-operation-consequence").assert(hasText("「食事」 → 「日常」",substring=true))
                ui.onNodeWithText("2026-10 · 食事 / コーヒー").assertDoesNotExist()
                shot("$theme-$language-reparent");tap("confirm-category-operation")
                ui.waitUntil(10000){current()?.categories?.firstOrNull{it.id==child}?.parentId==target&&!vm.busy.value}
                tap("category-manage-child-$child");tap("category-delete");pick(label("记录移到","記録の移動先"))
                tap("select-trigger-"+label("原有预算","元の予算"));ui.onNodeWithText(label("并入目标预算","移動先に合算")).performClick()
                tap("category-operation-preview")
                ui.waitUntil(10000){ui.onAllNodesWithTag("category-operation-consequence").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("category-operation-consequence").assert(hasText(label("不可撤销","元に戻せません"),substring=true))
                shot("$theme-$language-merge");tap("confirm-category-operation")
                ui.waitUntil(10000){current()?.categories?.none{it.id==child}==true&&!vm.busy.value}
                assertEquals(target,current()!!.events.single().categoryId);assertEquals(1000L,current()!!.budgetLimit("2026-10",target));assertNull(vm.error.value)
                // A new reference while the empty-group confirmation is open must lead to target selection.
                val archived=repo.saveCategory(b,"お茶",EntryKind.EXPENSE,parent)
                assertTrue(repo.commitCategoryOperation(repo.previewCategoryOperation(b,archived,CategoryOperation.ARCHIVE)))
                tap("category-manage-parent-$parent");tap("category-delete")
                ui.waitUntil(10000){ui.onAllNodesWithTag("confirm-category-operation").fetchSemanticsNodes().isNotEmpty()}
                repo.saveEntry(b,EntryDraft(accountId=a,categoryId=parent,amount="250",date="2026-10-16"))
                tap("confirm-category-operation")
                pick(label("记录移到","記録の移動先"))
                ui.onNodeWithTag("confirm-category-operation").assertDoesNotExist()
                tap("category-operation-preview")
                ui.waitUntil(10000){ui.onAllNodesWithTag("category-operation-consequence").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("category-operation-consequence").assert(hasText(label(
                    "「食事」和 1 个子分类（含 1 个已归档）将被永久删除",
                    "「食事」と子カテゴリ 1 件（うち 1 件はアーカイブ済み）を完全に削除"),substring=true))
                shot("$theme-$language-merge-group");tap("confirm-category-operation")
                ui.waitUntil(10000){current()?.categories?.none{it.id==parent||it.id==archived}==true&&!vm.busy.value}
                // With nowhere left to move the records, deleting says so and offers a way on.
                tap("category-manage-parent-$target");tap("category-delete");ui.waitUntil(10000){ui.onAllNodesWithTag("category-operation-blocked").fetchSemanticsNodes().isNotEmpty()}
                shot("$theme-$language-delete-blocked");tap("category-operation-create")
                // Leaving the new category unsaved comes back to the same explanation.
                ui.onNodeWithTag("category-name").assertExists();tap("sheet-close")
                ui.waitUntil(10000){ui.onAllNodesWithTag("category-operation-blocked").fetchSemanticsNodes().isNotEmpty()}
                assertEquals(listOf(target),current()!!.categories.map{it.id});tap("category-operation-create")
                ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("category-name"))).performTextInput("外出");tap("category-editor-save")
                // Saving it returns to the deletion, which can now go on.
                val destination=label("记录移到","記録の移動先")
                ui.waitUntil(10000){ui.onAllNodesWithTag("select-trigger-$destination").fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
                val created=current()!!.categories.single{it.id!=target}
                assertEquals("外出",created.name);pick(destination,"外出");tap("category-operation-preview")
                ui.waitUntil(10000){ui.onAllNodesWithTag("category-operation-consequence").fetchSemanticsNodes().isNotEmpty()}
                // Closing the consequence only steps back; nothing has moved yet.
                tap("sheet-close");ui.waitUntil(10000){ui.onAllNodesWithTag("category-operation-preview").fetchSemanticsNodes().isNotEmpty()}
                assertEquals(listOf(target,target),current()!!.events.map{it.categoryId})
                tap("category-operation-preview");ui.waitUntil(10000){ui.onAllNodesWithTag("category-operation-consequence").fetchSemanticsNodes().isNotEmpty()};tap("confirm-category-operation")
                ui.waitUntil(10000){current()?.categories?.none{it.id==target}==true&&!vm.busy.value}
                assertEquals(listOf(created.id,created.id),current()!!.events.map{it.categoryId});assertNull(vm.error.value)
            }
        }finally{vm.viewModelScope.cancel();scope.cancel();db.close();path.delete()}
    }
}

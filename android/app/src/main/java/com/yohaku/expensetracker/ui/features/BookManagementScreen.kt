package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.flow.first
import java.time.Instant

@Composable internal fun BookManagementScreen(overviews:List<BookOverview>,current:String?,vm:AppViewModel,onCreate:()->Unit,onEdit:(String)->Unit) {
    var trash by rememberSaveable{mutableStateOf(overviews.none{it.book.deletedAt==null})}
    var emptyReview by remember{mutableStateOf<List<BookLifecycleReview>?>(null)}
    var emptyChanged by remember{mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val t=LocalYohaku.current
    val shown=overviews.filter{(it.book.deletedAt!=null)==trash}
    YPageHeader(pageName("book-management"),action=if(trash&&shown.isNotEmpty())({YLink(word("清空","空にする"),{if(!busy)vm.execute{emptyReview=vm.repository.previewEmptyBookTrash();emptyChanged=false}},Modifier.testTag("empty-book-trash"),danger=true)})else null)
    YTabs(listOf("books" to word("账本","帳簿"),"trash" to word("回收站","ごみ箱")),if(trash)"trash"else"books",{trash=it=="trash"})
    val createLabel=word("新建账本","帳簿を作成")
    if(shown.isEmpty()){
        if(trash)YEmpty(word("回收站是空的","ごみ箱は空です"))
        else YEmpty(word("还没有账本","帳簿はまだありません"),onCreate,createLabel,actionTag="book-management-create")
    }
    for(row in shown) {
        val book=row.book
        ThemeAuditPanel(book.name,Modifier.testTag("managed-book-${book.id}"),
            status=when{book.archived->word("已归档","アーカイブ済み");book.id==current->word("使用中","使用中");else->null},
            info=if(book.archived&&!trash)word("平时切换账本时不显示，资料都在，未完成的付款照常提醒。","普段の切替には表示されません。情報は残り、未完了の支払いは通知されます。")else null) {
            YText(word("${row.accountCount} 个账户 · ${row.recordCount} 条记录","${row.accountCount} 口座・${row.recordCount} 件の記録"),t.type.body,color=t.muted)
            if(book.deletedAt!=null) {
                val left=java.time.Duration.between(vm.repository.clock.instant(),Instant.ofEpochMilli(book.deletedAt).plus(recoveryDuration))
                val available=!left.isNegative&&!left.isZero
                YText(if(available)daysLeftText(left)else word("已过期，等待清理","期限切れ・削除待ち"),t.type.body,Modifier.testTag("book-expiry-${book.id}"),color=t.warm)
                Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    if(available)YButton(word("恢复","復元"),{vm.previewBookOperation(book.id,BookOperation.RESTORE)},Modifier.testTag("book-restore-${book.id}"),enabled=!busy)
                    Spacer(Modifier.weight(1f))
                    YMenuButton(word("${book.name}的更多操作","${book.name}のその他の操作"),listOf(
                        YMenuItem(word("永久删除","完全に削除"),"book-purge-${book.id}",danger=true,enabled=!busy){vm.previewBookOperation(book.id,BookOperation.PURGE)}
                    ),Modifier.testTag("book-menu-${book.id}"))
                }
            }else Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                if(book.id!=current)YLink(word("打开","開く"),{vm.selectBook(book.id)},Modifier.testTag("book-open-${book.id}"),arrow=true)
                Spacer(Modifier.weight(1f))
                YMenuButton(word("${book.name}的更多操作","${book.name}のその他の操作"),listOf(
                    YMenuItem(word("账本资料","帳簿情報"),"book-info-${book.id}"){onEdit(book.id)},
                    YMenuItem(if(book.archived)word("取消归档","アーカイブを解除")else word("归档","アーカイブ"),"book-archive-${book.id}",enabled=!busy){vm.previewBookOperation(book.id,if(book.archived)BookOperation.UNARCHIVE else BookOperation.ARCHIVE)},
                    YMenuItem(word("移至回收站","ごみ箱へ移動"),"book-trash-${book.id}",danger=true,enabled=!busy){vm.previewBookOperation(book.id,BookOperation.TRASH)}),Modifier.testTag("book-menu-${book.id}"))
            }
        }
    }
    if(!trash&&shown.isNotEmpty())YButton(createLabel,onCreate,Modifier.testTag("book-management-create"),primary=true)
    emptyReview?.let{reviews->YSheet(word("清空账本回收站","帳簿のごみ箱を空にする"),{if(!busy)emptyReview=null},danger=true) {
        YText(word("这些账本及全部资料、文件将永久删除，无法恢复。","次の帳簿と全情報・ファイルを完全に削除し、復元できません。"),t.type.body+1,color=t.danger)
        if(emptyChanged)YText(word("回收站已变化，请重新确认。","ごみ箱が変わりました。再確認してください。"),t.type.body,color=t.warm)
        reviews.forEach{YText(it.scope.book.name,15);BookScopeFacts(it.scope)}
        YButton(word("永久删除 ${reviews.size} 本","${reviews.size} 冊を完全に削除"),{vm.execute {
            if(vm.repository.commitEmptyBookTrash(reviews)) {
                vm.haptic(Haptic.Removed);emptyReview=null;vm.repository.collectUnusedMedia();vm.preferences.pruneBookPreferences(vm.repository.books.first().map{it.id}.toSet());vm.reminders?.rebuildSafely(false)
            }else {emptyReview=vm.repository.previewEmptyBookTrash();emptyChanged=true;vm.haptic(Haptic.Warning)}
        }},Modifier.testTag("confirm-empty-book-trash"),primary=true,enabled=!busy,danger=true)
        YButton(word("取消","キャンセル"),{emptyReview=null},Modifier.fillMaxWidth(),enabled=!busy)
    }}
}

/** Whole days, rounded up: something deletable tomorrow still says one day. */
@Composable internal fun daysLeftText(left:java.time.Duration):String {
    val days=(left.toMillis()+86_399_999)/86_400_000
    return word("还剩 $days 天","残り $days 日")
}

@Composable private fun BookScopeFacts(scope:BookScope) {
    RecordFacts(listOf(word("账户","口座") to scope.accounts.toString(),word("记录（含回收站）","記録（ごみ箱を含む）") to scope.records.toString(),
        word("附件与小票","添付・レシート") to scope.files.toString(),word("还款计划","返済プラン") to scope.financialPlans.toString(),word("官方明细","公式明細") to scope.statements.toString())+
        listOfNotNull(scope.trips.takeIf{it>0}?.let{word("旅行","旅行") to it.toString()},
            scope.places.takeIf{it>0}?.let{word("地点","場所") to it.toString()},
            scope.travelAssets.takeIf{it>0}?.let{word("旅行资料","旅の資料") to it.toString()}),audit=true)
}
@Composable internal fun BookOperationConfirmation(vm:AppViewModel) {
    val review by vm.bookOperationReview.collectAsStateWithLifecycle()
    val refreshed by vm.bookOperationRefreshed.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    review?.let{value->
        val t=LocalYohaku.current
        val label=when(value.operation) {
            BookOperation.ARCHIVE->word("归档","アーカイブ")
            BookOperation.UNARCHIVE->word("取消归档","アーカイブを解除")
            BookOperation.TRASH->word("移至回收站","ごみ箱へ移動")
            BookOperation.RESTORE->word("恢复","復元")
            BookOperation.PURGE->word("永久删除","完全に削除")
        }
        val danger=value.operation==BookOperation.PURGE||value.operation==BookOperation.TRASH
        YSheet(label+"「"+value.scope.book.name+"」",{if(!busy)vm.bookOperationReview.value=null},danger=danger) {
            if(refreshed)YText(word("资料已变化，请重新确认。","情報が変わりました。再確認してください。"),t.type.body,color=t.warm)
            YText(when(value.operation) {
                BookOperation.ARCHIVE->word("平时切换账本时不再显示。资料、欠款和提醒都保留。","普段の切替に表示しません。情報・借入・通知は残ります。")
                BookOperation.UNARCHIVE->word("重新出现在账本列表里，资料不变。","帳簿の一覧に戻します。情報は変わりません。")
                BookOperation.TRASH->word("整本不再显示，并取消本账本通知。30 天内可恢复，到期永久删除。","帳簿全体を非表示にし、この帳簿の通知を取り消します。30日以内は復元でき、期限後は完全に削除します。")
                BookOperation.RESTORE->if(value.scope.book.archived)word("恢复全部资料和未完成提醒，仍保持归档。","全情報と未完了の通知を戻します。アーカイブ状態のままです。")else word("恢复全部资料和未完成提醒。","全情報と未完了の通知を戻します。")
                BookOperation.PURGE->word("全部账务、计划、官方明细与附件将永久删除，无法撤销。","全記録・プラン・公式明細・添付を完全に削除し、元に戻せません。")
            },t.type.body+1,color=if(danger)t.danger else t.ink)
            BookScopeFacts(value.scope)
            YButton(label,vm::commitBookOperation,Modifier.testTag("confirm-book-operation"),primary=true,enabled=!busy,danger=danger)
            YButton(word("取消","キャンセル"),{vm.bookOperationReview.value=null},Modifier.fillMaxWidth(),enabled=!busy)
        }
    }
}

/** Retained books remain reachable even when there is no ordinary book left to display. */
@Composable internal fun BookLibrary(ready:AppState.Ready,vm:AppViewModel) {
    var creating by rememberSaveable{mutableStateOf(false)}
    var editing by rememberSaveable{mutableStateOf<String?>(null)}
    val fallback=ready.books.firstOrNull{it.deletedAt==null}?:ready.books.first()
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).testTag("book-library")) {
        YAppHeader(null,{},{},showActions=false)
        Column(Modifier.padding(pageContentPadding()).padding(bottom=28.dp),verticalArrangement=Arrangement.spacedBy(15.dp)) {
            BookManagementScreen(ready.overviews,null,vm,{creating=true},{editing=it})
            YButton(word("从备份恢复","バックアップから復元"),{vm.navigate("backup")},Modifier.fillMaxWidth())
        }
    }
    if(creating)BookEditor(null,fallback,vm,{creating=false})
    ready.overviews.firstOrNull{it.book.id==editing}?.let{BookEditor(it.book,fallback,vm,{editing=null},hasRecords=it.hasPlanningOrRecords,monthlyBudgetMinor=it.monthlyBudgetMinor)}
}
internal val BookOverview.hasPlanningOrRecords get()=recordCount>0||planningCount>0

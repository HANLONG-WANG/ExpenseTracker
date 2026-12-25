package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.*

@Composable internal fun ReceiptsScreen(s:BookSnapshot,vm:AppViewModel,onRecord:(EventEntity)->Unit,onEntry:()->Unit) {
    YPageHeader(pageName("receipts"),info=word("商品明细由云端整理，结果回来后在本机预览并保存。图片只在你上传时离开本机。","商品明細はクラウドで整理し、結果を端末で確認して保存します。画像は送信したときだけ端末の外へ出ます。"))
    val haptics=LocalHaptics.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    var tab by rememberSaveable(s.book.id){mutableStateOf("UNSORTED")}
    var selected by rememberSaveable(s.book.id){mutableStateOf(listOf<String>())}
    var imagePreview by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    val exports by remember(s.book.id){vm.repository.db.fileWorkflowDao().exports(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val exportedReceiptIds=remember(exports,s.receipts,s.events) { exports.flatMap { FileProtocols.receiptBundle(it.manifestJson).records }.filter { record->
        s.receipts.any{it.id==record.receipt_id&&it.revision==record.receipt_revision}&&s.visibleEvents.any{it.id==record.record_id&&it.revision==record.record_revision}
    }.map{it.receipt_id}.toSet() }
    val documents by remember(s.book.id){vm.repository.db.fileWorkflowDao().items(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val incompleteIds=remember(documents){documents.filterNot{FileProtocols.json.decodeFromString<ReceiptItemsRecord>(it.recordJson).detailsComplete}.map{it.receiptId}.toSet()}
    val available=s.receipts.filter{r->s.visibleEvents.any{it.id==r.eventId}&&s.receiptImages.any{it.receiptId==r.id&&it.revision==r.revision}}
    val pending=available.filter{it.status!="SORTED"}.map{it.id}
    ReceiptInboxTabs(tab,pending.size){tab=it}
    val records=available.filter{tab=="ALL"||it.status==tab}
    if(records.isEmpty())YEmpty(if(tab=="UNSORTED"&&available.isNotEmpty())word("没有待整理的小票","未整理のレシートはありません")else word("没有小票","レシートはありません"),if(available.isEmpty())onEntry else null,word("记一笔","記録する"))
    records.forEachIndexed{index,receipt->
        val event=s.visibleEvents.first{it.id==receipt.eventId}
        val images=s.entryReceiptImages(event.id)
        ReceiptInboxCard(receipt.id,index,event.merchant.ifBlank{word("这张小票","このレシート")},event.date+" · "+s.path(event.categoryId)+" · "+Money(Currency.valueOf(event.currency),event.amountMinor).display(),
            if(receipt.status=="SORTED")if(receipt.id in incompleteIds)word("已整理 · 明细待确认","整理済・明細要確認")else word("已整理","整理済み")else if(receipt.id in exportedReceiptIds)word("已交云端 · 待回填","クラウドへ送信済・取込待ち")else word("待整理","未整理"),receipt.status=="SORTED",{onRecord(event)},
            selected=receipt.id in selected,onSelect=if(receipt.status!="SORTED"&&!busy)({haptics.perform(Haptic.Select);selected=if(receipt.id in selected)selected-receipt.id else selected+receipt.id})else null) {
            images.forEachIndexed{imageIndex,file->ReceiptThumbnailFrame(file.id,imageIndex,{imagePreview=file.id}){MediaThumbnail(vm.repository,file,Modifier.fillMaxSize(),crop=true)}}
        }
    }
    if(tab!="SORTED"&&pending.isNotEmpty())CloudReceiptHandoff(s,vm,pending,selected.filter{it in pending},{haptics.perform(Haptic.Select);selected=it}){selected=emptyList();vm.navigate("cloud")}
    imagePreview?.let { id->s.files.find{it.id==id}?.let { file->MediaPreview(vm.repository,file,{imagePreview=null},s.receipts.find{r->s.entryReceiptImages(r.eventId).any{it.id==id}}?.let{r->s.entryReceiptImages(r.eventId)}?:listOf(file)) } }
}

/** Receipts leave as the same original-byte ZIP parts; registration happens only after the cloud confirms submission. */
@Composable private fun CloudReceiptHandoff(s:BookSnapshot,vm:AppViewModel,pending:List<String>,selected:List<String>,onSelect:(List<String>)->Unit,onQueued:()->Unit) {
    val cloud=vm.cloud?:return
    val busy by vm.busy.collectAsStateWithLifecycle()
    val ready=cloudReady(vm)
    var open by rememberSaveable(s.book.id){mutableStateOf(false)}
    var title by rememberSaveable(s.book.id){mutableStateOf("")}
    var note by rememberSaveable(s.book.id){mutableStateOf("")}
    val defaultTitle=word("${java.time.LocalDate.now()} 小票整理 · ${selected.size} 组","${java.time.LocalDate.now()} レシート整理・${selected.size} 組")
    PageDock("receipt-cloud-handoff") {
        if(ready)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
            val all=selected.size==pending.size
            YLink(if(all)word("取消全选","選択解除")else word("全选","全選択"),{onSelect(if(all)emptyList()else pending)},Modifier.testTag("receipt-select-all"),arrow=false)
            YButton(word("交给云端整理","クラウドで整理")+if(selected.isEmpty())"" else "（${selected.size}）",{title=defaultTitle;open=true},Modifier.weight(1f).testTag("receipt-cloud-upload"),primary=true,enabled=!busy&&selected.isNotEmpty())
        }else YButton(word("连接云端","クラウドに接続"),{vm.navigate("cloud")},Modifier.fillMaxWidth().testTag("receipt-cloud-connect"),primary=true)
    }
    if(open)YSheet(word("交给云端整理","クラウドで整理"),{if(!busy)open=false}) {
        YText(word("${selected.size} 组小票的图片会上传到你的云端。","レシート ${selected.size} 組の画像をあなたのクラウドへ送信します。"),LocalYohaku.current.type.body,Modifier.testTag("receipt-cloud-scope"))
        YField(word("任务名称","タスク名"),title,{title=it.take(150)},Modifier.testTag("receipt-cloud-title"),placeholder=defaultTitle)
        YField(word("补充说明（可选）","補足（任意）"),note,{note=it},Modifier.testTag("receipt-cloud-note"),multiline=true)
        YButton(word("上传","送信"),{vm.execute(onSuccess={vm.haptic(Haptic.Done);open=false;note="";onQueued()}){cloud.prepareReceiptTask(s.book.id,selected.toSet(),title.ifBlank{defaultTitle}.take(150),note)}},Modifier.testTag("receipt-cloud-confirm"),primary=true,enabled=!busy)
    }
}

/** Results of the cloud, compared with this book before anything is stored. */
@Composable internal fun ReceiptBackfillSheet(s:BookSnapshot,preview:ReceiptBackfillPreview,busy:Boolean,onClose:()->Unit,onSave:(Boolean,Boolean)->Unit) {
    val resultHaptic=LocalResultHaptic.current;val t=LocalYohaku.current
    var confirming by rememberSaveable(preview.file.bundle_id){mutableStateOf(false)}
    val stale=preview.targets.filter{it.staleExport};val replaced=preview.targets.filter{it.existingItemsRevision!=null}
    fun name(target:ReceiptBackfillTarget)=s.visibleEvents.firstOrNull{it.id==target.record.record_id}?.let{e->listOf(e.merchant,e.date,Money(Currency.valueOf(e.currency),e.amountMinor).display()).filter{it.isNotBlank()}.joinToString(" · ")}?:target.record.record_id
    val differs=preview.targets.any{it.totals.differenceFromOriginal?.signum()?.let{v->v!=0}==true||it.totals.differenceFromDeclared?.signum()?.let{v->v!=0}==true}
    LaunchedEffect(preview,confirming){if(confirming||differs)resultHaptic(Haptic.Warning)}
    if(confirming) {
        YSheet(if(replaced.isNotEmpty())word("覆盖已有商品明细","既存の商品明細を上書き")else word("记录在上传后有改动","送信後に記録が変わっています"),{if(!busy)confirming=false},danger=replaced.isNotEmpty()) {
            if(replaced.isNotEmpty()) {
                YText(word("以下记录现有的商品明细会被覆盖，不可撤销","次の記録の既存の商品明細を上書きします。元に戻せません"),t.type.section,color=t.danger,lineHeightMultiplier=1.5f)
                replaced.forEach{YText(name(it)+word("（${it.existingItemCount} 件商品）","（商品 ${it.existingItemCount} 件）"),t.type.body,Modifier.testTag("receipt-replaced-${it.record.receipt_id}"))}
            }
            if(stale.isNotEmpty()) {
                YText(word("以下记录或小票在上传后有改动，仍按这份结果保存？","次の記録かレシートは送信後に変わっています。この結果で保存しますか？"),t.type.body,color=t.warm)
                stale.forEach{YText(name(it),t.type.body)}
            }
            YButton(if(replaced.isNotEmpty())word("覆盖并保存","上書きして保存")else word("仍要保存","このまま保存"),{onSave(stale.isNotEmpty(),replaced.isNotEmpty())},Modifier.fillMaxWidth().testTag("receipt-confirm-replacement"),primary=true,enabled=!busy,danger=replaced.isNotEmpty())
        }
        return
    }
    YSheet(word("确认商品明细","商品明細を確認"),onClose) {
        preview.targets.forEach { target-> ReceiptPaper {
            val event=s.visibleEvents.firstOrNull{it.id==target.record.record_id}
            YText(event?.merchant?.ifBlank{null}?:event?.let{s.path(it.categoryId)}?:target.record.record_id,when(t.id){"journal"->23;"objects"->18;else->19})
            YText(event?.let{it.date+" · "+Money(Currency.valueOf(it.currency),it.amountMinor).display()}.orEmpty(),11,color=t.muted)
            if(target.existingItemsRevision!=null)YText(word("将覆盖现有 ${target.existingItemCount} 件商品","既存の商品 ${target.existingItemCount} 件を上書きします"),13,Modifier.testTag("receipt-will-replace"),color=t.warm)
            ReceiptItemRows(target.record,target.totals.knownItems,markUncertain=true)
            ReceiptTotalLines(target.record,target.totals)
            if(target.staleExport)YText(word("上传后这笔记账或小票有改动","送信後にこの記録かレシートが変わっています"),12,color=t.warm)
            if(target.addedImageIds.isNotEmpty())YText(word("另有 ${target.addedImageIds.size} 张图片未覆盖，保存后仍待整理","ほかに ${target.addedImageIds.size} 枚の未処理画像があり、保存後も未整理です"),12,color=t.warm)
        } }
        SheetDock{YButton(word("保存商品明细","商品明細を保存"),{if(stale.isNotEmpty()||replaced.isNotEmpty())confirming=true else onSave(false,false)},Modifier.fillMaxWidth().testTag("receipt-confirm-import"),primary=true,enabled=!busy)}
    }
}

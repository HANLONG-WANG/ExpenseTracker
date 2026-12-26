package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.FileProtocols
import com.yohaku.expensetracker.data.files.ReceiptItemsRecord
import com.yohaku.expensetracker.domain.model.EntryDraft
import kotlinx.serialization.encodeToString

/** Only the edited side belongs to the form. Resolve the selected side at preview time, before
 * a card purchase can swap the surviving event. Changing or clearing the selection leaves no files behind. */
internal fun BookSnapshot.transferMedia(d:EntryDraft):EntryDraft {
    val other=d.replacesEventId?:return d
    val edited=requireNotNull(d.id)
    val attachments=if(d.mediaInitialized)d.attachmentIds else entryAttachments(edited).map{it.id}
    val images=if(d.mediaInitialized)d.receiptFileIds else entryReceiptImages(edited).map{it.id}
    return d.copy(mediaInitialized=true,attachmentIds=(attachments+entryAttachments(other).map{it.id}).distinct(),
        receiptFileIds=(images+entryReceiptImages(other).map{it.id}).distinct())
}

/** The item documents live outside BookSnapshot. Compare them again before accepting the preview. */
internal suspend fun LedgerRepository.transferDocuments(change:PreparedLedgerChange):List<ReceiptItemDocumentEntity> {
    val other=change.replaced?:return emptyList()
    val book=change.event.bookId
    return listOf(change.event.id,other.id).mapNotNull{event->
        dao.receipt(book,event)?.let{db.fileWorkflowDao().itemsForReceipt(book,it.id)}
    }
}

internal fun List<ReceiptItemDocumentEntity>.combinedItems(images:List<String>):ReceiptItemsRecord? {
    if(isEmpty())return null
    val retained=images.toSet()
    val records=map{document->
        FileProtocols.json.decodeFromString<ReceiptItemsRecord>(document.recordJson).retainingImages(retained)
    }
    val first=records.first()
    val sources=records.flatMap{it.image_ids}.distinct()
    if(records.size==1)return first
    val second=records.last()
    val totals=records.mapNotNull{it.receipt_total}.distinctBy{it.toBigDecimal().stripTrailingZeros()}
    val items=(first.items+second.items).distinct()
    require(first.currency==second.currency&&totals.size<=1&&items.distinctBy{it.item_id}.size==items.size){
        "两张小票的币种、票面合计或同一商品明细不一致，请先核对小票或取消合并 / レシートの通貨・合計・同一商品の明細が異なります。内容を確認するか、まとめる操作を取り消してください"
    }
    return first.copy(image_ids=sources,items=items,adjustments=first.adjustments+second.adjustments,
        receipt_total=totals.singleOrNull(),complete=false,issues=(first.issues+second.issues).distinct())
}

/** Copy instead of moving so the retired record is intact until it is purged. */
internal suspend fun LedgerRepository.writeTransferItems(event:EventEntity,media:PreparedMedia,record:ReceiptItemsRecord) {
    val receipt=requireNotNull(dao.receipt(event.bookId,event.id))
    val previous=media.documents.find{it.receiptId==receipt.id}
    val linked=record.copy(record_id=event.id,receipt_id=receipt.id,record_revision=event.revision,receipt_revision=receipt.revision)
    db.fileWorkflowDao().putItems(ReceiptItemDocumentEntity(event.bookId,receipt.id,receipt.id,
        FileProtocols.json.encodeToString(linked),(previous?.revision?:0)+1,clock.millis()))
    val sorted=linked.image_ids.isNotEmpty()&&linked.image_ids.toSet()==media.receiptImages.toSet()
    dao.putReceipt(receipt.copy(status=if(sorted)"SORTED" else "UNSORTED"))
}

package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.reconcile.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.security.MessageDigest

private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
private fun canonical(element: JsonElement): String = when (element) {
    is JsonObject -> element.keys.sorted().joinToString(",", "{", "}") { JsonPrimitive(it).toString() + ":" + canonical(element.getValue(it)) }
    is JsonArray -> element.joinToString(",", "[", "]") { canonical(it) }
    else -> element.toString()
}
// Omitted extension facts must hash exactly like the old encodeDefaults=true projection.
private fun JsonObject.withEvidence(keys: Set<String>): JsonObject = JsonObject(mapNotNull { (key, value) ->
    if (key !in keys) return@mapNotNull key to value
    val fact = when (value) {
        is JsonObject -> value.withEvidence(value.keys).takeIf { it.isNotEmpty() }
        is JsonArray -> value.map { if (it is JsonObject) it.withEvidence(it.keys) else it }
            .takeIf { it.isNotEmpty() }?.let { JsonArray(if (key == "locations") it.sortedBy(::canonical) else it) }
        JsonNull -> null
        is JsonPrimitive -> value.takeUnless { it.isString && it.content.isBlank() }
    }
    fact?.let { key to it }
}.toMap())

/** Canonical row numbers represent both the purchase and which components cite it. */
internal fun statementFingerprint(file: StatementFile): String {
    val element = FileProtocols.json.encodeToJsonElement(file).jsonObject.withEvidence(setOf("opening_balance", "closing_balance"))
    val info = (element["statement_info"] as? JsonObject)?.withEvidence(setOf(
        "original_period", "period_from", "period_to", "closing_date", "scope", "status", "components_complete", "components", "locations"))
    val components = (info?.get("components") as? JsonArray).orEmpty().map { it.jsonObject }
    val linked = components.filter { "row_id" in it }.groupBy { it.getValue("row_id").jsonPrimitive.content }
    val rows = element.getValue("rows").jsonArray.associate { row ->
        val fields = row.jsonObject
        fields.getValue("row_id").jsonPrimitive.content to
            JsonObject(fields - "row_id").withEvidence(setOf("payment", "current_share", "balance_after", "locations"))
    }
    // Resolve ties between indistinguishable purchases by their associated component facts.
    val rowKeys = rows.mapValues { canonical(it.value) }
    val componentKeys = linked.mapValues { (_, items) ->
        val facts = items.map { JsonObject(it - "row_id") }.sortedBy(::canonical)
        canonical(JsonArray(facts))
    }
    val ordered = rows.entries.sortedWith(compareBy({ rowKeys.getValue(it.key) }, { componentKeys[it.key].orEmpty() }))
    val positions = ordered.mapIndexed { index, row -> row.key to JsonPrimitive(index) }.toMap()
    val projection = (element - "file_id").toMutableMap()
    projection["rows"] = JsonArray(ordered.map { it.value })
    if (info != null) projection["statement_info"] = if (components.isEmpty()) info else {
        val normalized = components.map { component ->
            val id = component["row_id"]?.jsonPrimitive?.content
            if (id == null) component else JsonObject(component + ("row_id" to positions.getValue(id)))
        }
        JsonObject(info + ("components" to JsonArray(normalized.sortedBy(::canonical))))
    }
    return sha256(canonical(JsonObject(projection)))
}

/** Use the normal bill validator before offering a confirmed, explicitly individual header. */
fun StatementFile.singleBillEvidence():Boolean {
    val head=statement_info?:return false
    if(head.amount_basis!=null&&head.amount_basis!="gross")return false
    if(head.scope!="single_installment"||head.status!="confirmed"||head.payment_date==null||head.total==null)return false
    if(listOfNotNull(head.total,head.principal,head.fees).any{it.currency!=account_currency})return false
    fun minor(m:FileMoney)=Money.parse(m.amount,Currency.valueOf(account_currency)).minor
    return try {
        validateKnownBill(KnownBillInput(head.payment_date,minor(head.total),head.principal?.let(::minor),head.fees?.let(::minor)))
        true
    }catch(_:IllegalArgumentException){false}catch(_:ArithmeticException){false}
}

data class StatementImportPreview(val file: StatementFile, val originalJson: String,
    val fingerprint: String, val duplicateBatchId: String?, val overlappingBatchIds: List<String>,
    val incoming: BigDecimal, val outgoing: BigDecimal, val replacedFile: StatementFile? = null) {
    private val unchangedRowIds: Set<String> = replacedFile?.let { previous ->
        val rows = file.rows.associateBy { it.row_id }
        previous.rows.filter { old ->
            val row = rows[old.row_id]
            row != null && row.date == old.date && row.direction == old.direction && row.summary == old.summary &&
                row.settlement.currency == old.settlement.currency &&
                row.settlement.amount.toBigDecimal().compareTo(old.settlement.amount.toBigDecimal()) == 0
        }.map { it.row_id }.toSet()
    }.orEmpty()

    internal fun invalidates(decision: StatementDecisionEntity) =
        decision.batchId == replacedFile?.file_id && decision.rowId !in unchangedRowIds

    internal fun projectedBatches(saved: List<StatementBatchEntity>, createdAt: Long): List<StatementBatchEntity> {
        if(duplicateBatchId!=null)return saved
        if(replacedFile==null)return if(saved.any { it.id==file.file_id || it.fingerprint==fingerprint })saved else saved+batch(createdAt)
        return saved.map { if(it.id==replacedFile.file_id)batch(createdAt,it) else it }
    }

    internal fun batch(createdAt: Long, previous: StatementBatchEntity? = null): StatementBatchEntity {
        val id = replacedFile?.file_id ?: file.file_id
        val json = if (id == file.file_id) originalJson else {
            val fields = FileProtocols.json.parseToJsonElement(originalJson).jsonObject
            JsonObject(fields + ("file_id" to JsonPrimitive(id))).toString()
        }
        val links=previous?.links()?.let{old->
            old.copy(components=old.components.takeIf{replacedFile?.statement_info?.components==file.statement_info?.components}.orEmpty(),
                openingRows=old.openingRows.filterKeys{it in unchangedRowIds},ignoredRows=old.ignoredRows.intersect(unchangedRowIds)).stored()
        }
        return StatementBatchEntity(file.book_id, id, file.account_id, fingerprint, json, createdAt, links)
    }
}

suspend fun LedgerRepository.importIdentifiers(bookId: String): ImportIdentifiers {
    val book = dao.book(bookId) ?: error("账本不存在 / 帳簿がありません")
    return ImportIdentifiers(book_id = bookId, book_name = book.name,
        accounts = dao.accounts(bookId).first().map { ImportAccountIdentifier(it.id, it.name, it.currency) })
}
suspend fun LedgerRepository.previewStatement(bookId: String, originalJson: String,
    task: FileProtocols.StatementTask? = null, targetBatchId: String? = null): StatementImportPreview {
    val file = FileProtocols.statement(originalJson, task)
    require(file.book_id == bookId) { "账本不一致 / 帳簿が一致しません" }
    val account = dao.account(bookId, file.account_id) ?: error("账户不存在 / 口座がありません")
    require(account.currency == file.account_currency) { "账户币种不一致 / 口座通貨が一致しません" }
    return statementImportPreview(file, originalJson, db.fileWorkflowDao().statements(bookId).first(), targetBatchId)
}

internal fun statementImportPreview(file: StatementFile, originalJson: String, existing: List<StatementBatchEntity>,
    targetBatchId: String? = null): StatementImportPreview {
    val fingerprint = statementFingerprint(file)
    val duplicate = existing.find { it.fingerprint == fingerprint }
    val target = existing.find { it.id == (targetBatchId ?: file.file_id) }
    require(targetBatchId == null || target != null) { "要补图的官方明细已删除 / 画像の追加先の公式明細は削除済みです" }
    require(target == null || target.accountId == file.account_id) { "账户与已保存的官方明细不符 / 保存済みの公式明細と口座が異なります" }
    require(targetBatchId == null || duplicate == null || targetBatchId == duplicate.id) {
        "该内容已保存到另一份官方明细 / 同じ内容が別の公式明細に保存されています"
    }
    val replaced = target?.takeIf { duplicate == null }?.let { FileProtocols.statement(it.originalJson) }
    val overlaps = existing.filter { it.accountId == file.account_id && it.id != target?.id }.filter { batch ->
        val other = FileProtocols.statement(batch.originalJson)
        other.from <= file.to && other.to >= file.from
    }.map { it.id }
    fun sum(direction: String) = file.rows.filter { it.direction == direction }.fold(BigDecimal.ZERO) { a, row -> a + row.settlement.amount.toBigDecimal() }
    return StatementImportPreview(file, originalJson, fingerprint, duplicate?.id, overlaps, sum("in"), sum("out"), replaced)
}
/** Keep the archive DAO order when projecting an update or an insert. */
internal fun LedgerRepository.previewDeclaration(snapshot:BookSnapshot,preview:StatementImportPreview,from:String,to:String):
    kotlinx.coroutines.flow.Flow<StatementDeclarationEvaluation> {
    val bookId=snapshot.book.id
    val dao=db.fileWorkflowDao()
    val file=preview.file
    val createdAt=clock.millis()
    return combine(dao.statements(bookId),dao.decisions(bookId),db.financialDao().graph(bookId),dao.noActivity(bookId)){saved,decisions,graph,declarations->
        val batches=preview.projectedBatches(saved,createdAt)
        val retained=decisions.filterNot(preview::invalidates)
        StatementEvidence(snapshot,snapshot.reviewStatements(batches,retained),graph,declarations)
            .evaluateStatementDeclaration(file.account_id,from,to)
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)
}

/** Archive the original. Amounts, dates and records are untouched; purchases it lists take its closing month.
 * Duplicate retrieval precedes declaration invalidation. */
suspend fun LedgerRepository.saveStatement(bookId: String, preview: StatementImportPreview,
    acceptOverlap: Boolean = false, task: FileProtocols.StatementTask? = null, reuseIdentical:Boolean=false,
    targetBatchId:String?=preview.replacedFile?.file_id): String = db.withTransaction {
    val fresh = previewStatement(bookId, preview.originalJson, task, targetBatchId)
    fresh.duplicateBatchId?.let{id->
        require(reuseIdentical){"这份官方明细已导入 / この公式明細は取込済みです"}
        return@withTransaction id
    }
    require(preview.replacedFile==fresh.replacedFile) { "已保存的官方明细有变化，请重新预览 / 保存済みの公式明細が変わりました。もう一度確認してください" }
    require(fresh.replacedFile!=null || fresh.overlappingBatchIds.isEmpty() || acceptOverlap) { "核对区间重叠，请确认是否另存一份官方明细 / 照合期間が重複しています。別の公式明細として保存するか確認してください" }
    val createdAt=clock.millis()
    val files=db.fileWorkflowDao()
    val old=fresh.replacedFile
    val known=statementBillingLinks(snapshot(requireNotNull(dao.book(bookId))).first())
    val saved=if(old==null) {
        val added=fresh.batch(createdAt)
        revokeDeclarationsForSource(added,deleting=false)
        files.insertStatement(added)
        fresh.file.file_id
    } else {
        val previous=requireNotNull(files.statement(bookId,old.file_id))
        revokeDeclarationsForSource(previous,deleting=true)
        revokeDeclarationsForSource(fresh.batch(previous.createdAt,previous),deleting=false)
        val obsolete=files.decisions(bookId).first().filter(fresh::invalidates)
        files.deleteDecisions(obsolete)
        files.clearLocalUndo(bookId,"batch:${previous.id}")
        files.updateStatement(fresh.batch(createdAt,previous))
        previous.id
    }
    syncStatementBillingMonths(bookId,known)
    saved
}

/** Derived once per immutable snapshot, shared by review matching and the row views. */
fun BookSnapshot.reconciliationPostings(): List<ReconcilePosting> = statementPostings
internal fun BookSnapshot.buildReconciliationPostings(): List<ReconcilePosting> {
    val accountsById=accounts.associateBy{it.id}
    return postings.mapNotNull { p ->
        if(p.deltaMinor==0L)return@mapNotNull null
        val event = visibleById[p.eventId] ?: return@mapNotNull null
        val account = accountsById[p.accountId] ?: return@mapNotNull null
        val debt = AccountType.valueOf(account.type).debt
        val out = if (debt) p.deltaMinor > 0 else p.deltaMinor < 0
        ReconcilePosting(book.id, account.id, p.id, event.id, p.currency,
            BigDecimal.valueOf(p.deltaMinor, Currency.valueOf(p.currency).scale).abs(),
            if (out) "out" else "in", p.date, event.date, event.merchant, event.kind.lowercase(),
            if(event.cardPaymentChoice in setOf("BONUS","DEFERRED"))event.cardPaymentChoice?.lowercase() else event.cardPaymentMode?.lowercase(),
            event.cardPaymentPeriods, if(account.type=="CREDIT"&&event.accountId==account.id)cardRules.billingMonth(event)?.toString() else null,
            account.type=="CREDIT",event.revision,account.type=="CREDIT"&&event.accountId==account.id&&cardRules.carriedMonth(event)!=null)
    }
}
fun BookSnapshot.matchStatements(batches: List<StatementBatchEntity>): Map<String, StatementMatchingResult> {
    return reviewStatements(batches,emptyList()).associate{it.batch.id to it.result}
}

suspend fun LedgerRepository.receiptArchiveSources(bookId: String, receiptIds: Set<String>): List<ReceiptArchiveSource> {
    require(receiptIds.isNotEmpty())
    val book = dao.book(bookId) ?: error("账本不存在 / 帳簿がありません")
    val s = snapshot(book).first()
    return receiptIds.map { receiptId ->
        val receipt = s.receipts.find { it.id == receiptId } ?: error("小票不存在 / レシートがありません")
        require(receipt.status != "SORTED") { "只能导出未整理小票 / 未整理レシートのみ出力できます" }
        val event = s.visibleEvents.firstOrNull { it.id == receipt.eventId } ?: error("原记账不存在 / 元の記録がありません")
        val files = s.entryReceiptImages(event.id)
        require(files.isNotEmpty()) { "小票没有图片 / レシートに画像がありません" }
        val images = files.mapIndexed { i, file -> ReceiptBundleImage(file.id, i,
            "images/${receipt.id}/${file.id}", file.checksum, file.mime, file.size) }
        val settlement = s.settlements.find { it.eventId == event.id }
        val actual = settlement?.takeIf { it.confirmed }?.let { FileMoney(it.accountCurrency, Money(Currency.valueOf(it.accountCurrency), it.accountMinor).decimal.toPlainString()) }
        ReceiptArchiveSource(ReceiptBundleRecord(event.id, receipt.id, event.revision, receipt.revision,
            event.date, FileMoney(event.currency, Money(Currency.valueOf(event.currency), event.amountMinor).decimal.toPlainString()),
            images, event.merchant.ifBlank { null }, actual), files.associate { it.id to mediaFile(it) })
    }
}

/** Call after a user-chosen destination is saved and closed, or after confirmed complete cloud submission. */
suspend fun LedgerRepository.recordSavedReceiptExport(manifest: ReceiptBundleFile) = db.withTransaction {
    val text = FileProtocols.json.encodeToString(manifest)
    FileProtocols.receiptBundle(text)
    require(dao.book(manifest.book_id) != null)
    val existing=db.fileWorkflowDao().exportPart(manifest.book_id,manifest.bundle_id,manifest.part)
    require(existing==null||existing.manifestJson==text){"导出批次内容冲突 / 出力バッチの内容が矛盾しています"}
    if(existing==null)db.fileWorkflowDao().insertExport(ReceiptExportEntity(manifest.book_id, manifest.bundle_id,
        manifest.part, text, clock.millis()))
}

data class ReceiptBackfillTarget(val record: ReceiptItemsRecord, val currentRecordRevision: Int,
    val currentReceiptRevision: Int, val existingItemsRevision: Int?, val addedImageIds: Set<String>,
    val totals: ReceiptTotals, val staleExport: Boolean, val existingItemCount: Int = 0)
data class ReceiptBackfillPreview(val file: ReceiptItemsFile, val originalJson: String,
    val targets: List<ReceiptBackfillTarget>)

suspend fun LedgerRepository.previewReceiptItems(bookId: String, originalJson: String): ReceiptBackfillPreview {
    val file = FileProtocols.receiptItems(originalJson)
    require(file.book_id == bookId) { "账本不一致 / 帳簿が一致しません" }
    val book = dao.book(bookId) ?: error("账本不存在 / 帳簿がありません")
    val s = snapshot(book).first()
    val exports = db.fileWorkflowDao().exports(bookId).first().filter { it.bundleId == file.bundle_id }
        .flatMap { FileProtocols.receiptBundle(it.manifestJson).records }
    require(exports.isNotEmpty()) { "找不到已保存的导出批次 / 保存済みの出力バッチがありません" }
    val targets = file.records.map { record ->
        val exported = exports.find { it.record_id == record.record_id && it.receipt_id == record.receipt_id }
            ?: error("小票不属于此导出批次 / レシートが出力バッチに属していません")
        require(record.record_revision == exported.record_revision && record.receipt_revision == exported.receipt_revision) {
            "导出修订号不符 / 出力リビジョンが一致しません"
        }
        val receipt = s.receipts.find { it.id == record.receipt_id && it.eventId == record.record_id }
            ?: error("原小票关联不存在 / 元のレシート関連がありません")
        val event = s.visibleEvents.find { it.id == record.record_id } ?: error("原记账不存在 / 元の記録がありません")
        val currentImages = s.entryReceiptImages(event.id).map { it.id }.toSet()
        val exportedImages = exported.images.map { it.image_id }.toSet()
        require(record.image_ids.all { it in exportedImages && it in currentImages }) {
            "来源图片与原小票不符 / 画像がレシートに一致しません"
        }
        val existing = db.fileWorkflowDao().itemsForReceipt(bookId, receipt.id)
        require(record.currency==event.currency){"商品与原消费币种不同 / 商品と元の支出の通貨が異なります"}
        val totals = receiptTotals(record, FileMoney(event.currency, Money(Currency.valueOf(event.currency), event.amountMinor).decimal.toPlainString()))
        ReceiptBackfillTarget(record, event.revision, receipt.revision, existing?.revision,
            currentImages - record.image_ids.toSet(), totals,
            event.revision != exported.record_revision || receipt.revision != exported.receipt_revision,
            existing?.let { FileProtocols.json.decodeFromString<ReceiptItemsRecord>(it.recordJson).items.size } ?: 0)
    }
    return ReceiptBackfillPreview(file, originalJson, targets)
}

/** Replaces one document per original receipt. Never modifies the original transaction or images. */
suspend fun LedgerRepository.saveReceiptItems(bookId: String, preview: ReceiptBackfillPreview,
    acceptStale: Boolean = false, acceptReplacement: Boolean = false) = db.withTransaction {
    val fresh = previewReceiptItems(bookId, preview.originalJson)
    require(fresh == preview) { "预览后资料已变化，请重新检查 / プレビュー後に情報が変わりました。再確認してください" }
    require(acceptStale || fresh.targets.none { it.staleExport }) { "导出后原记录已变化，请确认旧修订 / 出力後に元記録が変わりました。旧リビジョンを確認してください" }
    require(acceptReplacement || fresh.targets.none { it.existingItemsRevision != null }) { "已有商品，请确认替换 / 商品明細が存在します。置換を確認してください" }
    fresh.targets.forEach { target ->
        db.fileWorkflowDao().putItems(ReceiptItemDocumentEntity(bookId, target.record.receipt_id,
            fresh.file.bundle_id, FileProtocols.json.encodeToString(target.record),
            (target.existingItemsRevision ?: 0) + 1, clock.millis()))
        val receipt = dao.receipt(bookId, target.record.record_id)!!
        // Sorted means every current image has been through the cloud; incomplete details stay visible on the sorted receipt.
        dao.putReceipt(receipt.copy(status = if (target.addedImageIds.isEmpty()) "SORTED" else "UNSORTED"))
    }
}

/** Deleting a scan removes its evidence links, never the product lines. */
internal fun ReceiptItemsRecord.retainingImages(images:Set<String>):ReceiptItemsRecord {
    if(images.containsAll(image_ids))return this
    return copy(image_ids=image_ids.filter{it in images},complete=false,
        items=items.map{item->item.copy(image_ids=item.image_ids.filter{it in images})})
}

/** Optimistic revision protects edits made while an assistant result is being previewed. */
suspend fun LedgerRepository.editReceiptItems(bookId: String, receiptId: String, expectedRevision: Int,
    edited: ReceiptItemsRecord) = db.withTransaction {
    val existing = db.fileWorkflowDao().itemsForReceipt(bookId, receiptId)
        ?: error("尚无商品明细 / 商品明細がありません")
    require(existing.revision == expectedRevision) { "商品已变化，请重新打开 / 商品が変わりました。開き直してください" }
    val previous = FileProtocols.json.decodeFromString<ReceiptItemsRecord>(existing.recordJson)
    val book = dao.book(bookId) ?: error("账本不存在 / 帳簿がありません")
    val s = snapshot(book).first()
    val receipt = s.receipts.first { it.id == receiptId }
    val event = s.visibleEvents.firstOrNull { it.id == receipt.eventId } ?: error("原记账不存在 / 元の記録がありません")
    val currentImages = s.entryReceiptImages(event.id).map { it.id }.toSet()
    // No replacement image exists to rebind. Accept a local edit of the surviving document
    // without allowing a new source, or silently attaching it to unrelated new scans.
    val noImages=currentImages.isEmpty()
    require(edited.record_id == previous.record_id && edited.receipt_id == receiptId &&
        edited.currency == previous.currency && edited.record_revision == previous.record_revision &&
        edited.receipt_revision == previous.receipt_revision &&
        (edited.image_ids == previous.image_ids || noImages && edited.image_ids.isEmpty())) {
        "商品编辑不能更换原小票关联 / 商品編集では元のレシート関連を変更できません"
    }
    val saved=if(noImages)edited.retainingImages(currentImages).copy(
        receipt_revision=receipt.revision,record_revision=if(event.currency==edited.currency)event.revision else edited.record_revision
    )else edited
    require(currentImages.containsAll(saved.image_ids)) { "来源图片已变化 / 画像が変わりました" }
    FileProtocols.validateReceiptItems(ReceiptItemsFile("yohaku.receipt-items", 1, existing.bundleId, bookId, listOf(saved)),
        requireImages = !noImages && previous.image_ids.isNotEmpty())
    db.fileWorkflowDao().putItems(existing.copy(recordJson = FileProtocols.json.encodeToString(saved),
        revision = existing.revision + 1, updatedAt = clock.millis()))
    dao.putReceipt(receipt.copy(status = if (!noImages && currentImages == saved.image_ids.toSet()) "SORTED" else "UNSORTED"))
}

/** Direct product entry, shared by the local editor and command adapter. No export bundle is needed:
 * the current receipt/images are the source. Full replacement, guarded by the document revision. */
suspend fun LedgerRepository.saveDirectReceiptItems(bookId:String,receiptId:String,expectedRevision:Int?,record:ReceiptItemsRecord)=db.withTransaction {
    val existing=db.fileWorkflowDao().itemsForReceipt(bookId,receiptId)
    require(existing?.revision==expectedRevision){"商品已变化，请重新预览 / 商品が変わりました。再確認してください"}
    val event=requireNotNull(dao.event(bookId,record.record_id))
    val receipt=requireNotNull(dao.receipt(bookId,event.id))
    require(event.deletedAt==null&&event.purgedAt==null&&receipt.id==receiptId)
    require(record.receipt_id==receipt.id&&record.record_revision==event.revision&&record.receipt_revision==receipt.revision&&record.currency==event.currency){"小票或记账已变化 / レシートまたは記録が変わりました"}
    val images=dao.receiptImages(bookId,receipt.id,receipt.revision).map{it.fileId}.toSet()
    require(record.image_ids.all{it in images}){"来源图片与原小票不符 / 画像がレシートに一致しません"}
    val bundle=existing?.bundleId?:receipt.id
    val keepsNoSources=record.image_ids.isEmpty()&&existing!=null&&FileProtocols.json.decodeFromString<ReceiptItemsRecord>(existing.recordJson).image_ids.isEmpty()
    FileProtocols.validateReceiptItems(ReceiptItemsFile("yohaku.receipt-items",1,bundle,bookId,listOf(record)),requireImages=!keepsNoSources)
    db.fileWorkflowDao().putItems(ReceiptItemDocumentEntity(bookId,receipt.id,bundle,FileProtocols.json.encodeToString(record),(existing?.revision?:0)+1,clock.millis()))
    dao.putReceipt(receipt.copy(status=if(images.isNotEmpty()&&images==record.image_ids.toSet())"SORTED"else"UNSORTED"))
}

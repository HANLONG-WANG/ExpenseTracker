package com.yohaku.expensetracker.data.backup

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.command.unheldFiles
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class MissingAttachment(val file:FileBlobEntity,val owners:List<String>)
class DamagedAttachment(val blob:FileBlobEntity,owners:String):BackupFileException(
    "附件损坏，请到备份页点导出并重新选择原件 / 添付が破損しています。バックアップで書き出しを選び、原本を指定し直してください",
    "$owners · ${blob.originalName} · ${blob.id.take(8)}")
class MissingAttachments(val items:List<MissingAttachment>) : IllegalStateException(
    "有缺失附件，请先在备份设置中核对 / 添付が不足しています。バックアップ設定で確認してください")

private suspend fun LedgerRepository.describe(blob:FileBlobEntity):MissingAttachment {
    val sql=db.openHelper.readableDatabase
    val owners=sql.query("""SELECT e.date,e.merchant,e.note,e.id FROM events e WHERE e.bookId=? AND (
        EXISTS(SELECT 1 FROM attachment_links l WHERE l.bookId=e.bookId AND l.eventId=e.id AND l.fileId=?) OR
        EXISTS(SELECT 1 FROM receipts r JOIN receipt_images i ON i.bookId=r.bookId AND i.receiptId=r.id
            WHERE r.bookId=e.bookId AND r.eventId=e.id AND i.fileId=?))""",
        arrayOf(blob.bookId,blob.id,blob.id)).use { c->
        buildList {
            add(requireNotNull(dao.storedBook(blob.bookId)).name)
            db.placeDao().fileHolders(blob.bookId,blob.id).forEach{a->
                val title=a.activityId?.let{dao.activity(blob.bookId,it)?.name}
                val place=a.placeId?.let{db.placeDao().revisions(blob.bookId,it).first().firstOrNull()?.fields?.name}
                add(listOfNotNull(title,place,a.date).joinToString(" · "))
            }
            while(c.moveToNext())add(listOfNotNull(c.getString(0),c.getString(1),c.getString(2),c.getString(3).take(8)).joinToString(" "))
        }
    }
    return MissingAttachment(blob,owners.filter{it.isNotBlank()}.distinct())
}

internal suspend fun LedgerRepository.missingFiles():List<MissingAttachment> {
    val files=dao.allFiles()
    val absent=mutableListOf<MissingAttachment>()
    for(blob in files-unheldFiles(files)) {
        val file=mediaFile(blob)
        if(!file.isFile)absent+=describe(blob)
        else if(file.length()!=blob.size || BackupArchive.sha256(file)!=blob.checksum)
            throw DamagedAttachment(blob,describe(blob).owners.joinToString(" · "))
    }
    return absent.sortedBy{it.file.path}
}

suspend fun LedgerRepository.reviewMissingFiles()=withContext(Dispatchers.IO) {
    mediaWrites.withLock { db.withTransaction { missingFiles() } }
}

private fun FileBlobEntity.validatePath() {
    BackupArchive.safePath(path)
    require(path.substringBefore('/')==bookId && '/' in path && size>=0 && checksum.matches(Regex("[0-9a-f]{64}")))
}

private fun KnownMissingFile.matches(blob:FileBlobEntity)=path==blob.path && size==blob.size && checksum==blob.checksum &&
    reason in setOf("LOCAL","LEGACY") && confirmedAt>0

/** The manifest stays v1. Only files held by a live ledger/travel relationship enter the archive. */
internal suspend fun LedgerRepository.freezeFiles(stage:File,confirmed:List<MissingAttachment>,automatic:Boolean):List<FileBlobEntity> {
    val travel=db.travelDao()
    val known=travel.missing().associateBy{it.bookId to it.fileId}
    val files=dao.allFiles()
    val unused=unheldFiles(files)
    val missing=(files-unused).filter{!mediaFile(it).isFile}.map{describe(it)}.sortedBy{it.file.path}
    if(missing!=confirmed && !(automatic && missing.all{known[it.file.bookId to it.file.id]?.matches(it.file)==true}))
        throw MissingAttachments(missing)
    for(blob in files-unused) {
        blob.validatePath()
        val source=mediaFile(blob)
        val prior=known[blob.bookId to blob.id]
        if(prior!=null)require(prior.matches(blob))
        if(!source.isFile) {
            require(missing.any{it.file==blob})
            if(prior==null)travel.mark(KnownMissingFile(blob.bookId,blob.id,blob.path,blob.size,blob.checksum,"LOCAL",clock.millis()))
        } else {
            val copy=source.copyTo(File(stage,"attachments/"+blob.path))
            if(copy.length()!=blob.size || BackupArchive.sha256(copy)!=blob.checksum) {
                throw DamagedAttachment(blob,describe(blob).owners.joinToString(" · "))
            }
            if(prior!=null)travel.clear(prior)
        }
    }
    return unused.toList()
}

/** Only an absent, never-promised legacy file can acquire a marker while restoring. */
internal suspend fun LedgerRepository.verifyRestoredFiles(manifest:BackupManifest,accepted:String?) {
    val travel=db.travelDao()
    val known=travel.missing().associateBy{it.bookId to it.fileId}.toMutableMap()
    val promised=manifest.entries.filter{it.path.startsWith("attachments/")}.associateBy{it.path.removePrefix("attachments/")}.toMutableMap()
    val missing=mutableListOf<MissingAttachment>()
    val files=dao.allFiles()
    val unused=unheldFiles(files)
    for(blob in files) {
        blob.validatePath()
        val mark=known.remove(blob.bookId to blob.id)
        val entry=promised.remove(blob.path)
        if(blob in unused) {
            require(mark==null && manifest.schemaVersion<56)
            dao.deleteFile(blob.bookId,blob.id)
            continue
        }
        if(entry!=null)require(mark==null && entry.size==blob.size && entry.sha256==blob.checksum)
        else {
            require(!mediaFile(blob).exists() && (manifest.schemaVersion<56 || mark?.matches(blob)==true)) {
                "附件和缺件记录不一致 / 添付と欠損記録が一致しません"
            }
            missing+=describe(blob)
        }
    }
    require(known.isEmpty() && (manifest.schemaVersion<56 || promised.isEmpty()))
    if(missing.isNotEmpty()) {
        if(accepted!=manifest.databaseHash())throw MissingAttachments(missing)
        if(manifest.schemaVersion<56)for((f,_) in missing)
            travel.mark(KnownMissingFile(f.bookId,f.id,f.path,f.size,f.checksum,"LEGACY",clock.millis()))
    }
}

internal fun BackupManifest.databaseHash()=entries.single{it.path=="database/yohaku.db"}.sha256

class RestoreMissing(val items:List<MissingAttachment>,val hash:String):IllegalStateException()

/** Repair every holder together without changing its references or accepting a different original. */
suspend fun LedgerRepository.repairAttachment(blob:FileBlobEntity,source:MediaSource)=withContext(Dispatchers.IO) {
    mediaWrites.withLock {
        require(dao.file(blob.bookId,blob.id)==blob)
        val target=mediaFile(blob)
        val temp=File.createTempFile("repair-", ".part",target.parentFile)
        try {
            source.open().use { input -> temp.outputStream().use { output ->
                val buffer=ByteArray(65536)
                while(true) {
                    val n=input.read(buffer)
                    if(n<0)break
                    output.write(buffer,0,n)
                    if(output.channel.position()>blob.size)break
                }
            }}
            require(temp.length()==blob.size && BackupArchive.sha256(temp)==blob.checksum){
                "文件与原件不符，请重新选择 / 元のファイルと一致しません。選び直してください"
            }
            db.withTransaction {
                require(dao.file(blob.bookId,blob.id)==blob)
                check(temp.renameTo(target))
                val travel=db.travelDao()
                travel.missing().find{it.bookId==blob.bookId && it.fileId==blob.id}?.let{travel.clear(it)}
            }
        } finally {temp.delete()}
    }
}

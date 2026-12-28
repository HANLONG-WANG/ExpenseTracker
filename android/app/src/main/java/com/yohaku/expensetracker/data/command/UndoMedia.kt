package com.yohaku.expensetracker.data.command

import com.yohaku.expensetracker.data.db.FileBlobEntity
import com.yohaku.expensetracker.data.repository.LedgerRepository
import kotlinx.serialization.json.*

/** Only a recorded inverse that restores a concrete link holds bytes. Historical text, paths
 * and unrelated command inputs never hold files. Query only for otherwise removable blobs. */
internal fun LedgerRepository.undoMedia(book:String,candidates:Set<String>):Set<String> {
    if(candidates.isEmpty())return emptySet()
    val held=mutableSetOf<String>()
    db.openHelper.readableDatabase.query("""SELECT executionJson FROM command_plans
        WHERE bookId=? AND undoOf IS NULL AND status='EXECUTED' AND executionJson IS NOT NULL""",arrayOf(book)).use{c->
        while(c.moveToNext() && held.size<candidates.size) {
            val undo=readCommandExecution(c.getString(0)).undo?:continue
            for(change in undo.rows) {
                if(change.table !in setOf("draft_media","attachment_links","receipt_images"))continue
                val prior=change.before?:continue
                if(prior["bookId"]!=JsonPrimitive(book))continue
                val id=prior["fileId"]?.jsonPrimitive?.contentOrNull?:continue
                if(id in candidates && (change.removed || change.after["fileId"]!=prior["fileId"]))held+=id
            }
        }
    }
    return held
}

internal suspend fun LedgerRepository.unheldFiles(files:List<FileBlobEntity>):Set<FileBlobEntity> = buildSet {
    for((book,rows) in files.groupBy{it.bookId}) {
        val candidates=rows.filterNot{dao.fileReferenced(book,it.id)}
        val undo=undoMedia(book,candidates.mapTo(hashSetOf()){it.id})
        addAll(candidates.filterNot{it.id in undo})
    }
}

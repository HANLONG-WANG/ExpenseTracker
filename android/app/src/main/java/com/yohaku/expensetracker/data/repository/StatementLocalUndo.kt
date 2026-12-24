package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.db.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

@Serializable private data class LocalReviewUndo(val journal:UndoRecord,val batchId:String?,
    val beforeLinks:String?,val afterLinks:String?)

private fun LedgerRepository.undoContext():ExecutionContext {
    val today=LocalDate.now(clock)
    return ExecutionContext(today.toString(),clock.zone.id,today.plusYears(1).toString())
}

/** Caller owns the transaction; evidence and its reversible local annotations have distinct lifetimes. */
internal suspend fun LedgerRepository.withLocalReviewUndo(bookId:String,scope:String,batchId:String?=null,write:suspend ()->Unit) {
    val files=db.fileWorkflowDao()
    val journal=CommandUndoJournal(this,bookId)
    val before=journal.snapshot()
    val links=batchId?.let{files.statement(bookId,it)?.componentLinksJson}
    write()
    val changes=journal.changes(before)
    val run=CommandRun(this,bookId,undoContext())
    val guards=changes.filter{it.before!=null||it.table=="financial_requests"}.flatMap{row->
        val id=row.after["id"]?.jsonPrimitive?.content?:return@flatMap emptyList()
        val types=when(row.table){
            "events"->listOf("entry","entryDetails","entryPlace","entryAssociations")
            "financial_requests","financial_plans","financial_bills","financial_rules"->listOf("finance:"+row.table)
            else->emptyList()
        }
        types.map{UndoGuard(it,id,run.undoValue(it,id))}
    }
    val undo=UndoRecord(emptyList(),guards,emptyList(),changes,version=3,databaseVersion=DATABASE_VERSION)
    val payload=LocalReviewUndo(undo,batchId,links,batchId?.let{files.statement(bookId,it)?.componentLinksJson})
    files.putLocalUndo(StatementLocalUndoEntity(bookId,scope,id(),storeCommandJson(json.encodeToString(payload))))
}

internal suspend fun LedgerRepository.undoLocalReview(bookId:String,scope:String,token:String)=db.withTransaction {
    val files=db.fileWorkflowDao()
    val saved=requireNotNull(files.localUndo(bookId,scope))
    require(saved.token==token){"已有新的核对操作 / 新しい照合操作があります"}
    val undo=readCommandDocument<LocalReviewUndo>(saved.payload)
    val run=CommandRun(this,bookId,undoContext(),undo.journal)
    require(run.undoConflicts(undo.journal).isEmpty()){"账目或关联已变化，请先核对 / 記録または関連が変わりました。再確認してください"}
    undo.batchId?.let{id->
        require(requireNotNull(files.statement(bookId,id)).componentLinksJson==undo.afterLinks)
        files.updateComponentLinks(bookId,id,undo.beforeLinks)
    }
    CommandUndoJournal(this,bookId).restore(run)
    files.clearLocalUndo(bookId,scope)
}

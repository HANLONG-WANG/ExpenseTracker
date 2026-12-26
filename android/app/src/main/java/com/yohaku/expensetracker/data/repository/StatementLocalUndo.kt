package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.db.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import com.yohaku.expensetracker.data.files.FileProtocols
import java.time.LocalDate

@Serializable private data class LocalReviewUndo(val journal:UndoRecord,val batchId:String?,
    val beforeLinks:String?,val afterLinks:String?)

internal enum class ReviewEdit { ADD, EDIT, LINK, UNLINK, BILL, REQUEST, RULE, PLAN, PAYMENT, DRAFT, OPENING, IGNORE, RESTORE, COMPONENT }

/** Read the same saved changes that undo will restore, including changes that only touched the statement. */
internal suspend fun LedgerRepository.localReviewEdits(bookId:String,scope:String,token:String):Map<ReviewEdit,List<String>> {
    val files=db.fileWorkflowDao()
    val saved=files.localUndo(bookId,scope)
    require(saved!=null&&saved.token==token){"已有新的核对操作 / 新しい照合操作があります"}
    val undo=readCommandDocument<LocalReviewUndo>(saved.payload)
    val batch=undo.batchId?.let{files.statement(bookId,it)}
    val rows=batch?.let{FileProtocols.statement(it.originalJson).rows.associate{row->row.row_id to row.summary}}.orEmpty()
    val edits=mutableMapOf<ReviewEdit,MutableList<String>>()
    fun add(kind:ReviewEdit,name:String?=null){edits.getOrPut(kind){mutableListOf()}.add(name.orEmpty())}
    for(change in undo.journal.rows){
        fun value(field:String)=change.after[field]?.jsonPrimitive?.contentOrNull
        when(change.table){
            "events"->add(if(change.before==null)ReviewEdit.ADD else ReviewEdit.EDIT,value("merchant")?.ifBlank{value("date")})
            "statement_decisions"->add(if(change.removed)ReviewEdit.UNLINK else ReviewEdit.LINK,rows[value("rowId")])
            "financial_bills"->add(ReviewEdit.BILL,value("confirmedDate")?:value("predictedDate"))
            "financial_requests"->add(ReviewEdit.REQUEST,value("paymentDate"))
            "financial_rules"->add(ReviewEdit.RULE)
            "financial_plans"->add(ReviewEdit.PLAN,value("name"))
            "occurrences"->add(ReviewEdit.PAYMENT,value("name"))
            "drafts"->add(ReviewEdit.DRAFT)
        }
    }
    if(batch!=null&&undo.beforeLinks!=undo.afterLinks){
        val before=batch.copy(componentLinksJson=undo.beforeLinks).links()
        val after=batch.copy(componentLinksJson=undo.afterLinks).links()
        (after.ignoredRows-before.ignoredRows).forEach{add(ReviewEdit.IGNORE,rows[it])}
        (before.ignoredRows-after.ignoredRows).forEach{add(ReviewEdit.RESTORE,rows[it])}
        for(id in before.openingRows.keys+after.openingRows.keys)if(before.openingRows[id]!=after.openingRows[id])add(ReviewEdit.OPENING,rows[id])
        for(id in before.components.keys+after.components.keys)if(before.components[id]!=after.components[id])add(ReviewEdit.COMPONENT)
    }
    return edits
}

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

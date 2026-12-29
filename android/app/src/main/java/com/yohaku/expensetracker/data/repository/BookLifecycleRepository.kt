package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.time.Duration

const val RECOVERY_DAYS=30L
val recoveryDuration:Duration=Duration.ofDays(RECOVERY_DAYS)
enum class BookOperation { ARCHIVE,UNARCHIVE,TRASH,RESTORE,PURGE }
data class BookScope(val book:BookEntity,val accounts:Int,val records:Int,val files:Int,val financialPlans:Int,val statements:Int,val trips:Int=0,val places:Int=0,val travelAssets:Int=0)
data class BookLifecycleReview(val scope:BookScope,val operation:BookOperation)

suspend fun LedgerRepository.bookScope(bookId:String):BookScope {
    val overview=dao.bookOverviews().first().firstOrNull{it.book.id==bookId}?:error("账本不存在 / 帳簿がありません")
    val counts=db.placeDao().bookCounts(bookId)
    return BookScope(overview.book,overview.accountCount,overview.recordCount,overview.fileCount,overview.financialPlanCount,
        overview.statementCount,counts.trips,counts.places,counts.assets)
}
suspend fun LedgerRepository.previewBookOperation(bookId:String,operation:BookOperation):BookLifecycleReview=db.withTransaction {
    val scope=bookScope(bookId);val book=scope.book
    when(operation) {
        BookOperation.ARCHIVE->require(book.deletedAt==null&&!book.archived)
        BookOperation.UNARCHIVE->require(book.deletedAt==null&&book.archived)
        BookOperation.TRASH->require(book.deletedAt==null)
        BookOperation.RESTORE->require(book.deletedAt!=null&&book.deletedAt>clock.millis()-recoveryDuration.toMillis()){"账本已超过恢复期限 / 帳簿の復元期限を過ぎました"}
        BookOperation.PURGE->require(book.deletedAt!=null){"请先将账本移至回收站 / 帳簿を先にごみ箱へ移動してください"}
    }
    BookLifecycleReview(scope,operation)
}

/** The preview and commit compare the same visible scope; other books never participate. */
suspend fun LedgerRepository.commitBookOperation(review:BookLifecycleReview):Boolean=mediaWrites.withLock { db.withTransaction {
    commitBookOperationInTransaction(review)
} }.also { if(it&&review.operation==BookOperation.PURGE)collectUnusedMedia() }

/** Caller must hold mediaWrites and be inside a database transaction. */
internal suspend fun LedgerRepository.commitBookOperationInTransaction(review:BookLifecycleReview):Boolean {
    val book=dao.storedBook(review.scope.book.id)?:return false
    if(bookScope(book.id)!=review.scope)return false
    previewBookOperation(book.id,review.operation) // Recheck the recovery deadline at confirmation time.
    when(review.operation) {
        BookOperation.ARCHIVE->dao.putBook(book.copy(archived=true))
        BookOperation.UNARCHIVE->dao.putBook(book.copy(archived=false))
        BookOperation.TRASH->dao.putBook(book.copy(deletedAt=clock.millis()))
        BookOperation.RESTORE->dao.putBook(book.copy(deletedAt=null))
        BookOperation.PURGE->purgeWholeBook(book.id)
    }
    return true
}

/**
 * Remove every table's rows in the selected book in one transaction, including file-workflow and
 * financial evidence. Deferred constraints allow mutually referring ledger/plan rows to go together.
 * Table and column names come only from this app's Room schema, never from imported input.
 */
internal fun LedgerRepository.purgeWholeBook(bookId:String) {
    val sql=db.openHelper.writableDatabase
    check(sql.inTransaction())
    sql.execSQL("PRAGMA defer_foreign_keys=ON")
    sql.execSQL("DELETE FROM cloud_acks WHERE localId IN (SELECT localId FROM cloud_tasks WHERE bookId=?)",arrayOf(bookId))
    // Travel owns the links. Ledger records and shared blobs are deleted only with the whole book.
    sql.execSQL("DELETE FROM trip WHERE bookId=?",arrayOf(bookId))
    sql.execSQL("DELETE FROM travel_asset WHERE bookId=?",arrayOf(bookId))
    sql.execSQL("DELETE FROM travel_place WHERE bookId=?",arrayOf(bookId))
    // Historical snapshots outlive merchants/events, but never their whole ledger.
    sql.execSQL("DELETE FROM merchant_operation_impacts WHERE bookId=?",arrayOf(bookId))
    sql.execSQL("DELETE FROM merchant_operations WHERE bookId=?",arrayOf(bookId))
    val tables=sql.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'").use{cursor->buildList{while(cursor.moveToNext())add(cursor.getString(0))}}
    for(table in tables.filterNot{it in setOf("merchant_operation_impacts","merchant_operations")}) {
        val scoped=sql.query("PRAGMA table_info(`$table`)").use{cursor->var found=false;while(cursor.moveToNext())if(cursor.getString(1)=="bookId")found=true;found}
        if(scoped)sql.execSQL("DELETE FROM `$table` WHERE bookId=?",arrayOf(bookId))
    }
    sql.execSQL("DELETE FROM books WHERE id=?",arrayOf(bookId))
}

suspend fun LedgerRepository.previewEmptyBookTrash():List<BookLifecycleReview> = db.withTransaction {
    dao.books().first().filter{it.deletedAt!=null}.map{previewBookOperation(it.id,BookOperation.PURGE)}
}
suspend fun LedgerRepository.commitEmptyBookTrash(reviews:List<BookLifecycleReview>):Boolean=mediaWrites.withLock { db.withTransaction {
    commitEmptyBookTrashInTransaction(reviews)
} }.also { if(it)collectUnusedMedia() }

/** Caller must hold mediaWrites and be inside a database transaction. */
internal suspend fun LedgerRepository.commitEmptyBookTrashInTransaction(reviews:List<BookLifecycleReview>):Boolean {
    if(previewEmptyBookTrash()!=reviews)return false
    reviews.forEach{purgeWholeBook(it.scope.book.id)}
    return true
}

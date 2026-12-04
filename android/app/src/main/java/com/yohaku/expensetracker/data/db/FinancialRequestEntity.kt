package com.yohaku.expensetracker.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/** One immutable receipt per revision. requestId identifies the original period across bank/date changes. */
@Entity(tableName="financial_requests", primaryKeys=["bookId","id"], foreignKeys=[
    ForeignKey(entity=AccountEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","accountId"]),
    ForeignKey(entity=AccountEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","paymentAccountId"]),
    ForeignKey(entity=StatementBatchEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","sourceBatchId"]),
    ForeignKey(entity=FinancialRequestEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","previousId"])
], indices=[Index(value=["bookId","accountId","originalPeriod","currency","version"],unique=true),
    Index(value=["bookId","requestId","version"],unique=true),Index(value=["bookId","paymentAccountId"]),
    Index(value=["bookId","sourceBatchId"]),Index(value=["bookId","previousId"])])
data class FinancialRequestEntity(
    val bookId:String,val id:String,val requestId:String,val version:Int,val previousId:String?,
    val accountId:String,val originalPeriod:String,val currency:String,val paymentDate:String,val paymentAccountId:String?,
    val dateSource:String,val amountMinor:Long?,val status:String,val basis:String,val asOf:String?,
    val coverage:String,val factsJson:String,val sourceBatchId:String?
)

val MIGRATION_48_49=object:androidx.room.migration.Migration(48,49) {
    override fun migrate(db:androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE financial_requests (
            bookId TEXT NOT NULL, id TEXT NOT NULL, requestId TEXT NOT NULL, version INTEGER NOT NULL, previousId TEXT,
            accountId TEXT NOT NULL, originalPeriod TEXT NOT NULL, currency TEXT NOT NULL, paymentDate TEXT NOT NULL, paymentAccountId TEXT,
            dateSource TEXT NOT NULL, amountMinor INTEGER, status TEXT NOT NULL, basis TEXT NOT NULL, asOf TEXT,
            coverage TEXT NOT NULL, factsJson TEXT NOT NULL, sourceBatchId TEXT, PRIMARY KEY(bookId,id),
            FOREIGN KEY(bookId,accountId) REFERENCES accounts(bookId,id),
            FOREIGN KEY(bookId,paymentAccountId) REFERENCES accounts(bookId,id),
            FOREIGN KEY(bookId,sourceBatchId) REFERENCES statement_batches(bookId,id),
            FOREIGN KEY(bookId,previousId) REFERENCES financial_requests(bookId,id))""")
        for(columns in listOf("bookId,accountId,originalPeriod,currency,version","bookId,requestId,version","bookId,paymentAccountId","bookId,sourceBatchId","bookId,previousId")) {
            val unique=if(columns.endsWith("version"))"UNIQUE " else ""
            db.execSQL("CREATE ${unique}INDEX index_financial_requests_${columns.replace(',','_')} ON financial_requests($columns)")
        }
    }
}

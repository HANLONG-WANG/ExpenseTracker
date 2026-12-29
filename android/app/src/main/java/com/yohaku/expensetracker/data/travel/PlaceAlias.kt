package com.yohaku.expensetracker.data.travel

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** A retired identity always points directly at a root in the same ledger.
 * Historical (placeId,revisionId) pairs are deliberately not rewritten. */
@Entity(tableName="travel_place_alias",primaryKeys=["bookId","oldId"],
    indices=[Index(value=["bookId","canonicalId"])],
    foreignKeys=[
        ForeignKey(entity=Place::class,parentColumns=["bookId","id"],childColumns=["bookId","oldId"]),
        ForeignKey(entity=Place::class,parentColumns=["bookId","id"],childColumns=["bookId","canonicalId"])
    ])
data class PlaceAlias(val bookId:String,val oldId:String,val canonicalId:String)

val MIGRATION_62_63=object:Migration(62,63){
    override fun migrate(db:SupportSQLiteDatabase){
        db.execSQL("""CREATE TABLE travel_place_alias (bookId TEXT NOT NULL,oldId TEXT NOT NULL,canonicalId TEXT NOT NULL,
            PRIMARY KEY(bookId,oldId),FOREIGN KEY(bookId,oldId) REFERENCES travel_place(bookId,id),
            FOREIGN KEY(bookId,canonicalId) REFERENCES travel_place(bookId,id))""")
        db.execSQL("CREATE INDEX index_travel_place_alias_bookId_canonicalId ON travel_place_alias(bookId,canonicalId)")
    }
}

suspend fun PlaceDao.canonical(b:String,id:String)=alias(b,id)?:id
internal suspend fun PlaceDao.requireRoot(b:String,id:String){
    require(alias(b,id)==null){"地点已合并，请重新选择 / 場所は統合済みです。選び直してください"}
}
fun PlaceDao.currentLibrary(b:String)=library(b,historical=false)

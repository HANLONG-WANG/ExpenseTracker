package com.yohaku.expensetracker.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Keep original trip-scoped keys, while letting library visits outlive all trips. */
val MIGRATION_63_64=object:Migration(63,64){
    override fun migrate(db:SupportSQLiteDatabase){
        db.execSQL("""CREATE TABLE visit_new (
            bookId TEXT NOT NULL, activityId TEXT, id TEXT NOT NULL, uid TEXT NOT NULL,
            placeId TEXT NOT NULL, revisionId TEXT NOT NULL, cityId TEXT, date TEXT NOT NULL,
            zoneId TEXT NOT NULL, note TEXT NOT NULL, confirmedAt INTEGER NOT NULL,
            rev INTEGER NOT NULL, scope TEXT NOT NULL,
            PRIMARY KEY(bookId,scope,id),
            FOREIGN KEY(bookId,activityId) REFERENCES trip(bookId,activityId) ON DELETE CASCADE,
            FOREIGN KEY(bookId,cityId) REFERENCES travel_city(bookId,id),
            FOREIGN KEY(bookId,placeId,revisionId) REFERENCES travel_place_revision(bookId,placeId,id))""")
        db.execSQL("""INSERT INTO visit_new
            SELECT bookId,activityId,id,uid,placeId,revisionId,cityId,date,zoneId,note,confirmedAt,rev,activityId
            FROM trip_visit""")
        db.execSQL("DROP TABLE trip_visit")
        db.execSQL("ALTER TABLE visit_new RENAME TO trip_visit")
        db.execSQL("CREATE UNIQUE INDEX index_trip_visit_bookId_scope_uid ON trip_visit(bookId,scope,uid)")
        db.execSQL("CREATE INDEX index_trip_visit_bookId_activityId ON trip_visit(bookId,activityId)")
        db.execSQL("CREATE INDEX index_trip_visit_bookId_cityId ON trip_visit(bookId,cityId)")
        db.execSQL("CREATE INDEX index_trip_visit_bookId_placeId_revisionId ON trip_visit(bookId,placeId,revisionId)")
        db.execSQL("CREATE INDEX index_trip_visit_bookId_placeId_confirmedAt ON trip_visit(bookId,placeId,confirmedAt)")
    }
}

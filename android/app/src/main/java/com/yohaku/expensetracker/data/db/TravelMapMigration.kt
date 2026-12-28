package com.yohaku.expensetracker.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_59_60=object:Migration(59,60){
    override fun migrate(db:SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE travel_listing (bookId TEXT NOT NULL, placeId TEXT NOT NULL, generation INTEGER NOT NULL,
            externalId TEXT NOT NULL, activeId TEXT, activePlace TEXT, verified INTEGER NOT NULL,lastSuccess INTEGER NOT NULL,
            delisted INTEGER,business TEXT NOT NULL,moved TEXT,attempt TEXT,result TEXT NOT NULL,
            PRIMARY KEY(bookId,placeId,generation),FOREIGN KEY(bookId,placeId) REFERENCES travel_place(bookId,id) ON DELETE CASCADE)""")
        for(key in listOf("activeId","activePlace"))db.execSQL("CREATE UNIQUE INDEX index_travel_listing_bookId_$key ON travel_listing(bookId,$key)")
        db.execSQL("""CREATE TABLE travel_place_detail (bookId TEXT NOT NULL,revisionId TEXT NOT NULL,payload TEXT NOT NULL,
            PRIMARY KEY(bookId,revisionId),FOREIGN KEY(bookId,revisionId) REFERENCES travel_place_revision(bookId,id) ON DELETE CASCADE)""")
    }
}

val MIGRATION_60_61=object:Migration(60,61){
    override fun migrate(db:SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE trip_preparation (bookId TEXT NOT NULL, activityId TEXT NOT NULL, payload TEXT NOT NULL,
            PRIMARY KEY(bookId,activityId), FOREIGN KEY(bookId,activityId) REFERENCES trip(bookId,activityId) ON DELETE CASCADE)""")
        db.execSQL("""CREATE TABLE travel_check_template (bookId TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL,
            packing INTEGER NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(bookId,id), FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE)""")
    }
}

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

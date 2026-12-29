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

val MIGRATION_61_62=object:Migration(61,62){
    override fun migrate(db:SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE travel_exchange (bookId TEXT NOT NULL,id TEXT NOT NULL,source TEXT NOT NULL,
            target TEXT NOT NULL,activity TEXT NOT NULL,exportId TEXT NOT NULL,rootHash TEXT NOT NULL,mode TEXT NOT NULL,
            at INTEGER NOT NULL,title TEXT NOT NULL,state TEXT NOT NULL,payload TEXT NOT NULL,PRIMARY KEY(bookId,id),
            FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_travel_exchange_bookId_source_target_at ON travel_exchange(bookId,source,target,at)")
        db.execSQL("CREATE INDEX index_travel_exchange_bookId_exportId ON travel_exchange(bookId,exportId)")
        db.execSQL("""CREATE TABLE travel_submission (localId TEXT NOT NULL,submissionId TEXT NOT NULL,previous TEXT,target TEXT,
            context TEXT NOT NULL,revision INTEGER,inputHash TEXT,status TEXT NOT NULL,sealed TEXT,PRIMARY KEY(localId,submissionId),
            FOREIGN KEY(localId) REFERENCES cloud_tasks(localId) ON DELETE CASCADE)""")
        db.execSQL("CREATE UNIQUE INDEX index_travel_submission_localId_revision ON travel_submission(localId,revision)")
        db.execSQL("""CREATE TABLE travel_result (localId TEXT NOT NULL,resultId TEXT NOT NULL,submissionId TEXT NOT NULL,
            version INTEGER NOT NULL,planId TEXT NOT NULL,sha TEXT NOT NULL,data TEXT NOT NULL,state TEXT NOT NULL,edits TEXT NOT NULL,
            batch TEXT,PRIMARY KEY(localId,resultId),FOREIGN KEY(localId,submissionId) REFERENCES travel_submission(localId,submissionId) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_travel_result_localId_submissionId ON travel_result(localId,submissionId)")
        db.execSQL("CREATE UNIQUE INDEX index_travel_result_planId ON travel_result(planId)")
        db.execSQL("CREATE UNIQUE INDEX index_travel_result_localId_version ON travel_result(localId,version)")
    }
}

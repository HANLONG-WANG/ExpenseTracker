package com.yohaku.expensetracker.data.backup

import android.content.Context
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.cloud.REVIEW_UPLOAD
import kotlinx.serialization.json.JsonObject
import com.yohaku.expensetracker.data.travel.verifyTravel
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.withTransaction
import com.yohaku.expensetracker.data.repository.AppPreferences
import com.yohaku.expensetracker.data.repository.LedgerRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import java.io.File
import java.time.Instant
import java.util.UUID

// Apply to the exported copy and to migrated legacy archives, never to the live ledger.
// Old BLOCKED lacks the interrupted stage. A sealed submission or a request for more
// information without any local supplement is read-only, not an upload authorization.
private fun holdUnfinishedTransfers(exec:(String)->Unit) {
    exec("""UPDATE cloud_tasks SET stage='SUBMITTED',lastError=NULL
        WHERE stage='BLOCKED' AND taskId IS NOT NULL AND (
        remoteStatus IN ('queued','analyzing','review','ready','archived') OR
        (remoteStatus='needs_info' AND NOT EXISTS (SELECT 1 FROM cloud_transfers f
          WHERE f.localId=cloud_tasks.localId AND f.supplement=1)) OR
        (SELECT status FROM travel_submission s WHERE s.localId=cloud_tasks.localId ORDER BY rowid DESC LIMIT 1)='SUBMITTED')""")
    exec("""UPDATE cloud_tasks SET stage='$REVIEW_UPLOAD',
        lastError='恢复后请核对上传内容 / 復元後の送信内容を確認してください'
        WHERE stage='BLOCKED' OR stage IN ('PREPARED','UPLOADING')
        OR stage GLOB '*:PREPARED' OR stage GLOB '*:UPLOADING'""")
}

class BackupService(private val context:Context,private val repository:LedgerRepository,private val preferences:AppPreferences) {
    suspend fun export(output:java.io.OutputStream,completedCommandEffectId:String?=null,confirmed:List<MissingAttachment> = emptyList()):BackupManifest=withContext(Dispatchers.IO) {
        val stage=File(context.cacheDir,"backup-export-${UUID.randomUUID()}");check(stage.mkdirs())
        try {
            val database=File(stage,"database/yohaku.db");check(database.parentFile!!.mkdirs())
            // Media imports/cleanup use this same lock order: media lock, then Room transaction.
            repository.mediaWrites.withLock { repository.db.withTransaction {
                exportSnapshotInTransaction(stage,database,completedCommandEffectId,confirmed)
            }}
            val books=SQLiteDatabase.openDatabase(database.path,null,SQLiteDatabase.OPEN_READONLY).use{db->
                db.rawQuery("SELECT b.id,b.name,(SELECT COUNT(*) FROM events e WHERE e.bookId=b.id AND e.purgedAt IS NULL) FROM books b ORDER BY b.rowid",null).use{c->buildList{while(c.moveToNext())add(BackupBook(c.getString(0),c.getString(1),c.getLong(2)))}}
            }
            val entries=(sequenceOf(database,File(stage,"preferences.json"))+
                File(stage,"attachments").walkTopDown().filter{it.isFile})
                .map{BackupArchive.entry(stage,it)}.sortedBy{it.path}.toList()
            val attachments=entries.filter{it.path.startsWith("attachments/")}
            val info=context.packageManager.getPackageInfo(context.packageName,0)
            val manifest=BackupManifest(format="yohaku.backup",formatVersion=1,versionName=info.versionName?:"",versionCode=info.longVersionCode,schemaVersion=BACKUP_SCHEMA_VERSION,
                createdAt=Instant.now().toString(),books=books,attachmentCount=attachments.size,attachmentBytes=attachments.sumOf{it.size},entries=entries)
            BackupArchive.write(stage,manifest,output)
            manifest
        }finally{stage.deleteRecursively()}
    }
    /** Caller must hold repository.mediaWrites and be inside a transaction; staging files are not rollback-safe. */
    internal suspend fun exportSnapshotInTransaction(stage:File,database:File,completedCommandEffectId:String?=null,confirmed:List<MissingAttachment> = emptyList()) {
        repository.db.verifyTravel()
        val unused=repository.freezeFiles(stage,confirmed,completedCommandEffectId!=null)
        snapshotDatabase(repository.db.openHelper.writableDatabase,database)
        // Restoring a successfully written archive must not rerun the operation that exported it.
        // Only the copied database is changed; live completion still waits for output verification.
        SQLiteDatabase.openDatabase(database.path,null,SQLiteDatabase.OPEN_READWRITE).use{copy->
            copy.disableWriteAheadLogging()
            copy.rawQuery("PRAGMA journal_mode=DELETE",null).use{it.moveToFirst()}
            copy.setForeignKeyConstraintsEnabled(true)
            holdUnfinishedTransfers(copy::execSQL)
            // The basename distinguishes picked originals from generated context files.
            copy.rawQuery("SELECT localId,position,path FROM cloud_transfers",null).use { rows->
                while(rows.moveToNext())copy.execSQL("UPDATE cloud_transfers SET path=? WHERE localId=? AND position=?",
                    arrayOf(File(rows.getString(2)).name,rows.getString(0),rows.getInt(1)))
            }
            copy.rawQuery("SELECT id,payloadJson FROM command_effects",null).use{rows->
                while(rows.moveToNext()){
                    val f=readCommandDocument<CommandFollowup>(rows.getString(1))
                    if(f.kind=="EXPORT" && "treeUri" in f.input) {
                        val clean=f.copy(input=JsonObject(f.input-"treeUri"-"outputUri"))
                        copy.execSQL("""UPDATE command_effects SET payloadJson=?,
                            status=CASE WHEN status='DONE' THEN status ELSE 'WAITING' END WHERE id=?""",
                            arrayOf(storeCommandJson(commandJson.encodeToString(clean)),rows.getString(0)))
                    }
                }
            }
            for(f in unused)copy.execSQL("DELETE FROM file_blobs WHERE bookId=? AND id=?",arrayOf(f.bookId,f.id))
            if(completedCommandEffectId!=null)copy.execSQL("UPDATE command_effects SET status='DONE' WHERE id=?",arrayOf(completedCommandEffectId))
        }

        File(stage,"preferences.json").writeText(BackupArchive.json.encodeToString(preferences.backup()))
    }
    suspend fun exportDocument(uri:Uri,confirmed:List<MissingAttachment> = emptyList()):Pair<String,Long> = withContext(Dispatchers.IO) {
        try {
            var bytes=0L
            val output=context.contentResolver.openOutputStream(uri,"wt")?:error("无法写入文件 / ファイルを書き込めません")
            output.use{raw->export(object:java.io.FilterOutputStream(raw){
                override fun write(b:Int){out.write(b);bytes++}
                override fun write(b:ByteArray,off:Int,len:Int){out.write(b,off,len);bytes+=len}
            },confirmed=confirmed)}
            var name=uri.lastPathSegment.orEmpty()
            context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst())name=c.getString(0)}
            name to bytes
        }catch(e:Exception){
            try{check(DocumentsContract.deleteDocument(context.contentResolver,uri))}
            catch(cleanup:Exception){
                val reason=e.message?:e.javaClass.simpleName
                throw BackupFileException("请手动删除未写完的文件 / 書き込み途中のファイルを手動で削除してください",reason,e).also{it.addSuppressed(cleanup)}
            }
            throw e
        }
    }
    suspend fun inspect(uri:Uri,accepted:String?=null):Pair<File,BackupManifest> = withContext(Dispatchers.IO) {
        val stage=File(context.cacheDir,"backup-import-${UUID.randomUUID()}")
        try {
            val manifest=(context.contentResolver.openInputStream(uri)?:error("无法读取文件 / ファイルを読み込めません")).use{BackupArchive.extract(it,stage,BACKUP_SCHEMA_VERSION)}
            try { prepareRestore(context,stage,manifest,accepted=accepted) }
            catch(e:MissingAttachments){throw RestoreMissing(e.items,manifest.databaseHash())}
            stage to manifest
        }catch(e:Exception){stage.deleteRecursively();throw e}
    }
}

/** A logical SQLite snapshot in one source transaction works on Android 10 too (no VACUUM INTO requirement).
 * Recreate schema, rowids, values and indexes; never copy a live WAL database file. */
internal fun snapshotDatabase(source:androidx.sqlite.db.SupportSQLiteDatabase,target:File) {
    SQLiteDatabase.openOrCreateDatabase(target,null).use{dest->
        dest.disableWriteAheadLogging()
        dest.rawQuery("PRAGMA journal_mode=DELETE",null).use{it.moveToFirst()}
        data class Definition(val type:String,val name:String,val sql:String)
        val definitions=source.query("SELECT type,name,sql FROM sqlite_master WHERE sql IS NOT NULL AND name NOT LIKE 'sqlite_%' ORDER BY rowid").use{c->buildList{while(c.moveToNext())add(Definition(c.getString(0),c.getString(1),c.getString(2)))}}
        fun quote(name:String)="\""+name.replace("\"","\"\"")+"\""
        dest.beginTransaction()
        try {
            definitions.filter{it.type=="table"}.forEach{table->
                // SQLiteDatabase creates this platform metadata table on open.
                if(table.name=="android_metadata")dest.execSQL("DROP TABLE IF EXISTS android_metadata")
                dest.execSQL(table.sql)
                source.query("SELECT rowid,* FROM ${quote(table.name)}").use{c->
                    val columns=(listOf("rowid")+c.columnNames.drop(1)).joinToString(",",transform=::quote)
                    dest.compileStatement("INSERT INTO ${quote(table.name)} ($columns) VALUES (${List(c.columnCount){"?"}.joinToString(",")})").use{statement->
                        while(c.moveToNext()){
                            statement.clearBindings()
                            for(i in 0 until c.columnCount)when(c.getType(i)){
                                Cursor.FIELD_TYPE_NULL->statement.bindNull(i+1)
                                Cursor.FIELD_TYPE_INTEGER->statement.bindLong(i+1,c.getLong(i))
                                Cursor.FIELD_TYPE_FLOAT->statement.bindDouble(i+1,c.getDouble(i))
                                Cursor.FIELD_TYPE_BLOB->statement.bindBlob(i+1,c.getBlob(i))
                                else->statement.bindString(i+1,c.getString(i))
                            }
                            statement.executeInsert()
                        }
                    }
                }
            }
            definitions.filter{it.type!="table"}.forEach{dest.execSQL(it.sql)}
            dest.version=source.version
            dest.setTransactionSuccessful()
        }finally{dest.endTransaction()}
    }
}

/** Verify original hashes, then migrate only a staging copy using exactly the production migrations.
 * [current] is the preferences file about to be replaced; what belongs to the device is carried over from it. */
suspend fun prepareRestore(context:Context,stage:File,manifest:BackupManifest,current:File=RestoreFiles.layout(context).preferences,accepted:String?=null) = withContext(Dispatchers.IO) {
    BackupArchive.verify(stage,manifest,BACKUP_SCHEMA_VERSION)
    val prefs=BackupArchive.json.decodeFromString<BackupPreferences>(File(stage,"preferences.json").readText()).also{it.validate()}
    val ready=File(stage,"ready");ready.deleteRecursively();check(ready.mkdirs())
    val database=File(ready,"yohaku.db")
    File(stage,"database/yohaku.db").copyTo(database)
    SQLiteDatabase.openDatabase(database.path,null,SQLiteDatabase.OPEN_READONLY).use{db->
        require(db.version==manifest.schemaVersion){"数据库版本与清单不一致 / DBバージョンが一覧と一致しません"}
        db.rawQuery("PRAGMA integrity_check",null).use{c->require(c.moveToFirst()&&c.getString(0)=="ok"){"数据库损坏 / データベースが破損しています"}}
    }
    val db=openYohakuDatabase(context,database.path)
    try {
        val sqlite=db.openHelper.writableDatabase // Room validates schema and runs older migrations here.
        sqlite.query("PRAGMA foreign_key_check").use{require(!it.moveToFirst()){"数据库关联损坏 / データベースの関連が破損しています"}}
        db.withTransaction {
            db.verifyTravel()
            LedgerRepository(db,mediaRoot=File(stage,"attachments")).verifyRestoredFiles(manifest,accepted)
            // Credentials and upload bytes belong to the old installation. Resume only after review.
            sqlite.query("SELECT localId,position,path FROM cloud_transfers").use { rows->
                while(rows.moveToNext()) {
                    val task=rows.getString(0)
                    val name=File(rows.getString(2)).name
                    BackupArchive.safePath(task);BackupArchive.safePath(name)
                    require('/' !in task)
                    val file=File(context.filesDir,"cloud/$task/$name")
                    sqlite.execSQL("UPDATE cloud_transfers SET path=? WHERE localId=? AND position=?",
                        arrayOf(file.path,task,rows.getInt(1)))
                }
            }
            holdUnfinishedTransfers(sqlite::execSQL)
            sqlite.execSQL("UPDATE command_effects SET status='RETRY',lastError='恢复后请核对 / 復元後に確認してください' WHERE status IN ('RUNNING','PENDING')")
        }
        sqlite.query("PRAGMA wal_checkpoint(TRUNCATE)").use{it.moveToFirst();check(it.getInt(0)==0)}
    }finally{db.close()}
    // Read a copy: the app may still have the original open while the backup is only being inspected.
    val device=File(ready,"device.preferences_pb");if(current.isFile)current.copyTo(device)
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    try {
        fun open(file:File)=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope,produceFile={file}))
        open(File(ready,"app.preferences_pb")).restoreBackup(prefs,open(device))
    }finally{scope.coroutineContext[Job]!!.cancelAndJoin()}
    device.delete()
}

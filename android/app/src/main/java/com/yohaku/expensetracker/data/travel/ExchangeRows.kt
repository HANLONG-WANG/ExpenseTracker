package com.yohaku.expensetracker.data.travel

import androidx.room.*
import com.yohaku.expensetracker.data.db.BookEntity
import com.yohaku.expensetracker.data.cloud.CloudTaskEntity
import kotlinx.coroutines.flow.Flow

// A receipt survives removal of the target, but no longer holds a plan or private content.
@Entity(tableName="travel_exchange",primaryKeys=["bookId","id"],
    foreignKeys=[ForeignKey(entity=BookEntity::class,parentColumns=["id"],childColumns=["bookId"],onDelete=ForeignKey.CASCADE)],
    indices=[Index(value=["bookId","source","target","at"]),Index(value=["bookId","exportId"])])
data class ExchangeRow(val bookId:String,val id:String,val source:String,val target:String,val activity:String,
    val exportId:String,val rootHash:String,val mode:String,val at:Long,val title:String,val state:String,val payload:String)

@Entity(tableName="travel_submission",primaryKeys=["localId","submissionId"],
    foreignKeys=[ForeignKey(entity=CloudTaskEntity::class,parentColumns=["localId"],childColumns=["localId"],onDelete=ForeignKey.CASCADE)],
    indices=[Index(value=["localId","revision"],unique=true)])
data class TravelSubmission(val localId:String,val submissionId:String,val previous:String?,val target:String?,
    val context:String,val revision:Int?=null,val inputHash:String?=null,val status:String="PREPARED",val sealed:String?=null)

@Entity(tableName="travel_result",primaryKeys=["localId","resultId"],
    foreignKeys=[ForeignKey(entity=TravelSubmission::class,parentColumns=["localId","submissionId"],childColumns=["localId","submissionId"],onDelete=ForeignKey.CASCADE)],
    indices=[Index(value=["localId","submissionId"]),Index(value=["planId"],unique=true),Index(value=["localId","version"],unique=true)])
data class TravelResultRow(val localId:String,val resultId:String,val submissionId:String,val version:Int,
    val planId:String,val sha:String,val data:String,val state:String="DRAFT",val edits:String="{}",val batch:String?=null)

@Dao interface ExchangeDao {
    @Query("SELECT * FROM travel_exchange WHERE bookId=:b ORDER BY at DESC") fun history(b:String):Flow<List<ExchangeRow>>
    @Query("SELECT * FROM travel_exchange WHERE bookId=:b AND source=:source AND target=:target AND state='APPLIED' AND mode IN ('RESTORE','MERGE') ORDER BY at DESC,rowid DESC LIMIT 1")
    suspend fun previous(b:String,source:String,target:String):ExchangeRow?
    @Query("SELECT * FROM travel_exchange WHERE bookId=:b AND exportId=:id") suspend fun receipts(b:String,id:String):List<ExchangeRow>
    @Query("SELECT * FROM travel_exchange WHERE bookId=:b AND target=:target AND state='EXPORTED' AND rootHash=:root LIMIT 1")
    suspend fun exportBase(b:String,target:String,root:String):ExchangeRow?
    @Query("SELECT * FROM travel_exchange WHERE bookId=:b AND target=:target AND state='APPLIED' AND mode='RESTORE' ORDER BY at DESC,rowid DESC LIMIT 1")
    suspend fun lineage(b:String,target:String):ExchangeRow?
    @Insert suspend fun insert(row:ExchangeRow)
    @Update suspend fun update(row:ExchangeRow)
    @Query("UPDATE travel_exchange SET payload='',title='',state='PURGED' WHERE bookId=:b AND target=:target")
    suspend fun purge(b:String,target:String)
    @Query("SELECT * FROM travel_submission WHERE localId=:id ORDER BY rowid DESC LIMIT 1") suspend fun latest(id:String):TravelSubmission?
    @Insert suspend fun insert(row:TravelSubmission)
    @Update suspend fun update(row:TravelSubmission)
    @Query("SELECT EXISTS(SELECT 1 FROM travel_result WHERE planId=:id) OR EXISTS(SELECT 1 FROM travel_exchange WHERE exportId=:id)") suspend fun used(id:String):Boolean
    @Insert suspend fun insert(row:TravelResultRow)
    @Update suspend fun update(row:TravelResultRow)
    @Query("SELECT * FROM travel_result WHERE localId=:id ORDER BY version DESC") fun results(id:String):Flow<List<TravelResultRow>>
    @Query("UPDATE travel_result SET state='STALE' WHERE localId=:id AND state='DRAFT'") suspend fun stale(id:String)
    @Query("UPDATE travel_result SET state='UNDONE' WHERE batch=:batch") suspend fun undone(batch:String)
    @Query("""SELECT localId FROM travel_submission WHERE target=:target AND localId IN (SELECT localId FROM cloud_tasks WHERE bookId=:b)
        UNION SELECT r.localId FROM travel_result r JOIN travel_exchange x ON r.batch=x.id WHERE x.bookId=:b AND x.target=:target""")
    suspend fun jobs(b:String,target:String):List<String>
    @Query("DELETE FROM activities WHERE bookId=:b AND id=:a") suspend fun removeActivity(b:String,a:String)
}

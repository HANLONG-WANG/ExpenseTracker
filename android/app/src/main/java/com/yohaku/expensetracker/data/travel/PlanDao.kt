package com.yohaku.expensetracker.data.travel

import androidx.room.*
import com.yohaku.expensetracker.data.db.*

/** One immutable payload per business object. A snapshot stores only the ordered references. */
@Entity(tableName="trip_content",primaryKeys=["bookId","activityId","hash"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE)])
data class PlanContent(val bookId:String,val activityId:String,val hash:String,val payload:String)

@Entity(tableName="trip_snapshot",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE)],
    indices=[Index(value=["bookId","activityId","generation"],unique=true),Index(value=["bookId","activityId","at"])])
data class Edition(val bookId:String,val activityId:String,val id:String=uid(),val reason:String,val name:String="",
    val at:Long,val revision:Long,val generation:Long?=null,val departureAt:Long?=null,
    val dates:String="",val groupId:String?=null,val parent:String?=null,val schema:Int=1,val period:String="",val window:String="")

@Entity(tableName="trip_part",primaryKeys=["bookId","activityId","edition","kind","id"],
    foreignKeys=[
        ForeignKey(entity=Edition::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","edition"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=PlanContent::class,parentColumns=["bookId","activityId","hash"],childColumns=["bookId","activityId","hash"])],
    indices=[Index(value=["bookId","activityId","hash"]),Index(value=["bookId","activityId","edition","date","rank"])])
data class PlanPart(val bookId:String,val activityId:String,val edition:String,val kind:String,val id:String,
    val date:String?,val rank:Long,val hash:String)

@Entity(tableName="trip_reference",primaryKeys=["bookId","activityId","edition","owner","relation","target"],
    foreignKeys=[
        ForeignKey(entity=Edition::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","edition"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=Member::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","memberId"]),
        ForeignKey(entity=Asset::class,parentColumns=["bookId","id"],childColumns=["bookId","assetId"]),
        ForeignKey(entity=PlaceRevision::class,parentColumns=["bookId","placeId","id"],childColumns=["bookId","placeId","revisionId"]),
        ForeignKey(entity=AccountEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","accountId"]),
        ForeignKey(entity=CategoryEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","categoryId"])],
    indices=[Index(value=["bookId","activityId","memberId"]),Index(value=["bookId","assetId"]),
        Index(value=["bookId","placeId","revisionId"]),Index(value=["bookId","accountId"]),Index(value=["bookId","categoryId"])])
data class PlanRef(val bookId:String,val activityId:String,val edition:String,val owner:String,val relation:String,
    val target:String,val label:String,val memberId:String?=null,val assetId:String?=null,val placeId:String?=null,
    val revisionId:String?=null,val accountId:String?=null,val categoryId:String?=null)

data class StoredPart(@Embedded val part:PlanPart,val payload:String)
data class PlanPosition(val edition:String,val date:String,val id:String)

@Dao interface PlanDao {
    @Query("""SELECT edition,date,id FROM trip_part WHERE bookId=:b AND activityId=:a
        AND kind='node' AND (edition LIKE 'alt:%' OR edition LIKE 'entry:alt:%') AND date IS NOT NULL ORDER BY edition,rank""")
    suspend fun positions(b:String,a:String):List<PlanPosition>
    @Insert(onConflict=OnConflictStrategy.IGNORE) suspend fun content(rows:List<PlanContent>)
    @Upsert suspend fun save(rows:List<PlanPart>)
    @Insert suspend fun link(rows:List<PlanRef>)
    @Delete suspend fun remove(rows:List<PlanPart>)
    @Delete suspend fun unlink(rows:List<PlanRef>)
    @Insert suspend fun insert(row:Edition)
    @Delete suspend fun remove(row:Edition)
    @Query("UPDATE trip_snapshot SET window=:members WHERE bookId=:b AND activityId=:a AND id=:id AND (reason='ALT' OR id LIKE 'counterparts:%')")
    suspend fun updateWindow(b:String,a:String,id:String,members:String)
    @Query("SELECT * FROM trip_snapshot WHERE bookId=:b AND activityId=:a ORDER BY at DESC,id")
    suspend fun editions(b:String,a:String):List<Edition>
    @Query("""SELECT p.*, c.payload FROM trip_part p JOIN trip_content c USING(bookId,activityId,hash)
        WHERE p.bookId=:b AND p.activityId=:a AND p.edition=:e ORDER BY p.rank,p.id""")
    suspend fun load(b:String,a:String,e:String):List<StoredPart>
    @Query("SELECT * FROM trip_reference WHERE bookId=:b AND activityId=:a AND edition=:e")
    suspend fun refs(b:String,a:String,e:String):List<PlanRef>
    @Query("SELECT * FROM trip_reference WHERE bookId=:b AND categoryId IN (:ids) ORDER BY activityId,edition,owner")
    suspend fun categories(b:String,ids:Set<String>):List<PlanRef>
    @Query("SELECT * FROM trip_reference WHERE bookId=:b AND placeId=:p")
    suspend fun places(b:String,p:String):List<PlanRef>
    @Query("SELECT * FROM trip_reference WHERE bookId=:b AND assetId=:file")
    suspend fun assets(b:String,file:String):List<PlanRef>
    @Query("""DELETE FROM trip_content WHERE bookId=:b AND activityId=:a AND NOT EXISTS
        (SELECT 1 FROM trip_part p WHERE p.bookId=:b AND p.activityId=:a AND p.hash=trip_content.hash)""")
    suspend fun collect(b:String,a:String)
}

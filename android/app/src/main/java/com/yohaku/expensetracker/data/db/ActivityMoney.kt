package com.yohaku.expensetracker.data.db

import androidx.room.*
import com.yohaku.expensetracker.data.travel.*
import kotlinx.serialization.Serializable

@Entity(tableName="activity_split",primaryKeys=["bookId","id"],
    foreignKeys=[
        ForeignKey(entity=ActivityEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","activityId"],deferred=true),
        ForeignKey(entity=EventEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","eventId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","tripId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=FriendEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","payerFriendId"],deferred=true),
        ForeignKey(entity=CategoryEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","categoryId"],deferred=true)],
    indices=[
        Index(value=["bookId","activityId"]),
        Index(value=["bookId","tripId"]),
        Index(value=["bookId","payerFriendId"]),
        Index(value=["bookId","categoryId"]),
        Index(value=["bookId","eventId"],unique=true)])
@Serializable data class SharedPayment(val bookId:String,val id:String,
    val activityId:String,
    val eventId:String?,
    val tripId:String?,
    val payer:String,
    val payerFriendId:String?,
    val title:String,
    val date:String,
    val currency:String,
    val amountMinor:Long,
    val baseMinor:Long?,
    val categoryId:String?,
    val mode:String,
    val revision:Int=1,
    val deletedAt:Long?=null)

@Entity(tableName="activity_split_share",primaryKeys=["bookId","id"],
    foreignKeys=[
        ForeignKey(entity=SharedPayment::class,parentColumns=["bookId","id"],childColumns=["bookId","splitId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=FriendEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","friendId"],deferred=true)],
    indices=[
        Index(value=["bookId","splitId"]),
        Index(value=["bookId","friendId"]),
        Index(value=["bookId","splitId","party"],unique=true)])
@Serializable data class OwnerPart(val bookId:String,val id:String,
    val splitId:String,
    val party:String,
    val friendId:String?,
    val position:Int,
    val minor:Long,
    val baseMinor:Long?,
    val weight:String?=null)

@Entity(tableName="activity_refund",primaryKeys=["bookId","id"],
    foreignKeys=[
        ForeignKey(entity=EventEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","originalEventId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=EventEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","eventId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=TreatEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","treatId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=SharedPayment::class,parentColumns=["bookId","id"],childColumns=["bookId","splitId"],onDelete=ForeignKey.CASCADE)],
    indices=[
        Index(value=["bookId","originalEventId"]),
        Index(value=["bookId","treatId"]),
        Index(value=["bookId","splitId"]),
        Index(value=["bookId","eventId"],unique=true),
        Index(value=["bookId","originalEventId","sequence"],unique=true),
        Index(value=["bookId","treatId","sequence"],unique=true),
        Index(value=["bookId","splitId","sequence"],unique=true)])
@Serializable data class RefundRule(val bookId:String,val id:String,
    val originalEventId:String?,
    val eventId:String?,
    val treatId:String?,
    val splitId:String?,
    val method:String,
    val sequence:Long?,
    val confirmedAt:Long?,
    val amountMinor:Long,
    val baseMinor:Long,
    val date:String,
    val status:String,
    val currency:String,
    val sourceRevision:Int,
    val revision:Int=1,
    val assigned:String?=null,
    val history:String?=null,
    val target:String?=null)

@Entity(tableName="activity_refund_share",primaryKeys=["bookId","id"],
    foreignKeys=[
        ForeignKey(entity=RefundRule::class,parentColumns=["bookId","id"],childColumns=["bookId","refundId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=FriendEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","friendId"],deferred=true)],
    indices=[
        Index(value=["bookId","refundId"]),
        Index(value=["bookId","friendId"]),
        Index(value=["bookId","refundId","party"],unique=true)])
@Serializable data class RefundShare(val bookId:String,val id:String,
    val refundId:String,
    val party:String,
    val friendId:String?,
    val position:Int,
    val minor:Long,
    val baseMinor:Long)

@Entity(tableName="trip_treat_category",primaryKeys=["bookId","id"],
    foreignKeys=[
        ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=TreatEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","treatId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=CategoryEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","categoryId"],deferred=true)],
    indices=[
        Index(value=["bookId","activityId"]),
        Index(value=["bookId","categoryId"]),
        Index(value=["bookId","treatId"],unique=true)])
@Serializable data class TreatCategory(val bookId:String,val id:String,
    val activityId:String,
    val treatId:String,
    val categoryId:String)

@Entity(tableName="trip_payment",primaryKeys=["bookId","id"],
    foreignKeys=[
        ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=EventEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","eventId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=TreatEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","treatId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=SharedPayment::class,parentColumns=["bookId","id"],childColumns=["bookId","splitId"],onDelete=ForeignKey.CASCADE)],
    indices=[
        Index(value=["bookId","activityId"]),
        Index(value=["bookId","eventId"]),
        Index(value=["bookId","treatId"]),
        Index(value=["bookId","splitId"]),
        Index(value=["bookId","activeKey"],unique=true)])
@Serializable data class TripPayment(val bookId:String,val id:String,
    val activityId:String,
    val eventId:String?,
    val treatId:String?,
    val splitId:String?,
    val activeKey:String?,
    val state:String,
    val currency:String,
    val sourceRevision:Int,val originalParts:String="{}")

@Entity(tableName="trip_allocation",primaryKeys=["bookId","id"],
    foreignKeys=[
        ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=TripPayment::class,parentColumns=["bookId","id"],childColumns=["bookId","paymentId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=PlaceRevision::class,parentColumns=["bookId","id"],childColumns=["bookId","placeRevisionId"],deferred=true)],
    indices=[
        Index(value=["bookId","activityId","portionId"]),
        Index(value=["bookId","activityId"]),
        Index(value=["bookId","paymentId"]),
        Index(value=["bookId","placeRevisionId"]),
        Index(value=["bookId","paymentId","portionId"],unique=true)])
@Serializable data class CostLink(val bookId:String,val id:String,
    val activityId:String,
    val paymentId:String,
    val portionId:String,
    val costId:String,
    val originalMinor:Long,
    val orderMinor:Long,
    val orderCurrency:String,
    val baseMinor:Long?,
    val claimMinor:Long,
    val final:Boolean,
    val reason:String,
    val useDates:String,
    val cells:String,
    val revision:Int=1,
    val placeRevisionId:String?=null,
    val allocation:String="AUTO",
    val projectReserve:String?=null,
    val projectUse:Long=0)

@Entity(tableName="trip_fund_link",primaryKeys=["bookId","id"],
    foreignKeys=[
        ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=ActivityReserveEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","reserveId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=OccurrenceEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","occurrenceId"],onDelete=ForeignKey.CASCADE)],
    indices=[
        Index(value=["bookId","activityId"]),
        Index(value=["bookId","reserveId"],unique=true),
        Index(value=["bookId","occurrenceId"],unique=true)])
@Serializable data class FundLink(val bookId:String,val id:String,
    val activityId:String,
    val reserveId:String?,
    val occurrenceId:String?)

@Entity(tableName="trip_day_budget",primaryKeys=["bookId","id"],
    foreignKeys=[
        ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE)],
    indices=[
        Index(value=["bookId","activityId"]),
        Index(value=["bookId","activityId","date","basis"],unique=true)])
@Serializable data class DayOpening(val bookId:String,val id:String,
    val activityId:String,
    val date:String,
    val basis:String,
    val freeMinor:Long,
    val daysLeft:Int,
    val covered:String,
    val revision:Long,
    val estimated:Boolean)

@Entity(tableName="trip_claim_check",primaryKeys=["bookId","activityId","portionId"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE)])
data class ClaimCheck(val bookId:String,val activityId:String,val portionId:String,val decision:String,val evidence:String)

@Dao interface ActivityMoneyDao {
    @Upsert suspend fun save(row:ClaimCheck)
    @Delete suspend fun remove(row:ClaimCheck)
    @Query("SELECT * FROM trip_claim_check WHERE bookId=:b AND activityId=:a ORDER BY portionId") suspend fun checks(b:String,a:String):List<ClaimCheck>
    @Query("SELECT * FROM activity_split WHERE bookId=:b AND eventId=:e") suspend fun shared(b:String,e:String):SharedPayment?
    @Query("SELECT * FROM activity_split_share WHERE bookId=:b AND splitId=:id ORDER BY position") suspend fun parts(b:String,id:String):List<OwnerPart>
    @Upsert suspend fun save(row:SharedPayment)
    @Delete suspend fun remove(row:SharedPayment)
    @Upsert suspend fun save(row:OwnerPart)
    @Delete suspend fun remove(row:OwnerPart)
    @Upsert suspend fun save(row:RefundRule)
    @Delete suspend fun remove(row:RefundRule)
    @Upsert suspend fun save(row:RefundShare)
    @Delete suspend fun remove(row:RefundShare)
    @Query("SELECT * FROM trip_treat_category WHERE bookId=:b AND categoryId IN (:ids) ORDER BY id")
    suspend fun linkedCategories(b:String,ids:Set<String>):List<TreatCategory>
    @Upsert suspend fun save(row:TreatCategory)
    @Delete suspend fun remove(row:TreatCategory)
    @Query("SELECT * FROM trip_treat_category WHERE bookId=:b AND activityId=:a") suspend fun treatCategories(b:String,a:String):List<TreatCategory>
    @Upsert suspend fun save(row:TripPayment)
    @Delete suspend fun remove(row:TripPayment)
    @Query("SELECT * FROM trip_payment WHERE bookId=:b AND activityId=:a") suspend fun tripPayments(b:String,a:String):List<TripPayment>
    @Upsert suspend fun save(row:CostLink)
    @Delete suspend fun remove(row:CostLink)
    @Query("SELECT * FROM trip_allocation WHERE bookId=:b AND activityId=:a") suspend fun costLinks(b:String,a:String):List<CostLink>
    @Upsert suspend fun save(row:FundLink)
    @Delete suspend fun remove(row:FundLink)
    @Query("SELECT * FROM trip_fund_link WHERE bookId=:b AND activityId=:a") suspend fun fundLinks(b:String,a:String):List<FundLink>
    @Upsert suspend fun save(row:DayOpening)
    @Delete suspend fun remove(row:DayOpening)
    @Query("SELECT * FROM trip_day_budget WHERE bookId=:b AND activityId=:a") suspend fun dayOpenings(b:String,a:String):List<DayOpening>
    @Query("SELECT * FROM trip_payment WHERE bookId=:b AND (eventId=:id OR treatId=:id OR splitId=:id)")
    suspend fun source(b:String,id:String):List<TripPayment>
    @Query("SELECT * FROM trip_allocation WHERE bookId=:b AND paymentId=:id")
    suspend fun links(b:String,id:String):List<CostLink>
}

package com.yohaku.expensetracker.data.travel

import androidx.room.*
import com.yohaku.expensetracker.data.db.*

/** Indexed working relations. Version payloads never own ledger references. */
@Entity(tableName="trip_booking",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=PlaceRevision::class,parentColumns=["bookId","id"],childColumns=["bookId","revisionId"],deferred=true)],
    indices=[Index(value=["bookId","revisionId"]),
        Index(value=["bookId","activityId","state","startInstant"])])
data class BookingRow(val bookId:String,val activityId:String,val id:String,
    val title:String,
    val type:String,
    val state:String,
    val revisionId:String?,
    val startInstant:Long?,
    val endInstant:Long?)

@Entity(tableName="trip_segment",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=BookingRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","bookingId"],deferred=true),
        ForeignKey(entity=PlaceRevision::class,parentColumns=["bookId","id"],childColumns=["bookId","originRev"],deferred=true),
        ForeignKey(entity=PlaceRevision::class,parentColumns=["bookId","id"],childColumns=["bookId","destinationRev"],deferred=true)],
    indices=[Index(value=["bookId","activityId","bookingId"]),
        Index(value=["bookId","originRev"]),
        Index(value=["bookId","destinationRev"]),
        Index(value=["bookId","activityId","departure"])])
data class SegmentRow(val bookId:String,val activityId:String,val id:String,
    val bookingId:String,
    val position:Int,
    val mode:String,
    val departure:Long,
    val arrival:Long,
    val originRev:String?,
    val destinationRev:String?,
    val state:String)

@Entity(tableName="trip_stay_night",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=BookingRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","bookingId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","bookingId"]),
        Index(value=["bookId","activityId","date"]),
        Index(value=["bookId","activityId","bookingId","date"],unique=true)])
data class NightRow(val bookId:String,val activityId:String,val id:String,
    val bookingId:String,
    val date:String,
    val active:Boolean)

@Entity(tableName="trip_node",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=TripDay::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","dayId"],deferred=true),
        ForeignKey(entity=PlaceRevision::class,parentColumns=["bookId","id"],childColumns=["bookId","revisionId"],deferred=true),
        ForeignKey(entity=BookingRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","bookingId"],deferred=true),
        ForeignKey(entity=SegmentRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","segmentId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","dayId"]),
        Index(value=["bookId","revisionId"]),
        Index(value=["bookId","activityId","bookingId"]),
        Index(value=["bookId","activityId","segmentId"]),
        Index(value=["bookId","activityId","date","rank"])])
data class NodeRow(val bookId:String,val activityId:String,val id:String,
    val dayId:String?,
    val date:String?,
    val rank:Long?,
    val kind:String,
    val mode:String,
    val revisionId:String?,
    val bookingId:String?,
    val segmentId:String?,
    val startInstant:Long?,
    val endInstant:Long?,
    val duration:Int?,
    val skipped:Boolean,
    val locked:Boolean)

@Entity(tableName="trip_day_anchor",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=TripDay::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","dayId"],deferred=true),
        ForeignKey(entity=NodeRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","nodeId"],deferred=true),
        ForeignKey(entity=BookingRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","bookingId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","dayId"]),
        Index(value=["bookId","activityId","nodeId"]),
        Index(value=["bookId","activityId","bookingId"]),
        Index(value=["bookId","activityId","dayId","side"],unique=true)])
data class AnchorRow(val bookId:String,val activityId:String,val id:String,
    val dayId:String,
    val side:String,
    val policy:String,
    val nodeId:String?,
    val bookingId:String?)

@Entity(tableName="trip_leg",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=NodeRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","fromNode"],deferred=true),
        ForeignKey(entity=NodeRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","toNode"],deferred=true),
        ForeignKey(entity=BookingRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","bookingId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","fromNode"]),
        Index(value=["bookId","activityId","toNode"]),
        Index(value=["bookId","activityId","bookingId"]),
        Index(value=["bookId","activityId","pairKey"],unique=true)])
data class LegRow(val bookId:String,val activityId:String,val id:String,
    val fromNode:String?,
    val toNode:String?,
    val pairKey:String?,
    val mode:String,
    val duration:Int?,
    val meters:Int?,
    val walk:Int?,
    val waitMinutes:Int,
    val buffer:Int,
    val bookingId:String?)

@Entity(tableName="trip_ticket",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=BookingRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","bookingId"],deferred=true),
        ForeignKey(entity=AccountEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","accountId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","bookingId"]),
        Index(value=["bookId","accountId"]),
        Index(value=["bookId","activityId","state","validFrom"])])
data class TicketRow(val bookId:String,val activityId:String,val id:String,
    val bookingId:String?,
    val name:String,
    val type:String,
    val state:String,
    val accountId:String?,
    val validFrom:Long?,
    val validTo:Long?)

@Entity(tableName="trip_ticket_proof",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=TicketRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","ticketId"],deferred=true),
        ForeignKey(entity=Asset::class,parentColumns=["bookId","id"],childColumns=["bookId","assetId"],deferred=true),
        ForeignKey(entity=Member::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","memberId"],deferred=true),
        ForeignKey(entity=SegmentRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","segmentId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","ticketId"]),
        Index(value=["bookId","assetId"]),
        Index(value=["bookId","activityId","memberId"]),
        Index(value=["bookId","activityId","segmentId"])])
data class ProofRow(val bookId:String,val activityId:String,val id:String,
    val ticketId:String,
    val assetId:String,
    val memberId:String?,
    val segmentId:String?,
    val page:Int)

@Entity(tableName="trip_pass_use",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=TicketRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","ticketId"],deferred=true),
        ForeignKey(entity=Member::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","memberId"],deferred=true),
        ForeignKey(entity=SegmentRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","segmentId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","ticketId"]),
        Index(value=["bookId","activityId","memberId"]),
        Index(value=["bookId","activityId","segmentId"]),
        Index(value=["bookId","activityId","memberId","segmentId"],unique=true)])
data class PassUseRow(val bookId:String,val activityId:String,val id:String,
    val ticketId:String,
    val memberId:String,
    val segmentId:String,
    val normalFare:Long?,
    val supplement:Long?,
    val currency:String?,
    val usedAt:Long?)

@Entity(tableName="trip_cost",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=CategoryEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","categoryId"],deferred=true)],
    indices=[Index(value=["bookId","categoryId"]),
        Index(value=["bookId","activityId","sourceKey"],unique=true)])
data class CostRow(val bookId:String,val activityId:String,val id:String,
    val sourceKey:String,
    val title:String,
    val categoryId:String?,
    val stage:String,
    val activeQuoteId:String)

@Entity(tableName="trip_cost_target",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=CostRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","costId"],deferred=true),
        ForeignKey(entity=NodeRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","nodeId"],deferred=true),
        ForeignKey(entity=LegRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","legId"],deferred=true),
        ForeignKey(entity=BookingRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","bookingId"],deferred=true),
        ForeignKey(entity=SegmentRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","segmentId"],deferred=true),
        ForeignKey(entity=NightRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","nightId"],deferred=true),
        ForeignKey(entity=TicketRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","ticketId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","costId"]),
        Index(value=["bookId","activityId","nodeId"]),
        Index(value=["bookId","activityId","legId"]),
        Index(value=["bookId","activityId","bookingId"]),
        Index(value=["bookId","activityId","segmentId"]),
        Index(value=["bookId","activityId","nightId"]),
        Index(value=["bookId","activityId","ticketId"]),
        Index(value=["bookId","activityId","targetKey"])])
data class CostTargetRow(val bookId:String,val activityId:String,val id:String,
    val costId:String,
    val targetKey:String,
    val role:String,
    val nodeId:String?,
    val legId:String?,
    val bookingId:String?,
    val segmentId:String?,
    val nightId:String?,
    val ticketId:String?)

@Entity(tableName="trip_rate_quote",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE)],
    indices=[Index(value=["bookId","activityId","original","base","date"])])
data class RateRow(val bookId:String,val activityId:String,val id:String,
    val original:String,
    val base:String,
    val decimal:String,
    val date:String,
    val source:String,
    val observedAt:Long)

@Entity(tableName="trip_quote",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=CostRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","costId"],deferred=true),
        ForeignKey(entity=RateRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","rateId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","costId"]),
        Index(value=["bookId","activityId","rateId"])])
data class QuoteRow(val bookId:String,val activityId:String,val id:String,
    val costId:String,
    val unitMinor:Long?,
    val currency:String?,
    val count:Int,
    val perPerson:Boolean,
    val payerMode:String,
    val rateId:String?,
    val createdAt:Long)

@Entity(tableName="trip_obligation",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=CostRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","costId"],deferred=true),
        ForeignKey(entity=QuoteRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","quoteId"],deferred=true),
        ForeignKey(entity=Member::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","payerId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","costId"]),
        Index(value=["bookId","activityId","quoteId"]),
        Index(value=["bookId","activityId","payerId"]),
        Index(value=["bookId","activityId","state","dueInstant"])])
data class ObligationRow(val bookId:String,val activityId:String,val id:String,
    val costId:String,
    val quoteId:String,
    val payerId:String?,
    val kind:String,
    val minor:Long?,
    val dueInstant:Long?,
    val state:String)

@Entity(tableName="trip_expected_share",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=ObligationRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","obligationId"],deferred=true),
        ForeignKey(entity=Member::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","memberId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","obligationId"]),
        Index(value=["bookId","activityId","memberId"]),
        Index(value=["bookId","activityId","obligationId","memberId"],unique=true)])
data class ShareRow(val bookId:String,val activityId:String,val id:String,
    val obligationId:String,
    val memberId:String,
    val position:Int,
    val minor:Long)

@Entity(tableName="trip_paid_claim",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=ObligationRow::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","obligationId"],deferred=true),
        ForeignKey(entity=Member::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","payerId"],deferred=true)],
    indices=[Index(value=["bookId","activityId","obligationId"]),
        Index(value=["bookId","activityId","payerId"])])
data class ClaimRow(val bookId:String,val activityId:String,val id:String,
    val obligationId:String,
    val payerId:String?,
    val paidDate:String?,
    val minor:Long,
    val state:String)

@Dao interface PlanRowsDao {
    @Query("SELECT * FROM trip_booking WHERE bookId=:b AND activityId=:a")
    suspend fun readBooking(b:String,a:String):List<BookingRow>
    @Upsert suspend fun saveBooking(rows:List<BookingRow>)
    @Delete suspend fun removeBooking(rows:List<BookingRow>)

    @Query("SELECT * FROM trip_segment WHERE bookId=:b AND activityId=:a")
    suspend fun readSegment(b:String,a:String):List<SegmentRow>
    @Upsert suspend fun saveSegment(rows:List<SegmentRow>)
    @Delete suspend fun removeSegment(rows:List<SegmentRow>)

    @Query("SELECT * FROM trip_stay_night WHERE bookId=:b AND activityId=:a")
    suspend fun readNight(b:String,a:String):List<NightRow>
    @Upsert suspend fun saveNight(rows:List<NightRow>)
    @Delete suspend fun removeNight(rows:List<NightRow>)

    @Query("SELECT * FROM trip_node WHERE bookId=:b AND activityId=:a")
    suspend fun readNode(b:String,a:String):List<NodeRow>
    @Upsert suspend fun saveNode(rows:List<NodeRow>)
    @Delete suspend fun removeNode(rows:List<NodeRow>)

    @Query("SELECT * FROM trip_day_anchor WHERE bookId=:b AND activityId=:a")
    suspend fun readAnchor(b:String,a:String):List<AnchorRow>
    @Upsert suspend fun saveAnchor(rows:List<AnchorRow>)
    @Delete suspend fun removeAnchor(rows:List<AnchorRow>)

    @Query("SELECT * FROM trip_leg WHERE bookId=:b AND activityId=:a")
    suspend fun readLeg(b:String,a:String):List<LegRow>
    @Upsert suspend fun saveLeg(rows:List<LegRow>)
    @Delete suspend fun removeLeg(rows:List<LegRow>)

    @Query("SELECT * FROM trip_ticket WHERE bookId=:b AND activityId=:a")
    suspend fun readTicket(b:String,a:String):List<TicketRow>
    @Upsert suspend fun saveTicket(rows:List<TicketRow>)
    @Delete suspend fun removeTicket(rows:List<TicketRow>)

    @Query("SELECT * FROM trip_ticket_proof WHERE bookId=:b AND activityId=:a")
    suspend fun readProof(b:String,a:String):List<ProofRow>
    @Upsert suspend fun saveProof(rows:List<ProofRow>)
    @Delete suspend fun removeProof(rows:List<ProofRow>)

    @Query("SELECT * FROM trip_pass_use WHERE bookId=:b AND activityId=:a")
    suspend fun readPassUse(b:String,a:String):List<PassUseRow>
    @Upsert suspend fun savePassUse(rows:List<PassUseRow>)
    @Delete suspend fun removePassUse(rows:List<PassUseRow>)

    @Query("SELECT * FROM trip_cost WHERE bookId=:b AND activityId=:a")
    suspend fun readCost(b:String,a:String):List<CostRow>
    @Upsert suspend fun saveCost(rows:List<CostRow>)
    @Delete suspend fun removeCost(rows:List<CostRow>)

    @Query("SELECT * FROM trip_cost_target WHERE bookId=:b AND activityId=:a")
    suspend fun readCostTarget(b:String,a:String):List<CostTargetRow>
    @Upsert suspend fun saveCostTarget(rows:List<CostTargetRow>)
    @Delete suspend fun removeCostTarget(rows:List<CostTargetRow>)

    @Query("SELECT * FROM trip_rate_quote WHERE bookId=:b AND activityId=:a")
    suspend fun readRate(b:String,a:String):List<RateRow>
    @Upsert suspend fun saveRate(rows:List<RateRow>)
    @Delete suspend fun removeRate(rows:List<RateRow>)

    @Query("SELECT * FROM trip_quote WHERE bookId=:b AND activityId=:a")
    suspend fun readQuote(b:String,a:String):List<QuoteRow>
    @Upsert suspend fun saveQuote(rows:List<QuoteRow>)
    @Delete suspend fun removeQuote(rows:List<QuoteRow>)

    @Query("SELECT * FROM trip_obligation WHERE bookId=:b AND activityId=:a")
    suspend fun readObligation(b:String,a:String):List<ObligationRow>
    @Upsert suspend fun saveObligation(rows:List<ObligationRow>)
    @Delete suspend fun removeObligation(rows:List<ObligationRow>)

    @Query("SELECT * FROM trip_expected_share WHERE bookId=:b AND activityId=:a")
    suspend fun readShare(b:String,a:String):List<ShareRow>
    @Upsert suspend fun saveShare(rows:List<ShareRow>)
    @Delete suspend fun removeShare(rows:List<ShareRow>)

    @Query("SELECT * FROM trip_paid_claim WHERE bookId=:b AND activityId=:a")
    suspend fun readClaim(b:String,a:String):List<ClaimRow>
    @Upsert suspend fun saveClaim(rows:List<ClaimRow>)
    @Delete suspend fun removeClaim(rows:List<ClaimRow>)

}

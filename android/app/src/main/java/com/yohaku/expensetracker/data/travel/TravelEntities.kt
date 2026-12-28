package com.yohaku.expensetracker.data.travel

import androidx.room.*
import com.yohaku.expensetracker.data.db.*
import java.util.UUID

internal fun uid() = UUID.randomUUID().toString()

@Entity(tableName="trip", primaryKeys=["bookId","activityId"],
    foreignKeys=[ForeignKey(entity=ActivityEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","activityId"])],
    indices=[Index(value=["bookId","tripUuid"],unique=true),Index(value=["bookId","enabled","activityId"])])
data class Trip(
    val bookId:String, val activityId:String, val tripUuid:String=uid(), val enabled:Boolean=true,
    val revision:Long=1, val planRev:Long=1, val reviewedStart:String, val reviewedEnd:String,
    val defaultZone:String, val budgetBasis:String, val defaultMode:String="TRANSIT",
    val startTime:String?=null, val stayMinutes:Int?=null, val walkLimit:Int?=null,
    val walkPreference:String="NORMAL", val coverKind:String="ART", val updatedAt:Long,
    @ColumnInfo(defaultValue="1") val generation:Long=1,
    @ColumnInfo(defaultValue="'PENDING'") val baseline:String="PENDING",
    val baselineId:String?=null,val departureAt:Long?=null,
    @ColumnInfo(defaultValue="0") val departed:Boolean=false
)

@Entity(tableName="travel_city",primaryKeys=["bookId","id"],
    foreignKeys=[ForeignKey(entity=BookEntity::class,parentColumns=["id"],childColumns=["bookId"])],
    indices=[Index(value=["bookId","source","sourceCityKey"],unique=true),
        Index(value=["bookId","uid"],unique=true),Index(value=["bookId","country","region","name"])])
@kotlinx.serialization.Serializable
data class City(
    val bookId:String, val id:String=uid(), val uid:String=uid(), val name:String, val country:String,
    val region:String="", val zoneId:String, val aliases:String="", val source:String="USER",
    val sourceCityKey:String?=null, val latE7:Int?=null, val lngE7:Int?=null,
    val coordSource:String?=null, val coordLicense:String?=null, val coordVersion:String?=null,
    val coordUses:String="", val attribution:String?=null, val verifiedAt:Long?=null, val rev:Long=1
)

@Entity(tableName="trip_destination",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=City::class,parentColumns=["bookId","id"],childColumns=["bookId","cityId"])],
    indices=[Index(value=["bookId","activityId","position"],unique=true),Index(value=["bookId","activityId","uid"],unique=true),
        Index(value=["bookId","cityId","activityId"])])
data class Destination(val bookId:String,val activityId:String,val cityId:String,val position:Int,
    val id:String=uid(),val uid:String=uid(),val rev:Long=1)

@Entity(tableName="trip_member",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=FriendEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","friendId"])],
    indices=[Index(value=["bookId","activityId","identityKey"],unique=true),Index(value=["bookId","activityId","uid"],unique=true),
        Index(value=["bookId","activityId","friendId"],unique=true),Index(value=["bookId","friendId","activityId"])])
data class Member(val bookId:String,val activityId:String,val identityKey:String,val position:Int,
    val kind:String,val friendId:String?=null,val active:Boolean=true,val id:String=uid(),val uid:String=uid(),
    val alias:String?=null,val rev:Long=1)

@Entity(tableName="trip_day",primaryKeys=["bookId","activityId","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=Destination::class,parentColumns=["bookId","activityId","id"],childColumns=["bookId","activityId","destinationId"])],
    indices=[Index(value=["bookId","activityId","date"],unique=true),Index(value=["bookId","activityId","uid"],unique=true),
        Index(value=["bookId","activityId","destinationId"])])
data class TripDay(val bookId:String,val activityId:String,val date:String,val zoneId:String,
    val destinationId:String?=null,val held:Boolean=false,val id:String=uid(),val uid:String=uid(),val rev:Long=1)

@Entity(tableName="trip_home",primaryKeys=["bookId"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","selectedActivityId"],onDelete=ForeignKey.CASCADE)],
    indices=[Index(value=["bookId","selectedActivityId"])])
data class TripHome(val bookId:String,val selectedActivityId:String,val mode:String,val rev:Long=1)

@Entity(tableName="known_missing_file",primaryKeys=["bookId","fileId"],
    foreignKeys=[ForeignKey(entity=FileBlobEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","fileId"],onDelete=ForeignKey.CASCADE)])
data class KnownMissingFile(val bookId:String,val fileId:String,val path:String,val size:Long,
    val checksum:String,val reason:String,val confirmedAt:Long)

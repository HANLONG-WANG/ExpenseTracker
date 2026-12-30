package com.yohaku.expensetracker.data.travel

import androidx.room.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.serialization.Serializable

@Serializable data class Preference(
    val liked:Boolean=false,val priority:Int=0,val minutes:Int?=null,@Embedded val estimate:TravelPrice?=null,
    val priceUnit:String="TOTAL",val partySize:Int?=null,val reservation:String="",val note:String=""
) {
    fun validate(){
        require(priority in 0..3 && (minutes==null || minutes>0) && (partySize==null || partySize>0) &&
            priceUnit in setOf("TOTAL","PERSON")){"请核对停留时间和人数 / 滞在時間と人数を確認してください"}
    }
}

@Entity(tableName="travel_place",primaryKeys=["bookId","id"],
    foreignKeys=[ForeignKey(entity=BookEntity::class,parentColumns=["id"],childColumns=["bookId"]),
        ForeignKey(entity=City::class,parentColumns=["bookId","id"],childColumns=["bookId","cityId"])],
    indices=[Index(value=["bookId","uid"],unique=true),Index(value=["bookId","cityId"]),Index(value=["bookId","state","priority"])])
data class Place(val bookId:String,val id:String=uid(),val uid:String=uid(),val cityId:String?=null,
    val state:String="SAVED",@Embedded val preference:Preference=Preference(),val currentRevisionId:String,
    val rev:Long=1,val updatedAt:Long)

@Entity(tableName="travel_place_link",primaryKeys=["bookId","placeId","revisionId","service"],
    foreignKeys=[ForeignKey(entity=PlaceRevision::class,parentColumns=["bookId","placeId","id"],
        childColumns=["bookId","placeId","revisionId"],onDelete=ForeignKey.CASCADE)])
data class FacilityLink(val bookId:String,val placeId:String,val revisionId:String,val service:String,
    val url:String,val confirmedAt:Long)

@Serializable data class PlaceFields(val name:String,val localName:String="",val category:String="",val address:String="",
    val latE7:Int?=null,val lngE7:Int?=null,val phone:String="",val website:String="",val mapUri:String="",val hours:String="",
    val closed:String="",val guide:String="") {
    fun values()=mapOf("name" to name,"localName" to localName,"category" to category,"address" to address,
        "coordinates" to latE7?.let{"$it,$lngE7"},"phone" to phone,"website" to website,"mapUri" to mapUri,
        "hours" to hours,"closed" to closed,"guide" to guide).mapNotNull{(k,v)->v?.takeIf{it.isNotBlank()}?.let{k to it}}.toMap()
    fun validate(){
        require(name.isNotBlank()){"请填地点名 / 場所の名前を入力してください"}
        require((latE7==null)==(lngE7==null) && (latE7==null||latE7 in -900000000..900000000 && lngE7!! in -1800000000..1800000000))
    }
}
@Entity(tableName="travel_place_revision",primaryKeys=["bookId","id"],
    foreignKeys=[ForeignKey(entity=Place::class,parentColumns=["bookId","id"],childColumns=["bookId","placeId"],onDelete=ForeignKey.CASCADE)],
    indices=[Index(value=["bookId","placeId","seq"],unique=true),Index(value=["bookId","placeId","id"],unique=true)])
data class PlaceRevision(val bookId:String,val id:String=uid(),val placeId:String,val seq:Int,
    @Embedded val fields:PlaceFields,val recordedAt:Long)

@Entity(tableName="travel_field_source",primaryKeys=["bookId","revisionId","fieldPath"],
    foreignKeys=[ForeignKey(entity=PlaceRevision::class,parentColumns=["bookId","id"],childColumns=["bookId","revisionId"],onDelete=ForeignKey.CASCADE)])
data class FieldSource(val bookId:String,val revisionId:String,val fieldPath:String,val origin:String,
    val acquiredAt:Long,val attribution:String,val uses:String,val licenseVersion:String,val providerRef:String?=null)

@Entity(tableName="travel_place_merchant",primaryKeys=["bookId","placeId","matchKey"],
    foreignKeys=[ForeignKey(entity=Place::class,parentColumns=["bookId","id"],childColumns=["bookId","placeId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=MerchantEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","merchantId"]),
        ForeignKey(entity=MerchantLocationEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","locationId"])],
    indices=[Index(value=["bookId","locationId"],unique=true),Index(value=["bookId","merchantId"])])
data class PlaceMerchant(val bookId:String,val placeId:String,val merchantId:String,val locationId:String?,
    val matchKey:String=locationId?.let{"L:$it"}?:"M:$merchantId",val confirmedAt:Long)

@Entity(tableName="trip_favorite",primaryKeys=["bookId","activityId","placeId"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=Place::class,parentColumns=["bookId","id"],childColumns=["bookId","placeId"])],
    indices=[Index(value=["bookId","placeId","activityId"]),Index(value=["bookId","activityId","uid"],unique=true)])
data class Favorite(val bookId:String,val activityId:String,val placeId:String,val uid:String=uid(),
    @Embedded val preference:Preference,val rev:Long=1,val updatedAt:Long)

/** Scope is an explicit non-null tag key. A nullable composite FK only targets a trip for trip tags. */
@Entity(tableName="travel_tag",primaryKeys=["bookId","scope","placeId","kind","normalized"],
    foreignKeys=[ForeignKey(entity=Place::class,parentColumns=["bookId","id"],childColumns=["bookId","placeId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=Favorite::class,parentColumns=["bookId","activityId","placeId"],childColumns=["bookId","activityId","placeId"],onDelete=ForeignKey.CASCADE)],
    indices=[Index(value=["bookId","activityId","placeId"]),Index(value=["bookId","placeId"]),Index(value=["bookId","scope","kind","normalized"])])
data class PlaceTag(val bookId:String,val activityId:String?,val placeId:String,val kind:String,val label:String,
    val normalized:String=label.lowercase(),val scope:String=activityId.orEmpty())

/** A personal visit has no trip FK. The explicit scope keeps visit ids unique within each trip or the library. */
@Entity(tableName="trip_visit",primaryKeys=["bookId","scope","id"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=City::class,parentColumns=["bookId","id"],childColumns=["bookId","cityId"]),
        ForeignKey(entity=PlaceRevision::class,parentColumns=["bookId","placeId","id"],childColumns=["bookId","placeId","revisionId"])],
    indices=[Index(value=["bookId","scope","uid"],unique=true),Index(value=["bookId","activityId"]),Index(value=["bookId","cityId"]),
        Index(value=["bookId","placeId","revisionId"]),Index(value=["bookId","placeId","confirmedAt"])])
data class Visit(val bookId:String,val activityId:String?,val id:String=uid(),val uid:String=uid(),
    val placeId:String,val revisionId:String,val cityId:String?,val date:String,val zoneId:String,
    val note:String,val confirmedAt:Long,val rev:Long=1,val scope:String=activityId.orEmpty())

/** A logical owner is distinct from byte identity. Multiple owners may refer to the same blob. */
@Entity(tableName="travel_asset",primaryKeys=["bookId","id"],
    foreignKeys=[ForeignKey(entity=BookEntity::class,parentColumns=["id"],childColumns=["bookId"]),
        ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE),
        ForeignKey(entity=Place::class,parentColumns=["bookId","id"],childColumns=["bookId","placeId"]),
        ForeignKey(entity=FileBlobEntity::class,parentColumns=["bookId","id"],childColumns=["bookId","fileId"])],
    indices=[Index(value=["bookId","fileId"]),Index(value=["bookId","activityId","date"]),Index(value=["bookId","placeId"]),
        Index(value=["bookId","requestId","position"],unique=true),Index(value=["bookId","uid"],unique=true)])
data class Asset(val bookId:String,val id:String=uid(),val uid:String=uid(),val fileId:String?,val text:String?,
    val activityId:String?,val placeId:String?,val date:String?,val kind:String,val originalName:String,val mime:String,
    val origin:String,val uses:String,val attribution:String,val sensitive:Boolean=true,val createdAt:Long,
    val requestId:String,val position:Int,val rev:Long=1)

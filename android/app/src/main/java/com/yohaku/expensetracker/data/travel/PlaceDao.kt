package com.yohaku.expensetracker.data.travel

import androidx.room.*
import com.yohaku.expensetracker.data.db.FileBlobEntity
import kotlinx.coroutines.flow.Flow

data class PlaceItem(@Embedded val place:Place,@Embedded val fields:PlaceFields)

data class TravelCounts(val trips:Int,val places:Int,val assets:Int)
@Dao interface PlaceDao {
    @Query("SELECT * FROM travel_place_alias WHERE bookId=:b")
    fun aliases(b:String):Flow<List<PlaceAlias>>
    @Query("SELECT canonicalId FROM travel_place_alias WHERE bookId=:b AND oldId=:id")
    suspend fun alias(b:String,id:String):String?
    @Query("SELECT EXISTS(SELECT 1 FROM travel_place_alias WHERE bookId=:b AND (oldId=:id OR canonicalId=:id))")
    suspend fun hasAlias(b:String,id:String):Boolean
    @Query("UPDATE travel_place_alias SET canonicalId=:root WHERE bookId=:b AND canonicalId=:old")
    suspend fun retarget(b:String,old:String,root:String)
    @Insert suspend fun alias(row:PlaceAlias)
    @Query("SELECT * FROM trip_visit WHERE bookId=:b AND (placeId=:root OR placeId IN (SELECT oldId FROM travel_place_alias WHERE bookId=:b AND canonicalId=:root)) ORDER BY date DESC,confirmedAt DESC")
    fun familyVisits(b:String,root:String):Flow<List<Visit>>
    @Query("SELECT * FROM travel_place_revision WHERE bookId=:b AND (placeId=:root OR placeId IN (SELECT oldId FROM travel_place_alias WHERE bookId=:b AND canonicalId=:root)) ORDER BY recordedAt DESC,seq DESC")
    fun familyVersions(b:String,root:String):Flow<List<PlaceRevision>>
    @Query("SELECT DISTINCT COALESCE(a.canonicalId,v.placeId) FROM trip_visit v LEFT JOIN travel_place_alias a ON v.bookId=a.bookId AND v.placeId=a.oldId WHERE v.bookId=:b AND (:trip IS NULL OR v.activityId=:trip)")
    fun familyVisited(b:String,trip:String?):Flow<List<String>>
    @Query("SELECT * FROM travel_tag WHERE bookId=:b AND placeId=:p ORDER BY scope,kind,normalized")
    suspend fun allTags(b:String,p:String):List<PlaceTag>
    @Query("SELECT * FROM travel_listing WHERE bookId=:b AND externalId=:external AND activeId IS NULL ORDER BY placeId,generation")
    suspend fun former(b:String,external:String):List<Listing>
    @Upsert suspend fun save(listing:Listing)
    @Upsert suspend fun save(detail:OnlineDetail)
    @Query("SELECT * FROM travel_listing WHERE bookId=:b AND activePlace=:p") suspend fun listing(b:String,p:String):Listing?
    @Query("SELECT * FROM travel_listing WHERE bookId=:b AND activePlace IS NOT NULL") fun listings(b:String):Flow<List<Listing>>
    @Query("SELECT * FROM travel_listing WHERE bookId=:b AND activeId=:id") suspend fun byGoogle(b:String,id:String):Listing?
    @Query("SELECT * FROM travel_place_detail WHERE bookId=:b AND revisionId=:r") suspend fun detail(b:String,r:String):OnlineDetail?
    @Query("SELECT * FROM travel_field_source WHERE bookId=:b AND fieldPath='coordinates'") fun coords(b:String):Flow<List<FieldSource>>
    @Query("SELECT EXISTS(SELECT 1 FROM travel_asset WHERE requestId=:id)") suspend fun hasRequest(id:String):Boolean
    @Query("""SELECT (SELECT COUNT(*) FROM trip WHERE bookId=:b) AS trips,
        (SELECT COUNT(*) FROM travel_place WHERE bookId=:b) AS places,
        (SELECT COUNT(*) FROM travel_asset WHERE bookId=:b) AS assets""")
    suspend fun bookCounts(b:String):TravelCounts
    @Query("""SELECT p.*,r.name,r.localName,r.category,r.address,r.latE7,r.lngE7,r.phone,r.website,r.mapUri,r.hours,r.closed,r.guide
        FROM travel_place p JOIN travel_place_revision r ON p.bookId=r.bookId AND p.id=r.placeId AND p.currentRevisionId=r.id
        WHERE p.bookId=:b AND (:historical OR NOT EXISTS(SELECT 1 FROM travel_place_alias a
        WHERE a.bookId=p.bookId AND a.oldId=p.id)) ORDER BY p.updatedAt DESC""")
    fun library(b:String,historical:Boolean=true):Flow<List<PlaceItem>>
    @Query("SELECT COALESCE(MAX(seq),0)+1 FROM travel_place_revision WHERE bookId=:b AND placeId=:p")
    suspend fun nextSeq(b:String,p:String):Int
    @Query("SELECT * FROM travel_place WHERE bookId=:b AND id=:id") suspend fun get(b:String,id:String):Place?
    @Upsert suspend fun save(place:Place)
    @Upsert suspend fun save(link:FacilityLink)
    @Query("SELECT * FROM travel_place_link WHERE bookId=:b AND url=:url") suspend fun knownLinks(b:String,url:String):List<FacilityLink>
    @Query("SELECT * FROM travel_place_link WHERE bookId=:b AND placeId=:p AND revisionId=:r AND service=:service")
    suspend fun link(b:String,p:String,r:String,service:String):FacilityLink?
    @Delete suspend fun delete(place:Place)
    @Query("SELECT * FROM travel_place_revision WHERE bookId=:b AND id IN (:ids)")
    suspend fun pinned(b:String,ids:List<String>):List<PlaceRevision>
    @Query("SELECT * FROM travel_place_revision WHERE bookId=:b AND placeId=:p ORDER BY seq DESC") fun revisions(b:String,p:String):Flow<List<PlaceRevision>>
    @Query("SELECT * FROM travel_field_source WHERE bookId=:b AND revisionId=:r") suspend fun sources(b:String,r:String):List<FieldSource>
    @Insert suspend fun insert(revision:PlaceRevision)
    @Insert suspend fun insert(sources:List<FieldSource>)
    @Query("SELECT * FROM trip_favorite WHERE bookId=:b AND activityId=:a ORDER BY updatedAt DESC") fun favorites(b:String,a:String):Flow<List<Favorite>>
    @Query("SELECT * FROM trip_favorite WHERE bookId=:b AND placeId=:p") suspend fun holders(b:String,p:String):List<Favorite>
    @Upsert suspend fun save(favorite:Favorite)
    @Delete suspend fun remove(favorite:Favorite)
    @Query("SELECT * FROM travel_tag WHERE bookId=:b AND scope=:scope") fun tags(b:String,scope:String):Flow<List<PlaceTag>>
    @Query("DELETE FROM travel_tag WHERE bookId=:b AND scope=:scope AND placeId=:p") suspend fun clearTags(b:String,scope:String,p:String)
    @Insert suspend fun tag(tags:List<PlaceTag>)
    @Query("SELECT * FROM travel_place_merchant WHERE bookId=:b AND locationId=:location") suspend fun linked(b:String,location:String):PlaceMerchant?
    @Query("SELECT * FROM travel_place_merchant WHERE bookId=:b AND placeId=:p") suspend fun links(b:String,p:String):List<PlaceMerchant>
    @Insert suspend fun link(link:PlaceMerchant)
    @Delete suspend fun unlink(link:PlaceMerchant)
    @Query("SELECT * FROM trip_visit WHERE bookId=:b AND placeId=:p ORDER BY date DESC,confirmedAt DESC") fun visits(b:String,p:String):Flow<List<Visit>>
    @Query("SELECT DISTINCT placeId FROM trip_visit WHERE bookId=:b AND (:a IS NULL OR activityId=:a)") fun visited(b:String,a:String?):Flow<List<String>>
    @Query("SELECT COUNT(*) FROM trip_visit WHERE bookId=:b AND activityId=:a") suspend fun visitCount(b:String,a:String):Int
    @Insert suspend fun visit(visit:Visit)
    @Delete suspend fun remove(visit:Visit)
    @Query("SELECT * FROM travel_asset WHERE bookId=:b AND activityId IS :a ORDER BY createdAt DESC,position") fun assets(b:String,a:String?):Flow<List<Asset>>
    @Query("SELECT * FROM travel_asset WHERE bookId=:b AND (placeId=:root OR placeId IN (SELECT oldId FROM travel_place_alias WHERE bookId=:b AND canonicalId=:root))")
    suspend fun familyAssets(b:String,root:String):List<Asset>
    @Query("SELECT * FROM travel_asset WHERE bookId=:b AND placeId=:p") suspend fun placeAssets(b:String,p:String):List<Asset>
    @Query("SELECT * FROM travel_asset WHERE bookId=:b AND fileId=:file") suspend fun fileHolders(b:String,file:String):List<Asset>
    @Query("SELECT * FROM travel_asset WHERE bookId=:b AND requestId=:request ORDER BY position") suspend fun request(b:String,request:String):List<Asset>
    @Query("SELECT * FROM file_blobs WHERE bookId=:b AND checksum=:hash AND size=:size") suspend fun sameBytes(b:String,hash:String,size:Long):List<FileBlobEntity>
    @Insert suspend fun attach(asset:Asset)
    @Delete suspend fun remove(asset:Asset)
}

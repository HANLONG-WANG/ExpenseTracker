package com.yohaku.expensetracker.data.travel

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface TravelDao {
    @Query("SELECT * FROM trip WHERE bookId=:b") fun observeTrips(b:String):Flow<List<Trip>>
    @Query("SELECT * FROM trip WHERE bookId=:b AND activityId=:a") suspend fun trip(b:String,a:String):Trip?
    @Upsert suspend fun save(trip:Trip)
    @Query("DELETE FROM trip WHERE bookId=:b AND activityId=:a") suspend fun purge(b:String,a:String)
    @Query("SELECT * FROM travel_city WHERE bookId=:b ORDER BY name") fun cities(b:String):Flow<List<City>>
    @Query("SELECT * FROM travel_city WHERE bookId=:b AND id=:id") suspend fun city(b:String,id:String):City?
    @Upsert suspend fun save(city:City)
    @Query("SELECT * FROM trip_destination WHERE bookId=:b AND activityId=:a ORDER BY position") suspend fun destinations(b:String,a:String):List<Destination>
    @Query("DELETE FROM trip_destination WHERE bookId=:b AND activityId=:a AND id=:id") suspend fun removeDestination(b:String,a:String,id:String)
    @Query("UPDATE trip_destination SET position=-position-1 WHERE bookId=:b AND activityId=:a") suspend fun releasePositions(b:String,a:String)
    @Upsert suspend fun save(destination:Destination)
    @Query("SELECT * FROM trip_member WHERE bookId=:b AND activityId=:a ORDER BY position,id") suspend fun members(b:String,a:String):List<Member>
    @Upsert suspend fun save(member:Member)
    @Query("SELECT * FROM trip_day WHERE bookId=:b AND activityId=:a ORDER BY date") suspend fun days(b:String,a:String):List<TripDay>
    @Upsert suspend fun save(day:TripDay)
    @Query("SELECT * FROM trip_home WHERE bookId=:b") fun home(b:String):Flow<TripHome?>
    @Upsert suspend fun save(home:TripHome)
    @Query("DELETE FROM trip_home WHERE bookId=:b AND (:a IS NULL OR selectedActivityId=:a)") suspend fun resetHome(b:String,a:String?=null)
    @Query("SELECT * FROM known_missing_file") suspend fun missing():List<KnownMissingFile>
    @Upsert suspend fun mark(file:KnownMissingFile)
    @Delete suspend fun clear(file:KnownMissingFile)
}

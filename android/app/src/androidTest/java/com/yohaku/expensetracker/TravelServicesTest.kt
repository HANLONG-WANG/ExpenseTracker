package com.yohaku.expensetracker

import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.backup.*
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.travel.transit.*
import com.yohaku.expensetracker.data.travel.usage.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.*
import java.util.UUID
import okhttp3.HttpUrl.Companion.toHttpUrl

class TravelServicesTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun reservationsAndRetry()=runBlocking<Unit> {
        val file=File(context.cacheDir,UUID.randomUUID().toString())
        val sku=Sku.ROUTE_ENTERPRISE
        val c=UsageCharge(sku)
        val clock=Clock.fixed(Instant.parse("2027-01-01T07:59:59Z"),ZoneOffset.UTC)
        TravelMeter(file,clock,routesEnabled=false).use { meter->
            assertThrows(UsageDenied::class.java){meter.call(c){}}
        }
        TravelMeter(file,clock,routesEnabled=true).use { meter->
            fun view()=meter.views(listOf(sku)).single()
            assertNull(view().month.base)
            meter.call(c){}
            meter.confirm(sku,999,1)
            (1..2).map{n->async(Dispatchers.IO){meter.reserve(listOf(c),"op$n")}}.awaitAll()
            assertEquals(1001,view().month.used)
            assertThrows(IllegalArgumentException::class.java){meter.confirm(sku,1001,3)}
            meter.transition("op1",1,"RELEASED")
            meter.transition("op2",1,"RELEASED")
            assertThrows(java.io.IOException::class.java){meter.call(c,"op1",2){throw java.io.IOException()}}
            assertEquals(2,view().month.requests)
            assertEquals(0,view().remaining)
            meter.call(c){}
            assertEquals(1001,view().month.used)
            assertNull(view().block)
        }
        TravelMeter(file,Clock.offset(clock,Duration.ofSeconds(1)),routesEnabled=true).use { meter->
            meter.call(c,"retry",3){}
            assertEquals(1,meter.views().single{it.sku==sku}.month.used)
            assertTrue(runCatching{meter.call(c,"retry",3){} }.isFailure)
        }
        file.delete()
    }

    @Test fun placesEstimateAndSession(){
        val file=File(context.cacheDir,UUID.randomUUID().toString())
        val clock=Clock.fixed(Instant.parse("2027-01-01T07:59:59Z"),ZoneOffset.UTC)
        TravelMeter(file,clock,placesEnabled=false).use{m->
            assertThrows(UsageDenied::class.java){m.call(UsageCharge(Sku.TEXT_ID)){}}
        }
        TravelMeter(file,clock,placesEnabled=true).use{m->
            m.confirm(Sku.PHOTO,998,39)
            m.call(UsageCharge(Sku.PHOTO)){}
        }
        TravelMeter(file,clock,placesEnabled=true).use{m->
            fun view(s:Sku)=m.views(listOf(s)).single()
            val place="""{"id":"A","displayName":{"text":"合成"},"photos":[{"name":"places/A/photos/fixture"}]}"""
            val api=TravelServices(Transport{req,cost->m.call(cost){
                when(cost.sku){
                    Sku.COMPLETE->"""{"suggestions":[{"placePrediction":{"placeId":"A","text":{"text":"合成"}}}]}"""
                    Sku.TEXT_PRO,Sku.NEARBY_PRO->"""{"places":[$place]}"""
                    Sku.DETAILS_REVIEWS->{
                        assertEquals("session",req.url.queryParameter("sessionToken"))
                        place
                    }
                    Sku.PHOTO->"""{"photoUri":"https://lh3.googleusercontent.com/fixture"}"""
                    Sku.PHOTO_BYTES->"image"
                    else->error(cost.sku)
                }.toByteArray()
            }},"ja")
            assertNull(view(Sku.TEXT_ID).remaining)
            assertNull(view(Sku.TEXT_PRO).month.base)
            api.search("合成",null,null,false,false)
            api.search("",null,SearchArea(GeoPoint(43.0,140.0),500),true,false)
            assertEquals(4999,view(Sku.TEXT_PRO).remaining)
            assertEquals(4999,view(Sku.NEARBY_PRO).remaining)
            api.complete("A","abandoned",null)
            val id=api.complete("合成","session",null).single().first
            assertEquals(2,view(Sku.COMPLETE).month.used)
            val result=api.details(id,"session")
            assertEquals(2,view(Sku.COMPLETE).month.requests)
            assertEquals(1,view(Sku.COMPLETE).month.used)
            assertEquals(1,view(Sku.DETAILS_REVIEWS).month.used)
            assertEquals(999,view(Sku.PHOTO).month.used)
            assertTrue(view(Sku.PHOTO).warningThreshold)
            api.photo(result.photos.single())
            assertEquals(0,view(Sku.PHOTO).remaining)
            assertEquals(1000,view(Sku.PHOTO).month.used)
            assertEquals(1,view(Sku.PHOTO_BYTES).month.requests)
            assertThrows(java.io.IOException::class.java){m.call(UsageCharge(Sku.PHOTO)){throw java.io.IOException()}}
            assertEquals(1001,view(Sku.PHOTO).month.used)
            assertNull(view(Sku.PHOTO).block)
            m.confirm(Sku.PHOTO,1005,42)
            assertEquals(1005,view(Sku.PHOTO).month.used)
        }
        TravelMeter(file,clock,placesEnabled=true,routesEnabled=true).use{m->
            val views=m.views().associateBy{it.sku}
            assertEquals(1005,views.getValue(Sku.PHOTO).month.used)
            assertEquals(1,views.getValue(Sku.COMPLETE).month.used)
            assertNull(views.getValue(Sku.ROUTE_BASE).block)
        }
        TravelMeter(file,Clock.offset(clock,Duration.ofSeconds(1)),placesEnabled=true).use{m->
            assertEquals(1000,m.views(listOf(Sku.PHOTO)).single().remaining)
        }
        file.delete()
    }

    @Test fun realFeedAndFailedInstall(){
        val store=TransitStore(context)
        val original=store.current()
        assertEquals(Shiokaze.initialHash,original.hash)
        assertTrue(runCatching{store.import("invalid".byteInputStream())}.isFailure)
        val uid=Shiokaze.initialId
        val meta="""{"body":{"feed_license":"CC BY 4.0","feed_license_url":"${Shiokaze.license}deed.ja","organization_id":"gan-wu",
            "publisher_name":"${Shiokaze.publisher}","is_discontinued":false,"feed_id":"shiokazeline",
            "gtfs_files":[{"rid":"current","gtfs_file_uid":"$uid","from_date":"2026-10-01","to_date":"2027-09-30"}]}}"""
        val path="https://prodgtfsdatareposharedinfrasta-filebucketcdfcd6de-1qqhtsxlwh6la.s3.amazonaws.com/gan-wu/shiokazeline/$uid/feed.zip"
        var count=0
        fun fake(url:String)=Transport{request,charge->
            assertEquals(Sku.GTFS,charge.sku)
            count++
            when(request.url.toString()){
                Shiokaze.source->meta.toByteArray()
                Shiokaze.download(uid)->throw FeedRedirect(url.toHttpUrl())
                else->{assertEquals(0,request.headers.size);context.assets.open("transit/shiokaze.zip").use{it.readBytes()}}
            }
        }
        assertThrows(IllegalArgumentException::class.java){store.update(fake(path.replace("amazonaws.com","amazonaws.com.invalid")))}
        assertEquals(2,count)
        assertEquals(original.checked,store.current().checked)
        assertEquals(original.hash,store.update(fake(path)).hash)
        assertEquals(5,count)
        File(context.noBackupFilesDir,"transit/${original.hash}.zip").writeText("bad")
        assertEquals(original.hash,store.current().hash)
        val f=store.current().feed
        for((date,wait) in listOf("2027-02-10" to 6,"2027-02-11" to 135,"2027-01-01" to null)){
            val at=LocalDate.parse(date).atTime(13,45).atZone(f.zone).toInstant()
            val result=f.earliest("55_02","1_01",at)
            if(wait==null){assertNull(result);continue}
            val leg=result!!.legs.single()
            assertEquals(wait*60L,leg.waitSeconds)
            assertEquals(75,leg.board.untilMinutes(leg.arrive))
            assertEquals(1200L,result.totalYen)
            assertEquals("121",leg.run.shape)
            assertTrue(f.path(leg).size>1000)
        }
    }

    @Test fun damagedForecastCache(){
        val key=UUID.randomUUID().toString()
        val file=File(context.cacheDir,"forecast-"+java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).toHexString())
        val cache=ForecastCache(context,key)
        file.writeText("{")
        assertNull(cache.read())
        val now=Instant.ofEpochSecond(100)
        val forecast=Forecast(1,5.0,2.0,50,listOf("09:00" to 4.0),now,now.plusSeconds(10800),listOf(30))
        cache.write(forecast)
        assertEquals(forecast,cache.read())
        file.delete()
    }

    @Test fun syntheticTransport(){
        val calls=mutableListOf<UsageCharge>()
        var body=org.json.JSONObject()
        val api=TravelServices(Transport{req,charge->
            calls+=charge
            if(charge.sku.routes)body=org.json.JSONObject(okio.Buffer().also{req.body!!.writeTo(it)}.readUtf8())
            when(req.url.host){
                "api.open-meteo.com"->"""{"daily":{"time":["2027-02-10"],"temperature_2m_min":[-4],"precipitation_probability_max":[70]}}"""
                "routes.googleapis.com"->if(req.url.encodedPath.contains("computeRouteMatrix"))
                    """[{"originIndex":0,"destinationIndex":1,"condition":"ROUTE_EXISTS","duration":"180s"}]""" else """{"routes":[{"duration":"120s","distanceMeters":130,"legs":[{"steps":[{"travelMode":"WALK","staticDuration":"120s","polyline":{"geoJsonLinestring":{"coordinates":[[140,43],[140,43.01]]}}}]}]}]}"""
                else->"""{"id":"A","displayName":{"text":"店"},"reviews":[{"authorAttribution":{"displayName":"著者"},"text":{"text":"合成"}}]}"""
            }.toByteArray()
        },"ja")
        val at=Instant.parse("2027-02-10T01:00:00Z")
        val q=MapEndpoint(GeoPoint(43.0,140.0),"JP",TravelService.entries.toSet())
        assertEquals("著者",api.details("A",reviews=true).extra.reviews.single().author)
        assertEquals(70,api.forecast(q,LocalDate.parse("2027-02-10"),ZoneId.of("Asia/Tokyo"),at).rain)
        assertEquals(2,api.routes(RouteQuery(q,q,RouteMode.WALK,at),at,false).single().steps.single().path.size)
        assertEquals(at.toString(),body.getString("departureTime"))
        api.routes(RouteQuery(q,q,RouteMode.DRIVE,at.minusSeconds(60)),at,false)
        assertFalse(body.has("departureTime") || body.has("arrivalTime") || body.has("routingPreference"))
        assertThrows(IllegalArgumentException::class.java){api.routes(RouteQuery(q,q,RouteMode.TRANSIT,at),at,false)}
        assertThrows(IllegalArgumentException::class.java){api.routes(RouteQuery(q,q,RouteMode.BICYCLE,at),at,false)}
        val sg=q.copy(country="SG")
        api.routes(RouteQuery(sg,sg,RouteMode.TRANSIT,at,true),at,true)
        assertEquals(at.toString(),body.getString("arrivalTime"))
        assertFalse(body.has("departureTime"))
        assertEquals("LESS_WALKING",body.getJSONObject("transitPreferences").getString("routingPreference"))
        assertEquals(180L,api.compareWalk(listOf(q,q),listOf(q,q),at,at)[0 to 1])
        assertEquals(4,calls.last().units)
        assertEquals(listOf(Sku.DETAILS_REVIEWS,Sku.FORECAST,Sku.ROUTE_BASE,Sku.ROUTE_BASE,Sku.ROUTE_BASE,Sku.MATRIX_BASE),calls.map{it.sku})
    }

    @Test fun delistAndRelink()=runBlocking<Unit>{
        val file=File(context.cacheDir,UUID.randomUUID().toString())
        file.mkdirs()
        val scope=CoroutineScope(Dispatchers.IO+SupervisorJob())
        val db=openYohakuDatabase(context,File(file,"book.db").path)
        try {
            val ledger=LedgerRepository(db,Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"),ZoneId.of("Asia/Tokyo")),File(file,"media"))
            val b=ledger.createBook("旅",Currency.JPY)
            val r=TravelRepository(ledger)
            val found=FoundPlace("old",PlaceFields("旧店",address="旧住所"),PlaceExtra(rating=4.5))
            val place=r.saveFound(b,found)
            assertEquals(place.id,r.saveFound(b,found).id)
            val item=r.places.library(b).first().single()
            ledger.setActivityMode(b,true)
            val day="2027-02-10"
            val a=ledger.saveActivity(b,"冬",day,"2027-02-11",null,true)
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            val start=r.state(b,a)
            val node=Stop(date=day,title="旧店",place=place.id)
            assertTrue(r.applyPlan(r.previewPlan(start,start.plan.insert(node).insert(node.copy(id=newKey(),date="2027-02-11")))))
            val binding=r.places.listing(b,place.id)!!
            val check=r.beginCheck(item,binding)
            r.failCheck(item,check,TravelHttpError(404,"NOT_FOUND"))
            val gone=r.places.listing(b,place.id)!!
            assertNotNull(gone.delisted)
            val retry=r.beginCheck(item,gone)
            r.failCheck(item,retry,java.io.IOException())
            val unchanged=r.places.listing(b,place.id)!!
            assertEquals(gone.delisted,unchanged.delisted)
            val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope){File(file,"travel.preferences_pb")})
            val archive=File(file,"sample.yohaku")
            archive.outputStream().use{BackupService(context,ledger,prefs).export(it)}
            val stage=File(file,"stage")
            val manifest=archive.inputStream().use{BackupArchive.extract(it,stage,DATABASE_VERSION)}
            prepareRestore(context,stage,manifest,File(file,"no-prefs"))
            val restoredDb=openYohakuDatabase(context,File(stage,"ready/yohaku.db").path)
            try {
                val dao=restoredDb.placeDao()
                assertEquals(gone.delisted,dao.listing(b,place.id)!!.delisted)
                assertEquals(4.5,dao.detail(b,place.currentRevisionId)!!.decode().rating!!,0.01)
            }finally{restoredDb.close()}
            val newer=found.copy(id="new",fields=PlaceFields("新店",address="新址"))
            r.markMoved(item,r.beginCheck(item,unchanged),newer.id)
            val other=r.saveFound(b,newer)
            assertNotEquals(place.id,other.id)
            val attempt=r.beginCheck(item,r.places.listing(b,place.id)!!)
            val restored=r.saveFound(b,found.copy(id="restored",fields=PlaceFields("移転先",address="新住所")),item=item,
                check=attempt,selected=r.affected(place).filter{it.stop.id==node.id})
            val nodes=r.state(b,a).plan.nodes
            assertEquals("移転先",nodes.first().title);assertEquals("旧店",nodes.last().title)
            assertEquals(place.currentRevisionId,nodes.last().revision)
            assertNull(r.places.listing(b,restored.id)!!.delisted)
            assertEquals(2,r.places.revisions(b,place.id).first().size)
            db.verifyTravel()
        }finally{scope.cancel();db.close();file.deleteRecursively()}
    }

    @Test fun matrixRequestsAndReconciliation(){
        val file=File(context.cacheDir,UUID.randomUUID().toString())
        val clock=Clock.fixed(Instant.parse("2027-01-05T09:00:00Z"),ZoneOffset.UTC)
        TravelMeter(file,clock,routesEnabled=true).use { m->
            m.confirm(Sku.ROUTE_BASE,10001,300)
            m.call(UsageCharge(Sku.ROUTE_BASE)){}
            assertEquals(10002,m.views(listOf(Sku.ROUTE_BASE)).single().month.used)
            val c=RequestCosts.routes(true,2,2)
            m.call(c){}
            assertThrows(java.io.IOException::class.java){m.call(c){throw java.io.IOException()}}
            assertThrows(IllegalArgumentException::class.java){m.confirm(c.sku,4,4)}
            m.confirm(c.sku,12,8)
            repeat(2){m.confirm(c.sku,12,8)}
            assertEquals(12,m.views().single{it.sku==c.sku}.month.used)
            m.call(c){}
            assertThrows(IllegalArgumentException::class.java){m.confirm(c.sku,12,12)}
            m.confirm(c.sku,16,12)
            m.call(RequestCosts.routes(true,7,7)){}
            val v=m.views(listOf(c.sku)).single()
            assertEquals(4,v.month.requests)
            assertEquals(65,v.month.used)
            assertEquals(9935,v.remaining)
        }
        file.delete()
    }

    @Test fun providerHoursAndSameService()=runBlocking<Unit>{
        val db=androidx.room.Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        try{
            val now=Instant.parse("2027-02-07T16:00:00Z")
            val ledger=LedgerRepository(db,Clock.fixed(now,ZoneOffset.UTC),context.cacheDir)
            val b=ledger.createBook("旅",Currency.JPY)
            val r=TravelRepository(ledger)
            val week=(0..6).filter{it!=2}.joinToString(","){"""{"open":{"day":$it,"hour":9},"close":{"day":$it,"hour":17}}"""}
            val api=TravelServices(Transport{req,cost->
                when(cost.sku.method){
                    "ROUTE"->"""{"routes":[]}"""
                    "MATRIX"->"""[]"""
                    else->{
                        val id=req.url.pathSegments.last()
                        val hours=if(id=="A")""""regularOpeningHours":{"periods":[{"open":{"day":0,"hour":0}}]},
                            "currentOpeningHours":{"periods":[{"open":{"date":{"year":2027,"month":2,"day":8},"hour":0,"truncated":true},
                            "close":{"date":{"year":2027,"month":2,"day":14},"hour":23,"minute":59,"truncated":true}}]}"""
                            else """"regularOpeningHours":{"periods":[$week]}"""+when(id){
                                "C"->""","currentOpeningHours":{"periods":[]}"""
                                "D"->""","currentOpeningHours":{"periods":[{"open":{"hour":8}}]}"""
                                "E"->""","currentOpeningHours":{"openNow":false}"""
                                else->""
                            }
                        """{"id":"$id","displayName":{"text":"店"},"location":{"latitude":43,"longitude":141},
                            "businessStatus":"OPERATIONAL","timeZone":{"id":"Asia/Tokyo"},"formattedAddress":"小樽",
                            "addressComponents":[{"types":["country"],"shortText":"JP"}],$hours}"""
                    }
                }.toByteArray()
            },"ja")
            val found=api.details("A")
            val store=r.saveFound(b,found.copy(extra=found.extra.copy(reviews=listOf(ReviewText("A","","OK",4,"")))))
            val museum=r.saveFound(b,api.details("B"))
            suspend fun rules(place:Place,date:String,atTime:String="12:00"):List<Issue>{
                val revision=r.places.revisions(b,place.id).first().first()
                val at=LocalDate.parse(date).atTime(LocalTime.parse(atTime)).atZone(ZoneId.of("Asia/Tokyo")).toInstant()
                val stop=Stop(date=date,title="店",opens=revision.fields.hours,business=r.evidence(revision,"UTC"))
                return stop.business(date,"UTC",at,at.plusSeconds(3600))
            }
            for(date in listOf("2027-02-09","2027-02-14","2027-02-16"))assertTrue(rules(store,date).isEmpty())
            assertTrue(rules(store,"2027-02-14","23:30").isEmpty())
            val closed=r.saveFound(b,api.details("C"))
            assertEquals(Problem.CLOSED,rules(closed,"2027-02-10").single().code)
            assertTrue(rules(closed,"2027-02-17").isEmpty())
            for(id in listOf("D","E"))assertEquals(Problem.HOURS,rules(r.saveFound(b,api.details(id)),"2027-02-10").single().code)
            assertEquals(Problem.CLOSED,rules(museum,"2027-02-16").single().code)
            assertTrue(rules(museum,"2027-02-17").isEmpty())
            val old=r.places.library(b).first().first{it.place==store}
            val changed=found.copy(fields=found.fields.copy(address="Otaru"))
            val check=r.beginCheck(old,r.places.listing(b,store.id)!!)
            assertFalse(changed.relocation(old,check))
            val updated=r.saveFound(b,changed,item=old,check=check)
            assertEquals(1,r.places.detail(b,updated.currentRevisionId)!!.decode().reviews.size)
            val saved=r.places.library(b).first().first{it.place==updated}
            val endpoint=r.googleEndpoint(saved,null)!!
            assertEquals("JP",endpoint.country)
            assertEquals(found.googleEndpoint(),endpoint)
            assertFalse(TravelService.FORECAST in endpoint.allowed)
            api.routes(RouteQuery(endpoint,found.googleEndpoint()!!,RouteMode.WALK,now),now,false)
            api.compareWalk(listOf(endpoint,found.googleEndpoint()!!),listOf(endpoint,endpoint),now,now)
            val pin=r.savePlace(b,null,PlaceFields("落针",latE7=431950000,lngE7=1410050000),Preference(),Tags())
            suspend fun site()=r.routeSite(r.places.library(b).first().first{it.place.id==pin.id},null)
            assertEquals(RouteProblem.COUNTRY,site().problem)
            r.assignPlaceCity(pin,Cities.catalog(b)[1])
            val q=site().endpoint!!
            assertEquals("JP",q.country)
            api.routes(RouteQuery(endpoint,q,RouteMode.WALK,now),now,false)
            api.compareWalk(listOf(endpoint,q),listOf(q,endpoint),now,now)
            val manual=r.savePlace(b,updated,saved.fields.copy(hours="14:00-17:00"),Preference(),Tags(),Cities.catalog(b).last())
            assertEquals("JP",r.googleEndpoint(PlaceItem(manual,saved.fields),null)!!.country)
            assertEquals(Problem.EARLY,rules(manual,"2027-02-09").single().code)
        }finally{db.close()}
    }
}

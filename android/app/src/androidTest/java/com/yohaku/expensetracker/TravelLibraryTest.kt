package com.yohaku.expensetracker

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.backup.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class TravelLibraryTest {
    @Test fun sharedPlaceAndFilesSurviveMergeCleanupAndRestore()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,"trip-library-${UUID.randomUUID()}").apply{mkdirs()}
        val db=openYohakuDatabase(context,File(root,"test.db").path)
        val ledger=LedgerRepository(db,mediaRoot=File(root,"attachments"))
        val r=TravelRepository(ledger)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        try {
            val b=ledger.createBook("東京",Currency.JPY)
            val other=ledger.createBook("東京",Currency.JPY)
            val m=ledger.saveMerchant(b,"珈琲")
            val branch=ledger.saveMerchantLocation(b,m,"港",43.0,141.0)
            val p=r.savePlace(b,null,PlaceFields("港",address="旧"),Preference(estimate=QuoteCurrency.THB.parse("25.50"),note="私"),
                Tags(listOf("雨","夜")),Cities.catalog(b).first(),ledger.dao.merchant(b,m),ledger.dao.merchantLocation(b,branch))
            assertTrue(r.places.library(other).first().isEmpty())
            ledger.setActivityMode(b,true)
            suspend fun create(name:String):Trip {
                val view=ledger.previewActivity(b,ActivityInput(name,"2026-02-08","2026-02-15",null,
                    newTrip=TripSettings(basis="MINE",cities=listOf(r.dao.cities(b).first().single()))))
                assertTrue(ledger.commitActivity(view))
                val trip=r.dao.trip(b,view.activity.id)!!
                assertEquals("MINE",trip.budgetBasis)
                r.addFavorites(b,trip.activityId,listOf(p.id))
                assertEquals("",r.places.favorites(b,trip.activityId).first().single().preference.note)
                return trip
            }
            val first=create("A")
            val second=create("B")
            val firstTags=r.places.tags(b,first.activityId).first()
            assertEquals(2,firstTags.size)
            r.editFavorite(r.places.holders(b,p.id).single{it.activityId==first.activityId},Preference(),Tags(groups=listOf("朝")))
            r.addFavorites(b,first.activityId,listOf(p.id))
            assertEquals("朝",r.places.tags(b,first.activityId).first().single().label)
            assertEquals(2,r.places.tags(b,"").first().size)
            assertEquals(2,r.places.tags(b,second.activityId).first().size)
            val original=r.places.revisions(b,p.id).first().single()
            assertTrue(runCatching{r.visit(p,second.activityId,original,"2026-01-01","")}.isFailure)
            val actual=Cities.catalog(b).last()
            r.visit(p,second.activityId,original,"2026-02-11","",actual)
            r.visit(p,second.activityId,original,"2026-02-12","")
            assertEquals(actual.id,r.places.visits(b,p.id).first().last().cityId)
            assertNotEquals(actual.id,r.places.get(b,p.id)!!.cityId)
            r.visit(p,null,original,"2026-02-13","散歩")
            val independent=r.places.visits(b,p.id).first().single{it.activityId==null}
            assertEquals(2,r.places.visitCount(b,second.activityId))
            r.savePlace(b,p,original.fields.copy(address="新"),p.preference,Tags(),r.dao.city(b,p.cityId!!))
            assertEquals(3,r.places.visits(b,p.id).first().count{it.revisionId==original.id})
            val target=ledger.saveMerchant(b,"喫茶")
            ledger.mergeMerchants(b,m,target)
            assertEquals(target,r.places.linked(b,branch)!!.merchantId)
            ledger.deleteMerchant(b,target)
            assertTrue(r.places.links(b,p.id).isEmpty())
            val png=java.io.ByteArrayOutputStream().also{out->
                android.graphics.Bitmap.createBitmap(8,8,android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG,100,out)
            }.toByteArray()
            suspend fun add(t:Trip?):Asset {
                val incoming=stageIncoming(root,UUID.randomUUID().toString(),listOf(MediaSource("photo.png","image/png"){png.inputStream()}))
                val selection=FileTarget(b,t?.activityId,p.id,tripUuid=t?.tripUuid)
                val result=r.adopt(incoming,selection)
                assertEquals(result,r.adopt(incoming,selection))
                return result.single()
            }
            val personal=add(null)
            assertEquals(personal.fileId,add(first).fileId)
            assertEquals(personal.fileId,add(second).fileId)
            assertTrue(ledger.snapshot(ledger.dao.book(b)!!).first().files.isEmpty())
            val purge=r.preview(b,first.activityId,TripAction.PURGE)
            assertEquals(1,purge.holdings.shared.size)
            assertTrue(r.commit(purge))
            assertEquals(1,r.places.holders(b,p.id).size)
            val blob=ledger.dao.allFiles().single()
            assertArrayEquals(png,ledger.mediaFile(blob).readBytes())
            val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope){File(root,"travel.preferences_pb")})
            val archive=File(root,"save.yohaku")
            archive.outputStream().use{BackupService(context,ledger,prefs).export(it)}
            ledger.mediaFile(blob).writeText("damaged")
            val damaged=runCatching{BackupService(context,ledger,prefs).export(java.io.ByteArrayOutputStream())}.exceptionOrNull()
            assertTrue(damaged is DamagedAttachment && damaged.detail!!.contains("港"))
            assertTrue(runCatching{ledger.repairAttachment(blob,MediaSource("photo.png","image/png"){byteArrayOf(1).inputStream()})}.isFailure)
            assertEquals("damaged",ledger.mediaFile(blob).readText())
            ledger.repairAttachment(blob,MediaSource("photo.png","image/png"){png.inputStream()})
            assertArrayEquals(png,ledger.mediaFile(blob).readBytes())
            assertEquals(1,BackupService(context,ledger,prefs).export(java.io.ByteArrayOutputStream()).attachmentCount)
            val stage=File(root,"stage")
            val manifest=archive.inputStream().use{BackupArchive.extract(it,stage,DATABASE_VERSION)}
            assertEquals(1,manifest.attachmentCount)
            prepareRestore(context,stage,manifest,File(root,"no-prefs"))
            val restored=openYohakuDatabase(context,File(stage,"ready/yohaku.db").path)
            try {
                assertEquals(2,restored.placeDao().fileHolders(b,blob.id).size)
                assertEquals("新",restored.placeDao().library(b).first().single().fields.address)
                assertTrue(independent in restored.placeDao().familyVisits(b,p.id).first())
                TravelRepository(LedgerRepository(restored,mediaRoot=File(stage,"attachments"))).undoVisit(independent)
                assertEquals(2,restored.placeDao().visits(b,p.id).first().size)
                assertArrayEquals(png,File(stage,"attachments/"+blob.path).readBytes())
            }finally{restored.close()}
        } finally {scope.cancel();db.close();root.deleteRecursively()}
    }
}

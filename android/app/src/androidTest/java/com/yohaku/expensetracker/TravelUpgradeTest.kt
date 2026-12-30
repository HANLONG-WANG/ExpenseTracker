package com.yohaku.expensetracker

import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.backup.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class TravelUpgradeTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun yen(n:Long) = Money(Currency.JPY,n)

    @Test fun retainedV62PlacesGainAnEmptyAliasTable()=runBlocking<Unit>{
        val root=File(context.cacheDir,"v62-"+UUID.randomUUID()).apply{mkdirs()}
        val path=File(root,"trip.db").path
        try{
            val original=openYohakuDatabase(context,path)
            val r=LedgerRepository(original,mediaRoot=File(root,"media"))
            val b=r.createBook("合成",Currency.JPY)
            val travel=TravelRepository(r)
            val place=travel.savePlace(b,null,PlaceFields("小樽"),Preference(note="手入力"),Tags())
            r.setActivityMode(b,true)
            val a=r.saveActivity(b,"冬","2026-02-08","2026-02-15",null)
            assertTrue(travel.commit(travel.preview(b,a,TripAction.SAVE,TripSettings())))
            travel.visit(place,a,travel.places.revisions(b,place.id).first().single(),"2026-02-10","港")
            val visit=travel.dao.history(b).first().single()
            original.close()
            SQLiteDatabase.openDatabase(path,null,SQLiteDatabase.OPEN_READWRITE).use{
                restoreFixtureDatabase(it,62,"com.yohaku.expensetracker.data.db.YohakuDatabase/62.json")
                assertEquals(62,it.version)
            }
            val upgraded=openYohakuDatabase(context,path)
            try{
                assertEquals(DATABASE_VERSION,upgraded.openHelper.writableDatabase.version)
                assertEquals(visit,upgraded.travelDao().history(b).first().single())
                assertEquals(place,upgraded.placeDao().get(b,place.id))
                assertTrue(upgraded.placeDao().aliases(b).first().isEmpty())
                upgraded.verifyTravel()
            }finally{upgraded.close()}
        }finally{root.deleteRecursively()}
    }

    @Test fun v55DepositAndDefaultSurviveTravel() = runBlocking<Unit> {
        val root = File(context.cacheDir,"trip-${UUID.randomUUID()}").apply { mkdirs() }
        val path = File(root,"book.db").path
        val media = File(root,"attachments")
        val original = openYohakuDatabase(context,path)
        val r = LedgerRepository(original,mediaRoot=media)
        val b = r.createBook("旅",Currency.JPY)
        val other = r.createBook("旅",Currency.JPY)
        r.setActivityMode(b,true)
        val a = r.saveActivity(b,"冬","2027-02-08","2027-02-15",yen(180000),true)
        val hidden = r.saveActivity(b,"冬","2026-02-08","2026-02-15",null)
        assertTrue(r.commitActivityDeletion(r.previewActivityDeletion(b,hidden)))
        r.setActivityMode(b,true,a)
        val bank = r.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,yen(50000),"2026-01-01")
        val food = r.saveCategory(b,"食事",EntryKind.EXPENSE,null)
        val friend = r.saveFriend(b,"友人")
        r.addParticipant(b,a,friend)
        val draft = EntryDraft(accountId=bank,categoryId=food,date="2026-12-01",activityId=a,amount="10000",
            treatEnabled=true,treatFriends=listOf(friend))
        r.saveDraft(b,draft)
        val file = r.importMedia(b,draft.mediaSession,"deposit.txt","text/plain") { "deposit".byteInputStream() }
        val event = r.saveEntry(b,draft.copy(mediaInitialized=true,attachmentIds=listOf(file.id)))
        r.saveRefund(b,RefundInput(event,yen(2000),bank,yen(2000),yen(2000),"2026-12-02",true))
        assertTrue(r.commitReserve(r.previewReserve(b,ReserveInput(a,"宿","2027-02-09",yen(35000)))))
        val before = r.snapshot(r.dao.book(b)!!).first()
        fun verify(s:BookSnapshot) {
            assertEquals(before.activities,s.activities)
            assertEquals(before.events,s.events)
            val migrated=s.refundRules.single().method=="LEGACY"
            assertEquals(if(migrated)5000L else 4000L,s.friendBalances(a).single().difference)
            assertEquals(8000L,s.activitySpent(a))
            assertEquals(35000L,s.activityHeld(a))
            assertEquals(a,s.features!!.activeActivityId)
            assertEquals(before.attachments,s.attachments)
        }
        verify(before)
        original.close()
        SQLiteDatabase.openDatabase(path,null,SQLiteDatabase.OPEN_READWRITE).use {
            restoreFixtureDatabase(it,55,"com.yohaku.expensetracker.data.db.YohakuDatabase/55.json")
            assertEquals(55,it.version)
        }
        val upgraded = openYohakuDatabase(context,path)
        try {
            val ledger = LedgerRepository(upgraded,mediaRoot=media)
            val legacy=ledger.snapshot(ledger.dao.book(b)!!).first()
            assertEquals("LEGACY",legacy.refundRules.single().method)
            assertTrue(legacy.refundShares.isEmpty())
            verify(legacy)
            assertNotNull(ledger.dao.book(other))
            assertEquals("deposit",ledger.mediaFile(file).readText())
            val trips=TravelRepository(ledger)
            assertTrue(trips.dao.observeTrips(b).first().isEmpty())
            val on=trips.preview(b,a,TripAction.SAVE,TripSettings(guests=1))
            assertNull(trips.details(b,a))
            assertTrue(trips.commit(on))
            val active=trips.details(b,a)!!
            val item=com.yohaku.expensetracker.domain.travel.CheckItem("eSIM",daysBefore=2)
            trips.savePrep(active.trip,com.yohaku.expensetracker.domain.travel.Preparation(items=listOf(item)))
            assertEquals("PAID",active.trip.budgetBasis)
            assertEquals(3,active.members.size)
            assertEquals("2027-02-10",active.days[2].date)
            assertTrue(trips.commit(trips.preview(b,a,TripAction.CLOSE)))
            ledger.saveActivity(b,"冬","2027-03-08","2027-03-15",yen(180000),true,a)
            val reopen=trips.preview(b,a,TripAction.SAVE,active.settings())
            assertTrue(reopen.datesChanged)
            assertTrue(trips.commit(reopen))
            val moved=trips.details(b,a)!!
            assertEquals("2027-03-06",trips.dao.preparation(b,a)!!.read().items.single().deadline(moved.trip.reviewedStart,moved.trip.defaultZone)!!.date)
            assertEquals(active.members,moved.members)
            assertEquals("2027-03-10",moved.days.filterNot{it.held}[2].date)
            assertEquals(before.events,ledger.snapshot(ledger.dao.book(b)!!).first().events)
            ledger.saveActivity(b,"冬","2027-02-08","2027-02-15",yen(180000),true,a)
            verify(ledger.snapshot(ledger.dao.book(b)!!).first())
        } finally { upgraded.close(); root.deleteRecursively() }
    }

    @Test fun oldMissingReceiptMustBeAcknowledgedOnBothDevices()=runBlocking<Unit> {
        val root=File(context.cacheDir,"missing-${UUID.randomUUID()}").apply{mkdirs()}
        val scope=CoroutineScope(Dispatchers.IO+SupervisorJob())
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope){File(root,"fixture.preferences_pb")})
        val stage=File(root,"v55")
        val path=File(stage,"database/yohaku.db").apply{parentFile!!.mkdirs()}
        val db=openYohakuDatabase(context,path.path)
        val ledger=LedgerRepository(db,mediaRoot=File(stage,"attachments"))
        try {
            val b=ledger.createBook("旅",Currency.JPY)
            val bank=ledger.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,yen(50000),"2026-01-01")
            val category=ledger.saveCategory(b,"食事",EntryKind.EXPENSE,null)
            val id=ledger.saveEntry(b,EntryDraft(accountId=bank,categoryId=category,amount="1000",date="2026-10-01"))
            ledger.dao.putReceipt(ReceiptEntity(b,"receipt",id,1))
            val photo=File(stage,"attachments/$b/photo").apply{parentFile!!.mkdirs();writeText("photo")}
            for((index,key) in listOf("photo","lost").withIndex()){
                ledger.dao.putFile(FileBlobEntity(b,key,"$b/$key",key,"image/png",photo.length(),BackupArchive.sha256(photo)))
                ledger.dao.putReceiptImages(listOf(ReceiptImageEntity(b,"receipt",1,index,key)))
            }
            db.close()
            SQLiteDatabase.openDatabase(path.path,null,SQLiteDatabase.OPEN_READWRITE).use{
                restoreFixtureDatabase(it,55,"com.yohaku.expensetracker.data.db.YohakuDatabase/55.json")
            }
            val pref=File(stage,"preferences.json").apply{writeText("{}")}
            val manifest=BackupManifest("yohaku.backup",1,"v55",1,55,"2026-12-01T00:00:00Z",emptyList(),1,photo.length(),
                listOf(path,pref,photo).map{BackupArchive.entry(stage,it)})
            val empty=File(root,"no-preferences")
            suspend fun restore(dir:File,m:BackupManifest) {
                val missing=runCatching{prepareRestore(context,dir,m,empty)}.exceptionOrNull() as MissingAttachments
                assertEquals("lost",missing.items.single().file.id)
                prepareRestore(context,dir,m,empty,m.databaseHash())
            }
            restore(stage,manifest)
            val ready=openYohakuDatabase(context,File(stage,"ready/yohaku.db").path)
            val r=LedgerRepository(ready,mediaRoot=File(stage,"attachments"))
            val service=BackupService(context,r,prefs)
            val archive=File(root,"test.yohaku")
            try {
                File(stage,"attachments/abandoned").writeText("must stay out")
                archive.outputStream().use{service.export(it,confirmed=r.reviewMissingFiles())}
            }finally{ready.close()}
            val next=File(root,"new")
            val m=archive.inputStream().use{BackupArchive.extract(it,next,DATABASE_VERSION)}
            assertEquals(1,m.attachmentCount)
            restore(next,m)
            val restored=openYohakuDatabase(context,File(next,"ready/yohaku.db").path)
            try {
                assertEquals("lost",restored.travelDao().missing().single().fileId)
                assertEquals("photo",File(next,"attachments/$b/photo").readText())
                File(next,"attachments/$b/photo").delete()
                assertTrue(runCatching{prepareRestore(context,next,m,empty,m.databaseHash())}.isFailure)
                assertNotNull(restored.dao().event(b,id))
            }finally{restored.close()}
        } finally { db.close();scope.coroutineContext[Job]!!.cancelAndJoin();root.deleteRecursively() }
    }
}

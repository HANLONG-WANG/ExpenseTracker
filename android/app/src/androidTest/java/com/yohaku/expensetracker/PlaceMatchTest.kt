package com.yohaku.expensetracker

import androidx.test.platform.app.InstrumentationRegistry
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.cloud.*
import kotlinx.serialization.json.jsonObject
import com.yohaku.expensetracker.data.backup.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.*

class PlaceMatchTest {
    @Test fun matchManualAndOccupiedWithoutMovingHistory()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(context.cacheDir,"match-"+newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(dir,"test.db").path)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        try{
            val session=LedgerRepository(db,Clock.fixed(Instant.parse("2027-02-09T04:00:00Z"),ZoneId.of("Asia/Tokyo")),File(dir,"attachments"))
            val b=session.createBook("合成",Currency.JPY,startDate="2027-01-01")
            val r=TravelRepository(session)
            session.setActivityMode(b,true)
            val a=session.saveActivity(b,"小樽","2027-02-08","2027-02-15",null,true)
            val city=Cities.catalog(b)[1]
            assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=listOf(city)))))
            val p=r.savePlace(b,null,PlaceFields("運河",address="手入力"),Preference(note="個人"),Tags(groups=listOf("夜景")),city,addTo=a)
            val old=r.places.revisions(b,p.id).first().single()
            val f=r.places.holders(b,p.id).single()
            r.editFavorite(f,Preference(note="旅のメモ"),Tags(groups=listOf("夕方")))
            val initial=r.state(b,a)
            val stop=Stop(date="2027-02-10",title="運河",place=p.id,minutes=45,mode="FLEX",note="約束")
            assertTrue(r.applyPlan(r.previewPlan(initial,initial.plan.insert(stop))))
            r.visit(p,a,old,"2027-02-08","訪問")
            val route=r.state(b,a).plan
            suspend fun item(key:String)=r.places.library(b).first().single{it.place.id==key}
            val api=TravelServices(Transport{request,charge->
                assertEquals(Sku.DETAILS_ENTERPRISE,charge.sku)
                val id=request.url.pathSegments.last()
                """{"id":"$id","displayName":{"text":"小樽運河"},"formattedAddress":"新住所",
                   "location":{"latitude":43.2,"longitude":141.0},"businessStatus":"OPERATIONAL"}""".toByteArray()
            },"ja")
            val first=r.previewMatch(item(p.id),api.details("synthetic_one"))
            assertNull(r.places.listing(b,p.id))
            val linked=r.commitMatch(first,MatchDecision("synthetic_one",replace=setOf("address")))
            assertEquals(p.id,linked.id)
            assertEquals(p.uid,linked.uid)
            assertEquals("個人",linked.preference.note)
            assertEquals("運河",item(p.id).fields.name)
            assertEquals("新住所",item(p.id).fields.address)
            assertEquals("旅のメモ",r.places.holders(b,p.id).single().preference.note)
            assertEquals(setOf("夜景","夕方"),r.places.allTags(b,p.id).map{it.label}.toSet())
            assertEquals(route,r.state(b,a).plan)
            assertEquals(1,r.places.library(b).first().size)
            assertTrue(runCatching{r.commitMatch(first,MatchDecision("synthetic_one"))}.isFailure)
            val sources=r.places.sources(b,linked.currentRevisionId).associateBy{it.fieldPath}
            assertEquals("USER",sources.getValue("name").origin)
            assertEquals("GOOGLE_PLACES",sources.getValue("address").origin)
            val found=api.details("synthetic_two")
            val owner=r.saveFound(b,found,r.state(b,a).trip)
            val ownerRevision=r.places.revisions(b,owner.id).first().single()
            r.visit(owner,a,ownerRevision,"2027-02-09","二回目")
            val sibling=r.places.holders(b,owner.id).single()
            r.editFavorite(sibling,Preference(note="別のメモ"),Tags(groups=listOf("散歩")))
            val m=session.saveMerchant(b,"合成")
            val left=session.saveMerchantLocation(b,m,"北",43.2,141.0)
            val right=session.saveMerchantLocation(b,m,"南",43.1,141.0)
            val merchant=session.dao.merchant(b,m)!!
            val branch=session.dao.merchantLocation(b,left)!!
            val importedBranch=r.savePlace(b,null,branch.asPlace(merchant.name),Preference(),Tags(),merchant=merchant,branch=branch)
            val area=SearchArea(GeoPoint(43.2,141.0),500)
            assertTrue(runCatching{r.checkSearchCenter(b,importedBranch.currentRevisionId,area)}.isFailure)
            r.remove(r.removal(importedBranch))
            r.linkMerchant(b,p.id,m,left)
            r.linkMerchant(b,owner.id,m,right)
            val second=session.saveActivity(b,"夕方","2027-03-01","2027-03-05",null)
            assertTrue(r.commit(r.preview(b,second,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            r.addFavorites(b,second,listOf(p.id,owner.id))
            for(id in listOf(p.id,owner.id))r.editFavorite(r.places.holders(b,id).single{it.activityId==second},
                Preference(note=if(id==p.id)"朝" else "夕"))
            val otherPlace=r.savePlace(b,owner,item(owner.id).fields,Preference(note="別の個人"),Tags())
            val conflict=r.previewMatch(item(p.id),found)
            r.useMatchedOwner(conflict,null)
            assertEquals(otherPlace,r.places.get(b,owner.id))
            val decision=MatchDecision(found.id,mergeId=owner.id)
            assertTrue(runCatching{r.commitMatch(conflict,decision.copy(mergeId=null))}.isFailure)
            assertTrue(runCatching{r.commitMatch(conflict,decision)}.isFailure)
            val resolved=decision.copy(takeOther=mapOf(PrivateChoice(a,PrivatePart.NOTE) to false,
                PrivateChoice(second,PrivatePart.NOTE) to true,PrivateChoice("",PrivatePart.NOTE) to false))
            assertTrue(runCatching{r.commitMatch(conflict,resolved)}.isFailure)
            assertEquals(owner.id,r.places.byGoogle(b,found.id)!!.placeId)
            assertEquals(2,r.places.currentLibrary(b).first().size)
            // A failed second photo must roll back the first file, both IDs and every preference.
            val bytes=java.io.ByteArrayOutputStream().also{stream->
                android.graphics.Bitmap.createBitmap(5,5,android.graphics.Bitmap.Config.ARGB_8888)
                    .compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream)
            }.toByteArray()
            val input=stageIncoming(dir,newKey(),listOf(MediaSource("a.png","image/png"){bytes.inputStream()}))
            val broken=input.copy(id=newKey(),files=listOf(input.files.single().copy(checksum="bad")))
            assertTrue(runCatching{r.commitMatch(conflict,resolved.copy(branch=left),
                listOf(input to "Google Maps",broken to "Google Maps"))}.isFailure)
            assertEquals(conflict,r.previewMatch(item(p.id),found))
            assertFalse(File(dir,"attachments").walk().any{it.isFile})
            val kept=r.commitMatch(conflict,resolved.copy(branch=left),listOf(input to "Google Maps"))
            assertEquals(1,r.places.placeAssets(b,p.id).size)
            assertEquals("夕",r.places.favorites(b,second).first().single().preference.note)
            assertEquals("個人",kept.preference.note)
            assertEquals(p.id,kept.id)
            assertEquals(p.id,r.places.canonical(b,owner.id))
            assertEquals(p.id,r.places.byGoogle(b,found.id)!!.placeId)
            assertNull(r.places.byGoogle(b,"synthetic_one"))
            assertEquals(p.id,r.places.currentLibrary(b).first().single().place.id)
            assertEquals("旅のメモ",r.places.favorites(b,a).first().single().preference.note)
            assertEquals(setOf("夕方","散歩"),r.places.tags(b,a).first().map{it.label}.toSet())
            assertEquals(left,r.places.links(b,p.id).single().locationId)
            assertNull(r.places.linked(b,right))
            assertEquals(route,r.state(b,a).plan)
            assertEquals(setOf(old.id,ownerRevision.id),r.places.familyVisits(b,p.id).first().map{it.revisionId}.toSet())
            assertEquals(old,r.places.pinned(b,listOf(old.id)).single())
            assertEquals(ownerRevision,r.places.pinned(b,listOf(ownerRevision.id)).single())
            val other=session.createBook("別帳簿",Currency.JPY)
            assertNull(r.places.alias(other,owner.id))
            assertTrue(r.places.currentLibrary(other).first().isEmpty())
            val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope){File(dir,"prefs.preferences_pb")})
            val backup=File(dir,"match.yohaku")
            backup.outputStream().use{BackupService(context,session,prefs).export(it)}
            val stage=File(dir,"restore")
            val manifest=backup.inputStream().use{BackupArchive.extract(it,stage,DATABASE_VERSION)}
            prepareRestore(context,stage,manifest,File(dir,"no-prefs"))
            val restored=openYohakuDatabase(context,File(stage,"ready/yohaku.db").path)
            try{
                assertEquals(p.id,restored.placeDao().canonical(b,owner.id))
                assertEquals(2,restored.placeDao().familyVisits(b,p.id).first().size)
                assertEquals(1,restored.placeDao().placeAssets(b,p.id).size)
            }finally{restored.close()}
            for(op in listOf(BookOperation.TRASH,BookOperation.PURGE))
                assertTrue(session.commitBookOperation(session.previewBookOperation(b,op)))
            assertTrue(r.places.aliases(b).first().isEmpty())
            assertNotNull(session.dao.book(other))
            db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
        }finally{scope.cancel();db.close();dir.deleteRecursively()}
    }

    @Test fun packageCanLinkAndRepeatWithoutRevivingAnAlias()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(root,"trip.db").path)
        try{
            val repo=LedgerRepository(db,mediaRoot=File(root,"media"))
            val r=TravelRepository(repo)
            val b=repo.createBook("原本",Currency.JPY)
            val dest=repo.createBook("受取先",Currency.JPY)
            for(id in listOf(b,dest))repo.setActivityMode(id,true)
            val a=repo.saveActivity(b,"北海道","2030-02-08","2030-02-15",null)
            check(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
            val p=r.savePlace(b,null,PlaceFields("運河",address="小樽"),Preference(),Tags(),addTo=a)
            val seed=r.state(b,a)
            val stop=Stop(date="2030-02-10",title="運河",place=p.id,minutes=45,mode="FLEX")
            check(r.applyPlan(r.previewPlan(seed,seed.plan.insert(stop))))
            suspend fun send():TripPackage{
                val path=File(root,newKey())
                r.writeTrip(r.state(b,a).trip,TripScope(fields=mapOf(p.currentRevisionId to setOf("name","address"))),path)
                return TripArchive.read(path,root)
            }
            val first=send()
            val row=r.applyImport(r.reviewImport(first,ImportOptions(dest,ImportMode.RESTORE)))
            val x=row.activity
            val incoming=r.places.currentLibrary(dest).first().single()
            val raw=incoming.place.id
            assertEquals("運河",incoming.fields.name)
            val pinned=r.state(dest,x).plan.nodes.single()
            val details=TravelServices(Transport{_,_->"""{"id":"imported","displayName":{"text":"運河"}}""".toByteArray()},"ja").details("imported")
            val linked=r.commitMatch(r.previewMatch(incoming,details),MatchDecision(details.id))
            assertEquals(raw,linked.id)
            assertEquals(pinned,r.state(dest,x).plan.nodes.single())
            val retained=r.savePlace(dest,null,PlaceFields("小樽運河"),Preference(),Tags())
            val pair=r.previewMatch(r.places.currentLibrary(dest).first().single{it.place.id==retained.id},details)
            val edit=r.state(b,a)
            check(r.applyPlan(r.previewPlan(edit,edit.plan.insert(edit.plan.nodes.single().copy(minutes=60)))))
            val next=send()
            suspend fun receive(packet:TripPackage)=r.reviewImport(packet,ImportOptions(dest,ImportMode.MERGE,r.state(dest,x).trip))
            val stale=receive(next)
            r.commitMatch(pair,MatchDecision(details.id,raw))
            assertTrue(runCatching{r.applyImport(stale)}.isFailure)
            assertTrue(runCatching{r.undoExchange(row)}.isFailure)
            assertTrue(runCatching{receive(first)}.isFailure)
            r.applyImport(receive(next))
            r.addFavorites(dest,x,listOf(raw))
            assertEquals(retained.id,r.places.favorites(dest,x).first().single().placeId)
            assertEquals(retained.id,r.places.currentLibrary(dest).first().single().place.id)
            assertEquals(retained.id,r.places.byGoogle(dest,details.id)!!.placeId)
            val updated=r.state(dest,x).plan.nodes.single()
            assertEquals(60,updated.minutes)
            assertEquals(raw,updated.place)
            assertEquals(pinned.revision,updated.revision)
            assertTrue(runCatching{r.unarchive(r.places.get(dest,raw)!!)}.isFailure)
            db.verifyTravel()
        }finally{db.close();root.deleteRecursively()}
    }

    @Test fun linkedLibraryCommandCannotUndoAMerge()=runBlocking<Unit>{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(ctx.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(ctx,File(root,"commands.db").path)
        try{
            val ledger=LedgerRepository(db,mediaRoot=File(root,"media"))
            val r=TravelRepository(ledger)
            val b=ledger.createBook("合成",Currency.JPY)
            val input=r.outbound(ctx,TravelRequest(b,null,"小樽","整理","LIBRARY","PLAN","zh"),emptyList(),root)
            val c=input.context
            assertEquals(listOf("place.save"),c.allowedActions)
            val step=CommandStep("site","place.save",1,encoded(SuggestLocation("運河","港町","夕方")).jsonObject)
            val plan=CommandPlan("yohaku.command-plan",1,newKey(),b,c.catalogDigest,c.contextDigest,steps=listOf(step))
            val answer=TravelAnswer("yohaku.travel-result",1,"PLAN",c.submissionId,"task",1,"hash",b,null,null,
                c.catalogDigest,c.contextDigest,plan.plan_id,"小樽",emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),plan)
            val auth=TravelAuthorization(c,input.baseline,c.sources)
            val review=r.trialImport(r.planProposal(auth,answer,TravelEdits(),emptyList(),ImportOptions(b,ImportMode.LIBRARY)))
            assertTrue(r.places.currentLibrary(b).first().isEmpty())
            val row=r.applyImport(review)
            val item=r.places.currentLibrary(b).first().single()
            val details=TravelServices(Transport{_,_->"""{"id":"cloud","displayName":{"text":"運河"}}""".toByteArray()},"ja").details("cloud")
            val binding=r.commitMatch(r.previewMatch(item,details),MatchDecision(details.id))
            val own=r.places.currentLibrary(b).first().single()
            val duplicate=r.savePlace(b,null,PlaceFields("運河"),Preference(),Tags())
            r.commitMatch(r.previewMatch(own,localOther=duplicate.id),MatchDecision(binding.id,duplicate.id))
            assertTrue(runCatching{r.undoExchange(row)}.isFailure)
            assertEquals(item.place.id,r.places.byGoogle(b,details.id)!!.placeId)
            assertEquals(item.place.id,r.places.canonical(b,duplicate.id))
            assertEquals("夕方",r.places.allTags(b,item.place.id).single().label)
            db.verifyTravel()
        }finally{db.close();root.deleteRecursively()}
    }

    @Test fun remoteRowsUseOnlyReturnedEvidenceAndExplicitHoursMask(){
        val calls=mutableListOf<UsageCharge>()
        val api=TravelServices(Transport{_,cost->
            calls+=cost
            """{"places":[{"id":"local","displayName":{"text":"合成"},
            "location":{"latitude":43.201,"longitude":141.0},"businessStatus":"OPERATIONAL",
            "timeZone":{"id":"Asia/Tokyo"},"regularOpeningHours":{"periods":[{"open":{"day":0,"hour":0}}]},
            "currentOpeningHours":{"periods":[],"openNow":false}}]}""".toByteArray()
        },"ja")
        val center=GeoPoint(43.2,141.0)
        val area=SearchArea(center,500)
        api.search("","cafe",area,true,false)
        val found=api.search("","cafe",area,true,false,hours=true).single()
        assertEquals(listOf(Sku.NEARBY_PRO,Sku.NEARBY_ENTERPRISE),calls.map{it.sku})
        assertFalse("currentOpeningHours" in calls.first().fields)
        assertTrue("currentOpeningHours" in calls.last().fields)
        val now=Instant.parse("2027-02-08T02:00:00Z")
        val result=found.searchEvidence(center,now,"2027-02-09",LocalTime.NOON)
        assertEquals(111,result.metres)
        assertEquals(false,result.atFetch)
        assertEquals(false,result.atTarget)
        assertEquals(true,found.searchEvidence(center,now,"2027-02-18",LocalTime.NOON).atTarget)
        assertNull(found.copy(openNow=null,extra=PlaceExtra()).searchEvidence(center,now,"2027-02-09",LocalTime.NOON).atTarget)
        assertNull(found.copy(extra=found.extra.copy(zone="America/New_York"))
            .searchEvidence(center,now,"2027-03-14",LocalTime.of(2,30)).atTarget)
        assertNull(found.copy(extra=found.extra.copy(zone=null))
            .searchEvidence(center,now,"2027-02-09",LocalTime.NOON).atTarget)
        assertEquals(SearchEvidence(null,null,null,false),found.searchEvidence(center,now,"2027-02-09",LocalTime.NOON,false))
    }
}

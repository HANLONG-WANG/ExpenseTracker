package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.backup.openYohakuDatabase
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.travel.share.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.domain.model.Currency
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TripExchangeTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun selectedFieldsPhotosAndHotelAreTheOnlyPublishedInputs()=runBlocking<Unit>{
        val dir=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(dir,"test.db").path)
        val ledger=LedgerRepository(db,mediaRoot=File(dir,"media"))
        val repo=TravelRepository(ledger)
        try{
            val b=ledger.createBook("旅",Currency.JPY)
            ledger.setActivityMode(b,true)
            val d="2030-02-10"
            val a=ledger.saveActivity(b,"北海道","2030-02-08","2030-02-12",null)
            val zone="Asia/Tokyo"
            require(repo.commit(repo.preview(b,a,TripAction.SAVE,TripSettings(zone))))
            val g=repo.saveFound(b,FoundPlace("fixture-id",PlaceFields("小樽運河",address="PRIVATE HOUSE",latE7=432006000,lngE7=1410010000),
                PlaceExtra(credits=listOf("Synthetic Credit"))),repo.state(b,a).trip)
            val t=repo.state(b,a).trip
            val input=stageIncoming(dir,newKey(),listOf(MediaSource("PRIVATE-PHOTO.webp","image/webp"){context.resources.openRawResource(R.drawable.travel_magazine_canal)}))
            val photo=repo.adopt(input,FileTarget(b,a,date=d,kind="PHOTO",tripUuid=t.tripUuid)).single()
            val state=repo.state(b,a)
            val stop=Stop(date=d,title="小樽運河",place=g.id,revision=g.currentRevisionId,time="09:37",minutes=60,note="PRIVATE NOTE")
            val omitted=Stop(date="2030-02-08",title="PRIVATE DAY")
            val o=Order(title="運河の宿",type="STAY",state="BOOKED",reference="PRIVATE TICKET",address="PRIVATE HOTEL",
                stay=Stay(Stamp(d,"15:30",zone),Stamp("2030-02-12","11:00",zone)))
            val p=state.plan.insert(omitted).insert(stop).reserve(o,0)
            require(repo.applyPlan(repo.previewPlan(state,p,"ORDER",external=true)))
            val selection=TripScope(fields=mapOf(g.currentRevisionId to setOf("name","coordinates")),risk=true,
                originalsConfirmed=true,assets=setOf(photo.id))
            val root=repo.state(b,a).trip
            val offer=PublicationChoice("magazine",true,setOf(d),setOf(stop.id),setOf(o.id),
                listOf(Chapter.ROUTE,Chapter.PHOTO,Chapter.PLACE,Chapter.MAP,Chapter.STAY),selection)
            val output=File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?:dir.path,"travel-f-selected")
            val model=repo.publication(context,root,offer)
            assertFalse(model.toString().contains("PRIVATE"))
            assertTrue(model.toString().contains("15:30"))
            assertTrue(model.toString().contains("Google Maps"))
            assertTrue(model.blocks.any{it.url?.endsWith("43.2006%2C141.001")==true})
            assertFalse(model.toString().contains("11:00"))
            val product=repo.publishLocal(context,root,offer,output)
            assertTrue(product.images.all{!it.readBytes().toString(Charsets.ISO_8859_1).contains("Exif")})
            val unapproved=offer.copy(scope=selection.copy(risk=false))
            assertTrue(runCatching{repo.publication(context,root,unapproved)}.isFailure)
            val zip=File(dir,"fields.yohaku-trip")
            repo.writeTrip(root,selection,zip)
            val pkg=TripArchive.read(zip,dir)
            assertEquals("小樽運河",pkg.header.places.single().values().name)
            assertEquals("",pkg.header.places.single().values().address)
            val other=ledger.createBook("目的",Currency.JPY)
            ledger.setActivityMode(other,true)
            repo.applyImport(repo.trialImport(repo.reviewImport(pkg,ImportOptions(other,ImportMode.RESTORE))))
            val site=repo.places.library(other).first().single()
            assertEquals(g.currentRevisionId!=site.place.currentRevisionId,true)
            assertTrue(repo.places.sources(other,site.place.currentRevisionId).all{it.origin=="GOOGLE_PLACES"})
            db.verifyTravel()
        }finally{db.close();dir.deleteRecursively()}
    }
    @Test fun portableTripAndMerge()=runBlocking<Unit>{
        val dir=File(context.cacheDir,newKey()).apply{mkdirs()}
        val db=openYohakuDatabase(context,File(dir,"test.db").path)
        val ledger=LedgerRepository(db,mediaRoot=File(dir,"media"))
        val repo=TravelRepository(ledger)
        try{
            val returned=File(dir,"workbench.yohaku-trip")
            InstrumentationRegistry.getInstrumentation().context.assets.open("travel/returned.yohaku-trip").use{input->returned.outputStream().use{input.copyTo(it)}}
            val changed=TripArchive.read(returned,dir)
            assertEquals("11:30",changed.work.nodes.single{it.title=="海辺公園"}.time)
            val supplied=File(dir,"input.yohaku-trip")
            InstrumentationRegistry.getInstrumentation().context.assets.open("travel/journey.yohaku-trip").use{input->supplied.outputStream().use{input.copyTo(it)}}
            val untouched=TripArchive.read(supplied,dir).work.nodes.single{it.title=="PRIVATE"}
            assertEquals(untouched,changed.work.nodes.single{it.id==untouched.id})
            val image=changed.blobs.getValue(changed.assets.single().sha256)
            assertEquals("go.png",changed.assets.single().name)
            val picture=android.graphics.BitmapFactory.decodeFile(image.path)
            assertEquals(android.graphics.Color.GREEN,picture.getPixel(120,120))
            assertEquals(picture.height,picture.width*2)
            picture.recycle()
            val truncated=File(dir,"truncated.yohaku-trip").also{returned.copyTo(it)}
            java.io.RandomAccessFile(truncated,"rw").use{it.setLength(it.length()-10)}
            assertTrue(runCatching{TripArchive.read(truncated,dir)}.isFailure)
            val b=ledger.createBook("札幌",Currency.JPY)
            val dest=ledger.createBook("北海道",Currency.JPY)
            ledger.setActivityMode(b,true);ledger.setActivityMode(dest,true)
            val a=ledger.saveActivity(b,"小樽","2030-02-01","2030-02-04",null)
            val zone="Asia/Tokyo"
            require(repo.commit(repo.preview(b,a,TripAction.SAVE,TripSettings(zone,guests=1))))
            val bytes="選んだ原本".toByteArray()
            val input=stageIncoming(dir,newKey(),listOf(MediaSource("ticket.txt","text/plain"){bytes.inputStream()}))
            val t=repo.state(b,a).trip
            val file=repo.adopt(input,FileTarget(b,a,tripUuid=t.tripUuid)).single()
            val state=repo.state(b,a)
            val stop=Stop(date="2030-02-02",title="運河",time="09:37",note="excluded")
            val me=repo.details(b,a)!!.members.first().id
            val o=Order(title="旅館",type="STAY",state="BOOKED",reference="hidden",people=listOf(me),assets=listOf(file.id),
                stay=Stay(Stamp("2030-02-01","15:00",zone),Stamp("2030-02-04","10:00",zone)))
            val cost=Cost(o.id,o.title,Quote(TravelPrice(35000,"JPY")).allocate(listOf(me),me,paid=10000))
            val p=state.plan.insert(stop).reserve(o,0).price(cost,o.id)
            require(repo.applyPlan(repo.previewPlan(state,p,"ORDER",external=true)))
            val edition=repo.saveVersion(repo.state(b,a),"晴",listOf(stop.date),activate=false)
            val scope=TripScope(assets=setOf(file.id),versions=setOf(edition.id),originalsConfirmed=true)
            suspend fun round():TripPackage{
                val zip=File(dir,newKey()+".yohaku-trip")
                repo.writeTrip(repo.state(b,a).trip,scope,zip)
                return TripArchive.read(zip,dir)
            }
            val first=round()
            assertEquals("",first.work.orders.single().reference)
            assertEquals("",first.work.nodes.single{it.id==stop.id}.note)
            assertEquals(0L,first.work.costs.single().quote.declared)
            val yen=ledger.createBook("為替",Currency.CNY)
            ledger.setActivityMode(yen,true)
            val converted=repo.reviewImport(first,ImportOptions(yen,ImportMode.RESTORE,rate="0.05"))
            assertEquals(175000L,converted.after.plan.costs.single().baseAmount("CNY"))
            val ordinary=ledger.saveActivity(dest,"小樽","2030-02-01","2030-02-04",
                com.yohaku.expensetracker.domain.model.Money(Currency.JPY,54000),excludeMonthly=true)
            val participant=ledger.saveFriend(dest,"葵")
            ledger.addParticipant(dest,ordinary,participant)
            val existing=ledger.dao.activity(dest,ordinary)
            val attach=repo.trialImport(repo.reviewImport(first,ImportOptions(dest,ImportMode.RESTORE,attachActivity=ordinary)))
            assertNull(repo.dao.trip(dest,ordinary))
            val attached=repo.applyImport(attach)
            assertEquals(ordinary,attached.activity)
            assertEquals(existing,ledger.dao.activity(dest,ordinary))
            assertTrue(repo.state(dest,ordinary).plan.nodes.any{it.title==stop.title})
            repo.undoExchange(attached)
            assertNull(repo.dao.trip(dest,ordinary))
            assertEquals(existing,ledger.dao.activity(dest,ordinary))
            assertEquals(participant,ledger.dao.participants(dest,ordinary).single().friendId)
            val review=repo.reviewImport(first,ImportOptions(dest,ImportMode.RESTORE))
            val failure=runCatching{repo.applyImport(review){error("simulated write failure")}}.exceptionOrNull()
            assertEquals("simulated write failure",failure?.message)
            assertTrue(repo.dao.observeTrips(dest).first().isEmpty())
            val receipt=repo.applyImport(review)
            val loaded=repo.state(dest,receipt.activity)
            assertEquals(3,loaded.plan.orders.single().stay!!.nights.size)
            assertTrue(loaded.versions.any{it.name=="晴"})
            val ticket=repo.places.assets(dest,receipt.activity).first().single()
            assertArrayEquals(bytes,ledger.mediaFile(ledger.dao.file(dest,ticket.fileId!!)!!).readBytes())
            assertNull(ledger.dao.features(dest)!!.activeActivityId)
            assertTrue(runCatching{repo.reviewImport(first,ImportOptions(dest,ImportMode.RESTORE))}.isFailure)
            val copy=repo.applyImport(repo.reviewImport(first,ImportOptions(dest,ImportMode.COPY,start="2031-03-01",end="2031-03-04")))
            assertTrue(repo.state(dest,copy.activity).plan.orders.single().assets.isEmpty())
            repo.undoExchange(copy)
            suspend fun change(state:PlanState,time:String){
                require(repo.applyPlan(repo.previewPlan(state,state.plan.copy(nodes=state.plan.nodes.map{if(it.id==stop.id)it.copy(time=time)else it}))))
            }
            change(repo.state(b,a),"11:30")
            val next=round()
            change(loaded,"12:00")
            val options=ImportOptions(dest,ImportMode.MERGE,repo.state(dest,receipt.activity).trip)
            val conflict=repo.reviewImport(next,options).differences.single{it.conflict&&it.key.startsWith("node/"+stop.id)}
            val merged=repo.applyImport(repo.reviewImport(next,options.copy(choices=mapOf(conflict.key to true))))
            val revised=repo.state(dest,receipt.activity)
            assertEquals("11:30",revised.plan.nodes.single{it.id==stop.id}.time)
            repo.savePrep(revised.trip,Preparation(listOf(CheckItem("鞄"))))
            repo.undoExchange(merged)
            val restored=repo.state(dest,receipt.activity)
            assertEquals("12:00",restored.plan.nodes.single{it.id==stop.id}.time)
            assertEquals("鞄",restored.prep.items.single().title)
            db.verifyTravel()
        }finally{db.close();dir.deleteRecursively()}
    }
}

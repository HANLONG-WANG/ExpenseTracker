package com.yohaku.expensetracker

import android.graphics.Bitmap
import com.yohaku.expensetracker.domain.travel.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.components.NoticeTone
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class TravelMoneyFlowTest {
    private val width=if(testOption("narrow"))320 else 384
    @get:Rule(order=0) val metrics=object:org.junit.rules.ExternalResource(){
        override fun before(){TravelTestActivity.width=width}
        override fun after(){TravelTestActivity.width=null}
    }
    @get:Rule(order=1) val ui=createAndroidComposeRule<TravelTestActivity>()
    private fun tap(tag:String) {
        ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
        if(ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().size<=1)ui.press(tag)
        else {
            val node=ui.onNodeWithTag(tag)
            if(ui.onAllNodes(hasTestTag(tag) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty())node.performScrollTo()
            node.performClick()
            ui.waitForIdle()
        }
    }
    private fun shot(name:String,pageOnly:Boolean=false) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.waitForIdle(350,5000)
        val context=instrumentation.targetContext
        val output=InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let{File(it)}?:context.getExternalFilesDir(null)
        val file=File(output,"travel-c/$name.png");file.parentFile!!.mkdirs();
        if(android.os.Build.VERSION.SDK_INT>=29)ui.runOnIdle{
            val windows=android.view.inspector.WindowInspector.getGlobalWindowViews().filter{it.isShown&&it.width>0}
            val facts=windows.map{view->
                val config=view.resources.configuration
                val dp=view.width/view.resources.displayMetrics.density
                "${config.screenWidthDp}dp @${config.densityDpi} sp×${config.fontScale} content=$dp"
            }
            File(file.parentFile,"windows.txt").appendText("$name $facts\n")
            check(windows.isNotEmpty()&&windows.all{v->
                val config=v.resources.configuration
                config.screenWidthDp==width&&config.fontScale==(if(width==320)1.3f else 1f)
            }){"Window metrics $name $facts"}
        }
        val image=if(pageOnly)ui.onRoot().captureToImage().asAndroidBitmap() else instrumentation.uiAutomation.takeScreenshot()
        file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }
    @Test fun moneyFromActivityAndOrder()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(context.cacheDir,"travel-ui-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val media=File(context.cacheDir,"tb-media-"+UUID.randomUUID()).apply{mkdirs()}
        val repo=LedgerRepository(db,java.time.Clock.fixed(java.time.Instant.parse("2026-12-28T00:00:00Z"),java.time.ZoneId.of("Asia/Tokyo")),media)
        val vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock))
        fun shown(tag:String)=ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        fun waitFor(tag:String)=ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};shown(tag)&&!vm.busy.value}
        try {
            ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
            for((theme,language) in testLooks(this@TravelMoneyFlowTest)) {
                val b=repo.createBook("旅",Currency.JPY,theme,language)
                repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
                repo.setActivityMode(b,true)
                val a=repo.saveActivity(b,if(language=="ja")"冬の北海道" else "北海道冬季旅行","2027-02-08","2027-02-15",Money(Currency.JPY,180000),true)
                repo.setActivityMode(b,true,a)
                val r=vm.travel
                val city=Cities.catalog(b)[1]
                assertTrue(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=listOf(city),guests=1))))
                val date="2027-02-08"
                val ja=language=="ja"
                val account=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,200000),"2026-10-01")
                val category=repo.saveCategory(b,if(ja)"宿泊" else "住宿",EntryKind.EXPENSE,null)
                val me=r.details(b,a)!!.members.single{it.kind=="ME"}.id
                val hotel=Cost("manual:hotel",if(ja)"札幌ホテル" else "札幌酒店",
                    Quote(TravelPrice(45000,"JPY"),mode="SINGLE").allocate(listOf(me),me,10000,10000),category,committed=true)
                val initial=r.state(b,a)
                assertTrue(r.applyPlan(r.previewPlan(initial,initial.plan.price(hotel,hotel.target))))
                repo.saveEntry(b,EntryDraft(accountId=account,categoryId=category,date=date,activityId=a,amount="10000",merchant=hotel.title))
                prefs.select(b)
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                ui.runOnIdle{vm.navigate("life")}
                tap("activity-open-$a");waitFor("trip-orders");tap("nav-fees");waitFor("plan-costs")
                val look="$theme-$language"
                shot("$look-fees")
                for(tag in listOf("money-limits","money-party","money-cash","money-map-cost","travel-link")){
                    tap(tag);waitFor("sheet-close");shot("$look-$tag")
                    tap("sheet-close")
                }
                tap("activity-other-paid");waitFor("travel-self-only");tap("travel-self-only")
                shot("$look-other")
                tap("sheet-close")
                if(shown("activity-discard"))tap("activity-discard")
                waitFor("plan-costs");tap("plan-costs")
                waitFor("cost-"+hotel.id);shot("$look-plan")
                tap("cost-"+hotel.id)
                val key="pay-"+hotel.quote.portions.last().id
                waitFor(key);shot("$look-order")
                tap(key);waitFor("entry-amount")
                assertEquals("35000",vm.entry.value!!.amount)
                shot("$look-pay")
                tap("entry-all-currencies");shot("$look-currencies")
                assertEquals(10000L,repo.snapshot(repo.dao.book(b)!!).first().activitySpent(a))
                ui.onAllNodesWithTag("sheet-close").onLast().performClick()
                waitFor("entry-save-button")
                tap("entry-save-button")
                waitFor("entry-review-confirm")
                shot("$look-confirm")
                tap("entry-review-confirm")
                ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};!vm.busy.value&&vm.entry.value==null}
                assertEquals(45000L,repo.snapshot(repo.dao.book(b)!!).first().activitySpent(a))
                val regular=repo.saveActivity(b,if(ja)"会食" else "聚餐","2026-12-27","2026-12-28",null)
                val friend=repo.saveFriend(b,"林")
                repo.addParticipant(b,regular,friend)
                val dinner=repo.saveEntry(b,EntryDraft(accountId=account,categoryId=category,date="2026-12-28",
                    activityId=regular,amount="40000",merchant=if(ja)"会食" else "聚餐",treatEnabled=true,treatFriends=listOf(friend)))
                val current=repo.snapshot(repo.dao.book(b)!!).first()
                ui.runOnIdle{
                    vm.startRefund(current,current.eventById.getValue(dinner))
                    vm.changeEntry(b,vm.entry.value!!.copy(amount="10000",accountAmount="10000",settlementConfirmed=true,
                        refundChoice=RefundChoice("ASSIGNED",mapOf(friend to "10000"))))
                }
                waitFor("refund-benefit")
                shot("$look-refund")
                tap("entry-save-button")
                waitFor("entry-review-confirm")
                shot("$look-refund-review")
                tap("entry-review-confirm")
                ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};!vm.busy.value&&vm.entry.value==null}
                assertEquals(10000L,repo.snapshot(repo.dao.book(b)!!).first().friendBalances(regular).single().difference)
                ui.runOnIdle{vm.selectBook(b)}
                ui.waitUntil(10000){!vm.busy.value&&vm.entry.value==null}
            }
        } finally {vm.viewModelScope.cancel();scope.cancel();db.close();path.delete();media.deleteRecursively()}
    }
    @Test fun plannedPayersAndShares()=payerFlow(false)
    @Test fun combinedOrderAndCorrections()=payerFlow(true)

    @Test fun claimGuestThenPayBalance()=payerFlow(true,claiming=true)

    @Test fun guestLabelsThroughClaimSplitAndRefund()=payerFlow(false,guestLabels=true)

    private fun payerFlow(combined:Boolean,claiming:Boolean=false,guestLabels:Boolean=false)=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val path=File(context.cacheDir,"rev-${UUID.randomUUID()}.preferences_pb")
        val prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope,produceFile={path}))
        val media=File(context.cacheDir,"rev-"+UUID.randomUUID()).apply{mkdirs()}
        val repo=LedgerRepository(db,java.time.Clock.fixed(java.time.Instant.parse("2027-02-09T03:00:00Z"),java.time.ZoneId.of("Asia/Tokyo")),media)
        val vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock))
        val narrow=testOption("narrow")
        fun shown(tag:String)=ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        fun wait(tag:String)=ui.waitUntil(15000){check(vm.error.value==null){vm.error.value.toString()};shown(tag)&&!vm.busy.value}
        fun tap(tag:String){wait(tag);val n=ui.onAllNodesWithTag(tag).onLast();runCatching{n.performScrollTo()};n.performClick();ui.waitForIdle()}
        fun yen(n:Long)=Money(Currency.JPY,n)
        try{
            ui.setContent{NativeApp(vm,haptics=RecordingHapticOutput())}
            for((theme,language) in testLooks(this@TravelMoneyFlowTest)){
                val ja=language=="ja"
                val b=repo.createBook("旅",Currency.JPY,theme,language);repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true));repo.setActivityMode(b,true)
                val a=repo.saveActivity(b,if(ja)"冬の北海道" else "北海道冬季旅行","2027-02-08","2027-02-12",yen(180000),false)
                val friend=repo.saveFriend(b,"小林");repo.addParticipant(b,a,friend)
                val tr=vm.travel
                check(tr.commit(tr.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",cities=listOf(Cities.catalog(b)[1]),guests=if(guestLabels)2 else 1))))
                val m=tr.details(b,a)!!.members;val me=m.single{it.kind=="ME"}.id;val pal=m.single{it.friendId==friend}.id;val guest=m.last{it.kind=="GUEST"}.id
                val account=repo.saveAccount(b,if(ja)"銀行" else "银行",AccountType.BANK,Currency.JPY,yen(900000),"2026-10-01")
                val cat=repo.saveCategory(b,if(ja)"宿泊" else "住宿",EntryKind.EXPENSE,null)
                suspend fun state()=tr.state(b,a)
                suspend fun snap()=repo.snapshot(repo.dao.book(b)!!).first()
                if(guestLabels){
                    val look="$theme-$language"+if(narrow)"-n" else ""
                    val y=repo.saveFriend(b,"山田")
                    val (one,two)=m.filter{it.kind=="GUEST"}
                    val first=if(ja)"同行者 2"else "同行人 2"
                    val second=if(ja)"同行者 3"else "同行人 3"
                    val old=if(ja)"山田（元の同行者 3）"else "山田（原同行人 3）"
                    val event=repo.saveEntry(b,EntryDraft(accountId=account,categoryId=cat,date="2027-02-09",amount="9000",merchant="民宿",activityId=a))
                    val parts=listOf("ME",one.party(),two.party())
                    val split=ShareInput("ME",parts,yen(9000),yen(9000),"民宿","2027-02-09",TreatSplitMode.AMOUNTS,
                        parts.associateWith{"3000"},event=event)
                    tr.commitSharing(tr.previewSharing(state().trip,split))
                    val initial=snap()
                    val original=initial.source(initial.eventById.getValue(event))
                    fun textNode(label:String)=ui.onAllNodesWithText(label,substring=true).onLast()
                    fun bill(){
                        tap("nav-fees");tap("money-party");wait("party-"+guest)
                        ui.onNode(hasText("JPY 9,000",substring=true) and hasAnyAncestor(hasTestTag("party-"+guest)))
                            .performScrollTo().performClick()
                        wait("edit-assignment")
                    }
                    prefs.select(b);ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                    ui.runOnIdle{vm.navigate("life")};tap("activity-open-$a");bill()
                    textNode(first).assertExists();textNode(second).assertExists()
                    shot("$look-1-before");tap("sheet-close");tap("sheet-close")
                    tap("nav-overview");tap("trip-preferences");tap("trip-party")
                    val label=if(ja)"名前未設定の同行者に友達を割り当てる"else "为未具名同行人指定朋友"
                    wait("select-trigger-$label · $first");tap("select-trigger-$label · $second");tap("claim-friend-$y")
                    tap("trip-preview");wait("trip-confirm")
                    ui.onNodeWithTag("trip-confirm").performScrollTo();shot("$look-2-claim")
                    tap("trip-confirm");ui.waitUntil(15000){!vm.busy.value&&!shown("trip-confirm")}
                    val other=repo.saveFriend(b,"美咲")
                    repo.addParticipant(b,a,other)
                    val seats=tr.details(b,a)!!.members.associateBy{it.id}
                    assertEquals(2,seats.getValue(one.id).position);assertEquals(3,seats.getValue(two.id).position)
                    assertEquals(y,seats.getValue(two.id).friendId)
                    val claimed=snap()
                    assertEquals(original,claimed.source(claimed.eventById.getValue(event)))
                    bill()
                    textNode(first).assertExists();textNode(old).assertExists();shot("$look-3-bill")
                    textNode(if(ja)"支出の分担"else "分配支出").performScrollTo().performClick()
                    wait("travel-share-review")
                    fun weights(values:List<String>){
                        parts.zip(values).forEach{(key,value)->
                            ui.onNodeWithTag("plan-field-weight"+key).performScrollTo().performTextReplacement(value)
                        }
                        ui.waitForIdle()
                    }
                    weights(listOf("1800","2700","4500"))
                    textNode("$first · JPY").assertExists();textNode("$old · JPY").assertExists();shot("$look-4-amount")
                    tap("travel-split-PERCENT")
                    weights(listOf("20","30","50"))
                    textNode("$first · %").assertExists();textNode("$old · %").assertExists();shot("$look-5-percent")
                    tap("travel-share-review");wait("travel-share-save")
                    textNode(old).assertExists();textNode("JPY 4,500").assertExists();shot("$look-6-preview")
                    tap("sheet-close");tap("sheet-close")
                    if(shown("activity-discard"))tap("activity-discard")
                    repeat(2){if(shown("sheet-close"))tap("sheet-close")}
                    assertEquals(original,snap().source(claimed.eventById.getValue(event)))
                    ui.runOnIdle{
                        vm.startRefund(claimed,claimed.eventById.getValue(event))
                        vm.changeEntry(b,vm.entry.value!!.copy(amount="900",accountAmount="900",settlementConfirmed=true))
                    }
                    tap("select-trigger-"+if(ja)"返金の配分"else "退款受益人")
                    textNode(if(ja)"金額を指定"else "指定金额").performScrollTo().performClick()
                    for((slot,n) in listOf(one to "300",two to "600")){
                        val tag="benefit-"+slot.party()
                        wait(tag)
                        ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(tag))).performScrollTo().performTextReplacement(n)
                    }
                    textNode("$first · JPY").assertExists();textNode("$old · JPY").assertExists();shot("$look-7-refund")
                    tap("entry-save-button");wait("entry-review-confirm")
                    textNode(old).performScrollTo();shot("$look-8-confirm")
                    tap("entry-review-confirm");ui.waitUntil(15000){!vm.busy.value&&vm.entry.value==null}
                    val after=snap()
                    assertEquals(listOf(3000L,2700L,2400L),after.netParts(after.source(after.eventById.getValue(event))).map{it.minor})
                    assertEquals(0L,after.friendBalances(a).single{it.friend.id==y}.difference)
                    ui.runOnIdle{vm.selectBook(b)};ui.waitUntil(15000){!vm.busy.value}
                    continue
                }
                fun cost(k:String,n:Long,booked:Boolean,who:List<String>,payer:String?,shares:Map<String,Long> = emptyMap())=
                    Cost("manual:"+k,k,Quote(TravelPrice(n,"JPY"),mode=if(payer==null)"UNKNOWN"else "SINGLE").allocate(who,payer,shares=shares),cat,committed=booked,dates=listOf("2027-02-09"))
                val x=state()
                val o=Order(title=if(ja)"札幌ホテル" else "札幌酒店",type="STAY",state="BOOKED",people=listOf(me),stay=Stay(Stamp("2027-02-08","15:00","Asia/Tokyo"),Stamp("2027-02-10","10:00","Asia/Tokyo")))
                val hotel=Cost(o.id,o.title,Quote(TravelPrice(20000,"JPY"),mode="SINGLE").allocate(listOf(me),me),cat,committed=true,dates=o.stay!!.nights)
                val uneven=cost(if(ja)"温泉" else "温泉旅馆",40000,true,listOf(me,pal),me,mapOf(me to 30000L,pal to 10000L))
                val byPal=cost(if(ja)"レンタカー" else "租车",12000,true,listOf(me,pal),pal)
                val palOnly=cost(if(ja)"友人の土産" else "朋友特产",6000,true,listOf(pal),pal)
                val guestPaid=cost(if(ja)"タクシー" else "出租车",8000,true,listOf(me,guest),guest)
                val unknown=cost(if(ja)"お茶" else "茶饮",5000,true,listOf(me),null)
                val withGuest=cost(if(ja)"遊覧船" else "游船",9000,true,listOf(me,pal,guest),me)
                val only=cost(if(ja)"お土産" else "礼品",6000,true,listOf(pal),me)
                val food=cost(if(ja)"食費" else "餐饮",15000,false,listOf(me),me)
                val wrong=cost(if(ja)"美術館" else "美术馆",3000,true,listOf(me),me)
                if(combined){
                    val look="$theme-$language"+if(narrow)"-n" else ""
                    val later=if(claiming)repo.saveFriend(b,"山田")else null
                    val mine=if(ja)30000L else 20000L
                    val stay=if(claiming)o.copy(title="民宿",people=listOf(me,guest))else o.copy(title=uneven.title,people=listOf(me,pal))
                    val lodging=(if(claiming)cost("民宿",40000,true,stay.people,me,mapOf(me to mine,guest to 40000L-mine))else uneven)
                        .copy(target=stay.id,dates=stay.stay!!.nights)
                    val claim=cost(if(ja)"切符" else "车票",3500,true,listOf(me),me).copy(
                        quote=Quote(TravelPrice(3500,"JPY")).allocate(listOf(me),me,paid=3500,paidDate="2027-02-09"))
                    val plan=x.plan.reserve(stay,1).copy(costs=listOf(lodging,wrong,withGuest,claim))
                    check(tr.applyPlan(tr.previewPlan(x,plan,"ORDER",external=true)))
                    val part=lodging.quote.portions.single().id
                    val claimId=claim.quote.portions.single().id
                    val t=state().trip
                    val booked=repo.saveEntry(b,EntryDraft(accountId=account,categoryId=cat,amount="3500",activityId=a,date="2027-02-09",
                        travelPayment=PaymentRequest(t.tripUuid,a,t.revision,listOf(MatchLine(claimId,3500,3500)))))
                    repo.deleteEntry(b,booked)
                    prefs.select(b);ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                    ui.runOnIdle{vm.navigate("life")}
                    tap("activity-open-$a")
                    fun order(){tap("trip-orders");tap("order-"+stay.id);tap("cost-"+lodging.id)}
                    fun amount(n:String){
                        ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("entry-amount"))).performScrollTo().performTextReplacement(n)
                        ui.waitForIdle()
                    }
                    fun save(pic:String?=null){
                        tap("entry-save-button");wait("entry-review-confirm")
                        if(pic!=null)shot("$look-$pic")
                        if(pic=="8-reprice"&&visualEnabled()){
                            ui.onAllNodesWithText("JPY 2,800",substring=true).onLast().performScrollTo()
                            shot("$look-9-repriced")
                        }
                        tap("entry-review-confirm")
                        ui.waitUntil(15000){check(vm.error.value==null){vm.error.value.toString()};!vm.busy.value&&vm.entry.value==null}
                    }
                    order();tap("pay-"+part);wait("entry-save-button")
                    if(later!=null){
                        amount("16000");save("1-deposit")
                        val first=state().accounts.links.single{it.costId==lodging.id}
                        assertEquals(mapOf("ME" to mine*2/5,"guest:"+guest to 16000L-mine*2/5),first.originals())
                        tap("trip-preferences");tap("trip-party")
                        tap("select-trigger-"+if(ja)"名前未設定の同行者に友達を割り当てる" else "为未具名同行人指定朋友")
                        wait("claim-friend-"+later)
                        ui.onNodeWithTag("claim-friend-"+later).performScrollTo()
                        shot("$look-2-choose");tap("claim-friend-"+later)
                        tap("trip-preview");wait("trip-confirm")
                        ui.onNodeWithTag("trip-confirm").performScrollTo()
                        shot("$look-3-identity")
                        tap("trip-confirm")
                        ui.waitUntil(15000){!vm.busy.value&&!shown("trip-confirm")}
                        val roster=tr.details(b,a)!!.members
                        val person=roster.single{it.id==guest}
                        assertEquals(later,person.friendId)
                        val before=snap()
                        val current=state()
                        assertEquals(0L,before.friendBalances(a).single{it.friend.id==later}.difference)
                        assertEquals(mine*3/5,before.travelTotals(current.trip,current.plan,current.accounts,roster,"MINE").points
                            .filter{it.costId==lodging.id&&it.kind=="DUE"}.sumOf{it.base})
                        order();tap("pay-"+part);wait("entry-save-button")
                        ui.waitUntil(10000){ui.onAllNodesWithText("山田").fetchSemanticsNodes().isNotEmpty()}
                        ui.onAllNodesWithText("山田").onFirst().performScrollTo()
                        shot("$look-4-rest");save("5-confirm")
                        val after=snap()
                        val z=state()
                        assertTrue(first in z.accounts.links)
                        val rest=z.accounts.links.single{it.costId==lodging.id&&it.id!=first.id}
                        assertEquals(mapOf("ME" to mine*3/5,later to 24000L-mine*3/5),rest.originals())
                        assertEquals(24000L-mine*3/5,after.friendBalances(a).single{it.friend.id==later}.difference)
                        assertEquals(40000L-mine,after.memberPayments(person,after.paymentSources(a)).share)
                        for(basis in listOf("MINE","PAID","GROUP")){
                            assertEquals(if(basis=="MINE")mine else 40000L,after.travelTotals(z.trip,z.plan,z.accounts,roster,basis).spent)
                        }
                        tap("nav-fees");tap("money-party");wait("sheet-close")
                        wait("party-"+guest)
                        ui.onNodeWithTag("party-"+guest).performScrollTo()
                        shot("$look-6-people");tap("sheet-close")
                        tap("plan-costs");tap("cost-"+claim.id);wait("correct-"+claimId)
                        shot("$look-7-deleted");tap("sheet-close");tap("sheet-close")
                        ui.runOnIdle{vm.selectBook(b)};ui.waitUntil(15000){!vm.busy.value}
                        continue
                    }
                    tap("select-trigger-"+if(ja)"他の項目もまとめて支払う" else "合付其他项目")
                    val option=hasText(wrong.title+" ·",substring=true)
                    ui.waitUntil(10000){ui.onAllNodes(option).fetchSemanticsNodes().isNotEmpty()}
                    ui.onAllNodes(option).onLast().performScrollTo().performClick()
                    wait("project-amount-"+part)
                    ui.onNodeWithTag("project-amount-"+part).performScrollTo().performTextReplacement("16000")
                    amount("19000")
                    save("1-combined")
                    val first=state().accounts.links.single{it.costId==lodging.id}
                    assertEquals(mapOf("ME" to 12000L,friend to 4000L),first.originals())
                    assertEquals(mapOf("ME" to 3000L),state().accounts.links.single{it.costId==wrong.id}.originals())
                    order();tap("linked-"+first.id);tap("edit-assignment")
                    wait("preview-assignment");shot("$look-2-rows")
                    tap("preview-assignment");wait("confirm-assignment");shot("$look-3-confirm")
                    if(visualEnabled()){
                        ui.onAllNodesWithText("JPY 3,000",substring=true).onLast().performScrollTo()
                        shot("$look-3b-museum")
                    }
                    tap("confirm-assignment")
                    ui.waitUntil(15000){check(vm.error.value==null){vm.error.value.toString()};!vm.busy.value&&!shown("confirm-assignment")}
                    assertEquals(first.originals(),state().accounts.links.single{it.id==first.id}.originals())
                    order();tap("pay-"+part);save("4-balance")
                    assertEquals(mapOf("ME" to 18000L,friend to 6000L),state().accounts.links.single{it.id!=first.id&&it.costId==lodging.id}.originals())
                    assertEquals(10000L,snap().friendBalances(a).single().difference)
                    tap("nav-fees");tap("plan-costs");tap("cost-"+claim.id);wait("correct-"+claimId)
                    shot("$look-5-deleted");tap("correct-"+claimId);wait("withdraw-claim");shot("$look-6-withdraw")
                    tap("withdraw-claim");wait("pay-"+claimId)
                    assertEquals(0L,state().plan.costs.single{it.id==claim.id}.quote.declared)
                    tap("sheet-close");tap("cost-"+withGuest.id);tap("pay-"+withGuest.quote.portions.single().id)
                    save()
                    val current=snap()
                    val event=current.activityExpenses(a).single{it.amountMinor==9000L}
                    ui.runOnIdle{vm.editEntry(current,event)}
                    wait("entry-save-button");amount("8400");tap("expense-redistribute")
                    shot("$look-7-shares");save("8-reprice")
                    assertEquals(listOf(2800L,2800L,2800L),state().accounts.assigned("E:"+event.id).single().parts().map{it.original})
                    val paid=snap()
                    val purchase=paid.activityExpenses(a).single{it.amountMinor==19000L}
                    ui.runOnIdle{
                        vm.startRefund(paid,purchase)
                        vm.changeEntry(b,vm.entry.value!!.copy(amount="3000",accountAmount="3000",settlementConfirmed=true,
                            refundChoice=RefundChoice("AUTO",target=wrong.quote.portions.single().id)))
                    }
                    wait("refund-benefit")
                    tap("select-trigger-"+if(ja)"返金の配分" else "退款受益人")
                    val assign=if(ja)"金額を指定" else "指定金额"
                    ui.onAllNodesWithText(assign).onLast().performScrollTo().performClick()
                    wait("benefit-ME")
                    ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("benefit-ME"))).performScrollTo().performTextReplacement("3000")
                    shot("$look-10-museum");save("11-refund")
                    val refunded=snap()
                    assertEquals(16000L,refunded.netParts(refunded.source(purchase)).sumOf{it.minor})
                    assertEquals(12800L,snap().friendBalances(a).single().difference)
                    ui.runOnIdle{vm.selectBook(b)};ui.waitUntil(15000){!vm.busy.value}
                    continue
                }
                check(tr.applyPlan(tr.previewPlan(x,x.plan.reserve(o,1).copy(costs=listOf(hotel,uneven,byPal,palOnly,withGuest,only,food,wrong,guestPaid,unknown)),"ORDER",external=true)))
                suspend fun pay(n:Long,date:String,c:Cost?=null,name:String="店"):String{
                    val e=repo.saveEntry(b,EntryDraft(accountId=account,categoryId=cat,amount=n.toString(),activityId=a,date=date,merchant=name))
                    if(c!=null){val t=state().trip;tr.commitPayment(tr.previewPayment(b,"E:"+e,PaymentRequest(t.tripUuid,a,t.revision,listOf(MatchLine(c.quote.portions.single().id,n,n)))))}
                    return e
                }
                val e=pay(20000,"2027-01-15",hotel,o.title)
                pay(4000,"2027-02-08",name=if(ja)"ラーメン" else "拉面");pay(1980,"2027-02-09",name=if(ja)"喫茶店" else "咖啡店")
                prefs.select(b);ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
                ui.runOnIdle{vm.navigate("life")}
                val look="$theme-$language"+if(narrow)"-n" else ""
                tap("activity-open-$a");wait("trip-orders");tap("nav-fees");wait("plan-costs");ui.waitForIdle();shot("$look-1fees")
                tap("money-limits");wait("sheet-close");shot("$look-2limits");tap("sheet-close")
                // order cancelled with a 3000 fee, 17000 returned
                run{val y=state();val live=y.plan.orders.single{it.id==o.id}
                    check(tr.applyPlan(tr.previewPlan(y,y.plan.reserve(live.copy(state="CANCELLED",cancelFee=TravelPrice(3000,"JPY")),2,covered=20000),"ORDER",external=true)))
                    repo.saveRefund(b,RefundInput(e,yen(17000),account,yen(17000),yen(17000),"2027-02-09",true))}
                val w=pay(3000,"2027-02-09",wrong,wrong.title);repo.deleteEntry(b,w)
                tap("plan-costs");tap("cost-"+hotel.id);wait("sheet-close");shot("$look-3cancelled");tap("sheet-close")
                tap("cost-"+wrong.id);wait("pay-"+wrong.quote.portions.single().id);shot("$look-4trashed");tap("sheet-close")
                tap("cost-"+byPal.id);wait("sheet-close");shot("$look-5byPal");tap("sheet-close");shot("$look-6plan")

                tap("cost-"+unknown.id)
                val unknownId=unknown.quote.portions.single().id
                wait("pay-me-"+unknownId);wait("pay-other-"+unknownId)
                tap("sheet-close")
                val target=when(theme){"magazine"->uneven;"journal"->if(narrow)guestPaid else byPal;else->if(ja&&!narrow)only else withGuest}
                val before=snap().balance(snap().accounts.single{it.id==account})
                tap("cost-"+target.id);tap("pay-"+target.quote.portions.single().id)
                val other=target==byPal||target==guestPaid
                val button=if(other)"travel-share-review"else "entry-save-button"
                val confirm=if(other)"travel-share-save"else "entry-review-confirm"
                wait(button)
                shot("$look-7pay")
                tap(button);wait(confirm);shot("$look-8confirm");tap(confirm)
                ui.waitUntil(15000){check(vm.error.value==null){vm.error.value.toString()};!vm.busy.value&&!shown(confirm)}
                val s=snap()
                val z=state()
                fun sum(k:String)=s.travelTotals(z.trip,z.plan,z.accounts,m,k).points.filter{it.costId==target.id}.sumOf{it.base}
                val part=target.quote.portions.single()
                val charge=if(other)0L else part.minor!!
                assertEquals(before-charge,s.balance(s.accounts.single{it.id==account}))
                assertEquals(charge,sum("PAID"))
                assertEquals(part.shares[me]?:0L,sum("MINE"))
                assertEquals(part.minor!!,sum("GROUP"))
                val difference=when(target){byPal->-6000L;guestPaid->0L;else->part.shares.getValue(pal)}
                assertEquals(difference,s.friendBalances(a).single().difference)
                assertEquals(1,z.accounts.links.count{it.portionId==part.id&&z.accounts.active(it)})
                ui.runOnIdle{vm.selectBook(b)};ui.waitUntil(15000){!vm.busy.value}
            }
        }finally{vm.viewModelScope.cancel();scope.cancel();db.close();path.delete();media.deleteRecursively()}
    }
}

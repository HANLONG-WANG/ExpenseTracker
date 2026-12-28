package com.yohaku.expensetracker

import android.content.Intent
import android.graphics.Bitmap
import java.io.File
import com.yohaku.expensetracker.domain.model.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.platform.*
import com.yohaku.expensetracker.ui.features.*
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*

/** Runs only in a fresh, disposable test installation. No notification permission or real provider. */
class JourneyIntentTest {
    @get:Rule val ui=createEmptyComposeRule()
    companion object {
        private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
        private val app get()=instrumentation.targetContext.applicationContext as YohakuApplication
        @JvmStatic @BeforeClass fun isolated(){
            if(!testOption("isolatedJourney"))return
            check(app.packageName.substringAfterLast(".").startsWith("tripe") && runBlocking{app.repository.books.first().isEmpty()})
            check(!app.journey.allowed())
        }
    }
    @Before fun requireIsolated(){Assume.assumeTrue(testOption("isolatedJourney"))}
    @Test fun coldWarmAndCrossBook()=runBlocking<Unit>{
        val repo=app.repository
        val zone=ZoneId.systemDefault()
        val now=ZonedDateTime.now(zone)
        val day=now.toLocalDate().toString()
        suspend fun seed(title:String):Trip{
            val b=repo.createBook(title,Currency.JPY,"magazine","zh")
            repo.dao.putBook(repo.dao.book(b)!!.copy(initialized=true))
            repo.setActivityMode(b,true)
            val a=repo.saveActivity(b,title,day,now.plusDays(2).toLocalDate().toString(),null)
            repo.setActivityMode(b,true,a)
            val r=app.travel
            check(r.commit(r.preview(b,a,TripAction.SAVE,TripSettings(zone.id))))
            val due=now.plusMinutes(30)
            val task=CheckItem(title,due=Stamp(due.toLocalDate().toString(),due.toLocalTime().withNano(0).toString(),zone.id))
            r.savePrep(r.state(b,a).trip,Preparation(listOf(task),enabled=true,rules=mapOf("TASK" to AlertRule(true,60))))
            return r.state(b,a).trip
        }
        val first=seed("A");val other=seed("B")
        app.preferences.select(first.bookId)
        fun has(tag:String)=ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        fun await(tag:String)=ui.waitUntil(15000){has(tag)}
        val cold=app.journeyIntent(first,"tickets",day).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<MainActivity>(cold).use{activity->
            lateinit var vm:AppViewModel
            activity.onActivity{vm=ViewModelProvider(it)[AppViewModel::class.java]}
            fun send(i:Intent)=activity.onActivity{it.startActivity(Intent(i))}
            await("new-ticket")
            activity.recreate();await("new-ticket")
            send(app.journeyIntent(first,"plan",day))
            await("plan-dates");assertFalse(has("new-ticket"))
            fun stamp(at:ZonedDateTime)=Stamp(at.toLocalDate().toString(),at.toLocalTime().withNano(0).toString(),zone.id)
            val expired=Ticket(name="A1",type="QR",start=stamp(now.minusMinutes(3)),end=stamp(now.minusMinutes(1)))
            val valid=Ticket(name="A2",type="QR",start=stamp(now),end=stamp(now.plusHours(1)))
            val prior=app.travel.state(first.bookId,first.activityId)
            val updated=prior.plan.copy(tickets=listOf(expired,valid))
            check(app.travel.applyPlan(app.travel.previewPlan(prior,updated,"TICKET")))
            assertEquals(valid.id,updated.today(now.toInstant(),zone.id).ticket?.id)
            send(app.journeyIntent(first,"tickets",day,expired.id))
            await("new-ticket")
            assertNull(vm.notice.value)
            send(app.journeyIntent(first,"plan",day))
            await("plan-dates")
            fun tap(tag:String){await(tag);ui.onNodeWithTag(tag).performClick()}
            fun budget(){
                tap("nav-fees")
                await("money-limits")
                ui.onNodeWithTag("money-limits").performScrollTo().performClick()
                await("plan-field-budget")
            }
            budget()
            send(app.journeyIntent(first,"plan",day))
            await("plan-dates")
            assertFalse(has("journey-stay"))
            budget()
            ui.onNodeWithTag("plan-field-budget").performScrollTo().performTextReplacement("180000")
            activity.recreate()
            await("plan-field-budget")
            send(app.journeyIntent(first,"plan",day))
            tap("journey-stay")
            ui.onNodeWithTag("plan-field-budget").assertTextContains("180000")
            send(app.journeyIntent(first,"plan",day))
            tap("journey-discard")
            await("plan-dates")
            assertNull(repo.dao.activity(first.bookId,first.activityId)!!.budgetMinor)
            val st=app.travel.state(other.bookId,other.activityId)
            val event=st.plan.events(st.prep,zone.id).single()
            val link=app.journeyIntent(other,"alert",key=event.delivery(st.prep))
            send(app.journeyIntent(other,"alert",key="expired"))
            ui.waitUntil(8000){vm.notice.value!=null}
            assertEquals(first.bookId,app.preferences.activeBook.first())
            activity.onActivity{vm.navigate("templates")}
            tap("template-add")
            await("template-name")
            val field=hasTestTag("template-name")
            val template=ui.onNode(hasSetTextAction() and (field or hasAnyAncestor(field)))
            template.performTextInput("LUNCH")
            send(app.journeyIntent(other,"alert",key=event.delivery(st.prep)))
            tap("journey-stay")
            template.assertTextContains("LUNCH")
            assertEquals(first.bookId,app.preferences.activeBook.first())
            send(link)
            tap("journey-discard")
            await("check-save")
            ui.onNodeWithTag("plan-field-title").assertTextContains("B").performTextReplacement("edited")
            assertEquals(other.bookId,app.preferences.activeBook.first())
            send(app.journeyIntent(other,"tickets",day))
            await("journey-stay")
            ui.onNodeWithTag("journey-stay").performClick()
            ui.onNodeWithTag("plan-field-title").assertTextContains("edited")
            send(app.journeyIntent(other,"tickets",day))
            await("journey-discard");ui.onNodeWithTag("journey-discard").performClick()
            await("new-ticket")
            assertNull(app.target(Intent(link)))
            assertEquals(first.activityId,repo.dao.features(first.bookId)!!.activeActivityId)
            assertEquals(other.activityId,repo.dao.features(other.bookId)!!.activeActivityId)
        }
    }

    private fun shot(name:String){
        if(!visualEnabled())return
        ui.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(300,5000)
        val out=File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")!!,"journey-forms").apply{mkdirs()}
        val image=instrumentation.uiAutomation.takeScreenshot()
        File(out,"$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }

    @Test fun secondStepsAndDraft()=runBlocking<Unit>{
        val repo=app.repository
        val r=app.travel
        val today=LocalDate.now(repo.clock)
        val day=today.toString()
        val end=today.plusDays(2).toString()
        for((theme,language) in testLooks(this@JourneyIntentTest)){
            val look="$theme-$language"
            val book=repo.createBook(look,Currency.JPY,theme,language)
            repo.dao.putBook(repo.dao.book(book)!!.copy(initialized=true))
            repo.setActivityMode(book,true)
            val account=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),today.minusDays(30).toString())
            val category=repo.saveCategory(book,"食事",EntryKind.EXPENSE,null)
            val tripId=repo.saveActivity(book,"北海道",day,end,null)
            check(r.commit(r.preview(book,tripId,TripAction.SAVE,TripSettings(repo.clock.zone.id))))
            val party=repo.saveActivity(book,"Party",day,end,null)
            repo.addParticipant(book,party,repo.saveFriend(book,"Yuki"))
            repo.saveFriend(book,"Hana")
            val state=r.state(book,tripId)
            val me=r.details(book,tripId)!!.members.single{it.kind=="ME"}.id
            fun cost(name:String,value:Long)=Cost("manual:"+name,name,Quote(TravelPrice(value,"JPY"),mode="SINGLE")
                .allocate(listOf(me),me),category,committed=true,dates=listOf(day))
            val costs=listOf(cost("寿司",6000),cost("天ぷら",2000))
            check(r.applyPlan(r.previewPlan(state,state.plan.copy(costs=costs))))
            val trip=r.state(book,tripId).trip
            app.preferences.select(book)
            fun intent()=app.journeyIntent(trip,"plan",day)
            ActivityScenario.launch<MainActivity>(intent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use{activity->
                lateinit var vm:AppViewModel
                activity.onActivity{vm=ViewModelProvider(it)[AppViewModel::class.java]}
                fun has(tag:String)=ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
                fun await(tag:String)=ui.waitUntil(10000){check(vm.error.value==null){vm.error.value.toString()};has(tag)&&!vm.busy.value}
                fun tap(tag:String){
                    await(tag)
                    val node=ui.onAllNodesWithTag(tag).onLast()
                    if(ui.onAllNodes(hasTestTag(tag) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty())node.performScrollTo()
                    node.performClick();ui.waitForIdle()
                }
                fun field(tag:String):SemanticsNodeInteraction{
                    await(tag)
                    val match=hasTestTag(tag)
                    return ui.onNode(hasSetTextAction() and (match or hasAnyAncestor(match)))
                }
                fun send(){activity.onActivity{it.startActivity(intent())}}
                fun stay(name:String){
                    send();await("journey-stay");shot("$look-$name");tap("journey-stay")
                }
                fun discard(){
                    send();tap("journey-discard");await("plan-dates")
                    assertFalse(has("journey-stay"))
                }
                await("plan-dates")
                fun settings(){tap("nav-overview");tap("activity-more");tap("trip-settings")}
                settings();tap("trip-preview");await("trip-confirm");send();await("plan-dates")
                assertFalse(has("journey-stay"))
                settings();tap("trip-party");tap("trip-guest-add");tap("trip-preview");await("trip-confirm")
                stay("party");await("trip-confirm");tap("sheet-close");tap("trip-party")
                ui.onNodeWithText(if(language=="ja")"名前未設定 1 人" else "未具名 1 人").assertExists()
                tap("trip-preview");await("trip-confirm");discard()
                assertEquals(0,r.details(book,tripId)!!.settings().guests)
                tap("nav-overview");tap("activity-more");tap("activity-edit")
                tap("date-field-1");tap("calendar-quick-7");if(has("calendar-done"))tap("calendar-done")
                tap("activity-save");await("activity-confirm-withdraw")
                stay("date");await("activity-confirm-withdraw")
                ui.onNodeWithText("$day – ${today.plusDays(7)}").assertExists()
                discard()
                assertEquals(end,repo.dao.activity(book,tripId)!!.endDate)
                activity.onActivity{vm.navigate("life/$party")}
                tap("activity-other-paid");field("treat-amount").performScrollTo().performTextReplacement("5000")
                fun addFriend(){tap(if(has("payer-add-friend"))"payer-add-friend" else "split-add-friend");await("friends-add")}
                addFriend();stay("friend");tap("sheet-close");field("treat-amount").assertTextContains("5000")
                addFriend();discard()
                fun upload(){
                    activity.onActivity{vm.navigate("home");vm.openStatementConversion(book)}
                    await("statement-upload-more")
                }
                upload();send();await("plan-dates")
                assertNull(vm.statementUpload.value);assertFalse(has("statement-upload-more"))
                upload();tap("statement-upload-more")
                field("statement-cloud-title").performScrollTo().performTextReplacement("WINTER")
                stay("upload");field("statement-cloud-title").assertTextContains("WINTER")
                discard();assertNull(vm.statementUpload.value);assertFalse(has("statement-upload-more"))
                assertTrue(repo.db.cloudDao().tasks(book).first().isEmpty())
                tap("nav-overview");send();await("plan-dates")
                val lines=costs.map{c->MatchLine(c.quote.portions.single().id,c.amount!!.minor,c.amount!!.minor)}
                val request=PaymentRequest(trip.tripUuid,tripId,trip.revision,lines)
                val draft=EntryDraft(accountId=account,categoryId=category,activityId=tripId,date=day,amount="7000",travelPayment=request)
                fun snapshot()=requireNotNull((vm.state.value as AppState.Ready).snapshot)
                activity.onActivity{vm.startPlannedEntry(snapshot(),draft)}
                val part="project-amount-"+lines.first().portion
                field(part).performScrollTo().performTextClearance()
                tap("entry-payment-date");await("entry-activity-start")
                send();await("journey-stay");assertFalse(has("journey-save-draft"));tap("journey-stay")
                tap("sheet-close")
                field(part).performScrollTo().performTextReplacement("5000")
                send();await("journey-save-draft");shot("$look-draft");tap("journey-save-draft")
                ui.waitUntil(10000){vm.entry.value==null && vm.journeyTarget.value==null}
                await("plan-dates")
                val saved=repo.snapshot(repo.dao.book(book)!!).first()
                val expected=listOf(lines.first().copy(original=5000,order=5000),lines.last())
                assertEquals(expected,saved.draft!!.travelPayment!!.lines)
                assertTrue(saved.treats.isEmpty()&&saved.events.isEmpty())
                activity.onActivity{vm.resumeEntry(saved)}
                field(part).performScrollTo().assertTextContains("5000")
                assertEquals(expected,vm.entry.value!!.travelPayment!!.lines)
                shot("$look-resumed")
                if(!visualEnabled()){
                    val foreign=request.copy(lines=listOf(expected.first().copy(original=7000)))
                    activity.onActivity{vm.changeEntry(book,vm.entry.value!!.copy(amount="70",originalCurrency=Currency.USD,travelPayment=foreign))}
                    val order="field-"+if(language=="ja")"予約の支払額 · JPY" else "订单核销 · JPY"
                    field(order).performScrollTo().performTextReplacement("5200")
                    send();tap("journey-save-draft")
                    ui.waitUntil(10000){vm.entry.value==null&&vm.journeyTarget.value==null}
                    val savedForeign=repo.snapshot(repo.dao.book(book)!!).first()
                    assertEquals(5200L,savedForeign.draft!!.travelPayment!!.lines.single().order)
                }
            }
        }
    }
}

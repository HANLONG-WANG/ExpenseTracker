package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*

@RunWith(AndroidJUnit4::class)
class LedgerCalendarTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    @Before fun open() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-26T03:00:00Z"),ZoneOffset.UTC))
        vm=AppViewModel(repo,testPreferences.preferences, testReferenceRates(testPreferences.preferences,repo.clock));ui.setContent{NativeApp(vm)}
    }
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    private fun shot(name:String) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        val file=File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),"ledger-calendar/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
    }

    @Test fun calendarShowsDailyNetSpendingAndOpensTheChosenDay() {
        val amounts=mapOf(1 to 1280,2 to 2620,3 to 12800,5 to 980,6 to 2350,7 to 1640,9 to 1980,10 to 15400,11 to 3200,12 to 760,13 to 1890,14 to 300,15 to 2480,16 to 2720,17 to 4850,18 to 2100,19 to 1150,21 to 3480,22 to 1920,23 to 2300,25 to 2750,26 to 6100)
        for((theme,language) in testLooks(this@LedgerCalendarTest)) {
            val book=runBlocking {
                val book=repo.createBook("日常 $theme $language",Currency.JPY,startDate="2026-09-01",budgetMinor=120000,theme=theme,language=language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val cash=repo.saveAccount(book,"现金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,300000),"2026-09-01")
                val food=repo.saveCategory(book,"餐饮",EntryKind.EXPENSE,null)
                val daily=repo.saveCategory(book,"日用",EntryKind.EXPENSE,null)
                val salary=repo.saveCategory(book,"工资",EntryKind.INCOME,null)
                repo.setActivityMode(book,true)
                val activity=repo.saveActivity(book,"独立活动","2026-10-01","2026-10-31",null,excludeMonthly=true)
                amounts.forEach{(day,amount)->
                    val id=repo.saveEntry(book,EntryDraft(accountId=cash,categoryId=food,amount=amount.toString(),date="2026-10-%02d".format(day),merchant="店 $day",budgetExcluded=day==10))
                    if(day==3)repo.dao.putEventActivity(EventActivityEntity(book,id,activity))
                }
                repo.saveEntry(book,EntryDraft(accountId=cash,categoryId=food,amount="680",date="2026-10-24",merchant="喫茶と余白"))
                repo.saveEntry(book,EntryDraft(accountId=cash,categoryId=daily,amount="5480",date="2026-10-24",merchant="无印良品"))
                repo.saveEntry(book,EntryDraft(accountId=cash,categoryId=food,amount="2800",date="2026-10-24",merchant="鸟贵族"))
                repo.saveEntry(book,EntryDraft(kind=EntryKind.INCOME,accountId=cash,categoryId=salary,amount="250000",date="2026-10-24",merchant="工资"))
                repo.saveEntry(book,EntryDraft(accountId=cash,categoryId=food,amount="900",date="2026-09-30",merchant="上个月"))
                repo.saveEntry(book,EntryDraft(accountId=cash,categoryId=food,amount="100000",date="2026-10-30",merchant="未来"))
                vm.preferences.select(book);book
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("ledger")}
            ui.onNodeWithTag("ledger-view-calendar").performScrollTo().performClick()
            ui.onNodeWithTag("ledger-view-calendar").assertIsSelected()
            ui.onNodeWithTag("ledger-view-list").assertIsNotSelected()
            ui.onNodeWithTag("calendar-day-2026-10-24").performScrollTo()
            ui.onNodeWithTag("ledger-view-tabs").performScrollTo()
            val s=(vm.state.value as AppState.Ready).snapshot!!
            assertEquals(s.monthExpense("2026-10")-15400L-12800L,s.budgetProjection("2026-10").spentMinor)
            ui.onNode(hasText(Money(Currency.JPY,120000-(s.budgetProjection("2026-10").spentMinor-100000)).display(),substring=true) and (hasTestTag("calendar-summary") or hasAnyAncestor(hasTestTag("calendar-summary")))).assertExists()
            shot("$theme-$language-budget-excluded-month")
            // Day total: three expenses only; the same-day income is listed but not counted.
            ui.onNodeWithTag("calendar-day-2026-10-24").performScrollTo().performClick()
            ui.onNodeWithTag("calendar-day-panel").performScrollTo()
            ui.onNodeWithText("¥8,960",substring=true).assertExists()
            ui.onNodeWithTag("calendar-add-day").performScrollTo()
            shot("$theme-$language-day")
            ui.onNodeWithTag("calendar-prev").performScrollTo().performClick()
            ui.onNodeWithTag("calendar-month").assertTextContains(if(theme=="magazine")"09" else "9月",substring=true)
            ui.onNodeWithTag("calendar-day-2026-09-30").assertExists()
            ui.onNodeWithTag("calendar-next").performClick()
            ui.onNodeWithTag("page-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
        }
        ui.onNodeWithTag("calendar-day-2026-10-24").performScrollTo().performClick()
        ui.onNodeWithTag("calendar-add-day").performScrollTo().performClick()
        ui.waitUntil(10000){vm.entry.value!=null}
        assertEquals("2026-10-24",vm.entry.value!!.date)
    }
    @Test fun monthFiguresKeepTheirSizeWithAndWithoutABudget() {
        // Name, currency, first and second expense, budget.
        val books=runBlocking{listOf("short" to Triple(Currency.JPY,listOf("1280","8960"),12000000L),"long" to Triple(Currency.CNY,listOf("234567.89","1000000"),999999999L)).flatMap{(name,facts)->
            listOf(true,false).map{budgeted->
                val (currency,amounts,limit)=facts
                val book=repo.createBook(name,currency,startDate="2026-10-01",budgetMinor=if(budgeted)limit else null);repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val cash=repo.saveAccount(book,"现金",AccountType.CASH,currency,Money(currency,500000000),"2026-10-01");val food=repo.saveCategory(book,"餐饮",EntryKind.EXPENSE,null)
                amounts.forEachIndexed{i,amount->repo.saveEntry(book,EntryDraft(accountId=cash,categoryId=food,amount=amount,date="2026-10-1$i"))}
                "$name-${if(budgeted)"budget" else "open"}" to book
            }
        }}
        val drawn=mutableListOf<List<Float>>()
        for((theme,language) in testLooks(this))for((name,book) in books) {
            runBlocking{repo.updateAppearance(book,theme,language);vm.preferences.select(book)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.let{it.id==book&&it.theme==theme&&it.language==language}==true}
            ui.runOnIdle{vm.navigate("ledger")}
            ui.onNodeWithTag("ledger-view-calendar").performScrollTo().performClick()
            ui.onNodeWithTag("calendar-summary").performScrollTo();shot("$theme-$language-figures-$name")
            // The notebook writes a sentence; long amounts may shrink to their column.
            if(theme=="journal"||name.startsWith("long"))continue
            // The spent and daily figures are the same with and without a budget, so they are drawn equally wide.
            drawn+=listOf("¥10,240","¥393").map{figure->
                val result=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                val node=ui.onNode(hasText(figure) and hasAnyAncestor(hasTestTag("calendar-summary")),useUnmergedTree=true).fetchSemanticsNode()
                ui.runOnIdle{node.config[SemanticsActions.GetTextLayoutResult].action!!(result)};result.single().getLineRight(0)
            }
            if(drawn.size==2){assertEquals("$theme $language",drawn[0],drawn[1]);drawn.clear()}
        }
    }
    @Test fun swipingAfterAFilterOpensTheMonthOnADayOfTheFilteredRecords() {
        val book=runBlocking {
            val book=repo.createBook("筛选",Currency.JPY,startDate="2026-09-01");repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
            val cash=repo.saveAccount(book,"现金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,300000),"2026-09-01")
            val food=repo.saveCategory(book,"餐饮",EntryKind.EXPENSE,null);val daily=repo.saveCategory(book,"日用",EntryKind.EXPENSE,null)
            repo.saveEntry(book,EntryDraft(accountId=cash,categoryId=daily,amount="500",date="2026-09-12"))
            repo.saveEntry(book,EntryDraft(accountId=cash,categoryId=food,amount="900",date="2026-09-30"))
            vm.preferences.select(book);book
        }
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
        ui.runOnIdle{vm.navigate("ledger")}
        ui.onNodeWithTag("ledger-view-calendar").performScrollTo().performClick()
        ui.onNodeWithTag("calendar-grid").assertExists()
        ui.onNodeWithTag("ledger-filters").performScrollTo().performClick()
        ui.onNodeWithTag("select-trigger-分类").performScrollTo().performClick()
        ui.onNode(hasText("日用") and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role,androidx.compose.ui.semantics.Role.RadioButton)).performScrollTo().performClick()
        ui.onNodeWithTag("ledger-filters").performScrollTo().performClick()
        ui.onNodeWithTag("calendar-grid").performScrollTo().performTouchInput{swipeRight()}
        ui.onNodeWithTag("calendar-day-2026-09-12").assertIsSelected()
    }
}

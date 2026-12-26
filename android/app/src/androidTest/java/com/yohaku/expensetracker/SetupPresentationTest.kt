package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.components.YEmpty
import com.yohaku.expensetracker.ui.theme.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class SetupPresentationTest {
    @get:Rule val ui=createComposeRule()
    @get:Rule(order=1) val failureArtifacts=RegressionFailureArtifacts(ui)
    @Test fun homePageKeepsItsOrderWithAndWithoutBudget(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val populated=mutableStateOf(true)
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/home-page$suffix").also{it.mkdirs()}
        var compact by mutableStateOf(false)
        ui.setContent{YohakuTheme(theme.value,language.value){
            val account=AccountEntity("fixture","cash","现金","CASH","JPY",10000,"2026-10-01")
            val events=if(populated.value)listOf(EventEntity("fixture","record","EXPENSE","cash","food",300,"JPY",300,"2026-10-14","喫茶と余白","")) else emptyList()
            val postings=if(populated.value)listOf(PostingEntity("fixture","posting","record","cash",-300,"JPY","2026-10-14")) else emptyList()
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01",budgetMinor=if(populated.value)52500 else null),if(populated.value)listOf(account) else emptyList(),listOf(CategoryEntity("fixture","food","餐饮","EXPENSE")),events,postings,null,
                recurrences=if(populated.value)listOf(RecurrenceEntity("fixture","rent","房租","cash","food","JPY",30000,30000,false,"MONTHLY","2026-10-05",null,active=false)) else emptyList())
            if(compact){
                val config=android.content.res.Configuration(LocalConfiguration.current).apply{screenWidthDp=320;fontScale=1.3f}
                CompositionLocalProvider(LocalConfiguration provides config,LocalDensity provides Density(LocalDensity.current.density,1.3f)){
                    Column(Modifier.width(320.dp).safeDrawingPadding().padding(pageContentPadding())){
                        HomeCover(com.yohaku.expensetracker.domain.model.Currency.JPY,
                            com.yohaku.expensetracker.data.repository.BudgetHeadline(150000,20000,30000,0),0,
                            java.time.LocalDate.of(2026,12,26),false,{}){}
                    }
                }
            }else Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(pageContentPadding())){
                HomeScreen(snapshot,{},{},{})
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest))for(budget in listOf(true,false)){
            ui.runOnIdle{theme.value=t;language.value=l;populated.value=budget;compact=false}
            val cover=if(budget)"home-cover" else "lead-cover"
            ui.onNodeWithTag(cover).performScrollTo()
            ui.assertStacked("$t/$l/$budget",listOfNotNull(cover,if(budget)null else "home-set-budget","home-add-template","transaction-list","home-open-forecast","home-cash-note"))
            fun section(title:String)=ui.onNode(hasTestTag("section-title") and hasText(title)).getUnclippedBoundsInRoot()
            fun part(tag:String)=ui.onNodeWithTag(tag).getUnclippedBoundsInRoot()
            val recent=section(if(l=="zh")"最近记录" else "最近の記録");val cash=section(if(l=="zh")"账户现金" else "口座の現金")
            assertTrue("$t/$l/$budget recent records follow their own heading",recent.bottom<=part("transaction-list").top)
            assertTrue("$t/$l/$budget the cash heading sits between records and balances",part("transaction-list").bottom<=cash.top&&cash.bottom<=part("home-cash-note").top)
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$budget.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            if(budget)ui.onNodeWithTag("cover-daily").performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("home-cash-note").performScrollTo().assertIsDisplayed()
            // A paused rule leaves nothing to pay, yet its page stays one tap away.
            val fixed=if(l=="zh")"固定支出" else "固定費"
            ui.onNodeWithTag("home-recurring").performScrollTo().assertIsDisplayed().assertTextContains(if(budget)fixed else "＋ $fixed")
            if(budget&&l=="ja"){
                ui.runOnIdle{compact=true}
                ui.waitForIdle()
                if(t=="objects")assertEquals(part("cover-spent").bottom.value,part("cover-pending").bottom.value,1f)
                i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-ja-compact.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            }
        }
    }
    @Test fun booksPageKeepsItsOrderAndActionsReachable(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh")
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/books-page$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){
            val books=listOf(BookOverview(BookEntity("book-a","生活","JPY","2026-10-01",budgetMinor=52500),1,1),BookOverview(BookEntity("book-b","別の生活","CNY","2026-10-01",budgetMinor=12345),0,0))
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(pageContentPadding())){
                BooksScreen(books,"book-a",{},{},{})
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l}
            ui.onNodeWithTag("page-title-heading").performScrollTo().assertIsDisplayed()
            ui.assertStacked("$t/$l",listOf("page-title","book-choice-book-a","book-choice-book-b","books-create"))
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("books-manage-lifecycle").performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("books-create").performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("book-edit-book-b").performScrollTo().assertIsDisplayed()
        }
    }
    @Test fun ledgerPageKeepsItsOrderWhileFilteringAndWhenEmpty(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val populated=mutableStateOf(true)
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/ledger-page$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){
            val account=AccountEntity("fixture","cash","现金","CASH","JPY",10000,"2026-10-01")
            val events=if(populated.value)listOf(EventEntity("fixture","record","EXPENSE","cash","food",300,"JPY",300,"2026-10-14","喫茶と余白","")) else emptyList()
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01"),listOf(account),listOf(CategoryEntity("fixture","food","餐饮","EXPENSE")),events,emptyList(),null)
            Box(Modifier.fillMaxSize().safeDrawingPadding()){LedgerScreen(snapshot,{},{},onStartOn={},today=java.time.LocalDate.of(2026,10,14))}
        }}
        var expanded=false
        for((t,l) in testLooks(this@SetupPresentationTest))for(mode in listOf("populated","expanded","empty")){
            ui.runOnIdle{theme.value=t;language.value=l;populated.value=mode!="empty"}
            if(expanded!=(mode=="expanded")){ui.onNodeWithTag("ledger-filters").performScrollTo().performClick();expanded=mode=="expanded"}
            ui.onNodeWithTag("page-title-heading").performScrollTo().assertIsDisplayed()
            ui.assertStacked("$t/$l/$mode",listOf("page-title","ledger-view-tabs","ledger-type-ALL","ledger-search")+if(mode=="expanded")listOf("ledger-filter-panel") else emptyList())
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$mode.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            if(mode!="empty")ui.onAllNodes(transactionItem).onLast().performScrollTo().assertIsDisplayed()
        }
    }
    @Test fun accountDetailKeepsItsOrderAndActionsReachable(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val populated=mutableStateOf(false);var selected=""
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/account-detail-body$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){
            val account=AccountEntity("fixture","cash","现金","CASH","JPY",10000,"2026-10-01")
            val events=if(populated.value)listOf(EventEntity("fixture","record","EXPENSE","cash","food",300,"JPY",300,"2026-10-14","喫茶と余白",""),
                EventEntity("fixture","no-shop","EXPENSE","cash","food",460,"JPY",460,"2026-10-15","","")) else emptyList()
            val postings=events.map{PostingEntity("fixture","posting-${it.id}",it.id,"cash",-it.amountMinor,"JPY",it.date)}
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01"),listOf(account),listOf(CategoryEntity("fixture","food","餐饮","EXPENSE")),events,postings,null)
            Box(Modifier.fillMaxSize().safeDrawingPadding()){AccountDetail(snapshot,account,{selected=it.id},menu={AccountMenu(account,null,{selected="edit"},{selected="manage"})})}
        }}
        for((t,l) in testLooks(this@SetupPresentationTest))for(hasRecords in listOf(false,true)){
            ui.runOnIdle{theme.value=t;language.value=l;populated.value=hasRecords}
            ui.onNodeWithTag("lead-cover").performScrollTo()
            ui.assertStacked("$t/$l/$hasRecords",listOf("lead-cover","account-detail-transfer","section-heading"))
            if(hasRecords)ui.onNodeWithTag("event-no-shop").assert(hasText("餐饮") and !hasText("现金"))
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$hasRecords.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.openAccountMenu("account-detail-edit");ui.runOnIdle{assertEquals("edit",selected)}
            if(hasRecords){ui.onNodeWithText("喫茶と余白").performScrollTo().performClick();ui.runOnIdle{assertEquals("record",selected)}}
        }
    }
    @Test fun accountsPageKeepsItsOrderFromOverviewThroughAdd(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val mode=mutableStateOf("funds")
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/accounts-page$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){
            val accounts=if(mode.value=="empty")emptyList() else listOf(AccountEntity("fixture","cash","现金","CASH","JPY",10000,"2026-10-01"))+if(mode.value=="debt")listOf(AccountEntity("fixture","credit","信用卡","CREDIT","JPY",3000,"2026-10-01")) else emptyList()
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01"),accounts,emptyList(),emptyList(),emptyList(),null)
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(pageContentPadding()),verticalArrangement=Arrangement.spacedBy(15.dp)){
                AccountsScreen(snapshot,{},{})
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest))for(m in listOf("funds","debt","empty")){
            ui.runOnIdle{theme.value=t;language.value=l;mode.value=m}
            ui.onNodeWithTag("accounts-overview").performScrollTo()
            if(m=="funds")ui.onAllNodesWithText("¥10,000",useUnmergedTree=true).assertCountEquals(1)
            ui.assertStacked("$t/$l/$m",// Adding sits beside the title; an empty page offers it as its one button.
                if(m=="empty")listOf("accounts-overview","accounts-add")else listOfNotNull("accounts-overview","accounts-add","funds-account-list",if(m=="debt")"debt-account-list" else null))
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$m.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("accounts-add").performScrollTo().assertIsDisplayed()
        }
    }
    @Test fun categoryManagementPageKeepsItsGroupsInOrder(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val income=mutableStateOf(true)
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/category-page$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){
            val categories=listOf(CategoryEntity("fixture","food","餐饮","EXPENSE",icon="category"),CategoryEntity("fixture","coffee","咖啡","EXPENSE","food",icon="category"))+if(income.value)listOf(CategoryEntity("fixture","work","收入","INCOME",icon="category"),CategoryEntity("fixture","salary","工资","INCOME","work",icon="category")) else emptyList()
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01"),emptyList(),categories,emptyList(),emptyList(),null)
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(pageContentPadding()),verticalArrangement=Arrangement.spacedBy(15.dp)){
                CategoryManagement(snapshot,{_,_->},{},{},{})
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest))for(populated in listOf(true,false)){
            ui.runOnIdle{theme.value=t;language.value=l;income.value=populated}
            ui.onNodeWithTag("page-title-heading").performScrollTo().assertIsDisplayed()
            ui.assertStacked("$t/$l/$populated",listOf("page-title","category-manage-group-food","category-kind-add-EXPENSE"))
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$populated.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("analysis-tab-INCOME").performScrollTo().performClick()
            ui.onNodeWithTag("category-manage-group-food").assertDoesNotExist()
            ui.onNodeWithTag(if(populated)"category-manage-group-work" else "theme-empty").performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("analysis-tab-EXPENSE").performScrollTo().performClick()
        }
    }
    @Test fun categoryRowsEditAndTheirStarsPinShortcuts(){
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val favorites=mutableStateOf(setOf<String>());var chosen=""
        ui.setContent{YohakuTheme(theme.value,language.value){Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=25.dp)){
            val children=listOf("咖啡","午餐").mapIndexed{index,name->CategoryEntity("fixture","child$index",name,"EXPENSE","food",favorite="child$index" in favorites.value)}
            CategoryManageGroup(CategoryEntity("fixture","food","餐饮","EXPENSE",favorite="food" in favorites.value),children,{chosen=it.id},{c->favorites.value=if(c.id in favorites.value)favorites.value-c.id else favorites.value+c.id},{chosen="add"},first=true)
        }}}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l;favorites.value=emptySet()}
            for((tag,result) in listOf("category-manage-parent-food" to "food","category-manage-child-child1" to "child1","category-manage-add-food" to "add")){
                ui.onNodeWithTag(tag).performScrollTo().performClick();ui.runOnIdle{assertEquals(result,chosen)}
            }
            for(id in listOf("food","child0"))ui.onNodeWithTag("category-favorite-$id").performScrollTo().assertIsNotSelected().performClick().assertIsSelected().performClick().assertIsNotSelected()
        }
    }
    @Test fun entryFormKeepsItsFieldOrderAndNotesFolded(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh")
        val i=InstrumentationRegistry.getInstrumentation()
        val draft=mutableStateOf(com.yohaku.expensetracker.domain.model.EntryDraft(accountId="cash",categoryId="coffee",amount="680",merchant="喫茶と余白",date="2026-10-14"))
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/entry-page$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){key(theme.value,language.value){
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01"),listOf(AccountEntity("fixture","cash","现金","CASH","JPY",10000,"2026-10-01")),listOf(CategoryEntity("fixture","food","餐饮","EXPENSE"),CategoryEntity("fixture","coffee","咖啡","EXPENSE","food")),emptyList(),emptyList(),null)
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=if(theme.value=="objects")23.dp else 25.dp),verticalArrangement=Arrangement.spacedBy(15.dp)){
                EntryForm(snapshot,draft.value,{draft.value=it},{},{},{},false,{})
            }
        }}}
        for((t,l) in testLooks(this@SetupPresentationTest))for(expanded in listOf(false,true)){
            ui.runOnIdle{theme.value=t;language.value=l}
            val noteField=if(l=="zh")"field-备注" else "field-メモ"
            if(ui.onAllNodesWithTag(noteField).fetchSemanticsNodes().isNotEmpty()!=expanded)ui.onNodeWithTag("entry-notes-toggle").performScrollTo().performClick()
            ui.onNodeWithTag("entry-summary").performScrollTo()
            ui.assertStacked("$t/$l/$expanded",listOf("entry-summary","entry-amount",if(l=="zh")"select-field-付款账户" else "select-field-支払口座","entry-merchant-input","date-field-grid","entry-notes","entry-save-button"))
            assertEquals(expanded,ui.onAllNodesWithTag("toggle-budget-excluded").fetchSemanticsNodes().isNotEmpty())
            ui.onNodeWithTag("entry-save-button").performScrollTo().assertIsDisplayed()
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$expanded-bottom.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
        }
    }
    @Test fun historicalOpeningToggleKeepsItsState(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val included=mutableStateOf(false)
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/entry-lower$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=if(theme.value=="objects")23.dp else 25.dp)){
                HistoricalOpeningToggle("2026-10-12",included.value){included.value=it}
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l;included.value=false}
            val node=ui.onNodeWithTag("toggle-historical-opening").performScrollTo()
            node.assertIsOff().performClick().assertIsOn()
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            node.performClick().assertIsOff()
        }
    }
    @Test fun expandedCategoryRowsKeepAllChoicesReachable(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");var chosen=""
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/category-rows$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=if(theme.value=="objects")23.dp else 25.dp)){
                CategoryGroup("餐饮",listOf("coffee" to "咖啡"),true,{}, {chosen="parent"},{chosen=it},{chosen="add"},id="fixture")
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l}
            ui.onNodeWithTag("category-group-fixture").performScrollTo()
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            for((tag,result) in listOf("category-parent-choice-fixture" to "parent","category-child-coffee" to "coffee","category-add-child" to "add")){
                ui.onNodeWithTag(tag).performScrollTo().performClick();ui.runOnIdle{assertEquals(result,chosen)}
            }
        }
    }
    @Test fun recordDetailCoreKeepsCoverAboveFacts(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh")
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/detail-core$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){
            val account=AccountEntity("fixture","cash",word("现金","現金"),"CASH","JPY",10000,"2026-10-01")
            val event=EventEntity("fixture","native-fixture","EXPENSE","cash",null,300,"JPY",300,"2026-10-14","喫茶と余白","",revision=1)
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01"),listOf(account),emptyList(),listOf(event),emptyList(),null)
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=if(theme.value=="objects")23.dp else 25.dp)){
                RecordDetailCore(snapshot,event)
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l}
            ui.onNodeWithTag("record-cover").performScrollTo()
            ui.assertStacked("$t/$l",listOf("record-cover","record-facts"))
            // Only what this record really has: no category, no activity, no note.
            ui.onNodeWithTag("record-fact-0").performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("record-fact-1").assertDoesNotExist()
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
        }
    }
    @Test fun impactRowsMatchSupplementaryDesignWithoutWritingRecords(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh")
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/impact-rows$suffix").also{it.mkdirs()}
        val csv=File(folder,"dimensions.csv").also{it.writeText("theme,language,balanceHeight,expenseHeight,budgetHeight\n")}
        ui.setContent{YohakuTheme(theme.value,language.value){
            val account=AccountEntity("fixture","cash",word("现金","現金"),"CASH","JPY",10000,"2026-10-01")
            val event=EventEntity("fixture","event","EXPENSE","cash",null,300,"JPY",300,"2026-10-14","","",revision=1)
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01",budgetMinor=10000),listOf(account),emptyList(),listOf(event),emptyList(),null)
            val impact=com.yohaku.expensetracker.data.repository.EntryImpact("2026-10",com.yohaku.expensetracker.domain.model.Currency.JPY,300,0,0,0,listOf(com.yohaku.expensetracker.data.repository.AccountBalanceChange(account,9700,10000)))
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=25.dp),verticalArrangement=Arrangement.spacedBy(15.dp)){
                EntryImpactPreview(snapshot,event,impact,"2026-10")
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l}
            val heights=listOf("impact-balance-cash","impact-expense","impact-budget").map{tag->
                val r=ui.onNodeWithTag(tag).getUnclippedBoundsInRoot();(r.bottom-r.top).value
            }
            if(i.targetContext.resources.configuration.let{it.fontScale==1f&&it.screenWidthDp==390}){
                // The supplementary design with today's label sizes (13sp in the journal, 11sp elsewhere).
                heights.forEach{assertEquals("Supplementary impact row $t/$l",when(t){"journal"->97.4f;"objects"->84.5f;else->93.5f},it,1f)}
            }
            csv.appendText("$t,$l,${heights.joinToString(",")}\n")
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("impact-budget").performScrollTo().assertIsDisplayed()
        }
    }
    @Test fun fundingCardsShareLinesInBothLanguages(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val selected=mutableStateOf<String?>(null)
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/account-lists$suffix").also{it.mkdirs()}
        val data=File(folder,"dimensions.csv").also{it.writeText("theme,language,firstHeight,secondHeight,listHeight,gap\n")}
        ui.setContent{YohakuTheme(theme.value,language.value){
            // An odd number of funds with a long name, a large balance and a foreign account, plus two debts.
            val accounts=listOf(
                AccountEntity("fixture","cash",word("随身现金","手元の現金"),"CASH","JPY",8600,"2026-10-12"),
                AccountEntity("fixture","bank",word("银行账户","銀行口座"),"BANK","JPY",18400,"2026-10-12"),
                AccountEntity("fixture","salary","三菱UFJ銀行 普通預金（給与振込用）","BANK","JPY",12345678,"2026-10-12"),
                AccountEntity("fixture","wise","Wise USD","BANK","USD",1234567,"2026-10-12"),
                AccountEntity("fixture","suica","Suica","IC","JPY",2140,"2026-10-12"),
                AccountEntity("fixture","card","三井住友カード（NL）ゴールド","CREDIT","JPY",1042380,"2026-10-12"),
                AccountEntity("fixture","loan",word("住房贷款","住宅ローン"),"LOAN","JPY",28500000,"2026-10-12"))
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-12"),accounts,emptyList(),emptyList(),emptyList(),null)
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=25.dp)){
                AccountsScreen(snapshot,{},{selected.value=it.id})
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l;selected.value=null}
            ui.onNodeWithTag("account-cash").performScrollTo().assertIsDisplayed()
            val first=ui.onNodeWithTag("account-cash").getUnclippedBoundsInRoot()
            val second=ui.onNodeWithTag("account-bank").getUnclippedBoundsInRoot()
            val list=ui.onNodeWithTag("funds-account-list").getUnclippedBoundsInRoot()
            val h1=(first.bottom-first.top).value;val h2=(second.bottom-second.top).value
            val listHeight=(list.bottom-list.top).value;val gap=(second.top-first.bottom).value
            // Two accounts share a line at equal height; narrow screens and enlarged text keep the original one-per-line list.
            val config=i.targetContext.resources.configuration
            if(config.screenWidthDp>360&&config.fontScale<=1.1f){
                assertEquals("Same line $t/$l",first.top.value,second.top.value,1f)
                assertEquals("Equal height $t/$l",h1,h2,1f)
                assertEquals("Column gap $t/$l",if(t=="magazine")0f else 12f,(second.left-first.right).value,1f)
            } else assertEquals("Original list gap $t/$l",13f,gap,1f)
            data.appendText("$t,$l,$h1,$h2,$listHeight,$gap\n")
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("account-loan").performScrollTo()
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-debts.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("account-cash").performScrollTo().performClick();ui.runOnIdle{assertEquals("cash",selected.value)}
            ui.onNodeWithTag("account-bank").performScrollTo().performClick();ui.runOnIdle{assertEquals("bank",selected.value)}
        }
    }
    @Test fun fixedCurrencyBlockKeepsItsLayoutInBothLanguages(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh")
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/fixed-currency$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=if(theme.value=="objects")23.dp else 25.dp)){
            AccountCurrencyFixed("JPY")
        }}}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l}
            val label=if(l=="ja")"口座通貨" else "账户币种"
            ui.onNodeWithTag("account-currency-fixed").assertIsDisplayed()
            val name=ui.onNodeWithText(label).getUnclippedBoundsInRoot()
            val currency=ui.onNodeWithText("JPY").getUnclippedBoundsInRoot()
            assertTrue("$t/$l read-only currency stays beside its label",name.right<=currency.left&&name.top<currency.bottom&&currency.top<name.bottom)
            ui.onNodeWithTag("info-$label").assertHasClickAction()
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
        }
    }
    @Test fun reviewAccountCardKeepsItsHeightAndRemainsEditable(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");var edited:String?=null
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/setup-review$suffix").also{it.mkdirs()}
        val data=File(folder,"dimensions.csv").also{it.writeText("theme,language,reviewHeight,accountHeight\n")}
        ui.setContent{YohakuTheme(theme.value,language.value){
            val narrow=LocalConfiguration.current.screenWidthDp<=360
            val padding=when(theme.value){"journal"->PaddingValues(start=if(narrow)25.dp else 28.dp,end=if(narrow)16.dp else 19.dp);"objects"->PaddingValues(horizontal=if(narrow)17.dp else 20.dp);else->PaddingValues(horizontal=if(narrow)18.dp else 25.dp)}
            val account=AccountEntity("fixture","setup-cash",word("现金","現金"),"CASH","JPY",10000,"2026-10-12")
            val snapshot=BookSnapshot(BookEntity("fixture",word("日常生活","日々の暮らし"),"JPY","2026-10-12"),listOf(account),emptyList(),emptyList(),emptyList(),null)
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(padding),verticalArrangement=Arrangement.spacedBy(15.dp)){
                SetupReview(snapshot){edited=it.id}
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l;edited=null}
            ui.onNodeWithTag("setup-review").performScrollTo()
            val review=ui.onNodeWithTag("setup-review").getUnclippedBoundsInRoot()
            val account=ui.onNodeWithTag("setup-account-setup-cash").getUnclippedBoundsInRoot()
            val h=(review.bottom-review.top).value;val ah=(account.bottom-account.top).value
            data.appendText("$t,$l,$h,$ah\n")
            if(i.targetContext.resources.configuration.fontScale==1f&&i.targetContext.resources.configuration.screenWidthDp==390){
                // The source's padding with today's text sizes, so the card is taller than the source.
                assertEquals("account $t/$l",when(t){"journal"->90.4f;"objects"->85.2f;else->87.2f},ah,1f)
            }
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("setup-account-setup-cash").performScrollTo().performClick()
            ui.runOnIdle{assertEquals("setup-cash",edited)}
        }
    }
}

/** Page order in the shared visual language: every block below the previous one and inside the screen.
 *  Frozen HTML sizes no longer apply since the 2026-12-23 overhaul; slightly rotated paper may overlap by a few dp. */
private fun androidx.compose.ui.test.junit4.ComposeTestRule.assertStacked(label:String,tags:List<String>) {
    val width=onAllNodes(isRoot()).onFirst().getUnclippedBoundsInRoot().right.value
    var previous=Float.NEGATIVE_INFINITY;var above=""
    for(tag in tags) {
        val r=onAllNodesWithTag(tag).onFirst().getUnclippedBoundsInRoot()
        assertTrue("$label: $tag has a size",(r.bottom-r.top).value>0)
        assertTrue("$label: $tag starts at ${r.top.value}, $above ends at $previous",r.top.value>=previous-6)
        assertTrue("$label: $tag stays inside the screen (${r.left.value}..${r.right.value} of $width)",r.left.value>=-4&&r.right.value<=width+4)
        previous=r.bottom.value;above=tag
    }
}

// Long record lists are lazy items.
private val transactionItem=SemanticsMatcher("transaction list item"){androidx.compose.ui.semantics.SemanticsProperties.TestTag in it.config&&it.config[androidx.compose.ui.semantics.SemanticsProperties.TestTag].startsWith("transaction-list-")}

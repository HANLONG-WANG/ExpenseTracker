package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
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
        ui.setContent{YohakuTheme(theme.value,language.value){
            val account=AccountEntity("fixture","cash","现金","CASH","JPY",10000,"2026-10-01")
            val events=if(populated.value)listOf(EventEntity("fixture","record","EXPENSE","cash","food",300,"JPY",300,"2026-10-14","喫茶と余白","")) else emptyList()
            val postings=if(populated.value)listOf(PostingEntity("fixture","posting","record","cash",-300,"JPY","2026-10-14")) else emptyList()
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01",budgetMinor=if(populated.value)52500 else null),if(populated.value)listOf(account) else emptyList(),listOf(CategoryEntity("fixture","food","餐饮","EXPENSE")),events,postings,null)
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(pageContentPadding())){
                HomeScreen(snapshot,{},{},{},{},{})
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest))for(budget in listOf(true,false)){
            ui.runOnIdle{theme.value=t;language.value=l;populated.value=budget}
            val cover=if(budget)"home-cover" else "lead-cover"
            ui.onNodeWithTag(cover).performScrollTo()
            ui.assertStacked("$t/$l/$budget",listOfNotNull(cover,if(budget)null else "home-set-budget","home-spend-context","home-daily-panel","transaction-list","home-cash-note"))
            fun section(title:String)=ui.onNode(hasTestTag("section-title") and hasText(title)).getUnclippedBoundsInRoot()
            fun part(tag:String)=ui.onNodeWithTag(tag).getUnclippedBoundsInRoot()
            val recent=section(if(l=="zh")"最近记录" else "最近の記録");val cash=section(if(l=="zh")"账户现金" else "口座の現金")
            assertTrue("$t/$l/$budget recent records follow their own heading",part("home-daily-panel").bottom<=recent.top&&recent.bottom<=part("transaction-list").top)
            assertTrue("$t/$l/$budget the cash heading sits between records and balances",part("transaction-list").bottom<=cash.top&&cash.bottom<=part("home-cash-note").top)
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$budget.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("home-daily-stats").performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("home-cash-note").performScrollTo().assertIsDisplayed()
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
            ui.assertStacked("$t/$l",listOf("page-title","book-choice-book-a","book-choice-book-b","books-create","books-note","books-manage-lifecycle","books-audit-container"))
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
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
            ui.assertStacked("$t/$l/$mode",listOf("page-title","ledger-entry-actions","ledger-view-tabs","ledger-search",if(l=="ja")"select-field-種類" else "select-field-类型","ledger-filter-panel"))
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
            val events=if(populated.value)listOf(EventEntity("fixture","record","EXPENSE","cash","food",300,"JPY",300,"2026-10-14","喫茶と余白","")) else emptyList()
            val postings=if(populated.value)listOf(PostingEntity("fixture","posting","record","cash",-300,"JPY","2026-10-14")) else emptyList()
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01"),listOf(account),listOf(CategoryEntity("fixture","food","餐饮","EXPENSE")),events,postings,null)
            Box(Modifier.fillMaxSize().safeDrawingPadding()){AccountDetail(snapshot,account,{selected="edit"},{selected=it.id})}
        }}
        for((t,l) in testLooks(this@SetupPresentationTest))for(hasRecords in listOf(false,true)){
            ui.runOnIdle{theme.value=t;language.value=l;populated.value=hasRecords}
            ui.onNodeWithTag("lead-cover").performScrollTo()
            ui.assertStacked("$t/$l/$hasRecords",listOf("lead-cover","account-detail-transfer","account-detail-edit","section-heading"))
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$hasRecords.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("account-detail-edit").performScrollTo().performClick();ui.runOnIdle{assertEquals("edit",selected)}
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
            ui.assertStacked("$t/$l/$m",// The debt list draws nothing until there is a debt.
                listOfNotNull("accounts-overview","funds-account-list",if(m=="debt")"debt-account-list" else null,"accounts-add"))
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
            ui.assertStacked("$t/$l/$populated",listOf("page-title","category-manage-group-food","category-kind-add-EXPENSE",if(populated)"category-manage-group-work" else "theme-empty","category-kind-add-INCOME","category-favorites-details"))
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$populated.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("category-kind-add-INCOME").performScrollTo().assertIsDisplayed()
        }
    }
    @Test fun categoryManagementChildrenUseTwoColumns(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val count=mutableIntStateOf(1);var chosen=""
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/category-manage-rows$suffix").also{it.mkdirs()}
        val csv=File(folder,"dimensions.csv").also{it.writeText("theme,language,count,tag,top,height\n")}
        ui.setContent{YohakuTheme(theme.value,language.value){Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=if(theme.value=="objects")23.dp else 25.dp)){
            val names=if(language.value=="ja")listOf("コーヒー","ランチ","おやつ") else listOf("咖啡","午餐","点心")
            CategoryManageGroup("food",if(language.value=="ja")"食事" else "餐饮",false,names.take(count.intValue).mapIndexed{index,name->"child$index" to name},{chosen="parent"},{chosen=it},{chosen="add"},first=true)
        }}}
        for((t,l) in testLooks(this@SetupPresentationTest))for(n in listOf(1,3)){
            ui.runOnIdle{theme.value=t;language.value=l;count.intValue=n}
            ui.onNodeWithTag("category-manage-group-food").performScrollTo()
            val origin=ui.onNodeWithTag("category-manage-group-food").getUnclippedBoundsInRoot().top
            val parentTop=when(t){"objects"->7f;"journal"->1f;else->0f}
            val parentHeight=when(t){"journal"->96f;"objects"->97f;else->87f}
            val childTop=parentTop+parentHeight+if(t=="objects")7f else 0f
            val childHeight=when(t){"journal"->56f;"objects"->53f;else->46f}
            val childStep=childHeight+if(t=="objects")7f else 0f
            val addHeight=if(t=="journal")49f else 44f
            val rows=(n+1)/2
            val expected=mutableListOf(Triple("category-manage-group-food",0f,childTop+rows*childStep+addHeight+12+if(t=="journal")1f else 0f),Triple("category-manage-parent-food",parentTop,parentHeight),Triple("category-manage-children-food",childTop,rows*childStep+addHeight+12))
            for(k in 0 until n)expected+=Triple("category-manage-child-child$k",childTop+(k/2)*childStep,childHeight)
            expected+=Triple("category-manage-add-food",childTop+rows*childStep,addHeight)
            if(n==3){
                val cells=(0 until n).map{ui.onNodeWithTag("category-manage-child-child$it").getUnclippedBoundsInRoot()}
                assertEquals(cells[0].top,cells[1].top)
                assertTrue(cells[0].right<cells[1].left)
                assertEquals(cells[0].left,cells[2].left)
                assertTrue(cells[2].top>=cells[0].bottom)
                ui.onNodeWithTag("category-manage-child-child1").performClick()
                ui.runOnIdle{assertEquals("child1",chosen)}
            }
            for((tag,top,height) in expected){
                val r=ui.onNodeWithTag(tag).getUnclippedBoundsInRoot();csv.appendText("$t,$l,$n,$tag,${(r.top-origin).value},${(r.bottom-r.top).value}\n")
                if(i.targetContext.resources.configuration.let{it.fontScale==1f&&it.screenWidthDp==390}){
                    assertEquals("Original management top $t/$l/$n/$tag",top,(r.top-origin).value,1f)
                    assertEquals("Original management height $t/$l/$n/$tag",height,(r.bottom-r.top).value,1f)
                }
            }
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$n.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            for((tag,result) in listOf("category-manage-parent-food" to "parent","category-manage-child-child0" to "child0","category-manage-add-food" to "add")){
                ui.onNodeWithTag(tag).performScrollTo().performClick();ui.runOnIdle{assertEquals(result,chosen)}
            }
        }
    }
    @Test fun categoryFavoritesFoldWithTheirChoiceAsSummary(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val favorites=mutableStateOf(setOf<String>())
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/favorites-panel$suffix").also{it.mkdirs()}
        ui.setContent{YohakuTheme(theme.value,language.value){key(theme.value,language.value){
            val categories=listOf(CategoryEntity("fixture","food","餐饮","EXPENSE"),CategoryEntity("fixture","coffee","咖啡","EXPENSE","food")).map{it.copy(favorite=it.id in favorites.value)}
            val snapshot=BookSnapshot(BookEntity("fixture","生活","JPY","2026-10-01"),emptyList(),categories,emptyList(),emptyList(),null)
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=if(theme.value=="objects")23.dp else 25.dp)){
                CategoryFavorites(snapshot){c->favorites.value=if(c.id in favorites.value)favorites.value-c.id else favorites.value+c.id}
            }
        }}}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l;favorites.value=emptySet()}
            ui.onNodeWithTag("category-favorites-toggle").performScrollTo().performClick()
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            for(id in listOf("food","coffee")){
                val row=ui.onNodeWithTag("category-favorite-$id").performScrollTo()
                val r=row.getUnclippedBoundsInRoot()
                if(i.targetContext.resources.configuration.fontScale==1f)assertEquals("Original favorite row",when(t){"journal"->56f;"objects"->53f;else->51f},(r.bottom-r.top).value,1f)
                row.assertIsNotSelected().performClick().assertIsSelected().performClick().assertIsNotSelected()
            }
            ui.onNodeWithTag("category-favorites-toggle").performScrollTo().performClick()
            ui.onNodeWithTag("category-favorite-coffee").assertDoesNotExist()
            // A folded panel still names what is chosen.
            ui.onNodeWithTag("category-favorites-toggle-summary",useUnmergedTree=true).assertDoesNotExist()
            ui.runOnIdle{favorites.value=setOf("coffee")}
            ui.onNodeWithTag("category-favorites-toggle-summary",useUnmergedTree=true).assertTextEquals("咖啡")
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
            val historical=if(l=="zh")"toggle-历史补录：已包含在期初余额" else "toggle-履歴追加：期首残高に含まれる"
            if(ui.onAllNodesWithTag(noteField).fetchSemanticsNodes().isNotEmpty()!=expanded)ui.onNodeWithTag("entry-notes-toggle").performScrollTo().performClick()
            ui.onNodeWithTag("entry-summary").performScrollTo()
            ui.assertStacked("$t/$l/$expanded",listOf("entry-summary","entry-amount",if(l=="zh")"select-field-付款账户" else "select-field-支払口座","entry-merchant-input","date-field-grid","entry-notes","entry-save-button"))
            assertEquals(expanded,ui.onAllNodesWithTag(historical).fetchSemanticsNodes().isNotEmpty())
            ui.onNodeWithTag("entry-save-button").performScrollTo().assertIsDisplayed()
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l-$expanded-bottom.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
        }
    }
    @Test fun historicalOpeningExplanationFollowsToggleState(){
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
            val label=if(l=="zh")"历史补录：已包含在期初余额" else "履歴追加：期首残高に含まれる"
            val node=ui.onNodeWithTag("toggle-$label").performScrollTo()
            ui.onNodeWithTag("historical-opening-description",useUnmergedTree=true).assertTextContains("2026-10-12",substring=true)
            node.assertIsOff().performClick().assertIsOn()
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            node.performClick().assertIsOff()
        }
    }
    @Test fun expandedCategoryRowsMatchSourceAndAllChoicesRemainReachable(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");var chosen=""
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/category-rows$suffix").also{it.mkdirs()}
        val csv=File(folder,"dimensions.csv").also{it.writeText("theme,language,tag,height\n")}
        ui.setContent{YohakuTheme(theme.value,language.value){
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=if(theme.value=="objects")23.dp else 25.dp)){
                CategoryGroup("餐饮",0,listOf("coffee" to "咖啡"),true,{}, {chosen="parent"},{chosen=it},{chosen="add"},id="fixture")
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l}
            ui.onNodeWithTag("category-group-fixture").performScrollTo()
            // Remeasured from capture-category-group-reference.js with the integrated category badges.
            val heights=when(t){"journal"->listOf(281f,67f,78f,60f,49f);"objects"->listOf(273f,68f,69f,55f,44f);else->listOf(251f,62f,67f,53f,44f)}
            val tags=listOf("category-group-fixture","category-group-trigger-fixture","category-parent-choice-fixture","category-child-coffee","category-add-child")
            for((tag,expected) in tags.zip(heights)){
                val r=ui.onNodeWithTag(tag).getUnclippedBoundsInRoot();val h=(r.bottom-r.top).value
                csv.appendText("$t,$l,$tag,$h\n")
                if(i.targetContext.resources.configuration.let{it.fontScale==1f&&it.screenWidthDp==390})assertEquals("Original row $t/$l/$tag",expected,h,1f)
            }
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            for((tag,result) in listOf("category-parent-choice-fixture" to "parent","category-child-coffee" to "coffee","category-add-child" to "add")){
                ui.onNodeWithTag(tag).performScrollTo().performClick();ui.runOnIdle{assertEquals(result,chosen)}
            }
        }
    }
    @Test fun categoryCoversMatchOriginalCompositionsAndCaptions(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh")
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/category-covers$suffix").also{it.mkdirs()}
        val csv=File(folder,"dimensions.csv").also{it.writeText("theme,language,coverHeight,tabsTop,captionTop\n")}
        ui.setContent{YohakuTheme(theme.value,language.value){
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=if(theme.value=="objects")23.dp else 25.dp),verticalArrangement=Arrangement.spacedBy(15.dp)){
                CategoryCover()
                CategoryKindTabs(com.yohaku.expensetracker.domain.model.EntryKind.EXPENSE){}
                CategorySectionCaption()
                YEmpty(word("还没有分类，从你自己的用途开始。","カテゴリはまだありません。自分の使い道から。"),{},word("创建第一个分类","最初のカテゴリを作成"))
                CategoryStepFooter()
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l}
            ui.onNodeWithTag("category-cover").performScrollTo()
            ui.onNodeWithTag("category-cover-title").assertBalancedHeading()
            val cover=ui.onNodeWithTag("category-cover").getUnclippedBoundsInRoot()
            val tabs=ui.onNodeWithTag("category-kind-tabs").getUnclippedBoundsInRoot()
            val caption=ui.onNodeWithTag("category-section-caption").getUnclippedBoundsInRoot()
            val h=(cover.bottom-cover.top).value;val tt=(tabs.top-cover.top).value;val ct=(caption.top-cover.top).value
            csv.appendText("$t,$l,$h,$tt,$ct\n")
            if(i.targetContext.resources.configuration.let{it.fontScale==1f&&it.screenWidthDp==390}){
                val expected=when(t){"magazine"->200.578f;"journal"->174f;else->if(l=="zh")175f else 189.891f}
                assertEquals("Original cover height $t/$l",expected,h,1f)
                assertEquals("Original tabs offset $t/$l",expected+22,tt,1f)
                assertEquals("Original caption offset $t/$l",expected+44+when(t){"magazine"->36f;"journal"->47f;else->44f},ct,1f)
            }
            ui.onNodeWithText(if(l=="zh")"我的分类" else "マイカテゴリ").assertExists()
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("category-step-footer").performScrollTo().assertIsDisplayed()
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
            ui.onNodeWithTag("record-fact-2").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("日常").assertExists()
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
                heights.forEach{assertEquals("Supplementary impact row $t/$l",when(t){"journal"->93.6f;"objects"->80.7f;else->89.7f},it,1f)}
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
    @Test fun fixedCurrencyBlockMatchesSourceInBothLanguages(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh")
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/fixed-currency$suffix").also{it.mkdirs()}
        val data=File(folder,"dimensions.csv").also{it.writeText("theme,language,tag,top,height\n")}
        ui.setContent{YohakuTheme(theme.value,language.value){Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=if(theme.value=="objects")23.dp else 25.dp)){
            AccountCurrencyFixed("JPY")
        }}}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l}
            val block=ui.onNodeWithTag("account-currency-fixed").getUnclippedBoundsInRoot()
            val tops=if(t=="objects")listOf(0f,18f,42f,85f) else listOf(0f,16f,40f,if(t=="journal")83f else 75f)
            val heights=listOf(when(t){"journal"->120.891f;"objects"->120.094f;else->109.094f},15f,if(t=="magazine")26f else 34f,if(t=="journal")20.891f else 17.094f)
            for((index,tag) in listOf("account-currency-fixed","fixed-currency-label","fixed-currency-code","fixed-currency-description").withIndex()){
                val r=ui.onNodeWithTag(tag).getUnclippedBoundsInRoot()
                data.appendText("$t,$l,$tag,${(r.top-block.top).value},${(r.bottom-r.top).value}\n")
                if(i.targetContext.resources.configuration.let{it.fontScale==1f&&it.screenWidthDp==390}){
                    assertEquals("HTML currency position $t/$l/$tag",tops[index],(r.top-block.top).value,1f)
                    assertEquals("HTML currency height $t/$l/$tag",heights[index],(r.bottom-r.top).value,1f)
                }
            }
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("fixed-currency-description").performScrollTo().assertIsDisplayed()
        }
    }
    @Test fun reviewAndNoteMatchSourceAndAccountRemainsEditable(){
        org.junit.Assume.assumeTrue("Requires visual=true", visualEnabled())
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");var edited:String?=null
        val i=InstrumentationRegistry.getInstrumentation()
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix")?.let{"-$it"}.orEmpty()
        val folder=File(i.targetContext.filesDir,"verification/setup-review$suffix").also{it.mkdirs()}
        val data=File(folder,"dimensions.csv").also{it.writeText("theme,language,reviewHeight,accountHeight,noteHeight\n")}
        ui.setContent{YohakuTheme(theme.value,language.value){
            val narrow=LocalConfiguration.current.screenWidthDp<=360
            val padding=when(theme.value){"journal"->PaddingValues(start=if(narrow)25.dp else 28.dp,end=if(narrow)16.dp else 19.dp);"objects"->PaddingValues(horizontal=if(narrow)17.dp else 20.dp);else->PaddingValues(horizontal=if(narrow)18.dp else 25.dp)}
            val account=AccountEntity("fixture","setup-cash",word("现金","現金"),"CASH","JPY",10000,"2026-10-12")
            val snapshot=BookSnapshot(BookEntity("fixture",word("日常生活","日々の暮らし"),"JPY","2026-10-12"),listOf(account),emptyList(),emptyList(),emptyList(),null)
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(padding),verticalArrangement=Arrangement.spacedBy(15.dp)){
                SetupReview(snapshot){edited=it.id}
                SetupNote(word("新账本没有预建分类，也不复制其他账本的账户和记录。","新しい帳簿はカテゴリ未作成。他の口座・記録はコピーしません。"))
            }
        }}
        for((t,l) in testLooks(this@SetupPresentationTest)){
            ui.runOnIdle{theme.value=t;language.value=l;edited=null}
            ui.onNodeWithTag("setup-review").performScrollTo()
            val review=ui.onNodeWithTag("setup-review").getUnclippedBoundsInRoot()
            val account=ui.onNodeWithTag("setup-account-setup-cash").getUnclippedBoundsInRoot()
            val note=ui.onNodeWithTag("setup-note").getUnclippedBoundsInRoot()
            val h=(review.bottom-review.top).value;val ah=(account.bottom-account.top).value;val nh=(note.bottom-note.top).value
            data.appendText("$t,$l,$h,$ah,$nh\n")
            if(i.targetContext.resources.configuration.fontScale==1f&&i.targetContext.resources.configuration.screenWidthDp==390){
                assertEquals("account $t/$l",when(t){"journal"->85f;"objects"->78f;else->80f},ah,1f)
                assertEquals("note $t/$l",when(t){"journal"->if(l=="ja")80f else 57f;"objects"->53f;else->55f},nh,1f)
            }
            i.uiAutomation.takeScreenshot().let{bitmap->File(folder,"$t-$l.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            ui.onNodeWithTag("setup-account-setup-cash").performScrollTo().performClick()
            ui.runOnIdle{assertEquals("setup-cash",edited)}
            ui.onNodeWithTag("setup-note").performScrollTo().assertIsDisplayed()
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

package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

/** Shortcuts, then every group; search replaces both with the matches themselves. */
@Composable internal fun CategoryPicker(vm:AppViewModel,s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit,onCreate:(parentId:String?,name:String)->Unit,onChoose:()->Unit) {
    val t=LocalYohaku.current
    if(d.id==null&&d.occurrenceId==null&&d.kind!=EntryKind.REFUND)CategoryKindTabs(d.kind){vm.switchEntryKind(s,it)}
    var search by rememberSaveable(s.book.id,d.kind){mutableStateOf("")}
    var expanded by rememberSaveable(s.book.id,d.kind){mutableStateOf(s.categories.find{it.id==d.categoryId}?.let{listOf(it.parentId?:it.id)} ?: emptyList())}
    val categories=s.categories.filter{s.categoryEnabled(it.id)&&it.kind==d.kind.name}
    val roots=categories.filter{it.parentId==null}
    fun icon(id:String)=resolveCategoryIcon(id,s.categories)
    fun choose(id:String){onChange(d.copy(categoryId=id));onChoose()}
    if(categories.isEmpty()) {
        YEmpty(word("还没有分类","カテゴリはまだありません"),{onCreate(null,"")},word("创建第一个分类","最初のカテゴリを作成"))
        return
    }
    val paper=when(t.id){"journal"->Color(0xfffaf4e4);"objects"->Color(0xfffff9ed);else->t.bg}
    // The paper runs to the sheet edges so groups passing underneath stay covered.
    Box(Modifier.fillMaxWidth().sheetSticky(top=true).drawBehind{drawRect(paper,Offset(-32.dp.toPx(),0f),Size(size.width+64.dp.toPx(),size.height))}) {
        YSearch(word("搜索分类","カテゴリを検索"),search,{search=it},category=true)
    }
    val query=search.trim()
    if(query.isNotEmpty()) {
        val found=categories.filter{it.name.contains(query,true)}.sortedBy{c->roots.indexOfFirst{it.id==(c.parentId?:c.id)}}
        Column(Modifier.fillMaxWidth().testTag("category-results"),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 0.dp)) {
            found.forEach{c->CategoryChoice(s.path(c.id),{choose(c.id)},Modifier.fillMaxWidth().testTag("category-result-${c.id}"),icon(c.id))}
        }
        if(found.isEmpty())YText(word("没有找到分类","カテゴリが見つかりません"),t.type.body,Modifier.testTag("category-no-results"),color=t.muted)
        if(categories.none{it.name.equals(query,true)})CategoryNewEntry(word("新建「$query」","「$query」を作成")){onCreate(null,query)}
        return
    }
    val recentIds by remember(s.book.id,d.kind){vm.recentCategories(s.book.id,d.kind)}.collectAsStateWithLifecycle(emptyList())
    val shortcuts=(categories.filter{it.favorite}+recentIds.mapNotNull{id->categories.find{it.id==id}}).distinctBy{it.id}
    if(shortcuts.isNotEmpty())CategoryShortcuts(word("常用","よく使う"),shortcuts.map{CategoryShortcut(it.id,it.name,s.path(it.id),icon(it.id))},{choose(it)})
    // Magazine groups are separated by their own hairline; the other themes use card gaps.
    Column(Modifier.fillMaxWidth().padding(top=5.dp,bottom=7.dp),verticalArrangement=Arrangement.spacedBy(if(t.id=="magazine")0.dp else 12.dp)){
        roots.forEach{c->
            val children=categories.filter{it.parentId==c.id}
            CategoryGroup(c.name,children.map{it.id to it.name},c.id in expanded,
                {if(children.isEmpty())choose(c.id)else expanded=if(c.id in expanded)expanded-c.id else expanded+c.id},
                {choose(c.id)},{choose(it)},{onCreate(c.id,"")},id=c.id,icon=icon(c.id),iconOf={icon(it)})
        }
    }
    CategoryNewEntry(word("新建分类","カテゴリを作成")){onCreate(null,"")}
}

package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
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

@Composable internal fun CategoryPicker(vm:AppViewModel,s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit,onCreate:(String?)->Unit,onChoose:()->Unit) {
    val t=LocalYohaku.current
    CategoryCover(income=d.kind==EntryKind.INCOME)
    if(d.id==null&&d.occurrenceId==null&&d.kind!=EntryKind.REFUND)CategoryKindTabs(d.kind){vm.switchEntryKind(s,it)}
    CategorySectionCaption()
    var search by rememberSaveable(s.book.id,d.kind){mutableStateOf("")}
    var expanded by rememberSaveable(s.book.id,d.kind){mutableStateOf(s.categories.find{it.id==d.categoryId}?.let{listOf(it.parentId?:it.id)} ?: emptyList())}
    val categories=s.categories.filter{s.categoryEnabled(it.id)&&it.kind==d.kind.name}
    val roots=categories.filter{it.parentId==null}
    fun matches(root:CategoryEntity,query:String)=root.name.contains(query.trim(),true)||categories.any{it.parentId==root.id&&it.name.contains(query.trim(),true)}
    val recentIds by remember(s.book.id,d.kind){vm.recentCategories(s.book.id,d.kind)}.collectAsStateWithLifecycle(emptyList())
    val recent=recentIds.mapNotNull{id->categories.find{it.id==id}}
    val favorite=categories.filter{it.favorite}
    if(favorite.isNotEmpty())CategoryShortcuts(word("我的常用 · 一步选择","よく使うカテゴリ・直接選択"),favorite.map{it.id to ("★ "+s.path(it.id))}){id->onChange(d.copy(categoryId=id));onChoose()}
    if(recent.isNotEmpty())CategoryShortcuts(word("最近使用 · 直接选择","最近使ったカテゴリ・直接選択"),recent.map{it.id to s.path(it.id)}){id->onChange(d.copy(categoryId=id));onChoose()}
    if(categories.isNotEmpty())YSearch(word("搜索分类","カテゴリを検索"),search,{query->
        search=query
        if(query.isNotBlank())expanded=(expanded+roots.filter{matches(it,query)}.map{it.id}).distinct()
    },category=true,displayPlaceholder=word("搜索一级或二级分类","親・子カテゴリを検索"))
    val visibleRoots=roots.filter{search.isBlank()||matches(it,search)}
    // Magazine groups are separated by their own hairline; the other themes use card gaps.
    if(visibleRoots.isNotEmpty())Column(Modifier.fillMaxWidth().padding(top=5.dp,bottom=7.dp),verticalArrangement=Arrangement.spacedBy(if(t.id=="magazine")0.dp else 12.dp)){
        visibleRoots.forEach{c->
            val children=categories.filter{it.parentId==c.id}
            CategoryGroup(c.name,roots.indexOf(c),children.map{it.id to it.name},c.id in expanded,
                {if(children.isEmpty()){onChange(d.copy(categoryId=c.id));onChoose()}else expanded=if(c.id in expanded)expanded-c.id else expanded+c.id},
                {onChange(d.copy(categoryId=c.id));onChoose()},
                {id->onChange(d.copy(categoryId=id));onChoose()},{onCreate(c.id)},id=c.id,icon=resolveCategoryIcon(c.id,s.categories)){resolveCategoryIcon(it,s.categories)}
        }
    }
    if(search.isNotBlank()&&visibleRoots.isEmpty())YText(word("没有找到分类，可以新建自己的分类。","カテゴリがありません。自分で追加できます。"),12,Modifier.testTag("category-no-results"),color=t.muted)
    if(categories.isEmpty())YEmpty(word("还没有分类，从你自己的用途开始。","カテゴリはまだありません。自分の使い道から。"),{onCreate(null)},word("创建第一个分类","最初のカテゴリを作成"))
    else YButton(word("＋ 新建分类","＋ カテゴリを作成"),{onCreate(null)},primary=true)
    CategoryStepFooter()
}

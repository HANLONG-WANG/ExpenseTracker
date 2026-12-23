package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.flow.first

@Composable internal fun CategoryManagement(s:BookSnapshot,onCreate:(String?,EntryKind)->Unit,onEdit:(CategoryEntity)->Unit,onFavorite:(CategoryEntity)->Unit,onRestore:(CategoryEntity)->Unit) {
    YLead(word("用途有层次，记录更清楚。","使い道を、親と子で整理。"),word("一级归纳，二级细分。直接记入一级的消费列为未细分。","親で集計、子で詳細。親への直接記録は内訳未分類。"),"CATEGORIES / TWO LEVELS",pageFlow=true)
    listOf(EntryKind.EXPENSE,EntryKind.INCOME).forEachIndexed{index,kind->
        ThemeSection(if(kind==EntryKind.EXPENSE)word("支出分类","支出カテゴリ") else word("收入分类","収入カテゴリ"),previousBottomPadding=if(index==0)10 else 0)
        val roots=s.categories.filter{it.kind==kind.name&&it.parentId==null&&it.active}
        if(roots.isEmpty()&&s.categories.none{it.kind==kind.name})YEmpty(word("从自己的用途开始，尚无预建分类。","自分の使い道から。初期カテゴリはありません。"))
        else Column(Modifier.fillMaxWidth().padding(top=5.dp,bottom=17.dp),verticalArrangement=Arrangement.spacedBy(17.dp)){roots.forEach{root->
            CategoryManageGroup(root.id,root.name,root.favorite,s.categories.filter{it.parentId==root.id&&it.active}.map{it.id to (it.name+(if(it.favorite)" ★" else ""))},{onEdit(root)},
                {id->onEdit(s.categories.first{it.id==id})},{onCreate(root.id,kind)},first=root===roots.first(),icon=resolveCategoryIcon(root.id,s.categories),iconOf={resolveCategoryIcon(it,s.categories)}){id->s.categories.first{it.id==id}.icon.let{it==null||categoryIconOf(it)==null}}
        }}
        YButton(word("＋ 添加一级分类","＋ 親カテゴリを追加"),{onCreate(null,kind)},Modifier.testTag("category-kind-add-${kind.name}"),primary=true)
        CategoryArchiveShelf(s,kind,onEdit,onRestore)
    }
    CategoryFavorites(s,onFavorite)
}

@Composable internal fun CategoryEditor(s:BookSnapshot,kind:EntryKind,parentId:String?,original:CategoryEntity?,vm:AppViewModel,onClose:()->Unit,onUse:((String)->Unit)?=null) {
    var managing by remember(original?.id){mutableStateOf(false)}
    if(managing&&original!=null){CategoryManagementSheet(s,original,vm,onClose);return}
    var name by remember(original?.id){mutableStateOf(original?.name.orEmpty())}
    var parent by remember(original?.id,parentId){mutableStateOf(parentId)}
    var saving by remember(original?.id){mutableStateOf(false)}
    var icon by remember(original?.id){mutableStateOf(original?.icon)}
    var picked by remember(original?.id){mutableStateOf(original!=null)}
    var picking by remember(original?.id){mutableStateOf(false)}
    val parentCategory=s.categories.find{it.id==parent}
    val parentIcon=parentCategory?.let{resolveCategoryIcon(it.id,s.categories)}
    // A new category follows its name until the user picks; a child keeps only a suggestion that differs from its parent.
    val chosen=if(picked)icon else suggestCategoryIcons(name).firstOrNull()?.takeIf{it!=parentIcon}
    val shown=chosen?:parentIcon?:DEFAULT_CATEGORY_ICON
    if(picking){CategoryIconSheet(name.trim(),shown,parentCategory?.name,{icon=it;picked=true;picking=false},{icon=null;picked=true;picking=false},{picking=false});return}
    YSheet(if(original==null)word("创建一级 / 二级分类","親・子カテゴリを作成") else word("编辑分类","カテゴリを編集"),onClose) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp)){
            Box(Modifier.padding(top=if(LocalYohaku.current.id=="objects")15.dp else 0.dp)){
                YText(word("一级归纳用途，二级记录细节。最多两级，也可以只用一级。","親で用途をまとめ、子で詳しく記録。最大2階層、親だけでも使えます。"),11,Modifier.testTag("category-editor-intro"),color=LocalYohaku.current.muted,lineHeightMultiplier=1.9f,cssLineBox=true)
            }
            YField(word("分类名称","カテゴリ名"),name,{name=it})
            CategoryIconField(shown,when{chosen!=null&&picked->word("已自选","自分で選択");chosen!=null->word("按名称推荐","名前からおすすめ");parentCategory!=null->word("沿用一级「${parentCategory.name}」","親「${parentCategory.name}」と同じ");else->word("通用图标","標準アイコン")},
                suggestCategoryIcons(name).filter{it!=shown}.take(5),{picking=true}){icon=it;picked=true}
            if(original==null)YSelect(word("分类层级","階層"),parent,listOf(null to word("无 · 创建为一级分类","なし・親カテゴリとして作成"))+s.categories.filter{s.categoryEnabled(it.id)&&it.kind==kind.name&&it.parentId==null}.map{it.id as String? to it.name},{parent=it},displayLabel=word("归属一级分类","親カテゴリ"))
            else Box(Modifier.padding(vertical=4.dp)){
                SetupNote(if(s.categories.any{it.parentId==original.id})word("已有子分类，保持为一级分类。","子カテゴリがあるため親カテゴリを保持。") else word("归属一级分类","親カテゴリ")+" · "+(s.categories.firstOrNull{it.id==original.parentId}?.name?:word("无 · 一级分类","なし・親カテゴリ")),pageFlow=false,modifier=Modifier.testTag("category-parent-fixed"))
            }
            if(original!=null)YLink(if(original.active)word("归档、调整归属或删除","アーカイブ・親の変更・削除") else word("取消归档、调整归属或删除","アーカイブ解除・親の変更・削除"),{managing=true},Modifier.testTag("category-manage"))
            Box(Modifier.padding(top=15.dp)){
                YButton(if(onUse!=null)word("创建并使用","作成して使う") else word("保存分类","カテゴリを保存"),{
                    if(saving)return@YButton
                    saving=true
                    val submittedName=name;val submittedParent=parent;val submittedFavorite=original?.favorite?:false;val submittedIcon=chosen
                    var savedId:String?=null
                    vm.execute(onSuccess={vm.haptic(Haptic.Done);if(onUse!=null)onUse(savedId!!) else onClose()},onComplete={saving=false}){savedId=vm.repository.saveCategory(s.book.id,submittedName,kind,submittedParent,original?.id,submittedFavorite,CategoryIconChoice.Set(submittedIcon))}
                },Modifier.testTag("category-editor-save"),primary=true,enabled=!saving)
            }
        }
    }
}

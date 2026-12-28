package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
    YPageHeader(pageName("categories"),info=word("一级用来归纳，二级用来细分。直接记在一级的消费显示为“未细分”。★ 会放在选分类的最前面。","親は集計、子は詳細に使います。親へ直接記録した支出は「内訳未分類」と表示します。★ はカテゴリ選びの先頭に並びます。"))
    var kind by rememberSaveable(s.book.id){mutableStateOf(EntryKind.EXPENSE)}
    YTabs(listOf(EntryKind.EXPENSE.name to word("支出","支出"),EntryKind.INCOME.name to word("收入","収入")),kind.name){kind=EntryKind.valueOf(it)}
    val roots=s.categories.filter{it.kind==kind.name&&it.parentId==null&&it.active}
    if(roots.isEmpty())YEmpty(word("还没有分类","カテゴリはまだありません"),{onCreate(null,kind)},word("添加分类","カテゴリを追加"))
    else {
        Column(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="magazine")0.dp else 15.dp)){roots.forEach{root->
            CategoryManageGroup(root,s.categories.filter{it.parentId==root.id&&it.active},onEdit,onFavorite,{onCreate(root.id,kind)},first=root===roots.first(),iconOf={resolveCategoryIcon(it,s.categories)})
        }}
        YButton(word("＋ 添加分类","＋ カテゴリを追加"),{onCreate(null,kind)},Modifier.testTag("category-kind-add-${kind.name}"),primary=true)
    }
    key(kind){CategoryArchiveShelf(s,kind,onEdit,onRestore)}
}

@Composable internal fun CategoryEditor(s:BookSnapshot,kind:EntryKind,parentId:String?,original:CategoryEntity?,vm:AppViewModel,onClose:()->Unit,initialName:String="",onUse:((String)->Unit)?=null) {
    var operation by remember(original?.id){mutableStateOf<CategoryOperation?>(null)}
    var name by remember(original?.id){mutableStateOf(original?.name?:initialName)}
    var parent by remember(original?.id,parentId){mutableStateOf(parentId)}
    var saving by remember(original?.id){mutableStateOf(false)}
    var creating by remember(original?.id){mutableStateOf(false)}
    var icon by remember(original?.id){mutableStateOf(original?.icon)}
    var picked by remember(original?.id){mutableStateOf(original!=null)}
    var picking by remember(original?.id){mutableStateOf(false)}
    GuardFormChanges(name,parent.orEmpty(),icon.toString(),picked.toString())
    val parentCategory=s.categories.find{it.id==parent}
    val parentIcon=parentCategory?.let{resolveCategoryIcon(it.id,s.categories)}
    // A new category follows its name until the user picks; a child keeps only a suggestion that differs from its parent.
    val chosen=if(picked)icon else suggestCategoryIcons(name).firstOrNull()?.takeIf{it!=parentIcon}
    val shown=chosen?:parentIcon?:DEFAULT_CATEGORY_ICON
    if(picking){CategoryIconSheet(name.trim(),shown,parentCategory?.name,{icon=it;picked=true;picking=false},{icon=null;picked=true;picking=false},{picking=false});return}
    suspend fun write(underParent:String?)=vm.repository.saveCategory(s.book.id,name,kind,underParent,original?.id,original?.favorite?:false,CategoryIconChoice.Set(chosen))
    if(creating){CategoryEditor(s,kind,null,null,vm,{creating=false});return}
    operation?.let{op->if(original!=null){CategoryOperationSheet(s,original,vm,op,parent,onBack={operation=null},onDone=onClose,onCreate={creating=true},also=if(op==CategoryOperation.REPARENT)({write(parent)})else null);return}}
    val hasChildren=original!=null&&s.categories.any{it.parentId==original.id}
    YSheet(if(original==null)word("新建分类","カテゴリを作成") else word("编辑分类","カテゴリを編集"),onClose) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp)){
            YField(word("分类名称","カテゴリ名"),name,{name=it},Modifier.testTag("category-name"))
            CategoryIconField(shown,if(chosen==null&&parentCategory!=null)word("沿用一级「${parentCategory.name}」","親「${parentCategory.name}」と同じ")else null,
                suggestCategoryIcons(name).filter{it!=shown}.take(5),{picking=true}){icon=it;picked=true}
            val none=word("无（作为一级分类）","なし（親カテゴリ）")
            if(hasChildren)Box(Modifier.testTag("category-parent-fixed")){RecordFacts(listOf(word("归属","親カテゴリ") to word("无（有子分类）","なし（子カテゴリあり）")))}
            else YSelect(word("分类层级","階層"),parent,listOf(null to none)+s.categories.filter{it.id!=original?.id&&it.kind==kind.name&&it.parentId==null&&(s.categoryEnabled(it.id)||it.id==original?.parentId)}.map{it.id as String? to it.name},{parent=it},Modifier.testTag("category-parent"),displayLabel=word("归属","親カテゴリ"))
            YButton(if(onUse!=null)word("创建并使用","作成して使う") else word("保存","保存"),{
                if(saving)return@YButton
                if(original!=null&&parent!=original.parentId&&name.isNotBlank()){operation=CategoryOperation.REPARENT;return@YButton}
                saving=true
                var savedId:String?=null
                vm.execute(onSuccess={vm.haptic(Haptic.Done);if(onUse!=null)onUse(savedId!!) else onClose()},onComplete={saving=false}){savedId=write(parent)}
            },Modifier.testTag("category-editor-save"),primary=true,enabled=!saving)
            if(original!=null) {
                s.categories.find{it.id==original.parentId}?.takeIf{!original.active&&!it.active}?.let{p->YText(word("一级「${p.name}」仍在归档中，需一并取消归档才会重新出现。","親「${p.name}」はアーカイブ中です。親も解除すると再び表示されます。"),12,Modifier.testTag("category-parent-archived"),color=LocalYohaku.current.warm)}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    YLink(if(original.active)word("归档","アーカイブ")else word("取消归档","アーカイブを解除"),{vm.archiveCategory(original,original.active);onClose()},Modifier.testTag("category-archive"),arrow=false)
                    YLink(word("删除","削除"),{operation=CategoryOperation.MERGE_DELETE},Modifier.testTag("category-delete"),arrow=false,danger=true)
                }
            }
        }
    }
}

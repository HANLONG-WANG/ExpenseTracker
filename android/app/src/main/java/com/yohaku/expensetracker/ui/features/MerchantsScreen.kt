package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.merchant.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun MerchantsScreen(s:BookSnapshot,merchantId:String?,vm:AppViewModel,onRecord:(EventEntity)->Unit,onEntry:(String)->Unit) {
    val merchant=merchantId?.let{id->s.merchants.find{it.id==id}}
    if(merchantId!=null&&merchant==null) {
        LaunchedEffect(merchantId){vm.returnToRoute("merchants")}
        return
    }
    if(merchant==null)MerchantList(s,vm,onEntry)
    else key(merchant.id){MerchantDetail(s,merchant,vm,onRecord,onEntry)}
}
/** Opens the merchant that took over, with the list behind it. */
private fun AppViewModel.openMerchant(id:String){returnToRoute("merchants");navigate("merchants/$id")}

@Composable private fun BookSnapshot.merchantDetailLine(m:MerchantEntity)=listOf(m.note,merchantLocations.filter{it.merchantId==m.id}.joinToString(" · "){it.name},if(m.active)"" else word("已停用","停止中")).filter{it.isNotBlank()}.joinToString(" · ")

@Composable private fun MerchantList(s:BookSnapshot,vm:AppViewModel,onEntry:(String)->Unit) {
    val t=LocalYohaku.current
    // Null: closed. Blank: a new merchant. Anything else is the recorded name to keep.
    var creating by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var expanded by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var query by rememberSaveable(s.book.id){mutableStateOf("")}
    var duplicatesOpen by rememberSaveable(s.book.id){mutableStateOf(false)}
    var history by remember(s.book.id){mutableStateOf(false)}
    val duplicates=s.merchants.groupBy{normalizedMerchantName(it.name)}.filterValues{it.size>1}
    val counts=remember(s){s.visibleEvents.groupingBy{s.merchantKey(it)}.eachCount()}
    val locations=remember(s){s.merchantLocations.groupBy{it.merchantId}}
    val recorded=remember(s){s.visibleEvents.filter{it.kind==EntryKind.EXPENSE.name&&it.merchant.isNotBlank()&&it.id !in s.merchantByEvent}.groupBy{normalizedMerchantName(it.merchant)}.values.sortedByDescending{it.size}}
    val needle=normalizedMerchantName(query)
    val saved=s.merchants.filter{normalizedMerchantName(it.name).contains(needle)}.sortedByDescending{counts["id:${it.id}"]?:0}
    val names=recorded.filter{normalizedMerchantName(it.first().merchant).contains(needle)}
    YPageHeader(pageName("merchants")) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            YIconButton("add",word("保存商户","お店を保存"),{creating=""},Modifier.testTag("merchant-add"))
            YMenuButton(word("商户的更多操作","お店のその他の操作"),listOf(YMenuItem(word("操作历史","操作履歴"),"merchant-history-open"){history=true}),Modifier.testTag("merchants-more"))
        }
    }
    if(s.merchants.isNotEmpty()||recorded.isNotEmpty())YField(word("搜索商户","お店を検索"),query,{query=it},inputTag="merchant-search")
    MerchantLocationPreferences(s,vm,onEntry)
    if(duplicates.isNotEmpty())YStatusLine(word("${duplicates.size} 组商户重名","同名のお店が ${duplicates.size} 組あります"),word("去处理","整理する"),{duplicatesOpen=true},Modifier.testTag("merchant-duplicates"),"merchant-duplicates-open")
    if(s.merchants.isEmpty()&&recorded.isEmpty())YEmpty(word("还没有商户","お店はまだありません"),{creating=""},word("保存商户","お店を保存"))
    else if(saved.isEmpty()&&names.isEmpty())YEmpty(word("没有找到","見つかりません"),inline=true)
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        saved.chunked(2).forEach{row->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                row.forEach{m->
                    val places=locations[m.id].orEmpty()
                    val count=counts["id:${m.id}"]?:0
                    val secondary=word("$count 笔","$count 件")+when(places.size){0->"";1->" · "+places.first().name;else->word(" · ${places.size} 个地点"," · ${places.size} か所")}
                    MerchantPlaceCard(m.id,m.name,secondary,m.active,expanded==m.id,{expanded=if(expanded==m.id)null else m.id},Modifier.weight(1f).fillMaxHeight())
                }
                if(row.size==1)Spacer(Modifier.weight(1f))
            }
            row.firstOrNull{it.id==expanded}?.let{m->MerchantExpanded(m.id,locations[m.id].orEmpty().map{it.name},m.note,m.active,{vm.navigate("merchants/"+m.id)},{onEntry(m.id)})}
        }
    }
    if(names.isNotEmpty()) {
        ThemeSection(word("还没保存的商户","まだ保存していないお店"))
        YList {
            names.forEach{events->
                val name=events.first().merchant
                val ambiguous=normalizedMerchantName(name) in duplicates
                YListRow(name,Modifier.testTag("merchant-card-recorded-${events.first().id}"),note=word("${events.size} 笔","${events.size} 件"),
                    status=if(ambiguous)word("存在多个同名商户，需先合并或改名区分","同名のお店が複数あります。統合するか名前を変えて区別してください") else "",
                    trailing=if(ambiguous)null else ({YLink(word("保存","保存"),{creating=name},Modifier.testTag("merchant-keep-${events.first().id}"))}))
            }
        }
    }
    if(duplicatesOpen)YSheet(word("重名的商户","同名のお店"),{duplicatesOpen=false}) {
        YText(word("合并成一家，或改名区分。","一つに統合するか、名前を変えて区別してください。"),t.type.body)
        duplicates.values.forEach{group->YList(Modifier.testTag("merchant-duplicate-group")) {
            group.forEach{m->YListRow(m.name,Modifier.testTag("merchant-duplicate-${m.id}"),value=word("${counts["id:${m.id}"]?:0} 笔","${counts["id:${m.id}"]?:0} 件"),note=s.merchantDetailLine(m).ifBlank{word("没有备注和地点","メモと場所なし")},onClick={duplicatesOpen=false;vm.navigate("merchants/"+m.id)})}
        }}
    }
    if(history)MerchantHistorySheet(s.book.id,vm){history=false}
    creating?.let{name->MerchantEditor(s,null,name,vm,{creating=null}){vm.openMerchant(it)}}
}

@Composable private fun MerchantDetail(s:BookSnapshot,merchant:MerchantEntity,vm:AppViewModel,onRecord:(EventEntity)->Unit,onEntry:(String)->Unit) {
    val t=LocalYohaku.current
    // What is open on top of the page: an action name, or "action:id".
    var sheet by rememberSaveable{mutableStateOf<String?>(null)}
    var history by remember{mutableStateOf(false)}
    var allRecords by rememberSaveable{mutableStateOf(false)}
    val close={sheet=null}
    YPageHeader(merchant.name) {
        YMenuButton(word("${merchant.name}的更多操作","${merchant.name}のその他の操作"),listOf(
            YMenuItem(word("编辑","編集"),"merchant-edit"){sheet="edit"},
            YMenuItem(word("合并到其他商户","ほかのお店に統合"),"merchant-merge",enabled=s.merchants.size>1){sheet="targets"},
            YMenuItem(word("操作历史","操作履歴"),"merchant-related-history"){history=true},
            YMenuItem(word("删除商户","お店を削除"),"merchant-delete",danger=true){sheet="delete"}
        ),Modifier.testTag("merchant-more"))
    }
    val events=remember(s,merchant.id){s.visibleEvents.filter{s.merchantKey(it)=="id:${merchant.id}"}.sortedByDescending{it.date}}
    val expenses=events.filter{it.kind==EntryKind.EXPENSE.name}
    if(!merchant.active)YStatusTag(word("已停用","停止中"),Modifier.testTag("merchant-inactive"),warning=true)
    YLead(word("净消费","純支出"),Money(Currency.valueOf(s.book.currency),expenses.sumOf{s.netExpense(it)}).display(),status=word("${expenses.size} 笔","${expenses.size} 件"),info=word("已经扣掉退款。","返金を差し引いた金額です。"))
    YButton(word("记一笔","記録する"),{onEntry(merchant.id)},Modifier.testTag("merchant-record"),primary=true,enabled=merchant.active,haptic=Haptic.Compose)
    if(merchant.note.isNotBlank())YText(merchant.note,t.type.body,Modifier.testTag("merchant-note"))
    val pending=s.eventPlaces.count{p->s.merchantByEvent[p.eventId]==merchant.id}
    if(pending>0)YButton(word("确认 $pending 个记账位置","記録した場所 $pending 件を確認"),{sheet="places"},Modifier.testTag("merchant-organize-places"))
    ThemeSection(word("地点","場所"))
    YList {
        s.merchantLocations.filter{it.merchantId==merchant.id}.forEach{l->
            YListRow(l.name,Modifier.testTag("merchant-location-edit-"+l.id),note=if(l.latitude==null)word("只有名称","名前のみ") else word("半径 ${l.radiusMeters} 米","半径 ${l.radiusMeters} m"),openLabel=word("编辑","編集"),arrow=false,onClick={sheet="location:"+l.id},trailing={
                YIconButton("trash",word("删除地点${l.name}","場所「${l.name}」を削除"),{sheet="remove-location:"+l.id},Modifier.testTag("merchant-location-remove-"+l.id),tint=t.danger)
            })
        }
    }
    YButton(word("＋ 添加地点","＋ 場所を追加"),{sheet="location"},Modifier.testTag("merchant-location-add"))
    if(events.isNotEmpty()) {
        ThemeSection(word("记录","記録"))
        val shown=if(allRecords)events else events.take(10)
        TransactionList(s,shown,onRecord)
        if(events.size>10)YLink(if(allRecords)word("收起","閉じる") else word("全部 ${events.size} 笔","全${events.size}件"),{allRecords=!allRecords},Modifier.testTag("merchant-records-all"))
    }

    val id=sheet?.substringAfter(':',"").orEmpty()
    when(sheet?.substringBefore(':')) {
        "edit"->MerchantEditor(s,merchant,"",vm,close){vm.openMerchant(it)}
        "places"->MerchantOperationConfirmation(s,MerchantOperationInput(MerchantOperationType.ORGANIZE_LOCATIONS,merchant.id),vm,word("确认记账位置","記録した場所を確認"),close,{close()})
        "location"->LocationEditor(s,merchant.id,s.merchantLocations.find{it.id==id},vm,close)
        "remove-location"->s.merchantLocations.find{it.id==id}?.let{LocationRemovalSheet(it,vm,close)}
        "delete"->MerchantOperationConfirmation(s,MerchantOperationInput(MerchantOperationType.DELETE,merchant.id),vm,word("删除「${merchant.name}」","「${merchant.name}」を削除"),close,{vm.returnToRoute("merchants")},delete=true)
        "merge"->MerchantOperationConfirmation(s,MerchantOperationInput(MerchantOperationType.MERGE,merchant.id,id),vm,word("合并商户","お店を統合"),close,{vm.openMerchant(id)},merge=true)
        "targets"->{
            var query by rememberSaveable{mutableStateOf("")}
            YSheet(word("合并到哪家","どのお店に統合しますか"),close) {
                YField(word("搜索商户","お店を検索"),query,{query=it})
                YList {
                    s.merchants.filter{it.id!=merchant.id&&normalizedMerchantName(it.name).contains(normalizedMerchantName(query))}.forEach{target->
                        YListRow(target.name,Modifier.testTag("merchant-merge-target-${target.id}"),note=s.merchantDetailLine(target),onClick={sheet="merge:"+target.id})
                    }
                }
            }
        }
    }
    if(history)MerchantHistorySheet(s.book.id,vm,MerchantHistoryScope(merchant.id,merchant.name)){history=false}
}

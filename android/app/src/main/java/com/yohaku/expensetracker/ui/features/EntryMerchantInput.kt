package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.MerchantEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.EntryDraft
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun EntryMerchantInput(s:BookSnapshot,d:EntryDraft,location:EntryLocationState?=null,onChange:(EntryDraft)->Unit) {
    var open by rememberSaveable(d.mediaSession){mutableStateOf(false)}
    var query by rememberSaveable(d.mediaSession){mutableStateOf("")}
    val haptics=LocalHaptics.current
    fun choose(m:MerchantEntity){haptics.perform(Haptic.Select);onChange(d.copy(merchant=m.name,merchantId=m.id,merchantManuallyEdited=true,merchantLocated=false));open=false}
    val selected=s.merchants.firstOrNull{it.id==d.merchantId}
    val suggestions=if(d.merchantId==null&&d.merchant.isNotBlank())s.merchants.matchingMerchants(d.merchant).take(5)else emptyList()
    // Suggestions sit under the field; keep them above the keyboard as they appear and as it slides in.
    val requester=remember{BringIntoViewRequester()}
    val density=LocalDensity.current;val keyboard=WindowInsets.ime.getBottom(density)
    var size by remember{mutableStateOf(IntSize.Zero)}
    LaunchedEffect(suggestions.map{it.id},keyboard){if(suggestions.isNotEmpty()){withFrameNanos{};requester.bringIntoView(Rect(0f,0f,size.width.toFloat(),size.height+with(density){12.dp.toPx()}))}}
    var reasonOpen by rememberSaveable(d.mediaSession){mutableStateOf(false)}
    val clear=word("清除商户","お店を解除")
    Column(Modifier.bringIntoViewRequester(requester).onSizeChanged{size=it},verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            // The saved merchant is marked on its own field; clearing it empties the field.
            YField(word("商户","お店"),d.merchant,{onChange(s.merchantInput(d,it))},Modifier.weight(1f).testTag("entry-merchant-input"),placeholder=word("商户或商品","お店・買ったもの"),
                labelAccessory=if(d.merchantId==null)null else ({LinkedMerchantMark(clear,{onChange(d.copy(merchant="",merchantId=null,merchantManuallyEdited=true,merchantLocated=false))},Modifier.testTag("entry-merchant-selected"))}))
            location?.let{EntryLocationAction(it){reasonOpen=!reasonOpen}}
            YIconAction("list",word("商户一览","お店の一覧"),{query="";open=true},Modifier.testTag("entry-merchant-list"))
        }
        if(selected?.active==false)YText(word("将关联到已停用商户「${selected.name}」","停止中のお店「${selected.name}」に関連付けます"),12,color=LocalYohaku.current.warm)
        suggestions.forEach{m->LocatedMerchantChip(m.name,null,{choose(m)},Modifier.fillMaxWidth().testTag("merchant-suggestion-${m.id}"))}
        location?.let{EntryLocationResults(d,it,reasonOpen,onChange)}
    }
    if(open)YSheet(word("商户一览","お店の一覧"),{open=false}) {
        YSearch(word("搜索商户","お店を検索"),query,{query=it})
        // Most used first: the list is for picking, so habitual merchants should not need a search.
        val counts=remember(s.visibleEvents,s.merchants){s.visibleEvents.groupingBy{s.merchantKey(it)}.eachCount()}
        // Names written on expenses without a saved merchant are choices too; picking one only fills the name.
        val names=s.merchantNameLabels.filterValues{normalizedMerchantName(it).contains(normalizedMerchantName(query))}
        val matches=(s.merchants.matchingMerchants(query).map{Triple("id:${it.id}",it.name,it as MerchantEntity?)}+names.map{(key,name)->Triple(key,name,null)}).sortedByDescending{counts[it.first]?:0}
        if(matches.isEmpty())YText(if(query.isBlank())word("还没有用过的商户","利用したお店はまだありません")else word("没有匹配的商户","一致するお店はありません"),LocalYohaku.current.type.body,color=LocalYohaku.current.muted)
        FlowRow(Modifier.fillMaxWidth().testTag("merchant-choices"),horizontalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="journal")18.dp else 8.dp),verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="journal")6.dp else 8.dp)) {
            matches.forEach{(key,name,m)->
                if(m!=null)MerchantChoiceChip(name,counts[key]?:0,d.merchantId==m.id,{choose(m)},Modifier.testTag("merchant-choice-${m.id}"))
                else MerchantChoiceChip(name,counts[key]?:0,d.merchantId==null&&normalizedMerchantName(d.merchant)==normalizedMerchantName(name),{haptics.perform(Haptic.Select);onChange(s.merchantInput(d,name));open=false},Modifier.testTag("merchant-name-$name"))
            }
        }
    }
}

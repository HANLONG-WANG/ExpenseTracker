package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.resolveCategoryIcon
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

@Composable internal fun TrashScreen(s:BookSnapshot,vm:AppViewModel) {
    var opened by remember{mutableStateOf<String?>(null)}
    var selected by remember{mutableStateOf<String?>(null)}
    var operation by remember{mutableStateOf(EntryLifecycleOperation.RESTORE)}
    val entries=s.events.filter{it.deletedAt!=null}
    YPageHeader(pageName("trash"),info=word("30 天后自动清理。","30日後に自動で削除します。"),
        action=if(entries.isEmpty())null else ({YLink(word("清空","空にする"),{selected="";operation=EntryLifecycleOperation.EMPTY},Modifier.testTag("empty-entry-trash"),danger=true)}))
    if(entries.isEmpty())YEmpty(word("回收站是空的","ごみ箱は空です"))
    // Whatever was deleted together is one row that says so.
    val rows=remember(s){s.trashGroups()}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="objects")8.dp else 0.dp)) {
        rows.forEach{g->TrashRow(s,g,vm.repository.clock.instant()){opened=g.lead.id}}
    }
    opened?.let{id->rows.firstOrNull{it.lead.id==id}}?.let{g->
        val e=g.lead
        val t=LocalYohaku.current
        val left=trashLeft(e,vm.repository.clock.instant())
        val blocked=originalInTrash(s,e)
        YSheet(trashTitle(s,g),{opened=null}) {
            trashAmount(g)?.let{YText(it,t.type.number,number=true)}
            RecordFacts(listOf(word("日期","日付") to if(g.batch)trashDates(g)else e.date,
                if(g.batch)word("类型","種類") to g.events.map{entryKindName(EntryKind.valueOf(it.kind))}.distinct().joinToString("、")
                else word("类型 · 分类","種類・カテゴリ") to listOf(entryKindName(EntryKind.valueOf(e.kind)),s.path(e.categoryId)).filter{it.isNotEmpty()}.joinToString(" · "),
                word("保留至","保存期限") to Instant.ofEpochMilli(e.deletedAt!!).plus(Duration.ofDays(30)).atZone(vm.repository.clock.zone).toLocalDate().toString()))
            if(g.events.size>1)YText(word("共 ${g.events.size} 条，会一起恢复或永久删除。","全 ${g.events.size} 件です。まとめて復元・完全削除します。"),t.type.body,Modifier.testTag("trash-group-count"))
            if(g.batch)LifecycleEvents(s,g.events,10)else RefundLifecycleNotice(s,e,restoring=true)
            if(blocked)YText(word("请先恢复原消费，再恢复这笔退款。","元の支出を先に復元してください。"),t.type.body,color=t.warm)
            if(left==null)YText(word("已超过 30 天恢复期限。","30日の復元期限を過ぎています。"),t.type.body,color=t.warm)
            YButton(word("恢复","復元"),{opened=null;selected=e.id;operation=EntryLifecycleOperation.RESTORE},Modifier.testTag("restore-"+e.id),primary=true,enabled=left!=null&&!blocked)
            YButton(word("永久删除","完全に削除"),{opened=null;selected=e.id;operation=EntryLifecycleOperation.PURGE},Modifier.fillMaxWidth().testTag("purge-${e.id}"),danger=true)
        }
    }
    selected?.let{id->EntryLifecycleSheet(s,vm,id.takeIf{it.isNotEmpty()},operation,{selected=null},{selected=null})}
}

/** Null once the 30 days are over. */
private fun trashLeft(e:EventEntity,now:Instant)=Duration.between(now,Instant.ofEpochMilli(e.deletedAt!!).plus(Duration.ofDays(30))).takeIf{!it.isNegative&&!it.isZero}
private fun originalInTrash(s:BookSnapshot,e:EventEntity)=s.settlements.find{it.eventId==e.id}?.originalEventId?.let{id->s.events.first{it.id==id}.deletedAt!=null}==true
/** A batch is named after what is in it, never after one record alone. */
@Composable internal fun trashTitle(s:BookSnapshot,g:TrashGroup):String {
    if(!g.batch)return entryTitle(s,g.lead)
    val names=g.events.map{entryTitle(s,it)}.distinct()
    return names.take(2).joinToString("、")+if(names.size>2)word(" 等"," ほか")else ""
}
private fun trashDates(g:TrashGroup)=listOf(g.events.first().date,g.events.last().date).distinct().joinToString(" – ")
private fun trashAmount(g:TrashGroup)=(if(g.batch)g.totalMinor else g.lead.amountMinor)?.let{Money(Currency.valueOf(g.lead.currency),it).display()}
@Composable internal fun entryTitle(s:BookSnapshot,e:EventEntity)=e.merchant.ifBlank{s.path(e.categoryId)}.ifBlank{entryKindName(EntryKind.valueOf(e.kind))}

@Composable private fun TrashRow(s:BookSnapshot,g:TrashGroup,now:Instant,onOpen:()->Unit) {
    val e=g.lead
    val t=LocalYohaku.current
    val left=trashLeft(e,now)
    val frame=if(t.id=="objects")Modifier.background(t.surface,RoundedCornerShape(14.dp)).border(1.dp,t.line,RoundedCornerShape(14.dp)).padding(horizontal=12.dp,vertical=10.dp)
        else Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(t.id=="journal")paperDash()else null)}.padding(vertical=11.dp)
    Row(Modifier.fillMaxWidth().testTag("trash-"+e.id).clickable(role=Role.Button,onClick=onOpen).then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        CategoryIconBadge(resolveCategoryIcon(e.categoryId,s.categories),CategoryBadge.SMALL)
        Column(Modifier.weight(1f)) {
            YText(trashTitle(s,g),t.type.body+1,lineHeightMultiplier=1.4f)
            if(g.batch)YText(word("共 ${g.events.size} 条 · ","全 ${g.events.size} 件・")+trashDates(g),t.type.label,lineHeightMultiplier=1.4f)
            else if(g.events.size>1)YText(word("连同 ${g.events.size-1} 笔退款","返金 ${g.events.size-1} 件を含む"),t.type.label,lineHeightMultiplier=1.4f)
            when {
                left==null->YStatusTag(word("待清理","削除待ち"),Modifier.padding(top=3.dp),warning=true)
                originalInTrash(s,e)->YStatusTag(word("先恢复原消费","元の支出が先"),Modifier.padding(top=3.dp),warning=true)
                else->YText(daysLeftText(left),t.type.label,color=t.muted,lineHeightMultiplier=1.4f)
            }
        }
        trashAmount(g)?.let{YText(it,16,number=true)}
    }
}

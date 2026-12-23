package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.ledger.priceCurrency
import com.yohaku.expensetracker.domain.category.resolveCategoryIcon
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** What the unfinished entry holds, so keeping or giving it up is an informed choice. */
@Composable private fun DraftSummary(s:BookSnapshot,d:EntryDraft) {
    val currency=s.accounts.firstOrNull{it.id==d.accountId}?.currency?.let(Currency::valueOf)
    val amount=currency?.let{account->runCatching{AmountExpression.money(d.amount,if(d.kind==EntryKind.TRANSFER)account else d.priceCurrency(account)).display()}.getOrNull()}?:d.amount
    val name=d.merchant.ifBlank{if(d.categoryId!=null)s.path(d.categoryId)else entryKindName(d.kind)}
    Row(Modifier.fillMaxWidth().testTag("draft-summary"),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
        CategoryIconBadge(if(d.kind==EntryKind.TRANSFER)"transfer" else resolveCategoryIcon(d.categoryId,s.categories),CategoryBadge.ROW)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            YText(name,LocalYohaku.current.type.body)
            YText(listOfNotNull(d.date,word("修改中","編集中").takeIf{d.id!=null}).joinToString(" · "),12,color=LocalYohaku.current.muted)
        }
        if(amount.isNotBlank())YText(amount,LocalYohaku.current.type.section,number=true)
    }
}

/** One draft is kept per book, so starting something else asks about it first. Continuing is always the main action. */
@Composable internal fun DraftConflictSheet(s:BookSnapshot,replaceLabel:String,busy:Boolean,onResume:()->Unit,onReplace:()->Unit,onClose:()->Unit) {
    YSheet(word("还有一笔草稿","下書きが残っています"),onClose) {
        s.draft?.let{DraftSummary(s,it)}
        YButton(word("继续草稿","下書きを続ける"),onResume,Modifier.fillMaxWidth().testTag("draft-resume"),primary=true,enabled=!busy)
        YButton(replaceLabel,onReplace,Modifier.fillMaxWidth().testTag("draft-replace"),enabled=!busy,danger=true)
    }
}

/** Closing this sheet goes back to the form. */
@Composable internal fun LeaveEntrySheet(s:BookSnapshot,d:EntryDraft,switching:Boolean,busy:Boolean,onKeep:()->Unit,onDiscard:()->Unit,onClose:()->Unit) {
    YSheet(word("这笔还未保存","この記録は未保存です"),onClose) {
        DraftSummary(s,d)
        YButton(if(switching)word("保留草稿并切换","下書きを残して切替")else word("保留草稿","下書きを残す"),onKeep,Modifier.fillMaxWidth().testTag("entry-leave-keep"),primary=true,enabled=!busy)
        YButton(if(switching)word("放弃并切换","破棄して切替")else if(d.id!=null)word("放弃修改","変更を破棄")else word("放弃这笔","この記録を破棄"),onDiscard,Modifier.fillMaxWidth().testTag("entry-leave-discard"),enabled=!busy,danger=true)
    }
}

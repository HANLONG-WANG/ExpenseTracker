package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.accountMoney
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.word
import com.yohaku.expensetracker.ui.theme.LocalYohaku

/** recordDetail() core; the edit action sits with the refund action further down the detail page. */
@Composable internal fun RecordDetailCore(s:BookSnapshot,e:EventEntity){
    Column(Modifier.fillMaxWidth().testTag("record-detail-core")){
        val kind=EntryKind.valueOf(e.kind)
        RecordCover(entryTitle(s,e),s.accountMoney(e).display(),e.date,entryKindName(kind))
        Spacer(Modifier.height(if(LocalYohaku.current.id=="magazine"&&LocalSheetViewport.current!=null)12.dp else 22.dp))
        // The everyday activity, an empty note or a missing category are not facts about this record.
        val activity=s.activities.find{a->s.eventActivities.any{it.eventId==e.id&&it.activityId==a.id}}
        RecordFacts(listOfNotNull(
            word("账户","口座") to s.accounts.find{it.id==e.accountId}?.name.orEmpty(),
            e.categoryId?.takeIf{e.merchant.isNotBlank()}?.let{word("分类","カテゴリ") to s.path(it)},
            activity?.let{word("活动","シーン") to it.name+if(it.deletedAt!=null)word(" · 已删除，计入日常","・削除済み、日常に計上")else ""},
            e.note.ifBlank{null}?.let{word("备注","メモ") to it},
            if(e.kind==EntryKind.EXPENSE.name&&e.budgetExcluded)word("预算","予算") to word("不计入","含めない")else null,
            if(e.historicalIncluded)word("期初余额","期首残高") to word("已包含","含む")else null
        ),exactLineBox=true)
    }
}

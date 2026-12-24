package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Shown on every page that records an arrangement made with the platform. Only a conversion
 * recorded as a batch can be undone from the history; the others pass [undoable] = false. */
@Composable internal fun RecordOnlyNotice(undoable:Boolean=true)=
    YText(if(undoable)word("只在本机记录，不会替你办理；可在办理历史撤销。","端末に記録するだけで、代わりに手続きは行いません。手続き履歴から取り消せます。")
        else word("只在本机记录，不会替你办理；保存后不能撤销。","端末に記録するだけで、代わりに手続きは行いません。保存後は取り消せません。"),LocalYohaku.current.type.body,Modifier.testTag("record-only-notice"))

package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Shown on every page that records an arrangement made with the platform. */
@Composable internal fun RecordOnlyNotice()=
    YText(word("只在本机记录，不会替你办理；可在办理历史撤销。","端末に記録するだけで、代わりに手続きは行いません。手続き履歴から取り消せます。"),LocalYohaku.current.type.body,Modifier.testTag("record-only-notice"))

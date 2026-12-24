package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** A fee the platform may not have stated: empty stays unknown, the shortcut says there is none. */
@Composable internal fun FeeField(label:String,value:String,onChange:(String)->Unit,modifier:Modifier=Modifier) {
    Row(modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        YField(label,value,onChange,Modifier.weight(1f),numeric=true,placeholder=word("未知","不明"))
        YChip(word("无","なし"),value.toBigDecimalOrNull()?.signum()==0,{onChange("0")},Modifier.padding(bottom=6.dp).testTag("fee-none"))
    }
}

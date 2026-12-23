package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Notes plus secondary form options, collapsed whenever the form opens; a note already written stays visible as the summary. */
@Composable internal fun EntryNotes(id:String?,note:String,onNote:(String)->Unit,others:@Composable ColumnScope.()->Unit={}) {
    var expanded by rememberSaveable(id){mutableStateOf(false)}
    YDisclosure(word("备注和其他","メモとその他"),expanded,{expanded=!expanded},Modifier.testTag("entry-notes"),summary=note,toggleTag="entry-notes-toggle") {
        YField(word("备注","メモ"),note,onNote,multiline=true)
        others()
    }
}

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

/** Notes plus secondary form options, collapsed whenever the form opens; options already set and the note stay visible as the summary. */
@Composable internal fun EntryNotes(id:String?,note:String,onNote:(String)->Unit,set:List<String> = emptyList(),photo:EntryPhotoOption?=null,others:@Composable ColumnScope.()->Unit={}) {
    var expanded by rememberSaveable(id){mutableStateOf(false)}
    val original=word("图片原样保存","画像をそのまま保存")
    val chosen=photo?.takeIf{it.original!=it.byDefault}?.let{if(it.original)original else word("图片压缩保存","画像を圧縮して保存")}
    YDisclosure(word("备注和其他","メモとその他"),expanded,{expanded=!expanded},Modifier.testTag("entry-notes"),summary=(set+listOfNotNull(chosen)+note.lineSequence().firstOrNull{it.isNotBlank()}.orEmpty()).filter{it.isNotBlank()}.joinToString(" · "),toggleTag="entry-notes-toggle") {
        YField(word("备注","メモ"),note,onNote,multiline=true)
        others()
        photo?.let{EntryOptionToggle(original,photoStorageInfo(),"media-preserve-original",it.original,topDivider=false,onChange=it.onChange)}
    }
}

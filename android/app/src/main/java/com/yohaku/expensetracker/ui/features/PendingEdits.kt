package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

/** Active editors only. A financial draft is safe to leave once its pending write succeeds. */
internal class PendingEdits {
    val pending=mutableSetOf<Any>()
    val saving=mutableSetOf<FinancialDraftSession>()
}
internal val LocalPendingEdits=staticCompositionLocalOf<PendingEdits?>{null}

@Composable internal fun GuardUnsavedChanges(changed:Boolean){
    val edits=LocalPendingEdits.current?:return
    DisposableEffect(edits,changed){
        val key=Any()
        if(changed)edits.pending.add(key)
        onDispose{edits.pending.remove(key)}
    }
}

/** For locally edited values with no separate draft model. */
@Composable internal fun GuardFormChanges(vararg fields:Any?){
    val current=fields.map{it?.toString()}
    val initial=rememberSaveable{ArrayList(current)}
    GuardUnsavedChanges(current!=initial)
}

package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.YText
import com.yohaku.expensetracker.ui.theme.*

/**
 * One-step save for settings that can be changed back: the form itself shows the effect, so saving asks again only when
 * the ledger moved after the form was opened. The first try then stays open with the new figures; the next one saves them.
 */
@Stable internal class FormReview(opened:BookSnapshot) {
    private var seen=opened.reviewState()
    var changed by mutableStateOf(false)
        private set
    suspend fun <R> save(prepare:suspend()->R,snapshot:(R)->BookSnapshot,commit:suspend(R)->Boolean):Boolean {
        val review=prepare()
        val same=snapshot(review).reviewState()==seen
        if(same&&commit(review))return true
        seen=(if(same)snapshot(prepare()) else snapshot(review)).reviewState();changed=true
        return false
    }
    /** A change the form itself asked for, such as a friend added on the way, is not news; anyone else's still is. */
    suspend fun <R> own(read:suspend()->BookSnapshot,change:suspend()->R):R {
        val same=read().reviewState()==seen
        return change().also{if(same)seen=read().reviewState()}
    }
}
@Composable internal fun rememberFormReview(s:BookSnapshot)=remember(s.book.id){FormReview(s)}
@Composable internal fun FormChangedNote(review:FormReview) {
    if(review.changed)YText(word("资料已变化，请确认上面的新结果后再保存。","情報が変わりました。上の新しい結果を確認してから保存してください。"),LocalYohaku.current.type.label,Modifier.testTag("form-review-changed"),color=LocalYohaku.current.warm)
}

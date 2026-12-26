package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*

/**
 * A short list put in order by its handles. The handle also offers "move up / move down" to a screen reader and keyboards.
 * [onMove] swaps neighbours while dragging, [onSettled] runs once the order is final.
 */
@Composable internal fun <T> YReorderColumn(items:List<T>,key:(T)->String,name:@Composable (T)->String,onMove:(Int,Int)->Unit,onSettled:()->Unit={},gap:Dp=0.dp,enabled:Boolean=true,row:@Composable (item:T,handle:@Composable ()->Unit)->Unit) {
    val haptics=LocalHaptics.current
    val order by rememberUpdatedState(items.map(key))
    val move by rememberLatest(onMove)
    val settled by rememberLatest(onSettled)
    val heights=remember{mutableMapOf<String,Int>()}
    val spacing=with(LocalDensity.current){gap.toPx()}
    var dragged by remember{mutableStateOf<String?>(null)}
    var offset by remember{mutableFloatStateOf(0f)}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(gap)) {
        items.forEachIndexed{index,item->
            val id=key(item)
            key(id) {
                val label=name(item)
                val up=word("上移","上へ移動");val down=word("下移","下へ移動")
                val handleLabel=word("排序：$label","並べ替え：$label")
                var focused by remember{mutableStateOf(false)}
                fun step(delta:Int):Boolean {
                    val from=order.indexOf(id);if(!enabled||from<0||from+delta !in order.indices)return false
                    haptics.perform(Haptic.Step);move(from,from+delta);settled();return true
                }
                Box(Modifier.zIndex(if(dragged==id)1f else 0f).graphicsLayer{translationY=if(dragged==id)offset else 0f;if(dragged==id)rotationZ=-.4f}.onSizeChanged{heights[id]=it.height}) {
                    row(item) {
                        Box(Modifier.size(44.dp).testTag("reorder-$id").semantics{
                            contentDescription=handleLabel
                            if(!enabled)disabled() else customActions=buildList {
                                if(index>0)add(CustomAccessibilityAction(up){step(-1)})
                                if(index<items.lastIndex)add(CustomAccessibilityAction(down){step(1)})
                            }
                        }
                            .onKeyEvent{event->
                                if(event.type!=KeyEventType.KeyDown)return@onKeyEvent false
                                val delta=when(event.key) {
                                    Key.DirectionUp->-1
                                    Key.DirectionDown->1
                                    else->return@onKeyEvent false
                                }
                                if(index+delta !in items.indices)return@onKeyEvent false
                                // A repeat during a write must not move focus to a different handle.
                                step(delta)
                                true
                            }
                            .onFocusChanged{focused=it.isFocused}
                            .focusable(items.size>1)
                            .then(if(focused)Modifier.border(2.dp,LocalYohaku.current.accent) else Modifier)
                            .then(if(enabled)Modifier.pointerInput(id) {
                                detectDragGestures(onDragStart={dragged=id;offset=0f;haptics.perform(Haptic.Grab)},onDragEnd={dragged=null;offset=0f;settled()},onDragCancel={dragged=null;offset=0f;settled()}) {change,amount->
                                    change.consume();offset+=amount.y
                                    val at=order.indexOf(id)
                                    val target=if(offset>0)at+1 else at-1
                                    val span=order.getOrNull(target)?.let{(heights[it]?:0)+spacing}
                                    if(span==null)offset=offset.coerceIn(-12f,12f)
                                    else if(kotlin.math.abs(offset)>span/2){offset-=if(offset>0)span else -span;haptics.perform(Haptic.Step);move(at,target)}
                                }
                            } else Modifier),contentAlignment=Alignment.Center) {
                            YMark("drag",Modifier.size(20.dp),LocalYohaku.current.muted)
                        }
                    }
                }
            }
        }
    }
}

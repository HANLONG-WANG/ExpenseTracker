package com.yohaku.expensetracker.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.yohaku.expensetracker.ui.theme.*

/** One treat shared with a friend: [portion] is what one side carried for the other. Own payments open the purchase itself. */
@Composable internal fun PairHistoryRow(date:String,name:String,paidByMe:Boolean,total:String,portion:String,modifier:Modifier=Modifier,onOpen:(()->Unit)?) =
    YListRow(name.ifBlank{word("未命名","名前なし")},modifier,value=portion,
        note=date.substring(5).replace('-','.')+" · "+(if(paidByMe)word("你付的","あなたの支払") else word("对方付的","相手の支払"))+" "+total,
        valueColor=if(paidByMe)LocalYohaku.current.accent else LocalYohaku.current.warm,onClick=onOpen)

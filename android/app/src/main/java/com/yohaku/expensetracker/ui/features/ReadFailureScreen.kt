package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun ReadFailureScreen(message:String,onRetry:()->Unit){
    var details by remember(message){mutableStateOf(false)}
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(pageContentPadding()).padding(bottom=28.dp).testTag("read-failure"),verticalArrangement=Arrangement.spacedBy(15.dp)){
        YPageHeader(word("无法读取账本","帳簿を読み込めません"))
        YButton(word("重新读取","再読み込み"),onRetry,Modifier.testTag("retry-read"),primary=true)
        YDisclosure(word("错误详情","エラー詳細"),details,{details=!details},toggleTag="read-error-toggle"){YText(message,LocalYohaku.current.type.body,Modifier.testTag("read-error-details"),color=LocalYohaku.current.muted)}
    }
}

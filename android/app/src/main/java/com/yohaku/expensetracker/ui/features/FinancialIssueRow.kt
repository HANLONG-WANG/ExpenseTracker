package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Only the screen owning the editable draft can offer a way back to a field. */
internal typealias FinancialIssueActions = (String)->(() -> Unit)?

@Composable internal fun FinancialIssueRow(
    code:String,title:String=financialIssueTitle(code),size:Int=LocalYohaku.current.type.label,
    warning:Boolean=true,onFix:(()->Unit)?=null
) {
    val t=LocalYohaku.current
    val help=financialIssueHelp(code)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        YText(title,size,Modifier.weight(1f,fill=false),color=if(warning)t.warm else t.ink)
        if(help!=null)YInfo(title,help)
        if(onFix!=null)YLink(when(code) {
            "arrangement.poolChanged","arrangement.poolChoice","pool.paymentAccount"->word("重新选择","選び直す")
            "arrangement.refreshOriginal","arrangement.refreshPool"->word("重算","再計算")
            "plan.confirmedPrincipal","plan.overduePrincipal"->word("补填","入力する")
            else->word("修改","変更")
        },onFix,Modifier.testTag("finance-fix-$code"),arrow=true)
    }
}

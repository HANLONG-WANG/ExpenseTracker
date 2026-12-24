package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.repository.AccountBalanceChange
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun NegativeBalanceSheet(changes:List<AccountBalanceChange>,busy:Boolean,onSave:()->Unit,onDismiss:()->Unit,previewNext:Boolean=false) {
    YSheet(word("账户余额将变为负数","口座残高がマイナスになります"),onDismiss) {
        val t=LocalYohaku.current
        changes.forEach{c->
            val currency=Currency.valueOf(c.account.currency)
            Row(Modifier.fillMaxWidth().testTag("negative-balance-${c.account.id}"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText(c.account.name,t.type.body,Modifier.weight(1f))
                YText(Money(currency,c.before).display()+" →",t.type.body,number=true,color=t.muted)
                YText(Money(currency,c.after).display(),t.type.section,number=true,color=t.warm)
            }
        }
        YActionRow {
            YButton(if(previewNext)word("仍要继续，查看变化","このまま変更内容を確認")else word("仍然保存","そのまま保存"),onSave,Modifier.testTag("negative-balance-save"),primary=true,enabled=!busy)
            YLink(word("返回修改","修正に戻る"),onDismiss,Modifier.testTag("negative-balance-edit"))
        }
    }
}

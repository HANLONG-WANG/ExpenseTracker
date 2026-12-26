package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.runtime.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.AccountEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun AccountManagementSheet(account:AccountEntity,vm:AppViewModel,onClose:()->Unit,onDeleted:()->Unit) {
    var review by remember(account.bookId,account.id){mutableStateOf<AccountOperationReview?>(null)}
    var refreshed by remember{mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val scroll=rememberScrollState()
    LaunchedEffect(review){scroll.scrollTo(0)}
    fun load(operation:AccountOperation)=vm.execute {
        review=vm.repository.previewAccountOperation(account.bookId,account.id,operation);refreshed=false
    }
    val toggle=if(account.active)AccountOperation.DEACTIVATE else AccountOperation.ACTIVATE
    LaunchedEffect(account.id){load(toggle)}
    val deleting=review?.operation==AccountOperation.DELETE
    val title=if(deleting)word("删除账户","口座を削除")else if(account.active)word("停用账户","口座を停止")else word("重新启用账户","口座を再開")
    YSheet(title,{if(!busy)onClose()},scrollState=scroll,danger=deleting) {
        when(val value=review) {
            null->YProgress()
            else->{
                val a=value.account;val currency=Currency.valueOf(a.currency)
                YText(a.name,18,Modifier.testTag("account-operation-name"))
                if(refreshed)YText(word("资料已变化，请重新确认。","情報が変わりました。もう一度確認してください。"),12,color=LocalYohaku.current.warm)
                val debt=AccountType.valueOf(a.type).debt
                fun money(n:Long)=Money(currency,n).display().takeIf{n!=0L}
                fun count(vararg keys:String)=keys.sumOf{value.usage.references[it]?:0}.takeIf{it>0}?.toString()
                val balance=(if(debt)word("当前欠款","現在の残債")else word("当前余额","現在の残高")) to money(value.balanceMinor)
                val pending=word("待处理的扣款","未処理の引落") to value.pendingCount.takeIf{it>0}?.toString()
                val facts=if(deleting)listOf(
                    word("流水（含回收站）","記録（ごみ箱を含む）") to value.recordCount.takeIf{it>0}?.toString(),
                    word("记账模板","記録テンプレート") to count("entry_templates"),
                    word("固定收支与期次","定期収支と各回の予定") to count("recurrences","occurrences"),
                    word("活动预留","シーンの取り置き") to count("activity_reserves"),
                    word("预计收入","収入予定") to count("expected_incomes"),
                    word("账单与还款规则","請求・返済の条件") to count("financial_rules"),
                    word("还款计划","返済プラン") to count("financial_plans"),
                    word("付款账单","支払明細") to count("financial_bills","financial_requests"),
                    word("借款合同","借入契約") to count("debt_contracts"),
                    word("还款记录","返済記録") to count("financial_repayments"),
                    word("信用额度","利用枠") to count("credit_limit_configs","credit_limit_group_members","credit_limit_recoveries","credit_limit_observations"),
                    word("官方明细与余额记录","公式明細・残高の記録") to count("statement_batches","balance_observations"),
                    word("未完成草稿","未完了の下書き") to value.usage.draftKeys.size.takeIf{it>0}?.toString())
                else listOf(balance,word("未付账单","未払いの請求") to money(value.knownOutstandingMinor),pending)
                facts.mapNotNull{(label,text)->text?.let{label to it}}.takeIf{it.isNotEmpty()}?.let{RecordFacts(it,audit=true)}
                val blocked=deleting&&value.usage.inUse
                if(blocked)YText(word("还有历史或计划在使用，不能删除"+(if(a.active)"，可以改为停用。" else "。"),"履歴や予定で使われているため削除できません。"+(if(a.active)"代わりに停止できます。" else "")),LocalYohaku.current.type.body,color=LocalYohaku.current.warm)
                else if(deleting)YText(word("删除后无法恢复。","削除すると元に戻せません。"),LocalYohaku.current.type.body)
                else if(a.active)YText(word("记账时不再显示。历史、欠款和扣款安排不变。","記録するときに表示しなくなります。履歴・残債・引落予定はそのままです。"),LocalYohaku.current.type.body)
                val label=if(deleting)word("删除账户","口座を削除")else if(a.active)word("停用","停止する")else word("重新启用","再開する")
                YActionRow {
                    if(blocked&&a.active)YButton(word("改为停用","停止にする"),{load(AccountOperation.DEACTIVATE)},Modifier.testTag("account-operation-back"),primary=true)
                    YButton(label,{
                        var saved=false
                        vm.execute(onSuccess={if(saved){vm.haptic(if(value.operation==AccountOperation.DELETE)Haptic.Removed else Haptic.Done);onClose();if(value.operation==AccountOperation.DELETE)onDeleted()}}) {
                            saved=vm.repository.commitAccountOperation(value)
                            if(!saved){review=vm.repository.previewAccountOperation(a.bookId,a.id,value.operation);refreshed=true;vm.haptic(Haptic.Warning)}
                            else vm.reminders?.rebuildSafely(false)
                        }
                    },Modifier.testTag("confirm-account-operation"),primary=!deleting,danger=deleting,enabled=!busy&&(!deleting||!value.usage.inUse))
                    if(!deleting)YLink(word("删除账户…","口座を削除…"),{load(AccountOperation.DELETE)},Modifier.testTag("account-delete-preview"),danger=true)
                    else if(!blocked||!a.active)YLink(word("返回","戻る"),{load(toggle)},Modifier.testTag("account-operation-back"))
                }
            }
        }
    }
}

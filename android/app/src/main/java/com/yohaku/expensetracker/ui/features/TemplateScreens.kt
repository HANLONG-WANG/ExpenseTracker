package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun FixedPaymentFields(d:EntryDraft,onChange:(EntryDraft)->Unit) {
    YSelect(word("付款方式","支払方法"),d.cardPaymentChoice,listOf(null to word("沿用最近一次付款方式","直近の支払方法を使用"))+
        CardPaymentChoice.entries.filter{it!=CardPaymentChoice.DEFERRED}.map{it.name as String? to cardPaymentLabel(it.name)},
        {onChange(d.clearCardPayment().copy(cardPaymentChoice=it,cardPaymentPeriods=if(it=="INSTALLMENT")d.cardPaymentPeriods else ""))},Modifier.testTag("fixed-payment-choice"))
    if(d.cardPaymentChoice=="INSTALLMENT")YField(word("分期次数","分割回数"),d.cardPaymentPeriods,{onChange(d.copy(cardPaymentPeriods=it))},Modifier.testTag("fixed-payment-periods"),numeric=true)
}

@Composable internal fun HomeTemplates(s:BookSnapshot,onUse:(EntryTemplateEntity)->Unit,onManage:()->Unit) {
    val haptics=LocalHaptics.current
    val available=s.templates.filter{s.templateIssue(it)==null}
    if(available.isEmpty())return
    ThemeSection(word("常用模板","よく使うテンプレート"),word("管理","管理"),onManage,linkTag="home-manage-templates")
    TemplateShelf {
        available.forEachIndexed{index,t->
            val meta=t.amountMinor?.let{Money(Currency.valueOf(t.currency),it).display()}?:s.categories.firstOrNull{it.id==t.categoryId}?.name.orEmpty()
            TemplateShelfItem(index,t.name,meta,com.yohaku.expensetracker.domain.category.resolveCategoryIcon(t.categoryId,s.categories),{haptics.perform(Haptic.Compose);onUse(t)},Modifier.testTag("use-template-${t.id}"))
        }
    }
}

@Composable internal fun TemplatesScreen(s:BookSnapshot,vm:AppViewModel) {
    var editing by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    val requestedEditor by vm.desktopTemplateEditor.collectAsStateWithLifecycle()
    LaunchedEffect(requestedEditor){requestedEditor?.let{editing=it;vm.desktopTemplateEditor.value=null}}
    var deleting by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    YPageHeader(pageName("templates"),info=word("在首页点一下模板，只填金额就能记好。","ホームでテンプレートを押せば、金額だけで記録できます。")){YIconButton("add",word("新建模板","テンプレートを作成"),{editing=""},Modifier.testTag("template-add"))}
    // The dragged order shows at once; the ledger follows when the row is let go.
    var order by remember(s.templates){mutableStateOf(s.templates)}
    fun settle() {
        val moves=order.map{it.id}
        if(moves!=s.templates.map{it.id})vm.execute{vm.repository.orderTemplates(s.book.id,moves)}
    }
    if(order.isEmpty())YEmpty(word("还没有模板","テンプレートはまだありません"),{editing=""},word("新建模板","テンプレートを作成"))
    else YReorderColumn(order,{it.id},{it.name},{from,to->order=order.toMutableList().apply{add(to,removeAt(from))}},{settle()},gap=if(LocalYohaku.current.id=="objects")8.dp else 0.dp,enabled=!busy) {t,handle->
        val account=s.accounts.first{it.id==t.accountId}
        YListRow(t.name,Modifier.testTag("template-${t.id}"),value=t.amountMinor?.let{Money(Currency.valueOf(t.currency),it).display()}.orEmpty(),
            note=listOfNotNull(if(t.kind==EntryKind.INCOME.name)word("收入","収入")else null,s.categories.find{it.id==t.categoryId}?.name,account.name,if(t.amountMinor==null)word("每次填金额","金額は毎回入力")else null).joinToString(" · "),
            status=s.templateIssue(t)?.let{bilingual(it)}.orEmpty(),leading={CategoryIconBadge(com.yohaku.expensetracker.domain.category.resolveCategoryIcon(t.categoryId,s.categories),CategoryBadge.SMALL)},
            trailing={handle()},openLabel=word("编辑","編集"),arrow=false,onClick={editing=t.id})
    }
    editing?.let{id->key(id){TemplateEditor(s,s.templates.firstOrNull{it.id==id},vm,{deleting=id;editing=null}){editing=null}}}
    deleting?.let{id->s.templates.find{it.id==id}}?.let{t->YSheet(word("删除「${t.name}」？","「${t.name}」を削除しますか？"),{if(!busy)deleting=null},danger=true) {
        YText(word("只删除模板，已记的账不受影响。","テンプレートだけを削除します。記録済みの内容は変わりません。"),LocalYohaku.current.type.body)
        YButton(word("删除","削除"),{vm.execute(onSuccess={vm.haptic(Haptic.Removed);deleting=null}){vm.repository.deleteTemplate(s.book.id,t.id)}},Modifier.testTag("template-delete-confirm"),primary=true,enabled=!busy,danger=true)
        YButton(word("取消","キャンセル"),{if(!busy)deleting=null})
    }}
}

@Composable internal fun SaveTemplateSheet(s:BookSnapshot,d:EntryDraft,vm:AppViewModel,onClose:()->Unit) {
    var name by rememberSaveable(d.mediaSession){mutableStateOf(d.merchant.ifBlank{s.categories.firstOrNull{it.id==d.categoryId}?.name.orEmpty()})}
    var includeAmount by rememberSaveable(d.mediaSession){mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    YSheet(word("存为模板","テンプレートに保存"),onClose) {
        YField(word("模板名称","テンプレート名"),name,{name=it},Modifier.testTag("template-name"))
        YToggle(word("保存金额","金額を保存")+(runCatching{Money.parse(d.amount,d.originalCurrency?:Currency.valueOf(s.accounts.first{it.id==d.accountId}.currency)).display()}.getOrNull()?.let{" $it"}.orEmpty()),includeAmount,{includeAmount=it},Modifier.testTag("template-include-amount"))
        YButton(word("保存","保存"),{
            vm.execute(onSuccess={vm.haptic(Haptic.Done);onClose()}){vm.repository.saveTemplate(s.book.id,s.templateInput(d,name,includeAmount))}
        },Modifier.testTag("template-save"),primary=true,enabled=!busy)
    }
}

@Composable private fun TemplateEditor(s:BookSnapshot,t:EntryTemplateEntity?,vm:AppViewModel,onDelete:()->Unit,onClose:()->Unit) {
    var name by rememberSaveable(t?.id){mutableStateOf(t?.name.orEmpty())}
    val saver=remember(vm){androidx.compose.runtime.saveable.Saver<EntryDraft,String>(
        save={vm.repository.json.encodeToString(EntryDraft.serializer(),it)},
        restore={vm.repository.json.decodeFromString<EntryDraft>(it)})}
    var d by rememberSaveable(s.book.id,t?.id,stateSaver=saver){mutableStateOf(EntryDraft(kind=t?.kind?.let{EntryKind.valueOf(it)}?:EntryKind.EXPENSE,categoryId=t?.categoryId,
        accountId=t?.accountId?:s.defaultEntryAccount(EntryKind.EXPENSE),amount=t?.amountMinor?.let{Money(Currency.valueOf(t.currency),it).decimal.toPlainString()}.orEmpty(),
        merchant=t?.merchant.orEmpty(),merchantId=t?.merchantId,merchantBaseline=t?.let{MerchantBaseline(it.merchant,it.merchantId)},note=t?.note.orEmpty(),budgetExcluded=t?.budgetExcluded?:false,cardPaymentChoice=t?.cardPaymentChoice,cardPaymentPeriods=t?.cardPaymentPeriods?.toString().orEmpty(),activityId=t?.activityId))}
    LaunchedEffect(t?.merchant,t?.merchantId,s.merchants){if(t!=null)d=d.syncMerchantFields(MerchantBaseline(t.merchant,t.merchantId),s.merchants).clearMissingMerchant(s.merchants)}
    val account=s.accounts.firstOrNull{it.id==d.accountId}
    val busy by vm.busy.collectAsStateWithLifecycle()
    YSheet(if(t==null)word("新建模板","テンプレートを作成")else word("编辑模板","テンプレートを編集"),onClose) {
        YSegments(listOf(EntryKind.EXPENSE to word("支出","支出"),EntryKind.INCOME to word("收入","収入")),d.kind,{kind->if(kind!=d.kind) {
            // What still fits stays; a category belongs to one kind, a credit card only to spending.
            val keeps=s.entryAccounts(kind).any{it.id==d.accountId}
            d=d.clearCardPayment().copy(kind=kind,budgetExcluded=false,categoryId=null,accountId=if(keeps)d.accountId else null,amount=if(keeps)d.amount else "",activityId=null)
        }},Modifier.testTag("template-kind"),"template-kind")
        YField(word("模板名称","テンプレート名"),name,{name=it},Modifier.testTag("template-name"))
        CategorySelectField(word("分类","カテゴリ"),s.categories.filter{it.kind==d.kind.name},s.categories.filter{s.categoryEnabled(it.id)&&it.kind==d.kind.name},d.categoryId,{d=d.copy(categoryId=it)},Modifier.testTag("template-category"))
        YSelect(word("账户","口座"),d.accountId,s.entryAccounts(d.kind).map{it.id as String? to it.name},{id->
            val next=s.accounts.first{it.id==id};d=d.clearCardPayment().copy(accountId=id,amount=if(next.currency!=account?.currency)""else d.amount)
        },Modifier.testTag("template-account"),columns=2)
        if(d.kind==EntryKind.EXPENSE&&account?.type==AccountType.CREDIT.name)FixedPaymentFields(d){d=it}
        YField(word("金额","金額")+" · "+(account?.currency?:s.book.currency),d.amount,{d=d.copy(amount=it)},Modifier.testTag("template-amount"),numeric=true,placeholder=word("每次记账时再填","記録するたびに入力"))
        EntryMerchantInput(s,d){d=it}
        YField(word("备注","メモ"),d.note,{d=d.copy(note=it)},Modifier.testTag("template-note"),multiline=true)
        if(d.kind==EntryKind.EXPENSE&&(s.features?.activityMode==true||d.activityId!=null))YSelect(word("所属活动","シーン"),d.activityId,
            listOf(null to word("日常","日常"))+s.availableActivities.map{it.id as String? to it.name},{d=d.copy(activityId=it)},Modifier.testTag("template-activity"))
        if(d.kind==EntryKind.EXPENSE)BudgetExcludedToggle(d.budgetExcluded){d=d.copy(budgetExcluded=it)}
        YButton(word("保存","保存"),{vm.execute(onSuccess={vm.haptic(Haptic.Done);onClose()}){vm.repository.saveTemplate(s.book.id,s.templateInput(d,name,d.amount.isNotBlank()).copy(id=t?.id))}},Modifier.testTag("template-save"),primary=true,enabled=!busy)
        if(t!=null)YLink(word("删除模板","テンプレートを削除"),onDelete,Modifier.testTag("delete-template-${t.id}"),danger=true)
    }
}


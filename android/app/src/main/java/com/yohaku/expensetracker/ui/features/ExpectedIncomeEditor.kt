package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot
import kotlinx.serialization.encodeToString

@Composable internal fun ExpectedIncomeEditor(s:BookSnapshot,old:ExpectedIncomeEntity?,arriving:Boolean,vm:AppViewModel,onClose:()->Unit,initialAccountId:String?=null) {
    FinancialDraftHost(s,FinancialDraftContext("EXPECTED",null,targetId=old?.id,mode=if(arriving)"ARRIVAL"else"PLAN"),vm,onClose){ExpectedIncomeEditorContent(s,old,arriving,vm,onClose,initialAccountId)}
}

@Composable private fun ExpectedIncomeEditorContent(s:BookSnapshot,old:ExpectedIncomeEntity?,arriving:Boolean,vm:AppViewModel,onClose:()->Unit,initialAccountId:String?=null) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val today=LocalDate.now(vm.repository.clock).toString()
    var name by financialField("name"){old?.name.orEmpty()}
    var accountId by financialField("accountId"){old?.accountId?:initialAccountId?:s.accounts.firstOrNull{it.active&&!AccountType.valueOf(it.type).debt}?.id}
    var currencyCode by financialField("currencyCode"){old?.currency?:s.accounts.firstOrNull{it.id==initialAccountId}?.currency?:s.book.currency}
    var amount by financialField("amount"){old?.let{Money(Currency.valueOf(it.currency),it.amountMinor).decimal.toPlainString()}.orEmpty()}
    var accountAmount by financialField("accountAmount"){old?.accountMinor?.let{n->Money(Currency.valueOf(s.accounts.first{it.id==old.accountId}.currency),n).decimal.toPlainString()}.orEmpty()}
    var estimateJson by financialField("estimateJson"){old?.accountEstimateJson}
    var date by financialField("date"){old?.date?:today}
    var actualAmount by financialField("actualAmount"){old?.accountMinor?.let{n->Money(Currency.valueOf(s.accounts.first{it.id==old.accountId}.currency),n).decimal.toPlainString()}.orEmpty()}
    var actualDate by financialField("actualDate"){today}
    var baseAmount by financialField("baseAmount"){""}
    var category by financialField<String?>("category"){null}
    var existingId by financialField<String?>("existingId"){null}
    var existingMode by financialField("existingMode"){false}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    var receipt by remember{mutableStateOf<ExpectedIncomeArrivalReview?>(null)}
    var creatingCategory by remember{mutableStateOf(false)}
    var refreshed by remember{mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val formScroll=rememberScrollState();val previewScroll=rememberScrollState()
    val account=s.accounts.firstOrNull{it.id==accountId}
    val r=receipt
    val t=LocalYohaku.current
    LaunchedEffect(r){if(r!=null)previewScroll.scrollTo(0)}
    val targets=remember{FormTargets()}
    fun missing(value:String,unit:String)=(value.minorOrNull(Currency.valueOf(unit))?:0)<=0
    val gaps=buildList {
        if(!arriving) {
            if(name.isBlank())add(FormGap("name",word("名称","名前")))
            if(missing(amount,currencyCode))add(FormGap("amount",word("金额","金額")))
            if(account==null)add(FormGap("account",word("到账账户","入金口座")))
        }else if(existingMode) {
            if(existingId==null)add(FormGap("existing",word("已有收入记录","既存の収入記録")))
        }else {
            if(missing(actualAmount,account!!.currency))add(FormGap("actual",word("实际到账金额","実入金額")))
            if(account.currency!=s.book.currency&&missing(baseAmount,s.book.currency))add(FormGap("base",word("实际本位币金额","実際の基準通貨額")))
            if(category==null)add(FormGap("category",word("收入分类","収入カテゴリ")))
        }
    }
    YSheet(if(arriving)word("确认到账","入金を確認")else if(old==null)word("添加预计收入","収入予定を追加")else word("修改预计收入","収入予定を修正"),{if(r!=null)receipt=null else onClose()},scrollState=if(r!=null)previewScroll else formScroll,
        action={if(r==null)FinancialDraftMenu()}) {
        if(refreshed)FinanceRefreshed()
        if(r!=null) {
            val settlement=r.entry?.change?.settlement?:s.settlements.first{it.eventId==r.event.id}
            val target=s.accounts.first{it.id==r.income.accountId}
            YText(r.income.name,t.type.section)
            RecordFacts(listOf(word("到账","入金") to Money(Currency.valueOf(target.currency),settlement.accountMinor).display(),word("到账日","入金日") to settlement.settlementDate,word("到账账户","入金口座") to target.name))
            if(r.entry==null)YText(word("关联已有收入，不再次增加余额。","既存の収入に関連付け、残高を重複加算しません。"),t.type.body)
            r.entry?.impacts?.forEach{EntryImpactPreview(r.before,r.event,it,today.take(7))}
            SheetDock{YActionRow {
                YButton(word("返回修改","修正に戻る"),{receipt=null},Modifier.testTag("expected-back"),enabled=!busy)
                YButton(word("确认到账","入金を確定"),{var saved=false
                    vm.execute(onSuccess={if(saved)onClose()else{receipt=null;refreshed=true}}){saved=commitFinancialDraft(draftSession){vm.repository.commitExpectedIncomeArrival(r)}!=null}
                },Modifier.testTag("expected-confirm"),primary=true,enabled=!busy)
            }}
        }else if(!arriving) {
            FinancialDraftNotice()
            YField(word("名称","名前"),name,{name=it},targets.at("name"))
            Row(targets.at("amount"),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                YField(word("金额","金額"),amount,{amount=it;if(estimateJson!=null)accountAmount="";estimateJson=null},Modifier.weight(1f),numeric=true)
                Box(Modifier.weight(.6f)){YSelect(word("币种","通貨"),currencyCode,Currency.supported.map{it.name to it.name},{currencyCode=it;accountAmount="";estimateJson=null})}
            }
            YDateFields(listOf(YDateField("date",word("预计到账日","入金予定日"),date,upcoming=true)),owner,{owner=it},{_,v->date=v},group="expected")
            YSelect(word("到账账户","入金口座"),accountId,listOf(null to word("请选择","選択してください"))+s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to (it.name+" · "+it.currency)},{accountId=it;accountAmount="";estimateJson=null},targets.at("account"),columns=2)
            if(account!=null&&account.currency!=currencyCode) {
                YField(word("折合到账账户","入金口座での金額")+" · "+account.currency,accountAmount,{accountAmount=it;estimateJson=null},numeric=true,placeholder=word("未知","不明"))
                fun apply(q:ReferenceRateSnapshot){accountAmount=q.convert(Money.parse(amount,Currency.valueOf(currencyCode))).decimal.toPlainString();estimateJson=vm.repository.json.encodeToString(listOf(q))}
                val from=Currency.valueOf(currencyCode);val to=Currency.valueOf(account.currency)
                val reference=rememberReferenceRate(vm.referenceRates,from,to,today,amount+"/"+accountAmount){q->
                    if(old==null&&accountAmount.isBlank()&&runCatching{Money.parse(amount,q.base).minor>0}.getOrDefault(false))apply(q)}
                val used=estimateJson?.let{vm.repository.json.decodeFromString<List<ReferenceRateSnapshot>>(it).single()}
                ReferenceRateRow(reference,from,to,used?.let{"参考 1 ${it.base.name} = ${it.rate} ${it.quote.name} · ${rateDay(it.date)}"},onUse={apply(it)})
            }
            // Saving a plan moves no money, so there is nothing to preview; the commit still rejects a changed basis.
            SheetDock{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){FormGapHint(gaps,targets);YButton(word("保存","保存"),{var saved=false
                vm.execute(onSuccess={if(saved)onClose()else refreshed=true}) {
                    val value=vm.repository.previewExpectedIncome(s.book.id,ExpectedIncomeInput(name,Money.parse(amount,Currency.valueOf(currencyCode)),date,requireNotNull(accountId),account?.takeIf{it.currency!=currencyCode&&accountAmount.isNotBlank()}?.let{Money.parse(accountAmount,Currency.valueOf(it.currency))},old?.id,estimateJson?.let{vm.repository.json.decodeFromString<List<ReferenceRateSnapshot>>(it).single()}))
                    saved=commitFinancialDraft(draftSession){vm.repository.commitExpectedIncome(value)}!=null
                }
            },Modifier.fillMaxWidth().testTag("expected-save"),primary=true,enabled=!busy&&gaps.isEmpty())}}
        }else {
            FinancialDraftNotice()
            YText(old!!.name,t.type.section)
            YToggle(word("这笔收入已经记过","この収入は記録済み"),existingMode,{existingMode=it},Modifier.testTag("expected-link-existing"))
            if(existingMode) {
                val candidates=s.visibleEvents.filter{it.kind==EntryKind.INCOME.name&&it.accountId==old.accountId&&!it.historicalIncluded&&it.date<=today&&s.settlements.any{p->p.eventId==it.id&&p.confirmed&&p.settlementDate<=today}&&s.expectedIncomes.none{p->p.id!=old.id&&p.eventId==it.id}}
                YSelect(word("已有收入记录","既存の収入記録"),existingId,listOf(null to word("请选择","選択してください"))+candidates.map{it.id as String? to (it.date+" · "+s.accountMoney(it).display()+" · "+it.note)},{existingId=it},targets.at("existing").testTag("expected-existing"))
            }else {
                YText(account!!.name+" · "+account.currency,t.type.body)
                YField(word("实际到账金额","実入金額")+" · "+account.currency,actualAmount,{actualAmount=it},targets.at("actual"),numeric=true)
                if(account.currency!=s.book.currency)YField(word("实际本位币金额","実際の基準通貨額")+" · "+s.book.currency,baseAmount,{baseAmount=it},targets.at("base"),numeric=true)
                YDateFields(listOf(YDateField("actualDate",word("实际到账日","実入金日"),actualDate)),owner,{owner=it},{_,v->actualDate=v},group="actual")
                YSelect(word("收入分类","収入カテゴリ"),category,listOf(null to word("请选择","選択してください"))+s.categories.filter{s.categoryEnabled(it.id)&&it.kind==EntryKind.INCOME.name}.map{it.id as String? to s.path(it.id)},{category=it},targets.at("category"))
                YLink(word("新建收入分类","収入カテゴリを追加"),{creatingCategory=true},Modifier.testTag("expected-new-category"))
            }
            SheetDock{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){FormGapHint(gaps,targets);YButton(word("下一步","次へ"),{vm.execute{receipt=vm.repository.previewExpectedIncomeArrival(s.book.id,old.id,if(existingMode)null else s.expectedIncomeReceiptDraft(old,actualDate).copy(categoryId=category,amount=actualAmount,baseAmount=baseAmount),if(existingMode)existingId else null)}},Modifier.fillMaxWidth().testTag("expected-arrival-preview"),primary=true,enabled=!busy&&gaps.isEmpty())}}
        }
    }
    if(creatingCategory)CategoryEditor(s,EntryKind.INCOME,null,null,vm,{creatingCategory=false},onUse={category=it;creatingCategory=false})
}

/** Cancelling is a second, deliberate step wherever it is offered. */
@Composable internal fun CancelExpectedIncome(vm:AppViewModel,income:ExpectedIncomeEntity,onClose:()->Unit,onCancelled:()->Unit=onClose) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    YSheet(word("取消预计收入","収入予定を取消"),onClose,danger=true) {
        YText(income.name+" · "+Money(Currency.valueOf(income.currency),income.amountMinor).display(),LocalYohaku.current.type.section)
        YText(word("取消后不再计入预测，余额不变。","取り消すと予測に含まれません。残高は変わりません。"),LocalYohaku.current.type.body)
        YButton(word("取消这笔预计收入","この収入予定を取り消す"),{vm.execute(onSuccess=onCancelled){vm.repository.cancelExpectedIncome(income.bookId,income.id);vm.haptic(Haptic.Removed)}},Modifier.testTag("expected-cancel-confirm"),primary=true,danger=true,enabled=!busy)
    }
}

/** One planned income opened from a payment list. */
@Composable internal fun ExpectedIncomeActions(s:BookSnapshot,vm:AppViewModel,income:ExpectedIncomeEntity,onClose:()->Unit,onArrive:()->Unit,onEdit:()->Unit,onRecord:(EventEntity)->Unit) {
    var cancelling by rememberSaveable(income.id){mutableStateOf(false)}
    if(cancelling){CancelExpectedIncome(vm,income,{cancelling=false},{cancelling=false;onClose()});return}
    val actual=s.expectedIncomeArrival(income)
    val editable=s.canEditExpectedIncome(income)
    YSheet(income.name,onClose,action={if(editable&&income.status=="PENDING")
        YMenuButton(word("更多操作","その他の操作"),listOf(YMenuItem(word("取消这笔预计收入","この収入予定を取り消す"),"outlook-income-cancel",danger=true){cancelling=true}),Modifier.testTag("outlook-income-menu"))}) {
        RecordFacts(listOf(word("预计金额","予定金額") to Money(Currency.valueOf(income.currency),income.amountMinor).display(),word("预计到账日","入金予定日") to income.date,word("到账账户","入金口座") to s.accounts.first{it.id==income.accountId}.name))
        when {
            actual!=null->YButton(word("查看实际收入","実収入を見る"),{onRecord(actual)})
            editable->YActionRow {
                YButton(word("修改","修正"),onEdit,Modifier.testTag("outlook-income-edit"))
                YButton(word("已到账","入金済み"),onArrive,Modifier.testTag("outlook-income-arrive"),primary=true)
            }
            else->YStatusTag(word("已取消","取消済み"))
        }
    }
}

@Composable internal fun ExpectedIncomeSection(s:BookSnapshot,vm:AppViewModel,onRecord:(EventEntity)->Unit) {
    var editor by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var resumed by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var arriving by rememberSaveable(s.book.id){mutableStateOf(false)}
    var cancellation by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var showHistory by rememberSaveable(s.book.id){mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val t=LocalYohaku.current
    val (open,ended)=s.expectedIncomes.sortedBy{it.date}.partition{s.canEditExpectedIncome(it)}
    @Composable fun row(income:ExpectedIncomeEntity) {
        val actual=s.expectedIncomeArrival(income);val review=s.expectedIncomeNeedsReview(income)
        Panel(Modifier.testTag("expected-item-${income.id}")) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    YText(income.name,t.type.body)
                    YText(income.date.drop(5).replace('-','/')+" · "+s.accounts.first{it.id==income.accountId}.name,t.type.label,color=t.muted)
                }
                YText(Money(Currency.valueOf(income.currency),income.amountMinor).display(),t.type.section,number=true)
                if(actual==null&&s.canEditExpectedIncome(income))YMenuButton(word("更多操作","その他の操作"),listOfNotNull(
                    YMenuItem(word("修改","修正"),"expected-edit-${income.id}",enabled=!busy){editor=income.id;arriving=false},
                    if(income.status=="PENDING")YMenuItem(word("取消这笔预计收入","この収入予定を取り消す"),"expected-cancel-${income.id}",danger=true,enabled=!busy){cancellation=income.id}else null),Modifier.testTag("expected-menu-${income.id}"))
            }
            when {
                actual!=null->YLink(word("查看实际收入","実収入を見る"),{onRecord(actual)},arrow=true)
                s.canEditExpectedIncome(income)->{
                    if(review)YText(word("实际收入已删除或改变，请核对。","実収入が削除・変更されています。確認してください。"),t.type.label,color=t.warm)
                    YButton(word("已到账","入金済み"),{editor=income.id;arriving=true},Modifier.testTag("expected-arrive-${income.id}"),enabled=!busy,inline=true)
                }
                else->YStatusTag(word("已取消","取消済み"))
            }
        }
    }
    ThemeSection(word("预计收入","収入予定"),"＋ "+word("添加","追加"),{editor="";arriving=false},linkTag="expected-add",info=word("还没到账的钱，只在“算上预计收入”时进入预测。","まだ入金されていないお金です。「収入予定を含める」ときだけ予測に入ります。"))
    FinancialDraftList(s,null,vm,{resumed=vm.repository.json.encodeToString(it)})
    if(open.isEmpty())YEmpty(word("还没有预计收入","収入予定はありません"),inline=true)
    open.forEach{row(it)}
    if(ended.isNotEmpty())YDisclosure(word("已结束","終了分"),showHistory,{showHistory=!showHistory},summary=ended.size.toString(),toggleTag="expected-history"){ended.forEach{row(it)}}
    editor?.let{id->ExpectedIncomeEditor(s,s.expectedIncomes.firstOrNull{it.id==id},arriving,vm,{editor=null})}
    resumed?.let{encoded->
        val context=vm.repository.json.decodeFromString<FinancialDraftContext>(encoded)
        val old=s.expectedIncomes.firstOrNull{it.id==context.targetId}
        if(context.targetId==null||old!=null&&s.canEditExpectedIncome(old))ExpectedIncomeEditor(s,old,context.mode=="ARRIVAL",vm,{resumed=null})
        else YSheet(word("原资料待核对","元の情報を要確認"),{resumed=null}) {UnavailableDraft(vm,s.book.id,context){resumed=null}}
    }
    cancellation?.let{id->s.expectedIncomes.firstOrNull{it.id==id}?.let{CancelExpectedIncome(vm,it,{cancellation=null})}}
}

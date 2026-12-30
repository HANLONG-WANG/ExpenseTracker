package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.db.ReceiptItemDocumentEntity
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.accountMoney
import com.yohaku.expensetracker.data.repository.netExpense
import com.yohaku.expensetracker.data.repository.accountEventPostings
import com.yohaku.expensetracker.data.repository.ledgerSearch
import com.yohaku.expensetracker.data.repository.receiptProductNames
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.domain.category.*
import java.time.LocalDate
import java.time.YearMonth

@Composable internal fun EventRow(s:BookSnapshot,e:EventEntity,onClick:()->Unit,accountId:String?=null,showDate:Boolean=true,last:Boolean=false,matchedProducts:List<String> = emptyList(),activityExpense:Boolean=false) {
    val t=LocalYohaku.current
    val kind=EntryKind.valueOf(e.kind)
    val settlement=s.settlementByEvent[e.id]
    val transfer=s.transferByEvent[e.id]
    val displaySide=accountId?.let{s.accountEventPostings(e,it)}.orEmpty()
    val payment=if(kind==EntryKind.REPAYMENT && displaySide.isNotEmpty())s.repayments.find{it.eventId==e.id}else null
    val paymentLabel=payment?.let{p->
        val bank=s.accounts.first{it.id==e.accountId}
        val debt=s.accounts.first{it.id==p.debtAccountId}
        if(accountId==bank.id)word("银行支出 · 还 ${debt.name}","口座から出金・${debt.name}へ返済")
        else if(debt.type=="CREDIT")word("卡欠款减少 · 来自 ${bank.name}","カード債務の減少・${bank.name}から")
        else word("借款减少 · 来自 ${bank.name}","借入残高の減少・${bank.name}から")
    }
    val displayDate=s.transactionRowDate(e,accountId)
    // In an account history the page already names this account. A filtered ledger still groups rows by day.
    val accountHistory=accountId!=null&&showDate
    val category=s.path(e.categoryId)
    val categoryTitle=accountHistory&&e.merchant.isBlank()&&category.isNotBlank()&&kind in listOf(EntryKind.EXPENSE,EntryKind.INCOME)
    val accountDelta=displaySide.takeIf{it.isNotEmpty()}?.sumOf{it.deltaMinor}
    // Activity totals follow the purchase day in the book currency. Account history shows actual postings.
    val money=when {
        activityExpense->Money(Currency.valueOf(s.book.currency),s.netExpense(e))
        accountDelta!=null->Money(Currency.valueOf(displaySide.first().currency),if(accountDelta<0)Math.negateExact(accountDelta)else accountDelta)
        else->s.accountMoney(e)
    }
    val showOriginal=if(activityExpense)e.currency!=s.book.currency else settlement!=null&&settlement.accountCurrency!=e.currency
    val journal=t.id=="journal";val objects=t.id=="objects"
    val categoryIcon=e.categoryId?.takeIf{kind==EntryKind.EXPENSE||kind==EntryKind.INCOME}?.let{resolveCategoryIcon(it,s.categories)}
    val rowShape=RoundedCornerShape(13.dp)
    val frame=if(objects)Modifier.background(t.surface,rowShape).padding(horizontal=11.dp,vertical=13.dp)
        else Modifier.padding(vertical=if(activityExpense&&journal)11.dp else if(accountHistory)14.dp else if(journal)17.dp else 20.dp)
    Column(Modifier.fillMaxWidth().testTag("event-"+e.id).clickable(role=Role.Button,onClick=onClick)) {
        Row(Modifier.fillMaxWidth().then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(objects)10.dp else 12.dp)) {
            val shape=if(journal)RoundedCornerShape(3.dp,5.dp,1.dp,4.dp) else RoundedCornerShape(9.dp)
            Box(Modifier.size(if(journal)30.dp else if(objects)32.dp else 24.dp,if(journal)33.dp else if(objects)32.dp else 30.dp)
                .rotate(if(journal||objects)-4f else 0f).then(if(journal)Modifier.border(1.dp,Color(0xffbdb8a3),shape) else if(objects)Modifier.background(categoryIcon?.let{categoryIconTint(it).first}?:Color(0xfff0e0bf),shape) else Modifier),contentAlignment=Alignment.Center){
                    if(categoryIcon!=null)CategoryGlyph(categoryIcon,Modifier.size(18.dp).rotate(if(objects)4f else 0f),if(objects)categoryIconTint(categoryIcon).second else if(journal)t.accent else t.ink,1.5f)
                    else YIcon(if(kind==EntryKind.EXPENSE)"bag" else "wallet",Modifier.size(18.dp).rotate(if(objects)4f else 0f),if(objects)Color(0xffa8804a) else t.muted)
                }
            Column(Modifier.weight(1f)) {
                val route=transfer?.let{tr->s.accounts.find{it.id==e.accountId}?.name.orEmpty()+" → "+s.accounts.find{it.id==tr.toAccountId}?.name.orEmpty()}
                val title=if(categoryTitle)category else paymentLabel?:e.merchant.ifBlank{route?:entryKindName(kind)}
                val date=if(showDate)(if(displayDate.take(4)==LocalDate.now().year.toString())displayDate.takeLast(5)else displayDate).replace('-','.')else null
                val detail=if(kind==EntryKind.EXPENSE)category else entryKindName(kind)
                YText(if(activityExpense)word("我付 · ","自分払い · ")+title else title,if(journal)15 else if(objects)12 else 13,balanced=paymentLabel!=null,weight=if(objects)androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal,lineHeightMultiplier=if(journal)22f/15 else if(objects)17f/12 else 19f/13,cssLineBox=true)
                YText(listOfNotNull(date,detail.takeUnless{accountHistory&&(categoryTitle||it==title)}).joinToString(" · "),if(journal)12 else 11,Modifier.padding(top=5.dp),color=t.muted,lineHeightMultiplier=1.4f,cssLineBox=true)
                if(transfer!=null)YText(when{transfer.fromConfirmed&&transfer.toConfirmed->word("两端已确认","両側確認済");transfer.fromConfirmed->word("在途","送金中");transfer.toConfirmed->word("转出待确认","出金確認待ち");else->word("计划","予定")},if(journal)12 else 11,color=t.warm)
                else if(settlement?.confirmed==false)YText(if(kind==EntryKind.REFUND)word("待到账","未入金")else word("换算待确认","換算未確定"),if(journal)12 else 11,color=t.warm)
                else if(kind==EntryKind.REFUND&&settlement?.confirmed==true)YText(word("已到账","入金済"),if(journal)12 else 11,color=t.accent)
                if(activityExpense&&s.confirmedRefunds[e.id].orEmpty().isNotEmpty()) {
                    val original=Money(Currency.valueOf(e.currency),e.amountMinor).display()
                    val returned=Money(money.currency,e.baseMinor-money.minor).display()
                    YText(word("原价 $original · 已退 $returned","元の金額 $original · 返金済み $returned"),if(journal)12 else 11,color=t.accent)
                } else if(showOriginal)YText(Money(Currency.valueOf(e.currency),e.amountMinor).display(),if(journal)12 else 11,color=t.muted)
                if(matchedProducts.isNotEmpty())ReceiptProductHint(matchedProducts,Modifier.padding(top=if(objects)6.dp else 5.dp).testTag("event-products-"+e.id))
            }
            Column(Modifier.widthIn(max=170.dp),horizontalAlignment=Alignment.End) {
                // Card purchases increase debt and refunds reduce it, but rows show the transaction direction.
                val sign=when {
                    activityExpense&&money.minor==0L->""
                    activityExpense&&money.minor<0L->"+"
                    kind==EntryKind.EXPENSE->"−"
                    kind==EntryKind.REFUND->"+"
                    payment!=null->""
                    accountDelta!=null->if(accountDelta>=0)"+" else "−"
                    kind==EntryKind.TRANSFER->""
                    kind==EntryKind.REPAYMENT->"−"
                    else->"+"
                }
                val magnitude=if(activityExpense&&money.minor<0L)money.copy(minor=Math.negateExact(money.minor)) else money
                YText(sign+magnitude.display(),if(objects)19 else 23,number=true,weight=if(objects)androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal,letterSpacing=if(journal)-1f else if(objects)-.6f else 0f,lineHeightMultiplier=if(journal)34f/23 else if(objects)27f/19 else 26f/23,cssLineBox=true)
                val accountLabel=when {
                    !accountHistory->s.accounts.find{it.id==(accountId?:e.accountId)}?.name
                    transfer!=null&&e.merchant.isNotBlank()->s.accounts.find{it.id==if(accountId==e.accountId)transfer.toAccountId else e.accountId}?.name
                    else->null
                }
                if(accountLabel!=null)YText(accountLabel,if(journal&&activityExpense)14 else if(journal)12 else 11,Modifier.padding(top=5.dp),color=if(activityExpense&&journal)t.ink else t.muted,lineHeightMultiplier=1.4f,cssLineBox=true)
            }
        }
        // Magazine hairlines sit between rows only.
        if(!objects&&!(last&&t.id=="magazine"))Box(Modifier.fillMaxWidth().height(1.dp).background(if(journal)Color(0xffd9d1bd) else t.line))
    }
}

/** Says which receipt products a search hit, so rows found only through their receipt explain themselves. */
@Composable private fun ReceiptProductHint(products:List<String>,modifier:Modifier) {
    val t=LocalYohaku.current
    val names=products.take(2).joinToString(word("、","・"))+if(products.size>2)word(" 等${products.size}件"," ほか${products.size-2}件")else ""
    when(t.id) {
        "journal"->Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            CategoryGlyph("receipt",Modifier.size(12.dp),t.accent,1.5f)
            YText(names,12,Modifier.weight(1f,fill=false),color=t.accent,lineHeightMultiplier=1.4f,cssLineBox=true)
        }
        "objects"->Row(modifier.background(Color(0xfff2e6d0),RoundedCornerShape(50)).padding(horizontal=8.dp,vertical=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            CategoryGlyph("receipt",Modifier.size(10.dp),Color(0xffa8804a),1.6f)
            YText(names,11,Modifier.weight(1f,fill=false),color=Color(0xffa8804a),weight=androidx.compose.ui.text.font.FontWeight.Medium,lineHeightMultiplier=1.4f,cssLineBox=true)
        }
        else->Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            CategoryGlyph("receipt",Modifier.size(12.dp),t.muted,1.4f)
            YText(names,11,Modifier.weight(1f,fill=false),color=t.muted,lineHeightMultiplier=1.4f,cssLineBox=true)
        }
    }
}

@Composable internal fun LedgerScreen(s:BookSnapshot,onSelect:(EventEntity)->Unit,onStart:()->Unit,onStartOn:(String)->Unit,today:LocalDate,modifier:Modifier=Modifier,head:@Composable ()->Unit={},receiptItems:List<ReceiptItemDocumentEntity> = emptyList()) {
    val t=LocalYohaku.current
    var calendar by rememberSaveable(s.book.id){mutableStateOf(false)}
    var type by rememberSaveable(s.book.id){mutableStateOf("ALL")}
    var query by rememberSaveable(s.book.id){mutableStateOf("")}
    var filtersOpen by rememberSaveable(s.book.id){mutableStateOf(false)}
    var account by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var category by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var period by rememberSaveable(s.book.id){mutableStateOf("ALL")}
    var from by rememberSaveable(s.book.id){mutableStateOf(YearMonth.from(today).atDay(1).toString())}
    var to by rememberSaveable(s.book.id){mutableStateOf(today.toString())}
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    val categories=category?.let{id->setOf(id)+s.categories.filter{it.parentId==id}.map{it.id}}
    // The calendar keeps account and category filters; it only counts spending, so type, date range and search do not apply.
    val scoped=remember(s,calendar,account,categories){if(!calendar)emptyList() else s.visibleEvents.filter{e->(account==null||e.accountId==account||s.storedPostingsByEvent[e.id].orEmpty().any{it.accountId==account})&&(categories==null||e.categoryId in categories)}}
    val products=remember(s.receipts,receiptItems){s.receiptProductNames(receiptItems)}
    val matches=remember(s,calendar,type,query,account,categories,period,from,to,products,today){if(calendar)emptyMap() else s.visibleEvents.mapNotNull{e->
        val sides=account?.let{id->s.storedPostingsByEvent[e.id].orEmpty().filter{it.accountId==id}}
        val date=s.transactionRowDate(e,account)
        val kept=(type=="ALL"||e.kind==type)&&(account==null||e.accountId==account||!sides.isNullOrEmpty())&&(categories==null||e.categoryId in categories)&&
            (period=="ALL"||period=="MONTH"&&date.take(7)==YearMonth.from(today).toString()||period=="CUSTOM"&&date in from..to)
        if(kept)s.ledgerSearch(e,query,sides,products[e.id].orEmpty())?.let{e to it}else null
    }.toMap()}
    val entries=remember(matches){matches.keys.toList()}
    val rows=rememberTransactionRows(s,entries,account,byDay=true)
    val productHits=remember(matches){matches.mapNotNull{(e,m)->m.products.takeIf{it.isNotEmpty()}?.let{e.id to it}}.toMap()}
    fun clearPeriod(){period="ALL";from=YearMonth.from(today).atDay(1).toString();to=today.toString();dateOwner=null}
    fun clearFilters(){account=null;category=null;clearPeriod()}
    LazyPage(head,s.book.id,modifier,top={
        val accounts=listOf(null to word("全部账户","すべての口座"))+s.accounts.map{it.id as String? to it.name}
        val categoryOptions=listOf(null to word("全部分类","すべてのカテゴリ"))+s.categories.map{it.id as String? to s.path(it.id)}
        val chips=listOfNotNull(
            account?.let{id->LedgerFilter("account",s.accounts.firstOrNull{it.id==id}?.name.orEmpty()){account=null}},
            category?.let{id->LedgerFilter("category",s.path(id)){category=null}},
            if(calendar||period=="ALL")null else LedgerFilter("period",if(period=="MONTH")word("本月","今月")else "$from – $to",{clearPeriod()}))
        val filterButton=@Composable{LedgerFilterButton(chips.size,filtersOpen){filtersOpen=!filtersOpen}}
        // The objects switch fills its tray. Compact layouts also keep the filter beside the title.
        val inHeader=t.id=="objects"||LocalConfiguration.current.screenWidthDp<=360||LocalDensity.current.fontScale>1.15f
        YPageHeader(pageName("ledger"),action=if(inHeader)filterButton else null)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)){LedgerViewTabs(calendar){calendar=it;dateOwner=null}}
            if(!inHeader)filterButton()
        }
        if(!calendar) {
            LedgerTypeChips(type){type=it}
            YSearch(word("搜索商户、备注、金额或商品","お店・メモ・金額・商品で検索"),query,{query=it})
        }
        if(chips.isNotEmpty())LedgerFilterChips(chips,if(calendar)null else ({clearFilters()}))
        if(filtersOpen)Column(Modifier.fillMaxWidth().testTag("ledger-filter-panel"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            YSelect(word("账户","口座"),account,accounts,{account=it},columns=2)
            YSelect(word("分类","カテゴリ"),category,categoryOptions,{category=it})
            if(!calendar) {
                YSelect(word("日期范围","日付範囲"),period,listOf("ALL" to word("全部日期","すべての日付"),"MONTH" to word("本月","今月"),"CUSTOM" to word("自定义区间","期間を指定")),{period=it;dateOwner=null})
                if(period=="CUSTOM"){
                    YDateFields(listOf(YDateField("from",word("开始日期","開始日"),from),YDateField("to",word("结束日期","終了日"),to)),dateOwner,{dateOwner=it},{i,value->if(i=="from")from=value else to=value})
                    if(from>to)YText(word("结束日期不能早于开始日期","終了日は開始日以降にしてください"),12,color=t.danger)
                }
            }
        }
        if(calendar)LedgerCalendar(s,scoped,category,account==null,today,onSelect,onStartOn)
    }){
        if(!calendar)transactionItems(s,rows,onSelect,{
            if(s.visibleEvents.isEmpty())YEmpty(word("还没有记录","記録はまだありません"),onStart,word("记一笔","記録する"))
            else YEmpty(word("没有符合筛选的记录","条件に合う記録はありません"),{type="ALL";query="";clearFilters()},word("清除筛选","絞り込みを解除"))
        },accountId=account,gapBefore=true,matchedProducts=productHits)
    }
}

/** Same original transaction-list structure on home, ledger and account detail; long lists use [transactionItems]. */
@Composable internal fun TransactionList(s:BookSnapshot,entries:List<EventEntity>,onSelect:(EventEntity)->Unit,emptyContent:(@Composable ()->Unit)?=null,accountId:String?=null,byDay:Boolean=false){
    val t=LocalYohaku.current
    val list=rememberTransactionRows(s,entries,accountId,byDay)
    Column(Modifier.fillMaxWidth().testTag("transaction-list"),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 0.dp)) {
        // Day headers carry their own rule; an empty list keeps the original opening rule.
        if(t.id!="objects"&&(!byDay||entries.isEmpty()))Box(Modifier.fillMaxWidth().height(1.dp).background(if(t.id=="magazine")t.ink else t.line))
        if(byDay)list.days.forEach{(day,events)->
            LedgerDayHeader(day,Money(Currency.valueOf(s.book.currency),list.spent[day]?:0L))
            events.forEach{EventRow(s,it,{onSelect(it)},accountId,showDate=false,last=it===events.last())}
        }
        else list.rows.forEach{EventRow(s,it,{onSelect(it)},accountId,last=it===list.rows.last())}
        if(entries.isEmpty())emptyContent?.invoke()
    }
}

/** Day divider for long lists: date with weekday on the left, that day's net spending on the right. */
@Composable internal fun LedgerDayHeader(day:String,spent:Money) {
    val t=LocalYohaku.current
    val date=LocalDate.parse(day)
    val weekday=if(LocalLanguage.current=="ja")"月火水木金土日"[date.dayOfWeek.value-1].toString() else "周"+"一二三四五六日"[date.dayOfWeek.value-1]
    // Only another year needs its year; the current year stays compact.
    val label=(if(date.year!=LocalDate.now().year)date.year.toString()+"年" else "")+date.monthValue.toString()+word("月","月")+date.dayOfMonth+word("日","日")+" · "+weekday
    val frame=when(t.id){
        "objects"->Modifier.padding(top=8.dp,bottom=2.dp,start=4.dp,end=4.dp)
        "journal"->Modifier.padding(top=18.dp,bottom=4.dp)
        else->Modifier.drawBehind{drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(top=22.dp,bottom=8.dp)
    }
    Row(Modifier.fillMaxWidth().testTag("ledger-day-$day").then(frame),verticalAlignment=Alignment.CenterVertically) {
        YText(label,if(t.id=="journal")13 else 12,Modifier.weight(1f),color=if(t.id=="journal")t.warm else t.ink,letterSpacing=if(t.id=="magazine").5f else 0f)
        if(spent.minor>0)YText(word("支出 ","支出 ")+spent.display(),if(t.id=="journal")12 else 11,number=true,color=t.muted)
    }
}

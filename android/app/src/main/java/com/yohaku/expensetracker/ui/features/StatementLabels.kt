package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.Composable
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.db.FinancialBillEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.reconcile.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import java.time.YearMonth

/** "11 月期"; the year only when it is not this one. */
@Composable internal fun billMonthName(month:String):String {
    val value=YearMonth.parse(month)
    val year=if(value.year==LocalDate.now().year)"" else word("${value.year} 年 ","${value.year}年")
    return year+word("${value.monthValue} 月期","${value.monthValue}月期")
}

@Composable internal fun rowRef(file:StatementFile,row:StatementRow):String {
    val location=row.locations?.firstOrNull{it.page!=null&&it.line!=null}
    if(location!=null)return word("p.${location.page} 第 ${location.line} 行","p.${location.page} ${location.line}行目")
    val n=file.rows.indexOfFirst{it.row_id==row.row_id}+1
    return word("第 $n 行","$n 行目")
}

@Composable private fun factDate(basis:String,date:String)=
    (if(basis=="posted_date")word("入账 ","計上 ") else word("消费 ","利用 "))+md(date)

@Composable internal fun rowFacts(file:StatementFile,row:StatementRow,separator:String=" · ")=
    listOf(rowRef(file,row),row.summary,factDate(file.date_basis,row.date),receiptCurrencyText(row.settlement.amount,row.settlement.currency)).joinToString(separator)

@Composable internal fun ReconcilePosting.displayMerchant(s:BookSnapshot)=merchant.ifBlank{
    s.path(s.visibleById[eventId]?.categoryId).ifBlank{kind?.let{eventHintLabel(it)}?:word("账本记录","帳簿記録")}
}

@Composable internal fun postingFacts(file:StatementFile,post:ReconcilePosting,s:BookSnapshot,separator:String=" · ")=
    listOf(post.displayMerchant(s),factDate(file.date_basis,file.postingDate(post)),receiptCurrencyText(post.amount.toPlainString(),post.currency)).joinToString(separator)

// The persisted fact contains dates and amounts, but no merchant. Resolve only its label by event ID.
@Composable internal fun postingFacts(file:StatementFile,post:ReviewedPostingFact,s:BookSnapshot,targetName:String?=null,separator:String=" · "):String {
    val event=s.visibleById[post.eventId]
    val label=targetName?:event?.merchant?.takeIf{it.isNotBlank()}?:event?.let{s.path(it.categoryId).ifBlank{eventHintLabel(it.kind.lowercase())}}?:word("原记录已删除","元の記録は削除済み")
    return listOf(label,factDate(file.date_basis,if(file.date_basis=="posted_date")post.postedDate else post.occurredDate),
        receiptCurrencyText(post.amount,post.currency)).joinToString(separator)
}

@Composable internal fun batchTitle(name:String,file:StatementFile)=name+" · "+md(file.from)+"–"+md(file.to)

@Composable internal fun periodDisplayName(closing:String?,payment:String?,month:String):String{
    if(payment.isNullOrBlank())return month
    val day=md(payment)
    return (closing?.let{md(it)+word(" 结账 · "," 締め・")}.orEmpty())+word("$day 扣款","$day 引落")
}

/** The original's own amount, else the one filled in by hand and marked as such. */
@Composable internal fun componentAmount(part:StatementComponent,link:StatementComponentLink?):String=
    part.amount?.let{receiptCurrencyText(it.amount,it.currency)}?:link?.suppliedAmount?.let{receiptCurrencyText(it.amount,it.currency)+word("（手填）","（手入力）")}?:word("金额未知","金額不明")

/** A bill as the picker lists it and as the confirmation repeats it. */
@Composable internal fun componentBill(bill:FinancialBillEntity,currency:Currency)=
    md(bill.date)+word(" 扣款 · 第 ${bill.number} 期 · "," 引落・第 ${bill.number} 回・")+Money(currency,bill.totalMinor).display()

/** Without [link] only what the original itself says. */
@Composable internal fun componentFacts(file:StatementFile,index:Int,link:StatementComponentLink?=null):String{
    val part=file.componentEvidence()[index]
    val row=file.rows.firstOrNull{it.row_id==part.row_id}
    if(row!=null)return rowFacts(file,row)
    val page=part.locations?.firstNotNullOfOrNull{it.page}
    return listOfNotNull(componentLabel(part.kind),part.original_date?.let(::md)?:part.original_period,
        componentAmount(part,link),
        listOfNotNull(page?.let{"p.$it"},"#${index+1}").joinToString(" ")).joinToString(" · ")
}

@Composable internal fun bankBalanceTitle(name:String,date:String)=name+" · "+word("截至 ${md(date)} 的预计余额","${md(date)} 時点の見込み残高")

package com.yohaku.expensetracker.domain.reminders

import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import java.time.LocalDate

/** Notification wording. What it is about comes first, because a collapsed notification cuts the end. */
class ReminderText(private val item:ReminderItem,private val ja:Boolean) {
    private val amount=when {
        item.amountMinor!=null->Money(Currency.valueOf(item.currency),item.amountMinor).display()
        ja->"金額未定"
        else->"金额未定"
    }
    private val day=LocalDate.parse(item.date).let{"${it.monthValue}/${it.dayOfMonth}"}
    /** Without a date: "Saison 还款", "房租". */
    val subject=when(item.kind) {
        "REPAYMENT"->"${item.account} "+if(ja)"返済"else"还款"
        "DEADLINE"->"${item.account} "+if(ja)"支払方法の変更締切"else"还款方式变更截止"
        "FUNDS"->"${item.account} "+if(ja)"残高不足"else"余额不足"
        else->item.title
    }
    private val dated=item.kind !in setOf("BUDGET","MONTHLY_REVIEW")
    val title=if(dated)"$day $subject"else subject
    val body=when(item.kind) {
        "MONTHLY_REVIEW"->""
        "BUDGET","FUNDS"->when {
            item.kind=="BUDGET"->if(ja)if(item.estimated)"超過見込み "else"超過 "else if(item.estimated)"预计超出 "else"已超出 "
            else->if(ja)if(item.estimated)"不足見込み "else"不足 "else if(item.estimated)"预计差 "else"还差 "
        }+amount
        else->listOf((if(item.estimated)if(ja)"見込み "else"预计 "else"")+amount,if(item.kind=="RECURRING")item.account else item.title).filter{it.isNotEmpty()}.joinToString(" · ")
    }
    val amountText=if(item.kind=="MONTHLY_REVIEW")""else(if(item.estimated)"≈ "else"")+amount
    /** One line among several. */
    val line=listOf(title,amountText).filter{it.isNotEmpty()}.joinToString(" ")
}

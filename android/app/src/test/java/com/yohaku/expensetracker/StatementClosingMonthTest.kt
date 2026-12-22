package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.FinancialRuleEntity
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.closingMonth
import com.yohaku.expensetracker.data.repository.componentMonth
import com.yohaku.expensetracker.data.repository.statedClosingMonth
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class StatementClosingMonthTest {
    private val file=FileProtocols.statement(File("../../docs/formats/examples/statement.valid.json").readText())
    private fun rules(day:Int=4,offset:Int=1,mode:FinanceMode=FinanceMode.SINGLE):List<FinancialRuleEntity> {
        val rule=FinancialRuleVersion("rule","b",file.account_id,mode,"2026-01-01","Asia/Tokyo",BillingRule(10,true,offset,day,null,true,true))
        return listOf(FinancialRuleEntity(file.book_id,rule.id,file.account_id,mode.name,1,rule.effectiveFrom,Json.encodeToString(rule),0))
    }

    @Test fun printedPaymentMonthDoesNotOverrideClosingFacts() {
        // Saison prints "2027-01" (its payment month) for the period closing on 12/10.
        val saison=file.copy(to="2026-12-10",statement_info=StatementInfo(original_period="2027-01",payment_date="2027-01-04"))
        assertEquals("2026-12",saison.closingMonth(rules()))
        assertEquals("2026-11",saison.copy(statement_info=saison.statement_info!!.copy(closing_date="2026-11-30")).closingMonth(rules()))
        // A debit moved from 1/31 into February still belongs to the January payment.
        val shifted=saison.copy(statement_info=StatementInfo(payment_date="2027-02-01"))
        assertEquals("2026-12",shifted.closingMonth(rules(day=31)))
        assertEquals("2027-01",saison.closingMonth(emptyList()))
    }

    @Test fun anyUsableCardRuleDatesTheOriginalAndAPrintedLabelIsNoProof() {
        val original=file.copy(to="2026-12-10",statement_info=StatementInfo(original_period="2027-01",payment_date="2027-01-04"))
        assertEquals("2026-12",original.statedClosingMonth(rules(mode=FinanceMode.INSTALLMENT)))
        // An unfinished rule may hold an impossible payday.
        assertNull(original.statedClosingMonth(rules(day=0)))
        assertEquals("2027-01",original.closingMonth(rules(day=0)))
        // The platform may debit a few days after the predicted business day.
        val late=original.copy(statement_info=StatementInfo(payment_date="2027-01-05"))
        assertEquals("2026-11",late.statedClosingMonth(rules(day=31)))
        // A component uses its document's own labelling.
        val component=StatementComponent("installment",original_period="2026-11")
        assertEquals("2026-10",original.componentMonth(component,rules()))
        assertEquals("2026-11",original.componentMonth(component,emptyList()))
    }
}

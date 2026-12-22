package com.yohaku.expensetracker.data.db

import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

const val BILLING_BASE = "BILLING_BASE"

fun List<FinancialRuleEntity>.billingBase(accountId:String,date:String) =
    filter { it.mode == BILLING_BASE && it.accountId == accountId && it.effectiveFrom <= date }
        .maxWithOrNull(compareBy<FinancialRuleEntity>{it.effectiveFrom}.thenBy{it.version})

fun FinancialRuleEntity.definition() = Json.decodeFromString<FinancialRuleVersion>(json)

internal fun List<FinancialRuleEntity>.resolvedModeRules():List<FinancialRuleEntity> {
    val bases = filter { it.mode == BILLING_BASE }.associateBy { it.id }
    if (bases.isEmpty()) return this
    return filter { it.mode != BILLING_BASE }.map { row ->
        val rule = row.definition()
        val id = rule.billingBaseId ?: return@map row
        val base = bases.getValue(id)
        check(base.accountId == row.accountId && base.bookId == row.bookId)
        row.copy(json = Json.encodeToString(rule.copy(billing = requireNotNull(base.definition().billing).withExceptions(rule.billing))))
    }
}

/** Mode rules with inherited billing resolved, plus the bases that cards without a mode rule still rely on. */
internal fun List<FinancialRuleEntity>.withBillingBases():List<FinancialRuleEntity> =
    resolvedModeRules().filter{it.mode!=BILLING_BASE}+filter{it.mode==BILLING_BASE}

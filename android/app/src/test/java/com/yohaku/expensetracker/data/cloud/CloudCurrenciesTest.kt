package com.yohaku.expensetracker.data.cloud

import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.reminders.RiskNotificationPolicy
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class CloudCurrenciesTest {
    @Test fun oldDeskChecksAmountsNotWordsAndNewDeskKeepsPrecision(){
        val old=JsonObject(emptyMap()).declaredCurrencies()
        val current=Json.parseToJsonElement("""{"currencies":["THB","VND","JPY"]}""").jsonObject.declaredCurrencies()
        Json.parseToJsonElement("""{"name":"VND","currency":"JPY"}""").requireCurrencies(old)
        for(payload in listOf("""{"accounts":[{"currency":"VND"}]}""","""{"records":[{"original":{"currency":"JPY"},"settlement":{"currency":"THB"}}]}""","""{"allocations":[{"creditedCurrency":"VND"}]}""")){
            val value=Json.parseToJsonElement(payload)
            assertThrows(IllegalArgumentException::class.java){value.requireCurrencies(old)}
            value.requireCurrencies(current)
        }
        assertEquals(1245L,Money.parse("12.45",Currency.THB).minor)
        assertEquals(1245L,Money.parse("1245",Currency.VND).minor)
        assertThrows(ArithmeticException::class.java){Money.parse("0.01",Currency.VND)}
        assertTrue(RiskNotificationPolicy.significantIncrease(100,5000,5000,"THB"))
    }

    @Test fun monthlyScopeChecksEveryBusinessFileAndFreezesAtFirstSend(){
        val task=CloudTaskEntity("local","book","general","月评",null,null,"https://example.test","key",
            """{"context":{"currencies":[],"currency":"JPY"}}""",createdAt=1,updatedAt=1,purpose="monthly-review")
        val original=JsonObject(emptyMap())
        val current=Json.parseToJsonElement("""{"general":{"currencies":["JPY","THB"]}}""").jsonObject
        val file=java.io.File.createTempFile("review",".json")
        try{
            val summary=CloudTransferEntity("local",0,"yohaku-monthly-review-v1.json",file.path,0,"","application/json")
            val schema=summary.copy(position=1,name="yohaku-command-plan-v1.schema.json")
            file.writeText("""{"book":{"currency":"JPY"},"note":"THB"}""")
            val frozen=task.negotiateCurrencies(original,listOf(summary))
            assertEquals(legacyCurrencies,frozen.currencyScope())
            file.writeText("""{"accounts":[{"currency":"THB"}]}""")
            assertThrows(IllegalArgumentException::class.java){frozen.negotiateCurrencies(current,listOf(summary))}
            assertEquals(setOf("JPY","THB"),task.negotiateCurrencies(current,listOf(summary)).currencyScope())
            assertEquals(frozen,task.negotiateCurrencies(original,listOf(schema)))
            val receipt=summary.copy(name="receipt.zip",manifestJson="""{"account_currency":"THB"}""")
            assertThrows(IllegalArgumentException::class.java){task.copy(type="receipt").negotiateCurrencies(original,listOf(receipt))}
        }finally{file.delete()}
    }
}

package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.reconcile.*
import com.yohaku.expensetracker.data.db.StatementDecisionEntity
import com.yohaku.expensetracker.data.repository.singleBillEvidence
import com.yohaku.expensetracker.data.repository.statementFingerprint
import com.yohaku.expensetracker.data.repository.statementImportPreview
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class FileProtocolsTest {
    private fun sample(name: String) = File("../../docs/formats/examples/$name.json").readText()
    @Test fun formalExamplesDecodeAndKeepUnknownOptionalFieldsCompatible() {
        val statement = FileProtocols.statement(sample("statement.valid").replace("\"version\": 1", "\"version\": 1, \"future_optional\": {\"value\": true}"))
        assertEquals(2, statement.rows.size)
        assertEquals("06481d058cfc017a038cd433b9ab3a646b229a0d28b83485ff4d307cd5314ab5", statementFingerprint(statement))
        val bundle = FileProtocols.receiptBundle(sample("receipt-bundle.valid"))
        val items = FileProtocols.receiptItems(sample("receipt-items.valid"))
        assertEquals(bundle.bundle_id, items.bundle_id)
        assertEquals(bundle.records.single().images.single().image_id, items.records.single().image_ids.single())
    }
    @Test fun supplementUpdatesTargetAndRetainsOnlyUnchangedReviewedRows() {
        val original = sample("statement.valid")
        val file = FileProtocols.statement(original)
        val saved = listOf(statementImportPreview(file, original, emptyList()).batch(1))
        val updated = original.replace("スーパー", "訂正")
        val anotherId = "00000000-0000-4000-8000-000000000099"
        val other = updated.replace(file.file_id, anotherId)
        val local = statementImportPreview(FileProtocols.statement(updated), updated, saved)
        val targeted = statementImportPreview(FileProtocols.statement(other), other, saved, targetBatchId=file.file_id)
        val decisions = file.rows.map { StatementDecisionEntity(file.book_id,file.file_id,it.row_id,"posting","{}","",1) }
        for (preview in listOf(local, targeted)) {
            assertNull(preview.duplicateBatchId)
            assertTrue(preview.overlappingBatchIds.isEmpty())
            val after = preview.projectedBatches(saved, 2)
            val batch = after.single()
            assertEquals(file.file_id, batch.id)
            assertEquals(file.file_id, FileProtocols.statement(batch.originalJson).file_id)
            assertEquals("訂正", FileProtocols.statement(batch.originalJson).rows.first().summary)
            assertEquals(listOf(decisions.last()), decisions.filterNot(preview::invalidates))
            assertEquals(batch.id, statementImportPreview(preview.file, preview.originalJson, after).duplicateBatchId)
        }
        val independent = statementImportPreview(FileProtocols.statement(other), other, saved)
        assertNull(independent.replacedFile)
        assertEquals(listOf(file.file_id), independent.overlappingBatchIds)
        assertEquals(listOf(file.file_id, anotherId), independent.projectedBatches(saved, 2).map { it.id })
    }
    @Test fun invalidStatementReportsSemanticPathsTogetherAndRejectsWrongVersion() {
        val error = assertThrows(FileValidationException::class.java) { FileProtocols.statement(sample("statement.invalid")) }
        assertTrue(error.problems.any { it.path == "$.rows[0].settlement.amount" })
        assertTrue(error.problems.any { it.path == "$.rows.row_id" })
        assertTrue(error.problems.any { it.path == "$.rows[1].date" })
        val version = assertThrows(FileValidationException::class.java) { FileProtocols.statement(sample("statement.valid").replace("\"version\": 1", "\"version\": 2")) }
        assertEquals("$.version", version.problems.single().path)
    }
    @Test fun receiptImageReferencesAndUnknownAmountsAreNotInvented() {
        val error = assertThrows(FileValidationException::class.java) { FileProtocols.receiptItems(sample("receipt-items.invalid")) }
        assertTrue(error.problems.any { it.path == "$.records[0].items[0].image_ids" })
        val unknown = FileProtocols.receiptItems(sample("receipt-items.valid").replace("\"line_amount\": \"1200\"", "\"line_amount\": null"))
        assertNull(unknown.records.single().items.single().line_amount)
    }
    @Test fun monetaryPrecisionRangeAndDateBasisAreStrict() {
        val source = sample("statement.valid")
        listOf(source.replace("\"1200\"", "\"9223372036854775808\""),
            source.replace("\"1200\"", "1200"), source.replace("\"2026-10-05\"", "\"2026-02-30\""),
            source.replace("\"posted_date\": \"2026-10-05\"", "\"posted_date\": \"2026-10-06\"")
        ).forEach { invalid -> assertThrows(FileValidationException::class.java) { FileProtocols.statement(invalid) } }
    }
    @Test fun periodEvidenceAndLegacyTasksReadOnlyTheirDeclaredOutput() {
        val sources = setOf("00000000-0000-4000-8000-000000000081", "00000000-0000-4000-8000-000000000082")
        val tasks = FileProtocols.json.parseToJsonElement(sample("statement-tasks")).jsonObject
        fun task(key: String) = FileProtocols.StatementTask.fromContext(tasks.getValue(key).jsonObject.getValue("context").jsonObject, sources)
        val current = task("current")
        val old = task("legacy")
        assertEquals(STATEMENT_EVIDENCE_PROFILE, current.outputProfile)
        assertNull(old.outputProfile)
        assertEquals(2, FileProtocols.statement(sample("statement.valid"), old).rows.size)
        val text = sample("statement.period")
        val file = FileProtocols.statement(text, current)
        assertEquals("-300", file.rows.single().balance_after!!.amount)
        assertEquals("2026-08", file.statement_info!!.components!![1].original_period)
        assertEquals("unspecified", file.statement_info.status)
        assertFalse(file.singleBillEvidence())
        val single=file.statement_info.copy(scope="single_installment",status="confirmed")
        assertTrue(file.copy(statement_info=single).singleBillEvidence())
        assertFalse(file.copy(statement_info=single.copy(amount_basis="remaining")).singleBillEvidence())
        assertFalse(file.copy(statement_info=single.copy(status="provisional")).singleBillEvidence())
        assertFalse(file.copy(statement_info=single.copy(scope=null)).singleBillEvidence())
        assertFalse(file.copy(statement_info=single.copy(principal=FileMoney("JPY","9999"))).singleBillEvidence())
        val partial = FileProtocols.statement(sample("statement.partial"), current)
        assertFalse(partial.complete)
        assertEquals(false, partial.statement_info!!.components_complete)
        assertEquals("provisional", partial.statement_info.status)
        val error = assertThrows(FileValidationException::class.java) { FileProtocols.statement(text, old) }
        assertTrue(error.message!!.contains("重建"))
        val bareHeader = sample("statement.valid").replace("\"rows\":", "\"statement_info\": {\"total\":{\"currency\":\"JPY\",\"amount\":\"1200\"}}, \"rows\":")
        assertThrows(FileValidationException::class.java) { FileProtocols.statement(bareHeader, old) }
        assertThrows(FileValidationException::class.java) { FileProtocols.statement(text, current.copy(sourceFileIds = emptySet())) }
    }
    @Test fun balancesUseSignedMinorUnitsAndComponentsReferToRealRows() {
        val text = sample("statement.period")
        fun balance(value: String) = text.replace("\"-300\"", "\"$value\"")
        FileProtocols.statement(balance("-9223372036854775808"))
        listOf(balance("-0"), balance("1.00"), balance("-9223372036854775809"),
            text.replace("\"1200\"", "\"-1200\""),
            text.replace("\"page\": 1", "\"page\": \"1\""),
            text.replace("\"components_complete\": true", "\"components_complete\": \"true\""),
            text.replaceFirst("00000000-0000-4000-8000-000000000004", "00000000-0000-4000-8000-000000000099")
        ).forEach { bad -> assertThrows(FileValidationException::class.java) { FileProtocols.statement(bad) } }
    }
    private fun posting(file: StatementFile, id: String, amount: String = "1200", date: String = "2026-10-05") =
        ReconcilePosting(file.book_id, file.account_id, id, "event-$id", "JPY", BigDecimal(amount), "out", date, "2026-10-04")
    @Test fun ambiguousSameDayAmountsRemainCandidatesAndRespectOccupiedPostings() {
        val file = FileProtocols.statement(sample("statement.valid"))
        val postings = listOf(posting(file, "a"), posting(file, "b"), posting(file, "c"))
        val result = matchStatement(file, postings, setOf("a"))
        assertTrue(result.exact.isEmpty())
        assertEquals(listOf(listOf("b","c"),listOf("b","c")),result.differences.map{it.candidatePostingIds})
        val one = matchStatement(file, postings.take(1))
        assertTrue(one.exact.isEmpty())
        assertEquals(listOf(listOf("a"),listOf("a")),one.differences.map{it.candidatePostingIds})
    }
    @Test fun fourDaysRanksWithoutDroppingDistantCandidatesAndCardFactsPreventAutomaticLinks() {
        val file=FileProtocols.statement(sample("statement.valid"))
        val row=file.rows.first()
        val near=posting(file,"b",date="2026-10-09")
        val far=posting(file,"a",date="2026-09-20")
        val other=posting(file,"z","1100")
        assertEquals(listOf("b","z","a"),file.rankedCandidates(row,listOf(other,far,near)).map{it.postingId})
        val card=posting(file,"card").copy(credit=true,paymentMethod="single",billingMonth="2026-10")
        val byMode=row.copy(payment=StatementPayment("installment",installment_count=3))
        val result=matchStatement(file.copy(rows=listOf(byMode)),listOf(card))
        assertTrue(result.exact.isEmpty())
        assertEquals(listOf("card"),result.differences.single().candidatePostingIds)
        // The original decides the period: a purchase the issuer listed in a later cycle still matches exactly.
        val later=file.copy(rows=listOf(row),statement_info=StatementInfo(original_period="2026-11"))
        assertEquals(listOf("card"),matchStatement(later,listOf(card),billingMonth="2026-11").exact.map{it.postingId})
    }
    @Test fun cardCoverageFollowsBillingMonthNotPurchaseDate() {
        val file=FileProtocols.statement(sample("statement.valid"))
        val inPeriod=posting(file,"in","500",date="2026-10-08").copy(credit=true,billingMonth="2026-10")
        val carried=inPeriod.copy(postingId="carried",billingMonth="2026-11")
        // Carried here from an earlier cycle, so its date is outside the file. An uncarried one belongs to another file of the cycle.
        val late=inPeriod.copy(postingId="late",postedDate="2026-09-20",occurredDate="2026-09-20",carried=true)
        val otherFile=late.copy(postingId="other-file",carried=false)
        val result=matchStatement(file,listOf(inPeriod,carried,late,otherFile),billingMonth="2026-10")
        assertEquals(listOf("in","late"),result.ledgerOnly.sorted())
        assertEquals(listOf("carried","other-file"),result.uncovered.sorted())
    }

    @Test fun exactMatchesTakePriorityAndDifferencesNeverBecomeExact() {
        val file = FileProtocols.statement(sample("statement.valid"))
        val rows = file.rows.mapIndexed { i, row -> if (i == 0) row.copy(date = "2026-10-06", posted_date = "2026-10-06") else row }
        val result = matchStatement(file.copy(rows = rows), listOf(posting(file, "a"), posting(file, "b", "1300", "2026-10-06")))
        assertEquals(file.rows[1].row_id, result.exact.single().rowId)
        assertEquals(listOf("b"), result.differences.single().candidatePostingIds)
    }
    @Test fun coverageRequiresCompleteCleanFileAndNeverLeaksToTransferOtherSide() {
        val file = FileProtocols.statement(sample("statement.valid"))
        val local = posting(file, "local", "500",date="2026-10-08")
        val other = local.copy(accountId = "other-account", postingId = "other")
        val outside = local.copy(postingId = "outside", postedDate = "2026-11-01")
        val result = matchStatement(file, listOf(local, other, outside))
        assertEquals(listOf("local"), result.ledgerOnly)
        assertEquals(listOf("outside"), result.uncovered)
        for (partial in listOf(file.copy(complete = false), file.copy(issues = listOf("缺页")))) {
            val r = matchStatement(partial, listOf(local, other))
            assertTrue(r.ledgerOnly.isEmpty())
            assertEquals(listOf("local"), r.uncovered)
        }
        val wrongDate = matchStatement(file.copy(date_basis = "occurred_date"), listOf(posting(file, "a")))
        assertTrue(wrongDate.exact.isEmpty())
        assertTrue(wrongDate.differences.isNotEmpty())
    }
}

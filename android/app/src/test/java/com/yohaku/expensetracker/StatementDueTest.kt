package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class StatementDueTest {
    private fun id()=UUID.randomUUID().toString()
    private fun d(s:String)=LocalDate.parse(s)
    private val book=BookEntity(id(),"test","JPY","2026-09-01")
    private val bank=AccountEntity(book.id,id(),"bank","BANK","JPY",0,"2026-09-10")
    private val card=AccountEntity(book.id,id(),"card","CREDIT","JPY",0,"2026-09-20")
    private val cash=AccountEntity(book.id,id(),"cash","CASH","JPY",0,"2026-01-01")
    private val closing15=FinancialRuleEntity(book.id,"r1",card.id,"SINGLE",1,"2026-01-01",Json.encodeToString(
        FinancialRuleVersion("r1",book.id,card.id,FinanceMode.SINGLE,"2026-01-01","Asia/Tokyo",billing=BillingRule(15,true,1,27,bank.id))),0)
    private fun snapshot(accounts:List<AccountEntity> =listOf(bank,card,cash),rules:List<FinancialRuleEntity> =listOf(closing15))=
        BookSnapshot(book,accounts,emptyList(),emptyList(),emptyList(),null,cardRules=rules)
    private fun file(account:AccountEntity,from:String,to:String,complete:Boolean=true)=StatementFile(
        "yohaku.statement",1,id(),book.id,account.id,"JPY",from,to,"posted_date",complete,"test",emptyList(),emptyList())
    private fun evidence(s:BookSnapshot,files:List<StatementFile> =emptyList(),history:List<StatementNoActivityEntity> =emptyList()):StatementEvidence {
        val batches=files.map{StatementBatchEntity(book.id,it.file_id,it.account_id,it.file_id,FileProtocols.json.encodeToString(it),0L)}
        val reviews=s.reviewStatements(batches,emptyList())
        return StatementEvidence(s,reviews,null,history,s.compareBalances(reviews,emptyList()))
    }
    private fun due(today:String,s:BookSnapshot=snapshot(),files:List<StatementFile> =emptyList(),skips:List<StatementReviewSkipEntity> =emptyList())=
        evidence(s,files).homeStatementPeriods(d(today),skips).map{p->"${s.accounts.single{it.id==p.accountId}.name} ${p.start}..${p.end}"}

    private fun task(s:BookSnapshot,from:String,to:String):List<Pair<CloudTaskView,StatementTaskLocation>> {
        val request=StatementRequestTarget(book.id,bank.id,"",from=from,to=to)
        val remote=CloudTask(id(),"statement","needs_info",1,emptyList(),emptyList(),emptyList())
        val entity=CloudTaskEntity(id(),book.id,"statement","明細",bank.id,null,"https://example.test",id(),
            """{"context":{"statement_target":${Json.encodeToString(request)}}}""",remoteJson=Json.encodeToString(remote),createdAt=1,updatedAt=1)
        return listOf(cloudTaskView(entity,emptyList(),emptyList(),emptyList())).statementLocations(s)
    }

    @Test fun cloudNeedsInfoNeverOverridesLocalCoverage() {
        val s=snapshot(listOf(bank))
        val from="2026-11-01";val to="2026-11-30"
        val locations=task(s,from,to)
        fun period(vararg originals:StatementFile)=evidence(s,originals.toList()).statementPeriods(d("2026-12-11"),emptyList(),null,null,locations).first()
        val full=file(bank,from,to)
        val complete=period(full)
        assertEquals(StatementPeriodStatus.COMPLETE,complete.status)
        assertTrue(complete.originalsCoverWhole)
        assertEquals(locations.single().first,complete.cloudTask)
        assertEquals(StatementPeriodStatus.MISSING,period().status)
        assertEquals(StatementPeriodStatus.PENDING,period(full.copy(rows=listOf(StatementRow(id(),from,"out",FileMoney("JPY","100"),"店")))).status)
    }

    @Test fun openPeriodsAreListedButNotDue() {
        val s=snapshot(listOf(bank))
        val e=evidence(s)
        val periods=e.statementPeriods(d("2026-12-11"),emptyList(),null,null,task(s,"2026-12-01","2026-12-31"))
        val current=periods.first()
        assertTrue(current.started);assertFalse(current.ended);assertFalse(current.closed);assertFalse(current.unfinished)
        assertFalse(current in e.homeStatementPeriods(periods))
        fun november(today:String)=e.statementPeriods(d(today),emptyList(),bank.id,"2026-11-30").first()
        assertTrue(november("2026-12-01").ended);assertFalse(november("2026-12-01").closed)
        val closed=november("2026-12-02")
        assertTrue(closed.closed && closed.unfinished)
        assertTrue(closed in e.homeStatementPeriods(listOf(closed)))
    }

    @Test fun uncheckedRequiresNoSourceAndNoDeclarationHistory() {
        val s=snapshot(listOf(bank))
        val today=d("2026-12-11")
        assertTrue(evidence(s).statementPeriods(today,emptyList()).first().unchecked)
        val day="2026-11-10"
        val event=EventEntity(book.id,id(),"EXPENSE",bank.id,null,100,"JPY",100,day,"","")
        val post=PostingEntity(book.id,id(),event.id,bank.id,-100,"JPY",day)
        val old=StatementNoActivityEntity(book.id,bank.id,day,day,1)
        val period=evidence(s.copy(events=listOf(event),postings=listOf(post),storedPostings=listOf(post)),history=listOf(old)).statementPeriods(today,emptyList()).first()
        assertFalse(period.history.single().valid);assertFalse(period.unchecked)
        assertEquals(StatementPeriodStatus.MISSING,period.status)
    }

    @Test fun openingComparisonRequiresCompletePurchasesAndOneOpeningBill(){
        val day="2026-10-27"
        val plan=FinancialPlanEntity(book.id,id(),card.id,"秋","SINGLE","OPENING",null,"JPY",500,true,0)
        val bill=FinancialBillEntity(book.id,id(),plan.id,1,bank.id,null,null,null,null,null,null,day,500,0,500,0)
        val graph=FinancialGraph(book,emptyList(),listOf(plan),listOf(bill),emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),emptyList())
        val row=StatementRow(id(),"2026-09-21","out",FileMoney("JPY","650"),"書店",occurred_date="2026-09-17")
        val info=StatementInfo(payment_date=day,scope="whole_period",status="confirmed",components_complete=true,
            components=listOf(StatementComponent("purchase",row.settlement,row.row_id)))
        val source=file(card,row.date,row.date).copy(rows=listOf(row),statement_info=info)
        fun check(f:StatementFile,g:FinancialGraph=graph)=openingCheck(card,evidence(snapshot(),listOf(f)).reviews.single(),g,day)
        assertEquals(650L,check(source).expected)
        assertNull(check(source.copy(complete=false)).expected)
        assertNull(check(source,graph.copy(bills=listOf(bill,bill.copy(id=id())))).bill)
    }

    @Test fun rowsMissingFromTheLedgerAreCountedOncePerAccountAndOnlyWhileRemindersAskForThem() {
        val today=d("2026-11-02")
        fun row(day:String,minor:Int,name:String)=StatementRow(id(),day,"out",FileMoney("JPY","$minor"),name)
        val missing=row("2026-10-09",650,"薬局");val candidate=row("2026-10-08",520,"喫茶")
        val purchase=EventEntity(book.id,id(),"EXPENSE",bank.id,null,500,"JPY",500,"2026-10-08","喫茶","")
        val post=PostingEntity(book.id,id(),purchase.id,bank.id,-500,"JPY",purchase.date)
        val s=snapshot(listOf(bank)).copy(events=listOf(purchase),postings=listOf(post),storedPostings=listOf(post))
        fun rows(e:StatementEvidence,skips:List<StatementReviewSkipEntity> =emptyList())=e.unrecordedRows(e.homeStatementPeriods(today,skips))
        val first=file(bank,"2026-10-01","2026-10-31").copy(rows=listOf(missing,candidate))
        val overlap=file(bank,"2026-10-05","2026-10-31").copy(rows=listOf(missing.copy(row_id=id())))
        val found=rows(evidence(s,listOf(first,overlap))).single()
        assertEquals(bank.id,found.period.accountId);assertEquals(d("2026-10-31"),found.period.end);assertEquals(1,found.count)
        // A row with a possible record is a match to decide; one before the opening day belongs to the opening amount.
        assertTrue(rows(evidence(s,listOf(first.copy(rows=listOf(candidate))))).isEmpty())
        assertTrue(rows(evidence(s,listOf(file(bank,"2026-09-01","2026-09-30").copy(rows=listOf(row("2026-09-05",300,"書店")))))).isEmpty())
        assertTrue(rows(evidence(s,listOf(first)),listOf(StatementReviewSkipEntity(book.id,bank.id,"2026-10-31",0))).isEmpty())
        assertTrue(rows(evidence(s.copy(accounts=listOf(bank.copy(statementReminderEnabled=false))),listOf(first))).isEmpty())
        val ignored=StatementBatchEntity(book.id,first.file_id,bank.id,first.file_id,FileProtocols.json.encodeToString(first),0L,
            StatementLinks(ignoredRows=setOf(missing.row_id)).stored())
        assertTrue(rows(StatementEvidence(s,s.reviewStatements(listOf(ignored),emptyList()),null,emptyList())).isEmpty())
    }

    @Test fun periodDifferenceNamesWhatEachSideLacks() {
        val purchases=listOf(Triple("駅前書店","2026-10-02",300L),Triple("文具","2026-10-05",400L),Triple("喫茶","2026-10-08",500L)).map{(name,day,minor)->
            EventEntity(book.id,id(),"EXPENSE",card.id,null,minor,"JPY",minor,day,name,"")}
        val s=snapshot().let{it.copy(events=purchases,postings=purchases.map{e->PostingEntity(book.id,id(),e.id,card.id,e.amountMinor,"JPY",e.date)})}
        fun row(name:String,day:String,minor:Int)=StatementRow(id(),day,"out",FileMoney("JPY","$minor"),name)
        val source=file(card,"2026-10-01","2026-10-15").copy(rows=listOf(row("駅前書店","2026-10-02",300),row("喫茶","2026-10-08",520),row("薬局","2026-10-09",650)))
        val f=FinancialGraph(book,emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),emptyList())
        val result=s.periodDifference(f,evidence(s,listOf(source)).reviews.single(),"2026-11-27",1470,1200)
        assertEquals(listOf("薬局" to 650L),result.originalOnly.map{it.name to it.minor})
        assertEquals(listOf("文具" to -400L),result.ledgerOnly.map{it.name to it.minor})
        assertEquals(listOf("喫茶" to 20L),result.changed.map{it.name to it.minor})
        assertEquals(0L,result.unexplainedMinor)
        assertEquals(30L,s.periodDifference(f,evidence(s,listOf(source)).reviews.single(),"2026-11-27",1500,1200).unexplainedMinor)
    }

    @Test fun paymentMonthAndPeriodTotalCannotConfirmAnIndividualPurchase() {
        val amount=FileMoney("JPY","5330")
        val row=StatementRow(id(),"2026-10-17","out",amount,"ロピア",payment=StatementPayment("single"))
        val info=StatementInfo(original_period="2026-12",payment_date="2026-12-10",total=FileMoney("JPY","10660"),
            scope="whole_period",status="confirmed")
        val source=file(card,row.date,"2026-11-07").copy(rows=listOf(row),statement_info=info)
        assertNull(CountedStatement(source,emptySet()).singlePurchaseBill(row,card,row.date).input)
        val stated=row.copy(current_share=amount)
        assertEquals(5330L,CountedStatement(source,emptySet()).singlePurchaseBill(stated,card,stated.date).input?.totalMinor)
        assertNull(CountedStatement(source.copy(statement_info=info.copy(status="unspecified")),emptySet()).singlePurchaseBill(stated,card,row.date).input)
        assertNull(CountedStatement(source,emptySet()).singlePurchaseBill(stated,card.copy(openingMinor=5330,openingDate="2026-10-28"),row.date).input)
    }

    @Test fun allEligiblePeriodsAppearAfterTheDelay() {
        assertEquals(listOf("bank 2026-10-01..2026-10-31","card 2026-09-20..2026-10-15","bank 2026-09-10..2026-09-30"),due("2026-11-02"))
        assertEquals(listOf("card 2026-09-20..2026-10-15","bank 2026-09-10..2026-09-30"),due("2026-11-01"))
        assertTrue(due("2026-10-01").isEmpty())
    }

    @Test fun closingDayOutsideCurrentBillEndsTheDayBeforeAndMissingRuleUsesMonths() {
        val excluded=closing15.copy(json=closing15.json.replace("\"closingDayInCurrentBill\":true","\"closingDayInCurrentBill\":false"))
        assertEquals(listOf("card 2026-10-15..2026-11-14","card 2026-09-20..2026-10-14"),due("2026-11-16",snapshot(listOf(card),listOf(excluded))))
        assertEquals(listOf("card 2026-10-01..2026-10-31","card 2026-09-20..2026-09-30"),due("2026-11-13",snapshot(listOf(card),emptyList())))
    }

    @Test fun gapsKeepTheirOwnSourceOnlyWhereUnambiguous() {
        val first=file(bank,"2026-10-01","2026-10-12",complete=false)
        val second=file(bank,"2026-10-09","2026-10-20",complete=false)
        val period=evidence(snapshot(listOf(bank)),listOf(first,second)).statementPeriods(d("2026-11-03"),emptyList()).first()
        assertEquals(listOf(
            StatementGap(d("2026-10-01"),d("2026-10-08"),StatementGapReason.PARTIAL,first.file_id),
            StatementGap(d("2026-10-09"),d("2026-10-12"),StatementGapReason.PARTIAL),
            StatementGap(d("2026-10-13"),d("2026-10-20"),StatementGapReason.PARTIAL,second.file_id),
            StatementGap(d("2026-10-21"),d("2026-10-31"),StatementGapReason.NO_FILE)),period.gaps)
    }

    @Test fun onlyFullyCoveredOrSkippedPeriodsDisappearFromReminders() {
        val s=snapshot(listOf(bank))
        val october=file(bank,"2026-10-01","2026-10-31")
        val skip=StatementReviewSkipEntity(book.id,bank.id,"2026-09-30",1)
        assertEquals(listOf("bank 2026-09-10..2026-09-30"),due("2026-11-13",s,listOf(october)))
        assertTrue(due("2026-11-13",s,listOf(october),listOf(skip)).isEmpty())
        val muted=snapshot(listOf(bank.copy(statementReminderEnabled=false)))
        assertTrue(due("2026-11-13",muted).isEmpty())
        val coverage=listOf(file(bank,"2026-09-16","2026-10-05"),file(bank,"2026-09-01","2026-09-15"))
        val periods=evidence(muted,coverage).statementPeriods(d("2026-11-13"),listOf(skip))
        assertEquals(listOf(StatementPeriodStatus.MISSING,StatementPeriodStatus.SKIPPED),periods.map{it.status})
        assertEquals(d("2026-10-06"),periods.first().gaps.single().from)
    }

    @Test fun noActivityCoversGapUntilAnUnconfirmedBankPostingAppears() {
        val day="2026-11-01"
        val s=snapshot(listOf(bank.copy(openingDate=day)))
        val declaration=StatementNoActivityEntity(book.id,bank.id,day,day,1)
        val files=listOf(file(bank,"2026-11-02","2026-11-30"))
        val event=EventEntity(book.id,id(),"EXPENSE",bank.id,null,10,"JPY",10,"2026-10-31","","")
        val post=PostingEntity(book.id,id(),event.id,bank.id,-10,"JPY",day,false)
        fun result(events:List<EventEntity>)=evidence(s.copy(events=events,storedPostings=listOf(post)),files,listOf(declaration))
        assertTrue(result(listOf(event.copy(deletedAt=2L))).homeStatementPeriods(d("2026-12-02"),emptyList()).isEmpty())
        val current=result(listOf(event))
        assertEquals(post,current.statuses.single().evaluation.conflicts.single().posting)
        val period=current.homeStatementPeriods(d("2026-12-02"),emptyList()).single()
        assertEquals(StatementGap(d(day),d(day),StatementGapReason.NO_FILE),period.gaps.single())
        assertTrue(period.todos.empty)
    }

    @Test fun rowAndOwnComponentCountOnceAndIndependentPartsCountSeparately(){
        val batch=id()
        val key=StatementRowKey(batch,id())
        val day="2026-10-01"
        val part=DeclarationComponent(batch,0,StatementComponent("purchase",row_id=key.rowId),day..day,null,false)
        val todo=StatementTodos(listOf(key),listOf(part,part.copy(index=1,source=StatementComponent("fee"))),emptyList(),emptyList())
        assertEquals(2,todo.count)
        assertEquals(2,todo.copy(rows=emptyList()).count)
    }
    @Test fun manualListTracksMembershipAndPostingFactsWithoutSourceMatches() {
        val from="2026-10-01";val end="2026-10-31"
        val event=EventEntity(book.id,id(),"EXPENSE",bank.id,null,100,"JPY",100,"2026-09-30","","")
        val debit=PostingEntity(book.id,id(),event.id,bank.id,-100,"JPY",from)
        fun ledger(posts:List<PostingEntity>)=snapshot(listOf(bank)).copy(events=listOf(event),postings=posts.filter{it.confirmed},storedPostings=posts)
        val initial=ledger(listOf(debit))
        val seen=evidence(initial).evaluateStatementDeclaration(bank.id,from,end)
        val stored=StatementNoActivityEntity(book.id,bank.id,from,end,2,"MANUAL",
            Json.encodeToString(ManualStatementSnapshot(1,seen.postings.map{it.member()})))
        fun status(vararg posts:PostingEntity)=evidence(ledger(posts.toList()),history=listOf(stored)).statuses.single()
        assertTrue(status(debit).valid)
        assertEquals(setOf(debit.id),listOf(status(debit)).manuallyChecked())
        assertFalse(status(debit.copy(id=id())).valid)
        assertFalse(status(debit.copy(deltaMinor=-99)).valid)
        assertFalse(status(debit.copy(date="2026-11-01")).valid)
        assertFalse(status(debit.copy(confirmed=false)).valid)
        assertFalse(status(debit,debit.copy(id=id(),date=end)).valid)
        assertTrue(status(debit,debit.copy(id=id(),date="2026-11-01")).valid)
        val original=file(bank,from,end).copy(issues=listOf("缺页"))
        assertFalse(evidence(initial,listOf(original),listOf(stored)).statuses.single().valid)
        val period=evidence(initial,history=listOf(stored)).statementPeriods(d("2026-11-03"),emptyList()).first()
        assertTrue(period.todos.empty);assertEquals(StatementPeriodStatus.COMPLETE,period.status)
    }

    @Test fun evidenceFollowsTheAccountsInEachSnapshotAndKeepsTheAvailableTransferSide() {
        val day="2026-10-14"
        val event=EventEntity(book.id,id(),"TRANSFER",bank.id,null,100,"JPY",100,day,"","")
        val debit=PostingEntity(book.id,id(),event.id,bank.id,-100,"JPY",day)
        val destination=bank.copy(id=id(),active=false)
        val credit=debit.copy(id=id(),accountId=destination.id,deltaMinor=100)
        val files=listOf(file(bank,day,day),file(destination,day,day))
        val history=listOf(StatementNoActivityEntity(book.id,destination.id,day,day,1))
        fun read(accounts:List<AccountEntity>):StatementEvidence {
            val postings=listOf(debit,credit)
            return evidence(snapshot(accounts).copy(events=listOf(event),postings=postings,storedPostings=postings),files,history)
        }
        val before=read(listOf(bank))
        assertEquals(listOf(bank.id),before.reviews.map{it.batch.accountId})
        assertEquals(debit,before.evaluateStatementDeclaration(bank.id,day,day).postings.single().posting)
        assertTrue(before.statuses.isEmpty())
        val after=read(listOf(bank,destination))
        assertEquals(2,after.reviews.size)
        assertEquals(credit,after.statuses.single().evaluation.conflicts.single().posting)
    }

    @Test fun crossCycleComponentsFollowTheirRowOrOwnDateAndUnknownOnesKeepTheirSource() {
        val s=snapshot(listOf(card))
        val before="2026-10-15"
        val after="2026-10-16"
        val row=StatementRow(id(),before,"out",FileMoney("JPY","5330"),"ロピア")
        val original=file(card,before,after,false).copy(rows=listOf(row),date_basis="occurred_date",
            statement_info=StatementInfo(components=listOf(
                StatementComponent("purchase",row.settlement,row.row_id,original_date=after),
                StatementComponent("fee",FileMoney("JPY","10"),original_date=after),
                StatementComponent("interest"),StatementComponent("carryover",original_period="2026-11"),
                StatementComponent("fee",FileMoney("JPY","20"),row.row_id))))
        val event=EventEntity(book.id,id(),"EXPENSE",card.id,null,5330,"JPY",5330,before,"ロピア","")
        val post=PostingEntity(book.id,id(),event.id,card.id,5330,"JPY",after)
        val source=evidence(s.copy(events=listOf(event),postings=listOf(post),storedPostings=listOf(post)),
            listOf(original,file(card,after,after,false)))
        val first=source.evaluateStatementDeclaration(card.id,before,before)
        assertEquals(post.id,first.rows.single().posting?.postingId)
        assertEquals(listOf(0,2,4),first.components.map{it.index})
        assertEquals(listOf(true,false,false),first.components.map{it.resolved})
        assertFalse(first.eligible(StatementDeclarationMode.ALL_LISTED))
        val second=source.evaluateStatementDeclaration(card.id,after,after)
        assertTrue(second.postings.isEmpty())
        assertEquals(listOf(1,2,3),second.components.map{it.index})
        assertEquals(2,second.sourceTimes.size)
    }

    @Test fun matchedRowHasOneBatchTaskUntilItsFeeLinksToThisAccountsBill() {
        val day="2026-10-14"
        val row=StatementRow(id(),day,"out",FileMoney("JPY","500"),"store")
        val parts=listOf(StatementComponent("purchase",row.settlement,row.row_id),
            StatementComponent("fee",FileMoney("JPY","10"),row.row_id),StatementComponent("other",original_date=day))
        val source=file(card,day,day).copy(rows=listOf(row),statement_info=StatementInfo(components=parts))
        val event=EventEntity(book.id,id(),"EXPENSE",card.id,null,500,"JPY",500,day,"","")
        val post=PostingEntity(book.id,id(),event.id,card.id,500,"JPY",day)
        val evidence=evidence(snapshot().copy(events=listOf(event),postings=listOf(post),storedPostings=listOf(post)),listOf(source))
        val review=evidence.reviews.single()
        assertEquals(1,review.result.exact.size)
        assertEquals(1,StatementReviewRows(review,null).pending)
        val plan=FinancialPlanEntity(book.id,id(),card.id,"card payment","SINGLE","OPENING",null,"JPY",500,true,0)
        val bill=FinancialBillEntity(book.id,id(),plan.id,1,bank.id,null,null,null,null,null,null,day,500,10,510,0)
        val graph=FinancialGraph(book,emptyList(),listOf(plan),listOf(bill),emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),emptyList(),emptyList())
        val links=FileProtocols.json.encodeToString(mapOf("1" to StatementComponentLink(bill.id,bill.revision)))
        val linked=review.copy(batch=review.batch.copy(componentLinksJson=links))
        assertEquals(1,StatementReviewRows(linked,graph.copy(plans=listOf(plan.copy(accountId=bank.id)))).pending)
        assertEquals(0,StatementReviewRows(linked,graph).pending)
        val declaration=StatementEvidence(evidence.snapshot,listOf(linked),graph,emptyList()).evaluateStatementDeclaration(card.id,day,day)
        assertEquals(listOf("other"),declaration.components.filterNot{it.resolved}.map{it.source.kind})
        assertFalse(declaration.eligible(StatementDeclarationMode.ALL_LISTED))
    }

    @Test fun independentCompleteCoverageKeepsIssuesPendingAndFinancialReadingsSeparate() {
        val s=snapshot(listOf(card.copy(openingDate="2026-10-01")),emptyList())
        val total=FileMoney("JPY","500")
        val full=file(card,"2026-10-01","2026-10-31").copy(closing_balance=StatementBalance("2026-10-31",total),
            statement_info=StatementInfo(total=total,payment_date="2026-11-27"))
        val problem=file(card,"2026-10-14","2026-10-14",false).copy(issues=listOf("金额模糊"))
        fun period(files:List<StatementFile>)=evidence(s,files).statementPeriods(d("2026-11-02"),emptyList()).single()
        val pending=period(listOf(full,problem))
        assertTrue(pending.gaps.isEmpty())
        assertEquals(StatementPeriodStatus.PENDING,pending.status)
        assertEquals(StatementIssue(problem.file_id,"金额模糊"),pending.todos.issues.single())
        val complete=period(listOf(full))
        assertEquals(StatementPeriodStatus.COMPLETE,complete.status)
        assertEquals(500.toBigInteger(),complete.balanceDifferences.single().reading.difference)
        assertEquals(500.toBigInteger(),complete.cardDues.single().reading.source)
        val partial=file(card,"2026-10-12","2026-10-16",false)
        assertEquals(listOf(StatementGapReason.NO_FILE,StatementGapReason.PARTIAL,StatementGapReason.ISSUES,
            StatementGapReason.PARTIAL,StatementGapReason.NO_FILE),period(listOf(partial,problem)).gaps.map{it.reason})
    }
}

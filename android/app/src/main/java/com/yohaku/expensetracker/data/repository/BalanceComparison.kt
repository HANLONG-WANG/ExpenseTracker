package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.reconcile.periodComponent
import kotlinx.coroutines.flow.first
import java.math.BigInteger
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime

internal enum class ReadingPoint { OPEN, CLOSE, TIME, AFTER }
internal enum class BalanceBasis { FUNDS, PRINCIPAL, DUE }
internal fun AccountEntity.balanceBasis() = if(AccountType.valueOf(type).debt) BalanceBasis.PRINCIPAL else BalanceBasis.FUNDS

internal data class BalanceReading(val date:String,val point:ReadingPoint,val basis:BalanceBasis,val source:BigInteger,
    val ledger:BigInteger?,val label:String="",val rowId:String?=null,val time:String?=null,val derived:Boolean=false,val paymentDate:String?=null) {
    val difference get()=ledger?.let{source-it}
}

internal data class BatchBalances(val readings:List<BalanceReading>,val firstRow:BalanceReading?,
    val interval:Pair<String,String>?,val openingShift:BigInteger?,val checkedRows:Int,val movementsReconciled:Boolean)
internal data class BalanceGap(val reading:BalanceReading,val batchId:String?,val sourceName:String)
internal data class AccountBalances(val batches:Map<String,BatchBalances>,val observations:List<Pair<BalanceObservationEntity,BalanceReading>>,
    val gap:BalanceGap?,val openingBatch:String?=null,val suggestedOpening:Long?=null,
    val earliestCoveredDate:String?=null,val openingRows:Int=0)

private fun FileMoney.units()=Money.parseSigned(amount,Currency.valueOf(currency)).minor.toBigInteger()
private fun StatementRow.change(debt:Boolean)=settlement.units().let{if((direction=="out")==debt)it else -it}

private val pageLine=compareBy<Pair<StatementRow,StatementLocation>>({it.second.page},{it.second.line})
private fun StatementRow.located()=locations?.singleOrNull()?.takeIf{it.line!=null}?.let{this to it}

/** Other dated rows on the same original can establish which way the page runs. */
private fun pageDirections(rows:List<StatementRow>)=rows.mapNotNull{it.located()}.groupBy{it.second.file_id}.mapValues{(_,located)->
    val dates=located.sortedWith(pageLine).map{it.first.date}
    when{
        dates.first()==dates.last()->0
        dates.zipWithNext().all{(a,b)->a<=b}->1
        dates.zipWithNext().all{(a,b)->a>=b}->-1
        else->0
    }
}

/** Page/line is a physical location, not a declaration that the document runs oldest first.
 * Other dated rows or running balances must corroborate the direction. */
private fun orderDay(rows:List<StatementRow>,opening:BigInteger?,debt:Boolean,occurrenceOrder:Boolean,directions:Map<String,Int>):List<StatementRow>? {
    if(rows.size<=1)return rows
    val times=rows.map{row->row.occurred_at?.let{OffsetDateTime.parse(it)}?.takeIf{
        it.toLocalDate().toString()==row.date && (row.posted_date==null || row.posted_date==row.date)
    }?.toInstant()}
    val timed=if(occurrenceOrder && null !in times && times.distinct().size==rows.size)rows.zip(times).sortedBy{it.second}.map{it.first}else null
    val located=rows.mapNotNull{it.located()}
    val oneOriginal=located.size==rows.size && located.map{it.second.file_id}.distinct().size==1 &&
        located.map{it.second.page to it.second.line}.distinct().size==rows.size
    val physical=if(oneOriginal)located.sortedWith(pageLine).map{it.first}else emptyList()
    val datedOrder=if(oneOriginal)when(directions[located.first().second.file_id]){
        1->physical
        -1->physical.asReversed()
        else->null
    }else null
    if(datedOrder!=null && timed!=null && datedOrder!=timed)return null
    (datedOrder?:timed)?.let{return it}
    // A printed balance before/after each movement can itself establish a unique chain.
    if(rows.all{it.balance_after!=null}) {
        val from=rows.groupBy{requireNotNull(it.balance_after).units()-it.change(debt)}
        val ends=rows.map{requireNotNull(it.balance_after).units()}.toSet()
        var at=opening?:from.keys.singleOrNull{it !in ends}
        val chain=mutableListOf<StatementRow>()
        val used=mutableSetOf<String>()
        while(at!=null){
            val row=from[at]?.singleOrNull()?:break
            if(!used.add(row.row_id))break
            chain+=row
            at=requireNotNull(row.balance_after).units()
        }
        if(chain.size==rows.size)return chain
    }
    if(!oneOriginal)return null
    return listOf(physical,physical.asReversed()).singleOrNull{candidate->
        var balance=opening
        var compared=false
        candidate.all{row->
            val calculated=balance?.plus(row.change(debt))
            val printed=row.balance_after?.units()
            balance=printed?:calculated
            if(calculated!=null && printed!=null)compared=true
            calculated==null || printed==null || calculated==printed
        } && compared
    }
}

private fun BookSnapshot.openingOn(a:AccountEntity,date:String)=
    (if(a.openingDate<=date)a.openingMinor else 0L).toBigInteger()+
        postings.filter{it.accountId==a.id && it.date<date}.sumOf{it.deltaMinor.toBigInteger()}

private fun BookSnapshot.trace(a:AccountEntity,p:StatementReviewProjection):BatchBalances {
    val f=p.file
    val basis=a.balanceBasis()
    val debt=basis==BalanceBasis.PRINCIPAL
    val postById=postings.filter{it.accountId==a.id && it.currency==a.currency && it.deltaMinor!=0L}.associateBy{it.id}
    val links=p.result.exact.associate{it.rowId to it.postingId}+
        p.decisions.filter{it.active}.associate{it.saved.rowId to it.saved.postingId}
    val rows=p.rows.filterNot(f::periodComponent)
    val directions=pageDirections(rows)
    val readings=mutableListOf<BalanceReading>()
    val begin=f.opening_balance
    // A prior-period closing carried in as the opening (e.g. 9/30 for October) includes
    // the dated day's postings; an opening dated on the first day precedes that day's rows.
    val priorClose=begin!=null && begin.date<f.from
    begin?.let{anchor->
        val ledger=if(anchor.date<a.openingDate)null else if(priorClose)cashBalanceAt(a,anchor.date).toBigInteger()else openingOn(a,anchor.date)
        readings+=BalanceReading(anchor.date,if(priorClose)ReadingPoint.CLOSE else ReadingPoint.OPEN,basis,anchor.balance.units(),ledger)
    }
    // Include the opening on its effective day before the first actual posting.
    var local=openingOn(a,f.from)
    val datedRows=rows.groupBy{it.date}.toSortedMap()
    val adjacentOpening=begin?.let{it.date==f.from || LocalDate.parse(it.date).plusDays(1).toString()==f.from && it.date>=a.openingDate}==true
    var external=begin?.takeIf{adjacentOpening}?.balance?.units()
    // Back out the start from the first printed row-after reading when earlier movements are ordered.
    if(external==null && begin==null){
        var prefix=BigInteger.ZERO
        for(day in datedRows.values){
            val ordered=orderDay(day,null,debt,f.date_basis=="occurred_date",directions)?:break
            for(row in ordered){
                prefix+=row.change(debt)
                if(row.balance_after!=null){external=row.balance_after.units()-prefix;break}
            }
            if(external!=null)break
        }
    }
    val initialShift=external?.minus(local)
    var aligned=initialShift==BigInteger.ZERO
    val localByDay=postById.values.filter{it.date in f.from..f.to}.groupBy{it.date}
    val rowsByDay=datedRows
    // An ignored row still proves that its page is here.
    val missingPages=f.rows.filterNot(f::periodComponent).flatMap{it.locations.orEmpty()}.groupBy{it.file_id}.values.any{locations->
        locations.mapNotNull{it.page}.distinct().sorted().zipWithNext().any{(left,right)->right-left>1}
    }
    var continuous=f.complete && f.issues.isEmpty() && !missingPages && f.from>=a.openingDate &&
        (begin==null || adjacentOpening)
    var lastEqual=if(initialShift!=null && initialShift!=BigInteger.ZERO)a.openingDate else f.from
    var breakDate:String?=if(continuous)null else f.from
    var first:BalanceReading?=null
    var checked=0
    var sameMovements=true
    for(date in (localByDay.keys+rowsByDay.keys).sorted()) {
        val day=rowsByDay[date].orEmpty()
        val postingsToday=localByDay[date].orEmpty()
        val ordered=orderDay(day,external.takeIf{continuous},debt,f.date_basis=="occurred_date",directions)
        val mapped=day.map{links[it.row_id]}
        if(ordered==null || mapped.any{it==null} || mapped.toSet()!=postingsToday.map{it.id}.toSet() ||
            mapped.distinct().size!=day.size || day.any{(it.posted_date?:it.date)!=date}) {
            continuous=false
            if(breakDate==null)breakDate=date
        }
        if(!continuous){
            // Even with a missing local posting, the last *known* bank posting in a complete day
            // supplies an independent close. Other intra-day points have no comparable local time.
            val closeRow=ordered?.lastOrNull()?.takeIf{f.complete && f.issues.isEmpty() && !missingPages &&
                date>=a.openingDate && (f.date_basis=="posted_date" || day.all{it.posted_date==date})}
            day.forEach{r->r.balance_after?.let{
                val atClose=r==closeRow
                readings+=BalanceReading(date,if(atClose)ReadingPoint.CLOSE else ReadingPoint.AFTER,basis,it.units(),
                    if(atClose)cashBalanceAt(a,date).toBigInteger()else null,r.summary,r.row_id)
            }}
            continue
        }
        for(r in ordered.orEmpty()) {
            val post=postById.getValue(links.getValue(r.row_id))
            val delta=r.change(debt)
            val calculated=external?.plus(delta)
            val actual=r.balance_after?.units()
            if(actual!=null && calculated!=null && actual!=calculated) {
                continuous=false
                if(breakDate==null)breakDate=date
            }
            external=actual?:calculated
            local+=post.deltaMinor.toBigInteger()
            sameMovements=sameMovements && delta==post.deltaMinor.toBigInteger()
            if(external!=null) {
                val row=BalanceReading(date,ReadingPoint.AFTER,basis,external,local.takeIf{continuous},r.summary,r.row_id,derived=actual==null)
                readings+=row
                if(aligned && row.difference!=BigInteger.ZERO && first==null)first=row
                if(row.difference==BigInteger.ZERO){aligned=true;if(first==null && initialShift==BigInteger.ZERO)lastEqual=date}
            }
            checked++
        }
    }
    val end=f.closing_balance
    end?.let{
        val close=BalanceReading(it.date,ReadingPoint.CLOSE,basis,it.balance.units(),cashBalanceAt(a,it.date).toBigInteger().takeIf{_->it.date>=a.openingDate})
        readings+=close
        if(it.date==f.to && external!=null && external!=close.source){
            continuous=false
            if(breakDate==null)breakDate=it.date
        }
    }
    val diff=readings.firstOrNull{it.difference!=null && it.difference!=BigInteger.ZERO}
    val shift=initialShift?.takeIf{it!=BigInteger.ZERO && continuous && checked>0 && sameMovements &&
        readings.all{r->r.difference==it}}
    val firstProven=first.takeIf{continuous && initialShift==BigInteger.ZERO}
    val interval=when {
        readings.isEmpty() || firstProven!=null->null
        breakDate!=null->minOf(lastEqual,breakDate) to maxOf(breakDate,end?.date?:f.to)
        diff!=null->(if(initialShift!=BigInteger.ZERO)a.openingDate else minOf(lastEqual,diff.date)) to diff.date
        else->null
    }
    return BatchBalances(readings,firstProven,interval,shift,checked,continuous && sameMovements)
}

/** Gross statement amount for the stated debit day, before payment allocations. */
private fun FinancialGraph.dueOn(a:AccountEntity,date:String,period:String?,s:BookSnapshot):BigInteger? {
    val plans=this.plans.filter{it.active&&it.accountId==a.id&&it.currency==a.currency}.associateBy{it.id}
    val all=bills.filter{it.active&&it.planId in plans}
    val dates=mutableMapOf<String,String>()
    for(r in currentRequests().filter{it.accountId==a.id&&it.coverage!="unknown"}){
        val covered=r.facts().billIds.toSet()
        for(b in all){
            val original=s.originalMonth(this,plans.getValue(b.planId),b)?.toString()
            if((original==r.originalPeriod||original==null&&b.id in covered)&&(r.coverage=="period"||b.id in covered))dates[b.id]=r.paymentDate
        }
    }
    fun effective(b:FinancialBillEntity)=dates[b.id]?:b.date
    val due=if(period==null)all.filter{effective(it)==date} else {
        val byPeriod=all.groupBy{s.originalMonth(this,plans.getValue(it.planId),it)?.toString()}
        if(byPeriod[null].orEmpty().any{it.date==date})return null
        byPeriod[period].orEmpty()
    }
    if(due.isEmpty() || due.any{!it.confirmed || effective(it)!=date})return null
    return due.sumOf{b->val remaining=s.billOutstanding(b)
        (remaining.totalMinor.toBigInteger()+remaining.paidPrincipalMinor.toBigInteger()+remaining.paidFeeMinor.toBigInteger())}
}

internal fun BookSnapshot.compareBalances(projections:List<StatementReviewProjection>,observations:List<BalanceObservationEntity>,
    finance:FinancialGraph?=null):Map<String,AccountBalances> {
    val batches=projections.filter{it.file.book_id==book.id}.groupBy{it.file.account_id}
    val notes=observations.filter{it.bookId==book.id}.groupBy{it.accountId}
    return accounts.filter{it.id in batches || it.id in notes}.associate{a->
        val scoped=batches[a.id].orEmpty().filter{it.file.account_currency==a.currency}
        val traced=scoped.associate{p->
            val trace=trace(a,p)
            val info=p.file.statement_info
            val total=info?.total?.takeIf{it.currency==a.currency && a.balanceBasis()==BalanceBasis.PRINCIPAL}
            val receipt=finance?.currentRequests()?.find{it.sourceBatchId==p.batch.id}
            val due=if(total!=null)BalanceReading(info.closing_date?:p.file.to,ReadingPoint.CLOSE,BalanceBasis.DUE,total.units(),
                when {
                    finance==null || info.payment_date==null || info.status!="confirmed"->null
                    receipt!=null->{
                        val detail=requestDetail(finance,receipt.input(),LocalDate.parse(p.file.to),projections,receipt)
                        detail.comparableMinor?.takeIf{detail.detailsVerified||detail.composition.bills.isNotEmpty()&&detail.composition.bills.all{it.bill.confirmed}}?.toBigInteger()
                    }
                    info.amount_basis in setOf("remaining","unknown")->null
                    info.scope=="whole_period" && p.file.closingMonth(cardRules)!=null->finance.dueOn(a,info.payment_date,requireNotNull(p.file.closingMonth(cardRules)),this)
                    info.scope=="single_installment"->{
                        val link=p.batch.componentLinks().values.distinctBy{it.billId to it.revision}.singleOrNull()
                        finance.bills.find{it.id==link?.billId && it.revision==link.revision && it.active && it.confirmed &&
                            it.date==info.payment_date && finance.plans.any{plan->plan.id==it.planId && plan.active && plan.accountId==a.id &&
                                plan.currency==a.currency}}?.totalMinor?.toBigInteger()
                    }
                    else->null
                },paymentDate=info.payment_date) else null
            p.batch.id to if(due==null)trace else trace.copy(readings=trace.readings+due)
        }
        val manual=notes[a.id].orEmpty().filter{it.currency==a.currency}.map{note->
            val point=ReadingPoint.valueOf(note.point)
            val basis=BalanceBasis.valueOf(note.basis)
            val actual=when {
                note.date<a.openingDate->null
                basis==BalanceBasis.DUE->note.paymentDate?.let{finance?.dueOn(a,it,null,this)}
                point==ReadingPoint.OPEN->openingOn(a,note.date)
                point==ReadingPoint.TIME && postings.any{it.accountId==a.id&&it.date==note.date}->null
                else->cashBalanceAt(a,note.date).toBigInteger()
            }
            note to BalanceReading(note.date,point,basis,note.amountMinor.toBigInteger(),actual,note.source,time=note.time,paymentDate=note.paymentDate)
        }
        val gaps=(scoped.flatMap{p->traced.getValue(p.batch.id).readings.map{BalanceGap(it,p.batch.id,p.file.source)}}+
            manual.map{(note,r)->BalanceGap(r,null,note.source)}).filter{it.reading.difference?.signum()?.let{sign->sign!=0}==true}
        val chronological=scoped.sortedBy{it.file.from}
        val anchor=chronological.firstOrNull{traced.getValue(it.batch.id).openingShift!=null}
        val shift=anchor?.let{traced.getValue(it.batch.id).openingShift}
        // Earlier files without an anchor can carry the proof backwards only across covered days.
        val prefix=chronological.takeWhile{it!=anchor}
        val earliest=chronological.firstOrNull()
        val eligible=anchor?.takeIf{p->
            shift!=null && earliest!=null && earliest.file.from>maxOf(book.startDate,a.openingDate) &&
                (prefix+p).zipWithNext().all{(left,right)->LocalDate.parse(left.file.to).plusDays(1).toString()>=right.file.from} &&
                scoped.all{other->
                    val t=traced.getValue(other.batch.id)
                    t.movementsReconciled && other.result.ledgerOnly.isEmpty() && other.result.statementOnly.isEmpty() && other.result.differences.isEmpty() &&
                        other.decisions.all{it.active} && t.readings.filter{it.basis!=BalanceBasis.DUE}.all{it.difference==shift}
                } && manual.filter{it.second.basis!=BalanceBasis.DUE}.all{it.second.difference==shift} &&
                storedPostings.none{it.accountId==a.id&&!it.confirmed&&it.eventId in visibleById&&it.date<=p.file.to}
        }
        val proposed=eligible?.let{(a.openingMinor.toBigInteger()+requireNotNull(shift)).takeIf{it.bitLength()<Long.SIZE_BITS}?.toLong()}
        // Prefer an account-balance discrepancy over a bill discrepancy. Neither offsets the other.
        val latest=gaps.asReversed().maxWithOrNull(compareBy<BalanceGap>{it.reading.basis!=BalanceBasis.DUE}
            .thenBy{it.reading.date}.thenBy{it.reading.point==ReadingPoint.CLOSE}.thenBy{it.reading.point!=ReadingPoint.OPEN}.thenBy{it.reading.time.orEmpty()})
        a.id to AccountBalances(traced,manual,latest,
            eligible?.batch?.id,proposed,earliest?.file?.from,eligible?.let{(prefix+it).sumOf{review->traced.getValue(review.batch.id).checkedRows}}?:0)
    }
}

internal suspend fun LedgerRepository.saveBalanceObservation(a:AccountEntity,date:String,point:ReadingPoint,time:String?,
    basis:BalanceBasis,amount:Money,source:String,paymentDate:String?=null)=db.withTransaction {
    val current=requireNotNull(dao.account(a.bookId,a.id))
    LocalDate.parse(date)
    require(date>=current.openingDate && date<=LocalDate.now(clock).toString()){"请选择账户启用后至今天的日期 / 口座開始日から本日までの日付を指定してください"}
    require(source.isNotBlank()){"请填写余额来源 / 残高の出典を入力してください"}
    require(basis==current.balanceBasis() || basis==BalanceBasis.DUE && current.type=="CREDIT")
    require(amount.currency.name==current.currency && point!=ReadingPoint.AFTER)
    require(basis!=BalanceBasis.DUE || point==ReadingPoint.CLOSE && amount.minor>=0)
    if(basis==BalanceBasis.DUE)LocalDate.parse(paymentDate)
    val at=if(point==ReadingPoint.TIME) {
        require(time!=null && runCatching{LocalTime.parse(time)}.isSuccess){"请使用 HH:mm 填写时间 / 時刻を HH:mm で入力してください"}
        LocalTime.parse(time).toString()
    }else null
    db.fileWorkflowDao().insertObservation(BalanceObservationEntity(a.bookId,id(),a.id,date,point.name,at,basis.name,
        current.currency,amount.minor,source.trim(),clock.millis(),paymentDate.takeIf{basis==BalanceBasis.DUE}))
}

internal data class OpeningProof(val account:AccountEntity,val batchId:String,val trace:BatchBalances,val suggested:Long)

/** Recheck the evidence in the same transaction as the ordinary account edit. */
internal suspend fun LedgerRepository.withOpeningProof(proof:OpeningProof?,save:suspend ()->String):String {
    if(proof==null)return save()
    return db.withTransaction {
        val a=proof.account
        val book=requireNotNull(dao.book(a.bookId))
        val s=snapshot(book).first()
        val files=db.fileWorkflowDao()
        val reviews=s.reviewStatements(files.statements(book.id).first(),files.decisions(book.id).first())
        val fresh=s.compareBalances(reviews,files.observations(book.id).first())[a.id]
        fun BatchBalances.principalTrace()=copy(readings=readings.filter{it.basis!=BalanceBasis.DUE})
        require(s.accounts.find{it.id==a.id}==a && fresh!=null && fresh.openingBatch==proof.batchId &&
            fresh.suggestedOpening==proof.suggested && fresh.batches[proof.batchId]?.principalTrace()==proof.trace.principalTrace()
        ){"预览后的余额依据已变化，请重新核对 / プレビュー後に残高の根拠が変わりました。再確認してください"}
        save()
    }
}

package com.yohaku.expensetracker.data.command

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.FinancialRuleVersion
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlinx.coroutines.flow.first
import com.yohaku.expensetracker.data.files.FileProtocols

/** Explicit outbound DTOs. No Entity serializer, file path, draft/media payload or credentials. */
@Serializable data class ContextItem(val id:String,val kind:String,val name:String,val values:JsonObject)
@Serializable data class LedgerContextExport(val format:String="yohaku.ledger-context",val version:Int=1,val book_id:String,
    val generatedAt:String,val coverage:List<String>,val items:List<ContextItem>,val contextDigest:String,
    val asOfDate:String?=null,val zoneId:String?=null)
@Serializable data class RecordPosting(val id:String,val account:String,val deltaMinor:Long,val currency:String,val date:String,val confirmed:Boolean)
@Serializable data class RecordExport(val id:String,val kind:String,val date:String,val account:String,val category:String?,
    val currency:String,val amountMinor:Long,val baseMinor:Long,val merchant:String,val note:String,val revision:Int,
    val accountMinor:Long?,val accountCurrency:String?,val confirmed:Boolean?,val historicalIncluded:Boolean,val budgetExcluded:Boolean,
    val cardPaymentChoice:String?,val cardPaymentPeriods:Int?,val cardPaymentMonth:String?,val cardPaymentFeeMinor:Long?,
    val settlementDate:String?=null,val originalEvent:String?=null,val toAccount:String?=null,val toMinor:Long?=null,val toCurrency:String?=null,
    val activity:String?=null,val merchantId:String?=null,val cardPaymentMode:String?=null,val cardPaymentRule:String?=null,val financial:JsonObject?=null,
    val fromDate:String?=null,val fromConfirmed:Boolean?=null,val toDate:String?=null,val toConfirmed:Boolean?=null,
    val postings:List<RecordPosting> = emptyList(),val cardBillingMonth:String?=null)
@Serializable data class RecordsExport(val format:String="yohaku.records",val version:Int=1,val book_id:String,val generatedAt:String,
    val scope:RecordScope,val records:List<RecordExport>,val activityTreats:List<ContextItem> = emptyList(),val workflows:List<ContextItem> = emptyList())
data class CommandExportBundle(val context:LedgerContextExport,val records:RecordsExport?)

fun recordScopeSelector(scope:RecordScope):EntrySelector?=when(scope.mode) {
    "none"->null
    "dates"->{require(scope.from!=null&&scope.through!=null);EntrySelector(from=scope.from,through=scope.through).also(::validateSelector)}
    "account"->{require(!scope.account.isNullOrBlank());EntrySelector(account=scope.account,from=scope.from,through=scope.through).also(::validateSelector)}
    else->error("记录范围无效 / 記録の範囲が無効です")
}

suspend fun LedgerRepository.commandExports(bookId:String,scope:RecordScope,preferences:AppPreferences?=null):CommandExportBundle=db.withTransaction {
    val state=financialReviewState(bookId);val s=state.ledger;val f=state.finance;val l=state.limits
    val originalBook=requireNotNull(dao.book(bookId))
    val items=mutableListOf<ContextItem>()
    fun add(id:String,kind:String,name:String,fields:JsonObjectBuilder.()->Unit){items+=ContextItem(id,kind,name,buildJsonObject(fields))}
    add(s.book.id,"book",s.book.name){put("currency",s.book.currency);put("theme",originalBook.theme);put("language",originalBook.language);put("startDate",s.book.startDate);put("budgetMinor",s.book.budgetMinor);put("archived",s.book.archived);put("initialized",originalBook.initialized);put("setupStep",originalBook.setupStep);put("activityMode",s.features?.activityMode?:false);put("activeActivityId",s.features?.activeActivityId)}
    val instant=clock.instant()
    val asOf=instant.atZone(clock.zone).toLocalDate().toString()
    val stale=f.plans.filter{it.active&&financialPredictionStale(s,f,it)}.map{it.id}.toSet()
    val billRows=s.statementRows(f,f.plans.filter{it.active},stale,asOf,preferences?.referenceRateCache()?.rates.orEmpty())
    s.accounts.forEach{a->add(a.id,"account",a.name){put("type",a.type);put("currency",a.currency);put("openingMinor",a.openingMinor);put("openingDate",a.openingDate);put("statementReminderEnabled",a.statementReminderEnabled);a.defaultCardPayment?.let{put("defaultCardPayment",it)};put("balanceMinor",s.balance(a));put("active",a.active)
        if(com.yohaku.expensetracker.domain.model.AccountType.valueOf(a.type).debt) {
            val summary=s.financialAccountSummary(f,a.id,asOf,stale)
            put("attention",encoded(s.debtAttentionItems(a,f,summary,asOf).groupingBy{it.reason}.eachCount()))
            val next=summary.next
            put("nextDebitDate",summary.nextDate);put("nextRequestIds",encoded(summary.nextRequests.map{it.request.requestId}));put("nextDebitBillIds",encoded(next.map{it.bill.id}))
        }else s.recordsBeforeOpening(a).size.takeIf{it>0}?.let{put("attention",encoded(mapOf("RECORD_BEFORE_OPENING" to it)))}
    }}
    s.categories.forEach{c->add(c.id,"category",s.path(c.id)){put("kind",c.kind);put("parentId",c.parentId);put("active",c.active);put("favorite",c.favorite);put("icon",c.icon)}}
    s.merchants.forEach{m->add(m.id,"merchant",m.name){put("note",m.note);put("active",m.active)}}
    s.merchantLocations.forEach{p->add(p.id,"place",p.name){put("merchantId",p.merchantId);put("latitude",p.latitude);put("longitude",p.longitude);put("radiusMeters",p.radiusMeters)}}
    s.friends.forEach{a->add(a.id,"friend",a.name){put("active",a.active)}}
    s.templates.forEach{t->add(t.id,"template",t.name){put("kind",t.kind);put("accountId",t.accountId);put("categoryId",t.categoryId);put("currency",t.currency);put("amountMinor",t.amountMinor);put("merchant",t.merchant);put("merchantId",t.merchantId);put("note",t.note);put("activityId",t.activityId);put("sortOrder",t.sortOrder);put("budgetExcluded",t.budgetExcluded);put("cardPaymentChoice",t.cardPaymentChoice);put("cardPaymentPeriods",t.cardPaymentPeriods)}}
    s.budgets.forEach{b->add("${b.month}:${b.scope}","budget",b.month){put("month",b.month);put("categoryId",b.categoryId);put("currency",s.book.currency);put("amountMinor",b.amountMinor)}}
    s.recurrences.forEach{r->add(r.id,"recurrence",r.name){put("accountId",r.accountId);put("categoryId",r.categoryId);put("currency",r.currency);put("amountMinor",r.amountMinor);put("baseMinor",r.baseMinor);put("estimated",r.estimated);put("frequency",r.frequency);put("anchorDate",r.anchorDate);put("endDate",r.endDate);put("active",r.active);put("activityId",r.activityId);put("merchant",r.merchant);put("merchantId",r.merchantId);put("note",r.note);put("cardPaymentChoice",r.cardPaymentChoice);put("cardPaymentPeriods",r.cardPaymentPeriods)}}
    s.occurrences.forEach{o->add(o.id,"occurrence",o.name){put("recurrenceId",o.recurrenceId);put("scheduledDate",o.scheduledDate);put("accountId",o.accountId);put("categoryId",o.categoryId);put("currency",o.currency);put("amountMinor",o.amountMinor);put("baseMinor",o.baseMinor);put("estimated",o.estimated);put("status",o.status);put("eventId",o.eventId);put("activityId",o.activityId)}}
    f.storedRules.forEach{r->add(r.id,"financial_rule",r.mode){put("accountId",r.accountId);put("version",r.version);put("definition",encoded(json.decodeFromString<FinancialRuleVersion>(r.json)))}}
    f.plans.forEach{p->add(p.id,if(p.origin=="POOL")"balance_pool"else"financial_plan",p.name){put("accountId",p.accountId);put("mode",p.mode);put("origin",p.origin);put("sourceEventId",p.sourceEventId);put("currency",p.currency);put("principalMinor",p.principalMinor);put("complete",p.complete);put("active",p.active)
        // The public terms carry dates/amounts, not the internal saved fact/revision snapshots.
        p.termsJson?.let{raw->val input=json.decodeFromString<FinancialPredictionInput>(raw);put("terms",encoded(input.terms));put("paymentAccountId",input.paymentAccountId)
            input.pool?.let{pool->put("pool",buildJsonObject{put("openingMinor",pool.openingMinor);put("sourceDate",pool.sourceDate.name);put("unallocatedShares",encoded(pool.unallocatedShares));put("adoptExisting",pool.adoptExisting);put("paymentChanges",encoded(pool.paymentChanges));put("adoptedFees",encoded(pool.adoptedFees))})}}
    }}
    val billRowsById=billRows.associateBy{it.bill.id}
    val unknownForecastFees=f.bills.filter{it.predictedFeeWasUnknown()}.mapTo(mutableSetOf()){it.id}
    f.bills.forEach{b->add(b.id,"financial_bill","${b.number}"){val plan=f.plans.first{it.id==b.planId}
        if(b.id in unknownForecastFees)put("predictedFeeUnknown",true)
        s.originalMonth(f,plan,b)?.toString()?.let{period->put("originalPeriod",period);put("requestId",requestId(bookId,plan.accountId,period,plan.currency))}
        put("revision",b.revision);put("planId",b.planId);put("number",b.number);put("date",b.date);put("principalMinor",b.principalMinor);put("feeMinor",b.feeMinor);put("totalMinor",b.totalMinor.takeUnless{!b.confirmed && b.id in unknownForecastFees});put("paymentAccountId",b.paymentAccountId);put("ruleId",b.ruleVersionId);put("confirmed",b.confirmed);put("active",b.active)
        billRowsById[b.id]?.let{row->
            val suggestion=repaymentSuggestion(row,plan.id in stale)
            put("outstandingPrincipalMinor",row.outstanding.principalMinor);put("outstandingFeeMinor",row.outstanding.feeMinor)
            put("paidFeeMinor",row.outstanding.paidFeeMinor);put("feeUnknown",row.outstanding.feeUnknown)
            put("suggestedPrincipalMinor",suggestion.principal);put("suggestedInterestMinor",suggestion.interest);put("suggestedFeeMinor",suggestion.fee)
            put("pendingCreditedMinor",row.pendingTotalMinor);put("outstandingMinor",row.outstanding.knownTotalMinor);put("cashAccountId",row.cashAccountId);put("cashRequiredMinor",row.cashRequiredMinor);put("estimated",!b.confirmed);put("cashIssue",row.cashIssue)
            put("lowerBoundMinor",row.lowerBoundMinor);put("paidTowardEstimateMinor",row.paidTowardEstimateMinor)
        }}}
    val projections=s.reviewStatements(db.fileWorkflowDao().statements(bookId).first(),db.fileWorkflowDao().decisions(bookId).first())
    f.currentRequests().forEach{r->
        val detail=s.requestDetail(f,r.input(),java.time.LocalDate.parse(asOf),projections,r)
        add(r.requestId,"financial_request",r.originalPeriod){
            put("accountId",r.accountId);put("originalPeriod",r.originalPeriod);put("currency",r.currency);put("version",r.version)
            put("paymentDate",r.paymentDate);put("dateSource",r.dateSource);put("paymentAccountId",r.paymentAccountId)
            put("basis",r.basis);put("asOf",r.asOf);put("status",r.status);put("coverage",r.coverage)
            put("amountSource",if(r.sourceBatchId==null)"manual"else "statement");put("amountMinor",r.amountMinor)
            put("localMinor",detail.localMinor);put("comparableMinor",detail.comparableMinor)
            put("totalsMatch",detail.totalsMatch);put("detailsVerified",detail.detailsVerified)
            put("coveredNeedMinor",detail.funding?.minor);put("outsideMinor",detail.outsideMinor)
        }
    }
    f.validations.forEach{v->add(v.id,"rule_validation","规则核验 / 条件の検証"){
        val unknownFee=v.billId in unknownForecastFees
        put("ruleId",v.ruleVersionId);put("billId",v.billId);put("billRevision",v.billRevision);put("principalDifferenceMinor",v.principalDifferenceMinor)
        put("feeDifferenceMinor",v.feeDifferenceMinor.takeUnless{unknownFee});put("totalDifferenceMinor",v.totalDifferenceMinor.takeUnless{unknownFee})
        put("dateChanged",v.dateChanged);put("checkedAt",v.checkedAt)
    }}
    f.contracts.forEach{c->add(c.id,"debt_contract",c.name){put("accountId",c.accountId);put("mode",c.mode);put("currency",c.currency);put("principalMinor",c.principalMinor);put("remainingPrincipalMinor",s.contractRemaining(f,c));put("date",c.date);put("fundingEventId",c.fundingEventId);put("fundingAccountId",c.fundingAccountId);put("receivedMinor",c.receivedMinor);c.fundingEventId?.let{id->s.storedPostingsByEvent[id]?.firstOrNull{it.id==id+":received"}?.let{put("receivedDate",it.date)}};put("withheldFeeMinor",c.withheldFeeMinor);put("separateFeeMinor",c.separateFeeMinor);put("separateFeeAccountId",c.separateFeeAccountId)}}
    f.arrangements.forEach{a->add(a.id,"financial_arrangement","已办理安排 / 手続き済みの予定"){put("originalPlanId",a.originalPlanId);put("targetPlanId",a.targetPlanId);put("effectiveDate",a.effectiveDate);put("appliedAt",a.appliedAt);put("principalMinor",a.principalMinor);put("changeFeeMinor",a.changeFeeMinor);put("feeTreatment",a.feeTreatment);put("undoGroupId",json.decodeFromString<FinancialArrangementInput>(a.inputJson).undoGroupId)}}
    f.contractPlans.forEach{link->add(link.planId,"contract_plan","合同计划关联 / 契約とプランの関連"){put("planId",link.planId);put("contractId",link.contractId)}}
    l.configs.forEach{c->add(c.id,"credit_limit","${c.version}"){put("accountId",c.accountId);put("version",c.version);put("currency",c.currency);put("effectiveFrom",c.effectiveFrom);put("totalMinor",c.totalMinor);put("installmentMinor",c.installmentMinor);put("revolvingMinor",c.revolvingMinor);put("sharing",c.sharing);put("combinedMinor",c.combinedMinor);put("basisDate",c.basisDate);put("usedTotalMinor",c.usedTotalMinor);put("usedInstallmentMinor",c.usedInstallmentMinor);put("usedRevolvingMinor",c.usedRevolvingMinor);put("recovery",c.recovery);put("recoveryDelayDays",c.recoveryDelayDays);put("usageBasis",c.usageBasis);put("usageStart",c.usageStart);put("zoneId",c.zoneId)
        json.decodeFromString<LimitAnchor>(c.basisJson).check?.let{check->
            put("basisDecision",check.decision.name);put("previousConfigId",check.previousConfigId);put("observationId",check.observationId)
        }
    }}
    l.groups.forEach{g->add(g.id,"credit_limit_group",g.name){put("currency",g.currency);put("totalMinor",g.totalMinor);put("usedMinor",g.usedMinor);put("basisDate",g.basisDate);put("revision",g.revision)
        json.decodeFromString<GroupLimitAnchor>(g.basisJson).adoption?.let{put("observationId",it.observationId);put("previousRevision",it.previousRevision)}
        put("accounts",encoded(l.members.filter{it.groupId==g.id}.map{it.accountId}))}}
    l.recoveries.forEach{v->add(v.id,"credit_limit_recovery","额度恢复确认 / 利用枠回復の確認"){put("accountId",v.accountId);put("eventId",v.eventId);put("date",v.date);put("principalMinor",v.principalMinor);put("installmentMinor",v.installmentMinor);put("revolvingMinor",v.revolvingMinor);put("voided",v.voidedAt!=null)}}
    l.observations.forEach{v->add(v.id,"credit_limit_observation","可用额度观测 / 利用可能枠の確認"){put("accountId",v.accountId);put("groupId",v.groupId);put("scope",v.scope);put("availableMinor",v.availableMinor);put("observedAt",v.observedAt)}}
    s.activityBudgets.forEach{b->add("${b.activityId}:${b.categoryId}","activity_budget","活动分类预算 / シーンのカテゴリ予算"){put("activityId",b.activityId);put("categoryId",b.categoryId);put("currency",s.book.currency);put("amountMinor",b.amountMinor)}}
    s.activities.forEach{a->add(a.id,"activity",a.name){put("startDate",a.startDate);put("endDate",a.endDate);put("budgetMinor",a.budgetMinor);put("excludeMonthly",a.excludeMonthly);put("ended",a.ended);put("trashed",a.deletedAt!=null);put("participants",encoded(s.participants.filter{it.activityId==a.id}.sortedBy{it.position}.map{it.friendId}))}}
    s.reserves.forEach{a->add(a.id,"reserve",a.name){put("currency",s.book.currency);put("occurrenceId",a.occurrenceId);put("remainingMinor",s.reserveRemaining(a));put("activityId",a.activityId);put("date",a.date);put("amountMinor",a.amountMinor);put("accountId",a.accountId);put("accountMinor",a.accountMinor);put("accountCurrency",a.accountCurrency);put("releasedMinor",a.releasedMinor);put("active",a.active)}}
    s.expectedIncomes.forEach{a->add(a.id,"expected_income",a.name){put("eventId",a.eventId);put("accountId",a.accountId);put("date",a.date);put("currency",a.currency);put("amountMinor",a.amountMinor);put("accountMinor",a.accountMinor);put("status",a.status)}}
    add(bookId,"analysis_preferences","分析模块与置顶 / 分析項目と固定表示"){put("modules",encoded(analysisModules(s).map{it.name}));put("pinned",encoded(analysisPins(s).map{it.name}.sorted()))}
    preferences?.commandValues(bookId)?.forEach{(key,value)->add(key,"preference",key){put("value",value)}}
    db.csvImportDao().batches(bookId).first().forEach{batch->add(batch.id,"csv_batch",batch.fileName){put("rowCount",batch.rowCount);put("importedCount",batch.importedCount);put("accountId",batch.accountId);put("trashed",batch.undoGroupId!=null)}}
    db.monthlyDao().plan(bookId)?.let{plan->add(bookId,"monthly_plan","月度计划 / 月の計画"){put("text",plan.text)}}
    val coverage=listOf("Book structure and user planning fields; no transaction records unless separately selected.","Analysis/settings and CSV batch metadata are included. Statement coverage, scoped manual declarations and closed-period review status, source versions, component/bill links, row associations and candidates, receipt product documents/image metadata and CSV record links are included ONLY in the selected records scope; image bytes and paths are excluded.","The current natural-language monthly plan is included; monthly review history is excluded. Merchant operation history is read-only trace information and is excluded from editable business context. Book initialized/setupStep are exported for command prerequisites.","A date-range records export filters each record by its own date, without adding out-of-range original expenses/refunds or all expense components. Do not equate the selected records sum with final monthly net spending; use the monthly-review summary for that accounting basis.","Drafts, media bytes, credentials, internal file paths and deleted transaction records excluded. Other-paid activity treats are actual records: included only in the separately selected date-range records export, never automatically in structure or account-only scope.")
    val generated=instant.toString()
    val export=LedgerContextExport(book_id=bookId,generatedAt=generated,coverage=coverage,items=items.sortedWith(compareBy<ContextItem>{it.kind}.thenBy{it.id}),contextDigest="",asOfDate=asOf,zoneId=clock.zone.id)
    val context=export.copy(contextDigest=digest(encoded(export).jsonObject.let{JsonObject(it.filterKeys{k->k!="contextDigest"})}))
    val selector=recordScopeSelector(scope)
    if(scope.mode=="account")require(s.accounts.any{it.id==scope.account})
    val records=selector?.let{q->
        val related=(s.storedPostings.filter{it.accountId==scope.account}.map{it.eventId}+s.transfers.filter{it.toAccountId==scope.account}.map{it.eventId}+s.expenseComponents.filter{it.accountId==scope.account}.map{it.eventId}+s.repayments.filter{it.debtAccountId==scope.account}.map{it.eventId}).toSet()
        val selected=if(scope.mode=="account")s.visibleEvents.filter{(it.accountId==scope.account||it.id in related)&&(scope.from==null||it.date>=scope.from)&&(scope.through==null||it.date<=scope.through)}else selectEntries(s,q)
        // Other-paid treats are actual facts, not automatically uploaded book structure. They
        // have no user payment account and are included only in an explicitly selected date range.
        val treats=if(scope.mode=="dates")s.treats.filter{it.eventId==null&&it.deletedAt==null&&it.date>=requireNotNull(scope.from)&&it.date<=requireNotNull(scope.through)}.map{t->
            ContextItem(t.id,"activityTreat",t.name,buildJsonObject {
                put("activityId",t.activityId);put("payerFriendId",t.payerFriendId);put("date",t.date);put("currency",t.currency);put("amountMinor",t.amountMinor);put("baseMinor",t.baseMinor);put("mode",t.mode)
                put("weights",json.parseToJsonElement(t.weightsJson))
                put("allocations",JsonArray(s.allocations.filter{it.treatId==t.id}.map{a->buildJsonObject{put("friendId",a.friendId);put("amountMinor",a.amountMinor);put("baseMinor",a.baseMinor)}}))
            })
        }else emptyList()
        val workflows=mutableListOf<ContextItem>()
        val selectedIds=selected.map{it.id}.toSet()
        l.configs.filter{it==l.currentConfig(it.accountId,asOf) && (scope.mode!="account" || scope.account==it.accountId)}.forEach{c->
            pendingLimitMovements(s,f,l,c).filter{it.sourceId in selectedIds}.forEach{m->
                workflows+=ContextItem(m.id,"credit_limit_backfill",m.date,buildJsonObject{
                    put("previousConfigId",c.id);put("accountId",c.accountId);put("basisDate",c.basisDate);put("movement",encoded(m))
                })
            }
        }
        f.requests.filter{(scope.mode!="account"||it.accountId==scope.account)&&(scope.from==null||it.paymentDate>=scope.from)&&(scope.through==null||it.paymentDate<=scope.through)}.forEach{r->
            val facts=r.facts()
            workflows+=ContextItem(r.id,"financial_request_revision",r.originalPeriod,buildJsonObject{
                put("requestId",r.requestId);put("version",r.version);put("accountId",r.accountId);put("originalPeriod",r.originalPeriod)
                put("currency",r.currency);put("paymentDate",r.paymentDate);put("paymentAccountId",r.paymentAccountId);put("dateSource",r.dateSource)
                put("amountMinor",r.amountMinor);put("basis",r.basis);put("asOf",r.asOf);put("status",r.status);put("coverage",r.coverage)
                val original=projections.find{it.batch.id==r.sourceBatchId}
                val includedRows=original?.file?.rows.orEmpty().filter{row->row.row_id in facts.sourceRows&&
                    (scope.from==null||row.date>=scope.from)&&(scope.through==null||row.date<=scope.through)}
                put("sourceBatchId",r.sourceBatchId);put("sourceRows",encoded(includedRows.map{it.row_id}));put("sourceVersion",original?.batch?.fingerprint)
                put("billIds",encoded(facts.billIds));put("reflected",encoded(facts.reflected.filter{it.eventId in selectedIds}))
                put("adjustmentIndices",encoded(facts.adjustments.map{it.index}));put("reflectedComplete",facts.reflectedKnown&&facts.reflected.all{it.eventId in selectedIds})
            })
        }
        val files=db.fileWorkflowDao()
        val evidence=StatementEvidence(s,projections,f,files.noActivity(bookId).first())
        fun window(account:String,from:String,to:String):Pair<String,String>? {
            if(scope.mode=="account" && scope.account!=account)return null
            val start=maxOf(from,scope.from ?: from)
            val end=minOf(to,scope.through ?: to)
            return if(start<=end)start to end else null
        }
        val summaries=evidence.statuses.mapNotNull { status ->
            val row=status.row
            window(row.accountId,row.from,row.to)?.let{(from,to)->Triple(row.accountId,from,to) to status}
        }.groupBy({it.first},{it.second})
        for((key,sources) in summaries) {
            val (account,from,to)=key
            workflows+=ContextItem("declaration:$account:$from:$to","statement_no_activity","$from — $to",buildJsonObject {
                put("accountId",account);put("from",from);put("to",to)
                sources.singleOrNull{it.row.from==from && it.row.to==to}?.let{whole->
                    put("mode",whole.mode.name);put("confirmedAt",whole.row.confirmedAt);put("valid",whole.valid)
                    put("hasReconciledRows",whole.evaluation.rows.any{it.resolved})
                }
            })
        }
        // Coverage uses every original source; clipped summaries are only an outbound representation.
        val statementTasks=db.cloudDao().tasks(bookId).first().filter{it.task.type=="statement"}.map{
            com.yohaku.expensetracker.data.cloud.cloudTaskView(it.task,it.transfers,it.imports,it.acks)
        }.statementLocations(s)
        for(period in evidence.statementPeriods(java.time.LocalDate.parse(asOf),files.reviewSkips(bookId).first(),null,null,statementTasks)) {
            if(!period.closed)continue
            val start=period.start.toString();val end=period.end.toString()
            val (from,to)=window(period.accountId,start,end) ?: continue
            workflows+=ContextItem("period:${period.accountId}:$from:$to","statement_period","$from — $to",buildJsonObject {
                put("accountId",period.accountId);put("from",from);put("to",to)
                put("status",period.status.name.takeIf{from==start && to==end})
            })
        }
        val allowedPostings=s.storedPostings.filter{it.eventId in selectedIds}.map{it.id}.toSet()
        projections.forEach{p->
            val batch=p.batch
            val file=p.file
            // Rows the user marked as misread are not offered for work.
            val scopedRows=p.rows.filter{row->(scope.mode!="account"||file.account_id==scope.account)&&(scope.from==null||row.date>=scope.from)&&(scope.through==null||row.date<=scope.through)}
            val scopedRowIds=scopedRows.map{it.row_id}.toSet()
            val wholeRange=(scope.mode!="account"||file.account_id==scope.account)&&(scope.from==null||scope.from<=file.from)&&(scope.through==null||scope.through>=file.to)
            if(wholeRange||scopedRows.isNotEmpty()){
                val links=batch.componentLinks()
                val components=p.components.filter{(_,c)->c.row_id in scopedRowIds || c.row_id==null&&wholeRange}.map{(i,c)->
                    buildJsonObject {
                        put("index",i);put("source",encoded(c));put("candidates",JsonArray(s.componentTargets(f,file,c).map{bill->buildJsonObject{put("bill",bill.id);put("revision",bill.revision)}}));val link=links[i.toString()]
                        put("link",encoded(link));put("active",link!=null&&f.bills.any{bill->bill.active&&bill.id==link.billId&&bill.revision==link.revision&&f.plans.any{it.id==bill.planId&&it.active}})
                    }
                }
                workflows+=ContextItem(batch.id,"statement_batch",file.source,buildJsonObject{
                    put("accountId",file.account_id);put("from",file.from);put("through",file.to);put("complete",file.complete);put("issues",encoded(file.issues))
                    put("sourceVersion",batch.fingerprint);put("dateBasis",file.date_basis);put("scope",file.statement_info?.scope);put("status",file.statement_info?.status)
                    put("ledgerOnlyPostingIds",encoded(p.result.ledgerOnly.filter{it in allowedPostings}))
                    if(wholeRange&&file.statement_info?.scope=="whole_period"){
                        put("wholeHeader",true)
                        val period=file.closingMonth(s.cardRules)
                        if(period!=null){
                            val id=requestId(bookId,file.account_id,period,file.account_currency)
                            val current=f.currentRequests().find{it.requestId==id}
                            val info=file.statement_info
                            val input=FinancialRequestInput(id,file.account_id,period,file.account_currency,current?.version?:0,
                                info.payment_date?:current?.paymentDate?:file.to,current?.paymentAccountId,if(info.payment_date==null)"schedule"else "platform",
                                info.total?.takeIf{it.currency==file.account_currency}?.let{com.yohaku.expensetracker.domain.model.Money.parse(it.amount,com.yohaku.expensetracker.domain.model.Currency.valueOf(it.currency)).minor},
                                info.status?:"unspecified",info.amount_basis?:"unknown",info.amount_as_of,"period",emptyList(),sourceBatchId=batch.id)
                            val draft=current?.takeIf{it.sourceBatchId==batch.id}?.input()?:input
                            val detail=s.requestDetail(f,draft,java.time.LocalDate.parse(asOf),projections,current?.takeIf{it.sourceBatchId==batch.id})
                            put("requestId",id);put("expectedVersion",input.expectedVersion);put("totalsMatch",detail.totalsMatch)
                            put("detailsVerified",detail.detailsVerified);put("verifiedBillIds",encoded(detail.verifiedBills.sorted()))
                            put("pendingRows",encoded(detail.pendingRows.filter{it in scopedRowIds||it in allowedPostings||it.startsWith("component:")}))
                        }
                        put("paymentDate",file.statement_info.payment_date);put("total",encoded(file.statement_info.total))
                        put("amountBasis",file.statement_info.amount_basis);put("amountAsOf",file.statement_info.amount_as_of)
                    }
                    put("componentsComplete",file.statement_info?.components_complete);put("periodFrom",file.statement_info?.period_from);put("periodThrough",file.statement_info?.period_to);put("originalPeriod",file.closingMonth(s.cardRules));put("printedPeriod",file.statement_info?.original_period);put("components",JsonArray(components))
                })
            }
            val batchLinks=batch.links()
            val reservedOpening=batchLinks.reservedOpeningRows(file)
            val reviewed=StatementReviewRows(p,f)
            val resolvedOpening=p.openingRows+reviewed.openingPurchases.filter{it in reviewed.verified}.mapNotNull{reviewed.components[it].row_id}
            scopedRows.forEach{row->
                workflows+=ContextItem(row.row_id,"statement_row",row.summary,buildJsonObject {
                    put("batchId",batch.id);put("sourceVersion",batch.fingerprint);put("accountId",file.account_id);put("dateBasis",file.date_basis);put("from",file.from);put("through",file.to);put("complete",file.complete);put("issues",encoded(file.issues))
                    put("payment",encoded(row.payment));put("originalPeriod",file.rowPeriod(row,s.cardRules))
                    put("locations",encoded(row.locations));put("sourceRef",row.source_ref)
                    val exact=p.result.exact.find{it.rowId==row.row_id}
                    val decision=p.decisions.find{it.saved.rowId==row.row_id}
                    val linked=exact?.postingId?:decision?.takeIf{it.active}?.saved?.postingId
                    val opening=row.row_id in reservedOpening
                    val openingValid=row.row_id in resolvedOpening
                    put("openingBalanceLink",row.row_id in batchLinks.openingRows)
                    put("openingEligible",s.accounts.first{it.id==file.account_id}.openingEvidence(file,row)!=null)
                    put("associationKind",when{openingValid->"opening";opening->"stale";exact!=null->"exact";decision?.active==true->"reviewed";decision!=null->"stale";else->"none"})
                    put("reservedPostingId",decision?.saved?.postingId?.takeIf{it in allowedPostings})
                    put("associated",linked!=null || openingValid);put("periodConflict",row.row_id in p.periodConflicts);put("postingId",linked?.takeIf{it in allowedPostings})
                    put("candidatePostingIds",encoded(p.result.differences.find{it.rowId==row.row_id}?.candidatePostingIds.orEmpty().filter{it in allowedPostings}))
                    put("date",row.date);put("direction",row.direction);put("settlement",encoded(row.settlement));put("original",row.original?.let{encoded(it)}?:JsonNull)
                })
            }
        }
        val products=db.fileWorkflowDao().items(bookId).first().associateBy{it.receiptId}
        s.receipts.filter{it.eventId in selectedIds}.forEach{receipt->
            workflows+=ContextItem(receipt.id,"receipt","小票 / レシート",buildJsonObject {
                put("entryId",receipt.eventId);put("revision",receipt.revision);put("status",receipt.status)
                put("images",JsonArray(s.entryReceiptImages(receipt.eventId).map{file->buildJsonObject{put("id",file.id);put("name",file.originalName);put("mime",file.mime);put("size",file.size)}}))
                products[receipt.id]?.let{document->put("products",commandJson.parseToJsonElement(document.recordJson))}
            })
        }
        db.csvImportDao().batches(bookId).first().forEach{batch->val ids=db.csvImportDao().events(bookId,batch.id).filter{it.id in selectedIds}.map{it.id};if(ids.isNotEmpty())workflows+=ContextItem(batch.id,"csv_batch_records",batch.fileName,buildJsonObject{put("entries",encoded(ids.sorted()))})}
        RecordsExport(book_id=bookId,generatedAt=generated,scope=scope,activityTreats=treats,workflows=workflows.sortedWith(compareBy<ContextItem>{it.kind}.thenBy{it.id}),records=selected.map{e->
            val st=s.settlementByEvent[e.id];val transfer=s.transferByEvent[e.id]
            val postings=s.storedPostingsByEvent[e.id].orEmpty()
            // Older two-posting transfers predate the separate transfer detail table.
            val legacyTransfer=e.kind=="TRANSFER" && transfer==null
            val legacyFrom=if(legacyTransfer)postings.single{it.accountId==e.accountId} else null
            val legacyTo=if(legacyTransfer)postings.single{it.accountId!=e.accountId} else null
            val fromConfirmed=transfer?.fromConfirmed?:legacyFrom?.confirmed
            RecordExport(e.id,e.kind,e.date,e.accountId,e.categoryId,e.currency,e.amountMinor,e.baseMinor,e.merchant,e.note,e.revision,st?.accountMinor,st?.accountCurrency,fromConfirmed?:st?.confirmed,e.historicalIncluded,e.budgetExcluded,e.cardPaymentChoice,e.cardPaymentPeriods,e.cardPaymentMonth,e.cardPaymentFeeMinor,
                st?.settlementDate,st?.originalEventId,transfer?.toAccountId?:legacyTo?.accountId,transfer?.toMinor?:legacyTo?.deltaMinor,transfer?.toCurrency?:legacyTo?.currency,s.activityByEvent[e.id],s.merchantByEvent[e.id],e.cardPaymentMode,e.cardPaymentRuleId,
                s.repayments.firstOrNull{it.eventId==e.id}?.let{repayment->buildJsonObject {
                    put("debtAccountId",repayment.debtAccountId);put("currency",s.accounts.first{it.id==repayment.debtAccountId}.currency)
                    put("receivedMinor",repayment.receivedMinor);put("principalMinor",repayment.principalMinor);put("interestMinor",repayment.interestMinor);put("feeMinor",repayment.feeMinor);put("feeBaseMinor",repayment.feeBaseMinor)
                    put("clearingDate",repayment.clearingDate);put("platformConfirmed",repayment.hasPlatformEvidence);put("clearingSource",repayment.clearingSource.name);put("periodPaymentDate",repayment.periodPaymentDate);put("periodCreditMinor",repayment.periodCreditMinor);put("platformConfirmationDate",repayment.platformConfirmationDate);put("paymentType",repayment.paymentType);put("linkedTransferEventId",repayment.linkedTransferEventId)
                    put("sourceFeeMinor",repayment.sourceFeeMinor);put("sourceFeeBaseMinor",repayment.sourceFeeBaseMinor)
                    put("unexplainedMinor",repayment.unexplainedMinor);put("unexplainedCurrency",repayment.unexplainedCurrency)
                    put("explainedInSourceMinor",repayment.explainedInSourceMinor);put("paymentEvidence",repayment.paymentEvidence);put("requestId",repayment.requestId);put("requestVersion",repayment.requestVersion)
                    put("allocations",JsonArray(s.repaymentAllocations.filter{it.eventId==e.id}.map{a->buildJsonObject{put("id",a.id);put("billId",a.billId);put("contractId",a.contractId);put("principalMinor",a.principalMinor);put("interestMinor",a.interestMinor);put("feeMinor",a.feeMinor);put("creditedMinor",a.creditedMinor);put("creditedCurrency",a.creditedCurrency);put("creditEvidence",a.creditEvidence);put("finalBillFeeMinor",a.finalBillFeeMinor)}}))
                }}?:s.contracts.firstOrNull{it.fundingEventId==e.id}?.let{c->buildJsonObject{put("contractId",c.id)}},
                fromDate=transfer?.fromDate?:legacyFrom?.date,fromConfirmed=fromConfirmed,
                toDate=transfer?.toDate?:legacyTo?.date,toConfirmed=transfer?.toConfirmed?:legacyTo?.confirmed,
                cardBillingMonth=e.cardBillingMonth,postings=postings.sortedBy{it.id}.map{p->RecordPosting(p.id,p.accountId,p.deltaMinor,p.currency,p.date,p.confirmed)})
        })
    }
    CommandExportBundle(context,records)
}

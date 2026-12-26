package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.LedgerDetails
import com.yohaku.expensetracker.data.repository.accountMoney
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.flow.*
import java.time.*
import java.time.format.DateTimeFormatter

private data class Change(val version:Int,val timestamp:Long,val before:EventEntity,val after:EventEntity,val beforeDetails:LedgerDetails?,val afterDetails:LedgerDetails?)
private sealed interface HistoryRead{
    data object Loading:HistoryRead
    data class Ready(val changes:List<Change>):HistoryRead
    data class Failure(val message:String):HistoryRead
}

@Composable internal fun RevisionHistory(s:BookSnapshot,event:EventEntity,vm:AppViewModel){
    var attempt by remember(s.book.id,event.id){mutableIntStateOf(0)}
    val result by remember(s.book.id,event.id,attempt){
        var retryPending=attempt>0
        vm.repository.dao.revisions(s.book.id,event.id).map<List<RevisionEntity>,HistoryRead>{rows->
            HistoryRead.Ready(rows.filter{it.beforeJson!=null}.map{r->
                Change(r.version,r.timestamp,vm.repository.json.decodeFromString(r.beforeJson!!),vm.repository.json.decodeFromString(r.afterJson),
                    r.beforeDetailsJson?.let{vm.repository.json.decodeFromString<LedgerDetails>(it)},
                    r.afterDetailsJson?.let{vm.repository.json.decodeFromString<LedgerDetails>(it)})
            })
        }.onEach{retryPending=false}.catch{if(retryPending){retryPending=false;vm.haptic(Haptic.Error)};emit(HistoryRead.Failure(it.message ?: "读取失败 / 読込失敗"))}
    }.collectAsStateWithLifecycle(HistoryRead.Loading)
    when(val state=result){
        HistoryRead.Loading->Unit
        is HistoryRead.Failure->ThemeAuditPanel(word("修改记录","変更履歴"),Modifier.testTag("revision-error")){
            YText(word("无法读取修改记录","変更履歴を読み込めません"),12)
            YText(bilingual(state.message),11,color=LocalYohaku.current.muted)
            YButton(word("重新读取","再読み込み"),{attempt++},primary=true)
        }
        is HistoryRead.Ready->if(state.changes.isNotEmpty()) {
            var open by rememberSaveable(event.id){mutableStateOf(false)}
            var shown by rememberSaveable(event.id){mutableStateOf<Int?>(null)}
            YDisclosure(word("修改记录","変更履歴"),open,{open=!open},Modifier.testTag("revision-history"),summary=word("${state.changes.size} 次","${state.changes.size} 回"),toggleTag="revision-history-toggle"){
            state.changes.forEach{change->
                val b=change.before;val a=change.after
                val date=Instant.ofEpochMilli(change.timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                val fields=mutableListOf<Pair<String,String>>()
                val info=mutableMapOf<String,String>()
                val removed=word("已移除","削除済み")
                val updated=word("已更新","更新済み")
                fun field(label:String,before:String,after:String){
                    fields+=label to if(before==after)updated else before.ifBlank{"—"}+" → "+after.ifBlank{"—"}
                }
                if(b.kind!=a.kind)field(word("类型","種類"),entryKindName(EntryKind.valueOf(b.kind)),entryKindName(EntryKind.valueOf(a.kind)))
                if(b.amountMinor!=a.amountMinor||b.currency!=a.currency)field(word("金额","金額"),Money(Currency.valueOf(b.currency),b.amountMinor).display(),Money(Currency.valueOf(a.currency),a.amountMinor).display())
                // A base amount that merely mirrors a book-currency amount is already shown by the amount row.
                val baseMirrorsAmount=b.currency==s.book.currency&&a.currency==s.book.currency&&b.baseMinor==b.amountMinor&&a.baseMinor==a.amountMinor
                if(b.baseMinor!=a.baseMinor&&!baseMirrorsAmount)field(word("本位币统计","基準通貨集計"),Money(Currency.valueOf(s.book.currency),b.baseMinor).display(),Money(Currency.valueOf(s.book.currency),a.baseMinor).display())
                if(b.accountId!=a.accountId)field(word("账户","口座"),s.accounts.find{it.id==b.accountId}?.name ?: word("已移除账户","削除済みの口座"),s.accounts.find{it.id==a.accountId}?.name ?: word("已移除账户","削除済みの口座"))
                if(b.categoryId!=a.categoryId)field(word("分类","カテゴリ"),s.path(b.categoryId),s.path(a.categoryId))
                if(b.date!=a.date)field(word("日期","日付"),b.date,a.date)
                if(b.merchant!=a.merchant)field(word("商户","お店"),b.merchant,a.merchant)
                if(b.note!=a.note)field(word("备注","メモ"),b.note,a.note)
                if(b.budgetExcluded!=a.budgetExcluded)field(word("不计入预算","予算に含めない"),if(b.budgetExcluded)word("是","はい")else word("否","いいえ"),if(a.budgetExcluded)word("是","はい")else word("否","いいえ"))
                if(b.historicalIncluded!=a.historicalIncluded)field(word("期初包含","期首に含む"),if(b.historicalIncluded)word("已包含","含む") else word("不包含","含まない"),if(a.historicalIncluded)word("已包含","含む") else word("不包含","含まない"))
                val oldAttachments=change.beforeDetails?.attachmentIds.orEmpty();val newAttachments=change.afterDetails?.attachmentIds.orEmpty()
                if(oldAttachments!=newAttachments) {
                    if(oldAttachments.toSet()==newAttachments.toSet())fields+=word("附件","添付") to word("调整了顺序","順序を変更")
                    else if(oldAttachments.size==newAttachments.size) {
                        val count=(newAttachments-oldAttachments.toSet()).size
                        fields+=word("附件","添付") to word("替换 $count 个","$count 件を差し替え")
                    }else field(word("附件","添付"),oldAttachments.size.toString(),newAttachments.size.toString())
                }
                if(change.beforeDetails?.receiptRevision!=change.afterDetails?.receiptRevision)fields+=word("小票图片","レシート画像") to word("有增减或调整","追加・変更あり")
                if(b.cardBillingMonth!=a.cardBillingMonth)field(word("实际归属账期","実際の請求締め月"),b.cardBillingMonth.orEmpty(),a.cardBillingMonth.orEmpty())
                if(b.cardPaymentChoice!=a.cardPaymentChoice)field(word("付款方式","支払方法"),cardPaymentLabel(b.cardPaymentChoice),cardPaymentLabel(a.cardPaymentChoice))
                if(b.cardPaymentMonth!=a.cardPaymentMonth)field(word("付款月","支払月"),b.cardPaymentMonth.orEmpty(),a.cardPaymentMonth.orEmpty())
                fun cardFee(e:EventEntity)=e.cardPaymentFeeMinor?.let{Money(Currency.valueOf(s.accounts.firstOrNull{it.id==e.accountId}?.currency?:e.currency),it).display()}.orEmpty()
                if(b.cardPaymentFeeMinor!=a.cardPaymentFeeMinor)field(word("手续费","手数料"),cardFee(b),cardFee(a))
                if(b.cardPaymentMode!=a.cardPaymentMode)field(word("采用的方式","適用した方式"),cardPaymentLabel(b.cardPaymentMode),cardPaymentLabel(a.cardPaymentMode))
                if(b.cardPaymentPeriods!=a.cardPaymentPeriods)field(word("分期次数","分割回数"),b.cardPaymentPeriods?.toString().orEmpty(),a.cardPaymentPeriods?.toString().orEmpty())
                if(b.cardPaymentRuleId!=a.cardPaymentRuleId) {
                    val finance by vm.financialState.collectAsStateWithLifecycle()
                    @Composable fun rule(id:String?)=finance?.rules?.firstOrNull{it.id==id}?.let{
                        financeLabel(it.mode)+word(" · ${it.effectiveFrom} 起"," · ${it.effectiveFrom} から")
                    }.orEmpty()
                    field(word("付款规则","支払条件"),rule(b.cardPaymentRuleId),rule(a.cardPaymentRuleId))
                }
                val bs=change.beforeDetails?.settlement;val ds=change.afterDetails?.settlement
                if(bs!=null&&ds!=null) {
                    val separateAccountAmount=bs.accountCurrency!=b.currency||ds.accountCurrency!=a.currency||bs.accountMinor!=b.amountMinor||ds.accountMinor!=a.amountMinor
                    if(separateAccountAmount&&(bs.accountMinor!=ds.accountMinor||bs.accountCurrency!=ds.accountCurrency))field(word("账户入账金额","口座の計上額"),bs.accountMoney().display(),ds.accountMoney().display())
                    if(bs.confirmed!=ds.confirmed)field(word("入账状态","計上の状態"),if(bs.confirmed)word("已确认","確認済")else word("预计","見込み"),if(ds.confirmed)word("已确认","確認済")else word("预计","見込み"))
                    if(bs.settlementDate!=ds.settlementDate&&(bs.settlementDate!=b.date||ds.settlementDate!=a.date))field(word("入账日期","計上日"),bs.settlementDate,ds.settlementDate)
                }
                if(bs?.referenceRatesJson!=ds?.referenceRatesJson) {
                    val label=word("参考汇率","参考レート")
                    val fetched=word("获取于","取得日時")
                    fun rates(value:String?)=value?.let{vm.repository.json.decodeFromString<List<ReferenceRateSnapshot>>(it)}.orEmpty()
                    fun summary(rates:List<ReferenceRateSnapshot>)=rates.joinToString("\n"){"1 ${it.base.name} = ${it.rate} ${it.quote.name} · ${it.date}"}
                    fun sources(side:String,rates:List<ReferenceRateSnapshot>)=rates.map{r->
                        val time=Instant.parse(r.fetchedAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                        "$side · ${r.base.name}/${r.quote.name} · Frankfurter (${r.provider}) · $fetched $time"
                    }
                    val before=rates(bs?.referenceRatesJson);val after=rates(ds?.referenceRatesJson)
                    if(before!=after) {
                        info[label]=(sources(word("修改前","変更前"),before)+sources(word("修改后","変更後"),after)).joinToString("\n")
                        val old=summary(before);val new=summary(after)
                        if(old==new)fields+=label to word("重新获取，数值不变","再取得・同じ値")else field(label,old,new)
                    }
                }
                val bt=change.beforeDetails?.transfer;val dt=change.afterDetails?.transfer
                if(dt!=null) {
                    fun arrival(t:TransferEntity)=Money(Currency.valueOf(t.toCurrency),t.toMinor).display()
                    fun account(t:TransferEntity)=s.accounts.find{it.id==t.toAccountId}?.name.orEmpty()
                    val arrived=word("已到账","入金済");val pending=word("待到账","未入金")
                    fun status(t:TransferEntity)=if(t.toConfirmed)arrived else pending
                    if(bt==null||bt.toMinor!=dt.toMinor||bt.toCurrency!=dt.toCurrency)field(word("到账净额","入金純額"),bt?.let(::arrival).orEmpty(),arrival(dt))
                    if(bt?.toAccountId!=dt.toAccountId)field(word("转入账户","入金口座"),bt?.let(::account).orEmpty(),account(dt))
                    if(bt?.toConfirmed!=dt.toConfirmed)field(word("到账状态","入金の状態"),bt?.let(::status).orEmpty(),status(dt))
                    if(bt?.toDate!=dt.toDate)field(word("到账日期","入金日"),bt?.toDate.orEmpty(),dt.toDate)
                }
                val old=change.beforeDetails
                val new=change.afterDetails
                fun activity(id:String?)=id?.let{key->s.activities.firstOrNull{it.id==key}?.name?:removed}.orEmpty()
                if(old?.activityId!=new?.activityId)field(word("所属活动","シーン"),activity(old?.activityId),activity(new?.activityId))
                fun baseMoney(n:Long)=Money(Currency.valueOf(s.book.currency),n).display()
                fun uses(details:LedgerDetails?)=details?.reserveUses.orEmpty().sortedBy{it.reserveId}.joinToString("、"){use->
                    (s.reserves.firstOrNull{it.id==use.reserveId}?.name?:removed)+" · "+baseMoney(use.amountMinor)
                }
                if(uses(old)!=uses(new))field(word("使用预留","使用した取り置き"),uses(old),uses(new))
                val self=word("自己","自分")
                fun friend(id:String?)=s.friends.firstOrNull{it.id==id}?.name?:if(id==null)self else removed
                val modes=mapOf("EQUAL" to word("均分","均等"),"AMOUNTS" to word("指定金额","金額指定"),"PERCENT" to word("指定比例","割合指定"))
                val tailLabel=word("尾差归属","端数の受取人")
                fun participant(key:String)=if(key=="ME")self else friend(key)
                fun shares(details:LedgerDetails?):String {
                    val treat=details?.treat?:return ""
                    val weights=vm.repository.json.decodeFromString<Map<String,String>>(treat.weightsJson)
                    val basis=weights.toSortedMap().entries.joinToString("、"){(key,value)->
                        if(key=="__tail")tailLabel+" "+participant(value) else participant(key)+" "+value
                    }
                    return listOf(friend(treat.payerFriendId),modes.getValue(treat.mode),basis).filter{it.isNotEmpty()}.joinToString(" · ")+" · "+details.allocations.sortedBy{it.participant}.joinToString("、"){
                        friend(it.friendId)+" "+Money(Currency.valueOf(treat.currency),it.amountMinor).display()+" / "+baseMoney(it.baseMinor)
                    }
                }
                val oldShares=shares(old);val newShares=shares(new)
                if(oldShares!=newShares)field(word("互请分配","おごりの分担"),oldShares,newShares)
                val beforeFees=change.beforeDetails?.components.orEmpty();val afterFees=change.afterDetails?.components.orEmpty()
                val unknown=word("未知","不明")
                val charged=word("已扣收","引落済み");val pending=word("未扣收","未引落")
                fun feeSummary(values:List<ExpenseComponentEntity>)=values.joinToString("; "){Money(Currency.valueOf(it.originalCurrency),it.originalMinor).display()+" · "+it.date+" · "+(s.accounts.firstOrNull{a->a.id==it.accountId}?.name?:removed)+" "+Money(Currency.valueOf(it.currency),it.amountMinor).display()+" / "+baseMoney(it.baseMinor)+" · "+(if(it.confirmed)charged else pending)}
                for(position in (beforeFees+afterFees).map{it.position}.distinct()) {
                    val before=beforeFees.filter{it.position==position};val after=afterFees.filter{it.position==position}
                    if(before!=after)field(financialFeePositionName(position),feeSummary(before),feeSummary(after))
                }
                val br=change.beforeDetails?.repayment;val dr=change.afterDetails?.repayment
                if(dr!=null) {
                    val currency=s.accounts.first{it.id==dr.debtAccountId}.currency
                    fun repaid(value:Long?)=value?.let{Money(Currency.valueOf(currency),it).display()}?:unknown
                    if(br?.debtAccountId!=dr.debtAccountId)field(word("还款目标","返済先"),s.accounts.firstOrNull{it.id==br?.debtAccountId}?.name.orEmpty(),s.accounts.first{it.id==dr.debtAccountId}.name)
                    if(br?.clearingSource!=dr.clearingSource)field(word("还款依据","返済の根拠"),br?.let{clearingLabel(it.clearingSource)}.orEmpty(),clearingLabel(dr.clearingSource))
                    if(br?.hasPlatformEvidence!=dr.hasPlatformEvidence)field(word("平台确认","返済先の確認"),if(br?.hasPlatformEvidence==true)word("已确认","確定済み")else word("未确认","未確定"),if(dr.hasPlatformEvidence)word("已确认","確定済み")else word("未确认","未確定"))
                    if(br?.receivedMinor!=dr.receivedMinor)field(word("平台实收","返済先受取額"),repaid(br?.receivedMinor),repaid(dr.receivedMinor))
                    if(br?.principalMinor!=dr.principalMinor)field(word("已还本金","返済元金"),repaid(br?.principalMinor),repaid(dr.principalMinor))
                    if(br?.interestMinor!=dr.interestMinor)field(word("实付利息","実支払利息"),repaid(br?.interestMinor),repaid(dr.interestMinor))
                    if(br?.feeMinor!=dr.feeMinor)field(word("平台费用","返済先手数料"),repaid(br?.feeMinor),repaid(dr.feeMinor))
                    if(br?.clearingDate!=dr.clearingDate)field(word("还款确认日","返済確定日"),br?.clearingDate?:unknown,dr.clearingDate?:unknown)
                    if(br?.paymentType!=dr.paymentType)field(word("还款类型","返済種別"),br?.let{repaymentTypeLabel(com.yohaku.expensetracker.domain.finance.RepaymentType.valueOf(it.paymentType))}.orEmpty(),repaymentTypeLabel(com.yohaku.expensetracker.domain.finance.RepaymentType.valueOf(dr.paymentType)))
                    @Composable fun allocationSummary(rows:List<FinancialRepaymentAllocationEntity>):String {
                        val finance by vm.financialState.collectAsStateWithLifecycle()
                        return rows.map{row->
                            val bill=row.billId?.let{id->
                                finance?.bills?.firstOrNull{it.id==id}?.let{bill->
                                    val plan=finance?.plans?.firstOrNull{it.id==bill.planId}
                                    listOfNotNull(plan?.let{billDisplayName(it.name,it.origin)},bill.confirmedDate?:bill.predictedDate,
                                        word("第 ${bill.number} 期","第 ${bill.number} 回")).joinToString(" · ")
                                }?:word("原账单","元の請求")
                            }
                            val contract=row.contractId?.let{id->s.contracts.firstOrNull{it.id==id}?.name?:removed}
                            val target=listOfNotNull(bill,contract).joinToString(" · ")
                            target+" · "+repaymentComposition(repaid(row.principalMinor),repaid(row.interestMinor),repaid(row.feeMinor))+
                                row.finalBillFeeMinor?.let{word(" · 结清累计息费 ","・完済時の利息・手数料累計 ")+repaid(it)}.orEmpty()
                        }.joinToString("\n")
                    }
                    if(change.beforeDetails?.repaymentAllocations!=change.afterDetails?.repaymentAllocations)field(word("还款分配","返済の充当"),allocationSummary(change.beforeDetails?.repaymentAllocations.orEmpty()),allocationSummary(change.afterDetails?.repaymentAllocations.orEmpty()))
                }
                val bc=change.beforeDetails?.contract;val dc=change.afterDetails?.contract
                if(bc!=null&&dc!=null) {
                    if(bc.name!=dc.name)field(word("合同名称","契約名"),bc.name,dc.name)
                    if(bc.mode!=dc.mode)field(word("借款模式","借入方式"),financeLabel(bc.mode),financeLabel(dc.mode))
                    if(bc.fundingAccountId!=dc.fundingAccountId)field(word("实际到账账户","実際の入金先口座"),s.accounts.firstOrNull{it.id==bc.fundingAccountId}?.name.orEmpty(),s.accounts.firstOrNull{it.id==dc.fundingAccountId}?.name.orEmpty())
                    if(bc.receivedMinor!=dc.receivedMinor)field(word("实际到账","実入金額"),bc.receivedMinor?.let{Money(Currency.valueOf(s.accounts.first{a->a.id==bc.fundingAccountId}.currency),it).display()}?:unknown,dc.receivedMinor?.let{Money(Currency.valueOf(s.accounts.first{a->a.id==dc.fundingAccountId}.currency),it).display()}?:unknown)
                }
                // The labels say what changed; the values open on demand.
                YDisclosure(date,shown==change.version,{shown=if(shown==change.version)null else change.version},Modifier.testTag("revision-${change.version}"),summary=fields.joinToString(word("、","・")){it.first},toggleTag="revision-toggle-${change.version}"){RecordFacts(fields,audit=true,info=info)}
            }
            }
        }
    }
}

@Composable private fun financialFeePositionName(position:String):String=when(position) {
    "WITHHELD"->word("预扣费用","天引手数料")
    "INCLUDED_PAYMENT"->word("还款内含利息及平台费用","返済に含む利息・返済先手数料")
    else->feePositionName(TransferFeePosition.valueOf(position))
}

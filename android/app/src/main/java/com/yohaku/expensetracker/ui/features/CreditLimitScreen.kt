package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

@Composable internal fun limitLabel(value:String?,delayDays:Int=0)=when(value) {
    "TOTAL_ONLY"->word("共用总额度","総枠を共用")
    "SEPARATE_CAPS"->word("总额与子额度分别限制","総枠と個別枠をそれぞれ制限")
    "SHARED_SUBPOOL"->word("分期与循环还款共用子额度","分割・リボの共通枠")
    "PRINCIPAL_ONLY"->word("只算本金","元金のみ")
    "PLATFORM_ONLY"->word("只记录平台数值","返済先の値のみ記録")
    "TRANSACTION_DATE"->word("交易当天","取引日")
    "ACCOUNT_POSTING_DATE"->word("账户入账当天","口座計上日")
    "PAYMENT_DATE"->if(delayDays==0)word("付款当天恢复","支払日に回復")else word("付款后 $delayDays 天恢复","支払の $delayDays 日後に回復")
    "PLATFORM_CONFIRMATION"->word("平台确认还款时恢复","返済先の確認日に回復")
    "MANUAL"->word("逐笔确认恢复","回復を個別に確認")
    "TOTAL"->word("总额度","総枠")
    "INSTALLMENT"->word("分期额度","分割枠")
    "REVOLVING"->word("循环还款额度","リボ枠")
    "limit.config"->word("还没设置额度","利用枠が未設定")
    "limit.basisChanged"->word("有旧记录被改动，已用额度需更新","過去の記録が変わりました。利用中の額を更新してください")
    "limit.backdated"->word("补记了更早的消费，已用额度需更新","以前の日付の記録が追加されました。利用中の額を更新してください")
    "limit.unknownPrincipal"->word("部分占用或恢复的本金未知","一部の利用・回復元金が不明")
    "limit.unknownMode"->word("付款方式或本金分配未知，子额度无法估算","支払方式・元金充当が不明のため個別枠は見積もれません")
    "limit.platformOnly"->word("只记录平台数值，不估算","返済先の値のみ記録・見積もりなし")
    "limit.sharing"->word("共享方式未设置","共用方法が未設定")
    "limit.recovery"->word("恢复规则未设置","回復条件が未設定")
    "limit.usageStart"->word("开始占用时间未设置","使用開始の時点が未設定")
    "limit.negativeUsage"->word("估算的已用额度小于 0，请更新已用额度","見積もりの利用中の額が0未満です。利用中の額を更新してください")
    "limit.groupChanged"->word("成员或其设置已变，共享额度需更新","所属口座・条件が変わりました。共通枠を更新してください")
    else->word("未确定","未設定")
}

/** Observation scope qualifies availability, not the configured credit cap. */
@Composable internal fun observationScopeName(scope:String)=when(scope){
    "TOTAL"->word("整体","全体")
    "INSTALLMENT"->word("分期","分割")
    "REVOLVING"->word("循环还款","リボ")
    else->word("未知","不明")
}

@Composable internal fun observationScopeSuffix(scope:String)=if(scope=="TOTAL")"" else " · "+observationScopeName(scope)

@Composable internal fun limitMoney(currency:Currency,value:Long?)=value?.let{Money(currency,it).display()}?:word("未知","不明")
/** What setting up an estimate still needs, as opposed to something that went wrong with one. */
private val limitSetupIssues=listOf("limit.sharing","limit.recovery","limit.usageStart")

/** Estimated room as the figure, how much of the cap is taken as a bar, and the two amounts behind it. */
@Composable internal fun LimitRoom(title:String,value:LimitAmount,available:Long?,currency:Currency,modifier:Modifier=Modifier,size:Int=34,info:String?=null) {
    val t=LocalYohaku.current
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            YText(title,if(size>=30)t.type.body else t.type.label,Modifier.weight(1f,fill=false),color=t.muted)
            info?.let{YInfo(title,it)}
        }
        YText(available?.let{"≈ "+Money(currency,it).display()}?:word("未知","不明"),size,number=true,lineHeightMultiplier=1.2f)
        val cap=value.capacityMinor;val used=value.usedMinor
        if(cap!=null&&cap>0&&used!=null)SpendMeter(used.toFloat()/cap)
        if(cap!=null||used!=null)YText(word("已用 ${limitMoney(currency,used)} / 总额 ${limitMoney(currency,cap)}","利用中 ${limitMoney(currency,used)} / 総枠 ${limitMoney(currency,cap)}"),t.type.label,color=t.muted)
        value.excessMinor?.takeIf{it>0}?.let{YText(word("预计超额 ","予測超過 ")+Money(currency,it).display(),t.type.body,color=t.warm)}
    }
}

@Composable internal fun CreditLimitPending(vm:AppViewModel) {
    val failure=vm.creditLimitReadFailure.collectAsStateWithLifecycle().value
    if(failure==null)YProgress(Modifier.testTag("limit-loading"))
    else ReadFailure(word("额度资料读取失败","利用枠情報を読み込めません"),failure,vm::retryCreditLimitRead)
}

@Composable internal fun CreditLimitSection(s:BookSnapshot,a:AccountEntity,f:FinancialGraph,vm:AppViewModel,onRecord:(EventEntity)->Unit) {
    val graph by vm.creditLimitState.collectAsStateWithLifecycle()
    val l=graph?.takeIf{it.book.id==s.book.id}
    if(l==null){CreditLimitPending(vm);return}
    val t=LocalYohaku.current
    val today=LocalDate.now(vm.repository.clock).toString()
    val value=accountCreditLimit(s,f,l,a.id,today)
    val c=Currency.valueOf(a.currency)
    val config=value.config
    var editor by rememberSaveable(s.book.id,a.id){mutableStateOf<String?>(null)}
    var target by rememberSaveable(s.book.id,a.id){mutableStateOf<String?>(null)}
    var voidId by rememberSaveable(s.book.id,a.id){mutableStateOf<String?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    fun open(kind:String,id:String?=null){target=id;editor=kind}
    val group=value.groupId?.let{id->l.groups.first{it.id==id}}
    Panel(Modifier.testTag("limit-estimate")) {
        val capOnly=config!=null && config.totalMinor!=null && listOf(config.usedTotalMinor,config.installmentMinor,config.revolvingMinor,config.combinedMinor,config.usedInstallmentMinor,config.usedRevolvingMinor).all{it==null}
        when {
            config==null->YText(limitLabel("limit.config"),t.type.section)
            capOnly->{
                YText(limitLabel("TOTAL"),t.type.body,color=t.muted)
                YText(limitMoney(c,config.totalMinor),34,Modifier.testTag("limit-cap-only"),number=true,lineHeightMultiplier=1.2f)
            }
            else->{
                LimitRoom(word("可用额度 · 估算","利用可能額・見積もり"),value.total,value.effectiveTotalMinor,c,
                    info=word("按已用额度和之后的记录估算，平台确认的数值另列。额度不是现金，不计入资产、收入或预算。","利用中の額とその後の記録からの見積もりで、返済先の確認値は別に表示します。利用枠は現金ではなく、資産・収入・予算に含めません。"))
                if(group!=null&&value.total.availableMinor!=null&&value.effectiveTotalMinor!=value.total.availableMinor)
                    YText(word("受「${group.name}」限制，本账户自身可用 ${limitMoney(c,value.total.availableMinor)}","「${group.name}」の制限内・当口座の枠では ${limitMoney(c,value.total.availableMinor)}"),t.type.label)
                Column(Modifier.padding(start=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    @Composable fun sub(label:String,amount:LimitAmount,tag:String)=LimitRoom(label,amount,amount.availableMinor,c,Modifier.testTag("limit-sub-$tag"),20)
                    if(config.sharing=="SEPARATE_CAPS"){sub(word("分期","分割"),value.installment,"INSTALLMENT");sub(word("循环还款","リボ"),value.revolving,"REVOLVING")}
                    if(config.sharing=="SHARED_SUBPOOL")sub(word("分期与循环还款共用","分割・リボ共通"),value.installment,"SHARED")
                }
            }
        }
        if(config!=null&&!capOnly) {
            val missing=value.issues.filter{it in limitSetupIssues}
            if(missing.isNotEmpty())YLink(missing.map{limitLabel(it)}.joinToString(" · "),{open("config-rules")},Modifier.testTag("limit-setup-missing"),arrow=true)
            (value.issues-missing.toSet()).forEach{YText(limitLabel(it),t.type.label,color=if(it=="limit.platformOnly")t.muted else t.warm)}
        }
        val outdated=value.issues.any{it in setOf("limit.basisChanged","limit.backdated","limit.negativeUsage")}
        YButton(if(config==null)word("设置额度","利用枠を設定")else if(outdated)word("更新已用额度","利用中の額を更新")else word("修改额度","利用枠を変更"),{open("config")},
            Modifier.testTag("limit-configure"),primary=config==null||outdated,enabled=!busy)
        config?.let{
            var rules by rememberSaveable(a.id){mutableStateOf(false)}
            YDisclosure(word("计算方式","計算方法"),rules,{rules=!rules},toggleTag="limit-rules-facts",summary=word("自 ${md(it.basisDate)} 的已用额度起算","${md(it.basisDate)} の利用中の額から計算")){LimitConfigFacts(it,c)}
        }
    }
    val late=if(config!=null && "limit.backdated" in value.issues)pendingLimitMovements(s,f,l,config) else emptyList()
    val priorObservation=l.observations.filter{it.accountId==a.id && it.scope=="TOTAL" && config!=null &&
        OffsetDateTime.parse(it.observedAt).toLocalDate().toString()<=config.basisDate}.maxByOrNull{Instant.parse(it.observedAt)}
    late.forEach{m->Panel(Modifier.testTag("limit-check-late")) {
        YText(word("这笔补记算进已用额度了吗？","この記録は利用中の額に含まれていますか？"),t.type.section)
        val event=s.visibleById[m.sourceId]
        val name=listOfNotNull(md(m.date),event?.merchant?.takeIf{it.isNotBlank()},limitMoney(c,m.total)).joinToString(" · ")
        if(event!=null)YLink(name,{onRecord(event)},arrow=true) else YText(name,t.type.body)
        RecordFacts(listOfNotNull(config?.let{word("${md(it.basisDate)} 的已用额度","${md(it.basisDate)} の利用中の額") to limitMoney(c,it.usedTotalMinor)},
            priorObservation?.let{obs->word("平台 ${md(OffsetDateTime.parse(obs.observedAt).toLocalDate().toString())} 显示可用","返済先 ${md(OffsetDateTime.parse(obs.observedAt).toLocalDate().toString())} の利用可能額") to limitMoney(c,obs.availableMinor)}))
        YActionRow {
            YButton(word("已包含","含まれている"),{open("late-ALREADY_INCLUDED",m.id)},Modifier.testTag("limit-late-included"),enabled=!busy)
            YButton(word("未包含","含まれていない"),{open("late-NOT_INCLUDED",m.id)},Modifier.testTag("limit-late-excluded"),enabled=!busy)
        }
    }}
    ThemeSection(word("平台显示的可用额","返済先の利用可能額"),word("记录","記録"),{open("observation")},linkTag="limit-observe")
    LimitObservations(s,f,l,vm,a.id,null,c){open("adopt",it.id)}
    var advanced by rememberSaveable(a.id){mutableStateOf(false)}
    var history by rememberSaveable(a.id){mutableStateOf(false)}
    YDisclosure(word("共享额度与恢复","共通枠と回復"),advanced,{advanced=!advanced},toggleTag="limit-advanced",summary=group?.name.orEmpty()) {
        if(group!=null)LimitGroupPanel(s,f,l,vm,group,today,c,busy,{open("group",group.id)},{open("group-observation",group.id)},{open("group-adopt",it.id)})
        else YButton(word("建立共享额度组","共通枠を作成"),{open("group")},Modifier.testTag("limit-group-add"),enabled=!busy)
        LimitRecoveries(s,f,l,a,c,busy,onRecord,{open("recovery",it)},{voidId=it})
    }
    val versions=l.configs.filter{it.accountId==a.id}.sortedByDescending{it.version}
    if(versions.isNotEmpty()||group!=null)YDisclosure(word("设置历史","設定の履歴"),history,{history=!history},toggleTag="limit-history",summary=word("${versions.size} 次","${versions.size} 件")) {
        versions.forEach{version->FinancialRepaymentSummary(version.effectiveFrom+" · v${version.version}","limit-version-${version.version}") {
            BasisCheckFacts(version,l)
            RecordFacts(listOf(limitLabel("TOTAL") to limitMoney(c,version.totalMinor),word("已用额度","利用中の額") to limitMoney(c,version.usedTotalMinor)))
            LimitConfigFacts(version,c)
        }}
        group?.let{g->
            val rows by remember(g.id){vm.repository.db.creditLimitDao().groupRevisions(s.book.id,g.id)}.collectAsStateWithLifecycle(emptyList())
            rows.forEach{row->
                val archived=vm.repository.json.decodeFromString<CreditLimitGroupArchive>(row.json)
                FinancialRepaymentSummary(archived.group.name+" · v${row.version}","limit-group-version-${row.version}") {
                    RecordFacts(listOf(word("日期","日付") to archived.group.basisDate,word("总额度","総枠") to limitMoney(c,archived.group.totalMinor),word("已用额度","利用中の額") to limitMoney(c,archived.group.usedMinor),
                        word("成员","所属口座") to archived.accountIds.joinToString(" · "){id->s.accounts.first{it.id==id}.name}))
                }
            }
        }
    }
    editor?.let{kind->
        val close={editor=null}
        when {
            kind=="config"||kind=="config-rules"->CreditLimitConfigEditor(s,a,config,vm,close,kind=="config-rules")
            kind=="adopt"->l.observations.find{it.id==target}?.let{obs->
                FinancialDraftHost(s,FinancialDraftContext("LIMIT_CONFIG",a.id,targetId=obs.id,mode="adopt"),vm,close){CreditLimitConfigEditorContent(s,a,config,vm,close,obs)}
            }
            kind=="group-adopt"->l.observations.find{it.id==target}?.let{obs->
                if(group!=null)FinancialDraftHost(s,FinancialDraftContext("LIMIT_GROUP",a.id,targetId=obs.id,mode="adopt"),vm,close){CreditLimitGroupEditorContent(s,a,group,l,vm,close,obs)}
            }
            kind.startsWith("late-")->late.find{it.id==target}?.let{m->
                if(config!=null)FinancialDraftHost(s,FinancialDraftContext("LIMIT_CONFIG",a.id,targetId=m.id,mode="late"),vm,close){LateLimitEditor(s,config,m,vm,close,kind.removePrefix("late-"))}
            }
            kind=="group"->CreditLimitGroupEditor(s,a,l.groups.firstOrNull{it.id==target},l,vm,close)
            else->CreditLimitFactEditor(s,a,l,kind,target,vm,close)
        }
    }
    voidId?.let{id->YSheet(word("作废这次恢复确认？","この回復確認を無効にしますか？"),{voidId=null},danger=true) {
        YText(word("额度会重新计算，付款记录不变。","利用枠を再計算します。支払の記録は変わりません。"),t.type.body)
        YButton(word("作废","無効にする"),{vm.execute(onSuccess={voidId=null}){vm.repository.voidCreditLimitRecovery(s.book.id,id);vm.haptic(Haptic.Removed)}},Modifier.fillMaxWidth().testTag("limit-void-confirm"),primary=true,danger=true,enabled=!busy)
    }}
}

@Composable private fun LimitGroupPanel(s:BookSnapshot,f:FinancialGraph,l:CreditLimitGraph,vm:AppViewModel,group:CreditLimitGroupEntity,today:String,c:Currency,busy:Boolean,
    onEdit:()->Unit,onRecord:()->Unit,onAdopt:(CreditLimitObservationEntity)->Unit) {
    val t=LocalYohaku.current
    val estimate=groupCreditLimit(s,f,l,group.id,today)
    FinancialRepaymentSummary(group.name,"limit-group") {
        LimitRoom(word("可用额度 · 估算","利用可能額・見積もり"),estimate.total,estimate.total.availableMinor,c,size=24)
        YText(l.members.filter{it.groupId==group.id}.joinToString(" · "){m->s.accounts.first{it.id==m.accountId}.name},t.type.label)
        estimate.issues.forEach{YText(limitLabel(it),t.type.label,color=t.warm)}
        LimitObservations(s,f,l,vm,null,group.id,c,onAdopt)
        YActionRow {
            YButton(word("修改共享额度","共通枠を変更"),onEdit,Modifier.testTag("limit-group-edit"),enabled=!busy)
            YButton(word("记录平台可用额","返済先の利用可能額を記録"),onRecord,Modifier.testTag("limit-group-observe"),enabled=!busy)
        }
    }
}

/** One line per repayment: waiting to be confirmed, or how much of its principal has already come back. */
@Composable private fun LimitRecoveries(s:BookSnapshot,f:FinancialGraph,l:CreditLimitGraph,a:AccountEntity,c:Currency,busy:Boolean,onRecord:(EventEntity)->Unit,onRecover:(String)->Unit,onVoid:(String)->Unit) {
    val t=LocalYohaku.current
    val payments=limitPayments(s,f,a.id).sortedByDescending{it.date}
    val recoveries=l.recoveries.filter{it.accountId==a.id}.sortedByDescending{it.createdAt}
    if(payments.isEmpty()&&recoveries.isEmpty())return
    var all by rememberSaveable(a.id){mutableStateOf(false)}
    val rows=payments.map{it.eventId}+recoveries.map{it.eventId}.filter{id->payments.none{it.eventId==id}}.distinct()
    FinancialRepaymentSummary(word("还款后恢复的额度","返済で回復した枠"),"limit-recoveries",
        info=word("平台实际恢复了多少，以逐笔确认为准；确认一部分后，其余本金仍算占用。","実際の回復額は個別の確認を優先します。一部だけ確認した場合、残りの元金は利用中のままです。")) {
        (if(all)rows else rows.take(3)).forEach{id->
            val payment=payments.firstOrNull{it.eventId==id}
            val own=recoveries.filter{it.eventId==id}
            val valid=own.filter{it.voidedAt==null}
            val recovered=valid.sumOf{it.principalMinor}
            val changed=valid.any{payment==null||payment.proof!=it.sourceProof}
            var expanded by rememberSaveable(id){mutableStateOf(false)}
            Column(Modifier.fillMaxWidth().testTag("limit-recovery-$id")) {
                val name=payment?.let{md(it.date)+" · "+limitMoney(c,it.principalMinor)}
                    ?:if(id in s.visibleById)word("原付款","元の支払") else word("原付款已移除","元の支払は削除済み")
                @Composable fun recoveryLine(r:CreditLimitRecoveryEntity){
                    val date=if(r.date==payment?.date&&valid.size==1)"" else md(r.date)+" "
                    YText(date+word("已恢复 ","回復済み ")+limitMoney(c,r.principalMinor),t.type.label,color=if(changed)t.warm else t.accent)
                    YLink(word("作废","無効にする"),{if(!busy)onVoid(r.id)},Modifier.testTag("limit-void-${r.id}"),danger=true)
                }
                YActionRow {
                    s.visibleById[id]?.let{e->YLink(name,{onRecord(e)},arrow=true)}?:YText(name,t.type.body)
                    if(valid.size==1)recoveryLine(valid.single())
                    if(valid.size>1)YLink(word("已恢复 ","回復済み ")+limitMoney(c,recovered)+
                        if(expanded)word(" · 收起"," · 閉じる") else word(" · ${valid.size} 笔"," · ${valid.size} 件"),
                        {expanded=!expanded},Modifier.testTag("limit-recovery-details-$id"))
                    if(payment!=null&&!changed) {
                        if(payment.principalMinor==null)YText(word("本金未知，暂不能确认","元金が不明のため確認できません"),t.type.label,color=t.warm)
                        else if(payment.principalMinor>recovered)YButton(word("确认恢复","回復を確認"),{onRecover(id)},Modifier.testTag("limit-recover-$id"),enabled=!busy,compact=true,inline=true)
                    }
                }
                if(valid.size>1&&expanded)valid.forEach{r->YActionRow{recoveryLine(r)}}
                if(changed)YText(word("付款已改动，请作废后重新确认","支払が変更されています。無効にして確認し直してください"),t.type.label,color=t.warm)
                val voided=own.size-valid.size
                if(voided>0)YText(word("已作废 ${voided} 次确认","無効にした確認 ${voided} 件"),t.type.label,color=t.muted)
            }
        }
        if(rows.size>3&&!all)YLink(word("全部 ${rows.size} 笔","全 ${rows.size} 件"),{all=true},Modifier.testTag("limit-recoveries-all"))
    }
}

@Composable internal fun LimitConfigFacts(config:CreditLimitConfigEntity,c:Currency) {
    RecordFacts(buildList {
        if(config.sharing!=null)add(word("共享方式","共用方法") to limitLabel(config.sharing))
        if(config.sharing=="SEPARATE_CAPS"){add(word("分期上限","分割上限") to limitMoney(c,config.installmentMinor));add(word("循环还款上限","リボ上限") to limitMoney(c,config.revolvingMinor))}
        if(config.sharing=="SHARED_SUBPOOL")add(word("分期与循环还款共用上限","分割・リボの共通上限") to limitMoney(c,config.combinedMinor))
        if(config.sharing in listOf("SEPARATE_CAPS","SHARED_SUBPOOL")){add(word("分期已用","分割の利用中の額") to limitMoney(c,config.usedInstallmentMinor));add(word("循环还款已用","リボの利用中の額") to limitMoney(c,config.usedRevolvingMinor))}
        add(word("计入已用的金额","利用に数える額") to limitLabel(config.usageBasis))
        add(word("从哪天起占用","使用開始の時点") to limitLabel(config.usageStart))
        add(word("还款后何时恢复","返済後の回復") to limitLabel(config.recovery,config.recoveryDelayDays))
        add(word("已用额度的日期","利用中の額の日付") to config.basisDate)
        add(word("生效日","適用日") to config.effectiveFrom+" · v${config.version}")
        add(word("时区","タイムゾーン") to zoneLabel(config.zoneId))
    })
}

/** The latest figure for each scope; earlier ones fold away and can still be adopted. */
@Composable private fun LimitObservations(s:BookSnapshot,f:FinancialGraph,l:CreditLimitGraph,vm:AppViewModel,accountId:String?,groupId:String?,c:Currency,onAdopt:(CreditLimitObservationEntity)->Unit) {
    val t=LocalYohaku.current
    val rows=l.observations.filter{it.accountId==accountId&&it.groupId==groupId}.sortedByDescending{Instant.parse(it.observedAt)}
    if(rows.isEmpty()){YText(word("还没有记录","まだ記録がありません"),t.type.label,color=t.muted);return}
    val today=LocalDate.now(vm.repository.clock).toString()
    val basis=remember(s,f,l,accountId,groupId,today){vm.repository.creditLimitObservationBasis(FinancialReviewState(s,f,l),accountId,groupId,today)}
    @Composable fun observation(obs:CreditLimitObservationEntity,size:Int)=Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        val time=OffsetDateTime.parse(obs.observedAt)
        if(obs.scope!="TOTAL"||groupId!=null)YText(word("可用额","利用可能額")+observationScopeSuffix(obs.scope),t.type.label,color=t.muted)
        YText(Money(c,obs.availableMinor).display(),size,number=true)
        YText(word("平台","返済先")+" · "+md(time.toLocalDate().toString())+" %02d:%02d".format(time.hour,time.minute),t.type.label,Modifier.testTag("finance-time-observation-${obs.id}"),color=t.muted)
        if(basis!=obs.basisJson)YText(word("之后有新记录","その後に新しい記録あり"),t.type.label,color=t.warm)
        YButton(word("用这个值更新","この値で更新"),{onAdopt(obs)},Modifier.testTag("limit-adopt-${obs.id}"),compact=true)
    }
    val latest=rows.distinctBy{it.scope}
    latest.forEach{observation(it,24)}
    val earlier=rows-latest.toSet()
    if(earlier.isEmpty())return
    var open by rememberSaveable(accountId,groupId){mutableStateOf(false)}
    var chosen by rememberSaveable(accountId,groupId){mutableStateOf<String?>(null)}
    YDisclosure(word("历史记录","過去の記録"),open,{open=!open},toggleTag="limit-observations-earlier",summary=earlier.size.toString()) {
        earlier.forEach{obs->
            if(chosen==obs.id)observation(obs,18)
            else FinancialCompactRow(md(OffsetDateTime.parse(obs.observedAt).toLocalDate().toString()),Money(c,obs.availableMinor).display(),word("可用额","利用可能額")+observationScopeSuffix(obs.scope),"limit-observation-${obs.id}"){chosen=obs.id}
        }
    }
}

@Composable internal fun zoneLabel(id:String):String {
    val locale=if(LocalLanguage.current=="ja")java.util.Locale.JAPANESE else java.util.Locale.CHINESE
    return remember(id,locale){runCatching{ZoneId.of(id).getDisplayName(java.time.format.TextStyle.FULL,locale)}.getOrDefault(id)}
}

/** Zones this book can meet: the saved one, Japan, China and the phone's own. */
@Composable internal fun ZoneField(label:String,value:String,device:ZoneId,onChange:(String)->Unit,modifier:Modifier=Modifier) =
    YSelect(label,value,listOf(value,"Asia/Tokyo","Asia/Shanghai",device.id).filter{it.isNotBlank()}.distinct().map{it to zoneLabel(it)},onChange,modifier)

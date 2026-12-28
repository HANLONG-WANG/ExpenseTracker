package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import kotlinx.serialization.json.*

@Composable private fun CreditLimitReviewContent(review:CreditLimitReview,vm:AppViewModel) {
    val t=LocalYohaku.current
    val limits=review.before.limits
    val accounts=review.before.ledger.accounts
    val c=Currency.valueOf(review.config?.currency?:review.group?.currency?:review.observation?.groupId?.let{id->limits.groups.first{it.id==id}.currency}
        ?:accounts.first{it.id==(review.recovery?.accountId?:review.observation?.accountId)}.currency)
    review.observation?.let{
        YText(word("可用额","利用可能額")+" "+Money(c,it.availableMinor).display()+observationScopeSuffix(it.scope),t.type.section,Modifier.testTag("limit-observation-available"))
        FinancialTime(Instant.parse(it.observedAt),OffsetDateTime.parse(it.observedAt).offset,"observation-preview")
    }
    review.recovery?.let{RecordFacts(listOf(word("恢复的本金","回復した元金") to Money(c,it.principalMinor).display(),word("恢复日","回復日") to it.date))}
    review.estimate?.let{estimate->FinancialRepaymentSummary(word("保存后","保存後"),"limit-review-estimate") {
        LimitRoom(word("可用额度 · 估算","利用可能額・見積もり"),LimitAmount(null,null,null,estimate.total.excessMinor),estimate.effectiveTotalMinor,c,size=24)
        if(review.config==null)RecordFacts(listOf(word("已用","利用中") to limitMoney(c,estimate.total.usedMinor)))
        estimate.groupId?.let{id->
            val group=limits.groups.first{it.id==id}
            if(estimate.total.availableMinor!=estimate.effectiveTotalMinor)YText(word("受「${group.name}」限制，本账户自身可用 ${limitMoney(c,estimate.total.availableMinor)}","「${group.name}」の制限内・当口座の枠では ${limitMoney(c,estimate.total.availableMinor)}"),t.type.label)
        }
        estimate.issues.forEach{YText(limitLabel(it),t.type.label,color=if(it=="limit.platformOnly")t.muted else t.warm)}
    }}
    review.groupEstimate?.let{estimate->FinancialRepaymentSummary(word("保存后","保存後")+" · "+estimate.group.name,"limit-review-group") {
        LimitRoom(word("可用额度 · 估算","利用可能額・見積もり"),LimitAmount(null,null,null,estimate.total.excessMinor),estimate.total.availableMinor,c,size=24)
        estimate.issues.forEach{YText(limitLabel(it),t.type.label,color=t.warm)}
    }}
    review.config?.let{config->
        BasisCheckFacts(config,limits)
        val old=limits.configs.filter{it.accountId==config.accountId}.maxByOrNull{it.version}
        fun row(value:CreditLimitConfigEntity)=vm.repository.json.encodeToJsonElement(CreditLimitConfigEntity.serializer(),value).jsonObject
        val changes=FinancialDisplayFacts.limitChanges(old?.let(::row),row(config))
        // The day it counts from moves with every save, so it only leads when nothing else changed.
        val main=changes.filterNot{it.fieldKey in setOf("effectiveFrom","basisDate","zoneId","recoveryDelayDays")||old==null&&it.after==JsonNull}
        FinancialChangeSummary{FinancialFieldChanges(main.ifEmpty{changes},c,first=old==null)}
        FinancialFullDetails{LimitConfigFacts(config,c)}
    }
    review.group?.let{group->
        val old=limits.groups.firstOrNull{it.id==group.id}
        Json.decodeFromString<GroupLimitAnchor>(group.basisJson).adoption?.let{check->
            val obs=limits.observations.single{it.id==check.observationId}
            YText(word("采用平台 ${md(group.basisDate)} 的可用额 ${limitMoney(c,obs.availableMinor)}","返済先 ${md(group.basisDate)} の利用可能額 ${limitMoney(c,obs.availableMinor)} を採用"),t.type.body)
            YText(check.evidence,t.type.label)
        }
        fun row(value:CreditLimitGroupEntity)=vm.repository.json.encodeToJsonElement(CreditLimitGroupEntity.serializer(),value).jsonObject
        FinancialChangeSummary {
            FinancialFieldChanges(FinancialDisplayFacts.fields(old?.let(::row),row(group),FinancialDisplayFacts.limitGroupFields),c,first=old==null)
            YText(review.members.joinToString(" · "){id->accounts.first{it.id==id}.name},t.type.label)
        }
    }
}

@Composable private fun CreditLimitReviewActions(review:CreditLimitReview,vm:AppViewModel,onClose:()->Unit,onStale:()->Unit) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val busy by vm.busy.collectAsStateWithLifecycle()
    YButton(if(review.observation!=null||review.recovery!=null)word("保存","保存")else word("保存额度","利用枠を保存"),{
        var saved=false
        vm.execute(onSuccess={if(saved)onClose()else onStale()}){saved=commitFinancialDraft(draftSession){if(vm.repository.commitCreditLimit(review))"saved"else null}!=null}
    },Modifier.fillMaxWidth().testTag("limit-confirm"),primary=true,enabled=!busy)
}

/** Fill in, check, save. [gaps] is what the check still waits for; [open] unfolds the section such a field sits in. */
@Composable private fun CreditLimitFlow(title:String,vm:AppViewModel,onClose:()->Unit,previewTag:String,gaps:List<FormGap>,targets:FormTargets,preview:suspend ()->CreditLimitReview,open:(String)->Unit={},form:@Composable ColumnScope.()->Unit) {
    var review by remember{mutableStateOf<CreditLimitReview?>(null)}
    var stale by remember{mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val formScroll:ScrollState=rememberScrollState();val reviewScroll:ScrollState=rememberScrollState()
    LaunchedEffect(review){if(review!=null)reviewScroll.scrollTo(0)}
    val r=review
    FinancialFlow(title,step=if(r!=null)1 else 0,onClose=onClose,onBack={review=null},scrollState=if(r!=null)reviewScroll else formScroll,actions={
        if(r!=null)CreditLimitReviewActions(r,vm,onClose){review=null;stale=true}
        else {
            FormGapHint(gaps,targets,open)
            YButton(word("预览","確認へ進む"),{vm.execute{review=preview()}},Modifier.fillMaxWidth().testTag(previewTag),primary=true,enabled=!busy&&gaps.isEmpty())
        }
    }) {
        if(r!=null)CreditLimitReviewContent(r,vm)
        else {
            if(stale)FinanceRefreshed()
            FinancialDraftNotice()
            form()
        }
    }
}

@Composable internal fun CreditLimitConfigEditor(s:BookSnapshot,a:AccountEntity,old:CreditLimitConfigEntity?,vm:AppViewModel,onClose:()->Unit,rules:Boolean=false) {
    FinancialDraftHost(s,FinancialDraftContext("LIMIT_CONFIG",a.id),vm,onClose){CreditLimitConfigEditorContent(s,a,old,vm,onClose,rules=rules)}
}

@Composable internal fun CreditLimitConfigEditorContent(s:BookSnapshot,a:AccountEntity,old:CreditLimitConfigEntity?,vm:AppViewModel,onClose:()->Unit,obs:CreditLimitObservationEntity?=null,rules:Boolean=false) {
    val t=LocalYohaku.current
    val c=Currency.valueOf(a.currency);val today=LocalDate.now(vm.repository.clock).toString()
    val credit=a.type==AccountType.CREDIT.name
    val defaultZone=com.yohaku.expensetracker.domain.model.Currency.valueOf(a.currency).billingZone
    fun text(n:Long?)=n?.let{Money(c,it).decimal.toPlainString()}.orEmpty()
    fun amount(raw:String)=raw.takeIf{it.isNotBlank()}?.let{Money.parse(it,c).minor}
    var total by financialField("total"){text(old?.totalMinor)}
    var split by financialField("split"){text(old?.installmentMinor)}
    var revo by financialField("revo"){text(old?.revolvingMinor)}
    var combined by financialField("combined"){text(old?.combinedMinor)}
    var evidence by financialField("basisEvidence"){""}
    // Usage is always asked again; an old figure is never silently advanced to today.
    var used by financialField("used"){""}
    var usedSplit by financialField("usedSplit"){""}
    var usedRevo by financialField("usedRevo"){""}
    var basisDate by financialField("basisDate"){obs?.let{OffsetDateTime.parse(it.observedAt).toLocalDate().toString()}?:today}
    var effective by financialField("effective"){today}
    var zone by financialField("zone"){old?.zoneId?:defaultZone}
    var delay by financialField("recoveryDelayDays"){(old?.recoveryDelayDays?:0).toString()}
    var sharing by financialField("sharing"){old?.sharing}
    var recovery by financialField("recovery"){old?.recovery}
    var usage by financialField("usage"){old?.usageBasis}
    var start by financialField("start"){old?.usageStart}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val configured=listOf(sharing,recovery,usage,start).any{it!=null}
    var method by remember{mutableStateOf(rules||configured)}
    var advanced by remember{mutableStateOf(zone!=defaultZone||obs==null&&(basisDate!=today||effective!=today))}
    val unknown=word("未知","不明");val undecided=word("未确定","未設定")
    val targets=remember{FormTargets()}
    val gaps=buildList {
        // Taking over the platform's figure means every number behind it has to be known.
        if(obs!=null) {
            fun need(key:String,label:String,value:String)=if(value.minorOrNull(c)==null)add(FormGap(key,label))else false
            need("total",word("总额度","総枠"),total)
            need("used",word("当前已用","現在の利用中の額"),used)
            if(evidence.isBlank())add(FormGap("evidence",word("核实依据","確認根拠")))
            if(credit&&sharing==null)add(FormGap("sharing",word("共享方式","共用方法")))
            if(credit&&obs.scope!="TOTAL")when(sharing) {
                CreditLimitSharing.SHARED_SUBPOOL.name->{
                    need("combined",word("分期与循环还款共用上限","分割・リボの共通上限"),combined)
                    need("usedSplit",word("分期已用","分割の利用中の額"),usedSplit)
                    need("usedRevo",word("循环还款已用","リボの利用中の額"),usedRevo)
                }
                CreditLimitSharing.SEPARATE_CAPS.name->if(obs.scope=="INSTALLMENT") {
                    need("split",word("分期上限","分割上限"),split)
                    need("usedSplit",word("分期已用","分割の利用中の額"),usedSplit)
                }else {
                    need("revo",word("循环还款上限","リボ上限"),revo)
                    need("usedRevo",word("循环还款已用","リボの利用中の額"),usedRevo)
                }
            }
            if(usage==null)add(FormGap("usage",word("计入已用的金额","利用に数える額")))
            if(start==null)add(FormGap("start",word("从哪天起占用","使用開始の時点")))
            if(recovery==null)add(FormGap("recovery",word("还款后何时恢复","返済後の回復")))
        }
        if(recovery=="PAYMENT_DATE"&&delay.toIntOrNull()==null)add(FormGap("delay",word("付款后第几天","支払後の日数")))
    }
    /** Only an amount that may stay blank is shown as unknown. */
    fun hint(key:String)=unknown.takeIf{gaps.none{it.target==key}}
    CreditLimitFlow(word("额度","利用枠"),vm,onClose,"limit-preview",gaps,targets,{
        val separate=credit&&sharing=="SEPARATE_CAPS"
        val parts=credit&&sharing!="TOTAL_ONLY"
        vm.repository.previewCreditLimit(s.book.id,CreditLimitInput(a.id,amount(total),if(separate)amount(split)else null,if(separate)amount(revo)else null,
            sharing?.let{CreditLimitSharing.valueOf(it)},if(credit&&sharing=="SHARED_SUBPOOL")amount(combined)else null,
            if(obs==null)effective else LocalDate.now(vm.repository.clock.withZone(ZoneId.of(zone))).toString(),basisDate,amount(used),
            if(parts)amount(usedSplit)else null,if(parts)amount(usedRevo)else null,recovery?.let{LimitRecovery.valueOf(it)},usage?.let{CreditLimitUsageBasis.valueOf(it)},zone,start?.let{CreditLimitUsageStart.valueOf(it)},
            if(recovery=="PAYMENT_DATE")delay.toInt()else 0,obs?.let{LimitBasisCheck(LimitBasisDecision.ADOPT_OBSERVATION,old?.id,evidence,it.id)}))
    },{if(it !in setOf("total","used","evidence"))method=true}) {
        YText(a.name,t.type.section)
        obs?.let{
            val label=word("平台 ${md(basisDate)} 显示可用","返済先 ${md(basisDate)} の利用可能額")+observationScopeSuffix(it.scope)
            RecordFacts(listOf(label to limitMoney(c,it.availableMinor)))
        }
        YField(word("总额度","総枠"),total,{total=it},targets.at("total").testTag("limit-total"),numeric=true,placeholder=hint("total"))
        YField(word("当前已用","現在の利用中の額"),used,{used=it},targets.at("used").testTag("limit-used"),numeric=true,placeholder=hint("used"),
            info=if(obs!=null)word("填写平台当天的实际已用额度。受共享组或子额度限制时，不能用总额减可用额。","返済先のその日の実際の利用額を入力します。共通枠や個別枠の制限がある場合、総枠から利用可能額を引いても求まりません。")
                else word("没有占用时填 0。应包含到今天为止已记的消费；之后再记的会自动累加。","利用がなければ 0 を入力します。今日までに記録した利用を含めてください。以後の記録は自動で加算します。"))
        if(obs!=null)YField(word("核实依据","確認根拠"),evidence,{evidence=it},targets.at("evidence").testTag("limit-evidence"),
            info=word("写明同一范围的总额、已用、共享限制和恢复条件从哪里看到。","同じ対象の総枠・利用中の額・共通枠の制限・回復条件をどこで確認したか入力してください。"))
        YDisclosure(word("计算方式","計算方法"),method,{method=!method},toggleTag="limit-method",summary=if(configured)listOfNotNull(sharing?.let{limitLabel(it)},recovery?.let{limitLabel(it,delay.toIntOrNull()?:0)}).joinToString(" · ")else undecided,
            info=word("贷款只算循环额度的本金，固定贷款不占用。手续费也占额度等特殊情况，请选“只记录平台数值”。","ローンは循環枠の元金だけを数え、固定ローンは含めません。手数料も枠を使う場合などは「返済先の値のみ記録」を選んでください。")) {
            if(credit) {
                YSelect(word("共享方式","共用方法"),sharing,listOf(null to undecided)+CreditLimitSharing.entries.map{it.name as String? to limitLabel(it.name)},{sharing=it},targets.at("sharing"))
                if(sharing==CreditLimitSharing.SEPARATE_CAPS.name) {
                    YField(word("分期上限","分割上限"),split,{split=it},targets.at("split"),numeric=true,placeholder=hint("split"))
                    YField(word("循环还款上限","リボ上限"),revo,{revo=it},targets.at("revo"),numeric=true,placeholder=hint("revo"))
                }
                if(sharing==CreditLimitSharing.SHARED_SUBPOOL.name)YField(word("分期与循环还款共用上限","分割・リボの共通上限"),combined,{combined=it},targets.at("combined"),numeric=true,placeholder=hint("combined"))
                if(sharing!=null&&sharing!=CreditLimitSharing.TOTAL_ONLY.name) {
                    YField(word("分期已用","分割の利用中の額"),usedSplit,{usedSplit=it},targets.at("usedSplit"),numeric=true,placeholder=hint("usedSplit"))
                    YField(word("循环还款已用","リボの利用中の額"),usedRevo,{usedRevo=it},targets.at("usedRevo"),numeric=true,placeholder=hint("usedRevo"))
                }
            }
            YSelect(word("计入已用的金额","利用に数える額"),usage,listOf(null to undecided)+CreditLimitUsageBasis.entries.map{it.name as String? to limitLabel(it.name)},{usage=it},targets.at("usage"))
            YSelect(word("从哪天起占用","使用開始の時点"),start,listOf(null to undecided)+CreditLimitUsageStart.entries.map{it.name as String? to limitLabel(it.name)},{start=it},targets.at("start"))
            YSelect(word("还款后何时恢复","返済後の回復"),recovery,listOf(null to undecided)+LimitRecovery.entries.map{it.name as String? to if(it==LimitRecovery.PAYMENT_DATE)word("付款后若干天恢复","支払の数日後に回復")else limitLabel(it.name)},{recovery=it},targets.at("recovery"))
            if(recovery=="PAYMENT_DATE")YField(word("付款后第几天","支払後の日数"),delay,{delay=it},targets.at("delay"),numeric=true,info=word("自然日，0 为付款当天。","暦日。0 は支払当日です。"))
        }
        YDisclosure(word("日期与时区","日付とタイムゾーン"),advanced,{advanced=!advanced},toggleTag="limit-dates",summary=(if(obs==null)md(basisDate)+" · " else "")+zoneLabel(zone)) {
            if(obs==null)YDateFields(listOf(YDateField("basisDate",word("已用额度的日期","利用中の額の日付"),basisDate),YDateField("effective",word("生效日","適用日"),effective)),owner,{owner=it},{i,v->if(i=="basisDate")basisDate=v else effective=v})
            ZoneField(word("时区","タイムゾーン"),zone,vm.repository.clock.zone,{zone=it})
        }
    }
}

@Composable internal fun CreditLimitGroupEditor(s:BookSnapshot,a:AccountEntity,old:CreditLimitGroupEntity?,l:CreditLimitGraph,vm:AppViewModel,onClose:()->Unit) {
    FinancialDraftHost(s,FinancialDraftContext("LIMIT_GROUP",a.id,targetId=old?.id),vm,onClose){CreditLimitGroupEditorContent(s,a,old,l,vm,onClose)}
}

@Composable internal fun CreditLimitGroupEditorContent(s:BookSnapshot,a:AccountEntity,old:CreditLimitGroupEntity?,l:CreditLimitGraph,vm:AppViewModel,onClose:()->Unit,obs:CreditLimitObservationEntity?=null) {
    val c=Currency.valueOf(a.currency)
    fun text(n:Long?)=n?.let{Money(c,it).decimal.toPlainString()}.orEmpty()
    fun amount(raw:String)=raw.takeIf{it.isNotBlank()}?.let{Money.parse(it,c).minor}
    var name by financialField("name"){old?.name.orEmpty()}
    var total by financialField("total"){text(old?.totalMinor)}
    var evidence by financialField("basisEvidence"){""}
    var used by financialField("used"){if(obs?.scope=="TOTAL")text(old?.totalMinor?.minus(obs.availableMinor)?.takeIf{it>=0}) else ""}
    var members by financialField("members"){old?.let{g->l.members.filter{it.groupId==g.id}.map{it.accountId}}?:listOf(a.id)}
    var date by financialField("date"){obs?.let{OffsetDateTime.parse(it.observedAt).toLocalDate().toString()}?:LocalDate.now(vm.repository.clock).toString()}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val unknown=word("未知","不明")
    val targets=remember{FormTargets()}
    val gaps=buildList {
        if(name.isBlank())add(FormGap("name",word("名称","名前")))
        if(obs!=null) {
            if(total.minorOrNull(c)==null)add(FormGap("total",word("共享总额度","共通の総枠")))
            if(used.minorOrNull(c)==null)add(FormGap("used",word("当前已用","現在の利用中の額")))
            if(evidence.isBlank())add(FormGap("evidence",word("核实依据","確認根拠")))
        }
        if(members.size<2)add(FormGap("members",word("至少 2 个账户","口座 2 件以上")))
    }
    CreditLimitFlow(word("共享额度","共通枠"),vm,onClose,"limit-group-preview",gaps,targets,{
        vm.repository.previewCreditLimitGroup(s.book.id,CreditLimitGroupInput(name,c,amount(total),amount(used),date,members,old?.id,obs?.let{GroupObservationAdoption(it.id,requireNotNull(old).revision,evidence)}))
    }) {
        obs?.let{RecordFacts(listOf(word("平台 ${md(date)} 显示可用","返済先 ${md(date)} の利用可能額") to limitMoney(c,it.availableMinor)))}
        YField(word("名称","名前"),name,{name=it},targets.at("name").testTag("limit-group-name"))
        YField(word("共享总额度","共通の総枠"),total,{total=it},targets.at("total").testTag("limit-group-total"),numeric=true,placeholder=unknown.takeIf{obs==null},
            info=word("这一组共用的总额，不是各账户额度相加。","グループで共用する総枠です。各口座の枠の合計ではありません。"))
        YField(word("当前已用","現在の利用中の額"),used,{used=it},targets.at("used").testTag("limit-group-used"),numeric=true,placeholder=unknown.takeIf{obs==null},
            info=word("没有占用时填 0。应包含各账户到今天为止已记的消费；之后再记的会自动累加。","利用がなければ 0 を入力します。各口座の今日までの記録を含めてください。以後の記録は自動で加算します。"))
        if(obs!=null)YField(word("核实依据","確認根拠"),evidence,{evidence=it},targets.at("evidence").testTag("limit-evidence"),
            info=word("写明成员、总额、已用和恢复条件从哪里看到。","所属口座・総枠・利用中の額・回復条件をどこで確認したか入力してください。"))
        Column(targets.at("members")){FinancialRepaymentSummary(word("成员 · 已选 ${members.size} / 至少 2","所属口座・${members.size} 件選択 / 2 件以上"),"limit-group-members") {
            s.accounts.filter{it.currency==a.currency&&AccountType.valueOf(it.type).debt&&(it.active||it.id in members)&&l.members.none{m->m.accountId==it.id&&m.groupId!=old?.id}}.forEach{account->
                YToggle(account.name,account.id in members,{selected->members=if(selected)members+account.id else members-account.id})
            }
        }}
        if(obs==null)YDateFields(listOf(YDateField("date",word("已用额度的日期","利用中の額の日付"),date)),owner,{owner=it},{_,v->date=v})
    }
}

@Composable internal fun CreditLimitFactEditor(s:BookSnapshot,a:AccountEntity,l:CreditLimitGraph,kind:String,target:String?,vm:AppViewModel,onClose:()->Unit) {
    FinancialDraftHost(s,FinancialDraftContext("LIMIT_FACT",a.id,targetId=target,mode=kind),vm,onClose){CreditLimitFactEditorContent(s,a,l,kind,target,vm,onClose)}
}

@Composable private fun CreditLimitFactEditorContent(s:BookSnapshot,a:AccountEntity,l:CreditLimitGraph,kind:String,target:String?,vm:AppViewModel,onClose:()->Unit) {
    val t=LocalYohaku.current
    val c=Currency.valueOf(a.currency);val recovery=kind=="recovery";val groupId=target.takeIf{kind=="group-observation"}
    val zone=vm.repository.clock.zone
    fun minor(raw:String)=raw.takeIf{it.isNotBlank()}?.let{Money.parse(it,c).minor}
    var amount by financialField("amount"){""}
    var split by financialField("split"){""}
    var revo by financialField("revo"){""}
    var scope by financialField("scope"){"TOTAL"}
    var date by financialField("date"){if(recovery)LocalDate.now(vm.repository.clock).toString()else LocalDateTime.now(vm.repository.clock).toString()}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val unknown=word("未知","不明")
    val targets=remember{FormTargets()}
    val amountLabel=if(recovery)word("恢复的本金","回復した元金")else word("可用额","利用可能額")
    val filled=amount.minorOrNull(c)?.let{!recovery||it>0}==true
    CreditLimitFlow(if(recovery)word("确认恢复的额度","回復した枠の確認")else word("平台显示的可用额","返済先の利用可能額"),vm,onClose,"limit-fact-preview",
        if(filled)emptyList()else listOf(FormGap("amount",amountLabel)),targets,{
            if(recovery)vm.repository.previewCreditLimitRecovery(s.book.id,CreditLimitRecoveryInput(a.id,target!!,date,Money.parse(amount,c).minor,minor(split),minor(revo)))
            else vm.repository.previewCreditLimitObservation(s.book.id,a.id.takeIf{groupId==null},groupId,scope,Money.parse(amount,c).minor,
                LocalDateTime.parse(date).atZone(zone).format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME))
        }) {
        YText(groupId?.let{id->l.groups.first{it.id==id}.name}?:a.name,t.type.section)
        if(!recovery&&groupId==null&&a.type==AccountType.CREDIT.name)YSegments(listOf("TOTAL","INSTALLMENT","REVOLVING").map{it to observationScopeName(it)},scope,{scope=it},tag="limit-fact-scope")
        YField(amountLabel,amount,{amount=it},targets.at("amount").testTag("limit-fact-amount"),numeric=true)
        if(recovery&&a.type==AccountType.CREDIT.name) {
            YField(word("其中分期","うち分割"),split,{split=it},numeric=true,placeholder=unknown)
            YField(word("其中循环还款","うちリボ"),revo,{revo=it},numeric=true,placeholder=unknown)
        }
        YDateFields(listOf(YDateField("date",if(recovery)word("恢复日","回復日")else word("查看时间","確認した時刻"),date)),owner,{owner=it},{_,v->date=v},
            displayValues=if(recovery)null else LocalDateTime.parse(date).atZone(zone).let{listOf(FinancialDisplayFacts.time(it.toInstant(),it.offset,LocalLanguage.current))})
    }
}

@Composable internal fun BasisCheckFacts(config:CreditLimitConfigEntity,limits:CreditLimitGraph) {
    val t=LocalYohaku.current
    val check=Json.decodeFromString<LimitAnchor>(config.basisJson).check?:return
    val c=Currency.valueOf(config.currency)
    limits.observations.find{it.id==check.observationId}?.let{
        val day=md(OffsetDateTime.parse(it.observedAt).toLocalDate().toString())
        YText(word("采用平台 $day 的可用额 ${limitMoney(c,it.availableMinor)}","返済先 $day の利用可能額 ${limitMoney(c,it.availableMinor)} を採用")+observationScopeSuffix(it.scope),t.type.body)
    }
    check.movement?.let{
        YText(md(it.date)+" · "+limitMoney(c,it.total)+" · "+if(check.decision==LimitBasisDecision.ALREADY_INCLUDED)word("已包含在已用额度里","利用中の額に含まれている")else word("补加到已用额度","利用中の額に追加"),t.type.body)
    }
    YText(check.evidence,t.type.label)
}

/** [chosen] is the answer given on the page; a draft reopened later keeps the answer it was saved with. */
@Composable internal fun LateLimitEditor(s:BookSnapshot,config:CreditLimitConfigEntity,movement:LimitMovement,vm:AppViewModel,onClose:()->Unit,chosen:String="") {
    val t=LocalYohaku.current
    val c=Currency.valueOf(config.currency)
    var decision by financialField("includedDecision"){chosen}
    var changeDecision by remember{mutableStateOf(false)}
    var evidence by financialField("checkEvidence"){""}
    // Apply a fresh answer from the account page once. Restoring the editor must keep any later correction.
    var initializedFor by rememberSaveable{mutableStateOf<String?>(null)}
    LaunchedEffect(movement.id){
        if(initializedFor!=movement.id){
            if(chosen.isNotEmpty())decision=chosen
            initializedFor=movement.id
        }
    }
    val targets=remember{FormTargets()}
    val gaps=buildList {
        if(decision.isEmpty())add(FormGap("decision",word("是否已包含","含まれているか")))
        if(evidence.isBlank())add(FormGap("evidence",word("核实依据","確認根拠")))
    }
    CreditLimitFlow(word("核对补记","追加記録の確認"),vm,onClose,"limit-late-preview",gaps,targets,{
        val check=LimitBasisCheck(LimitBasisDecision.valueOf(decision),config.id,evidence,movement=movement)
        vm.repository.previewCreditLimit(s.book.id,config.revisedInput(check,LocalDate.now(vm.repository.clock.withZone(ZoneId.of(config.zoneId))).toString()))
    }) {
        YText(listOfNotNull(md(movement.date),s.visibleById[movement.sourceId]?.merchant?.takeIf{it.isNotBlank()},limitMoney(c,movement.total)).joinToString(" · "),t.type.section)
        RecordFacts(listOf(word("${md(config.basisDate)} 的已用额度","${md(config.basisDate)} の利用中の額") to limitMoney(c,config.usedTotalMinor)))
        val choices=listOf("ALREADY_INCLUDED" to word("已包含","含まれている"),"NOT_INCLUDED" to word("未包含","含まれていない"))
        if(decision.isEmpty()||changeDecision){
            if(decision.isEmpty())YText(word("这笔补记算进已用额度了吗？","この記録は利用中の額に含まれていますか？"),t.type.body)
            YSegments(choices,decision,{decision=it;changeDecision=false},targets.at("decision"),tag="limit-late-decision",onReselect={changeDecision=false})
        }else{
            val status=if(decision=="ALREADY_INCLUDED")word("已计入已用额度","利用中の額に反映済み") else word("未计入已用额度","利用中の額に未反映")
            YLink(status+word(" · 修改"," · 変更"),{changeDecision=true},Modifier.testTag("limit-late-change"))
        }
        YField(word("核实依据","確認根拠"),evidence,{evidence=it},targets.at("evidence").testTag("limit-evidence"))
        YLink(word("稍后处理","後で確認"),onClose,Modifier.testTag("limit-late-later"))
    }
}

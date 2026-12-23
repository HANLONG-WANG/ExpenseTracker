package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.currency.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.LocalDate

/** One lookup for a currency pair and date; the row and the full panel only differ in presentation. */
internal class ReferenceRateState(private val service:ReferenceRates,private val from:Currency,private val to:Currency,private val date:String,private val scope:CoroutineScope,private val onFailure:()->Unit) {
    var result by mutableStateOf<ReferenceRateResult?>(null);private set
    var loading by mutableStateOf(false);private set
    var error by mutableStateOf<String?>(null)
    suspend fun load(force:Boolean) {
        loading=true;error=null
        try{result=service.lookup(from,to,LocalDate.parse(date),force);if(force&&result?.failure!=null&&result?.failure!="AUTO_DISABLED")onFailure()}catch(e:IOException){error=e.message;if(force)onFailure()}
        finally{loading=false}
    }
    fun refresh(){scope.launch{load(true)}}
    fun use(apply:(ReferenceRateSnapshot)->Unit) {
        try{apply(requireNotNull(result?.rate));error=null}catch(e:IllegalArgumentException){error=e.message;onFailure()}catch(e:IllegalStateException){error=e.message;onFailure()}catch(e:ArithmeticException){error=e.message;onFailure()}
    }
}
@Composable internal fun rememberReferenceRate(service:ReferenceRates,from:Currency,to:Currency,date:String,autoKey:Any?=null,onAuto:((ReferenceRateSnapshot)->Unit)?=null):ReferenceRateState {
    val automatic by service.automatic.collectAsStateWithLifecycle(true)
    val scope=rememberCoroutineScope()
    val resultHaptic=LocalResultHaptic.current
    val state=remember(service,from,to,date){ReferenceRateState(service,from,to,date,scope){resultHaptic(Haptic.Error)}}
    LaunchedEffect(state,automatic){state.load(false)}
    LaunchedEffect(state,state.result,autoKey,automatic){state.result?.takeIf{automatic&&it.automatic}?.rate?.let{onAuto?.invoke(it)}}
    return state
}
@Composable private fun ReferenceRateProblems(state:ReferenceRateState) {
    val warm=LocalYohaku.current.warm
    state.result?.failure?.takeIf{it!="AUTO_DISABLED"}?.let{YText(word("更新失败，保留最近缓存；请核对日期或手填。","更新できません。直近のキャッシュを保持します。日付を確認するか手入力してください。")+" · "+if(it.startsWith("HTTP_"))it.replace('_',' ')else if(it=="INVALID_RESPONSE")word("服务返回资料无效","サービスの応答が無効")else word("网络不可用","ネットワーク未接続"),11,color=warm)}
    state.error?.let{YText(bilingual(it),11,color=warm)}
}
@Composable private fun referenceRateInfo(provider:String?)=word("参考汇率来自 Frankfurter${provider?.let{"（$it）"}.orEmpty()}，只用于估算；刷新不会改动已确认的金额。","参考レートは Frankfurter${provider?.let{"（$it）"}.orEmpty()} の見積もり用です。更新しても確認済みの金額は変わりません。")

/** The rate as one line of a form: tap it for the other ways to fill the amount. */
@Composable internal fun ReferenceRateRow(state:ReferenceRateState,from:Currency,to:Currency,actual:String?=null,onUse:((ReferenceRateSnapshot)->Unit)?=null,onManual:(()->Unit)?=null,info:String?=null) {
    val t=LocalYohaku.current
    var open by rememberSaveable(from,to){mutableStateOf(false)}
    val quote=state.result?.rate
    val expandable=onUse!=null&&quote!=null||onManual!=null
    val stateLabel=if(open)word("已展开","展開中")else word("已收起","折りたたみ")
    Column(Modifier.fillMaxWidth().testTag("rate-row-${from.name}-${to.name}"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min=44.dp).testTag("rate-row-toggle").then(if(expandable)Modifier.semantics{stateDescription=stateLabel}.clickable(role=Role.Button){open=!open}else Modifier),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                YText(actual?:quote?.let{"1 ${it.base.name} = ${it.rate} ${it.quote.name} · ${it.date.drop(5)}"}?:if(state.loading)word("正在查询参考汇率…","参考レートを取得中…")else word("暂无参考汇率","参考レートなし"),12,Modifier.weight(1f,false),color=t.muted,number=actual!=null||quote!=null,lineHeightMultiplier=1.4f)
                if(expandable)OpenMark(open)
            }
            YInfo(word("参考汇率","参考レート"),listOfNotNull(info,referenceRateInfo(quote?.provider)).joinToString(""))
            YIconAction("refresh",word("刷新参考汇率","参考レートを更新"),{state.refresh()},Modifier.testTag("rate-refresh-${from.name}-${to.name}"),enabled=!state.loading)
        }
        if(open)YActionRow {
            if(onUse!=null&&quote!=null)YButton(word("按参考值估算","参考値で見積もる"),{state.use(onUse)},Modifier.testTag("rate-use-${from.name}-${to.name}"),enabled=!state.loading,haptic=Haptic.Select)
            if(onManual!=null)YButton(word("手填汇率","レートを手入力"),onManual,Modifier.testTag("entry-manual-rate"))
        }
        ReferenceRateProblems(state)
    }
}
@Composable internal fun ReferenceRatePanel(service:ReferenceRates,from:Currency,to:Currency,date:String,
    enabled:Boolean=true,autoKey:Any?=null,onAuto:((ReferenceRateSnapshot)->Unit)?=null,onUse:((ReferenceRateSnapshot)->Unit)?=null,useLabel:String?=null) {
    if(from==to)return
    val state=rememberReferenceRate(service,from,to,date,autoKey,onAuto)
    val quote=state.result?.rate
    CurrencyEntryNote {
        Row(verticalAlignment=Alignment.CenterVertically){YText(word("参考汇率","参考レート"),13);YInfo(word("参考汇率","参考レート"),referenceRateInfo(quote?.provider))}
        if(quote!=null)ReferenceRateFacts(quote)
        else YText(if(state.loading)word("正在查询参考汇率…","参考レートを取得中…")else word("暂无可用参考汇率，可手填汇率或实际金额。","利用できる参考レートがありません。レート・実額を手入力できます。"),11)
        state.result?.let{r->
            if(r.previousDate)YText(word("所选日期没有当日值，使用 ","選択日の値がないため、")+(r.rate?.date?:"—")+word("","を使用"),11,color=LocalYohaku.current.warm)
            if(!r.automatic)YText(word("自动获取已关闭，可手动刷新。","自動取得はオフです。手動で更新できます。"),11)
        }
        ReferenceRateProblems(state)
        YButton(word("刷新参考汇率","参考レートを更新"),{state.refresh()},Modifier.testTag("rate-refresh-${from.name}-${to.name}"),enabled=!state.loading)
        if(onUse!=null)YButton(useLabel?:word("按此参考值重新估算","この参考値で再見積もり"),{state.use(onUse)},Modifier.testTag("rate-use-${from.name}-${to.name}"),enabled=!state.loading&&quote!=null&&enabled,haptic=Haptic.Select)
    }
}
@Composable internal fun ReferenceRateFacts(rate:ReferenceRateSnapshot) {
    YText("1 ${rate.base.name} = ${rate.rate} ${rate.quote.name}",14,number=true)
    // fetchedAt is stored as an ISO instant; show it in the device's local time.
    val fetched=java.time.Instant.parse(rate.fetchedAt).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    Row(verticalAlignment=Alignment.CenterVertically) {
        YText(word("汇率日 ","レート日 ")+rate.date,11,color=LocalYohaku.current.muted)
        YInfo(word("汇率来源","レートの出典"),word("Frankfurter / ${rate.provider}，$fetched 获取。","Frankfurter / ${rate.provider}、$fetched 取得。"))
    }
}
@Composable internal fun StoredReferenceRates(encoded:String?) {
    if(encoded==null)return
    val values=remember(encoded){Json.decodeFromString<List<ReferenceRateSnapshot>>(encoded)}
    values.forEach{rate->ReferenceRateFacts(rate)}
}
@Composable internal fun ReferenceRatesScreen(vm:AppViewModel) {
    val service=vm.referenceRates
    val automatic by service.automatic.collectAsStateWithLifecycle(true)
    val scope=rememberCoroutineScope()
    var from by rememberSaveable{mutableStateOf("JPY")};var to by rememberSaveable{mutableStateOf("CNY")}
    var date by rememberSaveable{mutableStateOf(LocalDate.now(service.clock).toString())};var owner by remember{mutableStateOf<YDateSelection?>(null)}
    YPageHeader(pageName("reference-rates"),info=word("采用 Frankfurter 提供的欧洲央行每日参考汇率。查询时只发送币种和日期。","Frankfurter が提供する欧州中央銀行の日次参考レートです。照会時に送信するのは通貨と日付だけです。"))
    YToggle(word("自动获取参考汇率","参考レートを自動取得"),automatic,{v->scope.launch{service.store.setAutomaticReferenceRates(v)}},Modifier.testTag("rates-automatic"))
    YSelect(word("从币种","元の通貨"),from,Currency.entries.map{it.name to it.name},{from=it;if(to==it)to=Currency.entries.first{c->c.name!=it}.name})
    YSelect(word("到币种","換算先の通貨"),to,Currency.entries.filter{it.name!=from}.map{it.name to it.name},{to=it})
    YDateFields(listOf(YDateField("date",word("查询日期","照会日"),date)),owner,{owner=it},{_,v->date=v})
    ReferenceRatePanel(service,Currency.valueOf(from),Currency.valueOf(to),date)
}

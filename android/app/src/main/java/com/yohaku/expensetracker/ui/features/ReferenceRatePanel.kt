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

/** One lookup for a currency pair and date, shared by the form row and the rate page. */
internal class ReferenceRateState(private val service:ReferenceRates,private val from:Currency,private val to:Currency,private val date:String,private val scope:CoroutineScope,private val onFailure:()->Unit) {
    var result by mutableStateOf<ReferenceRateResult?>(null);private set
    var loading by mutableStateOf(false);private set
    var error by mutableStateOf<Exception?>(null);private set
    suspend fun load(force:Boolean) {
        loading=true;error=null
        try{result=service.lookup(from,to,LocalDate.parse(date),force);if(force&&result?.failure!=null&&result?.failure!="AUTO_DISABLED")onFailure()}catch(e:IOException){error=e;if(force)onFailure()}
        finally{loading=false}
    }
    fun refresh(){scope.launch{load(true)}}
    fun use(automatic:Boolean=false,apply:(ReferenceRateSnapshot)->Unit) {
        error=try{apply(requireNotNull(result?.rate));null}
        catch(e:IllegalArgumentException){e}
        catch(e:IllegalStateException){e}
        catch(e:ArithmeticException){e}
        if(!automatic&&error!=null)onFailure()
    }
}
@Composable internal fun rememberReferenceRate(service:ReferenceRates,from:Currency,to:Currency,date:String,autoKey:Any?=null,onAuto:((ReferenceRateSnapshot)->Unit)?=null):ReferenceRateState {
    val automatic by service.automatic.collectAsStateWithLifecycle(true)
    val scope=rememberCoroutineScope()
    val resultHaptic=LocalResultHaptic.current
    val state=remember(service,from,to,date){ReferenceRateState(service,from,to,date,scope){resultHaptic(Haptic.Error)}}
    LaunchedEffect(state,automatic){state.load(false)}
    LaunchedEffect(state,state.result,autoKey,automatic){
        if(onAuto!=null&&automatic&&state.result?.automatic==true&&state.result?.rate!=null)state.use(automatic=true,apply=onAuto)
    }
    return state
}
/** What went wrong in one line; the technical reason stays behind the mark. */
@Composable private fun ReferenceRateProblems(state:ReferenceRateState) {
    val warm=LocalYohaku.current.warm
    state.result?.failure?.takeIf{it!="AUTO_DISABLED"&&it!="MANUAL_ONLY"}?.let{failure->Row(verticalAlignment=Alignment.CenterVertically) {
        val cause=when {
            failure.startsWith("HTTP_")->word("汇率服务暂不可用","レートサービスが利用できません")
            failure=="INVALID_RESPONSE"->word("汇率数据无效","レートのデータが無効です")
            else->word("网络不可用","ネットワークに接続できません")
        }
        YText(word("更新失败，","更新できません。")+cause,12,Modifier.weight(1f,false).testTag("rate-failure"),color=warm,lineHeightMultiplier=1.4f)
        if(failure.startsWith("HTTP_"))YInfo(word("技术详情","技術情報"),failure.replace('_',' '))
    }}
    state.error?.let{error->
        val message=error.message?:error.javaClass.simpleName
        val reason=if(error is IOException)word("汇率更新失败","レートを更新できません")
            else errorReason(message,LocalLanguage.current)?:word("无法按此汇率换算","このレートでは換算できません")
        Row(verticalAlignment=Alignment.CenterVertically) {
            YText(reason,12,Modifier.weight(1f,false),color=warm)
            val detail=if(error is IOException)message else errorDetails(message)
            detail?.let{YInfo(word("技术详情","技術情報"),it)}
        }
    }
}
internal fun rateDay(date:String)=date.drop(5).replace('-','/')
@Composable private fun referenceRateInfo(provider:String?)=word("参考汇率来自 Frankfurter${provider?.let{"（$it）"}.orEmpty()}，只用于估算；刷新不会改动已确认的金额。","参考レートは Frankfurter${provider?.let{"（$it）"}.orEmpty()} の見積もり用です。更新しても確認済みの金額は変わりません。")

/** The rate as one line of a form: tap it for the other ways to fill the amount. [actual] is the rate behind the amount as it stands;
 * the reference that would replace it is shown beside the button that uses it. */
@Composable internal fun ReferenceRateRow(state:ReferenceRateState,from:Currency,to:Currency,actual:String?=null,onUse:((ReferenceRateSnapshot)->Unit)?=null,onManual:(()->Unit)?=null,info:String?=null) {
    val t=LocalYohaku.current
    var open by rememberSaveable(from,to){mutableStateOf(false)}
    val quote=state.result?.rate
    val use by rememberLatest(onUse)
    val expandable=onUse!=null&&quote!=null||onManual!=null
    val reference=quote?.let{"参考 1 ${it.base.name} = ${it.rate} ${it.quote.name}"}
    val nearest=quote?.takeIf{state.result?.previousDate==true}
    val stateLabel=if(open)word("已展开","展開中")else word("已收起","折りたたみ")
    Column(Modifier.fillMaxWidth().testTag("rate-row-${from.name}-${to.name}"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min=44.dp).testTag("rate-row-toggle").then(if(expandable)Modifier.semantics{stateDescription=stateLabel}.clickable(role=Role.Button){open=!open}else Modifier),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                YText(actual?:quote?.let{reference+if(nearest!=null)"" else " · ${rateDay(it.date)}"}?:if(state.loading)word("正在查询参考汇率…","参考レートを取得中…")else word("暂无参考汇率","参考レートなし"),12,Modifier.weight(1f,false),color=t.muted,number=actual!=null||quote!=null,lineHeightMultiplier=1.4f)
                if(expandable)OpenMark(open)
            }
            YInfo(word("参考汇率","参考レート"),listOfNotNull(info,referenceRateInfo(quote?.provider)).joinToString(""))
            if(state.result?.failure!="MANUAL_ONLY")YIconAction("refresh",word("刷新参考汇率","参考レートを更新"),{state.refresh()},Modifier.testTag("rate-refresh-${from.name}-${to.name}"),enabled=!state.loading)
        }
        val offered=open&&onUse!=null&&quote!=null&&actual!=null
        if(offered&&actual!="$reference · ${rateDay(quote!!.date)}")YText(reference+if(nearest!=null)"" else " · ${rateDay(quote.date)}",12,Modifier.testTag("rate-offered"),color=t.muted,number=true,lineHeightMultiplier=1.4f)
        if(actual==null||offered)nearest?.let{NearestRateDay(it.date)}
        if(open)YActionRow {
            if(onUse!=null&&quote!=null)YButton(word("按参考值估算","参考値で見積もる"),{state.use{use?.invoke(it)}},Modifier.testTag("rate-use-${from.name}-${to.name}"),enabled=!state.loading,haptic=Haptic.Select)
            if(onManual!=null)YButton(word("手填汇率","レートを手入力"),onManual,Modifier.testTag("entry-manual-rate"))
        }
        ReferenceRateProblems(state)
    }
}
/** The asked-for day has no published value, so the day in use has to stand out. */
@Composable private fun NearestRateDay(date:String)=YText(word("最近可用 ","直近の公表日 ")+rateDay(date),12,Modifier.testTag("rate-nearest-day"),color=LocalYohaku.current.warm,number=true,lineHeightMultiplier=1.4f)
@Composable internal fun ReferenceRateFacts(rate:ReferenceRateSnapshot) {
    YText("1 ${rate.base.name} = ${rate.rate} ${rate.quote.name}",14,number=true)
    // fetchedAt is stored as an ISO instant; show it in the device's local time.
    val fetched=java.time.Instant.parse(rate.fetchedAt).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    Row(verticalAlignment=Alignment.CenterVertically) {
        YText(word("汇率日 ","レート日 ")+rate.date,12,color=LocalYohaku.current.muted)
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
    val state=rememberReferenceRate(service,Currency.valueOf(from),Currency.valueOf(to),date)
    val quote=state.result?.rate
    YPageHeader(pageName("reference-rates"))
    RateBoard(Currency.valueOf(from),Currency.valueOf(to),quote?.rate,pair={
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top) {
            YSelect(word("从币种","元の通貨"),from,Currency.supported.map{it.name to it.name},{if(to==it)to=from;from=it},Modifier.weight(1f),displayLabel=currencyName(from))
            YIconAction("transfer",word("交换币种","通貨を入れ替え"),{val old=from;from=to;to=old},Modifier.padding(top=22.dp).testTag("rate-swap"))
            YSelect(word("到币种","換算先の通貨"),to,Currency.supported.map{it.name to it.name},{if(from==it)from=to;to=it},Modifier.weight(1f),displayLabel=currencyName(to))
        }
    }) {
        if(quote!=null)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            if(state.result?.previousDate==true)NearestRateDay(quote.date)else YText(rateDay(quote.date),12,color=LocalYohaku.current.muted,number=true)
            YText(" · "+quote.provider,12,color=LocalYohaku.current.muted)
            val fetched=java.time.Instant.parse(quote.fetchedAt).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MM/dd HH:mm"))
            YInfo(word("参考汇率","参考レート"),word("Frankfurter 提供的每日参考值，不是成交价；$fetched 获取。","Frankfurter が提供する日次の参考値で、約定レートではありません。$fetched 取得。"))
            Spacer(Modifier.weight(1f))
            if(state.result?.failure!="MANUAL_ONLY")YIconAction("refresh",word("刷新参考汇率","参考レートを更新"),{state.refresh()},Modifier.testTag("rate-refresh-$from-$to"),enabled=!state.loading)
        }else if(state.loading)YText(word("正在查询参考汇率…","参考レートを取得中…"),13,Modifier.heightIn(min=44.dp).wrapContentHeight(),color=LocalYohaku.current.muted)
        else if(state.result?.failure=="MANUAL_ONLY")YText(word("VND 暂无参考汇率，请在记账时手填","VND の参考レートはありません。記帳時に手入力してください"),13)
        else YStatusLine(word("暂无汇率","レートなし"),if(automatic)word("重试","再試行")else word("查询","照会"),{state.refresh()},actionTag="rate-refresh-$from-$to")
        ReferenceRateProblems(state)
    }
    YDateFields(listOf(YDateField("date",word("查询日期","照会日"),date)),owner,{owner=it},{_,v->date=v})
    YToggle(word("自动获取参考汇率","参考レートを自動取得"),automatic,{v->scope.launch{service.store.setAutomaticReferenceRates(v)}},Modifier.testTag("rates-automatic"),
        info=word("只发送币种和日期，不发送个人账目。关闭后仍可手动刷新。","送信するのは通貨と日付だけで、家計の内容は送りません。オフでも手動で更新できます。"))
}
@Composable internal fun currencyName(code:String)=when(code){"JPY"->word("日元","日本円");"CNY"->word("人民币","人民元");"USD"->word("美元","米ドル")
    "THB"->word("泰铢","タイバーツ")
    "SGD"->word("新加坡元","シンガポールドル")
    "IDR"->word("印尼盾","インドネシアルピア")
    "MYR"->word("马来西亚林吉特","マレーシアリンギット")
    "PHP"->word("菲律宾比索","フィリピンペソ")
    "VND"->word("越南盾","ベトナムドン")
    else->code
}

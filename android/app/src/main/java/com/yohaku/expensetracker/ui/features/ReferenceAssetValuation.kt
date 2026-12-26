package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.currency.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable internal fun ReferenceAssetValuation(s:BookSnapshot,service:ReferenceRates,asOf:LocalDate=LocalDate.now(service.clock)) {
    val base=Currency.valueOf(s.book.currency)
    val currencies=s.accounts.map{Currency.valueOf(it.currency)}.distinct().filter{it!=base}
    if(currencies.isEmpty())return
    val automatic by service.automatic.collectAsStateWithLifecycle(true)
    var results by remember(s.book.id,base,currencies){mutableStateOf<Map<Currency,ReferenceRateResult>>(emptyMap())}
    var loading by remember{mutableStateOf(false)}
    var failed by remember{mutableStateOf(false)}
    val resultHaptic=LocalResultHaptic.current
    val scope=rememberCoroutineScope();val today=LocalDate.now(service.clock)
    suspend fun load(force:Boolean) {
        loading=true;failed=false
        try{for(c in currencies)results=results+(c to service.lookup(c,base,today,force));if(force&&results.values.any{it.failure!=null&&it.failure!="AUTO_DISABLED"})resultHaptic(Haptic.Error)}
        catch(_:java.io.IOException){failed=true;if(force)resultHaptic(Haptic.Error)}
        finally{loading=false}
    }
    LaunchedEffect(s.book.id,base,currencies,today,automatic){load(false)}
    val t=LocalYohaku.current
    ThemeAuditPanel(null,Modifier.testTag("accounts-valuation")) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                YText(word("折合 ${currencyName(base.name)}","${currencyName(base.name)}換算"),t.type.section,Modifier.weight(1f,false))
                YInfo(word("估值范围","換算の範囲"),word("按参考汇率折算，信用额度不算资金。欠款只算本金。","参考レートで換算します。利用枠は資金に含みません。借入は元金だけを計算します。"))
            }
            // Align the visible 34dp button or 19dp glyph, keeping the 44dp touch target.
            YIconAction("refresh",word("刷新汇率","レートを更新"),{scope.launch{load(true)}},Modifier.offset(x=if(t.id=="objects")5.dp else 12.dp).testTag("accounts-rate-refresh"),enabled=!loading)
        }
        fun total(debt:Boolean):Long? {
            var sum=0L
            for(a in s.accounts.filter{AccountType.valueOf(it.type).debt==debt}) {
                val amount=Money(Currency.valueOf(a.currency),s.cashBalanceAt(a,asOf.toString()))
                val converted=if(amount.currency==base)amount else results[amount.currency]?.rate?.convert(amount)?:return null
                sum=Math.addExact(sum,converted.minor)
            }
            return sum
        }
        val unknown=word("汇率资料不足","レート情報不足")
        fun display(n:Long?)=n?.let{"≈ "+Money(base,it).display()}?:unknown
        val hasDebt=s.accounts.any{AccountType.valueOf(it.type).debt}
        val values=listOfNotNull(word("资金","資金") to total(false),(word("欠款","借入残高") to total(true)).takeIf{hasDebt})
        @Composable fun figures(modifier:Modifier) {
            values.forEachIndexed{index,(label,amount)->Column(modifier) {
                YText(label,t.type.label,color=t.muted)
                if(amount==null)YText(unknown,t.type.body,color=t.warm)
                else YFitText(display(amount),18,TextStyle(color=t.ink,fontFamily=t.number,lineHeight=29.sp),
                    Modifier.fillMaxWidth().testTag(if(index==0)"valuation-funds" else "valuation-debt"))
            }}
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Switch to full-width rows before a large figure would need to drop below 14sp.
            val measure=androidx.compose.ui.text.rememberTextMeasurer()
            val style=TextStyle(fontFamily=t.number,fontSize=14.sp)
            val half=(constraints.maxWidth-with(androidx.compose.ui.platform.LocalDensity.current){14.dp.roundToPx()})/2
            if(hasDebt&&values.any{(_,v)->v!=null&&measure.measure(display(v),style,softWrap=false).size.width>half})
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){figures(Modifier.fillMaxWidth())}
            else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(14.dp)){figures(Modifier.weight(1f))}
        }
        results.values.mapNotNull{it.rate}.forEach{rate->
            val fetched=java.time.Instant.parse(rate.fetchedAt).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                YText("1 ${rate.base.name} = ${rate.rate} ${rate.quote.name} · ${md(rate.date)}",12,Modifier.weight(1f,false),color=t.muted,number=true)
                YInfo(word("${rate.base.name} 汇率来源","${rate.base.name}のレートの出典"),word("Frankfurter / ${rate.provider}，$fetched 获取。","Frankfurter / ${rate.provider}、$fetched 取得。"),secondary=true)
            }
        }
        val stale=results.values.filter{it.failure!=null&&it.failure!="AUTO_DISABLED"}
        val kept=stale.mapNotNull{it.rate?.date}.minOrNull()
        if(kept!=null)YText(word("更新失败，使用 ${md(kept)} 的汇率","更新できないため ${md(kept)} のレートを使用"),t.type.label,color=t.warm)
        else if(failed||stale.isNotEmpty())YText(word("汇率更新失败","レートを更新できません"),t.type.label,color=t.warm)
    }
}

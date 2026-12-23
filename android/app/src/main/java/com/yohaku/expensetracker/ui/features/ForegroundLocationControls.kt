package com.yohaku.expensetracker.ui.features

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.CapturedPlace
import com.yohaku.expensetracker.domain.model.EntryDraft
import com.yohaku.expensetracker.domain.model.EntryKind
import com.yohaku.expensetracker.domain.model.EntryMerchantPlace
import com.yohaku.expensetracker.platform.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.*
import kotlinx.coroutines.*

internal sealed interface LocationRead {
    data object Idle:LocationRead
    data object Locating:LocationRead
    data class Ready(val fix:LocationFix):LocationRead
    data class Failure(val reason:LocationFailure?,val detail:String?=null):LocationRead
}
internal class LocationRequest(private val source:CurrentLocationSource,private val scope:CoroutineScope,private val onFailure:()->Unit={}) {
    var state by mutableStateOf<LocationRead>(LocationRead.Idle);private set
    private var job:Job?=null
    fun stop(){job?.cancel();job=null;state=LocationRead.Idle}
    fun denied(userInitiated:Boolean=true){stop();state=LocationRead.Failure(LocationFailure.PERMISSION);if(userInitiated)onFailure()}
    fun request(userInitiated:Boolean=false) {
        if(!userInitiated&&job?.isActive==true)return
        job?.cancel();state=LocationRead.Locating
        job=scope.launch {
            try {state=LocationRead.Ready(source.currentFix())}
            catch(e:CancellationException){throw e}
            catch(e:LocationException){state=LocationRead.Failure(e.reason);if(userInitiated)onFailure()}
            catch(e:SecurityException){state=LocationRead.Failure(LocationFailure.PERMISSION);if(userInitiated)onFailure()}
            catch(e:Exception){state=LocationRead.Failure(null,e.message);if(userInitiated)onFailure()}
        }
    }
}
@Composable private fun rememberLocationRequest(vm:AppViewModel,identity:String?=null):LocationRequest {
    val context=LocalContext.current;val owner=LocalLifecycleOwner.current;val scope=rememberCoroutineScope()
    val source=remember(vm.locationSource,context){vm.locationSource?:ForegroundLocation(context)}
    val request=remember(source,scope,identity){LocationRequest(source,scope){vm.haptic(Haptic.Error)}}
    DisposableEffect(owner,request) {
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)request.stop()}
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer);request.stop()}
    }
    return request
}
@Composable private fun rememberLocationAction(request:LocationRequest,userInitiated:Boolean=true):()->Unit {
    val context=LocalContext.current
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){result->
        if(result.values.any{it})request.request(userInitiated)else request.denied(userInitiated)
    }
    return {
        if(context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED||context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)request.request(userInitiated)
        else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))
    }
}
/** Why there is no position, and the setting that fixes it. Working states need no words. */
@Composable private fun LocationFailureNote(state:LocationRead.Failure,onRetry:(()->Unit)?=null) {
    val context=LocalContext.current
    val text=when(state.reason) {
        LocationFailure.PERMISSION->word("位置未授权。","位置情報が許可されていません。")
        LocationFailure.SYSTEM_OFF->word("系统位置已关闭。","端末の位置情報がオフです。")
        LocationFailure.NO_PROVIDER->word("当前没有可用的定位服务。","利用できる位置情報サービスがありません。")
        LocationFailure.TIMEOUT->word("定位超时。","位置の取得がタイムアウトしました。")
        LocationFailure.UNAVAILABLE->word("暂未获得有效位置。","有効な位置を取得できません。")
        else->word("定位失败：","位置取得に失敗：")+bilingual(state.detail.orEmpty())
    }
    YText(text,12,Modifier.testTag("foreground-location-status"),color=LocalYohaku.current.warm)
    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        onRetry?.let{YLink(word("重试","再試行"),it,Modifier.testTag("location-retry"))}
        if(state.reason in listOf(LocationFailure.SYSTEM_OFF,LocationFailure.PERMISSION)) {
            val systemOff=state.reason==LocationFailure.SYSTEM_OFF
            YLink(if(systemOff)word("打开系统位置设置","端末の位置情報設定を開く")else word("打开应用权限设置","アプリの権限設定を開く"),{
                context.startActivity(if(systemOff)Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:${context.packageName}")))
            })
        }
    }
}
@Composable internal fun locationPrivacyText()=word("位置只存在本机。今天新记、还没关联商户的支出会暂存位置，在商户页保留或放弃后清除。","位置情報は端末内だけに保存します。お店が未関連の今日の支出の位置を一時保存し、お店のページで保存・破棄すると消去します。")

/** Location beside the merchant field: null for entries that are not about here and now. */
internal class EntryLocationState(val enabled:Boolean,val read:LocationRead,val candidates:List<MerchantCandidate>,val introduced:Boolean,val locate:()->Unit,val disable:()->Unit)
@Composable internal fun rememberEntryLocation(s:BookSnapshot,d:EntryDraft,vm:AppViewModel):EntryLocationState? {
    val books by vm.preferences.foregroundLocationBooks.collectAsStateWithLifecycle(initialValue=emptySet())
    val today by vm.today.collectAsStateWithLifecycle()
    val currentDate=d.date==today.toString()
    val enabled=s.book.id in books&&currentDate
    val request=rememberLocationRequest(vm,s.book.id+"/"+d.mediaSession);val locate=rememberLocationAction(request)
    var introduced by rememberSaveable(d.mediaSession){mutableStateOf(false)}
    LifecycleResumeEffect(enabled,d.mediaSession) {
        if(enabled&&d.id==null)request.request()
        onPauseOrDispose{request.stop()}
    }
    val read=request.state
    val candidates=remember(read,s.merchants,s.merchantLocations) {
        (read as? LocationRead.Ready)?.fix?.let{s.merchantCandidates(it.latitude,it.longitude,it.accuracyMeters)}.orEmpty()
    }
    LaunchedEffect(read,candidates,d.mediaSession,enabled,d.date) {
        val current=vm.entry.value?.takeIf{it.mediaSession==d.mediaSession}?:return@LaunchedEffect
        if(enabled&&read is LocationRead.Ready) {
            if(current.id==null&&current.kind==EntryKind.EXPENSE&&current.date==today.toString()) {
                val fix=CapturedPlace(read.fix.latitude,read.fix.longitude,read.fix.accuracyMeters)
                val next=current.copy(capturedPlace=fix,
                    merchantPlace=current.merchantPlace?.takeIf{candidates.isEmpty()&&it.matches(fix)})
                if(next!=current)vm.changeEntry(s.book.id,next)
            }
            vm.offerLocatedMerchant(s.book.id,d.mediaSession,candidates)
        }else if(current.merchantPlace!=null&&current.capturedPlace!=null) {
            // 重新定位期间保留已填名称，旧坐标不能用于本次保存。
            vm.changeEntry(s.book.id,current.copy(capturedPlace=null))
        }
    }
    if(!currentDate)return null
    return EntryLocationState(enabled,read,candidates,introduced,
        locate={if(enabled)locate()else {introduced=true;vm.execute(onSuccess=locate){vm.preferences.setForegroundLocation(s.book.id,true)}}},
        disable={request.stop();introduced=false;vm.haptic(Haptic.ToggleOff);vm.execute{vm.preferences.setForegroundLocation(s.book.id,false)}})
}

/** The mark beside the merchant field: tap to locate, long-press to stop using the position. */
@Composable internal fun EntryLocationAction(location:EntryLocationState,onFailure:()->Unit) {
    val failed=location.enabled&&location.read is LocationRead.Failure
    val locating=location.enabled&&location.read is LocationRead.Locating
    val turn=rememberInfiniteTransition(label="locating")
    val angle by turn.animateFloat(0f,360f,infiniteRepeatable(tween(1400,easing=LinearEasing)),label="locating")
    YIconAction("locate",when{
        !location.enabled->word("启用定位，匹配附近商户","位置情報で近くのお店を選ぶ");failed->word("定位失败，查看原因","位置を取得できません。理由を見る")
        locating->word("正在定位","現在地を取得中");else->word("重新定位","現在地を再取得")
    },{if(failed)onFailure()else location.locate()},Modifier.testTag(if(location.enabled)"entry-locate" else "entry-enable-location").graphicsLayer{rotationZ=if(locating)angle else 0f},active=location.enabled&&!failed,warning=failed,
        onLongClick=location.disable.takeIf{location.enabled},onLongClickLabel=word("关闭自动定位","位置の自動取得をオフ"))
}
/** Nearby merchants, why locating failed, and the one-time offer to remember this place. */
@Composable internal fun EntryLocationResults(d:EntryDraft,location:EntryLocationState,reasonOpen:Boolean,onChange:(EntryDraft)->Unit) {
    val haptics=LocalHaptics.current
    val read=location.read
    if(location.introduced)YText(locationPrivacyText(),12,Modifier.testTag("location-privacy"),color=LocalYohaku.current.muted)
    if(!location.enabled)return
    if(read is LocationRead.Failure&&reasonOpen)LocationFailureNote(read,location.locate)
    if(read !is LocationRead.Ready)return
    if(d.merchantId==null)FlowRow(Modifier.testTag("entry-location"),horizontalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="magazine")15.dp else 6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        location.candidates.forEach{candidate->LocatedMerchantChip(candidate.merchant.name,candidate.location.name+" · ≈${candidate.distanceMeters.toInt()}m",{
            haptics.perform(Haptic.Select)
            onChange(d.copy(merchant=candidate.merchant.name,merchantId=candidate.merchant.id,merchantManuallyEdited=true))
        },Modifier.testTag("located-merchant-${candidate.merchant.id}"))}
    }
    if(location.candidates.isEmpty()&&d.id==null&&d.merchantId!=null&&d.capturedPlace!=null) {
        val place=d.merchantPlace
        YToggle(word("把这里记为「${d.merchant}」的地点","ここを「${d.merchant}」の場所として保存"),place!=null,
            {onChange(d.copy(merchantPlace=if(it)EntryMerchantPlace(d.merchantId,d.capturedPlace)else null))},Modifier.testTag("entry-save-place"))
        if(place!=null)YField(word("地点名称","場所の名前"),place.name,
            {onChange(d.copy(merchantPlace=place.copy(name=it)))},inputTag="entry-place-name")
    }
}

@Composable internal fun MerchantLocationPreferences(s:BookSnapshot,vm:AppViewModel,onEntry:(String)->Unit) {
    val haptics=LocalHaptics.current
    val books by vm.preferences.foregroundLocationBooks.collectAsStateWithLifecycle(initialValue=emptySet())
    val request=rememberLocationRequest(vm);val locate=rememberLocationAction(request)
    var introduced by rememberSaveable(s.book.id){mutableStateOf(false)}
    LocationCandidatesPanel(Modifier.testTag("merchant-location-panel")) {
        YToggle(word("按位置推荐商户","現在地からお店を提案"),s.book.id in books,{enabled->
            if(!enabled)request.stop()
            introduced=enabled
            vm.execute(onSuccess={if(enabled)locate()}){vm.preferences.setForegroundLocation(s.book.id,enabled)}
        },Modifier.testTag("merchant-location-enabled"),info=locationPrivacyText())
        if(introduced)YText(locationPrivacyText(),12,Modifier.testTag("location-privacy"),color=LocalYohaku.current.muted)
        (request.state as? LocationRead.Failure)?.let{LocationFailureNote(it)}
        if(s.book.id in books)YLink(if(request.state is LocationRead.Locating)word("正在定位…","現在地を取得中…")else word("查看附近的商户","近くのお店を見る"),locate,Modifier.testTag("merchant-locate"))
        (request.state as? LocationRead.Ready)?.fix?.let{fix->
            val candidates=s.merchantCandidates(fix.latitude,fix.longitude,fix.accuracyMeters)
            if(candidates.isEmpty())YText(word("附近没有已保存的地点","近くに保存した場所はありません"),12)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="magazine")15.dp else 6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                candidates.forEach{candidate->LocatedMerchantChip(candidate.merchant.name,candidate.location.name,{haptics.perform(Haptic.Select);onEntry(candidate.merchant.id)},Modifier.testTag("nearby-merchant-${candidate.merchant.id}"))}
            }
        }
    }
}

@Composable internal fun CapturePlaceLocation(vm:AppViewModel,autoLocate:Boolean=false,onFix:(LocationFix)->Unit) {
    val request=rememberLocationRequest(vm);val locate=rememberLocationAction(request)
    val read=request.state
    LaunchedEffect(read){(read as? LocationRead.Ready)?.let{onFix(it.fix)}}
    val autoAction=rememberLocationAction(request,userInitiated=false)
    LaunchedEffect(Unit){if(autoLocate)autoAction()}
    YLink(if(read is LocationRead.Locating)word("正在定位…","現在地を取得中…")else word("回到当前位置","現在地に戻る"),locate,Modifier.testTag("place-picker-locate"))
    if(read is LocationRead.Failure)LocationFailureNote(read)
}

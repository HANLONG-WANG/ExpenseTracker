package com.yohaku.expensetracker.ui.features

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.graphics.ImageDecoder
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import java.io.File
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.scaledPhotoSize
import com.yohaku.expensetracker.domain.model.EntryDraft
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import androidx.compose.runtime.saveable.Saver
import com.yohaku.expensetracker.ui.features.scan.*
import com.yohaku.expensetracker.receipt.scan.ScanTemporaryFiles
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun BookSnapshot.hasImages(d:EntryDraft)=d.receiptFileIds.isNotEmpty()||files.any{it.id in d.attachmentIds&&it.mime.startsWith("image/")}

internal class EntryPhotoOption(val original:Boolean,val byDefault:Boolean,val onChange:(Boolean)->Unit)

/** Before the first image there is nothing to put the choice under, so the form keeps it with its secondary options. */
@Composable internal fun firstPhotoOption(s:BookSnapshot,d:EntryDraft,vm:AppViewModel):EntryPhotoOption? {
    val byDefault=vm.photoSaveOriginal.collectAsStateWithLifecycle().value?:return null
    val option by vm.mediaImportOption.collectAsStateWithLifecycle()
    if(s.hasImages(d))return null
    return EntryPhotoOption(option?.takeIf{it.session==d.mediaSession}?.preserveOriginal?:byDefault,byDefault){vm.setMediaImportOption(d.mediaSession,it)}
}

@Composable internal fun photoStorageInfo()=word("关闭时会压缩之后导入的图片，节省空间；已导入的图片不变。","オフにすると、これから取り込む画像を圧縮します。取り込み済みの画像は変わりません。")

@Composable internal fun receiptCameraLabel()=word("拍小票","レシート撮影")

@Composable internal fun EntryMediaPanel(s:BookSnapshot,d:EntryDraft,vm:AppViewModel) {
    val context=LocalContext.current
    val camera=LocalReceiptCamera.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val defaultOriginal by vm.photoSaveOriginal.collectAsStateWithLifecycle()
    val option by vm.mediaImportOption.collectAsStateWithLifecycle()
    val progress by vm.mediaImportProgress.collectAsStateWithLifecycle()
    val preserveOriginal=option?.takeIf{it.session==d.mediaSession}?.preserveOriginal?:defaultOriginal
    LaunchedEffect(d.mediaSession,defaultOriginal){if(option?.session!=d.mediaSession)defaultOriginal?.let{vm.setMediaImportOption(d.mediaSession,it)}}
    val attachments=rememberLauncherForActivityResult(MediaPickerContract("*/*",word("选择附件应用","添付ファイルを選ぶアプリ"))){uris->vm.importFiles(context,s.book.id,uris,false)}
    val receipts=rememberLauncherForActivityResult(MediaPickerContract("image/*",word("选择小票图片应用","レシート画像を選ぶアプリ"))){uris->vm.importFiles(context,s.book.id,uris,true)}
    var preview by rememberSaveable(d.mediaSession){mutableStateOf<String?>(null)}
    val ready=!busy&&preserveOriginal!=null
    Column(Modifier.fillMaxWidth().testTag("entry-media"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.height(IntrinsicSize.Min).testTag("entry-media-tools"),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            if(camera!=null)YTool("camera",receiptCameraLabel(),{camera(s.book.id,ReceiptTarget.Draft(d.mediaSession))},Modifier.weight(1f).fillMaxHeight().testTag("media-take-receipt"),ready,media=true)
            YTool("image",word("选小票","レシート画像"),{receipts.launch(Unit)},Modifier.weight(1f).fillMaxHeight().testTag("media-add-receipts"),ready,media=true)
            YTool("paperclip",word("附件","添付"),{attachments.launch(Unit)},Modifier.weight(1f).fillMaxHeight().testTag("media-add-attachments"),ready,media=true)
        }
        progress?.takeIf{it.session==d.mediaSession}?.let{YText(word("正在导入 ${it.current}/${it.total}","取り込み中 ${it.current}/${it.total}"),12,Modifier.testTag("media-import-progress"))}
        if(d.receiptFileIds.isNotEmpty())MaterialReceiptStrip(d.receiptFileIds.size,null) {
            d.receiptFileIds.forEachIndexed{index,id->s.files.find{it.id==id}?.let{file->
                fun move(to:Int){val values=d.receiptFileIds.toMutableList();values[index]=values[to];values[to]=id;vm.changeEntry(s.book.id,d.copy(receiptFileIds=values))}
                MaterialReceiptImage(id,index,{preview=id},{vm.changeEntry(s.book.id,d.copy(receiptFileIds=d.receiptFileIds-id))},if(index>0)({move(index-1)})else null,if(index<d.receiptFileIds.lastIndex)({move(index+1)})else null,
                    enabled=!busy) {
                    MediaThumbnail(vm.repository,file,Modifier.fillMaxSize(),crop=true)
                }
            }}
        }
        if(d.attachmentIds.isNotEmpty())Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
            d.attachmentIds.forEach{id->s.files.find{it.id==id}?.let{file->MediaFileRow(vm.repository,file,{preview=id},if(busy)null else ({vm.changeEntry(s.book.id,d.copy(attachmentIds=d.attachmentIds-id))}))}}
        }
        if(s.hasImages(d)&&preserveOriginal!=null)YToggle(word("之后的图片原样保存","以後の画像をそのまま保存"),preserveOriginal,{vm.setMediaImportOption(d.mediaSession,it)},Modifier.testTag("media-preserve-original"),enabled=!busy,info=photoStorageInfo())
    }
    d.id?.let { ReceiptProducts(s,it,vm) }
    preview?.let{id->s.files.find{it.id==id}?.let{file->
        val receipt=id in d.receiptFileIds
        val group=if(receipt)d.receiptFileIds else d.attachmentIds
        MediaPreview(vm.repository,file,{preview=null},group.mapNotNull{key->s.files.find{it.id==key}},
            onCrop=if(!receipt||camera==null||busy)null else {current->
                camera(s.book.id,ReceiptTarget.Draft(d.mediaSession,current))
            })
    }}
}
/** Stable destination; replacing an image is always an operation on a draft media session. */
@Serializable
internal sealed interface ReceiptTarget {
    @Serializable data class Draft(val session:String,val replaceFileId:String?=null):ReceiptTarget
    @Serializable data class Record(val eventId:String):ReceiptTarget
}
@Serializable
internal data class PendingReceiptScan(
    val bookId:String,val target:ReceiptTarget,val photoPath:String?=null,
    val preserveOriginal:Boolean?=null,val theme:String,val language:String,
    val outputPath:String?=null,
)
/** App-level owner: the destination and borrowed source survive Activity/process recreation. */
internal val LocalReceiptCamera=staticCompositionLocalOf<((bookId:String,target:ReceiptTarget)->Unit)?>{null}
private class ReceiptCameraController(val launch:(String,ReceiptTarget)->Unit,val overlay:@Composable ()->Unit)
/** Mount the scan AFTER the app's sheets, including when every window is restored together. */
@Composable internal fun ReceiptCameraHost(
    vm:AppViewModel,
    scanFlow:@Composable (ScanFlowRequest,AppPreferences,(ScanFlowResult)->Unit,()->Unit)->Unit = { request,preferences,done,cancel ->
        ScanFlow(request,preferences,done,cancel)
    },
    content:@Composable ()->Unit,
) {
    val camera=rememberReceiptCamera(vm,scanFlow)
    val state by vm.state.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalReceiptCamera provides camera.launch){content()}
    // During process restoration, wait for the underlying record/form to mount too.
    if(state!=AppState.Loading)camera.overlay()
}
@Composable private fun rememberReceiptCamera(
    vm:AppViewModel,
    scanFlow:@Composable (ScanFlowRequest,AppPreferences,(ScanFlowResult)->Unit,()->Unit)->Unit,
):ReceiptCameraController {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val importing by vm.receiptScanImport.collectAsStateWithLifecycle()
    var discarding by remember { mutableStateOf(false) }
    var pending by rememberSaveable(stateSaver=Saver<PendingReceiptScan?,String>(
        save={it?.let{value->Json.encodeToString(value)}},restore={Json.decodeFromString<PendingReceiptScan>(it)},
    )){mutableStateOf(null)}
    DisposableEffect(vm,pending!=null) {
        vm.mediaScanning.value=pending!=null
        onDispose{vm.mediaScanning.value=false}
    }
    val overlay:@Composable ()->Unit = {
        pending?.let { scan ->
            val targetKey=Json.encodeToString(scan.target)
            YohakuTheme(scan.theme,scan.language) {
                val outputPath=scan.outputPath
                if(outputPath==null) {
                    scanFlow(ScanFlowRequest(targetKey,scan.photoPath?.let(::File),
                        if(scan.photoPath==null)ScanPhotoSource.CAMERA else ScanPhotoSource.EXISTING_IMAGE),vm.preferences,{result->
                        check(result.target==targetKey)
                        pending=scan.copy(outputPath=result.file.path)
                    },{pending=null})
                } else {
                    val status=importing?.takeIf{it.path==outputPath}?.status
                    LaunchedEffect(outputPath,status) {
                        if(status==null)vm.importReceiptScan(context.applicationContext,scan)
                        else if(status==ReceiptScanImportStatus.IMPORTED)pending=null
                    }
                    val failed=status==ReceiptScanImportStatus.FAILED
                    fun discard() {
                        if(vm.receiptScanImport.value?.status!=ReceiptScanImportStatus.FAILED||discarding)return
                        discarding=true
                        scope.launch {
                            withContext(Dispatchers.IO){ScanTemporaryFiles.discard(File(outputPath).parentFile!!)}
                            pending=null;discarding=false
                        }
                    }
                    Dialog(onDismissRequest={discard()},properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
                        ScanReviewWaiting(failed&&!discarding,
                            {vm.importReceiptScan(context.applicationContext,scan,retry=true)},
                            {discard()},cancellable=failed&&!discarding)
                    }
                }
            }
        }
    }
    val launch:(String,ReceiptTarget)->Unit = launch@{bookId,target->
        if(pending!=null||vm.busy.value)return@launch
        val snapshot=(vm.state.value as? AppState.Ready)?.snapshot?.takeIf{it.book.id==bookId}?:return@launch
        val draft=target as? ReceiptTarget.Draft
        val photo=draft?.replaceFileId?.let{id->vm.repository.mediaFile(snapshot.files.first{it.id==id}).path}
        val original=draft?.let{vm.mediaImportOption.value?.takeIf{option->option.session==it.session}?.preserveOriginal?:vm.photoSaveOriginal.value}
        pending=PendingReceiptScan(bookId,target,photo,original,snapshot.book.theme,snapshot.book.language)
    }
    return ReceiptCameraController(launch,overlay)
}
/** "JPG · 1.2 MB": the kind people recognise and a size they can compare. */
internal fun fileSummary(file:FileBlobEntity):String {
    val extension=file.originalName.substringAfterLast('.',"").takeIf{it.length in 1..5&&it.all(Char::isLetterOrDigit)}?:file.mime.substringAfter('/').substringAfterLast('.').substringAfterLast('-')
    val size=when{file.size>=1_000_000->"%.1f MB".format(java.util.Locale.ROOT,file.size/1_000_000.0);file.size>=1_000->"${file.size/1_000} KB";else->"${file.size} B"}
    return extension.uppercase()+" · "+size
}
@Composable private fun MediaFileRow(repository:LedgerRepository,file:FileBlobEntity,onPreview:()->Unit,onRemove:(()->Unit)?=null) {
    val thumbnail:(@Composable ()->Unit)?=if(file.mime.startsWith("image/"))({MediaThumbnail(repository,file,Modifier.fillMaxSize(),crop=true)})else null
    MaterialFileTile(file.id,file.originalName,fileSummary(file),file.mime.startsWith("audio/"),onPreview,onRemove,thumbnail)
}
@Composable internal fun RecordMediaPanel(s:BookSnapshot,event:EventEntity,vm:AppViewModel) {
    var preview by rememberSaveable(event.id){mutableStateOf<String?>(null)}
    val attachments=s.entryAttachments(event.id);val receipts=s.entryReceiptImages(event.id)
    if(receipts.isEmpty())RecordReceiptUpload(s,event,vm)
    if(attachments.isNotEmpty())ThemeSection(word("附件","添付ファイル"))
    if(attachments.isNotEmpty())Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
        attachments.forEach{file->MediaFileRow(vm.repository,file,{preview=file.id})}
    }
    if(receipts.isNotEmpty()) {
        ThemeSection(word("小票","レシート"),word("小票工作台","レシート一覧"),{vm.navigate("receipts")})
        MaterialReceiptStrip(receipts.size,s.receipts.find{it.eventId==event.id}?.status=="SORTED") {
            receipts.forEachIndexed{index,file->MaterialReceiptImage(file.id,index,{preview=file.id},null,null,null) {
                MediaThumbnail(vm.repository,file,Modifier.fillMaxSize(),crop=true)
            }}
        }
    }
    ReceiptProducts(s,event.id,vm)
    preview?.let{id->s.files.find{it.id==id}?.let{MediaPreview(vm.repository,it,{preview=null},if(receipts.any{f->f.id==id})receipts else attachments)}}
}
/** A saved record without receipt images can take its first ones here; storage follows the global photo setting. */
@Composable private fun RecordReceiptUpload(s:BookSnapshot,event:EventEntity,vm:AppViewModel) {
    val context=LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val progress by vm.mediaImportProgress.collectAsStateWithLifecycle()
    val picker=rememberLauncherForActivityResult(MediaPickerContract("image/*",word("选择小票图片应用","レシート画像を選ぶアプリ"))){uris->vm.importRecordReceipts(context,s.book.id,event.id,uris)}
    val camera=LocalReceiptCamera.current
    progress?.takeIf{it.session==event.id}?.let{YText(word("正在导入 ${it.current}/${it.total}","取り込み中 ${it.current}/${it.total}"),12,Modifier.testTag("media-import-progress"))}
    Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        if(camera!=null)YTool("camera",receiptCameraLabel(),{camera(s.book.id,ReceiptTarget.Record(event.id))},Modifier.weight(1f).fillMaxHeight().testTag("record-take-receipt"),!busy,media=true)
        YTool("image",word("选小票","レシート画像"),{picker.launch(Unit)},Modifier.weight(1f).fillMaxHeight().testTag("record-add-receipts"),!busy,media=true)
    }
}
internal suspend fun decodeMedia(repository:LedgerRepository,file:FileBlobEntity,maxSize:Int):android.graphics.Bitmap=withContext(Dispatchers.IO) {
    val path=repository.mediaFile(file);check(path.isFile){"附件文件缺失 / 添付ファイルがありません"}
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(path)){decoder,info,_->
            val size=scaledPhotoSize(info.size.width,info.size.height,maxSize)
            decoder.setTargetSize(size.width,size.height);decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }catch(_:java.io.IOException){error("无法解码这张图片 / この画像を読み込めません")}
}
@Composable internal fun MediaThumbnail(repository:LedgerRepository,file:FileBlobEntity,modifier:Modifier=Modifier.fillMaxWidth().heightIn(max=180.dp),crop:Boolean=false) {
    var failure by remember(file.id){mutableStateOf<String?>(null)}
    val bitmap by produceState<android.graphics.Bitmap?>(null,file.id){try{value=decodeMedia(repository,file,512)}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){failure=e.message}}
    bitmap?.let{Image(it.asImageBitmap(),file.originalName,modifier,contentScale=if(crop)ContentScale.Crop else ContentScale.Fit,alignment=androidx.compose.ui.Alignment.TopCenter)}
    failure?.let{MediaFailure(it,11)}
}
@Composable private fun MediaFailure(message:String,size:Int,modifier:Modifier=Modifier) {
    YText(bilingual(message),size,modifier,color=LocalYohaku.current.warm)
}
@Composable internal fun MediaPreview(repository:LedgerRepository,file:FileBlobEntity,onDismiss:()->Unit,images:List<FileBlobEntity> = listOf(file),onCrop:((String)->Unit)?=null) {
    val group=images.filter{it.mime.startsWith("image/")}
    var selected by rememberSaveable(file.id){mutableStateOf(file.id)}
    val current=group.find{it.id==selected}?:file
    val index=group.indexOf(current).coerceAtLeast(0)
    key(current.id){MediaPreviewFile(repository,current,onDismiss,index,group.size.coerceAtLeast(1),{selected=group[index-1].id},{selected=group[index+1].id},onCrop)}
}
@Composable private fun MediaPreviewFile(repository:LedgerRepository,file:FileBlobEntity,onDismiss:()->Unit,index:Int,count:Int,onPrevious:()->Unit,onNext:()->Unit,onCrop:((String)->Unit)?) {
    val context=LocalContext.current
    var failure by remember(file.id){mutableStateOf<String?>(null)}
    var bitmap by remember(file.id){mutableStateOf<android.graphics.Bitmap?>(null)}
    var scale by remember(file.id){mutableFloatStateOf(1f)}
    var x by remember(file.id){mutableFloatStateOf(0f)};var y by remember(file.id){mutableFloatStateOf(0f)}
    LaunchedEffect(file.id){if(file.mime.startsWith("image/"))try{bitmap=decodeMedia(repository,file,4096)}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){failure=e.message}}
    fun external() {
        try {
            val physical=repository.mediaFile(file);check(physical.isFile){"附件文件缺失 / 添付ファイルがありません"}
            val uri=FileProvider.getUriForFile(context,context.packageName+".files",physical,file.originalName).buildUpon().appendQueryParameter("mime",file.mime).build()
            val intent=Intent(Intent.ACTION_VIEW).setDataAndType(uri,file.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply{clipData=ClipData.newRawUri(file.originalName,uri)}
            val chooser=Intent.createChooser(intent,null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                arrayOf(android.content.ComponentName(context,com.yohaku.expensetracker.MainActivity::class.java)))
            context.startActivity(chooser)
        }catch(_:ActivityNotFoundException){failure="没有可以打开此格式的应用 / この形式を開くアプリがありません"}catch(e:Exception){failure=e.message?:"无法打开附件 / 添付を開けません"}
    }
    val image=file.mime.startsWith("image/");val audio=file.mime.startsWith("audio/")
    val openLabel=word("用其他应用打开","他のアプリで開く")
    val zoomed=scale!=1f||x!=0f||y!=0f
    // The double-tap gesture outlives a recomposition, so both read the state itself.
    fun toggleZoom(){if(scale!=1f||x!=0f||y!=0f){scale=1f;x=0f;y=0f}else scale=2.5f}
    val turnPage by rememberUpdatedState<(Int)->Unit>{step->if(step<0&&index>0)onPrevious()else if(step>0&&index<count-1)onNext()}
    YSheet(if(audio)word("音频","音声")else if(image)word("图片","画像")else word("附件","添付ファイル"),onDismiss) {
        if(image||audio)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                if(image)YText(file.originalName,LocalYohaku.current.type.body,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                YText(fileSummary(file),11,Modifier.testTag("media-preview-meta"),color=LocalYohaku.current.muted)
            }
            if(onCrop!=null)YButton(word("裁剪","切り抜き"),{onDismiss();onCrop(file.id)},
                Modifier.heightIn(min=44.dp).testTag("media-receipt-process-${file.id}"),inline=true)
            YIconAction("open",openLabel,{external()},Modifier.testTag("media-external-open"))
        }
        failure?.let{MediaFailure(it,13,Modifier.testTag("media-preview-error"))}
        when {
            image->ImageViewer(index,count,zoomed,onPrevious,onNext,{toggleZoom()}) {
                bitmap?.let{BoxWithConstraints(Modifier.fillMaxWidth().height(380.dp).clipToBounds(),contentAlignment=Alignment.Center) {
                    val ratio=it.width.toFloat()/it.height
                    val width=minOf(maxWidth,380.dp*ratio)
                    val t=LocalYohaku.current
                    val paper=when(t.id){"journal"->Modifier.shadow(5.dp);"objects"->Modifier.shadow(3.dp).border(5.dp,Color(0xfffffaf0));else->Modifier}
                    val limit=with(LocalDensity.current){56.dp.toPx()}
                    // A sideways swipe turns the page only while the picture is at its own size; zoomed in, it moves the picture.
                    val swipe=if(zoomed)Modifier.pointerInput(file.id,true){detectTransformGestures{_,pan,zoom,_->scale=(scale*zoom).coerceIn(1f,6f);x+=pan.x;y+=pan.y}}
                        else Modifier.pointerInput(file.id,false){awaitEachGesture {
                            awaitFirstDown(requireUnconsumed=false);var moved=0f
                            while(true) {
                                val event=awaitPointerEvent();val zoom=event.calculateZoom()
                                if(event.changes.size>1&&zoom!=1f){scale=(scale*zoom).coerceIn(1f,6f);event.changes.forEach{c->c.consume()};continue}
                                moved+=event.calculatePan().x
                                if(event.changes.none{c->c.pressed})break
                            }
                            if(moved>limit)turnPage(-1)else if(moved< -limit)turnPage(1)
                        }}
                    Image(it.asImageBitmap(),file.originalName,Modifier.width(width).height(width/ratio).then(paper).testTag("media-image").semantics{stateDescription="${(scale*100).toInt()}%"}.pointerInput(file.id,"tap"){detectTapGestures(onDoubleTap={toggleZoom()})}.then(swipe).graphicsLayer(scaleX=scale,scaleY=scale,translationX=x,translationY=y),contentScale=ContentScale.Fit)
                }}?:if(failure==null)YText(word("正在读取图片…","画像を読み込み中…"),12)else Unit
            }
            audio->AudioPreview(repository,file,{failure=it})
            else->{
                ExternalFileCover(file.originalName,fileSummary(file))
                YButton(openLabel,{external()},Modifier.testTag("media-external-open"),primary=true)
            }
        }
    }
}
@Composable private fun AudioPreview(repository:LedgerRepository,file:FileBlobEntity,onFailure:(String)->Unit) {
    var player by remember(file.id){mutableStateOf<MediaPlayer?>(null)}
    var playing by remember(file.id){mutableStateOf(false)}
    var duration by remember(file.id){mutableIntStateOf(0)};var position by remember(file.id){mutableIntStateOf(0)}
    DisposableEffect(file.id) {
        val media=MediaPlayer()
        try {
            val physical=repository.mediaFile(file);check(physical.isFile){"附件文件缺失 / 添付ファイルがありません"}
            media.setDataSource(physical.path)
            media.setOnPreparedListener{duration=it.duration;player=it}
            media.setOnCompletionListener{playing=false;position=duration}
            media.setOnErrorListener{_,_,_->playing=false;player=null;onFailure("无法解码这个音频 / この音声を再生できません");true}
            media.prepareAsync()
        }catch(e:Exception){onFailure(e.message?:"无法打开音频 / 音声を開けません")}
        onDispose{media.release();player=null}
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE){if(playing){player?.pause();playing=false}}
    LaunchedEffect(playing){while(playing){position=player?.currentPosition?:0;delay(250)}}
    ThemedAudio(file.originalName,position,duration,playing,player!=null,{
        val media=player!!
        if(playing)media.pause()else {if(position>=duration){media.seekTo(0);position=0};media.start()}
        playing=!playing
    },{position=it;player?.seekTo(it)})
}

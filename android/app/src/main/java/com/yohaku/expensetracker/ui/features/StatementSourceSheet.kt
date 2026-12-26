package com.yohaku.expensetracker.ui.features

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.domain.model.scaledPhotoSize
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.db.StatementBatchEntity
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId

internal data class OriginalPage(val source:StatementSource,val location:StatementLocation?)

@Composable internal fun StatementLocationLinks(locations:List<StatementLocation>?,origins:List<StatementOrigin>,onOpen:(OriginalPage)->Unit) {
    if(locations.isNullOrEmpty())return
    for(location in locations){
        val source=origins.flatMap{it.sources}.firstOrNull{it.file.id==location.file_id}
        val label=listOfNotNull(source?.file?.name,location.page?.let{word("第 ${it} 页","${it} 頁")},
            location.line?.let{word("第 ${it} 行","${it} 行目")}).joinToString(" · ")
        if(source!=null)YLink(label,{onOpen(OriginalPage(source,location))},Modifier.testTag("statement-location-${location.file_id}-${location.page}-${location.line}"))
        else if(label.isNotBlank())YText(label+" · "+word("本机无原图","端末に画像なし"),11,color=LocalYohaku.current.muted)
    }
}

private fun renderPage(file:File,source:CloudFile,page:Int,limit:Int?=null):Pair<Bitmap,Int>? {
    if(source.mime=="application/pdf"||source.name.endsWith(".pdf",true)) {
        return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{fd->PdfRenderer(fd).use{pdf->
            require(page in 1..pdf.pageCount){"来源文件没有这一页 / 元ファイルにこのページがありません"}
            pdf.openPage(page-1).use{p->
                val scale=(limit?:1800).toFloat()/maxOf(p.width,p.height)
                val bitmap=Bitmap.createBitmap((p.width*scale).toInt().coerceAtLeast(1),(p.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap to pdf.pageCount
            }
        }}
    }
    if(source.mime?.startsWith("image/")==true||source.name.substringAfterLast('.').lowercase() in listOf("jpg","jpeg","png","webp","heic")) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)){decoder,info,_->
            val size=scaledPhotoSize(info.size.width,info.size.height,limit?:2400)
            decoder.setTargetSize(size.width,size.height);decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        } to 1
    }
    return null
}

private val thumbnails=Dispatchers.IO.limitedParallelism(2)

/** Never fetch a missing source just to build the list. The full viewer handles retrieval and errors. */
@Composable private fun SourceThumbnail(source:StatementSource) {
    val directory=LocalContext.current.filesDir
    val bitmap by produceState<Bitmap?>(null,source) {
        value=withContext(thumbnails) {
            try {source.verifiedFile(directory)?.let{renderPage(it,source.file,1,160)?.first}}
            catch(e:java.io.IOException){null}
            catch(e:SecurityException){null}
            catch(e:IllegalArgumentException){null}
        }
    }
    val preview=bitmap
    Box(Modifier.size(44.dp,54.dp).background(LocalYohaku.current.soft),contentAlignment=Alignment.Center){
        if(preview!=null)Image(preview.asImageBitmap(),null,Modifier.fillMaxSize().testTag("statement-thumbnail-${source.file.id}"))
        else YIcon("file",Modifier.size(22.dp),LocalYohaku.current.muted)
    }
}

/** Where a statement came from: each file belongs to the first import that included it. */
@Composable internal fun StatementOriginsSheet(file:StatementFile,origins:List<StatementOrigin>,related:List<StatementBatchEntity>,onClose:()->Unit,onOpen:(OriginalPage)->Unit,onBatch:(String)->Unit) {
    val t=LocalYohaku.current
    val groups=remember(origins){
        val seen=mutableSetOf<String>()
        origins.mapNotNull{origin->
            val files=origin.sources.filter{seen.add(it.file.id)}
            val day=Instant.ofEpochMilli(origin.receipt.importedAt).atZone(ZoneId.systemDefault()).toLocalDate()
            if(files.isEmpty())null else day to files
        }
    }
    YSheet(word("来源文件","元ファイル"),onClose) {
        file.issues.forEach{YText(it,12,color=t.warm)}
        if(groups.isEmpty())YText(word("本机没有来源文件（备份不含原图）","この端末に元ファイルがありません（バックアップに画像は含まれません）"),13,color=t.muted)
        groups.forEachIndexed{index,(day,sources)->
            YText(day.toString()+if(index==0)word(" 导入"," 取込")else word(" 补充"," 追加"),13,color=t.muted)
            YList{sources.forEach{src->YListRow(src.file.name,Modifier.testTag("statement-source-${src.file.id}"),
                leading={SourceThumbnail(src)},onClick={onOpen(OriginalPage(src,null))})}}
        }
        if(related.isNotEmpty())YList{related.forEach{other->
            val f=remember(other.id){FileProtocols.statement(other.originalJson)}
            YListRow(word("同一任务的明细 ","同じ依頼の明細 ")+md(f.from)+"–"+md(f.to),note=f.source,onClick={onBatch(other.id)})
        }}
        YText(if(file.date_basis=="posted_date")word("按入账日核对","計上日で照合")else word("按消费日核对","利用日で照合"),12,color=t.muted)
    }
}

@Composable internal fun StatementSourceSheet(value:OriginalPage,vm:AppViewModel,onClose:()->Unit) {
    val source=value.source
    val context=LocalContext.current
    val t=LocalYohaku.current
    var page by rememberSaveable(value){mutableIntStateOf(value.location?.page?:1)}
    var count by remember(value){mutableIntStateOf(1)}
    var revision by remember{mutableIntStateOf(0)}
    var error by remember(value,page,revision){mutableStateOf<String?>(null)}
    val verified by produceState<Pair<Boolean,File?>>(false to null,value,revision){
        val file=try{withContext(Dispatchers.IO){source.verifiedFile(context.filesDir)}}catch(e:java.io.IOException){error=e.message;null}
        this.value=true to file
    }
    val physical=verified.second
    var rendered by remember(value,page,revision){mutableStateOf<Bitmap?>(null)}
    var read by remember(value,page,revision){mutableStateOf(false)}
    LaunchedEffect(verified,page,revision){
        try {
            if(physical!=null)withContext(Dispatchers.IO){renderPage(physical,source.file,page)}?.let{(bitmap,pages)->rendered=bitmap;count=pages}
        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message}
        read=verified.first
    }
    var scale by remember(value,page){mutableFloatStateOf(1f)}
    var x by remember(value,page){mutableFloatStateOf(0f)};var y by remember(value,page){mutableFloatStateOf(0f)}
    val zoomed=scale!=1f||x!=0f||y!=0f
    // Reads the state itself: the double-tap detector keeps the function it started with.
    fun toggleZoom(){if(scale!=1f||x!=0f||y!=0f){scale=1f;x=0f;y=0f}else scale=2.5f}
    YSheet(source.file.name,onClose) {
        val place=listOfNotNull(if(count>1)word("第 $page 页","$page 頁")else null,value.location?.line?.takeIf{page==(value.location.page?:1)}?.let{word("第 $it 行","$it 行目")})
        if(place.isNotEmpty())YText(place.joinToString(" · "),14,Modifier.testTag("statement-source-place"),bold=true)
        error?.let{YText(bilingual(it),12,color=t.warm)}
        val bitmap=rendered
        when {
            bitmap!=null->ImageViewer(page-1,count,zoomed,{page--},{page++},{toggleZoom()}) {
                // A statement is read in full width first; the picture takes the height that needs.
                val move=if(zoomed)Modifier.pointerInput(value,page){detectTransformGestures{_,pan,zoom,_->scale=(scale*zoom).coerceIn(1f,6f);x+=pan.x;y+=pan.y}} else Modifier
                Image(bitmap.asImageBitmap(),source.file.name,Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat()/bitmap.height).testTag("statement-original-image")
                    .pointerInput(value,page){detectTapGestures(onDoubleTap={toggleZoom()})}.then(move).graphicsLayer(scaleX=scale,scaleY=scale,translationX=x,translationY=y))
            }
            error!=null->{}
            !read->Box(Modifier.fillMaxWidth().height(260.dp).background(t.soft).testTag("statement-original-loading"),contentAlignment=Alignment.Center){YText(word("正在读取…","読み込み中…"),13,color=t.muted)}
            physical==null->{
                YText(word("本机没有来源文件（备份不含原图）","この端末に元ファイルがありません（バックアップに画像は含まれません）"),13,Modifier.testTag("statement-original-missing"))
                vm.cloud?.let{cloud->YButton(word("从云端取回","クラウドから取得"),{vm.execute(onSuccess={revision++}){cloud.fetchStatementSource(source)}},Modifier.testTag("statement-original-retrieve"),primary=true)}
            }
            else->{
                val export=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument(source.file.mime?:"application/octet-stream")){uri->
                    if(uri!=null)vm.execute{requireNotNull(context.contentResolver.openOutputStream(uri)).use{out->physical.inputStream().use{it.copyTo(out)}}}
                }
                YButton(word("另存后用其他应用打开","保存してほかのアプリで開く"),{export.launch(source.file.name)},primary=true)
            }
        }
    }
}

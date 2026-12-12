package com.yohaku.expensetracker.ui.features

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.domain.model.scaledPhotoSize
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.files.StatementLocation
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal data class OriginalPage(val source:StatementSource,val location:StatementLocation?)

@Composable internal fun StatementLocationLinks(locations:List<StatementLocation>?,origins:List<StatementOrigin>,onOpen:(OriginalPage)->Unit) {
    if(locations.isNullOrEmpty())return
    for(location in locations){
        val source=origins.flatMap{it.sources}.firstOrNull{it.file.id==location.file_id}
        val label=listOfNotNull(source?.file?.name,location.page?.let{word("第 ${it} 页","${it} 頁")},
            location.line?.let{word("第 ${it} 行","${it} 行")}).joinToString(" · ")
        if(source!=null)YLink(label,{onOpen(OriginalPage(source,location))},Modifier.testTag("statement-location-${location.file_id}-${location.page}-${location.line}"))
        else if(label.isNotBlank())YText(label+" · "+word("本机无原图","端末に画像なし"),11)
    }
}

private fun renderPage(file:File,source:CloudFile,page:Int):Pair<Bitmap,Int>? {
    if(source.mime=="application/pdf"||source.name.endsWith(".pdf",true)) {
        return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{fd->PdfRenderer(fd).use{pdf->
            require(page in 1..pdf.pageCount){"原件没有这一页 / 原本にこのページがありません"}
            pdf.openPage(page-1).use{p->
                val scale=1800f/maxOf(p.width,p.height)
                val bitmap=Bitmap.createBitmap((p.width*scale).toInt().coerceAtLeast(1),(p.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap to pdf.pageCount
            }
        }}
    }
    if(source.mime?.startsWith("image/")==true||source.name.substringAfterLast('.').lowercase() in listOf("jpg","jpeg","png","webp","heic")) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)){decoder,info,_->
            val size=scaledPhotoSize(info.size.width,info.size.height,2400)
            decoder.setTargetSize(size.width,size.height);decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        } to 1
    }
    return null
}

@Composable internal fun StatementSourceSheet(value:OriginalPage,vm:AppViewModel,onClose:()->Unit) {
    val source=value.source
    val context=LocalContext.current
    var page by rememberSaveable(value){mutableIntStateOf(value.location?.page?:1)}
    var revision by remember{mutableIntStateOf(0)}
    var error by remember(value,page,revision){mutableStateOf<String?>(null)}
    val verified by produceState<Pair<Boolean,File?>>(false to null,value,revision){
        val file=try{withContext(Dispatchers.IO){source.verifiedFile(context.filesDir)}}catch(e:java.io.IOException){error=e.message;null}
        this.value=true to file
    }
    val physical=verified.second
    var rendered by remember(value,page,revision){mutableStateOf<Pair<Bitmap,Int>?>(null)}
    var read by remember(value,page,revision){mutableStateOf(false)}
    LaunchedEffect(verified,page,revision){
        try {
            if(physical!=null)rendered=withContext(Dispatchers.IO){renderPage(physical,source.file,page)}
        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message}
        read=verified.first
    }
    YSheet(word("流水原件","明細の原本"),onClose) {
        ThemeAuditPanel(source.file.name,Modifier.testTag("statement-source-original"),showCaption=false) {
            YText(listOfNotNull(word("第 ${page} 页","${page} 頁"),value.location?.line?.takeIf{page==(value.location.page?:1)}?.let{word("第 ${it} 行","${it} 行")}).joinToString(" · "),13)
            YText("SHA-256 · "+source.file.sha256,10)
            error?.let{YText(localizedRepositoryMessage(it),12,color=LocalYohaku.current.warm)}
            rendered?.let{(bitmap,count)->
                Image(bitmap.asImageBitmap(),source.file.name,Modifier.fillMaxWidth().heightIn(max=520.dp).testTag("statement-original-image"))
                if(count>1)YActionRow {
                    YButton(word("上一页","前頁"),{page--},enabled=page>1)
                    YButton(word("下一页","次頁"),{page++},enabled=page<count)
                }
            }
            if(read&&physical==null){
                YText(word("本机没有这份原件的图片（备份不含原图）","この端末には原本の画像がありません（バックアップに画像は含まれません）"),12,Modifier.testTag("statement-original-missing"))
                vm.cloud?.let{cloud->YButton(word("从原任务取回","元の依頼から再取得"),{vm.execute(onSuccess={revision++}){cloud.fetchStatementSource(source)}},Modifier.testTag("statement-original-retrieve"))}
            }else if(read&&rendered==null&&error==null&&physical!=null){
                val export=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument(source.file.mime?:"application/octet-stream")){uri->
                    if(uri!=null)vm.execute{requireNotNull(context.contentResolver.openOutputStream(uri)).use{out->physical.inputStream().use{it.copyTo(out)}}}
                }
                YButton(word("保存原件以打开","原本を保存して開く"),{export.launch(source.file.name)})
            }
        }
    }
}

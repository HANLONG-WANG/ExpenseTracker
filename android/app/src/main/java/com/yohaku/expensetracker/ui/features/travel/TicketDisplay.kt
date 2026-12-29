package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.view.WindowManager
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.pager.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.*
import kotlinx.coroutines.*

@Composable internal fun PlanUi.ShowTicket(ticket:Ticket){
    val ui=this
    val context=LocalContext.current
    val theme=LocalYohaku.current
    var bright by rememberSaveable{mutableStateOf(false)}
    var awake by rememberSaveable{mutableStateOf(false)}
    val pager=rememberPagerState{maxOf(ticket.proofs.size,1)}
    var pages by rememberSaveable(ticket.id,ticket.proofs){mutableStateOf(ticket.proofs.map{it.page-1})}
    val scope=rememberCoroutineScope()
    Dialog(close,DialogProperties(usePlatformDefaultWidth=false)){
        val view=LocalView.current
        val focused=LocalWindowInfo.current.isWindowFocused
        DisposableEffect(view,bright,awake,focused){
            val window=(view.parent as DialogWindowProvider).window
            val prior=window.attributes.screenBrightness
            val flag=WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            val kept=window.attributes.flags and flag!=0
            if(focused && bright)window.attributes=window.attributes.apply{screenBrightness=1f}
            if(focused && awake)window.addFlags(flag)
            onDispose{
                window.attributes=window.attributes.apply{screenBrightness=prior}
                if(!kept)window.clearFlags(flag)
            }
        }
        Column(Modifier.fillMaxSize().background(theme.bg).safeDrawingPadding().padding(14.dp).testTag("ticket-display")){
            YPageHeader(ticket.name,onBack=close){if(!ticket.id.startsWith("asset:"))YLink(word("编辑","編集"),{ui.close();show("proof",ticket.id)})}
            YText(statusName(ticketState(ticket))+" · "+ticketName(ticket.type))
            if(ticket.instructions.isNotBlank())YText(ticket.instructions,14,maxLines=3)
            if(ticket.proofs.size>1)LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                itemsIndexed(ticket.proofs){i,proof->
                    val segment=p.orders.flatMap{it.segments}.find{it.id==proof.segment}
                    val label=listOfNotNull(proof.member?.let{member(it)},segment?.let{it.from+" → "+it.to},(i+1).toString()).joinToString(" · ")
                    YToggleChip(label,pager.currentPage==i,{scope.launch{pager.animateScrollToPage(i)}})
                }
            }
            HorizontalPager(pager,Modifier.weight(1f).fillMaxWidth()){index->
                val proof=ticket.proofs.getOrNull(index)
                val asset=assets.find{it.id==proof?.asset}
                if(proof!=null && asset!=null)Original(asset,pages[index]){value->pages=pages.toMutableList().apply{set(index,value)}}
                else Column(Modifier.verticalScroll(rememberScrollState())){
                    TripArt("BAG",Modifier.fillMaxWidth().height(160.dp))
                    if(ticket.url.isBlank())YText(word("暂无本机票面","端末にチケット画像がありません"))
                }
            }
            if(ticket.url.isNotBlank())YButton(word("打开原服务 · 需联网","提供元を開く・要通信"),{openWeb(context,vm,ticket.url)})
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                YToggleChip(word("高亮","高輝度"),bright,{bright=!bright},Modifier.testTag("ticket-bright"))
                YToggleChip(word("常亮","画面を維持"),awake,{awake=!awake},Modifier.testTag("ticket-awake"))
                ticket.order?.let{id->YLink(travelText(R.string.travel_orders),{ui.close();show("order",id)})}
                val current=ticket.proofs.getOrNull(pager.currentPage)
                val source=assets.find{it.id==current?.asset&&it.origin=="MATERIAL"}
                val owner=p.orders.singleOrNull{it.state!="CANCELLED"&&it.id==ticket.order}
                    ?:p.orders.singleOrNull{it.state!="CANCELLED"&&source!=null&&source.id in it.assets}
                if(owner!=null||source!=null)CloudStart(vm,t,t.target().copy(kind="TICKET",order=owner?.id),
                    "cloud-ticket",CloudSeed(proofPage=pages.getOrNull(pager.currentPage)?.plus(1)),source)
            }
        }
    }
}

@Composable private fun PlanUi.Original(asset:Asset,page:Int,selectPage:(Int)->Unit){
    val context=LocalContext.current
    if(asset.text!=null){
        Column(Modifier.verticalScroll(rememberScrollState())){
            YText(asset.text)
            if(asset.text.startsWith("https://"))YLink(word("打开链接","リンクを開く"),{openWeb(context,vm,asset.text)})
        }
        return
    }
    var count by remember{mutableIntStateOf(1)}
    var failed by remember{mutableStateOf(false)}
    var zoom by remember{mutableFloatStateOf(1f)}
    var angle by remember{mutableFloatStateOf(0f)}
    var offset by remember{mutableStateOf(Offset.Zero)}
    var image by remember{mutableStateOf<Bitmap?>(null)}
    LaunchedEffect(asset.id,page){
        failed=false;image=null
        try{
            val result=withContext(Dispatchers.IO){
                val blob=vm.repository.dao.file(t.bookId,asset.fileId!!)!!
                val file=vm.repository.mediaFile(blob)
                if(asset.mime=="application/pdf")ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{fd->
                    PdfRenderer(fd).use{pdf->pdf.openPage(page).use{p->
                        val scale=2600f/maxOf(p.width,p.height)
                        val bitmap=Bitmap.createBitmap((p.width*scale).toInt(),(p.height*scale).toInt(),Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        pdf.pageCount to bitmap
                    }}
                }else {
                    val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    BitmapFactory.decodeFile(file.path,bounds)
                    val opts=BitmapFactory.Options().apply{while(maxOf(bounds.outWidth,bounds.outHeight)/inSampleSize.coerceAtLeast(1)>3600)
                        inSampleSize=inSampleSize.coerceAtLeast(1)*2}
                    1 to requireNotNull(BitmapFactory.decodeFile(file.path,opts))
                }
            }
            count=result.first;image=result.second
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
    }
    Column(Modifier.fillMaxSize()){
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds(),contentAlignment=Alignment.Center){
            val bitmap=image
            if(bitmap!=null)Image(bitmap.asImageBitmap(),asset.originalName,Modifier.fillMaxSize()
                .transformable(state=rememberTransformableState{scale,pan,rotation->
                    zoom=(zoom*scale).coerceIn(1f,8f);angle+=rotation
                    offset=if(zoom==1f)Offset.Zero else offset+pan
                },canPan={zoom>1f}).graphicsLayer{scaleX=zoom;scaleY=zoom;rotationZ=angle;translationX=offset.x;translationY=offset.y})
            if(bitmap==null && !failed)YText(word("正在打开原件…","原本を開いています…"),color=LocalYohaku.current.muted)
            if(failed)YText(word("无法显示原件，请检查文件和页码","原本とページ番号を確認してください"))
        }
        if(count>1)YActionRow{
            YButton(word("上一页","前へ"),{selectPage(page-1)},Modifier.testTag("ticket-prev-page"),enabled=page>0)
            YText("${page+1} / $count")
            YButton(word("下一页","次へ"),{selectPage(page+1)},Modifier.testTag("ticket-next-page"),enabled=page+1<count)
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(13.dp)){
            YLink(word("放大","拡大"),{zoom=(zoom*1.5f).coerceAtMost(8f)})
            YLink(word("旋转","回転"),{angle+=90})
            YLink(word("还原","リセット"),{zoom=1f;angle=0f;offset=Offset.Zero})
        }
    }
}

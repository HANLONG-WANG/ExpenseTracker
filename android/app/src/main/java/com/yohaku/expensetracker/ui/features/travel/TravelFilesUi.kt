package com.yohaku.expensetracker.ui.features.travel

import com.yohaku.expensetracker.R
import android.content.*
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.Stop
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.LocalDate

@Composable internal fun ImportControls(vm:AppViewModel,target:FileTarget) {
    val context=LocalContext.current
    var paste by rememberSaveable{mutableStateOf(false)}
    var text by rememberSaveable{mutableStateOf("")}
    GuardUnsavedChanges(paste && text.isNotBlank())
    val input=vm.inbox
    val files=rememberLauncherForActivityResult(OpenMultipleDocuments()){if(it.isNotEmpty())input.submit(context,it,target=target)}
    val photos=rememberLauncherForActivityResult(PickMultipleVisualMedia()){if(it.isNotEmpty())input.submit(context,it,target=target)}
    val album=target.kind=="PHOTO"
    val pickPhotos={photos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))}
    if(album)YButton(word("从相册添加照片","写真を追加"),pickPhotos,Modifier.testTag("album-add"),primary=true)
    WholeChoices(Modifier.fillMaxWidth(),8.dp){
        YActionChip(word("选择文件","ファイルを選択"),false,{files.launch(arrayOf("*/*"))},Modifier.testTag("travel-picker"))
        if(!album)YActionChip(word("相册","写真"),false,pickPhotos)
        YActionChip(word("粘贴","貼り付け"),paste,{
            val clip=context.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip
            text=clip?.getItemAt(0)?.text?.toString().orEmpty();paste=true
        },Modifier.testTag("travel-paste"))
    }
    if(paste) {
        YField(word("文字或链接","テキストまたはリンク"),text,{text=it},multiline=true,inputTag="travel-text")
        YButton(word("预览","プレビュー"),{input.submit(context,emptyList(),text,target);paste=false;text=""},Modifier.testTag("travel-text-preview"),enabled=text.isNotBlank())
    }
}

@Composable internal fun InboxHost(vm:AppViewModel,books:List<BookEntity>,book:BookEntity?,openBackup:(Uri)->Unit) {
    val queue by vm.inbox.pending.collectAsStateWithLifecycle()
    val copying by vm.inbox.working.collectAsStateWithLifecycle()
    val review=queue.firstOrNull()
    if(review==null){
        if(copying>0)YSheet(word("正在暂存原件","原本を保存中"),{},dismissible=false){YProgress()}
        return
    }
    key(review.input.id) { IncomingSheet(vm,books,book,review,openBackup) }
}

@Composable private fun IncomingSheet(vm:AppViewModel,books:List<BookEntity>,book:BookEntity?,review:com.yohaku.expensetracker.platform.InboxReview,openBackup:(Uri)->Unit) {
        val context=LocalContext.current
        val input=review.input
        val busy by vm.busy.collectAsStateWithLifecycle()
        var cancel by rememberSaveable{mutableStateOf(false)}
        val initial=review.target
        var b by rememberSaveable{mutableStateOf(initial?.bookId?:book?.id.orEmpty())}
        var a by rememberSaveable{mutableStateOf(initial?.activityId)}
        var uuid by rememberSaveable{mutableStateOf(initial?.tripUuid)}
        var p by rememberSaveable{mutableStateOf(initial?.placeId)}
        val onlyImages=input.files.isNotEmpty() && input.files.all{it.mime.startsWith("image/")} && input.text==null
        var kind by rememberSaveable{mutableStateOf(initial?.kind?.takeUnless{it=="PHOTO"&&!onlyImages}?:"DOCUMENT")}
        var date by rememberSaveable{mutableStateOf(initial?.date)}
        var owner by remember{mutableStateOf<YDateSelection?>(null)}
        val draft by vm.entry.collectAsStateWithLifecycle()
        var deferred by rememberSaveable{mutableStateOf(false)}
        if(deferred && draft!=null)return
        var interval by remember{mutableStateOf(initial?.from to initial?.to)}
        val selection=FileTarget(b,a,p,date,kind,uuid,interval.first,interval.second,initial?.order?.takeIf{uuid==initial.tripUuid})
        LaunchedEffect(selection){if(!input.backup && b.isNotEmpty())vm.inbox.select(review,selection)}
        val stop={if(!busy)cancel=true}
        if(cancel) {
            YSheet(word("放弃本次资料？","今回の資料を破棄しますか？"),{cancel=false},danger=true){
                YText(word("未保存的暂存副本会删除，原文件不变。","未保存の一時コピーを削除します。元のファイルは変わりません。"))
                YButton(word("放弃","破棄"),{vm.inbox.dismiss(review)},danger=true)
                YButton(word("继续核对","確認を続ける"),{cancel=false})
            }
            return
        }
        if(input.backup) {
            YSheet(word("完整备份","バックアップ"),stop){
                YText(input.files.single().name)
                if(draft!=null)YText(word("请先保留或放弃未保存的记账内容","先に記録の下書きを保存または破棄してください"))
                if(draft!=null)YButton(word("暂存备份，返回记账","バックアップを保留して記録に戻る"),{deferred=true},Modifier.testTag("backup-defer"),primary=true)
                else YButton(word("转到恢复核对","復元の確認へ"),{
                    openBackup(FileProvider.getUriForFile(context,context.packageName+".files",input.files.single().path))
                    vm.inbox.release(review)
                },primary=true)
            }
            return
        }
        val active=books.filter{it.deletedAt==null && !it.archived}
        input.packages.singleOrNull()?.let{file->
            ImportPackage(vm,active,review.target?:FileTarget(b),file,stop){vm.inbox.dismiss(review)}
            return
        }
        val target=active.find{it.id==b}
        val opts by produceState<List<Pair<Trip,ActivityEntity>>>(emptyList(),target) {
            value=emptyList()
            if(target!=null && vm.repository.dao.features(b)?.activityMode==true)
                value=vm.travel.dao.observeTrips(b).first().filter{it.enabled}.mapNotNull{t->
                    vm.repository.dao.activity(t.bookId,t.activityId)?.takeIf{it.deletedAt==null}?.let{t to it}
                }
        }
        val locations by key(b){remember(b){vm.travel.places.currentLibrary(b)}.collectAsStateWithLifecycle(emptyList())}
        val trip=opts.find{it.second.id==a && it.first.tripUuid==uuid}
        val knownLink by produceState<PlaceItem?>(null,b,input.text,locations){
            val url=input.text?.trim()?:return@produceState
            value=vm.travel.knownMapLink(b,url,locations)
        }
        var cloud by remember{mutableStateOf(false)}
        if(cloud){
            TravelComposer(vm,b,trip?.first,selection.copy(from=interval.first,to=interval.second,kind=if(interval.first!=null)"ROUTE"else kind),
                input,back={cloud=false}){vm.inbox.dismiss(review)}
            return
        }
        val cover=kind=="COVER"
        val recent by produceState<Triple<Trip,Stop,Stop>?>(null,b,opts){
            val keys=context.getSharedPreferences("travel-map",android.content.Context.MODE_PRIVATE)
                .getString("recent",null)?.split('|')?:return@produceState
            if(keys.size!=7 || keys[0]!=b || System.currentTimeMillis()-keys[6].toLong() !in 0..3600000L)return@produceState
            val root=opts.firstOrNull{it.first.tripUuid==keys[2] && it.first.activityId==keys[1] &&
                it.first.planRev.toString()==keys[3]}?.first?:return@produceState
            val plan=vm.travel.state(b,root.activityId).plan
            val from=plan.nodes.find{it.id==keys[4]}?:return@produceState
            val to=plan.nodes.find{it.id==keys[5]}?:return@produceState
            value=Triple(root,from,to)
        }
        val label=if(a==null)word("个人地点库","個人ライブラリ")else word("本次旅行","この旅")
        YSheet(if(cover)word("更换旅行封面","旅のカバーを変更")else travelText(R.string.travel_import),stop) {
            if(draft!=null)YText(word("记账草稿会保留","記録の下書きは保持します"))
            input.files.forEach{IncomingRow(it)}
            input.text?.let{YText(it)}
            if(!cover){
                if(initial==null)recent?.let{(root,from,to)->
                    YLink(word("沿用刚查的区间","直前の区間を使用")+" · "+from.title+" → "+to.title,{
                        a=root.activityId;uuid=root.tripUuid;date=from.date;p=to.place;interval=from.id to to.id
                    })
                }
                TravelChoice(travelText(R.string.travel_book),b,active.map{it.id to it.name}){id->
                    b=id;a=null;uuid=null;p=null;date=null;interval=null to null
                }
                TravelChoice(word("保存到","保存先"),a.orEmpty(),listOf("" to word("个人地点库","個人ライブラリ"))+opts.map{it.second.id to it.second.name+" · "+it.second.startDate}){id->
                    a=id.ifEmpty{null};uuid=opts.find{it.first.activityId==id}?.first?.tripUuid;date=null;interval=null to null
                }
                knownLink?.takeIf{it.place.bookId==b && it.place.id!=p}?.let{item->
                    YLink(word("关联已保存的地点","保存済みの場所に関連付け")+" · "+item.fields.name,{p=item.place.id})
                }
                TravelChoice(word("关联地点","関連する場所"),p.orEmpty(),listOf("" to word("不指定","指定なし"))+
                    locations.map{it.place.id to listOf(it.fields.name,it.fields.address).filter{f->f.isNotBlank()}.joinToString(" · ")}){p=it.ifEmpty{null}}
                TravelChoice(word("用途","用途"),kind,listOf("DOCUMENT" to word("资料","資料"),"TICKET" to word("票据","チケット"),
                    "GUIDE" to word("攻略","ガイド"),"PHOTO" to word("照片","写真"),"DRAFT" to word("暂存","下書き"))){kind=it}
                YToggle(word("指定日期","日付を指定"),date!=null,{date=if(it)trip?.second?.startDate?:LocalDate.now(vm.repository.clock).toString() else null})
                date?.let{YDateFields(listOf(YDateField("file",word("日期","日付"),it,true)),owner,{owner=it},{_,d->date=d})}
            }else YText(target?.name.orEmpty()+" · "+trip?.second?.name.orEmpty()+" · "+word("替换旅行封面","旅のカバーを変更"))
            if(!cover)YButton(if(a==null)word("云端规划新旅行","新しい旅をクラウドで作成") else word("交给云端提取","クラウドで読み取る"),
                {cloud=true},Modifier.testTag("travel-extract"),enabled=target!=null&&(a==null||trip!=null))
            SheetDock(aboveKeyboard=true) {
                val action=when {
                    cover->word("更换封面","カバーを変更")
                    kind=="PHOTO"&&onlyImages&&trip!=null->word("保存到旅行相册","旅のアルバムに保存")
                    else->word("仅保存原件","原本のみ保存")+" · "+label
                }
                YActionRow {
                    YButton(word("取消","キャンセル"),stop,enabled=!busy)
                    YButton(action,{
                        val destination=listOfNotNull(target?.name,trip?.second?.name?:label,locations.find{it.place.id==p}?.fields?.name).joinToString(" · ")
                        vm.execute(onSuccess={
                            vm.inbox.dismiss(review)
                            vm.desktopNotice(book?.id?:b,"已保存到 $destination","$destination に保存しました",NoticeTone.SUCCESS)
                        }){vm.travel.adopt(input,selection)}
                    },Modifier.testTag("travel-accept"),primary=true,enabled=!busy&&target!=null&&(a==null||trip!=null)&&(p==null||locations.any{it.place.id==p}))
                }
            }
        }
}

@Composable internal fun FileSection(vm:AppViewModel,target:FileTarget,allowEdit:Boolean=true) {
    val assets by remember(target){vm.travel.places.assets(target.bookId,target.activityId)}.collectAsStateWithLifecycle(emptyList())
    var preview by remember{mutableStateOf<Asset?>(null)}
    var delete by remember{mutableStateOf<Asset?>(null)}
    var upload by remember{mutableStateOf<Incoming?>(null)}
    var trip by remember{mutableStateOf<Trip?>(null)}
    upload?.let{selected->TravelComposer(vm,target.bookId,trip,target,selected,back={upload=null}){upload=null}}
    if(allowEdit)ImportControls(vm,target)
    val aliases by remember(target.bookId){vm.travel.places.aliases(target.bookId)}.collectAsStateWithLifecycle(emptyList())
    assets.filter{asset->target.placeId==null||asset.placeId==target.placeId ||
        aliases.any{it.oldId==asset.placeId && it.canonicalId==target.placeId}}.forEach{asset->
        val label=asset.originalName.ifBlank{asset.text.orEmpty().take(72)}
        val kind=when(asset.kind) {
            "COVER"->word("封面","カバー")
            "GUIDE"->word("攻略","ガイド")
            "TICKET"->word("票据","チケット")
            "DRAFT"->word("暂存","下書き")
            "PHOTO"->word("照片","写真")
            else->word("资料","資料")
        }
        YListRow(label,Modifier.testTag("travel-asset"),note=listOfNotNull(kind,asset.date).joinToString(" · "),
            onClick={preview=asset},trailing=if(!allowEdit)null else {{YLink(word("移除","外す"),{delete=asset},danger=true)}},
            below=if(!allowEdit || asset.origin!="MATERIAL")null else {{
                YLink(word("用原件办理","原本を使って依頼"),{
                    vm.execute{
                        val blob=asset.fileId?.let{vm.repository.dao.file(target.bookId,it)}
                        trip=target.activityId?.let{vm.travel.dao.trip(target.bookId,it)}
                        upload=Incoming(newKey(),listOfNotNull(blob?.let{IncomingFile(asset.originalName,asset.mime,vm.repository.mediaFile(it),it.size,it.checksum)}),asset.text)
                    }
                })
            }})
    }
    preview?.let{asset->
        val file by produceState<FileBlobEntity?>(null,asset){value=asset.fileId?.let{vm.repository.dao.file(asset.bookId,it)}}
        val close={preview=null}
        if(asset.text!=null)YSheet(word("文字或链接","テキストまたはリンク"),close){
            androidx.compose.foundation.text.selection.SelectionContainer { YText(asset.text) }
            if(asset.text.startsWith("https://"))YText(word("链接需联网","リンクには通信が必要です"))
        }else file?.let{blob->
            if(asset.mime=="application/pdf")PdfPages(vm,blob,close)
            else if(asset.viewerAllowed())MediaPreview(vm.repository,blob.copy(originalName=asset.originalName,mime=asset.mime),close)
            else YSheet(asset.originalName,close){YText(word("原件未授权交给外部应用","ほかのアプリでの閲覧は許可されていません"))}
        }
    }
    delete?.let{asset->
        YSheet(word("移除原件？","原本を外しますか？"),{delete=null},danger=true){
            YText(asset.originalName.ifBlank{asset.text.orEmpty().take(160)},bold=true)
            YText(word("没有其他引用的副本将永久删除。","ほかに参照のないコピーは完全に削除されます。"))
            YButton(word("移除","外す"),{vm.execute({delete=null}){vm.travel.detach(asset)}},primary=true,danger=true)
            YButton(word("取消","キャンセル"),{delete=null})
        }
    }
}

@Composable private fun PdfPages(vm:AppViewModel,file:FileBlobEntity,close:()->Unit) {
    var page by rememberSaveable{mutableIntStateOf(0)}
    var count by remember{mutableIntStateOf(0)}
    var image by remember{mutableStateOf<Bitmap?>(null)}
    var failed by remember{mutableStateOf(false)}
    LaunchedEffect(file.id,page){
        image=null
        try {
            val result=withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(vm.repository.mediaFile(file),ParcelFileDescriptor.MODE_READ_ONLY).use{fd->
                    PdfRenderer(fd).use{pdf->
                        pdf.pageCount to pdf.openPage(page).use{p->
                            val scale=2200f/maxOf(p.width,p.height)
                            Bitmap.createBitmap((p.width*scale).toInt().coerceAtLeast(1),(p.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888).also{
                                it.eraseColor(android.graphics.Color.WHITE)
                                p.render(it,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
            }
            count=result.first;image=result.second
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
    }
    YSheet(file.originalName,close){
        if(failed)ActivityFieldError(word("原件缺失、损坏或已加密","原本が見つからないか、破損・暗号化されています"))
        image?.let{Image(it.asImageBitmap(),"PDF · ${page+1}/$count",Modifier.fillMaxWidth().aspectRatio(it.width.toFloat()/it.height))}
        if(count>1)YActionRow {
            YButton(word("上一页","前へ"),{page--},enabled=page>0)
            YText("${page+1} / $count")
            YButton(word("下一页","次へ"),{page++},enabled=page+1<count)
        }
    }
}

@Composable internal fun IncomingRow(f:IncomingFile) {
    val context=LocalContext.current
    val image=f.mime.startsWith("image/")
    val type=when {
        image->word("图片","画像")
        f.mime=="application/pdf"->"PDF"
        f.mime.startsWith("text/")->word("文本","テキスト")
        else->f.name.substringAfterLast('.',word("文件","ファイル")).uppercase()
    }
    val preview by produceState<Bitmap?>(null,f) {
        if(image)value=withContext(Dispatchers.IO) {
            try {
                android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(f.path)){decoder,info,_->
                    decoder.setTargetSampleSize((maxOf(info.size.width,info.size.height)/200).coerceAtLeast(1))
                }
            } catch(_:java.io.IOException){null}
        }
    }
    YListRow(f.name,note=type+" · "+android.text.format.Formatter.formatShortFileSize(context,f.size),
        arrow=false,leading=if(image)({preview?.let{Image(it.asImageBitmap(),null,Modifier.size(54.dp))}})else null)
}

/** A trusted saved link or explicit ID is sufficient to suggest an existing branch.
 * Never expand a redirect, interpret a map centre or extract a name from arbitrary shared text. */
internal suspend fun TravelRepository.knownMapLink(book:String,url:String,locations:List<PlaceItem>):PlaceItem? {
    val uri=facility(url,false)?:facility(url,true)?:return null
    val provided=if(uri.host in setOf("www.google.com","www.google.co.jp","maps.google.com"))
        uri.getQueryParameter("query_place_id") else null
    val match=provided?.let{places.byGoogle(book,it)}?.takeIf{it.delisted==null}?.placeId
    val saved=places.knownLinks(book,url).map{it.revisionId}.toSet()
    val candidates=locations.filter{v->v.place.bookId==book && (v.place.id==match || v.fields.mapUri==url ||
        v.place.currentRevisionId in saved)}
    return candidates.singleOrNull()
}

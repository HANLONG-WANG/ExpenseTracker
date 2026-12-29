package com.yohaku.expensetracker.ui.features.travel

import android.content.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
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
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.*

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.semantics.*
import com.yohaku.expensetracker.data.travel.share.*
import com.yohaku.expensetracker.platform.TravelPrint

@Composable internal fun PlanUi.ProductEditor(seed:String){
    val context=LocalContext.current
    val ja=LocalLanguage.current=="ja"
    val theme=LocalYohaku.current.id
    val name=s.activities.single{it.id==t.activityId}.name
    val busy by vm.busy.collectAsStateWithLifecycle()
    var proof by remember{mutableStateOf<Product?>(null)}
    var preset by remember{mutableStateOf(seed)}
    val site=preset.takeIf{it.startsWith("site:")}?.substringAfter(':')
    // Resolve membership through the root, but never substitute its current revision.
    val siteRevision=site?.let{place(it)?.place?.currentRevisionId}
    val first=remember(t,preset,aliases,siteRevision){
        val day=preset.takeIf{it.startsWith("day:")}?.substringAfter(':')
        val photo=preset.takeIf{it.startsWith("photo:")}?.substringAfter(':')
        val root=s.placeRoot(site)
        val items=p.nodes.filter{!it.system && (root==null || s.placeRoot(it.place)==root)}
        val orders=p.orders.filter{root==null || s.placeRoot(it.place)==root}
        val days=if(day!=null)setOf(day)else if(site!=null)
            (items.map{it.date}+orders.mapNotNull{it.date}).toSet().ifEmpty{setOf(date)}
            else p.days.map{it.date}.toSet()
        val steps=when{
            photo!=null->listOf(Chapter.PHOTO)
            site!=null->listOf(Chapter.PLACE,Chapter.MAP)
            preset=="guide"->listOf(Chapter.COVER,Chapter.CITY,Chapter.TIMES,Chapter.ROUTE,Chapter.RIDE,Chapter.STAY,Chapter.SKY)
            preset=="review"->listOf(Chapter.COVER,Chapter.CITY,Chapter.STAMPS,Chapter.VISITS,Chapter.PHOTO)
            else->listOf(Chapter.COVER,Chapter.CITY,Chapter.TIMES,Chapter.ROUTE,Chapter.RIDE,Chapter.STAY)
        }
        PublicationChoice(theme,ja,days,items.map{it.id}.toSet(),orders.map{it.id}.toSet(),
            steps,TripScope(assets=setOfNotNull(photo)),basis=t.budgetBasis,title=name,
            placeRevision=siteRevision?.takeIf{items.isEmpty() && orders.isEmpty()})
    }
    var c by remember(first){mutableStateOf(first)}
    val result=proof
    if(result!=null){
        ProductPreview(vm,result,c.purpose){proof=null}
        return
    }
    var confirm by remember(c){mutableStateOf<CoverNames?>(null)}
    fun preview(names:CoverNames?=null,risk:Boolean=false){
        val request=c
        vm.execute{
            try{proof=vm.travel.publishLocal(context,t,request,TravelCopies(context.cacheDir).preview(t),names,risk);confirm=null}
            catch(e:CoverReview){confirm=e.request}
        }
    }
    confirm?.let{check->
        var included by remember(check){mutableStateOf(emptySet<String>())}
        var risk by remember(check){mutableStateOf(false)}
        YSheet(word("核对封面地名","表紙の場所名を確認"),{confirm=null}){
            YText(check.title,18,bold=true)
            check.names.entries.forEachIndexed{i,(name,credits)->
                if(credits.isNotEmpty())YText(credits.joinToString(" · "),13)
                YToggle(word("保留「$name」","「$name」を含める"),name in included,
                    {included=included.toggle(name,it)},Modifier.testTag("cover-name-$i"))
            }
            if(check.google)GoogleTextRisk(risk){risk=it}
            YLink(word("返回编辑标题","タイトルを編集"),{confirm=null})
            YButton(word("生成预览","プレビューを作成"),{preview(check,risk)},Modifier.testTag("cover-accept"),primary=true,
                enabled=!busy&&included.containsAll(check.names.keys)&&(!check.google||risk))
        }
    }
    val allowed=p.allowedAssets(c,assets,t.activityId)
    fun update(next:PublicationChoice){
        val images=p.allowedAssets(next,assets,t.activityId).map{it.id}.toSet()
        c=next.copy(scope=next.scope.copy(assets=next.scope.assets.intersect(images)),cover=next.cover?.takeIf{it in images})
    }
    val revisions by produceState<List<PlaceRevision>>(emptyList(),t){value=vm.travel.locations(t,listOf(p),true)}
    TravelDraft(travelText(R.string.travel_product),c!=first,busy,close){
        TravelChoice(word("用途","用途"),preset,listOf("group" to word("同行人行程单","同行者用の日程表"),"guide" to word("个人手册","旅のしおり"),
            "review" to word("旅行回顾","旅の振り返り"))+if(':' in seed)listOf(seed to word("当前选择","選択中の内容"))else emptyList()){preset=it}
        TravelChoice(word("格式","形式"),c.purpose.name,listOf("PDF" to "PDF","IMAGE" to word("分页图片","ページ画像"),"PUBLIC" to word("只读网页","閲覧用ページ"))){
            update(c.copy(purpose=Use.valueOf(it),scope=c.scope.copy(risk=false,originalsConfirmed=false)))
        }
        TravelSection("01",word("版式","レイアウト"))
        val names=listOf(word("杂志","雑誌"),word("手账","手帳"),word("小物","小物"))
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf("magazine","journal","objects").forEachIndexed{i,k->
                YActionChip(names[i],k==c.template,{update(c.copy(template=k))},Modifier.testTag("layout-$k"))
            }
        }
        if(Chapter.COVER in c.steps)YField(word("封面标题","表紙タイトル"),c.title,{update(c.copy(title=it))},inputTag="product-title")
        TravelSection("02",word("日期与项目","日付・予定"))
        Fold(word("行程","日程"),c.days.size){
            for(d in p.days){
                YToggle(label(d.date),d.date in c.days,{update(c.copy(days=c.days.toggle(d.date,it)))})
                if(d.date in c.days)for(n in p.stops(d.date).filterNot{it.system}){
                    YToggle(n.title,n.id in c.items,{update(c.copy(items=c.items.toggle(n.id,it)))})
                }
            }
        }
        if(p.orders.isNotEmpty())Fold(word("订单","予約"),c.orders.size){
            p.orders.filter{it.state!="CANCELLED"}.forEach{o->YToggle(o.title,o.id in c.orders,{update(c.copy(orders=c.orders.toggle(o.id,it)))})}
        }
        val used=p.publicationRevisions(c)
        PlaceScope(vm.travel,revisions.filter{it.id in used},c.scope,c.purpose){update(c.copy(scope=it))}
        AssetScope(allowed,c.scope){selection->
            val selected=allowed.filter{it.id in selection.assets}
            val extra=selected.map{if(it.kind=="PHOTO"||it.kind=="COVER"||it.activityId==null)Chapter.PHOTO else Chapter.PROOF}
            update(c.copy(scope=selection,steps=(c.steps+extra).distinct()))
        }
        val photos=allowed.filter{it.id in c.scope.assets&&it.mime.startsWith("image/")}
        if(photos.isNotEmpty())TravelChoice(word("封面照片","表紙の写真"),c.cover.orEmpty(),
            listOf("" to word("主题插画","イラスト"))+photos.map{it.id to it.originalName}){update(c.copy(cover=it.ifBlank{null}))}
        if(photos.size>1)Fold(word("照片顺序","写真の順序"),photos.size){
            val order=(c.mediaOrder.filter{it in c.scope.assets}+c.scope.assets).distinct()
            for((i,id) in order.withIndex()){
                val title=allowed.find{it.id==id}?.originalName?:continue
                Row(verticalAlignment=Alignment.CenterVertically){
                    YText(title,modifier=Modifier.weight(1f))
                    fun move(by:Int){
                        val sorted=order.toMutableList().apply{removeAt(i);add(i+by,id)}
                        update(c.copy(mediaOrder=sorted))
                    }
                    if(i>0)YIconButton("up",word("上移","上へ")+title,{move(-1)})
                    if(i<order.lastIndex)YIconButton("down",word("下移","下へ")+title,{move(1)})
                }
            }
        }
        TravelSection("03",word("章节与顺序","章と順序"))
        TravelGroup{
            for(chapter in c.steps+(Chapter.entries-c.steps.toSet())){
                val i=c.steps.indexOf(chapter)
                val title=word(chapter.zh,chapter.ja)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.weight(1f)){YToggle(title,i>=0,{update(c.copy(steps=if(it)c.steps+chapter else c.steps-chapter))})}
                    fun move(by:Int){update(c.copy(steps=c.steps.toMutableList().apply{removeAt(i);add(i+by,chapter)}))}
                    if(i>0)YIconButton("up",word("上移","上へ")+title,{move(-1)})
                    if(i>=0&&i<c.steps.lastIndex)YIconButton("down",word("下移","下へ")+title,{move(1)})
                }
                if(chapter==Chapter.RIDE&&i>=0)YToggle(word("显示票价","運賃を表示"),c.fares,{update(c.copy(fares=it))})
                if(chapter==Chapter.STAY&&i>=0)YToggle(word("房型","部屋タイプ"),c.rooms,{update(c.copy(rooms=it))})
                if(chapter==Chapter.COST&&i>=0){
                    TravelChoice(word("口径","集計方法"),c.basis,listOf("MINE" to word("我承担","自分の負担"),"GROUP" to word("全团","全員"),"PAID" to word("我实付","自分の支払い"))){update(c.copy(basis=it))}
                    YToggle(word("按日明细","日別明細"),c.detail,{update(c.copy(detail=it))})
                }
                if(chapter==Chapter.NOTES&&i>=0){
                    val notes=p.days.filter{it.date in c.days}.map{it.date to it.note}+
                        p.chosenStops(c).map{it.id to it.note}+p.chosenOrders(c).map{it.id to it.note}
                    for((id,text) in notes)if(text.isNotBlank())YToggle(text,id in c.scope.notes,{
                        update(c.copy(scope=c.scope.copy(notes=c.scope.notes.toggle(id,it))))})
                }
                if(chapter==Chapter.REFERENCE&&i>=0){
                    for(o in p.chosenOrders(c))if(o.reference.isNotBlank())YToggle(o.title+" · "+o.reference,o.id in c.scope.references,{
                        update(c.copy(scope=c.scope.copy(references=c.scope.references.toggle(o.id,it))))})
                }
                if(chapter==Chapter.CHECK&&i>=0)state.prep.items.forEach{item->YToggle(item.title,item.id in c.checks,{update(c.copy(checks=c.checks.toggle(item.id,it)))})}
            }
        }
        SheetDock{YButton(word("分页预览","ページを確認"),{
            preview()
        },Modifier.testTag("product-preview"),primary=true,enabled=!busy&&c.days.isNotEmpty()&&c.steps.isNotEmpty()&&(c.scope.assets.isEmpty()||c.scope.originalsConfirmed))}
    }
}

@Composable private fun ProductPreview(vm:AppViewModel,product:Product,purpose:Use,close:()->Unit){
    val context=LocalContext.current
    var page by remember{mutableIntStateOf(0)}
    var continuous by remember{mutableStateOf(false)}
    var release by remember{mutableStateOf(false)}
    val zh=word("连续","連続")
    val one=word("单页","単頁")
    val files=product.images
    TravelPage(word("分页预览","ページ確認"),close,action={
        if(purpose!=Use.PUBLIC)YIconButton(if(continuous)"file" else "list",if(continuous)one else zh,{continuous=!continuous},Modifier.testTag("product-continuous"))
    }){
        if(!continuous&&purpose!=Use.PUBLIC)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
            val previous=word("上一页","前のページ")
            val next=word("下一页","次のページ")
            YButton("‹",{page--},Modifier.semantics{contentDescription=previous},enabled=page>0)
            YText("${page+1} / ${files.size}",number=true)
            YButton("›",{page++},Modifier.testTag("product-next").semantics{contentDescription=next},enabled=page<files.lastIndex)
        }
        @Composable fun showImage(file:File){key(file){
            val image by produceState<android.graphics.Bitmap?>(null,file){value=withContext(Dispatchers.IO){
                BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=if(continuous)4 else 2})}}
            val label=word("第 ${files.indexOf(file)+1} 页","${files.indexOf(file)+1} ページ")
            image?.let{Image(it.asImageBitmap(),label,Modifier.fillMaxWidth().aspectRatio(595f/842f))}?:YProgress()
        }}
        if(product.risks.isNotEmpty())YText(product.risks.joinToString(" · "),13)
        if(purpose==Use.PUBLIC)FrozenPreview(product.frozen)
        else if(continuous)LazyColumn(Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp-180).coerceAtLeast(280).dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)){items(files){file->showImage(file)}}
        else{
            var magnified by remember{mutableStateOf(false)}
            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
                Box(Modifier.width(((LocalConfiguration.current.screenWidthDp-48)*(if(magnified)2 else 1)).dp)){showImage(files[page])}
            }
            YLink(if(magnified)word("适合屏幕","画面に合わせる")else word("放大阅读","拡大して読む"),{magnified=!magnified})
        }
        SheetDock{YButton(word("保存与分享","保存と共有"),{release=true},Modifier.testTag("product-release"),primary=true)}
    }
    if(release)YSheet(word("确认导出","書き出しの確認"),{release=false}){
        if(product.risks.isNotEmpty())YText(product.risks.joinToString(" · "))
        YText(word("发出的文件无法远程收回。","渡したファイルは後から回収できません。"))
        if(purpose==Use.PUBLIC){
            YText(word("尚无已核实安全且免费的托管。无法发布公开链接。","安全で無料のホスティングを未確認のため公開リンクは発行できません。"))
            YText("HTML · "+product.frozen.manifest.files.sumOf{it.bytes}+" B")
            SaveProduct(vm,product.frozen.zip,"application/zip",word("保存只读网页包","閲覧用ページを保存"))
        }else{
            val pdf=purpose==Use.PDF
            val mime=if(pdf)"application/pdf" else "image/jpeg"
            val selected=if(pdf)listOf(product.pdf)else files
            SaveProduct(vm,if(pdf)product.pdf else files[page],mime,if(pdf)word("保存 PDF","PDF を保存")else word("保存第 ${page+1} 页","${page+1}ページを保存"))
            if(!pdf&&files.size>1){
                val tree=rememberLauncherForActivityResult(OpenDocumentTree()){uri->if(uri!=null)vm.execute{
                    val r=context.contentResolver
                    val root=android.provider.DocumentsContract.buildDocumentUriUsingTree(uri,android.provider.DocumentsContract.getTreeDocumentId(uri))
                    for(f in files){
                        val target=requireNotNull(android.provider.DocumentsContract.createDocument(r,root,mime,f.name))
                        requireNotNull(r.openOutputStream(target)).use{out->f.inputStream().use{it.copyTo(out)}}
                    }
                }}
                YButton(word("全部保存到文件夹","全ページをフォルダに保存"),{tree.launch(null)})
            }
            YButton(word("系统分享","共有"),{
                lateinit var intent:Intent
                vm.execute({context.startActivity(Intent.createChooser(intent,null))}){
                    val copies=TravelCopies(context.cacheDir).handoff(selected)
                    val uris=ArrayList(copies.map{FileProvider.getUriForFile(context,context.packageName+".files",it)})
                    intent=Intent(if(uris.size==1)Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply{
                        type=mime
                        if(uris.size==1)putExtra(Intent.EXTRA_STREAM,uris.single())else putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
            })
            if(pdf)YButton(word("打印","印刷"),{
                lateinit var adapter:TravelPrint
                vm.execute({
                    context.getSystemService(android.print.PrintManager::class.java).print("Yohaku",adapter,
                        android.print.PrintAttributes.Builder().setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4).build())
                }){
                    val copies=TravelCopies(context.cacheDir).handoff(listOf(product.pdf)+product.images)
                    adapter=TravelPrint(product.copy(pdf=copies.first(),images=copies.drop(1)))
                }
            })
        }
    }
}

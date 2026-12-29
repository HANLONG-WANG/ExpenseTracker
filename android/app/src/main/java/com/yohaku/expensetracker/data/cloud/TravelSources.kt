package com.yohaku.expensetracker.data.cloud

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.room.withTransaction
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import java.io.File
import java.time.*

data class SourcePage(val input:IncomingFile,val index:Int?=null,val crop:List<Int> = listOf(0,0,1000,1000),val purpose:String="")
private fun IncomingFile.renderer()=PdfRenderer(ParcelFileDescriptor.open(path,ParcelFileDescriptor.MODE_READ_ONLY))
fun IncomingFile.pages():List<SourcePage> = when{
    mime=="application/pdf"->renderer().use{pdf->List(pdf.pageCount){SourcePage(this,it+1)}}
    mime.startsWith("image/")->listOf(SourcePage(this,1))
    else->listOf(SourcePage(this))
}
private fun SourcePage.tiles():List<SourcePage>{
    if(!input.mime.startsWith("image/"))return listOf(this)
    val info=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    BitmapFactory.decodeFile(input.path.path,info)
    val height=info.outHeight
    if(height<=3200)return listOf(this)
    val span=(3200000/height).coerceAtLeast(1)
    val overlap=span/20
    return buildList{
        var top=crop[1]
        while(top<crop[3]){
            val end=minOf(crop[3],top+span)
            add(copy(crop=listOf(crop[0],top,crop[2],end)))
            if(end==crop[3])break
            top=end-overlap
        }
    }
}

fun SourcePage.bitmap(max:Int):Bitmap{
    require(index!=null)
    val (left,top,right,bottom)=crop
    require(left in 0 until right&&top in 0 until bottom&&right<=1000&&bottom<=1000)
    fun region(w:Int,h:Int)=Rect((left*w+999)/1000,(top*h+999)/1000,right*w/1000,bottom*h/1000).also{
        require(!it.isEmpty){"选区过小，请扩大范围 / 選択範囲を広げてください · P$index"}
    }
    if(input.mime=="application/pdf")return input.renderer().use{pdf->pdf.openPage(index-1).use{page->
        val area=region(page.width,page.height)
        val scale=max.toFloat()/maxOf(area.width(),area.height())
        val matrix=Matrix().apply{setTranslate(-area.left.toFloat(),-area.top.toFloat());postScale(scale,scale)}
        Bitmap.createBitmap((area.width()*scale).toInt(),(area.height()*scale).toInt(),Bitmap.Config.ARGB_8888).apply{
            eraseColor(Color.WHITE)
            page.render(this,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }}
    val pixels=ImageDecoder.decodeBitmap(ImageDecoder.createSource(input.path)){decoder,info,_->
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.crop=region(info.size.width,info.size.height)
    }
    val scale=minOf(1f,max.toFloat()/maxOf(pixels.width,pixels.height))
    val clean=Bitmap.createBitmap((pixels.width*scale).toInt().coerceAtLeast(1),(pixels.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
    Canvas(clean).apply{
        drawColor(Color.WHITE)
        drawBitmap(pixels,null,Rect(0,0,width,height),Paint(Paint.FILTER_BITMAP_FLAG))
    }
    pixels.recycle()
    return clean
}

internal fun source(file:File,name:String,mime:String,role:String="SOURCE",page:SourcePage?=null,i:Int=0):TravelSource{
    require(file.length() in 1 until CLOUD_FILE_LIMIT&&validCloudName(name))
    return TravelSource(file,SourceDescriptor(newKey(),name,mime,file.length(),sha256(file),role,page?.index,
        page?.crop.orEmpty(),i,page?.purpose.orEmpty()))
}
fun preparePages(pages:List<SourcePage>,dir:File):List<TravelSource>{
    val originals=pages.map{it.input}.distinct().associateWith{input->
        require(input.size==input.path.length()&&input.checksum==sha256(input.path))
        newKey()
    }
    val tiles=pages.flatMap{it.tiles()}
    require(tiles.size<=196){"选区切分后超过 196 页，请分批办理 / 分割後は196ページ以内で依頼してください"}
    return tiles.mapIndexed{i,page->
        val input=page.input
        val key=newKey()
        val prepared=if(page.index!=null){
            val file=File(dir,"$key.png")
            val bitmap=page.bitmap(3200)
            try{file.outputStream().buffered().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{bitmap.recycle()}
            source(file,"$key.png","image/png",page=page,i=i)
        }else{
            require(!input.name.endsWith(".yohaku",true)&&!input.name.endsWith(".yohaku-trip",true)&&input.mime!=TripArchive.MIME)
            val ext=input.name.substringAfterLast('.', "bin").takeIf{it.matches(Regex("[A-Za-z0-9]{1,8}"))}?:"bin"
            source(input.path,"$key.$ext",input.mime,page=page,i=i)
        }
        prepared.copy(meta=prepared.meta.copy(containerUid=originals.getValue(input)))
    }
}

data class TravelRequest(val book:String,val target:Trip?,val title:String,val request:String,val goal:String,
    val mode:String,val language:String,val dates:Set<String> = emptySet(),val stops:Set<String> = emptySet(),
    val events:Set<String> = emptySet(),val from:String?=null,val to:String?=null,val scope:TripScope=TripScope(),
    val supplement:String?=null,val authorized:Set<String> = emptySet(),val orders:Set<String> = emptySet(),
    // Read-only references, independent of the writable node/order selection.
    val placeVersions:Set<String> = emptySet())

internal fun Order.cloudVersions()=listOfNotNull(revision)+segments.flatMap{listOfNotNull(it.originRev,it.destinationRev)}

internal suspend fun TravelRepository.libraryVersions(b:String,includeArchived:Boolean=true):List<PlaceRevision> =
    places.currentLibrary(b).first().filter{includeArchived||it.place.state!="ARCHIVED"}.map{it.place.currentRevisionId}.chunked(400).flatMap{places.pinned(b,it)}

private val staleScope="选择的项目或地点版本已变化，请重新核对 / 選んだ項目や場所の版が変わりました。再確認してください"

// A narrower date choice wins over retained checkmarks. Unknown IDs still fail revalidation.
private fun TravelRequest.selectedNodes(plan:Itinerary):List<Stop>{
    val matched=plan.nodes.filter{it.id in stops}
    require(matched.size==stops.size){staleScope}
    return matched.filter{it.date in dates&&(!it.system||goal=="ROUTE")}
}

private fun List<PlaceRevision>.masked(scope:TripScope,ids:Set<String>)=scope.copy(
    fields=scope.fields.filterKeys{it in ids}+filterNot{it.id in ids}.associate{it.id to emptySet<String>()})

private fun SharedPlaces.requireSelected(ids:Set<String>){
    require(ids.all{!fields[it].isNullOrEmpty()}){
        "请为选中的地点勾选可提供的字段，或移除该地点 / 選択した場所の共有項目を選ぶか、場所を外してください"}
}

suspend fun TravelRepository.outbound(context:Context,r:TravelRequest,files:List<TravelSource>,dir:File):TravelUpload{
    if(r.supplement==null)require(r.title.isNotBlank()&&r.request.isNotBlank()&&r.mode in setOf("PLAN","ANSWER","PACKAGE"))
    require(files.all{it.meta.role=="SOURCE"&&!it.meta.placeOnly})
    val b=r.book
    val t=r.target
    val inputs=files.toMutableList()
    val id=newKey()
    val mentions=linkedMapOf<Triple<String,Int,String>,TravelMention>()
    fun collect(source:String,index:Int=0):NameReview={name,excerpt,credits->
        mentions.putIfAbsent(Triple(source,index,name),TravelMention(source,name,excerpt,index,credits))
    }
    fun attachCredits(){
        val body=mentions.values.attributions()
        if(body.isEmpty())return
        // A normal sealed source works for both initial inputs and supplements. Only
        // literal names and their credits leave the phone, never the local review state.
        val f=File(dir,"credits-$id.txt").apply{writeText(body)}
        val credit=source(f,f.name,"text/plain",i=inputs.size)
        inputs+=credit.copy(meta=credit.meta.copy(purpose=PLACE_CREDITS))
    }
    fun inspectFiles(view:SharedPlaces){
        files.forEachIndexed{i,file->if(file.meta.mime.startsWith("text/")){
            val label=if(r.language=="ja")"資料 ${i+1}" else "资料 ${i+1}"
            view.checkText(file.file,label,collect("file",i+1))
        }}
    }
    if(r.supplement!=null)return db.withTransaction{
        val prior=exchange.latest(r.supplement)
        val auth=prior?.auth()
        require(auth==null||auth.context.book_id==b){"请重选原办理任务 / 元の依頼を選び直してください"}
        val original=auth?.context?.trip
        val current=if(auth==null)t else original?.let{target->
            requireNotNull(dao.trip(b,target.activityId)?.takeIf{it.tripUuid==target.tripUuid}){
                "原旅行已清理，请重新办理 / 元の旅が削除されました。再依頼してください"}
        }
        if(current!=null){
            val grants=auth?.packageScope?:TripScope(fields=original?.fields.orEmpty().groupBy{it.version}
                .mapValues{(_,rows)->rows.map{it.path}.toSet()},risk=original?.fields.orEmpty().any{it.origin=="GOOGLE_PLACES"})
            val existing=locations(current,listOfNotNull(readWork(current),auth?.baseline?.plan))
            // A favourite may have a newer version than the one this job was given.
            val missing=grants.fields.keys-existing.map{it.id}.toSet()
            val revisions=existing+missing.chunked(400).flatMap{places.pinned(b,it)}
            // A previous selection is not permission to send contact or location data again in new text.
            val limits=revisions.associate{it.id to (grants.fields[it.id].orEmpty()-setOf("phone","coordinates","address"))}
            inspectFiles(sharing(revisions,grants.copy(fields=limits),Use.CLOUD,priorGrants=true))
        }
        if(current==null&&auth?.context?.goal=="LIBRARY"){
            val pinned=auth.libraryFields.map{it.version}.distinct().chunked(400).flatMap{places.pinned(b,it)}
            val revisions=(libraryVersions(b)+pinned).distinctBy{it.id}
            val paths=auth.libraryFields.groupBy{it.version}.mapValues{(_,rows)->rows.map{it.path}.toSet()-setOf("phone","coordinates","address")}
            val scope=TripScope(fields=paths,risk=auth.libraryFields.any{it.origin=="GOOGLE_PLACES"})
            inspectFiles(sharing(revisions,revisions.masked(scope,paths.keys),Use.CLOUD,priorGrants=true))
        }
        // Only the new files and their descriptor are transmitted. Keep an independent id for
        // this offline draft, bound to the exact submission from which it obtained its grants.
        val base=auth?.context?:TravelContext(book_id=b,bookCurrency=ledger.dao.book(b)!!.currency,
            asOfDate=LocalDate.now(ledger.clock).toString(),zoneId=ledger.clock.zone.id,language=r.language,
            submissionId=id,mode=r.mode,goal=r.goal,requestHash="",allowedActions=emptyList(),catalogDigest="",
            generated=emptyMap(),sources=emptyList())
        attachCredits()
        val draft=base.copy(submissionId=id,sources=inputs.map{it.meta},generated=emptyMap())
        TravelUpload(draft.copy(contextDigest=draft.digestValue()),r.title,"",null,inputs,r.supplement,mentions.values.toList(),prior?.submissionId)
    }
    fun generated(name:String,bytes:ByteArray):TravelSource{
        val f=File(dir,name).apply{writeBytes(bytes)}
        return source(f,name,if(name.endsWith(".md"))"text/markdown" else "application/json","GENERATED")
    }
    val archive=if(r.mode=="PACKAGE"){
        val file=File(dir,"journey.yohaku-trip")
        val allowed=r.placeVersions.let{explicit->
            val plan=readWork(requireNotNull(t))
            explicit+r.selectedNodes(plan).mapNotNull{it.revision}+
                plan.orders.filter{it.id in r.orders}.flatMap{it.cloudVersions()}
        }
        val original=writeProjectedTrip(requireNotNull(t),r.scope,file,Use.CLOUD,false,collect("package"),allowed)
        inputs+=source(file,file.name,TripArchive.MIME,"TRIP")
        original
    }else null
    return db.withTransaction{
        val s=ledger.snapshot(ledger.dao.book(b)!!).first()
        val title=r.title.trim()
        val request=r.request
        var baseline:TravelWork?=null
        if(t==null&&r.goal=="LIBRARY"){
            val revisions=withPinned(b,libraryVersions(b,false),r.placeVersions)
            val view=sharing(revisions,revisions.masked(r.scope,r.placeVersions),Use.CLOUD)
            view.requireSelected(r.placeVersions)
            inspectFiles(view)
            view.reviewInput(title,collect("title"))
            view.reviewInput(request,collect("request"))
            if(r.placeVersions.isNotEmpty()){
                // No invented travel identity for a personal-library task. Use a sealed read-only source.
                val f=File(dir,"places-$id.json").apply{writeBytes(wire(view.fields.values.flatten()))}
                val item=source(f,f.name,"application/json",i=inputs.size)
                inputs+=item.copy(meta=item.meta.copy(purpose=PLACE_SELECTION))
            }
        }else if(t==null)require(r.placeVersions.isEmpty()){staleScope}
        val target=t?.let{
            require(it.bookId==b&&dao.trip(b,it.activityId)==it&&(it.enabled||r.goal=="trip.setEnabled"))
            val p=readWork(it)
            val dates=r.dates
            require(dates.all{d->p.days.any{day->day.date==d}})
            val nodes=r.selectedNodes(p)
            val orders=p.orders.filter{o->o.id in r.orders&&o.state!="CANCELLED"}
            require(orders.size==r.orders.size){"订单已变化，请重新选择 / 予約を選び直してください"}
            val used=nodes.mapNotNull{n->n.revision}.toSet()+orders.flatMap{order->order.cloudVersions()}+r.placeVersions
            val revisions=withPinned(b,locations(it,listOf(p)),r.placeVersions)
            require(revisions.map{rev->rev.id}.containsAll(used)){staleScope}
            val limit=archive?.manifest?.scope?.let{sentScope->revisions.masked(sentScope,sentScope.fields.keys)}?:revisions.masked(r.scope,used)
            val view=sharing(revisions,limit,Use.CLOUD,collect("context"))
            view.requireSelected(r.placeVersions)
            inspectFiles(view)
            view.reviewInput(title,collect("title"))
            view.reviewInput(request,collect("request"))
            // A name in the package or in reviewed text is not a grant to edit another stop.
            val fields=view.fields.filterKeys{it in used}.values.flatten()
            val accounts=db.accountsFor(it)
            val protected=p.costs.filter(accounts::locked).map{cost->cost.target}.toSet()
            val linked=p.moves.filter{m->m.id in protected||m.order!=null}.flatMap{m->listOf(m.from,m.to)}.toSet()
            val sent=archive?.work?.nodes?.associate{n->n.id to n.title}.orEmpty()
            val selected=nodes.map{n->
                val name=sent[n.id]?:view.title(n.title,n.revision,"#"+n.id.take(6))
                TravelNode(n.id,n.date,name,n.time,n.minutes,n.system||p.locked(n)||n.fixed||n.id in protected||n.id in linked||n.order!=null)
            }
            if(r.goal=="ROUTE")require(nodes.size==2&&nodes[0].id==r.from&&nodes[1].id==r.to&&nodes[0] to nodes[1] in p.stops(nodes[0].date).pairs())
            // Only a private local value. It is never written to the context attachment.
            baseline=TravelWork(p,dao.preparation(b,t.activityId)?.read()?:Preparation())
            TravelTarget(it.tripUuid,it.activityId,archive?.header?.name?:view.checked(s.activities.single{a->a.id==it.activityId}.name),it.reviewedStart,
                it.reviewedEnd,it.defaultZone,it.planRev,dates.sorted(),selected,r.from,r.to,fields,selected.filter{n->n.locked}.map{n->n.uid},
                if(r.goal in TravelRegistry.individual)selectedFacts(it,r.goal,r.authorized,r.events,view)else null,it.enabled,
                orders.map{o->TravelOrder(o.id,view.title(o.title,o.revision,"#"+o.id.take(6)),o.date,o.confirmed||o.id in protected)})
        }
        // A request containing only references never grants edits to the existing itinerary.
        val catalogueGoal=if(r.goal=="PLAN"&&t!=null&&r.placeVersions.isNotEmpty()&&r.dates.isEmpty())"PLACE" else r.goal
        val actions=TravelRegistry.allowed(catalogueGoal,r.mode,t==null).filterNot{it=="booking.attach"&&r.orders.isEmpty()}
        val registry=TravelRegistry(actions)
        val instructions="yohaku-command-protocol-v1.md"
        val attachments=mutableListOf(generated(instructions,context.assets.open(instructions).use{it.readBytes()}),
            generated("yohaku-capabilities-v1.json",wire(registry.export())),
            generated("yohaku-command-plan-v1.schema.json",wire(registry.schema())))
        if(r.events.isNotEmpty()){
            require(t!=null)
            val events=s.activityExpenses(t.activityId).filter{it.id in r.events}
            require(events.size==r.events.size)
            attachments+=generated("yohaku-travel-records-v1.json",wire(TravelRecords(records=events.map{
                TravelRecord(it.id,it.date,it.currency,it.amountMinor,it.revision.toLong())
            })))
        }
        attachCredits()
        val ctx=TravelContext(book_id=b,bookCurrency=s.book.currency,asOfDate=LocalDate.now(ledger.clock).toString(),
            zoneId=t?.defaultZone?:ledger.clock.zone.id,language=r.language,submissionId=id,mode=r.mode,goal=r.goal,
            requestHash=digest(encoded(listOf(title,request))),allowedActions=actions,catalogDigest=registry.catalogDigest,
            sources=inputs.map{it.meta},generated=attachments.associate{it.meta.name to it.meta.sha256},trip=target,baseRootHash=archive?.manifest?.rootHash)
        val body=ctx.copy(contextDigest=ctx.digestValue())
        attachments+=generated("yohaku-travel-context-v1.json",wire(body))
        TravelUpload(body,title,request,baseline,attachments+inputs,mentions=mentions.values.toList(),
            packageScope=archive?.manifest?.scope?.let{TripScope(fields=it.fields,risk=it.risk)})
    }
}

@kotlinx.serialization.Serializable
private data class LocalRequest(val context:TravelContext,val title:String,val request:String,val baseline:TravelWork?,
    val files:List<SourceDescriptor>,val supplement:String?,val mentions:List<TravelMention> = emptyList(),
    val priorSubmission:String?=null,val packageScope:TripScope?=null)
class TravelDrafts(context:Context,book:String){
    private val root=File(context.filesDir,"travel-drafts/"+com.yohaku.expensetracker.data.command.sha256(book))
    fun save(upload:TravelUpload){
        val dir=File(root,upload.context.submissionId)
        require(dir.mkdirs())
        try{
            upload.files.forEachIndexed{i,source->
                val file=source.file.copyTo(File(dir,i.toString()))
                require(sha256(file)==source.meta.sha256)
            }
            val record=LocalRequest(upload.context,upload.title,upload.request,upload.baseline,upload.files.map{it.meta},upload.supplement,upload.mentions,upload.priorSubmission,upload.packageScope)
            File(dir,"pending").apply{writeBytes(wire(record));check(renameTo(File(dir,"request.json")))}
        }catch(e:Throwable){dir.deleteRecursively();throw e}
    }
    fun entries()=root.listFiles().orEmpty().filter{File(it,"request.json").exists()}.associate{dir->
        dir.name to runCatching{
            val row=commandJson.decodeFromString<LocalRequest>(File(dir,"request.json").readText())
            require(row.context.submissionId==dir.name&&row.context.contextDigest==row.context.digestValue())
            val files=row.files.mapIndexed{i,meta->
                val file=File(dir,i.toString())
                require(file.isFile&&file.length()==meta.bytes&&sha256(file)==meta.sha256)
                TravelSource(file,meta)
            }
            TravelUpload(row.context,row.title,row.request,row.baseline,files,row.supplement,row.mentions,row.priorSubmission,row.packageScope)
        }
    }
    fun load()=entries().values.mapNotNull{it.getOrNull()}
    fun discard(id:String){
        val dir=root.listFiles().orEmpty().single{it.name==id}
        check(dir.deleteRecursively())
    }
    fun remove(upload:TravelUpload){
        val id=upload.context.submissionId
        require(java.util.UUID.fromString(id).toString()==id)
        File(root,id).deleteRecursively()
    }
}

/** Only erase staged copies after the owning trip/book or travel job has actually gone. */
internal suspend fun LedgerRepository.cleanTravelCopies(files:File){
    val available=books.first().associateBy{com.yohaku.expensetracker.data.command.sha256(it.id)}
    travelCopies?.collect(available.mapValues{it.value.id}){b->
        db.travelDao().observeTrips(b).first().mapTo(mutableSetOf()){it.tripUuid}
    }
    for(book in File(files,"travel-drafts").listFiles().orEmpty()){
        val owner=available[book.name]
        if(owner==null){
            check(book.deleteRecursively())
            continue
        }
        val trips=db.travelDao().observeTrips(owner.id).first().map{it.tripUuid}.toSet()
        for(dir in book.listFiles().orEmpty()){
            val record=File(dir,"request.json")
            if(!record.isFile)continue
            val target=runCatching{commandJson.decodeFromString<LocalRequest>(record.readText())}.getOrNull()?.context?.trip?:continue
            if(target.tripUuid !in trips)check(dir.deleteRecursively())
        }
    }
    for(job in File(files,"cloud").listFiles().orEmpty()){
        if(File(job,".travel").exists()&&db.cloudDao().task(job.name)==null)check(job.deleteRecursively())
    }
}

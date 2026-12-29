package com.yohaku.expensetracker.data.travel

import android.graphics.BitmapFactory
import androidx.room.withTransaction
import com.yohaku.expensetracker.data.command.undoMedia
import com.yohaku.expensetracker.data.backup.BackupArchive
import com.yohaku.expensetracker.data.db.FileBlobEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate

data class IncomingFile(val name:String,val mime:String,val path:File,val size:Long,val checksum:String)
data class Incoming(val id:String,val files:List<IncomingFile>,val text:String?=null){
    val backup get()=files.singleOrNull()?.name?.endsWith(".yohaku",true)==true
    val packages get()=files.filter{it.name.endsWith(".yohaku-trip",true)||it.mime==TripArchive.MIME}
}
@kotlinx.serialization.Serializable
data class FileTarget(val bookId:String,val activityId:String?=null,val placeId:String?=null,val date:String?=null,
    val kind:String="DOCUMENT",val tripUuid:String?=null,val from:String?=null,val to:String?=null,val order:String?=null)

private fun checkedType(file:File,source:MediaSource):String {
    val header=file.inputStream().use{input->val buf=ByteArray(12);String(buf,0,input.read(buf).coerceAtLeast(0),Charsets.ISO_8859_1)}
    val bitmap=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    BitmapFactory.decodeFile(file.path,bitmap)
    val type=when{
        bitmap.outWidth>0 && bitmap.outHeight>0 -> bitmap.outMimeType
        header.startsWith("%PDF-") -> "application/pdf"
        header.startsWith("PK\u0003\u0004") -> if(source.name.endsWith(".xlsx",true))
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" else "application/zip"
        header.startsWith("\u00d0\u00cf\u0011\u00e0") -> "application/vnd.ms-excel"
        source.mime.startsWith("text/") && '\u0000' !in header -> source.mime
        else -> "application/octet-stream"
    }
    require(!(source.mime=="application/pdf" || source.name.endsWith(".pdf",true))||type=="application/pdf"){"PDF 文件无效 / 無効なPDFです"}
    require(!source.mime.startsWith("image/")||type.startsWith("image/")){"图片无法读取 / 画像を読み込めません"}
    return type
}

suspend fun stageIncoming(directory:File,id:String,sources:List<MediaSource>,text:String?=null):Incoming=withContext(Dispatchers.IO) {
    require(sources.isNotEmpty() || !text.isNullOrBlank()){"没有可保存的资料 / 保存できる資料がありません"}
    val folder=File(directory,id)
    if(sources.isNotEmpty())check(folder.mkdirs())
    try {
        val files=sources.mapIndexed{i,source->
            val trip=source.name.endsWith(".yohaku-trip",true)||source.mime in setOf(TripArchive.MIME,"application/vnd.yohaku.trip")
            val backup=source.name.endsWith(".yohaku",true)
            require(!backup || sources.size==1){"请单独选择完整备份 / バックアップは単独で選んでください"}
            val file=File(folder,i.toString())
            source.open().use{input->file.outputStream().buffered().use{output->
                var total=0L
                val buf=ByteArray(65536)
                while(true){
                    ensureActive()
                    val n=input.read(buf)
                    if(n<0)break
                    total+=n
                    require(backup || if(trip)total<=TripArchive.LIMIT else total<MEDIA_FILE_LIMIT){"每个文件必须小于 100 MB / ファイルは各100 MB未満にしてください"}
                    output.write(buf,0,n)
                }
                require(total>0){"文件为空 / ファイルが空です"}
            }}
            IncomingFile(source.name.ifBlank{"file"},if(trip)TripArchive.MIME else checkedType(file,source),file,file.length(),BackupArchive.sha256(file))
        }
        Incoming(id,files,text?.takeIf{it.isNotBlank()})
    } catch(e:Throwable){folder.deleteRecursively();throw e}
}

/** No file adoption occurs until the target and the request have both been rechecked. */
suspend fun TravelRepository.adopt(input:Incoming,target:FileTarget,googleCredit:String?=null):List<Asset> = withContext(Dispatchers.IO) {
    require(!input.backup&&input.packages.isEmpty())
    val b=target.bookId
    ledger.mediaWrites.withLock {
        val created=mutableListOf<File>()
        try {
            db.withTransaction {
                require(ledger.dao.book(b)!=null)
                val prior=places.request(b,input.id)
                if(prior.isNotEmpty())return@withTransaction prior
                val t=target.activityId?.let{editableTrip(b,it)}
                require(t?.tripUuid==target.tripUuid){"旅行已变更，请重新选择 / 旅が変わりました。選び直してください"}
                target.placeId?.let{require(places.get(b,it)!=null)}
                target.date?.let{LocalDate.parse(it)}
                val cover=target.kind=="COVER"
                if(cover)require(t!=null && input.files.singleOrNull()?.mime?.startsWith("image/")==true && input.text==null)
                val assets=mutableListOf<Asset>()
                suspend fun add(file:IncomingFile?,text:String?,id:String?) {
                    val asset=Asset(b,fileId=id,text=text,activityId=t?.activityId,placeId=target.placeId,date=target.date,
                        kind=target.kind,originalName=file?.name.orEmpty(),mime=file?.mime?:"text/plain",
                        origin=if(googleCredit==null)"MATERIAL" else "GOOGLE_PLACES",uses=TravelProjection.uses(if(googleCredit==null)"MATERIAL" else "GOOGLE_PLACES"),attribution=googleCredit?:"USER",
                        createdAt=ledger.clock.millis(),requestId=input.id,position=assets.size)
                    places.attach(asset);assets+=asset
                }
                if(cover)places.assets(b,t!!.activityId).first().filter{it.kind=="COVER"}.forEach{old->
                    places.remove(old)
                    places.attach(old.copy(kind="PHOTO",rev=old.rev+1))
                }
                for(file in input.files) {
                    require(file.path.length()==file.size && BackupArchive.sha256(file.path)==file.checksum)
                    val matching=places.sameBytes(b,file.checksum,file.size)
                    val existing=matching.firstOrNull{blob->
                        val f=ledger.mediaFile(blob)
                        f.isFile && f.length()==file.size && BackupArchive.sha256(f)==file.checksum
                    }
                    val blob=existing?:run {
                        val id=uid()
                        val missing=matching.firstOrNull{!ledger.mediaFile(it).exists()}
                        val fresh=missing?:FileBlobEntity(b,id,"$b/$id",file.name,file.mime,file.size,file.checksum)
                        val dest=ledger.mediaFile(fresh)
                        dest.parentFile!!.mkdirs()
                        // Keep the inbox retryable and publish only complete bytes, including repairs.
                        check(!dest.exists())
                        val temp=File.createTempFile("adopt-", ".part",dest.parentFile)
                        try {
                            file.path.copyTo(temp,overwrite=true)
                            check(temp.length()==file.size && BackupArchive.sha256(temp)==file.checksum)
                            check(temp.renameTo(dest))
                            created+=dest
                        } finally {temp.delete()}
                        if(missing==null)ledger.dao.putFile(fresh)
                        else dao.missing().find{it.bookId==b && it.fileId==missing.id}?.let{dao.clear(it)}
                        fresh
                    }
                    add(file,null,blob.id)
                }
                input.text?.let{add(null,it,null)}
                if(t!=null&&target.order!=null){
                    val p=readWork(t)
                    val old=p.orders.single{it.id==target.order&&it.state!="CANCELLED"}
                    store(t,p.copy(orders=p.orders.map{if(it==old)it.copy(assets=old.assets+assets.map{v->v.id})else it}))
                    touch(t.copy(planRev=t.planRev+1))
                }else if(t!=null)touch(if(cover)t.copy(coverKind="PHOTO")else t)
                assets
            }
        } catch(e:Throwable) {
            // Roll back only the paths this adoption moved. Leave the inbox retryable.
            withContext(NonCancellable) {
                if(places.request(b,input.id).isEmpty())for(dest in created)check(dest.delete())
            }
            throw e
        }
    }
}

suspend fun TravelRepository.detach(asset:Asset) {
    ledger.mediaWrites.withLock { db.withTransaction {
        val t=asset.activityId?.let{editableTrip(asset.bookId,it)}
        require(asset in places.request(asset.bookId,asset.requestId))
        val owners=plans.assets(asset.bookId,asset.id)
        require(owners.isEmpty()){"原件仍用于 / 使用中 · "+owners.map{it.label}.distinct().joinToString()}
        places.remove(asset)
        if(t!=null)touch(if(asset.kind=="COVER")t.copy(coverKind="ART")else t)
    }}
    ledger.collectUnusedMedia()
}

data class TravelHoldings(val favorites:Int,val visits:Int,val assets:List<Asset>,val shared:Set<String>)
internal suspend fun TravelRepository.holdings(b:String,a:String):TravelHoldings {
    val assets=places.assets(b,a).first()
    val files=assets.mapNotNull{it.fileId}.toSet()
    val shared=files.filterTo(ledger.undoMedia(b,files).toMutableSet()){file->
        ledger.dao.ledgerFileReferenced(b,file)||places.fileHolders(b,file).any{it.activityId!=a}
    }
    return TravelHoldings(places.favorites(b,a).first().size,places.visitCount(b,a),assets,shared)
}

/** External viewers receive a read grant only for the chosen asset after a separate action. */
fun Asset.viewerAllowed():Boolean {
    val value=fileId?:return false
    val field=ProjectedField("original",value,uid,origin,attribution,uses,sensitive,"material-v1")
    return TravelProjection.project(listOf(field),
        OutboundSelection(Use.VIEWER,uid,setOf("original"),setOf("original"))).fields.isNotEmpty()
}

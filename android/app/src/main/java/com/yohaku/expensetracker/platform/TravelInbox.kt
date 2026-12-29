package com.yohaku.expensetracker.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.yohaku.expensetracker.data.repository.mediaSource
import com.yohaku.expensetracker.data.repository.MediaSource
import com.yohaku.expensetracker.data.travel.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class InboxReview(val input:Incoming,val target:FileTarget?,val folder:File)
@Serializable private data class StagedFile(val name:String,val mime:String,val size:Long,val checksum:String)
@Serializable private data class Manifest(val files:List<StagedFile>,val text:String?,val target:FileTarget?)

private val inboxJson=Json { ignoreUnknownKeys=true }

private fun InboxReview.persist(selection:FileTarget?) {
    val data=Manifest(input.files.map{StagedFile(it.name,it.mime,it.size,it.checksum)},input.text,selection)
    val temp=File(folder,"request.part")
    temp.outputStream().use { stream->
        stream.write(inboxJson.encodeToString(data).toByteArray())
        stream.fd.sync()
    }
    if(!temp.renameTo(File(folder,"request.json")))throw IOException("Could not replace inbox manifest")
}

/** One delivery gets one local identity before asynchronous copying starts. The ViewModel survives rotation. */
class TravelInbox(private val scope:CoroutineScope,private val error:MutableStateFlow<String?>,private val travel:TravelRepository) {
    private val queue=MutableStateFlow<List<InboxReview>>(emptyList())
    val pending=queue.asStateFlow()
    private val copies=MutableStateFlow(0)
    val working=copies.asStateFlow()
    private val writes=Mutex()
    private var loaded=false

    fun restore(context:Context) {
        if(loaded)return
        loaded=true
        val directory=File(context.filesDir,"travel-inbox")
        scope.launch(Dispatchers.IO) {
            writes.withLock {
                for(folder in directory.listFiles().orEmpty().sortedBy{it.lastModified()}){
                    val record=File(folder,"request.json")
                    if(!record.isFile || queue.value.any{it.input.id==folder.name})continue
                    if(travel.places.hasRequest(folder.name)){
                        folder.deleteRecursively()
                        continue
                    }
                    val data=try {
                        inboxJson.decodeFromString<Manifest>(record.readText())
                    }catch(e:SerializationException){
                        // Retire just this marker. The usual staging cleanup handles abandoned copies.
                        if(!record.renameTo(File(folder,"request.invalid")))
                            android.util.Log.w("TravelInbox","Could not isolate unreadable manifest")
                        error.value="部分暂存资料无法恢复，请重新分享或选择 / 一部の保留中の資料を復元できません。もう一度共有または選択してください"
                        continue
                    }catch(e:IOException){
                        error.value="无法读取部分暂存资料，请稍后重试 / 保留中の資料の一部を読み取れません。後でもう一度お試しください"
                        continue
                    }
                    val files=data.files.mapIndexed{i,it->IncomingFile(it.name,it.mime,File(folder,i.toString()),it.size,it.checksum)}
                    val review=InboxReview(Incoming(folder.name,files,data.text),data.target,folder)
                    queue.update{it+review}
                }
            }
        }
    }

    suspend fun select(review:InboxReview,selection:FileTarget)=withContext(Dispatchers.IO) {
        writes.withLock {
            synchronized(review) {
                if(review in queue.value && File(review.folder,"request.json").exists()){
                    try { review.persist(selection) }
                    catch(e:IOException){
                        error.value="无法记住本次选择，重新打开时请核对保存位置 / 選択内容を保持できません。再度開く際に保存先を確認してください"
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun receive(context:Context,intent:Intent) {
        if(intent.action !in setOf(Intent.ACTION_VIEW,Intent.ACTION_SEND,Intent.ACTION_SEND_MULTIPLE))return
        val uris=linkedSetOf<Uri>()
        val text=linkedSetOf<String>()
        when(intent.action) {
            Intent.ACTION_VIEW->intent.data?.let{uris.add(it)}
            Intent.ACTION_SEND_MULTIPLE->intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let{uris.addAll(it)}
            else->intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let{uris.add(it)}
        }
        intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.let{text+=it}
        intent.clipData?.let{clip->for(i in 0 until clip.itemCount){
            val item=clip.getItemAt(i)
            item.uri?.let{uris+=it};item.text?.toString()?.let{text+=it}
        }}
        submit(context,uris.toList(),text.joinToString("\n").ifBlank{null})
    }
    fun submit(context:Context,uris:List<Uri>,text:String?=null,target:FileTarget?=null) {
        val app=context.applicationContext
        stage(app,text,target){
            uris.distinct().map{uri->
                require(uri.scheme=="content" && uri.authority!=app.packageName+".files"){
                    "请选择有读取授权的文件 / 読み取り許可のあるファイルを選択してください"
                }
                mediaSource(app,uri)
            }
        }
    }
    internal fun stage(app:Context,text:String?,target:FileTarget?,resolve:()->List<MediaSource>) {
        copies.update{it+1}
        scope.launch(Dispatchers.IO) {
            try {
                val sources=resolve()
                val directory=File(app.filesDir,"travel-inbox")
                val packages=sources.filter{it.name.endsWith(".yohaku-trip",true)||it.mime in setOf(TripArchive.MIME,"application/vnd.yohaku.trip")}
                val rest=sources-packages.toSet()
                val groups=packages.map{listOf(it) to null}.toMutableList<Pair<List<MediaSource>,String?>>()
                if(rest.isNotEmpty()||!text.isNullOrBlank()||packages.isEmpty())groups+=rest to text
                for((files,note) in groups){
                    val id=UUID.randomUUID().toString()
                    val incoming=stageIncoming(directory,id,files,note)
                    val folder=File(directory,id)
                    if(!folder.exists())check(folder.mkdirs())
                    val review=InboxReview(incoming,target,folder)
                    writes.withLock {
                        review.persist(target)
                        queue.update{it+review}
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){error.value=e.message?.takeIf{" / " in it}?:"无法读取所选资料 / 資料を読み込めません"}
            finally{copies.update{it-1}}
        }
    }
    fun release(review:InboxReview)=synchronized(review){
        // A backup viewer still needs the bytes. Retire its request before changing screens.
        val marker=File(review.folder,"request.json")
        if(marker.exists())check(marker.delete())
        queue.update{it-review}
    }
    fun dismiss(review:InboxReview) {
        release(review)
        scope.launch(Dispatchers.IO){review.folder.deleteRecursively()}
    }
    companion object {
        fun clean(context:Context) {
            val cutoff=System.currentTimeMillis()-24*60*60*1000
            File(context.cacheDir,"exports/travel").listFiles()?.filter{it.lastModified()<cutoff}?.forEach{it.deleteRecursively()}
            File(context.filesDir,"travel-inbox").listFiles()?.filter{it.lastModified()<cutoff && !File(it,"request.json").exists()}?.forEach{it.deleteRecursively()}
        }
    }
}

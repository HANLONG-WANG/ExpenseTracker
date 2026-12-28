package com.yohaku.expensetracker.data.travel.transit

import android.content.Context
import android.util.AtomicFile
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.backup.BackupArchive
import com.yohaku.expensetracker.domain.travel.*
import java.io.*
import java.time.*
import okhttp3.Request
import org.json.JSONObject

/** One immutable ZIP per version and an atomic active manifest. Queries keep their own indexed feed. */
class TransitStore(private val context:Context) {
    private val dir=File(context.noBackupFilesDir,"transit").apply{mkdirs()}
    private val manifest=AtomicFile(File(dir,"active.json"))
    data class Dataset(val feed:TransitFeed,val hash:String,val checked:Long,val uid:String)
    private fun open():Dataset? = try { readActive() }
        catch(_:IOException){null}
        catch(_:org.json.JSONException){null}
        catch(_:IllegalArgumentException){null}
    private fun readActive():Dataset? {
        if(!manifest.baseFile.exists())return null
        val data=JSONObject(manifest.readFully().decodeToString())
        val hash=data.getString("hash")
        require(hash.matches(Regex("[a-f0-9]{64}")))
        val uid=data.getString("uid")
        Shiokaze.download(uid)
        if(uid==Shiokaze.initialId)require(hash==Shiokaze.initialHash)
        val file=File(dir,"$hash.zip")
        require(BackupArchive.sha256(file)==hash)
        return Dataset(Shiokaze.read(file),hash,data.getLong("checked"),data.getString("uid"))
    }
    fun current():Dataset=synchronized(lock){
        open()?:install(context.assets.open("transit/shiokaze.zip"),null)
    }
    fun import(stream:InputStream)=synchronized(lock){install(stream,null)}
    internal fun update(http:Transport=TravelNetwork(context)):Dataset {
        val cost=UsageCharge(Sku.GTFS)
        val body=http.json(Shiokaze.source,cost).getJSONObject("body")
        require(body.getString("organization_id")=="gan-wu" &&
            body.getString("feed_license_url") in setOf(Shiokaze.license,Shiokaze.license+"deed.ja") &&
            body.getString("feed_license")=="CC BY 4.0" && body.getString("publisher_name")==Shiokaze.publisher &&
            !body.getBoolean("is_discontinued") && body.getString("feed_id")=="shiokazeline")
        val row=body.items("gtfs_files").single{it.getString("rid")=="current"}
        val id=java.util.UUID.fromString(row.getString("gtfs_file_uid")).toString()
        require(id==row.getString("gtfs_file_uid"))
        val bytes=try{http.fetch(Request.Builder().url(Shiokaze.download(id)).build(),cost)}
        catch(r:FeedRedirect){
            require(Shiokaze.isArchive(r.location,id))
            http.fetch(Request.Builder().url(r.location).build(),cost)
        }
        return synchronized(lock){install(bytes.inputStream(),row)}
    }
    private fun install(stream:InputStream,source:JSONObject?):Dataset {
        val temp=File.createTempFile("feed",".tmp",dir)
        try {
            stream.use{input->temp.outputStream().use{out->
                val buffer=ByteArray(16384)
                var count=0
                while(true){
                    val n=input.read(buffer)
                    if(n<0)break
                    count+=n
                    require(count<8_000_000)
                    out.write(buffer,0,n)
                }
                out.fd.sync()
            }}
            val hash=BackupArchive.sha256(temp)
            if(source==null || source.getString("gtfs_file_uid")==Shiokaze.initialId)require(hash==Shiokaze.initialHash){"请选择已核实的岩宇班表 / 確認済みの岩宇データを選択してください"}
            val feed=Shiokaze.read(temp)
            if(source!=null){
                require(feed.start.toString()==source.getString("from_date") && feed.end.toString()==source.getString("to_date"))
                require(LocalDate.now(feed.zone) in feed.start..feed.end)
            }
            val previous=open()
            require(previous==null || previous.feed.start<=feed.start && previous.feed.end<=feed.end)
            if(previous!=null && source?.getString("gtfs_file_uid")==previous.uid)require(hash==previous.hash)
            val target=File(dir,"$hash.zip")
            check(temp.renameTo(target))
            val data=Dataset(feed,hash,System.currentTimeMillis(),source?.getString("gtfs_file_uid")?:Shiokaze.initialId)
            val payload=JSONObject().put("hash",hash).put("uid",data.uid).put("checked",data.checked)
            val out=manifest.startWrite()
            try{out.write(payload.toString().toByteArray());manifest.finishWrite(out)}
            catch(e:Throwable){manifest.failWrite(out);throw e}
            check(manifest.readFully().contentEquals(payload.toString().toByteArray()))
            if(previous!=null && previous.hash!=hash)File(dir,previous.hash+".zip").delete()
            return data
        }finally{temp.delete()}
    }
    companion object {private val lock=Any()}
}

package com.yohaku.expensetracker.data.backup

import android.content.Context
import com.yohaku.expensetracker.data.travel.TravelCopies
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Only the first line of the cross-process result identifies the failure. The rest is diagnostic text. */
internal enum class RestoreFailure(val zh:String,val ja:String) {
    INTERRUPTED("上次恢复中断，已还原原数据。","復元が中断されたため、元のデータに戻しました。"),
    INVALID("备份未通过检查，请重新选择备份文件。","バックアップを確認できませんでした。ファイルを選び直してください。"),
    FILE("无法读写恢复文件，请检查剩余空间后重试。","復元用ファイルを読み書きできません。空き容量を確認して再試行してください。"),
    OTHER("未能完成数据替换，请重启应用后重试。","データを置き換えられませんでした。アプリを再起動して再試行してください。");

    companion object {
        fun result(error:Exception):String {
            val reason=when(error){
                is IllegalArgumentException->INVALID
                is java.io.IOException->FILE
                else->OTHER
            }
            return reason.name+"\n"+listOfNotNull(error.toString(),(error as? BackupFileException)?.detail).joinToString("\n")
        }
    }
}

/** No live Room/DataStore users may exist when replace/recover runs. The restore process enforces this. */
data class RestoreLayout(val database:File,val attachments:File,val preferences:File,val journal:File,
    val ownedPreviews:File?=null) {
    val targets get()=linkedMapOf(
        "yohaku.db" to database,"yohaku.db-wal" to File(database.path+"-wal"),
        "yohaku.db-shm" to File(database.path+"-shm"),"yohaku.db-journal" to File(database.path+"-journal"),
        "travel-epoch" to File(journal.parentFile,"travel-epoch"),"attachments" to attachments,"travel-inbox" to File(attachments.parentFile,"travel-inbox"),
        "travel-drafts" to File(attachments.parentFile,"travel-drafts"),"app.preferences_pb" to preferences
    ).apply{ownedPreviews?.let{put("travel-previews",it)}}
}
object RestoreFiles {
    fun layout(context:Context)=RestoreLayout(context.getDatabasePath("yohaku.db"),File(context.filesDir,"attachments"),
        File(context.filesDir,"datastore/app.preferences_pb"),File(context.noBackupFilesDir,"restore-journal"),
        TravelCopies(context.cacheDir).owned)
    fun <T> locked(context:Context,block:()->T):T = RandomAccessFile(File(context.noBackupFilesDir,"restore.lock"),"rw").use{file->file.channel.lock().use{block()}}
    fun recoverOnStartup(context:Context)=locked(context) {
        if(recover(layout(context)))File(context.noBackupFilesDir,"backup-result.txt").writeText(RestoreFailure.INTERRUPTED.name)
        context.cacheDir.listFiles()?.filter{it.name.startsWith("backup-export-")||it.name.startsWith("backup-import-")}?.forEach{it.deleteRecursively()}
    }
    private fun File.createDirectory() {
        if(!mkdirs())throw IOException("Cannot create restore directory: $name")
    }
    private fun move(source:File,target:File) {
        val parent=target.parentFile!!
        if(!parent.isDirectory)parent.createDirectory()
        if(!source.renameTo(target))throw IOException("Cannot replace restore file: ${source.name}")
    }
    private fun marker(file:File,text:String) {
        val temp=File(file.path+".tmp")
        temp.outputStream().use{it.write(text.toByteArray());it.fd.sync()}
        move(temp,file)
    }
    /** Move originals on the same filesystem; no deletion of originals until the commit marker exists. */
    fun replace(layout:RestoreLayout,stage:File) {
        check(!layout.journal.exists())
        layout.journal.createDirectory()
        val old=File(layout.journal,"old");old.createDirectory()
        marker(File(layout.journal,"originals"),layout.targets.filterValues{it.exists()}.keys.joinToString("\n"))
        marker(File(layout.journal,"state"),"moving")
        try {
            layout.targets.forEach{(name,target)->if(target.exists())move(target,File(old,name))}
            marker(File(layout.journal,"state"),"installing")
            move(File(stage,"ready/yohaku.db"),layout.database)
            val attachments=File(stage,"attachments")
            if(attachments.exists())move(attachments,layout.attachments)else layout.attachments.createDirectory()
            move(File(stage,"ready/app.preferences_pb"),layout.preferences)
            marker(File(layout.journal.parentFile,"travel-epoch"),java.util.UUID.randomUUID().toString())
            marker(File(layout.journal,"state"),"committed")
        }catch(e:Exception){try{recover(layout)}catch(rollback:Exception){e.addSuppressed(rollback)};throw e}
        // Cleanup failure must not turn an already committed replacement into a reported failed restore.
        finishCommitted(layout)
    }

    /** Keep the commit marker until all old bytes have gone. A partial removal must
     * never cause the next launch to roll back a successful installation. */
    private fun finishCommitted(layout:RestoreLayout){
        val old=File(layout.journal,"old")
        val inbox=File(old,"travel-inbox")
        if(inbox.exists()){
            for(folder in inbox.listFiles()?:return){
                val record=File(folder,"request.json")
                if(!record.isFile)continue
                // Pending external deliveries without a destination belong to neither database.
                val target=try{Json.parseToJsonElement(record.readText()).jsonObject["target"]}
                    catch(_:java.io.IOException){return}
                    catch(_:IllegalArgumentException){continue}
                if(target==JsonNull){
                    val live=layout.targets.getValue("travel-inbox")
                    if(!live.isDirectory&&!live.mkdirs())return
                    if(!folder.renameTo(File(live,folder.name)))return
                }
            }
        }
        if(!old.exists()||old.deleteRecursively())layout.journal.deleteRecursively()
    }
    /** Called before any main-process database or preferences are opened, including after an OS kill. */
    fun recover(layout:RestoreLayout):Boolean {
        if(!layout.journal.exists())return false
        val state=File(layout.journal,"state").takeIf{it.exists()}?.readText()
        if(state=="committed"){finishCommitted(layout);return false}
        if(state=="rolledback"||state==null){check(layout.journal.deleteRecursively());return false}
        val old=File(layout.journal,"old")
        val originals=File(layout.journal,"originals").readLines().toSet()
        layout.targets.forEach{(name,target)->
            val original=File(old,name)
            if(original.exists()) {
                check(!target.exists()||target.deleteRecursively())
                // Atomic rename plus the original inventory makes rollback itself restartable,
                // without requiring enough free space to duplicate the old attachments.
                move(original,target)
            }else if(state=="installing"&&name !in originals&&name!="travel-previews") {
                check(!target.exists()||target.deleteRecursively())
            }
        }
        marker(File(layout.journal,"state"),"rolledback")
        check(layout.journal.deleteRecursively())
        return true
    }
}

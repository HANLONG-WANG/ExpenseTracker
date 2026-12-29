package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.data.command.sha256
import java.io.File
import java.util.UUID

/** App-private working sessions. Ownership is in the directory name, so a partial delete
 * cannot lose its owner and a second collection can finish the same job. */
class TravelCopies(cacheDir:File) {
    private val root=File(cacheDir,"exports/travel")
    internal val owned=File(root,"owned")

    private fun session(parent:File,prefix:String)=File(parent,prefix+UUID.randomUUID()).apply{check(mkdirs())}
    fun preview(book:String,trip:String?)=session(owned,sha256(book)+"."+(trip?.let(::sha256)?:"book")+".")
    fun preview(t:Trip)=preview(t.bookId,t.tripUuid)

    // The destination of an external delivery is undecided until import. Never trust
    // the package's declared source identity as the owner of a local working copy.
    fun incoming()=session(root,"incoming-")

    /** Only the files explicitly handed off receive a separate, expiring lifetime. */
    fun handoff(selected:List<File>):List<File> {
        val folder=session(root,"shared-")
        return try { selected.map{it.copyTo(File(folder,it.name))} }
        catch(e:Exception){folder.deleteRecursively();throw e}
    }

    private fun File.sessions():List<File> = if(!exists())emptyList() else checkNotNull(listFiles()){failure}.toList()
    private fun Iterable<File>.discard(){
        var complete=true
        for(dir in this)if(!dir.deleteRecursively()&&dir.exists())complete=false
        check(complete){failure}
    }

    internal suspend fun collect(books:Map<String,String>,trips:suspend(String)->Set<String>){
        val expired=mutableListOf<File>()
        for((owner,dirs) in owned.sessions().groupBy{it.name.substringBefore('.')}){
            val book=books[owner]
            if(book==null){expired+=dirs;continue}
            val live=trips(book).mapTo(mutableSetOf("book"),::sha256)
            expired+=dirs.filter{it.name.substringAfter('.').substringBefore('.') !in live}
        }
        expired.discard()
    }

    internal fun expire(cutoff:Long){
        (root.sessions().filter{it!=owned}+owned.sessions()).filter{it.lastModified()<cutoff}.discard()
    }

    private companion object {
        const val failure="暂存副本清理未完成，请重启应用重试 / 一時コピーの削除が未完了です。アプリの再起動で再試行します"
    }
}

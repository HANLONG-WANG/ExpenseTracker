package com.yohaku.expensetracker.platform

import com.yohaku.expensetracker.data.backup.BackupArchive
import com.yohaku.expensetracker.data.travel.share.*
import com.yohaku.expensetracker.data.command.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** No release channel is bound until user authorization and provider-side hard caps are verified. */
internal interface StaticHost {
    data class Index(val generation:String,val paths:Map<String,StaticResource>,val retired:Set<String>,val availableBytes:Long,
        val authorized:Boolean,val noCharge:Boolean)
    suspend fun current():Index
    suspend fun upload(version:String,file:StaticResource,content:File):String
    suspend fun switch(expected:String,paths:Map<String,StaticResource>,retired:Set<String>)
}
internal class StaticPublisher(private val host:StaticHost){
    private val lock=Mutex()
    suspend fun publish(site:FrozenSite)=lock.withLock{
        val snapshot=host.current()
        val id=site.manifest.version
        require(snapshot.authorized&&snapshot.noCharge&&id !in snapshot.retired&&java.util.UUID.fromString(id).toString()==id)
        val manifest=site.files.getValue("manifest.json")
        require(commandJson.decodeFromString<StaticManifest>(manifest.readText())==site.manifest)
        val entries=site.manifest.files+StaticResource(manifest.name,manifest.length(),BackupArchive.sha256(manifest))
        val resources=entries.associateBy{"$id/"+it.name}
        require(entries.size==resources.size&&entries.all{it.name.matches(Regex("page-[0-9]{3}\\.jpg|index\\.html|manifest\\.json"))})
        val previous=snapshot.paths.filterKeys{it.startsWith("$id/")}
        if(previous.isNotEmpty()){
            require(resources==previous)
            return@withLock
        }
        require(entries.sumOf{it.bytes}<=snapshot.availableBytes)
        for(item in entries){
            val file=site.files.getValue(item.name)
            require(file.length()==item.bytes&&BackupArchive.sha256(file)==item.sha256)
            require(host.upload(id,item,file)==item.sha256)
        }
        host.switch(snapshot.generation,snapshot.paths+resources,snapshot.retired)
    }
    suspend fun withdraw(id:String)=lock.withLock{
        val snapshot=host.current()
        require(snapshot.authorized&&snapshot.noCharge&&java.util.UUID.fromString(id).toString()==id)
        if(id !in snapshot.retired)host.switch(snapshot.generation,snapshot.paths.filterKeys{!it.startsWith("$id/")},snapshot.retired+id)
    }
}

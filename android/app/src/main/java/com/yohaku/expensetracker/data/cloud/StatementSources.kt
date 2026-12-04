package com.yohaku.expensetracker.data.cloud

import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID

/** File IDs belong to the task. The result freezes the set of inputs at the time it was claimed. */
data class StatementSource(val localId:String,val file:CloudFile,val position:Int?) {
    fun localFile(filesDir:File):File {
        val directory=File(File(filesDir,"cloud"),UUID.fromString(localId).toString())
        return File(directory,position?.let{"source-$it"}?:"retrieved-${UUID.fromString(file.id)}")
    }
    fun verifiedFile(filesDir:File):File?=localFile(filesDir).takeIf{it.isFile&&it.length()==file.size&&sha256(it)==file.sha256}
}

data class StatementOrigin(val receipt:CloudImportEntity,val sources:List<StatementSource>,val relatedBatches:List<String>,
    val target:StatementRequestTarget?)

fun CloudTaskEntity.statementTarget():StatementRequestTarget?=cloudJson.parseToJsonElement(requestJson).jsonObject["context"]?.jsonObject?.get("statement_target")
        ?.let{cloudJson.decodeFromJsonElement<StatementRequestTarget>(it)}

fun CloudTaskRelations.statementOrigins(batchId:String):List<StatementOrigin> {
    val target=task.statementTarget()
    val originals=transfers.filter{File(it.path).name=="source-${it.position}"&&it.fileId!=null}
    return imports.filter{it.localRef==batchId}.sortedBy{it.resultVersion}.map{receipt->
        val files=receipt.statementSourcesJson?.let{cloudJson.decodeFromString<List<CloudFile>>(it)}?:
            originals.filter{it.uploadedAt!=null&&it.uploadedAt<=receipt.importedAt}.map{
                CloudFile(requireNotNull(it.fileId),"input",it.name,it.size,it.sha256,it.mime)
            }
        val sources=files.map{file->StatementSource(task.localId,file,originals.firstOrNull{it.fileId==file.id&&it.sha256==file.sha256}?.position)}
        val related=(listOfNotNull(target?.batchId)+imports.map{it.localRef}).distinct()-batchId
        StatementOrigin(receipt,sources,related,target)
    }
}

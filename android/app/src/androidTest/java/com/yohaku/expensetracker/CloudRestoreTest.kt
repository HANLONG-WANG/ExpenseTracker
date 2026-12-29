package com.yohaku.expensetracker

import android.content.ContextWrapper
import android.net.Uri
import com.yohaku.expensetracker.data.command.CommandExportBundle
import com.yohaku.expensetracker.data.command.monthlyReviewBundle
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.backup.*
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.db.DATABASE_VERSION
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.travel.newKey
import java.io.File
import androidx.work.workDataOf
import com.yohaku.expensetracker.platform.currentCloudWork
import com.yohaku.expensetracker.platform.travelEpoch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class CloudRestoreTest {
    @Test fun webInputsAndRestoredCopies()=runBlocking<Unit>{
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(app.cacheDir,newKey()).apply{mkdirs()}
        val ctx=object:ContextWrapper(app){override fun getFilesDir()=root}
        val db=openYohakuDatabase(ctx,File(root,"data.db").path)
        val ledger=LedgerRepository(db)
        val dao=db.cloudDao()
        val desk=TripCloudTest.Desk().apply{stop=false}
        val queue=mutableListOf<String>()
        val cloud=CloudRepository(ctx,ledger,desk,desk::api,{queue+=it},{})
        try {
            val b=ledger.createBook("合成",Currency.JPY,startDate="2025-01-01")
            ledger.dao.putBook(ledger.dao.book(b)!!.copy(initialized=true))
            fun input(name:String)=Uri.fromFile(File(root,name).apply{writeText(name)})
            suspend fun view(id:String)=cloud.tasks(b).first().single{it.task.localId==id}
            val id=cloud.prepareGeneralTask(b,listOf(input("phone.txt")),"整理","仅核对")
            cloud.transferPending(id)
            val web=CloudFile("browser","input","web.pdf",1234,"a".repeat(64))
            desk.remote=desk.remote.copy(status="needs_info",files=desk.remote.files+web,inputRevision=2)
            cloud.addSupplement(id,listOf(input("extra.txt")))
            desk.calls.clear()
            cloud.transferPending(id)
            assertEquals("SUBMITTED",dao.task(id)!!.stage)
            assertEquals(listOf("phone.txt","web.pdf","extra.txt"),desk.remote.files.map{it.name})
            assertEquals(1,desk.calls.count{it=="files"})
            // The server accepted the supplement before the backup, but the acknowledgement was lost.
            val last=dao.transfers(id).last()
            assertTrue(File(last.path).delete())
            dao.updateTransfer(last.copy(fileId=null,uploadedAt=null))
            dao.updateTask(dao.task(id)!!.copy(stage=REVIEW_UPLOAD))
            val reviewed=view(id)
            dao.updateTask(reviewed.task.copy(updatedAt=reviewed.task.updatedAt+1))
            val actual=desk.remote
            desk.remote=actual.copy(files=actual.files+web.copy(id="conflict",name=last.name))
            queue.clear();desk.calls.clear()
            assertTrue(runCatching{cloud.retryTransfer(reviewed)}.isFailure)
            assertTrue(queue.isEmpty() && dao.task(id)!!.reviewUpload)
            desk.remote=actual
            cloud.retryTransfer(reviewed)
            cloud.transferPending(id)
            assertEquals(last.fileId,dao.transfers(id).last().fileId)
            assertEquals("SUBMITTED",dao.task(id)!!.stage)
            assertTrue(desk.calls.all{it==desk.remoteId})

            val month=ledger.monthlyReviewBundle(b,"2025-01")
            val monthly=cloud.prepareCommandTask(b,emptyList(),"月评",MONTHLY_ZH,CommandExportBundle(month.context,null),month)
            val original=db.monthlyDao().submission(monthly)
            desk.remote=CloudTask(desk.remoteId,"general","uploading",0,emptyList(),emptyList(),emptyList())
            desk.stop=true
            assertTrue(runCatching{cloud.transferPending(monthly)}.isFailure)
            assertEquals(3,desk.remote.files.size)
            desk.stop=false
            dao.updateTask(dao.task(monthly)!!.copy(stage=REVIEW_UPLOAD))
            val files=dao.transfers(monthly)
            val current=files.first{it.fileId==null}
            val copy=File(current.path).copyTo(File(root,"original.json"))
            files.forEach{check(File(it.path).delete())}
            desk.calls.clear()
            assertTrue(runCatching{cloud.replaceMonthlyCopy(current,input("wrong.txt"))}.isFailure)
            cloud.replaceMonthlyCopy(current,Uri.fromFile(copy))
            assertTrue(desk.calls.isEmpty() && dao.task(monthly)!!.reviewUpload)
            cloud.retryTransfer(view(monthly))
            assertTrue(desk.calls.all{it==desk.remoteId})
            assertTrue(files.filter{it.fileId==null}.all{sha256(File(it.path))==it.sha256})
            cloud.transferPending(monthly)
            assertEquals("SUBMITTED",dao.task(monthly)!!.stage)
            assertEquals(original,db.monthlyDao().submission(monthly))
        }finally{db.close();root.deleteRecursively()}
    }

    @Test fun restoredUploadsRequireReview()=runBlocking<Unit>{
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(app.cacheDir,newKey()).apply{mkdirs()}
        val ctx=object:ContextWrapper(app){
            override fun getFilesDir()=root
            override fun getNoBackupFilesDir()=root
        }
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val prefs=AppPreferences(ctx,PreferenceDataStoreFactory.create(scope=scope){File(root,"test.preferences_pb")})
        val db=openYohakuDatabase(ctx,File(root,"original.db").path)
        val ledger=LedgerRepository(db,mediaRoot=File(root,"attachments"))
        val desk=TripCloudTest.Desk().apply{stop=false;supported=true}
        val scheduled=mutableListOf<String>()
        fun service(repo:LedgerRepository)=CloudRepository(ctx,repo,desk,desk::api,{scheduled+=it},{},commandPreferences=prefs)
        try{
            val b=ledger.createBook("合成",Currency.JPY)
            val repo=TravelRepository(ledger)
            val cloud=service(ledger)
            val dao=db.cloudDao()
            val request=TravelRequest(b,null,"冬","行程","PLAN","PLAN","zh")
            val upload=repo.outbound(ctx,request,emptyList(),root)
            val more=cloud.prepareTravel(upload)
            cloud.transferPending(more)
            desk.remote=desk.remote.copy(status="needs_info")
            val prior=desk.remote
            val extra=source(File(root,"extra").apply{writeText("补充")}, "extra.txt","text/plain")
            cloud.supplementTravel(repo.outbound(ctx,request.copy(supplement=more),listOf(extra),root))
            dao.updateTask(dao.task(more)!!.copy(stage="CONNECTION:UPLOADING"))
            val first=cloud.prepareTravel(repo.outbound(ctx,request,emptyList(),root))
            dao.updateTask(dao.task(first)!!.copy(stage="CONNECTION:PREPARED"))
            val origin=desk.credentials().baseUrl
            val body="""{"type":"general","title":"合成","instructions":"核对","context":{"book_id":"$b"}}"""
            suspend fun ordinary(stage:String,remote:String?=null,status:String?=null,supplement:Boolean=false):String{
                val id=newKey()
                val file=File(root,"cloud/$id/source-0").apply{parentFile!!.mkdirs();writeText("fixture")}
                dao.insertTask(CloudTaskEntity(id,b,"general","合成",null,null,origin,id,body,remote,stage,status,createdAt=1,updatedAt=1))
                dao.insertTransfers(listOf(CloudTransferEntity(id,0,"note.txt",file.path,file.length(),sha256(file),"text/plain",supplement=supplement)))
                return id
            }
            val plain=ordinary("PREPARED")
            val legacy=ordinary("BLOCKED","synthetic","needs_info",true)
            val blocked=ordinary("TRANSFER_ERROR:PREPARED")
            val done=ordinary("CONNECTION:SUBMITTED","done","ready")
            val submitted=ordinary("BLOCKED","sealed","needs_info")
            val archive=File(root,"test.yohaku")
            archive.outputStream().use{BackupService(ctx,ledger,prefs).export(it)}
            scheduled.clear()
            cloud.resumePending()
            assertTrue(scheduled.containsAll(listOf(first,plain,legacy)))
            val stage=File(root,"stage")
            val exported=archive.inputStream().use{BackupArchive.extract(it,stage,DATABASE_VERSION)}
            // Reconstitute a pre-fix v62 snapshot. Its valid manifest promises the old stage values.
            val copy=File(stage,"database/yohaku.db")
            android.database.sqlite.SQLiteDatabase.openDatabase(copy.path,null,0).use{old->
                old.rawQuery("SELECT COUNT(*) FROM cloud_tasks WHERE stage='REVIEW_UPLOAD'",null).use{
                    assertTrue(it.moveToFirst());assertEquals(5,it.getInt(0))
                }
                for((id,value) in mapOf(first to "CONNECTION:PREPARED",more to "CONNECTION:UPLOADING",legacy to "BLOCKED",blocked to "TRANSFER_ERROR:PREPARED"))
                    old.execSQL("UPDATE cloud_tasks SET stage=? WHERE localId=?",arrayOf(value,id))
            }
            val manifest=exported.copy(entries=exported.entries.map{if(it.path=="database/yohaku.db")BackupArchive.entry(stage,copy)else it})
            prepareRestore(ctx,stage,manifest,File(root,"none"))
            val layout=RestoreLayout(File(root,"live.db"),File(root,"live-attachments"),File(root,"live.preferences_pb"),File(root,"journal"))
            File(root,"travel-epoch").writeText("original")
            val previousWork=workDataOf("ledgerEpoch" to ctx.travelEpoch())
            val readyPrefs=File(stage,"ready/app.preferences_pb")
            check(readyPrefs.delete())
            assertTrue(runCatching{RestoreFiles.replace(layout,stage)}.isFailure)
            assertTrue(previousWork.currentCloudWork(ctx))
            prepareRestore(ctx,stage,manifest,File(root,"none"))
            RestoreFiles.replace(layout,stage)
            assertFalse(previousWork.currentCloudWork(ctx))
            assertFalse(workDataOf("localId" to first).currentCloudWork(ctx))
            assertTrue(workDataOf("ledgerEpoch" to ctx.travelEpoch()).currentCloudWork(ctx))
            val target=openYohakuDatabase(ctx,layout.database.path)
            try{
                val after=service(LedgerRepository(target,mediaRoot=layout.attachments))
                val tasks=target.cloudDao()
                scheduled.clear();desk.calls.clear()
                after.resumePending()
                desk.connection.value=null
                after.bind(desk.credentials())
                assertEquals(listOf("types"),desk.calls)
                desk.calls.clear()
                val pending=listOf(first,plain,legacy,blocked,more)
                for(id in pending){
                    desk.remote=CloudTask("synthetic","general",if(id==legacy)"needs_info" else "uploading",0,emptyList(),emptyList(),emptyList())
                    after.transferPending(id)
                }
                assertTrue("queued=${scheduled.size}, requests=${desk.calls}",scheduled.isEmpty()&&desk.calls.isEmpty())
                assertEquals("SUBMITTED",tasks.task(done)!!.stage)
                assertEquals("SUBMITTED",tasks.task(submitted)!!.stage)
                after.transferPending(done)
                assertTrue(desk.calls.isEmpty())
                desk.remote=prior
                after.refresh(more)
                after.recordFailure(more,CloudBlockedException("offline"))
                after.resumePending()
                assertTrue(tasks.task(more)!!.reviewUpload && scheduled.isEmpty())
                suspend fun view(id:String)=after.tasks(b).first().single{it.task.localId==id}
                desk.calls.clear()
                val original=tasks.task(plain)!!
                tasks.updateTask(original.copy(origin="https://other.invalid"))
                val wrong=view(plain)
                assertTrue(runCatching{after.retryTransfer(wrong)}.isFailure)
                tasks.updateTask(original)
                val file=File(tasks.transfers(plain).single().path)
                check(file.delete())
                val missing=view(plain)
                assertTrue(runCatching{after.retryTransfer(missing)}.isFailure)
                assertTrue(tasks.task(plain)!!.reviewUpload && scheduled.isEmpty() && desk.calls.isEmpty())
                val grant=view(more)
                after.retryTransfer(grant)
                assertEquals(listOf(more),scheduled)
                desk.remote=prior.copy(files=prior.files+CloudFile("web","input","other.txt",5,"a".repeat(64)))
                assertTrue(runCatching{after.transferPending(more)}.isFailure)
                assertTrue("files" !in desk.calls && "submit" !in desk.calls)
                desk.remote=prior
                after.retryTransfer(view(more))
                after.transferPending(more)
                assertEquals(2,desk.calls.count{it=="files"})
                assertEquals(1,desk.calls.count{it=="submit"})
                assertEquals("SUBMITTED",target.exchangeDao().latest(more)!!.status)
                desk.calls.clear()
                desk.remote=CloudTask("synthetic","general","uploading",0,emptyList(),emptyList(),emptyList())
                val approval=view(first)
                after.retryTransfer(approval)
                after.transferPending(first)
                assertEquals(1,desk.calls.count{it=="tasks"})
                assertEquals("SUBMITTED",tasks.task(first)!!.stage)
                desk.calls.clear()
                after.transferPending(first)
                assertTrue(desk.calls.isEmpty())
                desk.remote=CloudTask("synthetic","general","uploading",0,emptyList(),emptyList(),emptyList())
                after.retryTransfer(view(blocked))
                after.transferPending(blocked)
                assertEquals("SUBMITTED",tasks.task(blocked)!!.stage)
                assertEquals(1,desk.calls.count{it=="submit"})
            }finally{target.close()}
        }finally{scope.cancel();db.close();root.deleteRecursively()}
    }
}

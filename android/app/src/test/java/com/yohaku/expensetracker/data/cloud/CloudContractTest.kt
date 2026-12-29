package com.yohaku.expensetracker.data.cloud

import com.yohaku.expensetracker.ui.features.errorDetails
import com.yohaku.expensetracker.ui.features.errorReason
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

class CloudContractTest {
    @Test fun travelNegotiationAndResumeIgnoreOnlyLegacyFeeFlag() {
        val root=File(System.getProperty("yohaku.repositoryRoot")?:"../..")
        val sample=cloudJson.parseToJsonElement(File(root,"docs/formats/examples/travel-profile.valid.json").readText()).jsonObject
        fun negotiate(profile:JsonObject)=buildJsonObject {
            putJsonObject("profiles"){put(TRAVEL_PROFILE,profile)}
        }.travelProfile("PLAN",emptyList())
        val omitted=JsonObject(sample-"noCharge")
        val profiles=listOf(omitted,JsonObject(omitted+("noCharge" to JsonPrimitive(false))),sample).map(::negotiate)
        for(saved in profiles)for(current in profiles)current.requireSameCapabilities(saved)
        val saved=profiles.last()
        assertThrows(IllegalArgumentException::class.java){saved.requireSameCapabilities(null)}
        assertThrows(IllegalArgumentException::class.java){
            saved.copy(maxParts=saved.maxParts-1).requireSameCapabilities(saved)
        }
        assertThrows(IllegalArgumentException::class.java) {
            negotiate(JsonObject(sample+("profileRevision" to JsonPrimitive(2))))
        }
    }

    @Test fun reviewKeepsUserTextAndRemovesOnlyGeneratedRules() {
        val note="  请核对\n- 用户输入\n$COMMAND_TRAILER  "
        fun shown(type:String,text:String,purpose:String="analysis"):String {
            val json=cloudJson.encodeToString(mapOf("instructions" to text))
            return CloudTaskEntity("id","b",type,"T","account",null,"https://example.test","key",json,
                createdAt=0,updatedAt=0,purpose=purpose).reviewNote()
        }
        val prefix="目标账户：account，名称：银行，币种：JPY。仅返回该账户的一份 yohaku.statement v1。"
        assertEquals(note,shown("statement","$prefix\n$STATEMENT_TASK_RULES\n$note"))
        assertEquals(note,shown("statement","${prefix}入账日或发生日不明确时必须记入 issues，不得猜测。\n$note"))
        assertEquals(note,shown("receipt","$RECEIPT_HEADER\n$RECEIPT_TASK_RULES\n$note"))
        assertEquals(note,shown("general",note+COMMAND_TRAILER,"command"))
        assertEquals(note,shown("general",GENERAL_HEADER+note))
        assertEquals(note,shown("general",note,"travel"))
        assertEquals(note,shown("statement",note))
        assertEquals("",shown("general",MONTHLY_JA+COMMAND_TRAILER,"monthly-review"))
    }

    private fun config(origin:String="https://example.com") = CloudConnectionConfig("device",origin,"device-test","platform-test","OAI-Sites-Authorization",1)
    @Test fun configurationRequiresSupportedVersionAndOrigin() {
        val valid=cloudJson.encodeToString(config("https://example.com/"))
        assertEquals("https://example.com",parseCloudConnectionConfig(valid.dropLast(1)+",\"future\":true}").baseUrl)
        for (value in listOf(config().copy(apiVersion=2),config("http://example.com"),config("https://example.com/path"),config("https://example.com?x=1"))) {
            assertThrows(IllegalArgumentException::class.java) { parseCloudConnectionConfig(cloudJson.encodeToString(value)) }
        }
        val local=cloudJson.encodeToString(config("http://10.0.2.2:8787"))
        assertThrows(IllegalArgumentException::class.java) { parseCloudConnectionConfig(local) }
        assertEquals("http://10.0.2.2:8787",parseCloudConnectionConfig(local,true).baseUrl)
        assertThrows(IllegalArgumentException::class.java) { parseCloudConnectionConfig(cloudJson.encodeToString(config("http://example.com:8787")),true) }
    }
    @Test fun onlyCurrentPublishedResultIsClaimableAndImportsArePermanent() {
        val good=CloudResult("good",1,3,"file","ready",false,CloudValidation(emptyList(),listOf("warning")))
        val task=CloudTask("remote","general","ready",3,listOf(CloudFile("file","result","result.txt",4,"sha")),
            listOf(good.copy(id="draft",version=4,state="draft"),good.copy(id="stale",version=3,stale=true),
                good.copy(id="old",version=2,inputRevision=2),good),emptyList())
        assertEquals("good",task.claimableResult()?.id)
        assertNull(task.copy(status="review").claimableResult())
        assertNull(task.copy(results=task.results.dropLast(1)).claimableResult())
        val row=CloudTaskEntity("local","book","general","title",null,null,"https://example.com","key","{}",
            taskId="remote",stage="SUBMITTED",remoteJson=cloudJson.encodeToString(task),createdAt=1,updatedAt=1)
        assertEquals(CloudPhase.READY,cloudTaskView(row,emptyList(),emptyList(),emptyList()).phase)
        val imported=CloudImportEntity(importKey(row.origin,"remote","good","sha"),"local","remote","good",1,"sha","saved.txt",2)
        val ack=CloudAckEntity("local","good","imported","remote",2)
        val view=cloudTaskView(row,emptyList(),listOf(imported),listOf(ack))
        assertEquals(CloudPoll.FINISHED,view.poll)
        val stale=cloudTaskView(row.copy(remoteJson=cloudJson.encodeToString(task.copy(inputRevision=4))),emptyList(),listOf(imported),emptyList())
        assertEquals(CloudPhase.REVIEW,stale.phase);assertEquals(CloudPoll.WAITING,stale.poll)
        assertEquals(CloudPhase.IMPORTED,view.phase); assertTrue(view.savedAckPending)
        val conflict=cloudTaskView(row,emptyList(),listOf(imported),listOf(ack.copy(sentAt=3,lastError="version conflict")))
        assertEquals(CloudPhase.IMPORTED,conflict.phase); assertFalse(conflict.savedAckPending)
        assertEquals(listOf("version conflict"),conflict.ackWarnings)
        val oldConflict=ack.copy(status="failed",sentAt=3,lastError="version conflict")
        assertTrue(cloudTaskView(row,emptyList(),listOf(imported),listOf(oldConflict,ack.copy(sentAt=4))).ackWarnings.isEmpty())
        val redone=task.copy(results=listOf(good.copy(id="replacement",version=5)))
        assertTrue(cloudTaskView(row.copy(remoteJson=cloudJson.encodeToString(redone)),emptyList(),listOf(imported),listOf(oldConflict)).ackWarnings.isEmpty())
        assertEquals(CloudPhase.SUBMITTED,cloudTaskView(row.copy(remoteJson=null),emptyList(),emptyList(),emptyList()).phase)
        assertEquals(CloudPhase.READY,cloudTaskView(row.copy(stage="BLOCKED"),emptyList(),emptyList(),emptyList()).phase)
        for(stage in listOf("PREPARED","UPLOADING","SUBMITTED")) {
            val blocked=row.copy(stage="CONNECTION:$stage")
            assertEquals(stage,blocked.resumeStage())
            assertEquals(CloudPhase.BLOCKED,cloudTaskView(blocked,emptyList(),emptyList(),emptyList()).phase)
        }
        val failed=cloudTaskView(row,emptyList(),emptyList(),listOf(ack.copy(status="failed")))
        assertTrue(failed.failedAckPending);assertFalse(failed.savedAckPending);assertEquals(CloudPhase.READY,failed.phase)
        assertEquals("failed",cloudTaskView(row,emptyList(),emptyList(),listOf(ack.copy(status="failed",sentAt=3))).latestSentAck?.status)
    }
    @Test fun onlyTasksTheCloudStillOwesAnAnswerArePolled() {
        val row=CloudTaskEntity("local","book","statement","title",null,null,"https://example.com","key","{}",taskId="remote",stage="SUBMITTED",createdAt=1,updatedAt=1)
        fun poll(status:String,stage:String="SUBMITTED"):CloudPoll? {
            val task=CloudTask("remote","statement",status,1,emptyList(),emptyList(),emptyList())
            return cloudTaskView(row.copy(stage=stage,remoteStatus=status,remoteJson=cloudJson.encodeToString(task)),emptyList(),emptyList(),emptyList()).poll
        }
        for(status in listOf("queued","analyzing","review","needs_info","ready"))assertEquals(status,CloudPoll.WAITING,poll(status))
        assertNull(poll("archived"));assertNull(poll("needs_info","UPLOADING"));assertNull(poll("ready","MISSING:SUBMITTED"))
        assertEquals(CloudPoll.WAITING,poll("analyzing","CONNECTION:SUBMITTED"))
    }
    @Test fun httpUsesTwoHeadersFixedLengthAndNeverFollowsRedirects() = runBlocking {
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val received=mutableMapOf<String,String?>(); val redirects=AtomicInteger()
        val directory=Files.createTempDirectory("cloud-http").toFile()
        val file=File(directory,"source").apply { writeText("raw binary source") }
        val sha=sha256(file)
        server.createContext("/api/v1/tasks/task/files") { exchange ->
            for(name in listOf("Authorization","OAI-Sites-Authorization","Content-Length","Transfer-Encoding","X-Content-SHA256","Origin"))received[name]=exchange.requestHeaders.getFirst(name)
            received["query"]=exchange.requestURI.rawQuery
            received["body"]=exchange.requestBody.use { it.readBytes().toString(Charsets.UTF_8) }
            val bytes="{\"fileId\":\"file\",\"future\":true}".toByteArray()
            exchange.responseHeaders.add("Content-Type","application/json"); exchange.sendResponseHeaders(201,bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/api/v1/types") { exchange ->
            received["typesAuth"]=exchange.requestHeaders.getFirst("Authorization")
            received["typesPlatform"]=exchange.requestHeaders.getFirst("OAI-Sites-Authorization")
            exchange.responseHeaders.add("Location","/stolen"); exchange.sendResponseHeaders(302,-1); exchange.close()
        }
        server.createContext("/stolen") { exchange -> redirects.incrementAndGet(); exchange.sendResponseHeaders(200,-1); exchange.close() }
        server.start()
        try {
            val cfg=config("http://127.0.0.1:${server.address.port}"); val api=CloudApi(cfg.baseUrl,cfg)
            assertEquals("file",api.uploadFile("task","a + %.txt",file,file.length(),sha,"text/plain"))
            assertEquals("Bearer device-test",received["Authorization"])
            assertEquals("Bearer platform-test",received["OAI-Sites-Authorization"])
            assertEquals(file.length().toString(),received["Content-Length"])
            assertEquals(sha,received["X-Content-SHA256"]); assertNull(received["Transfer-Encoding"]); assertNull(received["Origin"])
            assertEquals("name=a%20%2B%20%25.txt",received["query"]); assertEquals(file.readText(),received["body"])
            try { api.types(); fail("Redirect should fail") } catch(e:CloudHttpException) { assertEquals(302,e.status) }
            assertEquals(0,redirects.get())
            assertEquals("Bearer device-test",received["typesAuth"]); assertEquals("Bearer platform-test",received["typesPlatform"])
        } finally { server.stop(0); directory.deleteRecursively() }
    }
    @Test fun aTaskTheSiteLostIsExplainedAndKeepsItsResult() = runBlocking {
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext("/api/v1/tasks/") { exchange ->
            val bytes=when(exchange.requestURI.path.substringAfterLast('/')) {
                "remote" -> """{"error":"任务不存在"}"""
                "coded" -> """{"code":"TASK_NOT_FOUND","error":"missing"}"""
                else -> """{"error":"route not found"}"""
            }.toByteArray()
            exchange.responseHeaders.add("Content-Type","application/json"); exchange.sendResponseHeaders(404,bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val cfg=config("http://127.0.0.1:${server.address.port}")
            val lost=assertThrows(CloudHttpException::class.java) { runBlocking { CloudApi(cfg.baseUrl,cfg).task("remote") } }
            assertTrue(lost.taskMissing)
            assertTrue(errorReason(lost.message!!,"zh")!!.startsWith("网站上找不到这个任务"))
            assertTrue(errorReason(lost.message!!,"ja")!!.startsWith("サイトにこのタスクが見つかりません"))
            assertEquals("HTTP 404: 任务不存在",errorDetails(lost.message!!))
            val technical="FileNotFoundException: /storage/凭证/領収書.png"
            assertNull(errorReason(technical,"zh"))
            assertEquals(technical,errorDetails(technical))
            val api=CloudApi(cfg.baseUrl,cfg)
            assertTrue(assertThrows(CloudHttpException::class.java){runBlocking{api.task("coded")}}.taskMissing)
            val gateway=assertThrows(CloudHttpException::class.java){runBlocking{api.task("gateway")}}
            assertFalse(gateway.taskMissing);assertTrue(cloudRetryable(gateway))
        } finally { server.stop(0) }
        val remote=CloudTask("remote","general","ready",1,listOf(CloudFile("file","result","result.txt",4,"sha")),
            listOf(CloudResult("good",1,1,"file","ready",false,CloudValidation(emptyList(),emptyList()))),emptyList())
        val row=CloudTaskEntity("local","book","general","title",null,null,"https://example.com","key","{}",
            taskId="remote",stage="MISSING:SUBMITTED",remoteStatus="ready",remoteJson=cloudJson.encodeToString(remote),createdAt=1,updatedAt=1)
        val missing=cloudTaskView(row,emptyList(),emptyList(),emptyList())
        assertEquals(CloudPhase.BLOCKED,missing.phase); assertNull(missing.claimable)
        assertEquals("good",cloudTaskView(row.copy(stage=row.resumeStage()),emptyList(),emptyList(),emptyList()).claimable?.id)
    }
    @Test fun downloadMismatchDeletesPartialFile() = runBlocking {
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val bytes="wrong".toByteArray()
        val expected=MessageDigest.getInstance("SHA-256").digest("right".toByteArray()).joinToString("") { "%02x".format(it) }
        server.createContext("/api/v1/files/file") { exchange ->
            exchange.responseHeaders.add("Content-Type","application/octet-stream")
            exchange.responseHeaders.add("X-Content-SHA256",expected)
            exchange.sendResponseHeaders(200,bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val directory=Files.createTempDirectory("cloud-download").toFile(); val dest=File(directory,"result")
        try {
            val cfg=config("http://127.0.0.1:${server.address.port}")
            try { CloudApi(cfg.baseUrl,cfg).downloadFile("file",5,expected,dest); fail("Hash mismatch should fail") }
            catch(_:CloudIntegrityException) { assertFalse(dest.exists()); assertFalse(File(dest.path+".partial").exists()) }
        } finally { server.stop(0); directory.deleteRecursively() }
    }
}

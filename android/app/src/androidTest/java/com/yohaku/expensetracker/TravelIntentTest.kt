package com.yohaku.expensetracker

import android.content.ContextWrapper
import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.YohakuDatabase
import com.yohaku.expensetracker.data.repository.LedgerRepository
import com.yohaku.expensetracker.data.travel.FileTarget
import com.yohaku.expensetracker.data.travel.TravelRepository
import com.yohaku.expensetracker.platform.TravelInbox
import com.yohaku.expensetracker.ui.features.AppViewModel
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class TravelIntentTest {
    @Test fun unreadableRequestDoesNotBlockOtherDeliveries()=runBlocking<Unit>{
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(app.cacheDir,"inbox-${UUID.randomUUID()}")
        val context=object:ContextWrapper(app){
            override fun getFilesDir()=root
            override fun getApplicationContext()=this
        }
        val db=Room.inMemoryDatabaseBuilder(app,YohakuDatabase::class.java).build()
        val travel=TravelRepository(LedgerRepository(db))
        val error=MutableStateFlow<String?>(null)
        suspend fun reload()=coroutineScope { TravelInbox(this,error,travel).also{it.restore(context)} }
        try {
            val broken=File(root,"travel-inbox/broken").apply{mkdirs()}
            File(broken,"request.json").writeText("")
            File(broken,"0").writeText("original")
            val inbox=coroutineScope { TravelInbox(this,error,travel).also{it.submit(context,emptyList(),"valid")} }
            val good=inbox.pending.value.single()
            val target=FileTarget("book",kind="TICKET")
            inbox.select(good,target)
            val marker=File(good.folder,"request.json")
            marker.writeText(marker.readText().dropLast(1)+""","futureField":true}""")

            val restored=reload().pending.value.single()
            assertEquals(good.input,restored.input)
            assertEquals(target,restored.target)
            assertTrue(error.value.orEmpty().contains("重新分享"))
            assertEquals("original",File(broken,"0").readText())
            error.value=null
            assertEquals(restored,reload().pending.value.single())
            assertNull(error.value)
        }finally{db.close();root.deleteRecursively()}
    }

    @Test fun shareToColdAndWarmActivityAndRecreate()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        fun share(text:String)=Intent(context,MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT,text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        ActivityScenario.launch<MainActivity>(share("https://example.test/cold")).use{activity->
            lateinit var inbox:TravelInbox
            activity.onActivity { inbox=ViewModelProvider(it)[AppViewModel::class.java].inbox }
            val first=withTimeout(10000){inbox.pending.first{it.isNotEmpty()}}.single()
            assertEquals("https://example.test/cold",first.input.text)
            activity.recreate()
            activity.onActivity{assertSame(inbox,ViewModelProvider(it)[AppViewModel::class.java].inbox)}
            assertEquals(listOf(first),inbox.pending.value)
            activity.onActivity{it.startActivity(share("https://example.test/warm"))}
            val deliveries=withTimeout(10000){inbox.pending.first{it.size>=2}}
            assertEquals(listOf("https://example.test/cold","https://example.test/warm"),deliveries.map{it.input.text})
            deliveries.forEach{inbox.dismiss(it)}
        }
    }
}

package com.yohaku.expensetracker

import android.graphics.*
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.travel.share.*
import com.yohaku.expensetracker.platform.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File

class TripPrintTest {
    @Test fun pagesAndPublishing()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?:context.cacheDir.path,"travel-f-products")
        root.mkdirs()
        val source=File(root,"art.png")
        val image=Bitmap.createBitmap(700,450,Bitmap.Config.ARGB_8888)
        val c=Canvas(image)
        c.drawColor(Color.rgb(174,217,225))
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color=Color.rgb(248,218,123);c.drawCircle(158f,166f,81f,paint)
        for(i in 0..3){
            paint.color=Color.rgb(100-i*22,160-i*20,181-i*21)
            c.drawOval(RectF(140f*i-210,210f+28*i,800f+130*i,660f),paint)
        }
        source.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()
        val host=object:StaticHost{
            var index=StaticHost.Index("0",emptyMap(),emptySet(),50000000,true,true)
            var fail=false
            override suspend fun current()=index
            override suspend fun upload(version:String,file:StaticResource,content:File):String{check(!fail);return file.sha256}
            override suspend fun switch(expected:String,paths:Map<String,StaticResource>,retired:Set<String>){
                require(expected==index.generation)
                index=index.copy(generation=(expected.toInt()+1).toString(),paths=paths,retired=retired)
            }
        }
        val publisher=StaticPublisher(host)
        var first=""
        for(layout in listOf("magazine","journal","objects")){
            val rows=listOf(Panel("cover","北海道の冬","02/10   ·   02/11   ·   02/12"),
                Panel("section","小樽を歩く"),Panel("row","小樽運河","09:37","北運河から旧倉庫群まで  ·  60 min"),
                Panel("photo","2030-02-10",image=source),Panel("ticket","小樽駅 → 札幌駅","14:00","14:33   ·   快速エアポート"),
                Panel("section","経路の概略"),Panel("route","小樽運河","1"),Panel("route","小樽市総合博物館 運河館","2"),
                Panel("section","宿泊と予約"),Panel("ticket","札幌の宿","15:30","2030-02-10  ～  2030-02-13"),
                Panel("link","Google Maps",detail="小樽駅",url="https://www.google.com/maps/search/?api=1&query=Otaru"),
                Panel("section","旅の記録"),Panel("stamp","札幌市"),Panel("bar","¥12,000","02-10",value=.65f))
            val product=Booklet(Publication(layout,true,"北海道の冬","2030-02-08   /   R7",rows,emptyList()),File(root,layout)).draw()
            assertTrue(product.images.size>=3)
            val site=product.frozen
            val available=host.index
            host.index=available.copy(availableBytes=0)
            assertTrue(runCatching{publisher.publish(site)}.isFailure)
            assertEquals(available.paths,host.index.paths)
            host.index=available
            host.fail=true
            val previous=host.index
            assertTrue(runCatching{publisher.publish(site)}.isFailure);assertEquals(previous,host.index)
            host.fail=false
            publisher.publish(site);val published=host.index;publisher.publish(site);assertEquals(published,host.index)
            if(first=="")first=site.manifest.version
            assertTrue(host.index.paths.containsKey(first+"/index.html"))
        }
        publisher.withdraw(first)
        assertFalse(host.index.paths.containsKey(first+"/index.html"))
        assertTrue(host.index.paths.isNotEmpty())
    }
}

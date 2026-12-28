package com.yohaku.expensetracker.data.travel

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** A derived device cache. No account keys, locations or forecast responses in the book/archive. */
internal class ForecastCache(context:Context,key:String) {
    private val digest=MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).toHexString()
    private val file=AtomicFile(File(context.cacheDir,"forecast-$digest"))
    @Serializable private data class Cached(val code:Int?,val high:Double?,val low:Double?,val rain:Int?,
        val hours:List<Pair<String,Double?>>,val at:Long,val until:Long,val precipitation:List<Int?> = emptyList())
    fun read():Forecast? {
        if(!file.baseFile.exists())return null
        val data=try{planJson.decodeFromString<Cached>(file.readFully().decodeToString())}
            catch(_:java.io.IOException){return null}
            catch(_:IllegalArgumentException){file.delete();return null}
        return with(data){Forecast(code,high,low,rain,hours,Instant.ofEpochMilli(at),Instant.ofEpochMilli(until),precipitation)}
    }
    fun write(f:Forecast) {
        val record=with(f){Cached(code,high,low,rain,hours,fetched.toEpochMilli(),expires.toEpochMilli(),precipitation)}
        val output=file.startWrite()
        try{
            output.write(planJson.encodeToString(record).toByteArray())
            file.finishWrite(output)
        }catch(e:Throwable){file.failWrite(output);throw e}
    }
}

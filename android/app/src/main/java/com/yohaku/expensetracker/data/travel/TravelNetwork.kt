package com.yohaku.expensetracker.data.travel

import android.content.Context
import com.yohaku.expensetracker.data.travel.transit.Shiokaze
import okhttp3.HttpUrl.Companion.toHttpUrl
import android.content.pm.PackageManager
import com.yohaku.expensetracker.BuildConfig
import com.yohaku.expensetracker.data.travel.usage.TravelMeter
import com.yohaku.expensetracker.domain.travel.*
import java.security.MessageDigest
import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject

class TravelHttpError(val code:Int,val status:String):Exception("HTTP $code")
internal class FeedRedirect(val location:HttpUrl):Exception("GTFS redirect")
internal fun interface Transport {
    fun fetch(request:Request,cost:UsageCharge):ByteArray
}
internal class TravelNetwork(private val context:Context):Transport {
    override fun fetch(request:Request,cost:UsageCharge):ByteArray {
        val url=request.url
        require(url.isHttps)
        val target=when(cost.sku.method) {
            "GTFS"->url.host.also {
                require(request.method=="GET" && request.headers.size==0)
                val id=url.queryParameter("uid")
                require(url.toString()==Shiokaze.source || id!=null && url.toString()==Shiokaze.download(id) ||
                    Shiokaze.isArchive(url,url.pathSegments.getOrNull(2).orEmpty()))
            }
            "PHOTO_BYTES"->url.host.also{require(it.endsWith(".googleusercontent.com"))}
            "FORECAST"->"api.open-meteo.com"
            "ROUTE","MATRIX"->"routes.googleapis.com"
            else->"places.googleapis.com"
        }
        require(url.host==target)
        val call=if(cost.sku.google) {
            val key=if(target=="routes.googleapis.com")BuildConfig.TRAVEL_ROUTES else BuildConfig.TRAVEL_PLACES
            require(key.isNotEmpty()){"服务未配置 / 未設定です"}
            val pkg=context.packageName
            val cert=context.packageManager.getPackageInfo(pkg,PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo!!.apkContentsSigners.single().toByteArray()
            request.newBuilder().header("X-Goog-Api-Key",key).header("X-Android-Package",pkg)
                .header("X-Android-Cert",MessageDigest.getInstance("SHA-1").digest(cert).toHexString().uppercase()).build()
        }else request
        var redirect:HttpUrl?=null
        val bytes=TravelMeter.get(context).call(cost){
            client.newCall(call).execute().use{response->
                if(cost.sku==Sku.GTFS && response.code==302 && url.queryParameter("uid")!=null){
                    val uid=url.queryParameter("uid")!!
                    require(url.toString()==Shiokaze.download(uid))
                    redirect=requireNotNull(response.header("Location")).toHttpUrl().also{require(Shiokaze.isArchive(it,uid))}
                    return@use byteArrayOf()
                }
                if(!response.isSuccessful){
                    val reason=runCatching{JSONObject(response.peekBody(4096).string()).getJSONObject("error").getString("status")}.getOrDefault("")
                    throw TravelHttpError(response.code,reason)
                }
                val body=requireNotNull(response.body)
                require(body.contentLength()<8_000_000)
                require(!body.source().request(8_000_000))
                body.bytes()
            }
        }
        redirect?.let{throw FeedRedirect(it)}
        return bytes
    }
    companion object {
        private val client=OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false)
            .callTimeout(20,java.util.concurrent.TimeUnit.SECONDS).build()
    }
}
internal fun Transport.json(url:String,charge:UsageCharge,post:JSONObject?=null,mask:String?=null):JSONObject {
    val request=Request.Builder().url(url)
    post?.let{request.post(it.toString().toRequestBody("application/json".toMediaType()))}
    mask?.let{request.header("X-Goog-FieldMask",it)}
    return JSONObject(fetch(request.build(),charge).decodeToString())
}
internal fun JSONObject.items(key:String):List<JSONObject> {
    val rows=optJSONArray(key)?:return emptyList()
    return List(rows.length()){rows.getJSONObject(it)}
}
internal fun GeoPoint.json()=JSONObject().put("latitude",lat).put("longitude",lon)
internal fun JSONObject.point()=GeoPoint(getDouble("latitude"),getDouble("longitude"))

package com.yohaku.expensetracker.ui.features.travel

import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.yohaku.expensetracker.data.travel.share.FrozenSite

/** Render the exported bytes under a private, non-routable origin. No file or network access. */
@Composable internal fun FrozenPreview(site:FrozenSite){
    val origin="https://travel.invalid/"
    AndroidView(
        modifier=Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp-176).coerceAtLeast(260).dp),
        factory={context->WebView(context).apply{
            settings.apply{
                javaScriptEnabled=false
                allowFileAccess=false
                allowContentAccess=false
                blockNetworkLoads=true
                cacheMode=WebSettings.LOAD_NO_CACHE
            }
            isLongClickable=false
            setOnLongClickListener{true}
            webViewClient=object:WebViewClient(){
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=true
                override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse?{
                    if(request.isForMainFrame&&request.url.scheme=="data")return null
                    val uri=request.url.toString()
                    val name=uri.removePrefix(origin)
                    val file=site.files[name]
                    if(uri==origin+name&&file!=null&&name.endsWith(".jpg"))return WebResourceResponse("image/jpeg",null,file.inputStream())
                    return WebResourceResponse("text/plain","utf-8",null)
                }
            }
            loadDataWithBaseURL(origin,site.files.getValue("index.html").readText(),"text/html","UTF-8",null)
        }},
        onRelease={it.destroy()},update={}
    )
}

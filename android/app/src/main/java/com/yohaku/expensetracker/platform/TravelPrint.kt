package com.yohaku.expensetracker.platform

import android.os.*
import android.print.*
import com.yohaku.expensetracker.data.travel.share.Product
import kotlinx.coroutines.*

internal class TravelPrint(private val product:Product):PrintDocumentAdapter(){
    private val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
    override fun onLayout(oldAttributes:PrintAttributes?,newAttributes:PrintAttributes,cancellationSignal:CancellationSignal,
        callback:LayoutResultCallback,extras:Bundle?){
        if(cancellationSignal.isCanceled)callback.onLayoutCancelled()
        else callback.onLayoutFinished(PrintDocumentInfo.Builder(product.pdf.name).setPageCount(product.images.size)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(),oldAttributes!=newAttributes)
    }
    override fun onWrite(pages:Array<out PageRange>,destination:ParcelFileDescriptor,signal:CancellationSignal,callback:WriteResultCallback){
        scope.launch{
            try{
                val indices=product.images.indices.filter{i->pages.any{i in it.start..it.end}}
                withContext(Dispatchers.IO){
                    ParcelFileDescriptor.AutoCloseOutputStream(destination).use{out->
                        if(indices.size==product.images.size)product.pdf.inputStream().use{it.copyTo(out)}
                        else { val document=android.graphics.pdf.PdfDocument();try{
                            indices.forEach{i->
                                if(signal.isCanceled)return@forEach
                                val page=document.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595,842,i+1).create())
                                val image=android.graphics.BitmapFactory.decodeFile(product.images[i].path)
                                page.canvas.drawBitmap(image,null,android.graphics.Rect(0,0,595,842),null)
                                document.finishPage(page)
                                image.recycle()
                            }
                            if(!signal.isCanceled)document.writeTo(out)
                            }finally{document.close()}
                        }
                    }
                }
                if(signal.isCanceled)callback.onWriteCancelled()else callback.onWriteFinished(indices.map{PageRange(it,it)}.toTypedArray())
            }catch(e:Exception){if(signal.isCanceled)callback.onWriteCancelled()else callback.onWriteFailed(e.message)}
        }
    }
    override fun onFinish(){scope.cancel()}
}

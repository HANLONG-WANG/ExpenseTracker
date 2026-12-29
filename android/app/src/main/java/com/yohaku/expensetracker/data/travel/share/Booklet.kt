package com.yohaku.expensetracker.data.travel.share

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.*
import java.io.*
import java.util.Locale

data class Product(val pdf:File,val images:List<File>,val risks:List<String>,val frozen:FrozenSite)
internal data class PageLink(val top:Float,val bottom:Float,val url:String)

/** One 3× print surface at a time. PDF image streams are the actual reviewed pages. */
internal class Booklet(private val book:Publication,private val dir:File){
    private val journal=book.template=="journal"
    private val objects=book.template=="objects"
    private fun color(a:String,b:String,c:String)=Color.parseColor("#"+if(journal)b else if(objects)c else a)
    private val ink=color("103e37","393931","254862")
    private val paper=color("fffef8","fffaea","f1f6fb")
    private val accent=color("ad4427","af392f","076884")
    private val tint=color("e0ebdd","f2e3b9","cfeaf0")
    private val sun=color("ee9866","da674b","f7b734")
    private val margin=40f
    private val width=515
    private val pages=mutableListOf<File>()
    private val links=mutableListOf<MutableList<PageLink>>()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private lateinit var canvas:Canvas
    private lateinit var surface:Bitmap
    private var y=0f
    private fun textPaint(size:Float,color:Int,strong:Boolean=false)=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{
        textSize=size;this.color=color
        textLocale=if(book.ja)Locale.JAPAN else Locale.SIMPLIFIED_CHINESE
        typeface=Typeface.create(if(objects)"sans-serif-medium" else if(journal)"sans-serif" else "serif",if(strong)Typeface.BOLD else Typeface.NORMAL)
    }
    private fun label(text:String,x:Float,y:Float,size:Float=12f,color:Int=ink,bold:Boolean=false){
        val p=textPaint(size,color,bold)
        canvas.drawText(text,x,y,p)
    }
    private fun block(text:String,w:Int,size:Float,color:Int,bold:Boolean=false)=StaticLayout.Builder.obtain(text,0,text.length,textPaint(size,color,bold),w)
        .setIncludePad(false).setLineSpacing(2f,1f).build()
    private fun put(value:StaticLayout,x:Float,top:Float){
        canvas.save();canvas.translate(x,top);value.draw(canvas);canvas.restore()
    }
    private fun rect(x:Float,top:Float,r:Float,b:Float,color:Int,radius:Float=0f){
        paint.color=color
        canvas.drawRoundRect(x,top,r,b,radius,radius,paint)
    }
    private fun circle(x:Float,top:Float,r:Float,color:Int){paint.color=color;canvas.drawCircle(x,top,r,paint)}
    private fun page(){
        if(::surface.isInitialized)finish()
        require(pages.size<120){"超过 120 页，请缩小范围 / 120ページを超えました。範囲を絞ってください"}
        links.add(mutableListOf())
        surface=Bitmap.createBitmap(1785,2526,Bitmap.Config.ARGB_8888)
        canvas=Canvas(surface);canvas.scale(3f,3f)
        canvas.drawColor(paper)
        if(journal){
            for(i in 0..30)rect(0f,60f+24*i,595f,60.45f+24*i,0x225e795b)
            rect(29f,0f,29.7f,842f,0x55c4553a)
            for(i in 0..17)circle(10f,40f+45*i,3.6f,0x42604c37)
        }
        if(objects)rect(36f,21f,166f,47f,ink,13f)
        label(if(journal)"Yohaku  /  旅の記録" else "Y O H A K U    /    "+(pages.size+1).toString().padStart(2,'0'),44f,39f,11f,if(objects)paper else ink,true)
        label(book.stamp,420f,39f,11f)
        if(!objects)rect(margin,53f,555f,54.3f,ink)
        rect(margin,793f,555f,794f,ink)
        label(book.stamp,margin,816f,11f)
        label((pages.size+1).toString().padStart(2,'0'),532f,817f,14f,accent,true)
        y=70f
    }
    private fun finish(){
        val file=File(dir,"page-${(pages.size+1).toString().padStart(3,'0')}.jpg")
        file.outputStream().buffered().use{check(surface.compress(Bitmap.CompressFormat.JPEG,96,it))}
        surface.recycle()
        pages+=file
    }
    private fun image(src:Bitmap,box:RectF,crop:Boolean){
        val scale=if(crop)maxOf(box.width()/src.width,box.height()/src.height) else minOf(box.width()/src.width,box.height()/src.height)
        val w=scale*src.width/2;val h=scale*src.height/2
        val cx=box.centerX();val cy=box.centerY()
        canvas.save()
        canvas.clipPath(Path().apply{val r=if(objects)22f else 0f;addRoundRect(box,r,r,Path.Direction.CW)})
        paint.color=Color.WHITE
        canvas.drawBitmap(src,null,RectF(cx-w,cy-h,cx+w,cy+h),paint)
        canvas.restore();src.recycle()
    }
    private fun decode(file:File)=ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)){decoder,info,_->
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSampleSize((maxOf(info.size.width,info.size.height)/1800).coerceAtLeast(1))
    }
    private fun landscape(left:Float,top:Float,right:Float,bottom:Float){
        canvas.save()
        canvas.clipRect(left,top,right,bottom)
        val scale=maxOf((right-left)/515f,(bottom-top)/390f)
        canvas.translate((left+right-515f*scale)/2,(top+bottom-390f*scale)/2)
        canvas.scale(scale,scale)
        canvas.clipRect(0f,0f,515f,390f)
        rect(0f,0f,515f,390f,tint)
        circle(if(objects)134f else 382f,108f,if(journal)49f else 66f,sun)
        fun hills(color:Int,vararg points:Pair<Int,Int>){
            paint.color=color
            canvas.drawPath(Path().apply{moveTo(0f,390f);points.forEach{lineTo(it.first.toFloat(),it.second.toFloat())};lineTo(515f,390f);close()},paint)
        }
        hills(color("84af9c","b6bc86","73becd"),0 to 187,72 to 157,142 to 192,237 to 62,365 to 211,516 to 123)
        hills(paper,0 to 221,166 to 160,237 to 62,304 to 141,277 to 129,255 to 161,234 to 123,212 to 141,179 to 182,516 to 243)
        hills(ink,0 to 127,137 to 221,270 to 178,376 to 243,516 to 167)
        rect(0f,261f,515f,390f,color("5a978b","769a89","3e99b1"))
        repeat(15){i->val x=(i*107%468).toFloat();rect(x,271f+i*8,x+56,272f+i*8,paper)}
        for(i in 0..9){
            val x=i*18f
            val h=58f+((i*37)%65)
            hills(ink,(x-23).toInt() to 390,x.toInt() to (390-h).toInt(),(x+27).toInt() to 390,515 to 390)
        }
        canvas.restore()
    }
    private fun cover(panel:Panel){
        val title=block(panel.title,475,if(objects)36f else 40f,ink,true)
        val date=block(panel.key,475,14f,accent)
        val credit=block(panel.detail,475,11f,ink)
        val h=title.height+date.height+credit.height
        require(h<=380){"封面过长，请缩短标题或日期 / 表紙のタイトルまたは日付を短くしてください"}
        val box=when{
            journal->RectF(60f,107f,535f,683f-h)
            objects->RectF(40f,120f+title.height,555f,695f-credit.height-date.height)
            else->RectF(0f,135f+title.height+date.height,595f,717f-credit.height)
        }
        canvas.save()
        if(journal){
            canvas.rotate(-2f,297f,315f)
            rect(48f,94f,547f,box.bottom+18,Color.WHITE)
        }
        if(objects)canvas.clipPath(Path().apply{addRoundRect(box,32f,32f,Path.Direction.CW)})
        if(panel.image==null)landscape(box.left,box.top,box.right,box.bottom)else image(decode(panel.image),box,true)
        if(journal)rect(212f,84f,366f,114f,0xbcd9b773.toInt())
        canvas.restore()
        val textTop=if(journal)box.bottom+54 else 78f
        put(title,48f,textTop)
        put(date,48f,if(objects)box.bottom+14 else textTop+title.height+10)
        if(panel.detail.isNotEmpty())put(credit,48f,770f-credit.height)
        y=800f
    }
    private fun photo(row:Panel,src:Bitmap,proof:Boolean){
        val detail=block(listOf(row.title,row.detail).filter{it.isNotEmpty()}.joinToString("  ·  "),width-14,11f,ink)
        val h=if(proof)590f else if(journal)283f else if(objects)245f else 305f
        if(y+h+detail.height+25>780)page()
        if(journal)rect(39f,y,555f,y+h+detail.height+14,Color.WHITE)
        val box=RectF(if(journal)50f else margin,y+6,if(journal)545f else 555f,y+h)
        image(src,box,false)
        if(row.title.isNotEmpty()||row.detail.isNotEmpty())put(detail,46f,y+h+3)
        y+=h+detail.height+24
    }
    private fun row(row:Panel,keep:Float=0f){
        val section=row.type=="section"
        val ticket=row.type=="ticket"
        val titleColor=if(ticket&&!journal)paper else ink
        val offset=if(row.key.isNotEmpty())95 else 14
        val w=width-offset-16
        val head=block(row.title,w,if(section)23f else if(ticket)18f else 16f,titleColor,true)
        val body=block(row.detail,w,13f,if(row.type=="link")accent else titleColor)
        val extra=if(row.detail.isEmpty())0 else body.height+5
        val h=head.height+extra+if(row.type=="bar")42f else 26f
        if(h>690){
            val limit=if(head.height>450)head.getLineStart(minOf(14,head.lineCount-1))else 0
            if(limit>0){
                row(row.copy(title=row.title.take(limit),detail=""))
                row(row.copy(title=row.title.drop(limit),key=""))
            }else{
                val n=body.getLineStart(minOf(12,body.lineCount-1))
                require(n>0)
                row(row.copy(detail=row.detail.take(n)))
                row(row.copy(title="…",key="",detail=row.detail.drop(n)))
            }
            return
        }
        if(y+h+keep>780)page()
        val top=y
        if(section){
            if(journal)rect(43f,y+23f,45f+head.getLineWidth(0)+16,y+39f,tint)
            else if(objects)circle(44f,y+26f,6f,sun)
            else rect(40f,y+9f,44f,y+h-10f,accent)
        }else if(ticket){
            rect(margin,y,555f,y+h,if(journal)tint else ink,if(objects)17f else 1f)
            for(x in listOf(margin,555f))circle(x,y+h/2,6f,paper)
        }else if(objects)rect(margin,y,555f,y+h,Color.WHITE,15f)
        else if(!journal)rect(margin,y+h,555f,y+h+.65f,0x5053736e)
        if(row.type=="route"){
            rect(64f,y,66f,y+h+3,accent)
            circle(65f,y+h/2,13f,ink)
            label(row.key,60f,y+h/2+4,11f,paper,true)
        }else if(row.key.isNotBlank())label(row.key,margin+12,y+27,15f,if(ticket&&!journal)paper else accent,true)
        if(row.type=="stamp"){
            canvas.save();canvas.rotate(-5f,365f,y+22)
            paint.color=accent;paint.style=Paint.Style.STROKE;paint.strokeWidth=1.8f
            canvas.drawOval(RectF(406f,y+3,530f,y+40),paint);paint.style=Paint.Style.FILL
            label(if(book.ja)"訪問済" else "已到访",445f,y+27,15f,accent,true)
            canvas.restore()
        }
        put(head,margin+offset,y+11)
        if(extra!=0)put(body,margin+offset,y+16+head.height)
        row.value?.let{rect(margin+offset,y+h-17,margin+offset+it*w,y+h-11,accent,3f)}
        if(row.url!=null)links.last()+=PageLink(top,top+h,row.url)
        y+=h+if(objects||ticket)9 else 3
    }
    fun draw():Product {
        dir.mkdirs()
        page()
        for((index,panel) in book.blocks.withIndex())when(panel.type){
            "section","sub"->{
                val next=book.blocks.drop(index+1).firstOrNull{it.type!="sub"}
                val need=when(next?.type){
                    "pdf"->645f
                    "photo"->if(journal)340f else if(objects)300f else 360f
                    null->0f
                    else->(block(next.title,400,18f,ink,true).height+block(next.detail,400,13f,ink).height+60f).coerceAtMost(560f)
                }
                row(panel,need+if(book.blocks.getOrNull(index+1)?.type=="sub")65f else 0f)
            }
            "cover"->cover(panel)
            "photo"->photo(panel,decode(panel.image!!),false)
            "pdf"->PdfRenderer(ParcelFileDescriptor.open(panel.image!!,ParcelFileDescriptor.MODE_READ_ONLY)).use{pdf->
                repeat(pdf.pageCount){i->pdf.openPage(i).use{p->
                    val scale=minOf(1500f/p.width,1750f/p.height)
                    val bitmap=Bitmap.createBitmap((p.width*scale).toInt(),(p.height*scale).toInt(),Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE);p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    photo(panel,bitmap,true)
                }}
            }
            else->row(panel)
        }
        finish()
        val file=File(dir,book.title.filterNot{it.isISOControl()||it in "/\\:*?<>|\""}.trim().take(60).ifBlank{"Yohaku"}+".pdf")
        writePdf(file,pages,links)
        return Product(file,pages,book.risks,freeze(dir,pages,book,links))
    }
}

/** Closed PDF vocabulary. Only JPEG pages and generated HTTPS map annotations are embedded. */
internal fun writePdf(file:File,pages:List<File>,links:List<List<PageLink>>){
    RandomAccessFile(file,"rw").use{out->
        out.setLength(0)
        val offsets=mutableListOf<Long>()
        fun obj(body:String){
            offsets+=out.filePointer
            out.writeBytes("${offsets.size} 0 obj\n$body\nendobj\n")
        }
        out.writeBytes("%PDF-1.4\n%âãÏÓ\n")
        obj("<< /Type /Catalog /Pages 2 0 R >>")
        obj("<< /Type /Pages /Count ${pages.size} /Kids [ "+pages.indices.joinToString(" "){"${3+it*3} 0 R"}+" ] >>")
        pages.forEachIndexed{i,page->
            val id=3+i*3
            val annotations=links[i].joinToString(" "){link->
                require(link.url.startsWith("https://www.google.com/maps/search/?api=1&query=")&&link.url.none{it in "()\\\r\n"})
                "<< /Type /Annot /Subtype /Link /Rect [40 ${842-link.bottom} 555 ${842-link.top}] /Border [0 0 0] /A << /S /URI /URI (${link.url}) >> >>"
            }
            obj("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /XObject << /P ${id+2} 0 R >> >> /Contents ${id+1} 0 R /Annots [$annotations] >>")
            val ops="q 595 0 0 842 0 0 cm /P Do Q\n"
            obj("<< /Length ${ops.length} >>\nstream\n${ops}endstream")
            offsets+=out.filePointer
            out.writeBytes("${id+2} 0 obj\n<< /Type /XObject /Subtype /Image /Width 1785 /Height 2526 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${page.length()} >>\nstream\n")
            page.inputStream().use{input->val buf=ByteArray(65536);while(true){val n=input.read(buf);if(n<0)break;out.write(buf,0,n)}}
            out.writeBytes("\nendstream\nendobj\n")
        }
        val start=out.filePointer
        out.writeBytes("xref\n0 ${offsets.size+1}\n0000000000 65535 f \n")
        offsets.forEach{out.writeBytes(it.toString().padStart(10,'0')+" 00000 n \n")}
        out.writeBytes("trailer\n<< /Size ${offsets.size+1} /Root 1 0 R >>\nstartxref\n$start\n%%EOF\n")
    }
}

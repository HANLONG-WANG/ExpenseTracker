package com.yohaku.expensetracker.data.travel.share

import com.yohaku.expensetracker.data.backup.BackupArchive
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.domain.travel.newKey
import java.io.File
import java.util.zip.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable data class StaticResource(val name:String,val bytes:Long,val sha256:String)
@Serializable data class StaticManifest(val version:String,val generatedAt:Long,val files:List<StaticResource>)
data class FrozenSite(val manifest:StaticManifest,val files:Map<String,File>,val zip:File)

private fun String.escape()=replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;")
internal fun freeze(dir:File,pages:List<File>,book:Publication,links:List<List<PageLink>>):FrozenSite{
    val html=File(dir,"index.html")
    val content=buildString{
        append("""<!doctype html><html lang="${if(book.ja)"ja" else "zh"}"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <meta name="robots" content="noindex,nofollow,noarchive"><meta name="referrer" content="no-referrer">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'">
            <title>${book.title.escape()}</title><style>body{margin:auto;max-width:860px;background:#eee}figure{position:relative;margin:0 0 12px}img{width:100%;display:block}a{position:absolute;left:6%;width:88%}@media print{figure{break-after:page;margin:0}}</style></head><body>""")
        pages.forEachIndexed{i,p->
            append("""<figure><img src="${p.name}" alt="${book.title.escape()} · ${i+1}">""")
            for(link in links[i])append("""<a rel="noreferrer noopener" aria-label="Google Maps" href="${link.url.escape()}" style="top:${link.top/8.42}%;height:${(link.bottom-link.top)/8.42}%"></a>""")
            append("</figure>")
        }
        append("</body></html>")
    }
    html.writeText(content)
    val files=(pages+html).associateBy{it.name}.toMutableMap()
    val version=newKey()
    val manifest=StaticManifest(version,System.currentTimeMillis(),files.values.map{StaticResource(it.name,it.length(),BackupArchive.sha256(it))})
    files["manifest.json"]=File(dir,"manifest.json").apply{writeText(commandJson.encodeToString(manifest))}
    val zip=File(dir,"Yohaku-static.zip")
    ZipOutputStream(zip.outputStream().buffered()).use{out->
        for((name,file) in files){
            out.putNextEntry(ZipEntry(name));file.inputStream().use{it.copyTo(out)};out.closeEntry()
        }
    }
    return FrozenSite(manifest,files,zip)
}

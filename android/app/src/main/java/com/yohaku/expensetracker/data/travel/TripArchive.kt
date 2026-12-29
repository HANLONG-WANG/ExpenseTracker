package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.data.backup.BackupArchive
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.*
import java.time.LocalDate
import java.util.zip.*

@Serializable data class TripScope(val notes:Set<String> = emptySet(),val references:Set<String> = emptySet(),
    val fields:Map<String,Set<String>> = emptyMap(),val assets:Set<String> = emptySet(),val risk:Boolean=false,
    val versions:Set<String> = emptySet(),val originalsConfirmed:Boolean=false)
@Serializable data class TripHeader(val name:String,val startDate:String,val endDate:String,val defaultZone:String,
    val budgetBasis:String,val currency:String,val budgetMinor:Long?,val members:List<String>,
    val cities:List<DestinationInfo>,val mode:String,val startTime:String?,val stay:Int?,val walk:Int?,val walking:String,
    val prep:Preparation,val places:List<PortablePlace>,val categories:Map<String,String>)
@Serializable data class DestinationInfo(val uid:String,val name:String,val country:String,val region:String,val zone:String)
@Serializable data class PortablePlace(val uid:String,val version:String,val fields:List<ProjectedField>,
    val favorite:Preference?=null,val tags:List<String> = emptyList(),val groups:List<String> = emptyList(),val delisted:Long?=null)
@Serializable data class TripAsset(val uid:String,val name:String,val mime:String,val bytes:Long,val sha256:String,
    val kind:String,val place:String?,val date:String?,val origin:String,val attribution:String,val uses:String,val text:Boolean=false)
@Serializable data class TripEdition(val uid:String,val reason:String,val name:String,val capturedAt:Long,val revision:Long,
    val dates:List<String>,val group:String?,val period:String,val part:String)
@Serializable data class TripEntry(val path:String,val bytes:Long,val sha256:String)
@Serializable data class TripManifest(val format:String="yohaku.trip",val formatVersion:Int=1,val minReader:Int=1,
    val requiredFeatures:List<String> = emptyList(),val tripUuid:String,val exportId:String,val exportedAt:Long,
    val baseRevision:Long,val baseRootHash:String?=null,val scope:TripScope,val selectedVersions:List<String>,
    val activeVersionUid:String=CURRENT,val entries:List<TripEntry>,val rootHash:String="")
data class TripPackage(val manifest:TripManifest,val header:TripHeader,val versions:Map<TripEdition,Itinerary>,
    val assets:List<TripAsset>,val blobs:Map<String,File>,val edits:Set<String>?=null,
    // Populated only from the sealed local input. Never serialized into an archive.
    internal val sentTitles:Map<String,String> = emptyMap()){
    val work get()=versions.entries.single{it.key.uid==manifest.activeVersionUid}.value
}

internal fun strictJson(bytes:ByteArray):JsonElement {
    val text=bytes.decodeToString(throwOnInvalidSequence=true)
    var depth=0
    var quoted=false
    var escape=false
    for(c in text)when{
        escape->escape=false
        quoted&&c=='\\'->escape=true
        c=='"'->quoted=!quoted
        quoted->Unit
        c=='['||c=='{'->require(++depth<=48)
        c==']'||c=='}'->require(--depth>=0)
    }
    val value=commandJson.parseToJsonElement(text)
    // The wire form is compact JSON. Re-encoding catches repeated keys, including escaped aliases.
    require(value.toString()==text)
    return value
}
internal inline fun <reified T> wire(value:T)=canonical(encoded(value)).toString().toByteArray()
internal fun TripManifest.root()=digest(JsonObject(encoded(this).jsonObject-"rootHash"))

object TripArchive {
    const val MIME="application/vnd.yohaku.trip+zip"
    const val LIMIT=512L*1024*1024
    private const val JSON_LIMIT=12*1024*1024L
    private val hash=Regex("[0-9a-f]{64}")
    private val key=Regex("[a-zA-Z0-9_:.\\-]{1,200}")
    private val entry=Regex("(?:trip|assets)\\.json|versions/[a-zA-Z0-9_:-]{1,180}\\.json|parts/[0-9a-f]{64}\\.json|blobs/[0-9a-f]{64}")
    fun write(source:TripPackage,file:File):TripManifest {
        val entries=linkedMapOf<String,TripEntry>()
        val json=linkedMapOf<String,ByteArray>()
        fun put(path:String,bytes:ByteArray) {
            require(entry.matches(path))
            json[path]=bytes
            entries[path]=TripEntry(path,bytes.size.toLong(),sha256(bytes.decodeToString()))
        }
        put("trip.json",wire(source.header))
        put("assets.json",wire(source.assets))
        for((v,p) in source.versions){
            val bytes=wire(p)
            val sha=sha256(bytes.decodeToString())
            put("parts/$sha.json",bytes)
            put("versions/${v.uid}.json",wire(v.copy(part=sha)))
        }
        for((id,blob) in source.blobs){
            require(hash.matches(id)&&BackupArchive.sha256(blob)==id)
            entries["blobs/$id"]=TripEntry("blobs/$id",blob.length(),id)
        }
        val body=source.manifest.copy(entries=entries.values.toList())
        val m=body.copy(rootHash=body.root())
        checkManifest(m)
        source.copy(manifest=m).validate()
        ZipOutputStream(file.outputStream().buffered()).use{zip->
            fun add(path:String,write:()->Unit){
                zip.putNextEntry(ZipEntry(path))
                write()
                zip.closeEntry()
            }
            add("manifest.json"){zip.write(wire(m))}
            for((name,bytes) in json)add(name){zip.write(bytes)}
            for((id,blob) in source.blobs)add("blobs/$id"){blob.inputStream().use{it.copyTo(zip)}}
        }
        require(file.length()<=LIMIT)
        return m
    }
    private fun checkManifest(m:TripManifest){
        require(m.format=="yohaku.trip"&&m.formatVersion==1&&m.minReader==1&&m.requiredFeatures.isEmpty()){
            "旅行包版本或必需功能不受支持 / 未対応の版または機能です"
        }
        require(key.matches(m.tripUuid)&&key.matches(m.exportId)&&m.baseRevision>0&&m.root()==m.rootHash)
        require(m.entries.size<=2048&&m.entries.distinctBy{it.path}.size==m.entries.size)
        require(m.entries.all{entry.matches(it.path)&&hash.matches(it.sha256)&&it.bytes in 1..(if(it.path.startsWith("blobs/"))99_999_999L else JSON_LIMIT)})
        require(m.entries.sumOf{it.bytes}<=LIMIT&&m.entries.filter{it.path.endsWith(".json")}.sumOf{it.bytes}<=JSON_LIMIT)
        require(m.activeVersionUid in m.selectedVersions&&m.selectedVersions.distinct()==m.selectedVersions)
    }
    private fun checkDirectory(file:File){
        // v1 is single-volume ZIP32 with no comment, encrypted entries or symbolic links.
        RandomAccessFile(file,"r").use{input->
            fun word()=java.lang.Short.reverseBytes(input.readShort()).toInt() and 65535
            fun number()=Integer.reverseBytes(input.readInt()).toLong() and 0xffffffffL
            val end=input.length()-22
            input.seek(end)
            require(number()==0x06054b50L&&number()==0L)
            val count=word()
            require(count==word()&&count in 4..2049)
            val size=number();val start=number()
            require(start+size==end&&word()==0)
            input.seek(start)
            repeat(count){
                val pos=input.filePointer
                require(number()==0x02014b50L)
                input.skipBytes(4)
                require((word() and 1)==0&&word() in listOf(0,8))
                input.skipBytes(16)
                val length=word();val extra=word();val comment=word()
                input.skipBytes(4)
                require(number() ushr 28 !=10L)
                val offset=number()
                val name=ByteArray(length).also(input::readFully)
                require(offset<start)
                input.seek(offset)
                require(number()==0x04034b50L)
                input.skipBytes(22)
                require(word()==length)
                input.skipBytes(2)
                require(name.contentEquals(ByteArray(length).also(input::readFully)))
                input.seek(pos+46+length+extra+comment)
            }
            require(input.filePointer==end)
        }
    }
    fun read(file:File,stage:File,cacheBlobs:Boolean=false):TripPackage = try{
        decode(file,stage,cacheBlobs)
    }catch(e:Exception){
        if(e !is IllegalArgumentException&&e !is java.time.DateTimeException&&e !is NoSuchElementException&&e !is IOException)throw e
        if(e.message?.contains(" / ")==true)throw e
        throw IllegalArgumentException("${file.name} · 旅行文件损坏或内容不符，请重新导出 / 旅のファイルが不正です。書き出し直してください",e)
    }
    private fun decode(file:File,stage:File,cacheBlobs:Boolean):TripPackage {
        require(file.length() in 1..LIMIT)
        checkDirectory(file)
        val folder=File(stage,uid())
        check(folder.mkdirs())
        try {
            return ZipFile(file).use{zip->
                require(zip.size() in 4..2049)
                val names=zip.entries().asSequence().map{it.name}.toList()
                require(names.distinct()==names)
                fun copy(path:String,max:Long,out:OutputStream){
                    val z=requireNotNull(zip.getEntry(path))
                    require(!z.isDirectory&&z.size in 1..max)
                    val crc=CRC32()
                    zip.getInputStream(z).use{input->
                        val buf=ByteArray(32768)
                        var total=0L
                        while(true){
                            val n=input.read(buf)
                            if(n<0)break
                            total+=n
                            require(total<=z.size)
                            crc.update(buf,0,n)
                            out.write(buf,0,n)
                        }
                        require(total==z.size&&crc.value==z.crc)
                    }
                }
                fun json(path:String,n:Long)=ByteArrayOutputStream().also{copy(path,n,it)}.toByteArray()
                val header=strictJson(json("manifest.json",1024*1024))
                require(header.jsonObject["formatVersion"]?.jsonPrimitive?.int==1){"需要更新余量才能打开 / アプリの更新が必要です"}
                val m=commandJson.decodeFromJsonElement<TripManifest>(header)
                checkManifest(m)
                require(names.toSet()==m.entries.map{it.path}.toSet()+"manifest.json")
                val data=mutableMapOf<String,JsonElement>()
                val blobs=mutableMapOf<String,File>()
                for((path,size,sha) in m.entries){
                    require(zip.getEntry(path).size==size)
                    if(path.startsWith("blobs/")){
                        require(path=="blobs/$sha")
                        // Never materialize entry paths, permissions, extra fields or links.
                        val blob=File.createTempFile("content-", ".bin",folder)
                        blob.outputStream().use{copy(path,size,it)}
                        require(BackupArchive.sha256(blob)==sha)
                        if(cacheBlobs){
                            val cached=File(stage,"checked-$sha")
                            check(blob.renameTo(cached))
                            blobs[sha]=cached
                        }else blobs[sha]=blob
                    }else{
                        val bytes=json(path,size)
                        require(sha256(bytes.decodeToString())==sha)
                        if(path.startsWith("parts/"))require(path=="parts/$sha.json")
                        data[path]=strictJson(bytes)
                    }
                }
                val trip=commandJson.decodeFromJsonElement<TripHeader>(data.getValue("trip.json"))
                val assets=commandJson.decodeFromJsonElement<List<TripAsset>>(data.getValue("assets.json"))
                val versions=m.selectedVersions.associate{v->
                    val meta=commandJson.decodeFromJsonElement<TripEdition>(data.getValue("versions/$v.json"))
                    require(meta.uid==v)
                    meta to commandJson.decodeFromJsonElement<Itinerary>(data.getValue("parts/${meta.part}.json"))
                }
                require(data.size==2+versions.size+versions.keys.distinctBy{it.part}.size)
                TripPackage(m,trip,versions,assets,blobs).also{it.validate();if(cacheBlobs||blobs.isEmpty())folder.delete()}
            }
        }catch(e:Throwable){folder.deleteRecursively();throw e}
    }
}

internal fun TripPackage.validate(){
    val h=header
    val m=manifest
    require(h.name.isNotBlank()&&h.members.size in 1..500&&h.members.distinct()==h.members&&(h.budgetMinor?:0)>=0)
    TripSettings(h.defaultZone,h.budgetBasis,mode=h.mode,startTime=h.startTime,walkLimit=h.walk,stayMinutes=h.stay,walking=h.walking).validate("")
    QuoteCurrency.valueOf(h.currency)
    require(h.cities.distinctBy{it.uid}==h.cities&&h.cities.all{it.name.isNotBlank()&&it.country.isNotBlank()})
    h.cities.forEach{checkZone(it.zone)}
    val dates=TravelDates(h.startDate,h.endDate)
    require(dates.days<=5000&&work.days.map{it.date}==dates.dates().map{it.toString()}.toList())
    h.prep.validate()
    require(!h.prep.enabled&&h.prep.reviewed.isEmpty()&&h.prep.items.all{c->c.order==null||work.orders.any{it.id==c.order}})
    require(assets.map{it.uid}.toSet()==m.scope.assets&&assets.distinctBy{it.uid}==assets&&assets.map{it.sha256}.toSet()==blobs.keys)
    require(assets.count{it.kind=="COVER"}<=1&&assets.all{
        it.attribution.isNotBlank()&&it.bytes==blobs[it.sha256]?.length()&&it.name.none{c->c=='/'||c=='\\'||c.isISOControl()}&&
            it.mime.matches(Regex("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+"))&&
            it.origin in setOf("USER","OWNER","MATERIAL","OPEN","GOOGLE_PLACES")&&
            "BACKUP" in it.uses.split(',')&&(it.origin!="GOOGLE_PLACES"||m.scope.risk)&&(!it.text||it.bytes<=1_000_000)
    })
    require(assets.isEmpty()||m.scope.originalsConfirmed)
    val files=assets.filter{it.kind!="COVER"}.map{it.uid}.toSet()
    require(h.places.distinctBy{it.version}==h.places)
    for(p in h.places){
        val selection=OutboundSelection(Use.TRIP,p.version,m.scope.fields[p.version].orEmpty(),m.scope.fields[p.version].orEmpty(),m.scope.risk)
        require(p.fields.all{it.path in allPlaceFields&&it.value.isNotBlank()&&"BACKUP" in it.uses.split(',')})
        require(TravelProjection.project(p.fields,selection).fields==p.fields&&p.fields.distinctBy{it.path}==p.fields)
        p.favorite?.validate()
        p.values().validate()
    }
    val locations=h.places.map{it.uid to it.version}.toSet()
    val placeIds=h.places.map{it.uid}.toSet()
    val cities=h.cities.map{it.uid}.toSet()
    require(assets.all{it.place==null||it.place in placeIds})
    require(m.scope.fields.all{(id,keys)->keys.isEmpty()||h.places.any{it.version==id}})
    fun place(id:String?,rev:String?)=require(if(id==null)rev==null else id to rev in locations)
    require(versions.keys.map{it.uid}==m.selectedVersions)
    for((edition,p) in versions){
        require(edition.dates.all{d->p.days.any{it.date==d}}&&p.facts.isEmpty()&&p.history.isEmpty())
        require(p.selected.all{(group,id)->versions.keys.any{it.group==group&&it.uid==id&&it.reason=="ALT"}})
        val orders=p.orders.associateBy{it.id}
        val segments=p.orders.flatMap{it.segments}.associateBy{it.id}
        val nodes=p.nodes.associateBy{it.id}
        val keys=orders.keys+segments.keys+nodes.keys+p.tickets.map{it.id}+p.moves.map{it.id}
        require(keys.size<=5000&&keys.size==p.orders.size+p.orders.sumOf{it.segments.size}+p.nodes.size+p.tickets.size+p.moves.size)
        require(keys.all{it.length in 1..240&&it.none{c->c.isISOControl()||c=='/'}})
        require(p.days.isNotEmpty()&&p.days.size<=5000&&p.days.zipWithNext().all{(a,b)->LocalDate.parse(a.date).plusDays(1).toString()==b.date})
        p.days.forEach{d->
            LocalDate.parse(d.date)
            d.start?.let{Stamp(d.date,it,d.zone).confirmed()}
            require(listOfNotNull(d.origin,d.destination).all{it.isEmpty()||it in placeIds}&&(d.city.isNullOrEmpty()||d.city in cities))
        }
        for(o in p.orders){
            require(o.state in setOf("PENDING","INTENT","CANCELLED")&&o.count>0&&o.type in setOf("MEAL","ENTRY","TRANSPORT","STAY","INSURANCE","PASS","OTHER"))
            require(o.id in m.scope.references||o.reference.isEmpty()&&o.phone.isEmpty()&&o.website.isEmpty()&&o.address.isEmpty()&&o.fields.isEmpty())
            require(o.id in m.scope.notes||o.terms.isEmpty()&&o.detail.isEmpty()&&o.note.isEmpty())
            o.original?.let{place(it.place,it.revision);require(it.photos.all(files::contains))}
            require(o.title.isNotBlank()&&o.people.all{it in h.members}&&o.assets.all{it in files})
            place(o.place,o.revision)
            o.stay?.let{require(TravelDates(it.checkIn.date,it.checkOut.date).nights in 1..5000&&it.checkOut.instant>it.checkIn.instant)}
            o.segments.forEach{s->
                place(s.origin,s.originRev);place(s.destination,s.destinationRev)
                require(s.state==null||s.state=="CANCELLED")
                require(s.arrive.instant>=s.depart.instant&&s.seats.keys.all{it in h.members})
            }
        }
        for(n in p.nodes){
            if(n.date.isNotBlank())LocalDate.parse(n.date)
            require(n.id in m.scope.notes||n.note.isEmpty())
            place(n.place,n.revision)
            require(n.exitPlace==null||n.exitPlace in placeIds)
            require((n.order==null||n.order in orders)&&(n.segment==null||orders[n.order]?.segments?.any{it.id==n.segment}==true)&&n.photos.all{it in files})
        }
        require(p.moves.all{it.transit.isEmpty()&&(!it.active||it.from in nodes&&it.to in nodes)&&(it.order==null||it.order in orders)})
        require(p.days.all{it.resumeAt==null&&it.resumeBefore==null&&(it.date in m.scope.notes||it.note.isEmpty())})
        require(p.tickets.all{t->
            (t.order==null||t.order in orders)&&t.uses.all{it.segment in segments&&it.member in h.members}&&
                t.proofs.all{it.page>0&&(it.member==null||it.member in h.members)&&(it.segment==null||it.segment in segments)}&&
                (t.id in m.scope.references||t.activation.isEmpty()&&t.url.isEmpty())&&(t.id in m.scope.notes||t.instructions.isEmpty())
        })
        require(p.tickets.all{it.state in setOf("CANDIDATE","VOID")&&it.activated==null&&it.uses.all{u->u.usedAt==null}&&it.account==null&&it.people.all(h.members::contains)&&it.segments.all(segments::containsKey)&&it.proofs.all{q->q.asset in files}})
        require(p.costs.all{c->(c.target in keys||c.target.startsWith("manual:")||c.target.startsWith("fee:")||c.cancelled)&&
            (c.category==null||c.category in h.categories)&&c.quote.portions.all{q->q.declared==0L&&q.paidDate==null&&
                (q.payer==null||q.payer in h.members)&&q.shares.keys.all{it in h.members}}})
        val stamps=p.nodes.flatMap{listOfNotNull(it.start,it.end,it.earliest,it.deadline)}+
            p.orders.flatMap{listOfNotNull(it.start,it.end,it.deadline,it.cancelBy,it.sale,it.stay?.checkIn,it.stay?.checkOut,it.stay?.latest,it.stay?.arrive,it.stay?.leave,it.stay?.drop,it.stay?.pickup)}+
            segments.values.flatMap{listOfNotNull(it.depart,it.arrive,it.meet,it.checkInOpens)}+
            p.moves.flatMap{listOfNotNull(it.departure,it.arrival)}+p.tickets.flatMap{listOfNotNull(it.start,it.end)}+
            p.costs.flatMap{it.quote.portions.mapNotNull{part->part.due}}
        stamps.forEach{it.confirmed()}
        require(p.costs.distinctBy{it.id}==p.costs&&p.costs.flatMap{it.quote.portions}.let{parts->parts.distinctBy{it.id}==parts})
        p.validatePlan()
    }
}

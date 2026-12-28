package com.yohaku.expensetracker.data.travel.transit

import com.yohaku.expensetracker.domain.csv.CsvParser
import com.yohaku.expensetracker.domain.travel.*
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.zip.ZipFile

object Shiokaze {
    const val publisher="岩宇地域公共交通活性化協議会"
    const val source="https://api.gtfs-data.jp/v2/organizations/gan-wu/feeds/shiokazeline"
    const val license="https://creativecommons.org/licenses/by/4.0/"
    const val initialId="8b2db3fe-6089-4420-816d-123eb1f76289"
    const val initialHash="3e7b8687e6c2c37ad48217e9728214e2184f01593afba08de9bff1d6edd1dbbb"

    private val uidPattern=Regex("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")
    fun download(id:String):String {
        require(uidPattern.matches(id))
        return "$source/files/feed.zip?uid=$id"
    }
    fun isArchive(url:okhttp3.HttpUrl,id:String)=uidPattern.matches(id) && url.isHttps && url.port==443 &&
        url.username.isEmpty() && url.password.isEmpty() && url.fragment==null &&
        url.host=="prodgtfsdatareposharedinfrasta-filebucketcdfcd6de-1qqhtsxlwh6la.s3.amazonaws.com" &&
        url.encodedPath=="/gan-wu/shiokazeline/$id/feed.zip"

    private class Row(val fields:Map<String,String>) {
        fun opt(k:String)=fields[k]?.takeUnless{it.isEmpty()}
        operator fun get(k:String)=requireNotNull(opt(k)){k}
        fun day(k:String)=LocalDate.parse(get(k),DateTimeFormatter.BASIC_ISO_DATE)
        fun seconds(k:String):Int {
            val parts=get(k).split(':').map{it.toInt()}
            require(parts.size==3 && parts[0] in 0..47 && parts[1] in 0..59 && parts[2] in 0..59)
            return parts[0]*3600+parts[1]*60+parts[2]
        }
    }
    private fun <T> List<Row>.unique(key:String,map:(Row)->T)=associate{it[key] to map(it)}.also{require(it.size==size)}
    private fun <T> List<Row>.ordered(key:String,map:(Row)->T):List<T> {
        val order=sortedBy{it[key].toInt()}
        require(order.zipWithNext().all{(a,b)->a[key].toInt()<b[key].toInt()})
        return order.map(map)
    }
    fun read(file:File):TransitFeed=ZipFile(file).use { zip ->
        val names=zip.entries().asSequence().map{it.name}.toList()
        require(names.size==names.distinct().size && zip.getEntry("frequencies.txt")==null)
        fun rows(name:String,optional:Boolean=false):List<Row> {
            val entry=zip.getEntry("$name.txt") ?: if(optional)return emptyList() else error(name)
            require(entry.size in 1..4_000_000)
            val data=zip.getInputStream(entry).use{it.readBytes()}
            require(java.util.zip.CRC32().apply{update(data)}.value==entry.crc)
            val lines=CsvParser.parse(CsvParser.decode(data,"UTF-8").first,',')
            val keys=lines.first()
            require(keys.distinct().size==keys.size)
            return lines.drop(1).map{require(it.size==keys.size);Row(keys.zip(it).toMap())}
        }
        val agency=rows("agency").single()
        require(agency["agency_id"]=="3000020014010" && agency["agency_name"]==publisher && agency["agency_timezone"]=="Asia/Tokyo")
        val info=rows("feed_info").single()
        val start=info.day("feed_start_date")
        val end=info.day("feed_end_date")
        require(end in start..start.plusYears(2))
        val stops=rows("stops").unique("stop_id") { s ->
            TransitStop(s["stop_id"],s["stop_name"],GeoPoint(s["stop_lat"].toDouble(),s["stop_lon"].toDouble()),
                s.opt("zone_id"),s.opt("parent_station"))
        }
        val routes=rows("routes").unique("route_id"){r ->
            require(r["route_type"]=="3" && r["agency_id"]==agency["agency_id"])
            r["route_long_name"]
        }
        require("しおかぜライン" in routes.values)
        val days=mutableMapOf<LocalDate,MutableSet<String>>()
        val services=mutableSetOf<String>()
        for(row in rows("calendar",true)) {
            val id=row["service_id"]
            require(services.add(id))
            var d=maxOf(start,row.day("start_date"))
            val last=minOf(end,row.day("end_date"))
            while(d<=last) {
                if(row[d.dayOfWeek.name.lowercase()]=="1")days.getOrPut(d){mutableSetOf()}.add(id)
                d=d.plusDays(1)
            }
        }
        for(row in rows("calendar_dates",true)) {
            val id=row["service_id"]
            val d=row.day("date")
            if(d !in start..end)continue
            when(row["exception_type"]) {
                "1" -> { services.add(id);days.getOrPut(d){mutableSetOf()}.add(id) }
                "2" -> days[d]?.remove(id)
                else -> error("exception_type")
            }
        }
        val shapes=rows("shapes",true).groupBy{it["shape_id"]}.mapValues{(_,v)->
            v.ordered("shape_pt_sequence"){p->ShapeVertex(GeoPoint(p["shape_pt_lat"].toDouble(),
                p["shape_pt_lon"].toDouble()),p.opt("shape_dist_traveled")?.toDouble())}
        }
        val calls=rows("stop_times").groupBy{it["trip_id"]}.mapValues { (_,v)->
            v.ordered("stop_sequence") { c ->
                require(c["stop_id"] in stops)
                TransitCall(c["stop_id"],c["stop_sequence"].toInt(),c.seconds("arrival_time"),c.seconds("departure_time"),
                    c.opt("pickup_type")?.toInt()?:0,c.opt("drop_off_type")?.toInt()?:0,c.opt("shape_dist_traveled")?.toDouble())
            }.also { t -> require(t.size>1 && t.all{it.arrival<=it.departure} && t.zipWithNext().all{(a,b)->a.departure<=b.arrival}) }
        }
        val runs=rows("trips").unique("trip_id"){r->
            require(r["route_id"] in routes && r["service_id"] in services)
            TransitRun(r["trip_id"],r["route_id"],r["service_id"],r.opt("shape_id"),calls.getValue(r["trip_id"]))
        }
        require(runs.isNotEmpty() && runs.keys==calls.keys && days.any{it.value.isNotEmpty()})
        val transfers=rows("transfers",true).map { x ->
            val type=x["transfer_type"].toInt()
            require(x["from_stop_id"] in stops && x["to_stop_id"] in stops && type in 0..3)
            val seconds=x.opt("min_transfer_time")?.toInt()
            require((type!=2 || seconds!=null) && (seconds?:0)>=0)
            TransitTransfer(x["from_stop_id"],x["to_stop_id"],type,seconds?:0,
                x.opt("from_route_id"),x.opt("to_route_id"),x.opt("from_trip_id"),x.opt("to_trip_id"))
        }
        val fares=rows("fare_attributes",true).unique("fare_id"){r->
            require(r["currency_type"]=="JPY")
            TransitFare(r["fare_id"],r["price"].toBigDecimal().longValueExact().also{require(it>=0)},
                r.opt("transfers")?.toInt(),r.opt("transfer_duration")?.toInt(),null,null,null)
        }
        val rules=rows("fare_rules",true).map { r ->
            fares.getValue(r["fare_id"]).copy(route=r.opt("route_id"),origin=r.opt("origin_id"),
                destination=r.opt("destination_id"),via=r.opt("contains_id"))
        }
        TransitFeed(info["feed_version"],start,end,ZoneId.of(agency["agency_timezone"]),stops,routes,days,
            runs.values.toList(),transfers,rules+fares.filterKeys{key->rules.none{it.key==key}}.values,shapes)
    }
}

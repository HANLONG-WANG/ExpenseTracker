package com.yohaku.expensetracker.data.travel.usage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.yohaku.expensetracker.BuildConfig
import com.yohaku.expensetracker.domain.travel.*
import java.io.File
import java.time.*
import java.util.UUID

data class UsageView(val sku:Sku,val day:UsageTotals,val month:UsageTotals,val limit:Int,val reset:Instant,
                     val checked:Instant?,val block:Block?,val masks:List<String>,val daily:Int?)
class UsageDenied(val reason:Block):IllegalStateException(reason.name)

/** Values are a release-time attestation, never a UI switch or a count restored from a book.
 * scope;SKU,fromEpoch,untilEpoch,unit,allDaily,thisDaily,thisMonthly,fullPeriodProof,enforced,isolated,mobileVerified;... */
class TravelMeter(file:File,private val config:String=BuildConfig.TRAVEL_LIMITS,
                  private val clock:Clock=Clock.systemUTC()) : AutoCloseable {
    private val scope=config.substringBefore(';').ifEmpty{"unconfigured"}
    private val policies=if(scope=="unconfigured")emptyMap() else config.split(';').drop(1)
        .groupBy{it.substringBefore(',')}.mapNotNull { (name,entries)->
            val sku=Sku.entries.find{it.name==name}?:return@mapNotNull null
            val v=entries.singleOrNull()?.split(',')?.takeIf{it.size==11}?:return@mapNotNull null
            try {
                sku to SupplierLimit(Instant.ofEpochSecond(v[1].toLong()),Instant.ofEpochSecond(v[2].toLong()),
                    v[3],v[4].toInt(),v[5].toInt(),v[6].toInt(),v[8].toBooleanStrict(),v[9].toBooleanStrict(),v[10].toBooleanStrict(),v[7].toBooleanStrict())
            }catch(_:IllegalArgumentException){null}catch(_:DateTimeException){null}
        }.toMap()
    private val channelCaps=policies.entries.groupBy{it.key.method}.mapValues{(_,rows)->
        rows.minOf{it.value.allocatedDaily}
    }
    private val db=SQLiteDatabase.openOrCreateDatabase(file,null).apply {
        execSQL("""CREATE TABLE IF NOT EXISTS calls(seq INTEGER PRIMARY KEY,scope TEXT,op TEXT,attempt INTEGER,
            sku TEXT,method TEXT,mask TEXT,at INTEGER,units INTEGER,status TEXT,UNIQUE(scope,op,attempt,sku))""")
        execSQL("CREATE INDEX IF NOT EXISTS period ON calls(scope,sku,at)")
        execSQL("CREATE TABLE IF NOT EXISTS settings(scope TEXT,sku TEXT,cap INTEGER,since INTEGER,PRIMARY KEY(scope,sku))")
        execSQL("CREATE TABLE IF NOT EXISTS verified(scope TEXT,sku TEXT,period TEXT,base INTEGER,watermark INTEGER,at INTEGER,PRIMARY KEY(scope,sku,period))")
    }
    // Called once when the app process opens the installation store. No socket may be opened
    // before IN_FLIGHT, so only abandoned RESERVED attempts are known never to have been sent.
    private fun recover(){
        transaction{
            db.execSQL("UPDATE calls SET status='UNKNOWN' WHERE status='IN_FLIGHT'")
            db.execSQL("UPDATE calls SET status='RELEASED' WHERE status='RESERVED'")
        }
    }
    override fun close()=db.close()
    private fun <T> transaction(f:()->T):T {
        db.beginTransaction()
        try {return f().also{db.setTransactionSuccessful()}}finally{db.endTransaction()}
    }
    private fun namespace(s:Sku)=if(s.google)scope else s.method
    private fun int(sql:String,vararg args:String)=db.rawQuery(sql,arrayOf(*args)).use{
        if(it.moveToFirst()&&!it.isNull(0))it.getInt(0) else null
    }
    fun limit(s:Sku,cap:Int)=transaction {
        require(cap in 0..requireNotNull(s.monthly))
        prepare(s)
        db.execSQL("UPDATE settings SET cap=? WHERE scope=? AND sku=?",arrayOf<Any>(cap,namespace(s),s.name))
    }
    private fun prepare(s:Sku) {
        db.execSQL("INSERT OR IGNORE INTO settings VALUES(?,?,?,?)",arrayOf<Any>(namespace(s),s.name,s.monthly?:0,clock.millis()))
    }
    fun confirm(s:Sku,month:Int,day:Int)=transaction {
        require(day in 0..month && month<=requireNotNull(s.monthly) && s.google)
        val now=clock.instant()
        val period=UsagePeriod.at(now)
        val prior=view(UsageCharge(s),now)
        // A late console reading may not erase local use or previously reconciled units.
        require(prior.block!=Block.CLOCK && day>=prior.day.used &&
            month>=prior.month.used+(day-prior.day.used))
        for((bucket,value) in listOf(period.day.toString() to day,period.monthStart.toString() to month)){
            val key=namespace(s)
            // Explicit confirmation covers all completed attempts up to this transaction only.
            require(int("SELECT count(*) FROM calls WHERE scope=? AND sku=? AND status IN ('RESERVED','IN_FLIGHT')",key,s.name)==0)
            db.execSQL("INSERT OR REPLACE INTO verified VALUES(?,?,?,?,(SELECT coalesce(max(seq),0) FROM calls),?)",
                arrayOf<Any>(key,s.name,bucket,value,clock.millis()))
        }
    }
    fun views()=transaction {Sku.entries.map{view(UsageCharge(it),clock.instant())}}
    private fun view(c:UsageCharge,now:Instant):UsageView {
        val s=c.sku
        prepare(s)
        val key=namespace(s)
        val pt=UsagePeriod.at(now)
        val forecast=s==Sku.FORECAST
        val cap=int("SELECT cap FROM settings WHERE scope=? AND sku=?",key,s.name)!!
        val policy=policies[s]
        var checked=policy?.verified
        fun totals(from:Instant,bucket:String):UsageTotals {
            var base=if(s.monthly==null || int("SELECT count(*) FROM settings WHERE scope=? AND sku=? AND since<=?",key,s.name,from.toEpochMilli().toString())==1)0 else null
            var watermark=0L
            db.rawQuery("SELECT base,watermark,at FROM verified WHERE scope=? AND sku=? AND period=?",arrayOf(key,s.name,bucket)).use {
                if(it.moveToFirst()){base=it.getInt(0);watermark=it.getLong(1);checked=Instant.ofEpochMilli(it.getLong(2))}
            }
            return db.rawQuery("""SELECT sum(status!='RESERVED'),sum(CASE WHEN status!='RESERVED' THEN units END),
                sum(CASE WHEN status='RESERVED' THEN units END),sum(CASE WHEN seq<=? AND status!='RESERVED' THEN units END)
                FROM calls WHERE scope=? AND sku=? AND at>=? AND status!='RELEASED'""",
                arrayOf(watermark.toString(),key,s.name,from.toEpochMilli().toString())).use{
                it.moveToFirst();UsageTotals(it.getInt(0),it.getInt(1),it.getInt(2),base,it.getInt(3))
            }
        }
        val month=totals(if(forecast)now.minusSeconds(31*86400)else pt.monthStart,pt.monthStart.toString())
        val day=totals(if(forecast)now.minusSeconds(86400)else pt.day.atStartOfDay(UsagePeriod.pacific).toInstant(),pt.day.toString())
        val trusted=int("SELECT count(*) FROM calls WHERE scope=? AND at>?",key,now.toEpochMilli().toString())==0
        val block=when {
            s==Sku.GTFS || s==Sku.PHOTO_BYTES ->null
            s==Sku.MAP ->if(BuildConfig.TRAVEL_MAPS)null else Block.CONFIGURATION
            !trusted ->Block.CLOCK
            forecast ->if(month.used+c.units>cap)Block.MONTHLY else forecastWindows.firstOrNull{(seconds,rule)->
                totals(now.minusSeconds(seconds),"").used+c.units>rule.first
            }?.second?.second
            else ->checkGoogleUsage(c,policy,now,day,month,cap,true,trusted)
        }
        val total=if(policy!=null && s.google)Sku.entries.filter{it.method==s.method}.sumOf{tier->
            val date=pt.day.toString()
            int("""SELECT coalesce((SELECT base FROM verified WHERE scope=? AND sku=? AND period=?),0)
                + coalesce(sum(units),0) FROM calls WHERE scope=? AND sku=? AND at>=? AND status!='RELEASED'
                AND seq>coalesce((SELECT watermark FROM verified WHERE scope=? AND sku=? AND period=?),0)""",
                key,tier.name,date,key,tier.name,pt.day.atStartOfDay(UsagePeriod.pacific).toInstant().toEpochMilli().toString(),
                key,tier.name,date)?:0
        } else 0
        val methodLimit=channelCaps[s.method]
        val shared=if(methodLimit!=null && total.toLong()+c.units>methodLimit)Block.DAILY else null
        val masks=db.rawQuery("""SELECT mask,count(*),sum(units) FROM calls WHERE scope=? AND sku=? AND at>=?
            AND status NOT IN ('RESERVED','RELEASED') GROUP BY mask""",arrayOf(key,s.name,
            (if(forecast)now.minusSeconds(31*86400)else pt.monthStart).toEpochMilli().toString())).use{
            buildList{while(it.moveToNext())add(it.getString(0)+" × "+it.getInt(1)+" · "+it.getInt(2))}
        }
        return UsageView(s,day,month,minOf(cap,policy?.allocatedMonthly?:cap),pt.monthEnd,checked,block?:shared,masks,methodLimit)
    }

    fun reserve(charges:List<UsageCharge>,op:String,attempt:Int=1)=transaction {
        require(charges.isNotEmpty() && charges.distinctBy{it.sku}.size==charges.size && attempt>0)
        val now=clock.instant()
        for(c in charges) {
            val s=c.sku
            view(c,now).block?.let{throw UsageDenied(it)}
            check(int("SELECT count(*) FROM calls WHERE scope=? AND op=? AND attempt=? AND sku=?",namespace(s),op,attempt.toString(),s.name)==0)
            db.execSQL("INSERT INTO calls(scope,op,attempt,sku,method,mask,at,units,status) VALUES(?,?,?,?,?,?,?,?,'RESERVED')",
                arrayOf<Any>(namespace(s),op,attempt,s.name,s.method,c.fields.sorted().joinToString(","),now.toEpochMilli(),c.units))
        }
    }
    fun transition(op:String,attempt:Int,status:String)=transaction {
        val prior=when(status){"RELEASED","IN_FLIGHT"->"RESERVED";"SENT","UNKNOWN"->"IN_FLIGHT";else->error(status)}
        val args=arrayOf(op,attempt.toString(),prior,scope)
        val filter="op=? AND attempt=? AND status=? AND (scope=? OR method IN ('FORECAST','GTFS','PHOTO_BYTES'))"
        if(status=="IN_FLIGHT") {
            val now=clock.instant()
            db.rawQuery("SELECT sku FROM calls WHERE $filter",args).use{rows->
                while(rows.moveToNext()){
                    val s=Sku.valueOf(rows.getString(0))
                    if(s.google && s.monthly!=null && policies[s]?.sufficient(s,now)!=true)throw UsageDenied(Block.CONFIGURATION)
                }
            }
            val start=UsagePeriod.at(now).day.atStartOfDay(UsagePeriod.pacific).toInstant()
            if(int("SELECT count(*) FROM calls WHERE $filter AND (at<? OR at>?)",*args,start.toEpochMilli().toString(),now.toEpochMilli().toString())!=0)
                throw UsageDenied(Block.CLOCK)
        }
        val values=android.content.ContentValues().apply{put("status",status);if(status=="IN_FLIGHT")put("at",clock.millis())}
        check(db.update("calls",values,filter,args)>0)
    }
    fun <T> call(cost:UsageCharge,op:String=UUID.randomUUID().toString(),attempt:Int=1,send:()->T):T {
        reserve(listOf(cost),op,attempt)
        try{transition(op,attempt,"IN_FLIGHT")}catch(e:Exception){transition(op,attempt,"RELEASED");throw e}
        val value=try{send()}catch(e:Throwable){transition(op,attempt,"UNKNOWN");throw e}
        transition(op,attempt,"SENT")
        return value
    }
    companion object {
        @Volatile private var instance:TravelMeter?=null
        fun get(context:Context)=instance?:synchronized(this){
            instance?:TravelMeter(File(context.noBackupFilesDir,"travel-usage.db")).also{it.recover();instance=it}
        }
    }
}

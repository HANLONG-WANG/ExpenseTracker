package com.yohaku.expensetracker.data.travel.usage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.yohaku.expensetracker.BuildConfig
import com.yohaku.expensetracker.domain.travel.*
import java.io.File
import java.time.*
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class UsageView(val sku:Sku,val day:UsageTotals,val month:UsageTotals,val limit:Int,val reset:Instant,
                     val checked:Instant?,val block:Block?,val masks:List<String>) {
    val remaining get()=when{
        sku.monthly==null->null
        sku.estimate->(sku.monthly-month.used).coerceAtLeast(0)
        else->month.remaining(limit)
    }
    val warningThreshold get()=sku.estimate && sku.monthly!=null && month.used>=sku.monthly*9/10
}
class UsageDenied(val reason:Block):IllegalStateException(reason.name)

class TravelMeter(file:File,private val clock:Clock=Clock.systemUTC(),
                  private val placesEnabled:Boolean=BuildConfig.TRAVEL_PLACES.isNotBlank(),
                  private val routesEnabled:Boolean=BuildConfig.TRAVEL_ROUTES.isNotBlank()) : AutoCloseable {
    private val changes=MutableStateFlow(0)
    val revision:kotlinx.coroutines.flow.StateFlow<Int> get()=changes
    private val db=SQLiteDatabase.openOrCreateDatabase(file,null).apply {
        execSQL("""CREATE TABLE IF NOT EXISTS calls(seq INTEGER PRIMARY KEY,scope TEXT,op TEXT,attempt INTEGER,
            sku TEXT,method TEXT,mask TEXT,at INTEGER,units INTEGER,status TEXT,session TEXT,UNIQUE(scope,op,attempt,sku))""")
        if(rawQuery("SELECT * FROM calls LIMIT 0",null).use{it.getColumnIndex("session")<0})
            execSQL("ALTER TABLE calls ADD COLUMN session TEXT")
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
    // Keep the original installation ledger for Places. Keys and books never partition usage.
    private fun namespace(s:Sku)=when {
        s.routes->ROUTES_SCOPE
        s.google->GOOGLE_SCOPE
        else->s.method
    }
    private fun int(sql:String,vararg args:String)=db.rawQuery(sql,arrayOf(*args)).use{
        if(it.moveToFirst()&&!it.isNull(0))it.getInt(0) else null
    }
    fun limit(s:Sku,cap:Int)=transaction {
        require(s==Sku.FORECAST && cap in 0..requireNotNull(s.monthly))
        prepare(s)
        db.execSQL("UPDATE settings SET cap=? WHERE scope=? AND sku=?",arrayOf<Any>(cap,namespace(s),s.name))
    }
    private fun prepare(s:Sku) {
        db.execSQL("INSERT OR IGNORE INTO settings VALUES(?,?,?,?)",arrayOf<Any>(namespace(s),s.name,s.monthly?:0,clock.millis()))
    }
    fun confirm(s:Sku,month:Int,day:Int)=transaction {
        require(day in 0..month && s.estimate && s.monthly!=null)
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
    }.also { changes.update{it+1} }
    fun views(skus:Collection<Sku> = Sku.entries)=transaction {
        val now=clock.instant()
        skus.map{view(UsageCharge(it),now)}
    }
    private fun view(c:UsageCharge,now:Instant):UsageView {
        val s=c.sku
        prepare(s)
        val key=namespace(s)
        val pt=UsagePeriod.at(now)
        val forecast=s==Sku.FORECAST
        val cap=if(s.estimate)s.monthly?:0 else int("SELECT cap FROM settings WHERE scope=? AND sku=?",key,s.name)!!
        var checked:Instant?=null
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
            forecast && !trusted ->Block.CLOCK
            forecast ->if(month.used+c.units>cap)Block.MONTHLY else forecastWindows.firstOrNull{(seconds,rule)->
                totals(now.minusSeconds(seconds),"").used+c.units>rule.first
            }?.second?.second
            s.places && !placesEnabled || s.routes && !routesEnabled ->Block.CONFIGURATION
            s.monthly!=null && !trusted ->Block.CLOCK
            else ->null
        }
        val masks=db.rawQuery("""SELECT mask,count(*),sum(units) FROM calls WHERE scope=? AND sku=? AND at>=?
            AND status NOT IN ('RESERVED','RELEASED') GROUP BY mask""",arrayOf(key,s.name,
            (if(forecast)now.minusSeconds(31*86400)else pt.monthStart).toEpochMilli().toString())).use{
            buildList{while(it.moveToNext())add(it.getString(0)+" × "+it.getInt(1)+" · "+it.getInt(2))}
        }
        return UsageView(s,day,month,cap,pt.monthEnd,checked,block,masks)
    }

    fun reserve(charges:List<UsageCharge>,op:String,attempt:Int=1)=transaction {
        require(charges.isNotEmpty() && charges.distinctBy{it.sku}.size==charges.size && attempt>0)
        val now=clock.instant()
        for(c in charges) {
            val s=c.sku
            view(c,now).block?.let{throw UsageDenied(it)}
            check(int("SELECT count(*) FROM calls WHERE scope=? AND op=? AND attempt=? AND sku=?",namespace(s),op,attempt.toString(),s.name)==0)
            db.execSQL("INSERT INTO calls(scope,op,attempt,sku,method,mask,at,units,status,session) VALUES(?, ?, ?, ?, ?, ?, ?, ?, 'RESERVED',?)",
                arrayOf<Any?>(namespace(s),op,attempt,s.name,s.method,c.fields.sorted().joinToString(","),now.toEpochMilli(),c.units,c.session))
        }
    }
    fun transition(op:String,attempt:Int,status:String)=transaction {
        val prior=when(status){"RELEASED","IN_FLIGHT"->"RESERVED";"SENT","UNKNOWN"->"IN_FLIGHT";else->error(status)}
        val args=arrayOf(op,attempt.toString(),prior,ROUTES_SCOPE,GOOGLE_SCOPE)
        val filter="""op=? AND attempt=? AND status=? AND scope=CASE
            WHEN method IN ('ROUTE','MATRIX') THEN ?
            WHEN method IN ('FORECAST','GTFS','PHOTO_BYTES') THEN method
            ELSE ? END"""
        if(status=="IN_FLIGHT") {
            val now=clock.instant()
            val start=UsagePeriod.at(now).day.atStartOfDay(UsagePeriod.pacific).toInstant()
            if(int("SELECT count(*) FROM calls WHERE $filter AND (at<? OR at>?)",*args,start.toEpochMilli().toString(),now.toEpochMilli().toString())!=0)
                throw UsageDenied(Block.CLOCK)
        }
        if(status=="SENT"){
            // Successful session termination changes billed units, never the observed request count.
            // Abandoned, ID-only and uncertain calls keep their original conservative charge.
            db.rawQuery("SELECT sku,session FROM calls WHERE $filter AND method='DETAILS' AND session IS NOT NULL",args).use{rows->
                while(rows.moveToNext()){
                    val billed=when(Sku.valueOf(rows.getString(0))){
                        Sku.DETAILS_REVIEWS->0
                        Sku.DETAILS_BASE->12
                        else->continue
                    }
                    db.execSQL("""UPDATE calls SET units=0 WHERE seq IN
                        (SELECT seq FROM calls WHERE scope=? AND sku='COMPLETE' AND session=? AND status='SENT'
                        ORDER BY seq LIMIT -1 OFFSET ?)""",arrayOf<Any>(namespace(Sku.COMPLETE),rows.getString(1),billed))
                }
            }
        }
        val values=android.content.ContentValues().apply{put("status",status);if(status=="IN_FLIGHT")put("at",clock.millis())}
        check(db.update("calls",values,filter,args)>0)
    }
    fun <T> call(cost:UsageCharge,op:String=UUID.randomUUID().toString(),attempt:Int=1,send:()->T):T {
        reserve(listOf(cost),op,attempt)
        try{transition(op,attempt,"IN_FLIGHT")}catch(e:Exception){transition(op,attempt,"RELEASED");throw e}
        try {
            val value=try{send()}catch(e:Throwable){transition(op,attempt,"UNKNOWN");throw e}
            transition(op,attempt,"SENT")
            return value
        }finally{if(cost.sku.estimate)changes.update{it+1}}
    }
    companion object {
        private const val GOOGLE_SCOPE="unconfigured"
        private const val ROUTES_SCOPE="routes"
        @Volatile private var instance:TravelMeter?=null
        fun get(context:Context)=instance?:synchronized(this){
            instance?:TravelMeter(File(context.noBackupFilesDir,"travel-usage.db")).also{it.recover();instance=it}
        }
    }
}

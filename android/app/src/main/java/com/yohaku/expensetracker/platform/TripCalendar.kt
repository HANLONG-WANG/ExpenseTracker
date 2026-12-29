package com.yohaku.expensetracker.platform

import android.content.*
import android.provider.CalendarContract.*
import com.yohaku.expensetracker.data.travel.Trip
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import java.io.File

internal fun Context.travelEpoch()=File(noBackupFilesDir,"travel-epoch").let{if(it.exists())it.readText() else "initial"}
@Serializable data class CalendarValue(val title:String,val start:Long,val end:Long,val zone:String,val endZone:String,val lead:Int?=null)
@Serializable data class CalendarLink(val key:String,val calendar:Long,val event:Long?,val base:CalendarValue,val token:String,val draft:CalendarValue?=null)
data class CalendarRow(val link:CalendarLink?,val local:CalendarValue?,val external:CalendarValue?,val matches:List<Long> = emptyList()){
    val action get()=when{
        link==null || link.event==null->if(matches.isEmpty())"ADD" else "MATCH"
        external!=link.base->"CONFLICT"
        local==null->"REMOVE"
        local==link.base->"SAME"
        else->"UPDATE"
    }
}
interface CalendarBackend {
    fun calendars():List<Pair<Long,String>>
    fun read(calendar:Long,id:Long):CalendarValue?
    fun matches(calendar:Long,value:CalendarValue,token:String):List<Long>
    fun write(link:CalendarLink,local:CalendarValue?,expected:CalendarValue?):Long?
}
class AndroidCalendars(private val resolver:ContentResolver):CalendarBackend {
    override fun calendars()=requireNotNull(resolver.query(Calendars.CONTENT_URI,arrayOf(Calendars._ID,Calendars.CALENDAR_DISPLAY_NAME),
        "calendar_access_level>=? AND visible=1 AND deleted=0 AND (sync_events=1 OR account_type=?)",
        arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString(),ACCOUNT_TYPE_LOCAL),null)).use{c->
        buildList{while(c.moveToNext())add(c.getLong(0) to c.getString(1).orEmpty())}
    }
    private val fields=arrayOf(Events.TITLE,Events.DTSTART,Events.DTEND,Events.EVENT_TIMEZONE,Events.EVENT_END_TIMEZONE)
    private fun event(id:Long)=ContentUris.withAppendedId(Events.CONTENT_URI,id)
    override fun read(calendar:Long,id:Long):CalendarValue?=requireNotNull(resolver.query(event(id),fields,"calendar_id=? AND deleted=0",arrayOf("$calendar"),null)).use{c->
        if(!c.moveToFirst())return null
        val lead=requireNotNull(resolver.query(Reminders.CONTENT_URI,arrayOf(Reminders.MINUTES),"event_id=? AND method=?",arrayOf("$id",Reminders.METHOD_ALERT.toString()),"minutes ASC")).use{r->
            if(r.moveToFirst())r.getInt(0) else null
        }
        CalendarValue(c.getString(0).orEmpty(),c.getLong(1),c.getLong(2),c.getString(3)?:"UTC",c.getString(4)?:c.getString(3)?:"UTC",lead)
    }
    override fun matches(calendar:Long,value:CalendarValue,token:String)=requireNotNull(resolver.query(Events.CONTENT_URI,arrayOf(Events._ID),
        "calendar_id=? AND deleted=0 AND (customAppUri=? OR (title=? AND dtstart=? AND dtend=?))",
        arrayOf("$calendar",token,value.title,"${value.start}","${value.end}"),null)).use{c->buildList{while(c.moveToNext())add(c.getLong(0))}}
    override fun write(link:CalendarLink,local:CalendarValue?,expected:CalendarValue?):Long? {
        val id=link.event
        if(id!=null)require(read(link.calendar,id)==expected && expected!=null)
        val batch=arrayListOf<ContentProviderOperation>()
        if(local==null){
            batch+=ContentProviderOperation.newDelete(event(requireNotNull(id))).withExpectedCount(1).build()
        }else{
            val values=ContentValues().apply{
                put(Events.CALENDAR_ID,link.calendar);put(Events.TITLE,local.title);put(Events.DTSTART,local.start)
                put(Events.DTEND,local.end);put(Events.EVENT_TIMEZONE,local.zone);put(Events.EVENT_END_TIMEZONE,local.endZone)
                put(Events.CUSTOM_APP_URI,link.token);put(Events.HAS_ALARM,if(local.lead!=null)1 else 0)
            }
            batch+=(if(id==null)ContentProviderOperation.newInsert(Events.CONTENT_URI) else ContentProviderOperation.newUpdate(event(id)).withExpectedCount(1)).withValues(values).build()
            if(id!=null && expected?.lead!=null)batch+=ContentProviderOperation.newDelete(Reminders.CONTENT_URI)
                .withSelection("event_id=? AND minutes=? AND method=?",arrayOf("$id","${expected.lead}","${Reminders.METHOD_ALERT}")).build()
            if(local.lead!=null)batch+=ContentProviderOperation.newInsert(Reminders.CONTENT_URI).apply{
                if(id==null)withValueBackReference(Reminders.EVENT_ID,0) else withValue(Reminders.EVENT_ID,id)
            }.withValue(Reminders.MINUTES,local.lead).withValue(Reminders.METHOD,Reminders.METHOD_ALERT).build()
        }
        val results=resolver.applyBatch(android.provider.CalendarContract.AUTHORITY,batch)
        return if(local==null)null else id?:ContentUris.parseId(requireNotNull(results.first().uri))
    }
}
class TripCalendar(private val context:Context,val backend:CalendarBackend=AndroidCalendars(context.contentResolver),
                   private val prefs:android.content.SharedPreferences=context.getSharedPreferences("journey-calendar",0)){
    private val epoch=context.travelEpoch()
    private fun prefix(t:Trip)="$epoch/${t.bookId}/${t.tripUuid}/"
    fun bound(t:Trip)=prefs.all.filterKeys{it.startsWith(prefix(t))}.values.map{Json.decodeFromString<CalendarLink>(it as String)}
    fun muted(t:Trip)=bound(t).filter{it.event!=null&&it.base.lead!=null}.map{"${it.key}/${it.base.start}"}.toSet()
    internal fun retired(book:String,live:Set<String>):Map<String,CalendarLink>{
        val scope="$epoch/$book/"
        return prefs.all.filterKeys{it.startsWith(scope)&&it.removePrefix(scope).substringBefore('/') !in live}
            .mapValues{Json.decodeFromString<CalendarLink>(it.value as String)}
    }
    @Synchronized internal fun finishRetired(book:String,live:Set<String>,key:String,link:CalendarLink,remove:Boolean){
        require(context.travelEpoch()==epoch&&retired(book,live)[key]==link)
        if(remove){
            val value=backend.read(link.calendar,requireNotNull(link.event))
            if(value!=null){
                require(value==link.base){"事件已被修改，请在日历核对 / カレンダー側で変更されています"}
                backend.write(link,null,value)
            }
        }
        check(prefs.edit().remove(key).commit())
    }
    private fun token(t:Trip,key:String)="yohaku://event/"+java.util.UUID.nameUUIDFromBytes((t.tripUuid+"/"+key).toByteArray())
    private fun save(t:Trip,l:CalendarLink,remove:Boolean=false) {
        val k=prefix(t)+"${l.calendar}/${l.key}"
        check(prefs.edit().putString(k,if(remove)null else Json.encodeToString(l)).commit())
    }
    fun preview(t:Trip,cal:Long,key:String,local:CalendarValue?):CalendarRow{
        val link=bound(t).find{it.calendar==cal&&it.key==key}
        val remote=link?.event?.let{backend.read(cal,it)}
        val target=link?.base?:local
        val matches=if(link?.event==null && target!=null)backend.matches(cal,target,token(t,key))else emptyList()
        return CalendarRow(link,local,remote,matches)
    }
    @Synchronized fun apply(t:Trip,cal:Long,key:String,row:CalendarRow,choice:String="WRITE",match:Long?=null){
        require(context.travelEpoch()==epoch && preview(t,cal,key,row.local)==row){"日历已变更，请重新预览 / カレンダーを再確認してください"}
        val old=row.link
        when(choice){
            "DETACH"->return save(t,requireNotNull(old),true)
            "DRAFT"->return save(t,requireNotNull(old).copy(draft=requireNotNull(row.external)))
            "MATCH"->{
                require(match in row.matches)
                val value=requireNotNull(backend.read(cal,requireNotNull(match)))
                return save(t,CalendarLink(key,cal,match,old?.base?:row.local?:value,token(t,key)))
            }
        }
        require(row.matches.isEmpty() && (row.action!="CONFLICT"||choice=="OVERWRITE"))
        val local=row.local
        if(local==null && row.external==null){save(t,requireNotNull(old),true);return}
        val link=old?.takeIf{row.external!=null}?:CalendarLink(key,cal,null,requireNotNull(local),token(t,key))
        if(link.event==null)save(t,link)
        val id=backend.write(link,local,row.external)
        if(local==null)save(t,link,true) else save(t,link.copy(event=requireNotNull(id),base=local,draft=null))
    }
}

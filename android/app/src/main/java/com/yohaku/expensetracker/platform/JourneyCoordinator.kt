package com.yohaku.expensetracker.platform

import android.app.*
import android.appwidget.*
import android.content.*
import android.net.Uri
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.room.InvalidationTracker
import com.yohaku.expensetracker.*
import com.yohaku.expensetracker.data.db.BookEntity
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.*

data class JourneyTarget(val book:String,val activity:String,val uuid:String,val page:String,val day:String,val key:String,
    val requestId:String=newKey(),val epoch:String?=null)
internal const val JOURNEY_OPEN="com.yohaku.expensetracker.JOURNEY"
private const val CHANNEL="journey-v1"
private const val NOTICE=36
private const val REBUILD="com.yohaku.expensetracker.JOURNEY_REBUILD"
internal fun Context.journeyIntent(t:Trip?,page:String,day:String="",key:String=""):Intent{
    val uri=Uri.Builder().scheme("yohaku").authority("journey").appendPath(travelEpoch()).appendPath(t?.bookId?:"-")
        .appendPath(t?.activityId?:"-").appendPath(t?.tripUuid?:"-").appendPath(page).appendPath(day.ifEmpty{"-"}).appendPath(key.ifEmpty{"-"}).appendPath(newKey()).build()
    return Intent(this,MainActivity::class.java).setAction(JOURNEY_OPEN).setData(uri)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}
private fun Context.open(t:Trip?,page:String,day:String="",key:String=""):PendingIntent{
    return PendingIntent.getActivity(this,0,journeyIntent(t,page,day,key),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
}
internal fun Context.target(intent:Intent):JourneyTarget?{
    if(intent.action!=JOURNEY_OPEN||intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY!=0)return null
    val uri=intent.data?:return null
    val parts=uri.pathSegments
    if(uri.scheme!="yohaku"||uri.authority!="journey"||parts.size !in 7..8||parts[0]!=travelEpoch())return null
    val id=parts.getOrNull(7)?:java.util.UUID.nameUUIDFromBytes(uri.toString().toByteArray()).toString()
    val prefs=getSharedPreferences("journey-opens",0)
    val recent=prefs.getString("requests","").orEmpty().split(',')
    if(id in recent)return null
    check(prefs.edit().putString("requests",(recent.takeLast(127)+id).joinToString(",")).commit())
    return JourneyTarget(parts[1],parts[2],parts[3],parts[4],parts[5],parts[6],id,parts[0])
}

class JourneyCoordinator(private val app:YohakuApplication){
    val calendar=TripCalendar(app)
    private val scope=CoroutineScope(Dispatchers.IO+SupervisorJob())
    private val requests=Channel<Unit>(Channel.CONFLATED)
    private val lock=Mutex()
    private val repo=app.repository
    private val travel=TravelRepository(repo)
    private val alarm=app.getSystemService(AlarmManager::class.java)
    private val manager=app.getSystemService(NotificationManager::class.java)
    private val widgets=AppWidgetManager.getInstance(app)
    private val wake=PendingIntent.getBroadcast(app,0,Intent(app,JourneyWidget::class.java).setAction(REBUILD),PendingIntent.FLAG_IMMUTABLE)
    private val sent=app.getSharedPreferences("journey-delivery",0)
    private val epoch=app.travelEpoch()
    fun allowed()=manager.areNotificationsEnabled()&&manager.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    fun refresh(){requests.trySend(Unit)}
    fun start(){
        manager.createNotificationChannel(NotificationChannel(CHANNEL,app.getString(R.string.journey_alerts),NotificationManager.IMPORTANCE_DEFAULT).apply{lockscreenVisibility=Notification.VISIBILITY_PRIVATE})
        scope.launch{
            repo.db.invalidationTracker.addObserver(object:InvalidationTracker.Observer("trip","trip_home","activities","book_features","books","trip_preparation"){
                override fun onInvalidated(tables:Set<String>)=refresh()
            })
            launch{app.preferences.activeBook.collect{refresh()}}
            refresh()
            for(request in requests)rebuild()
        }
    }
    suspend fun stop(){
        scope.coroutineContext.job.cancelAndJoin()
        lock.withLock{alarm.cancel(wake)}
    }
    suspend fun rebuild()=lock.withLock{
        if(!scope.isActive)return@withLock
        try{update()}catch(e:CancellationException){throw e}catch(e:Exception){
            android.util.Log.e("YohakuJourney","Journey rebuild failed",e)
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,repo.clock.millis()+300000,wake)
        }
    }
    private suspend fun update(){
        val now=repo.clock.instant()
        val selected=app.preferences.activeBook.first()
        val ids=widgets.getAppWidgetIds(ComponentName(app,JourneyWidget::class.java))
        val books=repo.books.first().filter{it.initialized&&!it.archived&&it.deletedAt==null}
        val current=books.find{it.id==selected}?:books.firstOrNull()
        val live=mutableListOf<Pair<Trip,Today>>()
        val keep=mutableSetOf<String>()
        val visible=manager.activeNotifications.filter{it.id==NOTICE}.mapNotNull{it.tag}.toSet()
        val armed=sent.getStringSet("armed",emptySet()).orEmpty()
        val upcoming=mutableSetOf<String>()
        var next:Instant?=null
        fun schedule(at:Instant){if(at>now&&(next==null||at<next))next=at}
        for(book in books){
            val b=book.id
            if(repo.dao.features(b)?.activityMode!=true)continue
            val home=travel.dao.home(b).first()
            for(t in travel.dao.observeTrips(b).first().filter{it.enabled}){
                val prefix="$epoch/$b/${t.tripUuid}/"
                try{
                    val a=repo.dao.activity(b,t.activityId)?:continue
                    if(a.ended||a.deletedAt!=null)continue
                    val prep=travel.dao.preparation(b,a.id)?.read()?:Preparation()
                    if(!prep.enabled && home?.selectedActivityId!=a.id && (ids.isEmpty()||current!=book))continue
                    val p=travel.readWork(t)
                    val today=p.today(now,t.defaultZone)
                    if(today.phase==Phase.RETURNED){
                        if(home?.selectedActivityId==a.id)travel.dao.resetHome(b,a.id)
                        continue
                    }
                    schedule(today.starts);schedule(today.ends)
                    if(ids.isNotEmpty()&&book==current&&today.phase==Phase.TODAY){
                        live+=t to today
                        today.ticket?.end?.instant?.let(::schedule)
                        (today.upcoming+listOfNotNull(today.current)).forEach{r->listOfNotNull(r.begin,r.finish).forEach(::schedule)}
                        schedule(LocalDate.parse(today.day.date).plusDays(1).atStartOfDay(ZoneId.of(today.day.zone)).toInstant())
                    }
                    if(!prep.enabled||!allowed())continue
                    val muted=calendar.muted(t)
                    val events=p.events(prep,t.defaultZone)
                    for(e in events){
                        val due=e.trigger(prep)
                        if(due>=today.ends)continue
                        val key=prefix+e.delivery(prep)
                        val state=e.deliveryState(now,prep,muted,key in armed,sent.contains(key)||key in visible)
                        if(state==Delivery.ARM){schedule(due);upcoming+=key;continue}
                        if(state==Delivery.EXPIRED)continue
                        keep+=key
                        val expires=minOf(e.expires(prep),today.ends)
                        schedule(expires)
                        if(state==Delivery.KEEP)continue
                        if(app.travelEpoch()!=epoch || !allowed() || repo.clock.instant()>=today.ends ||
                            travel.dao.trip(b,a.id)!=t || repo.dao.activity(b,a.id)!=a ||
                            repo.dao.features(b)?.activityMode!=true || repo.dao.book(b)!=book ||
                            !e.eligible(repo.clock.instant(),prep,calendar.muted(t)))continue
                        val ja=book.language=="ja"
                        val notice=NotificationCompat.Builder(app,CHANNEL).setSmallIcon(R.drawable.ic_notification)
                            .setContentTitle(if(ja)"旅の通知" else "旅行提醒").setContentText(e.kind.label(ja)+" · "+e.start)
                            .setContentIntent(app.open(t,"alert",key=e.delivery(prep))).setOnlyAlertOnce(true)
                            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).build()
                        manager.notify(key,NOTICE,notice)
                        check(sent.edit().putLong(key,expires.toEpochMilli()).commit())
                    }
                }catch(e:CancellationException){throw e}
                catch(e:Exception){
                    android.util.Log.e("YohakuJourney","Cannot refresh one journey",e)
                    upcoming+=armed.filter{it.startsWith(prefix)}
                    keep+=visible.filter{it.startsWith(prefix)}
                    schedule(now.plusSeconds(300))
                }
            }
        }
        if(upcoming!=armed)check(sent.edit().putStringSet("armed",upcoming).commit())
        manager.activeNotifications.filter{it.id==NOTICE&&it.tag !in keep}.forEach{manager.cancel(it.tag,NOTICE)}
        val stale=sent.all.filter{(key,until)->until is Long && key !in keep && key !in upcoming && until<now.minusSeconds(86400).toEpochMilli()}
        if(stale.isNotEmpty())sent.edit().apply{stale.keys.forEach{remove(it)}}.apply()
        if(ids.isNotEmpty()){
            val home=current?.let{travel.dao.home(it.id).first()}
            val chosen=live.find{it.first.activityId==home?.selectedActivityId}?:live.minByOrNull{it.first.reviewedStart}
            val title=chosen?.let{repo.dao.activity(it.first.bookId,it.first.activityId)?.name}
            widgets.updateAppWidget(ids,journeyView(app,current,chosen,title))
        }
        next?.let{alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,it.toEpochMilli(),wake)}?:alarm.cancel(wake)
    }
}

internal fun journeyView(context:Context,book:BookEntity?,value:Pair<Trip,Today>?,title:String?):RemoteViews {
    val layout=when(book?.theme){"journal"->R.layout.journey_journal;"objects"->R.layout.journey_objects;else->R.layout.journey_magazine}
    val ja=book?.language=="ja"
    return RemoteViews(context.packageName,layout).apply {
        val today=value?.second
        val row=today?.let{it.pending.firstOrNull()?:it.upcoming.firstOrNull()}
        setTextViewText(R.id.journey_name,title?:if(ja)"旅行中のシーンはありません" else "暂无进行中的旅行")
        setTextViewText(R.id.journey_stop,if(today==null)"" else "D${today.number} · "+(row?.stop?.title?:if(ja)"今日の予定" else "今日行程"))
        val time=row?.move?.departure?.time?:row?.begin?.let{at->row.move?.ride?.let{at.plusMinutes(-it).clockAt(today!!.day.zone)}}
        setTextViewText(R.id.journey_time,when{
            today?.pending?.isNotEmpty()==true->{
                val next=today.upcoming.firstOrNull()
                val pending=(if(ja)"未確認 " else "待确认 ")+today.pending.size
                listOfNotNull(pending,next?.begin?.clockAt(next.zone),next?.stop?.title).joinToString(" · ")
            }
            time!=null->if(ja)"$time 出発" else "$time 出发"
            row?.begin!=null->row.begin.clockAt(row.zone)+if(ja)" 到着予定" else " 预计到达"
            else->today?.day?.date.orEmpty()
        })
        setTextViewText(R.id.journey_ticket,if(ja)"チケット" else "票据")
        setTextViewText(R.id.journey_entry,if(ja)"記録" else "记一笔")
        setViewVisibility(R.id.journey_actions,if(value==null)android.view.View.GONE else android.view.View.VISIBLE)
        if(value==null){
            setOnClickPendingIntent(R.id.journey_root,context.open(null,"life"))
            setOnClickPendingIntent(R.id.journey_name,context.open(null,"life"))
        }else{
            val (trip,d)=value
            setOnClickPendingIntent(R.id.journey_name,context.open(trip,"overview",d.day.date))
            setOnClickPendingIntent(R.id.journey_root,context.open(trip,"plan",d.day.date))
            setOnClickPendingIntent(R.id.journey_entry,context.open(trip,"entry",d.day.date))
            setOnClickPendingIntent(R.id.journey_ticket,context.open(trip,"tickets",d.day.date,d.ticket?.id.orEmpty()))
        }
    }
}
class JourneyWidget:AppWidgetProvider(){
    override fun onReceive(context:Context,intent:Intent){
        super.onReceive(context,intent)
        val pending=goAsync()
        CoroutineScope(Dispatchers.IO).launch{try{(context.applicationContext as YohakuApplication).journey.rebuild()}finally{pending.finish()}}
    }
}

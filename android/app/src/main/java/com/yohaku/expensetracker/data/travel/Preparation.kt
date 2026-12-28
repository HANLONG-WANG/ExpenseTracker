package com.yohaku.expensetracker.data.travel

import androidx.room.*
import com.yohaku.expensetracker.data.db.BookEntity
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.serialization.encodeToString
import kotlinx.coroutines.flow.first

@Entity(tableName="trip_preparation",primaryKeys=["bookId","activityId"],
    foreignKeys=[ForeignKey(entity=Trip::class,parentColumns=["bookId","activityId"],childColumns=["bookId","activityId"],onDelete=ForeignKey.CASCADE)])
data class PrepRow(val bookId:String,val activityId:String,val payload:String){
    fun read()=planJson.decodeFromString<Preparation>(payload)
}
@Entity(tableName="travel_check_template",primaryKeys=["bookId","id"],
    foreignKeys=[ForeignKey(entity=BookEntity::class,parentColumns=["id"],childColumns=["bookId"],onDelete=ForeignKey.CASCADE)])
data class CheckTemplate(val bookId:String,val name:String,val packing:Boolean,val payload:String,val id:String=uid()){
    fun items()=planJson.decodeFromString<List<CheckItem>>(payload)
}
suspend fun TravelRepository.savePrep(t:Trip,value:Preparation)=db.withTransaction {
    require(editableTrip(t.bookId,t.activityId)==t){"旅行已更改 / 旅が変更されました"}
    value.validate()
    dao.save(PrepRow(t.bookId,t.activityId,planJson.encodeToString(value)))
    touch(t)
}
suspend fun TravelRepository.template(t:Trip,name:String,items:List<CheckItem>)=db.withTransaction {
    require(name.isNotBlank() && items.isNotEmpty() && editableTrip(t.bookId,t.activityId)==t)
    dao.save(CheckTemplate(t.bookId,name,items.first().packing,planJson.encodeToString(items.map{it.reset()})))
}

suspend fun TravelRepository.changeAlert(state:PlanState,event:JourneyEvent?,prep:Preparation,lead:Int?)=db.withTransaction {
    val t=state.trip
    if(event?.calendar!=null){
        val next=state.plan.copy(orders=state.plan.orders.map{if(it.id==event.order)it.copy(lead=lead)else it})
        require(applyPlan(previewPlan(state,next,"ORDER")))
    }
    val live=if(event?.calendar==null)t else editableTrip(t.bookId,t.activityId)
    savePrep(live,prep)
}

suspend fun TravelRepository.photo(t:Trip,asset:Asset,date:String?,place:String?,cover:Boolean)=db.withTransaction{
    require(editableTrip(t.bookId,t.activityId)==t && asset.bookId==t.bookId && asset.activityId==t.activityId)
    val list=places.request(t.bookId,asset.requestId)
    require(asset in list && asset.kind in setOf("PHOTO","COVER") && asset.mime.startsWith("image/"))
    if(cover)places.assets(t.bookId,t.activityId).first().filter{it.kind=="COVER"&&it.id!=asset.id}.forEach{dao.update(it.copy(kind="PHOTO",rev=it.rev+1))}
    dao.update(asset.copy(date=date,placeId=place,kind=if(cover)"COVER" else "PHOTO",rev=asset.rev+1))
    touch(if(cover)t.copy(coverKind="PHOTO")else if(asset.kind=="COVER")t.copy(coverKind="ART")else t)
}

/** Tap commands commute with edits to other items. Re-read title, limits and quantity under the same transaction. */
suspend fun TravelRepository.progress(t:Trip,id:String,delta:Int?)=db.withTransaction {
    val root=editableTrip(t.bookId,t.activityId)
    require(root.tripUuid==t.tripUuid)
    val prep=dao.preparation(t.bookId,t.activityId)?.read()?:return@withTransaction
    val item=prep.items.find{it.id==id}?:return@withTransaction
    val next=when(delta){
        null->if(item.done)0 else item.quantity
        1->if(item.done)item.quantity else item.packed+1
        -1->(item.packed-1).coerceAtLeast(0)
        else->error("Invalid change")
    }
    if(next!=item.packed)savePrep(root,prep.copy(items=prep.items.map{if(it.id==id)it.copy(packed=next)else it}))
}

/** Acknowledgements belong to one occurrence, including its original local instant. */
suspend fun TravelRepository.reviewEvent(t:Trip,event:JourneyEvent,checked:Boolean)=db.withTransaction {
    val root=editableTrip(t.bookId,t.activityId)
    require(root.tripUuid==t.tripUuid)
    val prep=dao.preparation(t.bookId,t.activityId)?.read()?:Preparation()
    if(event.reviewed(prep)==checked)return@withTransaction
    val occurrence=event.occurrence
    if(checked && readWork(root).events(prep,root.defaultZone).none{it.occurrence==occurrence})return@withTransaction
    savePrep(root,prep.copy(reviewed=if(checked)prep.reviewed+occurrence else prep.reviewed-occurrence))
}

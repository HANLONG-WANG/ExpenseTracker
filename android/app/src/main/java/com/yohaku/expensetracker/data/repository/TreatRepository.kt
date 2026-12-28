package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.activity.apportion
import com.yohaku.expensetracker.domain.activity.apportionWithTail
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.time.LocalDate

data class PreparedTreat(val treat:TreatEntity,val allocations:List<TreatAllocationEntity>)
data class OtherTreatInput(val activityId:String,val payerId:String,val total:Money,val base:Money,val date:String,val name:String,
    val friendIds:List<String>,val mode:TreatSplitMode=TreatSplitMode.EQUAL,val weights:Map<String,String> = emptyMap(),val id:String?=null)
data class TreatReview(val snapshot:BookSnapshot,val change:PreparedTreat,val before:List<FriendBalance>,val after:List<FriendBalance>,val travel:List<TravelImpact> = emptyList())

suspend fun LedgerRepository.saveFriend(bookId:String,name:String,id:String?=null):String=db.withTransaction {
    require(dao.book(bookId)!=null);require(name.isNotBlank()){ "请输入朋友名称 / 友達の名前を入力してください" }
    val old=id?.let{dao.friend(bookId,it)?:error("朋友不属于本账本 / 別の帳簿の友達です")}
    val friend=FriendEntity(bookId,old?.id?:this.id(),name.trim(),old?.active?:true)
    dao.putFriend(friend);friend.id
}
suspend fun LedgerRepository.addParticipant(bookId:String,activityId:String,friendId:String)=db.withTransaction {
    if(changeParticipant(bookId,activityId,friendId,true))syncTravel(bookId,activityId)
}
internal suspend fun LedgerRepository.changeParticipant(bookId:String,activityId:String,friendId:String,add:Boolean):Boolean {
    if(!add) { dropParticipant(bookId,activityId,friendId); return true }
    require(dao.activity(bookId,activityId)?.let{it.deletedAt==null}==true&&dao.friend(bookId,friendId)?.active==true){"请选择本账本的活动和朋友 / この帳簿のシーンと友達を選択してください"}
    val current=dao.participants(bookId,activityId)
    if(current.any{it.friendId==friendId})return false
    dao.putParticipant(ActivityParticipantEntity(bookId,activityId,friendId,(current.maxOfOrNull{it.position}?:-1)+1))
    return true
}
/** The member list only decides who a new treat can include. Treats, shares and differences already recorded stay as they are. */
suspend fun LedgerRepository.removeParticipant(bookId:String,activityId:String,friendId:String)=db.withTransaction {
    changeParticipant(bookId,activityId,friendId,false)
    syncTravel(bookId,activityId)
}
private suspend fun LedgerRepository.dropParticipant(bookId:String,activityId:String,friendId:String) {
    require(dao.features(bookId)?.activityMode==true){"请先开启本账本活动功能 / この帳簿のシーン機能を有効にしてください"}
    require(dao.activity(bookId,activityId)?.let{it.deletedAt==null}==true){"请选择本账本的活动 / この帳簿のシーンを選択してください"}
    require(dao.participants(bookId,activityId).any{it.friendId==friendId}){"这位朋友不在活动里 / この友達はシーンに参加していません"}
    val draft=dao.storedDraft(bookId)?.let{json.decodeFromString<EntryDraft>(it.json)}
    require(draft==null||!draft.treatEnabled||draft.activityId!=activityId||friendId !in draft.treatFriends){"未保存的记账草稿里选了这位朋友，请先保存或放弃草稿 / 未保存の下書きでこの友達を選んでいます。先に保存するか破棄してください"}
    dao.removeParticipant(bookId,activityId,friendId)
}
/** Treats this friend took part in, whoever paid, recoverable ones included. Differences only count the ones between the two of you. */
fun BookSnapshot.sharedTreats(activityId:String,friendId:String)=treats.filter{t->t.activityId==activityId&&
    (t.payerFriendId==friendId||allocations.any{it.treatId==t.id&&it.friendId==friendId})}
/** Friends a treat may include: current members, plus whoever the treat being edited already has. */
fun BookSnapshot.treatFriends(activityId:String,treatId:String?=null):List<FriendEntity> {
    val old=treatId?.let{id->treats.firstOrNull{it.id==id&&it.activityId==activityId}}?.let(::recordedSplit)
    return splitFriends(participants.filter{it.activityId==activityId}.sortedWith(compareBy({it.position},{it.friendId})).map{it.friendId},old).mapNotNull{id->friends.find{it.id==id}}
}
/** A split as it was saved. Editing anything else about the treat must not move a single unit of it. */
internal class RecordedSplit(val treat:TreatEntity,val shares:List<TreatAllocationEntity>) {
    val mode=TreatSplitMode.valueOf(treat.mode)
    val weights=Json.decodeFromString<Map<String,String>>(treat.weightsJson)
    val amounts=shares.associate{it.participant to it.amountMinor}
}
private fun BookSnapshot.recordedSplit(treat:TreatEntity)=RecordedSplit(treat,allocations.filter{it.treatId==treat.id})
/**
 * The friends a treat can include, in the order that decides who takes the odd unit. Leaving and joining again
 * changes the member order, so for a saved treat whoever took the odd unit before keeps that place.
 */
internal fun splitFriends(members:List<String>,old:RecordedSplit?):List<String> {
    val friends=(members+old?.shares?.mapNotNull{it.friendId}.orEmpty()).distinct()
    if(old==null)return friends
    return when(old.mode) {
        // The first ones take the odd units.
        TreatSplitMode.EQUAL->friends.sortedByDescending{old.amounts[it]?:Long.MIN_VALUE}
        // The last one does, unless someone was named; a name that is cleared later goes back to the plain member order.
        TreatSplitMode.PERCENT->if("__tail" in old.weights)friends else {
            val total=old.treat.amountMinor.toBigDecimal()
            val tail=friends.firstOrNull{id->old.amounts[id]?.let{it.toBigDecimal().multiply(BigDecimal(100))>total.multiply(old.weights[id]?.toBigDecimalOrNull()?:BigDecimal.ZERO)}==true}
            if(tail==null)friends else friends-tail+tail
        }
        TreatSplitMode.AMOUNTS->friends
    }
}
/** Everyone's share: the saved one while total, members and split are what they were, a new split otherwise. */
internal fun treatShares(total:Money,keys:List<String>,mode:TreatSplitMode,weights:Map<String,String>,old:RecordedSplit?):List<Long> {
    val same=old!=null&&old.treat.amountMinor==total.minor&&old.treat.currency==total.currency.name&&old.mode==mode&&old.amounts.keys==keys.toSet()&&
        (mode==TreatSplitMode.EQUAL||old.weights==weights)
    return if(same)keys.map{old!!.amounts.getValue(it)}else treatPortions(total,keys,mode,weights)
}
/** The same shares in book currency. */
internal fun treatBases(base:Long,keys:List<String>,portions:List<Long>,old:RecordedSplit?):List<Long> =
    if(old!=null&&old.treat.baseMinor==base&&old.amounts==keys.zip(portions).toMap())keys.map{key->old.shares.first{it.participant==key}.baseMinor}
    else apportion(base,portions.map{it.toBigDecimal()})
/** What the form shows next to each name; saving gives the same. */
internal fun BookSnapshot.treatShares(treatId:String?,total:Money,keys:List<String>,mode:TreatSplitMode,weights:Map<String,String>)=
    treatShares(total,keys,mode,weights,treats.find{it.id==treatId}?.let(::recordedSplit))
/** Everyone's share of [total], in the order of [keys] ("ME" first). */
internal fun treatPortions(total:Money,keys:List<String>,mode:TreatSplitMode,weights:Map<String,String>):List<Long> = when(mode) {
    TreatSplitMode.EQUAL->apportion(total.minor,keys.map{BigDecimal.ONE})
    TreatSplitMode.PERCENT->{
        val values=keys.map{weights[it]?.toBigDecimalOrNull()?:error("请填写每人比例 / 全員の割合を入力してください")}
        require(values.all{it.signum()>=0}&&values.fold(BigDecimal.ZERO,BigDecimal::add).compareTo(BigDecimal("100"))==0){"比例合计必须为100% / 割合の合計は100%にしてください"}
        val tail=weights["__tail"]?.let{keys.indexOf(it)}?:keys.lastIndex
        require(tail>=0){"零头归属人必须参与本次互请 / 端数を受け取る人は参加者から選択してください"}
        apportionWithTail(total.minor,values,tail)
    }
    TreatSplitMode.AMOUNTS->{
        val values=keys.map{Money.parse(weights[it].orEmpty(),total.currency).minor}
        require(values.fold(0L,Math::addExact)==total.minor){"每人金额加起来必须等于总金额 / 全員の金額の合計は全体額に一致させてください"}
        values
    }
}
/** Differences in the activity as they would be with this treat, while its form is still open. */
fun BookSnapshot.previewTreatBalances(input:OtherTreatInput):List<FriendBalance> {
    val keys=listOf("ME")+treatFriends(input.activityId,input.id).map{it.id}.filter{it in input.friendIds}
    val old=treats.find{it.id==input.id}?.let(::recordedSplit)
    val portions=treatShares(input.total,keys,input.mode,input.weights,old)
    val bases=treatBases(input.base.minor,keys,portions,old)
    val treat=TreatEntity(book.id,input.id?:"",input.activityId,null,input.payerId,input.total.minor,input.total.currency.name,input.base.minor,input.date,input.name,input.mode.name,"{}")
    val next=copy(treats=treats.filter{it.id!=treat.id}+treat,allocations=allocations.filter{it.treatId!=treat.id}+
        keys.mapIndexed{i,key->TreatAllocationEntity(book.id,treat.id,key,if(key=="ME")null else key,portions[i],bases[i])})
    return next.replay(next.source(treat),0).friendBalances(input.activityId)
}
internal suspend fun LedgerRepository.prepareTreat(bookId:String,activityId:String,event:EventEntity?,input:OtherTreatInput?,friendIds:List<String>,mode:TreatSplitMode,weights:Map<String,String>):PreparedTreat {
    val book=dao.book(bookId)?:error("账本不存在 / 帳簿がありません")
    val activity=dao.activity(bookId,activityId)?:error("必须关联本账本的活动 / この帳簿のシーンが必要です")
    val old=event?.let{dao.eventTreat(bookId,it.id)}?:input?.id?.let{dao.treat(bookId,it)?:error("互请记录不存在 / ごちそう記録がありません")}
    require(old?.deletedAt==null){"这次互请已删除，请先恢复再修改 / このごちそうは削除済みです。復元してから修正してください"}
    require(activity.deletedAt==null||old?.activityId==activity.id){"不能向已删除活动追加互请 / 削除済みシーンにごちそうを追加できません"}
    val payer=input?.payerId
    val total=event?.let{Money(Currency.valueOf(it.currency),it.amountMinor)}?:input!!.total
    val base=event?.let{Money(Currency.valueOf(book.currency),it.baseMinor)}?:input!!.base
    val date=event?.date?:input!!.date
    require(base.currency.name==book.currency)
    require(total.minor>0&&base.minor>0){"金额应大于零 / 金額は0より大きくしてください"}
    require(input==null||total.currency!=base.currency||total.minor==base.minor){"同币种的整单金额和本位币金额须一致 / 同一通貨の合計額と基準通貨額を一致させてください"}
    LocalDate.parse(date)
    require(activity.permitsPayment(date,old?.activityId,old?.date)){"请选择活动期间的互请日期 / シーン期間内のごちそうの日付を選んでください"}
    if(event!=null)require(event.kind==EntryKind.EXPENSE.name)
    val selected=friendIds.toSet();require(selected.isNotEmpty()){ "请选择参与朋友 / 参加する友達を選択してください" }
    val recorded=old?.let{RecordedSplit(it,dao.allocations(bookId,it.id))}
    // Someone who has since left the activity stays a choice for the treat that already includes them.
    val participants=splitFriends(dao.participants(bookId,activityId).map{it.friendId},recorded?.takeIf{it.treat.activityId==activityId})
    require(participants.containsAll(selected)){"参与朋友必须属于这个活动 / 参加する友達はこのシーンに属する必要があります"}
    require(payer==null||payer in selected){"付款朋友必须是本次参与者 / 支払った友達を参加者に含めてください"}
    val keys=listOf("ME")+participants.filter{it in selected}
    val portions=treatShares(total,keys,mode,weights,recorded)
    require(payer==null||portions.first()>0){"别人付款的记录必须包含本人实际份额 / 他人の支払は自分の取り分を含めてください"}
    val bases=treatBases(base.minor,keys,portions,recorded)
    require(old==null||old.bookId==bookId&&(event!=null||old.activityId==activityId)&&(event!=null&&old.eventId==event.id||event==null&&old.eventId==null))
    val ordered=if(recorded?.amounts?.keys==keys.toSet())recorded.weights.keys.filter{it in keys}+keys.filter{it !in recorded.weights} else keys
    val stableWeights=ordered.associateWith{weights[it].orEmpty()}+weights.filterKeys{it=="__tail"}
    val treat=TreatEntity(bookId,old?.id?:id(),activityId,event?.id,payer,total.minor,total.currency.name,base.minor,date,event?.merchant?:input!!.name.trim(),mode.name,json.encodeToString(stableWeights),(old?.revision?:0)+1)
    return PreparedTreat(treat,keys.mapIndexed{i,key->TreatAllocationEntity(bookId,treat.id,key,if(key=="ME")null else key,portions[i],bases[i])})
}
internal suspend fun LedgerRepository.writeTreat(change:PreparedTreat) {
    dao.putTreat(change.treat);dao.clearAllocations(change.treat.bookId,change.treat.id);dao.putAllocations(change.allocations)
}
suspend fun LedgerRepository.previewOtherTreat(bookId:String,input:OtherTreatInput):TreatReview=db.withTransaction {
    require(dao.features(bookId)?.activityMode==true){"请先开启本账本活动功能 / この帳簿のシーン機能を有効にしてください"}
    val snapshot=snapshot(dao.book(bookId)!!).first()
    val change=prepareTreat(bookId,input.activityId,null,input,input.friendIds,input.mode,input.weights)
    val next=snapshot.copy(treats=snapshot.treats.filter{it.id!=change.treat.id}+change.treat,allocations=snapshot.allocations.filter{it.treatId!=change.treat.id}+change.allocations)
    val checked=next.replay(next.source(change.treat),clock.millis())
    val review=TreatReview(snapshot,change,snapshot.friendBalances(input.activityId),checked.friendBalances(input.activityId))
    if(input.id==null||db.moneyDao().source(bookId,input.id).isEmpty())return@withTransaction review
    val prior=tripBasis(snapshot,listOf(input.activityId))
    var travel=emptyList<TravelImpact>()
    previewDeclarationWrite(snapshot,validate=true){
        check(commitOtherTreat(review))
        travel=tripChanges(snapshot(snapshot.book).first(),prior)
    }
    review.copy(travel=travel)
}
suspend fun LedgerRepository.commitOtherTreat(review:TreatReview):Boolean=db.withTransaction {
    val book=dao.book(review.change.treat.bookId)!!
    if(snapshot(book).first().reviewState()!=review.snapshot.reviewState())return@withTransaction false
    if(changedTrips(review.travel))return@withTransaction false
    writeTreat(review.change)
    val s=snapshot(book).first()
    persistRefunds(s,s.replay(s.source(review.change.treat),clock.millis()))
    recheckPayment(book.id,review.change.treat.id)
    true
}
suspend fun LedgerRepository.removeOtherTreat(bookId:String,id:String)=db.withTransaction {
    require(dao.features(bookId)?.activityMode==true){"请先开启本账本活动功能 / この帳簿のシーン機能を有効にしてください"}
    val old=dao.treat(bookId,id)?:error("互请记录不存在 / ごちそう記録がありません")
    require(old.deletedAt==null){"这次互请已删除 / このごちそうは削除済みです"}
    require(old.eventId==null){"本人付款请从原支出编辑或删除 / 自分の支払は元の支出を編集・削除してください"}
    dao.putTreat(old.copy(deletedAt=clock.millis(),revision=old.revision+1))
    recheckPayment(bookId,id)
}

suspend fun LedgerRepository.restoreOtherTreat(bookId:String,id:String)=db.withTransaction {
    require(dao.features(bookId)?.activityMode==true){"请先开启本账本活动功能 / この帳簿のシーン機能を有効にしてください"}
    val old=requireNotNull(dao.treat(bookId,id)){"互请记录不存在 / ごちそう記録がありません"}
    require(old.eventId==null&&old.deletedAt!=null)
    require(dao.activity(bookId,old.activityId)?.deletedAt==null)
    dao.putTreat(old.copy(deletedAt=null,revision=old.revision+1))
    recheckPayment(bookId,id,restoring=true)
}

/** Linked own payments use the current purchase, never the legacy copied treat name.
 * Independent other-paid records (and detached historical records) keep their own meaning. */
fun BookSnapshot.treatDisplayName(treat:TreatEntity):String =
    treat.eventId?.let{eventById[it]?.merchant}?:treat.name

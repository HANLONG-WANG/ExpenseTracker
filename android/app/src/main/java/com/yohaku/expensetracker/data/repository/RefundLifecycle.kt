package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.domain.model.EntryKind

/** The same visible/deletion-batch scope used when moving an original purchase. */
fun BookSnapshot.linkedLifecycleRefunds(event:EventEntity,restoring:Boolean):List<EventEntity> {
    if(restoring&&event.deletionGroupId!=null)return events.filter{it.id!=event.id&&it.deletedAt!=null&&it.deletionGroupId==event.deletionGroupId}
    if(event.kind!=EntryKind.EXPENSE.name)return emptyList()
    val linked=settlements.filter{it.originalEventId==event.id}.map{it.eventId}.toSet()
    return events.filter{it.id in linked&&if(restoring)(if(event.deletionGroupId!=null)it.deletionGroupId==event.deletionGroupId else it.deletionGroupId==null&&it.deletedAt==event.deletedAt) else it.deletedAt==null}
}

/** Records that went to the trash together and leave it together. [lead] stands for them; in a [batch] it is only one of several unrelated records. */
data class TrashGroup(val lead:EventEntity,val events:List<EventEntity>,val batch:Boolean) {
    /** One sum only when it means something: the same kind of record in one currency. */
    val totalMinor:Long? get()=if(events.distinctBy{it.kind to it.currency}.size==1)events.fold(0L){sum,e->Math.addExact(sum,e.amountMinor)}else null
}
fun BookSnapshot.trashGroup(lead:EventEntity):TrashGroup {
    val others=linkedLifecycleRefunds(lead,true)
    val refunds=settlements.filter{it.originalEventId==lead.id}.map{it.eventId}.toSet()
    return TrashGroup(lead,(listOf(lead)+others).sortedBy{it.date},others.any{it.id !in refunds})
}
fun BookSnapshot.trashGroups():List<TrashGroup> {
    val trashed=events.filter{it.deletedAt!=null}
    val groups=trashed.groupBy{it.deletionGroupId?:it.id}.values.map{group->trashGroup(group.firstOrNull{it.kind==EntryKind.EXPENSE.name}?:group.first())}
    // Refunds deleted with their purchase before groups were recorded belong to that purchase's row.
    val covered=groups.flatMap{g->g.events.filter{it.id!=g.lead.id}}.map{it.id}.toSet()
    return groups.filter{it.lead.id !in covered}.sortedBy{it.lead.deletedAt}
}

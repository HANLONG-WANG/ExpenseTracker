package com.yohaku.expensetracker.data.command

import com.yohaku.expensetracker.data.repository.LedgerRepository
import kotlinx.serialization.json.*

/** Travel rows are locally derived from these legacy writes. Never journal a stale trip snapshot. */
internal fun List<UndoRowChange>.changedActivities() = mapNotNull { row->
    if(row.before==row.after && !row.removed) return@mapNotNull null
    when(row.table) {
        "activities" -> row.after["id"]
        "activity_participants","activity_budgets" -> row.after["activityId"]
        else -> null
    }?.jsonPrimitive?.contentOrNull
}.distinct()

internal suspend fun LedgerRepository.travelRequirements(b:String,step:String,rows:List<UndoRowChange>):List<ConfirmationRequirement> =
    rows.changedActivities().mapNotNull { a->
        val t=db.travelDao().trip(b,a)?:return@mapNotNull null
        val activity=dao.activity(b,a)!!
        val count=db.travelDao().members(b,a).count{it.active}
        val dates="${activity.startDate} – ${activity.endDate}"
        val pending=t.reviewedStart!=activity.startDate || t.reviewedEnd!=activity.endDate
        val state=when {
            activity.deletedAt!=null -> "移入回收站，保留资料" to "ごみ箱に移動し資料を保持"
            activity.ended -> "已结束" to "終了済み"
            pending -> "重开时核对日期" to "再開時に日程を確認"
            !t.enabled -> "已关闭" to "オフ"
            else -> "同步日期与同行人" to "日程と同行者を同期"
        }
        requirement(step,ConfirmationKind.INFORMATION,buildJsonObject {
            put("generation",t.generation);put("baseline",t.baseline);put("trip",t.tripUuid);put("revision",t.revision);put("count",count);put("dates",dates);put("state",state.first)
        },"旅行 · ${activity.name} · $dates · ${count}人 · ${state.first}。不移动原付款。",
            "旅 · ${activity.name} · $dates · ${count}人 · ${state.second}。支払日は変更されません。")
    }

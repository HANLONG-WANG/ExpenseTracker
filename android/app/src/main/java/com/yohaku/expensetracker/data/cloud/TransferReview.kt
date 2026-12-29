package com.yohaku.expensetracker.data.cloud

import kotlinx.serialization.json.*

internal const val GENERAL_HEADER="请分析所附资料，以UTF-8文本返回结果。\n"
internal const val COMMAND_TRAILER="\n按附件 yohaku-command-protocol-v1.md 的约定，只返回一份 yohaku.command-plan v1 JSON。涉及流水时标明批行来源、前序步骤及金额依赖，事实由手机重算后确认。"
internal const val RECEIPT_HEADER="返回一份 yohaku.receipt-items v1，原样复制 bundle_id、book_id、record_id、receipt_id、record_revision、receipt_revision 和图片ID。"
internal const val MONTHLY_ZH="请按所附月度汇总、月度计划与账本结构，评估本月情况。评语写入 message，可选建议写入 steps，不得代替用户声明事实。请用中文回复。"
internal const val MONTHLY_JA="添付の月次集計・計画・帳簿構成から今月を振り返ってください。コメントは message、任意の提案は steps に記載し、利用者の事実確認を代行しないでください。日本語で回答してください。"

/** Display only. Never rebuild a request from this text. Keep unknown or user-authored lines intact. */
internal fun CloudTaskEntity.reviewNote():String {
    val raw=cloudJson.parseToJsonElement(requestJson).jsonObject["instructions"]?.jsonPrimitive?.content.orEmpty()
    return when {
        purpose=="travel"->raw
        purpose=="command" || purpose=="monthly-review"->{
            val note=if(raw.endsWith(COMMAND_TRAILER))raw.removeSuffix(COMMAND_TRAILER)
                else raw.removeSuffix(COMMAND_TRAILER.substringBefore("涉及流水"))
            if(purpose=="monthly-review" && note in setOf(MONTHLY_ZH,MONTHLY_JA))"" else note
        }
        type=="general"->raw.removePrefix(GENERAL_HEADER)
        type=="receipt" && raw.startsWith(RECEIPT_HEADER.dropLast(1))->{
            val old=RECEIPT_HEADER.dropLast(1)+"，不得猜测。\n"
            if(raw.startsWith(old))raw.removePrefix(old)
            else raw.substringAfter("\n"+RECEIPT_TASK_RULES.substringAfterLast('\n')+"\n",raw)
        }
        type=="statement" && raw.startsWith("目标账户：$accountId，名称：")->{
            val end="。仅返回该账户的一份 yohaku.statement v1。"
            val legacy=end+"入账日或发生日不明确时必须记入 issues，不得猜测。\n"
            if(raw.substringBefore('\n').endsWith(legacy.dropLast(1)))raw.substringAfter(legacy)
            else raw.substringAfter("\n"+STATEMENT_TASK_RULES.substringAfterLast('\n')+"\n",raw)
        }
        else->raw
    }
}

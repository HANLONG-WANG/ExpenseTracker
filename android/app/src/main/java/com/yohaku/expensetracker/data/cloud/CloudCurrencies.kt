package com.yohaku.expensetracker.data.cloud

import com.yohaku.expensetracker.domain.model.Currency
import java.io.File
import kotlinx.serialization.json.*

internal val legacyCurrencies=setOf("JPY","CNY","USD")
internal fun JsonObject.declaredCurrencies():Set<String> {
    val declaration=this["currencies"]?:return legacyCurrencies
    val offered=declaration.jsonArray.map{it.jsonPrimitive.content}
    return Currency.supported.map{it.name}.filterTo(linkedSetOf()){it in offered}
}

internal fun JsonElement.requireCurrencies(allowed:Set<String>) {
    val missing=linkedSetOf<String>()
    fun visit(value:JsonElement) {
        when(value){
            is JsonArray->value.forEach(::visit)
            is JsonObject->value.forEach{(k,v)->
                if((k=="currency"||k=="account_currency"||k.endsWith("Currency"))&&v is JsonPrimitive&&v.isString){
                    if(v.content !in allowed)missing+=v.content
                }else visit(v)
            }
            else->Unit
        }
    }
    visit(this)
    val codes=missing.joinToString("/")
    require(missing.isEmpty()){"工作台不支持本次资料中的 $codes，请升级工作台 / この依頼の $codes にはクラウドの更新が必要です"}
}

internal fun CloudTaskEntity.currencyScope()=cloudJson.parseToJsonElement(requestJson).jsonObject
    .getValue("context").jsonObject.declaredCurrencies()

/** Freeze the scope before the first POST, including when its response is lost.
 * The empty array exists only in a new local task. Old requests keep their exact bytes. */
internal fun CloudTaskEntity.negotiateCurrencies(types:JsonObject,files:List<CloudTransferEntity>):CloudTaskEntity {
    val server=(types[type]?.jsonObject?:JsonObject(emptyMap())).declaredCurrencies()
    val body=cloudJson.parseToJsonElement(requestJson).jsonObject
    val context=body.getValue("context").jsonObject
    val fresh=taskId==null&&context["currencies"]==JsonArray(emptyList())
    val allowed=if(fresh)server else server.intersect(context.declaredCurrencies())
    require(allowed.isNotEmpty()){"工作台没有共同币种 / 共通の通貨がありません"}
    context.requireCurrencies(allowed)
    for(file in files.filterNot{it.picked}){
        val source=when {
            file.manifestJson!=null->file.manifestJson
            File(file.path).name=="identifiers.json"||file.name in setOf("yohaku-ledger-context-v1.json","yohaku-monthly-review-v1.json","yohaku-records-v1.json")->File(file.path).readText()
            else->continue
        }
        cloudJson.parseToJsonElement(source).requireCurrencies(allowed)
    }
    if(!fresh)return this
    val scoped=JsonObject(context+("currencies" to JsonArray(allowed.map(::JsonPrimitive))))
    return copy(requestJson=JsonObject(body+("context" to scoped)).toString())
}

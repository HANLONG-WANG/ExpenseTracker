package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.ReceiptItemDocumentEntity
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import kotlinx.serialization.encodeToString
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*

/** Preserve decimal unit prices, including fractional JPY, while displaying currency grouping. */
internal fun receiptCurrencyText(value:String,currency:String):String {
    val c=Currency.valueOf(currency)
    val unsigned=value.removePrefix("-")
    val whole=java.text.DecimalFormat("#,##0",java.text.DecimalFormatSymbols(java.util.Locale.JAPAN)).format(unsigned.substringBefore('.').toBigInteger())
    val fraction=unsigned.substringAfter('.',"").padEnd(c.scale,'0')
    return (if(value.startsWith("-"))"−"else "")+c.symbol+whole+(if(fraction.isNotEmpty())".$fraction"else "")
}
/** [markUncertain] flags values the analysis was unsure of; only the review before saving shows it. */
@Composable internal fun ReceiptItemRows(record:ReceiptItemsRecord,knownSubtotal:java.math.BigDecimal,markUncertain:Boolean=false) {
    val t=LocalYohaku.current
    val narrow=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp<=360
    val quantityWidth=if(narrow)26.dp else 30.dp
    val priceWidth=if(narrow)48.dp else 56.dp
    val amountWidth=if(narrow)50.dp else 60.dp
    val gap=if(narrow)5.dp else 8.dp
    val numberSize=if(!narrow&&t.id=="journal")13 else 11
    val headerColor=if(t.id=="magazine")t.ink else if(t.id=="objects")Color(0xffdbc8a4)else t.line
    val rowColor=if(t.id=="journal")Color(0x59b4b9aa)else if(t.id=="objects")Color(0xffe6d9bd)else t.line
    Column(Modifier.fillMaxWidth().padding(top=7.dp)) {
        Row(Modifier.fillMaxWidth().drawBehind{drawLine(headerColor,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(t.id!="magazine")PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))else null)}.padding(vertical=10.dp),horizontalArrangement=Arrangement.spacedBy(gap)) {
            YText(word("商品","商品"),11,Modifier.weight(1f),color=t.muted)
            YText(word("数量","数量"),11,Modifier.width(quantityWidth),color=t.muted,textAlign=TextAlign.End)
            YText(word("单价","単価"),11,Modifier.width(priceWidth),color=t.muted,textAlign=TextAlign.End)
            YText(word("金额","金額"),11,Modifier.width(amountWidth),color=t.muted,textAlign=TextAlign.End)
        }
        record.items.forEach { item ->
            fun unsure(field:String)=markUncertain&&field in item.uncertain_fields
            fun shown(field:String,value:String)=if(unsure(field))"$value?"else value
            fun tone(field:String)=if(unsure(field))t.warm else t.ink
            Row(Modifier.fillMaxWidth().drawBehind{drawLine(rowColor,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(t.id=="objects")PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))else null)}.padding(vertical=13.dp),horizontalArrangement=Arrangement.spacedBy(gap),verticalAlignment=androidx.compose.ui.Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    YText(item.name?.let{shown("name",it)}?:word("名称待补","名称未入力"),if(t.id=="journal"&&!narrow)13 else 12,color=if(item.name!=null)tone("name")else t.ink,weight=if(t.id=="journal")FontWeight.Normal else FontWeight.Medium,lineHeightMultiplier=1.7f)
                    item.unit?.let{YText(word("单位：","単位：")+shown("unit",it),11,color=if(unsure("unit"))t.warm else t.muted)}
                    item.note?.let{YText(it,11,color=t.muted)}
                }
                YText(item.quantity?.let{shown("quantity",it)}?:"—",numberSize,Modifier.width(quantityWidth),color=if(item.quantity!=null)tone("quantity")else t.ink,number=true,textAlign=TextAlign.End,lineHeightMultiplier=1.7f)
                YText(item.unit_price?.let{shown("unit_price",receiptCurrencyText(it,record.currency))}?:"—",numberSize,Modifier.width(priceWidth),color=if(item.unit_price!=null)tone("unit_price")else t.ink,number=true,textAlign=TextAlign.End,lineHeightMultiplier=1.7f)
                YText(item.line_amount?.let{shown("line_amount",receiptCurrencyText(it,record.currency))}?:"—",numberSize,Modifier.width(amountWidth),color=if(item.line_amount!=null)tone("line_amount")else t.ink,number=true,textAlign=TextAlign.End,lineHeightMultiplier=1.7f)
            }
        }
        if(record.items.isEmpty())YText(word("尚无商品行","商品行はありません"),12,color=t.muted)
        Spacer(Modifier.height(5.dp))
        Row(Modifier.fillMaxWidth().drawBehind{drawLine(if(t.id=="objects")Color(0xffc6b289)else if(t.id=="magazine")t.ink else t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=if(t.id!="magazine")PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))else null)}.padding(top=14.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            YText(if(record.items.any{it.line_amount==null})word("已知小计","既知の小計")else word("商品小计","商品小計"),if(t.id=="journal")13 else 12,Modifier.weight(1f))
            YText(receiptCurrencyText(knownSubtotal.toPlainString(),record.currency),if(t.id=="journal")23 else 18,number=true)
        }
    }
}
@Composable private fun receiptAdjustmentName(type:String)=when(type){"tax"->word("税费","税");"discount"->word("折扣","割引");"shipping"->word("运费","送料");else->word("其他调整","その他調整")}
@Composable private fun ReceiptTotalRow(label:String,value:String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        YText(label,11,Modifier.weight(1f),color=LocalYohaku.current.muted)
        YText(value,12,Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}
@Composable internal fun ReceiptTotalLines(record:ReceiptItemsRecord,totals:ReceiptTotals) {
    record.adjustments.forEach { adjustment ->
        val type=receiptAdjustmentName(adjustment.type)
        ReceiptTotalRow(type+if(adjustment.included_in_items)word(" · 已含商品行","・商品行に含む")else word(" · 另计","・別計"),(if(adjustment.type=="discount")"−"else "+")+adjustment.amount)
        adjustment.note?.let{YText(it,11,color=LocalYohaku.current.muted)}
    }
    if(record.adjustments.any{!it.included_in_items})ReceiptTotalRow(word("已知合计","既知合計"),receiptCurrencyText(totals.knownTotal.toPlainString(),record.currency))
    ReceiptTotalRow(word("票面合计","レシート合計"),totals.declaredTotal?.let{receiptCurrencyText(it.toPlainString(),record.currency)}?:word("未知","不明"))
    // Only real gaps are worth a line; unknown amounts already read as "—" in the rows above.
    totals.differenceFromOriginal?.takeIf{it.signum()!=0}?.let{YText(word("与记账金额相差 ","記録額との差 ")+receiptCurrencyText(it.toPlainString(),record.currency),12,color=LocalYohaku.current.warm)}
    totals.differenceFromDeclared?.takeIf{it.signum()!=0}?.let{YText(word("商品合计与票面合计相差 ","商品合計とレシート合計の差 ")+receiptCurrencyText(it.toPlainString(),record.currency),11,color=LocalYohaku.current.warm)}
    record.issues.forEach{YText(it,11,color=LocalYohaku.current.warm)}
}

@Composable internal fun ReceiptProducts(s:BookSnapshot,eventId:String,vm:AppViewModel) {
    val documents by remember(s.book.id){vm.repository.db.fileWorkflowDao().items(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val receipt=s.receipts.find{it.eventId==eventId}?:return
    val document=documents.find{it.receiptId==receipt.id}
    if(document==null&&s.entryReceiptImages(eventId).isEmpty())return
    val event=s.visibleEvents.find{it.id==eventId}?:return
    val record=remember(document?.recordJson,receipt.revision,event.revision){document?.let{FileProtocols.json.decodeFromString<ReceiptItemsRecord>(it.recordJson)}
        ?:ReceiptItemsRecord(event.id,receipt.id,event.revision,receipt.revision,event.currency,s.entryReceiptImages(event.id).map{it.id},emptyList(),emptyList(),false,emptyList())}
    var editor by rememberSaveable(receipt.id){mutableStateOf(false)}
    if(document==null)YLink(word("填写商品明细","商品明細を入力"),{editor=true},Modifier.testTag("receipt-edit-items"))
    else {
        ThemeSection(word("买过的东西","買ったもの"),word("编辑","編集"),{editor=true},linkTag="receipt-edit-items")
        val totals=receiptTotals(record,FileMoney(event.currency,Money(Currency.valueOf(event.currency),event.amountMinor).decimal.toPlainString()))
        ReceiptPaper {
            if(event.revision!=record.record_revision||receipt.revision!=record.receipt_revision)YText(word("记录或图片在整理后有变化，请核对明细","整理後に記録か画像が変わっています。明細を確認してください"),12,color=LocalYohaku.current.warm)
            ReceiptItemRows(record,totals.knownItems)
            ReceiptTotalLines(record,totals)
            if(s.entryReceiptImages(eventId).any{it.id !in record.image_ids})YText(word("还有新增图片未整理","追加された画像が未整理です"),12,color=LocalYohaku.current.warm)
        }
    }
    if(editor)ReceiptItemEditor(s,document?:ReceiptItemDocumentEntity(s.book.id,receipt.id,receipt.id,FileProtocols.json.encodeToString(record),0,0),record,vm,{editor=false})
}

/** The keys an analysis may flag as unsure; anything else in the list is kept as it came. */
private fun ReceiptItem.withUncertain(key:String,on:Boolean)=copy(uncertain_fields=if(on)uncertain_fields+key else uncertain_fields-key)

/** A query pencilled beside the label: on means the value below is a guess. */
@Composable private fun UncertainMark(field:String,on:Boolean,onToggle:()->Unit) {
    val t=LocalYohaku.current;val haptics=com.yohaku.expensetracker.ui.haptics.LocalHaptics.current
    val label=word("$field 不确定","$field は不確か")
    val frame=when(t.id) {
        "journal"->Modifier.rotate(-6f).drawBehind{drawOval(if(on)t.warm else t.line,style=Stroke(1.2.dp.toPx(),pathEffect=if(on)null else PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(),2.dp.toPx()))))}
        "objects"->Modifier.background(if(on)Color(0xffe3b27e)else Color(0xfff2e7d4),RoundedCornerShape(8.dp))
        else->Modifier.border(1.dp,if(on)t.warm else t.line)
    }
    Box(Modifier.size(24.dp).semantics{contentDescription=label;selected=on}.clickable(role=Role.Checkbox){haptics.perform(if(on)Haptic.ToggleOff else Haptic.ToggleOn);onToggle()}.then(frame),contentAlignment=Alignment.Center) {
        YText("?",13,Modifier.clearAndSetSemantics{},color=if(on)if(t.id=="objects")Color(0xff6e3f1c)else t.warm else t.muted,lineHeightMultiplier=1.2f)
    }
}

@Composable private fun ReceiptItemEditor(s:BookSnapshot,document:ReceiptItemDocumentEntity,original:ReceiptItemsRecord,vm:AppViewModel,onClose:()->Unit) {
    val baseRevision=rememberSaveable(document.receiptId){document.revision}
    val start=rememberSaveable(document.receiptId){
        val noImages=s.entryReceiptImages(original.record_id).isEmpty()
        FileProtocols.json.encodeToString(if(noImages)original.retainingImages(emptySet())else original)
    }
    var raw by rememberSaveable(document.receiptId){mutableStateOf(start)}
    var rebound by rememberSaveable(document.receiptId){mutableStateOf(false)}
    var leaving by rememberSaveable(document.receiptId){mutableStateOf(false)}
    GuardUnsavedChanges(raw!=start)
    // One product or adjustment is open at a time, so the list stays readable.
    var opened by rememberSaveable(document.receiptId){mutableStateOf<String?>(null)}
    val edited=remember(raw){FileProtocols.json.decodeFromString<ReceiptItemsRecord>(raw)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val t=LocalYohaku.current
    fun update(record:ReceiptItemsRecord){raw=FileProtocols.json.encodeToString(record)}
    fun updateItem(index:Int,transform:(ReceiptItem)->ReceiptItem){update(edited.copy(items=edited.items.mapIndexed{i,item->if(i==index)transform(item)else item}))}
    fun updateAdjustment(index:Int,transform:(ReceiptAdjustment)->ReceiptAdjustment){update(edited.copy(adjustments=edited.adjustments.mapIndexed{i,v->if(i==index)transform(v)else v}))}
    if(leaving) {
        YSheet(word("放弃修改？","変更を破棄しますか？"),{leaving=false}) {
            YButton(word("继续编辑","編集を続ける"),{leaving=false},Modifier.fillMaxWidth().testTag("receipt-edit-continue"),primary=true)
            YButton(word("放弃修改","変更を破棄"),onClose,Modifier.fillMaxWidth().testTag("receipt-edit-discard"),danger=true)
        }
        return
    }
    YSheet(word("编辑商品明细","商品明細を編集"),{if(!busy)if(raw!=start)leaving=true else onClose()},
        info=word("只改商品信息，记录的金额和分类不变。留空表示未知，? 表示不确定。","商品情報だけを変更し、記録の金額とカテゴリは変わりません。空欄は不明、? は不確かを表します。")) {
        val images=s.entryReceiptImages(edited.record_id)
        val receipt=s.receipts.first{it.id==document.receiptId}
        val event=s.eventById.getValue(edited.record_id)
        val currentIds=images.map{it.id}
        if(currentIds.isNotEmpty()&&(edited.image_ids!=currentIds||edited.receipt_revision!=receipt.revision||edited.record_revision!=event.revision)){
            images.forEach{MediaThumbnail(vm.repository,it)}
            if(event.currency!=edited.currency)YText(word("记账币种已从 ${edited.currency} 改为 ${event.currency}，请逐项核对金额。","記録通貨は ${edited.currency} から ${event.currency} に変更されました。各金額を確認してください。"),12,color=t.warm)
            YButton(word("已核对，以当前图片作为来源","確認した現在の画像を出典にする"),{
                update(edited.copy(image_ids=currentIds,record_revision=event.revision,receipt_revision=receipt.revision,currency=event.currency,
                    items=edited.items.map{item->item.copy(image_ids=item.image_ids.filter{it in currentIds})}))
                rebound=true
            },Modifier.testTag("receipt-rebind-images"),enabled=!busy)
        }
        val narrow=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp<=360
        fun price(value:String)=runCatching{receiptCurrencyText(value,edited.currency)}.getOrDefault(value)
        edited.items.forEachIndexed { index,item -> key(item.item_id){
            val key="item-${item.item_id}"
            val left=listOfNotNull(item.quantity,item.unit_price?.let(::price)).joinToString(" × ")
            YDisclosure(item.name?.ifBlank{null}?:word("商品 ${index+1}","商品 ${index+1}"),opened==key,{opened=if(opened==key)null else key},Modifier.testTag("receipt-item-$index"),
                summary=listOfNotNull(left.ifEmpty{null},item.line_amount?.let(::price)).joinToString(" = ")+if(item.uncertain_fields.isEmpty())"" else word(" · 有不确定","・不確かな値あり"),toggleTag="receipt-item-toggle-$index") {
                @Composable fun field(name:String,key:String,value:String?,modifier:Modifier=Modifier,numeric:Boolean=true,write:ReceiptItem.(String?)->ReceiptItem) {
                    YField(name,value.orEmpty(),{v->updateItem(index){it.write(v.ifBlank{null})}},modifier.testTag("receipt-item-$key-$index"),numeric=numeric,
                        labelAccessory={UncertainMark(name,key in item.uncertain_fields){updateItem(index){it.withUncertain(key,key !in it.uncertain_fields)}}})
                }
                field(word("商品名","商品名"),"name",item.name,numeric=false){copy(name=it)}
                @Composable fun numbers(modifier:Modifier) {
                    field(word("数量","数量"),"quantity",item.quantity,modifier){copy(quantity=it)}
                    field(word("单价","単価"),"unit_price",item.unit_price,modifier){copy(unit_price=it)}
                    field(word("金额","金額"),"line_amount",item.line_amount,modifier){copy(line_amount=it)}
                }
                if(narrow)numbers(Modifier)
                else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){numbers(Modifier.weight(1f))}
                field(word("单位","単位"),"unit",item.unit,numeric=false){copy(unit=it)}
                YField(word("说明","説明"),item.note.orEmpty(),{v->updateItem(index){it.copy(note=v.ifBlank{null})}},multiline=true)
                if(rebound&&edited.receipt_revision==receipt.revision)images.forEachIndexed{imageIndex,image->
                    YToggle(word("来源图 ${imageIndex+1}","出典画像 ${imageIndex+1}"),image.id in item.image_ids,{checked->
                        updateItem(index){it.copy(image_ids=if(checked)it.image_ids+image.id else it.image_ids-image.id)}
                    })
                }
                YLink(word("移除此商品","この商品を削除"),{update(edited.copy(items=edited.items.filterIndexed{i,_->i!=index}))},Modifier.testTag("receipt-item-remove-$index"),arrow=false,danger=true)
            }
        } }
        YButton(word("＋ 商品","＋ 商品"),{val id=vm.repository.id();update(edited.copy(items=edited.items+ReceiptItem(id,edited.image_ids,emptyList())));opened="item-$id"},Modifier.testTag("receipt-add-item"),enabled=!busy)
        edited.adjustments.forEachIndexed { index,a ->
            val key="adjustment-$index"
            YDisclosure(receiptAdjustmentName(a.type),opened==key,{opened=if(opened==key)null else key},Modifier.testTag("receipt-adjustment-$index"),
                summary=listOfNotNull(a.amount.ifBlank{null}?.let(::price),word("已含商品行","商品行に含む").takeIf{a.included_in_items}).joinToString(" · "),toggleTag="receipt-adjustment-toggle-$index") {
                YSelect(word("调整类型","調整種別"),a.type,listOf("tax","discount","shipping","other").map{it to receiptAdjustmentName(it)},{type->updateAdjustment(index){it.copy(type=type)}})
                YField(word("调整金额","調整額"),a.amount,{amount->updateAdjustment(index){it.copy(amount=amount)}},numeric=true,displayLabel=word("金额","金額"))
                YToggle(word("已含于商品行","商品行に含まれる"),a.included_in_items,{included->updateAdjustment(index){it.copy(included_in_items=included)}})
                YLink(word("移除此项","この項目を削除"),{opened=null;update(edited.copy(adjustments=edited.adjustments.filterIndexed{i,_->i!=index}))},arrow=false,danger=true)
            }
        }
        YButton(word("＋ 税费或折扣","＋ 税・割引"),{opened="adjustment-${edited.adjustments.size}";update(edited.copy(adjustments=edited.adjustments+ReceiptAdjustment("tax","",false)))},Modifier.testTag("receipt-add-adjustment"),enabled=!busy)
        YField(word("票面合计","レシート合計"),edited.receipt_total.orEmpty(),{update(edited.copy(receipt_total=it.ifBlank{null}))},numeric=true)
        if(edited.issues.isNotEmpty())YText(word("待确认","確認事項"),t.type.label,color=t.muted)
        edited.issues.forEachIndexed{index,issue->Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            YField(word("待确认 ${index+1}","確認事項 ${index+1}"),issue,{v->update(edited.copy(issues=edited.issues.mapIndexed{i,old->if(i==index)v else old}))},Modifier.weight(1f).testTag("receipt-issue-$index"))
            YIconAction("close",word("移除","削除"),{update(edited.copy(issues=edited.issues.filterIndexed{i,_->i!=index}))},Modifier.testTag("receipt-issue-remove-$index"))
        }}
        YLink(word("＋ 待确认事项","＋ 確認事項"),{update(edited.copy(issues=edited.issues+""))},Modifier.testTag("receipt-issue-add"),arrow=false)
        YToggle(word("明细已补全","明細を補完済み"),edited.complete,{update(edited.copy(complete=it))})
        SheetDock {
            YButton(word("保存","保存"),{
                val result=edited.copy(issues=edited.issues.map{it.trim()}.filter{it.isNotEmpty()})
                vm.execute(onSuccess={vm.haptic(Haptic.Done);onClose()}){if(baseRevision==0||rebound)vm.repository.saveDirectReceiptItems(s.book.id,document.receiptId,baseRevision.takeIf{it!=0},result)else vm.repository.editReceiptItems(s.book.id,document.receiptId,baseRevision,result)}
            },Modifier.testTag("receipt-save-item-edits"),primary=true,enabled=!busy)
        }
    }
}

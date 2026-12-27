package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.yohaku.expensetracker.data.db.CategoryEntity
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.categoryEnabled
import com.yohaku.expensetracker.domain.budget.*
import com.yohaku.expensetracker.domain.category.resolveCategoryIcon
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlin.math.abs

@Composable internal fun categoryBudgetInfo()=word("只给想单独控制的分类设额度，其他分类照常算在总预算里。一级分类已经包含它的二级分类，合计时不重复相加。","個別に管理したいカテゴリだけ予算を設定し、ほかは総予算に含まれます。親カテゴリには子カテゴリが含まれ、合計に二重加算しません。")

@Composable internal fun ActivityCategoryBudgetEditor(
    s:BookSnapshot,values:Map<String,String>,onValues:(Map<String,String>)->Unit,total:String,
    pickerRows:List<String>?,onPicker:()->Unit,focusCategory:String?,onFocusCategory:(String?)->Unit,standalone:Boolean,submitted:Boolean
) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val currency=Currency.valueOf(s.book.currency)
    val ordered=orderedActivityCategories(s.categories)
    val available=ordered.filter{(s.categoryEnabled(it.id)||it.id in values)&&it.kind==EntryKind.EXPENSE.name}
    val rows=ordered.filter{it.id in values}
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val pickerOpen=pickerRows!=null
    val pickerRequester=remember{BringIntoViewRequester()}
    LaunchedEffect(pickerOpen){if(pickerOpen){withFrameNanos{};pickerRequester.bringIntoView()}}
    val expanded=rows.isNotEmpty()||pickerOpen
    Column(Modifier.fillMaxWidth().testTag("activity-category-section").then(if(t.id=="magazine"&&expanded&&!standalone)Modifier.padding(top=8.dp)else Modifier),verticalArrangement=Arrangement.spacedBy(if(objects)8.dp else 4.dp)) {
        if(expanded&&!standalone)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            val title=word("分类预算","カテゴリ予算")
            YText((if(journal)"✎ "else "")+title,if(journal)19 else if(objects)14 else 17,color=if(journal)t.warm else t.ink)
            YInfo(title,categoryBudgetInfo())
        }
        if(!pickerOpen&&rows.isNotEmpty())Column(Modifier.fillMaxWidth().then(if(journal)Modifier.drawBehind{drawLine(t.line,Offset(2.dp.toPx(),0f),Offset(2.dp.toPx(),size.height),1.dp.toPx(),pathEffect=dashes())}.padding(start=12.dp)else Modifier),verticalArrangement=Arrangement.spacedBy(if(objects)10.dp else 0.dp)) {
            rows.forEachIndexed{index,c->key(c.id){
                Column {
                    ActivityCategoryAmountRow(c,s.categories,index,c.parentId in values,values.getValue(c.id),{onValues(values+(c.id to it))},{onValues(values-c.id);if(focusCategory==c.id)onFocusCategory(null)},currency,focusCategory==c.id,{onFocusCategory(null)})
                    if(submitted&&!validActivityAmount(values.getValue(c.id),currency))ActivityFieldError(word("请填写额度，或点 × 移除","予算を入力するか × で削除してください"))
                }
            }}
        }
        if(!pickerOpen)ActivityCategoryAddButton(if(standalone||rows.isNotEmpty())word("＋ 添加分类","＋ カテゴリを追加")else word("＋ 分类预算","＋ カテゴリ予算"),{
            focus.clearFocus()
            keyboard?.hide()
            onPicker()
        },Modifier.padding(top=if(objects)4.dp else 12.dp).testTag("activity-category-add"))
        else {
            // Existing rows, including one whose amount is being corrected, require explicit removal.
            CategoryGroupPicker("activity-category",word("选择分类","カテゴリを選択"),s.categories,available,values.keys,false,
                {id->onValues(if(id in values)values-id else values+(id to ""))},null,pickerRequester,lockedIds=pickerRows.orEmpty().toSet())
        }
        if(!pickerOpen&&rows.isNotEmpty())ActivityCategorySummary(s.categories,values,total,currency)
    }
}

@Composable private fun ActivityCategoryAddButton(label:String,onClick:()->Unit,modifier:Modifier=Modifier) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "magazine"->Modifier.border(1.dp,t.line)
        "journal"->Modifier.rotate(-.3f).dashedBorder(t.accent,3.dp)
        else->Modifier.background(Color(0xfffff9eb),RoundedCornerShape(12.dp)).border(1.dp,Color(0xffdcc4a0),RoundedCornerShape(12.dp))
    }
    Box(modifier.fillMaxWidth().then(frame).clickable(role=Role.Button,onClick=onClick).padding(12.dp),contentAlignment=Alignment.Center) {
        YText(label,t.type.label,color=t.accent)
    }
}

@Composable private fun ActivityCategoryAmountRow(c:CategoryEntity,categories:List<CategoryEntity>,index:Int,nested:Boolean,value:String,onValue:(String)->Unit,onRemove:()->Unit,currency:Currency,requestFocus:Boolean,onFocused:()->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val requester=remember{FocusRequester()}
    val viewRequester=remember{BringIntoViewRequester()}
    var focused by remember{mutableStateOf(false)}
    val imeBottom=WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(requestFocus){if(requestFocus){withFrameNanos{};requester.requestFocus();onFocused()}}
    LaunchedEffect(focused,imeBottom){if(focused){withFrameNanos{};viewRequester.bringIntoView()}}
    val frame=if(objects)Modifier.shadow(1.dp,RoundedCornerShape(15.dp)).background(t.surface,RoundedCornerShape(15.dp)).border(1.dp,Color(0xfff1e4cf),RoundedCornerShape(15.dp)).padding(start=10.dp,end=6.dp,top=9.dp,bottom=9.dp)
        else Modifier.bottomRule(t.line,journal).padding(vertical=if(journal)6.dp else 11.dp)
    Row(Modifier.fillMaxWidth().testTag("activity-category-row-${c.id}").bringIntoViewRequester(viewRequester).then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(objects)8.dp else 9.dp)) {
        if(t.id=="magazine")Spacer(Modifier.width(if(nested)14.dp else 0.dp))
        else if(nested)Spacer(Modifier.width(if(journal)10.dp else 8.dp))
        if(!nested)CategoryIconBadge(resolveCategoryIcon(c.id,categories),CategoryBadge.SMALL)
        val parent=categories.find{it.id==c.parentId}
        val name=buildAnnotatedString {
            if(parent!=null&&!nested)withStyle(SpanStyle(color=t.muted,fontSize=(if(journal)13 else 12).sp)){append(parent.name+if(objects)" /\n"else " / ")}
            append(c.name)
        }
        Text(name,Modifier.weight(1f),color=t.ink,fontFamily=t.body,fontSize=(if(journal)16 else 13).sp,maxLines=if(objects)2 else 1,overflow=TextOverflow.Ellipsis)
        val amountFrame=if(objects)Modifier.background(Color(0xfff7efdf),RoundedCornerShape(11.dp)).border(1.dp,Color(0xffe7d7bc),RoundedCornerShape(11.dp)).padding(horizontal=8.dp,vertical=7.dp)
            else Modifier.bottomRule(if(journal)t.accent else t.ink).padding(bottom=2.dp)
        Row(Modifier.then(amountFrame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)) {
            YText(currency.symbol,if(journal)14 else 12,color=t.muted,number=true)
            val label=c.name+word("预算","予算")
            BasicTextField(value,onValue,Modifier.width(if(objects)68.dp else 80.dp).heightIn(min=30.dp).wrapContentHeight().testTag("activity-category-amount-${c.id}").semantics{contentDescription=label}.focusRequester(requester).onFocusChanged{focused=it.isFocused},
                singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),cursorBrush=SolidColor(t.accent),
                textStyle=TextStyle(color=if(journal)t.accent else t.ink,fontFamily=t.number,fontSize=(if(journal)20 else if(objects)16 else 18).sp,textAlign=TextAlign.End),
                decorationBox={inner->Box(contentAlignment=Alignment.CenterEnd){if(value.isEmpty())YText(word("填额度","予算額"),if(journal)14 else 12,color=t.muted,number=true);inner()}})
        }
        val removeLabel=word("移除${c.name}预算","${c.name}の予算を削除")
        Box(Modifier.size(40.dp).testTag("activity-category-remove-${c.id}").semantics{contentDescription=removeLabel}.clickable(role=Role.Button,onClick=onRemove),contentAlignment=Alignment.Center) {
            Box(if(objects)Modifier.size(26.dp).background(Color(0xfff0e2ca),RoundedCornerShape(9.dp))else Modifier,contentAlignment=Alignment.Center){YText("×",if(journal)17 else 15,color=if(journal)t.warm else t.muted)}
        }
    }
}

/** Single-choice category field: the form's select trigger opening the same grouped menu as activity budgets. */
@Composable internal fun CategorySelectField(label:String,categories:List<CategoryEntity>,available:List<CategoryEntity>,selected:String?,onSelect:(String)->Unit,modifier:Modifier=Modifier) {
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    var open by remember{mutableStateOf(false)}
    val requester=remember{BringIntoViewRequester()}
    // Show the first choices with the heading, even when the full list is taller than the sheet.
    val reveal=with(LocalDensity.current){(180.dp*fontScale).toPx()}
    LaunchedEffect(open){if(open){withFrameNanos{};requester.bringIntoView(Rect(0f,0f,1f,reveal))}}
    val current=categories.find{it.id==selected}
    Column(modifier.fillMaxWidth().testTag("select-field-$label")) {
        YSelectTrigger(label,open,{open=!open}) {
            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(current==null)YText(word("请选择分类","カテゴリを選択"),if(journal)14 else 12,color=t.muted)
                else {
                    CategoryIconBadge(resolveCategoryIcon(current.id,categories),CategoryBadge.SMALL)
                    val parent=categories.find{it.id==current.parentId}
                    Text(buildAnnotatedString {
                        if(parent!=null)withStyle(SpanStyle(color=t.muted)){append(parent.name+" / ")}
                        append(current.name)
                    },Modifier.weight(1f),color=t.ink,fontFamily=t.body,fontSize=(if(journal)14 else 12).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
        if(open) {
            Spacer(Modifier.height(8.dp))
            CategoryGroupPicker("category-select",word("选择分类","カテゴリを選択"),categories,available,setOfNotNull(selected),true,{onSelect(it);open=false},{open=false},requester)
        }
    }
}

/** Grouped category menu. Only pre-existing rows are locked. New picks can be toggled before entering amounts. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun CategoryGroupPicker(tag:String,heading:String,categories:List<CategoryEntity>,available:List<CategoryEntity>,marked:Set<String>,selecting:Boolean,onPick:(String)->Unit,onClose:(()->Unit)?,requester:BringIntoViewRequester,lockedIds:Set<String> = emptySet()) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val frame=when(t.id){
        "magazine"->Modifier.background(t.surface).border(1.dp,t.ink).padding(horizontal=14.dp,vertical=4.dp)
        "journal"->Modifier.padding(top=14.dp).rotate(.4f).shadow(3.dp,clip=false).background(Color(0xfffffbef)).drawBehind{
            val left=(size.width-64.dp.toPx())/2
            drawRect(Color(0xd9decb96),Offset(left,-8.dp.toPx()),androidx.compose.ui.geometry.Size(64.dp.toPx(),17.dp.toPx()))
            for(i in 0..6)drawLine(Color(0x40ffffff),Offset(left+i*9.dp.toPx(),-8.dp.toPx()),Offset(left+i*9.dp.toPx(),9.dp.toPx()),4.dp.toPx())
        }.padding(start=14.dp,end=14.dp,top=18.dp,bottom=12.dp)
        else->Modifier.background(Color(0xfff3e7d2),RoundedCornerShape(18.dp)).padding(12.dp)
    }
    Column(Modifier.fillMaxWidth().testTag("$tag-picker").then(frame),verticalArrangement=Arrangement.spacedBy(if(objects)10.dp else 4.dp)) {
        // Bring the menu heading into view even when the complete menu exceeds the sheet viewport.
        Row(Modifier.fillMaxWidth().bringIntoViewRequester(requester).then(if(objects)Modifier else Modifier.bottomRule(t.line,journal)),verticalAlignment=Alignment.CenterVertically) {
            YText(heading,if(journal)14 else 12,Modifier.weight(1f),color=if(journal)t.warm else t.muted)
            if(onClose!=null)YLink(word("收起","閉じる"),onClose,Modifier.testTag("$tag-picker-close"))
        }
        val groups=categories.filter{it.parentId==null}.map{parent->parent to available.filter{it.parentId==parent.id}}.filter{(parent,children)->parent in available||children.isNotEmpty()}
        groups.forEachIndexed{index,(parent,children)->
            // The last group needs no rule when nothing follows it inside the frame.
            val ruled=index<groups.lastIndex
            Column(Modifier.fillMaxWidth().then(if(objects)Modifier.background(t.surface,RoundedCornerShape(14.dp)).padding(8.dp)else (if(ruled)Modifier.bottomRule(t.line,journal)else Modifier).padding(vertical=4.dp))) {
                if(parent in available)CategoryGroupOption(tag,parent,categories,parent.id in marked,parent.id in lockedIds,selecting,false,onPick)
                else YText(parent.name,if(journal)16 else 13,Modifier.padding(vertical=8.dp),color=t.muted)
                if(children.isNotEmpty()) {
                    if(t.id=="magazine")Column(Modifier.padding(start=30.dp)) {
                        children.chunked(2).forEach{pair->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            pair.forEach{child->CategoryGroupOption(tag,child,categories,child.id in marked,child.id in lockedIds,selecting,true,onPick,Modifier.weight(1f))}
                            if(pair.size==1)Spacer(Modifier.weight(1f))
                        }}
                    }else FlowRow(Modifier.padding(start=if(journal)22.dp else 4.dp,top=4.dp,bottom=2.dp),horizontalArrangement=Arrangement.spacedBy(if(journal)16.dp else 6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        children.forEach{child->CategoryGroupOption(tag,child,categories,child.id in marked,child.id in lockedIds,selecting,true,onPick)}
                    }
                }
            }
        }
    }
}

@Composable private fun CategoryGroupOption(tag:String,c:CategoryEntity,categories:List<CategoryEntity>,marked:Boolean,locked:Boolean,selecting:Boolean,child:Boolean,onPick:(String)->Unit,modifier:Modifier=Modifier) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val chosen=marked&&!locked
    val mark=if(!locked)word("已选","選択中")else word("已添加","選択済み")
    val chip=if(objects&&child)Modifier.background(if(chosen)Color(0xfff0e2ca)else Color(0xfff7efdf),RoundedCornerShape(9.dp)).border(1.dp,if(chosen)t.accent else Color(0xffe7d7bc),RoundedCornerShape(9.dp))else Modifier
    val action=if(selecting)Modifier.semantics{selected=marked}.clickable(role=Role.Button){onPick(c.id)}
        else Modifier.toggleable(marked,enabled=!locked,role=Role.Checkbox){onPick(c.id)}
    Row(modifier.then(if(!child)Modifier.fillMaxWidth()else Modifier).alpha(if(locked&&objects).45f else 1f).then(chip).testTag("$tag-option-${c.id}").semantics{if(locked)stateDescription=mark}.then(action).padding(horizontal=if(objects)if(child)9.dp else 4.dp else 0.dp,vertical=if(child)6.dp else 8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(child)5.dp else 8.dp)) {
        if(journal)Box(Modifier.size(15.dp).rotate(-4f).background(if(marked)Color(0xffdae1d3)else Color.Transparent,RoundedCornerShape(2.dp)).border(1.dp,if(locked)t.muted else t.accent,RoundedCornerShape(2.dp)),contentAlignment=Alignment.Center){if(marked)YText("✓",12,color=if(locked)t.muted else t.accent,lineHeightMultiplier=1f)}
        else if(!child)CategoryIconBadge(resolveCategoryIcon(c.id,categories),CategoryBadge.SMALL)
        YText(c.name,if(journal)if(child)14 else 16 else if(child)12 else 14,if(!child||t.id=="magazine")Modifier.weight(1f)else Modifier,color=if(locked)t.muted else if(chosen)t.accent else t.ink)
        if(marked&&!journal)YText(mark,if(journal)13 else 11,color=t.warm)
    }
}

@Composable private fun ActivityCategorySummary(categories:List<CategoryEntity>,values:Map<String,String>,total:String,currency:Currency) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    // Drafts may be incomplete while typing. Only saving reports parse errors.
    val parsed=runCatching{values.filterValues{it.isNotBlank()}.mapValues{Money.parse(it.value,currency).minor}}.getOrNull()
    val limit=total.takeIf{it.isNotBlank()}?.let{runCatching{Money.parse(it,currency).minor}.getOrNull()}
    val sum=parsed?.let{activityCategoryBudgetTotal(categories,it)}
    val over=sum!=null&&limit!=null&&sum>limit
    val ink=if(over)t.warm else t.ink
    val frame=when(t.id){
        "magazine"->Modifier.drawBehind{drawLine(ink,Offset.Zero,Offset(size.width,0f),1.5.dp.toPx())}.padding(top=12.dp)
        "journal"->Modifier
        else->Modifier.drawBehind{
            val edge=Path().apply{moveTo(0f,0f);lineTo(size.width,0f);lineTo(size.width,size.height-5.dp.toPx());var x=size.width;while(x>0){lineTo(x-3.dp.toPx(),size.height);lineTo(x-6.dp.toPx(),size.height-5.dp.toPx());x-=6.dp.toPx()};lineTo(0f,0f);close()}
            drawPath(edge,Color(0xfffffefa))
        }.padding(start=16.dp,end=16.dp,top=14.dp,bottom=20.dp)
    }
    Column(Modifier.fillMaxWidth().padding(top=14.dp).testTag("activity-category-summary").then(frame),verticalArrangement=Arrangement.spacedBy(if(journal)2.dp else 7.dp)) {
        @Composable fun line(label:String,value:Long?,rest:Boolean=false) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                YText(label,if(journal)14 else 12,Modifier.weight(1f),color=if(over||rest&&journal)t.warm else t.muted)
                YText(value?.let{Money(currency,it).display()}?:"—",if(rest)if(journal)22 else if(objects)19 else 20 else if(journal)17 else if(objects)14 else 15,number=true,color=if(rest&&journal)t.warm else ink)
            }
        }
        line(word("分类合计","カテゴリ合計"),sum)
        if(total.isNotBlank()) {
            line(word("总预算","総予算"),limit)
            val ratio=if(sum==null||limit==null)0f else if(limit==0L)if(sum>0)1f else 0f else (sum.toDouble()/limit).toFloat().coerceIn(0f,1f)
            Canvas(Modifier.fillMaxWidth().padding(vertical=4.dp).height(if(journal||objects)6.dp else 3.dp)) {
                val color=if(over)t.warm else t.accent
                if(journal) {
                    val wave=Path().apply{moveTo(0f,size.height/2);var x=0f;while(x<size.width){quadraticTo(x+2.5.dp.toPx(),-2.dp.toPx(),x+5.dp.toPx(),size.height/2);quadraticTo(x+7.5.dp.toPx(),size.height+2.dp.toPx(),x+10.dp.toPx(),size.height/2);x+=10.dp.toPx()}}
                    drawPath(wave,t.line,style=Stroke(1.dp.toPx()));clipRect(right=size.width*ratio){drawPath(wave,color,style=Stroke(1.5.dp.toPx()))}
                }else {
                    drawLine(t.line,Offset(0f,size.height/2),Offset(size.width,size.height/2),if(objects)size.height else 1.dp.toPx(),cap=if(objects)StrokeCap.Round else StrokeCap.Butt)
                    if(ratio>0)drawLine(color,Offset(0f,size.height/2),Offset(size.width*ratio,size.height/2),size.height,cap=if(objects)StrokeCap.Round else StrokeCap.Butt)
                }
            }
            line(if(over)word("超出总预算","総予算を超過")else word("未分到分类","カテゴリ未配分"),if(sum!=null&&limit!=null)abs(limit-sum)else null,true)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.dashes()=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))
private fun Modifier.bottomRule(color:Color,dashed:Boolean=false)=drawBehind{drawLine(color,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(dashed)dashes()else null)}
private fun Modifier.dashedBorder(color:Color,radius:Dp)=drawBehind{drawRoundRect(color,cornerRadius=androidx.compose.ui.geometry.CornerRadius(radius.toPx()),style=Stroke(1.dp.toPx(),pathEffect=dashes()))}

package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.BookOverview
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun BooksScreen(books:List<BookOverview>,current:String,onSelect:(String)->Unit,onCreate:()->Unit,onEdit:(String)->Unit,onManage:()->Unit={}){
    Column(Modifier.fillMaxWidth().testTag("books-page"),verticalArrangement=Arrangement.spacedBy(15.dp)){
        YPageHeader(pageName("books"),action={YLink(word("管理","管理"),onManage,Modifier.testTag("books-manage-lifecycle"))})
        books.forEach{overview->BookCard(overview,overview.book.id==current,{onEdit(overview.book.id)}){onSelect(overview.book.id)}}
        YButton(word("新建账本","帳簿を作成"),onCreate,Modifier.padding(top=8.dp).testTag("books-create"),primary=true)
    }
}

/** Tapping the card switches to the book; the check marks the one in use, and the pencil edits it without switching. */
@Composable internal fun BookCard(overview:BookOverview,selected:Boolean,onEdit:(()->Unit)?=null,onClick:()->Unit){
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=if(objects)RoundedCornerShape(21.dp,21.dp,25.dp,21.dp) else RoundedCornerShape(0.dp)
    Box(Modifier.fillMaxWidth().testTag("book-choice-${overview.book.id}").selectable(selected,role=Role.RadioButton,onClick={haptics.perform(Haptic.Select);onClick()})){
        if(journal||objects)Box(Modifier.matchParentSize().offset(x=if(journal)2.dp else 0.dp,y=if(journal)3.dp else 4.dp).background(if(journal)Color(0x0b927850) else Color(0x18d4c3a8),shape))
        val edge=when(t.id) {
            "journal"->Modifier.drawBehind{val s=(if(selected)1.6f else 1f).dp.toPx();drawRect(if(selected)t.accent else Color(0xffc8beaa),topLeft=Offset(s/2,s/2),size=androidx.compose.ui.geometry.Size(size.width-s,size.height-s),style=Stroke(s,pathEffect=if(selected)null else paperDash()))}
            "objects"->if(selected)Modifier.border(2.dp,Color(0xffb97550),shape)else Modifier
            else->Modifier.drawBehind{drawLine(t.ink,Offset(0f,.5.dp.toPx()),Offset(size.width,.5.dp.toPx()),(if(selected)3 else 1).dp.toPx());drawLine(t.line,Offset(0f,size.height-.5.dp.toPx()),Offset(size.width,size.height-.5.dp.toPx()),1.dp.toPx())}
        }
        Row(Modifier.fillMaxWidth().background(if(journal||objects)t.surface else Color.Transparent,shape).then(edge).padding(start=if(objects)17.dp else if(journal)15.dp else 0.dp,end=if(objects)9.dp else if(journal)8.dp else 0.dp,top=16.dp,bottom=16.dp),horizontalArrangement=Arrangement.spacedBy(13.dp),verticalAlignment=Alignment.CenterVertically){
            BookSymbol()
            Column(Modifier.weight(1f)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    YText(overview.book.name,if(journal)18 else 16,Modifier.weight(1f,fill=false),weight=if(journal)FontWeight.Normal else FontWeight.Medium,lineHeightMultiplier=1.4f)
                    if(selected)YIcon("check",Modifier.size(17.dp),t.accent)
                }
                val money=overview.monthlyBudgetMinor?.let{word("月预算 ","月予算 ")+Money(Currency.valueOf(overview.book.currency),it).display()}
                YText(listOfNotNull(overview.book.currency,"${overview.accountCount} "+word("个账户","口座"),money).joinToString(" · "),t.type.label,Modifier.padding(top=5.dp),color=t.muted,lineHeightMultiplier=1.4f)
            }
            onEdit?.let{YIconButton("edit",word("编辑 ${overview.book.name}","${overview.book.name}を編集"),it,Modifier.testTag("book-edit-${overview.book.id}"))}
        }
    }
}

@Composable private fun BookSymbol(){
    val t=LocalYohaku.current;val objects=t.id=="objects";val journal=t.id=="journal"
    val shape=if(objects)RoundedCornerShape(6.dp,11.dp,11.dp,6.dp) else RoundedCornerShape(if(journal)2.dp else 0.dp)
    val line=if(objects)Color(0xffd4af7f) else if(journal)t.line else t.ink
    Box(Modifier.size(44.dp,52.dp).then(if(journal||objects)Modifier.rotate(-3f) else Modifier).clip(shape).background(if(objects)Color(0xffe3c59a) else if(journal)t.surface else Color.Transparent,shape).drawWithContent{drawContent();drawRect(if(objects)Color(0xffbb8857) else if(journal)t.warm else t.ink,size=androidx.compose.ui.geometry.Size((if(objects)5.dp else 4.dp).toPx(),size.height))}.border(1.dp,line,shape).padding(start=if(objects)5.dp else 4.dp,end=1.dp,top=1.dp,bottom=1.dp),contentAlignment=Alignment.Center){YIcon("life",Modifier.size(22.dp))}
}


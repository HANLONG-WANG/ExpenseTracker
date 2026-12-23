package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Both ends of the movement hold their own account, amount and state: a ruled spread, one torn paper, two pouches. */
@Composable internal fun TransferPair(from:@Composable ColumnScope.()->Unit,to:@Composable ColumnScope.()->Unit,onSwap:(()->Unit)?) {
    val t=LocalYohaku.current
    val stacked=LocalConfiguration.current.screenWidthDp<=360||LocalDensity.current.fontScale>1.15f
    val swapLabel=word("互换两端","出金と入金を入れ替え")
    @Composable fun arrow(modifier:Modifier) {
        if(onSwap!=null)YIconAction("transfer",swapLabel,onSwap,modifier.testTag("transfer-swap"))
        else Box(modifier.size(44.dp),contentAlignment=Alignment.Center){YText(if(stacked)"↓" else "→",if(t.id=="journal")28 else 22,Modifier.clearAndSetSemantics{},color=if(t.id=="journal")t.warm else t.accent,number=true,lineHeightMultiplier=1f)}
    }
    @Composable fun side(incoming:Boolean,modifier:Modifier,content:@Composable ColumnScope.()->Unit) {
        val tag=if(incoming)"transfer-side-to" else "transfer-side-from"
        if(t.id!="objects")Column(modifier.testTag(tag).padding(vertical=14.dp),verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
        else {
            val shape=RoundedCornerShape(12.dp,12.dp,20.dp,14.dp)
            val edge=if(incoming)Color(0xffcdd2b9)else Color(0xffd0b084)
            Box(modifier.testTag(tag)) {
                Box(Modifier.matchParentSize().offset(y=4.dp).background(Color(0x26bda176),shape))
                Column(Modifier.fillMaxWidth().background(if(incoming)Color(0xfff0f1e4)else Color(0xfff6ead2),shape).border(1.dp,edge,shape).drawBehind{
                    // The pouch flap.
                    drawRoundRect(if(incoming)Color(0xffe2e6d2)else Color(0xffead7b3),size=androidx.compose.ui.geometry.Size(size.width,13.dp.toPx()),cornerRadius=androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()))
                    drawLine(edge,Offset(0f,13.dp.toPx()),Offset(size.width,13.dp.toPx()),1.dp.toPx(),pathEffect=paperDash())
                }.padding(start=11.dp,end=11.dp,top=26.dp,bottom=8.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
            }
        }
    }
    val frame=when(t.id) {
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),2.dp.toPx());drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}
        "journal"->Modifier.background(Color(0xfffff8e7)).drawBehind{
            drawRect(t.line,style=Stroke(1.dp.toPx(),pathEffect=paperDash()))
            drawRect(Color(0x90c6c3a5),Offset(size.width/2-27.dp.toPx(),-6.dp.toPx()),androidx.compose.ui.geometry.Size(54.dp.toPx(),13.dp.toPx()))
        }.padding(horizontal=13.dp)
        else->Modifier
    }
    if(stacked)Column(Modifier.fillMaxWidth().testTag("transfer-pair").then(frame),horizontalAlignment=Alignment.CenterHorizontally) {
        side(false,Modifier.fillMaxWidth(),from);arrow(Modifier);side(true,Modifier.fillMaxWidth(),to)
    }else Row(Modifier.fillMaxWidth().testTag("transfer-pair").then(frame),verticalAlignment=Alignment.Top) {
        side(false,Modifier.weight(1f),from)
        arrow(Modifier.padding(top=22.dp).width(if(t.id=="objects")44.dp else 40.dp))
        side(true,Modifier.weight(1f),to)
    }
}
/** The arrival that follows the outgoing amount; tap it only when the bank paid in something else. */
@Composable internal fun TransferArrival(amount:String,currency:String,onEdit:()->Unit) {
    val t=LocalYohaku.current
    val action=word("单独填写到账金额","入金額を別に入力")
    Column(Modifier.fillMaxWidth().testTag("transfer-arrival").clickable(role=Role.Button,onClickLabel=action,onClick=onEdit),verticalArrangement=Arrangement.spacedBy(if(t.id=="journal")6.dp else 10.dp)) {
        YText(currency,t.type.label,color=t.muted,lineHeightMultiplier=1.4f,cssLineBox=true)
        YText(amount,if(t.id=="journal")26 else 21,Modifier.padding(vertical=10.dp),number=true,color=t.muted,lineHeightMultiplier=1.4f,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable internal fun AccountTransferShortcut(onClick:()->Unit) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current
    val shape=RoundedCornerShape(if(t.id=="objects")12.dp else 0.dp)
    val frame=when(t.id){
        "magazine"->Modifier.border(1.dp,t.ink)
        "journal"->Modifier.background(Color(0xfffaf2da)).drawBehind{drawRect(t.warm,style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))))}
        else->Modifier.background(Color(0xfff0e2ca),shape).border(1.dp,Color(0xffdcc5a3),shape)
    }
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().then(frame).then(Modifier.clickable(onClick={haptics.perform(Haptic.Compose);onClick()})).testTag("account-detail-transfer").padding(15.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
        YIcon("transfer",Modifier.size(19.dp),t.accent)
        YText(word("从这个账户转账 / 换汇","この口座から振替・両替"),if(t.id=="journal")14 else 12,color=t.accent)
    }
}

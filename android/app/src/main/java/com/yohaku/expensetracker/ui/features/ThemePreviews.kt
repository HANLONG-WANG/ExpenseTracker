package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*

/** What a screen reader hears instead of the drawing. */
@Composable private fun themeLook(id:String)=when(id){"magazine"->word("松绿与留白，编辑式排版","深緑と余白、誌面のような組版");"journal"->word("纸页与墨蓝，手写批注感","紙と青いインク、手書きの手帳");else->word("陶土橙与黄油色，日常小物","テラコッタとバター色、暮らしの小物")}

/** The three themes side by side, each drawn with its own type and paper; the welcome page and the setup sheet use it. */
@Composable internal fun ThemeThumbnails(selected:String,onSelect:(String)->Unit) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current
    Row(Modifier.fillMaxWidth().selectableGroup().testTag("theme-thumbnails"),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        themeChoices().forEach{(id,name)->
            val look=themeLook(id)
            Column(Modifier.weight(1f).testTag("theme-choice-$id").selectable(id==selected,role=Role.RadioButton){haptics.perform(Haptic.Select,theme=id);onSelect(id)}.semantics{contentDescription=look},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Box(Modifier.border(if(id==selected)2.dp else 1.dp,if(id==selected)t.accent else t.line,RoundedCornerShape(if(t.id=="objects")12.dp else 0.dp)).padding(4.dp)){ThemePreview(id)}
                YText(name,t.type.label,color=if(id==selected)t.accent else t.muted,lineHeightMultiplier=1.4f,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable internal fun ThemeCard(id:String,name:String,selected:Boolean,onSelect:()->Unit) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current;val objects=t.id=="objects";val journal=t.id=="journal"
    val look=themeLook(id)
    val shape=RoundedCornerShape(if(objects)20.dp else 0.dp)
    val edge=if(journal)Modifier.drawBehind{drawRect(if(selected)t.accent else t.line,style=Stroke((if(selected)2 else 1).dp.toPx(),pathEffect=if(selected)null else paperDash()))}
        else Modifier.border(if(selected)2.dp else 1.dp,if(selected)t.accent else t.line,shape)
    Column(Modifier.fillMaxWidth().testTag("theme-choice-$id").selectable(selected,role=Role.RadioButton){haptics.perform(Haptic.Select,theme=id);onSelect()}.semantics{contentDescription=look}.background(if(objects)t.surface else Color.Transparent,shape).then(edge).padding(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        ThemePreview(id)
        Row(Modifier.fillMaxWidth().padding(horizontal=6.dp).heightIn(min=26.dp),verticalAlignment=Alignment.CenterVertically) {
            YText(name,t.type.body+2,Modifier.weight(1f),color=if(selected)t.accent else t.ink,weight=if(objects)FontWeight.Medium else FontWeight.Normal,lineHeightMultiplier=1.4f)
            if(selected)YIcon("check",Modifier.size(20.dp),t.accent)
        }
    }
}

/**
 * A miniature home page in the theme's own type, paper and shapes, drawn on a 300×190 sheet and scaled to the width it gets.
 * Figures are decoration, not ledger data.
 */
@Composable internal fun ThemePreview(id:String,modifier:Modifier=Modifier) {
    val style=yohakuStyle(id)
    val density=LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(300f/190f).clearAndSetSemantics{}.clipToBounds()) {
        val scale=maxWidth/300.dp
        CompositionLocalProvider(LocalYohaku provides style,LocalDensity provides Density(density.density*scale,1f)) {
            when(id){"magazine"->MagazineSheet();"journal"->JournalSheet();else->ObjectsSheet()}
        }
    }
}

@Composable private fun MagazineSheet() {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxSize().background(t.bg).padding(horizontal=20.dp,vertical=16.dp)) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(t.ink))
        Row(Modifier.fillMaxWidth().padding(top=12.dp),verticalAlignment=Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                YText(word("12 月还能花","12月に使える額"),12,color=t.muted,lineHeightMultiplier=1.3f)
                YText("86,180",44,number=true,letterSpacing=-1.5f,lineHeightMultiplier=1.2f)
            }
            ThemeArtwork(width=48,height=58)
        }
        Box(Modifier.fillMaxWidth().padding(top=8.dp,bottom=10.dp).height(3.dp)){Box(Modifier.fillMaxWidth().align(Alignment.Center).height(1.dp).background(t.line));Box(Modifier.fillMaxWidth(.38f).height(3.dp).background(t.ink))}
        PreviewRow(word("午饭","昼食"),"980");Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
        PreviewRow(word("电车","電車"),"340")
    }
}
@Composable private fun JournalSheet() {
    val t=LocalYohaku.current
    Box(Modifier.fillMaxSize().background(t.bg)) {
        Box(Modifier.padding(horizontal=20.dp,vertical=17.dp).fillMaxSize().rotate(-1f).background(Color(0xfffff8e7)).border(1.dp,t.line).drawBehind{var y=24.dp.toPx();while(y<size.height){drawLine(Color(0x26718695),Offset(0f,y),Offset(size.width,y),1.dp.toPx());y+=24.dp.toPx()}}) {
            Column(Modifier.padding(horizontal=18.dp,vertical=13.dp)) {
                YText("120,000 − 33,820 ＝",16,number=true,color=t.muted,lineHeightMultiplier=1.3f)
                YText("86,180",46,Modifier.rotate(-2f),number=true,color=t.accent,lineHeightMultiplier=1.15f)
                PreviewRow("✳ "+word("午饭","昼食"),"980",t.accent)
                Box(Modifier.fillMaxWidth().height(1.dp).drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=paperDash())})
                PreviewRow("✳ "+word("电车","電車"),"340",t.accent)
            }
        }
        Box(Modifier.align(Alignment.TopCenter).offset(y=9.dp).size(74.dp,15.dp).rotate(-3f).background(Color(0xb8d6bf86)))
    }
}
@Composable private fun ObjectsSheet() {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxSize().background(t.bg).padding(horizontal=18.dp,vertical=16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Box(Modifier.fillMaxWidth().height(94.dp).background(Color(0xffe9d3ad),RoundedCornerShape(20.dp,20.dp,38.dp,28.dp)).border(1.dp,Color(0xffdfc395),RoundedCornerShape(20.dp,20.dp,38.dp,28.dp))) {
            Box(Modifier.align(Alignment.TopCenter).offset(y=(-5).dp).fillMaxWidth(.7f).height(11.dp).background(Color(0xffbd9368),RoundedCornerShape(5.dp)))
            Column(Modifier.padding(start=18.dp,top=17.dp)){
                YText(word("12 月还能花","12月に使える額"),12,color=Color(0xffa08056),lineHeightMultiplier=1.3f)
                YText("86,180",42,number=true,color=Color(0xffa86643),letterSpacing=-1.5f,lineHeightMultiplier=1.2f)
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            listOf(word("午饭","昼食") to "980",word("电车","電車") to "340").forEach{(name,value)->
                Box(Modifier.weight(1f).background(t.surface,RoundedCornerShape(13.dp)).border(1.dp,t.line,RoundedCornerShape(13.dp)).padding(horizontal=12.dp,vertical=8.dp)){PreviewRow(name,value)}
            }
        }
    }
}
@Composable private fun PreviewRow(name:String,value:String,color:Color=LocalYohaku.current.ink) {
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically){YText(name,14,Modifier.weight(1f),color=color,lineHeightMultiplier=1.3f);YText(value,15,number=true,color=color,lineHeightMultiplier=1.3f)}
}

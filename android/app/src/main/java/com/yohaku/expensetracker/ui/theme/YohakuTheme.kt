package com.yohaku.expensetracker.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import com.yohaku.expensetracker.R

/** Smallest visible text, in sp. Anything that would need less is removed instead of shrunk. */
const val MIN_TEXT_SP=11
/** The five text sizes, in sp. The handwritten face is drawn small, so its steps sit higher than the other two themes. */
data class TypeScale(val title:Int,val section:Int,val body:Int,val label:Int,val number:Int)
/** [danger] belongs to destructive actions only; [warm] stays the theme's ordinary highlight and warning color. */
data class ThemeStyle(val id:String,val bg:Color,val surface:Color,val ink:Color,val muted:Color,val accent:Color,val soft:Color,val line:Color,val warm:Color,
    val body:FontFamily,val display:FontFamily,val number:FontFamily,val radius:Int,val danger:Color,val type:TypeScale) {
    /** Solid controls use their own fill so small lettering stays legible in either direction. */
    val primaryFill=when(id){"objects"->Color(0xffa15a39);"journal"->accent;else->ink}
}
private val editorial=FontFamily(Font(R.font.editorial))
private val hand=FontFamily(Font(R.font.hand_full))
private val round=FontFamily(Font(R.font.round_full))
val Magazine=ThemeStyle("magazine",Color(0xfff7f7ef),Color(0xfffffef8),Color(0xff263d32),Color(0xff5b6b5c),Color(0xff355b43),Color(0xffe8eddf),Color(0xffd2dacc),Color(0xffa45036),editorial,editorial,FontFamily(Font(R.font.editorial_number)),0,Color(0xffa2452f),TypeScale(26,19,13,MIN_TEXT_SP,35))
val Journal=ThemeStyle("journal",Color(0xfff1e8d5),Color(0xfffaf5e7),Color(0xff354d61),Color(0xff666355),Color(0xff3b5b70),Color(0xffe6e6d9),Color(0xffd4cbb5),Color(0xff994e41),hand,hand,hand,2,Color(0xffa5402f),TypeScale(28,20,15,13,39))
val Objects=ThemeStyle("objects",Color(0xfffaf1e5),Color(0xfffffcf5),Color(0xff634b3b),Color(0xff765e4b),Color(0xff90502e),Color(0xfff0e3cc),Color(0xffe9d8be),Color(0xff984224),round,round,round,22,Color(0xff8c362a),TypeScale(24,17,13,MIN_TEXT_SP,37))
val LocalYohaku=staticCompositionLocalOf{Magazine}
val LocalLanguage=staticCompositionLocalOf{"zh"}
@Composable fun word(zh:String,ja:String)=if(LocalLanguage.current=="ja")ja else zh
private object ThemeFonts {
    private var cached:List<ThemeStyle>?=null
    @Synchronized fun styles(context:Context):List<ThemeStyle> {
        cached?.let{return it}
        val serif=FontFamily(ThemeTypefaces.body(context,"magazine"))
        val editorialNumbers=FontFamily(ThemeTypefaces.number(context,"magazine"))
        val ink=FontFamily(ThemeTypefaces.body(context,"journal"))
        val rounded=FontFamily(ThemeTypefaces.body(context,"objects"))
        return listOf(Magazine.copy(body=serif,display=serif,number=editorialNumbers),Journal.copy(body=ink,display=ink,number=ink),Objects.copy(body=rounded,display=rounded,number=rounded)).also{cached=it}
    }
}
@Composable fun yohakuStyle(theme:String):ThemeStyle {
    val context=LocalContext.current
    val styles=remember { ThemeFonts.styles(context) }
    return styles.firstOrNull{it.id==theme} ?: styles.first()
}
@Composable fun YohakuTheme(theme:String,language:String,content:@Composable () -> Unit) {
    val style=yohakuStyle(theme)
    CompositionLocalProvider(LocalYohaku provides style,LocalLanguage provides language,LocalTextSelectionColors provides TextSelectionColors(handleColor=style.accent,backgroundColor=style.accent.copy(alpha=.28f))) {
        Box(Modifier.fillMaxSize().background(style.bg)) {
            if(theme=="journal") Canvas(Modifier.fillMaxSize()) {
                // Final body grain and transparent app-shell layers, both 0deg CSS gradients.
                val stripe=1.dp.toPx()
                var grainBottom=size.height
                while(grainBottom>0){
                    drawRect(Color(0x10785c34),Offset(0f,grainBottom-stripe),Size(size.width,stripe))
                    grainBottom-=4.dp.toPx()
                }
                var ruleTop=size.height-30.dp.toPx()
                while(ruleTop+stripe>0){
                    drawRect(Color(0x12846d36),Offset(0f,ruleTop),Size(size.width,stripe))
                    ruleTop-=30.dp.toPx()
                }
                drawRect(Color(0x32b5695c),Offset(18.dp.toPx(),0f),Size(stripe,size.height))
            }
            content()
        }
    }
}

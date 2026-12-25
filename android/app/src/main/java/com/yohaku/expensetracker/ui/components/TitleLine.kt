package com.yohaku.expensetracker.ui.components

import android.icu.text.BreakIterator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.LocalLanguage
import java.util.Locale

/**
 * A title with one [action] at its right. An action that would push the title out of its single line goes below it, still at the right;
 * one no wider than [staysBeside], such as an icon button, never moves. [under] is drawn right below the title and shares the band of a
 * moved action.
 */
@Composable internal fun TitleWithAction(modifier:Modifier,gap:Dp,belowGap:Dp,action:(@Composable ()->Unit)?,staysBeside:Dp=0.dp,under:@Composable ()->Unit={},title:@Composable ()->Unit) {
    val slots:List<@Composable ()->Unit> =listOf(title,action?:{},under)
    Layout(slots,modifier) {(titles,actions,marks),constraints->
        val width=constraints.maxWidth
        val loose=constraints.copy(minWidth=0,minHeight=0)
        val link=actions.firstOrNull()?.measure(loose)
        val beside=width-(link?.let{it.width+gap.roundToPx()}?:0)
        val below=link!=null&&link.width>staysBeside.roundToPx()&&titles.single().maxIntrinsicWidth(Constraints.Infinity)>beside
        val heading=titles.single().measure(loose.copy(maxWidth=(if(below)width else beside).coerceAtLeast(0)))
        val mark=marks.firstOrNull()?.measure(loose)
        val line=if(link==null||below)heading.height else maxOf(heading.height,link.height)
        val linkTop=if(below)line+belowGap.roundToPx() else 0
        layout(width,maxOf(line+(mark?.height?:0),if(below)linkTop+link.height else 0)) {
            fun middle(p:Placeable)=(line-p.height)/2
            heading.placeRelative(0,middle(heading))
            link?.let{it.placeRelative(width-it.width,if(below)linkTop else middle(it))}
            mark?.placeRelative(0,line)
        }
    }
}

/** A heading that, once it needs a second line, breaks between words. Its semantics keep the plain [title]. */
@Composable internal fun HeadingText(title:String,size:Int,modifier:Modifier=Modifier,weight:FontWeight,lineHeightMultiplier:Float,letterSpacing:Float=0f,cssLineBox:Boolean=false,maxLines:Int=Int.MAX_VALUE) {
    val locale=if(LocalLanguage.current=="ja")Locale.JAPANESE else Locale.CHINESE
    var wraps by remember(title){mutableStateOf(false)}
    var layout by remember{mutableStateOf<TextLayoutResult?>(null)}
    val shown=remember(title,locale,wraps){if(wraps)breakBetweenWords(title,locale)else title}
    YText(shown,size,modifier.clearAndSetSemantics{heading();text=AnnotatedString(title);getTextLayoutResult{results->layout?.let{results.add(it)}==true}},
        letterSpacing=letterSpacing,weight=weight,lineHeightMultiplier=lineHeightMultiplier,cssLineBox=cssLineBox,maxLines=maxLines,overflow=TextOverflow.Ellipsis,
        onTextLayout={layout=it;if(it.lineCount>1)wraps=true})
}

/**
 * Holds each word together, with the particle after it, and leaves the break to the gap before the next one:
 * "支払カレンダー" may become 支払 / カレンダー, never 支払カ / レンダー. A word wider than the line still wraps inside.
 */
internal fun breakBetweenWords(text:String,locale:Locale):String=buildString {
    val words=BreakIterator.getWordInstance(locale).apply{setText(text)}
    var start=words.first();var end=words.next()
    while(end!=BreakIterator.DONE) {
        val word=text.substring(start,end)
        // A short all-hiragana word is a particle or an ending; CJK text would otherwise break before it too.
        if(start>0&&text[start-1].isLetterOrDigit()&&word.first().isLetterOrDigit())append(if(word.length<=2&&word.all{it in 'ぁ'..'ん'})WORD_JOINER else BREAK_HERE)
        append(if(word.isBlank())word else keepTogether(word))
        start=end;end=words.next()
    }
}
private const val BREAK_HERE='\u200b'

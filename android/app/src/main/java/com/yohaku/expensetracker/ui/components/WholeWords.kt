package com.yohaku.expensetracker.ui.components

import android.icu.text.BreakIterator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import com.yohaku.expensetracker.ui.theme.LocalLanguage
import java.util.Locale

/**
 * Draws [text] as it is while it fits one line. Otherwise it breaks after punctuation, and between words where a clause is still too wide.
 * [cut] is drawn instead when a single word is wider than the line, such as a long file name; without it that word wraps inside.
 * The choice is made while measuring, so no wrong break is ever shown. Semantics keep the plain [text] once: [draw] puts the quiet modifier on its Text.
 */
@Composable internal fun WholeWords(text:String,modifier:Modifier=Modifier,heading:Boolean=false,cut:(@Composable (quiet:Modifier,onLayout:(TextLayoutResult)->Unit)->Unit)?=null,draw:@Composable (shown:String,quiet:Modifier,onLayout:(TextLayoutResult)->Unit)->Unit) {
    val locale=if(LocalLanguage.current=="ja")Locale.JAPANESE else Locale.CHINESE
    val forms=remember(text,locale){listOfNotNull(text,breakAfterClauses(text),breakBetweenWords(text,locale))}
    val layouts=remember(forms){arrayOfNulls<TextLayoutResult>(forms.size+1)}
    val used=remember(forms){intArrayOf(0)}
    Layout({
        forms.forEachIndexed{i,form->key(i){draw(form,Modifier.clearAndSetSemantics{}){layouts[i]=it}}}
        cut?.invoke(Modifier.clearAndSetSemantics{}){layouts[forms.size]=it}
    },modifier.clearAndSetSemantics {
        if(heading)heading()
        this.text=AnnotatedString(text)
        getTextLayoutResult{results->layouts[used[0]]?.let{results.add(it)}==true}
    }) {items,constraints->
        val fits=when {
            items[0].maxIntrinsicWidth(Constraints.Infinity)<=constraints.maxWidth->0
            forms.size>2&&items[1].minIntrinsicWidth(Constraints.Infinity)<=constraints.maxWidth->1
            cut!=null&&items[forms.lastIndex].minIntrinsicWidth(Constraints.Infinity)>constraints.maxWidth->forms.size
            else->forms.lastIndex
        }
        val shown=items[fits].measure(constraints)
        layout(shown.width,shown.height){used[0]=fits;shown.place(0,0)}
    }
}

private const val CLAUSE_ENDS="。、，．！？：；!?…・"
private fun Char.closes()=this in CLAUSE_ENDS||category==CharCategory.END_PUNCTUATION||category==CharCategory.FINAL_QUOTE_PUNCTUATION
private fun Char.opens()=category==CharCategory.START_PUNCTUATION||category==CharCategory.INITIAL_QUOTE_PUNCTUATION

/** "引き落とされましたか？確認する" may only break after ？. Null when there is no such place. */
internal fun breakAfterClauses(text:String):String? {
    val ends=(1 until text.length).filter{text[it-1] in CLAUSE_ENDS&&!text[it].closes()}
    if(ends.isEmpty())return null
    return (listOf(0)+ends+text.length).zipWithNext{a,b->keepTogether(text.substring(a,b))}.joinToString(BREAK_HERE.toString())
}

/**
 * Holds each word together, with the particle and the closing punctuation after it, and leaves the break to the gap before the next one:
 * "支払カレンダー" may become 支払 / カレンダー, never 支払カ / レンダー. A word wider than the line still wraps inside.
 */
internal fun breakBetweenWords(text:String,locale:Locale):String=buildString {
    val words=BreakIterator.getWordInstance(locale).apply{setText(text)}
    var start=words.first();var end=words.next()
    while(end!=BreakIterator.DONE) {
        val word=text.substring(start,end)
        if(start>0&&!word.isBlank()&&!text[start-1].isWhitespace()) {
            val before=text[start-1];val next=word.first()
            when {
                next.closes()||before.opens()->append(WORD_JOINER)
                before.closes()||next.opens()||before=='-'&&next.isLetter()->append(BREAK_HERE)
                // A short all-hiragana word is a particle or an ending; CJK text would otherwise break before it too.
                before.isLetterOrDigit()&&next.isLetterOrDigit()->append(if(word.length<=2&&word.all{it in 'ぁ'..'ん'})WORD_JOINER else BREAK_HERE)
            }
        }
        // "→ 確認" keeps its arrow, "¥600 多い" and "16:30 前" the word that completes the figure.
        val held=start>0&&(text[start-1].isDigit()||text[start-1].category in listOf(CharCategory.MATH_SYMBOL,CharCategory.OTHER_SYMBOL))
        // The parts of statement_2026_12.csv count as one word, but may part after each underscore.
        append(if(word.isBlank()&&!held)word else word.split("(?<=_)".toRegex()).joinToString(BREAK_HERE.toString()){keepTogether(it)})
        start=end;end=words.next()
    }
}
private const val BREAK_HERE='\u200b'

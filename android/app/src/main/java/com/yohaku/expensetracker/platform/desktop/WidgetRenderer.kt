package com.yohaku.expensetracker.platform.desktop

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.resolveCategoryIcon
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.model.Currency
import java.time.LocalDate

internal class WidgetRenderer(private val context:Context) {
    fun render(id:Int,s:BookSnapshot?,today:LocalDate,appearance:Pair<String,String>,options:Bundle):RemoteViews {
        val minimum=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,160).coerceAtLeast(140)
        val maximum=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,minimum).coerceAtLeast(minimum)
        if(Build.VERSION.SDK_INT>=31) {
            val sizes=if(Build.VERSION.SDK_INT>=33)options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES,SizeF::class.java).orEmpty()
                else { @Suppress("DEPRECATION") options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty() }
            val small=sizes.filter{it.width<250}.minOfOrNull{it.width}?:minOf(minimum,170).toFloat()
            val wide=sizes.filter{it.width>=250}.minOfOrNull{it.width}?:maxOf(maximum,250).toFloat()
            return RemoteViews(mapOf(SizeF(140f,180f) to layout(id,s,today,appearance,false,small),SizeF(250f,180f) to layout(id,s,today,appearance,true,wide)))
        }
        return layout(id,s,today,appearance,minimum>=250,minimum.toFloat())
    }
    internal fun layout(id:Int,s:BookSnapshot?,today:LocalDate,appearance:Pair<String,String>,wide:Boolean,width:Float):RemoteViews {
        val theme=s?.book?.theme?:appearance.first
        val ja=(s?.book?.language?:appearance.second)=="ja"
        fun word(zh:String,jp:String)=if(ja)jp else zh
        val resource=when(theme) {
            "journal"->if(wide)R.layout.widget_journal_wide else R.layout.widget_journal_small
            "objects"->if(wide)R.layout.widget_objects_wide else R.layout.widget_objects_small
            else->if(wide)R.layout.widget_magazine_wide else R.layout.widget_magazine_small
        }
        val rv=RemoteViews(context.packageName,resource)
        val art=DesktopArtwork(context,theme)
        val ink=color(when(theme){"journal"->"#354d61";"objects"->"#634b3b";else->"#263d32"})
        val muted=color(when(theme){"journal"->"#646052";"objects"->"#805336";else->"#5e6458"})
        val warm=color(when(theme){"journal"->"#934c3c";"objects"->"#863e22";else->"#973f2c"})
        val labelInk=if(theme=="objects")color("#653f2c")else muted
        val inner=width-if(theme=="journal"&&wide)44f else 28f
        val mainWidth=if(wide)inner*(if(theme=="journal")1.15f/2 else 1.1f/2.1f)else inner
        fun text(view:Int,value:String,w:Float=inner,size:Float=11f,tint:Int=ink,number:Boolean=false) {
            rv.setImageViewBitmap(view,art.text(value,w,size,tint,number,smallSymbol=view==R.id.widget_amount&&number));rv.setContentDescription(view,value)
        }
        val m=s?.let{widgetBudget(it,today)}
        val normal=m?.state==WidgetBudgetState.NORMAL
        val over=m?.state==WidgetBudgetState.OVER_BUDGET
        // 桌面会在旧视图上重放：显隐、底图和点击每次都要完整设置，不能留着上一状态的。
        fun show(view:Int,visible:Boolean)=rv.setViewVisibility(view,if(visible)View.VISIBLE else View.GONE)
        show(R.id.widget_stats,m!=null)
        if(theme=="journal")show(R.id.widget_wave,normal)
        if(theme=="magazine"){show(R.id.widget_progress,m?.limitMinor!=null&&!over);show(R.id.widget_over_progress,over)}
        if(wide) {
            show(R.id.widget_templates,m!=null);rv.removeAllViews(R.id.widget_templates)
            if(theme=="journal")show(R.id.widget_list_heading,m!=null)
            if(theme=="magazine")show(R.id.widget_header_end,m!=null)
        }
        if(theme=="objects") {
            rv.setInt(R.id.widget_root,"setBackgroundResource",when(m?.state){WidgetBudgetState.OVER_BUDGET->R.drawable.widget_pocket_over;WidgetBudgetState.NO_BUDGET->R.drawable.widget_pocket_none;else->R.drawable.widget_pocket_normal})
            rv.setInt(R.id.widget_strap,"setBackgroundResource",when(m?.state){WidgetBudgetState.OVER_BUDGET->R.drawable.widget_strap_over;WidgetBudgetState.NO_BUDGET->R.drawable.widget_strap_none;else->R.drawable.widget_strap_normal})
        }
        // 空白处与金额区总是同一个去处：可用时打开首页，不可用时重新选择账本。
        fun open(target:PendingIntent){for(view in listOf(R.id.widget_root,R.id.widget_balance))rv.setOnClickPendingIntent(view,target)}
        if(s==null||m==null) {
            text(R.id.widget_header,word("余量","ヨハク"),size=13f,tint=warm)
            text(R.id.widget_caption,word("账本不可用","帳簿が利用できません"),mainWidth,12f)
            text(R.id.widget_amount,word("重新选择账本","帳簿を選び直す"),mainWidth,18f)
            open(WidgetConfigurationActivity.pendingIntent(context,id))
            return rv
        }
        fun money(value:Long?)=value?.let{Money(m.currency,it).display()}?:"—"
        val days=word("剩 ${m.daysLeft} 天","残り${m.daysLeft}日")
        val caption=when(m.state) {
            WidgetBudgetState.NORMAL->word("本月还能花","今月に使える額")
            WidgetBudgetState.NO_BUDGET->word("本月已花","今月の支出")
            WidgetBudgetState.OVER_BUDGET->word("本月已超出","今月は超過")
        }
        // 小物主题的圆点是扣子图形；杂志宽版左右分列：账本名靠左，期号靠右。
        val headerEnd=if(theme=="magazine"&&wide)"${today.year}.${today.monthValue} · $days" else null
        val header=when(theme) {
            "journal"->"${today.monthValue}月 · ${s.book.name}"
            "objects"->"● ${s.book.name} · "+(if(wide)"${today.monthValue}月 · "else "")+days
            else->if(wide)s.book.name else "$days · ${s.book.name}"
        }
        if(headerEnd!=null)text(R.id.widget_header_end,headerEnd,inner/2,tint=muted)
        text(R.id.widget_header,header,if(theme=="journal")mainWidth else if(headerEnd!=null)inner/2 else inner,if(theme=="journal")13f else 11f,if(theme=="journal")warm else labelInk)
        text(R.id.widget_caption,caption,mainWidth,if(theme=="journal")12f else 11f,labelInk)
        // 还有待付没填金额时，还能花和已超出都只是估计。
        val about=if(m.limitMinor!=null&&m.unknownCount>0)word("约 ","約 ")else ""
        text(R.id.widget_amount,about+money(m.amountMinor),mainWidth,if(wide)38f else 33f,if(over)if(theme=="objects")color("#8f3f2a")else warm else if(theme=="journal")color("#3b5b70")else if(theme=="objects"&&normal)warm else ink,true)
        val pending=pendingLabel(m.currency,m.pendingMinor,m.unknownCount,ja)
        val firstLabel=if(normal)word("待付","支払い待ち")else word("月预算","月予算")
        val firstValue=if(normal)pending else if(over)money(m.limitMinor)else word("未设置","未設定")
        val secondLabel=if(normal)word("每天约","1日約")else if(over)word("已花","支出")else word("今天已花","今日の支出")
        val secondValue=money(if(normal)m.dailyMinor else if(over)m.spentMinor else m.todayMinor)
        if(theme=="journal"||theme=="magazine"&&!wide) {
            // 手账宽版把算式写出来：预算减已花、再减待付。
            val sum=if(theme=="journal"&&wide&&m.limitMinor!=null)listOfNotNull(money(m.limitMinor),money(m.spentMinor),pending.takeIf{m.pendingMinor>0||m.unknownCount>0}).joinToString(" − "){it.dropWhile{c->!c.isDigit()}.ifEmpty{it}}else null
            if(sum!=null){text(R.id.widget_free,sum,mainWidth,13f,warm,true);rv.setContentDescription(R.id.widget_free,word("预算 ${money(m.limitMinor)}，已花 ${money(m.spentMinor)}，待付 $pending","予算 ${money(m.limitMinor)}、支出 ${money(m.spentMinor)}、支払い待ち $pending"))}
            else text(R.id.widget_free,if(m.state==WidgetBudgetState.NO_BUDGET)word("未设月预算","月予算未設定")else "$firstLabel  $firstValue",mainWidth,if(theme=="journal")13f else 11f,if(theme=="journal")warm else ink)
            text(R.id.widget_daily,if(theme=="journal")if(normal)"$days · $secondLabel ${money(m.dailyMinor)}"else days else "$secondLabel  $secondValue",mainWidth,11f,muted)
        }else {
            val cellWidth=(if(wide)inner-mainWidth else inner)/2-12
            text(R.id.widget_free_label,firstLabel,cellWidth,11f,labelInk)
            text(R.id.widget_free_value,firstValue,cellWidth,13f,ink,normal||over)
            text(R.id.widget_daily_label,secondLabel,cellWidth,11f,labelInk)
            text(R.id.widget_daily_value,secondValue,cellWidth,13f,ink,true)
        }
        if(theme=="magazine") {
            val progress=if(over)100 else if(m.limitMinor==null||m.limitMinor==0L)0 else (m.spentMinor.toDouble()/m.limitMinor*100).toInt().coerceIn(0,100)
            rv.setProgressBar(R.id.widget_progress,100,progress,false)
            rv.setProgressBar(R.id.widget_over_progress,100,100,false)
        }
        fun action(template:String?,slot:Int):PendingIntent=PendingIntent.getActivity(context,id*8+slot,
            DesktopIntent.open(context,s.book.id,template).apply{data=data!!.buildUpon().appendQueryParameter("widget",id.toString()).appendQueryParameter("slot",slot.toString()).build()},PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        open(action(null,0))
        if(wide) {
            if(theme=="journal")text(R.id.widget_list_heading,word("记一笔","記録する"),inner-mainWidth-12,12f,warm)
            val templates=s.templates.sortedBy{it.sortOrder}.take(4)
            // 模板格始终按四格定位：不足四个时不拉伸已有格，紧随其后放一个“＋ 模板”入口，其余格留白占位。
            val slots=if(templates.isEmpty())1 else 4
            val slotWidth=if(theme=="journal")inner-mainWidth-12 else inner/slots
            for(index in 0 until slots) {
                val template=templates.getOrNull(index)
                val adder=templates.isNotEmpty()&&index==templates.size
                val child=RemoteViews(context.packageName,when(theme){"journal"->R.layout.widget_template_journal;"objects"->R.layout.widget_template_objects;else->R.layout.widget_template_magazine})
                if(templates.isNotEmpty()&&template==null&&!adder) {
                    child.setViewVisibility(R.id.widget_slot,View.INVISIBLE);rv.addView(R.id.widget_templates,child);continue
                }
                val name=template?.name?:if(adder)word("＋ 模板","＋ 追加")else word("新建模板","テンプレートを作成")
                val amount=template?.amountMinor?.let{Money(Currency.valueOf(template.currency),it).display()}.orEmpty()
                val issue=template?.let{s.templateIssue(it)}
                // Preserve the name before spending 24dp on the category illustration.
                val showIcon=theme=="objects"&&template!=null&&issue==null&&art.fitsLabel(name,slotWidth-40,12f)
                val textWidth=slotWidth-when(theme){"objects"->if(showIcon)40 else 16;"journal"->20;else->6}
                fun slotText(view:Int,value:String,size:Float,tint:Int,number:Boolean=false) {
                    val empty=template==null&&!adder&&view==R.id.widget_slot_name
                    val shown=if(empty&&theme=="journal"&&ja&&!art.fitsLabel(value,textWidth,size))"テンプレート\nを作成"else value
                    child.setImageViewBitmap(view,if(empty)art.paragraph(shown,textWidth,size,tint)else art.text(value,textWidth,size,tint,number));child.setContentDescription(view,value)
                }
                slotText(R.id.widget_slot_name,name,if(theme=="journal")15f else 12f,if(issue!=null||adder)muted else ink)
                val subtitle=if(issue==null)amount else listOf(word("编辑","編集"),amount).filter{it.isNotEmpty()}.joinToString(" · ")
                slotText(R.id.widget_slot_amount,subtitle,11f,if(issue!=null)warm else muted,number=amount.isNotEmpty())
                child.setViewVisibility(R.id.widget_slot_amount,if(subtitle.isEmpty())View.GONE else View.VISIBLE)
                if(theme=="magazine"&&index==0)child.setInt(R.id.widget_slot,"setBackgroundColor",android.graphics.Color.TRANSPARENT)
                if(theme=="objects") {
                    if(!showIcon)child.setViewVisibility(R.id.widget_slot_icon,View.GONE)
                    else child.setImageViewBitmap(R.id.widget_slot_icon,art.category(resolveCategoryIcon(template?.categoryId,s.categories),index))
                }
                if(theme=="journal"&&adder)child.setViewVisibility(R.id.widget_slot_check,View.INVISIBLE)
                val description=if(adder)word("添加记账模板","記録テンプレートを追加")else name+(if(amount.isEmpty())"" else " $amount")+(if(issue==null)"" else word("，需要编辑","、編集が必要です"))
                child.setContentDescription(R.id.widget_slot,description)
                child.setOnClickPendingIntent(R.id.widget_slot,action(template?.id?:"",index+1))
                rv.addView(R.id.widget_templates,child)
            }
        }
        return rv
    }
}

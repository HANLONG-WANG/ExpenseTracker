package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import androidx.core.view.WindowCompat
import com.yohaku.expensetracker.ui.theme.*

/** Where the scrolled sheet body is visible, for content that must stay pinned while the body scrolls. */
internal class SheetViewport(val scroll:ScrollState){var top by mutableFloatStateOf(0f);var bottom by mutableFloatStateOf(Float.POSITIVE_INFINITY)}
internal val LocalSheetViewport=staticCompositionLocalOf<SheetViewport?>{null}
/** Actions the sheet content pins below its scrolled body; the body's viewport ends above them. */
internal class SheetFooter{var content by mutableStateOf<(@Composable ()->Unit)?>(null)}
internal val LocalSheetFooter=staticCompositionLocalOf<SheetFooter?>{null}
/** CSS position:sticky inside YSheet: pins below the stuck title (top) or to the sheet bottom. */
internal fun Modifier.sheetSticky(top:Boolean)=composed {
    val viewport=LocalSheetViewport.current ?: return@composed this
    var contentY by remember{mutableFloatStateOf(Float.NaN)}
    var height by remember{mutableFloatStateOf(0f)}
    onGloballyPositioned{contentY=it.positionInRoot().y+viewport.scroll.value;height=it.size.height.toFloat()}.zIndex(3f).graphicsLayer{
        if(!contentY.isNaN()){val y=contentY-viewport.scroll.value;translationY=if(top)(viewport.top-y).coerceAtLeast(0f) else (viewport.bottom-y-height).coerceAtMost(0f)}
    }
}

/**
 * [danger] marks a sheet whose main action deletes, overwrites or gives something up; the consequence itself still belongs in the body.
 * [dismissible]=false is for work in progress: no close button, and neither Back nor the backdrop closes it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable fun YSheet(title:String,onClose:()->Unit,scrollState:ScrollState=rememberScrollState(),danger:Boolean=false,dismissible:Boolean=true,info:String?=null,action:(@Composable ()->Unit)?=null,headerExtra:(@Composable ()->Unit)?=null,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val narrow=LocalConfiguration.current.screenWidthDp<=360
    val maximum=with(LocalDensity.current){LocalWindowInfo.current.containerSize.height.toDp()}*.9f
    var sheetTop by remember{mutableFloatStateOf(Float.POSITIVE_INFINITY)}
    val shape=when(t.id){"journal"->RoundedCornerShape(3.dp,6.dp,0.dp,0.dp);"objects"->RoundedCornerShape(26.dp,26.dp,0.dp,0.dp);else->RoundedCornerShape(0.dp)}
    val background=if(journal)Color(0xfffaf4e4) else if(objects)Color(0xfffff9ed) else t.bg
    val left=if(journal)if(narrow)28 else 31 else if(objects)if(narrow)17 else 22 else if(narrow)18 else 25
    val right=if(journal)if(narrow)16 else 19 else left
    val border=if(danger)3 else if(objects||journal)1 else 2
    val closeLabel=word("关闭","閉じる")
    val scroll=scrollState
    // ×, Back and the backdrop must all reach the same, current callback: it may ask before giving up input.
    val close by rememberLatest(onClose)
    var headerHeight by remember{mutableIntStateOf(0)}
    val viewport=remember(scroll){SheetViewport(scroll)}
    val footer=remember{SheetFooter()}
    // Only the sheet's own scroller offsets for the stuck title. Nested scrollers (a multiline field's text
    // scroller, menus) must keep the platform spec, or they forward a cursor rect shifted by the title height.
    val platformScroll=LocalBringIntoViewSpec.current
    val focusScroll=remember{object:BringIntoViewSpec{
        override fun calculateScrollDistance(offset:Float,size:Float,containerSize:Float):Float =
            super.calculateScrollDistance(offset-headerHeight,size,(containerSize-headerHeight).coerceAtLeast(0f))
    }}
    // HTML scrolls the grip away, then keeps only the title row at the top padding.
    val gripExtent=with(LocalDensity.current){(14+if(objects)5 else if(journal)3 else 2).dp.toPx()}
    Dialog(onDismissRequest={if(dismissible)close()},properties=DialogProperties(dismissOnBackPress=dismissible,usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val window=(LocalView.current.parent as DialogWindowProvider).window
        // Our themed backdrop already applies the design opacity; Android must not dim it again.
        SideEffect {
            window.setDimAmount(0f)
            WindowCompat.getInsetsController(window,window.decorView).apply {
                isAppearanceLightStatusBars=true
                isAppearanceLightNavigationBars=true
            }
        }
        val backdrop=when(t.id){"magazine"->Color(0x6e1a342c);"journal"->Color(0x62615641);else->Color(0x5291694b)}
        Box(Modifier.fillMaxSize().background(backdrop).statusBarsPadding().navigationBarsPadding().imePadding().testTag("sheet-viewport").pointerInput(dismissible){detectTapGestures{if(dismissible&&it.y<sheetTop)close()}},contentAlignment=Alignment.BottomCenter) {
            Column(Modifier.onGloballyPositioned{sheetTop=it.positionInParent().y}.fillMaxWidth().heightIn(max=maximum).testTag("theme-sheet").clip(shape).background(background).drawBehind{
                if(journal){
                    // Keep the ruled margins clear of scrolling labels and multi-line input.
                    val start=(left-4).dp.toPx();val end=size.width-(right-4).dp.toPx()
                    val step=30.dp.toPx();var y=size.height-step
                    while(y>0){
                        drawLine(Color(0xffe2d8c6),Offset(0f,y),Offset(start,y),1.dp.toPx())
                        drawLine(Color(0xffe2d8c6),Offset(end,y),Offset(size.width,y),1.dp.toPx())
                        y-=step
                    }
                    drawLine(Color(0x44b5695c),Offset(20.dp.toPx(),0f),Offset(20.dp.toPx(),size.height),1.dp.toPx())
                    repeat(3){i->drawRoundRect(Color(0xffa1aeaa),Offset(5.dp.toPx(),(73+i*103).dp.toPx()),androidx.compose.ui.geometry.Size(11.dp.toPx(),8.dp.toPx()),CornerRadius(4.dp.toPx()),style=Stroke(1.5.dp.toPx()))}
                }
                if(!objects||danger)drawLine(if(danger)t.danger else if(journal)Color(0xffd5c7a7) else t.ink,Offset(0f,border.dp.toPx()/2),Offset(size.width,border.dp.toPx()/2),border.dp.toPx())
            }.then(if(objects)Modifier.border(1.dp,Color(0xffe5d2b4),shape) else Modifier).padding(start=(left+if(objects)1 else 0).dp,end=(right+if(objects)1 else 0).dp,top=(border+if(objects)12 else if(journal)18 else 20).dp)) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides focusScroll) {
                    Column(Modifier.fillMaxWidth().weight(1f,fill=false).onGloballyPositioned{val b=it.boundsInRoot();viewport.top=b.top+headerHeight;viewport.bottom=b.bottom}.verticalScroll(scroll).testTag("sheet-scroll")) {
                        Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom=14.dp).size(if(objects)31.dp else 35.dp,if(objects)5.dp else if(journal)3.dp else 2.dp).testTag("sheet-grip").then(if(journal)Modifier.rotate(-2f) else Modifier).background(if(danger)t.danger else if(objects)Color(0xffd7bea0) else if(journal)Color(0xff99aaa5) else t.ink,if(objects)RoundedCornerShape(6.dp) else RoundedCornerShape(0.dp)))
                        val headerLine=if(danger)t.danger else if(objects)Color(0xffdbc29f) else if(journal)t.line else t.ink
                        Column(Modifier.fillMaxWidth().zIndex(4f).graphicsLayer{translationY=(scroll.value-gripExtent).coerceAtLeast(0f)}
                            .padding(bottom=if(journal)11.dp else if(objects)9.dp else 14.dp)
                            .testTag("sheet-header").onSizeChanged{headerHeight=it.height}.drawBehind{
                                // Journal cards rotate slightly past the text column as they scroll under the title.
                                val bleed=if(journal)4.dp.toPx() else 0f
                                drawRect(background,Offset(-bleed,0f),androidx.compose.ui.geometry.Size(size.width+2*bleed,size.height))
                            }.padding(bottom=6.dp)) {
                            Row(Modifier.fillMaxWidth().drawBehind{
                                when(t.id) {
                                    // A pencil line drawn twice when it matters, a receipt's torn edge, a thick-and-thin editorial rule.
                                    "journal"->{
                                        drawLine(headerLine,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(danger)null else paperDash())
                                        if(danger)drawLine(headerLine,Offset(0f,size.height-3.dp.toPx()),Offset(size.width,size.height-2.dp.toPx()),1.dp.toPx())
                                    }
                                    "objects"->{
                                        val tooth=7.dp.toPx();val top=size.height-3.5.dp.toPx();val teeth=Path().apply{moveTo(0f,top);var x=0f;while(x<size.width){lineTo(x+tooth/2,size.height);lineTo(x+tooth,top);x+=tooth}}
                                        clipRect{drawPath(teeth,headerLine,style=Stroke(1.dp.toPx()))}
                                    }
                                    else->{
                                        drawLine(headerLine,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
                                        drawRect(headerLine,Offset(0f,size.height-3.dp.toPx()),androidx.compose.ui.geometry.Size(37.dp.toPx(),3.dp.toPx()))
                                    }
                                }
                            }.padding(bottom=if(journal)14.dp else if(objects)15.dp else 18.dp),horizontalArrangement=Arrangement.spacedBy(if(objects)12.dp else 0.dp),verticalAlignment=Alignment.CenterVertically){
                                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                    YText(title,t.type.title-if(narrow)2 else 0,Modifier.weight(1f,fill=false).testTag("sheet-title").semantics{heading()},cssLineBox=true,lineHeightMultiplier=1.5f,color=if(danger)t.danger else t.ink,weight=if(objects)FontWeight.Medium else FontWeight.Normal)
                                    info?.let{YInfo(title,it)}
                                }
                                action?.invoke()
                                if(dismissible)Box(Modifier.size(if(objects)30.dp else 36.dp).testTag("sheet-close").then(if(objects)Modifier.background(Color(0xfff0e2ca),RoundedCornerShape(11.dp)) else Modifier).semantics{text=AnnotatedString("×");contentDescription=closeLabel}.clickable{close()},contentAlignment=Alignment.Center){YIcon("close",Modifier.size(if(objects)16.dp else 18.dp))}
                            }
                            headerExtra?.invoke()
                        }
                        Column(Modifier.fillMaxWidth().padding(bottom=if(journal)27.dp else 30.dp),verticalArrangement=Arrangement.spacedBy(15.dp)) {
                            Column(Modifier.fillMaxWidth().testTag("sheet-body-content").padding(top=if(objects)14.dp else 0.dp),verticalArrangement=Arrangement.spacedBy(15.dp)){CompositionLocalProvider(LocalSheetViewport provides viewport,LocalSheetFooter provides footer,LocalBringIntoViewSpec provides platformScroll){content()}}
                            if(footer.content==null||journal||objects)SheetEdge(danger)
                        }
                    }
                }
                footer.content?.invoke()
            }
        }
    }
}

/** Wordless lower edge of the sheet's paper: a closing rule, a pencil swirl, the bar code of a receipt. */
@Composable private fun SheetEdge(danger:Boolean) {
    val t=LocalYohaku.current
    Box(Modifier.fillMaxWidth().padding(top=7.dp).testTag("sheet-edge").clearAndSetSemantics{},contentAlignment=if(t.id=="journal")Alignment.CenterEnd else Alignment.Center) {
        when(t.id) {
            "journal"->Canvas(Modifier.size(58.dp,14.dp).rotate(-2f)) {
                val y=size.height/2
                val swirl=Path().apply{moveTo(0f,y);var x=0f;repeat(4){i->quadraticTo(x+size.width/8,if(i%2==0)0f else size.height,x+size.width/4,y);x+=size.width/4}}
                drawPath(swirl,if(danger)t.danger else t.warm,style=Stroke(1.3.dp.toPx(),cap=StrokeCap.Round))
            }
            "objects"->Canvas(Modifier.size(46.dp,14.dp)){var x=0f;var i=0;while(x<size.width){drawRect(Color(0xffc7b193).copy(alpha=.7f),Offset(x,0f),androidx.compose.ui.geometry.Size((if(i%3==0)2 else 1).dp.toPx(),size.height));x+=(if(i%4==1)5 else 3).dp.toPx();i++}}
            else->Canvas(Modifier.fillMaxWidth().height(4.dp)){drawLine(t.line,Offset(0f,.5.dp.toPx()),Offset(size.width,.5.dp.toPx()),1.dp.toPx());drawRect(if(danger)t.danger else t.ink,Offset(size.width/2-18.dp.toPx(),0f),androidx.compose.ui.geometry.Size(36.dp.toPx(),3.dp.toPx()))}
        }
    }
}

package com.yohaku.expensetracker.ui.features

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.relocation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import java.time.*
import java.time.format.DateTimeFormatter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.csv.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import kotlinx.coroutines.flow.collect

@Composable internal fun CsvImportScreen(s:BookSnapshot,vm:AppViewModel,modifier:Modifier=Modifier,providedModel:CsvImportViewModel?=null,onWizard:(Boolean)->Unit={}) {
    val context=LocalContext.current
    val model:CsvImportViewModel=providedModel?:viewModel(key="csv-${s.book.id}",factory=object:androidx.lifecycle.ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T:androidx.lifecycle.ViewModel> create(modelClass:Class<T>):T=CsvImportViewModel(vm.repository,s.book.id) as T
    })
    val state by model.state.collectAsState()
    val notify by rememberUpdatedState(LocalResultNotice.current)
    LaunchedEffect(model,vm){model.haptics.collect{
        vm.haptic(it)
        if(it==Haptic.Done)model.state.value.imported?.let{n->notify("已导入 $n 条，可在这里撤销整批","$n 件を取り込みました。ここから一括で取り消せます")}
    }}
    val history by remember(s.book.id){vm.repository.db.csvImportDao().batches(s.book.id)}.collectAsState(emptyList())
    val select=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let{uri->model.open(context,uri)}}
    var newAccount by remember{mutableStateOf(false)}
    var confirm by remember{mutableStateOf(false)}
    var undo by remember{mutableStateOf<CsvBatchEntity?>(null)}
    // Which rows of the last step are listed, and the request to bring the first unresolved one into view.
    var filter by remember(state.document,state.step){mutableStateOf<CsvFilter?>(null)}
    var jump by remember(state.document){mutableIntStateOf(0)}
    val t=LocalYohaku.current
    val document=state.document
    val wizard=document!=null
    val tellWizard by rememberLatest(onWizard)
    LaunchedEffect(wizard){tellWizard(wizard)}
    DisposableEffect(Unit){onDispose{tellWizard(false)}}
    val leavePage=LocalPageBack.current
    val stepBack={if(state.step>0)model.step(state.step-1)else model.close()}
    BackHandler(enabled=wizard,onBack=stepBack)
    val scroll=remember(wizard,state.step){ScrollState(0)}
    Column(modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(scroll).testTag("page-scroll").padding(pageContentPadding()).padding(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(15.dp)) {
            YPageHeader(pageName("csv-import"),onBack=if(wizard)stepBack else leavePage,
                info=word("导入到「${s.book.name}」，生成正式记录并计入余额、分析和预算。和流水核对是两回事。","「${s.book.name}」に正式な記録を作り、残高・分析・予算に反映します。明細の照合とは別の機能です。"))
            if(document==null) {
                YButton(word("选择 CSV 文件","CSV ファイルを選ぶ"),{select.launch(arrayOf("*/*"))},Modifier.fillMaxWidth().testTag("csv-open"),primary=true,enabled=!state.busy)
                state.error?.let{YText(csvMessage(it),t.type.body+1,Modifier.testTag("csv-error"),color=t.warm)}
                if(state.unreadable&&state.error!=null)CsvReading(state,model)
                if(history.isNotEmpty())Column(Modifier.fillMaxWidth().padding(top=8.dp).testTag("csv-history")) {
                    ThemeSection(word("导入记录","取り込み履歴"))
                    history.forEach{batch->CsvBatchRow(batch,!state.busy){model.events(batch)}}
                }
            }else {
                YSteps(state.step+1,listOf(word("文件","ファイル"),word("列对应","列"),word("归类","分類"),word("预览","確認")),"csv-steps")
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                    YIcon("table",Modifier.size(18.dp),t.accent)
                    YText(state.fileName+word(" · ${document.data.size} 行","・${document.data.size} 行"),t.type.body,Modifier.weight(1f),lineHeightMultiplier=1.4f)
                    YLink(word("重选","選び直す"),{select.launch(arrayOf("*/*"))},Modifier.testTag("csv-open"))
                }
                when(state.step) {
                    0->{
                        state.repeatedAt?.let{at->val day=csvDay(at)
                            YText(word("这份文件已于 $day 导入过，重复行会默认跳过。","このファイルは $day に取り込み済みです。重複する行は既定でスキップします。"),t.type.body+1,Modifier.testTag("csv-repeated"),color=t.warm)}
                        CsvTable(document)
                        var adjust by rememberSaveable{mutableStateOf(false)}
                        val reading=if(state.readingAdjusted)listOf(document.encoding,csvDelimiters().first{it.first==document.delimiter}.second,
                            if(document.header)word("有表头","見出しあり")else word("无表头","見出しなし")).joinToString(" · ")else ""
                        YDisclosure(word("看起来不对？","表示がおかしい？"),adjust,{adjust=!adjust},summary=reading,toggleTag="csv-reading"){CsvReading(state,model)}
                    }
                    1->{
                        if(state.remembered)YText(word("已沿用上次的对应","前回の対応を使っています"),t.type.label,color=t.muted)
                        CsvColumns(document,state.settings,model::configure)
                    }
                    2->CsvMappings(s,document,state.settings,model::configure,{newAccount=true})
                    3->state.preview?.let{CsvReview(it,state,s,filter,{f->filter=f},jump,model::edit)}
                }
            }
        }
        if(document!=null)CsvBar {
            state.error?.let{YText(csvMessage(it),t.type.body,Modifier.fillMaxWidth().testTag("csv-error"),color=t.warm)}
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                if(state.step>0)YButton(word("上一步","戻る"),{model.step(state.step-1)},Modifier.testTag("csv-previous"),enabled=!state.busy)
                Box(Modifier.weight(1f)) {
                    if(state.step<3)YButton(if(state.step==0&&state.repeatedAt!=null)word("仍要继续","それでも続ける")else word("下一步","次へ"),{model.step(state.step+1)},Modifier.fillMaxWidth().testTag("csv-next"),primary=true,enabled=!state.busy)
                    else {
                        val blocked=state.preview?.blocked?.size?:0;val count=state.preview?.selected?.size?:0
                        if(blocked>0)YButton(word("还有 $blocked 行需处理","あと $blocked 行の対応が必要"),{filter=CsvFilter.ISSUES;jump++},Modifier.fillMaxWidth().testTag("csv-resolve"),primary=true,enabled=!state.busy)
                        else YButton(if(count==0)word("没有要导入的行","取り込む行がありません")else word("导入 $count 条","$count 件を取り込む"),{confirm=true},Modifier.fillMaxWidth().testTag("csv-import"),primary=true,enabled=!state.busy&&state.preview?.canImport==true)
                    }
                }
            }
        }
    }
    if(newAccount)AccountEditor(s,vm,{newAccount=false})
    if(confirm)state.preview?.selected?.let{rows->YSheet(word("确认导入","取り込みの確認"),{confirm=false}) {
        YText(if(rows.all{it.historical})word("将导入 ${rows.size} 条到「${s.book.name}」。日期都在账户开始记账之前，账户余额不变。","${rows.size} 件を「${s.book.name}」に取り込みます。すべて記帳開始より前の日付のため、口座残高は変わりません。")
            else word("将导入 ${rows.size} 条到「${s.book.name}」，账户余额会随之变化。","${rows.size} 件を「${s.book.name}」に取り込みます。口座残高も変わります。"),t.type.body+2)
        if(rows.any{it.source.kind=="INCOME"&&it.source.category in listOf("退款","返金")})YText(word("「退款」按普通收入导入，不会关联原消费。","「返金」は通常の収入として取り込み、元の支出とは関連付けません。"),t.type.body)
        YButton(word("导入 ${rows.size} 条","${rows.size} 件を取り込む"),{confirm=false;model.importBatch()},Modifier.testTag("csv-confirm"),primary=true)
    }}
    undo?.let{batch->YSheet(word("撤销整批","一括取り消し"),{undo=null},danger=true) {
        YText(word("本批次仍存在的记录及其关联退款将一起进入回收站，30 天内可整组恢复。","このバッチに残る記録と関連する返金をごみ箱へ移します。30日以内はグループで復元できます。"),t.type.body+1)
        YButton(word("移至回收站","ごみ箱へ移動"),{undo=null;model.undo(batch)},Modifier.testTag("csv-undo-confirm"),primary=true,danger=true)
    }}
    val events=state.batchEvents
    if(events!=null&&undo==null)YSheet(state.batch?.fileName?:word("批次记录","取り込んだ記録"),model::closeEvents) {
        var page by remember(events){mutableIntStateOf(0)}
        state.batch?.let{YText(csvDay(it.createdAt)+word(" · 共 ${it.rowCount} 行 · 迁入 ${it.importedCount} · 跳过 ${it.skippedCount}","・全 ${it.rowCount} 行・取り込み ${it.importedCount}・スキップ ${it.skippedCount}"),t.type.body)}
        if(events.isEmpty())YText(word("记录已永久清理","記録は完全に削除されています"))
        events.drop(page*30).take(30).forEach{e->CsvEventRow(e)}
        CsvPager(page,events.size,30){page=it}
        if(events.any{it.deletedAt!=null})YButton(word("去回收站恢复","ごみ箱で復元"),{model.closeEvents();vm.navigate("trash")},Modifier.fillMaxWidth())
        if(events.any{it.deletedAt==null})YButton(word("撤销整批","一括で取り消す"),{undo=state.batch},Modifier.fillMaxWidth().testTag("csv-undo"),danger=true)
    }
    if(state.busy)YSheet(word("正在处理","処理しています"),{},dismissible=false){
        YProgress(fraction=state.progress?.let{(done,total)->done.toFloat()/total.coerceAtLeast(1)})
        state.progress?.let{(done,total)->YText("$done / $total",t.type.section,number=true)}
    }
}

internal enum class CsvFilter{ISSUES,DUPLICATES,ALL}
private fun csvDay(millis:Long)=Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().let{if(it.year==LocalDate.now().year)"${it.monthValue}/${it.dayOfMonth}" else it.toString()}

/** Step buttons stay in reach below the scrolling step. */
@Composable private fun CsvBar(content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val edge=when(t.id) {
        "objects"->Modifier.background(t.surface,RoundedCornerShape(topStart=22.dp,topEnd=22.dp))
        else->Modifier.background(t.bg).drawBehind{drawLine(if(t.id=="journal")t.line else t.ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=if(t.id=="journal")paperDash()else null)}
    }
    Column(Modifier.fillMaxWidth().testTag("csv-bar").then(edge).padding(pageContentPadding()).padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
}

/** The file as it was read: its own columns, side by side. */
@Composable private fun CsvTable(document:CsvDocument) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(if(objects)16.dp else 0.dp)
    val frame=if(objects)Modifier.clip(shape).background(t.surface).border(1.dp,t.line,shape)else Modifier.drawBehind{
        val dash=if(journal)paperDash()else null
        drawLine(if(journal)t.line else t.ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=dash)
        drawLine(if(journal)t.line else t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=dash)
    }
    val head=if(objects)Color(0xfff2e2c6)else if(journal)Color(0xffe5e8da)else t.soft
    Row(Modifier.fillMaxWidth().testTag("csv-table").then(frame).horizontalScroll(rememberScrollState())) {
        document.labels.forEachIndexed{i,label->Column(Modifier.width(IntrinsicSize.Max).widthIn(min=56.dp,max=170.dp)) {
            YText(label.ifBlank{" "},t.type.label,Modifier.fillMaxWidth().background(head).padding(horizontal=10.dp,vertical=7.dp),bold=true,lineHeightMultiplier=1.4f,maxLines=1,overflow=TextOverflow.Ellipsis)
            document.data.take(5).forEach{row->YText(row.getOrElse(i){""}.replace('\n',' ').ifBlank{" "},t.type.label,Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=6.dp),lineHeightMultiplier=1.4f,maxLines=1,overflow=TextOverflow.Ellipsis)}
        }}
    }
}

@Composable private fun csvDelimiters()=listOf("," to word("逗号","カンマ"),"\t" to word("制表符","タブ"),";" to word("分号","セミコロン"))

@Composable private fun CsvReading(state:CsvUiState,model:CsvImportViewModel) {
    YSelect(word("编码","文字コード"),state.settings.encoding,listOf("AUTO" to word("自动","自動")+state.document?.let{if(state.settings.encoding=="AUTO")" · ${it.encoding}"else ""}.orEmpty(),"UTF-8" to "UTF-8","Shift_JIS" to "Shift_JIS","GBK" to "GBK","UTF-16LE" to "UTF-16LE","UTF-16BE" to "UTF-16BE"),{model.decode(encoding=it,delimiter=null)})
    state.document?.let{document->
        YSelect(word("分隔符","区切り文字"),document.delimiter,csvDelimiters(),{model.decode(delimiter=it)})
        YToggle(word("第一行是表头","1行目は見出し"),document.header,{model.decode(header=it)})
    }
}

@Composable private fun Modifier.csvRow():Modifier {
    val t=LocalYohaku.current
    return if(t.id=="objects")padding(vertical=4.dp).background(t.surface,RoundedCornerShape(14.dp)).border(1.dp,t.line,RoundedCornerShape(14.dp)).padding(horizontal=13.dp,vertical=11.dp)
        else drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(t.id=="journal")paperDash()else null)}.padding(vertical=11.dp)
}
@Composable private fun CsvBatchRow(batch:CsvBatchEntity,enabled:Boolean,onOpen:()->Unit) {
    val t=LocalYohaku.current
    Row(Modifier.fillMaxWidth().testTag("csv-batch-${batch.id}").clickable(enabled=enabled,role=Role.Button,onClick=onOpen).csvRow(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        YText(csvDay(batch.createdAt),t.type.body,color=t.muted,number=true)
        YText(batch.fileName,t.type.body+1,Modifier.weight(1f),lineHeightMultiplier=1.4f)
        YText(word("迁入 ${batch.importedCount}","${batch.importedCount} 件"),t.type.body,color=t.muted)
    }
}
@Composable private fun CsvEventRow(e:EventEntity) {
    val t=LocalYohaku.current
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        YText(monthDay(e.date),t.type.body,Modifier.widthIn(min=40.dp),color=t.muted,number=true)
        YText(e.merchant.ifBlank{e.note}.ifBlank{"—"},t.type.body,Modifier.weight(1f),lineHeightMultiplier=1.4f)
        if(e.deletedAt!=null)YStatusTag(word("回收站","ごみ箱"))
        YText(Money(Currency.valueOf(e.currency),e.amountMinor).display(),t.type.body,number=true)
    }
}

@Composable private fun CsvColumns(document:CsvDocument,settings:CsvSettings,onChange:(CsvSettings)->Unit) {
    val names=listOf(word("日期（必选）","日付（必須）"),word("金额（必选）","金額（必須）"),word("收支类型","収支区分"),word("分类","カテゴリ"),word("备注","メモ"),word("商户","お店"),word("账户","口座"))
    val options=listOf(-1 to word("未对应","対応なし"))+document.labels.mapIndexed{i,label->i to "${i+1} · $label"}
    CsvParser.fields.forEachIndexed{i,field->YSelect(names[i],settings.columns[field]?:-1,options,{col->onChange(settings.copy(columns=if(col<0)settings.columns-field else settings.columns+(field to col)))})}
    YSelect(word("日期格式","日付形式"),settings.dateFormat,listOf("AUTO" to word("自动识别（忽略时间）","自動認識（時刻を除く）"))+listOf("yyyy-MM-dd","yyyy/M/d","yyyy.M.d","yyyy年M月d日").map{it to it},{onChange(settings.copy(dateFormat=it))})
    YSelect(word("收支判断","収支の判定"),settings.rule,listOf("TYPE" to word("按类型列","区分列を使う"),"SIGN" to word("按金额正负（负数为支出）","金額の符号（負数は支出）"),"EXPENSE" to word("全部视为支出","すべて支出")),{onChange(settings.copy(rule=it))})
    if(settings.rule=="TYPE") {
        val values=settings.columns["type"]?.let{i->document.data.map{it.getOrElse(i){""}}.distinct()}.orEmpty()
        if(values.isEmpty())YText(word("请先对应收支类型列，或换一种判断方式。","収支区分の列を対応させるか、別の判定方法を選んでください。"),LocalYohaku.current.type.body,color=LocalYohaku.current.warm)
        values.forEach{value->YSelect(value.ifBlank{word("空值","空欄")},settings.types[value]?:CsvParser.direction(value)?:"UNSET",listOf("UNSET" to word("请选择","選択してください"),"EXPENSE" to word("支出","支出"),"INCOME" to word("收入","収入"),"SKIP" to word("跳过","スキップ")),{onChange(settings.copy(types=settings.types+(value to it)))})}
    }
    YToggle(word("备注同时作为商户名","メモをお店の名前にも使う"),settings.noteAsMerchant,{onChange(settings.copy(noteAsMerchant=it))})
}

@Composable private fun CsvMappings(s:BookSnapshot,document:CsvDocument,settings:CsvSettings,onChange:(CsvSettings)->Unit,onNewAccount:()->Unit) {
    val accounts=s.accounts.filter{csvAccountAllowed(it,s.book)}
    val stopped=word("已停用","停止中");val otherCurrency=word("币种不是 ${s.book.currency}","通貨が ${s.book.currency} ではありません")
    val unavailable=s.accounts.filterNot{csvAccountAllowed(it,s.book)}.associate{it.id to if(!it.active)stopped else otherCurrency}
    val named=(accounts+s.accounts.filter{it.id in unavailable}).map{it.id to it.name}
    YSelect(word("目标账户","取り込み先の口座"),settings.accountId,listOf("" to word("请选择账户","口座を選択"))+named,{onChange(settings.copy(accountId=it))},columns=2,unavailable=unavailable,
        info=word("收入只能进资金账户。账户开始记账那天之前的记录算在期初余额里，不改变余额；当天起的记录会改变余额。","収入は資金口座のみです。口座の記帳開始日より前の記録は期首残高に含め、残高を変えません。開始日以降の記録は残高に反映します。"))
    YLink(word("新建账户","口座を新規作成"),onNewAccount,Modifier.testTag("csv-new-account"))
    settings.columns["account"]?.let{i->document.data.map{it.getOrElse(i){""}}.distinct().forEach{value->YSelect(word("账户 · ","口座・")+value.ifBlank{word("空值","空欄")},settings.accounts[value].orEmpty(),listOf("" to word("同目标账户","取り込み先と同じ"))+named,{onChange(settings.copy(accounts=settings.accounts+(value to it)))},columns=2,unavailable=unavailable)}}
    val groups=CsvParser.values(document,settings).filter{it.kind in listOf("EXPENSE","INCOME")}.groupBy{it.kind!! to it.category}
    groups.forEach{(key,rows)->
        val (kind,value)=key
        val label=(if(kind=="INCOME")word("收入","収入")else word("支出","支出"))+" · "+value.ifBlank{word("没有分类","カテゴリなし")}+" (${rows.size})"
        val matching=s.categories.filter{it.kind==kind&&s.categoryEnabled(it.id)}.map{it.id to s.path(it.id)}
        val mapKey=CsvParser.categoryKey(kind,value)
        val chosen=if(value.isBlank())settings.defaults[kind].orEmpty()else settings.categories[mapKey]?:csvCategoryChoice(s,kind,value)
        val newChoice=if(value.isBlank())"NEW:"+word("未分类","未分類")else"NEW"
        val options=listOf("" to word("请选择分类","カテゴリを選択"),newChoice to word("新建为一级分类","親カテゴリを新規作成"))+matching
        Panel {
            fun update(choice:String){onChange(if(value.isBlank())settings.copy(defaults=settings.defaults+(kind to choice))else settings.copy(categories=settings.categories+(mapKey to choice)))}
            YSelect(label,if(chosen.startsWith("NEW:"))newChoice else chosen,options,{update(it)},Modifier.testTag("csv-category-$mapKey"))
            if(chosen.startsWith("NEW:"))YField(word("新分类名称","新しいカテゴリ名"),chosen.removePrefix("NEW:"),{update("NEW:$it")})
        }
    }
}

@Composable private fun CsvReview(preview:CsvPreview,state:CsvUiState,s:BookSnapshot,filter:CsvFilter?,onFilter:(CsvFilter)->Unit,jump:Int,onEdit:(Int,CsvEdit)->Unit) {
    val t=LocalYohaku.current
    val selected=preview.selected
    val currency=Currency.valueOf(s.book.currency)
    fun money(rows:List<CsvPreviewRow>)=Money(currency,rows.mapNotNull{it.minor}.fold(0L,Math::addExact)).display()
    val incomeLabel=word("收入","収入");val expenseLabel=word("支出","支出")
    ThemeAuditPanel(word("导入 ${selected.size} 条","取り込み ${selected.size} 件"),Modifier.testTag("csv-summary")) {
        val dates=selected.mapNotNull{it.date}
        val facts=buildList {
            if(dates.isNotEmpty())add(word("日期","日付") to dates.min()+" ～ "+dates.max())
            for((kind,label) in listOf("EXPENSE" to expenseLabel,"INCOME" to incomeLabel)) {
                val rows=selected.filter{it.source.kind==kind};if(rows.isEmpty())continue
                add(label to word("${rows.size} 笔 / ${money(rows)}","${rows.size} 件 / ${money(rows)}"))
                val historical=rows.filter{it.historical};val normal=rows.filterNot{it.historical}
                if(historical.isNotEmpty())add(word("$label · 已包含期初","$label・期首に含む") to word("${historical.size} 笔 / ${money(historical)}","${historical.size} 件 / ${money(historical)}"))
                if(normal.isNotEmpty())add(word("$label · 会改变账户余额","$label・口座残高が変わる") to word("${normal.size} 笔 / ${money(normal)}","${normal.size} 件 / ${money(normal)}"))
            }
            val new=selected.mapNotNull{r->r.newCategory?.let{r.source.kind to it}}.distinct()
            if(new.isNotEmpty())add(word("新建分类","新しいカテゴリ") to new.joinToString("、"){(kind,name)->(if(kind=="INCOME")incomeLabel else expenseLabel)+" / "+name})
        }
        if(facts.isNotEmpty())RecordFacts(facts,audit=true)
    }
    val duplicates=preview.rows.filter{it.duplicate}
    val shown=filter?:if(preview.blocked.isNotEmpty())CsvFilter.ISSUES else if(duplicates.isNotEmpty())CsvFilter.DUPLICATES else CsvFilter.ALL
    var page by remember(shown){mutableIntStateOf(0)}
    FlowRow(Modifier.fillMaxWidth().testTag("csv-filters").selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically) {
        YRadioChip(word("问题 ${preview.blocked.size}","要対応 ${preview.blocked.size}"),shown==CsvFilter.ISSUES,{onFilter(CsvFilter.ISSUES)},Modifier.testTag("csv-filter-issues"))
        YRadioChip(word("重复 ${duplicates.size}","重複 ${duplicates.size}"),shown==CsvFilter.DUPLICATES,{onFilter(CsvFilter.DUPLICATES)},Modifier.testTag("csv-filter-duplicates"))
        YRadioChip(word("全部 ${preview.rows.size}","すべて ${preview.rows.size}"),shown==CsvFilter.ALL,{onFilter(CsvFilter.ALL)},Modifier.testTag("csv-filter-all"))
        YInfo(word("重复","重複"),word("和已有记录的日期、金额、商户、备注都相同，默认跳过。文件内部相同的行会各自导入。","既存の記録と日付・金額・お店・メモが同じ行は既定でスキップします。ファイル内の同じ行はそれぞれ取り込みます。"))
    }
    val rows=when(shown){CsvFilter.ISSUES->preview.blocked;CsvFilter.DUPLICATES->duplicates;CsvFilter.ALL->preview.rows}
    var editing by remember{mutableStateOf<CsvPreviewRow?>(null)}
    val first=remember{BringIntoViewRequester()}
    LaunchedEffect(jump){if(jump>0){page=0;withFrameNanos{};first.bringIntoView()}}
    // Fixing or skipping rows shortens the list; stay on its last page.
    val visiblePage=page.coerceAtMost((rows.size-1).coerceAtLeast(0)/20)
    Column(Modifier.fillMaxWidth()) {
        rows.drop(visiblePage*20).take(20).forEachIndexed{i,row->key(row.source.row) {
            CsvPreviewLine(row,row.source.row+if(state.document?.header==true)2 else 1,currency,Modifier.then(if(i==0)Modifier.bringIntoViewRequester(first)else Modifier),
                onSkip={skip->onEdit(row.source.row,(state.edits[row.source.row]?:CsvEdit()).copy(skip=skip))},onEdit={editing=row})
        }}
    }
    CsvPager(visiblePage,rows.size,20){page=it}
    editing?.let{row->CsvRowEditor(row,state.settings.dateFormat,preview.rows.lastOrNull{it.source.row<row.source.row&&it.date!=null}?.date,{editing=null}) {date,amount->
        editing=null;onEdit(row.source.row,(state.edits[row.source.row]?:CsvEdit()).copy(date=date,amount=amount))
    }}
}

@Composable private fun CsvPreviewLine(row:CsvPreviewRow,number:Int,currency:Currency,modifier:Modifier,onSkip:(Boolean)->Unit,onEdit:()->Unit) {
    val t=LocalYohaku.current
    val byRule=row.source.kind=="SKIP"
    Column(modifier.fillMaxWidth().testTag("csv-row-${row.source.row}").csvRow(),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            YText("$number",t.type.label,Modifier.widthIn(min=24.dp),color=t.muted,number=true)
            Column(Modifier.weight(1f)) {
                YText(listOf(row.source.merchant,row.source.note).filter{it.isNotBlank()}.distinct().joinToString(" · ").ifBlank{row.source.category}.ifBlank{"—"},t.type.body+1,lineHeightMultiplier=1.4f)
                YText(listOf(row.date?:row.source.date,row.source.category).filter{it.isNotBlank()}.joinToString(" · "),t.type.label,color=t.muted,lineHeightMultiplier=1.4f)
            }
            YText(row.minor?.let{Money(currency,it).display()}?:row.source.amount,t.type.body+1,number=true)
        }
        if(!row.skipped)row.issues.forEach{YText(csvMessage(it),t.type.body,color=t.warm,lineHeightMultiplier=1.4f)}
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(row.duplicate)YStatusTag(word("疑似重复","重複候補"),warning=true)
            if(byRule)YStatusTag(word("类型设为跳过","区分でスキップ"))
            Spacer(Modifier.weight(1f))
            if(!byRule){YToggleChip(word("跳过","スキップ"),row.skipped,{onSkip(!row.skipped)},Modifier.testTag("csv-skip-${row.source.row}"))
            YIconButton("edit",word("修改日期和金额","日付・金額を修正"),onEdit,Modifier.testTag("csv-edit-${row.source.row}"))}
        }
    }
}

/** [nearby] is where the calendar opens when the file's own date cannot be read; that text stays visible. */
@Composable private fun CsvRowEditor(row:CsvPreviewRow,format:String,nearby:String?,onClose:()->Unit,onSave:(String,String)->Unit) {
    val t=LocalYohaku.current
    var day by remember(row.source.row){mutableStateOf(row.date)}
    var text by remember(row.source.row){mutableStateOf(row.source.date)}
    var amount by remember(row.source.row){mutableStateOf(row.source.amount)}
    GuardFormChanges(day,text,amount)
    var owner by remember(row.source.row){mutableStateOf<YDateSelection?>(null)}
    YSheet(word("修正此行","この行を修正"),onClose) {
        val label=word("日期","日付")
        day?.let{value->YDateFields(listOf(YDateField("date",label,value)),owner,{owner=it},{_,next->day=next},group="csv-row")}
            ?:Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                YField(label,text,{text=it},Modifier.weight(1f))
                YIconButton("calendar",word("用日历选日期","カレンダーで選ぶ"),{day=nearby?:LocalDate.now().toString();owner=YDateSelection("csv-row","date")},Modifier.testTag("csv-row-calendar"))
            }
        if(row.date==null&&day!=null)YText(word("原文：","元の値：")+row.source.date.ifBlank{"—"},t.type.label,color=t.muted)
        YField(word("金额","金額"),amount,{amount=it})
        YButton(word("保存","保存"),{onSave(day?.let{if(format=="AUTO")it else LocalDate.parse(it).format(DateTimeFormatter.ofPattern(format))}?:text,amount)},Modifier.testTag("csv-row-save"),primary=true)
    }
}
@Composable private fun csvMessage(message:String)=if(LocalLanguage.current=="ja")message.substringAfter(" / ",message)else message.substringBefore(" / ")
@Composable private fun CsvPager(page:Int,count:Int,size:Int,onPage:(Int)->Unit) {
    if(count>size)YActionRow {
        YButton(word("上一页","前へ"),{onPage((page-1).coerceAtLeast(0))},enabled=page>0,haptic=Haptic.Step)
        YText("${page+1} / ${(count+size-1)/size}",LocalYohaku.current.type.body)
        YButton(word("下一页","次へ"),{onPage(page+1)},enabled=(page+1)*size<count,haptic=Haptic.Step)
    }
}

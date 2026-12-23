package com.yohaku.expensetracker.ui.features

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import kotlinx.coroutines.flow.first

@Composable internal fun Setup(vm:AppViewModel,s:BookSnapshot?,first:SetupDraft) {
    val t=LocalYohaku.current
    val language=LocalLanguage.current
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val step=s?.book?.setupStep ?: first.step
    val setupKey=s?.book?.id ?: "first"
    var name by rememberSaveable(setupKey){mutableStateOf(s?.book?.name ?: first.name.ifBlank{if(first.language=="ja")"日々の暮らし" else "日常生活"})}
    var currency by rememberSaveable(setupKey){mutableStateOf(Currency.valueOf(s?.book?.currency ?: first.currency))}
    var date by rememberSaveable(setupKey){mutableStateOf(s?.book?.startDate ?: first.date)}
    var budget by rememberSaveable(setupKey){mutableStateOf(s?.book?.budgetMinor?.let{Money(Currency.valueOf(s.book.currency),it).decimal.toPlainString()} ?: first.budget)}
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    var accountSheet by rememberSaveable{mutableStateOf(false)}
    var originalAccountId by rememberSaveable{mutableStateOf<String?>(null)}
    var settingsSheet by rememberSaveable{mutableStateOf(false)}
    var creating by remember(setupKey){mutableStateOf(false)}
    val setupScroll=rememberScrollState()
    LaunchedEffect(step,setupKey){setupScroll.scrollTo(0)}
    fun persistFirst(theme:String=first.theme,language:String=first.language,stage:Int=step) {
        if(creating)return
        if(s==null)vm.saveSetup(SetupDraft(stage,name,currency.name,date,budget,theme,language))
        else vm.appearance(s.book.id,theme,language)
    }
    fun move(next:Int) { if(s==null)persistFirst(stage=next) else vm.setupStep(s.book.id,next) }
    BackHandler(enabled=step>0||accountSheet){if(accountSheet)accountSheet=false else move(step-1)}
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Column(Modifier.weight(1f).testTag("setup-viewport").verticalScroll(setupScroll).testTag("setup-scroll")) {
        // The welcome page itself offers theme, language and restore.
        if(step>0)YAppHeader(null,{},{focus.clearFocus();keyboard?.hide();settingsSheet=true})
        Column(Modifier.padding(pageContentPadding()).padding(bottom=28.dp).testTag("setup-page"),verticalArrangement=Arrangement.spacedBy(15.dp)) {
        if(step==0) {
            SetupWelcome(t.id,language,{persistFirst(it,language)},{persistFirst(t.id,it)},{move(1)},{vm.navigate("backup")})
        } else {
            SetupProgress(step)
            when(step) {
                1->{
                    YPageHeader(word("账本","帳簿"))
                    Column(Modifier.fillMaxWidth().testTag("setup-book-form")){
                    YField(word("账本名称","帳簿名"),name,{name=it;if(s==null)persistFirst()},Modifier.padding(bottom=16.dp))
                    YSelect(word("统计本位币","基準通貨"),currency,Currency.entries.map{it to (it.name+" · "+when(it){Currency.JPY->word("日元","日本円");Currency.CNY->word("人民币","人民元");Currency.USD->word("美元","米ドル")})},{currency=it;if(s==null)persistFirst()},Modifier.padding(bottom=16.dp),displayLabel=word("统计本位币","集計の基準通貨"),info=word("用于预算和分析，账户可用其他币种。","予算と分析に使います。口座は別の通貨も持てます。"))
                    YField(word("月预算（可选）","月予算（任意）"),budget,{budget=it;if(s==null)persistFirst()},modifier=Modifier.padding(bottom=16.dp),numeric=true,displayLabel=word("月预算（可选）","月予算（任意）")+" · "+currency.name)
                    YDateFields(listOf(YDateField("date",word("开始记账日期","記録の開始日"),date)),dateOwner,{dateOwner=it},{_,v->date=v;if(s==null)persistFirst()})
                    YButton(word("下一步","次へ"),{
                        if(creating)return@YButton
                        creating=true
                        val submittedName=name;val submittedCurrency=currency;val submittedDate=date;val submittedBudget=budget;val submittedTheme=t.id;val submittedLanguage=language
                        vm.execute(onSuccess={vm.haptic(Haptic.Done)},onComplete={creating=false}) {
                        LocalDate.parse(submittedDate)
                        val budgetMinor=submittedBudget.takeIf{it.isNotBlank()}?.let{Money.parse(it,submittedCurrency).minor}
                        if(s==null){
                            val id=vm.repository.createBook(submittedName,submittedCurrency,submittedTheme,submittedLanguage,submittedDate,budgetMinor)
                            vm.preferences.select(id);vm.preferences.clearSetup()
                        }else vm.repository.updateBook(s.book.copy(name=submittedName,currency=submittedCurrency.name,startDate=submittedDate,budgetMinor=budgetMinor,setupStep=2))
                    }},Modifier.padding(top=15.dp).testTag("setup-next-button"),primary=true,enabled=!creating)
                    }
                }
                2,3->{
                    val debt=step==3
                    YPageHeader(if(debt)word("信用卡与借款","カードと借入")else word("资金账户","資金口座"))
                    val accounts=s?.accounts?.filter{AccountType.valueOf(it.type).debt==debt}.orEmpty()
                    if(accounts.isNotEmpty())Column(Modifier.fillMaxWidth().testTag("setup-account-list"),verticalArrangement=Arrangement.spacedBy(14.dp)){
                        accounts.forEach{a->SetupAccountCard(a){originalAccountId=a.id;accountSheet=true}}
                    }
                    if(s!=null)SetupAddAccount(if(debt)word("添加信用卡或借款","カード・借入を追加")else word("添加账户","口座を追加"),large=accounts.isEmpty(),icon=if(debt)"receipt"else"wallet"){originalAccountId=null;accountSheet=true}
                    YButton(if(accounts.isEmpty())word("跳过","スキップ") else word("下一步","次へ"),{move(step+1)},Modifier.padding(top=15.dp).testTag("setup-next-button"),primary=true)
                }
                4->{
                    YPageHeader(word("确认","確認"))
                    s?.let{
                        SetupReview(it){a->originalAccountId=a.id;accountSheet=true}
                        YButton(word("开始使用","使い始める"),{vm.updateBook(it.book.copy(initialized=true))},Modifier.padding(top=20.dp).testTag("setup-finish-button"),primary=true)
                    }
                }
            }
            SetupBackLink{move(step-1)}
        }
        }
        }
    }
    if(settingsSheet)YSheet(word("设置","設定"),{settingsSheet=false}){
        ThemeThumbnails(t.id){persistFirst(it,language)}
        LanguageRow(language,{persistFirst(t.id,it)})
        YLink(word("从备份恢复","バックアップから復元"),{settingsSheet=false;vm.navigate("backup")},arrow=true)
    }
    if(accountSheet&&s!=null)AccountEditor(s,vm,{accountSheet=false},originalAccountId,debtOnly=if(step==4)null else step==3)
}

/** Name, look, language and one way forward; restoring a backup is the only other start. */
@Composable internal fun SetupWelcome(theme:String,language:String,onTheme:(String)->Unit,onLanguage:(String)->Unit,onStart:()->Unit,onRestore:()->Unit) {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth().testTag("setup-welcome"),verticalArrangement=Arrangement.spacedBy(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(top=34.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
            val stand=when(t.id) {
                "journal"->Modifier.rotate(-2f).background(androidx.compose.ui.graphics.Color(0xfffff8e5)).border(1.dp,t.line).padding(12.dp)
                "objects"->Modifier.background(androidx.compose.ui.graphics.Color(0xffe7e9d7),RoundedCornerShape(30.dp,30.dp,18.dp,18.dp)).padding(14.dp)
                else->Modifier
            }
            Box(stand){ThemeArtwork(width=112,height=112)}
            YText(word("余量","ヨハク"),44,Modifier.testTag("page-title-heading").semantics{heading()},letterSpacing=6f,lineHeightMultiplier=1.4f)
        }
        ThemeThumbnails(theme,onTheme)
        LanguageRow(language,onLanguage)
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)) {
            YButton(word("开始记账","記録を始める"),onStart,Modifier.testTag("setup-start-button"),primary=true)
            YLink(word("从备份恢复","バックアップから復元"),onRestore,Modifier.testTag("setup-restore"))
        }
    }
}

/** Each language is written in itself, so a reader of the other one still finds it. */
@Composable internal fun LanguageRow(language:String,onLanguage:(String)->Unit,icon:@Composable ()->Unit={YIcon("language",Modifier.size(20.dp),LocalYohaku.current.muted)},size:Int=LocalYohaku.current.type.body+1) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        icon()
        YText(word("语言","言語"),size,Modifier.weight(1f),lineHeightMultiplier=1.4f)
        YSegments(listOf("zh" to "中文","ja" to "日本語"),language,onLanguage,Modifier.testTag("settings-language"),"language")
    }
}

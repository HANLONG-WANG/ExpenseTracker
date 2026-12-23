package com.yohaku.expensetracker.ui.features

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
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
    val haptics=LocalHaptics.current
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
        YAppHeader(null,{},{focus.clearFocus();keyboard?.hide();settingsSheet=true})
        Column(Modifier.padding(pageContentPadding()).padding(bottom=28.dp).testTag("setup-page"),verticalArrangement=Arrangement.spacedBy(15.dp)) {
        PageEdition("onboarding")
        if(step==0) {
            YLead(word("从今天开始，留一点余量。","今日から、少し余白を。"),word("不用补齐所有过去。从现有余额和欠款开始，慢慢记下日常。","過去の全記録は不要。今の残高と借入から、日々を少しずつ。"),"YOUR FIRST PAGE",word("你好，余量。","こんにちは、ヨハク。"),word("分类从空白开始","カテゴリは空白から"),amountIsText=true,pageFlow=true)
            SetupIntro(listOf(word("一本独立的账本","独立した帳簿") to word("账户、预算、活动和资料各自独立。","口座・予算・シーン・資料を独立管理。"),word("期初不是新的消费","期首残高は新しい支出ではない") to word("现有余额、欠款和已确认账单分别填写。","今の残高・借入・確定明細を分けて入力。"),word("复杂规则可以稍后补齐","計算条件は後からでも") to word("没有规则时，只展示已知安排，不假装能准确预测。","条件未設定なら既知の予定のみ。正確な予測を装いません。")))
            YButton(word("从备份恢复","バックアップから復元"),{vm.navigate("backup")},Modifier.testTag("setup-restore"))
            YButton(word("开始设置我的账本","マイ帳簿を設定"),{move(1)},Modifier.padding(top=if(t.id=="journal")23.dp else if(t.id=="objects")24.dp else 0.dp).testTag("setup-start-button"),primary=true)
        } else {
            SetupProgress(step,pageFlow=true)
            when(step) {
                1->{
                    YLead(word("先给日常，一个名字。","日々に、名前を。"),word("本位币用于预算和分析；账户仍可持有不同币种。","基準通貨は予算・分析用。口座は別の通貨も持てます。"),"FIRST STEPS / 01",pageFlow=true,afterSetupProgress=true)
                    Column(Modifier.fillMaxWidth().testTag("setup-book-form")){
                    YField(word("账本名称","帳簿名"),name,{name=it;if(s==null)persistFirst()},Modifier.padding(bottom=16.dp))
                    YSelect(word("统计本位币","基準通貨"),currency,Currency.entries.map{it to (it.name+" · "+when(it){Currency.JPY->word("日元","日本円");Currency.CNY->word("人民币","人民元");Currency.USD->word("美元","米ドル")})},{currency=it;if(s==null)persistFirst()},Modifier.padding(bottom=16.dp),displayLabel=word("统计本位币","集計の基準通貨"))
                    YField(word("月预算 / 可稍后设置","月予算・後から設定可"),budget,{budget=it;if(s==null)persistFirst()},modifier=Modifier.padding(bottom=16.dp),numeric=true,displayLabel=word("月预算 / 可稍后设置","月予算・後から設定可")+" · "+currency.name)
                    YDateFields(listOf(YDateField("date",word("开始记账日期","記録の開始日"),date)),dateOwner,{dateOwner=it},{_,v->date=v;if(s==null)persistFirst()})
                    Box(Modifier.padding(vertical=15.dp)){SetupNote(word("新账本没有预建分类，也不复制其他账本的账户和记录。","新しい帳簿はカテゴリ未作成。他の口座・記録はコピーしません。"))}
                    YButton(word("下一步：资金账户","次へ：資金口座"),{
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
                    YLead(if(debt)word("已有的欠款，接着记。","今ある借入も、ここから。") else word("现在的钱，放在哪里？","今のお金は、どこに？"),if(debt)word("本金、已确认账单和未来计划分开，不重复计债务。","元金・確定明細・将来計画を区別。借入を重複計上しません。") else word("填入开始日期的实际余额，不当作收入。","開始日の実残高を入力。収入として計上しません。"),"FIRST STEPS / 0$step",pageFlow=true,afterSetupProgress=true)
                    val accounts=s?.accounts?.filter{AccountType.valueOf(it.type).debt==debt}.orEmpty()
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Column(Modifier.fillMaxWidth().testTag("setup-account-list"),verticalArrangement=Arrangement.spacedBy(14.dp)){
                        if(accounts.isEmpty())YEmpty(if(debt)word("可以稍后补齐本金和还款安排。","元金と返済予定は後で補足できます。") else word("从现金或常用银行账户开始。外币账户也可以加入。","現金やよく使う銀行から。外貨口座も追加できます。"))
                        accounts.forEach{a->SetupAccountCard(a){originalAccountId=a.id;accountSheet=true}}
                    }
                    if(s!=null)YButton(if(debt)word("＋ 添加已有信用卡 / 借款","＋ カード・借入を追加") else word("＋ 添加资金账户","＋ 資金口座を追加"),{originalAccountId=null;accountSheet=true},Modifier.fillMaxWidth().testTag("setup-add-account"))
                    }
                    SetupNote(if(debt)word("已确认账单是期初债务的还款安排，不会再叠加一份欠款。","確定明細は期首借入の返済予定。借入額に重ねません。") else word("每个账户保留原币余额。只有汇总展示才做参考换算。","口座残高は元通貨を保持。集計表示だけ参考換算。"))
                    YButton(if(accounts.isEmpty())word("先跳过，稍后添加","後で追加して次へ") else word("保存这一页，继续","このページを保存して次へ"),{move(step+1)},Modifier.padding(top=15.dp).testTag("setup-next-button"),primary=true)
                }
                4->{
                    YLead(word("检查一下，就可以开始。","確認して、はじめよう。"),word("分类由你自己创建，分析重点也由你选择。","カテゴリも、分析の視点も、自分で選択。"),"FIRST STEPS / 04",pageFlow=true,afterSetupProgress=true)
                    s?.let{
                        SetupReview(it){a->originalAccountId=a.id;accountSheet=true}
                        YButton(word("完成，进入我的空白账本","完了・空白のマイ帳簿へ"),{vm.updateBook(it.book.copy(initialized=true))},Modifier.padding(top=20.dp).testTag("setup-finish-button"),primary=true)
                    }
                }
            }
            SetupBackLink{move(step-1)}
        }
        PageFootnote("onboarding")
        }
        }
    }
    if(settingsSheet)YSheet(word("设置","設定"),{settingsSheet=false}){
        Column(Modifier.fillMaxWidth()){themeChoices().forEach{(id,label)->SetupSettingOption(label+(if(id==t.id)" ✓" else ""),{haptics.perform(Haptic.Select,theme=id);persistFirst(id,language);settingsSheet=false})}}
        SetupSettingOption(word("备份与恢复","バックアップと復元"),{settingsSheet=false;vm.navigate("backup")})
        SetupSettingOption(word("切换为日语","中国語へ切替"),{haptics.perform(Haptic.Select);persistFirst(t.id,if(language=="zh")"ja" else "zh")},Modifier.testTag("settings-language"))
    }
    if(accountSheet&&s!=null)AccountEditor(s,vm,{accountSheet=false},originalAccountId,debtOnly=if(step==4)null else step==3)
}

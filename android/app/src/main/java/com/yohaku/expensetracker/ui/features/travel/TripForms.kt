package com.yohaku.expensetracker.ui.features.travel

import com.yohaku.expensetracker.R
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.*

internal val settingsSaver=Saver<TripSettings,String>(save={Json.encodeToString(it)},restore={Json.decodeFromString(it)})
@Composable internal fun basisName(key:String)=when(key){
    "MINE"->travelText(R.string.travel_mine)
    "GROUP"->travelText(R.string.travel_group)
    else->travelText(R.string.travel_paid)
}

@Composable internal fun TravelChoice(label:String,value:String,choices:List<Pair<String,String>>,change:(String)->Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    YSelectTrigger(label,open,{open=!open}) { YText(choices.find{it.first==value}?.second?:value) }
    if(open)choices.forEach{(key,text)->YRadioRow(text,value==key,{change(key);open=false})}
}

@Composable internal fun CityPointSheet(vm:AppViewModel,c:City,dismiss:()->Unit) {
    var x by rememberSaveable{mutableStateOf("")}
    var y by rememberSaveable{mutableStateOf("")}
    GuardFormChanges(x,y)
    YSheet(c.displayName(),dismiss){
        YField(word("自有纬度","自分の緯度"),x,{x=it})
        YField(word("自有经度","自分の経度"),y,{y=it})
        YButton(word("保存到城市库","都市に保存"),{vm.execute(dismiss){vm.travel.saveCity(c.withPoint(coordinates(x,y)))}},
            primary=true,enabled=x.isNotBlank()&&y.isNotBlank())
    }
}

@Composable internal fun CityPicker(vm:AppViewModel,b:String,zone:String,except:List<String>,dismiss:()->Unit,add:(City)->Unit) {
    val cities by remember(b){vm.travel.dao.cities(b)}.collectAsStateWithLifecycle(emptyList())
    var name by rememberSaveable{mutableStateOf("")}
    var country by rememberSaveable{mutableStateOf("")}
    var region by rememberSaveable{mutableStateOf("")}
    var tz by rememberSaveable{mutableStateOf(zone)}
    var lat by rememberSaveable{mutableStateOf("")}
    var lon by rememberSaveable{mutableStateOf("")}
    var error by rememberSaveable{mutableStateOf(false)}
    var pointCity by rememberSaveable{mutableStateOf<String?>(null)}
    GuardFormChanges(country,region,tz,lat,lon)
    YSheet(travelText(R.string.travel_city),dismiss) {
        YField(word("城市","都市"),name,{name=it},inputTag="city-name")
        val directory=remember(cities,b){cityOptions(b,cities)}
        val matches=directory.filter{group->group.none{it.id in except} && group.any{it.matches(name)}}
        var limit by remember(name){mutableIntStateOf(10)}
        val results=matches.take(limit)
        val sources=results.flatten().filter{!it.attribution.isNullOrBlank()&&it.attribution!="USER"}
        if(sources.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                YText(word("城市库","都市一覧"),LocalYohaku.current.type.label,Modifier.weight(1f))
                YInfo(word("城市资料来源","都市情報の出典"),sources.map{
                    it.displayName()+" · "+it.attribution+" · "+it.coordVersion+" · "+it.zoneId
                }.joinToString("\n"))
            }
        }
        YList {
            results.forEach { group->
                val c=group.first()
                var expanded by rememberSaveable(c.id){mutableStateOf(false)}
                YListRow(c.displayName(),Modifier.testTag("city-"+c.id),note=c.subtitle(),onClick={add(c)},
                    trailing=when {
                        group.size>1 -> ({YLink(word("来源","出典"),{expanded=!expanded})})
                        c.source=="USER"&&c.latE7==null -> ({YLink(word("补坐标","座標を追加"),{pointCity=c.id})})
                        else -> null
                    })
                if(expanded) group.forEach{variant->
                    val source=if(variant.source=="USER")word("手填","手入力") else variant.source
                    YListRow(variant.name+" · "+source,note=variant.subtitle(),onClick={add(variant)},
                        trailing=if(variant.source=="USER"&&variant.latE7==null)({YLink(word("补坐标","座標を追加"),{pointCity=variant.id})})else null)
                }
            }
        }
        if(matches.size>limit)YLink(word("更多城市","その他の都市"),{limit+=10})
        cities.find{it.id==pointCity}?.let{c->CityPointSheet(vm,c){pointCity=null}}
        var manual by rememberSaveable{mutableStateOf(false)}
        YDisclosure(word("手填城市","都市を手入力"),manual,{manual=!manual},toggleTag="city-manual"){
            YField(word("国家或地区","国・地域"),country,{country=it})
            YField(word("行政区","都道府県・州"),region,{region=it})
            ZonePicker(tz){tz=it}
            CoordinatesForm(lat,lon,{lat=it},{lon=it})
            if(error)ActivityFieldError(word("请核对城市、国家或地区和坐标","都市・国や地域・座標を確認してください"))
            YButton(word("使用手填城市","入力した都市を使う"),{
                val point=runCatching{coordinates(lat,lon)}.getOrNull()
                error=name.isBlank()||country.isBlank()||point==null
                if(!error && point!=null)add(City(b,name=name.trim(),country=country.trim(),region=region.trim(),zoneId=tz).withPoint(point))
            },primary=true)
        }
    }
}
internal fun City.matches(query:String)=listOf(name,aliases,country,region).any{it.contains(query.trim(),true)}
@Composable internal fun City.displayName()=when(sourceCityKey){
    "Q428989"->word("登别","登別")
    "Q26418"->word("函馆","函館")
    "Q1490"->word("东京","東京")
    "Q1861"->word("曼谷","バンコク")
    else->name
}
@Composable internal fun City.subtitle():String {
    val countryName=when(country){"JP"->"日本";"TH"->word("泰国","タイ");else->country}
    val area=when(sourceCityKey){"Q1490"->word("东京都","東京都");else->region}
    return listOf(countryName,area).filter{it.isNotBlank()}.joinToString(" · ")
}
@Composable internal fun City.sourceInfo(){
    if(!attribution.isNullOrBlank() && attribution!="USER")
        YInfo(word("城市资料来源","都市情報の出典"),"$attribution · $coordVersion · $zoneId")
}
internal fun City.withPoint(point:Pair<Int?,Int?>):City {
    if(point.first==null)return this
    return copy(latE7=point.first,lngE7=point.second,coordSource="USER",coordLicense="OWNER",
        coordVersion=Instant.now().toString(),coordUses="LOCAL,BACKUP,WEATHER,SUN,MAP,TRIP,SHARE",attribution="USER")
}
@Composable internal fun CoordinatesForm(lat:String,lon:String,setLat:(String)->Unit,setLon:(String)->Unit) {
    var expanded by rememberSaveable{mutableStateOf(lat.isNotEmpty())}
    YDisclosure(word("自有坐标","自分の座標"),expanded,{expanded=!expanded}) {
        YField(word("纬度","緯度"),lat,setLat)
        YField(word("经度","経度"),lon,setLon)
    }
}

@Composable internal fun TripFields(s:BookSnapshot,vm:AppViewModel,v:TripSettings,details:TripDetails?=null,starting:String?=null,change:(TripSettings)->Unit) {
    var adding by rememberSaveable{mutableStateOf(false)}
    val friends=v.friends.orEmpty()
    val people=1+v.guests+friends.size
    YList {
        v.cities.forEachIndexed{index,c->
            YListRow(c.displayName(),note=c.subtitle(),leading={c.sourceInfo()},arrow=false,
                onClick=if(index>0)({change(v.copy(cities=listOf(c)+(v.cities-c)))})else null,
                openLabel=word("移到首位","先頭へ移動"),trailing={
                YLink(word("移出","外す"),{change(v.copy(cities=v.cities-c))})
            })
        }
        YListRow(travelText(R.string.travel_destination),Modifier.testTag("trip-city"),onClick={adding=true})
    }
    if(adding)CityPicker(vm,s.book.id,v.zone,v.cities.map{it.id},{adding=false}){city->
        change(v.copy(cities=v.cities+city,cover=if(v.cities.isEmpty()&&v.cover=="ART"&&city.country=="TH")"FLIGHT" else v.cover,zone=if(v.cities.isEmpty())city.zoneId else v.zone))
        adding=false
    }
    TravelOptions(starting!=null,starting,v.zone,people){
        TripPreferences(s,v,details,starting,change)
    }
}

@Composable private fun TripPreferences(s:BookSnapshot,v:TripSettings,details:TripDetails?,starting:String?,change:(TripSettings)->Unit) {
    val friends=v.friends.orEmpty()
    val people=1+v.guests+friends.size
    var participants by rememberSaveable{mutableStateOf(false)}
    ZonePicker(v.zone,starting?:details?.trip?.reviewedStart){change(v.copy(zone=it))}
    YDisclosure(travelText(R.string.travel_party),participants,{participants=!participants},summary=word("含本人 $people 人","自分を含め $people 人"),toggleTag="trip-party") {
        YActionRow {
            YButton(word("减一人","1人減らす"), {change(v.copy(guests=v.guests-1))},enabled=v.guests>0)
            YText(word("未具名 ${v.guests} 人","名前未設定 ${v.guests} 人"))
            YButton(word("加一人","1人追加"), {change(v.copy(guests=v.guests+1))},Modifier.testTag("trip-guest-add"))
        }
        s.friends.filter{it.active || it.id in friends}.forEach { f->
            YToggle(f.name,f.id in friends,{checked->
                val undo=v.claims.filterValues{it==f.id}
                change(v.copy(friends=if(checked)friends+f.id else friends-f.id,claims=v.claims-undo.keys,guests=v.guests+undo.size))
            })
        }
        val slots=details?.members.orEmpty().filter{it.kind=="GUEST" && it.active && it.id !in v.claims}
        val candidates=s.friends.filter{f->f.active&&f.id !in friends&&details?.members.orEmpty().none{it.friendId==f.id}}
        for(slot in details?.members.orEmpty().filter{it.id in v.claims}){
            val who=s.friends.single{it.id==v.claims[slot.id]}
            YStatusLine(guestName(slot)+" → "+who.name,word("取消指定","割り当てを解除"),{
                change(v.copy(guests=v.guests+1,friends=friends-who.id,claims=v.claims-slot.id))
            })
        }
        if(candidates.isNotEmpty()&&v.guests>0)for(slot in slots)key(slot.id){
            val label=word("为未具名同行人指定朋友","名前未設定の同行者に友達を割り当てる")
            var expanded by rememberSaveable{mutableStateOf(false)}
            YSelectTrigger(if(slots.size==1)label else label+" · "+guestName(slot),expanded,{expanded=!expanded},displayLabel=label){YText(guestName(slot))}
            if(expanded)candidates.forEach{f->
                YRadioRow(f.name,false,{
                    change(v.copy(guests=v.guests-1,friends=friends+f.id,claims=v.claims+(slot.id to f.id)))
                },Modifier.testTag("claim-friend-"+f.id))
            }
        }
    }
    TravelChoice(travelText(R.string.travel_basis),v.basis,listOf("PAID","MINE","GROUP").map{it to basisName(it)}){change(v.copy(basis=it))}
    TripCoverChoice(v.cover,details?.trip?.coverKind=="PHOTO"){change(v.copy(cover=it))}
    var advanced by rememberSaveable{mutableStateOf(false)}
    YDisclosure(word("每日安排偏好","日程の初期設定"),advanced,{advanced=!advanced}) {
        TravelChoice(word("默认交通","主な移動手段"),v.mode,listOf("TRANSIT" to word("公共交通","公共交通機関"),
            "WALK" to word("步行","徒歩"),"CAR" to word("驾车","車"),"BIKE" to word("骑行","自転車"),"TAXI" to word("出租车","タクシー"))){change(v.copy(mode=it))}
        YField(word("每日出发","出発時刻"),v.startTime.orEmpty(),{change(v.copy(startTime=it.ifBlank{null}))},placeholder="HH:mm")
        YField(word("默认停留分钟","滞在時間（分）"),v.stayMinutes?.toString().orEmpty(),{if(it.isBlank()||it.toIntOrNull()!=null)change(v.copy(stayMinutes=it.toIntOrNull()))},numeric=true)
        TravelChoice(word("步行偏好","徒歩の希望"),v.walking,listOf("NORMAL" to word("适中","標準"),"LESS" to word("少走","少なめ"),"MORE" to word("多走","多め"))){change(v.copy(walking=it))}
        YField(word("单次步行上限（分钟）","1回の徒歩上限（分）"),v.walkLimit?.toString().orEmpty(),{if(it.isBlank()||it.toIntOrNull()!=null)change(v.copy(walkLimit=it.toIntOrNull()))},numeric=true)
    }
}

@Composable internal fun TripDialog(s:BookSnapshot,a:ActivityEntity,vm:AppViewModel,action:TripAction,close:()->Unit) {
    val travel=vm.travel
    val busy by vm.busy.collectAsStateWithLifecycle()
    var initial by remember{mutableStateOf<TripSettings?>(null)}
    var details by remember{mutableStateOf<TripDetails?>(null)}
    var review by remember{mutableStateOf<TripReview?>(null)}
    var final by rememberSaveable{mutableStateOf(false)}
    LaunchedEffect(a.id,action) {
        details=travel.details(a.bookId,a.id)
        if(action==TripAction.SAVE)initial=details?.settings()?:TripSettings(friends=s.participants.filter{it.activityId==a.id}.map{it.friendId})
        else review=travel.preview(a.bookId,a.id,action)
    }
    val app=androidx.compose.ui.platform.LocalContext.current.applicationContext as com.yohaku.expensetracker.YohakuApplication
    val calendar=app.journey.calendar
    val links=details?.trip?.let{calendar.bound(it)}.orEmpty()
    var removed by remember{mutableStateOf(setOf<com.yohaku.expensetracker.platform.CalendarLink>())}
    val purge=action==TripAction.PURGE
    val title=when(action){
        TripAction.CLOSE->travelText(R.string.travel_close)
        TripAction.PURGE->travelText(R.string.travel_purge)
        TripAction.SAVE->when(details?.trip?.enabled){
            null->travelText(R.string.travel_enable)
            false->travelText(R.string.travel_reopen)
            true->travelText(R.string.travel_settings)
        }
    }
    val value=review
    var draft by rememberSaveable(stateSaver=settingsSaver){mutableStateOf(TripSettings())}
    var editing by rememberSaveable{mutableStateOf(false)}
    val changed=editing && draft!=initial
    GuardUnsavedChanges(changed)
    if(initial!=null && value==null) {
        val start=initial?:return
        val v=if(editing)draft else start
        ActivityDraftSheet(title,changed,busy,close) {
            if(details?.trip?.reviewedStart?.let{it!=a.startDate}==true)YToggle(word("按天平移自由安排","自由な予定を日数に合わせて移動"),v.shift,{draft=v.copy(shift=it);editing=true})
            if(details?.trip?.departed==true && LocalDate.parse(a.startDate)>LocalDate.now(vm.repository.clock.withZone(ZoneId.of(v.zone))))
                YToggle(word("确认重新出发并保留旧版","旧版を残して再出発"),v.restart,{draft=v.copy(restart=it);editing=true})
            TripFields(s,vm,v,details){draft=it;editing=true}
            LocalPlan.current?.PrepLinks()
            val manager=android.appwidget.AppWidgetManager.getInstance(app)
            val provider=android.content.ComponentName(app,com.yohaku.expensetracker.platform.JourneyWidget::class.java)
            var widget by rememberSaveable{mutableStateOf(false)}
            YLink(word("桌面小组件","ウィジェット"),{widget=true})
            if(widget)YSheet(word("今日旅行","今日の旅"),{widget=false}){
                val count=manager.getAppWidgetIds(provider).size
                YText(word("已添加 $count 个 · 跟随当前账本的首页旅行，显示名称、下一站和时间。","追加済み $count 件 · 現在の帳簿で選択した旅の名前、次の予定、時刻を表示します。"))
                if(manager.isRequestPinAppWidgetSupported)YButton(word("添加到桌面","ホーム画面に追加"),{
                    manager.requestPinAppWidget(provider,null,null);widget=false
                },primary=true)
                else YText(word("从桌面小组件列表添加","ホームのウィジェット一覧から追加"))
            }
            var usage by remember{mutableStateOf(false)}
            YLink(travelText(R.string.travel_usage),{usage=true})
            if(usage)UsagePage{usage=false}
            SheetDock { YButton(word("核对","確認"),{vm.execute {
                val fresh=travel.preview(a.bookId,a.id,action,v)
                require(fresh.current==details){"资料已变化，请重新打开 / 情報が変更されました。開き直してください"}
                review=fresh
            }},Modifier.testTag("trip-preview"),primary=true,enabled=!busy) }
        }
        return
    }
    if(value==null)return
    val back={if(final)final=false else if(action==TripAction.SAVE)review=null else close()}
    val currency=Currency.valueOf(s.book.currency)
    YSheet(title,back,danger=purge) {
        YText(a.name,LocalYohaku.current.type.section)
        val old=value.current
        if(action!=TripAction.SAVE&&old!=null){
            val prep by produceState<Preparation?>(null,old.trip){this.value=travel.dao.preparation(a.bookId,a.id)?.read()}
            if(purge){
                val h=value.holdings
                val exclusive=h.assets.mapNotNull{it.fileId}.distinct().size-h.shared.size
                YText(word("永久清除 ${old.days.size} 天的旅行资料，无法撤销。","${old.days.size} 日分の旅の資料を完全に削除します。元に戻せません。"),
                    LocalYohaku.current.type.section,color=LocalYohaku.current.danger)
                ConsequenceList(listOf(
                    word("行程、估价、预订、票券、版本、旅行设置、同行名册和预算口径。","旅程、見積もり、予約、チケット、版、旅の設定、同行者名簿、予算基準。"),
                    word("清单、提醒、旅行导入和办理资料。","リスト、通知、旅の読み込み・依頼資料。"),
                    word("${h.favorites} 项收藏、${h.visits} 次到访、${h.assets.size} 份资料和 $exclusive 份独占文件。",
                        "お気に入り ${h.favorites} 件、訪問 ${h.visits} 件、資料 ${h.assets.size} 件と専用ファイル $exclusive 件。")))
                ThemeAuditPanel(word("仍然保留","残るもの")){
                    YText(word("活动、预算、预留、流水、退款、朋友往来、个人库、账本模板和 ${h.shared.size} 份共用文件。",
                        "シーン、予算、確保、明細、返金、友達とのやり取り、個人ライブラリ、帳簿のテンプレート、共有ファイル ${h.shared.size} 件。"))
                    YText(word("不会取消外部预订，也不会撤回已发出的文件、外部副本和备份。",
                        "予約元の予約は取り消しません。送信済みファイル、外部コピー、バックアップは回収されません。"))
                }
            }else YText(word("撤下首页旅行卡，回到普通活动。旅行资料与所选口径保留，不会取消订单。",
                "ホームから旅を外し、通常のシーンに戻します。資料と予算基準は保持し、予約は取り消しません。"))
            YText(word("停用旅行提醒，撤下桌面组件内容。","旅の通知を止め、ウィジェットの内容を非表示にします。"))
            prep?.let{YText(word("清单 ${it.items.size} 项","リスト ${it.items.size} 件"))}
            if(links.isNotEmpty()){
                YText(word("仅移除勾选的日历事件，未选事件保留。外部改动需要先核对。","選択した予定のみ端末から削除します。外部の変更は先に確認してください。"))
                for(link in links){
                    val name=link.base.title+" · "+calendarMoment(link.base.start,link.base.zone)
                    YToggle(name,link in removed,{removed=if(it)removed+link else removed-link})
                }
            }
        }
        if(value.datesChanged&&old!=null)YText("${old.trip.reviewedStart} – ${old.trip.reviewedEnd} →")
        YText("${a.startDate} – ${a.endDate}",number=true)
        if(value.datesChanged && value.settings?.shift==true)YText(word("只平移自由安排。订单与到访保留原日。","自由な予定のみ移動します。予約と訪問は元の日付に残します。"))
        else if(value.datesChanged)YText(word("按原日期保留资料，范围外的日期暂存。付款和退款不移动。","資料は元の日付で保持し、期間外の日は保留します。支払日と返金日は変わりません。"))
        val settings=value.settings?:old!!.settings()
        if(value.datesChanged && old!=null)ScheduleImpact(vm,old.trip,a.startDate,a.endDate,settings.shift)
        if(settings.restart)YText(word("新出发时刻将另存对照版。原到访、已用票和旧版本保留。","次の出発時に新しい版を保存します。訪問・使用済みチケット・旧版は保持します。"))
        val facts=listOfNotNull(
            travelText(R.string.travel_basis) to basisName(settings.basis),
            word("已付金额（本人）","自分の支払済み金額") to Money(currency,value.spent).display(),
            a.budgetMinor?.let{word("按实付剩余","支払基準の残額") to Money(currency,it-value.spent).display()},
            word("同行人数","人数") to (1+settings.guests+settings.friends.orEmpty().size).toString(),
            settings.cities.takeIf{it.isNotEmpty()}?.let{word("目的地","目的地") to it.map{c->c.displayName()}.joinToString(" · ")}
        )
        if(action!=TripAction.SAVE){
            var detailsOpen by rememberSaveable{mutableStateOf(false)}
            YDisclosure(word("旅行信息","旅の情報"),detailsOpen,{detailsOpen=!detailsOpen}){
                RecordFacts(facts,audit=true)
            }
        }else{
            RecordFacts(facts,audit=true)
            if(settings.claims.isEmpty()){
                YText(word("保留原流水、往来和默认记账选择","明細・やり取り・記録先の設定を維持します"))
            }else{
                val rows=value.before.paymentSources(a.id)
                settings.claims.forEach{(id,friend)->
                    val slot=old!!.members.single{it.id==id}
                    val amounts=value.before.memberPayments(slot,rows)
                    val name=value.before.friends.single{it.id==friend}.name
                    ThemeAuditPanel(guestName(slot)+" → "+name){
                        RecordFacts(listOf(word("已实付","支払済み") to Money(currency,amounts.paid).display(),
                            word("已承担","負担済み") to Money(currency,amounts.share).display()),audit=true)
                        if(amounts.missingRate)YText(word("未含缺汇率部分","レート未設定分を除く"))
                    }
                }
                YText(word("余款扣除原有份额。匿名时的付款和分摊不计入朋友往来。",
                    "残金は元の負担分を差し引きます。匿名時の支払いと分担は友達との精算に含めません。"))
            }
        }
        val confirm=when{
            purge&&!final->word("继续清理","削除へ進む")
            action==TripAction.SAVE&&old?.trip?.enabled==true->word("保存旅行设置","旅の設定を保存")
            else->title
        }
        YButton(confirm,{
            if(purge&&!final)final=true else vm.execute(onSuccess=close){
                val rows=removed.associateWith{link->
                    val row=calendar.preview(old!!.trip,link.calendar,link.key,null)
                    require(row.link==link&&row.action=="REMOVE"){"请先核对系统日历 / カレンダーを先に確認してください"}
                    row
                }
                check(travel.commit(value)){"资料已变化，请重新核对 / 情報が変更されました。確認し直してください"}
                for((link,row) in rows)calendar.apply(old!!.trip,link.calendar,link.key,row)
            }
        },Modifier.testTag(if(final)"trip-final" else "trip-confirm"),primary=true,danger=purge,enabled=!busy)
        YButton(word("取消","キャンセル"),back)
    }
}

internal val LocalTravelDay=compositionLocalOf<String?>{null}
@Composable internal fun ScheduleImpact(vm:AppViewModel,t:Trip,start:String,end:String,shift:Boolean){
    val impact by produceState<Pair<Itinerary,Itinerary>?>(null,t,start,end,shift){
        value=vm.travel.scheduleImpact(t,start,end,shift)
    }
    val (prior,next)=impact?:return
    if(prior.nodes.isEmpty()&&prior.costs.isEmpty())return
    val totals by produceState<Pair<TravelTotals,TravelTotals>?>(null,t,prior,next){
        value=vm.travel.scheduleTotals(t,prior,next)
    }
    val moved=next.nodes.filterNot{it.system}.filter{n->prior.nodes.find{it.id==n.id}?.date!=n.date}
    val outside=next.nodes.filter{!it.system && it.date.isNotBlank() && it.date !in start..end}
    val detached=next.moves.count{!it.active && prior.moves.any{m->m.id==it.id && m.active}}
    var expanded by remember{mutableStateOf(false)}
    YDisclosure(word("行程影响","旅程への影響"),expanded,{expanded=!expanded},
        summary=word("${moved.size} 项改动 · ${outside.size} 项在旅期外","変更 ${moved.size} 件・期間外 ${outside.size} 件")){
        moved.forEach{n->
            val before=prior.nodes.find{it.id==n.id}?.date.orEmpty()
            YText(n.title+" · "+before+" → "+n.date.ifBlank{travelText(R.string.travel_unplaced)})
        }
        outside.forEach{YText(it.date+" · "+it.title,color=LocalYohaku.current.warm)}
        if(detached>0)YText(word("$detached 段移动需要重接","移動 $detached 区間の再接続が必要です"))
        val base=Currency.valueOf(prior.base)
        totals?.let{(from,to)->
            YText(Money(base,from.total).display()+" → "+Money(base,to.total).display(),number=true)
            if(!from.complete||!to.complete)YText(word("仅含已核对金额","確認済みの金額のみ"))
        }
        next.days.forEach{d->
            val issues=next.times(d.date).issues.filter{it.warning && it.code!=Problem.NO_ROOM}
            if(issues.isNotEmpty())YText(d.date+" · "+issues.map{problem(it)}.joinToString())
        }
    }
}

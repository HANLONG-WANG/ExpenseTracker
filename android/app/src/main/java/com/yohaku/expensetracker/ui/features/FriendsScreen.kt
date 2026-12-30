package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*
import kotlin.math.abs

@Composable internal fun FriendsScreen(s:BookSnapshot,friendId:String?,vm:AppViewModel) {
    // Null: closed. Blank: a new friend.
    var editing by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    val friend=friendId?.let{id->s.friends.find{it.id==id}}
    if(friendId!=null&&friend==null) {
        LaunchedEffect(friendId){vm.returnToRoute("friends")}
        return
    }
    // Someone who left an activity still belongs to it here while something was shared.
    val byActivity=remember(s){s.activities.associate{a->a.id to s.friendBalances(a.id).associateBy{it.friend.id}}}
    fun activities(id:String)=s.activities.filter{a->id in byActivity.getValue(a.id)}
    if(friend==null) {
        YPageHeader(pageName("friends")){YIconButton("add",word("添加朋友","友達を追加"),{editing=""},Modifier.testTag("friend-add"))}
        if(s.friends.isEmpty())YEmpty(word("还没有朋友","友達はまだいません"),{editing=""},word("添加朋友","友達を追加"))
        YList {
            s.friends.sortedByDescending{it.active}.forEach{f->
                val shared=activities(f.id)
                FriendDirectoryRow(f.id,f.name,shared.size,f.active,shared.maxByOrNull{it.startDate}?.name){vm.navigate("friends/"+f.id)}
            }
        }
    }else {
        val currency=Currency.valueOf(s.book.currency)
        YPageHeader(friend.name){YLink(word("编辑","編集"),{editing=friend.id},Modifier.testTag("friend-edit"))}
        if(!friend.active)YStatusTag(word("已停用","停止中"),warning=true)
        val shared=activities(friend.id)
        if(shared.isEmpty())YEmpty(word("还没有一起参加的活动","一緒のシーンはまだありません"))
        else {
            ThemeSection(word("往来","やり取り"),info=word("每个活动各算各的，不跨活动相加，也不是必须还的欠款。","シーンごとに計算し、合算はしません。返すべき借金でもありません。"))
            YList {
                shared.sortedByDescending{it.startDate}.forEach{a->
                    val balance=byActivity.getValue(a.id).getValue(friend.id)
                    val difference=balance.difference
                    val side=if(!balance.hasHistory)word("还没有往来","やり取りはまだありません")else if(difference==0L)word("已平衡","差額なし")else if(difference>0)word("你多付","あなたが多く負担")else word("对方多付","相手が多く負担")
                    YListRow(a.name,Modifier.testTag("friend-activity-${a.id}"),value=if(difference==0L)"" else Money(currency,abs(difference)).display(),
                        note=shortPeriod(a.startDate,a.endDate)+" · "+side,status=if(a.deletedAt!=null)word("活动已删除","シーン削除済み")else "",valueColor=if(difference<0)LocalYohaku.current.warm else LocalYohaku.current.accent,
                        onClick={vm.openActivityFriend.value=a.id to friend.id;vm.navigate("life/"+a.id)})
                }
            }
        }
    }
    editing?.let{id->
        val old=s.friends.find{it.id==id}
        var name by rememberSaveable(id){mutableStateOf(old?.name.orEmpty())}
        var active by rememberSaveable(id){mutableStateOf(old?.active?:true)}
        val busy by vm.busy.collectAsStateWithLifecycle()
        val changed=name!=old?.name.orEmpty()||active!=(old?.active?:true)
        GuardUnsavedChanges(changed)
        ActivityDraftSheet(if(old==null)word("添加朋友","友達を追加")else word("编辑朋友","友達を編集"),changed,busy,{editing=null}) {
            YField(word("名字","名前"),name,{name=it},inputTag="friend-name")
            if(old!=null)YToggle(word("可在活动中选择","シーンで選べる"),active,{active=it},info=word("关闭后不再出现在新活动的候选里，已有的往来保留。","オフにすると新しいシーンの候補に出ません。記録済みのやり取りは残ります。"))
            YButton(word("保存","保存"),{vm.execute(onSuccess={vm.haptic(Haptic.Done);editing=null}){val saved=vm.repository.saveFriend(s.book.id,name,old?.id);if(old!=null)vm.repository.setFriendActive(s.book.id,saved,active)}},Modifier.testTag("friend-save"),primary=true,enabled=!busy&&name.isNotBlank())
        }
    }
}

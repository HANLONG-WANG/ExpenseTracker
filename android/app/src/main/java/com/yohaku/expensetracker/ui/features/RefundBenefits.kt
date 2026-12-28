package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.TravelPrice
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.features.travel.*
import java.time.LocalDate

/** Also available outside the plan, e.g. when editing refunds from the ordinary ledger. */
internal val LocalGuestSlots=compositionLocalOf<Map<String,Member>>{emptyMap()}

@Composable internal fun guestName(slot:Member)=slot.alias?:word("同行人 ","同行者 ")+slot.position

@Composable internal fun BookSnapshot.partyName(key:String,slot:Member?=null):String {
    if(key=="ME")return word("本人","本人")
    if(!key.startsWith("guest:"))return friends.find{it.id==key}?.name?:word("历史成员","過去の同行者")
    val member=slot?:LocalGuestSlots.current[key]
    if(member!=null){
        val label=guestName(member)
        val friend=member.friendId?.let{id->friends.find{it.id==id}}
        return if(friend==null)label else friend.name+word("（原$label）","（元の$label）")
    }
    // After purging a trip only the ledger split remains. Do not recover any former identity.
    val number=ownerParts.asSequence().map{it.party}.filter{it.startsWith("guest:")}.distinct().indexOf(key)+1
    return word("原同行人","過去の同行者")+if(number>0)" $number" else ""
}

@Composable internal fun BenefitEditor(s:BookSnapshot,p:PaymentSource,choice:RefundChoice,onChange:(RefundChoice)->Unit){
    val currency=Currency.valueOf(p.currency)
    if(choice.method=="LEGACY"){
        YStatusLine(word("历史退款待核","過去の返金・未照合"),word("核对分配","分配を確認"),{onChange(RefundChoice("AUTO"))})
        return
    }
    if(p.parts.size<=1&&choice.method!="ASSIGNED")return
    YSelect(word("退款受益人","返金の配分"),choice.method,listOf(
        "AUTO" to if(choice.target==null)word("按剩余份额","残りの負担額に比例")else word("按整笔剩余份额","支払い全体の残額に比例"),"ASSIGNED" to word("指定金额","金額を指定")),
        {onChange(choice.copy(method=it))},Modifier.testTag("refund-benefit"))
    if(choice.method=="ASSIGNED")p.parts.forEach{v->
        YField(s.partyName(v.party)+" · "+currency.name,choice.amounts[v.party].orEmpty(),
            {onChange(choice.copy(amounts=choice.amounts+(v.party to it)))},Modifier.testTag("benefit-"+v.party),numeric=true)
    }
}

@Composable internal fun BenefitChanges(s:BookSnapshot,after:BookSnapshot) {
    (after.refundRules-s.refundRules.toSet()).sortedBy{it.sequence}.forEach{r->
        val list=after.benefits(r.id)
        if(list.size>1||r.method=="LEGACY"||r.treatId!=null||r.splitId!=null){
            ThemeAuditPanel(r.date+" · "+when{
                r.method=="LEGACY"->word("历史待核","過去分・未確認")
                r.status=="VOID"->word("撤回退款","返金を取り消す")
                r.status!="CONFIRMED"->word("待到账","入金待ち")
                else->word("退款分配","返金の配分")+" #"+r.sequence
            }){
                RecordFacts(list.map{v->s.partyName(v.party) to Money(Currency.valueOf(r.currency),v.minor).display()},audit=true)
            }
        }
    }
}

@Composable internal fun OtherRefunds(s:BookSnapshot,p:PaymentSource,vm:AppViewModel,targets:List<Pair<String,String>> = emptyList()){
    var edit by remember{mutableStateOf<RefundRule?>(null)}
    var review by remember{mutableStateOf<OtherRefundReview?>(null)}
    val c=Currency.valueOf(p.currency)
    val unit=Currency.valueOf(s.book.currency)
    s.refundRules.filter{p.owns(it)&&it.eventId==null}.sortedBy{it.sequence?:Long.MAX_VALUE}.forEach{r->
        YListRow(r.date+" · "+when(r.status){
            "VOID"->word("已撤回","取消済み")
            "CONFIRMED"->word("已退","返金済み")+" #"+r.sequence
            "EXPECTED"->word("预计退款","返金予定")
            else->word("待到账","入金待ち")
        },value=Money(c,r.amountMinor).display(),onClick={edit=r})
    }
    YLink(if(p.eventId==null)word("记录退款","返金を記録")else word("预计退款","返金予定"),{
        edit=RefundRule(s.book.id,vm.repository.id(),p.eventId,null,p.treatId,p.splitId,"AUTO",null,null,
            0,0,LocalDate.now(vm.repository.clock).toString(),if(p.eventId==null)"CONFIRMED" else "EXPECTED",p.currency,p.revision)
    })
    edit?.let{r->
        val f=fields(r.id){
            this["date"]=r.date;this["status"]=r.status
            if(r.amountMinor>0){this["amount"]=Money(c,r.amountMinor).decimal.toPlainString();this["base"]=Money(unit,r.baseMinor).decimal.toPlainString()}
        }
        var choice by remember(r){mutableStateOf(r.choice())}
        YSheet(p.title,{edit=null}){
            f.field("date",word("退款日期","返金日"))
            f.field("amount",word("退款金额","返金額")+" · "+p.currency,true)
            if(c!=unit)f.field("base",word("本位币金额","基準通貨額")+" · "+unit.name,true)
            f.choice("status",word("状态","状態"),buildList{
                add("EXPECTED" to word("预计退款","返金予定"))
                if(p.eventId==null){add("PENDING" to word("待到账","入金待ち"));add("CONFIRMED" to word("已到账","入金済み"))}
                if(r.amountMinor>0)add("VOID" to word("撤回退款","返金を取り消す"))
            })
            if(targets.size>1)YSelect(word("退款项目","返金項目"),choice.target,listOf(null to word("按份额","比例配分"))+targets,
                {choice=choice.copy(target=it)})
            BenefitEditor(s,p,choice){choice=it}
            YButton(word("预览","確認"),{vm.execute{
                val amount=Money.parse(f["amount"],c)
                val base=if(c==unit)amount else Money.parse(f["base"],unit)
                review=s.previewOtherRefund(p,r.copy(amountMinor=amount.minor,baseMinor=base.minor,date=f["date"],status=f["status"]),choice,vm.repository.clock.millis())
            }},primary=true)
        }
        review?.let{v->
            YSheet(word("确认退款","返金の確認"),{review=null}){
                YText(v.refund.date+" · "+Money(c,v.refund.amountMinor).display())
                BenefitChanges(s,v.after)
                s.friendChanges(v.after).forEach{YText(it.friendName+" · "+Money(unit,it.before).display()+" → "+Money(unit,it.after).display())}
                YButton(word("确认并保存","確認して保存"),{vm.execute({review=null;edit=null}){vm.repository.commitOtherRefund(v)}},primary=true)
            }
        }
    }
}

@Composable internal fun ProjectShares(s:BookSnapshot,changes:List<ProjectChange>,guests:Map<String,Member>){
    for((old,next) in changes){
        val row=next?:requireNotNull(old)
        val people=old?.parts.orEmpty().keys+next?.parts.orEmpty().keys
        if(people==setOf("ME")&&old==null&&row.title!=null)continue
        val facts=people.map{party->
            val name=s.partyName(party,guests[party])
            fun value(v:ProjectRow?)=TravelPrice(v?.parts?.get(party)?:0,v?.currency?:row.currency).display()
            name to (if(old==null||old==next)value(next)else value(old)+" → "+value(next))
        }
        ThemeAuditPanel(row.title?:word("未分配","未配分")){RecordFacts(facts,audit=true)}
    }
}

@Composable internal fun TravelChanges(s:BookSnapshot,rows:List<com.yohaku.expensetracker.data.travel.TravelImpact>){
    fun MoneyValue(value:Long)=Money(Currency.valueOf(s.book.currency),value).display()
    rows.forEach{row->
        ProjectShares(s,row.changes,row.guests)
        val before=row.before
        val after=row.after
        val facts=listOf(
            Triple(word("已花","支出済み"),before.spent,after.spent),
            Triple(word("已付未入账","未記帳"),before.declared,after.declared),
            Triple(word("确定待付","支払予定"),before.due,after.due),
            Triple(word("预计合计","合計見込み"),before.total,after.total)
        ).filter{it.second!=it.third}.map{it.first to (MoneyValue(it.second)+" → "+MoneyValue(it.third))}
        val disputed=after.disputed-before.disputed
        if(facts.isNotEmpty()||disputed.isNotEmpty())ThemeAuditPanel(row.name){
            if(facts.isNotEmpty())RecordFacts(facts,audit=true)
            disputed.forEach{YText(word("待核 ","要確認 ")+it,color=LocalYohaku.current.warm)}
        }
    }
}

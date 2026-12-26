package com.yohaku.expensetracker.ui.features.command

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.ReviewImpactPanel
import com.yohaku.expensetracker.ui.features.ThemeAuditPanel
import com.yohaku.expensetracker.ui.features.billMonthName
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun ExcludedCommandStep(text:String) {
    val t=LocalYohaku.current
    YText(text,12,if(t.id=="objects")Modifier else Modifier.drawBehind{
        drawLine(t.muted,Offset(0f,size.height/2),Offset(size.width,size.height/2))
    },color=t.muted)
}

@Composable internal fun CommandBatchReviewPanel(batch:CommandFactBatch,account:String,pending:Boolean,busy:Boolean,
    checked:Boolean,onCheck:(Boolean)->Unit,onExclude:(CommandBatchFact)->Unit,onSource:(CommandBatchFact)->Unit,onDetails:(CommandBatchFact)->Unit,
    locations:@Composable (CommandBatchFact)->Unit) {
    val t=LocalYohaku.current
    ThemeAuditPanel(account+" · "+batch.source,Modifier.testTag("command-batch-"+batch.batch)){
        batch.facts.forEach{fact->
            val text=word(fact.zh,fact.ja)
            val remove=word("去掉","外す")
            val style=when(t.id){
                "objects"->Modifier.background(t.soft,RoundedCornerShape(14.dp)).padding(10.dp)
                "journal"->Modifier.drawBehind{drawLine(t.warm,Offset(0f,size.height),Offset(size.width,size.height))}.padding(vertical=6.dp)
                else->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f))}.padding(top=6.dp)
            }
            var open by rememberSaveable(fact.id){mutableStateOf(false)}
            Column(Modifier.fillMaxWidth().then(style),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(Modifier.weight(1f).testTag("command-fact-"+fact.id).clickable(role=Role.Button){open=!open}.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        YText(text,13,Modifier.weight(1f))
                        OpenMark(open)
                    }
                    if(pending)YLink(remove,{if(!busy)onExclude(fact)},Modifier.testTag("command-exclude-"+fact.id))
                }
                if(open){
                    val position=fact.component?.let{word("金额构成 ${it+1}","内訳 ${it+1}")}?:fact.rowNumber?.let{word("第 ${it} 行","${it} 行目")}
                    YText(listOfNotNull(fact.originalPeriod?.let{billMonthName(it)}?:word("官方明细未注明账期","元の明細に請求月なし"),position,fact.sourceRef).joinToString(" · "),12,color=t.muted)
                    locations(fact)
                    YActionRow{
                        YLink(word("查看官方明细","公式明細を見る"),{onSource(fact)},Modifier.testTag("command-fact-source-"+fact.id),arrow=true)
                        YLink(word("详情","詳細"),{onDetails(fact)},Modifier.testTag("command-fact-details-"+fact.id),arrow=true)
                    }
                }
            }
        }
        Box(Modifier.testTag("command-batch-impact-"+batch.batch)){ReviewImpactPanel(batch.impact)}
        if(pending)YToggle(word(batch.requirement.zh,batch.requirement.ja),checked,onCheck,
            Modifier.testTag("command-batch-check-"+batch.batch),enabled=!busy)
    }
}

package com.yohaku.expensetracker.ui.features.command

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.ReviewImpactPanel
import com.yohaku.expensetracker.ui.features.ThemeAuditPanel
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
            val remove=word("剔除","除外")
            val style=when(t.id){
                "objects"->Modifier.background(t.soft,RoundedCornerShape(14.dp)).padding(10.dp)
                "journal"->Modifier.drawBehind{drawLine(t.warm,Offset(0f,size.height),Offset(size.width,size.height))}.padding(vertical=6.dp)
                else->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f))}.padding(top=6.dp)
            }
            Column(Modifier.fillMaxWidth().then(style),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    YText(text,13,Modifier.weight(1f))
                    if(pending)YLink(remove,{if(!busy)onExclude(fact)},Modifier.testTag("command-exclude-"+fact.id))
                }
                val position=fact.component?.let{word("组成 ${it+1}","内訳 ${it+1}")}?:fact.rowNumber?.let{word("第 ${it} 行","${it} 行目")}
                val label=listOfNotNull(fact.originalPeriod?:word("原账期待核","元の締め月を要確認"),position,fact.sourceRef).joinToString(" · ")
                YLink(word("查看原批次","元の明細を見る")+" · "+label,{onSource(fact)})
                locations(fact)
                YLink(word("核对这项变更","この変更の詳細"),{onDetails(fact)})
            }
        }
        Box(Modifier.testTag("command-batch-impact-"+batch.batch)){ReviewImpactPanel(batch.impact)}
        if(pending)YToggle(word(batch.requirement.zh,batch.requirement.ja),checked,onCheck,
            Modifier.testTag("command-batch-check-"+batch.batch),enabled=!busy)
    }
}

package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.LocalYohaku
import com.yohaku.expensetracker.ui.theme.word

private data class LifeTool(val id:String,val icon:String,val name:String,val open:()->Unit)

/** Keep the four destinations together, even before the first activity has been created. */
@Composable internal fun LifeShortcuts(
    enabled:Boolean,friendCount:Int,friends:()->Unit,library:()->Unit,world:()->Unit,cloud:()->Unit,
) {
    val t=LocalYohaku.current
    val tools=buildList {
        add(LifeTool("friends","people",word("朋友","友達"),friends))
        add(LifeTool("library","pin",word("地点库","場所帳"),library))
        if(enabled){
            add(LifeTool("world","map",word("世界足迹","足あと"),world))
            add(LifeTool("cloud-travel","cloud",word("云端办理","クラウド"),cloud))
        }
    }
    val journal=t.id=="journal"
    val objects=t.id=="objects"
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns=if(maxWidth<270.dp*LocalDensity.current.fontScale)2 else 4
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            tools.chunked(columns).forEach { row->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(if(journal||objects)7.dp else 0.dp)) {
                    row.forEachIndexed { index,tool->
                        val frame=when(t.id){
                            "journal"->Modifier.rotate(if(index%2==0)-1.4f else 1.3f).background(Color(0xfffffaed)).drawBehind {
                                drawRect(t.line,style=Stroke(1.dp.toPx(),pathEffect=paperDash()))
                                drawRect(if(index%2==0)Color(0x9fb2c6ae) else Color(0xbbe1be91),
                                    Offset(size.width/2-13.dp.toPx(),-3.dp.toPx()),androidx.compose.ui.geometry.Size(26.dp.toPx(),7.dp.toPx()))
                            }
                            "objects"->Modifier.drawBehind {
                                drawRoundRect(Color(0xffdac6a6),Offset(0f,2.dp.toPx()),size,CornerRadius(14.dp.toPx()))
                            }.background(t.surface,RoundedCornerShape(14.dp)).border(1.dp,Color(0xffebdcc1),RoundedCornerShape(14.dp))
                            else->Modifier.drawBehind {
                                if(index!=0)drawLine(t.line,Offset(0f,6.dp.toPx()),Offset(0f,size.height-10.dp.toPx()),1.dp.toPx())
                                drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
                            }
                        }
                        Column(Modifier.weight(1f).fillMaxHeight().testTag("life-"+tool.id).then(frame)
                            .clickable(role=Role.Button,onClick=tool.open).padding(vertical=10.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterVertically)){
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
                                val backdrop=when(tool.id){
                                    "friends"->Color(0xffe2ead2)
                                    "library"->Color(0xffffe2bd)
                                    "world"->Color(0xffdaebee)
                                    else->Color(0xffede0ce)
                                }
                                val icon=if(objects)Modifier.size(30.dp).background(backdrop,RoundedCornerShape(10.dp)).padding(5.dp)
                                    else Modifier.size(21.dp)
                                YIcon(tool.icon,icon,if(journal)t.warm else t.accent)
                                if(tool.id=="friends"&&friendCount>0)YText(friendCount.toString(),12,number=true,color=t.accent)
                            }
                            YText(tool.name,if(journal)14 else 13,lineHeightMultiplier=1.3f,textAlign=TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

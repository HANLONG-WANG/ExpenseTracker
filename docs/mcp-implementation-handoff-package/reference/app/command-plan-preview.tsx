import {displayMinor} from '../lib/currencies';

type Step = {id:string; command:string; command_version:number; depends_on?:string[]; input:Record<string,unknown>};
const labels:Record<string,[string,string]>={
  "booking.attach":["补充已有订单凭证","既存の予約に証明書を追加"],
  "trip.create":["新建旅行","旅を作成"], "trip.setEnabled":["旅行启停","旅のオン・オフ"], "trip.reschedule":["改期","日程変更"],
  "trip.settings":["旅行设置","旅の設定"], "member.save":["匿名同行人","匿名の同行者"], "visit.set":["登记到访","訪問を記録"],
  "place.save":["收藏地点","場所を保存"], "tripDay.save":["编辑日期安排","日程を編集"], "node.save":["编辑站点","予定を編集"],
  "node.move":["移动站点","予定を移動"], "node.unplace":["移回待安排","未定に戻す"], "day.exchange":["交换两日","日程の入れ替え"],
  "route.save":["路线候选","経路の候補"], "route.select":["采用班次","便を選択"], "booking.save":["预订候选","予約の候補"],
  "ticket.save":["保留票据","チケットを保存"], "tripCost.save":["预计费用","予定費用"], "checkItem.save":["添加待办","タスクを追加"],
  "checkItem.complete":["核对清单","リストを確認"], "reminder.save":["提醒规则","通知ルール"], "version.save":["保存版本","版を保存"],
  "version.restore":["恢复版本","版を復元"], "alternative.save":["另存方案","別プランを保存"], "alternative.apply":["切换方案","プランを切り替える"],
  "payment.link":["关联付款","支払いを関連付ける"], "payment.unlink":["解除付款关联","支払いの関連を解除"], "fund.link":["关联预留","確保額を関連付ける"],
  "refund.allocate":["分配退款","返金を分配"], "companion.save":["同行人自费","同行者の支出"],
  "book.monthlyPlan.save":["保存月度计划","月の計画を保存"],
  "entryDraft.reclassify":["更换草稿的分类","下書きのカテゴリを変更"],
  "statement.exportOriginal":["导出流水原件","元明細を書き出す"],
  "command.exportResult":["另存本方案结果","このプランの結果を保存"],
  "statement.confirmNoActivity":["确认这段时间没有交易","期間内の取引なしを確認"],
  "statement.componentLink":["核对明细对应哪期账单","明細と請求の対応を確認"],
  "statement.accept":["关联有差异的流水","差異のある明細を関連付け"],
  "statement.unlink":["解除流水关联","明細の関連を解除"],
  "statement.supplement":["从流水补记","明細から記録を補完"],
  "statement.confirmActual":["按流水确认实际金额","明細の実額で確定"],
  "receipt.items.save":["回填或编辑商品明细","商品明細を補完・編集"],
  "csvBatch.undo":["将导入批次移入回收站","取込バッチをごみ箱へ移動"],
  "book.select":["切换当前账本","現在の帳簿を切替"],
  "preferences.scanAutoCapture":["小票自动拍摄","レシートの自動撮影"],
  "preferences.scanAutoProcess":["小票自动裁剪","レシートの自動切り抜き"],
  "preferences.analysis":["分析模块与置顶","分析項目と固定表示"],
  "preferences.reminders":["提醒设置","通知設定"],
  "preferences.automaticRates":["自动汇率","自動レート取得"],
  "preferences.location":["定位开关","位置情報の切替"],
  "preferences.photoStorage":["照片保存方式","写真の保存方法"],
  "preferences.haptics":["触感反馈","触覚フィードバック"],
  "attachment.attachSource":["附上本任务源文件","このタスクの元ファイルを添付"],
  "entry.prepareDraft":["准备待补完的记账草稿","補完が必要な記録下書きを用意"],
  "backup.export":["选择位置导出备份","保存先を選んでバックアップ出力"],
  "local.restorePreference":["恢复原偏好","元の設定に戻す"],
  "financialRepaymentAllocation.resolve":["选择还款分配","返済充当を選択"],
  "financialBill.resolve":["选择计划账期","プランの請求を選択"],
  "financialRule.validate":["核验规则与实际账单","条件と確定請求を照合"],
  "financialRequest.confirm":["核对本期扣款信息","今回の引落情報を確認"],
  "financialManualPlan.save":["记录已知逐期计划","既知の各回予定を記録"],
  "financialBill.confirm":["核对平台账单","返済先の請求を確認"],
  "financialPool.save":["建立或重算循环还款计划","リボ・循環返済プランの作成・再計算"],
  "financialArrangement.record":["记录已办理安排","手続き済みの予定を記録"],
  "financialArrangement.reconcile":["核对当前还款安排","現在の返済予定を確認"],
  "financialPool.changePayment":["记录循环还款计划月付款变更","リボ・循環返済プランの月払い変更を記録"],
  "financialBatchRevolving.apply":["记录批量转为循环还款","一括リボ変更を記録"],
  "financialBatchRevolving.undo":["撤销这次批量转换记录","この一括変更の記録を取り消す"],
  "financialBorrowing.save":["记录借入与合同","借入と契約を記録"],
  "financialRepayment.save":["记录还款","返済を記録"],
  "financialRepayment.confirm":["确认还款算在哪期","返済の充当先を確定"],
  "financialContract.linkPlan":["关联合同与计划","契約とプランを関連付け"],
  "creditLimit.save":["设置额度与已用额度","利用枠と利用中の額を設定"],
  "creditLimitGroup.save":["保存共享额度组","共通利用枠を保存"],
  "creditLimitRecovery.confirm":["确认平台恢复额度","返済先の利用枠回復を確認"],
  "creditLimitRecovery.void":["作废额度恢复确认","利用枠回復の確認を無効化"],
  "creditLimitObservation.record":["记录平台可用额度","返済先の利用可能枠を記録"],
  "financialDraft.reclassify":["更换未完成草稿的分类","未完了の下書きのカテゴリを変更"],
  "budget.save":["设置或清空预算","予算の設定・解除"],
  "budget.saveBook":["账本与月预算","帳簿と月予算"],
  "activity.setMode":["活动模式开关","シーンモードの切替"],
  "activity.setCurrent":["设置当前活动","現在のシーンを設定"],
  "activity.save":["保存活动与分类预算","シーンとカテゴリ予算を保存"],
  "activity.end":["结束活动","シーンを終了"],
  "activity.lifecycle":["活动回收与恢复","シーンの削除・復元"],
  "activityReserve.save":["保存活动预留","シーンの確保を保存"],
  "activityReserve.release":["释放预留","確保を解放"],
  "activityParticipant.add":["添加活动参与人","シーンの参加者を追加"],
  "activityParticipant.remove":["移出活动参与人","シーンの参加者を外す"],
  "activityTreat.save":["记录他人请客","友達のごちそうを記録"],
  "activityTreat.lifecycle":["请客记录回收与恢复","ごちそう記録の削除・復元"],
  "recurrence.save":["保存固定支出","固定費を保存"],
  "recurrence.setActive":["固定支出启停","固定費の有効・停止"],
  "occurrence.resolve":["选择固定支出期次","固定費の予定を選択"],
  "occurrence.update":["调整固定支出期次的分类","固定費の予定のカテゴリ変更"],
  "occurrence.lifecycle":["取消或恢复固定支出期次","固定費の予定の取消・復元"],
  "occurrence.link":["关联已有支付记录","既存の支払記録に関連付け"],
  "occurrence.unlink":["解除支付记录关联","支払記録の関連を解除"],
  "occurrence.pay":["记录固定支出付款","固定費を記録"],
  "expectedIncome.save":["保存预计收入","収入予定を保存"],
  "expectedIncome.cancel":["取消预计收入","収入予定を取消"],
  "expectedIncome.arrive":["确认收入到账","入金を確認"],
  "account.save":["账户与期初信息","口座と期首情報"],
  "financialRule.addVersion":["更新计算规则","計算条件を更新"],
  "financialPrediction.save":["建立或重算还款计划","返済プランの作成・再計算"],
  "local.entry.restoreCategory":["恢复原分类","元のカテゴリに戻す"],
  "entry.update":["批量编辑记录","記録をまとめて編集"],
  "entry.create":["新建记录","記録を作成"],
  "entry.confirmActual":["确认实际金额","実額を確定"],
  "entry.lifecycle":["记录回收站","記録のごみ箱"],
  "local.restoreExecution":["恢复原值并移除新建对象","元の値に戻し、新規作成した対象を削除"],
  "local.account.deleteUnused":["撤销新建的未使用账户","未使用口座の作成を取消"],
  "book.create":["新建账本","帳簿を作成"],
  "book.update":["账本设置","帳簿の設定"],
  "book.completeSetup":["完成账本设置","帳簿の設定を完了"],
  "book.lifecycle":["账本状态","帳簿の状態"],
  "account.setActive":["账户启停","口座の有効・停止"],
  "category.save":["保存分类","カテゴリを保存"],
  "category.setFavorite":["分类收藏","カテゴリのお気に入り"],
  "category.lifecycle":["分类归档","カテゴリのアーカイブ"],
  "category.reparent":["分类层级","カテゴリの階層"],
  "merchant.save":["保存商户","お店を保存"],
  "merchantLocation.save":["保存地点","場所を保存"],
  "merchant.setActive":["商户启停","お店の有効・停止"],
  "friend.save":["保存朋友","友達を保存"],
  "friend.setActive":["朋友启停","友達の有効・停止"],
  "template.save":["保存模板","テンプレートを保存"],
  "template.move":["模板排序","テンプレートの並べ替え"],
  "template.createEntry":["新建记录","記録を作成"],
};

function fields(value:unknown,path:string,rows:[string,string][],refs:string[]) {
  if(value!==null && typeof value==='object') {
    if('ref' in value && 'output' in value) {
      const ref=String(value.ref)+'.'+String(value.output);
      refs.push(ref);
      rows.push([path,'↳ '+ref]);
      return;
    }
    const entries=Object.entries(value);
    if(entries.length) {
      entries.forEach(([k,v])=>fields(v,path?path+'.'+k:k,rows,refs));
      return;
    }
  }
  rows.push([path,typeof value==='string'?value:JSON.stringify(value)]);
}

function RepaymentPreview({input,ja}:{input:Step["input"];ja:boolean}) {
  const allocations=Array.isArray(input.allocations)?input.allocations.filter(row=>row&&typeof row==="object"):[];
  const ref=(value:unknown)=>typeof value==="string"?value:JSON.stringify(value);
  const parts=["principalMinor","interestMinor","feeMinor"];
  const subtotal=allocations.length&&allocations.every(row=>parts.every(k=>Number.isSafeInteger(row[k])))?
    allocations.reduce((n,row)=>n+parts.reduce((sum,k)=>sum+BigInt(row[k]),BigInt(0)),BigInt(0)):null;
  const labels=[
    ["paid",ja?"実出金額":"实际扣款"],["received",ja?"受取額":"平台实收"],
    ["principal",ja?"元金":"本金"],["interest",ja?"利息":"利息"],
    ["fee",ja?"返済先手数料":"平台费用"],["sourceFee",ja?"出金側手数料":"付款端费用"]
  ];
  const amount=(v:unknown)=>{
    if(!v||typeof v!=="object"||!("currency" in v)||!("minor" in v))return null;
    return displayMinor(String(v.currency),v.minor);
  };
  return <>
    <p>{String(input.date)} · {ja?"充当先":"分配目标"} {allocations.length}</p>
    <p>{ref(input.sourceAccountId)} → {ref(input.debtAccountId)}</p>
    <ul>{labels.map(([key,label])=>amount(input[key])&&<li key={key}>{label}　{amount(input[key])}</li>)}</ul>
    {subtotal!==null&&<p><strong>{ja?"充当合計":"分配合计"}　{String(subtotal)}</strong> {ja?"（債務通貨の最小単位）":"（债务币种最小单位）"}</p>}
    {!!allocations.length&&<details>
      <summary>{ja?"各回の内訳（債務通貨の最小単位）":"逐期分配（债务币种最小单位）"}</summary>
      <ol>{allocations.map((row,i)=><li key={i}>
        {ref(row.billId??row.contractId)}<br/>
        {labels.slice(2,5).map(([key,label])=>label+" "+(row[key+"Minor"]??"—")).join(" · ")}
        {row.finalBillFeeMinor!=null&&<strong style={{display:"block"}}>{ja?"完済時の利息・手数料累計":"结清累计息费"} {row.finalBillFeeMinor}</strong>}
      </li>)}</ol>
    </details>}
    <small>{ja?"自動計算額と返済後の残高は端末で確認してください。":"自动合计与清偿后的余额请在手机上核对。"}</small>
  </>;
}

export function CommandPlanPreview({steps,language,raw,declarations=[]}:{steps:Step[];language:string;raw:string;declarations?:{stepId:string;accountName:string;previousTo?:string}[]}) {
  const ja=language.startsWith('ja');
  return <div>{steps.map((step,index)=>{
    const rows:[string,string][]=[];
    const refs:string[]=Array.isArray(step.depends_on)?step.depends_on.filter(id=>typeof id==='string'):[];
    fields(step.input,'',rows,refs);
    const target=rows.filter(([path])=>/(^|\.)(targets?|ids?|account(Id)?|groupId|eventId|billId|planId|name)(\.|$)/i.test(path));
    const declaration=declarations.find(d=>d.stepId===step.id);
    return <section className="preview-section" key={step.id} style={{overflowWrap:'anywhere'}}>
      <h3>{index+1}. {labels[step.command]?.[ja?1:0]??step.command}</h3>
      <small>{step.id} · {step.command} v{step.command_version}</small>
      {step.command.startsWith('financialRepayment.')?<RepaymentPreview input={step.input} ja={ja}/>:step.command==='statement.confirmNoActivity'?<>
        <p><strong>{declaration?.accountName??String(step.input.account)}</strong><br/>{String(step.input.from)} — {String(step.input.to)}</p>
        {declaration?.previousTo?<p>{ja?'置き換える確認期間':'将替换的声明区间'}<br/>{String(step.input.from)} — {declaration.previousTo}</p>:
         <p>{ja?'同じ開始日の確認があれば端末で置き換える期間を確認します。':'如有同起日声明，手机将核对被替换区间。'}</p>}
      </>:<>
      <p><strong>{ja?'対象':'目标'}</strong>　{target.length?target.map(([k,v])=>k+' = '+v).join(' · '):ja?'入力を参照':'见输入'}</p>
      <p><strong>{ja?'入力の概要':'输入摘要'}</strong></p>
      <ul>{rows.slice(0,8).map(([k,v])=><li key={k}>{k} = {v}</li>)}</ul>
      {rows.length>8&&<small>{ja?'残りの項目は原文を参照':'其余字段见完整原文'}</small>}
      </>}
      {!!refs.length&&<p>{ja?'前の手順の参照':'前步引用'}　{Array.from(new Set(refs)).join(' · ')}</p>}
    </section>;
  })}<details><summary>{ja?'原文をすべて表示':'查看完整原文'}</summary><pre className="json-preview">{raw}</pre></details></div>;
}

export function isCommandPlan(data:any):boolean {
  return data?.format==='yohaku.command-plan' && Array.isArray(data.steps) &&
    data.steps.every((s:any)=>s && typeof s.id==='string' && typeof s.command==='string' &&
      typeof s.command_version==='number' && s.input && typeof s.input==='object' && !Array.isArray(s.input));
}

export function TravelResultPreview({data,raw,language}:{data:any;raw:string;language:string}){
 return <section className="preview-section" style={{overflowWrap:'anywhere'}}>
  <h3>{data.mode} · {language.startsWith("ja")?"入力":"输入"} v{data.inputRevision}</h3><p>{data.summary}</p>
  {[...data.issues,...data.questions].map((q:string,i:number)=><p key={i}>{q}</p>)}
  {data.objects.map((o:any,i:number)=><p key={i}>{o.uid} · {o.fieldPath} · {o.reason}</p>)}
  {data.evidence.map((e:any)=><p key={e.evidenceId}>{e.origin} · {e.locator} · {e.quote}</p>)}
  {data.artifacts.map((a:any)=><p key={a.artifactId}>{a.name} · {a.bytes} B · {a.parts.length} {language.startsWith("ja")?"分割":"片"}<br/>{a.sha256}</p>)}
  {data.plan?.steps?.length>0&&<CommandPlanPreview steps={data.plan.steps} language={language} raw={raw}/>}
 </section>
}

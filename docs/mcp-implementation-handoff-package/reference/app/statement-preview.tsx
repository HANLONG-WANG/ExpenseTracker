type Amount = {currency:string; amount:string};
type Endpoint = {date:string; balance:Amount};
type Location = {file_id:string;page?:number;line?:number};
type Component = {
 locations?:Location[];
 kind:string; amount?:Amount; original_period?:string; original_date?:string; source_ref?:string; row_id?:string;
 payment?:{installment_number?:number; installment_count?:number};
};
type Row = {row_id:string; date:string; direction:string; summary:string; settlement:Amount; balance_after?:Amount};
type Statement = {
 source:string; from:string; to:string; account_currency:string; date_basis:string; complete:boolean; issues:string[]; rows:Row[];
 opening_balance?:Endpoint; closing_balance?:Endpoint;
 statement_info?:{scope?:string; status?:string; original_period?:string; period_from?:string; period_to?:string; closing_date?:string; payment_date?:string;
  amount_basis?:string; amount_as_of?:string; total?:Amount; principal?:Amount; fees?:Amount; components_complete?:boolean; components?:Component[]};
};

export function StatementPreview({data,language='zh'}:{data:Statement;language?:string}) {
 const word=(zh:string,ja:string)=>language.startsWith('ja')?ja:zh;
 const info=data.statement_info;
 const format=(value?:Amount)=>value?`${value.currency} ${value.amount}`:'—';
 const coverage=(value?:boolean)=>value===true?word('完整','全件あり'):value===false?word('不完整','一部のみ'):word('未提供','記載なし');
 const kinds:Record<string,string>={
  purchase:word('消费','利用'),installment:word('分期','分割'),revolving:word('循环','リボ'),interest:word('利息','利息'),
  fee:word('费用','手数料'),carryover:word('往期结转','前期繰越'),credit:word('抵减','差引'),other:word('其他','その他')
 };
 const scope=info?.scope==='whole_period'?word('整期账单','請求期間全体'):info?.scope==='single_installment'?word('单个期次','個別の支払回'):word('账单范围未说明','請求範囲の記載なし');
 const status=info?.status==='confirmed'?word('确定','確定'):info?.status==='provisional'?word('暂定','暫定'):info?.status==='unspecified'?word('原件未说明','原本に記載なし'):word('未提供状态','状態の情報なし');
 const endpoints:[string,Endpoint|undefined][]=[
  [word('期初余额','期首残高'),data.opening_balance],[word('期末余额','期末残高'),data.closing_balance]
 ];
 const explicitZero=data.complete&&data.issues.length===0&&data.rows.length===0;
 const hasBalance=data.rows.some(r=>r.balance_after);
 const byRow=new Map(data.rows.map(r=>[r.row_id,r]));
 return <div>
  {info&&<section className="preview-section">
   <h3>{scope} {info.original_period} <span className="muted">· {status}</span></h3>
   {(info.period_from||info.period_to)&&<p className="muted">{word('账期','請求期間')} · {info.period_from??'…'} — {info.period_to??'…'}</p>}
   <p>{word('合计','合計')} <strong>{format(info.total)}</strong>
    {info.payment_date&&<> · {word('扣款日','引落日')} {info.payment_date}</>}</p>
   {(info.amount_basis||info.amount_as_of)&&<p>{info.amount_basis==='gross'?word('抵付前应付','充当前の請求額'):info.amount_basis==='remaining'?word('已抵付后的余额','充当後の残額'):word('口径待核','基準を要確認')} · {info.amount_as_of??'—'}</p>}
   {(info.principal||info.fees||info.closing_date)&&<p className="muted">
    {[info.principal&&word('本金','元金')+' '+format(info.principal),info.fees&&word('息费','利息・手数料')+' '+format(info.fees),
      info.closing_date&&word('结账日','締日')+' '+info.closing_date].filter(Boolean).join(' · ')}
   </p>}
   <p>{word('本期应付组成','当期請求の内訳')} · {coverage(info.components_complete)}</p>
   {!!info.components?.length&&<div className="preview-table"><table><thead><tr>
    <th>{word('组成','内訳')}</th><th>{word('来源','出典')}</th><th>{word('当期份额','当期分')}</th>
   </tr></thead><tbody>{info.components.map((c,i)=><tr key={i}>
    <td>{kinds[c.kind]} {c.payment?.installment_number&&<small>{c.payment.installment_number} / {c.payment.installment_count??'?'}</small>}</td>
    <td>{[c.original_date??c.original_period,c.source_ref??byRow.get(c.row_id??'')?.summary,
     ...((c.locations??[]).map(loc=>[loc.page&&word('第'+loc.page+'页',loc.page+'頁'),loc.line&&word('第'+loc.line+'行',loc.line+'行')].filter(Boolean).join(' ')||loc.file_id))].filter(Boolean).join(' · ')||'—'}</td>
    <td>{format(c.amount)}</td></tr>)}</tbody></table></div>}
  </section>}
  <section className="preview-section"><h3>{word('区间交易','期間内の取引')} · {coverage(data.complete)}</h3>
   <p>{explicitZero?word('原件列示 0 笔','原本の記載は 0 件'):word('笔数','件数')+' · '+data.rows.length}</p>
   <p className="muted">{word('原件实际范围','原本の対象期間')} · {data.from} — {data.to} · {data.account_currency} · {data.date_basis==='posted_date'?word('入账日','記帳日'):word('发生日','利用日')}</p>
   <p className="muted">{word('原件','原本')} · {data.source}</p>
   {endpoints.map(([label,b])=>b&&<p key={label}>{label} · {b.date} · <strong>{format(b.balance)}</strong></p>)}
   {data.rows.length>0&&<div className="preview-table"><table><thead><tr><th>{word('日期','日付')}</th><th>{word('摘要','摘要')}</th>
    <th>{word('方向','入出金')}</th><th>{word('入账金额','記帳額')}</th>{hasBalance&&<th>{word('行后余额','取引後残高')}</th>}
   </tr></thead><tbody>{data.rows.map(r=><tr key={r.row_id}><td>{r.date}</td><td>{r.summary}</td>
    <td>{r.direction==='in'?word('流入','入金'):word('流出','出金')}</td><td>{r.settlement.amount}</td>
    {hasBalance&&<td>{r.balance_after?.amount??'—'}</td>}</tr>)}</tbody></table></div>}
   {data.issues.map((issue,i)=><p className="warning-text" key={i}>{issue}</p>)}
  </section>
 </div>;
}

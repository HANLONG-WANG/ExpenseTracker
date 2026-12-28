export const currencies = ['JPY','CNY','USD','THB','SGD','IDR','MYR','PHP','VND'];
const legacy = ['JPY','CNY','USD'];

export function taskCurrencies(context:any):string[] {
 const declared=context?.currencies;
 if(declared===undefined)return legacy;
 return Array.isArray(declared)?currencies.filter(code=>declared.includes(code)):[];
}

export function currencyRules(context:any):string {
 return '本任务只支持 '+taskCurrencies(context).join('/')+'。JPY、VND 为整数，其余币种保留两位小数。命令中的 minor 为整数最小单位。资料包含无法表达的币种时请请求补充，不换算或省略。';
}

export function currencyErrors(data:any,context:any,path='$'):string[] {
 const allowed=taskCurrencies(context);
 const errors:string[]=[];
 function visit(value:any,at:string) {
  if(!value||typeof value!=='object')return;
  for(const [key,field] of Object.entries(value)){
   const item=Array.isArray(value)?at+'['+key+']':at+'.'+key;
   if(/^(currency|account_currency|[a-zA-Z]+Currency)$/.test(key)&&typeof field==='string'&&!allowed.includes(field))
    errors.push(item+'：本次任务不支持币种 '+field);
   else visit(field,item);
  }
 }
 visit(data,path);
 return errors;
}

// Only constrain the full currency enums. The conditional scale rules stay intact.
export function currencySchema<T>(schema:T,context:any):T {
 const allowed=taskCurrencies(context);
 const result=structuredClone(schema);
 function visit(value:any) {
  if(!value||typeof value!=='object')return;
  if(Array.isArray(value.enum)&&value.enum.includes('JPY')&&value.enum.includes('USD'))value.enum=allowed;
  else Object.values(value).forEach(visit);
 }
 visit(result);
 return result;
}

export function wholeUnits(currency:string) {
 return currency==='JPY'||currency==='VND';
}

export function displayMinor(currency:string,minor:unknown) {
 if(!currencies.includes(currency)||!Number.isSafeInteger(minor))return null;
 const value=String(minor);
 if(wholeUnits(currency))return currency+' '+value;
 const digits=value.replace(/^-/,'').padStart(3,'0');
 return currency+' '+(value.startsWith('-')?'-':'')+digits.slice(0,-2)+'.'+digits.slice(-2);
}

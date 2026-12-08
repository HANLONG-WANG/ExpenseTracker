// Static review of the actual result component, using the website's React and esbuild dependencies.
const fs = require('node:fs');
const path = require('node:path');
const React = require('react');
const {renderToStaticMarkup} = require('react-dom/server');
const {buildSync} = require('esbuild');
const source = path.join(__dirname, 'reference/app/statement-preview.tsx');
const compiled = buildSync({entryPoints:[source], jsx:'automatic', format:'cjs', write:false}).outputFiles[0].text;
const component = {exports:{}};
new Function('require','module','exports',compiled)(require,component,component.exports);
const cases = process.argv.slice(2);
const pages = (cases.length ? cases : ['statement.period','statement.partial','statement.zero']).map(name=>{
 const data=JSON.parse(fs.readFileSync(path.join(__dirname,'fixtures',name+'.json'),'utf8'));
 return renderToStaticMarkup(React.createElement(component.exports.StatementPreview,{data,language:'zh'}));
});
process.stdout.write(`<!doctype html><html lang="zh"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>流水结果预览</title><style>
*{box-sizing:border-box}body{font:16px/1.5 system-ui,sans-serif;color:#242c29;background:#f2f3ef;margin:0;padding:16px}
main{max-width:46rem;margin:0 auto 1rem;background:white;padding:1.5rem;border:1px solid #d5dcd6}
h3{font-size:1.1rem;margin:.25rem 0}.preview-section+.preview-section{margin-top:1.5rem}
p{margin:.45rem 0}.muted,small{color:#53645b}.warning-text{color:#875223}
.preview-table{overflow-x:auto}table{width:100%;border-collapse:collapse;text-align:left}th,td{padding:.4rem;border-bottom:1px solid #dde3dd}
</style>${pages.map(p=>'<main>'+p+'</main>').join('')}</html>`);

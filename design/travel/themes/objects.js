(() => {
  'use strict';
  const { S, act, icon, esc, t, back, go, close } = T;
  const scenes = new Set(['cover','canal','cake','hotel','train','plane','bag','stamp','empty','city']);
  // Miniature brass compass, ring-bound itinerary, folded map and wallet.
  const enamel = {
    overview: `<circle cx="12" cy="12" r="9.5" fill="#ffedbd"/><circle cx="12" cy="12" r="7.5" fill="#fff9e7" stroke="#cb9d69" stroke-width="1"/>
      <path d="M7 17L10 10 17 7 14 14Z" fill="#71998e" stroke="none"/><path d="M10 10L17 7 14 14Z" fill="#bf5436" stroke="none"/>
      <circle cx="12" cy="12" r="1" fill="#694332" stroke="none"/>`,
    plan: `<path d="M5 4H18Q21 4 21 7V19Q21 22 18 22H5Z" fill="#e0ab6c"/>
      <rect x="4" y="3" width="15" height="17" rx="2" fill="#fffae5"/>
      <path d="M7 2V5M11.5 2V5M16 2V5M8 15H15"/>
      <path d="M8 10H13" stroke="#c4663e" stroke-width="2.4"/>`,
    map: `<path d="M2 6L9 3 15 6 22 3V18L15 21 9 18 2 21Z" fill="#fef0c9"/>
      <path d="M9 4L15 7V20L9 17Z" fill="#a9c8b7" stroke="none"/><path d="M3 15L9 10 15 14 21 10" stroke="#6e999a"/>
      <circle cx="14.5" cy="8" r="3" fill="#dd7850" stroke="#fff8da" stroke-width="1"/>`,
    money: `<path d="M3 8V5L17 2V8Z" fill="#9cba8a"/><rect x="2.5" y="6" width="18" height="15" rx="3" fill="#e7a466"/>
      <path d="M6 9H17M6 18H17" stroke="#fff2c0" stroke-dasharray="1 2" stroke-width="1"/>
      <rect x="13" y="10" width="9" height="7" rx="2.5" fill="#fff0cf"/><circle cx="16" cy="13.5" r=".7" fill="currentColor"/>`
  };
  function keyIcon(item) {
    if (!enamel[item.id]) return icon(item.icon,item.id==='plus'?26:19);
    return `<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.55" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${enamel[item.id]}</svg>`;
  }
  const objects = {
    art(key) {
      const scene = scenes.has(key) ? key : 'city';
      return `<img class="ob-model ob-${scene}" src="assets/objects/${scene}.svg" width="100%" height="100%" alt="" draggable="false">`;
    },
    header(view) {
      const global = ['life','home'].includes(S.page);
      const root = ['overview','plan','map','money'].includes(S.page);
      const left = global ? '<i class="ob-brand" aria-hidden="true"></i>' : tool('back',t('返回','戻る'),back);
      const right = view.actions || (root ? tool('more',t('更多操作','その他の操作'),()=>go('menu')) : '');
      return `<div class="ob-head">${left}<h1>${esc(view.title)}</h1>${right ? `<div class="ob-tools">${right}</div>` : ''}</div>`;
    },
    nav(tab) {
      return `<div class="ob-tray">${T.navItems(tab).map(item =>
        `<button type="button" class="ob-key${item.id==='plus'?' ob-plus':''}" ${act(item.fn)} ${item.active?'aria-current="page"':''}>
          <span>${keyIcon(item)}</span>${esc(item.label)}
        </button>`).join('')}</div>`;
    },
    section(title,html,actionHtml='') {
      return `<section class="section ob-section">${title||actionHtml?
        `<div class="heading"><h2>${esc(title)}</h2>${actionHtml}</div>`:''}${html}</section>`;
    },
    card(html,extraClass='') {
      return `<div class="card ob-pocket ${esc(extraClass)}">${html}</div>`;
    },
    row(label,value='',fn=null,glyph='',note='') {
      const tag = fn?'button':'div';
      const picked = value==='✓';
      return `<${tag} class="row ob-row${picked?' ob-picked':''}" ${fn?'type="button" '+act(fn):''}>
        ${glyph?`<span class="ob-badge" data-symbol="${esc(glyph)}">${icon(glyph,18)}</span>`:''}
        <span class="grow">${esc(label)}${note?`<small class="muted">${esc(note)}</small>`:''}</span>
        ${picked?`<span class="ob-tick" role="img" aria-label="${t('已选','選択中')}">${icon('check',16)}</span>`:
          (value!==''?`<span class="core-value">${esc(value)}</span>`:'') + (fn?icon('right',15):'')}
      </${tag}>`;
    },
    chip(label,selected,fn) {
      return `<button type="button" class="chip${selected?' selected':''}" aria-pressed="${!!selected}" ${act(fn)}>${selected?icon('check',14):''}${esc(label)}</button>`;
    },
    field(label,name,value='',type='text',placeholder='') {
      return `<label class="field ob-field" for="${esc(name)}"><span>${esc(label)}</span>
        <input type="${esc(type)}" id="${esc(name)}" name="${esc(name)}" value="${esc(value)}" placeholder="${esc(placeholder)}"></label>`;
    },
    sheet(title,bodyHtml,footHtml='') {
      return `<div class="sheet ob-drawer">
        <div class="core-sheet-head"><span class="ob-caution" aria-hidden="true">${icon('alert',22)}</span><h2>${esc(title)}</h2>
          ${tool('close',t('关闭','閉じる'),close)}</div>
        <div class="core-sheet-body">${bodyHtml}</div>
        ${footHtml?`<div class="core-sheet-foot">${footHtml}</div>`:''}
      </div>`;
    }
  };
  function tool(glyph,label,fn) {
    return `<button type="button" class="ob-tool" ${act(fn)} aria-label="${esc(label)}"><span>${icon(glyph,21)}</span></button>`;
  }
  T.themes.objects = objects;
})();

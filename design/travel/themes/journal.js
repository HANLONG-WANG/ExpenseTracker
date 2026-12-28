(() => {
  'use strict';
  const { S, t, esc, act, icon, go, back, close, navItems } = T;
  const pictures = ['cover', 'canal', 'cake', 'hotel', 'train', 'plane', 'bag', 'stamp', 'empty', 'city'];

  // Separate SVG documents let several copies of a postcard share the same paint filters.
  function art(name) {
    const id = pictures.includes(name) ? name : 'city';
    return `<img src="assets/journal/${id}.svg" class="jr-art jr-${id}" draggable="false" alt="" aria-hidden="true" style="width:100%;height:100%">`;
  }

  function pen(path, size = 24) {
    return `<svg aria-hidden="true" width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="${path}"/></svg>`;
  }
  const sketches = {
    back: 'M10 4.7 3 12l7.4 6.5M3.5 12Q14 11.4 21 12.2',
    more: 'M4.6 11q-1.6 0-1.6 1.4t1.6 1.1Q6 13.3 6 12t-1.4-1m7.2-.5q-1.4 0-1.3 1.5t1.5 1.2q1.6 0 1.4-1.5t-1.6-1.2m7.5-.3q-1.4 0-1.3 1.6t1.5 1.1q1.6 0 1.4-1.3t-1.6-1.4',
    close: 'M5.7 5.2Q12 12.5 19 18.5M18.4 5 5 19.2',
    overview: 'M2 5.7q4-2.3 10 .4 4.6-3.1 10-1l-.6 14q-5.4-2-9.6.6-5-2.4-9.3-.4ZM12 6.4l-.2 13M5.6 9.4l3 .5m-3 3 2.2.3m6.8 1.6 2-3.7 2 2.3',
    plan: 'M7 7.2a2.4 2.4 0 1 1-4.8 0 2.4 2.4 0 0 1 4.8 0Zm.3-.1 7.3-.4c4-.4 4.5 5.1.2 5.1l-7 .4c-4.7.2-4.3 5.8-.3 5.8l13.4-.5m-3.7-3.2 4.4 3.1-4.1 3.5',
    map: 'M2 5.8 8.5 3 15 5.5l6.4-2.3.5 15.2-6.6 2.4-6.7-2.5-6 2.7ZM8.4 3l.2 15.1m6.7-10.8v13m-10-7.1 1-1m4.7-.9 1.8 1.2m5.1-1.8L19 9',
    money: 'M19.5 7.1 4 7.5Q2 7 4 5.8L17.4 3l.4 3M3 7l.6 12.5 16.5.2.2-11.5M21 11l-5.7.3q-3.8 2.8.1 5l5.8-.2ZM16.2 13.7h.3',
    plus: 'M3.6 12.7q10-.7 16.8-1M11.8 3.8l.6 16.8'
  };
  function tool(key, label, callback) {
    return `<button type="button" class="jr-tool jr-${key}" aria-label="${esc(label)}" ${act(callback)}>${pen(sketches[key])}</button>`;
  }
  function header(view) {
    const global = S.page === 'home' || S.page === 'life';
    const root = ['overview', 'plan', 'map', 'money'].includes(S.page);
    const actions = view.actions || (root ? tool('more', t('更多操作', 'その他の操作'), () => go('menu')) : '');
    return `<div class="jr-head${global ? ' jr-global' : ''}">
      ${global ? '' : tool('back', t('返回', '戻る'), back)}
      <h1 title="${esc(view.title)}"><span>${esc(view.title)}</span></h1>
      ${actions ? `<div class="jr-tools">${actions}</div>` : ''}
    </div>`;
  }

  function nav(tab) {
    return `<div class="jr-tabs">${navItems(tab).map(item =>
      `<button type="button" class="jr-tab${item.id === 'plus' ? ' jr-plus' : ''}" ${item.active ? 'aria-current="page"' : ''} ${act(item.fn)}>
        <span>${sketches[item.id] ? pen(sketches[item.id], item.id === 'plus' ? 27 : 21) : icon(item.icon, 21)}</span>
        ${esc(item.label)}
      </button>`
    ).join('')}</div>`;
  }

  // Keep each figure together, while leaving the surrounding text free to wrap.
  function rowText(value) {
    return esc(value).replace(/[+−-]?[¥￥][\d,]+(?:\.\d+)?|(?:\d{4}-)?\d{1,2}[-/:]\d{2}/g,
      '<span class="jr-figure">$&</span>');
  }
  function row(label, value = '', fn = null, iconName = '', note = '') {
    const tag = fn ? 'button' : 'div';
    return `<${tag} class="row jr-line" ${fn ? 'type="button" ' + act(fn) : ''}>
      ${iconName ? `<span class="jr-sticker" aria-hidden="true">${icon(iconName, 19)}</span>` : ''}
      <span class="grow">${rowText(label)}${note ? `<small class="muted">${rowText(note)}</small>` : ''}</span>
      ${value !== '' ? `<span class="core-value">${rowText(value)}</span>` : ''}
      ${fn ? pen('M8 4.5 16 12l-8.5 7.6', 15) : ''}
    </${tag}>`;
  }
  function section(title, html, actionHtml = '') {
    return `<section class="section jr-section"><div class="heading"><h2><span>${esc(title)}</span></h2>${actionHtml}</div>${html}</section>`;
  }
  function card(html, extraClass = '') {
    return `<div class="card jr-slip ${esc(extraClass)}">${html}</div>`;
  }
  function chip(label, selected, fn) {
    return `<button type="button" class="chip jr-choice${selected ? ' selected' : ''}" aria-pressed="${!!selected}" ${act(fn)}>
      <span>${esc(label)}</span></button>`;
  }
  function field(label, name, value = '', type = 'text', placeholder = '') {
    return `<label class="field jr-field" for="${esc(name)}"><span>${esc(label)}</span>
      <input type="${esc(type)}" id="${esc(name)}" name="${esc(name)}" value="${esc(value)}" placeholder="${esc(placeholder)}"></label>`;
  }
  function sheet(title, bodyHtml, footHtml = '') {
    return `<div class="sheet jr-sheet">
      <div class="core-sheet-head jr-sheet-title"><h2>${esc(title)}</h2>${tool('close', t('关闭', '閉じる'), close)}</div>
      <div class="core-sheet-body">${bodyHtml}</div>
      ${footHtml ? `<div class="core-sheet-foot">${footHtml}</div>` : ''}
    </div>`;
  }
  T.themes.journal = { art, header, nav, row, section, card, chip, field, sheet, btn: T.base.btn };
})();

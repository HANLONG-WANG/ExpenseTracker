(() => {
  'use strict';
  const { S, t, esc, icon, act, back, go, close, navItems } = T;

  const photos = ['cover', 'canal', 'cake', 'hotel', 'city', 'train', 'plane'];
  const drawings = ['bag', 'empty', 'stamp'];
  function art(name) {
    const key = photos.includes(name) || drawings.includes(name) ? name : 'city';
    const ext = drawings.includes(key) ? 'svg' : 'webp';
    return `<img class="mg-art mg-${key}" src="assets/magazine/${key}.${ext}" alt="" draggable="false" width="100%" height="100%">`;
  }

  function control(glyph, label, fn) {
    return `<button type="button" class="mg-control mg-${glyph}" aria-label="${esc(label)}" ${act(fn)}>${icon(glyph, 21)}</button>`;
  }
  function header(view) {
    const global = ['home', 'life'].includes(S.page);
    const root = ['overview', 'plan', 'map', 'money'].includes(S.page);
    const left = global ? '' : control('back', t('返回', '戻る'), back);
    const right = view.actions || (root ? control('more', t('更多操作', 'その他の操作'), () => go('menu')) : '');
    return `<div class="mg-header${global ? ' mg-global' : ''}">
      ${left}<h1>${esc(view.title)}</h1>${right ? `<div class="mg-tools">${right}</div>` : ''}
    </div>`;
  }

  function nav(tab) {
    let folio = 0;
    return `<div class="mg-nav">${navItems(tab).map(item => {
      const add = item.id === 'plus';
      const mark = add ? icon(item.icon, 23) : String(++folio).padStart(2, '0');
      return `<button type="button" ${act(item.fn)} ${item.active ? 'aria-current="page"' : ''} class="${add ? 'mg-add' : 'mg-tab'}">
        <span aria-hidden="true">${mark}</span>${esc(item.label)}
      </button>`;
    }).join('')}</div>`;
  }

  function section(title, html, actionHtml = '') {
    return `<section class="section mg-section">
      <div class="heading"><h2><span aria-hidden="true" class="mg-folio"></span>${esc(title)}</h2>${actionHtml}</div>${html}
    </section>`;
  }
  const card = (html, extraClass = '') => `<div class="card mg-panel ${esc(extraClass)}">${html}</div>`;

  function row(label, value = '', fn = null, iconName = '', note = '') {
    const tag = fn ? 'button' : 'div';
    // Keep the numeric typeface for measurements and ranges as well as prices.
    const figure = /^[+−–-]?(?:[¥￥$€£]|[A-Z]{3} )?\d/.test(value);
    const compact = figure && String(value).length <= 12 && /^[0-9A-Z ¥￥$€£.,:/+−–-]+$/.test(value);
    return `<${tag} class="row mg-row" ${fn ? 'type="button" ' + act(fn) : ''}>
      ${iconName ? icon(iconName, 19) : ''}
      <span class="grow">${esc(label)}${note ? `<small class="muted">${esc(note)}</small>` : ''}</span>
      ${value !== '' ? `<span class="core-value${figure ? ' mg-figure' : ''}${compact ? ' mg-compact' : ''}">${esc(value)}</span>` : ''}
      ${fn ? icon('right', 15) : ''}
    </${tag}>`;
  }

  function btn(label, fn, cls = 'btn', iconName = '') {
    return `<button type="button" class="${esc(cls)} mg-btn" ${act(fn)}>${iconName ? icon(iconName, 17) : ''}<span>${esc(label)}</span></button>`;
  }
  function chip(label, selected, fn) {
    return `<button type="button" class="chip mg-chip${selected ? ' selected' : ''}" aria-pressed="${!!selected}" ${act(fn)}><span>${esc(label)}</span></button>`;
  }
  function field(label, name, value = '', type = 'text', placeholder = '') {
    const id = esc(name);
    return `<label class="field mg-field" for="${id}"><span>${esc(label)}</span>
      <input id="${id}" name="${id}" type="${esc(type)}" value="${esc(value)}" placeholder="${esc(placeholder)}"></label>`;
  }
  function sheet(title, bodyHtml, footHtml = '') {
    return `<div class="sheet mg-sheet">
      <div class="core-sheet-head between"><h2>${esc(title)}</h2>${control('close', t('关闭', '閉じる'), close)}</div>
      <div class="core-sheet-body">${bodyHtml}</div>
      ${footHtml ? `<div class="core-sheet-foot">${footHtml}</div>` : ''}
    </div>`;
  }

  T.themes.magazine = { art, header, nav, section, card, row, btn, chip, field, sheet };
})();

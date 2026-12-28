(() => {
  'use strict';
  const byId = id => document.getElementById(id);
  const phone = byId('phone'), head = byId('head'), screen = byId('screen');
  const foot = byId('foot'), nav = byId('nav'), veil = byId('veil'), tools = byId('tools');
  const pages = Object.create(null), themes = Object.create(null);
  const roots = ['overview', 'plan', 'map', 'money'];
  const query = new URLSearchParams(location.search);
  const options = {
    theme: ['magazine', 'journal', 'objects'],
    lang: ['zh', 'ja'],
    phase: ['before', 'during', 'after'],
    scenario: ['normal', 'empty', 'loading', 'offline', 'error', 'denied', 'quota']
  };
  function initial() {
    const places = Object.create(null);
    function place(id, zh, ja, icon, art, x, y, liked = true) {
      places[id] = {id, zh, ja, icon, art, x, y, liked};
    }
    place('hotel', '札幌格兰大酒店', '札幌グランドホテル', 'hotel', 'hotel', 88, 81);
    place('sapporo', '札幌站', '札幌駅', 'train', 'train', 80, 64, false);
    place('otaru', '小樽站', '小樽駅', 'train', 'train', 15, 49, false);
    place('canal', '小樽运河', '小樽運河', 'pin', 'canal', 39, 24);
    place('cake', 'LeTAO 小樽本店', '小樽洋菓子舗ルタオ 本店', 'food', 'cake', 56, 54);
    place('sushi', '小樽政寿司 本店', 'おたる政寿司 本店', 'food', 'city', 31, 68);
    place('lawson', '罗森 小樽色内店', 'ローソン 小樽色内店', 'shop', 'city', 29, 37, false);
    place('glass', '北一硝子三号馆', '北一硝子三号館', 'shop', 'city', 52, 38);
    place('music', '小樽八音盒堂', '小樽オルゴール堂', 'shop', 'city', 63, 69);
    place('airport', '新千岁机场', '新千歳空港', 'plane', 'plane', 90, 35, false);
    place('park', '大通公园', '大通公園', 'pin', 'city', 41, 59);
    place('tower', '札幌电视塔', 'さっぽろテレビ塔', 'pin', 'city', 59, 48);
    place('valley', '登别地狱谷', '登別地獄谷', 'pin', 'cover', 46, 31);
    place('onsen', '登别温泉', '登別温泉', 'hotel', 'hotel', 34, 61);
    place('bay', '金森红砖仓库', '金森赤レンガ倉庫', 'shop', 'canal', 59, 36);
    place('mountain', '函馆山', '函館山', 'pin', 'cover', 21, 73);
    place('market', '函馆早市', '函館朝市', 'food', 'city', 74, 52);

    function node(id, placeId, time, minutes, travel = 0, mode = 'walk', cost = 0, locked = false) {
      return {id: 'n-' + id, placeId, time, minutes, cost, locked, status: 'planned', mode, travel};
    }
    const days = {
      1: [node('arrive', 'airport', '13:00', 30), node('checkin', 'hotel', '14:30', 30, 60, 'train')],
      2: [node('park', 'park', '09:00', 60), node('tower', 'tower', '10:10', 40, 10)],
      3: [
        node('hotel', 'hotel', '08:30', 0),
        node('sapporo', 'sapporo', '08:52', 0, 8, 'walk', 800, true),
        node('otaru', 'otaru', '09:25', 0, 33, 'train', 0, true),
        node('canal', 'canal', '09:37', 60, 12),
        node('cake', 'cake', '10:43', 40, 6, 'walk', 2000),
        node('sushi', 'sushi', '12:00', 60, 5, 'walk', 0, true)
      ],
      4: [],
      5: [node('onsen', 'onsen', '09:00', 30), node('valley', 'valley', '09:45', 60, 15)],
      6: [node('bay', 'bay', '14:00', 90), node('mountain', 'mountain', '16:00', 60, 30, 'bus')],
      7: [node('market', 'market', '08:00', 60)],
      8: [node('return', 'sapporo', '12:00', 15), node('airport', 'airport', '13:00', 60, 45, 'train')]
    };
    return {
      theme: 'magazine', lang: 'zh', phase: 'before', scenario: 'normal',
      page: 'overview', params: {}, day: 3, places, days,
      trip: {name: '北海道冬季旅行', start: '2027-02-08', end: '2027-02-15', budget: 180000, enabled: true},
      budgetMode: 'mine', spent: 43000, due: 40000, estimate: 60000
    };
  }
  const S = initial();
  for (const [key, values] of Object.entries(options)) {
    if (values.includes(query.get(key))) S[key] = query.get(key);
  }
  const t = (zh, ja) => S.lang === 'ja' ? ja : zh;
  const esc = value => String(value ?? '').replace(/[&<>"']/g, c =>
    ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'})[c]);
  const name = id => S.places[id]?.[S.lang] || S.places[id]?.zh || id || '';
  const dayMs = 86400000;
  function dayList(trip = S.trip) {
    const count = (Date.parse(trip.end) - Date.parse(trip.start)) / dayMs + 1;
    return Array.from({length:count}, (_,i) => i + 1);
  }
  function dateOf(day, trip = S.trip) {
    return new Date(Date.parse(trip.start) + (day - 1) * dayMs).toISOString().slice(0, 10);
  }
  function tripName(trip = S.trip) {
    if (trip.sample !== false && trip.name === '北海道冬季旅行') return t(trip.name, '北海道 冬の旅');
    return S.lang === 'ja' && trip.localName ? trip.localName : trip.name;
  }
  const sampleCities = ['札幌','札幌','小樽','登別','登別','函館','函館','札幌'];
  function city(day = S.day, trip = S.trip) {
    const sample = trip.sample !== false && !trip.editedCities;
    const cities = (trip.cities || '').split(/[、,，/\n]+/).map(s => s.trim()).filter(Boolean);
    const label = trip.dayCities?.[day] || (sample && sampleCities[day - 1]) ||
      cities[Math.min(day, cities.length) - 1];
    if (!label) return tripName(trip);
    if (label === '登別' || label === '登别') return t('登别', '登別');
    if (label === '函館' || label === '函馆') return t('函馆', '函館');
    return label;
  }
  const zones = [
    'Asia/Tokyo', 'Asia/Seoul', 'Asia/Shanghai', 'Asia/Taipei', 'Asia/Bangkok',
    'Asia/Singapore', 'Asia/Ho_Chi_Minh', 'Asia/Manila', 'Asia/Jakarta', 'Asia/Kolkata',
    'Europe/Paris', 'America/New_York', 'America/Los_Angeles', 'Pacific/Honolulu', 'UTC'
  ];
  const zoneClocks = new Map();
  function offset(zoneId, date) {
    if (!zoneClocks.has(zoneId)) {
      zoneClocks.set(zoneId, new Intl.DateTimeFormat('en-US', {timeZone:zoneId, timeZoneName:'longOffset'}));
    }
    const clock = zoneClocks.get(zoneId);
    function minutesAt(instant) {
      const zone = clock.formatToParts(instant).find(p => p.type === 'timeZoneName').value;
      if (zone === 'GMT') return 0;
      const [hours, minutes] = zone.slice(4).split(':').map(Number);
      return (zone[3] === '-' ? -1 : 1) * (hours * 60 + minutes);
    }
    // Resolve the requested local noon, including the offset on a DST change date.
    const noon = Date.parse(date + 'T12:00:00Z');
    return minutesAt(noon - minutesAt(noon) * 60000);
  }
  const yen = value => (Number(value) < 0 ? '−¥' : '¥') + Math.abs(Number(value)).toLocaleString('en-US');
  function page(id, factory) {
    if (pages[id]) throw new Error('Duplicate travel route: ' + id);
    pages[id] = factory;
  }

  // Keep handlers for both DOM trees until their owning markup has been replaced.
  const handlers = new Map();
  let sequence = 0;
  function act(fn) {
    const key = String(++sequence);
    handlers.set(key, fn);
    return `data-act="${key}"`;
  }
  function prune() {
    const live = new Set(Array.from(phone.querySelectorAll('[data-act]'), el => el.dataset.act));
    for (const key of handlers.keys()) if (!live.has(key)) handlers.delete(key);
  }
  phone.addEventListener('click', e => {
    const target = e.target.closest('[data-act]');
    if (target && phone.contains(target)) handlers.get(target.dataset.act).call(target, e);
    else if (e.target === veil) close();
  });
  phone.addEventListener('submit', e => e.preventDefault());

  const iconButton = (glyph, label, fn) =>
    `<button type="button" class="core-icon" aria-label="${esc(label)}" ${act(fn)}>${icon(glyph, 22)}</button>`;
  const base = {
    art() {
      return '<svg viewBox="0 0 220 110" width="100%" height="100%" aria-hidden="true" preserveAspectRatio="xMidYMid slice"><path fill="var(--soft)" d="M0 0h220v110H0z"/><circle fill="var(--warm)" cx="161" cy="33" r="16"/><path fill="var(--muted)" d="m0 84 58-47 24 18 32-43 106 82v16H0Z"/><path fill="var(--paper)" d="m83 54 31-42 43 33-33-10-8 8-9-11Z"/><path fill="var(--accent)" d="M0 70Q90 95 220 56v54H0Z"/><path fill="var(--paper)" d="M0 90Q140 57 220 91v19H0Z"/></svg>';
    },
    header(view) {
      const root = roots.includes(S.page);
      const left = ['home','life'].includes(S.page) ? '' : iconButton('back', t('返回','戻る'), back);
      const right = view.actions || (root ? iconButton('more', t('更多操作','その他'), () => go('menu')) : '');
      return `<div class="core-header">${left}<h1>${esc(view.title)}</h1>${right}</div>`;
    },
    nav(tab) {
      return `<div class="core-nav">${navItems(tab).map(item =>
        `<button type="button" ${act(item.fn)} ${item.active ? 'aria-current="page"' : ''}>${icon(item.icon, 22)}${esc(item.label)}</button>`
      ).join('')}</div>`;
    },
    btn(label, fn, cls = 'btn', iconName = '') {
      return `<button type="button" class="${esc(cls)}" ${act(fn)}>${iconName ? icon(iconName,18) : ''}${esc(label)}</button>`;
    },
    row(label, value = '', fn = null, iconName = '', note = '') {
      const tag = fn ? 'button' : 'div';
      return `<${tag} class="row" ${fn ? 'type="button" ' + act(fn) : ''}>
        ${iconName ? icon(iconName) : ''}<span class="grow">${esc(label)}${note ? `<small class="muted">${esc(note)}</small>` : ''}</span>
        ${value !== '' ? `<span class="core-value">${esc(value)}</span>` : ''}${fn ? icon('right',16) : ''}
      </${tag}>`;
    },
    card: (html, extraClass = '') => `<div class="card ${esc(extraClass)}">${html}</div>`,
    section: (title, html, actionHtml = '') =>
      `<section class="section"><div class="heading"><h2>${esc(title)}</h2>${actionHtml}</div>${html}</section>`,
    chip: (label, selected, fn) =>
      `<button type="button" class="chip${selected ? ' selected' : ''}" aria-pressed="${!!selected}" ${act(fn)}>${esc(label)}</button>`,
    field: (label, name, value = '', type = 'text', placeholder = '') =>
      `<label class="field" for="${esc(name)}"><span>${esc(label)}</span><input id="${esc(name)}" name="${esc(name)}" type="${esc(type)}" value="${esc(value)}" placeholder="${esc(placeholder)}"></label>`,
    sheet: (title, bodyHtml, footHtml = '') =>
      `<div class="sheet"><div class="core-sheet-head between"><h2>${esc(title)}</h2>${iconButton('close',t('关闭','閉じる'),close)}</div>
        <div class="core-sheet-body">${bodyHtml}</div>${footHtml ? `<div class="core-sheet-foot">${footHtml}</div>` : ''}</div>`
  };
  const draw = (key, ...args) => (themes[S.theme]?.[key] || base[key])(...args);
  const art = key => draw('art', key);
  const btn = (label, fn, cls = 'btn', iconName = '') => draw('btn', label, fn, cls, iconName);
  const row = (label, value = '', fn = null, iconName = '', note = '') => draw('row', label, value, fn, iconName, note);
  const card = (html, extraClass = '') => draw('card', html, extraClass);
  const section = (title, html, actionHtml = '') => draw('section', title, html, actionHtml);
  const chip = (label, selected, fn) => draw('chip', label, selected, fn);
  const field = (label, name, value = '', type = 'text', placeholder = '') => draw('field', label, name, value, type, placeholder);

  window.T = {
    S, t, esc, icon, act, go, replace, back, render, toast, page, btn, row, card, section, chip, field,
    sheet, close, ask, art, pages, themes, base, navItems, name, tripName, dayList, dateOf, city, zones, offset, yen, start
  };

  const stack = [], tabs = new Map();
  const isSource = page => page === 'life' || page === 'home';
  let displayedTrip;
  const interactive = 'button:enabled, input:enabled, select:enabled, textarea:enabled, a[href], [tabindex="0"]';
  const focus = el => el?.focus({preventScroll: true});
  let opener = null, toastTimer;
  function sheet(title, bodyHtml, footHtml = '') {
    if (!veil.firstChild) {
      opener = document.activeElement;
      for (const el of [head, screen, foot, nav]) el.inert = true;
    }
    veil.setAttribute('aria-label', title);
    veil.innerHTML = draw('sheet', title, bodyHtml, footHtml);
    veil.scrollTop = 0;
    prune();
    focus(veil.querySelector('[autofocus]') || veil);
  }
  function close() {
    if (!veil.firstChild) return;
    veil.replaceChildren();
    veil.removeAttribute('aria-label');
    for (const el of [head, screen, foot, nav]) el.inert = false;
    focus(opener?.isConnected ? opener : screen);
    opener = null;
    prune();
  }
  function ask(title, consequence, confirmText, fn, danger = false) {
    const confirm = btn(confirmText, () => { close(); fn(); }, danger ? 'btn danger' : 'btn primary');
    sheet(title, `<p class="core-consequence">${esc(consequence)}</p>`,
      `<div class="actions">${btn(t('取消','キャンセル'), close)}${confirm}</div>`);
  }
  document.addEventListener('keydown', e => {
    if (e.defaultPrevented) return;
    if (e.key === 'Escape') {
      if (veil.firstChild) close();
      else if (phone.contains(e.target) && !['home','life'].includes(S.page)) back();
    }
    if (e.key !== 'Tab' || !veil.firstChild) return;
    const buttons = Array.from(veil.querySelectorAll(interactive)).filter(el => el.getClientRects().length);
    const i = buttons.indexOf(document.activeElement);
    if (i === -1 || (e.shiftKey ? i === 0 : i === buttons.length - 1)) {
      e.preventDefault();
      focus(buttons.at(e.shiftKey ? -1 : 0) || veil);
      document.activeElement.scrollIntoView({block:'nearest'});
    }
  });
  function toast(text) {
    const el = byId('toast');
    clearTimeout(toastTimer);
    el.textContent = text;
    toastTimer = setTimeout(() => { el.textContent = ''; }, 2600);
  }

  function snapshot() {
    return {page: S.page, params: S.params, scroll: screen.scrollTop,
      focusIndex: Array.from(phone.querySelectorAll(interactive)).indexOf(document.activeElement)};
  }
  function show({page, params = {}, scroll = 0, focusIndex = -1}) {
    S.page = page;
    S.params = params;
    render(scroll);
    if (!veil.firstChild && !tools.contains(document.activeElement)) {
      focus(phone.querySelectorAll(interactive)[focusIndex] || screen);
    }
  }
  // The stack is either [source, root, ...details] or a direct preview without a source.
  function keepSource() {
    stack.length = isSource(stack[0]?.page) ? 1 : 0;
  }
  function navigate(next, replaceCurrent = false) {
    close();
    if (isSource(next.page)) {
      stack.length = 0;
      tabs.clear();
    } else {
      if (isSource(S.page) || !replaceCurrent) stack.push(snapshot());
      if (roots.includes(next.page)) keepSource();
    }
    show(next);
  }
  function go(pageId, params = {}) {
    navigate({page: pageId, params});
  }
  function replace(pageId, params = {}) {
    navigate({page: pageId, params}, true);
  }
  function back() {
    close();
    if (displayedTrip !== S.trip) keepSource();
    const fallback = roots.includes(S.page) ? 'life' : 'overview';
    const previous = stack.pop() || {page: fallback};
    if (isSource(previous.page)) tabs.clear();
    show(previous);
  }
  // A tab change keeps the trip's entry point and each tab's reading position.
  function switchTab(id) {
    if (id === S.page) { close(); screen.scrollTop = 0; return; }
    if (roots.includes(S.page)) tabs.set(S.page, {...snapshot(), trip:displayedTrip, day:S.day});
    const saved = tabs.get(id);
    navigate(saved?.trip === S.trip && saved.day === S.day ? saved : {page: id});
  }
  function render(scroll = screen.scrollTop) {
    const activity = T.activityInit?.();
    // Home and Life resume the default ledger. Resolve it before projecting costs.
    if (isSource(S.page) && activity?.defaultId && activity.defaultId !== S.trip.id) {
      const target = activity.records.find(r => r.id === activity.defaultId);
      if (target && !target.deleted && !target.ended) T.selectTrip(target.id);
    }
    T.bookDB?.();
    T.syncJourney?.();
    if (displayedTrip !== S.trip) {
      keepSource();
      tabs.clear();
      displayedTrip = S.trip;
    }
    if (typeof scroll !== 'number') scroll = screen.scrollTop;
    document.documentElement.lang = phone.lang = S.lang;
    phone.dataset.theme = S.theme;
    phone.dataset.page = S.page;
    phone.dataset.phase = S.phase;
    phone.dataset.scenario = S.scenario;
    const view = pages[S.page] ? pages[S.page]() : {
      title: t('页面未载入','ページを読み込めません'),
      body: card(`<p>${esc(S.page)}</p>` + btn(t('返回生活','暮らしに戻る'), () => go('life')))
    };
    head.innerHTML = draw('header', view);
    screen.setAttribute('aria-label', view.title || S.page);
    screen.innerHTML = view.body;
    foot.innerHTML = view.foot || '';
    nav.innerHTML = view.tab ? draw('nav', view.tab) : '';
    screen.scrollTop = scroll;
    view.mount?.(screen);
    prune();
    updateTools();
  }
  function addMenu() {
    const items = {
      entry: [t('记一笔','支出を記録'), 'wallet'],
      friendPay: [t('朋友付款','友人の支払い'), 'people'],
      add: [t('添加地点','スポットを追加'), 'pin'],
      transport: [t('添加交通','移動を追加'), 'train'],
      stay: [t('添加住宿','宿泊を追加'), 'hotel'],
      booking: [t('添加预约','予約を追加'), 'calendar'],
      import: [t('导入资料','資料を取り込む'), 'upload']
    };
    const order = ['map','plan'].includes(S.page)
      ? ['add','transport','stay','booking','entry','friendPay','import'] : Object.keys(items);
    const {focus, id, node, leg} = S.params;
    const place = focus || id || S.days[S.day]?.find(n => n.id === node)?.placeId;
    const context = {day:S.day, node, leg};
    const label = `Day ${S.day} · ${place && S.places[place] ? name(place) : city()}`;
    sheet(label, `<div class="core-add">${order.map(key => {
      const [text, glyph] = items[key];
      const params = {...context};
      const isBooking = ['transport','stay','booking'].includes(key);
      if (place && S.places[place]) params[isBooking ? 'placeId' : 'id'] = place;
      if (isBooking) Object.assign(params, {create:true, type:key === 'booking' ? 'meal' : key});
      return row(text, '', () => go(key, params), glyph);
    }).join('')}</div>`);
  }
  function globalPanel(id) {
    const analysis = id === 'analysis';
    const travelLink = S.trip.enabled && !S.trip.deleted ?
      row(analysis ? t('旅行费用','旅行費用') : t('旅行流水','旅行の明細'), tripName(),
        () => go(analysis ? 'money' : 'ledger'), analysis ? 'chart' : 'wallet') : '';
    sheet(analysis ? t('分析','分析') : t('账户','口座'),
      card(travelLink +
        row(t('返回今天','今日に戻る'), '', () => switchTab('home'), 'home') +
        row(t('活动列表','シーン一覧'), '', () => switchTab('life'), 'life')));
  }
  function navItems(tab) {
    const global = ['home','life'].includes(tab);
    const entries = global ? [
      ['home', t('今天','今日'), 'home'],
      ['analysis', t('分析','分析'), 'chart', () => globalPanel('analysis')],
      ['plus', t('记一笔','記録'), 'plus', () => go('entry', {global:true})],
      ['life', t('生活','暮らし'), 'life'],
      ['accounts', t('账户','口座'), 'wallet', () => globalPanel('accounts')]
    ] : [
      ['overview', t('总览','概要'), 'compass'],
      ['plan', t('行程','旅程'), 'route'],
      ['plus', t('添加','追加'), 'plus', addMenu],
      ['map', t('地图','地図'), 'map'],
      ['money', t('费用','費用'), 'wallet']
    ];
    return entries.map(([id,label,icon,fn]) => ({id,label,icon,active:tab === id,fn:fn || (() => switchTab(id))}));
  }


  // Navigation index labels do not run screen factories or mutate their state.
  const titles = {
    home:['今天','今日'], life:['生活','暮らし'], create:['创建活动','シーンを作成'], overview:['总览','概要'],
    menu:['活动菜单','シーンメニュー'], settings:['旅行设置','旅行設定'], usage:['服务用量','サービス利用量'], widget:['小组件','ウィジェット'],
    plan:['行程','旅程'], node:['行程详情','予定の詳細'], add:['添加地点','スポットを追加'], leg:['区间交通','区間の移動'],
    day:['当日安排','一日の予定'], optimize:['调整行程','旅程を調整'], alternatives:['备选方案','別のプラン'], versions:['行程版本','旅程の履歴'],
    map:['地图','地図'], place:['地点详情','スポットの詳細'], favorites:['收藏','お気に入り'], library:['个人地点库','マイスポット'],
    nearby:['附近','周辺'], search:['搜索','検索'], external:['外部地图','外部地図'],
    bookings:['预订一览','予約一覧'], booking:['预订详情','予約の詳細'], tickets:['票据夹','チケット一覧'], ticket:['票券','チケット'],
    transport:['交通','交通'], stay:['住宿','宿泊'], pass:['通票','周遊パス'],
    money:['费用','費用'], entry:['记一笔','支出を記録'], friendPay:['朋友付款','友人の支払い'], link:['关联流水','明細と紐付け'],
    ledger:['活动流水','シーンの明細'], refund:['退款','返金'], split:['分摊','割り勘'], reserve:['预留','取り置き'],
    budget:['预算','予算'], costMap:['消费地图','支出マップ'],
    checklist:['清单','チェックリスト'], reminders:['提醒','リマインダー'], calendar:['日历','カレンダー'], weather:['天气','天気'],
    review:['旅行回顾','旅の振り返り'], footprints:['足迹','訪問記録'], copy:['复制旅行','旅行を複製'],
    import:['导入资料','資料の取り込み'], cloud:['云端办理','クラウド処理'], claim:['领取结果','結果を受け取る'],
    share:['分享','共有'], export:['导出','書き出し'], package:['旅行计划文件','旅行ファイル'], backup:['备份','バックアップ']
  };
  function updateTools() {
    const prior = document.activeElement;
    const labels = {
      theme: [t('现代生活杂志','ライフスタイル誌'), t('纸质手账','紙の手帳'), t('日常小物','暮らしの小物')],
      lang: ['中文','日本語'],
      phase: [t('出发前','出発前'), t('旅行中','旅行中'), t('已结束','終了後')],
      scenario: [t('正常','通常'), t('空白','空の状態'), t('加载中','読み込み中'), t('离线','オフライン'),
        t('错误','エラー'), t('未授权','権限なし'), t('额度用尽','上限に到達')]
    };
    function group(key, title) {
      return `<fieldset class="desk-${key}"><legend>${title}</legend><div>${options[key].map((id,i) =>
        `<button type="button" data-key="${key}" data-value="${id}" aria-pressed="${S[key] === id}">${key === 'theme' ?
          `<span class="desk-swatch" aria-hidden="true">${icon(['book','edit','bag'][i],19)}</span>` : ''}${labels[key][i]}</button>`
      ).join('')}</div></fieldset>`;
    }
    function select(key, title, choices) {
      return `<label class="desk-picker">${title}<select data-key="${key}">${choices.map(([id,text]) =>
        `<option value="${esc(id)}" ${S[key] === id ? 'selected' : ''}>${esc(text)}</option>`
      ).join('')}</select>${icon('down',16)}</label>`;
    }
    const index = [...new Set([...Object.keys(titles).filter(id => pages[id]), ...Object.keys(pages), S.page])];
    const label = t('旅行计划','旅行プラン');
    document.title = '余量 · ' + label;
    tools.setAttribute('aria-label', t('预览控制','プレビュー設定'));
    const html = `<div class="desk-brand">
      <svg width="38" height="38" viewBox="0 0 40 40" aria-hidden="true"><circle cx="20" cy="20" r="20" fill="#284b42"/>
      <path fill="#f6f4ea" d="m7 25 10-14 6 8 3-4 8 10H7Z"/><circle cx="26" cy="10" r="3" fill="#eeae7e"/>
      <path d="M12 29h16" stroke="#f6f4ea" stroke-width="1.6"/></svg>
      <div><b>余量</b><span>${label}</span></div></div>
      ${group('theme',t('主题','テーマ'))}
      ${group('lang',t('语言','言語'))}
      ${group('phase',t('旅行阶段','旅行の時期'))}
      ${select('scenario',t('演示状态','表示状態'), options.scenario.map((id,i)=>[id,labels.scenario[i]]))}
      ${select('page', t('页面索引','ページ一覧'), index.map(id=>[id, titles[id] ? t(...titles[id]) + '  ·  ' + id : id]))}
      <button class="desk-reset" data-key="reset" type="button">${icon('refresh',16)}${t('重置演示','デモをリセット')}</button>`;
    const restore = tools.contains(prior);
    tools.innerHTML = html;
    if (restore) focus(Array.from(tools.querySelectorAll('[data-key]')).find(el =>
      el.dataset.key === prior.dataset.key && el.dataset.value === prior.dataset.value));
  }
  function configure(key, value) {
    close();
    if (key === 'reset' || key === 'page') {
      stack.length = 0;
      tabs.clear();
      toast('');
      if (key === 'reset') {
        const {theme, lang} = S;
        for (const k of Object.keys(S)) delete S[k];
        Object.assign(S, initial(), {theme, lang});
      }
      show({page: key === 'page' ? value : 'overview'});
      return;
    }
    if (S[key] === value) return;
    S[key] = value;
    if (key === 'phase' || key === 'scenario') return render(0);
    // Retain edits still living in the DOM when switching typography or language.
    const fields = screen.querySelectorAll('input[id]:not([type=file]),textarea[id],select[id]');
    render();
    for (const old of fields) {
      const next = byId(old.id);
      if (!next || next.type !== old.type) continue;
      if (old.type === 'checkbox' || old.type === 'radio') next.checked = old.checked;
      else if (old.tagName === 'SELECT') next.selectedIndex = old.selectedIndex;
      else if (old.value !== old.defaultValue) next.value = old.value;
    }
  }
  function start() {
    tools.addEventListener('change', e => configure(e.target.dataset.key, e.target.value));
    tools.addEventListener('click', e => {
      const button = e.target.closest('button');
      if (button) configure(button.dataset.key, button.dataset.value);
    });
    show({page: query.get('page') || 'overview'});
  }


  const paths = {
    back:'M20 12H4m7-7-7 7 7 7',
    right:'m9 5 7 7-7 7', down:'m5 9 7 7 7-7', close:'M5 5l14 14m0-14L5 19',
    more:'M5 12h.01M12 12h.01M19 12h.01',
    plus:'M4 12h16M12 4v16', minus:'M4 12h16', check:'m4 12 5 5L20 6',
    search:'M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0Zm-2 5 6 6',
    map:'m2 6 7-3 6 3 7-3v15l-7 3-6-3-7 3ZM9 3v15m6-12v15',
    pin:'M19 10c0 5-7 12-7 12S5 15 5 10a7 7 0 1 1 14 0Zm-4.5 0a2.5 2.5 0 1 1-5 0 2.5 2.5 0 1 1 5 0Z',
    locate:'M20 12a8 8 0 1 1-16 0 8 8 0 1 1 16 0ZM12 2v4m0 12v4M2 12h4m12 0h4M14 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0Z',
    layers:'m2 7 10-5 10 5-10 5Zm0 5 10 5 10-5M2 17l10 5 10-5',
    route:'M8 18a2.5 2.5 0 1 1-5 0 2.5 2.5 0 1 1 5 0Zm13-12a2.5 2.5 0 1 1-5 0 2.5 2.5 0 1 1 5 0ZM8 18h9a3 3 0 0 0 0-6H7a3 3 0 0 1 0-6h9',
    clock:'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM12 7v5l4 2',
    calendar:'M5 5h14q2 0 2 2v12q0 2-2 2H5q-2 0-2-2V7q0-2 2-2ZM8 3v4m8-4v4M3 10h18M8 14h1m5 0h1m-7 3h1',
    home:'M2 11 12 3l10 8M5 9v12h5v-7h4v7h5V9',
    life:'M3 7h18v13H3ZM9 7V4h6v3M7 8v11m10-11v11',
    chart:'M3 3v18h18M8 16v-5m5 5V5m5 11V8',
    wallet:'M20 9V7H6a2 2 0 1 1 0-4h12v4M4 5v14q0 2 2 2h14v-5m1-5h-5a2.5 2.5 0 0 0 0 5h5Z',
    ticket:'M2 5h20v5a2 2 0 0 0 0 4v5H2v-5a2 2 0 0 0 0-4Zm13 0v2m0 4v2m0 4v2',
    bag:'M4 8h16l1 13H3ZM8 10V7a4 4 0 1 1 8 0v3',
    list:'M9 6h12M9 12h12M9 18h12M3 6h1m-1 6h1m-1 6h1',
    heart:'M12 21C9 18 2 14 2 9a5.5 5.5 0 0 1 10-3 5.5 5.5 0 0 1 10 3c0 5-7 9-10 12Z',
    star:'m12 2 3 6.5 7 1-5 5 1 7-6-3.5-6 3.5 1-7-5-5 7-1Z',
    food:'M4 3v6q3 5 6 0V3M7 3v18m12 0V3q-5 3-5 11h5',
    shop:'M3 11 5 4h14l2 7q-2 5-6 0-3 5-6 0-4 5-6 0ZM5 14v7h14v-7M10 21v-5h4v5',
    hotel:'M2 20V5m20 15v-6H2m10 0V8h6q4 0 4 6M2 17h20M5 11h4V8H5Z',
    train:'M5 6q0-3 3-3h8q3 0 3 3v10q0 2-2 2H7q-2 0-2-2ZM5 11h14m-7-8v8m-4 3h1m6 0h1M8 18l-3 3m11-3 3 3',
    plane:'m3 8 3-1 6 2 6-6q5-2 3 3l-6 6 2 7-2 2-4-6-5 4-3-1 2-3 3-4Z',
    bus:'M4 18V7q0-4 4-4h8q4 0 4 4v11ZM4 7h16M4 13h16M7 18v3m10-3v3M7 15h1m8 0h1',
    walk:'M16 4a1.5 1.5 0 1 1-3 0 1.5 1.5 0 1 1 3 0ZM6 12l1-3 5-2 4 5h3m-7-5-2 7 5 3 1 5m-6-8-2 5-4 2',
    car:'M3 18v-6l3-7h12l3 7v6ZM4 11h16M6 14h2m8 0h2M5 18v2m14-2v2',
    bike:'M9 16a3.5 3.5 0 1 1-7 0 3.5 3.5 0 1 1 7 0Zm13 0a3.5 3.5 0 1 1-7 0 3.5 3.5 0 1 1 7 0ZM5.5 16 10 9h6l-4 7H5.5ZM12 16 9 7H7m12 9L15 4h3',
    boat:'M4 17l-2-5 10-3 10 3-2 5M6 10V6h12v4m-8-4V3h4v3m-2 3v8M2 20q3 2 5 0 5 3 10 0 2 2 5 0',
    cloud:'M7 18a4.5 4.5 0 0 1-.5-9 6 6 0 0 1 11.5 1 4 4 0 0 1 0 8Z',
    sun:'M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0ZM12 2v2m0 16v2M2 12h2m16 0h2M5 5l1 1m12 12 1 1M5 19l1-1M18 6l1-1',
    snow:'M12 2v20M3 7l18 10M3 17 21 7M9 4l3 2 3-2M9 20l3-2 3 2M4 10l3-1V6m10 0v3l3 1M4 14l3 1v3m10 0v-3l3-1',
    rain:'M6 14a4 4 0 0 1 0-8 6 6 0 0 1 12 2 3 3 0 0 1 0 6M9 13l-2 5m7-5-3 8m6-4-1 3',
    user:'M16 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0ZM4 21a8 7 0 0 1 16 0',
    people:'M13 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0ZM2 21a7 7 0 0 1 14 0m0-17q6 3 0 7m1 3q5 1 5 7',
    bell:'M12 3V2M5 10a7 7 0 0 1 14 0q0 5 2 7H3q2-2 2-7Zm5 10q2 3 4 0',
    gear:'m10 2 4 0 1 3 3-1 3 4-2 2v4l2 2-3 4-3-1-1 3h-4l-1-3-3 1-3-4 2-2v-4L3 8l3-4 3 1ZM15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0Z',
    edit:'M3 21l1-5L17 3l4 4L8 20ZM14 6l4 4M13 21h8',
    trash:'M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7m4-7v7',
    share:'M9 8 12 4l3 4m-3-4v11M6 10H4v11h16V10h-2',
    copy:'M8 8h13v13H8ZM4 16H3V3h13v1',
    file:'M5 2h9l5 5v15H5ZM14 2v6h5M9 12h6m-6 4h4',
    camera:'M2 7h5l2-3h6l2 3h5v13H2ZM16 13a4 4 0 1 1-8 0 4 4 0 1 1 8 0Z',
    image:'M3 4h18v16H3Zm0 13 6-6 4 4 3-3 5 5M16 8h.2',
    phone:'M5 3h4l1 5-3 2q2 5 7 7l2-3 5 1v4q0 3-4 2Q5 18 3 7q-1-4 2-4Z',
    globe:'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM3 12h18M12 3q-8 9 0 18 8-9 0-18Z',
    refresh:'M4 10a8 8 0 0 1 14-4l2 3m0-5v5h-5m5 5a8 8 0 0 1-14 4l-2-3m0 5v-5h5',
    alert:'M12 3 2 21h20ZM12 10v4m0 3v.2',
    info:'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM12 11v6m0-10v.2',
    lock:'M5 10h14v11H5ZM8 10V7a4 4 0 1 1 8 0v3m-4 4v3',
    drag:'M9 6h.1m6 0h.1M9 12h.1m6 0h.1M9 18h.1m6 0h.1',
    swap:'M3 8h17l-4-4m5 12H4l4 4', filter:'M3 5h18l-7 8v6l-4 2v-8Z',
    eye:'M2 12Q12-3 22 12 12 27 2 12ZM15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0Z',
    compass:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM16 8l-2 6-6 2 2-6Z',
    book:'M2 5q5-2 10 0 5-2 10 0v15q-5-2-10 0-5-2-10 0Zm10 0v15',
    arrow:'M4 12h16m-7-7 7 7-7 7',
    download:'M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5',
    upload:'M12 15V3M7 8l5-5 5 5M4 16v5h16v-5',
    history:'M4 9a9 9 0 1 1 0 7M3 4v6h6m3-3v5l4 2'
  };
  paths.add = paths.plus;
  function icon(name, size = 20) {
    const d = Object.hasOwn(paths, name) ? paths[name] : paths.info;
    const weight = name === 'drag' || name === 'more' ? 3 : 1.75;
    return `<svg class="core-icon-svg" aria-hidden="true" width="${esc(size)}" height="${esc(size)}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${weight}" stroke-linejoin="round" stroke-linecap="round"><path d="${d}"/></svg>`;
  }
})();

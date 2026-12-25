/* Живые данные для скинов и общее меню. Без приложения (в браузере) работает от push() вручную. */
(() => {
const B = window.CCN, info = B ? JSON.parse(B.info()) : { car: 'tesla', since: '19.12', allowed: true };
const L = window.LIVE = { car0: info.car, since: info.since, s: {}, at: 0 };
const C = (f, ...a) => B && B[f] ? B[f](...a) : undefined;
let v = null, p = null, seen = 0, last = 0, pk = 0, pkAt = 0, alarms = 0;

window.push = j => {
  if (L.car && j.car !== L.car) return;                       // хвост от прежней машины
  L.s = j; L.at = performance.now(); run100(j.v);
  if (j.since !== L.since) L.since = j.since;
};
/* число, подпись «нет данных» нужной ширины */
L.num = (x, d, n) => { if (x == null) return '-'.repeat(n); let s = x.toFixed(d); while (d > 0 && s.replace('.', '').length > n) s = x.toFixed(--d); return s };
L.txt = (x, d) => x == null ? '—' : x.toFixed(d);

/* плавный ход стрелок: догоняем последнее значение примерно за 0.2 с */
L.view = () => {
  const s = performance.now() - L.at < 2500 ? L.s : {}, now = performance.now(), dt = Math.min(100, now - last);
  if (now !== last) {
    last = now; const k = 1 - Math.exp(-dt / 80), ease = (a, b) => b == null ? null : a == null ? b : a + (b - a) * k;
    v = ease(v, s.v); p = ease(p, s.p);
    if (p != null && (p > pk || now - pkAt > 2500)) { pk = p; pkAt = now }
    if (p == null || p < -.5) pk = 0;                          // пошла рекуперация: старый пик тяги убираем
  }
  return { ...s, v, p: p ?? 0, hasP: p != null, pk };
};
/* шуточный сбой можно только на стоянке. Скорость неизвестна: стоим точно, только если заряжаемся */
L.busy = () => L.s.phase !== 'LIVE' || (L.s.v ?? (L.s.charging ? 0 : 99)) >= 1 || performance.now() - L.at > 2500;
L.status = () => tr(L.s.demo ? 'Демо' : ({ LIVE: 'Связь', IDLE: 'Меню', CONNECTING: 'Ищу…', INIT: 'Ищу…', SLEEP: 'Спит', SILENT: 'Молчит', LOST: 'Обрыв', WRONG_CAR: 'Tesla?', UNSAFE: 'Стоп', WEAK: 'Адаптер' })[L.s.phase] || 'Меню');
L.good = () => L.s.phase === 'LIVE';
L.setCar = id => { if (C('setCar', id) === false) return false; L.car = id; L.s = {}; v = p = null; pk = 0; if (B) L.since = JSON.parse(B.info()).since; return true };
L.board = on => C('board', on); L.top = () => C('top') || 0; L.board0 = !!info.board;
let tab = -1; L.tab = i => { if (window.BOARD?.on) i = 3; if (i !== tab) { tab = i; C('setTab', i) } };

/* разгон 0–100: только с места и без пропусков данных */
let t0 = 0, pv = null, pt = 0, done = 0, shown = -1e9;
function run100(x) {
  const t = performance.now();
  if (x == null || t - pt > 400 && pv != null) t0 = 0;
  else {
    if (x < 1) t0 = t; else if (t0 && t - t0 > 30000) t0 = 0;
    if (t0 && pv != null && pv < 100 && x >= 100) { done = (pt + (t - pt) * (100 - pv) / (x - pv) - t0) / 1000; shown = t; t0 = 0 }
  }
  pv = x; pt = t;
}
L.toast = () => { const a = (performance.now() - shown) / 1000; return a < 4 ? { text: tr('0–100 за') + ' ' + done.toFixed(1) + ' ' + tr('с'), o: Math.min(1, a * 4, (4 - a) * 2) } : null };

/* ---------- меню ---------- */
const $ = (t, a = {}, ...k) => { const e = document.createElement(t); for (const n in a) n === 'on' ? e.addEventListener('click', a[n]) : e.setAttribute(n, a[n]); e.append(...k); return e };
const css = `#menu{position:fixed;inset:0;z-index:9;display:none;overflow:auto;padding:20px max(24px,5vw);background:var(--menu);color:var(--menut);font-size:17px}
#menu.on{display:block}#menu h2{margin:0;font-size:26px;flex:1}#menu .r{display:flex;flex-wrap:wrap;gap:12px;align-items:center;margin:0 0 16px}#menu p{display:block!important;max-width:none;margin:0 0 12px;color:inherit}
#menu button{min-height:56px}#menu button[aria-pressed=false]{opacity:.62}#menu pre{white-space:pre-wrap;font:13px/1.5 monospace;max-height:40vh;overflow:auto;margin:0}#menu details{margin:8px 0 24px}#menu summary{min-height:48px;display:flex;align-items:center;cursor:pointer}`;
document.head.append($('style', {}, css));
let menu, text, list, line, rec, log;
const fast = () => (L.s.v ?? (L.s.p > 15 ? 99 : 0)) > 5 && !L.s.demo;                 // скорость неизвестна (Zeekr): едем, если тратим больше 15 кВт
function build() {
  const b = (t, f, a = {}) => $('button', { type: 'button', ...a, on: () => { C('tap'); f() } }, tr(t));
  text = $('h2'); line = $('p'); list = $('div', { class: 'r' }); log = $('pre');
  rec = b('', () => { C('record', !L.s.rec) });
  const own = (L.own || []).map(([t, f]) => { const e = b(t(), () => { f(); e.textContent = tr(t()) }); return e });
  menu = $('div', { id: 'menu', role: 'dialog', 'aria-label': tr('Меню') },
    $('div', { class: 'r' }, text, b('Закрыть', L.close)), line,
    $('p', {}, tr('Адаптер')), list,
    $('div', { class: 'r' }, rec, b('Маркер', () => C('marker')), b('Отключить', () => C('disconnect')), b('Разбудить опрос', () => C('wake'))),
    $('p', {}, tr('Скин')), $('div', { class: 'r' }, ...[['amplifier', 'Усилитель'], ['horizon', 'Горизонт'], ['fighter', 'Истребитель']].map(([k, n]) => b(n, () => { if (k !== L.skin) C('skin', k) }, { 'aria-pressed': k === L.skin })), ...own),
    $('p', {}, 'Язык · Sprache · Language'), $('div', { class: 'r' }, ...[['ru', 'Русский'], ['de', 'Deutsch'], ['en', 'English']].map(([k, n]) => $('button', { type: 'button', lang: k, 'aria-pressed': k === tr.code, on: () => { C('tap'); if (k !== tr.code) C('lang', k) } }, n))),
    $('details', {}, $('summary', {}, tr('Журнал связи')), log));
  document.body.append(menu);
}
window.menuRefresh = () => {
  if (!menu) return;
  list.replaceChildren();
  const b = (t, f, on) => $('button', { type: 'button', 'aria-pressed': on, on: () => { C('tap'); f(); setTimeout(menuRefresh, 300) } }, t);
  const ok = B ? JSON.parse(B.info()).allowed : true, d = B ? JSON.parse(B.devices()) : [{ name: 'vLinker', addr: '1', sel: true }, { name: 'OBDII', addr: '2' }];
  if (!ok) list.append(b(tr('Разрешить Bluetooth'), () => C('ask'), true));
  for (const x of d) list.append(b(x.name, () => C('connect', x.addr), !!x.sel && !L.s.demo));
  if (ok && !d.length) list.append($('p', {}, tr('Нет спаренных устройств. Включите Bluetooth и спарьте адаптер в настройках телефона.')));
  list.append(b(tr('Демо'), () => C('demo'), !!L.s.demo));
};
L.open = () => { if (fast()) { C('marker'); return } if (!menu) build(); menuRefresh(); menu.classList.add('on'); tick() };
L.close = () => menu.classList.remove('on');
function tick() {
  if (!menu.classList.contains('on')) return;
  if (fast()) { L.close(); return }
  const s = L.s; text.textContent = tr(s.text || 'Выберите адаптер');
  line.textContent = [s.demo ? tr('Демо: данные не с машины') : s.adapter, s.volt != null && s.volt.toFixed(1) + ' ' + tr('В'), s.rate && s.rate + ' ' + tr('кадров/с'), s.loss != null && tr('потери') + ' ' + s.loss.toFixed(1) + ' %', s.over && tr('переполнений') + ' ' + s.over, s.phase === 'LIVE' && s.car === 'tesla' && !s.fast && tr('простой адаптер: часть данных обновляется реже')].filter(Boolean).join(' · ');
  rec.textContent = tr(s.rec ? 'Запись идёт' : 'Записывать лог'); rec.setAttribute('aria-pressed', !!s.rec); rec.disabled = !!s.demo;
  if (menu.querySelector('details').open) log.textContent = tr.log(C('journal') || '');
  setTimeout(tick, 250);
}
})();

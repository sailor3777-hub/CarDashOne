/* Вкладка «Приборы»: вертикальный экран для телефона в заряднике. Одна на все скины, у каждого свой вид.
   Порядок показаний задаёт board в cars.js, подписи и шкалы — здесь. В приложении числа берутся из LIVE, в макете стоят образцы. */
(() => {
const L = () => window.LIVE, T = s => window.tr ? tr(s) : s, lim = (x, a, b) => Math.max(a, Math.min(b, x));
/* ключ: [подпись, единица, знаков, нижний край, верхний край, образец]; края зависят от машины */
const cellMin = c => c.v < 3.5 ? 2.8 : 3, cellMax = c => c.v < 3.5 ? 3.65 : 4.2, hot = i => c => c.t34[i][2];
const F = {
  min: ['Ячейка мин', 'В', c => c.dc, cellMin, cellMax, 3.848], max: ['Ячейка макс', 'В', c => c.dc, cellMin, cellMax, 3.855], d: ['Дельта', 'мВ', 0, 0, 50, 7],
  tavg: ['Т ячеек', '°C', 1, 0, 60, 29.8], tmin: ['Т яч. мин', '°C', 1, 0, 60, 28.5], tmax: ['Т яч. макс', '°C', 1, 0, 60, 31],
  reg: ['Макс. рекуп.', 'кВт', 0, 0, c => c.demo[1], 68], dis: ['Макс. отдача', 'кВт', 0, 0, c => c.demo[2], 290],
  rp: ['Задний мотор', 'кВт', 0, c => -c.demo[1], c => c.demo[2], 42], rt: ['Момент сзади', 'Нм', 0, -1500, 4000, 860],
  st: [c => c.t34[0][4], '°C', 0, 0, hot(0), 64], oil: [c => c.t34[1][4], '°C', 0, 0, hot(1), 52],
  cons: ['Расход', 'Вт·ч/км', 0, -100, 400, 168], p: ['Батарея', 'кВт', 0, c => -c.demo[1], c => c.demo[2], 45],
  u: ['Напряжение', 'В', 1, c => c.demo[5] * cellMin(c), c => c.demo[5] * cellMax(c), 369.8], soc: ['Заряд', '%', 0, 0, 100, 71], v: ['Скорость', 'км/ч', 0, 0, 200, 60], aux: ['Сеть 12 В', 'В', 1, 11, 15, 14.1],
};
const get = (x, c) => typeof x == 'function' ? x(c) : x;

/* цифры «Усилителя»: семь сегментов, погашенные нити чуть видны */
const SEG = ['M5 2H21L18 6H8Z', 'M22 3L23 5V21L21 23L18 20V7Z', 'M21 25L23 27V43L22 45L18 41V28Z', 'M8 42H18L21 46H5Z', 'M5 25L8 28V41L4 45L3 43V27Z', 'M4 3L8 7V20L5 23L3 21V5Z', 'M8 22H18L20 24L18 26H8L6 24Z'];
const ON = { 0: 63, 1: 6, 2: 91, 3: 79, 4: 102, 5: 109, 6: 125, 7: 7, 8: 127, 9: 111, '-': 64 };
const seven = s => {
  let x = 0, off = '', on = '';
  for (const ch of s) {
    if (ch == '.') { on += `<circle cx="${x}" cy="45" r="2.6"/>`; x += 4; continue }
    if (ch == '+') { on += `<path transform="translate(${x})" d="M5 24L7 22H11V15L13 13L15 15V22H19L21 24L19 26H15V33L13 35L11 33V26H7Z"/>`; x += 27; continue }
    const g = f => SEG.map((d, i) => f(ON[ch] >> i & 1) ? `<path d="${d}"/>` : '').join(''), at = b => `<g transform="translate(${x})">${b}</g>`;
    off += at(g(b => !b)); on += at(g(b => b)); x += 27;
  }
  return `<svg viewBox="0 0 ${x + 6} 48" style="aspect-ratio:${x + 6}/48"><g transform="translate(6) skewX(-6)"><g class="off">${off}</g><g class="on">${on}</g></g></svg>`;
};

const css = `#board{position:fixed;inset:0;z-index:7;display:none;flex-direction:column;gap:8px;padding:calc(8px + var(--top,0px)) 10px 10px;user-select:none;-webkit-user-select:none}
.board #board{display:flex}.board main{display:none!important}
#board button{min-width:0;min-height:48px;padding:0 6px;font-size:15px;line-height:1.1;text-transform:none;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
#board .top,#board .tabs{display:grid;gap:8px;flex:none}#board .top{grid-template-columns:1.5fr 1fr 1fr}#board .tabs{grid-template-columns:repeat(4,1fr)}#board .tabs button{font-size:14px}
#board .top i{display:inline-block;width:9px;height:9px;border-radius:9px;margin-right:7px;background:var(--dot)}
#board .g{flex:1;min-height:0;display:grid;grid-template-columns:1fr 1fr;grid-auto-rows:minmax(0,1fr);gap:8px}
#board .t{min-width:0;min-height:0;display:flex;flex-direction:column;justify-content:space-between;padding:9px 12px 11px;overflow:hidden}
#board .h{display:flex;justify-content:space-between;gap:6px;font-size:15px;line-height:1.15;white-space:nowrap}#board .h span:first-child{overflow:hidden;text-overflow:ellipsis}
#board .n{font-size:min(6.2vh,13vw);line-height:1;font-variant-numeric:tabular-nums;white-space:nowrap}
#board .b{position:relative;height:6px;flex:none}#board .b b{position:absolute;top:0;bottom:0;background:var(--c)}
#board .t{--c:var(--norm)}#board .t.in{--c:var(--green)}#board .t.warn{--c:var(--amber)}#board .t.none{opacity:.6}
@media(orientation:landscape){#board .g{grid-template-columns:repeat(4,1fr)}#board .n{font-size:min(11vh,6vw)}}
@media(orientation:portrait){#cars{grid-template-columns:repeat(2,minmax(0,260px))!important;gap:12px!important}#cars button{min-height:84px!important}}

#board.amplifier{--norm:#8DFFC4;--green:#19F0D8;--amber:#FFB020;--dot:#19F0D8;--eng:#a3a9af}.night #board.amplifier{--norm:#FF5140;--green:#FF9A7A;--amber:#FFD0C4;--dot:#FF3A2C;--eng:#b5564a}
#board.amplifier.off{--dot:#FFB020}#board.amplifier{background:linear-gradient(115deg,#ffffff12,#0000 35%,#0004),var(--weave) 0 0/24px #0A0B0C}
.amplifier .t{border-radius:9px;background:repeating-linear-gradient(#0000 0 3px,#00000040 3px 4px),linear-gradient(#0b1f17,#06120D 30%);box-shadow:inset 0 3px 8px #000,inset 0 0 0 1px #000,0 1px #7b828980,0 0 0 2px #15181a}
.night .amplifier .t{background:repeating-linear-gradient(#0000 0 3px,#00000040 3px 4px),linear-gradient(#1c0a07,#0e0504 30%)}
.amplifier .h{color:var(--eng)}.amplifier .n{height:min(6vh,13vw)}.amplifier .n svg{height:100%;max-width:100%;display:block;overflow:visible}.amplifier .off{fill:var(--c);opacity:.07}.amplifier .on{fill:var(--c);filter:drop-shadow(0 0 3px var(--c))}
.amplifier .b{height:8px;background:#ffffff14;-webkit-mask:repeating-linear-gradient(90deg,#000 0 5px,#0000 5px 7px)}
#board.amplifier button{text-shadow:none;box-shadow:inset 0 1px #AEB5BC;border-color:#0000}#board.amplifier button[aria-pressed=true],#board.amplifier button:focus-visible{border-color:var(--l);text-shadow:0 0 8px var(--l);box-shadow:0 0 10px var(--l),inset 0 1px #AEB5BC}#board.amplifier button:active{border-color:var(--hit);box-shadow:0 0 18px var(--hit)}

#board.horizon{--norm:var(--ink);--green:var(--reg);--amber:var(--pow);--dot:var(--reg);background:linear-gradient(var(--sky0),var(--sky1))}#board.horizon.off{--dot:var(--pow)}
.horizon .t{border-radius:18px;background:var(--gnd0)}.horizon .h{color:var(--mut)}.horizon .n{font-weight:500;font-size:min(5.4vh,11.4vw);color:var(--ink)}.horizon .in .n,.horizon .warn .n{color:var(--c)}
.horizon .b{border-radius:3px;background:var(--trk)}.horizon .b b{border-radius:3px}
#board.horizon button{background:var(--gnd0);color:var(--ink);font-weight:500}#board.horizon button[aria-pressed=true]{background:var(--pill);color:var(--pillt)}

#board.fighter{--norm:#F4F0E0;--green:#4CC493;--amber:#EDB430;--dot:#8FE0A8;background:linear-gradient(#ffffff14,#0000 30%,#0003),#56716f}.night #board.fighter{--norm:#FF7A55;--green:#FFB08A;--amber:#FFD0A0;--dot:#FF5B3A;background:linear-gradient(#3a0f0a,#140706)}#board.fighter.off{--dot:#EDB430}
.fighter .t{border-radius:7px;background:linear-gradient(#232526,#101112);box-shadow:inset 0 3px 6px #000,0 0 0 2px #1a1f1f,0 2px #ffffff38}.night .fighter .t{box-shadow:inset 0 3px 6px #000,0 0 0 2px #3a1712}
.fighter .h{color:#cfcdbf}.night .fighter .h{color:#c96a50}.fighter .n{font-weight:700;color:var(--c)}.fighter .b{background:#ffffff1f}
#board.fighter button[aria-pressed=true]{color:#111;background:var(--lamp)}`;

let S, box, tiles = [], shown, timer;
const el = (tag, cls, ...k) => { const e = document.createElement(tag); if (cls) e.className = cls; e.append(...k); return e };
const key = (text, f, on) => { const b = el('button', '', text); b.type = 'button'; if (on != null) b.setAttribute('aria-pressed', on); b.addEventListener('click', e => { e.stopPropagation(); f() }); return b };

function weave() {                                             // то же плетение, что на панели «Усилителя»
  const t = document.createElement('canvas'), q = 12; t.width = t.height = 48; const c = t.getContext('2d');
  for (let i = 0; i < 4; i++) for (let j = 0; j < 4; j++) { const h = (i + j) % 4 < 2, x = i * q, y = j * q, g = h ? c.createLinearGradient(0, y, 0, y + q) : c.createLinearGradient(x, 0, x + q, 0); g.addColorStop(0, '#0A0B0C'); g.addColorStop(.5, h ? '#2A2E32' : '#202327'); g.addColorStop(1, '#0A0B0C'); c.fillStyle = g; c.fillRect(x, y, q, q) }
  return `url(${t.toDataURL()})`;
}
function build() {
  const c = shown = S.ca();
  if (!box) { document.head.append(el('style', '', css)); box = el('div', S.skin); box.id = 'board'; if (S.skin == 'amplifier') box.style.setProperty('--weave', weave()); document.body.append(box) }
  const dot = el('i'), word = el('span'), night = key('', S.mode);
  tiles = c.board.map(k => {
    const f = F[k], n = el('div', 'n'), b = el('b'), t = el('div', 't', el('div', 'h', el('span', '', T(get(f[0], c))), el('span', '', T(f[1]))), n, el('div', 'b', b));
    return { k, f, t, n, b, dp: k == 'st' || k == 'oil' ? (get(f[4], c) <= 60 ? 1 : 0) : get(f[2], c), lo: get(f[3], c), hi: get(f[4], c), was: null };
  });
  box.replaceChildren(
    el('div', 'top', key(`${c.t} ${T(c.m)}`, S.cars), key(el('span', '', dot, word), () => L()?.open()), night),
    el('div', 'g', ...tiles.map(x => x.t)),
    el('div', 'tabs', ...['Спидометр', 'Зарядка', 'Статистика', 'Приборы'].map((n, i) => key(T(n), () => i < 3 && close(i), i == 3))));
  Object.assign(box, { word, night });
}
function draw() {
  if (S.ca() !== shown) build();
  const l = L(), s = l ? l.view() : null, isNight = document.body.classList.contains('night');
  const w = l ? l.status() : 'Демо', d = T(isNight ? 'День' : 'Ночь');
  if (box.word.textContent !== w) box.word.textContent = w; if (box.night.textContent !== d) box.night.textContent = d;
  box.classList.toggle('off', !!l && !l.good());
  for (const x of tiles) {
    let v = s ? x.k == 'p' && !s.hasP ? null : s[x.k] : x.f[5]; if (!Number.isFinite(v)) v = null;
    /* мощность батареи — как на «Спидометре»: в батарею плюс и влево, из батареи минус и вправо */
    let t = v == null ? '---' : (x.k == 'p' ? -v : v).toFixed(x.dp); if (/^-[0.]+$/.test(t)) t = t.slice(1); if (x.k == 'p' && v != null && +t > 0) t = '+' + t;
    if (t !== x.was) { x.was = t; if (S.skin == 'amplifier') x.n.innerHTML = seven(t); else x.n.textContent = t.replace('---', '—').replace('-', '−') }
    const at = q => lim((q - x.lo) / (x.hi - x.lo), 0, 1) * 100, zero = at(0), e = v == null ? zero : at(v);
    x.b.style.left = Math.min(zero, e) + '%'; x.b.style.width = Math.abs(e - zero) + '%';
    const heat = /^(st|oil|tavg|tmin|tmax)$/.test(x.k) && v != null && v >= x.hi * .8;
    x.t.className = 't' + (v == null ? ' none' : heat ? ' warn' : /^(p|rp|rt|cons)$/.test(x.k) && +v.toFixed(0) < 0 || x.k == 'reg' ? ' in' : '');
  }
}
const top = () => box?.style.setProperty('--top', (L()?.top() || 0) + 'px');
function open() {
  if (B.on) return;
  B.on = true; build(); document.body.classList.add('board'); L()?.tab(3); L()?.board(true);
  draw(); top(); clearInterval(timer); timer = setInterval(draw, 100);
}
function close(i) { B.on = false; clearInterval(timer); document.body.classList.remove('board'); L()?.board(false); S.go(i, 1); L()?.tab(i) }
addEventListener('resize', () => { if (B.on) { top(); setTimeout(top, 400) } });
const B = window.BOARD = { on: false, open, init(o) { S = o; if (L()?.board0 || new URLSearchParams(location.search).get('s') == 3) open() } };
})();

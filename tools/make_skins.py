"""Собирает экраны приложения из утверждённых макетов design/*.html.
Вид не меняется: подменяются только источники чисел. Каждая замена обязана найтись ровно один раз."""
import re, pathlib
R = pathlib.Path(__file__).resolve().parent.parent
OUT = R / 'app/src/main/assets'

CARS = (R / 'design/cars.js').read_text('utf-8')
for f in ('amplifier.html', 'horizon.html', 'fighter.html'):          # список машин — один на все файлы
    q = R / 'design' / f; t = q.read_text('utf-8')
    n = re.sub(r'/\*CARS\*/.*?/\*END CARS\*/', lambda m: '/*CARS*/\n' + CARS + '/*END CARS*/', t, flags=re.S)
    if n != t: q.write_text(n, 'utf-8', newline='\n')

class S:
    def __init__(s, n): s.n = n; s.t = (R / 'design' / n).read_text('utf-8')
    def r(s, a, b, n=1):
        assert s.t.count(a) == n, (s.n, s.t.count(a), a[:110]); s.t = s.t.replace(a, b)
    def x(s, a, b):
        s.t, n = re.subn(a, lambda m: b, s.t, flags=re.S); assert n == 1, (s.n, n, a[:110])
    def common(s, skin, menu):
        s.x(r'<link rel="stylesheet" href="https://fonts[^>]*>\n', '')
        s.x(r'<meta name="claude:search"[^>]*>\n', '')
        s.r('<style>', '''<style>
@font-face{font-family:"Sofia Sans Condensed";src:url(fonts/SofiaSansCondensed.ttf);font-weight:100 900}
@font-face{font-family:Geologica;src:url(fonts/Geologica.ttf);font-weight:100 900}
''' + menu)
        s.r('<body>', '<body class="full">')
        s.r('</style></head>', 'main>nav{display:none!important}\n</style></head>')
        s.r('</main><script src="board.js"></script><script>{', '</main><script src="lang.js"></script><script src="live.js"></script><script src="board.js"></script><script>{\nLIVE.skin="%s";tr.dom(document.getElementById("list"));' % skin)
        s.r("const since=()=>'19.12';", "const since=()=>LIVE.since;")
        s.r("let run=!still&&!Q.has('t')", "let run=true")
        s.r("<span>${c.m}</span>", "<span>${tr(c.m)}</span>"); s.r("'Выбор машины'", "tr('Выбор машины')")
        if skin != 'horizon':                                          # все надписи на холсте идут через txt
            s.x(r"function txt\(c,s,x,y,z,col,al='center',(glow=0,)?w=\d+\)\{", re.search(r"function txt\([^)]*\)\{", s.t)[0] + "s=tr(s);")
    def save(s):
        assert 'http' not in re.sub(r'http://www\.w3\.org', '', s.t), s.n + ': осталась внешняя ссылка'
        OUT.mkdir(parents=True, exist_ok=True); (OUT / s.n).write_text(s.t, 'utf-8', newline='\n')

# ---------------------------------------------------------------- УСИЛИТЕЛЬ
a = S('amplifier.html')
a.common('amplifier', ':root{--menu:#0A0B0Cf2;--menut:#c9ced3}body.night{--menu:#0a0404f4;--menut:#d0604f}\n')
a.r('"Sofia Sans Condensed","Arial Narrow",sans-serif\'', '"Sofia Sans Condensed","Arial Narrow",sans-serif-condensed,sans-serif\'')
a.r("location.hash=='#night'", "localStorage.getItem('cc-mode')=='night'")
a.r("function set(m){mode=m;", "function set(m){mode=m;localStorage.setItem('cc-mode',m);")
a.x(r"function sim\(t\)\{.*?,st,oil\}\}", """const DC=()=>CA.dc;
function cells4(s){return{soc:LIVE.num(s.soc,0,3),u:LIVE.num(s.u,1,4),max:LIVE.num(s.max,DC(),DC()+1),min:LIVE.num(s.min,DC(),DC()+1),d:LIVE.num(s.d,0,3)}}
function sim(){const s=LIVE.view();if(s.reg!=null)REG=clamp(s.reg,0,RS);return{...s,...cells4(s),reg:LIVE.num(s.reg,0,3)}}""")
a.r("['soc','Заряд','%',2]", "['soc','Заряд','%',3]", 2)
a.r("num(c,s.v.toFixed(0),3,vx", "num(c,LIVE.num(s.v,0,3),3,vx")
a.r("num(c,sg(s.p),4,px", "num(c,s.hasP?sg(s.p):'----',4,px")
a.r("num(c,v.toFixed(i<2||t[3]<=60?DT:0),3", "num(c,LIVE.num(v,(i<2||t[3]<=60)&&!(v<=-10)?DT:0,3),3")
a.x(r"function csim\(t\)\{.*?tc<CA\.cool\?1:2\}\}", """function csim(){const s=LIVE.view();return{...s,...cells4(s),on:s.charging,raw:s.soc??0,p:s.kw,bms:LIVE.num(s.bms,1,3),ein:LIVE.num(s.ein,1,3),ebat:LIVE.num(s.ebat,1,3),m:s.mode??-1}}""")
a.r("const s=csim(t),n=Math.floor(s.soc/100*N),lim=Math.round(LIM/100*N),run=n+", "const s=csim(),n=Math.round(s.raw/100*N),lim=N,run=!s.on?-1:n+")
a.r("mark(c,bx(lim));", "")
a.r("num(c,s.p.toFixed(s.p<99.95?1:0),3,KX", "num(c,LIVE.num(s.p,1,3),3,KX")
a.r("num(c,s.soc.toFixed(0),4,px", "num(c,s.soc,4,px")
# статистика: число знаков после точки и разрядов — из макета, значения — живые
a.r("live(c){OD.forEach(f=>num(c,f[1],f[3]", "live(c){const s=LIVE.view(),dp=f=>(f[1].split('.')[1]||'').length,val=(x,f)=>x==null?'-'.repeat(Math.min(3,f[3])):LIVE.num(x,dp(f),f[3]);OD.forEach((f,i)=>num(c,val(s.od?.[i],f),f[3]")
a.r("ST.forEach((g,i)=>g.forEach((f,j)=>num(c,f[1],f[3]", "ST.forEach((g,i)=>g.forEach((f,j)=>num(c,val(s.stats?.[PG*4+i]?.[j],f),f[3]")
a.r("L(c,f[0],x,y-10,24,'left')", "L(c,f[0].replace('19.12',LIVE.since),x,y-10,24,'left')")
# строка состояния вместо «Демо»
a.r("txt(c,'Демо',392,693,28,C.eng,'left')}", "}")
a.r("const tone=k=>", """function tag(c){const on=LIVE.good(),col=on?C.led:C.warn;c.beginPath();c.arc(402,684,7,0,7);c.fillStyle=col;c.shadowColor=col;c.shadowBlur=14*SC;c.fill();c.shadowBlur=0;txt(c,LIVE.status(),420,693,28,C.on,'left')}
const tone=k=>""")
a.r("button(c);carSwitch(c);if(GS", "button(c);carSwitch(c);tag(c);if(GS")
a.r("return openCars()}", "return openCars()}if(x<565)return LIVE.open();")
# сбои: в приложении только на стоянке, никогда при тревоге и обрыве; после остановки ждём хотя бы 5 секунд
a.r("performance.now()+14e3+Math.random()*16e3", "performance.now()+2e4+Math.random()*4e4")
a.r("&&!(cur==0&&spd(time)>=1))glitch()", "&&!LIVE.busy())glitch()")
a.r("function gstep(){GS=null;", "function gstep(){GS=null;if(G&&LIVE.busy()){G=null;plan()}")
a.r("function setCar(id,quiet){car=id;", "function setCar(id,quiet){if(quiet)LIVE.car=id;else if(!LIVE.setCar(id))return;car=id;")
a.r("try{if(!quiet)localStorage.setItem('cc-car',id)}catch{}", "")
a.r("let c0='tesla';try{c0=localStorage.getItem('cc-car')||c0}catch{}", "let c0=LIVE.car0;LIVE.own=[[()=>'Сбои: '+(gOn?'вкл':'выкл'),()=>$('gl').click()],[()=>'Показать сбой',()=>{LIVE.close();$('gnow').click()}]];")
a.r("const loop=t=>{", "const loop=t=>{LIVE.tab(cur);if(LIVE.busy())nextG=Math.max(nextG,performance.now()+5e3);")
a.r("time+=Math.min(.1,(t-last)/1000)", "time=(time+Math.min(.1,(t-last)/1000))%3600")
a.save()

# ---------------------------------------------------------------- ГОРИЗОНТ
h = S('horizon.html')
h.common('horizon', ':root{--menu:#EEF2F4f7;--menut:#0E151B}body.night{--menu:#070A0Df7;--menut:#E9EEF1}\n')
h.r("night=location.hash=='#night'", "night=localStorage.getItem('cc-mode')=='night'")
h.r("const flip=()=>{night=!night;", "const flip=()=>{night=!night;localStorage.setItem('cc-mode',night?'night':'day');")
h.x(r"const pwr=t=>\{.*?\};", "const pwr=()=>LIVE.view().p;")
h.x(r"const drive=t=>\{.*?,st,oil\}\};", "const drive=()=>{const s=LIVE.view();if(s.reg!=null)REG=clamp(s.reg,0,RS);return{...s,kw:s.hasP?sg(s.p):null,u:one(s.u),max:vol(s.max),min:vol(s.min),soc:s.soc==null?null:Math.round(s.soc),d:s.d,reg:s.reg==null?null:Math.round(s.reg),v:s.v==null?null:Math.round(s.v)}};\nconst one=x=>x==null?null:x.toFixed(1),vol=x=>x==null?null:x.toFixed(CA.dc);")
h.x(r"chg=t=>\{.*?tc<CA\.cool\?1:2\}\};", "chg=()=>{const s=LIVE.view();return{...s,raw:s.soc??0,soc:s.soc==null?null:Math.floor(s.soc),kw:s.kw==null?null:s.kw.toFixed(s.kw<99.95?1:0),max:vol(s.max),min:vol(s.min),u:one(s.u),ein:one(s.ein),ebat:one(s.ebat),bms:one(s.bms),m:s.mode??-1}};")
h.r("const k=e.dataset.k,v=", "const k=e.dataset.k,v=s[k]==null?'—':")
h.r("fx0(p,e,spd(t))", "fx0(p,e,LIVE.view().v??0)")
h.r("clamp(s[r.dataset.t]/TK[i][2],0,1)", "clamp((s[r.dataset.t]??0)/TK[i][2],0,1)")
h.r("el.batt.setAttribute('width',3*s.soc)", "el.batt.setAttribute('width',3*(s.soc??0))")
h.r("f=s.kw/KWP;", "f=Math.min(1.4,(s.kw??0)/KWP);if(!s.charging)return;")
h.r("el.sh.forEach((r,i)=>r.setAttribute('x',", "el.sh.forEach((r,i)=>r.setAttribute('x',!s.charging?-999:")
h.r("if(Math.abs(b-oldB)<.15)return;", "if(Math.abs(b-oldB)<.15&&REG===oldR)return;oldR=REG;")
h.r("col='',lastN=-1,oldB=0;", "col='',lastN=-1,oldB=0,oldR=-1;")
# разгон 0–100 измеряется по-настоящему
h.x(r"const T100s=.*?\n", "")
h.r("0–100 за ${T100s()} с", "")
h.r("T100=1.5+ +T100s();", "")
h.r("const a=time%45-T100;toast.style.opacity=a>0&&a<4?Math.min(1,a*4,(4-a)*2):0}", "const a=LIVE.toast();toast.style.opacity=a?a.o:0;if(a&&toast.textContent!=a.text)toast.textContent=a.text}")
# предел зарядки пока неизвестен, поэтому метки нет
h.x(r'<rect x="\$\{BX\+BW\*LIM/100-2\.5\}".*?\$\{lab\(\'Лимит 80 %\'.*?\)\}\n', '\n')
# надписи собраны строкой, переводим готовую разметку
h.x(r"svg\(2,'Статистика',mk3\(\)\)", "svg(2,'Статистика',mk3());tr.dom(list)")
h.r('Машина ${CA.t}, выбрать другую', 'Машина: ${CA.t}, выбрать другую')
h.r("const t=night?'День':'Ночь'", "const t=tr(night?'День':'Ночь')")
h.r("val('u',122,282", "val('u',tr.code=='ru'?122:134,282")
# статистика
h.r("function fx2(now){if(!t3)return;", """function live2(){const s=LIVE.view(),q=s.stats||[],z=q[0]||[],od=s.od||[],en=CA.en.map(i=>z[i]),tot=CA.tot.map(i=>z[i]);
  const vals=[od[0],od[1],...tot,...(PG?[4,5,6,7].map(i=>q[i]):[en,q[1],q[2],q[3]]).flatMap(g=>g||[null,null,null,null,null])];
  nums.forEach((n,i)=>{const v=vals[i];n.v=v??0;n.s=v==null?'—':n.sp?v.toFixed(0).replace(/\\B(?=(\\d{3})+$)/g,' '):v.toFixed(n.d);if(!t3&&n.e.textContent!==n.s)n.e.textContent=n.s});
  const sum=en.reduce((a,x)=>a+(x??0),0);let x=64;brs.forEach((b,i)=>{b.w=sum?Math.max(4,1460*(en[i]??0)/sum):0;b.e.setAttribute('x',x);x+=b.w+6;if(!t3)b.e.setAttribute('width',b.w)})}
function fx2(now){if(vis.has(2))live2();if(!t3)return;""")
h.r("if(a<1){s=", "if(a<1&&n.s!=='—'){s=")
# состояние вместо «Демо»
h.r("lab('Демо',384,686)", "'<g data-menu role=\"button\" tabindex=\"0\" aria-label=\"Связь и меню\"><rect x=\"366\" y=\"644\" width=\"150\" height=\"66\" fill=\"transparent\"/><circle data-dot cx=\"386\" cy=\"677\" r=\"7\"/><text data-tag x=\"402\" y=\"686\" font-size=\"26\" class=\"m\"></text></g>'")
h.r("[data-go],[data-mode],[data-car],[data-page]{cursor:pointer}", "[data-go],[data-mode],[data-car],[data-page],[data-menu]{cursor:pointer}")
h.r("const act=e=>{", "const act=e=>{if(e.target.closest('[data-menu]')){LIVE.open();return 1}")
h.r("const draw=force=>{", "const draw=force=>{const tg=LIVE.status(),dc=LIVE.good()?'var(--reg)':'var(--pow)';for(const s of S){const e=s.querySelector('[data-tag]');if(e.textContent!==tg)e.textContent=tg;s.querySelector('[data-dot]').style.fill=dc}")
h.r("function setCar(id,first){const k=cur;car=id;PG=0;", "function setCar(id,first){if(first)LIVE.car=id;else if(!LIVE.setCar(id))return;const k=cur;car=id;PG=0;")
h.r("try{localStorage.setItem('cc-car',id)}catch{}", "")
h.r("let c0='tesla';try{c0=localStorage.getItem('cc-car')||c0}catch{}", "let c0=LIVE.car0;LIVE.own=[[()=>'Эффекты: '+(fx?'вкл':'выкл'),()=>$('fx').click()]];")
h.r("const loop=t=>{", "const loop=t=>{LIVE.tab(cur);")
h.save()

# ---------------------------------------------------------------- ИСТРЕБИТЕЛЬ: макет сам берёт данные из LIVE, если он есть
f = S('fighter.html')
f.common('fighter', ':root{--menu:#1B2626f7;--menut:#EDEBDD}body.night{--menu:#0d0504f7;--menut:#E87456}\n')
f.save()
(OUT / 'board.js').write_text((R / 'design/board.js').read_text('utf-8'), 'utf-8', newline='\n')
# каждая надпись меню и состояния связи обязана быть в словаре
D = (OUT / 'lang.js').read_text('utf-8')
for src in re.findall(r'[A-Z_]+\("([^"]*[а-я][^"]*)"\)', (R / 'core/src/main/kotlin/carboncan/core/Sessions.kt').read_text('utf-8')) + re.findall(r"tr\('([^']+)'\)|[A-Z]+: '([^']*[а-я…][^']*)'", (OUT / 'live.js').read_text('utf-8')):
    k = src if isinstance(src, str) else src[0] or src[1]
    assert f"'{k}': [" in D, 'нет перевода: ' + k
print('готово:', *(f'{p.name} {p.stat().st_size}' for p in sorted(OUT.glob('*.html'))))

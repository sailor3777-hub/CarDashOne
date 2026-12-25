"""Касания и правила экранов: приложение подменено заглушкой CCN, страница работает в Edge в реальном времени."""
import json,pathlib,shutil,subprocess,sys,tempfile
from concurrent.futures import ThreadPoolExecutor
sys.stdout.reconfigure(encoding='utf-8')
R=pathlib.Path(__file__).resolve().parent.parent;W=pathlib.Path(tempfile.mkdtemp());shutil.copytree(R/'app/src/main/assets',W/'a')
EDGE=r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
st={p.stem:json.loads(p.read_text('utf-8')) for p in (R/'core/build/ui-states').glob('*.json')}
PRE='''<script>localStorage.clear();const calls=[];let refuse=false;
window.CCN=new Proxy({},{get:(_,n)=>(...a)=>{calls.push([n,...a]);return n=='info'?JSON.stringify({car:'tesla',since:'19.12',allowed:true}):n=='devices'?JSON.stringify([{name:'vLinker',addr:'AA'}]):n=='setCar'?!refuse:n=='journal'?'ATI':undefined},has:()=>true});</script>'''
POST='''<script>(async()=>{const o={},ST=%s,A=%s;let cur=ST['tesla-0'],over={};const feed=setInterval(()=>push({...cur,...over}),50);
const until=async(f,ms=4000)=>{const e=performance.now()+ms;while(!f()&&performance.now()<e)await new Promise(r=>setTimeout(r,15));return !!f()},did=(n,...a)=>calls.some(c=>JSON.stringify(c)==JSON.stringify([n,...a]));
const L=document.getElementById('list'),P=A?[...L.querySelectorAll('canvas')]:null,page=i=>A?P[i]:L.children[i],menu=()=>document.getElementById('menu');
const tap=(i,what)=>{const X={tesla:.06,kona:.17,menu:.29,t0:.42,t1:.53,t2:.65,t3:.77,mode:.9};if(A){const r=page(i).getBoundingClientRect();page(i).dispatchEvent(new MouseEvent('click',{bubbles:true,clientX:r.left+r.width*X[what],clientY:r.top+r.height*.95}))}else page(i).querySelector({tesla:'[data-car]',menu:'[data-menu]',t0:'[data-go="0"]',t1:'[data-go="1"]',t2:'[data-go="2"]',t3:'[data-go="3"]',mode:'[data-mode]'}[what]).dispatchEvent(new MouseEvent('click',{bubbles:true}))};
const choose=id=>{tap(0,'tesla');const ok=document.getElementById('cars').classList.contains('on');document.querySelector(`[data-pick=${id}]`).click();return ok&&!document.getElementById('cars').classList.contains('on')};const at=i=>until(()=>Math.abs(L.scrollLeft/L.clientWidth-i)<.01);
try{await until(()=>LIVE.s.phase);over={v:0};await until(()=>LIVE.s.v===0);
tap(0,'t1');o.tab=await at(1)&&await until(()=>did('setTab',1));tap(1,'t0');await at(0);
refuse=true;o.picker=choose('kona');o.refusedStays=LIVE.car==='tesla';refuse=false;
choose('kona');o.kona=did('setCar','kona')&&LIVE.car==='kona'&&LIVE.s.v===undefined;push(ST['tesla-0']);o.staleIgnored=LIVE.s.v===undefined;
cur=ST['kona-0'];o.konaLive=await until(()=>LIVE.s.car==='kona');o.others=true;for(const c of['id4','song','tang','n7','ford','nammi']){choose(c);cur=ST[c+'-0'];o.others=o.others&&did('setCar',c)&&await until(()=>LIVE.s.car===c&&LIVE.view().v!=null)}over={};for(const c of['z009','z8x','z9x']){choose(c);cur=ST[c+'-0'];o.others=o.others&&did('setCar',c)&&await until(()=>LIVE.s.car===c&&LIVE.view().soc!=null&&LIVE.view().hasP&&LIVE.view().v==null)}over={v:0};choose('tesla');cur=ST['tesla-0'];await until(()=>LIVE.s.car==='tesla');
/* вторая страница статистики: повторное касание вкладки листает туда и обратно */
tap(0,'t2');await at(2);await new Promise(r=>setTimeout(r,300));const look=()=>A?(p=>p.getContext('2d').getImageData(p.width*.9|0,p.height*.1|0,p.width*.08|0,p.height*.07|0).data.join())(page(2)):String(page(2).textContent.includes('Sleep current'));
const pg=look();tap(2,'t2');o.page2=await until(()=>look()!==pg);tap(2,'t2');o.page1=await until(()=>look()===pg);tap(2,'t0');await at(0);
/* «Приборы»: поверх остальных, экран поворачивается, опрос переключается; меню и возврат работают */
over={v:0,p:-40};const BX=()=>document.getElementById('board'),cell=n=>[...BX().querySelectorAll('.t')].find(t=>t.textContent.includes(n));calls.length=0;tap(0,'t3');o.board=BOARD.on&&did('board',true)&&did('setTab',3)&&BX().querySelectorAll('.t').length===12&&getComputedStyle(L).width!==innerWidth+'px'&&L.clientWidth===0;
await new Promise(r=>setTimeout(r,400));o.boardKeepsTab=calls.filter(c=>c[0]==='setTab').length===1;o.boardIn=await until(()=>cell('Батарея').classList.contains('in'));if(!document.querySelector('#board.amplifier'))o.boardSign=await until(()=>cell('Батарея').querySelector('.n').textContent==='+40');
BX().querySelectorAll('.top button')[0].click();document.querySelector('[data-pick=z009]').click();cur=ST['z009-0'];o.boardCar=await until(()=>BX().querySelectorAll('.t').length===10);BX().querySelectorAll('.top button')[0].click();document.querySelector('[data-pick=tesla]').click();cur=ST['tesla-0'];await until(()=>LIVE.s.car==='tesla'&&LIVE.s.v===0&&BX().querySelectorAll('.t').length===12);
BX().querySelectorAll('.top button')[1].click();o.boardMenu=menu().classList.contains('on');LIVE.close();
BX().querySelectorAll('.tabs button')[1].click();o.boardBack=!BOARD.on&&did('board',false)&&await at(1)&&await until(()=>did('setTab',1));await new Promise(r=>setTimeout(r,200));tap(1,'t0');await at(0);over={v:0};
tap(0,'menu');o.menu=menu().classList.contains('on')&&menu().textContent.includes('Адаптер')&&getComputedStyle(menu().querySelector('p')).display==='block';
[...menu().querySelectorAll('button')].find(b=>b.textContent==='vLinker').click();o.connect=did('connect','AA');[...menu().querySelectorAll('button')].find(b=>b.textContent==='Deutsch').click();o.lang=did('lang','de');
over={v:60};o.menuClosesMoving=await until(()=>!menu().classList.contains('on'));tap(0,'menu');o.markerMoving=did('marker')&&!menu().classList.contains('on');
/* знак: в батарею плюс, из батареи минус; сбой только на стоянке */
if(!A){const kw=()=>L.children[0].querySelector('[data-k=kw]').textContent,run=()=>+L.children[0].querySelector('[data-halo]').getAttribute('cx');over={v:60,p:-40};o.signIn=await until(()=>kw()==='+40'&&run()<800);over={v:60,p:40};o.signOut=await until(()=>kw()==='−40'&&run()>800)}
o.busyMoving=await (over={v:30,p:20},until(()=>LIVE.s.v===30))&&LIVE.busy();over={v:0,p:1};o.freeStanding=await until(()=>LIVE.s.v===0)&&!LIVE.busy();over={v:null,p:1,charging:false};o.busyUnknown=await until(()=>LIVE.s.v===null)&&LIVE.busy();over={v:0};
tap(0,'mode');o.night=document.body.classList.contains('night')&&localStorage.getItem('cc-mode')==='night';tap(0,'mode');
over={v:0};await until(()=>LIVE.s.v===0);await new Promise(r=>setTimeout(r,150));clearInterval(feed);const t0=performance.now();let v=0;const ramp=setInterval(()=>{v=Math.min(110,(performance.now()-t0)/1000*50);push({...cur,v,p:90})},50);
o.toast=await until(()=>LIVE.toast(),5000);o.time=LIVE.toast()?.text;clearInterval(ramp);
o.goesStale=await until(()=>LIVE.view().v==null&&!LIVE.view().hasP,4000);}catch(e){o.error=String(e.stack)}
console.log('RESULT'+JSON.stringify(o))})()</script></body>'''
def run(sk):
    t=(W/'a'/f'{sk}.html').read_text('utf-8').replace('<script src="live.js">',PRE+'<script src="live.js">').replace('</body>',POST%(json.dumps(st),'false' if sk=='horizon' else 'true'))
    f=W/'a'/f'{sk}-t.html';f.write_text(t,'utf-8')
    p=subprocess.Popen([EDGE,'--headless=new','--disable-gpu','--enable-logging=stderr','--allow-file-access-from-files',f'--user-data-dir={W/sk}','--window-size=1200,540','--remote-debugging-port=0',f.as_uri()],stderr=subprocess.PIPE,stdout=subprocess.DEVNULL)
    import threading;k=threading.Timer(60,p.kill);k.start();bad=[]
    try:
        for b in p.stderr:
            l=b.decode('utf-8','replace')
            if 'Uncaught' in l:bad.append(l.strip()[:300])
            if 'RESULT{' in l:return sk,l[l.index('RESULT')+6:l.rindex('}')+1],bad
        return sk,'{"error":"нет ответа"}',bad
    finally:k.cancel();p.kill()
ok=True
with ThreadPoolExecutor(2) as ex:
    for sk,r,bad in ex.map(run,('amplifier','horizon','fighter')):
        r=r.replace('\\"','"') if '\\"' in r else r;print(sk,r,*bad);ok&='false' not in r and 'error' not in r and not bad
print('ИТОГ:','всё прошло' if ok else 'ЕСТЬ СБОИ');sys.exit(not ok)

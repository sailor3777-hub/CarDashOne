"""Снимки экранов приложения на данных из тестов ядра (core/build/ui-states)."""
import json,os,pathlib,shutil,subprocess,sys,tempfile
from concurrent.futures import ThreadPoolExecutor
from PIL import Image
sys.stdout.reconfigure(encoding='utf-8')
R=pathlib.Path(__file__).resolve().parent.parent;W=pathlib.Path(tempfile.mkdtemp());OUT=pathlib.Path(sys.argv[1]);LANG=([a[7:] for a in sys.argv if a.startswith('--lang=')]+['ru'])[0];sys.argv=[a for a in sys.argv if a[:2]!='--'];OUT.mkdir(parents=True,exist_ok=True)
shutil.copytree(R/'app/src/main/assets',W/'a')
EDGE=r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
st={p.stem:json.loads(p.read_text('utf-8')) for p in (R/'core/build/ui-states').glob('*.json')}
none={'car':'tesla','phase':'SILENT','text':'Машина молчит. Проверьте кабель, зажигание и выбор машины','since':'19.12','demo':False,'stats':[],'od':[]}
jobs=[(sk,n,int(n[-1]),n.split('-')[0],n in('kona-1','id4-2','song-0') if sk[0]=='a' else n in('tesla-1','id4-0')if sk[0]=='h' else n in('tesla-2','kona-1','tang-0'),st[n],'') for sk in('amplifier','horizon','fighter') for n in sorted(st)]
jobs+=[(sk,'none',0,'tesla',False,none,'') for sk in('amplifier','horizon','fighter')]+[(sk,'cars',0,'id4',False,st['id4-0'],'openCars();') for sk in('amplifier','horizon','fighter')]+[(sk,'menu',0,'tesla',False,{**st['tesla-0'],'text':'Связь есть','adapter':'ELM327 v1.5','volt':14.1,'rate':412,'loss':0.4,'fast':True,'v':0},'LIVE.open();') for sk in('amplifier','horizon','fighter')]
jobs+=[(sk,'page2',2,'tesla',False,st['tesla-2'],"document.querySelectorAll('#list [data-go=\"2\"]')[2]?.dispatchEvent(new MouseEvent('click',{bubbles:true}));const cv=document.querySelectorAll('#list canvas')[2];if(!document.querySelector('#list [data-go]')){const r=cv.getBoundingClientRect();cv.dispatchEvent(new MouseEvent('click',{bubbles:true,clientX:r.left+r.width*.5,clientY:r.top+r.height*.5}))}") for sk in('amplifier','horizon','fighter')]
if len(sys.argv)>2:jobs=[j for j in jobs if j[0] in sys.argv[2:]]
def shot(j):
    sk,n,tab,car,night,s,extra=j
    if n=='cars':extra="document.getElementById('car').click()"
    t=(W/'a'/f'{sk}.html').read_text('utf-8')
    t=t.replace('<script src="live.js">',f"<script>localStorage.setItem('cc-mode','{'night' if night else 'day'}');addEventListener('error',e=>console.log('JSERR '+e.message+' '+e.lineno))</script><script src=\"live.js\">")
    t=t.replace('</body>',f"<script>const ST={json.dumps(s)};push(ST);setInterval(()=>push(ST),100);setTimeout(()=>{{{extra}}},900);setInterval(()=>{{const m=[...tr.miss];tr.miss.clear();for(const e of document.querySelectorAll('#list text,#cars span,#menu button:not([lang]),#menu h2'))if(tr.code!='ru'&&/[А-Яа-яЁё]/.test(e.textContent))m.push(e.textContent);if(m.length)console.log('JSERR нет перевода: '+m.join(' | '))}},1200)</script></body>")
    f=W/'a'/f'{sk}-{n}.html';f.write_text(t,'utf-8');o=OUT/f'{sk}-{n}.png'
    r=subprocess.run([EDGE,'--headless=new','--disable-gpu','--enable-logging=stderr','--allow-file-access-from-files',f'--user-data-dir={W/(sk+n)}','--virtual-time-budget=4000','--window-size=1200,540',f'--screenshot={o}',f'{f.as_uri()}?s={tab}&car={car}&lang={LANG}'],capture_output=True,timeout=90)
    err=[l for l in r.stderr.decode('utf-8','replace').splitlines() if 'JSERR' in l or 'Uncaught' in l]
    return sk,n,err,o
with ThreadPoolExecutor(4) as ex:res=list(ex.map(shot,jobs))
for sk in('amplifier','horizon','fighter'):
    if not any(k==sk for k,*_ in res):continue
    im=[(n,Image.open(o).convert('RGB').resize((800,360))) for k,n,_,o in res if k==sk];c=Image.new('RGB',(1600,360*((len(im)+1)//2)))
    for i,(_,x) in enumerate(im):c.paste(x,(800*(i%2),360*(i//2)))
    c.save(OUT/f'sheet-{sk}.png');print(sk,[n for n,_ in im])
print('ошибок JS:',sum(bool(e) for _,_,e,_ in res),*[(k,n,e[0][-160:]) for k,n,e,_ in res if e])
shutil.rmtree(W,ignore_errors=True)

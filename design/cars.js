/* Машины: один список на оба скина. Правится здесь, tools/make_skins.py вставляет его в макеты.
   demo: [рекуперация, шкала рекуперации, шкала мощности, предел демо, масса, ячеек, знаков у температуры, мощность зарядки]
   t: третий и четвёртый столбик: [подпись, вторая строка, предел, коротко, длинно]
   stats: [подпись, число для макета, единица]; в первой группе en — DC/AC/рекуперация, tot — заряд/разряд
   board: что показывает вкладка «Приборы», подписи и шкалы — в board.js
   групп по четыре на страницу: у кого их восемь, у того в статистике две страницы */
const KF=[[0,0],[1.5,0],[9,108],[14,112],[21,38],[24,38],[30,134],[34,130],[43,0],[45,0]],KS=[[0,0],[1.5,0],[11,108],[15,112],[22,40],[25,40],[33,128],[36,126],[43.5,0],[45,0]];
const own=(a,b)=>[['Charge total',a,'kWh'],['Discharge total',b,'kWh'],['DC since 19.12','312.5','kWh'],['AC since 19.12','486.1','kWh'],['Regen since 19.12','205.3','kWh']];
const cells=(a,b,d,i,j)=>[['Cell volt max',a,'V'],['Cell volt min',b,'V'],['Cell imbalance',d,'mV'],['Cell volt max brick id',i,''],['Cell volt min brick id',j,'']];
const CARS={
tesla:{board:['min','max','tavg','reg','rp','rt','st','oil','cons','p','dis','u'],n:'TESLA',t:'Tesla',m:'Model 3 и Y',demo:[68,85,300,290,1900,96,1,168],ticks:[-80,-40,0,25,50,100,200,300],kwx:1390,rx:208,dc:3,k:KF,v:3.852,cv:s=>3.3+.0085*s,kwh:.75,tc:31,cool:42,
 kw:s=>s<30?168:168-(s-30)*2.4,hot:w=>[64+6*w,52+3*w],hotc:k=>[38+22*k,34+14*k],t34:[['Статор','',150,'Статор','Статор'],['Масло','',150,'Масло','Масло']],five:['ein','От зарядки','кВт·ч'],lamps:[0,1,2],dg:[6,4,4,4,6,4,4,4],en:[0,1,2],tot:[3,4],
 od:[['Odometer','84210','km'],['Discharge cycles','225.8','']],
 stats:[[['DC Charge Total','3120.4','kWh'],['AC Charge Total','8410.7','kWh'],['Regen Total','4875.2','kWh'],['Charge total','16406.3','kWh'],['Discharge total','16120.6','kWh']],
  [['Nominal Full Pack','71.4','kWh'],['Nominal remaining','51.6','kWh'],['Energy buffer','3.2','kWh'],['SOC','71.0','%'],['SOC Expected','70.6','%']],cells('3.855','3.848','7','73','38'),
  [['CAC max','205.8','Ah'],['CAC min','203.4','Ah'],['CAC imbalance','2.4','Ah'],['CAC max brick ID','12',''],['CAC min brick ID','57','']],
  [['Drive total','12480.5','kWh'],['Charge cycles','229.8',''],['Usable','48.4','kWh'],['Full pack when new','75.0','kWh'],['Max charge power','145.0','kW']],
  [['BMS SOC UI','72.6','%'],['BMS SOC min','72.3','%'],['BMS SOC max','73.1','%'],['BMS SOC avg','72.9','%'],['SOH','95.2','%']],
  [['Cell temp max','31.0','°C'],['Cell temp min','28.5','°C'],['Cell temp avg','29.8','°C'],['Cell volt avg','3.852','V'],['CAC avg','204.6','Ah']],
  [['Sleep current','-203','mA'],['DC-DC output volt','13.60','V'],['DC-DC input volt','369.8','V'],['DC-DC current','18.5','A'],['Pack voltage','369.8','V']]]},
kona:{board:['min','max','tavg','reg','soc','d','st','oil','cons','p','dis','u'],n:'HYUNDAI',t:'Hyundai',m:'Kona 64',demo:[90,100,200,160,1760,98,0,75],ticks:[-100,-50,0,25,50,100,150,200],kwx:1306,rx:208,dc:2,step:.02,k:KS,v:3.852,cv:s=>3.3+.0085*s,kwh:.64,tc:24,cool:38,
 kw:s=>s<40?75:s<57?75-(s-40)*1.1:s<72?56-(s-57)*1.3:36-(s-72)*1.3,hot:w=>[64+6*w,52+3*w],hotc:k=>[38+22*k,34+14*k],t34:[['Мотор','',150,'Мотор','Мотор'],['Инверт.','',150,'Инверт.','Инвертор']],five:['bms','SOC BMS','%'],lamps:[0,2],dg:[6,4,4,6],en:[2,3,4],tot:[0,1],
 od:[['Odometer','71350','km'],['Discharge cycles','226.7','']],
 stats:[own('14820.4','14510.7'),[['Full Pack est.','61.4','kWh'],['Remaining est.','43.6','kWh'],['SOH','96.0','%'],['SOC','71.0','%'],['SOC BMS','67.8','%']],cells('3.84','3.82','20','41','17'),
  [['Charge total','41600.3','Ah'],['Discharge total','40760.1','Ah'],['Min deterioration','95.2','%'],['Max det. cell ID','23',''],['Min det. cell ID','64','']]]},
id4:{board:['min','max','tavg','reg','soc','d','st','oil','cons','p','dis','u'],n:'VW',t:'VW',m:'ID.4',demo:[110,120,250,150,2120,96,1,125],ticks:[-100,-50,0,25,50,100,150,250],kwx:1400,rx:246,dc:3,k:KS,v:3.852,cv:s=>3.3+.0085*s,kwh:.77,tc:27,cool:40,
 kw:s=>s<30?125:125-(s-30)*1.5,hot:()=>[27.5,30],hotc:(k,c)=>[c-(c<40?3.5:11.5),c-1],t34:[['Охл.','вход',60,'Вход','Охл. вход'],['Охл.','выход',60,'Выход','Охл. выход']],five:['bms','SOC BMS','%'],lamps:[0,2],dg:[6,4,4,4],en:[2,3,4],tot:[0,1],
 od:[['Odometer','41200','km'],['SOH','94.0','%']],
 stats:[own('9120.5','8870.2'),[['SOC','71.0','%'],['SOC BMS','69.8','%'],['Charge limit','297.5','A'],['Discharge limit','480.0','A'],['PTC heater','0.0','A']],cells('3.855','3.847','8','41','17'),
  [['Coolant in','27.5','°C'],['Coolant out','30.0','°C'],['Pump','45','%'],['DC-DC volt','14.2','V'],['DC-DC current','22.0','A']]]},
song:{board:['min','max','tmin','tmax','soc','d','st','oil','cons','p','v','u'],n:'BYD',t:'BYD',m:'Song Plus',demo:[90,100,200,150,1950,126,0,110],ticks:[-100,-50,0,25,50,100,150,200],kwx:1306,rx:208,dc:3,k:KS,v:3.31,cv:s=>3.2+.002*s,kwh:.72,tc:24,cool:38,
 kw:s=>s<50?110:110-(s-50)*2.2,hot:()=>[30,2],hotc:(k,c)=>[c-1.3,2],t34:[['Средн.','',60,'Средн.','Т средняя'],['Разбр.','',20,'Разбр.','Разброс Т']],five:['bms','SOC BMS','%'],lamps:[],dg:[6,4,4,6],en:[2,3,4],tot:[0,1],
 od:[['Odometer','28400','km'],['Full charges','61','']],
 stats:[own('5210.0','5040.0'),[['SOC','71.0','%'],['SOC BMS','67.8','%'],['Pack temp avg','30','°C'],['Temp spread','2','°C'],['Charge sessions','212','']],
  [['Cell volt max','3.314','V'],['Cell volt min','3.308','V'],['Cell imbalance','6','mV'],['Cell volt avg','3.311','V'],['Pack voltage','417.0','V']],
  [['Charge total','12900','Ah'],['Discharge total','12480','Ah'],['Capacity now','146.4','Ah'],['Capacity new','150.0','Ah'],['Capacity left','97.6','%']]]},
};
/* Родственные BYD: те же параметры, что у Song Plus. Число ячеек, масса и кривая зарядки нужны только макету. */
const kin=(volt,x)=>{const s=CARS.song,st=s.stats.map(g=>g.map(f=>[...f]));st[2][4][1]=volt;st[3][2][1]='166.0';st[3][3][1]='170.0';return{...s,ticks:[-200,-100,0,50,100,200,300,400],stats:st,...x}};
CARS.tang=kin('662.2',{m:'Tang 2022',demo:[150,200,400,380,2600,200,0,170],kwh:1.09,kw:s=>s<50?170:170-(s-50)*2.6});
CARS.n7=kin('556.1',{n:'DENZA',t:'Denza',m:'N7 2024',demo:[150,200,400,390,2440,168,0,150],kwh:.91,kw:s=>s<50?150:150-(s-50)*2.4});
CARS.ford={...CARS.id4,n:'FORD',t:'Ford',m:'Explorer EV',demo:[110,120,250,250,2391,96,1,135],kw:s=>s<30?135:135-(s-30)*1.6};
/* Zeekr: скорости и пробега в источниках нет, на их местах прочерки. */
const zeekr=(m,volt,cells,x)=>({...CARS.song,board:['min','max','tmin','tmax','soc','d','st','oil','p','u'],n:'ZEEKR',t:'Zeekr',m,v:3.852,cv:s=>3.3+.0085*s,tc:27,cool:40,dg:[6,4,4,4],od:[['Odometer','28400','km'],['SOH','94.0','%']],
 stats:[own('5210.0','5040.0'),[['SOC','71.0','%'],['SOC BMS','69.7','%'],['SOH','94.0','%'],['Pack temp avg','30','°C'],['Temp spread','2','°C']],
  [['Cell volt max','3.855','V'],['Cell volt min','3.849','V'],['Cell imbalance','6','mV'],['Cell volt avg','3.852','V'],['Pack voltage',volt,'V']],
  [['Pack current','12.0','A'],['Cells in series',cells,''],['Cell temp max','31','°C'],['Cell temp min','29','°C'],['12 V battery','14.1','V']]],...x});
CARS.z009=zeekr('009','423.7','110',{demo:[150,200,400,400,2830,110,0,200],ticks:[-200,-100,0,50,100,200,300,400],kwh:1.16,kw:s=>s<50?200:200-(s-50)*3});
const SEAS={ticks:[-200,-100,0,100,200,400,600,800],kwh:.7,kw:s=>s<50?400:400-(s-50)*5.5};
CARS.z8x=zeekr('8X','847.4','220',{demo:[200,200,800,600,2740,220,0,400],...SEAS});
CARS.z9x=zeekr('9X','847.4','220',{demo:[200,200,800,600,3000,220,0,400],...SEAS});
/* Dongfeng Nammi 06, он же Vigo и Evolute i-JOY 2: только стандартный OBD. Ячеек и температур в нём нет, на их местах прочерки. */
CARS.nammi=zeekr('Nammi 06','317.8','96',{n:'DONGFENG',t:'Dongfeng',board:['v','soc','p','u','cons','aux'],demo:[70,100,200,135,1975,96,0,81],v:3.31,cv:s=>3.2+.002*s,tc:24,cool:38,kwh:.52,kw:s=>s<50?81:81-(s-50)*1.6});
/* страницы статистики */
let PG=0;const pages=()=>CA.stats.length/4,pageMark=()=>pages()>1?`${PG+1}/${pages()} ›`:'';
/* выбор машины: общий для обоих скинов */
const pick=document.createElement('div');pick.id='cars';pick.setAttribute('role','dialog');pick.setAttribute('aria-label','Выбор машины');
pick.innerHTML=Object.entries(CARS).map(([id,c])=>`<button data-pick="${id}"><b>${c.t}</b><span>${c.m}</span></button>`).join('');
document.body.append(pick);
const openCars=()=>{for(const b of pick.children)b.setAttribute('aria-pressed',b.dataset.pick==car);pick.classList.add('on');pick.querySelector('[aria-pressed=true]').focus({preventScroll:true})},shutCars=()=>pick.classList.remove('on');
pick.addEventListener('click',e=>{const b=e.target.closest('[data-pick]');shutCars();if(b&&b.dataset.pick!=car)setCar(b.dataset.pick)});
addEventListener('keydown',e=>{if(e.key=='Escape'&&pick.classList.contains('on')){shutCars();e.stopImmediatePropagation()}},true);

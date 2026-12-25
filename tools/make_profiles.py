"""Профили машин, которые надо опрашивать. Создаёт profiles/vw-id4.json, ford-explorer-ev.json, byd-*.json, zeekr-*.json и dongfeng-nammi-06.json."""
import copy,json,pathlib
R=pathlib.Path(__file__).resolve().parent.parent/'profiles'
def S(id,label,at,n=1,k=1,o=0,u='',signed=False,le=False,bit=None,when=None,ev='two-sources',need=None):
    d=dict(id=id,label=label,byte=at,len=n,scale=k,offset=o,unit=u,signed=signed,evidence=ev)
    if le:d['littleEndian']=True
    if bit is not None:d['bit']=bit
    if when:d['when']=when
    if need:d['need']=need
    return d
NOTE='byte = смещение от нуля в данных ответа после эха 62 и номера. Старший байт первым, если не указано littleEndian. Всё проверить на машине.'
B=lambda cmd,every,*s:dict(tx='17FC007B',rx='17FE007B',cmd=cmd,every=every,signals=list(s))
vw=dict(id='vw-id4',name='VW ID.4 (платформа MEB)',bus='CAN 29 bit, 500 kbit/s',note=NOTE,alive=[['mode',1],['mode',4],['mode',6]],requests=[
 B('221E3D',0,S('pack_current','Ток батареи, расход плюс',0,4,-.01,1500,'A')),
 B('221E3B',0,S('pack_voltage','Напряжение пака',0,2,.25,u='V')),
 B('22F40D',0,S('speed','Скорость',0,u='km/h')),
 B('227448',2000,S('mode','Режим: 0 стоянка, 1 езда, 4 AC, 6 DC',0)),
 B('22028C',5000,S('soc_bms','SOC BMS',0,k=.4,u='%'),S('soc','SOC на экране (пересчёт из BMS)',0,k=.4*51/46,o=-6.4,u='%')),
 B('221E33',2000,S('cell_vmax','Ячейка макс',0,2,1/4096,u='V'),S('cell_vmax_no','Ячейка макс, номер',3,ev='one-source')),
 B('221E34',2000,S('cell_vmin','Ячейка мин',0,2,1/4096,u='V'),S('cell_vmin_no','Ячейка мин, номер',3,ev='one-source')),
 B('221E0E',5000,S('cell_tmax','Температура ячеек макс',0,2,1/64,u='C')),
 B('221E0F',5000,S('cell_tmin','Температура ячеек мин',0,2,1/64,u='C')),
 B('22189D',5000,S('coolant_out','Охлаждение батареи, выход',0,2,1/64,u='C'),S('coolant_in','Охлаждение батареи, вход',2,2,1/64,u='C')),
 B('221E1B',5000,S('charge_limit_a','Предел тока заряда',0,2,.2,u='A')),
 B('221E1C',10000,S('discharge_limit_a','Предел тока разряда',0,2,.2,u='A')),
 B('221620',5000,S('ptc_a','Ток нагревателя',0,k=.25,u='A',ev='one-source')),
 B('22743B',10000,S('pump','Насос охлаждения',0,u='%')),
 B('221E32',10000,S('kwh_charged','Всего заряжено',8,4,1/8583.07123641215,u='kWh'),S('kwh_discharged_raw','Всего отдано (со знаком)',12,4,1/8583.07123641215,u='kWh',signed=True)),
 B('2250CE',60000,S('soh','SOH, только новые прошивки',0,2,.01,u='%',ev='one-source')),
 dict(tx='17FC00B9',rx='17FE00B9',cmd='22465B',every=10000,signals=[S('dcdc_a','Ток DC-DC',0,2,1/16,u='A')]),
 dict(tx='17FC00B9',rx='17FE00B9',cmd='22465D',every=10000,signals=[S('dcdc_v','Напряжение DC-DC',0,2,1/512,u='V')]),
 dict(tx='17FC0076',rx='17FE0076',cmd='22295A',every=60000,signals=[S('odometer','Пробег',0,3,u='km')])],
 sources=['https://github.com/spot2000/Volkswagen-MEB-EV-CAN-parameters','https://github.com/nickn17/evDash (CarVWID3)','https://github.com/dalathegreat/Battery-Emulator (MEB-BATTERY)','https://github.com/meatpiHQ/wican-fw (vw/ev_meb)'])
Y=lambda cmd,every,*s:dict(tx='7E7',rx='7EF',cmd=cmd,every=every,signals=list(s))
W=lambda *a,**k:S(*a,le=True,**k)
byd=dict(id='byd-song-plus',name='BYD Song Plus (EV и DM-i)',bus='CAN 11 bit, 500 kbit/s',broadcast=True,
 note=NOTE+' Song Plus в источниках нет: данные от Atto 3, Seal, Dolphin и общего списка с Seal U (экспортное имя Song Plus) до обновления 10.2024.',
 alive=[['car_on',130],['chg_state',3]],requests=[
 Y('220009',0,W('pack_current','Ток батареи, знак уточняется сам',0,2,k=.1,o=-500,u='A')),
 Y('220008',0,W('pack_voltage','Напряжение пака',0,2,u='V')),
 Y('220005',5000,S('soc','SOC на экране',0,u='%')),
 Y('22002D',2000,W('cell_vmax','Ячейка макс',0,2,k=.001,u='V',ev='uncertain')),
 Y('22002B',2000,W('cell_vmin','Ячейка мин',0,2,k=.001,u='V',ev='uncertain')),
 Y('220031',5000,S('cell_tmax','Температура ячеек макс',0,o=-40,u='C',ev='one-source')),
 Y('22002F',5000,S('cell_tmin','Температура ячеек мин',0,o=-40,u='C',ev='one-source')),
 Y('220032',5000,S('temp_avg','Температура средняя',0,o=-40,u='C')),
 Y('221FFC',10000,W('soc_bms','SOC BMS',0,2,k=.01,u='%'),W('ah_now','Ёмкость сейчас',2,2,k=.01,u='Ah')),
 Y('221FFD',10000,W('soc_bms','SOC BMS (батареи DM)',0,2,k=.01,u='%',ev='one-source'),W('ah_now','Ёмкость сейчас (батареи DM)',2,2,k=.01,u='Ah',ev='one-source')),
 Y('221FFE',60000,W('ah_new','Ёмкость новой',2,2,k=.01,u='Ah')),
 Y('220011',10000,W('kwh_charged','Всего заряжено',0,2,u='kWh',ev='one-source')),
 Y('220012',10000,W('kwh_discharged','Всего отдано',0,2,u='kWh',ev='one-source')),
 Y('22000F',10000,W('ah_charged','Всего заряжено',0,2,u='Ah',ev='one-source')),
 Y('220010',10000,W('ah_discharged','Всего отдано',0,2,u='Ah',ev='one-source')),
 Y('22000B',60000,W('sessions','Начато зарядок',0,2,ev='one-source')),
 Y('220004',60000,W('full_charges','Полных зарядок',0,2,ev='one-source'))],
 listen=[dict(id='151',every=0,signals=[S('speed','Скорость',0,u='km/h',ev='one-source')]),
  dict(id='323',every=3000,signals=[S('chg_state','Зарядка: 3 идёт',0,ev='one-source'),S('chg_ac','Зарядка от AC',3,bit=5,ev='one-source')]),
  dict(id='055',every=5000,signals=[S('car_on','Машина: 130 включена, 128 выключена',4,ev='one-source')]),
  dict(id='3D9',every=30000,signals=[S('odometer','Пробег',1,3,.1,u='km',le=True,when=[0,5],ev='one-source')])],
 sources=['https://github.com/openvehicles/Open-Vehicle-Monitoring-System-3 (vehicle_byd_atto3)','https://github.com/dalathegreat/Battery-Emulator (BYD-ATTO-3)','https://github.com/meatpiHQ/wican-fw (byd)'])
def kin(id,name,note,sure=(),drop=(),of=None):
    """Родственная машина (BYD, если не сказано иное): запросы те же. sure — номера, для которых машина прямо названа в источнике, остальное под вопросом."""
    p=copy.deepcopy(of or byd);p.update(id=id,name=name,note=NOTE+' '+note);p['requests']=[r for r in p['requests'] if r['cmd'] not in drop]
    for r in p['requests']+p.get('listen',[]):
        for s in r['signals']:s['evidence']='one-source' if r.get('cmd') in sure else 'uncertain'
    return p
tang=kin('byd-tang','BYD Tang EV 2022','Tang в источниках нет: всё взято от Atto 3, Seal и Dolphin, ни один запрос для Tang не подтверждён.',drop=('221FFD',))
n7=kin('byd-denza-n7','Denza N7 2024','Denza N7 названа в общем списке WiCAN (заряд, напряжение, ток, ёмкость) с оговоркой «до обновления 10.2024». Остальное от Atto 3.',
 sure=('220005','220008','220009','221FFC','221FFE'),drop=('221FFD',))
ford=kin('ford-explorer-ev','Ford Explorer EV (платформа MEB)','Блоки те же, что у VW ID.4: Explorer EV назван в списке MEB проекта WiCAN (заряд, режим, напряжение, ток, пробег), владельцы пишут, что профиль ID.4 подходит. Заряд по этой формуле у части владельцев на 1-2 % выше приборов. Остальное от ID.4.',
 sure=('22028C','227448','221E3B','221E3D','22295A'),of=vw)
ford['sources']=ford['sources']+['https://www.explorer-electric-forum.de/forum/thread/259-abrp-livedaten-verbinden/']
Q=lambda cmd,every,*s:dict(tx='1DD01635',rx='1EC6AE80',cmd=cmd,every=every,signals=list(s))
X=lambda *a,**k:S(*a,ev='uncertain',**k)
def zeekr(id,name,note):
    return dict(id=id,name=name,bus='CAN 29 bit, 500 kbit/s',note=NOTE+' Адрес и заряд от Zeekr 001 (WiCAN), остальные номера от батареи Geely SEA: Volvo EX30 и Zeekr 100 кВт·ч (Battery-Emulator). Скорости, пробега и признака зарядки в источниках нет. '+note,alive=[['contactor_open',0]],requests=[
     Q('224801',0,X('soc','SOC на экране (пересчёт из BMS)',0,2,1/470,-150/47,'%'),X('soc_bms','SOC BMS',0,2,1/500,u='%')),
     Q('224803',0,X('pack_voltage_raw','Напряжение пака без множителя: 0.01 В у батарей на 400 В, у 900 В не известно',0,2)),
     Q('224802',0,X('pack_current','Ток батареи, в источнике под вопросом, знак уточняется сам',0,2,.1,-1638,'A')),
     Q('224907',2000,X('cell_vmax','Ячейка макс',1,2,.001,u='V')),
     Q('224908',2000,X('cell_vmin','Ячейка мин',1,2,.001,u='V')),
     Q('22491A',2000,X('contactor_open','Плюсовой контактор: 0 замкнут, 1 разомкнут',0,bit=5)),
     Q('224945',5000,X('cell_tmax','Температура ячеек макс',1,2,.01,-50,'C')),
     Q('2249A1',5000,X('cell_tmin','Температура ячеек мин',1,2,.01,-50,'C')),
     Q('22491B',5000,X('temp_avg','Температура средняя',0,2,.01,-50,'C')),
     Q('22EE02',10000,X('aux_v','Питание блока батареи, сеть 12 В',0,2,.001,u='V')),
     Q('22489A',60000,X('soh','SOH',0,2,.01,u='%'))],
     sources=['https://github.com/meatpiHQ/wican-fw (vehicle_profiles/zeekr/zeekr-001.json)','https://github.com/dalathegreat/Battery-Emulator (GEELY-SEA-BATTERY)'])
zeekrs=(zeekr('zeekr-009','Zeekr 009','Платформа SEA, как у Zeekr 001, но сама 009 в источниках не названа.'),
 *(zeekr(f'zeekr-{m}x',f'Zeekr {m}X','Гибрид на платформе SEA-S, 900 В. Данных о ней нет, может не ответить ни один запрос.') for m in(8,9)))
for z in zeekrs[1:]:z['fallback']='obd-standard.json'
# Стандартный OBD (SAE J1979, режим 01): запасной путь, если машина не отвечает на свои запросы.
P=lambda cmd,every,*s:dict(cmd=cmd,every=every,signals=list(s))
std=dict(id='obd-standard',name='Стандартный OBD, режим 01',note='byte = смещение от нуля после эха 41 и номера. need = [байт, бит]: значение есть, только если бит поддержки равен 1. Спрашиваем только то, что блок сам назвал в ответе на 0100, 0120 и далее.',
 routes=[dict(tx='7DF',rx=['7E8','7E9','7EA','7EB']),dict(tx='18DB33F1',rx=['18DAF110','18DAF118'])],requests=[
 P('010D',0,S('speed','Скорость',0,u='km/h')),
 P('019A',0,S('pack_voltage','Напряжение тяговой батареи',2,2,1/64,u='V',need=[0,1]),S('pack_current','Ток тяговой батареи, знак уточняется сам',4,2,.1,u='A',signed=True,need=[0,2])),
 P('015B',5000,S('soc','Заряд тяговой батареи',0,k=100/255,u='%')),
 P('0142',10000,S('aux_v','Сеть 12 В',0,2,.001,u='V')),
 P('01B2',60000,S('soh','SOH',0,k=100/255,u='%')),
 P('01A6',60000,S('odometer','Пробег',0,4,.1,u='km')),
 P('010C',10000,S('engine_rpm','Обороты двигателя, только для лога',0,2,.25,u='rpm')),
 P('0105',30000,S('engine_t','Охлаждающая жидкость двигателя, только для лога',0,o=-40,u='C')),
 P('0146',30000,S('ambient_t','Воздух снаружи, только для лога',0,o=-40,u='C')),
 P('012F',60000,S('fuel','Топливо, только для лога',0,k=100/255,u='%'))],
 sources=['https://github.com/OBDb/SAEJ1979'])
# Своих запросов нет: в открытых источниках не названы ни адреса, ни номера. Появятся из журнала с машины — добавить в requests.
nammi=dict(id='dongfeng-nammi-06',name='Dongfeng Nammi 06 (Vigo, Evolute i-JOY второго поколения)',bus='CAN 11 bit, 500 kbit/s',note='Адреса и номера запросов этой машины в источниках не найдены, поэтому сразу спрашиваем стандартный OBD, режим 01. Что из него отдаст машина, не известно. Всё проверить на машине.',
 requests=[],fallback='obd-standard.json',sources=['https://www.drive2.ru/l/744589000525757033/ (числа с дилерского сканера, кодов запросов нет)','https://en.wikipedia.org/wiki/Nammi_06'])
if __name__=='__main__':
    for p in (vw,ford,byd,tang,n7,*zeekrs,nammi,std):(R/(p['id']+'.json')).write_text(json.dumps(p,ensure_ascii=False,indent=1),'utf-8',newline='\n')
    k=json.loads((R/'hyundai-kona-64.json').read_text('utf-8'))
    for r in k['requests']:
        g=r.pop('group',None)
        if g:r['every']=0 if g=='fast' else 2000 if r['tx']=='7B3' else 3000 if g=='medium' else 60000 if g=='cells' or r['tx']=='7C6' else 10000
    k['alive']=[['ignition',1],['charging',1]];(R/'hyundai-kona-64.json').write_text(json.dumps(k,ensure_ascii=False,indent=1),'utf-8',newline='\n')
    print('готово')

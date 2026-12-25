/* Языки: русский — исходный, ключ словаря — русская надпись. Подключается раньше live.js.
   tr(s) переводит целиком, иначе по частям через «, » и «: ». Непереведённое копится в tr.miss (проверяет tools/shots.py). */
(() => {
const B = window.CCN, code = B ? JSON.parse(B.info()).lang : new URLSearchParams(location.search).get('lang'), k = { de: 0, en: 1 }[code];
const D = {
/* единицы */
'В': ['V', 'V'], 'мВ': ['mV', 'mV'], 'кВт': ['kW', 'kW'], 'кВт·ч': ['kWh', 'kWh'], 'км/ч': ['km/h', 'km/h'], 'с': ['s', 's'],
/* вкладки и приборы */
'Спидометр': ['Tacho', 'Speed'], 'Зарядка': ['Laden', 'Charging'], 'Статистика': ['Statistik', 'Statistics'],
'Заряд': ['Ladung', 'Charge'], 'Пак': ['Pack', 'Pack'], 'Мощность': ['Leistung', 'Power'], 'Дельта': ['Delta', 'Delta'],
'Ячейка макс': ['Zelle max', 'Cell max'], 'Ячейка мин': ['Zelle min', 'Cell min'], 'Ячейки макс': ['Zellen max', 'Cells max'], 'Ячейки мин': ['Zellen min', 'Cells min'],
'Яч. макс': ['Zelle max', 'Cell max'], 'Яч. мин': ['Zelle min', 'Cell min'], 'Т яч. макс': ['T Zelle max', 'T cell max'], 'Т яч. мин': ['T Zelle min', 'T cell min'],
'Ячейки': ['Zellen', 'Cells'], 'макс': ['max', 'max'], 'мин': ['min', 'min'],
'Рекуп.': ['Reku', 'Regen'], 'Макс. рекуп.': ['Max. Reku', 'Max regen'], 'Макс. рекуперация': ['Max. Rekuperation', 'Max regen'],
'От зарядки': ['Vom Lader', 'From charger'], 'В батарею': ['In den Akku', 'To battery'],
'Статор': ['Stator', 'Stator'], 'Масло': ['Öl', 'Oil'], 'Мотор': ['Motor', 'Motor'], 'Инверт.': ['Inverter', 'Inverter'], 'Инвертор': ['Inverter', 'Inverter'],
'Охл.': ['Kühlm.', 'Coolant'], 'вход': ['Eingang', 'in'], 'выход': ['Ausgang', 'out'], 'Вход': ['Eingang', 'Inlet'], 'Выход': ['Ausgang', 'Outlet'], 'Охл. вход': ['Kühlm. Eing.', 'Coolant in'], 'Охл. выход': ['Kühlm. Ausg.', 'Coolant out'],
'Средн.': ['Mittel', 'Average'], 'Разбр.': ['Streuung', 'Spread'], 'Т средняя': ['T Mittel', 'T average'], 'Разброс Т': ['T Streuung', 'T spread'],
'ЗАРЯД': ['LADUNG', 'CHARGE'], 'ЗАРЯДКА': ['LADEN', 'CHARGING'], 'СКОРОСТЬ': ['TEMPO', 'SPEED'], 'МОЩНОСТЬ': ['LEISTUNG', 'POWER'], 'РЕК.': ['REKU', 'REG.'],
'РЕКУП.': ['REKU', 'REGEN'], 'ФОРСАЖ': ['BOOST', 'BOOST'], 'ОСТАТОК': ['RESERVE', 'RESERVE'], 'ПЕРЕГРЕВ': ['ZU HEISS', 'OVERHEAT'], 'НЕТ': ['AUS', 'OFF'],
'ДЕНЬ': ['TAG', 'DAY'], 'НОЧЬ': ['NACHT', 'NIGHT'], 'День': ['Tag', 'Day'], 'Ночь': ['Nacht', 'Night'], 'Model 3 и Y': ['Model 3 und Y', 'Model 3 and Y'],
/* вкладка «Приборы» */
'Приборы': ['Anzeigen', 'Gauges'], 'Т ячеек': ['T Zellen', 'Cell temp'], 'Задний мотор': ['Motor hinten', 'Rear motor'], 'Момент сзади': ['Drehm. hinten', 'Rear torque'], 'Расход': ['Verbrauch', 'Consumption'],
'Батарея': ['Akku', 'Battery'], 'Макс. отдача': ['Max. Abgabe', 'Max discharge'], 'Напряжение': ['Spannung', 'Voltage'], 'Скорость': ['Tempo', 'Speed'], 'Сеть 12 В': ['12-V-Netz', '12 V system'], 'Нм': ['Nm', 'Nm'], 'Вт·ч/км': ['Wh/km', 'Wh/km'],
/* состояние связи */
'Демо': ['Demo', 'Demo'], 'Связь': ['Online', 'Online'], 'Меню': ['Menü', 'Menu'], 'Ищу…': ['Suche…', 'Search…'], 'Спит': ['Schläft', 'Asleep'], 'Молчит': ['Stumm', 'Silent'], 'Обрыв': ['Getrennt', 'Lost'], 'Стоп': ['Stopp', 'Stop'], 'Адаптер': ['Adapter', 'Adapter'],
'Не подключено': ['Nicht verbunden', 'Not connected'], 'Подключаюсь к адаптеру': ['Verbinde mit dem Adapter', 'Connecting to the adapter'], 'Настраиваю адаптер': ['Adapter wird eingerichtet', 'Setting up the adapter'], 'Связь есть': ['Verbunden', 'Connected'],
'Машина молчит. Проверьте кабель, зажигание и выбор машины': ['Das Auto antwortet nicht. Bitte Kabel, Zündung und Fahrzeugauswahl prüfen', 'The car is not responding. Check the cable, the ignition and the selected car'],
'Машина выключена, опрос остановлен': ['Das Auto ist aus, die Abfrage ist angehalten', 'The car is off, polling has stopped'],
'В шине данные Tesla. Переключитесь на Tesla, запросы не отправлены': ['Auf dem Bus sind Tesla-Daten. Bitte auf Tesla umschalten, es wurden keine Anfragen gesendet', 'Tesla data found on the bus. Switch to Tesla, no requests were sent'],
'Адаптер не умеет длинные адреса, для этой машины нужен другой': ['Der Adapter unterstützt keine langen Adressen, für dieses Auto ist ein anderer nötig', 'This adapter does not support long addresses, this car needs a different one'],
'Адаптер не подтвердил молчаливый режим, слушать Tesla им нельзя': ['Der Adapter hat den stillen Modus nicht bestätigt und darf bei Tesla nicht mithören', 'The adapter did not confirm silent mode, so it must not be used to listen to a Tesla'],
'Связь с адаптером потеряна': ['Verbindung zum Adapter verloren', 'Connection to the adapter lost'],
/* меню */
'Закрыть': ['Schließen', 'Close'], 'Маркер': ['Marker', 'Marker'], 'Отключить': ['Trennen', 'Disconnect'], 'Разбудить опрос': ['Abfrage wecken', 'Wake polling'], 'Скин': ['Design', 'Skin'],
'Усилитель': ['Verstärker', 'Amplifier'], 'Горизонт': ['Horizont', 'Horizon'], 'Истребитель': ['Kampfjet', 'Fighter jet'], 'Журнал связи': ['Verbindungsprotokoll', 'Connection log'],
'Разрешить Bluetooth': ['Bluetooth erlauben', 'Allow Bluetooth'], 'Нет спаренных устройств. Включите Bluetooth и спарьте адаптер в настройках телефона.': ['Keine gekoppelten Geräte. Bluetooth einschalten und den Adapter in den Telefoneinstellungen koppeln.', 'No paired devices. Turn on Bluetooth and pair the adapter in the phone settings.'],
'Выберите адаптер': ['Adapter auswählen', 'Choose an adapter'], 'Демо: данные не с машины': ['Demo: Daten nicht vom Auto', 'Demo: data is not from the car'], 'кадров/с': ['Frames/s', 'frames/s'], 'потери': ['Verlust', 'loss'], 'переполнений': ['Überläufe', 'overflows'],
'простой адаптер: часть данных обновляется реже': ['einfacher Adapter: manche Daten werden seltener aktualisiert', 'basic adapter: some data updates less often'],
'Запись идёт': ['Aufnahme läuft', 'Recording'], 'Записывать лог': ['Log aufzeichnen', 'Record log'], '0–100 за': ['0–100 in', '0–100 in'],
'Сбои': ['Störungen', 'Glitches'], 'Показать сбой': ['Störung zeigen', 'Show a glitch'], 'Эффекты': ['Effekte', 'Effects'], 'вкл': ['ein', 'on'], 'выкл': ['aus', 'off'],
/* подписи для чтения с экрана */
'Выбор машины': ['Fahrzeugauswahl', 'Choose a car'], 'Связь и меню': ['Verbindung und Menü', 'Connection and menu'], 'День или ночь': ['Tag oder Nacht', 'Day or night'], 'Машина': ['Auto', 'Car'], 'выбрать другую': ['anderes wählen', 'choose another'],
'Вкладка Спидометр': ['Tab Tacho', 'Speed tab'], 'Вкладка Зарядка': ['Tab Laden', 'Charging tab'], 'Вкладка Статистика': ['Tab Statistik', 'Statistics tab'],
};
/* куски строк журнала */
const J = { 'нет ответа': ['keine Antwort', 'no response'], 'пусто': ['leer', 'empty'], 'обрыв:': ['Abbruch:', 'connection lost:'], 'ошибка:': ['Fehler:', 'error:'], 'связь с адаптером потеряна': ['Verbindung zum Adapter verloren', 'connection to the adapter lost'], 'связь потеряна': ['Verbindung verloren', 'connection lost'] };
const cyr = /[А-Яа-яЁё]/, memo = new Map();
const find = s => D[s]?.[k] ?? s.split(/(, |: )/).map(x => D[x]?.[k] ?? x).join('');
const tr = window.tr = s => {
  if (k === undefined || typeof s !== 'string' || !cyr.test(s)) return s;
  let r = memo.get(s); if (r === undefined) { r = find(s); if (cyr.test(r)) tr.miss.add(s); else memo.set(s, r) } return r;
};
tr.miss = new Set(); tr.code = k === undefined ? 'ru' : code;
tr.log = s => { if (k !== undefined) for (const x in J) s = s.replaceAll(x, J[x][k]); return s };
/* готовая разметка: тексты и подписи */
tr.dom = root => {
  if (k === undefined) return;
  const w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  while (w.nextNode()) { const n = w.currentNode, t = n.data.trim(); if (cyr.test(t)) n.data = n.data.replace(t, () => tr(t)) }
  for (const e of root.querySelectorAll('[aria-label]')) e.setAttribute('aria-label', tr(e.getAttribute('aria-label')));
};
document.documentElement.lang = tr.code;
})();

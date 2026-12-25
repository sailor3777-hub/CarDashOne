# CarDashOne

<img src="design/logos/logo.png" alt="Логотип CarDashOne: красные фары в темноте" width="320">

Монитор для Android: Tesla Model 3/Y, Hyundai Kona Elektro 64 кВт·ч, VW ID.4, BYD Song Plus, BYD Tang EV 2022, Denza N7 2024, Ford Explorer EV, Zeekr 009, 8X и 9X, Dongfeng Nammi 06 (у BYD, Denza, Ford, Zeekr и Dongfeng профили пробные). Полное задание — [TZ.md](TZ.md).

## Установить на телефон

1. На телефоне: «Для разработчиков» → «Отладка по USB». Подключить кабелем, подтвердить запрос.
2. В PowerShell (в имени файла — номер версии):

```powershell
adb install -r app\build\outputs\apk\debug\CarDashOne0.7.1.apk
```

3. Спарить адаптер в настройках Bluetooth (PIN обычно `1234` или `0000`).
4. В приложении: «Меню» внизу слева → «Разрешить Bluetooth» → выбрать адаптер. «Демо» работает без машины.

Перед подключением полностью закройте ScanMyTesla: адаптер держит одно соединение.

`adb` лежит в Android SDK, папка `platform-tools`.

## Собрать (Git Bash)

```bash
source env.sh                             # свои пути к JDK, SDK и Gradle — в env.local.sh
python tools/make_skins.py                # экраны из design/*.html
G :core:test :app:assembleDebug           # тесты и APK
python tools/ui_test.py                   # касания и правила экранов, нужен Edge
```

Вид меняется только в `design/`. Папку `app/src/main/assets` для этого не трогать: HTML там создаётся заново, а `live.js` и `lang.js` правятся на месте.

## Смотреть данные машины с ноутбука

Только в отладочной сборке:

```powershell
adb forward tcp:35000 tcp:35000
```

Дальше TCP на `127.0.0.1:35000`, одна команда в строке: `status`, `ids`, `ui`, `signals [имя]`, `frames [id]`, `log start`, `log stop`.

Логи лежат на телефоне в `Android/data/local.carboncan/files/logs`:

```powershell
adb pull /sdcard/Android/data/local.carboncan/files/logs logs
```

Вкладка «Приборы» — вертикальная, для телефона в заряднике: двенадцать показаний крупно. Открывается клавишей внизу, экран поворачивается сам. Если закрыть программу на ней, в следующий раз откроется она же. Расход — средний за последний километр.

Скины: «Усилитель», «Горизонт» и «Истребитель» (приборы Су-27). Выбираются в «Меню».

Языки: русский, немецкий, английский. Сначала берётся язык телефона (если он другой — английский), сменить можно в «Меню». Переводы экранов — в [lang.js](app/src/main/assets/lang.js), сообщений Android — в `res/values*`. Проверка, что ничего не забыто: `python tools/shots.py <папка> --lang=de` (или `en`).

## Безопасность

Все команды адаптеру идут через `CommandGuard` ([Elm.kt](core/src/main/kotlin/carboncan/core/Elm.kt)). Tesla только слушаем. Остальные машины получают только запросы чтения из своего [профиля](profiles/), и лишь после проверки, что это не Tesla. Ослаблять список нельзя.

## Ещё не сделано

- Kona: связь и показания на машине есть (19.12.2026), точность чисел ещё не сверена. Tesla, ID.4, Song Plus, Tang, N7, Ford, Zeekr и Nammi 06 на машинах не проверены.
- Zeekr: сами 009, 8X и 9X в открытых источниках не названы, запросы взяты от Zeekr 001 и батареи Geely SEA. Скорости и пробега там нет. Если 8X или 9X на них не отвечает, приложение само переходит на стандартный OBD (режим 01, только чтение).
- Dongfeng Nammi 06 (он же Vigo и Evolute i-JOY второго поколения): своих запросов в открытых источниках нет, спрашиваем только стандартный OBD. Ячеек и их температур в нём не бывает, заряд, напряжение и ток — если машина их отдаёт.
- Song Plus в открытых источниках нет, профиль собран по родственным BYD. Tang там тоже нет; для N7 подтверждены в источнике только заряд, напряжение, ток и ёмкость.
- Tesla: CAC (0x3B2), новый вид 0x352, 0x212 и 0x2B4 взяты из Battery-Emulator и разобраны в [Tesla.kt](core/src/main/kotlin/carboncan/core/Tesla.kt). На машине не сверены. Первые кадры этих сообщений пишутся в конец журнала связи.
- «Приборы» Tesla: момент (0x108, `DIR_torqueActual`), макс. отдача (0x252) и мощность мотора (0x266) со ScanMyTesla не сверены.
- Режим сверки, предупреждения, отчёты о поездках, экспорт CSV, вкладки ячеек, привода и графиков.
- Шрифты макетов не вложены, используются похожие системные. Положить `SofiaSansCondensed.ttf` и `Geologica.ttf` в `app/src/main/assets/fonts`.

## Авторские права

© 2026 sailor3777-hub. Все права защищены. All rights reserved.

Файл [dbc/Model3CAN.dbc](dbc/Model3CAN.dbc) взят из проекта joshwardell/model3dbc, у него своя лицензия: [dbc/LICENSE](dbc/LICENSE).

# Тестування на локальному сервері

Наскрізна перевірка без продакшну: Firebase Emulator Suite (auth, firestore, storage, functions) на ПК і три тестові
користувачі на одному Android-емуляторі (`pixel36`) — окремі **користувачі Android**, у кожного свій застосунок і свої дані.
Так легше для ПК, ніж три емулятори. Правила `firestore.rules`/`storage.rules` і функції — з робочої копії, тобто перевіряються
ще до викладання.

## Запуск

1. Сервер (JDK 21 обов'язково — firebase-tools не працює зі старішою, а системна 25 інколи ламає):
   ```bash
   export JAVA_HOME="C:/Program Files/Microsoft/jdk-21.0.13.21-hotspot"; export PATH="/c/Program Files/Microsoft/jdk-21.0.13.21-hotspot/bin:$PATH"
   firebase emulators:start --only auth,firestore,storage,functions --project dvoie-chat-1611
   ```
   Порти — у `firebase.json` → `emulators` (9099, 8080, 9199, 5001), UI вимкнено (менше навантаження).
   Функції на емуляторі беруть облікові дані Google з ПК (ADC) — пуші йдуть справжнім FCM, але лише на токени тестових
   пристроїв емулятора. Розкладові функції (`cleanup`) без pubsub-емулятора не запускаються.
2. Debug-збірка: `cd android; .\gradlew.bat :app:installDebug`.
3. Користувачі Android (один раз): `adb shell pm create-user bob`, `adb shell pm create-user cat` → id 10 і 11;
   `adb shell pm install-existing --user 10 ua.dvoie.chat` (і 11); `adb shell am start-user 10` (і 11).
   Дозволи без діалогів: `adb shell pm grant --user N ua.dvoie.chat android.permission.POST_NOTIFICATIONS` (і CAMERA, RECORD_AUDIO…).
4. Перемикач на локальний сервер — файл `files/emu` у даних застосунку (лише debug, `DvoieApp.onCreate`):
   `adb shell run-as ua.dvoie.chat --user N sh -c "'mkdir -p files && touch files/emu'"` для N = 0, 10, 11.
   Без цього файла debug-збірка ходить у продакшн. Прибрати — `rm files/emu` тим самим `run-as`.
5. Вхід (тестові акаунти лише на емуляторі `auth`, пароль виводиться з імені — див. `DebugDrawerActivity`, `emuuser`):
   `adb shell am start --user N -n ua.dvoie.chat/.DebugDrawerActivity --es emuuser alice` (bob для 10, cat для 11).
   Користувач Android має бути поточним (`adb shell am switch-user N`), бо фонові користувачі не запускають активностей.

Кроки 2–5 одним скриптом (після кожного перезапуску Emulator Suite — його дані не зберігаються): `bash tools/e2e/setup.sh`
(`--no-build` — без перезбирання; стирає дані застосунку в усіх трьох користувачів і входить заново).

## Сценарії

`tools/e2e/run.sh <alice|bob|cat> <сценарій>` — кладе сценарій у `files/e2e.txt` і запускає `E2EService`
(debug, foreground-сервіс: працює й для фонового користувача Android, а процес не «заморожується», тож слухачі Firestore живі).
Результат — `files/e2e.out` (і logcat `E2E`): рядки `OK`/`FAIL`, наприкінці `== кінець, помилок: N`.

`tools/e2e/all.sh` — усі сценарії по черзі, у кожному сторони alice/bob/cat паралельно; підсумок «усього помилок».
`@R` у тексті сценарію — мітка прогону, щоб повідомлення не збігались зі старими.

| Сценарій | Що перевіряє |
|---|---|
| `10_dm` | особистий чат: доставлено/прочитано, реакції в обидва боки, редагування, видалення для обох, відповідь, закріплення, фото (вивантаження + завантаження), геопозиція |
| `20_group` | група на трьох: створення, розсилка, «прочитали всі», реакції, мітка, адмін, вилучення (вилучений не отримує), вихід власника з передачею прав, «додала незнайома» |
| `30_group2` | права на сервері (звичайний учасник не додає й не вилучає — правила відмовляють), фото в групі (`gmedia`), нові учасники без старої переписки, перейменування, редагування/видалення, «привид» (доданий на сервері в обхід шифрованого складу — видно, повідомлень не отримує), видалення групи для всіх |
| `40_misc` | код під примусом із живим сервером (нове під час «порожнього» режиму не видно, після основного коду — з'являється), блокування, «друкує…», автовидалення для обох, відкладене повідомлення, очищення історії для обох |
| `60_race` | службові одразу після створення (мітка, адмін) обганяють повний стан групи — не губляться; «X додав(-ла) вас» — першим рядком |
| `65_grules` | правила групи: «писати можуть лише адміни» (повідомлення не-адміна не показуються, адмін пише, після вимкнення знову можна), таймер самознищення в групі (`gttl`, `purge`) |
| `70_gquiet` | «друкує…» у групі; групове повідомлення під час коду під примусом не видно, після основного коду — на місці |
| `80_once` | одноразові: текст, фото й голосове (вбудовані), файл через сховище, геопозиція — закриті в списку чатів, сповіщенні й пошуку; після перегляду стерто в обох; після вимкнення режиму — звичайні |
| `85_fwd` | пересилання: текст, фото (вбудоване) і файл (через сховище) від bob → alice пересилає cat; у cat — з позначкою «Переслано», медіа розшифровується цілим; повторне вивантаження вже надісланого файлу (`reupload`) — щоразу нова адреса у сховищі |
| `90_notify` | сповіщення: у групі «Без звуку» звичайне — беззвучне, згадка `@bob` — зі звуком; особисте — зі звуком (`mute`, `expectnotif`) |
| `50_visual` | лише дані для огляду інтерфейсу вручну (знімки: `adb exec-out screencap -p`) |

Команди сценаріїв — у `android/app/src/debug/java/ua/dvoie/chat/E2E.kt` (`send`, `expect`, `status`, `react`, `edit`, `del`, `pin`,
`image`, `group`, `gadd`, `gremove`, `gadmin`, `glabel`, `gleave`, `gdelete`, `ghostadd`, `decoy on|off`, `block`, `ttl`, `clear`,
`sendat`, `mute`, `expectnotif`, `dump`…; `!команда` — має не вдатися). Прямий погляд у базу емулятора (оминає правила):
`curl -H "Authorization: Bearer owner" http://127.0.0.1:8080/v1/projects/dvoie-chat-1611/databases/(default)/documents/...`.

Не покрито локально: дзвінки (WebRTC — потрібні два пристрої одночасно на екрані), голосові/кружечки з мікрофона й камери,
перевстановлення (новий ключ Signal), оновлення з Play. Це — на телефонах.

Пуш при вбитому застосунку (перевірено 05.12) — вручну: `am stopservice --user 10 -n ua.dvoie.chat/.E2EService`, процес bob
вбити як система (`run-as ua.dvoie.chat --user 10 kill -9 <pid>`, не `force-stop` — після нього FCM не доставляє), alice шле
`send bob …`; у logcat — `Start proc … for broadcast FirebaseInstanceIdReceiver`, у `dumpsys notification --noredact` — сповіщення для user 10.

Емулятор має не спати: заснулий (екран вимкнено) переходить у Doze і блокує застосункам мережу — вхід падає з
«Failed to connect to /10.0.2.2:9099». `setup.sh` сам будить його й вимикає Doze (`svc power stayon true`, `dumpsys deviceidle disable`).

## Юніт-тести (без емулятора)

`cd android; .\gradlew.bat :app:testDebugUnitTest` — `app/src/test`: Signal (сесії, PQXDH), згадки `@`, JSON складу групи й реакцій,
очищення діагностики від вмісту, хвилі запису. Звіт — `app/build/reports/tests/testDebugUnitTest/index.html`.

## Помилки й відгуки з телефонів (тестувальники, продакшн)

Застосунок (2.13.0+) шле розробнику анонімно (`data/Diag.kt` → функція `diag` → журнал Cloud Logging, ~30 днів): кожну
помилку з `Repo.logError` (з повторами не частіше ніж раз на 10 хв), падіння (`crash`, з наступного запуску) і відгуки з
«Налаштування → Відгук» (`fb`, текст і останнє падіння). Без uid і вмісту повідомлень; `who` — 8 символів хешу, щоб рахувати людей.
Зведення разом зі збоями й ANR із Play (Android vitals, `android/play-api.json`):

```
uv run --with google-auth --with requests python -I tools/diag/report.py   # продакшн (firebase CLI увійдений) + vitals за 14 днів
py -I tools/diag/report.py                 # те саме без vitals (без google-auth)
py -I tools/diag/report.py --emu <журнал Emulator Suite>   # локально; --full — повні стеки
```
Стеки з Play-збірок (R8) `report.py` сам розшифровує через retrace (`releases/mapping/mapping-<versionCode>.txt`, r8.jar з Android SDK; без mapping чи інструмента — стек як є з приміткою; вимкнути: `--no-retrace`).
Санітайзер `Diag.clean` лишає читними ключі JSON і службові `message/status/reason/domain` (тіла відповідей Firebase, напр. 403 Storage), решту в лапках маскує.
Агенту: на початку роботи з тестуванням і перед випуском — запустити й розібрати. E2E-команда `diagtest` перевіряє весь шлях.

## Зупинити все (щоб не вантажити ПК)

```bash
adb shell am switch-user 0
# Ctrl+C у вікні емуляторів Firebase (або зупинити фонове завдання)
adb emu kill                       # Android-емулятор
cd android && ./gradlew.bat --stop # демони Gradle
```
Користувачі Android bob/cat лишаються в AVD (не заважають); прибрати — `adb shell pm remove-user 10` / `11`.
Дані емуляторів Firebase не зберігаються між запусками: наступного разу — знову кроки 4–5 (після `pm clear` для кожного користувача).

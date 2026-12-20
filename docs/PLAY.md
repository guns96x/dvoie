# Dvoie у Google Play — що зроблено й що заповнити

Оновлено 04.12.2026. Правова частина й ліцензії — у **docs/LEGAL.md**; тут — практичні кроки й готові тексти.

## 1. Збірка для Play

```powershell
cd D:\messenger\android
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-21.0.13.21-hotspot"
.\gradlew.bat :app:bundlePlay        # → app\build\outputs\bundle\play\app-play.aab
```

Тип збірки `play` (`app/build.gradle.kts`, маніфест `app/src/play/AndroidManifest.xml`, `BuildConfig.PLAY = true`):

| Що | У сайтовій збірці | У Play |
|---|---|---|
| Самооновлення з сайту | є | вимкнено, дозволу `REQUEST_INSTALL_PACKAGES` немає |
| Фото у вкладеннях | сітка галереї (`READ_MEDIA_*`) | системний вибір фото, дозволів на медіа немає |
| Обмеження батареї | прямий системний запит | відкриваються налаштування батареї |
| «Ділитися іграми» | є (`PACKAGE_USAGE_STATS`) | прибрано |
| Точні будильники | прибрано з обох (`USE_EXACT_ALARM`) — нагадування через звичайні | так само |

Перевірено: targetSdk 36 (вимога з 31.08.2026), нативні бібліотеки вирівняні під сторінки 16 КБ, лише 64-біт.

**R8** (оптимізація й обфускація коду — Play вимагає ≥25%, інакше гірша видимість) увімкнено лише в `play`; правила —
`app/proguard-rules.pro` (libsignal, WebRTC, osmdroid не перейменовуються: до них звертається нативний код).
Файл для розшифрування стеків — `app/build/outputs/mapping/play/mapping.txt`; `publishPlayBundle` вантажить його в Play сам,
для стеків із журналу збоїв застосунку збережіть копію поруч із версією. Перевірити на емуляторі (x86_64):
`.\gradlew.bat :app:assemblePlay -PemuAbi` → `app/build/outputs/apk/play/app-play.apk`.
Номери версій спільні із сайтом (`versionCode`), ключ підпису той самий.

### Публікація через API (Gradle Play Publisher)

Сервісний акаунт `dvoie-play-publisher@project-3c5a2214-6f22-4642-ab3.iam.gserviceaccount.com` (запрошений у Play Console),
ключ — `android/play-api.json` (не в git). Сторінка магазину — `app/src/main/play/` (тексти, графіка, примітки до випуску).

```powershell
.\gradlew.bat :app:publishPlayListing   # сторінка магазину (uk, en-US)
.\gradlew.bat :app:publishPlayBundle    # AAB у закрите тестування (трек alpha) як чернетка
.\gradlew.bat :app:publishPlayBundle --track=internal --release-status=completed   # внутрішнє тестування (лише власник), одразу доступно
```
Внутрішнє тестування: тестувальники — список розсилки «Власник» (лише пошта власника; список «1» — власник і ще один тестувальник — тут не вибрано).
Посилання для приєднання — Play Console → Внутрішнє тестування → Тестувальники → «Копіювати посилання».
Нова мова сторінки: спершу створити її текст (через Play Console або API), потім `publishPlayListing` — інакше картинки
вантажаться раніше за саму сторінку й плагін падає з «Listing for language … not found».

### Як агент працює з Play Console (правило від 05.12.2026)

1. **Спершу API** (`play-api.json`, Android Publisher v3, скрипт на Python з `google-auth`): сторінка магазину, треки й випуски,
   країни треку (`edits/{id}/countryAvailability/{track}`), тестувальники. Edit, відкритий лише для читання, — видалити.
2. **Чого немає в API** (Контент додатків: безпека даних, декларації, рейтинг, аудиторія, дані для входу; зміна країн треку;
   «Огляд публікації») — вбудований браузер Claude, акаунт розробника `/console/u/1/`. **Читати текстом, не скріншотами:**
   `get_page_text` або `javascript_tool` — стан форми скриптом у сторінці: позначені `input[type=checkbox|radio]` з підписами
   (`aria-label` / найближчий `label`), значення `input`/`textarea`. Скріншот — лише щоб знайти, куди клікнути.
3. Клікати — за `ref` із `find`; якщо елемент у власному прокручуваному списку (країни), спершу відфільтрувати пошуком.
   Ширину вікна для Console ставити 1280×1000 (`resize_window`), наприкінці — повернути `desktop`.
4. Список декларацій — вкладка «Вжито заходів» у «Контенті додатків»; адреси сторінок: `app-content/<розділ>`
   (`data-privacy-security`, `foreground-services`, `full-screen-intent`, `background-location-permissions`,
   `testing-credentials`, `ads-declaration`, `ad-id-declaration`, `target-audience-content`, `content-rating-overview`,
   `health`, `finance`, `government-apps`, `privacy-policy`).
5. Після збереження будь-якої форми — «Огляд публікації» → «Надіслати на перевірку» (керована публікація вимкнена: після
   перевірки зміни виходять самі). Історія — `publishing/submission-activity`.
6. Значення паролів і ключів із форм не повторювати в чаті й не писати в git.

## 2. Ключ підпису — найважливіше

Користувачі з сайту зможуть оновитися з Play **лише якщо підпис той самий**. Інакше — видалення застосунку й втрата
листування (воно лише на телефоні). Тому в Play Console → **Тестування й випуск → Цілісність застосунку → Підписання** обрати
**«Використовувати наявний ключ»** і завантажити ключ з `keystore*` через PEPK (інструкцію й ключ шифрування дає сама Play Console).
Ключ завантаження (upload key) можна лишити тим самим.

## 3. Сторінка в магазині

Категорія: **Спілкування**. Пошта: guns96x@gmail.com. Сайт: https://dvoie-chat-1611.web.app

Графіка — `design/play/` (обидві мови):
1. Знімки екрана — емулятор, debug-збірка: `DebugDrawerActivity --ez fake true --ez real true [--ez en true] --es sealhash <16 hex>
   [--es start chat/a_b|appearance|seal|security] [--ez capsuletest true] [--es skin paper]`; мова — `shared_prefs/i18n.xml`,
   печатка — `files/seal.png` і `files/seals/<хеш>.webp` (картинка — `src/seal.html`). Кладуться в `raw/uk`, `raw/en` (не в git).
2. `render.ps1` → `out/<мова>/`: рекламні скриншоти 1080×1920 (`src/shots.html`: заголовок + телефон), банер `feature.png`,
   кадри 1920×1080 для відео; `video.ps1` → `out/<мова>/promo.mp4` (≈17 с, без звуку).
3. Копії для Play — `android/app/src/main/play/listings/<мова>/graphics/` → `:app:publishPlayListing`.
   Промовідео в Play — лише посилання YouTube (завантажити `promo.mp4` як «Не в списку» → «Головна сторінка магазину» → «Відео»).
Фото на аватарках — picsum.photos (ліцензія Unsplash, можна використовувати).

### Тексти (українська — основна, англійська)

Джерело одне — файли `android/app/src/main/play/listings/{uk,en-US}/`: `title.txt` (≤30), `short-description.txt` (≤80),
`full-description.txt` (≤4000). Тут їх не дублюємо. Повний опис розширено 13.12.2026 за порадою тестувальників (пошук у Play):
розділи, природні ключові слова (приватний месенджер, шифрування, групові чати, дзвінки). Не писати назв інших месенджерів, «найкращий», «№1»
(правила метаданих Play) і функцій, яких ще немає у випущеній версії.

## 4. Вміст застосунку (App content)

- **Політика конфіденційності:** https://dvoie-chat-1611.web.app/privacy.html
- **Реклама:** немає.
- **Видалення акаунта:** в застосунку (Налаштування → Акаунт) і https://dvoie-chat-1611.web.app/delete-account.html
- **Стандарти безпеки дітей:** https://dvoie-chat-1611.web.app/child-safety.html; контакт — guns96x@gmail.com; у застосунку є скарга й блокування.
- **Цільова аудиторія:** 16–17 і 18+; не приваблює дітей.
- **Рейтинг вмісту (IARC):** категорія «Соцмережі / спілкування»; користувачі спілкуються й обмінюються вмістом — **так**;
  обмін геопозицією з іншими — **так**; насильство, азартні ігри, покупки — **ні**.
- **Новини, держзастосунок, фінанси, здоров'я, COVID:** ні.
- **Дані для входу** (колишній «Доступ до додатка»): «Так, є обмежений доступ» → набір «Google Sign-In test account» — тестовий
  Google-акаунт (логін і пароль — лише в Play Console, див. docs/SECRETS.md) і вказівка англійською: увійти через «Sign in with Google»,
  у акаунта вже є профіль і чат із партнером — можна писати, надсилати голосові й кружечки, дзвонити; ШІ — необов'язковий.
  Тримати акаунт живим: профіль і хоч один чат мають існувати, пароль — актуальний.

### Безпека даних (Data safety)

Так заповнено в Play Console 05.12.2026 (раніше там були лише «ім'я, пошта — **передаються**» — помилково).
Ніщо не обробляється «тимчасово»; нічого не передається третім сторонам.

| Тип даних (як у Play) | Збираємо? | Навіщо (мета в Play) | Обов'язково? |
|---|---|---|---|
| Назва (ім'я), Електронна адреса | так | функції застосунку, керування акаунтом | так |
| Ідентифікатори користувачів (uid) | так | функції застосунку, керування акаунтом | так |
| Фото (аватарка, лише та, що людина сама завантажила) | так | функції застосунку, керування акаунтом | ні |
| Журнали помилок, Діагностика | так | функції застосунку, аналітика | так |
| Взаємодії з додатком (анонімна статистика) | так | аналітика | **ні** (вимикається) |
| Інший контент від користувача (відгук із «Налаштування → Відгук», скарга з доказами) | так | функції застосунку, безпека й запобігання шахрайству | **ні** (лише коли людина сама надсилає) |
| Ідентифікатори пристрою (токен сповіщень FCM) | так | функції застосунку | так |
| Повідомлення, фото, відео, аудіо, файли, геопозиція | **ні** — наскрізне шифрування, розробник не має доступу | — | — |

- Передача третім сторонам: **ні** (Firebase — обробник даних; показ імені контактам — дія самої людини; Gemini — лише на прямий запит людини з її ключем).
- Шифрування під час передачі: **так**. Видалення акаунта: **так** (`delete-account.html`).
- Змінили збирання даних у коді → оновити цю таблицю й форму (Play Console → Контент додатків → Безпека даних), далі «Огляд публікації» → надіслати на перевірку.

### Декларації дозволів

- **Служби переднього плану:** `microphone|camera` — «Дзвінки: триває голосовий/відеодзвінок, ініційований людиною»;
  `location` — «Геопозиція наживо: людина сама вмикає трансляцію на обраний час». Для кожної — коротке відео (запис екрана емулятора чи телефона).
- **Мережа Dvoie (docs/MESH.md), до першого випуску з нею:** служба `connectedDevice` — «Мережа Dvoie: людина сама вмикає
  передачу зашифрованих повідомлень телефонам поруч без інтернету (Bluetooth/Wi‑Fi через Nearby Connections); сповіщення
  постійне, з кнопкою «Вимкнути»» + відео (`design/play/mesh_fgs.mp4`, не в git: запис емулятора 20.12 — увімкнення, дозвіл, сповіщення, вимкнення).
  Без цієї декларації Play не приймає збірку з 2.19.0 (70): «You must let us know whether your app uses any Foreground Service permissions». Дозволи `BLUETOOTH_SCAN/ADVERTISE/CONNECT`, `NEARBY_WIFI_DEVICES` (на Android ≤ 12 —
  **Як це розв'язали 20.12:** через API збірку з новим дозволом служби Play відхиляє ще до декларації, а пункт декларації
  з'являється лише після того, як збірку побачить Console. Тож AAB вантажать вручну в чернетку випуску (Console → трек → «Створити
  випуск» → «Завантажити»), далі «Перейти до декларації» з перевірки випуску (`app-content/foreground-services?releaseId=…`) —
  там з'являється новий тип (Connected device → «Інше», відео `https://dvoie-chat-1611.web.app/play/mesh.mp4`, опис), «Зберегти»,
  потім «Огляд публікації» → «Надіслати на перевірку». Наступні версії з тими самими дозволами йдуть через API як завжди.
  геопозиція: її вимагає пошук Bluetooth; координати мережа не використовує). Data safety: нових даних не збираємо — конверти
  зашифровані, сервер бачить лише те саме, що й для звичайного повідомлення (від кого, кому). У політиці конфіденційності — абзац про мережу.
- **Повноекранні сповіщення (`USE_FULL_SCREEN_INTENT`):** вхідні дзвінки.
- **Дозволи на доступ до геоданих (`ACCESS_FINE_LOCATION`)** — нова вимога Google, термін 28.01.2027; заповнено й надіслано 05.12.2026.
  Функції: «Одноразове надсилання геоданих» + «Відстеження в реальному часі». Обґрунтування (англійською): точна точка потрібна,
  щоб двоє зустрілися чи знайшли рідного (будинок, під'їзд) і проклали маршрут; трансляція 15 хв / 1 год / 8 год через службу
  переднього плану, фонового дозволу немає; кнопка геолокації (Android 17) не покриває трансляцію; дані — лише співрозмовнику,
  наскрізне шифрування Signal. Додасте фоновий доступ чи нову функцію з геоданими — оновити декларацію.
- **Доступ до сповіщень («Зараз грає»):** окремої форми немає; у застосунку є помітне пояснення перед дозволом — вказати в Data safety не треба (дані не покидають пристрій, крім назви треку співрозмовнику — це вміст чату, зашифрований).

## 5. Закрите тестування (обов'язково для нового особистого акаунта)

Щонайменше **12 тестувальників**, підписаних **14 днів поспіль** без перерви; після цього — заявка на повний випуск.
Тестувальникам — посилання з Play Console (Закрите тестування → Тестувальники → «Приєднатися з вебу»).
Групи тестувальників треку alpha: `dvoie-testers@googlegroups.com` (свої, сторінка `/test/`) і `testers-community@googlegroups.com`
(біржа взаємного тестування, додано 05.12.2026). Змінювати — Play Console або API `edits.testers` (сервісний акаунт).

Повідомлення для тестувальників:
```
Привіт! Я випускаю свій месенджер Dvoie в Google Play, і Google вимагає 14 днів закритого тестування.
Допоможи, будь ласка:
1) відкрий посилання й натисни «Стати тестувальником»: <ПОСИЛАННЯ>
2) встанови Dvoie з Play Маркету (той самий акаунт Google);
3) не видаляй 14 днів і час від часу заглядай — напиши мені щось 🙂
Дякую!
```
Тестувальники з сайтовою версією: Play-версія ставиться поверх (той самий ключ), листування лишається.

### Заявка на повний випуск (анкета Play Console)

Умова — 12 тестувальників, підписаних 14 днів поспіль. Групу `testers-community` додано 05.12.2026, тож **не раніше 19.12.2026**; точний
лічильник — Play Console → «Панель». Подає власник (або агент на його слово). Відповіді — **лише правда**: готова анкета від TestersCommunity
(13.12.2026) приписувала опитування, сесії з користувачами й «підтвердження виходу», яких не було, — її не копіювати.

Заготовки англійською, до 300 знаків. Перед поданням: версія зі «Розповісти» й «Оцінити» вже має бути випущена.

1. **How did you recruit testers?** (власник: якщо сервіс не оплачено — прибрати «paid»)
   `I invited people I know, who are the app's real audience, through my own tester group, and used a paid testing provider (Testers Community) to cover more devices and Android versions.`
2. **How easy was it to recruit testers?** — вибирає власник.
3. **Engagement:** `Testers installed the app from Google Play and tried chats, photos, stickers, video notes and notifications on their own phones. Some sent comments through the in-app feedback form, and the testing provider sent a written report.`
4. **Feedback summary and how collected:** `Collected with the in-app "Ideas and bugs" form and a written report. Testers asked for sticker packs, selecting several messages and photos, more reliable notifications, an easy way to share and rate the app, and a fuller store description.`
5. **Intended audience:** `People aged 16+ who want a private space for their closest ones: couples, families and close friends. Not designed for children or for public communities.`
6. **Value:** `Private end-to-end encrypted chats and calls for close people, plus things they do together: shared notes and lists, live location, time capsules. Chats are stored only on users' devices. No ads, no data selling.`
7. **Installs in the first year** — оцінює власник.
8. **Changes made after the test:** `Added sticker packs from users' own photos, selection of several messages, photo albums, more reliable notifications on weak networks, easier message gestures, "Tell others" and "Rate" options, and rewrote the store description.`
9. **Why ready:** `Testers reported no crashes in their report. Every release passes unit, interface, database migration and end-to-end tests. Feedback from the closed test is already in the app, and crash and delivery monitoring is in place.`
10. **What did you do differently this time?** — лише для повторної заявки.

## 6. Переїзд із сайту в Play

Рішення (04.12.2026): основний канал — Google Play, роздачу APK із сайту згортаємо. Сайт лишається для сторінок,
які вимагає Play (політика, видалення акаунта, безпека дітей).

1. Поки триває закрите тестування — сайтова версія працює як є (Play-сторінка ще не публічна).
2. Щойно Play-версія в продакшені — один останній випуск на сайт із посиланням:
   `.\publish.ps1 -Notes "Dvoie переїхав у Google Play" -PlayUrl "https://play.google.com/store/apps/details?id=ua.dvoie.chat"`.
   Сайтова версія покаже банер «Dvoie тепер у Google Play» і відкриє Play Маркет. Ключ той самий — Play ставить поверх,
   листування лишається, далі оновлює Play.
3. Після цього нові версії — лише `:app:bundlePlay` → Play Console.

## 7. Що лишилось зробити власнику

1. ✅ Публічний репозиторій (AGPL, через libsignal): https://github.com/guns96x/dvoie
2. **Ключ MapTiler** (безкоштовний тариф, https://cloud.maptiler.com) → `MAPTILER_KEY=...` у `android/keys.properties`.
3. **Play Console:** ключ підпису (розділ 2) → AAB у закрите тестування → тестувальники → сторінка магазину → вміст застосунку → декларації.
4. Через 14 днів — заявка на повний випуск.

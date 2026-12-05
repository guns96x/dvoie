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
```
Нова мова сторінки: спершу створити її текст (через Play Console або API), потім `publishPlayListing` — інакше картинки
вантажаться раніше за саму сторінку й плагін падає з «Listing for language … not found».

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

### Українською (основна мова)

**Назва (≤30):** `Dvoie — месенджер для двох`

**Короткий опис (≤80):** `Приватний месенджер для близьких: шифрування, кружечки, дзвінки й без реклами.`

**Повний опис:**
```
Dvoie — месенджер для найближчих: пари, родини, друзів. Усе, що ви пишете, шифрується на вашому телефоні й розшифровується лише в співрозмовника. Ключі ніколи не залишають ваших пристроїв, а листування зберігається тільки на них.

Що вміє Dvoie:
• Повідомлення, фото, відео, файли й голосові з наскрізним шифруванням
• Відеокружечки й голосові з автовідтворенням підряд
• Аудіо- й відеодзвінки
• Геопозиція — разова або наживо на обраний час
• Спільні нотатки, списки покупок і нагадування
• Капсули часу: повідомлення, що відкриється в обрану дату
• Печатка — ваш знак, що ставиться на повідомлення одним дотиком
• Стилі оформлення, теми, свої кольори й візерунки
• Захищений чат, код-пароль, екстрене стирання
• Резервні копії, які шифруєте ви самі

Помічник ШІ (за бажанням) працює з вашим власним безкоштовним ключем Google Gemini — запити йдуть від вашого телефона напряму в Google, лише коли ви самі натискаєте кнопку.

Без реклами. Ми не продаємо й не аналізуємо ваші дані.
```

### English

**Title (≤30):** `Dvoie — Messenger for Two`

**Short description (≤80):** `Private messenger for your loved ones: encrypted, video notes, calls, no ads.`

**Full description:**
```
Dvoie is a messenger for the people closest to you: partners, family, friends. Everything you write is encrypted on your phone and can only be decrypted by the person you're talking to. Keys never leave your devices, and your chats are stored only on them.

What Dvoie can do:
• End-to-end encrypted messages, photos, videos, files and voice notes
• Round video notes and voice messages that play one after another
• Voice and video calls
• Location sharing — once or live for a chosen time
• Shared notes, shopping lists and reminders
• Time capsules: messages that open on a date you choose
• Seal — your personal mark, stamped on a message with one tap
• Styles, themes, custom colors and patterns
• Protected chats, passcode lock, emergency wipe
• Backups that you encrypt yourself

The optional AI assistant uses your own free Google Gemini key — requests go from your phone straight to Google, and only when you tap a button.

No ads. We don't sell or analyse your data.
```

## 4. Вміст застосунку (App content)

- **Політика конфіденційності:** https://dvoie-chat-1611.web.app/privacy.html
- **Реклама:** немає.
- **Видалення акаунта:** в застосунку (Налаштування → Акаунт) і https://dvoie-chat-1611.web.app/delete-account.html
- **Стандарти безпеки дітей:** https://dvoie-chat-1611.web.app/child-safety.html; контакт — guns96x@gmail.com; у застосунку є скарга й блокування.
- **Цільова аудиторія:** 16–17 і 18+; не приваблює дітей.
- **Рейтинг вмісту (IARC):** категорія «Соцмережі / спілкування»; користувачі спілкуються й обмінюються вмістом — **так**;
  обмін геопозицією з іншими — **так**; насильство, азартні ігри, покупки — **ні**.
- **Новини, держзастосунок, фінанси, здоров'я, COVID:** ні.
- **Доступ для перевірки** (англійською — для рецензента):
```
Sign in with any Google account on the first screen. To test messaging, open a second account on another device
(or ask us for a test partner account: guns96x@gmail.com), add each other by username (Settings → Profile shows it),
and start a chat. Calls, round video notes and live location work between two accounts. The AI assistant is optional
and needs the user's own Gemini key (Settings → AI); it is not required to review the app.
```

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
- **Повноекранні сповіщення (`USE_FULL_SCREEN_INTENT`):** вхідні дзвінки.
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

# Ключі, паролі й акаунти — реєстр (без значень)

Усі секрети лежать **у папці проєкту**, але **не в git** (`.gitignore`): репозиторій публічний. Тут — що це, де лежить, хто
користується і як відновити. Значення сюди не пишемо ніколи. Новий ключ чи сервіс — додайте рядок.

⚠️ **Резервна копія.** Файли нижче є лише на цьому комп'ютері. Найцінніше — ключ підпису (`android/keystore/` + `keystore.properties`):
без нього не можна випустити оновлення сайтової версії, а Play-версії — лише через скидання ключа завантаження в Play Console.
Тримайте зашифровану копію всієї цієї таблиці файлів поза комп'ютером (флешка, менеджер паролів).

## Файли

| Файл | Що всередині | Хто користується | Як відновити |
|---|---|---|---|
| `android/keystore/` | Ключ підпису застосунку (той самий для сайту й Play) | `assembleRelease`, `bundlePlay` | Лише з резервної копії. Втрата = нові версії не стануть поверх старих |
| `android/keystore.properties` | `storeFile`, `storePassword`, `keyAlias`, `keyPassword` | `app/build.gradle.kts` (підпис) | З резервної копії / менеджера паролів |
| `android/keys.properties` | `KLIPY_KEY` (GIF), `MAPTILER_KEY` (карти), `DROPBOX_KEY` (резервні копії, не секретний) | `app/build.gradle.kts` → `BuildConfig` | Перевипустити в кабінетах Klipy, MapTiler, Dropbox |
| `android/play-api.json` | Ключ сервісного акаунта Google Play (`dvoie-play-publisher@…`) | Gradle Play Publisher, скрипти API | Google Cloud → IAM → сервісний акаунт → новий ключ; старий видалити |
| `android/app/google-services.json` | Налаштування Firebase для застосунку (не секрет, але не в git) | Збірка (Firebase) | Firebase Console → Налаштування проєкту → застосунок Android |
| `functions/.env` | `TELEGRAM_BOT_TOKEN`, `REBUILD_KEY`, `CF_TURN_KEY_ID`, `CF_TURN_KEY_TOKEN`, `TURN_URLS`, `TURN_USER`, `TURN_PASS` | Хмарні функції (`functions/index.js`) | Перевипустити в BotFather, Cloudflare (TURN); `REBUILD_KEY` — придумати новий |
| `%USERPROFILE%\.dvoie\gemini.key` (поза репозиторієм) | Ключ Gemini API (AI Studio, проєкт `dvoie-chat-1611`, створено 05.12.2026) — для генерації графіки, звуків, озвучки агентом; безкоштовний рівень: текст працює, картинки — квота 0 (429) | `tools/genai/gen.py` | aistudio.google.com/apikey → новий ключ у проєкті Dvoie; старий видалити |
| `%USERPROFILE%\.dvoieertex-sa.json` (поза репозиторієм; створює власник) | JSON-ключ сервісного акаунта `dvoie-genai@dvoie-chat-1611` (роль Agent Platform User = Vertex AI User, 05.12.2026) — Imagen/Veo/Nano Banana через Vertex, рахунок — кредити Cloud | `tools/genai/` | IAM → Service accounts → dvoie-genai → Keys → новий JSON; старий видалити |
| `android/local.properties` | Шлях до Android SDK (не секрет) | Gradle | Створює Android Studio |

## Акаунти й доступи поза папкою

| Що | Де | Примітка |
|---|---|---|
| Firebase / Google Cloud | Проєкт `dvoie-chat-1611`. Власники (Owner): старий основний акаунт і акаунт Play (доданий 05.12.2026, переїзд на один акаунт; старий лишається запасним власником). Тариф Blaze — платіжний акаунт на акаунті Play (перенесено 05.12.2026, повний платний акаунт, сповіщення бюджету $10/міс). Порожній проєкт `dvoie-516710` на акаунті Play — не використовується. Вхід CLI: у профілі Windows є обидва акаунти, для папки `D:\messenger` типовий — акаунт Play (`firebase login:use`, 05.12.2026). У PowerShell 5.1 запускати `firebase.cmd` (скрипти `.ps1` заборонені політикою) | Хостинг, Firestore, функції, сповіщення |
| Google Play Console | Окремий Google-акаунт власника (не той, що у Firebase); під ним і Cloud-проєкт сервісного акаунта Play API (`project-3c5a2214-…`) — консоль Cloud відкривати з нього | Агент працює через `play-api.json`; Play App Signing — наявний ключ |
| Play Developer Reporting API | Google Cloud, проєкт `project-3c5a2214-6f22-4642-ab3` (номер 472187455787) | Увімкнено 05.12.2026; агент читає Vitals (збої, ANR) через `play-api.json` |
| GitHub | Репозиторій `guns96x/dvoie`, вхід через `gh` | Публічний |
| Google Group тестувальників | `dvoie-testers@googlegroups.com` | Підключена до закритого тесту Play |
| Тестовий Google-акаунт для рецензентів Play | Логін і пароль — лише в Play Console → Контент додатків → «Дані для входу» (заведено власником 04.12.2026) | Не писати в git; змінили пароль — оновити там же, інакше перевірку відхилять |

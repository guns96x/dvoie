# Технології Dvoie — коротка база

Що з чого зроблено і навіщо. Подробиці по коду — **GUIDE.md**, ключі — **SECRETS.md**.

## Застосунок (Android)

| Що | Технологія | Навіщо |
|---|---|---|
| Мова | **Kotlin 2.4**, корутини | увесь код застосунку |
| Інтерфейс | **Jetpack Compose** (BOM 2026.12, Compose 1.13) + Material 3, Navigation Compose | екрани, анімації |
| Ефекти | Haze (матове скло), Lottie (анімації), Emoji2 picker | стилі, наліпки, емодзі |
| Збірка | Gradle 9.9 (AGP 9.5, Kotlin вбудований), KSP 2.3, compileSdk 37.1, targetSdk 36 (від Android 8 / API 26) | збірки `debug`, `release` (сайт), `play` (Google Play) |
| Публікація | Gradle Play Publisher (`com.github.triplet.play`) | випуск у Play через API |
| Переклади | власний `L("…")` + `assets/i18n/*.json` | українська — ключ, англійська тощо |

## Дані на телефоні

| Що | Технологія |
|---|---|
| Локальна база | **Room 2.8 (SQLite)**, версія схеми 13 (схеми — `android/app/schemas`), файл `dvoie.db`; окрема `dvoie_decoy.db` для коду під примусом |
| Налаштування | SharedPreferences |
| Фонові задачі | WorkManager (резервні копії, відкладені дії) |
| Зображення | Coil (фото, GIF, кадри відео) |

## Шифрування і безпека

| Що | Технологія |
|---|---|
| Листування | **libsignal** (протокол Signal: X3DH/PQXDH + Double Ratchet) — наскрізне шифрування кожного повідомлення |
| Групи | той самий Signal, розсилка кожному учаснику окремо (fan-out на клієнті) |
| Ключі на пристрої | **Android Keystore** (апаратне сховище ключів) |
| Файли, копії | **Tink** / AES-GCM; ключ копії з пароля — PBKDF2-HMAC-SHA256 |
| Блокування | PIN (три коди: основний, під примусом, стирання) + біометрія (`androidx.biometric`) |

## Сервер (Firebase, проєкт `dvoie-chat-1611`)

| Що | Технологія | Навіщо |
|---|---|---|
| Вхід | **Firebase Auth** + Google Sign-In (Credential Manager) | акаунт = Google |
| База на сервері | **Cloud Firestore** | лише зашифровані «конверти» повідомлень, профілі, ключі Signal (публічні), стан груп; доступ — `firestore.rules` |
| Файли | **Cloud Storage** | зашифровані фото, відео, голосові, кружечки; `storage.rules` |
| Пуші | **Firebase Cloud Messaging (FCM)** | сповіщення про повідомлення й дзвінки |
| Функції | **Cloud Functions v2**, Node.js 22, регіон `europe-central2` (Варшава) | пуші (`onMessage`, `onGroupMessage`, `onSignal`, `onNote`), TURN-ключі (`iceServers`), наліпки (`stickerPack` з ffmpeg), чистка (`cleanup`, `cleanupDeleted` щодня) |
| Сайт | **Firebase Hosting** | `dvoie-chat-1611.web.app`: головна, `/test/`, політика, APK і `version.json` для самооновлення |
| Локальний сервер для тестів | Firebase Emulator Suite | наскрізні тести, див. TESTING.md |

## Дзвінки, медіа, карта

| Що | Технологія |
|---|---|
| Дзвінки (аудіо/відео) | **WebRTC** (`stream-webrtc-android`); сигналізація через Firestore; STUN Google + **TURN Cloudflare Realtime** |
| Камера, кружечки | CameraX |
| Обробка відео | Media3 Transformer / Effect |
| Карта, геопозиція | **osmdroid** (OpenStreetMap, тайли MapTiler) + Google Play Location |
| «Зараз грає» | системний MediaSession (лише музичні застосунки) |

## Інші сервіси

| Що | Технологія |
|---|---|
| ШІ-помічник, розшифровка голосових | **Google Gemini API** (моделі 2.x Flash) |
| Резервні копії | Google Drive (`drive.file`), Dropbox, Nextcloud — зашифровані на телефоні |
| Магазин | Google Play Console + Play Developer API (сервісний акаунт) |
| Код | GitHub `guns96x/dvoie`, ліцензія AGPL-3.0 |

## Що варто замінити чи додати (огляд 08.12.2026)

Не рішення, а пропозиції за ціною й користю (рішення — власника, тоді в DECISIONS.md). Порядок — від найвигіднішого.

| # | Що | Навіщо | Ціна |
|---|---|---|---|
| 1 | **Baseline Profile** (`androidx.profileinstaller` + генератор профілю на емуляторі) | Compose на телефоні перші хвилини працює «холодним» кодом: старт і перше гортання чату на 20–30% швидші. Найбільший виграш плавності за найменші гроші | 0,5–1 день |
| 2 | Прев'ю кружечків: **MediaPlayer → Media3 ExoPlayer** з пулом на 2 плеєри (media3 уже є для стискання відео) | Повторне використання декодерів замість створення плеєра на кожен кружечок; менше пам'яті й підвисань на слабких телефонах | 1 день |
| 3 | ✅ 08.12 — свої **GlassDialog / GlassMenu / GlassSheet** (`ui/GlassUi.kt`) замість Material: 49 діалогів, 14 панелей, 4 меню | Меню, діалоги й панелі — в одному стилі зі склом і темою | зроблено |
| 4 | ✅ 08.12 — **Material Icons → Lucide**: 58 місць, `material-icons-extended` прибрано (APK легший) | Один набір значків (аудит docs/UI.md, розділ 2) | зроблено |
| 5 | **Compose BOM 2025.06 → свіжий** + спільні переходи (shared elements): аватар зі списку «перелітає» в шапку чату, фото — у переглядач | Помітно «дорожчі» переходи без важких анімацій; заодно прогнозований жест «назад» | 1–2 дні + перевірка |
| 6 | **osmdroid → MapLibre** (векторні карти, ключ MapTiler уже є) | Карти в кольорах теми (темна/світла), плавне масштабування, менше трафіку | 1–2 дні |
| 7 | **Room: `exportSchema = true`** + тест міграцій у `androidTest` | Оновлення бази не зламає листування (воно лише на телефоні) — QA для найдорожчої поломки | 0,5 дня |
| 8 | ✅ 08.12 — Firebase BOM 35.2, Coil 3.7 (+ мережевий модуль OkHttp) | Підтримка й безпека | зроблено |

Що лишати як є: Signal (libsignal), Firebase, Room, CameraX, WebRTC, Haze, Lottie — сучасні й підходять задачі.

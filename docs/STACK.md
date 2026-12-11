# Технології Dvoie — коротка база

Що з чого зроблено і навіщо. Подробиці по коду — **GUIDE.md**, ключі — **SECRETS.md**.

## Застосунок (Android)

| Що | Технологія | Навіщо |
|---|---|---|
| Мова | **Kotlin 2.4**, корутини | увесь код застосунку |
| Інтерфейс | **Jetpack Compose** (BOM 2026.12, Compose 1.13) + Material 3, Navigation Compose | екрани, анімації |
| Ефекти | Haze (матове скло), Lottie (анімації), Emoji2 picker | стилі, наліпки, емодзі |
| Швидкість | Baseline Profile (`baseline-prof.txt`) + profileinstaller | старт і перше гортання без «холодного» коду |
| Збірка | Gradle 9.9 (AGP 9.5, Kotlin вбудований), KSP 2.3, compileSdk 37.1, targetSdk 36 (від Android 8 / API 26) | збірки `debug`, `release` (сайт), `play` (Google Play) |
| Публікація | Gradle Play Publisher (`com.github.triplet.play`) | випуск у Play через API |
| Переклади | власний `L("…")` + `assets/i18n/*.json` | українська — ключ, англійська тощо |

## Дані на телефоні

| Що | Технологія |
|---|---|
| Локальна база | **Room 2.8 (SQLite), зашифрована SQLCipher 4** (`net.zetetic:sqlcipher-android`, ключ під Android Keystore — `data/DbCrypt.kt`; `sqlite3` на емуляторі її вже не прочитає — дивіться через e2e `dump`), версія схеми 14 (схеми — `android/app/schemas`), файл `dvoie.db`; окрема `dvoie_decoy.db` для коду під примусом |
| Налаштування | SharedPreferences |
| Фонові задачі | WorkManager (резервні копії, відкладені дії) |
| Зображення | Coil 3 + OkHttp (фото, GIF, кадри відео) |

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
| Обробка відео, прев'ю кружечків | Media3 1.11 (Transformer / Effect; ExoPlayer — пул беззвучних прев'ю) |
| Мапа, геопозиція | **MapLibre Native** (векторний стиль MapTiler, світлий/темний) + Google Play Location |
| «Зараз грає» | системний MediaSession (лише музичні застосунки) |

## Інші сервіси

| Що | Технологія |
|---|---|
| ШІ-помічник, розшифровка голосових | **Google Gemini API** (моделі 2.x Flash) |
| Резервні копії | Google Drive (`drive.file`), Dropbox, Nextcloud — зашифровані на телефоні |
| Магазин | Google Play Console + Play Developer API (сервісний акаунт) |
| Код | GitHub `guns96x/dvoie`, ліцензія AGPL-3.0 |

## Що замінили 08.12.2026 (огляд і впровадження)

Усі пропозиції огляду зроблено того ж дня:

| # | Що | Результат |
|---|---|---|
| 1 | **Baseline Profile** + profileinstaller | `baseline-prof.txt` зі сценаріїв на емуляторі (`tools/perf/profile.sh`) |
| 2 | Прев'ю кружечків **MediaPlayer → Media3 ExoPlayer** (пул) | плеєри не створюються на кожен кружечок; плавність гортання — та сама (заміри в межах шуму) |
| 3 | Свої **GlassDialog / GlassMenu / GlassSheet** | 49 діалогів, 14 панелей, 4 меню в склі стилю |
| 4 | **Material Icons → Lucide** | `material-icons-extended` прибрано |
| 5 | **Свіжий інструментарій** (прогнозований «назад» спробували — вимкнено 10.12) | AGP 9.5, Kotlin 2.4, Compose BOM 2026.12; спільні переходи (аватар у шапку) спробували — власник відмовився, прибрано |
| 6 | **osmdroid → MapLibre** | векторні мапи в кольорах теми; логотип і підписи MapTiler/OSM; 16 КБ-сторінки — так |
| 7 | **Room: схеми + тест міграцій** | `android/app/schemas`, `MigrationTest` у `qa.sh` |
| 8 | Firebase BOM 35.2, Coil 3.7 | підтримка й безпека |

Що лишати як є: Signal (libsignal), Firebase, Room, CameraX, WebRTC, Haze, Lottie — сучасні й підходять задачі.

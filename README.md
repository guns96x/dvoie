# Dvoie

Приватний месенджер для Android — для пар, родин і близьких. Наскрізне шифрування (Signal), дзвінки, голосові,
кружечки, капсули часу, тихий режим, зашифровані резервні копії у власне сховище.

**Почніть звідси → [docs/GUIDE.md](docs/GUIDE.md)** — що де лежить, як зібрати й опублікувати, як усе влаштовано.
ШІ-агентам — **[AGENTS.md](AGENTS.md)**: правила, база знань, ключі (без значень) і що чекає випуску.

Коротко:
- код застосунку — `android/` (Kotlin, Jetpack Compose);
- хмарні функції — `functions/`, сайт — `hosting/`;
- розповсюдження — лише Google Play (`:app:publishPlayBundle`, docs/PLAY.md), публікація — лише за командою власника.

## Код випущеної версії

Кожен випуск позначено міткою `vX.Y.Z`; архів чинної версії — https://dvoie-chat-1611.web.app/source.html
(source code of every released version: tags `vX.Y.Z`).

Зібрати: JDK 21, Android SDK, у папці `android` — `gradlew :app:assembleDebug`; потрібні власні `android/app/google-services.json`
(Firebase) і `android/keys.properties` (KLIPY, MapTiler, Dropbox — docs/SECRETS.md).

## Ліцензія

Dvoie — вільне програмне забезпечення під **GNU Affero General Public License v3.0** (див. `LICENSE`), бо використовує
libsignal (AGPL-3.0). Безпека не залежить від прихованості коду: ключі шифрування є лише на телефонах користувачів.
Ключі сервісів, підпис застосунку й налаштування Firebase у репозиторій не входять (`.gitignore`).

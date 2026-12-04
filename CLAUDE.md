# Інструкції для ШІ-асистентів

Спершу прочитайте **docs/GUIDE.md** — там карта коду, як збирати, як ходять повідомлення й де яка функція.

Головне:
- Відповідайте й пишіть коментарі **українською**.
- **Не публікуйте** (`publish.ps1`) без прямої команди власника «публікуй». «Не збирай» = лише `:app:compileDebugKotlin`.
- Перевірка: `cd android; .\gradlew.bat :app:compileDebugKotlin`, далі емулятор `pixel36` + `DebugDrawerActivity` (прапорці — у гіді).
- Не читайте реальні дані користувачів із продакшн-Firestore. Секрети (`keys.properties`, `keystore*`, `functions/.env`) не показуйте й не комітьте.
- Нове поле в `Msg` → міграція Room у `data/Db.kt` (+ поля в `Backup.msgJson/msgFrom`, якщо треба в копіях).
- Фонові корутини — через `safeScope` (`data/Safety.kt`).
- Рядки інтерфейсу — лише через `L("…")` (українська — ключ; підстановки `L("Чат з {0}", name)`). Новий рядок → переклад у
  `app/src/main/assets/i18n/en.json` (і в інші словники там): `py -I tools\i18n.py missing` покаже, чого бракує.
- Збірка потребує JDK 21: `$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-21.0.13.21-hotspot"` (системна Java 25 Gradle ламає).
- Версія для Google Play — тип збірки `play` (`:app:bundlePlay`), див. docs/PLAY.md.
- Додали чи змінили помітну функцію — оновіть docs/GUIDE.md.

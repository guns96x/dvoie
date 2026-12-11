# Правила R8 для Play-збірки (тип «play» у build.gradle.kts).
# Свій код рефлексії не використовує; зберігаємо лише те, до чого нативний код звертається за іменами.

# Читабельні стеки в журналі збоїв (CrashLog і Play Console) — розшифровуються через mapping.txt
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Signal (libsignal): JNI створює Java-об'єкти й читає поля за іменами — перейменування ламає шифрування
-keep class org.signal.libsignal.** { *; }
-dontwarn org.signal.libsignal.**

# SQLCipher (шифрування бази): нативна частина звертається до класів за іменами
-keep,includedescriptorclasses class net.zetetic.database.** { *; }
-keep,includedescriptorclasses interface net.zetetic.database.** { *; }
-dontwarn net.zetetic.database.**

# WebRTC (дзвінки): нативна частина викликає Java-методи за іменами
-keep class org.webrtc.** { *; }
-keep class io.getstream.webrtc.** { *; }
-dontwarn org.webrtc.**


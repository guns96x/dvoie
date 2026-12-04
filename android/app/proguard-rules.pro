# Правила R8 для Play-збірки (тип «play» у build.gradle.kts).
# Свій код рефлексії не використовує; зберігаємо лише те, до чого нативний код звертається за іменами.

# Читабельні стеки в журналі збоїв (CrashLog і Play Console) — розшифровуються через mapping.txt
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Signal (libsignal): JNI створює Java-об'єкти й читає поля за іменами — перейменування ламає шифрування
-keep class org.signal.libsignal.** { *; }
-dontwarn org.signal.libsignal.**

# WebRTC (дзвінки): нативна частина викликає Java-методи за іменами
-keep class org.webrtc.** { *; }
-keep class io.getstream.webrtc.** { *; }
-dontwarn org.webrtc.**

# osmdroid (карти): провайдери плиток і налаштування через рефлексію
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

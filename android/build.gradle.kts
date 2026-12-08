plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false   // лише версія Kotlin: AGP 9 має Kotlin вбудований
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.15" apply false
    id("com.google.gms.google-services") version "4.6.0" apply false
    id("com.github.triplet.play") version "4.1.2" apply false   // публікація в Google Play через API (docs/PLAY.md)
}

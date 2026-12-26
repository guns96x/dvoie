import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.gms.google-services")
    id("com.github.triplet.play")
}

val keys = Properties().apply {
    val f = rootProject.file("keys.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val ks = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "ua.dvoie.chat"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "ua.dvoie.chat"
        minSdk = 26
        targetSdk = 36
        versionCode = 80
        versionName = "2.23.4"
        // Журні-тести інтерфейсу на емуляторі (app/src/androidTest, docs/TESTING.md → «QA»)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "KLIPY_KEY", "\"${keys.getProperty("KLIPY_KEY", "")}\"")
        // Плитки карт для Play (geo/Geo.kt). Порожньо — OpenStreetMap, як раніше.
        buildConfigField("String", "MAPTILER_KEY", "\"${keys.getProperty("MAPTILER_KEY", "")}\"")
        // Dropbox для резервних копій (docs/GUIDE.md → «Резервні копії»). Ключ застосунку не секретний (PKCE), але живе в keys.properties.
        // false — сайтова збірка; true — лише в типі збірки «play» (нижче)
        buildConfigField("boolean", "PLAY", "false")
        val dropboxKey = keys.getProperty("DROPBOX_KEY", "")
        buildConfigField("String", "DROPBOX_KEY", "\"$dropboxKey\"")
        manifestPlaceholders["dropboxScheme"] = "db-" + dropboxKey.ifEmpty { "none" }
        // Лише 64-бітні телефони: бібліотека Signal нативна й важка (x86_64 — лише в тестовій збірці для емулятора).
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // Для вирізання налагоджувальних даних із нативних бібліотек: без цієї версії NDK Gradle мовчки лишає їх (libsignal — 74 МБ замість 6)
    ndkVersion = "27.2.12479018"

    packaging {
        // Signal-бібліотека везе ще й версії для комп'ютерів і тестові — у телефон вони не потрібні.
        resources { excludes += listOf("libsignal_jni*.so", "libsignal_jni*.dylib", "signal_jni*.dll", "assets/acknowledgments/libsignal-testing.md") }
        // Описи протоколів Google для розробників: застосунок працює з готовим кодом, а ці файли на телефоні не читає ніхто
        resources { excludes += "**/*.proto" }
        jniLibs {
            excludes += listOf("**/libsignal_jni_testing.so")
            useLegacyPackaging = false // система бере бібліотеки просто з APK: не лежать на телефоні двічі, запуск швидший; завантаження стискає сам Play
        }
    }

    // перелік ліцензій тестової частини libsignal — 45 КБ, яких у застосунку немає (packaging.resources на assets не діє)
    androidResources { ignoreAssetsPatterns += "libsignal-testing.md" }

    // Без keystore.properties (CI на GitHub) — release не підписується, debug — стандартним ключем
    val hasKs = ks.getProperty("storeFile") != null
    signingConfigs {
        if (hasKs) create("release") {
            storeFile = file(ks.getProperty("storeFile"))
            storePassword = ks.getProperty("storePassword")
            keyAlias = ks.getProperty("keyAlias")
            keyPassword = ks.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasKs) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            if (hasKs) signingConfig = signingConfigs.getByName("release")
            ndk { abiFilters += listOf("x86_64") }
            // Скільки коду зачіпають тести: -Pcov, далі tools/cov/run.sh (docs/TESTING.md → «Покриття»)
            if (project.hasProperty("cov")) { enableUnitTestCoverage = true; enableAndroidTestCoverage = true }
            // Заміри плавності (docs/GUIDE.md → «Плавність»): -Pperf — debug без налагодження, ART оптимізує як у релізі
            if (project.hasProperty("perf")) isDebuggable = false
            // Сценарії tools/e2e на коді, стисненому так само, як для Play: -Pr8 (після оновлення бібліотек — обов'язково)
            if (project.hasProperty("r8")) { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }
        }
        // Збірка для Google Play — єдиний канал з 21.12.2026: без дозволів, які Play не пропускає (маніфест — src/play).
        // .\gradlew.bat :app:bundlePlay → app/build/outputs/bundle/play/app-play.aab. Ключ підпису той самий.
        create("play") {
            initWith(getByName("release"))
            buildConfigField("boolean", "PLAY", "true")
            matchingFallbacks += listOf("release")
            // R8: Play вимагає оптимізації/обфускації коду (поріг 25%). Правила — proguard-rules.pro;
            // mapping.txt плагін публікації вантажить у Play сам, копія — releases/ (для стеків із CrashLog).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Лише для перевірки на емуляторі: .\gradlew.bat :app:bundlePlay -PemuAbi
            if (project.hasProperty("emuAbi")) ndk { abiFilters += listOf("x86_64") }
            // Імена функцій нативних бібліотек — окремо, лише для Play Console (падіння читаються), у телефон не їдуть
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true // потрібно бібліотеці Signal
    }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
    // Публікація в Play — лише для типу збірки «play» (налаштування — блок play {} нижче)
    playConfigs { register("play") { enabled.set(true) } }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }  // схеми бази для тесту міграцій (docs/TESTING.md)

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// Публікація в Google Play через API (Gradle Play Publisher). Ключ сервісного акаунта — android/play-api.json (не в git).
// Сторінка магазину — app/src/main/play/ (тексти й графіка). Лише тип збірки «play»:
//   .\gradlew.bat :app:publishPlayBundle      — AAB у закрите тестування (чернетка)
//   .\gradlew.bat :app:publishPlayListing     — сторінка магазину
play {
    enabled.set(false)
    serviceAccountCredentials.set(rootProject.file("play-api.json"))
    defaultToAppBundles.set(true)
    track.set("alpha")                                                  // закрите тестування
    releaseStatus.set(com.github.triplet.gradle.androidpublisher.ReleaseStatus.DRAFT)
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-storage")
    implementation("com.google.firebase:firebase-messaging")

    implementation("com.google.android.gms:play-services-auth:21.3.0") // доступ до Google Диска для резервних копій
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")

    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-process:2.11.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    // Baseline Profile (src/main/baseline-prof.txt, збирає tools/perf/profile.sh): гарячий код компілюється одразу
    // при встановленні — і з Play, і з сайту (APK), без «холодних» перших хвилин
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    implementation("net.zetetic:sqlcipher-android:4.22.0@aar")   // шифрування бази на телефоні (data/DbCrypt.kt)
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.13.0") // не нижче, ніж треба room-testing (тест міграцій)
    ksp("androidx.room:room-compiler:2.8.5")

    implementation("com.google.crypto.tink:tink-android:1.24.0")
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0") // картинки з мережі (аватарки, GIF, стікери)
    implementation("io.coil-kt.coil3:coil-video:3.7.0")
    implementation("io.coil-kt.coil3:coil-gif:3.7.0")
    implementation("androidx.emoji2:emoji2-emojipicker:1.7.0")
    implementation("com.airbnb.android:lottie-compose:6.7.1")
    implementation("io.getstream:stream-webrtc-android:1.3.10")
    implementation("androidx.biometric:biometric:1.4.0")
    implementation("org.maplibre.gl:android-sdk:13.8.0")   // векторні мапи (BSD-2-Clause), стиль MapTiler
    implementation("com.google.android.gms:play-services-location:21.4.0")
    implementation("com.android.installreferrer:installreferrer:2.2")   // з якого запрошення прийшли в Google Play (data/Invite.kt)
    implementation("com.google.android.gms:play-services-nearby:19.5.1") // мережа Dvoie: телефон до телефона без інтернету
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation("dev.chrisbanes.haze:haze:1.6.10") // справжнє матове скло (розмиття того, що під панеллю)
    implementation("org.signal:libsignal-android:0.86.5") // протокол Signal (Double Ratchet + PQXDH)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.signal:libsignal-client:0.86.5")
    testImplementation("org.json:json:20261213") // справжній org.json у юніт-тестах (в android.jar — заглушки)
    // Журні-тести інтерфейсу (androidTest): Compose UI test + раннер AndroidX
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.room:room-testing:2.8.5")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    implementation("androidx.media3:media3-transformer:1.11.2")
    implementation("androidx.media3:media3-effect:1.11.2")
    implementation("androidx.media3:media3-common:1.11.2")
    implementation("androidx.media3:media3-exoplayer:1.11.2")   // беззвучні прев'ю кружечків (пул плеєрів, VideoNote.kt)
    implementation("androidx.camera:camera-core:1.7.0")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-video:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("androidx.concurrent:concurrent-futures-ktx:1.3.0")
    implementation("com.google.guava:guava:33.8.0-android")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
}

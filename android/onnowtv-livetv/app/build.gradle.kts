plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace  = "tv.onnowtv.livetv"
    compileSdk = 34

    defaultConfig {
        applicationId = "tv.onnowtv.livetv"
        minSdk        = 23
        targetSdk     = 34
        versionCode   = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName   = (project.findProperty("versionName") as String?) ?: "1.0.0"
    }

    signingConfigs {
        create("release") {
            val ksPath = (project.findProperty("RELEASE_STORE_FILE")    as String?)
                ?: System.getenv("RELEASE_STORE_FILE")
            val ksPass = (project.findProperty("RELEASE_STORE_PASSWORD") as String?)
                ?: System.getenv("RELEASE_STORE_PASSWORD")
            val keyAls = (project.findProperty("RELEASE_KEY_ALIAS")     as String?)
                ?: System.getenv("RELEASE_KEY_ALIAS")
            val keyPas = (project.findProperty("RELEASE_KEY_PASSWORD")  as String?)
                ?: System.getenv("RELEASE_KEY_PASSWORD")
            if (ksPath != null && file(ksPath).exists()) {
                storeFile     = file(ksPath)
                storePassword = ksPass
                keyAlias      = keyAls
                keyPassword   = keyPas
            }
        }
    }

    val releaseStoreFileProp = (project.findProperty("RELEASE_STORE_FILE") as String?)
        ?: System.getenv("RELEASE_STORE_FILE")
    val hasReleaseKeystore = releaseStoreFileProp != null && file(releaseStoreFileProp).exists()

    buildTypes {
        getByName("release") {
            // v2.11.23 SECURITY — R8 obfuscation + resource shrink ON,
            // matching the main TV app.  Safe here: the codebase has no
            // reflection-by-name (no XML onClick, getIdentifier,
            // Class.forName or reflective JSON).  The earlier crash was
            // an unrelated portrait-layout NPE (fixed in 2.11.22).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        getByName("debug") {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        // media3's UnstableApi is annotated with
        // androidx.annotation.RequiresOptIn(level = ERROR).  The Kotlin
        // Gradle plugin recognises that and refuses to compile any code
        // that touches media3 builders/players unless we opt in here.
        freeCompilerArgs += listOf(
            "-opt-in=androidx.media3.common.util.UnstableApi",
        )
    }
    buildFeatures { viewBinding = true; buildConfig = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.conscryptMode", "OFF")
            it.systemProperty("roborazzi.test.record", "true")
            listOf("hub.shots", "hub.shots.dir", "hub.wait").forEach { k -> System.getProperty(k)?.let { v -> it.systemProperty(k, v) } }
        }
    }
    packaging {
        resources.excludes += setOf(
            "META-INF/AL2.0", "META-INF/LGPL2.1",
            "META-INF/DEPENDENCIES", "META-INF/LICENSE",
            "META-INF/NOTICE", "META-INF/*.kotlin_module",
        )
        // Compress libvlc inside the APK (~196 MB → ~80 MB) so downloads finish reliably; 32-bit x86 is unused.
        jniLibs.useLegacyPackaging = true
        jniLibs.excludes += setOf("lib/x86/**")
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.20.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-process:2.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // ExoPlayer (media3) for live HLS / TS playback.
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    // OkHttp data source so we can set a custom User-Agent + use
    // HTTP/2 + connection pooling for the Xtream MPEG-TS feeds —
    // some servers (like njala.ddns.me) reject the default
    // ExoPlayer user-agent string with HTTP 403.
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Image loading for channel logos.
    implementation("io.coil-kt:coil:2.6.0")
    implementation("com.google.zxing:core:3.5.3")

    // v2.10.14 — WorkManager for the every-12-hour background EPG
    // refresh (`tv.onnowtv.livetv.data.EpgRefreshWorker`).  Picks
    // up the worker that re-downloads + re-parses the XMLTV so
    // the on-disk EpgCache never goes stale even when the user
    // hasn't opened the app for days.
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // v2.16.38 — LibVLC as an alternative playback backend, selectable
    // in the player's settings cog.  ExoPlayer is still the default;
    // users who prefer VLC's broader codec support / faster tuning
    // characteristics can opt in.  Choice persists in SharedPrefs.
    // `libvlc-all` bundles every ABI (armv7 / arm64 / x86 / x86_64)
    // which inflates the APK by ~50-100 MB but keeps the build simple
    // — we don't need per-ABI splits for a private IPTV product.
    implementation("org.videolan.android:libvlc-all:3.6.0")
}


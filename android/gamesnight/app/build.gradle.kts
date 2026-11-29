plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "tv.onnow.gamesnight"; compileSdk = 34
    defaultConfig {
        applicationId = "tv.onnow.gamesnight"; minSdk = 21; targetSdk = 34
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "1.0.0"
    }
    sourceSets["main"].java.srcDir("/tmp/gn-merged/java"); sourceSets["main"].assets.srcDir("/tmp/gn-merged/assets")
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.all { it.systemProperty("shots", System.getProperty("shots") ?: ""); it.systemProperty("face", System.getProperty("face") ?: ""); it.maxHeapSize = "2g";  it.systemProperty("serve", System.getProperty("serve") ?: ""); it.systemProperty("port", System.getProperty("port") ?: ""); it.systemProperty("game", System.getProperty("game") ?: ""); it.testLogging { showStandardStreams = true } } }
}
dependencies {
    implementation("org.nanohttpd:nanohttpd-websocket:2.3.1")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
    if (file("/tmp/java-desktop.jar").isFile) testCompileOnly(files("/tmp/java-desktop.jar"))
}

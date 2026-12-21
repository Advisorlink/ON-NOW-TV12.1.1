plugins { id("com.android.library") }
android {
    namespace = "tv.onnow.railshot"; compileSdk = 34
    defaultConfig { minSdk = 21 }
    sourceSets["main"].java.srcDir("../app/src/main/java/tv/onnow/rail")
    sourceSets["main"].assets.srcDir("/tmp/railshot/assets")
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    testOptions { unitTests.isIncludeAndroidResources = true; unitTests.all { it.systemProperty("user.home", "/tmp/railshot/home"); it.systemProperty("robolectric.conscryptMode", "OFF"); it.maxHeapSize = "2g"; it.testLogging.showStandardStreams = true } }
}
dependencies { testImplementation("junit:junit:4.13.2"); testImplementation("org.robolectric:robolectric:4.11.1") }

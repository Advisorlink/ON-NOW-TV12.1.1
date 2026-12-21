pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral(); maven("https://jitpack.io") } }
rootProject.name = "gamesnight"
include(":app")

// Host pictures of the Retro Arcade menu (dev only): ./gradlew -Prailshot :railshot:testDebugUnitTest
if (providers.gradleProperty("railshot").isPresent) include(":railshot")

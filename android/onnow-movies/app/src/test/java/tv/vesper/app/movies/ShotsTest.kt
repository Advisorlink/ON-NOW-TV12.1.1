package tv.vesper.app.movies

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Not a test: -Dshots=dir draws the TV screens to pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [33], qualifiers = "w1280dp-h720dp-land-mdpi", application = Application::class)
class ShotsTest {
    @get:Rule(order = 0) val reg = object : TestWatcher() {
        override fun starting(d: Description) {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
            coil.Coil.setImageLoader(coil.ImageLoader.Builder(app).dispatcher(kotlinx.coroutines.Dispatchers.Unconfined).build())
            Store.profiles.clear(); Store.profiles += Profile("p1", "Dad", false, "fn-popcorn-fg"); Store.profile = Store.profiles[0]; Party.leave(); Nav.tab("home")
        }
    }
    @get:Rule(order = 1) val rule = createComposeRule()
    private val dir = System.getenv("SHOTS").orEmpty()
    private fun shot(name: String) { rule.waitForIdle(); Thread.sleep(400); rule.waitForIdle(); rule.onRoot().captureRoboImage("$dir/$name.png") }

    @Test fun pictures() {
        org.junit.Assume.assumeTrue(dir.isNotEmpty())
        val screen = androidx.compose.runtime.mutableStateOf("login")
        rule.setContent { TvCanvas { when (screen.value) { "login" -> TvLoginCard("https://onnowhub.com/signin.html?c=Demo1234abcd", "waiting"); "remote" -> TvLoginCard("", "off", startOnRemote = true); "settings" -> App(); else -> App() } } }
        shot("movies-login")
        rule.runOnUiThread { screen.value = "remote" }; shot("movies-login-remote")
        rule.runOnUiThread { Nav.tab("settings"); screen.value = "settings" }; shot("movies-settings")
        rule.runOnUiThread { Nav.tab("party") }; shot("movies-watch-together")
    }
}

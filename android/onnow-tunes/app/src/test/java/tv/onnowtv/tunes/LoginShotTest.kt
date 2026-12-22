package tv.onnowtv.tunes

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

/** Not a test: with SHOTS=dir set it draws the TV sign-in screen to a picture. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [33], qualifiers = "w1280dp-h720dp-land-mdpi", application = Application::class)
class LoginShotTest {
    @get:Rule(order = 0) val reg = object : TestWatcher() {
        override fun starting(d: Description) {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
            coil.Coil.setImageLoader(coil.ImageLoader.Builder(app).dispatcher(kotlinx.coroutines.Dispatchers.Unconfined).build())
            Account.init(app)
        }
    }
    @get:Rule(order = 1) val rule = createComposeRule()
    private val dir = System.getenv("SHOTS").orEmpty()

    @Test fun picture() {
        org.junit.Assume.assumeTrue(dir.isNotEmpty())
        rule.setContent { TvCanvas(true) { TvLoginCard("https://onnowhub.com/signin.html?c=Demo1234abcd", "waiting") } }
        rule.waitForIdle(); Thread.sleep(400); rule.waitForIdle()
        rule.onRoot().captureRoboImage("$dir/music-login.png")
    }
}

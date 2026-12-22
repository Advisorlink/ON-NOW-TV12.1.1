package tv.onnowtv.livetv

import android.app.Application
import android.os.Looper
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Not a test: with SHOTS=dir set it draws the TV sign-in screen to a picture. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w1280dp-h720dp-land-mdpi", application = Application::class)
class LoginShotTest {
    @Test fun picture() {
        val dir = System.getenv("SHOTS").orEmpty()
        org.junit.Assume.assumeTrue(dir.isNotEmpty())
        val a = Robolectric.buildActivity(LoginActivity::class.java).setup().get()
        a.showQr("https://onnowhub.com/signin.html?c=Demo1234abcd", "opened")
        shadowOf(Looper.getMainLooper()).idle()
        a.window.decorView.captureRoboImage("$dir/live-tv-login.png")
        a.findViewById<android.view.View>(R.id.login_use_remote).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, a.findViewById<android.view.View>(R.id.login_form_pane).visibility)
        a.window.decorView.captureRoboImage("$dir/live-tv-login-remote.png")
        a.findViewById<android.view.View>(R.id.login_use_phone).performClick()
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, a.findViewById<android.view.View>(R.id.login_qr_pane).visibility)
    }
}

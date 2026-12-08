package tv.onnow.kit

import android.app.Activity
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

/** Touchscreens: a tap is OK and a swipe is an arrow key, so every screen made for a remote also works on a tablet or phone. */
object Touch {
    private var x0 = 0f; private var y0 = 0f
    /** The key a finished gesture stands for, or 0 while the finger is still down. */
    fun key(e: MotionEvent, slop: Float): Int {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y }
            MotionEvent.ACTION_UP -> { val dx = e.x - x0; val dy = e.y - y0
                return if (abs(dx) < slop && abs(dy) < slop) KeyEvent.KEYCODE_DPAD_CENTER
                else if (abs(dx) > abs(dy)) (if (dx < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
                else if (dy < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN }
        }
        return 0
    }
    fun send(a: Activity, e: MotionEvent): Boolean {
        val k = key(e, a.window.decorView.width / 28f); if (k != 0) a.onKeyDown(k, KeyEvent(KeyEvent.ACTION_DOWN, k))
        return true
    }
}

package tv.onnow.snakes

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Small synthesised sounds, so the app ships no audio files. */
class Sfx {
    private val rate = 22050
    private val ui = Handler(Looper.getMainLooper())
    private fun tone(ms: Int, f0: Float, f1: Float, decay: Float, rattle: Boolean = false): AudioTrack? = runCatching {
        val n = rate * ms / 1000; val d = ShortArray(n); var ph = 0.0; val rnd = java.util.Random(7)
        for (i in 0 until n) {
            val u = i.toFloat() / n; ph += 2 * PI * (f0 + (f1 - f0) * u) / rate
            val v = if (rattle) (rnd.nextDouble() * 2 - 1) * (if ((i / 900) % 2 == 0) 1.0 else 0.15) else sin(ph)
            val env = exp(-decay * u.toDouble()) * minOf(1.0, i / 60.0) * minOf(1.0, (n - i) / 300.0)
            d[i] = (v * env * 11000).toInt().toShort()
        }
        @Suppress("DEPRECATION")
        AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, n * 2, AudioTrack.MODE_STATIC).also { it.write(d, 0, n) }
    }.getOrNull()

    private val dice = tone(450, 0f, 0f, 2.5f, true)
    private val climb = tone(900, 330f, 990f, 1.2f)
    private val slide = tone(1000, 880f, 150f, 1.2f)
    private val win = tone(1300, 523f, 1046f, 1.6f)
    private fun play(t: AudioTrack?) { runCatching { t ?: return; if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() } }

    private var rolls = 0; private var phase = 0
    fun on(s: Snap) {
        if (s.phase == 3 && phase != 3) play(win)
        else if (s.rolls != rolls) {
            play(dice)
            if (s.jump != 0) { val t = if (s.jump == 1) climb else slide; ui.postDelayed({ play(t) }, 650L + s.die * 225L) }
        }
        rolls = s.rolls; phase = s.phase
    }
    fun release() { ui.removeCallbacksAndMessages(null); listOf(dice, climb, slide, win).forEach { runCatching { it?.release() } } }
}

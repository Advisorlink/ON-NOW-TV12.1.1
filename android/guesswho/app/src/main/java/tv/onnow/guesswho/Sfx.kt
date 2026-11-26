package tv.onnow.guesswho

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Small synthesised sounds, so the app ships no audio files. */
class Sfx {
    private val rate = 22050
    private fun tone(ms: Int, f0: Float, f1: Float, decay: Float): AudioTrack? = runCatching {
        val n = rate * ms / 1000; val d = ShortArray(n); var ph = 0.0
        for (i in 0 until n) {
            val u = i.toFloat() / n; ph += 2 * PI * (f0 + (f1 - f0) * u) / rate
            val env = exp(-decay * u.toDouble()) * minOf(1.0, i / 60.0) * minOf(1.0, (n - i) / 300.0)
            d[i] = (sin(ph) * env * 11000).toInt().toShort()
        }
        @Suppress("DEPRECATION")
        AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, n * 2, AudioTrack.MODE_STATIC).also { it.write(d, 0, n) }
    }.getOrNull()

    private val yes = tone(500, 520f, 1040f, 1.5f)
    private val no = tone(550, 420f, 160f, 1.5f)
    private val flip = tone(90, 900f, 500f, 3f)
    private val win = tone(1300, 523f, 1046f, 1.6f)
    private fun play(t: AudioTrack?) { runCatching { t ?: return; if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() } }

    private var ev = 0; private var phase = 0; private var answer = 0; private var downs = 0
    fun on(s: Snap) {
        val d = s.down.sumOf { a -> a.count { it } }
        if (s.phase == 3 && phase != 3) play(win)
        else if (s.ev != ev && s.phase == 2) {
            if (s.answer != 0 && answer == 0) play(if (s.answer == 1) yes else no) else if (d != downs) play(flip)
        }
        ev = s.ev; phase = s.phase; answer = s.answer; downs = d
    }
    fun release() { listOf(yes, no, flip, win).forEach { runCatching { it?.release() } } }
}

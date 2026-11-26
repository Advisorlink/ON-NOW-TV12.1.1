package tv.onnow.fivesecond

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Small synthesised sounds, so the app ships no audio files. */
class Sfx {
    private val rate = 22050
    private fun tone(ms: Int, f0: Float, f1: Float, decay: Float, wobble: Float = 0f, square: Boolean = false): AudioTrack? = runCatching {
        val n = rate * ms / 1000; val d = ShortArray(n); var ph = 0.0
        for (i in 0 until n) {
            val u = i.toFloat() / n; val f = (f0 + (f1 - f0) * u) * (1f + wobble * sin(2 * PI * 9 * i / rate).toFloat())
            ph += 2 * PI * f / rate
            var v = sin(ph); if (square) v = if (v > 0) 0.5 else -0.5
            val env = exp(-decay * u.toDouble()) * minOf(1.0, i / 60.0) * minOf(1.0, (n - i) / 300.0)
            d[i] = (v * env * 11000).toInt().toShort()
        }
        @Suppress("DEPRECATION")
        AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, n * 2, AudioTrack.MODE_STATIC).also { it.write(d, 0, n) }
    }.getOrNull()

    private val timer = tone(5000, 1250f, 260f, 0.25f, 0.06f)
    private val good = tone(700, 880f, 1320f, 2.5f)
    private val bad = tone(650, 150f, 95f, 1f, square = true)
    private val win = tone(1300, 523f, 1046f, 1.6f, 0.02f)
    private val pop = tone(140, 500f, 900f, 3f)
    private fun play(t: AudioTrack?) { runCatching { t ?: return; if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() } }
    private fun halt(t: AudioTrack?) { runCatching { if (t?.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop() } }

    private var step = -1; private var results = 0; private var phase = 0
    fun on(s: Snap) {
        val st = if (s.phase == 1) s.step else -1
        if (st != step) { if (st == 2) play(timer) else halt(timer); if (st == 1) play(pop) }
        if (s.phase == 2 && phase != 2) play(win)
        else if (s.results != results && s.phase == 1) play(if (s.lastOk) good else bad)
        step = st; results = s.results; phase = s.phase
    }
    fun release() { listOf(timer, good, bad, win, pop).forEach { runCatching { it?.release() } } }
}

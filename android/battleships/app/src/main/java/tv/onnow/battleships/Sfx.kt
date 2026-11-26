package tv.onnow.battleships

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Small synthesised sounds, so the app ships no audio files. */
class Sfx {
    private val rate = 22050
    private fun tone(ms: Int, f0: Float, f1: Float, decay: Float, noise: Float = 0f): AudioTrack? = runCatching {
        val n = rate * ms / 1000; val d = ShortArray(n); var ph = 0.0; val rnd = java.util.Random(3)
        for (i in 0 until n) {
            val u = i.toFloat() / n; ph += 2 * PI * (f0 + (f1 - f0) * u) / rate
            val env = exp(-decay * u.toDouble()) * minOf(1.0, i / 60.0) * minOf(1.0, (n - i) / 300.0)
            d[i] = ((sin(ph) * (1 - noise) + (rnd.nextDouble() * 2 - 1) * noise) * env * 12000).toInt().toShort()
        }
        @Suppress("DEPRECATION")
        AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, n * 2, AudioTrack.MODE_STATIC).also { it.write(d, 0, n) }
    }.getOrNull()

    private val hit = tone(700, 150f, 45f, 3f, 0.6f)
    private val miss = tone(450, 700f, 250f, 3f, 0.35f)
    private val sunk = tone(1300, 320f, 50f, 2f, 0.45f)
    private val radar = tone(700, 700f, 1500f, 2f)
    private val win = tone(1300, 523f, 1046f, 1.6f)
    private fun play(t: AudioTrack?) { runCatching { t ?: return; if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() } }

    private var ev = 0; private var phase = 0; private var step = 0
    fun on(s: Snap) {
        if (s.phase == 3 && phase != 3) play(win)
        else if (s.ev != ev && s.phase == 2 && s.step == 1 && step == 0) play(if (s.lastKind == 1) radar else if (s.lastSunk >= 0) sunk else if (s.lastHits > 0) hit else miss)
        ev = s.ev; phase = s.phase; step = s.step
    }
    fun release() { listOf(hit, miss, sunk, radar, win).forEach { runCatching { it?.release() } } }
}

package tv.onnow.chess

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Small synthesised sounds, so the app ships no audio files. */
class Sfx {
    private val rate = 22050
    private fun tone(ms: Int, f0: Float, f1: Float, decay: Float, square: Boolean = false): AudioTrack? = runCatching {
        val n = rate * ms / 1000; val d = ShortArray(n); var ph = 0.0
        for (i in 0 until n) {
            val u = i.toFloat() / n; ph += 2 * PI * (f0 + (f1 - f0) * u) / rate
            var v = sin(ph); if (square) v = if (v > 0) 0.6 else -0.6
            val env = exp(-decay * u.toDouble()) * minOf(1.0, i / 60.0) * minOf(1.0, (n - i) / 200.0)
            d[i] = (v * env * 12000).toInt().toShort()
        }
        @Suppress("DEPRECATION")
        AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, n * 2, AudioTrack.MODE_STATIC).also { it.write(d, 0, n) }
    }.getOrNull()

    private val move = tone(90, 420f, 180f, 5f)
    private val alert = tone(380, 660f, 990f, 3f)
    private val over = tone(900, 523f, 784f, 2.2f)
    private fun play(t: AudioTrack?) { runCatching { t ?: return; if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() } }

    private var moves = 0; private var game = -1; private var phase = 0
    fun on(s: Snap) {
        if (s.gameId != game) { game = s.gameId; moves = 0 }
        if (s.phase == 2 && phase != 2) play(over)
        else if (s.sans.size != moves && s.sans.isNotEmpty()) play(if (s.check >= 0) alert else move)
        moves = s.sans.size; phase = s.phase
    }
    fun release() { listOf(move, alert, over).forEach { runCatching { it?.release() } } }
}

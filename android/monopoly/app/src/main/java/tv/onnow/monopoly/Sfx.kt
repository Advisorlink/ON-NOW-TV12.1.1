package tv.onnow.monopoly

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Small synthesised sounds, so the app ships no audio files. */
class Sfx {
    private val rate = 22050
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
    private val step = tone(120, 520f, 760f, 3f)
    private val zap = tone(500, 700f, 140f, 2f)
    private val win = tone(1300, 523f, 1046f, 1.6f)
    private fun play(t: AudioTrack?) { runCatching { t ?: return; if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() } }

    private val cash = tone(380, 1200f, 2100f, 4f)
    private var rolls = 0; private var phase = 0; private var sum = 0; private var owned = 0; private var jailed = 0; private var card = ""
    fun on(s: Snap) {
        val total = s.seats.sumOf { it.pos }; val own = s.owner.count { it >= 0 } + s.houses.sum(); val inJail = s.seats.count { it.jail }
        if (s.phase == 3 && phase != 3) play(win)
        else if (s.rolls != rolls) play(dice)
        else if (inJail > jailed && s.phase == 2) play(zap)
        else if (own > owned && s.phase == 2) play(cash)
        else if (s.card.isNotEmpty() && s.card != card) play(step)
        else if (total != sum && s.phase == 2) play(step)
        rolls = s.rolls; phase = s.phase; sum = total; owned = own; jailed = inJail; card = s.card
    }
    fun release() { listOf(dice, step, zap, win, cash).forEach { runCatching { it?.release() } } }
}

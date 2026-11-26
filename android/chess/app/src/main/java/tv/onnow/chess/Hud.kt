package tv.onnow.chess

import android.content.Context
import android.graphics.*
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.math.abs

/** Flat layer over the board: title screen with the QR code, the two player plates, the move list and the result. */
class Hud(ctx: Context, private val hub: Hub) : View(ctx) {
    var url: String? = null
        set(v) { if (v != field) { field = v; qr = v?.let { makeQr(it) }; postInvalidate() } }
    private var qr: Bitmap? = null
    private val pcs = arrayOf("w", "b").map { c -> (0..5).map { i -> ctx.assets.open("web/$c$i.png").use { BitmapFactory.decodeStream(it) } } }
    private val logo = ctx.assets.open("web/logo.png").use { BitmapFactory.decodeStream(it) }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private val r = RectF()

    private fun makeQr(s: String): Bitmap {
        val m = QRCodeWriter().encode(s, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
        val b = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.RGB_565)
        for (y in 0 until m.height) for (x in 0 until m.width) b.setPixel(x, y, if (m.get(x, y)) Color.BLACK else Color.WHITE)
        return b
    }
    private fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT, max: Float = 0f) {
        p.shader = null; p.style = Paint.Style.FILL; p.typeface = bold; p.textSize = size; p.color = color; p.textAlign = align
        var t = s
        if (max > 0f) while (t.length > 1 && p.measureText(t) > max) t = t.dropLast(2) + "…"
        cv.drawText(t, x, y - (p.descent() + p.ascent()) / 2, p)
    }
    private fun panel(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float, fill: Int, stroke: Int, sw: Float = 3f) {
        r.set(l, t, rt, b); p.shader = null; p.style = Paint.Style.FILL; p.color = fill; cv.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = stroke; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
    }
    private fun gold(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, label: String) {
        val rad = (b - t) / 2
        panel(cv, l - 7, t - 7, rt + 7, b + 7, rad + 7, 0x3335D6FF, 0x5535D6FF, 8f)
        r.set(l, t, rt, b); p.shader = LinearGradient(0f, t, 0f, b, 0xFF123A5C.toInt(), 0xFF050D1A.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, rad, rad, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = 0xFF35D6FF.toInt(); cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
        text(cv, label, (l + rt) / 2, (t + b) / 2, 32f, Color.WHITE, Paint.Align.CENTER)
    }
    private fun image(cv: Canvas, b: Bitmap, l: Float, t: Float, w: Float) { r.set(l, t, l + w, t + w * b.height / b.width); p.shader = null; cv.drawBitmap(b, null, r, p) }

    /** One player's plate with the pieces they have taken. */
    private fun plate(cv: Canvas, s: Snap, white: Boolean, x: Float, y: Float) {
        val turn = s.phase == 1 && s.whiteTurn == white; val on = if (white) s.wOn else s.bOn
        if (turn) panel(cv, x - 8, y - 8, x + 428, y + 148, 34f, 0x3335D6FF, 0x8835D6FF.toInt(), 8f)
        panel(cv, x, y, x + 420, y + 140, 28f, if (turn) 0xF0071A2A.toInt() else 0xE60C0C14.toInt(), if (turn) 0xFF35D6FF.toInt() else 0xFF4A4A5C.toInt(), if (turn) 5f else 3f)
        image(cv, pcs[if (white) 0 else 1][5], x + 8, y + 8, 64f)
        text(cv, if (white) s.wName else s.bName, x + 84, y + 34, 30f, max = 320f)
        text(cv, if (!on) "away" else if (turn && s.thinking) "thinking…" else if (turn) "to move" else if (white) "White" else "Black", x + 84, y + 70, 22f, if (turn) 0xFF8AE9FF.toInt() else 0xFF9A9AAC.toInt())
        val start = intArrayOf(8, 2, 2, 2, 1); var cx = x + 84
        for (t in 4 downTo 0) {
            val left = s.board.count { it == (if (white) -(t + 1) else t + 1) }
            repeat((start[t] - left).coerceAtLeast(0)) { image(cv, pcs[if (white) 1 else 0][t], cx, y + 90, 32f); cx += 20f }
        }
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap
        val k = width / 1920f; cv.save(); cv.scale(k, k); val H = height / k
        if (s.phase == 0) {
            p.shader = LinearGradient(0f, 0f, 0f, 360f, 0xCC050308.toInt(), 0, Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 1920f, 360f, p); p.shader = null
            text(cv, "ON NOW", 60f, 60f, 30f); text(cv, "/  GAME NIGHT", 196f, 60f, 30f, 0xFF35D6FF.toInt())
            image(cv, logo, 960f - 210f, 4f, 420f)
            val n = s.lobby.size
            gold(cv, 60f, 150f, 520f, 236f, if (n == 0) "Waiting for players" else if (n == 1) "▶  OK: Play the Computer" else "▶  Press OK to Play")
            s.lobby.take(4).forEachIndexed { i, name ->
                panel(cv, 60f, 276f + i * 84f, 520f, 346f + i * 84f, 35f, 0xE60C0C14.toInt(), if (i < 2) 0xFFFF2E9A.toInt() else 0xFF4A4A5C.toInt())
                image(cv, pcs[i % 2][if (i < 2) 5 else 0], 72f, 280f + i * 84f, 48f); text(cv, name, 134f, 311f + i * 84f, 30f, max = 250f)
                if (i >= 2) text(cv, "watching", 506f, 311f + i * 84f, 20f, 0xFF9A9AAC.toInt(), Paint.Align.RIGHT)
            }
            val ty = 300f + minOf(4, n) * 84f
            text(cv, "One phone plays the computer", 60f, ty, 24f, 0xFFC8C8D8.toInt()); text(cv, "Two phones play each other", 60f, ty + 36f, 24f, 0xFFC8C8D8.toInt())
            panel(cv, 1540f, H - 470f, 1880f, H - 40f, 30f, 0xF00C0C14.toInt(), 0xFFFF2E9A.toInt(), 4f)
            val q = qr
            if (q != null) { r.set(1570f, H - 448f, 1850f, H - 168f); p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true
                text(cv, "Join Game", 1710f, H - 132f, 36f, align = Paint.Align.CENTER); text(cv, "Scan with your phone", 1710f, H - 94f, 22f, 0xFFC8C8D8.toInt(), Paint.Align.CENTER)
                text(cv, url.orEmpty().removePrefix("http://"), 1710f, H - 62f, 24f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER) }
            else { text(cv, "Connect this box", 1710f, H - 280f, 28f, 0xFFFF2E9A.toInt(), Paint.Align.CENTER); text(cv, "to Wi-Fi to play", 1710f, H - 240f, 28f, 0xFFFF2E9A.toInt(), Paint.Align.CENTER) }
        } else {
            text(cv, "ON NOW", 60f, 60f, 30f); text(cv, "/  GAME NIGHT", 196f, 60f, 30f, 0xFF35D6FF.toInt())
            plate(cv, s, false, 40f, 120f); plate(cv, s, true, 40f, H - 200f)
            image(cv, logo, 1600f, 36f, 280f)
            val rows = (s.sans.size + 1) / 2; val first = maxOf(0, rows - 12)
            panel(cv, 1500f, 130f, 1880f, 206f + maxOf(1, rows - first) * 40f, 28f, 0xE60C0C14.toInt(), 0xFF4A4A5C.toInt())
            text(cv, "Moves", 1528f, 166f, 26f, 0xFF35D6FF.toInt())
            if (rows == 0) text(cv, "White moves first", 1528f, 216f, 24f, 0xFF9A9AAC.toInt())
            for (i in first until rows) {
                val y = 216f + (i - first) * 40f; val lastRow = i == rows - 1
                text(cv, "${i + 1}.", 1528f, y, 24f, 0xFF8090C8.toInt())
                text(cv, s.sans[i * 2], 1596f, y, 26f, if (lastRow && s.sans.size % 2 == 1) 0xFF8AE9FF.toInt() else Color.WHITE)
                s.sans.getOrNull(i * 2 + 1)?.let { text(cv, it, 1740f, y, 26f, if (lastRow) 0xFF8AE9FF.toInt() else Color.WHITE) }
            }
        }
        val age = System.currentTimeMillis() - s.msgAt
        if (s.msg.isNotEmpty() && age < 3200 && s.phase != 2) {
            p.typeface = bold; p.textSize = 38f; val w = p.measureText(s.msg) + 90f
            panel(cv, 960f - w / 2, H - 116f, 960f + w / 2, H - 40f, 38f, 0xF00C0C14.toInt(), 0xFFFF2E9A.toInt(), 4f)
            text(cv, s.msg, 960f, H - 78f, 38f, 0xFFFFFFFF.toInt(), Paint.Align.CENTER)
            postInvalidateDelayed(3250 - age)
        }
        if (s.phase == 2) {
            p.color = 0x99050308.toInt(); cv.drawRect(0f, 0f, 1920f, H, p)
            panel(cv, 560f, H / 2 - 190f, 1360f, H / 2 + 190f, 50f, 0xF00C0C14.toInt(), 0xFFFF2E9A.toInt(), 6f)
            text(cv, s.title, 960f, H / 2 - 100f, 68f, 0xFFFFFFFF.toInt(), Paint.Align.CENTER, 740f)
            text(cv, s.sub, 960f, H / 2 - 20f, 32f, 0xFFC8C8D8.toInt(), Paint.Align.CENTER, 740f)
            gold(cv, 740f, H / 2 + 60f, 1180f, H / 2 + 136f, "▶  Press OK to play again")
        }
        cv.restore()
    }
}

package tv.onnow.guesswho

import android.content.Context
import android.graphics.*
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Flat layer over the 3D table: logo, the two player pills, the question banner, lobby and winner. */
class Hud(ctx: Context, private val hub: Hub) : View(ctx) {
    var url: String? = null
        set(v) { if (v != field) { field = v; qr = v?.let { makeQr(it) }; postInvalidate() } }
    private var qr: Bitmap? = null
    private val logo = ctx.assets.open("web/logo.png").use { BitmapFactory.decodeStream(it) }
    private val faces = ctx.assets.open("web/faces.jpg").use { BitmapFactory.decodeStream(it) }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private val r = RectF(); private val src = Rect()
    private val navy = 0xF0080A24.toInt(); private val blue = 0xFF2E9BFF.toInt(); private val soft = 0xFFB9C6FF.toInt(); private val gold = 0xFFFFD34D.toInt()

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
    private fun neon(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float, fill: Int, line: Int, sw: Float = 4f) {
        r.set(l - 5, t - 5, rt + 5, b + 5); p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 10f; p.color = (line and 0xFFFFFF) or 0x44000000; cv.drawRoundRect(r, rad + 5, rad + 5, p)
        r.set(l, t, rt, b); p.style = Paint.Style.FILL; p.color = fill; cv.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = line; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
    }
    private fun button(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, label: String) {
        val rad = (b - t) / 2; neon(cv, l, t, rt, b, rad, 0xFF0A3A66.toInt(), 0xFF5CD4FF.toInt(), 5f)
        text(cv, label, (l + rt) / 2, (t + b) / 2, 30f, Color.WHITE, Paint.Align.CENTER)
    }
    private fun image(cv: Canvas, b: Bitmap, l: Float, t: Float, w: Float) { r.set(l, t, l + w, t + w * b.height / b.width); p.shader = null; cv.drawBitmap(b, null, r, p) }
    private fun card(cv: Canvas, i: Int, cx: Float, top: Float, w: Float) {
        val h = w * 1.2f; p.shader = null; p.style = Paint.Style.FILL; p.color = 0xFFFFC61A.toInt(); r.set(cx - w / 2 - 8, top - 8, cx + w / 2 + 8, top + h + 8); cv.drawRoundRect(r, 16f, 16f, p)
        src.set(i % 6 * 160, i / 6 * 192, i % 6 * 160 + 160, i / 6 * 192 + 192); r.set(cx - w / 2, top, cx + w / 2, top + h); cv.drawBitmap(faces, src, r, p)
    }

    /** Round badge with a person, the name and how many faces are still standing. */
    private fun pill(cv: Canvas, v: SeatView?, c: Int, x: Float, y: Float, hot: Boolean, game: Boolean) {
        val col = Art.COLORS[c]; val w = 400f; val h = 84f
        neon(cv, x + 40f, y + 8f, x + w, y + h - 8f, 34f, if (hot) 0xF0182048.toInt() else navy, if (hot) Color.WHITE else col, if (hot) 5f else 3f)
        p.color = 0xFF080A24.toInt(); cv.drawCircle(x + 42f, y + 42f, 44f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = col; cv.drawCircle(x + 42f, y + 42f, 42f, p); p.style = Paint.Style.FILL
        cv.save(); val clip = Path(); clip.addCircle(x + 42f, y + 42f, 38f, Path.Direction.CW); cv.clipPath(clip)
        p.color = col; cv.drawCircle(x + 42f, y + 32f, 15f, p); r.set(x + 14f, y + 52f, x + 70f, y + 110f); cv.drawOval(r, p); cv.restore()
        if (v == null) { text(cv, "Waiting for a phone…", x + 98f, y + 42f, 24f, soft, max = 290f); return }
        text(cv, v.name, x + 98f, y + (if (game) 30f else 42f), 26f, if (v.on) Color.WHITE else 0x99FFFFFF.toInt(), max = if (v.wins > 0) 210f else 280f)
        if (game) text(cv, if (v.on) "${v.left} faces left" else "Phone disconnected", x + 98f, y + 58f, 22f, 0xFFFFE27A.toInt())
        if (v.wins > 0) text(cv, "★ ${v.wins}", x + w - 22f, y + (if (game) 30f else 42f), 24f, gold, Paint.Align.RIGHT)
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap; val now = System.currentTimeMillis()
        val k = width / 1920f; cv.save(); cv.scale(k, k); val H = height / k
        val game = s.phase != 0
        image(cv, logo, 960f - 210f, 6f, 420f)
        for (c in 0..1) pill(cv, s.seats.firstOrNull { it.color == c }, c, if (c == 0) 40f else 1480f, 30f, s.phase == 2 && s.turn == c, game)
        if (s.waiting > 0 && game) text(cv, "${s.waiting} watching", 1880f, 136f, 22f, soft, Paint.Align.RIGHT)
        if (s.phase == 0) {
            p.color = 0x99040616.toInt(); cv.drawRect(0f, 200f, 1920f, H, p)
            val t = H / 2 - 190f
            neon(cv, 480f, t, 1440f, t + 500f, 46f, navy, 0xFFFF2E9A.toInt(), 5f)
            val q = qr
            if (q != null) { r.set(520f, t + 40f, 880f, t + 400f); p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true
                text(cv, url.orEmpty().removePrefix("http://"), 700f, t + 440f, 26f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER) }
            else { text(cv, "Connect this box", 700f, t + 200f, 30f, gold, Paint.Align.CENTER); text(cv, "to Wi-Fi to play", 700f, t + 244f, 30f, gold, Paint.Align.CENTER) }
            text(cv, "Two players, two phones", 1160f, t + 70f, 38f, align = Paint.Align.CENTER)
            text(cv, "Scan the code with each phone", 1160f, t + 118f, 24f, soft, Paint.Align.CENTER)
            for (c in 0..1) { val v = s.seats.firstOrNull { it.color == c }
                p.color = Art.COLORS[c]; cv.drawCircle(950f, t + 196f + c * 62f, 16f, p)
                text(cv, v?.name ?: "Waiting…", 984f, t + 196f + c * 62f, 30f, if (v != null) Color.WHITE else 0x88FFFFFF.toInt(), max = 400f) }
            if (s.seats.size == 2) button(cv, 940f, t + 330f, 1380f, t + 402f, "▶  Press OK to Play")
            else text(cv, if (s.msg.isNotEmpty() && now - s.msgAt < 3200) s.msg else "Waiting for both players", 1160f, t + 366f, 26f, gold, Paint.Align.CENTER, 440f)
            text(cv, "Ask aloud. Your friend answers on their phone.", 1160f, t + 446f, 22f, soft, Paint.Align.CENTER, 500f)
        }
        val cur = s.seats.firstOrNull { it.color == s.turn }; val opp = s.seats.firstOrNull { it.color == 1 - s.turn }
        if (s.phase == 2 && cur != null && opp != null) {
            if (s.step == 0) {
                neon(cv, 510f, H - 132f, 1410f, H - 28f, 44f, navy, Art.COLORS[cur.color], 5f)
                text(cv, "${cur.name}: ask a yes or no question", 960f, H - 96f, 34f, Color.WHITE, Paint.Align.CENTER, 840f)
                text(cv, "${opp.name} answers on their phone", 960f, H - 56f, 24f, soft, Paint.Align.CENTER, 840f)
            } else {
                val yes = s.answer == 1; val col = if (yes) 0xFF39E06A.toInt() else 0xFFFF4A55.toInt()
                neon(cv, 610f, H - 150f, 1310f, H - 28f, 50f, navy, col, 6f)
                text(cv, if (yes) "YES!" else "NO!", 960f, H - 108f, 60f, col, Paint.Align.CENTER)
                text(cv, "${cur.name} is flipping faces down", 960f, H - 56f, 24f, soft, Paint.Align.CENTER, 640f)
            }
        }
        if (s.phase == 3) s.seats.firstOrNull { it.color == s.winner }?.let { v ->
            val loser = s.seats.first { it.color != s.winner }; val right = s.guess == s.secret[loser.color]
            p.color = 0xB3040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p)
            val t = H / 2 - 320f
            neon(cv, 510f, t, 1410f, t + 640f, 56f, navy, gold, 6f)
            text(cv, "${v.name} wins!", 960f, t + 70f, 68f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, 820f)
            val who = if (right) v else loser
            text(cv, "${who.name} guessed ${Faces.NAMES.getOrElse(s.guess) { "?" }}: ${if (right) "correct!" else "wrong!"}", 960f, t + 134f, 28f, if (right) 0xFF7DFF6A.toInt() else 0xFFFF8A90.toInt(), Paint.Align.CENTER, 820f)
            s.seats.forEachIndexed { i, sv -> val cx = 760f + i * 400f
                if (s.secret[sv.color] in 0 until Faces.N) card(cv, s.secret[sv.color], cx, t + 196f, 200f)
                text(cv, "${sv.name}'s person", cx, t + 478f, 26f, Art.COLORS[sv.color], Paint.Align.CENTER, 360f) }
            button(cv, 740f, t + 534f, 1180f, t + 606f, "▶  Press OK to play again")
        }
        cv.restore()
    }
}

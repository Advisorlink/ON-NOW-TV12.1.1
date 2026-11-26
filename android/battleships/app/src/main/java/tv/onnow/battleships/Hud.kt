package tv.onnow.battleships

import android.content.Context
import android.graphics.*
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Flat layer over the 3D table: logo, the two player pills, the shot banner, lobby and winner. */
class Hud(ctx: Context, private val hub: Hub) : View(ctx) {
    var url: String? = null
        set(v) { if (v != field) { field = v; qr = v?.let { makeQr(it) }; postInvalidate() } }
    private var qr: Bitmap? = null
    private val logo = ctx.assets.open("web/logo.png").use { BitmapFactory.decodeStream(it) }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private val r = RectF()
    private val navy = 0xF0080A24.toInt(); private val soft = 0xFFB9C6FF.toInt(); private val gold = 0xFFFFD34D.toInt()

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

    /** Round badge, the name and how the fleet is doing. */
    private fun pill(cv: Canvas, v: SeatView?, c: Int, x: Float, y: Float, hot: Boolean, phase: Int) {
        val col = Art.COLORS[c]; val w = 430f; val h = 84f
        neon(cv, x + 40f, y + 8f, x + w, y + h - 8f, 34f, if (hot) 0xF0182048.toInt() else navy, if (hot) Color.WHITE else col, if (hot) 5f else 3f)
        p.color = 0xFF080A24.toInt(); cv.drawCircle(x + 42f, y + 42f, 44f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = col; cv.drawCircle(x + 42f, y + 42f, 42f, p); p.style = Paint.Style.FILL
        cv.save(); val clip = Path(); clip.addCircle(x + 42f, y + 42f, 38f, Path.Direction.CW); cv.clipPath(clip)
        p.color = col; cv.drawCircle(x + 42f, y + 32f, 15f, p); r.set(x + 14f, y + 52f, x + 70f, y + 110f); cv.drawOval(r, p); cv.restore()
        if (v == null) { text(cv, if (c == 0) "Waiting for a phone…" else "Phone or computer", x + 98f, y + 42f, 24f, soft, max = 320f); return }
        val game = phase != 0
        text(cv, v.name, x + 98f, y + (if (game) 30f else 42f), 26f, if (v.on || v.bot) Color.WHITE else 0x99FFFFFF.toInt(), max = if (v.wins > 0) 230f else 310f)
        if (game) text(cv, if (!v.on && !v.bot) "Phone disconnected" else if (phase == 1) (if (v.ready) "Fleet ready" else "Placing ships…") else "${v.left} ships left · ${v.hits} hits", x + 98f, y + 58f, 22f, 0xFFFFE27A.toInt(), max = 320f)
        if (v.wins > 0) text(cv, "★ ${v.wins}", x + w - 22f, y + (if (game) 30f else 42f), 24f, gold, Paint.Align.RIGHT)
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap; val now = System.currentTimeMillis()
        val k = width / 1920f; cv.save(); cv.scale(k, k); val H = height / k
        image(cv, logo, 960f - 230f, 4f, 460f)
        for (c in 0..1) pill(cv, s.seats.firstOrNull { it.color == c }, c, if (c == 0) 40f else 1450f, 30f, s.phase == 2 && s.turn == c, s.phase)
        if (s.phase != 0) for (c in 0..1) s.seats.firstOrNull { it.color == c }?.let { text(cv, "${it.name}'s waters", if (c == 0) 82f else 1880f, 138f, 22f, Art.COLORS[c], if (c == 0) Paint.Align.LEFT else Paint.Align.RIGHT, 420f) }
        if (s.phase == 0) {
            p.color = 0x99040616.toInt(); cv.drawRect(0f, 200f, 1920f, H, p)
            val t = H / 2 - 190f
            neon(cv, 480f, t, 1440f, t + 500f, 46f, navy, 0xFF2E9BFF.toInt(), 5f)
            val q = qr
            if (q != null) { r.set(520f, t + 40f, 880f, t + 400f); p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true
                text(cv, url.orEmpty().removePrefix("http://"), 700f, t + 440f, 26f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER) }
            else { text(cv, "Connect this box", 700f, t + 200f, 30f, gold, Paint.Align.CENTER); text(cv, "to Wi-Fi to play", 700f, t + 244f, 30f, gold, Paint.Align.CENTER) }
            text(cv, "Scan to join", 1160f, t + 70f, 40f, align = Paint.Align.CENTER)
            text(cv, "Two phones play each other", 1160f, t + 120f, 24f, soft, Paint.Align.CENTER)
            text(cv, "One phone plays the computer", 1160f, t + 152f, 24f, soft, Paint.Align.CENTER)
            for (c in 0..1) { val v = s.seats.firstOrNull { it.color == c }
                p.color = Art.COLORS[c]; cv.drawCircle(950f, t + 226f + c * 58f, 16f, p)
                text(cv, v?.name ?: if (c == 1 && s.seats.size == 1) "Computer" else "Waiting…", 984f, t + 226f + c * 58f, 30f, if (v != null) Color.WHITE else 0x88FFFFFF.toInt(), max = 400f) }
            if (s.seats.isNotEmpty()) button(cv, 940f, t + 340f, 1380f, t + 412f, "▶  Press OK to Play")
            else text(cv, if (s.msg.isNotEmpty() && now - s.msgAt < 3200) s.msg else "Waiting for players", 1160f, t + 376f, 26f, gold, Paint.Align.CENTER, 440f)
            text(cv, "Sunk ships appear here. Your fleet stays on your phone.", 1160f, t + 452f, 21f, soft, Paint.Align.CENTER, 500f)
        }
        val cur = s.seats.firstOrNull { it.color == s.turn }; val opp = s.seats.firstOrNull { it.color == 1 - s.turn }
        if (s.phase == 1) {
            neon(cv, 560f, H - 124f, 1360f, H - 28f, 44f, navy, 0xFF2E9BFF.toInt(), 5f)
            text(cv, "Place your ships on your phone", 960f, H - 92f, 34f, Color.WHITE, Paint.Align.CENTER, 740f)
            text(cv, "Drag to move, tap to turn, then press Ready", 960f, H - 54f, 24f, soft, Paint.Align.CENTER, 740f)
        }
        if (s.phase == 2 && cur != null && opp != null) {
            if (s.step == 0) {
                neon(cv, 560f, H - 124f, 1360f, H - 28f, 44f, navy, Art.COLORS[cur.color], 5f)
                text(cv, "${cur.name}: choose a target", 960f, H - 92f, 34f, Color.WHITE, Paint.Align.CENTER, 740f)
                text(cv, "Firing into ${opp.name}'s waters", 960f, H - 54f, 24f, soft, Paint.Align.CENTER, 740f)
            } else {
                val col = if (s.lastKind == 1) 0xFF46F0FF.toInt() else if (s.lastHits > 0) 0xFFFF5A3A.toInt() else 0xFFBFE8FF.toInt()
                val big = if (s.lastKind == 1) "RADAR SCAN" else if (s.lastSunk >= 0) "SUNK: ${Fleet.NAMES[s.lastSunk].uppercase()}!" else if (s.lastKind == 2) (if (s.lastHits > 0) "ROW STRIKE: ${s.lastHits} HIT${if (s.lastHits > 1) "S" else ""}!" else "ROW STRIKE: ALL MISSED") else if (s.lastHits > 0) "HIT!" else "MISS"
                neon(cv, 560f, H - 140f, 1360f, H - 28f, 50f, navy, col, 6f)
                text(cv, big, 960f, H - 100f, 52f, col, Paint.Align.CENTER, 740f)
                text(cv, if (s.lastKind == 1) "${cur.name} sees the results on their phone" else "${cur.name} fired into ${opp.name}'s waters", 960f, H - 52f, 24f, soft, Paint.Align.CENTER, 740f)
            }
        }
        if (s.phase == 3) s.seats.firstOrNull { it.color == s.winner }?.let { v ->
            neon(cv, 510f, H - 190f, 1410f, H - 24f, 56f, navy, gold, 6f)
            text(cv, "${v.name} wins!", 800f, H - 132f, 56f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, 520f)
            text(cv, "Every enemy ship sunk", 800f, H - 74f, 26f, soft, Paint.Align.CENTER, 520f)
            button(cv, 1070f, H - 143f, 1380f, H - 71f, "▶  OK: again")
        }
        cv.restore()
    }
}

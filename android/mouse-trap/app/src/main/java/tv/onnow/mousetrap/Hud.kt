package tv.onnow.mousetrap

import android.content.Context
import android.graphics.*
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Flat layer over the board: title screen with the QR code, player plates, messages, the winner. */
class Hud(ctx: Context, private val hub: Hub) : View(ctx) {
    var url: String? = null
        set(v) { if (v != field) { field = v; qr = v?.let { makeQr(it) }; postInvalidate() } }
    private var qr: Bitmap? = null
    private val mice = (0..3).map { i -> ctx.assets.open("web/m$i.png").use { BitmapFactory.decodeStream(it) } }
    private val logo = ctx.assets.open("web/logo.png").use { BitmapFactory.decodeStream(it) }
    private val cheese = ctx.assets.open("web/cheese.png").use { BitmapFactory.decodeStream(it) }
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
        panel(cv, l - 8, t - 8, rt + 8, b + 8, 30f, 0x40FFB300, 0x66FFC400, 8f)
        r.set(l, t, rt, b); p.shader = LinearGradient(0f, t, 0f, b, 0xFFFFE066.toInt(), 0xFFF08400.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 24f, 24f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFFFF3B0.toInt(); cv.drawRoundRect(r, 24f, 24f, p); p.style = Paint.Style.FILL
        text(cv, label, (l + rt) / 2, (t + b) / 2, 36f, 0xFF3B1C00.toInt(), Paint.Align.CENTER)
    }
    private fun image(cv: Canvas, b: Bitmap, l: Float, t: Float, w: Float, alpha: Int = 255) { r.set(l, t, l + w, t + w * b.height / b.width); p.shader = null; p.alpha = alpha; cv.drawBitmap(b, null, r, p); p.alpha = 255 }

    private fun plate(cv: Canvas, v0: SeatView, x: Float, y: Float, turn: Boolean, busy: Boolean = false) {
        val v = if (busy && !v0.alive) SeatView(v0.name, v0.color, v0.cheese, true, v0.on, v0.pos, v0.wins) else v0
        if (turn) panel(cv, x - 8, y - 8, x + 348, y + 108, 34f, 0x33FFC400, 0x88FFC400.toInt(), 8f)
        panel(cv, x, y, x + 340, y + 100, 28f, if (turn) 0xF02A1E06.toInt() else 0xE60D1230.toInt(), if (turn) 0xFFFFD24A.toInt() else 0xFF5B6CB8.toInt(), if (turn) 5f else 3f)
        image(cv, mice[v.color.coerceIn(0, 3)], x + 10, y + 8, 84f, if (v.alive) 255 else 90)
        text(cv, v.name, x + 104, y + 32, 30f, if (!v.alive) 0xFF8D93AA.toInt() else Color.WHITE, max = 220f)
        if (!v.alive) text(cv, "TRAPPED", x + 104, y + 72, 24f, 0xFFFF6B5E.toInt())
        else { image(cv, cheese, x + 104, y + 54, 40f); text(cv, v.cheese.toString(), x + 152, y + 72, 30f, 0xFFFFE27A.toInt())
            if (!v.on) text(cv, "away", x + 322, y + 72, 20f, 0xFF9AA0B8.toInt(), Paint.Align.RIGHT) else if (v.wins > 0) text(cv, "★ ${v.wins}", x + 322, y + 72, 24f, 0xFFFFD34D.toInt(), Paint.Align.RIGHT) }
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap
        val k = width / 1920f; cv.save(); cv.scale(k, k); val H = height / k
        text(cv, "ON NOW", 60f, 60f, 30f); text(cv, "/  GAME NIGHT", 196f, 60f, 30f, 0xFF35D6FF.toInt())
        if (s.phase == 0) {
            p.shader = LinearGradient(0f, 0f, 0f, 420f, 0xB3040616.toInt(), 0, Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 1920f, 420f, p); p.shader = null
            text(cv, "ON NOW", 60f, 60f, 30f); text(cv, "/  GAME NIGHT", 196f, 60f, 30f, 0xFF35D6FF.toInt())
            image(cv, logo, 960f - 270f, 24f, 540f)
            panel(cv, 1500f, 32f, 1880f, 100f, 34f, 0xE60D1230.toInt(), 0xFF5B6CB8.toInt()); text(cv, "${s.seats.size} / 4 Players", 1676f, 66f, 32f, align = Paint.Align.CENTER)
            p.color = if (s.seats.size >= 2) 0xFF35E04A.toInt() else 0xFFFFB300.toInt(); cv.drawCircle(1846f, 66f, 12f, p)
            gold(cv, 60f, 150f, 400f, 240f, if (s.seats.size >= 2) "▶  Press OK to Play" else "Waiting for players")
            s.seats.take(4).forEachIndexed { i, v -> plate(cv, v, 60f, 280f + i * 116f, false) }
            if (s.seats.size < 2) text(cv, "Two to four players, each on their own phone", 60f, 290f + s.seats.size * 116f + 30f, 24f, 0xFFB9C6FF.toInt())
            val q = qr
            panel(cv, 1540f, H - 470f, 1880f, H - 40f, 30f, 0xF00D1230.toInt(), 0xFF4D8DFF.toInt(), 4f)
            if (q != null) { r.set(1570f, H - 448f, 1850f, H - 168f); p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true
                text(cv, "Join Game", 1710f, H - 132f, 36f, align = Paint.Align.CENTER); text(cv, "Scan with your phone", 1710f, H - 94f, 22f, 0xFFB9C6FF.toInt(), Paint.Align.CENTER)
                text(cv, url.orEmpty().removePrefix("http://"), 1710f, H - 62f, 24f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER) }
            else { text(cv, "Connect this box", 1710f, H - 280f, 28f, 0xFFFFD34D.toInt(), Paint.Align.CENTER); text(cv, "to Wi-Fi to play", 1710f, H - 240f, 28f, 0xFFFFD34D.toInt(), Paint.Align.CENTER) }
        } else {
            s.seats.take(4).forEachIndexed { i, v -> plate(cv, v, 40f, 110f + i * 120f, s.phase == 1 && i == s.turn && !s.busy, s.busy) }
            panel(cv, 1560f, 32f, 1880f, 100f, 34f, 0xE60D1230.toInt(), if (s.built >= Tiles.PARTS) 0xFFFF6B5E.toInt() else 0xFF5B6CB8.toInt())
            text(cv, if (s.built >= Tiles.PARTS) "Trap is ready!" else "Trap  ${s.built} / ${Tiles.PARTS}", 1720f, 66f, 32f, if (s.built >= Tiles.PARTS) 0xFFFF8A80.toInt() else Color.WHITE, Paint.Align.CENTER)
            image(cv, logo, 1660f, 116f, 220f)
            if (s.waiting > 0) text(cv, "${s.waiting} waiting for the next game", 40f, H - 40f, 24f, 0xFFB9C6FF.toInt())
        }
        val age = System.currentTimeMillis() - s.msgAt
        if (s.msg.isNotEmpty() && age < 3200) {
            p.typeface = bold; p.textSize = 42f; val w = p.measureText(s.msg) + 100f
            panel(cv, 960f - w / 2, H - 132f, 960f + w / 2, H - 48f, 42f, 0xF0101636.toInt(), 0xFFFFD34D.toInt(), 4f)
            text(cv, s.msg, 960f, H - 90f, 42f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER)
            postInvalidateDelayed(3250 - age)
        }
        if (s.phase == 2 && s.winner in s.seats.indices && !s.busy) {
            p.color = 0xB3040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p); val v = s.seats[s.winner]
            panel(cv, 560f, H / 2 - 300f, 1360f, H / 2 + 300f, 56f, 0xF00D1230.toInt(), 0xFFFFD34D.toInt(), 6f)
            image(cv, mice[v.color.coerceIn(0, 3)], 960f - 140f, H / 2 - 280f, 280f)
            text(cv, "${v.name} wins!", 960f, H / 2 + 70f, 72f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, 740f)
            text(cv, "The last mouse free", 960f, H / 2 + 140f, 30f, 0xFFB9C6FF.toInt(), Paint.Align.CENTER)
            gold(cv, 760f, H / 2 + 186f, 1160f, H / 2 + 262f, "▶  Press OK to play again")
        }
        cv.restore()
    }
}

package tv.onnow.fivesecond

import android.content.Context
import android.graphics.*
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Flat layer over the board: title screen with the QR code, player plates, the card, the five-second timer and the winner. */
class Hud(ctx: Context, private val hub: Hub) : View(ctx) {
    var url: String? = null
        set(v) { if (v != field) { field = v; qr = v?.let { makeQr(it) }; postInvalidate() } }
    private var qr: Bitmap? = null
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
    private fun wrap(s: String, size: Float, max: Float): List<String> {
        p.typeface = bold; p.textSize = size; val out = ArrayList<String>(); var line = ""
        for (w in s.split(" ")) { val t = if (line.isEmpty()) w else "$line $w"; if (p.measureText(t) > max && line.isNotEmpty()) { out += line; line = w } else line = t }
        if (line.isNotEmpty()) out += line; return out
    }
    private fun block(cv: Canvas, s: String, x: Float, y: Float, size: Float, max: Float, color: Int) {
        val l = wrap(s, size, max); val gap = size * 1.22f
        l.forEachIndexed { i, t -> text(cv, t, x, y + (i - (l.size - 1) / 2f) * gap, size, color, Paint.Align.CENTER) }
    }
    private fun panel(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float, fill: Int, stroke: Int, sw: Float = 3f) {
        r.set(l, t, rt, b); p.shader = null; p.style = Paint.Style.FILL; p.color = fill; cv.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = stroke; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
    }
    private fun gold(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, label: String) {
        panel(cv, l - 8, t - 8, rt + 8, b + 8, 30f, 0x40FFB300, 0x66FFC400, 8f)
        r.set(l, t, rt, b); p.shader = LinearGradient(0f, t, 0f, b, 0xFFFFE066.toInt(), 0xFFF08400.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 24f, 24f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFFFF3B0.toInt(); cv.drawRoundRect(r, 24f, 24f, p); p.style = Paint.Style.FILL
        text(cv, label, (l + rt) / 2, (t + b) / 2, 34f, 0xFF3B1C00.toInt(), Paint.Align.CENTER)
    }
    private fun image(cv: Canvas, b: Bitmap, l: Float, t: Float, w: Float) { r.set(l, t, l + w, t + w * b.height / b.width); p.shader = null; cv.drawBitmap(b, null, r, p) }

    private fun plate(cv: Canvas, v: SeatView, x: Float, y: Float, hot: Boolean, game: Boolean) {
        if (hot) panel(cv, x - 6, y - 6, x + 346, y + 90, 30f, 0x33FFC400, 0x88FFC400.toInt(), 6f)
        panel(cv, x, y, x + 340, y + 84, 24f, if (hot) 0xF02A1E06.toInt() else 0xE6170A3A.toInt(), if (hot) 0xFFFFD24A.toInt() else 0xFF8A5BE0.toInt(), if (hot) 5f else 3f)
        Art.pawn(cv, p, x + 38, y + 76, 66f, Art.COLORS[v.color.coerceIn(0, 7)]); p.shader = null
        text(cv, v.name, x + 78, y + 28, 28f, if (v.on) Color.WHITE else 0xFF9AA0B8.toInt(), max = 250f)
        if (game) {
            r.set(x + 78, y + 52, x + 250, y + 68); p.color = 0xFF2A1560.toInt(); cv.drawRoundRect(r, 8f, 8f, p)
            r.set(x + 78, y + 52, x + 78 + 172f * v.pos / Game.GOAL, y + 68); p.color = Art.COLORS[v.color.coerceIn(0, 7)]; cv.drawRoundRect(r, 8f, 8f, p)
            text(cv, "${v.pos}/${Game.GOAL}", x + 326, y + 60, 22f, 0xFFFFE27A.toInt(), Paint.Align.RIGHT)
        } else if (v.wins > 0) text(cv, "★ ${v.wins}", x + 78, y + 60, 22f, 0xFFFFD34D.toInt())
        if (!v.on) text(cv, "away", x + 326, y + 28, 18f, 0xFF9AA0B8.toInt(), Paint.Align.RIGHT)
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap; val now = System.currentTimeMillis()
        val k = width / 1920f; cv.save(); cv.scale(k, k); val H = height / k
        text(cv, "ON NOW", 60f, 60f, 30f); text(cv, "/  GAME NIGHT", 196f, 60f, 30f, 0xFF35D6FF.toInt())
        if (s.phase == 0) {
            image(cv, logo, 960f - 230f, 20f, 460f)
            panel(cv, 1500f, 32f, 1880f, 100f, 34f, 0xE6170A3A.toInt(), 0xFF8A5BE0.toInt()); text(cv, "${s.seats.size} / 8 Players", 1676f, 66f, 32f, align = Paint.Align.CENTER)
            p.color = if (s.seats.size >= 2) 0xFF35E04A.toInt() else 0xFFFFB300.toInt(); cv.drawCircle(1846f, 66f, 12f, p)
            panel(cv, 1500f, 116f, 1880f, 216f, 28f, 0xE6170A3A.toInt(), 0xFF8A5BE0.toInt())
            text(cv, if (s.pack == 1) "Cards: Family + Adults" else "Cards: Family", 1690f, 150f, 28f, 0xFFFFE27A.toInt(), Paint.Align.CENTER)
            text(cv, "◀ ▶ on the remote to change", 1690f, 188f, 20f, 0xFFC9B8FF.toInt(), Paint.Align.CENTER)
            gold(cv, 60f, 130f, 400f, 214f, if (s.seats.size >= 2) "▶  Press OK to Play" else "Waiting for players")
            s.seats.take(8).forEachIndexed { i, v -> plate(cv, v, 60f, 246f + i * 96f, false, false) }
            if (s.seats.size < 2) text(cv, "Two to eight players, each on their own phone", 60f, 270f + s.seats.size * 96f, 24f, 0xFFC9B8FF.toInt())
            panel(cv, 1540f, H - 470f, 1880f, H - 40f, 30f, 0xF0170A3A.toInt(), 0xFFFF8F00.toInt(), 4f)
            val q = qr
            if (q != null) { r.set(1570f, H - 448f, 1850f, H - 168f); p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true
                text(cv, "Join Game", 1710f, H - 132f, 36f, align = Paint.Align.CENTER); text(cv, "Scan with your phone", 1710f, H - 94f, 22f, 0xFFC9B8FF.toInt(), Paint.Align.CENTER)
                text(cv, url.orEmpty().removePrefix("http://"), 1710f, H - 62f, 24f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER) }
            else { text(cv, "Connect this box", 1710f, H - 280f, 28f, 0xFFFFD34D.toInt(), Paint.Align.CENTER); text(cv, "to Wi-Fi to play", 1710f, H - 240f, 28f, 0xFFFFD34D.toInt(), Paint.Align.CENTER) }
        } else {
            s.seats.take(8).forEachIndexed { i, v -> plate(cv, v, 40f, 104f + i * 98f, s.phase == 1 && i == s.hot, true) }
            image(cv, logo, 1640f, 16f, 240f)
            if (s.waiting > 0) text(cv, "${s.waiting} waiting for the next game", 40f, H - 30f, 22f, 0xFFC9B8FF.toInt())
            if (s.phase == 1) card(cv, s, now)
        }
        val age = now - s.msgAt
        if (s.msg.isNotEmpty() && age < 3200 && s.phase != 2) {
            p.typeface = bold; p.textSize = 38f; val w = p.measureText(s.msg) + 90f
            panel(cv, 900f - w / 2, H - 112f, 900f + w / 2, H - 36f, 38f, 0xF0170A3A.toInt(), 0xFFFFD34D.toInt(), 4f)
            text(cv, s.msg, 900f, H - 74f, 38f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER)
            postInvalidateDelayed(3250 - age)
        }
        if (s.phase == 2 && s.winner in s.seats.indices) {
            p.color = 0xB3040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p); val v = s.seats[s.winner]
            panel(cv, 560f, H / 2 - 290f, 1360f, H / 2 + 290f, 56f, 0xF0170A3A.toInt(), 0xFFFFD34D.toInt(), 6f)
            Art.pawn(cv, p, 960f, H / 2 + 10f, 260f, Art.COLORS[v.color.coerceIn(0, 7)]); p.shader = null
            text(cv, "${v.name} wins!", 960f, H / 2 + 80f, 72f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, 740f)
            text(cv, "First to the middle of the board", 960f, H / 2 + 146f, 30f, 0xFFC9B8FF.toInt(), Paint.Align.CENTER)
            gold(cv, 740f, H / 2 + 190f, 1180f, H / 2 + 262f, "▶  Press OK to play again")
        }
        cv.restore()
        if (s.phase == 1 && (s.step == 1 || s.step == 2)) postInvalidateOnAnimation()
    }

    /** The card and the timer on the right-hand side. */
    private fun card(cv: Canvas, s: Snap, now: Long) {
        val l = 1440f; val rt = 1890f; val cx = (l + rt) / 2; val who = s.seats.getOrNull(s.hot)?.name.orEmpty()
        panel(cv, l - 8, 122f, rt + 8, 498f, 40f, 0x40FF8F00, 0x66FFB300, 8f)
        if (s.card.isEmpty()) {
            r.set(l, 130f, rt, 490f); p.shader = LinearGradient(l, 130f, rt, 490f, 0xFFFF9800.toInt(), 0xFFE65100.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 34f, 34f, p); p.shader = null
            text(cv, "5", cx, 290f, 220f, 0x55FFFFFF, Paint.Align.CENTER); text(cv, "NAME 3…", cx, 430f, 44f, Color.WHITE, Paint.Align.CENTER)
        } else {
            panel(cv, l, 130f, rt, 490f, 34f, 0xFFFFFDF5.toInt(), 0xFFFF8F00.toInt(), 6f)
            r.set(l, 130f, rt, 214f); p.color = 0xFFFF8F00.toInt(); cv.drawRoundRect(r, 34f, 34f, p); cv.drawRect(l, 180f, rt, 214f, p)
            text(cv, "NAME 3", cx, 172f, 46f, Color.WHITE, Paint.Align.CENTER)
            val size = if (s.card.length > 44) 38f else 46f
            block(cv, s.card, cx, 352f, size, rt - l - 50f, 0xFF2A0A66.toInt())
        }
        val cy = 690f; val rad = 118f; val age = now - s.stepAt
        p.style = Paint.Style.FILL; p.color = 0xE6170A3A.toInt(); cv.drawCircle(cx, cy, rad + 22f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 22f; p.strokeCap = Paint.Cap.ROUND; p.color = 0xFF3A2080.toInt(); cv.drawCircle(cx, cy, rad, p)
        r.set(cx - rad, cy - rad, cx + rad, cy + rad)
        var line = ""; var big = ""; var bigCol = Color.WHITE
        when (s.step) {
            0 -> { big = "?"; line = if (s.card.isEmpty()) "$who, tap your phone when you are ready" else "$who, same card! Tap when you are ready" }
            1 -> { val f = (age.toFloat() / Game.READ).coerceIn(0f, 1f); p.color = 0xFF35D6FF.toInt(); cv.drawArc(r, -90f, 360f * f, false, p); big = "…"; line = "Get ready, $who" }
            2 -> { val left = (Game.TIME - age).coerceIn(0L, Game.TIME); val f = left.toFloat() / Game.TIME
                p.color = if (left < 2000) 0xFFFF4D3D.toInt() else 0xFFFFB300.toInt(); cv.drawArc(r, -90f, -360f * f, false, p)
                big = ((left + 999) / 1000).toString(); bigCol = if (left < 2000) 0xFFFF7A6E.toInt() else 0xFFFFE27A.toInt(); line = "GO, $who! Name three!" }
            3 -> { big = "?"; bigCol = 0xFF35D6FF.toInt(); line = "Time! ${s.judge} decides on their phone" }
            else -> { p.color = if (s.lastOk) 0xFF35E04A.toInt() else 0xFFFF4D3D.toInt(); cv.drawCircle(cx, cy, rad, p); big = if (s.lastOk) "✔" else "✘"; bigCol = p.color }
        }
        p.strokeCap = Paint.Cap.BUTT; p.style = Paint.Style.FILL
        text(cv, big, cx, cy, 130f, bigCol, Paint.Align.CENTER)
        if (line.isNotEmpty()) block(cv, line, cx, 884f, 30f, rt - l, 0xFFFFE9A0.toInt())
    }
}

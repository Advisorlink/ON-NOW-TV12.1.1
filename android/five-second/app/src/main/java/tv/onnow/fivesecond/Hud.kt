package tv.onnow.fivesecond

import tv.onnow.kit.Skin

import android.content.Context
import android.graphics.*
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Flat layer over the 3D table: logo, coloured player pills, the question panel, the round and the countdown. */
class Hud(ctx: Context, private val hub: Hub) : View(ctx) {
    var url: String? = null
        set(v) { if (v != field) { field = v; postInvalidate() } }
    private var qr: Bitmap? = null
    private val logo = ctx.assets.open("web/logo.png").use { BitmapFactory.decodeStream(it) }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private val r = RectF()
    private val navy = 0xF0080A24.toInt(); private val blue = 0xFF2E7BFF.toInt(); private val soft = 0xFFB9C6FF.toInt()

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
    /** Dark panel with a neon outline and a soft glow of the same colour. */
    private fun neon(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float, fill: Int, line: Int, sw: Float = 4f) {
        r.set(l - 5, t - 5, rt + 5, b + 5); p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 10f; p.color = (line and 0xFFFFFF) or 0x44000000; cv.drawRoundRect(r, rad + 5, rad + 5, p)
        r.set(l, t, rt, b); p.style = Paint.Style.FILL; p.color = fill; cv.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = line; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
    }
    private fun button(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, label: String) {
        val rad = (b - t) / 2; neon(cv, l, t, rt, b, rad, 0xFF0B7A2A.toInt(), 0xFF6CFF8E.toInt(), 5f)
        r.set(l + 6, t + 6, rt - 6, (t + b) / 2); p.color = 0x33FFFFFF; cv.drawRoundRect(r, rad, rad, p)
        text(cv, label, (l + rt) / 2, (t + b) / 2, 32f, Color.WHITE, Paint.Align.CENTER)
    }
    private fun image(cv: Canvas, b: Bitmap, l: Float, t: Float, w: Float) { r.set(l, t, l + w, t + w * b.height / b.width); p.shader = null; cv.drawBitmap(b, null, r, p) }
    private fun dark(c: Int, k: Float) = Color.rgb((Color.red(c) * k).toInt(), (Color.green(c) * k).toInt(), (Color.blue(c) * k).toInt())

    /** Coloured pill: piece, name, and the space the player is on. */
    private fun pill(cv: Canvas, v: SeatView, x: Float, y: Float, h: Float, hot: Boolean, game: Boolean) {
        val c = Art.COLORS[v.color.coerceIn(0, 7)]; val w = 400f; val rad = h / 2
        if (hot) { r.set(x - 8, y - 8, x + w + 8, y + h + 8); p.style = Paint.Style.STROKE; p.strokeWidth = 8f; p.color = 0xAAFFFFFF.toInt(); cv.drawRoundRect(r, rad + 8, rad + 8, p); p.style = Paint.Style.FILL }
        r.set(x, y, x + w, y + h); p.shader = LinearGradient(0f, y, 0f, y + h, c, dark(c, 0.45f), Shader.TileMode.CLAMP); cv.drawRoundRect(r, rad, rad, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = if (v.on) 0xCCFFFFFF.toInt() else 0x55FFFFFF; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
        p.color = 0xFF080A24.toInt(); cv.drawCircle(x + rad, y + rad, rad - 3, p)
        Skin.face(context, cv, p, v.name, v.color, x + rad, y + rad, rad - 5, Color.WHITE); if (hot) Skin.glow(cv, p, x, y, x + w, y + h, rad, c)
        text(cv, v.name, x + h + 12, y + rad, h * 0.46f, if (v.on) Color.WHITE else 0xAAFFFFFF.toInt(), max = w - h - (if (game) 120f else 90f))
        val tag = if (game) (if (v.pos <= 0) "0" else if (v.pos >= Game.GOAL) "★" else if (v.pos in Game.DANGER) "!" else Game.label(v.pos)) else if (v.wins > 0) "★${v.wins}" else ""
        if (tag.isNotEmpty()) { r.set(x + w - 96, y + 6, x + w - 6, y + h - 6); p.color = 0xFF080A24.toInt(); cv.drawRoundRect(r, rad, rad, p); text(cv, tag, x + w - 51, y + rad, h * 0.5f, Color.WHITE, Paint.Align.CENTER) }
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap; val now = System.currentTimeMillis()
        val k = Skin.w(this) / 1920f; cv.save(); cv.scale(k, k); val H = Skin.h(this) / k; Skin.stage(this, cv, p, H)
        image(cv, logo, 960f - 160f, 4f, 320f)
        val n = minOf(8, s.seats.size); val ph = if (n > 4) 58f else 72f; val gap = ph + 10f
        if (s.phase == 0) {
            neon(cv, 1500f, 32f, 1880f, 100f, 34f, navy, blue); text(cv, "$n / 8 PLAYERS", 1690f, 66f, 32f, align = Paint.Align.CENTER)
            neon(cv, 1500f, 120f, 1880f, 216f, 28f, navy, 0xFFB04DFF.toInt())
            text(cv, if (s.pack == 1) "Cards: Family + Adults" else "Cards: Family", 1690f, 152f, 28f, 0xFFFFE27A.toInt(), Paint.Align.CENTER)
            text(cv, "◀ ▶ on the remote to change", 1690f, 190f, 20f, soft, Paint.Align.CENTER)
            s.seats.take(8).forEachIndexed { i, v -> pill(cv, v, 40f, 222f + i * gap, ph, false, false) }
            val by = 222f + n * gap + 8f
            if (n >= 2) button(cv, 40f, by, 440f, by + 76f, "▶  Press OK to Play") else { neon(cv, 40f, by, 440f, by + 76f, 38f, navy, blue); text(cv, "Waiting for players", 240f, by + 38f, 30f, soft, Paint.Align.CENTER) }
            neon(cv, 1540f, H - 470f, 1880f, H - 40f, 30f, navy, 0xFFFF3B3B.toInt())
            val q = qr
            if (q != null) { r.set(1570f, H - 448f, 1850f, H - 168f); p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true
                text(cv, "Join Game", 1710f, H - 132f, 36f, align = Paint.Align.CENTER); text(cv, "Scan with your phone", 1710f, H - 94f, 22f, soft, Paint.Align.CENTER)
                text(cv, url.orEmpty().removePrefix("http://"), 1710f, H - 62f, 24f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER) }
            else { text(cv, "Phones in the room", 1710f, H - 280f, 28f, 0xFFFFD34D.toInt(), Paint.Align.CENTER); text(cv, "join by themselves", 1710f, H - 240f, 28f, 0xFFFFD34D.toInt(), Paint.Align.CENTER) }
        } else {
            neon(cv, 1580f, 32f, 1880f, 100f, 34f, navy, blue); text(cv, "ROUND ${s.round}", 1730f, 66f, 34f, align = Paint.Align.CENTER)
            s.seats.take(8).forEachIndexed { i, v -> pill(cv, v, 40f, 222f + i * gap, ph, s.phase == 1 && i == s.hot, true) }
            if (s.waiting > 0) text(cv, "${s.waiting} waiting for the next game", 1880f, 130f, 22f, soft, Paint.Align.RIGHT)
            if (s.phase == 1) question(cv, s, now, 222f + n * gap + 14f, H)
        }
        val age = now - s.msgAt
        if (s.msg.isNotEmpty() && age < 3200 && s.phase != 2) {
            p.typeface = bold; p.textSize = 36f; val w = p.measureText(s.msg) + 90f
            neon(cv, 960f - w / 2, 180f, 960f + w / 2, 252f, 36f, navy, 0xFFFFD34D.toInt())
            text(cv, s.msg, 960f, 216f, 36f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER)
            postInvalidateDelayed(3250 - age)
        }
        if (s.phase == 2 && s.winner in s.seats.indices) {
            p.color = 0xB3040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p); val v = s.seats[s.winner]
            neon(cv, 560f, H / 2 - 290f, 1360f, H / 2 + 290f, 56f, navy, 0xFFFFD34D.toInt(), 6f)
            Art.pawn(cv, p, 960f, H / 2 + 10f, 260f, Art.COLORS[v.color.coerceIn(0, 7)]); p.shader = null
            text(cv, "${v.name} wins!", 960f, H / 2 + 80f, 72f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, 740f)
            text(cv, "First to the FINISH", 960f, H / 2 + 146f, 30f, soft, Paint.Align.CENTER)
            button(cv, 740f, H / 2 + 190f, 1180f, H / 2 + 262f, "▶  Press OK to play again")
        }
        cv.restore()
        if (s.phase == 1 && (s.step == 1 || s.step == 2)) postInvalidateOnAnimation()
    }

    /** The question panel under the players, and the big countdown beside the 3D timer. */
    private fun question(cv: Canvas, s: Snap, now: Long, top: Float, H: Float) {
        val who = s.seats.getOrNull(s.hot)?.name.orEmpty(); val age = now - s.stepAt
        val t = minOf(top, H - 250f); val b = H - 30f; val cx = 240f
        neon(cv, 40f, t, 440f, b, 28f, navy, 0xFFFF3B3B.toInt())
        text(cv, "QUESTION", cx, t + 34f, 30f, 0xFFFFD60A.toInt(), Paint.Align.CENTER)
        p.color = 0x66B04DFF; cv.drawRect(70f, t + 58f, 410f, t + 61f, p)
        val body = if (s.card.isNotEmpty()) s.card else "$who, tap your phone when you are ready"
        val size = if (body.length > 46) 28f else 34f
        block(cv, body, cx, (t + 61f + b) / 2, size, 350f, if (s.card.isNotEmpty()) Color.WHITE else soft)
        var big = ""; var col = Color.WHITE; var line = ""
        when (s.step) {
            0 -> line = if (s.card.isEmpty()) "$who is up next" else "$who, same card! Tap when ready"
            1 -> line = "Get ready, $who…"
            2 -> { val left = (Game.TIME - age).coerceIn(0L, Game.TIME); big = ((left + 999) / 1000).toString(); col = if (left < 2000) 0xFFFF6A5E.toInt() else 0xFFFFE27A.toInt(); line = "GO, $who! Name three!" }
            3 -> { big = "?"; col = 0xFF35D6FF.toInt(); line = "Time! ${s.judge} decides" }
            else -> { big = if (s.lastOk) "✔" else "✘"; col = if (s.lastOk) 0xFF5CF07A.toInt() else 0xFFFF6A5E.toInt() }
        }
        if (big.isNotEmpty()) {
            p.color = 0xD9080A24.toInt(); cv.drawCircle(1800f, 330f, 96f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = col; cv.drawCircle(1800f, 330f, 96f, p); p.style = Paint.Style.FILL
            text(cv, big, 1800f, 330f, 120f, col, Paint.Align.CENTER)
        }
        if (line.isNotEmpty() && (s.msg.isEmpty() || now - s.msgAt >= 3200)) {
            p.typeface = bold; p.textSize = 34f; val w = p.measureText(line) + 80f
            neon(cv, 960f - w / 2, 182f, 960f + w / 2, 250f, 34f, navy, blue); text(cv, line, 960f, 216f, 34f, Color.WHITE, Paint.Align.CENTER)
        }
    }
}

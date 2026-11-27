package tv.onnow.decodables

import tv.onnow.kit.Skin

import android.content.Context
import android.graphics.*
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Flat layer over the 3D table: logo, the two team pills, the round bar, the answer, lobby and winner. */
class Hud(ctx: Context, private val hub: Hub) : View(ctx) {
    var url: String? = null
        set(v) { if (v != field) { field = v; postInvalidate() } }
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

    /** Team name, cards won out of the target, a progress bar and who is on the team. */
    private fun pill(cv: Canvas, s: Snap, c: Int, x: Float) {
        val col = Art.COLORS[c]; val w = 420f; val y = 26f; val hot = s.phase == 2 && s.step == 1 && s.award == c
        neon(cv, x, y, x + w, y + 96f, 40f, if (hot) 0xF0182048.toInt() else navy, if (hot) Color.WHITE else col, if (hot) 6f else 4f)
        if (hot) Skin.glow(cv, p, x, y, x + w, y + 96f, 40f, col)
        text(cv, Art.TEAMS[c], x + 30f, y + 32f, 30f, Color.WHITE)
        text(cv, "${s.score[c]} / ${s.target}", x + w - 30f, y + 32f, 32f, gold, Paint.Align.RIGHT)
        p.color = 0x33FFFFFF; r.set(x + 30f, y + 60f, x + w - 30f, y + 76f); cv.drawRoundRect(r, 8f, 8f, p)
        val f = (s.score[c].toFloat() / maxOf(1, s.target)).coerceIn(0f, 1f)
        if (f > 0f) { p.color = col; r.set(x + 30f, y + 60f, x + 30f + (w - 60f) * f, y + 76f); cv.drawRoundRect(r, 8f, 8f, p) }
        val names = s.teams[c]
        text(cv, if (names.isEmpty()) "No phones on this team" else names.joinToString(", "), if (c == 0) x + 30f else x + w - 30f, y + 124f, 22f, if (names.isEmpty()) 0x88FFFFFF.toInt() else soft, if (c == 0) Paint.Align.LEFT else Paint.Align.RIGHT, w - 40f)
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap; val now = System.currentTimeMillis()
        val k = Skin.w(this) / 1920f; cv.save(); cv.scale(k, k); val H = Skin.h(this) / k; Skin.stage(this, cv, p, H)
        image(cv, logo, 960f - 200f, 8f, 400f)
        pill(cv, s, 0, 300f); pill(cv, s, 1, 1440f)
        if (s.phase == 0) {
            p.color = 0x99040616.toInt(); cv.drawRect(0f, 200f, 1920f, H, p)
            val t = H / 2 - 190f
            neon(cv, 440f, t, 1480f, t + 520f, 46f, navy, 0xFFB04DFF.toInt(), 5f)
            val q = qr
            if (q != null) { r.set(480f, t + 40f, 840f, t + 400f); p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true
                text(cv, url.orEmpty().removePrefix("http://"), 660f, t + 444f, 26f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER) }
            else { text(cv, "Phones in the room", 660f, t + 200f, 30f, gold, Paint.Align.CENTER); text(cv, "join by themselves", 660f, t + 244f, 30f, gold, Paint.Align.CENTER) }
            text(cv, "Pick your team on your phone", 1160f, t + 64f, 38f, align = Paint.Align.CENTER)
            text(cv, "Two pictures make a word. Shout it out!", 1160f, t + 112f, 24f, soft, Paint.Align.CENTER, 580f)
            for (c in 0..1) { val x = 1010f + c * 300f
                text(cv, Art.TEAMS[c], x, t + 168f, 28f, Art.COLORS[c], Paint.Align.CENTER)
                val names = s.teams[c]
                if (names.isEmpty()) text(cv, "Waiting…", x, t + 210f, 24f, 0x88FFFFFF.toInt(), Paint.Align.CENTER)
                names.take(4).forEachIndexed { i, n -> text(cv, if (i == 3 && names.size > 4) "+${names.size - 3} more" else n, x, t + 210f + i * 34f, 24f, Color.WHITE, Paint.Align.CENTER, 270f) } }
            text(cv, "◀  First to ${s.target} cards  ▶", 1160f, t + 368f, 28f, gold, Paint.Align.CENTER)
            if (s.teams.any { it.isNotEmpty() }) button(cv, 940f, t + 410f, 1380f, t + 482f, "▶  Press OK to Play")
            else text(cv, if (s.msg.isNotEmpty() && now - s.msgAt < 3200) s.msg else "Waiting for a phone to join", 1160f, t + 446f, 26f, soft, Paint.Align.CENTER, 560f)
        }
        if (s.phase == 2) {
            neon(cv, 300f, H - 104f, 1620f, H - 28f, 38f, navy, 0xFF2E9BFF.toInt(), 4f)
            text(cv, "ROUND ${s.round}", 470f, H - 66f, 30f, Color.WHITE, Paint.Align.CENTER)
            text(cv, "CARD ${s.card} OF 3", 760f, H - 66f, 28f, soft, Paint.Align.CENTER)
            text(cv, "FIRST TO ${s.target} CARDS", 1080f, H - 66f, 28f, gold, Paint.Align.CENTER)
            text(cv, "Judge: ${s.judge.ifEmpty { "nobody" }}", 1420f, H - 66f, 28f, if (s.judgeColor in 0..1) Art.COLORS[s.judgeColor] else soft, Paint.Align.CENTER, 330f)
            p.color = 0x55FFFFFF; for (x in listOf(610f, 910f, 1250f)) cv.drawRect(x, H - 88f, x + 3f, H - 44f, p)
            if (s.step == 1) {
                val col = if (s.award in 0..1) Art.COLORS[s.award] else 0xFFB9C6FF.toInt()
                neon(cv, 560f, H - 290f, 1360f, H - 130f, 50f, navy, col, 6f)
                text(cv, s.answer.uppercase(), 960f, H - 236f, 60f, Color.WHITE, Paint.Align.CENTER, 740f)
                text(cv, if (s.award in 0..1) "${Art.TEAMS[s.award]} takes the card!" else "Nobody got it", 960f, H - 170f, 30f, col, Paint.Align.CENTER, 740f)
            } else if (s.msg.isNotEmpty() && now - s.msgAt < 3000) {
                val w = 80f + s.msg.length * 16f; neon(cv, 960f - w / 2, H - 190f, 960f + w / 2, H - 128f, 31f, navy, gold); text(cv, s.msg, 960f, H - 159f, 28f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER)
            }
        }
        if (s.phase == 3 && s.winner in 0..1) {
            p.color = 0xB3040616.toInt(); cv.drawRect(0f, 180f, 1920f, H, p)
            val t = H / 2 - 150f
            neon(cv, 510f, t, 1410f, t + 400f, 56f, navy, gold, 6f)
            text(cv, "${Art.TEAMS[s.winner]} wins!", 960f, t + 86f, 76f, Art.COLORS[s.winner], Paint.Align.CENTER, 820f)
            text(cv, "${s.score[0]} : ${s.score[1]}", 960f, t + 184f, 60f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER)
            text(cv, "Last answer: ${s.answer}", 960f, t + 250f, 26f, soft, Paint.Align.CENTER, 820f)
            button(cv, 740f, t + 296f, 1180f, t + 368f, "▶  Press OK to play again")
        }
        cv.restore()
    }
}

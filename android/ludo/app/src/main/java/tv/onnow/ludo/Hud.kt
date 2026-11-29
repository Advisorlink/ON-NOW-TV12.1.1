package tv.onnow.ludo

import tv.onnow.kit.Skin

import android.content.Context
import android.graphics.*
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Flat layer over the 3D table: logo, player pills along the bottom, numbered tags on the pieces that can move, lobby and winner. */
class Hud(ctx: Context, private val hub: Hub) : View(ctx) {
    var url: String? = null
        set(v) { if (v != field) { field = v; postInvalidate() } }
    private var qr: Bitmap? = null
    private val logo = ctx.assets.open("web/logo.png").use { BitmapFactory.decodeStream(it) }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private val r = RectF()
    private val navy = 0xF0080A24.toInt(); private val blue = 0xFF2E9BFF.toInt(); private val soft = 0xFFB9C6FF.toInt()
    private val pf = FloatArray(16); private val xs = FloatArray(16); private val zs = FloatArray(16); private val v4 = FloatArray(4); private val o4 = FloatArray(4)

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
        text(cv, label, (l + rt) / 2, (t + b) / 2, 32f, Color.WHITE, Paint.Align.CENTER)
    }
    private fun image(cv: Canvas, b: Bitmap, l: Float, t: Float, w: Float) { r.set(l, t, l + w, t + w * b.height / b.width); p.shader = null; cv.drawBitmap(b, null, r, p) }

    /** Round badge with the piece, the name, and four dots that light up as pieces get home. */
    private fun pill(cv: Canvas, v: SeatView, x: Float, y: Float, hot: Boolean, game: Boolean, lead: Boolean) {
        val c = Art.COLORS[v.color.coerceIn(0, 3)]; val w = 400f; val h = 84f
        neon(cv, x + 40f, y + 8f, x + w, y + h - 8f, 34f, if (hot) 0xF0182048.toInt() else navy, if (hot) Color.WHITE else c, if (hot) 5f else 3f)
        p.color = 0xFF080A24.toInt(); cv.drawCircle(x + 42f, y + 42f, 44f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = c; cv.drawCircle(x + 42f, y + 42f, 42f, p); p.style = Paint.Style.FILL
        Skin.face(context, cv, p, v.name, v.color, x + 42f, y + 42f, 39f, c); if (hot) Skin.glow(cv, p, x + 40f, y + 8f, x + w, y + h - 8f, 34f, c)
        if (lead) text(cv, "♛", x + 42f, y - 6f, 34f, 0xFFFFD34D.toInt(), Paint.Align.CENTER)
        text(cv, v.name, x + 98f, y + (if (game) 30f else 42f), 26f, if (v.on) Color.WHITE else 0x99FFFFFF.toInt(), max = 280f)
        if (game) for (i in 0..3) {
            p.color = if (i < v.home) c else 0x33FFFFFF; cv.drawCircle(x + 112f + i * 34f, y + 58f, 11f, p)
            if (i < v.home) { p.color = 0x88FFFFFF.toInt(); cv.drawCircle(x + 109f + i * 34f, y + 55f, 4f, p) }
        } else if (v.wins > 0) text(cv, "★ ${v.wins}", x + w - 20f, y + 42f, 24f, 0xFFFFD34D.toInt(), Paint.Align.RIGHT)
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap; val now = System.currentTimeMillis()
        val k = Skin.w(this) / 1920f; cv.save(); cv.scale(k, k); val H = Skin.h(this) / k; Skin.stage(this, cv, p, H)
        image(cv, logo, 960f - 170f, 0f, 340f)
        if (s.phase == 0) {
            val people = s.seats; val free = 4 - people.size; val cpu = minOf(s.bots, free)
            people.forEachIndexed { i, v -> pill(cv, v, 40f, 150f + i * 100f, false, false, false) }
            var y = 150f + people.size * 100f + 6f
            neon(cv, 40f, y, 440f, y + 84f, 28f, navy, 0xFFB04DFF.toInt())
            text(cv, "Computer players: $cpu", 240f, y + 28f, 28f, 0xFFFFE27A.toInt(), Paint.Align.CENTER); text(cv, "◀ ▶ on the remote to change", 240f, y + 60f, 20f, soft, Paint.Align.CENTER)
            y += 106f
            if (people.isNotEmpty() && people.size + cpu >= 2) button(cv, 40f, y, 440f, y + 76f, "▶  Press OK to Play") else { neon(cv, 40f, y, 440f, y + 76f, 38f, navy, blue); text(cv, if (people.isEmpty()) "Waiting for players" else "Add a computer or a phone", 240f, y + 38f, 26f, soft, Paint.Align.CENTER) }
            neon(cv, 1540f, H - 470f, 1880f, H - 40f, 30f, navy, 0xFFFF2E9A.toInt())
            val q = qr
            if (q != null) { r.set(1570f, H - 448f, 1850f, H - 168f); p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true
                text(cv, "Join Game", 1710f, H - 132f, 36f, align = Paint.Align.CENTER); text(cv, "Scan with your phone", 1710f, H - 94f, 22f, soft, Paint.Align.CENTER)
                text(cv, url.orEmpty().removePrefix("http://"), 1710f, H - 62f, 24f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER) }
            else { text(cv, "Phones in the room", 1710f, H - 280f, 28f, 0xFFFFD34D.toInt(), Paint.Align.CENTER); text(cv, "join by themselves", 1710f, H - 240f, 28f, 0xFFFFD34D.toInt(), Paint.Align.CENTER) }
        } else {
            val n = s.seats.size; val gap = 1840f / n; val top = s.seats.maxOf { it.home }
            s.seats.forEachIndexed { i, v -> pill(cv, v, 40f + i * gap + (gap - 400f) / 2, H - 104f, s.turn == v.color && s.phase != 3, true, top > 0 && v.home == top) }
            if (s.waiting > 0) text(cv, "${s.waiting} watching", 1880f, 40f, 22f, soft, Paint.Align.RIGHT)
            val cur = s.seats.firstOrNull { it.color == s.turn }
            if (cur != null && (s.phase == 1 || s.phase == 2)) {
                val line = if (s.step == 0) "${cur.name}: roll the dice" else if (s.step == 1) "${cur.name} rolled ${s.die}: pick a piece" else if (s.phase == 1) "${cur.name} rolled ${s.die}" else if (s.step == 2) "${cur.name} rolled ${s.die}: no move" else "${cur.name} rolled ${s.die}"
                neon(cv, 1440f, 300f, 1880f, 368f, 34f, navy, Art.COLORS[cur.color]); text(cv, line, 1660f, 334f, 28f, Color.WHITE, Paint.Align.CENTER, 410f)
            }
            if (s.phase == 2 && s.turn in 0..3 && s.moves.size > 1) tags(cv, s, k)
        }
        val age = now - s.msgAt
        if (s.msg.isNotEmpty() && age < 3200 && s.phase != 3) {
            p.typeface = bold; p.textSize = 30f; val w = minOf(560f, p.measureText(s.msg) + 70f)
            neon(cv, 960f - w / 2, 216f, 960f + w / 2, 284f, 34f, navy, 0xFFFFD34D.toInt()); text(cv, s.msg, 960f, 250f, 30f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, w - 50f)
            postInvalidateDelayed(3250 - age)
        }
        if (s.phase == 3) s.seats.firstOrNull { it.color == s.winner }?.let { v ->
            p.color = 0xB3040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p)
            neon(cv, 560f, H / 2 - 290f, 1360f, H / 2 + 290f, 56f, navy, 0xFFFFD34D.toInt(), 6f)
            Art.pawn(cv, p, 960f, H / 2 + 10f, 260f, Art.COLORS[v.color]); p.shader = null
            text(cv, "${v.name} wins!", 960f, H / 2 + 80f, 72f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, 740f)
            text(cv, "All four pieces home", 960f, H / 2 + 146f, 30f, soft, Paint.Align.CENTER)
            button(cv, 740f, H / 2 + 190f, 1180f, H / 2 + 262f, "▶  Press OK to play again")
        }
        cv.restore()
    }

    /** Numbers over the pieces the current player may move; the phone shows the same numbers. */
    private fun tags(cv: Canvas, s: Snap, k: Float) {
        val vp = Cam.vp(width.toFloat() / maxOf(1, height))
        for (i in 0..15) pf[i] = s.prog[i].toFloat()
        Cam.layout(pf, xs, zs)
        for (i in s.moves) {
            val j = s.turn * 4 + i; v4[0] = xs[j]; v4[1] = 0.2f; v4[2] = zs[j]; v4[3] = 1f
            android.opengl.Matrix.multiplyMV(o4, 0, vp, 0, v4, 0)
            val x = (o4[0] / o4[3] * 0.5f + 0.5f) * width / k; val y = (1f - (o4[1] / o4[3] * 0.5f + 0.5f)) * height / k
            p.color = Color.WHITE; cv.drawCircle(x, y - 20f, 23f, p); p.color = 0xFF080A24.toInt(); cv.drawCircle(x, y - 20f, 19f, p)
            text(cv, "${i + 1}", x, y - 20f, 26f, Color.WHITE, Paint.Align.CENTER)
        }
    }
}

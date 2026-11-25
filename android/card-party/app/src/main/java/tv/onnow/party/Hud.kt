package tv.onnow.party

import android.content.Context
import android.graphics.*
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Everything flat that sits over the 3D table: name plates, the join screen with its QR code, messages, the winner. */
class Hud(ctx: Context, private val hub: Hub) : View(ctx) {
    var url: String? = null
        set(v) { if (v != field) { field = v; qr = v?.let { makeQr(it) }; postInvalidate() } }
    private var qr: Bitmap? = null
    private val avatars = (0..7).map { i -> ctx.assets.open("web/av/a$i.jpg").use { BitmapFactory.decodeStream(it) } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private var vp = Cam.vp(16f / 9f)
    private val r = RectF()

    private fun makeQr(s: String): Bitmap {
        val m = QRCodeWriter().encode(s, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
        val b = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.RGB_565)
        for (y in 0 until m.height) for (x in 0 until m.width) b.setPixel(x, y, if (m.get(x, y)) Color.BLACK else Color.WHITE)
        return b
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { vp = Cam.vp(w.toFloat() / maxOf(1, h)) }

    private fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT, max: Float = 0f) {
        p.shader = null; p.style = Paint.Style.FILL; p.typeface = bold; p.textSize = size; p.color = color; p.textAlign = align
        var t = s
        if (max > 0f) while (t.length > 1 && p.measureText(t) > max) t = t.dropLast(2) + "…"
        cv.drawText(t, x, y - (p.descent() + p.ascent()) / 2, p)
    }
    private fun avatar(cv: Canvas, i: Int, cx: Float, cy: Float, rad: Float, ring: Int) {
        val b = avatars[i.coerceIn(0, 7)]
        val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); val mx = Matrix(); val k = rad * 2 / b.width
        mx.setScale(k, k); mx.postTranslate(cx - rad, cy - rad); sh.setLocalMatrix(mx)
        p.style = Paint.Style.FILL; p.shader = sh; cv.drawCircle(cx, cy, rad, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = ring; cv.drawCircle(cx, cy, rad, p); p.style = Paint.Style.FILL
    }
    private fun panel(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float, fill: Int, stroke: Int, sw: Float = 3f) {
        r.set(l, t, rt, b); p.shader = null; p.style = Paint.Style.FILL; p.color = fill; cv.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = stroke; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
    }
    private fun cardIcon(cv: Canvas, x: Float, y: Float) {
        for (k in 0..1) { cv.save(); cv.rotate(-14f + k * 16f, x + 10f, y + 16f); r.set(x + k * 9f, y, x + 20f + k * 9f, y + 30f)
            p.style = Paint.Style.FILL; p.color = if (k == 0) 0xFFDDE3F5.toInt() else Color.WHITE; cv.drawRoundRect(r, 4f, 4f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = 0xFF1A2040.toInt(); cv.drawRoundRect(r, 4f, 4f, p); cv.restore() }
        p.style = Paint.Style.FILL
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap
        val k = width / 1920f; cv.save(); cv.scale(k, k); val H = height / k
        if (s.phase == 0) lobby(cv, s, H) else { plates(cv, s, H); corner(cv, s) }
        val age = System.currentTimeMillis() - s.msgAt
        if (s.phase == 1 && s.msg.isNotEmpty() && age < 2400) {
            p.typeface = bold; p.textSize = 40f; val w = p.measureText(s.msg) + 90f
            panel(cv, 960f - w / 2, 150f, 960f + w / 2, 226f, 38f, 0xE6101636.toInt(), 0xFFFFD34D.toInt(), 4f)
            text(cv, s.msg, 960f, 188f, 40f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER)
            postInvalidateDelayed(2450 - age)
        }
        if (s.phase == 2 && s.winner in s.seats.indices) over(cv, s, H)
        cv.restore()
    }

    private fun plates(cv: Canvas, s: Snap, H: Float) {
        val n = s.seats.size
        for (i in 0 until n) {
            val w = Cam.seat(i, n, 1.2f); val sc = Cam.project(vp, w[0], 0.05f, w[1])
            val pw = 250f; val ph = 80f
            val x = (sc[0] * 1920f - pw / 2).coerceIn(70f, 1920f - pw - 24f); val y = (sc[1] * H - ph / 2).coerceIn(110f, H - ph - 24f)
            val v = s.seats[i]; val mine = s.phase == 1 && i == s.turn
            if (mine) panel(cv, x - 46f, y - 8f, x + pw + 8f, y + ph + 8f, 48f, 0x3346FF5A, 0x6646FF5A, 10f)
            panel(cv, x - 40f, y, x + pw, y + ph, 40f, if (mine) 0xF00B3A16.toInt() else 0xE60D1230.toInt(), if (mine) 0xFF5DFF5A.toInt() else 0xFF5B6CB8.toInt(), if (mine) 5f else 3f)
            avatar(cv, v.avatar, x, y + ph / 2, 48f, if (mine) 0xFF5DFF5A.toInt() else if (v.on) 0xFF7FA8FF.toInt() else 0xFF666B80.toInt())
            text(cv, v.name, x + 60f, y + 24f, 26f, if (v.on) Color.WHITE else 0xFF9AA0B8.toInt(), max = pw - 76f)
            cardIcon(cv, x + 62f, y + 42f); text(cv, v.count.toString(), x + 104f, y + 58f, 30f)
            if (v.count == 1 && s.phase == 1) text(cv, "LAST CARD", x + pw - 18f, y + 58f, 18f, 0xFFFFD34D.toInt(), Paint.Align.RIGHT)
            else if (v.wins > 0) text(cv, "★ ${v.wins}", x + pw - 20f, y + 58f, 22f, 0xFFFFD34D.toInt(), Paint.Align.RIGHT)
        }
    }

    private fun corner(cv: Canvas, s: Snap) {
        panel(cv, 1626f, 30f, 1890f, 132f, 26f, 0xE60D1230.toInt(), 0xFF5B6CB8.toInt())
        text(cv, "Round ${s.round}", 1758f, 60f, 28f, align = Paint.Align.CENTER)
        text(cv, if (s.dir == 1) "Clockwise  ↻" else "Anti-clockwise  ↺", 1758f, 102f, 24f, 0xFFB9C6FF.toInt(), Paint.Align.CENTER)
        p.color = CardArt.COLORS[s.color.coerceIn(0, 3)]; cv.drawCircle(1596f, 81f, 20f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = Color.WHITE; cv.drawCircle(1596f, 81f, 20f, p); p.style = Paint.Style.FILL
        if (s.waiting > 0) text(cv, "${s.waiting} waiting for the next round", 30f, 50f, 24f, 0xFFB9C6FF.toInt())
    }

    private fun lobby(cv: Canvas, s: Snap, H: Float) {
        p.shader = null; p.color = 0x99040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p)
        text(cv, "ON NOW Card Party", 960f, 96f, 76f, align = Paint.Align.CENTER)
        panel(cv, 150f, 190f, 760f, H - 150f, 44f, 0xE60D1230.toInt(), 0xFF4D8DFF.toInt(), 4f)
        text(cv, "Scan with your phone to join", 455f, 246f, 34f, 0xFFB9C6FF.toInt(), Paint.Align.CENTER)
        val q = qr
        if (q != null) {
            val size = minOf(440f, H - 520f); r.set(455f - size / 2, 290f, 455f + size / 2, 290f + size)
            p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true
            text(cv, "or open this address in the phone's browser", 455f, r.bottom + 44f, 24f, 0xFF9AA8E0.toInt(), Paint.Align.CENTER)
            text(cv, url.orEmpty().removePrefix("http://"), 455f, r.bottom + 92f, 40f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER)
            text(cv, "Phones must be on the same Wi-Fi as this box", 455f, r.bottom + 140f, 22f, 0xFF9AA8E0.toInt(), Paint.Align.CENTER)
        } else text(cv, "Connect this box to Wi-Fi to start", 455f, 500f, 30f, 0xFFFFD34D.toInt(), Paint.Align.CENTER)
        panel(cv, 840f, 190f, 1770f, H - 150f, 44f, 0xE60D1230.toInt(), 0xFF4D8DFF.toInt(), 4f)
        text(cv, if (s.seats.isEmpty()) "Waiting for players…" else "${s.seats.size} at the table  ·  up to 8 play", 1305f, 246f, 34f, 0xFFB9C6FF.toInt(), Paint.Align.CENTER)
        s.seats.take(8).forEachIndexed { i, v ->
            val x = 900f + (i % 2) * 430f; val y = 300f + (i / 2) * 120f
            panel(cv, x, y, x + 400f, y + 96f, 48f, 0xCC16205A.toInt(), 0xFF5B6CB8.toInt())
            avatar(cv, v.avatar, x + 48f, y + 48f, 48f, 0xFF7FA8FF.toInt()); text(cv, v.name, x + 116f, y + 48f, 34f, max = 260f)
        }
        text(cv, if (s.seats.isEmpty()) "Empty seats are filled by computer players" else "Press OK on the remote to start  ·  empty seats are filled by computer players", 960f, H - 84f, 32f,
            if (s.seats.isEmpty()) 0xFFB9C6FF.toInt() else 0xFF7DFF6A.toInt(), Paint.Align.CENTER)
    }

    private fun over(cv: Canvas, s: Snap, H: Float) {
        p.shader = null; p.color = 0xB3040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p)
        val v = s.seats[s.winner]
        panel(cv, 560f, H / 2 - 290f, 1360f, H / 2 + 290f, 56f, 0xF00D1230.toInt(), 0xFFFFD34D.toInt(), 6f)
        avatar(cv, v.avatar, 960f, H / 2 - 110f, 130f, 0xFFFFD34D.toInt())
        text(cv, "${v.name} wins!", 960f, H / 2 + 90f, 72f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, 740f)
        text(cv, "Round ${s.round}", 960f, H / 2 + 160f, 30f, 0xFFB9C6FF.toInt(), Paint.Align.CENTER)
        text(cv, "Press OK to play again", 960f, H / 2 + 228f, 34f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER)
    }
}

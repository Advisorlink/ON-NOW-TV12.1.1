package tv.onnow.party

import android.graphics.*

/** Every card face, drawn once into one texture sheet. Faces 0..51 colour*13+value, 52 wild, 53 wild draw four, 54 back. */
object CardArt {
    const val SHEET = 2048; const val CW = 200; const val CH = 300
    private const val PX = 204; private const val PY = 340
    val COLORS = intArrayOf(0xFFE5302A.toInt(), 0xFFF7B500.toInt(), 0xFF1FA83A.toInt(), 0xFF1D6BEA.toInt())
    private val DARK = intArrayOf(0xFFB00E18.toInt(), 0xFFE08A00.toInt(), 0xFF0B7A22.toInt(), 0xFF0B3DB0.toInt())
    fun uv(face: Int): FloatArray { val c = face % 10; val r = face / 10; return floatArrayOf((c * PX + 2f) / SHEET, (r * PY + 2f) / SHEET, CW.toFloat() / SHEET, CH.toFloat() / SHEET) }

    fun sheet(): Bitmap {
        val b = Bitmap.createBitmap(SHEET, SHEET, Bitmap.Config.ARGB_8888); val cv = Canvas(b)
        for (f in 0..54) { cv.save(); cv.translate((f % 10) * PX + 2f, (f / 10) * PY + 2f); face(cv, f); cv.restore() }
        return b
    }

    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private fun face(cv: Canvas, f: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val w = CW.toFloat(); val h = CH.toFloat()
        p.color = Color.WHITE; cv.drawRoundRect(RectF(0f, 0f, w, h), 26f, 26f, p)
        val inner = RectF(13f, 13f, w - 13f, h - 13f)
        if (f == 54) {
            p.shader = LinearGradient(0f, 0f, w, h, 0xFF10163A.toInt(), 0xFF05071A.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(inner, 17f, 17f, p)
            cv.save(); cv.clipRect(inner); cv.rotate(-32f, w / 2, h / 2)
            p.shader = LinearGradient(0f, h / 2 - 50, 0f, h / 2 + 50, 0xFF35D6FF.toInt(), 0xFF1557F0.toInt(), Shader.TileMode.CLAMP)
            cv.drawOval(RectF(-30f, h / 2 - 46, w + 30f, h / 2 + 46), p); cv.restore(); p.shader = null
            text(cv, "ON", w / 2, h / 2, 62f, 7f); return
        }
        val wild = f >= 52
        val col = if (wild) 0 else f / 13; val v = if (wild) 13 + (f - 52) else f % 13
        p.shader = if (wild) LinearGradient(0f, 0f, w, h, 0xFF1C1F2E.toInt(), 0xFF090A12.toInt(), Shader.TileMode.CLAMP) else LinearGradient(0f, 0f, w, h, COLORS[col], DARK[col], Shader.TileMode.CLAMP)
        cv.drawRoundRect(inner, 17f, 17f, p); p.shader = null
        if (wild) {
            cv.save(); cv.rotate(20f, w / 2, h / 2); val o = RectF(w / 2 - 66, h / 2 - 100, w / 2 + 66, h / 2 + 100)
            for (k in 0..3) { p.color = COLORS[intArrayOf(0, 3, 2, 1)[k]]; cv.drawArc(o, -90f + k * 90, 90f, true, p) }
            p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = Color.WHITE; cv.drawOval(o, p); p.style = Paint.Style.FILL; cv.restore()
            if (v == 14) { text(cv, "+4", w / 2, h / 2, 96f, 10f); text(cv, "+4", 40f, 46f, 36f, 5f); cv.save(); cv.rotate(180f, w / 2, h / 2); text(cv, "+4", 40f, 46f, 36f, 5f); cv.restore() }
            return
        }
        cv.save(); cv.rotate(45f, w / 2, h / 2); val d = RectF(w / 2 - 66, h / 2 - 66, w / 2 + 66, h / 2 + 66)
        p.color = 0x40FFFFFF; cv.drawRoundRect(d, 26f, 26f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = 0xD0FFFFFF.toInt(); cv.drawRoundRect(d, 26f, 26f, p); cv.restore()
        symbol(cv, v, w / 2, h / 2, 1f)
        symbol(cv, v, 40f, 46f, 0.27f); cv.save(); cv.rotate(180f, w / 2, h / 2); symbol(cv, v, 40f, 46f, 0.27f); cv.restore()
    }

    private fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, stroke: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); p.typeface = bold; p.textSize = size; p.textAlign = Paint.Align.CENTER
        val by = y - (p.descent() + p.ascent()) / 2
        p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.strokeJoin = Paint.Join.ROUND; p.color = 0xFF101010.toInt(); cv.drawText(s, x + stroke * 0.25f, by + stroke * 0.25f, p)
        p.style = Paint.Style.FILL; p.color = Color.WHITE; cv.drawText(s, x, by, p)
    }

    private fun symbol(cv: Canvas, v: Int, cx: Float, cy: Float, k: Float) {
        when {
            v <= 9 -> text(cv, v.toString(), cx, cy, 150f * k + 8f, 12f * k + 3f)
            v == 12 -> text(cv, "+2", cx, cy, 104f * k + 8f, 10f * k + 3f)
            else -> {
                cv.save(); cv.translate(cx, cy); cv.scale(k, k)
                val path = Path()
                if (v == 10) { path.addCircle(0f, 0f, 50f, Path.Direction.CW); path.moveTo(-35f, 35f); path.lineTo(35f, -35f) }
                else for (s in intArrayOf(1, -1)) {
                    val y = -24f * s
                    path.moveTo(-52f * s, y); path.lineTo(26f * s, y); path.moveTo(22f * s, y - 26f); path.lineTo(56f * s, y); path.lineTo(22f * s, y + 26f); path.close()
                }
                val p = Paint(Paint.ANTI_ALIAS_FLAG); p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND
                p.strokeWidth = 30f + 8f / k; p.color = 0xFF101010.toInt(); cv.drawPath(path, p)
                p.strokeWidth = 17f; p.color = Color.WHITE; cv.drawPath(path, p)
                cv.restore()
            }
        }
    }

    /** Two curved arrows running clockwise. */
    fun ring(): Bitmap {
        val b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888); val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG); p.color = Color.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 22f; p.strokeCap = Paint.Cap.ROUND
        val o = RectF(46f, 46f, 466f, 466f)
        for (k in 0..1) {
            cv.save(); cv.rotate(k * 180f, 256f, 256f)
            cv.drawArc(o, 200f, 120f, false, p)
            val a = Math.toRadians(320.0); val x = 256f + 210f * Math.cos(a).toFloat(); val y = 256f + 210f * Math.sin(a).toFloat()
            cv.save(); cv.rotate(320f + 90f, x, y); val f = Paint(Paint.ANTI_ALIAS_FLAG); f.color = Color.WHITE
            val t = Path(); t.moveTo(x - 6f, y - 44f); t.lineTo(x + 58f, y); t.lineTo(x - 6f, y + 44f); t.close(); cv.drawPath(t, f); cv.restore()
            cv.restore()
        }
        return b
    }

    fun glow(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.WHITE, 0x99FFFFFF.toInt(), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawRect(0f, 0f, 128f, 128f, p); return b
    }
}

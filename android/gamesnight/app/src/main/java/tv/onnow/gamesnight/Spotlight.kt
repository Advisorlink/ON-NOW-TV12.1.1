package tv.onnow.gamesnight

import android.content.Context
import android.graphics.*
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View

/** The opening chooser: Board Games, Retro Arcade or Adults Only. Drawn on a 1920 x 1080 grid. */
class Spotlight(ctx: Context) : View(ctx) {
    companion object {
        const val LEFT = 95f; const val TOP = 435f; const val W = 555f; const val H = 493f; const val STEP = 588f; const val RAISE = 28f; const val MS = 120f
        val TITLE = arrayOf("BOARD GAMES", "RETRO ARCADE", "ADULTS ONLY")
        val SUB = arrayOf("Play together on the big screen", "Classic consoles & arcade", "18+ party games")
        val ART = arrayOf("spotlight/board-games.jpg", "spotlight/retro-arcade.jpg", "spotlight/adults-only.jpg")
    }
    /** Called with 0, 1 or 2 when OK is pressed on a card. */
    var onPick: (Int) -> Unit = {}
    var focus = 0
        private set
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); private val plain = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    private val r = RectF(); private val mx = Matrix()
    private fun load(name: String, sample: Int = 1) = tv.onnow.kit.Skin.open(context, name).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })!! }
    private val art = ART.map { load(it, 2) }
    private val shader = art.map { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    /** Small, soft copies for the full-screen backdrop: cheap to draw and already blurred by the stretch. */
    private val back = ART.map { load(it, 8) }
    private val logo = tv.onnow.kit.Skin.open(context, "spotlight/logo.png").use { BitmapFactory.decodeStream(it) }
    private val lift = FloatArray(3) { if (it == 0) 1f else 0f }
    private var from = 0; private var fade = 1f; private var last = 0L
    private val veil = LinearGradient(0f, 0f, 0f, 1080f, intArrayOf(0xD1050B1B.toInt(), 0xC2061020.toInt(), 0xF5060B15.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)

    /** Puts the highlight on a card without animation, for coming back from a library. */
    fun show(i: Int) { focus = i.coerceIn(0, 2); from = focus; fade = 1f; for (k in 0..2) lift[k] = if (k == focus) 1f else 0f; invalidate() }
    private fun move(i: Int) { val to = i.coerceIn(0, 2); if (to == focus) return; from = focus; focus = to; fade = 0f; last = 0L; invalidate() }

    fun key(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> move(focus - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> move(focus + 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> onPick(focus)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {}
            else -> return false
        }
        return true
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        val k = tv.onnow.kit.Skin.w(this) / 1920f; val x = e.x / k; val y = e.y / k
        for (i in 0..2) if (x in LEFT + i * STEP..LEFT + i * STEP + W && y in TOP - RAISE..TOP + H) { show(i); onPick(i) }
        return true
    }

    private fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, face: Typeface = bold, align: Paint.Align = Paint.Align.LEFT) {
        p.shader = null; p.style = Paint.Style.FILL; p.typeface = face; p.textSize = size; p.color = color; p.textAlign = align
        cv.drawText(s, x, y - (p.descent() + p.ascent()) / 2, p)
    }
    private fun mix(a: Int, b: Int, t: Float): Int {
        fun c(s: Int): Int { val x = (a ushr s) and 255; val y = (b ushr s) and 255; return (x + (y - x) * t).toInt() and 255 }
        return (c(24) shl 24) or (c(16) shl 16) or (c(8) shl 8) or c(0)
    }
    /** The whole picture, cropped to fill the box and never stretched. */
    private fun cover(b: Bitmap, l: Float, t: Float, w: Float, h: Float) { val s = maxOf(w / b.width, h / b.height); mx.setScale(s, s); mx.postTranslate(l + (w - b.width * s) / 2, t + (h - b.height * s) / 2) }
    private fun backdrop(cv: Canvas, i: Int, alpha: Int, hh: Float) { val b = back[i]; val s = maxOf(1920f / b.width, hh / b.height); val w = b.width * s; val h = b.height * s
        r.set((1920f - w) / 2, (hh - h) / 2, (1920f + w) / 2, (hh + h) / 2); p.shader = null; p.color = Color.WHITE; p.alpha = alpha; cv.drawBitmap(b, null, r, p); p.alpha = 255 }

    private fun card(cv: Canvas, i: Int) {
        val f = lift[i]; val l = LEFT + i * STEP; val t = TOP - RAISE * f; val b = TOP + H
        if (f > 0.01f) { p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 18f; p.color = mix(0x00007CCC, 0x55007CCC, f); r.set(l - 5, t - 5, l + W + 5, b + 5); cv.drawRoundRect(r, 37f, 37f, p) }
        cover(art[i], l, t, W, b - t); shader[i].setLocalMatrix(mx)
        p.style = Paint.Style.FILL; p.color = Color.WHITE; p.shader = shader[i]; r.set(l, t, l + W, b); cv.drawRoundRect(r, 32f, 32f, p)
        if (f < 0.99f) { p.shader = null; p.color = mix(0x38060B18, 0x00060B18, f); cv.drawRoundRect(r, 32f, 32f, p) }
        p.shader = LinearGradient(0f, t, 0f, b, intArrayOf(0, 0x33070D1A, 0xDB070D1A.toInt(), 0xFF080E1C.toInt()), floatArrayOf(0.35f, 0.48f, 0.8f, 1f), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 32f, 32f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f + 3f * f; p.color = mix(0xFF385889.toInt(), 0xFF3BD3FF.toInt(), f); cv.drawRoundRect(r, 32f, 32f, p); p.style = Paint.Style.FILL
        text(cv, TITLE[i], l + 40f, 763f, 47f, Color.WHITE); text(cv, SUB[i], l + 40f, 817f, 25f, 0xFFC9D8EF.toInt(), plain)
        if (i == focus) { p.color = 0xFF00A8FF.toInt(); r.set(l + 40f, 861f, l + 198f, 909f); cv.drawRoundRect(r, 24f, 24f, p); text(cv, "PLAY  ›", l + 119f, 885f, 23f, 0xFF041525.toInt(), bold, Paint.Align.CENTER) }
        else text(cv, "Explore  ›", l + 40f, 885f, 23f, 0xFFABD0FF.toInt())
        if (i == 2) { r.set(l + W - 24f - 116f, t + 24f, l + W - 24f, t + 24f + 50f); p.color = 0xFF9C1353.toInt(); cv.drawRoundRect(r, 25f, 25f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = 0xFFFF7FB7.toInt(); cv.drawRoundRect(r, 25f, 25f, p); p.style = Paint.Style.FILL
            text(cv, "18+", r.centerX(), r.centerY(), 27f, Color.WHITE, bold, Paint.Align.CENTER) }
    }

    override fun onDraw(cv: Canvas) {
        val now = android.os.SystemClock.uptimeMillis(); val dt = if (last == 0L) 0f else minOf(50f, (now - last).toFloat()) / MS; last = now
        var moving = false
        if (fade < 1f) { fade = minOf(1f, fade + dt); moving = true }
        for (i in 0..2) { val to = if (i == focus) 1f else 0f; if (lift[i] != to) { lift[i] = if (to > lift[i]) minOf(to, lift[i] + dt) else maxOf(to, lift[i] - dt); moving = true } }
        val k = tv.onnow.kit.Skin.w(this) / 1920f; cv.save(); cv.scale(k, k); val hh = tv.onnow.kit.Skin.h(this) / k
        cv.drawColor(0xFF080F1C.toInt())
        if (fade < 1f) backdrop(cv, from, 255, hh)
        backdrop(cv, focus, (fade * 255).toInt(), hh)
        p.shader = veil; p.style = Paint.Style.FILL; cv.drawRect(0f, 0f, 1920f, hh, p); p.shader = null
        val lw = minOf(330f, 182f * logo.width / logo.height); val lh = lw * logo.height / logo.width
        r.set(238f - lw / 2, 120f - lh / 2, 238f + lw / 2, 120f + lh / 2); cv.drawBitmap(logo, null, r, p)
        text(cv, "Where to tonight?", 108f, 280f, 61f, Color.WHITE); text(cv, "Pick your world and let the games begin.", 110f, 354f, 29f, 0xFFB9D5EF.toInt(), plain)
        for (i in 0..2) if (i != focus) card(cv, i)
        card(cv, focus)
        p.color = 0xFF90B8E5.toInt(); val a = Path()
        a.moveTo(125f, 993f); a.lineTo(125f, 1027f); a.lineTo(97f, 1010f); a.close(); a.moveTo(155f, 993f); a.lineTo(155f, 1027f); a.lineTo(183f, 1010f); a.close(); cv.drawPath(a, p)
        text(cv, "Navigate", 222f, 1010f, 25f, 0xFFA6B7D3.toInt(), plain)
        r.set(1442f, 979f, 1530f, 1041f); p.color = 0xFF102642.toInt(); cv.drawRoundRect(r, 18f, 18f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = 0xFF4774AA.toInt(); cv.drawRoundRect(r, 18f, 18f, p); p.style = Paint.Style.FILL
        text(cv, "OK", 1486f, 1010f, 25f, Color.WHITE, bold, Paint.Align.CENTER); text(cv, "Select", 1554f, 1010f, 25f, 0xFFA6B7D3.toInt(), plain)
        cv.restore()
        if (moving) postInvalidateOnAnimation() else last = 0L
    }
}

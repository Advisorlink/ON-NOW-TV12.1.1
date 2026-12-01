package tv.onnow.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import tv.onnow.launcher.data.PromoRemote

/** The fixed promo rectangle on the home screen: one picture, a headline, and a scan-to-order code with the phone number. */
class PromoBanner(ctx: Context) : View(ctx) {
    var open: (String) -> java.io.InputStream = { context.assets.open(it) }
    var load: (String, (Bitmap?) -> Unit) -> Unit = { u, cb -> ImageLoader.loadBitmap(context, u, cb) }
    private var promo = PromoRemote(); private var image: Bitmap? = null; private var qr: Bitmap? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val r = RectF(); private val mx = Matrix()
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); private val italic = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC); private val plain = Typeface.SANS_SERIF
    private fun asset(name: String): Bitmap? = try { open(name).use { BitmapFactory.decodeStream(it) } } catch (_: Throwable) { null }
    fun set(v: PromoRemote) {
        promo = v
        val pic = v.imageUrl?.takeIf { it.isNotBlank() }; if (pic == null) image = asset("promo/default.jpg") else load(pic) { b -> image = b ?: asset("promo/default.jpg"); invalidate() }
        val code = v.qrUrl?.takeIf { it.isNotBlank() }; if (code != null) load(code) { b -> qr = b; invalidate() } else qr = if (v.phone == PromoRemote().phone) asset("promo/qr.png") else null
        invalidate()
    }
    private fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT, face: Typeface = bold) {
        p.shader = null; p.style = Paint.Style.FILL; p.typeface = face; p.textSize = size; p.color = color; p.textAlign = align; cv.drawText(s, x, y - (p.descent() + p.ascent()) / 2, p)
    }
    private fun wrap(s: String, size: Float, max: Float, lines: Int, face: Typeface): List<String> {
        p.typeface = face; p.textSize = size; val out = ArrayList<String>(); var line = ""
        for (w in s.split(" ").filter { it.isNotEmpty() }) { val t = if (line.isEmpty()) w else "$line $w"; if (p.measureText(t) > max && line.isNotEmpty()) { out += line; line = w } else line = t }
        if (line.isNotEmpty()) out += line; return out.take(lines)
    }
    private fun pretty(n: String) = n.filter { it.isDigit() }.let { if (it.length == 10) "${it.take(4)} ${it.substring(4, 7)} ${it.drop(7)}" else n }
    override fun onDraw(cv: Canvas) {
        val k = (if (height > 0) height else 360) / 360f; val W = (if (width > 0) width else 1728) / k; cv.save(); cv.scale(k, k)
        r.set(0f, 0f, W, 360f); p.shader = null; p.style = Paint.Style.FILL; p.color = 0xFF080A24.toInt(); cv.drawRoundRect(r, 28f, 28f, p)
        image?.let { b -> val s = maxOf(W / b.width, 360f / b.height); mx.setScale(s, s); mx.postTranslate((W - b.width * s) / 2, (360f - b.height * s) / 2)
            p.color = Color.WHITE; p.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { it.setLocalMatrix(mx) }; cv.drawRoundRect(r, 28f, 28f, p); p.shader = null }
        val title = promo.title.trim(); val sub = promo.subtitle.trim()
        if (title.isNotEmpty() || sub.isNotEmpty()) {
            p.shader = LinearGradient(0f, 0f, W * 0.6f, 0f, intArrayOf(0xF2060822.toInt(), 0xB3060822.toInt(), 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 28f, 28f, p); p.shader = null
            val heads = wrap(title, 68f, W * 0.46f, 2, italic); val subs = wrap(sub, 32f, W * 0.42f, 3, plain); var y = 180f - (heads.size * 78f + subs.size * 44f + (if (subs.isNotEmpty() && heads.isNotEmpty()) 12f else 0f)) / 2 + 39f
            for (l in heads) { text(cv, l, 56f, y, 68f, Color.WHITE, face = italic); y += 78f }
            y += -39f + 12f + 22f
            for (l in subs) { text(cv, l, 58f, y, 32f, 0xFFD8E2FF.toInt(), face = plain); y += 44f }
        }
        val phone = promo.phone.trim()
        if (phone.isNotEmpty()) {
            val l = W - 316f; r.set(l, 18f, W - 18f, 342f); p.color = 0xE6060822.toInt(); cv.drawRoundRect(r, 22f, 22f, p); val cx = l + 149f
            qr?.let { r.set(cx - 104f, 30f, cx + 104f, 238f); p.color = Color.WHITE; cv.drawRoundRect(r, 12f, 12f, p); r.set(cx - 98f, 36f, cx + 98f, 232f); cv.drawBitmap(it, null, r, p) }
            text(cv, "SCAN TO ORDER", cx, 266f, 27f, Color.WHITE, Paint.Align.CENTER); text(cv, pretty(phone), cx, 308f, 36f, 0xFF6FE0FF.toInt(), Paint.Align.CENTER)
        }
        r.set(1.5f, 1.5f, W - 1.5f, 358.5f); p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = 0xB36FE0FF.toInt(); cv.drawRoundRect(r, 28f, 28f, p); p.style = Paint.Style.FILL
        cv.restore()
    }
}

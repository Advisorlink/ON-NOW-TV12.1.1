package tv.onnow.kit

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.sin

/** The shared Games Night look for the games that draw their own TV layer: logo, drifting sparkles, player photos and the glow on whoever's turn it is. */
object Skin {
    /** Set by tests to read pictures from disk. */
    @Volatile var loader: ((String) -> InputStream?)? = null
    private var faces: Array<Bitmap?>? = null
    private var gn: Bitmap? = null; private var gnAt = 0L
    private val glows = arrayOfNulls<Bitmap>(4); private val spark = intArrayOf(0xFF6FE0FF.toInt(), 0xFFFF4FC0.toInt(), 0xFFB06EFF.toInt(), 0xFFFFD27A.toInt())
    private val r = RectF(); private val clip = Path()

    fun open(ctx: Context?, path: String): InputStream {
        loader?.let { return it(path) ?: throw java.io.FileNotFoundException(path) }
        if (path.endsWith("web/gn.png")) return java.io.FileInputStream(java.io.File(ctx!!.cacheDir, "games-night.png"))
        return ctx!!.assets.open(path)
    }
    fun w(v: View) = if (v.width > 0) v.width else 1920
    fun h(v: View) = if (v.height > 0) v.height else 1080
    val pulse get() = 0.5f + 0.5f * sin(SystemClock.uptimeMillis() / 350.0).toFloat()

    /** Call first in onDraw, after scaling to 1920 wide: blue wash at the top, sparkles, the Games Night logo top-left, and keeps the layer animating. */
    fun stage(v: View, cv: Canvas, p: Paint, H: Float, logoW: Float = 260f) {
        val now = SystemClock.uptimeMillis()
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, 0f, 0f, 280f, 0xB00A1470.toInt(), 0x000A1470, Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 1920f, 280f, p); p.shader = null
        for (i in 0 until 18) {
            val c = i % 4; val g = glows[c] ?: Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).also { b ->
                p.shader = RadialGradient(24f, 24f, 24f, intArrayOf(spark[c], (spark[c] and 0xFFFFFF) or 0x66000000, spark[c] and 0xFFFFFF), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP); Canvas(b).drawCircle(24f, 24f, 24f, p); p.shader = null; glows[c] = b }
            val sp = 0.012f + (i * 37 % 11) * 0.004f; val ph = (now * sp / 1000f + i * 0.137f) % 1f; val s = 14f + (i * 53 % 7) * 6f
            val x = ((i * 0.618f) % 1f) * 1920f + 40f * sin(now / 1900.0 + i).toFloat(); val y = H * (1.05f - ph * 1.1f)
            p.color = Color.WHITE; p.alpha = (255 * (0.35f + 0.3f * sin(now / 600.0 + i * 1.7).toFloat()) * sin(PI * ph).toFloat()).toInt().coerceIn(0, 255)
            r.set(x - s, y - s, x + s, y + s); cv.drawBitmap(g, null, r, p)
        }
        p.alpha = 255
        if (gn == null && now - gnAt > 3000 || gnAt == 0L) { gnAt = maxOf(1L, now); gn = runCatching { open(v.context, "web/gn.png").use { BitmapFactory.decodeStream(it) } }.getOrNull() }
        gn?.let { r.set(30f, 12f, 30f + logoW, 12f + logoW * it.height / it.width); cv.drawBitmap(it, null, r, p) }
        v.postInvalidateDelayed(80)
    }
    /** A player's round photo with a coloured ring. */
    fun face(ctx: Context?, cv: Canvas, p: Paint, av: Int, cx: Float, cy: Float, rad: Float, ring: Int) = face(ctx, cv, p, null, av, cx, cy, rad, ring)
    /** The photo the player took in the room if there is one, otherwise the avatar they chose. */
    fun face(ctx: Context?, cv: Canvas, p: Paint, name: String?, av: Int, cx: Float, cy: Float, rad: Float, ring: Int) {
        val f = faces ?: Array(24) { i -> runCatching { open(ctx, "kit/av$i.jpg").use { BitmapFactory.decodeStream(it) } }.getOrNull() }.also { faces = it }
        p.shader = null; p.style = Paint.Style.FILL; val w = Faces.get(name); val b = w?.photo ?: f[(w?.av ?: av) % 24]
        if (b != null) { clip.rewind(); clip.addCircle(cx, cy, rad, Path.Direction.CW); cv.save(); cv.clipPath(clip); r.set(cx - rad, cy - rad, cx + rad, cy + rad); p.color = Color.WHITE; cv.drawBitmap(b, null, r, p); cv.restore() } else { p.color = ring; cv.drawCircle(cx, cy, rad, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = maxOf(4f, rad * 0.12f); p.color = ring; cv.drawCircle(cx, cy, rad, p); p.style = Paint.Style.FILL
    }
    /** The breathing halo around the card of whoever's turn it is. */
    fun glow(cv: Canvas, p: Paint, l: Float, t: Float, rt: Float, b: Float, rad: Float, color: Int) {
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 8f + 16f * pulse; p.color = (color and 0xFFFFFF) or 0x55000000
        r.set(l - 4f, t - 4f, rt + 4f, b + 4f); cv.drawRoundRect(r, rad + 4f, rad + 4f, p); p.style = Paint.Style.FILL
    }
}

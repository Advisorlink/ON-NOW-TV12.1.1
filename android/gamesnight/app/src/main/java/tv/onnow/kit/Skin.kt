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
    /** The room's address on the home network, set by the home screen; every game's waiting screen shows it as a code to scan. */
    @Volatile var roomUrl: String? = null
    private var qr: Bitmap? = null; private var qrFor: String? = null
    fun code(): Bitmap? {
        val u = roomUrl ?: return null; if (u == qrFor) return qr
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(u, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 4))
        val b = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.RGB_565); for (y in 0 until m.height) for (x in 0 until m.width) b.setPixel(x, y, if (m.get(x, y)) Color.BLACK else Color.WHITE)
        qr = b; qrFor = u; return b
    }
    private fun line(cv: Canvas, p: Paint, s: String, y: Float, size: Float, color: Int) {
        p.shader = null; p.style = Paint.Style.FILL; p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textAlign = Paint.Align.CENTER; p.textSize = size; p.color = color
        val w = p.measureText(s); if (w > 560f) p.textSize = size * 560f / w; cv.drawText(s, 960f, y - (p.descent() + p.ascent()) / 2, p)
    }
    /** The card shown in the middle of a game's lobby while it is still short of players: the room code to scan, and the same-network note. */
    fun join(cv: Canvas, p: Paint, H: Float, title: String = "Waiting for another player", extra: String = "") {
        val t = H / 2 - 330f; val b = t + (if (extra.isEmpty()) 640f else 684f)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 14f; p.color = 0x442E9BFF; r.set(650f, t, 1270f, b); cv.drawRoundRect(r, 46f, 46f, p)
        p.style = Paint.Style.FILL; p.color = 0xF2070B2C.toInt(); cv.drawRoundRect(r, 46f, 46f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = 0xFF2E9BFF.toInt(); cv.drawRoundRect(r, 46f, 46f, p); p.style = Paint.Style.FILL
        line(cv, p, title, t + 54f, 40f, Color.WHITE)
        p.color = Color.WHITE; r.set(780f, t + 100f, 1140f, t + 460f); cv.drawRoundRect(r, 22f, 22f, p)
        val q = code()
        if (q != null) { r.set(792f, t + 112f, 1128f, t + 448f); val f = p.isFilterBitmap; p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = f }
        else { line(cv, p, "Connect this box", t + 262f, 30f, 0xFF10143C.toInt()); line(cv, p, "to Wi-Fi", t + 300f, 30f, 0xFF10143C.toInt()) }
        line(cv, p, "Scan with your phone camera to join", t + 500f, 30f, Color.WHITE)
        line(cv, p, "Your phone must be on the same", t + 552f, 28f, 0xFFFFD34D.toInt()); line(cv, p, "Wi-Fi network as this box", t + 590f, 28f, 0xFFFFD34D.toInt())
        if (extra.isNotEmpty()) line(cv, p, extra, t + 640f, 24f, 0xFFB9C6FF.toInt())
        p.textAlign = Paint.Align.LEFT
    }
    /** The small room code in the top right corner of a running game, for anyone who dropped out. */
    fun rejoin(cv: Canvas, p: Paint) {
        val q = code() ?: return; p.shader = null; p.style = Paint.Style.FILL; p.color = 0xE6070B2C.toInt(); r.set(1622f, 8f, 1912f, 136f); cv.drawRoundRect(r, 18f, 18f, p)
        p.color = Color.WHITE; r.set(1790f, 14f, 1906f, 130f); cv.drawRoundRect(r, 8f, 8f, p); r.set(1794f, 18f, 1902f, 126f); val f = p.isFilterBitmap; p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = f
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textAlign = Paint.Align.RIGHT; p.textSize = 21f; p.color = Color.WHITE; cv.drawText("Dropped out?", 1780f, 54f, p); p.color = 0xFFFFD34D.toInt(); cv.drawText("Scan to rejoin", 1780f, 84f, p)
        p.textSize = 16f; p.color = 0xFFB9C6FF.toInt(); cv.drawText("same Wi-Fi as the box", 1780f, 110f, p); p.textAlign = Paint.Align.LEFT
    }
    /** A player's round photo with a coloured ring. */
    fun face(ctx: Context?, cv: Canvas, p: Paint, av: Int, cx: Float, cy: Float, rad: Float, ring: Int) = face(ctx, cv, p, null, av, cx, cy, rad, ring)
    /** The photo the player took in the room if there is one, otherwise the avatar they chose. */
    fun face(ctx: Context?, cv: Canvas, p: Paint, name: String?, av: Int, cx: Float, cy: Float, rad: Float, ring: Int) {
        val f = faces ?: Array(25) { i -> runCatching { open(ctx, "kit/av$i.jpg").use { BitmapFactory.decodeStream(it) } }.getOrNull() }.also { faces = it }
        p.shader = null; p.style = Paint.Style.FILL; val w = Faces.get(name); val b = w?.photo ?: f[(w?.av ?: av) % 25]
        if (b != null) { clip.rewind(); clip.addCircle(cx, cy, rad, Path.Direction.CW); cv.save(); cv.clipPath(clip); r.set(cx - rad, cy - rad, cx + rad, cy + rad); p.color = Color.WHITE; cv.drawBitmap(b, null, r, p); cv.restore() } else { p.color = ring; cv.drawCircle(cx, cy, rad, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = maxOf(4f, rad * 0.12f); p.color = ring; cv.drawCircle(cx, cy, rad, p); p.style = Paint.Style.FILL
    }
    /** The breathing halo around the card of whoever's turn it is. */
    fun glow(cv: Canvas, p: Paint, l: Float, t: Float, rt: Float, b: Float, rad: Float, color: Int) {
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 8f + 16f * pulse; p.color = (color and 0xFFFFFF) or 0x55000000
        r.set(l - 4f, t - 4f, rt + 4f, b + 4f); cv.drawRoundRect(r, rad + 4f, rad + 4f, p); p.style = Paint.Style.FILL
    }
}

/** Test-only stand-ins for the drawing classes, built on Java2D, so the TV screens can be rendered to pictures off the box. */
package android.graphics

import java.awt.BasicStroke
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.*
import java.awt.image.BufferedImage

fun awt(c: Int) = java.awt.Color(c, true)
class RectF(@JvmField var left: Float, @JvmField var top: Float, @JvmField var right: Float, @JvmField var bottom: Float) {
    constructor() : this(0f, 0f, 0f, 0f)
    fun set(l: Float, t: Float, r: Float, b: Float) { left = l; top = t; right = r; bottom = b }
    fun setEmpty() = set(0f, 0f, 0f, 0f); fun contains(x: Float, y: Float) = left < right && top < bottom && x >= left && x < right && y >= top && y < bottom
    fun width() = right - left; fun height() = bottom - top; fun centerX() = (left + right) / 2; fun centerY() = (top + bottom) / 2
}
open class Shader { enum class TileMode { CLAMP, REPEAT, MIRROR }; var paint: java.awt.Paint? = null }
private fun stops(n: Int, f: FloatArray?): FloatArray { val o = f?.clone() ?: FloatArray(n) { it / (n - 1f) }; for (i in 1 until n) if (o[i] <= o[i - 1]) o[i] = o[i - 1] + 0.0001f; return o }
class LinearGradient(x0: Float, y0: Float, x1: Float, y1: Float, c: IntArray, f: FloatArray?, t: Shader.TileMode) : Shader() {
    constructor(x0: Float, y0: Float, x1: Float, y1: Float, a: Int, b: Int, t: Shader.TileMode) : this(x0, y0, x1, y1, intArrayOf(a, b), null, t)
    init { paint = java.awt.LinearGradientPaint(Point2D.Float(x0, y0), Point2D.Float(x1 + (if (x0 == x1 && y0 == y1) 1f else 0f), y1), stops(c.size, f), c.map { awt(it) }.toTypedArray()) }
}
class RadialGradient(cx: Float, cy: Float, r: Float, c: IntArray, f: FloatArray?, t: Shader.TileMode) : Shader() {
    constructor(cx: Float, cy: Float, r: Float, a: Int, b: Int, t: Shader.TileMode) : this(cx, cy, r, intArrayOf(a, b), null, t)
    init { paint = java.awt.RadialGradientPaint(cx, cy, r, stops(c.size, f), c.map { awt(it) }.toTypedArray()) }
}
class Typeface(val style: Int) { companion object { @JvmField val SANS_SERIF = Typeface(0); @JvmField val DEFAULT = Typeface(0); @JvmField val DEFAULT_BOLD = Typeface(1); @JvmStatic fun create(f: Typeface?, s: Int) = Typeface(s); @JvmStatic fun create(f: String?, s: Int) = Typeface(s) } }
class Paint(flags: Int) {
    constructor() : this(0)
    enum class Style { FILL, STROKE, FILL_AND_STROKE }; enum class Align { LEFT, CENTER, RIGHT }; enum class Join { MITER, ROUND, BEVEL }; enum class Cap { BUTT, ROUND, SQUARE }
    private var col = 0xFF000000.toInt(); private var st = Style.FILL; private var sw = 1f; private var ts = 12f; private var tf: Typeface? = null; private var al = Align.LEFT; private var sh: Shader? = null; private var jn = Join.MITER; private var cp = Cap.BUTT
    fun getColor() = col; fun setColor(c: Int) { col = c }; fun getStyle() = st; fun setStyle(s: Style) { st = s }; fun getStrokeWidth() = sw; fun setStrokeWidth(w: Float) { sw = w }
    fun getTextSize() = ts; fun setTextSize(s: Float) { ts = s }; fun getTypeface() = tf; fun setTypeface(t: Typeface?): Typeface? { tf = t; return t }
    fun getTextAlign() = al; fun setTextAlign(a: Align) { al = a }; fun getShader() = sh; fun setShader(s: Shader?): Shader? { sh = s; return s }
    fun setStrokeJoin(j: Join) { jn = j }; fun setStrokeCap(c: Cap) { cp = c }; fun setAlpha(a: Int) { col = (col and 0xFFFFFF) or (a shl 24) }; fun getAlpha() = col ushr 24; private var fb = true; fun setFilterBitmap(b: Boolean) { fb = b }; fun isFilterBitmap() = fb; fun setAntiAlias(b: Boolean) {}
    fun setShadowLayer(r: Float, dx: Float, dy: Float, c: Int) {}; fun clearShadowLayer() {}
    var letterSpacing = 0f
    fun font(): Font = Font("SansSerif", (if ((tf?.style ?: 0) and 1 != 0) Font.BOLD else 0) or (if ((tf?.style ?: 0) and 2 != 0) Font.ITALIC else 0), 10).deriveFont(ts * 0.96f)
    private val frc = java.awt.font.FontRenderContext(null, true, true)
    fun measureText(s: String) = font().getStringBounds(s, frc).width.toFloat()
    fun ascent() = -ts * 0.93f; fun descent() = ts * 0.24f
    fun apply(g: Graphics2D) { g.paint = sh?.paint ?: awt(col); g.stroke = BasicStroke(sw, if (cp == Cap.ROUND) BasicStroke.CAP_ROUND else BasicStroke.CAP_BUTT, if (jn == Join.ROUND) BasicStroke.JOIN_ROUND else BasicStroke.JOIN_MITER) }
}
class Path {
    enum class Direction { CW, CCW }
    val shape = Path2D.Float()
    fun rewind() = shape.reset(); fun reset() = shape.reset(); fun moveTo(x: Float, y: Float) = shape.moveTo(x, y); fun lineTo(x: Float, y: Float) = shape.lineTo(x, y); fun close() = shape.closePath()
    fun quadTo(a: Float, b: Float, c: Float, d: Float) = shape.quadTo(a, b, c, d); fun cubicTo(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) = shape.curveTo(a, b, c, d, e, f)
    fun addCircle(x: Float, y: Float, r: Float, d: Direction) = shape.append(Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r), false)
    fun arcTo(o: RectF, start: Float, sweep: Float) = shape.append(Arc2D.Float(o.left, o.top, o.width(), o.height(), -start, -sweep, Arc2D.OPEN), true)
    fun arcTo(o: RectF, start: Float, sweep: Float, force: Boolean) = shape.append(Arc2D.Float(o.left, o.top, o.width(), o.height(), -start, -sweep, Arc2D.OPEN), !force)
}
class Bitmap(val img: BufferedImage) {
    enum class Config { ALPHA_8, RGB_565, ARGB_4444, ARGB_8888 }; enum class CompressFormat { JPEG, PNG, WEBP }
    fun getWidth() = img.width; fun getHeight() = img.height; fun recycle() {}
    fun setPixel(x: Int, y: Int, c: Int) = img.setRGB(x, y, c)
    fun compress(f: CompressFormat, q: Int, o: java.io.OutputStream) = javax.imageio.ImageIO.write(img, "png", o)
    companion object {
        @JvmStatic fun createBitmap(w: Int, h: Int, c: Config) = Bitmap(BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB))
        @JvmStatic fun createScaledBitmap(b: Bitmap, w: Int, h: Int, f: Boolean): Bitmap { val o = createBitmap(w, h, Config.ARGB_8888); val g = o.img.createGraphics(); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(b.img, 0, 0, w, h, null); g.dispose(); return o }
    }
}
class BitmapFactory {
    class Options { @JvmField var inPreferredConfig: Bitmap.Config? = null; @JvmField var inSampleSize = 1 }
    companion object {
        @JvmStatic fun decodeStream(s: java.io.InputStream?): Bitmap? = s?.let { javax.imageio.ImageIO.read(it) }?.let { Bitmap(it) }
        @JvmStatic fun decodeStream(s: java.io.InputStream?, r: Rect?, o: Options?): Bitmap? = decodeStream(s)
        @JvmStatic fun decodeFile(p: String?): Bitmap? = p?.let { java.io.File(it) }?.takeIf { it.isFile }?.let { Bitmap(javax.imageio.ImageIO.read(it)) }
    }
}
class Canvas(b: Bitmap) {
    val g: Graphics2D = b.img.createGraphics().also { it.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); it.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); it.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR) }
    private val stack = ArrayList<Pair<AffineTransform, java.awt.Shape?>>()
    fun save(): Int { stack += g.transform to g.clip; return stack.size }
    fun restore() { val (t, c) = stack.removeAt(stack.size - 1); g.transform = t; g.clip = c }
    fun scale(x: Float, y: Float) = g.scale(x.toDouble(), y.toDouble()); fun translate(x: Float, y: Float) = g.translate(x.toDouble(), y.toDouble())
    fun rotate(d: Float) = g.rotate(Math.toRadians(d.toDouble())); fun rotate(d: Float, x: Float, y: Float) = g.rotate(Math.toRadians(d.toDouble()), x.toDouble(), y.toDouble())
    fun clipPath(p: Path): Boolean { g.clip(p.shape); return true }
    fun clipRect(l: Float, t: Float, r: Float, b: Float): Boolean { g.clip(Rectangle2D.Float(l, t, r - l, b - t)); return true }
    private fun put(s: java.awt.Shape, p: Paint) { p.apply(g); if (p.getStyle() != Paint.Style.STROKE) g.fill(s); if (p.getStyle() != Paint.Style.FILL) g.draw(s) }
    fun drawColor(c: Int) { g.paint = awt(c); g.fillRect(0, 0, 9999, 9999) }
    fun drawRect(l: Float, t: Float, r: Float, b: Float, p: Paint) = put(Rectangle2D.Float(l, t, r - l, b - t), p)
    fun drawRect(o: RectF, p: Paint) = drawRect(o.left, o.top, o.right, o.bottom, p)
    fun drawRoundRect(o: RectF, rx: Float, ry: Float, p: Paint) = put(RoundRectangle2D.Float(o.left, o.top, o.width(), o.height(), minOf(rx * 2, o.width()), minOf(ry * 2, o.height())), p)
    fun drawCircle(x: Float, y: Float, r: Float, p: Paint) = put(Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r), p)
    fun drawOval(o: RectF, p: Paint) = put(Ellipse2D.Float(o.left, o.top, o.width(), o.height()), p)
    fun drawLine(a: Float, b: Float, c: Float, d: Float, p: Paint) { p.apply(g); g.draw(Line2D.Float(a, b, c, d)) }
    fun drawArc(o: RectF, start: Float, sweep: Float, center: Boolean, p: Paint) = put(Arc2D.Float(o.left, o.top, o.width(), o.height(), -start, -sweep, if (center) Arc2D.PIE else Arc2D.OPEN), p)
    fun drawPath(pa: Path, p: Paint) = put(pa.shape, p)
    fun drawBitmap(b: Bitmap, src: Rect?, d: RectF, p: Paint?) { if (p != null && !p.isFilterBitmap()) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR) else g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); val c = g.composite; val al = (p?.getAlpha() ?: 255) / 255f; if (al < 1f) g.composite = java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, al); g.drawImage(b.img, d.left.toInt(), d.top.toInt(), d.width().toInt(), d.height().toInt(), null); g.composite = c }
    fun drawText(s: String, x: Float, y: Float, p: Paint) {
        val w = p.measureText(s); val x0 = when (p.getTextAlign()) { Paint.Align.CENTER -> x - w / 2; Paint.Align.RIGHT -> x - w; else -> x }
        val gv = p.font().createGlyphVector(g.fontRenderContext, s); put(gv.getOutline(x0, y), p)
    }
}
class Color {
    companion object {
        const val BLACK = -0x1000000; const val WHITE = -1; const val TRANSPARENT = 0; const val RED = -0x10000; const val GREEN = -0xff0100; const val BLUE = -0xffff01; const val YELLOW = -0x100; const val GRAY = -0x777778
        @JvmStatic fun red(c: Int) = c shr 16 and 255; @JvmStatic fun green(c: Int) = c shr 8 and 255; @JvmStatic fun blue(c: Int) = c and 255; @JvmStatic fun alpha(c: Int) = c ushr 24
        @JvmStatic fun rgb(r: Int, g: Int, b: Int) = -0x1000000 or (r shl 16) or (g shl 8) or b; @JvmStatic fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
        @JvmStatic fun parseColor(s: String) = java.lang.Long.parseLong(s.removePrefix("#"), 16).toInt().let { if (s.length <= 7) it or -0x1000000 else it }
    }
}
class Matrix { var sx = 1f; var sy = 1f; var tx = 0f; var ty = 0f
    fun setScale(x: Float, y: Float) { sx = x; sy = y; tx = 0f; ty = 0f }; fun postTranslate(x: Float, y: Float): Boolean { tx += x; ty += y; return true } }
class BitmapShader(val b: Bitmap, a: Shader.TileMode, c: Shader.TileMode) : Shader() {
    init { paint = java.awt.TexturePaint(b.img, Rectangle2D.Float(0f, 0f, b.img.width.toFloat(), b.img.height.toFloat())) }
    fun setLocalMatrix(m: Matrix) { paint = java.awt.TexturePaint(b.img, Rectangle2D.Float(m.tx, m.ty, b.img.width * m.sx, b.img.height * m.sy)) }
}

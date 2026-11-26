package tv.onnow.fivesecond

import android.content.Context
import android.graphics.*
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The board is the square of half-size H on y = 0; +z comes toward the viewer. The track spirals in from the near-left corner to the middle. */
object Cam {
    const val H = 1.2f
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 0.1f, 50f)
        val t = Math.toRadians(46.0); val d = 4.9f
        Matrix.setLookAtM(v, 0, 0.12f, d * sin(t).toFloat() + 0.15f, d * cos(t).toFloat() + 0.12f, 0.12f, 0.15f, 0.12f, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
}

object Track {
    val pts = Array(Game.GOAL + 1) { FloatArray(2) }
    init {
        val k = 3000; val xs = FloatArray(k + 1); val zs = FloatArray(k + 1); val len = FloatArray(k + 1)
        for (i in 0..k) {
            val u = i.toFloat() / k; val a = Math.toRadians(140.0) + u * 1.5 * 2 * Math.PI; val r = 0.98f - 0.54f * u
            xs[i] = (r * cos(a)).toFloat(); zs[i] = (r * sin(a)).toFloat()
            if (i > 0) len[i] = len[i - 1] + hypot(xs[i] - xs[i - 1], zs[i] - zs[i - 1])
        }
        var j = 0
        for (n in 0 until Game.GOAL) { val want = len[k] * n / (Game.GOAL - 1); while (j < k && len[j] < want) j++; pts[n][0] = xs[j]; pts[n][1] = zs[j] }
    }
    fun at(t: Float): FloatArray {
        val i = t.toInt().coerceIn(0, Game.GOAL); val n = (i + 1).coerceAtMost(Game.GOAL); val f = (t - i).coerceIn(0f, 1f)
        return floatArrayOf(pts[i][0] + (pts[n][0] - pts[i][0]) * f, pts[i][1] + (pts[n][1] - pts[i][1]) * f)
    }
}

object Art {
    val COLORS = intArrayOf(0xFFE53935.toInt(), 0xFF1E88E5.toInt(), 0xFF43A047.toInt(), 0xFFFDD835.toInt(), 0xFF8E24AA.toInt(), 0xFFFB8C00.toInt(), 0xFFEC407A.toInt(), 0xFF00ACC1.toInt())
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private fun shade(c: Int, k: Float) = Color.rgb((Color.red(c) * k).toInt().coerceIn(0, 255), (Color.green(c) * k).toInt().coerceIn(0, 255), (Color.blue(c) * k).toInt().coerceIn(0, 255))
    private fun light(c: Int, a: Int) = Color.rgb(minOf(255, Color.red(c) + a), minOf(255, Color.green(c) + a), minOf(255, Color.blue(c) + a))

    /** A glossy playing piece standing on (cx, base), h tall. */
    fun pawn(cv: Canvas, p: Paint, cx: Float, base: Float, h: Float, color: Int) {
        val w = h * 0.56f
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(cx - w / 2, 0f, cx + w / 2, 0f, intArrayOf(shade(color, 0.55f), light(color, 70), color, shade(color, 0.5f)), floatArrayOf(0f, 0.32f, 0.6f, 1f), Shader.TileMode.CLAMP)
        cv.drawOval(RectF(cx - w / 2, base - h * 0.2f, cx + w / 2, base), p)
        val body = Path(); body.moveTo(cx - w * 0.42f, base - h * 0.1f); body.quadTo(cx - w * 0.12f, base - h * 0.34f, cx - w * 0.15f, base - h * 0.62f)
        body.lineTo(cx + w * 0.15f, base - h * 0.62f); body.quadTo(cx + w * 0.12f, base - h * 0.34f, cx + w * 0.42f, base - h * 0.1f); body.close(); cv.drawPath(body, p)
        cv.drawOval(RectF(cx - w * 0.3f, base - h * 0.68f, cx + w * 0.3f, base - h * 0.56f), p)
        val r = h * 0.2f; val cy = base - h * 0.8f
        p.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.5f, intArrayOf(light(color, 110), color, shade(color, 0.5f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r, p); p.shader = null
        p.color = 0x99FFFFFF.toInt(); cv.drawOval(RectF(cx - r * 0.6f, cy - r * 0.7f, cx - r * 0.1f, cy - r * 0.25f), p)
    }
    fun pawns(): Bitmap {
        val b = Bitmap.createBitmap(1024, 192, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0..7) pawn(cv, p, i * 128f + 64f, 188f, 180f, COLORS[i])
        return b
    }
    private fun label(cv: Canvas, s: String, x: Float, y: Float, size: Float, fill: Int, edge: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); p.typeface = bold; p.textSize = size; p.textAlign = Paint.Align.CENTER; val by = y - (p.descent() + p.ascent()) / 2
        p.style = Paint.Style.STROKE; p.strokeWidth = size * 0.16f; p.color = edge; cv.drawText(s, x, by, p); p.style = Paint.Style.FILL; p.color = fill; cv.drawText(s, x, by, p)
    }
    fun board(): Bitmap {
        val n = 1024; val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun bx(v: Float) = (v / Cam.H * 0.5f + 0.5f) * n
        p.color = 0xFFFF8F00.toInt(); cv.drawRoundRect(RectF(0f, 0f, n.toFloat(), n.toFloat()), 60f, 60f, p)
        p.shader = RadialGradient(n / 2f, n / 2f, n * 0.62f, 0xFF8A3FF0.toInt(), 0xFF3A0F8C.toInt(), Shader.TileMode.CLAMP)
        cv.drawRoundRect(RectF(16f, 16f, n - 16f, n - 16f), 48f, 48f, p); p.shader = null
        p.color = 0x18FFFFFF; for (a in 0 until 12) { cv.save(); cv.rotate(a * 30f, n / 2f, n / 2f); val w = Path(); w.moveTo(n / 2f, n / 2f); w.lineTo(n / 2f - 70, -200f); w.lineTo(n / 2f + 70, -200f); w.close(); cv.drawPath(w, p); cv.restore() }
        val path = Path(); Track.pts.forEachIndexed { i, q -> if (i == 0) path.moveTo(bx(q[0]), bx(q[1])) else path.lineTo(bx(q[0]), bx(q[1])) }
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.pathEffect = CornerPathEffect(90f)
        p.strokeWidth = 74f; p.color = 0xFF2A0A66.toInt(); cv.drawPath(path, p); p.strokeWidth = 54f; p.color = 0xFFFFFFFF.toInt(); cv.drawPath(path, p)
        p.pathEffect = null; p.style = Paint.Style.FILL
        val ring = intArrayOf(0xFFFF5252.toInt(), 0xFFFFB300.toInt(), 0xFF40C4FF.toInt(), 0xFF69F0AE.toInt(), 0xFFFF4081.toInt())
        Track.pts.forEachIndexed { i, q ->
            val cx = bx(q[0]); val cy = bx(q[1]); val last = i == Game.GOAL; val r = if (last) 96f else 62f
            val c = if (i == 0) 0xFF2ECC40.toInt() else if (last) 0xFFFFC400.toInt() else ring[i % ring.size]
            p.color = 0xFF2A0A66.toInt(); cv.drawCircle(cx, cy + 6, r + 8, p)
            p.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.35f, r * 1.5f, light(c, 80), shade(c, 0.75f), Shader.TileMode.CLAMP); cv.drawCircle(cx, cy, r, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = Color.WHITE; cv.drawCircle(cx, cy, r, p); p.style = Paint.Style.FILL
            label(cv, if (i == 0) "GO" else if (last) "WIN" else i.toString(), cx, cy, if (last) 62f else 50f, Color.WHITE, 0xFF2A0A66.toInt())
        }
        return b
    }
    fun glow(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.WHITE, 0x99FFFFFF.toInt(), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawRect(0f, 0f, 128f, 128f, p); return b
    }
}

class Board(private val ctx: Context, private val hub: Hub) : GLSurfaceView.Renderer {
    private class Spr(val color: Int, val x: Float, val y: Float, val z: Float)

    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0; private var aP = 0
    private var texBg = 0; private var texBoard = 0; private var texPawn = 0; private var texGlow = 0
    private var vp = FloatArray(16); private val m = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f); private val cell = FloatArray(4)
    private val disp = FloatArray(8); private var lastAt = 0L
    private val list = ArrayList<Spr>()

    private fun shader(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
    private fun texture(b: Bitmap, mips: Boolean): Int {
        val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, if (mips) GLES20.GL_LINEAR_MIPMAP_LINEAR else GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
        if (mips) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        b.recycle(); return id[0]
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, shader(GLES20.GL_VERTEX_SHADER, "uniform mat4 uM; uniform vec4 uUv; attribute vec2 aP; varying vec2 vT; void main(){ vT = uUv.xy + (aP + 0.5) * uUv.zw; gl_Position = uM * vec4(aP.x, 0.0, aP.y, 1.0); }"))
        GLES20.glAttachShader(prog, shader(GLES20.GL_FRAGMENT_SHADER, "precision mediump float; uniform sampler2D uT; uniform vec4 uC; varying vec2 vT; void main(){ gl_FragColor = texture2D(uT, vT) * uC; }"))
        GLES20.glLinkProgram(prog); GLES20.glUseProgram(prog)
        uM = GLES20.glGetUniformLocation(prog, "uM"); uUv = GLES20.glGetUniformLocation(prog, "uUv"); uC = GLES20.glGetUniformLocation(prog, "uC"); aP = GLES20.glGetAttribLocation(prog, "aP")
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uT"), 0)
        val bg = ctx.assets.open("bg.jpg").use { BitmapFactory.decodeStream(it) }
        val pot = Bitmap.createScaledBitmap(bg, 2048, 1024, true); if (pot !== bg) bg.recycle()
        texBg = texture(pot, false); texBoard = texture(Art.board(), true); texGlow = texture(Art.glow(), false); texPawn = texture(Art.pawns(), false)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }
    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { GLES20.glViewport(0, 0, width, height); vp = Cam.vp(width.toFloat() / maxOf(1, height)) }

    private fun tint(rgb: Int, a: Float) = GLES20.glUniform4f(uC, (rgb shr 16 and 255) / 255f * a, (rgb shr 8 and 255) / 255f * a, (rgb and 255) / 255f * a, a)
    private fun draw(tex: Int, uv: FloatArray) {
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform4fv(uUv, 1, uv, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun flat(tex: Int, x: Float, z: Float, w: Float, h: Float) { Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, 0.002f, z); Matrix.scaleM(m, 0, w, 1f, h); draw(tex, full) }
    private fun stand(s: Spr) {
        val hgt = 0.42f; val wid = hgt * 2f / 3f
        cell[0] = s.color / 8f; cell[1] = 0f; cell[2] = 0.125f; cell[3] = 1f
        tint(0xFFFFFF, 1f); Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, s.x, s.y, s.z + 0.04f); Matrix.rotateM(m, 0, 74f, 1f, 0f, 0f)
        Matrix.translateM(m, 0, 0f, 0f, -hgt / 2); Matrix.scaleM(m, 0, wid, 1f, hgt); draw(texPawn, cell)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap; val n = minOf(8, s.seats.size)
        val dt = if (lastAt == 0L) 0f else minOf(100L, now - lastAt).toFloat(); lastAt = now
        for (i in 0 until n) { val want = s.seats[i].pos.toFloat(); disp[i] = if (want < disp[i]) want else minOf(want, disp[i] + dt * 0.0026f) }

        GLES20.glUseProgram(prog); GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glEnableVertexAttribArray(aP); GLES20.glVertexAttribPointer(aP, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.75f, 0.75f, 0.75f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.65f); flat(texGlow, 0f, 0.14f, Cam.H * 3f, Cam.H * 3f)
        tint(0xFFFFFF, 1f); flat(texBoard, 0f, 0f, Cam.H * 2, Cam.H * 2)

        list.clear()
        for (i in 0 until n) {
            val w = Track.at(disp[i]); val a = i * Math.PI / 4
            val x = w[0] + (if (n > 1) 0.085f * cos(a).toFloat() else 0f); val z = w[1] + (if (n > 1) 0.07f * sin(a).toFloat() else 0f)
            val hop = 0.16f * abs(sin((disp[i] - disp[i].toInt()) * Math.PI)).toFloat()
            if (s.phase == 1 && i == s.hot) { tint(0xFFE24A, 0.6f + 0.25f * sin(now / 220.0).toFloat()); flat(texGlow, x, z, 0.5f, 0.42f) }
            list += Spr(s.seats[i].color.coerceIn(0, 7), x, hop, z)
        }
        list.sortBy { it.z }
        tint(0, 0.5f); for (sp in list) flat(texGlow, sp.x, sp.z + 0.02f, 0.26f, 0.17f)
        for (sp in list) stand(sp)
    }
}

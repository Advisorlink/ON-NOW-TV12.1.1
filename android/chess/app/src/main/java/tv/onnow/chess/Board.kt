package tv.onnow.chess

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
import kotlin.math.sin

/** The board is the square of half-size H on y = 0; +z comes toward the viewer, so white sits nearest. */
object Cam {
    const val H = 1.2f; const val N = 1024f; const val EDGE = 64f; const val SQ = 112f
    const val S = 2f * H * SQ / N
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 0.1f, 50f)
        val t = Math.toRadians(56.0); val d = 4.9f
        Matrix.setLookAtM(v, 0, 0f, d * sin(t).toFloat() + 0.15f, d * cos(t).toFloat() + 0.12f, 0f, 0.15f, 0.12f, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
    fun x(sq: Int) = -H + 2f * H * (EDGE + SQ * ((sq and 7) + 0.5f)) / N
    fun z(sq: Int) = -H + 2f * H * (EDGE + SQ * (7 - (sq shr 3) + 0.5f)) / N
}

object Art {
    fun board(): Bitmap {
        val n = Cam.N.toInt(); val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, n.toFloat(), n.toFloat(), 0xFF5A3418.toInt(), 0xFF2A1608.toInt(), Shader.TileMode.CLAMP)
        cv.drawRoundRect(RectF(0f, 0f, n.toFloat(), n.toFloat()), 34f, 34f, p); p.shader = null
        for (r in 0..7) for (f in 0..7) {
            val l = Cam.EDGE + f * Cam.SQ; val t = Cam.EDGE + (7 - r) * Cam.SQ; val dark = (r + f) % 2 == 0
            p.shader = LinearGradient(l, t, l + Cam.SQ, t + Cam.SQ, if (dark) 0xFF74461F.toInt() else 0xFFE0BC84.toInt(), if (dark) 0xFF552E12.toInt() else 0xFFC99C60.toInt(), Shader.TileMode.CLAMP)
            cv.drawRect(l, t, l + Cam.SQ, t + Cam.SQ, p)
        }
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = 0xFFE9C46A.toInt()
        cv.drawRect(Cam.EDGE - 5, Cam.EDGE - 5, n - Cam.EDGE + 5, n - Cam.EDGE + 5, p)
        p.strokeWidth = 3f; p.color = 0x80E9C46A.toInt(); cv.drawRoundRect(RectF(10f, 10f, n - 10f, n - 10f), 28f, 28f, p)
        p.style = Paint.Style.FILL; p.color = 0xFFF1D68A.toInt(); p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textSize = 34f; p.textAlign = Paint.Align.CENTER
        for (i in 0..7) {
            cv.drawText(('a' + i).toString(), Cam.EDGE + (i + 0.5f) * Cam.SQ, n - 18f, p)
            cv.drawText((8 - i).toString(), 30f, Cam.EDGE + (i + 0.5f) * Cam.SQ + 12f, p)
        }
        return b
    }
    fun glow(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.WHITE, 0x99FFFFFF.toInt(), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawRect(0f, 0f, 128f, 128f, p); return b
    }
    fun white(): Bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE) }
}

class Board(private val ctx: Context, private val hub: Hub) : GLSurfaceView.Renderer {
    private class Spr(val piece: Int, val x: Float, val y: Float, val z: Float, val a: Float)

    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0; private var aP = 0
    private var texBg = 0; private var texBoard = 0; private var texPieces = 0; private var texGlow = 0; private var texWhite = 0
    private var vp = FloatArray(16); private val m = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f)
    private var shown: Snap? = null; private var prev = IntArray(64); private var animAt = 0L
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
        texBg = texture(pot, false); texBoard = texture(Art.board(), true); texGlow = texture(Art.glow(), false); texWhite = texture(Art.white(), false)
        val opt = BitmapFactory.Options().apply { inPremultiplied = true }
        texPieces = texture(ctx.assets.open("pieces.png").use { BitmapFactory.decodeStream(it, null, opt)!! }, true)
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
    private val cell = FloatArray(4)
    private fun stand(s: Spr) {
        val t = abs(s.piece) - 1; val hgt = 0.47f; val wid = hgt * 2f / 3f
        cell[0] = t / 8f; cell[1] = if (s.piece > 0) 0f else 0.5f; cell[2] = 0.125f; cell[3] = 0.5f
        tint(0xFFFFFF, s.a); Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, s.x, s.y, s.z + 0.05f); Matrix.rotateM(m, 0, 68f, 1f, 0f, 0f)
        Matrix.translateM(m, 0, 0f, 0f, -hgt / 2); Matrix.scaleM(m, 0, wid, 1f, hgt); draw(texPieces, cell)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap; val old = shown
        if (old !== s) {
            if (old != null && old.gameId == s.gameId && s.sans.size == old.sans.size + 1) { prev = old.board; animAt = now } else animAt = 0L
            shown = s
        }
        val t = if (animAt == 0L) 1f else ((now - animAt) / 420f).coerceIn(0f, 1f)
        val g = t * t * (3 - 2 * t)

        GLES20.glUseProgram(prog); GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glEnableVertexAttribArray(aP); GLES20.glVertexAttribPointer(aP, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.8f, 0.8f, 0.8f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.7f); flat(texGlow, 0f, 0.14f, Cam.H * 3f, Cam.H * 3f)
        tint(0xFFFFFF, 1f); flat(texBoard, 0f, 0f, Cam.H * 2, Cam.H * 2)
        if (s.phase != 0 && s.from >= 0) { tint(0xFFE24A, 0.42f); flat(texWhite, Cam.x(s.from), Cam.z(s.from), Cam.S, Cam.S); flat(texWhite, Cam.x(s.to), Cam.z(s.to), Cam.S, Cam.S) }
        if (s.check >= 0) { tint(0xFF2A2A, 0.6f + 0.25f * sin(now / 200.0).toFloat()); flat(texGlow, Cam.x(s.check), Cam.z(s.check), Cam.S * 1.7f, Cam.S * 1.7f) }

        list.clear()
        val moving = t < 1f && s.to >= 0
        val rookTo = if (moving && abs(s.board[s.to]) == 6 && abs(s.to - s.from) == 2) (s.from + s.to) / 2 else -1
        val rookFrom = if (rookTo < 0) -1 else if (s.to > s.from) s.to + 1 else s.to - 2
        for (sq in 0..63) {
            val p = s.board[sq]
            if (moving && sq == s.to) {
                if (prev[sq] != 0) list += Spr(prev[sq], Cam.x(sq), 0f, Cam.z(sq) - 0.001f, 1f - g)
                val fx = Cam.x(s.from); val fz = Cam.z(s.from)
                val hop = if (abs(p) == 2) 0.35f else 0.1f
                list += Spr(if (prev[s.from] != 0 && g < 0.85f) prev[s.from] else p, fx + (Cam.x(sq) - fx) * g, hop * sin(Math.PI * t).toFloat(), fz + (Cam.z(sq) - fz) * g, 1f)
            } else if (moving && sq == rookTo && p != 0) {
                val fx = Cam.x(rookFrom); list += Spr(p, fx + (Cam.x(sq) - fx) * g, 0f, Cam.z(sq), 1f)
            } else if (p != 0) list += Spr(p, Cam.x(sq), 0f, Cam.z(sq), 1f)
            else if (moving && prev[sq] != 0 && sq != s.from && sq != rookFrom) list += Spr(prev[sq], Cam.x(sq), 0f, Cam.z(sq), 1f - g)
        }
        list.sortBy { it.z }
        tint(0, 0.5f); for (sp in list) flat(texGlow, sp.x, sp.z + 0.02f, 0.3f, 0.2f)
        for (sp in list) stand(sp)
    }
}

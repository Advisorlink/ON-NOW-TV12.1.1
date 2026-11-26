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
    const val H = 1.2f; const val HT = 1.17f; const val N = 1024f; const val EDGE = 64f; const val SQ = 112f
    const val S = 2f * HT * SQ / N
    const val U = 0.11f
    val eye = FloatArray(3)
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 0.1f, 50f)
        val t = Math.toRadians(36.0); val d = 4.25f; val ly = 0.3f; val lz = 0.02f
        eye[0] = 0f; eye[1] = d * sin(t).toFloat() + ly; eye[2] = d * cos(t).toFloat() + lz
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], 0f, ly, lz, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
    fun x(sq: Int) = -HT + 2f * HT * (EDGE + SQ * ((sq and 7) + 0.5f)) / N
    fun z(sq: Int) = -HT + 2f * HT * (EDGE + SQ * (7 - (sq shr 3) + 0.5f)) / N
}

object Art {
    fun board(): Bitmap {
        val n = Cam.N.toInt(); val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, n.toFloat(), n.toFloat(), 0xFF2A1A12.toInt(), 0xFF0C0706.toInt(), Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, n.toFloat(), n.toFloat(), p); p.shader = null
        for (r in 0..7) for (f in 0..7) {
            val l = Cam.EDGE + f * Cam.SQ; val t = Cam.EDGE + (7 - r) * Cam.SQ; val dark = (r + f) % 2 == 0
            p.shader = LinearGradient(l, t, l + Cam.SQ, t + Cam.SQ, if (dark) 0xFF3A2416.toInt() else 0xFFEBCB9C.toInt(), if (dark) 0xFF1C110A.toInt() else 0xFFCFA46C.toInt(), Shader.TileMode.CLAMP)
            cv.drawRect(l, t, l + Cam.SQ, t + Cam.SQ, p)
        }
        p.shader = LinearGradient(0f, 0f, n.toFloat(), n * 0.8f, intArrayOf(0, 0x30FFFFFF, 0, 0x18FFFFFF, 0), floatArrayOf(0.15f, 0.32f, 0.5f, 0.72f, 0.9f), Shader.TileMode.CLAMP)
        cv.drawRect(Cam.EDGE, Cam.EDGE, n - Cam.EDGE, n - Cam.EDGE, p)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = 0xFFE9C46A.toInt()
        cv.drawRect(Cam.EDGE - 5, Cam.EDGE - 5, n - Cam.EDGE + 5, n - Cam.EDGE + 5, p)
        p.strokeWidth = 8f; p.color = 0xFFF2C766.toInt(); cv.drawRect(4f, 4f, n - 4f, n - 4f, p)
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
    fun ring(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); p.style = Paint.Style.STROKE
        p.strokeWidth = 22f; p.color = 0x55FFFFFF; cv.drawRoundRect(RectF(12f, 12f, 116f, 116f), 16f, 16f, p)
        p.strokeWidth = 10f; p.color = Color.WHITE; cv.drawRoundRect(RectF(12f, 12f, 116f, 116f), 16f, 16f, p)
        return b
    }
    fun white(): Bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE) }
}

class Board(private val ctx: Context, private val hub: Hub) : GLSurfaceView.Renderer {
    private class Spr(val piece: Int, val x: Float, val y: Float, val z: Float, val a: Float)

    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0
    private var lit = 0; private var lVP = 0; private var lM = 0; private var lCol = 0; private var lEye = 0; private var lMat = 0
    private var vbo = 0; private var first = IntArray(0); private var count = IntArray(0)
    private var texBg = 0; private var texBoard = 0; private var texGlow = 0; private var texWhite = 0; private var texRing = 0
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
    private fun text(name: String) = ctx.assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, shader(GLES20.GL_VERTEX_SHADER, "uniform mat4 uM; uniform vec4 uUv; attribute vec2 aP; varying vec2 vT; void main(){ vT = uUv.xy + (aP + 0.5) * uUv.zw; gl_Position = uM * vec4(aP.x, 0.0, aP.y, 1.0); }"))
        GLES20.glAttachShader(prog, shader(GLES20.GL_FRAGMENT_SHADER, "precision mediump float; uniform sampler2D uT; uniform vec4 uC; varying vec2 vT; void main(){ gl_FragColor = texture2D(uT, vT) * uC; }"))
        GLES20.glBindAttribLocation(prog, 0, "aP"); GLES20.glLinkProgram(prog); GLES20.glUseProgram(prog)
        uM = GLES20.glGetUniformLocation(prog, "uM"); uUv = GLES20.glGetUniformLocation(prog, "uUv"); uC = GLES20.glGetUniformLocation(prog, "uC")
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uT"), 0)
        lit = GLES20.glCreateProgram()
        GLES20.glAttachShader(lit, shader(GLES20.GL_VERTEX_SHADER, text("lit.vert"))); GLES20.glAttachShader(lit, shader(GLES20.GL_FRAGMENT_SHADER, text("lit.frag")))
        GLES20.glBindAttribLocation(lit, 0, "aPos"); GLES20.glBindAttribLocation(lit, 1, "aNor"); GLES20.glLinkProgram(lit)
        lVP = GLES20.glGetUniformLocation(lit, "uVP"); lM = GLES20.glGetUniformLocation(lit, "uM"); lCol = GLES20.glGetUniformLocation(lit, "uCol"); lEye = GLES20.glGetUniformLocation(lit, "uEye"); lMat = GLES20.glGetUniformLocation(lit, "uMat")
        val raw = ctx.assets.open("mesh.bin").use { it.readBytes() }
        val bb = ByteBuffer.allocateDirect(raw.size).order(ByteOrder.LITTLE_ENDIAN); bb.put(raw); bb.position(0)
        val n = bb.getInt(0); count = IntArray(n) { bb.getInt(4 + it * 4) }; first = IntArray(n); for (i in 1 until n) first[i] = first[i - 1] + count[i - 1]
        bb.position(4 + n * 4)
        val id = IntArray(1); GLES20.glGenBuffers(1, id, 0); vbo = id[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, bb.remaining(), bb, GLES20.GL_STATIC_DRAW); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        val bg = ctx.assets.open("bg.jpg").use { BitmapFactory.decodeStream(it) }
        val pot = Bitmap.createScaledBitmap(bg, 2048, 1024, true); if (pot !== bg) bg.recycle()
        texBg = texture(pot, false); texBoard = texture(Art.board(), true); texGlow = texture(Art.glow(), false); texWhite = texture(Art.white(), false); texRing = texture(Art.ring(), false)
        GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClearStencil(0)
    }
    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { GLES20.glViewport(0, 0, width, height); vp = Cam.vp(width.toFloat() / maxOf(1, height)) }

    private fun useFlat() {
        GLES20.glUseProgram(prog); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0); GLES20.glDisableVertexAttribArray(1)
        GLES20.glEnableVertexAttribArray(0); GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND)
    }
    private fun useLit() {
        GLES20.glUseProgram(lit); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(0); GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 24, 0); GLES20.glVertexAttribPointer(1, 3, GLES20.GL_FLOAT, false, 24, 12)
        GLES20.glUniformMatrix4fv(lVP, 1, false, vp, 0); GLES20.glUniform3fv(lEye, 1, Cam.eye, 0)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
    }
    private fun tint(rgb: Int, a: Float) = GLES20.glUniform4f(uC, (rgb shr 16 and 255) / 255f * a, (rgb shr 8 and 255) / 255f * a, (rgb and 255) / 255f * a, a)
    private fun draw(tex: Int) {
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun flat(tex: Int, x: Float, z: Float, w: Float, h: Float, y: Float = 0.002f) { Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.scaleM(m, 0, w, 1f, h); draw(tex) }
    private fun mesh(i: Int, r: Float, g: Float, b: Float, spec: Float, rim: Float, dim: Float, a: Float) {
        GLES20.glUniformMatrix4fv(lM, 1, false, m, 0); GLES20.glUniform3f(lCol, r, g, b); GLES20.glUniform4f(lMat, spec, rim, dim, a)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, first[i], count[i])
    }
    private fun piece(s: Spr, mirror: Boolean) {
        val w = s.piece > 0; val t = abs(s.piece) - 1
        val yaw = if (t == 1) (if (w) -40f else 140f) else if (w) 0f else 180f
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, s.x, if (mirror) -s.y else s.y, s.z); Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); Matrix.scaleM(m, 0, Cam.U, if (mirror) -Cam.U else Cam.U, Cam.U)
        val dim = if (mirror) 0.8f else 1f
        if (s.a < 1f) GLES20.glEnable(GLES20.GL_BLEND)
        if (w) mesh(t, 0.95f, 0.86f, 0.70f, 0.7f, 0.35f, dim, s.a) else mesh(t, 0.075f, 0.07f, 0.085f, 1f, 0.75f, dim, s.a)
        if (s.a < 1f) GLES20.glDisable(GLES20.GL_BLEND)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap; val old = shown
        if (old !== s) {
            if (old != null && old.gameId == s.gameId && s.sans.size == old.sans.size + 1) { prev = old.board; animAt = now } else if (old == null || old.sans.size != s.sans.size || old.gameId != s.gameId) animAt = 0L
            shown = s
        }
        val t = if (animAt == 0L) 1f else ((now - animAt) / 420f).coerceIn(0f, 1f)
        val g = t * t * (3 - 2 * t)
        list.clear()
        val moving = t < 1f && s.to >= 0
        val rookTo = if (moving && abs(s.board[s.to]) == 6 && abs(s.to - s.from) == 2) (s.from + s.to) / 2 else -1
        val rookFrom = if (rookTo < 0) -1 else if (s.to > s.from) s.to + 1 else s.to - 2
        for (sq in 0..63) {
            val p = s.board[sq]
            if (moving && sq == s.to) {
                if (prev[sq] != 0) list += Spr(prev[sq], Cam.x(sq), 0f, Cam.z(sq), 1f - g)
                val fx = Cam.x(s.from); val fz = Cam.z(s.from)
                val hop = if (abs(p) == 2) 0.38f else 0.12f
                list += Spr(if (prev[s.from] != 0 && g < 0.85f) prev[s.from] else p, fx + (Cam.x(sq) - fx) * g, hop * sin(Math.PI * t).toFloat(), fz + (Cam.z(sq) - fz) * g, 1f)
            } else if (moving && sq == rookTo && p != 0) {
                val fx = Cam.x(rookFrom); list += Spr(p, fx + (Cam.x(sq) - fx) * g, 0f, Cam.z(sq), 1f)
            } else if (p != 0) list += Spr(p, Cam.x(sq), 0f, Cam.z(sq), 1f)
            else if (moving && prev[sq] != 0 && sq != s.from && sq != rookFrom) list += Spr(prev[sq], Cam.x(sq), 0f, Cam.z(sq), 1f - g)
        }
        list.sortBy { it.a }; list.reverse()

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glDisable(GLES20.GL_STENCIL_TEST); GLES20.glColorMask(true, true, true, true)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT or GLES20.GL_STENCIL_BUFFER_BIT)
        useFlat(); GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.92f, 0.92f, 0.92f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.75f); flat(texGlow, 0f, 0.1f, Cam.H * 3.1f, Cam.H * 3.1f, -0.16f)
        tint(0x19B6FF, 0.55f + 0.06f * sin(now / 900.0).toFloat()); flat(texGlow, 0f, 0.1f, Cam.H * 2.75f, Cam.H * 2.75f, -0.16f)
        // mark the playing surface in the stencil, then draw the mirrored pieces only there
        GLES20.glEnable(GLES20.GL_STENCIL_TEST); GLES20.glStencilFunc(GLES20.GL_ALWAYS, 1, 255); GLES20.glStencilOp(GLES20.GL_KEEP, GLES20.GL_KEEP, GLES20.GL_REPLACE)
        GLES20.glColorMask(false, false, false, false); tint(0xFFFFFF, 1f); flat(texBoard, 0f, 0f, Cam.HT * 2, Cam.HT * 2, 0f); GLES20.glColorMask(true, true, true, true)
        GLES20.glStencilFunc(GLES20.GL_EQUAL, 1, 255); GLES20.glStencilOp(GLES20.GL_KEEP, GLES20.GL_KEEP, GLES20.GL_KEEP)
        useLit(); for (sp in list) piece(sp, true)
        GLES20.glDisable(GLES20.GL_STENCIL_TEST); GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        useFlat(); tint(0xFFFFFF, 0.84f); flat(texBoard, 0f, 0f, Cam.HT * 2, Cam.HT * 2, 0f)
        if (s.phase != 0 && s.from >= 0) { tint(0xFFE24A, 0.4f); flat(texWhite, Cam.x(s.from), Cam.z(s.from), Cam.S, Cam.S); flat(texWhite, Cam.x(s.to), Cam.z(s.to), Cam.S, Cam.S) }
        if (s.phase == 1) {
            if (s.hintF >= 0) { tint(0xFF2E9A, 0.5f); flat(texWhite, Cam.x(s.hintF), Cam.z(s.hintF), Cam.S, Cam.S); flat(texWhite, Cam.x(s.hintT), Cam.z(s.hintT), Cam.S, Cam.S) }
            if (s.sel >= 0) { tint(0x35D6FF, 0.5f); flat(texWhite, Cam.x(s.sel), Cam.z(s.sel), Cam.S, Cam.S) }
            tint(0x3DFF8A, 0.85f); for (q in s.targets) flat(texGlow, Cam.x(q), Cam.z(q), Cam.S * 0.5f, Cam.S * 0.5f)
            if (s.cur >= 0) { tint(0x35D6FF, 0.8f + 0.2f * sin(now / 180.0).toFloat()); flat(texRing, Cam.x(s.cur), Cam.z(s.cur), Cam.S * 1.08f, Cam.S * 1.08f) }
        }
        if (s.check >= 0) { tint(0xFF2A2A, 0.6f + 0.25f * sin(now / 200.0).toFloat()); flat(texGlow, Cam.x(s.check), Cam.z(s.check), Cam.S * 1.7f, Cam.S * 1.7f) }
        tint(0, 0.55f); for (sp in list) flat(texGlow, sp.x + 0.02f, sp.z + 0.03f, 0.34f, 0.3f)
        useLit(); Matrix.setIdentityM(m, 0)
        mesh(6, 0.95f, 0.72f, 0.3f, 1f, 0.6f, 1f, 1f); mesh(7, 0.16f, 0.09f, 0.05f, 0.5f, 0.3f, 1f, 1f)
        for (sp in list) piece(sp, false)
    }
}

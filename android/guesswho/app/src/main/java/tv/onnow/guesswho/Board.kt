package tv.onnow.guesswho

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
import kotlin.math.cos
import kotlin.math.sin

/** Two stepped trays side by side; +z comes toward the viewer. Must match tools/gen_mesh.py. */
object Cam {
    const val FLOOR = -0.14f; const val TRX = 1.1f; const val COL = 0.31f; const val ROW = 0.36f; const val RISE = 0.13f; const val Z0 = 0.55f
    val eye = FloatArray(3)
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 1f, 20f)
        val t = Math.toRadians(40.0); val d = 5.2f; val ly = 0.2f; val lz = 0.1f
        eye[0] = 0f; eye[1] = d * sin(t).toFloat() + ly; eye[2] = d * cos(t).toFloat() + lz
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], 0f, ly, lz, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
}

object Art {
    val COLORS = intArrayOf(0xFF1F7BFF.toInt(), 0xFFE5282B.toInt())
    fun glow(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.WHITE, 0x99FFFFFF.toInt(), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawRect(0f, 0f, 128f, 128f, p); return b
    }
}

class Board(private val ctx: Context, private val hub: Hub) : GLSurfaceView.Renderer {
    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0
    private var lit = 0; private var lVP = 0; private var lM = 0; private var lCol = 0; private var lEye = 0; private var lMat = 0
    private var vbo = 0; private var first = IntArray(0); private var count = IntArray(0)
    private var texBg = 0; private var texFaces = 0; private var texGlow = 0
    private var vp = FloatArray(16); private val m = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f); private val uv = FloatArray(4)
    private val ang = Array(2) { FloatArray(Faces.N) }
    private var lastAt = 0L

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
        texBg = texture(pot, false); texGlow = texture(Art.glow(), false)
        texFaces = texture(ctx.assets.open("web/faces.jpg").use { BitmapFactory.decodeStream(it) }, true)
        GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glClearColor(0f, 0f, 0f, 1f)
    }
    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { GLES20.glViewport(0, 0, width, height); vp = Cam.vp(width.toFloat() / maxOf(1, height)) }

    private fun useFlat(depth: Boolean) {
        GLES20.glUseProgram(prog); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0); GLES20.glDisableVertexAttribArray(1)
        GLES20.glEnableVertexAttribArray(0); GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad)
        if (depth) { GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND) } else { GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND) }
    }
    private fun useLit() {
        GLES20.glUseProgram(lit); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(0); GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 24, 0); GLES20.glVertexAttribPointer(1, 3, GLES20.GL_FLOAT, false, 24, 12)
        GLES20.glUniformMatrix4fv(lVP, 1, false, vp, 0); GLES20.glUniform3fv(lEye, 1, Cam.eye, 0)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
    }
    private fun tint(rgb: Int, a: Float) = GLES20.glUniform4f(uC, (rgb shr 16 and 255) / 255f * a, (rgb shr 8 and 255) / 255f * a, (rgb and 255) / 255f * a, a)
    private fun flat(tex: Int, x: Float, z: Float, w: Float, h: Float) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, Cam.FLOOR + 0.002f, z); Matrix.scaleM(m, 0, w, 1f, h); Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun mesh(i: Int, rgb: Int, spec: Float, rim: Float, k: Float = 1f) {
        GLES20.glUniformMatrix4fv(lM, 1, false, m, 0); GLES20.glUniform3f(lCol, (rgb shr 16 and 255) / 255f * k, (rgb shr 8 and 255) / 255f * k, (rgb and 255) / 255f * k); GLES20.glUniform4f(lMat, spec, rim, 1f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, first[i], count[i])
    }
    private fun place(x: Float, y: Float, z: Float, deg: Float, sc: Float) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, deg, 1f, 0f, 0f); Matrix.scaleM(m, 0, sc, sc, sc)
    }
    /** The picture on the front of a card that was just placed. */
    private fun picture(cell: Int, x: Float, y: Float, z: Float, deg: Float, sc: Float, k: Float) {
        place(x, y, z, deg, sc); Matrix.translateM(m, 0, 0f, 0.17f, 0.019f); Matrix.rotateM(m, 0, 90f, 1f, 0f, 0f); Matrix.scaleM(m, 0, 0.235f, 1f, 0.282f)
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        uv[0] = (cell % 6 * 160 + 1) / 1024f; uv[1] = (cell / 6 * 192 + 1) / 1024f; uv[2] = 158f / 1024f; uv[3] = 190f / 1024f
        GLES20.glUniform4fv(uUv, 1, uv, 0); GLES20.glUniform4f(uC, k, k, k, 1f); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun cx(c: Int, i: Int) = (if (c == 0) -Cam.TRX else Cam.TRX) + (i % 6 - 2.5f) * Cam.COL
    private fun cy(i: Int) = (3 - i / 6) * Cam.RISE
    private fun cz(i: Int) = Cam.Z0 - (3 - i / 6) * Cam.ROW
    private fun deg(t: Float) = -(12f + 76f * t * t * (3f - 2f * t))

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap
        val dt = if (lastAt == 0L) 0f else minOf(100L, now - lastAt).toFloat(); lastAt = now
        for (c in 0..1) for (i in 0 until Faces.N) { val to = if (s.phase != 0 && s.down[c][i]) 1f else 0f; val a = ang[c][i]; ang[c][i] = if (a < to) minOf(to, a + dt / 380f) else maxOf(to, a - dt / 380f) }

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        useFlat(false); GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.8f, 0.8f, 0.8f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.8f); flat(texGlow, 0f, 0.1f, 6.6f, 3.6f)
        for (c in 0..1) {
            val hot = s.phase == 2 && s.turn == c
            tint(Art.COLORS[c] and 0xFFFFFF, if (hot) 0.75f + 0.12f * sin(now / 400.0).toFloat() else 0.3f); flat(texGlow, if (c == 0) -Cam.TRX else Cam.TRX, 0.1f, 3.3f, 3f)
        }
        useLit()
        for (c in 0..1) {
            val x = if (c == 0) -Cam.TRX else Cam.TRX
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, 0f, 0f); mesh(1, Art.COLORS[c] and 0xFFFFFF, 1f, 0.6f)
            for (i in 0 until Faces.N) { val t = ang[c][i]; place(cx(c, i), cy(i), cz(i), deg(t), 1f); mesh(0, 0xFFC61A, 0.8f, 0.4f, 1f - 0.6f * t) }
            place(x, Cam.FLOOR, 1.02f, -14f, 1.25f); mesh(0, 0xFFC61A, 0.9f, 0.5f)
        }
        useFlat(true); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texFaces)
        for (c in 0..1) {
            for (i in 0 until Faces.N) { val t = ang[c][i]; picture(i, cx(c, i), cy(i), cz(i), deg(t), 1f, 1f - 0.75f * t) }
            picture(if (s.phase == 3 && s.secret[c] in 0 until Faces.N) s.secret[c] else 24, if (c == 0) -Cam.TRX else Cam.TRX, Cam.FLOOR, 1.02f, -14f, 1.25f, 1f)
        }
    }
}

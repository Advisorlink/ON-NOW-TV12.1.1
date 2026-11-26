package tv.onnow.decodables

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

/** A big picture card standing on the table with the deck beside it; +z comes toward the viewer. */
object Cam {
    val eye = FloatArray(3)
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 1f, 20f)
        val t = Math.toRadians(13.0); val d = 4.0f; val ly = 0.66f
        eye[0] = 0f; eye[1] = d * sin(t).toFloat() + ly; eye[2] = d * cos(t).toFloat()
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], 0f, ly, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
}

object Art {
    val COLORS = intArrayOf(0xFF1F7BFF.toInt(), 0xFFE5282B.toInt())
    val TEAMS = listOf("Team Blue", "Team Red")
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
    private var texBg = 0; private var texAtlas = 0; private var texGlow = 0; private var texBack = 0
    private var vp = FloatArray(16); private val m = FloatArray(16); private val q = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f); private val uv = FloatArray(4)
    private var cardNo = -1; private var cardAt = 0L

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
    /** The back of the deck: the game logo on a dark neon card. */
    private fun back(): Bitmap {
        val b = Bitmap.createBitmap(256, 512, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.shader = LinearGradient(0f, 0f, 256f, 512f, intArrayOf(0xFF1B2CC0.toInt(), 0xFF0A0C36.toInt(), 0xFF7A1FD0.toInt()), null, Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 256f, 512f, p); p.shader = null
        val logo = ctx.assets.open("web/logo.png").use { BitmapFactory.decodeStream(it) }
        cv.drawBitmap(logo, null, RectF(12f, 256f - 116f * logo.height / logo.width, 244f, 256f + 116f * logo.height / logo.width), p); logo.recycle()
        return b
    }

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
        texBg = texture(pot, false); texGlow = texture(Art.glow(), false); texBack = texture(back(), true)
        texAtlas = texture(ctx.assets.open("atlas.jpg").use { BitmapFactory.decodeStream(it) }, true)
        GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glClearColor(0f, 0f, 0f, 1f)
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
    private fun floor(x: Float, z: Float, w: Float, h: Float) {
        Matrix.setIdentityM(q, 0); Matrix.translateM(q, 0, x, 0.002f, z); Matrix.scaleM(q, 0, w, 1f, h); Matrix.multiplyMM(mvp, 0, vp, 0, q, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texGlow); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun mesh(i: Int, rgb: Int, spec: Float, rim: Float) {
        GLES20.glUniformMatrix4fv(lM, 1, false, m, 0); GLES20.glUniform3f(lCol, (rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f); GLES20.glUniform4f(lMat, spec, rim, 1f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, first[i], count[i])
    }
    /** A picture standing on the front of whatever m is placed at. */
    private fun face(x: Float, y: Float, z: Float, w: Float, h: Float) {
        System.arraycopy(m, 0, q, 0, 16); Matrix.translateM(q, 0, x, y, z); Matrix.rotateM(q, 0, 90f, 1f, 0f, 0f); Matrix.scaleM(q, 0, w, 1f, h)
        Matrix.multiplyMM(mvp, 0, vp, 0, q, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun icon(n: Int, x: Float, size: Float) {
        uv[0] = (n % 10 * 204 + 2) / 2048f; uv[1] = (n / 10 * 204 + 2) / 2048f; uv[2] = 200f / 2048f; uv[3] = 200f / 2048f
        GLES20.glUniform4fv(uUv, 1, uv, 0); face(x, 0.7f, 0.036f, size, size)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap
        if (s.cardNo != cardNo) { cardNo = s.cardNo; cardAt = now }
        val t = ((now - cardAt) / 450f).coerceIn(0f, 1f); val ease = 1f - (1f - t) * (1f - t)
        val live = s.phase != 0
        val glowCol = if (s.phase == 3 && s.winner in 0..1) Art.COLORS[s.winner] and 0xFFFFFF else if (live && s.step == 1) (if (s.award in 0..1) Art.COLORS[s.award] and 0xFFFFFF else 0x8890A8) else 0x4A6CFF

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        useFlat(); GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.8f, 0.8f, 0.8f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.8f); floor(0f, 0.2f, 6.4f, 2.6f)
        tint(glowCol, 0.75f + 0.1f * sin(now / 500.0).toFloat()); floor(0.32f, 0.15f, 4.6f, 1.9f)
        tint(0xB04DFF, 0.5f); floor(-1.45f, 0.45f, 1.7f, 1.2f)

        useLit()
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, -1.45f, 0f, 0.45f); Matrix.rotateM(m, 0, 24f, 0f, 1f, 0f); Matrix.rotateM(m, 0, -9f, 1f, 0f, 0f)
        mesh(1, 0x2A1F7A, 1f, 0.7f)
        useFlat(); GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBack); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniform4f(uC, 1f, 1f, 1f, 1f); face(0f, 0.46f, 0.093f, 0.58f, 0.84f)

        if (live) {
            useLit()
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, 0.32f - 2.2f * (1f - ease), 0f, 0.3f * (1f - ease)); Matrix.rotateM(m, 0, -70f * (1f - ease), 0f, 1f, 0f); Matrix.rotateM(m, 0, -8f, 1f, 0f, 0f)
            mesh(0, 0x49B8FF, 1f, 0.8f)
            useFlat(); GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texAtlas); GLES20.glUniform4f(uC, 0.97f, 0.98f, 1f, 1f)
            uv[0] = 0.9f; uv[1] = 0.9f; uv[2] = 0.01f; uv[3] = 0.01f; GLES20.glUniform4fv(uUv, 1, uv, 0); face(0f, 0.7f, 0.033f, 2.16f, 1.26f)
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_DST_COLOR, GLES20.GL_ZERO); GLES20.glUniform4f(uC, 1f, 1f, 1f, 1f)
            icon(s.a, -0.62f, 0.92f); icon(80, 0f, 0.34f); icon(s.b, 0.62f, 0.92f)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        }
    }
}

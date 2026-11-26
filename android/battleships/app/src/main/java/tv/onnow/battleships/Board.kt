package tv.onnow.battleships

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

/** Two seas side by side, blue on the left; +z comes toward the viewer. Must match tools/gen_mesh.py. */
object Cam {
    const val FLOOR = -0.14f; const val TRX = 1.13f; const val CELL = 0.18f; const val EDGE = 0.8f
    val eye = FloatArray(3)
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 1f, 20f)
        val t = Math.toRadians(54.0); val d = 4.75f; val ly = 0f; val lz = -0.06f
        eye[0] = 0f; eye[1] = d * sin(t).toFloat() + ly; eye[2] = d * cos(t).toFloat() + lz
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], 0f, ly, lz, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
    fun bx(c: Int) = if (c == 0) -TRX else TRX
    fun wx(c: Int, col: Float) = bx(c) - EDGE + col * CELL
    fun wz(row: Float) = -EDGE + row * CELL
}

object Art {
    val COLORS = intArrayOf(0xFF1F7BFF.toInt(), 0xFFE5282B.toInt())
    fun glow(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.WHITE, 0x99FFFFFF.toInt(), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawRect(0f, 0f, 128f, 128f, p); return b
    }
    /** The sea: letters along the far edge, numbers down the left, a 10 x 10 grid filling the rest. */
    fun water(): Bitmap {
        val b = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        cv.drawColor(0xFF070B26.toInt())
        val m = 102.4f; val c = 92.16f
        p.shader = RadialGradient(m + 461f, m + 461f, 700f, intArrayOf(0xFF1466C8.toInt(), 0xFF0A3684.toInt(), 0xFF061C52.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(m, m, 1024f, 1024f, p); p.shader = null
        val rnd = java.util.Random(4); p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = 0x163CC8FF
        repeat(90) { val x = m + rnd.nextFloat() * 900f; val y = m + rnd.nextFloat() * 900f; val r = RectF(x, y, x + 40f + rnd.nextFloat() * 60f, y + 14f); cv.drawArc(r, 200f, 140f, false, p) }
        p.color = 0xFF46D2FF.toInt(); p.strokeWidth = 3f
        for (i in 0..10) { val q = minOf(1022f, m + i * c); cv.drawLine(q, m, q, 1024f, p); cv.drawLine(m, q, 1024f, q, p) }
        p.style = Paint.Style.FILL; p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textAlign = Paint.Align.CENTER; p.textSize = 56f; p.color = Color.WHITE
        val dy = -(p.descent() + p.ascent()) / 2
        for (i in 0..9) { cv.drawText(('A' + i).toString(), m + (i + 0.5f) * c, m / 2 + dy + 4f, p); cv.drawText("${i + 1}", m / 2 + 2f, m + (i + 0.5f) * c + dy, p) }
        return b
    }
}

class Board(private val ctx: Context, private val hub: Hub) : GLSurfaceView.Renderer {
    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0
    private var lit = 0; private var lVP = 0; private var lM = 0; private var lCol = 0; private var lEye = 0; private var lMat = 0
    private var vbo = 0; private var first = IntArray(0); private var count = IntArray(0)
    private var texBg = 0; private var texWater = 0; private var texGlow = 0
    private var vp = FloatArray(16); private val m = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f)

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
        texBg = texture(pot, false); texGlow = texture(Art.glow(), false); texWater = texture(Art.water(), true)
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
    private fun flat(tex: Int, x: Float, z: Float, w: Float, h: Float, y: Float = Cam.FLOOR + 0.002f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.scaleM(m, 0, w, 1f, h); Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun mesh(i: Int, rgb: Int, spec: Float, rim: Float) {
        GLES20.glUniformMatrix4fv(lM, 1, false, m, 0); GLES20.glUniform3f(lCol, (rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f); GLES20.glUniform4f(lMat, spec, rim, 1f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, first[i], count[i])
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap
        val age = if (s.lastBy >= 0 && s.phase >= 2) (System.currentTimeMillis() - s.lastAt).toFloat() else 99999f
        val target = 1 - s.lastBy

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        useFlat(); GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.7f, 0.7f, 0.7f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.8f); flat(texGlow, 0f, 0.05f, 6.8f, 3.9f)
        for (c in 0..1) {
            val hot = s.phase == 2 && s.turn == c
            tint(Art.COLORS[c] and 0xFFFFFF, if (hot) 0.8f + 0.12f * sin(now / 400.0).toFloat() else 0.35f); flat(texGlow, Cam.bx(c), 0.03f, 3.5f, 3.5f)
        }
        useLit()
        for (c in 0..1) { Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, Cam.bx(c), 0f, 0f); mesh(0, Art.COLORS[c] and 0xFFFFFF, 1f, 0.6f) }
        useFlat(); tint(0xFFFFFF, 1f)
        for (c in 0..1) flat(texWater, Cam.bx(c), 0f, 2f, 2f, 0.004f)
        if (age < 1600f && s.lastBy in 0..1) for (i in s.lastCells) {
            val x = Cam.wx(target, i % 10 + 0.5f); val z = Cam.wz(i / 10 + 0.5f); val t = age / 1600f
            if (s.lastKind == 1) { tint(0x46F0FF, 0.55f * (1f - t)); flat(texGlow, x, z, 0.34f, 0.34f, 0.006f) }
            else { val hit = s.shots[target][i] == 2; tint(if (hit) 0xFF5A1E else 0xBFE8FF, (if (hit) 0.95f else 0.6f) * (1f - t)); val k = 0.25f + (if (hit) 0.55f else 0.35f) * t; flat(texGlow, x, z, k, k, 0.006f) }
        }
        useLit()
        for (c in 0..1) {
            for (sh in s.ships[c]) {
                Matrix.setIdentityM(m, 0)
                if (sh.v) { Matrix.translateM(m, 0, Cam.wx(c, sh.x + 0.5f), 0.005f, Cam.wz(sh.y + sh.len / 2f)); Matrix.rotateM(m, 0, -90f, 0f, 1f, 0f) }
                else Matrix.translateM(m, 0, Cam.wx(c, sh.x + sh.len / 2f), 0.005f, Cam.wz(sh.y + 0.5f))
                mesh(sh.len, if (sh.sunk) 0x4A4F5C else 0xA9B4C6, 0.8f, 0.4f)
            }
            for (i in 0..99) {
                val v = s.shots[c][i]; if (v == 0) continue
                var y = 0.005f; if (c == target && age < 350f && s.lastKind != 1 && i in s.lastCells) { val t = 1f - age / 350f; y += 0.9f * t * t }
                val on = v == 2 && s.ships[c].any { sh -> if (sh.v) i % 10 == sh.x && i / 10 in sh.y until sh.y + sh.len else i / 10 == sh.y && i % 10 in sh.x until sh.x + sh.len }
                Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, Cam.wx(c, i % 10 + 0.5f), y + (if (on) 0.05f else 0f), Cam.wz(i / 10 + 0.5f)); Matrix.scaleM(m, 0, 1.25f, 1.25f, 1.25f)
                mesh(1, if (v == 2) 0xFF2A22 else 0xF2F6FF, 1f, 0.5f)
            }
        }
    }
}

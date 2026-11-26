package tv.onnow.snakes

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

/** The board is the square of half-size HT on y = TOP; +z comes toward the viewer. */
object Cam {
    const val H = 1.2f; const val HT = 1.17f; const val CELL = 2f * HT / 10f; const val TOP = 0.06f; const val FLOOR = -0.14f
    const val DX = 1.85f; const val DZ = 0.35f; const val DS = 0.3f // the die
    val eye = FloatArray(3)
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 0.1f, 50f)
        val t = Math.toRadians(44.0); val d = 4.9f; val ly = 0.05f; val lz = 0.02f
        eye[0] = 0f; eye[1] = d * sin(t).toFloat() + ly; eye[2] = d * cos(t).toFloat() + lz
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], 0f, ly, lz, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
    fun wx(cx: Float) = -HT + cx * CELL
    fun wz(cy: Float) = HT - cy * CELL
}

object Art {
    val COLORS = intArrayOf(0xFF1F9BFF.toInt(), 0xFFE5282B.toInt(), 0xFF2FB344.toInt(), 0xFFFFCC12.toInt())
    val TILES = intArrayOf(0xE8323C, 0xF58A1F, 0x2FAE4A, 0x1E86E8, 0x8A3FD6, 0xE12E9A)
    val SNAKES = intArrayOf(0xFF5A2A, 0x58D62A, 0xB04DFF, 0x22C8F0, 0xFFD21E)
    private fun shade(c: Int, k: Float) = Color.rgb((Color.red(c) * k).toInt().coerceIn(0, 255), (Color.green(c) * k).toInt().coerceIn(0, 255), (Color.blue(c) * k).toInt().coerceIn(0, 255))
    private fun light(c: Int, a: Int) = Color.rgb(minOf(255, Color.red(c) + a), minOf(255, Color.green(c) + a), minOf(255, Color.blue(c) + a))

    /** A glossy playing piece standing on (cx, base), h tall. Used for the flat player pills. */
    fun pawn(cv: Canvas, p: Paint, cx: Float, base: Float, h: Float, color: Int) {
        val w = h * 0.56f
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(cx - w / 2, 0f, cx + w / 2, 0f, intArrayOf(shade(color, 0.55f), light(color, 70), color, shade(color, 0.5f)), floatArrayOf(0f, 0.32f, 0.6f, 1f), Shader.TileMode.CLAMP)
        cv.drawOval(RectF(cx - w / 2, base - h * 0.2f, cx + w / 2, base), p)
        val body = Path(); body.moveTo(cx - w * 0.42f, base - h * 0.1f); body.quadTo(cx - w * 0.12f, base - h * 0.34f, cx - w * 0.15f, base - h * 0.62f)
        body.lineTo(cx + w * 0.15f, base - h * 0.62f); body.quadTo(cx + w * 0.12f, base - h * 0.34f, cx + w * 0.42f, base - h * 0.1f); body.close(); cv.drawPath(body, p)
        val r = h * 0.2f; val cy = base - h * 0.8f
        p.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.5f, intArrayOf(light(color, 110), color, shade(color, 0.5f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r, p); p.shader = null
    }
    /** The hundred square numbers, laid out exactly over the tiles. */
    fun numbers(): Bitmap {
        val b = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textAlign = Paint.Align.CENTER
        for (n in 1..100) {
            val c = Track.cell(n); val x = c[0] * 102.4f; p.textSize = if (n == 100) 40f else 48f; val y = (10f - c[1]) * 102.4f - (p.descent() + p.ascent()) / 2
            p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.strokeJoin = Paint.Join.ROUND; p.color = 0xB0000000.toInt(); cv.drawText("$n", x, y + 2f, p)
            p.style = Paint.Style.FILL; p.color = Color.WHITE; cv.drawText("$n", x, y, p)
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
    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0
    private var lit = 0; private var lVP = 0; private var lM = 0; private var lCol = 0; private var lEye = 0; private var lMat = 0
    private var vbo = 0; private var first = IntArray(0); private var count = IntArray(0)
    private var texBg = 0; private var texNum = 0; private var texGlow = 0
    private var vp = FloatArray(16); private val m = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f)
    private val disp = FloatArray(4) { -1f }; private val sl = FloatArray(4) { 1f }; private val lv = IntArray(4) { -1 }; private val lp = IntArray(4) { -1 }
    private val xs = FloatArray(4); private val zs = FloatArray(4); private val ys = FloatArray(4); private val base = FloatArray(4)
    private var lastAt = 0L; private var rolls = 0; private var rollAt = 0L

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
        texBg = texture(pot, false); texNum = texture(Art.numbers(), true); texGlow = texture(Art.glow(), false)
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

    /** Walks each piece square by square to where the dice put it, then along the ladder or snake. */
    private fun animate(s: Snap, now: Long, dt: Float) {
        for (c in 0..3) {
            val p = s.pos[c]; val v = s.via[c]
            if (p < 0) { disp[c] = -1f; lv[c] = -1; lp[c] = -1; continue }
            if (disp[c] < 0f || p == 0) { disp[c] = p.toFloat(); lv[c] = v; lp[c] = p; sl[c] = 1f }
            else if (v != lv[c] || p != lp[c]) { lv[c] = v; lp[c] = p; sl[c] = 0f; if (disp[c] > v) disp[c] = v.toFloat() }
            if (sl[c] < 1f && (c != s.turn || now - rollAt > 600)) {
                if (disp[c] < lv[c]) disp[c] = minOf(lv[c].toFloat(), disp[c] + dt * 0.0045f)
                else { sl[c] = if (lp[c] == lv[c]) 1f else minOf(1f, sl[c] + dt / 1100f); if (sl[c] >= 1f) disp[c] = lp[c].toFloat() }
            }
            val f = disp[c]; val qx: Float; val qy: Float; var hop = 0f
            if (sl[c] > 0f && sl[c] < 1f) {
                val t = sl[c] * sl[c] * (3f - 2f * sl[c]); val q = Track.slide(lv[c], lp[c], t); qx = q[0]; qy = q[1]; base[c] = Cam.TOP; hop = 0.11f * sin(Math.PI * t).toFloat()
            } else {
                val i = f.toInt(); val t = f - i
                val ax: Float; val ay: Float
                if (i < 1) { ax = -1.35f; ay = 2.2f + c * 0.65f } else { val a = Track.cell(i); ax = a[0]; ay = a[1] }
                val b = Track.cell(minOf(100, i + 1))
                qx = ax + (b[0] - ax) * t; qy = ay + (b[1] - ay) * t; hop = 0.08f * sin(Math.PI * t).toFloat()
                base[c] = if (i < 1) Cam.FLOOR + (Cam.TOP - Cam.FLOOR) * t else Cam.TOP
            }
            val k = minOf(1f, f) * 0.05f
            xs[c] = Cam.wx(qx) + (if (c % 2 == 0) -k else k); zs[c] = Cam.wz(qy) + (if (c < 2) -k else k); ys[c] = base[c] + hop
        }
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap
        val dt = if (lastAt == 0L) 0f else minOf(100L, now - lastAt).toFloat(); lastAt = now
        if (s.rolls != rolls) { rolls = s.rolls; rollAt = now }
        animate(s, now, dt)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        useFlat(); GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.95f, 0.95f, 0.95f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.75f); flat(texGlow, 0f, 0.12f, Cam.H * 3.5f, Cam.H * 3.5f)
        val glowCol = if (s.turn in 0..3) Art.COLORS[s.turn] and 0xFFFFFF else 0xFF2E9A
        tint(glowCol, 0.5f + 0.08f * sin(now / 700.0).toFloat()); flat(texGlow, 0f, 0.1f, Cam.H * 3.05f, Cam.H * 3.05f)
        useLit(); Matrix.setIdentityM(m, 0)
        mesh(3, 0xD9A23A, 1f, 0.7f); mesh(4, 0x120A1E, 0.5f, 0.2f)
        for (i in 0..5) mesh(5 + i, Art.TILES[i], 0.7f, 0.3f)
        useFlat(); tint(0xFFFFFF, 1f); flat(texNum, 0f, 0f, 2f * Cam.HT, 2f * Cam.HT, Cam.TOP + 0.001f)
        if (s.phase == 2 && s.step == 0 && s.turn in 0..3 && disp[s.turn] >= 0f) { tint(0xFFFFFF, 0.6f + 0.3f * sin(now / 160.0).toFloat()); flat(texGlow, xs[s.turn], zs[s.turn], 0.34f, 0.34f, base[s.turn] + 0.003f) }
        tint(0, 0.5f); for (c in 0..3) if (disp[c] >= 0f) flat(texGlow, xs[c] + 0.012f, zs[c] + 0.016f, 0.2f, 0.18f, base[c] + 0.003f)
        if (s.phase == 2) { tint(glowCol, 0.75f); flat(texGlow, Cam.DX, Cam.DZ, 1f, 1f); tint(0, 0.55f); flat(texGlow, Cam.DX + 0.03f, Cam.DZ + 0.04f, 0.6f, 0.55f) }
        useLit(); Matrix.setIdentityM(m, 0)
        mesh(11, 0xF2A63A, 0.8f, 0.4f)
        for (i in 0..4) mesh(12 + i, Art.SNAKES[i], 1f, 0.5f)
        mesh(17, 0xFFFFFF, 0.8f, 0.2f); mesh(18, 0x101014, 0.6f, 0.1f); mesh(19, 0xE0203A, 0.4f, 0.1f)
        for (c in 0..3) {
            if (disp[c] < 0f) continue
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, xs[c], ys[c], zs[c]); Matrix.scaleM(m, 0, 0.066f, 0.066f, 0.066f)
            mesh(0, Art.COLORS[c] and 0xFFFFFF, 0.9f, 0.5f)
        }
        if (s.phase == 2 && s.die in 1..6) {
            val t = ((now - rollAt) / 650f).coerceIn(0f, 1f); val spin = (1f - t) * (1f - t)
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, Cam.DX, Cam.FLOOR + Cam.DS / 2 + 0.5f * sin(Math.PI * t).toFloat() * (1f - t), Cam.DZ)
            Matrix.rotateM(m, 0, 25f + spin * 900f, 0f, 1f, 0f); Matrix.rotateM(m, 0, spin * 1300f, 1f, 0f, 0.4f)
            when (s.die) { 6 -> Matrix.rotateM(m, 0, 180f, 1f, 0f, 0f); 2 -> Matrix.rotateM(m, 0, 90f, 0f, 0f, 1f); 5 -> Matrix.rotateM(m, 0, -90f, 0f, 0f, 1f); 3 -> Matrix.rotateM(m, 0, -90f, 1f, 0f, 0f); 4 -> Matrix.rotateM(m, 0, 90f, 1f, 0f, 0f) }
            Matrix.scaleM(m, 0, Cam.DS, Cam.DS, Cam.DS)
            mesh(1, 0xF6F4EE, 0.8f, 0.3f); mesh(2, 0x141418, 0.4f, 0.1f)
        }
    }
}

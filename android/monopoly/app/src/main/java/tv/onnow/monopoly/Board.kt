package tv.onnow.monopoly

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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** The board is the square of half-size HB on y = TOP; +z comes toward the viewer. Board units: 12.8 across, a street is 1 wide and 1.6 deep. */
object Cam {
    const val HB = 1.2f; const val U = 12.8f; const val UN = 2f * HB / U; const val TOP = 0.016f
    val eye = FloatArray(3)
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 0.1f, 50f)
        val t = Math.toRadians(50.0); val d = 4.75f; val ly = 0.05f; val lz = 0.06f
        eye[0] = 0f; eye[1] = d * sin(t).toFloat() + ly; eye[2] = d * cos(t).toFloat() + lz
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], 0f, ly, lz, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
    /** World x/z of a point in space i: lx runs along the board edge, ly points off the board. */
    fun spot(i: Int, lx: Float, ly: Float, o: FloatArray) {
        val side = i / 10 % 4; val k = i % 10; val off = if (k == 0) 1.1f else 1.4f + k
        val cx = when (side) { 0 -> U - off; 1 -> 1.1f; 2 -> off; else -> U - 1.1f }
        val cy = when (side) { 0 -> U - 1.1f; 1 -> U - off; 2 -> 1.1f; else -> off }
        val rx = when (side) { 0 -> lx; 1 -> -ly; 2 -> -lx; else -> ly }
        val ry = when (side) { 0 -> ly; 1 -> lx; 2 -> -ly; else -> -lx }
        o[0] = ((cx + rx) / U - 0.5f) * 2f * HB; o[1] = ((cy + ry) / U - 0.5f) * 2f * HB
    }
    /** Where a token rests inside space i. */
    fun rest(i: Int, jailed: Boolean, o: FloatArray) {
        if (i == 10) { if (jailed) spot(i, -0.24f, -0.24f, o) else spot(i, 0.55f, 0.55f, o) } else if (i % 10 == 0) spot(i, 0f, 0f, o) else spot(i, 0f, 0.26f, o)
    }
}

object Art {
    fun glow(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.WHITE, 0x99FFFFFF.toInt(), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawRect(0f, 0f, 128f, 128f, p); return b
    }
    private val path = Path()
    /** Flat silhouette of a token, size wide, centred on cx/cy. */
    fun icon(cv: Canvas, p: Paint, token: Int, cx: Float, cy: Float, size: Float, color: Int) {
        val v = Rules.ICON[token.coerceIn(0, 5)]; val s = size / 2.9f; path.rewind()
        for (i in 0 until v.size / 2) { val x = cx + v[i * 2] * s; val y = cy + (0.92f - v[i * 2 + 1]) * s; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        path.close(); p.shader = null; p.style = Paint.Style.FILL; p.color = color; cv.drawPath(path, p)
    }
}

class Board(private val ctx: Context, private val hub: Hub) : GLSurfaceView.Renderer {
    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0
    private var lit = 0; private var lVP = 0; private var lM = 0; private var lCol = 0; private var lEye = 0; private var lMat = 0
    private var vbo = 0; private var first = IntArray(0); private var count = IntArray(0)
    private var texBg = 0; private var texBoard = 0; private var texGlow = 0; private val texDeck = IntArray(2)
    private var vp = FloatArray(16); private val m = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f)
    private val f = FloatArray(6); private val xs = FloatArray(6); private val zs = FloatArray(6); private val live = BooleanArray(6); private val o = FloatArray(2); private val o2 = FloatArray(2)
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
    private fun image(name: String, w: Int, h: Int): Bitmap {
        val b = ctx.assets.open(name).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })!! }
        val s = Bitmap.createScaledBitmap(b, w, h, true); if (s !== b) b.recycle(); return s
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
        texBg = texture(image("bg.jpg", 2048, 1024), false); texBoard = texture(image("board.jpg", 2048, 2048), true); texGlow = texture(Art.glow(), false)
        for (k in 0..1) texDeck[k] = texture(image("deck$k.jpg", 512, 256), true)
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
    private fun flat(tex: Int, x: Float, z: Float, w: Float, h: Float, y: Float = Cam.TOP + 0.002f, yaw: Float = 0f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); if (yaw != 0f) Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); Matrix.scaleM(m, 0, w, 1f, h); Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun mesh(i: Int, rgb: Int, spec: Float, rim: Float) {
        GLES20.glUniformMatrix4fv(lM, 1, false, m, 0); GLES20.glUniform3f(lCol, (rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f); GLES20.glUniform4f(lMat, spec, rim, 1f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, first[i], count[i])
    }
    private fun put(i: Int, rgb: Int, x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float, yaw: Float = 0f, spec: Float = 0.6f, rim: Float = 0.25f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); if (yaw != 0f) Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); Matrix.scaleM(m, 0, sx, sy, sz); mesh(i, rgb, spec, rim)
    }
    private fun die(v: Int, x: Float, z: Float, t: Float, turn: Float) {
        val spin = (1f - t) * (1f - t); val ds = 0.17f
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, Cam.TOP + ds / 2 + 0.55f * sin(PI * t).toFloat() * (1f - t), z)
        Matrix.rotateM(m, 0, turn + spin * 900f, 0f, 1f, 0f); Matrix.rotateM(m, 0, spin * 1300f, 1f, 0f, 0.4f)
        when (v) { 6 -> Matrix.rotateM(m, 0, 180f, 1f, 0f, 0f); 2 -> Matrix.rotateM(m, 0, 90f, 0f, 0f, 1f); 5 -> Matrix.rotateM(m, 0, -90f, 0f, 0f, 1f); 3 -> Matrix.rotateM(m, 0, -90f, 1f, 0f, 0f); 4 -> Matrix.rotateM(m, 0, 90f, 1f, 0f, 0f) }
        Matrix.scaleM(m, 0, ds, ds, ds); mesh(6, 0xF6F4EE, 0.8f, 0.3f); mesh(7, 0x141418, 0.4f, 0.1f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap; val game = s.phase != 0; val n = if (game) minOf(6, s.seats.size) else 0
        val dt = if (lastAt == 0L) 0f else minOf(100L, now - lastAt).toFloat(); lastAt = now
        for (i in 0 until 6) {
            if (i >= n) { live[i] = false; continue }
            val v = s.seats[i]; val want = v.pos.toFloat()
            if (!live[i] || !v.walk) f[i] = want else { val fd = ((want - f[i]) % 40f + 40f) % 40f; f[i] = if (fd < 0.002f) want else (f[i] + minOf(fd, maxOf(1f / 250f, fd / 2800f) * dt)) % 40f }
            val a = f[i].toInt() % 40; val t = f[i] - f[i].toInt()
            Cam.rest(a, v.jail && v.pos == 10, o); Cam.rest((a + 1) % 40, v.jail && v.pos == 10, o2)
            var tx = o[0] + (o2[0] - o[0]) * t; var tz = o[1] + (o2[1] - o[1]) * t
            val same = (0 until n).filter { s.seats[it].pos == v.pos && !s.seats[it].out }
            if (same.size > 1) { val ang = 2 * PI * same.indexOf(i) / same.size + 0.6; val r = if (v.pos == 10) 0.02f else 0.058f; tx += r * cos(ang).toFloat(); tz += r * sin(ang).toFloat() }
            val k = if (live[i]) minOf(1f, dt * 0.012f) else 1f
            xs[i] += (tx - xs[i]) * k; zs[i] += (tz - zs[i]) * k; live[i] = true
        }
        if (s.rolls != rolls) { rolls = s.rolls; rollAt = now }
        val hot = if (s.turn in 0 until n) Rules.COLORS[s.seats[s.turn].token.coerceIn(0, 5)] else 0xFF2E9A

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        useFlat(); GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.9f, 0.9f, 0.9f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.75f); flat(texGlow, 0f, 0.12f, Cam.HB * 3.6f, Cam.HB * 3.6f, -0.16f)
        tint(hot, 0.5f + 0.08f * sin(now / 700.0).toFloat()); flat(texGlow, 0f, 0.1f, Cam.HB * 3.15f, Cam.HB * 3.15f, -0.16f)
        useLit(); Matrix.setIdentityM(m, 0); mesh(8, 0x0B4A36, 1f, 0.7f); mesh(9, 0x101012, 0.5f, 0.2f)
        useFlat(); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glUniform4f(uC, 1f, 1f, 1f, 1f); flat(texBoard, 0f, 0f, 2 * Cam.HB, 2 * Cam.HB, Cam.TOP); GLES20.glEnable(GLES20.GL_BLEND)
        if (s.focus in 0..39 && s.phase == 2) { Cam.spot(s.focus, 0f, 0f, o); tint(hot, 0.45f + 0.25f * sin(now / 220.0).toFloat()); flat(texGlow, o[0], o[1], 0.62f, 0.62f) }
        tint(0, 0.5f)
        for (i in 0 until n) if (!s.seats[i].out) flat(texGlow, xs[i] + 0.012f, zs[i] + 0.018f, 0.26f, 0.23f)
        if (game) { flat(texGlow, -0.13f, 0.03f, 0.36f, 0.32f); flat(texGlow, 0.19f, 0.13f, 0.36f, 0.32f) }
        if (s.turn in 0 until n && s.phase == 2) { tint(hot, 0.7f + 0.3f * sin(now / 200.0).toFloat()); flat(texGlow, xs[s.turn], zs[s.turn], 0.42f, 0.42f) }
        useLit()
        val un = Cam.UN
        for (q in 0..39) {
            val sp = Rules.B[q]; val wide = q / 10 % 2 == 0; val yaw = -90f * (q / 10)
            if (sp.kind == Rules.STREET) { Cam.spot(q, 0f, -0.62f, o); put(10, Rules.GROUP_COL[sp.group], o[0], Cam.TOP, o[1], (if (wide) 0.97f else 0.35f) * un, 0.012f, (if (wide) 0.35f else 0.97f) * un) }
            val own = s.owner[q]
            if (game && own in 0 until s.seats.size) { Cam.spot(q, 0f, 0.95f, o); put(10, if (s.mort[q]) 0x3A3A44 else Rules.COLORS[s.seats[own].token.coerceIn(0, 5)], o[0], Cam.TOP, o[1], (if (wide) 0.7f else 0.16f) * un, 0.024f, (if (wide) 0.16f else 0.7f) * un, 0f, 0.9f, 0.4f) }
            val h = if (game) s.houses[q] else 0
            if (h == 5) { Cam.spot(q, 0f, -0.62f, o); put(12, 0xFF2A36, o[0], Cam.TOP + 0.012f, o[1], 0.036f, 0.036f, 0.036f, yaw, 0.9f, 0.4f) }
            else for (j in 0 until h) { Cam.spot(q, -0.36f + 0.24f * j, -0.62f, o); put(11, 0x2FD25A, o[0], Cam.TOP + 0.012f, o[1], 0.0375f, 0.0375f, 0.0375f, yaw, 0.9f, 0.4f) }
        }
        for (k in 0..1) { val c = (if (k == 0) -0.504f else 0.504f); put(13, 0xF2EEE0, c, Cam.TOP, c, 0.47f, 0.045f, 0.47f, 45f) }
        useFlat(); GLES20.glUniform4f(uC, 1f, 1f, 1f, 1f)
        for (k in 0..1) { val c = (if (k == 0) -0.504f else 0.504f); flat(texDeck[k], c, c, 0.455f, 0.305f, Cam.TOP + 0.046f, 45f) }
        useLit()
        for (i in 0 until n) {
            val v = s.seats[i]; if (v.out) continue
            val fr = f[i] - f[i].toInt(); val hop = if (f[i] != v.pos.toFloat()) 0.07f * abs(sin(fr * PI)).toFloat() else 0f
            put(v.token.coerceIn(0, 5), Rules.COLORS[v.token.coerceIn(0, 5)], xs[i], Cam.TOP + hop, zs[i], 0.085f, 0.085f, 0.085f, 180f - 90f * (f[i].toInt() % 40 / 10), 1f, 0.5f)
        }
        if (game) { val t = ((now - rollAt) / 700f).coerceIn(0f, 1f); die(s.d1, -0.15f, 0f, t, 25f); die(s.d2, 0.17f, 0.1f, minOf(1f, t * 1.15f), -20f) }
    }
}

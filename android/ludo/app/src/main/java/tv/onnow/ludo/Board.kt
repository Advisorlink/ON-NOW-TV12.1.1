package tv.onnow.ludo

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

/** The board is the square of half-size H on y = 0; +z comes toward the viewer. */
object Cam {
    const val H = 1.2f; const val HT = 1.17f; const val CELL = 2f * HT / 15f
    const val DX = 1.72f; const val DZ = 0.35f; const val DS = 0.3f // the die
    val eye = FloatArray(3)
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 0.1f, 50f)
        val t = Math.toRadians(52.0); val d = 4.75f; val ly = 0f; val lz = -0.02f
        eye[0] = 0f; eye[1] = d * sin(t).toFloat() + ly; eye[2] = d * cos(t).toFloat() + lz
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], 0f, ly, lz, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
    fun wx(cx: Float) = -HT + cx * CELL
    /** World x and z of all sixteen pieces; pieces sharing a square are nudged apart. */
    fun layout(prog: FloatArray, xs: FloatArray, zs: FloatArray) {
        for (k in 0..15) { if (prog[k] < -1.5f) continue; val c = Track.at(k / 4, k % 4, prog[k]); xs[k] = wx(c[0]); zs[k] = wx(c[1]) }
        for (k in 0..15) {
            if (prog[k] < 0f) continue
            var n = 0; for (j in 0..15) if (j != k && prog[j] >= 0f && abs(xs[j] - xs[k]) < 0.05f && abs(zs[j] - zs[k]) < 0.05f) n++
            if (n > 0) { val a = k * 0.9f; xs[k] += 0.042f * cos(a); zs[k] += 0.042f * sin(a) }
        }
    }
}

object Art {
    val COLORS = intArrayOf(0xFFE5282B.toInt(), 0xFF1F7BEA.toInt(), 0xFFFFCC12.toInt(), 0xFF2FB344.toInt())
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
    private fun star(cv: Canvas, p: Paint, cx: Float, cy: Float, r: Float) {
        val s = Path()
        for (i in 0 until 10) { val a = -Math.PI / 2 + i * Math.PI / 5; val q = if (i % 2 == 0) r else r * 0.45f; val x = cx + q * cos(a).toFloat(); val y = cy + q * sin(a).toFloat(); if (i == 0) s.moveTo(x, y) else s.lineTo(x, y) }
        s.close(); cv.drawPath(s, p)
    }
    /** The whole printed board, drawn in cell units and scaled to a 1024 texture. */
    fun board(): Bitmap {
        val b = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); cv.scale(1024f / 15f, 1024f / 15f)
        p.color = 0xFF1A0C10.toInt(); cv.drawRect(0f, 0f, 15f, 15f, p)
        fun tile(c: FloatArray, fill: Int) {
            val l = c[0] - 0.5f; val t = c[1] - 0.5f
            p.shader = LinearGradient(l, t, l + 1f, t + 1f, light(fill, 30), shade(fill, 0.86f), Shader.TileMode.CLAMP); cv.drawRoundRect(RectF(l + 0.04f, t + 0.04f, l + 0.96f, t + 0.96f), 0.12f, 0.12f, p); p.shader = null
        }
        for (i in 0 until 52) tile(Track.track(i), if (i % 13 == 0) COLORS[i / 13] else 0xFFF2F2F6.toInt())
        for (c in 0..3) for (k in 51..55) tile(Track.cell(c, k), COLORS[c])
        for (c in 0..3) {
            val s = Track.track(c * 13 + 8); p.color = COLORS[c]; star(cv, p, s[0], s[1], 0.36f)
            val st = Track.track(c * 13); p.color = 0xCCFFFFFF.toInt(); star(cv, p, st[0], st[1], 0.3f)
            val yx = if (c == 1 || c == 2) 9f else 0f; val yy = if (c >= 2) 9f else 0f
            p.shader = LinearGradient(yx, yy, yx + 6f, yy + 6f, light(COLORS[c], 25), shade(COLORS[c], 0.72f), Shader.TileMode.CLAMP); cv.drawRoundRect(RectF(yx + 0.08f, yy + 0.08f, yx + 5.92f, yy + 5.92f), 0.6f, 0.6f, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 0.09f; p.color = 0x99FFFFFF.toInt(); cv.drawRoundRect(RectF(yx + 1f, yy + 1f, yx + 5f, yy + 5f), 1f, 1f, p); p.style = Paint.Style.FILL
            p.color = (shade(COLORS[c], 0.6f) and 0xFFFFFF) or 0x88000000.toInt(); cv.drawRoundRect(RectF(yx + 1.05f, yy + 1.05f, yx + 4.95f, yy + 4.95f), 0.95f, 0.95f, p)
            for (k in 0..3) { val y = Track.yard(c, k); p.color = 0x55FFFFFF; cv.drawCircle(y[0], y[1], 0.56f, p); p.color = shade(COLORS[c], 0.75f); cv.drawCircle(y[0], y[1], 0.46f, p) }
            val tri = Path(); val a = Track.cell(c, 55)
            val dx = Math.signum(7.5f - a[0]); val dy = Math.signum(7.5f - a[1])
            if (dx != 0f) { tri.moveTo(7.5f - dx * 1.5f, 6f); tri.lineTo(7.5f - dx * 1.5f, 9f) } else { tri.moveTo(6f, 7.5f - dy * 1.5f); tri.lineTo(9f, 7.5f - dy * 1.5f) }
            tri.lineTo(7.5f, 7.5f); tri.close(); p.color = COLORS[c]; cv.drawPath(tri, p)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 0.07f; p.color = 0xFFFFFFFF.toInt(); cv.drawRect(6f, 6f, 9f, 9f, p)
        p.strokeWidth = 0.14f; p.color = 0xFFFFD27A.toInt(); cv.drawRect(0.07f, 0.07f, 14.93f, 14.93f, p); p.style = Paint.Style.FILL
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
    private var texBg = 0; private var texBoard = 0; private var texGlow = 0
    private var vp = FloatArray(16); private val m = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f)
    private val disp = FloatArray(16) { -2f }; private val xs = FloatArray(16); private val zs = FloatArray(16); private var lastAt = 0L
    private var rolls = 0; private var rollAt = 0L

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
        texBg = texture(pot, false); texBoard = texture(Art.board(), true); texGlow = texture(Art.glow(), false)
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
    private fun flat(tex: Int, x: Float, z: Float, w: Float, h: Float, y: Float = 0.002f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.scaleM(m, 0, w, 1f, h); Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun mesh(i: Int, rgb: Int, spec: Float, rim: Float) {
        GLES20.glUniformMatrix4fv(lM, 1, false, m, 0); GLES20.glUniform3f(lCol, (rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f); GLES20.glUniform4f(lMat, spec, rim, 1f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, first[i], count[i])
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap
        val dt = if (lastAt == 0L) 0f else minOf(100L, now - lastAt).toFloat(); lastAt = now
        for (k in 0..15) {
            val want = s.prog[k].toFloat()
            disp[k] = if (want < -1.5f || disp[k] < -1.5f) want else if (want < disp[k]) maxOf(want, disp[k] - dt * 0.05f) else minOf(want, disp[k] + dt * 0.0072f)
        }
        Cam.layout(disp, xs, zs)
        if (s.rolls != rolls) { rolls = s.rolls; rollAt = now }

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        useFlat(); GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.95f, 0.95f, 0.95f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.75f); flat(texGlow, 0f, 0.1f, Cam.H * 3.1f, Cam.H * 3.1f, -0.16f)
        val glowCol = if (s.turn in 0..3) Art.COLORS[s.turn] and 0xFFFFFF else 0xFF2E9A
        tint(glowCol, 0.5f + 0.08f * sin(now / 700.0).toFloat()); flat(texGlow, 0f, 0.1f, Cam.H * 2.75f, Cam.H * 2.75f, -0.16f)
        tint(0xFFFFFF, 1f); flat(texBoard, 0f, 0f, Cam.HT * 2, Cam.HT * 2, 0f)
        if (s.phase == 2 && s.turn in 0..3) for (i in s.moves) { val k = s.turn * 4 + i; tint(0xFFFFFF, 0.7f + 0.3f * sin(now / 160.0).toFloat()); flat(texGlow, xs[k], zs[k], 0.36f, 0.36f) }
        tint(0, 0.5f); for (k in 0..15) if (disp[k] > -1.5f) flat(texGlow, xs[k] + 0.012f, zs[k] + 0.016f, 0.22f, 0.2f)
        if (s.phase == 1 || s.phase == 2) { tint(glowCol, 0.75f); flat(texGlow, Cam.DX, Cam.DZ, 1f, 1f); tint(0, 0.55f); flat(texGlow, Cam.DX + 0.03f, Cam.DZ + 0.04f, 0.6f, 0.55f) }
        useLit(); Matrix.setIdentityM(m, 0)
        mesh(3, 0xE0B050, 1f, 0.6f); mesh(4, 0x4A0A12, 0.5f, 0.3f)
        for (k in 0..15) {
            if (disp[k] < -1.5f) continue
            val f = disp[k]; val hop = if (f > -1f && f != s.prog[k].toFloat()) 0.09f * abs(sin((f - f.toInt()) * Math.PI)).toFloat() else 0f
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, xs[k], hop, zs[k]); Matrix.scaleM(m, 0, 0.068f, 0.068f, 0.068f)
            mesh(0, Art.COLORS[k / 4] and 0xFFFFFF, 0.9f, 0.45f)
        }
        if ((s.phase == 1 || s.phase == 2) && s.die in 1..6) {
            val t = ((now - rollAt) / 650f).coerceIn(0f, 1f); val spin = (1f - t) * (1f - t)
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, Cam.DX, Cam.DS / 2 + 0.5f * sin(Math.PI * t).toFloat() * (1f - t), Cam.DZ)
            Matrix.rotateM(m, 0, 25f + spin * 900f, 0f, 1f, 0f); Matrix.rotateM(m, 0, spin * 1300f, 1f, 0f, 0.4f)
            when (s.die) { 6 -> Matrix.rotateM(m, 0, 180f, 1f, 0f, 0f); 2 -> Matrix.rotateM(m, 0, 90f, 0f, 0f, 1f); 5 -> Matrix.rotateM(m, 0, -90f, 0f, 0f, 1f); 3 -> Matrix.rotateM(m, 0, -90f, 1f, 0f, 0f); 4 -> Matrix.rotateM(m, 0, 90f, 1f, 0f, 0f) }
            Matrix.scaleM(m, 0, Cam.DS, Cam.DS, Cam.DS)
            mesh(1, 0xF6F4EE, 0.8f, 0.3f); mesh(2, 0x141418, 0.4f, 0.1f)
        }
    }
}

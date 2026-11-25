package tv.onnow.party

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

/** Camera matched to the painted table: felt is the circle of radius 1 on y = 0, +z comes toward the viewer. */
object Cam {
    const val PILE_X = -0.24f; const val TOP_X = 0.24f; const val MID_Z = 0.06f
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 32f, aspect, 0.1f, 50f)
        val t = Math.toRadians(20.0); val d = 3.4f
        Matrix.setLookAtM(v, 0, 0f, d * sin(t).toFloat() - 0.1f, d * cos(t).toFloat(), 0f, -0.1f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
    fun angle(i: Int, n: Int) = Math.toRadians(90.0 + i * 360.0 / maxOf(1, n))
    fun seat(i: Int, n: Int, r: Float): FloatArray { val a = angle(i, n); return floatArrayOf(cos(a).toFloat() * r, sin(a).toFloat() * r) }
    /** World point to 0..1 screen fractions. */
    fun project(vp: FloatArray, x: Float, y: Float, z: Float): FloatArray {
        val o = FloatArray(4); Matrix.multiplyMV(o, 0, vp, 0, floatArrayOf(x, y, z, 1f), 0)
        return floatArrayOf((o[0] / o[3] + 1f) / 2f, (1f - o[1] / o[3]) / 2f)
    }
}

class Table(private val ctx: Context, private val hub: Hub) : GLSurfaceView.Renderer {
    private class Fly(val face: Int, val x0: Float, val z0: Float, val r0: Float, val x1: Float, val z1: Float, val r1: Float, val start: Long, val dur: Long, val w: Float, val tilt: Float, val land: Boolean)
    private class Placed(val face: Int, val rot: Float, val dx: Float, val dz: Float)

    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0; private var aP = 0
    private var texBg = 0; private var texCards = 0; private var texRing = 0; private var texGlow = 0
    private var vp = FloatArray(16)
    private val m = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val flies = ArrayList<Fly>()
    private val stack = ArrayList<Placed>()
    private var spin = 0f; private var last = 0L
    private val rnd = java.util.Random()
    private val full = floatArrayOf(0f, 0f, 1f, 1f)
    private val back = CardArt.uv(54)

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
        val bg = ctx.assets.open("table.jpg").use { BitmapFactory.decodeStream(it) }
        val pot = Bitmap.createScaledBitmap(bg, 2048, 1024, true); if (pot !== bg) bg.recycle()
        texBg = texture(pot, false); texCards = texture(CardArt.sheet(), true); texRing = texture(CardArt.ring(), true); texGlow = texture(CardArt.glow(), false)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { GLES20.glViewport(0, 0, width, height); vp = Cam.vp(width.toFloat() / maxOf(1, height)) }

    private fun tint(rgb: Int, a: Float) = GLES20.glUniform4f(uC, (rgb shr 16 and 255) / 255f * a, (rgb shr 8 and 255) / 255f * a, (rgb and 255) / 255f * a, a)
    private fun flat(tex: Int, uv: FloatArray, x: Float, y: Float, z: Float, w: Float, h: Float, rot: Float, tilt: Float = 0f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, rot, 0f, 1f, 0f)
        if (tilt != 0f) Matrix.rotateM(m, 0, tilt, 1f, 0f, 0f)
        Matrix.scaleM(m, 0, w, 1f, h); Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform4fv(uUv, 1, uv, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun card(face: Int, x: Float, y: Float, z: Float, w: Float, rot: Float, tilt: Float = 0f, a: Float = 1f) { tint(0xFFFFFF, a); flat(texCards, if (face == 54) back else CardArt.uv(face), x, y, z, w, w * 1.5f, rot, tilt) }
    private fun shadow(x: Float, z: Float, w: Float, a: Float) { tint(0, a); flat(texGlow, full, x, 0.001f, z, w * 1.7f, w * 2.3f, 0f) }

    private fun handRot(i: Int, n: Int) = 90f - Math.toDegrees(Cam.angle(i, n)).toFloat()
    private fun land(face: Int) { stack += Placed(face, rnd.nextFloat() * 24f - 12f, rnd.nextFloat() * 0.03f - 0.015f, rnd.nextFloat() * 0.03f - 0.015f); while (stack.size > 4) stack.removeAt(0) }

    private fun take(s: Snap, now: Long) {
        while (true) {
            val e = hub.events.poll() ?: break
            val n = maxOf(1, s.seats.size)
            when (e) {
                is Ev.Deal -> {
                    flies.clear(); stack.clear()
                    for (i in 0 until e.seats) for (k in 0..2) { val p = Cam.seat(i, e.seats, 0.8f)
                        flies += Fly(54, Cam.PILE_X, Cam.MID_Z, 0f, p[0], p[1], handRot(i, e.seats), now + (k * e.seats + i) * 70L, 420, 0.15f, 0f, false) }
                    flies += Fly(e.topFace, Cam.PILE_X, Cam.MID_Z, 0f, Cam.TOP_X, Cam.MID_Z, 0f, now + e.seats * 210L + 150, 520, 0.27f, 0f, true)
                }
                is Ev.Play -> { val p = Cam.seat(e.seat, n, 0.8f); flies += Fly(e.face, p[0], p[1], handRot(e.seat, n), Cam.TOP_X, Cam.MID_Z, 0f, now, 520, 0.27f, 0f, true) }
                is Ev.Draw -> { val p = Cam.seat(e.seat, n, 0.8f)
                    for (k in 0 until minOf(4, e.n)) flies += Fly(54, Cam.PILE_X, Cam.MID_Z, 0f, p[0], p[1], handRot(e.seat, n), now + k * 140L, 460, 0.15f, 0f, false) }
                else -> {}
            }
        }
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val dt = if (last == 0L) 0f else minOf(0.1f, (now - last) / 1000f); last = now
        val s = hub.snap
        take(s, now)
        GLES20.glUseProgram(prog); GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glEnableVertexAttribArray(aP); GLES20.glVertexAttribPointer(aP, 2, GLES20.GL_FLOAT, false, 0, quad)
        // painted room + table, stretched over the whole screen
        GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(m, 0f); m[0] = 2f; m[9] = -2f; m[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, m, 0); GLES20.glUniform4f(uC, 1f, 1f, 1f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        if (s.phase == 0) return
        val n = s.seats.size; val col = CardArt.COLORS[s.color.coerceIn(0, 3)]
        spin -= s.dir * dt * 26f
        tint(col, 0.5f); flat(texRing, full, 0f, 0.001f, Cam.MID_Z, 1.3f * s.dir, 1.3f, spin)
        if (s.phase == 1 && s.turn in 0 until n) { val p = Cam.seat(s.turn, n, 0.82f); val pulse = 0.45f + 0.2f * sin(now / 260.0).toFloat(); tint(0x46FF5A, pulse); flat(texGlow, full, p[0], 0.001f, p[1], 0.75f, 0.75f, 0f) }
        // hands, far seats first
        for (i in (0 until n).sortedBy { Cam.seat(it, n, 1f)[1] }) {
            val a = Cam.angle(i, n); val c = Cam.seat(i, n, 0.83f); val shown = minOf(s.seats[i].count, 7); val r = handRot(i, n)
            val tx = -sin(a).toFloat(); val tz = cos(a).toFloat()
            val gap = if (n > 5) 0.042f else if (n > 3) 0.055f else 0.07f; val cw = if (n > 5) 0.12f else 0.15f
            for (k in 0 until shown) { val o = k - (shown - 1) / 2f; card(54, c[0] + tx * o * gap, 0.004f + k * 0.002f, c[1] + tz * o * gap, cw, r - o * 7f) }
        }
        shadow(Cam.PILE_X, Cam.MID_Z, 0.27f, 0.5f)
        for (k in 0 until (2 + s.pile / 10).coerceIn(1, 10)) card(54, Cam.PILE_X, 0.004f + k * 0.007f, Cam.MID_Z, 0.27f, 0f)
        tint(col, 0.85f); flat(texGlow, full, Cam.TOP_X, 0.002f, Cam.MID_Z, 0.62f, 0.8f, 0f)
        stack.forEachIndexed { k, c ->
            if (k < stack.size - 1) card(c.face, Cam.TOP_X + c.dx, 0.004f + k * 0.004f, Cam.MID_Z + c.dz, 0.27f, c.rot)
            else card(c.face, Cam.TOP_X, 0.06f + 0.012f * sin(now / 500.0).toFloat(), Cam.MID_Z, 0.27f, c.rot * 0.25f, 36f)
        }
        val it = flies.iterator()
        while (it.hasNext()) {
            val f = it.next(); if (now < f.start) continue
            val t = ((now - f.start).toFloat() / f.dur).coerceIn(0f, 1f); val e = t * t * (3f - 2f * t)
            if (t >= 1f) { if (f.land) land(f.face); it.remove(); continue }
            val x = f.x0 + (f.x1 - f.x0) * e; val z = f.z0 + (f.z1 - f.z0) * e
            shadow(x, z, f.w * 0.8f, 0.3f)
            card(f.face, x, 0.02f + 0.3f * sin(Math.PI * t).toFloat(), z, f.w, f.r0 + (f.r1 - f.r0) * e + (if (f.land) 360f * e else 0f), if (f.land) 36f * e else 0f)
        }
        // if the phone joined mid-animation or a card landed while paused, never leave the pile empty
        if (stack.isEmpty() && flies.none { it.land } && s.topFace != 54) land(s.topFace)
        else if (flies.none { it.land } && stack.isNotEmpty() && stack.last().face != s.topFace && s.topFace != 54) land(s.topFace)
    }
}

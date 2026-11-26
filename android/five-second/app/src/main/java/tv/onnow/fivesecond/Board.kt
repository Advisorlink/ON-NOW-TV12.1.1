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
import kotlin.math.sin

/** The table is the plane y = 0; +z comes toward the viewer. The track is a raised number 5 running from START to FINISH. */
object Cam {
    const val TX = 1.62f; const val TZ = -0.5f   // timer
    const val DX = 1.6f; const val DZ = 0.5f    // card deck
    val eye = FloatArray(3)
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 0.1f, 50f)
        val t = Math.toRadians(50.0); val d = 4.05f; val lx = 0.3f; val ly = 0.1f; val lz = 0.05f
        eye[0] = lx; eye[1] = d * sin(t).toFloat() + ly; eye[2] = d * cos(t).toFloat() + lz
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], lx, ly, lz, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
}

object Track {
    val pts = Array(Game.GOAL + 1) { floatArrayOf(TrackData.X[it], TrackData.Z[it]) }
    fun at(t: Float): FloatArray {
        val i = t.toInt().coerceIn(0, Game.GOAL); val n = (i + 1).coerceAtMost(Game.GOAL); val f = (t - i).coerceIn(0f, 1f)
        return floatArrayOf(pts[i][0] + (pts[n][0] - pts[i][0]) * f, pts[i][1] + (pts[n][1] - pts[i][1]) * f)
    }
}

object Art {
    val COLORS = intArrayOf(0xFFE53935.toInt(), 0xFF1E88E5.toInt(), 0xFF43A047.toInt(), 0xFFFDD835.toInt(), 0xFF8E24AA.toInt(), 0xFFFB8C00.toInt(), 0xFFEC407A.toInt(), 0xFF00ACC1.toInt())
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
    private fun shade(c: Int, k: Float) = Color.rgb((Color.red(c) * k).toInt().coerceIn(0, 255), (Color.green(c) * k).toInt().coerceIn(0, 255), (Color.blue(c) * k).toInt().coerceIn(0, 255))
    private fun light(c: Int, a: Int) = Color.rgb(minOf(255, Color.red(c) + a), minOf(255, Color.green(c) + a), minOf(255, Color.blue(c) + a))

    /** A glossy playing piece standing on (cx, base), h tall. Used for the flat player plates. */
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
    /** 4 x 4 cells of 128 px: the word or number printed on each space. */
    fun labels(): Bitmap {
        val b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); p.typeface = bold; p.textAlign = Paint.Align.CENTER
        for (i in 0..Game.GOAL) {
            val cx = (i % 4) * 128f + 64f; val cy = (i / 4) * 128f + 64f; val s = Game.label(i); val red = i == 0 || i == Game.GOAL || i in Game.DANGER
            val lines = if (i in Game.DANGER) listOf("DANGER", "ZONE") else listOf(s)
            p.textSize = if (i in Game.DANGER) 27f else if (s.length > 2) 38f else 78f
            p.color = if (red) Color.WHITE else 0xFF1A0A00.toInt()
            if (red) p.setShadowLayer(3f, 0f, 3f, 0xFF5A0000.toInt()) else p.clearShadowLayer()
            if (i in Game.DANGER) p.color = 0xFF1A0A00.toInt().also { p.clearShadowLayer() }
            val gap = p.textSize * 1.02f
            lines.forEachIndexed { k, t -> cv.drawText(t, cx, cy + (k - (lines.size - 1) / 2f) * gap - (p.descent() + p.ascent()) / 2, p) }
        }
        return b
    }
    fun deckTop(logo: Bitmap): Bitmap {
        val b = Bitmap.createBitmap(256, 360, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.color = Color.WHITE; cv.drawRoundRect(RectF(0f, 0f, 256f, 360f), 22f, 22f, p)
        p.shader = LinearGradient(0f, 0f, 256f, 360f, 0xFFF0362A.toInt(), 0xFFA30D10.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(RectF(12f, 12f, 244f, 348f), 16f, 16f, p); p.shader = null
        val h = 216f * logo.height / logo.width; cv.drawBitmap(logo, null, RectF(20f, 180f - h / 2, 236f, 180f + h / 2), p)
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
    private var texBg = 0; private var texLabels = 0; private var texGlow = 0; private var texDeck = 0
    private var vp = FloatArray(16); private val m = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f); private val cell = FloatArray(4)
    private val disp = FloatArray(8); private var lastAt = 0L
    private val px = FloatArray(8); private val py = FloatArray(8); private val pz = FloatArray(8)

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
        val logo = ctx.assets.open("web/logo.png").use { BitmapFactory.decodeStream(it) }
        texBg = texture(pot, false); texLabels = texture(Art.labels(), true); texGlow = texture(Art.glow(), false); texDeck = texture(Art.deckTop(logo), true); logo.recycle()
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
    private fun flat(tex: Int, x: Float, z: Float, w: Float, h: Float, y: Float = 0.002f, uv: FloatArray = full, yaw: Float = 0f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); if (yaw != 0f) Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); Matrix.scaleM(m, 0, w, 1f, h)
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform4fv(uUv, 1, uv, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun mesh(i: Int, rgb: Int, spec: Float, rim: Float, x: Float = 0f, y: Float = 0f, z: Float = 0f, scale: Float = 1f, yaw: Float = 0f, a: Float = 1f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); if (yaw != 0f) Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); if (scale != 1f) Matrix.scaleM(m, 0, scale, scale, scale)
        GLES20.glUniformMatrix4fv(lM, 1, false, m, 0); GLES20.glUniform3f(lCol, (rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f); GLES20.glUniform4f(lMat, spec, rim, 1f, a)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, first[i], count[i])
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap; val n = minOf(8, s.seats.size)
        val dt = if (lastAt == 0L) 0f else minOf(100L, now - lastAt).toFloat(); lastAt = now
        for (i in 0 until n) {
            val want = s.seats[i].pos.toFloat(); disp[i] = if (want < disp[i]) maxOf(want, disp[i] - dt * 0.0026f) else minOf(want, disp[i] + dt * 0.0026f)
            val w = Track.at(disp[i]); val a = i * Math.PI / 4 + 0.4
            px[i] = w[0] + (if (n > 1) 0.1f * cos(a).toFloat() else 0f); pz[i] = w[1] + (if (n > 1) 0.085f * sin(a).toFloat() else 0f)
            py[i] = 0.08f + 0.16f * abs(sin((disp[i] - disp[i].toInt()) * Math.PI)).toFloat()
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glDepthMask(true)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        useFlat(); GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.95f, 0.95f, 0.95f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.7f); flat(texGlow, 0.12f, 0.05f, 2.5f, 3.2f); flat(texGlow, Cam.TX + 0.04f, Cam.TZ + 0.06f, 0.95f, 0.85f); flat(texGlow, Cam.DX + 0.05f, Cam.DZ + 0.08f, 1.15f, 1.3f)
        useLit()
        mesh(3, 0xD81818, 0.9f, 0.5f); mesh(1, 0xFFD60A, 0.8f, 0.3f); mesh(2, 0xE21B1B, 0.8f, 0.3f)
        useFlat()
        for (i in 0..Game.GOAL) {
            cell[0] = (i % 4) * 0.25f; cell[1] = (i / 4) * 0.25f; cell[2] = 0.25f; cell[3] = 0.25f
            tint(0xFFFFFF, 1f); flat(texLabels, Track.pts[i][0], Track.pts[i][1], 0.33f, 0.33f, if (i == 0 || i == Game.GOAL) 0.108f else 0.078f, cell)
        }
        for (i in 0 until n) {
            if (s.phase == 1 && i == s.hot) { tint(0xFFFFFF, 0.55f + 0.25f * sin(now / 220.0).toFloat()); flat(texGlow, px[i], pz[i], 0.44f, 0.4f, 0.11f) }
            tint(0, 0.35f); flat(texGlow, px[i] + 0.02f, pz[i] + 0.02f, 0.2f, 0.17f, 0.11f)
        }
        useLit()
        for (i in 0 until n) mesh(0, Art.COLORS[s.seats[i].color.coerceIn(0, 7)] and 0xFFFFFF, 0.9f, 0.45f, px[i], py[i], pz[i], 0.095f)
        mesh(8, 0xF4F0E8, 0.3f, 0.2f, Cam.DX, 0f, Cam.DZ, 1f, -18f)
        mesh(4, 0xD81818, 0.9f, 0.5f, Cam.TX, 0f, Cam.TZ); mesh(5, 0xFFD60A, 0.9f, 0.4f, Cam.TX, 0f, Cam.TZ)
        val age = System.currentTimeMillis() - s.stepAt
        val f = if (s.phase != 1) 0f else when (s.step) { 2 -> (age.toFloat() / Game.TIME).coerceIn(0f, 1f); 3, 4 -> 1f; else -> 0f }
        val ang = f * 8f * Math.PI.toFloat()
        mesh(7, 0xF2F6FF, 1f, 0.8f, Cam.TX + 0.1f * cos(ang), 0.63f - 0.5f * f + 0.075f, Cam.TZ + 0.1f * sin(ang), 0.05f)
        useFlat(); GLES20.glEnable(GLES20.GL_DEPTH_TEST); tint(0xFFFFFF, 1f); flat(texDeck, Cam.DX, Cam.DZ, 0.5f, 0.7f, 0.142f, full, -18f)
        useLit(); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glDepthMask(false)
        mesh(6, 0xBFE8FF, 1f, 1f, Cam.TX, 0f, Cam.TZ, 1f, 0f, 0.22f)
        GLES20.glDepthMask(true)
    }
}

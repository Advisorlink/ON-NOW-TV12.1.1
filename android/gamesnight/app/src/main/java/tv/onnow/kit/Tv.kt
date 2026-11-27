package tv.onnow.kit

import android.app.Activity
import android.content.Context
import android.graphics.*
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Meshes in kit/mesh.bin. */
object M { const val DIE = 0; const val PIPS = 1; const val TRAY = 2; const val SLAB = 3; const val DISC = 4; const val PAWN = 5; const val GRID = 6; const val ROD = 7; const val WEDGE = 8; const val PLATE = 9 }

/** The 3D table. A game draws its pieces in frame(); the board top is y = 0 and +z comes toward the viewer. */
abstract class Scene(val ctx: Context, val hub: GameHub) : GLSurfaceView.Renderer {
    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0
    private var lit = 0; private var lVP = 0; private var lM = 0; private var lCol = 0; private var lEye = 0; private var lMat = 0
    private var vbo = 0; private var first = IntArray(0); private var count = IntArray(0)
    private var texBg = 0; var glow = 0
    var vp = FloatArray(16); val m = FloatArray(16); private val mvp = FloatArray(16); val eye = FloatArray(3)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f)
    open val tilt = 50.0; open val dist = 4.75f; open val lookY = 0.05f; open val lookZ = 0.06f; open val lookX = 0f
    open val felt = 0x0B4A36
    var dt = 0f; private var lastAt = 0L

    private fun shader(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
    fun tex(b: Bitmap, mips: Boolean, keep: Boolean = false): Int {
        val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, if (mips) GLES20.GL_LINEAR_MIPMAP_LINEAR else GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); if (mips) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        if (!keep) b.recycle(); return id[0]
    }
    fun retex(id: Int, b: Bitmap) { GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0) }
    private fun text(name: String) = ctx.assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) }
    private fun glowMap(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.WHITE, 0x99FFFFFF.toInt(), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP); Canvas(b).drawRect(0f, 0f, 128f, 128f, p); return b
    }
    abstract fun setup()
    abstract fun frame(now: Long)
    open fun hot(): Int = 0xFF2E9A

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, shader(GLES20.GL_VERTEX_SHADER, "uniform mat4 uM; uniform vec4 uUv; attribute vec2 aP; varying vec2 vT; void main(){ vT = uUv.xy + (aP + 0.5) * uUv.zw; gl_Position = uM * vec4(aP.x, 0.0, aP.y, 1.0); }"))
        GLES20.glAttachShader(prog, shader(GLES20.GL_FRAGMENT_SHADER, "precision mediump float; uniform sampler2D uT; uniform vec4 uC; varying vec2 vT; void main(){ gl_FragColor = texture2D(uT, vT) * uC; }"))
        GLES20.glBindAttribLocation(prog, 0, "aP"); GLES20.glLinkProgram(prog); GLES20.glUseProgram(prog)
        uM = GLES20.glGetUniformLocation(prog, "uM"); uUv = GLES20.glGetUniformLocation(prog, "uUv"); uC = GLES20.glGetUniformLocation(prog, "uC"); GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uT"), 0)
        lit = GLES20.glCreateProgram()
        GLES20.glAttachShader(lit, shader(GLES20.GL_VERTEX_SHADER, text("kit/lit.vert"))); GLES20.glAttachShader(lit, shader(GLES20.GL_FRAGMENT_SHADER, text("kit/lit.frag")))
        GLES20.glBindAttribLocation(lit, 0, "aPos"); GLES20.glBindAttribLocation(lit, 1, "aNor"); GLES20.glLinkProgram(lit)
        lVP = GLES20.glGetUniformLocation(lit, "uVP"); lM = GLES20.glGetUniformLocation(lit, "uM"); lCol = GLES20.glGetUniformLocation(lit, "uCol"); lEye = GLES20.glGetUniformLocation(lit, "uEye"); lMat = GLES20.glGetUniformLocation(lit, "uMat")
        val raw = ctx.assets.open("kit/mesh.bin").use { it.readBytes() }
        val bb = ByteBuffer.allocateDirect(raw.size).order(ByteOrder.LITTLE_ENDIAN); bb.put(raw); bb.position(0)
        val n = bb.getInt(0); count = IntArray(n) { bb.getInt(4 + it * 4) }; first = IntArray(n); for (i in 1 until n) first[i] = first[i - 1] + count[i - 1]
        bb.position(4 + n * 4)
        val id = IntArray(1); GLES20.glGenBuffers(1, id, 0); vbo = id[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, bb.remaining(), bb, GLES20.GL_STATIC_DRAW); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        val bg = ctx.assets.open("kit/bg.jpg").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })!! }
        texBg = tex(Bitmap.createScaledBitmap(bg, 2048, 1024, true), false); glow = tex(glowMap(), false)
        GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glDepthFunc(GLES20.GL_LEQUAL); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glClearColor(0f, 0f, 0f, 1f)
        setup()
    }
    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val p = FloatArray(16); val v = FloatArray(16); Matrix.perspectiveM(p, 0, 34f, width.toFloat() / maxOf(1, height), 0.1f, 50f)
        val t = Math.toRadians(tilt); eye[0] = lookX; eye[1] = dist * sin(t).toFloat() + lookY; eye[2] = dist * cos(t).toFloat() + lookZ
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], lookX, lookY, lookZ, 0f, 1f, 0f); Matrix.multiplyMM(vp, 0, p, 0, v, 0)
    }
    fun useFlat(blend: Boolean = true) {
        GLES20.glUseProgram(prog); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0); GLES20.glDisableVertexAttribArray(1)
        GLES20.glEnableVertexAttribArray(0); GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); if (blend) GLES20.glEnable(GLES20.GL_BLEND) else GLES20.glDisable(GLES20.GL_BLEND); GLES20.glUniform4f(uC, 1f, 1f, 1f, 1f)
    }
    fun useLit() {
        GLES20.glUseProgram(lit); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo); GLES20.glEnableVertexAttribArray(0); GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 24, 0); GLES20.glVertexAttribPointer(1, 3, GLES20.GL_FLOAT, false, 24, 12)
        GLES20.glUniformMatrix4fv(lVP, 1, false, vp, 0); GLES20.glUniform3fv(lEye, 1, eye, 0); GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
    }
    fun tint(rgb: Int, a: Float) = GLES20.glUniform4f(uC, (rgb shr 16 and 255) / 255f * a, (rgb shr 8 and 255) / 255f * a, (rgb and 255) / 255f * a, a)
    /** A textured quad lying on the table; rx = -90 stands it upright facing the viewer. */
    fun flat(t: Int, x: Float, z: Float, w: Float, h: Float, y: Float = 0.002f, yaw: Float = 0f, rx: Float = 0f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); if (yaw != 0f) Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); if (rx != 0f) Matrix.rotateM(m, 0, rx, 1f, 0f, 0f)
        Matrix.scaleM(m, 0, w, 1f, h); Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    /** Draws a mesh with the matrix already in m. */
    fun mesh(i: Int, rgb: Int, spec: Float = 0.7f, rim: Float = 0.3f) {
        GLES20.glUniformMatrix4fv(lM, 1, false, m, 0); GLES20.glUniform3f(lCol, (rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f); GLES20.glUniform4f(lMat, spec, rim, 1f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, first[i], count[i])
    }
    fun put(i: Int, rgb: Int, x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float, yaw: Float = 0f, rx: Float = 0f, spec: Float = 0.7f, rim: Float = 0.3f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); if (yaw != 0f) Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); if (rx != 0f) Matrix.rotateM(m, 0, rx, 1f, 0f, 0f); Matrix.scaleM(m, 0, sx, sy, sz); mesh(i, rgb, spec, rim)
    }
    /** A die showing v; t runs 0..1 through its tumble. */
    fun die(v: Int, x: Float, z: Float, t: Float, turn: Float, ds: Float = 0.2f, rgb: Int = 0xF6F4EE, y: Float = 0f) {
        val spin = (1f - t) * (1f - t)
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y + ds / 2 + 0.55f * sin(PI * t).toFloat() * (1f - t), z)
        Matrix.rotateM(m, 0, turn + spin * 900f, 0f, 1f, 0f); Matrix.rotateM(m, 0, spin * 1300f, 1f, 0f, 0.4f)
        when (v) { 6 -> Matrix.rotateM(m, 0, 180f, 1f, 0f, 0f); 2 -> Matrix.rotateM(m, 0, 90f, 0f, 0f, 1f); 5 -> Matrix.rotateM(m, 0, -90f, 0f, 0f, 1f); 3 -> Matrix.rotateM(m, 0, -90f, 1f, 0f, 0f); 4 -> Matrix.rotateM(m, 0, 90f, 1f, 0f, 0f) }
        Matrix.scaleM(m, 0, ds, ds, ds); mesh(M.DIE, rgb, 0.8f, 0.3f); mesh(M.PIPS, 0x141418, 0.4f, 0.1f)
    }
    /** The felt tray every game sits on. */
    fun table(size: Float = 1f) { useLit(); put(M.TRAY, felt, 0f, 0f, 0f, size, 1f, size, spec = 1f, rim = 0.7f) }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); dt = if (lastAt == 0L) 0f else minOf(100L, now - lastAt).toFloat(); lastAt = now
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        useFlat(false); java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.9f, 0.9f, 0.9f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); GLES20.glEnable(GLES20.GL_BLEND)
        synchronized(hub.lock) {
            tint(0, 0.75f); flat(glow, 0f, 0.12f, 4.4f, 4.4f, -0.16f)
            tint(hot(), 0.5f + 0.08f * sin(now / 700.0).toFloat()); flat(glow, 0f, 0.1f, 3.8f, 3.8f, -0.16f)
            frame(now)
        }
    }
}

/** Flat layer over the table, drawn on a 1920-wide grid: Games Night logo, the game's logo, player cards, lobby, messages and the winner. */
abstract class Overlay(ctx: Context, val hub: GameHub, val title: String, val accent: Int) : View(ctx) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val bold: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); private val italic = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
    val r = RectF(); private val path = Path()
    val navy = 0xE6070B2C.toInt(); val soft = 0xFFB9C6FF.toInt(); val gold = 0xFFFFD34D.toInt(); val ink = 0xFF14161E.toInt(); val blue = 0xFF2E9BFF.toInt(); val green = 0xFF7DFF9A.toInt()
    val seatCol = intArrayOf(0xFF2E9BFF.toInt(), 0xFFFF3EA5.toInt(), 0xFFFFC21F.toInt(), 0xFF3CD26E.toInt(), 0xFFC86EFF.toInt(), 0xFFFF8C28.toInt(), 0xFF6FE0FF.toInt(), 0xFFFF4A55.toInt())
    private val logo: Bitmap? = runCatching { BitmapFactory.decodeFile(java.io.File(ctx.cacheDir, "games-night.png").path) }.getOrNull()
    /** Where the player cards start, under the Games Night logo. */
    val top = 196f
    open val titleX = 960f

    fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT, max: Float = 0f, face: Typeface = bold) {
        p.shader = null; p.style = Paint.Style.FILL; p.typeface = face; p.textSize = size; p.color = color; p.textAlign = align
        if (max > 0f) { val w = p.measureText(s); if (w > max) p.textSize = maxOf(size * 0.6f, size * max / w) }
        var t = s; if (max > 0f) while (t.length > 1 && p.measureText(t) > max) t = t.dropLast(2) + "…"
        cv.drawText(t, x, y - (p.descent() + p.ascent()) / 2, p)
    }
    fun wrap(cv: Canvas, s: String, cx: Float, top: Float, size: Float, max: Float, color: Int, align: Paint.Align = Paint.Align.CENTER): Float {
        p.typeface = bold; p.textSize = size; var y = top; var line = ""
        for (w in s.split(" ")) { val t = if (line.isEmpty()) w else "$line $w"; if (p.measureText(t) > max && line.isNotEmpty()) { text(cv, line, cx, y, size, color, align); y += size * 1.25f; line = w; p.textSize = size } else line = t }
        if (line.isNotEmpty()) { text(cv, line, cx, y, size, color, align); y += size * 1.25f }
        return y
    }
    /** A glowing glass panel. */
    fun neon(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float, fill: Int, line: Int, sw: Float = 4f) {
        r.set(l, t, rt, b); p.shader = null; p.style = Paint.Style.STROKE
        p.strokeWidth = 18f; p.color = (line and 0xFFFFFF) or 0x22000000; cv.drawRoundRect(r, rad, rad, p)
        p.strokeWidth = 10f; p.color = (line and 0xFFFFFF) or 0x44000000; cv.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.FILL; p.color = fill; cv.drawRoundRect(r, rad, rad, p)
        p.shader = LinearGradient(0f, t, 0f, t + minOf(60f, (b - t) / 2), 0x30FFFFFF, 0, Shader.TileMode.CLAMP); cv.drawRoundRect(r, rad, rad, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = line; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
    }
    /** A glossy pill button. */
    fun button(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, label: String, color: Int = accent) {
        neon(cv, l, t, rt, b, (b - t) / 2, color, Color.WHITE, 4f)
        r.set(l, t, rt, b); p.shader = LinearGradient(0f, t, 0f, b, intArrayOf(0x66FFFFFF, 0, 0x55000000), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP); cv.drawRoundRect(r, (b - t) / 2, (b - t) / 2, p); p.shader = null
        text(cv, label, (l + rt) / 2, (t + b) / 2, (b - t) * 0.42f, Color.WHITE, Paint.Align.CENTER, rt - l - 40f)
    }
    /** A section header strip inside a panel. */
    fun strip(cv: Canvas, l: Float, t: Float, rt: Float, label: String, color: Int = accent, h: Float = 38f) {
        r.set(l, t, rt, t + h); p.shader = LinearGradient(l, 0f, rt, 0f, color, (color and 0xFFFFFF) or 0x33000000, Shader.TileMode.CLAMP); cv.drawRoundRect(r, 10f, 10f, p); p.shader = null
        text(cv, label, l + 14f, t + h / 2, h * 0.62f)
    }
    fun avatar(cv: Canvas, name: String, cx: Float, cy: Float, rad: Float, c: Int) {
        p.shader = RadialGradient(cx - rad * 0.3f, cy - rad * 0.4f, rad * 1.5f, intArrayOf(Color.WHITE, c, (c and 0xFFFFFF) or 0xFF000000.toInt() and 0xFF7F7F7F.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL; cv.drawCircle(cx, cy, rad, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = rad * 0.12f; p.color = Color.WHITE; cv.drawCircle(cx, cy, rad, p); p.style = Paint.Style.FILL
        text(cv, name.take(1).uppercase(), cx, cy, rad * 1.1f, 0xFF0A0E30.toInt(), Paint.Align.CENTER)
    }
    fun crown(cv: Canvas, cx: Float, cy: Float, s: Float) {
        path.rewind(); path.moveTo(cx - s, cy + s * 0.6f); path.lineTo(cx - s, cy - s * 0.5f); path.lineTo(cx - s * 0.45f, cy); path.lineTo(cx, cy - s * 0.8f); path.lineTo(cx + s * 0.45f, cy); path.lineTo(cx + s, cy - s * 0.5f); path.lineTo(cx + s, cy + s * 0.6f); path.close()
        p.shader = null; p.style = Paint.Style.FILL; p.color = gold; cv.drawPath(path, p)
    }
    /** A player card, w wide and 96 tall: avatar, name, a line under it and a big number. */
    fun plate(cv: Canvas, i: Int, x: Float, y: Float, hot: Boolean, right: String = "", sub: String = "", lead: Boolean = false, w: Float = 400f, name: String? = null, color: Int = seatCol[i % 8]) {
        val s = hub.seats.getOrNull(i); val nm = name ?: s?.name ?: return
        neon(cv, x, y, x + w, y + 96f, 30f, if (hot) 0xF0142060.toInt() else navy, if (hot) Color.WHITE else color, if (hot) 6f else 3.5f)
        avatar(cv, nm, x + 54f, y + 48f, 36f, color)
        text(cv, nm, x + 104f, y + (if (sub.isEmpty()) 48f else 32f), 30f, if (s == null || s.on || s.bot) Color.WHITE else 0x99FFFFFF.toInt(), max = w - 124f - (if (right.isEmpty()) 0f else 110f))
        if (sub.isNotEmpty()) text(cv, sub, x + 104f, y + 68f, 21f, soft, max = w - 230f)
        if (right.isNotEmpty()) text(cv, right, x + w - 22f, y + 56f, 42f, Color.WHITE, Paint.Align.RIGHT, 150f)
        if (lead) crown(cv, x + w - 44f, y + 22f, 16f)
    }
    abstract fun game(cv: Canvas, H: Float, now: Long)
    open fun results(): List<Pair<String, String>> = hub.seats.indices.map { hub.seats[it].name to hub.score(it) }
    open val how = ""

    private fun header(cv: Canvas) {
        val b = logo
        if (b != null) { val h = 310f * b.height / b.width; r.set(26f, 10f, 336f, 10f + minOf(h, 176f)); if (h > 176f) r.right = 26f + 176f * b.width / b.height; p.shader = null; cv.drawBitmap(b, null, r, p) }
        else { text(cv, "GAMES", 40f, 60f, 54f, 0xFF6FE0FF.toInt(), face = italic); text(cv, "NIGHT", 70f, 116f, 54f, 0xFFFF3EA5.toInt(), face = italic) }
        p.typeface = italic; p.textSize = 92f; p.textAlign = Paint.Align.CENTER; val w = p.measureText(title); if (w > 900f) p.textSize = 92f * 900f / w
        val y = 74f - (p.descent() + p.ascent()) / 2
        p.style = Paint.Style.STROKE; p.strokeWidth = 16f; p.strokeJoin = Paint.Join.ROUND; p.shader = null; p.color = 0xFF050720.toInt(); p.setShadowLayer(26f, 0f, 0f, accent); cv.drawText(title, titleX, y, p); p.clearShadowLayer()
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, 30f, 0f, 118f, intArrayOf(Color.WHITE, Color.WHITE, (accent and 0xFFFFFF) or 0xFF000000.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP); cv.drawText(title, titleX, y, p); p.shader = null
    }

    override fun onDraw(cv: Canvas) {
        val now = System.currentTimeMillis(); val k = width / 1920f; cv.save(); cv.scale(k, k); val H = height / k
        synchronized(hub.lock) {
            header(cv)
            if (hub.phase == 0) {
                val people = hub.lobby(); val cpu = hub.cpu(); var y = top
                if (people.isEmpty()) { neon(cv, 40f, y, 440f, y + 96f, 30f, navy, soft, 3f); text(cv, "Waiting for players…", 240f, y + 48f, 28f, soft, Paint.Align.CENTER); y += 110f }
                people.forEachIndexed { i, q -> plate(cv, i, 40f, y, false, if (q.wins > 0) "★${q.wins}" else "", name = q.name); y += 106f }
                y += 6f
                if (hub.maxBots > 0) { neon(cv, 40f, y, 440f, y + 80f, 26f, navy, 0xFFB04DFF.toInt(), 3f); text(cv, "◀   Computer players: $cpu   ▶", 240f, y + 40f, 26f, Color.WHITE, Paint.Align.CENTER, 370f); y += 94f }
                if (hub.opts.isNotEmpty()) { neon(cv, 40f, y, 440f, y + 80f, 26f, navy, 0xFF3CD26E.toInt(), 3f); text(cv, "▲   ${hub.optName}: ${hub.opts[hub.opt]}   ▼", 240f, y + 40f, 26f, Color.WHITE, Paint.Align.CENTER, 370f); y += 94f }
                if (people.isNotEmpty() && people.size + cpu >= hub.minPlayers) button(cv, 40f, y, 440f, y + 84f, "▶  Play Now", blue) else { neon(cv, 40f, y, 440f, y + 84f, 42f, navy, soft, 3f); text(cv, "Waiting for more players", 240f, y + 42f, 26f, soft, Paint.Align.CENTER) }
                neon(cv, 1460f, H - 190f, 1880f, H - 40f, 30f, navy, accent)
                text(cv, "Phones in the room join by themselves", 1670f, H - 138f, 24f, Color.WHITE, Paint.Align.CENTER, 390f); text(cv, how, 1670f, H - 90f, 22f, soft, Paint.Align.CENTER, 390f)
            } else game(cv, H, now)
            val age = now - hub.msgAt
            if (hub.msg.isNotEmpty() && age < 3600 && hub.phase != 3) {
                p.typeface = bold; p.textSize = 30f; val w = minOf(900f, p.measureText(hub.msg) + 80f)
                neon(cv, 960f - w / 2, H - 96f, 960f + w / 2, H - 28f, 34f, navy, gold); text(cv, hub.msg, 960f, H - 62f, 30f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, w - 50f); postInvalidateDelayed(3650 - age)
            }
            if (hub.phase == 3) {
                p.color = 0xB3040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p); neon(cv, 520f, H / 2 - 330f, 1400f, H / 2 + 330f, 56f, navy, gold, 6f)
                if (hub.winner >= 0) crown(cv, 960f, H / 2 - 282f, 34f)
                wrap(cv, hub.msg, 960f, H / 2 - 210f, 60f, 800f, 0xFFFFE9A0.toInt())
                results().take(6).forEachIndexed { i, (a, b) -> val y = H / 2 - 80f + i * 48f; text(cv, a, 660f, y, 32f, seatCol[i % 8], max = 420f); text(cv, b, 1260f, y, 32f, Color.WHITE, Paint.Align.RIGHT) }
                button(cv, 720f, H / 2 + 230f, 1200f, H / 2 + 302f, "▶  Press OK to play again", blue)
            }
        }
        cv.restore()
    }
}

/** Small synthesised sounds, so the app ships no audio files. */
class Tones {
    private val rate = 22050
    private fun tone(ms: Int, f0: Float, f1: Float, decay: Float, rattle: Boolean = false): AudioTrack? = runCatching {
        val n = rate * ms / 1000; val d = ShortArray(n); var ph = 0.0; val rnd = java.util.Random(7)
        for (i in 0 until n) {
            val u = i.toFloat() / n; ph += 2 * PI * (f0 + (f1 - f0) * u) / rate
            val v = if (rattle) (rnd.nextDouble() * 2 - 1) * (if ((i / 900) % 2 == 0) 1.0 else 0.15) else sin(ph)
            d[i] = (v * exp(-decay * u.toDouble()) * minOf(1.0, i / 60.0) * minOf(1.0, (n - i) / 300.0) * 11000).toInt().toShort()
        }
        @Suppress("DEPRECATION")
        AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, n * 2, AudioTrack.MODE_STATIC).also { it.write(d, 0, n) }
    }.getOrNull()
    private val all = listOf(tone(450, 0f, 0f, 2.5f, true), tone(120, 520f, 760f, 3f), tone(260, 220f, 90f, 3f), tone(1300, 523f, 1046f, 1.6f), tone(380, 1200f, 2100f, 4f))
    fun play(i: Int) { runCatching { val t = all.getOrNull(i) ?: return; if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() } }
    fun release() { all.forEach { runCatching { it?.release() } } }
}

abstract class GameActivity : Activity() {
    abstract val ports: IntArray
    abstract fun hub(port: Int, asset: (String) -> InputStream?): GameHub
    abstract fun scene(h: GameHub): Scene
    abstract fun hud(h: GameHub): Overlay
    private var hub: GameHub? = null; private var gl: GLSurfaceView? = null; private var backAt = 0L; private var tones: Tones? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        var h: GameHub? = null
        for (p in ports) { val t = hub(p) { path -> runCatching { assets.open(path) }.getOrNull() }; if (runCatching { t.start(30000, true) }.isSuccess) { h = t; break } else t.shutdown() }
        if (h == null) { Toast.makeText(this, "Could not start the game server on this box", Toast.LENGTH_LONG).show(); finish(); return }
        hub = h; h.logoFile = java.io.File(cacheDir, "games-night.png")
        val root = FrameLayout(this)
        val g = GLSurfaceView(this).apply { setEGLContextClientVersion(2); setEGLConfigChooser(8, 8, 8, 0, 16, 0); preserveEGLContextOnPause = true; setRenderer(scene(h)) }
        val d = hud(h); root.addView(g); root.addView(d); setContentView(root); gl = g
        val fx = Tones(); tones = fx
        h.onChange = { d.postInvalidate() }; h.onSound = { fx.play(it) }
    }
    override fun onResume() { super.onResume(); gl?.onResume() }
    override fun onPause() { gl?.onPause(); super.onPause() }
    override fun onDestroy() { hub?.shutdown(); tones?.release(); super.onDestroy() }
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val h = hub ?: return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> { if (h.phase != 2) Thread { h.startGame() }.start(); return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { val d = if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1; Thread { h.cycleBots(d) }.start(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { val d = if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1; Thread { h.cycleOpt(d) }.start(); return true }
            KeyEvent.KEYCODE_BACK -> if (h.phase == 2 && System.currentTimeMillis() - backAt > 2500) { backAt = System.currentTimeMillis(); Toast.makeText(this, "Press Back again to leave the game", Toast.LENGTH_SHORT).show(); return true }
        }
        return super.onKeyDown(keyCode, event)
    }
}

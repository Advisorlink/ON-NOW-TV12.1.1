package tv.onnow.decodables

import android.content.Context
import android.graphics.*
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/** The card table: a deck, the puzzle card standing in the middle and a pile of won cards for each team; +z comes toward the viewer. */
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
    /** The owner's Games Night logo for the card backs. Fetched once and kept on the box. */
    const val LOGO = "https://customer-assets-jt897jd0.emergentagent.net/job_rebrand-app-5/artifacts/4ac6e4084e774d08_file_00000000378881fa8283fcdba8042b65.png"
    val COLORS = intArrayOf(0xFF1F7BFF.toInt(), 0xFFE5282B.toInt())
    val TEAMS = listOf("Team Blue", "Team Red")
    fun glow(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.WHITE, 0x99FFFFFF.toInt(), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawRect(0f, 0f, 128f, 128f, p); return b
    }
    /** Two curved arrows that chase each other around the table. */
    fun ring(): Bitmap {
        val b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888); val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG); p.color = Color.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 16f; p.strokeCap = Paint.Cap.ROUND
        val f = Paint(Paint.ANTI_ALIAS_FLAG); f.color = Color.WHITE
        for (k in 0..1) {
            cv.save(); cv.rotate(k * 180f, 256f, 256f); cv.drawArc(RectF(40f, 40f, 472f, 472f), 200f, 120f, false, p)
            val a = Math.toRadians(320.0); val x = 256f + 216f * cos(a).toFloat(); val y = 256f + 216f * sin(a).toFloat()
            cv.save(); cv.rotate(410f, x, y); val t = Path(); t.moveTo(x - 6f, y - 36f); t.lineTo(x + 48f, y); t.lineTo(x - 6f, y + 36f); t.close(); cv.drawPath(t, f); cv.restore(); cv.restore()
        }
        return b
    }
    /** Makes the plain white around a logo see-through, working inward from the edges. */
    fun cutout(src: Bitmap): Bitmap {
        val w = 900; val h = maxOf(1, 900 * src.height / src.width)
        val b = Bitmap.createScaledBitmap(src, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        val stack = IntArray(w * h); var n = 0
        fun push(i: Int) { val c = px[i]; if ((c ushr 24) > 200 && (c shr 16 and 255) > 232 && (c shr 8 and 255) > 232 && (c and 255) > 232) { px[i] = 0; stack[n++] = i } }
        for (x in 0 until w) { push(x); push(x + (h - 1) * w) }
        for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
        while (n > 0) { val i = stack[--n]; val x = i % w; if (x > 0) push(i - 1); if (x < w - 1) push(i + 1); if (i >= w) push(i - w); if (i < w * h - w) push(i + w) }
        b.setPixels(px, 0, w, 0, 0, w, h); return b
    }
}

class Board(private val ctx: Context, private val hub: Hub) : GLSurfaceView.Renderer {
    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0
    private var lit = 0; private var lVP = 0; private var lM = 0; private var lCol = 0; private var lEye = 0; private var lMat = 0
    private var vbo = 0; private var first = IntArray(0); private var count = IntArray(0)
    private var texBg = 0; private var texGlow = 0; private var texBack = 0; private var texFace = 0; private var texRing = 0
    private var atlas: Bitmap? = null
    private var vp = FloatArray(16); private val q = FloatArray(16); private val mvp = FloatArray(16)
    private val mats = Array(48) { FloatArray(16) }; private var n = 0
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f)
    private var cardNo = -1; private var dealAt = 0L; private var spin = 0f; private var last = 0L
    @Volatile private var fresh = false

    private fun shader(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
    private fun fill(id: Int, b: Bitmap, mips: Boolean) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, if (mips) GLES20.GL_LINEAR_MIPMAP_LINEAR else GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
        if (mips) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        b.recycle()
    }
    private fun texture(b: Bitmap, mips: Boolean): Int { val id = IntArray(1); GLES20.glGenTextures(1, id, 0); fill(id[0], b, mips); return id[0] }
    private fun text(name: String) = ctx.assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun logoFile() = File(ctx.cacheDir, "games-night.png")
    private fun fetchLogo() = Thread {
        runCatching {
            val c = java.net.URL(Art.LOGO).openConnection(); c.connectTimeout = 8000; c.readTimeout = 20000
            val tmp = File(ctx.cacheDir, "games-night.tmp"); tmp.writeBytes(c.getInputStream().use { it.readBytes() })
            if (BitmapFactory.decodeFile(tmp.path) != null && tmp.renameTo(logoFile())) fresh = true
        }
    }.apply { isDaemon = true; start() }

    /** The back of every card: the Games Night logo, or the game's own logo until that has been fetched. */
    private fun back(): Bitmap {
        val b = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.shader = LinearGradient(0f, 0f, 1024f, 512f, intArrayOf(0xFF1426A8.toInt(), 0xFF080A2C.toInt(), 0xFF6A1AC0.toInt()), null, Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 1024f, 512f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 12f; p.color = 0xFF46D2FF.toInt(); cv.drawRoundRect(RectF(16f, 16f, 1008f, 496f), 40f, 40f, p); p.style = Paint.Style.FILL
        val own = runCatching { BitmapFactory.decodeFile(logoFile().path) }.getOrNull()
        val logo = if (own != null) Art.cutout(own).also { own.recycle() } else ctx.assets.open("web/logo.png").use { BitmapFactory.decodeStream(it) }
        val s = minOf(900f / logo.width, 440f / logo.height); val w = logo.width * s; val h = logo.height * s
        cv.drawBitmap(logo, null, RectF(512f - w / 2, 256f - h / 2, 512f + w / 2, 256f + h / 2), p); logo.recycle()
        return b
    }

    /** The front of the puzzle card: pictures and letters with a plus between them. */
    private fun face(parts: List<String>): Bitmap {
        val b = Bitmap.createBitmap(1028, 600, Bitmap.Config.ARGB_8888); val cv = Canvas(b); cv.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textAlign = Paint.Align.CENTER
        val k = parts.size; val gap = 86f; val slot = minOf(400f, (1028f - 80f - (k - 1) * gap) / k); var x = (1028f - k * slot - (k - 1) * gap) / 2
        val src = Rect(); val dst = RectF(); val navy = 0xFF10143C.toInt()
        parts.forEachIndexed { i, t ->
            val pic = Puzzles.names.indexOf(t); val at = atlas
            if (pic >= 0 && at != null) { src.set(pic % 10 * 204, pic / 10 * 204, pic % 10 * 204 + 204, pic / 10 * 204 + 204); dst.set(x, 300f - slot / 2, x + slot, 300f + slot / 2); cv.drawBitmap(at, src, dst, p) }
            else { val s = t.uppercase(); p.color = navy; p.textSize = 290f; val w = p.measureText(s); if (w > slot) p.textSize = 290f * slot / w; cv.drawText(s, x + slot / 2, 300f - (p.descent() + p.ascent()) / 2, p) }
            x += slot
            if (i < k - 1) { p.color = 0xFF2E9BFF.toInt(); val c = x + gap / 2; cv.drawRoundRect(RectF(c - 28f, 291f, c + 28f, 309f), 9f, 9f, p); cv.drawRoundRect(RectF(c - 9f, 272f, c + 9f, 328f), 9f, 9f, p) }
            x += gap
        }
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
        val k = bb.getInt(0); count = IntArray(k) { bb.getInt(4 + it * 4) }; first = IntArray(k); for (i in 1 until k) first[i] = first[i - 1] + count[i - 1]
        bb.position(4 + k * 4)
        val id = IntArray(1); GLES20.glGenBuffers(1, id, 0); vbo = id[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, bb.remaining(), bb, GLES20.GL_STATIC_DRAW); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        val bg = ctx.assets.open("bg.jpg").use { BitmapFactory.decodeStream(it) }
        val pot = Bitmap.createScaledBitmap(bg, 2048, 1024, true); if (pot !== bg) bg.recycle()
        if (atlas == null) atlas = ctx.assets.open("atlas.jpg").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }) }
        texBg = texture(pot, false); texGlow = texture(Art.glow(), false); texRing = texture(Art.ring(), true); texBack = texture(back(), true)
        texFace = texture(face(hub.snap.parts), false); cardNo = hub.snap.cardNo
        if (!logoFile().exists()) fetchLogo()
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
    private fun floor(tex: Int, x: Float, z: Float, w: Float, h: Float, rot: Float = 0f) {
        Matrix.setIdentityM(q, 0); Matrix.translateM(q, 0, x, 0.002f, z); Matrix.scaleM(q, 0, w, 1f, h); if (rot != 0f) Matrix.rotateM(q, 0, rot, 0f, 1f, 0f); Matrix.multiplyMM(mvp, 0, vp, 0, q, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    /** Adds a card to this frame: standing on (x, y, z), turned by yaw, leaning by pitch. */
    private fun place(x: Float, y: Float, z: Float, yaw: Float, pitch: Float, sc: Float) {
        val m = mats[n++]; Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); Matrix.rotateM(m, 0, pitch, 1f, 0f, 0f); Matrix.scaleM(m, 0, sc, sc, sc)
    }
    private fun side(m: FloatArray, z: Float, w: Float) {
        System.arraycopy(m, 0, q, 0, 16); Matrix.translateM(q, 0, 0f, 0.7f, z); Matrix.rotateM(q, 0, 90f, 1f, 0f, 0f); Matrix.scaleM(q, 0, w, 1f, 1.26f)
        Matrix.multiplyMM(mvp, 0, vp, 0, q, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap
        val dt = if (last == 0L) 0f else minOf(0.1f, (now - last) / 1000f); last = now
        if (fresh) { fresh = false; fill(texBack, back(), true) }
        if (s.cardNo != cardNo) { cardNo = s.cardNo; dealAt = now; if (s.parts.isNotEmpty()) fill(texFace, face(s.parts), false) }
        val live = s.phase != 0; val shown = s.phase == 2 && s.step == 1
        val exit = if (s.phase == 3) 1f else if (shown) ((System.currentTimeMillis() - s.stepAt - 1900) / 900f).coerceIn(0f, 1f) else 0f
        val glowCol = if (s.phase == 3 && s.winner in 0..1) Art.COLORS[s.winner] and 0xFFFFFF else if (shown) (if (s.award in 0..1) Art.COLORS[s.award] and 0xFFFFFF else 0x8890A8) else 0x4A6CFF
        spin += dt * (if (s.phase == 3) 90f else if (shown) 60f else 22f)

        n = 0
        for (k in 0..5) place(-1.78f + k * 0.012f, 0f, -0.9f + k * 0.03f, 200f, 10f, 0.3f)
        for (c in 0..1) {
            val cnt = minOf(14, s.score[c] - (if (shown && s.award == c && exit < 1f) 1 else 0)); val sx = if (c == 0) -1.3f else 1.3f
            for (k in 0 until cnt) place(sx + ((k * 37) % 9 - 4) * 0.012f, k * 0.02f, 0.8f, 180f + ((k * 53) % 21 - 10), 78f, 0.3f)
        }
        var main = -1
        if (live && exit < 1f) {
            val t = ((now - dealAt) / 650f).coerceIn(0f, 1f); val e = t * t * (3f - 2f * t); val x = exit * exit * (3f - 2f * exit)
            val tx = if (s.award == 0) -1.3f else if (s.award == 1) 1.3f else 0f; val tz = if (s.award in 0..1) 0.8f else -2.4f
            val idle = if (t >= 1f && exit == 0f) 1f else 0f
            val yaw = 200f * (1f - e) + 180f * x + idle * 2.5f * sin(now / 900.0).toFloat()
            val pitch = -8f * cos(Math.toRadians(yaw.toDouble())).toFloat() * (1f - x) + 78f * x
            val lift = 0.35f * sin(Math.PI * t).toFloat() + 0.45f * sin(Math.PI * x).toFloat() + idle * 0.015f * sin(now / 600.0).toFloat()
            val px = -1.72f + 1.72f * e; val pz = -0.7f + 0.8f * e
            main = n; place(px + (tx - px) * x, lift, pz + (tz - pz) * x, yaw, pitch, (0.3f + 0.7f * e) * (1f - 0.7f * x))
        }

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        useFlat(false); GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 0.8f, 0.8f, 0.8f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.8f); floor(texGlow, 0f, 0.2f, 6.4f, 2.6f)
        tint(glowCol, 0.7f + 0.1f * sin(now / 500.0).toFloat()); floor(texGlow, 0f, 0.15f, 4.4f, 1.9f)
        tint(glowCol, 0.55f); floor(texRing, 0f, 0.15f, 3.7f, 1.7f, spin)
        tint(0xB04DFF, 0.5f); floor(texGlow, -1.72f, -0.8f, 1.3f, 0.9f)
        for (c in 0..1) { val hot = (shown && s.award == c) || s.winner == c; tint(Art.COLORS[c] and 0xFFFFFF, if (hot) 0.85f + 0.15f * sin(now / 150.0).toFloat() else 0.4f); floor(texGlow, if (c == 0) -1.3f else 1.3f, 0.62f, 1.25f, 0.95f) }

        useLit()
        for (i in 0 until n) {
            val rgb = if (i == main) 0x49B8FF else 0x3A2FB0
            GLES20.glUniformMatrix4fv(lM, 1, false, mats[i], 0); GLES20.glUniform3f(lCol, (rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f); GLES20.glUniform4f(lMat, 1f, 0.8f, 1f, 1f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, first[0], count[0])
        }
        useFlat(true); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniform4f(uC, 1f, 1f, 1f, 1f)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBack); for (i in 0 until n) side(mats[i], -0.05f, -2.16f)
        if (main >= 0) { GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texFace); side(mats[main], 0.05f, 2.16f) }
    }
}

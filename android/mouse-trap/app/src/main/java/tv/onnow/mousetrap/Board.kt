package tv.onnow.mousetrap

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

/** Board is the square of half-size H on y = 0; +z comes toward the viewer. 32 spaces run clockwise from the near-left corner. */
object Cam {
    const val H = 1.2f; const val S = 2f * H / 9f
    fun vp(aspect: Float): FloatArray {
        val p = FloatArray(16); val v = FloatArray(16); val o = FloatArray(16)
        Matrix.perspectiveM(p, 0, 34f, aspect, 0.1f, 50f)
        val t = Math.toRadians(40.0); val d = 4.75f
        Matrix.setLookAtM(v, 0, 0f, d * sin(t).toFloat() + 0.22f, d * cos(t).toFloat() + 0.1f, 0f, 0.22f, 0.1f, 0f, 1f, 0f)
        Matrix.multiplyMM(o, 0, p, 0, v, 0); return o
    }
    fun tile(i: Int): FloatArray {
        val n = ((i % 32) + 32) % 32; val k = n % 8; val c = H - S / 2
        return when (n / 8) { 0 -> floatArrayOf(-c, c - k * S); 1 -> floatArrayOf(-c + k * S, -c); 2 -> floatArrayOf(c, -c + k * S); else -> floatArrayOf(c - k * S, c) }
    }
}

object Art {
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    fun board(): Bitmap {
        val n = 1024; val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF0B2A8C.toInt(); cv.drawRoundRect(RectF(0f, 0f, n.toFloat(), n.toFloat()), 46f, 46f, p)
        val ts = n / 9f
        p.shader = RadialGradient(n / 2f, n / 2f, n * 0.5f, 0xFF2A63D8.toInt(), 0xFF0C2478.toInt(), Shader.TileMode.CLAMP)
        cv.drawRoundRect(RectF(ts + 6, ts + 6, n - ts - 6, n - ts - 6), 30f, 30f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = 0x66FFFFFF
        cv.drawRoundRect(RectF(ts + 18, ts + 18, n - ts - 18, n - ts - 18), 24f, 24f, p)
        p.color = 0x22FFFFFF; p.strokeWidth = 14f; for (r in intArrayOf(120, 210, 300)) cv.drawCircle(n / 2f, n / 2f, r.toFloat(), p)
        p.style = Paint.Style.FILL
        val plain = intArrayOf(0xFF4FC3F7.toInt(), 0xFF9CCC65.toInt(), 0xFFFFA726.toInt(), 0xFFBA68C8.toInt())
        for (i in 0 until 32) {
            val w = Cam.tile(i); val cx = (w[0] / Cam.H * 0.5f + 0.5f) * n; val cy = (w[1] / Cam.H * 0.5f + 0.5f) * n
            val r = RectF(cx - ts / 2 + 5, cy - ts / 2 + 5, cx + ts / 2 - 5, cy + ts / 2 - 5)
            val t = Tiles.type[i]
            val col = when (t) { Tiles.START -> 0xFF2ECC40.toInt(); Tiles.BUILD -> 0xFF1565C0.toInt(); Tiles.CHEESE -> 0xFFFFD21F.toInt(); Tiles.DANGER -> 0xFFE53935.toInt(); Tiles.AGAIN -> 0xFF7E3FF2.toInt(); else -> plain[i % 4] }
            p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, lighten(col), col, Shader.TileMode.CLAMP); cv.drawRoundRect(r, 16f, 16f, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = Color.WHITE; cv.drawRoundRect(r, 16f, 16f, p); p.style = Paint.Style.FILL
            when (t) {
                Tiles.START -> label(cv, "GO", cx, cy, 46f)
                Tiles.AGAIN -> { p.color = Color.WHITE; cv.drawRoundRect(RectF(cx - 26, cy - 26, cx + 26, cy + 26), 9f, 9f, p); p.color = 0xFF222222.toInt()
                    for (d in arrayOf(-13f to -13f, 13f to 13f, 0f to 0f, -13f to 13f, 13f to -13f)) cv.drawCircle(cx + d.first, cy + d.second, 5.5f, p) }
                Tiles.CHEESE -> { val w2 = Path(); w2.moveTo(cx - 32, cy + 22); w2.lineTo(cx + 32, cy + 22); w2.lineTo(cx + 32, cy - 8); w2.lineTo(cx - 6, cy - 26); w2.close()
                    p.color = 0xFFFF9800.toInt(); cv.drawPath(w2, p); p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFF7A4A00.toInt(); cv.drawPath(w2, p); p.style = Paint.Style.FILL
                    p.color = 0xFFB86A00.toInt(); cv.drawCircle(cx + 8, cy + 6, 6f, p); cv.drawCircle(cx - 12, cy + 12, 4.5f, p); cv.drawCircle(cx + 22, cy + 13, 3.5f, p) }
                Tiles.BUILD -> { p.color = Color.WHITE; for (a in 0 until 8) { cv.save(); cv.rotate(a * 45f, cx, cy); cv.drawRoundRect(RectF(cx - 8, cy - 34, cx + 8, cy - 18), 3f, 3f, p); cv.restore() }
                    cv.drawCircle(cx, cy, 24f, p); p.color = 0xFF1565C0.toInt(); cv.drawCircle(cx, cy, 10f, p) }
                Tiles.DANGER -> { p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = Color.WHITE
                    cv.drawArc(RectF(cx - 28, cy - 30, cx + 28, cy + 26), 180f, 180f, false, p); cv.drawLine(cx - 30, cy + 24, cx + 30, cy + 24, p)
                    for (x in intArrayOf(-28, -14, 0, 14, 28)) cv.drawLine(cx + x, cy - (if (abs(x) == 28) 2 else if (x == 0) 30 else 24), cx + x, cy + 24f, p); p.style = Paint.Style.FILL }
            }
        }
        return b
    }
    private fun lighten(c: Int) = Color.rgb(minOf(255, Color.red(c) + 50), minOf(255, Color.green(c) + 50), minOf(255, Color.blue(c) + 50))
    private fun label(cv: Canvas, s: String, x: Float, y: Float, size: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); p.typeface = bold; p.textSize = size; p.textAlign = Paint.Align.CENTER; val by = y - (p.descent() + p.ascent()) / 2
        p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.color = 0xFF0A4A14.toInt(); cv.drawText(s, x, by, p); p.style = Paint.Style.FILL; p.color = Color.WHITE; cv.drawText(s, x, by, p)
    }
    fun dice(): Bitmap {
        val b = Bitmap.createBitmap(1024, 128, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val pips = arrayOf(intArrayOf(4), intArrayOf(0, 8), intArrayOf(0, 4, 8), intArrayOf(0, 2, 6, 8), intArrayOf(0, 2, 4, 6, 8), intArrayOf(0, 2, 3, 5, 6, 8))
        for (f in 0..5) { val x = f * 128f
            p.shader = LinearGradient(x, 0f, x + 128, 128f, Color.WHITE, 0xFFCBD3E8.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(RectF(x + 6, 6f, x + 122, 122f), 24f, 24f, p); p.shader = null
            p.color = 0xFF151515.toInt(); for (k in pips[f]) cv.drawCircle(x + 34 + (k % 3) * 30, 34f + (k / 3) * 30, 11f, p) }
        return b
    }
    fun glow(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(64f, 64f, 64f, intArrayOf(Color.WHITE, 0x99FFFFFF.toInt(), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawRect(0f, 0f, 128f, 128f, p); return b
    }
}

class Board(private val ctx: Context, private val hub: Hub) : GLSurfaceView.Renderer {
    private class Anim(val e: Ev, val dur: Long)
    private class Spr(val tex: Int, val uv: FloatArray, val x: Float, val y: Float, val z: Float, val size: Float, val a: Float, val h: Float = size, val key: Float = z)

    private var prog = 0; private var uM = 0; private var uUv = 0; private var uC = 0; private var aP = 0
    private var texBg = 0; private var texBoard = 0; private var texSpr = 0; private var texDice = 0; private var texGlow = 0
    private var vp = FloatArray(16); private val m = FloatArray(16); private val mvp = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)); position(0) }
    private val full = floatArrayOf(0f, 0f, 1f, 1f)
    private val queue = ArrayDeque<Anim>(); private var cur: Anim? = null; private var curAt = 0L
    private val pos = IntArray(4); private val caged = BooleanArray(4); private var built = 0
    private val rnd = java.util.Random()
    // where each trap piece stands: x, z, size, hover height
    // The trap is one connected machine painted as a single picture standing across the middle of the board; it is built left to right in five sections, then the cage goes on its post.
    private val MX = 0f; private val MZ = 0.5f; private val MW = 1.8f; private val MH = 1.8f * 680f / 1224f
    private val cuts = floatArrayOf(0f, 0.229f, 0.408f, 0.613f, 0.809f, 1f)
    private val small = arrayOf(floatArrayOf(.306f, .431f), floatArrayOf(.36f, .62f), floatArrayOf(.413f, .551f), floatArrayOf(.523f, .36f), floatArrayOf(.629f, .43f))
    private val big = arrayOf(floatArrayOf(.784f, .574f), floatArrayOf(.788f, .397f), floatArrayOf(.809f, .162f), floatArrayOf(.89f, .2f), floatArrayOf(.938f, .3f))
    private var texMach = 0
    private fun along(path: Array<FloatArray>, f: Float): FloatArray {
        val s = (f * (path.size - 1)).coerceIn(0f, path.size - 1.001f); val i = s.toInt(); val g = s - i
        val u = path[i][0] + (path[i + 1][0] - path[i][0]) * g; val v = (path[i][1] + (path[i + 1][1] - path[i][1]) * g) * MH + 0.07f * abs(sin(g * Math.PI)).toFloat()
        return floatArrayOf(MX + (u - 0.5f) * MW, v * 0.97f, MZ - v * 0.242f)
    }

    private fun cell(c: Int) = floatArrayOf((c % 4) / 4f, (c / 4) / 4f, 0.25f, 0.25f)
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
        val bg = ctx.assets.open("bg.jpg").use { BitmapFactory.decodeStream(it) }
        val pot = Bitmap.createScaledBitmap(bg, 2048, 1024, true); if (pot !== bg) bg.recycle()
        texBg = texture(pot, false); texBoard = texture(Art.board(), true); texDice = texture(Art.dice(), false); texGlow = texture(Art.glow(), false)
        texMach = texture(ctx.assets.open("machine.png").use { BitmapFactory.decodeStream(it) }, true)
        texSpr = texture(ctx.assets.open("sprites.png").use { BitmapFactory.decodeStream(it) }, true)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }
    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { GLES20.glViewport(0, 0, width, height); vp = Cam.vp(width.toFloat() / maxOf(1, height)) }

    private fun tint(rgb: Int, a: Float) = GLES20.glUniform4f(uC, (rgb shr 16 and 255) / 255f * a, (rgb shr 8 and 255) / 255f * a, (rgb and 255) / 255f * a, a)
    private fun draw(tex: Int, uv: FloatArray) {
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform4fv(uUv, 1, uv, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun flat(tex: Int, uv: FloatArray, x: Float, z: Float, w: Float, h: Float) { Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, 0.002f, z); Matrix.scaleM(m, 0, w, 1f, h); draw(tex, uv) }
    private fun stand(s: Spr) {
        tint(0xFFFFFF, s.a); Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, s.x, s.y, s.z); Matrix.rotateM(m, 0, 76f, 1f, 0f, 0f)
        Matrix.translateM(m, 0, 0f, 0f, -s.h / 2); Matrix.scaleM(m, 0, s.size, 1f, s.h); draw(s.tex, s.uv)
    }

    private fun spot(seat: Int, n: Int, tile: Float): FloatArray {
        val a = Cam.tile(tile.toInt()); val b = Cam.tile(tile.toInt() + 1); val f = tile - tile.toInt()
        return floatArrayOf(a[0] + (b[0] - a[0]) * f + (seat - (n - 1) / 2f) * 0.055f, a[1] + (b[1] - a[1]) * f + (seat % 2) * 0.05f - 0.025f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = android.os.SystemClock.uptimeMillis(); val s = hub.snap; val n = s.seats.size
        while (true) { val e = hub.events.poll() ?: break
            when (e) {
                is Ev.Reset -> { queue.clear(); cur = null; built = 0; java.util.Arrays.fill(pos, 0); java.util.Arrays.fill(caged, false) }
                is Ev.Roll -> queue.addLast(Anim(e, 1400)); is Ev.Move -> queue.addLast(Anim(e, e.steps * 230L)); is Ev.Jump -> queue.addLast(Anim(e, 800))
                is Ev.Build -> queue.addLast(Anim(e, 1300)); is Ev.Trap -> queue.addLast(Anim(e, 6300)); else -> {}
            } }
        var c = cur
        if (c != null && now - curAt >= c.dur) {
            when (val e = c.e) { is Ev.Move -> pos[e.seat] = (e.from + e.steps) % 32; is Ev.Jump -> pos[e.seat] = e.to; is Ev.Build -> built = e.part + 1; is Ev.Trap -> e.caught.forEach { caged[it] = true }; else -> {} }
            cur = null; c = null
        }
        if (c == null && queue.isNotEmpty()) { c = queue.removeFirst(); cur = c; curAt = now; (c.e as? Ev.Build)?.let { built = it.part + 1 } }
        if (c == null) { built = if (s.phase == 0) Tiles.PARTS else s.built; for (i in 0 until minOf(4, n)) { pos[i] = s.seats[i].pos; caged[i] = !s.seats[i].alive } }
        val t = if (c == null) 0f else ((now - curAt).toFloat() / c.dur).coerceIn(0f, 1f)
        val e = c?.e

        GLES20.glUseProgram(prog); GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glEnableVertexAttribArray(aP); GLES20.glVertexAttribPointer(aP, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDisable(GLES20.GL_BLEND)
        java.util.Arrays.fill(mvp, 0f); mvp[0] = 2f; mvp[9] = -2f; mvp[15] = 1f
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBg); GLES20.glUniform4fv(uUv, 1, full, 0); GLES20.glUniformMatrix4fv(uM, 1, false, mvp, 0); GLES20.glUniform4f(uC, 1f, 1f, 1f, 1f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        tint(0, 0.6f); flat(texGlow, full, 0f, 0.12f, Cam.H * 2.9f, Cam.H * 2.9f)
        tint(0xFFFFFF, 1f); flat(texBoard, full, 0f, 0f, Cam.H * 2, Cam.H * 2)
        if (s.phase == 1 && s.turn < n && (e !is Ev.Move || e.seat != s.turn)) { val w = Cam.tile(pos[s.turn]); tint(0xFFE24A, 0.55f + 0.25f * sin(now / 240.0).toFloat()); flat(texGlow, full, w[0], w[1], Cam.S * 2.2f, Cam.S * 2.2f) }

        val list = ArrayList<Spr>()
        val trapT = if (e is Ev.Trap) t * 6300f else -1f
        for (k in 0 until minOf(built, 5)) {
            val u0 = cuts[k]; val u1 = cuts[k + 1]; var f = 1f; var drop = 0f
            if (e is Ev.Build && e.part == k) { val u = minOf(1f, t * 2.2f); f = u * (1f + 0.25f * sin(u * Math.PI).toFloat()); drop = (1f - u) * 0.8f }
            if (f > 0.02f) list += Spr(texMach, floatArrayOf(u0, 0f, u1 - u0, 1f), MX + ((u0 + u1) / 2 - 0.5f) * MW, drop, MZ, (u1 - u0) * MW * f, 1f, MH * f)
        }
        if (built > 5 && (trapT >= 0f || caged.none { it })) {
            var x = MX + (0.938f - 0.5f) * MW; var y = 0.656f; var z = MZ - 0.164f; var size = 0.32f; var key = MZ + 0.01f
            if (e is Ev.Build && e.part == 5) { val u = minOf(1f, t * 2.2f); size *= u; y += (1f - u) * 0.6f }
            if (trapT > 4000f) { val tr = e as Ev.Trap; val who = (tr.caught + tr.missed).firstOrNull() ?: 0; val w = spot(who, n, pos[who].toFloat())
                val d = ((trapT - 4000f) / 700f).coerceIn(0f, 1f); val back = if (tr.caught.isEmpty()) ((trapT - 5200f) / 900f).coerceIn(0f, 1f) else 0f; val g = d * d * (1f - back)
                x += (w[0] - x) * g; z += (w[1] + 0.02f - z) * g; y *= 1f - g; size += 0.16f * g; key = 9f }
            if (size > 0.01f) list += Spr(texSpr, cell(5), x, y, z, size, 1f, size, key)
        }
        for (i in 0 until minOf(4, n)) {
            val v = s.seats[i]; var tile = pos[i].toFloat(); var y = 0f; var w: FloatArray
            if (e is Ev.Move && e.seat == i) { tile = e.from + e.steps * t; y = 0.13f * abs(sin(tile * Math.PI)).toFloat(); w = spot(i, n, tile) }
            else if (e is Ev.Jump && e.seat == i) { val a = spot(i, n, tile); val b = spot(i, n, e.to.toFloat()); val g = t * t * (3 - 2 * t); w = floatArrayOf(a[0] + (b[0] - a[0]) * g, a[1] + (b[1] - a[1]) * g); y = 0.7f * sin(Math.PI * t).toFloat() }
            else w = spot(i, n, tile)
            list += Spr(texGlow, full, w[0], -0.05f, w[1] + 0.03f, 0.001f, 0f)
            list += Spr(texSpr, cell(6 + v.color.coerceIn(0, 3)), w[0], y, w[1], 0.36f, if (caged[i]) 0.75f else 1f)
            if (caged[i]) list += Spr(texSpr, cell(5), w[0], 0f, w[1] + 0.02f, 0.46f, 1f)
        }
        list.sortBy { it.key }
        for (sp in list) { if (sp.size < 0.01f) { tint(0, 0.45f); flat(texGlow, full, sp.x, sp.z - 0.03f, 0.3f, 0.18f) } else stand(sp) }

        if (trapT in 0f..4000f) {
            val first = trapT < 2000f; val w = if (first) along(small, trapT / 2000f) else along(big, (trapT - 2000f) / 2000f); val sz = if (first) 0.07f else 0.13f
            tint(0xFFE9A0, 0.9f); stand(Spr(texGlow, full, w[0], w[1] - sz * 0.5f, w[2], sz * 2.4f, 0.55f))
            stand(Spr(texGlow, full, w[0], w[1] - sz * 0.25f, w[2], sz, 1f))
        }
        if (e is Ev.Roll) {
            val face = if (t < 0.6f) 1 + rnd.nextInt(6) else e.n; val drop = if (t < 0.6f) abs(cos(t * 9.0)).toFloat() * (0.6f - t) * 1.6f else 0f
            tint(0, 0.4f); flat(texGlow, full, 0f, 0.82f, 0.6f, 0.4f)
            stand(Spr(texDice, floatArrayOf((face - 1) * 0.125f, 0f, 0.125f, 1f), 0f, 0.25f + drop, 0.82f, if (t < 0.6f) 0.5f else 0.62f, 1f))
        }
    }
}

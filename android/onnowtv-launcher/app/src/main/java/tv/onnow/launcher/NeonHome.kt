package tv.onnow.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.View
import tv.onnow.launcher.data.NotificationRemote
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

/** The new-look home screen: one canvas, drawn at a 1920-wide scale like Games Night. Big hero on top, one row of tiles below. */
class NeonHome(ctx: Context) : View(ctx) {
    companion object { const val TW = 372f; const val TH = 209f; const val GAP = 24f; val BAR = listOf("boost" to "Boost", "vpn" to "VPN", "speed" to "Speed Test", "remote" to "Phone Remote", "support" to "Support", "wifi" to "Wi-Fi") }
    var onOpen: (DockItem) -> Unit = {}
    var onAction: (String) -> Unit = {}
    /** 0 nothing to do, 1 needs installing, 2 has an update. */
    var stateOf: (DockItem) -> Int = { 0 }
    var online = true
        set(v) { if (v != field) { field = v; invalidate() } }
    var vpnOn = false
        set(v) { if (v != field) { field = v; invalidate() } }
    private var items = listOf<DockItem>(); private var states = IntArray(0); private var scale = FloatArray(0)
    private val tiles = HashMap<String, Bitmap>(); private val heroes = LinkedHashMap<String, Bitmap>(); private val loading = HashSet<String>()
    private var row = 1; private var col = 0; private var sel = 0; private var scroll = 0f
    private var shown: String? = null; private var prev: Bitmap? = null; private var fadeAt = 0L
    private val notes = ArrayList<Pair<NotificationRemote, () -> Unit>>(); private var noteImg: Bitmap? = null; private var noteImgFor: String? = null
    private val io = Executors.newSingleThreadExecutor()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val r = RectF(); private val mx = Matrix()
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); private val italic = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC); private val plain = Typeface.SANS_SERIF
    /** Opens a bundled file; the picture loads hand their result back through [ui]. */
    var open: (String) -> java.io.InputStream = { context.assets.open(it) }
    var ui: (() -> Unit) -> Unit = { f -> main.post(f) }
    var load: (String, (Bitmap?) -> Unit) -> Unit = { u, cb -> ImageLoader.loadBitmap(context, u, cb) }
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val logo: Bitmap? by lazy { try { open("neon/logo.png").use { BitmapFactory.decodeStream(it) } } catch (_: Throwable) { null } }
    private var bg: Bitmap? = null
    private val navy = 0xF0080A24.toInt(); private val soft = 0xFFB9C6FF.toInt(); private val blue = 0xFF2E9BFF.toInt(); private val cyan = 0xFF6FE0FF.toInt(); private val pink = 0xFFFF2E9A.toInt(); private val gold = 0xFFFFD34D.toInt()
    private val clock = SimpleDateFormat("h:mm a", Locale.getDefault()); private val day = SimpleDateFormat("EEE d MMM", Locale.getDefault())
    private val tick = object : Runnable { override fun run() { invalidate(); postDelayed(this, 20_000) } }

    init { isFocusable = true; isFocusableInTouchMode = true; setBackgroundColor(0xFF03040F.toInt()) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    fun setItems(list: List<DockItem>) {
        val keep = items.getOrNull(sel)?.key; items = list; scale = FloatArray(list.size) { 1f }; sel = list.indexOfFirst { it.key == keep }.coerceAtLeast(0)
        for (t in list) { val u = t.imageUrl ?: continue; if (u !in tiles) load(u) { b -> if (b != null) { tiles[u] = b; invalidate() } } }
        refresh()
    }
    /** Re-reads which tiles need an install or an update. */
    fun refresh() { states = IntArray(items.size) { try { stateOf(items[it]) } catch (_: Throwable) { 0 } }; invalidate() }
    fun home() { row = 1; sel = 0; requestFocus(); invalidate() }
    fun notify(n: NotificationRemote, onDismiss: () -> Unit) { notes += n to onDismiss; invalidate() }

    private fun art(key: String): String { val k = key.lowercase(); return when { "movie" in k -> "movies"; "sport" in k || "live" in k -> "sports"; "music" in k || "tune" in k -> "music"; "kid" in k -> "kids"; "google" in k -> "google"; "tube" in k -> "youtube"; "app" in k -> "apps"; "setting" in k -> "settings"; else -> "default" } }
    /** The hero for a tile: the picture uploaded in the admin panel when there is one, otherwise the built-in art. */
    private fun hero(t: DockItem): Bitmap? {
        val id = t.heroUrl?.takeIf { it.isNotBlank() } ?: "asset:${art(t.key)}"
        heroes[id]?.let { return it }
        if (loading.add(id)) {
            fun done(b: Bitmap?) { loading.remove(id); if (b != null) { heroes[id] = b; while (heroes.size > 5) heroes.remove(heroes.keys.first { it != id }); invalidate() } }
            if (id.startsWith("asset:")) io.execute { val b = try { open("hero/${id.drop(6)}.jpg").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }) } } catch (_: Throwable) { null }; ui { done(b) } }
            else load(id) { b -> if (b != null) done(b) else { loading.remove(id); val f = "asset:${art(t.key)}"; if (f !in heroes) io.execute { val a = try { open("hero/${f.drop(6)}.jpg").use { BitmapFactory.decodeStream(it) } } catch (_: Throwable) { null }; ui { if (a != null) { heroes[id] = a; invalidate() } } } else { heroes[id] = heroes[f]!!; invalidate() } } }
        }
        return null
    }

    fun owns(code: Int) = code in intArrayOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)
    /** Returns true when the key was used. */
    fun key(code: Int): Boolean {
        if (!owns(code)) return false
        if (notes.isNotEmpty()) { if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_BACK) { notes.removeAt(0).second(); noteImg = null; noteImgFor = null }; invalidate(); return true }
        when (code) {
            KeyEvent.KEYCODE_BACK -> { row = 1 }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { val d = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (row == 0) col = (col + d).coerceIn(0, BAR.size - 1) else if (items.isNotEmpty()) sel = (sel + d).coerceIn(0, items.size - 1) }
            KeyEvent.KEYCODE_DPAD_UP -> row = 0
            KeyEvent.KEYCODE_DPAD_DOWN -> row = 1
            else -> if (row == 0) onAction(BAR[col].first) else items.getOrNull(sel)?.let(onOpen)
        }
        invalidate(); return true
    }

    private fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT, max: Float = 0f, face: Typeface = bold) {
        p.shader = null; p.style = Paint.Style.FILL; p.typeface = face; p.textSize = size; p.color = color; p.textAlign = align
        var t = s
        if (max > 0f) while (t.length > 1 && p.measureText(t) > max) t = t.dropLast(2) + "…"
        cv.drawText(t, x, y - (p.descent() + p.ascent()) / 2, p)
    }
    private fun wrap(s: String, size: Float, max: Float, lines: Int, face: Typeface = plain): List<String> {
        p.typeface = face; p.textSize = size; val out = ArrayList<String>(); var line = ""
        for (w in s.replace("\n", " ").split(" ").filter { it.isNotEmpty() }) { val t = if (line.isEmpty()) w else "$line $w"; if (p.measureText(t) > max && line.isNotEmpty()) { out += line; line = w } else line = t }
        if (line.isNotEmpty()) out += line
        return if (out.size > lines) out.take(lines - 1) + (out[lines - 1].trimEnd('.', ',') + "…") else out
    }
    private fun neon(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float, fill: Int, line: Int, sw: Float = 4f) {
        p.shader = null; r.set(l - 6, t - 6, rt + 6, b + 6); p.style = Paint.Style.STROKE; p.strokeWidth = 12f; p.color = (line and 0xFFFFFF) or 0x44000000; cv.drawRoundRect(r, rad + 6, rad + 6, p)
        r.set(l, t, rt, b)
        if (fill != 0) { p.style = Paint.Style.FILL; p.color = fill; cv.drawRoundRect(r, rad, rad, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = line; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
    }
    /** Fills the box with the picture, cropping the overflow, with rounded corners. */
    private fun picture(cv: Canvas, b: Bitmap, l: Float, t: Float, w: Float, h: Float, rad: Float, alpha: Int = 255) {
        val k = maxOf(w / b.width, h / b.height); mx.setScale(k, k); mx.postTranslate(l + (w - b.width * k) / 2, t + (h - b.height * k) / 2)
        val s = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); s.setLocalMatrix(mx)
        p.style = Paint.Style.FILL; p.color = Color.WHITE; p.alpha = alpha; p.shader = s; r.set(l, t, l + w, t + h); cv.drawRoundRect(r, rad, rad, p); p.shader = null; p.alpha = 255
    }
    private fun accent(t: DockItem?, i: Int): Int = try { Color.parseColor(t?.accent) or 0xFF000000.toInt() } catch (_: Throwable) { if (i % 2 == 0) blue else pink }
    private fun clean(s: String?) = s?.trim()?.takeIf { it.isNotEmpty() && it != "." && it != "None" }
    private fun tile(cv: Canvas, i: Int, x: Float, y: Float) {
        val t = items[i]; val s = scale[i]; val w = TW * s; val h = TH * s; val l = x - (w - TW) / 2; val tp = y - (h - TH) / 2; val on = row == 1 && i == sel
        val b = t.imageUrl?.let { tiles[it] }
        if (b != null) picture(cv, b, l, tp, w, h, 26f) else { p.shader = LinearGradient(l, tp, l + w, tp + h, 0xFF16206A.toInt(), 0xFF080A24.toInt(), Shader.TileMode.CLAMP); r.set(l, tp, l + w, tp + h); cv.drawRoundRect(r, 26f, 26f, p); p.shader = null
            text(cv, clean(t.label) ?: clean(t.heading) ?: t.key, l + w / 2, tp + h / 2, 36f * s, Color.WHITE, Paint.Align.CENTER, w - 40f) }
        if (on) neon(cv, l, tp, l + w, tp + h, 26f, 0, Color.WHITE, 6f) else neon(cv, l, tp, l + w, tp + h, 26f, 0, accent(t, i), 3f)
        val st = states.getOrElse(i) { 0 }
        if (st != 0) { neon(cv, l + w - 176f, tp + 14f, l + w - 14f, tp + 58f, 22f, 0xF0241A04.toInt(), gold, 3f); text(cv, if (st == 1) "INSTALL" else "UPDATE", l + w - 95f, tp + 36f, 22f, gold, Paint.Align.CENTER) }
    }
    private fun backdrop(): Bitmap {
        val b = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val q = Paint(Paint.ANTI_ALIAS_FLAG)
        q.shader = LinearGradient(0f, 0f, 0f, 540f, 0xFF080B2C.toInt(), 0xFF03040F.toInt(), Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 960f, 540f, q)
        for ((x, y, rad, c) in listOf(listOf(120f, 40f, 420f, 0x552060FF), listOf(250f, 560f, 380f, 0x66FF2E9A), listOf(560f, 580f, 360f, 0x554A6CFF), listOf(860f, 570f, 340f, 0x55FF8A1E), listOf(900f, 20f, 300f, 0x44B04DFF))) {
            q.shader = RadialGradient(x as Float, y as Float, rad as Float, (c as Int), 0, Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 960f, 540f, q) }
        return b
    }
    private fun popup(cv: Canvas, H: Float) {
        val n = notes[0].first; p.shader = null; p.color = 0xD9040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p)
        val url = n.imageUrl?.takeIf { it.isNotBlank() }
        if (url != null && noteImgFor != n.id) { noteImgFor = n.id; load(url) { b -> if (b != null && noteImgFor == n.id) { noteImg = b; invalidate() } } }
        val img = noteImg; val body = if (n.body.isBlank()) emptyList() else wrap(n.body, 30f, 1000f, 5)
        val ih = if (img != null) minOf(500f, 1040f * img.height / img.width) else 0f; val iw = if (img != null) ih * img.width / img.height else 0f
        val h = 60f + (if (ih > 0) ih + 36f else 0f) + 64f + body.size * 44f + 130f; val t = (H - h) / 2
        neon(cv, 380f, t, 1540f, t + h, 46f, navy, cyan, 5f); var y = t + 60f
        if (img != null) { picture(cv, img, 960f - iw / 2, y - 20f, iw, ih, 24f); y += ih + 36f }
        text(cv, n.title, 960f, y + 6f, 46f, Color.WHITE, Paint.Align.CENTER, 1080f, italic); y += 64f
        for (line in body) { text(cv, line, 960f, y, 30f, soft, Paint.Align.CENTER, face = plain); y += 44f }
        neon(cv, 840f, t + h - 104f, 1080f, t + h - 36f, 34f, 0xFF1450D0.toInt(), Color.WHITE, 5f); text(cv, "OK", 960f, t + h - 70f, 32f, Color.WHITE, Paint.Align.CENTER)
        if (notes.size > 1) text(cv, "${notes.size - 1} more", 1500f, t + h - 70f, 22f, soft, Paint.Align.RIGHT)
    }

    override fun onDraw(cv: Canvas) {
        val now = System.currentTimeMillis(); val k = (if (width > 0) width else 1920) / 1920f; cv.save(); cv.scale(k, k); val H = (if (height > 0) height else 1080) / k; val n = items.size
        val back = bg ?: backdrop().also { bg = it }
        r.set(0f, 0f, 1920f, H); p.shader = null; cv.drawBitmap(back, null, r, p)
        var moving = false
        for (i in 0 until n) { val to = if (row == 1 && i == sel) 1.08f else 1f; if (abs(to - scale[i]) > 0.002f) { scale[i] += (to - scale[i]) * 0.3f; moving = true } else scale[i] = to }
        val want = if (n <= 4) 0f else (sel - 1.5f).coerceIn(0f, n - 4.75f) * (TW + GAP); if (abs(want - scroll) > 0.5f) { scroll += (want - scroll) * 0.25f; moving = true } else scroll = want

        // Top bar: logo, quick buttons, clock.
        val lg = logo
        if (lg != null) { val lh = 104f; r.set(40f, 14f, 40f + lh * lg.width / lg.height, 14f + lh); cv.drawBitmap(lg, null, r, p) } else text(cv, "ON NOW TV V2", 44f, 66f, 44f, cyan, face = italic)
        var x = 1890f; val d = Date(now); p.typeface = bold; p.textSize = 40f; val cw = p.measureText(clock.format(d))
        text(cv, clock.format(d), x, 52f, 40f, Color.WHITE, Paint.Align.RIGHT); text(cv, day.format(d), x, 92f, 22f, soft, Paint.Align.RIGHT); x -= maxOf(cw, 150f) + 36f
        for (i in BAR.indices.reversed()) { val (id, name) = BAR[i]; p.typeface = bold; p.textSize = 26f; val dot = id == "vpn" || id == "wifi"; val w = p.measureText(name) + 56f + (if (dot) 30f else 0f); val on = row == 0 && col == i
            neon(cv, x - w, 36f, x, 98f, 31f, if (on) 0xFF10308A.toInt() else 0x99080A24.toInt(), if (on) Color.WHITE else 0xFF3A56C8.toInt(), if (on) 5f else 3f)
            text(cv, name, x - w + 28f, 67f, 26f, Color.WHITE)
            if (dot) { p.color = if ((id == "vpn" && vpnOn) || (id == "wifi" && online)) 0xFF3CF07A.toInt() else if (id == "wifi") 0xFFFF4A55.toInt() else 0xFF5A6488.toInt(); cv.drawCircle(x - 34f, 67f, 9f, p) }
            x -= w + 16f }

        // Hero for the highlighted tile.
        val cur = items.getOrNull(sel); val hb = cur?.let { hero(it) }; val id = cur?.key
        if (id != shown && hb != null) { prev = shown?.let { s -> items.firstOrNull { it.key == s }?.let { hero(it) } }; shown = id; fadeAt = now }
        val fade = ((now - fadeAt) / 260f).coerceIn(0f, 1f); if (fade < 1f) moving = true
        val showing = items.firstOrNull { it.key == shown }?.let { hero(it) } ?: hb
        r.set(30f, 135f, 1890f, 610f); p.shader = null; p.color = 0xFF080A24.toInt(); cv.drawRoundRect(r, 40f, 40f, p)
        if (fade < 1f) prev?.let { picture(cv, it, 30f, 135f, 1860f, 475f, 40f) }
        if (showing != null) picture(cv, showing, 30f, 135f, 1860f, 475f, 40f, (fade * 255).toInt())
        p.shader = LinearGradient(30f, 0f, 1150f, 0f, intArrayOf(0xF2060822.toInt(), 0xCC060822.toInt(), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP); r.set(30f, 135f, 1890f, 610f); cv.drawRoundRect(r, 40f, 40f, p); p.shader = null
        val ac = accent(cur, sel); neon(cv, 30f, 135f, 1890f, 610f, 40f, 0, ac, 4f)
        if (cur != null) {
            val head = clean(cur.heading) ?: clean(cur.label) ?: cur.key.replaceFirstChar { it.uppercase() }; val sub = clean(cur.subheading) ?: clean(cur.sub); val desc = clean(cur.description)?.let { wrap(it, 27f, 760f, 3) } ?: emptyList()
            val blockH = 84f + (if (sub != null) 52f else 0f) + desc.size * 40f + 110f; var y = 372f - blockH / 2 + 42f
            text(cv, head, 96f, y, 76f, Color.WHITE, max = 900f, face = italic); y += 76f
            if (sub != null) { text(cv, sub, 98f, y, 32f, ac, max = 860f); y += 54f }
            for (line in desc) { text(cv, line, 98f, y, 27f, 0xFFD8E2FF.toInt(), face = plain); y += 40f }
            val st = states.getOrElse(sel) { 0 }; val label = if (st == 1) "⬇  INSTALL" else if (st == 2) "↻  UPDATE" else "▶  ${(clean(cur.ctaLabel) ?: "OPEN").uppercase()}"
            p.typeface = bold; p.textSize = 30f; val bw = p.measureText(label) + 90f; y += 26f
            neon(cv, 96f, y - 36f, 96f + bw, y + 36f, 36f, if (st != 0) 0xFF8A5A0A.toInt() else 0xFF1450D0.toInt(), if (st != 0) gold else cyan, 4f); text(cv, label, 96f + bw / 2, y, 30f, Color.WHITE, Paint.Align.CENTER)
        } else text(cv, if (online) "Loading your apps…" else "Connect this box to Wi-Fi", 96f, 372f, 48f, Color.WHITE, face = italic)

        // The tile row.
        text(cv, "Your Apps", 52f, 668f, 44f); if (n > 0) text(cv, "${sel + 1} / $n", 318f, 672f, 26f, soft)
        cv.save(); cv.clipRect(0f, 690f, 1920f, 975f)
        for (i in 0 until n) if (i != sel) tile(cv, i, 40f + i * (TW + GAP) - scroll, 730f)
        if (n > 0) tile(cv, sel, 40f + sel * (TW + GAP) - scroll, 730f); cv.restore()
        text(cv, "◀ ▶   Browse        OK   Open        ▲   Boost, VPN, Speed Test, Remote, Support, Wi-Fi", 52f, H - 56f, 26f, soft)
        if (notes.isNotEmpty()) popup(cv, H)
        cv.restore()
        if (moving) postInvalidateOnAnimation()
    }
}

package tv.onnow.gamesnight

import android.content.Context
import android.graphics.*
import android.view.KeyEvent
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.math.abs

class GameInfo(val slug: String, val title: String, val pkg: String, val ports: IntArray)

/** The home screen: hero banner, the room code, and the game library. Drawn on a 1920 x 1080 grid. */
class Home(ctx: Context, private val hub: Hub) : View(ctx) {
    companion object {
        /** The owner's Games Night logo. Fetched once and kept on the box. */
        /** Retro Gaming lives on the top bar, not among the board-game tiles. */
        val RETRO = GameInfo("retro", "Retro Gaming", "tv.onnow.retro", intArrayOf(8422, 8423, 8424))
        const val LOGO = "https://customer-assets-jt897jd0.emergentagent.net/job_rebrand-app-5/artifacts/4ac6e4084e774d08_file_00000000378881fa8283fcdba8042b65.png"
        val GAMES = listOf(
            GameInfo("monopoly", "Monopoly", "tv.onnow.monopoly", intArrayOf(8152, 8153, 8154, 8951, 9144)),
            GameInfo("party", "UNO", "tv.onnow.party", intArrayOf(8080, 8081, 8082, 8888, 9090)),
            GameInfo("ludo", "Ludo", "tv.onnow.ludo", intArrayOf(8102, 8103, 8104, 8901, 9094)),
            GameInfo("fivesec", "5 Second Rule", "tv.onnow.fivesecond", intArrayOf(8096, 8097, 8098, 8900, 9093)),
            GameInfo("mousetrap", "Mouse Trap", "tv.onnow.mousetrap", intArrayOf(8090, 8091, 8092, 8898, 9091)),
            GameInfo("connect4", "Connect 4", "tv.onnow.connect4", intArrayOf(8162, 8163, 8164)),
            GameInfo("trivia", "Trivial Pursuit", "tv.onnow.trivia", intArrayOf(8192, 8193, 8194)),
            GameInfo("draw", "Pictionary", "tv.onnow.draw", intArrayOf(8182, 8183, 8184)),
            GameInfo("wheel", "Wheel of Fortune", "tv.onnow.wheel", intArrayOf(8222, 8223, 8224)),
            GameInfo("logo", "Logo Game", "tv.onnow.logo", intArrayOf(8232, 8233, 8234)),
            GameInfo("tapple", "Tapple", "tv.onnow.tapple", intArrayOf(8242, 8243, 8244)),
            GameInfo("yahtzee", "Yahtzee", "tv.onnow.yahtzee", intArrayOf(8172, 8173, 8174)),
            GameInfo("decodables", "Decodables", "tv.onnow.decodables", intArrayOf(8142, 8143, 8144, 8941, 9134)),
            GameInfo("guesswho", "Guess Who?", "tv.onnow.guesswho", intArrayOf(8122, 8123, 8124, 8921, 9114)),
            GameInfo("battleships", "Battleship", "tv.onnow.battleships", intArrayOf(8132, 8133, 8134, 8931, 9124)),
            GameInfo("snakes", "Snakes & Ladders", "tv.onnow.snakes", intArrayOf(8112, 8113, 8114, 8911, 9104)),
            GameInfo("chess", "Chess", "tv.onnow.chess", intArrayOf(8093, 8094, 8095, 8899, 9092)),
            GameInfo("draughts", "Draughts", "tv.onnow.draughts", intArrayOf(8212, 8213, 8214)),
            GameInfo("trumps", "Top Trumps", "tv.onnow.trumps", intArrayOf(8282, 8283, 8284)),
            GameInfo("scrabble", "Scrabble", "tv.onnow.scrabble", intArrayOf(8322, 8323, 8324)),
            GameInfo("scatter", "Scattergories", "tv.onnow.scatter", intArrayOf(8302, 8303, 8304)),
            GameInfo("deal", "Deal or No Deal", "tv.onnow.deal", intArrayOf(8312, 8313, 8314)),
            GameInfo("hangman", "Hangman", "tv.onnow.hangman", intArrayOf(8292, 8293, 8294)),
            GameInfo("bingo", "Bingo", "tv.onnow.bingo", intArrayOf(8332, 8333, 8334)),
            GameInfo("million", "Who Wants to Be a Millionaire?", "tv.onnow.million", intArrayOf(8352, 8353, 8354)),
            GameInfo("trouble", "Trouble", "tv.onnow.trouble", intArrayOf(8362, 8363, 8364)),
            GameInfo("dominoes", "Dominoes", "tv.onnow.dominoes", intArrayOf(8342, 8343, 8344)),
            GameInfo("cluedo", "Cluedo", "tv.onnow.cluedo", intArrayOf(8252, 8253, 8254)),
            GameInfo("backgammon", "Backgammon", "tv.onnow.backgammon", intArrayOf(8262, 8263, 8264)),
            GameInfo("solitaire", "Solitaire", "tv.onnow.solitaire", intArrayOf(8272, 8273, 8274)))
        /** Behind the PIN: never listed in the family library. */
        val ADULT = listOf(
            GameInfo("cah", "Cards Against Humanity", "tv.onnow.cah", intArrayOf(8372, 8373, 8374)),
            GameInfo("tod", "Truth or Dare", "tv.onnow.tod", intArrayOf(8382, 8383, 8384)),
            GameInfo("meme", "What Do You Meme?", "tv.onnow.meme", intArrayOf(8392, 8393, 8394)),
            GameInfo("never", "Never Have I Ever", "tv.onnow.never", intArrayOf(8402, 8403, 8404)),
            GameInfo("five18", "5 Second Rule Uncensored", "tv.onnow.five18", intArrayOf(8412, 8413, 8414)))
        /** Hash of the owner's 8-digit code that clears a forgotten PIN. */
        const val RESET = "0011835aa19844ff0e7c00385a50bedcf32456b7164b4f41d43df986c751d5a4"
        fun sha(s: String) = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        const val TW = 354f; const val TH = 221f; const val GAP = 22f
    }
    var onLaunch: (GameInfo) -> Unit = {}
    var url: String? = null
        set(v) { if (v != field) { field = v; qr = v?.let { makeQr(it) }; invalidate() } }
    var logo: Bitmap? = null
        set(v) { field = v; invalidate() }
    private var qr: Bitmap? = null
    private var retroHot = false
    private var tab = 0; private var row = 2; private var col = 0; private var sel = 0; private var overlay = false
    private var note = ""; private var noteAt = 0L
    private val n = GAMES.size
    private val all = GAMES + ADULT
    private val scale = FloatArray(all.size) { 1f }; private var scroll = 0f
    private var mem: String? = null
    /** Where the hashed PIN is kept; the activity points these at the box's storage. */
    var loadPin: () -> String? = { mem }; var savePin: (String?) -> Unit = { mem = it }
    private var open = false; private var asel = 0
    /** 0 choose a PIN, 1 confirm it, 2 enter it, 3 the owner's reset code. */
    private var mode = 0; private var buf = ""; private var first = ""; private var pinMsg = ""; private var fails = 0; private var waitUntil = 0L; private var kr = 0; private var kc = 1
    private fun cur() = if (tab == 2) n + asel else sel
    private fun startPin() { mode = if (loadPin() == null) 0 else 2; buf = ""; first = ""; pinMsg = ""; kr = 0; kc = 1 }
    private fun setTab(t: Int) { if (t == tab) return; tab = t; open = false; if (t == 2) startPin() }
    /** Adults Only locks again whenever it is left. */
    fun lock() { if (tab == 2) { open = false; startPin(); row = 0; invalidate() } }
    private fun unlock() { open = true; fails = 0; buf = ""; row = 2; asel = 0 }
    private fun miss(s: String) { buf = ""; fails++; pinMsg = s; if (fails >= 5) { fails = 0; waitUntil = System.currentTimeMillis() + 30000; pinMsg = "Too many tries. Wait 30 seconds"; postInvalidateDelayed(30100) } }
    private fun digit(c: Char) {
        if (System.currentTimeMillis() < waitUntil) return
        val need = if (mode == 3) 8 else 4; if (buf.length >= need) return; buf += c; pinMsg = ""
        if (buf.length < need) return
        when (mode) {
            0 -> { first = buf; buf = ""; mode = 1 }
            1 -> if (buf == first) { savePin(sha("onnow-gn-pin:$buf")); unlock() } else { buf = ""; first = ""; mode = 0; pinMsg = "Those did not match. Start again" }
            2 -> if (sha("onnow-gn-pin:$buf") == loadPin()) unlock() else miss("Wrong PIN")
            else -> if (sha("onnow-gn-18:$buf") == RESET) { savePin(null); fails = 0; buf = ""; first = ""; mode = 0; pinMsg = "PIN cleared. Choose a new one" } else miss("That reset code is not right")
        }
    }
    private fun pinKey(code: Int): Boolean {
        when (code) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> digit('0' + (code - KeyEvent.KEYCODE_0))
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> digit('0' + (code - KeyEvent.KEYCODE_NUMPAD_0))
            KeyEvent.KEYCODE_DEL -> buf = buf.dropLast(1)
            KeyEvent.KEYCODE_BACK -> if (mode == 3) { mode = 2; buf = ""; pinMsg = "" } else { setTab(0); row = 2 }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (row == 0) { setTab(1); col = 1 } else kc = maxOf(0, kc - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (row == 1) kc = minOf(2, kc + 1)
            KeyEvent.KEYCODE_DPAD_UP -> if (row == 1) { if (kr == 0) row = 0 else kr-- }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (row == 0) row = 1 else kr = minOf(3, kr + 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A ->
                if (row == 0) row = 1 else if (kr < 3) digit("123456789"[kr * 3 + kc]) else when (kc) { 0 -> buf = buf.dropLast(1); 1 -> digit('0')
                    else -> if (mode == 2) { mode = 3; buf = ""; pinMsg = "" } else if (mode == 3) { mode = 2; buf = ""; pinMsg = "" } }
            else -> return false
        }
        invalidate(); return true
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); private val italic = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
    private val r = RectF(); private val mx = Matrix()
    private fun load(name: String) = tv.onnow.kit.Skin.open(ctx(), name).use { BitmapFactory.decodeStream(it) }
    private fun ctx() = context
    private val tiles = all.map { load("tiles/${it.slug}.jpg") }
    private val shaders = tiles.map { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    private val hero = load("hero.jpg"); private val heroShader = BitmapShader(hero, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private var bg: Bitmap? = null
    private val abg by lazy { load("adult/bg.jpg") }; private val ahero by lazy { load("adult/hero.jpg") }; private val aheroShader by lazy { BitmapShader(ahero, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    private val red = 0xFFFF2D46.toInt(); private val purple = 0xFFB04DFF.toInt(); private val rose = 0xFFFFC2CC.toInt()
    private val navy = 0xF0080A24.toInt(); private val soft = 0xFFB9C6FF.toInt(); private val blue = 0xFF2E9BFF.toInt(); private val cyan = 0xFF6FE0FF.toInt(); private val pink = 0xFFFF2E9A.toInt()

    private fun makeQr(s: String): Bitmap {
        val m = QRCodeWriter().encode(s, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 4))
        val b = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.RGB_565)
        for (y in 0 until m.height) for (x in 0 until m.width) b.setPixel(x, y, if (m.get(x, y)) Color.BLACK else Color.WHITE)
        return b
    }
    fun say(s: String) { note = s; noteAt = System.currentTimeMillis(); invalidate(); postInvalidateDelayed(3600) }

    /** Returns true when the key was used. Back on the home screen is left alone so it closes the app. */
    private var tx = 0f; private var ty = 0f; private var drag = false
    /** Touchscreens: tap a tab, button, key or game; drag the game row to browse. */
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        val k = tv.onnow.kit.Skin.w(this) / 1920f; val x = e.x / k; val y = e.y / k
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { tx = x; ty = y; drag = false }
            android.view.MotionEvent.ACTION_MOVE -> if (abs(x - tx) > 60f) { drag = true
                val step = ((tx - x) / (TW + GAP) * 1.5f).toInt()
                if (step != 0 && ty > 690f && tab != 1 && (tab != 2 || open)) { if (tab == 2) asel = (asel + step).coerceIn(0, ADULT.size - 1) else sel = (sel + step).coerceIn(0, n - 1); row = 2; tx = x; invalidate() } }
            android.view.MotionEvent.ACTION_UP -> if (!drag) tap(x, y)
        }
        return true
    }
    /** A tap at (x, y) on the 1920-wide layout. */
    fun tap(x: Float, y: Float) {
        if (overlay) { overlay = false; invalidate(); return }
        if (y in 30f..104f && x in 975f..1173f) { retroHot = false; invalidate(); onLaunch(RETRO); return }
        if (y in 30f..104f && x in 579f..1371f) { val i = ((x - 579f) / 198f).toInt().coerceIn(0, 3).let { if (it == 3) 2 else it }; setTab(i); col = minOf(i, 1); row = if (i == 2 && !open) 1 else 2; invalidate(); return }
        if (tab == 2 && !open) {
            for (rr in 0..3) for (c in 0..2) { val l = 960f + (c - 1) * 196f - 90f; val t = 456f + rr * 100f; if (x in l..l + 180f && y in t..t + 86f) { row = 1; kr = rr; kc = c; pinKey(KeyEvent.KEYCODE_DPAD_CENTER); return } }
            return
        }
        if (tab == 1) { val gx = x / 0.617f - 60f; val gy = y / 0.617f - 380f; val c = (gx / (TW + GAP)).toInt(); val rw = (gy / (TH + 30f)).toInt(); val i = rw * 8 + c
            if (gx >= 0f && gy >= 0f && c in 0..7 && gx - c * (TW + GAP) <= TW && gy - rw * (TH + 30f) <= TH && i in 0 until n) { sel = i; row = 2; invalidate(); onLaunch(GAMES[i]) }
            return }
        if (tab == 0 && y in 440f..520f) {
            if (x in 78f..343f) { row = 1; col = 0; invalidate(); onLaunch(GAMES[sel]); return }
            if (x in 365f..640f) { row = 1; col = 1; overlay = true; invalidate(); return } }
        if (y in 722f..722f + TH) { val gx = x - 30f + (if (tab == 0) scroll else 0f); val i = (gx / (TW + GAP)).toInt(); val list = if (tab == 2) ADULT else GAMES
            if (gx >= 0f && i in list.indices && gx - i * (TW + GAP) <= TW) { if (tab == 2) asel = i else sel = i; row = 2; invalidate(); onLaunch(list[i]) } }
    }

    fun key(code: Int): Boolean {
        if (row == 0 && retroHot) {
            when (code) { KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BACK -> retroHot = false
                KeyEvent.KEYCODE_DPAD_LEFT -> { retroHot = false; setTab(1); col = 1 }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { retroHot = false; setTab(2); col = 1 }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> onLaunch(RETRO); else -> {} }
            invalidate(); return true }
        if (row == 0 && !overlay && (tab == 1 && code == KeyEvent.KEYCODE_DPAD_RIGHT || tab == 2 && code == KeyEvent.KEYCODE_DPAD_LEFT)) { retroHot = true; invalidate(); return true }
        retroHot = false
        if (tab == 2 && !open) return pinKey(code)
        val before = tab * 1000 + row * 100 + col * 10 + sel
        when (code) {
            KeyEvent.KEYCODE_BACK -> { if (overlay) overlay = false else if (tab != 0) { setTab(0); row = 2 } else return false }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A ->
                if (overlay) overlay = false else if (row == 1 && col == 1) overlay = true else if (row != 0) onLaunch(if (tab == 2) ADULT[asel] else GAMES[sel])
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { if (overlay) return true
                val d = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                when (row) { 0 -> { setTab((tab + d).coerceIn(0, 2)); col = minOf(tab, 1) }; 1 -> col = (col + d).coerceIn(0, 1); else -> if (tab == 2) asel = (asel + d).coerceIn(0, ADULT.size - 1) else sel = (sel + d).coerceIn(0, n - 1) } }
            KeyEvent.KEYCODE_DPAD_UP -> { if (overlay) return true
                if (row == 2 && tab == 1 && sel >= 8) sel -= 8 else if (row == 2 && tab == 0) { row = 1; col = 0 } else { row = 0; col = minOf(tab, 1) } }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (overlay) return true
                if (row == 0) { row = if (tab == 0) 1 else 2; col = 0 } else if (row == 1) row = 2 else if (tab == 1 && sel + 8 < n) sel += 8 }
            else -> return false
        }
        if (before != tab * 1000 + row * 100 + col * 10 + sel || true) invalidate()
        return true
    }

    private fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT, max: Float = 0f, face: Typeface = bold) {
        p.shader = null; p.style = Paint.Style.FILL; p.typeface = face; p.textSize = size; p.color = color; p.textAlign = align
        var t = s
        if (max > 0f) while (t.length > 1 && p.measureText(t) > max) t = t.dropLast(2) + "…"
        cv.drawText(t, x, y - (p.descent() + p.ascent()) / 2, p)
    }
    private fun neon(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float, fill: Int, line: Int, sw: Float = 4f) {
        p.shader = null; r.set(l - 6, t - 6, rt + 6, b + 6); p.style = Paint.Style.STROKE; p.strokeWidth = 12f; p.color = (line and 0xFFFFFF) or 0x44000000; cv.drawRoundRect(r, rad + 6, rad + 6, p)
        r.set(l, t, rt, b)
        if (fill != 0) { p.style = Paint.Style.FILL; p.color = fill; cv.drawRoundRect(r, rad, rad, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = line; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
    }
    private fun picture(cv: Canvas, s: BitmapShader, b: Bitmap, l: Float, t: Float, w: Float, h: Float, rad: Float) {
        mx.setScale(w / b.width, h / b.height); mx.postTranslate(l, t); s.setLocalMatrix(mx)
        p.style = Paint.Style.FILL; p.color = Color.WHITE; p.shader = s; r.set(l, t, l + w, t + h); cv.drawRoundRect(r, rad, rad, p); p.shader = null
    }
    private fun tile(cv: Canvas, i: Int, x: Float, y: Float) {
        val s = scale[i]; val w = TW * s; val h = TH * s; val l = x - (w - TW) / 2; val t = y - (h - TH) / 2
        picture(cv, shaders[i], tiles[i], l, t, w, h, 26f)
        if (row == 2 && i == cur()) neon(cv, l, t, l + w, t + h, 26f, 0, Color.WHITE, 6f) else neon(cv, l, t, l + w, t + h, 26f, 0, if (i >= n) (if (i % 2 == 0) purple else red) else if (i % 2 == 0) blue else pink, 3f)
    }
    private fun code(cv: Canvas, l: Float, t: Float, size: Float) {
        p.shader = null; p.style = Paint.Style.FILL; p.color = Color.WHITE; r.set(l - 12, t - 12, l + size + 12, t + size + 12); cv.drawRoundRect(r, 22f, 22f, p)
        val q = qr
        if (q != null) { r.set(l, t, l + size, t + size); p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true }
        else { text(cv, "Connect this box", l + size / 2, t + size / 2 - 18, size / 11, 0xFF10143C.toInt(), Paint.Align.CENTER); text(cv, "to Wi-Fi", l + size / 2, t + size / 2 + 18, size / 11, 0xFF10143C.toInt(), Paint.Align.CENTER) }
    }
    private fun brand(cv: Canvas, l: Float, t: Float, w: Float) {
        val b = logo
        if (b != null) { r.set(l, t, l + w, t + w * b.height / b.width); p.shader = null; cv.drawBitmap(b, null, r, p) }
        else { text(cv, "ON NOW TV", l + w / 2, t + w * 0.14f, w * 0.1f, Color.WHITE, Paint.Align.CENTER, face = italic); text(cv, "GAMES NIGHT", l + w / 2, t + w * 0.3f, w * 0.14f, cyan, Paint.Align.CENTER, face = italic) }
    }
    private fun backdrop(): Bitmap {
        val b = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val q = Paint(Paint.ANTI_ALIAS_FLAG)
        q.shader = LinearGradient(0f, 0f, 0f, 540f, 0xFF080B2C.toInt(), 0xFF03040F.toInt(), Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 960f, 540f, q)
        for ((x, y, rad, c) in listOf(listOf(120f, 40f, 420f, 0x552060FF), listOf(250f, 560f, 380f, 0x66FF2E9A), listOf(560f, 580f, 360f, 0x554A6CFF), listOf(860f, 570f, 340f, 0x55FF8A1E), listOf(900f, 20f, 300f, 0x44B04DFF))) {
            q.shader = RadialGradient(x as Float, y as Float, rad as Float, (c as Int), 0, Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 960f, 540f, q) }
        return b
    }

    private fun badge(cv: Canvas, cx: Float, cy: Float, rad: Float) {
        p.shader = null; p.style = Paint.Style.FILL; p.color = 0xF01A0408.toInt(); cv.drawCircle(cx, cy, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = rad * 0.3f; p.color = 0x44FF2D46; cv.drawCircle(cx, cy, rad, p); p.strokeWidth = rad * 0.09f; p.color = red; cv.drawCircle(cx, cy, rad, p); p.style = Paint.Style.FILL
        text(cv, "18+", cx, cy - rad * 0.2f, rad * 0.62f, Color.WHITE, Paint.Align.CENTER); text(cv, "ADULTS", cx, cy + rad * 0.26f, rad * 0.22f, Color.WHITE, Paint.Align.CENTER); text(cv, "ONLY", cx, cy + rad * 0.5f, rad * 0.22f, Color.WHITE, Paint.Align.CENTER)
    }
    /** The Adults Only tab: the PIN pad while locked, then the five games. */
    private fun adults(cv: Canvas, H: Float, count: String, who: String) {
        brand(cv, 40f, 8f, 300f)
        if (!open) {
            val need = if (mode == 3) 8 else 4
            neon(cv, 600f, 124f, 1320f, H - 96f, 50f, 0xF216060F.toInt(), red, 5f); badge(cv, 960f, 204f, 62f)
            text(cv, arrayOf("Set a PIN", "Enter it again", "Enter PIN", "Reset code")[mode], 960f, 306f, 46f, Color.WHITE, Paint.Align.CENTER)
            text(cv, arrayOf("Choose 4 digits to lock Adults Only", "Confirm your new PIN", "Adults Only is locked", "Enter the 8-digit code from your provider")[mode], 960f, 352f, 22f, rose, Paint.Align.CENTER, 660f)
            val sp = if (need == 8) 48f else 64f
            for (i in 0 until need) { val cx = 960f + (i - (need - 1) / 2f) * sp; p.shader = null; p.color = if (i < buf.length) Color.WHITE else red
                p.style = if (i < buf.length) Paint.Style.FILL else Paint.Style.STROKE; p.strokeWidth = 4f; cv.drawCircle(cx, 408f, 15f, p); p.style = Paint.Style.FILL }
            for (rr in 0..3) for (c in 0..2) { val label = if (rr < 3) "${rr * 3 + c + 1}" else when (c) { 0 -> "⌫"; 1 -> "0"; else -> if (mode == 2) "Forgot PIN" else if (mode == 3) "Cancel" else "" }
                val l = 960f + (c - 1) * 196f - 90f; val t = 456f + rr * 100f; val hot = row == 1 && kr == rr && kc == c
                neon(cv, l, t, l + 180f, t + 86f, 24f, if (hot) 0xFFB01428.toInt() else 0xE6200814.toInt(), if (hot) Color.WHITE else purple, if (hot) 6f else 3f)
                text(cv, label, l + 90f, t + 43f, if (label.length > 1) 24f else 44f, Color.WHITE, Paint.Align.CENTER, 160f) }
            text(cv, pinMsg.ifEmpty { if (row == 0) "Press OK or ▼ to use the keypad" else "" }, 960f, 892f, 26f, if (pinMsg.isEmpty()) rose else 0xFFFFD34D.toInt(), Paint.Align.CENTER, 660f)
            text(cv, "▲ ▼ ◀ ▶   Move        OK   Press        Back   Leave", 52f, H - 60f, 26f, soft)
            return
        }
        picture(cv, aheroShader, ahero, 30f, 135f, 1448f, 475f, 40f)
        p.shader = LinearGradient(30f, 0f, 1000f, 0f, 0xF00A0206.toInt(), 0, Shader.TileMode.CLAMP); r.set(30f, 135f, 1478f, 610f); cv.drawRoundRect(r, 40f, 40f, p); p.shader = null
        neon(cv, 30f, 135f, 1478f, 610f, 40f, 0, red, 4f); badge(cv, 170f, 250f, 62f)
        text(cv, "ADULTS ONLY", 260f, 250f, 76f, face = italic); text(cv, "Party games for grown-ups", 115f, 372f, 40f, face = italic)
        text(cv, "Choose the spice in every game: Mild, Wild or Extreme", 115f, 432f, 26f, rose, max = 1000f)
        neon(cv, 110f, 484f, 650f, 548f, 32f, 0xE6200814.toInt(), purple, 3f); text(cv, "PIN protected  ·  locks when you leave", 380f, 516f, 22f, Color.WHITE, Paint.Align.CENTER, 520f)
        neon(cv, 1502f, 135f, 1890f, 610f, 40f, 0xCC16060F.toInt(), red, 4f)
        text(cv, "Your Room", 1532f, 186f, 36f); neon(cv, 1780f, 164f, 1862f, 208f, 22f, 0, purple, 3f); text(cv, count, 1821f, 186f, 26f, Color.WHITE, Paint.Align.CENTER)
        code(cv, 1564f, 222f, 264f)
        text(cv, "Scan to join, then pick a game", 1696f, 518f, 20f, Color.WHITE, Paint.Align.CENTER, 364f)
        text(cv, "Your phone must be on the same", 1696f, 545f, 20f, 0xFFFFD34D.toInt(), Paint.Align.CENTER, 364f); text(cv, "Wi-Fi network as this box", 1696f, 570f, 20f, 0xFFFFD34D.toInt(), Paint.Align.CENTER, 364f); text(cv, who, 1696f, 596f, 16f, rose, Paint.Align.CENTER, 364f)
        text(cv, "After Dark Library", 52f, 668f, 44f); text(cv, "${asel + 1} / ${ADULT.size}", 500f, 672f, 26f, rose); text(cv, ADULT[asel].title, 1868f, 670f, 34f, Color.WHITE, Paint.Align.RIGHT, 900f)
        for (i in ADULT.indices) if (i != asel) tile(cv, n + i, 30f + i * (TW + GAP), 722f)
        tile(cv, n + asel, 30f + asel * (TW + GAP), 722f)
        text(cv, "◀ ▶   Browse Games        OK   Play        Back   Lock and leave", 52f, H - 60f, 26f, soft)
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap; val now = System.currentTimeMillis()
        val k = tv.onnow.kit.Skin.w(this) / 1920f; cv.save(); cv.scale(k, k); val H = tv.onnow.kit.Skin.h(this) / k
        val back = bg ?: backdrop().also { bg = it }
        r.set(0f, 0f, 1920f, H); p.shader = null; cv.drawBitmap(back, null, r, p)
        if (tab == 2) { cv.drawBitmap(abg, null, r, p); p.color = 0x99080206.toInt(); cv.drawRect(0f, 0f, 1920f, H, p) }
        var moving = false
        for (i in scale.indices) { val to = if (row == 2 && i == cur()) 1.08f else 1f; if (abs(to - scale[i]) > 0.002f) { scale[i] += (to - scale[i]) * 0.3f; moving = true } else scale[i] = to }
        val want = (sel - 2).coerceIn(0, n - 5) * (TW + GAP); if (abs(want - scroll) > 0.5f) { scroll += (want - scroll) * 0.25f; moving = true } else scroll = want

        neon(cv, 575f, 34f, 1371f, 100f, 33f, 0x66080A24, if (tab == 2) red else 0xFF3A56C8.toInt(), 3f)
        val hot = row == 0 && retroHot
        if (hot) neon(cv, 975f, 38f, 1169f, 96f, 29f, 0xFF10308A.toInt(), Color.WHITE, 5f)
        text(cv, "Retro Gaming", 1072f, 67f, 25f, if (hot) Color.WHITE else 0xFFFFD34D.toInt(), Paint.Align.CENTER)
        for (i in 0..2) { val l = 579f + (if (i == 2) 3 else i) * 198f
            if (tab == i) neon(cv, l, 38f, l + 194f, 96f, 29f, if (i == 2) 0xFF8A1020.toInt() else 0xFF10308A.toInt(), if (row == 0 && !retroHot) Color.WHITE else if (i == 2) red else blue, if (row == 0 && !retroHot) 5f else 4f)
            text(cv, arrayOf("Home", "Games", "Adults 18+")[i], l + 97f, 67f, if (i == 2) 27f else 30f, if (i == 2 && tab != 2) rose else Color.WHITE, Paint.Align.CENTER) }
        val count = "${minOf(8, s.names.size)}/8"; val addr = url.orEmpty().removePrefix("http://"); val who = if (s.names.isNotEmpty()) s.names.joinToString(", ") else if (addr.isEmpty()) "Use your phone camera" else "or type $addr"

        if (tab == 2) adults(cv, H, count, who) else if (tab == 0) {
            picture(cv, heroShader, hero, 30f, 135f, 1448f, 475f, 40f)
            p.shader = LinearGradient(30f, 0f, 900f, 0f, 0xE6060822.toInt(), 0, Shader.TileMode.CLAMP); r.set(30f, 135f, 1478f, 610f); cv.drawRoundRect(r, 40f, 40f, p); p.shader = null
            neon(cv, 30f, 135f, 1478f, 610f, 40f, 0, 0xFF8A5CFF.toInt(), 4f)
            brand(cv, 50f, 8f, 480f)
            text(cv, "Play, Compete and", 115f, 330f, 40f, face = italic); text(cv, "Have Fun Together", 115f, 378f, 40f, face = italic)
            neon(cv, 78f, 440f, 343f, 520f, 40f, 0xFF1450D0.toInt(), if (row == 1 && col == 0) Color.WHITE else cyan, if (row == 1 && col == 0) 6f else 4f)
            text(cv, "▶  Play Now", 210f, 480f, 32f, Color.WHITE, Paint.Align.CENTER)
            neon(cv, 365f, 440f, 640f, 520f, 40f, 0xE60A0C2C.toInt(), if (row == 1 && col == 1) Color.WHITE else 0xFF6A5CD0.toInt(), if (row == 1 && col == 1) 6f else 3f)
            text(cv, "Join with Phone", 502f, 480f, 28f, Color.WHITE, Paint.Align.CENTER)
            neon(cv, 1502f, 135f, 1890f, 610f, 40f, 0xCC080A24.toInt(), blue, 4f)
            text(cv, "Your Room", 1532f, 186f, 36f); neon(cv, 1780f, 164f, 1862f, 208f, 22f, 0, 0xFF6A7CD0.toInt(), 3f); text(cv, count, 1821f, 186f, 26f, Color.WHITE, Paint.Align.CENTER)
            code(cv, 1564f, 222f, 264f)
            text(cv, "Scan to join, then pick a game", 1696f, 518f, 20f, Color.WHITE, Paint.Align.CENTER, 364f)
            text(cv, "Your phone must be on the same", 1696f, 545f, 20f, 0xFFFFD34D.toInt(), Paint.Align.CENTER, 364f); text(cv, "Wi-Fi network as this box", 1696f, 570f, 20f, 0xFFFFD34D.toInt(), Paint.Align.CENTER, 364f); text(cv, who, 1696f, 596f, 16f, soft, Paint.Align.CENTER, 364f)
            text(cv, "Game Library", 52f, 668f, 44f); text(cv, "${sel + 1} / $n", 385f, 672f, 26f, soft)
            cv.save(); cv.clipRect(0f, 690f, 1920f, 975f)
            for (i in 0 until n) if (i != sel) tile(cv, i, 30f + i * (TW + GAP) - scroll, 722f)
            tile(cv, sel, 30f + sel * (TW + GAP) - scroll, 722f); cv.restore()
            text(cv, "◀ ▶   Browse Games        OK   Select        Back   Exit", 52f, H - 60f, 26f, soft)
        } else {
            brand(cv, 40f, 8f, 300f)
            text(cv, "All Games", 52f, 196f, 44f); text(cv, "${sel + 1} / $n", 300f, 200f, 26f, soft)
            cv.save(); cv.scale(0.617f, 0.617f)
            for (i in 0 until n) if (i != sel) tile(cv, i, 60f + (i % 8) * (TW + GAP), 380f + (i / 8) * (TH + 30f))
            tile(cv, sel, 60f + (sel % 8) * (TW + GAP), 380f + (sel / 8) * (TH + 30f))
            // The join panel takes the free slots after the last game: two when there is room, otherwise one.
            val free = if (n % 8 == 0) 8 else 8 - n % 8; val slots = minOf(2, free); val l = 60f + (8 - slots) * (TW + GAP); val t = 380f + (n / 8) * (TH + 30f); val pw = TW * slots + GAP * (slots - 1)
            neon(cv, l, t, l + pw, t + TH, 26f, 0xCC080A24.toInt(), blue, 3f); code(cv, l + 20f, t + 20f, TH - 40f); val tx = l + TH + 6f; val tw = l + pw - tx - 10f
            if (slots == 2) { text(cv, "Scan once to join the room,", tx, t + 60f, 28f, Color.WHITE, max = tw); text(cv, "then choose a game", tx, t + 100f, 28f, Color.WHITE, max = tw); text(cv, "Phone must be on the same", tx, t + 138f, 22f, 0xFFFFD34D.toInt(), max = tw); text(cv, "Wi-Fi network as this box", tx, t + 164f, 22f, 0xFFFFD34D.toInt(), max = tw); text(cv, "$count in the room", tx, t + 198f, 24f, cyan) }
            else { text(cv, "Scan", tx, t + 50f, 24f, Color.WHITE, max = tw); text(cv, "to join", tx, t + 84f, 24f, Color.WHITE, max = tw); text(cv, count, tx, t + 150f, 34f, cyan); text(cv, "in room", tx, t + 186f, 20f, cyan, max = tw); text(cv, "Same Wi-Fi", tx, t + 112f, 18f, 0xFFFFD34D.toInt(), max = tw) }
            cv.restore()
            text(cv, GAMES[sel].title, 52f, 880f, 56f); text(cv, "Press OK to play. Phones in the room switch to this game by themselves.", 52f, 940f, 26f, soft)
            text(cv, who, 52f, 980f, 22f, if (s.names.isEmpty()) 0x88FFFFFF.toInt() else cyan, max = 1700f)
            text(cv, "◀ ▶ ▲ ▼   Browse Games        OK   Select        Back   Home", 52f, H - 60f, 26f, soft)
        }
        if (overlay) {
            p.shader = null; p.color = 0xD9040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p)
            neon(cv, 640f, 170f, 1280f, 910f, 50f, navy, blue, 5f)
            text(cv, "Join with your phone", 960f, 232f, 42f, Color.WHITE, Paint.Align.CENTER); code(cv, 760f, 300f, 400f)
            text(cv, url.orEmpty().removePrefix("http://").ifEmpty { "No Wi-Fi" }, 960f, 762f, 30f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER)
            text(cv, "Scan this code once to join the room.", 960f, 806f, 26f, soft, Paint.Align.CENTER, 600f); text(cv, "Your phone must be on the same Wi-Fi network as this box", 960f, 844f, 23f, 0xFFFFD34D.toInt(), Paint.Align.CENTER, 600f); text(cv, "OK or Back to close", 960f, 882f, 22f, soft, Paint.Align.CENTER)
        }
        if (note.isNotEmpty() && now - noteAt < 3500) { val w = 100f + note.length * 17f; neon(cv, 960f - w / 2, H - 150f, 960f + w / 2, H - 86f, 32f, navy, 0xFFFFD34D.toInt()); text(cv, note, 960f, H - 118f, 28f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER) }
        cv.restore()
        if (moving) postInvalidateOnAnimation()
    }
}

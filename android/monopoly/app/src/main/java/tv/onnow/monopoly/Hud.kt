package tv.onnow.monopoly

import tv.onnow.kit.Skin

import android.content.Context
import android.graphics.*
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Flat layer over the 3D table: logo, players and their money, the title deed of the space in play, cards, auctions, lobby and winner. */
class Hud(ctx: Context, private val hub: Hub) : View(ctx) {
    var url: String? = null
        set(v) { if (v != field) { field = v; postInvalidate() } }
    private var qr: Bitmap? = null
    private val logo = ctx.assets.open("web/logo.png").use { BitmapFactory.decodeStream(it) }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private val r = RectF()
    private val navy = 0xF0080A24.toInt(); private val blue = 0xFF2E9BFF.toInt(); private val soft = 0xFFB9C6FF.toInt(); private val gold = 0xFFFFD34D.toInt(); private val ink = 0xFF14161E.toInt()
    private val shown = IntArray(6); private var cardAt = 0L; private var cardText = ""

    private fun col(token: Int) = Rules.COLORS[token.coerceIn(0, 5)] or 0xFF000000.toInt()
    private fun makeQr(s: String): Bitmap {
        val m = QRCodeWriter().encode(s, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
        val b = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.RGB_565)
        for (y in 0 until m.height) for (x in 0 until m.width) b.setPixel(x, y, if (m.get(x, y)) Color.BLACK else Color.WHITE)
        return b
    }
    private fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT, max: Float = 0f) {
        p.shader = null; p.style = Paint.Style.FILL; p.typeface = bold; p.textSize = size; p.color = color; p.textAlign = align
        if (max > 0f) { val w = p.measureText(s); if (w > max) p.textSize = maxOf(size * 0.6f, size * max / w) }
        var t = s
        if (max > 0f) while (t.length > 1 && p.measureText(t) > max) t = t.dropLast(2) + "…"
        cv.drawText(t, x, y - (p.descent() + p.ascent()) / 2, p)
    }
    /** Centred text wrapped over several lines; returns the y after the last line. */
    private fun wrap(cv: Canvas, s: String, cx: Float, top: Float, size: Float, max: Float, color: Int): Float {
        p.typeface = bold; p.textSize = size; var y = top; var line = ""
        for (w in s.split(" ")) { val t = if (line.isEmpty()) w else "$line $w"; if (p.measureText(t) > max && line.isNotEmpty()) { text(cv, line, cx, y, size, color, Paint.Align.CENTER); y += size * 1.25f; line = w } else line = t }
        if (line.isNotEmpty()) { text(cv, line, cx, y, size, color, Paint.Align.CENTER); y += size * 1.25f }
        return y
    }
    private fun neon(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float, fill: Int, line: Int, sw: Float = 4f) {
        r.set(l - 5, t - 5, rt + 5, b + 5); p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 10f; p.color = (line and 0xFFFFFF) or 0x44000000; cv.drawRoundRect(r, rad + 5, rad + 5, p)
        r.set(l, t, rt, b); p.style = Paint.Style.FILL; p.color = fill; cv.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = line; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
    }
    private fun button(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, label: String) {
        neon(cv, l, t, rt, b, (b - t) / 2, 0xFF7A0E16.toInt(), 0xFFFF8A90.toInt(), 5f); text(cv, label, (l + rt) / 2, (t + b) / 2, 32f, Color.WHITE, Paint.Align.CENTER)
    }
    private fun money(v: Int) = (if (v < 0) "-£" else "£") + String.format("%,d", kotlin.math.abs(v))
    private fun badge(cv: Canvas, token: Int, cx: Float, cy: Float, rad: Float) {
        p.shader = null; p.style = Paint.Style.FILL; p.color = 0xFF080A24.toInt(); cv.drawCircle(cx, cy, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = rad * 0.12f; p.color = col(token); cv.drawCircle(cx, cy, rad - 2f, p); p.style = Paint.Style.FILL
        Art.icon(cv, p, token, cx, cy, rad * 1.25f, col(token))
    }

    private fun seat(cv: Canvas, s: Snap, i: Int, x: Float, y: Float) {
        val v = s.seats[i]; val hot = s.turn == i && s.phase == 2; val c = col(v.token); val w = 390f; val h = 106f
        neon(cv, x + 46f, y + 6f, x + w, y + h - 6f, 30f, if (hot) 0xF0182048.toInt() else navy, if (v.out) 0xFF555A70.toInt() else if (hot) Color.WHITE else c, if (hot) 5f else 3f)
        Skin.face(context, cv, p, v.name, i, x + 52f, y + h / 2, 46f, c); badge(cv, v.token, x + 90f, y + h - 26f, 22f); if (hot) Skin.glow(cv, p, x + 46f, y + 6f, x + w, y + h - 6f, 30f, c)
        val dim = if (v.out) 0x88FFFFFF.toInt() else if (v.on || v.bot) Color.WHITE else 0xAAFFFFFF.toInt()
        text(cv, v.name, x + 116f, y + 30f, 25f, dim, max = 170f)
        if (v.out) text(cv, "Bankrupt", x + 116f, y + 70f, 28f, 0xFFFF6B6B.toInt())
        else if (s.phase == 0) text(cv, Rules.TOKENS[v.token.coerceIn(0, 5)], x + 116f, y + 70f, 24f, soft)
        else {
            if (kotlin.math.abs(shown[i] - v.cash) > 2) { shown[i] += ((v.cash - shown[i]) * 0.2f).toInt().let { if (it == 0) (if (v.cash > shown[i]) 1 else -1) else it }; postInvalidateOnAnimation() } else shown[i] = v.cash
            text(cv, money(shown[i]), x + 116f, y + 70f, 36f, if (v.cash < 0) 0xFFFF6B6B.toInt() else 0xFF7DFF9A.toInt())
            text(cv, if (v.jail) "IN JAIL" else "${v.props} deeds", x + w - 18f, y + 30f, 20f, if (v.jail) 0xFFFFA24D.toInt() else soft, Paint.Align.RIGHT)
            text(cv, "worth ${money(v.worth)}", x + w - 18f, y + 74f, 20f, soft, Paint.Align.RIGHT)
        }
    }

    private fun deed(cv: Canvas, s: Snap, sq: Int, l: Float, t: Float) {
        val sp = Rules.B[sq]; val w = 390f; val h = 500f; val g = Rules.GROUP_COL[sp.group] or 0xFF000000.toInt()
        neon(cv, l, t, l + w, t + h, 22f, 0xFFF4F1E6.toInt(), Color.WHITE, 4f)
        r.set(l + 14f, t + 14f, l + w - 14f, t + 118f); p.color = g; cv.drawRoundRect(r, 12f, 12f, p)
        val lum = Color.red(g) * 0.3f + Color.green(g) * 0.59f + Color.blue(g) * 0.11f
        text(cv, if (sp.kind == Rules.STREET) "TITLE DEED" else if (sp.kind == Rules.STATION) "STATION" else "UTILITY", l + w / 2, t + 42f, 20f, if (lum > 150) ink else Color.WHITE, Paint.Align.CENTER)
        text(cv, sp.name.uppercase(), l + w / 2, t + 82f, 32f, if (lum > 150) ink else Color.WHITE, Paint.Align.CENTER, w - 50f)
        val own = s.owner[sq]; val n = if (own >= 0) Rules.GROUP[sp.group].count { s.owner[it] == own } else 0
        val rows: List<Pair<String, String>> = when (sp.kind) {
            Rules.STREET -> listOf("Rent" to money(sp.rent[0]), "With colour set" to money(sp.rent[0] * 2), "1 house" to money(sp.rent[1]), "2 houses" to money(sp.rent[2]), "3 houses" to money(sp.rent[3]), "4 houses" to money(sp.rent[4]),
                "Hotel" to money(sp.rent[5]), "Each house costs" to money(Rules.HOUSE[sp.group]))
            Rules.STATION -> listOf("1 station" to "£25", "2 stations" to "£50", "3 stations" to "£100", "4 stations" to "£200")
            else -> listOf("1 utility" to "4 × dice", "Both utilities" to "10 × dice")
        }
        val hi = if (own < 0 || s.mort[sq]) -1 else when (sp.kind) { Rules.STREET -> if (s.houses[sq] > 0) s.houses[sq] + 1 else if (n == Rules.GROUP[sp.group].size) 1 else 0; else -> n - 1 }
        rows.forEachIndexed { i, (a, b) ->
            val y = t + 150f + i * 36f
            if (i == hi) { r.set(l + 16f, y - 17f, l + w - 16f, y + 17f); p.color = 0xFFFFE27A.toInt(); cv.drawRoundRect(r, 10f, 10f, p) }
            text(cv, a, l + 30f, y, 25f, ink); text(cv, b, l + w - 30f, y, 25f, ink, Paint.Align.RIGHT)
        }
        r.set(l + 14f, t + h - 66f, l + w - 14f, t + h - 14f); p.color = if (own >= 0) 0xFF080A24.toInt() else 0xFF14803C.toInt(); cv.drawRoundRect(r, 12f, 12f, p)
        text(cv, if (own < 0) "FOR SALE  ${money(sp.price)}" else if (s.mort[sq]) "Mortgaged · ${s.seats[own].name}" else "Owned by ${s.seats[own].name}", l + w / 2, t + h - 40f, 26f, if (own >= 0) col(s.seats[own].token) else Color.WHITE, Paint.Align.CENTER, w - 50f)
    }

    override fun onDraw(cv: Canvas) {
        val s = hub.snap; val now = System.currentTimeMillis()
        val k = Skin.w(this) / 1920f; cv.save(); cv.scale(k, k); val H = Skin.h(this) / k; Skin.stage(this, cv, p, H)
        r.set(790f, 4f, 1130f, 4f + 340f * logo.height / logo.width); p.shader = null; cv.drawBitmap(logo, null, r, p)
        if (s.phase == 0) {
            val people = s.seats; val cpu = minOf(s.bots, 6 - people.size)
            people.forEachIndexed { i, _ -> seat(cv, s, i, 30f, 150f + i * 106f) }
            var y = 150f + people.size * 106f + 8f
            neon(cv, 40f, y, 420f, y + 84f, 28f, navy, 0xFFB04DFF.toInt())
            text(cv, "Computer players: $cpu", 230f, y + 28f, 28f, 0xFFFFE27A.toInt(), Paint.Align.CENTER); text(cv, "◀ ▶ on the remote to change", 230f, y + 60f, 20f, soft, Paint.Align.CENTER)
            y += 100f
            neon(cv, 40f, y, 420f, y + 84f, 28f, navy, 0xFF3CD26E.toInt())
            text(cv, Hub.MODE_NAMES[s.mode], 230f, y + 28f, 28f, 0xFFFFE27A.toInt(), Paint.Align.CENTER); text(cv, "▲ ▼ on the remote to change", 230f, y + 60f, 20f, soft, Paint.Align.CENTER)
            y += 104f
            if (people.isNotEmpty() && people.size + cpu >= 2) button(cv, 40f, y, 420f, y + 76f, "▶  Press OK to Play") else { neon(cv, 40f, y, 420f, y + 76f, 38f, navy, blue); text(cv, if (people.isEmpty()) "Waiting for players" else "Add a computer or a phone", 230f, y + 38f, 26f, soft, Paint.Align.CENTER) }
            neon(cv, 1540f, H - 470f, 1880f, H - 40f, 30f, navy, 0xFFFF2E4A.toInt())
            val q = qr
            if (q != null) { r.set(1570f, H - 448f, 1850f, H - 168f); p.isFilterBitmap = false; cv.drawBitmap(q, null, r, p); p.isFilterBitmap = true
                text(cv, "Join Game", 1710f, H - 132f, 36f, align = Paint.Align.CENTER); text(cv, "Scan with your phone", 1710f, H - 94f, 22f, soft, Paint.Align.CENTER)
                text(cv, url.orEmpty().removePrefix("http://"), 1710f, H - 62f, 24f, 0xFF7DFF6A.toInt(), Paint.Align.CENTER) }
            else { text(cv, "Phones in the room", 1710f, H - 280f, 28f, gold, Paint.Align.CENTER); text(cv, "join by themselves", 1710f, H - 240f, 28f, gold, Paint.Align.CENTER) }
        } else {
            s.seats.forEachIndexed { i, _ -> seat(cv, s, i, 30f, 150f + i * 114f) }
            if (s.waiting > 0) text(cv, "${s.waiting} watching", 60f, H - 40f, 22f, soft)
            if (s.endAt > 0 && s.phase == 2) {
                val left = maxOf(0L, s.endAt - now) / 1000; neon(cv, 1500f, 30f, 1890f, 96f, 33f, navy, if (left < 60) 0xFFFF6B6B.toInt() else blue)
                text(cv, if (left == 0L) "Last turn!" else "Time left  ${left / 60}:${String.format("%02d", left % 60)}", 1695f, 63f, 30f, Color.WHITE, Paint.Align.CENTER); postInvalidateDelayed(500)
            }
            val cur = s.seats.getOrNull(s.turn)
            if (cur != null && s.phase == 2) {
                neon(cv, 1500f, 112f, 1890f, 180f, 34f, navy, col(cur.token)); text(cv, s.note, 1695f, 146f, 26f, Color.WHITE, Paint.Align.CENTER, 350f)
                if (s.focus in 0..39) deed(cv, s, s.focus, 1500f, 198f)
                if (s.step == Rules.AUCTION) {
                    val left = maxOf(0L, s.until - now) / 1000f
                    neon(cv, 1500f, 716f, 1890f, 860f, 28f, navy, gold)
                    text(cv, if (s.bid == 0) "No bids yet" else "${money(s.bid)}  ${s.bidder}", 1695f, 760f, 34f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, 350f)
                    r.set(1530f, 806f, 1860f, 826f); p.color = 0x33FFFFFF; cv.drawRoundRect(r, 10f, 10f, p)
                    r.set(1530f, 806f, 1530f + 330f * minOf(1f, left / 12f), 826f); p.color = if (left < 3f) 0xFFFF6B6B.toInt() else gold; cv.drawRoundRect(r, 10f, 10f, p)
                    postInvalidateOnAnimation()
                }
            }
            if (s.card.isNotEmpty() && s.phase == 2) {
                if (s.card != cardText) { cardText = s.card; cardAt = now }
                val t = minOf(1f, (now - cardAt) / 350f); val e = 1f - (1f - t) * (1f - t); val c = if (s.deck == 0) 0xFFF7941D.toInt() else 0xFF2A8CF0.toInt()
                cv.save(); cv.scale(e, 0.6f + 0.4f * e, 960f, H / 2)
                neon(cv, 620f, H / 2 - 210f, 1300f, H / 2 + 210f, 34f, 0xFFFDF8EA.toInt(), c, 12f)
                r.set(640f, H / 2 - 190f, 1280f, H / 2 - 100f); p.color = c; cv.drawRoundRect(r, 20f, 20f, p)
                text(cv, if (s.deck == 0) "CHANCE" else "COMMUNITY CHEST", 960f, H / 2 - 145f, 46f, Color.WHITE, Paint.Align.CENTER)
                wrap(cv, s.card, 960f, H / 2 - 40f, 42f, 580f, ink)
                cv.restore(); if (t < 1f) postInvalidateOnAnimation()
            } else cardText = ""
        }
        val age = now - s.msgAt
        if (s.msg.isNotEmpty() && age < 3600 && s.phase != 3 && s.card.isEmpty()) {
            p.typeface = bold; p.textSize = 30f; val w = minOf(900f, p.measureText(s.msg) + 80f)
            neon(cv, 960f - w / 2, H - 96f, 960f + w / 2, H - 28f, 34f, navy, gold); text(cv, s.msg, 960f, H - 62f, 30f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, w - 50f)
            postInvalidateDelayed(3650 - age)
        }
        if (s.phase == 3) s.seats.getOrNull(s.winner)?.let { v ->
            p.color = 0xB3040616.toInt(); cv.drawRect(0f, 0f, 1920f, H, p)
            neon(cv, 520f, H / 2 - 400f, 1400f, H / 2 + 400f, 56f, navy, gold, 6f)
            badge(cv, v.token, 960f, H / 2 - 270f, 100f)
            text(cv, "${v.name} wins!", 960f, H / 2 - 120f, 72f, 0xFFFFE9A0.toInt(), Paint.Align.CENTER, 800f)
            s.seats.sortedByDescending { if (it.out) -1 else it.worth }.take(6).forEachIndexed { i, q ->
                val y = H / 2 - 40f + i * 50f; text(cv, "${i + 1}.  ${q.name}", 640f, y, 32f, col(q.token), max = 420f); text(cv, if (q.out) "Bankrupt" else money(q.worth), 1280f, y, 32f, Color.WHITE, Paint.Align.RIGHT) }
            button(cv, 720f, H / 2 + 300f, 1200f, H / 2 + 372f, "▶  Press OK to play again")
        }
        cv.restore()
    }
}

package tv.onnow.gamesnight

import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Test
import tv.onnow.kit.*
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Not a test: -Dshots=dir renders each restyled game's TV screen to a picture, using the stand-in drawing classes under src/test/java/android. */
class ShotTest {
    private val root = File("src/main/assets")
    private val asset = { p: String -> File(root, p).takeIf { it.isFile }?.inputStream() }
    private class Op(val mesh: Int, val rgb: Int, val m: FloatArray, val tex: Int = 0, val c: FloatArray? = null)

    private fun shot(name: String, hub: GameHub, scene: Scene, hud: () -> Overlay, players: List<String>, set: () -> Unit) {
        hub.logoFile = File("/tmp/gn.png")
        players.forEachIndexed { i, n -> hub.known["player$i"] = P("player$i", n).also { it.av = i } }
        if (players.isNotEmpty() && name.last() != '0') hub.startGame()
        synchronized(hub.lock) { set() }
        val ops = ArrayList<Op>(); val texes = HashMap<Int, Bitmap>()
        scene.rec = object : Scene.Rec {
            override fun tex(b: Bitmap): Int { texes[texes.size + 1] = b; return texes.size }
            override fun retex(id: Int, b: Bitmap) { texes[id] = b }
            override fun mesh(i: Int, rgb: Int, m: FloatArray) { ops += Op(i, rgb, m) }
            override fun quad(t: Int, m: FloatArray, c: FloatArray) { ops += Op(-1, 0, m, t, c) }
        }
        scene.onSurfaceCreated(null, null); scene.onSurfaceChanged(null, 1920, 1080); ops.clear(); scene.onDrawFrame(null)
        val out = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888); val g = out.img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(java.awt.image.RescaleOp(scene.bgTint, FloatArray(3), null).filter(javax.imageio.ImageIO.read(File(root, scene.backdrop)), null), 0, 0, 1920, 1080, null)
        val raw = File(root, "kit/mesh.bin").readBytes(); val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN); val n = bb.getInt(0); val cnt = IntArray(n) { bb.getInt(4 + it * 4) }; val first = IntArray(n); for (i in 1 until n) first[i] = first[i - 1] + cnt[i - 1]
        val base = 4 + n * 4; fun v(i: Int, k: Int) = bb.getFloat(base + i * 24 + k * 4)
        fun world(m: FloatArray, x: Float, y: Float, z: Float) = floatArrayOf(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14])
        fun screen(w: FloatArray): FloatArray? { val vp = scene.vp; val cw = vp[3] * w[0] + vp[7] * w[1] + vp[11] * w[2] + vp[15]; if (cw <= 0.01f) return null
            return floatArrayOf(((vp[0] * w[0] + vp[4] * w[1] + vp[8] * w[2] + vp[12]) / cw * 0.5f + 0.5f) * 1920f, (1f - ((vp[1] * w[0] + vp[5] * w[1] + vp[9] * w[2] + vp[13]) / cw * 0.5f + 0.5f)) * 1080f, cw) }
        class Tri(val d: Float, val p: Path2D.Float, val c: Color)
        val tris = ArrayList<Tri>()
        fun flush() { tris.sortByDescending { it.d }; for (t in tris) { g.color = t.c; g.fill(t.p); g.draw(t.p) }; tris.clear() }
        val glowId = scene.glow
        for (o in ops) {
            if (o.mesh >= 0) for (t in first[o.mesh] until first[o.mesh] + cnt[o.mesh] step 3) {
                val w = Array(3) { world(o.m, v(t + it, 0), v(t + it, 1), v(t + it, 2)) }; val s = Array(3) { screen(w[it]) ?: floatArrayOf(0f, 0f, -1f) }; if (s.any { it[2] < 0 }) continue
                val ax = w[1][0] - w[0][0]; val ay = w[1][1] - w[0][1]; val az = w[1][2] - w[0][2]; val bx = w[2][0] - w[0][0]; val by = w[2][1] - w[0][1]; val bz = w[2][2] - w[0][2]
                var nx = ay * bz - az * by; var ny = az * bx - ax * bz; var nz = ax * by - ay * bx; val l = Math.sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat(); if (l < 1e-9f) continue; nx /= l; ny /= l; nz /= l
                if (nx * (scene.eye[0] - w[0][0]) + ny * (scene.eye[1] - w[0][1]) + nz * (scene.eye[2] - w[0][2]) < 0) { nx = -nx; ny = -ny; nz = -nz }
                val k = 0.35f + 0.75f * maxOf(0f, nx * 0.25f + ny * 0.85f + nz * 0.46f)
                val p = Path2D.Float(); p.moveTo(s[0][0], s[0][1]); p.lineTo(s[1][0], s[1][1]); p.lineTo(s[2][0], s[2][1]); p.closePath()
                val big = maxOf(Math.abs(s[0][0] - s[1][0]), Math.abs(s[0][0] - s[2][0]), Math.abs(s[1][0] - s[2][0])) > 500f   // table-sized faces go down first
                tris += Tri((s[0][2] + s[1][2] + s[2][2]) / 3 + (if (big) 1000f else 0f), p, Color(minOf(255, ((o.rgb shr 16 and 255) * k).toInt()), minOf(255, ((o.rgb shr 8 and 255) * k).toInt()), minOf(255, ((o.rgb and 255) * k).toInt())))
            } else {
                flush(); val a = screen(world(o.m, -0.5f, 0f, -0.5f)); val b = screen(world(o.m, 0.5f, 0f, -0.5f)); val c = screen(world(o.m, -0.5f, 0f, 0.5f)); if (a == null || b == null || c == null) continue
                val al = o.c!![3].coerceIn(0f, 1f)
                if (o.tex == glowId) { val d = screen(world(o.m, 0.5f, 0f, 0.5f)) ?: continue; val cx = (a[0] + d[0]) / 2; val cy = (a[1] + d[1]) / 2; val rx = Math.abs(b[0] - a[0]) / 2 + 1f; val ry = maxOf(4f, Math.abs(c[1] - a[1]) / 2)
                    val col = Color(o.c[0], o.c[1], o.c[2], al * 0.8f); val tr = g.transform; g.translate(cx.toDouble(), cy.toDouble()); g.scale(1.0, (ry / rx).toDouble())
                    g.paint = java.awt.RadialGradientPaint(0f, 0f, rx, floatArrayOf(0f, 0.45f, 1f), arrayOf(col, Color(o.c[0], o.c[1], o.c[2], al * 0.45f), Color(o.c[0], o.c[1], o.c[2], 0f))); g.fillOval((-rx).toInt(), (-rx).toInt(), (2 * rx).toInt(), (2 * rx).toInt()); g.transform = tr; continue }
                val img = texes[o.tex]?.img ?: continue; val comp = g.composite; g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, al)
                val N = 14; val clip = g.clip
                for (j in 0 until N) for (i in 0 until N) { val u0 = i / N.toFloat(); val v0 = j / N.toFloat(); val d = 1f / N
                    val q0 = screen(world(o.m, u0 - 0.5f, 0f, v0 - 0.5f)) ?: continue; val q1 = screen(world(o.m, u0 + d - 0.5f, 0f, v0 - 0.5f)) ?: continue; val q2 = screen(world(o.m, u0 - 0.5f, 0f, v0 + d - 0.5f)) ?: continue; val q3 = screen(world(o.m, u0 + d - 0.5f, 0f, v0 + d - 0.5f)) ?: continue
                    val cell = Path2D.Float(); cell.moveTo(q0[0], q0[1]); cell.lineTo(q1[0], q1[1]); cell.lineTo(q3[0], q3[1]); cell.lineTo(q2[0], q2[1]); cell.closePath(); g.clip = clip; g.clip(java.awt.BasicStroke(1.5f).createStrokedShape(cell)); g.clip = clip; g.clip(cell)
                    val sx = (q1[0] - q0[0]) / (img.width * d); val sy = (q1[1] - q0[1]) / (img.width * d); val tx = (q2[0] - q0[0]) / (img.height * d); val ty = (q2[1] - q0[1]) / (img.height * d)
                    g.drawImage(img, AffineTransform(sx.toDouble(), sy.toDouble(), tx.toDouble(), ty.toDouble(), (q0[0] - sx * img.width * u0 - tx * img.height * v0).toDouble(), (q0[1] - sy * img.width * u0 - ty * img.height * v0).toDouble()), null) }
                g.clip = clip; g.composite = comp
            }
        }
        flush(); hud().paint(Canvas(out))
        val small = java.awt.image.BufferedImage(1280, 720, java.awt.image.BufferedImage.TYPE_INT_RGB); val sg = small.createGraphics(); sg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); sg.drawImage(out.img, 0, 0, 1280, 720, null)
        javax.imageio.ImageIO.write(small, "jpg", File(System.getProperty("shots"), "$name.jpg")); hub.shutdown()
    }

    /** The older games' TV layers, drawn over each game's own backdrop with a made-up game in progress. */
    private fun old(name: String, slug: String, hud: android.view.View) {
        val out = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888); val g = out.img.createGraphics()
        val bg = File("/tmp/gn-merged/assets/$slug/bg.jpg").takeIf { it.isFile } ?: File("/tmp/gn-merged/assets/$slug/table.jpg").takeIf { it.isFile }
        if (bg != null) g.drawImage(javax.imageio.ImageIO.read(bg), 0, 0, 1920, 1080, null) else { g.color = Color(10, 14, 48); g.fillRect(0, 0, 1920, 1080) }
        hud.javaClass.getDeclaredMethod("onDraw", Canvas::class.java).apply { isAccessible = true }.invoke(hud, Canvas(out))
        val small = java.awt.image.BufferedImage(960, 540, java.awt.image.BufferedImage.TYPE_INT_RGB); val sg = small.createGraphics(); sg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); sg.drawImage(out.img, 0, 0, 960, 540, null)
        javax.imageio.ImageIO.write(small, "jpg", File(System.getProperty("shots"), "$name.jpg"))
    }
    @Test fun olderGames() {
        if (System.getProperty("shots").orEmpty().isEmpty()) return
        Skin.loader = { p -> if (p.endsWith("web/gn.png")) File("/tmp/gn.png").inputStream() else (File("/tmp/gn-merged/assets", p).takeIf { it.isFile } ?: File(root, p).takeIf { it.isFile })?.inputStream() }
        val ctx = object : android.content.ContextWrapper(null) {}; val now = System.currentTimeMillis(); val nm = listOf("Trav", "Ems", "Damien", "Clarissa")
        fun <T> at(slug: String, f: ((String) -> java.io.InputStream?) -> T): T = f { p -> File("/tmp/gn-merged/assets/$slug", p).takeIf { it.isFile }?.inputStream() }
        at("ludo") { a -> val h = tv.onnow.ludo.Hub(0, a); h.snap = tv.onnow.ludo.Snap(2, nm.mapIndexed { i, n -> tv.onnow.ludo.SeatView(n, i, false, true, i % 3, 0) }, IntArray(16) { -2 }, 1, 0, 3, 1, IntArray(0), -1, "Ems rolled a six!", now, 0, 0); old("o_ludo", "ludo", tv.onnow.ludo.Hud(ctx, h)) }
        at("snakes") { a -> val h = tv.onnow.snakes.Hub(0, a); h.snap = tv.onnow.snakes.Snap(2, nm.mapIndexed { i, n -> tv.onnow.snakes.SeatView(n, i, false, true, 12 + i * 9, 0) }, IntArray(4) { 5 }, IntArray(4) { -1 }, 0, 0, 3, 1, 0, -1, "Down the snake!", now, 0, 0); old("o_snakes", "snakes", tv.onnow.snakes.Hud(ctx, h)) }
        at("fivesec") { a -> val h = tv.onnow.fivesecond.Hub(0, a); h.snap = tv.onnow.fivesecond.Snap(1, nm.mapIndexed { i, n -> tv.onnow.fivesecond.SeatView(n, i, 3 + i, true, 0, false, false) }, 0, 1, 2, now, "Name three things you find in a kitchen", "Trav", -1, "", 0, 0, false, -1, 0, 0); old("o_fivesec", "fivesec", tv.onnow.fivesecond.Hud(ctx, h)) }
        at("mousetrap") { a -> val h = tv.onnow.mousetrap.Hub(0, a); h.snap = tv.onnow.mousetrap.Snap(1, nm.mapIndexed { i, n -> tv.onnow.mousetrap.SeatView(n, i, 2 + i, i != 3, true, 4, 0) }, 0, 3, -1, 1, "Ems takes a cheese", now, 0); old("o_mouse", "mousetrap", tv.onnow.mousetrap.Hud(ctx, h))
            h.snap = tv.onnow.mousetrap.Snap(0, nm.take(3).mapIndexed { i, n -> tv.onnow.mousetrap.SeatView(n, i, 0, true, true, 0, 0) }, 0, 0, -1, 0, "", 0, 0); old("o_mouse0", "mousetrap", tv.onnow.mousetrap.Hud(ctx, h)) }
        at("chess") { a -> val h = tv.onnow.chess.Hub(0, a); val b = h.snap.board; old("o_chess0", "chess", tv.onnow.chess.Hud(ctx, h))
            h.snap = tv.onnow.chess.Snap(1, b, "Trav", "Ems", true, true, true, -1, -1, 0, -1, listOf("e4", "e5", "Nf3"), "", "", false, emptyList(), "", 0); old("o_chess", "chess", tv.onnow.chess.Hud(ctx, h)) }
        at("guesswho") { a -> val h = tv.onnow.guesswho.Hub(0, a); val d = h.snap.down; old("o_guess0", "guesswho", tv.onnow.guesswho.Hud(ctx, h))
            h.snap = tv.onnow.guesswho.Snap(2, nm.take(2).mapIndexed { i, n -> tv.onnow.guesswho.SeatView(n, i, true, 18, 0) }, 0, 0, 0, d, IntArray(2) { -1 }, -1, -1, "", 0, 0, 0); old("o_guess", "guesswho", tv.onnow.guesswho.Hud(ctx, h)) }
        at("battleships") { a -> val h = tv.onnow.battleships.Hub(0, a); h.snap = tv.onnow.battleships.Snap(2, nm.take(2).mapIndexed { i, n -> tv.onnow.battleships.SeatView(n, i, true, false, 4, 3, 0, true) }, 0, 0, Array(2) { IntArray(100) }, listOf(emptyList(), emptyList()), -1, 0, IntArray(0), 0, -1, 0, -1, "", 0, 0, 0); old("o_ships", "battleships", tv.onnow.battleships.Hud(ctx, h)) }
        at("decodables") { a -> val h = tv.onnow.decodables.Hub(0, a); h.snap = tv.onnow.decodables.Snap(2, listOf(listOf("Trav", "Ems"), listOf("Damien")), intArrayOf(3, 2), 10, 2, 1, 0, emptyList(), 1, 0, 0, "Sunflower", "Clarissa", 1, -1, "", 0, 0); old("o_decod", "decodables", tv.onnow.decodables.Hud(ctx, h)) }
        at("monopoly") { a -> val h = tv.onnow.monopoly.Hub(0, a); val sv = (nm + listOf("Computer 1", "Computer 2")).mapIndexed { i, n -> tv.onnow.monopoly.SeatView(n, i, i > 3, true, 1500 - i * 120, i * 3, false, false, 0, 1800, false, i) }
            h.snap = tv.onnow.monopoly.Snap(2, sv, 1, 0, 3, 4, 1, IntArray(40) { -1 }, IntArray(40), BooleanArray(40), -1, "Ems passed GO", now, 0, 1, 0, "", 0, 6, 0, "", 0, 0, "Ems to roll"); old("o_mono", "monopoly", tv.onnow.monopoly.Hud(ctx, h))
            h.snap = tv.onnow.monopoly.Snap(0, sv.take(6), -1, 0, 1, 1, 0, IntArray(40) { -1 }, IntArray(40), BooleanArray(40), -1, "", 0, 0, 1, 0, "", 0, -1, 0, "", 0, 0, ""); old("o_mono0", "monopoly", tv.onnow.monopoly.Hud(ctx, h)) }
        at("party") { a -> val h = tv.onnow.party.Hub(0, a); h.snap = tv.onnow.party.Snap(1, (nm + listOf("Bot A", "Bot B")).mapIndexed { i, n -> tv.onnow.party.SeatView(n, i, 7 - i, i > 3, true, 0) }, 0, 1, 0, 54, 0, -1, 1, "", 0, 0); old("o_party", "party", tv.onnow.party.Hud(ctx, h))
            h.snap = tv.onnow.party.Snap(0, nm.mapIndexed { i, n -> tv.onnow.party.SeatView(n, i, 0, false, true, 0) }, 0, 1, 0, 54, 0, -1, 0, "", 0, 0); old("o_party0", "party", tv.onnow.party.Hud(ctx, h)) }
        if (System.getProperty("game").orEmpty().let { it.isEmpty() || it == "c4" }) tv.onnow.connect4.Hub(0, asset).let { h -> shot("c4", h, tv.onnow.connect4.Table(ctx, h), { tv.onnow.connect4.Hud(ctx, h) }, nm.take(2)) { } }
    }
    /** Draws the home screen in each place the join code appears and reads the code back out of the picture, at 1080p and 720p. */
    @Test fun homeCodeScans() {
        Skin.loader = { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        val ctx = object : android.content.ContextWrapper(null) {}; val hub = Hub(0) { null }; val home = Home(ctx, hub); val url = "http://192.168.100.123:8200"; home.url = url
        fun read(img: java.awt.image.BufferedImage): String? { val px = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
            return runCatching { com.google.zxing.qrcode.QRCodeReader().decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(com.google.zxing.RGBLuminanceSource(img.width, img.height, px))), mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true)).text }.getOrNull() }
        fun check(name: String) {
            val out = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888); home.javaClass.getDeclaredMethod("onDraw", Canvas::class.java).apply { isAccessible = true }.invoke(home, Canvas(out))
            val small = java.awt.image.BufferedImage(1280, 720, java.awt.image.BufferedImage.TYPE_INT_RGB); val sg = small.createGraphics(); sg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); sg.drawImage(out.img, 0, 0, 1280, 720, null)
            System.getProperty("shots").orEmpty().takeIf { it.isNotEmpty() }?.let { javax.imageio.ImageIO.write(small, "jpg", File(it, "$name.jpg")) }
            org.junit.Assert.assertEquals("$name at 1080p", url, read(out.img)); org.junit.Assert.assertEquals("$name at 720p", url, read(small))
        }
        check("home"); val K = android.view.KeyEvent.KEYCODE_DPAD_UP
        home.key(K); home.key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT); home.key(android.view.KeyEvent.KEYCODE_DPAD_CENTER); check("home_join"); home.key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        home.key(K); home.key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT); repeat(40) { home.javaClass.getDeclaredMethod("onDraw", Canvas::class.java).apply { isAccessible = true }.invoke(home, Canvas(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))) }; check("home_all")
        hub.runCatching { stop() }
    }
    /** Adults Only stays shut without the PIN, locks again when left, and the owner's code clears a forgotten PIN. */
    @Test fun adultsOnlyPin() {
        Skin.loader = { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        val ctx = object : android.content.ContextWrapper(null) {}; val hub = Hub(0) { null }; val home = Home(ctx, hub); var saved: String? = null; home.loadPin = { saved }; home.savePin = { saved = it }
        var launched: GameInfo? = null; home.onLaunch = { launched = it }; val K = android.view.KeyEvent.KEYCODE_0
        val U = android.view.KeyEvent.KEYCODE_DPAD_UP; val D = android.view.KeyEvent.KEYCODE_DPAD_DOWN; val R = android.view.KeyEvent.KEYCODE_DPAD_RIGHT; val OK = android.view.KeyEvent.KEYCODE_DPAD_CENTER; val B = android.view.KeyEvent.KEYCODE_BACK
        fun k(vararg c: Int) = c.forEach { home.key(it) }
        fun type(s: String) = s.forEach { home.key(K + (it - '0')) }
        fun open() = home.javaClass.getDeclaredField("open").apply { isAccessible = true }.getBoolean(home)
        fun snap(name: String) { val dir = System.getProperty("shots").orEmpty().takeIf { it.isNotEmpty() } ?: return
            val out = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888); repeat(30) { home.javaClass.getDeclaredMethod("onDraw", Canvas::class.java).apply { isAccessible = true }.invoke(home, Canvas(out)) }
            val small = java.awt.image.BufferedImage(1280, 720, java.awt.image.BufferedImage.TYPE_INT_RGB); val sg = small.createGraphics(); sg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); sg.drawImage(out.img, 0, 0, 1280, 720, null); javax.imageio.ImageIO.write(small, "jpg", File(dir, "$name.jpg")) }
        org.junit.Assert.assertTrue("adult games are not in the family library", Home.GAMES.none { g -> Home.ADULT.any { it.slug == g.slug } })
        var left = false; home.onLeave = { left = true; home.lock() }
        k(U, U, R, R, R); org.junit.Assert.assertFalse("the board games cannot reach Adults Only", home.adult)
        home.enter(true); org.junit.Assert.assertTrue(home.adult); org.junit.Assert.assertFalse(open()); k(U, U, U); snap("adult_set"); org.junit.Assert.assertNull(launched)
        type("1234"); type("1235"); org.junit.Assert.assertNull("a mistyped confirmation saves nothing", saved); org.junit.Assert.assertFalse(open())
        type("1234"); type("1234"); org.junit.Assert.assertEquals(Home.sha("onnow-gn-pin:1234"), saved); org.junit.Assert.assertTrue(open()); k(R); snap("adult_open"); k(OK); org.junit.Assert.assertEquals("tod", launched?.slug)
        home.lock(); org.junit.Assert.assertFalse("locks when left", open()); type("0000"); org.junit.Assert.assertFalse(open()); snap("adult_wrong"); type("1234"); org.junit.Assert.assertTrue(open())
        k(U, U); org.junit.Assert.assertTrue("Up cannot leave Adults Only", home.adult && open())
        k(B); org.junit.Assert.assertTrue("Back hands over to the chooser", left); org.junit.Assert.assertFalse("Back locks it", open()); launched = null
        home.enter(false); k(OK); org.junit.Assert.assertEquals("monopoly", launched?.slug); org.junit.Assert.assertTrue(Home.GAMES.none { it.slug == "retro" }); snap("home_two_tabs"); launched = null
        org.junit.Assert.assertFalse("Back on the board games is left to the activity", home.key(B))
        home.enter(true); org.junit.Assert.assertFalse(open()); k(D, D, D, R, OK); snap("adult_reset"); type("00000000"); org.junit.Assert.assertNotNull(saved); type(File("/app/memory/gn_reset_code.txt").readText().trim()); org.junit.Assert.assertNull("the owner's code clears the PIN", saved); org.junit.Assert.assertFalse(open())
        type("4321"); type("4321"); org.junit.Assert.assertEquals(Home.sha("onnow-gn-pin:4321"), saved); org.junit.Assert.assertTrue(open())
        home.lock(); repeat(5) { type("0000") }; type("4321"); org.junit.Assert.assertFalse("five misses pause the keypad", open())
        hub.runCatching { stop() }
    }
    /** The opening chooser: three worlds, Left/Right moves and stops at the ends, OK reports the card. */
    @Test fun spotlight() {
        Skin.loader = { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        val v = Spotlight(object : android.content.ContextWrapper(null) {}); val got = ArrayList<Int>(); v.onPick = { got += it }
        val L = android.view.KeyEvent.KEYCODE_DPAD_LEFT; val R = android.view.KeyEvent.KEYCODE_DPAD_RIGHT; val OK = android.view.KeyEvent.KEYCODE_DPAD_CENTER
        org.junit.Assert.assertEquals(0, v.focus); v.key(L); org.junit.Assert.assertEquals(0, v.focus); v.key(OK); v.key(R); v.key(OK); v.key(R); v.key(R); org.junit.Assert.assertEquals(2, v.focus); v.key(OK)
        org.junit.Assert.assertEquals(listOf(0, 1, 2), got); org.junit.Assert.assertFalse("Back is left to the system", v.key(android.view.KeyEvent.KEYCODE_BACK))
        val dir = System.getProperty("shots").orEmpty().takeIf { it.isNotEmpty() } ?: return
        for (i in 0..2) { v.show(i); val out = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888); v.javaClass.getDeclaredMethod("onDraw", Canvas::class.java).apply { isAccessible = true }.invoke(v, Canvas(out))
            val im = java.awt.image.BufferedImage(1920, 1080, java.awt.image.BufferedImage.TYPE_INT_RGB); im.createGraphics().drawImage(out.img, 0, 0, null); javax.imageio.ImageIO.write(im, "jpg", File(dir, "spotlight_$i.jpg")) }
    }
    @Test fun retroLoading() {
        val dir = System.getProperty("shots").orEmpty().takeIf { it.isNotEmpty() } ?: return
        val v = tv.onnow.retro.Loading(object : android.content.ContextWrapper(null) {})
        for ((name, d) in listOf("retro_loading_a" to 0, "retro_loading_b" to 120)) { v.done = d; v.total = if (d > 0) 325 else 0
            val out = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888); val cv = Canvas(out); repeat(40) { v.paint(cv, 1280f, 720f, 1.3f) }
            val im = java.awt.image.BufferedImage(1280, 720, java.awt.image.BufferedImage.TYPE_INT_RGB); im.createGraphics().drawImage(out.img, 0, 0, null); javax.imageio.ImageIO.write(im, "jpg", File(dir, "$name.jpg")) }
    }
    /** Touchscreen: tabs, the PIN pad, tiles in the row and the grid, and Play Now all answer to a tap. */
    @Test fun touchHome() {
        Skin.loader = { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        val ctx = object : android.content.ContextWrapper(null) {}; val hub = Hub(0) { null }; val home = Home(ctx, hub); var saved: String? = null; home.loadPin = { saved }; home.savePin = { saved = it }
        var launched: GameInfo? = null; home.onLaunch = { launched = it }
        fun open() = home.javaClass.getDeclaredField("open").apply { isAccessible = true }.getBoolean(home)
        fun digit(c: Char) { val i = if (c == '0') 10 else c - '1'; home.tap(960f + (i % 3 - 1) * 196f, 456f + (i / 3) * 100f + 43f) }
        home.tap(1270f, 67f); org.junit.Assert.assertFalse("no Adults tab on the bar", home.adult); home.enter(true); org.junit.Assert.assertFalse(open()); home.tap(200f, 800f); org.junit.Assert.assertNull("locked tiles cannot be tapped", launched)
        "1470".forEach { digit(it) }; "1470".forEach { digit(it) }; org.junit.Assert.assertEquals(Home.sha("onnow-gn-pin:1470"), saved); org.junit.Assert.assertTrue(open())
        home.tap(30f + 2 * (Home.TW + Home.GAP) + 50f, 800f); org.junit.Assert.assertEquals("meme", launched?.slug)
        home.tap(800f, 67f); org.junit.Assert.assertTrue("the bar is not there in Adults Only", home.adult); home.enter(false); org.junit.Assert.assertFalse("leaving locks it", open()); home.tap(1000f, 67f); home.tap(60f * 0.617f + 20f, 380f * 0.617f + 20f); org.junit.Assert.assertEquals(Home.GAMES[0].slug, launched?.slug)
        home.tap((60f + 1 * (Home.TW + Home.GAP) + 30f) * 0.617f, (380f + (Home.TH + 30f) + 30f) * 0.617f); org.junit.Assert.assertEquals(Home.GAMES[9].slug, launched?.slug)
        home.tap(800f, 67f); launched = null; home.tap(200f, 480f); org.junit.Assert.assertNotNull("Play Now", launched)
        launched = null; home.tap(30f + (Home.TW + Home.GAP) + 40f, 800f); org.junit.Assert.assertEquals(Home.GAMES[1].slug, launched?.slug)
        launched = null; home.tap(1000f, 300f); org.junit.Assert.assertNull("a tap on empty space does nothing", launched)
        hub.runCatching { stop() }
    }
    @Test fun shots() {
        if (System.getProperty("shots").orEmpty().isEmpty()) return
        val ctx = object : android.content.ContextWrapper(null) {}; val four = listOf("Trav", "Ems", "Damien", "Clarissa"); val only = System.getProperty("game").orEmpty()
        fun want(s: String) = only.isEmpty() || s.startsWith(only)
        System.getProperty("face").orEmpty().takeIf { it.isNotEmpty() }?.let { Faces.photo("Trav", File(it).readBytes()); Faces.avatar("Ems", 6) }
        if (want("yz")) tv.onnow.yahtzee.Hub(0, asset).let { h -> shot("yz", h, tv.onnow.yahtzee.Table(ctx, h), { tv.onnow.yahtzee.Hud(ctx, h) }, four) {
            h.cards[0][0] = 1; h.cards[0][1] = 4; h.cards[0][2] = 9; h.cards[0][4] = 15; h.cards[0][8] = 25; h.cards[1][5] = 18; h.turn = 0; h.left = 1; intArrayOf(4, 3, 1, 6, 4).copyInto(h.dice); h.held[1] = true; h.held[3] = true } }
        if (want("ck")) tv.onnow.draughts.Hub(0, asset).let { h -> shot("ck", h, tv.onnow.draughts.Table(ctx, h), { tv.onnow.draughts.Hud(ctx, h) }, four.take(2)) { h.opt = 1; h.select(0, 0) } }
        if (want("yz0")) tv.onnow.yahtzee.Hub(0, asset).let { h -> shot("yz0", h, tv.onnow.yahtzee.Table(ctx, h), { tv.onnow.yahtzee.Hud(ctx, h) }, four.take(2)) { h.bots = 1 } }
        if (want("wf0")) tv.onnow.wheel.Hub(0, asset).let { h -> shot("wf0", h, tv.onnow.wheel.Table(ctx, h), { tv.onnow.wheel.Hud(ctx, h) }, four.take(2)) { h.bots = 1 } }
        if (want("pic0")) tv.onnow.draw.Hub(0, asset).let { h -> shot("pic0", h, tv.onnow.draw.Table(ctx, h), { tv.onnow.draw.Hud(ctx, h) }, four) { } }
        if (want("tp0")) tv.onnow.trivia.Hub(0, asset).let { h -> shot("tp0", h, tv.onnow.trivia.Table(ctx, h), { tv.onnow.trivia.Hud(ctx, h) }, four.take(2)) { h.bots = 1 } }
        if (want("lg0")) tv.onnow.logo.Hub(0, asset).let { h -> shot("lg0", h, tv.onnow.logo.Table(ctx, h), { tv.onnow.logo.Hud(ctx, h) }, four) { } }
        if (want("lg")) tv.onnow.logo.Hub(0, asset).let { h -> shot("lg", h, tv.onnow.logo.Table(ctx, h), { tv.onnow.logo.Hud(ctx, h) }, four) {
            h.card = h.cards.first { it.pic == "billabong" }; h.qm = 3; h.first = 0; h.cur = 1; h.qi = 1; h.res[0] = 0; h.pos[0] = 9; h.pos[1] = 14; h.pos[2] = 30; h.pos[3] = 44; h.step = 0; h.msg = "" } }
        if (want("lg2")) tv.onnow.logo.Hub(0, asset).let { h -> shot("lg2", h, tv.onnow.logo.Table(ctx, h), { tv.onnow.logo.Hud(ctx, h) }, four + listOf("Kai", "Mia")) {
            h.card = h.cards.first { it.type == 'T' }; h.qm = 0; h.cur = 2; h.qi = 3; h.res[0] = 1; h.res[1] = -2; h.res[2] = 2; h.got = 2; h.step = 1; h.until = Long.MAX_VALUE; h.pos[1] = 3; h.pos[2] = 21; h.msg = "" } }
        if (want("ta0")) tv.onnow.tapple.Hub(0, asset).let { h -> shot("ta0", h, tv.onnow.tapple.Table(ctx, h), { tv.onnow.tapple.Hud(ctx, h) }, four) { } }
        if (want("ta")) tv.onnow.tapple.Hub(0, asset).let { h -> shot("ta", h, tv.onnow.tapple.Table(ctx, h), { tv.onnow.tapple.Hud(ctx, h) }, four) {
            h.starter = 0; h.start(0, System.currentTimeMillis()); for (i in intArrayOf(0, 3, 11, 15)) h.press(h.cur, i, System.currentTimeMillis()); h.alive[3] = false; h.won[0] = 2; h.won[1] = 1; h.msg = "" } }
        tv.onnow.kit.Skin.roomUrl = "http://192.168.100.123:8200"
        if (want("tt")) tv.onnow.trumps.Hub(0, asset).let { h -> shot("tt", h, tv.onnow.trumps.Table(ctx, h), { tv.onnow.trumps.Hud(ctx, h) }, four.take(2)) { h.hands[0][0] = 0; h.hands[1][0] = 1; h.turn = 0; h.step = 0; h.pick(0, 2, System.currentTimeMillis()); h.msg = "" } }
        if (want("hm")) tv.onnow.hangman.Hub(0, asset).let { h -> shot("hm", h, tv.onnow.hangman.Table(ctx, h), { tv.onnow.hangman.Hud(ctx, h) }, four) { h.word = "JURASSIC PARK"; h.cat = "Movies"; h.guessed.fill(false); for (c in "JRASPBTM") h.guessed[c - 'A'] = true; h.wrong = 3; h.turn = 0; h.pts[0] = 1250; h.pts[1] = 980; h.pts[2] = 760; h.pts[3] = 540; h.msg = "" } }
        if (want("tr")) tv.onnow.trouble.Hub(0, asset).let { h -> shot("tr", h, tv.onnow.trouble.Table(ctx, h), { tv.onnow.trouble.Hud(ctx, h) }, four) { h.pegs[0] = intArrayOf(3, 12, -1, 29); h.pegs[1] = intArrayOf(8, -1, -1, 20); h.pegs[2] = intArrayOf(25, 28, 30, -1); h.pegs[3] = intArrayOf(0, 16, -1, -1); h.turn = 0; h.step = 1; h.die = 5; h.popAt = 0; h.msg = "" } }
        if (want("tr0")) tv.onnow.trouble.Hub(0, asset).let { h -> shot("tr0", h, tv.onnow.trouble.Table(ctx, h), { tv.onnow.trouble.Hud(ctx, h) }, four.take(2)) { } }
        val t0 = System.currentTimeMillis()
        if (want("xc0")) tv.onnow.cah.Hub(0, asset).let { h -> shot("xc0", h, tv.onnow.adult.JudgeTable(ctx, h), { tv.onnow.adult.JudgeHud(ctx, h, "CARDS AGAINST HUMANITY", "cah") }, four) { } }
        if (want("xc")) tv.onnow.cah.Hub(0, asset).let { h -> shot("xc", h, tv.onnow.adult.JudgeTable(ctx, h), { tv.onnow.adult.JudgeHud(ctx, h, "CARDS AGAINST HUMANITY", "cah") }, four) { for (s in 0..3) if (s != h.judge) h.act(h.seats[s], s, "play", org.json.JSONObject().put("i", 0), t0); h.msg = "" } }
        if (want("xm")) tv.onnow.meme.Hub(0, asset).let { h -> shot("xm", h, tv.onnow.adult.JudgeTable(ctx, h), { tv.onnow.adult.JudgeHud(ctx, h, "WHAT DO YOU MEME?", "meme") }, four) { h.pic = 0; for (s in 0..3) if (s != h.judge) h.act(h.seats[s], s, "play", org.json.JSONObject().put("i", 0), t0); h.act(h.seats[h.judge], h.judge, "pick", org.json.JSONObject().put("i", 1), t0); h.msg = "" } }
        if (want("xt1")) tv.onnow.tod.Hub(0, asset).let { h -> shot("xt1", h, tv.onnow.tod.Table(ctx, h), { tv.onnow.tod.Hud(ctx, h) }, four) { } }
        if (want("xt")) tv.onnow.tod.Hub(0, asset).let { h -> shot("xt", h, tv.onnow.tod.Table(ctx, h), { tv.onnow.tod.Hud(ctx, h) }, four) { h.act(h.seats[0], 0, "choose", org.json.JSONObject().put("k", 1), t0) } }
        if (want("xn1")) tv.onnow.never.Hub(0, asset).let { h -> shot("xn1", h, tv.onnow.never.Table(ctx, h), { tv.onnow.never.Hud(ctx, h) }, four) { h.act(h.seats[0], 0, "ans", org.json.JSONObject().put("v", 1), t0) } }
        if (want("xn")) tv.onnow.never.Hub(0, asset).let { h -> shot("xn", h, tv.onnow.never.Table(ctx, h), { tv.onnow.never.Hud(ctx, h) }, four) { for (s in 0..3) h.act(h.seats[s], s, "ans", org.json.JSONObject().put("v", if (s == 2) 0 else 1), t0) } }
        if (want("xf")) tv.onnow.five18.Hub(0, asset).let { h -> shot("xf", h, tv.onnow.five18.Table(ctx, h), { tv.onnow.five18.Hud(ctx, h) }, four) { h.act(h.seats[0], 0, "go", org.json.JSONObject().put("v", 0), t0); h.act(h.seats[0], 0, "tap", org.json.JSONObject().put("v", 0), t0); h.act(h.seats[0], 0, "tap", org.json.JSONObject().put("v", 0), t0) } }
        if (want("dm")) tv.onnow.dominoes.Hub(0, asset).let { h -> shot("dm", h, tv.onnow.dominoes.Table(ctx, h), { tv.onnow.dominoes.Hud(ctx, h) }, four) { h.rng.setSeed(5); h.deal(System.currentTimeMillis()); repeat(60) { h.auto(h.turn, System.currentTimeMillis()) }; h.pts[0] = 42; h.pts[1] = 36; h.msg = "" } }
        if (want("dm0")) tv.onnow.dominoes.Hub(0, asset).let { h -> shot("dm0", h, tv.onnow.dominoes.Table(ctx, h), { tv.onnow.dominoes.Hud(ctx, h) }, four.take(2)) { } }
        if (want("bi")) tv.onnow.bingo.Hub(0, asset).let { h -> shot("bi", h, tv.onnow.bingo.Table(ctx, h), { tv.onnow.bingo.Hud(ctx, h) }, four) { for (n in intArrayOf(71, 52, 36, 27, 9, 14)) h.called += n; h.calledAt = 0; h.wins[1] = 1; h.msg = "" } }
        if (want("bi0")) tv.onnow.bingo.Hub(0, asset).let { h -> shot("bi0", h, tv.onnow.bingo.Table(ctx, h), { tv.onnow.bingo.Hud(ctx, h) }, four.take(2)) { } }
        if (want("ml")) tv.onnow.million.Hub(0, asset).let { h -> shot("ml", h, tv.onnow.million.Table(ctx, h), { tv.onnow.million.Hud(ctx, h) }, four) { h.qn = 4; h.q = h.bank[0]; h.options = listOf("Venus", "Mars", "Jupiter", "Saturn"); h.right = 1; h.ans[0] = 1; h.ans[2] = 0; for (i in 0..3) h.prize[i] = 500; h.until = System.currentTimeMillis() + 21000; h.msg = "" } }
        if (want("ml0")) tv.onnow.million.Hub(0, asset).let { h -> shot("ml0", h, tv.onnow.million.Table(ctx, h), { tv.onnow.million.Hud(ctx, h) }, four.take(2)) { } }
        if (want("hm0")) tv.onnow.hangman.Hub(0, asset).let { h -> shot("hm0", h, tv.onnow.hangman.Table(ctx, h), { tv.onnow.hangman.Hud(ctx, h) }, four.take(2)) { } }
        if (want("dl")) tv.onnow.deal.Hub(0, asset).let { h -> shot("dl", h, tv.onnow.deal.Table(ctx, h), { tv.onnow.deal.Hud(ctx, h) }, four.take(1)) { val now = System.currentTimeMillis(); h.pick(0, 6, now); for (c in listOf(0, 3, 9, 13, 20, 22)) h.pick(0, c, now); h.msg = "" } }
        if (want("dl1")) tv.onnow.deal.Hub(0, asset).let { h -> shot("dl1", h, tv.onnow.deal.Table(ctx, h), { tv.onnow.deal.Hud(ctx, h) }, four) { val now = System.currentTimeMillis(); h.pick(0, 6, now); h.pick(0, 2, now); h.pick(0, 17, now); h.msg = "" } }
        if (want("dl0")) tv.onnow.deal.Hub(0, asset).let { h -> shot("dl0", h, tv.onnow.deal.Table(ctx, h), { tv.onnow.deal.Hud(ctx, h) }, four.take(2)) { } }
        if (want("sg")) tv.onnow.scatter.Hub(0, asset).let { h -> shot("sg", h, tv.onnow.scatter.Table(ctx, h), { tv.onnow.scatter.Hud(ctx, h) }, four) { h.letter = 'S'; h.cats = tv.onnow.scatter.Hub.CATS.take(8)
            val a = listOf(listOf("Sushi", "Shrek", "Shakira", "Spain", "Soap", "Soccer", "Success", "Snake"), listOf("Sausage", "Star Wars", "Sam Smith", "Sweden", "Shampoo", "Soccer", "Saturday", "Shark"), listOf("Salad", "Scream", "", "Spain", "Sink", "Surfing", "School's out", "Seal"), listOf("Steak", "Shrek", "Sia", "Samoa", "Towel", "Squash", "Santa", "Sloth"))
            for (s in 0..3) for (c in 0..7) h.act(h.seats[s], s, "ans", org.json.JSONObject().put("i", c).put("v", a[s][c]), System.currentTimeMillis()); for (s in 0..3) h.act(h.seats[s], s, "done", org.json.JSONObject(), System.currentTimeMillis())
            repeat(4) { h.act(h.seats[0], 0, "next", org.json.JSONObject(), System.currentTimeMillis()) }; h.msg = "" } }
        if (want("sg1")) tv.onnow.scatter.Hub(0, asset).let { h -> shot("sg1", h, tv.onnow.scatter.Table(ctx, h), { tv.onnow.scatter.Hud(ctx, h) }, four.take(3)) { h.act(h.seats[0], 0, "ans", org.json.JSONObject().put("i", 0).put("v", "x"), System.currentTimeMillis()); h.msg = "" } }
        if (want("sg0")) tv.onnow.scatter.Hub(0, asset).let { h -> shot("sg0", h, tv.onnow.scatter.Table(ctx, h), { tv.onnow.scatter.Hud(ctx, h) }, four.take(2)) { } }
        if (want("sc")) tv.onnow.scrabble.Hub(0, asset).let { h -> shot("sc", h, tv.onnow.scrabble.Table(ctx, h), { tv.onnow.scrabble.Hud(ctx, h) }, four) { h.autoAll = true; var t = System.currentTimeMillis(); repeat(14) { t += 3000; h.tick(t) }; h.autoAll = false; h.msg = "" } }
        if (want("sc0")) tv.onnow.scrabble.Hub(0, asset).let { h -> shot("sc0", h, tv.onnow.scrabble.Table(ctx, h), { tv.onnow.scrabble.Hud(ctx, h) }, four.take(2)) { } }
        if (want("tt4")) tv.onnow.trumps.Hub(0, asset).let { h -> shot("tt4", h, tv.onnow.trumps.Table(ctx, h), { tv.onnow.trumps.Hud(ctx, h) }, four) { h.seats[1].on = false } }
        if (want("tt0")) tv.onnow.trumps.Hub(0, asset).let { h -> shot("tt0", h, tv.onnow.trumps.Table(ctx, h), { tv.onnow.trumps.Hud(ctx, h) }, four.take(1)) { } }
        if (want("bg")) tv.onnow.backgammon.Hub(0, asset).let { h -> shot("bg", h, tv.onnow.backgammon.Table(ctx, h), { tv.onnow.backgammon.Hud(ctx, h) }, four.take(2)) { h.turn = 0; h.step = 0; h.roll(0, System.currentTimeMillis() - 2000, 6, 4); h.move(0, 23, 6, 0); h.b.bar[1] = 1; h.b.off[0] = 3; h.b.off[1] = 2; h.msg = "" } }
        if (want("bg0")) tv.onnow.backgammon.Hub(0, asset).let { h -> shot("bg0", h, tv.onnow.backgammon.Table(ctx, h), { tv.onnow.backgammon.Hud(ctx, h) }, four.take(1)) { } }
        if (want("so")) tv.onnow.solitaire.Hub(0, asset).let { h -> shot("so", h, tv.onnow.solitaire.Table(ctx, h), { tv.onnow.solitaire.Hud(ctx, h) }, four.take(1)) { h.rng.setSeed(7); h.begin(System.currentTimeMillis() - 95000); repeat(4) { h.d.deal() }; for (i in h.d.cols) { val t = h.d.best(i, 1); if (t >= 0) h.d.move(i, 1, t) } } }
        if (want("sp")) tv.onnow.solitaire.Hub(0, asset).let { h -> shot("sp", h, tv.onnow.solitaire.Table(ctx, h), { tv.onnow.solitaire.Hud(ctx, h) }, four.take(1)) { h.opt = 3; h.rng.setSeed(7); h.begin(System.currentTimeMillis() - 95000); h.d.deal(); h.d.done = 2 } }
        if (want("fc")) tv.onnow.solitaire.Hub(0, asset).let { h -> shot("fc", h, tv.onnow.solitaire.Table(ctx, h), { tv.onnow.solitaire.Hud(ctx, h) }, four.take(1)) { h.opt = 4; h.rng.setSeed(7); h.begin(System.currentTimeMillis() - 95000); h.d.move(8, 1, 0); h.d.move(9, 1, 1) } }
        if (want("cl")) tv.onnow.cluedo.Hub(0, asset).let { h -> shot("cl", h, tv.onnow.cluedo.Table(ctx, h), { tv.onnow.cluedo.Hud(ctx, h) }, four) { val now = System.currentTimeMillis(); h.bots = 2
            h.room[0] = 7; h.room[2] = 1; h.cell[3] = tv.onnow.cluedo.House.sq(16, 9); h.room[4] = 4; h.turn = 0; h.step = 2; h.dice[0] = 5; h.dice[1] = 3; h.rolledAt = now - 3000; h.suggest(0, 5, 10, now); h.msg = "" } }
        if (want("cl0")) tv.onnow.cluedo.Hub(0, asset).let { h -> shot("cl0", h, tv.onnow.cluedo.Table(ctx, h), { tv.onnow.cluedo.Hud(ctx, h) }, four.take(2)) { } }
        if (want("ck0")) tv.onnow.draughts.Hub(0, asset).let { h -> shot("ck0", h, tv.onnow.draughts.Table(ctx, h), { tv.onnow.draughts.Hud(ctx, h) }, four.take(2)) { h.opt = 1 } }
        if (want("wf")) tv.onnow.wheel.Hub(0, asset).let { h -> shot("wf", h, tv.onnow.wheel.Table(ctx, h), { tv.onnow.wheel.Hud(ctx, h) }, four.take(3)) {
            h.puzzle = "BACK TO THE FUTURE"; h.cat = "FILM & TV"; "TBCKHE".forEach { h.guessed[it - 'A'] = true }; h.money[0] = 1250; h.bank[1] = 800; h.money[2] = 600; h.turn = 0; h.step = 0 } }
        if (want("pic")) tv.onnow.draw.Hub(0, asset).let { h -> shot("pic", h, tv.onnow.draw.Table(ctx, h), { tv.onnow.draw.Hud(ctx, h) }, four) {
            h.step = 1; h.endsAt = System.currentTimeMillis() + 45000; h.word = "beach"; h.scores[0] = 6; h.scores[1] = 4
            val s = tv.onnow.draw.Stroke(tv.onnow.draw.Hub.INK[0], 0.011f); for (i in 0..40) { s.pts += 0.2f + i * 0.012f; s.pts += 0.6f - 0.3f * Math.sin(i / 13.0).toFloat() }; h.strokes += s; h.ver++ } }
        if (want("tp")) tv.onnow.trivia.Hub(0, asset).let { h -> shot("tp", h, tv.onnow.trivia.Table(ctx, h), { tv.onnow.trivia.Hud(ctx, h) }, four) {
            h.turn = 1; h.pos[0] = 3; h.pos[1] = 5; h.pos[2] = 14; h.pos[3] = 22; h.wedges[0][0] = true; h.wedges[0][2] = true; h.wedges[1][4] = true; h.asked = 4
            h.q = tv.onnow.trivia.Q(1, "Which actor played the role of Iron Man in the Marvel Cinematic Universe?", "Robert Downey Jr.", listOf("Chris Evans", "Mark Ruffalo", "Chris Hemsworth")); h.options = listOf("Chris Evans", "Robert Downey Jr.", "Mark Ruffalo", "Chris Hemsworth"); h.right = 1; h.step = 2; h.until = System.currentTimeMillis() + 20000 } }
    }
}

package tv.onnow.chess

import java.util.Random
import kotlin.math.abs
import kotlin.math.min

/** Full chess rules plus a small computer opponent. Squares run a1 = 0 … h8 = 63; white pieces are 1..6 (P N B R Q K), black are negative. */
class Chess {
    companion object {
        private val DF = intArrayOf(1, -1, 0, 0, 1, 1, -1, -1); private val DR = intArrayOf(0, 0, 1, -1, 1, -1, 1, -1)
        private fun hops(s: Int, d: IntArray): IntArray { val o = ArrayList<Int>(); for (i in d.indices step 2) { val f = s % 8 + d[i]; val r = s / 8 + d[i + 1]; if (f in 0..7 && r in 0..7) o += r * 8 + f }; return o.toIntArray() }
        private fun ray(s: Int, df: Int, dr: Int): IntArray { val o = ArrayList<Int>(); var f = s % 8 + df; var r = s / 8 + dr; while (f in 0..7 && r in 0..7) { o += r * 8 + f; f += df; r += dr }; return o.toIntArray() }
        val KN = Array(64) { hops(it, intArrayOf(1, 2, 2, 1, 2, -1, 1, -2, -1, -2, -2, -1, -2, 1, -1, 2)) }
        val KG = Array(64) { hops(it, intArrayOf(1, 0, 1, 1, 0, 1, -1, 1, -1, 0, -1, -1, 0, -1, 1, -1)) }
        val RAY = Array(64) { s -> Array(8) { d -> ray(s, DF[d], DR[d]) } }
        private val MASK = IntArray(64) { 15 }.also { it[0] = 13; it[7] = 14; it[4] = 12; it[56] = 7; it[63] = 11; it[60] = 3 }
        val VAL = intArrayOf(0, 100, 320, 330, 500, 900, 0)
        const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        fun from(m: Int) = m and 63
        fun dest(m: Int) = m shr 6 and 63
        fun promo(m: Int) = m shr 12 and 7
        fun flag(m: Int) = m shr 15
        fun name(sq: Int) = "${'a' + (sq and 7)}${1 + (sq shr 3)}"
    }

    val b = IntArray(64)
    var white = true
    var castle = 15
    var ep = -1
    var half = 0
    var wk = 4; var bk = 60
    val keys = ArrayList<Long>()
    private val capS = IntArray(256); private val stS = IntArray(256); private var sp = 0
    private val mv = Array(80) { IntArray(256) }; private val sc = Array(80) { IntArray(256) }
    private var nodes = 0; private var deadline = Long.MAX_VALUE; private var stop = false

    init { setFen(START) }

    fun setFen(fen: String) {
        val p = fen.trim().split(" "); java.util.Arrays.fill(b, 0)
        var r = 7; var f = 0
        for (c in p[0]) when {
            c == '/' -> { r--; f = 0 }
            c.isDigit() -> f += c - '0'
            else -> { val t = "pnbrqk".indexOf(c.lowercaseChar()) + 1; b[r * 8 + f] = if (c.isUpperCase()) t else -t; f++ }
        }
        white = p.getOrElse(1) { "w" } == "w"
        val cs = p.getOrElse(2) { "-" }; castle = (if ('K' in cs) 1 else 0) or (if ('Q' in cs) 2 else 0) or (if ('k' in cs) 4 else 0) or (if ('q' in cs) 8 else 0)
        val e = p.getOrElse(3) { "-" }; ep = if (e.length == 2) (e[1] - '1') * 8 + (e[0] - 'a') else -1
        half = p.getOrNull(4)?.toIntOrNull() ?: 0
        for (i in 0..63) { if (b[i] == 6) wk = i; if (b[i] == -6) bk = i }
        sp = 0; keys.clear(); keys += key()
    }

    fun copy(): Chess { val c = Chess(); System.arraycopy(b, 0, c.b, 0, 64); c.white = white; c.castle = castle; c.ep = ep; c.half = half; c.wk = wk; c.bk = bk; c.keys.clear(); c.keys.addAll(keys); return c }

    fun key(): Long {
        var h = 1469598103934665603L
        for (i in 0..63) h = (h xor (b[i] + 7).toLong()) * 1099511628211L
        return (h xor (castle + (if (white) 16 else 0) + (ep + 1) * 32).toLong()) * 1099511628211L
    }

    fun attacked(sq: Int, byWhite: Boolean): Boolean {
        val f = sq and 7
        if (byWhite) { if (sq >= 8) { if (f > 0 && b[sq - 9] == 1) return true; if (f < 7 && b[sq - 7] == 1) return true } }
        else if (sq < 56) { if (f > 0 && b[sq + 7] == -1) return true; if (f < 7 && b[sq + 9] == -1) return true }
        val s = if (byWhite) 1 else -1
        for (t in KN[sq]) if (b[t] == 2 * s) return true
        for (t in KG[sq]) if (b[t] == 6 * s) return true
        val rays = RAY[sq]
        for (d in 0..7) for (t in rays[d]) { val p = b[t]; if (p == 0) continue; if (p == 5 * s || p == (if (d < 4) 4 else 3) * s) return true; break }
        return false
    }
    fun inCheck() = attacked(if (white) wk else bk, !white)

    private fun gen(out: IntArray, caps: Boolean): Int {
        var n = 0; val s = if (white) 1 else -1
        for (f in 0..63) {
            val p = b[f] * s; if (p <= 0) continue
            when (p) {
                1 -> {
                    val up = if (white) 8 else -8; val t = f + up; val rank = f shr 3; val last = rank == (if (white) 6 else 1)
                    if (b[t] == 0) {
                        if (last) { for (pr in 5 downTo 2) out[n++] = f or (t shl 6) or (pr shl 12) }
                        else if (!caps) { out[n++] = f or (t shl 6); if (rank == (if (white) 1 else 6) && b[t + up] == 0) out[n++] = f or ((t + up) shl 6) or (3 shl 15) }
                    }
                    for (df in -1..1 step 2) {
                        if ((f and 7) + df !in 0..7) continue
                        val c = t + df
                        if (b[c] * s < 0) { if (last) { for (pr in 5 downTo 2) out[n++] = f or (c shl 6) or (pr shl 12) } else out[n++] = f or (c shl 6) }
                        else if (c == ep) out[n++] = f or (c shl 6) or (1 shl 15)
                    }
                }
                2 -> for (t in KN[f]) { val q = b[t] * s; if (q < 0 || (q == 0 && !caps)) out[n++] = f or (t shl 6) }
                6 -> {
                    for (t in KG[f]) { val q = b[t] * s; if (q < 0 || (q == 0 && !caps)) out[n++] = f or (t shl 6) }
                    if (!caps) {
                        if (white && f == 4) {
                            if (castle and 1 != 0 && b[5] == 0 && b[6] == 0 && b[7] == 4 && !attacked(4, false) && !attacked(5, false) && !attacked(6, false)) out[n++] = 4 or (6 shl 6) or (2 shl 15)
                            if (castle and 2 != 0 && b[1] == 0 && b[2] == 0 && b[3] == 0 && b[0] == 4 && !attacked(4, false) && !attacked(3, false) && !attacked(2, false)) out[n++] = 4 or (2 shl 6) or (2 shl 15)
                        } else if (!white && f == 60) {
                            if (castle and 4 != 0 && b[61] == 0 && b[62] == 0 && b[63] == -4 && !attacked(60, true) && !attacked(61, true) && !attacked(62, true)) out[n++] = 60 or (62 shl 6) or (2 shl 15)
                            if (castle and 8 != 0 && b[57] == 0 && b[58] == 0 && b[59] == 0 && b[56] == -4 && !attacked(60, true) && !attacked(59, true) && !attacked(58, true)) out[n++] = 60 or (58 shl 6) or (2 shl 15)
                        }
                    }
                }
                else -> {
                    val rays = RAY[f]; val d0 = if (p == 3) 4 else 0; val d1 = if (p == 4) 3 else 7
                    for (d in d0..d1) for (t in rays[d]) { val q = b[t]; if (q == 0) { if (!caps) out[n++] = f or (t shl 6) } else { if (q * s < 0) out[n++] = f or (t shl 6); break } }
                }
            }
        }
        return n
    }

    fun make(m: Int) {
        val f = m and 63; val t = m shr 6 and 63; val pr = m shr 12 and 7; val fl = m shr 15
        val pc = b[f]; val cap = b[t]
        capS[sp] = cap; stS[sp] = castle or ((ep + 1) shl 4) or (half shl 12); sp++
        b[f] = 0; b[t] = if (pr != 0) (if (white) pr else -pr) else pc
        ep = -1
        when (fl) {
            1 -> b[t + (if (white) -8 else 8)] = 0
            2 -> if (t > f) { b[f + 1] = b[t + 1]; b[t + 1] = 0 } else { b[f - 1] = b[t - 2]; b[t - 2] = 0 }
            3 -> ep = (f + t) / 2
        }
        if (pc == 6) wk = t else if (pc == -6) bk = t
        castle = castle and MASK[f] and MASK[t]
        half = if (abs(pc) == 1 || cap != 0) 0 else half + 1
        white = !white
    }

    fun unmake(m: Int) {
        val f = m and 63; val t = m shr 6 and 63; val pr = m shr 12 and 7; val fl = m shr 15
        white = !white; sp--
        val st = stS[sp]; castle = st and 15; ep = (st shr 4 and 255) - 1; half = st shr 12
        b[f] = if (pr != 0) (if (white) 1 else -1) else b[t]; b[t] = capS[sp]
        when (fl) {
            1 -> b[t + (if (white) -8 else 8)] = if (white) -1 else 1
            2 -> if (t > f) { b[t + 1] = b[f + 1]; b[f + 1] = 0 } else { b[t - 2] = b[f - 1]; b[f - 1] = 0 }
        }
        if (b[f] == 6) wk = f else if (b[f] == -6) bk = f
    }

    /** True when the side that just moved left its own king attacked. */
    private fun illegal() = attacked(if (white) bk else wk, white)

    fun legal(): List<Int> {
        val tmp = IntArray(256); val n = gen(tmp, false); val out = ArrayList<Int>(n)
        for (i in 0 until n) { make(tmp[i]); if (!illegal()) out += tmp[i]; unmake(tmp[i]) }
        return out
    }

    /** Plays a move for real and records the position for the repetition rule. */
    fun play(m: Int) { make(m); sp = 0; keys += key() }

    /** 0 playing, 1 checkmate, 2 stalemate, 3 fifty-move draw, 4 repetition draw, 5 not enough material. */
    fun status(): Int {
        if (legal().isEmpty()) return if (inCheck()) 1 else 2
        if (half >= 100) return 3
        val k = keys.last(); if (keys.count { it == k } >= 3) return 4
        var minor = 0
        for (p in b) { val a = abs(p); if (a == 1 || a == 4 || a == 5) return 0; if (a == 2 || a == 3) minor++ }
        return if (minor <= 1) 5 else 0
    }

    fun san(m: Int): String {
        val f = from(m); val t = dest(m); val pc = abs(b[f]); val fl = flag(m); val cap = b[t] != 0 || fl == 1
        var s = when {
            fl == 2 -> if (t > f) "O-O" else "O-O-O"
            pc == 1 -> (if (cap) "${'a' + (f and 7)}x" else "") + name(t) + (if (promo(m) != 0) "=" + " PNBRQ"[promo(m)] else "")
            else -> {
                val twins = legal().filter { dest(it) == t && from(it) != f && abs(b[from(it)]) == pc }
                val d = if (twins.isEmpty()) "" else if (twins.none { from(it) and 7 == f and 7 }) "${'a' + (f and 7)}" else if (twins.none { from(it) shr 3 == f shr 3 }) "${1 + (f shr 3)}" else name(f)
                " PNBRQK"[pc].toString() + d + (if (cap) "x" else "") + name(t)
            }
        }
        make(m); val chk = inCheck(); val mate = chk && legal().isEmpty(); unmake(m)
        if (mate) s += "#" else if (chk) s += "+"
        return s
    }

    fun perft(d: Int): Long {
        if (d == 0) return 1
        val tmp = IntArray(256); val n = gen(tmp, false); var c = 0L
        for (i in 0 until n) { make(tmp[i]); if (!illegal()) c += perft(d - 1); unmake(tmp[i]) }
        return c
    }

    private fun eval(): Int {
        var s = 0; var mat = 0
        for (i in 0..63) {
            val p = b[i]; if (p == 0) continue
            val w = p > 0; val t = abs(p); val r = if (w) i shr 3 else 7 - (i shr 3); val f = i and 7; val cf = min(f, 7 - f); val cr = min(r, 7 - r)
            val v = VAL[t] + when (t) {
                1 -> (r - 1) * 6 + (if (cf == 3 && r in 2..4) 14 else 0) + (if (r == 6) 40 else 0)
                2 -> (cf + cr) * 8 - 20
                3 -> (cf + cr) * 4
                4 -> (if (r == 6) 20 else 0) + cf * 2
                5 -> (cf + cr) * 2
                else -> 0
            }
            if (t in 2..5) mat += VAL[t]
            s += if (w) v else -v
        }
        val end = mat < 2600
        for (side in 0..1) {
            val k = if (side == 0) wk else bk; val r = if (side == 0) k shr 3 else 7 - (k shr 3); val f = k and 7
            val v = if (end) (min(f, 7 - f) + min(r, 7 - r)) * 10 else (if (r == 0 && (f >= 6 || f <= 2)) 30 else 0) - r * 15
            s += if (side == 0) v else -v
        }
        return if (white) s else -s
    }

    private fun order(ply: Int, n: Int) {
        val m = mv[ply]; val s = sc[ply]
        for (i in 0 until n) { val x = m[i]; val cap = abs(b[x shr 6 and 63]); s[i] = (if (cap != 0) 10000 + 10 * VAL[cap] - VAL[abs(b[x and 63])] else 0) + (x shr 12 and 7) * 1000 }
    }
    private fun pick(ply: Int, i: Int, n: Int): Int {
        val m = mv[ply]; val s = sc[ply]; var best = i
        for (j in i + 1 until n) if (s[j] > s[best]) best = j
        val tm = m[i]; m[i] = m[best]; m[best] = tm; val ts = s[i]; s[i] = s[best]; s[best] = ts
        return m[i]
    }

    private fun qs(alpha: Int, beta: Int, ply: Int): Int {
        val stand = eval(); if (stand >= beta) return beta
        var a = if (stand > alpha) stand else alpha
        if (ply >= 70) return a
        val n = gen(mv[ply], true); order(ply, n)
        for (i in 0 until n) {
            val m = pick(ply, i, n); make(m)
            if (illegal()) { unmake(m); continue }
            val v = -qs(-beta, -a, ply + 1); unmake(m)
            if (v >= beta) return beta
            if (v > a) a = v
        }
        return a
    }

    private fun ab(depth: Int, alpha: Int, beta: Int, ply: Int): Int {
        if ((++nodes and 2047) == 0 && System.currentTimeMillis() > deadline) stop = true
        if (stop) return 0
        if (depth <= 0) return qs(alpha, beta, ply)
        val chk = inCheck()
        val n = gen(mv[ply], false); order(ply, n)
        var a = alpha; var any = false
        for (i in 0 until n) {
            val m = pick(ply, i, n); make(m)
            if (illegal()) { unmake(m); continue }
            any = true
            val v = -ab(depth - 1, -beta, -a, ply + 1); unmake(m)
            if (stop) return 0
            if (v >= beta) return beta
            if (v > a) a = v
        }
        if (!any) return if (chk) -30000 + ply else 0
        return a
    }

    /** Picks a move for the side to play. Level 0 easy, 1 medium, 2 hard. Returns 0 when there is no legal move. */
    fun think(level: Int, rng: Random = Random()): Int {
        val root = ArrayList(legal()); if (root.isEmpty()) return 0
        stop = false; nodes = 0
        if (level <= 0) {
            deadline = Long.MAX_VALUE
            if (rng.nextInt(5) == 0) return root[rng.nextInt(root.size)]
            val scored = root.map { m -> make(m); val v = -ab(0, -40000, 40000, 1); unmake(m); Pair(m, v) }
            val top = scored.maxOf { it.second }; val near = scored.filter { it.second >= top - 90 }
            return near[rng.nextInt(near.size)].first
        }
        root.shuffle(rng)
        deadline = System.currentTimeMillis() + (if (level == 1) 1500 else 3500)
        var best = root[0]
        for (d in 1..(if (level == 1) 3 else 6)) {
            var a = -40000; var cur = root[0]
            for (m in root) { make(m); val v = -ab(d - 1, -40000, -a, 1); unmake(m); if (stop) break; if (v > a) { a = v; cur = m } }
            if (stop && d > 1) break
            best = cur; root.remove(best); root.add(0, best)
            if (stop || a > 29000) break
        }
        sp = 0
        return best
    }
}

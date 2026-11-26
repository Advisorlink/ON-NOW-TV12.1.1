package tv.onnow.monopoly

import java.util.Random

class Player(val id: String, var name: String, var token: Int, val bot: Boolean = false) {
    var on = true; var wins = 0; var offAt = 0L
    var cash = 0; var pos = 0; var jail = 0; var cards = 0; var out = false; var walk = false
}
class Space(val name: String, val kind: Int, val price: Int = 0, val group: Int = -1, val rent: IntArray = IntArray(0))
/** kind: 0 money, 1 go to a, 2 back three, 3 jail, 4 jail card, 5 repairs (a per house, b per hotel), 6 from each player (negative: pay each), 7 next station, 8 next utility. */
class Card(val text: String, val kind: Int, val a: Int = 0, val b: Int = 0)

object Rules {
    const val GO = 0; const val STREET = 1; const val STATION = 2; const val UTILITY = 3; const val CHANCE = 4; const val CHEST = 5; const val TAX = 6; const val JAIL = 7; const val PARKING = 8; const val GOTOJAIL = 9
    const val ROLL = 0; const val MOVE = 1; const val BUY = 2; const val AUCTION = 3; const val CARD = 4; const val DEBT = 5; const val END = 6; const val TRADE = 7
    val HOUSE = intArrayOf(50, 50, 100, 100, 150, 150, 200, 200)
    val TOKENS = arrayOf("Top Hat", "Racing Car", "Boot", "Battleship", "Thimble", "Scottie Dog")
    val COLORS = intArrayOf(0xFFC82E, 0xF0404A, 0x3C96FF, 0x3CD26E, 0xC86EFF, 0xFF8C28)
    val GROUP_COL = intArrayOf(0x8B4A32, 0xA9E0FA, 0xD93A96, 0xF7941D, 0xED1B24, 0xFEF200, 0x1FB25A, 0x0072BB, 0x2A2A33, 0x7E8CA6)
    private fun mir(vararg v: Float): FloatArray { val n = v.size / 2; return FloatArray(n * 4) { i -> val k = i / 2; if (k < n) v[k * 2 + i % 2] else { val j = 2 * n - 1 - k; if (i % 2 == 0) -v[j * 2] else v[j * 2 + 1] } } }
    /** Side outline of each token (x to the right, y up), used for the flat icons on the TV and the phones. */
    val ICON = arrayOf(
        mir(1f, 0f, 1.03f, 0.05f, 1f, 0.11f, 0.66f, 0.17f, 0.62f, 0.58f, 0.72f, 1.5f, 0.66f, 1.56f),
        floatArrayOf(-1.2f, 0.36f, -1.02f, 0.26f, -0.98f, 0.26f, -0.94f, 0.1f, -0.8f, 0f, -0.56f, 0f, -0.42f, 0.1f, -0.38f, 0.26f, 0.42f, 0.26f, 0.46f, 0.1f, 0.6f, 0f, 0.84f, 0f, 0.98f, 0.1f, 1.02f, 0.26f, 1.12f, 0.26f,
            1.26f, 0.42f, 1.2f, 0.62f, 0.24f, 0.76f, 0.14f, 0.98f, 0.02f, 0.98f, -0.02f, 0.8f, -0.42f, 0.8f, -0.56f, 0.96f, -0.8f, 0.9f, -1.2f, 0.62f),
        floatArrayOf(-0.72f, 0f, -0.36f, 0f, -0.3f, 0.12f, 0.08f, 0.12f, 0.14f, 0f, 0.98f, 0f, 1.05f, 0.14f, 1.02f, 0.38f, 0.8f, 0.58f, 0.36f, 0.74f, 0.24f, 1f, 0.26f, 1.72f, 0.16f, 1.8f, -0.62f, 1.8f, -0.72f, 1.72f, -0.74f, 1f, -0.8f, 0.4f),
        floatArrayOf(-1.28f, 0.46f, -1.12f, 0f, 1.02f, 0f, 1.4f, 0.52f, 0.9f, 0.5f, 0.9f, 0.66f, 0.5f, 0.66f, 0.5f, 0.5f, 0.32f, 0.5f, 0.32f, 0.95f, 0.21f, 0.95f, 0.21f, 1.27f, -0.21f, 1.27f, -0.21f, 0.95f, -0.29f, 0.95f,
            -0.29f, 1.44f, -0.55f, 1.44f, -0.55f, 0.95f, -0.62f, 0.95f, -0.62f, 0.5f, -0.76f, 0.5f, -0.76f, 0.66f, -1.14f, 0.66f, -1.14f, 0.48f),
        mir(0.86f, 0f, 0.92f, 0.07f, 0.86f, 0.16f, 0.78f, 0.2f, 0.8f, 0.34f, 0.74f, 0.38f, 0.66f, 1.2f, 0.56f, 1.5f, 0.44f, 1.75f, 0.2f, 1.85f),
        floatArrayOf(-0.95f, 0f, -0.62f, 0f, -0.56f, 0.44f, 0.24f, 0.44f, 0.3f, 0f, 0.62f, 0f, 0.66f, 0.6f, 0.8f, 0.74f, 1f, 0.7f, 1.26f, 0.84f, 1.2f, 1.1f, 0.86f, 1.22f, 0.76f, 1.56f, 0.56f, 1.26f, 0.3f, 1.1f, -0.7f, 1.06f, -0.84f, 1.5f, -1f, 1.46f, -1f, 0.9f))
    private fun st(n: String, p: Int, g: Int, vararg r: Int) = Space(n, STREET, p, g, r)
    private fun rail(n: String) = Space(n, STATION, 200, 8)
    val B = arrayOf(
        Space("GO", GO), st("Old Kent Road", 60, 0, 2, 10, 30, 90, 160, 250), Space("Community Chest", CHEST), st("Whitechapel Road", 60, 0, 4, 20, 60, 180, 320, 450),
        Space("Income Tax", TAX, 200), rail("Kings Cross Station"), st("The Angel Islington", 100, 1, 6, 30, 90, 270, 400, 550), Space("Chance", CHANCE),
        st("Euston Road", 100, 1, 6, 30, 90, 270, 400, 550), st("Pentonville Road", 120, 1, 8, 40, 100, 300, 450, 600),
        Space("Jail", JAIL), st("Pall Mall", 140, 2, 10, 50, 150, 450, 625, 750), Space("Electric Company", UTILITY, 150, 9), st("Whitehall", 140, 2, 10, 50, 150, 450, 625, 750),
        st("Northumberland Avenue", 160, 2, 12, 60, 180, 500, 700, 900), rail("Marylebone Station"), st("Bow Street", 180, 3, 14, 70, 200, 550, 750, 950), Space("Community Chest", CHEST),
        st("Marlborough Street", 180, 3, 14, 70, 200, 550, 750, 950), st("Vine Street", 200, 3, 16, 80, 220, 600, 800, 1000),
        Space("Free Parking", PARKING), st("Strand", 220, 4, 18, 90, 250, 700, 875, 1050), Space("Chance", CHANCE), st("Fleet Street", 220, 4, 18, 90, 250, 700, 875, 1050),
        st("Trafalgar Square", 240, 4, 20, 100, 300, 750, 925, 1100), rail("Fenchurch St Station"), st("Leicester Square", 260, 5, 22, 110, 330, 800, 975, 1150),
        st("Coventry Street", 260, 5, 22, 110, 330, 800, 975, 1150), Space("Water Works", UTILITY, 150, 9), st("Piccadilly", 280, 5, 24, 120, 360, 850, 1025, 1200),
        Space("Go To Jail", GOTOJAIL), st("Regent Street", 300, 6, 26, 130, 390, 900, 1100, 1275), st("Oxford Street", 300, 6, 26, 130, 390, 900, 1100, 1275), Space("Community Chest", CHEST),
        st("Bond Street", 320, 6, 28, 150, 450, 1000, 1200, 1400), rail("Liverpool St Station"), Space("Chance", CHANCE), st("Park Lane", 350, 7, 35, 175, 500, 1100, 1300, 1500),
        Space("Super Tax", TAX, 100), st("Mayfair", 400, 7, 50, 200, 600, 1400, 1700, 2000))
    val GROUP = Array(10) { g -> (0..39).filter { B[it].group == g }.toIntArray() }
    val CARDS = arrayOf(arrayOf(
        Card("Advance to GO. Collect £200", 1, 0), Card("Advance to Trafalgar Square", 1, 24), Card("Advance to Mayfair", 1, 39), Card("Advance to Pall Mall", 1, 11),
        Card("Advance to the next station", 7), Card("Advance to the next utility", 8), Card("The bank pays you a dividend of £50", 0, 50), Card("Get out of jail free. Keep this card until you need it", 4),
        Card("Go back three spaces", 2), Card("Go to jail. Do not pass GO", 3), Card("General repairs: pay £25 for each house and £100 for each hotel", 5, 25, 100), Card("Speeding fine. Pay £15", 0, -15),
        Card("Take a trip to Kings Cross Station", 1, 5), Card("You are elected chairman of the board. Pay each player £50", 6, -50), Card("Your building loan matures. Collect £150", 0, 150),
        Card("You won a crossword competition. Collect £100", 0, 100)), arrayOf(
        Card("Advance to GO. Collect £200", 1, 0), Card("Bank error in your favour. Collect £200", 0, 200), Card("Doctor's fee. Pay £50", 0, -50), Card("From sale of stock you get £50", 0, 50),
        Card("Get out of jail free. Keep this card until you need it", 4), Card("Go to jail. Do not pass GO", 3), Card("Holiday fund matures. Collect £100", 0, 100), Card("Income tax refund. Collect £20", 0, 20),
        Card("It is your birthday. Collect £10 from every player", 6, 10), Card("Life insurance matures. Collect £100", 0, 100), Card("Hospital fees. Pay £100", 0, -100), Card("School fees. Pay £50", 0, -50),
        Card("Receive a £25 consultancy fee", 0, 25), Card("Street repairs: pay £40 for each house and £115 for each hotel", 5, 40, 115), Card("You won second prize in a beauty contest. Collect £10", 0, 10),
        Card("You inherit £100", 0, 100)))
}

/** Monopoly on the London board. Money owed is taken straight away; a player left below zero must raise cash or go bankrupt before play goes on. */
class Game(private val rng: Random = Random()) {
    val players = ArrayList<Player>()
    var phase = 0; var turn = 0; var step = 0; var d1 = 1; var d2 = 1; var rolls = 0; var until = 0L; var winner = -1
    val owner = IntArray(40) { -1 }; val houses = IntArray(40); val mort = BooleanArray(40)
    var endAt = 0L; var card: Card? = null; var deck = 0
    var aSq = -1; var bid = 0; var bidder = -1
    var tFrom = -1; var tTo = -1; var tGive = IntArray(0); var tGet = IntArray(0); var tGiveCash = 0; var tGetCash = 0
    var emit: (String) -> Unit = {}
    private var doubles = 0; private var again = false; private var creditor = -1; private var botAt = 0L; private var tBack = 0
    private val decks = arrayOf(ArrayList<Int>(), ArrayList<Int>())
    private val B = Rules.B
    val current get() = players[turn]

    fun start(now: Long, minutes: Int) {
        for (p in players) { p.cash = 1500; p.pos = 0; p.jail = 0; p.cards = 0; p.out = false; p.walk = false }
        owner.fill(-1); houses.fill(0); mort.fill(false)
        for (d in 0..1) { decks[d].clear(); decks[d].addAll((0 until 16).shuffled(rng)) }
        phase = 2; turn = rng.nextInt(players.size); step = Rules.ROLL; doubles = 0; again = false; winner = -1; card = null; aSq = -1
        endAt = if (minutes > 0) now + minutes * 60000L else 0; botAt = now + 1500
        emit("${current.name} goes first")
    }

    fun worth(i: Int): Int { var w = players[i].cash; for (s in 0..39) if (owner[s] == i) w += (if (mort[s]) B[s].price / 2 else B[s].price) + houses[s] * (if (B[s].group in 0..7) Rules.HOUSE[B[s].group] else 0); return w }
    fun rent(sq: Int, dice: Int): Int {
        val s = B[sq]; val o = owner[sq]; val g = Rules.GROUP[s.group]; val n = g.count { owner[it] == o }
        return when (s.kind) { Rules.STATION -> 25 shl (n - 1); Rules.UTILITY -> dice * (if (n == 2) 10 else 4)
            else -> if (houses[sq] > 0) s.rent[houses[sq]] else if (n == g.size) s.rent[0] * 2 else s.rent[0] }
    }
    private fun pay(i: Int, amount: Int, to: Int) { players[i].cash -= amount; if (to >= 0) players[to].cash += amount; creditor = to }
    private fun jail(p: Player) { p.pos = 10; p.jail = 1; p.walk = false; again = false; doubles = 0 }
    private fun advance(p: Player, n: Int, now: Long) {
        val to = (p.pos + n) % 40
        if (to < p.pos) { p.cash += 200; emit("${p.name} passed GO and collects £200") }
        p.pos = to; p.walk = true; step = Rules.MOVE; until = now + minOf(n * 260L, 3000L) + 500
    }

    fun roll(p: Player, now: Long): Boolean {
        if (phase != 2 || step != Rules.ROLL || p !== current) return false
        d1 = 1 + rng.nextInt(6); d2 = 1 + rng.nextInt(6); rolls++; again = false
        val dbl = d1 == d2
        if (p.jail > 0) {
            if (dbl) { p.jail = 0; emit("${p.name} rolled a double and leaves jail"); advance(p, d1 + d2, now) }
            else if (p.jail >= 3) { p.jail = 0; pay(turn, 50, -1); emit("${p.name} pays £50 and leaves jail"); advance(p, d1 + d2, now) }
            else { p.jail++; emit("${p.name} stays in jail"); finish(now) }
        } else {
            if (dbl && ++doubles == 3) { emit("Three doubles! ${p.name} goes to jail"); jail(p); finish(now); return true }
            again = dbl; advance(p, d1 + d2, now)
        }
        return true
    }

    private fun land(now: Long) {
        val p = current; val s = B[p.pos]
        when (s.kind) {
            Rules.STREET, Rules.STATION, Rules.UTILITY -> {
                val o = owner[p.pos]
                if (o < 0) { step = Rules.BUY; botAt = now + 1300; return }
                if (o != turn && !mort[p.pos]) { val r = rent(p.pos, d1 + d2); pay(turn, r, o); emit("${p.name} pays £$r rent to ${players[o].name}") }
            }
            Rules.CHANCE, Rules.CHEST -> { deck = if (s.kind == Rules.CHANCE) 0 else 1; val i = decks[deck].removeAt(0); decks[deck].add(i); card = Rules.CARDS[deck][i]; step = Rules.CARD; until = now + 5500; return }
            Rules.TAX -> { pay(turn, s.price, -1); emit("${p.name} pays £${s.price} ${s.name.lowercase()}") }
            Rules.GOTOJAIL -> { jail(p); emit("${p.name} goes to jail") }
        }
        finish(now)
    }

    private fun applyCard(now: Long) {
        val c = card; card = null; val p = current
        when (c?.kind) {
            0 -> if (c.a >= 0) p.cash += c.a else pay(turn, -c.a, -1)
            1 -> { advance(p, (c.a - p.pos + 40) % 40, now); return }
            2 -> { p.pos = (p.pos + 37) % 40; p.walk = false; step = Rules.MOVE; until = now + 900; return }
            3 -> jail(p)
            4 -> p.cards++
            5 -> { var t = 0; for (i in 0..39) if (owner[i] == turn) t += if (houses[i] == 5) c.b else houses[i] * c.a; pay(turn, t, -1); emit("${p.name} pays £$t for repairs") }
            6 -> for ((i, q) in players.withIndex()) if (i != turn && !q.out) { if (c.a > 0) { val x = minOf(c.a, maxOf(0, q.cash)); q.cash -= x; p.cash += x } else pay(turn, -c.a, i) }
            7, 8 -> { val k = if (c.kind == 7) Rules.STATION else Rules.UTILITY; var t = p.pos; do { t = (t + 1) % 40 } while (B[t].kind != k); advance(p, (t - p.pos + 40) % 40, now); return }
        }
        finish(now)
    }

    private fun finish(now: Long) {
        val p = current
        step = if (p.cash < 0) Rules.DEBT else if (again && p.jail == 0) Rules.ROLL else Rules.END
        botAt = now + 1100
    }
    private fun next(now: Long) {
        if (players.count { !it.out } <= 1) { over(players.indexOfFirst { !it.out }); return }
        if (endAt in 1..now) { over(players.indices.filter { !players[it].out }.maxByOrNull { worth(it) } ?: 0); return }
        do { turn = (turn + 1) % players.size } while (players[turn].out)
        doubles = 0; again = false; step = Rules.ROLL; botAt = now + 1300
    }
    private fun over(w: Int) { phase = 3; winner = w; players[w].wins++; emit("${players[w].name} wins!") }

    fun cardOk(p: Player, now: Long): Boolean { if (phase != 2 || step != Rules.CARD || p !== current) return false; applyCard(now); return true }
    fun endTurn(p: Player, now: Long): Boolean { if (phase != 2 || step != Rules.END || p !== current) return false; next(now); return true }
    fun buy(p: Player, now: Long): Boolean {
        if (phase != 2 || step != Rules.BUY || p !== current || p.cash < B[p.pos].price) return false
        p.cash -= B[p.pos].price; owner[p.pos] = turn; emit("${p.name} bought ${B[p.pos].name}"); finish(now); return true
    }
    fun auction(p: Player, now: Long): Boolean {
        if (phase != 2 || step != Rules.BUY || p !== current) return false
        step = Rules.AUCTION; aSq = p.pos; bid = 0; bidder = -1; until = now + 12000; botAt = now + 1600; emit("${B[aSq].name} goes to auction"); return true
    }
    fun bid(p: Player, amount: Int, now: Long): Boolean {
        val i = players.indexOf(p)
        if (phase != 2 || step != Rules.AUCTION || i < 0 || p.out || amount <= bid || amount > p.cash) return false
        bid = amount; bidder = i; until = maxOf(until, now + 6000); botAt = now + 1200; return true
    }
    private fun closeAuction(now: Long) {
        if (bidder >= 0) { players[bidder].cash -= bid; owner[aSq] = bidder; emit("${players[bidder].name} wins ${B[aSq].name} for £$bid") } else emit("No bids. ${B[aSq].name} stays for sale")
        aSq = -1; finish(now)
    }
    fun payJail(p: Player): Boolean { if (phase != 2 || step != Rules.ROLL || p !== current || p.jail == 0 || p.cash < 50) return false; p.cash -= 50; p.jail = 0; emit("${p.name} pays £50 to leave jail"); return true }
    fun useCard(p: Player): Boolean { if (phase != 2 || step != Rules.ROLL || p !== current || p.jail == 0 || p.cards == 0) return false; p.cards--; p.jail = 0; emit("${p.name} uses a get out of jail free card"); return true }

    fun canManage(p: Player) = phase == 2 && p === current && (step == Rules.ROLL || step == Rules.END || step == Rules.DEBT)
    fun redeemCost(sq: Int) = B[sq].price / 2 + B[sq].price / 20
    fun canBuild(sq: Int): Boolean {
        val s = B[sq]; val o = owner[sq]; if (s.kind != Rules.STREET || o < 0 || step == Rules.DEBT) return false; val g = Rules.GROUP[s.group]
        return g.all { owner[it] == o && !mort[it] } && houses[sq] < 5 && houses[sq] <= g.minOf { houses[it] } && players[o].cash >= Rules.HOUSE[s.group]
    }
    fun canSell(sq: Int) = houses[sq] > 0 && houses[sq] >= Rules.GROUP[B[sq].group].maxOf { houses[it] }
    fun canMortgage(sq: Int) = owner[sq] >= 0 && !mort[sq] && Rules.GROUP[B[sq].group].none { houses[it] > 0 }
    fun canRedeem(sq: Int) = owner[sq] >= 0 && mort[sq] && step != Rules.DEBT && players[owner[sq]].cash >= redeemCost(sq)
    /** act: 0 build, 1 sell a house, 2 mortgage, 3 pay the mortgage off. */
    fun manage(p: Player, act: Int, sq: Int, now: Long): Boolean {
        if (!canManage(p) || sq !in 0..39 || owner[sq] != turn) return false
        val s = B[sq]
        when (act) {
            0 -> { if (!canBuild(sq)) return false; houses[sq]++; p.cash -= Rules.HOUSE[s.group]; emit("${p.name} built ${if (houses[sq] == 5) "a hotel" else "a house"} on ${s.name}") }
            1 -> { if (!canSell(sq)) return false; houses[sq]--; p.cash += Rules.HOUSE[s.group] / 2 }
            2 -> { if (!canMortgage(sq)) return false; mort[sq] = true; p.cash += s.price / 2; emit("${p.name} mortgaged ${s.name}") }
            3 -> { if (!canRedeem(sq)) return false; mort[sq] = false; p.cash -= redeemCost(sq) }
            else -> return false
        }
        if (step == Rules.DEBT && p.cash >= 0) finish(now)
        return true
    }
    fun bankrupt(p: Player, now: Long): Boolean {
        if (phase != 2 || step != Rules.DEBT || p !== current) return false
        val to = if (creditor >= 0 && !players[creditor].out) creditor else -1
        for (i in 0..39) if (owner[i] == turn) { houses[i] = 0; owner[i] = to; if (to < 0) mort[i] = false }
        if (to >= 0) players[to].cards += p.cards
        p.cards = 0; p.cash = 0; p.out = true; emit("${p.name} is bankrupt"); next(now); return true
    }

    private fun tradable(sq: Int) = sq in 0..39 && Rules.GROUP[B[sq].group].none { houses[it] > 0 }
    fun propose(p: Player, to: Int, give: IntArray, get: IntArray, giveCash: Int, getCash: Int, now: Long): Boolean {
        if (phase != 2 || p !== current || (step != Rules.ROLL && step != Rules.END)) return false
        val q = players.getOrNull(to) ?: return false
        if (to == turn || q.out || giveCash < 0 || getCash < 0 || giveCash > p.cash || getCash > q.cash) return false
        if ((give.isEmpty() && giveCash == 0) || (get.isEmpty() && getCash == 0)) return false
        if (give.any { !tradable(it) || owner[it] != turn } || get.any { !tradable(it) || owner[it] != to }) return false
        tFrom = turn; tTo = to; tGive = give.distinct().toIntArray(); tGet = get.distinct().toIntArray(); tGiveCash = giveCash; tGetCash = getCash
        tBack = step; step = Rules.TRADE; until = now + 60000; botAt = now + 2200; emit("${p.name} offers ${q.name} a trade"); return true
    }
    fun answer(q: Player, yes: Boolean, now: Long): Boolean {
        if (phase != 2 || step != Rules.TRADE) return false
        val i = players.indexOf(q); if (i != tTo && !(i == tFrom && !yes)) return false
        val a = players[tFrom]; val b = players[tTo]
        if (yes && a.cash >= tGiveCash && b.cash >= tGetCash) {
            for (s in tGive) owner[s] = tTo; for (s in tGet) owner[s] = tFrom
            a.cash += tGetCash - tGiveCash; b.cash += tGiveCash - tGetCash; emit("${a.name} and ${b.name} made a trade")
        } else emit(if (i == tFrom) "Trade cancelled" else "${b.name} said no to the trade")
        step = tBack; botAt = now + 1500; return true
    }

    private fun auto(p: Player, now: Long) = p.bot || (!p.on && now - p.offAt > 20000)
    private fun botLimit(i: Int): Int {
        val g = Rules.GROUP[B[aSq].group]; val mine = g.count { owner[it] == i }; val keen = mine == g.size - 1 || g.any { owner[it] >= 0 && owner[it] != i && g.count { o -> owner[o] == owner[it] } == g.size - 1 }
        return minOf(players[i].cash - 60, B[aSq].price * (if (keen) 13 else 9) / 10)
    }
    private fun botLikes(): Boolean {
        fun after(s: Int) = if (s in tGive) tTo else if (s in tGet) tFrom else owner[s]
        fun v(s: Int, who: Int, k: Int) = (if (mort[s]) B[s].price / 2 else B[s].price) * (if (Rules.GROUP[B[s].group].all { after(it) == who }) k else 10) / 10
        return (tGive.sumOf { v(it, tTo, 20) } + tGiveCash) * 10 >= (tGet.sumOf { v(it, tFrom, 30) } + tGetCash) * 11
    }
    private fun botPlay(p: Player, now: Long): Boolean {
        when (step) {
            Rules.ROLL -> {
                if (p.jail > 0) { if (useCard(p)) return true; if (p.cash >= 300 && owner.count { it < 0 } > 8 && payJail(p)) return true }
                for (s in 0..39) if (owner[s] == turn && mort[s] && p.cash >= redeemCost(s) + 250) return manage(p, 3, s, now)
                val b = (0..39).filter { owner[it] == turn && canBuild(it) && p.cash >= Rules.HOUSE[B[it].group] + 200 }.minByOrNull { houses[it] * 1000 - B[it].price }
                if (b != null) { botAt = now + 500; return manage(p, 0, b, now) }
                return roll(p, now)
            }
            Rules.BUY -> { val g = Rules.GROUP[B[p.pos].group]; val keen = g.count { owner[it] == turn } == g.size - 1; return if (p.cash >= B[p.pos].price + (if (keen) 0 else 60)) buy(p, now) else auction(p, now) }
            Rules.DEBT -> {
                botAt = now + 500
                (0..39).filter { owner[it] == turn && canSell(it) }.maxByOrNull { houses[it] }?.let { return manage(p, 1, it, now) }
                (0..39).filter { owner[it] == turn && canMortgage(it) }.minByOrNull { B[it].price }?.let { return manage(p, 2, it, now) }
                return bankrupt(p, now)
            }
            Rules.END -> return endTurn(p, now)
        }
        return false
    }

    /** Moves timed steps on and plays for computer players. Returns true when something changed. */
    fun tick(now: Long): Boolean {
        if (phase != 2) return false
        when (step) {
            Rules.MOVE -> if (now >= until) { land(now); return true }
            Rules.CARD -> if (now >= until) { applyCard(now); return true }
            Rules.AUCTION -> {
                if (now >= until) { closeAuction(now); return true }
                if (now >= botAt) { botAt = now + 1200
                    for (k in 1..players.size) { val i = (maxOf(bidder, 0) + k) % players.size; val b = players[i]
                        if (b.bot && !b.out && i != bidder) { val nb = if (bid == 0) maxOf(10, B[aSq].price / 50 * 10) else bid + (if (bid >= 200) 20 else 10); if (nb <= botLimit(i)) return bid(b, nb, now) } } }
            }
            Rules.TRADE -> { if (now >= until) return answer(players[tFrom], false, now); if (auto(players[tTo], now) && now >= botAt) return answer(players[tTo], botLikes(), now) }
            else -> if (auto(current, now) && now >= botAt) { botAt = now + 1000; return botPlay(current, now) }
        }
        return false
    }
}

package tv.onnowtv.tunes

/** Hand-picked Deezer editor playlists: original recordings only, no sound-alike compilations. */
object Catalogue {
    class Decade(val id: String, val label: String, val tag: String, val a: Long, val b: Long, val mixes: List<Mix>)
    class Genre(val id: String, val label: String, val a: Long, val b: Long, val mixes: List<Mix>)

    private fun m(id: Long, title: String, sub: String = "") = Mix("pl:$id", title, sub)

    val charts = listOf(
        m(1313616925, "Top Australia", "The 100 biggest songs right now"), m(3155776842, "Top Worldwide", "What the world is playing"),
        m(1313621735, "Top USA", "America's top 100"), m(1111142221, "Top UK", "Britain's top 100"),
    )

    val decades = listOf(
        Decade("60s", "60s", "Swinging", 0xFFF472B6, 0xFF7C2D12, listOf(m(620264073, "60s Hits"), m(9002635962, "60s Happy Hits"), m(1437011185, "60s Rock"), m(8462280522, "60s Soul"))),
        Decade("70s", "70s", "Groove", 0xFFF59E0B, 0xFF7C2D12, listOf(m(1470022445, "70s Hits"), m(1405240385, "70s Rock"), m(8374111862, "70s Soul"), m(2015058202, "Disco Essentials"), m(8403499142, "70s Ballads"), m(8877326262, "70s Happy Hits"))),
        Decade("80s", "80s", "Neon", 0xFF7C3AED, 0xFFDB2777, listOf(m(867825522, "80s Hits"), m(8512471762, "80s Pop"), m(8621268482, "80s Rock"), m(1913763402, "80s Party Hits"), m(8403360702, "80s Ballads"), m(1413309725, "80s Pop Rock"))),
        Decade("90s", "90s", "Rewind", 0xFFFF007F, 0xFF1D4ED8, listOf(m(878989033, "90s Hits"), m(8311123682, "90s Pop"), m(1728093421, "90s Rock"), m(5014738124, "90s R&B"), m(1724212365, "90s Rap"), m(4135981802, "90s Dance"), m(2322259622, "90s Party Hits"), m(8403350722, "90s Ballads"), m(1431800665, "Grunge Essentials"))),
        Decade("00s", "2000s", "Y2K", 0xFF06B6D4, 0xFF4338CA, listOf(m(8326097522, "00s Pop"), m(8873748882, "00s Happy Hits"), m(2021626162, "2000s R&B"), m(4676818664, "2000s Rap"), m(1419215845, "2000s Rock"), m(8074584322, "2000s Pop Rock"))),
        Decade("10s", "2010s", "Anthems", 0xFF10B981, 0xFF0E7490, listOf(m(8282573142, "10s Pop"), m(5411628342, "2010s R&B"), m(8074581462, "2010s Pop Rock"), m(4888783264, "Pop Rewind"))),
        Decade("20s", "2020s", "Now", 0xFFFF385C, 0xFF7E22CE, listOf(m(13650203641, "20s Pop"), m(12547421383, "2020s Rap"), m(13693489781, "2020s Rock"), m(1282495565, "Radar Weekly"))),
    )

    val genres = listOf(
        Genre("pop", "Pop", 0xFFEC4899, 0xFF8B5CF6, listOf(m(1036183001, "Pop Essentials"), m(1964085082, "Feel Good Pop"), m(2097558104, "Party Hits"), m(1311397405, "Love Ballads"), m(7639777802, "Acoustic Essentials"))),
        Genre("rock", "Rock", 0xFFEF4444, 0xFF7F1D1D, listOf(m(1306931615, "Rock Essentials"), m(761604441, "Hard Rock Essentials"), m(3126664682, "Rock Road Trip"), m(1030833471, "Power Ballads"), m(1371750135, "Punk Essentials"), m(861202821, "Pop Punk Essentials"))),
        Genre("hiphop", "Hip-Hop", 0xFFF59E0B, 0xFF92400E, listOf(m(1677006641, "Hot Urban"), m(1976915302, "East Coast Essentials"), m(2979302822, "West Coast Essentials"), m(1724212365, "90s Rap"), m(4676818664, "2000s Rap"))),
        Genre("rnb", "R&B", 0xFF8B5CF6, 0xFF3730A3, listOf(m(1999466402, "R&B Hits"), m(4160013622, "Women of R&B"), m(8869955482, "Slow Jam Essentials"), m(3196481502, "Chill R&B"), m(5014738124, "90s R&B"))),
        Genre("dance", "Dance", 0xFF06B6D4, 0xFF1E40AF, listOf(m(706093725, "Global Dance Hits"), m(2113355604, "Feel Good Dance"), m(1495242491, "Mainstage"), m(9590427822, "Deep House"), m(4135981802, "90s Dance"), m(8850416822, "Disco House"))),
        Genre("country", "Country", 0xFFD97706, 0xFF78350F, listOf(m(1130102843, "Country Hits"), m(1294431447, "Country Essentials"), m(1290569037, "Country Party"), m(1132251583, "New Country"))),
        Genre("soul", "Soul & Funk", 0xFFF97316, 0xFF9A3412, listOf(m(1257789321, "Soul Essentials"), m(4485213484, "Feel Good Soul"), m(2015058202, "Disco Essentials"), m(11031322722, "Retro Soul"), m(8374115062, "90s Soul"))),
        Genre("metal", "Metal", 0xFF64748B, 0xFF0F172A, listOf(m(1388965575, "Metal Hits"), m(1367442165, "Nu Metal Essentials"), m(8981140762, "Hair Metal Essentials"))),
        Genre("indie", "Indie", 0xFF14B8A6, 0xFF134E4A, listOf(m(8716319082, "Indie Rock Essentials"), m(9372936102, "The Indie Cafe"), m(2296059482, "Lazy Indie"), m(8190352822, "Indie Sleaze"))),
        Genre("reggae", "Reggae", 0xFF22C55E, 0xFF854D0E, listOf(m(2448918882, "Reggae Essentials"), m(789123393, "Reggaeton Classics"))),
        Genre("jazz", "Jazz & Blues", 0xFF3B82F6, 0xFF1E3A8A, listOf(m(1615514485, "Jazz Essentials"), m(5314690902, "Smooth Jazz"), m(1767932902, "Blues Essentials"), m(1914526462, "Chill Jazz"))),
        Genre("latin", "Latin", 0xFFF43F5E, 0xFFB45309, listOf(m(3482267886, "Feel Good Latin"), m(789123393, "Reggaeton Classics"), m(3279798822, "New Latin"))),
        Genre("kpop", "K-Pop", 0xFFD946EF, 0xFF6D28D9, listOf(m(4096400722, "Top K-Pop"), m(11012274682, "K-Pop 3rd Generation"), m(12244134951, "New K-Pop"))),
        Genre("chill", "Chill", 0xFF38BDF8, 0xFF155E75, listOf(m(1925105902, "Chill Vibes"), m(1904124402, "Cozy Acoustic"), m(1910344822, "Relaxation"), m(1578812305, "Rock & Chill"))),
        Genre("workout", "Workout", 0xFF84CC16, 0xFF166534, listOf(m(2153050122, "Workout"), m(2532117644, "Pop Workout"), m(1358731495, "Running Hits"), m(1936903262, "EDM Workout"))),
        Genre("kids", "Kids & Family", 0xFFFACC15, 0xFFEA580C, listOf(m(1962379246, "Disney Hits"), m(11817251201, "Disney Classics"), m(7399742904, "Dancing Kids"))),
    )

    /** Shown as a shelf on Home. */
    val moods = listOf(m(7456464544, "Feel Good Classics"), m(1479458365, "Happy Hits"), m(2251726662, "Roadtrip Radio"), m(8663763702, "Love Classics"), m(2097558104, "Party Hits"), m(1925105902, "Chill Vibes"), m(4728353304, "Yacht Rock"), m(7141658344, "Memory Lane"))

    val karaokePicks = listOf(m(878989033, "90s sing-alongs"), m(867825522, "80s belters"), m(1030833471, "Power ballads"), m(2097558104, "Party starters"), m(1962379246, "Disney favourites"), m(1130102843, "Country crowd-pleasers"))

    val radioTags = listOf("pop" to "Pop", "rock" to "Rock", "classic hits" to "Classic Hits", "80s" to "80s", "90s" to "90s", "dance" to "Dance", "country" to "Country", "jazz" to "Jazz", "news" to "News", "talk" to "Talk", "sport" to "Sport", "chillout" to "Chill")
}

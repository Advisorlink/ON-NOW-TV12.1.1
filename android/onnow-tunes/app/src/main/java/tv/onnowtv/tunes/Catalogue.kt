package tv.onnowtv.tunes

/** Hand-picked Deezer editor playlists: original recordings only, no sound-alike compilations. */
object Catalogue {
    /** A tile in "Charts & Eras": one or more playlists shown on the same chart page. */
    class Era(val id: String, val title: String, val subtitle: String, val flag: String, val image: String, val mixes: List<Mix>)
    class Genre(val id: String, val label: String, val image: String, val mixes: List<Mix>)
    class Mood(val id: String, val title: String, val subtitle: String, val a: Long, val b: Long, val icon: String, val mix: Mix)

    private fun m(id: Long, title: String, sub: String = "") = Mix("pl:$id", title, sub)
    private fun u(id: String) = "https://images.unsplash.com/photo-$id?w=800&q=75"
    private fun g(hash: String) = "https://cdn-images.dzcdn.net/images/misc/$hash/500x500-000000-80-0-0.jpg"

    val eras = listOf(
        Era("top-au", "Top 100 Australia", "Chart toppers", "\uD83C\uDDE6\uD83C\uDDFA", u("1470229722913-7c0e2dbbafd3"), listOf(m(1313616925, "Top 100 Australia"))),
        Era("top-us", "Top 100 USA", "Billboard hot", "\uD83C\uDDFA\uD83C\uDDF8", u("1501281668745-f7f57925c3b4"), listOf(m(1313621735, "Top 100 USA"))),
        Era("top-uk", "Top 100 UK", "Official chart", "\uD83C\uDDEC\uD83C\uDDE7", u("1461360370896-922624d12aa1"), listOf(m(1111142221, "Top 100 UK"))),
        Era("decade-2020s", "The 2020s", "Now playing", "", u("1524678606370-a47ad25cb82a"), listOf(m(13650203641, "20s Pop"), m(12547421383, "2020s Rap"), m(13693489781, "2020s Rock"))),
        Era("decade-2010s", "The 2010s", "Streaming era", "", u("1516450360452-9312f5e86fc7"), listOf(m(8282573142, "10s Pop"), m(5411628342, "2010s R&B"), m(8074581462, "2010s Pop Rock"), m(4888783264, "Pop Rewind"))),
        Era("decade-2000s", "The 2000s", "MP3 era", "", u("1519892300165-cb5542fb47c7"), listOf(m(8326097522, "00s Pop"), m(8873748882, "00s Happy Hits"), m(2021626162, "2000s R&B"), m(4676818664, "2000s Rap"), m(1419215845, "2000s Rock"))),
        Era("decade-90s", "The '90s", "CD era", "", u("1483412033650-1015ddeb83d1"), listOf(m(878989033, "90s Hits"), m(8311123682, "90s Pop"), m(1728093421, "90s Rock"), m(5014738124, "90s R&B"), m(1724212365, "90s Rap"), m(4135981802, "90s Dance"), m(8403350722, "90s Ballads"))),
        Era("decade-80s", "The '80s", "Synth & neon", "", u("1518972559570-7cc1309f3229"), listOf(m(867825522, "80s Hits"), m(8512471762, "80s Pop"), m(8621268482, "80s Rock"), m(1913763402, "80s Party"), m(8403360702, "80s Ballads"))),
        Era("decade-70s", "The '70s", "Disco & rock", "", u("1461360228754-6e81c478b882"), listOf(m(1470022445, "70s Hits"), m(1405240385, "70s Rock"), m(8374111862, "70s Soul"), m(2015058202, "Disco"), m(8403499142, "70s Ballads"))),
        Era("oldies", "Golden Oldies", "'50s & '60s classics", "", u("1470019693664-1d202d2c0907"), listOf(m(620264073, "60s Hits"), m(9002635962, "60s Happy Hits"), m(1437011185, "60s Rock"), m(8462280522, "60s Soul"))),
    )
    val heroMix = eras[0].mixes[0]

    val genres = listOf(
        Genre("pop", "Pop", g("db7a604d9e7634a67d45cfc86b48370a"), listOf(m(1036183001, "Pop Essentials"), m(1964085082, "Feel Good Pop"), m(2097558104, "Party Hits"), m(1311397405, "Love Ballads"))),
        Genre("hiphop", "Rap/Hip Hop", g("5c27115d3b797954afff59199dad98d1"), listOf(m(1677006641, "Hot Urban"), m(1976915302, "East Coast"), m(2979302822, "West Coast"), m(1724212365, "90s Rap"), m(4676818664, "2000s Rap"))),
        Genre("rock", "Rock", g("b36ca681666d617edd0dcb5ab389a6ac"), listOf(m(1306931615, "Rock Essentials"), m(761604441, "Hard Rock"), m(3126664682, "Rock Road Trip"), m(1030833471, "Power Ballads"), m(1371750135, "Punk"))),
        Genre("dance", "Dance", g("bd5fdfa1a23e02e2697818e09e008e69"), listOf(m(706093725, "Global Dance Hits"), m(2113355604, "Feel Good Dance"), m(1495242491, "Mainstage"), m(4135981802, "90s Dance"))),
        Genre("rnb", "R&B", g("68a43aec844708e693cb99f47814153b"), listOf(m(1999466402, "R&B Hits"), m(4160013622, "Women of R&B"), m(8869955482, "Slow Jams"), m(5014738124, "90s R&B"))),
        Genre("indie", "Alternative", g("fd252ab727d9a3b0b3c29014873f8f57"), listOf(m(8716319082, "Indie Rock"), m(9372936102, "The Indie Cafe"), m(2296059482, "Lazy Indie"), m(1431800665, "Grunge"))),
        Genre("country", "Country", g("6eca3188f724f04843a15e3e575751a5"), listOf(m(1130102843, "Country Hits"), m(1294431447, "Country Essentials"), m(1290569037, "Country Party"), m(1132251583, "New Country"))),
        Genre("soul", "Soul & Funk", g("3d5e8aab99b95bfa7ac7e9e466e7781e"), listOf(m(1257789321, "Soul Essentials"), m(4485213484, "Feel Good Soul"), m(2015058202, "Disco"), m(11031322722, "Retro Soul"))),
        Genre("electro", "Electro", g("15df4502c1c58137dae5bdd1cc6f0251"), listOf(m(9590427822, "Deep House"), m(8850416822, "Disco House"), m(1936903262, "EDM Workout"))),
        Genre("metal", "Metal", g("f14f9fde9feb38ca6d61960f00681860"), listOf(m(1388965575, "Metal Hits"), m(1367442165, "Nu Metal"), m(8981140762, "Hair Metal"))),
        Genre("reggae", "Reggae", g("7b901a98628cf879e1465f1dfd697e00"), listOf(m(2448918882, "Reggae Essentials"))),
        Genre("jazz", "Jazz", g("91468ecc5dfdd19c42a43d2cbdf27059"), listOf(m(1615514485, "Jazz Essentials"), m(5314690902, "Smooth Jazz"), m(1914526462, "Chill Jazz"))),
        Genre("blues", "Blues", g("1abb6810098d4015bdc860c91bcfd2b6"), listOf(m(1767932902, "Blues Essentials"))),
        Genre("latin", "Latin Music", g("069c9888538799748960781f098b5f4b"), listOf(m(3482267886, "Feel Good Latin"), m(789123393, "Reggaeton Classics"), m(3279798822, "New Latin"))),
        Genre("kids", "Kids", g("b0b8efcbc3cb688864ce69da0061e525"), listOf(m(1962379246, "Disney Hits"), m(11817251201, "Disney Classics"), m(7399742904, "Dancing Kids"))),
    )

    val moods = listOf(
        Mood("chill", "Chill", "Easy listening", 0xFF5B8DEF, 0xFF2A82B8, "moon", m(1925105902, "Chill Vibes")),
        Mood("energetic", "Energetic", "High BPM", 0xFFFF5E62, 0xFFFF9966, "flame", m(2153050122, "Workout")),
        Mood("romantic", "Romantic", "Slow burn", 0xFFD65DB1, 0xFF845EC2, "heart", m(8663763702, "Love Classics")),
        Mood("focus", "Focus", "Lock in", 0xFF1E3C72, 0xFF2A5298, "headphones", m(1910344822, "Relaxation")),
        Mood("party", "Party", "Turn it up", 0xFFF7971E, 0xFFFFD200, "zap", m(2097558104, "Party Hits")),
        Mood("sunshine", "Sunshine", "Feel-good vibes", 0xFFFF9A44, 0xFFFC6076, "sun", m(1479458365, "Happy Hits")),
    )

    val christmas = listOf(Mix("pl:8454338222+3773404202", "All Christmas"), m(8454338222, "Christmas Hits"), m(3773404202, "Classics"), m(3833591862, "Christmas Pop"), m(3776416642, "Cozy Christmas"), m(3850597162, "Jazzy Christmas"))

    val karaokePicks = listOf(m(878989033, "90s sing-alongs"), m(867825522, "80s belters"), m(1030833471, "Power ballads"), m(2097558104, "Party starters"), m(1962379246, "Disney favourites"), m(1130102843, "Country crowd-pleasers"))

    val radioTags = listOf("pop" to "Pop", "rock" to "Rock", "classic hits" to "Classic Hits", "80s" to "80s", "90s" to "90s", "dance" to "Dance", "country" to "Country", "jazz" to "Jazz", "news" to "News", "talk" to "Talk", "sport" to "Sport", "chillout" to "Chill")
}

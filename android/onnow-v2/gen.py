#!/usr/bin/env python3
"""Builds the ON NOW TV V2 project from the Reborn Play sources without touching them.

Reborn Play (android/onnow-one) stays the single source for every screen. This copies it (plus the shared
vesper-tv and Live TV sources) to OUT, swaps the content source / cloud / kill switch files for the V2 ones in
./src, and applies a short list of exact text patches. Every patch must match, otherwise the build stops.
"""
import re
import shutil
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
ANDROID = HERE.parent
OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "/tmp/v2gen")
PKG_OLD, PKG_NEW, LABEL = "tv.onnowtv.one", "tv.onnowtv.v2one", "ON NOW TV V2"

if OUT.exists():
    shutil.rmtree(OUT)
skip = shutil.ignore_patterns("build", ".gradle", "test-artifacts", "*.apk", "web", "installer", "test", "androidTest")
shutil.copytree(ANDROID / "onnow-one", OUT / "onnow-one", ignore=skip)
shutil.copytree(ANDROID / "vesper-tv" / "app", OUT / "vesper-tv" / "app", ignore=skip)
shutil.copytree(ANDROID / "onnowtv-livetv" / "app", OUT / "onnowtv-livetv" / "app", ignore=skip)

APP = OUT / "onnow-one" / "app" / "src" / "main"
SRC = APP / "java" / "tv" / "rebornplay"
XT = (SRC / "Gorilla.kt").read_text(encoding="utf-8")
for f in (HERE / "src").glob("*.kt"):
    shutil.copy(f, SRC / f.name)
(SRC / "Xt.kt").write_text(XT, encoding="utf-8")

# ---- wording + package, everywhere -----------------------------------------------------------------
WORDS = [
    (PKG_OLD, PKG_NEW),
    ("REBORN PLAY SPORTS HUB", "V2 SPORTS HUB"),
    ("REBORN PLAY", "ON NOW TV V2"),
    ("Reborn Play", LABEL),
    ('"RP"', '"V2"'),
    ('text = "REBORN"', 'text = "ON NOW"'),
    ("New on Reborn", "New on ON NOW TV"),
    ("for your Reborn subscription", "for your ON NOW TV account"),
]
for f in OUT.rglob("*"):
    if f.suffix not in (".kt", ".kts", ".xml", ".java") or not f.is_file():
        continue
    t = f.read_text(encoding="utf-8")
    n = t
    for a, b in WORDS:
        n = n.replace(a, b)
    if n != t:
        f.write_text(n, encoding="utf-8")


def patch(path: Path, old: str, new: str, count: int = 1, regex: bool = False):
    t = path.read_text(encoding="utf-8")
    found = len(re.findall(old, t, flags=re.M)) if regex else t.count(old)
    if found != count:
        sys.exit(f"PATCH FAILED {path.name}: expected {count} match(es), found {found}: {old[:90]!r}")
    path.write_text(re.sub(old, lambda _m: new, t, flags=re.M) if regex else t.replace(old, new), encoding="utf-8")


def mask(s: str) -> str:
    return ", ".join("0x%02X" % (ord(c) ^ 0x45) for c in s)


# ---- Xt = Reborn's own line catalogue reader (all movies + series on the ON NOW TV line), pointed at the V2 line ----
X = SRC / "Xt.kt"
patch(X, "object Gorilla {", "object Xt {")
patch(X, 'const val SCHEME = "https"; const val HOST = "gorillaposition.xyz"; const val PORT = "443"\n    const val BASE = "$SCHEME://$HOST:$PORT"',
      'val BASE: String get() = "${Gorilla.SCHEME}://${Gorilla.HOST}:${Gorilla.PORT}"')
patch(X, "    class Catalog(val movies: List<Item>, val series: List<Item>, val movieCats: List<Pair<String, String>>, val seriesCats: List<Pair<String, String>>)\n    @Volatile var catalog: Catalog? = null\n",
      "    var catalog: Gorilla.Catalog?\n        get() = Gorilla.catalog\n        set(value) { Gorilla.catalog = value }\n")
_x = X.read_text(encoding="utf-8")
_x = re.sub(r"(?<![.\w])Catalog\(", "Gorilla.Catalog(", _x).replace("): Catalog =", "): Gorilla.Catalog =")
X.write_text(_x, encoding="utf-8")
patch(X, '"RebornPlay/2.5 Android"', '"ONNowTV/1.0"')
patch(X, "var backdrop: String? = null; var direct = \"\"; var trailer = \"\"", "var backdrop: String? = null; var direct = \"\"; var trailer = \"\"; var tmdb = \"\"")
patch(X, '                        "youtube_trailer" -> trailer = str(r)\n', '                        "youtube_trailer" -> trailer = str(r)\n                        "tmdb", "tmdb_id" -> tmdb = str(r)\n')
patch(X, "category = catNames[catId], categoryId = catId, added = if (added > 0) added else lastMod, playUrl = playUrl,", "category = catNames[catId], categoryId = catId, added = if (added > 0) added else lastMod, playUrl = playUrl, tmdbId = tmdb.trim().toLongOrNull()?.takeIf { it > 0 },")
patch(X, "            poster = info.optString(\"movie_image\")", "            tmdbId = item.tmdbId ?: info.optString(\"tmdb_id\").trim().toLongOrNull()?.takeIf { it > 0 },\n            poster = info.optString(\"movie_image\")")

# ---- project files ---------------------------------------------------------------------------------
patch(OUT / "onnow-one" / "settings.gradle.kts", 'include(":app", ":livetv", ":installer")', 'include(":app", ":livetv")')
patch(OUT / "onnow-one" / "build.gradle.kts", "/tmp/one-build/", "/tmp/v2-build/")
patch(OUT / "onnow-one" / "app" / "build.gradle.kts", "/tmp/one-lint-app.txt", "/tmp/v2-lint-app.txt")
patch(APP / "res" / "values" / "livetv_reskin.xml", r'^\s*<string name="brand_[a-z0-9_]+">.*</string>\n', "", count=4, regex=True)

# ---- tamper guards know the new app ----------------------------------------------------------------
patch(SRC / "Lockdown.kt", r"private val n = intArrayOf\([^)]*\)", f"private val n = intArrayOf({mask(LABEL)})", regex=True)
patch(SRC / "Lockdown.kt", r"private val p = intArrayOf\([^)]*\)", f"private val p = intArrayOf({mask(PKG_NEW)})", regex=True)
patch(OUT / "vesper-tv/app/src/main/java/tv/vesper/app/security/IntegrityGuard.kt",
      "running != expected && running != expectedOnePackage()", f'running != expected && running != expectedOnePackage() && running != "{PKG_NEW}"')

# ---- sign-in: the Live TV line can be mapped to a different login on the V2 server -----------------
patch(SRC / "RebornActivity.kt", "tv.onnowtv.livetv.data.AuthStore.saveCredentials(ctx, user, pass)", "Gorilla.saveLive(ctx, user, pass)")

# An account whose Live TV line isn't working still signs in and gets movies & shows.
R = SRC / "RebornActivity.kt"
patch(R, 'if (it is LiveLoader.BadLogin) { signOutQuiet(ctx); token = null; toast = it.message; stage = "login" }', 'android.util.Log.w("OnNowV2", "live tv: ${it.message}")')
patch(R, "if (it is LiveLoader.BadLogin) loadError = it.message else liveReady = true", "liveReady = true")

# ---- playback: streams are looked up when Play is pressed, every option goes to Swap stream ---------
D = SRC / "DetailScreen.kt"
patch(D, "startAtMs: Long = 0L) {\n    TrailerPlayer.halt(); HomePip.close()",
      'startAtMs: Long = 0L) {\n    if (Gorilla.needsLookup(meta, url)) { Gorilla.resolveThenPlay(activity, meta, title, url, cwId, startAtMs); return }\n    TrailerPlayer.halt(); HomePip.close()')
patch(D, '.ifBlank { meta.runtime ?: "" }, url)', '.ifBlank { meta.runtime ?: "" }, Gorilla.stableUrl(url))')
patch(D, r"^    val one = JSONArray\(\)\.put\(.*\)\.toString\(\)$", "    val one = Gorilla.sourcesJson(url)", regex=True)

# Opening a title's page starts looking for its alternative streams, so Play never has to wait for them.
patch(D, r"^(fun DetailScreen\(activity: Activity, initial: Item,.*\{)$", "fun DetailScreen(activity: Activity, initial: Item, onBack: () -> Unit, onHome: () -> Unit, onActor: (CastMember) -> Unit = {}) {\n    LaunchedEffect(initial.id) { Gorilla.prewarm(activity, initial) }", regex=True)

# ---- every TMDB title is playable (nothing is "not on your service") --------------------------------
E = SRC / "Extras.kt"
patch(E, "fun find(t: Item, hdOnly: Boolean = false) = find(t.type, t.name, t.yearInt, hdOnly)",
      'fun find(t: Item, hdOnly: Boolean = false): Item? = if (t.id.startsWith("tmdb:")) (if (Gorilla.catalog?.movies?.firstOrNull()?.id?.startsWith("movie:") == true) find(t.type, t.name, t.yearInt, hdOnly) else null) ?: Gorilla.fromTmdb(t) else find(t.type, t.name, t.yearInt, hdOnly)')
patch(E, 'Match.find(if (o.optString("media_type") == "tv") "series" else "movie", o.optString("title", o.optString("name")), o.optString("year").take(4).toIntOrNull() ?: 0)',
      "Match.find(item(o))")
patch(SRC / "LibraryScreens.kt", "Match.find(c.type, c.title, c.year?.toIntOrNull() ?: 0)",
      'Match.find(Item("tmdb:${c.tmdbId}", c.type, c.title, c.poster, null, year = c.year, tmdbId = c.tmdbId))')
patch(SRC / "BoxSets.kt", "films[s.slug] = match(fetchFilms(s.slug), index)", "films[s.slug] = fetchFilms(s.slug).mapNotNull { Match.find(it) }")

G = SRC / "Grids.kt"
patch(G, "    var more by remember { mutableStateOf<List<Item>>(emptyList()) }\n",
      "    var more by remember { mutableStateOf<List<Item>>(emptyList()) }\n    var extra by remember { mutableStateOf<List<Item>>(emptyList()) }\n")
patch(G, "        more = emptyList()\n", "        more = emptyList(); extra = emptyList()\n")
patch(G, "more = Tmdb.search(q.trim()).filter { it.poster != null && Match.find(it, hdOnly = true) == null }.distinctBy { it.id }.take(14)",
      "val found = Tmdb.search(q.trim()).filter { it.poster != null }.distinctBy { it.id }; more = found.filter { Match.find(it, hdOnly = true) == null }.take(14); extra = found.mapNotNull { Match.find(it) }")
patch(G, "val shown = remember(results) { results.distinctBy { it.id } }",
      'val shown = remember(results, extra) { (results + extra).distinctBy { it.type + ":" + Match.norm(it.name) + ":" + it.yearInt }.distinctBy { it.id } }')
patch(G, "results.isEmpty() && channels.isEmpty() && more.isEmpty()", "results.isEmpty() && extra.isEmpty() && channels.isEmpty() && more.isEmpty()")

# ---- Home: Networks + Studios as rectangle tiles (like V2), each opening its own grid ----------------
H = SRC / "HomeScreen.kt"
# Same order as the V2 home: Continue Watching, Networks, Studios, then the shelves, Coming Soon last.
patch(H, '    rows += "calendar" to Triple("From your calendar", "Coming Up", emptyList())',
      '    rows += "networks" to Triple("Browse", "Networks", emptyList())\n    rows += "studios" to Triple("Browse", "Studios", emptyList())\n    rows += "calendar" to Triple("From your calendar", "Coming Up", emptyList())')
patch(H, 'if (NotifyScan.coming.isNotEmpty()) rows.add(minOf(2, rows.size), "coming_soon" to', 'val soonRow = if (NotifyScan.coming.isEmpty()) null else ("coming_soon" to')
patch(H, 'Triple("Coming soon · Press OK to be reminded", "Coming Soon", NotifyScan.coming))', 'Triple("Coming soon · Press OK to be reminded", "Coming Soon", NotifyScan.coming))')
patch(H, "    return rows\n}", "    soonRow?.let { rows += it }\n    return rows\n}")
patch(SRC / "Store.kt", "known.take(1) + soon + known.drop(1) + unknown.filter { it.first != \"live\" && it.first != \"coming_soon\" && it.first != \"calendar\" }",
      "known + unknown.filter { it.first != \"live\" && it.first != \"coming_soon\" && it.first != \"calendar\" } + soon")
patch(H, 'key == "live" -> LiveRow(1 + i, rowNav, 200.dp, onChannel)',
      'key == "networks" || key == "studios" -> V2BrandRow(key, 1 + i, rowNav) { b -> nav.go(Route.Brand(key, b.slug, b.name)) }\n                    key == "live" -> LiveRow(1 + i, rowNav, 200.dp, onChannel)')
patch(H, 'key == "live" -> LiveRow(1 + i, rowNav, tileH, onChannel)',
      'key == "networks" || key == "studios" -> V2BrandRow(key, 1 + i, rowNav) { b -> nav.go(Route.Brand(key, b.slug, b.name)) }\n                            key == "live" -> LiveRow(1 + i, rowNav, tileH, onChannel)')
N = SRC / "Nav.kt"
patch(N, "    object Calendar : Route()\n", "    object Calendar : Route()\n    data class Brand(val kind: String, val slug: String, val name: String) : Route()\n")
patch(N, "r is Route.Actor || r is Route.Calendar", "r is Route.Actor || r is Route.Calendar || r is Route.Brand")
patch(R, "                    is Route.Calendar -> CalendarScreen(", "                    is Route.Brand -> key(cur.slug) { if (cur.kind == \"studios\") StudioScreen(cur.slug, cur.name, onBack = { nav.back() }, onOpen = { nav.go(Route.Detail(it)) }, onPlay = { it.playUrl?.let { url -> launchPlayer(activity, it, it.name, url, it.id) } ?: nav.go(Route.Detail(it)) }) else BrandScreen(cur.kind, cur.slug, cur.name) { nav.go(Route.Detail(it)) } }\n                    is Route.Calendar -> CalendarScreen(")

# Home keeps to the V2 set of rows: the provider's own categories stay on the Movies / TV Shows tabs.
patch(H, "    for (i in 0 until maxOf(mRows.size, sRows.size)) { mRows.getOrNull(i)?.let { rows += it }; sRows.getOrNull(i)?.let { rows += it } }\n", "")

# Rows move like the actors row: the highlight walks across the screen and the row only slides at the edges.
patch(SRC / "Shelves.kt", "    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) { content() }", "    content()")

# ---- Home Live TV row opens on Entertainment unless the customer picks another category ------------
for f in (H, SRC / "SettingsScreen.kt"):
    patch(f, 'cats.firstOrNull { it.name.contains("sky sports", true) }' if f == H else 'cs.firstOrNull { it.name.contains("sky sports", true) }',
          ('cats' if f == H else 'cs') + '.firstOrNull { it.name.contains("entertainment", true) }')

# ---- Player bar: Swap stream button (opens the list of every stream found for the title) ------------
PO = OUT / "vesper-tv/app/src/main/java/tv/vesper/app/PlayerOverlay.kt"
patch(PO, "val onNextEp: () -> Unit, val onActivity: () -> Unit,\n)", "val onNextEp: () -> Unit, val onActivity: () -> Unit, val onStream: () -> Unit = {},\n)")
patch(PO, "onNextEp = { bump(); onNextEpisode() }, onActivity = bump,\n", "onNextEp = { bump(); onNextEpisode() }, onActivity = bump, onStream = { bump(); sheet = SheetKind.Stream },\n")
patch(SRC / "PlayerDock.kt", '                Pill(Icons.Outlined.ClosedCaption, "Subs", u, st.onSubs)\n',
      '                if (st.streams.size > 1) { Pill(Icons.Filled.SwapHoriz, "Swap stream", u, st.onStream); Spacer(Modifier.width(d(12f))) }\n                Pill(Icons.Outlined.ClosedCaption, "Subs", u, st.onSubs)\n')

# ---- Player buttons: blue-tinted frosted glass, white ring on the highlighted one --------------------
PD = SRC / "PlayerDock.kt"
patch(PD, ".background(Color(0x59060B14))\n    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f))))",
      ".background(Color(0x7A0B2A5E))\n    .background(Brush.verticalGradient(listOf(Color(0xFFA9D2FF).copy(alpha = 0.42f), Color(0xFF4F9BFF).copy(alpha = 0.20f), Color(0xFF1B55D0).copy(alpha = 0.16f))))")
patch(PD, "Modifier.border((4f * u).dp, Blue, CircleShape) else Modifier.border((2f * u).dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.18f))), CircleShape)",
      "Modifier.border((4f * u).dp, Color.White, CircleShape) else Modifier.border((2f * u).dp, Brush.verticalGradient(listOf(Color(0xFFD6EAFF).copy(alpha = 0.85f), Color(0xFF5AA2FF).copy(alpha = 0.30f))), CircleShape)")

# ---- artwork: the V2 tile + "ON NOW TV" wordmark under the names the screens already use ------------
VRES = ANDROID / "vesper-tv" / "app" / "src" / "main" / "res"
RES = APP / "res"
for d in ("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"):
    for a, b in (("ic_launcher.png", "reborn_icon.png"), ("ic_launcher_round.png", "reborn_icon_round.png")):
        if (VRES / f"mipmap-{d}" / a).exists() and (RES / f"mipmap-{d}").is_dir():
            shutil.copy(VRES / f"mipmap-{d}" / a, RES / f"mipmap-{d}" / b)
banner = Image.open(VRES / "drawable-xhdpi" / "tv_banner.png").convert("RGBA")
for f in RES.glob("drawable-*/reborn_tv_banner.png"):
    banner.resize(Image.open(f).size, Image.LANCZOS).save(f)
# The customer's "ON NOW TV V2" logo: black turned into transparency so it floats on any screen.
import numpy as np
src = np.asarray(Image.open(HERE / "art" / "logo.png").convert("RGB")).astype(np.float32)
alpha = src.max(axis=2)
rgb = np.clip(src * 255.0 / np.maximum(alpha, 1.0)[..., None], 0, 255)
logo = Image.fromarray(np.dstack([rgb, alpha]).astype(np.uint8), "RGBA").crop((57, 229, 1917, 561))
for f in RES.glob("drawable-*/reborn_banner.png"):
    h = Image.open(f).size[1]
    logo.resize((int(logo.width * h / logo.height), h), Image.LANCZOS).save(f)
pill = logo.crop((0, 0, 580, 332))
for f in RES.glob("drawable-*/reborn_mark.png"):
    s = Image.open(f).size[0]
    m = Image.new("RGBA", (s, s), (0, 0, 0, 0)); p = pill.resize((int(s * 0.9), int(s * 0.9 * 332 / 580)), Image.LANCZOS)
    m.alpha_composite(p, ((s - p.width) // 2, (s - p.height) // 2)); m.save(f)
for f in RES.glob("drawable-*/reborn_tv_banner.png"):
    w, h = Image.open(f).size
    b = Image.new("RGBA", (w, h), (6, 8, 15, 255)); p = logo.resize((int(w * 0.9), int(w * 0.9 * logo.height / logo.width)), Image.LANCZOS)
    b.alpha_composite(p, ((w - p.width) // 2, (h - p.height) // 2)); b.convert("RGB").save(f)
(RES / "drawable-nodpi").mkdir(exist_ok=True)
shutil.copy(HERE / "art" / "login_bg.webp", RES / "drawable-nodpi" / "v2_login_bg.webp")

# ---- original V2 colours + sign-in screen (artwork behind, glass card) -------------------------------
U = SRC / "Ui.kt"
patch(U, "val Bg0 = Color(0xFF0A1222)", "val Bg0 = Color(0xFF06080F)")
patch(U, "val Bg1 = Color(0xFF0F1A2E)", "val Bg1 = Color(0xFF0A0E1A)")
patch(U, "val Bg2 = Color(0xFF172540)", "val Bg2 = Color(0xFF111827)")
L = SRC / "LoginScreen.kt"
patch(L, "        ScreenBackdrop()\n", "        V2LoginBackdrop()\n")
patch(L, ".background(Bg1.copy(alpha = 0.88f)).border(1.dp, Line, RoundedCornerShape(18.dp))",
      ".background(Brush.linearGradient(listOf(Color(0xC70E162A), Color(0xE6060A16)))).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))")
patch(L, "listOf(if (f) BlueBright else Blue, Color(0xFF3FB0F0))", "listOf(if (f) BlueBright else Blue, Color(0xFF2EA8E8))")

# ---- player: logo top-left whenever the controls are up (pause) --------------------------------------
patch(PO, "        // v2.16.42 — Settings cog (top-LEFT, per operator request).\n",
      "        AnimatedVisibility(visible = !inParty && !showFullLoader && dockVisible && sheet == SheetKind.None && PlayerDockSkin.dock != null, enter = fadeIn(tween(220)), exit = fadeOut(tween(280)),\n"
      "            modifier = Modifier.align(Alignment.TopStart).padding(top = 34.dp, start = 48.dp).zIndex(3f)) {\n"
      "            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.reborn_banner), null, Modifier.height(40.dp), contentScale = androidx.compose.ui.layout.ContentScale.FillHeight)\n"
      "        }\n"
      "        // v2.16.42 — Settings cog (top-LEFT, per operator request).\n")

left = [str(p.relative_to(OUT)) + ":" + ln.strip()[:110] for p in SRC.glob("*.kt") for ln in p.read_text(encoding="utf-8").splitlines()
        if re.search(r'"[^"]*\bReborn\b[^"]*"', ln) and "Log." not in ln and "User-Agent" not in ln and "UserAgent" not in ln]
print("GENERATED", OUT)
print("leftover Reborn wording:", len(left))
for x in left:
    print("  ", x)

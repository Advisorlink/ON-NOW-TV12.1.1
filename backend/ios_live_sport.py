"""Live sport on right now for the Apple Live TV web app. A port of the Android app's LiveSportsClassifier, SportsSportIdentity and SportsLiveEvents; the word lists below are generated from those files."""
import re
import time
import unicodedata
from typing import Any, Dict, List, Optional

RULES = [["afl", [" afl ", " aflw ", "aussie rules", "australian football", "fox footy", "watch afl"]], ["nrl", [" nrl ", "rugby league", "state of origin", "fox league", "watch nrl"]], ["motorsport", ["motogp", "moto gp", "moto2", "moto3", "formula e", "indycar", "nascar"]], ["f1", ["formula 1", "formula one", " f1 ", "grand prix", "gp weekend", "monza", "silverstone", "spa francorchamps", "singapore gp"]], ["motorsport", ["motogp", "moto gp", "moto2", "moto3", "formula e", "nascar", "indycar", "supercars", "wrc", "world rally", "goodwood festival", "festival of speed", "le mans", "world endurance", "world superbike", "wsbk", "extreme e"]], ["golf", ["golf", "pga tour", "dp world tour", "liv golf", "ryder cup", "solheim cup", "presidents cup", "the masters", "u.s. open golf", "the open", "scottish open", "irish open", " lpga"]], ["cricket", ["cricket", "test match", "the ashes", " odi ", " t20 ", "ipl ", "big bash", "bbl", "world test", "county championship", "one day international"]], ["nrl", ["nrl ", "rugby league", "state of origin", "super league", "kangaroos", "kiwis"]], ["rugby", ["rugby", "six nations", "rugby championship", "rugby world cup", "super rugby", "wallabies", "all blacks", "premiership rugby", "top 14", "united rugby"]], ["afl", [" afl ", "aussie rules", "australian football", "afl live", "afl round", "afl finals", "aflw"]], ["nfl", [" nfl ", "super bowl", "american football", "college football", "ncaa football"]], ["nba", [" nba ", "basketball", "wnba", "euroleague basketball", "nba finals", "ncaa basketball", "march madness"]], ["nhl", [" nhl ", "ice hockey", "hockey night", "stanley cup"]], ["mlb", [" mlb ", " mlb:", "baseball", "world series", "mlb network", "mlb tonight", "mlb live", "mlb game", "yankees", "red sox", "dodgers", "mets", "brewers", "pirates", "phillies", "orioles", "blue jays", "astros", "oakland athletics", "mariners", "twins", "guardians", "tigers", "royals", "white sox", "braves", "marlins", "nationals", "padres", "rockies", "diamondbacks", "reds", "cubs", "fenway", "wrigley", "yankee stadium", "dodger stadium", "citi field", "camden yards", "coors field", "sunday night baseball", "little league world series"]], ["tennis", ["tennis", "wimbledon", "us open tennis", "australian open", "french open", "roland garros", " atp ", " wta ", "davis cup", "billie jean king cup"]], ["mma", [" ufc ", "ufc ", "boxing", "heavyweight", "mma ", "bellator", "one championship", "professional fighters league", "world boxing", "sky sports boxing", "top rank boxing"]], ["wwe", ["wwe ", "wwe raw", "smackdown", "wrestlemania", "aew ", "all elite wrestling", "impact wrestling"]], ["cycling", ["cycling", "tour de france", "giro d'italia", "vuelta", "world tour cycling", "uci "]], ["athletics", ["athletics", "diamond league", "world athletics", "olympics live", "marathon", "track and field"]], ["soccer", ["premier league", "champions league", "europa league", "world cup", "euro 20", "euro 21", "euro 22", "euro 24", "euro 26", "copa america", "copa libertadores", "la liga", "serie a", "bundesliga", "ligue 1", " mls ", "fa cup", "carabao cup", "efl", "womens super league", "wsl ", "afc cup", "nations league", "concacaf", "football live", "soccer", "fifa ", "uefa ", "football"]]]
NON_LIVE = [" highlights", "highlights ", "extended highlights", "match highlights", "goals & highlights", "goals and highlights", " replay ", " replay:", "replayed", " rerun", " re-run", " encore ", "encore:", " review ", "review:", " recap ", "recap:", "post-match", "post match", " reaction ", "reaction:", "build-up", "build up", " preview ", "preview:", "best of ", "top 10", "top ten", " classic ", "classic:", "throwback", "greatest", "documentary", "the story of", " special ", " draft ", "draft:", " draft.", "hall of fame", "retrospective", " retro ", "retro:", "top plays", "top moments", "all-time", " archive ", "archives:", " vintage ", "history of", " retro-", "flashback", "iconic moments", "greatest moments", "the making of"]
ORDER = ["soccer", "f1", "motorsport", "golf", "cricket", "tennis", "rugby", "nrl", "afl", "nfl", "nba", "nhl", "mlb", "mma", "cycling", "athletics", "wwe", "other"]
LABEL = {"soccer": "Football", "f1": "Formula 1", "motorsport": "Motorsport", "golf": "Golf", "cricket": "Cricket", "tennis": "Tennis", "rugby": "Rugby Union", "nrl": "Rugby League", "afl": "AFL", "nfl": "NFL", "nba": "Basketball", "nhl": "Ice Hockey", "mlb": "Baseball", "mma": "Combat Sports", "cycling": "Cycling", "athletics": "Athletics", "wwe": "Wrestling"}
COLOUR = {"soccer": "#3EB44A", "f1": "#E10600", "motorsport": "#FF6A00", "golf": "#7FC57F", "cricket": "#CC1F1F", "tennis": "#DCFF3F", "rugby": "#1F3E7A", "nrl": "#6E37FF", "afl": "#E30E2E", "nfl": "#875A2B", "nba": "#F57C1F", "nhl": "#6FDCFF", "mlb": "#1257A6", "mma": "#B80020", "cycling": "#FFCB05", "athletics": "#FF3B7A", "wwe": "#C8A027"}
AFL_TEAMS = ["adelaide crows", "brisbane lions", "carlton", "collingwood", "essendon", "fremantle", "geelong", "gold coast suns", "gws giants", "hawthorn", "melbourne demons", "north melbourne", "port adelaide", "richmond tigers", "st kilda", "sydney swans", "west coast eagles", "western bulldogs"]
NRL_TEAMS = ["brisbane broncos", "canberra raiders", "canterbury bulldogs", "cronulla sharks", "gold coast titans", "manly sea eagles", "melbourne storm", "newcastle knights", "new zealand warriors", "north queensland cowboys", "parramatta eels", "penrith panthers", "south sydney rabbitohs", "st george illawarra", "sydney roosters", "wests tigers", "redcliffe dolphins"]
SUPER = "\u1d38\u1da6\u1d5b\u1d49"
_punct = re.compile(r"[^\w\s]", re.U)
_test = re.compile(r" (1st|2nd|3rd|4th|5th) test ")


def _norm(s: str) -> str:
    s = "".join(c for c in unicodedata.normalize("NFD", s) if not unicodedata.combining(c)).lower()
    return " ".join(re.sub(r"[^a-z0-9]+", " ", s).split())


def _live_word(title: str) -> bool:
    if SUPER in title:
        return True
    return " live " in " " + "".join(c.lower() if c.isalnum() else " " for c in title) + " "


def _non_live(title: str) -> bool:
    hay = " " + title.lower() + " "
    return any(m in hay for m in NON_LIVE)


def _identity(raw: str) -> Optional[str]:
    t = " " + _norm(raw) + " "
    has = lambda *w: any(" " + x + " " in t for x in w)
    pair = lambda names: sum(1 for n in names if " " + n + " " in t) >= 2
    if has("afl", "aflw", "australian football") or pair(AFL_TEAMS):
        return "afl"
    if has("nrl", "nrlw", "rugby league", "state of origin") or pair(NRL_TEAMS):
        return "nrl"
    if has("nfl", "american football", "ncaa football", "college football", "super bowl"):
        return "nfl"
    if has("a league", "alw"):
        return "soccer"
    if has("sheffield shield", "big bash", "wbbl", "bbl") or _test.search(t):
        return "cricket"
    return None


def _rules(hay: str) -> Optional[str]:
    for bucket, needles in RULES:
        if any(n in hay for n in needles):
            return bucket
    return None


def _title_bucket(title: str) -> Optional[str]:
    return _identity(title) or _rules(" " + _punct.sub(" ", title).lower() + " ") or _rules(" " + title.lower() + " ")


def bucket(title: str, channel: str) -> Optional[str]:
    """The sport when this programme is a live game, else None."""
    if not _live_word(title) or _non_live(title):
        return None
    b = _title_bucket(title) or _rules(" " + title.lower() + " " + channel.lower() + " ")
    if b:
        return b
    ch = channel.lower()
    return "other" if any(w in ch for w in ("sport", "espn", "bein", "dazn", "tsn ", "eurosport")) else None


def _key(title: str) -> str:
    t = _norm(re.sub(r"\s+@\s+", " v ", title))
    t = re.sub(r"\b(live|hd|uhd|fhd|4k)\b", " ", t)
    return " ".join(re.sub(r"\b(vs|versus|at)\b", " v ", t).split())


def _lcn(c: Dict[str, Any]) -> int:
    try:
        return int(c.get("lcn"))
    except (TypeError, ValueError):
        return 1 << 31


def events(channels: List[Dict[str, Any]], epg: Dict[str, List[Dict[str, Any]]], now: Optional[float] = None) -> Dict[str, Any]:
    """One entry per game on now: the first channel showing it, the title, sport and how many channels carry it."""
    now = now or time.time()
    groups: Dict[str, Dict[str, Any]] = {}
    with_guide = live = 0
    for c in channels:
        rows = epg.get(str(c.get("stream_id"))) or []
        p = next((r for r in rows if (r.get("startTimestamp") or 0) <= now < (r.get("stopTimestamp") or 0)), None)
        if not p:
            continue
        with_guide += 1
        title = p.get("title") or ""
        b = bucket(title, c.get("name") or "")
        if not b:
            continue
        live += 1
        g = groups.setdefault(b + "|" + _key(title), {"b": b, "src": []})
        g["src"].append((c, p))
    out = []
    for g in groups.values():
        g["src"].sort(key=lambda x: (_lcn(x[0]), x[0].get("name") or ""))
        c, p = g["src"][0]
        out.append({"c": c, "b": g["b"], "src": [x[0] for x in g["src"][:40]], "t": (p.get("title") or "").replace(SUPER, "").strip(), "s": int(p.get("startTimestamp") or 0) * 1000,
                    "e": int(p.get("stopTimestamp") or 0) * 1000, "n": len({str(x[0].get("stream_id")) for x in g["src"]})})
    out.sort(key=lambda x: (ORDER.index(x["b"]) if x["b"] in ORDER else 99, _lcn(x["c"]), x["c"].get("name") or ""))
    return {"ch": len(channels), "g": with_guide, "n": live, "events": out[:80]}

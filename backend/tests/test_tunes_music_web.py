"""Tests for the /tunes iPhone/iPad Music web app backend (tunes_web + mix)."""
import os
import time
import requests

BASE = os.environ.get("REACT_APP_BACKEND_URL", "https://rebrand-app-5.preview.emergentagent.com").rstrip("/")
USERNAME = "testuser"
PASSWORD = "testpass123"


def _token():
    r = requests.post(f"{BASE}/api/auth/login", json={"username": USERNAME, "password": PASSWORD, "client_id": "tv.onnow.tunes.web"}, timeout=20)
    assert r.status_code == 200, r.text
    return r.json()["access_token"]


TOKEN = None


def tok():
    global TOKEN
    if not TOKEN:
        TOKEN = _token()
    return TOKEN


def H():
    return {"Authorization": f"Bearer {tok()}"}


# ── Guard: unauth should be 401 ──
def test_tunes_requires_auth():
    for p in ["/api/tunes/dz/chart/0/tracks", "/api/tunes/match?artist=Queen&title=Bohemian%20Rhapsody&seconds=354",
              "/api/tunes/lyrics?artist=Queen&title=Bohemian%20Rhapsody", "/api/tunes/podcasts/top"]:
        r = requests.get(f"{BASE}{p}", timeout=20)
        assert r.status_code == 401, f"{p} -> {r.status_code} {r.text[:200]}"


def test_dz_chart_tracks():
    r = requests.get(f"{BASE}/api/tunes/dz/chart/0/tracks", headers=H(), timeout=30)
    assert r.status_code == 200, r.text[:300]
    j = r.json()
    assert "data" in j and isinstance(j["data"], list) and len(j["data"]) > 0


def test_dz_blocked_path():
    r = requests.get(f"{BASE}/api/tunes/dz/user/1", headers=H(), timeout=20)
    assert r.status_code == 404


def test_match_queen():
    r = requests.get(f"{BASE}/api/tunes/match", params={"artist": "Queen", "title": "Bohemian Rhapsody", "seconds": 354}, headers=H(), timeout=60)
    assert r.status_code == 200, r.text[:300]
    j = r.json()
    assert "ids" in j and 1 <= len(j["ids"]) <= 5
    assert all(isinstance(x, str) and len(x) >= 5 for x in j["ids"])


def test_lyrics():
    r = requests.get(f"{BASE}/api/tunes/lyrics", params={"artist": "Queen", "title": "Bohemian Rhapsody", "duration": 354}, headers=H(), timeout=30)
    assert r.status_code == 200
    j = r.json()
    assert "synced" in j and "plain" in j
    assert (j["synced"] or j["plain"]), "expected some lyric content for Bohemian Rhapsody"


def test_podcasts_top():
    r = requests.get(f"{BASE}/api/tunes/podcasts/top", headers=H(), timeout=30)
    assert r.status_code == 200
    assert isinstance(r.json().get("shows"), list) and len(r.json()["shows"]) > 0


def test_podcasts_search():
    r = requests.get(f"{BASE}/api/tunes/podcasts/search", params={"q": "daily"}, headers=H(), timeout=30)
    assert r.status_code == 200
    shows = r.json().get("shows")
    assert isinstance(shows, list) and len(shows) > 0


def test_podcasts_episodes():
    s = requests.get(f"{BASE}/api/tunes/podcasts/search", params={"q": "daily"}, headers=H(), timeout=30).json()["shows"]
    show_id = s[0]["id"]
    r = requests.get(f"{BASE}/api/tunes/podcasts/episodes", params={"id": show_id}, headers=H(), timeout=40)
    assert r.status_code == 200
    j = r.json()
    assert j.get("show") and isinstance(j.get("episodes"), list) and len(j["episodes"]) > 0
    ep = j["episodes"][0]
    for k in ("id", "title", "url", "duration"):
        assert k in ep


# ── Mix (unauthenticated endpoints) ──

def test_mix_full_flow_and_guest_security():
    # Start a mix
    r = requests.post(f"{BASE}/api/mix/start", timeout=20)
    assert r.status_code == 200
    s = r.json()
    code, key = s["code"], s["key"]
    assert len(code) == 5 and len(key) > 10

    try:
        # Guest look (no auth)
        r = requests.get(f"{BASE}/api/mix/{code}", timeout=20)
        assert r.status_code == 200 and r.json().get("ok") is True
        # Guest can search
        r = requests.get(f"{BASE}/api/mix/{code}/search", params={"q": "Queen"}, timeout=25)
        assert r.status_code == 200
        songs = r.json().get("songs") or []
        assert len(songs) > 0
        song = songs[0]
        # Guest can add a song
        r = requests.post(f"{BASE}/api/mix/{code}/add", json={"song": song}, timeout=20)
        assert r.status_code == 200 and r.json().get("ok") is True

        # Guest CANNOT pull/skip/end (no key)
        r = requests.post(f"{BASE}/api/mix/pull", json={"code": code, "key": "guest-bad-key"}, timeout=20)
        assert r.status_code == 404, f"guest must not read queue: {r.status_code}"
        r = requests.post(f"{BASE}/api/mix/end", json={"code": code, "key": "guest-bad-key"}, timeout=20)
        # end with wrong key: silently no-op, mix still active
        assert r.status_code == 200
        r = requests.get(f"{BASE}/api/mix/{code}", timeout=20)
        assert r.status_code == 200, "mix must still be alive after wrong-key end"

        # Host (correct key) pulls
        r = requests.post(f"{BASE}/api/mix/pull", json={"code": code, "key": key}, timeout=20)
        assert r.status_code == 200
        pulled = r.json().get("songs") or []
        assert len(pulled) >= 1 and pulled[0]["title"]
    finally:
        # Clean up: end with host key
        r = requests.post(f"{BASE}/api/mix/end", json={"code": code, "key": key}, timeout=20)
        assert r.status_code == 200
        # Verify 404 after end (reset)
        r = requests.get(f"{BASE}/api/mix/{code}", timeout=20)
        assert r.status_code == 404


def test_mix_search_unknown_code_is_404():
    r = requests.get(f"{BASE}/api/mix/ZZZZZ/search", params={"q": "Queen"}, timeout=20)
    assert r.status_code == 404


def test_mix_add_unknown_code_is_404():
    r = requests.post(f"{BASE}/api/mix/ZZZZZ/add", json={"song": {"id": "1", "title": "X", "artist": "Y"}}, timeout=20)
    assert r.status_code == 404

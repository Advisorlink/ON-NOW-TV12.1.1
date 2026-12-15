"""The hub must show today's games even while the score service's own board is still on yesterday."""
import asyncio
import time
from datetime import datetime, timezone

import pytest

import sportshub


def _ev(i, start_ms, state):
    iso = datetime.fromtimestamp(start_ms / 1000, timezone.utc).strftime("%Y-%m-%dT%H:%MZ")
    return {"id": str(i), "name": f"A{i} at B{i}", "shortName": f"A{i} @ B{i}", "date": iso,
            "status": {"type": {"state": state, "completed": state == "post"}},
            "competitions": [{"competitors": [{"homeAway": "home", "team": {"id": "1", "displayName": "B"}, "score": "1"},
                                              {"homeAway": "away", "team": {"id": "2", "displayName": "A"}, "score": "2"}]}]}


@pytest.fixture
def boards(monkeypatch):
    now = int(time.time() * 1000)
    day = lambda ms: datetime.fromtimestamp(ms / 1000, sportshub._PT).strftime("%Y%m%d")
    yesterday, today = now - 20 * 3600_000, now + 3 * 3600_000
    later = now + 5 * 24 * 3600_000
    cal = [datetime.fromtimestamp(ms / 1000, timezone.utc).strftime("%Y-%m-%dT08:00Z") for ms in (yesterday, today, later)]
    asked = []

    async def fake_get(url, params=None, ttl=20):
        if "/basketball/nba/" not in url:
            return {"events": []}
        d = (params or {}).get("dates")
        asked.append(d)
        if d is None:
            return {"day": {"date": f"{day(yesterday)[:4]}-{day(yesterday)[4:6]}-{day(yesterday)[6:]}"}, "leagues": [{"calendar": cal}],
                    "events": [_ev(1, yesterday, "post")]}
        if d == day(today):
            return {"events": [_ev(2, today, "pre")]}
        if d == day(later):
            return {"events": [_ev(3, later, "pre")]}
        return {"events": []}

    monkeypatch.setattr(sportshub, "_get", fake_get)
    sportshub._cache.clear()
    return asked


def test_live_includes_todays_games_when_default_board_is_yesterday(boards):
    out = asyncio.run(sportshub.live(tier=1))
    ids = [g["id"] for g in out["games"]]
    assert "2" in ids and "1" not in ids and "3" not in ids
    assert out["status"] == "ok" and out["failedLeagues"] == []


def test_league_view_shows_latest_result_and_next_games(boards):
    out = asyncio.run(sportshub.scoreboard("basketball", "nba"))
    assert [g["id"] for g in out["games"]] == ["2", "1"]


def test_league_view_finds_next_game_day_when_nothing_is_coming_up(boards, monkeypatch):
    async def nothing(*_a):
        return []

    monkeypatch.setattr(sportshub, "_window", nothing)
    out = asyncio.run(sportshub.scoreboard("basketball", "nba"))
    assert [g["id"] for g in out["games"]] == ["3", "1"]


def test_picked_day_uses_the_viewers_clock(boards):
    now = datetime.now(timezone.utc)
    out = asyncio.run(sportshub.live(tier=1, date=now.strftime("%Y%m%d"), tz=0))
    start = datetime(now.year, now.month, now.day, tzinfo=timezone.utc).timestamp() * 1000
    assert all(start <= g["startMs"] < start + 24 * 3600_000 for g in out["games"])
    with pytest.raises(Exception):
        asyncio.run(sportshub.live(tier=1, date="20261301", tz=0))

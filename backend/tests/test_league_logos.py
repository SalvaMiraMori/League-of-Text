"""Logotips de les lligues: GRID primer i, si no n'hi ha, getLeagues de LoL Esports."""
import pytest

from leagueoftext import grid, league_logos, store

LEAGUES = [
    {"id": "98767991310872058", "slug": "lck", "name": "LCK", "image": "http://static.example/lck.png"},
    {"id": "98767975604431411", "slug": "worlds", "name": "Worlds", "image": "https://static.example/worlds.png"},
    {"id": "1", "slug": "first_stand", "name": "First Stand", "image": "https://static.example/fst.png"},
    {"id": "2", "slug": "sense_logo", "name": "Sense logo", "image": ""},
]


@pytest.fixture
def official(monkeypatch):
    """getLeagues respon amb LEAGUES (sense sortir a internet)."""
    calls = []

    def get_leagues():
        calls.append(1)
        return LEAGUES

    from leagueoftext import lolesports

    monkeypatch.setattr(lolesports, "get_leagues", get_leagues)
    monkeypatch.setenv("LOLESPORTS_API_KEY", "k")
    league_logos.clear_cache()
    return calls


def test_logos_from_leagues_by_slug_and_name():
    logos = league_logos.logos_from_leagues(LEAGUES)
    assert logos["lck"] == "https://static.example/lck.png"  # sempre https
    assert logos["first_stand"] == "https://static.example/fst.png"
    assert "sense_logo" not in logos


def test_grid_logo_wins_over_official(official):
    assert league_logos.logo_for("Worlds", "", "https://grid/worlds.png") == "https://grid/worlds.png"
    assert official == []  # no cal demanar getLeagues


def test_official_logo_when_grid_has_none(official):
    assert league_logos.logo_for("Worlds", "", "") == "https://static.example/worlds.png"
    assert league_logos.logo_for("First Stand") == "https://static.example/fst.png"
    assert league_logos.logo_for("first-stand") == "https://static.example/fst.png"
    assert league_logos.logo_for("LEC") == ""  # LoL Esports no en té
    assert len(official) == 1  # memòria cau


def test_cache_expires(official):
    league_logos.official_logos(now=0)
    league_logos.official_logos(now=league_logos.CACHE_S - 1)
    assert len(official) == 1
    league_logos.official_logos(now=league_logos.CACHE_S + 1)
    assert len(official) == 2


def test_without_key_or_on_error_there_is_no_fallback(monkeypatch):
    from leagueoftext import lolesports

    league_logos.clear_cache()
    monkeypatch.delenv("LOLESPORTS_API_KEY", raising=False)
    monkeypatch.setattr(lolesports, "get_leagues", lambda: pytest.fail("sense clau no s'ha de cridar"))
    assert league_logos.logo_for("Worlds") == ""

    def broken():
        raise lolesports.LolEsportsError("HTTP 500")

    league_logos.clear_cache()
    monkeypatch.setenv("LOLESPORTS_API_KEY", "k")
    monkeypatch.setattr(lolesports, "get_leagues", broken)
    assert league_logos.official_logos(now=0) == {}
    # No es torna a provar fins al cap de RETRY_S.
    monkeypatch.setattr(lolesports, "get_leagues", lambda: LEAGUES)
    assert league_logos.official_logos(now=league_logos.RETRY_S - 1) == {}
    assert league_logos.official_logos(now=league_logos.RETRY_S + 1)["lck"]


def _series(logo="", parent_logo=""):
    return {
        "id": "3012986",
        "startTimeScheduled": "2026-11-14T19:00:00Z",
        "format": {"nameShortened": "Bo5"},
        "tournament": {"id": "831635", "name": "Worlds - 2026 (Knockouts: Knockouts)", "nameShortened": "Knockouts",
                       "logoUrl": logo, "parent": {"id": "831634", "name": "Worlds - 2026 (Knockouts)",
                                                   "logoUrl": parent_logo}},
        "teams": [],
    }


def test_series_to_event_uses_tournament_parent_or_official_logo(official):
    image = lambda raw: grid.series_to_event(raw, "unstarted", ("Worlds",))["league"]["image"]  # noqa: E731
    assert image(_series(logo="https://grid/leaf.png", parent_logo="https://grid/parent.png")) == "https://grid/leaf.png"
    assert image(_series(parent_logo="https://grid/parent.png")) == "https://grid/parent.png"
    assert image(_series()) == "https://static.example/worlds.png"
    doc = store.match_document_from_event(grid.series_to_event(_series(), "unstarted", ("Worlds",)))
    assert doc["league"]["image"] == "https://static.example/worlds.png"
    assert "parent { id name logoUrl }" in grid.SERIES_FIELDS

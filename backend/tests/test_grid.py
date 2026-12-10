"""Client de GRID: adaptació de les respostes a la forma que fa servir el backend.

Les dades imiten l'estructura real de Series State i Central Data (Worlds 2026).
"""
import copy

import pytest

from leagueoftext import grid, store
from leagueoftext.game import Game
from leagueoftext.match import Match

GEN, BLG = "47558", "356"


def series(series_id="3012986", fmt="Bo5", tournament="Worlds - 2026 (Knockouts: Knockouts)", short="Knockouts",
           start="2026-11-14T19:00:00Z"):
    return {
        "id": series_id,
        "startTimeScheduled": start,
        "format": {"nameShortened": fmt},
        "tournament": {"id": "831635", "name": tournament, "nameShortened": short, "logoUrl": "x",
                       "parent": {"id": "831634", "name": "Worlds - 2026 (Knockouts)"}},
        "teams": [
            {"baseInfo": {"id": GEN, "name": "Gen.G Esports", "nameShortened": "GEN", "logoUrl": "https://cdn/gen"}},
            {"baseInfo": {"id": BLG, "name": "BILIBILI GAMING", "nameShortened": "BLG", "logoUrl": "https://cdn/blg"}},
        ],
    }


def player(pid, name, kills=0, deaths=0, multikills=None, champion="Ahri", first_kill=False):
    return {"id": pid, "name": name, "character": {"name": champion}, "kills": kills, "deaths": deaths,
            "killAssistsGiven": 0, "totalMoneyEarned": 500, "firstKill": first_kill,
            "multikills": [{"numberOfKills": k, "count": c} for k, c in (multikills or {}).items()]}


def team(team_id, name, side, players, won=False, objectives=None, gold=2500, firsts=()):
    return {"id": team_id, "name": name, "side": side, "won": won,
            "kills": sum(p["kills"] for p in players), "deaths": sum(p["deaths"] for p in players),
            "totalMoneyEarned": gold,
            "objectives": [{"type": k, "completionCount": v, "completedFirst": k in firsts}
                           for k, v in (objectives or {}).items()],
            "players": players}


def game_state(number=1, started=True, finished=False, paused=False, clock=0, blue_kills=None, blue_multi=None,
               blue_objectives=None, red_objectives=None, blue_won=False, first_kill=None, red_firsts=(),
               red_kills=None):
    blue_kills = blue_kills or {}
    red_kills = red_kills or {}
    # Els jugadors arriben desordenats: l'adaptador els ordena per id.
    blue = [player(pid, name, kills=blue_kills.get(name, 0), multikills=(blue_multi or {}).get(name),
                   first_kill=name == first_kill)
            for pid, name in (("22090", "Ruler"), ("21335", "Kiin"), ("21233", "Canyon"), ("22132", "Duro"),
                              ("22958", "Chovy"))]
    red = [player(pid, name, kills=red_kills.get(name, 0), first_kill=name == first_kill)
           for pid, name in (("1001", "Bin"), ("1002", "Xun"), ("1003", "Knight"), ("1004", "Viper"), ("1005", "ON"))]
    return {"id": f"uuid-{number}", "sequenceNumber": number, "started": started, "finished": finished,
            "paused": paused, "startedAt": "2026-11-14T19:53:19.800Z", "clock": {"currentSeconds": clock},
            "teams": [team(BLG, "BILIBILI GAMING", "red", red, won=not blue_won and finished, objectives=red_objectives,
                           firsts=red_firsts),
                      team(GEN, "Gen.G Esports", "blue", blue, won=blue_won, objectives=blue_objectives)]}


def state(games, updated="2026-11-14T20:00:00.000Z", started=True, finished=False, series_id="3012986"):
    return {"id": series_id, "started": started, "finished": finished, "valid": True, "updatedAt": updated,
            "teams": [{"id": GEN, "name": "Gen.G Esports", "score": 0, "won": False},
                      {"id": BLG, "name": "BILIBILI GAMING", "score": 0, "won": False}],
            "games": games}


# --------------------------------------------------------------------------- calendari


@pytest.mark.parametrize("fmt, expected", [("Bo1", 1), ("Bo3", 3), ("Bo5", 5), ("", 1), (None, 1)])
def test_best_of(fmt, expected):
    assert grid.best_of({"format": {"nameShortened": fmt}}) == expected


def test_league_for_matches_prefix_and_parent():
    leagues = ("LCK", "LEC", "LCS", "Worlds", "MSI", "First Stand")
    assert grid.league_for({"name": "Worlds - 2026 (Swiss: Swiss)"}, leagues) == "Worlds"
    assert grid.league_for({"name": "Swiss", "parent": {"name": "Worlds - 2026"}}, leagues) == "Worlds"
    assert grid.league_for({"name": "First Stand - 2027 (Groups: Groups)"}, leagues) == "First Stand"
    assert grid.league_for({"name": "LCS Challengers 2027"}, ("LCK",)) is None
    assert grid.league_for({"name": "LCKC - 2027"}, ("LCK",)) is None  # no és la LCK


def test_series_to_event_has_lolesports_shape():
    event = grid.series_to_event(series(), "unstarted", ("Worlds",))
    assert event["state"] == "unstarted"
    assert event["startTime"] == "2026-11-14T19:00:00Z"
    assert event["blockName"] == "Knockouts"
    assert event["league"] == {"id": "831635", "name": "Worlds", "slug": "worlds", "image": "x"}
    assert [g["id"] for g in event["match"]["games"]] == [f"3012986-{n}" for n in range(1, 6)]

    match = Match.from_event(event)
    assert match.match_id == "3012986" and match.best_of == 5
    assert match.title() == "GEN vs BLG"
    assert match.next_game_id() == "3012986-1"

    doc = store.match_document_from_event(event)
    assert doc["teams"][0] == {"id": GEN, "code": "GEN", "name": "Gen.G Esports", "image": "https://cdn/gen"}
    assert doc["bestOf"] == 5 and doc["league"]["slug"] == "worlds"


def test_series_to_event_keeps_team_colors():
    raw = series()
    raw["teams"][0]["baseInfo"].update(colorPrimary="#b69419", colorSecondary="#3151b7")
    event = grid.series_to_event(raw, "unstarted", ("Worlds",))
    gen, blg = event["match"]["teams"]
    assert gen["color"] == "#b69419" and gen["colorSecondary"] == "#3151b7"
    assert "color" not in blg  # GRID no els ha donat
    doc = store.match_document_from_event(event)
    assert doc["teams"][0]["color"] == "#b69419" and "color" not in doc["teams"][1]
    assert "colorPrimary colorSecondary" in grid.SERIES_FIELDS


def test_league_slug_matches_app():
    assert grid.league_slug("First Stand") == "first_stand"
    assert grid.league_slug("Worlds") == "worlds"


def test_iter_schedule_events_paginates(monkeypatch):
    from datetime import datetime, timezone

    monkeypatch.setattr(grid, "lol_title_id", lambda: "3")
    pages = {
        None: {"edges": [{"node": series("1", start="2026-11-14T10:00:00Z")}],
               "pageInfo": {"hasNextPage": True, "endCursor": "c1"}},
        "c1": {"edges": [{"node": series("2", start="2026-11-16T10:00:00Z")}],
               "pageInfo": {"hasNextPage": False, "endCursor": None}},
    }
    seen = []

    def fake_graphql(url, query, variables=None):
        seen.append(variables)
        return {"allSeries": pages[variables["after"]]}

    monkeypatch.setattr(grid, "graphql", fake_graphql)
    now = datetime(2026, 11, 15, tzinfo=timezone.utc)
    events = list(grid.iter_schedule_events(now=now))
    assert [(e["id"], e["state"]) for e in events] == [("1", "inProgress"), ("2", "unstarted")]
    assert seen[0]["titleId"] == "3" and seen[0]["from"] == "2026-11-14T00:00:00Z"


# --------------------------------------------------------------------------- jocs


def test_split_game_id():
    assert grid.split_game_id("3012986-2") == ("3012986", 2)
    with pytest.raises(ValueError):
        grid.split_game_id("3012986")


def test_merge_dragons_keeps_known_order():
    first = grid.merge_dragons([], {"cloud": 1})
    assert first == ["cloud"]
    # Un drac nou d'un tipus que va abans a DRAGON_ORDER no reordena els ja coneguts.
    assert grid.merge_dragons(first, {"cloud": 1, "infernal": 1}) == ["cloud", "infernal"]
    assert grid.merge_dragons(["cloud", "infernal"], {"cloud": 1, "infernal": 1, "elder": 1}) == ["cloud", "infernal", "elder"]


def test_dragon_counts_from_objectives():
    objectives = {"slayDragon": 5, "slayOceanDrake": 1, "slayHextechDrake": 2, "slayChemtechDrake": 1,
                  "slayElderDragon": 1, "slayBaron": 1}
    assert grid.dragon_counts(objectives) == {"ocean": 1, "hextech": 2, "chemtech": 1, "elder": 1}


def test_game_to_window_builds_livestats_frame():
    g = game_state(clock=754, blue_kills={"Ruler": 3}, blue_multi={"Ruler": {3: 1}},
                   blue_objectives={"destroyTower": 2, "destroyFortifier": 1, "slayBaron": 1, "slayCloudDrake": 1})
    window = grid.game_to_window(state([g]), g)
    assert window["esportsGameId"] == "3012986-1"
    meta = window["gameMetadata"]["blueTeamMetadata"]
    assert meta["esportsTeamId"] == GEN
    assert [p["summonerName"] for p in meta["participantMetadata"]] == ["Canyon", "Kiin", "Ruler", "Duro", "Chovy"]
    assert window["gameMetadata"]["redTeamMetadata"]["participantMetadata"][0]["participantId"] == 6
    frame = window["frames"][0]
    assert frame["gameState"] == "in_game" and frame["clockSeconds"] == 754
    blue = frame["blueTeam"]
    assert (blue["towers"], blue["inhibitors"], blue["barons"], blue["dragons"]) == (2, 1, 1, ["cloud"])
    ruler = next(p for p in blue["participants"] if p["esportsPlayerId"] == "22090")
    assert ruler["kills"] == 3 and ruler["multikills"] == {"3": 1}


@pytest.mark.parametrize("flags, expected", [({}, "in_game"), ({"paused": True}, "paused"),
                                             ({"finished": True}, "finished")])
def test_game_state_mapping(flags, expected):
    g = game_state(**flags)
    assert grid.game_to_window(state([g]), g)["frames"][0]["gameState"] == expected


def test_get_game_window_none_until_game_starts(monkeypatch):
    monkeypatch.setattr(grid, "get_series_state", lambda sid, max_age=0: state([game_state(1, finished=True)]))
    assert grid.get_game_window("3012986-2") is None  # el joc 2 encara no hi és
    monkeypatch.setattr(grid, "get_series_state", lambda sid, max_age=0: state([game_state(2, started=False)]))
    assert grid.get_game_window("3012986-2") is None
    monkeypatch.setattr(grid, "get_series_state", lambda sid, max_age=0: None)
    assert grid.get_game_window("3012986-1") is None


def test_find_game_winner(monkeypatch):
    games = [game_state(1, finished=True, blue_won=True), game_state(2)]
    monkeypatch.setattr(grid, "get_series_state", lambda sid, max_age=0: state(games))
    assert grid.find_game_winner("3012986", "3012986-1") == GEN
    assert grid.find_game_winner("3012986", "3012986-2") is None  # encara en joc


def test_get_live_event(monkeypatch):
    monkeypatch.setattr(grid, "graphql", lambda url, query, variables=None: {"series": series()})
    monkeypatch.setattr(grid, "get_series_state", lambda sid, max_age=0: state([], started=True))
    event = grid.get_live_event("3012986")
    assert event["state"] == "inProgress" and event["match"]["id"] == "3012986"
    monkeypatch.setattr(grid, "get_series_state", lambda sid, max_age=0: state([], started=False))
    assert grid.get_live_event("3012986") is None
    monkeypatch.setattr(grid, "get_series_state", lambda sid, max_age=0: state([], finished=True))
    assert grid.get_live_event("3012986") is None


def test_state_cache_is_reused_only_when_asked(monkeypatch):
    calls = []
    monkeypatch.setattr(grid, "graphql", lambda url, q, v=None: calls.append(v) or {"seriesState": {"id": v["id"]}})
    grid._state_cache.clear()
    grid.get_series_state("9")
    grid.get_series_state("9", max_age=60)
    grid.get_series_state("9")
    assert len(calls) == 2


def test_graphql_errors_are_raised(monkeypatch):
    class Response:
        status_code = 200

        def json(self):
            return {"errors": [{"message": "Requester forbidden", "extensions": {"errorType": "PERMISSION_DENIED"}}]}

    class Session:
        def post(self, *args, **kwargs):
            return Response()

    monkeypatch.setattr(grid.config, "grid_api_key", lambda: "test")
    monkeypatch.setattr(grid, "_get_session", lambda: Session())
    with pytest.raises(grid.GridError, match="PERMISSION_DENIED"):
        grid.graphql(grid.SERIES_STATE_URL, "query { x }")


def test_missing_grid_key(monkeypatch):
    from leagueoftext import config

    monkeypatch.delenv("GRID_API_KEY", raising=False)
    monkeypatch.delenv("GRID_API_KEY_SECRET_ARN", raising=False)
    config.grid_api_key.cache_clear()
    with pytest.raises(RuntimeError):
        config.grid_api_key()


def test_grid_key_from_secrets_manager(monkeypatch):
    import sys
    from types import SimpleNamespace

    from leagueoftext import config

    calls = []

    class Client:
        def get_secret_value(self, SecretId):
            calls.append(SecretId)
            return {"SecretString": " clau-secreta\n"}

    monkeypatch.setitem(sys.modules, "boto3", SimpleNamespace(client=lambda service: Client()))
    monkeypatch.delenv("GRID_API_KEY", raising=False)
    monkeypatch.setenv("GRID_API_KEY_SECRET_ARN", "arn:aws:secretsmanager:eu:1:secret:grid")
    config.grid_api_key.cache_clear()
    try:
        assert config.grid_api_key() == "clau-secreta"
        assert config.grid_api_key() == "clau-secreta"
        assert calls == ["arn:aws:secretsmanager:eu:1:secret:grid"]  # es llegeix una sola vegada
    finally:
        config.grid_api_key.cache_clear()


def test_invalid_data_source(monkeypatch):
    from leagueoftext import config

    monkeypatch.setenv("DATA_SOURCE", "riot")
    with pytest.raises(RuntimeError):
        config.data_source()


# --------------------------------------------------------------------------- Game amb fotogrames de GRID


def window_at(g, updated, previous=None):
    return grid.game_to_window(state([g], updated=updated), g, previous)


def test_game_with_grid_frames_uses_clock_and_multikill_counts():
    codes = {GEN: "GEN", BLG: "BLG"}
    game = Game.start("3012986", "3012986-1", window_at(game_state(clock=60), "2026-11-14T19:55:00.000Z"), 1, codes)
    game.drain_events()

    # Dues kills en una mateixa lectura, però GRID no diu que sigui una doble: són dues kills soltes.
    g = game_state(clock=300, blue_kills={"Ruler": 2})
    game.update(window_at(g, "2026-11-14T19:59:00.000Z", game.last_frame)["frames"][0])
    # Després, una triple segons els comptadors de GRID.
    g = game_state(clock=600, blue_kills={"Ruler": 5}, blue_multi={"Ruler": {2: 1, 3: 1}})
    game.update(window_at(g, "2026-11-14T20:04:00.000Z", game.last_frame)["frames"][0])

    events = game.drain_events()
    assert [e.text for e in events] == [
        "Ruler got the first blood!\nRuler got a kill.",
        "Ruler got a triple kill.\nRuler is unstoppable!",
    ]
    assert [e.playing_time for e in events] == ["05:00", "10:00"]


def test_game_with_grid_frames_pause_dragons_and_soul():
    codes = {GEN: "GEN", BLG: "BLG"}
    game = Game.start("3012986", "3012986-1", window_at(game_state(clock=60), "2026-11-14T19:55:00.000Z"), 1, codes)
    game.drain_events()

    drakes = {"slayInfernalDrake": 1, "slayOceanDrake": 1, "slayCloudDrake": 1}
    g = game_state(clock=1200, blue_objectives=drakes)
    game.update(window_at(g, "2026-11-14T20:15:00.000Z", game.last_frame)["frames"][0])
    g = game_state(clock=1250, paused=True, blue_objectives=drakes)
    game.update(window_at(g, "2026-11-14T20:16:00.000Z", game.last_frame)["frames"][0])
    g = game_state(clock=1250, blue_objectives=drakes)
    game.update(window_at(g, "2026-11-14T20:20:00.000Z", game.last_frame)["frames"][0])
    g = game_state(clock=1500, blue_objectives={**drakes, "slayCloudDrake": 2})
    game.update(window_at(g, "2026-11-14T20:25:00.000Z", game.last_frame)["frames"][0])

    texts = [e.text for e in game.drain_events()]
    # Dracs nous en una mateixa lectura: ordre fix (DRAGON_ORDER); els ja coneguts no es mouen.
    assert texts == [
        "GEN killed an infernal dragon.",
        "GEN killed an ocean dragon.",
        "GEN killed a cloud dragon.",
        "GEN reached soul point (cloud soul).",
        "The game has been paused!",
        "The game has been unpaused!\nTime paused: 04:00",
        "GEN killed a cloud dragon.",
        "GEN got the cloud soul!",
    ]
    assert game.playing_seconds == 1500


def test_game_with_grid_frames_survives_roundtrip():
    codes = {GEN: "GEN", BLG: "BLG"}
    game = Game.start("3012986", "3012986-1", window_at(game_state(clock=60), "2026-11-14T19:55:00.000Z"), 1, codes)
    restored = Game.from_dict(copy.deepcopy(game.to_dict()))
    g = game_state(clock=300, blue_kills={"Kiin": 1})
    restored.update(window_at(g, "2026-11-14T19:59:00.000Z", restored.last_frame)["frames"][0])
    assert [e.type for e in restored.drain_events()] == ["first_blood"]


# --------------------------------------------------------------------------- inici tardà


def start_late(g):
    return Game.start("3012986", "3012986-1", window_at(g, "2026-11-14T20:01:00.000Z"), 1, {GEN: "GEN", BLG: "BLG"})


def test_late_start_announces_missed_events_with_the_right_teams():
    g = game_state(clock=420, red_kills={"Knight": 1}, first_kill="Knight", blue_kills={"Ruler": 2},
                   red_objectives={"destroyTower": 1}, red_firsts=("destroyTower",), blue_objectives={"destroyTower": 1})
    game = start_late(g)
    events = game.drain_events()
    assert [(e.seq, e.type, e.text) for e in events] == [
        (1, "game_start", "GEN vs BLG game 1 has just started!"),
        (2, "first_tower", "BLG destroyed the first tower!"),  # GRID diu que la primera va ser de BLG
        (3, "tower", "GEN destroyed a tower."),
        (4, "first_blood", "Knight got the first blood!\nKnight got a kill."),
        (5, "kill", "Ruler got 2 kills."),  # no és una doble: GRID no l'ha comptada
    ]
    assert events[0].playing_time == "00:00" and events[1].playing_time == "07:00"

    # Les lectures següents continuen des d'aquí, sense repetir res.
    g = game_state(clock=500, red_kills={"Knight": 1}, first_kill="Knight", blue_kills={"Ruler": 3},
                   red_objectives={"destroyTower": 1}, red_firsts=("destroyTower",), blue_objectives={"destroyTower": 1})
    game.update(window_at(g, "2026-11-14T20:02:00.000Z", game.last_frame)["frames"][0])
    # Ruler porta 3 kills sense morir: la ratxa es compta des de l'inici tardà.
    assert [e.text for e in game.drain_events()] == ["Ruler got a kill.\nRuler is on a killing spree!"]


def test_very_late_start_sends_a_single_summary():
    g = game_state(clock=1500, blue_kills={"Ruler": 6, "Chovy": 3}, first_kill="Ruler",
                   blue_objectives={"destroyTower": 5, "slayCloudDrake": 2, "slayBaron": 1})
    game = start_late(g)
    events = game.drain_events()
    assert len(events) == 1 and events[0].seq == 1 and events[0].type == "game_start"
    assert events[0].text == "GEN vs BLG game 1 is already in progress (25:00)."
    assert "GEN 9 – 0 BLG" in events[0].push_body() and "T 5–0" in events[0].push_body()
    assert game.first_blood and game.first_tower  # no es tornaran a anunciar


def test_late_start_while_paused_or_finished():
    game = start_late(game_state(clock=300, paused=True))
    assert [e.type for e in game.drain_events()] == ["game_start", "pause"]
    assert game.is_paused
    game = start_late(game_state(clock=1800, finished=True, blue_won=True))
    assert game.ended


# --------------------------------------------------------------------------- draft

#: Draft de la final (joc 1): (equip, tipus, campió, jugador que el juga).
FINAL_DRAFT = [
    (GEN, "ban", "Nocturne", None), (BLG, "ban", "Qiyana", None), (GEN, "ban", "Orianna", None),
    (BLG, "ban", "Cassiopeia", None), (GEN, "ban", "Vi", None), (BLG, "ban", "Lulu", None),
    (GEN, "pick", "Lee Sin", "Canyon"), (BLG, "pick", "Renata Glasc", "ON"), (BLG, "pick", "Kalista", "Viper"),
    (GEN, "pick", "Syndra", "Chovy"), (GEN, "pick", "Olaf", "Kiin"), (BLG, "pick", "Locke", "Knight"),
    (BLG, "ban", "Ezreal", None), (GEN, "ban", "Jax", None), (BLG, "ban", "Seraphine", None),
    (GEN, "ban", "Camille", None), (BLG, "pick", "K'Sante", "Bin"), (GEN, "pick", "Corki", "Ruler"),
    (GEN, "pick", "Nami", "Duro"), (BLG, "pick", "Jarvan IV", "Xun"),
]
#: Als tests els jugadors de BLG es diuen Bin, Xun, Knight, Viper i ON; els de GEN, com a la final.
DRAFT_PLAYERS = {"ON", "Viper", "Knight", "Bin", "Xun", "Canyon", "Chovy", "Kiin", "Ruler", "Duro"}


def with_draft(g, actions=len(FINAL_DRAFT), assigned=True, patch="16.20"):
    """Afegeix les ``actions`` primeres accions del draft (desordenades, com pot arribar de GRID).

    Amb ``assigned`` els jugadors ja tenen el campió (el joc ha carregat); si no, encara no.
    """
    g = copy.deepcopy(g)
    g["titleVersion"] = {"name": patch}
    g["draftActions"] = [
        {"sequenceNumber": str(n), "type": kind, "drafter": {"id": team_id, "type": "team"},
         "draftable": {"id": f"champ-{champion}", "type": "character", "name": champion}}
        for n, (team_id, kind, champion, _) in enumerate(FINAL_DRAFT[:actions], start=1)
    ][::-1]
    champions = {player: champion for _, kind, champion, player in FINAL_DRAFT if player}
    for t in g["teams"]:
        for p in t["players"]:
            p["character"] = {"id": f"champ-{champions[p['name']]}", "name": champions[p["name"]]} if assigned else None
    return g


def test_draft_from_game_orders_actions_and_finds_players():
    window = window_at(with_draft(game_state(clock=0)), "2026-11-14T19:50:00.000Z")
    draft = window["draft"]
    assert draft["patch"] == "16.20" and draft["complete"] is True
    assert draft["blue"]["teamId"] == GEN and draft["red"]["teamId"] == BLG
    assert [b["champion"] for b in draft["blue"]["bans"]] == ["Nocturne", "Orianna", "Vi", "Jax", "Camille"]
    assert [b["champion"] for b in draft["red"]["bans"]] == ["Qiyana", "Cassiopeia", "Lulu", "Ezreal", "Seraphine"]
    ddragon = "https://ddragon.leagueoflegends.com/cdn/16.20.1/img/champion/"
    assert draft["blue"]["bans"][0]["image"] == ddragon + "Nocturne.png"
    assert draft["blue"]["picks"][0]["image"] == ddragon + "LeeSin.png"
    assert draft["red"]["picks"][0]["image"] == ddragon + "Renata.png"
    assert [(p["champion"], p["player"]) for p in draft["blue"]["picks"]] == [
        ("Lee Sin", "Canyon"), ("Syndra", "Chovy"), ("Olaf", "Kiin"), ("Corki", "Ruler"), ("Nami", "Duro"),
    ]
    assert [a["seq"] for a in draft["actions"]] == list(range(1, 21))
    assert draft["actions"][7] == {"seq": 8, "type": "pick", "side": "red", "champion": "Renata Glasc"}


def test_draft_is_none_without_actions_and_incomplete_while_picking():
    assert window_at(game_state(), "2026-11-14T19:50:00.000Z")["draft"] is None
    draft = window_at(with_draft(game_state(), actions=9, assigned=False), "2026-11-14T19:50:00.000Z")["draft"]
    assert draft["complete"] is False
    assert [p["champion"] for p in draft["red"]["picks"]] == ["Renata Glasc", "Kalista"]
    assert draft["red"]["picks"][0]["player"] == ""


def test_draft_is_announced_once_when_complete():
    codes = {GEN: "GEN", BLG: "BLG"}
    # El joc es veu durant el draft (9 accions): es desa, però no s'anuncia.
    g = with_draft(game_state(clock=0), actions=9, assigned=False)
    game = Game.start("3012986", "3012986-1", window_at(g, "2026-11-14T19:50:00.000Z"), 1, codes)
    assert [e.type for e in game.drain_events()] == ["game_start"]
    assert len(game.draft["actions"]) == 9 and not game.draft_notified

    # Picks complets però sense jugadors assignats i el joc a 0:00: encara s'espera.
    game.update_draft(window_at(with_draft(game_state(clock=0), assigned=False), "2026-11-14T19:52:00.000Z")["draft"])
    assert game.drain_events() == []

    # Ja se sap qui juga cada campió: una sola notificació, a 00:00 i sense marcador.
    game = Game.from_dict(copy.deepcopy(game.to_dict()))
    game.update_draft(window_at(with_draft(game_state(clock=0)), "2026-11-14T19:53:00.000Z")["draft"])
    events = game.drain_events()
    assert [(e.seq, e.type, e.playing_time) for e in events] == [(2, "draft", "00:00")]
    assert events[0].text == (
        "Draft complete! (patch 16.20)\n"
        "GEN: Lee Sin (Canyon), Syndra (Chovy), Olaf (Kiin), Corki (Ruler), Nami (Duro)\n"
        "BLG: Renata Glasc (ON), Kalista (Viper), Locke (Knight), K'Sante (Bin), Jarvan IV (Xun)\n"
        "Bans: GEN Nocturne, Orianna, Vi, Jax, Camille · BLG Qiyana, Cassiopeia, Lulu, Ezreal, Seraphine"
    )
    assert events[0].push_body() == events[0].text

    game = Game.from_dict(copy.deepcopy(game.to_dict()))
    game.update_draft(window_at(with_draft(game_state(clock=60)), "2026-11-14T19:55:00.000Z")["draft"])
    assert game.drain_events() == [] and game.draft["complete"]


def test_draft_without_players_is_announced_once_the_game_runs():
    game = start_late(with_draft(game_state(clock=0), assigned=False))
    assert [e.type for e in game.drain_events()] == ["game_start"]
    g = with_draft(game_state(clock=30), assigned=False)
    window = window_at(g, "2026-11-14T20:02:00.000Z", game.last_frame)
    game.update_draft(window["draft"], window["frames"][0]["clockSeconds"])
    events = game.drain_events()
    assert [e.type for e in events] == ["draft"]
    assert "GEN: Lee Sin, Syndra, Olaf, Corki, Nami" in events[0].text


def test_complete_draft_goes_before_the_game_start():
    g = with_draft(game_state(clock=420, red_kills={"Knight": 1}, first_kill="Knight"))
    events = start_late(g).drain_events()
    assert [(e.seq, e.type, e.playing_time) for e in events] == [
        (1, "draft", "00:00"), (2, "game_start", "00:00"), (3, "first_blood", "07:00"),
    ]
    assert events[0].stats["blue"]["kills"] == 0 and events[0].stats["red"]["kills"] == 0


# --------------------------------------------------------------------------- posicions

from leagueoftext import positions  # noqa: E402

#: Objectes reals de la final (joc 1) que delaten la posició.
ITEMS = {
    "Kiin": ["Doran's Blade", "Unleashed Teleport (Top Lane Quest Reward)"],
    "Canyon": ["Black Cleaver", "Jungle Quest Reward"],
    "Chovy": ["Blackfire Torch", "Mid Lane Quest Reward"],
    "Ruler": ["Trinity Force", "Infinity Edge"],
    "Duro": ["Dream Maker", "Echoes of Helia"],
    "Bin": ["Top Lane Quest Reward"], "Xun": ["Jungle Quest Reward"], "Knight": ["Mid Lane Quest Reward"],
    "Viper": ["Statikk Shiv"], "ON": ["Celestial Opposition"],
}


def with_items(g, players=ITEMS):
    for t in g["teams"]:
        for p in t["players"]:
            p["inventory"] = {"items": [{"name": n} for n in players.get(p["name"], [])]}
    return g


@pytest.mark.parametrize("items, expected", [
    (["Unleashed Teleport (Top Lane Quest Reward)"], "top"),
    (["Jungle Quest Reward"], "jungle"),
    (["Mid Lane Quest Reward"], "mid"),
    (["Support Quest Reward"], "support"),
    (["World Atlas"], "support"),
    (["Bloodsong", "Tunneler"], "support"),
    (["Scorchclaw Pup"], "jungle"),
    (["Doran's Blade", "Infinity Edge"], ""),
    ([], ""),
])
def test_role_from_items(items, expected):
    assert positions.role_from_items(items) == expected


def test_order_picks_uses_items_then_known_roles_then_elimination():
    picks = [{"playerId": p, "itemRole": r} for p, r in
             (("sup", "support"), ("jg", ""), ("adc", ""), ("mid", "mid"), ("top", ""))]
    ordered = positions.order_picks(picks, {"jg": "jungle", "top": "top"})
    assert [(p["playerId"], p["role"]) for p in ordered] == [
        ("top", "top"), ("jg", "jungle"), ("mid", "mid"), ("adc", "bot"), ("sup", "support"),
    ]
    assert all("itemRole" not in p for p in ordered)


def test_order_picks_items_win_over_known_roles_and_unknowns_fill_free_slots():
    # Kiin juga de mid aquesta partida (objectes), encara que se'l coneixia com a top.
    picks = [{"playerId": "a", "itemRole": ""}, {"playerId": "kiin", "itemRole": "mid"},
             {"playerId": "b", "itemRole": ""}, {"playerId": "c", "itemRole": "support"}, {"playerId": "d", "itemRole": ""}]
    ordered = positions.order_picks(picks, {"kiin": "top"})
    # No se sap on van a, b i d: ocupen top, jungla i ADC per ordre de pick, sense posició.
    assert [(p["playerId"], p["role"]) for p in ordered] == [
        ("a", ""), ("b", ""), ("kiin", "mid"), ("d", ""), ("c", "support"),
    ]


def test_order_picks_while_drafting():
    picks = [{"playerId": "", "itemRole": ""}, {"playerId": "", "itemRole": ""}]
    assert [p["role"] for p in positions.order_picks(picks)] == ["", ""]


def test_draft_is_ordered_by_position_and_roles_are_learned():
    g = with_items(with_draft(game_state(clock=1500)))
    game = start_late(g)
    blue = game.draft["blue"]["picks"]
    assert [(p["player"], p["role"]) for p in blue] == [
        ("Kiin", "top"), ("Canyon", "jungle"), ("Chovy", "mid"), ("Ruler", "bot"), ("Duro", "support"),
    ]
    assert [p["player"] for p in game.draft["red"]["picks"]] == ["Bin", "Xun", "Knight", "Viper", "ON"]
    assert "GEN: Olaf (Kiin), Lee Sin (Canyon), Syndra (Chovy), Corki (Ruler), Nami (Duro)" in game.drain_events()[0].text
    # Totes 10 posicions s'aprenen (les ADC, per eliminació) per a les partides següents.
    assert game.new_roles["22090"] == {"name": "Ruler", "role": "bot"}
    assert len(game.new_roles) == 10


def test_known_roles_order_the_draft_before_the_game_starts():
    roles = {"21335": "top", "21233": "jungle", "22958": "mid", "22090": "bot", "22132": "support"}
    g = with_draft(game_state(clock=0))
    game = Game.start("3012986", "3012986-1", window_at(g, "2026-11-14T19:50:00.000Z"), 1,
                      {GEN: "GEN", BLG: "BLG"}, player_roles=roles)
    assert [p["player"] for p in game.draft["blue"]["picks"]] == ["Kiin", "Canyon", "Chovy", "Ruler", "Duro"]
    # BLG no és coneguda: ordre de pick.
    assert [p["player"] for p in game.draft["red"]["picks"]] == ["ON", "Viper", "Knight", "Bin", "Xun"]
    assert game.new_roles == {}
    restored = Game.from_dict(copy.deepcopy(game.to_dict()))
    assert restored.player_roles == roles


# --------------------------------------------------------------------------- icones (Data Dragon)

from leagueoftext import champions  # noqa: E402


@pytest.mark.parametrize("name, expected", [
    ("Lee Sin", "LeeSin"), ("K'Sante", "KSante"), ("Jarvan IV", "JarvanIV"), ("Dr. Mundo", "DrMundo"),
    ("Wukong", "MonkeyKing"), ("Nunu & Willump", "Nunu"), ("Cho'Gath", "Chogath"), ("Olaf", "Olaf"),
])
def test_guess_champion_id(name, expected):
    assert champions.guess_id(name) == expected


@pytest.mark.parametrize("patch, expected", [("16.20", "16.20.1"), ("16.20.1", "16.20.1"), ("", None), (None, None)])
def test_version_for_patch(patch, expected):
    assert champions.version_for(patch) == expected  # sense xarxa no hi ha "última versió"


def test_icon_url_uses_champion_json_once_per_version(monkeypatch):
    calls = []

    def fake_get_json(path):
        calls.append(path)
        if path == "/api/versions.json":
            return ["16.23.1", "16.22.1"]
        return {"data": {"MonkeyKing": {"id": "MonkeyKing", "name": "Wukong"},
                         "Newchamp": {"id": "Newchamp", "name": "New'Champ the Great"}}}

    monkeypatch.setattr(champions, "_get_json", fake_get_json)
    base = "https://ddragon.leagueoflegends.com/cdn/16.20.1/img/champion/"
    assert champions.icon_url("Wukong", "16.20.1") == base + "MonkeyKing.png"
    assert champions.icon_url("New'Champ the Great", "16.20.1") == base + "Newchamp.png"
    assert champions.icon_url("Olaf", "16.20.1") == base + "Olaf.png"  # no és al json: es dedueix
    assert calls == ["/cdn/16.20.1/data/en_US/champion.json"]
    assert champions.version_for(None) == "16.23.1"
    assert champions.icon_url("", "16.20.1") == "" and champions.icon_url("Olaf", None) == ""


def test_failed_download_is_retried_later(monkeypatch):
    assert champions.champion_ids("16.20.1") == {}  # sense xarxa (fixture)
    monkeypatch.setattr(champions, "_get_json", lambda path: {"data": {"Olaf": {"id": "Olaf", "name": "Olaf"}}})
    assert champions.champion_ids("16.20.1") == {"olaf": "Olaf"}


# --------------------------------------------------------------------------- jugadors

@pytest.mark.parametrize("xp, level", [(0, 1), (279, 1), (280, 2), (659, 2), (660, 3), (18359, 17), (18360, 18),
                                       (24850, 18), (None, 1)])
def test_level_from_xp(xp, level):
    assert grid.level_from_xp(xp) == level


def with_player_stats(g):
    """Afegeix els camps propis de LoL que dona GRID a cada jugador (valors de la final)."""
    for t in g["teams"]:
        for p in t["players"]:
            p.update({"netWorth": 14000, "totalMoneyEarned": 14620, "alive": p["name"] != "Viper",
                      "currentHealth": 0 if p["name"] == "Viper" else 2132, "maxHealth": 4120,
                      "experiencePoints": 24850, "visionScore": 42.62425231933594, "kdaRatio": 15.0,
                      "killParticipation": 78.94736842105263,
                      "unitKills": [{"unitName": "minion", "count": 210}, {"unitName": "neutralMinion", "count": 15},
                                    {"unitName": "ward", "count": 9}]})
    return g


def test_players_from_game_has_the_stats_of_each_player():
    g = with_player_stats(with_items(with_draft(game_state(clock=1500, blue_kills={"Ruler": 3},
                                                           blue_multi={"Ruler": {2: 1, 3: 0}}))))
    kiin = next(p for p in g["teams"][1]["players"] if p["name"] == "Kiin")
    kiin["inventory"]["items"].insert(0, {"name": "Oracle Lens"})  # GRID barreja el talismà amb la resta
    players = window_at(g, "2026-11-14T20:20:00.000Z")["players"]
    assert [p["player"] for p in players["blue"]] == ["Canyon", "Kiin", "Ruler", "Duro", "Chovy"]  # per id
    kiin = players["blue"][1]
    assert kiin == {
        "playerId": "21335", "player": "Kiin", "champion": "Olaf",
        "image": "https://ddragon.leagueoflegends.com/cdn/16.20.1/img/champion/Olaf.png",
        "itemRole": "top", "kills": 0, "deaths": 0, "assists": 0, "level": 18, "gold": 14620, "netWorth": 14000,
        # La recompensa de missió no és a l'inventari i el talismà va l'últim; sense Data Dragon, sense icona.
        "items": [{"name": "Doran's Blade", "image": ""}, {"name": "Oracle Lens", "image": ""}],
        "kda": 15.0, "killParticipation": 78.9, "visionScore": 42.6,
        "cs": 225,  # 210 minions + 15 monstres (els guards no compten)
        "alive": True, "respawnIn": 0, "health": 2132, "maxHealth": 4120, "multikills": {},
    }
    assert players["blue"][2]["multikills"] == {"2": 1}  # només les que han passat
    assert next(p for p in players["red"] if p["player"] == "Viper")["alive"] is False


def test_players_from_game_without_players():
    g = game_state()
    for t in g["teams"]:
        t["players"] = []
    assert window_at(g, "2026-11-14T19:50:00.000Z")["players"] is None


def test_item_icon_url_prefers_summoners_rift(monkeypatch):
    monkeypatch.setattr(champions, "_get_json", lambda path: {"data": {
        "3031": {"name": "Infinity Edge", "maps": {"11": True}},
        "223031": {"name": "Infinity Edge", "maps": {"11": False, "30": True}},
        "1001": {"name": "Boots", "maps": {"12": True}},
        "1002": {"name": "Boots", "maps": {"11": True}},
    }})
    base = "https://ddragon.leagueoflegends.com/cdn/16.20.1/img/item/"
    assert champions.item_icon_url("Infinity Edge", "16.20.1") == base + "3031.png"
    assert champions.item_icon_url("boots", "16.20.1") == base + "1002.png"
    assert champions.item_icon_url("Unleashed Teleport (Top Lane Quest Reward)", "16.20.1") == ""
    assert champions.item_icon_url("Boots", None) == ""


def test_players_are_ordered_by_position_and_go_with_each_event():
    g = with_player_stats(with_items(with_draft(game_state(clock=1500))))
    game = start_late(g)
    assert [(p["player"], p["role"]) for p in game.players["blue"]] == [
        ("Kiin", "top"), ("Canyon", "jungle"), ("Chovy", "mid"), ("Ruler", "bot"), ("Duro", "support"),
    ]
    assert [p["player"] for p in game.players["red"]] == ["Bin", "Xun", "Knight", "Viper", "ON"]
    assert all("itemRole" not in p for side in ("blue", "red") for p in game.players[side])
    # El draft i l'inici no porten jugadors (són d'abans que la partida es mogui).
    assert [(e.type, e.players is None) for e in game.drain_events()] == [("draft", True), ("game_start", True)]

    # Lectura nova: els esdeveniments porten els jugadors d'aquella mateixa lectura.
    g = with_player_stats(with_items(with_draft(game_state(clock=1560, blue_kills={"Chovy": 1}))))
    window = window_at(g, "2026-11-14T20:02:00.000Z", game.last_frame)
    game.update_players(window["players"])
    game.update(window["frames"][0])
    event = game.drain_events()[0]
    assert event.type == "first_blood" and event.players["blue"][2]["kills"] == 1
    assert event.to_firestore()["players"] == game.players

    restored = Game.from_dict(copy.deepcopy(game.to_dict()))
    assert restored.players == game.players
    game.update_players(None)  # una lectura sense dades no esborra els jugadors
    assert game.players == restored.players


def test_players_use_known_roles_before_the_items_say_anything():
    roles = {"21335": "top", "21233": "jungle", "22958": "mid", "22090": "bot", "22132": "support"}
    game = Game.start("3012986", "3012986-1", window_at(game_state(clock=60), "2026-11-14T19:55:00.000Z"), 1,
                      {GEN: "GEN", BLG: "BLG"}, player_roles=roles)
    assert [p["player"] for p in game.players["blue"]] == ["Kiin", "Canyon", "Chovy", "Ruler", "Duro"]
    assert [p["role"] for p in game.players["red"]] == ["", "", "", "", ""]
    assert "players" not in game.drain_events()[0].to_firestore()


def test_baron_power_plays_are_ordered_by_baron():
    team = {"baronPowerPlays": [{"id": "baronPowerPlay-1", "value": 2985}, {"id": "baronPowerPlay-0", "value": 1874},
                                {"id": "baronPowerPlay-2", "value": 6818}]}
    assert grid.baron_power_plays(team) == [1874, 2985, 6818]
    assert grid.baron_power_plays({}) == []


# --------------------------------------------------------------------------- minimapa


def with_map(game, bounds=True):
    """Afegeix al joc les dades del minimapa, com les de la quarta partida de la final."""
    game = copy.deepcopy(game)
    if bounds:
        game["map"] = {"bounds": {"min": {"x": 0.0, "y": -300.0}, "max": {"x": 15000.0, "y": 14700.0}}}
    game["structures"] = [
        {"id": "blue-turret-top-1", "type": "tower", "side": "blue", "destroyed": True, "currentHealth": 0,
         "maxHealth": 5000, "position": {"x": 981.2, "y": 10441.0}, "respawnClock": {"currentSeconds": 0}},
        {"id": "red-inhibitor-mid", "type": "fortifier", "side": "red", "destroyed": True, "currentHealth": 0,
         "maxHealth": 3300, "position": {"x": 11593, "y": 11669}, "respawnClock": {"currentSeconds": 280}},
        {"id": "blue-nexus", "type": "base", "side": "blue", "destroyed": False, "currentHealth": 5500,
         "maxHealth": 5500, "position": {"x": 1572, "y": 1678}, "respawnClock": None},
    ]
    game["nonPlayerCharacters"] = [
        {"id": "baron", "alive": False, "position": {"x": 5007, "y": 10471}, "respawnClock": {"currentSeconds": 299}},
        {"id": "riftScuttlerTop", "alive": True, "position": {"x": 4400, "y": 9600}, "respawnClock": {"currentSeconds": 0}},
        {"id": "thornboundAtakhan", "alive": False, "position": None, "respawnClock": {"currentSeconds": 0}},
    ]
    positions = {"Kiin": (12477, 13082, False, 61), "Chovy": (3810.4, 9702.6, True, 0), "Bin": (13074, 13662, True, 0)}
    for t in game["teams"]:
        for p in t["players"]:
            if p["name"] in positions:
                x, y, alive, respawn = positions[p["name"]]
                p["position"] = {"x": x, "y": y}
                p["alive"] = alive
                p["respawnClock"] = {"currentSeconds": respawn}
    return game


def test_map_from_game_converts_positions_and_clocks():
    game = with_map(game_state(4, clock=2575))
    window = grid.game_to_window(state([game]), game)
    game_map = window["map"]
    assert game_map["bounds"] == {"minX": 0.0, "minY": -300.0, "maxX": 15000.0, "maxY": 14700.0}
    assert game_map["structures"] == [
        {"id": "blue-turret-top-1", "type": "tower", "side": "blue", "x": 981, "y": 10441, "destroyed": True,
         "health": 0, "maxHealth": 5000},
        {"id": "red-inhibitor-mid", "type": "inhibitor", "side": "red", "x": 11593, "y": 11669, "destroyed": True,
         "health": 0, "maxHealth": 3300, "respawnIn": 280},
        {"id": "blue-nexus", "type": "nexus", "side": "blue", "x": 1572, "y": 1678, "destroyed": False,
         "health": 5500, "maxHealth": 5500},
    ]
    # Atakhan no té posició (no ha sortit): no s'hi posa.
    assert game_map["monsters"] == [
        {"id": "baron", "x": 5007, "y": 10471, "alive": False, "respawnIn": 299},
        {"id": "riftScuttlerTop", "x": 4400, "y": 9600, "alive": True},
    ]
    # Els jugadors sense posició no hi surten; els morts porten el temps de reaparició.
    assert game_map["players"] == [
        {"playerId": "21335", "side": "blue", "x": 12477, "y": 13082, "alive": False, "respawnIn": 61},
        {"playerId": "22958", "side": "blue", "x": 3810, "y": 9703, "alive": True},
        {"playerId": "1001", "side": "red", "x": 13074, "y": 13662, "alive": True},
    ]


def test_map_without_bounds_uses_summoners_rift_defaults():
    game = with_map(game_state(1, clock=600), bounds=False)
    game_map = grid.map_from_game(game, game["teams"][1], game["teams"][0])
    assert game_map["bounds"] == grid.DEFAULT_MAP_BOUNDS
    game["map"] = {"bounds": {"min": {"x": 5, "y": 5}, "max": {"x": 5, "y": 5}}}  # límits impossibles
    assert grid.map_from_game(game, game["teams"][1], game["teams"][0])["bounds"] == grid.DEFAULT_MAP_BOUNDS


def test_map_is_none_without_positions():
    game = game_state(1, clock=600)
    assert grid.game_to_window(state([game]), game)["map"] is None


def test_series_state_query_asks_for_map_fields():
    query = grid.SERIES_STATE_QUERY
    for field in ("map { bounds", "structures {", "nonPlayerCharacters {", "position { x y }", "respawnClock"):
        assert field in query


def test_dead_players_carry_their_respawn_time():
    game = with_map(game_state(4, clock=2575))
    players = grid.game_to_window(state([game]), game)["players"]
    by_name = {p["player"]: p for p in players["blue"] + players["red"]}
    assert by_name["Kiin"]["alive"] is False and by_name["Kiin"]["respawnIn"] == 61
    assert by_name["Chovy"]["respawnIn"] == 0  # viu
    assert by_name["Ruler"]["respawnIn"] == 0  # sense rellotge


# --------------------------------------------------------------------------- properes competicions


def tournament(tid, name, short, start, end, parent=None, children=(), titles=("3",), logo=""):
    return {"id": tid, "name": name, "nameShortened": short, "startDate": start, "endDate": end, "logoUrl": logo,
            "titles": [{"id": t} for t in titles], "parent": {"id": parent, "name": ""} if parent else None,
            "children": [{"id": c} for c in children]}


def fake_tournaments(by_league):
    def graphql(url, query, variables=None):
        assert "tournaments" in query
        nodes = by_league.get(variables["name"], [])
        return {"tournaments": {"edges": [{"node": n} for n in nodes], "pageInfo": {"hasNextPage": False}}}
    return graphql


def test_upcoming_competitions_group_tournaments_into_competitions(monkeypatch):
    monkeypatch.setenv("GRID_TITLE_ID", "3")
    grid.lol_title_id.cache_clear()
    lck = [
        tournament("10", "LCK - 2027", "LCK", "2027-01-14", "2027-04-20", children=("11", "12"), logo="https://cdn/lck"),
        tournament("11", "LCK - 2027 (Cup: Groups)", "Groups", "2027-01-14", "2027-02-20", parent="10"),
        tournament("12", "LCK - 2027 (Cup: Playoffs)", "Playoffs", "2027-02-25", "2027-04-20", parent="10"),
        tournament("5", "LCK - 2026", "LCK", "2026-01-14", "2026-09-20"),          # ja acabada
        tournament("6", "LCK CL - 2027", "LCK CL", "2027-01-14", "2027-03-01", titles=("99",)),  # un altre joc
        tournament("7", "LCK - 2028", "LCK", "2028-01-14", "2028-04-20"),          # massa lluny
    ]
    msi = [tournament("20", "Road to MSI - 2027", "Road", "2027-03-01", "2027-03-10")]  # no comença per «MSI»
    monkeypatch.setattr(grid, "graphql", fake_tournaments({"LCK": lck, "MSI": msi}))
    now = grid.parse_timestamp("2026-12-09T22:00:00Z")
    found = grid.upcoming_competitions(now=now, leagues=("LCK", "MSI"))
    grid.lol_title_id.cache_clear()

    assert [c["competition"] for c in found] == [{"id": "lck-2027", "name": "LCK 2027"}]
    lck_2027 = found[0]
    assert lck_2027["league"] == {"name": "LCK", "slug": "lck", "image": "https://cdn/lck"}
    assert lck_2027["tournament"]["id"] == "10"
    assert lck_2027["tournament"]["startTime"] == "2027-01-14T00:00:00Z"
    assert lck_2027["tournament"]["endTime"] == "2027-04-20T23:59:59Z"
    # Les fases són els tornejos sense fills, amb el mateix id que tindran els partits.
    assert [(p["id"], p["name"]) for p in lck_2027["tournament"]["phases"]] == [("11", "Groups"), ("12", "Playoffs")]


def test_upcoming_competitions_skip_a_league_that_fails(monkeypatch):
    monkeypatch.setenv("GRID_TITLE_ID", "3")
    grid.lol_title_id.cache_clear()
    good = fake_tournaments({"LEC": [tournament("30", "LEC - 2027", "LEC", "2027-01-10", "2027-03-01")]})

    def graphql(url, query, variables=None):
        if variables["name"] == "LCK":
            raise grid.GridError("GRID: límit de peticions superat (HTTP 429)")
        return good(url, query, variables)

    monkeypatch.setattr(grid, "graphql", graphql)
    found = grid.upcoming_competitions(now=grid.parse_timestamp("2026-12-09T00:00:00Z"), leagues=("LCK", "LEC"))
    grid.lol_title_id.cache_clear()
    assert [c["competition"]["id"] for c in found] == ["lec-2027"]
    # Un torneig sense fills és alhora la competició i l'única fase.
    assert [p["id"] for p in found[0]["tournament"]["phases"]] == ["30"]


def test_tournament_timestamp():
    assert grid.tournament_timestamp("2027-01-14") == "2027-01-14T00:00:00Z"
    assert grid.tournament_timestamp("2027-01-14", end=True) == "2027-01-14T23:59:59Z"
    assert grid.tournament_timestamp("2027-01-14T10:00:00.000Z") == "2027-01-14T10:00:00Z"
    assert grid.tournament_timestamp(None) == ""


# --------------------------------------------------------------------------- equips


def test_get_teams_asks_many_teams_per_request(monkeypatch):
    queries = []

    def graphql_partial(url, query, variables=None):
        queries.append(query)
        return {"t0": {"id": "356", "name": "BILIBILI GAMING", "nameShortened": "BLG", "logoUrl": "https://cdn/blg",
                       "colorPrimary": "#00C9FF", "colorSecondary": None},
                "t1": None}  # GRID no el coneix

    monkeypatch.setattr(grid, "graphql_partial", graphql_partial)
    found = grid.get_teams(["356", "47558", "100205573495116443x", ""])
    assert len(queries) == 1 and 't0: team(id: "356")' in queries[0] and 't1: team(id: "47558")' in queries[0]
    assert "x" not in queries[0]  # només ids numèrics dins de la consulta
    assert found == {"356": {"id": "356", "code": "BLG", "name": "BILIBILI GAMING", "image": "https://cdn/blg",
                             "color": "#00C9FF"}}


def test_get_teams_loses_only_the_failed_request(monkeypatch):
    monkeypatch.setattr(grid, "TEAMS_PER_REQUEST", 1)

    def graphql_partial(url, query, variables=None):
        if "47558" in query:
            raise grid.GridError("GRID: límit de peticions superat (HTTP 429)")
        return {"t0": {"id": "356", "name": "BLG", "nameShortened": "BLG", "logoUrl": ""}}

    monkeypatch.setattr(grid, "graphql_partial", graphql_partial)
    assert list(grid.get_teams(["47558", "356"])) == ["356"]


def test_graphql_partial_returns_data_with_errors(monkeypatch):
    body = {"data": {"t0": {"id": "1"}, "t1": None}, "errors": [{"message": "not found"}]}
    monkeypatch.setattr(grid, "_post", lambda url, query, variables=None: (200, body))
    assert grid.graphql_partial("u", "q") == body["data"]
    with pytest.raises(grid.GridError):
        grid.graphql("u", "q")
    monkeypatch.setattr(grid, "_post", lambda url, query, variables=None: (200, {"errors": [{"message": "x"}]}))
    with pytest.raises(grid.GridError):
        grid.graphql_partial("u", "q")

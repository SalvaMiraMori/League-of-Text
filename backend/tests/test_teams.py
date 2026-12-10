"""Pàgines d'equip (teams.py) i regions (regions.py)."""
from leagueoftext import regions, store, teams

GEN, BLG, T1 = "47558", "356", "47494"
WORLDS = {"id": "worlds-2026", "name": "Worlds 2026"}
LCK = {"id": "lck-2027", "name": "LCK 2027"}


def team(team_id, code, color=None, image=None):
    entry = {"id": team_id, "code": code, "name": f"{code} Esports", "image": f"https://cdn/{code.lower()}" if image is None else image}
    if color:
        entry["color"] = color
    return entry


def match(match_id, start, state, teams_, score=None, winner=None, competition=WORLDS, league="Worlds"):
    return {"esportsMatchId": match_id, "startTime": start, "state": state, "teams": teams_,
            "score": score or {}, "winnerId": winner, "competition": competition,
            "competitionId": competition["id"], "league": {"name": league},
            "teamIds": [t["id"] for t in teams_ if t["code"] != "TBD"]}


def lineup(prefix, champion="Ahri", roles=("top", "jungle", "mid", "bot", "support")):
    return [{"playerId": f"{prefix}{i}", "player": f"{prefix.upper()}{i}", "role": role, "champion": champion,
             "image": f"https://dd/{champion}.png"} for i, role in enumerate(roles, start=1)]


def game(number, blue_id, red_id, blue_players, red_players, winner, state="completed"):
    return {"esportsGameId": f"g{number}", "number": number, "state": state, "winnerId": winner,
            "blueTeamId": blue_id, "redTeamId": red_id, "players": {"blue": blue_players, "red": red_players}}


# --------------------------------------------------------------------------- regions


def test_region_of_league():
    assert regions.region_of_league("LCK") == "lck"
    assert regions.region_of_league("LCK 2027") == "lck"
    assert regions.region_of_league("LTA North") == "lcs"
    assert regions.region_of_league("Worlds") is None
    assert regions.region_of_league("LCKCL") is None  # una altra lliga que comença igual


def test_region_for_prefers_regional_league_over_table():
    # A la taula, T1 és de la LCK; si juga una lliga regional, mana la lliga del partit més recent.
    assert regions.region_for({"id": T1, "code": "T1"}) == {"id": "lck", "name": "LCK"}
    matches = [match("1", "2026-10-20T10:00:00Z", "completed", [team(T1, "T1")], league="Worlds"),
               match("2", "2026-03-01T10:00:00Z", "completed", [team(T1, "T1")], league="LEC")]
    assert regions.region_for({"id": T1, "code": "T1"}, matches)["id"] == "lec"


def test_region_for_falls_back_to_code_and_other():
    assert regions.region_for({"id": "999", "code": "FNC"})["id"] == "lec"
    assert regions.region_for({"id": "999", "code": "ZZZ"}) == {"id": "other", "name": ""}
    assert all(region_id in regions.REGION_ORDER for region_id in regions.TEAM_REGIONS.values())


# --------------------------------------------------------------------------- equip


def test_team_info_uses_latest_match_and_any_color():
    matches = [
        match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN", color="#b69419"), team(BLG, "BLG")]),
        match("2", "2026-11-14T10:00:00Z", "completed", [team(GEN, "GEN.G", image=""), team(BLG, "BLG")]),
    ]
    info = teams.team_info(GEN, matches)
    assert info["code"] == "GEN.G"  # el més recent
    assert info["image"] == "https://cdn/gen"  # el més recent no en té: el d'abans
    assert info["color"] == "#b69419"  # el partit més recent no té colors
    assert teams.team_info("nobody", matches) is None


def test_team_record_counts_completed_matches_and_games():
    matches = [
        match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN"), team(BLG, "BLG")], {GEN: 1, BLG: 3}, BLG),
        match("2", "2026-10-20T10:00:00Z", "completed", [team(GEN, "GEN"), team(T1, "T1")], {GEN: 2, T1: 0}, GEN),
        match("3", "2026-10-25T10:00:00Z", "live", [team(GEN, "GEN"), team(T1, "T1")], {GEN: 1, T1: 0}),
    ]
    assert teams.team_record(GEN, matches) == {"matches": 2, "matchWins": 1, "games": 6, "wins": 3}


def test_team_competitions_newest_first():
    matches = [match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN")]),
               match("2", "2027-01-20T10:00:00Z", "scheduled", [team(GEN, "GEN")], competition=LCK, league="LCK")]
    assert teams.team_competitions(matches) == [LCK, WORLDS]


def test_roster_from_latest_competition_with_current_lineup():
    gen = lineup("gen")
    sub = [*gen[:4], {"playerId": "gen9", "player": "SUB", "role": "support", "champion": "Rakan", "image": "r"}]
    blg = lineup("blg", champion="Azir")
    old_competition = {"id": "msi-2026", "name": "MSI 2026"}
    matches = [
        match("0", "2026-06-01T10:00:00Z", "completed", [team(GEN, "GEN"), team(BLG, "BLG")], competition=old_competition),
        match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN"), team(BLG, "BLG")], {GEN: 1, BLG: 1}, GEN),
        match("2", "2026-11-14T10:00:00Z", "scheduled", [team(GEN, "GEN"), team(BLG, "BLG")]),
    ]
    old_player = [{"playerId": "old1", "player": "OLD", "role": "mid", "champion": "Ahri"}] + gen[1:]
    games = {
        "0": [game(1, GEN, BLG, old_player, blg, GEN)],  # una altra competició: no compta
        "1": [game(2, BLG, GEN, blg, sub, BLG), game(1, GEN, BLG, gen, blg, GEN)],  # desordenats
    }
    roster, competition = teams.roster(GEN, matches, games)
    assert competition == WORLDS
    names = [p["name"] for p in roster]
    assert names == ["GEN1", "GEN2", "GEN3", "GEN4", "SUB", "GEN5"]  # l'última partida, per posició; després el suplent
    assert "OLD" not in names
    sub_entry = roster[4]
    assert sub_entry["current"] and sub_entry["games"] == 1 and sub_entry["wins"] == 0
    assert roster[5]["current"] is False and roster[5]["wins"] == 1
    assert roster[0]["games"] == 2 and roster[0]["wins"] == 1
    assert roster[0]["champions"] == [{"champion": "Ahri", "image": "https://dd/Ahri.png", "games": 2}]


def test_roster_empty_without_played_games():
    matches = [match("1", "2026-10-15T10:00:00Z", "scheduled", [team(GEN, "GEN"), team(BLG, "BLG")])]
    assert teams.roster(GEN, matches, {}) == ([], None)


def test_build_team_document():
    matches = [
        match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN", color="#b69419"), team(BLG, "BLG")],
              {GEN: 3, BLG: 1}, GEN),
        match("2", "2026-11-14T10:00:00Z", "live", [team(GEN, "GEN"), team(T1, "T1")]),
        match("3", "2026-11-20T10:00:00Z", "scheduled", [team(GEN, "GEN"), team("", "TBD")]),
        match("4", "2026-11-21T10:00:00Z", "scheduled", [team(BLG, "BLG"), team(T1, "T1")]),  # no hi juga
    ]
    games = {"1": [game(1, GEN, BLG, lineup("gen"), lineup("blg"), GEN)]}
    doc = teams.build_team(GEN, matches, games)
    assert doc["id"] == GEN and doc["code"] == "GEN" and doc["color"] == "#b69419"
    assert doc["region"] == {"id": "lck", "name": "LCK"}
    assert doc["record"] == {"matches": 1, "matchWins": 1, "games": 4, "wins": 3}
    assert len(doc["roster"]) == 5 and all(p["current"] for p in doc["roster"])
    assert doc["rosterCompetition"] == WORLDS
    assert doc["competitions"] == [WORLDS]
    assert doc["live"] is True
    assert doc["lastMatchTime"] == "2026-11-14T10:00:00Z"
    assert doc["nextMatchTime"] == "2026-11-20T10:00:00Z"
    assert teams.build_team("nobody", matches, games) is None


def test_team_ids_of_skips_tbd():
    matches = [match("1", "2026-11-20T10:00:00Z", "scheduled", [team(GEN, "GEN"), team("", "TBD")])]
    assert teams.team_ids_of(matches) == {GEN}


# --------------------------------------------------------------------------- store


class FakeTeamsDb:
    """``Teams`` i ``Matches`` en memòria: documents desats i esborrats amb lots."""

    class Ref:
        def __init__(self, collection, doc_id):
            self.collection, self.doc_id = collection, doc_id

        def get(self):
            data = FakeTeamsDb.stored.get(self.doc_id)
            return type("Snapshot", (), {"exists": data is not None, "to_dict": lambda _self: data})()

    class Collection:
        def __init__(self, name):
            self.name = name

        def document(self, doc_id):
            return FakeTeamsDb.Ref(self.name, doc_id)

    #: Documents de ``Teams`` que ja hi havia abans (per a ``Ref.get``).
    stored: dict = {}

    def __init__(self, stored=None):
        self.saved, self.deleted, self.matches_saved = {}, [], {}
        FakeTeamsDb.stored = stored or {}

    def collection(self, name):
        assert name in ("Teams", "Matches")
        return self.Collection(name)

    def batch(self):
        db = self

        class Batch:
            def set(self, ref, data, merge=False):
                (db.saved if ref.collection == "Teams" else db.matches_saved)[ref.doc_id] = data

            def delete(self, ref):
                db.deleted.append(ref.doc_id)

            def commit(self):
                pass

        return Batch()


def test_refresh_teams_saves_documents(monkeypatch):
    matches = [match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN"), team(BLG, "BLG")], {GEN: 1}, GEN)]
    db = FakeTeamsDb()
    monkeypatch.setattr(store, "db", lambda: db)
    monkeypatch.setattr(store, "team_group", lambda team_id: {team_id})
    monkeypatch.setattr(store, "team_matches", lambda ids: [m for m in matches if set(ids) & set(m["teamIds"])])
    monkeypatch.setattr(store, "team_games", lambda match_id: [game(1, GEN, BLG, lineup("gen"), lineup("blg"), GEN)])
    assert store.refresh_teams([GEN, BLG, "", "nobody", GEN]) == 2
    assert set(db.saved) == {GEN, BLG}
    assert saved_blg(db)["record"]["matchWins"] == 0 and len(saved_blg(db)["roster"]) == 5


def saved_blg(db):
    return db.saved[BLG]


OLD_GEN = "100205573495116443"  # id de l'API de LoL Esports


def test_same_code_teams_are_merged():
    old = match("0", "2025-11-01T10:00:00Z", "completed", [team(OLD_GEN, "GEN"), team("99", "T1")],
                {OLD_GEN: 1, "99": 3}, "99", competition={"id": "worlds-2025", "name": "Worlds 2025"})
    new = match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN"), team(BLG, "BLG")], {GEN: 3, BLG: 1}, GEN)
    renamed = match("2", "2025-06-01T10:00:00Z", "completed", [team("5", "TL"), team("47363", "TLAW")], {"5": 1}, "5")
    groups = teams.team_groups([old, new, renamed])
    assert frozenset({GEN, OLD_GEN}) in groups
    assert frozenset({"5", "47363"}) in groups  # TL → TLAW
    assert teams.primary_id({GEN, OLD_GEN}, [old, new]) == GEN  # el del partit més recent

    doc = teams.build_team({GEN, OLD_GEN}, [old, new], {"1": [game(1, GEN, BLG, lineup("gen"), lineup("blg"), GEN)]})
    assert doc["id"] == GEN and doc["aliases"] == [OLD_GEN]
    assert doc["record"] == {"matches": 2, "matchWins": 1, "games": 8, "wins": 4}
    assert [c["id"] for c in doc["competitions"]] == ["worlds-2026", "worlds-2025"]


def test_names_are_trimmed():
    players = lineup("c9")
    players[2]["player"] = "Loki "
    matches = [match("1", "2026-10-15T10:00:00Z", "completed", [team("47351", "C9 "), team(BLG, "BLG")])]
    doc = teams.build_team("47351", matches, {"1": [game(1, "47351", BLG, players, lineup("blg"), BLG)]})
    assert doc["code"] == "C9"
    assert "Loki" in [p["name"] for p in doc["roster"]]


def test_save_team_group_deletes_alias_documents(monkeypatch):
    old = match("0", "2025-11-01T10:00:00Z", "completed", [team(OLD_GEN, "GEN"), team("99", "T1")])
    new = match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN"), team(BLG, "BLG")], {GEN: 1}, GEN)
    db = FakeTeamsDb()
    monkeypatch.setattr(store, "db", lambda: db)
    monkeypatch.setattr(store, "team_matches", lambda ids: [old, new])
    monkeypatch.setattr(store, "team_games",
                        lambda match_id: [game(1, GEN, BLG, lineup("gen"), lineup("blg"), GEN)] if match_id == "1" else [])
    doc = store.save_team_group({GEN, OLD_GEN})
    assert doc["id"] == GEN and set(db.saved) == {GEN} and db.deleted == [OLD_GEN]


def test_teams_without_roster_are_not_saved(monkeypatch):
    old = match("0", "2025-11-01T10:00:00Z", "completed", [team("101383793574360315", "KOI"), team("99", "T1")])
    db = FakeTeamsDb()
    monkeypatch.setattr(store, "db", lambda: db)
    monkeypatch.setattr(store, "team_matches", lambda ids: [old])
    monkeypatch.setattr(store, "team_games", lambda match_id: [])  # partits antics: sense jugadors
    assert store.save_team_group({"101383793574360315"}) is None
    assert db.saved == {} and db.deleted == ["101383793574360315"]  # si hi era, s'esborra
    assert not teams.has_roster(None) and not teams.has_roster({"roster": []})


def test_refresh_teams_saves_one_page_per_group(monkeypatch):
    saved = []
    monkeypatch.setattr(store, "team_group", lambda team_id: {GEN, OLD_GEN} if team_id in (GEN, OLD_GEN) else {team_id})
    monkeypatch.setattr(store, "save_team_group", lambda ids, grid_team=None: saved.append(set(ids)) or {"id": min(ids)})
    assert store.refresh_teams([OLD_GEN, GEN, BLG]) == 2
    assert {GEN, OLD_GEN} in saved and {BLG} in saved and len(saved) == 2


def test_old_worlds_teams_have_region():
    for code, region_id in (("MAD", "lec"), ("KOI", "lec"), ("NRG", "lcs"), ("LNG", "lpl"), ("DRX", "lck")):
        assert regions.region_for({"id": "x", "code": code})["id"] == region_id


def test_refresh_competition_of_also_refreshes_teams(monkeypatch):
    calls = []
    monkeypatch.setattr(store, "get_match", lambda match_id: {"competitionId": "worlds-2026", "teamIds": [GEN, BLG]})
    monkeypatch.setattr(store, "refresh_competition", lambda competition_id: calls.append(("competition", competition_id)))
    monkeypatch.setattr(store, "refresh_teams", lambda ids: calls.append(("teams", list(ids))))
    store.refresh_competition_of("m1")
    assert calls == [("competition", "worlds-2026"), ("teams", [GEN, BLG])]


def test_refresh_competition_of_teams_survive_competition_error(monkeypatch):
    calls = []

    def boom(competition_id):
        raise RuntimeError("Firestore")

    monkeypatch.setattr(store, "get_match", lambda match_id: {"competitionId": "x", "teamIds": [GEN]})
    monkeypatch.setattr(store, "refresh_competition", boom)
    monkeypatch.setattr(store, "refresh_teams", lambda ids: calls.append(list(ids)))
    store.refresh_competition_of("m1")  # no peta
    assert calls == [[GEN]]


def test_head_to_head_of_upcoming_matches():
    past = [
        match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN"), team(BLG, "BLG")], {GEN: 3, BLG: 1}, GEN),
        match("2", "2026-11-14T10:00:00Z", "completed", [team(BLG, "BLG"), team(GEN, "GEN")], {BLG: 3, GEN: 1}, BLG),
        # Partit antic: GEN amb l'id de l'API de LoL Esports i BLG també amb un altre id.
        match("0", "2025-10-01T10:00:00Z", "completed", [team(OLD_GEN, "GEN"), team("777", "BLG")], {OLD_GEN: 1}, OLD_GEN),
        match("3", "2026-11-01T10:00:00Z", "completed", [team(GEN, "GEN"), team(T1, "T1")], {GEN: 1}, GEN),
    ]
    upcoming = [
        match("10", "2027-01-20T10:00:00Z", "scheduled", [team(BLG, "BLG"), team(GEN, "GEN")]),
        match("11", "2027-01-21T10:00:00Z", "scheduled", [team(GEN, "GEN"), team("999", "HLE")]),
        match("12", "2027-01-22T10:00:00Z", "scheduled", [team(GEN, "GEN"), team("", "TBD")]),
    ]
    h2h = teams.head_to_head({GEN, OLD_GEN}, past + upcoming)
    assert h2h["10"] == {"matches": 3, "wins": {GEN: 2, BLG: 1}}
    assert h2h["11"] == {"matches": 0, "wins": {GEN: 0, "999": 0}}  # primer enfrontament
    assert "12" not in h2h  # rival encara desconegut
    assert set(h2h) == {"10", "11"}


def test_save_team_group_writes_head_to_head_only_when_changed(monkeypatch):
    past = match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN"), team(BLG, "BLG")], {GEN: 3}, GEN)
    upcoming = match("10", "2027-01-20T10:00:00Z", "scheduled", [team(GEN, "GEN"), team(BLG, "BLG")])
    unchanged = {**match("11", "2027-01-21T10:00:00Z", "scheduled", [team(GEN, "GEN"), team(T1, "T1")]),
                 "headToHead": {"matches": 0, "wins": {GEN: 0, T1: 0}}}
    db = FakeTeamsDb()
    monkeypatch.setattr(store, "db", lambda: db)
    monkeypatch.setattr(store, "team_matches", lambda ids: [past, upcoming, unchanged])
    monkeypatch.setattr(store, "team_games", lambda match_id: [game(1, GEN, BLG, lineup("gen"), lineup("blg"), GEN)])
    store.save_team_group({GEN})
    assert db.matches_saved == {"10": {"headToHead": {"matches": 1, "wins": {GEN: 1, BLG: 0}}}}
    assert set(db.saved) == {GEN}


# --------------------------------------------------------------------------- dades de GRID

GRID_GEN = {"id": GEN, "code": "GEN", "name": "Gen.G", "image": "https://cdn/gen-2027", "color": "#AA8B56"}


def test_grid_data_overrides_the_matches():
    matches = [match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN"), team(BLG, "BLG")], {GEN: 1}, GEN)]
    games = {"1": [game(1, GEN, BLG, lineup("gen"), lineup("blg"), GEN)]}
    doc = teams.build_team(GEN, matches, games, GRID_GEN)
    assert (doc["name"], doc["image"], doc["color"]) == ("Gen.G", "https://cdn/gen-2027", "#AA8B56")
    assert doc["grid"] == GRID_GEN and doc["id"] == GEN
    # Les dades d'un altre id (p. ex. un àlies) no s'apliquen.
    other = teams.build_team(GEN, matches, games, {**GRID_GEN, "id": "999"})
    assert other["image"] == "https://cdn/gen" and "grid" not in other
    # Un camp buit de GRID no esborra el dels partits.
    assert teams.apply_grid_team({"id": GEN, "image": "a"}, {"id": GEN, "image": ""})["image"] == "a"


def test_grid_team_changed():
    assert teams.grid_team_changed(None, GRID_GEN)
    assert not teams.grid_team_changed(dict(GRID_GEN), dict(GRID_GEN))
    assert teams.grid_team_changed(GRID_GEN, {**GRID_GEN, "image": "https://cdn/new"})
    assert teams.grid_team_changed(GRID_GEN, {k: v for k, v in GRID_GEN.items() if k != "color"})


def test_save_team_group_keeps_the_stored_grid_data(monkeypatch):
    matches = [match("1", "2026-10-15T10:00:00Z", "completed", [team(GEN, "GEN"), team(BLG, "BLG")], {GEN: 1}, GEN)]
    db = FakeTeamsDb(stored={GEN: {"grid": GRID_GEN}})
    monkeypatch.setattr(store, "db", lambda: db)
    monkeypatch.setattr(store, "team_matches", lambda ids: matches)
    monkeypatch.setattr(store, "team_games", lambda match_id: [game(1, GEN, BLG, lineup("gen"), lineup("blg"), GEN)])
    # Sense dades noves: les desades no es perden en recalcular la pàgina.
    assert store.save_team_group({GEN})["image"] == "https://cdn/gen-2027"
    # Amb dades noves, guanyen les noves.
    new = {**GRID_GEN, "image": "https://cdn/gen-2028"}
    assert store.save_team_group({GEN}, new)["grid"] == new and db.saved[GEN]["image"] == "https://cdn/gen-2028"
